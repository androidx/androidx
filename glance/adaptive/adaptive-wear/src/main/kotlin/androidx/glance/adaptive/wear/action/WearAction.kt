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

package androidx.glance.adaptive.wear.action

import android.util.Log
import androidx.compose.remote.creation.compose.action.RemoteAction
import androidx.compose.remote.creation.compose.action.rememberPendingIntentAction
import androidx.compose.remote.creation.compose.layout.RemoteComposable
import androidx.compose.remote.creation.compose.modifier.RemoteModifier
import androidx.compose.remote.creation.compose.modifier.clickable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.glance.adaptive.core.action.GlanceAdaptiveAction
import androidx.glance.adaptive.core.action.toPendingIntent

private const val TAG = "WearAction"

/**
 * Widget identity provided via [LocalWearWidgetActionContext] for resolving [GlanceAdaptiveAction]s
 * inside a Wear OS RemoteCompose composition.
 *
 * Provided automatically by [androidx.glance.adaptive.wear.GlanceAdaptiveWearWidget] when wrapping
 * a rendered document so template renderers do not need to thread [widgetName] or [widgetId]
 * through every component.
 *
 * @property widgetName Logical widget identifier matching `GlanceAdaptiveWearWidget.widgetName`, or
 *   `null` outside a widget render (such as previews).
 * @property widgetId Logical widget instance identifier matching
 *   `WidgetInstanceId.flattenToString`, or `null` when unknown.
 */
internal data class WearWidgetActionContext(
    val widgetName: String? = null,
    val widgetId: String? = null,
) {
    /**
     * Returns `true` when [action] can be executed on tap in this context: [action] is non-null,
     * and it is not a [GlanceAdaptiveAction.CallbackAction] without a non-blank [widgetName].
     */
    fun isTappable(action: GlanceAdaptiveAction?): Boolean =
        action != null &&
            (!widgetName.isNullOrBlank() || action !is GlanceAdaptiveAction.CallbackAction)
}

/**
 * CompositionLocal carrying the [WearWidgetActionContext] of the currently rendered Wear widget.
 */
internal val LocalWearWidgetActionContext = staticCompositionLocalOf { WearWidgetActionContext() }

/**
 * Returns `true` when [action] can be executed on tap in the current
 * [LocalWearWidgetActionContext].
 */
@Composable
@ReadOnlyComposable
internal fun isWearActionTappable(action: GlanceAdaptiveAction?): Boolean =
    LocalWearWidgetActionContext.current.isTappable(action)

/**
 * Attaches a `PendingIntent`-backed click modifier for [action] using the current
 * [LocalWearWidgetActionContext] when [isWearActionTappable] is `true`, or returns `this` unchanged
 * when the component should ignore taps so accessibility services do not announce an inert tap
 * target.
 */
@RemoteComposable
@Composable
internal fun RemoteModifier.wearClickable(action: GlanceAdaptiveAction?): RemoteModifier {
    if (action == null) return this
    val actionContext = LocalWearWidgetActionContext.current
    if (!actionContext.isTappable(action)) {
        val actionName =
            (action as? GlanceAdaptiveAction.CallbackAction)?.actionCallbackClass?.name
                ?: action.javaClass.name
        Log.w(
            TAG,
            "Ignoring $actionName: a callback needs the name of the widget it is drawn for.",
        )
        return this
    }
    return clickable(
        action.toWearAction(
            widgetName = actionContext.widgetName,
            widgetId = actionContext.widgetId,
        )
    )
}

/**
 * Converts this [GlanceAdaptiveAction] into a RemoteCompose [RemoteAction] backed by
 * [rememberPendingIntentAction].
 *
 * Defaults [widgetName] and [widgetId] from [LocalWearWidgetActionContext].
 *
 * @param widgetName The logical widget identifier matching `GlanceAdaptiveWearWidget.widgetName`
 *   (required to be non-blank for [GlanceAdaptiveAction.CallbackAction]).
 * @param widgetId Optional logical instance identifier associated with the target widget.
 * @return A RemoteCompose [RemoteAction] that dispatches the [GlanceAdaptiveAction] when triggered.
 * @throws IllegalArgumentException if this is a [GlanceAdaptiveAction.CallbackAction] and
 *   [widgetName] is `null` or blank.
 */
@RemoteComposable
@Composable
internal fun GlanceAdaptiveAction.toWearAction(
    widgetName: String? = LocalWearWidgetActionContext.current.widgetName,
    widgetId: String? = LocalWearWidgetActionContext.current.widgetId,
): RemoteAction {
    if (this is GlanceAdaptiveAction.CallbackAction) {
        require(!widgetName.isNullOrBlank()) { "CallbackAction requires a non-blank widgetName." }
    }
    return rememberPendingIntentAction { context ->
        toPendingIntent(
            context = context,
            widgetName = widgetName.orEmpty(),
            widgetId = widgetId,
        )
    }
}
