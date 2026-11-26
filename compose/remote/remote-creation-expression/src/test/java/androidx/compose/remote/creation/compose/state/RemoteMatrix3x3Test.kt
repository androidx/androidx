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

import androidx.compose.remote.core.operations.matrix.MatrixExpression
import androidx.compose.remote.creation.compose.state.RemoteFloat.Companion.createNamedRemoteFloat
import androidx.compose.remote.creation.compose.state.RemoteMatrix3x3.Companion.createIdentity
import androidx.compose.remote.creation.compose.state.RemoteMatrix3x3.Companion.createRotate
import androidx.compose.remote.creation.compose.state.RemoteMatrix3x3.Companion.createScaleX
import androidx.compose.remote.creation.compose.state.RemoteMatrix3x3.Companion.createScaleY
import androidx.compose.remote.creation.compose.state.RemoteMatrix3x3.Companion.createTranslateX
import androidx.compose.remote.creation.compose.state.RemoteMatrix3x3.Companion.createTranslateXy
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4

@RunWith(JUnit4::class)
class RemoteMatrix3x3Test {
    val context = TestRemoteContext()
    val creationState = testCreationState()

    @Test
    fun remoteMatrix_cacheKey() {
        val m1 = createIdentity()
        val m2 = createIdentity()
        assertThat(m1.cacheKey).isNotNull()
        assertThat(m1.cacheKey).isEqualTo(m2.cacheKey)

        val rotate1 = createRotate(45f.rf)
        val rotate2 = createRotate(45f.rf)
        assertThat(rotate1.cacheKey).isNotNull()
        assertThat(rotate1.cacheKey).isEqualTo(rotate2.cacheKey)
        assertThat(rotate1.cacheKey).isNotEqualTo(m1.cacheKey)

        val tx1 = createTranslateX(10f.rf)
        assertThat(tx1.cacheKey).isNotNull()
        assertThat(tx1.cacheKey).isNotEqualTo(rotate1.cacheKey)

        val combined = tx1 * rotate1
        assertThat(combined.cacheKey).isNotNull()
        assertThat(combined.cacheKey).isNotEqualTo(rotate1.cacheKey)
        assertThat(combined.cacheKey).isNotEqualTo(tx1.cacheKey)
    }

    @Test
    fun times_withIdentity_returnsNonIdentityOperand() {
        val identity = createIdentity()
        val translate = createTranslateXy(RemoteFloat(10f), RemoteFloat(20f))

        assertThat(identity * translate).isSameInstanceAs(translate)
        assertThat(translate * identity).isSameInstanceAs(translate)
        assertThat((identity * identity).isIdentity).isTrue()
    }

    @Test
    fun times_withIdentity_doesNotEmitIdentityOrMulOps() {
        val identity = createIdentity()
        val translate = createTranslateXy(RemoteFloat(10f), RemoteFloat(20f))

        val leftId = creationState.getId(identity * translate)
        val rightId = creationState.getId(translate * identity)
        val baseId = creationState.getId(translate)

        assertThat(leftId).isEqualTo(baseId)
        assertThat(rightId).isEqualTo(baseId)

        makeAndPaintCoreDocument()
        val expression = (context.getObject(baseId) as MatrixExpression).toString()
        assertThat(expression).doesNotContain("IDENTITY")
        assertThat(expression).doesNotContain("MUL")
    }

    @Test
    fun matrix_concatenation() {
        val m =
            createTranslateXy(RemoteFloat(10f), RemoteFloat(20f)) *
                createScaleX(RemoteFloat(1.5f)) *
                createScaleY(RemoteFloat(2f))
        val mId = creationState.getId(m)

        makeAndPaintCoreDocument()
        val evaluatedMatrix = (context.getObject(mId) as MatrixExpression).get()
        assertThat(evaluatedMatrix)
            .usingExactEquality()
            .containsExactly(
                floatArrayOf(
                    1.5f,
                    0.0f,
                    0.0f,
                    10.0f,
                    0.0f,
                    2.0f,
                    0.0f,
                    20.0f,
                    0.0f,
                    0.0f,
                    1.0f,
                    0.0f,
                    0.0f,
                    0.0f,
                    0.0f,
                    1.0f,
                )
            )
    }

