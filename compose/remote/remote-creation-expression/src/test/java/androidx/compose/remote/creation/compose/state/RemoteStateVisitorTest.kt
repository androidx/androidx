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

package androidx.compose.remote.creation.compose.state

import androidx.compose.remote.core.operations.Utils
import androidx.compose.remote.document.RemoteBitmapId
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4

@RunWith(JUnit4::class)
class RemoteStateVisitorTest {

    private fun <S : RemoteValue<*>> S.replaceNamedVariables(
        replacements: Map<out RemoteValue<*>, RemoteValue<*>>
    ): S {
        if (replacements.isEmpty()) return this

        val unwrappedReplacements = replacements.map { (target, rep) ->
            val unwrappedTarget =
                when (target) {
                    is RemoteDp -> target.value
                    else -> target
                }
            val unwrappedRep =
                when (rep) {
                    is RemoteDp -> rep.value
                    else -> rep
                }
            unwrappedTarget to unwrappedRep
        }

        return transform { node ->
            for ((target, replacement) in unwrappedReplacements) {
                if (node == target) {
                    return@transform replacement
                }
            }
            null
        }
    }

    @Test
    fun testPureInteractiveAlpha_evaluatesToConstantsInBothModes() {
        val isInteractive = RemoteBoolean.createNamedRemoteBoolean("interactive_state", true)
        // Alpha: 255 in interactive, 0 in ambient
        val alpha: RemoteFloat = isInteractive.select(255f.rf, 0f.rf)

        // 1. Ambient mode: interactive_state = false
        val ambientAlpha = alpha.replaceNamedVariables(mapOf(isInteractive to false.rb))
        assertThat(ambientAlpha.hasConstantValue).isTrue()
        assertThat(ambientAlpha.constantValue).isEqualTo(0f)

        // 2. Interactive mode: interactive_state = true
        val interactiveAlpha = alpha.replaceNamedVariables(mapOf(isInteractive to true.rb))
        assertThat(interactiveAlpha.hasConstantValue).isTrue()
        assertThat(interactiveAlpha.constantValue).isEqualTo(255f)
    }

    @Test
    fun testPureAmbientAlpha_evaluatesToConstantsInBothModes() {
        val isInteractive = RemoteBoolean.createNamedRemoteBoolean("interactive_state", true)
        // Alpha: 0 in interactive, 255 in ambient (e.g. bg_aod_6d2c)
        val alpha: RemoteFloat = isInteractive.select(0f.rf, 255f.rf)

        // 1. Ambient mode: interactive_state = false
        val ambientAlpha = alpha.replaceNamedVariables(mapOf(isInteractive to false.rb))
        assertThat(ambientAlpha.hasConstantValue).isTrue()
        assertThat(ambientAlpha.constantValue).isEqualTo(255f)

        // 2. Interactive mode: interactive_state = true
        val interactiveAlpha = alpha.replaceNamedVariables(mapOf(isInteractive to true.rb))
        assertThat(interactiveAlpha.hasConstantValue).isTrue()
        assertThat(interactiveAlpha.constantValue).isEqualTo(0f)
    }

    @Test
    fun testDynamicInteractiveAlpha_evaluatesToZeroInAmbient_andDynamicInInteractive() {
        val isInteractive = RemoteBoolean.createNamedRemoteBoolean("interactive_state", true)
        val dynamicHour = RemoteFloat.createNamedRemoteFloat("HOUR_0_23_MINUTE", 10f)
        // Alpha: dynamic in interactive, 0 in ambient (e.g. bg_night_2194)
        val alpha: RemoteFloat = isInteractive.select(dynamicHour * 10f.rf, 0f.rf)

        // 1. Ambient mode: must fold to constant 0
        val ambientAlpha = alpha.replaceNamedVariables(mapOf(isInteractive to false.rb))
        assertThat(ambientAlpha.hasConstantValue).isTrue()
        assertThat(ambientAlpha.constantValue).isEqualTo(0f)

        // 2. Interactive mode: must NOT fold to constant (remains dynamic)
        val interactiveAlpha = alpha.replaceNamedVariables(mapOf(isInteractive to true.rb))
        assertThat(interactiveAlpha.hasConstantValue).isFalse()
    }

    @Test
    fun testMultipliedExpression_foldsToZeroWhenAnyFactorIsZero() {
        val isInteractive = RemoteBoolean.createNamedRemoteBoolean("interactive_state", true)
        val dynamicBattery = RemoteFloat.createNamedRemoteFloat("BATTERY_PERCENT", 50f)
        val interactiveAlpha = isInteractive.select(1f.rf, 0f.rf)

        // Group alpha multiplied with dynamic child alpha: (IS_INTERACTIVE ? 1 : 0) *
        // dynamicBattery
        val composedAlpha: RemoteFloat = interactiveAlpha * dynamicBattery

        // In ambient mode (interactive_state = false), 0 * dynamicBattery must fold to constant 0
        val ambientResult = composedAlpha.replaceNamedVariables(mapOf(isInteractive to false.rb))
        assertThat(ambientResult.hasConstantValue).isTrue()
        assertThat(ambientResult.constantValue).isEqualTo(0f)

        // In interactive mode (interactive_state = true), 1 * dynamicBattery remains dynamic
        val interactiveResult = composedAlpha.replaceNamedVariables(mapOf(isInteractive to true.rb))
        assertThat(interactiveResult.hasConstantValue).isFalse()
    }

    @Test
    fun testNumericStateReplacement_withRemoteIntOrRemoteFloat() {
        // Also verify when interactive_state is passed as an Int/Float (0 or 1)
        val isInteractive = RemoteFloat.createNamedRemoteFloat("interactive_state", 1f)
        val alpha = selectIfGt(isInteractive, 0f.rf, 255f.rf, 0f.rf)

        val ambientAlpha = alpha.replaceNamedVariables(mapOf(isInteractive to 0f.rf))
        assertThat(ambientAlpha.hasConstantValue).isTrue()
        assertThat(ambientAlpha.constantValue).isEqualTo(0f)

        val interactiveAlpha = alpha.replaceNamedVariables(mapOf(isInteractive to 1f.rf))
        assertThat(interactiveAlpha.hasConstantValue).isTrue()
        assertThat(interactiveAlpha.constantValue).isEqualTo(255f)
    }

    @Test
    fun testArithmeticExpressionFolding_withIntAndFloat() {
        val namedInt = RemoteInt.createNamedRemoteInt("step_count", 100)
        val expr = (namedInt.toRemoteFloat() * 2f.rf) + 50f.rf

        val replaced = expr.replaceNamedVariables(mapOf(namedInt to 500.ri))
        assertThat(replaced.hasConstantValue).isTrue()
        assertThat(replaced.constantValue).isEqualTo(1050f)
    }

    @Test
    fun testRemoteIntReplacement() {
        val namedInt = RemoteInt.createNamedRemoteInt("raw_value", 10)
        val expr = (namedInt + 5.ri) * 2.ri

        val replaced = expr.replaceNamedVariables(mapOf(namedInt to 15.ri))
        assertThat(replaced.hasConstantValue).isTrue()
        assertThat(replaced.constantValue).isEqualTo(40)
    }

    @Test
    fun testRemoteBooleanReplacement() {
        val namedBool = RemoteBoolean.createNamedRemoteBoolean("flag", false)
        val inverted = !namedBool

        val replacedTrue = inverted.replaceNamedVariables(mapOf(namedBool to true.rb))
        assertThat(replacedTrue.hasConstantValue).isTrue()
        assertThat(replacedTrue.constantValue).isFalse()

        val replacedFalse = inverted.replaceNamedVariables(mapOf(namedBool to false.rb))
        assertThat(replacedFalse.hasConstantValue).isTrue()
        assertThat(replacedFalse.constantValue).isTrue()
    }

