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

package androidx.compose.ui.graphics

import android.graphics.Bitmap
import android.os.Build
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.filters.SmallTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class TextureAtlasTest {

    // Direct Constructor & Bounds Validation Tests

    @Test
    fun spriteBounds_gettersReturnExpectedCoordinates() {
        val image = ImageBitmap(132, 68)
        val bounds = listOf(IntRect(1, 2, 65, 50), IntRect(67, 4, 131, 66))
        val atlas = TextureAtlas(image, bounds)

        assertEquals(2, atlas.spriteCount)
        assertEquals(image, atlas.image)

        assertEquals(1, atlas.getSpriteLeft(0))
        assertEquals(2, atlas.getSpriteTop(0))
        assertEquals(65, atlas.getSpriteRight(0))
        assertEquals(50, atlas.getSpriteBottom(0))
        assertEquals(IntOffset(1, 2), atlas.getSpriteOffset(0))
        assertEquals(IntSize(64, 48), atlas.getSpriteSize(0))

        assertEquals(67, atlas.getSpriteLeft(1))
        assertEquals(4, atlas.getSpriteTop(1))
        assertEquals(131, atlas.getSpriteRight(1))
        assertEquals(66, atlas.getSpriteBottom(1))
        assertEquals(IntOffset(67, 4), atlas.getSpriteOffset(1))
        assertEquals(IntSize(64, 62), atlas.getSpriteSize(1))
    }

    @Test
    fun spriteBounds_coveringEntireImage_isValid() {
        val atlas = TextureAtlas(ImageBitmap(64, 64), listOf(IntRect(0, 0, 64, 64)))

        assertEquals(64, atlas.getSpriteRight(0))
        assertEquals(64, atlas.getSpriteBottom(0))
    }

    @Test
    fun spriteBounds_mutatedAfterConstruction_doesNotAffectAtlas() {
        val image = ImageBitmap(66, 66)
        val inputBounds = mutableListOf(IntRect(1, 1, 65, 65))
        val atlas = TextureAtlas(image, inputBounds)

        inputBounds[0] = IntRect(10, 10, 20, 20)
        inputBounds.add(IntRect(2, 2, 30, 30))

        assertEquals(1, atlas.spriteCount)
        assertEquals(1, atlas.getSpriteLeft(0))
    }

    @Test
    fun invalidSpriteBounds_whenEmpty_throws() {
        val image = ImageBitmap(64, 64)

        assertThrows(IllegalArgumentException::class.java) { TextureAtlas(image, emptyList()) }
    }

    @Test
    fun invalidSpriteBounds_outsideImage_throws() {
        val image = ImageBitmap(64, 64)

        assertThrows(IllegalArgumentException::class.java) {
            TextureAtlas(image, listOf(IntRect(0, 0, 65, 64)))
        }
        assertThrows(IllegalArgumentException::class.java) {
            TextureAtlas(image, listOf(IntRect(0, 0, 64, 65)))
        }
        assertThrows(IllegalArgumentException::class.java) {
            TextureAtlas(image, listOf(IntRect(-1, 0, 32, 32)))
        }
        assertThrows(IllegalArgumentException::class.java) {
            TextureAtlas(image, listOf(IntRect(0, -1, 32, 32)))
        }
    }

    @Test
    fun invalidSpriteBounds_zeroSize_throws() {
        val image = ImageBitmap(64, 64)

        assertThrows(IllegalArgumentException::class.java) {
            TextureAtlas(image, listOf(IntRect(10, 0, 10, 32)))
        }
        assertThrows(IllegalArgumentException::class.java) {
            TextureAtlas(image, listOf(IntRect(0, 10, 32, 10)))
        }
    }

    @Test
    fun invalidSpriteBounds_negativeSize_throws() {
        val image = ImageBitmap(64, 64)

        assertThrows(IllegalArgumentException::class.java) {
            TextureAtlas(image, listOf(IntRect(40, 0, 10, 32)))
        }
        assertThrows(IllegalArgumentException::class.java) {
            TextureAtlas(image, listOf(IntRect(0, 40, 32, 10)))
        }
    }

    @Test
    fun invalidSpriteIndex_outOfBounds_throws() {
        val image = ImageBitmap(66, 66)
        val atlas = TextureAtlas(image, listOf(IntRect(1, 1, 65, 65)))

        assertThrows(IllegalArgumentException::class.java) { atlas.getSpriteLeft(-1) }
        assertThrows(IllegalArgumentException::class.java) { atlas.getSpriteTop(-1) }
        assertThrows(IllegalArgumentException::class.java) { atlas.getSpriteRight(-1) }
        assertThrows(IllegalArgumentException::class.java) { atlas.getSpriteBottom(-1) }
        assertThrows(IllegalArgumentException::class.java) { atlas.getSpriteOffset(-1) }
        assertThrows(IllegalArgumentException::class.java) { atlas.getSpriteSize(-1) }

        val outOfBoundsIndex = atlas.spriteCount
        assertThrows(IllegalArgumentException::class.java) {
            atlas.getSpriteLeft(outOfBoundsIndex)
        }
        assertThrows(IllegalArgumentException::class.java) { atlas.getSpriteTop(outOfBoundsIndex) }
        assertThrows(IllegalArgumentException::class.java) {
            atlas.getSpriteRight(outOfBoundsIndex)
        }
        assertThrows(IllegalArgumentException::class.java) {
            atlas.getSpriteBottom(outOfBoundsIndex)
        }
        assertThrows(IllegalArgumentException::class.java) {
            atlas.getSpriteOffset(outOfBoundsIndex)
        }
        assertThrows(IllegalArgumentException::class.java) {
            atlas.getSpriteSize(outOfBoundsIndex)
        }
    }

    // buildTextureAtlas & TextureAtlasScope Tests

    @Test
    fun singleSprite_defaultSizeDimensionsAndBounds() {
        val builtAtlas = buildTextureAtlas { addSprite { drawRect(Color.Red) } }

        assertEquals(1, builtAtlas.spriteCount)
        // Default 64.dp sprite -> 64px + 1px transparent gutter on each side = 66x66px
        assertEquals(66, builtAtlas.image.width)
        assertEquals(66, builtAtlas.image.height)

        assertEquals(1, builtAtlas.getSpriteLeft(0))
        assertEquals(1, builtAtlas.getSpriteTop(0))
        assertEquals(65, builtAtlas.getSpriteRight(0))
        assertEquals(65, builtAtlas.getSpriteBottom(0))
    }

    @Test
    fun multipleSprites_shelfPackingAndBounds() {
        val colors = listOf(Color.Red, Color.Green, Color.Blue)
        val builtAtlas = buildTextureAtlas {
            for (color in colors) {
                addSprite(size = DpSize(64.dp, 64.dp)) { drawRect(color) }
            }
        }

        assertEquals(3, builtAtlas.spriteCount)
        assertValidPacking(builtAtlas)

        val pixelMap = builtAtlas.image.toPixelMap()
        colors.forEachIndexed { index, expectedColor ->
            assertEquals(IntSize(64, 64), builtAtlas.getSpriteSize(index))
            val offset = builtAtlas.getSpriteOffset(index)
            assertEquals(expectedColor, pixelMap[offset.x + 32, offset.y + 32])
        }
    }

    @Test
    fun mixedSpriteSizes_packsShelvesPreservingSpriteIndicesAndColors() {
        val specs =
            listOf(
                DpSize(16.dp, 16.dp) to Color.Red,
                DpSize(128.dp, 32.dp) to Color.Green,
                DpSize(32.dp, 96.dp) to Color.Blue,
                DpSize(48.dp, 48.dp) to Color.Yellow,
            )
        val atlas = buildTextureAtlas {
            for ((size, color) in specs) {
                addSprite(size = size) { drawRect(color) }
            }
        }

        assertEquals(specs.size, atlas.spriteCount)
        assertValidPacking(atlas)

        val pixelMap = atlas.image.toPixelMap()
        specs.forEachIndexed { index, (dpSize, expectedColor) ->
            val expectedSize = IntSize(dpSize.width.value.toInt(), dpSize.height.value.toInt())
            assertEquals(expectedSize, atlas.getSpriteSize(index))
            val offset = atlas.getSpriteOffset(index)
            assertEquals(
                expectedColor,
                pixelMap[offset.x + expectedSize.width / 2, offset.y + expectedSize.height / 2],
            )
        }
    }

    @Test
    fun addSprite_runsOnDrawAfterBuilderBlockReturns() {
        var blockReturned = false
        var drewAfterBlockReturned = false
        buildTextureAtlas {
            addSprite(size = DpSize(16.dp, 16.dp)) { drewAfterBlockReturned = blockReturned }
            blockReturned = true
        }

        assertTrue(drewAfterBlockReturned)
    }

    @Test
    fun addSprite_runsOnDrawInInsertionOrder() {
        val drawOrder = mutableListOf<Int>()
        buildTextureAtlas {
            // Shortest first, tallest last: packing reorders heights, but drawing stays in order.
            addSprite(size = DpSize(16.dp, 16.dp)) { drawOrder.add(0) }
            addSprite(size = DpSize(32.dp, 32.dp)) { drawOrder.add(1) }
            addSprite(size = DpSize(64.dp, 64.dp)) { drawOrder.add(2) }
        }

        assertEquals(listOf(0, 1, 2), drawOrder)
    }

    @Test
    fun rectangularSprite_singleSprite_dimensionsAndBounds() {
        val atlas = buildTextureAtlas {
            addSprite(size = DpSize(64.dp, 32.dp)) { drawRect(Color.Red) }
        }

        assertEquals(66, atlas.image.width)
        assertEquals(34, atlas.image.height)
        assertEquals(IntOffset(1, 1), atlas.getSpriteOffset(0))
        assertEquals(IntSize(64, 32), atlas.getSpriteSize(0))
    }

    @Test
    fun rectangularSprites_veryWideSprites_stacksVertically() {
        val atlas = buildTextureAtlas {
            repeat(16) { addSprite(size = DpSize(512.dp, 16.dp)) { drawRect(Color.Red) } }
        }

        // 1 column x 16 rows: 1 * 514px = 514px wide, 16 * 18px = 288px tall
        assertEquals(514, atlas.image.width)
        assertEquals(288, atlas.image.height)
        assertEquals(IntOffset(1, 1 + 15 * 18), atlas.getSpriteOffset(15))
        assertEquals(IntSize(512, 16), atlas.getSpriteSize(15))
    }

    @Test
    fun rectangularSprites_veryTallSprites_packsHorizontally() {
        val atlas = buildTextureAtlas {
            repeat(16) { addSprite(size = DpSize(16.dp, 512.dp)) { drawRect(Color.Red) } }
        }

        // 16 columns x 1 row: 16 * 18px = 288px wide, 1 * 514px = 514px tall
        assertEquals(288, atlas.image.width)
        assertEquals(514, atlas.image.height)
        assertEquals(IntOffset(1 + 15 * 18, 1), atlas.getSpriteOffset(15))
        assertEquals(IntSize(16, 512), atlas.getSpriteSize(15))
    }

    @Test
    fun rectangularSprites_wideSprites_fitsWithinMaxAtlasDimension() {
        val atlas = buildTextureAtlas {
            repeat(180) { addSprite(size = DpSize(1024.dp, 64.dp)) { drawRect(Color.Red) } }
        }

        // 3 columns (3 * 1026 = 3078px) x 60 rows (60 * 66 = 3960px)
        assertEquals(3078, atlas.image.width)
        assertEquals(3960, atlas.image.height)
        assertValidPacking(atlas)
    }

    @Test
    fun rectangularSprites_tallSprites_retriesAtFullWidthWithinMaxAtlasDimension() {
        val atlas = buildTextureAtlas {
            repeat(40) { addSprite(size = DpSize(256.dp, 1024.dp)) { drawRect(Color.Red) } }
        }

        // Initial sqrt(area) width (~3254px) only fits 12 columns (4 rows = 4104px > 4096px),
        // so packing retries at 4096px width (15 columns x 3 rows = 3870x3078px).
        assertEquals(3870, atlas.image.width)
        assertEquals(3078, atlas.image.height)
        assertValidPacking(atlas)
    }

    @Test
    fun shelfPacking_exactMaxHeight_fitsAt4096Px() {
        // 4 sprites of 1024x1022px (slot 1026x1024px, ~16 MiB): pass 1 uses
        // initialMaxWidth = ceil(sqrt(4 * 1026 * 1024)) = 2050 (< 2 * 1026) -> 4 rows = 4096px.
        val atlas = buildTextureAtlas {
            repeat(4) { addSprite(size = DpSize(1024.dp, 1022.dp)) {} }
        }

        assertEquals(1026, atlas.image.width)
        assertEquals(4096, atlas.image.height)
        assertValidPacking(atlas)
    }

    @Test
    fun mixedSpriteSizes_backfillsEarlierShelfAndKeepsTrailingSpaceTransparent() {
        // Total area = 102*202 + 302*102 + 52*52 = 54112 -> sqrt = 233 -> maxWidth = 302.
        // Shelf 0 (y=0, h=202): 100x200 (x=0..102), then 50x50 backfills at (x=102..154).
        // Shelf 1 (y=202, h=102): 300x100 (x=0..302).
        val atlas = buildTextureAtlas {
            addSprite(size = DpSize(100.dp, 200.dp)) { drawRect(Color.Red) }
            addSprite(size = DpSize(300.dp, 100.dp)) { drawRect(Color.Green) }
            addSprite(size = DpSize(50.dp, 50.dp)) { drawRect(Color.Blue) }
        }

        assertValidPacking(atlas)
        assertEquals(IntOffset(1, 1), atlas.getSpriteOffset(0))
        assertEquals(IntOffset(1, 203), atlas.getSpriteOffset(1))
        assertEquals(IntOffset(103, 1), atlas.getSpriteOffset(2))

        // Region below the 50x50 sprite inside shelf 0 must remain transparent.
        val pixelMap = atlas.image.toPixelMap()
        assertEquals(Color.Blue, pixelMap[120, 25])
        assertEquals(Color.Transparent, pixelMap[120, 100])
    }

    @Test
    fun equalHeightSprites_packsWidestFirstThenByIndex() {
        // Equal height (32px, slot 34px): width-desc puts sprite 1 (64) before 0 and 2 (32),
        // and index-asc puts sprite 0 before sprite 2.
        val atlas = buildTextureAtlas {
            addSprite(size = DpSize(32.dp, 32.dp)) { drawRect(Color.Red) }
            addSprite(size = DpSize(64.dp, 32.dp)) { drawRect(Color.Green) }
            addSprite(size = DpSize(32.dp, 32.dp)) { drawRect(Color.Blue) }
        }

        assertValidPacking(atlas)
        assertEquals(IntOffset(1, 1), atlas.getSpriteOffset(1))
        assertEquals(IntOffset(1, 35), atlas.getSpriteOffset(0))
        assertEquals(IntOffset(35, 35), atlas.getSpriteOffset(2))
    }

    @Test
    fun spriteSpacing_preservesTransparentGutter() {
        val atlas = buildTextureAtlas {
            addSprite(size = DpSize(32.dp, 32.dp)) {
                drawRect(
                    color = Color.Red,
                    topLeft = Offset(-10f, -10f),
                    size = Size(100f, 100f),
                )
            }
        }
        val pixelMap = atlas.image.toPixelMap()

        // Entire 1px gutter rows (y = 0, y = 33) and columns (x = 0, x = 33) are Transparent
        for (i in 0..33) {
            assertEquals(Color.Transparent, pixelMap[i, 0])
            assertEquals(Color.Transparent, pixelMap[i, 33])
            assertEquals(Color.Transparent, pixelMap[0, i])
            assertEquals(Color.Transparent, pixelMap[33, i])
        }
    }

    @Test
    fun buildTextureAtlas_rendersSprite() {
        val atlas = buildTextureAtlas {
            addSprite(size = DpSize(32.dp, 32.dp)) { drawRect(Color.Red) }
        }
        val pixelMap = atlas.image.toPixelMap()

        assertEquals(1, atlas.spriteCount)
        assertEquals(Color.Red, pixelMap[1, 1])
        assertEquals(Color.Red, pixelMap[32, 1])
        assertEquals(Color.Red, pixelMap[1, 32])
        assertEquals(Color.Red, pixelMap[32, 32])
        assertEquals(Color.Red, pixelMap[16, 16])
    }

    @Test
    fun addSprite_drawsInsideBoundsAndClipsOverflow() {
        var drawnSize = Size.Zero
        val atlas = buildTextureAtlas {
            addSprite(size = DpSize(32.dp, 32.dp)) {
                drawnSize = size
                // Draw oversized rect extending beyond the 32x32 sprite bounds
                drawRect(
                    color = Color.Red,
                    topLeft = Offset(-10f, -10f),
                    size = Size(100f, 100f),
                )
            }
            addSprite(size = DpSize(32.dp, 32.dp)) {
                // Empty second sprite to verify Sprite 0's overflow is clipped
            }
        }
        val pixelMap = atlas.image.toPixelMap()

        assertEquals(Size(32f, 32f), drawnSize)

        val sprite0Offset = atlas.getSpriteOffset(0)
        assertEquals(Color.Red, pixelMap[sprite0Offset.x, sprite0Offset.y])
        assertEquals(Color.Red, pixelMap[sprite0Offset.x + 16, sprite0Offset.y + 16])
        assertEquals(Color.Red, pixelMap[sprite0Offset.x + 31, sprite0Offset.y + 31])

        // Overflow is clipped and does not bleed into Sprite 1
        val sprite1Offset = atlas.getSpriteOffset(1)
        assertEquals(Color.Transparent, pixelMap[sprite1Offset.x, sprite1Offset.y])
        assertEquals(Color.Transparent, pixelMap[sprite1Offset.x + 16, sprite1Offset.y + 16])
    }

    @Test
    fun addImage_defaultSize_usesIntrinsicDimensions() {
        val sourceBitmap = createSolidBitmap(width = 32, height = 16, color = Color.Blue)

        val atlas = buildTextureAtlas { addImage(sourceBitmap) }
        val pixelMap = atlas.image.toPixelMap()

        assertEquals(IntSize(32, 16), atlas.getSpriteSize(0))
        assertEquals(34, atlas.image.width)
        assertEquals(18, atlas.image.height)
        assertEquals(Color.Blue, pixelMap[1, 1])
        assertEquals(Color.Blue, pixelMap[16, 8])
        assertEquals(Color.Blue, pixelMap[32, 16])
    }

    @Test
    fun addImage_defaultSize_ignoresDensityAndUsesIntrinsicPixels() {
        val sourceBitmap = createSolidBitmap(width = 32, height = 16, color = Color.Blue)

        val atlas =
            buildTextureAtlas(density = Density(2f), layoutDirection = LayoutDirection.Ltr) {
                addImage(sourceBitmap)
            }

        assertEquals(IntSize(32, 16), atlas.getSpriteSize(0))
        assertEquals(34, atlas.image.width)
        assertEquals(18, atlas.image.height)
    }

    @Test
    fun addImage_explicitSize_scalesBitmapToTargetSize() {
        val sourceBitmap =
            createHorizontalSplitBitmap(
                width = 16,
                height = 16,
                left = Color.Red,
                right = Color.Blue,
            )

        val atlas = buildTextureAtlas { addImage(sourceBitmap, size = DpSize(64.dp, 32.dp)) }
        val pixelMap = atlas.image.toPixelMap()

        assertEquals(IntSize(64, 32), atlas.getSpriteSize(0))
        assertEquals(Color.Red, pixelMap[1, 1])
        assertEquals(Color.Red, pixelMap[16, 16])
        assertEquals(Color.Blue, pixelMap[48, 16])
        assertEquals(Color.Blue, pixelMap[64, 32])
    }

    @Test
    fun addImage_explicitSize_scalesWithDensityAndCapsAtMaxPixels() {
        val sourceBitmap = createSolidBitmap(width = 16, height = 16, color = Color.Blue)

        val atlas =
            buildTextureAtlas(density = Density(2f), layoutDirection = LayoutDirection.Ltr) {
                addImage(sourceBitmap, size = DpSize(64.dp, 32.dp))
                addImage(sourceBitmap, size = DpSize(600.dp, 300.dp))
            }

        assertEquals(IntSize(128, 64), atlas.getSpriteSize(0))
        assertEquals(IntSize(1024, 512), atlas.getSpriteSize(1))
    }

    @Test
    fun addImage_exceedingMaxPixels_scalesDownProportionally() {
        val largeBitmap =
            createHorizontalSplitBitmap(
                width = 2048,
                height = 512,
                left = Color.Red,
                right = Color.Blue,
            )

        val atlas = buildTextureAtlas { addImage(largeBitmap) }

        assertEquals(IntSize(1024, 256), atlas.getSpriteSize(0))
        val pixelMap = atlas.image.toPixelMap()
        assertEquals(Color.Red, pixelMap[1, 1])
        assertEquals(Color.Red, pixelMap[256, 128])
        assertEquals(Color.Blue, pixelMap[768, 128])
        assertEquals(Color.Blue, pixelMap[1024, 256])
    }

    @Test
    fun addImage_tallAndExtremeAspectRatio_scalesDownAndClampsMinPixel() {
        val tallBitmap = createSolidBitmap(width = 512, height = 2048, color = Color.Blue)
        val thinBitmap = createSolidBitmap(width = 2048, height = 1, color = Color.Red)

        val atlas = buildTextureAtlas {
            addImage(tallBitmap)
            addImage(thinBitmap)
        }

        assertEquals(IntSize(256, 1024), atlas.getSpriteSize(0))
        assertEquals(IntSize(1024, 1), atlas.getSpriteSize(1))
    }

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    fun addImage_gpuConfig_copiesAndScalesBitmapToTargetSize() {
        val gpuBitmap =
            createSolidBitmap(width = 16, height = 16, color = Color.Green)
                .asAndroidBitmap()
                .copy(Bitmap.Config.HARDWARE, false)
                .asImageBitmap()

        assertEquals(ImageBitmapConfig.Gpu, gpuBitmap.config)

        val atlas = buildTextureAtlas { addImage(gpuBitmap, size = DpSize(32.dp, 32.dp)) }
        val pixelMap = atlas.image.toPixelMap()

        assertEquals(Color.Green, pixelMap[1, 1])
        assertEquals(Color.Green, pixelMap[16, 16])
        assertEquals(Color.Green, pixelMap[32, 32])
    }

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    fun addImage_gpuConfig_defaultSize_usesIntrinsicDimensions() {
        val gpuBitmap =
            createSolidBitmap(width = 24, height = 12, color = Color.Green)
                .asAndroidBitmap()
                .copy(Bitmap.Config.HARDWARE, false)
                .asImageBitmap()

        val atlas = buildTextureAtlas { addImage(gpuBitmap) }
        val pixelMap = atlas.image.toPixelMap()

        assertEquals(IntSize(24, 12), atlas.getSpriteSize(0))
        assertEquals(Color.Green, pixelMap[1, 1])
        assertEquals(Color.Green, pixelMap[24, 12])
    }

    @Test
    fun scope_exposesDensityAndLayoutDirection() {
        val expectedDensity = Density(density = 2f, fontScale = 1.5f)
        var observedDensity: Density? = null
        var observedLayoutDirection: LayoutDirection? = null

        buildTextureAtlas(density = expectedDensity, layoutDirection = LayoutDirection.Rtl) {
            observedDensity = density
            observedLayoutDirection = layoutDirection
            addSprite { drawRect(Color.Red) }
        }

        assertSame(expectedDensity, observedDensity)
        assertEquals(LayoutDirection.Rtl, observedLayoutDirection)
    }

    @Test
    fun spriteSize_resolvesSmallDpAndClampsPixelBounds() {
        val atlas = buildTextureAtlas {
            addSprite(size = DpSize(0.2.dp, 0.2.dp)) { drawRect(Color.Red) }
            addSprite(size = DpSize(16.dp, 24.dp)) { drawRect(Color.Green) }
            addSprite(size = DpSize(2048.dp, 0.2.dp)) { drawRect(Color.Blue) }
        }

        assertEquals(IntSize(1, 1), atlas.getSpriteSize(0))
        assertEquals(IntSize(16, 24), atlas.getSpriteSize(1))
        assertEquals(IntSize(1024, 1), atlas.getSpriteSize(2))
    }

    @Test
    fun spriteSize_exceedingMaxPixels_scalesDownProportionally() {
        val atlas =
            buildTextureAtlas(
                density = Density(3f),
                layoutDirection = LayoutDirection.Ltr,
            ) {
                addSprite(size = DpSize(400.dp, 100.dp)) { drawRect(Color.Red) }
            }
        assertEquals(IntSize(1024, 256), atlas.getSpriteSize(0))
    }

    @Test
    fun spriteSize_tallExceedingMaxPixels_scalesDownProportionally() {
        val atlas =
            buildTextureAtlas(density = Density(3f), layoutDirection = LayoutDirection.Ltr) {
                addSprite(size = DpSize(100.dp, 400.dp)) { drawRect(Color.Red) }
            }

        assertEquals(IntSize(256, 1024), atlas.getSpriteSize(0))
    }

    @Test
    fun spriteSize_extremeFiniteSize_clampsWithoutOverflow() {
        var observedDensity = 0f
        val atlas =
            buildTextureAtlas(density = Density(2f), layoutDirection = LayoutDirection.Ltr) {
                addSprite(size = DpSize(Float.MAX_VALUE.dp, 10.dp)) { observedDensity = density }
            }

        assertEquals(IntSize(1024, 1), atlas.getSpriteSize(0))
        assertTrue(observedDensity > 0f && observedDensity.isFinite())
    }

    @Test
    fun spriteSize_exceedingMaxPixels_scalesOnlyOversizedSpriteDrawScopeDensity() {
        var oversizedWidthPx = 0f
        var oversizedHeightPx = 0f
        var oversizedFontScale = 0f
        var normalWidthPx = 0f
        var normalDensity = 0f
        buildTextureAtlas(
            density = Density(density = 3f, fontScale = 1.5f),
            layoutDirection = LayoutDirection.Ltr,
        ) {
            addSprite(size = DpSize(400.dp, 100.dp)) {
                oversizedWidthPx = 400.dp.toPx()
                oversizedHeightPx = 100.dp.toPx()
                oversizedFontScale = fontScale
            }
            addSprite(size = DpSize(32.dp, 32.dp)) {
                normalWidthPx = 32.dp.toPx()
                normalDensity = density
            }
        }

        assertEquals(1024f, oversizedWidthPx, 0.01f)
        assertEquals(256f, oversizedHeightPx, 0.01f)
        assertEquals(1.5f, oversizedFontScale, 0f)
        assertEquals(96f, normalWidthPx, 0.01f)
        assertEquals(3f, normalDensity, 0f)
    }

    @Test
    fun buildTextureAtlas_scalesByDensity() {
        var observedDensity = 0f
        var observedFontScale = 0f
        val atlas =
            buildTextureAtlas(
                density = Density(density = 2f, fontScale = 1.5f),
                layoutDirection = LayoutDirection.Ltr,
            ) {
                addSprite(size = DpSize(64.dp, 32.dp)) {
                    observedDensity = density
                    observedFontScale = fontScale
                }
            }

        // At 2f density, 64x32.dp = 128x64px + 2px spacing = 130x66px
        assertEquals(130, atlas.image.width)
        assertEquals(66, atlas.image.height)
        assertEquals(129, atlas.getSpriteRight(0))
        assertEquals(65, atlas.getSpriteBottom(0))
        assertEquals(2f, observedDensity, 0f)
        assertEquals(1.5f, observedFontScale, 0f)
    }

    @Test
    fun buildTextureAtlas_propagatesLayoutDirection() {
        var observedLayoutDirection: LayoutDirection? = null

        buildTextureAtlas(density = Density(1f), layoutDirection = LayoutDirection.Rtl) {
            addSprite { observedLayoutDirection = layoutDirection }
        }

        assertEquals(LayoutDirection.Rtl, observedLayoutDirection)
    }

    @Test
    fun addSprite_defaultSize_scalesWithDensity() {
        val atlas =
            buildTextureAtlas(density = Density(2f), layoutDirection = LayoutDirection.Ltr) {
                addSprite { drawRect(Color.Red) }
            }

        assertEquals(IntSize(128, 128), atlas.getSpriteSize(0))
    }

    @Test
    fun addSprite_layoutDirectionMutation_doesNotLeakToNextSprite() {
        var secondSpriteLayoutDirection: LayoutDirection? = null
        buildTextureAtlas(density = Density(1f), layoutDirection = LayoutDirection.Ltr) {
            addSprite(size = DpSize(16.dp, 16.dp)) {
                drawContext.layoutDirection = LayoutDirection.Rtl
            }
            addSprite(size = DpSize(16.dp, 16.dp)) {
                secondSpriteLayoutDirection = layoutDirection
            }
        }

        assertEquals(LayoutDirection.Ltr, secondSpriteLayoutDirection)
    }

    @Test
    fun invalidAtlas_emptySprites_throws() {
        assertThrows(IllegalArgumentException::class.java) { buildTextureAtlas {} }
    }

    @Test
    fun invalidSpriteSize_nonPositiveOrNonFinite_throws() {
        val bitmap = ImageBitmap(16, 16)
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
        assertThrows(IllegalArgumentException::class.java) {
            buildTextureAtlas { addSprite(size = DpSize.Unspecified) { drawRect(Color.Red) } }
        }
        for (invalidSize in invalidSizes) {
            assertThrows(IllegalArgumentException::class.java) {
                buildTextureAtlas { addSprite(size = invalidSize) { drawRect(Color.Red) } }
            }
            assertThrows(IllegalArgumentException::class.java) {
                buildTextureAtlas { addImage(bitmap, size = invalidSize) }
            }
        }
    }

    @Test
    fun invalidAtlas_exceedsMaxDimension_throws() {
        assertThrows(IllegalArgumentException::class.java) {
            // 16 sprites at 1024x1024px -> 16 * 1026 * 1026 > 4096 * 4096
            buildTextureAtlas {
                repeat(16) { addSprite(size = DpSize(1024.dp, 1024.dp)) { drawRect(Color.Red) } }
            }
        }
    }

    @Test
    fun invalidAtlas_withinMaxAreaButExceedsShelfHeight_throws() {
        // 1 sprite of 1024x1023px (slot 1026x1025px) + 9 of 1024x1022px (slot 1026x1024px):
        // totalArea (10.5M) <= 4096^2 (16.77M), and at most 3 fit per row on both passes ->
        // 4 rows = 1025 + 3 * 1024 = 4097px (> 4096px by 1px).
        assertThrows(IllegalArgumentException::class.java) {
            buildTextureAtlas {
                addSprite(size = DpSize(1024.dp, 1023.dp)) {}
                repeat(9) { addSprite(size = DpSize(1024.dp, 1022.dp)) {} }
            }
        }
    }

    @Test
    fun invalidAtlas_atMaxInitialWidthOverflow_throws() {
        // 16 sprites of 1023x1021px: slot 1025x1023px, totalArea = 16,777,200 <= 4096^2,
        // initialMaxWidth = ceil(sqrt) = 4096, and only 3 fit per row -> 6 rows > 4096px.
        assertThrows(IllegalArgumentException::class.java) {
            buildTextureAtlas { repeat(16) { addSprite(size = DpSize(1023.dp, 1021.dp)) {} } }
        }
    }

    @Test
    fun scope_usedInsideOnDraw_throws() {
        val bitmap = ImageBitmap(16, 16)
        buildTextureAtlas {
            val scope = this
            addSprite(size = DpSize(16.dp, 16.dp)) {
                assertThrows(IllegalStateException::class.java) {
                    scope.addSprite { drawRect(Color.Red) }
                }
                assertThrows(IllegalStateException::class.java) { scope.addImage(bitmap) }
                assertThrows(IllegalStateException::class.java) { scope.density }
                assertThrows(IllegalStateException::class.java) { scope.layoutDirection }
            }
        }
    }

    @Test
    fun scope_usedAfterBuild_throws() {
        val bitmap = ImageBitmap(16, 16)
        lateinit var capturedScope: TextureAtlasScope
        buildTextureAtlas {
            capturedScope = this
            addSprite { drawRect(Color.Red) }
        }

        assertThrows(IllegalStateException::class.java) {
            capturedScope.addSprite { drawRect(Color.Red) }
        }
        assertThrows(IllegalStateException::class.java) { capturedScope.addImage(bitmap) }
        assertThrows(IllegalStateException::class.java) { capturedScope.density }
        assertThrows(IllegalStateException::class.java) { capturedScope.layoutDirection }
    }

    @Test
    fun scope_whenBlockThrows_marksScopeConsumed() {
        lateinit var capturedScope: TextureAtlasScope
        assertThrows(RuntimeException::class.java) {
            buildTextureAtlas {
                capturedScope = this
                throw RuntimeException("boom")
            }
        }

        assertThrows(IllegalStateException::class.java) { capturedScope.addSprite {} }
        assertThrows(IllegalStateException::class.java) { capturedScope.density }
        assertThrows(IllegalStateException::class.java) { capturedScope.layoutDirection }
    }

    private fun buildTextureAtlas(block: TextureAtlasScope.() -> Unit): TextureAtlas =
        buildTextureAtlas(
            density = Density(1f),
            layoutDirection = LayoutDirection.Ltr,
            block = block,
        )

    private fun createSolidBitmap(width: Int, height: Int, color: Color): ImageBitmap =
        ImageBitmap(width, height).apply {
            CanvasDrawScope().draw(
                density = Density(1f),
                layoutDirection = LayoutDirection.Ltr,
                canvas = Canvas(this),
                size = Size(width.toFloat(), height.toFloat()),
            ) {
                drawRect(color)
            }
        }

    private fun createHorizontalSplitBitmap(
        width: Int,
        height: Int,
        left: Color,
        right: Color,
    ): ImageBitmap =
        ImageBitmap(width, height).apply {
            CanvasDrawScope().draw(
                density = Density(1f),
                layoutDirection = LayoutDirection.Ltr,
                canvas = Canvas(this),
                size = Size(width.toFloat(), height.toFloat()),
            ) {
                val halfWidth = width / 2f
                drawRect(color = left, size = Size(halfWidth, height.toFloat()))
                drawRect(
                    color = right,
                    topLeft = Offset(halfWidth, 0f),
                    size = Size(width - halfWidth, height.toFloat()),
                )
            }
        }

    /** Verifies every sprite stays inside the atlas with a 1px margin and no overlapping slots. */
    private fun assertValidPacking(atlas: TextureAtlas) {
        val width = atlas.image.width
        val height = atlas.image.height
        assertTrue(width in 1..4096)
        assertTrue(height in 1..4096)
        val slots =
            (0 until atlas.spriteCount).map { i ->
                val left = atlas.getSpriteLeft(i)
                val top = atlas.getSpriteTop(i)
                val right = atlas.getSpriteRight(i)
                val bottom = atlas.getSpriteBottom(i)
                assertTrue(left >= 1 && top >= 1 && right <= width - 1 && bottom <= height - 1)
                IntRect(left - 1, top - 1, right + 1, bottom + 1)
            }
        for (i in slots.indices) {
            for (j in i + 1 until slots.size) {
                assertTrue(
                    "Slots $i (${slots[i]}) and $j (${slots[j]}) overlap",
                    !slots[i].overlaps(slots[j]),
                )
            }
        }
    }
}
