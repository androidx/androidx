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

import android.view.InputDevice
import android.view.MotionEvent
import org.robolectric.shadows.InputDeviceBuilder

private val PI = kotlin.math.PI.toFloat()

/**
 * Creates an [InputDevice] with the given [source] and optional support for pressure, tilt,
 * orientation, and barrel twist.
 *
 * This can only be used with Robolectric tests.
 *
 * The return value of this function should be passed to `shadowOf(event).setDevice(...)` for the
 * [MotionEvent]s used in the test. When used with
 * [androidx.ink.authoring.testing.MultiTouchInputCreator], this should be done within the
 * [androidx.ink.authoring.testing.MultiTouchInputCreator.runGestureWith] block before the event is
 * used or dispatched.
 */
internal fun createInputDevice(
    source: Int,
    supportsPressure: Boolean = source == InputDevice.SOURCE_STYLUS,
    supportsTilt: Boolean = source == InputDevice.SOURCE_STYLUS,
    supportsOrientation: Boolean = source == InputDevice.SOURCE_STYLUS,
    supportsBarrelTwist: Boolean = source == InputDevice.SOURCE_STYLUS,
): InputDevice {
    val deviceBuilder = InputDeviceBuilder.newBuilder().setId(0).setSources(source)
    if (supportsPressure) {
        deviceBuilder.addAxisRange(MotionEvent.AXIS_PRESSURE, source, min = 0F, max = 1F)
    }
    if (supportsTilt) {
        deviceBuilder.addAxisRange(MotionEvent.AXIS_TILT, source, min = 0F, max = PI)
    }
    if (supportsOrientation) {
        deviceBuilder.addAxisRange(MotionEvent.AXIS_ORIENTATION, source, min = -PI, max = PI)
    }
    if (supportsBarrelTwist) {
        deviceBuilder.addAxisRange(MotionEvent.AXIS_RZ, source, min = -1F, max = 1F)
    }
    return deviceBuilder.build()
}

@Suppress("ScopeReceiverThis") // Extending existing builder pattern.
private fun InputDeviceBuilder.addAxisRange(axis: Int, source: Int, min: Float, max: Float) =
    apply {
        addMotionRange(axis, source, min, max, 0.1F, 0.01F, 0.001F)
    }
