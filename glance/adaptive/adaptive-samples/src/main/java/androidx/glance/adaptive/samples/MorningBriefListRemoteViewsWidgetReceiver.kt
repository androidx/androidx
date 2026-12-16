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
 * Side-by-side RemoteViews Morning Brief widget enabled on API 37+ so it can be compared against
 * [MorningBriefListWidgetReceiver]'s RemoteCompose output. Registered with
 * `RemoteViewsMatrixRenderer` in [SamplesApplication].
 */
class MorningBriefListRemoteViewsWidgetReceiver : GlanceAdaptiveWidgetReceiver() {
    override val widgetName: String = WIDGET_NAME

    override suspend fun onUpdate(context: Context) {
        ListSample.pushListUpdate(context, widgetName) { isScrollable ->
            MorningBriefListSample.morningBriefPayload(isScrollable = isScrollable)
        }
    }

    internal companion object {
        const val WIDGET_NAME = "morning_brief_list_remoteviews_widget"
    }
}
