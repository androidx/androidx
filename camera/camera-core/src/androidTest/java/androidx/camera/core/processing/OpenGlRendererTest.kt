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

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.SurfaceTexture
import android.hardware.DataSpace
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.params.DynamicRangeProfiles
import android.hardware.camera2.params.OutputConfiguration
import android.media.ImageReader
import android.opengl.EGL14
import android.opengl.GLES20
import android.opengl.Matrix
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.util.Size
import android.view.Surface
import androidx.camera.core.CameraSelector.LENS_FACING_BACK
import androidx.camera.core.DynamicRange
import androidx.camera.core.ImageProcessingUtil
import androidx.camera.core.impl.utils.executor.CameraXExecutors
import androidx.camera.core.processing.HdrYuvInputTestUtil.Y_LIMITED_BLACK
import androidx.camera.core.processing.HdrYuvInputTestUtil.Y_LIMITED_WHITE
import androidx.camera.core.processing.HdrYuvInputTestUtil.assertNeutralGray
import androidx.camera.core.processing.HdrYuvInputTestUtil.assertWithinTolerance
import androidx.camera.core.processing.HdrYuvInputTestUtil.createP010ImageWriter
import androidx.camera.core.processing.HdrYuvInputTestUtil.fullRange8BitLevel
import androidx.camera.core.processing.HdrYuvInputTestUtil.isHdrYuvSamplingSupported
import androidx.camera.core.processing.HdrYuvInputTestUtil.queueP010Frame
import androidx.camera.core.processing.util.GLUtils
import androidx.camera.core.processing.util.GLUtils.InputFormat
import androidx.camera.core.processing.util.GraphicDeviceInfo
import androidx.camera.testing.impl.CameraUtil
import androidx.camera.testing.impl.TestImageUtil.createBitmap
import androidx.camera.testing.impl.TestImageUtil.getAverageDiff
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import androidx.test.filters.SdkSuppress
import androidx.testutils.assertThrows
import com.google.common.truth.Truth.assertThat
import java.nio.ByteBuffer
import java.util.Locale
import kotlin.coroutines.ContinuationInterceptor
import kotlin.math.abs
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.android.asCoroutineDispatcher
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@LargeTest
class OpenGlRendererTest {

    companion object {
        private const val WIDTH = 640
        private const val HEIGHT = 480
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

        private val IDENTITY_MATRIX = createGlIdentityMatrix()

        // For the input color range tests.
        private const val COLOR_RANGE_TEST_SIZE = 64
        private const val COLOR_RANGE_TEST_FRAME_TIMEOUT_MS = 5_000L

        private fun createGlIdentityMatrix() = FloatArray(16).apply { Matrix.setIdentityM(this, 0) }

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
    val useCamera =
        CameraUtil.grantCameraPermissionAndPreTestAndPostTest(testCameraRule, testCameraIdListRule)

    private lateinit var glThread: HandlerThread
    private lateinit var glHandler: Handler
    private lateinit var glDispatcher: CoroutineDispatcher
    private lateinit var glRenderer: OpenGlRenderer
    private lateinit var cameraId: String
    private lateinit var cameraCharacteristics: CameraCharacteristics
    private lateinit var cameraDeviceHolder: CameraUtil.CameraDeviceHolder
    private lateinit var renderOutput: RenderOutput
    private var lensFacing = LENS_FACING_BACK
    private val surfacesToRelease = mutableListOf<Surface>()
    private val surfaceTexturesToRelease = mutableListOf<SurfaceTexture>()

    @Before
    fun setUp() {
        glThread = HandlerThread("GL Thread").apply { start() }
        glHandler = Handler(glThread.looper)
        glDispatcher = glHandler.asCoroutineDispatcher()
    }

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
        if (::glRenderer.isInitialized) {
            withContext(glDispatcher) { glRenderer.release() }
        }
        if (::glThread.isInitialized) {
            glThread.quitSafely()
        }
    }

    @Test
    fun drawInputSurface_snapshotReturnsTheSame(): Unit =
        runBlocking(glDispatcher) {
            // Arrange: set up renderer and Surface.
            createOpenGlRendererAndInit()
            val surfaceTexture =
                SurfaceTexture(glRenderer.textureName).apply {
                    setDefaultBufferSize(WIDTH, HEIGHT)
                    surfaceTexturesToRelease.add(this)
                }
            val inputSurface = Surface(surfaceTexture).apply { surfacesToRelease.add(this) }
            // Listen for OnFrameAvailable updates before drawing.
            val deferredOnFrameAvailable = CompletableDeferred<Unit>()
            surfaceTexture.setOnFrameAvailableListener(
                { deferredOnFrameAvailable.complete(Unit) },
                Handler(Looper.getMainLooper()),
            )

            // Draw bitmap to inputSurface.
            val inputImage = createBitmap(WIDTH, HEIGHT)
            val canvas = inputSurface.lockHardwareCanvas()
            canvas.drawBitmap(inputImage, 0f, 0f, null)
            inputSurface.unlockCanvasAndPost(canvas)

            // Wait for frame available and update texture.
            withTimeoutOrNull(5_000) { deferredOnFrameAvailable.await() }
                ?: fail("Timed out waiting for SurfaceTexture frame available.")
            surfaceTexture.updateTexImage()

            // Act: take a snapshot.
            val matrix = FloatArray(16)
            Matrix.setIdentityM(matrix, 0)
            val result = glRenderer.snapshot(Size(WIDTH, HEIGHT), matrix)

            // Assert: the result is identical to the input.
            assertThat(getAverageDiff(result, inputImage)).isEqualTo(0)
        }

    @Test
    fun getTextureNameWithoutInit_throwException(): Unit =
        runBlocking(glDispatcher) {
            createOpenGlRenderer()
            assertThrows(IllegalStateException::class.java) { glRenderer.textureName }
        }

    @Test
    fun registerOutputSurfaceWithoutInit_throwException(): Unit =
        runBlocking(glDispatcher) {
            createOpenGlRenderer()
            assertThrows(IllegalStateException::class.java) {
                glRenderer.registerOutputSurface(createAutoReleaseSurface())
            }
        }

    @Test
    fun renderWithoutInit_throwException(): Unit =
        runBlocking(glDispatcher) {
            createOpenGlRenderer()
            assertThrows(IllegalStateException::class.java) {
                glRenderer.render(123L, IDENTITY_MATRIX, createAutoReleaseSurface())
            }
        }

