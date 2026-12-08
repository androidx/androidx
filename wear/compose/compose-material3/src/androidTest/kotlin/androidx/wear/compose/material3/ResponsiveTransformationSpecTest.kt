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

import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.filters.MediumTest
import androidx.wear.compose.foundation.LocalReduceMotion
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnItemScrollProgress
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnState
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.lazy.ResponsiveTransformationSpec
import androidx.wear.compose.material3.lazy.ResponsiveTransformationSpec.Companion.NoOpTransformationSpec
import androidx.wear.compose.material3.lazy.ResponsiveTransformationSpecImpl
import androidx.wear.compose.material3.lazy.TransformationSpec
import androidx.wear.compose.material3.lazy.TransformationVariableSpec
import androidx.wear.compose.material3.lazy.rememberTransformationSpec
import androidx.wear.compose.material3.lazy.transformedHeight
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4

@MediumTest
@RunWith(JUnit4::class)
class ResponsiveTransformationSpecTest {
    @get:Rule val rule = createComposeRule()

    @Test
    fun remember_responsive_with_default_specs() {
        lateinit var spec: TransformationSpec
        rule.setContent { spec = rememberTransformationSpec() }
        @Suppress("UNUSED_VARIABLE") val readBack = spec
    }

    @Test
    fun responsive_transformation_spec_has_correct_values() {
        lateinit var spec: TransformationSpec
        rule.setContent { spec = rememberTransformationSpec() }

        // Anchor item should have original height.
        assertThat(
                spec.getTransformedHeight(
                    140,
                    TransformingLazyColumnItemScrollProgress(
                        topOffsetFraction = 0.418502f,
                        bottomOffsetFraction = 0.726872f,
                    ),
                )
            )
            .isEqualTo(140)

        // Item close to the edge should be scaled down.
        assertThat(
                spec.getTransformedHeight(
                    140,
                    TransformingLazyColumnItemScrollProgress(
                        topOffsetFraction = 0.918502f,
                        bottomOffsetFraction = 1.226872f,
                    ),
                )
            )
            .isNotEqualTo(140)

        // Offscreen item should be scaled down.
        assertThat(
                spec.getTransformedHeight(
                    140,
                    TransformingLazyColumnItemScrollProgress(
                        topOffsetFraction = 1.118502f,
                        bottomOffsetFraction = 1.426872f,
                    ),
                )
            )
            .isNotEqualTo(140)
    }

    @Test
    fun remember_responsive_with_reduced_motion() {
        lateinit var spec: TransformationSpec
        rule.setContent {
            CompositionLocalProvider(LocalReduceMotion provides true) {
                spec = rememberTransformationSpec()
            }
        }
        assertThat(spec).isEqualTo(NoOpTransformationSpec)
    }

    @Test
    fun negativeSpacingAndBigScalingWorks() {
        val tlcSpec =
            ResponsiveTransformationSpec.smallScreen(scale = TransformationVariableSpec(0.4f))
        var state: TransformingLazyColumnState? = null
        rule.setContent {
            state = rememberTransformingLazyColumnState(initialAnchorItemIndex = 50_000)
            TransformingLazyColumn(
                Modifier.size(200.dp),
                state = state,
                verticalArrangement = Arrangement.spacedBy((-10).dp),
            ) {
                items(100_000) { Box(Modifier.size(20.dp).transformedHeight(this, tlcSpec)) }
            }
        }

        rule.waitForIdle()
        assertThat(state!!.layoutInfo.visibleItems.size).isLessThan(100)
    }

    @Test
    fun remember_responsive_vararg_reuses_instance_across_recompositions() {
        var recomposeTrigger by mutableIntStateOf(0)
        var smallScreenSize by mutableStateOf(192.dp)
        var compositionCount = 0
        lateinit var spec: TransformationSpec

        rule.setContent {
            val baseConfig = LocalConfiguration.current
            val config =
                remember(baseConfig) { Configuration(baseConfig).apply { screenWidthDp = 210 } }
            CompositionLocalProvider(LocalConfiguration provides config) {
                compositionCount += if (recomposeTrigger >= 0) 1 else 0
                spec =
                    rememberTransformationSpec(
                        ResponsiveTransformationSpec.smallScreen(screenSize = smallScreenSize),
                        ResponsiveTransformationSpec.largeScreen(),
                    )
            }
        }

        val firstSpec = rule.runOnIdle {
            assertThat(compositionCount).isEqualTo(1)
            spec
        }

        rule.runOnIdle { recomposeTrigger++ }

        rule.runOnIdle {
            assertThat(compositionCount).isEqualTo(2)
            assertThat(spec).isSameInstanceAs(firstSpec)
        }

        rule.runOnIdle { smallScreenSize = 200.dp }

        rule.runOnIdle {
            assertThat(compositionCount).isEqualTo(3)
            assertThat(spec).isNotSameInstanceAs(firstSpec)
            assertThat((spec as ResponsiveTransformationSpecImpl).minElementHeightFraction)
                .isNotEqualTo(
                    (firstSpec as ResponsiveTransformationSpecImpl).minElementHeightFraction
                )
        }
    }
}
