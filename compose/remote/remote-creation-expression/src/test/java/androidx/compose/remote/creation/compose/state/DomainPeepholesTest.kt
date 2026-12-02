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

import androidx.compose.remote.core.operations.matrix.MatrixExpression
import androidx.compose.remote.creation.compose.capture.RemoteDensity
import androidx.compose.remote.creation.compose.state.RemoteBoolean.Companion.createNamedRemoteBoolean
import androidx.compose.remote.creation.compose.state.RemoteColor.Companion.createNamedRemoteColor
import androidx.compose.remote.creation.compose.state.RemoteFloat.Companion.createNamedRemoteFloat
import androidx.compose.remote.creation.compose.state.RemoteInt.Companion.createNamedRemoteInt
import androidx.compose.remote.creation.compose.state.RemoteLong.Companion.createNamedRemoteLong
import androidx.compose.remote.creation.compose.state.RemoteMatrix3x3.Companion.createRotate
import androidx.compose.remote.creation.compose.state.RemoteMatrix3x3.Companion.createRotationAround
import androidx.compose.remote.creation.compose.state.RemoteMatrix3x3.Companion.createScaleX
import androidx.compose.remote.creation.compose.state.RemoteMatrix3x3.Companion.createScaleY
import androidx.compose.remote.creation.compose.state.RemoteMatrix3x3.Companion.createTranslateX
import androidx.compose.remote.creation.compose.state.RemoteMatrix3x3.Companion.createTranslateXy
import androidx.compose.remote.creation.compose.state.RemoteMatrix3x3.Companion.createTranslateY
import androidx.compose.remote.creation.compose.state.RemoteString.Companion.createNamedRemoteString
import com.google.common.truth.Truth.assertThat
import kotlin.enums.enumEntries
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4

@RunWith(JUnit4::class)
class DomainPeepholesTest {

    private enum class SampleState {
        First,
        Second,
        Third,
    }

    private fun evalBool(
        expr: RemoteBoolean,
        floatOverrides: Map<String, Float> = emptyMap(),
        intOverrides: Map<String, Int> = emptyMap(),
        boolOverrides: Map<String, Boolean> = emptyMap(),
    ): Boolean {
        val creationState = testCreationState()
        val context = TestRemoteContext()
        val id = creationState.getId(expr)
        context.loadDocument(creationState) {
            for ((name, v) in floatOverrides) context.setNamedFloatOverride("USER:$name", v)
            for ((name, v) in intOverrides) context.setNamedIntegerOverride("USER:$name", v)
            for ((name, v) in boolOverrides) {
                context.setNamedIntegerOverride("USER:$name", if (v) 1 else 0)
            }
        }
        return context.getInteger(id) != 0
    }

    private fun evalFloat(
        expr: RemoteFloat,
        intOverrides: Map<String, Int> = emptyMap(),
    ): Float {
        val creationState = testCreationState()
        val context = TestRemoteContext()
        val id = creationState.getId(expr)
        context.loadDocument(creationState) {
            for ((name, v) in intOverrides) context.setNamedIntegerOverride("USER:$name", v)
        }
        return context.getFloat(id)
    }

    private fun evalInt(
        expr: RemoteInt,
        intOverrides: Map<String, Int> = emptyMap(),
    ): Int {
        val creationState = testCreationState()
        val context = TestRemoteContext()
        val id = creationState.getId(expr)
        context.loadDocument(creationState) {
            for ((name, v) in intOverrides) context.setNamedIntegerOverride("USER:$name", v)
        }
        return context.getInteger(id)
    }

    private fun evalString(
        expr: RemoteString,
        intOverrides: Map<String, Int> = emptyMap(),
    ): String? {
        val creationState = testCreationState()
        val context = TestRemoteContext()
        val id = creationState.getId(expr)
        context.loadDocument(creationState) {
            for ((name, v) in intOverrides) context.setNamedIntegerOverride("USER:$name", v)
        }
        return context.getText(id)
    }

    private fun evalMatrix(matrix: RemoteMatrix3x3): Pair<FloatArray, String> {
        val creationState = testCreationState()
        val context = TestRemoteContext()
        val id = creationState.getId(matrix)
        context.loadDocument(creationState)
        val expr = context.getObject(id) as MatrixExpression
        return expr.get() to expr.toString()
    }

    // region CL 9: BooleanPeepholes

