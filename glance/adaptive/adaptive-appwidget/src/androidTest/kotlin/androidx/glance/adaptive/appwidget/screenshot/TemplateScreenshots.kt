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

package androidx.glance.adaptive.appwidget.screenshot

import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Build
import android.view.View
import android.widget.FrameLayout
import android.widget.RemoteViews
import androidx.annotation.ColorInt
import androidx.annotation.FloatRange
import androidx.annotation.RequiresApi
import androidx.compose.remote.creation.compose.ExperimentalRemoteCreationComposeApi
import androidx.compose.remote.creation.compose.capture.RemoteCreationDisplayInfo
import androidx.compose.remote.creation.compose.capture.RemoteDensity
import androidx.compose.remote.creation.compose.capture.captureSingleRemoteDocument
import androidx.compose.remote.creation.compose.layout.RemoteComposable
import androidx.compose.remote.player.core.RemoteDocument
import androidx.compose.remote.player.view.RemoteComposePlayer
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.IntSize
import androidx.glance.adaptive.appwidget.renderer.AppWidgetRenderResult
import androidx.glance.adaptive.appwidget.renderer.GlanceAppWidgetProfiles
import androidx.glance.adaptive.appwidget.renderer.RemoteComposeRenderResult
import androidx.glance.adaptive.appwidget.renderer.RemoteViewsRenderResult
import androidx.glance.adaptive.appwidget.selection.AppWidgetSurface
import androidx.glance.adaptive.core.selection.GlanceSurfaceSize
import androidx.glance.adaptive.core.templates.GlanceAdaptiveTemplate
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.screenshot.AndroidXScreenshotTestRule
import androidx.test.screenshot.matchers.MSSIMMatcher
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.runBlocking

/*
 * Screenshot harness for adaptive templates drawn with RemoteViews or RemoteCompose.
 *
 * A test renders a template for one container of the design's density matrix or an explicit surface
 * size, inflates the RemoteViews or plays the captured RemoteCompose document into a view laid out
 * at exactly that size, and compares the drawing with its golden in
 * platform/frameworks/support-golden. The harness knows nothing about any one template: a test
 * passes the template and the renderer that draws it.
 *
 * Drawings are deterministic: on API 31 and above, colors come from the fixed M3 baseline palette
 * rather than the wallpaper's dynamic colors, the locale is US English, and the font scale is the
 * default unless a test sets it.
 */

/** The screenshot rule of this module, whose goldens live under its project path. */
internal fun templateScreenshotRule(): AndroidXScreenshotTestRule =
    AndroidXScreenshotTestRule("glance/adaptive/adaptive-appwidget")

/**
 * The containers of the design's density matrix, by tier: the card sizes the Figma matrix draws (W1
 * 88, W2 177, W3 264 and W4 344 dp wide; H1 88, H2 132, H3 176, H4 264 and H5 352 dp tall), and the
 * Mini layouts of the lock screen.
 *
 * @property widthDp Width of the container.
 * @property heightDp Height of the container.
 * @property surface Surface the container is on.
 */
internal enum class TierSize(
    val widthDp: Int,
    val heightDp: Int,
    val surface: AppWidgetSurface = AppWidgetSurface.MOBILE_HOME_SCREEN,
) {
    W1H1(W1_DP, H1_DP),
    W1H2(W1_DP, H2_DP),
    W1H3(W1_DP, H3_DP),
    W1H4(W1_DP, H4_DP),
    W1H5(W1_DP, H5_DP),
    W2H1(W2_DP, H1_DP),
    W2H2(W2_DP, H2_DP),
    W2H3(W2_DP, H3_DP),
    W2H4(W2_DP, H4_DP),
    W2H5(W2_DP, H5_DP),
    W3H1(W3_DP, H1_DP),
    W3H2(W3_DP, H2_DP),
    W3H3(W3_DP, H3_DP),
    W3H4(W3_DP, H4_DP),
    W3H5(W3_DP, H5_DP),
    W4H1(W4_DP, H1_DP),
    W4H2(W4_DP, H2_DP),
    W4H3(W4_DP, H3_DP),
    W4H4(W4_DP, H4_DP),
    W4H5(W4_DP, H5_DP),

    /** The Mini bulb: a round button, on the lock screen. */
    MINI_BULB(56, 56, AppWidgetSurface.MOBILE_LOCK_SCREEN),

    /** The Mini strip: a glyph and a title on one line, on the lock screen. */
    MINI_STRIP(176, 24, AppWidgetSurface.MOBILE_LOCK_SCREEN);

    /** [surface] carrying this container's size. */
    val sizedSurface: AppWidgetSurface
        get() = surface.withDimensions(GlanceSurfaceSize(widthDp, heightDp))
}

