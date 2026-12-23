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

package androidx.glance.adaptive.appwidget.templates.track.xr

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.util.DisplayMetrics
import androidx.compose.remote.core.operations.DrawArc
import androidx.compose.remote.core.operations.layout.managers.ColumnLayout
import androidx.compose.remote.core.operations.layout.managers.CoreText
import androidx.compose.remote.core.operations.layout.managers.RowLayout
import androidx.compose.remote.core.semantics.AccessibleComponent
import androidx.compose.remote.core.semantics.CoreSemantics
import androidx.glance.adaptive.appwidget.components.TEST_VECTOR_GLYPH
import androidx.glance.adaptive.appwidget.components.captureAndRender
import androidx.glance.adaptive.appwidget.components.dpToPx
import androidx.glance.adaptive.appwidget.components.layoutChildren
import androidx.glance.adaptive.appwidget.components.withDensityDpi
import androidx.glance.adaptive.appwidget.components.withFontScale
import androidx.glance.adaptive.appwidget.selection.AppWidgetSurface
import androidx.glance.adaptive.core.selection.GlanceSurfaceSize
import androidx.glance.adaptive.core.slots.Badge
import androidx.glance.adaptive.core.slots.Icon
import androidx.glance.adaptive.core.slots.Ring
import androidx.glance.adaptive.core.slots.TemplateText
import androidx.glance.adaptive.core.templates.AdaptiveIcon
import androidx.glance.adaptive.core.templates.AdaptiveStatusTag
import androidx.glance.adaptive.core.templates.AdaptiveText
import androidx.glance.adaptive.core.templates.BarChart
import androidx.glance.adaptive.core.templates.ChartBar
import androidx.glance.adaptive.core.templates.ProgressRing
import androidx.glance.adaptive.core.templates.track.trackTemplate
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import kotlin.math.floor
import kotlin.math.sqrt
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@Config(sdk = [37], qualifiers = "xhdpi")
@RunWith(RobolectricTestRunner::class)
@Suppress("RestrictedApiAndroidX")
class XrTrackTemplateRendererTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    // region XrTrackSelector

    @Test
    fun selector_compactHeight_omitsSupportingAndReportsDroppedSlots() {
        val template = trackTemplate {
            smallVisual(ProgressRing(0.75f))
            primary(AdaptiveText("7,922"))
            secondary(AdaptiveText("steps"))
            supporting { add(AdaptiveText("Goal: 10,000")) }
        }

        val content =
            XrTrackSelector.select(
                template,
                AppWidgetSurface.XR.withDimensions(GlanceSurfaceSize(420, 96)),
            )

        assertThat(content.layout).isEqualTo(XrTrackLayout.Compact)
        assertThat(content.supporting).isEmpty()
        assertThat(content.hasDroppedSlots).isTrue()
    }

    @Test
    fun selector_compactHeightWithoutSupportingOrHero_reportsNoDroppedSlots() {
        val template = trackTemplate {
            smallVisual(ProgressRing(0.75f))
            primary(AdaptiveText("7,922"))
            secondary(AdaptiveText("steps"))
        }

        val content =
            XrTrackSelector.select(
                template,
                AppWidgetSurface.XR.withDimensions(GlanceSurfaceSize(420, 96)),
            )

        assertThat(content.layout).isEqualTo(XrTrackLayout.Compact)
        assertThat(content.leading).isEqualTo(Ring(0.75f))
        assertThat(content.primary).isEqualTo(TemplateText("7,922"))
        assertThat(content.secondary).isEqualTo(TemplateText("steps"))
        assertThat(content.supporting).isEmpty()
        assertThat(content.hasDroppedSlots).isFalse()
    }

    @Test
    fun selector_unspecifiedDimensions_selectsCompact() {
        val template = trackTemplate {
            smallVisual(ProgressRing(0.5f))
            primary(AdaptiveText("7,922"))
            supporting { add(AdaptiveText("Goal: 10,000")) }
        }

        val content = XrTrackSelector.select(template, AppWidgetSurface.XR)

        assertThat(content.layout).isEqualTo(XrTrackLayout.Compact)
        assertThat(content.supporting).isEmpty()
        assertThat(content.hasDroppedSlots).isTrue()
    }

    @Test
    fun selector_heightJustBelowExpandedThreshold_selectsCompactAndReportsDroppedSlots() {
        val template = trackTemplate {
            smallVisual(ProgressRing(0.75f))
            primary(AdaptiveText("7,922"))
            secondary(AdaptiveText("steps"))
            supporting { add(AdaptiveText("Goal: 10,000")) }
        }

        val content =
            XrTrackSelector.select(
                template,
                AppWidgetSurface.XR.withDimensions(GlanceSurfaceSize(420, 135)),
            )

        assertThat(content.layout).isEqualTo(XrTrackLayout.Compact)
        assertThat(content.supporting).isEmpty()
        assertThat(content.hasDroppedSlots).isTrue()
    }

    @Test
    fun selector_expandedHeightWithSupporting_keepsUpToThreeItems() {
        val supporting =
            listOf(TemplateText("Goal: 10k"), Badge("On track"), TemplateText("4.8 km"))
        val template = trackTemplate {
            smallVisual(ProgressRing(0.75f))
            primary(AdaptiveText("7,922"))
            secondary(AdaptiveText("steps"))
            supporting {
                add(AdaptiveText("Goal: 10k"))
                add(AdaptiveStatusTag("On track"))
                add(AdaptiveText("4.8 km"))
            }
        }

        val content =
            XrTrackSelector.select(
                template,
                AppWidgetSurface.XR.withDimensions(GlanceSurfaceSize(420, 136)),
            )

        assertThat(content.layout).isEqualTo(XrTrackLayout.Expanded)
        assertThat(content.supporting).containsExactlyElementsIn(supporting).inOrder()
        assertThat(content.hasDroppedSlots).isFalse()
    }

    @Test
    fun selector_expandedHeightWithoutSupporting_fallsBackToCompact() {
        val template = trackTemplate {
            smallVisual(ProgressRing(0.75f))
            primary(AdaptiveText("7,922"))
            secondary(AdaptiveText("steps"))
        }

        val content =
            XrTrackSelector.select(
                template,
                AppWidgetSurface.XR.withDimensions(GlanceSurfaceSize(420, 136)),
            )

        assertThat(content.layout).isEqualTo(XrTrackLayout.Compact)
        assertThat(content.supporting).isEmpty()
        assertThat(content.hasDroppedSlots).isFalse()
    }

    @Test
    fun selector_leadingIconAndSupporting_flagsDroppedHero() {
        val template = trackTemplate {
            smallVisual(AdaptiveIcon.fromResource(TEST_VECTOR_GLYPH))
            primary(AdaptiveText("7,922"))
            heroVisual(BarChart(listOf(ChartBar(4f / 8f), ChartBar(6f / 8f), ChartBar(1f))))
            supporting { add(AdaptiveText("Goal: 10k")) }
        }

        val content =
            XrTrackSelector.select(
                template,
                AppWidgetSurface.XR.withDimensions(GlanceSurfaceSize(420, 136)),
            )

        assertThat(content.layout).isEqualTo(XrTrackLayout.Expanded)
        assertThat(content.leading).isEqualTo(Icon(TEST_VECTOR_GLYPH))
        assertThat(content.supporting).containsExactly(TemplateText("Goal: 10k"))
        assertThat(content.hasDroppedSlots).isTrue()
    }

    @Test
    fun selector_emptySupporting_selectsCompactWithoutDroppedSlots() {
        val template = trackTemplate {
            smallVisual(ProgressRing(0.4f))
            primary(AdaptiveText("7,922"))
            supporting {}
        }
        val content =
            XrTrackSelector.select(
                template,
                AppWidgetSurface.XR.withDimensions(GlanceSurfaceSize(420, 136)),
            )
        assertThat(content.layout).isEqualTo(XrTrackLayout.Compact)
        assertThat(content.supporting).isEmpty()
        assertThat(content.hasDroppedSlots).isFalse()
    }

    // endregion

    // region XrTrackTemplateRenderer

    @Test
    fun renderer_compact_capturesAndRendersPrimarySecondaryAndProgressRing() = runTest {
        val template = trackTemplate {
            smallVisual(ProgressRing(0.75f, AdaptiveIcon.fromResource(TEST_VECTOR_GLYPH)))
            primary(AdaptiveText("7,922"))
            secondary(AdaptiveText("steps"))
            supporting { add(AdaptiveText("Goal: 10,000")) }
        }
        val surface = AppWidgetSurface.XR.withDimensions(GlanceSurfaceSize(420, 96))
        val archetype = XrTrackSelector.select(template, surface)

        val rendered =
            captureAndRender(context, widthDp = 420, heightDp = 96) {
                XrTrackTemplateRenderer.renderRemoteCompose(template, archetype, surface).invoke()
            }

        assertThat(rendered.texts()).containsExactly("7,922", "steps").inOrder()
        assertThat(rendered.operationsOfType<DrawArc>()).hasSize(2)
    }

    @Test
    fun renderer_expanded_capturesAndRendersSupportingTextsAndBadge() = runTest {
        val template = trackTemplate {
            smallVisual(ProgressRing(0.6f, AdaptiveIcon.fromResource(TEST_VECTOR_GLYPH)))
            primary(AdaptiveText("7,922"))
            secondary(AdaptiveText("steps"))
            supporting {
                add(AdaptiveText("Goal: 10k"))
                add(AdaptiveStatusTag("On track"))
                add(AdaptiveText("4.8 km"))
            }
        }
        val surface = AppWidgetSurface.XR.withDimensions(GlanceSurfaceSize(420, 136))
        val archetype = XrTrackSelector.select(template, surface)

        val rendered =
            captureAndRender(context, widthDp = 420, heightDp = 136) {
                XrTrackTemplateRenderer.renderRemoteCompose(template, archetype, surface).invoke()
            }

        assertThat(rendered.texts())
            .containsExactly("7,922", "steps", "Goal: 10k", "On track", "4.8 km")
            .inOrder()
        assertThat(rendered.operationsOfType<DrawArc>()).hasSize(2)
    }

    @Test
    fun renderer_leadingIcon_rendersIconSemanticsWithoutProgressRing() = runTest {
        val template = trackTemplate {
            smallVisual(AdaptiveIcon.fromResource(TEST_VECTOR_GLYPH))
            primary(AdaptiveText("42"))
        }
        val surface = AppWidgetSurface.XR.withDimensions(GlanceSurfaceSize(420, 96))
        val archetype =
            XrTrackContent(
                layout = XrTrackLayout.Compact,
                leading = Icon(TEST_VECTOR_GLYPH, contentDescription = "Activity"),
                primary = TemplateText("42"),
                secondary = TemplateText("min"),
                supporting = emptyList(),
                hasDroppedSlots = false,
            )

        val rendered =
            captureAndRender(context, widthDp = 420, heightDp = 96) {
                XrTrackTemplateRenderer.renderRemoteCompose(template, archetype, surface).invoke()
            }

        assertThat(rendered.texts()).containsExactly("42", "min").inOrder()
        assertThat(rendered.operationsOfType<DrawArc>()).isEmpty()
        val semantics = rendered.operationsOfType<CoreSemantics>()
        assertThat(semantics.any { it.role == AccessibleComponent.Role.IMAGE }).isTrue()
    }

    @Test
    fun renderer_leadingAdaptiveIcon_rendersDecorativeIconWithoutProgressRing() = runTest {
        val template = trackTemplate {
            smallVisual(AdaptiveIcon.fromResource(TEST_VECTOR_GLYPH))
            primary(AdaptiveText("42"))
            secondary(AdaptiveText("min"))
            heroVisual(BarChart(listOf(ChartBar(20f / 42f), ChartBar(1f))))
        }
        val surface = AppWidgetSurface.XR.withDimensions(GlanceSurfaceSize(420, 96))
        val archetype = XrTrackSelector.select(template, surface)

        val rendered =
            captureAndRender(context, widthDp = 420, heightDp = 96) {
                XrTrackTemplateRenderer.renderRemoteCompose(template, archetype, surface).invoke()
            }

        assertThat(archetype.leading).isEqualTo(Icon(TEST_VECTOR_GLYPH))
        assertThat(rendered.texts()).containsExactly("42", "min").inOrder()
        assertThat(rendered.operationsOfType<DrawArc>()).isEmpty()
        val mainRowChildren = rendered.operationsOfType<RowLayout>().first().layoutChildren()
        assertThat(mainRowChildren).hasSize(5)
        val iconBox = mainRowChildren.first()
        assertThat(iconBox.width).isGreaterThan(0f)
        assertThat(iconBox.height).isEqualTo(iconBox.width)
        val semantics = rendered.operationsOfType<CoreSemantics>()
        assertThat(semantics.any { it.role == AccessibleComponent.Role.IMAGE }).isFalse()
    }

    @Test
    fun renderer_zeroProgressRing_drawsOnlyTrackArc() = runTest {
        val template = trackTemplate {
            smallVisual(ProgressRing(0f))
            primary(AdaptiveText("0"))
            secondary(AdaptiveText("steps"))
        }
        val surface = AppWidgetSurface.XR.withDimensions(GlanceSurfaceSize(420, 96))
        val archetype = XrTrackSelector.select(template, surface)

        val rendered =
            captureAndRender(context, widthDp = 420, heightDp = 96) {
                XrTrackTemplateRenderer.renderRemoteCompose(template, archetype, surface).invoke()
            }

        assertThat(rendered.texts()).containsExactly("0", "steps").inOrder()
        assertThat(rendered.operationsOfType<DrawArc>()).hasSize(1)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun renderer_compact_clipsOuterBorderStrokeAtPillCorners() = runTest {
        val template = trackTemplate {
            smallVisual(ProgressRing(0.75f, AdaptiveIcon.fromResource(TEST_VECTOR_GLYPH)))
            primary(AdaptiveText("7,922"))
            secondary(AdaptiveText("steps"))
        }
        val surface = AppWidgetSurface.XR.withDimensions(GlanceSurfaceSize(420, 96))
        val archetype = XrTrackSelector.select(template, surface)

        val rendered =
            captureAndRender(context, widthDp = 420, heightDp = 96) {
                XrTrackTemplateRenderer.renderRemoteCompose(template, archetype, surface).invoke()
            }

        // 96dp tall at xhdpi (2.0) -> 96px pill radius; diagonal curve entry is 96 * (1 - 1/sqrt2)
        // ~= 28.1px. Without the b/572035689 workaround, the 8dp (16px) outer stroke leaks from
        // d=18..27.
        assertCleanRoundedCorners(rendered.bitmap, cornerRadiusPx = 48.dpToPx(context))
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun renderer_crossDensity_phoneCaptureToGlassesPlayback_scalesAndClipsConsistently() = runTest {
        val phoneContext = context.withDensityDpi(DisplayMetrics.DENSITY_XXHIGH) // 3.0x
        val glassesContext = context.withDensityDpi(DisplayMetrics.DENSITY_MEDIUM) // 1.0x
        val scaledGlassesContext = glassesContext.withFontScale(1.25f)

        val expandedTemplate = trackTemplate {
            smallVisual(ProgressRing(0.6f, AdaptiveIcon.fromResource(TEST_VECTOR_GLYPH)))
            primary(AdaptiveText("7,922"))
            secondary(AdaptiveText("steps"))
            supporting {
                add(AdaptiveText("Goal: 10k"))
                add(AdaptiveStatusTag("On track"))
                add(AdaptiveText("4.8 km"))
            }
        }
        val expandedSurface = AppWidgetSurface.XR.withDimensions(GlanceSurfaceSize(420, 136))
        val expandedArchetype = XrTrackSelector.select(expandedTemplate, expandedSurface)

        val expandedRendered =
            captureAndRender(
                context = scaledGlassesContext,
                widthDp = 420,
                heightDp = 136,
                captureContext = phoneContext,
            ) {
                XrTrackTemplateRenderer.renderRemoteCompose(
                        expandedTemplate,
                        expandedArchetype,
                        expandedSurface,
                    )
                    .invoke()
            }

        val contentColumn = expandedRendered.operationsOfType<ColumnLayout>().first()
        assertThat(contentColumn.paddingLeft).isWithin(0.5f).of(20.dpToPx(scaledGlassesContext))
        assertThat(contentColumn.paddingTop).isWithin(0.5f).of(20.dpToPx(scaledGlassesContext))
        val texts = expandedRendered.operationsOfType<CoreText>()
        val primaryText = texts[0]
        val secondaryText = texts[1]
        // Primary 48sp resolves at glasses density 1.0x (48px, dampened by non-linear font scaling)
        // instead of baked phone density 3.0x (144px); secondary 20sp reflects both glasses density
        // (1.0x) and host fontScale (1.25x -> 20 + 12 * 0.25 = 23px).
        assertThat(primaryText.fontSizeValue).isWithin(0.5f).of(48f)
        assertThat(secondaryText.fontSizeValue).isWithin(0.5f).of(23f)
        assertCleanRoundedCorners(
            expandedRendered.bitmap,
            cornerRadiusPx = 36.dpToPx(scaledGlassesContext),
        )

        val compactTemplate = trackTemplate {
            smallVisual(ProgressRing(0.75f, AdaptiveIcon.fromResource(TEST_VECTOR_GLYPH)))
            primary(AdaptiveText("7,922"))
            secondary(AdaptiveText("steps"))
        }
        val compactSurface = AppWidgetSurface.XR.withDimensions(GlanceSurfaceSize(420, 96))
        val compactArchetype = XrTrackSelector.select(compactTemplate, compactSurface)

        val compactRendered =
            captureAndRender(
                context = glassesContext,
                widthDp = 420,
                heightDp = 96,
                captureContext = phoneContext,
            ) {
                XrTrackTemplateRenderer.renderRemoteCompose(
                        compactTemplate,
                        compactArchetype,
                        compactSurface,
                    )
                    .invoke()
            }

        val compactColumn = compactRendered.operationsOfType<ColumnLayout>().first()
        assertThat(compactColumn.paddingLeft).isWithin(0.5f).of(20.dpToPx(glassesContext))
        assertCleanRoundedCorners(
            compactRendered.bitmap,
            cornerRadiusPx = 48.dpToPx(glassesContext),
        )
    }

    private fun assertCleanRoundedCorners(bitmap: Bitmap, cornerRadiusPx: Float) {
        val diagonalEntryPx = cornerRadiusPx * (1f - 1f / sqrt(2f))
        val maxOutside = floor(diagonalEntryPx - 3f).toInt()
        for (d in 0..maxOutside) {
            val topLeft = bitmap.getPixel(d, d)
            val bottomRight = bitmap.getPixel(bitmap.width - 1 - d, bitmap.height - 1 - d)
            assertWithMessage("Top-left corner glow at diagonal d=$d (rgb=${topLeft and 0xFFFFFF})")
                .that(Color.red(topLeft) + Color.green(topLeft) + Color.blue(topLeft))
                .isEqualTo(0)
            assertWithMessage(
                    "Bottom-right corner glow at diagonal d=$d (rgb=${bottomRight and 0xFFFFFF})"
                )
                .that(Color.red(bottomRight) + Color.green(bottomRight) + Color.blue(bottomRight))
                .isEqualTo(0)
        }
        val borderSampleStart = (diagonalEntryPx + 1f).toInt()
        val borderSampleEnd = (diagonalEntryPx + 6f).toInt()
        val hasVisibleBorder =
            (borderSampleStart..borderSampleEnd).any { d ->
                val px = bitmap.getPixel(d, d)
                Color.red(px) + Color.green(px) + Color.blue(px) > 0
            }
        assertWithMessage("Expected visible surface border inside corner arc")
            .that(hasVisibleBorder)
            .isTrue()
    }

    // endregion
}
