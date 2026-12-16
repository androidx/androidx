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

package androidx.compose.remote.creation.compose.state

import androidx.compose.remote.creation.compose.state.RemoteFloat.Companion.createNamedRemoteFloat
import androidx.compose.remote.creation.compose.state.RemoteInt.Companion.createNamedRemoteInt
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4

@RunWith(JUnit4::class)
class FloatMathPeepholesTest {

    private fun evalFloat(
        expr: RemoteFloat,
        overrides: Map<String, Float> = emptyMap(),
        intOverrides: Map<String, Int> = emptyMap(),
        boolOverrides: Map<String, Boolean> = emptyMap(),
    ): Float {
        val creationState = testCreationState()
        val context = TestRemoteContext()
        val id = creationState.getId(expr)
        context.loadDocument(creationState) {
            for ((name, v) in overrides) {
                context.setNamedFloatOverride("USER:$name", v)
            }
            for ((name, v) in intOverrides) {
                context.setNamedIntegerOverride("USER:$name", v)
            }
            for ((name, v) in boolOverrides) {
                context.setNamedIntegerOverride("USER:$name", if (v) 1 else 0)
            }
        }
        return context.getFloat(id)
    }

    private fun evalInt(
        expr: RemoteInt,
        floatOverrides: Map<String, Float> = emptyMap(),
        intOverrides: Map<String, Int> = emptyMap(),
        boolOverrides: Map<String, Boolean> = emptyMap(),
    ): Int {
        val creationState = testCreationState()
        val context = TestRemoteContext()
        val id = creationState.getId(expr)
        context.loadDocument(creationState) {
            for ((name, v) in floatOverrides) {
                context.setNamedFloatOverride("USER:$name", v)
            }
            for ((name, v) in intOverrides) {
                context.setNamedIntegerOverride("USER:$name", v)
            }
            for ((name, v) in boolOverrides) {
                context.setNamedIntegerOverride("USER:$name", if (v) 1 else 0)
            }
        }
        return context.getInteger(id)
    }

    // region CL 4: Unary and Binary Float Math Peepholes

    @Test
    fun unaryAbs_simplifiesIdempotentNegExpSquarePow2CopySignAndGuardsSqrt() {
        val x = createNamedRemoteFloat("x", -3.7f)
        val y = createNamedRemoteFloat("y", 5f)

        assertThat(x.absoluteValue.absoluteValue).isEqualTo(x.absoluteValue)
        assertThat((-x).absoluteValue).isEqualTo(x.absoluteValue)
        assertThat(exp(x).absoluteValue).isEqualTo(exp(x))
        assertThat((x * x).absoluteValue).isEqualTo(x * x)
        assertThat(pow(x, 2f).absoluteValue).isEqualTo(pow(x, 2f))
        assertThat(evalFloat(pow(x, 2f).absoluteValue, overrides = mapOf("x" to -0.0f)).toRawBits())
            .isEqualTo(0)
        assertThat(copySign(x, y).absoluteValue).isEqualTo(x.absoluteValue)
        // `abs(sqrt(x))` must NOT fold because `sqrt(-0.0f) == -0.0f` while `abs(-0.0f) == +0.0f`.
        assertThat(sqrt(x).absoluteValue).isNotEqualTo(sqrt(x))
        assertThat(evalFloat(sqrt(x).absoluteValue, overrides = mapOf("x" to -0.0f)).toRawBits())
            .isEqualTo(0)
    }

    @Test
    fun unaryFloorCeilRound_simplifiesWholeNumbersAndGuardsRoundSaturation() {
        val x = createNamedRemoteFloat("x", -3.7f)
        val n = createNamedRemoteInt("n", 42)

        assertThat(floor(floor(x))).isEqualTo(floor(x))
        assertThat(ceil(floor(x))).isEqualTo(floor(x))
        assertThat(floor(ceil(x))).isEqualTo(ceil(x))
        assertThat(floor(n.toRemoteFloat())).isEqualTo(n.toRemoteFloat())
        assertThat(ceil(n.toRemoteFloat())).isEqualTo(n.toRemoteFloat())
        assertThat(floor(sin(x))).isNotEqualTo(sin(x))

        assertThat(round(round(x))).isEqualTo(round(x))
        assertThat(round(n.toRemoteFloat())).isEqualTo(n.toRemoteFloat())
        // `round(floor(x))` must NOT fold because player OP_ROUND saturates at ±2^31.
        assertThat(round(floor(x))).isNotEqualTo(floor(x))
        assertThat(evalFloat(round(floor(x)), overrides = mapOf("x" to 1e20f)))
            .isEqualTo(Int.MAX_VALUE.toFloat())
    }

