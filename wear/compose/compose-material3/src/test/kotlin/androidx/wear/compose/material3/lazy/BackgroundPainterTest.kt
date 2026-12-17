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

package androidx.wear.compose.material3.lazy

import androidx.compose.foundation.BorderStroke
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.Vertices
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.DrawStyle
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4

@RunWith(JUnit4::class)
class BackgroundPainterTest {

    @Test
    fun draw_usesItemHeightForOutlineAndBackgroundPainter() {
        val log = mutableListOf<String>()
        val canvas = RecordingCanvas(log)
        val shape = RecordingShape()
        val backgroundPainter = RecordingPainter(log)
        val targetHeight = 40f
        val painter =
            BackgroundPainter(
                height = { targetHeight },
                shape = shape,
                border = BorderStroke(2.dp, Color.Red),
                backgroundPainter = backgroundPainter,
            )

        drawWithScope(canvas, size = Size(200f, 100f), painter = painter)

        assertEquals(Size(200f, 40f), shape.lastSize)
        assertEquals(Size(200f, 40f), backgroundPainter.lastSize)
    }

    @Test
    fun draw_drawsBorderOnTopOfBackgroundInsideClipPath() {
        val log = mutableListOf<String>()
        val canvas = RecordingCanvas(log)
        val painter =
            BackgroundPainter(
                height = { 50f },
                shape = RecordingShape(),
                border = BorderStroke(2.dp, Color.Red),
                backgroundPainter = RecordingPainter(log),
            )

        drawWithScope(canvas, size = Size(160f, 80f), painter = painter)

        assertClipsAndDrawsBackgroundBeforeBorder(log)
    }

    @Test
    fun draw_withNullBorder_drawsOnlyBackgroundInsideClipPath() {
        val log = mutableListOf<String>()
        val canvas = RecordingCanvas(log)
        val painter =
            BackgroundPainter(
                height = { 50f },
                shape = RecordingShape(),
                border = null,
                backgroundPainter = RecordingPainter(log),
            )

        drawWithScope(canvas, size = Size(160f, 80f), painter = painter)

        val clipIndex = log.indexOfFirst { it == "clipPath" || it == "clipRect" }
        val backgroundIndex = log.indexOf("backgroundPainter")
        val restoreIndex = matchingClipRestoreIndex(log, clipIndex)
        assertTrue(
            "Expected clip before backgroundPainter in $log",
            clipIndex in 0 until backgroundIndex,
        )
        assertTrue(
            "Expected backgroundPainter before clip restore in $log",
            backgroundIndex in (clipIndex + 1) until restoreIndex,
        )
        assertFalse("Unexpected drawRoundRect in $log", log.contains("drawRoundRect"))
        assertFalse("Unexpected drawRect in $log", log.contains("drawRect"))
        assertFalse("Unexpected drawPath in $log", log.contains("drawPath"))
    }

    @Test
    fun draw_withRectangleOutline_clipsAndDrawsBackgroundBeforeBorder() {
        val log = mutableListOf<String>()
        val canvas = RecordingCanvas(log)
        val backgroundPainter = RecordingPainter(log)
        val painter =
            BackgroundPainter(
                height = { 50f },
                shape = RectangleShape,
                border = BorderStroke(2.dp, Color.Red),
                backgroundPainter = backgroundPainter,
            )

        drawWithScope(canvas, size = Size(160f, 80f), painter = painter)

        assertEquals(Size(160f, 50f), backgroundPainter.lastSize)
        assertClipsAndDrawsBackgroundBeforeBorder(log)
    }

    @Test
    fun draw_withGenericOutline_clipsAndDrawsBackgroundBeforeBorder() {
        val log = mutableListOf<String>()
        val canvas = RecordingCanvas(log)
        val backgroundPainter = RecordingPainter(log)
        val genericShape =
            object : Shape {
                override fun createOutline(
                    size: Size,
                    layoutDirection: LayoutDirection,
                    density: Density,
                ): Outline = Outline.Generic(Path())
            }
        val painter =
            BackgroundPainter(
                height = { 50f },
                shape = genericShape,
                border = BorderStroke(2.dp, Color.Red),
                backgroundPainter = backgroundPainter,
            )

        drawWithScope(canvas, size = Size(160f, 80f), painter = painter)

        assertEquals(Size(160f, 50f), backgroundPainter.lastSize)
        assertClipsAndDrawsBackgroundBeforeBorder(log)
    }

