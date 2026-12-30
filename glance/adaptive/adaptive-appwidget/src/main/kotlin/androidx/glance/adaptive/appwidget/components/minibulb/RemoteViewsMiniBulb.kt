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

package androidx.glance.adaptive.appwidget.components.minibulb

import android.os.Build
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import androidx.annotation.IdRes
import androidx.annotation.RequiresApi
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.glance.adaptive.appwidget.R
import androidx.glance.adaptive.appwidget.components.RemoteViewsActions
import androidx.glance.adaptive.appwidget.components.accessibilityDescription
import androidx.glance.adaptive.appwidget.components.density
import androidx.glance.adaptive.appwidget.components.setMaxSize
import androidx.glance.adaptive.appwidget.components.tappableStableId
import androidx.glance.adaptive.appwidget.components.toPx
import androidx.glance.adaptive.core.slots.IconTile

/**
 * Builds a circular Quick Actions mini bulb of diameter [containerSize] reflecting [tile]'s active
 * or inactive state: `primaryContainer` fill with `onPrimaryContainer` glyph when
 * [IconTile.isActive] is `true`, and `surfaceContainerHighest` fill with `onSurfaceVariant` glyph
 * when `false`.
 *
 * On API 31+, both the circle and glyph are sized explicitly in DP so standard `24 dp` drawables
 * scale cleanly to `26 dp` (`56 dp` bulb) or `44 dp` (`90 dp` bulb). Below API 31, an invisible
 * `TextView` sizer enforces the exact circular [containerSize] via `setWidth`/`setHeight` (keeping
 * the bulb circular for any drawable size or aspect ratio) while the glyph is centered and capped
 * with [setMaxSize] (glyphs cannot upscale past their intrinsic size below API 31).
 *
 * Taps are attached only when [IconTile.action] can run via [taps]; callers adding this bulb to a
 * slot container should keep tappable and inert bulbs under distinct stable IDs (see
 * [tappableStableId]).
 *
 * @param taps Where the bulb's tap goes, and the context its views are built for.
 * @param tile The action tile whose icon, state, accessibility text, and action populate the bulb.
 * @param containerSize Diameter of the circular bulb.
 * @return The mini bulb's [RemoteViews].
 */
internal fun buildMiniBulbRemoteViews(
    taps: RemoteViewsActions,
    tile: IconTile,
    containerSize: Dp = MiniBulbDefaults.DesignSize,
): RemoteViews {
    val context = taps.context
    val resolvedContainer = containerSize.coerceAtLeast(1.dp)
    val resolvedGlyph = MiniBulbDefaults.glyphSize(resolvedContainer)
    val layout =
        if (tile.isActive) {
            R.layout.glance_adaptive_appwidget_remoteviews_mini_bulb_active
        } else {
            R.layout.glance_adaptive_appwidget_remoteviews_mini_bulb_inactive
        }
    val views = RemoteViews(context.packageName, layout)
    val bulbId = R.id.glance_adaptive_appwidget_remoteviews_mini_bulb
    val glyphId = R.id.glance_adaptive_appwidget_remoteviews_mini_bulb_glyph

    views.setImageViewResource(glyphId, tile.icon)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        MiniBulbApi31Impl.setSquareSize(views, bulbId, resolvedContainer.value)
        MiniBulbApi31Impl.setSquareSize(views, glyphId, resolvedGlyph.value)
    } else {
        val density = context.density
        val containerPx = resolvedContainer.toPx(density)
        val sizerId = R.id.glance_adaptive_appwidget_remoteviews_mini_bulb_sizer
        views.setViewVisibility(sizerId, View.INVISIBLE)
        views.setInt(sizerId, "setWidth", containerPx)
        views.setInt(sizerId, "setHeight", containerPx)
        views.setMaxSize(glyphId, resolvedGlyph.toPx(density))
    }

    views.setContentDescription(bulbId, tile.accessibilityDescription())
    taps.pendingIntentFor(tile.action)?.let { views.setOnClickPendingIntent(bulbId, it) }
    return views
}

@RequiresApi(Build.VERSION_CODES.S)
private object MiniBulbApi31Impl {
    fun setSquareSize(rv: RemoteViews, @IdRes viewId: Int, sizeDp: Float) {
        rv.setViewLayoutWidth(viewId, sizeDp, TypedValue.COMPLEX_UNIT_DIP)
        rv.setViewLayoutHeight(viewId, sizeDp, TypedValue.COMPLEX_UNIT_DIP)
    }
}