    @Test
    fun unarySignAndTrigParity_simplifiesOddEvenAndGuardsCbrt() {
        val x = createNamedRemoteFloat("x", -3.7f)

        assertThat(sign(sign(x))).isEqualTo(sign(x))
        assertThat(cos(-x)).isEqualTo(cos(x))
        assertThat(-floor(-x)).isEqualTo(ceil(x))
        assertThat(-ceil(-x)).isEqualTo(floor(x))
        assertThat(-sin(-x)).isEqualTo(sin(x))
        assertThat(-tan(-x)).isEqualTo(tan(x))
        assertThat(-asin(-x)).isEqualTo(asin(x))
        assertThat(-atan(-x)).isEqualTo(atan(x))
        assertThat(-sign(-x)).isEqualTo(sign(x))

        // Unsound inverse/domain folds MUST NOT happen:
        assertThat(exp(ln(x))).isNotEqualTo(x)
        assertThat(ln(exp(x))).isNotEqualTo(x)
        assertThat(sqrt(x * x)).isNotEqualTo(x)

        // Player OP_CBRT returns NaN for negative inputs, so `-cbrt(-x)` MUST NOT fold to
        // `cbrt(x)`.
        val negCbrtNeg = -cbrt(-x)
        assertThat(negCbrtNeg).isNotEqualTo(cbrt(x))
        assertThat(evalFloat(negCbrtNeg, overrides = mapOf("x" to 8f))).isNaN()
        assertThat(evalFloat(cbrt(x), overrides = mapOf("x" to 8f))).isWithin(1e-5f).of(2f)
    }

    @Test
    fun minMax_simplifiesInfinitiesChainingNegationAndAbsBounds() {
        val x = createNamedRemoteFloat("x", 5f)
        val y = createNamedRemoteFloat("y", -3f)

        assertThat(min(x, Float.POSITIVE_INFINITY)).isSameInstanceAs(x)
        assertThat(max(x, Float.NEGATIVE_INFINITY)).isSameInstanceAs(x)
        assertThat(min(x, Float.NEGATIVE_INFINITY).constantValueOrNull)
            .isEqualTo(Float.NEGATIVE_INFINITY)
        assertThat(max(x, Float.POSITIVE_INFINITY).constantValueOrNull)
            .isEqualTo(Float.POSITIVE_INFINITY)
        // NaN-capable operand must NOT collapse to ±Infinity under min/max.
        assertThat(min(sqrt(y), Float.NEGATIVE_INFINITY).constantValueOrNull).isNull()
        assertThat(evalFloat(min(sqrt(y), Float.NEGATIVE_INFINITY))).isNaN()
        assertThat(max(sqrt(y), Float.POSITIVE_INFINITY).constantValueOrNull).isNull()
        assertThat(evalFloat(max(sqrt(y), Float.POSITIVE_INFINITY))).isNaN()

        assertThat(min(5f, x)).isEqualTo(min(x, 5f))
        assertThat(min(min(x, 10f), 4f)).isEqualTo(min(x, 4f))
        assertThat(max(max(x, 2f), 8f)).isEqualTo(max(x, 8f))
        assertThat(max(x.absoluteValue, 0f)).isEqualTo(x.absoluteValue)
        assertThat(max(x.absoluteValue, -5f)).isEqualTo(x.absoluteValue)
        assertThat(min(-x, -y)).isEqualTo(-max(x, y))
        assertThat(max(-x, -y)).isEqualTo(-min(x, y))
        assertThat(max(x, -x)).isEqualTo(x.absoluteValue)
        assertThat(min(x, -x)).isEqualTo(-x.absoluteValue)
    }

    @Test
    fun minMax_fusesIntoClampWithSignedZeroOrderAndAbsorbsDuals() {
        val x = createNamedRemoteFloat("x", 5f)
        val y = createNamedRemoteFloat("y", -3f)

        assertThat(min(max(x, 0f), 10f)).isEqualTo(clamp(x, 0f.rf, 10f.rf))
        assertThat(max(min(x, 10f), 0f)).isEqualTo(clamp(x, 0f.rf, 10f.rf))
        // Signed-zero order: `-0.0f <= +0.0f` fuses, `+0.0f > -0.0f` does NOT fuse into clamp.
        assertThat(min(max(x, -0f), 0f)).isEqualTo(clamp(x, (-0f).rf, 0f.rf))
        assertThat(min(max(x, 0f), -0f)).isInstanceOf(BinaryRemoteFloatOp::class.java)
        assertThat(max(min(x, -0f), 0f)).isInstanceOf(BinaryRemoteFloatOp::class.java)
        // Reciprocal distinguishes `+0.0f` (+Inf) from `-0.0f` (-Inf) inside the expression stack.
        assertThat(evalFloat(1f.rf / min(max(x, 0f), -0f))).isEqualTo(Float.NEGATIVE_INFINITY)
        assertThat(evalFloat(1f.rf / max(min(x, -0f), 0f))).isEqualTo(Float.POSITIVE_INFINITY)

        // Long inner expression still spills safely when fused to clamp via `combineToFloatArray`.
        val vars = (1..15).map { createNamedRemoteFloat("v$it", 1f) }
        val deepExpr = vars.reduce { acc, v -> acc + v }
        val fusedDeep = min(max(deepExpr, 0f), 20f)
        assertThat(evalFloat(fusedDeep)).isEqualTo(15f)

        // Lattice absorption & NaN / non-deterministic guards
        assertThat(min(x, max(x, y))).isSameInstanceAs(x)
        assertThat(max(x, min(x, y))).isSameInstanceAs(x)
        assertThat(min(x, max(x, sqrt(y)))).isNotEqualTo(x)
        assertThat(min(rand(), rand())).isInstanceOf(BinaryRemoteFloatOp::class.java)
    }

