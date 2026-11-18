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

package androidx.glance.adaptive.tooling.preview

import android.os.Build
import androidx.annotation.RestrictTo
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.remote.tooling.preview.RemoteDocumentPreview
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.adaptive.appwidget.AppWidgetToolingRegistry
import androidx.glance.adaptive.appwidget.renderer.GlanceAppWidgetProfiles
import androidx.glance.adaptive.appwidget.renderer.RemoteComposeRenderResult
import androidx.glance.adaptive.appwidget.selection.AppWidgetSurface
import androidx.glance.adaptive.core.renderer.TemplateRenderResult
import androidx.glance.adaptive.core.selection.GlanceSurface
import androidx.glance.adaptive.core.selection.GlanceSurfaceSize
import androidx.glance.adaptive.core.templates.GlanceAdaptiveTemplate
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking

private const val DEFAULT_PREVIEW_WIDTH_DP = 264
private const val DEFAULT_PREVIEW_HEIGHT_DP = 176
private const val MAX_IMPLICIT_WIDGET_DIMENSION_DP = 500

/** Default dark canvas background color for Glance Adaptive previews. */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public const val PREVIEW_BACKGROUND_COLOR: Long = 0xFF141218

/** Surface and container dimensions rendered by [AdaptiveCrossSurfacePreview]. */
internal class PreviewBreakpoint(
    val surface: AppWidgetSurface,
    val dimensions: GlanceSurfaceSize,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is PreviewBreakpoint) return false
        return surface == other.surface && dimensions == other.dimensions
    }

    override fun hashCode(): Int = 31 * surface.hashCode() + dimensions.hashCode()

    override fun toString(): String = "PreviewBreakpoint(surface=$surface, dimensions=$dimensions)"
}

/** Default configuration values for Glance Adaptive previews. */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public object AdaptivePreviewDefaults {
    private val HomeWidths = intArrayOf(88, 176, 264, 348)
    private val HomeHeights = intArrayOf(88, 132, 176, 264)

    /** Standard 4x4 grid of Home Screen widget sizes (`88..348dp` x `88..264dp`). */
    internal val HomeBreakpoints: List<PreviewBreakpoint> = buildList {
        for (hIndex in HomeHeights.indices) {
            val hDp = HomeHeights[hIndex]
            for (wIndex in HomeWidths.indices) {
                add(
                    PreviewBreakpoint(
                        surface = AppWidgetSurface.MOBILE_HOME_SCREEN,
                        dimensions = GlanceSurfaceSize(HomeWidths[wIndex], hDp),
                    )
                )
            }
        }
    }

    /** Standard Lock Screen widget sizes (`56x56dp` and `176x56dp`). */
    internal val LockScreenBreakpoints: List<PreviewBreakpoint> =
        listOf(
            PreviewBreakpoint(
                surface = AppWidgetSurface.MOBILE_LOCK_SCREEN,
                dimensions = GlanceSurfaceSize(56, 56),
            ),
            // Uses 176x56 rather than the 176x24 MINI_STRIP preset for now: TrackMatrixSelector has
            // no strip layout yet, so InformationMatrix's 8dp minimum vertical padding leaves only
            // 8dp of content height at 176x24 (vs. 40dp at 176x56). List and QuickActions still
            // select their strip layout below 72dp and 80dp, respectively.
            PreviewBreakpoint(
                surface = AppWidgetSurface.MOBILE_LOCK_SCREEN,
                dimensions = GlanceSurfaceSize(176, 56),
            ),
        )

    /** All surfaces supported by [AdaptiveCrossSurfacePreview]. */
    public val AllSurfaces: Set<GlanceSurface> =
        setOf(AppWidgetSurface.MOBILE_HOME_SCREEN, AppWidgetSurface.MOBILE_LOCK_SCREEN)
}

