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

import android.os.Build
import android.view.View
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.testutils.assertPixels
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.colorspace.ColorSpaces
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.toSize
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import org.junit.Assert
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MeshGradientTest {

    @get:Rule val rule = createComposeRule()
    private val useSoftwareLayer = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun testSimpleMeshGradient() {
        val width = 300
        val height = 300
        val block: MeshGradientScope.() -> Unit = {
            setVertex(row = 0, column = 0, position = Offset(0f, 0f), color = Color.Red)
            setVertex(row = 0, column = 1, position = Offset(1f, 0f), color = Color.Blue)
            setVertex(row = 1, column = 0, position = Offset(0f, 1f), color = Color.Green)
            setVertex(row = 1, column = 1, position = Offset(1f, 1f), color = Color.Yellow)
        }
        rule.setContent {
            MeshGradientTestContent(useSoftwareLayer, 1, 1, false, IntSize(width, height), block)
        }
        rule.waitForIdle()
        val pixelMap = rule.onRoot().captureToImage().toPixelMap()
        assertEqualsWithTolerance(Color.Red, pixelMap[0, 0], 0.05f)
        assertEqualsWithTolerance(Color.Blue, pixelMap[width - 1, 0], 0.05f)
        assertEqualsWithTolerance(Color.Green, pixelMap[0, height - 1], 0.05f)
        assertEqualsWithTolerance(Color.Yellow, pixelMap[width - 1, height - 1], 0.05f)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun testMeshGradientWithControlPoints() {
        val width = 100
        val height = 25
        val block: MeshGradientScope.() -> Unit = {
            // Creating a gradient of a solid red color and using the bezier offsets to pull the
            // mesh down at the top edge
            setVertex(
                row = 0,
                column = 0,
                position = Offset(0f, 0f),
                color = Color.Red,
                rightControlPoint = Offset(0.25f, 0.25f),
            )
            setVertex(
                row = 0,
                column = 1,
                position = Offset(1f, 0f),
                color = Color.Red,
                leftControlPoint = Offset(-0.25f, 0.25f),
            )
            setVertex(row = 1, column = 0, position = Offset(0f, 1f), color = Color.Red)
            setVertex(row = 1, column = 1, position = Offset(1f, 1f), color = Color.Red)
        }
        rule.setContent {
            MeshGradientTestContent(useSoftwareLayer, 1, 1, false, IntSize(width, height), block)
        }
        val meshGradientPixelMap = rule.onRoot().captureToImage().toPixelMap()
        // This path draws a rect whose top edge is a cubic bezier with control points exactly equal
        // to what is given in the mesh gradient above
        val cubicBezierPath =
            AndroidPath().apply {
                moveTo(0f, 0f)
                cubicTo(
                    0.25f * width,
                    0.25f * height,
                    width.toFloat() - 0.25f * width,
                    0.25f * height,
                    width.toFloat(),
                    0f,
                )
                lineTo(width.toFloat(), height.toFloat())
                lineTo(0f, height.toFloat())
                close()
            }

        val pathImageBitmap =
            ImageBitmap(width, height).apply {
                drawInto {
                    drawRect(SolidColor(Color.White))
                    drawPath(cubicBezierPath, Color.Red)
                }
            }
        val pathPixelMap = pathImageBitmap.toPixelMap()

        for (i in 0 until width) {
            for (j in 0 until height) {
                val pathColor = pathPixelMap[i, j]
                val meshColor = meshGradientPixelMap[i, j]
                if (pathColor != Color.Red && pathColor != Color.White) {
                    // Since we have not provided any alpha, this must be due to the antialiasing.
                    // Canvas.drawVertices does not support antialiasing so the mesh gradient has no
                    // antialiasing at the curved edges.
                    // Skipping these pixels.
                    continue
                }
                assertEqualsWithTolerance(pathColor, meshColor, 0.03f)
            }
        }
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun testSoftwareLayerMeshGradientWithControlPoints() {
        val width = 100
        val height = 25
        val block: MeshGradientScope.() -> Unit = {
            // Creating a gradient of a solid red color and using the bezier offsets to pull the
            // mesh down at the top edge
            setVertex(
                row = 0,
                column = 0,
                position = Offset(0f, 0f),
                color = Color.Red,
                rightControlPoint = Offset(0.25f, 0.25f),
            )
            setVertex(
                row = 0,
                column = 1,
                position = Offset(1f, 0f),
                color = Color.Red,
                leftControlPoint = Offset(-0.25f, 0.25f),
            )
            setVertex(row = 1, column = 0, position = Offset(0f, 1f), color = Color.Red)
            setVertex(row = 1, column = 1, position = Offset(1f, 1f), color = Color.Red)
        }
        rule.setContent {
            MeshGradientTestContent(
                useSoftwareLayer = true,
                1,
                1,
                false,
                IntSize(width, height),
                block,
            )
        }
        val meshGradientPixelMap = rule.onRoot().captureToImage().toPixelMap()
        // This path draws a rect whose top edge is a cubic bezier with control points exactly equal
        // to what is given in the mesh gradient above
        val cubicBezierPath =
            AndroidPath().apply {
                moveTo(0f, 0f)
                cubicTo(
                    0.25f * width,
                    0.25f * height,
                    width.toFloat() - 0.25f * width,
                    0.25f * height,
                    width.toFloat(),
                    0f,
                )
                lineTo(width.toFloat(), height.toFloat())
                lineTo(0f, height.toFloat())
                close()
            }

        val pathImageBitmap =
            ImageBitmap(width, height).apply {
                drawInto {
                    drawRect(SolidColor(Color.White))
                    drawPath(cubicBezierPath, Color.Red)
                }
            }
        val pathPixelMap = pathImageBitmap.toPixelMap()

        for (i in 0 until width) {
            for (j in 0 until height) {
                val pathColor = pathPixelMap[i, j]
                val meshColor = meshGradientPixelMap[i, j]
                if (pathColor != Color.Red && pathColor != Color.White) {
                    // Since we have not provided any alpha, this must be due to the antialiasing.
                    // Canvas.drawVertices does not support antialiasing so the mesh gradient has no
                    // antialiasing at the curved edges.
                    // Skipping these pixels.
                    continue
                }
                assertEqualsWithTolerance(pathColor, meshColor, 0.03f)
            }
        }
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun testMeshGradientBilinearInterpolation() {
        val width = 200
        val height = 200
        val block: MeshGradientScope.() -> Unit = {
            setVertex(row = 0, column = 0, position = Offset(0f, 0f), color = Color.Red)
            setVertex(row = 0, column = 1, position = Offset(1f, 0f), color = Color.Blue)
            setVertex(row = 1, column = 0, position = Offset(0f, 1f), color = Color.Yellow)
            setVertex(row = 1, column = 1, position = Offset(1f, 1f), color = Color.Magenta)
        }
        rule.setContent {
            MeshGradientTestContent(useSoftwareLayer, 1, 1, false, IntSize(width, height), block)
        }
        val pixelMap = rule.onRoot().captureToImage().toPixelMap()
        assertEqualsWithTolerance(Color.Red, pixelMap[0, 0], 0.05f)
        assertEqualsWithTolerance(Color.Blue, pixelMap[width - 1, 0], 0.05f)
        assertEqualsWithTolerance(Color.Yellow, pixelMap[0, height - 1], 0.05f)
        assertEqualsWithTolerance(Color.Magenta, pixelMap[width - 1, height - 1], 0.05f)

        // Mix of all 4 corner colors in middle
        val expectedColor =
            lerp(lerp(Color.Red, Color.Blue, 0.5f), lerp(Color.Yellow, Color.Magenta, 0.5f), 0.5f)
        assertEqualsWithTolerance(expectedColor, pixelMap[width / 2 - 1, height / 2 - 1], 0.03f)
    }

    @Test(expected = IllegalArgumentException::class)
    fun testMeshGradientInvalidRows() {
        rule.setContent { MeshGradientTestContent(useSoftwareLayer, 0, 1, false, IntSize(1, 1)) {} }
    }

    @Test(expected = IllegalArgumentException::class)
    fun testMeshGradientInvalidColumns() {
        rule.setContent { MeshGradientTestContent(useSoftwareLayer, 1, 0, false, IntSize(1, 1)) {} }
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun testMeshGradientWithUnspecifiedColorIsTransparent() {
        val block: MeshGradientScope.() -> Unit = {
            for (r in 0..rows) {
                for (c in 0..columns) {
                    setVertex(
                        row = r,
                        column = c,
                        position = Offset(r.toFloat(), c.toFloat()),
                        color = Color.Unspecified,
                    )
                }
            }
        }
        rule.setContent {
            MeshGradientTestContent(useSoftwareLayer, 1, 1, false, IntSize(100, 100), block)
        }
        val imageBitmap = rule.onRoot().captureToImage()
        imageBitmap.assertPixels { Color.White }
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun testMeshGradientInfersControlPointIfNotProvided() {
        val colors =
            listOf(Color.Red, Color.Green, Color.Blue, Color.Cyan, Color.Yellow, Color.Magenta)
        val rows = 5
        val columns = 6
        val width = 100
        val height = 100

        // Uniformly distributing the points
        val setPositionAndColor: MeshGradientScope.() -> Unit = {
            for (i in 0..rows) {
                for (j in 0..columns) {
                    setVertex(
                        i,
                        j,
                        Offset(j / columns.toFloat(), i / rows.toFloat()),
                        colors[(i * (columns + 1) + j) % colors.size],
                    )
                }
            }
        }
        val lengthOfHorizontalEdge = 1f / columns
        val lengthOfVerticalEdge = 1f / rows
        val explicitBezierGradientBlock: MeshGradientScope.() -> Unit = {
            for (i in 0..rows) {
                for (j in 0..columns) {
                    setVertex(
                        row = i,
                        column = j,
                        position = Offset(j / columns.toFloat(), i / rows.toFloat()),
                        color = colors[(i * (columns + 1) + j) % colors.size],
                        rightControlPoint = Offset(0.33f * lengthOfHorizontalEdge, 0f),
                        leftControlPoint = Offset(-0.33f * lengthOfHorizontalEdge, 0f),
                        topControlPoint = Offset(0f, -0.33f * lengthOfVerticalEdge),
                        bottomControlPoint = Offset(0f, 0.33f * lengthOfVerticalEdge),
                    )
                }
            }
        }
        rule.setContent {
            Layout(
                content = {
                    MeshGradientTestContent(
                        useSoftwareLayer,
                        rows,
                        columns,
                        false,
                        IntSize(width, height),
                        setPositionAndColor,
                    )
                    MeshGradientTestContent(
                        useSoftwareLayer,
                        rows,
                        columns,
                        false,
                        IntSize(width, height),
                        explicitBezierGradientBlock,
                    )
                }
            ) { measurables, constraints ->
                val placeables = measurables.map { it.measure(constraints) }
                val totalHeight = placeables.sumOf { it.height }
                val maxWidth = placeables.maxOf { it.width }
                layout(maxWidth, totalHeight) {
                    var yPosition = 0
                    placeables.forEach { placeable ->
                        placeable.placeWithLayer(0, yPosition)
                        yPosition += placeable.height
                    }
                }
            }
        }
        rule.waitForIdle()
        val contentBitmap = rule.onRoot().captureToImage()

        val inferredGradientPixelMap = contentBitmap.toPixelMap(0, 0, width, height)
        val explicitGradientPixelMap = contentBitmap.toPixelMap(0, height, width, height)

        for (i in 0 until 100) {
            for (j in 0 until 100) {
                assertEqualsWithTolerance(
                    inferredGradientPixelMap[i, j],
                    explicitGradientPixelMap[i, j],
                    0.03f,
                )
            }
        }
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun testMeshGradientWithAlpha() {
        val width = 50
        val height = 10
        val block: MeshGradientScope.() -> Unit = {
            // Creating a linear horizontal gradient
            setVertex(0, 0, position = Offset(0f, 0f), color = Color.Red.copy(alpha = 0.5f))
            setVertex(0, 1, position = Offset(1f, 0f), color = Color.Blue.copy(alpha = 0.5f))
            setVertex(1, 0, position = Offset(0f, 1f), color = Color.Red.copy(alpha = 0.5f))
            setVertex(1, 1, position = Offset(1f, 1f), color = Color.Blue.copy(alpha = 0.5f))
        }
        rule.setContent {
            MeshGradientTestContent(useSoftwareLayer, 1, 1, false, IntSize(width, height), block)
        }
        val pixelMap = rule.onRoot().captureToImage().toPixelMap()

        val compositedRedColor = Color.Red.copy(alpha = 0.5f).compositeOver(Color.White)
        val compositedBlueColor = Color.Blue.copy(alpha = 0.5f).compositeOver(Color.White)
        val compositedMiddleColor =
            lerp(Color.Red.copy(alpha = 0.5f), Color.Blue.copy(alpha = 0.5f), 0.5f)
                .compositeOver(Color.White)

        assertEqualsWithTolerance(compositedRedColor, pixelMap[0, 0], 0.03f)
        assertEqualsWithTolerance(compositedRedColor, pixelMap[0, height - 1], 0.03f)
        assertEqualsWithTolerance(compositedBlueColor, pixelMap[width - 1, 0], 0.03f)
        assertEqualsWithTolerance(compositedBlueColor, pixelMap[width - 1, height - 1], 0.03f)
        assertEqualsWithTolerance(compositedMiddleColor, pixelMap[width / 2, height / 2], 0.03f)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun testMeshGradientBicubicMatchesSoftwareFallback() {
        // Use in-gamut colors on a 3x3 grid aligned to whole pixels (60px/patch) so Catmull-Rom
        // overshoot stays inside sRGB and avoids sharp gamut-clipping kinks inside the software
        // fallback's coarser drawVertices triangles.
        val colors =
            listOf(
                Color(0.8f, 0.4f, 0.4f),
                Color(0.4f, 0.8f, 0.4f),
                Color(0.4f, 0.4f, 0.8f),
                Color(0.4f, 0.75f, 0.75f),
                Color(0.8f, 0.75f, 0.4f),
                Color(0.75f, 0.4f, 0.75f),
            )
        val rows = 3
        val columns = 3
        val width = 180
        val height = 180
        val block: MeshGradientScope.() -> Unit = {
            for (r in 0..rows) {
                for (c in 0..columns) {
                    setVertex(
                        row = r,
                        column = c,
                        position = Offset(c / columns.toFloat(), r / rows.toFloat()),
                        color = colors[(r * (columns + 1) + c) % colors.size],
                    )
                }
            }
        }

        // Render the software reference offscreen via ImageBitmap (always software-backed) so we
        // do not mutate LocalView.current's layer type and force the hardware path onto software.
        val swPainter = MeshGradientPainter(rows, columns, hasBicubicColor = true, block)
        val swPixelMap =
            ImageBitmap(width, height)
                .apply {
                    drawInto {
                        drawRect(SolidColor(Color.White))
                        with(swPainter) { draw(size) }
                    }
                }
                .toPixelMap()

        rule.setContent {
            MeshGradientTestContent(
                useSoftwareLayer = useSoftwareLayer,
                rows = rows,
                columns = columns,
                hasBicubicColor = true,
                size = IntSize(width, height),
                block = block,
            )
        }
        rule.waitForIdle()
        val hwPixelMap = rule.onRoot().captureToImage().toPixelMap(0, 0, width, height)

        // Allow small delta between per-pixel GPU OkLab evaluation and per-vertex sRGB triangle
        // interpolation in the software drawVertices fallback.
        for (x in 0 until width) {
            for (y in 0 until height) {
                assertEqualsWithTolerance(swPixelMap[x, y], hwPixelMap[x, y], 0.04f)
            }
        }
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun testMeshGradientCurvedControlPointsMatchesSoftwareFallback() {
        val rows = 2
        val columns = 2
        val width = 180
        val height = 180
        val block: MeshGradientScope.() -> Unit = {
            setVertex(0, 0, Offset(0f, 0f), Color(0.8f, 0.35f, 0.35f))
            setVertex(
                0,
                1,
                Offset(0.5f, 0f),
                Color(0.35f, 0.8f, 0.35f),
                bottomControlPoint = Offset(0.14f, 0.16f),
            )
            setVertex(0, 2, Offset(1f, 0f), Color(0.35f, 0.35f, 0.8f))

            setVertex(
                1,
                0,
                Offset(0f, 0.5f),
                Color(0.8f, 0.75f, 0.35f),
                rightControlPoint = Offset(0.16f, -0.12f),
            )
            setVertex(
                1,
                1,
                Offset(0.5f, 0.5f),
                Color(0.35f, 0.75f, 0.75f),
                leftControlPoint = Offset(-0.14f, 0.14f),
                topControlPoint = Offset(-0.13f, -0.15f),
                rightControlPoint = Offset(0.15f, 0.11f),
                bottomControlPoint = Offset(0.14f, 0.14f),
            )
            setVertex(
                1,
                2,
                Offset(1f, 0.5f),
                Color(0.75f, 0.35f, 0.75f),
                leftControlPoint = Offset(-0.15f, -0.12f),
            )

            setVertex(2, 0, Offset(0f, 1f), Color(0.45f, 0.55f, 0.8f))
            setVertex(
                2,
                1,
                Offset(0.5f, 1f),
                Color(0.8f, 0.55f, 0.45f),
                topControlPoint = Offset(-0.14f, -0.15f),
            )
            setVertex(2, 2, Offset(1f, 1f), Color(0.45f, 0.8f, 0.55f))
        }

        val swPainter = MeshGradientPainter(rows, columns, hasBicubicColor = false, block)
        val swPixelMap =
            ImageBitmap(width, height)
                .apply {
                    drawInto {
                        drawRect(SolidColor(Color.White))
                        with(swPainter) { draw(size) }
                    }
                }
                .toPixelMap()

        rule.setContent {
            MeshGradientTestContent(
                useSoftwareLayer = useSoftwareLayer,
                rows = rows,
                columns = columns,
                hasBicubicColor = false,
                size = IntSize(width, height),
                block = block,
            )
        }
        rule.waitForIdle()
        val hwPixelMap = rule.onRoot().captureToImage().toPixelMap(0, 0, width, height)

        // Allow small delta between per-pixel GPU OkLab evaluation and per-vertex sRGB triangle
        // interpolation in the software drawVertices fallback.
        for (x in 0 until width) {
            for (y in 0 until height) {
                assertEqualsWithTolerance(swPixelMap[x, y], hwPixelMap[x, y], 0.04f)
            }
        }
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun testMeshGradientBicubicWithAlpha() {
        val rows = 3
        val columns = 3
        val width = 180
        val height = 180
        val baseColor = Color.Blue
        val backgroundColor = Color.Red
        // Non-uniform alpha grid across 3x3 patches:
        // - Patch (0, 1) center overshoots > 1.0 (must clamp to 1.0)
        // - Patch (2, 1) center undershoots < 0.0 (must clamp to 0.0)
        // - Patch (1, 1) center evaluates symmetrically to alpha = 0.5
        // - Patch (0, 0) top edge at u = 0.25 evaluates to cubic alpha = 0.203125 (vs 0.25
        // bilinear)
        val alphaGrid =
            arrayOf(
                floatArrayOf(0f, 1f, 1f, 0f),
                floatArrayOf(0f, 1f, 1f, 0f),
                floatArrayOf(1f, 0f, 0f, 1f),
                floatArrayOf(1f, 0f, 0f, 1f),
            )
        val block: MeshGradientScope.() -> Unit = {
            for (r in 0..rows) {
                for (c in 0..columns) {
                    setVertex(
                        row = r,
                        column = c,
                        position = Offset(c / columns.toFloat(), r / rows.toFloat()),
                        color = baseColor.copy(alpha = alphaGrid[r][c]),
                    )
                }
            }
        }
        rule.setContent {
            Layout(
                modifier = Modifier.drawBehind { drawRect(backgroundColor) },
                content = {
                    MeshGradientTestContent(
                        useSoftwareLayer = useSoftwareLayer,
                        rows = rows,
                        columns = columns,
                        hasBicubicColor = true,
                        size = IntSize(width, height),
                        block = block,
                    )
                },
            ) { measurables, constraints ->
                val placeable = measurables.single().measure(constraints)
                layout(placeable.width, placeable.height) { placeable.place(0, 0) }
            }
        }
        rule.waitForIdle()
        val pixelMap = rule.onRoot().captureToImage().toPixelMap()

        // Overshoot region clamped to alpha = 1.0 -> pure baseColor
        assertEqualsWithTolerance(baseColor, pixelMap[90, 30], 0.03f)
        // Undershoot region clamped to alpha = 0.0 -> pure backgroundColor
        assertEqualsWithTolerance(backgroundColor, pixelMap[90, 150], 0.03f)
        // Symmetric center of patch (1, 1) -> alpha = 0.5
        assertEqualsWithTolerance(
            baseColor.copy(alpha = 0.5f).compositeOver(backgroundColor),
            pixelMap[90, 90],
            0.03f,
        )
        // Non-zero cubic alpha along top edge of patch (0, 0) at u = 0.25 -> alpha = 0.203125
        assertEqualsWithTolerance(
            baseColor.copy(alpha = 0.203125f).compositeOver(backgroundColor),
            pixelMap[15, 0],
            0.03f,
        )
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun testMeshGradientTransitionsBetweenOpaqueAndTranslucent() {
        verifyOpaqueTranslucentTransitions(hasBicubicColor = false)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun testMeshGradientBicubicTransitionsBetweenOpaqueAndTranslucent() {
        verifyOpaqueTranslucentTransitions(hasBicubicColor = true)
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private fun verifyOpaqueTranslucentTransitions(hasBicubicColor: Boolean) {
        val width = 200
        val height = 200
        val alphaState = mutableFloatStateOf(1f)
        val block: MeshGradientScope.() -> Unit = {
            val a = alphaState.floatValue
            setVertex(0, 0, position = Offset(0f, 0f), color = Color.Red.copy(alpha = a))
            setVertex(0, 1, position = Offset(1f, 0f), color = Color.Blue)
            setVertex(1, 0, position = Offset(0f, 1f), color = Color.Yellow)
            setVertex(1, 1, position = Offset(1f, 1f), color = Color.Magenta.copy(alpha = a))
        }
        rule.setContent {
            MeshGradientTestContent(
                useSoftwareLayer = useSoftwareLayer,
                rows = 1,
                columns = 1,
                hasBicubicColor = hasBicubicColor,
                size = IntSize(width, height),
                block = block,
            )
        }

        fun assertFrameMatches(alpha: Float) {
            rule.waitForIdle()
            val pixelMap = rule.onRoot().captureToImage().toPixelMap()
            val topLeft = Color.Red.copy(alpha = alpha)
            val topRight = Color.Blue
            val bottomLeft = Color.Yellow
            val bottomRight = Color.Magenta.copy(alpha = alpha)
            val center =
                lerp(lerp(topLeft, topRight, 0.5f), lerp(bottomLeft, bottomRight, 0.5f), 0.5f)

            assertEqualsWithTolerance(topLeft.compositeOver(Color.White), pixelMap[0, 0], 0.05f)
            assertEqualsWithTolerance(topRight, pixelMap[width - 1, 0], 0.05f)
            assertEqualsWithTolerance(bottomLeft, pixelMap[0, height - 1], 0.05f)
            assertEqualsWithTolerance(
                bottomRight.compositeOver(Color.White),
                pixelMap[width - 1, height - 1],
                0.05f,
            )
            assertEqualsWithTolerance(
                center.compositeOver(Color.White),
                pixelMap[width / 2, height / 2],
                0.03f,
            )
        }

        assertFrameMatches(alpha = 1f)

        alphaState.floatValue = 0.5f
        assertFrameMatches(alpha = 0.5f)

        alphaState.floatValue = 1f
        assertFrameMatches(alpha = 1f)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun testMeshGradientConvertsColorSpaceToSRGB() {
        val sRGBColors =
            listOf(Color.Red, Color.Green, Color.Blue, Color.Cyan, Color.Yellow, Color.Magenta)
        val okLabColors = sRGBColors.map { it.convert(ColorSpaces.Oklab) }
        val rows = 3
        val columns = 3
        val width = 50
        val height = 50

        // Uniformly distributing the points
        fun MeshGradientScope.setPositionAndColor(colors: List<Color>) {
            for (i in 0..rows) {
                for (j in 0..columns) {
                    setVertex(
                        i,
                        j,
                        Offset(j / columns.toFloat(), i / rows.toFloat()),
                        colors[(i * (columns + 1) + j) % colors.size],
                    )
                }
            }
        }
        val sRGBBlock: MeshGradientScope.() -> Unit = { setPositionAndColor(sRGBColors) }
        val okLabBlock: MeshGradientScope.() -> Unit = { setPositionAndColor(okLabColors) }
        rule.setContent {
            Layout(
                content = {
                    MeshGradientTestContent(
                        useSoftwareLayer,
                        rows,
                        columns,
                        false,
                        IntSize(width, height),
                        sRGBBlock,
                    )
                    MeshGradientTestContent(
                        useSoftwareLayer,
                        rows,
                        columns,
                        false,
                        IntSize(width, height),
                        okLabBlock,
                    )
                }
            ) { measurables, constraints ->
                val placeables = measurables.map { it.measure(constraints) }
                val totalHeight = placeables.sumOf { it.height }
                val maxWidth = placeables.maxOf { it.width }
                layout(maxWidth, totalHeight) {
                    var yPosition = 0
                    placeables.forEach { placeable ->
                        placeable.placeRelative(0, yPosition)
                        yPosition += placeable.height
                    }
                }
            }
        }
        rule.waitForIdle()
        val contentBitmap = rule.onRoot().captureToImage()
        val sRGBGradientPixelMap = contentBitmap.toPixelMap(0, 0, width, height)
        val okLabGradientPixelMap = contentBitmap.toPixelMap(0, height, width, height)

        for (i in 0 until width) {
            for (j in 0 until height) {
                assertEqualsWithTolerance(
                    sRGBGradientPixelMap[i, j],
                    okLabGradientPixelMap[i, j],
                    0.03f,
                )
            }
        }
    }

    // Suppressed on API 28 since it was failing with OutOfMemoryError while throwing
    // IllegalArgumentException on test
    // emulators
    @SdkSuppress(excludedSdks = [Build.VERSION_CODES.P])
    @Test(expected = IllegalArgumentException::class)
    fun testMeshGradientInvalidIndices() {
        val width = 1
        val height = 1
        val block: MeshGradientScope.() -> Unit = { setVertex(2, 0, Offset.Zero, Color.Red) }

        rule.setContent {
            MeshGradientTestContent(useSoftwareLayer, 1, 1, false, IntSize(width, height), block)
        }
    }

    fun ImageBitmap.drawInto(block: DrawScope.() -> Unit) =
        CanvasDrawScope()
            .draw(
                Density(1.0f),
                LayoutDirection.Ltr,
                Canvas(this),
                Size(width.toFloat(), height.toFloat()),
                block,
            )

    private fun assertEqualsWithTolerance(expected: Color, actual: Color, tolerance: Float = 0.0f) {
        Assert.assertEquals("Red channel mismatch", expected.red, actual.red, tolerance)
        Assert.assertEquals("Green channel mismatch", expected.green, actual.green, tolerance)
        Assert.assertEquals("Blue channel mismatch", expected.blue, actual.blue, tolerance)
        Assert.assertEquals("Alpha channel mismatch", expected.alpha, actual.alpha, tolerance)
    }

    @Composable
    private fun MeshGradientTestContent(
        useSoftwareLayer: Boolean = false,
        rows: Int,
        columns: Int,
        hasBicubicColor: Boolean = false,
        size: IntSize,
        block: MeshGradientScope.() -> Unit,
    ) {
        val gradientPainter = remember {
            MeshGradientPainter(rows, columns, hasBicubicColor, block)
        }
        if (useSoftwareLayer) {
            val view = LocalView.current
            DisposableEffect(view) {
                val previousLayerType = view.layerType
                view.setLayerType(View.LAYER_TYPE_SOFTWARE, null)
                onDispose { view.setLayerType(previousLayerType, null) }
            }
        }

        Layout(Modifier.drawBehind { with(gradientPainter) { draw(size.toSize()) } }) { _, _ ->
            layout(size.width, size.height) {}
        }
    }
}
