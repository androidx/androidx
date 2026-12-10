/*
 * Copyright (C) 2026 The Android Open Source Project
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

package androidx.ink.authoring

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.os.Build
import androidx.ink.brush.Brush
import androidx.ink.brush.BrushCoat
import androidx.ink.brush.BrushFamily
import androidx.ink.brush.BrushPaint
import androidx.ink.brush.ExperimentalInkAnimationApi
import androidx.ink.brush.ExperimentalInkCustomBrushApi
import androidx.ink.rendering.android.canvas.CanvasStrokeRenderer
import androidx.ink.strokes.ImmutableStrokeInputBatch
import androidx.ink.strokes.Stroke
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.filters.SmallTest
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify

@OptIn(ExperimentalInkAnimationApi::class, ExperimentalInkCustomBrushApi::class)
@SmallTest
@RunWith(AndroidJUnit4::class)
@SdkSuppress(maxSdkVersion = Build.VERSION_CODES.TIRAMISU)
class InkCompletedShapeRendererTest {

    private val canvas = Canvas()
    private val canvasStrokeRenderer = mock<CanvasStrokeRenderer> {}
    private val shapeRenderer = InkCompletedShapeRenderer(canvasStrokeRenderer)

    @Test
    fun draw_callsCanvasStrokeRenderer() {
        val stroke = makeStroke()
        val transform = Matrix().apply { setScale(2f, 3f) }

        shapeRenderer.draw(canvas, stroke, transform, animatorClockStateMillis = 240L)

        verify(canvasStrokeRenderer)
            .draw(
                canvas,
                stroke,
                strokeToScreenTransform = transform,
                animatorClockStateMillis = 240L,
            )
    }

    @Test
    fun changesWithTime_forStrokeWithoutPaintAnimation_returnsFalse() {
        assertThat(shapeRenderer.changesWithTime(makeStroke())).isFalse()
    }

    @Test
    fun changesWithTime_forStrokeWithTilingTexture_returnsFalse() {
        val stroke =
            makeStroke(
                BrushPaint.TilingTexture(clientTextureId = "tiling", sizeX = 10f, sizeY = 10f)
            )

        assertThat(shapeRenderer.changesWithTime(stroke)).isFalse()
    }

    @Test
    fun changesWithTime_forStrokeWithNonAnimatedStampingTexture_returnsFalse() {
        val stroke = makeStroke(makeStampingTexture(animationFrames = 1))

        assertThat(shapeRenderer.changesWithTime(stroke)).isFalse()
    }

    @Test
    fun changesWithTime_forStrokeWithAnimatedStampingTexture_returnsTrue() {
        val stroke = makeStroke(makeStampingTexture(animationFrames = 2))

        assertThat(shapeRenderer.changesWithTime(stroke)).isTrue()
    }

    @Test
    fun changesWithTime_forMultiCoatStrokeWithOneAnimatedCoat_returnsTrue() {
        val animatedCoat =
            BrushCoat(
                paint = BrushPaint(textureLayers = listOf(makeStampingTexture(animationFrames = 4)))
            )
        val stroke = makeStroke(BrushFamily(coats = listOf(BrushCoat(), animatedCoat)))

        assertThat(shapeRenderer.changesWithTime(stroke)).isTrue()
    }

    private fun makeStampingTexture(animationFrames: Int): BrushPaint.StampingTexture =
        BrushPaint.StampingTexture(
            clientTextureId = "stamping",
            animationFrames = animationFrames,
            animationRows = 1,
            animationColumns = animationFrames,
            animationDurationMillis = 240L,
        )

    private fun makeStroke(textureLayer: BrushPaint.TextureLayer): Stroke =
        makeStroke(BrushFamily(paint = BrushPaint(textureLayers = listOf(textureLayer))))

    private fun makeStroke(family: BrushFamily = BrushFamily()): Stroke =
        Stroke(
            brush =
                Brush.createWithColorIntArgb(
                    family = family,
                    colorIntArgb = Color.BLUE,
                    size = 10f,
                    epsilon = 0.1f,
                ),
            inputs = ImmutableStrokeInputBatch.EMPTY,
        )
}