    private fun assertClipsAndDrawsBackgroundBeforeBorder(log: List<String>) {
        val clipIndex = log.indexOfFirst { it == "clipPath" || it == "clipRect" }
        val backgroundIndex = log.indexOf("backgroundPainter")
        val borderIndex = log.indexOfFirst {
            it == "drawRoundRect" || it == "drawRect" || it == "drawPath"
        }
        val restoreIndex = matchingClipRestoreIndex(log, clipIndex)
        assertTrue(
            "Expected clip before backgroundPainter in $log",
            clipIndex in 0 until backgroundIndex,
        )
        assertTrue(
            "Expected backgroundPainter before border draw in $log",
            backgroundIndex < borderIndex,
        )
        assertTrue(
            "Expected border draw before clip restore in $log",
            borderIndex in (backgroundIndex + 1) until restoreIndex,
        )
    }

    private fun matchingClipRestoreIndex(log: List<String>, clipIndex: Int): Int {
        if (clipIndex < 0) return -1
        var depth = 1
        for (i in (clipIndex + 1) until log.size) {
            when (log[i]) {
                "save" -> depth++
                "restore" -> {
                    depth--
                    if (depth == 0) return i
                }
            }
        }
        return -1
    }

    @Test
    fun draw_withSubPixelBorderWidth_coercesStrokeWidthToOnePx() {
        assertEquals(
            1f,
            measureBorderStrokeWidth(borderWidth = 0.25.dp, density = Density(1f)),
            1e-5f,
        )
    }

    @Test
    fun draw_withBorderWidthAboveOnePx_preservesDensityScaledStrokeWidth() {
        assertEquals(4f, measureBorderStrokeWidth(borderWidth = 2.dp, density = Density(2f)), 1e-5f)
    }

    @Test
    fun draw_withZeroItemHeight_doesNotCrashAndSkipsEmptyBackgroundDraw() {
        val log = mutableListOf<String>()
        val canvas = RecordingCanvas(log)
        val shape = RecordingShape()
        val backgroundPainter = RecordingPainter(log)
        val painter =
            BackgroundPainter(
                height = { 0f },
                shape = shape,
                border = BorderStroke(2.dp, Color.Red),
                backgroundPainter = backgroundPainter,
            )

        drawWithScope(canvas, size = Size(200f, 100f), painter = painter)

        assertNull(backgroundPainter.lastSize)
        assertFalse("Unexpected backgroundPainter draw in $log", log.contains("backgroundPainter"))
    }

    private fun measureBorderStrokeWidth(borderWidth: Dp, density: Density): Float {
        val log = mutableListOf<String>()
        val canvas = RecordingCanvas(log)
        val painter =
            BackgroundPainter(
                height = { 50f },
                shape = RecordingShape(),
                border = BorderStroke(borderWidth, Color.Red),
                backgroundPainter = RecordingPainter(log),
            )

        var recordedScope: RecordingDrawScope? = null
        CanvasDrawScope().draw(
            density = density,
            layoutDirection = LayoutDirection.Ltr,
            canvas = canvas,
            size = Size(160f, 80f),
        ) {
            val scope = RecordingDrawScope(this)
            recordedScope = scope
            with(painter) { scope.draw(size) }
        }
        return requireNotNull(recordedScope?.lastStrokeWidth)
    }

    private fun drawWithScope(canvas: Canvas, size: Size, painter: Painter) {
        CanvasDrawScope().draw(
            density = Density(1f),
            layoutDirection = LayoutDirection.Ltr,
            canvas = canvas,
            size = size,
        ) {
            with(painter) { draw(size) }
        }
    }

    private class RecordingShape : Shape {
        var lastSize: Size? = null

        override fun createOutline(
            size: Size,
            layoutDirection: LayoutDirection,
            density: Density,
        ): Outline {
            lastSize = size
            return Outline.Rounded(
                RoundRect(0f, 0f, size.width, size.height, CornerRadius(12f, 12f))
            )
        }
    }

    private class RecordingPainter(private val log: MutableList<String>) : Painter() {
        var lastSize: Size? = null

        override val intrinsicSize: Size = Size.Unspecified