    @Test
    fun testRemoteDpReplacement() {
        val namedDp = RemoteDp.createNamedRemoteDp("padding_val", 10f)
        val dpVal = namedDp + 5.rdp

        val replaced = dpVal.replaceNamedVariables(mapOf(namedDp to 20.rdp))
        assertThat(replaced.hasConstantValue).isTrue()
        assertThat(replaced.constantValue).isEqualTo(25f)
    }

    @Test
    fun testRemoteStringReplacement() {
        val namedStr = RemoteString.createNamedRemoteString("user_name", "Alice")
        val greeting = "Hello, ".rs + namedStr

        val replaced = greeting.replaceNamedVariables(mapOf(namedStr to "Bob".rs))
        assertThat(replaced.hasConstantValue).isTrue()
        assertThat(replaced.constantValue).isEqualTo("Hello, Bob")
    }

    @Test
    fun testRemoteColorReplacement() {
        val isWarning = RemoteBoolean.createNamedRemoteBoolean("is_warning", false)
        val color =
            isWarning.select(RemoteColor(0xFFFF0000.toInt()), RemoteColor(0xFF00FF00.toInt()))

        val replacedWarning = color.replaceNamedVariables(mapOf(isWarning to true.rb))
        assertThat(replacedWarning.hasConstantValue).isTrue()
        assertThat(replacedWarning.constantValue).isEqualTo(0xFFFF0000.toInt())

        val replacedNormal = color.replaceNamedVariables(mapOf(isWarning to false.rb))
        assertThat(replacedNormal.hasConstantValue).isTrue()
        assertThat(replacedNormal.constantValue).isEqualTo(0xFF00FF00.toInt())
    }

    @Test
    fun testNoOp_whenReplacementsEmptyOrNoMatch() {
        val namedFloat = RemoteFloat.createNamedRemoteFloat("alpha", 1f)
        val unrelated = RemoteFloat.createNamedRemoteFloat("unrelated", 0f)
        val expr = namedFloat * 2f.rf

        val same1 = expr.replaceNamedVariables(emptyMap())
        assertThat(same1).isSameInstanceAs(expr)

        val same2 = expr.replaceNamedVariables(mapOf(unrelated to 0f.rf))
        assertThat(same2).isSameInstanceAs(expr)
    }

    @Test
    fun testDomainPrefixedMatching() {
        val namedFloat =
            RemoteFloat.createNamedRemoteFloat(
                name = "custom_var",
                defaultValue = 10f,
                domain = RemoteValue.Domain.System,
            )
        val expr = namedFloat + 5f.rf

        val sameNamedFloat =
            RemoteFloat.createNamedRemoteFloat(
                name = "custom_var",
                defaultValue = 10f,
                domain = RemoteValue.Domain.System,
            )
        val replaced = expr.replaceNamedVariables(mapOf(sameNamedFloat to 20f.rf))
        assertThat(replaced.hasConstantValue).isTrue()
        assertThat(replaced.constantValue).isEqualTo(25f)
    }

    @Test
    fun testDAGSharedSubExpression_isTransformedOnce() {
        val isInteractive = RemoteBoolean.createNamedRemoteBoolean("interactive_state", true)
        val sharedBranch = isInteractive.select(10f.rf, 0f.rf)

        // Diamond DAG: sharedBranch + sharedBranch
        val diamond = sharedBranch + sharedBranch

        val result = diamond.replaceNamedVariables(mapOf(isInteractive to true.rb))
        assertThat(result.hasConstantValue).isTrue()
        assertThat(result.constantValue).isEqualTo(20f)
    }

    @Test
    fun testRemoteLongReplacement() {
        val namedLong = RemoteLong.createNamedRemoteLong("start_time", 1000L)
        val replaced = namedLong.replaceNamedVariables(mapOf(namedLong to RemoteLong(2000L)))
        assertThat(replaced.hasConstantValue).isTrue()
        assertThat(replaced.constantValue).isEqualTo(2000L)
    }

    @Test
    fun testRemoteLongArithmeticReplacement() {
        val namedLong = RemoteLong.createNamedRemoteLong("start_time", 1000L)
        val totalTime = namedLong + RemoteLong(500L)
        val replaced = totalTime.replaceNamedVariables(mapOf(namedLong to RemoteLong(2000L)))
        assertThat(replaced.hasConstantValue).isTrue()
        assertThat(replaced.constantValue).isEqualTo(2500L)
    }

    @Test
    fun testSelectIfLt_withFloatAndInt() {
        val condFloat = RemoteFloat.createNamedRemoteFloat("cond_f", 1f)
        val selectedFloat = selectIfLt(condFloat, 5f.rf, 100f.rf, 200f.rf)
        val replacedFloat = selectedFloat.replaceNamedVariables(mapOf(condFloat to 10f.rf))
        assertThat(replacedFloat.hasConstantValue).isTrue()
        assertThat(replacedFloat.constantValue).isEqualTo(200f)

        val condInt = RemoteInt.createNamedRemoteInt("cond_i", 1)
        val selectedInt = selectIfLt(condInt, 5.ri, 10.ri, 20.ri)
        val replacedInt = selectedInt.replaceNamedVariables(mapOf(condInt to 10.ri))
        assertThat(replacedInt.hasConstantValue).isTrue()
        assertThat(replacedInt.constantValue).isEqualTo(20)
    }

    @Test
    fun testCustomRewriter_scalesConstants() {
        val a = RemoteFloat.createNamedRemoteFloat("a", 1f)
        val expr = a + 10f.rf

        val result = expr.transform { node ->
            val value = node.constantValueOrNull
            if (value is Float) RemoteFloat(value * 2f) else null
        }
        val evaluated = result.replaceNamedVariables(mapOf(a to 5f.rf))
        assertThat(evaluated.hasConstantValue).isTrue()
        assertThat(evaluated.constantValue).isEqualTo(25f)
    }

    @Test
    fun testDynamicToDynamicReplacement() {
        val a = RemoteFloat.createNamedRemoteFloat("a", 1f)
        val b = RemoteFloat.createNamedRemoteFloat("b", 2f)
        val expr = a + 5f.rf

        // Replace 'a' with 'b * 2'
        val dynamicReplaced = expr.replaceNamedVariables(mapOf(a to (b * 2f.rf)))
        assertThat(dynamicReplaced.hasConstantValue).isFalse()

        // Now replace 'b' with 10
        val finalResult = dynamicReplaced.replaceNamedVariables(mapOf(b to 10f.rf))
        assertThat(finalResult.hasConstantValue).isTrue()
        assertThat(finalResult.constantValue).isEqualTo(25f)
    }

    @Test
    fun testAnimatedRemoteFloat_preservesAnimationWhenVariablesReplaced() {
        val namedInput = RemoteFloat.createNamedRemoteFloat("progress_val", 0f)
        val animSpec = floatArrayOf(0f, 1f, 2f)
        val animated = animatedRemoteFloat(namedInput, animSpec)

        val replaced = animated.replaceNamedVariables(mapOf(namedInput to 5f.rf))
        assertThat(replaced).isInstanceOf(RemoteFloat::class.java)
        val key = replaced.cacheKey as RemoteOperationCacheKey
        assertThat(key.op).isEqualTo(RemoteFloatOperationKey.Anim)
        assertThat(key.args[0]).isEqualTo(RemoteConstantCacheKey(5f))
        assertThat(key.args[1]).isEqualTo(FloatArrayCacheKey(animSpec))
    }

    @Test
    fun testAnimatedRemoteFloat_preservesIdentityWhenNoReplacements() {
        val namedInput = RemoteFloat.createNamedRemoteFloat("progress_val", 0f)
        val unrelated = RemoteFloat.createNamedRemoteFloat("unrelated", 10f)
        val animSpec = floatArrayOf(0f, 1f, 2f)
        val animated = animatedRemoteFloat(namedInput, animSpec)

        val unchanged = animated.replaceNamedVariables(emptyMap())
        assertThat(unchanged).isSameInstanceAs(animated)

        val unmatching = animated.replaceNamedVariables(mapOf(unrelated to 10f.rf))
        assertThat(unmatching).isSameInstanceAs(animated)
    }

