/*
 * Copyright (C) 2026 The Android Open Source Project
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
import androidx.ink.strokes.MutableStrokeInputBatch
import androidx.ink.strokes.StrokeInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf

private const val PI: Float = kotlin.math.PI.toFloat()

@RunWith(AndroidJUnit4::class)
@OptIn(InkInternalOnlyApi::class, ExperimentalInkBarrelTwistApi::class)
class StrokeInputPoolRobolectricTest {

    @Test
    fun obtainAllHistoryForMotionEvent() {
        val pool = StrokeInputPool()
        val motionEventToStrokeCoordinatesTransform =
            Matrix().apply {
                setScale(3F, 3F)
                postTranslate(10F, 50F)
            }
        val gestureStartTime = 3000L

        // Verify the behavior that a stylus that doesn't report an optional field (e.g. tilt) leads
        // to
        // a StrokeInput with that field explicitly missing rather than set to a default value like
        // 0.
        // Tilt is not supported in Robolectric today anyway.
        val device =
            createInputDevice(
                source = InputDevice.SOURCE_STYLUS,
                supportsPressure = true,
                supportsTilt = false,
                supportsOrientation = true,
                supportsBarrelTwist = false,
            )

        val pointerIdsToStrokeInputs = mutableMapOf<Int, MutableList<StrokeInput>>()
        MultiTouchInputCreator(
                pointerCount = 2,
                toolType = MotionEvent.TOOL_TYPE_STYLUS,
                startOrientation = floatArrayOf(-PI / 2, 0.25F - PI / 2),
                orientationIncrement = floatArrayOf(0.2F, 0.1F),
                startBarrelTwist = floatArrayOf(0F, 0F),
                barrelTwistIncrement = floatArrayOf(0F, 0F),
                historyIncrements = 2,
                downtime = gestureStartTime,
            )
            .runGestureWith {
                shadowOf(it).setDevice(device)
                for (pointerIndex in 0 until it.pointerCount) {
                    val outBatchBuilder = MutableStrokeInputBatch()
                    pool.obtainAllHistoryForMotionEvent(
                        it,
                        pointerIndex,
                        motionEventToStrokeCoordinatesTransform,
                        gestureStartTime,
                        outBatch = outBatchBuilder,
                    )
                    val outBatch = outBatchBuilder.toImmutable()
                    val pointerId = it.getPointerId(pointerIndex)
                    val pointerInputList =
                        pointerIdsToStrokeInputs.calculateIfAbsent(pointerId) { mutableListOf() }
                    for (i in 0 until outBatch.size) {
                        pointerInputList.add(outBatch.get(i))
                    }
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
                    toolType = InputToolType.STYLUS,
                    pressure = 0.05F,
                    tiltRadians = StrokeInput.NO_TILT,
                    orientationRadians = 0F,
                    barrelTwistRadians = StrokeInput.NO_BARREL_TWIST,
                ),
                StrokeInput.create(
                    x = 10F,
                    y = 50F,
                    elapsedTimeMillis = 0,
                    toolType = InputToolType.STYLUS,
                    pressure = 0.05F,
                    tiltRadians = StrokeInput.NO_TILT,
                    orientationRadians = 0F,
                    barrelTwistRadians = StrokeInput.NO_BARREL_TWIST,
                ),
                StrokeInput.create(
                    x = 160F,
                    y = 200F,
                    elapsedTimeMillis = 10,
                    toolType = InputToolType.STYLUS,
                    pressure = 0.1F,
                    tiltRadians = StrokeInput.NO_TILT,
                    orientationRadians = 0.1F,
                    barrelTwistRadians = StrokeInput.NO_BARREL_TWIST,
                ),
                StrokeInput.create(
                    x = 310F,
                    y = 350F,
                    elapsedTimeMillis = 20,
                    toolType = InputToolType.STYLUS,
                    pressure = 0.15F,
                    tiltRadians = StrokeInput.NO_TILT,
                    orientationRadians = 0.2F,
                    barrelTwistRadians = StrokeInput.NO_BARREL_TWIST,
                ),
                StrokeInput.create(
                    x = 460F,
                    y = 500F,
                    elapsedTimeMillis = 30,
                    toolType = InputToolType.STYLUS,
                    pressure = 0.2F,
                    tiltRadians = StrokeInput.NO_TILT,
                    orientationRadians = 0.3F,
                    barrelTwistRadians = StrokeInput.NO_BARREL_TWIST,
                ),
                StrokeInput.create(
                    x = 610F,
                    y = 650F,
                    elapsedTimeMillis = 40,
                    toolType = InputToolType.STYLUS,
                    pressure = 0.25F,
                    tiltRadians = StrokeInput.NO_TILT,
                    orientationRadians = 0.4F,
                    barrelTwistRadians = StrokeInput.NO_BARREL_TWIST,
                ),
                StrokeInput.create(
                    x = 760F,
                    y = 800F,
                    elapsedTimeMillis = 50,
                    toolType = InputToolType.STYLUS,
                    pressure = 0.3F,
                    tiltRadians = StrokeInput.NO_TILT,
                    orientationRadians = 0.5F,
                    barrelTwistRadians = StrokeInput.NO_BARREL_TWIST,
                ),
                StrokeInput.create(
                    x = 910F,
                    y = 950F,
                    elapsedTimeMillis = 60,
                    toolType = InputToolType.STYLUS,
                    pressure = 0.35F,
                    tiltRadians = StrokeInput.NO_TILT,
                    orientationRadians = 0.6F,
                    barrelTwistRadians = StrokeInput.NO_BARREL_TWIST,
                ),
                StrokeInput.create(
                    x = 1060F,
                    y = 1100F,
                    elapsedTimeMillis = 70,
                    toolType = InputToolType.STYLUS,
                    pressure = 0.4F,
                    tiltRadians = StrokeInput.NO_TILT,
                    orientationRadians = 0.7F,
                    barrelTwistRadians = StrokeInput.NO_BARREL_TWIST,
                ),
                StrokeInput.create(
                    x = 1210F,
                    y = 1250F,
                    elapsedTimeMillis = 80,
                    toolType = InputToolType.STYLUS,
                    pressure = 0.45F,
                    tiltRadians = StrokeInput.NO_TILT,
                    orientationRadians = 0.8F,
                    barrelTwistRadians = StrokeInput.NO_BARREL_TWIST,
                ),
                StrokeInput.create(
                    x = 1210F,
                    y = 1250F,
                    elapsedTimeMillis = 100,
                    toolType = InputToolType.STYLUS,
                    pressure = 0.45F,
                    tiltRadians = StrokeInput.NO_TILT,
                    orientationRadians = 0.8F,
                    barrelTwistRadians = StrokeInput.NO_BARREL_TWIST,
                ),
                StrokeInput.create(
                    x = 1210F,
                    y = 1250F,
                    elapsedTimeMillis = 100,
                    toolType = InputToolType.STYLUS,
                    pressure = 0.45F,
                    tiltRadians = StrokeInput.NO_TILT,
                    orientationRadians = 0.8F,
                    barrelTwistRadians = StrokeInput.NO_BARREL_TWIST,
                ),
            )

        assertThat(pointerIdsToStrokeInputs[9001]!!)
            .comparingElementsUsing(strokeInputNearEqual())
            .containsExactly(
                StrokeInput.create(
                    x = 310F,
                    y = 50F,
                    elapsedTimeMillis = 0,
                    toolType = InputToolType.STYLUS,
                    pressure = 0.1F,
                    tiltRadians = StrokeInput.NO_TILT,
                    orientationRadians = 0.25F,
                    barrelTwistRadians = StrokeInput.NO_BARREL_TWIST,
                ),
                StrokeInput.create(
                    x = 460F,
                    y = 200F,
                    elapsedTimeMillis = 10,
                    toolType = InputToolType.STYLUS,
                    pressure = 0.15F,
                    tiltRadians = StrokeInput.NO_TILT,
                    orientationRadians = 0.3F,
                    barrelTwistRadians = StrokeInput.NO_BARREL_TWIST,
                ),
                StrokeInput.create(
                    x = 610F,
                    y = 350F,
                    elapsedTimeMillis = 20,
                    toolType = InputToolType.STYLUS,
                    pressure = 0.2F,
                    tiltRadians = StrokeInput.NO_TILT,
                    orientationRadians = 0.35F,
                    barrelTwistRadians = StrokeInput.NO_BARREL_TWIST,
                ),
                StrokeInput.create(
                    x = 760F,
                    y = 500F,
                    elapsedTimeMillis = 30,
                    toolType = InputToolType.STYLUS,
                    pressure = 0.25F,
                    tiltRadians = StrokeInput.NO_TILT,
                    orientationRadians = 0.4F,
                    barrelTwistRadians = StrokeInput.NO_BARREL_TWIST,
                ),
                StrokeInput.create(
                    x = 910F,
                    y = 650F,
                    elapsedTimeMillis = 40,
                    toolType = InputToolType.STYLUS,
                    pressure = 0.3F,
                    tiltRadians = StrokeInput.NO_TILT,
                    orientationRadians = 0.45F,
                    barrelTwistRadians = StrokeInput.NO_BARREL_TWIST,
                ),
                StrokeInput.create(
                    x = 1060F,
                    y = 800F,
                    elapsedTimeMillis = 50,
                    toolType = InputToolType.STYLUS,
                    pressure = 0.35F,
                    tiltRadians = StrokeInput.NO_TILT,
                    orientationRadians = 0.5F,
                    barrelTwistRadians = StrokeInput.NO_BARREL_TWIST,
                ),
                StrokeInput.create(
                    x = 1210F,
                    y = 950F,
                    elapsedTimeMillis = 60,
                    toolType = InputToolType.STYLUS,
                    pressure = 0.4F,
                    tiltRadians = StrokeInput.NO_TILT,
                    orientationRadians = 0.55F,
                    barrelTwistRadians = StrokeInput.NO_BARREL_TWIST,
                ),
                StrokeInput.create(
                    x = 1360F,
                    y = 1100F,
                    elapsedTimeMillis = 70,
                    toolType = InputToolType.STYLUS,
                    pressure = 0.45F,
                    tiltRadians = StrokeInput.NO_TILT,
                    orientationRadians = 0.6F,
                    barrelTwistRadians = StrokeInput.NO_BARREL_TWIST,
                ),
                StrokeInput.create(
                    x = 1510F,
                    y = 1250F,
                    elapsedTimeMillis = 80,
                    toolType = InputToolType.STYLUS,
                    pressure = 0.5F,
                    tiltRadians = StrokeInput.NO_TILT,
                    orientationRadians = 0.65F,
                    barrelTwistRadians = StrokeInput.NO_BARREL_TWIST,
                ),
                StrokeInput.create(
                    x = 1510F,
                    y = 1250F,
                    elapsedTimeMillis = 100,
                    toolType = InputToolType.STYLUS,
                    pressure = 0.5F,
                    tiltRadians = StrokeInput.NO_TILT,
                    orientationRadians = 0.65F,
                    barrelTwistRadians = StrokeInput.NO_BARREL_TWIST,
                ),
            )
    }

    @Test
    fun obtainAllHistoryForMotionEvent_forceOptionalFields() {
        val pool = StrokeInputPool()
        val motionEventToStrokeCoordinatesTransform =
            Matrix().apply {
                setScale(3F, 3F)
                postTranslate(10F, 50F)
            }
        val gestureStartTime = 3000L

        // Verify the behavior that a stylus that doesn't report an optional field (e.g. tilt) leads
        // to
        // a StrokeInput with that field explicitly missing rather than set to a default value like
        // 0.
        // Tilt is not supported in Robolectric today anyway.
        val device =
            createInputDevice(
                source = InputDevice.SOURCE_STYLUS,
                supportsPressure = false,
                supportsTilt = false,
                supportsOrientation = true,
                supportsBarrelTwist = true,
            )

        val pointerIdsToStrokeInputs = mutableMapOf<Int, MutableList<StrokeInput>>()
        MultiTouchInputCreator(
                pointerCount = 2,
                toolType = MotionEvent.TOOL_TYPE_STYLUS,
                startPressure = FloatArray(2) { 0F },
                pressureIncrement = FloatArray(2) { 0F },
                startOrientation = floatArrayOf(-PI / 2, 0.25F - PI / 2),
                orientationIncrement = floatArrayOf(0.2F, 0.1F),
                startBarrelTwist = floatArrayOf(-0.5F, 0.5F),
                barrelTwistIncrement = floatArrayOf(0.2F, 0.1F),
                historyIncrements = 2,
                downtime = gestureStartTime,
            )
            .runGestureWith {
                shadowOf(it).setDevice(device)
                for (pointerIndex in 0 until it.pointerCount) {
                    val outBatchBuilder = MutableStrokeInputBatch()
                    pool.obtainAllHistoryForMotionEvent(
                        it,
                        pointerIndex,
                        motionEventToStrokeCoordinatesTransform,
                        gestureStartTime,
                        // Use opposite values from `device` to verify that these fields are
                        // ignored.
                        forceHasPressure = true,
                        forceHasOrientation = false,
                        forceHasBarrelTwist = false,
                        outBatch = outBatchBuilder,
                    )
                    val outBatch = outBatchBuilder.toImmutable()
                    val pointerId = it.getPointerId(pointerIndex)
                    val pointerInputList =
                        pointerIdsToStrokeInputs.calculateIfAbsent(pointerId) { mutableListOf() }
                    for (i in 0 until outBatch.size) {
                        pointerInputList.add(outBatch.get(i))
                    }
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
                    toolType = InputToolType.STYLUS,
                    pressure = 0F,
                    tiltRadians = StrokeInput.NO_TILT,
                    orientationRadians = StrokeInput.NO_ORIENTATION,
                    barrelTwistRadians = StrokeInput.NO_BARREL_TWIST,
                ),
                StrokeInput.create(
                    x = 10F,
                    y = 50F,
                    elapsedTimeMillis = 0,
                    toolType = InputToolType.STYLUS,
                    pressure = 0F,
                    tiltRadians = StrokeInput.NO_TILT,
                    orientationRadians = StrokeInput.NO_ORIENTATION,
                    barrelTwistRadians = StrokeInput.NO_BARREL_TWIST,
                ),
                StrokeInput.create(
                    x = 160F,
                    y = 200F,
                    elapsedTimeMillis = 10,
                    toolType = InputToolType.STYLUS,
                    pressure = 0F,
                    tiltRadians = StrokeInput.NO_TILT,
                    orientationRadians = StrokeInput.NO_ORIENTATION,
                    barrelTwistRadians = StrokeInput.NO_BARREL_TWIST,
                ),
                StrokeInput.create(
                    x = 310F,
                    y = 350F,
                    elapsedTimeMillis = 20,
                    toolType = InputToolType.STYLUS,
                    pressure = 0F,
                    tiltRadians = StrokeInput.NO_TILT,
                    orientationRadians = StrokeInput.NO_ORIENTATION,
                    barrelTwistRadians = StrokeInput.NO_BARREL_TWIST,
                ),
                StrokeInput.create(
                    x = 460F,
                    y = 500F,
                    elapsedTimeMillis = 30,
                    toolType = InputToolType.STYLUS,
                    pressure = 0F,
                    tiltRadians = StrokeInput.NO_TILT,
                    orientationRadians = StrokeInput.NO_ORIENTATION,
                    barrelTwistRadians = StrokeInput.NO_BARREL_TWIST,
                ),
                StrokeInput.create(
                    x = 610F,
                    y = 650F,
                    elapsedTimeMillis = 40,
                    toolType = InputToolType.STYLUS,
                    pressure = 0F,
                    tiltRadians = StrokeInput.NO_TILT,
                    orientationRadians = StrokeInput.NO_ORIENTATION,
                    barrelTwistRadians = StrokeInput.NO_BARREL_TWIST,
                ),
                StrokeInput.create(
                    x = 760F,
                    y = 800F,
                    elapsedTimeMillis = 50,
                    toolType = InputToolType.STYLUS,
                    pressure = 0F,
                    tiltRadians = StrokeInput.NO_TILT,
                    orientationRadians = StrokeInput.NO_ORIENTATION,
                    barrelTwistRadians = StrokeInput.NO_BARREL_TWIST,
                ),
                StrokeInput.create(
                    x = 910F,
                    y = 950F,
                    elapsedTimeMillis = 60,
                    toolType = InputToolType.STYLUS,
                    pressure = 0F,
                    tiltRadians = StrokeInput.NO_TILT,
                    orientationRadians = StrokeInput.NO_ORIENTATION,
                    barrelTwistRadians = StrokeInput.NO_BARREL_TWIST,
                ),
                StrokeInput.create(
                    x = 1060F,
                    y = 1100F,
                    elapsedTimeMillis = 70,
                    toolType = InputToolType.STYLUS,
                    pressure = 0F,
                    tiltRadians = StrokeInput.NO_TILT,
                    orientationRadians = StrokeInput.NO_ORIENTATION,
                    barrelTwistRadians = StrokeInput.NO_BARREL_TWIST,
                ),
                StrokeInput.create(
                    x = 1210F,
                    y = 1250F,
                    elapsedTimeMillis = 80,
                    toolType = InputToolType.STYLUS,
                    pressure = 0F,
                    tiltRadians = StrokeInput.NO_TILT,
                    orientationRadians = StrokeInput.NO_ORIENTATION,
                    barrelTwistRadians = StrokeInput.NO_BARREL_TWIST,
                ),
                StrokeInput.create(
                    x = 1210F,
                    y = 1250F,
                    elapsedTimeMillis = 100,
                    toolType = InputToolType.STYLUS,
                    pressure = 0F,
                    tiltRadians = StrokeInput.NO_TILT,
                    orientationRadians = StrokeInput.NO_ORIENTATION,
                    barrelTwistRadians = StrokeInput.NO_BARREL_TWIST,
                ),
                StrokeInput.create(
                    x = 1210F,
                    y = 1250F,
                    elapsedTimeMillis = 100,
                    toolType = InputToolType.STYLUS,
                    pressure = 0F,
                    tiltRadians = StrokeInput.NO_TILT,
                    orientationRadians = StrokeInput.NO_ORIENTATION,
                    barrelTwistRadians = StrokeInput.NO_BARREL_TWIST,
                ),
            )

        assertThat(pointerIdsToStrokeInputs[9001]!!)
            .comparingElementsUsing(strokeInputNearEqual())
            .containsExactly(
                StrokeInput.create(
                    x = 310F,
                    y = 50F,
                    elapsedTimeMillis = 0,
                    toolType = InputToolType.STYLUS,
                    pressure = 0F,
                    tiltRadians = StrokeInput.NO_TILT,
                    orientationRadians = StrokeInput.NO_ORIENTATION,
                    barrelTwistRadians = StrokeInput.NO_BARREL_TWIST,
                ),
                StrokeInput.create(
                    x = 460F,
                    y = 200F,
                    elapsedTimeMillis = 10,
                    toolType = InputToolType.STYLUS,
                    pressure = 0F,
                    tiltRadians = StrokeInput.NO_TILT,
                    orientationRadians = StrokeInput.NO_ORIENTATION,
                    barrelTwistRadians = StrokeInput.NO_BARREL_TWIST,
                ),
                StrokeInput.create(
                    x = 610F,
                    y = 350F,
                    elapsedTimeMillis = 20,
                    toolType = InputToolType.STYLUS,
                    pressure = 0F,
                    tiltRadians = StrokeInput.NO_TILT,
                    orientationRadians = StrokeInput.NO_ORIENTATION,
                    barrelTwistRadians = StrokeInput.NO_BARREL_TWIST,
                ),
                StrokeInput.create(
                    x = 760F,
                    y = 500F,
                    elapsedTimeMillis = 30,
                    toolType = InputToolType.STYLUS,
                    pressure = 0F,
                    tiltRadians = StrokeInput.NO_TILT,
                    orientationRadians = StrokeInput.NO_ORIENTATION,
                    barrelTwistRadians = StrokeInput.NO_BARREL_TWIST,
                ),
                StrokeInput.create(
                    x = 910F,
                    y = 650F,
                    elapsedTimeMillis = 40,
                    toolType = InputToolType.STYLUS,
                    pressure = 0F,
                    tiltRadians = StrokeInput.NO_TILT,
                    orientationRadians = StrokeInput.NO_ORIENTATION,
                    barrelTwistRadians = StrokeInput.NO_BARREL_TWIST,
                ),
                StrokeInput.create(
                    x = 1060F,
                    y = 800F,
                    elapsedTimeMillis = 50,
                    toolType = InputToolType.STYLUS,
                    pressure = 0F,
                    tiltRadians = StrokeInput.NO_TILT,
                    orientationRadians = StrokeInput.NO_ORIENTATION,
                    barrelTwistRadians = StrokeInput.NO_BARREL_TWIST,
                ),
                StrokeInput.create(
                    x = 1210F,
                    y = 950F,
                    elapsedTimeMillis = 60,
                    toolType = InputToolType.STYLUS,
                    pressure = 0F,
                    tiltRadians = StrokeInput.NO_TILT,
                    orientationRadians = StrokeInput.NO_ORIENTATION,
                    barrelTwistRadians = StrokeInput.NO_BARREL_TWIST,
                ),
                StrokeInput.create(
                    x = 1360F,
                    y = 1100F,
                    elapsedTimeMillis = 70,
                    toolType = InputToolType.STYLUS,
                    pressure = 0F,
                    tiltRadians = StrokeInput.NO_TILT,
                    orientationRadians = StrokeInput.NO_ORIENTATION,
                    barrelTwistRadians = StrokeInput.NO_BARREL_TWIST,
                ),
                StrokeInput.create(
                    x = 1510F,
                    y = 1250F,
                    elapsedTimeMillis = 80,
                    toolType = InputToolType.STYLUS,
                    pressure = 0F,
                    tiltRadians = StrokeInput.NO_TILT,
                    orientationRadians = StrokeInput.NO_ORIENTATION,
                    barrelTwistRadians = StrokeInput.NO_BARREL_TWIST,
                ),
                StrokeInput.create(
                    x = 1510F,
                    y = 1250F,
                    elapsedTimeMillis = 100,
                    toolType = InputToolType.STYLUS,
                    pressure = 0F,
                    tiltRadians = StrokeInput.NO_TILT,
                    orientationRadians = StrokeInput.NO_ORIENTATION,
                    barrelTwistRadians = StrokeInput.NO_BARREL_TWIST,
                ),
            )
    }

    @Test
    fun obtainAllHistoryForMotionEvent_withBarrelTwist_convertsAngles() {
        val pool = StrokeInputPool()
        val device =
            createInputDevice(
                source = InputDevice.SOURCE_STYLUS,
                supportsPressure = false,
                supportsTilt = false,
                supportsOrientation = false,
                supportsBarrelTwist = true,
            )

        val pointerIdsToStrokeInputs = mutableMapOf<Int, MutableList<StrokeInput>>()
        MultiTouchInputCreator(
                pointerCount = 1,
                toolType = MotionEvent.TOOL_TYPE_STYLUS,
                startBarrelTwist = floatArrayOf(-0.5F),
                barrelTwistIncrement = floatArrayOf(0.25F),
                historyIncrements = 1,
                downtime = 1000L,
            )
            .runGestureWith {
                shadowOf(it).setDevice(device)
                val outBatchBuilder = MutableStrokeInputBatch()
                pool.obtainAllHistoryForMotionEvent(
                    it,
                    0,
                    Matrix(),
                    1000L,
                    forceHasBarrelTwist = true,
                    outBatch = outBatchBuilder,
                )
                val outBatch = outBatchBuilder.toImmutable()
                val pointerId = it.getPointerId(0)
                val pointerInputList =
                    pointerIdsToStrokeInputs.calculateIfAbsent(pointerId) { mutableListOf() }
                for (i in 0 until outBatch.size) {
                    pointerInputList.add(outBatch.get(i))
                }
            }

        assertThat(pointerIdsToStrokeInputs).hasSize(1)
        assertThat(pointerIdsToStrokeInputs.keys).isEqualTo(setOf(9000))
        assertThat(pointerIdsToStrokeInputs[9000]!!)
            .comparingElementsUsing(strokeInputNearEqual())
            .containsExactly(
                StrokeInput.create(
                    x = 0F,
                    y = 0F,
                    elapsedTimeMillis = 0L,
                    InputToolType.STYLUS,
                    barrelTwistRadians = 0.5f * PI,
                ),
                StrokeInput.create(
                    x = 100F,
                    y = 100F,
                    elapsedTimeMillis = 10L,
                    InputToolType.STYLUS,
                    barrelTwistRadians = 0.25f * PI,
                ),
                StrokeInput.create(
                    x = 200F,
                    y = 200F,
                    elapsedTimeMillis = 20L,
                    InputToolType.STYLUS,
                    barrelTwistRadians = 0.0f * PI,
                ),
                StrokeInput.create(
                    x = 300F,
                    y = 300F,
                    elapsedTimeMillis = 30L,
                    InputToolType.STYLUS,
                    barrelTwistRadians = 1.75f * PI,
                ),
                StrokeInput.create(
                    x = 400F,
                    y = 400F,
                    elapsedTimeMillis = 40L,
                    InputToolType.STYLUS,
                    barrelTwistRadians = 1.5f * PI,
                ),
                StrokeInput.create(
                    x = 400F,
                    y = 400F,
                    elapsedTimeMillis = 50L,
                    InputToolType.STYLUS,
                    barrelTwistRadians = 1.5f * PI,
                ),
            )
    }
}
