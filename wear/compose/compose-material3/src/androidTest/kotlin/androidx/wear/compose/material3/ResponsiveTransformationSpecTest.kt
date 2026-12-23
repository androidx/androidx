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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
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

        // Verify initial composition and capture initial spec instance
        val firstSpec = rule.runOnIdle {
            assertThat(compositionCount).isEqualTo(1)
            spec
        }

        // Trigger recomposition with unchanged inputs and verify spec instance is reused
        rule.runOnIdle { recomposeTrigger++ }
        rule.runOnIdle {
            assertThat(compositionCount).isEqualTo(2)
            assertThat(spec).isSameInstanceAs(firstSpec)
        }

        // Update smallScreenSize and verify a new spec instance is created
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

    @Test
    fun transformedHeight_recompositionWithUnchangedSpec_doesNotRemeasureParent() {
        var label by mutableStateOf("first")
        var itemCompositions = 0
        var parentMeasures = 0
        rule.setContent {
            val spec = rememberTransformationSpec()
            TransformingLazyColumn(
                modifier =
                    Modifier.size(200.dp).layout { measurable, constraints ->
                        parentMeasures++
                        val p = measurable.measure(constraints)
                        layout(p.width, p.height) { p.place(0, 0) }
                    },
                verticalArrangement = Arrangement.Top,
            ) {
                item {
                    itemCompositions++
                    Box(Modifier.fillMaxWidth().height(80.dp).transformedHeight(this, spec)) {
                        BasicText(label)
                    }
                }
                item { Box(Modifier.fillMaxWidth().height(80.dp)) }
            }
        }
        var initialCompositions = 0
        rule.runOnIdle {
            assertThat(itemCompositions).isGreaterThan(0)
            initialCompositions = itemCompositions
            parentMeasures = 0
        }

        label = "second"

        rule.runOnIdle {
            assertThat(itemCompositions).isGreaterThan(initialCompositions)
            assertThat(parentMeasures).isEqualTo(0)
        }
    }

    @Test
    fun transformedHeight_recompositionWithNoOpSpec_doesNotRemeasureParent() {
        var label by mutableStateOf("first")
        var itemCompositions = 0
        var parentMeasures = 0
        rule.setContent {
            CompositionLocalProvider(LocalReduceMotion provides false) {
                TransformingLazyColumn(
                    modifier =
                        Modifier.size(200.dp).layout { measurable, constraints ->
                            parentMeasures++
                            val p = measurable.measure(constraints)
                            layout(p.width, p.height) { p.place(0, 0) }
                        },
                    verticalArrangement = Arrangement.Top,
                ) {
                    item {
                        itemCompositions++
                        Box(
                            Modifier.fillMaxWidth()
                                .height(80.dp)
                                .transformedHeight(this, NoOpTransformationSpec)
                        ) {
                            BasicText(label)
                        }
                    }
                    item { Box(Modifier.fillMaxWidth().height(80.dp)) }
                }
            }
        }
        var initialCompositions = 0
        rule.runOnIdle {
            assertThat(itemCompositions).isGreaterThan(0)
            initialCompositions = itemCompositions
            parentMeasures = 0
        }

        label = "second"

        rule.runOnIdle {
            assertThat(itemCompositions).isGreaterThan(initialCompositions)
            assertThat(parentMeasures).isEqualTo(0)
        }
    }

    @Test
    fun transformedHeight_noOpSpecOuterModifier_overridesInnerTransformedHeight() {
        lateinit var state: TransformingLazyColumnState

        rule.setContent {
            state = rememberTransformingLazyColumnState()
            CompositionLocalProvider(LocalReduceMotion provides false) {
                TransformingLazyColumn(
                    state = state,
                    modifier = Modifier.size(200.dp),
                    verticalArrangement = Arrangement.Top,
                ) {
                    item {
                        Box(
                            Modifier.fillMaxWidth()
                                .height(80.dp)
                                .transformedHeight(this, NoOpTransformationSpec)
                                .transformedHeight { measuredHeight, _ -> measuredHeight - 20 }
                        )
                    }
                }
            }
        }

        rule.runOnIdle {
            val item = state.layoutInfo.visibleItems[0]
            assertThat(item.transformedHeight).isEqualTo(item.measuredHeight)
        }
    }

    @Test
    fun transformedHeight_equality_forLibraryAndCustomSpecs() {
        val customSpec = object : TransformationSpec by NoOpTransformationSpec {}
        lateinit var responsive1: Modifier
        lateinit var responsive2: Modifier
        lateinit var noOp1: Modifier
        lateinit var noOp2: Modifier
        lateinit var custom1: Modifier
        lateinit var custom2: Modifier

        rule.setContent {
            CompositionLocalProvider(LocalReduceMotion provides false) {
                val spec = rememberTransformationSpec()
                TransformingLazyColumn(modifier = Modifier.size(200.dp)) {
                    item {
                        responsive1 = Modifier.transformedHeight(this, spec)
                        responsive2 = Modifier.transformedHeight(this, spec)
                        noOp1 = Modifier.transformedHeight(this, NoOpTransformationSpec)
                        noOp2 = Modifier.transformedHeight(this, NoOpTransformationSpec)
                        custom1 = Modifier.transformedHeight(this, customSpec)
                        custom2 = Modifier.transformedHeight(this, customSpec)
                        Box(responsive1.size(50.dp))
                    }
                }
            }
        }

        rule.runOnIdle {
            assertThat(responsive1).isEqualTo(responsive2)
            assertThat(responsive1.hashCode()).isEqualTo(responsive2.hashCode())
            assertThat(noOp1).isEqualTo(noOp2)
            assertThat(noOp1.hashCode()).isEqualTo(noOp2.hashCode())
            assertThat(responsive1).isNotEqualTo(noOp1)
            // Custom specs allocate a new function reference on each call.
            assertThat(custom1).isNotEqualTo(custom2)
        }
    }

    @Test
    fun transformedHeight_librarySpec_skipsItemRecomposition() {
        var trigger by mutableIntStateOf(0)
        var seenResponsive = -1
        var seenNoOp = -1
        val responsiveCompositions = IntArray(1)
        val noOpCompositions = IntArray(1)
        rule.setContent {
            CompositionLocalProvider(LocalReduceMotion provides false) {
                val spec = rememberTransformationSpec()
                // Reduce motion is off, so the NoOp item exercises the Material 3 NoOp provider
                // path.
                TransformingLazyColumn(modifier = Modifier.size(200.dp)) {
                    item(key = "responsive") {
                        seenResponsive = trigger
                        CountingBox(
                            compositionCount = responsiveCompositions,
                            modifier = Modifier.transformedHeight(this, spec),
                        )
                    }
                    item(key = "noOp") {
                        seenNoOp = trigger
                        CountingBox(
                            compositionCount = noOpCompositions,
                            modifier = Modifier.transformedHeight(this, NoOpTransformationSpec),
                        )
                    }
                }
            }
        }

        // Verify initial compositions, record counts, and trigger parent recomposition
        var initialResponsive = 0
        var initialNoOp = 0
        rule.runOnIdle {
            assertThat(responsiveCompositions[0]).isGreaterThan(0)
            assertThat(noOpCompositions[0]).isGreaterThan(0)
            initialResponsive = responsiveCompositions[0]
            initialNoOp = noOpCompositions[0]

            trigger++
        }

        // Verify updated trigger is observed while skipping CountingBox recomposition
        rule.runOnIdle {
            assertThat(seenResponsive).isEqualTo(1)
            assertThat(seenNoOp).isEqualTo(1)
            assertThat(responsiveCompositions[0]).isEqualTo(initialResponsive)
            assertThat(noOpCompositions[0]).isEqualTo(initialNoOp)
        }
    }

    @Test
    fun rememberTransformationSpec_usesScreenWidthDpNotScreenHeightDp() {
        var screenWidthDp by mutableIntStateOf(192)
        var screenHeightDp by mutableIntStateOf(240)
        lateinit var spec: TransformationSpec
        rule.setContent {
            val baseConfig = LocalConfiguration.current
            val config =
                remember(baseConfig, screenWidthDp, screenHeightDp) {
                    Configuration(baseConfig).apply {
                        this.screenWidthDp = screenWidthDp
                        this.screenHeightDp = screenHeightDp
                    }
                }
            CompositionLocalProvider(
                LocalConfiguration provides config,
                LocalReduceMotion provides false,
            ) {
                spec = rememberTransformationSpec()
            }
        }

        // Verify initial small-screen spec for screenWidthDp = 192 and change only
        // screenHeightDp
        lateinit var initialSpec: TransformationSpec
        rule.runOnIdle {
            initialSpec = spec
            assertThat((spec as ResponsiveTransformationSpecImpl).screenSize).isEqualTo(192.dp)
            assertThat((spec as ResponsiveTransformationSpecImpl).minElementHeightFraction)
                .isEqualTo(
                    (ResponsiveTransformationSpec.smallScreen() as ResponsiveTransformationSpecImpl)
                        .minElementHeightFraction
                )

            // Changing only screenHeightDp must not change the resolved spec.
            screenHeightDp = 280
        }

        // Verify spec is unchanged after height change, then swap width and height
        rule.runOnIdle {
            assertThat(spec).isSameInstanceAs(initialSpec)
            assertThat((spec as ResponsiveTransformationSpecImpl).screenSize).isEqualTo(192.dp)

            // Swapping width & height (240 x 192) must follow screenWidthDp = 240.dp.
            screenWidthDp = 240
            screenHeightDp = 192
        }

        // Verify spec updates to large-screen spec matching screenWidthDp = 240.dp
        rule.runOnIdle {
            assertThat((spec as ResponsiveTransformationSpecImpl).screenSize).isEqualTo(240.dp)
            assertThat((spec as ResponsiveTransformationSpecImpl).minElementHeightFraction)
                .isEqualTo(
                    (ResponsiveTransformationSpec.largeScreen() as ResponsiveTransformationSpecImpl)
                        .minElementHeightFraction
                )
        }
    }
}

@Composable
private fun CountingBox(compositionCount: IntArray, modifier: Modifier = Modifier) {
    compositionCount[0]++
    Box(modifier.size(50.dp))
}
