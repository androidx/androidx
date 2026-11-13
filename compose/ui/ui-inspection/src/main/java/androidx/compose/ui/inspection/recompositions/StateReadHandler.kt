/*
 * Copyright 2025 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package androidx.compose.ui.inspection.recompositions

import androidx.annotation.GuardedBy
import androidx.annotation.MainThread
import androidx.compose.runtime.Composer
import androidx.compose.runtime.CompositionTracer
import androidx.compose.runtime.ExperimentalComposeRuntimeApi
import androidx.compose.runtime.InternalComposeTracingApi
import androidx.compose.runtime.RecomposeScope
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.RecomposerInfo
import androidx.compose.runtime.tooling.ComposeToolingApi
import androidx.compose.runtime.tooling.CompositionData
import androidx.compose.runtime.tooling.CompositionObserver
import androidx.compose.runtime.tooling.CompositionObserverHandle
import androidx.compose.runtime.tooling.CompositionRegistrationObserver
import androidx.compose.runtime.tooling.IdentifiableRecomposeScope
import androidx.compose.runtime.tooling.ObservableComposition
import androidx.compose.ui.inspection.inspector.InlineClassConverter
import androidx.compose.ui.inspection.inspector.RawParameter
import androidx.compose.ui.inspection.util.AnchorMap
import androidx.compose.ui.tooling.data.UiToolingDataApi
import androidx.compose.ui.tooling.data.findParameters
import androidx.inspection.ArtTooling
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import layoutinspector.compose.inspection.LayoutInspectorComposeProtocol.StateReadSettings
import layoutinspector.compose.inspection.LayoutInspectorComposeProtocol.StateReadSettings.MethodCase

private const val NUMBER_OF_CHANGE_MASKS_PER_DIRTY_VARIABLE = 10
private const val CHANGED_BIT_MASK = 0b011
private const val BITS_IN_CHANGE_MASK = 3

/**
 * The elements of the result for a [StateReadHandler.getReadsAndRemove] call.
 *
 * @param recomposition the recomposition number
 * @param reads the state reads for this recomposition
 * @param parameterChanges the parameters that changed
 */
class ObservedReadResult(
    val recomposition: Int,
    val reads: List<StateReadRecord>,
    val parameterChanges: List<RawParameter>,
)

