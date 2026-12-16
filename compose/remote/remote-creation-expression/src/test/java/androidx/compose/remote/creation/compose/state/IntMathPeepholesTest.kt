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

import androidx.compose.remote.creation.compose.state.RemoteInt.Companion.createNamedRemoteInt
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4

@RunWith(JUnit4::class)
class IntMathPeepholesTest {

    private fun evalInt(
        expr: RemoteInt,
        overrides: Map<String, Int> = emptyMap(),
        boolOverrides: Map<String, Boolean> = emptyMap(),
    ): Int {
        val creationState = testCreationState()
        val context = TestRemoteContext()
        val id = creationState.getId(expr)
        context.loadDocument(creationState) {
            for ((name, v) in overrides) {
                context.setNamedIntegerOverride("USER:$name", v)
            }
            for ((name, v) in boolOverrides) {
                context.setNamedIntegerOverride("USER:$name", if (v) 1 else 0)
            }
        }
        return context.getInteger(id)
    }

    @Test
    fun unaryInvNegAbs_simplifyWithTwoComplementBoundaryParity() {
        val x = createNamedRemoteInt("x", 42)

        assertThat(x.inv().inv()).isSameInstanceAs(x)
        assertThat((-x).inv()).isEqualTo(x - 1.ri)
        assertThat(-(x.inv())).isEqualTo(x + 1.ri)
        assertThat(x.absoluteValue.absoluteValue).isEqualTo(x.absoluteValue)
        assertThat((-x).absoluteValue).isEqualTo(x.absoluteValue)

        // Verify exact two's-complement parity on Int.MIN_VALUE & Int.MAX_VALUE.
        for (edge in listOf(Int.MIN_VALUE, Int.MAX_VALUE, 0, -1, 1)) {
            assertThat(evalInt((-x).inv(), overrides = mapOf("x" to edge))).isEqualTo((-edge).inv())
            assertThat(evalInt(-(x.inv()), overrides = mapOf("x" to edge))).isEqualTo(-(edge.inv()))
            assertThat(evalInt((-x).absoluteValue, overrides = mapOf("x" to edge)))
                .isEqualTo(kotlin.math.abs(-edge))
        }
    }

    @Test
    fun bitwiseAndOr_simplifyIdentitiesComplementsAbsorptionAndChaining() {
        val x = createNamedRemoteInt("x", 42)
        val y = createNamedRemoteInt("y", 17)
        val nonDet = (rand() * 10f.rf).toRemoteInt()

        assertThat((x and 0.ri).constantValueOrNull).isEqualTo(0)
        assertThat((0.ri and x).constantValueOrNull).isEqualTo(0)
        assertThat((nonDet and 0.ri).constantValueOrNull).isNull()
        assertThat(x and (-1).ri).isSameInstanceAs(x)
        assertThat((-1).ri and x).isSameInstanceAs(x)
        assertThat((x and x.inv()).constantValueOrNull).isEqualTo(0)
        assertThat(x and (x or y)).isSameInstanceAs(x)
        assertThat((x or y) and x).isSameInstanceAs(x)
        assertThat((x and 0xFF.ri) and 0x0F.ri).isEqualTo(x and 0x0F.ri)

        assertThat(x or 0.ri).isSameInstanceAs(x)
        assertThat((x or (-1).ri).constantValueOrNull).isEqualTo(-1)
        assertThat((nonDet or (-1).ri).constantValueOrNull).isNull()
        assertThat((x or x.inv()).constantValueOrNull).isEqualTo(-1)
        assertThat(x or (x and y)).isSameInstanceAs(x)
        assertThat((x and y) or x).isSameInstanceAs(x)
        assertThat((x or 0x0F.ri) or 0xF0.ri).isEqualTo(x or 0xFF.ri)
    }