/** Multi-[Preview] covering standard Home Screen widget sizes. */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@Retention(AnnotationRetention.BINARY)
@Target(AnnotationTarget.ANNOTATION_CLASS, AnnotationTarget.FUNCTION)
@Preview(
    name = "88x88dp",
    group = "Home Screen",
    widthDp = 88,
    heightDp = 88,
    showBackground = true,
    backgroundColor = PREVIEW_BACKGROUND_COLOR,
)
@Preview(
    name = "176x88dp",
    group = "Home Screen",
    widthDp = 176,
    heightDp = 88,
    showBackground = true,
    backgroundColor = PREVIEW_BACKGROUND_COLOR,
)
@Preview(
    name = "264x88dp",
    group = "Home Screen",
    widthDp = 264,
    heightDp = 88,
    showBackground = true,
    backgroundColor = PREVIEW_BACKGROUND_COLOR,
)
@Preview(
    name = "348x88dp",
    group = "Home Screen",
    widthDp = 348,
    heightDp = 88,
    showBackground = true,
    backgroundColor = PREVIEW_BACKGROUND_COLOR,
)
@Preview(
    name = "88x132dp",
    group = "Home Screen",
    widthDp = 88,
    heightDp = 132,
    showBackground = true,
    backgroundColor = PREVIEW_BACKGROUND_COLOR,
)
@Preview(
    name = "176x132dp",
    group = "Home Screen",
    widthDp = 176,
    heightDp = 132,
    showBackground = true,
    backgroundColor = PREVIEW_BACKGROUND_COLOR,
)
@Preview(
    name = "264x132dp",
    group = "Home Screen",
    widthDp = 264,
    heightDp = 132,
    showBackground = true,
    backgroundColor = PREVIEW_BACKGROUND_COLOR,
)
@Preview(
    name = "348x132dp",
    group = "Home Screen",
    widthDp = 348,
    heightDp = 132,
    showBackground = true,
    backgroundColor = PREVIEW_BACKGROUND_COLOR,
)
@Preview(
    name = "88x176dp",
    group = "Home Screen",
    widthDp = 88,
    heightDp = 176,
    showBackground = true,
    backgroundColor = PREVIEW_BACKGROUND_COLOR,
)
@Preview(
    name = "176x176dp",
    group = "Home Screen",
    widthDp = 176,
    heightDp = 176,
    showBackground = true,
    backgroundColor = PREVIEW_BACKGROUND_COLOR,
)
@Preview(
    name = "264x176dp",
    group = "Home Screen",
    widthDp = 264,
    heightDp = 176,
    showBackground = true,
    backgroundColor = PREVIEW_BACKGROUND_COLOR,
)
@Preview(
    name = "348x176dp",
    group = "Home Screen",
    widthDp = 348,
    heightDp = 176,
    showBackground = true,
    backgroundColor = PREVIEW_BACKGROUND_COLOR,
)
@Preview(
    name = "88x264dp",
    group = "Home Screen",
    widthDp = 88,
    heightDp = 264,
    showBackground = true,
    backgroundColor = PREVIEW_BACKGROUND_COLOR,
)
@Preview(
    name = "176x264dp",
    group = "Home Screen",
    widthDp = 176,
    heightDp = 264,
    showBackground = true,
    backgroundColor = PREVIEW_BACKGROUND_COLOR,
)
@Preview(
    name = "264x264dp",
    group = "Home Screen",
    widthDp = 264,
    heightDp = 264,
    showBackground = true,
    backgroundColor = PREVIEW_BACKGROUND_COLOR,
)
@Preview(
    name = "348x264dp",
    group = "Home Screen",
    widthDp = 348,
    heightDp = 264,
    showBackground = true,
    backgroundColor = PREVIEW_BACKGROUND_COLOR,
)
public annotation class AdaptiveHomeScreenPreviews

/** Multi-[Preview] covering Lock Screen widget sizes. */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@Retention(AnnotationRetention.BINARY)
@Target(AnnotationTarget.ANNOTATION_CLASS, AnnotationTarget.FUNCTION)
@Preview(
    name = "56x56dp",
    group = "Lock Screen",
    widthDp = 56,
    heightDp = 56,
    showBackground = true,
    backgroundColor = PREVIEW_BACKGROUND_COLOR,
)
@Preview(
    name = "176x56dp",
    group = "Lock Screen",
    widthDp = 176,
    heightDp = 56,
    showBackground = true,
    backgroundColor = PREVIEW_BACKGROUND_COLOR,
)
public annotation class AdaptiveLockScreenPreviews