    @Test
    fun unregisterOutputSurfaceWithoutInit_throwException(): Unit =
        runBlocking(glDispatcher) {
            createOpenGlRenderer()
            assertThrows(IllegalStateException::class.java) {
                glRenderer.unregisterOutputSurface(createAutoReleaseSurface())
            }
        }

    @Test
    fun releaseWithoutInit_noOp(): Unit =
        runBlocking(glDispatcher) {
            createOpenGlRenderer()
            glRenderer.release()
        }

    @Test
    fun getTextureNameOnNonGlThread_throwException(): Unit = runBlocking {
        createOpenGlRendererAndInit()
        assertThrows(IllegalStateException::class.java) { glRenderer.textureName }
    }

    @Test
    fun registerOnNonGlThread_throwException(): Unit = runBlocking {
        createOpenGlRendererAndInit()
        assertThrows(IllegalStateException::class.java) {
            glRenderer.registerOutputSurface(createAutoReleaseSurface())
        }
    }

    @Test
    fun renderOnNonGlThread_throwException(): Unit = runBlocking {
        createOpenGlRendererAndInit()
        assertThrows(IllegalStateException::class.java) {
            glRenderer.render(123L, IDENTITY_MATRIX, createAutoReleaseSurface())
        }
    }

    @Test
    fun snapshotOnNonGlThread_throwException(): Unit = runBlocking {
        createOpenGlRendererAndInit()
        assertThrows(IllegalStateException::class.java) {
            glRenderer.snapshot(Size(16, 16), IDENTITY_MATRIX)
        }
    }

    @Test
    fun unregisterOnNonGlThread_throwException(): Unit = runBlocking {
        createOpenGlRendererAndInit()
        assertThrows(IllegalStateException::class.java) {
            glRenderer.unregisterOutputSurface(createAutoReleaseSurface())
        }
    }

    @Test
    fun releaseOnNonGlThread_throwException(): Unit = runBlocking {
        createOpenGlRendererAndInit()
        assertThrows(IllegalStateException::class.java) { glRenderer.release() }
    }