    @Test
    fun bitwiseXor_simplifiesIdentitiesComplementsAndCancellation() {
        val x = createNamedRemoteInt("x", 42)
        val y = createNamedRemoteInt("y", 17)

        assertThat(x xor 0.ri).isSameInstanceAs(x)
        assertThat(x xor (-1).ri).isEqualTo(x.inv())
        assertThat((x xor x.inv()).constantValueOrNull).isEqualTo(-1)
        assertThat((x xor y) xor y).isSameInstanceAs(x)
        assertThat(x xor (x xor y)).isSameInstanceAs(y)
        assertThat((x xor 0xFF.ri) xor 0xFF.ri).isSameInstanceAs(x)
    }

    @Test
    fun shifts_applyFiveBitMaskAndCombineChainedShifts() {
        val x = createNamedRemoteInt("x", 42)
        val nonDet = (rand() * 10f.rf).toRemoteInt()

        assertThat(x shl 0.ri).isSameInstanceAs(x)
        assertThat(x shl 32.ri).isSameInstanceAs(x)
        assertThat(x shl (-32).ri).isSameInstanceAs(x)
        assertThat(x shl 35.ri).isEqualTo(x shl 3.ri)
        assertThat(x shl (-1).ri).isEqualTo(x shl 31.ri)
        assertThat((0.ri shl x).constantValueOrNull).isEqualTo(0)
        assertThat((0.ri shl nonDet).constantValueOrNull).isNull()
        assertThat((x shl 4.ri) shl 8.ri).isEqualTo(x shl 12.ri)
        assertThat(((x shl 16.ri) shl 16.ri).constantValueOrNull).isEqualTo(0)
        assertThat(((x shl 20.ri) shl 20.ri).constantValueOrNull).isEqualTo(0)
        assertThat(((nonDet shl 20.ri) shl 20.ri).constantValueOrNull).isNull()

        assertThat(x shr 0.ri).isSameInstanceAs(x)
        assertThat(x shr 32.ri).isSameInstanceAs(x)
        assertThat(x shr (-32).ri).isSameInstanceAs(x)
        assertThat((0.ri shr x).constantValueOrNull).isEqualTo(0)
        assertThat((0.ri shr nonDet).constantValueOrNull).isNull()
        assertThat(((-1).ri shr x).constantValueOrNull).isEqualTo(-1)
        assertThat(((-1).ri shr nonDet).constantValueOrNull).isNull()
        assertThat((x shr 4.ri) shr 8.ri).isEqualTo(x shr 12.ri)
        assertThat((x shr 20.ri) shr 20.ri).isEqualTo(x shr 31.ri)
        assertThat(evalInt((x shr 20.ri) shr 20.ri, overrides = mapOf("x" to -100))).isEqualTo(-1)
    }

    @Test
    fun mod_simplifiesIdentitiesSignAndNestedModulus() {
        val x = createNamedRemoteInt("x", 15)
        val y = createNamedRemoteInt("y", 7)
        val nonDet = (rand() * 10f.rf).toRemoteInt()

        // Player I_MOD returns 0 on div-by-0, so 0 % x and x % x are always 0.
        assertThat((x % 1.ri).constantValueOrNull).isEqualTo(0)
        assertThat((x % -1.ri).constantValueOrNull).isEqualTo(0)
        assertThat((nonDet % 1.ri).constantValueOrNull).isNull()
        assertThat((0.ri % x).constantValueOrNull).isEqualTo(0)
        assertThat((0.ri % nonDet).constantValueOrNull).isNull()
        assertThat((x % x).constantValueOrNull).isEqualTo(0)
        assertThat(x % -4.ri).isEqualTo(x % 4.ri)
        // `x % Int.MIN_VALUE` MUST NOT attempt to negate `Int.MIN_VALUE`.
        assertThat(evalInt(x % Int.MIN_VALUE.ri, overrides = mapOf("x" to -5))).isEqualTo(-5)
        assertThat((x % y) % y).isEqualTo(x % y)
        assertThat((x % 3.ri) % 5.ri).isEqualTo(x % 3.ri)
        assertThat((x % 3.ri) % 2.ri).isNotEqualTo(x % 3.ri)
    }

