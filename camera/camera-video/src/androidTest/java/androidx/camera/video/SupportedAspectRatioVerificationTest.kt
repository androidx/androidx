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

package androidx.camera.video

import android.Manifest
import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.util.Log
import android.util.Rational
import androidx.camera.camera2.Camera2Config
import androidx.camera.core.AspectRatio
import androidx.camera.core.AspectRatio.RATIO_16_9
import androidx.camera.core.AspectRatio.RATIO_4_3
import androidx.camera.core.AspectRatio.RATIO_DEFAULT
import androidx.camera.core.Camera
import androidx.camera.core.CameraInfo
import androidx.camera.core.CameraSelector
import androidx.camera.core.DynamicRange
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.UseCase
import androidx.camera.core.impl.utils.AspectRatioUtil.ASPECT_RATIO_16_9
import androidx.camera.core.impl.utils.AspectRatioUtil.ASPECT_RATIO_3_4
import androidx.camera.core.impl.utils.AspectRatioUtil.ASPECT_RATIO_4_3
import androidx.camera.core.impl.utils.AspectRatioUtil.ASPECT_RATIO_9_16
import androidx.camera.core.impl.utils.TransformUtils.is90or270
import androidx.camera.core.impl.utils.executor.CameraXExecutors
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY
import androidx.camera.core.resolutionselector.AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.testing.impl.CameraUtil
import androidx.camera.testing.impl.IgnoreVideoRecordingProblematicDeviceRule
import androidx.camera.testing.impl.SurfaceTextureProvider
import androidx.camera.testing.impl.WakelockEmptyActivityRule
import androidx.camera.testing.impl.fakes.FakeLifecycleOwner
import androidx.camera.testing.impl.getRotatedAspectRatio
import androidx.camera.testing.impl.useAndRelease
import androidx.camera.testing.impl.video.AudioChecker
import androidx.camera.testing.impl.video.RecordingSession
import androidx.test.core.app.ApplicationProvider
import androidx.test.filters.LargeTest
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import com.google.common.truth.Truth.assertWithMessage
import java.io.File
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assume.assumeFalse
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TemporaryFolder
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/**
 * Verifies video recording across aspect ratio combinations of [Preview], [ImageAnalysis], and
 * [VideoCapture] (as well as [VideoCapture] alone) for all dynamic ranges supported by [Recorder].
 */
