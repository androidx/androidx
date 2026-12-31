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

package androidx.glance.adaptive.appwidget.components.appheader

import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import android.widget.RemoteViews
import androidx.annotation.VisibleForTesting
import androidx.glance.adaptive.appwidget.R
import androidx.glance.adaptive.appwidget.components.RemoteViewsActions
import androidx.glance.adaptive.appwidget.components.density
import androidx.glance.adaptive.appwidget.components.setOptionalText
import androidx.glance.adaptive.appwidget.components.setSlot
import androidx.glance.adaptive.appwidget.components.toPx
import androidx.glance.adaptive.appwidget.components.visibility
import androidx.glance.adaptive.core.slots.IconButton

/**
 * Builds the universal 1-line app header row: a `24 dp` circular app icon (loaded from the calling
 * app's [android.content.pm.PackageManager] metadata), a `16 sp` SemiBold `onSurface` title
 * (falling back to the app's manifest name when [title] is `null`), and an optional trailing `52 ×
 * 32 dp` `primaryContainer` pill button centered inside a `52 × 48 dp` touch target.
 *
 * Responsive tiers hide the action button (`showAction = false`, e.g. at `W2`) or both the title
 * and action (`showTitle = false, showAction = false`, e.g. at `W1` logo-only). When [showTitle] is
 * `false`, the app icon keeps the resolved title as its accessibility description so screen readers
 * still announce the app name.
 *
 * @param taps Where the optional header action's tap goes, and the context views are built for.
 * @param title Optional resolved title (must already be lock-screen redacted by the caller), or
 *   `null` to display the calling app's manifest label.
 * @param action Optional trailing header action button.
 * @param showTitle Whether to render the title text beside the app icon.
 * @param showAction Whether to render [action] when present.
 * @return The universal app header's [RemoteViews].
 */
internal fun buildAppHeaderRemoteViews(
    taps: RemoteViewsActions,
    title: String? = null,
    action: IconButton? = null,
    showTitle: Boolean = true,
    showAction: Boolean = true,
): RemoteViews {
    val context = taps.context
    val iconBitmap =
        AppHeaderDefaults.resolveAppIconBitmap(
            context = context,
            sizePx = AppHeaderDefaults.AppIconSize.toPx(context.density),
        )
    return buildAppHeaderRemoteViewsWithIcon(
        taps = taps,
        title = title,
        action = action,
        showTitle = showTitle,
        showAction = showAction,
        iconBitmap = iconBitmap,
    )
}

/**
 * Test-only overload of [buildAppHeaderRemoteViews] accepting a deterministic [appIconOverride]
 * drawable so production callers cannot spoof the app icon.
 */
@VisibleForTesting
internal fun buildAppHeaderRemoteViews(
    taps: RemoteViewsActions,
    title: String? = null,
    action: IconButton? = null,
    showTitle: Boolean = true,
    showAction: Boolean = true,
    appIconOverride: Drawable,
): RemoteViews {
    val iconBitmap =
        AppHeaderDefaults.resolveAppIconBitmap(
            sizePx = AppHeaderDefaults.AppIconSize.toPx(taps.context.density),
            iconOverride = appIconOverride,
        )
    return buildAppHeaderRemoteViewsWithIcon(
        taps = taps,
        title = title,
        action = action,
        showTitle = showTitle,
        showAction = showAction,
        iconBitmap = iconBitmap,
    )
}

private fun buildAppHeaderRemoteViewsWithIcon(
    taps: RemoteViewsActions,
    title: String?,
    action: IconButton?,
    showTitle: Boolean,
    showAction: Boolean,
    iconBitmap: Bitmap?,
): RemoteViews {
    val context = taps.context
    val views =
        RemoteViews(
            context.packageName,
            R.layout.glance_adaptive_appwidget_remoteviews_app_header,
        )

    val resolvedTitle = AppHeaderDefaults.resolveAppTitle(context, title)
    val iconId = R.id.glance_adaptive_appwidget_remoteviews_app_header_icon
    views.setViewVisibility(iconId, visibility(iconBitmap != null))
    views.setImageViewBitmap(iconId, iconBitmap)
    views.setContentDescription(iconId, if (showTitle) null else resolvedTitle)

    val shownTitle = resolvedTitle.takeIf { showTitle }
    val shownAction = action.takeIf { showAction }

    views.setViewVisibility(
        R.id.glance_adaptive_appwidget_remoteviews_app_header_title_gap,
        visibility(iconBitmap != null && shownTitle != null),
    )
    views.setOptionalText(
        R.id.glance_adaptive_appwidget_remoteviews_app_header_title,
        shownTitle,
        AppHeaderDefaults.TitleTextSize.value,
    )
    views.setViewVisibility(
        R.id.glance_adaptive_appwidget_remoteviews_app_header_spacer,
        visibility(shownTitle == null && shownAction != null),
    )
    views.setViewVisibility(
        R.id.glance_adaptive_appwidget_remoteviews_app_header_action_gap,
        visibility(shownAction != null && (iconBitmap != null || shownTitle != null)),
    )
    views.setSlot(
        R.id.glance_adaptive_appwidget_remoteviews_app_header_action_slot,
        shownAction?.let { buildAppHeaderActionRemoteViews(taps, it) },
        tappable = shownAction != null && taps.isTappable(shownAction.action),
    )
    return views
}

private fun buildAppHeaderActionRemoteViews(
    taps: RemoteViewsActions,
    action: IconButton,
): RemoteViews {
    val views =
        RemoteViews(
            taps.context.packageName,
            R.layout.glance_adaptive_appwidget_remoteviews_app_header_action,
        )
    val buttonId = R.id.glance_adaptive_appwidget_remoteviews_app_header_action
    val glyphId = R.id.glance_adaptive_appwidget_remoteviews_app_header_action_glyph
    views.setImageViewResource(glyphId, action.icon)
    views.setContentDescription(buttonId, action.contentDescription)
    taps.pendingIntentFor(action.action)?.let { views.setOnClickPendingIntent(buttonId, it) }
    return views
}
