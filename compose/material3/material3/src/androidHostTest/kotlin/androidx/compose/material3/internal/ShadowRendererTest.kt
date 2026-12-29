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

package androidx.compose.material3.internal

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.Vertices
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4

@RunWith(JUnit4::class)
class ShadowRendererTest {

    private val shadowA = Shadow(radius = 4.dp, color = Color.Black)
    private val shadowB = Shadow(radius = 8.dp, color = Color.Red)
    private val shadowC = Shadow(radius = 12.dp, color = Color.Blue)

    /** Every painter draw in this test, in order. */
    private val drawEvents = mutableListOf<DrawEvent>()

    @Test
    fun dropShadow_cachesAcrossFramesAndInvalidatesOnShadowOrShapeChange() {
        val created = mutableListOf<RecordingPainter>()
        val renderer =
            ShadowRenderer(
                createDropShadowPainter = { shape, shadow ->
                    RecordingPainter(shape, shadow).also { created.add(it) }
                },
                createInnerShadowPainter = { _, _ -> error("Unexpected inner shadow") },
            )

        drawWithScope {
            // Frame 1: creates painter
            renderer.drawDropShadow(this, RectangleShape, listOf(shadowA))
            // Frame 2: same shape & shadow -> cache hit
            renderer.drawDropShadow(this, RectangleShape, listOf(shadowA))
            // Frame 3: single-Shadow overload with same shape & shadow -> still cache hit
            renderer.drawDropShadow(this, RectangleShape, shadowA)
            assertThat(created).hasSize(1)
            assertThat(created[0].drawCount).isEqualTo(3)

            // Frame 4: shadow changes -> invalidates
            renderer.drawDropShadow(this, RectangleShape, listOf(shadowB))
            assertThat(created).hasSize(2)
            assertThat(created[1].shadow).isEqualTo(shadowB)
            assertThat(created[1].drawCount).isEqualTo(1)

            // Frame 5: shape changes -> invalidates
            renderer.drawDropShadow(this, CircleShape, listOf(shadowB))
            assertThat(created).hasSize(3)
            assertThat(created[2].shape).isEqualTo(CircleShape)
            assertThat(created[2].drawCount).isEqualTo(1)

            // Frame 6: repeats new shape & shadow -> cache hit
            renderer.drawDropShadow(this, CircleShape, listOf(shadowB))
            assertThat(created).hasSize(3)
            assertThat(created[2].drawCount).isEqualTo(2)
        }
    }

    @Test
    fun dropShadow_multiLayerResizingAndShapeMorphing() {
        val created = mutableListOf<RecordingPainter>()
        val renderer =
            ShadowRenderer(
                createDropShadowPainter = { shape, shadow ->
                    RecordingPainter(shape, shadow).also { created.add(it) }
                },
                createInnerShadowPainter = { _, _ -> error("Unexpected inner shadow") },
            )
        val shape1 = RoundedCornerShape(4.dp)
        val shape2 = RoundedCornerShape(8.dp)

        drawWithScope {
            // Start with 1 shadow
            renderer.drawDropShadow(this, shape1, listOf(shadowA))
            assertThat(created).hasSize(1)

            // Grow to 2 shadows on the same shape: slot 0 stays cached, only slot 1 is created
            renderer.drawDropShadow(this, shape1, listOf(shadowA, shadowB))
            assertThat(created).hasSize(2)
            assertThat(created[0].drawCount).isEqualTo(2)
            assertThat(created[1].shadow).isEqualTo(shadowB)

            // Shape morph with same count: both slots recreate for shape2, then hit cache next
            // frame
            renderer.drawDropShadow(this, shape2, listOf(shadowA, shadowB))
            assertThat(created).hasSize(4)
            assertThat(created[2].shape).isEqualTo(shape2)
            assertThat(created[3].shape).isEqualTo(shape2)

            renderer.drawDropShadow(this, shape2, listOf(shadowA, shadowB))
            assertThat(created).hasSize(4)
            assertThat(created[2].drawCount).isEqualTo(2)
            assertThat(created[3].drawCount).isEqualTo(2)

            // Shrink back to 1 shadow on same shape: slot 0 stays cached
            renderer.drawDropShadow(this, shape2, listOf(shadowA))
            assertThat(created).hasSize(4)
            assertThat(created[2].drawCount).isEqualTo(3)

            // Grow + change shape together: all slots recreate cleanly
            renderer.drawDropShadow(this, shape1, listOf(shadowA, shadowB, shadowC))
            assertThat(created).hasSize(7)
            assertThat(created[4].shape).isEqualTo(shape1)
            assertThat(created[5].shape).isEqualTo(shape1)
            assertThat(created[6].shape).isEqualTo(shape1)
        }
    }

