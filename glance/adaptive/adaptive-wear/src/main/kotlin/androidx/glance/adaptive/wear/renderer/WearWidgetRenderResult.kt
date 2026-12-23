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

package androidx.glance.adaptive.wear.renderer

import androidx.annotation.RestrictTo
import androidx.compose.remote.creation.compose.layout.RemoteComposable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.glance.adaptive.core.renderer.TemplateRenderResult
import androidx.glance.adaptive.core.renderer.TemplateRenderer
import androidx.glance.adaptive.wear.action.LocalWearWidgetActionContext
import androidx.glance.adaptive.wear.action.WearWidgetActionContext
import androidx.glance.wear.WearWidgetDocument

/**
 * Rendered widget layout returned by a [TemplateRenderer] targeting Wear OS widget surfaces.
 *
 * Wraps the optional [@RemoteComposable][RemoteComposable] [background] and [content] lambdas to be
 * captured into a [WearWidgetDocument].
 *
 * @property background Optional `@RemoteComposable @Composable` background drawn behind [content]
 *   by the widget container, or `null` to apply the default Wear widget surface color.
 * @property content The `@RemoteComposable @Composable` UI hierarchy rendered inside the widget
 *   container's padded bounds.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class WearWidgetRenderResult(
    public val background: (@RemoteComposable @Composable () -> Unit)? = null,
    public val content: @RemoteComposable @Composable () -> Unit,
) : TemplateRenderResult() {
    /**
     * Converts this render result into a [WearWidgetDocument], providing [widgetName] and
     * [widgetId] through [LocalWearWidgetActionContext] to [background] (when non-null) and
     * [content] when either is non-null.
     */
    internal fun toWearWidgetDocument(
        widgetName: String? = null,
        widgetId: String? = null,
    ): WearWidgetDocument =
        if (widgetName == null && widgetId == null) {
            WearWidgetDocument(background = background, content = content)
        } else {
            val actionContext =
                WearWidgetActionContext(widgetName = widgetName, widgetId = widgetId)
            val wrappedBackground: (@RemoteComposable @Composable () -> Unit)? =
                background?.let { bg ->
                    {
                        CompositionLocalProvider(
                            LocalWearWidgetActionContext provides actionContext,
                            content = bg,
                        )
                    }
                }
            WearWidgetDocument(background = wrappedBackground) {
                CompositionLocalProvider(
                    LocalWearWidgetActionContext provides actionContext,
                    content = content,
                )
            }
        }
}
