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

@file:Suppress("DEPRECATION")

package androidx.camera.camera2.impl

import android.graphics.Rect
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraMetadata.CONTROL_AE_MODE_OFF
import android.hardware.camera2.CameraMetadata.CONTROL_AE_MODE_ON
import android.hardware.camera2.CameraMetadata.CONTROL_AE_MODE_ON_ALWAYS_FLASH
import android.hardware.camera2.CameraMetadata.CONTROL_AE_MODE_ON_AUTO_FLASH
import android.hardware.camera2.CameraMetadata.CONTROL_AE_MODE_ON_LOW_LIGHT_BOOST_BRIGHTNESS_PRIORITY
import android.hardware.camera2.CameraMetadata.CONTROL_AF_MODE_AUTO
import android.hardware.camera2.CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_PICTURE
import android.hardware.camera2.CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_VIDEO
import android.hardware.camera2.CameraMetadata.CONTROL_AF_MODE_OFF
import android.hardware.camera2.CameraMetadata.CONTROL_AF_TRIGGER_CANCEL
import android.hardware.camera2.CameraMetadata.CONTROL_AF_TRIGGER_START
import android.hardware.camera2.CameraMetadata.CONTROL_AWB_MODE_AUTO
import android.hardware.camera2.CameraMetadata.CONTROL_AWB_MODE_OFF
import android.hardware.camera2.CameraMetadata.CONTROL_CAPTURE_INTENT_PREVIEW
import android.hardware.camera2.CameraMetadata.FLASH_MODE_OFF
import android.hardware.camera2.CameraMetadata.FLASH_MODE_TORCH
import android.hardware.camera2.CameraMetadata.SENSOR_PIXEL_MODE_MAXIMUM_RESOLUTION
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureRequest.CONTROL_AE_LOCK
import android.hardware.camera2.CaptureRequest.CONTROL_AE_MODE
import android.hardware.camera2.CaptureRequest.CONTROL_AE_REGIONS
import android.hardware.camera2.CaptureRequest.CONTROL_AF_MODE
import android.hardware.camera2.CaptureRequest.CONTROL_AF_REGIONS
import android.hardware.camera2.CaptureRequest.CONTROL_AF_TRIGGER
import android.hardware.camera2.CaptureRequest.CONTROL_AWB_LOCK
import android.hardware.camera2.CaptureRequest.CONTROL_AWB_MODE
import android.hardware.camera2.CaptureRequest.CONTROL_AWB_REGIONS
import android.hardware.camera2.CaptureRequest.CONTROL_CAPTURE_INTENT
import android.hardware.camera2.CaptureRequest.FLASH_MODE
import android.hardware.camera2.CaptureRequest.SENSOR_PIXEL_MODE
import android.hardware.camera2.params.MeteringRectangle
import android.os.Build
import android.util.Size
import androidx.camera.camera2.adapter.RobolectricCameraPipeTestRunner
import androidx.camera.camera2.compat.Camera2CameraControlCompatImpl
import androidx.camera.camera2.compat.CropRegionZoomCompat
import androidx.camera.camera2.compat.quirk.PreviewStretchWhenVideoCaptureIsBoundQuirk
import androidx.camera.camera2.compat.workaround.AutoFlashAEModeDisabler
import androidx.camera.camera2.compat.workaround.AutoFlashAEModeDisablerImpl
import androidx.camera.camera2.compat.workaround.NoOpAutoFlashAEModeDisabler
import androidx.camera.camera2.compat.workaround.NoOpMeteringRegionCorrection
import androidx.camera.camera2.compat.workaround.NoOpTemplateParamsOverride
import androidx.camera.camera2.compat.workaround.TemplateParamsOverride
import androidx.camera.camera2.compat.workaround.TemplateParamsQuirkOverride
import androidx.camera.camera2.interop.Camera2CameraControl
import androidx.camera.camera2.interop.CaptureRequestOptions
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.camera2.pipe.CameraStream
import androidx.camera.camera2.pipe.OutputStream
import androidx.camera.camera2.pipe.RequestMetadata
import androidx.camera.camera2.pipe.StreamFormat
import androidx.camera.camera2.testing.Camera3ASimulatorTestHarness
import androidx.camera.camera2.testing.Camera3ASimulatorTestHarness.DrainMode
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.FocusMeteringAction.FLAG_AE
import androidx.camera.core.FocusMeteringAction.FLAG_AF
import androidx.camera.core.FocusMeteringAction.FLAG_AWB
import androidx.camera.core.ImageCapture
import androidx.camera.core.SurfaceOrientedMeteringPointFactory
import androidx.camera.core.impl.CaptureConfig
import androidx.camera.core.impl.Quirks
import androidx.test.filters.SdkSuppress
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.ExperimentalCoroutinesApi
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.internal.DoNotInstrument

