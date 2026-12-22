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

package androidx.camera.core.processing

import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.SurfaceTexture
import android.hardware.DataSpace
import android.hardware.camera2.CameraDevice.TEMPLATE_PREVIEW
import android.util.Size
import android.view.Surface
import androidx.camera.core.CameraEffect
import androidx.camera.core.DynamicRange
import androidx.camera.core.ImageProxy
import androidx.camera.core.ImageReaderProxys
import androidx.camera.core.SurfaceOutput
import androidx.camera.core.SurfaceRequest
import androidx.camera.core.impl.DeferrableSurface
import androidx.camera.core.impl.ImageFormatConstants.INTERNAL_DEFINED_IMAGE_FORMAT_PRIVATE
import androidx.camera.core.impl.ImageReaderProxy
import androidx.camera.core.impl.utils.executor.CameraXExecutors
import androidx.camera.core.impl.utils.executor.CameraXExecutors.mainThreadExecutor
import androidx.camera.core.processing.HdrYuvInputTestUtil.Y_LIMITED_BLACK
import androidx.camera.core.processing.HdrYuvInputTestUtil.assertNeutralGray
import androidx.camera.core.processing.HdrYuvInputTestUtil.assertWithinTolerance
import androidx.camera.core.processing.HdrYuvInputTestUtil.createP010ImageWriter
import androidx.camera.core.processing.HdrYuvInputTestUtil.fullRange8BitLevel
import androidx.camera.core.processing.HdrYuvInputTestUtil.isHdrYuvSamplingSupported
import androidx.camera.core.processing.HdrYuvInputTestUtil.queueP010Frame
import androidx.camera.core.processing.util.GLUtils.InputFormat
import androidx.camera.testing.fakes.FakeCamera
import androidx.camera.testing.impl.CameraUtil
import androidx.camera.testing.impl.HandlerUtil
import androidx.camera.testing.impl.TestImageUtil.createBitmap
import androidx.camera.testing.impl.TestImageUtil.getAverageDiff
import androidx.camera.testing.impl.TestImageUtil.rotateBitmap
import androidx.camera.testing.impl.WakelockEmptyActivityRule
import androidx.concurrent.futures.await
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import androidx.test.filters.SdkSuppress
import androidx.testutils.assertThrows
import com.google.common.truth.Truth.assertThat
import java.util.Locale
import java.util.concurrent.ExecutionException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runner.RunWith

/** Unit tests for [DefaultSurfaceProcessor]. */
@RunWith(AndroidJUnit4::class)
@LargeTest
class DefaultSurfaceProcessorTest {

    companion object {
        private const val JPEG_QUALITY = 100
        private const val WIDTH = 640
        private const val HEIGHT = 480
        private const val FRAME_TIMEOUT_MS = 5_000L
        private const val CUSTOM_SHADER_FORMAT =
            """
        #extension GL_OES_EGL_image_external : require
        precision mediump float;
        uniform samplerExternalOES %s;
        uniform float uAlphaScale;
        varying vec2 %s;
        void main() {
          vec4 sampleColor = texture2D(%s, %s);
          vec4 src = vec4(sampleColor.r * 0.493 + sampleColor. g * 0.769 +
             sampleColor.b * 0.289, sampleColor.r * 0.449 + sampleColor.g * 0.686 +
             sampleColor.b * 0.268, sampleColor.r * 0.272 + sampleColor.g * 0.534 +
             sampleColor.b * 0.131, 1.0);
          gl_FragColor = vec4(src.rgb, src.a * uAlphaScale);
        }
        """

        @JvmStatic lateinit var testCameraRule: CameraUtil.PreTestCamera

        @JvmStatic lateinit var testCameraIdListRule: CameraUtil.PreTestCameraIdList

        @BeforeClass
        @JvmStatic
        fun classSetup() {
            // In order to test camera just once, keep the test rules.
            testCameraRule = CameraUtil.PreTestCamera()
            testCameraIdListRule = CameraUtil.PreTestCameraIdList()
        }
    }

    @get:Rule
    val useCamera: TestRule =
        RuleChain.outerRule(WakelockEmptyActivityRule())
            .around(
                CameraUtil.grantCameraPermissionAndPreTestAndPostTest(
                    testCameraRule,
                    testCameraIdListRule,
                )
            )