/** An extension of [RecompositionHandler] that keeps track of state reads. */
@OptIn(
    ExperimentalComposeRuntimeApi::class,
    ComposeToolingApi::class,
    InternalComposeTracingApi::class,
)
internal class StateReadHandler(
    artTooling: ArtTooling,
    anchorMap: AnchorMap,
    private val inlineClassConverter: InlineClassConverter,
) :
    RecompositionHandler<RecompositionDataWithStateReads>(
        artTooling,
        anchorMap,
        { RecompositionDataWithStateReads() },
    ) {
    private val exceptionHandler = CoroutineExceptionHandler { _, _ ->
        // Never let the inspector crash the app.
        // TODO(b/562965619): Report the exception to the client.
    }
    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob() + exceptionHandler)

    // Job used for observing state reads. Accessed only on the main thread ([scope]).
    private var observerJob: Job? = null

    // True while state reads are being observed. Updated under [lock].
    // A composition pass that started before observation stopped keeps calling the observer, so the
    // observer callbacks check this flag before recording anything.
    @Volatile private var observingStateReads = false

    // The anchors of all the composable where state reads are being collected for.
    // An empty set means all composables are observed.
    // This is an immutable set that is replaced under [lock], but read without holding [lock]
    // from the composition threads.
    @Volatile private var anchorsObserved: Set<Any> = emptySet()

    // The composition passes in progress on the current thread, with the innermost pass last.
    // A composition may create a sub-composition while it is being composed, which will interleave
    // the events from the 2 compositions on the same thread. Compositions from different
    // recomposers may be composed concurrently on different threads.
    // The list is only present on a thread while a composition is in progress on that thread.
    private val compositionPasses = ThreadLocal<MutableList<CompositionPass>>()

    @GuardedBy("lock") private val cache = StateReadCache(counts)

    // The recomposers being observed (for state reads). Accessed only on the main thread ([scope]).
    private val recomposers = hashMapOf<RecomposerInfo, CompositionObserverHandle>()

    // The compositions being observed (for state reads). Accessed only on the main thread
    // ([scope]).
    private val compositions = hashMapOf<ObservableComposition, CompositionObserverHandle>()

    // True on the main thread while RecomposerInfo.observe reports the existing compositions to
    // [observer], holding the Recomposer lock.
    private val reportingExistingCompositions = ThreadLocal<Boolean>()

    // The anchor of the scope last entered by the observer on the current thread.
    // A scope is entered in startRestartGroup right before the hook calls
    // incrementRecompositionCount on the same thread, unless the observer is not attached to the
    // composition being composed.
    private val enteredAnchor = ThreadLocal<Any?>()

    // True while parameter changes are tracked with the CompositionTracer. Updated under [lock].
    // A composition pass started while tracking records the parameter changes of its composables.
    @Volatile private var trackingParameterChanges = false

    /**
     * An observer to keep track of compositions.
     *
     * Threading: the Compose runtime calls these callbacks while holding its own locks (the
     * composition lock or the Recomposer state lock), and the same runtime locks are acquired by
     * [ObservableComposition.setObserver], [RecomposerInfo.observe] and
     * [CompositionObserverHandle.dispose]. To avoid lock order inversions (deadlocks), all observer
     * handles are managed sequentially on [scope] ([Dispatchers.Main]) without holding [lock] or
     * the Recomposer state lock.
     */
    private val observer =
        object : CompositionRegistrationObserver, CompositionObserver, CompositionTracer {
            override fun onCompositionRegistered(composition: ObservableComposition) {
                if (!observingStateReads) {
                    return
                }
                if (reportingExistingCompositions.get() == true) {
                    // An existing composition reported by RecomposerInfo.observe in
                    // observeRecomposer, while the Recomposer lock is held.
                    // Calling setObserver here could deadlock: it needs the composition lock,
                    // which may be held by another thread that is composing the composition and
                    // waiting for the Recomposer lock (e.g. to compose a sub-composition).
                    // Instead, set the observer on the main thread after the Recomposer lock is
                    // released. This is safe: setObserver waits for a composition in progress to
                    // complete, so a composition pass is never partially observed.
                    val compositionObserver = this
                    scope.launch {
                        if (observerJob != null && composition !in compositions) {
                            try {
                                compositions[composition] =
                                    composition.setObserver(compositionObserver)
                            } catch (_: Exception) {
                                // TODO(b/562965619): Report the exception to the client.
                            }
                        }
                    }
                    return
                }
                // A new composition is registered right before its initial composition, while the
                // Recomposer lock is held. Nobody holds the lock of a composition that has not
                // been composed yet, so the observer can be set right away, which makes sure the
                // initial composition is observed. The handle is stored on the main thread.
                val handle = composition.setObserver(this)
                scope.launch {
                    if (observerJob != null) {
                        compositions[composition] = handle
                    } else {
                        handle.dispose()
                    }
                }
            }

            override fun onCompositionUnregistered(composition: ObservableComposition) {
                scope.launch { compositions.remove(composition)?.dispose() }
            }

            override fun onBeginComposition(composition: ObservableComposition) {
                val observing = observingStateReads
                val passes = compositionPasses.get()
                if (!observing && passes == null) {
                    return
                }
                // Keep nested sub-composition passes balanced on the stack even if observation
                // stopped after an outer pass started on the same thread.
                (passes ?: mutableListOf<CompositionPass>().also { compositionPasses.set(it) }).add(
                    CompositionPass(
                        composition = composition,
                        anchorMap = anchorMap,
                        observed = observing,
                        includeParameterChanges = observing && trackingParameterChanges,
                    )
                )
            }

            override fun onScopeEnter(scope: RecomposeScope) {
                val pass = currentObservedPass() ?: return
                val anchor = scope.identity
                anchor?.let { enteredAnchor.set(it) }
                pass.enterScope(anchor)
            }

            override fun onReadInScope(scope: RecomposeScope, value: Any) {
                val anchor = scope.identity ?: return
                synchronized(lock) {
                    if (isObserved(anchor)) {
                        cache.addStateRead(anchor, value, Exception())
                    }
                }
            }

            override fun onScopeExit(scope: RecomposeScope) {
                enteredAnchor.remove()
                val pass = currentObservedPass() ?: return
                pass.exitScope()
                if (pass.includeParameterChanges) {
                    // The recompositions of the pass are completed at the end of the pass, after
                    // their parameter changes are recorded.
                    return
                }
                val anchor = scope.identity ?: return
                synchronized(lock) { completeRecomposition(anchor) }
            }

            override fun onEndComposition(composition: ObservableComposition) {
                val pass = removePass(composition) ?: return
                if (!pass.observed) {
                    return
                }
                // The recomposition is done.
                // We can now read the parameter values for all the registered parameter changes.
                // This is done outside of [lock], since it uses reflection.
                // Note: If scopes are still open, the composition was aborted by an exception.
                val changes =
                    if (
                        pass.includeParameterChanges && observingStateReads && !pass.hasOpenScopes
                    ) {
                        findChangedParameterValues(pass)
                    } else {
                        emptyList()
                    }
                val recompositions = pass.recompositionsToComplete
                if (changes.isEmpty() && recompositions.isEmpty()) {
                    return
                }
                synchronized(lock) {
                    changes.forEach { (anchor, parameterChanges) ->
                        if (isObserved(anchor)) {
                            cache.addParameterChanges(anchor, parameterChanges)
                        }
                    }
                    recompositions.forEach { completeRecomposition(it) }
                }
            }

            override fun onScopeInvalidated(scope: RecomposeScope, value: Any?) {
                val anchor = scope.identity ?: return
                synchronized(lock) {
                    if (isObserved(anchor)) {
                        cache.addInvalidation(anchor, value)
                    }
                }
            }

            override fun onScopeDisposed(scope: RecomposeScope) {}

            override fun traceEventStart(key: Int, dirty1: Int, dirty2: Int, info: String) {
                currentObservedPass()?.traceEventStart(key, dirty1, dirty2)
            }

            override fun traceEventEnd() {}

            override fun isTraceInProgress(): Boolean = true

            // The anchor of this scope if it is being observed, otherwise null.
            private val RecomposeScope.identity: Any?
                get() {
                    val anchor = (this as? IdentifiableRecomposeScope)?.identity ?: return null
                    return anchor.takeIf { isObserved(it) }
                }

            private fun removePass(composition: ObservableComposition): CompositionPass? {
                val passes = compositionPasses.get() ?: return null
                // The runtime calls onEndComposition in a finally block, so the pass for this
                // composition is always at the top of the stack.
                if (passes.lastOrNull()?.composition !== composition) {
                    return null
                }
                val pass = passes.removeAt(passes.lastIndex)
                if (passes.isEmpty()) {
                    // Do not keep the list on threads that are no longer composing.
                    compositionPasses.remove()
                }
                return pass
            }
        }

    // Apply the [StateReadSettings] and recomposition settings received from Studio.
    fun changeCollectionMode(
        includeRecomposeCounts: Boolean,
        keepRecomposeCounts: Boolean,
        settings: StateReadSettings,
    ) {
        synchronized(lock) {
            if (!keepRecomposeCounts) {
                // The recomposition numbers are reset, so the recorded state reads and
                // parameter changes no longer match the recomposition numbers.
                cache.clear()
            }
            super.changeCollectionMode(includeRecomposeCounts, keepRecomposeCounts)
            var anchorsToObserve = emptySet<Any>()
            val newObservingStateReads =
                includeRecomposeCounts &&
                    when (settings.methodCase) {
                        MethodCase.BY_ID -> {
                            anchorsToObserve =
                                settings.byId.composableToObserveList.mapNotNullTo(HashSet()) {
                                    anchorMap[it]
                                }
                            anchorsToObserve.isNotEmpty()
                        }
                        MethodCase.ALL -> true
                        else -> false
                    }
            if (anchorsToObserve != anchorsObserved) {
                anchorsObserved = anchorsToObserve
                if (anchorsToObserve.isNotEmpty() && cache.removeAllExcept(anchorsToObserve)) {
                    hasNewRecompositions = true
                }
            }
            val includeParameterChanges =
                newObservingStateReads &&
                    when (settings.methodCase) {
                        MethodCase.BY_ID -> settings.byId.includeParameterChanges
                        MethodCase.ALL -> settings.all.includeParameterChanges
                        else -> false
                    }
            if (newObservingStateReads != observingStateReads) {
                if (newObservingStateReads) {
                    startObservingStateReads(includeParameterChanges)
                } else {
                    stopObservingStateReads()
                }
            } else if (newObservingStateReads) {
                // Parameter changes may be turned on or off while observing state reads.
                trackParameterChanges(includeParameterChanges)
            }
            cache.maxStateReads =
                when (settings.methodCase) {
                    MethodCase.ALL -> settings.all.maxStateReads
                    MethodCase.BY_ID -> settings.byId.maxStateReads
                    else -> 0
                }.takeIf { it > 0 } ?: DEFAULT_MAX_STATE_READS

            // For now: Use the same max for parameter changes:
            cache.maxRecompositionsWithParameterChanges = cache.maxStateReads
        }
    }

    override fun incrementRecompositionCount(
        composer: Composer,
        anchor: Any,
    ): RecompositionDataWithStateReads? {
        if (!isObserved(anchor)) {
            return super.incrementRecompositionCount(composer, anchor)
        }
        // This is done outside of [lock], since only the current thread uses these.
        recordCompositionData(composer)
        // The scope is entered by the observer right before this hook is called, unless the
        // observer is not attached (yet) to the composition being composed, or the composition
        // pass started while state reads were not observed.
        val entered = enteredAnchor.get() === anchor && currentObservedPass() != null
        enteredAnchor.remove()
        synchronized(lock) {
            val data = recompositionData(anchor) ?: return null
            if (entered && isObserved(anchor)) {
                // Count this recomposition when it completes, such that a client does not see it
                // before all its state reads and parameter changes are recorded. The observer is
                // pinned for the composition pass, so the completion is reported to the observer.
                data.startRecomposition()
                // Let the client tell this recomposition apart from one that did not happen yet.
                // Not when this recomposition is not observed, since its state reads are then not
                // recorded.
                data.markObserved()
            } else {
                data.incrementCount()
            }
            return data
        }
    }

    /**
     * Count the recomposition in progress of the composable with [anchor], now that all its state
     * reads and parameter changes are recorded.
     */
    @GuardedBy("lock")
    private fun completeRecomposition(anchor: Any) {
        if (counts[anchor]?.completeRecomposition() == true) {
            hasNewRecompositions = true
        }
    }

    override fun dispose() {
        super.dispose()
        // Note: Do not cancel the scope. A composition registered concurrently may still post its
        // observer handle, which must be disposed on the main thread.
        synchronized(lock) { stopObservingStateReads() }
    }

    /**
     * Record the data of the composition being composed by [composer] in the current composition
     * pass. This is called from a hook on the composition thread, which avoids looking for the
     * composition among the composition roots of the Android Views on the main thread.
     */
    private fun recordCompositionData(composer: Composer) {
        val pass = currentObservedPass() ?: return
        if (pass.includeParameterChanges && pass.compositionData == null && pass.hasOpenScopes) {
            pass.compositionData = composer.compositionData
        }
    }

    private fun currentObservedPass(): CompositionPass? =
        compositionPasses.get()?.lastOrNull()?.takeIf { it.observed }

    /**
     * Return true if the composable with [anchor] is being observed.
     *
     * This is called from the composition threads without holding [lock]. Observation may stop or
     * change right after this returns true, so the observer callbacks call this again while holding
     * [lock] before recording anything.
     */
    private fun isObserved(anchor: Any): Boolean {
        if (!observingStateReads) {
            return false
        }
        val observed = anchorsObserved
        return observed.isEmpty() || anchor in observed
    }

    /**
     * Return the state reads and parameter changes for a range of recompositions for a composable.
     * Observed recompositions without state reads or parameter changes are included without any.
     * There may be holes in the data, e.g. for recompositions before observation started, or for
     * recompositions discarded from the cache.
     *
     * @param anchorHash the anchorHash of the composable
     * @param recompositionNumberStart the lower recomposition to look for
     * @param recompositionNumberEnd the upper recomposition to look for
     * @param includeExtra include extra state reads after recompositionNumberEnd if state reads are
     *   missing from the requested range
     */
    fun getReadsAndRemove(
        anchorHash: Int,
        recompositionNumberStart: Int,
        recompositionNumberEnd: Int,
        includeExtra: Boolean,
    ): List<ObservedReadResult> {
        synchronized(lock) {
            val anchor = anchorMap[anchorHash] ?: return emptyList()
            return cache.getReadsAndRemove(
                anchor,
                recompositionNumberStart,
                recompositionNumberEnd,
                includeExtra,
            )
        }
    }

    /** Return the number of state reads purged from the state read cache. */
    fun getPurgedStateReadCount(): Long = synchronized(lock) { cache.purgedStateReads }

    /**
     * Find the parameter values of the changed parameters in a composition that just completed a
     * composition [pass].
     *
     * This is called on the composition thread without holding [lock].
     *
     * @return the changed parameters by anchor
     */
    @OptIn(UiToolingDataApi::class)
    private fun findChangedParameterValues(
        pass: CompositionPass
    ): List<Pair<Any, List<RawParameter>>> {
        if (pass.dirtyBits.isEmpty()) {
            return emptyList()
        }
        val compositionData = pass.compositionData ?: return emptyList()
        val result = mutableListOf<Pair<Any, List<RawParameter>>>()
        for ((anchor, candidates) in pass.dirtyBits) {
            try {
                val group = compositionData.find(anchor) ?: continue
                val groupKey = group.key as? Int ?: continue
                val changes = candidates.firstOrNull { it.key == groupKey }?.changes ?: continue
                val parameterChanges = mutableListOf<RawParameter>()
                var bitMask = 1
                group.findParameters().forEach { parameter ->
                    if (changes and bitMask != 0) {
                        parameterChanges.add(inlineClassConverter.toRawParameter(parameter))
                    }
                    bitMask = bitMask shl 1
                }
                if (parameterChanges.isNotEmpty()) {
                    result.add(anchor to parameterChanges)
                }
            } catch (_: Exception) {
                // Never let the inspector throw from the composition. This may happen if the
                // composition was aborted by an exception after the anchor was recorded.
                // TODO(b/562965619): Report the exception to the client.
            }
        }
        return result
    }

    @GuardedBy("lock")
    private fun startObservingStateReads(includeParameterChanges: Boolean) {
        trackParameterChanges(includeParameterChanges)
        observingStateReads = true
        scope.launch {
            if (!observingStateReads || observerJob != null) {
                return@launch
            }
            observerJob = coroutineContext.job
            Recomposer.runningRecomposers.collect { running ->
                running.forEach { info ->
                    if (info !in recomposers) {
                        observeRecomposer(info)
                    }
                }
                val removed = recomposers.keys.filter { it !in running }
                removed.forEach { recomposers.remove(it)?.dispose() }
            }
        }
    }

    @MainThread
    private fun observeRecomposer(info: RecomposerInfo) {
        // RecomposerInfo.observe reports the existing compositions to [observer] while holding the
        // Recomposer lock. [observer] sets their observers after the lock is released.
        reportingExistingCompositions.set(true)
        try {
            info.observe(observer)?.let { recomposers[info] = it }
        } catch (_: Exception) {
            // TODO(b/562965619): Report the exception to the client.
        } finally {
            reportingExistingCompositions.remove()
        }
    }

    @GuardedBy("lock")
    private fun trackParameterChanges(includeParameterChanges: Boolean) {
        if (includeParameterChanges) {
            Composer.setTracer(observer)
        } else if (trackingParameterChanges) {
            Composer.setTracer(null)
        }
        trackingParameterChanges = includeParameterChanges
    }

    @GuardedBy("lock")
    private fun stopObservingStateReads() {
        observingStateReads = false
        trackParameterChanges(false)
        if (cache.clear()) {
            hasNewRecompositions = true
        }
        scope.launch { stopObservingOnMainThread() }
    }

    @MainThread
    private fun stopObservingOnMainThread() {
        observerJob?.cancel()
        observerJob = null
        recomposers.values.forEach { it.dispose() }
        recomposers.clear()
        compositions.values.forEach { it.dispose() }
        compositions.clear()
    }

    /**
     * Holds the changed-parameter bitmask recorded from [CompositionTracer.traceEventStart].
     *
     * @param key group key passed to [CompositionTracer.traceEventStart]
     * @param changes bitmask of the changed parameters, where bit `i` is set when parameter `i`
     *   changed
     */
    private data class DirtyBits(val key: Int, val changes: Int)

    /**
     * The data collected on the composition thread during a single composition pass of a
     * composition, i.e. between [CompositionObserver.onBeginComposition] and
     * [CompositionObserver.onEndComposition].
     *
     * Instances are confined to the thread doing the composition and do not need [lock].
     *
     * @param observed true if state reads were observed when the pass started
     * @param includeParameterChanges true if parameter changes were tracked when the pass started
     */
    private class CompositionPass(
        val composition: ObservableComposition,
        private val anchorMap: AnchorMap,
        val observed: Boolean,
        val includeParameterChanges: Boolean,
    ) {
        // The anchors of the entered scopes with the innermost scope last.
        // A null value is used for scopes that are not being observed.
        private val scopeAnchors = mutableListOf<Any?>()

        // True if [traceEventStart] was already received for the innermost scope.
        private var innermostScopeTraced = false

        /**
         * The candidate parameter changes by anchor of the composables recomposed in this pass.
         * Only candidates with parameter changes are kept. The candidate with the key of the group
         * of the anchor holds the parameter changes of the composable.
         */
        val dirtyBits = hashMapOf<Any, MutableList<DirtyBits>>()

        /**
         * The data of the composition being composed in this pass. This is used to find the
         * parameter values at the end of the pass on the composition thread.
         */
        var compositionData: CompositionData? = null

        /** True if a scope was entered and not exited, i.e. the pass was aborted. */
        val hasOpenScopes: Boolean
            get() = scopeAnchors.isNotEmpty()

        // The anchors of the observed scopes entered in this pass, when parameter changes are
        // tracked.
        private val enteredAnchors = mutableListOf<Any>()

        /**
         * The anchors of the recompositions to complete at the end of this pass: the observed
         * scopes entered in this pass when parameter changes are tracked, since their
         * recompositions are completed after their parameter changes are recorded. Otherwise the
         * recompositions are completed when their scopes exit, and only the scopes left open by an
         * exception are returned.
         */
        val recompositionsToComplete: List<Any>
            get() = if (includeParameterChanges) enteredAnchors else scopeAnchors.filterNotNull()

        fun enterScope(anchor: Any?) {
            scopeAnchors.add(anchor)
            if (includeParameterChanges) {
                anchor?.let { enteredAnchors.add(it) }
            }
            innermostScopeTraced = false
        }

        fun exitScope() {
            if (scopeAnchors.isNotEmpty()) {
                scopeAnchors.removeAt(scopeAnchors.lastIndex)
            }
            // The parent scope has already been traced before any child scope was entered.
            // Do not attribute trace events from non-restartable composables to the parent.
            innermostScopeTraced = true
        }

        fun traceEventStart(key: Int, dirty1: Int, dirty2: Int) {
            if (!includeParameterChanges || innermostScopeTraced) {
                return
            }
            val anchor = scopeAnchors.lastOrNull() ?: return
            // A non-restartable composable (e.g. called from a default parameter expression)
            // may be traced before the composable that owns the innermost scope.
            // When the key of the innermost scope is known, skip events from other composables.
            // When the key is not known yet (e.g. new composables, composables in a sub-composition
            // without layout nodes, or hidden system composables), keep all candidates with changes
            // and match the key of the group when the parameters are read at the end of the
            // composition.
            val expectedKey = anchorMap.getKey(anchor)
            if (expectedKey != 0) {
                if (expectedKey != key) {
                    return
                }
                innermostScopeTraced = true
            }
            val changes = findChanges(dirty1, dirty2)
            if (changes == 0) {
                return
            }
            val candidates = dirtyBits.getOrPut(anchor) { mutableListOf() }
            if (candidates.none { it.key == key }) {
                candidates.add(DirtyBits(key, changes))
            }
        }

        private fun findChanges(dirty1: Int, dirty2: Int): Int {
            return convertDirtyBits(dirty1) or
                (convertDirtyBits(dirty2) shl NUMBER_OF_CHANGE_MASKS_PER_DIRTY_VARIABLE)
        }

        private fun convertDirtyBits(dirty: Int): Int {
            var changeBit = 1
            var changes = 0
            var bits = dirty shr 1
            var index = 0
            while (index < NUMBER_OF_CHANGE_MASKS_PER_DIRTY_VARIABLE && bits != 0) {
                // Each parameter uses 3 (BITS_IN_CHANGE_MASK) bits.
                // Status is in the lower 2 bits of the 3-bit slot, starting at bit 1.
                // A value of 2 means the value changed.
                val status = bits and CHANGED_BIT_MASK
                if (status == 2) {
                    changes = changes or changeBit
                }
                bits = bits shr BITS_IN_CHANGE_MASK
                changeBit = changeBit shl 1
                index++
            }
            return changes
        }
    }
}