    @Test
    fun boolean_directComparisonInversion_matchesPlayerOnNanInfAndIntMinValue() {
        val fx = createNamedRemoteFloat("fx", 3f)
        val fy = createNamedRemoteFloat("fy", 5f)
        val ix = createNamedRemoteInt("ix", 3)
        val iy = createNamedRemoteInt("iy", 5)

        assertThat(!(fx.isLessThan(fy))).isEqualTo(fx.isGreaterThanOrEqualTo(fy))
        assertThat(!(fx.isLessThanOrEqualTo(fy))).isEqualTo(fx.isGreaterThan(fy))
        assertThat(!(fx.isGreaterThan(fy))).isEqualTo(fx.isLessThanOrEqualTo(fy))
        assertThat(!(fx.isGreaterThanOrEqualTo(fy))).isEqualTo(fx.isLessThan(fy))
        assertThat(!(fx.isEqualTo(fy))).isEqualTo(fx.isNotEqualTo(fy))
        assertThat(!(fx.isNotEqualTo(fy))).isEqualTo(fx.isEqualTo(fy))

        val neg = createNamedRemoteFloat("neg", -1f)
        val nanExpr = sqrt(neg)
        assertThat(evalBool(!(nanExpr.isLessThan(fy)))).isTrue()
        assertThat(evalBool(!(nanExpr.isGreaterThanOrEqualTo(fy)))).isFalse()
        assertThat(evalBool(!(nanExpr.isEqualTo(fy)))).isFalse()
        assertThat(evalBool(!(nanExpr.isNotEqualTo(fy)))).isTrue()
        assertThat(
                evalBool(
                    !(fx.isLessThan(fy)),
                    floatOverrides =
                        mapOf("fx" to Float.POSITIVE_INFINITY, "fy" to Float.POSITIVE_INFINITY),
                )
            )
            .isTrue()

        assertThat(!(ix.isLessThan(iy))).isEqualTo(ix.isGreaterThanOrEqualTo(iy))
        assertThat(!(ix.isLessThanOrEqualTo(iy))).isEqualTo(ix.isGreaterThan(iy))
        assertThat(!(ix.isGreaterThan(iy))).isEqualTo(ix.isLessThanOrEqualTo(iy))
        assertThat(!(ix.isGreaterThanOrEqualTo(iy))).isEqualTo(ix.isLessThan(iy))
        assertThat(!(ix.isEqualTo(iy))).isEqualTo(ix.isNotEqualTo(iy))
        assertThat(!(ix.isNotEqualTo(iy))).isEqualTo(ix.isEqualTo(iy))
        assertThat(
                evalBool(
                    !(ix.isLessThan(iy)),
                    intOverrides = mapOf("ix" to Int.MIN_VALUE, "iy" to Int.MAX_VALUE),
                )
            )
            .isEqualTo(
                evalBool(
                    ix.isGreaterThanOrEqualTo(iy),
                    intOverrides = mapOf("ix" to Int.MIN_VALUE, "iy" to Int.MAX_VALUE),
                )
            )
    }

    @Test
    fun boolean_algebraicLaws_complementsAbsorptionDeMorganAndXor() {
        val a = createNamedRemoteBoolean("a", true)
        val b = createNamedRemoteBoolean("b", false)
        val fx = createNamedRemoteFloat("fx", 3f)
        val fy = createNamedRemoteFloat("fy", 5f)
        val ix = createNamedRemoteInt("ix", 3)
        val iy = createNamedRemoteInt("iy", 5)

        // Complementary comparison collapse
        assertThat((fx.isLessThan(fy) and fx.isGreaterThanOrEqualTo(fy)).constantValueOrNull)
            .isFalse()
        assertThat((fx.isLessThan(fy) or fx.isGreaterThanOrEqualTo(fy)).constantValueOrNull)
            .isTrue()
        assertThat((ix.isEqualTo(iy) xor ix.isNotEqualTo(iy)).constantValueOrNull).isTrue()

        // Absorption, complement absorption, De Morgan, XOR cancellation, equality
        assertThat(a and (a or b)).isSameInstanceAs(a)
        assertThat(a or (a and b)).isSameInstanceAs(a)
        assertThat(a and ((!a) or b)).isEqualTo(a and b)
        assertThat(a or ((!a) and b)).isEqualTo(a or b)
        assertThat((!a) and (!b)).isEqualTo(!(a or b))
        assertThat((!a) or (!b)).isEqualTo(!(a and b))
        assertThat((!a) xor (!b)).isEqualTo(a xor b)
        assertThat((a xor b) xor b).isSameInstanceAs(a)
        assertThat((!a).isEqualTo(!b)).isEqualTo(a.isEqualTo(b))
        assertThat((!a).isNotEqualTo(!b)).isEqualTo(a.isNotEqualTo(b))

        // Non-deterministic comparisons must NOT invert (preserves CSE across `c xor !c`),
        // collapse as complements, or unwrap negation in `select` (which would re-inline `RAND`).
        val randCmp = rand().isLessThan(0.5f.rf)
        val notRandCmp = !randCmp
        assertThat((notRandCmp.cacheKey as? RemoteOperationCacheKey)?.op)
            .isEqualTo(BooleanOperationKey.Not)
        assertThat(notRandCmp.select(10f.rf, 20f.rf)).isNotEqualTo(randCmp.select(20f.rf, 10f.rf))
        assertThat(
                (rand().isLessThan(0.5f.rf) and rand().isGreaterThanOrEqualTo(0.5f.rf))
                    .constantValueOrNull
            )
            .isNull()

        // `MutableRemoteBoolean` is not assumed canonical `{0, 1}` because runtime actions can
        // assign non-canonical `RemoteBoolean`s to it; dual absorption still prefers read-only
        // aliases sharing the same cacheKey.
        val mutBool = MutableRemoteBoolean(true)
        assertThat((mutBool and !mutBool).constantValueOrNull).isNull()
        val roAlias = RemoteBoolean(intValue = mutBool.intValue, cacheKey = mutBool.cacheKey)
        assertThat(mutBool and (roAlias or b)).isSameInstanceAs(roAlias)
        assertThat(roAlias and (mutBool or b)).isSameInstanceAs(roAlias)
    }

