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

import androidx.compose.remote.core.RemoteContext
import androidx.compose.remote.core.operations.Utils
import com.google.common.truth.Truth.assertThat
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.assertFails
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4

@RunWith(JUnit4::class)
class RemoteStateCacheKeyTest {

    @Test
    fun remoteConstantCacheKey_Equality() {
        val key1 = RemoteConstantCacheKey(10f)
        val key1Dup = RemoteConstantCacheKey(10f)
        val key2 = RemoteConstantCacheKey(20f)
        val keyString = RemoteConstantCacheKey("test")
        val keyNull = RemoteConstantCacheKey(null)

        assertThat(key1).isEqualTo(key1Dup)
        assertThat(key1.hashCode()).isEqualTo(key1Dup.hashCode())

        assertThat(key1).isNotEqualTo(key2)
        assertThat(key1).isNotEqualTo(keyString)
        assertThat(key1).isNotEqualTo(keyNull)
    }

    @Test
    fun remoteColorConstantCacheKey_Equality() {
        val key1 = RemoteColorConstantCacheKey(0xFF0000)
        val key1Dup = RemoteColorConstantCacheKey(0xFF0000)
        val key2 = RemoteColorConstantCacheKey(0x00FF00)
        val intKey = RemoteConstantCacheKey(0xFF0000)

        assertThat(key1).isEqualTo(key1Dup)
        assertThat(key1.hashCode()).isEqualTo(key1Dup.hashCode())

        assertThat(key1).isNotEqualTo(key2)
        assertThat(key1).isNotEqualTo(intKey)
    }

    @Test
    fun remoteNamedCacheKey_Equality() {
        val key1 = RemoteNamedCacheKey(RemoteValue.Domain.User, "width")
        val key1Dup = RemoteNamedCacheKey(RemoteValue.Domain.User, "width")
        val key2 = RemoteNamedCacheKey(RemoteValue.Domain.User, "height")
        val key3 = RemoteNamedCacheKey(RemoteValue.Domain.System, "width")

        assertThat(key1).isEqualTo(key1Dup)
        assertThat(key1.hashCode()).isEqualTo(key1Dup.hashCode())

        assertThat(key1).isNotEqualTo(key2)
        assertThat(key1).isNotEqualTo(key3)
    }

    @Test
    fun remoteComponentCacheKey_Equality() {
        val key1 = RemoteComponentCacheKey(123, "center_x")
        val key1Dup = RemoteComponentCacheKey(123, "center_x")
        val key2 = RemoteComponentCacheKey(123, "center_y")
        val key3 = RemoteComponentCacheKey(456, "center_x")

        assertThat(key1).isEqualTo(key1Dup)
        assertThat(key1.hashCode()).isEqualTo(key1Dup.hashCode())

        assertThat(key1).isNotEqualTo(key2)
        assertThat(key1).isNotEqualTo(key3)
    }

    @Test
    fun remoteOperationCacheKey_Equality() {
        val op = RemoteFloatOperationKey.Plus
        val key1 = RemoteOperationCacheKey.create(op, 10f.rf, 5f.rf)
        val key1Dup = RemoteOperationCacheKey.create(op, 10f.rf, 5f.rf)
        val key2 = RemoteOperationCacheKey.create(op, 10f.rf, 6f.rf)
        val keyDifferentOp =
            RemoteOperationCacheKey.create(RemoteFloatOperationKey.Minus, 10f.rf, 5f.rf)

        assertThat(key1).isEqualTo(key1Dup)
        assertThat(key1.hashCode()).isEqualTo(key1Dup.hashCode())

        assertThat(key1).isNotEqualTo(key2)
        assertThat(key1).isNotEqualTo(keyDifferentOp)
    }

    @Test
    fun remoteOperationCacheKey_EqualityWithDifferentStateInstances() {
        val op = RemoteFloatOperationKey.Plus
        // Create two different RemoteFloat instances with the same constant value
        // They will have the same RemoteConstantCacheKey
        val state1 = RemoteFloat(10f)
        val state2 = RemoteFloat(10f)

        assertThat(state1).isNotSameInstanceAs(state2)
        assertThat(state1.cacheKey).isEqualTo(state2.cacheKey)

        val key1 = RemoteOperationCacheKey.create(op, state1, 5f.rf)
        val key2 = RemoteOperationCacheKey.create(op, state2, 5f.rf)

        assertThat(key1).isEqualTo(key2)
        assertThat(key1.hashCode()).isEqualTo(key2.hashCode())
    }

