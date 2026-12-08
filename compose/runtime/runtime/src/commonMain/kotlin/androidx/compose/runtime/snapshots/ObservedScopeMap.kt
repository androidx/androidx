/*
 * Copyright 2026 The Android Open Source Project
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

package androidx.compose.runtime.snapshots

import androidx.collection.MutableObjectIntMap
import androidx.collection.MutableObjectList
import androidx.collection.MutableScatterMap
import androidx.collection.MutableScatterSet
import androidx.collection.mutableObjectListOf
import androidx.compose.runtime.ComputedState
import androidx.compose.runtime.DerivedState
import androidx.compose.runtime.collection.ScopeMap
import androidx.compose.runtime.collection.fastForEach

/** Connects observed values to scopes for each [onChanged] callback. */
@Suppress("UNCHECKED_CAST")
internal class ObservedScopeMap(val onChanged: (Any) -> Unit) {
    /** Currently observed scope. */
    private var currentScope: Any? = null

    /**
     * key: State reads observed in current scope. value: [currentToken] at the time the read was
     * observed in.
     */
    private var currentScopeReads: MutableObjectIntMap<Any>? = null

    /**
     * Token for current observation cycle; usually corresponds to snapshot ID at the time when
     * observation started.
     */
    private var currentToken: Int = -1

    /**
     * Counter for the first time reads during [observe]. Used to skip [clearObsoleteStateReads]
     * when no new states are present.
     */
    private var currentFirstReadCount = 0

    /** Values that have been read during the scope's [SnapshotStateObserver.observeReads]. */
    private var _valueToScopes: ScopeMap<Any, Any>? = null
    private val valueToScopes
        get() = _valueToScopes ?: ScopeMap<Any, Any>().also { _valueToScopes = it }

    /** Reverse index (scope -> values) for faster scope invalidation. */
    private var _scopeToValues: MutableScatterMap<Any, MutableObjectIntMap<Any>>? = null
    private val scopeToValues
        get() =
            _scopeToValues
                ?: MutableScatterMap<Any, MutableObjectIntMap<Any>>().also { _scopeToValues = it }

    /** Scopes that were invalidated during previous apply step. */
    private var _invalidated: MutableScatterSet<Any>? = null
    private val invalidated
        get() = _invalidated ?: MutableScatterSet<Any>().also { _invalidated = it }

    /** Reusable vector for re-recording states inside [recordInvalidation]. */
    private var _statesToReread: MutableObjectList<IndirectState<*>>? = null
    private val statesToReread
        get() =
            _statesToReread ?: mutableObjectListOf<IndirectState<*>>().also { _statesToReread = it }

    // derived state handling

    /** Observer for derived state recalculation. */
    private val derivedStateObserver =
        object : IndirectStateObserver {
            /**
             * The number of times that [currentComputedState] appears on the calculation stack.
             * This is usually 1 when [currentComputedState] is non-null, but may increment if the
             * calculation lambda is re-entrant and reads the outer state while it computes itself.
             */
            private var currentComputedStateReentrantDepth = 0

            override fun start(state: IndirectState<*>) {
                if (state is DerivedState<*>) {
                    deriveStateScopeCount++
                } else if (state === currentComputedState) {
                    currentComputedStateReentrantDepth++
                }
            }

            override fun done(state: IndirectState<*>, calculatedValue: Any?) {
                if (state is DerivedState<*>) {
                    deriveStateScopeCount--
                } else if (
                    state === currentComputedState && --currentComputedStateReentrantDepth == 0
                ) {
                    recordedIndirectStateValues[state] = calculatedValue
                    currentComputedState = null
                }
            }
        }

    /**
     * Guards reentrant apply notifications from accessing derived state list. This avoids
     * b/435655844 without modifying how derived state behaves internally.
     */
    private var readingIndirectStates = false

    /**
     * Counter for skipping reads inside derived states. If count is > 0, read happens inside a
     * derived state. Reads for derived states are exposed via [DerivedState.Record.dependencies].
     */
    private var deriveStateScopeCount = 0

    /** The outermost [ComputedState] that is currently being calculated. */
    private var currentComputedState: ComputedState<*>? = null

    /** Invalidation index from state objects to derived states reading them. */
    private var _dependencyToIndirectStates: ScopeMap<Any, IndirectState<*>>? = null
    private val dependencyToIndirectStates
        get() =
            _dependencyToIndirectStates
                ?: ScopeMap<Any, IndirectState<*>>().also { _dependencyToIndirectStates = it }

