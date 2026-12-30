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

package androidx.camera.camera2.impl

import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraMetadata.CONTROL_AE_MODE_OFF
import android.hardware.camera2.CameraMetadata.CONTROL_AE_MODE_ON
import android.hardware.camera2.CameraMetadata.CONTROL_AE_MODE_ON_ALWAYS_FLASH
import android.hardware.camera2.CameraMetadata.CONTROL_AE_MODE_ON_AUTO_FLASH
import android.hardware.camera2.CameraMetadata.CONTROL_AE_MODE_ON_EXTERNAL_FLASH
import android.hardware.camera2.CameraMetadata.CONTROL_AE_MODE_ON_LOW_LIGHT_BOOST_BRIGHTNESS_PRIORITY
import android.hardware.camera2.CameraMetadata.FLASH_MODE_OFF
import android.hardware.camera2.CameraMetadata.FLASH_MODE_SINGLE
import android.hardware.camera2.CameraMetadata.FLASH_MODE_TORCH
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureRequest.CONTROL_AE_MODE
import android.hardware.camera2.CaptureRequest.FLASH_MODE
import android.os.Build
import androidx.camera.camera2.adapter.RobolectricCameraPipeTestRunner
import androidx.camera.camera2.compat.workaround.NotUseFlashModeTorchFor3aUpdate
import androidx.camera.camera2.compat.workaround.UseFlashModeTorchFor3aUpdate
import androidx.camera.camera2.compat.workaround.UseFlashModeTorchFor3aUpdateImpl
import androidx.camera.camera2.pipe.Lock3ABehavior
import androidx.camera.camera2.pipe.RequestMetadata
import androidx.camera.camera2.pipe.RequestTemplate
import androidx.camera.camera2.testing.Camera3ASimulatorTestHarness
import androidx.camera.camera2.testing.Camera3ASimulatorTestHarness.ControlAttachOrder
import androidx.camera.camera2.testing.Camera3ASimulatorTestHarness.DrainMode
import androidx.camera.core.CameraControl
import androidx.camera.core.ImageCapture
import androidx.camera.core.impl.Config.OptionPriority
import androidx.camera.core.impl.SessionConfig
import androidx.camera.testing.impl.fakes.FakeUseCase
import androidx.camera.testing.impl.mocks.MockScreenFlash
import androidx.test.filters.SdkSuppress
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.internal.DoNotInstrument

