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

package androidx.ink.authoring.internal

import android.graphics.Matrix
import android.view.InputDevice
import android.view.MotionEvent
import androidx.ink.authoring.testing.MultiTouchInputCreator
import androidx.ink.brush.ExperimentalInkBarrelTwistApi
import androidx.ink.brush.InputToolType
import androidx.ink.nativeloader.InkInternalOnlyApi
import androidx.ink.strokes.StrokeInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.google.common.truth.Correspondence
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

private const val PI: Float = kotlin.math.PI.toFloat()

@RunWith(AndroidJUnit4::class)
@SmallTest
@OptIn(InkInternalOnlyApi::class, ExperimentalInkBarrelTwistApi::class)
class StrokeInputPoolTest {

    @Test
    fun obtain_withDefaultArgs_shouldGetStrokeInputThatMatchesParameters() {
        val pool = StrokeInputPool()

        val input = pool.obtain(x = 1F, y = 2F, elapsedTimeMillis = 3L)

        assertThat(input.x).isEqualTo(1F)
        assertThat(input.y).isEqualTo(2F)
        assertThat(input.elapsedTimeMillis).isEqualTo(3L)
        assertThat(input.toolType).isEqualTo(InputToolType.UNKNOWN)
        assertThat(input.pressure).isEqualTo(StrokeInput.NO_PRESSURE)
        assertThat(input.tiltRadians).isEqualTo(StrokeInput.NO_TILT)
        assertThat(input.orientationRadians).isEqualTo(StrokeInput.NO_ORIENTATION)
        assertThat(input.getBarrelTwistRadians()).isEqualTo(StrokeInput.NO_BARREL_TWIST)
    }

    @Test
    fun obtain_withCustomArgs_shouldGetStrokeInputThatMatchesParameters() {
        val pool = StrokeInputPool()

        val input =
            pool.obtain(
                x = 1F,
                y = 2F,
                elapsedTimeMillis = 3L,
                toolType = InputToolType.STYLUS,
                pressure = 4F,
                orientationRadians = 5F,
                tiltRadians = 6F,
                barrelTwistRadians = 7F,
            )

        assertThat(input.x).isEqualTo(1F)
        assertThat(input.y).isEqualTo(2F)
        assertThat(input.elapsedTimeMillis).isEqualTo(3L)
        assertThat(input.toolType).isEqualTo(InputToolType.STYLUS)
        assertThat(input.pressure).isEqualTo(4F)
        assertThat(input.orientationRadians).isEqualTo(5F)
        assertThat(input.tiltRadians).isEqualTo(6F)
        assertThat(input.getBarrelTwistRadians()).isEqualTo(7F)
    }

    @Test
    fun obtain_whenCalledTwiceWithoutRecycle_shouldReturnDifferentInstances() {
        val pool = StrokeInputPool()

        val input1 = pool.obtain(x = 1F, y = 2F, elapsedTimeMillis = 3L)
        val input2 = pool.obtain(x = 4F, y = 5F, elapsedTimeMillis = 6L)

        assertThat(input2).isNotSameInstanceAs(input1)
        assertThat(input1.x).isEqualTo(1F)
        assertThat(input1.y).isEqualTo(2F)
        assertThat(input1.elapsedTimeMillis).isEqualTo(3L)
        assertThat(input2.x).isEqualTo(4F)
        assertThat(input2.y).isEqualTo(5F)
        assertThat(input2.elapsedTimeMillis).isEqualTo(6L)
    }

    @Test
    fun obtain_afterPreviousRecycle_shouldReceiveSameInstance() {
        // Get a pool with zero pre-allocated instances to be able to verify with instance equality.
        val pool = StrokeInputPool(0)
        val input = pool.obtain(x = 1F, y = 2F, elapsedTimeMillis = 3L)
        pool.recycle(input)

        val anotherInput = pool.obtain(x = 4F, y = 5F, elapsedTimeMillis = 6L)

        assertThat(anotherInput).isSameInstanceAs(input)
        assertThat(input.x).isEqualTo(4F)
        assertThat(input.y).isEqualTo(5F)
        assertThat(input.elapsedTimeMillis).isEqualTo(6L)
    }