    @Test
    fun testCubicEasing_foldsWhenAllInputsConstant() {
        val progress = RemoteFloat.createNamedRemoteFloat("progress", 0.5f)
        val cubic = cubicEasing(0.25f.rf, 0.1f.rf, 0.25f.rf, 1.0f.rf, progress)

        val replaced = cubic.replaceNamedVariables(mapOf(progress to 0.5f.rf))
        assertThat(replaced.hasConstantValue).isTrue()
    }

    @Test
    fun testCubicEasing_preservesOperationWhenInputRemainsDynamic() {
        val progress = RemoteFloat.createNamedRemoteFloat("progress", 0.5f)
        val dynamicOther = RemoteFloat.createNamedRemoteFloat("dynamic_other", 0.8f)
        val cubic = cubicEasing(0.25f.rf, 0.1f.rf, 0.25f.rf, 1.0f.rf, progress)

        val replaced = cubic.replaceNamedVariables(mapOf(progress to dynamicOther))
        assertThat(replaced.hasConstantValue).isFalse()
        assertThat(replaced.cacheKey).isInstanceOf(RemoteOperationCacheKey::class.java)
        assertThat((replaced.cacheKey as RemoteOperationCacheKey).op.name).isEqualTo("Cubic")
    }

    @Test
    fun testEvalSpline_preservesOperationWhenInputRemainsDynamic() {
        val progress = RemoteFloat.createNamedRemoteFloat("progress", 0.5f)
        val dynamicOther = RemoteFloat.createNamedRemoteFloat("dynamic_other", 0.8f)
        val controlPoints = RemoteFloatArray(listOf(0f.rf, 10f.rf, 20f.rf))
        val spline = evalSpline(controlPoints, loop = false, progress = progress)
        val splineLoop = evalSpline(controlPoints, loop = true, progress = progress)

        val replacedSpline = spline.replaceNamedVariables(mapOf(progress to dynamicOther))
        assertThat(replacedSpline.hasConstantValue).isFalse()
        assertThat(replacedSpline.cacheKey).isInstanceOf(RemoteOperationCacheKey::class.java)
        assertThat((replacedSpline.cacheKey as RemoteOperationCacheKey).op.name).isEqualTo("Spline")

        val replacedSplineLoop = splineLoop.replaceNamedVariables(mapOf(progress to dynamicOther))
        assertThat(replacedSplineLoop.hasConstantValue).isFalse()
        assertThat(replacedSplineLoop.cacheKey).isInstanceOf(RemoteOperationCacheKey::class.java)
        assertThat((replacedSplineLoop.cacheKey as RemoteOperationCacheKey).op.name)
            .isEqualTo("SplineLoop")
    }

    @Test
    fun testTweenInt_withOneOrBothColorsReplaced() {
        val tweenProgress = RemoteFloat.createNamedRemoteFloat("tween_p", 0.5f)
        val tweenColor = lerp(0xFFFF0000.toInt(), 0xFF00FF00.toInt(), tweenProgress)

        // 1. Replace only 'from' with a RemoteColor
        val resultFrom = tweenColor.transform { node ->
            if (node.constantValueOrNull == 0xFFFF0000.toInt()) {
                RemoteColor(0xFF0000FF.toInt())
            } else {
                null
            }
        }
        assertThat(resultFrom).isNotNull()

        // 2. Replace only 'to' with a RemoteColor
        val resultTo = tweenColor.transform { node ->
            if (node.constantValueOrNull == 0xFF00FF00.toInt()) {
                RemoteColor(0xFFFFFF00.toInt())
            } else {
                null
            }
        }
        assertThat(resultTo).isNotNull()

        // 3. Replace progress and evaluate
        val evaluated = resultFrom.replaceNamedVariables(mapOf(tweenProgress to 0f.rf))
        assertThat(evaluated.hasConstantValue).isTrue()
        assertThat(evaluated.constantValue).isEqualTo(0xFF0000FF.toInt())
    }

    @Test
    fun testTweenInt_withDynamicRemoteInt_throwsDescriptiveError() {
        val tweenProgress = RemoteFloat.createNamedRemoteFloat("tween_p", 0.5f)
        val tweenColor = lerp(0xFFFF0000.toInt(), 0xFF00FF00.toInt(), tweenProgress)
        val dynamicInt = RemoteInt.createNamedRemoteInt("dynamic_color", 0)

        var exceptionThrown = false
        try {
            tweenColor.transform { node ->
                if (node.constantValueOrNull == 0xFFFF0000.toInt()) {
                    dynamicInt
                } else {
                    null
                }
            }
        } catch (e: IllegalArgumentException) {
            exceptionThrown = true
            assertThat(e.message).contains("Dynamic RemoteInt cannot be used as a color")
        }
        assertThat(exceptionThrown).isTrue()
    }

    @Test
    fun testEquality_constants() {
        val f1 = 5f.rf
        val f2 = 5f.rf
        val f3 = 10f.rf

        assertThat(f1).isEqualTo(f2)
        assertThat(f1.hashCode()).isEqualTo(f2.hashCode())
        assertThat(f1).isNotEqualTo(f3)
        assertThat(f1).isEqualTo(f1)
        assertThat(f1).isNotEqualTo(null)

        val i1 = 5.ri
        val i2 = 5.ri
        val i3 = 10.ri
        assertThat(i1).isEqualTo(i2)
        assertThat(i1.hashCode()).isEqualTo(i2.hashCode())
        assertThat(i1).isNotEqualTo(i3)
        assertThat(i1).isNotEqualTo(f1)

        // Same underlying constant cacheKey (1 vs true, 10f vs 10.rdp) must still be unequal
        // across distinct RemoteValue types.
        assertThat(true.rb).isNotEqualTo(1.ri)
        assertThat(10.rdp).isNotEqualTo(10f.rf)

        val dp1 = 10.rdp
        val dp2 = 10.rdp
        assertThat(dp1).isEqualTo(dp2)
        assertThat(dp1.hashCode()).isEqualTo(dp2.hashCode())

        val mutable1 = MutableRemoteFloat(1f)
        val mutable2 = MutableRemoteFloat(1f)
        assertThat(mutable1).isNotEqualTo(mutable2)

        val s1 = "hello".rs
        val s2 = "hello".rs
        val s3 = "world".rs
        assertThat(s1).isEqualTo(s2)
        assertThat(s1.hashCode()).isEqualTo(s2.hashCode())
        assertThat(s1).isNotEqualTo(s3)

        val b1 = true.rb
        val b2 = true.rb
        val b3 = false.rb
        assertThat(b1).isEqualTo(b2)
        assertThat(b1.hashCode()).isEqualTo(b2.hashCode())
        assertThat(b1).isNotEqualTo(b3)
    }

    @Test
    fun testEquality_dynamicExpressions() {
        val a = RemoteFloat.createNamedRemoteFloat("a", 1f)
        val b = RemoteFloat.createNamedRemoteFloat("b", 2f)
        val c = RemoteFloat.createNamedRemoteFloat("c", 3f)

        val expr1 = (a + b) * 10f.rf
        val expr2 = (a + b) * 10f.rf
        val expr3 = (a + c) * 10f.rf
        val expr4 = (a + b) * 20f.rf

        assertThat(expr1).isEqualTo(expr2)
        assertThat(expr1.hashCode()).isEqualTo(expr2.hashCode())
        assertThat(expr1).isNotEqualTo(expr3)
        assertThat(expr1).isNotEqualTo(expr4)

        // Constant vs dynamic
        val constExpr = 30f.rf
        assertThat(expr1).isNotEqualTo(constExpr)
        assertThat(constExpr).isNotEqualTo(expr1)
    }

