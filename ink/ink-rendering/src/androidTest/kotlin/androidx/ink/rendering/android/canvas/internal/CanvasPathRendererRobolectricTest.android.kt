/*
 * Copyright (C) 2025 The Android Open Source Project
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

package androidx.ink.rendering.android.canvas.internal

import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Picture
import android.graphics.RectF
import android.os.Build
import androidx.ink.brush.Brush
import androidx.ink.brush.BrushCoat
import androidx.ink.brush.BrushFamily
import androidx.ink.brush.BrushPaint
import androidx.ink.brush.BrushPaint.StampingTexture
import androidx.ink.brush.InputToolType
import androidx.ink.brush.SelfOverlap
import androidx.ink.strokes.ImmutableStrokeInputBatch
import androidx.ink.strokes.InProgressStroke
import androidx.ink.strokes.MutableStrokeInputBatch
import androidx.ink.strokes.Stroke
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.MediumTest
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Non-emulator logic test of [CanvasPathRenderer].
 *
 * Code in this test doesn't actually render, but it allows a limited subset of tests to run much
 * more quickly. It effectively covers the short-circuit cases that don't lead to any actual
 * rendering.
 *
 * Note that in AndroidX, this test runs on the emulator rather than Robolectric, so it doesn't have
 * a speed benefit.
 */
@RunWith(AndroidJUnit4::class)
@MediumTest
class CanvasPathRendererRobolectricTest {
    private val simplePaint = BrushPaint()
    private val simpleBrush =
        Brush(family = BrushFamily(paint = simplePaint), size = 10f, epsilon = 0.1f)

    private val simpleInputs =
        MutableStrokeInputBatch()
            .add(InputToolType.UNKNOWN, x = 10F, y = 10F, elapsedTimeMillis = 100)
            .toImmutable()

    private val renderer = CanvasPathRenderer()

    @Test
    fun canDraw_withEmptyStroke_returnsTrue() {
        val emptyStroke = Stroke(simpleBrush, ImmutableStrokeInputBatch.EMPTY)

        assertTrue(
            renderer.canDraw(
                canvas = createCanvas(),
                stroke = emptyStroke,
                coatIndex = 0,
                paintPreferenceIndex = 0,
            )
        )
    }

    @Test
    fun canDraw_withSelfOverlapAccumulate_returnsFalse() {
        val selfOverlapDiscardPaint = BrushPaint(selfOverlap = SelfOverlap.ACCUMULATE)
        val selfOverlapDiscardBrush =
            Brush(
                family =
                    BrushFamily(
                        coats =
                            listOf(BrushCoat(paintPreferences = listOf(selfOverlapDiscardPaint)))
                    ),
                size = 10F,
                epsilon = 0.1F,
            )
        val stroke = Stroke(selfOverlapDiscardBrush, simpleInputs)

        assertFalse(
            renderer.canDraw(
                canvas = createCanvas(),
                stroke = stroke,
                coatIndex = 0,
                paintPreferenceIndex = 0,
            )
        )
    }

    @Test
    fun canDraw_withUnsupportedTextureMapping_returnsFalse() {
        val stampingPaint =
            BrushPaint(textureLayers = listOf(StampingTexture(clientTextureId = "foo")))
        val stampingBrush =
            Brush(
                family =
                    BrushFamily(
                        coats = listOf(BrushCoat(paintPreferences = listOf(stampingPaint)))
                    ),
                size = 10F,
                epsilon = 0.1F,
            )
        val stroke = Stroke(stampingBrush, simpleInputs)

        assertFalse(
            renderer.canDraw(
                canvas = createCanvas(),
                stroke = stroke,
                coatIndex = 0,
                paintPreferenceIndex = 0,
            )
        )
    }

    @Test
    fun draw_inProgressStrokeUpdated_reusesCachedPathAndUpdatesOutline() {
        val inProgressStroke = InProgressStroke()
        inProgressStroke.start(simpleBrush)
        inProgressStroke.enqueueInputs(
            MutableStrokeInputBatch()
                .add(InputToolType.UNKNOWN, x = 10f, y = 10f, elapsedTimeMillis = 0),
            ImmutableStrokeInputBatch.EMPTY,
        )
        inProgressStroke.updateShape(0L)

        val drawnPaths = mutableListOf<Path>()
        val drawnBounds = mutableListOf<RectF>()
        val canvas =
            object : Canvas() {
                override fun drawPath(path: Path, paint: Paint) {
                    drawnPaths.add(path)
                    val bounds = RectF()
                    @Suppress("DEPRECATION") path.computeBounds(bounds, /* exact= */ true)
                    drawnBounds.add(bounds)
                }
            }
        val transform = Matrix()

        renderer.draw(
            canvas = canvas,
            inProgressStroke = inProgressStroke,
            coatIndex = 0,
            paintPreferenceIndex = 0,
            strokeToScreenTransform = transform,
            paintAnimationProgress = 0f,
        )

        inProgressStroke.enqueueInputs(
            MutableStrokeInputBatch()
                .add(InputToolType.UNKNOWN, x = 50f, y = 10f, elapsedTimeMillis = 50),
            ImmutableStrokeInputBatch.EMPTY,
        )
        inProgressStroke.updateShape(50L)

        renderer.draw(
            canvas = canvas,
            inProgressStroke = inProgressStroke,
            coatIndex = 0,
            paintPreferenceIndex = 0,
            strokeToScreenTransform = transform,
            paintAnimationProgress = 0f,
        )

        assertEquals(2, drawnPaths.size)
        assertSame(drawnPaths[0], drawnPaths[1])
        assertTrue(drawnBounds[1].right > drawnBounds[0].right)
    }

    @Test
    fun draw_inProgressStrokeWithMutatedMatrix_invalidatesCacheBelowApi28() {
        val inProgressStroke = InProgressStroke()
        inProgressStroke.start(simpleBrush)
        inProgressStroke.enqueueInputs(
            MutableStrokeInputBatch()
                .add(InputToolType.UNKNOWN, x = 10f, y = 10f, elapsedTimeMillis = 0),
            ImmutableStrokeInputBatch.EMPTY,
        )
        inProgressStroke.updateShape(0L)

        val drawnPaths = mutableListOf<Path>()
        val drawnBounds = mutableListOf<RectF>()
        val canvas =
            object : Canvas() {
                override fun drawPath(path: Path, paint: Paint) {
                    drawnPaths.add(path)
                    val bounds = RectF()
                    @Suppress("DEPRECATION") path.computeBounds(bounds, /* exact= */ true)
                    drawnBounds.add(bounds)
                }
            }
        val transform = Matrix()

        renderer.draw(
            canvas = canvas,
            inProgressStroke = inProgressStroke,
            coatIndex = 0,
            paintPreferenceIndex = 0,
            strokeToScreenTransform = transform,
            paintAnimationProgress = 0f,
        )

        transform.setTranslate(100f, 0f)
        renderer.draw(
            canvas = canvas,
            inProgressStroke = inProgressStroke,
            coatIndex = 0,
            paintPreferenceIndex = 0,
            strokeToScreenTransform = transform,
            paintAnimationProgress = 0f,
        )

        assertEquals(2, drawnPaths.size)
        assertSame(drawnPaths[0], drawnPaths[1])
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            assertNotEquals(drawnBounds[0].left, drawnBounds[1].left)
        }
    }

    private fun createCanvas() = Picture().beginRecording(100, 100)
}