    /** Last derived state value recorded during read. */
    private var _recordedIndirectStateValues: MutableScatterMap<IndirectState<*>, Any?>? = null
    private val recordedIndirectStateValues
        get() =
            _recordedIndirectStateValues
                ?: MutableScatterMap<IndirectState<*>, Any?>().also {
                    _recordedIndirectStateValues = it
                }

    fun recordRead(value: Any) {
        val scope = currentScope!!
        recordRead(
            value = value,
            currentToken = currentToken,
            currentScope = scope,
            recordedValues =
                currentScopeReads
                    ?: MutableObjectIntMap<Any>().also {
                        currentScopeReads = it
                        scopeToValues[scope] = it
                    },
        )
    }

    /** Record that [value] was read in [currentScope]. */
    private fun recordRead(
        value: Any,
        currentToken: Int,
        currentScope: Any,
        recordedValues: MutableObjectIntMap<Any>,
    ) {
        if (deriveStateScopeCount > 0) {
            // Reads coming from derivedStateOf block
            return
        }

        val currentComputedState = currentComputedState
        if (currentComputedState != null) {
            recordReadInComputedState(value, currentComputedState)
            return
        }

        val previousToken = recordedValues.put(value, currentToken, -1)
        val isFirstReadInScope = previousToken != currentToken
        if (isFirstReadInScope) {
            currentFirstReadCount++
        }

        if (value is DerivedState<*> && isFirstReadInScope) {
            val record = value.currentRecord
            // re-read the value before removing dependencies, in case the new value wasn't read
            recordedIndirectStateValues[value] = record.currentValue

            val dependencyToIndirectStates = dependencyToIndirectStates

            dependencyToIndirectStates.removeScope(value)
            record.dependencies.forEach { dependency, _ ->
                if (dependency is StateObjectImpl) {
                    dependency.recordReadIn(ReaderKind.SnapshotStateObserver)
                }
                dependencyToIndirectStates.add(dependency, value)
            }
        } else if (value is ComputedState<*>) {
            // The calculation of the computed state immediately follows this read, and we're not
            // already inside another computed state read. Record subsequent reads as dependencies
            // of this state, including when it was already read in this scope.
            if (isFirstReadInScope) {
                _dependencyToIndirectStates?.removeScope(value)
            }
            this.currentComputedState = value
        }

        if (previousToken == -1) {
            if (value is StateObjectImpl) {
                value.recordReadIn(ReaderKind.SnapshotStateObserver)
            }
            valueToScopes.add(value, currentScope)
        }
    }

    private fun recordReadInComputedState(value: Any, computedState: ComputedState<*>) {
        if (value is StateObjectImpl) {
            value.recordReadIn(ReaderKind.SnapshotStateObserver)
        }
        dependencyToIndirectStates.add(value, computedState)
        if (value is DerivedState<*>) {
            val record = value.currentRecord
            record.dependencies.forEach { dependency, _ ->
                if (dependency is StateObjectImpl) {
                    dependency.recordReadIn(ReaderKind.SnapshotStateObserver)
                }
                dependencyToIndirectStates.add(dependency, computedState)
            }
        }
    }

    /** Setup new scope for state read observation, observe them, and cleanup afterwards. */
    fun observe(scope: Any, readObserver: (Any) -> Unit, block: () -> Unit) {
        val previousScope = currentScope
        val previousReads = currentScopeReads
        val previousToken = currentToken
        val previousFirstReadCount = currentFirstReadCount

        currentScope = scope
        currentScopeReads = _scopeToValues?.get(scope)
        if (currentToken == -1) {
            currentToken = currentSnapshot().snapshotId.hashCode()
        }
        currentFirstReadCount = 0

        observeIndirectStateRecalculations(derivedStateObserver) {
            Snapshot.observeInternal(readObserver, null, block)
        }

        val scopeReads = currentScopeReads
        if (scopeReads != null && currentFirstReadCount != scopeReads.size) {
            clearObsoleteStateReads(currentScope!!)
        }

        currentScope = previousScope
        // Restore currentScopeReads in case nested observation of the same scope already
        // allocated them.
        currentScopeReads =
            if (previousReads == null && previousScope != null) {
                _scopeToValues?.get(previousScope)
            } else {
                previousReads
            }
        currentToken = previousToken
        currentFirstReadCount = previousFirstReadCount
    }

    private fun clearObsoleteStateReads(scope: Any) {
        val currentToken = currentToken
        currentScopeReads?.removeIf { value, token ->
            (token != currentToken).also { willRemove ->
                if (willRemove) {
                    removeObservation(scope, value)
                }
            }
        }
    }