    @Test
    fun testSelectBoolean_reconstruction() {
        val cond = RemoteBoolean.createNamedRemoteBoolean("cond", true)
        val selected = cond.select(true.rb, false.rb)

        val replaced = selected.replaceNamedVariables(mapOf(cond to false.rb))
        assertThat(replaced.hasConstantValue).isTrue()
        assertThat(replaced.constantValue).isFalse()

        // When branches remain dynamic
        val b1 = RemoteBoolean.createNamedRemoteBoolean("b1", true)
        val b2 = RemoteBoolean.createNamedRemoteBoolean("b2", false)
        val selectedDynamic = cond.select(b1, b2)
        val replacedDynamic = selectedDynamic.replaceNamedVariables(mapOf(cond to false.rb))
        assertThat(replacedDynamic.hasConstantValue).isFalse()
        assertThat(replacedDynamic).isEqualTo(b2)
    }

    @Test
    fun testToDp_reconstruction() {
        val floatPx = RemoteFloat.createNamedRemoteFloat("px", 100f)
        val dpVal = floatPx.toRemoteDp()

        val dynamicOther = RemoteFloat.createNamedRemoteFloat("px2", 200f)
        val replaced = dpVal.replaceNamedVariables(mapOf(floatPx to dynamicOther))
        assertThat(replaced).isInstanceOf(RemoteDp::class.java)
        assertThat(replaced.value.cacheKey).isInstanceOf(RemoteOperationCacheKey::class.java)
        assertThat((replaced.value.cacheKey as RemoteOperationCacheKey).op.name).isEqualTo("ToDp")
    }

    @Test
    fun testColorComponent_reconstruction() {
        val namedColor = RemoteColor.createNamedRemoteColor("color", 0xFFFF0000.toInt())
        val alpha = namedColor.alpha

        val replaced =
            alpha.replaceNamedVariables(mapOf(namedColor to RemoteColor(0xFF0000FF.toInt())))
        assertThat(replaced.hasConstantValue).isTrue()
        assertThat(replaced.constantValue).isEqualTo(1.0f)
    }

    @Test
    fun testSubstring1Arg_reconstruction() {
        val namedStr = RemoteString.createNamedRemoteString("s", "HelloWorld")
        val sub = namedStr.substring(5.ri)

        val replaced = sub.replaceNamedVariables(mapOf(namedStr to "HelloAndroid".rs))
        assertThat(replaced.hasConstantValue).isTrue()
        assertThat(replaced.constantValue).isEqualTo("Android")
    }

    @Test
    fun testFloatArray_reconstruction() {
        val namedFloat = RemoteFloat.createNamedRemoteFloat("f", 10f)
        val array = RemoteFloatArray(listOf(1f.rf, namedFloat, 3f.rf))
        val index = RemoteInt.createNamedRemoteInt("idx", 0)
        val element = array[index]

        val replaced = element.replaceNamedVariables(mapOf(index to 1.ri, namedFloat to 20f.rf))
        assertThat(replaced.hasConstantValue).isTrue()
        assertThat(replaced.constantValue).isEqualTo(20f)
    }

    @Test
    fun testRemoteMatrix3x3_reconstruction() {
        val angle = RemoteFloat.createNamedRemoteFloat("angle", 45f)
        val matrix = RemoteMatrix3x3.createRotate(angle)

        val replaced = matrix.replaceNamedVariables(mapOf(angle to 90f.rf))
        assertThat(replaced).isInstanceOf(RemoteMatrix3x3::class.java)
        assertThat(replaced.cacheKey).isInstanceOf(RemoteOperationCacheKey::class.java)
        assertThat((replaced.cacheKey as RemoteOperationCacheKey).op.name).isEqualTo("ROTATE")
    }

    enum class TestEnum {
        First,
        Second,
    }

    enum class OtherTestEnum {
        Alpha,
        Beta,
    }

    @Test
    fun testRemoteEnumToString_reconstruction() {
        val namedInt = RemoteInt.createNamedRemoteInt("enum_ord", 0)
        val entries = kotlin.enums.enumEntries<TestEnum>()
        val remoteEnum = RemoteEnum(namedInt, entries)
        val str = remoteEnum.toRemoteString()

        val replaced = str.replaceNamedVariables(mapOf(remoteEnum to RemoteEnum(TestEnum.Second)))
        assertThat(replaced.hasConstantValue).isTrue()
        assertThat(replaced.constantValue).isEqualTo("Second")
    }

    @Test
    fun testFromAHSV_reconstruction() {
        val h = RemoteFloat.createNamedRemoteFloat("h", 0.5f)
        val color = RemoteColor.fromAHSV(255, h, 1f.rf, 1f.rf)

        val replaced = color.replaceNamedVariables(mapOf(h to 0.25f.rf))
        assertThat(replaced.hasConstantValue).isTrue()
    }

    @Test
    fun testRemoteMutableFloatArray_transform() {
        val mutableArray = RemoteMutableFloatArray(10)
        val index = RemoteInt.createNamedRemoteInt("idx", 0)
        val element = mutableArray[index]

        val replaced = element.replaceNamedVariables(mapOf(index to 1.ri))
        assertThat(replaced).isInstanceOf(RemoteFloat::class.java)
    }

    @Test
    fun testRemoteMutableFloatArray_statePreservedAcrossTransform() {
        val array = RemoteMutableFloatArray(5)
        array[0] = 42f.rf
        val index = RemoteInt.createNamedRemoteInt("idx", 0)
        val element = array[index]

        val replaced = element.replaceNamedVariables(mapOf(index to 0.ri))
        assertThat(replaced.hasConstantValue).isTrue()
        assertThat(replaced.constantValue).isEqualTo(42f)
    }

    @Test
    fun testRemoteMutableFloatArray_identityPreservedAcrossTransform() {
        val array = RemoteMutableFloatArray(5)
        val index = RemoteInt.createNamedRemoteInt("idx", 0)
        val element = array[index]

        // Transform with unrelated replacement so the expression args shouldn't change
        val otherVar = RemoteInt.createNamedRemoteInt("other", 1)
        val replaced = element.replaceNamedVariables(mapOf(otherVar to 2.ri))

        // Since the expression arguments didn't change, the resulting operation should reuse the
        // same array
        val arrayArg = (replaced.cacheKey as RemoteOperationCacheKey).args[0]
        assertThat(arrayArg).isSameInstanceAs(array.cacheKey)
    }

    @Test
    fun testContextVariable_inExpression_transform() {
        val time =
            RemoteFloat(constantValueOrNull = null, cacheKey = RemoteStateIdKey(100)) {
                floatArrayOf(Utils.asNan(100))
            }
        val offset = RemoteFloat.createNamedRemoteFloat("offset", 5f)
        val expr = time + offset

        val replaced = expr.replaceNamedVariables(mapOf(offset to 10f.rf))
        assertThat(replaced).isNotNull()
    }

    @Test
    fun testComponentVariable_inExpression_transform() {
        val compWidth =
            RemoteFloat(
                constantValueOrNull = null,
                cacheKey = RemoteComponentCacheKey(1, "width"),
            ) {
                floatArrayOf(1f)
            }
        val scale = RemoteFloat.createNamedRemoteFloat("scale", 2f)
        val expr = compWidth * scale

        val replaced = expr.replaceNamedVariables(mapOf(scale to 3f.rf))
        assertThat(replaced).isNotNull()
    }

    @Test
    fun testInstanceKey_inExpression_transform() {
        val customKeyFloat =
            RemoteFloat(constantValueOrNull = null, cacheKey = RemoteStateInstanceKey()) {
                floatArrayOf(1f)
            }
        val scale = RemoteFloat.createNamedRemoteFloat("scale", 2f)
        val expr = customKeyFloat * scale

        val replaced = expr.replaceNamedVariables(mapOf(scale to 3f.rf))
        assertThat(replaced).isNotNull()
    }