private const val W1_DP = 88
private const val W2_DP = 177
private const val W3_DP = 264
private const val W4_DP = 344
private const val H1_DP = 88
private const val H2_DP = 132
private const val H3_DP = 176
private const val H4_DP = 264
private const val H5_DP = 352

/**
 * Returns the [TierSize] containers covered by minimal-data screenshot tests.
 *
 * Minimal cases are made to catch edge cases, and it is ok to skip these versions (lock-screen mini
 * sizes, [TierSize.W1H1], and H5 sizes).
 */
internal fun minimalScreenshotTierSizes(): List<TierSize> {
    val skippedSizes =
        setOf(
            TierSize.MINI_BULB,
            TierSize.MINI_STRIP,
            TierSize.W1H1,
            TierSize.W1H5,
            TierSize.W2H5,
            TierSize.W3H5,
            TierSize.W4H5,
        )
    return TierSize.entries.filterNot { it in skippedSizes }
}

/**
 * Draws [template] as [renderer] lays it out for [size], into a bitmap exactly as large as the
 * container.
 *
 * @param template The payload to draw.
 * @param renderer Draws [template]; it must produce RemoteViews or RemoteCompose output.
 * @param size The container, which also gives the surface unless [surface] overrides it.
 * @param surface The surface to draw for, sized as [size].
 * @param nightMode Whether to draw with the dark theme's colors.
 * @param fontScale The font scale to draw text at.
 * @return The drawing.
 */
internal fun <T : GlanceAdaptiveTemplate> renderTemplate(
    template: T,
    renderer: (T, AppWidgetSurface) -> AppWidgetRenderResult,
    size: TierSize,
    surface: AppWidgetSurface = size.surface,
    nightMode: Boolean = false,
    fontScale: Float = 1f,
): Bitmap =
    renderTemplate(
        template = template,
        renderer = renderer,
        surface = surface,
        dimensions = GlanceSurfaceSize(size.widthDp, size.heightDp),
        nightMode = nightMode,
        fontScale = fontScale,
    )

/**
 * Draws [template] as [renderer] lays it out for [surface] at [dimensions], into a bitmap matching
 * [dimensions].
 *
 * @param backgroundColor Canvas fill color behind the rendered view.
 */
internal fun <T : GlanceAdaptiveTemplate> renderTemplate(
    template: T,
    renderer: (T, AppWidgetSurface) -> AppWidgetRenderResult,
    surface: AppWidgetSurface,
    dimensions: GlanceSurfaceSize,
    nightMode: Boolean = false,
    fontScale: Float = 1f,
    @ColorInt backgroundColor: Int = Color.TRANSPARENT,
): Bitmap {
    val context = screenshotContext(nightMode, fontScale)
    val sized = surface.withDimensions(dimensions)
    val output = renderer(template, sized)
    val density = context.resources.displayMetrics.density
    val widthPx = (dimensions.widthDp * density).roundToInt()
    val heightPx = (dimensions.heightDp * density).roundToInt()
    return when (output) {
        is RemoteViewsRenderResult -> {
            val view = runBlocking {
                output.toRemoteViews(context, dimensions)
            }
                .apply(context, FrameLayout(context))
            drawAt(view, widthPx, heightPx, backgroundColor)
        }
        is RemoteComposeRenderResult -> {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                throw IllegalStateException(
                    "RemoteCompose screenshot rendering requires API 35+, but current SDK is " +
                        "${Build.VERSION.SDK_INT}."
                )
            }
            RemoteComposeImpl.render(
                context,
                output.content,
                widthPx,
                heightPx,
                nightMode,
                backgroundColor,
            )
        }
        else -> error("The renderer drew $output, which is neither RemoteViews nor RemoteCompose.")
    }
}

/**
 * Draws [template] as [renderer] lays it out for [size] and compares the drawing with the golden
 * named [golden].
 *
 * @param golden The golden's name, unique in this module, such as `quick_actions_smarthome_w4h4`.
 * @param threshold The least MSSIM similarity that matches the golden.
 * @see renderTemplate for the other parameters.
 */
internal fun <T : GlanceAdaptiveTemplate> AndroidXScreenshotTestRule.assertTemplateAgainstGolden(
    template: T,
    renderer: (T, AppWidgetSurface) -> AppWidgetRenderResult,
    size: TierSize,
    golden: String,
    surface: AppWidgetSurface = size.surface,
    nightMode: Boolean = false,
    fontScale: Float = 1f,
    @FloatRange(from = 0.0, to = 1.0) threshold: Double = 0.98,
) {
    val bitmap = renderTemplate(template, renderer, size, surface, nightMode, fontScale)
    assertBitmapAgainstGolden(bitmap, golden, MSSIMMatcher(threshold))
}

