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

package androidx.camera.integration.core

import android.Manifest
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.util.Rational
import android.view.Surface
import androidx.annotation.RequiresApi
import androidx.camera.camera2.Camera2Config
import androidx.camera.camera2.interop.camera2Interop
import androidx.camera.core.CameraEffect
import androidx.camera.core.CameraSelector
import androidx.camera.core.CameraXConfig
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProcessor
import androidx.camera.core.ImageProcessor.Response
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.UseCaseGroup
import androidx.camera.core.ViewPort
import androidx.camera.core.imagecapture.RgbaImageProxy
import androidx.camera.core.impl.utils.executor.CameraXExecutors
import androidx.camera.integration.core.util.SensorPatternUtil.ColorChannel
import androidx.camera.integration.core.util.SensorPatternUtil.SolidColorPatternTracker
import androidx.camera.integration.core.util.SensorPatternUtil.StillCapturePatternTracker
import androidx.camera.integration.core.util.SensorPatternUtil.assumeSolidColorPatternSupported
import androidx.camera.integration.core.util.SensorPatternUtil.formatColor
import androidx.camera.integration.core.util.SensorPatternUtil.getPrimaryColor
import androidx.camera.integration.core.util.SensorPatternUtil.setSolidColorPatternToCamera
import androidx.camera.integration.core.util.SensorPatternUtil.verifyColor
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.lifecycle.awaitInstance
import androidx.camera.testing.impl.CameraUtil
import androidx.camera.testing.impl.CameraUtil.hasCameraWithLensFacing
import androidx.camera.testing.impl.CountdownDeferred
import androidx.camera.testing.impl.SurfaceTextureProvider.createAutoDrainingSurfaceTextureProvider
import androidx.camera.testing.impl.WakelockEmptyActivityRule
import androidx.camera.testing.impl.fakes.FakeLifecycleOwner
import androidx.camera.testing.impl.util.Camera2InteropUtil.setCameraCaptureSessionCallback
import androidx.concurrent.futures.await
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ApplicationProvider
import androidx.test.filters.LargeTest
import androidx.test.filters.SdkSuppress
import androidx.test.rule.GrantPermissionRule
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

