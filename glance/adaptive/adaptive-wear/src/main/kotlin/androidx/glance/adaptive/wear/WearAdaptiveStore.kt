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

    /**
     * In-memory cache of templates pushed to specific [WidgetInstanceId]s, scoped by `widgetName`.
     */
    private val instanceTemplates =
        mutableMapOf<String, MutableMap<WidgetInstanceId, GlanceAdaptiveTemplate>>()

    /** In-memory cache of templates pushed for all instances of a `widgetName`. */
    private val widgetNameTemplates = mutableMapOf<String, GlanceAdaptiveTemplate>()

    /**
     * Stores a [template] pushed for all instances of [widgetName], clearing any older per-instance
     * templates cached for [widgetName] so the broadcast update takes precedence.
     */
    suspend fun putWidgetNameTemplate(widgetName: String, template: GlanceAdaptiveTemplate) {
        mutex.withLock {
            widgetNameTemplates[widgetName] = template
            instanceTemplates.remove(widgetName)
        }
    }

    /** Returns the latest [GlanceAdaptiveTemplate] pushed for all instances of [widgetName]. */
    suspend fun getWidgetNameTemplate(widgetName: String): GlanceAdaptiveTemplate? =
        mutex.withLock {
            widgetNameTemplates[widgetName]
        }

    /** Stores a targeted [template] for a specific [instanceId] of [widgetName]. */
    suspend fun putInstanceTemplate(
        widgetName: String,
        instanceId: WidgetInstanceId,
        template: GlanceAdaptiveTemplate,
    ) {
        mutex.withLock {
            instanceTemplates.getOrPut(widgetName) { mutableMapOf() }[instanceId] = template
        }
    }

    /**
     * Returns the latest targeted [GlanceAdaptiveTemplate] for [instanceId] of [widgetName], if
     * any.
     */
    suspend fun getInstanceTemplate(
        widgetName: String,
        instanceId: WidgetInstanceId,
    ): GlanceAdaptiveTemplate? = mutex.withLock { instanceTemplates[widgetName]?.get(instanceId) }

    /**
     * Removes any cached template entry for [instanceId] of [widgetName] when the widget instance
     * is unpinned.
     */
    suspend fun removeInstance(widgetName: String, instanceId: WidgetInstanceId) {
        mutex.withLock {
            val perWidget = instanceTemplates[widgetName] ?: return@withLock
            perWidget.remove(instanceId)
            if (perWidget.isEmpty()) {
                instanceTemplates.remove(widgetName)
            }
        }
    }

    /** Clears all cached in-memory state for testing. */
    @VisibleForTesting
    fun clearForTesting() {
        runBlocking {
            mutex.withLock {
                instanceTemplates.clear()
                widgetNameTemplates.clear()
            }
        }
    }
}
