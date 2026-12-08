/*
 * Copyright 2024 The Android Open Source Project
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

package androidx.compose.ui.graphics.layer

import androidx.collection.MutableScatterSet
import androidx.collection.mutableScatterSetOf
import androidx.compose.ui.graphics.requirePrecondition

/**
 * Helps [GraphicsLayer] implementations to keep track of child layers those layers currently draw.
 */
internal class ChildLayerDependenciesTracker {

    // we will use next two variables when we have 0 or 1 dependencies
    private var dependency: GraphicsLayer? = null
    private var oldDependency: GraphicsLayer? = null
    // otherwise we will allocate a set if we have 2 or more dependencies
    private var dependenciesSet: MutableScatterSet<GraphicsLayer>? = null
    private var oldDependenciesSet: MutableScatterSet<GraphicsLayer>? = null

    private var trackingInProgress = false

    /**
     * Rerun the tracking. it will remember what dependencies we had during the previous run, then
     * will track what dependencies are added via [onDependencyAdded] during this run, compare them
     * and invoke [onDependencyRemoved] on dependencies which were removed.
     */
    inline fun withTracking(onDependencyRemoved: (GraphicsLayer) -> Unit, block: () -> Unit) {
        requirePrecondition(!trackingInProgress) { "Tracking is already in progress" }
        // move current dependencies to old dependencies
        oldDependency = dependency
        dependency = null
        val currentSet = dependenciesSet
        if (currentSet != null && currentSet.isNotEmpty()) {
            // swap sets instead of copying; oldDependenciesSet is guaranteed empty here
            val emptyOldSet = oldDependenciesSet ?: mutableScatterSetOf()
            oldDependenciesSet = currentSet
            dependenciesSet = emptyOldSet
        }
        trackingInProgress = true
        try {
            block()
        } finally {
            trackingInProgress = false

            // invoke [onDependencyRemoved] on dependencies which we had during the previous run,
            // and which weren't added via [onDependencyAdded] during this run.
            // Clear references before invoking callbacks so stale entries aren't retained if a
            // callback throws.
            val removedDependency = oldDependency
            oldDependency = null
            removedDependency?.let(onDependencyRemoved)
            val oldSet = oldDependenciesSet
            if (oldSet != null) {
                if (oldSet.isNotEmpty()) {
                    oldDependenciesSet = null
                    try {
                        oldSet.forEach(onDependencyRemoved)
                    } finally {
                        oldSet.clear()
                        if (oldDependenciesSet == null && dependenciesSet != null) {
                            oldDependenciesSet = oldSet
                        }
                    }
                } else if (dependenciesSet == null) {
                    oldDependenciesSet = null
                }
            }
        }
    }

    /**
     * @return true if this dependency is new (wasn't added during the last tracking or earlier in
     *   the current tracking)
     */
    fun onDependencyAdded(graphicsLayer: GraphicsLayer): Boolean {
        requirePrecondition(trackingInProgress) { "Only add dependencies during a tracking" }

        // add a new dependency, returning false if it was already recorded in this run:
        if (dependenciesSet != null) {
            if (!dependenciesSet!!.add(graphicsLayer)) return false
        } else if (dependency != null) {
            if (dependency === graphicsLayer) return false
            dependenciesSet =
                mutableScatterSetOf<GraphicsLayer>().also {
                    it.add(dependency!!)
                    it.add(graphicsLayer)
                }
            dependency = null
        } else {
            dependency = graphicsLayer
        }

        // check if we had this dependency during the previous run:
        if (oldDependenciesSet != null) {
            // return true if we didn't have this layer in the old set
            return !oldDependenciesSet!!.remove(graphicsLayer)
        } else if (oldDependency !== graphicsLayer) {
            return true // the dependency is new
        } else {
            // we had this dependency in the previous run
            oldDependency = null
            return false
        }
    }

    /** @return true if [graphicsLayer] is a current dependency. */
    fun contains(graphicsLayer: GraphicsLayer): Boolean =
        dependency === graphicsLayer || dependenciesSet?.contains(graphicsLayer) == true

    /** [block] will be executed for each current dependency. */
    inline fun forEachDependency(block: (GraphicsLayer) -> Unit) {
        dependency?.let(block)
        dependenciesSet?.forEach(block)
    }

    /** [block] will be executed for each dependency before removing it. */
    inline fun removeDependencies(block: (GraphicsLayer) -> Unit) {
        // Clear references before invoking [block] so dependencies aren't retained if it throws
        // or re-enters [removeDependencies].
        val removedDependency = dependency
        if (removedDependency != null) {
            dependency = null
            block(removedDependency)
        } else {
            val currentSet = dependenciesSet
            if (currentSet != null && currentSet.isNotEmpty()) {
                if (!trackingInProgress) {
                    dependenciesSet = oldDependenciesSet
                    oldDependenciesSet = null
                } else {
                    dependenciesSet = null
                }
                try {
                    currentSet.forEach(block)
                } finally {
                    currentSet.clear()
                    if (dependenciesSet == null) {
                        if (dependency == null) {
                            dependenciesSet = currentSet
                        }
                    } else if (!trackingInProgress && oldDependenciesSet == null) {
                        oldDependenciesSet = currentSet
                    }
                }
            }
        }
    }
}