private val CAPTURE_TIMEOUT = 15.seconds
private val STILL_RESULT_TIMEOUT = 2.seconds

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
class ImageCaptureEffectTest(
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

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val mainExecutor = ContextCompat.getMainExecutor(context)

    @Before
    fun setUp(): Unit = runBlocking {
        assumeTrue(hasCameraWithLensFacing(cameraSelector.lensFacing!!))
    }

    @SdkSuppress(minSdkVersion = 29)
    @Test
    fun captureImageRed_withGreenImageEffect_producesGreenImage() =
        runSolidColorImageCaptureTest(ColorChannel.RED, ColorChannel.GREEN)

    @SdkSuppress(minSdkVersion = 29)
    @Test
    fun captureImageGreen_withBlueImageEffect_producesBlueImage() =
        runSolidColorImageCaptureTest(ColorChannel.GREEN, ColorChannel.BLUE)

    @SdkSuppress(minSdkVersion = 29)
    @Test
    fun captureImageBlue_withRedImageEffect_producesRedImage() =
        runSolidColorImageCaptureTest(ColorChannel.BLUE, ColorChannel.RED)

    @RequiresApi(29)
    private fun runSolidColorImageCaptureTest(
        colorChannelBeforeEffect: ColorChannel,
        colorChannelAfterEffect: ColorChannel,
    ) =
        runCameraTest(cameraConfig) { provider ->
            val camInfo = provider.getCameraInfo(cameraSelector)

            // Assume the device supports solid color test patterns
            assumeSolidColorPatternSupported(camInfo, implName)

            val effect = TestImageEffect(colorChannelAfterEffect)
            val effectedSample = captureSolidColorImage(provider, colorChannelBeforeEffect, effect)
            val outputPrimaryColor = effectedSample.primaryColor

            // Check HAL-independent effect output color and input delivery on all devices first.
            assertWithMessage("Effect output color does not match $colorChannelAfterEffect")
                .that(verifyColor(outputPrimaryColor, colorChannelAfterEffect))
                .isTrue()
            val inputPrimaryColor = effect.awaitInputPrimaryColor(5000)
            assertWithMessage("Timed out waiting for effect input frame")
                .that(inputPrimaryColor)
                .isNotNull()

            // If pre-effect input color mismatches, run an un-effected control capture to separate
            // a CameraEffect regression from a HAL that ignores SENSOR_TEST_PATTERN_DATA.
            if (!verifyColor(inputPrimaryColor, colorChannelBeforeEffect)) {
                // Only skip when CameraX provably delivered the pattern options to the HAL.
                effectedSample.assertPatternOptionsDelivered()
                val rawSample =
                    captureSolidColorImage(provider, colorChannelBeforeEffect, effect = null)
                rawSample.assertPatternOptionsDelivered()
                assumeTrue(
                    "Camera HAL ignores SENSOR_TEST_PATTERN_DATA for " +
                        "$colorChannelBeforeEffect (un-effected=" +
                        "${formatColor(rawSample.primaryColor)}, " +
                        "effectInput=${formatColor(inputPrimaryColor)})",
                    verifyColor(rawSample.primaryColor, colorChannelBeforeEffect),
                )
            }
            assertWithMessage(
                    "Effect input color (${formatColor(inputPrimaryColor)}) does not match " +
                        "$colorChannelBeforeEffect"
                )
                .that(verifyColor(inputPrimaryColor, colorChannelBeforeEffect))
                .isTrue()
        }

    private data class CaptureSample(
        val primaryColor: Int?,
        val stillRequestMatched: Boolean?,
        val requestMismatch: String?,
    ) {
        fun assertPatternOptionsDelivered() {
            assertWithMessage("Repeating request dropped SOLID_COLOR pattern options")
                .that(requestMismatch)
                .isNull()
            assertWithMessage(
                    "Still CaptureRequest lacked SOLID_COLOR pattern options (null: no result)"
                )
                .that(stillRequestMatched)
                .isTrue()
        }
    }

    @RequiresApi(29)
    private suspend fun captureSolidColorImage(
        provider: ProcessCameraProvider,
        colorChannel: ColorChannel,
        effect: TestImageEffect?,
    ): CaptureSample {
        val solidColorTracker = SolidColorPatternTracker(colorChannel)
        val stillCaptureTracker = StillCapturePatternTracker(colorChannel)
        val imageCapture =
            ImageCapture.Builder()
                .camera2Interop { stillCaptureCallback = stillCaptureTracker }
                .build()
        val preview =
            Preview.Builder()
                .apply { setCameraCaptureSessionCallback(implName, this, solidColorTracker) }
                .build()
        val useCaseGroup =
            UseCaseGroup.Builder()
                .apply {
                    addUseCase(imageCapture)
                    addUseCase(preview)
                    setViewPort(ViewPort.Builder(Rational(9, 16), Surface.ROTATION_0).build())
                    effect?.let { addEffect(it) }
                }
                .build()

        return withContext(Dispatchers.Main) {
            val lifecycleOwner = FakeLifecycleOwner()
            preview.surfaceProvider = createAutoDrainingSurfaceTextureProvider()
            try {
                val camera = provider.bindToLifecycle(lifecycleOwner, cameraSelector, useCaseGroup)
                setSolidColorPatternToCamera(camera, colorChannel, implName)
                lifecycleOwner.startAndResume()
                solidColorTracker.awaitSettled(CAPTURE_TIMEOUT)
                val primaryColor = takePicturePrimaryColor(imageCapture)
                CaptureSample(
                    primaryColor = primaryColor,
                    stillRequestMatched =
                        stillCaptureTracker.awaitStillRequestMatched(STILL_RESULT_TIMEOUT),
                    requestMismatch = solidColorTracker.requestMismatch,
                )
            } finally {
                provider.unbindAll()
                lifecycleOwner.destroyFromAnyState()
            }
        }
    }

    private suspend fun takePicturePrimaryColor(imageCapture: ImageCapture): Int? {
        val latch = CountdownDeferred(1)
        var outputPrimaryColor: Int? = null
        var captureError: Throwable? = null
        val callback =
            object : ImageCapture.OnImageCapturedCallback() {
                override fun onCaptureSuccess(image: ImageProxy) {
                    try {
                        val bitmap = image.use { it.toBitmap() }
                        try {
                            outputPrimaryColor = bitmap.getPrimaryColor()
                        } finally {
                            bitmap.recycle()
                        }
                    } catch (t: Throwable) {
                        captureError = t
                    } finally {
                        latch.countDown()
                    }
                }

                override fun onError(exception: ImageCaptureException) {
                    captureError = exception
                    latch.countDown()
                }
            }
        imageCapture.takePicture(mainExecutor, callback)

        assertThat(withTimeoutOrNull(CAPTURE_TIMEOUT) { latch.await() }).isNotNull()
        assertThat(captureError).isNull()
        return outputPrimaryColor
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

    private class TestImageEffect(targetOutputColorChannel: ColorChannel) :
        CameraEffect(
            IMAGE_CAPTURE,
            CameraXExecutors.directExecutor(),
            TestImageProcessor(targetOutputColorChannel),
            Throwable::printStackTrace,
        ) {

        suspend fun awaitInputPrimaryColor(timeoutMillis: Long): Int? {
            return (imageProcessor as TestImageProcessor).awaitInputPrimaryColor(timeoutMillis)
        }

        private class TestImageProcessor(private val targetOutputColorChannel: ColorChannel) :
            ImageProcessor {
            private val inputPrimaryColorDeferred = CompletableDeferred<Int>()

            override fun process(request: ImageProcessor.Request): Response {
                val inputImage = request.inputImage
                val inputPrimaryColor =
                    (inputImage as RgbaImageProxy).createBitmap().let { bitmap ->
                        try {
                            bitmap.getPrimaryColor()
                        } finally {
                            bitmap.recycle()
                        }
                    }

                inputPrimaryColorDeferred.complete(inputPrimaryColor)

                return generateResponse(inputImage)
            }

            suspend fun awaitInputPrimaryColor(timeoutMillis: Long): Int? {
                return withTimeoutOrNull(timeoutMillis) { inputPrimaryColorDeferred.await() }
            }

            private fun generateResponse(inputImage: ImageProxy): Response {
                val outputBitmap =
                    Bitmap.createBitmap(
                        inputImage.width,
                        inputImage.height,
                        Bitmap.Config.ARGB_8888,
                    )
                val canvas = Canvas(outputBitmap)
                canvas.drawColor(targetOutputColorChannel.toColor())

                return Response {
                    RgbaImageProxy(
                        outputBitmap,
                        inputImage.cropRect,
                        inputImage.imageInfo.getRotationDegrees(),
                        inputImage.imageInfo.sensorToBufferTransformMatrix,
                        inputImage.imageInfo.getTimestamp(),
                    )
                }
            }
        }
    }
}