    @Test
    fun rem_simplifiesSignIdempotenceAndSmallerModulus() {
        val x = createNamedRemoteFloat("x", 5f)
        val y = createNamedRemoteFloat("y", -3f)

        assertThat(x % (-4f.rf)).isEqualTo(x % 4f.rf)
        assertThat((x % y) % y).isEqualTo(x % y)
        assertThat((x % 3f.rf) % 5f.rf).isEqualTo(x % 3f.rf)
        assertThat((x % 3f.rf) % 2f.rf).isNotEqualTo(x % 3f.rf)
        assertThat(evalFloat((x % 3f.rf) % 5f.rf)).isEqualTo(2f)
    }

    @Test
    fun pow_simplifiesExponentsStripsNegBaseAndPreservesNonFiniteOverflow() {
        val x = createNamedRemoteFloat("x", 5f)

        assertThat(pow(x, 0f).constantValueOrNull).isEqualTo(1f)
        assertThat(pow(rand(), 0f).constantValueOrNull).isNull()
        assertThat(pow(x, 1f)).isSameInstanceAs(x)
        assertThat(pow(x, -1f)).isEqualTo(1f.rf / x)
        assertThat(pow(-x, 2f)).isEqualTo(pow(x, 2f))
        assertThat(pow(x, 0.5f)).isNotEqualTo(sqrt(x))
        assertThat(pow(1f, x).constantValueOrNull).isEqualTo(1f)
        // `pow(1f, Inf)` is NaN in Java Math.pow, so non-finite exponent must NOT fold to 1f.
        assertThat(pow(1f, x / 0f.rf).constantValueOrNull).isNull()
        assertThat(evalFloat(pow(1f, x / 0f.rf))).isNaN()

        // `pow(x, 2f)` retains `Pow`'s non-finite flag so overflow at `|x| >= 1.85e19f` is never
        // cancelled downstream (`+Inf - +Inf == NaN`, `pow(1f, +Inf) == NaN`).
        val sqDiff = pow(x, 2f) - pow(x, 2f)
        assertThat(sqDiff.constantValueOrNull).isNull()
        assertThat(evalFloat(sqDiff, overrides = mapOf("x" to 1e20f))).isNaN()

        val onePowSq = pow(1f, pow(x, 2f))
        assertThat(onePowSq.constantValueOrNull).isNull()
        assertThat(evalFloat(onePowSq, overrides = mapOf("x" to 1e20f))).isNaN()
    }

    @Test
    fun copySign_simplifiesConstSignSelfAndInnerMagnitudeOps() {
        val x = createNamedRemoteFloat("x", 5f)
        val y = createNamedRemoteFloat("y", -3f)
        val z = createNamedRemoteFloat("z", 7f)

        assertThat(copySign(x, 2f)).isEqualTo(x.absoluteValue)
        assertThat(copySign(x, 0f)).isEqualTo(x.absoluteValue)
        assertThat(copySign(x, -0f)).isEqualTo(-x.absoluteValue)
        assertThat(copySign(x, -2f)).isEqualTo(-x.absoluteValue)
        assertThat(copySign(x, x)).isSameInstanceAs(x)
        assertThat(copySign(-x, y)).isEqualTo(copySign(x, y))
        assertThat(copySign(x.absoluteValue, y)).isEqualTo(copySign(x, y))
        assertThat(copySign(copySign(x, y), z)).isEqualTo(copySign(x, z))
        assertThat(copySign(copySign(x, rand()), z)).isNotEqualTo(copySign(x, z))

        // Prefer read-only alias when mutable and read-only operands share a cache key.
        val mut = MutableRemoteFloat(3f)
        val roAlias =
            RemoteFloat(constantValueOrNull = null, cacheKey = mut.cacheKey) { cs ->
                mut.arrayForCreationState(cs)
            }
        assertThat(copySign(mut, roAlias)).isSameInstanceAs(roAlias)
        assertThat(copySign(roAlias, mut)).isSameInstanceAs(roAlias)
        assertThat(min(mut, max(roAlias, y))).isSameInstanceAs(roAlias)
        assertThat(min(roAlias, max(mut, y))).isSameInstanceAs(roAlias)
    }