    @Test
    fun obtainCopy_copiesAllFieldsToIndependentPooledInstance() {
        val pool = StrokeInputPool(0)
        val original =
            StrokeInput.create(
                x = 1F,
                y = 2F,
                elapsedTimeMillis = 3L,
                toolType = InputToolType.STYLUS,
                strokeUnitLengthCm = 0.25F,
                pressure = 0.4F,
                tiltRadians = 0.5F,
                orientationRadians = 0.6F,
                barrelTwistRadians = 0.7F,
            )

        val copy = pool.obtainCopy(original)

        assertThat(copy).isNotSameInstanceAs(original)
        assertThat(copy).isEqualTo(original)

        original.update(x = 99F, y = 88F, elapsedTimeMillis = 77L, toolType = InputToolType.TOUCH)
        assertThat(copy.x).isEqualTo(1F)
        assertThat(copy.y).isEqualTo(2F)
        assertThat(copy.elapsedTimeMillis).isEqualTo(3L)
        assertThat(copy.toolType).isEqualTo(InputToolType.STYLUS)
        assertThat(copy.strokeUnitLengthCm).isEqualTo(0.25F)
        assertThat(copy.pressure).isEqualTo(0.4F)
        assertThat(copy.tiltRadians).isEqualTo(0.5F)
        assertThat(copy.orientationRadians).isEqualTo(0.6F)
        assertThat(copy.getBarrelTwistRadians()).isEqualTo(0.7F)

        pool.recycle(copy)
        val reused = pool.obtain(x = 10F, y = 20F, elapsedTimeMillis = 30L)
        assertThat(reused).isSameInstanceAs(copy)
        assertThat(original.x).isEqualTo(99F)
    }

    @Test
    fun obtainSingleValueForMotionEvent() {
        val pool = StrokeInputPool()
        val motionEventToStrokeCoordinatesTransform =
            Matrix().apply {
                setScale(3F, 3F)
                postTranslate(10F, 50F)
            }
        val gestureStartTime = 3000L

        val pointerIdsToStrokeInputs = mutableMapOf<Int, MutableList<StrokeInput>>()
        MultiTouchInputCreator(
                pointerCount = 2,
                toolType = MotionEvent.TOOL_TYPE_FINGER,
                historyIncrements = 3,
                downtime = gestureStartTime,
            )
            .runGestureWith {
                for (pointerIndex in 0 until it.pointerCount) {
                    val pointerId = it.getPointerId(pointerIndex)
                    val pointerInputList =
                        pointerIdsToStrokeInputs.calculateIfAbsent(pointerId) { mutableListOf() }
                    pointerInputList.add(
                        pool.obtainSingleValueForMotionEvent(
                            it,
                            pointerIndex,
                            motionEventToStrokeCoordinatesTransform,
                            gestureStartTime,
                        )
                    )
                }
            }

        assertThat(pointerIdsToStrokeInputs).hasSize(2)
        assertThat(pointerIdsToStrokeInputs.keys).isEqualTo(setOf(9000, 9001))
        assertThat(pointerIdsToStrokeInputs[9000]!!)
            .comparingElementsUsing(strokeInputNearEqual())
            .containsExactly(
                StrokeInput.create(
                    x = 10F,
                    y = 50F,
                    elapsedTimeMillis = 0,
                    toolType = InputToolType.TOUCH,
                ),
                StrokeInput.create(
                    x = 10F,
                    y = 50F,
                    elapsedTimeMillis = 0,
                    toolType = InputToolType.TOUCH,
                ),
                StrokeInput.create(
                    x = 310F,
                    y = 350F,
                    elapsedTimeMillis = 30,
                    toolType = InputToolType.TOUCH,
                ),
                StrokeInput.create(
                    x = 610F,
                    y = 650F,
                    elapsedTimeMillis = 60,
                    toolType = InputToolType.TOUCH,
                ),
                StrokeInput.create(
                    x = 910F,
                    y = 950F,
                    elapsedTimeMillis = 90,
                    toolType = InputToolType.TOUCH,
                ),
                StrokeInput.create(
                    x = 1210F,
                    y = 1250F,
                    elapsedTimeMillis = 120,
                    toolType = InputToolType.TOUCH,
                ),
                StrokeInput.create(
                    x = 1210F,
                    y = 1250F,
                    elapsedTimeMillis = 150,
                    toolType = InputToolType.TOUCH,
                ),
                StrokeInput.create(
                    x = 1210F,
                    y = 1250F,
                    elapsedTimeMillis = 150,
                    toolType = InputToolType.TOUCH,
                ),
            )

        assertThat(pointerIdsToStrokeInputs[9001]!!)
            .comparingElementsUsing(strokeInputNearEqual())
            .containsExactly(
                StrokeInput.create(
                    x = 310F,
                    y = 50F,
                    elapsedTimeMillis = 0,
                    toolType = InputToolType.TOUCH,
                ),
                StrokeInput.create(
                    x = 610F,
                    y = 350F,
                    elapsedTimeMillis = 30,
                    toolType = InputToolType.TOUCH,
                ),
                StrokeInput.create(
                    x = 910F,
                    y = 650F,
                    elapsedTimeMillis = 60,
                    toolType = InputToolType.TOUCH,
                ),
                StrokeInput.create(
                    x = 1210F,
                    y = 950F,
                    elapsedTimeMillis = 90,
                    toolType = InputToolType.TOUCH,
                ),
                StrokeInput.create(
                    x = 1510F,
                    y = 1250F,
                    elapsedTimeMillis = 120,
                    toolType = InputToolType.TOUCH,
                ),
                StrokeInput.create(
                    x = 1510F,
                    y = 1250F,
                    elapsedTimeMillis = 150,
                    toolType = InputToolType.TOUCH,
                ),
            )
    }

