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

package androidx.camera.camera2.pipe.testing

import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import androidx.camera.camera2.pipe.CameraMetadata
import androidx.camera.camera2.pipe.CameraMetadata.Companion.supportsAutoFocusTrigger
import androidx.camera.camera2.pipe.RequestMetadata
import androidx.camera.camera2.pipe.RequestTemplate

/**
 * Computes `CONTROL_MODE` and converged, locked, or inactive AE, AF, and AWB modes and states for
 * each simulated frame from the frame's request and [CameraMetadata], following [CaptureResult]
 * state transition tables and `CONTROL_MODE_OFF`.
 */
internal class Simulated3AStateMachine(private val cameraMetadata: CameraMetadata) {
    private var afLocked = false
    private var lastAfMode: Int? = null

    fun onFrame(requestMetadata: RequestMetadata): Map<CaptureResult.Key<*>, Any?> {
        // Per CameraDevice.TEMPLATE_MANUAL, all automatic 3A controls default to OFF.
        val isManualTemplate = requestMetadata.template.value == CameraDevice.TEMPLATE_MANUAL
        val controlMode =
            requestMetadata[CaptureRequest.CONTROL_MODE]
                ?: if (isManualTemplate) {
                    CaptureRequest.CONTROL_MODE_OFF
                } else {
                    CaptureRequest.CONTROL_MODE_AUTO
                }
        val aeMode =
            requestMetadata[CaptureRequest.CONTROL_AE_MODE]
                ?: if (isManualTemplate) CaptureRequest.CONTROL_AE_MODE_OFF else defaultAeMode()
        val afMode =
            requestMetadata[CaptureRequest.CONTROL_AF_MODE]
                ?: if (isManualTemplate) {
                    CaptureRequest.CONTROL_AF_MODE_OFF
                } else {
                    defaultAfMode(requestMetadata.template)
                }
        val awbMode =
            requestMetadata[CaptureRequest.CONTROL_AWB_MODE]
                ?: if (isManualTemplate) CaptureRequest.CONTROL_AWB_MODE_OFF else defaultAwbMode()

        // Per CaptureResult.CONTROL_MODE, OFF disables 3A and resets all 3A states to INACTIVE.
        val disable3A = controlMode == CaptureRequest.CONTROL_MODE_OFF
        if (disable3A) {
            afLocked = false
            lastAfMode = afMode
        }

        return mapOf(
            CaptureResult.CONTROL_MODE to controlMode,
            CaptureResult.CONTROL_AE_MODE to aeMode,
            CaptureResult.CONTROL_AF_MODE to afMode,
            CaptureResult.CONTROL_AWB_MODE to awbMode,
            CaptureResult.CONTROL_AE_STATE to
                if (disable3A) {
                    CaptureResult.CONTROL_AE_STATE_INACTIVE
                } else {
                    computeAeState(aeMode, requestMetadata[CaptureRequest.CONTROL_AE_LOCK])
                },
            CaptureResult.CONTROL_AF_STATE to
                if (disable3A) {
                    CaptureResult.CONTROL_AF_STATE_INACTIVE
                } else {
                    computeAfState(afMode, requestMetadata[CaptureRequest.CONTROL_AF_TRIGGER])
                },
            CaptureResult.CONTROL_AWB_STATE to
                if (disable3A) {
                    CaptureResult.CONTROL_AWB_STATE_INACTIVE
                } else {
                    computeAwbState(awbMode, requestMetadata[CaptureRequest.CONTROL_AWB_LOCK])
                },
        )
    }

    private fun defaultAeMode(): Int {
        val available = cameraMetadata[CameraCharacteristics.CONTROL_AE_AVAILABLE_MODES]
        return if (available == null || CaptureRequest.CONTROL_AE_MODE_ON in available) {
            CaptureRequest.CONTROL_AE_MODE_ON
        } else {
            CaptureRequest.CONTROL_AE_MODE_OFF
        }
    }

