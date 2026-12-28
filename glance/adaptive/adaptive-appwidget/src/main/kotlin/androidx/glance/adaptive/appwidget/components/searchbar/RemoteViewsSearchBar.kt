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

package androidx.glance.adaptive.appwidget.components.searchbar

import android.view.Gravity
import android.widget.RemoteViews
import androidx.glance.adaptive.appwidget.R
import androidx.glance.adaptive.appwidget.components.RemoteViewsActions
import androidx.glance.adaptive.appwidget.components.setOptionalText
import androidx.glance.adaptive.core.action.GlanceAdaptiveAction

/**
 * Builds the Quick Actions v2 search bar row: a `40 dp` `primaryContainer` full pill centered
 * inside a `48 dp` touch target, with a `20 dp` `onPrimaryContainer` search glyph and a single-line
 * `14 sp` SemiBold [hint].
 *
 * When [showHint] is `false` (for example, in narrow `W1` cards), the hint text is hidden and the
 * search glyph is centered inside the pill while accessibility services still announce [hint]. Taps
 * are wired on the full `48 dp` container only when [action] is deliverable by [taps]; callers
 * placing this component in a slot should pass `tappable = taps.isTappable(action)` so the host
 * never recycles a tappable search bar into an inert one.
 *
 * @param taps Where the search bar's tap goes, and the context its views are built for.
 * @param hint Resolved text displayed inside the pill (and announced for accessibility).
 * @param action Action to run when tapped, or `null` for an inert search bar.
 * @param showHint Whether to show [hint] beside the search glyph, or center the glyph alone.
 * @return The search bar's [RemoteViews].
 */
internal fun buildSearchBarRemoteViews(
    taps: RemoteViewsActions,
    hint: String,
    action: GlanceAdaptiveAction?,
    showHint: Boolean = true,
): RemoteViews {
    val views =
        RemoteViews(
            taps.context.packageName,
            R.layout.glance_adaptive_appwidget_remoteviews_search_bar,
        )
    val rootId = R.id.glance_adaptive_appwidget_remoteviews_search_bar
    val pillId = R.id.glance_adaptive_appwidget_remoteviews_search_bar_pill
    val hintId = R.id.glance_adaptive_appwidget_remoteviews_search_bar_hint

    views.setInt(
        pillId,
        "setGravity",
        if (showHint) Gravity.CENTER_VERTICAL or Gravity.START else Gravity.CENTER,
    )
    views.setOptionalText(hintId, hint.takeIf { showHint }, SearchBarDefaults.HintTextSize.value)
    views.setContentDescription(rootId, hint)
    taps.pendingIntentFor(action)?.let { views.setOnClickPendingIntent(rootId, it) }
    return views
}
