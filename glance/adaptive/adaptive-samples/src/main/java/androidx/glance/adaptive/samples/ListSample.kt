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
import android.util.Log
import androidx.annotation.DrawableRes
import androidx.glance.adaptive.appwidget.GlanceAdaptiveWidgetManager
import androidx.glance.adaptive.core.action.GlanceAdaptiveAction
import androidx.glance.adaptive.core.action.GlanceAdaptiveActionCallback
import androidx.glance.adaptive.core.templates.TemplateIcon
import androidx.glance.adaptive.core.templates.list.ListItemStyle
import androidx.glance.adaptive.core.templates.list.ListTemplate
import androidx.glance.adaptive.core.templates.list.ListTemplateScope
import androidx.glance.adaptive.core.templates.list.listTemplate
import androidx.glance.adaptive.wear.GlanceAdaptiveWidgetManager as WearAdaptiveWidgetManager
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

private const val LIST_SAMPLE_TAG = "ListSampleAction"
private const val WEAR_AGENDA_ITEM_COUNT = 3

/**
 * Shared tap actions, semantic widget IDs, quick-action metadata, update helpers, and Wear OS
 * interactive agenda payloads for the List demo widgets.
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

    private val activeEventIndex = AtomicInteger(0)
    private val isTaskChecked = AtomicBoolean(false)

    /** Returns the semantic `widgetId` encoding [isScrollable] for `requestPin`. */
    fun widgetId(isScrollable: Boolean): String =
        if (isScrollable) WIDGET_ID_SCROLLABLE else WIDGET_ID_STATIC

    /**
     * Resolves whether a List demo widget instance with [widgetId] scrolls vertically (`true`, the
     * default for picker-added widgets with library-generated IDs) or slices non-scrollably
     * (`false`, for [WIDGET_ID_STATIC]).
     */
    fun isScrollable(widgetId: String): Boolean = widgetId != WIDGET_ID_STATIC

    /** Quick-action button metadata shared by the Notes and Checklist demo widgets. */
    data class QuickAction(
        @DrawableRes val iconRes: Int,
        val label: String,
        val sensitiveLabel: String,
    )

    /** Four quick actions shared by the Notes and Checklist widgets. */
    fun notesQuickActions(): List<QuickAction> =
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

    /** Static default Wear agenda payload used for previews and initial widget state. */
    val SampleData: ListTemplate = buildWearSampleData(activeIndex = 0, taskChecked = false)

    /** Headerless Wear checklist sample exercising two-row Large layouts and checkbox rows. */
    val ChecklistSampleData: ListTemplate = listTemplate {
        items {
            checkboxItem("Review Wear layouts", isChecked = true) {
                onClick(GlanceAdaptiveAction.CallbackAction<ToggleListTaskActionCallback>())
            }
            checkboxItem("Upload emulator shots", isChecked = false) {
                onClick(GlanceAdaptiveAction.CallbackAction<ToggleListTaskActionCallback>())
            }
        }
    }

    /** Returns the current interactive Wear agenda payload reflecting any callback taps. */
    fun currentSampleData(): ListTemplate =
        buildWearSampleData(
            activeIndex = activeEventIndex.get(),
            taskChecked = isTaskChecked.get(),
        )

    /** Advances the featured Wear agenda item and returns the updated [ListTemplate]. */
    fun cycleEvent(): ListTemplate {
        val next = activeEventIndex.updateAndGet { (it + 1) % WEAR_AGENDA_ITEM_COUNT }
        return buildWearSampleData(activeIndex = next, taskChecked = isTaskChecked.get())
    }

    /** Toggles the Wear checklist task completion state and returns the updated [ListTemplate]. */
    fun toggleTaskChecked(): ListTemplate {
        var next: Boolean
        do {
            val current = isTaskChecked.get()
            next = !current
        } while (!isTaskChecked.compareAndSet(current, next))
        return buildWearSampleData(activeIndex = activeEventIndex.get(), taskChecked = next)
    }

    private fun buildWearSampleData(activeIndex: Int, taskChecked: Boolean): ListTemplate =
        listTemplate {
            leading { icon(TemplateIcon.fromResource(R.drawable.ic_list_wear_widget)) }
            title { text("Oct 6, TUE") }
            compactTitle("10/6")
            trailing {
                iconButton(
                    TemplateIcon.fromResource(R.drawable.quick_actions_glyph_add),
                    "Next agenda item",
                ) {
                    onClick(GlanceAdaptiveAction.CallbackAction<CycleListEventActionCallback>())
                }
            }
            items {
                for (offset in 0 until WEAR_AGENDA_ITEM_COUNT) {
                    addWearAgendaItem(
                        index = (activeIndex + offset) % WEAR_AGENDA_ITEM_COUNT,
                        taskChecked = taskChecked,
                    )
                }
            }
        }

    private fun ListTemplateScope.ItemsScope.addWearAgendaItem(index: Int, taskChecked: Boolean) {
        when (index) {
            0 ->
                item("Widget Weekly Sync") {
                    subtitle("10:30 - 11:30")
                    trailingChip("Now")
                    style(ListItemStyle.Focused)
                    onClick(action("Widget Weekly Sync"))
                }
            1 ->
                item("Design Review") {
                    subtitle("1:00 - 2:00")
                    trailingChip("Next")
                    style(ListItemStyle.Focused)
                    onClick(action("Design Review"))
                }
            else ->
                checkboxItem("Share demo build", isChecked = taskChecked) {
                    onClick(GlanceAdaptiveAction.CallbackAction<ToggleListTaskActionCallback>())
                }
        }
    }
}

/**
 * [GlanceAdaptiveActionCallback] triggered by the Wear List sample header action button to cycle
 * the featured agenda item and push an update to active Wear placements.
 */
class CycleListEventActionCallback : GlanceAdaptiveActionCallback {
    override suspend fun onAction(
        context: Context,
        widgetName: String,
        widgetId: String?,
        parameters: Bundle,
    ) {
        val updated = ListSample.cycleEvent()
        Log.i(LIST_SAMPLE_TAG, "Cycled agenda for $widgetName (widgetId=$widgetId)")
        WearAdaptiveWidgetManager(context)
            .pushUpdate(widgetName = widgetName, currentData = updated)
    }
}

/**
 * [GlanceAdaptiveActionCallback] triggered by tapping a checkbox item in the Wear List sample to
 * toggle completion state and push an update to active Wear placements.
 */
class ToggleListTaskActionCallback : GlanceAdaptiveActionCallback {
    override suspend fun onAction(
        context: Context,
        widgetName: String,
        widgetId: String?,
        parameters: Bundle,
    ) {
        val updated = ListSample.toggleTaskChecked()
        Log.i(LIST_SAMPLE_TAG, "Toggled task for $widgetName (widgetId=$widgetId)")
        WearAdaptiveWidgetManager(context)
            .pushUpdate(widgetName = widgetName, currentData = updated)
    }
}