    @Test
    fun emptyList_isNoOpAndPreservesCache() {
        var dropCreates = 0
        var innerCreates = 0
        val renderer =
            ShadowRenderer(
                createDropShadowPainter = { shape, shadow ->
                    dropCreates++
                    RecordingPainter(shape, shadow)
                },
                createInnerShadowPainter = { shape, shadow ->
                    innerCreates++
                    RecordingPainter(shape, shadow)
                },
            )

        drawWithScope {
            // No-op before any cache exists
            renderer.drawDropShadow(this, RectangleShape, emptyList())
            renderer.drawInnerShadow(this, RectangleShape, emptyList())
            assertThat(dropCreates).isEqualTo(0)
            assertThat(innerCreates).isEqualTo(0)
            assertThat(drawEvents).isEmpty()

            // Populate caches
            renderer.drawDropShadow(this, RectangleShape, listOf(shadowA))
            renderer.drawInnerShadow(this, RectangleShape, listOf(shadowB))
            assertThat(dropCreates).isEqualTo(1)
            assertThat(innerCreates).isEqualTo(1)

            // Passing emptyList with a different shape must not invalidate cached state
            drawEvents.clear()
            renderer.drawDropShadow(this, CircleShape, emptyList())
            renderer.drawInnerShadow(this, CircleShape, emptyList())
            assertThat(drawEvents).isEmpty()

            // Original shape & shadow still hit cache
            renderer.drawDropShadow(this, RectangleShape, listOf(shadowA))
            renderer.drawInnerShadow(this, RectangleShape, listOf(shadowB))
            assertThat(dropCreates).isEqualTo(1)
            assertThat(innerCreates).isEqualTo(1)
        }
    }

    @Test
    fun innerShadow_cachesAndInvalidatesIndependentlyFromDropShadow() {
        val dropCreated = mutableListOf<RecordingPainter>()
        val innerCreated = mutableListOf<RecordingPainter>()
        val renderer =
            ShadowRenderer(
                createDropShadowPainter = { shape, shadow ->
                    RecordingPainter(shape, shadow).also { dropCreated.add(it) }
                },
                createInnerShadowPainter = { shape, shadow ->
                    RecordingPainter(shape, shadow).also { innerCreated.add(it) }
                },
            )

        drawWithScope {
            renderer.drawDropShadow(this, RectangleShape, listOf(shadowA))
            renderer.drawInnerShadow(this, RectangleShape, listOf(shadowA, shadowB))
            renderer.drawInnerShadow(this, RectangleShape, listOf(shadowA, shadowB))
            assertThat(dropCreated).hasSize(1)
            assertThat(innerCreated).hasSize(2)
            assertThat(innerCreated[0].drawCount).isEqualTo(2)
            assertThat(innerCreated[1].drawCount).isEqualTo(2)

            // Changing inner shadow shape does not invalidate drop shadow cache
            renderer.drawInnerShadow(this, CircleShape, shadowC)
            renderer.drawDropShadow(this, RectangleShape, listOf(shadowA))
            assertThat(dropCreated).hasSize(1)
            assertThat(dropCreated[0].drawCount).isEqualTo(2)
            assertThat(innerCreated).hasSize(3)
            assertThat(innerCreated[2].shape).isEqualTo(CircleShape)
            assertThat(innerCreated[2].shadow).isEqualTo(shadowC)
        }
    }

    @Test
    fun shadowContextConstructor_providesContextOnlyWhenAPainterIsCreated() {
        class ContextRequested : RuntimeException()

        var contextRequests = 0
        // ShadowContext is sealed, so the provider throws instead of returning a fake.
        val renderer = ShadowRenderer {
            contextRequests++
            throw ContextRequested()
        }
        assertThat(contextRequests).isEqualTo(0)

        drawWithScope {
            renderer.drawDropShadow(this, RectangleShape, emptyList())
            renderer.drawInnerShadow(this, RectangleShape, emptyList())
            assertThat(contextRequests).isEqualTo(0)

            assertThrows(ContextRequested::class.java) {
                renderer.drawDropShadow(this, RectangleShape, shadowA)
            }
            assertThat(contextRequests).isEqualTo(1)
            assertThrows(ContextRequested::class.java) {
                renderer.drawInnerShadow(this, RectangleShape, shadowA)
            }
            assertThat(contextRequests).isEqualTo(2)
        }
    }

