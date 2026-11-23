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
import androidx.glance.adaptive.appwidget.GlanceAdaptiveWidgetReceiver

/**
 * Sample interactive Keep Checklist widget built with `listTemplate` checkbox items and live
 * check/strikethrough toggling via [ToggleKeepChecklistItemCallback]. Registered with `.forWidget`
 * in [SamplesApplication] so callbacks deliver across all API levels.
 */
class KeepChecklistListWidgetReceiver : GlanceAdaptiveWidgetReceiver() {
    override val widgetName: String = WIDGET_NAME

    override suspend fun onUpdate(context: Context) {
        KeepChecklistListSample.pushLatestUpdate(context, widgetName)
    }

    internal companion object {
        const val WIDGET_NAME = "keep_checklist_list_widget"
    }
}
