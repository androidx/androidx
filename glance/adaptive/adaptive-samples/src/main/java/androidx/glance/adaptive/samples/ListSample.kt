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

package androidx.glance.adaptive.samples

import android.content.Context
import android.os.Bundle
import androidx.annotation.DrawableRes
import androidx.glance.adaptive.appwidget.GlanceAdaptiveWidgetManager
import androidx.glance.adaptive.core.action.GlanceAdaptiveAction
import androidx.glance.adaptive.core.templates.list.ListTemplate

/**
 * Shared tap actions, semantic widget IDs, quick-action metadata, and update helper of the List
 * demo widgets.
 *
 * Every item and header button opens [AdaptiveDemoActivity] with its label in [EXTRA_LIST_ACTION],
 * and the activity shows that label so each tap can be verified on the device.
 */
internal object ListSample {

    /** Extra of [AdaptiveDemoActivity] naming the List item or button that was tapped. */
    const val EXTRA_LIST_ACTION = "androidx.glance.adaptive.samples.LIST_ACTION"

    /**
     * Semantic `widgetId` for scrollable List demo widgets (also the default when added from the
     * system widget picker with a library-generated `widgetId`).
     */
    const val WIDGET_ID_SCROLLABLE = "list_scrollable"

    /**
     * Semantic `widgetId` for non-scrollable List demo widgets (fixed height-sliced mode, XR / Auto
     * / Lockscreen style).
     */
    const val WIDGET_ID_STATIC = "list_static"

    /** Returns the semantic `widgetId` encoding [isScrollable] for `requestPin`. */
    fun widgetId(isScrollable: Boolean): String =
        if (isScrollable) WIDGET_ID_SCROLLABLE else WIDGET_ID_STATIC

    /**
     * Resolves whether a List demo widget instance with [widgetId] scrolls vertically (`true`, the
     * default for picker-added widgets with library-generated IDs) or slices non-scrollably
     * (`false`, for [WIDGET_ID_STATIC]).
     */
    fun isScrollable(widgetId: String): Boolean = widgetId != WIDGET_ID_STATIC

    /** Quick-action button metadata shared by the Keep Notes and Keep Checklist demo widgets. */
    data class QuickAction(
        @DrawableRes val iconRes: Int,
        val label: String,
        val sensitiveLabel: String,
    )

    /** Four quick actions shared by the Keep Notes and Keep Checklist widgets. */
    fun keepQuickActions(): List<QuickAction> =
        listOf(
            QuickAction(R.drawable.quick_actions_glyph_add, "New note", "Add"),
            QuickAction(R.drawable.ic_checklist, "New checklist", "Checklist"),
            QuickAction(R.drawable.ic_mic, "Voice note", "Voice"),
            QuickAction(R.drawable.ic_brush, "Drawing note", "Draw"),
        )

    /** What tapping the List item or button labelled [label] does. */
    fun action(label: String): GlanceAdaptiveAction =
        GlanceAdaptiveAction.LaunchAction<AdaptiveDemoActivity>(
            Bundle().apply { putString(EXTRA_LIST_ACTION, label) }
        )

    /**
     * Pushes a [ListTemplate] update to every active instance of [widgetName], preserving each
     * instance's scrollability from its semantic `widgetId` (or pushing a default scrollable update
     * when no active instances are tracked yet and [skipWhenEmpty] is `false`).
     */
    suspend fun pushListUpdate(
        context: Context,
        widgetName: String,
        skipWhenEmpty: Boolean = false,
        buildPayload: (isScrollable: Boolean) -> ListTemplate,
    ) {
        val manager = GlanceAdaptiveWidgetManager(context)
        val instances = manager.getActiveInstances(widgetName)
        if (instances.isEmpty()) {
            if (!skipWhenEmpty) {
                manager.pushUpdate(widgetName = widgetName, currentData = buildPayload(true))
            }
            return
        }
        val idsByScrollable = instances.groupBy({ isScrollable(it.widgetId) }, { it.widgetId })
        for ((scrollable, widgetIds) in idsByScrollable) {
            manager.pushUpdate(
                widgetName = widgetName,
                widgetIds = widgetIds.toSet(),
                currentData = buildPayload(scrollable),
            )
        }
    }
}