    @Test
    fun testEnumConstant_inExpression_transform() {
        val enumState = RemoteEnum(TestEnum.First)
        val str = enumState.toRemoteString()
        val suffix = RemoteString.createNamedRemoteString("suffix", "!")
        val expr = str + suffix

        val replaced = expr.replaceNamedVariables(mapOf(suffix to "?".rs))
        assertThat(replaced).isNotNull()
    }

    @Test
    fun testClamp_foldsWithCorrectArgumentOrder() {
        val value = RemoteFloat.createNamedRemoteFloat("val", 5f)
        val clamped = clamp(value = value, min = 10f.rf, max = 20f.rf)

        val belowMin = clamped.replaceNamedVariables(mapOf(value to 5f.rf))
        assertThat(belowMin.hasConstantValue).isTrue()
        assertThat(belowMin.constantValue).isEqualTo(10f)

        val inRange = clamped.replaceNamedVariables(mapOf(value to 15f.rf))
        assertThat(inRange.hasConstantValue).isTrue()
        assertThat(inRange.constantValue).isEqualTo(15f)

        val aboveMax = clamped.replaceNamedVariables(mapOf(value to 25f.rf))
        assertThat(aboveMax.hasConstantValue).isTrue()
        assertThat(aboveMax.constantValue).isEqualTo(20f)

        val clampedFloatBounds = clamp(value = value, min = 10f, max = 20f)
        val floatBoundsInRange = clampedFloatBounds.replaceNamedVariables(mapOf(value to 15f.rf))
        assertThat(floatBoundsInRange.hasConstantValue).isTrue()
        assertThat(floatBoundsInRange.constantValue).isEqualTo(15f)
    }

    @Test
    fun testClamp_preservesArgumentOrderWhenInputRemainsDynamic() {
        val value = RemoteFloat.createNamedRemoteFloat("val", 5f)
        val otherValue = RemoteFloat.createNamedRemoteFloat("other_val", 8f)
        val clamped = clamp(value = value, min = 10f.rf, max = 20f.rf)

        val replaced = clamped.replaceNamedVariables(mapOf(value to otherValue))
        assertThat(replaced.hasConstantValue).isFalse()
        assertThat(replaced).isEqualTo(clamp(value = otherValue, min = 10f.rf, max = 20f.rf))
        val key = replaced.cacheKey as RemoteOperationCacheKey
        assertThat(key.op).isEqualTo(RemoteFloatOperationKey.Clamp)
        assertThat(key.args[0]).isEqualTo(RemoteConstantCacheKey(10f))
        assertThat(key.args[1]).isEqualTo(RemoteConstantCacheKey(20f))
        assertThat(key.args[2]).isEqualTo(otherValue.cacheKey)
    }

    @Test
    fun testComparisonSelectAndBooleanOps_partialTransformDoesNotThrowClassCastException() {
        val a = RemoteFloat.createNamedRemoteFloat("a", 1f)
        val b = RemoteFloat.createNamedRemoteFloat("b", 5f)
        val c = RemoteFloat.createNamedRemoteFloat("c", 9f)

        // Partial dynamic replacement triggers Compare*.reconstruct inside Select and boolean ops.
        val floatLtSelect = a.isLessThan(b).select(100f.rf, 200f.rf)
        val transformedFloatLt = floatLtSelect.replaceNamedVariables(mapOf(a to c))
        assertThat(transformedFloatLt).isEqualTo(c.isLessThan(b).select(100f.rf, 200f.rf))
        assertThat(
                transformedFloatLt
                    .replaceNamedVariables(mapOf(c to 2f.rf, b to 5f.rf))
                    .constantValue
            )
            .isEqualTo(100f)

        val floatEqSelect = a.isEqualTo(b).select(100f.rf, 200f.rf)
        val transformedFloatEq = floatEqSelect.replaceNamedVariables(mapOf(a to c))
        assertThat(transformedFloatEq).isEqualTo(c.isEqualTo(b).select(100f.rf, 200f.rf))
        assertThat(
                transformedFloatEq
                    .replaceNamedVariables(mapOf(c to 5f.rf, b to 5f.rf))
                    .constantValue
            )
            .isEqualTo(100f)

        val negatedCmp = !(a.isLessThan(b))
        val transformedNegated = negatedCmp.replaceNamedVariables(mapOf(a to c))
        assertThat(transformedNegated).isEqualTo(!(c.isLessThan(b)))

        val strCmpSelect = a.isLessThan(b).select("lt".rs, "ge".rs)
        val transformedStrSelect = strCmpSelect.replaceNamedVariables(mapOf(a to c))
        assertThat(transformedStrSelect).isEqualTo(c.isLessThan(b).select("lt".rs, "ge".rs))

        val ia = RemoteInt.createNamedRemoteInt("ia", 1)
        val ib = RemoteInt.createNamedRemoteInt("ib", 5)
        val ic = RemoteInt.createNamedRemoteInt("ic", 9)

        val intLtSelect = ia.isLessThan(ib).select(10.ri, 20.ri)
        val transformedIntLt = intLtSelect.replaceNamedVariables(mapOf(ia to ic))
        assertThat(transformedIntLt).isEqualTo(ic.isLessThan(ib).select(10.ri, 20.ri))

        val intEqSelect = ia.isEqualTo(ib).select(10.ri, 20.ri)
        val transformedIntEq = intEqSelect.replaceNamedVariables(mapOf(ia to ic))
        assertThat(transformedIntEq).isEqualTo(ic.isEqualTo(ib).select(10.ri, 20.ri))
    }

    @Test
    fun testRemoteIntComparison_combinedWithBooleanOps_transform() {
        val a = RemoteInt.createNamedRemoteInt("a", 0)
        val b = RemoteInt.createNamedRemoteInt("b", 0)

        val orExpr = a.isEqualTo(1.ri) or b.isEqualTo(2.ri)
        val orTrue = orExpr.replaceNamedVariables(mapOf(a to 1.ri, b to 0.ri))
        assertThat(orTrue.hasConstantValue).isTrue()
        assertThat(orTrue.constantValue).isTrue()

        val orFalse = orExpr.replaceNamedVariables(mapOf(a to 0.ri, b to 0.ri))
        assertThat(orFalse.hasConstantValue).isTrue()
        assertThat(orFalse.constantValue).isFalse()

        // Partial replacement: one side remains dynamic
        val otherA = RemoteInt.createNamedRemoteInt("other_a", 0)
        val orDynamic = orExpr.replaceNamedVariables(mapOf(a to otherA))
        assertThat(orDynamic.hasConstantValue).isFalse()
        assertThat(orDynamic).isEqualTo(otherA.isEqualTo(1.ri) or b.isEqualTo(2.ri))

        // All six int comparison operators combined with boolean ops and select
        val combined =
            (a.isNotEqualTo(0.ri) and a.isLessThan(10.ri)) or
                (a.isLessThanOrEqualTo(5.ri) xor a.isGreaterThan(3.ri)) or
                !a.isGreaterThanOrEqualTo(20.ri)
        val selected = combined.select("yes".rs, "no".rs)
        val evaluated = selected.replaceNamedVariables(mapOf(a to 4.ri))
        assertThat(evaluated.hasConstantValue).isTrue()
        assertThat(evaluated.constantValue).isEqualTo("yes")
    }

