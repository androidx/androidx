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

package androidx.glance.adaptive.wear

import androidx.annotation.VisibleForTesting
import androidx.glance.adaptive.core.templates.GlanceAdaptiveTemplate
import androidx.glance.wear.core.WidgetInstanceId
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Coroutine-safe store managing pushed [GlanceAdaptiveTemplate] payloads in memory.
 *
 * Template payloads are held in memory so push updates can immediately render the latest state,
 * falling back to [GlanceAdaptiveWearWidget.provideTemplate] after process death.
 */
// TODO(b/567223794): Revisit push updates strategy.
internal object WearAdaptiveStore {
    private val mutex = Mutex()

    private class StoredTemplate(val template: GlanceAdaptiveTemplate, val generation: Long)

    private var nextGeneration = 0L

    /**
     * In-memory cache of templates pushed to specific [WidgetInstanceId]s, scoped by `widgetName`.
     */
    private val instanceTemplates =
        mutableMapOf<String, MutableMap<WidgetInstanceId, StoredTemplate>>()

    /** In-memory cache of templates pushed for all instances of a `widgetName`. */
    private val widgetNameTemplates = mutableMapOf<String, StoredTemplate>()

    /**
     * Active in-flight broadcast snapshots per `widgetName` so [removeInstance] records removals
     * that occurred after [putWidgetNameTemplate] cleared `instanceTemplates[widgetName]`.
     */
    private val activeBroadcastSnapshots = mutableMapOf<String, MutableList<WidgetNameSnapshot>>()

    /** Snapshot of cached templates for a single `widgetName` prior to a broadcast write. */
    internal class WidgetNameSnapshot(
        val generation: Long,
        val widgetNameTemplate: GlanceAdaptiveTemplate?,
        val instanceTemplates: Map<WidgetInstanceId, GlanceAdaptiveTemplate>,
        internal val removedDuringBroadcast: MutableSet<WidgetInstanceId> = mutableSetOf(),
    )

    /** Snapshot of a single instance template slot prior to a targeted write. */
    internal class InstanceSnapshot(
        val generation: Long,
        val previousTemplate: GlanceAdaptiveTemplate?,
    )

    /**
     * Stores a [template] pushed for all instances of [widgetName], clearing any older per-instance
     * templates cached for [widgetName] so the broadcast update takes precedence, and returns the
     * previous state for rollback on failure.
     *
     * Callers must pair this with either [restoreWidgetNameTemplateIfMatches] or
     * [completeWidgetNameBroadcast] once the broadcast finishes.
     */
    suspend fun putWidgetNameTemplate(
        widgetName: String,
        template: GlanceAdaptiveTemplate,
    ): WidgetNameSnapshot = mutex.withLock {
        val generation = ++nextGeneration
        val previousTemplate =
            widgetNameTemplates.put(widgetName, StoredTemplate(template, generation))?.template
        val previousInstances =
            instanceTemplates
                .remove(widgetName)
                ?.mapValues { (_, entry) -> entry.template }
                .orEmpty()
        val snapshot =
            WidgetNameSnapshot(
                generation = generation,
                widgetNameTemplate = previousTemplate,
                instanceTemplates = previousInstances,
            )
        activeBroadcastSnapshots.getOrPut(widgetName) { mutableListOf() }.add(snapshot)
        snapshot
    }

    /** Marks an in-flight broadcast write identified by [snapshot] as finished. */
    suspend fun completeWidgetNameBroadcast(widgetName: String, snapshot: WidgetNameSnapshot) {
        mutex.withLock { removeActiveBroadcastSnapshot(widgetName, snapshot) }
    }

    /**
     * Restores [previous] for [widgetName] if the broadcast slot still holds the exact write
     * generation from [previous], leaving any concurrent newer broadcast, per-instance pushes, or
     * instance removals intact.
     */
    suspend fun restoreWidgetNameTemplateIfMatches(
        widgetName: String,
        previous: WidgetNameSnapshot,
    ) {
        mutex.withLock {
            removeActiveBroadcastSnapshot(widgetName, previous)
            if (widgetNameTemplates[widgetName]?.generation != previous.generation) return@withLock
            if (previous.widgetNameTemplate != null) {
                widgetNameTemplates[widgetName] =
                    StoredTemplate(previous.widgetNameTemplate, ++nextGeneration)
            } else {
                widgetNameTemplates.remove(widgetName)
            }
            if (previous.instanceTemplates.isNotEmpty()) {
                val currentInstances = instanceTemplates.getOrPut(widgetName) { mutableMapOf() }
                for ((instanceId, template) in previous.instanceTemplates) {
                    if (
                        instanceId !in currentInstances &&
                            instanceId !in previous.removedDuringBroadcast
                    ) {
                        currentInstances[instanceId] = StoredTemplate(template, ++nextGeneration)
                    }
                }
                if (currentInstances.isEmpty()) {
                    instanceTemplates.remove(widgetName)
                }
            }
        }
    }