    @Test
    fun matrix_concatenation2() {
        val m =
            createTranslateXy(RemoteFloat(10f), RemoteFloat(20f)) *
                createTranslateXy(RemoteFloat(10f), RemoteFloat(20f)) *
                createTranslateXy(RemoteFloat(10f), RemoteFloat(20f))
        val mId = creationState.getId(m)

        makeAndPaintCoreDocument()
        val evaluatedMatrix = (context.getObject(mId) as MatrixExpression).get()
        assertThat(evaluatedMatrix)
            .usingExactEquality()
            .containsExactly(
                floatArrayOf(
                    1.0f,
                    0.0f,
                    0.0f,
                    30.0f,
                    0.0f,
                    1.0f,
                    0.0f,
                    60.0f,
                    0.0f,
                    0.0f,
                    1.0f,
                    0.0f,
                    0.0f,
                    0.0f,
                    0.0f,
                    1.0f,
                )
            )
    }

    @Test
    fun matrix_concatenation_with_identity() {
        val m = createTranslateXy(RemoteFloat(10f), RemoteFloat(20f)) * createIdentity()
        val mId = creationState.getId(m)

        makeAndPaintCoreDocument()
        val evaluatedMatrix = (context.getObject(mId) as MatrixExpression).get()
        assertThat(evaluatedMatrix)
            .usingExactEquality()
            .containsExactly(
                floatArrayOf(
                    1.0f,
                    0.0f,
                    0.0f,
                    10.0f,
                    0.0f,
                    1.0f,
                    0.0f,
                    20.0f,
                    0.0f,
                    0.0f,
                    1.0f,
                    0.0f,
                    0.0f,
                    0.0f,
                    0.0f,
                    1.0f,
                )
            )
    }

    @Test
    fun matrix_concatenation_with_identity2() {
        val m = createIdentity() * createTranslateXy(RemoteFloat(10f), RemoteFloat(20f))
        val mId = creationState.getId(m)

        makeAndPaintCoreDocument()
        val evaluatedMatrix = (context.getObject(mId) as MatrixExpression).get()
        assertThat(evaluatedMatrix)
            .usingExactEquality()
            .containsExactly(
                floatArrayOf(
                    1.0f,
                    0.0f,
                    0.0f,
                    10.0f,
                    0.0f,
                    1.0f,
                    0.0f,
                    20.0f,
                    0.0f,
                    0.0f,
                    1.0f,
                    0.0f,
                    0.0f,
                    0.0f,
                    0.0f,
                    1.0f,
                )
            )
    }

    @Test
    fun toString_identity() {
        val identity = createIdentity()
        assertThat(identity.toString()).isEqualTo("identity()")
    }

    @Test
    fun toString_transformations() {
        val x = createNamedRemoteFloat("x", 10f)
        val y = createNamedRemoteFloat("y", 20f)
        val translate = createTranslateXy(x, y)
        assertThat(translate.toString()).isEqualTo("translate(user:x, user:y)")

        val rotate = createRotate(x)
        assertThat(rotate.toString()).isEqualTo("rotate(user:x)")
    }

    @Test
    fun toString_multiplication() {
        val identity = createIdentity()
        val x = createNamedRemoteFloat("x", 10f)
        val y = createNamedRemoteFloat("y", 20f)
        val translate = createTranslateXy(x, y)
        val rotate = createRotate(x)
        val scale = createScaleX(x)

        val combined = translate * rotate
        assertThat(combined.toString()).isEqualTo("translate(user:x, user:y) * rotate(user:x)")
        assertThat((combined * scale).toString())
            .isEqualTo("translate(user:x, user:y) * rotate(user:x) * scaleX(user:x)")
        assertThat((combined * identity).toString())
            .isEqualTo("translate(user:x, user:y) * rotate(user:x)")
        assertThat((identity * combined).toString())
            .isEqualTo("translate(user:x, user:y) * rotate(user:x)")
    }

    private fun makeAndPaintCoreDocument() = context.loadDocument(creationState)
}