    private lateinit var surfaceProcessor: DefaultSurfaceProcessor
    private lateinit var cameraDeviceHolder: CameraUtil.CameraDeviceHolder
    private lateinit var renderOutput: RenderOutput
    private val inputSurfaceRequestsToClose = mutableListOf<SurfaceRequest>()
    private val surfacesToRelease = mutableListOf<Surface>()
    private val surfaceTexturesToRelease = mutableListOf<SurfaceTexture>()
    private val fakeCamera = FakeCamera()

    @After
    fun tearDown(): Unit = runBlocking {
        if (::cameraDeviceHolder.isInitialized) {
            CameraUtil.releaseCameraDevice(cameraDeviceHolder)
        }
        if (::renderOutput.isInitialized) {
            renderOutput.release()
        }
        for (surface in surfacesToRelease) {
            surface.release()
        }
        for (surfaceTexture in surfaceTexturesToRelease) {
            surfaceTexture.release()
        }
        if (::surfaceProcessor.isInitialized) {
            surfaceProcessor.release()
            surfaceProcessor.awaitReleased(10_000L)
        }
        for (surfaceRequest in inputSurfaceRequestsToClose) {
            surfaceRequest.deferrableSurface.close()
        }
    }

    @Test
    fun snapshotAndRelease_futureReceivesException(): Unit = runBlocking {
        // Arrange: create DefaultSurfaceProcessor and setup input/output Surface.
        createSurfaceProcessor()

        // Act: take a snapshot and then release the processor.
        val snapshotFuture = surfaceProcessor.snapshot(JPEG_QUALITY, 0)
        surfaceProcessor.release()

        // Assert: the snapshot future should receive an exception.
        withContext(Dispatchers.IO) {
            var exception: Throwable? = null
            try {
                snapshotFuture.get()
            } catch (e: ExecutionException) {
                exception = e.cause
            }
            assertThat(exception).isInstanceOf(Exception::class.java)
        }
    }

    @Test
    fun snapshot_JpegWrittenToSurface(): Unit = runBlocking {
        // Arrange: create DefaultSurfaceProcessor and setup input/output Surface.
        createSurfaceProcessor()
        val surfaceRequest = createInputSurfaceRequest()
        surfaceProcessor.onInputSurface(surfaceRequest)
        val jpegImageReader =
            ImageReaderProxys.createIsolatedReader(WIDTH, HEIGHT, ImageFormat.JPEG, 2)
        try {
            val surfaceOutput =
                createSurfaceOutput(
                    surface = jpegImageReader.surface!!,
                    target = CameraEffect.IMAGE_CAPTURE,
                    format = ImageFormat.JPEG,
                )
            surfaceProcessor.onOutputSurface(surfaceOutput)
            val rotationDegrees = 90

            // Act: draw a Bitmap to the input Surface and take a snapshot with 90 degrees rotation.
            val snapshotFuture = surfaceProcessor.snapshot(JPEG_QUALITY, rotationDegrees)
            surfaceProcessor.idle()
            val inputImage = createBitmap(WIDTH, HEIGHT)
            val inputSurface = surfaceRequest.deferrableSurface.surface.await()
            // Register the ImageReader listener before posting the input frame so a fast snapshot
            // write on the GL thread cannot beat listener registration.
            val imageDeferred = jpegImageReader.nextImageDeferred()
            val image =
                try {
                    val canvas = inputSurface.lockHardwareCanvas()
                    canvas.drawBitmap(inputImage, 0f, 0f, null)
                    inputSurface.unlockCanvasAndPost(canvas)

                    withTimeout(FRAME_TIMEOUT_MS) {
                        snapshotFuture.await()
                        imageDeferred.await()
                    }
                } catch (t: Throwable) {
                    imageDeferred.cancelAndClose()
                    throw t
                }

            // Assert: the output image is the same as the input.
            image.use {
                val byteBuffer = it.image!!.planes[0].buffer
                val bytes = ByteArray(byteBuffer.remaining())
                byteBuffer.get(bytes)
                val outputImage = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                val expectedImage = rotateBitmap(inputImage, rotationDegrees)
                assertThat(getAverageDiff(outputImage, expectedImage)).isEqualTo(0)
            }
        } finally {
            jpegImageReader.clearOnImageAvailableListener()
            jpegImageReader.close()
            surfaceRequest.deferrableSurface.close()
        }
    }

