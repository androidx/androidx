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

package androidx.xr.glimmer

import android.os.Build
import androidx.compose.foundation.ScrollIndicatorState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.MediumTest
import androidx.test.filters.SdkSuppress
import androidx.xr.glimmer.testutils.captureToImage
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@MediumTest
@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = Build.VERSION_CODES.TIRAMISU)
class ScrimTest {

    @get:Rule val rule = createComposeRule()

    @Test
    fun edgeScrim_paddingValues_absoluteLeft_inRtl_staysOnLeftEdge() {
        rule.setGlimmerThemeContent(density = Density(1f)) {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                Box(
                    Modifier.testTag(ScrimTag)
                        .size(100.dp)
                        .background(Color.Black)
                        .edgeScrim { PaddingValues.Absolute(left = 40.dp) }
                        .background(Color.White)
                )
            }
        }

        val pixels = rule.onNodeWithTag(ScrimTag).captureToImage().toPixelMap()
        assertThat(pixels[0, 50].red).isLessThan(0.1f)
        assertThat(pixels[20, 50].red).isGreaterThan(0.2f)
        assertThat(pixels[20, 50].red).isLessThan(0.8f)
        assertThat(pixels[50, 50]).isEqualTo(Color.White)
        assertThat(pixels[99, 50]).isEqualTo(Color.White)
    }

    @Test
    fun edgeScrim_paddingValues_dynamicLtrToRtl_swapsEdges() {
        var layoutDirection by mutableStateOf(LayoutDirection.Ltr)
        rule.setGlimmerThemeContent(density = Density(1f)) {
            CompositionLocalProvider(LocalLayoutDirection provides layoutDirection) {
                Box(
                    Modifier.testTag(ScrimTag)
                        .size(100.dp)
                        .background(Color.Black)
                        .edgeScrim { PaddingValues(start = 40.dp) }
                        .background(Color.White)
                )
            }
        }

        val ltrPixels = rule.onNodeWithTag(ScrimTag).captureToImage().toPixelMap()
        assertThat(ltrPixels[0, 50].red).isLessThan(0.1f)
        assertThat(ltrPixels[99, 50]).isEqualTo(Color.White)

        rule.runOnIdle { layoutDirection = LayoutDirection.Rtl }
        rule.waitForIdle()

        val rtlPixels = rule.onNodeWithTag(ScrimTag).captureToImage().toPixelMap()
        assertThat(rtlPixels[0, 50]).isEqualTo(Color.White)
        assertThat(rtlPixels[99, 50].red).isLessThan(0.1f)
    }

    @Test
    fun edgeScrim_scrollIndicatorState_horizontal_atStart_inRtl_drawsOnLeftEdgeAndFadesInward() {
        val state =
            object : ScrollIndicatorState {
                override val scrollOffset: Int = 0
                override val contentSize: Int = 200
                override val viewportSize: Int = 100
            }
        rule.setGlimmerThemeContent(density = Density(1f)) {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                Box(
                    Modifier.testTag(ScrimTag)
                        .size(100.dp)
                        .background(Color.Black)
                        .edgeScrim(
                            state = state,
                            maxScrimSize = 40.dp,
                            orientation = Orientation.Horizontal,
                        )
                        .background(Color.White)
                )
            }
        }

        val pixels = rule.onNodeWithTag(ScrimTag).captureToImage().toPixelMap()
        assertThat(pixels[0, 50].red).isLessThan(0.1f)
        assertThat(pixels[20, 50].red).isGreaterThan(0.2f)
        assertThat(pixels[20, 50].red).isLessThan(0.8f)
        assertThat(pixels[50, 50]).isEqualTo(Color.White)
        assertThat(pixels[99, 50]).isEqualTo(Color.White)
    }

    @Test
    fun edgeScrim_scrollIndicatorState_horizontal_dynamicLtrToRtl_swapsEdges() {
        val state =
            object : ScrollIndicatorState {
                override val scrollOffset: Int = 100
                override val contentSize: Int = 200
                override val viewportSize: Int = 100
            }
        var layoutDirection by mutableStateOf(LayoutDirection.Ltr)
        rule.setGlimmerThemeContent(density = Density(1f)) {
            CompositionLocalProvider(LocalLayoutDirection provides layoutDirection) {
                Box(
                    Modifier.testTag(ScrimTag)
                        .size(100.dp)
                        .background(Color.Black)
                        .edgeScrim(
                            state = state,
                            maxScrimSize = 40.dp,
                            orientation = Orientation.Horizontal,
                        )
                        .background(Color.White)
                )
            }
        }

        val ltrPixels = rule.onNodeWithTag(ScrimTag).captureToImage().toPixelMap()
        assertThat(ltrPixels[0, 50].red).isLessThan(0.1f)
        assertThat(ltrPixels[99, 50]).isEqualTo(Color.White)

        rule.runOnIdle { layoutDirection = LayoutDirection.Rtl }
        rule.waitForIdle()

        val rtlPixels = rule.onNodeWithTag(ScrimTag).captureToImage().toPixelMap()
        assertThat(rtlPixels[0, 50]).isEqualTo(Color.White)
        assertThat(rtlPixels[99, 50].red).isLessThan(0.1f)
    }
}

private const val ScrimTag = "scrim"