    @Test
    fun boolean_select_swapsNegatedConditionAndReducesBooleanArms() {
        val a = createNamedRemoteBoolean("a", true)
        val b = createNamedRemoteBoolean("b", false)
        val c = createNamedRemoteBoolean("c", true)

        // Negated-condition select arm swap across all 7 select overloads
        assertThat(((!a).select(10f.rf, 20f.rf) + a.select(5f.rf, 15f.rf)).constantValueOrNull)
            .isEqualTo(25f)
        assertThat(((!a).select(10.ri, 20.ri) + a.select(5.ri, 15.ri)).constantValueOrNull)
            .isEqualTo(25)
        assertThat((!a).select("yes".rs, "no".rs)).isEqualTo(a.select("no".rs, "yes".rs))
        assertThat((!a).select(b, c)).isEqualTo(a.select(c, b))
        assertThat((!a).select(0xFFFF0000.toInt(), 0xFF00FF00.toInt()))
            .isEqualTo(a.select(0xFF00FF00.toInt(), 0xFFFF0000.toInt()))
        val c1 = createNamedRemoteColor("c1", 0xFFFF0000.toInt())
        val c2 = createNamedRemoteColor("c2", 0xFF00FF00.toInt())
        assertThat((!a).select(c1, c2)).isEqualTo(a.select(c2, c1))
        assertThat((!a).select(10.rdp, 20.rdp)).isEqualTo(a.select(20.rdp, 10.rdp))

        // Boolean-arm select reductions, nested collapse & non-deterministic dead-branch guard
        assertThat(a.select(true.rb, b)).isEqualTo(a or b)
        assertThat(a.select(b, false.rb)).isEqualTo(a and b)
        assertThat(a.select(false.rb, b)).isEqualTo((!a) and b)
        assertThat(a.select(b, true.rb)).isEqualTo((!a) or b)
        assertThat(a.select(a, b)).isEqualTo(a or b)
        assertThat(a.select(b, a)).isEqualTo(a and b)
        assertThat(a.select(!a, b)).isEqualTo((!a) and b)
        assertThat(a.select(b, !a)).isEqualTo((!a) or b)
        assertThat(a.select(a.select(b, c), c)).isEqualTo(a.select(b, c))
        val randBool = rand().isLessThan(0.5f.rf)
        assertThat(a.select(a.select(b, randBool), c)).isNotEqualTo(a.select(b, c))
    }

    @Test
    fun boolean_fromRemoteIntRoundTrip_unwrapsWithoutLeakingMutable() {
        val a = createNamedRemoteBoolean("a", true)
        assertThat(RemoteBoolean.fromRemoteInt(a.toRemoteInt())).isSameInstanceAs(a)

        val mutBool = MutableRemoteBoolean(true)
        assertThat(RemoteBoolean.fromRemoteInt(mutBool.toRemoteInt()))
            .isNotInstanceOf(MutableRemoteBoolean::class.java)
    }

    @Test
    fun boolean_nonCanonicalFromRemoteInt_guardsDeMorganComplementAndSelect() {
        val raw = createNamedRemoteInt("raw", 2)
        val nonCanon = RemoteBoolean.fromRemoteInt(raw)
        val canonA = createNamedRemoteBoolean("canonA", false)
        val canonY = createNamedRemoteBoolean("canonY", true)

        // `nonCanon and !nonCanon`: for `raw = 2`, `2 & (2 ^ 1) = 2` (true), MUST NOT fold to false
        assertThat((nonCanon and !nonCanon).constantValueOrNull).isNull()
        assertThat(evalBool(nonCanon and !nonCanon, intOverrides = mapOf("raw" to 2))).isTrue()

        // De Morgan `(!nonCanon) and (!canonY)` with `raw = 2, canonY = true`:
        // `(2 ^ 1) & (1 ^ 1) = 3 & 0 = 0` (false), whereas `(2 | 1) ^ 1 = 2` (true).
        val deMorgan = (!nonCanon) and (!canonY)
        assertThat(deMorgan).isNotEqualTo(!(nonCanon or canonY))
        assertThat(
                evalBool(
                    deMorgan,
                    intOverrides = mapOf("raw" to 2),
                    boolOverrides = mapOf("canonY" to true),
                )
            )
            .isFalse()

        // Complement absorption `canonA or (!canonA and nonCanon)` with `canonA = false, raw = 4`:
        // `0 | (1 & 4) = 0` (false), whereas `0 | 4 = 4` (true).
        val compAbsorb = canonA or ((!canonA) and nonCanon)
        assertThat(compAbsorb).isNotEqualTo(canonA or nonCanon)
        assertThat(
                evalBool(
                    compAbsorb,
                    intOverrides = mapOf("raw" to 4),
                    boolOverrides = mapOf("canonA" to false),
                )
            )
            .isFalse()

        // Boolean-arm select `canonY.select(nonCanon, false)` with `canonY = true, raw = 2`:
        // selects `2` (true), whereas `1 & 2 = 0` (false).
        val selNonCanonArm = canonY.select(nonCanon, false.rb)
        assertThat(selNonCanonArm).isNotEqualTo(canonY and nonCanon)
        assertThat(
                evalBool(
                    selNonCanonArm,
                    intOverrides = mapOf("raw" to 2),
                    boolOverrides = mapOf("canonY" to true),
                )
            )
            .isTrue()

        // Negated-condition select arm swaps MUST NOT swap non-canonical `fromRemoteInt(raw)`:
        // for `raw = 2`, `!nonCanon = 3 > 0` selects true arm (10f), whereas swapping selects 20f.
        assertThat((!nonCanon).select(10f.rf, 20f.rf)).isNotEqualTo(nonCanon.select(20f.rf, 10f.rf))
        assertThat(evalFloat((!nonCanon).select(10f.rf, 20f.rf), intOverrides = mapOf("raw" to 2)))
            .isEqualTo(10f)
        assertThat(evalInt((!nonCanon).select(10.ri, 20.ri), intOverrides = mapOf("raw" to -1)))
            .isEqualTo(20)
        assertThat((!nonCanon).select("yes".rs, "no".rs))
            .isNotEqualTo(nonCanon.select("no".rs, "yes".rs))
        assertThat((!nonCanon).select(canonA, canonY)).isNotEqualTo(nonCanon.select(canonY, canonA))
    }

    // endregion

    // region CL 10: StringPeepholes