/**
 * Behavior-locking characterization tests for CameraX 3A control interactions on a real CameraPipe
 * [androidx.camera.camera2.pipe.testing.CameraGraphSimulator].
 *
 * Complements [TorchFlashAeModeConsistencyTest] without duplicating its `(AE, FLASH)` consistency
 * scenarios, asserting strictly observable [RequestMetadata] and public control completion
 * semantics so the suite remains valid across internal 3A refactors.
 *
 * Known inconsistencies intentionally excluded from this characterization suite:
 * - Intermediate repeating `AF_MODE` on `TEMPLATE_RECORD` transition in `STEP_AFTER_CALL`
 *   (TODO(b/600268319)).
 * - Trigger request `AF_MODE` on `AF_TRIGGER_START` in `BATCH_AT_END` (TODO(b/600268319)).
 * - Trigger request `AE_MODE` on `AF_TRIGGER_START` under `FLASH_MODE_ON` / `FLASH_MODE_AUTO`
 *   (TODO(b/600269084)).
 * - `Camera2Interop` `CONTROL_AE_MODE_ON_ALWAYS_FLASH` combined with `enableTorch(true)`
 *   (TODO(b/575276141)).
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricCameraPipeTestRunner::class)
@DoNotInstrument
@Config(sdk = [Config.TARGET_SDK])
class Camera3ACharacterizationTest {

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
        supportedAeModes: IntArray? = null,
        additionalStreamConfigs: List<CameraStream.Config> = emptyList(),
        autoFlashAEModeDisabler: AutoFlashAEModeDisabler = NoOpAutoFlashAEModeDisabler,
        templateParamsOverride: TemplateParamsOverride = NoOpTemplateParamsOverride,
        maxAeRegions: Int = 1,
        maxAfRegions: Int = 1,
        maxAwbRegions: Int = 1,
        activeArraySize: Rect? = Rect(0, 0, 4000, 3000),
        maxResActiveArraySize: Rect? = null,
    ): Camera3ASimulatorTestHarness =
        Camera3ASimulatorTestHarness(
                drainMode = drainMode,
                metadata =
                    Camera3ASimulatorTestHarness.createCameraMetadata(
                        supportedAeModes = supportedAeModes,
                        maxAeRegions = maxAeRegions,
                        maxAfRegions = maxAfRegions,
                        maxAwbRegions = maxAwbRegions,
                        activeArraySize = activeArraySize,
                        maxResActiveArraySize = maxResActiveArraySize,
                    ),
                additionalStreamConfigs = additionalStreamConfigs,
                autoFlashAEModeDisabler = autoFlashAEModeDisabler,
                templateParamsOverride = templateParamsOverride,
            )
            .also { openHarnesses.add(it) }

    private fun createFocusMeteringControl(
        harness: Camera3ASimulatorTestHarness
    ): FocusMeteringControl =
        FocusMeteringControl(
                cameraProperties = harness.cameraProperties,
                meteringRegionCorrection = NoOpMeteringRegionCorrection,
                state3AControl = harness.state3AControl,
                threads = harness.threads,
                zoomCompat = CropRegionZoomCompat(harness.cameraProperties),
            )
            .also { harness.attachControl(it) }

    @androidx.annotation.OptIn(markerClass = [ExperimentalCamera2Interop::class])
    private fun createCamera2CameraControl(
        harness: Camera3ASimulatorTestHarness
    ): Camera2CameraControl =
        Camera2CameraControl.create(Camera2CameraControlCompatImpl(), harness.comboRequestListener)
            .also { harness.attachControl(it) }

    private class ModePrecedenceCase(
        val name: String,
        val template: Int = CameraDevice.TEMPLATE_PREVIEW,
        val flashMode: Int = ImageCapture.FLASH_MODE_OFF,
        val torchOn: Boolean = false,
        val lowLightBoostOn: Boolean = false,
        val supportedAeModes: IntArray? = null,
        val autoFlashAEModeDisabler: AutoFlashAEModeDisabler = NoOpAutoFlashAEModeDisabler,
        val templateParamsOverride: TemplateParamsOverride = NoOpTemplateParamsOverride,
        val expectedAeMode: Int,
        val expectedAfMode: Int,
        val expectedAwbMode: Int = CONTROL_AWB_MODE_AUTO,
        val expectedFlashMode: Int,
        val expectedCaptureIntent: Int? = null,
    )

    @Test
    fun settled3AModes_precedenceMatrix_matchesExpectedLiteralValues() {
        val cases =
            listOf(
                ModePrecedenceCase(
                    name = "PREVIEW + FLASH_OFF",
                    expectedAeMode = CONTROL_AE_MODE_ON,
                    expectedAfMode = CONTROL_AF_MODE_CONTINUOUS_PICTURE,
                    expectedFlashMode = FLASH_MODE_OFF,
                ),
                ModePrecedenceCase(
                    name = "PREVIEW + FLASH_ON",
                    flashMode = ImageCapture.FLASH_MODE_ON,
                    expectedAeMode = CONTROL_AE_MODE_ON_ALWAYS_FLASH,
                    expectedAfMode = CONTROL_AF_MODE_CONTINUOUS_PICTURE,
                    expectedFlashMode = FLASH_MODE_OFF,
                ),
                ModePrecedenceCase(
                    name = "PREVIEW + FLASH_AUTO",
                    flashMode = ImageCapture.FLASH_MODE_AUTO,
                    expectedAeMode = CONTROL_AE_MODE_ON_AUTO_FLASH,
                    expectedAfMode = CONTROL_AF_MODE_CONTINUOUS_PICTURE,
                    expectedFlashMode = FLASH_MODE_OFF,
                ),
                ModePrecedenceCase(
                    name = "PREVIEW + FLASH_AUTO + AutoFlashAEModeDisabler",
                    flashMode = ImageCapture.FLASH_MODE_AUTO,
                    autoFlashAEModeDisabler = AutoFlashAEModeDisablerImpl,
                    expectedAeMode = CONTROL_AE_MODE_ON,
                    expectedAfMode = CONTROL_AF_MODE_CONTINUOUS_PICTURE,
                    expectedFlashMode = FLASH_MODE_OFF,
                ),
                ModePrecedenceCase(
                    name = "PREVIEW + FLASH_SCREEN idle",
                    flashMode = ImageCapture.FLASH_MODE_SCREEN,
                    expectedAeMode = CONTROL_AE_MODE_ON,
                    expectedAfMode = CONTROL_AF_MODE_CONTINUOUS_PICTURE,
                    expectedFlashMode = FLASH_MODE_OFF,
                ),
                ModePrecedenceCase(
                    name = "PREVIEW + FLASH_ON fallback when ALWAYS_FLASH unsupported",
                    flashMode = ImageCapture.FLASH_MODE_ON,
                    supportedAeModes = intArrayOf(CONTROL_AE_MODE_OFF, CONTROL_AE_MODE_ON),
                    expectedAeMode = CONTROL_AE_MODE_ON,
                    expectedAfMode = CONTROL_AF_MODE_CONTINUOUS_PICTURE,
                    expectedFlashMode = FLASH_MODE_OFF,
                ),
                ModePrecedenceCase(
                    name = "PREVIEW + FLASH_OFF + Torch ON",
                    torchOn = true,
                    expectedAeMode = CONTROL_AE_MODE_ON,
                    expectedAfMode = CONTROL_AF_MODE_CONTINUOUS_PICTURE,
                    expectedFlashMode = FLASH_MODE_TORCH,
                ),
                ModePrecedenceCase(
                    name = "PREVIEW + FLASH_ON + Torch ON (torch overrides flash)",
                    flashMode = ImageCapture.FLASH_MODE_ON,
                    torchOn = true,
                    expectedAeMode = CONTROL_AE_MODE_ON,
                    expectedAfMode = CONTROL_AF_MODE_CONTINUOUS_PICTURE,
                    expectedFlashMode = FLASH_MODE_TORCH,
                ),
                ModePrecedenceCase(
                    name = "PREVIEW + FLASH_AUTO + Torch ON (torch overrides auto flash)",
                    flashMode = ImageCapture.FLASH_MODE_AUTO,
                    torchOn = true,
                    expectedAeMode = CONTROL_AE_MODE_ON,
                    expectedAfMode = CONTROL_AF_MODE_CONTINUOUS_PICTURE,
                    expectedFlashMode = FLASH_MODE_TORCH,
                ),
                ModePrecedenceCase(
                    name = "PREVIEW + FLASH_OFF + LLB ON",
                    lowLightBoostOn = true,
                    expectedAeMode = CONTROL_AE_MODE_ON_LOW_LIGHT_BOOST_BRIGHTNESS_PRIORITY,
                    expectedAfMode = CONTROL_AF_MODE_CONTINUOUS_PICTURE,
                    expectedFlashMode = FLASH_MODE_OFF,
                ),
                ModePrecedenceCase(
                    name = "PREVIEW + FLASH_ON + LLB ON (LLB overrides flash)",
                    flashMode = ImageCapture.FLASH_MODE_ON,
                    lowLightBoostOn = true,
                    expectedAeMode = CONTROL_AE_MODE_ON_LOW_LIGHT_BOOST_BRIGHTNESS_PRIORITY,
                    expectedAfMode = CONTROL_AF_MODE_CONTINUOUS_PICTURE,
                    expectedFlashMode = FLASH_MODE_OFF,
                ),
                ModePrecedenceCase(
                    name = "RECORD + FLASH_OFF",
                    template = CameraDevice.TEMPLATE_RECORD,
                    expectedAeMode = CONTROL_AE_MODE_ON,
                    expectedAfMode = CONTROL_AF_MODE_CONTINUOUS_VIDEO,
                    expectedFlashMode = FLASH_MODE_OFF,
                ),
                ModePrecedenceCase(
                    name = "RECORD + FLASH_ON + Torch ON",
                    template = CameraDevice.TEMPLATE_RECORD,
                    flashMode = ImageCapture.FLASH_MODE_ON,
                    torchOn = true,
                    expectedAeMode = CONTROL_AE_MODE_ON,
                    expectedAfMode = CONTROL_AF_MODE_CONTINUOUS_VIDEO,
                    expectedFlashMode = FLASH_MODE_TORCH,
                ),
                ModePrecedenceCase(
                    name = "RECORD + FLASH_ON + LLB ON",
                    template = CameraDevice.TEMPLATE_RECORD,
                    flashMode = ImageCapture.FLASH_MODE_ON,
                    lowLightBoostOn = true,
                    expectedAeMode = CONTROL_AE_MODE_ON_LOW_LIGHT_BOOST_BRIGHTNESS_PRIORITY,
                    expectedAfMode = CONTROL_AF_MODE_CONTINUOUS_VIDEO,
                    expectedFlashMode = FLASH_MODE_OFF,
                ),
                ModePrecedenceCase(
                    name = "RECORD + TemplateParamsQuirkOverride(CaptureIntentPreview)",
                    template = CameraDevice.TEMPLATE_RECORD,
                    templateParamsOverride =
                        TemplateParamsQuirkOverride(
                            Quirks(listOf(PreviewStretchWhenVideoCaptureIsBoundQuirk()))
                        ),
                    expectedAeMode = CONTROL_AE_MODE_ON,
                    expectedAfMode = CONTROL_AF_MODE_CONTINUOUS_VIDEO,
                    expectedFlashMode = FLASH_MODE_OFF,
                    expectedCaptureIntent = CONTROL_CAPTURE_INTENT_PREVIEW,
                ),
            )

        for (mode in DrainMode.entries) {
            for (case in cases) {
                val harness =
                    createHarness(
                        drainMode = mode,
                        supportedAeModes = case.supportedAeModes,
                        autoFlashAEModeDisabler = case.autoFlashAEModeDisabler,
                        templateParamsOverride = case.templateParamsOverride,
                    )
                if (case.template != CameraDevice.TEMPLATE_PREVIEW) {
                    harness.setRepeatingTemplate(case.template)
                }
                if (case.flashMode != ImageCapture.FLASH_MODE_OFF) {
                    harness.flashControl.setFlashAsync(case.flashMode)
                }
                if (case.torchOn) {
                    harness.torchControl.setTorchAsync(true)
                }
                if (case.lowLightBoostOn) {
                    harness.lowLightBoostControl.setLowLightBoostAsync(true)
                }
                harness.pumpUntilIdle()

                val settled = harness.submittedRequests.last { it.repeating }
                val label = "[${case.name} | $mode]"
                assertWithMessage("$label AE mode")
                    .that(settled[CONTROL_AE_MODE])
                    .isEqualTo(case.expectedAeMode)
                assertWithMessage("$label AF mode")
                    .that(settled[CONTROL_AF_MODE])
                    .isEqualTo(case.expectedAfMode)
                assertWithMessage("$label AWB mode")
                    .that(settled[CONTROL_AWB_MODE])
                    .isEqualTo(case.expectedAwbMode)
                assertWithMessage("$label FLASH mode")
                    .that(settled[FLASH_MODE])
                    .isEqualTo(case.expectedFlashMode)
                if (case.expectedCaptureIntent != null) {
                    assertWithMessage("$label CONTROL_CAPTURE_INTENT")
                        .that(settled[CONTROL_CAPTURE_INTENT])
                        .isEqualTo(case.expectedCaptureIntent)
                }
                harness.close()
                openHarnesses.remove(harness)
            }
        }
    }

    @androidx.annotation.OptIn(markerClass = [ExperimentalCamera2Interop::class])
    @Test
    fun camera2CameraControl_setAndClearOptions_overridesAndRestores3AModes() {
        for (mode in DrainMode.entries) {
            val harness = createHarness(drainMode = mode)
            val camera2Control = createCamera2CameraControl(harness)
            harness.flashControl.setFlashAsync(ImageCapture.FLASH_MODE_ON)
            harness.pumpUntilIdle()

            val initial = harness.submittedRequests.last { it.repeating }
            assertThat(initial[CONTROL_AE_MODE]).isEqualTo(CONTROL_AE_MODE_ON_ALWAYS_FLASH)
            assertThat(initial[CONTROL_AF_MODE]).isEqualTo(CONTROL_AF_MODE_CONTINUOUS_PICTURE)
            assertThat(initial[CONTROL_AWB_MODE]).isEqualTo(CONTROL_AWB_MODE_AUTO)
            assertThat(initial[FLASH_MODE]).isEqualTo(FLASH_MODE_OFF)

            val setFuture =
                camera2Control.setCaptureRequestOptions(
                    CaptureRequestOptions.Builder()
                        .setCaptureRequestOption(CONTROL_AE_MODE, CONTROL_AE_MODE_OFF)
                        .setCaptureRequestOption(CONTROL_AF_MODE, CONTROL_AF_MODE_OFF)
                        .setCaptureRequestOption(CONTROL_AWB_MODE, CONTROL_AWB_MODE_OFF)
                        .build()
                )
            harness.pumpUntilIdle()
            assertThat(setFuture.isDone).isTrue()
            setFuture.get()

            val overridden = harness.submittedRequests.last { it.repeating }
            assertThat(overridden[CONTROL_AE_MODE]).isEqualTo(CONTROL_AE_MODE_OFF)
            assertThat(overridden[CONTROL_AF_MODE]).isEqualTo(CONTROL_AF_MODE_OFF)
            assertThat(overridden[CONTROL_AWB_MODE]).isEqualTo(CONTROL_AWB_MODE_OFF)

            val clearFuture = camera2Control.clearCaptureRequestOptions()
            harness.pumpUntilIdle()
            assertThat(clearFuture.isDone).isTrue()
            clearFuture.get()

            val restored = harness.submittedRequests.last { it.repeating }
            assertThat(restored[CONTROL_AE_MODE]).isEqualTo(CONTROL_AE_MODE_ON_ALWAYS_FLASH)
            assertThat(restored[CONTROL_AF_MODE]).isEqualTo(CONTROL_AF_MODE_CONTINUOUS_PICTURE)
            assertThat(restored[CONTROL_AWB_MODE]).isEqualTo(CONTROL_AWB_MODE_AUTO)
            assertThat(restored[FLASH_MODE]).isEqualTo(FLASH_MODE_OFF)
        }
    }

    @androidx.annotation.OptIn(markerClass = [ExperimentalCamera2Interop::class])
    @Test
    fun camera2CameraControl_optionsPersistAcrossFullUnbindAndRebind_while3AControlsReset() {
        for (mode in DrainMode.entries) {
            val harness = createHarness(drainMode = mode)
            val camera2Control = createCamera2CameraControl(harness)
            harness.flashControl.setFlashAsync(ImageCapture.FLASH_MODE_ON)
            harness.torchControl.setTorchAsync(true)
            val setFuture =
                camera2Control.setCaptureRequestOptions(
                    CaptureRequestOptions.Builder()
                        .setCaptureRequestOption(CONTROL_AWB_MODE, CONTROL_AWB_MODE_OFF)
                        .build()
                )
            harness.pumpUntilIdle()
            assertThat(setFuture.isDone).isTrue()
            setFuture.get()

            val beforeUnbind = harness.submittedRequests.last { it.repeating }
            assertThat(beforeUnbind[CONTROL_AWB_MODE]).isEqualTo(CONTROL_AWB_MODE_OFF)
            assertThat(beforeUnbind[CONTROL_AE_MODE]).isEqualTo(CONTROL_AE_MODE_ON)
            assertThat(beforeUnbind[FLASH_MODE]).isEqualTo(FLASH_MODE_TORCH)

            // Full unbind resets Torch/Flash/State3A but preserves Camera2CameraControl options.
            harness.detachAndResetAllControls()
            harness.submittedRequests.clear()
            harness.attachNewSession()

            val afterRebind = harness.submittedRequests.last { it.repeating }
            assertThat(afterRebind[CONTROL_AWB_MODE]).isEqualTo(CONTROL_AWB_MODE_OFF)
            assertThat(afterRebind[CONTROL_AE_MODE]).isEqualTo(CONTROL_AE_MODE_ON)
            assertThat(afterRebind[FLASH_MODE]).isEqualTo(FLASH_MODE_OFF)
        }
    }

    @Test
    fun stillCaptureImplementationOptions_overrideRepeating3AWithoutPollutingRepeatingStream() {
        for (mode in DrainMode.entries) {
            val harness = createHarness(drainMode = mode)
            harness.pumpUntilIdle()
            harness.submittedRequests.clear()

            val stillConfig =
                CaptureConfig.Builder()
                    .apply {
                        addSurface(harness.surface)
                        addImplementationOption(
                            CONTROL_AWB_MODE.createCaptureRequestOption(),
                            CONTROL_AWB_MODE_OFF,
                        )
                    }
                    .build()
            val deferreds =
                harness.requestControl.issueSingleCaptureAsync(
                    captureSequence = listOf(stillConfig),
                    captureMode = ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY,
                    flashType = ImageCapture.FLASH_TYPE_ONE_SHOT_FLASH,
                    flashMode = ImageCapture.FLASH_MODE_OFF,
                )
            harness.pumpUntilIdle(maxFrames = 16)
            assertThat(deferreds.all { it.isCompleted }).isTrue()
            assertThat(deferreds.mapNotNull { it.getCompletionExceptionOrNull() }).isEmpty()

            val stillRequest =
                harness.submittedRequests.single {
                    !it.repeating && it.template.value == CameraDevice.TEMPLATE_STILL_CAPTURE
                }
            assertThat(stillRequest[CONTROL_AWB_MODE]).isEqualTo(CONTROL_AWB_MODE_OFF)

            // Trigger a real repeating 3A update (AE changes ON -> ON_ALWAYS_FLASH) and confirm
            // repeating AWB remains AUTO without pollution from the still capture override.
            harness.submittedRequests.clear()
            harness.flashControl.setFlashAsync(ImageCapture.FLASH_MODE_ON)
            harness.pumpUntilIdle()
            val updatedRepeating = harness.submittedRequests.last { it.repeating }
            assertThat(updatedRepeating[CONTROL_AE_MODE]).isEqualTo(CONTROL_AE_MODE_ON_ALWAYS_FLASH)
            assertThat(updatedRepeating[CONTROL_AWB_MODE]).isEqualTo(CONTROL_AWB_MODE_AUTO)
        }
    }

    @Test
    fun focusMetering_afOnlyImmediate_locksFocusAndLeavesNoStickyAfTrigger() {
        for (mode in DrainMode.entries) {
            val harness = createHarness(drainMode = mode)
            val focusControl = createFocusMeteringControl(harness)
            val point = SurfaceOrientedMeteringPointFactory(1f, 1f).createPoint(0.5f, 0.5f)
            val action = FocusMeteringAction.Builder(point, FLAG_AF).disableAutoCancel().build()
            harness.submittedRequests.clear()

            val future = focusControl.startFocusAndMetering(action)
            harness.pumpUntilIdle(maxFrames = 16)

            assertThat(future.isDone).isTrue()
            assertThat(future.get().isFocusSuccessful).isTrue()
            assertThat(
                    harness.submittedRequests.count {
                        !it.repeating && it[CONTROL_AF_TRIGGER] == CONTROL_AF_TRIGGER_START
                    }
                )
                .isEqualTo(1)
            assertThat(
                    harness.submittedRequests
                        .filter { it.repeating }
                        .none { it[CONTROL_AF_TRIGGER] == CONTROL_AF_TRIGGER_START }
                )
                .isTrue()
            assertThat(harness.submittedRequests.last { it.repeating }[CONTROL_AF_MODE])
                .isEqualTo(CONTROL_AF_MODE_AUTO)

            // Trigger a real repeating 3A update (AE changes ON -> ON_ALWAYS_FLASH) and confirm
            // repeating requests retain AF_MODE_AUTO without any sticky AF trigger.
            harness.submittedRequests.clear()
            harness.flashControl.setFlashAsync(ImageCapture.FLASH_MODE_ON)
            harness.pumpUntilIdle()
            val postFocusRepeating = harness.submittedRequests.filter { it.repeating }
            assertThat(postFocusRepeating).isNotEmpty()
            assertThat(
                    postFocusRepeating.none { it[CONTROL_AF_TRIGGER] == CONTROL_AF_TRIGGER_START }
                )
                .isTrue()
            assertThat(postFocusRepeating.last()[CONTROL_AE_MODE])
                .isEqualTo(CONTROL_AE_MODE_ON_ALWAYS_FLASH)
            assertThat(postFocusRepeating.last()[CONTROL_AF_MODE]).isEqualTo(CONTROL_AF_MODE_AUTO)
            harness.close()
            openHarnesses.remove(harness)
        }
    }

    @Test
    fun focusMetering_afAeAwbAfterNewScan_locksAll3AWithoutSpuriousAfCancel() {
        for (mode in DrainMode.entries) {
            val harness = createHarness(drainMode = mode)
            val focusControl = createFocusMeteringControl(harness)
            val factory = SurfaceOrientedMeteringPointFactory(1f, 1f)
            val action =
                FocusMeteringAction.Builder(factory.createPoint(0.5f, 0.5f, 0.2f), FLAG_AF)
                    .addPoint(factory.createPoint(0.25f, 0.25f, 0.2f), FLAG_AE)
                    .addPoint(factory.createPoint(0.75f, 0.75f, 0.2f), FLAG_AWB)
                    .setLockingMode(FLAG_AF or FLAG_AE or FLAG_AWB)
                    .disableAutoCancel()
                    .build()
            harness.submittedRequests.clear()

            val future = focusControl.startFocusAndMetering(action)
            harness.pumpUntilIdle(maxFrames = 20)

            assertThat(future.isDone).isTrue()
            assertThat(future.get().isFocusSuccessful).isTrue()
            assertThat(
                    harness.submittedRequests.count {
                        !it.repeating && it[CONTROL_AF_TRIGGER] == CONTROL_AF_TRIGGER_START
                    }
                )
                .isEqualTo(1)
            assertWithMessage("[$mode] Spurious AF_TRIGGER_CANCEL emitted during lock3A")
                .that(
                    harness.submittedRequests.none {
                        it[CONTROL_AF_TRIGGER] == CONTROL_AF_TRIGGER_CANCEL
                    }
                )
                .isTrue()

            val settled = harness.submittedRequests.last { it.repeating }
            assertThat(settled[CONTROL_AF_MODE]).isEqualTo(CONTROL_AF_MODE_AUTO)
            assertThat(settled[CONTROL_AE_LOCK]).isTrue()
            assertThat(settled[CONTROL_AWB_LOCK]).isTrue()
            assertSingleMeteringRegion(settled, CONTROL_AF_REGIONS, Rect(1600, 1200, 2400, 1800))
            assertSingleMeteringRegion(settled, CONTROL_AE_REGIONS, Rect(600, 450, 1400, 1050))
            assertSingleMeteringRegion(settled, CONTROL_AWB_REGIONS, Rect(2600, 1950, 3400, 2550))
            harness.close()
            openHarnesses.remove(harness)
        }
    }

    @Test
    fun focusMetering_aeAwbRegionsOnlyWithoutLock_updatesRegionsWithoutChangingAfModeOrTrigger() {
        for (mode in DrainMode.entries) {
            val harness = createHarness(drainMode = mode)
            val focusControl = createFocusMeteringControl(harness)
            val factory = SurfaceOrientedMeteringPointFactory(1f, 1f)
            // Default lockingMode is FLAG_AF; with only AE/AWB points, no 3A lock is acquired and
            // FocusMeteringControl routes through update3aRegions.
            val action =
                FocusMeteringAction.Builder(factory.createPoint(0.25f, 0.25f, 0.2f), FLAG_AE)
                    .addPoint(factory.createPoint(0.75f, 0.75f, 0.2f), FLAG_AWB)
                    .disableAutoCancel()
                    .build()
            harness.submittedRequests.clear()

            val future = focusControl.startFocusAndMetering(action)
            harness.pumpUntilIdle(maxFrames = 16)

            assertThat(future.isDone).isTrue()
            assertThat(future.get().isFocusSuccessful).isFalse()
            assertThat(
                    harness.submittedRequests.none {
                        it[CONTROL_AF_TRIGGER] == CONTROL_AF_TRIGGER_START
                    }
                )
                .isTrue()

            val settled = harness.submittedRequests.last { it.repeating }
            assertThat(settled[CONTROL_AF_MODE]).isEqualTo(CONTROL_AF_MODE_CONTINUOUS_PICTURE)
            assertSingleMeteringRegion(settled, CONTROL_AE_REGIONS, Rect(600, 450, 1400, 1050))
            assertSingleMeteringRegion(settled, CONTROL_AWB_REGIONS, Rect(2600, 1950, 3400, 2550))
            assertDefaultMeteringRegion(settled, CONTROL_AF_REGIONS)
        }
    }

    @Test
    fun focusMetering_cancelFocusAndMetering_unlocks3AResetsRegionsAndRestoresTemplateAfMode() {
        val templates =
            listOf(
                CameraDevice.TEMPLATE_PREVIEW to CONTROL_AF_MODE_CONTINUOUS_PICTURE,
                CameraDevice.TEMPLATE_RECORD to CONTROL_AF_MODE_CONTINUOUS_VIDEO,
            )
        for (mode in DrainMode.entries) {
            for ((template, expectedRestoredAfMode) in templates) {
                val harness = createHarness(drainMode = mode)
                if (template != CameraDevice.TEMPLATE_PREVIEW) {
                    harness.setRepeatingTemplate(template)
                }
                val focusControl = createFocusMeteringControl(harness)
                val point = SurfaceOrientedMeteringPointFactory(1f, 1f).createPoint(0.5f, 0.5f)
                val action =
                    FocusMeteringAction.Builder(point, FLAG_AF or FLAG_AE or FLAG_AWB)
                        .setLockingMode(FLAG_AF or FLAG_AE or FLAG_AWB)
                        .disableAutoCancel()
                        .build()

                val focusFuture = focusControl.startFocusAndMetering(action)
                harness.pumpUntilIdle(maxFrames = 20)
                assertThat(focusFuture.isDone).isTrue()
                assertThat(focusFuture.get().isFocusSuccessful).isTrue()
                harness.submittedRequests.clear()

                val cancelDeferred = focusControl.cancelFocusAndMeteringAsync()
                harness.pumpUntilIdle(maxFrames = 16)

                assertThat(cancelDeferred.isCompleted).isTrue()
                assertThat(cancelDeferred.getCompletionExceptionOrNull()).isNull()
                assertThat(
                        harness.submittedRequests.any {
                            !it.repeating && it[CONTROL_AF_TRIGGER] == CONTROL_AF_TRIGGER_CANCEL
                        }
                    )
                    .isTrue()

                val settled = harness.submittedRequests.last { it.repeating }
                assertThat(settled[CONTROL_AF_MODE]).isEqualTo(expectedRestoredAfMode)
                assertThat(settled[CONTROL_AE_LOCK]).isNotEqualTo(true)
                assertThat(settled[CONTROL_AWB_LOCK]).isNotEqualTo(true)
                assertDefaultMeteringRegion(settled, CONTROL_AE_REGIONS)
                assertDefaultMeteringRegion(settled, CONTROL_AF_REGIONS)
                assertDefaultMeteringRegion(settled, CONTROL_AWB_REGIONS)
            }
        }
    }

    @Test
    fun focusMetering_autoCancelTimer_cancelsLockAndRestoresContinuousAf() {
        for (mode in DrainMode.entries) {
            val harness = createHarness(drainMode = mode)
            val focusControl = createFocusMeteringControl(harness)
            val point = SurfaceOrientedMeteringPointFactory(1f, 1f).createPoint(0.5f, 0.5f)
            val action =
                FocusMeteringAction.Builder(point, FLAG_AF or FLAG_AE or FLAG_AWB)
                    .setLockingMode(FLAG_AF or FLAG_AE or FLAG_AWB)
                    .setAutoCancelDuration(2, TimeUnit.SECONDS)
                    .build()

            val focusFuture = focusControl.startFocusAndMetering(action)
            harness.pumpUntilIdle(maxFrames = 20)
            assertThat(focusFuture.isDone).isTrue()
            assertThat(focusFuture.get().isFocusSuccessful).isTrue()
            assertThat(harness.submittedRequests.last { it.repeating }[CONTROL_AF_MODE])
                .isEqualTo(CONTROL_AF_MODE_AUTO)

            harness.submittedRequests.clear()
            harness.advanceControlTimeBy(2_000L)
            harness.pumpUntilIdle(maxFrames = 16)

            assertThat(
                    harness.submittedRequests.any {
                        !it.repeating && it[CONTROL_AF_TRIGGER] == CONTROL_AF_TRIGGER_CANCEL
                    }
                )
                .isTrue()
            val settled = harness.submittedRequests.last { it.repeating }
            assertThat(settled[CONTROL_AF_MODE]).isEqualTo(CONTROL_AF_MODE_CONTINUOUS_PICTURE)
            assertThat(settled[CONTROL_AE_LOCK]).isNotEqualTo(true)
            assertThat(settled[CONTROL_AWB_LOCK]).isNotEqualTo(true)
            assertDefaultMeteringRegion(settled, CONTROL_AE_REGIONS)
            assertDefaultMeteringRegion(settled, CONTROL_AF_REGIONS)
            assertDefaultMeteringRegion(settled, CONTROL_AWB_REGIONS)
            harness.close()
            openHarnesses.remove(harness)
        }
    }

    @Test
    fun focusMetering_unsupportedRegions_failsWithIllegalArgumentException() {
        val harness =
            createHarness(
                drainMode = DrainMode.STEP_AFTER_CALL,
                maxAeRegions = 0,
                maxAfRegions = 0,
                maxAwbRegions = 0,
            )
        val focusControl = createFocusMeteringControl(harness)
        val point = SurfaceOrientedMeteringPointFactory(1f, 1f).createPoint(0.5f, 0.5f)
        val action = FocusMeteringAction.Builder(point).disableAutoCancel().build()
        harness.submittedRequests.clear()

        val future = focusControl.startFocusAndMetering(action)
        harness.drainSchedulers()

        assertThat(future.isDone).isTrue()
        val exception = runCatching { future.get() }.exceptionOrNull()
        assertThat(exception).isInstanceOf(ExecutionException::class.java)
        assertThat(exception?.cause).isInstanceOf(IllegalArgumentException::class.java)
        assertThat(
                harness.submittedRequests.none {
                    it[CONTROL_AF_TRIGGER] == CONTROL_AF_TRIGGER_START
                }
            )
            .isTrue()
    }

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.S)
    fun maxResolutionStillCapture_afterFocusLock_rescalesActive3ARegionsAndResetsAfterCancel() {
        val maxResStreamConfig =
            CameraStream.Config.create(
                size = Size(8000, 6000),
                format = StreamFormat.JPEG,
                sensorPixelModes = listOf(OutputStream.SensorPixelMode.MAXIMUM_RESOLUTION),
            )
        val harness =
            createHarness(
                drainMode = DrainMode.STEP_AFTER_CALL,
                additionalStreamConfigs = listOf(maxResStreamConfig),
                activeArraySize = Rect(0, 0, 4000, 3000),
                maxResActiveArraySize = Rect(0, 0, 8000, 6000),
            )
        val maxResSurface = harness.additionalSurfaces.getValue(maxResStreamConfig)
        val focusControl = createFocusMeteringControl(harness)
        val factory = SurfaceOrientedMeteringPointFactory(1f, 1f)
        val action =
            FocusMeteringAction.Builder(factory.createPoint(0.5f, 0.5f, 0.2f), FLAG_AF)
                .addPoint(factory.createPoint(0.25f, 0.25f, 0.2f), FLAG_AE)
                .addPoint(factory.createPoint(0.75f, 0.75f, 0.2f), FLAG_AWB)
                .setLockingMode(FLAG_AF or FLAG_AE or FLAG_AWB)
                .disableAutoCancel()
                .build()

        val focusFuture = focusControl.startFocusAndMetering(action)
        harness.pumpUntilIdle(maxFrames = 20)
        assertThat(focusFuture.isDone).isTrue()
        assertThat(focusFuture.get().isFocusSuccessful).isTrue()

        val activeRepeating = harness.submittedRequests.last { it.repeating }
        assertSingleMeteringRegion(
            activeRepeating,
            CONTROL_AF_REGIONS,
            Rect(1600, 1200, 2400, 1800),
        )
        assertSingleMeteringRegion(activeRepeating, CONTROL_AE_REGIONS, Rect(600, 450, 1400, 1050))
        assertSingleMeteringRegion(
            activeRepeating,
            CONTROL_AWB_REGIONS,
            Rect(2600, 1950, 3400, 2550),
        )

        harness.submittedRequests.clear()
        val captureDeferreds =
            harness.requestControl.issueSingleCaptureAsync(
                captureSequence =
                    listOf(harness.singleCaptureConfig(targetSurface = maxResSurface)),
                captureMode = ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY,
                flashType = ImageCapture.FLASH_TYPE_ONE_SHOT_FLASH,
                flashMode = ImageCapture.FLASH_MODE_OFF,
            )
        harness.pumpUntilIdle(maxFrames = 16)
        assertThat(captureDeferreds.all { it.isCompleted }).isTrue()
        assertThat(captureDeferreds.mapNotNull { it.getCompletionExceptionOrNull() }).isEmpty()

        val maxResStill =
            harness.submittedRequests.single {
                !it.repeating && it[SENSOR_PIXEL_MODE] == SENSOR_PIXEL_MODE_MAXIMUM_RESOLUTION
            }
        assertSingleMeteringRegion(maxResStill, CONTROL_AF_REGIONS, Rect(3200, 2400, 4800, 3600))
        assertSingleMeteringRegion(maxResStill, CONTROL_AE_REGIONS, Rect(1200, 900, 2800, 2100))
        assertSingleMeteringRegion(maxResStill, CONTROL_AWB_REGIONS, Rect(5200, 3900, 6800, 5100))

        // Cancel focus/metering and verify a subsequent max-res still capture uses reset regions.
        val cancelDeferred = focusControl.cancelFocusAndMeteringAsync()
        harness.pumpUntilIdle(maxFrames = 16)
        assertThat(cancelDeferred.isCompleted).isTrue()
        assertThat(cancelDeferred.getCompletionExceptionOrNull()).isNull()

        harness.submittedRequests.clear()
        val resetCaptureDeferreds =
            harness.requestControl.issueSingleCaptureAsync(
                captureSequence =
                    listOf(harness.singleCaptureConfig(targetSurface = maxResSurface)),
                captureMode = ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY,
                flashType = ImageCapture.FLASH_TYPE_ONE_SHOT_FLASH,
                flashMode = ImageCapture.FLASH_MODE_OFF,
            )
        harness.pumpUntilIdle(maxFrames = 16)
        assertThat(resetCaptureDeferreds.all { it.isCompleted }).isTrue()
        assertThat(resetCaptureDeferreds.mapNotNull { it.getCompletionExceptionOrNull() }).isEmpty()

        val resetStill =
            harness.submittedRequests.single {
                !it.repeating && it[SENSOR_PIXEL_MODE] == SENSOR_PIXEL_MODE_MAXIMUM_RESOLUTION
            }
        assertDefaultMeteringRegion(resetStill, CONTROL_AE_REGIONS)
        assertDefaultMeteringRegion(resetStill, CONTROL_AF_REGIONS)
        assertDefaultMeteringRegion(resetStill, CONTROL_AWB_REGIONS)
    }

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.S)
    fun maxResolutionStillCapture_afterRegionsOnlyUpdate_rescalesActiveAeAwbRegions() {
        val maxResStreamConfig =
            CameraStream.Config.create(
                size = Size(8000, 6000),
                format = StreamFormat.JPEG,
                sensorPixelModes = listOf(OutputStream.SensorPixelMode.MAXIMUM_RESOLUTION),
            )
        val harness =
            createHarness(
                drainMode = DrainMode.STEP_AFTER_CALL,
                additionalStreamConfigs = listOf(maxResStreamConfig),
                activeArraySize = Rect(0, 0, 4000, 3000),
                maxResActiveArraySize = Rect(0, 0, 8000, 6000),
            )
        val maxResSurface = harness.additionalSurfaces.getValue(maxResStreamConfig)
        val focusControl = createFocusMeteringControl(harness)
        val factory = SurfaceOrientedMeteringPointFactory(1f, 1f)
        val action =
            FocusMeteringAction.Builder(factory.createPoint(0.25f, 0.25f, 0.2f), FLAG_AE)
                .addPoint(factory.createPoint(0.75f, 0.75f, 0.2f), FLAG_AWB)
                .disableAutoCancel()
                .build()

        val focusFuture = focusControl.startFocusAndMetering(action)
        harness.pumpUntilIdle(maxFrames = 16)
        assertThat(focusFuture.isDone).isTrue()
        assertThat(focusFuture.get().isFocusSuccessful).isFalse()

        val activeRepeating = harness.submittedRequests.last { it.repeating }
        assertSingleMeteringRegion(activeRepeating, CONTROL_AE_REGIONS, Rect(600, 450, 1400, 1050))
        assertSingleMeteringRegion(
            activeRepeating,
            CONTROL_AWB_REGIONS,
            Rect(2600, 1950, 3400, 2550),
        )

        harness.submittedRequests.clear()
        val captureDeferreds =
            harness.requestControl.issueSingleCaptureAsync(
                captureSequence =
                    listOf(harness.singleCaptureConfig(targetSurface = maxResSurface)),
                captureMode = ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY,
                flashType = ImageCapture.FLASH_TYPE_ONE_SHOT_FLASH,
                flashMode = ImageCapture.FLASH_MODE_OFF,
            )
        harness.pumpUntilIdle(maxFrames = 16)
        assertThat(captureDeferreds.all { it.isCompleted }).isTrue()
        assertThat(captureDeferreds.mapNotNull { it.getCompletionExceptionOrNull() }).isEmpty()

        val maxResStill =
            harness.submittedRequests.single {
                !it.repeating && it[SENSOR_PIXEL_MODE] == SENSOR_PIXEL_MODE_MAXIMUM_RESOLUTION
            }
        assertSingleMeteringRegion(maxResStill, CONTROL_AE_REGIONS, Rect(1200, 900, 2800, 2100))
        assertSingleMeteringRegion(maxResStill, CONTROL_AWB_REGIONS, Rect(5200, 3900, 6800, 5100))
        assertDefaultMeteringRegion(maxResStill, CONTROL_AF_REGIONS)
    }

    @Test
    fun torchEnable_doesNotCompleteBeforeMatchingFrameAndCompletesOnceDelivered() {
        for (mode in DrainMode.entries) {
            val harness = createHarness(drainMode = mode)
            val onDeferred = harness.torchControl.setTorchAsync(true)
            harness.drainSchedulers()
            assertThat(onDeferred.isCompleted).isFalse()

            harness.pumpUntilIdle()
            assertThat(onDeferred.isCompleted).isTrue()
            assertThat(onDeferred.getCompletionExceptionOrNull()).isNull()
            assertThat(harness.submittedRequests.last { it.repeating }[FLASH_MODE])
                .isEqualTo(FLASH_MODE_TORCH)
        }
    }

    @Test
    fun torchToggle_stalePreToggleFrameDoesNotPrematurelyCompleteNewToggle() {
        for (mode in DrainMode.entries) {
            val harness = createHarness(drainMode = mode)

            // Capture an in-flight pre-toggle repeating frame (FLASH_MODE_OFF) before enabling
            // torch, then complete that stale frame after setTorchAsync(true).
            val staleOffFrame = harness.simulator.simulateNextFrame()
            val onDeferred = harness.torchControl.setTorchAsync(true)
            harness.drainSchedulers()

            staleOffFrame.simulateTotalCaptureResult(emptyMap())
            staleOffFrame.simulateComplete(emptyMap())
            harness.drainSchedulers()
            assertThat(onDeferred.isCompleted).isFalse()

            harness.pumpUntilIdle()
            assertThat(onDeferred.isCompleted).isTrue()
            assertThat(onDeferred.getCompletionExceptionOrNull()).isNull()

            // Same-mode stale frame: an in-flight TORCH frame from before an OFF -> ON sequence
            // must not satisfy the newer setTorchAsync(true) request (enforces request-number
            // monotonicity even when CaptureResult.FLASH_MODE already equals TORCH).
            val staleOnForReEnable = harness.simulator.simulateNextFrame()
            harness.torchControl.setTorchAsync(false)
            val reEnableOnDeferred = harness.torchControl.setTorchAsync(true)
            harness.drainSchedulers()

            staleOnForReEnable.simulateTotalCaptureResult(emptyMap())
            staleOnForReEnable.simulateComplete(emptyMap())
            harness.drainSchedulers()
            assertThat(reEnableOnDeferred.isCompleted).isFalse()

            harness.pumpUntilIdle()
            assertThat(reEnableOnDeferred.isCompleted).isTrue()
            assertThat(reEnableOnDeferred.getCompletionExceptionOrNull()).isNull()

            // Repeat in reverse: an in-flight TORCH frame must not prematurely complete torch OFF.
            val staleOnFrame = harness.simulator.simulateNextFrame()
            val offDeferred = harness.torchControl.setTorchAsync(false)
            harness.drainSchedulers()

            staleOnFrame.simulateTotalCaptureResult(emptyMap())
            staleOnFrame.simulateComplete(emptyMap())
            harness.drainSchedulers()
            assertThat(offDeferred.isCompleted).isFalse()

            harness.pumpUntilIdle()
            assertThat(offDeferred.isCompleted).isTrue()
            assertThat(offDeferred.getCompletionExceptionOrNull()).isNull()
            assertThat(harness.submittedRequests.last { it.repeating }[FLASH_MODE])
                .isEqualTo(FLASH_MODE_OFF)
            harness.close()
            openHarnesses.remove(harness)
        }
    }

    @Test
    fun torchEnable_stalledHal_completesWithinBoundedTimeoutWithoutHanging() {
        // Lock the user-visible latency bound: 3s 3A timeout + 500ms buffer + 1s margin.
        val boundedTimeoutMs = 4_500L
        for (mode in DrainMode.entries) {
            val harness = createHarness(drainMode = mode)

            val onDeferred = harness.torchControl.setTorchAsync(true)
            harness.drainSchedulers()
            assertThat(onDeferred.isCompleted).isFalse()

            harness.advanceControlTimeBy(boundedTimeoutMs)
            assertThat(onDeferred.isCompleted).isTrue()
            assertThat(onDeferred.getCompletionExceptionOrNull()).isNull()

            val offDeferred = harness.torchControl.setTorchAsync(false)
            harness.drainSchedulers()
            assertThat(offDeferred.isCompleted).isFalse()

            harness.advanceControlTimeBy(boundedTimeoutMs)
            assertThat(offDeferred.isCompleted).isTrue()
            assertThat(offDeferred.getCompletionExceptionOrNull()).isNull()
            harness.close()
            openHarnesses.remove(harness)
        }
    }

    private fun RequestMetadata.meteringRegions(
        key: CaptureRequest.Key<Array<MeteringRectangle>>
    ): List<MeteringRectangle> = checkNotNull(this[key]) { "Missing $key" }.toList()

    private fun assertSingleMeteringRegion(
        request: RequestMetadata,
        key: CaptureRequest.Key<Array<MeteringRectangle>>,
        expectedRect: Rect,
        expectedWeight: Int = FocusMeteringControl.METERING_WEIGHT_DEFAULT,
    ) {
        val regions = request.meteringRegions(key)
        assertThat(regions).hasSize(1)
        assertThat(regions[0].rect).isEqualTo(expectedRect)
        assertThat(regions[0].meteringWeight).isEqualTo(expectedWeight)
    }

    private fun assertDefaultMeteringRegion(
        request: RequestMetadata,
        key: CaptureRequest.Key<Array<MeteringRectangle>>,
    ) {
        assertSingleMeteringRegion(request, key, Rect(0, 0, 0, 0), expectedWeight = 0)
    }
}