    // Fallback when FakeCameraMetadata has no requestTemplateParameters; Camera2 leaves template
    // defaults to the HAL.
    private fun defaultAfMode(template: RequestTemplate): Int {
        if (!cameraMetadata.supportsAutoFocusTrigger) {
            return CaptureRequest.CONTROL_AF_MODE_OFF
        }
        val available =
            cameraMetadata[CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES]
                ?: return CaptureRequest.CONTROL_AF_MODE_OFF
        val prefersVideoAf =
            template.value == CameraDevice.TEMPLATE_RECORD ||
                template.value == CameraDevice.TEMPLATE_VIDEO_SNAPSHOT
        return when {
            prefersVideoAf && CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO in available ->
                CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO
            CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE in available ->
                CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE
            CaptureRequest.CONTROL_AF_MODE_AUTO in available -> CaptureRequest.CONTROL_AF_MODE_AUTO
            else -> CaptureRequest.CONTROL_AF_MODE_OFF
        }
    }

    private fun defaultAwbMode(): Int {
        val available = cameraMetadata[CameraCharacteristics.CONTROL_AWB_AVAILABLE_MODES]
        return if (available == null || CaptureRequest.CONTROL_AWB_MODE_AUTO in available) {
            CaptureRequest.CONTROL_AWB_MODE_AUTO
        } else {
            CaptureRequest.CONTROL_AWB_MODE_OFF
        }
    }

    // Follows CaptureResult.CONTROL_AF_STATE tables, skipping transient scan states.
    private fun computeAfState(afMode: Int, afTrigger: Int?): Int {
        // Changing the AF mode resets AF, so an earlier lock no longer applies.
        if (afMode != lastAfMode) {
            afLocked = false
            lastAfMode = afMode
        }
        return when {
            !cameraMetadata.supportsAutoFocusTrigger ||
                afMode == CaptureRequest.CONTROL_AF_MODE_OFF ||
                afMode == CaptureRequest.CONTROL_AF_MODE_EDOF -> {
                afLocked = false
                CaptureResult.CONTROL_AF_STATE_INACTIVE
            }
            afTrigger == CaptureRequest.CONTROL_AF_TRIGGER_CANCEL -> {
                afLocked = false
                CaptureResult.CONTROL_AF_STATE_INACTIVE
            }
            afTrigger == CaptureRequest.CONTROL_AF_TRIGGER_START -> {
                afLocked = true
                CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED
            }
            afLocked -> CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED
            afMode == CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE ||
                afMode == CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO ->
                CaptureResult.CONTROL_AF_STATE_PASSIVE_FOCUSED
            else -> CaptureResult.CONTROL_AF_STATE_INACTIVE
        }
    }

    // Null lock-available is treated as lockable so bare FakeCameraMetadata() tests can lock.
    private fun computeAeState(aeMode: Int, aeLock: Boolean?): Int =
        when {
            aeMode == CaptureRequest.CONTROL_AE_MODE_OFF -> CaptureResult.CONTROL_AE_STATE_INACTIVE
            aeLock == true &&
                cameraMetadata[CameraCharacteristics.CONTROL_AE_LOCK_AVAILABLE] != false ->
                CaptureResult.CONTROL_AE_STATE_LOCKED
            else -> CaptureResult.CONTROL_AE_STATE_CONVERGED
        }

    private fun computeAwbState(awbMode: Int, awbLock: Boolean?): Int =
        when {
            // The AWB routine only runs in AUTO mode.
            awbMode != CaptureRequest.CONTROL_AWB_MODE_AUTO ->
                CaptureResult.CONTROL_AWB_STATE_INACTIVE
            awbLock == true &&
                cameraMetadata[CameraCharacteristics.CONTROL_AWB_LOCK_AVAILABLE] != false ->
                CaptureResult.CONTROL_AWB_STATE_LOCKED
            else -> CaptureResult.CONTROL_AWB_STATE_CONVERGED
        }
}