    @Test
    fun string_concat_eliminatesEmptyAndMergesAdjacentLiterals() {
        val s = createNamedRemoteString("s", "hello")

        assertThat(s + "").isSameInstanceAs(s)
        assertThat("".rs + s).isSameInstanceAs(s)
        assertThat((s + "a") + "b").isEqualTo(s + "ab")
        assertThat("a".rs + ("b".rs + s)).isEqualTo("ab".rs + s)
    }

    @Test
    fun string_substringAndTransforms_eliminateNoOpsAndDuplicates() {
        val s = createNamedRemoteString("s", "hello")
        val randStr = rand().toRemoteString()

        assertThat(s.substring(0)).isSameInstanceAs(s)
        assertThat(s.substring(0.ri)).isSameInstanceAs(s)
        assertThat(s.substring(0, 0).constantValueOrNull).isEqualTo("")
        assertThat(s.substring(0, 0.ri).constantValueOrNull).isEqualTo("")
        assertThat(s.substring(0.ri, 0.ri).constantValueOrNull).isEqualTo("")
        assertThat(s.substring(1, 1).constantValueOrNull).isNull()
        assertThat(randStr.substring(0, 0).constantValueOrNull).isNull()

        val trimmed = s.trim()
        assertThat(trimmed.trim()).isSameInstanceAs(trimmed)
        val upper = s.uppercase()
        assertThat(upper.uppercase()).isSameInstanceAs(upper)
        val lower = s.lowercase()
        assertThat(lower.lowercase()).isSameInstanceAs(lower)
    }

    @Test
    fun string_lengthAndEmptiness_distributeConcatAndPreserveTrim() {
        val s = createNamedRemoteString("s", "hello")
        val t = createNamedRemoteString("t", "world")
        val randStr = rand().toRemoteString()

        assertThat((s + t).length).isEqualTo(s.length + t.length)
        assertThat((s + "x").isEmpty.constantValueOrNull).isFalse()
        assertThat((s + "x").isNotEmpty.constantValueOrNull).isTrue()
        assertThat((randStr + "x").isEmpty.constantValueOrNull).isNull()
        assertThat(s.uppercase().isEmpty).isEqualTo(s.isEmpty)
        assertThat(s.lowercase().isNotEmpty).isEqualTo(s.isNotEmpty)
        assertThat(s.trim().isEmpty).isNotEqualTo(s.isEmpty)

        // Deeply nested concatenations must respect the recursion depth bound and fall back.
        var deep: RemoteString = s
        repeat(30) { i -> deep = deep + createNamedRemoteString("s$i", "x") }
        assertThat(StringPeepholes.trySimplifyLength(deep)).isNull()
        assertThat(deep.length.cacheKey).isInstanceOf(RemoteOperationCacheKey::class.java)
    }

    @Test
    fun string_select_collapsesIdenticalArmsAndSelfComparisons() {
        val s = createNamedRemoteString("s", "hello")
        val t = createNamedRemoteString("t", "world")
        val fx = createNamedRemoteFloat("fx", 1f)
        val ix = createNamedRemoteInt("ix", 1)
        val neg = createNamedRemoteFloat("neg", -1f)

        assertThat(selectIfLt(fx, 5f.rf, s, s)).isSameInstanceAs(s)
        assertThat(selectIfLe(fx, fx, s, t)).isSameInstanceAs(s)
        assertThat(selectIfGt(ix, ix, s, t)).isSameInstanceAs(t)
        assertThat(selectIfGe(ix, ix, s, t)).isSameInstanceAs(s)
        assertThat(selectIfLe(sqrt(neg), sqrt(neg), s, t)).isNotEqualTo(s)
        // Non-deterministic conditions or arms MUST NOT be dropped or collapsed.
        val randStr = rand().toRemoteString()
        assertThat(selectIfLt(rand(), 0.5f.rf, s, s)).isNotEqualTo(s)
        assertThat(selectIfLt(fx, 5f.rf, randStr, randStr)).isNotEqualTo(randStr)
        assertThat(selectIfLe(fx, fx, s, randStr)).isNotEqualTo(s)
        assertThat(selectIfLt((rand() * 10f).toRemoteInt(), 5.ri, s, s)).isNotEqualTo(s)
        assertThat(selectIfGe(ix, ix, s, randStr)).isNotEqualTo(s)
    }

    // endregion

    // region CL 11: MatrixPeepholes

    @Test
    fun matrix_constructors_narrowIdentitiesAndGuardNonFinite() {
        val x = createNamedRemoteFloat("x", 10f)
        val y = createNamedRemoteFloat("y", 20f)
        val deg = createNamedRemoteFloat("deg", 30f)
        val neg = createNamedRemoteFloat("neg", -1f)

        assertThat(createRotate(0f.rf).isIdentity).isTrue()
        assertThat(createTranslateX(0f.rf).isIdentity).isTrue()
        assertThat(createTranslateY(0f.rf).isIdentity).isTrue()
        assertThat(createTranslateXy(0f.rf, 0f.rf).isIdentity).isTrue()
        assertThat(createTranslateXy(x, 0f.rf)).isEqualTo(createTranslateX(x))
        assertThat(createTranslateXy(0f.rf, y)).isEqualTo(createTranslateY(y))
        assertThat(createScaleX(1f.rf).isIdentity).isTrue()
        assertThat(createScaleY(1f.rf).isIdentity).isTrue()
        assertThat(createRotationAround(0f.rf, x, y).isIdentity).isTrue()
        assertThat(createRotationAround(0f.rf, sqrt(neg), y).isIdentity).isFalse()
        assertThat(createRotationAround(deg, 0f.rf, 0f.rf)).isEqualTo(createRotate(deg))
        assertThat(createRotationAround(x / 0f, 0f.rf, 0f.rf)).isNotEqualTo(createRotate(x / 0f))
    }