    @Test
    fun shadows_drawInListOrderWithDrawScopeSize() {
        val dropCreated = mutableListOf<RecordingPainter>()
        val innerCreated = mutableListOf<RecordingPainter>()
        val renderer =
            ShadowRenderer(
                createDropShadowPainter = { shape, shadow ->
                    RecordingPainter(shape, shadow).also { dropCreated.add(it) }
                },
                createInnerShadowPainter = { shape, shadow ->
                    RecordingPainter(shape, shadow).also { innerCreated.add(it) }
                },
            )
        val size1 = Size(100f, 50f)
        val size2 = Size(30f, 60f)

        drawWithScope(size1) {
            renderer.drawDropShadow(this, RectangleShape, listOf(shadowA, shadowB))
            renderer.drawInnerShadow(this, RectangleShape, listOf(shadowC, shadowA))
        }
        assertThat(dropCreated.map { it.shadow }).containsExactly(shadowA, shadowB).inOrder()
        assertThat(innerCreated.map { it.shadow }).containsExactly(shadowC, shadowA).inOrder()
        assertThat(drawEvents)
            .containsExactly(
                DrawEvent(dropCreated[0], size1),
                DrawEvent(dropCreated[1], size1),
                DrawEvent(innerCreated[0], size1),
                DrawEvent(innerCreated[1], size1),
            )
            .inOrder()

        // Cached painters keep the order, and get the new size
        drawEvents.clear()
        drawWithScope(size2) {
            renderer.drawDropShadow(this, RectangleShape, listOf(shadowA, shadowB))
        }
        assertThat(dropCreated).hasSize(2)
        assertThat(drawEvents)
            .containsExactly(DrawEvent(dropCreated[0], size2), DrawEvent(dropCreated[1], size2))
            .inOrder()
    }

    @Test
    fun dropShadow_changingOneLayerRecreatesOnlyThatPainter() {
        val created = mutableListOf<RecordingPainter>()
        val renderer =
            ShadowRenderer(
                createDropShadowPainter = { shape, shadow ->
                    RecordingPainter(shape, shadow).also { created.add(it) }
                },
                createInnerShadowPainter = { _, _ -> error("Unexpected inner shadow") },
            )

        drawWithScope {
            renderer.drawDropShadow(this, RectangleShape, listOf(shadowA, shadowB))
            drawEvents.clear()

            renderer.drawDropShadow(this, RectangleShape, listOf(shadowA, shadowC))
            assertThat(created.map { it.shadow })
                .containsExactly(shadowA, shadowB, shadowC)
                .inOrder()
            assertThat(drawEvents.map { it.painter })
                .containsExactly(created[0], created[2])
                .inOrder()
        }
    }

    @Test
    fun dropShadow_shrinkThenRegrowRecreatesOnlyRemovedLayers() {
        val created = mutableListOf<RecordingPainter>()
        val renderer =
            ShadowRenderer(
                createDropShadowPainter = { shape, shadow ->
                    RecordingPainter(shape, shadow).also { created.add(it) }
                },
                createInnerShadowPainter = { _, _ -> error("Unexpected inner shadow") },
            )

        drawWithScope {
            renderer.drawDropShadow(this, RectangleShape, listOf(shadowA, shadowB))
            renderer.drawDropShadow(this, RectangleShape, listOf(shadowA))
            assertThat(created).hasSize(2)
            drawEvents.clear()

            renderer.drawDropShadow(this, RectangleShape, listOf(shadowA, shadowB))
            assertThat(created).hasSize(3)
            assertThat(created[2].shadow).isEqualTo(shadowB)
            assertThat(drawEvents.map { it.painter })
                .containsExactly(created[0], created[2])
                .inOrder()
        }
    }

    @Test
    fun innerShadow_resizingWithSameShapeKeepsRemainingPainters() {
        val created = mutableListOf<RecordingPainter>()
        val renderer =
            ShadowRenderer(
                createDropShadowPainter = { _, _ -> error("Unexpected drop shadow") },
                createInnerShadowPainter = { shape, shadow ->
                    RecordingPainter(shape, shadow).also { created.add(it) }
                },
            )

        drawWithScope {
            renderer.drawInnerShadow(this, RectangleShape, listOf(shadowA))

            // Grow: only the added layer is created
            renderer.drawInnerShadow(this, RectangleShape, listOf(shadowA, shadowB))
            assertThat(created.map { it.shadow }).containsExactly(shadowA, shadowB).inOrder()

            // Shrink: nothing is created
            renderer.drawInnerShadow(this, RectangleShape, listOf(shadowA))
            assertThat(created).hasSize(2)
            assertThat(drawEvents.map { it.painter })
                .containsExactly(created[0], created[0], created[1], created[0])
                .inOrder()
        }
    }

