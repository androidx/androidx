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

package androidx.glance.adaptive.appwidget.templates.track

import androidx.glance.adaptive.appwidget.matrix.remotecompose.RemoteComposeMatrixRenderer
import androidx.glance.adaptive.appwidget.matrix.remoteviews.RemoteViewsMatrixRenderer
import androidx.glance.adaptive.appwidget.selection.AppWidgetSurface
import androidx.glance.adaptive.appwidget.templates.AppWidgetTemplateRegistration
import androidx.glance.adaptive.appwidget.templates.selectBackendRenderer
import androidx.glance.adaptive.appwidget.templates.track.xr.XrTrackSelector
import androidx.glance.adaptive.appwidget.templates.track.xr.XrTrackTemplateRenderer
import androidx.glance.adaptive.core.renderer.defaultRenderer
import androidx.glance.adaptive.core.renderer.templateRenderer
import androidx.glance.adaptive.core.templates.track.TrackTemplate

/** Creates the built-in [AppWidgetTemplateRegistration] for [TrackTemplate]. */
internal fun trackRegistration(): AppWidgetTemplateRegistration<TrackTemplate> {
    val defaultMatrixRenderer =
        templateRenderer(
            TrackMatrixSelector,
            selectBackendRenderer(
                remoteViews = RemoteViewsMatrixRenderer,
                remoteCompose = RemoteComposeMatrixRenderer,
            ),
        )
    val previewMatrixRenderer = templateRenderer(TrackMatrixSelector, RemoteComposeMatrixRenderer)
    val xrRenderer = templateRenderer(XrTrackSelector, XrTrackTemplateRenderer)
    return AppWidgetTemplateRegistration(
        renderer =
            defaultRenderer { template, surface ->
                when (surface) {
                    AppWidgetSurface.XR -> xrRenderer(template, surface)
                    else -> defaultMatrixRenderer(template, surface)
                }
            },
        selector =
            defaultRenderer { template, surface ->
                when (surface) {
                    AppWidgetSurface.XR -> XrTrackSelector.select(template, surface)
                    else -> TrackMatrixSelector.select(template, surface)
                }
            },
        previewRenderer =
            defaultRenderer { template, surface ->
                when (surface) {
                    AppWidgetSurface.XR -> xrRenderer(template, surface)
                    else -> previewMatrixRenderer(template, surface)
                }
            },
    )
}