    /** Returns the latest [GlanceAdaptiveTemplate] pushed for all instances of [widgetName]. */
    suspend fun getWidgetNameTemplate(widgetName: String): GlanceAdaptiveTemplate? =
        mutex.withLock {
            widgetNameTemplates[widgetName]?.template
        }

    /**
     * Stores a targeted [template] for a specific [instanceId] of [widgetName] and returns a
     * snapshot containing the write generation and previous per-instance template, if any.
     */
    suspend fun putInstanceTemplate(
        widgetName: String,
        instanceId: WidgetInstanceId,
        template: GlanceAdaptiveTemplate,
    ): InstanceSnapshot = mutex.withLock {
        val generation = ++nextGeneration
        val previousTemplate =
            instanceTemplates
                .getOrPut(widgetName) { mutableMapOf() }
                .put(instanceId, StoredTemplate(template, generation))
                ?.template
        InstanceSnapshot(generation = generation, previousTemplate = previousTemplate)
    }

    /**
     * Restores [previous] for [instanceId] of [widgetName] if the slot still holds the exact write
     * generation from [previous] (removing it when [InstanceSnapshot.previousTemplate] is `null`),
     * leaving any concurrent newer push intact.
     */
    suspend fun restoreInstanceTemplateIfMatches(
        widgetName: String,
        instanceId: WidgetInstanceId,
        previous: InstanceSnapshot,
    ) {
        mutex.withLock {
            val perWidget = instanceTemplates[widgetName] ?: return@withLock
            if (perWidget[instanceId]?.generation != previous.generation) return@withLock
            if (previous.previousTemplate != null) {
                perWidget[instanceId] = StoredTemplate(previous.previousTemplate, ++nextGeneration)
            } else {
                perWidget.remove(instanceId)
                if (perWidget.isEmpty()) {
                    instanceTemplates.remove(widgetName)
                }
            }
        }
    }

    /**
     * Returns the latest targeted [GlanceAdaptiveTemplate] for [instanceId] of [widgetName], if
     * any.
     */
    suspend fun getInstanceTemplate(
        widgetName: String,
        instanceId: WidgetInstanceId,
    ): GlanceAdaptiveTemplate? = mutex.withLock {
        instanceTemplates[widgetName]?.get(instanceId)?.template
    }

    /**
     * Removes any cached template entry for [instanceId] of [widgetName] when the widget instance
     * is unpinned.
     */
    suspend fun removeInstance(widgetName: String, instanceId: WidgetInstanceId) {
        mutex.withLock {
            val perWidget = instanceTemplates[widgetName]
            if (perWidget != null) {
                perWidget.remove(instanceId)
                if (perWidget.isEmpty()) {
                    instanceTemplates.remove(widgetName)
                }
            }
            val broadcasts = activeBroadcastSnapshots[widgetName]
            if (broadcasts != null) {
                for (i in broadcasts.indices) {
                    broadcasts[i].removedDuringBroadcast.add(instanceId)
                }
            }
        }
    }

    private fun removeActiveBroadcastSnapshot(widgetName: String, snapshot: WidgetNameSnapshot) {
        val broadcasts = activeBroadcastSnapshots[widgetName] ?: return
        broadcasts.remove(snapshot)
        if (broadcasts.isEmpty()) {
            activeBroadcastSnapshots.remove(widgetName)
        }
    }

    /** Clears all cached in-memory state for testing. */
    @VisibleForTesting
    fun clearForTesting() {
        runBlocking {
            mutex.withLock {
                instanceTemplates.clear()
                widgetNameTemplates.clear()
                activeBroadcastSnapshots.clear()
                nextGeneration = 0L
            }
        }
    }
}