    @Test
    fun matrix_fusion_combinesAdjacentAndChainedCommutingTransforms() {
        val x = createNamedRemoteFloat("x", 10f)
        val y = createNamedRemoteFloat("y", 20f)

        assertThat(createTranslateX(10f.rf) * createTranslateX(5f.rf))
            .isEqualTo(createTranslateX(15f.rf))
        assertThat(createTranslateX(x) * createTranslateY(y)).isEqualTo(createTranslateXy(x, y))
        assertThat(createTranslateY(y) * createTranslateX(x)).isEqualTo(createTranslateXy(x, y))
        assertThat(createTranslateXy(10f.rf, 20f.rf) * createTranslateXy(5f.rf, -5f.rf))
            .isEqualTo(createTranslateXy(15f.rf, 15f.rf))
        assertThat(createRotate(15f.rf) * createRotate(30f.rf)).isEqualTo(createRotate(45f.rf))
        assertThat(createRotationAround(10f.rf, x, y) * createRotationAround(20f.rf, x, y))
            .isEqualTo(createRotationAround(30f.rf, x, y))
        // Non-finite pivots must NOT fuse (`0 * Inf` / `Inf - Inf` produces NaN unfused).
        assertThat(
                createRotationAround(90f.rf, x / 0f, 0f.rf) *
                    createRotationAround(90f.rf, x / 0f, 0f.rf)
            )
            .isNotEqualTo(createRotationAround(180f.rf, x / 0f, 0f.rf))
        assertThat(createScaleX(2f.rf) * createScaleX(3f.rf)).isEqualTo(createScaleX(6f.rf))
        assertThat(createScaleY(2f.rf) * createScaleY(3f.rf)).isEqualTo(createScaleY(6f.rf))
        assertThat(createScaleX(x / 0f) * createScaleX(0f.rf))
            .isNotEqualTo(createScaleX((x / 0f) * 0f))
        assertThat((createScaleX(2f.rf) * createTranslateX(3f.rf)) * createTranslateX(4f.rf))
            .isEqualTo(createScaleX(2f.rf) * createTranslateX(7f.rf))

        // Non-finite translate/rotate inputs and overflowing/underflowing constant sums/products
        // MUST NOT fuse (preserves IEEE-754 NaN propagation and finite matrix behavior).
        assertThat(createTranslateX(10f.rf) * createTranslateY(x / 0f))
            .isNotEqualTo(createTranslateXy(10f.rf, x / 0f))
        assertThat(createRotate(x / 0f) * createRotate(30f.rf))
            .isNotEqualTo(createRotate((x / 0f) + 30f.rf))
        assertThat(
                createRotationAround(x / 0f, 1f.rf, 2f.rf) *
                    createRotationAround(30f.rf, 1f.rf, 2f.rf)
            )
            .isNotEqualTo(createRotationAround((x / 0f) + 30f.rf, 1f.rf, 2f.rf))
        assertThat(createRotate(3e38f.rf) * createRotate(3e38f.rf))
            .isNotEqualTo(createRotate(Float.POSITIVE_INFINITY.rf))
        assertThat(createTranslateX(3e38f.rf) * createTranslateX(3e38f.rf))
            .isNotEqualTo(createTranslateX(Float.POSITIVE_INFINITY.rf))
        assertThat(createScaleX(1e20f.rf) * createScaleX(1e20f.rf))
            .isNotEqualTo(createScaleX(Float.POSITIVE_INFINITY.rf))
        assertThat(createScaleX(1e-25f.rf) * createScaleX(1e-25f.rf))
            .isNotEqualTo(createScaleX(0f.rf))
    }

    @Test
    fun matrix_inPlaceLowering_elidesMulForRotateWhilePreservingScaleAndPivot() {
        // Safe in-place lowering elides IDENTITY + MUL for post-multiplying ops (`ROTATE`).
        val (rotVals, rotExpr) =
            evalMatrix(createTranslateXy(10f.rf, 20f.rf) * createRotate(90f.rf))
        assertThat(rotExpr).doesNotContain("IDENTITY")
        assertThat(rotExpr).doesNotContain("MUL")
        assertThat(rotVals[3]).isWithin(1e-4f).of(10f)
        assertThat(rotVals[7]).isWithin(1e-4f).of(20f)
        assertThat(rotVals[0]).isWithin(1e-4f).of(0f)
        assertThat(rotVals[1]).isWithin(1e-4f).of(-1f)
        assertThat(rotVals[4]).isWithin(1e-4f).of(1f)
        assertThat(rotVals[5]).isWithin(1e-4f).of(0f)

        // Keeps IDENTITY + MUL for `SCALE_X`/`SCALE_Y` and `ROTATION_AROUND`.
        val (scaleVals, scaleExpr) = evalMatrix(createScaleX(2f.rf) * createScaleY(3f.rf))
        assertThat(scaleExpr).contains("MUL")
        assertThat(scaleVals[0]).isEqualTo(2f)
        assertThat(scaleVals[5]).isEqualTo(3f)
        assertThat(scaleVals[10]).isEqualTo(1f)

        val (rotAroundVals, rotAroundExpr) =
            evalMatrix(createTranslateX(10f.rf) * createRotationAround(90f.rf, 2f.rf, 3f.rf))
        assertThat(rotAroundExpr).contains("MUL")
        assertThat(rotAroundVals[3]).isWithin(1e-4f).of(15f)
        assertThat(rotAroundVals[7]).isWithin(1e-4f).of(1f)

        // Keeps IDENTITY + MUL when RHS translate has non-finite input (`x / 0f`).
        val x = createNamedRemoteFloat("x", 10f)
        val (_, nonFiniteExpr) = evalMatrix(createTranslateX(10f.rf) * createTranslateY(x / 0f))
        assertThat(nonFiniteExpr).contains("MUL")
    }