    @Test
    fun testRemoteFloatComparison_combinedWithBooleanOps_transform() {
        val x = RemoteFloat.createNamedRemoteFloat("x", 0f)
        val y = RemoteFloat.createNamedRemoteFloat("y", 0f)

        val orExpr = x.isLessThan(5f.rf) or y.isGreaterThan(10f.rf)
        val orTrue = orExpr.replaceNamedVariables(mapOf(x to 2f.rf, y to 0f.rf))
        assertThat(orTrue.hasConstantValue).isTrue()
        assertThat(orTrue.constantValue).isTrue()

        val orFalse = orExpr.replaceNamedVariables(mapOf(x to 6f.rf, y to 5f.rf))
        assertThat(orFalse.hasConstantValue).isTrue()
        assertThat(orFalse.constantValue).isFalse()

        val otherX = RemoteFloat.createNamedRemoteFloat("other_x", 0f)
        val orDynamic = orExpr.replaceNamedVariables(mapOf(x to otherX))
        assertThat(orDynamic.hasConstantValue).isFalse()
        assertThat(orDynamic).isEqualTo(otherX.isLessThan(5f.rf) or y.isGreaterThan(10f.rf))

        val allOps =
            (x.isEqualTo(1f.rf) or x.isNotEqualTo(2f.rf)) and
                (x.isLessThanOrEqualTo(5f.rf) and x.isGreaterThanOrEqualTo(0f.rf))
        val evaluated = allOps.replaceNamedVariables(mapOf(x to 1f.rf))
        assertThat(evaluated.hasConstantValue).isTrue()
        assertThat(evaluated.constantValue).isTrue()
    }

    @Test
    fun testRemoteStringIsEmptyAndIsNotEmpty_combinedWithBooleanOps_transform() {
        val s1 = RemoteString.createNamedRemoteString("s1", "")
        val s2 = RemoteString.createNamedRemoteString("s2", "abc")

        val expr = s1.isEmpty or s2.isNotEmpty
        val bothFalse = expr.replaceNamedVariables(mapOf(s1 to "nonempty".rs, s2 to "".rs))
        assertThat(bothFalse.hasConstantValue).isTrue()
        assertThat(bothFalse.constantValue).isFalse()

        val oneTrue = expr.replaceNamedVariables(mapOf(s1 to "".rs, s2 to "".rs))
        assertThat(oneTrue.hasConstantValue).isTrue()
        assertThat(oneTrue.constantValue).isTrue()

        val otherS1 = RemoteString.createNamedRemoteString("other_s1", "")
        val dynamic = expr.replaceNamedVariables(mapOf(s1 to otherS1))
        assertThat(dynamic.hasConstantValue).isFalse()
        assertThat(dynamic).isEqualTo(otherS1.isEmpty or s2.isNotEmpty)
    }

    @Test
    fun testRemoteBoolean_toRemoteInt_transform() {
        val flag = RemoteBoolean.createNamedRemoteBoolean("flag", false)
        val expr = flag.toRemoteInt() * 10.ri + 5.ri

        val whenTrue = expr.replaceNamedVariables(mapOf(flag to true.rb))
        assertThat(whenTrue.hasConstantValue).isTrue()
        assertThat(whenTrue.constantValue).isEqualTo(15)

        val whenFalse = expr.replaceNamedVariables(mapOf(flag to false.rb))
        assertThat(whenFalse.hasConstantValue).isTrue()
        assertThat(whenFalse.constantValue).isEqualTo(5)
    }

    @Test
    fun testRemoteEnum_namedAndBackingInt_transform() {
        val namedEnum = RemoteEnum.createNamedRemoteEnum("mode", TestEnum.First)
        val mappedInt = namedEnum.toRemoteInt { if (it == TestEnum.First) 10.ri else 20.ri }
        val replacedInt =
            mappedInt.replaceNamedVariables(mapOf(namedEnum to RemoteEnum(TestEnum.Second)))
        assertThat(replacedInt.hasConstantValue).isTrue()
        assertThat(replacedInt.constantValue).isEqualTo(20)

        val ordinalExpr = namedEnum.ordinal + 5.ri
        val replacedOrd =
            ordinalExpr.replaceNamedVariables(mapOf(namedEnum to RemoteEnum(TestEnum.Second)))
        assertThat(replacedOrd.hasConstantValue).isTrue()
        assertThat(replacedOrd.constantValue).isEqualTo(6)

        // Replacing a variable inside an expression-backed RemoteEnum
        val backingInt = RemoteInt.createNamedRemoteInt("backing_ord", 0)
        val wrappedEnum = RemoteEnum(backingInt + 1.ri, TestEnum.entries)
        val replacedEnum = wrappedEnum.replaceNamedVariables(mapOf(backingInt to 0.ri))
        assertThat(replacedEnum.hasConstantValue).isTrue()
        assertThat(replacedEnum.constantValue).isEqualTo(TestEnum.Second)

        // Replacing a named RemoteInt wrapped directly in RemoteEnum(namedInt, entries)
        val directWrapped = RemoteEnum(backingInt, TestEnum.entries)
        val replacedDirect = directWrapped.replaceNamedVariables(mapOf(backingInt to 1.ri))
        assertThat(replacedDirect.hasConstantValue).isTrue()
        assertThat(replacedDirect.constantValue).isEqualTo(TestEnum.Second)
    }

    @Test
    fun testTransform_sameIdKeyUsedAsBothFloatAndInt() {
        val floatLeaf = RemoteFloat.createForId(Utils.asNan(42))
        val intLeaf = RemoteInt.createForId(42L + 0x100000000L)
        val expr = floatLeaf + (intLeaf and 1.ri).toRemoteFloat()

        val remapped = expr.transform { node ->
            val key = node.cacheKey
            if (key is RemoteStateIdKey && key.id == 42) {
                when (node) {
                    is RemoteFloat -> RemoteFloat.createForId(Utils.asNan(99))
                    is RemoteInt -> RemoteInt.createForId(99L + 0x100000000L)
                    else -> null
                }
            } else {
                null
            }
        }

        assertThat(remapped.cacheKey.toDebugString())
            .isEqualTo("context:#99 + (context:#99 and 1).toRemoteFloat()")
    }

    @Test
    fun testTransform_sameNamedKeyUsedAsBothBooleanAndInt() {
        val flag = RemoteBoolean.createNamedRemoteBoolean("flag", false)
        val other = RemoteBoolean.createNamedRemoteBoolean("other", true)
        val expr = flag.select(1f.rf, 2f.rf) + (flag.intValue and 3.ri).toRemoteFloat()

        val transformed = expr.transform { node -> if (node == flag) other else null }

        assertThat(transformed.cacheKey.toDebugString())
            .isEqualTo("(user:other ? 1.0 : 2.0) + (user:flag and 3).toRemoteFloat()")
    }

    @Test
    fun testTransform_repeatedSameTypeIdLeafVisitedOnce() {
        val x = RemoteFloat.createForId(Utils.asNan(42))
        val expr = sin(x) * cos(x)
        var visits = 0

        val transformed = expr.transform { node ->
            val key = node.cacheKey
            if (key is RemoteStateIdKey && key.id == 42) {
                visits++
                RemoteFloat.createForId(Utils.asNan(99))
            } else {
                null
            }
        }

        assertThat(visits).isEqualTo(1)
        assertThat(transformed.cacheKey.toDebugString())
            .isEqualTo("sin(context:#99) * cos(context:#99)")
    }

