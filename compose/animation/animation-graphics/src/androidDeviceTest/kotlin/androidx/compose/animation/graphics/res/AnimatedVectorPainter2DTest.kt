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

package androidx.compose.animation.graphics.res

import androidx.compose.animation.graphics.ExperimentalAnimationGraphicsApi
import androidx.compose.animation.graphics.test.R
import androidx.compose.animation.graphics.vector.AnimatedImageVector
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.vector.VectorConfig
import androidx.compose.ui.graphics.vector.VectorProperty
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** End-to-end test for an `<animated-vector>` using `android:pathData`. */
@OptIn(ExperimentalAnimationGraphicsApi::class)
@LargeTest
@RunWith(AndroidJUnit4::class)
class AnimatedVectorPainter2DTest {

    @get:Rule val rule = createComposeRule()

    @Test
    fun pathAnimation_drivesTranslateXAndY() {
        val isAtEnd = mutableStateOf(false)
        var config: VectorConfig? = null
        rule.setContent {
            val avd = AnimatedImageVector.animatedVectorResource(R.drawable.avd_path_2d)
            rememberAnimatedVectorPainter(animatedImageVector = avd, atEnd = isAtEnd.value) { _, map
                ->
                assertThat(map).containsKey("dot")
                config = map["dot"]
            }
        }
        // Path is "L30,40 L70,60 L100,100".
        rule.runOnIdle {
            assertThat(config!!.getOrDefault(VectorProperty.TranslateX, Float.NaN)).isEqualTo(0f)
            assertThat(config!!.getOrDefault(VectorProperty.TranslateY, Float.NaN)).isEqualTo(0f)
        }
        rule.mainClock.autoAdvance = false
        rule.runOnUiThread { isAtEnd.value = true }
        rule.mainClock.advanceTimeBy(200)
        rule.runOnUiThread {
            val x = config!!.getOrDefault(VectorProperty.TranslateX, Float.NaN)
            val y = config!!.getOrDefault(VectorProperty.TranslateY, Float.NaN)
            assertThat(x).isGreaterThan(0f)
            assertThat(x).isLessThan(100f)
            val expectedY =
                when {
                    x < 30f -> x * 40f / 30f
                    x < 70f -> 40f + (x - 30f) * 20f / 40f
                    else -> 60f + (x - 70f) * 40f / 30f
                }
            assertThat(y).isWithin(0.01f).of(expectedY)
        }
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        rule.runOnIdle {
            assertThat(config!!.getOrDefault(VectorProperty.TranslateX, Float.NaN)).isEqualTo(100f)
            assertThat(config!!.getOrDefault(VectorProperty.TranslateY, Float.NaN)).isEqualTo(100f)
        }
        rule.runOnIdle { isAtEnd.value = false }
        rule.waitForIdle()
        rule.runOnIdle {
            assertThat(config!!.getOrDefault(VectorProperty.TranslateX, Float.NaN)).isEqualTo(0f)
            assertThat(config!!.getOrDefault(VectorProperty.TranslateY, Float.NaN)).isEqualTo(0f)
        }
    }
}