    @Test
    fun obtainSingleValueForMotionEvent_withZeroBarrelTwist() {
        val pool = StrokeInputPool()
        val zeroTwistEvent =
            obtainStylusMotionEventWithAxisRz(
                downTime = 1000L,
                eventTime = 1000L,
                action = MotionEvent.ACTION_DOWN,
                x = 10f,
                y = 20f,
                axisRz = 0f,
            )

        assertThat(
                pool
                    .obtainSingleValueForMotionEvent(
                        zeroTwistEvent,
                        pointerIndex = 0,
                        motionEventToStrokeTransform = Matrix(),
                        strokeStartTimeMillis = 1000L,
                        forceHasBarrelTwist = null,
                    )
                    .getBarrelTwistRadians()
            )
            .isEqualTo(StrokeInput.NO_BARREL_TWIST)

        assertThat(
                pool
                    .obtainSingleValueForMotionEvent(
                        zeroTwistEvent,
                        pointerIndex = 0,
                        motionEventToStrokeTransform = Matrix(),
                        strokeStartTimeMillis = 1000L,
                        forceHasBarrelTwist = true,
                    )
                    .getBarrelTwistRadians()
            )
            .isWithin(0.001f)
            .of(0f)
    }

    @Test
    fun obtainSingleValueForMotionEvent_withNonZeroBarrelTwist() {
        val pool = StrokeInputPool()
        val nonZeroTwistEvent =
            obtainStylusMotionEventWithAxisRz(
                downTime = 1000L,
                eventTime = 1000L,
                action = MotionEvent.ACTION_DOWN,
                x = 10f,
                y = 20f,
                axisRz = -0.5f,
            )

        assertThat(
                pool
                    .obtainSingleValueForMotionEvent(
                        nonZeroTwistEvent,
                        pointerIndex = 0,
                        motionEventToStrokeTransform = Matrix(),
                        strokeStartTimeMillis = 1000L,
                        forceHasBarrelTwist = null,
                    )
                    .getBarrelTwistRadians()
            )
            .isWithin(0.001f)
            .of(0.5f * PI)

        assertThat(
                pool
                    .obtainSingleValueForMotionEvent(
                        nonZeroTwistEvent,
                        pointerIndex = 0,
                        motionEventToStrokeTransform = Matrix(),
                        strokeStartTimeMillis = 1000L,
                        forceHasBarrelTwist = false,
                    )
                    .getBarrelTwistRadians()
            )
            .isEqualTo(StrokeInput.NO_BARREL_TWIST)
    }

    @Test
    fun convertAxisOrientationToOrientationRadians_convertsAngles() {
        assertThat(convertAxisOrientationToOrientationRadians(-0.5f * PI)).isWithin(0.001f).of(0f)
        assertThat(convertAxisOrientationToOrientationRadians(-0.25f * PI))
            .isWithin(0.001f)
            .of(0.25f * PI)
        assertThat(convertAxisOrientationToOrientationRadians(0f)).isWithin(0.001f).of(0.5f * PI)
        assertThat(convertAxisOrientationToOrientationRadians(0.25f * PI))
            .isWithin(0.001f)
            .of(0.75f * PI)
        assertThat(convertAxisOrientationToOrientationRadians(0.5f * PI)).isWithin(0.001f).of(PI)
        assertThat(convertAxisOrientationToOrientationRadians(0.75f * PI))
            .isWithin(0.001f)
            .of(1.25f * PI)
        assertThat(convertAxisOrientationToOrientationRadians(PI)).isWithin(0.001f).of(1.5f * PI)
        assertThat(convertAxisOrientationToOrientationRadians(-PI)).isWithin(0.001f).of(1.5f * PI)
        assertThat(convertAxisOrientationToOrientationRadians(-0.75f * PI))
            .isWithin(0.001f)
            .of(1.75f * PI)
    }

