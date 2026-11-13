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

/** The [RecompositionData] stored per @Composable. */
open class RecompositionData {
    // The number of completed recompositions
    var count = 0
        private set

    // The number of recomposition skips
    var skips = 0
        private set

    /**
     * True while an observed recomposition is in progress and not counted yet.
     *
     * Its state reads are still being recorded, so it is counted when it completes, such that a
     * client does not see it before all its data is recorded. Recompositions that are not observed
     * are counted right away.
     */
    var inProgress = false
        private set

    /**
     * The recomposition number the data is recorded for: the recomposition in progress, or the last
     * counted recomposition.
     */
    val currentRecomposition: Int
        get() = if (inProgress) count + 1 else count

    // True, if the defaults group was started in the current recomposition and not skipped yet
    private var inDefaults = false

    /** A recomposition started, and is counted right away. */
    open fun incrementCount() {
        completeRecomposition()
        count++
        inDefaults = false
    }

    /** A recomposition started, and is counted when it completes with [completeRecomposition]. */
    open fun startRecomposition() {
        completeRecomposition()
        inProgress = true
        inDefaults = false
    }

    /**
     * The recomposition in progress completed.
     *
     * @return true if a recomposition was counted
     */
    fun completeRecomposition(): Boolean {
        if (!inProgress) {
            return false
        }
        inProgress = false
        count++
        return true
    }

    /**
     * The defaults group of the current recomposition was started.
     *
     * The compiler generates a call to skipToGroupEnd when the default parameter calculations are
     * skipped in a recomposition (startDefaults ... skipToGroupEnd ... endDefaults), but the body
     * of the composable is still executed.
     */
    fun startDefaults() {
        inDefaults = true
    }

    /**
     * Composer.skipToGroupEnd was called for the current recomposition. This is a skip, unless the
     * call skips the defaults group.
     *
     * @return true if a skip was counted
     */
    fun skipToGroupEnd(): Boolean {
        if (inDefaults) {
            inDefaults = false
            return false
        }
        if (inProgress) {
            // The recomposition in progress was not counted yet:
            inProgress = false
        } else {
            count--
        }
        skips++
        return true
    }
}