    @Test
    fun minMax_simplifiesBoundsClampFusionAbsorptionAndGuardsNegation() {
        val x = createNamedRemoteInt("x", 15)
        val y = createNamedRemoteInt("y", 7)
        val nonDet = (rand() * 10f.rf).toRemoteInt()

        assertThat(min(x, Int.MAX_VALUE.ri)).isSameInstanceAs(x)
        assertThat(min(x, Int.MIN_VALUE.ri).constantValueOrNull).isEqualTo(Int.MIN_VALUE)
        assertThat(min(nonDet, Int.MIN_VALUE.ri).constantValueOrNull).isNull()
        assertThat(max(x, Int.MIN_VALUE.ri)).isSameInstanceAs(x)
        assertThat(max(x, Int.MAX_VALUE.ri).constantValueOrNull).isEqualTo(Int.MAX_VALUE)
        assertThat(max(nonDet, Int.MAX_VALUE.ri).constantValueOrNull).isNull()
        assertThat(min(min(x, 10.ri), 4.ri)).isEqualTo(min(x, 4.ri))
        assertThat(max(max(x, 2.ri), 8.ri)).isEqualTo(max(x, 8.ri))
        assertThat(min(max(x, 0.ri), 10.ri)).isEqualTo(clamp(0.ri, 10.ri, x))
        assertThat(max(min(x, 10.ri), 0.ri)).isEqualTo(clamp(0.ri, 10.ri, x))
        assertThat(min(x, max(x, y))).isSameInstanceAs(x)
        assertThat(max(x, min(x, y))).isSameInstanceAs(x)
        // Int `min(-a, -b)` must NOT rewrite to `-max(a, b)` because `Int.MIN_VALUE` breaks it.
        assertThat(evalInt(min(-x, -y), overrides = mapOf("x" to Int.MIN_VALUE, "y" to 0)))
            .isEqualTo(Int.MIN_VALUE)
    }

    @Test
    fun clamp_simplifiesBoundsNestedRangesAndSelectLift() {
        val x = createNamedRemoteInt("x", 15)
        val y = createNamedRemoteInt("y", 7)
        val nonDet = (rand() * 10f.rf).toRemoteInt()
        val flag = RemoteBoolean.createNamedRemoteBoolean("flag", true)

        assertThat(clamp(10.ri, 2.ri, 5.ri).constantValueOrNull).isEqualTo(2)
        assertThat(clamp(5.ri, 5.ri, x).constantValueOrNull).isEqualTo(5)
        assertThat(clamp(5.ri, 5.ri, nonDet).constantValueOrNull).isNull()
        assertThat(clamp(Int.MIN_VALUE.ri, Int.MAX_VALUE.ri, x)).isSameInstanceAs(x)
        assertThat(clamp(Int.MIN_VALUE.ri, 10.ri, x)).isEqualTo(min(x, 10.ri))
        assertThat(clamp(0.ri, Int.MAX_VALUE.ri, x)).isEqualTo(max(x, 0.ri))
        assertThat(clamp(x, y, x)).isEqualTo(min(x, y))
        // Player OP_CLAMP computes `min(max(min, val), max)`, so `clamp(y, x, x) == x` even when
        // `y > x`!
        assertThat(clamp(y, x, x)).isSameInstanceAs(x)
        assertThat(evalInt(clamp(y, x, x), overrides = mapOf("x" to 5, "y" to 10))).isEqualTo(5)
        // Prefer non-mutable when mutable and read-only aliases share a cacheKey.
        val mutX = MutableRemoteInt(5)
        val roAlias =
            RemoteInt(constantValueOrNull = null, cacheKey = mutX.cacheKey) { cs ->
                mutX.arrayForCreationState(cs)
            }
        assertThat(clamp(y, roAlias, mutX)).isSameInstanceAs(roAlias)
        assertThat(clamp(mutX, roAlias, y)).isSameInstanceAs(roAlias)
        assertThat(clamp(roAlias, mutX, y)).isSameInstanceAs(roAlias)
        assertThat(min(mutX, max(roAlias, y))).isSameInstanceAs(roAlias)
        assertThat(min(roAlias, max(mutX, y))).isSameInstanceAs(roAlias)

        assertThat(clamp(2.ri, 8.ri, clamp(0.ri, 10.ri, x))).isEqualTo(clamp(2.ri, 8.ri, x))
        assertThat(clamp(0.ri, 10.ri, clamp(2.ri, 8.ri, x))).isEqualTo(clamp(2.ri, 8.ri, x))
        assertThat(clamp(20.ri, 30.ri, clamp(0.ri, 10.ri, x)).constantValueOrNull).isEqualTo(20)
        assertThat(clamp(20.ri, 30.ri, clamp(0.ri, 10.ri, nonDet)).constantValueOrNull).isNull()
        assertThat(clamp(0.ri, 10.ri, flag.select((-5).ri, 15.ri)))
            .isEqualTo(flag.select(0.ri, 10.ri))
        // Clamping a non-deterministic select whose branches collapse equal must NOT drop `rand()`.
        val randCond = rand().isLessThan(0.5f.rf)
        assertThat(clamp(0.ri, 10.ri, randCond.select((-5).ri, (-1).ri)).constantValueOrNull)
            .isNull()
    }