    @Test
    fun convertAxisRzToBarrelTwistRadians_convertsAngles() {
        assertThat(convertAxisRzToBarrelTwistRadians(0f)).isWithin(0.001f).of(0f)
        assertThat(convertAxisRzToBarrelTwistRadians(-0.25f)).isWithin(0.001f).of(0.25f * PI)
        assertThat(convertAxisRzToBarrelTwistRadians(-0.5f)).isWithin(0.001f).of(0.5f * PI)
        assertThat(convertAxisRzToBarrelTwistRadians(-0.75f)).isWithin(0.001f).of(0.75f * PI)
        assertThat(convertAxisRzToBarrelTwistRadians(-1f)).isWithin(0.001f).of(PI)
        assertThat(convertAxisRzToBarrelTwistRadians(1f)).isWithin(0.001f).of(PI)
        assertThat(convertAxisRzToBarrelTwistRadians(0.75f)).isWithin(0.001f).of(1.25f * PI)
        assertThat(convertAxisRzToBarrelTwistRadians(0.5f)).isWithin(0.001f).of(1.5f * PI)
        assertThat(convertAxisRzToBarrelTwistRadians(0.25f)).isWithin(0.001f).of(1.75f * PI)
    }
}

private fun obtainStylusMotionEventWithAxisRz(
    downTime: Long,
    eventTime: Long,
    action: Int,
    x: Float,
    y: Float,
    axisRz: Float,
): MotionEvent =
    MotionEvent.obtain(
        /* downTime = */ downTime,
        /* eventTime = */ eventTime,
        /* action = */ action,
        /* pointerCount = */ 1,
        /* pointerProperties = */ arrayOf(
            MotionEvent.PointerProperties().apply {
                id = 0
                toolType = MotionEvent.TOOL_TYPE_STYLUS
            }
        ),
        /* pointerCoords = */ arrayOf(
            MotionEvent.PointerCoords().apply {
                this.x = x
                this.y = y
                setAxisValue(MotionEvent.AXIS_RZ, axisRz)
            }
        ),
        /* metaState = */ 0,
        /* buttonState = */ 0,
        /* xPrecision = */ 1f,
        /* yPrecision = */ 1f,
        /* deviceId = */ 0,
        /* edgeFlags = */ 0,
        /* source = */ InputDevice.SOURCE_STYLUS,
        /* flags = */ 0,
    )

/** A [Correspondence] for fuzzy matching of a [StrokeInput]. */
@OptIn(ExperimentalInkBarrelTwistApi::class)
private fun strokeInputNearEqual(
    tolerance: Double = 0.001
): Correspondence<StrokeInput, StrokeInput> =
    Correspondence.from(
        { actual: StrokeInput?, expected: StrokeInput? ->
            if (expected == null || actual == null) return@from actual == expected
            val floatTolerance = Correspondence.tolerance(tolerance)
            floatTolerance.compare(actual.x, expected.x) &&
                floatTolerance.compare(actual.y, expected.y) &&
                actual.elapsedTimeMillis == expected.elapsedTimeMillis &&
                actual.toolType == expected.toolType &&
                floatTolerance.compare(actual.pressure, expected.pressure) &&
                floatTolerance.compare(actual.tiltRadians, expected.tiltRadians) &&
                floatTolerance.compare(actual.orientationRadians, expected.orientationRadians) &&
                floatTolerance.compare(
                    actual.getBarrelTwistRadians(),
                    expected.getBarrelTwistRadians(),
                )
        },
        "is approximately equal to",
    )

/** Like [MutableMap.computeIfAbsent], but available on all API levels. */
private fun <K, V> MutableMap<K, V>.calculateIfAbsent(key: K, mappingFunction: (K) -> V): V {
    return get(key) ?: mappingFunction(key).also { put(key, it) }
}
