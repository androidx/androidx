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

import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Build
import android.widget.RemoteViews
import androidx.compose.remote.creation.compose.layout.RemoteBox
import androidx.compose.remote.creation.compose.modifier.RemoteModifier
import androidx.compose.remote.creation.compose.modifier.background
import androidx.compose.remote.creation.compose.modifier.fillMaxSize
import androidx.glance.adaptive.appwidget.R
import androidx.glance.adaptive.appwidget.components.RemoteComposePalette
import androidx.glance.adaptive.appwidget.matrix.MatrixCardContent
import androidx.glance.adaptive.appwidget.matrix.remotecompose.RemoteComposeMatrixRenderer
import androidx.glance.adaptive.appwidget.renderer.AppWidgetRenderResult
import androidx.glance.adaptive.appwidget.renderer.RemoteViewsRenderResult
import androidx.glance.adaptive.appwidget.selection.AppWidgetSurface
import androidx.glance.adaptive.core.selection.GlanceSurfaceSize
import androidx.glance.adaptive.core.slots.Badge
import androidx.glance.adaptive.core.slots.Ring
import androidx.glance.adaptive.core.slots.TemplateText
import androidx.glance.adaptive.core.templates.GlanceAdaptiveTemplate
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.filters.SmallTest
import com.google.common.truth.Truth.assertThat
import java.util.Locale
import kotlin.math.roundToInt
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class TemplateScreenshotsTest {

    private val template = object : GlanceAdaptiveTemplate() {}

    @Test
    fun renderTemplate_drawsExactlyTheContainer() {
        var drawnFor: AppWidgetSurface? = null
        val renderer: (GlanceAdaptiveTemplate, AppWidgetSurface) -> AppWidgetRenderResult =
            { _, surface ->
                drawnFor = surface
                RemoteViewsRenderResult { context, _ ->
                    RemoteViews(context.packageName, android.R.layout.simple_list_item_1)
                }
            }

        val bitmap = renderTemplate(template, renderer, TierSize.W4H3)

        val density = screenshotContext(nightMode = false, fontScale = 1f).resources.displayMetrics
        assertThat(bitmap.width).isEqualTo((344 * density.density).roundToInt())
        assertThat(bitmap.height).isEqualTo((176 * density.density).roundToInt())
        assertThat(drawnFor).isEqualTo(AppWidgetSurface.MOBILE_HOME_SCREEN)
        assertThat(drawnFor!!.dimensions.widthDp).isEqualTo(344)
        assertThat(drawnFor!!.dimensions.heightDp).isEqualTo(176)
    }

    @Test
    fun renderRemoteViews_drawsExactComponentContainerAndAppliesThemeAndFontScale() {
        var capturedNightMode = false
        var capturedFontScale = 0f
        val bitmap =
            renderRemoteViews(
                dimensions = GlanceSurfaceSize(176, 88),
                nightMode = true,
                fontScale = 1.5f,
            ) { context ->
                val config = context.resources.configuration
                capturedNightMode =
                    (config.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                        Configuration.UI_MODE_NIGHT_YES
                capturedFontScale = config.fontScale
                RemoteViews(context.packageName, android.R.layout.simple_list_item_1)
            }

        val density = screenshotContext(nightMode = true, fontScale = 1.5f).resources.displayMetrics
        assertThat(bitmap.width).isEqualTo((176 * density.density).roundToInt())
        assertThat(bitmap.height).isEqualTo((88 * density.density).roundToInt())
        assertThat(capturedNightMode).isTrue()
        assertThat(capturedFontScale).isEqualTo(1.5f)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.VANILLA_ICE_CREAM)
    @Test
    fun renderRemoteCompose_drawsExactComponentContainerWithBaselinePalette() {
        val lightBackground =
            screenshotContext(nightMode = false, fontScale = 1f)
                .getColor(R.color.glance_adaptive_appwidget_remoteviews_widget_background)
        val darkBackground =
            screenshotContext(nightMode = true, fontScale = 1f)
                .getColor(R.color.glance_adaptive_appwidget_remoteviews_widget_background)

        val lightBitmap =
            renderRemoteCompose(dimensions = GlanceSurfaceSize(120, 80), nightMode = false) {
                RemoteBox(modifier = RemoteModifier.fillMaxSize()) {
                    RemoteBox(
                        modifier =
                            RemoteModifier.fillMaxSize()
                                .background(RemoteComposePalette.widgetBackground)
                    )
                }
            }
        val darkBitmap =
            renderRemoteCompose(dimensions = GlanceSurfaceSize(120, 80), nightMode = true) {
                RemoteBox(modifier = RemoteModifier.fillMaxSize()) {
                    RemoteBox(
                        modifier =
                            RemoteModifier.fillMaxSize()
                                .background(RemoteComposePalette.widgetBackground)
                    )
                }
            }

        val density = screenshotContext(nightMode = false, fontScale = 1f).resources.displayMetrics
        assertThat(lightBitmap.width).isEqualTo((120 * density.density).roundToInt())
        assertThat(lightBitmap.height).isEqualTo((80 * density.density).roundToInt())
        assertThat(lightBitmap.getPixel(lightBitmap.width / 2, lightBitmap.height / 2))
            .isEqualTo(lightBackground)
        assertThat(darkBitmap.getPixel(darkBitmap.width / 2, darkBitmap.height / 2))
            .isEqualTo(darkBackground)
    }

    @Test
    fun tierSizes_matchTheDesignsMatrix() {
        assertThat(TierSize.W1H1.widthDp).isEqualTo(88)
        assertThat(TierSize.W2H2.widthDp).isEqualTo(177)
        assertThat(TierSize.W3H3.heightDp).isEqualTo(176)
        assertThat(TierSize.W4H4.widthDp).isEqualTo(344)
        assertThat(TierSize.W4H4.heightDp).isEqualTo(264)
        assertThat(TierSize.MINI_BULB.surface).isEqualTo(AppWidgetSurface.MOBILE_LOCK_SCREEN)
        assertThat(TierSize.MINI_STRIP.heightDp).isEqualTo(24)
    }

    @Test
    fun screenshotContext_fixesTheLocaleThemeAndFontScale() {
        val dark = screenshotContext(nightMode = true, fontScale = 2f).resources.configuration

        assertThat(dark.uiMode and Configuration.UI_MODE_NIGHT_MASK)
            .isEqualTo(Configuration.UI_MODE_NIGHT_YES)
        assertThat(dark.fontScale).isEqualTo(2f)
        assertThat(dark.locales[0]).isEqualTo(Locale.US)
    }

    @Test
    fun screenshotContext_drawsWithTheBaselinePaletteRatherThanTheWallpapers() {
        val light = screenshotContext(nightMode = false, fontScale = 1f)
        val dark = screenshotContext(nightMode = true, fontScale = 1f)

        // The M3 baseline primary, whatever the device's wallpaper.
        assertThat(light.getColor(R.color.glance_adaptive_appwidget_remoteviews_primary))
            .isEqualTo(0xff6750a4.toInt())
        assertThat(dark.getColor(R.color.glance_adaptive_appwidget_remoteviews_primary))
            .isEqualTo(0xffd0bcff.toInt())
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.VANILLA_ICE_CREAM)
    @Test
    fun renderTemplate_drawsRemoteComposeWithDeterministicBaselinePalette() {
        val lightContext = screenshotContext(nightMode = false, fontScale = 1f)
        val darkContext = screenshotContext(nightMode = true, fontScale = 1f)
        val baselineLightBackground =
            lightContext.getColor(R.color.glance_adaptive_appwidget_remoteviews_widget_background)
        val baselineDarkBackground =
            darkContext.getColor(R.color.glance_adaptive_appwidget_remoteviews_widget_background)
        val baselineLightPrimary =
            lightContext.getColor(R.color.glance_adaptive_appwidget_remoteviews_primary)
        val baselineDarkPrimary =
            darkContext.getColor(R.color.glance_adaptive_appwidget_remoteviews_primary)

        val emptyCardRenderer = matrixCardRenderer { MatrixCardContent() }
        val lightBitmap =
            renderTemplate(template, emptyCardRenderer, TierSize.W2H1, nightMode = false)
        val darkBitmap =
            renderTemplate(template, emptyCardRenderer, TierSize.W2H1, nightMode = true)

        val density = lightContext.resources.displayMetrics
        assertThat(lightBitmap.width).isEqualTo((177 * density.density).roundToInt())
        assertThat(lightBitmap.height).isEqualTo((88 * density.density).roundToInt())
        assertThat(lightBitmap.getPixel(lightBitmap.width / 2, lightBitmap.height / 2))
            .isEqualTo(baselineLightBackground)
        assertThat(darkBitmap.getPixel(darkBitmap.width / 2, darkBitmap.height / 2))
            .isEqualTo(baselineDarkBackground)

        val textCardRenderer = matrixCardRenderer {
            MatrixCardContent(primary = TemplateText("11,056"))
        }
        val darkTextBitmap =
            renderTemplate(template, textCardRenderer, TierSize.W2H1, nightMode = true)
        assertThat(darkTextBitmap.containsColor(baselineDarkPrimary)).isTrue()
        assertThat(darkTextBitmap.containsColor(baselineLightPrimary)).isFalse()
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.VANILLA_ICE_CREAM)
    @Test
    fun renderTemplate_explicitDimensionsAndBackground_drawsExactContainer() {
        var drawnFor: AppWidgetSurface? = null
        val renderer: (GlanceAdaptiveTemplate, AppWidgetSurface) -> AppWidgetRenderResult =
            { tpl, surface ->
                drawnFor = surface
                RemoteComposeMatrixRenderer.render(tpl, MatrixCardContent(), surface)
            }

        val bitmap =
            renderTemplate(
                template = template,
                renderer = renderer,
                surface = AppWidgetSurface.XR,
                dimensions = GlanceSurfaceSize(420, 96),
                backgroundColor = Color.BLACK,
            )

        val density = screenshotContext(nightMode = false, fontScale = 1f).resources.displayMetrics
        assertThat(bitmap.width).isEqualTo((420 * density.density).roundToInt())
        assertThat(bitmap.height).isEqualTo((96 * density.density).roundToInt())
        assertThat(drawnFor).isEqualTo(AppWidgetSurface.XR)
        assertThat(drawnFor!!.dimensions).isEqualTo(GlanceSurfaceSize(420, 96))
        assertThat(bitmap.getPixel(0, 0)).isEqualTo(Color.BLACK)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.VANILLA_ICE_CREAM)
    @Test
    fun renderTemplate_remoteComposeAppliesFontScale() {
        val baselineLightBackground =
            screenshotContext(nightMode = false, fontScale = 1f)
                .getColor(R.color.glance_adaptive_appwidget_remoteviews_widget_background)
        val textCardRenderer = matrixCardRenderer {
            MatrixCardContent(primary = TemplateText("11,056"))
        }

        val defaultFontBitmap =
            renderTemplate(template, textCardRenderer, TierSize.W3H2, fontScale = 1f)
        val largeFontBitmap =
            renderTemplate(template, textCardRenderer, TierSize.W3H2, fontScale = 2f)

        assertThat(largeFontBitmap.sameAs(defaultFontBitmap)).isFalse()
        assertThat(largeFontBitmap.countPixelsNotEqualTo(baselineLightBackground))
            .isGreaterThan(defaultFontBitmap.countPixelsNotEqualTo(baselineLightBackground))
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.VANILLA_ICE_CREAM)
    @Test
    fun renderTemplate_remoteComposeIsDeterministicAcrossCaptures() {
        val cardRenderer = matrixCardRenderer {
            MatrixCardContent(
                leading = Ring(progress = 0.65f),
                primary = TemplateText("11,056"),
                secondary = TemplateText("Steps"),
                actions = listOf(TemplateText("65%"), Badge(label = "Z2")),
            )
        }

        val first = renderTemplate(template, cardRenderer, TierSize.W3H2, nightMode = true)
        val second = renderTemplate(template, cardRenderer, TierSize.W3H2, nightMode = true)

        assertThat(first.sameAs(second)).isTrue()
    }

    private fun matrixCardRenderer(
        content: () -> MatrixCardContent
    ): (GlanceAdaptiveTemplate, AppWidgetSurface) -> AppWidgetRenderResult = { tpl, surface ->
        RemoteComposeMatrixRenderer.render(tpl, content(), surface)
    }

    private fun Bitmap.containsColor(color: Int): Boolean {
        val pixels = IntArray(width * height)
        getPixels(pixels, 0, width, 0, 0, width, height)
        for (i in pixels.indices) {
            if (pixels[i] == color) return true
        }
        return false
    }

    private fun Bitmap.countPixelsNotEqualTo(color: Int): Int {
        val pixels = IntArray(width * height)
        getPixels(pixels, 0, width, 0, 0, width, height)
        var count = 0
        for (i in pixels.indices) {
            if (pixels[i] != color) count++
        }
        return count
    }
}
