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

package androidx.glance.adaptive.appwidget.templates.quickactions

import androidx.glance.adaptive.appwidget.matrix.remoteviews.RemoteViewsMatrixRenderer
import androidx.glance.adaptive.appwidget.templates.AppWidgetTemplateRegistration
import androidx.glance.adaptive.appwidget.templates.matrixTemplateRegistration
import androidx.glance.adaptive.core.templates.quickactions.QuickActionsTemplate

/** Creates the built-in [AppWidgetTemplateRegistration] for [QuickActionsTemplate]. */
internal fun quickActionsRegistration(): AppWidgetTemplateRegistration<QuickActionsTemplate> =
    matrixTemplateRegistration(
        selector = QuickActionsMatrixSelector,
        // RemoteCompose IconGrid hero is tracked in b/580007927.
        remoteViews = RemoteViewsMatrixRenderer,
    )
