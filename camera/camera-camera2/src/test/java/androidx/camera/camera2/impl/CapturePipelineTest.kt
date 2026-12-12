/*
 * Copyright 2022 The Android Open Source Project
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

import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraMetadata.CONTROL_AE_MODE_OFF
import android.hardware.camera2.CameraMetadata.CONTROL_AE_MODE_ON
import android.hardware.camera2.CameraMetadata.CONTROL_AE_MODE_ON_ALWAYS_FLASH
import android.hardware.camera2.CameraMetadata.CONTROL_AE_MODE_ON_AUTO_FLASH
import android.hardware.camera2.CameraMetadata.CONTROL_AE_MODE_ON_EXTERNAL_FLASH
import android.hardware.camera2.CameraMetadata.CONTROL_AE_MODE_ON_LOW_LIGHT_BOOST_BRIGHTNESS_PRIORITY
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureRequest.CONTROL_AE_MODE
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.params.MeteringRectangle
import android.media.Image
import android.os.Build
import android.os.Looper
import android.view.Surface
import androidx.camera.camera2.adapter.CameraSessionLifecycleAdapter
import androidx.camera.camera2.adapter.CameraStateAdapter
import androidx.camera.camera2.adapter.CaptureConfigAdapter
import androidx.camera.camera2.adapter.CaptureResultAdapter
import androidx.camera.camera2.adapter.GraphStateToCameraStateAdapter
import androidx.camera.camera2.adapter.RobolectricCameraPipeTestRunner
import androidx.camera.camera2.adapter.ZslControl
import androidx.camera.camera2.adapter.asListenableFuture
import androidx.camera.camera2.compat.workaround.CapturePipelineTorchCorrection
import androidx.camera.camera2.compat.workaround.NoOpAutoFlashAEModeDisabler
import androidx.camera.camera2.compat.workaround.NoOpTemplateParamsOverride
import androidx.camera.camera2.compat.workaround.NotUseFlashModeTorchFor3aUpdate
import androidx.camera.camera2.compat.workaround.NotUseTorchAsFlash
import androidx.camera.camera2.compat.workaround.UseTorchAsFlash
import androidx.camera.camera2.config.UseCaseCameraContext
import androidx.camera.camera2.interop.CaptureRequestOptions
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.camera2.pipe.AeMode
import androidx.camera.camera2.pipe.AfMode
import androidx.camera.camera2.pipe.AwbMode
import androidx.camera.camera2.pipe.FrameInfo
import androidx.camera.camera2.pipe.FrameMetadata
import androidx.camera.camera2.pipe.Lock3ABehavior
import androidx.camera.camera2.pipe.OutputId
import androidx.camera.camera2.pipe.Request
import androidx.camera.camera2.pipe.RequestTemplate
import androidx.camera.camera2.pipe.Result3A
import androidx.camera.camera2.pipe.StreamId
import androidx.camera.camera2.pipe.testing.FakeCameraMetadata
import androidx.camera.camera2.pipe.testing.FakeFrameInfo
import androidx.camera.camera2.pipe.testing.FakeFrameMetadata
import androidx.camera.camera2.pipe.testing.FakeRequestFailure
import androidx.camera.camera2.pipe.testing.FakeRequestMetadata
import androidx.camera.camera2.pipe.testing.HighEndDeviceTemplate
import androidx.camera.camera2.testing.FakeCameraGraph
import androidx.camera.camera2.testing.FakeCameraGraphSession
import androidx.camera.camera2.testing.FakeCameraProperties
import androidx.camera.camera2.testing.FakeUseCaseCameraRequestControl
import androidx.camera.camera2.testing.FakeUseTorchAsFlash.createUseTorchAsFlash
import androidx.camera.common.CameraFrameNumber
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.impl.CameraCaptureCallback
import androidx.camera.core.impl.CameraCaptureResult
import androidx.camera.core.impl.CaptureConfig
import androidx.camera.core.impl.Config.OptionPriority
import androidx.camera.core.impl.DeferrableSurface
import androidx.camera.core.impl.ImmediateSurface
import androidx.camera.core.impl.MutableOptionsBundle
import androidx.camera.core.impl.SessionConfig
import androidx.camera.core.impl.utils.futures.Futures
import androidx.camera.core.internal.CameraCaptureResultImageInfo
import androidx.camera.testing.impl.fakes.FakeUseCase
import androidx.camera.testing.impl.mocks.MockScreenFlash
import androidx.testutils.MainDispatcherRule
import com.google.common.truth.Truth.assertThat
import java.util.concurrent.ExecutionException
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import kotlin.collections.removeFirst as removeFirstKt
import kotlin.test.assertFailsWith
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever
import org.robolectric.annotation.Config
import org.robolectric.annotation.internal.DoNotInstrument
import org.robolectric.util.ReflectionHelpers

@OptIn(ExperimentalCoroutinesApi::class)
@androidx.annotation.OptIn(ExperimentalCamera2Interop::class)
@RunWith(RobolectricCameraPipeTestRunner::class)
@DoNotInstrument
@Config(sdk = [Config.ALL_SDKS])
class CapturePipelineTest {
    private val testScope = TestScope()
    private val testDispatcher = StandardTestDispatcher(testScope.testScheduler)

    @get:Rule val mainDispatcherRule = MainDispatcherRule(testDispatcher)

    private val fakeUseCaseThreads by lazy {
        UseCaseThreads(testScope, testDispatcher.asExecutor(), testDispatcher)
    }

    private val fakeRequestControl =
        object : FakeUseCaseCameraRequestControl() {
            val torchUpdateEventList = mutableListOf<Boolean>()
            val setTorchSemaphore = Semaphore(0)
            var torchOnResult: Deferred<Result3A> =
                CompletableDeferred(Result3A(Result3A.Status.OK))

            override fun setTorchOnAsync(): Deferred<Result3A> {
                torchUpdateEventList.add(true)
                setTorchSemaphore.release()
                return torchOnResult
            }

            override fun setTorchOffAsync(aeMode: AeMode): Deferred<Result3A> {
                torchUpdateEventList.add(false)
                setTorchSemaphore.release()
                return CompletableDeferred(Result3A(Result3A.Status.OK))
            }
        }
    private val comboRequestListener = ComboRequestListener()
    private val fakeCameraGraphSession =
        object : FakeCameraGraphSession() {
            var requestHandler: (List<Request>) -> Unit = { requests -> requests.complete() }
            val lock3ASemaphore = Semaphore(0)
            val unlock3ASemaphore = Semaphore(0)
            val lock3AForCaptureSemaphore = Semaphore(0)
            val unlock3APostCaptureSemaphore = Semaphore(0)
            val submitSemaphore = Semaphore(0)

            var virtualTimeAtLock3AForCapture: Long = -1
            var triggerAfAtLock3AForCapture: Boolean = false
            var waitForAwbAtLock3AForCapture: Boolean = false

            var cancelAfAtUnlock3AForCapture: Boolean = false
            var lock3AForCaptureResult: Deferred<Result3A>? = null

            override suspend fun lock3A(
                aeMode: AeMode?,
                afMode: AfMode?,
                awbMode: AwbMode?,
                aeRegions: List<MeteringRectangle>?,
                afRegions: List<MeteringRectangle>?,
                awbRegions: List<MeteringRectangle>?,
                aeLockBehavior: Lock3ABehavior?,
                afLockBehavior: Lock3ABehavior?,
                awbLockBehavior: Lock3ABehavior?,
                afTriggerStartAeMode: AeMode?,
                convergedCondition: ((FrameMetadata) -> Boolean)?,
                lockedCondition: ((FrameMetadata) -> Boolean)?,
                frameLimit: Int,
                convergedTimeLimitNs: Long,
                lockedTimeLimitNs: Long,
                lockOnConvergeTimeout: Boolean,
            ): Deferred<Result3A> {
                lock3ASemaphore.release()
                return CompletableDeferred(Result3A(Result3A.Status.OK))
            }

            override suspend fun unlock3A(
                ae: Boolean?,
                af: Boolean?,
                awb: Boolean?,
                unlockedCondition: ((FrameMetadata) -> Boolean)?,
                frameLimit: Int,
                timeLimitNs: Long,
            ): Deferred<Result3A> {
                unlock3ASemaphore.release()
                return CompletableDeferred(Result3A(Result3A.Status.OK))
            }

            override suspend fun lock3AForCapture(
                lockedCondition: ((FrameMetadata) -> Boolean)?,
                frameLimit: Int,
                timeLimitNs: Long,
            ): Deferred<Result3A> {
                lock3AForCaptureSemaphore.release()
                return CompletableDeferred(Result3A(Result3A.Status.OK))
            }

            override suspend fun lock3AForCapture(
                triggerAf: Boolean,
                waitForAwb: Boolean,
                frameLimit: Int,
                timeLimitNs: Long,
            ): Deferred<Result3A> {
                virtualTimeAtLock3AForCapture = testScope.currentTime
                triggerAfAtLock3AForCapture = triggerAf
                waitForAwbAtLock3AForCapture = waitForAwb
                lock3AForCaptureSemaphore.release()
                return lock3AForCaptureResult ?: CompletableDeferred(Result3A(Result3A.Status.OK))
            }

            override fun submit(requests: List<Request>) {
                requestHandler(requests)
                submitSemaphore.release()
            }

            override suspend fun unlock3APostCapture(cancelAf: Boolean): Deferred<Result3A> {
                cancelAfAtUnlock3AForCapture = cancelAf
                unlock3APostCaptureSemaphore.release()
                return CompletableDeferred(Result3A(Result3A.Status.OK))
            }
        }
    private val fakeStreamId = StreamId(0)
    private val fakeSurfaceTexture = SurfaceTexture(0).apply { setDefaultBufferSize(640, 480) }
    private val fakeSurface = Surface(fakeSurfaceTexture)
    private val fakeDeferrableSurface = ImmediateSurface(fakeSurface)
    private val singleConfig =
        CaptureConfig.Builder().apply { addSurface(fakeDeferrableSurface) }.build()
    private val singleRequest =
        Request(
            streams = emptyList(),
            listeners = emptyList(),
            parameters = emptyMap(),
            extras = emptyMap(),
            template = RequestTemplate(CameraDevice.TEMPLATE_STILL_CAPTURE),
        )
    private val fakeCameraProperties =
        FakeCameraProperties(FakeCameraMetadata.fromTemplate(HighEndDeviceTemplate))
    private val cameraStateAdapter = CameraStateAdapter(CameraSessionLifecycleAdapter())
    private val fakeCameraGraph = FakeCameraGraph(fakeCameraGraphSession = fakeCameraGraphSession)
    private val fakeUseCaseCameraContext =
        UseCaseCameraContext(
            cameraGraphProvider = { fakeCameraGraph },
            cameraStateAdapter = cameraStateAdapter,
            graphStateToCameraStateAdapter = GraphStateToCameraStateAdapter(cameraStateAdapter),
            streamConfigMapProvider = { emptyMap() },
            defaultSurfaceToStreamMap = mapOf(fakeDeferrableSurface to fakeStreamId),
        )
    private val fakeZslControl =
        object : ZslControl {
            var _isZslDisabledByUseCaseConfig = false
            var _isZslDisabledByFlashMode = false
            var imageProxyToDequeue: ImageProxy? = null

            override fun addZslConfig(sessionConfigBuilder: SessionConfig.Builder) {
                // Do nothing
            }

            override fun clearZslConfig() {
                // Do nothing
            }

            override fun isZslSurface(
                surface: DeferrableSurface,
                sessionConfig: SessionConfig,
            ): Boolean {
                return false
            }

            override fun setZslDisabledByUserCaseConfig(disabled: Boolean) {
                _isZslDisabledByUseCaseConfig = disabled
            }

            override fun isZslDisabledByUserCaseConfig(): Boolean {
                return _isZslDisabledByUseCaseConfig
            }

            override fun setZslDisabledByFlashMode(disabled: Boolean) {
                _isZslDisabledByFlashMode = disabled
            }

            override fun isZslDisabledByFlashMode(): Boolean {
                return _isZslDisabledByFlashMode
            }

            override fun dequeueImageFromBuffer(): ImageProxy? {
                return imageProxyToDequeue
            }
        }
    private var runningRepeatingJob: Job? = null
        set(value) {
            runningRepeatingJob?.cancel()
            field = value
        }

    private lateinit var flashControl: FlashControl
    private lateinit var state3AControl: State3AControl
    private lateinit var torchControl: TorchControl
    private lateinit var capturePipeline: CapturePipelineImpl

    private lateinit var fakeUseCaseCameraState: UseCaseCameraState

    private val screenFlash = MockScreenFlash()

    @Before
    fun setUp() {
        state3AControl =
            State3AControl(fakeCameraProperties, NoOpAutoFlashAEModeDisabler, fakeUseCaseThreads)
                .apply { requestControl = fakeRequestControl }

        torchControl =
            TorchControl(fakeCameraProperties, state3AControl, fakeUseCaseThreads).also {
                it.requestControl = fakeRequestControl
                fakeRequestControl.torchUpdateEventList.clear()
            }

        flashControl =
            FlashControl(
                    cameraProperties = fakeCameraProperties,
                    state3AControl = state3AControl,
                    threads = fakeUseCaseThreads,
                    torchControl = torchControl,
                    useFlashModeTorchFor3aUpdate = NotUseFlashModeTorchFor3aUpdate,
                )
                .apply { setScreenFlash(this@CapturePipelineTest.screenFlash) }

        fakeUseCaseCameraState =
            UseCaseCameraState(
                fakeUseCaseCameraContext,
                templateParamsOverride = NoOpTemplateParamsOverride,
            )

        capturePipeline = createCapturePipeline()
    }

    @After
    fun tearDown() {
        runningRepeatingJob = null
        fakeSurface.release()
        fakeSurfaceTexture.release()
    }

    @Test
    fun miniLatency_flashOn_shouldTriggerAePreCapture(): Unit = runTest {
        flashOn_shouldTriggerAePreCapture(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
    }

    @Test
    fun maxQuality_flashOn_shouldTriggerAePreCapture(): Unit = runTest {
        flashOn_shouldTriggerAePreCapture(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
    }

    private suspend fun TestScope.flashOn_shouldTriggerAePreCapture(imageCaptureMode: Int) {
        // Arrange.
        val requestList = mutableListOf<Request>()
        fakeCameraGraphSession.requestHandler = { requests -> requestList.addAll(requests) }

        // Act.
        capturePipeline.submitStillCaptures(
            configs = listOf(singleConfig),
            requestTemplate = RequestTemplate(CameraDevice.TEMPLATE_STILL_CAPTURE),
            sessionConfigOptions = MutableOptionsBundle.create(),
            captureMode = imageCaptureMode,
            flashMode = ImageCapture.FLASH_MODE_ON,
            flashType = ImageCapture.FLASH_TYPE_ONE_SHOT_FLASH,
        )

        // Assert.
        assertThat(fakeCameraGraphSession.lock3AForCaptureSemaphore.tryAcquire(this)).isTrue()

        // Complete the capture request.
        assertThat(fakeCameraGraphSession.submitSemaphore.tryAcquire(this)).isTrue()
        requestList.complete()

        // Assert 2, unlock3APostCapture should be called.
        assertThat(fakeCameraGraphSession.unlock3APostCaptureSemaphore.tryAcquire(this)).isTrue()
    }

    @Test
    fun miniLatency_flashAutoFlashRequired_shouldTriggerAePreCapture(): Unit = runTest {
        flashAutoFlashRequired_shouldTriggerAePreCapture(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
    }

    @Test
    fun maxQuality_flashAutoFlashRequired_shouldTriggerAePreCapture(): Unit = runTest {
        flashAutoFlashRequired_shouldTriggerAePreCapture(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
    }

    private suspend fun TestScope.flashAutoFlashRequired_shouldTriggerAePreCapture(
        imageCaptureMode: Int
    ) {
        // Arrange.
        comboRequestListener.simulateRepeatingResult(
            resultParameters =
                mapOf(
                    CaptureResult.CONTROL_AE_STATE to CaptureResult.CONTROL_AE_STATE_FLASH_REQUIRED
                )
        )
        val requestList = mutableListOf<Request>()
        fakeCameraGraphSession.requestHandler = { requests -> requestList.addAll(requests) }

        // Act.
        capturePipeline.submitStillCaptures(
            configs = listOf(singleConfig),
            requestTemplate = RequestTemplate(CameraDevice.TEMPLATE_STILL_CAPTURE),
            sessionConfigOptions = MutableOptionsBundle.create(),
            captureMode = imageCaptureMode,
            flashMode = ImageCapture.FLASH_MODE_AUTO,
            flashType = ImageCapture.FLASH_TYPE_ONE_SHOT_FLASH,
        )

        // Assert 1, lock3AForCapture should be called, but not call unlock3APostCapture
        // (before capturing is finished).
        assertThat(fakeCameraGraphSession.lock3AForCaptureSemaphore.tryAcquire(this)).isTrue()
        assertThat(fakeCameraGraphSession.unlock3APostCaptureSemaphore.tryAcquire(this)).isFalse()

        // Complete the capture request.
        assertThat(fakeCameraGraphSession.submitSemaphore.tryAcquire(this)).isTrue()
        requestList.complete()

        // Assert 2, unlock3APostCapture should be called.
        assertThat(fakeCameraGraphSession.unlock3APostCaptureSemaphore.tryAcquire(this)).isTrue()
    }

    @Test
    fun miniLatency_withTorchAsFlashQuirk_shouldOpenTorch(): Unit = runTest {
        withTorchAsFlashQuirk_shouldOpenTorch(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
    }

    @Test
    fun maxQuality_withTorchAsFlashQuirk_shouldOpenTorch(): Unit = runTest {
        withTorchAsFlashQuirk_shouldOpenTorch(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
    }

    private suspend fun TestScope.withTorchAsFlashQuirk_shouldOpenTorch(imageCaptureMode: Int) {
        // Arrange.
        capturePipeline =
            createCapturePipeline(useTorchAsFlash = createUseTorchAsFlash(forceEnable = true))

        val requestList = mutableListOf<Request>()
        fakeCameraGraphSession.requestHandler = { requests -> requestList.addAll(requests) }

        comboRequestListener.simulate3aConvergence()

        // Act.
        capturePipeline.submitStillCaptures(
            configs = listOf(singleConfig),
            requestTemplate = RequestTemplate(CameraDevice.TEMPLATE_STILL_CAPTURE),
            sessionConfigOptions = MutableOptionsBundle.create(),
            captureMode = imageCaptureMode,
            flashMode = ImageCapture.FLASH_MODE_ON,
            flashType = ImageCapture.FLASH_TYPE_ONE_SHOT_FLASH,
        )

        // Assert 1, torch should be turned on.
        assertThat(fakeRequestControl.setTorchSemaphore.tryAcquire(this)).isTrue()
        assertThat(fakeRequestControl.torchUpdateEventList.size).isEqualTo(1)
        assertThat(fakeRequestControl.torchUpdateEventList.removeFirstKt()).isTrue()

        // Complete the capture request.
        assertThat(fakeCameraGraphSession.submitSemaphore.tryAcquire(this)).isTrue()
        requestList.complete()

        // Assert 2, torch should be turned off.
        assertThat(fakeRequestControl.setTorchSemaphore.tryAcquire(this)).isTrue()
        assertThat(fakeRequestControl.torchUpdateEventList.size).isEqualTo(1)
        assertThat(fakeRequestControl.torchUpdateEventList.removeFirstKt()).isFalse()
    }

    @Test
    fun miniLatency_withTemplateRecord_shouldOpenTorch(): Unit = runTest {
        withTemplateRecord_shouldOpenTorch(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
    }

    @Test
    fun maxQuality_withTemplateRecord_shouldOpenTorch(): Unit = runTest {
        withTemplateRecord_shouldOpenTorch(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
    }

    private suspend fun TestScope.withTemplateRecord_shouldOpenTorch(imageCaptureMode: Int) {
        // Arrange.
        capturePipeline.template = CameraDevice.TEMPLATE_RECORD

        val requestList = mutableListOf<Request>()
        fakeCameraGraphSession.requestHandler = { requests -> requestList.addAll(requests) }

        // Act.
        capturePipeline.submitStillCaptures(
            configs = listOf(singleConfig),
            requestTemplate = RequestTemplate(CameraDevice.TEMPLATE_STILL_CAPTURE),
            sessionConfigOptions = MutableOptionsBundle.create(),
            captureMode = imageCaptureMode,
            flashMode = ImageCapture.FLASH_MODE_ON,
            flashType = ImageCapture.FLASH_TYPE_ONE_SHOT_FLASH,
        )

        // Assert 1, torch should be turned on.
        assertThat(fakeRequestControl.setTorchSemaphore.tryAcquire(this)).isTrue()
        assertThat(fakeRequestControl.torchUpdateEventList.size).isEqualTo(1)
        assertThat(fakeRequestControl.torchUpdateEventList.removeFirstKt()).isTrue()

        // Complete the capture request.
        assertThat(fakeCameraGraphSession.submitSemaphore.tryAcquire(this)).isTrue()
        requestList.complete()

        // Assert 2, torch should be turned off.
        assertThat(fakeRequestControl.setTorchSemaphore.tryAcquire(this)).isTrue()
        assertThat(fakeRequestControl.torchUpdateEventList.size).isEqualTo(1)
        assertThat(fakeRequestControl.torchUpdateEventList.removeFirstKt()).isFalse()
    }

    @Test
    fun miniLatency_withFlashTypeTorch_shouldOpenTorch(): Unit = runTest {
        withFlashTypeTorch_shouldOpenTorch(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
    }

    @Test
    fun maxQuality_withFlashTypeTorch_shouldOpenTorch(): Unit = runTest {
        withFlashTypeTorch_shouldOpenTorch(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
    }

    private suspend fun TestScope.withFlashTypeTorch_shouldOpenTorch(imageCaptureMode: Int) {
        // Arrange.
        val requestList = mutableListOf<Request>()
        fakeCameraGraphSession.requestHandler = { requests -> requestList.addAll(requests) }

        // Act.
        capturePipeline.submitStillCaptures(
            configs = listOf(singleConfig),
            requestTemplate = RequestTemplate(CameraDevice.TEMPLATE_STILL_CAPTURE),
            sessionConfigOptions = MutableOptionsBundle.create(),
            captureMode = imageCaptureMode,
            flashMode = ImageCapture.FLASH_MODE_ON,
            flashType = ImageCapture.FLASH_TYPE_USE_TORCH_AS_FLASH,
        )

        // Assert 1, torch should be turned on.
        assertThat(fakeRequestControl.setTorchSemaphore.tryAcquire(this)).isTrue()
        assertThat(fakeRequestControl.torchUpdateEventList.size).isEqualTo(1)
        assertThat(fakeRequestControl.torchUpdateEventList.removeFirstKt()).isTrue()

        // Complete the capture request.
        assertThat(fakeCameraGraphSession.submitSemaphore.tryAcquire(this)).isTrue()
        requestList.complete()

        // Assert 2, torch should be turned off.
        assertThat(fakeRequestControl.setTorchSemaphore.tryAcquire(this)).isTrue()
        assertThat(fakeRequestControl.torchUpdateEventList.size).isEqualTo(1)
        assertThat(fakeRequestControl.torchUpdateEventList.removeFirstKt()).isFalse()
    }

    @Test
    @Config(sdk = [Config.TARGET_SDK])
    fun withFlashTypeTorch_torchOnNeverCompletes_submitsCaptureAfterTimeout(): Unit = runTest {
        // Arrange, the torch-on result never completes, e.g. when the HAL drops the
        // FLASH_MODE_TORCH confirmation frames.
        fakeRequestControl.torchOnResult = CompletableDeferred()
        val requestList = mutableListOf<Request>()
        fakeCameraGraphSession.requestHandler = { requests ->
            requestList.addAll(requests)
            requests.complete()
        }

        // Act.
        capturePipeline
            .submitStillCaptures(
                configs = listOf(singleConfig),
                requestTemplate = RequestTemplate(CameraDevice.TEMPLATE_STILL_CAPTURE),
                sessionConfigOptions = MutableOptionsBundle.create(),
                captureMode = ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY,
                flashMode = ImageCapture.FLASH_MODE_ON,
                flashType = ImageCapture.FLASH_TYPE_USE_TORCH_AS_FLASH,
            )
            .awaitAllWithTimeout(timeMillis = TimeUnit.SECONDS.toMillis(10))
        val captureCompletedTime = currentTime
        advanceUntilIdle()

        // Assert, the still capture is submitted right after the 5 s flash 3A time limit, and the
        // torch is turned off and the session released afterwards.
        assertThat(captureCompletedTime)
            .isEqualTo(TimeUnit.SECONDS.toMillis(5) + CHECK_3A_TIMEOUT_BUFFER_IN_MS)
        assertThat(requestList).hasSize(1)
        assertThat(fakeRequestControl.torchUpdateEventList).containsExactly(true, false).inOrder()
        assertThat(fakeCameraGraph.activeSessionCount).isEqualTo(0)
    }

    @Test
    fun miniLatency_flashRequired_withFlashTypeTorchAndNoQuirk_shouldLock3AForCapture(): Unit =
        runTest {
            withFlashTypeTorch_shouldLock3AAsNeeded(
                capturePipeline,
                ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY,
                ImageCapture.FLASH_MODE_ON,
                shouldLock3AForCapture = true,
            )
        }

    @Test
    fun miniLatency_flashRequired_withFlashTypeTorchAndQuirk_shouldNotLock3A(): Unit = runTest {
        capturePipeline =
            createCapturePipeline(useTorchAsFlash = createUseTorchAsFlash(forceEnable = true))

        withFlashTypeTorch_shouldLock3AAsNeeded(
            capturePipeline,
            ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY,
            ImageCapture.FLASH_MODE_ON,
            shouldLock3A = false,
        )
    }

    @Test
    fun miniLatency_flashRequired_withFlashTypeTorchAndQuirk_worksViaTimeoutWithout3aConverge():
        Unit = runTest {
        capturePipeline =
            createCapturePipeline(useTorchAsFlash = createUseTorchAsFlash(forceEnable = true))

        withFlashTypeTorch_shouldLock3AAsNeeded(
            capturePipeline,
            ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY,
            ImageCapture.FLASH_MODE_ON,
            shouldLock3A = false,
            simulate3aConvergence = false,
        )
    }

    @Test
    fun miniLatency_flashRequired_withFlashTypeTorchAndQuirk_listenerRemovedAfterTimeout(): Unit =
        runTest {
            capturePipeline =
                createCapturePipeline(useTorchAsFlash = createUseTorchAsFlash(forceEnable = true))
            val initialListenerSize = comboRequestListener.listenerHolders.size

            withFlashTypeTorch_shouldLock3AAsNeeded(
                capturePipeline,
                ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY,
                ImageCapture.FLASH_MODE_ON,
                shouldLock3A = false,
                simulate3aConvergence = false,
            )

            assertThat(comboRequestListener.listenerHolders.size).isEqualTo(initialListenerSize)
        }

    @Test
    fun maxQuality_flashOffWithFlashTypeTorchAndNoQuirk_shouldLock3A(): Unit = runTest {
        withFlashTypeTorch_shouldLock3AAsNeeded(
            capturePipeline,
            ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY,
            ImageCapture.FLASH_MODE_OFF,
            shouldLock3AForCapture = false,
        )
    }

    @Test
    fun maxQuality_withFlashTypeTorch_shouldLock3AForCapture(): Unit = runTest {
        withFlashTypeTorch_shouldLock3AAsNeeded(
            capturePipeline,
            ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY,
            ImageCapture.FLASH_MODE_ON,
            shouldLock3AForCapture = true,
        )
    }

    @Test
    fun maxQuality_withFlashTypeTorchAndQuirk_shouldLock3A(): Unit = runTest {
        capturePipeline =
            createCapturePipeline(useTorchAsFlash = createUseTorchAsFlash(forceEnable = true))

        withFlashTypeTorch_shouldLock3AAsNeeded(
            capturePipeline,
            ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY,
            ImageCapture.FLASH_MODE_ON,
        )
    }

    /**
     * Tests whether 3A is locked or AE pre-capture is triggered (i.e. lock3AForCapture) for image
     * captures with flash type torch based on requirements.
     *
     * @param shouldLock3AForCapture Whether capture-specific 3A locking should be used which uses
     *   AE pre-capture. This is not used in most workaround cases (thus false by default) while
     *   still used in a few safer cases.
     * @param shouldLock3A Whether 3A should be locked. No 3A locking may be required for minimum
     *   latency image capture mode. By default, this value depends on [imageCaptureMode] and
     *   [shouldLock3AForCapture].
     * @param simulate3aConvergence Whether 3A convergence should be simulated, true by default.
     */
    private suspend fun TestScope.withFlashTypeTorch_shouldLock3AAsNeeded(
        capturePipeline: CapturePipeline,
        imageCaptureMode: Int,
        flashMode: Int,
        shouldLock3AForCapture: Boolean = false,
        shouldLock3A: Boolean =
            imageCaptureMode == ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY &&
                !shouldLock3AForCapture,
        simulate3aConvergence: Boolean = true,
    ) {
        // Arrange.
        val requestList = mutableListOf<Request>()
        fakeCameraGraphSession.requestHandler = { requests -> requestList.addAll(requests) }

        if (simulate3aConvergence) {
            comboRequestListener.simulate3aConvergence()
        }

        // Act.
        capturePipeline.submitStillCaptures(
            configs = listOf(singleConfig),
            requestTemplate = RequestTemplate(CameraDevice.TEMPLATE_STILL_CAPTURE),
            sessionConfigOptions = MutableOptionsBundle.create(),
            captureMode = imageCaptureMode,
            flashMode = flashMode,
            flashType = ImageCapture.FLASH_TYPE_USE_TORCH_AS_FLASH,
        )

        // Assert 1, should call lock3A, but not call unlock3A (before capturing is finished).
        if (shouldLock3A) {
            assertThat(fakeCameraGraphSession.lock3ASemaphore.tryAcquire(this)).isTrue()
        } else {
            assertThat(fakeCameraGraphSession.lock3ASemaphore.tryAcquire(this)).isFalse()
        }

        if (shouldLock3AForCapture) {
            assertThat(fakeCameraGraphSession.lock3AForCaptureSemaphore.tryAcquire(this)).isTrue()
        } else {
            assertThat(fakeCameraGraphSession.lock3AForCaptureSemaphore.tryAcquire(this)).isFalse()
        }

        // Shouldn't unlock util the capture request is submitted.
        assertThat(fakeCameraGraphSession.unlock3ASemaphore.tryAcquire(this)).isFalse()
        assertThat(fakeCameraGraphSession.unlock3APostCaptureSemaphore.tryAcquire(this)).isFalse()

        // Complete the capture request.
        assertThat(fakeCameraGraphSession.submitSemaphore.tryAcquire(this)).isTrue()
        requestList.complete()

        advanceUntilIdle()

        // Assert 2, should call unlock3A as required.
        if (shouldLock3A) {
            assertThat(fakeCameraGraphSession.unlock3ASemaphore.tryAcquire(this)).isTrue()
        } else {
            assertThat(fakeCameraGraphSession.unlock3ASemaphore.tryAcquire(this)).isFalse()
        }

        if (shouldLock3AForCapture) {
            assertThat(fakeCameraGraphSession.unlock3APostCaptureSemaphore.tryAcquire(this))
                .isTrue()
        } else {
            assertThat(fakeCameraGraphSession.unlock3APostCaptureSemaphore.tryAcquire(this))
                .isFalse()
        }
    }

    @Test
    fun miniLatency_withFlashTypeTorch_shouldNotLock3A(): Unit = runTest {
        // Act.
        capturePipeline
            .submitStillCaptures(
                configs = listOf(singleConfig),
                requestTemplate = RequestTemplate(CameraDevice.TEMPLATE_STILL_CAPTURE),
                sessionConfigOptions = MutableOptionsBundle.create(),
                captureMode = ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY,
                flashMode = ImageCapture.FLASH_MODE_OFF,
                flashType = ImageCapture.FLASH_TYPE_USE_TORCH_AS_FLASH,
            )
            .awaitAllWithTimeout()

        // Assert, there is no invocation on lock3A().
        assertThat(fakeCameraGraphSession.lock3ASemaphore.tryAcquire(this)).isFalse()
    }

    @Test
    fun withFlashTypeTorch_torchAlreadyOn_skipTurnOnTorch(): Unit = runTest {
        // Arrange.
        // Ensure the torch is already turned on before capturing.
        torchControl.setTorchAsync(true)
        assertThat(fakeRequestControl.setTorchSemaphore.tryAcquire(this)).isTrue()

        // Act.
        capturePipeline
            .submitStillCaptures(
                configs = listOf(singleConfig),
                requestTemplate = RequestTemplate(CameraDevice.TEMPLATE_STILL_CAPTURE),
                sessionConfigOptions = MutableOptionsBundle.create(),
                captureMode = ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY,
                flashMode = ImageCapture.FLASH_MODE_ON,
                flashType = ImageCapture.FLASH_TYPE_USE_TORCH_AS_FLASH,
            )
            .awaitAllWithTimeout()

        // Assert, there is no invocation on setTorch().
        assertThat(fakeRequestControl.setTorchSemaphore.tryAcquire(this)).isFalse()
    }

    @Test
    fun miniLatency_shouldNotAePreCapture(): Unit = runTest {
        // Act.
        capturePipeline
            .submitStillCaptures(
                configs = listOf(singleConfig),
                requestTemplate = RequestTemplate(CameraDevice.TEMPLATE_STILL_CAPTURE),
                sessionConfigOptions = MutableOptionsBundle.create(),
                captureMode = ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY,
                flashMode = ImageCapture.FLASH_MODE_OFF,
                flashType = ImageCapture.FLASH_TYPE_ONE_SHOT_FLASH,
            )
            .awaitAllWithTimeout()

        // Assert, there is only 1 single capture request.
        assertThat(fakeCameraGraphSession.lock3AForCaptureSemaphore.tryAcquire(this)).isFalse()
    }

    @Test
    fun submitZslCaptureRequests_withZslTemplate_templateZeroShutterLagSent(): Unit = runTest {
        // Arrange.
        val requestList = mutableListOf<Request>()
        fakeCameraGraphSession.requestHandler = { requests ->
            requestList.addAll(requests)
            requests.complete()
        }
        val imageCaptureConfig =
            CaptureConfig.Builder().let {
                it.addSurface(fakeDeferrableSurface)
                it.templateType = CameraDevice.TEMPLATE_ZERO_SHUTTER_LAG
                it.build()
            }
        configureZslControl()

        // Act.
        capturePipeline
            .submitStillCaptures(
                listOf(imageCaptureConfig),
                RequestTemplate(CameraDevice.TEMPLATE_ZERO_SHUTTER_LAG),
                MutableOptionsBundle.create(),
                captureMode = ImageCapture.CAPTURE_MODE_ZERO_SHUTTER_LAG,
                flashMode = ImageCapture.FLASH_MODE_OFF,
                flashType = ImageCapture.FLASH_TYPE_ONE_SHOT_FLASH,
            )
            .awaitAllWithTimeout()
        advanceUntilIdle()

        // Assert.
        val request = requestList.single()
        assertThat(request.streams.single()).isEqualTo(fakeStreamId)
        assertThat(request.template)
            .isEqualTo(RequestTemplate(CameraDevice.TEMPLATE_ZERO_SHUTTER_LAG))
    }

    @Test
    fun submitZslCaptureRequests_withNoTemplate_templateStillPictureSent(): Unit = runTest {
        // Arrange.
        val requestList = mutableListOf<Request>()
        fakeCameraGraphSession.requestHandler = { requests ->
            requestList.addAll(requests)
            requests.complete()
        }
        val imageCaptureConfig =
            CaptureConfig.Builder().let {
                it.addSurface(fakeDeferrableSurface)
                it.build()
            }
        configureZslControl()

        // Act.
        capturePipeline
            .submitStillCaptures(
                listOf(imageCaptureConfig),
                RequestTemplate(CameraDevice.TEMPLATE_PREVIEW),
                MutableOptionsBundle.create(),
                captureMode = ImageCapture.CAPTURE_MODE_ZERO_SHUTTER_LAG,
                flashMode = ImageCapture.FLASH_MODE_OFF,
                flashType = ImageCapture.FLASH_TYPE_ONE_SHOT_FLASH,
            )
            .awaitAllWithTimeout()

        // Assert.
        val request = requestList.single()
        assertThat(request.streams.single()).isEqualTo(fakeStreamId)
        assertThat(request.template).isEqualTo(RequestTemplate(CameraDevice.TEMPLATE_STILL_CAPTURE))
    }

    @Test
    fun submitZslCaptureRequests_withZslDisabledByUseCaseConfig_templateStillPictureSent(): Unit =
        runTest {
            // Arrange.
            val requestList = mutableListOf<Request>()
            fakeCameraGraphSession.requestHandler = { requests ->
                requestList.addAll(requests)
                requests.complete()
            }
            val imageCaptureConfig =
                CaptureConfig.Builder().let {
                    it.addSurface(fakeDeferrableSurface)
                    it.templateType = CameraDevice.TEMPLATE_ZERO_SHUTTER_LAG
                    it.build()
                }
            configureZslControl()
            fakeZslControl.setZslDisabledByUserCaseConfig(true)

            // Act.
            capturePipeline
                .submitStillCaptures(
                    listOf(imageCaptureConfig),
                    RequestTemplate(CameraDevice.TEMPLATE_ZERO_SHUTTER_LAG),
                    MutableOptionsBundle.create(),
                    captureMode = ImageCapture.CAPTURE_MODE_ZERO_SHUTTER_LAG,
                    flashMode = ImageCapture.FLASH_MODE_OFF,
                    flashType = ImageCapture.FLASH_TYPE_ONE_SHOT_FLASH,
                )
                .awaitAllWithTimeout()

            // Assert.
            val request = requestList.single()
            assertThat(request.streams.single()).isEqualTo(fakeStreamId)
            assertThat(request.template)
                .isEqualTo(RequestTemplate(CameraDevice.TEMPLATE_STILL_CAPTURE))
        }

    @Test
    fun submitZslCaptureRequests_withZslDisabledByFlashMode_templateStillPictureSent(): Unit =
        runTest {
            // Arrange.
            val requestList = mutableListOf<Request>()
            fakeCameraGraphSession.requestHandler = { requests ->
                requestList.addAll(requests)
                requests.complete()
            }
            val imageCaptureConfig =
                CaptureConfig.Builder().let {
                    it.addSurface(fakeDeferrableSurface)
                    it.templateType = CameraDevice.TEMPLATE_ZERO_SHUTTER_LAG
                    it.build()
                }
            configureZslControl()
            fakeZslControl.setZslDisabledByFlashMode(true)

            // Act.
            capturePipeline
                .submitStillCaptures(
                    listOf(imageCaptureConfig),
                    RequestTemplate(CameraDevice.TEMPLATE_ZERO_SHUTTER_LAG),
                    MutableOptionsBundle.create(),
                    captureMode = ImageCapture.CAPTURE_MODE_ZERO_SHUTTER_LAG,
                    flashMode = ImageCapture.FLASH_MODE_OFF,
                    flashType = ImageCapture.FLASH_TYPE_ONE_SHOT_FLASH,
                )
                .awaitAllWithTimeout()

            // Assert.
            val request = requestList.single()
            assertThat(request.streams.single()).isEqualTo(fakeStreamId)
            assertThat(request.template)
                .isEqualTo(RequestTemplate(CameraDevice.TEMPLATE_STILL_CAPTURE))
        }

    private fun configureZslControl() {
        val fakeImageProxy: ImageProxy = mock()
        val fakeCaptureResult =
            CaptureResultAdapter(FakeRequestMetadata(), CameraFrameNumber(1), FakeFrameInfo())
        val fakeImageInfo = CameraCaptureResultImageInfo(fakeCaptureResult)
        val fakeImage: Image = mock()
        whenever(fakeImageProxy.imageInfo).thenReturn(fakeImageInfo)
        whenever(fakeImageProxy.image).thenReturn(fakeImage)
        fakeZslControl.imageProxyToDequeue = fakeImageProxy
    }

    @Test
    fun captureFailure_taskShouldFailure(): Unit = runTest {
        // Arrange.
        fakeCameraGraphSession.requestHandler = { requests ->
            requests.forEach { request ->
                // Callback capture fail immediately.
                request.listeners.forEach {
                    val requestMetadata = FakeRequestMetadata()
                    val frameNumber = CameraFrameNumber(100L)
                    it.onFailed(
                        requestMetadata = requestMetadata,
                        frameNumber = frameNumber,
                        requestFailure = FakeRequestFailure(requestMetadata, frameNumber),
                    )
                }
            }
        }

        // Act.
        val resultDeferredList =
            capturePipeline.submitStillCaptures(
                configs = listOf(singleConfig),
                requestTemplate = RequestTemplate(CameraDevice.TEMPLATE_STILL_CAPTURE),
                sessionConfigOptions = MutableOptionsBundle.create(),
                captureMode = ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY,
                flashMode = ImageCapture.FLASH_MODE_OFF,
                flashType = ImageCapture.FLASH_TYPE_ONE_SHOT_FLASH,
            )

        // Assert.
        advanceUntilIdle()
        val exception =
            assertFailsWith(ImageCaptureException::class) {
                resultDeferredList.awaitAllWithTimeout()
            }
        assertThat(exception.imageCaptureError).isEqualTo(ImageCapture.ERROR_CAPTURE_FAILED)
    }

    @Test
    fun captureCancel_taskShouldFailureWithCAMERA_CLOSED(): Unit = runTest {
        // Arrange.
        fakeCameraGraphSession.requestHandler = { requests ->
            requests.forEach { request ->
                // Callback capture abort immediately.
                request.listeners.forEach { it.onAborted(singleRequest) }
            }
        }

        // Act.
        val resultDeferredList =
            capturePipeline.submitStillCaptures(
                configs = listOf(singleConfig),
                requestTemplate = RequestTemplate(CameraDevice.TEMPLATE_STILL_CAPTURE),
                sessionConfigOptions = MutableOptionsBundle.create(),
                captureMode = ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY,
                flashMode = ImageCapture.FLASH_MODE_OFF,
                flashType = ImageCapture.FLASH_TYPE_ONE_SHOT_FLASH,
            )

        // Assert.
        advanceUntilIdle()
        val exception =
            Assert.assertThrows(ExecutionException::class.java) {
                Futures.allAsList(resultDeferredList.map { it.asListenableFuture() })
                    .get(2, TimeUnit.SECONDS)
            }
        Assert.assertTrue(exception.cause is ImageCaptureException)
        assertThat((exception.cause as ImageCaptureException).imageCaptureError)
            .isEqualTo(ImageCapture.ERROR_CAMERA_CLOSED)
    }

    @Test
    fun captureRequestSequenceAborted_taskShouldFailWithCAMERA_CLOSED(): Unit = runTest {
        // Arrange.
        fakeCameraGraphSession.requestHandler = { requests ->
            requests.forEach { request ->
                val requestMetadata = FakeRequestMetadata()
                request.listeners.forEach { it.onRequestSequenceAborted(requestMetadata) }
            }
        }

        // Act.
        val resultDeferredList =
            capturePipeline.submitStillCaptures(
                configs = listOf(singleConfig),
                requestTemplate = RequestTemplate(CameraDevice.TEMPLATE_STILL_CAPTURE),
                sessionConfigOptions = MutableOptionsBundle.create(),
                captureMode = ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY,
                flashMode = ImageCapture.FLASH_MODE_OFF,
                flashType = ImageCapture.FLASH_TYPE_ONE_SHOT_FLASH,
            )

        // Assert.
        advanceUntilIdle()
        val exception =
            assertFailsWith(ImageCaptureException::class) {
                resultDeferredList.awaitAllWithTimeout()
            }
        assertThat(exception.imageCaptureError).isEqualTo(ImageCapture.ERROR_CAMERA_CLOSED)
    }

    @Test
    fun captureRequestTotalResultThenFailed_dispatchesBufferLostOnce(): Unit = runTest {
        // Arrange: simulate an extension internal retry failing after attempt 1 already dispatched
        // onTotalCaptureResult. completeSignal already succeeded, so CaptureNode must still be
        // notified once via onCaptureBufferLost.
        val bufferLostIds = mutableListOf<Int>()
        val captureConfig =
            CaptureConfig.Builder()
                .apply {
                    addSurface(fakeDeferrableSurface)
                    setId(42)
                    addCameraCaptureCallback(
                        object : CameraCaptureCallback() {
                            override fun onCaptureBufferLost(captureConfigId: Int) {
                                bufferLostIds.add(captureConfigId)
                            }
                        }
                    )
                }
                .build()
        lateinit var submittedRequest: Request
        fakeCameraGraphSession.requestHandler = { requests ->
            submittedRequest = requests.single()
        }

        // Act.
        val deferred =
            capturePipeline
                .submitStillCaptures(
                    configs = listOf(captureConfig),
                    requestTemplate = RequestTemplate(CameraDevice.TEMPLATE_STILL_CAPTURE),
                    sessionConfigOptions = MutableOptionsBundle.create(),
                    captureMode = ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY,
                    flashMode = ImageCapture.FLASH_MODE_OFF,
                    flashType = ImageCapture.FLASH_TYPE_ONE_SHOT_FLASH,
                )
                .single()
        assertThat(fakeCameraGraphSession.submitSemaphore.tryAcquire(this)).isTrue()

        val requestMetadata = FakeRequestMetadata()
        val frameNumber = CameraFrameNumber(1L)
        val frameInfo = FakeFrameInfo(requestMetadata = requestMetadata)
        submittedRequest.listeners.forEach {
            it.onTotalCaptureResult(requestMetadata, frameNumber, frameInfo)
            it.onComplete(requestMetadata, frameNumber, frameInfo)
        }
        advanceUntilIdle()
        deferred.await()

        // A late failure alone must notify CaptureNode; without the fix this list remains empty.
        submittedRequest.listeners.forEach {
            it.onFailed(
                requestMetadata,
                frameNumber,
                FakeRequestFailure(requestMetadata, frameNumber),
            )
        }
        advanceUntilIdle()
        assertThat(bufferLostIds).containsExactly(42)

        // Duplicate late failures or subsequent onBufferLost must not dispatch a second time.
        submittedRequest.listeners.forEach {
            it.onFailed(
                requestMetadata,
                frameNumber,
                FakeRequestFailure(requestMetadata, frameNumber),
            )
            it.onBufferLost(requestMetadata, frameNumber, fakeStreamId, OutputId(0))
        }
        advanceUntilIdle()

        // Assert.
        assertThat(bufferLostIds).containsExactly(42)
    }

    @Test
    fun captureRequestTotalResultThenBufferLostThenFailed_dispatchesBufferLostOnlyOnce(): Unit =
        runTest {
            val bufferLostIds = mutableListOf<Int>()
            val captureConfig =
                CaptureConfig.Builder()
                    .apply {
                        addSurface(fakeDeferrableSurface)
                        setId(43)
                        addCameraCaptureCallback(
                            object : CameraCaptureCallback() {
                                override fun onCaptureBufferLost(captureConfigId: Int) {
                                    bufferLostIds.add(captureConfigId)
                                }
                            }
                        )
                    }
                    .build()
            lateinit var submittedRequest: Request
            fakeCameraGraphSession.requestHandler = { requests ->
                submittedRequest = requests.single()
            }

            val deferred =
                capturePipeline
                    .submitStillCaptures(
                        configs = listOf(captureConfig),
                        requestTemplate = RequestTemplate(CameraDevice.TEMPLATE_STILL_CAPTURE),
                        sessionConfigOptions = MutableOptionsBundle.create(),
                        captureMode = ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY,
                        flashMode = ImageCapture.FLASH_MODE_OFF,
                        flashType = ImageCapture.FLASH_TYPE_ONE_SHOT_FLASH,
                    )
                    .single()
            assertThat(fakeCameraGraphSession.submitSemaphore.tryAcquire(this)).isTrue()

            val requestMetadata = FakeRequestMetadata()
            val frameNumber = CameraFrameNumber(2L)
            val frameInfo = FakeFrameInfo(requestMetadata = requestMetadata)
            submittedRequest.listeners.forEach {
                it.onTotalCaptureResult(requestMetadata, frameNumber, frameInfo)
                it.onComplete(requestMetadata, frameNumber, frameInfo)
                it.onBufferLost(requestMetadata, frameNumber, fakeStreamId, OutputId(0))
                it.onFailed(
                    requestMetadata,
                    frameNumber,
                    FakeRequestFailure(requestMetadata, frameNumber),
                )
            }
            advanceUntilIdle()
            deferred.await()

            assertThat(bufferLostIds).containsExactly(43)
        }

    @Test
    fun lock3AForCaptureStalled_timesOutAndReleasesSessionToSubmitCapture(): Unit = runTest {
        // Arrange: simulate a stalled HAL where lock3AForCapture never completes.
        fakeCameraGraphSession.lock3AForCaptureResult = CompletableDeferred()

        // Act.
        val resultDeferredList =
            capturePipeline.submitStillCaptures(
                configs = listOf(singleConfig),
                requestTemplate = RequestTemplate(CameraDevice.TEMPLATE_STILL_CAPTURE),
                sessionConfigOptions = MutableOptionsBundle.create(),
                captureMode = ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY,
                flashMode = ImageCapture.FLASH_MODE_ON,
                flashType = ImageCapture.FLASH_TYPE_ONE_SHOT_FLASH,
            )

        // Assert: timeout unblocks pre-capture, submits the request, and closes the session.
        advanceUntilIdle()
        resultDeferredList.awaitAllWithTimeout()
        assertThat(fakeCameraGraphSession.lock3AForCaptureSemaphore.tryAcquire(this)).isTrue()
        assertThat(fakeCameraGraphSession.submitSemaphore.tryAcquire(this)).isTrue()
        assertThat(fakeCameraGraph.activeSessionCount).isEqualTo(0)
    }

    @Test
    fun waitForResultTimeout_removesListenerAndClosesSignal(): Unit = runTest {
        // Act: FLASH_MODE_AUTO awaits getFrameMetadata() -> waitForResult() when no frames arrive.
        val resultDeferredList =
            capturePipeline.submitStillCaptures(
                configs = listOf(singleConfig),
                requestTemplate = RequestTemplate(CameraDevice.TEMPLATE_STILL_CAPTURE),
                sessionConfigOptions = MutableOptionsBundle.create(),
                captureMode = ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY,
                flashMode = ImageCapture.FLASH_MODE_AUTO,
                flashType = ImageCapture.FLASH_TYPE_ONE_SHOT_FLASH,
            )

        advanceUntilIdle()
        resultDeferredList.awaitAllWithTimeout()

        // Assert: ResultListener was removed from comboRequestListener after timeout and no active
        // child jobs remain in sequentialScope.
        assertThat(comboRequestListener.listenerHolders).isEmpty()
        assertThat(fakeUseCaseThreads.sequentialScope.coroutineContext[Job]!!.children.count())
            .isEqualTo(0)

        // Verify ResultListener#close completes result with null and ignores subsequent frames.
        val listener = ResultListener(timeLimitNs = 0L) { true }
        assertThat(listener.result.isCompleted).isFalse()
        listener.close()
        assertThat(listener.result.isCompleted).isTrue()
        assertThat(listener.result.await()).isNull()
        listener.onTotalCaptureResult(FakeRequestMetadata(), CameraFrameNumber(1), FakeFrameInfo())
        assertThat(listener.result.await()).isNull()
    }

    @Test
    fun stillCaptureWithFlashStopRepeatingQuirk_shouldStopRepeatingTemporarily() = runTest {
        // Arrange
        ReflectionHelpers.setStaticField(Build::class.java, "MANUFACTURER", "SAMSUNG")
        ReflectionHelpers.setStaticField(Build::class.java, "MODEL", "SM-A716")

        val submittedRequestList = mutableListOf<Request>()
        fakeCameraGraphSession.requestHandler = { requests ->
            submittedRequestList.addAll(requests)
        }
        fakeUseCaseCameraState.updateAsync(streams = setOf(StreamId(0)))

        // Act.
        capturePipeline.submitStillCaptures(
            configs =
                listOf(
                    CaptureConfig.Builder()
                        .apply {
                            addSurface(fakeDeferrableSurface)
                            implementationOptions =
                                CaptureRequestOptions.Builder()
                                    .apply {
                                        setCaptureRequestOption(
                                            CONTROL_AE_MODE,
                                            CONTROL_AE_MODE_ON_ALWAYS_FLASH,
                                        )
                                    }
                                    .build()
                        }
                        .build()
                ),
            requestTemplate = RequestTemplate(CameraDevice.TEMPLATE_STILL_CAPTURE),
            sessionConfigOptions = MutableOptionsBundle.create(),
            captureMode = ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY,
            flashMode = ImageCapture.FLASH_MODE_ON,
            flashType = ImageCapture.FLASH_TYPE_ONE_SHOT_FLASH,
        )

        // Assert, stopRepeating -> submit -> startRepeating flow should be used.
        assertThat(fakeCameraGraphSession.stopRepeatingSemaphore.tryAcquire(this)).isTrue()

        assertThat(fakeCameraGraphSession.submitSemaphore.tryAcquire(this)).isTrue()

        // Completing the submitted capture request.
        submittedRequestList.complete()

        assertThat(fakeCameraGraphSession.repeatingRequestSemaphore.tryAcquire(this)).isTrue()
    }

    @Test
    fun stillCaptureWithFlashStopRepeatingQuirkNotEnabled_shouldNotStopRepeating() = runTest {
        // Arrange
        val submittedRequestList = mutableListOf<Request>()
        fakeCameraGraphSession.requestHandler = { requests ->
            submittedRequestList.addAll(requests)
        }
        fakeUseCaseCameraState.updateAsync(streams = setOf(StreamId(0)))

        // Act.
        capturePipeline.submitStillCaptures(
            configs =
                listOf(
                    CaptureConfig.Builder()
                        .apply {
                            addSurface(fakeDeferrableSurface)
                            implementationOptions =
                                CaptureRequestOptions.Builder()
                                    .apply {
                                        setCaptureRequestOption(
                                            CONTROL_AE_MODE,
                                            CONTROL_AE_MODE_ON_ALWAYS_FLASH,
                                        )
                                    }
                                    .build()
                        }
                        .build()
                ),
            requestTemplate = RequestTemplate(CameraDevice.TEMPLATE_STILL_CAPTURE),
            sessionConfigOptions = MutableOptionsBundle.create(),
            captureMode = ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY,
            flashMode = ImageCapture.FLASH_MODE_ON,
            flashType = ImageCapture.FLASH_TYPE_ONE_SHOT_FLASH,
        )

        // Assert, repeating should not be stopped when quirk not enabled.
        assertThat(fakeCameraGraphSession.stopRepeatingSemaphore.tryAcquire(this)).isFalse()

        assertThat(fakeCameraGraphSession.submitSemaphore.tryAcquire(this)).isTrue()

        // Resetting repeatingRequestSemaphore because startRepeating can be called before
        fakeCameraGraphSession.repeatingRequestSemaphore = Semaphore(0)

        // Completing the submitted capture request.
        submittedRequestList.complete()

        assertThat(fakeCameraGraphSession.repeatingRequestSemaphore.tryAcquire(this)).isFalse()
    }

    @Test
    fun torchAsFlash_torchCorrection_shouldTurnsTorchOffOn(): Unit = runTest {
        torchStateCorrectionTest(ImageCapture.FLASH_TYPE_USE_TORCH_AS_FLASH)
    }

    @Test
    fun defaultCapture_torchCorrection_shouldTurnsTorchOffOn(): Unit = runTest {
        torchStateCorrectionTest(ImageCapture.FLASH_TYPE_ONE_SHOT_FLASH)
    }

    private suspend fun TestScope.torchStateCorrectionTest(flashType: Int) {
        // Arrange.
        torchControl.setTorchAsync(torch = true).join()
        verifyTorchState(true)

        val requestList = mutableListOf<Request>()
        fakeCameraGraphSession.requestHandler = { requests -> requestList.addAll(requests) }
        val capturePipelineTorchCorrection =
            CapturePipelineTorchCorrection(
                cameraProperties = FakeCameraProperties(),
                capturePipelineImplProvider = { capturePipeline },
                torchControl = torchControl,
            )

        // Act.
        capturePipelineTorchCorrection.submitStillCaptures(
            configs = listOf(singleConfig),
            requestTemplate = RequestTemplate(CameraDevice.TEMPLATE_STILL_CAPTURE),
            sessionConfigOptions = MutableOptionsBundle.create(),
            captureMode = ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY,
            flashMode = ImageCapture.FLASH_MODE_ON,
            flashType = flashType,
        )

        assertThat(fakeCameraGraphSession.submitSemaphore.tryAcquire(this)).isTrue()
        assertThat(fakeRequestControl.setTorchSemaphore.tryAcquire(this)).isFalse()
        // Complete the capture request.
        requestList.complete()

        // Assert, the Torch should be turned off, and then turned on.
        verifyTorchState(false)
        verifyTorchState(true)
        // No more invocation to set Torch mode.
        assertThat(fakeRequestControl.torchUpdateEventList.size).isEqualTo(0)
    }

    private fun TestScope.verifyTorchState(state: Boolean) {
        assertThat(fakeRequestControl.setTorchSemaphore.tryAcquire(this)).isTrue()
        assertThat(fakeRequestControl.torchUpdateEventList.removeFirstKt() == state).isTrue()
    }

    // TODO(b/326170400): port torch related precapture tests

    @Test
    fun lock3aTriggered_whenScreenFlashPreCaptureCalled() = runTest {
        capturePipeline.invokeScreenFlashPreCaptureTasks(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)

        assertThat(fakeCameraGraphSession.lock3AForCaptureSemaphore.tryAcquire(this)).isTrue()
    }

    @Test
    fun lock3aTriggeredAfterTimeout_whenScreenFlashApplyNotCompleted() = runTest {
        screenFlash.setApplyCompletedInstantly(false)

        capturePipeline.invokeScreenFlashPreCaptureTasks(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)

        assertThat(fakeCameraGraphSession.virtualTimeAtLock3AForCapture)
            .isEqualTo(
                TimeUnit.SECONDS.toMillis(ImageCapture.SCREEN_FLASH_UI_APPLY_TIMEOUT_SECONDS)
            )
    }

    @Test
    fun afNotTriggered_whenScreenFlashPreCaptureCalledWithMinimizeLatency() = runTest {
        capturePipeline.invokeScreenFlashPreCaptureTasks(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)

        assumeTrue(fakeCameraGraphSession.lock3AForCaptureSemaphore.tryAcquire(this))
        assertThat(fakeCameraGraphSession.triggerAfAtLock3AForCapture).isFalse()
    }

    @Test
    fun waitsForAwb_whenScreenFlashPreCaptureCalledWithMinimizeLatency() = runTest {
        capturePipeline.invokeScreenFlashPreCaptureTasks(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)

        assumeTrue(fakeCameraGraphSession.lock3AForCaptureSemaphore.tryAcquire(this))
        assertThat(fakeCameraGraphSession.waitForAwbAtLock3AForCapture).isTrue()
    }

    @Test
    fun afTriggered_whenScreenFlashPreCaptureCalledWithMaximumQuality() = runTest {
        capturePipeline.invokeScreenFlashPreCaptureTasks(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)

        assumeTrue(fakeCameraGraphSession.lock3AForCaptureSemaphore.tryAcquire(this))
        assertThat(fakeCameraGraphSession.triggerAfAtLock3AForCapture).isTrue()
    }

    @Test
    fun screenFlashClearInvokedInMainThread_whenScreenFlashPostCaptureCalled() = runTest {
        capturePipeline.invokeScreenFlashPostCaptureTasks(
            ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY
        )

        assertThat(screenFlash.lastClearThreadLooper).isEqualTo(Looper.getMainLooper())
    }

    // TODO(b/326170400): port torch related postcapture tests

    @Test
    fun unlock3aTriggered_whenPostCaptureCalled() = runTest {
        capturePipeline.invokeScreenFlashPostCaptureTasks(
            ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY
        )

        assertThat(fakeCameraGraphSession.unlock3APostCaptureSemaphore.tryAcquire(this)).isTrue()
    }

    @Test
    fun doesNotCancelAf_whenPostCaptureCalledWithMinimizeLatency() = runTest {
        capturePipeline.invokeScreenFlashPostCaptureTasks(
            ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY
        )

        assumeTrue(fakeCameraGraphSession.unlock3APostCaptureSemaphore.tryAcquire(this))
        assertThat(fakeCameraGraphSession.cancelAfAtUnlock3AForCapture).isFalse()
    }

    @Test
    fun cancelsAf_whenPostCaptureCalledWithMaximumQuality() = runTest {
        capturePipeline.invokeScreenFlashPostCaptureTasks(
            ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY
        )

        assumeTrue(fakeCameraGraphSession.unlock3APostCaptureSemaphore.tryAcquire(this))
        assertThat(fakeCameraGraphSession.cancelAfAtUnlock3AForCapture).isTrue()
    }

    @Test
    fun screenFlashApplyInvoked_whenStillCaptureSubmittedWithScreenFlash() = runTest {
        capturePipeline
            .submitStillCaptures(
                configs = listOf(singleConfig),
                requestTemplate = RequestTemplate(CameraDevice.TEMPLATE_STILL_CAPTURE),
                sessionConfigOptions = MutableOptionsBundle.create(),
                captureMode = ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY,
                flashMode = ImageCapture.FLASH_MODE_SCREEN,
                flashType = ImageCapture.FLASH_TYPE_ONE_SHOT_FLASH,
            )
            .joinAll()

        assertThat(screenFlash.lastApplyThreadLooper).isNotNull()
    }

    @Test
    fun mainCaptureRequestSubmitted_whenSubmittedWithScreenFlash() = runTest {
        capturePipeline
            .submitStillCaptures(
                configs = listOf(singleConfig),
                requestTemplate = RequestTemplate(CameraDevice.TEMPLATE_STILL_CAPTURE),
                sessionConfigOptions = MutableOptionsBundle.create(),
                captureMode = ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY,
                flashMode = ImageCapture.FLASH_MODE_SCREEN,
                flashType = ImageCapture.FLASH_TYPE_ONE_SHOT_FLASH,
            )
            .joinAll()

        assertThat(fakeCameraGraphSession.submitSemaphore.tryAcquire(this)).isTrue()
    }

    @Test
    fun screenFlashClearInvoked_whenStillCaptureSubmittedWithScreenFlash() = runTest {
        capturePipeline
            .submitStillCaptures(
                configs = listOf(singleConfig),
                requestTemplate = RequestTemplate(CameraDevice.TEMPLATE_STILL_CAPTURE),
                sessionConfigOptions = MutableOptionsBundle.create(),
                captureMode = ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY,
                flashMode = ImageCapture.FLASH_MODE_SCREEN,
                flashType = ImageCapture.FLASH_TYPE_ONE_SHOT_FLASH,
            )
            .joinAll()

        // submitStillCaptures method does not wait for post-capture to be completed, so need to
        // wait a little to ensure it is completed
        delay(1000)

        assertThat(screenFlash.awaitClear(3000)).isTrue()
    }

    @Test
    fun defaultCapture_flashOn_maintainsSingleSessionUntilPostCaptureCompletes() = runTest {
        val requestList = mutableListOf<Request>()
        fakeCameraGraphSession.requestHandler = { requests -> requestList.addAll(requests) }

        capturePipeline.submitStillCaptures(
            configs = listOf(singleConfig),
            requestTemplate = RequestTemplate(CameraDevice.TEMPLATE_STILL_CAPTURE),
            sessionConfigOptions = MutableOptionsBundle.create(),
            captureMode = ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY,
            flashMode = ImageCapture.FLASH_MODE_ON,
            flashType = ImageCapture.FLASH_TYPE_ONE_SHOT_FLASH,
        )

        assertThat(fakeCameraGraphSession.lock3AForCaptureSemaphore.tryAcquire(this)).isTrue()
        assertThat(fakeCameraGraphSession.submitSemaphore.tryAcquire(this)).isTrue()
        assertThat(fakeCameraGraph.sessionAcquireCount).isEqualTo(1)
        assertThat(fakeCameraGraph.activeSessionCount).isEqualTo(0)
        assertThat(fakeCameraGraph.sessionCloseCount).isEqualTo(1)
        assertThat(fakeCameraGraph.maxConcurrentSessions).isEqualTo(1)

        requestList.complete()
        advanceUntilIdle()

        assertThat(fakeCameraGraphSession.unlock3APostCaptureSemaphore.tryAcquire(this)).isTrue()
        assertThat(fakeCameraGraph.sessionAcquireCount).isEqualTo(2)
        assertThat(fakeCameraGraph.sessionCloseCount).isEqualTo(2)
        assertThat(fakeCameraGraph.activeSessionCount).isEqualTo(0)
        assertThat(fakeCameraGraph.maxConcurrentSessions).isEqualTo(1)
    }

    @Test
    fun torchAsFlashCapture_withRealRequestControl_maintainsSingleNonReentrantSession() = runTest {
        val realRequestControl = createRealRequestControl()
        state3AControl.requestControl = realRequestControl
        torchControl.requestControl = realRequestControl
        flashControl.requestControl = realRequestControl
        fakeUseCaseCameraState.updateAsync(streams = setOf(fakeStreamId)).await()
        advanceUntilIdle()

        val acquiresBeforeCapture = fakeCameraGraph.sessionAcquireCount
        val closesBeforeCapture = fakeCameraGraph.sessionCloseCount
        assertThat(fakeCameraGraph.activeSessionCount).isEqualTo(0)

        val requestList = mutableListOf<Request>()
        fakeCameraGraphSession.requestHandler = { requests -> requestList.addAll(requests) }

        capturePipeline.submitStillCaptures(
            configs = listOf(singleConfig),
            requestTemplate = RequestTemplate(CameraDevice.TEMPLATE_STILL_CAPTURE),
            sessionConfigOptions = MutableOptionsBundle.create(),
            captureMode = ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY,
            flashMode = ImageCapture.FLASH_MODE_ON,
            flashType = ImageCapture.FLASH_TYPE_USE_TORCH_AS_FLASH,
        )

        assertThat(fakeCameraGraphSession.lock3AForCaptureSemaphore.tryAcquire(this)).isTrue()
        assertThat(fakeCameraGraphSession.submitSemaphore.tryAcquire(this)).isTrue()
        assertThat(fakeCameraGraph.sessionAcquireCount - acquiresBeforeCapture).isEqualTo(1)
        assertThat(fakeCameraGraph.activeSessionCount).isEqualTo(0)
        assertThat(fakeCameraGraph.sessionCloseCount - closesBeforeCapture).isEqualTo(1)
        assertThat(fakeCameraGraph.maxConcurrentSessions).isEqualTo(1)

        requestList.complete()
        advanceUntilIdle()

        assertThat(fakeCameraGraphSession.unlock3APostCaptureSemaphore.tryAcquire(this)).isTrue()
        assertThat(fakeCameraGraph.sessionAcquireCount - acquiresBeforeCapture).isEqualTo(2)
        assertThat(fakeCameraGraph.sessionCloseCount - closesBeforeCapture).isEqualTo(2)
        assertThat(fakeCameraGraph.activeSessionCount).isEqualTo(0)
        assertThat(fakeCameraGraph.maxConcurrentSessions).isEqualTo(1)
    }

    @Test
    fun screenFlashCapture_withRealRequestControl_maintainsSingleNonReentrantSession() = runTest {
        val realRequestControl = createRealRequestControl()
        state3AControl.requestControl = realRequestControl
        torchControl.requestControl = realRequestControl
        flashControl.requestControl = realRequestControl
        fakeUseCaseCameraState.updateAsync(streams = setOf(fakeStreamId)).await()
        advanceUntilIdle()

        val acquiresBeforeCapture = fakeCameraGraph.sessionAcquireCount
        val closesBeforeCapture = fakeCameraGraph.sessionCloseCount
        assertThat(fakeCameraGraph.activeSessionCount).isEqualTo(0)

        val requestList = mutableListOf<Request>()
        fakeCameraGraphSession.requestHandler = { requests -> requestList.addAll(requests) }

        capturePipeline.submitStillCaptures(
            configs = listOf(singleConfig),
            requestTemplate = RequestTemplate(CameraDevice.TEMPLATE_STILL_CAPTURE),
            sessionConfigOptions = MutableOptionsBundle.create(),
            captureMode = ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY,
            flashMode = ImageCapture.FLASH_MODE_SCREEN,
            flashType = ImageCapture.FLASH_TYPE_ONE_SHOT_FLASH,
        )

        assertThat(fakeCameraGraphSession.lock3AForCaptureSemaphore.tryAcquire(this)).isTrue()
        assertThat(fakeCameraGraphSession.submitSemaphore.tryAcquire(this)).isTrue()
        assertThat(fakeCameraGraph.sessionAcquireCount - acquiresBeforeCapture).isEqualTo(1)
        assertThat(fakeCameraGraph.activeSessionCount).isEqualTo(0)
        assertThat(fakeCameraGraph.sessionCloseCount - closesBeforeCapture).isEqualTo(1)
        assertThat(fakeCameraGraph.maxConcurrentSessions).isEqualTo(1)

        requestList.complete()
        advanceUntilIdle()

        assertThat(fakeCameraGraphSession.unlock3APostCaptureSemaphore.tryAcquire(this)).isTrue()
        assertThat(fakeCameraGraph.sessionAcquireCount - acquiresBeforeCapture).isEqualTo(2)
        assertThat(fakeCameraGraph.sessionCloseCount - closesBeforeCapture).isEqualTo(2)
        assertThat(fakeCameraGraph.activeSessionCount).isEqualTo(0)
        assertThat(fakeCameraGraph.maxConcurrentSessions).isEqualTo(1)
    }

    @Test
    fun torchCorrection_withRealRequestControl_maintainsSingleNonReentrantSession() = runTest {
        val realRequestControl = createRealRequestControl()
        state3AControl.requestControl = realRequestControl
        torchControl.requestControl = realRequestControl
        flashControl.requestControl = realRequestControl
        fakeUseCaseCameraState.updateAsync(streams = setOf(fakeStreamId)).await()
        torchControl.setTorchAsync(torch = true).join()
        advanceUntilIdle()

        val acquiresBeforeCapture = fakeCameraGraph.sessionAcquireCount
        val closesBeforeCapture = fakeCameraGraph.sessionCloseCount
        assertThat(fakeCameraGraph.activeSessionCount).isEqualTo(0)

        val requestList = mutableListOf<Request>()
        fakeCameraGraphSession.requestHandler = { requests -> requestList.addAll(requests) }
        val capturePipelineTorchCorrection =
            CapturePipelineTorchCorrection(
                cameraProperties = FakeCameraProperties(),
                capturePipelineImplProvider = { capturePipeline },
                torchControl = torchControl,
            )

        capturePipelineTorchCorrection.submitStillCaptures(
            configs = listOf(singleConfig),
            requestTemplate = RequestTemplate(CameraDevice.TEMPLATE_STILL_CAPTURE),
            sessionConfigOptions = MutableOptionsBundle.create(),
            captureMode = ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY,
            flashMode = ImageCapture.FLASH_MODE_ON,
            flashType = ImageCapture.FLASH_TYPE_ONE_SHOT_FLASH,
        )

        assertThat(fakeCameraGraphSession.submitSemaphore.tryAcquire(this)).isTrue()
        assertThat(fakeCameraGraph.sessionAcquireCount - acquiresBeforeCapture).isEqualTo(1)
        assertThat(fakeCameraGraph.activeSessionCount).isEqualTo(0)
        assertThat(fakeCameraGraph.sessionCloseCount - closesBeforeCapture).isEqualTo(1)
        assertThat(fakeCameraGraph.maxConcurrentSessions).isEqualTo(1)

        requestList.complete()
        advanceUntilIdle()

        assertThat(fakeCameraGraph.sessionAcquireCount - acquiresBeforeCapture).isEqualTo(2)
        assertThat(fakeCameraGraph.sessionCloseCount - closesBeforeCapture).isEqualTo(2)
        assertThat(fakeCameraGraph.activeSessionCount).isEqualTo(0)
        assertThat(fakeCameraGraph.maxConcurrentSessions).isEqualTo(1)
    }

    @Test
    fun stopRepeatingQuirk_maintainsSingleSessionForStopSubmitAndRestartRepeating() = runTest {
        ReflectionHelpers.setStaticField(Build::class.java, "MANUFACTURER", "SAMSUNG")
        ReflectionHelpers.setStaticField(Build::class.java, "MODEL", "SM-A716")

        fakeUseCaseCameraState.updateAsync(streams = setOf(fakeStreamId)).await()
        advanceUntilIdle()

        val acquiresBeforeCapture = fakeCameraGraph.sessionAcquireCount
        val closesBeforeCapture = fakeCameraGraph.sessionCloseCount

        val submittedRequestList = mutableListOf<Request>()
        fakeCameraGraphSession.requestHandler = { requests ->
            submittedRequestList.addAll(requests)
        }

        capturePipeline.submitStillCaptures(
            configs =
                listOf(
                    CaptureConfig.Builder()
                        .apply {
                            addSurface(fakeDeferrableSurface)
                            implementationOptions =
                                CaptureRequestOptions.Builder()
                                    .apply {
                                        setCaptureRequestOption(
                                            CONTROL_AE_MODE,
                                            CONTROL_AE_MODE_ON_ALWAYS_FLASH,
                                        )
                                    }
                                    .build()
                        }
                        .build()
                ),
            requestTemplate = RequestTemplate(CameraDevice.TEMPLATE_STILL_CAPTURE),
            sessionConfigOptions = MutableOptionsBundle.create(),
            captureMode = ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY,
            flashMode = ImageCapture.FLASH_MODE_ON,
            flashType = ImageCapture.FLASH_TYPE_ONE_SHOT_FLASH,
        )

        assertThat(fakeCameraGraphSession.stopRepeatingSemaphore.tryAcquire(this)).isTrue()
        assertThat(fakeCameraGraphSession.submitSemaphore.tryAcquire(this)).isTrue()
        assertThat(fakeCameraGraph.sessionAcquireCount - acquiresBeforeCapture).isEqualTo(1)
        assertThat(fakeCameraGraph.activeSessionCount).isEqualTo(0)
        assertThat(fakeCameraGraph.sessionCloseCount - closesBeforeCapture).isEqualTo(1)

        submittedRequestList.complete()
        advanceUntilIdle()

        assertThat(fakeCameraGraphSession.repeatingRequestSemaphore.tryAcquire(this)).isTrue()
        assertThat(fakeCameraGraph.sessionAcquireCount - acquiresBeforeCapture).isEqualTo(2)
        assertThat(fakeCameraGraph.sessionCloseCount - closesBeforeCapture).isEqualTo(2)
        assertThat(fakeCameraGraph.activeSessionCount).isEqualTo(0)
        assertThat(fakeCameraGraph.maxConcurrentSessions).isEqualTo(1)
    }

    @Test
    @Config(minSdk = Build.VERSION_CODES.VANILLA_ICE_CREAM)
    fun lowLightBoostOverride_flashCapture_maintainsSingleNonReentrantSession() = runTest {
        val llbMetadata =
            FakeCameraMetadata.fromTemplate(
                template = HighEndDeviceTemplate,
                characteristicsOverrides =
                    mapOf(
                        CameraCharacteristics.CONTROL_AE_AVAILABLE_MODES to
                            intArrayOf(CONTROL_AE_MODE_ON_LOW_LIGHT_BOOST_BRIGHTNESS_PRIORITY)
                    ),
            )
        val llbControl =
            LowLightBoostControl(
                llbMetadata,
                state3AControl,
                fakeUseCaseThreads,
                comboRequestListener,
            )
        capturePipeline = createCapturePipeline(lowLightBoostControl = llbControl)
        val realRequestControl = createRealRequestControl()
        state3AControl.requestControl = realRequestControl
        torchControl.requestControl = realRequestControl
        flashControl.requestControl = realRequestControl
        llbControl.requestControl = realRequestControl

        fakeUseCaseCameraState.updateAsync(streams = setOf(fakeStreamId)).await()
        llbControl.setLowLightBoostAsync(true).await()
        advanceUntilIdle()

        val acquiresBeforeCapture = fakeCameraGraph.sessionAcquireCount
        val closesBeforeCapture = fakeCameraGraph.sessionCloseCount
        assertThat(fakeCameraGraph.activeSessionCount).isEqualTo(0)

        val requestList = mutableListOf<Request>()
        fakeCameraGraphSession.requestHandler = { requests -> requestList.addAll(requests) }

        capturePipeline.submitStillCaptures(
            configs = listOf(singleConfig),
            requestTemplate = RequestTemplate(CameraDevice.TEMPLATE_STILL_CAPTURE),
            sessionConfigOptions = MutableOptionsBundle.create(),
            captureMode = ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY,
            flashMode = ImageCapture.FLASH_MODE_ON,
            flashType = ImageCapture.FLASH_TYPE_ONE_SHOT_FLASH,
        )

        assertThat(fakeCameraGraphSession.lock3AForCaptureSemaphore.tryAcquire(this)).isTrue()
        assertThat(fakeCameraGraphSession.submitSemaphore.tryAcquire(this)).isTrue()
        assertThat(llbControl.isTemporarilyDisabledForFlash).isTrue()
        assertThat(fakeCameraGraph.sessionAcquireCount - acquiresBeforeCapture).isEqualTo(1)
        assertThat(fakeCameraGraph.activeSessionCount).isEqualTo(0)
        assertThat(fakeCameraGraph.sessionCloseCount - closesBeforeCapture).isEqualTo(1)
        assertThat(fakeCameraGraph.maxConcurrentSessions).isEqualTo(1)

        // Simulate no further repeating frames completing after capture finishes;
        // restoreAfterFlashCaptureAsync(session) in postCapture must not block session close.
        fakeCameraGraphSession.startRepeatingSignal = CompletableDeferred()
        requestList.complete()
        advanceUntilIdle()

        assertThat(fakeCameraGraphSession.unlock3APostCaptureSemaphore.tryAcquire(this)).isTrue()
        assertThat(llbControl.isTemporarilyDisabledForFlash).isFalse()
        assertThat(fakeCameraGraph.sessionAcquireCount - acquiresBeforeCapture).isEqualTo(2)
        assertThat(fakeCameraGraph.sessionCloseCount - closesBeforeCapture).isEqualTo(2)
        assertThat(fakeCameraGraph.activeSessionCount).isEqualTo(0)
        assertThat(fakeCameraGraph.maxConcurrentSessions).isEqualTo(1)
    }

    @Test
    fun capture_rebindDuringInFlightCapture_doesNotForwardOldSessionToNewUseCaseCamera() = runTest {
        capturePipeline =
            createCapturePipeline(useTorchAsFlash = createUseTorchAsFlash(forceEnable = true))
        val realRequestControl1 = createRealRequestControl()
        state3AControl.requestControl = realRequestControl1
        torchControl.requestControl = realRequestControl1
        flashControl.requestControl = realRequestControl1
        fakeUseCaseCameraState.updateAsync(streams = setOf(fakeStreamId)).await()
        advanceUntilIdle()

        val requestList = mutableListOf<Request>()
        fakeCameraGraphSession.requestHandler = { requests -> requestList.addAll(requests) }

        capturePipeline.submitStillCaptures(
            configs = listOf(singleConfig),
            requestTemplate = RequestTemplate(CameraDevice.TEMPLATE_STILL_CAPTURE),
            sessionConfigOptions = MutableOptionsBundle.create(),
            captureMode = ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY,
            flashMode = ImageCapture.FLASH_MODE_ON,
            flashType = ImageCapture.FLASH_TYPE_USE_TORCH_AS_FLASH,
        )
        assertThat(fakeCameraGraphSession.submitSemaphore.tryAcquire(this)).isTrue()

        // Simulate UseCase rebind while capture is in flight: UseCaseCamera_1 closes and
        // @CameraScope controls switch to UseCaseCamera_2.
        fakeUseCaseCameraContext.onClose()
        realRequestControl1.close()

        val fakeCameraGraphSession2 = FakeCameraGraphSession()
        val fakeCameraGraph2 = FakeCameraGraph(fakeCameraGraphSession = fakeCameraGraphSession2)
        val fakeUseCaseCameraContext2 =
            UseCaseCameraContext(
                cameraGraphProvider = { fakeCameraGraph2 },
                cameraStateAdapter = cameraStateAdapter,
                graphStateToCameraStateAdapter = GraphStateToCameraStateAdapter(cameraStateAdapter),
                streamConfigMapProvider = { emptyMap() },
                defaultSurfaceToStreamMap = mapOf(fakeDeferrableSurface to fakeStreamId),
            )
        val fakeUseCaseCameraState2 =
            UseCaseCameraState(
                fakeUseCaseCameraContext2,
                templateParamsOverride = NoOpTemplateParamsOverride,
            )
        val realRequestControl2 =
            UseCaseCameraRequestControlImpl(
                capturePipelineProvider = { capturePipeline },
                useCaseCameraStateProvider = { fakeUseCaseCameraState2 },
                useCaseCameraContext = fakeUseCaseCameraContext2,
                useCaseSurfaceManagerProvider = { mock() },
                threads = fakeUseCaseThreads,
            )
        state3AControl.requestControl = realRequestControl2
        torchControl.requestControl = realRequestControl2
        flashControl.requestControl = realRequestControl2
        fakeUseCaseCameraState2.updateAsync(streams = setOf(fakeStreamId)).await()
        advanceUntilIdle()

        val repeatingCountGraph1Before = fakeCameraGraphSession.repeatingRequests.size
        val acquiresGraph2Before = fakeCameraGraph2.sessionAcquireCount

        // Complete the in-flight capture on UseCaseCamera_1.
        requestList.complete()
        advanceUntilIdle()

        // Post-capture torch restore on @CameraScope controls must target UseCaseCamera_2's
        // graph session, not the closed UseCaseCamera_1 session.
        assertThat(fakeCameraGraphSession.repeatingRequests.size)
            .isEqualTo(repeatingCountGraph1Before)
        assertThat(fakeCameraGraph2.sessionAcquireCount).isGreaterThan(acquiresGraph2Before)
    }

    @Test
    @Config(minSdk = Build.VERSION_CODES.VANILLA_ICE_CREAM)
    fun capture_rebindDuringPreCapture_doesNotForwardOldSessionToNewUseCaseCamera() = runTest {
        val llbMetadata =
            FakeCameraMetadata.fromTemplate(
                template = HighEndDeviceTemplate,
                characteristicsOverrides =
                    mapOf(
                        CameraCharacteristics.CONTROL_AE_AVAILABLE_MODES to
                            intArrayOf(CONTROL_AE_MODE_ON_LOW_LIGHT_BOOST_BRIGHTNESS_PRIORITY)
                    ),
            )
        val llbControl =
            LowLightBoostControl(
                llbMetadata,
                state3AControl,
                fakeUseCaseThreads,
                comboRequestListener,
            )
        capturePipeline =
            createCapturePipeline(
                useTorchAsFlash = createUseTorchAsFlash(forceEnable = true),
                lowLightBoostControl = llbControl,
            )
        val realRequestControl1 = createRealRequestControl()
        state3AControl.requestControl = realRequestControl1
        torchControl.requestControl = realRequestControl1
        flashControl.requestControl = realRequestControl1
        llbControl.requestControl = realRequestControl1

        fakeUseCaseCameraState.updateAsync(streams = setOf(fakeStreamId)).await()
        llbControl.setLowLightBoostAsync(true).await()
        advanceUntilIdle()

        // Hold disableForFlashCaptureAsync suspended on UseCaseCamera_1's repeating request.
        fakeCameraGraphSession.startRepeatingSignal = CompletableDeferred()

        val captureJob = launch {
            capturePipeline.submitStillCaptures(
                configs = listOf(singleConfig),
                requestTemplate = RequestTemplate(CameraDevice.TEMPLATE_STILL_CAPTURE),
                sessionConfigOptions = MutableOptionsBundle.create(),
                captureMode = ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY,
                flashMode = ImageCapture.FLASH_MODE_ON,
                flashType = ImageCapture.FLASH_TYPE_USE_TORCH_AS_FLASH,
            )
        }
        advanceUntilIdle()

        // Simulate UseCase rebind while preCapture is suspended at disableForFlashCaptureAsync:
        // UseCaseCamera_1's graph closes and @CameraScope controls switch to UseCaseCamera_2.
        fakeUseCaseCameraContext.onClose()

        val fakeCameraGraphSession2 = FakeCameraGraphSession()
        val fakeCameraGraph2 = FakeCameraGraph(fakeCameraGraphSession = fakeCameraGraphSession2)
        val fakeUseCaseCameraContext2 =
            UseCaseCameraContext(
                cameraGraphProvider = { fakeCameraGraph2 },
                cameraStateAdapter = cameraStateAdapter,
                graphStateToCameraStateAdapter = GraphStateToCameraStateAdapter(cameraStateAdapter),
                streamConfigMapProvider = { emptyMap() },
                defaultSurfaceToStreamMap = mapOf(fakeDeferrableSurface to fakeStreamId),
            )
        val fakeUseCaseCameraState2 =
            UseCaseCameraState(
                fakeUseCaseCameraContext2,
                templateParamsOverride = NoOpTemplateParamsOverride,
            )
        val realRequestControl2 =
            UseCaseCameraRequestControlImpl(
                capturePipelineProvider = { capturePipeline },
                useCaseCameraStateProvider = { fakeUseCaseCameraState2 },
                useCaseCameraContext = fakeUseCaseCameraContext2,
                useCaseSurfaceManagerProvider = { mock() },
                threads = fakeUseCaseThreads,
            )
        fakeUseCaseCameraState2.updateAsync(streams = setOf(fakeStreamId)).await()
        torchControl.requestControl = realRequestControl2
        flashControl.requestControl = realRequestControl2
        advanceUntilIdle()

        val repeatingCountGraph1BeforeTorchOn = fakeCameraGraphSession.repeatingRequests.size
        val acquiresGraph2BeforeTorchOn = fakeCameraGraph2.sessionAcquireCount

        // Resume disableForFlashCaptureAsync so preCapture proceeds to torchControl.setTorchAsync.
        state3AControl.requestControl = realRequestControl2
        llbControl.requestControl = realRequestControl2
        realRequestControl1.close()
        advanceUntilIdle()
        captureJob.join()

        // Subsequent torchControl.setTorchAsync in preCapture must acquire UseCaseCamera_2's
        // session instead of forwarding UseCaseCamera_1's session into realRequestControl2.
        assertThat(fakeCameraGraphSession.repeatingRequests.size)
            .isEqualTo(repeatingCountGraph1BeforeTorchOn)
        assertThat(fakeCameraGraph2.sessionAcquireCount).isGreaterThan(acquiresGraph2BeforeTorchOn)
    }

    @Test
    fun cameraCapturePipeline_preAndPostCapture_eachAcquiresAndClosesSingleSession() = runTest {
        val realRequestControl = createRealRequestControl()
        state3AControl.requestControl = realRequestControl
        torchControl.requestControl = realRequestControl
        flashControl.requestControl = realRequestControl
        fakeUseCaseCameraState.updateAsync(streams = setOf(fakeStreamId)).await()
        advanceUntilIdle()

        val acquiresBefore = fakeCameraGraph.sessionAcquireCount
        val closesBefore = fakeCameraGraph.sessionCloseCount
        val cameraCapturePipeline =
            capturePipeline.getCameraCapturePipeline(
                captureMode = ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY,
                flashMode = ImageCapture.FLASH_MODE_ON,
                flashType = ImageCapture.FLASH_TYPE_USE_TORCH_AS_FLASH,
            )

        val preFuture = cameraCapturePipeline.invokePreCapture()
        advanceUntilIdle()
        preFuture.get(2, TimeUnit.SECONDS)

        assertThat(fakeCameraGraphSession.lock3AForCaptureSemaphore.tryAcquire(this)).isTrue()
        assertThat(fakeCameraGraph.sessionAcquireCount - acquiresBefore).isEqualTo(1)
        assertThat(fakeCameraGraph.sessionCloseCount - closesBefore).isEqualTo(1)
        assertThat(fakeCameraGraph.activeSessionCount).isEqualTo(0)
        assertThat(fakeCameraGraph.maxConcurrentSessions).isEqualTo(1)

        val postFuture = cameraCapturePipeline.invokePostCapture()
        advanceUntilIdle()
        postFuture.get(2, TimeUnit.SECONDS)

        assertThat(fakeCameraGraphSession.unlock3APostCaptureSemaphore.tryAcquire(this)).isTrue()
        assertThat(fakeCameraGraph.sessionAcquireCount - acquiresBefore).isEqualTo(2)
        assertThat(fakeCameraGraph.sessionCloseCount - closesBefore).isEqualTo(2)
        assertThat(fakeCameraGraph.activeSessionCount).isEqualTo(0)
        assertThat(fakeCameraGraph.maxConcurrentSessions).isEqualTo(1)
    }

    @Test
    fun capture_synchronousCompletion_closesSessionImmediately() = runTest {
        fakeCameraGraphSession.requestHandler = { requests -> requests.complete() }
        val acquiresBefore = fakeCameraGraph.sessionAcquireCount
        val closesBefore = fakeCameraGraph.sessionCloseCount

        capturePipeline
            .submitStillCaptures(
                configs = listOf(singleConfig),
                requestTemplate = RequestTemplate(CameraDevice.TEMPLATE_STILL_CAPTURE),
                sessionConfigOptions = MutableOptionsBundle.create(),
                captureMode = ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY,
                flashMode = ImageCapture.FLASH_MODE_ON,
                flashType = ImageCapture.FLASH_TYPE_ONE_SHOT_FLASH,
            )
            .awaitAllWithTimeout()

        // Without calling advanceUntilIdle(), the session should already be closed because
        // the post-capture cleanup coroutine starts UNDISPATCHED.
        assertThat(fakeCameraGraph.sessionAcquireCount - acquiresBefore).isEqualTo(2)
        assertThat(fakeCameraGraph.sessionCloseCount - closesBefore).isEqualTo(2)
        assertThat(fakeCameraGraph.activeSessionCount).isEqualTo(0)
        assertThat(fakeCameraGraph.maxConcurrentSessions).isEqualTo(1)
    }

    @Test
    fun cameraCapturePipeline_invokePostCaptureWhenGraphClosed_stillClearsScreenFlash() = runTest {
        val cameraCapturePipeline =
            capturePipeline.getCameraCapturePipeline(
                captureMode = ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY,
                flashMode = ImageCapture.FLASH_MODE_SCREEN,
                flashType = ImageCapture.FLASH_TYPE_ONE_SHOT_FLASH,
            )

        val preFuture = cameraCapturePipeline.invokePreCapture()
        advanceUntilIdle()
        preFuture.get(2, TimeUnit.SECONDS)
        assertThat(screenFlash.lastApplyThreadLooper).isNotNull()

        fakeCameraGraph.close()

        val postFuture = cameraCapturePipeline.invokePostCapture()
        advanceUntilIdle()
        postFuture.get(2, TimeUnit.SECONDS)

        assertThat(screenFlash.awaitClear(3000)).isTrue()
    }

    @Test
    fun screenFlashCapture_whenGraphClosesDuringCapture_stillClearsScreenFlash() = runTest {
        val requestList = mutableListOf<Request>()
        fakeCameraGraphSession.requestHandler = { requests -> requestList.addAll(requests) }

        val deferredList =
            capturePipeline.submitStillCaptures(
                configs = listOf(singleConfig),
                requestTemplate = RequestTemplate(CameraDevice.TEMPLATE_STILL_CAPTURE),
                sessionConfigOptions = MutableOptionsBundle.create(),
                captureMode = ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY,
                flashMode = ImageCapture.FLASH_MODE_SCREEN,
                flashType = ImageCapture.FLASH_TYPE_ONE_SHOT_FLASH,
            )

        assertThat(fakeCameraGraphSession.submitSemaphore.tryAcquire(this)).isTrue()
        assertThat(screenFlash.lastApplyThreadLooper).isNotNull()

        // Close the CameraGraph while the capture request is still in flight, then abort the
        // in-flight request as CameraPipe does on graph shutdown.
        fakeCameraGraph.close()
        requestList.forEach { request ->
            request.listeners.forEach { it.onAborted(request) }
        }
        deferredList.joinAll()
        advanceUntilIdle()

        assertThat(screenFlash.awaitClear(3000)).isTrue()
    }

    @Test
    fun capture_closeGraphDuringPreCapture_failsWithCameraClosedError() = runTest {
        val lock3ADeferred = CompletableDeferred<Result3A>()
        fakeCameraGraphSession.lock3AForCaptureResult = lock3ADeferred

        val submitDeferred = backgroundScope.async {
            capturePipeline.submitStillCaptures(
                configs = listOf(singleConfig),
                requestTemplate = RequestTemplate(CameraDevice.TEMPLATE_STILL_CAPTURE),
                sessionConfigOptions = MutableOptionsBundle.create(),
                captureMode = ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY,
                flashMode = ImageCapture.FLASH_MODE_ON,
                flashType = ImageCapture.FLASH_TYPE_ONE_SHOT_FLASH,
            )
        }

        testScheduler.runCurrent()
        assertThat(fakeCameraGraphSession.lock3AForCaptureSemaphore.tryAcquire()).isTrue()
        assertThat(submitDeferred.isCompleted).isFalse()

        // Simulate UseCaseCameraImpl.close() running closeGraph() (clearing lazySurfaceToStreamMap)
        // while preCapture is suspended in lock3AForCapture, followed by Listener3A completing the
        // in-flight 3A task with SUBMIT_CANCELLED on graph shutdown.
        fakeUseCaseCameraContext.closeGraph()
        lock3ADeferred.complete(Result3A(Result3A.Status.SUBMIT_CANCELLED))
        advanceUntilIdle()

        val deferredList = submitDeferred.await()
        val exception = assertFailsWith<ImageCaptureException> { deferredList.single().await() }
        assertThat(exception.imageCaptureError).isEqualTo(ImageCapture.ERROR_CAMERA_CLOSED)
    }

    @Test
    @Config(sdk = [Config.TARGET_SDK])
    fun issueSingleCapture_torchAsFlashWithFlashOn_submitsStillRequestWithAeModeOn() = runTest {
        val realRequestControl = setupRealCaptureStack()
        flashControl.setFlashAsync(ImageCapture.FLASH_MODE_ON).await()
        advanceUntilIdle()
        assertThat(fakeCameraGraphSession.repeatingRequests.last().parameters[CONTROL_AE_MODE])
            .isEqualTo(CONTROL_AE_MODE_ON_ALWAYS_FLASH)

        val requestList = mutableListOf<Request>()
        fakeCameraGraphSession.requestHandler = { requests -> requestList.addAll(requests) }

        val deferreds =
            realRequestControl.issueSingleCaptureAsync(
                captureSequence = listOf(singleConfig),
                captureMode = ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY,
                flashType = ImageCapture.FLASH_TYPE_USE_TORCH_AS_FLASH,
                flashMode = ImageCapture.FLASH_MODE_ON,
            )

        assertThat(fakeCameraGraphSession.submitSemaphore.tryAcquire(this)).isTrue()
        assertThat(requestList).hasSize(1)
        assertThat(requestList.single().parameters[CONTROL_AE_MODE]).isEqualTo(CONTROL_AE_MODE_ON)

        requestList.complete()
        deferreds.awaitAllWithTimeout()
        advanceUntilIdle()

        assertThat(fakeCameraGraphSession.repeatingRequests.last().parameters[CONTROL_AE_MODE])
            .isEqualTo(CONTROL_AE_MODE_ON_ALWAYS_FLASH)
    }

    @Test
    @Config(sdk = [Config.TARGET_SDK])
    fun issueSingleCapture_templateRecordWithFlashAutoRequired_submitsStillRequestWithAeModeOn() =
        runTest {
            val realRequestControl = setupRealCaptureStack()
            val templateConfig =
                Camera2ImplConfig.Builder()
                    .apply {
                        mutableConfig.insertOption(
                            Camera2ImplConfig.TEMPLATE_TYPE_OPTION,
                            CameraDevice.TEMPLATE_RECORD,
                        )
                    }
                    .build()
            realRequestControl.updateCamera2ConfigAsync(config = templateConfig).await()
            flashControl.setFlashAsync(ImageCapture.FLASH_MODE_AUTO).await()
            advanceUntilIdle()
            assertThat(fakeCameraGraphSession.repeatingRequests.last().parameters[CONTROL_AE_MODE])
                .isEqualTo(CONTROL_AE_MODE_ON_AUTO_FLASH)

            comboRequestListener.simulateRepeatingResult(
                resultParameters =
                    mapOf(
                        CaptureResult.CONTROL_AE_STATE to
                            CaptureResult.CONTROL_AE_STATE_FLASH_REQUIRED
                    )
            )

            val requestList = mutableListOf<Request>()
            fakeCameraGraphSession.requestHandler = { requests -> requestList.addAll(requests) }

            val deferreds =
                realRequestControl.issueSingleCaptureAsync(
                    captureSequence = listOf(singleConfig),
                    captureMode = ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY,
                    flashType = ImageCapture.FLASH_TYPE_ONE_SHOT_FLASH,
                    flashMode = ImageCapture.FLASH_MODE_AUTO,
                )

            assertThat(fakeCameraGraphSession.submitSemaphore.tryAcquire(this)).isTrue()
            assertThat(requestList).hasSize(1)
            assertThat(requestList.single().parameters[CONTROL_AE_MODE])
                .isEqualTo(CONTROL_AE_MODE_ON)

            requestList.complete()
            deferreds.awaitAllWithTimeout()
            runningRepeatingJob = null
            advanceUntilIdle()

            assertThat(fakeCameraGraphSession.repeatingRequests.last().parameters[CONTROL_AE_MODE])
                .isEqualTo(CONTROL_AE_MODE_ON_AUTO_FLASH)
        }

    @Test
    @Config(sdk = [Config.TARGET_SDK])
    fun issueSingleCapture_torchAsFlashWithCamera2AlwaysOverrideOff_preservesAeModeOff() = runTest {
        verifyTorchAsFlashWithCamera2AlwaysOverride(CONTROL_AE_MODE_OFF)
    }

    @Test
    @Config(sdk = [Config.TARGET_SDK])
    fun issueSingleCapture_torchAsFlashWithCamera2AlwaysOverrideFlash_preservesAeModeFlash() =
        runTest {
            verifyTorchAsFlashWithCamera2AlwaysOverride(CONTROL_AE_MODE_ON_ALWAYS_FLASH)
        }

    @Test
    @Config(sdk = [Config.TARGET_SDK])
    fun issueSingleCapture_torchAsFlashWithSessionConfigAlwaysOverride_preservesAeModeOff() =
        runTest {
            val realRequestControl = setupRealCaptureStack()
            val sessionConfig =
                SessionConfig.Builder()
                    .apply {
                        setTemplateType(CameraDevice.TEMPLATE_PREVIEW)
                        addSurface(fakeDeferrableSurface)
                        addImplementationOptions(
                            Camera2ImplConfig.Builder()
                                .setCaptureRequestOptionWithPriority(
                                    CONTROL_AE_MODE,
                                    CONTROL_AE_MODE_OFF,
                                    OptionPriority.ALWAYS_OVERRIDE,
                                )
                                .build()
                        )
                    }
                    .build()
            val fakeUseCase = FakeUseCase().apply { updateSessionConfigForTesting(sessionConfig) }
            realRequestControl
                .updateRepeatingRequestAsync(
                    isPrimary = true,
                    runningUseCases = listOf(fakeUseCase),
                )
                .await()
            flashControl.setFlashAsync(ImageCapture.FLASH_MODE_ON).await()

            val requestList = mutableListOf<Request>()
            fakeCameraGraphSession.requestHandler = { requests -> requestList.addAll(requests) }

            val deferreds =
                realRequestControl.issueSingleCaptureAsync(
                    captureSequence = listOf(singleConfig),
                    captureMode = ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY,
                    flashType = ImageCapture.FLASH_TYPE_USE_TORCH_AS_FLASH,
                    flashMode = ImageCapture.FLASH_MODE_ON,
                )

            assertThat(fakeCameraGraphSession.submitSemaphore.tryAcquire(this)).isTrue()
            assertThat(requestList).hasSize(1)
            assertThat(requestList.single().parameters[CONTROL_AE_MODE])
                .isEqualTo(CONTROL_AE_MODE_OFF)

            requestList.complete()
            deferreds.awaitAllWithTimeout()
            advanceUntilIdle()
        }

    private suspend fun TestScope.verifyTorchAsFlashWithCamera2AlwaysOverride(overrideAeMode: Int) {
        val realRequestControl = setupRealCaptureStack()
        val overrideConfig =
            Camera2ImplConfig.Builder()
                .setCaptureRequestOptionWithPriority(
                    CONTROL_AE_MODE,
                    overrideAeMode,
                    OptionPriority.ALWAYS_OVERRIDE,
                )
                .build()
        realRequestControl.updateCamera2ConfigAsync(config = overrideConfig).await()
        flashControl.setFlashAsync(ImageCapture.FLASH_MODE_ON).await()

        val requestList = mutableListOf<Request>()
        fakeCameraGraphSession.requestHandler = { requests -> requestList.addAll(requests) }

        val deferreds =
            realRequestControl.issueSingleCaptureAsync(
                captureSequence = listOf(singleConfig),
                captureMode = ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY,
                flashType = ImageCapture.FLASH_TYPE_USE_TORCH_AS_FLASH,
                flashMode = ImageCapture.FLASH_MODE_ON,
            )

        assertThat(fakeCameraGraphSession.submitSemaphore.tryAcquire(this)).isTrue()
        assertThat(requestList).hasSize(1)
        assertThat(requestList.single().parameters[CONTROL_AE_MODE]).isEqualTo(overrideAeMode)

        requestList.complete()
        deferreds.awaitAllWithTimeout()
        advanceUntilIdle()
    }

    @Test
    @Config(sdk = [Config.TARGET_SDK])
    fun issueSingleCapture_lowLightBoostWithOneShotFlash_submitsStillRequestWithFlashAeMode() =
        runTest {
            val llbProperties = createLowLightBoostProperties()
            val realRequestControl =
                setupRealCaptureStack(cameraProperties = llbProperties, enableLowLightBoost = true)
            flashControl.setFlashAsync(ImageCapture.FLASH_MODE_ON).await()
            advanceUntilIdle()
            assertThat(fakeCameraGraphSession.repeatingRequests.last().parameters[CONTROL_AE_MODE])
                .isEqualTo(CONTROL_AE_MODE_ON_LOW_LIGHT_BOOST_BRIGHTNESS_PRIORITY)

            val requestList = mutableListOf<Request>()
            fakeCameraGraphSession.requestHandler = { requests -> requestList.addAll(requests) }

            val deferreds =
                realRequestControl.issueSingleCaptureAsync(
                    captureSequence = listOf(singleConfig),
                    captureMode = ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY,
                    flashType = ImageCapture.FLASH_TYPE_ONE_SHOT_FLASH,
                    flashMode = ImageCapture.FLASH_MODE_ON,
                )

            assertThat(fakeCameraGraphSession.submitSemaphore.tryAcquire(this)).isTrue()
            assertThat(requestList).hasSize(1)
            assertThat(requestList.single().parameters[CONTROL_AE_MODE])
                .isEqualTo(CONTROL_AE_MODE_ON_ALWAYS_FLASH)

            requestList.complete()
            deferreds.awaitAllWithTimeout()
            advanceUntilIdle()

            assertThat(fakeCameraGraphSession.repeatingRequests.last().parameters[CONTROL_AE_MODE])
                .isEqualTo(CONTROL_AE_MODE_ON_LOW_LIGHT_BOOST_BRIGHTNESS_PRIORITY)
        }

    @Test
    @Config(sdk = [Config.TARGET_SDK])
    fun issueSingleCapture_lowLightBoostWithOneShotFlashAuto_submitsStillWithAutoFlashAeMode() =
        runTest {
            val llbProperties = createLowLightBoostProperties()
            val realRequestControl =
                setupRealCaptureStack(cameraProperties = llbProperties, enableLowLightBoost = true)
            flashControl.setFlashAsync(ImageCapture.FLASH_MODE_AUTO).await()
            advanceUntilIdle()
            assertThat(fakeCameraGraphSession.repeatingRequests.last().parameters[CONTROL_AE_MODE])
                .isEqualTo(CONTROL_AE_MODE_ON_LOW_LIGHT_BOOST_BRIGHTNESS_PRIORITY)

            comboRequestListener.simulateRepeatingResult(
                resultParameters =
                    mapOf(
                        CaptureResult.CONTROL_AE_STATE to
                            CaptureResult.CONTROL_AE_STATE_FLASH_REQUIRED
                    )
            )
            val requestList = mutableListOf<Request>()
            fakeCameraGraphSession.requestHandler = { requests -> requestList.addAll(requests) }

            val deferreds =
                realRequestControl.issueSingleCaptureAsync(
                    captureSequence = listOf(singleConfig),
                    captureMode = ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY,
                    flashType = ImageCapture.FLASH_TYPE_ONE_SHOT_FLASH,
                    flashMode = ImageCapture.FLASH_MODE_AUTO,
                )

            assertThat(fakeCameraGraphSession.submitSemaphore.tryAcquire(this)).isTrue()
            assertThat(requestList).hasSize(1)
            assertThat(requestList.single().parameters[CONTROL_AE_MODE])
                .isEqualTo(CONTROL_AE_MODE_ON_AUTO_FLASH)

            requestList.complete()
            deferreds.awaitAllWithTimeout()
            runningRepeatingJob = null
            advanceUntilIdle()

            assertThat(fakeCameraGraphSession.repeatingRequests.last().parameters[CONTROL_AE_MODE])
                .isEqualTo(CONTROL_AE_MODE_ON_LOW_LIGHT_BOOST_BRIGHTNESS_PRIORITY)
        }

    @Test
    @Config(sdk = [Config.TARGET_SDK])
    fun issueSingleCapture_lowLightBoostWithTorchAsFlash_submitsStillRequestWithAeModeOn() =
        runTest {
            val llbProperties = createLowLightBoostProperties()
            val realRequestControl =
                setupRealCaptureStack(cameraProperties = llbProperties, enableLowLightBoost = true)
            flashControl.setFlashAsync(ImageCapture.FLASH_MODE_ON).await()
            advanceUntilIdle()
            assertThat(fakeCameraGraphSession.repeatingRequests.last().parameters[CONTROL_AE_MODE])
                .isEqualTo(CONTROL_AE_MODE_ON_LOW_LIGHT_BOOST_BRIGHTNESS_PRIORITY)

            val requestList = mutableListOf<Request>()
            fakeCameraGraphSession.requestHandler = { requests -> requestList.addAll(requests) }

            val deferreds =
                realRequestControl.issueSingleCaptureAsync(
                    captureSequence = listOf(singleConfig),
                    captureMode = ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY,
                    flashType = ImageCapture.FLASH_TYPE_USE_TORCH_AS_FLASH,
                    flashMode = ImageCapture.FLASH_MODE_ON,
                )

            assertThat(fakeCameraGraphSession.submitSemaphore.tryAcquire(this)).isTrue()
            assertThat(requestList).hasSize(1)
            assertThat(requestList.single().parameters[CONTROL_AE_MODE])
                .isEqualTo(CONTROL_AE_MODE_ON)

            requestList.complete()
            deferreds.awaitAllWithTimeout()
            advanceUntilIdle()

            assertThat(fakeCameraGraphSession.repeatingRequests.last().parameters[CONTROL_AE_MODE])
                .isEqualTo(CONTROL_AE_MODE_ON_LOW_LIGHT_BOOST_BRIGHTNESS_PRIORITY)
        }

    @Test
    @Config(sdk = [Config.TARGET_SDK])
    fun issueSingleCapture_screenFlashWhenExternalFlashSupported_submitsExternalFlashAeMode() =
        runTest {
            val externalFlashProperties =
                FakeCameraProperties(
                    FakeCameraMetadata.fromTemplate(
                        template = HighEndDeviceTemplate,
                        characteristicsOverrides =
                            mapOf(
                                CameraCharacteristics.CONTROL_AE_AVAILABLE_MODES to
                                    intArrayOf(
                                        CONTROL_AE_MODE_OFF,
                                        CONTROL_AE_MODE_ON,
                                        CONTROL_AE_MODE_ON_ALWAYS_FLASH,
                                        CONTROL_AE_MODE_ON_EXTERNAL_FLASH,
                                    )
                            ),
                    )
                )
            val realRequestControl =
                setupRealCaptureStack(cameraProperties = externalFlashProperties)
            flashControl.setFlashAsync(ImageCapture.FLASH_MODE_SCREEN).await()
            advanceUntilIdle()
            assertThat(fakeCameraGraphSession.repeatingRequests.last().parameters[CONTROL_AE_MODE])
                .isEqualTo(CONTROL_AE_MODE_ON)

            val requestList = mutableListOf<Request>()
            fakeCameraGraphSession.requestHandler = { requests -> requestList.addAll(requests) }

            val deferreds =
                realRequestControl.issueSingleCaptureAsync(
                    captureSequence = listOf(singleConfig),
                    captureMode = ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY,
                    flashType = ImageCapture.FLASH_TYPE_ONE_SHOT_FLASH,
                    flashMode = ImageCapture.FLASH_MODE_SCREEN,
                )

            assertThat(fakeCameraGraphSession.submitSemaphore.tryAcquire(this)).isTrue()
            assertThat(requestList).hasSize(1)
            assertThat(requestList.single().parameters[CONTROL_AE_MODE])
                .isEqualTo(CONTROL_AE_MODE_ON_EXTERNAL_FLASH)

            requestList.complete()
            deferreds.awaitAllWithTimeout()
            advanceUntilIdle()

            assertThat(fakeCameraGraphSession.repeatingRequests.last().parameters[CONTROL_AE_MODE])
                .isEqualTo(CONTROL_AE_MODE_ON)
        }

    @Test
    @Config(sdk = [Config.TARGET_SDK])
    fun issueSingleCapture_closeRequestControlDuringPreCapture_failsWithCameraClosedError() =
        runTest {
            val realRequestControl = setupRealCaptureStack()
            val lock3ADeferred = CompletableDeferred<Result3A>()
            fakeCameraGraphSession.lock3AForCaptureResult = lock3ADeferred

            val requestList = mutableListOf<Request>()
            fakeCameraGraphSession.requestHandler = { requests -> requestList.addAll(requests) }

            val deferreds =
                realRequestControl.issueSingleCaptureAsync(
                    captureSequence = listOf(singleConfig),
                    captureMode = ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY,
                    flashType = ImageCapture.FLASH_TYPE_ONE_SHOT_FLASH,
                    flashMode = ImageCapture.FLASH_MODE_ON,
                )

            testScheduler.runCurrent()
            assertThat(fakeCameraGraphSession.lock3AForCaptureSemaphore.tryAcquire()).isTrue()

            realRequestControl.close()
            lock3ADeferred.complete(Result3A(Result3A.Status.OK))
            advanceUntilIdle()

            val exception = assertFailsWith<ImageCaptureException> { deferreds.single().await() }
            assertThat(exception.imageCaptureError).isEqualTo(ImageCapture.ERROR_CAMERA_CLOSED)
            assertThat(requestList).isEmpty()
        }

    @Test
    @Config(sdk = [Config.TARGET_SDK])
    fun submitStillCaptures_multipleConfigs_invokesSessionConfigOptionsOnce() = runTest {
        var invocations = 0
        val requestList = mutableListOf<Request>()
        fakeCameraGraphSession.requestHandler = { requests ->
            requestList.addAll(requests)
            requests.complete()
        }

        capturePipeline
            .submitStillCaptures(
                configs = listOf(singleConfig, singleConfig),
                requestTemplate = RequestTemplate(CameraDevice.TEMPLATE_STILL_CAPTURE),
                sessionConfigOptions = {
                    invocations++
                    MutableOptionsBundle.create()
                },
                captureMode = ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY,
                flashType = ImageCapture.FLASH_TYPE_ONE_SHOT_FLASH,
                flashMode = ImageCapture.FLASH_MODE_OFF,
            )
            .awaitAllWithTimeout()

        assertThat(requestList).hasSize(2)
        assertThat(invocations).isEqualTo(1)
    }

    @Test
    @Config(sdk = [Config.TARGET_SDK])
    fun submitStillCaptures_closeGraphDuringPreCapture_doesNotInvokeSessionConfigOptions() =
        runTest {
            var invocations = 0
            val lock3ADeferred = CompletableDeferred<Result3A>()
            fakeCameraGraphSession.lock3AForCaptureResult = lock3ADeferred

            val submitDeferred = backgroundScope.async {
                capturePipeline.submitStillCaptures(
                    configs = listOf(singleConfig),
                    requestTemplate = RequestTemplate(CameraDevice.TEMPLATE_STILL_CAPTURE),
                    sessionConfigOptions = {
                        invocations++
                        MutableOptionsBundle.create()
                    },
                    captureMode = ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY,
                    flashType = ImageCapture.FLASH_TYPE_ONE_SHOT_FLASH,
                    flashMode = ImageCapture.FLASH_MODE_ON,
                )
            }

            testScheduler.runCurrent()
            assertThat(fakeCameraGraphSession.lock3AForCaptureSemaphore.tryAcquire()).isTrue()

            fakeUseCaseCameraContext.closeGraph()
            lock3ADeferred.complete(Result3A(Result3A.Status.SUBMIT_CANCELLED))
            advanceUntilIdle()

            val deferredList = submitDeferred.await()
            val exception = assertFailsWith<ImageCaptureException> { deferredList.single().await() }
            assertThat(exception.imageCaptureError).isEqualTo(ImageCapture.ERROR_CAMERA_CLOSED)
            assertThat(invocations).isEqualTo(0)
        }

    @Test
    fun capture_onBufferLostBeforeTotalCaptureResult_failsAfterResultAndDispatchesOnComplete() =
        testScope.runTest {
            val events = mutableListOf<String>()
            val captureConfig =
                CaptureConfig.Builder()
                    .apply {
                        addSurface(fakeDeferrableSurface)
                        setId(42)
                        addCameraCaptureCallback(
                            object : CameraCaptureCallback() {
                                override fun onCaptureCompleted(
                                    captureConfigId: Int,
                                    cameraCaptureResult: CameraCaptureResult,
                                ) {
                                    events.add("completed:$captureConfigId")
                                }

                                override fun onCaptureBufferLost(captureConfigId: Int) {
                                    events.add("bufferLost:$captureConfigId")
                                }
                            }
                        )
                    }
                    .build()
            lateinit var submittedRequest: Request
            fakeCameraGraphSession.requestHandler = { requests ->
                submittedRequest = requests.single()
            }

            val deferred =
                capturePipeline
                    .submitStillCaptures(
                        configs = listOf(captureConfig),
                        requestTemplate = RequestTemplate(CameraDevice.TEMPLATE_STILL_CAPTURE),
                        sessionConfigOptions = MutableOptionsBundle.create(),
                        captureMode = ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY,
                        flashType = ImageCapture.FLASH_TYPE_ONE_SHOT_FLASH,
                        flashMode = ImageCapture.FLASH_MODE_OFF,
                    )
                    .single()
            assertThat(fakeCameraGraphSession.submitSemaphore.tryAcquire(this)).isTrue()

            val requestMetadata =
                FakeRequestMetadata.from(submittedRequest, mapOf(fakeStreamId to fakeSurface))
            val frameNumber = CameraFrameNumber(7L)
            val frameInfo = FakeFrameInfo(requestMetadata = requestMetadata)
            submittedRequest.listeners.forEach {
                it.onBufferLost(requestMetadata, frameNumber, fakeStreamId, OutputId(0))
            }
            advanceUntilIdle()
            // Defer failure until terminal callback so post-capture cleanup does not race.
            assertThat(deferred.isCompleted).isFalse()

            submittedRequest.listeners.forEach {
                it.onTotalCaptureResult(requestMetadata, frameNumber, frameInfo)
            }
            submittedRequest.listeners.forEach {
                it.onComplete(requestMetadata, frameNumber, frameInfo)
            }
            advanceUntilIdle()

            val exception = assertFailsWith<ImageCaptureException> { deferred.await() }
            assertThat(exception.imageCaptureError).isEqualTo(ImageCapture.ERROR_CAPTURE_FAILED)
            assertThat(events).containsExactly("completed:42", "bufferLost:42").inOrder()
        }

    @Test
    fun capture_onBufferLostAfterTotalCaptureResult_dispatchesOnCaptureBufferLostOnce() =
        testScope.runTest {
            val bufferLostIds = mutableListOf<Int>()
            val captureConfig =
                CaptureConfig.Builder()
                    .apply {
                        addSurface(fakeDeferrableSurface)
                        setId(77)
                        addCameraCaptureCallback(
                            object : CameraCaptureCallback() {
                                override fun onCaptureBufferLost(captureConfigId: Int) {
                                    bufferLostIds.add(captureConfigId)
                                }
                            }
                        )
                    }
                    .build()
            lateinit var submittedRequest: Request
            fakeCameraGraphSession.requestHandler = { requests ->
                submittedRequest = requests.single()
            }

            val deferred =
                capturePipeline
                    .submitStillCaptures(
                        configs = listOf(captureConfig),
                        requestTemplate = RequestTemplate(CameraDevice.TEMPLATE_STILL_CAPTURE),
                        sessionConfigOptions = MutableOptionsBundle.create(),
                        captureMode = ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY,
                        flashType = ImageCapture.FLASH_TYPE_ONE_SHOT_FLASH,
                        flashMode = ImageCapture.FLASH_MODE_OFF,
                    )
                    .single()
            assertThat(fakeCameraGraphSession.submitSemaphore.tryAcquire(this)).isTrue()

            val requestMetadata = FakeRequestMetadata()
            val frameNumber = CameraFrameNumber(9L)
            val frameInfo = FakeFrameInfo(requestMetadata = requestMetadata)
            submittedRequest.listeners.forEach {
                it.onTotalCaptureResult(requestMetadata, frameNumber, frameInfo)
            }
            submittedRequest.listeners.forEach {
                it.onComplete(requestMetadata, frameNumber, frameInfo)
            }
            advanceUntilIdle()
            assertThat(deferred.isCompleted).isTrue()
            assertThat(deferred.await()).isNull()
            assertThat(bufferLostIds).isEmpty()

            repeat(2) {
                submittedRequest.listeners.forEach {
                    it.onBufferLost(requestMetadata, frameNumber, fakeStreamId, OutputId(0))
                }
            }
            advanceUntilIdle()

            assertThat(bufferLostIds).containsExactly(77)
        }

    // Defensive guard against out-of-spec HAL callbacks delivering sequence-abort after result.
    @Test
    fun capture_onSequenceAbortedAfterResult_doesNotSilencePostResultOnBufferLost() =
        testScope.runTest {
            val bufferLostIds = mutableListOf<Int>()
            val captureConfig =
                CaptureConfig.Builder()
                    .apply {
                        addSurface(fakeDeferrableSurface)
                        setId(88)
                        addCameraCaptureCallback(
                            object : CameraCaptureCallback() {
                                override fun onCaptureBufferLost(captureConfigId: Int) {
                                    bufferLostIds.add(captureConfigId)
                                }
                            }
                        )
                    }
                    .build()
            lateinit var submittedRequest: Request
            fakeCameraGraphSession.requestHandler = { requests ->
                submittedRequest = requests.single()
            }

            capturePipeline.submitStillCaptures(
                configs = listOf(captureConfig),
                requestTemplate = RequestTemplate(CameraDevice.TEMPLATE_STILL_CAPTURE),
                sessionConfigOptions = MutableOptionsBundle.create(),
                captureMode = ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY,
                flashType = ImageCapture.FLASH_TYPE_ONE_SHOT_FLASH,
                flashMode = ImageCapture.FLASH_MODE_OFF,
            )
            assertThat(fakeCameraGraphSession.submitSemaphore.tryAcquire(this)).isTrue()

            val requestMetadata = FakeRequestMetadata()
            val frameNumber = CameraFrameNumber(10L)
            submittedRequest.listeners.forEach {
                it.onTotalCaptureResult(requestMetadata, frameNumber, FakeFrameInfo())
            }
            submittedRequest.listeners.forEach { it.onRequestSequenceAborted(requestMetadata) }
            submittedRequest.listeners.forEach {
                it.onBufferLost(requestMetadata, frameNumber, fakeStreamId, OutputId(0))
            }
            advanceUntilIdle()

            assertThat(bufferLostIds).containsExactly(88)
        }

    @Test
    fun capture_onBufferLostBeforeOnFailed_completesWithCaptureFailure() = testScope.runTest {
        val bufferLostIds = mutableListOf<Int>()
        val captureConfig =
            CaptureConfig.Builder()
                .apply {
                    addSurface(fakeDeferrableSurface)
                    setId(91)
                    addCameraCaptureCallback(
                        object : CameraCaptureCallback() {
                            override fun onCaptureBufferLost(captureConfigId: Int) {
                                bufferLostIds.add(captureConfigId)
                            }
                        }
                    )
                }
                .build()
        lateinit var submittedRequest: Request
        fakeCameraGraphSession.requestHandler = { requests -> submittedRequest = requests.single() }

        val deferred =
            capturePipeline
                .submitStillCaptures(
                    configs = listOf(captureConfig),
                    requestTemplate = RequestTemplate(CameraDevice.TEMPLATE_STILL_CAPTURE),
                    sessionConfigOptions = MutableOptionsBundle.create(),
                    captureMode = ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY,
                    flashType = ImageCapture.FLASH_TYPE_ONE_SHOT_FLASH,
                    flashMode = ImageCapture.FLASH_MODE_OFF,
                )
                .single()
        assertThat(fakeCameraGraphSession.submitSemaphore.tryAcquire(this)).isTrue()

        val requestMetadata = FakeRequestMetadata()
        val frameNumber = CameraFrameNumber(11L)
        submittedRequest.listeners.forEach {
            it.onBufferLost(requestMetadata, frameNumber, fakeStreamId, OutputId(0))
        }
        submittedRequest.listeners.forEach {
            it.onFailed(
                requestMetadata,
                frameNumber,
                FakeRequestFailure(requestMetadata, frameNumber),
            )
        }
        advanceUntilIdle()

        val exception = assertFailsWith<ImageCaptureException> { deferred.await() }
        assertThat(exception.imageCaptureError).isEqualTo(ImageCapture.ERROR_CAPTURE_FAILED)
        assertThat(bufferLostIds).isEmpty()
    }

    @Test
    fun capture_onBufferLostBeforeTotalCaptureResultWhenGraphClosed_completesWithCameraClosed() =
        testScope.runTest {
            val bufferLostIds = mutableListOf<Int>()
            val captureConfig =
                CaptureConfig.Builder()
                    .apply {
                        addSurface(fakeDeferrableSurface)
                        setId(95)
                        addCameraCaptureCallback(
                            object : CameraCaptureCallback() {
                                override fun onCaptureBufferLost(captureConfigId: Int) {
                                    bufferLostIds.add(captureConfigId)
                                }
                            }
                        )
                    }
                    .build()
            lateinit var submittedRequest: Request
            fakeCameraGraphSession.requestHandler = { requests ->
                submittedRequest = requests.single()
            }

            val deferred =
                capturePipeline
                    .submitStillCaptures(
                        configs = listOf(captureConfig),
                        requestTemplate = RequestTemplate(CameraDevice.TEMPLATE_STILL_CAPTURE),
                        sessionConfigOptions = MutableOptionsBundle.create(),
                        captureMode = ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY,
                        flashType = ImageCapture.FLASH_TYPE_ONE_SHOT_FLASH,
                        flashMode = ImageCapture.FLASH_MODE_OFF,
                    )
                    .single()
            assertThat(fakeCameraGraphSession.submitSemaphore.tryAcquire(this)).isTrue()

            val requestMetadata = FakeRequestMetadata()
            val frameNumber = CameraFrameNumber(12L)
            val frameInfo = FakeFrameInfo(requestMetadata = requestMetadata)
            submittedRequest.listeners.forEach {
                it.onBufferLost(requestMetadata, frameNumber, fakeStreamId, OutputId(0))
            }
            fakeUseCaseCameraContext.closeGraph()
            submittedRequest.listeners.forEach {
                it.onTotalCaptureResult(requestMetadata, frameNumber, frameInfo)
            }
            submittedRequest.listeners.forEach {
                it.onComplete(requestMetadata, frameNumber, frameInfo)
            }
            advanceUntilIdle()

            val exception = assertFailsWith<ImageCaptureException> { deferred.await() }
            assertThat(exception.imageCaptureError).isEqualTo(ImageCapture.ERROR_CAMERA_CLOSED)
            assertThat(bufferLostIds).isEmpty()
        }

    private fun createLowLightBoostProperties() =
        FakeCameraProperties(
            FakeCameraMetadata.fromTemplate(
                template = HighEndDeviceTemplate,
                characteristicsOverrides =
                    mapOf(
                        CameraCharacteristics.CONTROL_AE_AVAILABLE_MODES to
                            intArrayOf(
                                CONTROL_AE_MODE_OFF,
                                CONTROL_AE_MODE_ON,
                                CONTROL_AE_MODE_ON_AUTO_FLASH,
                                CONTROL_AE_MODE_ON_ALWAYS_FLASH,
                                CONTROL_AE_MODE_ON_LOW_LIGHT_BOOST_BRIGHTNESS_PRIORITY,
                            )
                    ),
            )
        )

    private suspend fun setupRealCaptureStack(
        cameraProperties: CameraProperties = fakeCameraProperties,
        enableLowLightBoost: Boolean = false,
    ): UseCaseCameraRequestControlImpl {
        state3AControl =
            State3AControl(cameraProperties, NoOpAutoFlashAEModeDisabler, fakeUseCaseThreads)
        torchControl = TorchControl(cameraProperties, state3AControl, fakeUseCaseThreads)
        flashControl =
            FlashControl(
                    cameraProperties = cameraProperties,
                    state3AControl = state3AControl,
                    threads = fakeUseCaseThreads,
                    torchControl = torchControl,
                    useFlashModeTorchFor3aUpdate = NotUseFlashModeTorchFor3aUpdate,
                )
                .apply { setScreenFlash(this@CapturePipelineTest.screenFlash) }
        val llbControl =
            if (enableLowLightBoost) {
                LowLightBoostControl(
                    cameraProperties.metadata,
                    state3AControl,
                    fakeUseCaseThreads,
                    comboRequestListener,
                )
            } else {
                null
            }
        capturePipeline =
            createCapturePipeline(
                cameraProperties = cameraProperties,
                useTorchAsFlash = NotUseTorchAsFlash,
                lowLightBoostControl = llbControl,
            )
        return createRealRequestControl(pipeline = capturePipeline, state3A = state3AControl)
            .also { realRequestControl ->
                state3AControl.requestControl = realRequestControl
                torchControl.requestControl = realRequestControl
                flashControl.requestControl = realRequestControl
                llbControl?.requestControl = realRequestControl
                fakeUseCaseCameraState.updateAsync(streams = setOf(fakeStreamId)).await()
                llbControl?.setLowLightBoostAsync(true)?.await()
            }
    }

    private fun createRealRequestControl(
        pipeline: CapturePipeline = capturePipeline,
        state3A: State3AControl = state3AControl,
    ) =
        UseCaseCameraRequestControlImpl(
            capturePipelineProvider = { pipeline },
            state3AControlProvider = { state3A },
            useCaseCameraStateProvider = { fakeUseCaseCameraState },
            useCaseCameraContext = fakeUseCaseCameraContext,
            useCaseSurfaceManagerProvider = { mock() },
            threads = fakeUseCaseThreads,
        )

    private fun createCapturePipeline(
        cameraProperties: CameraProperties = fakeCameraProperties,
        useTorchAsFlash: UseTorchAsFlash = NotUseTorchAsFlash,
        lowLightBoostControl: LowLightBoostControl? = null,
    ) =
        CapturePipelineImpl(
            configAdapter =
                CaptureConfigAdapter(
                    cameraProperties,
                    fakeUseCaseCameraContext,
                    fakeZslControl,
                    fakeUseCaseThreads,
                    NoOpTemplateParamsOverride,
                ),
            cameraProperties = cameraProperties,
            requestListener = comboRequestListener,
            threads = fakeUseCaseThreads,
            torchControl = torchControl,
            useCaseCameraContext = fakeUseCaseCameraContext,
            useCaseCameraStateProvider = { fakeUseCaseCameraState },
            useTorchAsFlash = useTorchAsFlash,
            flashControl = flashControl,
            videoUsageControl = VideoUsageControl(),
            lowLightBoostControl = lowLightBoostControl,
        )

    // TODO(wenhungteng@): Porting overrideAeModeForStillCapture_quirkAbsent_notOverride,
    //  overrideAeModeForStillCapture_aePrecaptureStarted_override,
    //  overrideAeModeForStillCapture_aePrecaptureFinish_notOverride,
    //  overrideAeModeForStillCapture_noAePrecaptureTriggered_notOverride

    private fun List<Request>.complete() {
        // Callback capture complete.
        forEach { request ->
            request.listeners.forEach {
                it.onTotalCaptureResult(
                    requestMetadata = FakeRequestMetadata(),
                    frameNumber = CameraFrameNumber(100L),
                    totalCaptureResult = FakeFrameInfo(),
                )
            }
        }
    }

    private fun ComboRequestListener.simulate3aConvergence() {
        simulateRepeatingResult(
            resultParameters =
                mapOf(
                    CaptureResult.CONTROL_AE_STATE to CaptureResult.CONTROL_AE_STATE_CONVERGED,
                    CaptureResult.CONTROL_AF_STATE to CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED,
                    CaptureResult.CONTROL_AWB_STATE to CaptureResult.CONTROL_AWB_STATE_CONVERGED,
                )
        )
    }

    private fun ComboRequestListener.simulateRepeatingResult(
        initialDelay: Long = 100,
        period: Long = 100, // in milliseconds
        requestParameters: Map<CaptureRequest.Key<*>, Any> = mutableMapOf(),
        resultParameters: Map<CaptureResult.Key<*>, Any> = mutableMapOf(),
        onResultSubmitted: (FrameInfo) -> Unit = {},
    ) {
        let { listener ->
            runningRepeatingJob =
                fakeUseCaseThreads.scope.launch {
                    delay(initialDelay)

                    // the counter uses 1000 frames for repeating request instead of infinity so
                    // that
                    // coroutine can complete and lead to an idle state, should be sufficient for
                    // all
                    // our testing purposes here
                    var counter = 1000
                    while (counter-- > 0) {
                        val fakeRequestMetadata =
                            FakeRequestMetadata(requestParameters = requestParameters)
                        val fakeFrameMetadata = FakeFrameMetadata(resultMetadata = resultParameters)
                        val fakeFrameInfo =
                            FakeFrameInfo(
                                metadata = fakeFrameMetadata,
                                requestMetadata = fakeRequestMetadata,
                            )
                        listener.onTotalCaptureResult(
                            requestMetadata = fakeRequestMetadata,
                            frameNumber = CameraFrameNumber(101L),
                            totalCaptureResult = fakeFrameInfo,
                        )
                        onResultSubmitted(fakeFrameInfo)
                        delay(period)
                    }
                }
        }
    }

    private suspend fun <T> Collection<Deferred<T>>.awaitAllWithTimeout(
        timeMillis: Long = TimeUnit.SECONDS.toMillis(5)
    ) =
        checkNotNull(withTimeoutOrNull(timeMillis) { awaitAll() }) {
            "Cannot complete the Deferred within $timeMillis"
        }

    /**
     * Advances TestScope coroutine to idle state (i.e. all tasks completed) before trying to
     * acquire semaphore immediately.
     *
     * This saves time by not having to explicitly wait for a semaphore status to be updated.
     */
    private fun Semaphore.tryAcquire(testScope: TestScope): Boolean {
        testScope.advanceUntilIdle()
        return tryAcquire()
    }

    private suspend fun CapturePipeline.submitStillCaptures(
        configs: List<CaptureConfig>,
        requestTemplate: RequestTemplate,
        sessionConfigOptions: androidx.camera.core.impl.Config,
        @ImageCapture.CaptureMode captureMode: Int,
        @ImageCapture.FlashType flashType: Int,
        @ImageCapture.FlashMode flashMode: Int,
    ): List<Deferred<Void?>> =
        submitStillCaptures(
            configs = configs,
            requestTemplate = requestTemplate,
            sessionConfigOptions = { sessionConfigOptions },
            captureMode = captureMode,
            flashType = flashType,
            flashMode = flashMode,
        )
}
