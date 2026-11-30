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

package androidx.compose.ui.input.pointer.util

import android.os.Build
import android.view.MotionEvent
import android.view.VelocityTracker
import androidx.compose.ui.AndroidComposeUiFlags
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.indirect.IndirectPointerInputChange
import androidx.compose.ui.input.indirect.changedToDownIgnoreConsumed
import androidx.compose.ui.input.indirect.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.internal.checkPrecondition
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.util.fastForEach

/** Create an instance of the platform-specific velocity tracker. */
@OptIn(ExperimentalComposeUiApi::class)
internal actual fun PlatformVelocityTracker(): PlatformVelocityTracker =
    if (AndroidComposeUiFlags.isFrameworkVelocityTrackerEnabled) FrameworkVelocityTracker()
    else Lsq2VelocityTracker()

/** Computes a pointer's velocity using the Android Framework's VelocityTracker. */
internal class FrameworkVelocityTracker : PlatformVelocityTracker {
    private lateinit var velocityTracker: VelocityTracker

    private var isTrackingStarted = false
    private var lastEventTimeMillis = 0L

    override fun addPointerInputChange(event: PointerInputChange, offset: Offset) {
        if (event.changedToDownIgnoreConsumed()) {
            addMovement(
                event.uptimeMillis,
                MotionEvent.ACTION_DOWN,
                event.originalEventPosition + offset,
            )
        } else if (!event.changedToUpIgnoreConsumed()) {
            // TODO(b/359962905): Ignore resampled events.
            if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.TIRAMISU) {
                // On older versions of Android, send each historical event separately (see the
                // corresponding blocks in consumeMotionEvent).
                event.historical.fastForEach {
                    addMovement(
                        it.uptimeMillis,
                        MotionEvent.ACTION_MOVE,
                        it.originalEventPosition + offset,
                    )
                }
                addMovement(
                    event.uptimeMillis,
                    MotionEvent.ACTION_MOVE,
                    event.originalEventPosition + offset,
                )
            } else if (event.historical.isNotEmpty()) {
                // Create a MotionEvent containing the historical events.
                val oldestEvent = event.historical.first()
                val motionEvent =
                    obtainMotionEvent(
                        oldestEvent.uptimeMillis,
                        MotionEvent.ACTION_MOVE,
                        oldestEvent.originalEventPosition + offset,
                    )
                for (i in 1..event.historical.lastIndex) {
                    val position = event.historical[i].originalEventPosition + offset
                    motionEvent.addBatch(
                        event.historical[i].uptimeMillis,
                        position.x,
                        position.y,
                        0f, /* pressure */
                        0f, /* size */
                        0, /* metaState */
                    )
                }

                // Add the current event to the MotionEvent.
                val position = event.originalEventPosition + offset
                motionEvent.addBatch(
                    event.uptimeMillis,
                    position.x,
                    position.y,
                    0f, /* pressure */
                    0f, /* size */
                    0, /* metaState */
                )
                consumeMotionEvent(motionEvent)
            } else {
                addMovement(
                    event.uptimeMillis,
                    MotionEvent.ACTION_MOVE,
                    event.originalEventPosition + offset,
                )
            }
        } else if (event.changedToUpIgnoreConsumed()) {
            addMovement(
                event.uptimeMillis,
                MotionEvent.ACTION_UP,
                event.originalEventPosition + offset,
            )
        }
    }

    override fun addIndirectPointerInputChange(event: IndirectPointerInputChange) {
        // Indirect pointer positions are on the input device, not relative to a layout node, so
        // position is used directly instead of originalEventPosition.
        if (event.changedToDownIgnoreConsumed()) {
            addMovement(event.uptimeMillis, MotionEvent.ACTION_DOWN, event.position)
        } else if (!event.changedToUpIgnoreConsumed()) {
            // On API 33 and below, send each historical event separately so consumeMotionEvent can
            // check per-sample timestamp gaps (and duplicate timestamps on API 28).
            if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.TIRAMISU) {
                event.historical.fastForEach {
                    addMovement(it.uptimeMillis, MotionEvent.ACTION_MOVE, it.position)
                }
                addMovement(event.uptimeMillis, MotionEvent.ACTION_MOVE, event.position)
            } else if (event.historical.isNotEmpty()) {
                val oldestEvent = event.historical.first()
                val motionEvent =
                    obtainMotionEvent(
                        oldestEvent.uptimeMillis,
                        MotionEvent.ACTION_MOVE,
                        oldestEvent.position,
                    )
                for (i in 1..event.historical.lastIndex) {
                    val historicalChange = event.historical[i]
                    motionEvent.addBatch(
                        historicalChange.uptimeMillis,
                        historicalChange.position.x,
                        historicalChange.position.y,
                        0f, /* pressure */
                        0f, /* size */
                        0, /* metaState */
                    )
                }

                motionEvent.addBatch(
                    event.uptimeMillis,
                    event.position.x,
                    event.position.y,
                    0f, /* pressure */
                    0f, /* size */
                    0, /* metaState */
                )
                consumeMotionEvent(motionEvent)
            } else {
                addMovement(event.uptimeMillis, MotionEvent.ACTION_MOVE, event.position)
            }
        } else if (event.changedToUpIgnoreConsumed()) {
            addMovement(event.uptimeMillis, MotionEvent.ACTION_UP, event.position)
        }
    }

    override fun addPosition(timeMillis: Long, position: Offset) {
        val action =
            if (!isTrackingStarted) {
                isTrackingStarted = true
                MotionEvent.ACTION_DOWN
            } else {
                MotionEvent.ACTION_MOVE
            }
        addMovement(timeMillis, action, position)
    }

    internal fun addMovement(timeMillis: Long, action: Int, position: Offset) {
        consumeMotionEvent(obtainMotionEvent(timeMillis, action, position))
    }

    internal fun obtainMotionEvent(timeMillis: Long, action: Int, position: Offset) =
        MotionEvent.obtain(
            0 /* downTime */,
            timeMillis /* eventTime */,
            action,
            position.x,
            position.y,
            0, /* metaState */
        )

    internal fun consumeMotionEvent(motionEvent: MotionEvent) {
        if (!this::velocityTracker.isInitialized) {
            velocityTracker = VelocityTracker.obtain()
        }
        if (Build.VERSION.SDK_INT == Build.VERSION_CODES.P) {
            // Android P does not correctly coalesce events with duplicate timestamps.
            if (
                motionEvent.action != MotionEvent.ACTION_DOWN &&
                    motionEvent.eventTime == lastEventTimeMillis
            ) {
                motionEvent.recycle()
                return
            }
        }
        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.TIRAMISU) {
            // On older versions of Android, this test exists in VelocityTracker, but is not
            // implemented consistently.
            val intervalMillis = motionEvent.eventTime - lastEventTimeMillis
            if (intervalMillis > 40L) { // ASSUME_POINTER_STOPPED_TIME from VelocityTracker.cpp
                resetTracking()
            }
        }
        velocityTracker.addMovement(motionEvent)
        lastEventTimeMillis = motionEvent.eventTime
        motionEvent.recycle()
    }

    override fun calculateVelocity(maximumVelocity: Velocity): Velocity {
        checkPrecondition(maximumVelocity.x > 0f && maximumVelocity.y > 0) {
            "maximumVelocity should be a positive value. You specified=$maximumVelocity"
        }
        if (!this::velocityTracker.isInitialized) {
            return Velocity.Zero
        }
        velocityTracker.computeCurrentVelocity(1000) // Units per second.
        return Velocity(
            Math.clamp(velocityTracker.xVelocity, -maximumVelocity.x, maximumVelocity.x),
            Math.clamp(velocityTracker.yVelocity, -maximumVelocity.y, maximumVelocity.y),
        )
    }

    override fun resetTracking() {
        if (this::velocityTracker.isInitialized) {
            velocityTracker.clear()
        }
        isTrackingStarted = false
        lastEventTimeMillis = 0L
    }
}