/**
 * Deterministic tests verifying `(CONTROL_AE_MODE, FLASH_MODE)` consistency across the real
 * CameraPipe simulator (`GraphLoop` + `Controller3A` + `FakeCaptureSequence` `REQUEST_3A_KEYS`
 * filtering) and real CameraX controls (`State3AControl`, `TorchControl`, `FlashControl`,
 * `LowLightBoostControl`, `UseCaseCameraState`, `UseCaseCameraRequestControlImpl`,
 * `CapturePipelineImpl`).
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricCameraPipeTestRunner::class)
@DoNotInstrument
@Config(sdk = [Config.TARGET_SDK])
class TorchFlashAeModeConsistencyTest {

    private val openHarnesses = mutableListOf<Camera3ASimulatorTestHarness>()

    @After
    fun tearDown() {
        var firstFailure: Throwable? = null
        openHarnesses.forEach { harness ->
            runCatching { harness.close() }
                .onFailure { if (firstFailure == null) firstFailure = it }
        }
        openHarnesses.clear()
        firstFailure?.let { throw it }
    }

    private fun createHarness(
        drainMode: DrainMode,
        hasFlashUnit: Boolean = true,
        supportsLowLightBoost: Boolean = true,
        supportsExternalFlash: Boolean = true,
        supportsTorchStrength: Boolean = false,
        useFlashModeTorchFor3aUpdate: UseFlashModeTorchFor3aUpdate =
            NotUseFlashModeTorchFor3aUpdate,
    ): Camera3ASimulatorTestHarness =
        Camera3ASimulatorTestHarness(
                drainMode = drainMode,
                metadata =
                    Camera3ASimulatorTestHarness.createCameraMetadata(
                        hasFlashUnit = hasFlashUnit,
                        supportsLowLightBoost = supportsLowLightBoost,
                        supportsExternalFlash = supportsExternalFlash,
                        supportsTorchStrength = supportsTorchStrength,
                    ),
                useFlashModeTorchFor3aUpdate = useFlashModeTorchFor3aUpdate,
            )
            .also { openHarnesses.add(it) }

    private fun Camera3ASimulatorTestHarness.assertNoConflicts(context: String) {
        val conflicts = submittedRequests.filter { it.hasConflictingAeAndFlash() }
        val allSubmissions = submittedRequests.joinToString("\n") { it.formatAeFlash() }
        assertWithMessage(
                "[$context | $drainMode] Conflicting (AE, FLASH) submissions detected!\n" +
                    "Conflicts: ${conflicts.map { it.formatAeFlash() }}\n" +
                    "All submissions:\n$allSubmissions"
            )
            .that(conflicts)
            .isEmpty()
    }

    private fun RequestMetadata.hasConflictingAeAndFlash(): Boolean {
        val flashMode = this[FLASH_MODE]
        val aeMode = this[CONTROL_AE_MODE]
        return flashMode == FLASH_MODE_TORCH &&
            aeMode != null &&
            aeMode != CONTROL_AE_MODE_ON &&
            aeMode != CONTROL_AE_MODE_OFF
    }

    private fun RequestMetadata.formatAeFlash(): String =
        "Request(repeating=$repeating, template=${template.value}, " +
            "ae=${this[CONTROL_AE_MODE]}, flash=${this[FLASH_MODE]})"

    @Test
    fun torchAsFlashCapture_templateRecordFlashOn_neverSubmitsConflictingAeFlash() {
        for (mode in DrainMode.entries) {
            val harness = createHarness(drainMode = mode)
            harness.setRepeatingTemplate(CameraDevice.TEMPLATE_RECORD)
            harness.flashControl.setFlashAsync(ImageCapture.FLASH_MODE_ON)
            harness.pumpUntilIdle()
            harness.submittedRequests.clear()

            val deferreds =
                harness.requestControl.issueSingleCaptureAsync(
                    captureSequence = listOf(harness.singleCaptureConfig()),
                    captureMode = ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY,
                    flashType = ImageCapture.FLASH_TYPE_ONE_SHOT_FLASH,
                    flashMode = ImageCapture.FLASH_MODE_ON,
                )
            harness.pumpUntilIdle(maxFrames = 20)

            assertThat(deferreds.all { it.isCompleted }).isTrue()
            harness.assertNoConflicts("torchAsFlashCapture(TEMPLATE_RECORD, FLASH_MODE_ON)")

            val stillSubmissions =
                harness.submittedRequests.filter {
                    !it.repeating && it.template.value == CameraDevice.TEMPLATE_VIDEO_SNAPSHOT
                }
            assertThat(stillSubmissions).hasSize(1)
            assertThat(stillSubmissions.single()[CONTROL_AE_MODE]).isEqualTo(CONTROL_AE_MODE_ON)
            assertThat(stillSubmissions.single()[FLASH_MODE]).isEqualTo(FLASH_MODE_TORCH)
            assertThat(harness.submittedRequests.last()[CONTROL_AE_MODE])
                .isEqualTo(CONTROL_AE_MODE_ON_ALWAYS_FLASH)
            assertThat(harness.submittedRequests.last()[FLASH_MODE]).isEqualTo(FLASH_MODE_OFF)
        }
    }

    @Test
    fun torchAsFlashCapture_templateRecordWhileRecordingVideo_neverSubmitsConflictingAeFlash() {
        for (mode in DrainMode.entries) {
            val harness = createHarness(drainMode = mode)
            harness.setRepeatingTemplate(CameraDevice.TEMPLATE_RECORD)
            harness.videoUsageControl.incrementUsage()
            harness.flashControl.setFlashAsync(ImageCapture.FLASH_MODE_ON)
            harness.pumpUntilIdle()
            harness.submittedRequests.clear()

            val deferreds =
                harness.requestControl.issueSingleCaptureAsync(
                    captureSequence = listOf(harness.singleCaptureConfig()),
                    captureMode = ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY,
                    flashType = ImageCapture.FLASH_TYPE_ONE_SHOT_FLASH,
                    flashMode = ImageCapture.FLASH_MODE_ON,
                )
            harness.pumpUntilIdle(maxFrames = 20)

            assertThat(deferreds.all { it.isCompleted }).isTrue()
            harness.assertNoConflicts("torchAsFlashCapture(active video recording)")
            assertThat(harness.submittedRequests.last()[CONTROL_AE_MODE])
                .isEqualTo(CONTROL_AE_MODE_ON_ALWAYS_FLASH)
            assertThat(harness.submittedRequests.last()[FLASH_MODE]).isEqualTo(FLASH_MODE_OFF)
        }
    }

    @Test
    fun directEnableTorchToggle_underFlashOnAndAuto_neverSubmitsConflictingAeFlash() {
        for (mode in DrainMode.entries) {
            for (flashMode in listOf(ImageCapture.FLASH_MODE_ON, ImageCapture.FLASH_MODE_AUTO)) {
                val harness = createHarness(drainMode = mode)
                harness.flashControl.setFlashAsync(flashMode)
                harness.pumpUntilIdle()
                harness.submittedRequests.clear()

                val onDeferred = harness.torchControl.setTorchAsync(true)
                harness.pumpUntilIdle()
                assertThat(onDeferred.isCompleted).isTrue()

                val offDeferred = harness.torchControl.setTorchAsync(false)
                harness.pumpUntilIdle()
                assertThat(offDeferred.isCompleted).isTrue()

                harness.assertNoConflicts("enableTorch(true->false) flashMode=$flashMode")
                val expectedRestoredAe =
                    if (flashMode == ImageCapture.FLASH_MODE_ON) {
                        CONTROL_AE_MODE_ON_ALWAYS_FLASH
                    } else {
                        CONTROL_AE_MODE_ON_AUTO_FLASH
                    }
                assertThat(harness.submittedRequests.last()[CONTROL_AE_MODE])
                    .isEqualTo(expectedRestoredAe)
                assertThat(harness.submittedRequests.last()[FLASH_MODE]).isEqualTo(FLASH_MODE_OFF)
            }
        }
    }

    @Test
    fun lowLightBoostAndTorchSwitch_neverSubmitsConflictingAeFlash() {
        for (mode in DrainMode.entries) {
            val harness = createHarness(drainMode = mode, supportsLowLightBoost = true)
            harness.flashControl.setFlashAsync(ImageCapture.FLASH_MODE_ON)
            harness.lowLightBoostControl.setLowLightBoostAsync(true)
            harness.pumpUntilIdle()
            assertThat(harness.submittedRequests.last()[CONTROL_AE_MODE])
                .isEqualTo(CONTROL_AE_MODE_ON_LOW_LIGHT_BOOST_BRIGHTNESS_PRIORITY)
            harness.submittedRequests.clear()

            // Mirror CameraControlAdapter.enableTorch(true): disables LLB and enables torch.
            harness.lowLightBoostControl.setLowLightBoostAsync(false)
            val torchOnDeferred = harness.torchControl.setTorchAsync(true)
            harness.pumpUntilIdle()
            assertThat(torchOnDeferred.isCompleted).isTrue()

            // Mirror CameraControlAdapter.enableLowLightBoostAsync(true): disables torch and
            // enables LLB.
            harness.torchControl.setTorchAsync(false)
            val llbOnDeferred = harness.lowLightBoostControl.setLowLightBoostAsync(true)
            harness.pumpUntilIdle()
            assertThat(llbOnDeferred.isCompleted).isTrue()

            harness.assertNoConflicts("LLB <-> Torch switch")
            assertThat(harness.submittedRequests.last()[CONTROL_AE_MODE])
                .isEqualTo(CONTROL_AE_MODE_ON_LOW_LIGHT_BOOST_BRIGHTNESS_PRIORITY)
            assertThat(harness.submittedRequests.last()[FLASH_MODE]).isEqualTo(FLASH_MODE_OFF)
        }
    }

    @Test
    fun rapidBackToBackTorchToggles_underFlashOn_neverSubmitsConflictingAeFlash() {
        for (mode in DrainMode.entries) {
            val harness = createHarness(drainMode = mode)
            harness.flashControl.setFlashAsync(ImageCapture.FLASH_MODE_ON)
            harness.pumpUntilIdle()
            harness.submittedRequests.clear()

            val d1 = harness.torchControl.setTorchAsync(true)
            val d2 = harness.torchControl.setTorchAsync(false)
            val d3 = harness.torchControl.setTorchAsync(true)
            val d4 = harness.torchControl.setTorchAsync(false)
            harness.pumpUntilIdle()

            assertThat(
                    d1.isCancelled ||
                        d1.getCompletionExceptionOrNull() is
                            CameraControl.OperationCanceledException
                )
                .isTrue()
            assertThat(
                    d2.isCancelled ||
                        d2.getCompletionExceptionOrNull() is
                            CameraControl.OperationCanceledException
                )
                .isTrue()
            assertThat(
                    d3.isCancelled ||
                        d3.getCompletionExceptionOrNull() is
                            CameraControl.OperationCanceledException
                )
                .isTrue()
            assertThat(d4.isCompleted).isTrue()
            assertThat(d4.getCompletionExceptionOrNull()).isNull()

            harness.assertNoConflicts("rapid ON->OFF->ON->OFF toggles")
            assertThat(harness.submittedRequests.last()[CONTROL_AE_MODE])
                .isEqualTo(CONTROL_AE_MODE_ON_ALWAYS_FLASH)
            assertThat(harness.submittedRequests.last()[FLASH_MODE]).isEqualTo(FLASH_MODE_OFF)
        }
    }

    @Test
    fun partialRebindWhileTorchOnAndFlashOn_neverSubmitsConflictingAeFlash() {
        for (mode in DrainMode.entries) {
            for (order in ControlAttachOrder.entries) {
                val harness = createHarness(drainMode = mode)
                harness.flashControl.setFlashAsync(ImageCapture.FLASH_MODE_ON)
                harness.torchControl.setTorchAsync(true)
                harness.pumpUntilIdle()
                harness.submittedRequests.clear()

                // Simulate partial UseCase re-bind creating a new UseCaseCameraRequestControl.
                harness.attachNewSession(controlAttachOrder = order)
                harness.assertNoConflicts("partial re-bind ($order) with torch ON + FLASH_MODE_ON")
                assertThat(harness.submittedRequests.last()[CONTROL_AE_MODE])
                    .isEqualTo(CONTROL_AE_MODE_ON)
                assertThat(harness.submittedRequests.last()[FLASH_MODE]).isEqualTo(FLASH_MODE_TORCH)

                harness.torchControl.setTorchAsync(false)
                harness.pumpUntilIdle()
                harness.assertNoConflicts("torch OFF after partial re-bind ($order)")
                assertThat(harness.submittedRequests.last()[CONTROL_AE_MODE])
                    .isEqualTo(CONTROL_AE_MODE_ON_ALWAYS_FLASH)
                assertThat(harness.submittedRequests.last()[FLASH_MODE]).isEqualTo(FLASH_MODE_OFF)
            }
        }
    }

    @Test
    fun screenFlashWithExternalFlashAndTorchQuirk_neverSubmitsExternalFlashWithTorch() {
        for (mode in DrainMode.entries) {
            val harness =
                createHarness(
                    drainMode = mode,
                    hasFlashUnit = false,
                    supportsExternalFlash = true,
                    useFlashModeTorchFor3aUpdate = UseFlashModeTorchFor3aUpdateImpl,
                )
            harness.flashControl.setScreenFlash(MockScreenFlash())
            harness.submittedRequests.clear()

            val job =
                harness.controlScope.async {
                    harness.useCaseCameraContext.useGraphSession { session ->
                        harness.flashControl.startScreenFlashCaptureTasks(session)
                    }
                }
            harness.pumpUntilIdle()
            assertThat(job.isCompleted).isTrue()
            harness.assertNoConflicts("screen flash with ON_EXTERNAL_FLASH + torch quirk")
            assertThat(harness.submittedRequests.last()[CONTROL_AE_MODE])
                .isEqualTo(CONTROL_AE_MODE_ON_EXTERNAL_FLASH)
            assertThat(harness.submittedRequests.last()[FLASH_MODE]).isEqualTo(FLASH_MODE_OFF)

            val stopJob =
                harness.controlScope.async {
                    harness.useCaseCameraContext.useGraphSession { session ->
                        harness.flashControl.stopScreenFlashCaptureTasks(session)
                    }
                }
            harness.pumpUntilIdle()
            assertThat(stopJob.isCompleted).isTrue()
            harness.assertNoConflicts("stop screen flash with ON_EXTERNAL_FLASH + torch quirk")
            assertThat(harness.submittedRequests.none { it[FLASH_MODE] == FLASH_MODE_TORCH })
                .isTrue()
            assertThat(harness.submittedRequests.last()[CONTROL_AE_MODE])
                .isEqualTo(CONTROL_AE_MODE_ON)
            assertThat(harness.submittedRequests.last()[FLASH_MODE]).isEqualTo(FLASH_MODE_OFF)
        }
    }

    @Test
    fun screenFlashWithoutExternalFlashAndWithTorchQuirk_emitsTorchWithAeOnAndClearsOnStop() {
        for (mode in DrainMode.entries) {
            val harness =
                createHarness(
                    drainMode = mode,
                    hasFlashUnit = false,
                    supportsExternalFlash = false,
                    useFlashModeTorchFor3aUpdate = UseFlashModeTorchFor3aUpdateImpl,
                )
            harness.flashControl.setScreenFlash(MockScreenFlash())
            harness.submittedRequests.clear()

            val startJob =
                harness.controlScope.async {
                    harness.flashControl.startScreenFlashCaptureTasks()
                }
            harness.pumpUntilIdle()
            assertThat(startJob.isCompleted).isTrue()
            harness.assertNoConflicts("screen flash without external flash + torch quirk")
            assertThat(harness.submittedRequests.last()[CONTROL_AE_MODE])
                .isEqualTo(CONTROL_AE_MODE_ON)
            assertThat(harness.submittedRequests.last()[FLASH_MODE]).isEqualTo(FLASH_MODE_TORCH)

            val stopJob =
                harness.controlScope.async { harness.flashControl.stopScreenFlashCaptureTasks() }
            harness.pumpUntilIdle()
            assertThat(stopJob.isCompleted).isTrue()
            harness.assertNoConflicts("stop screen flash without external flash + torch quirk")
            assertThat(harness.submittedRequests.last()[CONTROL_AE_MODE])
                .isEqualTo(CONTROL_AE_MODE_ON)
            assertThat(harness.submittedRequests.last()[FLASH_MODE]).isEqualTo(FLASH_MODE_OFF)
        }
    }

    @Test
    fun torchCorrectionPostCapture_underFlashOn_neverSubmitsConflictingAeFlash() {
        for (mode in DrainMode.entries) {
            val harness = createHarness(drainMode = mode)
            harness.flashControl.setFlashAsync(ImageCapture.FLASH_MODE_ON)
            harness.torchControl.setTorchAsync(true)
            harness.pumpUntilIdle()
            harness.submittedRequests.clear()

            val captureJob =
                harness.controlScope.async {
                    harness.capturePipeline.submitStillCaptures(
                        configs = listOf(harness.singleCaptureConfig()),
                        requestTemplate = RequestTemplate(CameraDevice.TEMPLATE_PREVIEW),
                        sessionConfigOptions = { Camera2ImplConfig.Builder().build() },
                        captureMode = ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY,
                        flashType = ImageCapture.FLASH_TYPE_ONE_SHOT_FLASH,
                        flashMode = ImageCapture.FLASH_MODE_ON,
                        correctTorchState = true,
                    )
                }
            harness.pumpUntilIdle(maxFrames = 24)

            assertThat(captureJob.isCompleted).isTrue()
            assertThat(captureJob.getCompleted().all { it.isCompleted }).isTrue()
            harness.assertNoConflicts("correctTorchState post-capture under FLASH_MODE_ON")
            assertThat(harness.submittedRequests.any { it[FLASH_MODE] == FLASH_MODE_OFF }).isTrue()
            assertThat(harness.submittedRequests.last()[CONTROL_AE_MODE])
                .isEqualTo(CONTROL_AE_MODE_ON)
            assertThat(harness.submittedRequests.last()[FLASH_MODE]).isEqualTo(FLASH_MODE_TORCH)
        }
    }

    @Test
    fun lowLightBoostWithTorchAsFlashCapture_templateRecord_neverSubmitsConflictingAeFlash() {
        for (mode in DrainMode.entries) {
            val harness = createHarness(drainMode = mode, supportsLowLightBoost = true)
            harness.setRepeatingTemplate(CameraDevice.TEMPLATE_RECORD)
            harness.flashControl.setFlashAsync(ImageCapture.FLASH_MODE_ON)
            harness.lowLightBoostControl.setLowLightBoostAsync(true)
            harness.pumpUntilIdle()
            assertThat(harness.submittedRequests.last()[CONTROL_AE_MODE])
                .isEqualTo(CONTROL_AE_MODE_ON_LOW_LIGHT_BOOST_BRIGHTNESS_PRIORITY)
            harness.submittedRequests.clear()

            val deferreds =
                harness.requestControl.issueSingleCaptureAsync(
                    captureSequence = listOf(harness.singleCaptureConfig()),
                    captureMode = ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY,
                    flashType = ImageCapture.FLASH_TYPE_ONE_SHOT_FLASH,
                    flashMode = ImageCapture.FLASH_MODE_ON,
                )
            harness.pumpUntilIdle(maxFrames = 24)

            assertThat(deferreds.all { it.isCompleted }).isTrue()
            harness.assertNoConflicts("LLB + TEMPLATE_RECORD torchAsFlashCapture")
            assertThat(harness.submittedRequests.last()[CONTROL_AE_MODE])
                .isEqualTo(CONTROL_AE_MODE_ON_LOW_LIGHT_BOOST_BRIGHTNESS_PRIORITY)
            assertThat(harness.submittedRequests.last()[FLASH_MODE]).isEqualTo(FLASH_MODE_OFF)
        }
    }

    @Test
    fun focusAndMeteringInterleavedWithTorch_underFlashOn_neverSubmitsConflictingAeFlash() {
        for (mode in DrainMode.entries) {
            val harness = createHarness(drainMode = mode)
            harness.flashControl.setFlashAsync(ImageCapture.FLASH_MODE_ON)
            harness.pumpUntilIdle()
            harness.submittedRequests.clear()

            // Interleave AF lock (which sets preferredFocusMode on State3AControl + lock3A) with
            // torch ON/OFF toggles.
            harness.state3AControl.setPreferredFocusModeAsync(CaptureRequest.CONTROL_AF_MODE_AUTO)
            harness.torchControl.setTorchAsync(true)
            harness.requestControl.startFocusAndMeteringAsync(
                afLockBehavior = Lock3ABehavior.IMMEDIATE
            )
            harness.pumpUntilIdle()

            harness.torchControl.setTorchAsync(false)
            harness.state3AControl.setPreferredFocusModeAsync(null)
            harness.pumpUntilIdle()

            harness.assertNoConflicts("focusAndMetering + enableTorch under FLASH_MODE_ON")
            assertThat(harness.submittedRequests.last()[CONTROL_AE_MODE])
                .isEqualTo(CONTROL_AE_MODE_ON_ALWAYS_FLASH)
            assertThat(harness.submittedRequests.last()[FLASH_MODE]).isEqualTo(FLASH_MODE_OFF)
        }
    }

    @Test
    fun fullUnbindResetAndRebind_neverSubmitsConflictingAeFlash() {
        for (mode in DrainMode.entries) {
            val harness = createHarness(drainMode = mode)
            harness.flashControl.setFlashAsync(ImageCapture.FLASH_MODE_ON)
            harness.torchControl.setTorchAsync(true)
            harness.pumpUntilIdle()
            harness.submittedRequests.clear()

            // Simulate full unbind (UseCaseManager clears requestControl then calls reset()).
            harness.detachAndResetAllControls()

            // Re-bind fresh session with FLASH_MODE_ON (torch must be cleanly OFF).
            harness.attachNewSession()
            harness.flashControl.setFlashAsync(ImageCapture.FLASH_MODE_ON)
            harness.pumpUntilIdle()

            harness.assertNoConflicts("full unbind reset + re-bind with FLASH_MODE_ON")
            assertThat(harness.submittedRequests.last()[CONTROL_AE_MODE])
                .isEqualTo(CONTROL_AE_MODE_ON_ALWAYS_FLASH)
            assertThat(harness.submittedRequests.last()[FLASH_MODE]).isEqualTo(FLASH_MODE_OFF)
        }
    }

    @Test
    fun camera2InteropSessionConfigFlashModeOverride_isPreservedWhenTorchNotSet() {
        val harness = createHarness(drainMode = DrainMode.STEP_AFTER_CALL)
        harness.submittedRequests.clear()

        val interopSessionConfig =
            SessionConfig.Builder()
                .apply {
                    setTemplateType(CameraDevice.TEMPLATE_PREVIEW)
                    addSurface(harness.surface)
                    addImplementationOptions(
                        Camera2ImplConfig.Builder()
                            .setCaptureRequestOptionWithPriority(
                                FLASH_MODE,
                                FLASH_MODE_SINGLE,
                                OptionPriority.ALWAYS_OVERRIDE,
                            )
                            .build()
                    )
                }
                .build()
        val fakeUseCase =
            FakeUseCase().apply { updateSessionConfigForTesting(interopSessionConfig) }
        harness.requestControl.updateRepeatingRequestAsync(
            isPrimary = true,
            runningUseCases = listOf(fakeUseCase),
        )
        harness.pumpUntilIdle()

        assertThat(harness.submittedRequests.last()[FLASH_MODE]).isEqualTo(FLASH_MODE_SINGLE)
    }

    @Test
    fun camera2InteropFlashModeOverride_isPreservedWhenTorchNotSet() {
        val harness = createHarness(drainMode = DrainMode.STEP_AFTER_CALL)
        harness.submittedRequests.clear()

        val interopConfig =
            Camera2ImplConfig.Builder()
                .setCaptureRequestOptionWithPriority(
                    FLASH_MODE,
                    FLASH_MODE_SINGLE,
                    OptionPriority.ALWAYS_OVERRIDE,
                )
                .build()
        harness.requestControl.updateCamera2ConfigAsync(config = interopConfig)
        harness.pumpUntilIdle()

        assertThat(harness.submittedRequests.last()[FLASH_MODE]).isEqualTo(FLASH_MODE_SINGLE)
    }

    @Test
    fun camera2InteropAeModeOffWithTorchOn_preservesAeOffAndTorch() {
        val harness = createHarness(drainMode = DrainMode.STEP_AFTER_CALL)
        val interopConfig =
            Camera2ImplConfig.Builder()
                .setCaptureRequestOptionWithPriority(
                    CONTROL_AE_MODE,
                    CONTROL_AE_MODE_OFF,
                    OptionPriority.ALWAYS_OVERRIDE,
                )
                .build()
        harness.requestControl.updateCamera2ConfigAsync(config = interopConfig)
        harness.pumpUntilIdle()
        harness.submittedRequests.clear()

        harness.torchControl.setTorchAsync(true)
        harness.pumpUntilIdle()

        harness.assertNoConflicts("Camera2Interop AE_MODE_OFF + enableTorch(true)")
        assertThat(harness.submittedRequests.last()[CONTROL_AE_MODE]).isEqualTo(CONTROL_AE_MODE_OFF)
        assertThat(harness.submittedRequests.last()[FLASH_MODE]).isEqualTo(FLASH_MODE_TORCH)
    }

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.VANILLA_ICE_CREAM)
    fun torchStrengthLevel_appliedBeforeOrWithFirstTorchOnRequest() {
        assertThat(Build.VERSION.SDK_INT).isAtLeast(Build.VERSION_CODES.VANILLA_ICE_CREAM)

        val harness =
            createHarness(drainMode = DrainMode.STEP_AFTER_CALL, supportsTorchStrength = true)
        harness.torchControl.setTorchStrengthLevelAsync(3)
        harness.pumpUntilIdle()
        harness.submittedRequests.clear()

        harness.torchControl.setTorchAsync(true)
        harness.pumpUntilIdle()

        harness.assertNoConflicts("enableTorch(true) with custom strength=3")
        val firstTorchFrame = harness.submittedRequests.first { it[FLASH_MODE] == FLASH_MODE_TORCH }
        assertThat(firstTorchFrame[CaptureRequest.FLASH_STRENGTH_LEVEL]).isEqualTo(3)
    }
}