    @Test
    fun leftConstDivChains_reassociateProductsAndQuotients() {
        val d = createNamedRemoteFloat("d", 6f)

        assertThat((12f.rf / d) * 2f.rf).isEqualTo(24f.rf / d)
        assertThat((12f.rf / d) / 3f.rf).isEqualTo(4f.rf / d)
        assertThat(12f.rf / (d * 3f.rf)).isEqualTo(4f.rf / d)
        assertThat(12f.rf / (d / 2f.rf)).isEqualTo(24f.rf / d)
        // `c1 / (c2 / d)` MUST NOT rewrite to `d * (c1 / c2)` (preserves `Div`'s non-finite
        // flag and intermediate overflow/underflow semantics).
        val nestedDiv = 12f.rf / (4f.rf / d)
        assertThat(nestedDiv).isNotEqualTo(d * 3f.rf)
        assertThat(evalFloat(nestedDiv)).isEqualTo(18f)
        assertThat(evalFloat(nestedDiv - nestedDiv, overrides = mapOf("d" to 2e38f))).isNaN()
        assertThat(evalFloat(1f.rf / (41f.rf / d), overrides = mapOf("d" to 41f))).isEqualTo(1f)
    }

    // endregion

    // region CL 5: Float Composite, Select, Comparison, and Conversion Peepholes

    @Test
    fun lerp_simplifiesIdentitiesSelectLiftAndGuardsNanAndSignedZero() {
        val x = createNamedRemoteFloat("x", 5f)
        val y = createNamedRemoteFloat("y", 10f)
        val t = createNamedRemoteFloat("t", 0.5f)
        val flag = RemoteBoolean.createNamedRemoteBoolean("flag", true)

        assertThat(lerp(0f.rf, y, 0f.rf).constantValueOrNull).isEqualTo(0f)
        // `lerp(from, dynamicTo, 0f)` must NOT fold to `from` because `to - from` can overflow
        // to `+Infinity`, yielding `NaN` at runtime.
        val dynOverflowLerp = lerp((-3e38f).rf, y, 0f.rf)
        assertThat(dynOverflowLerp.constantValueOrNull).isNull()
        assertThat(evalFloat(dynOverflowLerp, overrides = mapOf("y" to 3e38f))).isNaN()
        assertThat(lerp(5f.rf, 5f.rf, t).constantValueOrNull).isEqualTo(5f)
        assertThat(lerp(0f, 1f, t)).isSameInstanceAs(t)
        assertThat(lerp(0f.rf, y, t)).isEqualTo(y * t)
        assertThat(evalFloat(lerp(0f.rf, y, t))).isEqualTo(5f)
        val lifted = lerp(10f, 20f, flag.select(0f.rf, 1f.rf))
        assertThat(lifted).isEqualTo(flag.select(10f.rf, 20f.rf))
        assertThat(evalFloat(lifted, boolOverrides = mapOf("flag" to true))).isEqualTo(10f)
        assertThat(evalFloat(lifted, boolOverrides = mapOf("flag" to false))).isEqualTo(20f)
        // Non-deterministic select condition must NOT be dropped when lifted branches become equal.
        val randCond = rand().isLessThan(0.5f.rf)
        assertThat(lerp(10f, 10f, randCond.select(0f.rf, 1f.rf)).constantValueOrNull).isNull()

        // Constant overflow (`to - from == +Inf`) with `tween = 0f` must NOT fall through to
        // `from`.
        val overflowLerp = lerp((-3e38f).rf, 3e38f.rf, 0f.rf)
        assertThat(overflowLerp.constantValueOrNull).isNull()
        assertThat(evalFloat(overflowLerp)).isNaN()

        // `lerp(-0.0f, -0.0f, t)` evaluates to `+0.0f` at runtime, so must NOT fold to `-0.0f`.
        val negZeroLerp = lerp((-0.0f).rf, (-0.0f).rf, t)
        assertThat(negZeroLerp.constantValueOrNull).isNull()
        assertThat(evalFloat(negZeroLerp).toRawBits()).isEqualTo(0)

        // `lerp(0f, 0f, x / 0f)` and `lerp(0f, 0f, rand())` MUST NOT bypass `isSafeToCancel`.
        assertThat(lerp(0f.rf, 0f.rf, x / 0f.rf).constantValueOrNull).isNull()
        assertThat(evalFloat(lerp(0f.rf, 0f.rf, x / 0f.rf))).isNaN()
        assertThat(lerp(0f.rf, 0f.rf, rand()).constantValueOrNull).isNull()

        // `lerp(wideFrom, 4f, 1f)` preserves IEEE-754 float32 cancellation semantics.
        val wideFrom = createNamedRemoteFloat("wideFrom", 67108872f)
        assertThat(evalFloat(lerp(wideFrom, 4f.rf, 1f.rf)))
            .isEqualTo(67108872f + (4f - 67108872f) * 1f)
    }

