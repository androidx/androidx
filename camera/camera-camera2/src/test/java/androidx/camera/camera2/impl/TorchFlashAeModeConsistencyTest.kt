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

import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCharacteristics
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
import android.hardware.camera2.CaptureResult
import android.os.Build
import android.util.Size
import android.view.Surface
import androidx.camera.camera2.adapter.CameraSessionLifecycleAdapter
import androidx.camera.camera2.adapter.CameraStateAdapter
import androidx.camera.camera2.adapter.CaptureConfigAdapter
import androidx.camera.camera2.adapter.GraphStateToCameraStateAdapter
import androidx.camera.camera2.adapter.RobolectricCameraPipeTestRunner
import androidx.camera.camera2.adapter.ZslControlNoOpImpl
import androidx.camera.camera2.compat.workaround.NoOpAutoFlashAEModeDisabler
import androidx.camera.camera2.compat.workaround.NoOpTemplateParamsOverride
import androidx.camera.camera2.compat.workaround.NotUseFlashModeTorchFor3aUpdate
import androidx.camera.camera2.compat.workaround.NotUseTorchAsFlash
import androidx.camera.camera2.compat.workaround.UseFlashModeTorchFor3aUpdate
import androidx.camera.camera2.compat.workaround.UseFlashModeTorchFor3aUpdateImpl
import androidx.camera.camera2.config.UseCaseCameraContext
import androidx.camera.camera2.pipe.AeMode
import androidx.camera.camera2.pipe.AfMode
import androidx.camera.camera2.pipe.AwbMode
import androidx.camera.camera2.pipe.CameraGraph
import androidx.camera.camera2.pipe.CameraStream
import androidx.camera.camera2.pipe.ControlMode
import androidx.camera.camera2.pipe.FlashMode
import androidx.camera.camera2.pipe.Request
import androidx.camera.camera2.pipe.RequestMetadata
import androidx.camera.camera2.pipe.RequestTemplate
import androidx.camera.camera2.pipe.Result3A
import androidx.camera.camera2.pipe.StreamFormat
import androidx.camera.camera2.pipe.testing.CameraGraphSimulator
import androidx.camera.camera2.pipe.testing.FakeCameraMetadata
import androidx.camera.camera2.pipe.testing.HighEndDeviceTemplate
import androidx.camera.camera2.testing.FakeCameraProperties
import androidx.camera.camera2.testing.FakeUseCaseSurfaceManager
import androidx.camera.core.CameraControl
import androidx.camera.core.ImageCapture
import androidx.camera.core.impl.CaptureConfig
import androidx.camera.core.impl.Config.OptionPriority
import androidx.camera.core.impl.ImmediateSurface
import androidx.camera.core.impl.SessionConfig
import androidx.camera.testing.impl.fakes.FakeUseCase
import androidx.camera.testing.impl.mocks.MockScreenFlash
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.async
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.internal.DoNotInstrument