    @Test
    fun selfComparisonAndSelect_recognizeMinMaxAbsAndCollapseNestedSelect() {
        val x = createNamedRemoteInt("x", 15)
        val y = createNamedRemoteInt("y", 7)
        val nonDet = (rand() * 10f.rf).toRemoteInt()
        val flag = RemoteBoolean.createNamedRemoteBoolean("flag", true)

        assertThat(x.isEqualTo(x).constantValueOrNull).isTrue()
        assertThat(x.isLessThanOrEqualTo(x).constantValueOrNull).isTrue()
        assertThat(x.isGreaterThanOrEqualTo(x).constantValueOrNull).isTrue()
        assertThat(x.isNotEqualTo(x).constantValueOrNull).isFalse()
        assertThat(x.isLessThan(x).constantValueOrNull).isFalse()
        assertThat(x.isGreaterThan(x).constantValueOrNull).isFalse()

        assertThat(selectIfLt(x, y, x, y)).isEqualTo(min(x, y))
        assertThat(selectIfLe(x, y, x, y)).isEqualTo(min(x, y))
        assertThat(selectIfGt(x, y, x, y)).isEqualTo(max(x, y))
        assertThat(selectIfGe(x, y, x, y)).isEqualTo(max(x, y))
        assertThat(selectIfLt(x, 0.ri, -x, x)).isEqualTo(x.absoluteValue)
        assertThat(selectIfLe(x, 0.ri, -x, x)).isEqualTo(x.absoluteValue)
        assertThat(selectIfGt(x, 0.ri, x, -x)).isEqualTo(x.absoluteValue)
        assertThat(selectIfGe(x, 0.ri, x, -x)).isEqualTo(x.absoluteValue)
        assertThat(evalInt(selectIfLt(x, 0.ri, -x, x), overrides = mapOf("x" to Int.MIN_VALUE)))
            .isEqualTo(Int.MIN_VALUE)
        assertThat(flag.select(flag.select(x, y), 99.ri)).isEqualTo(flag.select(x, 99.ri))
        assertThat(flag.select(99.ri, flag.select(x, y))).isEqualTo(flag.select(99.ri, y))
        assertThat(flag.select(flag.select(x, nonDet), 99.ri)).isNotEqualTo(flag.select(x, 99.ri))
    }
}
