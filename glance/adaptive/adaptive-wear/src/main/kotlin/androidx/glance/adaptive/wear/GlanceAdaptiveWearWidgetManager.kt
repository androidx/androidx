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

package androidx.glance.adaptive.wear

import android.content.Context
import androidx.glance.adaptive.core.GlanceAdaptiveWidgetManager

/**
 * Creates a [GlanceAdaptiveWidgetManager] for Wear OS widgets.
 *
 * @param context the [Context] used to resolve and update active Wear OS widget instances; its
 *   `applicationContext` is retained when available
 * @return a [GlanceAdaptiveWidgetManager] configured for Wear OS widget surfaces
 */
public fun GlanceAdaptiveWidgetManager(context: Context): GlanceAdaptiveWidgetManager =
    GlanceAdaptiveWidgetManager(WearWidgetDelegate(context.applicationContext ?: context))