/**
 * Renders one RemoteCompose Glance Adaptive widget placement in a Compose [Preview].
 *
 * Displays an inline error card if [payload] throws, [dimensions] are non-positive, rendering
 * fails, or the output is not RemoteCompose. Capture reads density, layout direction, locale, font
 * scale, and UI mode from [LocalContext], so configure them via [Preview] parameters (such as
 * `locale`, `fontScale`, and `uiMode`) rather than `CompositionLocal` overrides.
 *
 * @param surface Target surface for template selection and rendering.
 * @param dimensions Container size; defaults to the enclosing [Preview] bounds when both axes are
 *   in `1..500dp` (with both `widthDp` and `heightDp` set and `showSystemUi` disabled), or
 *   `264x176dp` otherwise.
 * @param payload Builder returning the template payload to render.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@Composable
public fun AdaptiveTemplatePreview(
    modifier: Modifier = Modifier,
    surface: AppWidgetSurface = AppWidgetSurface.MOBILE_HOME_SCREEN,
    dimensions: GlanceSurfaceSize = currentPreviewDimensions(),
    payload: () -> GlanceAdaptiveTemplate,
) {
    val template =
        try {
            payload()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            PreviewErrorCard(
                error = error,
                modifier =
                    modifier.widthIn(min = dimensions.widthDp.coerceIn(220, 360).dp, max = 360.dp),
            )
            return
        }

    RenderedTemplateBox(
        template = template,
        sizedSurface = surface.withDimensions(dimensions),
        modifier = modifier,
        errorMaxWidth = 360.dp,
    )
}

/**
 * Renders RemoteCompose Home Screen and Lock Screen breakpoints for [payload] on one canvas.
 *
 * Displays an inline error card if [payload] throws, or if [surfaces] is empty or contains an
 * unsupported surface. Each requested surface is checked independently and shows a "Not supported"
 * tile in its section when no built-in preview renderer is available for the template on that
 * surface. Capture reads density, layout direction, locale, font scale, and UI mode from
 * [LocalContext], so configure them via [Preview] parameters (such as `locale`, `fontScale`, and
 * `uiMode`) rather than `CompositionLocal` overrides.
 *
 * @param surfaces Non-empty subset of [AdaptivePreviewDefaults.AllSurfaces] to include.
 * @param payload Builder returning the template payload to render.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@Composable
public fun AdaptiveCrossSurfacePreview(
    modifier: Modifier = Modifier,
    surfaces: Set<GlanceSurface> = AdaptivePreviewDefaults.AllSurfaces,
    payload: () -> GlanceAdaptiveTemplate,
) {
    Column(
        modifier = modifier.background(Color(PREVIEW_BACKGROUND_COLOR)).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        val template =
            try {
                payload()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                PreviewErrorCard(error = error, modifier = Modifier.widthIn(max = 520.dp))
                return@Column
            }

        if (surfaces.isEmpty()) {
            PreviewErrorCard(
                error = IllegalArgumentException("At least one preview surface is required."),
                modifier = Modifier.widthIn(max = 520.dp),
            )
            return@Column
        }

        val unsupportedSurfaces = surfaces - AdaptivePreviewDefaults.AllSurfaces
        if (unsupportedSurfaces.isNotEmpty()) {
            PreviewErrorCard(
                error =
                    IllegalArgumentException("Unsupported preview surfaces: $unsupportedSurfaces"),
                modifier = Modifier.widthIn(max = 520.dp),
            )
            return@Column
        }

        if (AppWidgetSurface.MOBILE_HOME_SCREEN in surfaces) {
            PreviewSection(
                title = "Home Screen",
                spacing = 14.dp,
            ) {
                if (hasPreviewSupport(template, AppWidgetSurface.MOBILE_HOME_SCREEN)) {
                    val homeBreakpoints = AdaptivePreviewDefaults.HomeBreakpoints
                    var rowStart = 0
                    while (rowStart < homeBreakpoints.size) {
                        val rowEnd = minOf(rowStart + 4, homeBreakpoints.size)
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                            verticalAlignment = Alignment.Bottom,
                        ) {
                            for (i in rowStart until rowEnd) {
                                BreakpointTile(
                                    bp = homeBreakpoints[i],
                                    template = template,
                                )
                            }
                        }
                        rowStart = rowEnd
                    }
                } else {
                    UnsupportedPreviewTile(
                        template = template,
                        modifier = Modifier.widthIn(max = 520.dp),
                    )
                }
            }
        }

        if (AppWidgetSurface.MOBILE_LOCK_SCREEN in surfaces) {
            PreviewSection(
                title = "Lock Screen",
                spacing = 10.dp,
            ) {
                if (hasPreviewSupport(template, AppWidgetSurface.MOBILE_LOCK_SCREEN)) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalAlignment = Alignment.Bottom,
                    ) {
                        val lockScreenBreakpoints = AdaptivePreviewDefaults.LockScreenBreakpoints
                        for (i in lockScreenBreakpoints.indices) {
                            BreakpointTile(
                                bp = lockScreenBreakpoints[i],
                                template = template,
                            )
                        }
                    }
                } else {
                    UnsupportedPreviewTile(
                        template = template,
                        modifier = Modifier.widthIn(max = 520.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun PreviewSection(
    title: String,
    spacing: Dp,
    content: @Composable () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(spacing)) {
        BasicText(
            text = title,
            style =
                TextStyle(
                    color = Color(0xFFE6E1E5),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                ),
        )
        content()
    }
}

@Composable
private fun BreakpointTile(
    bp: PreviewBreakpoint,
    template: GlanceAdaptiveTemplate,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        BasicText(
            text = "${bp.dimensions.widthDp}x${bp.dimensions.heightDp}dp",
            style = TextStyle(color = Color(0xFFCAC4D0), fontSize = 11.sp),
        )
        RenderedTemplateBox(
            template = template,
            sizedSurface = bp.surface.withDimensions(bp.dimensions),
            errorMaxWidth = 220.dp,
        )
    }
}

@Composable
private fun RenderedTemplateBox(
    template: GlanceAdaptiveTemplate,
    sizedSurface: AppWidgetSurface,
    errorMaxWidth: Dp,
    modifier: Modifier = Modifier,
) {
    val dimensions = sizedSurface.dimensions
    val errorModifier = modifier.widthIn(max = errorMaxWidth)
    if (dimensions.widthDp <= 0 || dimensions.heightDp <= 0) {
        PreviewErrorCard(
            error =
                IllegalArgumentException(
                    "Preview dimensions must be positive, got " +
                        "${dimensions.widthDp}x${dimensions.heightDp}dp."
                ),
            modifier = errorModifier,
        )
        return
    }
    var renderError: Exception? = null
    val output =
        try {
            AppWidgetToolingRegistry.render(template, sizedSurface)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            renderError = error
            null
        }

    if (renderError != null) {
        PreviewErrorCard(error = renderError, modifier = errorModifier)
        return
    }
    if (output == null) {
        PreviewErrorCard(error = unsupportedTemplateError(template), modifier = errorModifier)
        return
    }

    if (output !is RemoteComposeRenderResult) {
        PreviewErrorCard(error = unsupportedRenderResultError(output), modifier = errorModifier)
        return
    }

    val cacheKey = CacheKey(template, sizedSurface, dimensions)
    RemoteComposeWidgetBox(
        cacheKey = cacheKey,
        dimensions = dimensions,
        renderResult = output,
        errorMaxWidth = errorMaxWidth,
        modifier = modifier,
    )
}

private data class CacheKey(
    val template: GlanceAdaptiveTemplate,
    val surface: AppWidgetSurface,
    val dimensions: GlanceSurfaceSize,
)

@Composable
private fun RemoteComposeWidgetBox(
    cacheKey: CacheKey,
    dimensions: GlanceSurfaceSize,
    renderResult: RemoteComposeRenderResult,
    errorMaxWidth: Dp,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val fontWeightAdjustment =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            configuration.fontWeightAdjustment
        } else {
            0
        }

    val captureResult =
        remember(
            cacheKey,
            context,
            configuration.densityDpi,
            configuration.layoutDirection,
            configuration.fontScale,
            configuration.uiMode,
            configuration.locales,
            fontWeightAdjustment,
        ) {
            try {
                Result.success(
                    runBlocking {
                        renderResult.captureDocumentBytes(
                            context = context,
                            size = dimensions,
                            isInspectionMode = true,
                        )
                    }
                )
            } catch (error: CancellationException) {
                throw error
            } catch (error: InterruptedException) {
                Thread.currentThread().interrupt()
                throw error
            } catch (error: Exception) {
                Result.failure(error)
            }
        }

    captureResult.fold(
        onSuccess = { rcBytes ->
            RemoteDocumentPreview(
                document = rcBytes,
                profile = GlanceAppWidgetProfiles.widgetsV7,
                modifier = modifier.size(dimensions.widthDp.dp, dimensions.heightDp.dp),
            )
        },
        onFailure = { error ->
            PreviewErrorCard(error = error, modifier = modifier.widthIn(max = errorMaxWidth))
        },
    )
}

@Composable
private fun UnsupportedPreviewTile(
    template: GlanceAdaptiveTemplate,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier =
            modifier
                .background(Color(0xFF211F26), shape)
                .border(1.dp, Color(0xFF49454F), shape)
                .padding(14.dp)
    ) {
        BasicText(
            text = "Not supported",
            style =
                TextStyle(
                    color = Color(0xFFE6E1E5),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                ),
        )
        Spacer(modifier = Modifier.height(4.dp))
        BasicText(
            text =
                "${template::class.java.simpleName} does not have a preview renderer for this " +
                    "surface.",
            style =
                TextStyle(
                    color = Color(0xFFCAC4D0),
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                ),
        )
    }
}

@Composable
private fun PreviewErrorCard(error: Throwable, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier =
            modifier
                .background(Color(0xFF3B1219), shape)
                .border(1.5.dp, Color(0xFFF2B8B5), shape)
                .padding(14.dp)
    ) {
        BasicText(
            text = "Widget Preview Error (${error::class.java.simpleName})",
            style =
                TextStyle(
                    color = Color(0xFFF2B8B5),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                ),
        )
        Spacer(modifier = Modifier.height(6.dp))
        BasicText(
            text = error.message ?: "Preview rendering failed.",
            style =
                TextStyle(
                    color = Color(0xFFFFDAD6),
                    fontSize = 12.sp,
                    fontFamily = FontFamily.Monospace,
                    lineHeight = 16.sp,
                ),
        )
    }
}

@Composable
private fun currentPreviewDimensions(): GlanceSurfaceSize {
    val dpSize = LocalWindowInfo.current.containerDpSize
    if (dpSize.width.value.isFinite() && dpSize.height.value.isFinite()) {
        val width = dpSize.width.value.roundToInt()
        val height = dpSize.height.value.roundToInt()
        if (
            width in 1..MAX_IMPLICIT_WIDGET_DIMENSION_DP &&
                height in 1..MAX_IMPLICIT_WIDGET_DIMENSION_DP
        ) {
            return GlanceSurfaceSize(width, height)
        }
    }
    return GlanceSurfaceSize(DEFAULT_PREVIEW_WIDTH_DP, DEFAULT_PREVIEW_HEIGHT_DP)
}

private fun hasPreviewSupport(
    template: GlanceAdaptiveTemplate,
    surface: GlanceSurface,
): Boolean =
    when (surface) {
        AppWidgetSurface.MOBILE_HOME_SCREEN,
        AppWidgetSurface.MOBILE_LOCK_SCREEN -> AppWidgetToolingRegistry.hasBuiltInPreview(template)
        else -> false
    }

private fun unsupportedTemplateError(template: GlanceAdaptiveTemplate): IllegalArgumentException =
    IllegalArgumentException(
        "Unsupported template type for preview: ${template::class.java.simpleName}"
    )

private fun unsupportedRenderResultError(result: TemplateRenderResult): IllegalArgumentException =
    IllegalArgumentException(
        "Compose previews only support RemoteCompose outputs, got ${result::class.java.simpleName}"
    )
