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

package androidx.glance.adaptive.appwidget.components.actionrail

import android.widget.RemoteViews
import androidx.compose.ui.unit.Dp
import androidx.glance.adaptive.appwidget.R
import androidx.glance.adaptive.appwidget.components.RemoteViewsActions
import androidx.glance.adaptive.appwidget.components.addChild
import androidx.glance.adaptive.appwidget.components.tappableStableId
import androidx.glance.adaptive.core.selection.SizeTiers
import androidx.glance.adaptive.core.slots.IconButton

/**
 * Builds the full-height trailing vertical action rail (`48dp` wide): a `48 × 48 dp` primary
 * rounded-square button (`38 × 38 dp` visual with `12 dp` radius) at index `0` followed by flush
 * `48 × 48 dp` uncontained secondary icon buttons that fit cleanly within [availableHeight] (up to
 * `3` total at `H3` or `5` total at `H4+`), dropping trailing icons rather than crushing them on
 * tight heights. Returns `null` when [actions] is empty.
 */
internal fun buildActionRailRemoteViews(
    actions: List<IconButton>,
    taps: RemoteViewsActions,
    tiers: SizeTiers,
    availableHeight: Dp? = null,
): RemoteViews? {
    if (actions.isEmpty()) return null
    val context = taps.context
    val railId = R.id.glance_adaptive_appwidget_remoteviews_action_rail
    val container =
        RemoteViews(context.packageName, R.layout.glance_adaptive_appwidget_remoteviews_action_rail)
    container.removeAllViews(railId)
    val maxCount = ActionRailDefaults.maxFittingActions(availableHeight?.value, tiers.height)
    val count = actions.size.coerceAtMost(maxCount)

    for (i in 0 until count) {
        val button = actions[i]
        val layoutRes =
            if (i == 0) {
                R.layout.glance_adaptive_appwidget_remoteviews_action_rail_primary
            } else {
                R.layout.glance_adaptive_appwidget_remoteviews_action_rail_secondary
            }
        val buttonViews = RemoteViews(context.packageName, layoutRes)
        val buttonId = R.id.glance_adaptive_appwidget_remoteviews_icon_button
        val glyphId = R.id.glance_adaptive_appwidget_remoteviews_icon_button_glyph
        buttonViews.setImageViewResource(glyphId, button.icon)
        buttonViews.setContentDescription(buttonId, button.contentDescription)
        taps.pendingIntentFor(button.action)?.let {
            buttonViews.setOnClickPendingIntent(buttonId, it)
        }
        container.addChild(
            railId,
            buttonViews,
            tappableStableId(i, taps.isTappable(button.action)),
        )
    }
    return container
}
