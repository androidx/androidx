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

import android.util.Log
import androidx.annotation.GuardedBy
import androidx.compose.runtime.Composer
import androidx.compose.ui.inspection.LOG_TAG
import androidx.compose.ui.inspection.util.AnchorMap
import androidx.inspection.ArtTooling

private const val START_RESTART_GROUP = "startRestartGroup(I)Landroidx/compose/runtime/Composer;"
private const val SKIP_TO_GROUP_END = "skipToGroupEnd()V"
private const val START_DEFAULTS = "startDefaults()V"

/** Detection of recompose counts and skips from installing runtime hooks. */
internal open class RecompositionHandler<T : RecompositionData>(
    protected val artTooling: ArtTooling,
    protected val anchorMap: AnchorMap,
    protected val createRecompositionData: () -> T,
) {
    protected val lock = Any()

    // True, if currently collecting recomposition counts.
    @GuardedBy("lock") private var collectingRecompositionCounts = false

    // The data collected for recomposition counts and state reads.
    @GuardedBy("lock") protected val counts = hashMapOf<Any, T>()

    init {
        currentHandler = this
        if (artTooling.javaClass.simpleName != "DefaultArtTooling") {
            // The ArtTooling used in tests: DefaultArtTooling is backed by a global instance
            // of ArtToolingImpl which is unable to undo bytecode manipulations.
            // For tests: install the hooks once and do not call DefaultArtTooling.unregisterHooks.
            //
            // The ArtTooling used in production comes from Studio and behaves differently.
            // For production: install the hooks everytime we create the compose inspector.
            hooksInstalled = false
        }
    }

    open fun dispose() {
        synchronized(lock) { counts.clear() }
        currentHandler = null
    }

    /**
     * True, if any recompositions happened since the last call tof the [getCounts] function. A
     * value of false can be used to determine that there is no new data to report about.
     */
    var hasNewRecompositions: Boolean = true
        get() {
            synchronized(lock) {
                // The hooks must be installed to detect recompositions. If this is the first use,
                // install them. [getCounts] is always called during GetComposablesCommand
                // processing. Installing the hooks ensures that hasNewRecompositions still works
                // even when recomposition counts are not being recorded.
                if (!hooksInstalled) {
                    installHooks(artTooling)
                }
                return field
            }
        }
        set(value) {
            synchronized(lock) { field = value }
        }

    fun changeCollectionMode(startCollecting: Boolean, keepCounts: Boolean) {
        synchronized(lock) {
            if (startCollecting != collectingRecompositionCounts) {
                if (!hooksInstalled) {
                    installHooks(artTooling)
                }
                collectingRecompositionCounts = startCollecting
            }
            if (!keepCounts) {
                counts.clear()
            }
        }
    }

    // Return the recomposition counts and skips
    fun getCounts(anchorHash: Int): RecompositionData? {
        synchronized(lock) {
            hasNewRecompositions = false
            return anchorMap[anchorHash]?.let { counts[it] }
        }
    }

    // Increment the recomposition count of the composable with [anchor].
    // This is called from a hook on the composition thread when [composer] started its restart
    // group.
    open fun incrementRecompositionCount(composer: Composer, anchor: Any): T? {
        synchronized(lock) {
            return recompositionData(anchor)?.also { it.incrementCount() }
        }
    }

    // The data of the composable with [anchor], or null if recomposition counts are not collected.
    @GuardedBy("lock")
    protected fun recompositionData(anchor: Any): T? =
        if (collectingRecompositionCounts) counts.getOrPut(anchor, createRecompositionData)
        else null

    // Called from a hook on the composition thread when [Composer.skipToGroupEnd] is called.
    fun skipToGroupEnd(anchor: Any) {
        synchronized(lock) {
            if (collectingRecompositionCounts && counts[anchor]?.skipToGroupEnd() == true) {
                hasNewRecompositions = true
            }
        }
    }

    // The composable with [anchor] started its defaults group.
    // This is called from a hook on the composition thread when [Composer.startDefaults] is called.
    fun startDefaults(anchor: Any) {
        synchronized(lock) {
            if (collectingRecompositionCounts) {
                counts[anchor]?.startDefaults()
            }
        }
    }
}

private var hooksInstalled = false
private var currentHandler: RecompositionHandler<*>? = null

/**
 * We install 3 hooks:
 * - exit hook for ComposerImpl.startRestartGroup gives us the anchor of the composable
 * - entry hook for ComposerImpl.skipToGroupEnd converts a recompose count to a skip count.
 * - entry hook for ComposerImpl.startDefaults lets us ignore the skipToGroupEnd call that skips the
 *   default parameter calculations of a recomposing composable.
 */
private fun installHooks(artTooling: ArtTooling) {
    if (hooksInstalled) {
        return
    }
    hooksInstalled = true

    composerImplementationClasses().forEach { composer ->
        artTooling.registerExitHook(composer, START_RESTART_GROUP) { composer: Composer ->
            currentHandler?.hasNewRecompositions = true
            composer.recomposeScopeIdentity?.let { anchor ->
                currentHandler?.incrementRecompositionCount(composer, anchor)
            }
            composer
        }

        artTooling.registerEntryHook(composer, SKIP_TO_GROUP_END) { obj, _ ->
            val composer = obj as? Composer
            composer?.recomposeScopeIdentity?.let { anchor ->
                currentHandler?.skipToGroupEnd(anchor)
            }
        }

        artTooling.registerEntryHook(composer, START_DEFAULTS) { obj, _ ->
            val composer = obj as? Composer
            composer?.recomposeScopeIdentity?.let { anchor ->
                currentHandler?.startDefaults(anchor)
            }
        }
    }
}

private fun composerImplementationClasses(): List<Class<*>> {
    val baseName = Composer::class.java.name.let { it.substring(0..it.lastIndexOf('.')) }
    val classes = mutableListOf<Class<*>>()
    try {
        classes.add(Class.forName(baseName + "ComposerImpl"))
    } catch (_: Throwable) {}
    try {
        classes.add(Class.forName(baseName + "GapComposer"))
    } catch (_: Throwable) {}
    try {
        classes.add(Class.forName(baseName + "LinkComposer"))
    } catch (_: Throwable) {}
    if (classes.isEmpty()) {
        Log.w(LOG_TAG, "Could not install recomposition hooks")
    }
    return classes
}
