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

package androidx.glance.adaptive.appwidget

import android.app.Activity
import androidx.glance.adaptive.core.GlanceAdaptiveWidgetDelegate
import androidx.glance.adaptive.core.GlanceAdaptiveWidgetManager
import androidx.glance.adaptive.core.templates.GlanceAdaptiveTemplate

/**
 * A [GlanceAdaptiveWidgetDelegate] for AppWidget hosts, adding the operations that only AppWidget
 * hosts support.
 *
 * Callers reach these operations through extension functions on [GlanceAdaptiveWidgetManager]
 * declared in this artifact, so only modules depending on it can call them. Every AppWidget
 * delegate must implement this interface. How each extension behaves for any other delegate is
 * documented on the extension.
 */
internal interface GlanceAdaptiveAppWidgetDelegate : GlanceAdaptiveWidgetDelegate {
    /**
     * Sets or updates dynamic preview data rendered in host widget pickers for [widgetName].
     *
     * @param widgetName The developer-defined identifier of the widget definition.
     * @param previewData The declarative template data payload to render as a preview.
     * @throws IllegalArgumentException if [widgetName] cannot be resolved, see
     *   [GlanceAdaptiveWidgetReceiver.widgetName].
     * @throws IllegalStateException if [widgetName] cannot be resolved (see
     *   [GlanceAdaptiveWidgetReceiver.widgetName]), or if the platform rejects a preview.
     */
    suspend fun setPreview(widgetName: String, previewData: GlanceAdaptiveTemplate)

    /**
     * Requests that the launcher pin [widgetName] to the home screen.
     *
     * @param widgetName The developer-defined identifier of the widget definition.
     * @param widgetId The widget instance String identifier to assign to the pinned widget, or null
     *   to use a generated one. It must not be blank.
     * @param initialData The declarative template data payload to render as the preview shown while
     *   the launcher asks the user to confirm, if any.
     * @return true if the request was handed to the launcher, false otherwise.
     * @throws IllegalArgumentException if [widgetId] is blank, if [widgetName] cannot be resolved
     *   (see [GlanceAdaptiveWidgetReceiver.widgetName]), or if its provider cannot be placed on the
     *   home screen.
     * @throws IllegalStateException if [widgetName] cannot be resolved, see
     *   [GlanceAdaptiveWidgetReceiver.widgetName].
     */
    suspend fun requestPin(
        widgetName: String,
        widgetId: String?,
        initialData: GlanceAdaptiveTemplate?,
    ): Boolean

    /**
     * Returns the widget instance String identifier currently stored on the widget being configured
     * by [activity], or `null` if none has been assigned yet.
     *
     * This is a blocking call that reads the widget's options through synchronous
     * [android.appwidget.AppWidgetManager] Binder calls.
     *
     * @param activity The configuration [Activity] started with
     *   [android.appwidget.AppWidgetManager.ACTION_APPWIDGET_CONFIGURE].
     * @return The widget's stored String identifier, or `null` if none is assigned yet.
     * @throws IllegalArgumentException if [activity]'s intent does not carry a valid
     *   [android.appwidget.AppWidgetManager.EXTRA_APPWIDGET_ID] or if that widget is not a widget
     *   of one of this app's [GlanceAdaptiveWidgetReceiver]s.
     */
    fun getWidgetId(activity: Activity): String?

    /**
     * Completes the configuration of the widget being configured by [activity], storing [widgetId]
     * on it, then setting the [Activity.RESULT_OK] result expected by the host. The result is not
     * set if this throws. This is a blocking call that returns only once the identifier is stored
     * and the result is set. The widget is then updated, and lookups see the new widgetId
     * immediately.
     *
     * @param activity The configuration [Activity] started with
     *   [android.appwidget.AppWidgetManager.ACTION_APPWIDGET_CONFIGURE].
     * @param widgetId The widget instance String identifier to assign to the configured widget, or
     *   null to keep the one already stored for the widget, or a generated one if there is none. It
     *   must not be blank.
     * @throws IllegalArgumentException if [activity]'s intent does not carry a valid
     *   [android.appwidget.AppWidgetManager.EXTRA_APPWIDGET_ID], if that widget is not a widget of
     *   one of this app's [GlanceAdaptiveWidgetReceiver]s, or if [widgetId] is blank.
     */
    fun setConfigurationResult(activity: Activity, widgetId: String?)
}
