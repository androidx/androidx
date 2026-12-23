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

package androidx.camera.integration.core

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.ImageFormat
import android.graphics.PixelFormat
import android.os.Build
import android.util.Rational
import android.view.Surface
import android.widget.FrameLayout
import androidx.camera.camera2.Camera2Config
import androidx.camera.core.CameraInfo
import androidx.camera.core.CameraSelector
import androidx.camera.core.CameraXConfig
import androidx.camera.core.ColorSpace
import androidx.camera.core.DynamicRange
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.SessionConfig
import androidx.camera.core.ViewPort
import androidx.camera.core.impl.CameraCaptureCallback
import androidx.camera.core.impl.CameraCaptureResult
import androidx.camera.core.impl.CameraInfoInternal
import androidx.camera.core.impl.utils.executor.CameraXExecutors
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.testing.impl.CameraUtil
import androidx.camera.testing.impl.SurfaceTextureProvider
import androidx.camera.testing.impl.UltraHdrImageVerification
import androidx.camera.testing.impl.WakelockEmptyActivityRule
import androidx.camera.testing.impl.activity.EmptyActivity
import androidx.camera.testing.impl.fakes.FakeLifecycleOwner
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.filters.LargeTest
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.truth.Truth.assertThat
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.util.TreeMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/** End-to-end instrumented tests for Display P3 [ColorSpace] support across CameraX pipelines. */
@LargeTest
@SdkSuppress(minSdkVersion = Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
@RunWith(Parameterized::class)
class DisplayP3DeviceTest(
    private val testName: String,
    private val cameraSelector: CameraSelector,
    private val implName: String,
    private val cameraConfig: CameraXConfig,
) {

    @get:Rule(order = 0) val wakelockEmptyActivityRule = WakelockEmptyActivityRule()

    @get:Rule(order = 1)
    val cameraRule =
        CameraUtil.grantCameraPermissionAndPreTestAndPostTest(
            CameraUtil.PreTestCameraIdList(cameraConfig)
        )

    @get:Rule(order = 2)
    val temporaryFolder =
        TemporaryFolder(ApplicationProvider.getApplicationContext<Context>().cacheDir)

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

        /**
         * Verifies raw JPEG bytes embed an APP2 (`0xFFE2`) `ICC_PROFILE` segment whose ISO 15076-1
         * colorimetry (`cicp` or Bradford D50-adapted `rXYZ`/`gXYZ`/`bXYZ` primaries) matches
         * Display P3, independent of vendor `desc` strings.
         */
        internal fun containsDisplayP3IccProfile(jpegBytes: ByteArray): Boolean {
            if (
                jpegBytes.size < 4 || jpegBytes[0] != 0xFF.toByte() || jpegBytes[1] != 0xD8.toByte()
            ) {
                return false
            }
            val iccHeader = "ICC_PROFILE\u0000".toByteArray(StandardCharsets.US_ASCII)
            val orderedChunks = TreeMap<Int, ByteArray>()
            var index = 2
            while (index + 4 <= jpegBytes.size) {
                if (jpegBytes[index] != 0xFF.toByte()) {
                    index++
                    continue
                }
                val marker = jpegBytes[index + 1].toInt() and 0xFF
                if (marker == 0xDA || marker == 0xD9) {
                    break
                }
                if (marker == 0xFF) {
                    index += 1
                    continue
                }
                if (marker == 0x00 || (marker in 0xD0..0xD8)) {
                    index += 2
                    continue
                }
                val length =
                    ((jpegBytes[index + 2].toInt() and 0xFF) shl 8) or
                        (jpegBytes[index + 3].toInt() and 0xFF)
                if (length < 2 || index + 2 + length > jpegBytes.size) {
                    break
                }
                if (marker == 0xE2 && length > 16) {
                    val segmentStart = index + 4
                    var matchesIcc = true
                    for (i in iccHeader.indices) {
                        if (jpegBytes[segmentStart + i] != iccHeader[i]) {
                            matchesIcc = false
                            break
                        }
                    }
                    if (matchesIcc) {
                        val seqNo = jpegBytes[segmentStart + iccHeader.size].toInt() and 0xFF
                        val dataOffset = segmentStart + iccHeader.size + 2
                        val dataLength = (index + 2 + length) - dataOffset
                        if (dataLength > 0) {
                            orderedChunks[seqNo] =
                                jpegBytes.copyOfRange(dataOffset, dataOffset + dataLength)
                        }
                    }
                }
                index += 2 + length
            }
            if (orderedChunks.isEmpty()) {
                return false
            }
            val iccStream = ByteArrayOutputStream()
            orderedChunks.values.forEach { iccStream.write(it) }
            val iccBytes = iccStream.toByteArray()
            if (iccBytes.size < 132) {
                return false
            }
            val buf = ByteBuffer.wrap(iccBytes).order(ByteOrder.BIG_ENDIAN)
            // Verify 'RGB ' data color space (offset 16) and 'acsp' profile signature (offset 36).
            if (buf.getInt(16) != 0x52474220 || buf.getInt(36) != 0x61637370) {
                return false
            }
            val tagCount = buf.getInt(128)
            if (tagCount <= 0 || 132L + tagCount.toLong() * 12L > iccBytes.size) {
                return false
            }
            var rX: Double? = null
            var rY: Double? = null
            var gX: Double? = null
            var gY: Double? = null
            var bX: Double? = null
            var bZ: Double? = null
            for (i in 0 until tagCount) {
                val entryOffset = 132 + i * 12
                val sig = buf.getInt(entryOffset)
                val tagOffset = buf.getInt(entryOffset + 4)
                val tagSize = buf.getInt(entryOffset + 8)
                if (
                    tagOffset < 0 ||
                        tagSize < 12 ||
                        tagOffset.toLong() + tagSize.toLong() > iccBytes.size
                ) {
                    continue
                }
                // Check CICP tag ('cicp'): ColourPrimaries == 12 (SMPTE EG 432-1 / Display P3).
                if (sig == 0x63696370 && buf.getInt(tagOffset) == 0x63696370) {
                    val primaries = iccBytes[tagOffset + 8].toInt() and 0xFF
                    if (primaries == 12) {
                        return true
                    }
                }
                // Check 'rXYZ', 'gXYZ', 'bXYZ' ('XYZ ' type = 0x58595A20, s15Fixed16Number).
                if (tagSize >= 20 && buf.getInt(tagOffset) == 0x58595A20) {
                    val x = buf.getInt(tagOffset + 8) / 65536.0
                    val y = buf.getInt(tagOffset + 12) / 65536.0
                    val z = buf.getInt(tagOffset + 16) / 65536.0
                    when (sig) {
                        0x7258595A -> {
                            rX = x
                            rY = y
                        }
                        0x6758595A -> {
                            gX = x
                            gY = y
                        }
                        0x6258595A -> {
                            bX = x
                            bZ = z
                        }
                    }
                }
            }
            if (rX == null || rY == null || gX == null || gY == null || bX == null || bZ == null) {
                return false
            }
            // Standard Display P3 D65 primaries Bradford-adapted to D50 PCS:
            // rXYZ = (0.5151, 0.2412, -0.0011), gXYZ = (0.2920, 0.6922, 0.0419),
            // bXYZ = (0.1571, 0.0666, 0.7841).
            return abs(rX - 0.5151) < 0.02 &&
                abs(rY - 0.2412) < 0.02 &&
                abs(gX - 0.2920) < 0.02 &&
                abs(gY - 0.6922) < 0.02 &&
                abs(bX - 0.1571) < 0.02 &&
                abs(bZ - 0.7841) < 0.02
        }
    }

    private data class AnalyzedFrame(
        val format: Int,
        val colorSpace: ColorSpace,
        val bitmapColorSpace: android.graphics.ColorSpace?,
    )

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val mainExecutor = ContextCompat.getMainExecutor(context)
    private var isCameraProviderConfigured = false
    private lateinit var cameraProvider: ProcessCameraProvider
    private lateinit var lifecycleOwner: FakeLifecycleOwner
    private lateinit var cameraInfo: CameraInfo

    @Before
    fun setUp() {
        assumeTrue(CameraUtil.hasCameraWithLensFacing(requireNotNull(cameraSelector.lensFacing)))
        ProcessCameraProvider.configureInstance(cameraConfig)
        isCameraProviderConfigured = true
        cameraProvider = ProcessCameraProvider.getInstance(context).get(10, TimeUnit.SECONDS)
        lifecycleOwner = FakeLifecycleOwner().apply { startAndResume() }
        instrumentation.runOnMainSync {
            cameraInfo = cameraProvider.bindToLifecycle(lifecycleOwner, cameraSelector).cameraInfo
            cameraProvider.unbindAll()
        }
    }

    @After
    fun tearDown() {
        shutdownCameraProvider()
    }

    @Test
    fun getSupportedColorSpaces_matchesSessionConfigSupportAndExcludesUnspecified() {
        val sdrSpaces = cameraInfo.getSupportedColorSpaces(DynamicRange.SDR)
        assertThat(sdrSpaces).contains(ColorSpace.SRGB)
        assertThat(sdrSpaces).doesNotContain(ColorSpace.UNSPECIFIED)
        assertThat(sdrSpaces).doesNotContain(ColorSpace.BT2020_HLG)
        assertThat(sdrSpaces).doesNotContain(ColorSpace.BT2020_PQ)

        val preview = Preview.Builder().build()
        val p3SessionConfig =
            SessionConfig.Builder(listOf(preview)).setColorSpace(ColorSpace.DISPLAY_P3).build()
        assertThat(cameraInfo.isSessionConfigSupported(p3SessionConfig))
            .isEqualTo(sdrSpaces.contains(ColorSpace.DISPLAY_P3))
    }

    @Test
    fun captureJpegToFile_srgbControlVsDisplayP3_embedsDisplayP3IccProfile() = runBlocking {
        assumeDisplayP3Supported()

        val srgbFile = temporaryFolder.newFile("control_srgb.jpg")
        captureSingleJpegFile(ColorSpace.SRGB, srgbFile)
        val srgbBitmap = checkNotNull(BitmapFactory.decodeFile(srgbFile.absolutePath))
        try {
            assertThat(srgbBitmap.colorSpace)
                .isEqualTo(android.graphics.ColorSpace.get(android.graphics.ColorSpace.Named.SRGB))
        } finally {
            srgbBitmap.recycle()
        }
        assertThat(containsDisplayP3IccProfile(srgbFile.readBytes())).isFalse()

        val p3File = temporaryFolder.newFile("capture_display_p3.jpg")
        captureSingleJpegFile(ColorSpace.DISPLAY_P3, p3File)
        val p3Bitmap = checkNotNull(BitmapFactory.decodeFile(p3File.absolutePath))
        try {
            assertThat(p3Bitmap.colorSpace)
                .isEqualTo(
                    android.graphics.ColorSpace.get(android.graphics.ColorSpace.Named.DISPLAY_P3)
                )
        } finally {
            p3Bitmap.recycle()
        }
        assertThat(containsDisplayP3IccProfile(p3File.readBytes())).isTrue()
    }

    @Test
    fun captureInMemoryAndCropped_withDisplayP3_preservesColorSpace() = runBlocking {
        assumeDisplayP3Supported()
        val expectedP3 =
            android.graphics.ColorSpace.get(android.graphics.ColorSpace.Named.DISPLAY_P3)

        val preview = createAutoDrainingPreview()
        val imageCapture = ImageCapture.Builder().build()
        val viewPort = ViewPort.Builder(Rational(1, 1), Surface.ROTATION_0).build()
        val croppedSession =
            SessionConfig.Builder(listOf(preview, imageCapture))
                .setViewPort(viewPort)
                .setColorSpace(ColorSpace.DISPLAY_P3)
                .build()
        assumeTrue(cameraInfo.isSessionConfigSupported(croppedSession))
        instrumentation.runOnMainSync {
            cameraProvider.bindToLifecycle(lifecycleOwner, cameraSelector, croppedSession)
        }

        val imageProxy = takePictureInMemory(imageCapture)
        try {
            assertThat(imageProxy.imageInfo.colorSpace).isEqualTo(ColorSpace.DISPLAY_P3)
            val inMemoryBitmap = imageProxy.toBitmap()
            try {
                assertThat(inMemoryBitmap.colorSpace).isEqualTo(expectedP3)
            } finally {
                inMemoryBitmap.recycle()
            }
        } finally {
            imageProxy.close()
        }

        val croppedFile = temporaryFolder.newFile("cropped_p3.jpg")
        takePictureToFile(imageCapture, croppedFile)
        val croppedBitmap = checkNotNull(BitmapFactory.decodeFile(croppedFile.absolutePath))
        try {
            assertThat(croppedBitmap.colorSpace).isEqualTo(expectedP3)
        } finally {
            croppedBitmap.recycle()
        }
    }

    @Test
    fun captureUltraHdrJpegToFile_withDisplayP3_preservesColorSpaceAndGainmap() = runBlocking {
        assumeDisplayP3Supported()
        val capabilities = ImageCapture.getImageCaptureCapabilities(cameraInfo)
        assumeTrue(
            "Camera does not support OUTPUT_FORMAT_JPEG_ULTRA_HDR",
            capabilities.supportedOutputFormats.contains(ImageCapture.OUTPUT_FORMAT_JPEG_ULTRA_HDR),
        )
        val ultraHdrPreview = createAutoDrainingPreview()
        val ultraHdrCapture =
            ImageCapture.Builder()
                .setOutputFormat(ImageCapture.OUTPUT_FORMAT_JPEG_ULTRA_HDR)
                .build()
        val ultraHdrSession =
            SessionConfig.Builder(listOf(ultraHdrPreview, ultraHdrCapture))
                .setColorSpace(ColorSpace.DISPLAY_P3)
                .build()
        assumeTrue(
            "Camera does not support UltraHDR with Display P3",
            cameraInfo.isSessionConfigSupported(ultraHdrSession),
        )

        val expectedP3 =
            android.graphics.ColorSpace.get(android.graphics.ColorSpace.Named.DISPLAY_P3)
        instrumentation.runOnMainSync {
            cameraProvider.bindToLifecycle(lifecycleOwner, cameraSelector, ultraHdrSession)
        }
        val ultraHdrFile = temporaryFolder.newFile("ultrahdr_p3.jpg")
        takePictureToFile(ultraHdrCapture, ultraHdrFile)
        val ultraHdrBitmap = checkNotNull(BitmapFactory.decodeFile(ultraHdrFile.absolutePath))
        try {
            assertThat(ultraHdrBitmap.colorSpace).isEqualTo(expectedP3)
        } finally {
            ultraHdrBitmap.recycle()
        }
        UltraHdrImageVerification.assertImageFileIsUltraHdr(ultraHdrFile.absolutePath)
    }

    @Test
    fun imageAnalysisYuvAndRgba_withDisplayP3_tagsFramesAndBitmaps() = runBlocking {
        assumeDisplayP3Supported()
        val expectedP3 =
            android.graphics.ColorSpace.get(android.graphics.ColorSpace.Named.DISPLAY_P3)
        var testedCount = 0

        for ((outputFormat, expectedImageFormat) in
            listOf(
                ImageAnalysis.OUTPUT_IMAGE_FORMAT_YUV_420_888 to ImageFormat.YUV_420_888,
                ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888 to PixelFormat.RGBA_8888,
            )) {
            val previewRequestColorSpace = AtomicReference<ColorSpace>()
            val previewLatch = CountDownLatch(1)
            val autoDrainingProvider =
                SurfaceTextureProvider.createAutoDrainingSurfaceTextureProvider {
                    previewLatch.countDown()
                }
            val preview =
                Preview.Builder().build().apply {
                    instrumentation.runOnMainSync {
                        setSurfaceProvider { request ->
                            previewRequestColorSpace.set(request.colorSpace)
                            autoDrainingProvider.onSurfaceRequested(request)
                        }
                    }
                }
            val frameDeferred = CompletableDeferred<AnalyzedFrame>()
            val analysis =
                ImageAnalysis.Builder().setOutputImageFormat(outputFormat).build().apply {
                    setAnalyzer(CameraXExecutors.highPriorityExecutor()) { image ->
                        try {
                            if (!frameDeferred.isCompleted) {
                                val bitmap = image.toBitmap()
                                val bmpColorSpace =
                                    try {
                                        bitmap.colorSpace
                                    } finally {
                                        bitmap.recycle()
                                    }
                                frameDeferred.complete(
                                    AnalyzedFrame(
                                        image.format,
                                        image.imageInfo.colorSpace,
                                        bmpColorSpace,
                                    )
                                )
                            }
                        } finally {
                            image.close()
                        }
                    }
                }
            val sessionConfig =
                SessionConfig.Builder(listOf(preview, analysis))
                    .setColorSpace(ColorSpace.DISPLAY_P3)
                    .build()
            if (!cameraInfo.isSessionConfigSupported(sessionConfig)) {
                analysis.clearAnalyzer()
                continue
            }
            testedCount++
            try {
                instrumentation.runOnMainSync {
                    cameraProvider.bindToLifecycle(lifecycleOwner, cameraSelector, sessionConfig)
                }

                assertThat(previewLatch.await(10, TimeUnit.SECONDS)).isTrue()
                assertThat(previewRequestColorSpace.get()).isEqualTo(ColorSpace.DISPLAY_P3)

                val frame = checkNotNull(withTimeoutOrNull(10_000) { frameDeferred.await() })
                assertThat(frame.format).isEqualTo(expectedImageFormat)
                assertThat(frame.colorSpace).isEqualTo(ColorSpace.DISPLAY_P3)
                assertThat(frame.bitmapColorSpace).isEqualTo(expectedP3)
            } finally {
                analysis.clearAnalyzer()
                instrumentation.runOnMainSync { cameraProvider.unbindAll() }
            }
        }
        assumeTrue(
            "Neither YUV nor RGBA ImageAnalysis with Display P3 is supported",
            testedCount > 0,
        )
        assertThat(testedCount).isEqualTo(2)
    }

    @Test
    fun previewView_withDisplayP3_preservesDisplayP3Bitmap() {
        assumeDisplayP3Supported()
        val expectedP3 =
            android.graphics.ColorSpace.get(android.graphics.ColorSpace.Named.DISPLAY_P3)

        val launchIntent =
            Intent(Intent.ACTION_MAIN).apply {
                setClassName(context.packageName, EmptyActivity::class.java.name)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        ActivityScenario.launch<EmptyActivity>(launchIntent).use { scenario ->
            try {
                lateinit var previewView: PreviewView
                val streamingLatch = CountDownLatch(1)
                scenario.onActivity { activity ->
                    previewView =
                        PreviewView(activity).apply {
                            implementationMode = PreviewView.ImplementationMode.PERFORMANCE
                            layoutParams = FrameLayout.LayoutParams(640, 480)
                        }
                    activity.setContentView(previewView)
                    previewView.previewStreamState.observe(activity) { state ->
                        if (state == PreviewView.StreamState.STREAMING) {
                            streamingLatch.countDown()
                        }
                    }
                }

                val preview =
                    Preview.Builder().build().also {
                        instrumentation.runOnMainSync {
                            it.surfaceProvider = previewView.surfaceProvider
                        }
                    }
                val sessionConfig =
                    SessionConfig.Builder(listOf(preview))
                        .setColorSpace(ColorSpace.DISPLAY_P3)
                        .build()
                assertThat(cameraInfo.isSessionConfigSupported(sessionConfig)).isTrue()

                lateinit var boundCameraInfo: CameraInfoInternal
                instrumentation.runOnMainSync {
                    val camera =
                        cameraProvider.bindToLifecycle(
                            lifecycleOwner,
                            cameraSelector,
                            sessionConfig,
                        )
                    boundCameraInfo = camera.cameraInfo as CameraInfoInternal
                }

                assertThat(streamingLatch.await(10, TimeUnit.SECONDS)).isTrue()
                // STREAMING can fire before the first frame renders in PERFORMANCE mode.
                instrumentation.waitForIdleSync()
                waitForNextFrames(boundCameraInfo, frameCount = 10)
                var previewBitmap: Bitmap? = null
                instrumentation.runOnMainSync { previewBitmap = previewView.bitmap }
                val nonNullPreviewBitmap = requireNotNull(previewBitmap)
                try {
                    assertThat(nonNullPreviewBitmap.colorSpace).isEqualTo(expectedP3)
                    assertThat(hasContent(nonNullPreviewBitmap)).isTrue()
                } finally {
                    nonNullPreviewBitmap.recycle()
                }
            } finally {
                instrumentation.runOnMainSync { cameraProvider.unbindAll() }
            }
        }
    }

    private fun shutdownCameraProvider() {
        if (!isCameraProviderConfigured) {
            return
        }
        isCameraProviderConfigured = false
        if (::cameraProvider.isInitialized) {
            try {
                instrumentation.runOnMainSync { cameraProvider.unbindAll() }
            } finally {
                cameraProvider.shutdownAsync().get(10, TimeUnit.SECONDS)
            }
        } else {
            ProcessCameraProvider.shutdown().get(10, TimeUnit.SECONDS)
        }
    }

    private fun waitForNextFrames(cameraInfo: CameraInfoInternal, frameCount: Int) {
        val latch = CountDownLatch(frameCount)
        val callback =
            object : CameraCaptureCallback() {
                override fun onCaptureCompleted(
                    captureConfigId: Int,
                    result: CameraCaptureResult,
                ) {
                    latch.countDown()
                }
            }
        cameraInfo.addSessionCaptureCallback(CameraXExecutors.directExecutor(), callback)
        try {
            assertThat(latch.await(10, TimeUnit.SECONDS)).isTrue()
        } finally {
            cameraInfo.removeSessionCaptureCallback(callback)
        }
    }

    /**
     * Returns whether the center of the bitmap has rendered opaque pixels, i.e. is not an empty
     * transparent bitmap from a failed `PixelCopy` or unrendered region.
     */
    private fun hasContent(bitmap: Bitmap): Boolean {
        val width = bitmap.width / 2
        val height = bitmap.height / 2
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, width / 2, height / 2, width, height)
        return pixels.isNotEmpty() && pixels.all { Color.alpha(it) == 0xFF }
    }

    private fun assumeDisplayP3Supported() {
        assumeTrue(
            "Camera does not support ColorSpace.DISPLAY_P3 for SDR",
            cameraInfo.getSupportedColorSpaces(DynamicRange.SDR).contains(ColorSpace.DISPLAY_P3),
        )
    }

    private fun createAutoDrainingPreview(): Preview =
        Preview.Builder().build().also { preview ->
            instrumentation.runOnMainSync {
                preview.setSurfaceProvider(
                    SurfaceTextureProvider.createAutoDrainingSurfaceTextureProvider()
                )
            }
        }

    private suspend fun captureSingleJpegFile(colorSpace: ColorSpace, outputFile: File) {
        val preview = createAutoDrainingPreview()
        val imageCapture = ImageCapture.Builder().build()
        val sessionConfig =
            SessionConfig.Builder(listOf(preview, imageCapture)).setColorSpace(colorSpace).build()
        assumeTrue(cameraInfo.isSessionConfigSupported(sessionConfig))
        instrumentation.runOnMainSync {
            cameraProvider.bindToLifecycle(lifecycleOwner, cameraSelector, sessionConfig)
        }
        takePictureToFile(imageCapture, outputFile)
        instrumentation.runOnMainSync { cameraProvider.unbindAll() }
    }

    private suspend fun takePictureToFile(imageCapture: ImageCapture, outputFile: File) {
        val deferred = CompletableDeferred<ImageCapture.OutputFileResults>()
        imageCapture.takePicture(
            ImageCapture.OutputFileOptions.Builder(outputFile).build(),
            mainExecutor,
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                    deferred.complete(outputFileResults)
                }

                override fun onError(exception: ImageCaptureException) {
                    deferred.completeExceptionally(exception)
                }
            },
        )
        checkNotNull(withTimeoutOrNull(15_000) { deferred.await() }) {
            "Timed out waiting for ImageCapture file save"
        }
    }

    private suspend fun takePictureInMemory(imageCapture: ImageCapture): ImageProxy {
        val deferred = CompletableDeferred<ImageProxy>()
        imageCapture.takePicture(
            mainExecutor,
            object : ImageCapture.OnImageCapturedCallback() {
                override fun onCaptureSuccess(image: ImageProxy) {
                    if (!deferred.complete(image)) {
                        image.close()
                    }
                }

                override fun onError(exception: ImageCaptureException) {
                    deferred.completeExceptionally(exception)
                }
            },
        )
        val result = withTimeoutOrNull(15_000) { deferred.await() }
        if (result == null) {
            deferred.cancel()
            if (deferred.isCompleted && !deferred.isCancelled) {
                deferred.await().close()
            }
            throw IllegalStateException("Timed out waiting for in-memory ImageCapture")
        }
        return result
    }
}