    // endregion

    // region CL 12: ArrayIndexPeepholes

    @Test
    fun arrayIndex_liftsCanonicalBooleanIndexToSelect() {
        val flag = createNamedRemoteBoolean("flag", true)
        val fx = createNamedRemoteFloat("fx", 3f)
        val fy = createNamedRemoteFloat("fy", 7f)

        val fArr = RemoteFloatArray(10f, 20f, 30f)
        val dynFArr = RemoteFloatArray(listOf(fx, fy))
        val iArr = RemoteIntArray(10, 20, 30)
        val sArr = RemoteStringArray(listOf("A".rs, "B".rs, "C".rs))

        assertThat(fArr[flag.toRemoteInt()]).isEqualTo(flag.select(20f.rf, 10f.rf))
        assertThat(dynFArr[flag.toRemoteInt()]).isEqualTo(flag.select(fy, fx))
        assertThat(iArr[flag.toRemoteInt()]).isEqualTo(flag.select(20.ri, 10.ri))
        assertThat(sArr[flag.toRemoteInt()]).isEqualTo(flag.select("B".rs, "A".rs))
    }

    @Test
    fun arrayIndex_liftsConstantSelectIndicesAcrossArrayTypes() {
        val flag = createNamedRemoteBoolean("flag", true)
        val fx = createNamedRemoteFloat("fx", 3f)
        val ix = createNamedRemoteInt("ix", 3)

        val fArr = RemoteFloatArray(10f, 20f, 30f)
        val iArr = RemoteIntArray(10, 20, 30)
        val sArr = RemoteStringArray(listOf("A".rs, "B".rs, "C".rs))

        assertThat(fArr[flag.select(2.ri, 0.ri)]).isEqualTo(flag.select(30f.rf, 10f.rf))
        assertThat(fArr[flag.select(2f.rf, 0f.rf)]).isEqualTo(flag.select(30f.rf, 10f.rf))
        assertThat(fArr[flag.select(1.9f.rf, 0.1f.rf)]).isEqualTo(flag.select(20f.rf, 10f.rf))
        assertThat(iArr[flag.select(2.ri, 0.ri)]).isEqualTo(flag.select(30.ri, 10.ri))
        assertThat(iArr[flag.select(2f.rf, 0f.rf)]).isEqualTo(flag.select(30.ri, 10.ri))
        assertThat(sArr[flag.select(2.ri, 0.ri)]).isEqualTo(flag.select("C".rs, "A".rs))

        assertThat(fArr[selectIfLt(fx, 5f.rf, 0f.rf, 2f.rf)])
            .isEqualTo(selectIfLt(fx, 5f.rf, 10f.rf, 30f.rf))
        assertThat(iArr[selectIfGt(ix, 5.ri, 1.ri, 2.ri)])
            .isEqualTo(selectIfGt(ix, 5.ri, 20.ri, 30.ri))
        assertThat(sArr[selectIfLe(ix, 5.ri, 0.ri, 2.ri)])
            .isEqualTo(selectIfLe(ix, 5.ri, "A".rs, "C".rs))
    }

    @Test
    fun arrayIndex_guardsOutOfBoundsAndNonCanonicalBooleanIndices() {
        val flag = createNamedRemoteBoolean("flag", true)
        val fArr = RemoteFloatArray(10f, 20f, 30f)
        val iArr = RemoteIntArray(10, 20, 30)
        val sArr = RemoteStringArray(listOf("A".rs, "B".rs, "C".rs))

        // 1-element array & out-of-bounds select indices MUST NOT lift or crash.
        val singleArr = RemoteFloatArray(42f)
        assertThat(singleArr[flag.toRemoteInt()]).isNotEqualTo(42f.rf)
        assertThat(fArr[flag.select(0.ri, 99.ri)]).isNotInstanceOf(RemoteFloatSelect::class.java)
        assertThat(iArr[flag.select((-1).ri, 1.ri)]).isNotInstanceOf(RemoteIntSelect::class.java)

        // Non-canonical `fromRemoteInt(raw)` and `createForId(id)` booleans can evaluate outside
        // `{0, 1}` (e.g., `raw = 2` indexes `fArr[2] == 30f`), so MUST NOT lift to 2-way select.
        val raw = createNamedRemoteInt("raw", 2)
        val nonCanonBool = RemoteBoolean.fromRemoteInt(raw)
        val indexedFloat = fArr[nonCanonBool.toRemoteInt()]
        assertThat(indexedFloat).isNotInstanceOf(RemoteFloatSelect::class.java)
        assertThat(evalFloat(indexedFloat, intOverrides = mapOf("raw" to 2))).isEqualTo(30f)
        assertThat(iArr[nonCanonBool.toRemoteInt()]).isNotInstanceOf(RemoteIntSelect::class.java)
        assertThat(sArr[nonCanonBool.toRemoteInt()])
            .isNotEqualTo(nonCanonBool.select("B".rs, "A".rs))

        val idBool = RemoteBoolean.createForId(99)
        assertThat(fArr[idBool.toRemoteInt()]).isNotInstanceOf(RemoteFloatSelect::class.java)

        // Non-canonical `fromRemoteInt(raw)` inside `select(2, 0)` on `RemoteStringArray` MUST NOT
        // lift to `RemoteBoolean.select(RemoteString, RemoteString)`, which indexes a 2-element
        // `DataListIds` directly and would throw `ArrayIndexOutOfBoundsException` for `raw = 2/-1`.
        val nonCanonStringSelect = sArr[nonCanonBool.select(2.ri, 0.ri)]
        assertThat(nonCanonStringSelect).isNotEqualTo(nonCanonBool.select("C".rs, "A".rs))
        assertThat(evalString(nonCanonStringSelect, intOverrides = mapOf("raw" to 2)))
            .isEqualTo("C")
        assertThat(evalString(nonCanonStringSelect, intOverrides = mapOf("raw" to -1)))
            .isEqualTo("A")

        // Equal selected array elements with a non-deterministic index condition MUST NOT collapse
        // and drop `rand()`.
        val dupArr = RemoteFloatArray(10f, 10f, 30f)
        val randCond = rand().isLessThan(0.5f.rf)
        assertThat(dupArr[randCond.toRemoteInt()].constantValueOrNull).isNull()
        assertThat(dupArr[randCond.select(0.ri, 1.ri)].constantValueOrNull).isNull()
        assertThat(dupArr[randCond.select(0f.rf, 1f.rf)].constantValueOrNull).isNull()
    }

