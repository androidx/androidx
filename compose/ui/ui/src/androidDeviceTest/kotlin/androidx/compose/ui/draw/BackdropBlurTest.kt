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

package androidx.compose.ui.draw

import android.os.Build
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.testutils.assertPixelColor
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.blur.BlurRadiusSpec
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.InspectableValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.ValueElement
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.MediumTest
import androidx.test.filters.SdkSuppress
import androidx.test.filters.SmallTest
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@MediumTest
@RunWith(AndroidJUnit4::class)
class BackdropBlurTest {
    @get:Rule val rule = createComposeRule()
    private val scenes = BackdropTestScenes(rule)

    @SmallTest
    @Test
    fun backdropBlurElement_equalityAndInspectorInfo() {
        val uniform = Modifier.backdropBlur(16.dp)
        val explicit = Modifier.backdropBlur(16.dp, 16.dp, BlurredEdgeTreatment.Rectangle)
        val asymmetric = Modifier.backdropBlur(16.dp, 8.dp, BlurredEdgeTreatment.Unbounded)

        assertThat(uniform).isEqualTo(explicit)
        assertThat(uniform.hashCode()).isEqualTo(explicit.hashCode())
        assertThat(asymmetric)
            .isNotEqualTo(Modifier.backdropBlur(12.dp, 8.dp, BlurredEdgeTreatment.Unbounded))
        assertThat(asymmetric)
            .isNotEqualTo(Modifier.backdropBlur(16.dp, 4.dp, BlurredEdgeTreatment.Unbounded))
        assertThat(asymmetric)
            .isNotEqualTo(Modifier.backdropBlur(16.dp, 8.dp, BlurredEdgeTreatment.Rectangle))

        val inspectable = asymmetric as InspectableValue
        assertThat(inspectable.nameFallback).isEqualTo("backdropBlur")
        assertThat(inspectable.inspectableElements.asIterable())
            .containsExactly(
                ValueElement("radiusX", 16.dp),
                ValueElement("radiusY", 8.dp),
                ValueElement("edgeTreatment", BlurredEdgeTreatment.Unbounded),
            )
    }

    @SmallTest
    @Test
    fun backdropBlurBlockElement_equalityAndInspectorInfo() {
        val backdropBlock: BackdropBlurScope.() -> Unit = {
            blurRadiusSpec = BlurRadiusSpec.uniform(16.dp)
        }
        val blurBlock: BlurScope.() -> Unit = { blurRadiusSpec = BlurRadiusSpec.uniform(16.dp) }
        val backdrop1 = Modifier.backdropBlur(backdropBlock)
        val backdrop2 = Modifier.backdropBlur(backdropBlock)
        val foreground = Modifier.blur(blurBlock)

        assertThat(backdrop1).isEqualTo(backdrop2)
        assertThat(backdrop1.hashCode()).isEqualTo(backdrop2.hashCode())
        assertThat(backdrop1).isNotEqualTo(foreground)

        val inspectable = backdrop1 as InspectableValue
        assertThat(inspectable.nameFallback).isEqualTo("backdropBlur")
        val prop = inspectable.inspectableElements.single()
        assertThat(prop.name).isEqualTo("block")
        assertThat(prop.value).isSameInstanceAs(backdropBlock)
    }

    @SmallTest
    @Test
    fun blurSpecElement_equalityAndInspectorInfo() {
        val spec = BlurRadiusSpec.uniform(16.dp)
        val treatment = BlurredEdgeTreatment.Unbounded
        val backdrop1 = Modifier.backdropBlur(spec, treatment)
        val backdrop2 = Modifier.backdropBlur(BlurRadiusSpec.uniform(16.dp), treatment)
        val foreground = Modifier.blur(spec, treatment, alpha = 0.75f)

        assertThat(backdrop1).isEqualTo(backdrop2)
        assertThat(backdrop1.hashCode()).isEqualTo(backdrop2.hashCode())
        assertThat(backdrop1).isNotEqualTo(foreground)
        assertThat(backdrop1)
            .isNotEqualTo(Modifier.backdropBlur(BlurRadiusSpec.uniform(8.dp), treatment))
        assertThat(backdrop1)
            .isNotEqualTo(Modifier.backdropBlur(spec, BlurredEdgeTreatment.Rectangle))
        assertThat(backdrop1)
            .isNotEqualTo(Modifier.backdropBlur(spec, treatment, grainIntensity = 0.5f))

        val backdropInspectable = backdrop1 as InspectableValue
        assertThat(backdropInspectable.nameFallback).isEqualTo("backdropBlur")
        assertThat(backdropInspectable.inspectableElements.asIterable())
            .containsExactly(
                ValueElement("blurRadiusSpec", spec),
                ValueElement("edgeTreatment", treatment),
                ValueElement("grainIntensity", 0f),
            )

        val blurInspectable = foreground as InspectableValue
        assertThat(blurInspectable.nameFallback).isEqualTo("blur")
        assertThat(blurInspectable.inspectableElements.asIterable())
            .containsExactly(
                ValueElement("blurRadiusSpec", spec),
                ValueElement("edgeTreatment", treatment),
                ValueElement("alpha", 0.75f),
                ValueElement("grainIntensity", 0f),
            )
    }

