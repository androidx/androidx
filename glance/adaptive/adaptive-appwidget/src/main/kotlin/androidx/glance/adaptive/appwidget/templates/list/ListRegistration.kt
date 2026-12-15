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

package androidx.glance.adaptive.appwidget.templates.list

import androidx.glance.adaptive.appwidget.matrix.remotecompose.RemoteComposeMatrixRenderer
import androidx.glance.adaptive.appwidget.matrix.remoteviews.RemoteViewsMatrixRenderer
import androidx.glance.adaptive.appwidget.templates.AppWidgetTemplateRegistration
import androidx.glance.adaptive.appwidget.templates.matrixTemplateRegistration
import androidx.glance.adaptive.core.templates.list.ListTemplate

/**
 * Creates the built-in [AppWidgetTemplateRegistration] for [ListTemplate].
 *
 * Uses [RemoteComposeMatrixRenderer] on API 37+ for live-resize tier transitions and falls back to
 * [RemoteViewsMatrixRenderer] on earlier API levels.
 */
// TODO(b/580007927): Pass widgetName/widgetId from the registry so built-in singleton renderers
//  deliver CallbackAction taps directly without requiring per-widget forWidget(...) overrides.
internal fun listRegistration(): AppWidgetTemplateRegistration<ListTemplate> =
    matrixTemplateRegistration(
        selector = ListMatrixSelector,
        remoteViews = RemoteViewsMatrixRenderer,
        remoteCompose = RemoteComposeMatrixRenderer,
    )