    @Test
    fun mad_simplifiesIdentitiesNegationAndGuardsNanAndRand() {
        val x = createNamedRemoteFloat("x", 5f)
        val y = createNamedRemoteFloat("y", 10f)
        val t = createNamedRemoteFloat("t", 0.5f)

        assertThat(mad(0f.rf, x, y)).isSameInstanceAs(y)
        assertThat(mad(x, 0f.rf, y)).isSameInstanceAs(y)
        assertThat(mad(1f.rf, x, y)).isEqualTo(x + y)
        assertThat(mad(x, 1f.rf, y)).isEqualTo(x + y)
        assertThat(mad((-1f).rf, x, y)).isEqualTo(y - x)
        assertThat(mad(x, y, 0f.rf)).isEqualTo(x * y)
        assertThat(mad(2f.rf, 3f.rf, y)).isEqualTo(y + 6f.rf)
        assertThat(mad(-x, -y, t)).isEqualTo(mad(x, y, t))
        assertThat(evalFloat(mad(-x, -y, t))).isEqualTo(50.5f)
        assertThat(evalFloat(mad((-1f).rf, x, y))).isEqualTo(5f)

        // `mad(0f, x / 0f, 0f)` and `mad(0f, rand(), 0f)` MUST NOT fold to 0f.
        assertThat(mad(0f.rf, x / 0f.rf, 0f.rf).constantValueOrNull).isNull()
        assertThat(evalFloat(mad(0f.rf, x / 0f.rf, 0f.rf))).isNaN()
        assertThat(mad(0f.rf, rand(), 0f.rf).constantValueOrNull).isNull()
    }

    @Test
    fun clamp_simplifiesBoundsNestedBoundedInputsAndSelectLift() {
        val x = createNamedRemoteFloat("x", 5f)
        val y = createNamedRemoteFloat("y", 10f)
        val neg = createNamedRemoteFloat("neg", -1f)
        val flag = RemoteBoolean.createNamedRemoteBoolean("flag", true)

        assertThat(clamp(5f.rf, 10f, 2f).constantValueOrNull).isEqualTo(2f)
        assertThat(clamp(5f.rf, 10f.rf, 2f.rf).constantValueOrNull).isEqualTo(2f)
        assertThat(clamp(x, Float.NEGATIVE_INFINITY, Float.POSITIVE_INFINITY)).isSameInstanceAs(x)
        assertThat(clamp(x, Float.NEGATIVE_INFINITY, 10f)).isEqualTo(min(x, 10f))
        assertThat(clamp(x, 0f, Float.POSITIVE_INFINITY)).isEqualTo(max(x, 0f))
        assertThat(clamp(x, x, y)).isEqualTo(min(x, y))
        // Player OP_CLAMP computes `min(max(min, val), max)`, so `clamp(x, y, x) == x` even when
        // `y > x`!
        assertThat(clamp(x, y, x)).isSameInstanceAs(x)
        assertThat(evalFloat(clamp(x, y, x), overrides = mapOf("x" to 5f, "y" to 10f)))
            .isEqualTo(5f)
        // Prefer non-mutable when `value` and `max` share a cacheKey.
        val mutX = MutableRemoteFloat(5f)
        val roAlias =
            RemoteFloat(constantValueOrNull = null, cacheKey = mutX.cacheKey) { cs ->
                mutX.arrayForCreationState(cs)
            }
        assertThat(clamp(mutX, y, roAlias)).isSameInstanceAs(roAlias)

        // NaN-capable min bound must NOT be dropped in `clamp(x, sqrt(neg), x)`.
        assertThat(clamp(x, sqrt(neg), x)).isNotEqualTo(x)
        assertThat(evalFloat(clamp(x, sqrt(neg), x))).isNaN()

        assertThat(clamp(clamp(x, 0f, 10f), 2f, 8f)).isEqualTo(clamp(x, 2f, 8f))
        assertThat(clamp(clamp(x, 2f, 8f), 0f, 10f)).isEqualTo(clamp(x, 2f, 8f))
        assertThat(evalFloat(clamp(clamp(x, 0f, 10f), 2f, 8f), overrides = mapOf("x" to 9f)))
            .isEqualTo(8f)
        // Disjoint nested float clamp must NOT fold to a constant (NaN preservation).
        assertThat(clamp(clamp(x, 0f, 5f), 10f, 20f).constantValueOrNull).isNull()
        assertThat(evalFloat(clamp(clamp(sqrt(neg), 0f, 5f), 10f, 20f))).isNaN()

        assertThat(clamp(x.absoluteValue, 0f, 10f)).isEqualTo(min(x.absoluteValue, 10f))
        assertThat(clamp(sin(x), -1f, 1f)).isEqualTo(sin(x))
        assertThat(clamp(cos(x), -2f, 2f)).isEqualTo(cos(x))
        assertThat(clamp(sign(x), -1f, 1f)).isEqualTo(sign(x))
        val r = rand()
        assertThat(clamp(r, 0f, 1f)).isSameInstanceAs(r)
        val lifted = clamp(flag.select((-5f).rf, 15f.rf), 0f, 10f)
        assertThat(lifted).isEqualTo(flag.select(0f.rf, 10f.rf))
        assertThat(evalFloat(lifted, boolOverrides = mapOf("flag" to true))).isEqualTo(0f)
        assertThat(evalFloat(lifted, boolOverrides = mapOf("flag" to false))).isEqualTo(10f)
        // `clamp(x, 5f, 5f)` must NOT fold on dynamic float `x` (NaN preservation).
        assertThat(clamp(x, 5f, 5f).constantValueOrNull).isNull()
        assertThat(evalFloat(clamp(sqrt(neg), 5f, 5f))).isNaN()
        // Clamping a non-deterministic select to identical bounds must NOT drop the condition.
        val randCond = rand().isLessThan(0.5f.rf)
        assertThat(clamp(randCond.select((-5f).rf, (-1f).rf), 0f, 10f).constantValueOrNull).isNull()
    }