@LargeTest
@RunWith(Parameterized::class)
class SupportedAspectRatioVerificationTest(
    private val testName: String,
    private val cameraSelector: CameraSelector,
) {

    @get:Rule
    val cameraRule =
        CameraUtil.grantCameraPermissionAndPreTestAndPostTest(
            CameraUtil.PreTestCameraIdList(Camera2Config.defaultConfig())
        )

    @get:Rule
    val temporaryFolder =
        TemporaryFolder(ApplicationProvider.getApplicationContext<Context>().cacheDir)

    @get:Rule
    val permissionRule: GrantPermissionRule =
        GrantPermissionRule.grant(Manifest.permission.RECORD_AUDIO)

    // Chain rule to not run WakelockEmptyActivityRule when the test is ignored.
    @get:Rule
    val skipAndWakelockRule: TestRule =
        RuleChain.outerRule(IgnoreVideoRecordingProblematicDeviceRule())
            .around(WakelockEmptyActivityRule())

    companion object {
        private const val TAG = "SupportedAspectRatioTest"

        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun data(): Collection<Array<Any>> =
            CameraUtil.getAvailableCameraSelectors().map { selector ->
                val lensName =
                    when (selector.lensFacing) {
                        CameraSelector.LENS_FACING_BACK -> "back"
                        CameraSelector.LENS_FACING_FRONT -> "front"
                        CameraSelector.LENS_FACING_EXTERNAL -> "external"
                        else -> "unknown"
                    }
                arrayOf(lensName, selector)
            }
    }

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val audioStreamAvailable by lazy { AudioChecker.canAudioStreamBeStarted() }
    private lateinit var cameraProvider: ProcessCameraProvider
    private lateinit var lifecycleOwner: FakeLifecycleOwner
    private lateinit var camera: Camera
    private lateinit var cameraInfo: CameraInfo
    private lateinit var videoCapabilities: VideoCapabilities
    private lateinit var recordingSession: RecordingSession

    @Before
    fun setUp() {
        assumeFalse(
            "Test fails on cuttlefish b/467136521",
            Build.MODEL.contains("Cuttlefish", ignoreCase = true),
        )
        assumeTrue(CameraUtil.hasCameraWithLensFacing(cameraSelector.lensFacing!!))

        ProcessCameraProvider.configureInstance(Camera2Config.defaultConfig())
        cameraProvider = ProcessCameraProvider.getInstance(context)[10, TimeUnit.SECONDS]
        lifecycleOwner = FakeLifecycleOwner()
        lifecycleOwner.startAndResume()

        instrumentation.runOnMainSync {
            camera = cameraProvider.bindToLifecycle(lifecycleOwner, cameraSelector)
            cameraInfo = camera.cameraInfo
            videoCapabilities = Recorder.getVideoCapabilities(cameraInfo)
        }

        recordingSession =
            RecordingSession(
                RecordingSession.Defaults(
                    context = context,
                    outputOptionsProvider = {
                        FileOutputOptions.Builder(temporaryFolder.newFile()).build()
                    },
                    withAudio = audioStreamAvailable,
                )
            )
    }

    @After
    fun tearDown() {
        if (this::recordingSession.isInitialized) {
            recordingSession.release(timeoutMs = 5000)
        }
        if (this::cameraProvider.isInitialized) {
            cameraProvider.shutdownAsync()[10, TimeUnit.SECONDS]
        }
    }

    @Test
    fun canRecord_withDefaultPreviewAndDefaultVideo() {
        verifyRecordingForAllDynamicRanges(withPreview = true)
    }

    @Test
    fun canRecord_with4by3PreviewAnd16by9Video() {
        verifyRecordingForAllDynamicRanges(
            withPreview = true,
            previewAspectRatioStrategy = RATIO_4_3_FALLBACK_AUTO_STRATEGY,
            videoAspectRatio = RATIO_16_9,
        )
    }

    @Test
    fun canRecord_with16by9PreviewAnd4by3Video() {
        verifyRecordingForAllDynamicRanges(
            withPreview = true,
            previewAspectRatioStrategy = RATIO_16_9_FALLBACK_AUTO_STRATEGY,
            videoAspectRatio = RATIO_4_3,
        )
    }

    @Test
    fun canRecord_with4by3PreviewAnd4by3Video() {
        verifyRecordingForAllDynamicRanges(
            withPreview = true,
            previewAspectRatioStrategy = RATIO_4_3_FALLBACK_AUTO_STRATEGY,
            videoAspectRatio = RATIO_4_3,
        )
    }

    @Test
    fun canRecord_with16by9PreviewAnd16by9Video() {
        verifyRecordingForAllDynamicRanges(
            withPreview = true,
            previewAspectRatioStrategy = RATIO_16_9_FALLBACK_AUTO_STRATEGY,
            videoAspectRatio = RATIO_16_9,
        )
    }

    @Test
    fun canRecord_videoOnly_default() {
        verifyRecordingForAllDynamicRanges(withPreview = false)
    }

    @Test
    fun canRecord_videoOnly_4by3() {
        verifyRecordingForAllDynamicRanges(withPreview = false, videoAspectRatio = RATIO_4_3)
    }

    @Test
    fun canRecord_videoOnly_16by9() {
        verifyRecordingForAllDynamicRanges(withPreview = false, videoAspectRatio = RATIO_16_9)
    }

    @Test
    fun canRecord_with16by9PreviewAnd4by3ImageAnalysisAnd16by9Video() {
        verifyRecordingForAllDynamicRanges(
            withPreview = true,
            previewAspectRatioStrategy = RATIO_16_9_FALLBACK_AUTO_STRATEGY,
            withImageAnalysis = true,
            imageAnalysisAspectRatioStrategy = RATIO_4_3_FALLBACK_AUTO_STRATEGY,
            videoAspectRatio = RATIO_16_9,
            videoQualitySelector =
                QualitySelector.from(
                    Quality.HIGHEST,
                    FallbackStrategy.lowerQualityOrHigherThan(Quality.HIGHEST),
                ),
        )
    }

    @Test
    fun canRecord_with4by3ImageAnalysisAnd16by9Video() {
        verifyRecordingForAllDynamicRanges(
            withPreview = false,
            withImageAnalysis = true,
            imageAnalysisAspectRatioStrategy = RATIO_4_3_FALLBACK_AUTO_STRATEGY,
            videoAspectRatio = RATIO_16_9,
            videoQualitySelector =
                QualitySelector.from(
                    Quality.HIGHEST,
                    FallbackStrategy.lowerQualityOrHigherThan(Quality.HIGHEST),
                ),
        )
    }

    private fun verifyRecordingForAllDynamicRanges(
        withPreview: Boolean,
        previewAspectRatioStrategy: AspectRatioStrategy? = null,
        withImageAnalysis: Boolean = false,
        imageAnalysisAspectRatioStrategy: AspectRatioStrategy? = null,
        @AspectRatio.Ratio videoAspectRatio: Int = RATIO_DEFAULT,
        videoQualitySelector: QualitySelector? = null,
    ) {
        val supportedDynamicRanges =
            videoCapabilities.supportedDynamicRanges.filter {
                videoCapabilities.getSupportedQualities(it).isNotEmpty()
            }
        var isTested = false
        for (dynamicRange in supportedDynamicRanges) {
            if (
                verifyRecording(
                    dynamicRange = dynamicRange,
                    withPreview = withPreview,
                    previewAspectRatioStrategy = previewAspectRatioStrategy,
                    withImageAnalysis = withImageAnalysis,
                    imageAnalysisAspectRatioStrategy = imageAnalysisAspectRatioStrategy,
                    videoAspectRatio = videoAspectRatio,
                    videoQualitySelector = videoQualitySelector,
                )
            ) {
                isTested = true
            }
        }
        assumeTrue("No supported dynamic range / use case combination", isTested)
    }

    private fun verifyRecording(
        dynamicRange: DynamicRange,
        withPreview: Boolean,
        previewAspectRatioStrategy: AspectRatioStrategy?,
        withImageAnalysis: Boolean,
        imageAnalysisAspectRatioStrategy: AspectRatioStrategy?,
        @AspectRatio.Ratio videoAspectRatio: Int,
        videoQualitySelector: QualitySelector?,
    ): Boolean {
        val recorderBuilder = Recorder.Builder()
        if (videoAspectRatio != RATIO_DEFAULT) {
            recorderBuilder.setAspectRatio(videoAspectRatio)
        }
        if (videoQualitySelector != null) {
            recorderBuilder.setQualitySelector(videoQualitySelector)
        }
        val recorder = recorderBuilder.build()
        val videoCapture = VideoCapture.Builder(recorder).setDynamicRange(dynamicRange).build()

        val useCases = mutableListOf<UseCase>(videoCapture)
        var preview: Preview? = null
        if (withPreview) {
            val previewBuilder = Preview.Builder()
            if (previewAspectRatioStrategy != null) {
                previewBuilder.setResolutionSelector(
                    ResolutionSelector.Builder()
                        .setAspectRatioStrategy(previewAspectRatioStrategy)
                        .build()
                )
            }
            preview =
                previewBuilder.build().also {
                    instrumentation.runOnMainSync {
                        it.surfaceProvider = SurfaceTextureProvider.createSurfaceTextureProvider()
                    }
                }
            useCases.add(0, preview)
        }
        var imageAnalysis: ImageAnalysis? = null
        if (withImageAnalysis) {
            val imageAnalysisBuilder = ImageAnalysis.Builder()
            if (imageAnalysisAspectRatioStrategy != null) {
                imageAnalysisBuilder.setResolutionSelector(
                    ResolutionSelector.Builder()
                        .setAspectRatioStrategy(imageAnalysisAspectRatioStrategy)
                        .build()
                )
            }
            imageAnalysis =
                imageAnalysisBuilder.build().also {
                    it.setAnalyzer(CameraXExecutors.directExecutor()) { image -> image.close() }
                }
            useCases.add(imageAnalysis)
        }

        val useCaseArray = useCases.toTypedArray()
        if (!camera.isUseCasesCombinationSupported(*useCaseArray)) {
            Log.i(TAG, "Skipping unsupported combination for $testName, dynamicRange=$dynamicRange")
            return false
        }

        instrumentation.runOnMainSync {
            cameraProvider.bindToLifecycle(lifecycleOwner, cameraSelector, *useCaseArray)
        }

        try {
            val result = recordingSession.createRecording(recorder = recorder).recordAndVerify()
            Log.i(
                TAG,
                "Recorded $testName, dynamicRange=$dynamicRange" +
                    ", preview=${preview?.attachedSurfaceResolution}" +
                    ", imageAnalysis=${imageAnalysis?.attachedSurfaceResolution}" +
                    ", video=${videoCapture.attachedSurfaceResolution}",
            )

            if (
                videoAspectRatio != RATIO_DEFAULT &&
                    !hasExtraCroppingQuirk(Camera2Config::class.simpleName!!)
            ) {
                verifyVideoAspectRatio(
                    dynamicRange,
                    getRotatedAspectRatio(
                        videoAspectRatio,
                        getRotationNeeded(videoCapture, cameraInfo),
                    ),
                    result.file,
                )
            }
        } finally {
            instrumentation.runOnMainSync { cameraProvider.unbindAll() }
        }
        return true
    }

    private fun getRotatedAspectRatio(aspectRatio: Int, rotation: Int): Rational {
        val needRotate = is90or270(rotation)
        return when (aspectRatio) {
            RATIO_4_3 -> if (needRotate) ASPECT_RATIO_3_4 else ASPECT_RATIO_4_3
            RATIO_16_9 -> if (needRotate) ASPECT_RATIO_9_16 else ASPECT_RATIO_16_9
            else -> throw IllegalArgumentException("Unknown aspect ratio: $aspectRatio")
        }
    }

    private fun verifyVideoAspectRatio(
        dynamicRange: DynamicRange,
        expectedAspectRatio: Rational,
        file: File,
    ) {
        MediaMetadataRetriever().useAndRelease {
            it.setDataSource(context, Uri.fromFile(file))
            val aspectRatio = it.getRotatedAspectRatio()

            assertWithMessage(
                    "VerifyVideoAspectRatio failure for dynamicRange=$dynamicRange" +
                        ", videoAspectRatio: $aspectRatio" +
                        ", expectedAspectRatio: $expectedAspectRatio"
                )
                .that(aspectRatio.toDouble())
                .isWithin(0.1)
                .of(expectedAspectRatio.toDouble())
        }
    }
}
