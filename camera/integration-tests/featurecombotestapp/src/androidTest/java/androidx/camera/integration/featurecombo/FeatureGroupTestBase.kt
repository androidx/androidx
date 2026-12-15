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

package androidx.camera.integration.featurecombo

import android.annotation.SuppressLint
import android.content.Context
import android.hardware.DataSpace
import android.hardware.DataSpace.TRANSFER_HLG
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.os.Build
import android.os.SystemClock
import android.util.Log
import android.util.Range
import android.util.Size
import androidx.annotation.RequiresApi
import androidx.camera.camera2.Camera2Config
import androidx.camera.camera2.adapter.awaitUntil
import androidx.camera.camera2.compat.quirk.DeviceQuirks
import androidx.camera.camera2.compat.quirk.ExtraCroppingQuirk
import androidx.camera.core.AspectRatio
import androidx.camera.core.CameraInfo
import androidx.camera.core.CameraSelector
import androidx.camera.core.CameraXConfig
import androidx.camera.core.DynamicRange
import androidx.camera.core.ExtendableBuilder
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCapture.getImageCaptureCapabilities
import androidx.camera.core.Preview
import androidx.camera.core.Preview.getPreviewCapabilities
import androidx.camera.core.UseCase
import androidx.camera.core.featuregroup.GroupableFeature
import androidx.camera.core.featuregroup.GroupableFeature.Companion.FPS_60
import androidx.camera.core.featuregroup.GroupableFeature.Companion.HDR_HLG10
import androidx.camera.core.featuregroup.GroupableFeature.Companion.IMAGE_ULTRA_HDR
import androidx.camera.core.featuregroup.GroupableFeature.Companion.PREVIEW_STABILIZATION
import androidx.camera.core.featuregroup.impl.feature.FeatureTypeInternal
import androidx.camera.core.impl.CameraInfoInternal
import androidx.camera.core.impl.SurfaceConfig
import androidx.camera.core.impl.utils.AspectRatioUtil
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.takePicture
import androidx.camera.integration.featurecombo.AppUseCase.IMAGE_ANALYSIS
import androidx.camera.integration.featurecombo.AppUseCase.IMAGE_CAPTURE
import androidx.camera.integration.featurecombo.AppUseCase.PREVIEW
import androidx.camera.integration.featurecombo.AppUseCase.VIDEO_CAPTURE
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.testing.impl.AndroidUtil
import androidx.camera.testing.impl.Camera2CaptureCallbackImpl
import androidx.camera.testing.impl.CameraUtil
import androidx.camera.testing.impl.SurfaceTextureProvider.createAutoDrainingSurfaceTextureProvider
import androidx.camera.testing.impl.UltraHdrImageVerification.assertJpegUltraHdr
import androidx.camera.testing.impl.WakelockEmptyActivityRule
import androidx.camera.testing.impl.fakes.FakeLifecycleOwner
import androidx.camera.testing.impl.util.Camera2InteropUtil
import androidx.camera.video.GroupableFeatures.FHD_RECORDING
import androidx.camera.video.GroupableFeatures.HD_RECORDING
import androidx.camera.video.GroupableFeatures.QHD_RECORDING
import androidx.camera.video.GroupableFeatures.SD_RECORDING
import androidx.camera.video.GroupableFeatures.UHD_RECORDING
import androidx.camera.video.GroupableFeatures.VIDEO_STABILIZATION
import androidx.camera.video.Recorder
import androidx.camera.video.VideoCapture
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assume.assumeFalse
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule

open class FeatureGroupTestBase(
    private val cameraSelector: CameraSelector,
    private val implName: String,
    private val cameraXConfig: CameraXConfig,
) {
    @get:Rule(order = 0) val wakelockEmptyActivityRule = WakelockEmptyActivityRule()

    @get:Rule(order = 1)
    val useCamera =
        CameraUtil.grantCameraPermissionAndPreTestAndPostTest(
            PRE_TEST_CAMERA,
            PRE_TEST_CAMERA_ID_LIST,
        )

    private val context = ApplicationProvider.getApplicationContext<Context>()
    protected lateinit var cameraProvider: ProcessCameraProvider
    protected lateinit var fakeLifecycleOwner: FakeLifecycleOwner

    private val sessionCaptureCallback = Camera2CaptureCallbackImpl()

    protected val previewDataSpace = AtomicInteger(DataSpace.DATASPACE_UNKNOWN)
    protected val previewFrameCountDownLatch = AtomicReference(CountDownLatch(5))

    private fun createPreview(aspectRatio: Int) =
        Preview.Builder()
            .apply {
                applyResolutionSelector(
                    aspectRatio,
                    resolutionSelectorSetter = ::setResolutionSelector,
                )

                applySessionCaptureCallback()
            }
            .build()
            .apply {
                val latch = CountDownLatch(5)
                previewFrameCountDownLatch.set(latch)
                previewDataSpace.set(DataSpace.DATASPACE_UNKNOWN)
                runBlocking {
                    withContext(Dispatchers.Main) {
                        surfaceProvider =
                            createAutoDrainingSurfaceTextureProvider { surfaceTexture ->
                                if (Build.VERSION.SDK_INT >= 33) {
                                    val ds = surfaceTexture.dataSpace
                                    if (ds != DataSpace.DATASPACE_UNKNOWN) {
                                        previewDataSpace.set(ds)
                                    }
                                }
                                latch.countDown()
                            }
                    }
                }
            }

    private fun createImageCapture(aspectRatio: Int) =
        ImageCapture.Builder()
            .apply {
                applyResolutionSelector(
                    aspectRatio,
                    resolutionSelectorSetter = ::setResolutionSelector,
                )

                applySessionCaptureCallback()
            }
            .build()

    private fun createImageAnalysis(aspectRatio: Int) =
        ImageAnalysis.Builder()
            .apply {
                applyResolutionSelector(
                    aspectRatio,
                    resolutionSelectorSetter = ::setResolutionSelector,
                )

                applySessionCaptureCallback()
            }
            .build()
            .apply {
                setAnalyzer(Dispatchers.Default.asExecutor()) {
                    // Fake analyzer, do nothing. Close the ImageProxy immediately to prevent
                    // the closing of the CameraDevice from being stuck.
                    it.close()
                }
            }

    private fun createVideoCapture(aspectRatio: Int) =
        VideoCapture.Builder(Recorder.Builder().setAspectRatio(aspectRatio).build())
            .apply { applySessionCaptureCallback() }
            .build()

    private fun applyResolutionSelector(
        aspectRatio: Int,
        resolutionSelectorSetter: (ResolutionSelector) -> Unit,
    ) {
        if (aspectRatio != AspectRatio.RATIO_DEFAULT) {
            resolutionSelectorSetter(
                ResolutionSelector.Builder()
                    .setAspectRatioStrategy(
                        AspectRatioStrategy(aspectRatio, AspectRatioStrategy.FALLBACK_RULE_AUTO)
                    )
                    .build()
            )
        }
    }

    protected fun List<AppUseCase>.toUseCases(aspectRatio: Int = AspectRatio.RATIO_DEFAULT) = map {
        when (it) {
            PREVIEW -> createPreview(aspectRatio)
            IMAGE_CAPTURE -> createImageCapture(aspectRatio)
            IMAGE_ANALYSIS -> createImageAnalysis(aspectRatio)
            VIDEO_CAPTURE -> createVideoCapture(aspectRatio)
        }
    }

    @Before
    fun setUp() = runBlocking {
        assumeTrue(CameraUtil.hasCameraWithLensFacing(cameraSelector.lensFacing!!))

        ProcessCameraProvider.configureInstance(cameraXConfig)
        cameraProvider = ProcessCameraProvider.getInstance(context)[10, TimeUnit.SECONDS]

        withContext(Dispatchers.Main) {
            fakeLifecycleOwner = FakeLifecycleOwner().apply { startAndResume() }
        }
    }

    @After
    fun tearDown() {
        // Clear the configuration even if setUp() failed before cameraProvider was assigned, e.g.
        // when ProcessCameraProvider.getInstance() timed out after configureInstance().
        ProcessCameraProvider.clearConfiguration()
    }

    /**
     * Skips the test on emulators when [features] contains [HDR_HLG10] and the camera advertises
     * [DynamicRange.HLG_10_BIT]: the emulator camera HAL advertises HLG10 support but can stall
     * while streaming 10-bit output, hanging flush() until the cameraserver watchdog aborts
     * (b/586597125, b/569835725).
     */
    protected fun assumeHlg10StreamingReliable(features: Collection<GroupableFeature>) {
        if (HDR_HLG10 !in features) return
        assumeFalse(
            "Emulator camera HAL cannot reliably stream or flush HLG10 frames (b/586597125)",
            AndroidUtil.isEmulator() &&
                cameraProvider
                    .getCameraInfo(cameraSelector)
                    .querySupportedDynamicRanges(setOf(DynamicRange.HLG_10_BIT))
                    .contains(DynamicRange.HLG_10_BIT),
        )
    }

    @SuppressLint("NewApi")
    protected suspend fun Set<GroupableFeature>.verifyFeatures(
        useCases: List<UseCase>,
        cameraInfo: CameraInfo,
        aspectRatio: Int = AspectRatio.RATIO_DEFAULT,
    ) {
        Log.d(TAG, "verifyFeatures: $this, useCases = $useCases")

        coroutineScope {
            map {
                async {
                    when {
                        it == HDR_HLG10 -> {
                            // Reaching this stage before API 33 means query API didn't work
                            // correctly
                            require(Build.VERSION.SDK_INT >= 33)
                            verifyHlg10Hdr(useCases, cameraInfo)
                        }
                        it == FPS_60 -> verify60Fps(cameraInfo)
                        it == PREVIEW_STABILIZATION ->
                            verifyPreviewStabilization(cameraInfo as CameraInfoInternal)
                        it == IMAGE_ULTRA_HDR -> {
                            // Reaching this stage before API 34 means query API didn't work
                            // correctly
                            require(Build.VERSION.SDK_INT >= 34)
                            verifyUltraHdr(useCases, cameraInfo)
                        }
                        it.featureTypeInternal == FeatureTypeInternal.RECORDING_QUALITY ->
                            verifyRecordingQuality(useCases, it, aspectRatio)
                    }
                }
            }
                .awaitAll()
        }
    }

    @RequiresApi(33)
    private suspend fun verifyHlg10Hdr(useCases: List<UseCase>, cameraInfo: CameraInfo) {
        assertThat(cameraInfo.querySupportedDynamicRanges(setOf(DynamicRange.HLG_10_BIT)))
            .contains(DynamicRange.HLG_10_BIT)

        useCases.forEach {
            when (it) {
                is Preview -> {
                    assertThat(it.dynamicRange).isEqualTo(DynamicRange.HLG_10_BIT)

                    assertWithMessage("Timed out waiting for preview frames")
                        .that(previewFrameCountDownLatch.get().await(5, TimeUnit.SECONDS))
                        .isTrue()

                    val dataspace = previewDataSpace.get()
                    if (dataspace != DataSpace.DATASPACE_UNKNOWN) {
                        val dataspaceTransfer = DataSpace.getTransfer(dataspace)
                        assertThat(dataspaceTransfer).isEqualTo(TRANSFER_HLG)
                    }
                }
                is VideoCapture<*> -> {
                    assertThat(it.dynamicRange).isEqualTo(DynamicRange.HLG_10_BIT)

                    // TODO: Check the actual recording
                }
            }
        }
    }

    private suspend fun verify60Fps(cameraInfo: CameraInfo) {
        assertThat(cameraInfo.supportedFrameRateRanges).contains(Range(60, 60))

        verifyCaptureResult(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, Range(60, 60))

        // Wait a little bit for the frame rate to settle
        delay(500)

        val lastFrameNumber = AtomicLong(-1)
        val frameCount = AtomicInteger(0)
        val startTime = AtomicLong(0L)
        val currentFps = AtomicReference(0.0)

        val result = sessionCaptureCallback.verify { _, captureResult ->
            val currentFrame = captureResult.frameNumber
            if (lastFrameNumber.getAndSet(currentFrame) != currentFrame) {
                frameCount.incrementAndGet()
            }

            val currentTime = SystemClock.elapsedRealtime()
            if (startTime.compareAndSet(0L, currentTime)) {
                // Start counting from the first observed frame in the window
                frameCount.set(0)
            }

            val timeDiff = currentTime - startTime.get()
            if (timeDiff >= 3000) { // Calculate over a 3-second window
                currentFps.set((frameCount.get() * 1000.0) / timeDiff)
                true // Complete verification
            } else {
                false
            }
        }

        val isCompleted = result.awaitUntil(timeoutMillis = 5000)
        assertWithMessage("Test failed to complete FPS verification in time")
            .that(isCompleted)
            .isTrue()

        assertWithMessage("Actual capture result FPS was too low: ${currentFps.get()}")
            .that(currentFps.get())
            .isGreaterThan(40.0)
    }

    private suspend fun verifyPreviewStabilization(cameraInfo: CameraInfo) {
        assertThat(getPreviewCapabilities(cameraInfo).isStabilizationSupported).isTrue()

        verifyCaptureResult(
            CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE,
            CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_PREVIEW_STABILIZATION,
        )
    }

    @RequiresApi(34)
    private suspend fun verifyUltraHdr(useCases: List<UseCase>, cameraInfo: CameraInfo) {
        assertThat(getImageCaptureCapabilities(cameraInfo).supportedOutputFormats)
            .contains(ImageCapture.OUTPUT_FORMAT_JPEG_ULTRA_HDR)

        val imageCapture = useCases.filterIsInstance<ImageCapture>().first()

        imageCapture.takePicture().assertJpegUltraHdr()
    }

    private fun verifyRecordingQuality(
        useCases: List<UseCase>,
        feature: GroupableFeature,
        aspectRatio: Int = AspectRatio.RATIO_DEFAULT,
    ) {
        val videoCapture = checkNotNull(useCases.firstOrNull { it is VideoCapture<*> })

        val expectedHeightRange =
            when (feature) {
                UHD_RECORDING -> Range(2160, 4319)
                QHD_RECORDING -> Range(1440, 2159)
                FHD_RECORDING -> Range(1080, 1439)
                HD_RECORDING -> Range(720, 1079)
                SD_RECORDING -> Range(241, 719)
                else -> throw IllegalStateException("Unknown recording quality feature: $feature")
            }

        val resolution =
            checkNotNull(videoCapture.attachedStreamSpec?.resolution).run {
                if (width >= height) this else Size(height, width)
            }

        val extraCroppingSize =
            DeviceQuirks[ExtraCroppingQuirk::class.java]?.getVerifiedResolution(
                SurfaceConfig.ConfigType.PRIV
            )
        if (extraCroppingSize != null && resolution == extraCroppingSize) {
            // Devices with ExtraCroppingQuirk (e.g. SM-G610F) intentionally force PRIV surfaces to
            // a verified resolution (1920x1080) to avoid hardware crop/stretch distortion
            // (b/190203334), overriding the preferred recording quality and aspect ratio.
            return
        }

        if (aspectRatio != AspectRatio.RATIO_DEFAULT) {
            assertWithMessage(
                    "AspectRatio matching failed for VideoCapture resolution = $resolution" +
                        ", feature = $feature, aspectRatio = $aspectRatio" +
                        ", expectedHeightRange = $expectedHeightRange"
                )
                .that(
                    AspectRatioUtil.hasMatchingAspectRatio(
                        resolution,
                        when (aspectRatio) {
                            AspectRatio.RATIO_16_9 -> AspectRatioUtil.ASPECT_RATIO_16_9
                            AspectRatio.RATIO_4_3 -> AspectRatioUtil.ASPECT_RATIO_4_3
                            else ->
                                throw IllegalStateException("Unknown aspect ratio: $aspectRatio")
                        },
                    )
                )
                .isTrue()
        }

        assertWithMessage(
                "Height range matching failed for VideoCapture resolution = $resolution" +
                    ", feature = $feature, aspectRatio = $aspectRatio" +
                    ", expectedHeightRange = $expectedHeightRange"
            )
            .that(expectedHeightRange.contains(resolution.height))
            .isTrue()
    }

    private suspend fun <T> verifyCaptureResult(
        captureKey: CaptureRequest.Key<T>,
        expectedValue: T,
    ) {
        var lastSubmittedValue: T? = null
        val result = sessionCaptureCallback.verify { captureRequest, _ ->
            captureRequest[captureKey]?.let { lastSubmittedValue = it }
            captureRequest[captureKey] == expectedValue
        }

        val isCompleted = result.awaitUntil(timeoutMillis = 10000)
        assertWithMessage(
                "Test failed while verifying a value of $expectedValue for $captureKey" +
                    ", lastSubmittedValue = $lastSubmittedValue"
            )
            .that(isCompleted)
            .isTrue()
    }

    private fun ExtendableBuilder<*>.applySessionCaptureCallback() {
        Camera2InteropUtil.setCameraCaptureSessionCallback(implName, this, sessionCaptureCallback)
    }

    companion object {
        // PreTestCamera and PreTestCameraIdList cache their result per instance. Share them across
        // all test instances so the device-level camera open check runs once per process instead
        // of once per parameterized test. The rest of the rule chain (permission grant and
        // PostTestCameraAvailability) still runs per test, so a @ClassRule is not used.
        private val PRE_TEST_CAMERA = CameraUtil.PreTestCamera()
        private val PRE_TEST_CAMERA_ID_LIST =
            CameraUtil.PreTestCameraIdList(Camera2Config.defaultConfig())

        /** The most common use case combinations expected for feature group API. */
        val useCaseCombinationsToTest =
            listOf(
                listOf(PREVIEW, IMAGE_CAPTURE),
                listOf(PREVIEW, VIDEO_CAPTURE),
                listOf(PREVIEW, IMAGE_CAPTURE, VIDEO_CAPTURE),
                listOf(PREVIEW, VIDEO_CAPTURE, IMAGE_ANALYSIS),
            )

        val allHighQualityFeatures =
            setOf(
                HDR_HLG10,
                FPS_60,
                PREVIEW_STABILIZATION,
                VIDEO_STABILIZATION,
                IMAGE_ULTRA_HDR,
                UHD_RECORDING,
            )

        val allFeatures =
            setOf(
                HDR_HLG10,
                FPS_60,
                PREVIEW_STABILIZATION,
                VIDEO_STABILIZATION,
                IMAGE_ULTRA_HDR,
                UHD_RECORDING,
                QHD_RECORDING,
                FHD_RECORDING,
                HD_RECORDING,
                SD_RECORDING,
            )

        private const val TAG = "FeatureGroupTestBase"
    }
}
