/*
 * Copyright 2019 The Android Open Source Project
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

import android.os.Build
import androidx.benchmark.BlackHole
import androidx.benchmark.junit4.BenchmarkRule
import androidx.benchmark.junit4.measureRepeated
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.colorspace.ColorSpace
import androidx.compose.ui.graphics.colorspace.ColorSpaces
import androidx.compose.ui.graphics.fromColorLong
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toColorLong
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import androidx.test.filters.SdkSuppress
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@LargeTest
@RunWith(AndroidJUnit4::class)
class ColorBenchmark {
    @get:Rule val benchmarkRule = BenchmarkRule()

    @Test
    fun colorLerp() {
        benchmarkRule.measureRepeated {
            for (i in 0..500) {
                lerp(Color.Red, Color.Green, i / 500.0f)
            }
        }
    }

    @Test
    fun wideColorLerp() {
        val start = Color(1.0f, 0.0f, 0.0f, 1.0f, ColorSpaces.DisplayP3)
        val end = Color(0.0f, 1.0f, 0.0f, 1.0f, ColorSpaces.DisplayP3)
        benchmarkRule.measureRepeated {
            for (i in 0..500) {
                lerp(start, end, i / 500.0f)
            }
        }
    }

    @Test
    fun toColorLong() {
        val colors = createPackedColors()
        benchmarkRule.measureRepeated {
            var acc = 0L
            for (i in 0 until CallsPerMeasurement) {
                acc = acc xor Color(colors[i and ColorMask].toULong()).toColorLong()
            }
            BlackHole.consume(acc)
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    fun toColorLongBt2020Hlg() {
        val colors = createPackedColors(ColorSpaces.Bt2020Hlg)
        benchmarkRule.measureRepeated {
            var acc = 0L
            for (i in 0 until CallsPerMeasurement) {
                acc = acc xor Color(colors[i and ColorMask].toULong()).toColorLong()
            }
            BlackHole.consume(acc)
        }
    }

    @Test
    fun fromColorLong() {
        val colorLongs =
            createPackedColors().also { colors ->
                for (i in colors.indices) {
                    colors[i] = Color(colors[i].toULong()).toColorLong()
                }
            }
        benchmarkRule.measureRepeated {
            var acc = 0L
            for (i in 0 until CallsPerMeasurement) {
                acc = acc xor Color.fromColorLong(colorLongs[i and ColorMask]).value.toLong()
            }
            BlackHole.consume(acc)
        }
    }

    @Test
    fun paintColor() {
        val colors = createPackedColors()
        val paint = Paint()
        benchmarkRule.measureRepeated {
            for (i in 0 until CallsPerMeasurement) {
                paint.color = Color(colors[i and ColorMask].toULong())
            }
        }
    }

    private fun createPackedColors(colorSpace: ColorSpace = ColorSpaces.Srgb): LongArray =
        LongArray(ColorCount) { i ->
            val fraction = i.toFloat() / ColorMask
            Color(fraction, 1f - fraction, 0.5f, 0.9f, colorSpace).value.toLong()
        }

    private companion object {
        const val ColorCount = 16
        const val ColorMask = ColorCount - 1
        const val CallsPerMeasurement = 100
    }
}