    @Test
    fun remoteStateInstanceKey_Equality() {
        val key1 = RemoteStateInstanceKey()
        val key2 = RemoteStateInstanceKey()

        assertThat(key1).isNotEqualTo(key2)
    }

    @Test
    fun crossTypeCollisions_ToString() {
        val intOp = RemoteIntOperationKey.ToRemoteString
        val floatOp = RemoteFloatOperationKey.ToRemoteString

        val intKey = RemoteOperationCacheKey.create(intOp, 10.ri)
        val floatKey = RemoteOperationCacheKey.create(floatOp, 10f.rf)

        // These should NOT be equal because the operation enums are different types
        assertThat(intKey).isNotEqualTo(floatKey)
    }

    @Test
    fun crossTypeCollisions_Plus() {
        val intOp = RemoteIntOperationKey.Add
        val floatOp = RemoteFloatOperationKey.Plus

        val intKey = RemoteOperationCacheKey.create(intOp, 10.ri, 5.ri)
        val floatKey = RemoteOperationCacheKey.create(floatOp, 10f.rf, 5f.rf)

        assertThat(intKey).isNotEqualTo(floatKey)
    }

    @Test
    fun remoteStateIdKey_Equality() {
        val key1 = RemoteStateIdKey(10)
        val key1Dup = RemoteStateIdKey(10)
        val key2 = RemoteStateIdKey(20)

        assertThat(key1).isEqualTo(key1Dup)
        assertThat(key1.hashCode()).isEqualTo(key1Dup.hashCode())

        assertThat(key1).isNotEqualTo(key2)
    }

