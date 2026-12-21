/*
 * Copyright 2020 The Android Open Source Project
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

package androidx.camera.video.internal.encoder

import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.os.SystemClock
import androidx.camera.camera2.Camera2Config
import androidx.camera.core.CameraXConfig
import androidx.camera.core.DynamicRange
import androidx.camera.core.Logger
import androidx.camera.core.Preview
import androidx.camera.core.SurfaceRequest
import androidx.camera.core.impl.CameraInfoInternal
import androidx.camera.core.impl.Timebase
import androidx.camera.core.impl.utils.executor.CameraXExecutors
import androidx.camera.core.internal.CameraUseCaseAdapter
import androidx.camera.testing.impl.CameraUtil
import androidx.camera.testing.impl.CameraXUtil
import androidx.camera.testing.impl.IgnoreVideoRecordingProblematicDeviceRule
import androidx.camera.testing.impl.SurfaceTextureProvider
import androidx.camera.video.Quality
import androidx.camera.video.Recorder
import androidx.camera.video.internal.compat.quirk.DeviceQuirks
import androidx.camera.video.internal.compat.quirk.ExtraSupportedResolutionQuirk
import androidx.concurrent.futures.ResolvableFuture
import androidx.test.core.app.ApplicationProvider
import androidx.test.filters.LargeTest
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.truth.Truth.assertThat
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Assume.assumeFalse
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers.any
import org.mockito.Mockito.atLeast
import org.mockito.Mockito.clearInvocations
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.inOrder
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.timeout
import org.mockito.Mockito.verify
import org.mockito.invocation.InvocationOnMock

private const val TAG = "VideoEncoderTest"
private const val MIME_TYPE = MediaFormat.MIMETYPE_VIDEO_AVC
private const val BIT_RATE = 10 * 1024 * 1024 // 10M
private const val COLOR_FORMAT = MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface
private const val FRAME_RATE = 30
private const val I_FRAME_INTERVAL = 1

@LargeTest
@RunWith(Parameterized::class)
@Suppress("DEPRECATION")
class VideoEncoderTest(private val implName: String, private val cameraConfig: CameraXConfig) {

    @get:Rule
    val cameraRule =
        CameraUtil.grantCameraPermissionAndPreTestAndPostTest(
            CameraUtil.PreTestCameraIdList(cameraConfig)
        )

    @get:Rule val skipRule: TestRule = IgnoreVideoRecordingProblematicDeviceRule()

    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun data() = listOf(arrayOf(Camera2Config::class.simpleName, Camera2Config.defaultConfig()))

        private val INPUT_TIMEBASE = Timebase.UPTIME
    }

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val dynamicRange = DynamicRange.SDR

    private lateinit var camera: CameraUseCaseAdapter
    private lateinit var videoEncoder: EncoderImpl
    private lateinit var videoEncoderConfig: VideoEncoderConfig
    private lateinit var videoEncoderCallback: EncoderCallback
    private lateinit var previewForVideoEncoder: Preview
    private lateinit var preview: Preview
    private lateinit var encoderExecutor: Executor
    private lateinit var latestSurfaceReadyToRelease: ResolvableFuture<Void>

    @Before
    fun setUp() {
        val cameraSelector = CameraUtil.assumeFirstAvailableCameraSelector()

        // Skip for b/241876294
        assumeFalse(
            "Skip test for devices with ExtraSupportedResolutionQuirk, since the extra" +
                " resolutions cannot be used when the provided surface is an encoder surface.",
            DeviceQuirks.get(ExtraSupportedResolutionQuirk::class.java) != null,
        )

        CameraXUtil.initialize(context, cameraConfig).get()

        camera = CameraUtil.createCameraUseCaseAdapter(context, cameraSelector)

        encoderExecutor = CameraXExecutors.ioExecutor()

        // Binding one more preview use case to create a surface texture, this is for testing on
        // Pixel API 26, it needs a surface texture at least.
        preview = Preview.Builder().build()
        instrumentation.runOnMainSync {
            preview.surfaceProvider = SurfaceTextureProvider.createSurfaceTextureProvider()
        }

        previewForVideoEncoder = Preview.Builder().build()

        instrumentation.runOnMainSync {
            // Must put preview before previewForVideoEncoder while addUseCases, otherwise an issue
            // on Samsung device will occur. See b/196755459.
            camera.addUseCases(listOf(preview, previewForVideoEncoder))
        }
    }

    @After
    fun tearDown() {
        // Stop the encoder while its input surface is still attached to the camera to avoid
        // crashing mediaserver on devices with StopCodecAfterSurfaceRemovalCrashMediaServerQuirk.
        if (::videoEncoder.isInitialized) {
            stopVideoEncoder()
        }

        if (::camera.isInitialized) {
            camera.apply {
                instrumentation.runOnMainSync {
                    removeUseCases(setOf(previewForVideoEncoder, preview))
                }
            }
        }

        if (::latestSurfaceReadyToRelease.isInitialized) {
            latestSurfaceReadyToRelease.addListener(
                {
                    if (::videoEncoder.isInitialized) {
                        videoEncoder.release()
                    }
                },
                CameraXExecutors.directExecutor(),
            )
        }

        // Ensure all cameras are released for the next test
        CameraXUtil.shutdown()[10, TimeUnit.SECONDS]
    }

    private fun stopVideoEncoder() {
        val stopLatch = CountDownLatch(1)
        videoEncoder.mEncoderExecutor.execute {
            when (videoEncoder.mState) {
                EncoderImpl.InternalState.CONFIGURED,
                EncoderImpl.InternalState.RELEASED -> stopLatch.countDown()
                EncoderImpl.InternalState.PENDING_RELEASE ->
                    videoEncoder.releasedFuture.addListener(
                        stopLatch::countDown,
                        CameraXExecutors.directExecutor(),
                    )
                else -> {
                    val completeAfterReset = {
                        // Defer onto mEncoderExecutor so resetStoppedCodec() finishes before
                        // tearDown() removes the camera surface.
                        videoEncoder.mEncoderExecutor.execute(stopLatch::countDown)
                    }
                    videoEncoder.setEncoderCallback(
                        object : EncoderCallback {
                            override fun onEncodeStart() {}

                            override fun onEncodeStop() = completeAfterReset()

                            override fun onEncodeError(e: EncodeException) = completeAfterReset()

                            override fun onEncodedData(encodedData: EncodedData) =
                                encodedData.close()

                            override fun onOutputConfigUpdate(outputConfig: OutputConfig) {}
                        },
                        CameraXExecutors.directExecutor(),
                    )
                    // No-op in STOPPING/ERROR; callback still fires once the in-flight stop ends.
                    videoEncoder.stop()
                }
            }
        }
        try {
            if (!stopLatch.await(5, TimeUnit.SECONDS)) {
                Logger.w(TAG, "Timed out stopping video encoder in tearDown.")
            }
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
    }

    @Test
    fun canGetEncoderInfo() {
        initVideoEncoder()

        assertThat(videoEncoder.encoderInfo).isNotNull()
    }

    @Test
    fun canRestartVideoEncoder() {
        // Arrange.
        initVideoEncoder()
        videoEncoder.start()
        var inOrder = inOrder(videoEncoderCallback)
        inOrder.verify(videoEncoderCallback, timeout(15000L)).onEncodeStart()
        inOrder.verify(videoEncoderCallback, timeout(15000L).atLeast(5)).onEncodedData(any())
        videoEncoder.stop()
        inOrder.verify(videoEncoderCallback, timeout(5000L)).onEncodeStop()
        clearInvocations(videoEncoderCallback)

        // Act.
        videoEncoder.start()

        // Assert.
        inOrder = inOrder(videoEncoderCallback)
        inOrder.verify(videoEncoderCallback, timeout(15000L)).onEncodeStart()
        inOrder.verify(videoEncoderCallback, timeout(15000L).atLeast(5)).onEncodedData(any())

        // Act.
        videoEncoder.stop()

        // Assert.
        inOrder.verify(videoEncoderCallback, timeout(5000L)).onEncodeStop()
    }

    @Test
    fun canPauseResumeVideoEncoder() {
        initVideoEncoder()

        videoEncoder.start()

        verify(videoEncoderCallback, timeout(15000L).atLeast(5)).onEncodedData(any())

        videoEncoder.pause()

        verify(videoEncoderCallback, timeout(5000L)).onEncodePaused()

        clearInvocations(videoEncoderCallback)

        videoEncoder.start()

        verify(videoEncoderCallback, timeout(15000L).atLeast(5)).onEncodedData(any())
    }

    @Test
    fun pauseResumeVideoEncoder_getChronologicalData() {
        initVideoEncoder()

        val inOrder = inOrder(videoEncoderCallback)

        videoEncoder.start()
        inOrder.verify(videoEncoderCallback, timeout(15000L).atLeast(5)).onEncodedData(any())

        videoEncoder.pause()
        inOrder.verify(videoEncoderCallback, timeout(5000L)).onEncodePaused()

        videoEncoder.start()
        inOrder.verify(videoEncoderCallback, timeout(15000L).atLeast(5)).onEncodedData(any())

        val captor = ArgumentCaptor.forClass(EncodedData::class.java)
        verify(videoEncoderCallback, atLeast(/*start*/ 5 + /*resume*/ 5))
            .onEncodedData(captor.capture())
        verifyDataInChronologicalOrder(captor.allValues)
    }

    @Test
    fun startVideoEncoder_firstEncodedDataIsKeyFrame() {
        initVideoEncoder()

        videoEncoder.start()
        val captor = ArgumentCaptor.forClass(EncodedData::class.java)
        verify(videoEncoderCallback, timeout(15000L).atLeastOnce()).onEncodedData(captor.capture())

        assertThat(isKeyFrame(captor.allValues.first().bufferInfo)).isTrue()

        videoEncoder.stop()

        verify(videoEncoderCallback, timeout(5000L)).onEncodeStop()
    }

    @Test
    fun resumeVideoEncoder_firstEncodedDataIsKeyFrame() {
        initVideoEncoder()

        videoEncoder.start()
        verify(videoEncoderCallback, timeout(15000L).atLeast(5)).onEncodedData(any())

        videoEncoder.pause()
        verify(videoEncoderCallback, timeout(5000L)).onEncodePaused()

        clearInvocations(videoEncoderCallback)

        videoEncoder.start()
        val captor = ArgumentCaptor.forClass(EncodedData::class.java)
        verify(videoEncoderCallback, timeout(15000L).atLeastOnce()).onEncodedData(captor.capture())

        assertThat(isKeyFrame(captor.allValues.first().bufferInfo)).isTrue()
    }

    @Test
    fun bufferTimeIsUptime() {
        initVideoEncoder()

        // Skip test if the difference between uptime and realtime is too close to avoid test flaky.
        // Note: Devices such as lab devices always have usb-plugged, so the uptime and realtime
        // may always be the same and be skipped.
        // TODO(b/199486135): Find a way to make the uptime differ from realtime in lab devices
        assumeTrue(abs(SystemClock.elapsedRealtime() - SystemClock.uptimeMillis()) > 3000)

        videoEncoder.start()
        val captor = ArgumentCaptor.forClass(EncodedData::class.java)
        verify(videoEncoderCallback, timeout(15000L).atLeast(5)).onEncodedData(captor.capture())

        val bufferTimeUs = captor.value.presentationTimeUs
        val uptimeUs = TimeUnit.MILLISECONDS.toMicros(SystemClock.uptimeMillis())
        val realtimeUs = TimeUnit.MILLISECONDS.toMicros(SystemClock.elapsedRealtime())
        val isCloseToUptime = abs(bufferTimeUs - uptimeUs) <= abs(bufferTimeUs - realtimeUs)

        assertThat(isCloseToUptime).isTrue()
    }

    @Test
    fun stopVideoEncoder_reachStopTime() {
        initVideoEncoder()

        videoEncoder.start()
        verify(videoEncoderCallback, timeout(15000L).atLeast(5)).onEncodedData(any())

        val stopTimeUs = TimeUnit.NANOSECONDS.toMicros(System.nanoTime())

        videoEncoder.stop()
        verify(videoEncoderCallback, timeout(5000L)).onEncodeStop()

        // If the last data timestamp is null, it means the encoding is probably stopped because of
        // timeout.
        // Skip null since it could be a device performance issue which is out of the test scope.
        assumeTrue(videoEncoder.mLastDataStopTimestamp != null)
        assertThat(videoEncoder.mLastDataStopTimestamp).isAtLeast(stopTimeUs)
    }

    @Test
    fun releaseVideoEncoderWithoutStart_doesNotLeakCodecThread() {
        // See b/573671138: releasing a surface-input codec that was never started may leak a
        // native codec thread.
        val config = createVideoEncoderConfig()
        val baseline = countLeakProneCodecThreads()

        repeat(3) {
            // The encoder is configured with a surface input but never started.
            val encoder = EncoderImpl(encoderExecutor, config)
            encoder.release()
            encoder.releasedFuture.get(5, TimeUnit.SECONDS)
        }

        // The native thread exits asynchronously after the codec is released.
        assertThat(awaitLeakProneCodecThreadCount(baseline)).isEqualTo(baseline)
    }

    @Test
    fun releaseStartedVideoEncoder_waitsForOutstandingEncodedDataToBeClosed() {
        // Arrange: hold the first encoded data without closing it.
        initVideoEncoder()
        val heldEncodedData = holdFirstEncodedData()
        videoEncoder.start()
        val encodedData = heldEncodedData.get(15, TimeUnit.SECONDS)

        try {
            // Act: release the started encoder while the encoded data is still held.
            videoEncoder.release()

            // Assert: the codec is not released until the encoded data is closed.
            assertThrows(TimeoutException::class.java) {
                videoEncoder.releasedFuture.get(500, TimeUnit.MILLISECONDS)
            }
        } finally {
            // Act: close the held encoded data. Always close it so that the codec is released
            // even if the assertion fails.
            encodedData.close()
        }

        // Assert: the output buffer is returned to the codec before it is released.
        encodedData.closedFuture.get(5, TimeUnit.SECONDS)
        videoEncoder.releasedFuture.get(5, TimeUnit.SECONDS)
    }

    /**
     * Makes the encoder callback hold the first encoded data without closing it, and closes the
     * rest.
     *
     * @return a future that completes with the held encoded data.
     */
    private fun holdFirstEncodedData(): ResolvableFuture<EncodedData> {
        val heldEncodedData = ResolvableFuture.create<EncodedData>()
        doAnswer { args: InvocationOnMock ->
                val encodedData: EncodedData = args.getArgument(0)
                if (!heldEncodedData.set(encodedData)) {
                    encodedData.close()
                }
                null
            }
            .`when`(videoEncoderCallback)
            .onEncodedData(any())
        return heldEncodedData
    }

    @Test
    @SdkSuppress(minSdkVersion = 29)
    fun startVideoEncoderAfterFramesQueuedWhileConfigured_dropsPreStartFramesAndEncodes() {
        initVideoEncoder(inputTimebase = (camera.cameraInfo as CameraInfoInternal).timebase)
        val firstBatchLatch = CountDownLatch(4)
        val secondBatchLatch = CountDownLatch(30)
        val frameCount = AtomicInteger(0)
        val preStartCutoffTimeUs = AtomicLong(0L)
        instrumentation.runOnMainSync {
            preview.surfaceProvider =
                SurfaceTextureProvider.createAutoDrainingSurfaceTextureProvider {
                    val count = frameCount.incrementAndGet()
                    if (count <= 4) {
                        if (count == 4) {
                            preStartCutoffTimeUs.set(
                                TimeUnit.NANOSECONDS.toMicros(System.nanoTime())
                            )
                        }
                        firstBatchLatch.countDown()
                    } else {
                        secondBatchLatch.countDown()
                    }
                }
        }
        // Wait for camera frames to reach the configured encoder's input surface while it is
        // still in CONFIGURED state.
        assertThat(firstBatchLatch.await(15, TimeUnit.SECONDS)).isTrue()
        // Wait for 30 additional camera frames (exceeding deep camera HAL lookahead pipelines such
        // as EIS/LLV) so pre-start frames reach the suspended encoder surface and no frame with
        // sensor timestamp < preStartCutoffTimeUs remains in flight when start() resumes it.
        assertThat(secondBatchLatch.await(15, TimeUnit.SECONDS)).isTrue()

        // Start from timestamp 0 so EncoderImpl does not filter pre-start frames by
        // mStartStopTimeRangeUs; only suspending the input surface while CONFIGURED drops them.
        videoEncoder.start(0L)
        val inOrder = inOrder(videoEncoderCallback)
        inOrder.verify(videoEncoderCallback, timeout(15000L)).onEncodeStart()
        val captor = ArgumentCaptor.forClass(EncodedData::class.java)
        inOrder
            .verify(videoEncoderCallback, timeout(15000L).atLeast(5))
            .onEncodedData(captor.capture())
        assertThat(captor.allValues.first().presentationTimeUs)
            .isAtLeast(preStartCutoffTimeUs.get())
        assertThat(captor.allValues.first().isKeyFrame).isTrue()

        videoEncoder.stop()
        inOrder.verify(videoEncoderCallback, timeout(5000L)).onEncodeStop()
        verify(videoEncoderCallback, never()).onEncodeError(any())
    }

    @Test
    fun stopVideoEncoder_withoutSourceStopped_previewContinuesWithoutBlocking() {
        // No-regression liveness check (b/597974919): stopping a video encoder while the camera
        // is still streaming into its persistent input surface must continue discarding frames
        // without stalling preview before signalSourceStopped() is called.
        val postStopPreviewLatch = CountDownLatch(60)
        val countPostStopFrames = AtomicBoolean(false)
        instrumentation.runOnMainSync {
            preview.surfaceProvider =
                SurfaceTextureProvider.createAutoDrainingSurfaceTextureProvider {
                    if (countPostStopFrames.get()) {
                        postStopPreviewLatch.countDown()
                    }
                }
        }
        initVideoEncoder()

        videoEncoder.start()
        var inOrder = inOrder(videoEncoderCallback)
        inOrder.verify(videoEncoderCallback, timeout(15000L)).onEncodeStart()
        inOrder.verify(videoEncoderCallback, timeout(15000L).atLeast(5)).onEncodedData(any())

        videoEncoder.stop()
        inOrder.verify(videoEncoderCallback, timeout(5000L)).onEncodeStop()
        verify(videoEncoderCallback, never()).onEncodeError(any())

        // Without calling signalSourceStopped(), verify preview continues receiving far more
        // frames than the input surface BufferQueue depth (allow a 2 fps floor for low-light
        // enclosures or slow emulators).
        countPostStopFrames.set(true)
        assertThat(postStopPreviewLatch.await(30, TimeUnit.SECONDS)).isTrue()

        // Encoder must still restart and stop cleanly afterwards.
        clearInvocations(videoEncoderCallback)
        videoEncoder.start()
        inOrder = inOrder(videoEncoderCallback)
        inOrder.verify(videoEncoderCallback, timeout(15000L)).onEncodeStart()
        inOrder.verify(videoEncoderCallback, timeout(15000L).atLeast(5)).onEncodedData(any())
        videoEncoder.stop()
        inOrder.verify(videoEncoderCallback, timeout(5000L)).onEncodeStop()
        verify(videoEncoderCallback, never()).onEncodeError(any())
    }

    private fun createVideoEncoderConfig(
        inputTimebase: Timebase = INPUT_TIMEBASE
    ): VideoEncoderConfig {
        val cameraInfo = camera.cameraInfo as CameraInfoInternal
        val quality = Quality.LOWEST
        val videoCapabilities = Recorder.getVideoCapabilities(cameraInfo)
        val resolution = videoCapabilities.getResolution(quality, dynamicRange)!!

        return VideoEncoderConfig.builder()
            .setInputTimebase(inputTimebase)
            .setBitrate(BIT_RATE)
            .setColorFormat(COLOR_FORMAT)
            .setCaptureFrameRate(FRAME_RATE)
            .setEncodeFrameRate(FRAME_RATE)
            .setIFrameInterval(I_FRAME_INTERVAL)
            .setMimeType(MIME_TYPE)
            .setResolution(resolution)
            .build()
    }

    private fun initVideoEncoder(inputTimebase: Timebase = INPUT_TIMEBASE) {
        // init video encoder
        videoEncoderConfig = createVideoEncoderConfig(inputTimebase)

        videoEncoderCallback = mock(EncoderCallback::class.java)
        doAnswer { args: InvocationOnMock ->
                val encodedData: EncodedData = args.getArgument(0)
                encodedData.close()
                null
            }
            .`when`(videoEncoderCallback)
            .onEncodedData(any())

        videoEncoder = EncoderImpl(encoderExecutor, videoEncoderConfig)

        videoEncoder.setEncoderCallback(videoEncoderCallback, CameraXExecutors.directExecutor())

        val surface = (videoEncoder.input as Encoder.SurfaceInput).surface

        instrumentation.runOnMainSync {
            previewForVideoEncoder.setSurfaceProvider { request: SurfaceRequest ->
                val surfaceReadyToRelease = ResolvableFuture.create<Void>()
                request.provideSurface(surface, CameraXExecutors.directExecutor()) {
                    surfaceReadyToRelease.set(null)
                }
                latestSurfaceReadyToRelease = surfaceReadyToRelease
            }
        }
    }

    private fun verifyDataInChronologicalOrder(encodedDataList: List<EncodedData>) {
        // For each item indexed by n and n+1, verify that the timestamp of n is less than n+1.
        encodedDataList.take(encodedDataList.size - 1).forEachIndexed { index, _ ->
            assertThat(encodedDataList[index].presentationTimeUs)
                .isLessThan(encodedDataList[index + 1].presentationTimeUs)
        }
    }

    private fun isKeyFrame(bufferInfo: MediaCodec.BufferInfo): Boolean {
        return bufferInfo.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME != 0
    }

    private fun awaitLeakProneCodecThreadCount(expected: Int): Int = runBlocking {
        withTimeoutOrNull(2_000L) {
            while (countLeakProneCodecThreads() > expected) {
                delay(50L)
            }
        }
        countLeakProneCodecThreads()
    }

    /** Counts the codec threads leaked by b/573671138 (named C2OMXNode on older versions). */
    private fun countLeakProneCodecThreads(): Int =
        File("/proc/self/task").listFiles().orEmpty().count { task ->
            runCatching { File(task, "comm").readText().trim() }.getOrDefault("") in
                setOf("C2NodeImpl", "C2OMXNode")
        }
}
