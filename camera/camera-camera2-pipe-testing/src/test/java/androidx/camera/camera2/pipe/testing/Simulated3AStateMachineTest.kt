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
import androidx.camera.camera2.pipe.RequestTemplate
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(RobolectricCameraPipeTestRunner::class)
@Config(sdk = [Config.NEWEST_SDK])
class Simulated3AStateMachineTest {
    private val metadata = FakeCameraMetadata.fromTemplate()

    @Test
    fun onFrame_afTriggerStart_locksAfUntilAfTriggerCancel() {
        val stateMachine = Simulated3AStateMachine(cameraMetadata = metadata)

        val startResult =
            stateMachine.onFrame(
                requestWith(
                    CaptureRequest.CONTROL_AF_MODE to
                        CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE,
                    CaptureRequest.CONTROL_AF_TRIGGER to CaptureRequest.CONTROL_AF_TRIGGER_START,
                )
            )
        val idleResult =
            stateMachine.onFrame(
                requestWith(
                    CaptureRequest.CONTROL_AF_MODE to
                        CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE
                )
            )
        val cancelResult =
            stateMachine.onFrame(
                requestWith(
                    CaptureRequest.CONTROL_AF_MODE to
                        CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE,
                    CaptureRequest.CONTROL_AF_TRIGGER to CaptureRequest.CONTROL_AF_TRIGGER_CANCEL,
                )
            )

        assertThat(startResult[CaptureResult.CONTROL_AF_STATE])
            .isEqualTo(CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED)
        assertThat(idleResult[CaptureResult.CONTROL_AF_STATE])
            .isEqualTo(CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED)
        assertThat(cancelResult[CaptureResult.CONTROL_AF_STATE])
            .isEqualTo(CaptureResult.CONTROL_AF_STATE_INACTIVE)
    }

    @Test
    fun onFrame_afModeChange_clearsAfLock() {
        val stateMachine = Simulated3AStateMachine(cameraMetadata = metadata)
        stateMachine.onFrame(
            requestWith(
                CaptureRequest.CONTROL_AF_MODE to CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE,
                CaptureRequest.CONTROL_AF_TRIGGER to CaptureRequest.CONTROL_AF_TRIGGER_START,
            )
        )

        val result =
            stateMachine.onFrame(
                requestWith(
                    CaptureRequest.CONTROL_AF_MODE to
                        CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO
                )
            )

        assertThat(result[CaptureResult.CONTROL_AF_STATE])
            .isEqualTo(CaptureResult.CONTROL_AF_STATE_PASSIVE_FOCUSED)
    }

    @Test
    fun onFrame_afModeOffOrEdof_ignoresAfTrigger() {
        val offResult =
            Simulated3AStateMachine(cameraMetadata = metadata)
                .onFrame(
                    requestWith(
                        CaptureRequest.CONTROL_AF_MODE to CaptureRequest.CONTROL_AF_MODE_OFF,
                        CaptureRequest.CONTROL_AF_TRIGGER to
                            CaptureRequest.CONTROL_AF_TRIGGER_START,
                    )
                )
        val edofResult =
            Simulated3AStateMachine(cameraMetadata = metadata)
                .onFrame(
                    requestWith(
                        CaptureRequest.CONTROL_AF_MODE to CaptureRequest.CONTROL_AF_MODE_EDOF,
                        CaptureRequest.CONTROL_AF_TRIGGER to
                            CaptureRequest.CONTROL_AF_TRIGGER_START,
                    )
                )

        assertThat(offResult[CaptureResult.CONTROL_AF_STATE])
            .isEqualTo(CaptureResult.CONTROL_AF_STATE_INACTIVE)
        assertThat(edofResult[CaptureResult.CONTROL_AF_STATE])
            .isEqualTo(CaptureResult.CONTROL_AF_STATE_INACTIVE)
    }