    @Test
    fun remoteStateIdKey_toDebugString() {
        assertThat(RemoteStateIdKey(RemoteContext.ID_CONTINUOUS_SEC).toDebugString())
            .isEqualTo("context:continuous_sec")
        assertThat(RemoteStateIdKey(RemoteContext.ID_TIME_IN_SEC).toDebugString())
            .isEqualTo("context:time_in_sec")
        assertThat(RemoteStateIdKey(RemoteContext.ID_TIME_IN_MIN).toDebugString())
            .isEqualTo("context:time_in_min")
        assertThat(RemoteStateIdKey(RemoteContext.ID_TIME_IN_HR).toDebugString())
            .isEqualTo("context:time_in_hr")
        assertThat(RemoteStateIdKey(RemoteContext.ID_WINDOW_WIDTH).toDebugString())
            .isEqualTo("context:window_width")
        assertThat(RemoteStateIdKey(RemoteContext.ID_WINDOW_HEIGHT).toDebugString())
            .isEqualTo("context:window_height")
        assertThat(RemoteStateIdKey(RemoteContext.ID_COMPONENT_WIDTH).toDebugString())
            .isEqualTo("context:component_width")
        assertThat(RemoteStateIdKey(RemoteContext.ID_COMPONENT_HEIGHT).toDebugString())
            .isEqualTo("context:component_height")
        assertThat(RemoteStateIdKey(RemoteContext.ID_CALENDAR_MONTH).toDebugString())
            .isEqualTo("context:calendar_month")
        assertThat(RemoteStateIdKey(RemoteContext.ID_OFFSET_TO_UTC).toDebugString())
            .isEqualTo("context:offset_to_utc")
        assertThat(RemoteStateIdKey(RemoteContext.ID_WEEK_DAY).toDebugString())
            .isEqualTo("context:week_day")
        assertThat(RemoteStateIdKey(RemoteContext.ID_DAY_OF_MONTH).toDebugString())
            .isEqualTo("context:day_of_month")
        assertThat(RemoteStateIdKey(RemoteContext.ID_DAY_OF_YEAR).toDebugString())
            .isEqualTo("context:day_of_year")
        assertThat(RemoteStateIdKey(RemoteContext.ID_YEAR).toDebugString())
            .isEqualTo("context:year")
        assertThat(RemoteStateIdKey(RemoteContext.ID_TOUCH_POS_X).toDebugString())
            .isEqualTo("context:touch_pos_x")
        assertThat(RemoteStateIdKey(RemoteContext.ID_TOUCH_POS_Y).toDebugString())
            .isEqualTo("context:touch_pos_y")
        assertThat(RemoteStateIdKey(RemoteContext.ID_TOUCH_VEL_X).toDebugString())
            .isEqualTo("context:touch_vel_x")
        assertThat(RemoteStateIdKey(RemoteContext.ID_TOUCH_VEL_Y).toDebugString())
            .isEqualTo("context:touch_vel_y")
        assertThat(RemoteStateIdKey(RemoteContext.ID_ACCELERATION_X).toDebugString())
            .isEqualTo("context:acceleration_x")
        assertThat(RemoteStateIdKey(RemoteContext.ID_ACCELERATION_Y).toDebugString())
            .isEqualTo("context:acceleration_y")
        assertThat(RemoteStateIdKey(RemoteContext.ID_ACCELERATION_Z).toDebugString())
            .isEqualTo("context:acceleration_z")
        assertThat(RemoteStateIdKey(RemoteContext.ID_GYRO_ROT_X).toDebugString())
            .isEqualTo("context:gyro_rot_x")
        assertThat(RemoteStateIdKey(RemoteContext.ID_GYRO_ROT_Y).toDebugString())
            .isEqualTo("context:gyro_rot_y")
        assertThat(RemoteStateIdKey(RemoteContext.ID_GYRO_ROT_Z).toDebugString())
            .isEqualTo("context:gyro_rot_z")
        assertThat(RemoteStateIdKey(RemoteContext.ID_MAGNETIC_X).toDebugString())
            .isEqualTo("context:magnetic_x")
        assertThat(RemoteStateIdKey(RemoteContext.ID_MAGNETIC_Y).toDebugString())
            .isEqualTo("context:magnetic_y")
        assertThat(RemoteStateIdKey(RemoteContext.ID_MAGNETIC_Z).toDebugString())
            .isEqualTo("context:magnetic_z")
        assertThat(RemoteStateIdKey(RemoteContext.ID_LIGHT).toDebugString())
            .isEqualTo("context:light")
        assertThat(RemoteStateIdKey(RemoteContext.ID_DENSITY).toDebugString())
            .isEqualTo("context:density")
        assertThat(RemoteStateIdKey(RemoteContext.ID_API_LEVEL).toDebugString())
            .isEqualTo("context:api_level")
        assertThat(RemoteStateIdKey(RemoteContext.ID_TOUCH_EVENT_TIME).toDebugString())
            .isEqualTo("context:touch_event_time")
        assertThat(RemoteStateIdKey(RemoteContext.ID_ANIMATION_TIME).toDebugString())
            .isEqualTo("context:animation_time")
        assertThat(RemoteStateIdKey(RemoteContext.ID_ANIMATION_DELTA_TIME).toDebugString())
            .isEqualTo("context:animation_delta_time")
        assertThat(RemoteStateIdKey(RemoteContext.ID_EPOCH_SECOND).toDebugString())
            .isEqualTo("context:epoch_second")
        assertThat(RemoteStateIdKey(RemoteContext.ID_FONT_SIZE).toDebugString())
            .isEqualTo("context:font_size")
        assertThat(RemoteStateIdKey(9999).toDebugString()).isEqualTo("context:#9999")
    }

    @Test
    fun floatArrayCacheKey_Equality() {
        val array1 = floatArrayOf(1f, 2f)
        val array2 = floatArrayOf(1f, 2f)
        val array3 = floatArrayOf(1f, 3f)

        val key1 = FloatArrayCacheKey(array1)
        val key1Dup = FloatArrayCacheKey(array2)
        val key2 = FloatArrayCacheKey(array3)

        assertThat(key1).isEqualTo(key1Dup)
        assertThat(key1.hashCode()).isEqualTo(key1Dup.hashCode())

        assertThat(key1).isNotEqualTo(key2)
    }

    @Test
    fun floatArrayCacheKey_DistinguishesNanEncodedIds() {
        val key1 = FloatArrayCacheKey(floatArrayOf(Utils.asNan(42), 1f))
        val key1Dup = FloatArrayCacheKey(floatArrayOf(Utils.asNan(42), 1f))
        val key2 = FloatArrayCacheKey(floatArrayOf(Utils.asNan(43), 1f))

        assertThat(key1).isEqualTo(key1Dup)
        assertThat(key1.hashCode()).isEqualTo(key1Dup.hashCode())

        assertThat(key1).isNotEqualTo(key2)
    }