/**
 * Draws [template] as [renderer] lays it out for [surface] at [dimensions] and compares the drawing
 * with the golden named [golden].
 *
 * @param golden Golden name, unique in this module.
 * @param threshold Minimum MSSIM similarity required to match [golden].
 * @param backgroundColor Canvas fill color behind the rendered view.
 */
internal fun <T : GlanceAdaptiveTemplate> AndroidXScreenshotTestRule.assertTemplateAgainstGolden(
    template: T,
    renderer: (T, AppWidgetSurface) -> AppWidgetRenderResult,
    surface: AppWidgetSurface,
    dimensions: GlanceSurfaceSize,
    golden: String,
    nightMode: Boolean = false,
    fontScale: Float = 1f,
    @FloatRange(from = 0.0, to = 1.0) threshold: Double = 0.98,
    @ColorInt backgroundColor: Int = Color.TRANSPARENT,
) {
    val bitmap =
        renderTemplate(
            template,
            renderer,
            surface,
            dimensions,
            nightMode,
            fontScale,
            backgroundColor,
        )
    assertBitmapAgainstGolden(bitmap, golden, MSSIMMatcher(threshold))
}

/**
 * Draws a standalone [RemoteViews] built by [build] into a bitmap matching [dimensions].
 *
 * Used by component-level screenshot tests before a component is wired into a template selector.
 */
internal fun renderRemoteViews(
    dimensions: GlanceSurfaceSize,
    nightMode: Boolean = false,
    fontScale: Float = 1f,
    @ColorInt backgroundColor: Int = Color.TRANSPARENT,
    build: (Context) -> RemoteViews,
): Bitmap {
    val context = screenshotContext(nightMode, fontScale)
    val density = context.resources.displayMetrics.density
    val widthPx = (dimensions.widthDp * density).roundToInt()
    val heightPx = (dimensions.heightDp * density).roundToInt()
    val view = build(context).apply(context, FrameLayout(context))
    return drawAt(view, widthPx, heightPx, backgroundColor)
}

/**
 * Draws a standalone [RemoteViews] built by [build] at [dimensions] and compares the drawing with
 * the golden named [golden].
 */
internal fun AndroidXScreenshotTestRule.assertRemoteViewsAgainstGolden(
    dimensions: GlanceSurfaceSize,
    golden: String,
    nightMode: Boolean = false,
    fontScale: Float = 1f,
    @ColorInt backgroundColor: Int = Color.TRANSPARENT,
    @FloatRange(from = 0.0, to = 1.0) threshold: Double = 0.98,
    build: (Context) -> RemoteViews,
) {
    val bitmap = renderRemoteViews(dimensions, nightMode, fontScale, backgroundColor, build)
    assertBitmapAgainstGolden(bitmap, golden, MSSIMMatcher(threshold))
}

/**
 * Draws a standalone `@RemoteComposable` [content] into a bitmap matching [dimensions].
 *
 * Used by component-level RemoteCompose screenshot tests before a component is wired into a
 * template selector.
 */
internal fun renderRemoteCompose(
    dimensions: GlanceSurfaceSize,
    nightMode: Boolean = false,
    fontScale: Float = 1f,
    @ColorInt backgroundColor: Int = Color.TRANSPARENT,
    content: @RemoteComposable @Composable () -> Unit,
): Bitmap {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) {
        throw IllegalStateException(
            "RemoteCompose screenshot rendering requires API 35+, but current SDK is " +
                "${Build.VERSION.SDK_INT}."
        )
    }
    val context = screenshotContext(nightMode, fontScale)
    val density = context.resources.displayMetrics.density
    val widthPx = (dimensions.widthDp * density).roundToInt()
    val heightPx = (dimensions.heightDp * density).roundToInt()
    return RemoteComposeImpl.render(
        context = context,
        content = content,
        widthPx = widthPx,
        heightPx = heightPx,
        nightMode = nightMode,
        backgroundColor = backgroundColor,
    )
}

/**
 * Draws a standalone `@RemoteComposable` [content] at [dimensions] and compares the drawing with
 * the golden named [golden].
 */