/**
 * Deterministic tests verifying `(CONTROL_AE_MODE, FLASH_MODE)` consistency across the real
 * CameraPipe [CameraGraphSimulator] (`GraphLoop` + `Controller3A` + `REQUEST_3A_KEYS` filtering)
 * and real CameraX controls (`State3AControl`, `TorchControl`, `FlashControl`,
 * `LowLightBoostControl`, `UseCaseCameraState`, `UseCaseCameraRequestControlImpl`,
 * `CapturePipelineImpl`).
 *
 * Uses two independent `TestScope` schedulers so every scenario is tested under both:
 * - [DrainMode.STEP_AFTER_CALL]: drains `GraphLoop` after every `CameraGraph.Session` call (catches
 *   post-capture / torch-off ordering races).
 * - [DrainMode.BATCH_AT_END]: queues all control commands before draining `GraphLoop` (catches
 *   `GraphLoop` `Parameters`-over-`Repeat` overtaking on torch-on).
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricCameraPipeTestRunner::class)
@DoNotInstrument
@Config(sdk = [Config.TARGET_SDK])
class TorchFlashAeModeConsistencyTest {

    private enum class DrainMode {
        STEP_AFTER_CALL,
        BATCH_AT_END,
    }

    private enum class ControlAttachOrder {
        STATE3A_FIRST,
        FLASH_FIRST,
        TORCH_FIRST,
    }

    private data class RecordedSubmission(
        val isRepeating: Boolean,
        val template: Int,
        val aeMode: Int?,
        val flashMode: Int?,
        val flashStrength: Int?,
    ) {
        val isConflict: Boolean
            get() =
                flashMode == FLASH_MODE_TORCH &&
                    aeMode != null &&
                    aeMode != CONTROL_AE_MODE_ON &&
                    aeMode != CONTROL_AE_MODE_OFF
    }

    private val openSimulators = mutableListOf<CameraGraphSimulator>()
    private val openSurfaces = mutableListOf<ImmediateSurface>()
    private val openRawSurfaces = mutableListOf<Surface>()
    private val openTextures = mutableListOf<SurfaceTexture>()

    @After
    fun tearDown() {
        openSimulators.forEach { it.close() }
        openSimulators.clear()
        openSurfaces.forEach { it.close() }
        openSurfaces.clear()
        openRawSurfaces.forEach { it.release() }
        openRawSurfaces.clear()
        openTextures.forEach { it.release() }
        openTextures.clear()
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
    }

    private inner class TestHarness(
        val drainMode: DrainMode,
        hasFlashUnit: Boolean = true,
        supportsLowLightBoost: Boolean = true,
        supportsExternalFlash: Boolean = true,
        supportsTorchStrength: Boolean = false,
        useFlashModeTorchFor3aUpdate: UseFlashModeTorchFor3aUpdate =
            NotUseFlashModeTorchFor3aUpdate,
    ) {
        val controlScope = TestScope()
        val controlDispatcher = StandardTestDispatcher(controlScope.testScheduler)
        val graphScope = TestScope()
        val threads =
            UseCaseThreads(controlScope, controlDispatcher.asExecutor(), controlDispatcher)

        val submissions = CopyOnWriteArrayList<RecordedSubmission>()
        val startedRequests = HashMap<Long, RequestMetadata>()
        val comboRequestListener = ComboRequestListener()
        val videoUsageControl = VideoUsageControl()

        val metadata =
            createCameraMetadata(
                hasFlashUnit = hasFlashUnit,
                supportsLowLightBoost = supportsLowLightBoost,
                supportsExternalFlash = supportsExternalFlash,
                supportsTorchStrength = supportsTorchStrength,
            )
        val cameraProperties = FakeCameraProperties(metadata)

        val state3AControl = State3AControl(cameraProperties, NoOpAutoFlashAEModeDisabler, threads)
        val torchControl = TorchControl(cameraProperties, state3AControl, threads)
        val flashControl =
            FlashControl(
                cameraProperties,
                state3AControl,
                threads,
                torchControl,
                useFlashModeTorchFor3aUpdate,
            )
        val lowLightBoostControl =
            LowLightBoostControl(metadata, state3AControl, threads, comboRequestListener)

        lateinit var simulator: CameraGraphSimulator
        lateinit var surface: ImmediateSurface
        lateinit var useCaseCameraContext: UseCaseCameraContext
        lateinit var useCaseCameraState: UseCaseCameraState
        lateinit var capturePipeline: CapturePipelineImpl
        lateinit var requestControl: UseCaseCameraRequestControlImpl

        init {
            attachNewSession()
        }

        fun attachNewSession(
            controlAttachOrder: ControlAttachOrder = ControlAttachOrder.STATE3A_FIRST
        ) {
            if (::requestControl.isInitialized) {
                requestControl.close()
            }
            val streamConfig =
                CameraStream.Config.create(
                    size = Size(640, 480),
                    format = StreamFormat.PRIVATE,
                )
            val recordingListener =
                object : Request.Listener {
                    override fun onRequestSequenceCreated(requestMetadata: RequestMetadata) {
                        val strength =
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                                requestMetadata[CaptureRequest.FLASH_STRENGTH_LEVEL]
                            } else {
                                null
                            }
                        submissions.add(
                            RecordedSubmission(
                                isRepeating = requestMetadata.repeating,
                                template = requestMetadata.template.value,
                                aeMode = requestMetadata[CONTROL_AE_MODE],
                                flashMode = requestMetadata[FLASH_MODE],
                                flashStrength = strength,
                            )
                        )
                    }

                    override fun onStarted(
                        requestMetadata: RequestMetadata,
                        frameNumber: androidx.camera.common.CameraFrameNumber,
                        timestamp: androidx.camera.camera2.pipe.CameraTimestamp,
                    ) {
                        startedRequests[frameNumber.value] = requestMetadata
                    }
                }
            val graphConfig =
                CameraGraph.Config(
                    camera = metadata.camera,
                    streams = listOf(streamConfig),
                    defaultListeners = listOf(recordingListener, comboRequestListener),
                )
            val newSimulator =
                CameraGraphSimulator.create(
                    testScope = graphScope,
                    testContext = ApplicationProvider.getApplicationContext(),
                    cameraMetadata = metadata,
                    graphConfig = graphConfig,
                )
            openSimulators.add(newSimulator)
            newSimulator.start()
            newSimulator.initializeSurfaces()
            newSimulator.simulateCameraStarted()
            graphScope.testScheduler.runCurrent()

            val streamId = requireNotNull(newSimulator.streams[streamConfig]).id
            val texture = SurfaceTexture(0).apply { setDefaultBufferSize(640, 480) }
            openTextures.add(texture)
            val rawSurface = Surface(texture)
            openRawSurfaces.add(rawSurface)
            val deferrableSurface = ImmediateSurface(rawSurface)
            openSurfaces.add(deferrableSurface)

            val wrappedGraph: CameraGraph =
                if (drainMode == DrainMode.STEP_AFTER_CALL) {
                    StepDrainingCameraGraph(newSimulator) { graphScope.testScheduler.runCurrent() }
                } else {
                    newSimulator
                }

            val cameraStateAdapter = CameraStateAdapter(CameraSessionLifecycleAdapter())
            val context =
                UseCaseCameraContext(
                    cameraGraphProvider = { wrappedGraph },
                    cameraStateAdapter = cameraStateAdapter,
                    graphStateToCameraStateAdapter =
                        GraphStateToCameraStateAdapter(cameraStateAdapter),
                    streamConfigMapProvider = { emptyMap() },
                    defaultSurfaceToStreamMap = mapOf(deferrableSurface to streamId),
                )
            val state = UseCaseCameraState(context, NoOpTemplateParamsOverride)
            val configAdapter =
                CaptureConfigAdapter(
                    cameraProperties,
                    context,
                    ZslControlNoOpImpl(),
                    threads,
                    NoOpTemplateParamsOverride,
                )
            val pipeline =
                CapturePipelineImpl(
                    configAdapter = configAdapter,
                    flashControl = flashControl,
                    torchControl = torchControl,
                    videoUsageControl = videoUsageControl,
                    threads = threads,
                    requestListener = comboRequestListener,
                    useTorchAsFlash = NotUseTorchAsFlash,
                    cameraProperties = cameraProperties,
                    useCaseCameraStateProvider = { state },
                    useCaseCameraContext = context,
                    lowLightBoostControl = lowLightBoostControl,
                )
            val rc =
                UseCaseCameraRequestControlImpl(
                    capturePipelineProvider = { pipeline },
                    state3AControlProvider = { state3AControl },
                    useCaseCameraStateProvider = { state },
                    useCaseCameraContext = context,
                    useCaseSurfaceManagerProvider = {
                        FakeUseCaseSurfaceManager(threads = threads)
                    },
                    threads = threads,
                )

            simulator = newSimulator
            surface = deferrableSurface
            useCaseCameraContext = context
            useCaseCameraState = state
            capturePipeline = pipeline
            requestControl = rc

            when (controlAttachOrder) {
                ControlAttachOrder.FLASH_FIRST -> {
                    flashControl.requestControl = rc
                    state3AControl.requestControl = rc
                    lowLightBoostControl.requestControl = rc
                    torchControl.requestControl = rc
                }
                ControlAttachOrder.TORCH_FIRST -> {
                    torchControl.requestControl = rc
                    flashControl.requestControl = rc
                    lowLightBoostControl.requestControl = rc
                    state3AControl.requestControl = rc
                }
                ControlAttachOrder.STATE3A_FIRST -> {
                    state3AControl.requestControl = rc
                    torchControl.requestControl = rc
                    flashControl.requestControl = rc
                    lowLightBoostControl.requestControl = rc
                }
            }
            val sessionConfig =
                SessionConfig.Builder()
                    .apply {
                        setTemplateType(CameraDevice.TEMPLATE_PREVIEW)
                        addSurface(deferrableSurface)
                    }
                    .build()
            val fakeUseCase = FakeUseCase().apply { updateSessionConfigForTesting(sessionConfig) }
            rc.updateRepeatingRequestAsync(isPrimary = true, runningUseCases = listOf(fakeUseCase))
            pumpUntilIdle()
        }

        fun setTemplateRecord() {
            val sessionConfig =
                SessionConfig.Builder()
                    .apply {
                        setTemplateType(CameraDevice.TEMPLATE_RECORD)
                        addSurface(surface)
                    }
                    .build()
            val fakeUseCase = FakeUseCase().apply { updateSessionConfigForTesting(sessionConfig) }
            requestControl.updateRepeatingRequestAsync(
                isPrimary = true,
                runningUseCases = listOf(fakeUseCase),
            )
            pumpUntilIdle()
        }

        fun singleCaptureConfig(): CaptureConfig =
            CaptureConfig.Builder().apply { addSurface(surface) }.build()

        fun pumpUntilIdle(maxFrames: Int = 12) {
            repeat(maxFrames) {
                Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
                controlScope.testScheduler.runCurrent()
                graphScope.testScheduler.runCurrent()
                val frame = runCatching { simulator.simulateNextFrame() }.getOrNull()
                if (frame != null) {
                    val reqMeta = startedRequests[frame.frameNumber.value]
                    val reqAe = reqMeta?.get(CONTROL_AE_MODE) ?: CONTROL_AE_MODE_ON
                    val reqFlash = reqMeta?.get(FLASH_MODE) ?: FLASH_MODE_OFF
                    val resultMetadata =
                        mapOf<CaptureResult.Key<*>, Any>(
                            CaptureResult.CONTROL_AE_MODE to reqAe,
                            CaptureResult.FLASH_MODE to reqFlash,
                            CaptureResult.CONTROL_AE_STATE to
                                CaptureResult.CONTROL_AE_STATE_CONVERGED,
                            CaptureResult.CONTROL_AF_STATE to
                                CaptureResult.CONTROL_AF_STATE_PASSIVE_FOCUSED,
                            CaptureResult.CONTROL_AWB_STATE to
                                CaptureResult.CONTROL_AWB_STATE_CONVERGED,
                        )
                    frame.simulateTotalCaptureResult(resultMetadata)
                    frame.simulateComplete(resultMetadata)
                }
                Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
                controlScope.testScheduler.runCurrent()
                graphScope.testScheduler.runCurrent()
            }
        }

        fun assertNoConflicts(context: String) {
            val conflicts = submissions.filter { it.isConflict }
            assertWithMessage(
                    "[$context | $drainMode] Conflicting (AE, FLASH) submissions detected!\n" +
                        "Conflicts: $conflicts\nAll submissions:\n${submissions.joinToString("\n")}"
                )
                .that(conflicts)
                .isEmpty()
        }
    }

    @Test
    fun torchAsFlashCapture_templateRecordFlashOn_neverSubmitsConflictingAeFlash() {
        for (mode in DrainMode.entries) {
            val harness = TestHarness(drainMode = mode)
            harness.setTemplateRecord()
            harness.flashControl.setFlashAsync(ImageCapture.FLASH_MODE_ON)
            harness.pumpUntilIdle()
            harness.submissions.clear()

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
                harness.submissions.filter {
                    !it.isRepeating && it.template == CameraDevice.TEMPLATE_VIDEO_SNAPSHOT
                }
            assertThat(stillSubmissions).hasSize(1)
            assertThat(stillSubmissions.single().aeMode).isEqualTo(CONTROL_AE_MODE_ON)
            assertThat(stillSubmissions.single().flashMode).isEqualTo(FLASH_MODE_TORCH)
            assertThat(harness.submissions.last().aeMode).isEqualTo(CONTROL_AE_MODE_ON_ALWAYS_FLASH)
            assertThat(harness.submissions.last().flashMode).isEqualTo(FLASH_MODE_OFF)
        }
    }

    @Test
    fun torchAsFlashCapture_templateRecordWhileRecordingVideo_neverSubmitsConflictingAeFlash() {
        for (mode in DrainMode.entries) {
            val harness = TestHarness(drainMode = mode)
            harness.setTemplateRecord()
            harness.videoUsageControl.incrementUsage()
            harness.flashControl.setFlashAsync(ImageCapture.FLASH_MODE_ON)
            harness.pumpUntilIdle()
            harness.submissions.clear()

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
            assertThat(harness.submissions.last().aeMode).isEqualTo(CONTROL_AE_MODE_ON_ALWAYS_FLASH)
            assertThat(harness.submissions.last().flashMode).isEqualTo(FLASH_MODE_OFF)
        }
    }

    @Test
    fun directEnableTorchToggle_underFlashOnAndAuto_neverSubmitsConflictingAeFlash() {
        for (mode in DrainMode.entries) {
            for (flashMode in listOf(ImageCapture.FLASH_MODE_ON, ImageCapture.FLASH_MODE_AUTO)) {
                val harness = TestHarness(drainMode = mode)
                harness.flashControl.setFlashAsync(flashMode)
                harness.pumpUntilIdle()
                harness.submissions.clear()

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
                assertThat(harness.submissions.last().aeMode).isEqualTo(expectedRestoredAe)
                assertThat(harness.submissions.last().flashMode).isEqualTo(FLASH_MODE_OFF)
            }
        }
    }

    @Test
    fun lowLightBoostAndTorchSwitch_neverSubmitsConflictingAeFlash() {
        for (mode in DrainMode.entries) {
            val harness = TestHarness(drainMode = mode, supportsLowLightBoost = true)
            harness.flashControl.setFlashAsync(ImageCapture.FLASH_MODE_ON)
            harness.lowLightBoostControl.setLowLightBoostAsync(true)
            harness.pumpUntilIdle()
            assertThat(harness.submissions.last().aeMode)
                .isEqualTo(CONTROL_AE_MODE_ON_LOW_LIGHT_BOOST_BRIGHTNESS_PRIORITY)
            harness.submissions.clear()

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
            assertThat(harness.submissions.last().aeMode)
                .isEqualTo(CONTROL_AE_MODE_ON_LOW_LIGHT_BOOST_BRIGHTNESS_PRIORITY)
            assertThat(harness.submissions.last().flashMode).isEqualTo(FLASH_MODE_OFF)
        }
    }

    @Test
    fun rapidBackToBackTorchToggles_underFlashOn_neverSubmitsConflictingAeFlash() {
        for (mode in DrainMode.entries) {
            val harness = TestHarness(drainMode = mode)
            harness.flashControl.setFlashAsync(ImageCapture.FLASH_MODE_ON)
            harness.pumpUntilIdle()
            harness.submissions.clear()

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
            assertThat(harness.submissions.last().aeMode).isEqualTo(CONTROL_AE_MODE_ON_ALWAYS_FLASH)
            assertThat(harness.submissions.last().flashMode).isEqualTo(FLASH_MODE_OFF)
        }
    }

    @Test
    fun partialRebindWhileTorchOnAndFlashOn_neverSubmitsConflictingAeFlash() {
        for (mode in DrainMode.entries) {
            for (order in ControlAttachOrder.entries) {
                val harness = TestHarness(drainMode = mode)
                harness.flashControl.setFlashAsync(ImageCapture.FLASH_MODE_ON)
                harness.torchControl.setTorchAsync(true)
                harness.pumpUntilIdle()
                harness.submissions.clear()

                // Simulate partial UseCase re-bind creating a new UseCaseCameraRequestControl.
                harness.attachNewSession(controlAttachOrder = order)
                harness.assertNoConflicts("partial re-bind ($order) with torch ON + FLASH_MODE_ON")
                assertThat(harness.submissions.last().aeMode).isEqualTo(CONTROL_AE_MODE_ON)
                assertThat(harness.submissions.last().flashMode).isEqualTo(FLASH_MODE_TORCH)

                harness.torchControl.setTorchAsync(false)
                harness.pumpUntilIdle()
                harness.assertNoConflicts("torch OFF after partial re-bind ($order)")
                assertThat(harness.submissions.last().aeMode)
                    .isEqualTo(CONTROL_AE_MODE_ON_ALWAYS_FLASH)
                assertThat(harness.submissions.last().flashMode).isEqualTo(FLASH_MODE_OFF)
            }
        }
    }

    @Test
    fun screenFlashWithExternalFlashAndTorchQuirk_neverSubmitsExternalFlashWithTorch() {
        for (mode in DrainMode.entries) {
            val harness =
                TestHarness(
                    drainMode = mode,
                    hasFlashUnit = false,
                    supportsExternalFlash = true,
                    useFlashModeTorchFor3aUpdate = UseFlashModeTorchFor3aUpdateImpl,
                )
            harness.flashControl.setScreenFlash(MockScreenFlash())
            harness.submissions.clear()

            val job =
                harness.controlScope.async {
                    harness.useCaseCameraContext.useGraphSession { session ->
                        harness.flashControl.startScreenFlashCaptureTasks(session)
                    }
                }
            harness.pumpUntilIdle()
            assertThat(job.isCompleted).isTrue()
            harness.assertNoConflicts("screen flash with ON_EXTERNAL_FLASH + torch quirk")
            assertThat(harness.submissions.last().aeMode)
                .isEqualTo(CONTROL_AE_MODE_ON_EXTERNAL_FLASH)
            assertThat(harness.submissions.last().flashMode).isEqualTo(FLASH_MODE_OFF)

            val stopJob =
                harness.controlScope.async {
                    harness.useCaseCameraContext.useGraphSession { session ->
                        harness.flashControl.stopScreenFlashCaptureTasks(session)
                    }
                }
            harness.pumpUntilIdle()
            assertThat(stopJob.isCompleted).isTrue()
            harness.assertNoConflicts("stop screen flash with ON_EXTERNAL_FLASH + torch quirk")
            assertThat(harness.submissions.none { it.flashMode == FLASH_MODE_TORCH }).isTrue()
            assertThat(harness.submissions.last().aeMode).isEqualTo(CONTROL_AE_MODE_ON)
            assertThat(harness.submissions.last().flashMode).isEqualTo(FLASH_MODE_OFF)
        }
    }

    @Test
    fun screenFlashWithoutExternalFlashAndWithTorchQuirk_emitsTorchWithAeOnAndClearsOnStop() {
        for (mode in DrainMode.entries) {
            val harness =
                TestHarness(
                    drainMode = mode,
                    hasFlashUnit = false,
                    supportsExternalFlash = false,
                    useFlashModeTorchFor3aUpdate = UseFlashModeTorchFor3aUpdateImpl,
                )
            harness.flashControl.setScreenFlash(MockScreenFlash())
            harness.submissions.clear()

            val startJob =
                harness.controlScope.async {
                    harness.flashControl.startScreenFlashCaptureTasks()
                }
            harness.pumpUntilIdle()
            assertThat(startJob.isCompleted).isTrue()
            harness.assertNoConflicts("screen flash without external flash + torch quirk")
            assertThat(harness.submissions.last().aeMode).isEqualTo(CONTROL_AE_MODE_ON)
            assertThat(harness.submissions.last().flashMode).isEqualTo(FLASH_MODE_TORCH)

            val stopJob =
                harness.controlScope.async {
                    harness.flashControl.stopScreenFlashCaptureTasks()
                }
            harness.pumpUntilIdle()
            assertThat(stopJob.isCompleted).isTrue()
            harness.assertNoConflicts("stop screen flash without external flash + torch quirk")
            assertThat(harness.submissions.last().aeMode).isEqualTo(CONTROL_AE_MODE_ON)
            assertThat(harness.submissions.last().flashMode).isEqualTo(FLASH_MODE_OFF)
        }
    }

    @Test
    fun torchCorrectionPostCapture_underFlashOn_neverSubmitsConflictingAeFlash() {
        for (mode in DrainMode.entries) {
            val harness = TestHarness(drainMode = mode)
            harness.flashControl.setFlashAsync(ImageCapture.FLASH_MODE_ON)
            harness.torchControl.setTorchAsync(true)
            harness.pumpUntilIdle()
            harness.submissions.clear()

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
            assertThat(harness.submissions.any { it.flashMode == FLASH_MODE_OFF }).isTrue()
            assertThat(harness.submissions.last().aeMode).isEqualTo(CONTROL_AE_MODE_ON)
            assertThat(harness.submissions.last().flashMode).isEqualTo(FLASH_MODE_TORCH)
        }
    }

    @Test
    fun lowLightBoostWithTorchAsFlashCapture_templateRecord_neverSubmitsConflictingAeFlash() {
        for (mode in DrainMode.entries) {
            val harness = TestHarness(drainMode = mode, supportsLowLightBoost = true)
            harness.setTemplateRecord()
            harness.flashControl.setFlashAsync(ImageCapture.FLASH_MODE_ON)
            harness.lowLightBoostControl.setLowLightBoostAsync(true)
            harness.pumpUntilIdle()
            assertThat(harness.submissions.last().aeMode)
                .isEqualTo(CONTROL_AE_MODE_ON_LOW_LIGHT_BOOST_BRIGHTNESS_PRIORITY)
            harness.submissions.clear()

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
            assertThat(harness.submissions.last().aeMode)
                .isEqualTo(CONTROL_AE_MODE_ON_LOW_LIGHT_BOOST_BRIGHTNESS_PRIORITY)
            assertThat(harness.submissions.last().flashMode).isEqualTo(FLASH_MODE_OFF)
        }
    }

    @Test
    fun focusAndMeteringInterleavedWithTorch_underFlashOn_neverSubmitsConflictingAeFlash() {
        for (mode in DrainMode.entries) {
            val harness = TestHarness(drainMode = mode)
            harness.flashControl.setFlashAsync(ImageCapture.FLASH_MODE_ON)
            harness.pumpUntilIdle()
            harness.submissions.clear()

            // Interleave AF lock (which sets preferredFocusMode on State3AControl + lock3A) with
            // torch ON/OFF toggles.
            harness.state3AControl.setPreferredFocusModeAsync(CaptureRequest.CONTROL_AF_MODE_AUTO)
            harness.torchControl.setTorchAsync(true)
            harness.requestControl.startFocusAndMeteringAsync(
                afLockBehavior = androidx.camera.camera2.pipe.Lock3ABehavior.IMMEDIATE
            )
            harness.pumpUntilIdle()

            harness.torchControl.setTorchAsync(false)
            harness.state3AControl.setPreferredFocusModeAsync(null)
            harness.pumpUntilIdle()

            harness.assertNoConflicts("focusAndMetering + enableTorch under FLASH_MODE_ON")
            assertThat(harness.submissions.last().aeMode).isEqualTo(CONTROL_AE_MODE_ON_ALWAYS_FLASH)
            assertThat(harness.submissions.last().flashMode).isEqualTo(FLASH_MODE_OFF)
        }
    }

    @Test
    fun fullUnbindResetAndRebind_neverSubmitsConflictingAeFlash() {
        for (mode in DrainMode.entries) {
            val harness = TestHarness(drainMode = mode)
            harness.flashControl.setFlashAsync(ImageCapture.FLASH_MODE_ON)
            harness.torchControl.setTorchAsync(true)
            harness.pumpUntilIdle()
            harness.submissions.clear()

            // Simulate full unbind (UseCaseManager clears requestControl then calls reset()).
            harness.torchControl.requestControl = null
            harness.torchControl.reset()
            harness.flashControl.requestControl = null
            harness.flashControl.reset()
            harness.state3AControl.requestControl = null
            harness.state3AControl.reset()
            harness.pumpUntilIdle()

            // Re-bind fresh session with FLASH_MODE_ON (torch must be cleanly OFF).
            harness.attachNewSession()
            harness.flashControl.setFlashAsync(ImageCapture.FLASH_MODE_ON)
            harness.pumpUntilIdle()

            harness.assertNoConflicts("full unbind reset + re-bind with FLASH_MODE_ON")
            assertThat(harness.submissions.last().aeMode).isEqualTo(CONTROL_AE_MODE_ON_ALWAYS_FLASH)
            assertThat(harness.submissions.last().flashMode).isEqualTo(FLASH_MODE_OFF)
        }
    }

    @Test
    fun camera2InteropSessionConfigFlashModeOverride_isPreservedWhenTorchNotSet() {
        val harness = TestHarness(drainMode = DrainMode.STEP_AFTER_CALL)
        harness.submissions.clear()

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

        assertThat(harness.submissions.last().flashMode).isEqualTo(FLASH_MODE_SINGLE)
    }

    @Test
    fun camera2InteropFlashModeOverride_isPreservedWhenTorchNotSet() {
        val harness = TestHarness(drainMode = DrainMode.STEP_AFTER_CALL)
        harness.submissions.clear()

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

        assertThat(harness.submissions.last().flashMode).isEqualTo(FLASH_MODE_SINGLE)
    }

    @Test
    fun camera2InteropAeModeOffWithTorchOn_preservesAeOffAndTorch() {
        val harness = TestHarness(drainMode = DrainMode.STEP_AFTER_CALL)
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
        harness.submissions.clear()

        harness.torchControl.setTorchAsync(true)
        harness.pumpUntilIdle()

        harness.assertNoConflicts("Camera2Interop AE_MODE_OFF + enableTorch(true)")
        assertThat(harness.submissions.last().aeMode).isEqualTo(CONTROL_AE_MODE_OFF)
        assertThat(harness.submissions.last().flashMode).isEqualTo(FLASH_MODE_TORCH)
    }

    @Test
    fun torchStrengthLevel_appliedBeforeOrWithFirstTorchOnRequest() {
        assertThat(Build.VERSION.SDK_INT).isAtLeast(Build.VERSION_CODES.VANILLA_ICE_CREAM)

        val harness =
            TestHarness(drainMode = DrainMode.STEP_AFTER_CALL, supportsTorchStrength = true)
        harness.torchControl.setTorchStrengthLevelAsync(3)
        harness.pumpUntilIdle()
        harness.submissions.clear()

        harness.torchControl.setTorchAsync(true)
        harness.pumpUntilIdle()

        harness.assertNoConflicts("enableTorch(true) with custom strength=3")
        val firstTorchFrame = harness.submissions.first { it.flashMode == FLASH_MODE_TORCH }
        assertThat(firstTorchFrame.flashStrength).isEqualTo(3)
    }

    private fun createCameraMetadata(
        hasFlashUnit: Boolean,
        supportsLowLightBoost: Boolean,
        supportsExternalFlash: Boolean,
        supportsTorchStrength: Boolean,
    ): FakeCameraMetadata {
        val aeModes = buildList {
            add(CONTROL_AE_MODE_OFF)
            add(CONTROL_AE_MODE_ON)
            add(CONTROL_AE_MODE_ON_AUTO_FLASH)
            add(CONTROL_AE_MODE_ON_ALWAYS_FLASH)
            if (supportsExternalFlash) {
                add(CONTROL_AE_MODE_ON_EXTERNAL_FLASH)
            }
            if (
                supportsLowLightBoost &&
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM
            ) {
                add(CONTROL_AE_MODE_ON_LOW_LIGHT_BOOST_BRIGHTNESS_PRIORITY)
            }
        }
        val overrides =
            mutableMapOf<CameraCharacteristics.Key<*>, Any>(
                CameraCharacteristics.FLASH_INFO_AVAILABLE to hasFlashUnit,
                CameraCharacteristics.CONTROL_AE_AVAILABLE_MODES to aeModes.toIntArray(),
            )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            overrides[CameraCharacteristics.FLASH_TORCH_STRENGTH_MAX_LEVEL] =
                if (supportsTorchStrength) 5 else 1
            overrides[CameraCharacteristics.FLASH_TORCH_STRENGTH_DEFAULT_LEVEL] = 1
        }
        return FakeCameraMetadata.fromTemplate(
            template = HighEndDeviceTemplate,
            characteristicsOverrides = overrides,
        )
    }

    /**
     * Wraps a [CameraGraph] so every session mutation immediately drains `GraphLoop` on its own
     * scheduler, deterministically exposing non-atomic multi-command races (such as
     * `startRepeating` followed by `setTorchOff`).
     */
    private class StepDrainingCameraGraph(
        private val delegate: CameraGraph,
        private val drainGraph: () -> Unit,
    ) : CameraGraph by delegate {
        override suspend fun acquireSession(): CameraGraph.Session =
            StepDrainingSession(delegate.acquireSession(), drainGraph)

        override fun acquireSessionOrNull(): CameraGraph.Session? =
            delegate.acquireSessionOrNull()?.let { StepDrainingSession(it, drainGraph) }
    }

    private class StepDrainingSession(
        private val delegate: CameraGraph.Session,
        private val drainGraph: () -> Unit,
    ) : CameraGraph.Session by delegate {
        override fun startRepeating(request: Request) {
            delegate.startRepeating(request)
            drainGraph()
        }

        override fun submit(request: Request) {
            delegate.submit(request)
            drainGraph()
        }

        override fun submit(requests: List<Request>) {
            delegate.submit(requests)
            drainGraph()
        }

        override fun setTorchOn(): Deferred<Result3A> = delegate.setTorchOn().also { drainGraph() }

        override fun setTorchOff(aeMode: AeMode?): Deferred<Result3A> =
            delegate.setTorchOff(aeMode).also { drainGraph() }

        override fun update3A(
            aeMode: AeMode?,
            afMode: AfMode?,
            awbMode: AwbMode?,
            controlMode: ControlMode?,
            flashMode: FlashMode?,
            aeRegions: List<android.hardware.camera2.params.MeteringRectangle>?,
            afRegions: List<android.hardware.camera2.params.MeteringRectangle>?,
            awbRegions: List<android.hardware.camera2.params.MeteringRectangle>?,
            retainLocks: Boolean,
            frameLimit: Int,
            timeLimitNs: Long,
        ): Deferred<Result3A> =
            delegate
                .update3A(
                    aeMode = aeMode,
                    afMode = afMode,
                    awbMode = awbMode,
                    controlMode = controlMode,
                    flashMode = flashMode,
                    aeRegions = aeRegions,
                    afRegions = afRegions,
                    awbRegions = awbRegions,
                    retainLocks = retainLocks,
                    frameLimit = frameLimit,
                    timeLimitNs = timeLimitNs,
                )
                .also { drainGraph() }

        override suspend fun lock3AForCapture(
            triggerAf: Boolean,
            waitForAwb: Boolean,
            frameLimit: Int,
            timeLimitNs: Long,
        ): Deferred<Result3A> =
            delegate.lock3AForCapture(triggerAf, waitForAwb, frameLimit, timeLimitNs).also {
                drainGraph()
            }

        override suspend fun unlock3APostCapture(cancelAf: Boolean): Deferred<Result3A> =
            delegate.unlock3APostCapture(cancelAf).also { drainGraph() }
    }
}