    // endregion

    // region CL 13: Color, Long, Dp, TextUnit, and Enum Peepholes

    @Test
    fun color_lerpAndCompositeOver_shortCircuitEndpointsAndAlpha() {
        val c1 = createNamedRemoteColor("c1", 0xFFFF0000.toInt())
        val c2 = createNamedRemoteColor("c2", 0xFF00FF00.toInt())
        val dynAlpha = createNamedRemoteFloat("alpha", 0.5f)
        val dynR = createNamedRemoteFloat("r", 0.75f)
        val dynBg = RemoteColor(1f.rf, 0f.rf, 0f.rf, dynAlpha)

        assertThat(lerp(c1, c2, 0f.rf)).isSameInstanceAs(c1)
        assertThat(lerp(c1, c2, 1f.rf)).isSameInstanceAs(c2)
        val randColor = RemoteColor(rand(), 0f.rf, 0f.rf, 1f.rf)
        assertThat(lerp(c1, randColor, 0f.rf)).isNotEqualTo(c1)

        val opaqueDynRgbFg = RemoteColor(dynR, 1f.rf, 0f.rf, 1f.rf)
        val transparentFg = RemoteColor(0f.rf, 1f.rf, 0f.rf, 0f.rf)
        val halfAlphaBg = RemoteColor(dynR, 0f.rf, 0f.rf, 0.5f.rf)
        assertThat(opaqueDynRgbFg.compositeOver(dynBg)).isSameInstanceAs(opaqueDynRgbFg)
        assertThat(transparentFg.compositeOver(halfAlphaBg)).isSameInstanceAs(halfAlphaBg)
        // Transparent fg over dynamic `background.alpha` MUST NOT short-circuit directly to
        // `dynBg`, because `dynAlpha == 0f` must zero RGB to `(0f, 0f, 0f, 0f)`.
        val transparentOverDynBg = transparentFg.compositeOver(dynBg)
        assertThat(transparentOverDynBg).isNotSameInstanceAs(dynBg)
        assertThat(opaqueDynRgbFg.compositeOver(randColor)).isNotEqualTo(opaqueDynRgbFg)

        // Themed colors register a ColorTheme op on emission (`CoreDocument.getThemedColors`),
        // so endpoint/alpha short-circuits MUST NOT drop a themed color or expression using one.
        val themed =
            RemoteColor.createThemedRemoteColor(
                group = "test",
                lightModeIndex = 1,
                darkModeIndex = 2,
                lightFallback = 0xFF112233.toInt(),
                darkFallback = 0xFF445566.toInt(),
            )
        val transparent = RemoteColor(0)
        assertThat(lerp(themed, transparent, 1f.rf)).isNotEqualTo(transparent)
        assertThat(lerp(transparent, themed, 0f.rf)).isNotEqualTo(transparent)
        val blendedThemed = lerp(themed, c1, 0.5f.rf)
        assertThat(lerp(blendedThemed, transparent, 1f.rf)).isNotEqualTo(transparent)
        val namedThemed = createNamedRemoteColor("namedThemed", themed)
        assertThat(lerp(namedThemed, transparent, 1f.rf)).isNotEqualTo(transparent)
        val namedRand = createNamedRemoteColor("namedRand", randColor)
        assertThat(lerp(namedRand, transparent, 1f.rf)).isNotEqualTo(transparent)
        // `compositeOver` MUST preserve unsafe operands (themed / non-finite / rand) even on
        // `fgA == 1f` and `fgA == 0f` rather than letting fallthrough arithmetic drop them.
        assertThat(opaqueDynRgbFg.compositeOver(themed)).isNotEqualTo(opaqueDynRgbFg)
        val transparentThemedFg = themed.copy(alpha = 0f.rf)
        assertThat(transparentThemedFg.compositeOver(halfAlphaBg)).isNotEqualTo(halfAlphaBg)
        assertThat(transparentThemedFg.compositeOver(RemoteColor(dynR, 0f.rf, 0f.rf, 0f.rf)))
            .isNotEqualTo(RemoteColor.rgb(0.rf, 0.rf, 0.rf, 0.rf))

        // Opaque fg over non-finite bg channel (constant or dynamic alpha) MUST NOT drop `bg`;
        // transparent-over-transparent constant alphas preserve `(0, 0, 0, 0)` behavior.
        val nonFiniteBg = RemoteColor(dynR / 0f, 0f.rf, 0f.rf, 1f.rf)
        assertThat(opaqueDynRgbFg.compositeOver(nonFiniteBg)).isNotEqualTo(opaqueDynRgbFg)
        val nonFiniteDynAlphaBg = RemoteColor(dynR / 0f, 0f.rf, 0f.rf, dynAlpha)
        assertThat(opaqueDynRgbFg.compositeOver(nonFiniteDynAlphaBg)).isNotEqualTo(opaqueDynRgbFg)
        val transparentDynRgbBg = RemoteColor(dynR, 0f.rf, 0f.rf, 0f.rf)
        assertThat(transparentFg.compositeOver(transparentDynRgbBg))
            .isEqualTo(RemoteColor.rgb(0.rf, 0.rf, 0.rf, 0.rf))

        // Shared diamond DAG must traverse in linear time without exponential blowup.
        var diamond: RemoteColor = dynBg
        repeat(40) { i ->
            diamond = lerp(diamond, diamond.copy(alpha = dynAlpha), ((i + 1) / 50f).rf)
        }
        assertThat(lerp(diamond, c1, 1f.rf)).isSameInstanceAs(c1)
    }

