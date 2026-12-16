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
import android.os.Build
import android.os.Bundle
import androidx.glance.adaptive.core.action.GlanceAdaptiveAction
import androidx.glance.adaptive.core.action.GlanceAdaptiveActionCallback
import androidx.glance.adaptive.core.templates.TemplateIcon
import androidx.glance.adaptive.core.templates.list.ListItemStyle
import androidx.glance.adaptive.core.templates.list.ListTemplate
import androidx.glance.adaptive.core.templates.list.listTemplate
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Shared Keep Checklist [listTemplate] data, persistent checked state, and live-toggle callback
 * pushed by [KeepChecklistListWidgetReceiver] and [KeepChecklistListRemoteViewsWidgetReceiver].
 *
 * Checked state is stored in a single app-wide preference entry shared across active Keep Checklist
 * instances (including side-by-side RemoteCompose and RemoteViews widgets) until per-instance
 * `widgetId` delivery lands in callbacks (`b/580007927`).
 */
internal object KeepChecklistListSample {

    const val EXTRA_ITEM_ID = "androidx.glance.adaptive.samples.KEEP_CHECKLIST_ITEM_ID"
    private const val PREFS_NAME = "keep_checklist_sample_prefs"
    private const val KEY_CHECKED_IDS = "checked_ids"
    private val DEFAULT_CHECKED_IDS = setOf("salt")
    private val prefsLock = Any()
    private val updateMutex = Mutex()

    private data class ChecklistItemData(val id: String, val label: String)

    private fun checklistItems(): List<ChecklistItemData> =
        listOf(
            ChecklistItemData("flour", "400g bread flour"),
            ChecklistItemData("salt", "8g salt"),
            ChecklistItemData("water", "300g warm water"),
            ChecklistItemData("lemon", "1/8 tsp lemon juice"),
            ChecklistItemData("dusting", "Extra flour (dusting)"),
            ChecklistItemData("yeast", "2g instant yeast"),
        )

    fun checkedIds(context: Context): Set<String> =
        synchronized(prefsLock) {
            val appContext = context.applicationContext ?: context
            val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val stored = prefs.getStringSet(KEY_CHECKED_IDS, null) ?: return DEFAULT_CHECKED_IDS
            stored.toSet()
        }

    fun toggleChecked(context: Context, itemId: String): Set<String> =
        synchronized(prefsLock) {
            val appContext = context.applicationContext ?: context
            val updated = checkedIds(appContext).toMutableSet()
            if (!updated.remove(itemId)) {
                updated.add(itemId)
            }
            appContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putStringSet(KEY_CHECKED_IDS, updated)
                .apply()
            updated.toSet()
        }

    /**
     * Serializes widget updates with [updateMutex] and re-reads the latest persisted [checkedIds]
     * inside the lock so rapid checkbox taps and `onUpdate` calls cannot overwrite newer state out
     * of order.
     */
    suspend fun pushLatestUpdate(
        context: Context,
        widgetName: String,
        skipWhenEmpty: Boolean = false,
    ) {
        val appContext = context.applicationContext ?: context
        updateMutex.withLock {
            val latestChecked = checkedIds(appContext)
            ListSample.pushListUpdate(
                context = appContext,
                widgetName = widgetName,
                skipWhenEmpty = skipWhenEmpty,
            ) { isScrollable ->
                keepChecklistPayload(isScrollable = isScrollable, checkedIds = latestChecked)
            }
        }
    }

    fun keepChecklistPayload(
        isScrollable: Boolean = true,
        checkedIds: Set<String> = DEFAULT_CHECKED_IDS,
    ): ListTemplate = listTemplate {
        scrollable(isScrollable)
        title { text("Keep") }
        actions {
            ListSample.keepQuickActions().forEach { quickAction ->
                action(TemplateIcon.fromResource(quickAction.iconRes), quickAction.label) {
                    sensitive(quickAction.sensitiveLabel)
                    onClick(ListSample.action(quickAction.label))
                }
            }
        }
        items {
            item("Low-Knead Bread Recipe") {
                sensitive("Checklist")
                style(ListItemStyle.Uncontained)
            }
            checklistItems().forEach { entry ->
                val checked = entry.id in checkedIds
                checkboxItem(entry.label, isChecked = checked) {
                    sensitive("Checklist item")
                    onClick(
                        GlanceAdaptiveAction.CallbackAction<ToggleKeepChecklistItemCallback>(
                            Bundle().apply { putString(EXTRA_ITEM_ID, entry.id) }
                        )
                    )
                }
            }
        }
    }
}

/**
 * Toggles a checklist item's checked and strikethrough state live across active Keep Checklist
 * widget instances (both default and RemoteViews comparison receivers).
 */
class ToggleKeepChecklistItemCallback : GlanceAdaptiveActionCallback {
    override suspend fun onAction(
        context: Context,
        widgetName: String,
        widgetId: String?,
        parameters: Bundle,
    ) {
        val itemId = parameters.getString(KeepChecklistListSample.EXTRA_ITEM_ID) ?: return
        KeepChecklistListSample.toggleChecked(context, itemId)
        val receiverNames = buildList {
            add(KeepChecklistListWidgetReceiver.WIDGET_NAME)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN) {
                add(KeepChecklistListRemoteViewsWidgetReceiver.WIDGET_NAME)
            }
        }
        for (targetWidgetName in receiverNames) {
            KeepChecklistListSample.pushLatestUpdate(
                context = context,
                widgetName = targetWidgetName,
                skipWhenEmpty = targetWidgetName != widgetName,
            )
        }
    }
}