internal fun AndroidXScreenshotTestRule.assertRemoteComposeAgainstGolden(
    dimensions: GlanceSurfaceSize,
    golden: String,
    nightMode: Boolean = false,
    fontScale: Float = 1f,
    @ColorInt backgroundColor: Int = Color.TRANSPARENT,
    @FloatRange(from = 0.0, to = 1.0) threshold: Double = 0.98,
    content: @RemoteComposable @Composable () -> Unit,
) {
    val bitmap = renderRemoteCompose(dimensions, nightMode, fontScale, backgroundColor, content)
    assertBitmapAgainstGolden(bitmap, golden, MSSIMMatcher(threshold))
}

@RequiresApi(Build.VERSION_CODES.VANILLA_ICE_CREAM)
private object RemoteComposeImpl {
    @Suppress("RestrictedApiAndroidX")
    @OptIn(ExperimentalRemoteCreationComposeApi::class)
    fun render(
        context: Context,
        content: @RemoteComposable @Composable () -> Unit,
        widthPx: Int,
        heightPx: Int,
        nightMode: Boolean,
        @ColorInt backgroundColor: Int,
    ): Bitmap {
        val captureContext = baselineSystemColorContext(context)
        val bytes = runBlocking {
            captureSingleRemoteDocument(
                context = captureContext,
                creationDisplayInfo =
                    RemoteCreationDisplayInfo(
                        context = captureContext,
                        size = IntSize(width = widthPx, height = heightPx),
                    ),
                density = RemoteDensity.Host,
                profile = GlanceAppWidgetProfiles.widgetsV7,
                content = content,
            )
        }
            .bytes
        val remoteDocument = RemoteDocument(bytes)
        // Clear system color indices before setDocument so ThemeSupport keeps the baseline colors.
        val themedColors = remoteDocument.document.themedColors
        if (themedColors != null) {
            for (index in themedColors.indices) {
                themedColors[index].mLightModeIndex = -1
                themedColors[index].mDarkModeIndex = -1
            }
        }
        val player =
            RemoteComposePlayer(context).apply {
                setTheme(
                    if (nightMode) RemoteComposePlayer.THEME_DARK
                    else RemoteComposePlayer.THEME_LIGHT
                )
                setDocument(remoteDocument)
                setUseChoreographer(false)
            }
        return drawAt(player, widthPx, heightPx, backgroundColor)
    }
}

/** Rejects `@android:color/system_*` lookups so `RemoteComposePalette` uses M3 baseline colors. */
private fun baselineSystemColorContext(base: Context): Context =
    object : ContextWrapper(base) {
        private val baseResources = base.resources

        @Suppress("DEPRECATION")
        private val baselineResources =
            object :
                Resources(
                    baseResources.assets,
                    baseResources.displayMetrics,
                    baseResources.configuration,
                ) {
                override fun getColor(id: Int, theme: Theme?): Int {
                    if (isAndroidSystemColor(id)) {
                        throw NotFoundException(
                            "System color suppressed for deterministic M3 baseline screenshots."
                        )
                    }
                    return baseResources.getColor(id, theme)
                }

                private fun isAndroidSystemColor(id: Int): Boolean =
                    try {
                        baseResources.getResourcePackageName(id) == "android" &&
                            baseResources.getResourceTypeName(id) == "color" &&
                            baseResources.getResourceEntryName(id).startsWith("system_")
                    } catch (_: NotFoundException) {
                        false
                    }
            }

        override fun getResources(): Resources = baselineResources
    }

/**
 * The test app's context, with the US English locale, the given [fontScale], and the dark or light
 * theme by [nightMode].
 */
internal fun screenshotContext(nightMode: Boolean, fontScale: Float): Context {
    val base = InstrumentationRegistry.getInstrumentation().targetContext
    val config =
        Configuration(base.resources.configuration).apply {
            uiMode =
                (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
                    if (nightMode) {
                        Configuration.UI_MODE_NIGHT_YES
                    } else {
                        Configuration.UI_MODE_NIGHT_NO
                    }
            this.fontScale = fontScale
            setLocale(Locale.US)
        }
    return base.createConfigurationContext(config)
}

/** Measures and lays [view] out at exactly [widthPx] by [heightPx], and draws it into a bitmap. */
private fun drawAt(
    view: View,
    widthPx: Int,
    heightPx: Int,
    @ColorInt backgroundColor: Int = Color.TRANSPARENT,
): Bitmap {
    view.measure(
        View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY),
        View.MeasureSpec.makeMeasureSpec(heightPx, View.MeasureSpec.EXACTLY),
    )
    view.layout(0, 0, widthPx, heightPx)
    val bitmap = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
    if (backgroundColor != Color.TRANSPARENT) {
        bitmap.eraseColor(backgroundColor)
    }
    view.draw(Canvas(bitmap))
    return bitmap
}
