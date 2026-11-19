/*
 * Copyright 2024 The Android Open Source Project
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

package androidx.camera.integration.core

import android.Manifest
import android.content.Context
import android.media.ThumbnailUtils
import android.os.Build
import android.util.Rational
import android.util.Size
import android.view.Surface
import androidx.annotation.RequiresApi
import androidx.camera.camera2.Camera2Config
import androidx.camera.core.CameraSelector
import androidx.camera.core.CameraXConfig
import androidx.camera.core.DynamicRange
import androidx.camera.core.Preview
import androidx.camera.core.UseCaseGroup
import androidx.camera.core.ViewPort
import androidx.camera.integration.core.util.SensorPatternUtil.ColorChannel
import androidx.camera.integration.core.util.SensorPatternUtil.SolidColorPatternTracker
import androidx.camera.integration.core.util.SensorPatternUtil.assumeSolidColorPatternSupported
import androidx.camera.integration.core.util.SensorPatternUtil.formatColor
import androidx.camera.integration.core.util.SensorPatternUtil.getPrimaryColor
import androidx.camera.integration.core.util.SensorPatternUtil.setSolidColorPatternToCamera
import androidx.camera.integration.core.util.SensorPatternUtil.verifyColor
import androidx.camera.integration.core.util.doTempRecording
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.lifecycle.awaitInstance
import androidx.camera.testing.impl.CameraUtil
import androidx.camera.testing.impl.SurfaceTextureProvider
import androidx.camera.testing.impl.WakelockEmptyActivityRule
import androidx.camera.testing.impl.fakes.FakeLifecycleOwner
import androidx.camera.testing.impl.util.Camera2InteropUtil.setCameraCaptureSessionCallback
import androidx.camera.video.Recorder
import androidx.camera.video.VideoCapture
import androidx.concurrent.futures.await
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ApplicationProvider
import androidx.test.filters.LargeTest
import androidx.test.filters.SdkSuppress
import androidx.test.rule.GrantPermissionRule
import com.google.common.truth.Truth.assertWithMessage
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assume
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

private val SETTLE_TIMEOUT = 15.seconds

/** Moves this owner to DESTROYED from any state, so teardown never masks a setup failure. */
private fun FakeLifecycleOwner.destroyFromAnyState() {
    when (lifecycle.currentState) {
        Lifecycle.State.RESUMED -> pauseAndStop()
        Lifecycle.State.STARTED -> stop()
        else -> {}
    }
    if (lifecycle.currentState == Lifecycle.State.CREATED) {
        destroy()
    }
}