    @Test
    fun testTransform_constantUrlUsedAsBothImageBitmapAndString() {
        val url = "https://example.com/a.png"
        val otherUrl = "https://example.com/b.png"
        val img = RemoteImageBitmap(url)
        val str = RemoteString(url)
        val fallback = RemoteString.createNamedRemoteString("fallback", "fb")
        val otherFallback = RemoteString.createNamedRemoteString("other_fb", "fb2")

        // Order 1: RemoteImageBitmap(url) visited before RemoteString(url).
        val imgFirst = selectIfGt(img.width, 0f.rf, str, fallback)
        val imgFirstReplaced = imgFirst.transform { node ->
            if (node == fallback) otherFallback else null
        }
        assertThat(imgFirstReplaced.cacheKey.toDebugString())
            .isEqualTo("\"$url\".width > 0.0 ? \"$url\" : user:other_fb")

        // Order 2: RemoteString(url) visited before RemoteImageBitmap(url).
        val strFirst = str + selectIfGt(img.width, 0f.rf, ":ok".rs, fallback)
        val strFirstReplaced = strFirst.transform { node ->
            if (node == fallback) otherFallback else null
        }
        assertThat(strFirstReplaced.cacheKey.toDebugString())
            .isEqualTo("\"$url\" + (\"$url\".width > 0.0 ? \":ok\" : user:other_fb)")

        // Replacing only the bitmap leaves the same-URL RemoteString untouched, and vice versa.
        val bitmapReplaced = imgFirst.transform { node ->
            if (node == img) RemoteImageBitmap(otherUrl) else null
        }
        assertThat(bitmapReplaced.cacheKey.toDebugString())
            .isEqualTo("\"$otherUrl\".width > 0.0 ? \"$url\" : user:fallback")

        val stringReplaced = strFirst.transform { node ->
            if (node == str) otherUrl.rs else null
        }
        assertThat(stringReplaced.cacheKey.toDebugString())
            .isEqualTo("\"$otherUrl\" + (\"$url\".width > 0.0 ? \":ok\" : user:fallback)")
    }

    @Test
    fun testTransform_polymorphicFloatArrayGetWithSameIdFloatAndInt() {
        val arr = RemoteFloatArray(listOf(10f.rf, 20f.rf, 30f.rf))
        val floatLeaf = RemoteFloat.createForId(Utils.asNan(42))
        val intLeaf = RemoteInt.createForId(42L + 0x100000000L)

        // Use a non-linear combination so construction-time additive peepholes do not collapse
        // arr[floatLeaf] and arr[intLeaf] before transform() runs.
        val direct = arr[floatLeaf] * arr[floatLeaf] + arr[intLeaf]
        val foldedDirect = direct.transform { node ->
            val key = node.cacheKey
            if (key is RemoteStateIdKey && key.id == 42) {
                when (node) {
                    is RemoteFloat -> 0f.rf
                    is RemoteInt -> 2.ri
                    else -> null
                }
            } else {
                null
            }
        }
        assertThat(foldedDirect.hasConstantValue).isTrue()
        assertThat(foldedDirect.constantValue).isEqualTo(130f)

        // Nested operations above polymorphic ops must also remain distinct.
        val floatPlusOne = arr[floatLeaf] + 1f.rf
        val intPlusOne = arr[intLeaf] + 1f.rf
        val nested = floatPlusOne * floatPlusOne + intPlusOne
        val foldedNested = nested.transform { node ->
            val key = node.cacheKey
            if (key is RemoteStateIdKey && key.id == 42) {
                when (node) {
                    is RemoteFloat -> 0f.rf
                    is RemoteInt -> 2.ri
                    else -> null
                }
            } else {
                null
            }
        }
        assertThat(foldedNested.hasConstantValue).isTrue()
        assertThat(foldedNested.constantValue).isEqualTo(152f)

        val remapped = direct.transform { node ->
            val key = node.cacheKey
            if (key is RemoteStateIdKey && key.id == 42) {
                when (node) {
                    is RemoteFloat -> RemoteFloat.createForId(Utils.asNan(99))
                    is RemoteInt -> RemoteInt.createForId(88L + 0x100000000L)
                    else -> null
                }
            } else {
                null
            }
        }
        assertThat(remapped.cacheKey.toDebugString())
            .isEqualTo(
                "arrayOf(10.0, 20.0, 30.0)[context:#99] * " +
                    "arrayOf(10.0, 20.0, 30.0)[context:#99] + " +
                    "arrayOf(10.0, 20.0, 30.0)[context:#88]"
            )
    }

    @Test
    fun testTransform_polymorphicIntArrayGetWithSameIdFloatAndInt() {
        val arr = RemoteIntArray(listOf(10.ri, 20.ri, 30.ri))
        val floatLeaf = RemoteFloat.createForId(Utils.asNan(42))
        val intLeaf = RemoteInt.createForId(42L + 0x100000000L)

        val expr = arr[floatLeaf] * arr[floatLeaf] + arr[intLeaf]
        val folded = expr.transform { node ->
            val key = node.cacheKey
            if (key is RemoteStateIdKey && key.id == 42) {
                when (node) {
                    is RemoteFloat -> 0f.rf
                    is RemoteInt -> 2.ri
                    else -> null
                }
            } else {
                null
            }
        }

        assertThat(folded.hasConstantValue).isTrue()
        assertThat(folded.constantValue).isEqualTo(130)
    }

    @Test
    fun testTransform_polymorphicStringSelectIfWithSameIdFloatAndInt() {
        val fA = RemoteFloat.createForId(Utils.asNan(42))
        val fB = RemoteFloat.createForId(Utils.asNan(43))
        val iA = RemoteInt.createForId(42L + 0x100000000L)
        val iB = RemoteInt.createForId(43L + 0x100000000L)

        val expr =
            selectIfLt(fA, fB, "lt".rs, "ge".rs) + ":".rs + selectIfLt(iA, iB, "lt".rs, "ge".rs)
        val folded = expr.transform { node ->
            val key = node.cacheKey as? RemoteStateIdKey ?: return@transform null
            when {
                key.id == 42 && node is RemoteFloat -> 1f.rf
                key.id == 43 && node is RemoteFloat -> 2f.rf
                key.id == 42 && node is RemoteInt -> 5.ri
                key.id == 43 && node is RemoteInt -> 2.ri
                else -> null
            }
        }

        assertThat(folded.hasConstantValue).isTrue()
        assertThat(folded.constantValue).isEqualTo("lt:ge")
    }

    @Test
    fun testTransform_distinctEnumTypesSharingSameIdNameAndOperation() {
        // 1. Distinct RemoteEnum types sharing a RemoteStateIdKey.
        val idEnumA = RemoteEnum.createForId<TestEnum>(42)
        val idEnumB = RemoteEnum.createForId<OtherTestEnum>(42)
        val idExpr = idEnumA.toRemoteString() + ":".rs + idEnumB.toRemoteString()
        val foldedId = idExpr.transform { node ->
            when (node) {
                idEnumA -> RemoteEnum(TestEnum.First)
                idEnumB -> RemoteEnum(OtherTestEnum.Beta)
                else -> null
            }
        }
        assertThat(foldedId.hasConstantValue).isTrue()
        assertThat(foldedId.constantValue).isEqualTo("First:Beta")

        val idOrdinalExpr = idEnumA.ordinal * idEnumA.ordinal + idEnumB.ordinal
        val foldedIdOrdinal = idOrdinalExpr.transform { node ->
            when (node) {
                idEnumA -> RemoteEnum(TestEnum.First)
                idEnumB -> RemoteEnum(OtherTestEnum.Beta)
                else -> null
            }
        }
        assertThat(foldedIdOrdinal.hasConstantValue).isTrue()
        assertThat(foldedIdOrdinal.constantValue).isEqualTo(1)

        // 2. Distinct RemoteEnum types sharing a RemoteNamedCacheKey.
        val namedEnumA = RemoteEnum.createNamedRemoteEnum("mode", TestEnum.First)
        val namedEnumB = RemoteEnum.createNamedRemoteEnum("mode", OtherTestEnum.Alpha)
        val namedExpr = namedEnumA.toRemoteString() + ":".rs + namedEnumB.toRemoteString()
        val foldedNamed = namedExpr.transform { node ->
            when (node) {
                namedEnumA -> RemoteEnum(TestEnum.Second)
                namedEnumB -> RemoteEnum(OtherTestEnum.Alpha)
                else -> null
            }
        }
        assertThat(foldedNamed.hasConstantValue).isTrue()
        assertThat(foldedNamed.constantValue).isEqualTo("Second:Alpha")

        // 3. Distinct RemoteEnum types sharing EnumOperationKey.RemoteEnum on the same operand.
        val backingOrd = RemoteInt.createNamedRemoteInt("ord", 0)
        val baseInt = backingOrd + 1.ri
        val opEnumA = RemoteEnum(baseInt, TestEnum.entries)
        val opEnumB = RemoteEnum(baseInt, OtherTestEnum.entries)
        val opExpr = opEnumA.toRemoteString() + ":".rs + opEnumB.toRemoteString()
        val foldedOp = opExpr.transform { node ->
            when (node) {
                opEnumA -> RemoteEnum(TestEnum.First)
                backingOrd -> 0.ri
                else -> null
            }
        }
        assertThat(foldedOp.hasConstantValue).isTrue()
        assertThat(foldedOp.constantValue).isEqualTo("First:Beta")
    }