    @SmallTest
    @Test
    fun backdropBlur_andBlur_reportShapeSemanticsWhenClipped() {
        val rounded = RoundedCornerShape(16.dp)
        var treatment by mutableStateOf(BlurredEdgeTreatment(rounded))
        val spec = BlurRadiusSpec.uniform(12.dp)
        rule.setContent {
            Box(Modifier.size(40.dp).testTag("dp").backdropBlur(12.dp, treatment))
            Box(Modifier.size(40.dp).testTag("spec").backdropBlur(spec, treatment))
            Box(
                Modifier.size(40.dp).testTag("block").backdropBlur {
                    blurRadiusSpec = spec
                    edgeTreatment = treatment
                }
            )
            Box(Modifier.size(40.dp).testTag("blurSpec").blur(spec, treatment))
            Box(
                Modifier.size(40.dp).testTag("blurBlock").blur {
                    blurRadiusSpec = spec
                    edgeTreatment = treatment
                }
            )
        }
        val tags = listOf("dp", "spec", "block", "blurSpec", "blurBlock")
        for (tag in tags) {
            val config = rule.onNodeWithTag(tag).fetchSemanticsNode().config
            assertWithMessage("tag=$tag rounded")
                .that(config[SemanticsProperties.Shape])
                .isEqualTo(rounded)
        }

        rule.runOnIdle { treatment = BlurredEdgeTreatment.Unbounded }
        for (tag in tags) {
            val config = rule.onNodeWithTag(tag).fetchSemanticsNode().config
            assertWithMessage("tag=$tag unbounded")
                .that(SemanticsProperties.Shape in config)
                .isFalse()
        }

        rule.runOnIdle { treatment = BlurredEdgeTreatment.Rectangle }
        for (tag in tags) {
            val config = rule.onNodeWithTag(tag).fetchSemanticsNode().config
            assertWithMessage("tag=$tag rect")
                .that(config[SemanticsProperties.Shape])
                .isEqualTo(RectangleShape)
        }
    }