    @Test
    fun cubicEasing_foldsEndpointsAndGuardsNonDeterministicControlPoints() {
        val x = createNamedRemoteFloat("x", 0.4f)
        val y = createNamedRemoteFloat("y", 0.8f)

        assertThat(cubicEasing(x, y, x, y, 0f.rf).constantValueOrNull).isEqualTo(0f)
        assertThat(cubicEasing(x, y, x, y, (-0.5f).rf).constantValueOrNull).isEqualTo(0f)
        assertThat(cubicEasing(x, y, x, y, 1f.rf).constantValueOrNull).isEqualTo(1f)
        assertThat(cubicEasing(x, y, x, y, 2f.rf).constantValueOrNull).isEqualTo(1f)
        assertThat(cubicEasing(rand(), y, x, y, 0f.rf).constantValueOrNull).isNull()
    }

    @Test
    fun interpolateRemoteFloat_shortCircuitsEqualEndpointsWithWrapAndSpecGuards() {
        val x = createNamedRemoteFloat("x", 5f)
        val t = createNamedRemoteFloat("t", 0.5f)

        assertThat(interpolateRemoteFloat(t, x, x)).isSameInstanceAs(x)
        assertThat(interpolateRemoteFloat(t, x, x, wrap = 360f.rf)).isSameInstanceAs(x)
        // `wrap = 0f` yields NaN (`% 0f`), `wrap = 3e38f` overflows `halfWrap + wrap` to +Inf,
        // and non-finite endpoints (`sqrt(neg)`) must NOT short-circuit.
        assertThat(interpolateRemoteFloat(t, x, x, wrap = 0f.rf)).isNotEqualTo(x)
        assertThat(evalFloat(interpolateRemoteFloat(t, x, x, wrap = 0f.rf))).isNaN()
        assertThat(interpolateRemoteFloat(t, x, x, wrap = 3e38f.rf)).isNotEqualTo(x)
        assertThat(evalFloat(interpolateRemoteFloat(t, x, x, wrap = 3e38f.rf))).isNaN()
        // Float32 modulo drift on `wrap = 1.0000001f` produces non-zero diff at runtime.
        val driftWrap =
            interpolateRemoteFloat(
                0.5f.rf,
                0f.rf,
                0f.rf,
                type = CUBIC_LINEAR,
                wrap = 1.0000001f.rf,
            )
        assertThat(evalFloat(driftWrap)).isGreaterThan(0f)
        // Custom spline with < 2 points must NOT short-circuit and mask MonotonicSpline errors.
        val emptySpline = RemoteFloatArray(emptyList())
        var splineThrew = false
        try {
            interpolateRemoteFloat(0.5f.rf, x, x, type = SPLINE_CUSTOM, spec = emptySpline)
        } catch (_: NegativeArraySizeException) {
            splineThrew = true
        }
        assertThat(splineThrew).isTrue()
        val singleSpline = RemoteFloatArray(listOf(0f.rf))
        var singleSplineThrew = false
        try {
            interpolateRemoteFloat(0.5f.rf, x, x, type = SPLINE_CUSTOM, spec = singleSpline)
        } catch (_: ArrayIndexOutOfBoundsException) {
            singleSplineThrew = true
        }
        assertThat(singleSplineThrew).isTrue()
        val neg = createNamedRemoteFloat("neg", -1f)
        val nanEnd = sqrt(neg)
        assertThat(interpolateRemoteFloat(t, nanEnd, nanEnd)).isNotEqualTo(nanEnd)
        assertThat(evalFloat(interpolateRemoteFloat(t, nanEnd, nanEnd))).isNaN()
    }

