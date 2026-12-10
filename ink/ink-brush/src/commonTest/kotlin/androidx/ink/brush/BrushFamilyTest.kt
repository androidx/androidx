/*
 * Copyright (C) 2024 The Android Open Source Project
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

package androidx.ink.brush

import androidx.ink.brush.BrushFamily.InputModel
import androidx.ink.brush.BrushPaint.ColorFunction
import androidx.ink.brush.BrushPaint.StampingTexture
import androidx.ink.brush.BrushPaint.TextureLayer
import androidx.ink.brush.BrushPaint.TilingTexture
import androidx.ink.brush.behavior.BinaryOpNode
import androidx.ink.brush.behavior.BinaryOpNode.BinaryOp
import androidx.ink.brush.behavior.ConstantNode
import androidx.ink.brush.behavior.IntegralNode
import androidx.ink.brush.behavior.OutOfRange
import androidx.ink.brush.behavior.ProgressDomain
import androidx.ink.brush.behavior.SourceNode
import androidx.ink.brush.behavior.SourceNode.Source
import androidx.ink.brush.behavior.TargetNode
import androidx.ink.brush.behavior.TargetNode.Target
import androidx.ink.brush.samples.createBrushCoatWithPaintFallback
import androidx.ink.brush.samples.createPressureToSizeBehavior
import androidx.ink.nativeloader.InkInternalOnlyApi
import androidx.ink.nativeloader.testing.awaitNativePointerCleanupAfter
import androidx.kruth.assertThat
import kotlin.test.Test
import kotlin.test.assertFailsWith

@OptIn(
    InkInternalOnlyApi::class,
    ExperimentalInkAnimationApi::class,
    ExperimentalInkCustomBrushApi::class,
)
class BrushFamilyTest {
    @Test
    fun brushFamilyNativePointers_cleanedUpWhenOutOfScope() {
        // Ensure the default input model is initialized here so it doesn't get initialized lazily
        // below (since everything in the block is expected to be cleaned up).
        @Suppress("UNUSED_VARIABLE") val unused = BrushFamily.InputModel.DEFAULT_INPUT_MODEL
        awaitNativePointerCleanupAfter {
            @Suppress("UNUSED_VARIABLE")
            val unused = BrushFamily(tip = BrushTip(), paint = BrushPaint())
        }
    }

    @Test
    fun constructor_usesPassedInCoats() {
        val coat = createBrushCoatWithPaintFallback()
        val coats = listOf(coat)
        val family = BrushFamily(coats = coats)
        assertThat(family.coats).hasSize(1)
        assertThat(family.coats[0]).isSameInstanceAs(coat)
    }

    @Test
    fun constructor_usesPassedInInputModel() {
        val inputModel =
            InputModel.SlidingWindowModel(windowDurationMillis = 250, upsamplingFrequencyHz = 1)
        val family =
            BrushFamily(coats = listOf(createBrushCoatWithPaintFallback()), inputModel = inputModel)
        assertThat(family.inputModel).isSameInstanceAs(inputModel)
    }

    @Test
    fun constructor_withValidArguments_returnsABrushFamily() {
        assertThat(BrushFamily(customTip, customPaint, clientBrushFamilyId = customBrushFamilyId))
            .isNotNull()
    }

    @Test
    fun constructor_withDefaultArguments_returnsABrushFamily() {
        assertThat(BrushFamily(BrushTip(), BrushPaint(), clientBrushFamilyId = "")).isNotNull()
    }

    @Test
    fun hashCode_withIdenticalValues_matches() {
        assertThat(newCustomBrushFamily().hashCode()).isEqualTo(newCustomBrushFamily().hashCode())
    }

    @Test
    fun inputModelHashCode_isSameForIdenticalModels() {
        assertThat(InputModel.DEFAULT_INPUT_MODEL.hashCode())
            .isEqualTo(InputModel.DEFAULT_INPUT_MODEL.hashCode())
    }

    @Test
    fun equals_comparesValues() {
        val brushFamily =
            BrushFamily(
                customTip,
                customPaint,
                inputModel =
                    InputModel.SlidingWindowModel(
                        windowDurationMillis = 250,
                        upsamplingFrequencyHz = 1,
                    ),
                clientBrushFamilyId = customBrushFamilyId,
            )
        val differentCoat = BrushCoat(BrushTip(), BrushPaint())
        val differentId = "different"

        // same values are equal.
        assertThat(brushFamily)
            .isEqualTo(
                BrushFamily(
                    tip = customTip,
                    paint = customPaint,
                    inputModel =
                        InputModel.SlidingWindowModel(
                            windowDurationMillis = 250,
                            upsamplingFrequencyHz = 1,
                        ),
                    clientBrushFamilyId = customBrushFamilyId,
                )
            )

        // different values are not equal.
        assertThat(brushFamily).isNotNull()
        assertThat(brushFamily).isNotEqualTo(Any())
        assertThat(brushFamily).isNotEqualTo(brushFamily.copy(coat = differentCoat))
        assertThat(brushFamily).isNotEqualTo(brushFamily.copy(clientBrushFamilyId = differentId))
    }

    @Test
    fun toString_returnsExpectedValues() {
        assertThat(
                BrushFamily(
                        inputModel =
                            InputModel.SlidingWindowModel(
                                windowDurationMillis = 1000,
                                upsamplingFrequencyHz = 1,
                            )
                    )
                    .toString()
            )
            .isEqualTo(
                "BrushFamily(developerComment=, coats=[BrushCoat(tip=BrushTip(scale=(1.0, 1.0), " +
                    "cornerRounding=1.0, slantDegrees=0.0, pinch=0.0, rotationDegrees=0.0, " +
                    "particleGapDistanceScale=0.0, particleGapDurationMillis=0, behaviors=[]), " +
                    "paintPreferences=[BrushPaint(textureLayers=[], colorFunctions=[], " +
                    "selfOverlap=SelfOverlap.ANY)])], " +
                    "inputModel=SlidingWindowModel(windowDurationMillis=1000, upsamplingFrequencyHz=1), " +
                    "clientBrushFamilyId=)"
            )
    }

    @Test
    fun paintAnimationLoopDurationMillis_returnsExpectedValue() {
        fun makeAnimatedCoat(animationDurationMillis: Long) =
            BrushCoat(
                BrushPaint(
                    listOf(
                        BrushPaint.StampingTexture(
                            clientTextureId = "foo",
                            animationFrames = 10,
                            animationRows = 10,
                            animationDurationMillis = animationDurationMillis,
                        )
                    )
                )
            )

        assertFailsWith<IllegalArgumentException> {
            // These three prime numbers multiply to 428,868,313 (which is more than 2^24).
            BrushFamily(
                listOf(makeAnimatedCoat(751L), makeAnimatedCoat(1531L), makeAnimatedCoat(373L))
            )
        }

        // These three numbers also multiply to more than 2^24, but their LCM is only 3000.
        val brushFamily =
            BrushFamily(
                listOf(makeAnimatedCoat(1000L), makeAnimatedCoat(1500L), makeAnimatedCoat(600L))
            )
        assertThat(brushFamily.paintAnimationLoopDurationMillis).isEqualTo(3000L)

        // A non-animated fallback paint preference after an animated paint preference should not
        // zero
        // out the family's loop duration.
        val brushFamilyWithTilingFallback =
            BrushFamily(
                listOf(
                    BrushCoat(
                        paintPreferences =
                            listOf(
                                BrushPaint(
                                    listOf(
                                        BrushPaint.StampingTexture(
                                            clientTextureId = "foo",
                                            animationFrames = 10,
                                            animationRows = 10,
                                            animationDurationMillis = 1000L,
                                        )
                                    )
                                ),
                                BrushPaint(
                                    listOf(
                                        BrushPaint.TilingTexture(
                                            clientTextureId = "foo",
                                            sizeX = 1f,
                                            sizeY = 1f,
                                        )
                                    )
                                ),
                            )
                    )
                )
            )
        assertThat(brushFamilyWithTilingFallback.paintAnimationLoopDurationMillis).isEqualTo(1000L)
    }

    @OptIn(ExperimentalInkCustomBrushApi::class)
    @Test
    fun calculateMinimumRequiredVersion_returnsExpectedValue() {
        assertThat(BrushFamily().calculateMinimumRequiredVersion()).isEqualTo(Version.V0)
        assertThat(InputModel.PASSTHROUGH_MODEL.calculateMinimumRequiredVersion())
            .isEqualTo(Version.V0)
    }

    @Test
    fun hasFallbacks_returnsFalseByDefault() {
        assertThat(BrushFamily().hasFallbacks).isFalse()
    }

    @Test
    fun calculateMinimumRequiredVersion_withIntegralNode_returnsOne() {
        val behavior =
            BrushBehavior(
                TargetNode(
                    target = Target.WIDTH_MULTIPLIER,
                    targetModifierRangeStart = 1f,
                    targetModifierRangeEnd = 2f,
                    input =
                        IntegralNode(
                            integrateOver = ProgressDomain.TIME_IN_SECONDS,
                            integralValueRangeStart = 0f,
                            integralValueRangeEnd = 1f,
                            integralOutOfRangeBehavior = OutOfRange.CLAMP,
                            input = SourceNode(Source.NORMALIZED_PRESSURE, 0f, 1f),
                        ),
                )
            )
        val family = BrushFamily(tip = BrushTip(behaviors = listOf(behavior)))
        assertThat(family.calculateMinimumRequiredVersion()).isEqualTo(Version.V1)
    }

    @Test
    fun calculateMinimumRequiredVersion_withBinaryOpMin_returnsOne() {
        val behavior =
            BrushBehavior(
                TargetNode(
                    target = Target.WIDTH_MULTIPLIER,
                    targetModifierRangeStart = 1f,
                    targetModifierRangeEnd = 2f,
                    input =
                        BinaryOpNode(
                            operation = BinaryOp.MIN,
                            firstInput = ConstantNode(1f),
                            secondInput = ConstantNode(2f),
                        ),
                )
            )
        val family = BrushFamily(tip = BrushTip(behaviors = listOf(behavior)))
        assertThat(family.calculateMinimumRequiredVersion()).isEqualTo(Version.V1)
    }

    @Test
    fun calculateMinimumRequiredVersion_withBinaryOpSum_returnsZero() {
        val behavior =
            BrushBehavior(
                TargetNode(
                    target = Target.WIDTH_MULTIPLIER,
                    targetModifierRangeStart = 1f,
                    targetModifierRangeEnd = 2f,
                    input =
                        BinaryOpNode(
                            operation = BinaryOp.SUM,
                            firstInput = ConstantNode(1f),
                            secondInput = ConstantNode(2f),
                        ),
                )
            )
        val family = BrushFamily(tip = BrushTip(behaviors = listOf(behavior)))
        assertThat(family.calculateMinimumRequiredVersion()).isEqualTo(Version.V0)
    }

    @Test
    fun calculateMinimumRequiredVersion_withTimeSinceStrokeEnd_returnsOne() {
        val behavior =
            BrushBehavior(
                TargetNode(
                    target = Target.WIDTH_MULTIPLIER,
                    targetModifierRangeStart = 1f,
                    targetModifierRangeEnd = 2f,
                    input =
                        SourceNode(
                            source = Source.TIME_SINCE_STROKE_END_IN_SECONDS,
                            sourceValueRangeStart = 0f,
                            sourceValueRangeEnd = 1f,
                        ),
                )
            )
        val family = BrushFamily(tip = BrushTip(behaviors = listOf(behavior)))
        assertThat(family.calculateMinimumRequiredVersion()).isEqualTo(Version.V1)
    }

    @OptIn(ExperimentalInkCustomBrushApi::class)
    @Test
    fun calculateMinimumRequiredVersion_withTimeFromInputToStrokeEnd_returnsTwo() {
        val behavior =
            BrushBehavior(
                TargetNode(
                    target = Target.WIDTH_MULTIPLIER,
                    targetModifierRangeStart = 1f,
                    targetModifierRangeEnd = 2f,
                    input =
                        SourceNode(
                            source = Source.TIME_FROM_INPUT_TO_STROKE_END_IN_SECONDS,
                            sourceValueRangeStart = 0f,
                            sourceValueRangeEnd = 1f,
                        ),
                )
            )
        val family = BrushFamily(tip = BrushTip(behaviors = listOf(behavior)))
        assertThat(family.calculateMinimumRequiredVersion()).isEqualTo(Version.V2)
    }

    @OptIn(ExperimentalInkCustomBrushApi::class)
    @Test
    fun calculateMinimumRequiredVersion_withColorFunctionsV2_returnsTwo() {
        val hueOffsetFamily =
            BrushFamily(
                paint = BrushPaint(colorFunctions = listOf(ColorFunction.HueOffset(180.0f)))
            )
        assertThat(hueOffsetFamily.calculateMinimumRequiredVersion()).isEqualTo(Version.V2)

        val chromaFamily =
            BrushFamily(
                paint = BrushPaint(colorFunctions = listOf(ColorFunction.ChromaMultiplier(0.5f)))
            )
        assertThat(chromaFamily.calculateMinimumRequiredVersion()).isEqualTo(Version.V2)

        val lightnessFamily =
            BrushFamily(
                paint = BrushPaint(colorFunctions = listOf(ColorFunction.LightnessOffset(0.5f)))
            )
        assertThat(lightnessFamily.calculateMinimumRequiredVersion()).isEqualTo(Version.V2)
    }

    @Test
    fun inputModelToString_returnsExpectedValues() {
        assertThat(InputModel.PASSTHROUGH_MODEL.toString()).isEqualTo("PassthroughModel")
        assertThat(
                InputModel.SlidingWindowModel(
                        windowDurationMillis = 47,
                        upsamplingFrequencyHz = 150,
                    )
                    .toString()
            )
            .isEqualTo("SlidingWindowModel(windowDurationMillis=47, upsamplingFrequencyHz=150)")
    }

    @Test
    fun inputModelEquals() {
        assertThat(
                InputModel.SlidingWindowModel(
                    windowDurationMillis = 47,
                    upsamplingFrequencyHz = 150,
                )
            )
            .isEqualTo(
                InputModel.SlidingWindowModel(
                    windowDurationMillis = 47,
                    upsamplingFrequencyHz = 150,
                )
            )
        assertThat(InputModel.PASSTHROUGH_MODEL).isEqualTo(InputModel.PASSTHROUGH_MODEL)

        assertThat(
                InputModel.SlidingWindowModel(
                    windowDurationMillis = 47,
                    upsamplingFrequencyHz = 150,
                )
            )
            .isNotEqualTo(
                InputModel.SlidingWindowModel(
                    windowDurationMillis = 48,
                    upsamplingFrequencyHz = 150,
                )
            )
        assertThat(
                InputModel.SlidingWindowModel(
                    windowDurationMillis = 47,
                    upsamplingFrequencyHz = 150,
                )
            )
            .isNotEqualTo(
                InputModel.SlidingWindowModel(
                    windowDurationMillis = 47,
                    upsamplingFrequencyHz = 151,
                )
            )
        assertThat(
                InputModel.SlidingWindowModel(
                    windowDurationMillis = 47,
                    upsamplingFrequencyHz = 150,
                )
            )
            .isNotEqualTo(InputModel.PASSTHROUGH_MODEL)
        assertThat(InputModel.PASSTHROUGH_MODEL)
            .isNotEqualTo(
                InputModel.SlidingWindowModel(
                    windowDurationMillis = 47,
                    upsamplingFrequencyHz = 150,
                )
            )
    }

    @Test
    fun copy_whenSameContents_returnsSameInstance() {
        val customFamily =
            BrushFamily(customTip, customPaint, clientBrushFamilyId = customBrushFamilyId)

        // A pure copy returns `this`.
        val copy = customFamily.copy()
        assertThat(copy).isSameInstanceAs(customFamily)
    }

    @Test
    fun copy_withArguments_createsCopyWithChanges() {
        val brushFamily =
            BrushFamily(customTip, customPaint, clientBrushFamilyId = customBrushFamilyId)
        val differentCoats = listOf(BrushCoat(BrushTip(), BrushPaint()))
        val differentId = "different"

        assertThat(brushFamily.copy(coats = differentCoats))
            .isEqualTo(BrushFamily(differentCoats, clientBrushFamilyId = customBrushFamilyId))
        assertThat(brushFamily.copy(clientBrushFamilyId = differentId))
            .isEqualTo(BrushFamily(customTip, customPaint, clientBrushFamilyId = differentId))
    }

    @Test
    fun builder_createsExpectedBrushFamily() {
        val family =
            BrushFamily.builder()
                .setCoats(listOf(BrushCoat(customTip, customPaint)))
                .setClientBrushFamilyId(customBrushFamilyId)
                .build()
        assertThat(family)
            .isEqualTo(
                BrushFamily(customTip, customPaint, clientBrushFamilyId = customBrushFamilyId)
            )
    }

    private val customBrushFamilyId = "inkpen"

    private val customBehavior = createPressureToSizeBehavior()

    /** Brush tip with every field different from default values, and non-empty behaviors. */
    private val customTip =
        BrushTip(
            scaleX = 0.1f,
            scaleY = 0.2f,
            cornerRounding = 0.3f,
            slantDegrees = 0.4f,
            pinch = 0.5f,
            rotationDegrees = 0.6f,
            particleGapDistanceScale = 0.8f,
            particleGapDurationMillis = 9L,
            behaviors = listOf(customBehavior),
        )

    /** Brush paint with non-empty texture layers. */
    private val customPaint =
        BrushPaint(
            listOf(
                TilingTexture(
                    clientTextureId = "test-one",
                    sizeX = 123.45F,
                    sizeY = 678.90F,
                    offsetX = 0.123f,
                    offsetY = 0.678f,
                    rotationDegrees = 0.1f,
                    sizeUnit = TextureLayer.SizeUnit.STROKE_COORDINATES,
                    origin = TilingTexture.Origin.STROKE_SPACE_ORIGIN,
                ),
                TilingTexture(
                    clientTextureId = "test-two",
                    sizeX = 256F,
                    sizeY = 256F,
                    offsetX = 0.456f,
                    offsetY = 0.567f,
                    rotationDegrees = 0.2f,
                    sizeUnit = TextureLayer.SizeUnit.STROKE_COORDINATES,
                    origin = TilingTexture.Origin.STROKE_SPACE_ORIGIN,
                ),
            )
        )

    /** Brush Family with every field different from default values. */
    private fun newCustomBrushFamily(): BrushFamily =
        BrushFamily(customTip, customPaint, clientBrushFamilyId = customBrushFamilyId)
}