    @Test
    fun onFrame_withoutAfMode_defaultsToContinuousPictureOnlyWhenCameraListsIt() {
        val continuousPictureResult =
            Simulated3AStateMachine(
                    metadataWithAfModes(
                        CaptureRequest.CONTROL_AF_MODE_OFF,
                        CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE,
                    )
                )
                .onFrame(FakeRequestMetadata())
        val fixedFocusResult =
            Simulated3AStateMachine(metadataWithAfModes(CaptureRequest.CONTROL_AF_MODE_OFF))
                .onFrame(FakeRequestMetadata())

        assertThat(continuousPictureResult[CaptureResult.CONTROL_AF_MODE])
            .isEqualTo(CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
        assertThat(fixedFocusResult[CaptureResult.CONTROL_AF_MODE])
            .isEqualTo(CaptureRequest.CONTROL_AF_MODE_OFF)
    }

    @Test
    fun onFrame_awbModeNotAuto_reportsAwbInactive() {
        val stateMachine = Simulated3AStateMachine(cameraMetadata = metadata)

        val result =
            stateMachine.onFrame(
                requestWith(
                    CaptureRequest.CONTROL_AWB_MODE to CaptureRequest.CONTROL_AWB_MODE_DAYLIGHT
                )
            )

        assertThat(result[CaptureResult.CONTROL_AWB_STATE])
            .isEqualTo(CaptureResult.CONTROL_AWB_STATE_INACTIVE)
    }

    @Test
    fun onFrame_controlModeOff_reportsAll3AInactiveAndClearsAfLock() {
        val stateMachine = Simulated3AStateMachine(cameraMetadata = metadata)
        stateMachine.onFrame(
            requestWith(
                CaptureRequest.CONTROL_AF_MODE to CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE,
                CaptureRequest.CONTROL_AF_TRIGGER to CaptureRequest.CONTROL_AF_TRIGGER_START,
            )
        )

        val offResult =
            stateMachine.onFrame(
                requestWith(CaptureRequest.CONTROL_MODE to CaptureRequest.CONTROL_MODE_OFF)
            )
        val autoResult =
            stateMachine.onFrame(
                requestWith(
                    CaptureRequest.CONTROL_AF_MODE to
                        CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE
                )
            )

        assertThat(offResult[CaptureResult.CONTROL_AE_MODE])
            .isEqualTo(CaptureRequest.CONTROL_AE_MODE_ON)
        assertThat(offResult[CaptureResult.CONTROL_AF_MODE])
            .isEqualTo(CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
        assertThat(offResult[CaptureResult.CONTROL_AWB_MODE])
            .isEqualTo(CaptureRequest.CONTROL_AWB_MODE_AUTO)
        assertThat(offResult[CaptureResult.CONTROL_AE_STATE])
            .isEqualTo(CaptureResult.CONTROL_AE_STATE_INACTIVE)
        assertThat(offResult[CaptureResult.CONTROL_AF_STATE])
            .isEqualTo(CaptureResult.CONTROL_AF_STATE_INACTIVE)
        assertThat(offResult[CaptureResult.CONTROL_AWB_STATE])
            .isEqualTo(CaptureResult.CONTROL_AWB_STATE_INACTIVE)
        assertThat(autoResult[CaptureResult.CONTROL_AF_STATE])
            .isEqualTo(CaptureResult.CONTROL_AF_STATE_PASSIVE_FOCUSED)
    }

    @Test
    fun onFrame_fixedFocusCamera_ignoresAfTrigger() {
        val stateMachine =
            Simulated3AStateMachine(
                FakeCameraMetadata.fromTemplate(
                    characteristicsOverrides =
                        mapOf(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE to 0f)
                )
            )

        val result =
            stateMachine.onFrame(
                requestWith(
                    CaptureRequest.CONTROL_AF_MODE to CaptureRequest.CONTROL_AF_MODE_AUTO,
                    CaptureRequest.CONTROL_AF_TRIGGER to CaptureRequest.CONTROL_AF_TRIGGER_START,
                )
            )

        assertThat(result[CaptureResult.CONTROL_AF_STATE])
            .isEqualTo(CaptureResult.CONTROL_AF_STATE_INACTIVE)
    }

    @Test
    fun onFrame_aeAndAwbLockUnavailable_ignoresLocks() {
        val stateMachine =
            Simulated3AStateMachine(
                FakeCameraMetadata.fromTemplate(
                    characteristicsOverrides =
                        mapOf(
                            CameraCharacteristics.CONTROL_AE_LOCK_AVAILABLE to false,
                            CameraCharacteristics.CONTROL_AWB_LOCK_AVAILABLE to false,
                        )
                )
            )

        val result =
            stateMachine.onFrame(
                requestWith(
                    CaptureRequest.CONTROL_AE_LOCK to true,
                    CaptureRequest.CONTROL_AWB_LOCK to true,
                )
            )

        assertThat(result[CaptureResult.CONTROL_AE_STATE])
            .isEqualTo(CaptureResult.CONTROL_AE_STATE_CONVERGED)
        assertThat(result[CaptureResult.CONTROL_AWB_STATE])
            .isEqualTo(CaptureResult.CONTROL_AWB_STATE_CONVERGED)
    }

    @Test
    fun onFrame_recordAndVideoSnapshotTemplates_defaultToContinuousVideoAndPreserveAfLock() {
        val stateMachine = Simulated3AStateMachine(cameraMetadata = metadata)
        val recordResult =
            stateMachine.onFrame(
                FakeRequestMetadata(
                    requestParameters =
                        mapOf(
                            CaptureRequest.CONTROL_AF_TRIGGER to
                                CaptureRequest.CONTROL_AF_TRIGGER_START
                        ),
                    template = RequestTemplate(CameraDevice.TEMPLATE_RECORD),
                )
            )

        val snapshotResult =
            stateMachine.onFrame(
                FakeRequestMetadata(
                    template = RequestTemplate(CameraDevice.TEMPLATE_VIDEO_SNAPSHOT)
                )
            )
        val nextRecordResult =
            stateMachine.onFrame(
                FakeRequestMetadata(template = RequestTemplate(CameraDevice.TEMPLATE_RECORD))
            )

        assertThat(recordResult[CaptureResult.CONTROL_MODE])
            .isEqualTo(CaptureRequest.CONTROL_MODE_AUTO)
        assertThat(recordResult[CaptureResult.CONTROL_AF_MODE])
            .isEqualTo(CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO)
        assertThat(snapshotResult[CaptureResult.CONTROL_AF_MODE])
            .isEqualTo(CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO)
        assertThat(snapshotResult[CaptureResult.CONTROL_AF_STATE])
            .isEqualTo(CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED)
        assertThat(nextRecordResult[CaptureResult.CONTROL_AF_STATE])
            .isEqualTo(CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED)
    }

    @Test
    fun onFrame_autoOnlyAfModesWithoutAfMode_defaultsToAutoAndLocksOnTrigger() {
        val stateMachine =
            Simulated3AStateMachine(
                cameraMetadata =
                    metadataWithAfModes(
                        CaptureRequest.CONTROL_AF_MODE_OFF,
                        CaptureRequest.CONTROL_AF_MODE_AUTO,
                    )
            )

        val idleResult = stateMachine.onFrame(FakeRequestMetadata())
        val triggerResult =
            stateMachine.onFrame(
                requestWith(
                    CaptureRequest.CONTROL_AF_TRIGGER to CaptureRequest.CONTROL_AF_TRIGGER_START
                )
            )

        assertThat(idleResult[CaptureResult.CONTROL_AF_MODE])
            .isEqualTo(CaptureRequest.CONTROL_AF_MODE_AUTO)
        assertThat(idleResult[CaptureResult.CONTROL_AF_STATE])
            .isEqualTo(CaptureResult.CONTROL_AF_STATE_INACTIVE)
        assertThat(triggerResult[CaptureResult.CONTROL_AF_MODE])
            .isEqualTo(CaptureRequest.CONTROL_AF_MODE_AUTO)
        assertThat(triggerResult[CaptureResult.CONTROL_AF_STATE])
            .isEqualTo(CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED)
    }

    @Test
    fun onFrame_manualTemplateWithoutModes_defaultsControlAnd3AModesOffAndInactive() {
        val result =
            Simulated3AStateMachine(cameraMetadata = metadata)
                .onFrame(
                    FakeRequestMetadata(template = RequestTemplate(CameraDevice.TEMPLATE_MANUAL))
                )

        assertThat(result[CaptureResult.CONTROL_MODE]).isEqualTo(CaptureRequest.CONTROL_MODE_OFF)
        assertThat(result[CaptureResult.CONTROL_AE_MODE])
            .isEqualTo(CaptureRequest.CONTROL_AE_MODE_OFF)
        assertThat(result[CaptureResult.CONTROL_AF_MODE])
            .isEqualTo(CaptureRequest.CONTROL_AF_MODE_OFF)
        assertThat(result[CaptureResult.CONTROL_AWB_MODE])
            .isEqualTo(CaptureRequest.CONTROL_AWB_MODE_OFF)
        assertThat(result[CaptureResult.CONTROL_AE_STATE])
            .isEqualTo(CaptureResult.CONTROL_AE_STATE_INACTIVE)
        assertThat(result[CaptureResult.CONTROL_AF_STATE])
            .isEqualTo(CaptureResult.CONTROL_AF_STATE_INACTIVE)
        assertThat(result[CaptureResult.CONTROL_AWB_STATE])
            .isEqualTo(CaptureResult.CONTROL_AWB_STATE_INACTIVE)
    }

    @Test
    fun onFrame_aeAndAwbAvailableModesOnlyOff_defaultsAeAndAwbOff() {
        val stateMachine =
            Simulated3AStateMachine(
                FakeCameraMetadata.fromTemplate(
                    characteristicsOverrides =
                        mapOf(
                            CameraCharacteristics.CONTROL_AE_AVAILABLE_MODES to
                                intArrayOf(CaptureRequest.CONTROL_AE_MODE_OFF),
                            CameraCharacteristics.CONTROL_AWB_AVAILABLE_MODES to
                                intArrayOf(CaptureRequest.CONTROL_AWB_MODE_OFF),
                        )
                )
            )

        val result = stateMachine.onFrame(FakeRequestMetadata())

        assertThat(result[CaptureResult.CONTROL_AE_MODE])
            .isEqualTo(CaptureRequest.CONTROL_AE_MODE_OFF)
        assertThat(result[CaptureResult.CONTROL_AWB_MODE])
            .isEqualTo(CaptureRequest.CONTROL_AWB_MODE_OFF)
        assertThat(result[CaptureResult.CONTROL_AE_STATE])
            .isEqualTo(CaptureResult.CONTROL_AE_STATE_INACTIVE)
        assertThat(result[CaptureResult.CONTROL_AWB_STATE])
            .isEqualTo(CaptureResult.CONTROL_AWB_STATE_INACTIVE)
    }

    private fun requestWith(vararg pairs: Pair<CaptureRequest.Key<*>, Any?>): FakeRequestMetadata =
        FakeRequestMetadata(requestParameters = mapOf(*pairs))

    private fun metadataWithAfModes(vararg afModes: Int): FakeCameraMetadata =
        FakeCameraMetadata.fromTemplate(
            characteristicsOverrides =
                mapOf(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES to afModes)
        )
}