    @Test
    fun animateRemoteFloat_foldsFiniteUnconstrainedConstantTargetsOnly() {
        assertThat(animateRemoteFloat(5f.rf).constantValueOrNull).isEqualTo(5f)
        assertThat(animateRemoteFloatAsState(5f.rf).constantValueOrNull).isEqualTo(5f)
        assertThat(animateRemoteFloat(5f.rf, duration = 0f).constantValueOrNull).isNull()
        assertThat(animateRemoteFloat(5f.rf, duration = Float.NaN).constantValueOrNull).isNull()
        assertThat(
                animateRemoteFloatAsState(
                        5f.rf,
                        animationSpec = RemoteTweenSpec(durationMillis = 0),
                    )
                    .constantValueOrNull
            )
            .isNull()
        assertThat(
                animateRemoteFloatAsState(
                        5f.rf,
                        animationSpec = RemoteSpringSpec(stiffness = Float.POSITIVE_INFINITY),
                    )
                    .constantValueOrNull
            )
            .isNull()
        // Overflowing damping coefficient (`2 * dampingRatio * sqrt(stiffness) == +Inf`) yields
        // NaN in `SpringStopEngine.compute(dt)` and MUST NOT fold.
        assertThat(
                animateRemoteFloatAsState(
                        5f.rf,
                        animationSpec = RemoteSpringSpec(dampingRatio = 1e25f, stiffness = 1e38f),
                    )
                    .constantValueOrNull
            )
            .isNull()
        assertThat(animateRemoteFloat(5f.rf, initialValue = 0f).constantValueOrNull).isNull()
        assertThat(animateRemoteFloatAsState(5f.rf, initialValue = 0f).constantValueOrNull).isNull()
        assertThat(animateRemoteFloat(5f.rf, wrap = 360f).constantValueOrNull).isNull()
        assertThat(animateRemoteFloat(Float.POSITIVE_INFINITY.rf).constantValueOrNull).isNull()
        assertThat(animateRemoteFloatAsState(Float.POSITIVE_INFINITY.rf).constantValueOrNull)
            .isNull()
        assertThat(
                animateRemoteFloatAsState(5f.rf, animationSpec = RemoteSpringSpec(boundaryMode = 1))
                    .constantValueOrNull
            )
            .isNull()

        var threw = false
        try {
            animateRemoteFloatAsState(
                5f.rf,
                animationSpec = RemoteSpringSpec(),
                initialValue = 0f,
            )
        } catch (_: IllegalArgumentException) {
            threw = true
        }
        assertThat(threw).isTrue()
    }

    @Test
    fun selfComparison_foldsFiniteAndGuardsNan() {
        val x = createNamedRemoteFloat("x", -4.6f)
        val maybeNan = sqrt(x)

        assertThat(x.isEqualTo(x).constantValueOrNull).isTrue()
        assertThat(x.isLessThanOrEqualTo(x).constantValueOrNull).isTrue()
        assertThat(x.isGreaterThanOrEqualTo(x).constantValueOrNull).isTrue()
        assertThat(x.isNotEqualTo(x).constantValueOrNull).isFalse()
        assertThat(x.isLessThan(x).constantValueOrNull).isFalse()
        assertThat(x.isGreaterThan(x).constantValueOrNull).isFalse()
        assertThat(maybeNan.isEqualTo(maybeNan).constantValueOrNull).isNull()
    }

