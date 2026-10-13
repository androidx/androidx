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

package androidx.compose.ui.text

import android.graphics.Bitmap
import androidx.compose.testutils.assertContainsColor
import androidx.compose.testutils.assertDoesNotContainColor
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TextureAtlas
import androidx.compose.ui.graphics.TextureAtlasScope
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.buildTextureAtlas
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.text.font.toFontFamily
import androidx.compose.ui.text.matchers.assertThat
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.toSize
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import androidx.test.platform.app.InstrumentationRegistry
import kotlin.math.min
import kotlin.math.roundToInt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class TextureAtlasTextTest {

    private val fontFamilyMeasureFont = FontTestData.BASIC_MEASURE_FONT.toFontFamily()
    private val context = InstrumentationRegistry.getInstrumentation().context
    private val fontFamilyResolver = createFontFamilyResolver(context)

    @Test
    fun addText_rendersTextSizedToMeasuredBounds() {
        val textMeasurer = textMeasurer()
        val atlas =
            buildTextureAtlas(density = Density(1f), layoutDirection = LayoutDirection.Ltr) {
                addText(textMeasurer, "X", style = TextStyle(fontFamily = fontFamilyMeasureFont))
            }
        val expectedBitmap =
            drawExpectedTextBitmap(
                textMeasurer = textMeasurer,
                text = "X",
                style =
                    TextStyle(
                        color = Color.White,
                        fontFamily = fontFamilyMeasureFont,
                        fontSize = 48.sp,
                        textAlign = TextAlign.Center,
                    ),
            )

        assertEquals(IntSize(expectedBitmap.width, expectedBitmap.height), atlas.getSpriteSize(0))
        atlas.image.assertContainsColor(Color.White)
        assertThat(spriteBitmap(atlas, 0)).isEqualToBitmap(expectedBitmap)
    }

    @Test
    fun addText_multiCharacterString_sizesSpriteToTextWidth() {
        val textMeasurer = textMeasurer()
        val atlas =
            buildTextureAtlas(density = Density(1f), layoutDirection = LayoutDirection.Ltr) {
                addText(textMeasurer, "X", style = TextStyle(fontFamily = fontFamilyMeasureFont))
                addText(
                    textMeasurer,
                    "XXXX",
                    style = TextStyle(fontFamily = fontFamilyMeasureFont),
                )
            }

        val singleSize = atlas.getSpriteSize(0)
        val multiSize = atlas.getSpriteSize(1)
        assertTrue(multiSize.width > singleSize.width)
        assertEquals(singleSize.height, multiSize.height)
    }

    @Test
    fun addText_customStyle_overridesDefaults() {
        val textMeasurer = textMeasurer()
        val customStyle =
            TextStyle(
                color = Color.Red,
                fontFamily = fontFamilyMeasureFont,
                fontSize = 20.sp,
                textAlign = TextAlign.Start,
            )
        val atlas =
            buildTextureAtlas(density = Density(1f), layoutDirection = LayoutDirection.Ltr) {
                addText(textMeasurer, "X", style = customStyle)
            }
        val expectedBitmap =
            drawExpectedTextBitmap(
                textMeasurer = textMeasurer,
                text = "X",
                style = customStyle,
            )

        atlas.image.assertContainsColor(Color.Red)
        atlas.image.assertDoesNotContainColor(Color.White)
        assertThat(spriteBitmap(atlas, 0)).isEqualToBitmap(expectedBitmap)
    }

    @Test
    fun addText_withBrushAndUnspecifiedColor_preservesBrush() {
        val textMeasurer = textMeasurer()
        val brush = Brush.linearGradient(listOf(Color.Blue, Color.Blue))
        val atlas =
            buildTextureAtlas(density = Density(1f), layoutDirection = LayoutDirection.Ltr) {
                addText(
                    textMeasurer,
                    "X",
                    style = TextStyle(brush = brush, fontFamily = fontFamilyMeasureFont),
                )
            }
        val expectedBitmap =
            drawExpectedTextBitmap(
                textMeasurer = textMeasurer,
                text = "X",
                style =
                    TextStyle(
                        brush = brush,
                        fontFamily = fontFamilyMeasureFont,
                        fontSize = 48.sp,
                        textAlign = TextAlign.Center,
                    ),
            )

        atlas.image.assertContainsColor(Color.Blue)
        atlas.image.assertDoesNotContainColor(Color.White)
        assertThat(spriteBitmap(atlas, 0)).isEqualToBitmap(expectedBitmap)
    }

    @Test
    fun addText_overridesTextMeasurerDefaultDensityAndLayoutDirection() {
        val mismatchedMeasurer =
            textMeasurer(
                defaultDensity = Density(0.5f),
                defaultLayoutDirection = LayoutDirection.Ltr,
            )
        val matchingMeasurer =
            textMeasurer(
                defaultDensity = Density(2f),
                defaultLayoutDirection = LayoutDirection.Rtl,
            )
        val style =
            TextStyle(
                color = Color.Green,
                fontFamily = fontFamilyMeasureFont,
                fontSize = 20.sp,
                textAlign = TextAlign.Start,
            )

        val atlas =
            buildTextureAtlas(density = Density(2f), layoutDirection = LayoutDirection.Rtl) {
                addText(mismatchedMeasurer, "B", style = style)
                addText(mismatchedMeasurer, "B", style = style, size = DpSize(48.dp, 48.dp))
            }
        val expectedAtlas =
            buildTextureAtlas(density = Density(2f), layoutDirection = LayoutDirection.Rtl) {
                addText(matchingMeasurer, "B", style = style)
                addText(matchingMeasurer, "B", style = style, size = DpSize(48.dp, 48.dp))
            }

        assertThat(atlas.image.asAndroidBitmap())
            .isEqualToBitmap(expectedAtlas.image.asAndroidBitmap())
    }

    @Test
    fun addText_withCachedTextMeasurer_reusesCachedLayoutsAcrossRebuilds() {
        val density = Density(context)
        val measurer =
            TextMeasurer(
                defaultFontFamilyResolver = fontFamilyResolver,
                defaultDensity = density,
                defaultLayoutDirection = LayoutDirection.Ltr,
                defaultLocaleList = TEST_LOCALE_LIST,
                cacheSize = 2,
            )
        val sizedPx = with(density) { 48.dp.roundToPx() }
        val style = TextStyle(fontFamily = fontFamilyMeasureFont)
        val intrinsicStyle =
            style.copy(
                color = Color.White,
                fontSize = with(density) { 48.dp.toSp() },
                textAlign = TextAlign.Center,
            )
        val sizedStyle =
            style.copy(
                color = Color.White,
                fontSize = with(density) { (sizedPx * 0.8f).toSp() },
                textAlign = TextAlign.Center,
            )

        val beforeIntrinsic =
            measurer.measure("X", style = intrinsicStyle, overflow = TextOverflow.Visible)
        val beforeSized =
            measurer.measure(
                "X",
                style = sizedStyle,
                overflow = TextOverflow.Visible,
                constraints = Constraints.fixedWidth(sizedPx),
            )

        // If either addText misses the 2-entry cache (e.g., mismatched Density), it evicts one
        // of the primed entries above.
        buildTextureAtlas(density = density, layoutDirection = LayoutDirection.Ltr) {
            addText(measurer, "X", style = style)
            addText(measurer, "X", style = style, size = DpSize(48.dp, 48.dp))
        }

        val afterIntrinsic =
            measurer.measure("X", style = intrinsicStyle, overflow = TextOverflow.Visible)
        val afterSized =
            measurer.measure(
                "X",
                style = sizedStyle,
                overflow = TextOverflow.Visible,
                constraints = Constraints.fixedWidth(sizedPx),
            )
        assertSame(beforeIntrinsic.multiParagraph, afterIntrinsic.multiParagraph)
        assertSame(beforeSized.multiParagraph, afterSized.multiParagraph)
    }

    @Test
    fun addText_defaultFontSize_doesNotScaleWithFontScale() {
        val textMeasurer = textMeasurer()
        val normalAtlas =
            buildTextureAtlas(
                density = Density(density = 1f, fontScale = 1f),
                layoutDirection = LayoutDirection.Ltr,
            ) {
                addText(textMeasurer, "X", style = TextStyle(fontFamily = fontFamilyMeasureFont))
            }
        val largeFontScaleAtlas =
            buildTextureAtlas(
                density = Density(density = 1f, fontScale = 2f),
                layoutDirection = LayoutDirection.Ltr,
            ) {
                addText(textMeasurer, "X", style = TextStyle(fontFamily = fontFamilyMeasureFont))
            }

        assertEquals(normalAtlas.getSpriteSize(0), largeFontScaleAtlas.getSpriteSize(0))
    }

    @Test
    fun addText_intrinsic_scalesWithDensity() {
        val textMeasurer = textMeasurer()
        val style = TextStyle(fontFamily = fontFamilyMeasureFont, fontSize = 20.sp)
        val baseAtlas =
            buildTextureAtlas(
                density = Density(density = 1f, fontScale = 1f),
                layoutDirection = LayoutDirection.Ltr,
            ) {
                addText(textMeasurer, "X", style = style)
            }
        val highDensityAtlas =
            buildTextureAtlas(
                density = Density(density = 2f, fontScale = 1f),
                layoutDirection = LayoutDirection.Ltr,
            ) {
                addText(textMeasurer, "X", style = style)
            }

        val baseSize = baseAtlas.getSpriteSize(0)
        assertEquals(
            IntSize(baseSize.width * 2, baseSize.height * 2),
            highDensityAtlas.getSpriteSize(0),
        )
    }

    @Test
    fun addText_intrinsic_explicitSpScalesWithFontScale() {
        val textMeasurer = textMeasurer()
        val style = TextStyle(fontFamily = fontFamilyMeasureFont, fontSize = 20.sp)
        val largeFontScaleDensity = Density(density = 1f, fontScale = 2f)
        val atlas =
            buildTextureAtlas(
                density = largeFontScaleDensity,
                layoutDirection = LayoutDirection.Ltr,
            ) {
                addText(textMeasurer, "X", style = style)
            }

        val expectedFontScaledPx = with(largeFontScaleDensity) { 20.sp.roundToPx() }
        val expectedFontScaledSize =
            textMeasurer
                .measure(
                    text = "X",
                    style = style,
                    overflow = TextOverflow.Visible,
                    layoutDirection = LayoutDirection.Ltr,
                    density = largeFontScaleDensity,
                )
                .size
        val spriteSize = atlas.getSpriteSize(0)
        assertEquals(expectedFontScaledPx, spriteSize.width)
        assertEquals(expectedFontScaledSize, spriteSize)
    }

    @Test
    fun addText_exceedingMaxSpriteSize_scalesDownProportionally() {
        val textMeasurer = textMeasurer()
        val longText = "X".repeat(30)
        val style = TextStyle(fontFamily = fontFamilyMeasureFont, fontSize = 48.sp)
        val rawLayout =
            textMeasurer.measure(
                text = longText,
                style = style.copy(color = Color.White, textAlign = TextAlign.Center),
                overflow = TextOverflow.Visible,
                layoutDirection = LayoutDirection.Ltr,
                density = Density(1f),
            )
        assertTrue(rawLayout.size.width > 1024)

        val atlas =
            buildTextureAtlas(density = Density(1f), layoutDirection = LayoutDirection.Ltr) {
                addText(textMeasurer, longText, style = style)
            }

        val scale = 1024f / rawLayout.size.width
        val expectedSize = IntSize(1024, (rawLayout.size.height * scale).roundToInt())
        assertEquals(expectedSize, atlas.getSpriteSize(0))

        val expectedBitmap =
            Bitmap.createBitmap(
                    expectedSize.width,
                    expectedSize.height,
                    Bitmap.Config.ARGB_8888,
                )
                .apply {
                    CanvasDrawScope().draw(
                        density = Density(1f),
                        layoutDirection = LayoutDirection.Ltr,
                        canvas = Canvas(asImageBitmap()),
                        size = expectedSize.toSize(),
                    ) {
                        val drawScale =
                            min(
                                size.width / rawLayout.size.width,
                                size.height / rawLayout.size.height,
                            )
                        translate(
                            left = (size.width - rawLayout.size.width * drawScale) / 2f,
                            top = (size.height - rawLayout.size.height * drawScale) / 2f,
                        ) {
                            scale(scale = drawScale, pivot = Offset.Zero) {
                                drawText(textLayoutResult = rawLayout)
                            }
                        }
                    }
                }
        assertThat(spriteBitmap(atlas, 0)).isEqualToBitmap(expectedBitmap)
    }

    @Test
    fun addText_exceedingMaxSpriteHeight_scalesDownProportionally() {
        val textMeasurer = textMeasurer()
        val tallText = List(30) { "X" }.joinToString("\n")
        val style = TextStyle(fontFamily = fontFamilyMeasureFont, fontSize = 48.sp)
        val rawLayout =
            textMeasurer.measure(
                text = tallText,
                style = style.copy(color = Color.White, textAlign = TextAlign.Center),
                overflow = TextOverflow.Visible,
                layoutDirection = LayoutDirection.Ltr,
                density = Density(1f),
            )
        assertTrue(rawLayout.size.height > 1024)

        val atlas =
            buildTextureAtlas(density = Density(1f), layoutDirection = LayoutDirection.Ltr) {
                addText(textMeasurer, tallText, style = style)
            }

        val scale = 1024f / rawLayout.size.height
        val expectedSize = IntSize((rawLayout.size.width * scale).roundToInt(), 1024)
        assertEquals(expectedSize, atlas.getSpriteSize(0))
    }

    @Test
    fun addText_zeroFontSize_rendersBlankOneByOneSprite() {
        val textMeasurer = textMeasurer()
        val atlas =
            buildTextureAtlas(density = Density(1f), layoutDirection = LayoutDirection.Ltr) {
                addText(textMeasurer, "X", style = TextStyle(fontSize = 0.sp))
            }

        assertEquals(IntSize(1, 1), atlas.getSpriteSize(0))
        assertEquals(0, spriteBitmap(atlas, 0).getPixel(0, 0))
    }

    @Test
    fun addText_emptyString_rendersBlankOneByOneSprite() {
        val textMeasurer = textMeasurer()
        val atlas =
            buildTextureAtlas(density = Density(2f), layoutDirection = LayoutDirection.Ltr) {
                addText(textMeasurer, "")
            }

        assertEquals(IntSize(1, 1), atlas.getSpriteSize(0))
        assertEquals(0, spriteBitmap(atlas, 0).getPixel(0, 0))
    }

    @Test
    fun addText_explicitSize_rendersCenteredInsideSprite() {
        val textMeasurer = textMeasurer()
        val atlas =
            buildTextureAtlas(density = Density(1f), layoutDirection = LayoutDirection.Ltr) {
                addText(
                    textMeasurer,
                    "X",
                    style = TextStyle(fontFamily = fontFamilyMeasureFont),
                    size = DpSize(64.dp, 64.dp),
                )
            }
        val expectedBitmap =
            drawExpectedSpriteBitmap(
                textMeasurer = textMeasurer,
                text = "X",
                style =
                    TextStyle(
                        color = Color.White,
                        fontFamily = fontFamilyMeasureFont,
                        fontSize = (64 * 0.8f).sp,
                        textAlign = TextAlign.Center,
                    ),
                spriteSizePx = IntSize(64, 64),
            )

        assertEquals(IntSize(64, 64), atlas.getSpriteSize(0))
        atlas.image.assertContainsColor(Color.White)
        assertThat(spriteBitmap(atlas, 0)).isEqualToBitmap(expectedBitmap)
    }

    @Test
    fun addText_explicitRectangularSize_sizesDefaultFontToMinDimension() {
        val textMeasurer = textMeasurer()
        val atlas =
            buildTextureAtlas(density = Density(1f), layoutDirection = LayoutDirection.Ltr) {
                addText(
                    textMeasurer,
                    "X",
                    style = TextStyle(fontFamily = fontFamilyMeasureFont),
                    size = DpSize(32.dp, 96.dp),
                )
            }
        val expectedBitmap =
            drawExpectedSpriteBitmap(
                textMeasurer = textMeasurer,
                text = "X",
                style =
                    TextStyle(
                        color = Color.White,
                        fontFamily = fontFamilyMeasureFont,
                        fontSize = (32 * 0.8f).sp,
                        textAlign = TextAlign.Center,
                    ),
                spriteSizePx = IntSize(32, 96),
            )

        assertEquals(IntSize(32, 96), atlas.getSpriteSize(0))
        atlas.image.assertContainsColor(Color.White)
        assertThat(spriteBitmap(atlas, 0)).isEqualToBitmap(expectedBitmap)
    }

    @Test
    fun addText_explicitSize_emptyString_rendersBlankSprite() {
        val textMeasurer = textMeasurer()
        val atlas =
            buildTextureAtlas(density = Density(1f), layoutDirection = LayoutDirection.Ltr) {
                addText(textMeasurer, "", size = DpSize(32.dp, 32.dp))
            }

        assertEquals(IntSize(32, 32), atlas.getSpriteSize(0))
        atlas.image.assertDoesNotContainColor(Color.White)
    }

    @Test
    fun addText_explicitSize_scalesWithDensityAndDefaultFontIgnoresFontScale() {
        val textMeasurer = textMeasurer()
        val normalAtlas =
            buildTextureAtlas(
                density = Density(density = 2f, fontScale = 1f),
                layoutDirection = LayoutDirection.Ltr,
            ) {
                addText(
                    textMeasurer,
                    "X",
                    style = TextStyle(fontFamily = fontFamilyMeasureFont),
                    size = DpSize(48.dp, 48.dp),
                )
            }
        val largeFontScaleAtlas =
            buildTextureAtlas(
                density = Density(density = 2f, fontScale = 2f),
                layoutDirection = LayoutDirection.Ltr,
            ) {
                addText(
                    textMeasurer,
                    "X",
                    style = TextStyle(fontFamily = fontFamilyMeasureFont),
                    size = DpSize(48.dp, 48.dp),
                )
            }

        assertEquals(IntSize(96, 96), normalAtlas.getSpriteSize(0))
        assertThat(spriteBitmap(largeFontScaleAtlas, 0))
            .isEqualToBitmap(spriteBitmap(normalAtlas, 0))
    }

    @Test
    fun addText_explicitSizeExceedingMaxPixels_scalesSpriteAndFont() {
        val textMeasurer = textMeasurer()
        val scaledDensity = Density(3f * (1024f / 1200f))
        val atlas =
            buildTextureAtlas(density = Density(3f), layoutDirection = LayoutDirection.Ltr) {
                addText(
                    textMeasurer,
                    "X",
                    style = TextStyle(fontFamily = fontFamilyMeasureFont, fontSize = 100.sp),
                    size = DpSize(400.dp, 400.dp),
                )
            }
        val expectedBitmap =
            drawExpectedSpriteBitmap(
                textMeasurer = textMeasurer,
                text = "X",
                style =
                    TextStyle(
                        color = Color.White,
                        fontFamily = fontFamilyMeasureFont,
                        fontSize = 100.sp,
                        textAlign = TextAlign.Center,
                    ),
                spriteSizePx = IntSize(1024, 1024),
                density = scaledDensity,
            )

        assertEquals(IntSize(1024, 1024), atlas.getSpriteSize(0))
        assertThat(spriteBitmap(atlas, 0)).isEqualToBitmap(expectedBitmap)
    }

    @Test
    fun addText_explicitSize_overflowingText_clipsWithinSpriteBounds() {
        val textMeasurer = textMeasurer()
        val atlas =
            buildTextureAtlas(density = Density(1f), layoutDirection = LayoutDirection.Ltr) {
                addText(
                    textMeasurer,
                    "XXXXXXXX",
                    style = TextStyle(fontFamily = fontFamilyMeasureFont, fontSize = 48.sp),
                    size = DpSize(32.dp, 32.dp),
                )
                addSprite(size = DpSize(32.dp, 32.dp)) {}
            }

        // Second empty sprite must stay transparent (no bleed from overflowing sprite 0).
        assertThat(spriteBitmap(atlas, 1))
            .isEqualToBitmap(Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888))
    }

    @Test
    fun addText_invalidExplicitSize_throws() {
        val textMeasurer = textMeasurer()
        val invalidSizes =
            listOf(
                DpSize.Zero,
                DpSize(0.dp, 32.dp),
                DpSize(32.dp, 0.dp),
                DpSize((-16).dp, 32.dp),
                DpSize(32.dp, (-16).dp),
                DpSize(Dp.Unspecified, 32.dp),
                DpSize(32.dp, Dp.Unspecified),
                DpSize(Dp.Infinity, 32.dp),
                DpSize(32.dp, Dp.Infinity),
            )
        for (invalidSize in invalidSizes) {
            assertThrows(IllegalArgumentException::class.java) {
                buildTextureAtlas(density = Density(1f), layoutDirection = LayoutDirection.Ltr) {
                    addText(textMeasurer, "X", size = invalidSize)
                }
            }
        }
    }

    @Test
    fun addText_usedInsideOnDraw_throws() {
        val textMeasurer = textMeasurer()
        buildTextureAtlas(density = Density(1f), layoutDirection = LayoutDirection.Ltr) {
            val scope = this
            addSprite(size = DpSize(16.dp, 16.dp)) {
                assertThrows(IllegalStateException::class.java) { scope.addText(textMeasurer, "X") }
                assertThrows(IllegalStateException::class.java) { scope.addText(textMeasurer, "") }
                assertThrows(IllegalStateException::class.java) {
                    scope.addText(textMeasurer, "X", size = DpSize(16.dp, 16.dp))
                }
            }
        }
    }

    @Test
    fun addText_usedAfterBuild_throws() {
        val textMeasurer = textMeasurer()
        lateinit var capturedScope: TextureAtlasScope
        buildTextureAtlas(density = Density(1f), layoutDirection = LayoutDirection.Ltr) {
            capturedScope = this
            addSprite(size = DpSize(16.dp, 16.dp)) {}
        }

        assertThrows(IllegalStateException::class.java) { capturedScope.addText(textMeasurer, "X") }
        assertThrows(IllegalStateException::class.java) { capturedScope.addText(textMeasurer, "") }
        assertThrows(IllegalStateException::class.java) {
            capturedScope.addText(textMeasurer, "", size = DpSize.Zero)
        }
    }

    private fun drawExpectedSpriteBitmap(
        textMeasurer: TextMeasurer,
        text: String,
        style: TextStyle,
        spriteSizePx: IntSize,
        density: Density = Density(1f),
    ): Bitmap =
        Bitmap.createBitmap(spriteSizePx.width, spriteSizePx.height, Bitmap.Config.ARGB_8888)
            .apply {
                val textLayoutResult =
                    textMeasurer.measure(
                        text = text,
                        style = style,
                        overflow = TextOverflow.Visible,
                        constraints = Constraints.fixedWidth(spriteSizePx.width),
                        layoutDirection = LayoutDirection.Ltr,
                        density = density,
                    )
                CanvasDrawScope().draw(
                    density = density,
                    layoutDirection = LayoutDirection.Ltr,
                    canvas = Canvas(asImageBitmap()),
                    size = spriteSizePx.toSize(),
                ) {
                    drawText(
                        textLayoutResult = textLayoutResult,
                        topLeft = Offset(0f, (size.height - textLayoutResult.size.height) / 2f),
                    )
                }
            }

    private fun spriteBitmap(atlas: TextureAtlas, spriteIndex: Int): Bitmap {
        val spriteOffset = atlas.getSpriteOffset(spriteIndex)
        val spriteSize = atlas.getSpriteSize(spriteIndex)
        return Bitmap.createBitmap(
            atlas.image.asAndroidBitmap(),
            spriteOffset.x,
            spriteOffset.y,
            spriteSize.width,
            spriteSize.height,
        )
    }

    private fun drawExpectedTextBitmap(
        textMeasurer: TextMeasurer,
        text: String,
        style: TextStyle,
    ): Bitmap {
        val textLayoutResult =
            textMeasurer.measure(
                text = text,
                style = style,
                overflow = TextOverflow.Visible,
                layoutDirection = LayoutDirection.Ltr,
                density = Density(1f),
            )
        return Bitmap.createBitmap(
                textLayoutResult.size.width,
                textLayoutResult.size.height,
                Bitmap.Config.ARGB_8888,
            )
            .apply {
                CanvasDrawScope().draw(
                    density = Density(1f),
                    layoutDirection = LayoutDirection.Ltr,
                    canvas = Canvas(asImageBitmap()),
                    size = textLayoutResult.size.toSize(),
                ) {
                    drawText(textLayoutResult = textLayoutResult)
                }
            }
    }

    private fun textMeasurer(
        defaultDensity: Density = Density(1f),
        defaultLayoutDirection: LayoutDirection = LayoutDirection.Ltr,
    ): TextMeasurer =
        TextMeasurer(
            defaultFontFamilyResolver = fontFamilyResolver,
            defaultDensity = defaultDensity,
            defaultLayoutDirection = defaultLayoutDirection,
            defaultLocaleList = TEST_LOCALE_LIST,
            cacheSize = 0,
        )
}
