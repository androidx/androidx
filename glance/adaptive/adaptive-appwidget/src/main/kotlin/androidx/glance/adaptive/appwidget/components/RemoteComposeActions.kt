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

package androidx.glance.adaptive.appwidget.components

import android.app.PendingIntent
import android.util.Log
import androidx.compose.remote.creation.compose.action.rememberPendingIntentAction
import androidx.compose.remote.creation.compose.layout.RemoteComposable
import androidx.compose.remote.creation.compose.modifier.RemoteModifier
import androidx.compose.remote.creation.compose.modifier.clickable
import androidx.compose.runtime.Composable
import androidx.glance.adaptive.core.action.GlanceAdaptiveAction
import androidx.glance.adaptive.core.action.toPendingIntent

// Tag length must not exceed 23 characters for pre-API 24 log compatibility.
private const val TAG = "RemoteComposeActions"

/**
 * Turns the [GlanceAdaptiveAction]s drawn for one widget into RemoteCompose `PendingIntent` click
 * modifiers — the RemoteCompose counterpart of [RemoteViewsActions].
 *
 * Components that ignore taps are not given a [clickable] modifier at all, so accessibility
 * services never announce an inert tap target.
 *
 * @param widgetName Name of the widget the components are drawn for, which a
 *   [GlanceAdaptiveAction.CallbackAction] hands to its callback, or `null` when they are not drawn
 *   for a named widget.
 */
internal class RemoteComposeActions(private val widgetName: String? = null) {

    // Deduplicate PendingIntents created within a single render pass (for example, when an
    // AdaptiveRail emits its primary action in both the expanded rail and its collapsed FAB
    // overlay) without retaining global state across updates.
    private val pendingIntentCache = HashMap<GlanceAdaptiveAction, PendingIntent>()

    /**
     * Whether a component with [action] runs it when tapped: [action] is not `null`, and it is not
     * a [GlanceAdaptiveAction.CallbackAction] with no widget name to deliver it to.
     */
    fun isTappable(action: GlanceAdaptiveAction?): Boolean =
        action != null && (widgetName != null || action !is GlanceAdaptiveAction.CallbackAction)

    /**
     * Attaches a `PendingIntent` click action for [action] when [isTappable] is `true`, or returns
     * `this` unchanged when the component should ignore taps.
     */
    @RemoteComposable
    @Composable
    fun RemoteModifier.widgetClickable(action: GlanceAdaptiveAction?): RemoteModifier {
        if (action == null) return this
        if (!isTappable(action)) {
            Log.w(TAG, "Ignoring $action: a callback needs the name of the widget it is drawn for.")
            return this
        }
        val remoteAction = rememberPendingIntentAction { context ->
            val appContext = context.applicationContext ?: context
            val resolvedWidgetName = widgetName.orEmpty()
            synchronized(pendingIntentCache) {
                pendingIntentCache[action]
                    ?: action
                        // Only a callback reads the widget name; widgetId stays null until
                        // TemplateRenderer receives the widget instance it renders for.
                        .toPendingIntent(appContext, resolvedWidgetName)
                        .also { pendingIntentCache[action] = it }
            }
        }
        return clickable(remoteAction)
    }
}