    @Test
    fun hashCode_IsStableAfterMemoization() {
        val keys =
            listOf(
                RemoteConstantCacheKey(10f),
                RemoteNamedCacheKey(RemoteValue.Domain.User, "test"),
                RemoteStateIdKey(123),
                RemoteComponentCacheKey(1, "width"),
                RemoteOperationCacheKey.create(RemoteFloatOperationKey.Plus, 1f.rf, 2f.rf),
                FloatArrayCacheKey(floatArrayOf(1f)),
            )

        for (key in keys) {
            val hash1 = key.hashCode()
            val hash2 = key.hashCode()
            assertThat(hash1).isEqualTo(hash2)
            assertThat(hash1).isNotEqualTo(0)
        }
    }

    @Test
    fun remoteConstantCacheKey_FloatNaN_NotSupported() {
        val t = assertFails { RemoteConstantCacheKey(Utils.asNan(101)) }
        assertThat(t.message).isEqualTo("Float constant value cannot be NaN")
    }

    @Test
    fun remoteConstantCacheKey_DoubleNaN_NotSupported() {
        val nan1 = java.lang.Double.longBitsToDouble(0x7ff0000000000001L)
        val t = assertFails { RemoteConstantCacheKey(nan1) }
        assertThat(t.message).isEqualTo("Double constant value cannot be NaN")
    }

    /**
     * Verifies that [RemoteOperationCacheKey] produces a deterministic hash code based on the
     * enum's declaring class name and constant name rather than identity hash code.
     */
    @Test
    fun remoteOperationCacheKey_HashCode_IsDeterministic() {
        val op = RemoteFloatOperationKey.Plus
        val key = RemoteOperationCacheKey.create(op, 10f.rf, 5f.rf)
        val expectedOpHash = op.declaringJavaClass.name.hashCode() + op.name.hashCode()
        val expectedHash =
            (31 * expectedOpHash + key.args.hashCode()).let { if (it == 0) 1 else it }
        assertThat(key.hashCode()).isEqualTo(expectedHash)
    }

    /**
     * Verifies that [RemoteConstantCacheKey] produces a deterministic hash code for enum values.
     */
    @Test
    fun remoteConstantCacheKey_Enum_HashCode_IsDeterministic() {
        val op = RemoteFloatOperationKey.Plus
        val key = RemoteConstantCacheKey(op)
        val expectedHash =
            (op.declaringJavaClass.name.hashCode() + op.name.hashCode()).let {
                if (it == 0) 1 else it
            }
        assertThat(key.hashCode()).isEqualTo(expectedHash)
    }

    private enum class PlainNonRemoteOperationEnum {
        Alpha,
        Beta,
    }

    private class CustomTestCacheKey(
        private val deterministic: Boolean,
        private val finiteFloats: Boolean = true,
    ) : RemoteStateCacheKey {
        override fun toDebugString(): String = "custom($deterministic, $finiteFloats)"

        override fun isDeterministic(requireFiniteFloats: Boolean): Boolean =
            deterministic && (!requireFiniteFloats || finiteFloats)
    }

