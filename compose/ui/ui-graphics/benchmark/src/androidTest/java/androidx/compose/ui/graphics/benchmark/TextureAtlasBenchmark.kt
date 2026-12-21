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

package androidx.compose.ui.graphics.benchmark

import androidx.benchmark.junit4.BenchmarkRule
import androidx.benchmark.junit4.measureRepeated
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.buildTextureAtlas
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@LargeTest
@RunWith(AndroidJUnit4::class)
class TextureAtlasBenchmark {

    @get:Rule val benchmarkRule = BenchmarkRule()

    private val density = Density(2f)

    @Test
    fun build_addSprite() {
        benchmarkRule.measureRepeated {
            val atlas =
                buildTextureAtlas(density, LayoutDirection.Ltr) {
                    for (i in MixedSpriteSizes.indices) {
                        addSprite(size = MixedSpriteSizes[i]) {
                            drawCircle(Color.White, radius = size.minDimension / 2f)
                        }
                    }
                }
            runWithMeasurementDisabled { atlas.image.asAndroidBitmap().recycle() }
        }
    }

    @Test
    fun build_addImage() {
        val paint = Paint().apply { color = Color.White }
        val sourceImages =
            Array(MixedSpriteSizes.size) { i ->
                val width = with(density) { MixedSpriteSizes[i].width.roundToPx() }
                val height = with(density) { MixedSpriteSizes[i].height.roundToPx() }
                ImageBitmap(width, height).apply {
                    Canvas(this).drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
                }
            }

        try {
            benchmarkRule.measureRepeated {
                val atlas =
                    buildTextureAtlas(density, LayoutDirection.Ltr) {
                        for (i in sourceImages.indices) {
                            addImage(sourceImages[i])
                        }
                    }
                runWithMeasurementDisabled { atlas.image.asAndroidBitmap().recycle() }
            }
        } finally {
            for (image in sourceImages) {
                image.asAndroidBitmap().recycle()
            }
        }
    }

    /**
     * Measures shelf packing and per-sprite draw-scope setup overhead for [PackingSpriteCount]
     * small mixed-size sprites with empty draw callbacks, keeping bitmap allocation small and
     * excluding sprite rasterization cost.
     */
    @Test
    fun build_packing() {
        val packingDensity = Density(1f)
        benchmarkRule.measureRepeated {
            val atlas =
                buildTextureAtlas(packingDensity, LayoutDirection.Ltr) {
                    repeat(PackingSpriteCount) { i ->
                        addSprite(size = PackingSpriteSizes[i % PackingSpriteSizes.size]) {}
                    }
                }
            runWithMeasurementDisabled { atlas.image.asAndroidBitmap().recycle() }
        }
    }
}

private val MixedSpriteSizes =
    arrayOf(
        DpSize(16.dp, 16.dp),
        DpSize(64.dp, 64.dp),
        DpSize(48.dp, 24.dp),
        DpSize(24.dp, 48.dp),
        DpSize(32.dp, 32.dp),
        DpSize(64.dp, 32.dp),
        DpSize(32.dp, 64.dp),
        DpSize(20.dp, 20.dp),
        DpSize(48.dp, 48.dp),
        DpSize(16.dp, 32.dp),
        DpSize(32.dp, 16.dp),
        DpSize(56.dp, 56.dp),
        DpSize(24.dp, 24.dp),
        DpSize(40.dp, 20.dp),
        DpSize(20.dp, 40.dp),
        DpSize(36.dp, 36.dp),
    )

private val PackingSpriteSizes =
    Array(MixedSpriteSizes.size) { i ->
        val size = MixedSpriteSizes[i]
        DpSize(size.width / 4, size.height / 4)
    }

private const val PackingSpriteCount = 256