        override fun DrawScope.onDraw() {
            lastSize = size
            log.add("backgroundPainter")
        }
    }

    private class RecordingDrawScope(private val delegate: DrawScope) : DrawScope by delegate {
        var lastStrokeWidth: Float? = null

        override fun drawRect(
            brush: Brush,
            topLeft: Offset,
            size: Size,
            alpha: Float,
            style: DrawStyle,
            colorFilter: ColorFilter?,
            blendMode: BlendMode,
        ) {
            if (style is Stroke) {
                lastStrokeWidth = style.width
            }
            delegate.drawRect(
                brush = brush,
                topLeft = topLeft,
                size = size,
                alpha = alpha,
                style = style,
                colorFilter = colorFilter,
                blendMode = blendMode,
            )
        }

        override fun drawRoundRect(
            brush: Brush,
            topLeft: Offset,
            size: Size,
            cornerRadius: CornerRadius,
            alpha: Float,
            style: DrawStyle,
            colorFilter: ColorFilter?,
            blendMode: BlendMode,
        ) {
            if (style is Stroke) {
                lastStrokeWidth = style.width
            }
            delegate.drawRoundRect(
                brush = brush,
                topLeft = topLeft,
                size = size,
                cornerRadius = cornerRadius,
                alpha = alpha,
                style = style,
                colorFilter = colorFilter,
                blendMode = blendMode,
            )
        }

        override fun drawPath(
            path: Path,
            brush: Brush,
            alpha: Float,
            style: DrawStyle,
            colorFilter: ColorFilter?,
            blendMode: BlendMode,
        ) {
            if (style is Stroke) {
                lastStrokeWidth = style.width
            }
            delegate.drawPath(
                path = path,
                brush = brush,
                alpha = alpha,
                style = style,
                colorFilter = colorFilter,
                blendMode = blendMode,
            )
        }
    }

    private class RecordingCanvas(private val log: MutableList<String>) : Canvas {
        override fun save() {
            log.add("save")
        }

        override fun restore() {
            log.add("restore")
        }

        override fun clipPath(path: Path, clipOp: ClipOp) {
            log.add("clipPath")
        }

        override fun drawRoundRect(
            left: Float,
            top: Float,
            right: Float,
            bottom: Float,
            radiusX: Float,
            radiusY: Float,
            paint: Paint,
        ) {
            log.add("drawRoundRect")
        }

        override fun saveLayer(bounds: Rect, paint: Paint) {
            log.add("save")
        }

        override fun translate(dx: Float, dy: Float) {}

        override fun scale(sx: Float, sy: Float) {}

        override fun rotate(degrees: Float) {}

        override fun skew(sx: Float, sy: Float) {}

        override fun concat(matrix: Matrix) {}

        override fun clipRect(
            left: Float,
            top: Float,
            right: Float,
            bottom: Float,
            clipOp: ClipOp,
        ) {
            log.add("clipRect")
        }

        override fun drawLine(p1: Offset, p2: Offset, paint: Paint) {}

        override fun drawRect(left: Float, top: Float, right: Float, bottom: Float, paint: Paint) {
            log.add("drawRect")
        }

        override fun drawOval(left: Float, top: Float, right: Float, bottom: Float, paint: Paint) {}

        override fun drawCircle(center: Offset, radius: Float, paint: Paint) {}

        override fun drawArc(
            left: Float,
            top: Float,
            right: Float,
            bottom: Float,
            startAngle: Float,
            sweepAngle: Float,
            useCenter: Boolean,
            paint: Paint,
        ) {}

        override fun drawPath(path: Path, paint: Paint) {
            log.add("drawPath")
        }

        override fun drawImage(image: ImageBitmap, topLeftOffset: Offset, paint: Paint) {}

        override fun drawImageRect(
            image: ImageBitmap,
            srcOffset: IntOffset,
            srcSize: IntSize,
            dstOffset: IntOffset,
            dstSize: IntSize,
            paint: Paint,
        ) {}

        override fun drawPoints(pointMode: PointMode, points: List<Offset>, paint: Paint) {}

        override fun drawRawPoints(pointMode: PointMode, points: FloatArray, paint: Paint) {}

        override fun drawVertices(vertices: Vertices, blendMode: BlendMode, paint: Paint) {}

        override fun enableZ() {}

        override fun disableZ() {}
    }
}