    /** Clear observations for [scope]. */
    fun clearScopeObservations(scope: Any) {
        val recordedValues = _scopeToValues?.remove(scope) ?: return
        recordedValues.forEach { value, _ -> removeObservation(scope, value) }
    }

    /** Remove observations in scopes matching [predicate]. */
    fun removeScopeIf(predicate: (scope: Any) -> Boolean) {
        _scopeToValues?.removeIf { scope, valueSet ->
            predicate(scope).also { willRemove ->
                if (willRemove) {
                    valueSet.forEach { value, _ -> removeObservation(scope, value) }
                }
            }
        }
    }

    fun hasScopeObservations(): Boolean = _scopeToValues?.isNotEmpty() == true

    private fun removeObservation(scope: Any, value: Any) {
        val valueToScopes = _valueToScopes ?: return
        valueToScopes.remove(value, scope)
        if (value is IndirectState<*> && value !in valueToScopes) {
            _dependencyToIndirectStates?.removeScope(value)
            _recordedIndirectStateValues?.remove(value)
        }
    }

    /** Clear all observations. */
    fun clear() {
        _valueToScopes?.clear()
        _scopeToValues?.clear()
        _dependencyToIndirectStates?.clear()
        _recordedIndirectStateValues?.clear()
    }

    /**
     * Record scope invalidation for given set of values.
     *
     * @return whether any scopes observe changed values
     */
    fun recordInvalidation(changes: Set<Any>): Boolean {
        val valueToScopes = _valueToScopes
        if (
            valueToScopes == null || valueToScopes.size == 0 || _scopeToValues?.isEmpty() != false
        ) {
            return false
        }

        var hasValues = false

        val dependencyToIndirectStates = _dependencyToIndirectStates
        val recordedIndirectStateValues = _recordedIndirectStateValues

        changes.fastForEach { value ->
            if (value is StateObjectImpl && !value.isReadIn(ReaderKind.SnapshotStateObserver)) {
                return@fastForEach
            }

            if (
                !readingIndirectStates &&
                    dependencyToIndirectStates != null &&
                    value in dependencyToIndirectStates
            ) {
                readingIndirectStates = true
                try {
                    // Find indirect state that is invalidated by this change
                    dependencyToIndirectStates.forEachScopeOf(value) { indirectState ->
                        indirectState as IndirectState<Any?>
                        val previousValue = recordedIndirectStateValues?.get(indirectState)

                        // Invalidate only if currentValue is different than observed on read
                        if (indirectState.isInvalidFor(previousValue)) {
                            valueToScopes.forEachScopeOf(indirectState) { scope ->
                                invalidated.add(scope)
                                hasValues = true
                            }
                        } else {
                            // Re-read state to ensure its dependencies are up-to-date
                            statesToReread.add(indirectState)
                        }
                    }
                } finally {
                    readingIndirectStates = false
                }
            }

            valueToScopes.forEachScopeOf(value) { scope ->
                invalidated.add(scope)
                hasValues = true
            }
        }

        if (!readingIndirectStates) {
            val statesToReread = _statesToReread
            if (statesToReread != null && statesToReread.isNotEmpty()) {
                statesToReread.forEach { rereadIndirectState(it) }
                statesToReread.clear()
            }
        }

        return hasValues
    }

    private fun rereadIndirectState(indirectState: IndirectState<*>) {
        val scopeToValues = scopeToValues
        val token = currentSnapshot().snapshotId.hashCode()
        if (indirectState is ComputedState<*>) {
            val dependencyToIndirectStates = dependencyToIndirectStates
            dependencyToIndirectStates.removeScope(indirectState)
            Snapshot.observeInternal({ dependency ->
                recordReadInComputedState(dependency, indirectState)
            }) {
                recordedIndirectStateValues[indirectState] = indirectState.value
            }
            valueToScopes.forEachScopeOf(indirectState) { scope ->
                val recordedValues = scopeToValues.getOrPut(scope) { MutableObjectIntMap() }
                recordedValues.put(indirectState, token, -1)
            }
        } else {
            valueToScopes.forEachScopeOf(indirectState) { scope ->
                recordRead(
                    value = indirectState,
                    currentToken = token,
                    currentScope = scope,
                    recordedValues = scopeToValues.getOrPut(scope) { MutableObjectIntMap() },
                )
            }
        }
    }

    /** Call [onChanged] for previously invalidated scopes. */
    fun notifyInvalidatedScopes() {
        val invalidated = _invalidated ?: return
        if (invalidated.isNotEmpty()) {
            invalidated.forEach(onChanged)
            invalidated.clear()
        }
    }
}