    @Test
    fun dropShadow_cacheStaysConsistentWhenPainterCreationThrows() {
        class CreationFailed : RuntimeException()

        val created = mutableListOf<RecordingPainter>()
        var failOn: Shadow? = null
        val renderer =
            ShadowRenderer(
                createDropShadowPainter = { shape, shadow ->
                    if (shadow == failOn) throw CreationFailed()
                    RecordingPainter(shape, shadow).also { created.add(it) }
                },
                createInnerShadowPainter = { _, _ -> error("Unexpected inner shadow") },
            )

        drawWithScope {
            renderer.drawDropShadow(this, RectangleShape, listOf(shadowA, shadowB))
            assertThat(created).hasSize(2)

            // Shadow change fails: the next attempt must not draw shadowB's painter for shadowC
            failOn = shadowC
            assertThrows(CreationFailed::class.java) {
                renderer.drawDropShadow(this, RectangleShape, listOf(shadowA, shadowC))
            }
            failOn = null
            drawEvents.clear()
            renderer.drawDropShadow(this, RectangleShape, listOf(shadowA, shadowC))
            assertThat(created).hasSize(3)
            assertThat(created[2].shadow).isEqualTo(shadowC)
            assertThat(drawEvents.map { it.painter })
                .containsExactly(created[0], created[2])
                .inOrder()

            // Shape change fails on the second layer: the next attempt must not draw a painter
            // created for the previous shape
            failOn = shadowC
            assertThrows(CreationFailed::class.java) {
                renderer.drawDropShadow(this, CircleShape, listOf(shadowA, shadowC))
            }
            failOn = null
            drawEvents.clear()
            renderer.drawDropShadow(this, CircleShape, listOf(shadowA, shadowC))
            assertThat(created).hasSize(5)
            assertThat(drawEvents.map { it.painter })
                .containsExactly(created[3], created[4])
                .inOrder()
            assertThat(created[3].shape).isEqualTo(CircleShape)
            assertThat(created[4].shape).isEqualTo(CircleShape)
        }
    }

    private fun drawWithScope(size: Size = Size(100f, 100f), block: DrawScope.() -> Unit) {
        val drawScope = CanvasDrawScope()
        drawScope.draw(
            density = Density(1f),
            layoutDirection = LayoutDirection.Ltr,
            canvas = NoOpCanvas,
            size = size,
            block = block,
        )
    }

    private data class DrawEvent(val painter: Painter, val size: Size)

    private inner class RecordingPainter(val shape: Shape, val shadow: Shadow) : Painter() {
        var drawCount: Int = 0

        override val intrinsicSize: Size = Size.Unspecified

        override fun DrawScope.onDraw() {
            drawCount++
            drawEvents.add(DrawEvent(this@RecordingPainter, size))
        }
    }

    private object NoOpCanvas : Canvas {
        override fun save() {}

        override fun restore() {}

        override fun saveLayer(bounds: Rect, paint: Paint) {}

        override fun translate(dx: Float, dy: Float) {}

        override fun scale(sx: Float, sy: Float) {}

        override fun rotate(degrees: Float) {}

        override fun skew(sx: Float, sy: Float) {}

        override fun concat(matrix: androidx.compose.ui.graphics.Matrix) {}

        override fun clipRect(
            left: Float,
            top: Float,
            right: Float,
            bottom: Float,
            clipOp: ClipOp,
        ) {}

        override fun clipPath(path: Path, clipOp: ClipOp) {}

        override fun drawLine(p1: Offset, p2: Offset, paint: Paint) {}

        override fun drawRect(left: Float, top: Float, right: Float, bottom: Float, paint: Paint) {}

        override fun drawRoundRect(
            left: Float,
            top: Float,
            right: Float,
            bottom: Float,
            radiusX: Float,
            radiusY: Float,
            paint: Paint,
        ) {}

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

        override fun drawPath(path: Path, paint: Paint) {}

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

        override fun drawVertices(
            vertices: Vertices,
            blendMode: androidx.compose.ui.graphics.BlendMode,
            paint: Paint,
        ) {}

        override fun enableZ() {}

        override fun disableZ() {}
    }
}
