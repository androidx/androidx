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

    // region CL 4: Unary and Binary Float Math Peepholes

    @Test
    fun unaryAbs_simplifiesIdempotentNegExpSquarePow2CopySignAndGuardsSqrt() {
        val x = createNamedRemoteFloat("x", -3.7f)
        val y = createNamedRemoteFloat("y", 5f)

        assertThat(abs(abs(x))).isEqualTo(abs(x))
        assertThat(abs(-x)).isEqualTo(abs(x))
        assertThat(abs(exp(x))).isEqualTo(exp(x))
        assertThat(abs(x * x)).isEqualTo(x * x)
        assertThat(abs(pow(x, 2f))).isEqualTo(pow(x, 2f))
        assertThat(evalFloat(abs(pow(x, 2f)), overrides = mapOf("x" to -0.0f)).toRawBits())
            .isEqualTo(0)
        assertThat(abs(copySign(x, y))).isEqualTo(abs(x))
        // `abs(sqrt(x))` must NOT fold because `sqrt(-0.0f) == -0.0f` while `abs(-0.0f) == +0.0f`.
        assertThat(abs(sqrt(x))).isNotEqualTo(sqrt(x))
        assertThat(evalFloat(abs(sqrt(x)), overrides = mapOf("x" to -0.0f)).toRawBits())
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
        assertThat(max(abs(x), 0f)).isEqualTo(abs(x))
        assertThat(max(abs(x), -5f)).isEqualTo(abs(x))
        assertThat(min(-x, -y)).isEqualTo(-max(x, y))
        assertThat(max(-x, -y)).isEqualTo(-min(x, y))
        assertThat(max(x, -x)).isEqualTo(abs(x))
        assertThat(min(x, -x)).isEqualTo(-abs(x))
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

        assertThat(x % (-4f)).isEqualTo(x % 4f)
        assertThat((x % y) % y).isEqualTo(x % y)
        assertThat((x % 3f) % 5f).isEqualTo(x % 3f)
        assertThat((x % 3f) % 2f).isNotEqualTo(x % 3f)
        assertThat(evalFloat((x % 3f) % 5f)).isEqualTo(2f)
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
        assertThat(pow(1f, x / 0f).constantValueOrNull).isNull()
        assertThat(evalFloat(pow(1f, x / 0f))).isNaN()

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

        assertThat(copySign(x, 2f)).isEqualTo(abs(x))
        assertThat(copySign(x, 0f)).isEqualTo(abs(x))
        assertThat(copySign(x, -0f)).isEqualTo(-abs(x))
        assertThat(copySign(x, -2f)).isEqualTo(-abs(x))
        assertThat(copySign(x, x)).isSameInstanceAs(x)
        assertThat(copySign(-x, y)).isEqualTo(copySign(x, y))
        assertThat(copySign(abs(x), y)).isEqualTo(copySign(x, y))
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

        assertThat((12f.rf / d) * 2f).isEqualTo(24f.rf / d)
        assertThat((12f.rf / d) / 3f).isEqualTo(4f.rf / d)
        assertThat(12f.rf / (d * 3f)).isEqualTo(4f.rf / d)
        assertThat(12f.rf / (d / 2f)).isEqualTo(24f.rf / d)
        // `c1 / (c2 / d)` MUST NOT rewrite to `d * (c1 / c2)` (preserves `Div`'s non-finite
        // flag and intermediate overflow/underflow semantics).
        val nestedDiv = 12f.rf / (4f.rf / d)
        assertThat(nestedDiv).isNotEqualTo(d * 3f)
        assertThat(evalFloat(nestedDiv)).isEqualTo(18f)
        assertThat(evalFloat(nestedDiv - nestedDiv, overrides = mapOf("d" to 2e38f))).isNaN()
        assertThat(evalFloat(1f.rf / (41f.rf / d), overrides = mapOf("d" to 41f))).isEqualTo(1f)
    }

    // endregion

}
