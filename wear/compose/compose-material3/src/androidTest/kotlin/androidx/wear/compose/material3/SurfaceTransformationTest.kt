/*
 * Copyright 2025 The Android Open Source Project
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

package androidx.wear.compose.material3

import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.filters.MediumTest
import androidx.test.filters.SdkSuppress
import androidx.wear.compose.foundation.LocalReduceMotion
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnItemScrollProgress
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnState
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.lazy.ResponsiveTransformationSpec
import androidx.wear.compose.material3.lazy.TransformationVariableSpec
import androidx.wear.compose.material3.lazy.TransformedContainerPainterScope
import androidx.wear.compose.material3.lazy.rememberTransformationSpec
import androidx.wear.compose.material3.lazy.transformedHeight
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4

@MediumTest
@RunWith(JUnit4::class)
class SurfaceTransformationSpecTest {
    @get:Rule val rule = createComposeRule()

    @Test
    fun surface_transformation_spec_defaults() {
        var transformation: SurfaceTransformation? = null

        rule.setContent {
            val spec = rememberTransformationSpec()
            TransformingLazyColumn {
                item {
                    Button(
                        onClick = {},
                        transformation = SurfaceTransformation(spec).also { transformation = it },
                    ) {
                        Text("bugaga")
                    }
                }
            }
        }

        assertThat(transformation).isNotNull()
        assertThat(transformation).isNotEqualTo(NoOpSurfaceTransformation)
    }

    @Test
    fun surface_transformation_spec_reduced_motion() {
        var transformation: SurfaceTransformation? = null

        rule.setContent {
            CompositionLocalProvider(LocalReduceMotion provides true) {
                val spec = rememberTransformationSpec()
                TransformingLazyColumn {
                    item {
                        Button(
                            onClick = {},
                            transformation =
                                SurfaceTransformation(spec).also { transformation = it },
                        ) {
                            Text("bugaga")
                        }
                    }
                }
            }
        }

        assertThat(transformation).isEqualTo(NoOpSurfaceTransformation)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun surfaceTransformation_scalesContainerToTransformedHeight_andDrawsBorderAboveBackground() {
        val spec =
            ResponsiveTransformationSpec.smallScreen(
                scale = TransformationVariableSpec(topValue = 0.5f, targetValue = 0.5f),
                containerAlpha = TransformationVariableSpec(topValue = 1f, targetValue = 1f),
                contentAlpha = TransformationVariableSpec(topValue = 1f, targetValue = 1f),
            )
        lateinit var state: TransformingLazyColumnState

        rule.setContent {
            CompositionLocalProvider(LocalReduceMotion provides false) {
                state = rememberTransformingLazyColumnState()
                Box(Modifier.requiredSize(160.dp).background(Color.Black).testTag("container")) {
                    TransformingLazyColumn(
                        modifier = Modifier.requiredSize(160.dp),
                        state = state,
                        verticalArrangement = Arrangement.spacedBy(0.dp, Alignment.Top),
                    ) {
                        items(1) {
                            Button(
                                onClick = {},
                                modifier =
                                    Modifier.fillMaxWidth()
                                        .requiredHeight(80.dp)
                                        .transformedHeight(this, spec),
                                shape = RectangleShape,
                                border = BorderStroke(10.dp, Color.Red),
                                colors = ButtonDefaults.buttonColors(containerColor = Color.Blue),
                                contentPadding = PaddingValues(0.dp),
                                transformation = SurfaceTransformation(spec),
                            ) {}
                        }
                    }
                }
            }
        }

        val item = rule.runOnIdle { state.layoutInfo.visibleItems.first() }
        assertThat(item.offset).isEqualTo(0)
        assertThat(item.transformedHeight).isLessThan(item.measuredHeight)
        val pixelMap = rule.onNodeWithTag("container").captureToImage().toPixelMap()
        val centerX = pixelMap.width / 2
        val borderTopPixel = pixelMap[centerX, 1]
        assertThat(borderTopPixel.red).isGreaterThan(0.8f)
        assertThat(borderTopPixel.blue).isLessThan(0.2f)
        val interiorPixel = pixelMap[centerX, item.transformedHeight / 2]
        assertThat(interiorPixel.blue).isGreaterThan(0.8f)
        assertThat(interiorPixel.red).isLessThan(0.2f)
        val bottomEdgeWindow =
            ((item.transformedHeight - 4).coerceAtLeast(0)..item.transformedHeight.coerceAtMost(
                    pixelMap.height - 1
                ))
        val hasRedBottomBorder = bottomEdgeWindow.any { y ->
            val pixel = pixelMap[centerX, y]
            pixel.red > 0.8f && pixel.blue < 0.2f
        }
        assertWithMessage(
                "Expected red bottom border in y=$bottomEdgeWindow, sampled=" +
                    bottomEdgeWindow.map { y -> y to pixelMap[centerX, y] }
            )
            .that(hasRedBottomBorder)
            .isTrue()
        val clippedBelowPixel =
            pixelMap[centerX, (item.transformedHeight + item.measuredHeight) / 2]
        assertThat(clippedBelowPixel.red).isLessThan(0.1f)
        assertThat(clippedBelowPixel.green).isLessThan(0.1f)
        assertThat(clippedBelowPixel.blue).isLessThan(0.1f)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun responsiveTransformationSpec_clipsBackgroundToCustomItemHeight_andUpdatesWhenHeightChanges() {
        val spec = ResponsiveTransformationSpec.smallScreen()
        val boxSizeDp = 80.dp
        val borderWidthDp = 4.dp
        val initialHeightPx = with(rule.density) { 40.dp.toPx() }
        val expandedHeightPx = with(rule.density) { 60.dp.toPx() }
        var customHeightPx by mutableFloatStateOf(initialHeightPx)
        rule.setContent {
            val painterScope = remember {
                object : TransformedContainerPainterScope {
                    override val DrawScope.scrollProgress: TransformingLazyColumnItemScrollProgress
                        get() = TransformingLazyColumnItemScrollProgress(0.3f, 0.7f)

                    override val DrawScope.itemHeight: Float
                        get() = customHeightPx
                }
            }
            val painter =
                remember(spec, painterScope) {
                    with(spec) {
                        with(painterScope) {
                            createTransformedContainerPainter(
                                painter = ColorPainter(Color.Blue),
                                shape = RectangleShape,
                                border = BorderStroke(borderWidthDp, Color.Red),
                            )
                        }
                    }
                }
            Box(
                Modifier.requiredSize(boxSizeDp).background(Color.Black).testTag("box").drawBehind {
                    with(painter) { draw(size) }
                }
            )
        }
        val y20Px = with(rule.density) { 20.dp.roundToPx() }
        val y40Px = with(rule.density) { 40.dp.roundToPx() }
        val y50Px = with(rule.density) { 50.dp.roundToPx() }
        val y60Px = with(rule.density) { 60.dp.roundToPx() }
        val y65Px = with(rule.density) { 65.dp.roundToPx() }
        val y70Px = with(rule.density) { 70.dp.roundToPx() }
        val borderPx = with(rule.density) { borderWidthDp.roundToPx() }.coerceAtLeast(2)

        // Verify initial 40dp clip height, red borders, blue fill, and clipped black area
        val initialPixels = rule.onNodeWithTag("box").captureToImage().toPixelMap()
        val centerX = initialPixels.width / 2
        val topBorderWindow = 0 until (borderPx / 2).coerceAtLeast(1)
        assertWithMessage(
                "Expected red top border in y=$topBorderWindow, sampled=" +
                    topBorderWindow.map { y -> y to initialPixels[centerX, y] }
            )
            .that(
                topBorderWindow.any { y ->
                    val pixel = initialPixels[centerX, y]
                    pixel.red > 0.8f && pixel.blue < 0.2f
                }
            )
            .isTrue()
        val insideInitialPixel = initialPixels[centerX, y20Px]
        assertThat(insideInitialPixel.blue).isGreaterThan(0.8f)
        assertThat(insideInitialPixel.red).isLessThan(0.2f)
        val initialBottomWindow = ((y40Px - borderPx).coerceAtLeast(0)..y40Px)
        assertWithMessage(
                "Expected red initial bottom border in y=$initialBottomWindow, sampled=" +
                    initialBottomWindow.map { y -> y to initialPixels[centerX, y] }
            )
            .that(
                initialBottomWindow.any { y ->
                    val pixel = initialPixels[centerX, y]
                    pixel.red > 0.8f && pixel.blue < 0.2f
                }
            )
            .isTrue()
        for (yBelow in listOf(y50Px, y65Px)) {
            val belowPixel = initialPixels[centerX, yBelow]
            assertWithMessage("y=$yBelow red").that(belowPixel.red).isLessThan(0.1f)
            assertWithMessage("y=$yBelow green").that(belowPixel.green).isLessThan(0.1f)
            assertWithMessage("y=$yBelow blue").that(belowPixel.blue).isLessThan(0.1f)
        }

        // Expand custom height to 60dp and verify updated fill, bottom border, and clip
        rule.runOnIdle { customHeightPx = expandedHeightPx }
        val updatedPixels = rule.onNodeWithTag("box").captureToImage().toPixelMap()
        val insideUpdatedPixel = updatedPixels[centerX, y50Px]
        assertThat(insideUpdatedPixel.blue).isGreaterThan(0.8f)
        assertThat(insideUpdatedPixel.red).isLessThan(0.2f)
        val updatedBottomWindow = ((y60Px - borderPx).coerceAtLeast(0)..y60Px)
        assertWithMessage(
                "Expected red updated bottom border in y=$updatedBottomWindow, sampled=" +
                    updatedBottomWindow.map { y -> y to updatedPixels[centerX, y] }
            )
            .that(
                updatedBottomWindow.any { y ->
                    val pixel = updatedPixels[centerX, y]
                    pixel.red > 0.8f && pixel.blue < 0.2f
                }
            )
            .isTrue()
        val stillClippedPixel = updatedPixels[centerX, y70Px]
        assertThat(stillClippedPixel.red).isLessThan(0.1f)
        assertThat(stillClippedPixel.green).isLessThan(0.1f)
        assertThat(stillClippedPixel.blue).isLessThan(0.1f)
    }
}
