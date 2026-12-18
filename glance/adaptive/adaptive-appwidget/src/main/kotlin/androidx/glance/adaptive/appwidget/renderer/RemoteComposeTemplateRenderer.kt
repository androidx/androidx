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

package androidx.glance.adaptive.appwidget.renderer

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.widget.RemoteViews
import androidx.annotation.RequiresApi
import androidx.annotation.RestrictTo
import androidx.compose.remote.creation.compose.ExperimentalRemoteCreationComposeApi
import androidx.compose.remote.creation.compose.capture.RemoteCreationDisplayInfo
import androidx.compose.remote.creation.compose.capture.RemoteDensity
import androidx.compose.remote.creation.compose.capture.captureSingleRemoteDocument
import androidx.compose.remote.creation.compose.layout.RemoteComposable
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.IntSize
import androidx.glance.adaptive.core.renderer.ArchetypeRenderer
import androidx.glance.adaptive.core.renderer.TemplateRenderer
import androidx.glance.adaptive.core.selection.GlanceSurface
import androidx.glance.adaptive.core.selection.GlanceSurfaceSize
import androidx.glance.adaptive.core.selection.SelectedLayoutPlan
import androidx.glance.adaptive.core.templates.GlanceAdaptiveTemplate
import kotlin.math.roundToInt

/**
 * Render output backed by a [@RemoteComposable][RemoteComposable] `@Composable` lambda.
 *
 * Kept as a concrete internal class so preview tooling can inspect [content] directly after
 * resolving a template through
 * [androidx.glance.adaptive.appwidget.AppWidgetTemplateRegistry.render], while the runtime pipeline
 * invokes [toRemoteViews] to capture the document into `RemoteViews(DrawInstructions)` on API 37+.
 *
 * @property content The `@RemoteComposable @Composable` UI definition to capture.
 */
internal class RemoteComposeRenderOutput(val content: @RemoteComposable @Composable () -> Unit) :
    AppWidgetRenderResult() {

    override suspend fun toRemoteViews(context: Context, size: GlanceSurfaceSize): RemoteViews {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.CINNAMON_BUN) {
            throw IllegalStateException(
                "RemoteCompose app widget rendering requires API 37 (CINNAMON_BUN) or higher, " +
                    "but current SDK is ${Build.VERSION.SDK_INT}."
            )
        }
        return Api37Impl.composeRemoteCompose(context, size, content)
    }

    @RequiresApi(Build.VERSION_CODES.CINNAMON_BUN)
    private object Api37Impl {
        /**
         * Mirrors `PendingIntentAction.FIRST_ACTION_ID` (`0x7E000000`), the host action ID offset
         * that `PROFILE_WIDGETS` writes for `RemoteCapturedDocument.pendingIntents` entries.
         */
        private const val FIRST_PENDING_INTENT_ACTION_ID = 0x7E000000

        @OptIn(ExperimentalRemoteCreationComposeApi::class)
        suspend fun composeRemoteCompose(
            context: Context,
            dimensions: GlanceSurfaceSize,
            content: @RemoteComposable @Composable () -> Unit,
        ): RemoteViews {
            val captured =
                captureSingleRemoteDocument(
                    context = context,
                    creationDisplayInfo = creationDisplayInfo(context, dimensions),
                    density = RemoteDensity.Host,
                    // TODO(b/590734152): Confirm whether XR Glasses SysUI requires a dedicated
                    //  RemoteCompose Profile instead of GlanceAppWidgetProfiles.widgetsV7.
                    profile = GlanceAppWidgetProfiles.widgetsV7,
                    content = content,
                )
            val drawInstructions =
                RemoteViews.DrawInstructions.Builder(listOf(captured.bytes)).build()
            val remoteViews = RemoteViews(drawInstructions)
            @SuppressLint("ResourceType")
            captured.pendingIntents.forEach { index, pendingIntent ->
                remoteViews.setOnClickPendingIntent(
                    FIRST_PENDING_INTENT_ACTION_ID + index,
                    pendingIntent,
                )
            }
            return remoteViews
        }

        /**
         * Describes the virtual display [captureSingleRemoteDocument] lays the content out on.
         *
         * Sized to the host-reported container [dimensions] (the same ones the renderer received as
         * [GlanceSurface.dimensions]), converted from dp to px using [context]'s density as a
         * guide. Actual unit conversions resolve against the playback host via
         * [RemoteDensity.Host], so documents render at the target display's density and font scale
         * even when projected to another device such as XR Glasses. When the host has not reported
         * a size, falls back to the library default, which is the full display.
         */
        private fun creationDisplayInfo(
            context: Context,
            dimensions: GlanceSurfaceSize,
        ): RemoteCreationDisplayInfo {
            if (dimensions.widthDp <= 0 || dimensions.heightDp <= 0) {
                return RemoteCreationDisplayInfo(context)
            }
            val density = context.resources.displayMetrics.density
            return RemoteCreationDisplayInfo(
                context = context,
                size =
                    IntSize(
                        width = (dimensions.widthDp * density).roundToInt(),
                        height = (dimensions.heightDp * density).roundToInt(),
                    ),
            )
        }
    }
}

/**
 * An [ArchetypeRenderer] that produces [@RemoteComposable][RemoteComposable] `@Composable` content
 * for a template [T], layout plan [A], and surface [S].
 *
 * Used by the library's built-in templates; developers implement [TemplateRenderer] instead.
 *
 * @param T The type of [GlanceAdaptiveTemplate] data payload this renderer consumes.
 * @param S The type of [GlanceSurface] this renderer targets.
 * @param A The [SelectedLayoutPlan] resolved for [T] for this render pass.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public fun interface RemoteComposeTemplateRenderer<
    in T : GlanceAdaptiveTemplate,
    in S : GlanceSurface,
    in A : SelectedLayoutPlan<T>,
> : ArchetypeRenderer<T, S, A, AppWidgetRenderResult> {

    /**
     * Produces the [@RemoteComposable][RemoteComposable] `@Composable` content representation of
     * [template] for [archetype] on [surface].
     *
     * @param template The declarative data payload describing the widget's content.
     * @param archetype The [SelectedLayoutPlan] resolved for [template] on [surface].
     * @param surface The target surface, carrying the container size of the placement as
     *   [GlanceSurface.dimensions].
     * @return The `@RemoteComposable @Composable` content lambda to capture into a RemoteCompose
     *   document.
     */
    public fun renderRemoteCompose(
        template: T,
        archetype: A,
        surface: S,
    ): @RemoteComposable @Composable () -> Unit

    override fun render(template: T, archetype: A, surface: S): AppWidgetRenderResult =
        RemoteComposeRenderOutput(renderRemoteCompose(template, archetype, surface))
}