    @Test
    fun snapshotMultipleQueued_recyclesSafelyAcrossReuseAndQualityChanges(): Unit = runBlocking {
        // Arrange: exercise every early-recycle and reuse path in takeSnapshotAndDrawJpeg():
        // 1) quality change ending after compress() -> post-compress recycle path
        // 2) same-quality pair -> cached-JPEG else-if recycle path
        // 3) mixed same-quality, quality-change, and rotation-change burst in one frame
        createSurfaceProcessor()
        val surfaceRequest = createInputSurfaceRequest()
        surfaceProcessor.onInputSurface(surfaceRequest)
        val jpegImageReader =
            ImageReaderProxys.createIsolatedReader(WIDTH, HEIGHT, ImageFormat.JPEG, 7)
        val receivedJpegs = Channel<ByteArray>(Channel.UNLIMITED)
        val inputImage = createBitmap(WIDTH, HEIGHT)
        try {
            // Keep the ImageReader listener lightweight (copy bytes only, decode on test thread)
            // so rapid GL-thread writes are drained without blocking on JPEG decode.
            jpegImageReader.setOnImageAvailableListener(
                { reader ->
                    while (true) {
                        val image = reader.acquireNextImage() ?: break
                        image.use {
                            val byteBuffer = requireNotNull(it.image).planes[0].buffer
                            val bytes = ByteArray(byteBuffer.remaining())
                            byteBuffer.get(bytes)
                            receivedJpegs.trySend(bytes)
                        }
                    }
                },
                mainThreadExecutor(),
            )
            val surfaceOutput =
                createSurfaceOutput(
                    surface = requireNotNull(jpegImageReader.surface),
                    target = CameraEffect.IMAGE_CAPTURE,
                    format = ImageFormat.JPEG,
                )
            surfaceProcessor.onOutputSurface(surfaceOutput)
            val inputSurface = surfaceRequest.deferrableSurface.surface.await()

            fun postInputFrame() {
                val canvas = inputSurface.lockHardwareCanvas()
                try {
                    canvas.drawBitmap(inputImage, 0f, 0f, null)
                } finally {
                    inputSurface.unlockCanvasAndPost(canvas)
                }
            }

            fun decodeSize(bytes: ByteArray): Size {
                val bitmap = checkNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size))
                return try {
                    Size(bitmap.width, bitmap.height)
                } finally {
                    bitmap.recycle()
                }
            }

            // ImageReader and its Surface are both app-controlled, so BufferQueue may overwrite
            // an unacquired JPEG with a newer one. Only the last JPEG of each burst is guaranteed
            // to arrive; alternating final orientations skips earlier frames while awaiting all
            // futures ensures every snapshot succeeds without use-after-recycle errors.
            suspend fun awaitJpegOfSize(expected: Size) {
                while (decodeSize(receivedJpegs.receive()) != expected) {
                    // Skip earlier JPEGs from the same or preceding batch.
                }
            }

            suspend fun snapshotBatch(specs: List<Pair<Int, Int>>, lastSize: Size) {
                val futures = specs.map { (q, r) -> surfaceProcessor.snapshot(q, r) }
                surfaceProcessor.idle()
                postInputFrame()
                withTimeout(FRAME_TIMEOUT_MS) {
                    futures.forEach { it.await() }
                    awaitJpegOfSize(lastSize)
                }
            }

            // Batch 1: quality change ending on compress() (hits post-compress early recycle).
            snapshotBatch(listOf(95 to 0, 80 to 0), Size(WIDTH, HEIGHT))

            // Batch 2: same-quality pair at 90 degrees (hits else-if cached-JPEG early recycle).
            snapshotBatch(listOf(95 to 90, 95 to 90), Size(HEIGHT, WIDTH))