    @SmallTest
    @Test
    fun backdropBlurBlock_andBlurBlock_precededByGraphicsLayer_reportShapeSemantics() {
        var treatment by mutableStateOf(BlurredEdgeTreatment(CircleShape))
        rule.setContent {
            Box(
                Modifier.size(40.dp)
                    .testTag("backdropBlockWithLayer")
                    .graphicsLayer { alpha = 0.5f }
                    .backdropBlur {
                        blurRadiusSpec = BlurRadiusSpec.uniform(12.dp)
                        edgeTreatment = treatment
                    }
            )
            Box(
                Modifier.size(40.dp)
                    .testTag("blurBlockWithLayer")
                    .graphicsLayer { alpha = 0.5f }
                    .blur {
                        blurRadiusSpec = BlurRadiusSpec.uniform(12.dp)
                        edgeTreatment = treatment
                    }
            )
        }
        val tags = listOf("backdropBlockWithLayer", "blurBlockWithLayer")
        for (tag in tags) {
            val config = rule.onNodeWithTag(tag).fetchSemanticsNode().config
            assertWithMessage("tag=$tag circle")
                .that(config[SemanticsProperties.Shape])
                .isEqualTo(CircleShape)
        }

        rule.runOnIdle { treatment = BlurredEdgeTreatment.Unbounded }
        for (tag in tags) {
            val config = rule.onNodeWithTag(tag).fetchSemanticsNode().config
            assertWithMessage("tag=$tag unbounded")
                .that(SemanticsProperties.Shape in config)
                .isFalse()
        }
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.S)
    @Test
    fun backdropBlur_radiusNotPositive_unbounded_appliesNeitherBlurNorClip() {
        scenes.setContent {
            Block(modifier = SplitBackground)
            Block(
                50,
                15,
                100,
                30,
                modifier = Modifier.backdropBlur(0.dp, BlurredEdgeTreatment.Unbounded),
            ) {
                Block(90, 5, 20, 20, color = Color.Green)
            }
            Block(
                50,
                75,
                100,
                30,
                modifier = Modifier.backdropBlur((-4).dp, BlurredEdgeTreatment.Unbounded),
            ) {
                Block(90, 5, 20, 20, color = Color.Green)
            }
            Block(
                50,
                135,
                100,
                30,
                modifier =
                    Modifier.backdropBlur(Dp.Unspecified, 0.dp, BlurredEdgeTreatment.Unbounded),
            ) {
                Block(90, 5, 20, 20, color = Color.Green)
            }
        }
        val p = scenes.capture()
        for (y in listOf(30, 90, 150)) {
            p.assertSharpSplit(y, 99, 100)
            // Child extends from x=140 to x=160; Unbounded does not clip it at x=150.
            p.assertPixelColor(Color.Green, 145, y)
            p.assertPixelColor(Color.Green, 155, y)
        }
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.S)
    @Test
    fun backdropBlur_allOverloads_blurWhatIsBehind_andExcludeContentAndLaterSiblings() {
        val uniform16 = BlurRadiusSpec.uniform(16.dp)
        scenes.setContent {
            Block(modifier = SplitBackground)
            Block(50, 15, 100, 50, modifier = Modifier.backdropBlur(16.dp)) {
                Block(40, 15, 20, 20, color = Color.Green)
            }
            Block(60, 20, 10, 10, color = Color.Yellow)
            Block(50, 80, 100, 40, modifier = Modifier.backdropBlur(uniform16))
            Block(50, 140, 100, 40, modifier = Modifier.backdropBlur { blurRadiusSpec = uniform16 })
        }
        val p = scenes.capture()
        // Probe 2px on each side of the x=100 seam inside all three overload panels.
        for (y in listOf(22, 100, 160)) {
            p.assertMixedRedBlue(98, y)
            p.assertMixedRedBlue(102, y)
        }
        p.assertSharpSplit(5)
        // Own green child and later yellow sibling stay sharp and do not bleed into the backdrop.
        p.assertPixelColor(Color.Green, 100, 40)
        p.assertPixelColor(Color.Yellow, 65, 25)
        val greenBleed = maxOf(p[84, 40].green, p[116, 40].green, p[76, 25].green)
        assertWithMessage("Foreground green/yellow bled into backdrop: maxGreen=$greenBleed")
            .that(greenBleed)
            .isLessThan(0.02f)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.S)
    @Test
    fun backdropBlur_asymmetricRadii_blursOnlyAlongPositiveAxis() {
        var radiusX by mutableStateOf(16.dp)
        var radiusY by mutableStateOf(0.dp)
        val checkerboard = Modifier.drawBehind {
            drawRect(Color.Red, Offset(0f, 0f), Size(100f, 100f))
            drawRect(Color.Blue, Offset(100f, 0f), Size(100f, 100f))
            drawRect(Color.Blue, Offset(0f, 100f), Size(100f, 100f))
            drawRect(Color.Red, Offset(100f, 100f), Size(100f, 100f))
        }
        scenes.setContent {
            Block(modifier = checkerboard)
            Block(40, 40, 120, 120, modifier = Modifier.backdropBlur(radiusX, radiusY))
        }

        val horizontal = scenes.capture("horizontal blur")
        horizontal.assertMixedRedBlue(98, 60, "vertical seam left")
        horizontal.assertMixedRedBlue(102, 60, "vertical seam right")
        horizontal.assertColorNear(Color.Red, 60, 98, 0.01f)
        horizontal.assertColorNear(Color.Blue, 60, 102, 0.01f)

        rule.runOnIdle {
            radiusX = 0.dp
            radiusY = 16.dp
        }
        val vertical = scenes.capture("vertical blur")
        vertical.assertColorNear(Color.Red, 98, 60, 0.01f)
        vertical.assertColorNear(Color.Blue, 102, 60, 0.01f)
        vertical.assertMixedRedBlue(60, 98, "horizontal seam top")
        vertical.assertMixedRedBlue(60, 102, "horizontal seam bottom")

        // Mixed positive + negative/unspecified radii clamp the non-positive axis to 0 without
        // throwing and continue blurring along the positive axis.
        rule.runOnIdle {
            radiusX = 16.dp
            radiusY = (-4).dp
        }
        val negativeY = scenes.capture("horizontal blur with negative Y")
        negativeY.assertMixedRedBlue(98, 60, "vertical seam left with negative Y")
        negativeY.assertMixedRedBlue(102, 60, "vertical seam right with negative Y")
        negativeY.assertColorNear(Color.Red, 60, 98, 0.01f)
        negativeY.assertColorNear(Color.Blue, 60, 102, 0.01f)

        rule.runOnIdle {
            radiusX = 16.dp
            radiusY = Dp.Unspecified
        }
        val unspecifiedY = scenes.capture("horizontal blur with unspecified Y")
        unspecifiedY.assertMixedRedBlue(98, 60, "vertical seam left with unspecified Y")
        unspecifiedY.assertMixedRedBlue(102, 60, "vertical seam right with unspecified Y")
        unspecifiedY.assertColorNear(Color.Red, 60, 98, 0.01f)
        unspecifiedY.assertColorNear(Color.Blue, 60, 102, 0.01f)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.S)
    @Test
    fun backdropBlur_unspecifiedAndNegativeRadius_rectangle_clipsWithoutBlurring() {
        scenes.setContent {
            Block(modifier = SplitBackground)
            Block(50, 15, 100, 30, modifier = Modifier.backdropBlur(Dp.Unspecified)) {
                Block(90, 5, 20, 20, color = Color.Green)
            }
            Block(50, 75, 100, 30, modifier = Modifier.backdropBlur((-4).dp)) {
                Block(90, 5, 20, 20, color = Color.Green)
            }
            Block(50, 135, 100, 30, modifier = Modifier.backdropBlur(Dp.Unspecified, (-4).dp)) {
                Block(90, 5, 20, 20, color = Color.Green)
            }
        }
        val p = scenes.capture()
        for (y in listOf(30, 90, 150)) {
            p.assertSharpSplit(y, 99, 100)
            // Child extends from x=140 to x=160; Rectangle clips it at the panel's x=150 right
            // edge.
            p.assertPixelColor(Color.Green, 145, y)
            p.assertPixelColor(Color.Blue, 155, y)
        }
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.S)
    @Test
    fun backdropBlur_zeroRadius_clipsShapeWithoutBlurring_andTakesNoStackSlot() {
        scenes.setContent {
            Block(modifier = SplitBackground)
            Block(0, 0, 40, 200, color = Color.Blue)
            // 3 real backdrop panels + SwapRedGreen fill all 4 backdrop stack slots (MaxDepth = 4);
            // if any zero-radius backdropBlur below consumed a slot, SwapRedGreen would be dropped.
            Panel(IdentityBackdropEffect, 0, 0, 200, 200, layer = { clip = true }) {
                Block(10, 10, 10, 10, color = Color.Red)
            }
            Panel(IdentityBackdropEffect, 0, 40, 200, 160, layer = { clip = true }) {
                Block(10, 10, 10, 10, color = Color.Red)
            }
            Block(50, 10, 100, 25, modifier = Modifier.backdropBlur(0.dp)) {
                Block(90, 5, 20, 15, color = Color.Green)
            }
            Block(50, 55, 100, 25, modifier = Modifier.backdropBlur(BlurRadiusSpec.uniform(0.dp)))
            Block(50, 100, 100, 25, modifier = Modifier.backdropBlur {})
            repeat(3) {
                Box(Modifier.size(200.dp).backdropBlur(BlurRadiusSpec.verticalGradient(0.dp, 0.dp)))
            }
            Panel(IdentityBackdropEffect, 0, 80, 200, 120, layer = { clip = true }) {
                Block(10, 10, 10, 10, color = Color.Red)
            }
            Panel(SwapRedGreenBackdropEffect, 0, 0, 40, 200, layer = { clip = true })
        }
        val p = scenes.capture()
        for (y in listOf(20, 65, 110)) p.assertSharpSplit(y, 99, 100)
        // Green child spans x=140..160; Rectangle clips it at x=150.
        p.assertPixelColor(Color.Green, 145, 20)
        p.assertPixelColor(Color.Blue, 155, 20)
        // Red squares at y=15, 55, 95 turn Green only if SwapRedGreen got the 4th stack slot.
        for (y in listOf(15, 55, 95)) p.assertPixelColor(Color.Green, 15, y)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.S)
    @Test
    fun blurAndBackdropBlur_switchedOnOneNode_blurTheContentOrWhatIsBehind() {
        var backdrop by mutableStateOf(true)
        val spec = BlurRadiusSpec.uniform(16.dp)
        scenes.setContent {
            Block(modifier = SplitBackground)
            val blur = if (backdrop) Modifier.backdropBlur(spec) else Modifier.blur(spec)
            Block(50, 50, 100, 100, modifier = blur) {
                Block(0, 60, 50, 40, color = Color.Green)
                Block(50, 60, 50, 40, color = Color.Yellow)
            }
        }
        fun assertBackdrop(p: PixelMap) {
            p.assertMixedRedBlue(98, 70)
            p.assertPixelColor(Color.Green, 98, 130)
            p.assertPixelColor(Color.Yellow, 102, 130)
        }
        assertBackdrop(scenes.capture("backdropBlur"))
        rule.runOnIdle { backdrop = false }
        val p = scenes.capture("blur")
        p.assertSharpSplit(70)
        assertWithMessage("content blurred: ${p[98, 130]}")
            .that(p[98, 130].let { it.red in 0.15f..0.85f && it.green > 0.9f })
            .isTrue()
        rule.runOnIdle { backdrop = true }
        assertBackdrop(scenes.capture("backdropBlur again"))
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.S)
    @Test
    fun backdropBlur_shapedEdgeTreatment_clipsBackdropAndContent_unboundedClipsNeither() {
        var treatment by mutableStateOf(BlurredEdgeTreatment(RoundedCornerShape(35.dp)))
        scenes.setContent {
            Block(modifier = SplitBackground)
            Block(102, 50, 80, 100, modifier = Modifier.backdropBlur(20.dp, treatment)) {
                Block(-10, 0, 40, 30, color = Color.Green)
            }
        }
        val rounded = scenes.capture("rounded")
        rounded.assertPixelColor(Color.Blue, 106, 54)
        rounded.assertPixelColor(Color.Red, 96, 65)
        rounded.assertPixelColor(Color.Green, 122, 70)
        rounded.assertPixelColor(Color.Blue, 106, 100)

        rule.runOnIdle { treatment = BlurredEdgeTreatment.Unbounded }
        val unbounded = scenes.capture("unbounded")
        unbounded.assertPixelColor(Color.Green, 96, 65)
        unbounded.assertMixedRedBlue(106, 100)
        unbounded.assertMixedRedBlue(98, 100)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.TIRAMISU)
    @Test
    fun backdropBlur_verticalGradientRadius_blursMoreTowardsTheEnd() {
        var treatment by mutableStateOf(BlurredEdgeTreatment.Rectangle)
        val gradient = BlurRadiusSpec.verticalGradient(startRadius = 0.dp, endRadius = 24.dp)
        scenes.setContent {
            Block(modifier = SplitBackground)
            Block(50, 40, 100, 120, modifier = Modifier.backdropBlur(gradient, treatment))
        }
        val rect = scenes.capture("rectangle")
        rect.assertPixelColor(Color.Red, 97, 42)
        rect.assertPixelColor(Color.Blue, 103, 42)
        rect.assertMixedRedBlue(98, 156)

        rule.runOnIdle { treatment = BlurredEdgeTreatment.Unbounded }
        val unbounded = scenes.capture("unbounded")
        unbounded.assertPixelColor(Color.Red, 97, 45)
        unbounded.assertMixedRedBlue(98, 158)
        unbounded.assertPixelColor(Color.Red, 97, 165)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.S)
    @Test
    fun backdropBlur_stateReadInBlock_usesLastAssignmentAndSkipsLayout() {
        var radius by mutableIntStateOf(0)
        var treatment by mutableStateOf(BlurredEdgeTreatment.Rectangle)
        var compositions = 0
        var measures = 0
        var placements = 0
        scenes.setContent {
            compositions++
            Block(modifier = SplitBackground)
            Box(
                Modifier.offset(104.dp, 70.dp)
                    .size(60.dp)
                    .layout { measurable, constraints ->
                        measures++
                        val placeable = measurable.measure(constraints)
                        layout(placeable.width, placeable.height) {
                            placements++
                            placeable.place(0, 0)
                        }
                    }
                    .backdropBlur {
                        blurRadiusSpec = BlurRadiusSpec.uniform((20 - radius).dp)
                        blurRadiusSpec = BlurRadiusSpec.uniform(radius.dp)
                        edgeTreatment = treatment
                    }
            )
        }
        scenes.capture("radius 0").assertPixelColor(Color.Blue, 106, 100)
        rule.runOnIdle { radius = 20 }
        scenes.capture("rectangle").assertPixelColor(Color.Blue, 106, 100)
        rule.runOnIdle { treatment = BlurredEdgeTreatment.Unbounded }
        scenes.capture("unbounded").assertMixedRedBlue(106, 100)
        rule.runOnIdle { radius = 0 }
        scenes.capture("radius 0 unbounded").assertPixelColor(Color.Blue, 106, 100)
        rule.runOnIdle {
            assertWithMessage("compositions").that(compositions).isEqualTo(1)
            assertWithMessage("measures").that(measures).isEqualTo(1)
            assertWithMessage("placements").that(placements).isEqualTo(1)
        }
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.S)
    @Test
    fun backdropBlur_densityChange_updatesBlurRadius() {
        var panelDensity by mutableFloatStateOf(0.25f)
        val spec = BlurRadiusSpec.uniform(8.dp)
        scenes.setContent {
            Block(modifier = SplitBackground)
            CompositionLocalProvider(LocalDensity provides Density(panelDensity)) {
                Box(
                    Modifier.offset((50f / panelDensity).dp, (50f / panelDensity).dp)
                        .size((100f / panelDensity).dp)
                        .backdropBlur(spec)
                )
            }
        }
        // At density 0.25f, 8.dp resolves to 2px, so 8px left of the x=100 seam stays red.
        val lowDensity = scenes.capture("low density")
        assertThat(lowDensity[92, 100].blue).isLessThan(0.02f)

        // At density 4f, 8.dp resolves to 32px, so the same 8px-away probe mixes strongly.
        rule.runOnIdle { panelDensity = 4f }
        val highDensity = scenes.capture("high density")
        assertThat(highDensity[92, 100].blue).isGreaterThan(0.15f)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.S)
    @Test
    fun backdropBlur_siblingDifferentDensities_eachUsesOwnDensity() {
        val spec = BlurRadiusSpec.uniform(8.dp)
        scenes.setContent {
            Block(modifier = SplitBackground)
            CompositionLocalProvider(LocalDensity provides Density(4f)) {
                Box(
                    Modifier.offset((50f / 4f).dp, (20f / 4f).dp)
                        .size((100f / 4f).dp, (60f / 4f).dp)
                        .backdropBlur(spec)
                )
            }
            CompositionLocalProvider(LocalDensity provides Density(0.25f)) {
                Box(
                    Modifier.offset((50f / 0.25f).dp, (120f / 0.25f).dp)
                        .size((100f / 0.25f).dp, (60f / 0.25f).dp)
                        .backdropBlur(spec)
                )
            }
        }
        val p = scenes.capture("sibling densities")
        // Top panel (density 4f -> 32px radius) blurs strongly at x=92 (8px from seam).
        assertThat(p[92, 50].blue).isGreaterThan(0.15f)
        // Bottom panel (density 0.25f -> 2px radius) has negligible blur at x=92.
        assertThat(p[92, 150].blue).isLessThan(0.02f)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.S)
    @Test
    fun backdropBlur_zeroGrain_rendersLikeNoGrain() {
        scenes.setContent {
            Block(0, 0, 200, 100, modifier = SplitBackground)
            Block(
                50,
                10,
                100,
                35,
                modifier = Modifier.backdropBlur { blurRadiusSpec = BlurRadiusSpec.uniform(16.dp) },
            )
            Block(
                50,
                55,
                100,
                35,
                modifier =
                    Modifier.backdropBlur {
                        blurRadiusSpec = BlurRadiusSpec.uniform(16.dp)
                        grainIntensity = 0f
                    },
            )
        }
        val p = scenes.capture()
        p.assertMixedRedBlue(98, 72)
        for (x in 60..140 step 4) {
            p.assertColorNear(p[x, 27], x, 72, tolerance = 0.005f)
        }
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.TIRAMISU)
    @Test
    fun blur_honorsBlurScopeGrain() {
        val midGray = Color(0.5f, 0.5f, 0.5f)
        scenes.setContent {
            Block(color = midGray)
            Block(
                20,
                20,
                160,
                160,
                modifier =
                    Modifier.blur {
                        blurRadiusSpec = BlurRadiusSpec.uniform(8.dp)
                        grainIntensity = 0.8f
                    },
            ) {
                Block(0, 0, 160, 160, color = midGray)
            }
        }
        val p = scenes.capture()
        val baseLuma = p[5, 5].luma()
        val (fgBlurSpread, fgBlurMean) = p.lumaSpreadAndMean(40, 40, 160, 160)
        assertWithMessage("Modifier.blur honors grain spread")
            .that(fgBlurSpread)
            .isGreaterThan(0.08f)
        assertWithMessage("Modifier.blur honors grain mean")
            .that(fgBlurMean)
            .isWithin(0.02f)
            .of(baseLuma)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.TIRAMISU)
    @Test
    fun backdropBlur_positiveGrain_variesPixelsPreservesMeanAndFollowsProgressiveRadius() {
        val midGray = Color(0.5f, 0.5f, 0.5f)
        val uniform16 = BlurRadiusSpec.uniform(16.dp)
        scenes.setContent {
            Block(color = midGray)
            Block(
                20,
                15,
                75,
                70,
                modifier = Modifier.backdropBlur(uniform16, grainIntensity = 0.8f),
            )
            Block(
                105,
                15,
                75,
                70,
                layer = {
                    clip = true
                    backdropRenderEffect =
                        uniform16.createRenderEffect(size, this, grainIntensity = 0.8f)
                },
            )
            Block(
                20,
                100,
                160,
                85,
                modifier =
                    Modifier.backdropBlur {
                        blurRadiusSpec = BlurRadiusSpec.verticalGradient(0.dp, 24.dp)
                        grainIntensity = 1f
                    },
            )
        }
        val p = scenes.capture()
        val baseLuma = p[100, 5].luma()

        val (uniformSpread, uniformMean) = p.lumaSpreadAndMean(28, 25, 87, 75)
        assertWithMessage("uniform grain spread").that(uniformSpread).isGreaterThan(0.08f)
        assertWithMessage("uniform grain mean").that(uniformMean).isWithin(0.02f).of(baseLuma)

        val (layerSpread, _) = p.lumaSpreadAndMean(113, 25, 172, 75)
        assertWithMessage("createRenderEffect grain spread").that(layerSpread).isGreaterThan(0.08f)

        val (sharpEndSpread, _) = p.lumaSpreadAndMean(30, 100, 170, 103)
        val (blurredEndSpread, _) = p.lumaSpreadAndMean(30, 175, 170, 184)
        assertWithMessage("unblurred progressive end").that(sharpEndSpread).isLessThan(0.02f)
        assertWithMessage("blurred progressive end").that(blurredEndSpread).isGreaterThan(0.08f)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.TIRAMISU)
    @Test
    fun backdropBlur_dynamicGrainChange_skipsRecompositionAndLayout() {
        val midGray = Color(0.5f, 0.5f, 0.5f)
        val uniform16 = BlurRadiusSpec.uniform(16.dp)
        var grainValue by mutableFloatStateOf(0f)
        var compositions = 0
        var measures = 0
        var placements = 0
        scenes.setContent {
            compositions++
            Block(color = midGray)
            Box(
                Modifier.offset(40.dp, 40.dp)
                    .size(120.dp)
                    .layout { measurable, constraints ->
                        measures++
                        val placeable = measurable.measure(constraints)
                        layout(placeable.width, placeable.height) {
                            placements++
                            placeable.place(0, 0)
                        }
                    }
                    .backdropBlur {
                        blurRadiusSpec = uniform16
                        grainIntensity = grainValue
                    }
            )
        }

        val (initialSpread, _) = scenes.capture("grain 0").lumaSpreadAndMean(60, 60, 140, 140)
        assertWithMessage("initial grain=0f spread").that(initialSpread).isLessThan(0.01f)

        rule.runOnIdle { grainValue = 0.8f }
        val (grainSpread, _) = scenes.capture("grain 0.8").lumaSpreadAndMean(60, 60, 140, 140)
        assertWithMessage("dynamic grain=0.8f spread").that(grainSpread).isGreaterThan(0.08f)

        rule.runOnIdle { grainValue = 0f }
        val (clearedSpread, _) = scenes.capture("grain 0 again").lumaSpreadAndMean(60, 60, 140, 140)
        assertWithMessage("cleared grain=0f spread").that(clearedSpread).isLessThan(0.01f)

        rule.runOnIdle {
            assertThat(Triple(compositions, measures, placements)).isEqualTo(Triple(1, 1, 1))
        }
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.TIRAMISU)
    @Test
    fun backdropBlur_omittingGrainOnNextFrame_resetsToZero() {
        val midGray = Color(0.5f, 0.5f, 0.5f)
        val uniform16 = BlurRadiusSpec.uniform(16.dp)
        var setGrain by mutableStateOf(true)
        scenes.setContent {
            Block(color = midGray)
            Block(
                20,
                20,
                160,
                160,
                modifier =
                    Modifier.backdropBlur {
                        blurRadiusSpec = uniform16
                        if (setGrain) {
                            grainIntensity = 0.8f
                        }
                    },
            )
        }

        val (withGrainSpread, _) = scenes.capture("with grain").lumaSpreadAndMean(40, 40, 160, 160)
        assertWithMessage("with grain spread").that(withGrainSpread).isGreaterThan(0.08f)

        rule.runOnIdle { setGrain = false }
        val (resetSpread, _) = scenes.capture("grain omitted").lumaSpreadAndMean(40, 40, 160, 160)
        assertWithMessage("reset grain spread").that(resetSpread).isLessThan(0.01f)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.TIRAMISU)
    @Test
    fun backdropBlur_grain_leavesPureBlackAndPureWhiteGrainFree() {
        val uniform16 = BlurRadiusSpec.uniform(16.dp)
        scenes.setContent {
            Block(0, 0, 100, 200, color = Color.Black)
            Block(100, 0, 100, 200, color = Color.White)
            Block(
                10,
                20,
                80,
                160,
                modifier =
                    Modifier.backdropBlur {
                        blurRadiusSpec = uniform16
                        grainIntensity = 1f
                    },
            )
            Block(
                110,
                20,
                80,
                160,
                modifier =
                    Modifier.backdropBlur {
                        blurRadiusSpec = uniform16
                        grainIntensity = 1f
                    },
            )
        }
        val p = scenes.capture()
        val (blackSpread, blackMean) = p.lumaSpreadAndMean(20, 40, 80, 160)
        val (whiteSpread, whiteMean) = p.lumaSpreadAndMean(120, 40, 180, 160)
        assertWithMessage("pure black spread").that(blackSpread).isLessThan(0.01f)
        assertWithMessage("pure black mean").that(blackMean).isLessThan(0.01f)
        assertWithMessage("pure white spread").that(whiteSpread).isLessThan(0.01f)
        assertWithMessage("pure white mean").that(whiteMean).isGreaterThan(0.99f)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.TIRAMISU)
    @Test
    fun backdropBlur_zeroRadiusWithMaxGrain_producesNoGrain() {
        val midGray = Color(0.5f, 0.5f, 0.5f)
        scenes.setContent {
            Block(color = midGray)
            Block(
                20,
                20,
                160,
                160,
                modifier =
                    Modifier.backdropBlur {
                        blurRadiusSpec = BlurRadiusSpec.uniform(0.dp)
                        grainIntensity = 1f
                    },
            )
        }
        val p = scenes.capture()
        val (spread, _) = p.lumaSpreadAndMean(40, 40, 160, 160)
        assertWithMessage("zero radius with grain=1f").that(spread).isLessThan(0.01f)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.TIRAMISU)
    @Test
    fun backdropBlur_grain_clampsOutOfRangeAndSanitizesNaN() {
        val midGray = Color(0.5f, 0.5f, 0.5f)
        val uniform16 = BlurRadiusSpec.uniform(16.dp)
        scenes.setContent {
            Block(color = midGray)
            Block(
                10,
                10,
                80,
                80,
                modifier =
                    Modifier.backdropBlur {
                        blurRadiusSpec = uniform16
                        grainIntensity = -0.5f
                    },
            )
            Block(
                110,
                10,
                80,
                80,
                modifier =
                    Modifier.backdropBlur {
                        blurRadiusSpec = uniform16
                        grainIntensity = Float.NaN
                    },
            )
            Block(
                10,
                110,
                180,
                80,
                modifier =
                    Modifier.backdropBlur {
                        blurRadiusSpec = uniform16
                        grainIntensity = 2f
                    },
            )
        }
        val p = scenes.capture()
        val (negSpread, _) = p.lumaSpreadAndMean(20, 20, 80, 80)
        val (nanSpread, _) = p.lumaSpreadAndMean(120, 20, 180, 80)
        val (clampedSpread, clampedMean) = p.lumaSpreadAndMean(25, 120, 175, 180)
        assertWithMessage("negative grain spread").that(negSpread).isLessThan(0.01f)
        assertWithMessage("NaN grain spread").that(nanSpread).isLessThan(0.01f)
        assertWithMessage("grain=2f clamped spread min").that(clampedSpread).isGreaterThan(0.08f)
        assertWithMessage("grain=2f clamped spread max").that(clampedSpread).isLessThan(0.45f)
        assertWithMessage("grain=2f clamped mean").that(clampedMean).isWithin(0.02f).of(0.5f)
    }
}

private fun Color.luma(): Float = 0.2126f * red + 0.7152f * green + 0.0722f * blue

private fun PixelMap.lumaSpreadAndMean(
    left: Int,
    top: Int,
    right: Int,
    bottom: Int,
): Pair<Float, Float> {
    var minLuma = 1f
    var maxLuma = 0f
    var sum = 0.0
    var count = 0
    for (y in top until bottom) {
        for (x in left until right) {
            val l = this[x, y].luma()
            if (l < minLuma) minLuma = l
            if (l > maxLuma) maxLuma = l
            sum += l
            count++
        }
    }
    return (maxLuma - minLuma) to (sum / count).toFloat()
}