    @Test
    fun computeExpressionFlags_synthesizesDeterminismAndNonFiniteFlags() {
        val finiteConst = RemoteConstantCacheKey(4f)
        val zeroConst = RemoteConstantCacheKey(0f)
        val infConst = RemoteConstantCacheKey(Float.POSITIVE_INFINITY)
        val nanIdKey = RemoteStateIdKey(0)
        val nanEncodingInvalidIdKey = RemoteStateIdKey(-1)
        val varIdKey = RemoteStateIdKey(42)
        val detFiniteMask = FLAG_DETERMINISTIC or FLAG_HAS_NON_FINITE_FLOAT

        // Standard deterministic, finite arithmetic op
        assertThat(
                RemoteOperationCacheKey.computeExpressionFlags(
                    RemoteFloatOperationKey.Plus,
                    listOf(varIdKey, finiteConst),
                ) and detFiniteMask
            )
            .isEqualTo(FLAG_DETERMINISTIC)

        // Non-deterministic op clears FLAG_DETERMINISTIC
        assertThat(
                RemoteOperationCacheKey.computeExpressionFlags(
                    RemoteFloatOperationKey.Rand,
                    emptyList(),
                ) and detFiniteMask
            )
            .isEqualTo(0)

        // Plain Enum not implementing RemoteOperation defaults to deterministic & finite
        assertThat(
                RemoteOperationCacheKey.computeExpressionFlags(
                    PlainNonRemoteOperationEnum.Alpha,
                    listOf(varIdKey, finiteConst),
                ) and detFiniteMask
            )
            .isEqualTo(FLAG_DETERMINISTIC)

        // mayProduceNonFiniteFloatForArgs sets FLAG_HAS_NON_FINITE_FLOAT for Div by 0f, dynamic
        // Div, and Ln
        assertThat(
                RemoteOperationCacheKey.computeExpressionFlags(
                    RemoteFloatOperationKey.Div,
                    listOf(varIdKey, finiteConst),
                ) and detFiniteMask
            )
            .isEqualTo(FLAG_DETERMINISTIC)
        assertThat(
                RemoteOperationCacheKey.computeExpressionFlags(
                    RemoteFloatOperationKey.Div,
                    listOf(varIdKey, zeroConst),
                ) and detFiniteMask
            )
            .isEqualTo(FLAG_DETERMINISTIC or FLAG_HAS_NON_FINITE_FLOAT)
        assertThat(
                RemoteOperationCacheKey.computeExpressionFlags(
                    RemoteFloatOperationKey.Div,
                    listOf(varIdKey, varIdKey),
                ) and detFiniteMask
            )
            .isEqualTo(FLAG_DETERMINISTIC or FLAG_HAS_NON_FINITE_FLOAT)
        assertThat(
                RemoteOperationCacheKey.computeExpressionFlags(
                    RemoteFloatOperationKey.Ln,
                    listOf(varIdKey),
                ) and detFiniteMask
            )
            .isEqualTo(FLAG_DETERMINISTIC or FLAG_HAS_NON_FINITE_FLOAT)
        assertThat(
                RemoteOperationCacheKey.computeExpressionFlags(
                    RemoteFloatOperationKey.Cbrt,
                    listOf(varIdKey),
                ) and detFiniteMask
            )
            .isEqualTo(FLAG_DETERMINISTIC or FLAG_HAS_NON_FINITE_FLOAT)

        // Propagates FLAG_HAS_NON_FINITE_FLOAT from Infinity constant and literal NaN ID (id == 0)
        assertThat(
                RemoteOperationCacheKey.computeExpressionFlags(
                    RemoteFloatOperationKey.Plus,
                    listOf(varIdKey, infConst),
                ) and detFiniteMask
            )
            .isEqualTo(FLAG_DETERMINISTIC or FLAG_HAS_NON_FINITE_FLOAT)
        assertThat(
                RemoteOperationCacheKey.computeExpressionFlags(
                    RemoteFloatOperationKey.Plus,
                    listOf(varIdKey, nanIdKey),
                ) and detFiniteMask
            )
            .isEqualTo(FLAG_DETERMINISTIC or FLAG_HAS_NON_FINITE_FLOAT)
        assertThat(
                RemoteOperationCacheKey.computeExpressionFlags(
                    RemoteFloatOperationKey.Plus,
                    listOf(varIdKey, nanEncodingInvalidIdKey),
                ) and detFiniteMask
            )
            .isEqualTo(FLAG_DETERMINISTIC or FLAG_HAS_NON_FINITE_FLOAT)

        // Both non-deterministic AND non-finite combines to FLAG_HAS_NON_FINITE_FLOAT (det == 0)
        val randKey = RemoteOperationCacheKey.create(RemoteFloatOperationKey.Rand)
        assertThat(
                RemoteOperationCacheKey.computeExpressionFlags(
                    RemoteFloatOperationKey.Plus,
                    listOf(randKey, infConst),
                ) and detFiniteMask
            )
            .isEqualTo(FLAG_HAS_NON_FINITE_FLOAT)

        // Custom RemoteStateCacheKey not extending BaseRemoteStateCacheKey falls back to
        // isDeterministic(requireFiniteFloats = false/true)
        assertThat(
                RemoteOperationCacheKey.computeExpressionFlags(
                    RemoteFloatOperationKey.Plus,
                    listOf(CustomTestCacheKey(deterministic = true), finiteConst),
                ) and detFiniteMask
            )
            .isEqualTo(FLAG_DETERMINISTIC)
        assertThat(
                RemoteOperationCacheKey.computeExpressionFlags(
                    RemoteFloatOperationKey.Plus,
                    listOf(
                        CustomTestCacheKey(deterministic = true, finiteFloats = false),
                        finiteConst,
                    ),
                ) and detFiniteMask
            )
            .isEqualTo(FLAG_DETERMINISTIC or FLAG_HAS_NON_FINITE_FLOAT)
        assertThat(
                RemoteOperationCacheKey.computeExpressionFlags(
                    RemoteFloatOperationKey.Plus,
                    listOf(CustomTestCacheKey(deterministic = false), finiteConst),
                ) and detFiniteMask
            )
            .isEqualTo(0)
    }