    @Test
    fun testTransform_mutableAndImmutableSameIdRemainDistinct() {
        val mutableFloat = MutableRemoteFloat.createMutableForId(Utils.asNan(42))
        val immutableFloat = RemoteFloat.createForId(Utils.asNan(42))
        val expr = sin(mutableFloat) * sin(mutableFloat) + sin(immutableFloat)

        var mutableVisits = 0
        val remapped = expr.transform { node ->
            if (node is MutableRemoteFloat) {
                mutableVisits++
                RemoteFloat.createForId(Utils.asNan(99))
            } else {
                null
            }
        }
        assertThat(mutableVisits).isEqualTo(1)
        assertThat(remapped.cacheKey.toDebugString())
            .isEqualTo("sin(context:#99) * sin(context:#99) + sin(context:#42)")

        // Replacing mutableFloat with immutableFloat (same ID, different mutability) must rebuild.
        val pairExpr = sin(mutableFloat) + cos(immutableFloat)
        val frozen = pairExpr.transform { node ->
            if (node is MutableRemoteFloat) immutableFloat else null
        }
        val leftArg =
            ((frozen.cacheKey as RemoteOperationCacheKey).args[0] as RemoteOperationCacheKey)
                .args[0]
                as BaseRemoteStateCacheKey
        assertThat(leftArg.getState()).isNotInstanceOf(MutableRemoteValue::class.java)

        // MutableRemote* vs immutable Remote* sharing a RemoteNamedCacheKey must remain distinct.
        val immutableImg =
            RemoteImageBitmap.createNamedRemoteImageBitmap("avatar", "https://example.com/a.png")
        val mutableImg =
            MutableRemoteImageBitmap(
                constantValueOrNull = null,
                cacheKey = RemoteNamedCacheKey(RemoteValue.Domain.User, "avatar"),
            ) {
                RemoteBitmapId(1)
            }
        val imgExpr = mutableImg.width * mutableImg.width + immutableImg.width
        val remappedImg = imgExpr.transform { node ->
            if (node is MutableRemoteImageBitmap) {
                RemoteImageBitmap("https://example.com/mut.png")
            } else {
                null
            }
        }
        assertThat(remappedImg.cacheKey.toDebugString())
            .isEqualTo(
                "\"https://example.com/mut.png\".width * \"https://example.com/mut.png\".width + " +
                    "user:avatar.width"
            )
    }

    @Test
    fun testTransform_sharedOperationWithIdenticalChildTypesVisitedOnce() {
        val x = RemoteFloat.createForId(Utils.asNan(42))
        val sub = sin(x) + 1f.rf
        val sharedInstanceExpr = sub * sub
        var leafVisits = 0
        var sinVisits = 0

        val transformedShared = sharedInstanceExpr.transform { node ->
            val key = node.cacheKey
            if (key is RemoteStateIdKey && key.id == 42) {
                leafVisits++
                RemoteFloat.createForId(Utils.asNan(99))
            } else if (key is RemoteOperationCacheKey && key.op == RemoteFloatOperationKey.Sin) {
                sinVisits++
                null
            } else {
                null
            }
        }
        assertThat(leafVisits).isEqualTo(1)
        assertThat(sinVisits).isEqualTo(1)
        assertThat(transformedShared.cacheKey.toDebugString())
            .isEqualTo("(sin(context:#99) + 1.0) * (sin(context:#99) + 1.0)")

        // Separately constructed sub-expressions visit each distinct operation instance once while
        // still visiting their shared leaf once.
        val duplicateExpr = (sin(x) + 1f.rf) * (sin(x) + 1f.rf)
        leafVisits = 0
        sinVisits = 0
        val transformedDuplicate = duplicateExpr.transform { node ->
            val key = node.cacheKey
            if (key is RemoteStateIdKey && key.id == 42) {
                leafVisits++
                RemoteFloat.createForId(Utils.asNan(99))
            } else if (key is RemoteOperationCacheKey && key.op == RemoteFloatOperationKey.Sin) {
                sinVisits++
                null
            } else {
                null
            }
        }
        assertThat(leafVisits).isEqualTo(1)
        assertThat(sinVisits).isEqualTo(2)
        assertThat(transformedDuplicate.cacheKey.toDebugString())
            .isEqualTo("(sin(context:#99) + 1.0) * (sin(context:#99) + 1.0)")
    }

    @Test(timeout = 10_000)
    fun testTransform_deepDiamondDagIsLinear() {
        fun buildDiamond(depth: Int, leaf: RemoteFloat): RemoteFloat {
            var cur = leaf
            repeat(depth) { cur = sin(cur) + cos(cur) }
            return cur
        }

        val leaf = RemoteFloat.createForId(Utils.asNan(42))
        val diamond = buildDiamond(depth = 60, leaf = leaf)
        var totalVisits = 0
        var leafVisits = 0

        val transformed = diamond.transform { node ->
            totalVisits++
            val key = node.cacheKey
            if (key is RemoteStateIdKey && key.id == 42) {
                leafVisits++
                RemoteFloat.createForId(Utils.asNan(99))
            } else {
                null
            }
        }
        assertThat(leafVisits).isEqualTo(1)
        assertThat(totalVisits).isEqualTo(1 + 3 * 60)
        assertThat(transformed).isNotSameInstanceAs(diamond)

        // Two separately constructed diamonds sharing a leaf still traverse in linear time.
        val d1 = buildDiamond(depth = 60, leaf = leaf)
        val d2 = buildDiamond(depth = 60, leaf = leaf)
        val combined = sin(d1) + cos(d2)
        var combinedVisits = 0
        val unchanged = combined.transform {
            combinedVisits++
            null
        }
        assertThat(combinedVisits).isEqualTo(1 + 2 * (3 * 60) + 3)
        assertThat(unchanged).isSameInstanceAs(combined)
    }

    @Test
    fun testTransform_positiveAndNegativeZeroConstantsRemainDistinct() {
        val x = RemoteFloat.createNamedRemoteFloat("x", 1f)
        val y = RemoteFloat.createNamedRemoteFloat("y", 1f)
        val expr = selectIfGt(x, 1f.rf, 0f.rf, (-0f).rf)

        var zeroVisits = 0
        val transformed = expr.transform { node ->
            when {
                node == x -> y
                node is RemoteFloat && node.constantValueOrNull == 0f -> {
                    zeroVisits++
                    null
                }
                else -> null
            }
        }

        assertThat(zeroVisits).isEqualTo(2)
        val opKey = transformed.cacheKey as RemoteOperationCacheKey
        val trueConst = (opKey.args[2] as RemoteConstantCacheKey).value as Float
        val falseConst = (opKey.args[3] as RemoteConstantCacheKey).value as Float
        assertThat(trueConst.toRawBits()).isEqualTo(0f.toRawBits())
        assertThat(falseConst.toRawBits()).isEqualTo((-0f).toRawBits())
    }
}