            // Batch 3: all transitions combined in one frame (same->same, quality change, rotation
            // change, and ending on same-quality pair at 0 degrees).
            snapshotBatch(
                listOf(95 to 0, 95 to 0, 80 to 0, 95 to 90, 95 to 0, 95 to 0),
                Size(WIDTH, HEIGHT),
            )
        } finally {
            inputImage.recycle()
            withContext(NonCancellable + Dispatchers.Main) {
                jpegImageReader.clearOnImageAvailableListener()
                jpegImageReader.close()
            }
            surfaceRequest.deferrableSurface.close()
        }
    }

    private fun ImageReaderProxy.nextImageDeferred(): CompletableDeferred<ImageProxy> {
        val imageDeferred = CompletableDeferred<ImageProxy>()
        val tryAcquire = {
            if (!imageDeferred.isCompleted) {
                try {
                    val image = acquireNextImage()
                    if (image != null && !imageDeferred.complete(image)) {
                        image.close()
                    }
                } catch (e: Exception) {
                    imageDeferred.completeExceptionally(e)
                }
            }
        }
        imageDeferred.invokeOnCompletion { clearOnImageAvailableListener() }
        // Register before polling acquireNextImage() so frames queued either before or after
        // listener registration are never missed.
        setOnImageAvailableListener({ tryAcquire() }, mainThreadExecutor())
        tryAcquire()
        return imageDeferred
    }

    private suspend fun ImageReaderProxy.awaitNextImage(): ImageProxy {
        val imageDeferred = nextImageDeferred()
        return try {
            imageDeferred.await()
        } catch (t: Throwable) {
            imageDeferred.cancelAndClose()
            throw t
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun CompletableDeferred<ImageProxy>.cancelAndClose() {
        cancel()
        if (isCompleted && !isCancelled && getCompletionExceptionOrNull() == null) {
            getCompleted().close()
        }
    }

    @Test
    fun release_closeAllSurfaceOutputs(): Unit = runBlocking {
        // Arrange.
        createSurfaceProcessor()
        val surfaceOutput1 = createSurfaceOutput()
        surfaceProcessor.onOutputSurface(surfaceOutput1)

        val surfaceOutput2 = createSurfaceOutput()
        surfaceProcessor.onOutputSurface(surfaceOutput2)

        surfaceProcessor.idle()

        // Act.
        surfaceProcessor.release()
        surfaceProcessor.awaitReleased(5000)

        // Assert.
        assertThat(surfaceOutput1.isClosed).isTrue()
        assertThat(surfaceOutput2.isClosed).isTrue()
    }

    @Test
    fun callOnInputSurfaceAfterReleased_willNotProvideSurface() {
        // Arrange.
        createSurfaceProcessor()
        val surfaceRequest = createInputSurfaceRequest()

        // Act.
        surfaceProcessor.release()
        surfaceProcessor.onInputSurface(surfaceRequest)

        // Assert.
        try {
            surfaceRequest.deferrableSurface.surface.get()
        } catch (e: ExecutionException) {
            assertThat(e.cause)
                .isInstanceOf(DeferrableSurface.SurfaceUnavailableException::class.java)
        }
    }

    @Test
    fun callOnOutputSurfaceAfterReleased_closeSurfaceOutput(): Unit = runBlocking {
        // Arrange.
        createSurfaceProcessor()
        val surfaceOutput = createSurfaceOutput()

        // Act.
        surfaceProcessor.release()
        surfaceProcessor.awaitReleased()
        surfaceProcessor.onOutputSurface(surfaceOutput)

        // Assert.
        assertThat(surfaceOutput.isClosed).isTrue()
    }

    @Test
    fun requestCloseAfterOnOutputSurface_closeSurfaceOutput() {
        // Arrange.
        createSurfaceProcessor()
        val surfaceOutput = createSurfaceOutput()

        // Act.
        surfaceProcessor.onOutputSurface(surfaceOutput)
        surfaceProcessor.idle()
        surfaceOutput.requestClose()
        surfaceProcessor.idle()

        // Assert.
        assertThat(surfaceOutput.isClosed).isTrue()
    }

    @Test
    fun requestCloseBeforeOnOutputSurface_closeSurfaceOutput() {
        // Arrange.
        createSurfaceProcessor()
        val surfaceOutput = createSurfaceOutput()

        // Act.
        surfaceOutput.requestClose()
        surfaceProcessor.onOutputSurface(surfaceOutput)
        surfaceProcessor.idle()

        // Assert.
        assertThat(surfaceOutput.isClosed).isTrue()
    }

    @SdkSuppress(minSdkVersion = 33) // HDR is supported from API 33.
    @Test
    fun hlg_onlyVideoCaptureOutputHasNoHlgColorspace(): Unit = runBlocking {
        // Arrange.
        createSurfaceProcessor(DynamicRange.HLG_10_BIT)
        val inputSurfaceRequest = createInputSurfaceRequest()
        surfaceProcessor.onInputSurface(inputSurfaceRequest)
        val inputDeferrableSurface = inputSurfaceRequest.deferrableSurface
        val inputSurface = inputDeferrableSurface.surface.await()
        openCameraAndSetRepeating(inputSurface)
        cameraDeviceHolder.closedFuture.addListener(
            { inputDeferrableSurface.close() },
            CameraXExecutors.directExecutor(),
        )
        renderOutput = RenderOutput.createRenderOutput(OutputType.SURFACE_TEXTURE)
        val videoRenderOutput = RenderOutput.createRenderOutput(OutputType.SURFACE_TEXTURE)

        try {
            // Act.
            surfaceProcessor.onOutputSurface(
                createSurfaceOutput(renderOutput.surface, CameraEffect.PREVIEW)
            )
            surfaceProcessor.onOutputSurface(
                createSurfaceOutput(videoRenderOutput.surface, CameraEffect.VIDEO_CAPTURE)
            )

            // Assert.
            assertThat(renderOutput.await(/* imageCount= */ 5, /* timeoutInMs= */ 10_000L)).isTrue()
            assertThat(videoRenderOutput.await(/* imageCount= */ 5, /* timeoutInMs= */ 10_000L))
                .isTrue()
            // The preview output is HLG only if the device supports the HLG EGL colorspace.
            assumeTrue(
                "EGL_EXT_gl_colorspace_bt2020_hlg is not supported.",
                DataSpace.getTransfer(renderOutput.dataSpace) == DataSpace.TRANSFER_HLG,
            )
            assertThat(DataSpace.getTransfer(videoRenderOutput.dataSpace))
                .isNotEqualTo(DataSpace.TRANSFER_HLG)
        } finally {
            videoRenderOutput.release()
        }
    }

    @SdkSuppress(minSdkVersion = 33) // HDR and ImageWriter data spaces are supported from API 33.
    @Test
    fun hdrYuvInput_limitedRangeDataSpace_limitedBlackMapsToBlack(): Unit = runBlocking {
        // Limited range black (64) is stretched to 0.
        val gray =
            snapshotHdrYuvInputGray(
                HdrYuvInputTestUtil.bt2020HlgDataSpace(DataSpace.RANGE_LIMITED),
                Y_LIMITED_BLACK,
            )
        assertWithinTolerance(gray, expected = 0)
    }

    @SdkSuppress(minSdkVersion = 33) // HDR and ImageWriter data spaces are supported from API 33.
    @Test
    fun hdrYuvInput_fullRangeDataSpace_codeValueIsNotStretched(): Unit = runBlocking {
        // In full range, 64 is 64/1023 rather than black. This fails if DefaultSurfaceProcessor
        // doesn't pass the input range of the frame to the renderer.
        val gray =
            snapshotHdrYuvInputGray(
                HdrYuvInputTestUtil.bt2020HlgDataSpace(DataSpace.RANGE_FULL),
                Y_LIMITED_BLACK,
            )
        assertWithinTolerance(gray, expected = fullRange8BitLevel(Y_LIMITED_BLACK))
    }

    @Test fun render(): Unit = runBlocking { testRender(OutputType.IMAGE_READER) }

    @Test
    fun renderByCustomShader(): Unit = runBlocking {
        val shaderProviderOverride = createCustomShaderProvider()
        testRender(
            OutputType.IMAGE_READER,
            shaderProviderOverrides = mapOf(InputFormat.DEFAULT to shaderProviderOverride),
        )
    }

    @Test
    fun createByInvalidShaderString_throwException() {
        val shaderProvider = createCustomShaderProvider(shaderString = "Invalid shader")
        assertThrows(IllegalArgumentException::class.java) {
            createSurfaceProcessor(
                shaderProviderOverrides = mapOf(InputFormat.DEFAULT to shaderProvider)
            )
        }
    }

    @Test
    fun createByFailedShaderProvider_throwException() {
        val shaderProvider =
            createCustomShaderProvider(exceptionToThrow = RuntimeException("Failed Shader"))
        assertThrows(IllegalArgumentException::class.java) {
            createSurfaceProcessor(
                shaderProviderOverrides = mapOf(InputFormat.DEFAULT to shaderProvider)
            )
        }
    }

    @Test
    fun createByIncorrectSamplerName_throwException() {
        val shaderProvider = createCustomShaderProvider(samplerVarName = "_mySampler_")
        assertThrows(IllegalArgumentException::class.java) {
            createSurfaceProcessor(
                shaderProviderOverrides = mapOf(InputFormat.DEFAULT to shaderProvider)
            )
        }
    }

    @Test
    fun createByIncorrectFragCoordsName_throwException() {
        val shaderProvider = createCustomShaderProvider(fragCoordsVarName = "_myFragCoords_")
        assertThrows(IllegalArgumentException::class.java) {
            createSurfaceProcessor(
                shaderProviderOverrides = mapOf(InputFormat.DEFAULT to shaderProvider)
            )
        }
    }

    private suspend fun testRender(
        outputType: OutputType,
        shaderProviderOverrides: Map<InputFormat, ShaderProvider> = emptyMap(),
    ) {
        createSurfaceProcessor(shaderProviderOverrides = shaderProviderOverrides)
        // Prepare input
        val inputSurfaceRequest = createInputSurfaceRequest()
        surfaceProcessor.onInputSurface(inputSurfaceRequest)
        val inputDeferrableSurface = inputSurfaceRequest.deferrableSurface
        val inputSurface = inputDeferrableSurface.surface.await()
        openCameraAndSetRepeating(inputSurface)
        cameraDeviceHolder.closedFuture.addListener(
            { inputDeferrableSurface.close() },
            CameraXExecutors.directExecutor(),
        )

        // Prepare output
        renderOutput = RenderOutput.createRenderOutput(outputType)
        val surfaceOutput = createSurfaceOutput(renderOutput.surface)
        surfaceProcessor.onOutputSurface(surfaceOutput)

        // Assert.
        assertThat(renderOutput.await(/* imageCount= */ 5, /* timeoutInMs= */ 10_000L)).isTrue()
    }

    private fun openCameraAndSetRepeating(surface: Surface) {
        cameraDeviceHolder = CameraUtil.getCameraDevice(null)
        val captureSessionHolder = cameraDeviceHolder.createCaptureSession(listOf(surface))
        captureSessionHolder.startRepeating(TEMPLATE_PREVIEW, listOf(surface), null, null)
    }

    private fun createSurfaceProcessor(
        dynamicRange: DynamicRange = DynamicRange.SDR,
        shaderProviderOverrides: Map<InputFormat, ShaderProvider> = emptyMap(),
    ) {
        surfaceProcessor = DefaultSurfaceProcessor(dynamicRange, shaderProviderOverrides)
    }

    private fun createInputSurfaceRequest(): SurfaceRequest {
        return SurfaceRequest(Size(WIDTH, HEIGHT), fakeCamera) {}
            .apply { inputSurfaceRequestsToClose.add(this) }
    }

    private fun createSurfaceOutput(
        surface: Surface = createAutoReleaseSurface(),
        target: Int = CameraEffect.PREVIEW,
        format: Int = INTERNAL_DEFINED_IMAGE_FORMAT_PRIVATE,
    ) =
        SurfaceOutputImpl(
            surface,
            target,
            format,
            Size(WIDTH, HEIGHT),
            SurfaceOutput.CameraInputInfo.of(
                Size(WIDTH, HEIGHT),
                Rect(0, 0, WIDTH, HEIGHT),
                FakeCamera(),
                /*rotationDegrees=*/ 0,
                /*mirroring=*/ false,
            ),
            /*secondaryCameraInputInfo=*/ null,
            Matrix(),
        )

    private fun createCustomShaderProvider(
        samplerVarName: String? = null,
        fragCoordsVarName: String? = null,
        shaderString: String? = null,
        exceptionToThrow: Exception? = null,
    ) =
        object : ShaderProvider {
            override fun createFragmentShader(
                correctSamplerVarName: String,
                correctFragCoordsVarName: String,
            ): String {
                exceptionToThrow?.let { throw it }
                return shaderString
                    ?: String.format(
                        Locale.US,
                        CUSTOM_SHADER_FORMAT,
                        samplerVarName ?: correctSamplerVarName,
                        fragCoordsVarName ?: correctFragCoordsVarName,
                        samplerVarName ?: correctSamplerVarName,
                        fragCoordsVarName ?: correctFragCoordsVarName,
                    )
            }
        }

    private fun createAutoReleaseSurface(): Surface {
        val surfaceTexture = SurfaceTexture(0)
        surfaceTexture.setDefaultBufferSize(WIDTH, HEIGHT)
        surfaceTexturesToRelease.add(surfaceTexture)
        val surface = Surface(surfaceTexture)
        surfacesToRelease.add(surface)

        return surface
    }

    private fun DefaultSurfaceProcessor.idle() {
        HandlerUtil.waitForLooperToIdle(mGlHandler)
    }

    private suspend fun DefaultSurfaceProcessor.awaitReleased(timeoutMs: Long = 5000L) {
        withTimeoutOrNull(timeoutMs) {
            while (true) {
                delay(500L)
                if (!mGlThread.isAlive) break
            }
            true
        } ?: fail("Timed out $timeoutMs milli-second to wait released")
    }

    /**
     * Sends a P010 frame filled with [yValue] and neutral chroma in [dataSpace] to an HDR
     * [DefaultSurfaceProcessor] like a camera stream, takes a snapshot and returns the gray level
     * (0-255) of the output.
     */
    @Suppress("NewApi") // Only called by tests suppressed below API 33.
    private suspend fun snapshotHdrYuvInputGray(dataSpace: Int, yValue: Int): Int {
        assumeTrue("HDR YUV sampling is not supported.", isHdrYuvSamplingSupported())
        createSurfaceProcessor(DynamicRange.HLG_10_BIT)
        val surfaceRequest =
            SurfaceRequest(
                    Size(WIDTH, HEIGHT),
                    fakeCamera,
                    DynamicRange.HLG_10_BIT,
                    SurfaceRequest.FRAME_RATE_RANGE_UNSPECIFIED,
                ) {}
                .apply { inputSurfaceRequestsToClose.add(this) }
        surfaceProcessor.onInputSurface(surfaceRequest)
        // A camera transform makes DefaultSurfaceProcessor sample the HDR input as YUV.
        surfaceRequest.updateTransformationInfo(
            SurfaceRequest.TransformationInfo.of(
                Rect(0, 0, WIDTH, HEIGHT),
                /*rotationDegrees=*/ 0,
                Surface.ROTATION_0,
                /*hasCameraTransform=*/ true,
                Matrix(),
                /*mirroring=*/ false,
            )
        )
        val inputSurface = surfaceRequest.deferrableSurface.surface.await()
        val jpegImageReader =
            ImageReaderProxys.createIsolatedReader(WIDTH, HEIGHT, ImageFormat.JPEG, 2)
        surfaceProcessor.onOutputSurface(
            createSurfaceOutput(
                surface = jpegImageReader.surface!!,
                target = CameraEffect.IMAGE_CAPTURE,
                format = ImageFormat.JPEG,
            )
        )
        surfaceProcessor.snapshot(JPEG_QUALITY, /* rotationDegrees= */ 0)
        surfaceProcessor.idle()

        val imageWriter = createP010ImageWriter(inputSurface, WIDTH, HEIGHT, dataSpace)
        try {
            assumeTrue("P010 ImageWriter is not supported.", imageWriter != null)
            assumeTrue(
                "Failed to write a P010 frame by CPU.",
                queueP010Frame(checkNotNull(imageWriter), WIDTH, HEIGHT, yValue),
            )
            // Nothing is rendered if the GPU can't sample P010 buffers written by CPU, in which
            // case DefaultSurfaceProcessor only logs the updateTexImage() failure. A wrong color
            // range can't cause this; it would produce a wrong gray level instead.
            val image = withTimeoutOrNull(FRAME_TIMEOUT_MS) { jpegImageReader.awaitNextImage() }
            assumeTrue("No frame is rendered from the P010 input.", image != null)
            val pixel =
                checkNotNull(image).use {
                    val byteBuffer = checkNotNull(it.image).planes[0].buffer
                    val bytes = ByteArray(byteBuffer.remaining()).also { b -> byteBuffer.get(b) }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                        .getPixel(WIDTH / 2, HEIGHT / 2)
                }
            assertNeutralGray(pixel)
            // R, G and B are equal (within tolerance), so any channel can be returned as the gray
            // level. This is the return value, not a check.
            return Color.green(pixel)
        } finally {
            imageWriter?.close()
            jpegImageReader.close()
            // Release the input Surface, otherwise DefaultSurfaceProcessor#release() waits for it
            // forever. This is what the camera does when it stops using the Surface.
            surfaceRequest.deferrableSurface.close()
        }
    }
}