    @Test
    fun long_constantFoldingIdentitiesAndTransitiveMutableGuard() {
        val l1 = createNamedRemoteLong("l1", 100L)

        assertThat((RemoteLong(10L) + RemoteLong(20L)).constantValueOrNull).isEqualTo(30L)
        assertThat((RemoteLong(30L) - RemoteLong(12L)).constantValueOrNull).isEqualTo(18L)
        assertThat((RemoteLong(6L) * RemoteLong(7L)).constantValueOrNull).isEqualTo(42L)
        assertThat(l1 + RemoteLong(0L)).isSameInstanceAs(l1)
        assertThat(RemoteLong(0L) + l1).isSameInstanceAs(l1)
        assertThat(l1 - RemoteLong(0L)).isSameInstanceAs(l1)
        assertThat((l1 - l1).constantValueOrNull).isEqualTo(0L)
        assertThat(l1 * RemoteLong(1L)).isSameInstanceAs(l1)
        assertThat((l1 * RemoteLong(0L)).constantValueOrNull).isEqualTo(0L)

        val mutableLong = MutableRemoteLong(10L)
        val step1 = mutableLong + RemoteLong(5L)
        val step2 = step1 + RemoteLong(3L)
        assertThat(step1).isNotEqualTo(RemoteLong(15L))
        assertThat(step2).isNotEqualTo(RemoteLong(18L))
        assertThat(step2.cacheKey.canConstantFold()).isFalse()
    }

    @Test
    fun dpAndTextUnit_zeroConversions_preserveSignedZeroAndGuardNonFiniteDensity() {
        val dynR = createNamedRemoteFloat("r", 0.75f)

        assertThat(0f.rdp.toPx().constantValueOrNull).isEqualTo(0f)
        assertThat(0f.rsp.toPx().constantValueOrNull).isEqualTo(0f)
        assertThat(0f.rsp.toPx(RemoteDensity.Host).constantValueOrNull).isEqualTo(0f)
        assertThat(
                0f.rsp.toPx(RemoteDensity(RemoteConfiguration.density, 1f.rf)).constantValueOrNull
            )
            .isEqualTo(0f)
        assertThat((-0f).rdp.toPx().constantValueOrNull).isNull()
        assertThat((-0f).rsp.toPx().constantValueOrNull).isNull()

        val nonFiniteDensity = RemoteDensity(dynR / 0f, 1f.rf)
        assertThat(0f.rsp.toPx(nonFiniteDensity).constantValueOrNull).isNull()
    }

    @Test
    fun enum_ordinalRoundTripAndUniformStringCollapse() {
        val ord = createNamedRemoteInt("ord", 1)
        val flag = createNamedRemoteBoolean("flag", true)
        val exprOrd = ord + 1
        val wrappedEnum = RemoteEnum(exprOrd, enumEntries<SampleState>())
        assertThat(wrappedEnum.ordinal).isSameInstanceAs(exprOrd)
        // Unbounded `ord + 1` may be out-of-bounds at runtime, so MUST NOT bypass `textLookup`.
        assertThat(wrappedEnum.toRemoteString { "same".rs }.constantValueOrNull).isNull()

        // Provably in-bounds ordinals (clamped, constant select, or canonical boolean) collapse.
        val clampedEnum = RemoteEnum(clamp(0.ri, 2.ri, ord), enumEntries<SampleState>())
        assertThat(clampedEnum.toRemoteString { "same".rs }.constantValueOrNull).isEqualTo("same")
        val selectedEnum = RemoteEnum(flag.select(0.ri, 2.ri), enumEntries<SampleState>())
        assertThat(selectedEnum.toRemoteString { "same".rs }.constantValueOrNull).isEqualTo("same")
        val boolEnum = RemoteEnum(flag.toRemoteInt(), enumEntries<SampleState>())
        assertThat(boolEnum.toRemoteString { "same".rs }.constantValueOrNull).isEqualTo("same")

        val mutEnum = MutableRemoteEnum(MutableRemoteInt(1), enumEntries<SampleState>())
        assertThat(mutEnum.ordinal).isNotInstanceOf(MutableRemoteInt::class.java)
        val randEnum =
            RemoteEnum(clamp(0.ri, 2.ri, (rand() * 2f).toRemoteInt()), enumEntries<SampleState>())
        assertThat(randEnum.toRemoteString { "same".rs }.constantValueOrNull).isNull()
        // Non-deterministic mapped strings and MutableRemoteString must NOT collapse directly.
        val randStr = rand().toRemoteString()
        assertThat(clampedEnum.toRemoteString { randStr }).isNotSameInstanceAs(randStr)
        val mutStr = MutableRemoteString("init")
        assertThat(clampedEnum.toRemoteString { mutStr })
            .isNotInstanceOf(MutableRemoteString::class.java)
    }

    // endregion
}
