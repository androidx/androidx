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

package androidx.wear.compose.remote.material3

import androidx.compose.remote.creation.compose.capture.LocalRemoteLayoutDirection
import androidx.compose.remote.creation.compose.layout.RemoteComposable
import androidx.compose.remote.creation.compose.layout.RemoteLayoutDirection
import androidx.compose.remote.creation.compose.modifier.RemoteModifier
import androidx.compose.remote.creation.compose.modifier.size
import androidx.compose.remote.creation.compose.state.RemoteColor
import androidx.compose.remote.creation.compose.state.rdp
import androidx.compose.remote.creation.compose.state.rf
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@Config(sdk = [35], qualifiers = "w1000dp-h500dp")
@RunWith(RobolectricTestRunner::class)
class RemoteSliderTest {

    @get:Rule val painterRule = DocumentPainterRule()

    @Test
    fun defaultValues() {
        assertThat(RemoteSliderDefaults.Height.constantValue).isWithin(0.001f).of(52f)
        assertThat(RemoteSliderDefaults.ControlSize.constantValue).isWithin(0.001f).of(48f)
        assertThat(RemoteSliderDefaults.BarHeight.constantValue).isWithin(0.001f).of(12f)
        assertThat(RemoteSliderDefaults.SelectedBarHeight.constantValue).isWithin(0.001f).of(12f)
        assertThat(RemoteSliderDefaults.UnselectedBarHeight.constantValue).isWithin(0.001f).of(4f)
        assertThat(RemoteSliderDefaults.BarSeparatorRadius.constantValue).isWithin(0.001f).of(2f)
        assertThat(RemoteSliderDefaults.SegmentBarPadding.constantValue).isWithin(0.001f).of(4f)
        assertThat(RemoteSliderDefaults.IconSize.constantValue).isWithin(0.001f).of(24f)
        assertThat(RemoteSliderDefaults.MaxSegmentSteps).isEqualTo(8)
    }

    @Test
    fun sliderColors_copy() {
        val original =
            RemoteSliderColors(
                containerColor = RemoteColor.DarkGray,
                buttonIconColor = RemoteColor.White,
                selectedBarColor = RemoteColor.Blue,
                unselectedBarColor = RemoteColor.LightGray,
                selectedBarSeparatorColor = RemoteColor.Black,
                unselectedBarSeparatorColor = RemoteColor.Gray,
                disabledContainerColor = RemoteColor.Black,
                disabledButtonIconColor = RemoteColor.DarkGray,
                disabledSelectedBarColor = RemoteColor.Gray,
                disabledUnselectedBarColor = RemoteColor.DarkGray,
                disabledSelectedBarSeparatorColor = RemoteColor.Black,
                disabledUnselectedBarSeparatorColor = RemoteColor.DarkGray,
            )

        val newSelectedBarColor = RemoteColor.Green
        val copy = original.copy(selectedBarColor = newSelectedBarColor)

        assertThat(copy.selectedBarColor).isEqualTo(newSelectedBarColor)
        assertThat(copy.containerColor).isEqualTo(original.containerColor)
        assertThat(copy.buttonIconColor).isEqualTo(original.buttonIconColor)
        assertThat(copy.unselectedBarColor).isEqualTo(original.unselectedBarColor)
        assertThat(copy.selectedBarSeparatorColor).isEqualTo(original.selectedBarSeparatorColor)
        assertThat(copy.unselectedBarSeparatorColor).isEqualTo(original.unselectedBarSeparatorColor)
    }

    @Test
    fun sliderColors_equalsAndHashCode() {
        val colors1 =
            RemoteSliderColors(
                containerColor = RemoteColor.DarkGray,
                buttonIconColor = RemoteColor.White,
                selectedBarColor = RemoteColor.Blue,
                unselectedBarColor = RemoteColor.LightGray,
                selectedBarSeparatorColor = RemoteColor.Black,
                unselectedBarSeparatorColor = RemoteColor.Gray,
                disabledContainerColor = RemoteColor.Black,
                disabledButtonIconColor = RemoteColor.DarkGray,
                disabledSelectedBarColor = RemoteColor.Gray,
                disabledUnselectedBarColor = RemoteColor.DarkGray,
                disabledSelectedBarSeparatorColor = RemoteColor.Black,
                disabledUnselectedBarSeparatorColor = RemoteColor.DarkGray,
            )
        val colors2 = colors1.copy()
        val colors3 = colors1.copy(selectedBarColor = RemoteColor.Red)

        assertThat(colors2).isEqualTo(colors1)
        assertThat(colors2.hashCode()).isEqualTo(colors1.hashCode())
        assertThat(colors3).isNotEqualTo(colors1)
    }

    @Test
    fun slider_rtl_flipsSelectedBarToRight() {
        val ltrPainter = painterRule.paintDocument { TestSlider() }
        val ltrSelectedXs = ltrPainter.pixelsWhere(::isSelectedBar).map { it % ltrPainter.width }
        val ltrUnselectedXs =
            ltrPainter.pixelsWhere(::isUnselectedBar).map { it % ltrPainter.width }
        assertThat(ltrSelectedXs).isNotEmpty()
        assertThat(ltrUnselectedXs).isNotEmpty()
        assertThat(ltrSelectedXs.average()).isLessThan(ltrUnselectedXs.average())

        val rtlPainter = painterRule.paintDocument {
            CompositionLocalProvider(
                LocalRemoteLayoutDirection provides RemoteLayoutDirection.Rtl
            ) {
                TestSlider()
            }
        }
        val rtlSelectedXs = rtlPainter.pixelsWhere(::isSelectedBar).map { it % rtlPainter.width }
        val rtlUnselectedXs =
            rtlPainter.pixelsWhere(::isUnselectedBar).map { it % rtlPainter.width }
        assertThat(rtlSelectedXs).isNotEmpty()
        assertThat(rtlUnselectedXs).isNotEmpty()
        assertThat(rtlSelectedXs.average()).isGreaterThan(rtlUnselectedXs.average())
    }

    @Composable
    @RemoteComposable
    private fun TestSlider() {
        RemoteSlider(
            value = 0.25f.rf,
            steps = 0,
            valueRange = 0f..1f,
            segmented = false,
            modifier = RemoteModifier.size(200.rdp, 52.rdp),
            colors =
                RemoteSliderDefaults.sliderColors(
                    containerColor = RemoteColor.Black,
                    selectedBarColor = RemoteColor.Red,
                    unselectedBarColor = RemoteColor.Blue,
                ),
            decreaseIcon = {},
            increaseIcon = {},
        )
    }

    private fun isSelectedBar(color: Color): Boolean =
        color.red > 0.9f && color.green < 0.1f && color.blue < 0.1f

    private fun isUnselectedBar(color: Color): Boolean =
        color.blue > 0.9f && color.red < 0.1f && color.green < 0.1f
}