    @Test
    fun computeExpressionFlags_synthesizesConstantFoldAndStateIdFlags() {
        val namedKey = RemoteNamedCacheKey(RemoteValue.Domain.User, "x")
        val constKey = RemoteConstantCacheKey(4.5f)
        val varIdKey = RemoteStateIdKey(42)
        val instanceKey = RemoteStateInstanceKey()
        val arrayKey = RemoteStateArrayKey(4)
        val foldAndIdMask = FLAG_CAN_CONSTANT_FOLD or FLAG_HAS_STATE_ID

        // Pure named/constant op is foldable with no state IDs
        assertThat(
                RemoteOperationCacheKey.computeExpressionFlags(
                    RemoteFloatOperationKey.Plus,
                    listOf(namedKey, constKey),
                ) and foldAndIdMask
            )
            .isEqualTo(FLAG_CAN_CONSTANT_FOLD)

        // State ID propagates FLAG_HAS_STATE_ID while remaining structurally foldable
        assertThat(
                RemoteOperationCacheKey.computeExpressionFlags(
                    RemoteFloatOperationKey.Plus,
                    listOf(varIdKey, constKey),
                ) and foldAndIdMask
            )
            .isEqualTo(FLAG_CAN_CONSTANT_FOLD or FLAG_HAS_STATE_ID)

        // Plain non-RemoteOperation enum is conservatively non-foldable
        assertThat(
                RemoteOperationCacheKey.computeExpressionFlags(
                    PlainNonRemoteOperationEnum.Alpha,
                    listOf(namedKey, constKey),
                ) and foldAndIdMask
            )
            .isEqualTo(0)

        // forceRemote = true Reference, Anim, Rand, instance keys, and array keys cannot fold
        assertThat(
                RemoteOperationCacheKey.computeExpressionFlags(
                    RemoteFloatOperationKey.Reference,
                    listOf(namedKey, RemoteConstantCacheKey(true)),
                ) and foldAndIdMask
            )
            .isEqualTo(0)
        assertThat(
                RemoteOperationCacheKey.computeExpressionFlags(
                    RemoteFloatOperationKey.Anim,
                    listOf(namedKey, FloatArrayCacheKey(floatArrayOf(0.5f))),
                ) and foldAndIdMask
            )
            .isEqualTo(0)
        assertThat(
                RemoteOperationCacheKey.computeExpressionFlags(
                    RemoteFloatOperationKey.Plus,
                    listOf(instanceKey, constKey),
                ) and foldAndIdMask
            )
            .isEqualTo(0)
        assertThat(
                RemoteOperationCacheKey.computeExpressionFlags(
                    RemoteFloatOperationKey.Plus,
                    listOf(arrayKey, constKey),
                ) and foldAndIdMask
            )
            .isEqualTo(0)

        // Custom non-Base key marks FLAG_HAS_STATE_ID so custom predicates are still consulted
        assertThat(
                RemoteOperationCacheKey.computeExpressionFlags(
                    RemoteFloatOperationKey.Plus,
                    listOf(CustomTestCacheKey(deterministic = true), constKey),
                ) and foldAndIdMask
            )
            .isEqualTo(FLAG_CAN_CONSTANT_FOLD or FLAG_HAS_STATE_ID)
    }