@LargeTest
@RunWith(Parameterized::class)
class VideoRecordingEffectTest(
    private val testName: String,
    private val cameraSelector: CameraSelector,
    private val implName: String,
    private val cameraConfig: CameraXConfig,
) {

    @get:Rule
    val cameraRule =
        CameraUtil.grantCameraPermissionAndPreTestAndPostTest(
            CameraUtil.PreTestCameraIdList(cameraConfig)
        )

    @get:Rule
    val permissionRule: GrantPermissionRule =
        GrantPermissionRule.grant(Manifest.permission.WRITE_EXTERNAL_STORAGE)

    @get:Rule val wakelockEmptyActivityRule = WakelockEmptyActivityRule()

    companion object {

        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun data() =
            mutableListOf<Array<Any?>>().apply {
                CameraUtil.getAvailableCameraSelectors().forEach { selector ->
                    val lens = selector.lensFacing
                    add(
                        arrayOf(
                            "config=${Camera2Config::class.simpleName} lensFacing={$lens}",
                            selector,
                            Camera2Config::class.simpleName,
                            Camera2Config.defaultConfig(),
                        )
                    )
                }
            }
    }

    @Before
    fun setUp(): Unit = runBlocking {
        Assume.assumeTrue(CameraUtil.hasCameraWithLensFacing(cameraSelector.lensFacing!!))
        // Skip test for b/168175357
        Assume.assumeFalse(
            "Cuttlefish has MediaCodec dequeueInput/Output buffer fails issue. Unable to test.",
            Build.MODEL.contains("Cuttlefish") && Build.VERSION.SDK_INT == 29,
        )
    }

    @Test
    @SdkSuppress(minSdkVersion = 29)
    fun recordSdrVideoRed_producesRedVideo_withEffect() =
        runSolidColorRecordingTest(colorChannel = ColorChannel.RED, dynamicRange = DynamicRange.SDR)

    @Test
    @SdkSuppress(minSdkVersion = 29)
    fun recordSdrVideoGreen_producesGreenVideo_withEffect() =
        runSolidColorRecordingTest(
            colorChannel = ColorChannel.GREEN,
            dynamicRange = DynamicRange.SDR,
        )

    @Test
    @SdkSuppress(minSdkVersion = 29)
    fun recordSdrVideoBlue_producesBlueVideo_withEffect() =
        runSolidColorRecordingTest(
            colorChannel = ColorChannel.BLUE,
            dynamicRange = DynamicRange.SDR,
        )

    @Test
    @SdkSuppress(minSdkVersion = 33)
    fun recordHlg10VideoRed_producesRedVideo_withEffect() =
        runSolidColorRecordingTest(
            colorChannel = ColorChannel.RED,
            dynamicRange = DynamicRange.HLG_10_BIT,
        )

    @Test
    @SdkSuppress(minSdkVersion = 33)
    fun recordHlg10VideoGreen_producesGreenVideo_withEffect() =
        runSolidColorRecordingTest(
            colorChannel = ColorChannel.GREEN,
            dynamicRange = DynamicRange.HLG_10_BIT,
        )

    @Test
    @SdkSuppress(minSdkVersion = 33)
    fun recordHlg10VideoBlue_producesBlueVideo_withEffect() =
        runSolidColorRecordingTest(
            colorChannel = ColorChannel.BLUE,
            dynamicRange = DynamicRange.HLG_10_BIT,
        )

    @RequiresApi(29)
    private fun runSolidColorRecordingTest(
        colorChannel: ColorChannel,
        dynamicRange: DynamicRange = DynamicRange.UNSPECIFIED,
    ) =
        runCameraTest(cameraConfig) { camProvider ->
            val camInfo = camProvider.getCameraInfo(cameraSelector)

            // Assume the device/camera supports requested dynamic range
            with(Recorder.getVideoCapabilities(camInfo)) {
                Assume.assumeTrue(getSupportedQualities(dynamicRange).isNotEmpty())
            }

            // Assume the device supports solid color test patterns
            assumeSolidColorPatternSupported(camInfo, implName)

            val effectedSample =
                recordSolidColorVideo(
                    camProvider = camProvider,
                    colorChannel = colorChannel,
                    dynamicRange = dynamicRange,
                    withEffect = true,
                )
            val outputColor = effectedSample.primaryColor

            if (!verifyColor(outputColor, colorChannel)) {
                // Only skip when CameraX provably kept the pattern options on both sessions.
                assertWithMessage("Effected session dropped SOLID_COLOR pattern options")
                    .that(effectedSample.requestMismatch)
                    .isNull()
                val rawSample =
                    recordSolidColorVideo(
                        camProvider = camProvider,
                        colorChannel = colorChannel,
                        dynamicRange = dynamicRange,
                        withEffect = false,
                    )
                assertWithMessage("Un-effected session dropped SOLID_COLOR pattern options")
                    .that(rawSample.requestMismatch)
                    .isNull()
                Assume.assumeTrue(
                    "Camera HAL ignores SENSOR_TEST_PATTERN_DATA for " +
                        "$colorChannel/$dynamicRange (un-effected=" +
                        "${formatColor(rawSample.primaryColor)}, " +
                        "effectOutput=${formatColor(outputColor)})",
                    verifyColor(rawSample.primaryColor, colorChannel),
                )
            }
            assertWithMessage(
                    "Recorded video color (${formatColor(outputColor)}) does not match " +
                        "$colorChannel"
                )
                .that(verifyColor(outputColor, colorChannel))
                .isTrue()
        }

    private data class RecordingSample(val primaryColor: Int, val requestMismatch: String?)

    @RequiresApi(29)
    private suspend fun CoroutineScope.recordSolidColorVideo(
        camProvider: ProcessCameraProvider,
        colorChannel: ColorChannel,
        dynamicRange: DynamicRange,
        withEffect: Boolean,
    ): RecordingSample {
        val solidColorTracker = SolidColorPatternTracker(colorChannel)
        val videoCapture =
            VideoCapture.Builder(Recorder.Builder().build()).setDynamicRange(dynamicRange).build()
        val preview =
            Preview.Builder()
                .apply { setCameraCaptureSessionCallback(implName, this, solidColorTracker) }
                .build()

        var effectJob: Job? = null
        try {
            val useCaseGroup =
                UseCaseGroup.Builder()
                    .apply {
                        addUseCase(videoCapture)
                        addUseCase(preview)
                        setViewPort(ViewPort.Builder(Rational(9, 16), Surface.ROTATION_0).build())
                        if (withEffect) {
                            effectJob = launchCopyEffect { addEffect(it) }
                        }
                    }
                    .build()

            return withContext(Dispatchers.Main) {
                val lifecycleOwner = FakeLifecycleOwner()
                preview.surfaceProvider =
                    SurfaceTextureProvider.createAutoDrainingSurfaceTextureProvider()
                try {
                    val camera =
                        camProvider.bindToLifecycle(
                            lifecycleOwner,
                            cameraSelector,
                            useCaseGroup,
                        )
                    setSolidColorPatternToCamera(camera, colorChannel, implName)
                    lifecycleOwner.startAndResume()
                    solidColorTracker.awaitSettled(SETTLE_TIMEOUT)
                    RecordingSample(
                        primaryColor = recordThumbnailPrimaryColor(videoCapture),
                        requestMismatch = solidColorTracker.requestMismatch,
                    )
                } finally {
                    camProvider.unbindAll()
                    lifecycleOwner.destroyFromAnyState()
                }
            }
        } finally {
            withContext(NonCancellable) { effectJob?.cancelAndJoin() }
        }
    }

    @RequiresApi(29)
    private suspend fun recordThumbnailPrimaryColor(videoCapture: VideoCapture<Recorder>): Int =
        with(
            doTempRecording(
                context = ApplicationProvider.getApplicationContext(),
                videoCapture = videoCapture,
                minDurationMillis = 1000,
                pauseDurationMillis = 0,
                withAudio = false,
            )
        ) {
            try {
                // createVideoThumbnail throws IOException if no frame can be decoded.
                val bitmap = ThumbnailUtils.createVideoThumbnail(this, Size(90, 160), null)
                try {
                    bitmap.getPrimaryColor()
                } finally {
                    bitmap.recycle()
                }
            } finally {
                delete()
            }
        }

    private inline fun runCameraTest(
        cameraConfig: CameraXConfig,
        crossinline block: suspend CoroutineScope.(ProcessCameraProvider) -> Unit,
    ): Unit = runBlocking {
        ProcessCameraProvider.configureInstance(cameraConfig)
        val context: Context = ApplicationProvider.getApplicationContext()
        val cameraProvider = ProcessCameraProvider.awaitInstance(context)

        try {
            block(cameraProvider)
        } finally {
            withContext(NonCancellable) { cameraProvider.shutdownAsync().await() }
        }
    }
}