    @Test
    fun comparisonSelect_recognizesMinMaxAbsAndCollapsesNestedSelect() {
        val x = createNamedRemoteFloat("x", -4.6f)
        val y = createNamedRemoteFloat("y", 2f)
        val flag = RemoteBoolean.createNamedRemoteBoolean("flag", true)

        assertThat(selectIfLt(x, y, x, y)).isEqualTo(min(x, y))
        assertThat(selectIfLe(x, y, x, y)).isEqualTo(min(x, y))
        assertThat(selectIfGt(x, y, x, y)).isEqualTo(max(x, y))
        assertThat(selectIfGe(x, y, x, y)).isEqualTo(max(x, y))
        assertThat(selectIfLt(x, 0f.rf, -x, x)).isEqualTo(x.absoluteValue)
        assertThat(selectIfLe(x, 0f.rf, -x, x)).isEqualTo(x.absoluteValue)
        assertThat(selectIfGt(x, 0f.rf, x, -x)).isEqualTo(x.absoluteValue)
        assertThat(selectIfGe(x, 0f.rf, x, -x)).isEqualTo(x.absoluteValue)
        assertThat(evalFloat(selectIfLt(x, y, x, y))).isEqualTo(-4.6f)
        assertThat(evalFloat(selectIfGt(x, y, x, y))).isEqualTo(2f)
        assertThat(evalFloat(selectIfLt(x, 0f.rf, -x, x))).isEqualTo(4.6f)

        val nestedTrue = flag.select(flag.select(x, y), 99f.rf)
        val nestedFalse = flag.select(99f.rf, flag.select(x, y))
        assertThat(nestedTrue).isEqualTo(flag.select(x, 99f.rf))
        assertThat(nestedFalse).isEqualTo(flag.select(99f.rf, y))
        assertThat(evalFloat(nestedTrue, boolOverrides = mapOf("flag" to true))).isEqualTo(-4.6f)
        assertThat(evalFloat(nestedFalse, boolOverrides = mapOf("flag" to false))).isEqualTo(2f)
        // Non-deterministic dropped branch in nested select MUST NOT collapse.
        assertThat(flag.select(flag.select(x, rand()), 99f.rf)).isNotEqualTo(flag.select(x, 99f.rf))

        // Identical-key boolean select prefers read-only alias over mutable alias.
        val mut = MutableRemoteFloat(3f)
        val roAlias =
            RemoteFloat(constantValueOrNull = null, cacheKey = mut.cacheKey) { cs ->
                mut.arrayForCreationState(cs)
            }
        assertThat(flag.select(mut, roAlias)).isSameInstanceAs(roAlias)
        assertThat(flag.select(roAlias, mut)).isSameInstanceAs(roAlias)
    }

    @Test
    fun conversions_simplifyExactRoundTripsAndSelectsWhileGuardingIntPrecision() {
        val x = createNamedRemoteFloat("x", -4.6f)
        val n = createNamedRemoteInt("n", 16_777_217)
        val flag = RemoteBoolean.createNamedRemoteBoolean("flag", true)

        val f2i = x.toRemoteInt()
        assertThat(f2i.toRemoteFloat().toRemoteInt()).isSameInstanceAs(f2i)
        assertThat(evalInt(f2i.toRemoteFloat().toRemoteInt())).isEqualTo(-4)
        assertThat(flag.toRemoteInt().toRemoteFloat().toRemoteInt()).isEqualTo(flag.toRemoteInt())
        val rounded = round(x)
        assertThat(rounded.toRemoteInt().toRemoteFloat()).isSameInstanceAs(rounded)
        assertThat(evalFloat(rounded.toRemoteInt().toRemoteFloat())).isEqualTo(-5f)

        val selToInt = flag.select(3.9f.rf, (-2.7f).rf).toRemoteInt()
        assertThat(selToInt).isEqualTo(flag.select(3.ri, (-2).ri))
        assertThat(evalInt(selToInt, boolOverrides = mapOf("flag" to true))).isEqualTo(3)
        assertThat(evalInt(selToInt, boolOverrides = mapOf("flag" to false))).isEqualTo(-2)

        val selToFloat = flag.select(3.ri, 7.ri).toRemoteFloat()
        assertThat(selToFloat).isEqualTo(flag.select(3f.rf, 7f.rf))
        assertThat(evalFloat(selToFloat, boolOverrides = mapOf("flag" to true))).isEqualTo(3f)
        assertThat(evalFloat(selToFloat, boolOverrides = mapOf("flag" to false))).isEqualTo(7f)

        // Converting a non-deterministic select whose branches become equal must NOT drop `rand()`.
        val randCond = !rand().isLessThan(0.5f.rf)
        assertThat(randCond.select(0.2f.rf, 0.8f.rf).toRemoteInt().constantValueOrNull).isNull()
        assertThat(
                randCond.select(16_777_216.ri, 16_777_217.ri).toRemoteFloat().constantValueOrNull
            )
            .isNull()

        // Arbitrary `int -> float -> int` (and non-canonical `fromRemoteInt(n)`) MUST NOT fold
        // because 2^24 + 1 loses precision in Float.
        val i2f2i = n.toRemoteFloat().toRemoteInt()
        assertThat(i2f2i).isNotEqualTo(n)
        assertThat(evalInt(i2f2i, intOverrides = mapOf("n" to 16_777_217))).isEqualTo(16_777_217)
        assertThat(evalFloat(n.toRemoteFloat(), intOverrides = mapOf("n" to 16_777_217)))
            .isEqualTo(16_777_216f)
        val nonCanonBoolInt = RemoteBoolean.fromRemoteInt(n).toRemoteInt()
        assertThat(nonCanonBoolInt.toRemoteFloat().toRemoteInt()).isNotEqualTo(nonCanonBoolInt)
    }

    // endregion
}