    @Test
    fun constantSingletons_reuseInstancesAndPreserveSignedZero() {
        assertThat(RemoteBoolean(true)).isSameInstanceAs(RemoteBoolean(true))
        assertThat(RemoteBoolean(false)).isSameInstanceAs(RemoteBoolean(false))
        assertThat(RemoteBoolean(true)).isNotSameInstanceAs(RemoteBoolean(false))

        assertThat(RemoteFloat(0f)).isSameInstanceAs(RemoteFloat(0f))
        assertThat(RemoteFloat(1f)).isSameInstanceAs(RemoteFloat(1f))
        val negZero = RemoteFloat(-0f)
        assertThat(negZero).isNotSameInstanceAs(RemoteFloat(0f))
        assertThat(negZero.constantValue.toRawBits()).isEqualTo((-0f).toRawBits())

        assertThat(RemoteInt(0)).isSameInstanceAs(RemoteInt(0))
        assertThat(RemoteInt(1)).isSameInstanceAs(RemoteInt(1))
    }

    @Test
    fun constantCacheKey_skipsWeakRefForSelfReconstructibleConstantsAndRetainsOthers() {
        val selfReconstructible: List<RemoteValue<*>> =
            listOf(
                RemoteFloat(3.5f),
                RemoteFloat(0f),
                RemoteFloat(-0f),
                RemoteInt(42),
                RemoteInt(1),
                RemoteBoolean(true),
                RemoteLong(7L),
                RemoteString("hello"),
            )

        for (value in selfReconstructible) {
            val key = value.cacheKey as RemoteConstantCacheKey
            assertThat(key.getState()).isNull()
            assertThat(key.getOrCreateValueOrNull()).isEqualTo(value)
            assertThat(key.expressionFlags)
                .isEqualTo(RemoteConstantCacheKey(key.value).expressionFlags)
        }

        val reconstructedNegZero = RemoteFloat(-0f).cacheKey.getOrCreateValueOrNull() as RemoteFloat
        assertThat(reconstructedNegZero.constantValue.toRawBits()).isEqualTo((-0f).toRawBits())

        // Reconstructing RemoteBoolean from constant RemoteInt folds to singletons without WeakRef.
        val reconstructedTrue =
            BooleanOperationKey.RemoteBoolean.reconstruct(listOf(RemoteInt(1))) as RemoteBoolean
        val reconstructedFalse =
            BooleanOperationKey.RemoteBoolean.reconstruct(listOf(RemoteInt(0))) as RemoteBoolean
        assertThat(reconstructedTrue).isSameInstanceAs(RemoteBoolean(true))
        assertThat(reconstructedFalse).isSameInstanceAs(RemoteBoolean(false))
        assertThat((RemoteBoolean(RemoteInt(1)).cacheKey as RemoteConstantCacheKey).getState())
            .isNull()

        // Non-self-reconstructible constants (e.g. RemoteEnum) retain their state weakly.
        val enumVal = RemoteEnum(PlainNonRemoteOperationEnum.Alpha)
        assertThat((enumVal.cacheKey as BaseRemoteStateCacheKey).getState())
            .isSameInstanceAs(enumVal)

        // Public constructor defaults to retaining state weakly for custom/platform constants.
        val customKey = RemoteConstantCacheKey("url://image")
        val customFloat = RemoteFloat(cacheKey = customKey) { 1f.rf }
        assertThat(customKey.getState()).isSameInstanceAs(customFloat)
    }

    @Test
    fun hashCode_zeroHashKeysAreThreadSafe() {
        val threads = 4
        val errors = AtomicInteger(0)
        repeat(200) {
            val freshZeroKeys =
                listOf(
                    RemoteConstantCacheKey(0f, retainState = false),
                    RemoteConstantCacheKey(0, retainState = false),
                    RemoteStateIdKey(0),
                )
            val startLatch = CountDownLatch(1)
            val workers =
                List(threads) {
                    Thread {
                        startLatch.await()
                        for (k in freshZeroKeys) {
                            if (k.hashCode() != 1) {
                                errors.incrementAndGet()
                            }
                        }
                    }
                        .apply { start() }
                }
            startLatch.countDown()
            workers.forEach { it.join() }
        }
        assertThat(errors.get()).isEqualTo(0)
    }
}