    @Test
    fun initByInvalidShaderString_throwException() {
        val shaderProvider = createCustomShaderProvider(shaderString = "Invalid shader")
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking(glDispatcher) {
                createOpenGlRendererAndInit(
                    shaderProviderOverrides = mapOf(InputFormat.DEFAULT to shaderProvider)
                )
            }
        }
    }

    @Test
    fun initByFailedShaderProvider_throwException() {
        val shaderProvider =
            createCustomShaderProvider(exceptionToThrow = RuntimeException("Failed Shader"))
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking(glDispatcher) {
                createOpenGlRendererAndInit(
                    shaderProviderOverrides = mapOf(InputFormat.DEFAULT to shaderProvider)
                )
            }
        }
    }

    @Test
    fun initByIncorrectSamplerName_throwException() {
        val shaderProvider = createCustomShaderProvider(samplerVarName = "_mySampler_")
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking(glDispatcher) {
                createOpenGlRendererAndInit(
                    shaderProviderOverrides = mapOf(InputFormat.DEFAULT to shaderProvider)
                )
            }
        }
    }

    @Test
    fun initByIncorrectFragCoordsName_throwException() {
        val shaderProvider = createCustomShaderProvider(fragCoordsVarName = "_myFragCoords_")
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking(glDispatcher) {
                createOpenGlRendererAndInit(
                    shaderProviderOverrides = mapOf(InputFormat.DEFAULT to shaderProvider)
                )
            }
        }
    }

    @Test
    fun init_returnsFormattedVersionStrings() =
        runBlocking(glDispatcher) {
            val graphicsDeviceInfo = initRender()
            val versionRegex = "([0-9]+)\\.([0-9]+)"
            assertThat(graphicsDeviceInfo.glVersion).matches(versionRegex)
            assertThat(graphicsDeviceInfo.eglVersion).matches(versionRegex)
        }

    @Test
    fun reInit(): Unit =
        runBlocking(glDispatcher) {
            createOpenGlRendererAndInit()
            glRenderer.release()
            glRenderer.init(DynamicRange.SDR)
            assertThat(glRenderer.textureName).isNotEqualTo(0L)
        }

    @Test fun render(): Unit = runBlocking(glDispatcher) { testRender(OutputType.IMAGE_READER) }

    @SdkSuppress(minSdkVersion = 33) // HDR is supported from API 33.
    @Test
    fun renderByHlg(): Unit =
        runBlocking(glDispatcher) {
            val dynamicRange = DynamicRange.HLG_10_BIT
            val graphicsDeviceInfo = initRender(dynamicRange = dynamicRange)
            // Without the EGL_EXT_gl_colorspace_bt2020_hlg extension, we can't set the dataspace on
            // the output surface, so we shouldn't expect a specified standard and transfer.
            val (expectedStandard, expectedTransfer) =
                if (graphicsDeviceInfo.eglExtensions.contains("EGL_EXT_gl_colorspace_bt2020_hlg")) {
                    Pair(DataSpace.STANDARD_BT2020, DataSpace.TRANSFER_HLG)
                } else {
                    Pair(null, null)
                }

            testRender(
                OutputType.SURFACE_TEXTURE,
                dynamicRange = dynamicRange,
                shouldInit = false, /* already initialized */
                expectedStandard = expectedStandard,
                expectedTransfer = expectedTransfer,
            )
        }

    @SdkSuppress(minSdkVersion = 33) // HDR and ImageWriter data spaces are supported from API 33.
    @Test
    fun renderHlgYuv_limitedRangeInput_limitedBlackAndWhiteMapToFullScale(): Unit = runBlocking {
        initHdrYuvRendererWithoutCamera()
        val limitedRange = HdrYuvInputTestUtil.bt2020HlgDataSpace(DataSpace.RANGE_LIMITED)

        // Limited range black (64) and white (940) are stretched to 0 and 255.
        assertWithinTolerance(renderP010Gray(limitedRange, Y_LIMITED_BLACK), expected = 0)
        assertWithinTolerance(renderP010Gray(limitedRange, Y_LIMITED_WHITE), expected = 255)
    }

    @SdkSuppress(minSdkVersion = 33) // HDR and ImageWriter data spaces are supported from API 33.
    @Test
    fun renderHlgYuv_fullRangeInput_codeValuesAreNotStretched(): Unit = runBlocking {
        initHdrYuvRendererWithoutCamera()
        val fullRange = HdrYuvInputTestUtil.bt2020HlgDataSpace(DataSpace.RANGE_FULL)

        // In full range, 64 and 940 are not black and white, but 64/1023 and 940/1023. Without
        // considering the input range they would be wrongly mapped to 0 and 255.
        assertWithinTolerance(
            renderP010Gray(fullRange, Y_LIMITED_BLACK),
            expected = fullRange8BitLevel(Y_LIMITED_BLACK),
        )
        assertWithinTolerance(
            renderP010Gray(fullRange, Y_LIMITED_WHITE),
            expected = fullRange8BitLevel(Y_LIMITED_WHITE),
        )
    }

    @Test
    fun renderByCustomShader(): Unit =
        runBlocking(glDispatcher) {
            val shaderProviderOverride = createCustomShaderProvider()
            testRender(
                OutputType.IMAGE_READER,
                shaderProviderOverrides = mapOf(InputFormat.DEFAULT to shaderProviderOverride),
            )
        }

    @SdkSuppress(minSdkVersion = 33) // HDR is supported from API 33.
    @Test
    fun renderByPq(): Unit =
        runBlocking(glDispatcher) {
            val dynamicRange = DynamicRange.HDR10_10_BIT
            val graphicsDeviceInfo = initRender(dynamicRange = dynamicRange)
            // Without the EGL_EXT_gl_colorspace_bt2020_pq extension, we can't set the dataspace on
            // the output surface, so we shouldn't expect a specified standard and transfer.
            val (expectedStandard, expectedTransfer) =
                if (graphicsDeviceInfo.eglExtensions.contains("EGL_EXT_gl_colorspace_bt2020_pq")) {
                    Pair(DataSpace.STANDARD_BT2020, DataSpace.TRANSFER_ST2084)
                } else {
                    Pair(null, null)
                }

            testRender(
                OutputType.SURFACE_TEXTURE,
                dynamicRange = dynamicRange,
                shouldInit = false, /* already initialized */
                expectedStandard = expectedStandard,
                expectedTransfer = expectedTransfer,
            )
        }

    @SdkSuppress(minSdkVersion = 33) // HDR is supported from API 33.
    @Test
    fun renderByHlg_toEncoderInputSurface_doesNotTagHlgColorspace(): Unit =
        runBlocking(glDispatcher) {
            val dynamicRange = DynamicRange.HLG_10_BIT
            val graphicsDeviceInfo = initRender(dynamicRange = dynamicRange)
            // Without the extension, no surface gets the HLG attribute, so the test is vacuous.
            assumeTrue(
                graphicsDeviceInfo.eglExtensions.contains("EGL_EXT_gl_colorspace_bt2020_hlg")
            )

            // The colorspace attribute isn't set on encoder input surfaces, so that it doesn't
            // override the color range configured on the encoder.
            testRender(
                OutputType.SURFACE_TEXTURE,
                dynamicRange = dynamicRange,
                shouldInit = false, /* already initialized */
                isEncoderInputSurface = true,
                unexpectedTransfer = DataSpace.TRANSFER_HLG,
            )
        }

    @Test
    fun registerEncoderInputSurface_isTrackedUntilUnregistered(): Unit =
        runBlocking(glDispatcher) {
            // Arrange.
            createOpenGlRendererAndInit()
            val encoderSurface = createAutoReleaseSurface()
            val displaySurface = createAutoReleaseSurface()

            // Act.
            glRenderer.registerOutputSurface(encoderSurface, /* isEncoderInputSurface= */ true)
            glRenderer.registerOutputSurface(displaySurface)

            // Assert.
            assertThat(glRenderer.mEncoderInputSurfaces).containsExactly(encoderSurface)
            glRenderer.unregisterOutputSurface(encoderSurface)
            assertThat(glRenderer.mEncoderInputSurfaces).isEmpty()
        }

    @Test
    fun release_clearsEncoderInputSurfaces(): Unit =
        runBlocking(glDispatcher) {
            // Arrange.
            createOpenGlRendererAndInit()
            val encoderSurface = createAutoReleaseSurface()
            glRenderer.registerOutputSurface(encoderSurface, /* isEncoderInputSurface= */ true)

            // Act.
            glRenderer.release()

            // Assert.
            assertThat(glRenderer.mEncoderInputSurfaces).isEmpty()
        }

    @Test
    fun unregisterOutputSurface(): Unit =
        runBlocking(glDispatcher) {
            // Arrange.
            createOpenGlRendererAndInit()

            // Prepare output
            val outputSurface = createAutoReleaseSurface()

            // Assert.
            glRenderer.registerOutputSurface(outputSurface)
            assertThat(glRenderer.mOutputSurfaceMap[outputSurface]).isNotNull()
            glRenderer.unregisterOutputSurface(outputSurface)
            assertThat(glRenderer.mOutputSurfaceMap[outputSurface]).isNull()
        }

    private suspend fun initRender(
        dynamicRange: DynamicRange = DynamicRange.SDR,
        shaderProviderOverrides: Map<InputFormat, ShaderProvider> = emptyMap(),
    ): GraphicDeviceInfo {
        prepareCamera()
        assumeDynamicRange(dynamicRange)
        return createOpenGlRendererAndInit(
            dynamicRange = dynamicRange,
            shaderProviderOverrides = shaderProviderOverrides,
        )
    }

    private suspend fun testRender(
        outputType: OutputType,
        dynamicRange: DynamicRange = DynamicRange.SDR,
        shaderProviderOverrides: Map<InputFormat, ShaderProvider> = emptyMap(),
        shouldInit: Boolean = true,
        expectedStandard: Int? = null,
        expectedTransfer: Int? = null,
        isEncoderInputSurface: Boolean = false,
        unexpectedTransfer: Int? = null,
    ) {
        // Arrange.
        if (shouldInit) {
            initRender(dynamicRange, shaderProviderOverrides)
        }

        // Prepare input
        val surfaceTexture =
            SurfaceTexture(glRenderer.textureName).apply { setDefaultBufferSize(WIDTH, HEIGHT) }
        val inputSurface = Surface(surfaceTexture)
        openCameraAndSetRepeating(inputSurface, dynamicRange)
        cameraDeviceHolder.closedFuture.addListener(
            {
                inputSurface.release()
                surfaceTexture.release()
            },
            CameraXExecutors.directExecutor(),
        )

        // Prepare output
        renderOutput = RenderOutput.createRenderOutput(outputType)
        val outputSurface = renderOutput.surface

        // Bridge input to output
        glRenderer.registerOutputSurface(outputSurface, isEncoderInputSurface)
        surfaceTexture.setOnFrameAvailableListener(
            {
                it.updateTexImage()
                glRenderer.render(0L, IDENTITY_MATRIX, outputSurface)
            },
            glHandler,
        )

        // Assert.
        assertThat(renderOutput.await(/* imageCount= */ 5, /* timeoutInMs= */ 10_000L)).isTrue()
        expectedStandard?.let {
            if (Build.VERSION.SDK_INT >= 33) {
                assertThat(DataSpace.getStandard(renderOutput.dataSpace)).isEqualTo(it)
            } else {
                fail("Color standard only supported on API 33 and above.")
            }
        }
        expectedTransfer?.let {
            if (Build.VERSION.SDK_INT >= 33) {
                assertThat(DataSpace.getTransfer(renderOutput.dataSpace)).isEqualTo(it)
            } else {
                fail("Transfer function only supported on API 33 and above.")
            }
        }
        unexpectedTransfer?.let {
            if (Build.VERSION.SDK_INT >= 33) {
                assertThat(DataSpace.getTransfer(renderOutput.dataSpace)).isNotEqualTo(it)
            } else {
                fail("Transfer function only supported on API 33 and above.")
            }
        }
    }

    @SdkSuppress(minSdkVersion = 26)
    @Test
    fun snapshotWithDisplayP3_returnsDisplayP3TaggedBitmap(): Unit =
        runBlocking(glDispatcher) {
            createOpenGlRendererAndInit()
            val bitmap =
                glRenderer.snapshot(
                    Size(WIDTH, HEIGHT),
                    IDENTITY_MATRIX,
                    androidx.camera.core.ColorSpace.DISPLAY_P3,
                )
            try {
                assertThat(bitmap.colorSpace)
                    .isEqualTo(
                        android.graphics.ColorSpace.get(
                            android.graphics.ColorSpace.Named.DISPLAY_P3
                        )
                    )
            } finally {
                bitmap.recycle()
            }
        }

    @Test
    fun snapshotBanded_matchesSingleDrawAcrossBoundaryHeightsAndTransforms(): Unit =
        runBlocking(glDispatcher) {
            createOpenGlRendererAndInit()
            val inputSurfaceTexture = latchGradientFrame(width = 64, height = 64)
            try {
                val rotatedAndFlipped =
                    createGlIdentityMatrix().also {
                        Matrix.translateM(it, 0, 0.5f, 0.5f, 0f)
                        Matrix.rotateM(it, 0, 90f, 0f, 0f, 1f)
                        Matrix.scaleM(it, 0, 1f, -1f, 1f)
                        Matrix.translateM(it, 0, -0.5f, -0.5f, 0f)
                    }
                val cropped =
                    createGlIdentityMatrix().also {
                        Matrix.translateM(it, 0, 0.15f, 0.2f, 0f)
                        Matrix.scaleM(it, 0, 0.7f, 0.6f, 1f)
                    }

                val bandHeight = 16
                val testCases =
                    listOf(
                        Triple(Size(33, 1), IDENTITY_MATRIX, bandHeight),
                        Triple(Size(33, bandHeight - 1), IDENTITY_MATRIX, bandHeight),
                        Triple(Size(33, bandHeight), IDENTITY_MATRIX, bandHeight),
                        Triple(Size(33, bandHeight + 1), IDENTITY_MATRIX, bandHeight),
                        Triple(Size(33, bandHeight * 3), IDENTITY_MATRIX, bandHeight),
                        Triple(Size(33, 7), IDENTITY_MATRIX, /* maxBandHeight= */ 1),
                        // Power-of-2 width with 1-row remainder exercises PowerVR DDK 1.15
                        // glReadPixels detwiddling (height == 1 on multi-row FBO).
                        Triple(Size(64, bandHeight + 1), IDENTITY_MATRIX, bandHeight),
                        Triple(Size(65, 53), rotatedAndFlipped, bandHeight),
                        Triple(Size(65, 53), cropped, bandHeight),
                    )

                for ((size, transform, maxBandHeight) in testCases) {
                    val reference =
                        glRenderer.snapshot(
                            size,
                            transform,
                            androidx.camera.core.ColorSpace.UNSPECIFIED,
                            /* maxBandHeight= */ size.height,
                        )
                    try {
                        val banded =
                            glRenderer.snapshot(
                                size,
                                transform,
                                androidx.camera.core.ColorSpace.UNSPECIFIED,
                                maxBandHeight,
                            )
                        try {
                            assertBitmapsMatchPerRow(reference, banded, maxChannelDiff = 1)
                        } finally {
                            banded.recycle()
                        }
                    } finally {
                        reference.recycle()
                    }
                }

                // Exercise high-height 1-row remainder (33 bands: 32 * 128 + 1) when supported by
                // GPU limits (~1 MiB per bitmap, safe on low-RAM devices).
                val maxTex =
                    IntArray(1).also { GLES20.glGetIntegerv(GLES20.GL_MAX_TEXTURE_SIZE, it, 0) }[0]
                val maxVp =
                    IntArray(2).also { GLES20.glGetIntegerv(GLES20.GL_MAX_VIEWPORT_DIMS, it, 0) }
                if (maxTex >= 4097 && maxVp[1] >= 4097) {
                    val tallSize = Size(64, 4097)
                    val tallRef =
                        glRenderer.snapshot(
                            tallSize,
                            IDENTITY_MATRIX,
                            androidx.camera.core.ColorSpace.UNSPECIFIED,
                            /* maxBandHeight= */ tallSize.height,
                        )
                    try {
                        val tallBanded =
                            glRenderer.snapshot(
                                tallSize,
                                IDENTITY_MATRIX,
                                androidx.camera.core.ColorSpace.UNSPECIFIED,
                                /* maxBandHeight= */ 128,
                            )
                        try {
                            assertBitmapsMatchPerRow(tallRef, tallBanded, maxChannelDiff = 1)
                        } finally {
                            tallBanded.recycle()
                        }
                    } finally {
                        tallRef.recycle()
                    }
                }

                // Verify renderer GL state and external texture binding are preserved by comparing
                // a rendered frame before and after a multi-band snapshot.
                val outputSize = Size(64, 48)
                val imageReader =
                    ImageReader.newInstance(
                        outputSize.width,
                        outputSize.height,
                        PixelFormat.RGBA_8888,
                        /* maxImages= */ 2,
                    )
                val beforeBitmap =
                    Bitmap.createBitmap(
                        outputSize.width,
                        outputSize.height,
                        Bitmap.Config.ARGB_8888,
                    )
                val afterBitmap =
                    Bitmap.createBitmap(
                        outputSize.width,
                        outputSize.height,
                        Bitmap.Config.ARGB_8888,
                    )
                var postBandedSnapshot: Bitmap? = null
                try {
                    glRenderer.registerOutputSurface(imageReader.surface)
                    renderAndCopyToBitmap(imageReader, beforeBitmap, timestampNs = 1_000_000L)
                    postBandedSnapshot =
                        glRenderer.snapshot(
                            Size(65, 53),
                            rotatedAndFlipped,
                            androidx.camera.core.ColorSpace.UNSPECIFIED,
                            /* maxBandHeight= */ bandHeight,
                        )
                    renderAndCopyToBitmap(imageReader, afterBitmap, timestampNs = 2_000_000L)
                    assertBitmapsMatchPerRow(beforeBitmap, afterBitmap, maxChannelDiff = 1)
                } finally {
                    postBandedSnapshot?.recycle()
                    glRenderer.unregisterOutputSurface(imageReader.surface)
                    imageReader.close()
                    beforeBitmap.recycle()
                    afterBitmap.recycle()
                }
            } finally {
                inputSurfaceTexture.release()
            }

            // Exercise production 3-arg snapshot() TARGET_SNAPSHOT_BAND_BYTES path with a 1-row
            // remainder (1024x513 -> 2 bands: 512 + 1) using a height-matched high-frequency
            // vertical pattern (8 RGB/row slope across the 511|512 seam so a 1-row shift yields
            // diff=8 while FP16 mediump varying rounding stays <= 2).
            val prodBandedSize = Size(1024, 513)
            val seamSurfaceTexture =
                latchSeamPatternFrame(width = 64, height = prodBandedSize.height)
            try {
                val prodReference =
                    glRenderer.snapshot(
                        prodBandedSize,
                        IDENTITY_MATRIX,
                        androidx.camera.core.ColorSpace.UNSPECIFIED,
                        /* maxBandHeight= */ prodBandedSize.height,
                    )
                try {
                    val prodBanded =
                        glRenderer.snapshot(
                            prodBandedSize,
                            IDENTITY_MATRIX,
                            androidx.camera.core.ColorSpace.UNSPECIFIED,
                        )
                    try {
                        assertBitmapsMatchPerRow(prodReference, prodBanded, maxChannelDiff = 3)
                    } finally {
                        prodBanded.recycle()
                    }
                } finally {
                    prodReference.recycle()
                }
            } finally {
                seamSurfaceTexture.release()
            }
        }

    @Test
    fun snapshotTallerThanMaxTextureSize_succeedsBecauseProductionPathIsBanded(): Unit =
        runBlocking(glDispatcher) {
            createOpenGlRendererAndInit()
            val maxTex =
                IntArray(1).also { GLES20.glGetIntegerv(GLES20.GL_MAX_TEXTURE_SIZE, it, 0) }[0]
            val maxVp =
                IntArray(2).also { GLES20.glGetIntegerv(GLES20.GL_MAX_VIEWPORT_DIMS, it, 0) }
            // Keep maxTex + 1 within 32769 and viewport height >= maxTex so Bitmap creation stays
            // ~2.1-2.2 MiB across Mali/Adreno/PowerVR/Xclipse fleets.
            assumeTrue(
                "GL_MAX_TEXTURE_SIZE ($maxTex) outside test range.",
                maxTex in 2048..32768 && maxVp[1] >= maxTex,
            )
            val inputSurfaceTexture = latchGradientFrame(width = 64, height = 64)
            try {
                // Choose minimum width so 2 MiB / (width * 4) < maxTex: an unbanded FBO of height
                // maxTex + 1 fails glTexImage2D with GL_INVALID_VALUE, whereas the banded 3-arg
                // snapshot() succeeds in 2 bands.
                val width = (2 * 1024 * 1024) / (4 * maxTex) + 1
                val size = Size(width, maxTex + 1)
                val bitmap = glRenderer.snapshot(size, IDENTITY_MATRIX)
                try {
                    assertThat(bitmap.width).isEqualTo(size.width)
                    assertThat(bitmap.height).isEqualTo(size.height)
                    val firstGreen = Color.green(bitmap.getPixel(0, 0))
                    val lastGreen = Color.green(bitmap.getPixel(0, size.height - 1))
                    assertThat(abs(firstGreen - lastGreen)).isGreaterThan(200)
                } finally {
                    bitmap.recycle()
                }
            } finally {
                inputSurfaceTexture.release()
            }
        }

    @Test
    fun snapshotValidationAndFailure_throwsAndPreservesRendererState(): Unit =
        runBlocking(glDispatcher) {
            createOpenGlRenderer()
            // State/thread preconditions must fire before argument validation.
            assertThrows(IllegalStateException::class.java) {
                glRenderer.snapshot(Size(0, 0), IDENTITY_MATRIX)
            }

            glRenderer.init(DynamicRange.SDR)
            assertThrows(IllegalArgumentException::class.java) {
                glRenderer.snapshot(Size(0, 16), IDENTITY_MATRIX)
            }
            assertThrows(IllegalArgumentException::class.java) {
                glRenderer.snapshot(Size(16, 0), IDENTITY_MATRIX)
            }
            assertThrows(IllegalArgumentException::class.java) {
                glRenderer.snapshot(
                    Size(16, 16),
                    IDENTITY_MATRIX,
                    androidx.camera.core.ColorSpace.UNSPECIFIED,
                    /* maxBandHeight= */ 0,
                )
            }
            assertThrows(IllegalArgumentException::class.java) {
                glRenderer.snapshot(Size(Int.MAX_VALUE, 1), IDENTITY_MATRIX)
            }
            assertThrows(IllegalArgumentException::class.java) {
                glRenderer.snapshot(
                    Size(64, 50),
                    FloatArray(4),
                    androidx.camera.core.ColorSpace.UNSPECIFIED,
                    /* maxBandHeight= */ 16,
                )
            }

            val inputSurfaceTexture = latchGradientFrame(width = 64, height = 64)
            val outputSize = Size(64, 48)
            val imageReader =
                ImageReader.newInstance(
                    outputSize.width,
                    outputSize.height,
                    PixelFormat.RGBA_8888,
                    /* maxImages= */ 2,
                )
            val beforeBitmap =
                Bitmap.createBitmap(outputSize.width, outputSize.height, Bitmap.Config.ARGB_8888)
            val afterBitmap =
                Bitmap.createBitmap(outputSize.width, outputSize.height, Bitmap.Config.ARGB_8888)
            try {
                glRenderer.registerOutputSurface(imageReader.surface)
                renderAndCopyToBitmap(imageReader, beforeBitmap, timestampNs = 1_000_000L)

                // Exceeding GL_MAX_TEXTURE_SIZE fails during glTexImage2D after texture creation;
                // cleanup must restore external texture binding so subsequent render() succeeds.
                val maxTex =
                    IntArray(1).also { GLES20.glGetIntegerv(GLES20.GL_MAX_TEXTURE_SIZE, it, 0) }[0]
                assertThrows(IllegalStateException::class.java) {
                    glRenderer.snapshot(
                        Size(maxTex + 1, 16),
                        IDENTITY_MATRIX,
                        androidx.camera.core.ColorSpace.UNSPECIFIED,
                        /* maxBandHeight= */ 16,
                    )
                }

                val glState = IntArray(1)
                GLES20.glGetIntegerv(GLES20.GL_ACTIVE_TEXTURE, glState, 0)
                assertThat(glState[0]).isEqualTo(GLES20.GL_TEXTURE0)
                GLES20.glGetIntegerv(GLES20.GL_FRAMEBUFFER_BINDING, glState, 0)
                assertThat(glState[0]).isEqualTo(0)
                assertThat(GLES20.glGetError()).isEqualTo(GLES20.GL_NO_ERROR)

                renderAndCopyToBitmap(imageReader, afterBitmap, timestampNs = 2_000_000L)
                assertBitmapsMatchPerRow(beforeBitmap, afterBitmap, maxChannelDiff = 1)
            } finally {
                glRenderer.unregisterOutputSurface(imageReader.surface)
                imageReader.close()
                beforeBitmap.recycle()
                afterBitmap.recycle()
                inputSurfaceTexture.release()
            }
        }

    @Test
    fun snapshotBandedWithCustomShader_matchesSingleDraw(): Unit =
        runBlocking(glDispatcher) {
            createOpenGlRendererAndInit(
                shaderProviderOverrides = mapOf(InputFormat.DEFAULT to createCustomShaderProvider())
            )
            val inputSurfaceTexture = latchGradientFrame(width = 64, height = 64)
            try {
                val size = Size(65, 53)
                val reference =
                    glRenderer.snapshot(
                        size,
                        IDENTITY_MATRIX,
                        androidx.camera.core.ColorSpace.UNSPECIFIED,
                        /* maxBandHeight= */ size.height,
                    )
                try {
                    val banded =
                        glRenderer.snapshot(
                            size,
                            IDENTITY_MATRIX,
                            androidx.camera.core.ColorSpace.UNSPECIFIED,
                            /* maxBandHeight= */ 16,
                        )
                    try {
                        assertBitmapsMatchPerRow(reference, banded, maxChannelDiff = 1)
                    } finally {
                        banded.recycle()
                    }
                } finally {
                    reference.recycle()
                }
            } finally {
                inputSurfaceTexture.release()
            }
        }

    @SdkSuppress(minSdkVersion = 33) // 10-bit HDR (ES 3.0) is supported from API 33.
    @Test
    fun snapshotBandedWithHlg10Bit_matchesSingleDrawAndBlankShader(): Unit =
        runBlocking(glDispatcher) {
            assumeTrue("HDR YUV sampling is not supported.", isHdrYuvSamplingSupported())
            createOpenGlRendererAndInit(DynamicRange.HLG_10_BIT)

            // InputFormat.UNKNOWN uses BlankShaderProgram under 10-bit HDR.
            val blankSize = Size(64, 50)
            val blank =
                glRenderer.snapshot(
                    blankSize,
                    IDENTITY_MATRIX,
                    androidx.camera.core.ColorSpace.UNSPECIFIED,
                    /* maxBandHeight= */ 16,
                )
            try {
                assertThat(blank.getPixel(0, 0)).isEqualTo(Color.BLACK)
                assertThat(blank.getPixel(blankSize.width - 1, blankSize.height - 1))
                    .isEqualTo(Color.BLACK)
            } finally {
                blank.recycle()
            }

            // InputFormat.DEFAULT uses HDR_VERTEX_SHADER (#version 300 es).
            glRenderer.setInputFormat(InputFormat.DEFAULT)
            val inputSurfaceTexture = latchGradientFrame(width = 64, height = 64)
            try {
                val size = Size(65, 53)
                val reference =
                    glRenderer.snapshot(
                        size,
                        IDENTITY_MATRIX,
                        androidx.camera.core.ColorSpace.UNSPECIFIED,
                        /* maxBandHeight= */ size.height,
                    )
                try {
                    val banded =
                        glRenderer.snapshot(
                            size,
                            IDENTITY_MATRIX,
                            androidx.camera.core.ColorSpace.UNSPECIFIED,
                            /* maxBandHeight= */ 16,
                        )
                    try {
                        assertBitmapsMatchPerRow(reference, banded, maxChannelDiff = 1)
                    } finally {
                        banded.recycle()
                    }
                } finally {
                    reference.recycle()
                }
            } finally {
                inputSurfaceTexture.release()
            }
        }

    private suspend fun latchSeamPatternFrame(width: Int, height: Int): SurfaceTexture =
        latchPatternFrame(width, height) { y ->
            // Triangle wave with 8 RGB levels per row so a 1-row seam shift produces diff = 8.
            val phase = (y + 16) % 64
            if (phase < 32) phase * 8 else (63 - phase) * 8
        }

    private suspend fun latchGradientFrame(width: Int, height: Int): SurfaceTexture =
        latchPatternFrame(width, height) { y -> (y * 255) / (height - 1).coerceAtLeast(1) }

    private suspend fun latchPatternFrame(
        width: Int,
        height: Int,
        greenAtY: (Int) -> Int,
    ): SurfaceTexture {
        val surfaceTexture =
            SurfaceTexture(glRenderer.textureName).apply { setDefaultBufferSize(width, height) }
        val inputSurface = Surface(surfaceTexture)
        val inputBitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        for (y in 0 until height) {
            val g = greenAtY(y)
            for (x in 0 until width) {
                val r = (x * 255) / (width - 1).coerceAtLeast(1)
                val b = abs(r - g)
                inputBitmap.setPixel(x, y, Color.rgb(r, g, b))
            }
        }
        val frameAvailable = CompletableDeferred<Unit>()
        surfaceTexture.setOnFrameAvailableListener({ frameAvailable.complete(Unit) }, glHandler)
        try {
            val canvas = inputSurface.lockCanvas(null)
            try {
                canvas.drawBitmap(inputBitmap, 0f, 0f, null)
            } finally {
                inputSurface.unlockCanvasAndPost(canvas)
            }
            assertThat(withTimeoutOrNull(5_000L) { frameAvailable.await() }).isNotNull()
            surfaceTexture.updateTexImage()
        } catch (t: Throwable) {
            surfaceTexture.release()
            throw t
        } finally {
            surfaceTexture.setOnFrameAvailableListener(null, null)
            inputSurface.release()
            inputBitmap.recycle()
        }
        return surfaceTexture
    }

    private suspend fun renderAndCopyToBitmap(
        imageReader: ImageReader,
        dstBitmap: Bitmap,
        timestampNs: Long,
    ) {
        val frameReady = CompletableDeferred<Unit>()
        imageReader.setOnImageAvailableListener({ frameReady.complete(Unit) }, glHandler)
        try {
            glRenderer.render(timestampNs, IDENTITY_MATRIX, imageReader.surface)
            assertThat(withTimeoutOrNull(5_000L) { frameReady.await() }).isNotNull()
            val image = checkNotNull(imageReader.acquireLatestImage())
            try {
                val plane = image.planes[0]
                ImageProcessingUtil.copyByteBufferToBitmap(
                    dstBitmap,
                    plane.buffer,
                    plane.rowStride,
                    /* dstRowOffset= */ 0,
                    dstBitmap.height,
                )
            } finally {
                image.close()
            }
        } finally {
            imageReader.setOnImageAvailableListener(null, null)
        }
    }

    @SdkSuppress(minSdkVersion = 26)
    @Test
    fun snapshotBandedWithDisplayP3_preservesColorSpaceAndRawPixels(): Unit =
        runBlocking(glDispatcher) {
            createOpenGlRendererAndInit()
            val inputSurfaceTexture = latchGradientFrame(width = 64, height = 64)
            try {
                val size = Size(64, 50)
                val reference =
                    glRenderer.snapshot(
                        size,
                        IDENTITY_MATRIX,
                        androidx.camera.core.ColorSpace.DISPLAY_P3,
                        /* maxBandHeight= */ size.height,
                    )
                try {
                    val banded =
                        glRenderer.snapshot(
                            size,
                            IDENTITY_MATRIX,
                            androidx.camera.core.ColorSpace.DISPLAY_P3,
                            /* maxBandHeight= */ 16,
                        )
                    try {
                        assertThat(banded.colorSpace)
                            .isEqualTo(
                                android.graphics.ColorSpace.get(
                                    android.graphics.ColorSpace.Named.DISPLAY_P3
                                )
                            )
                        assertRawBitmapBytesMatch(reference, banded, maxChannelDiff = 1)
                    } finally {
                        banded.recycle()
                    }
                } finally {
                    reference.recycle()
                }
            } finally {
                inputSurfaceTexture.release()
            }
        }

    private fun assertRawBitmapBytesMatch(
        expected: Bitmap,
        actual: Bitmap,
        maxChannelDiff: Int,
    ) {
        assertThat(actual.width).isEqualTo(expected.width)
        assertThat(actual.height).isEqualTo(expected.height)
        val expectedBytes =
            ByteBuffer.allocate(expected.byteCount).also { expected.copyPixelsToBuffer(it) }.array()
        val actualBytes =
            ByteBuffer.allocate(actual.byteCount).also { actual.copyPixelsToBuffer(it) }.array()
        assertThat(actualBytes.size).isEqualTo(expectedBytes.size)
        for (i in expectedBytes.indices) {
            val e = expectedBytes[i].toInt() and 0xFF
            val a = actualBytes[i].toInt() and 0xFF
            if (abs(e - a) > maxChannelDiff) {
                fail("raw byte mismatch at index $i: expected=$e, actual=$a")
            }
        }
    }

    private fun assertBitmapsMatchPerRow(
        expected: Bitmap,
        actual: Bitmap,
        maxChannelDiff: Int,
    ) {
        assertThat(actual.width).isEqualTo(expected.width)
        assertThat(actual.height).isEqualTo(expected.height)
        val expectedRow = IntArray(expected.width)
        val actualRow = IntArray(actual.width)
        for (y in 0 until expected.height) {
            expected.getPixels(expectedRow, 0, expected.width, 0, y, expected.width, 1)
            actual.getPixels(actualRow, 0, actual.width, 0, y, actual.width, 1)
            for (x in 0 until expected.width) {
                val e = expectedRow[x]
                val a = actualRow[x]
                if (
                    abs(Color.red(e) - Color.red(a)) > maxChannelDiff ||
                        abs(Color.green(e) - Color.green(a)) > maxChannelDiff ||
                        abs(Color.blue(e) - Color.blue(a)) > maxChannelDiff ||
                        abs(Color.alpha(e) - Color.alpha(a)) > maxChannelDiff
                ) {
                    fail(
                        "pixel ($x, $y) mismatch: expected=${Integer.toHexString(e)}, " +
                            "actual=${Integer.toHexString(a)}"
                    )
                }
            }
        }
    }

    @Test
    fun registerOutputSurfaceWithDisplayP3_configuresP3PassthroughEglColorSpace(): Unit =
        runBlocking(glDispatcher) {
            val renderer =
                object : OpenGlRenderer() {
                    fun eglExtensions() = mEglExtensions

                    fun queryEglColorSpace(surface: Surface): Int {
                        val eglSurface = checkNotNull(mOutputSurfaceMap[surface]).eglSurface
                        val value = IntArray(1)
                        assertThat(
                                EGL14.eglQuerySurface(
                                    mEglDisplay,
                                    eglSurface,
                                    GLUtils.EGL_GL_COLORSPACE_KHR,
                                    value,
                                    0,
                                )
                            )
                            .isTrue()
                        return value[0]
                    }
                }
            glRenderer = renderer
            renderer.init(DynamicRange.SDR, emptyMap())
            assumeTrue(
                renderer.eglExtensions().contains("EGL_EXT_gl_colorspace_display_p3_passthrough")
            )
            val surface = createAutoReleaseSurface()

            renderer.registerOutputSurface(surface, androidx.camera.core.ColorSpace.DISPLAY_P3)
            renderer.render(0L, IDENTITY_MATRIX, surface)

            assertThat(renderer.queryEglColorSpace(surface))
                .isEqualTo(GLUtils.EGL_GL_COLORSPACE_DISPLAY_P3_PASSTHROUGH_EXT)
        }

    private suspend fun createOpenGlRendererAndInit(
        dynamicRange: DynamicRange = DynamicRange.SDR,
        shaderProviderOverrides: Map<InputFormat, ShaderProvider> = emptyMap(),
    ): GraphicDeviceInfo {
        createOpenGlRenderer()

        return if (currentCoroutineContext()[ContinuationInterceptor] == glDispatcher) {
            // same dispatcher, init directly
            glRenderer.init(dynamicRange, shaderProviderOverrides)
        } else {
            runBlocking(glDispatcher) {
                return@runBlocking glRenderer.init(dynamicRange, shaderProviderOverrides)
            }
        }
    }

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

    private fun createOpenGlRenderer() {
        glRenderer = OpenGlRenderer()
    }

    private fun createAutoReleaseSurface(): Surface {
        val surfaceTexture = SurfaceTexture(0)
        surfaceTexture.setDefaultBufferSize(WIDTH, HEIGHT)
        surfaceTexturesToRelease.add(surfaceTexture)
        val surface = Surface(surfaceTexture)
        surfacesToRelease.add(surface)

        return surface
    }

    private fun prepareCamera() {
        assumeTrue(CameraUtil.hasCameraWithLensFacing(lensFacing))
        cameraId = CameraUtil.getCameraIdWithLensFacing(lensFacing)!!
        cameraCharacteristics = CameraUtil.getCameraCharacteristics(lensFacing)!!
    }

    private fun assumeDynamicRange(dynamicRange: DynamicRange) {
        if (dynamicRange == DynamicRange.SDR) {
            // SDR is always supported.
            return
        }
        val supportedDynamicRange = getSupportedDynamicRangeProfiles()
        assumeTrue(
            "$dynamicRange is not in supported set $supportedDynamicRange",
            supportedDynamicRange.contains(dynamicRange.toDynamicRangeProfile()),
        )
    }

    private fun openCameraAndSetRepeating(surface: Surface, dynamicRange: DynamicRange) {
        // Open camera
        cameraDeviceHolder = CameraUtil.getCameraDevice(cameraId, null)

        // Create capture session
        val captureSessionHolder =
            if (dynamicRange == DynamicRange.SDR) {
                cameraDeviceHolder.createCaptureSession(listOf(surface))
            } else {
                if (Build.VERSION.SDK_INT >= 33) {
                    val outputConfiguration =
                        OutputConfiguration(surface).apply {
                            dynamicRangeProfile = dynamicRange.toDynamicRangeProfile()
                        }
                    cameraDeviceHolder.createCaptureSessionByOutputConfigurations(
                        listOf(outputConfiguration)
                    )
                } else {
                    throw AssertionError("HDR is supported from API 33")
                }
            }

        // Set repeating
        captureSessionHolder.startRepeating(
            CameraDevice.TEMPLATE_PREVIEW,
            listOf(surface),
            null,
            null,
        )
    }

    private fun DynamicRange.toDynamicRangeProfile(): Long {
        return when (this) {
            DynamicRange.SDR -> DynamicRangeProfiles.STANDARD
            DynamicRange.HLG_10_BIT -> DynamicRangeProfiles.HLG10
            DynamicRange.HDR10_10_BIT -> DynamicRangeProfiles.HDR10
            else -> throw IllegalArgumentException("Not support in this test")
        }
    }

    private fun getSupportedDynamicRangeProfiles(): Set<Long> {
        return if (Build.VERSION.SDK_INT >= 33) {
            // Dynamic range API is from API 33.
            cameraCharacteristics
                .get(CameraCharacteristics.REQUEST_AVAILABLE_DYNAMIC_RANGE_PROFILES)
                ?.supportedProfiles ?: setOf(DynamicRangeProfiles.STANDARD)
        } else {
            setOf(DynamicRangeProfiles.STANDARD)
        }
    }

    /**
     * Initializes [glRenderer] for HDR with YUV input, like the HDR camera path, but without
     * opening a camera. The input frames are produced by [renderP010Gray] instead.
     */
    @Suppress("NewApi") // Only called by tests suppressed below API 33.
    private suspend fun initHdrYuvRendererWithoutCamera() {
        assumeTrue("HDR YUV sampling is not supported.", isHdrYuvSamplingSupported())
        createOpenGlRendererAndInit(DynamicRange.HLG_10_BIT)
        withContext(glDispatcher) { glRenderer.setInputFormat(InputFormat.YUV) }
    }

    /**
     * Renders a P010 frame filled with [yValue] and neutral chroma in [dataSpace] with
     * [glRenderer], and returns the gray level (0-255) of the output.
     */
    @Suppress("NewApi") // Only called by tests suppressed below API 33.
    private suspend fun renderP010Gray(dataSpace: Int, yValue: Int): Int {
        val size = COLOR_RANGE_TEST_SIZE
        val surfaceTexture =
            withContext(glDispatcher) {
                SurfaceTexture(glRenderer.textureName).apply { setDefaultBufferSize(size, size) }
            }
        val surface = Surface(surfaceTexture)
        val imageWriter = createP010ImageWriter(surface, size, size, dataSpace)
        try {
            assumeTrue("P010 ImageWriter is not supported.", imageWriter != null)
            val frameAvailable = CompletableDeferred<Unit>()
            surfaceTexture.setOnFrameAvailableListener({ frameAvailable.complete(Unit) }, glHandler)
            assumeTrue(
                "Failed to write a P010 frame by CPU.",
                queueP010Frame(checkNotNull(imageWriter), size, size, yValue),
            )

            assertThat(
                    withTimeoutOrNull(COLOR_RANGE_TEST_FRAME_TIMEOUT_MS) { frameAvailable.await() }
                )
                .isNotNull()

            val pixel =
                withContext(glDispatcher) {
                    val isUpdated =
                        try {
                            surfaceTexture.updateTexImage()
                            true
                        } catch (e: RuntimeException) {
                            false
                        }
                    // Some GPUs can't sample P010 buffers written by CPU.
                    assumeTrue("Failed to sample the P010 buffer by GPU.", isUpdated)
                    assumeTrue(
                        "The data space is not propagated to SurfaceTexture.",
                        surfaceTexture.dataSpace == dataSpace,
                    )
                    val textureMatrix = FloatArray(16)
                    surfaceTexture.getTransformMatrix(textureMatrix)
                    // Same as what DefaultSurfaceProcessor does for each frame.
                    glRenderer.setInputFullRange(
                        DefaultSurfaceProcessor.isFullRangeDataSpace(surfaceTexture.dataSpace)
                    )
                    glRenderer
                        .snapshot(Size(size, size), textureMatrix)
                        .getPixel(size / 2, size / 2)
                }
            assertNeutralGray(pixel)
            // R, G and B are equal (within tolerance), so any channel can be returned as the gray
            // level. This is the return value, not a check.
            return Color.green(pixel)
        } finally {
            imageWriter?.close()
            surface.release()
            withContext(glDispatcher) { surfaceTexture.release() }
        }
    }
}
