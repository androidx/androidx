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

package androidx.camera.core.imagecapture

import android.graphics.ImageFormat.JPEG
import android.graphics.ImageFormat.RAW_SENSOR
import android.graphics.ImageFormat.YUV_420_888
import android.graphics.Matrix
import android.os.Looper.getMainLooper
import android.util.Pair
import android.util.Size
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.ImageReaderProxyProvider
import androidx.camera.core.MetadataImageReader
import androidx.camera.core.imagecapture.Utils.CROP_RECT
import androidx.camera.core.imagecapture.Utils.createCameraCaptureResultImageInfo
import androidx.camera.core.imagecapture.Utils.createCaptureBundle
import androidx.camera.core.impl.CameraCaptureMetaData
import androidx.camera.core.impl.ImageInputConfig
import androidx.camera.core.impl.TagBundle
import androidx.camera.core.impl.utils.executor.CameraXExecutors.directExecutor
import androidx.camera.core.impl.utils.executor.CameraXExecutors.mainThreadExecutor
import androidx.camera.core.impl.utils.futures.Futures
import androidx.camera.core.internal.CameraCaptureResultImageInfo
import androidx.camera.testing.fakes.FakeCameraCaptureResult
import androidx.camera.testing.impl.fakes.FakeImageProxy
import androidx.camera.testing.impl.fakes.FakeImageReaderProxy
import androidx.concurrent.futures.CallbackToFutureAdapter
import com.google.common.truth.Truth.assertThat
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.internal.DoNotInstrument

/** Unit tests for [CaptureNode]. */
@RunWith(RobolectricTestRunner::class)
@DoNotInstrument
@Config(sdk = [Config.ALL_SDKS])
class CaptureNodeTest {

    private val imagePropagated = mutableListOf<ImageProxy>()

    private lateinit var captureNodeIn: CaptureNode.In
    private lateinit var captureNodeOut: ProcessingNode.In

    private val captureNode = CaptureNode()

    @Before
    fun setUp() {
        captureNodeIn = CaptureNode.In.of(Size(10, 10), JPEG, listOf(JPEG), false, null)
        captureNodeOut = captureNode.transform(captureNodeIn)
        captureNodeOut.edge.setListener { imagePropagated.add(it.imageProxy) }
    }

    @After
    fun tearDown() {
        captureNode.release()

        // Process any pending looper updates to prevent leaks
        shadowOf(getMainLooper()).idle()
    }

    @Test
    fun isNotSimultaneousCapture_createOneImageReaders() {
        // Arrange: enable isSimultaneousCaptureEnabled in CaptureNode.In
        val input = CaptureNode.In.of(Size(10, 10), RAW_SENSOR, listOf(RAW_SENSOR), false, null)

        // Act: transform.
        val node = CaptureNode()
        val output = node.transform(input)

        // Assert
        assertThat(output.outputFormats.size).isEqualTo(1)
        assertThat(output.outputFormats[0]).isEqualTo(RAW_SENSOR)
        assertThat(input.surface).isNotNull()
        assertThat(input.cameraCaptureCallback).isNotNull()
        assertThat(input.secondarySurface).isNull()
        assertThat(input.secondaryCameraCaptureCallback).isNull()
    }

    @Test
    fun isSimultaneousCapture_createTwoImageReaders() {
        // Arrange: enable isSimultaneousCaptureEnabled in CaptureNode.In
        val input =
            CaptureNode.In.of(Size(10, 10), RAW_SENSOR, listOf(RAW_SENSOR, JPEG), false, null)

        // Act: transform.
        val node = CaptureNode()
        val output = node.transform(input)

        // Assert
        assertThat(output.outputFormats.size).isEqualTo(2)
        assertThat(input.surface).isNotNull()
        assertThat(input.surface.prescribedStreamFormat).isEqualTo(RAW_SENSOR)
        assertThat(input.cameraCaptureCallback).isNotNull()
        assertThat(input.secondarySurface).isNotNull()
        assertThat(input.secondarySurface!!.prescribedStreamFormat).isEqualTo(JPEG)
        assertThat(input.secondaryCameraCaptureCallback).isNotNull()
    }

    @Test
    fun hasImageReaderProxyProvider_useTheProvidedImageReader() {
        // Arrange: create a fake ImageReaderProxyProvider.
        val imageReader = FakeImageReaderProxy(CaptureNode.MAX_IMAGES)
        val imageReaderProvider = ImageReaderProxyProvider { _, _, _, _, _ -> imageReader }
        val input = CaptureNode.In.of(Size(10, 10), JPEG, listOf(JPEG), false, imageReaderProvider)
        // Act: transform.
        val node = CaptureNode()
        node.transform(input)
        // Assert: ImageReaderProxyProvider is used.
        assertThat(input.surface.surface.get()).isEqualTo(imageReader.surface)
        node.release()
    }

    @Test
    fun release_imageReaderNotClosedUntilTermination() {
        // Arrange: increment the DeferrableSurface's use count to prevent it from being terminated.
        captureNode.inputEdge.surface.incrementUseCount()
        // Act: release.
        captureNode.release()
        shadowOf(getMainLooper()).idle()
        // Assert: ImageReader is not closed.
        assertThat(captureNode.mSafeCloseImageReaderProxy!!.isClosed).isFalse()

        // Act: decrease the use count. Now the DeferrableSurface will terminate.
        captureNode.inputEdge.surface.decrementUseCount()
        shadowOf(getMainLooper()).idle()
        // Assert: ImageReader is closed.
        assertThat(captureNode.mSafeCloseImageReaderProxy!!.isClosed).isTrue()
    }

    @Test
    fun release_simultaneousCapture_imageReadersNotClosedUntilTermination() {
        val input =
            CaptureNode.In.of(Size(10, 10), RAW_SENSOR, listOf(RAW_SENSOR, JPEG), false, null)
        val node = CaptureNode()
        node.transform(input)

        // Arrange: increment use count on both primary and secondary surfaces
        input.surface.incrementUseCount()
        input.secondarySurface!!.incrementUseCount()

        // Act: release node
        node.release()
        shadowOf(getMainLooper()).idle()

        // Assert: both ImageReaders remain open
        assertThat(node.mSafeCloseImageReaderProxy!!.isClosed).isFalse()
        assertThat(node.mSecondarySafeCloseImageReaderProxy!!.isClosed).isFalse()

        // Act: decrement primary surface use count
        input.surface.decrementUseCount()
        shadowOf(getMainLooper()).idle()
        // Assert: primary closed, secondary still open
        assertThat(node.mSafeCloseImageReaderProxy!!.isClosed).isTrue()
        assertThat(node.mSecondarySafeCloseImageReaderProxy!!.isClosed).isFalse()

        // Act: decrement secondary surface use count
        input.secondarySurface!!.decrementUseCount()
        shadowOf(getMainLooper()).idle()
        // Assert: both closed
        assertThat(node.mSecondarySafeCloseImageReaderProxy!!.isClosed).isTrue()
    }

    @Test
    fun transform_verifyInputSurface() {
        assertThat(captureNodeIn.surface.surface.get())
            .isEqualTo(captureNode.mSafeCloseImageReaderProxy!!.surface)
    }

    @Test
    fun requestAborted_imageArrivesBeforeNextRequestAvailable() {
        // Arrange: Configure the CaptureNode with isVirtualCamera = true and FakeImageReaderProxy
        // create 2 requests: A and B and prepare TagBundles.
        val captureNode = CaptureNode()
        val imageReaderProxy = FakeImageReaderProxy(2)
        captureNodeIn =
            CaptureNode.In.of(
                Size(10, 10),
                JPEG,
                listOf(JPEG),
                /* isVirtualCamera */ true,
                { _, _, _, _, _ -> imageReaderProxy },
            )
        captureNodeOut = captureNode.transform(captureNodeIn)
        captureNodeOut.edge.setListener { imagePropagated.add(it.imageProxy) }

        // Create request A
        val captureBundleA = createCaptureBundle(intArrayOf(1))
        val callbackA = FakeTakePictureCallback()
        var captureFutureCompleterA: CallbackToFutureAdapter.Completer<Void>? = null
        val captureFuture1 = CallbackToFutureAdapter.getFuture {
            captureFutureCompleterA = it
            "test"
        }
        val requestA = FakeProcessingRequest(captureBundleA, callbackA, captureFuture1)
        val tagBundleKeyA = captureBundleA.hashCode().toString()
        val tagBundleA = TagBundle.create(Pair(tagBundleKeyA, /* stage id */ 1))

        // Create request B
        val captureBundleB = createCaptureBundle(intArrayOf(2))
        val callbackB = FakeTakePictureCallback()
        val requestB =
            FakeProcessingRequest(captureBundleB, callbackB, Futures.immediateFuture(null))
        val tagBundleKeyB = captureBundleB.hashCode().toString()
        val tagBundleB = TagBundle.create(Pair(tagBundleKeyB, /* stage id */ 2))

        // Act: send request A and abort it
        captureNodeIn.requestEdge.accept(requestA)
        captureFutureCompleterA!!.setException(
            ImageCaptureException(ImageCapture.ERROR_CAMERA_CLOSED, "aborted", null)
        )

        // Image from requestA arrives before sending request B
        val imageA = imageReaderProxy.triggerImageAvailableSync(tagBundleA)
        // send request B
        captureNodeIn.requestEdge.accept(requestB)
        // Image from requestB arrives
        val imageB = imageReaderProxy.triggerImageAvailableSync(tagBundleB)

        // Assert: onImageCaptured is not invoked on requestA and its image should be closed.
        assertThat(callbackA.onImageCapturedCalled).isFalse()
        assertThat(imageA.isClosed).isTrue()

        // Assert: onImageCaptured is invoked on requestB and its image is propagated.
        assertThat(callbackB.onImageCapturedCalled).isTrue()
        assertThat(imageB.isClosed).isFalse()
        assertThat(imagePropagated.size).isEqualTo(1)
        assertThat(imagePropagated.get(0).imageInfo.tagBundle.getTag(tagBundleKeyB)).isEqualTo(2)
    }

    @Test
    fun requestNoProgressSent_ensureProgress100IsNotInvoked() {
        // Arrange: Configure the CaptureNode and submit fake request.
        val captureNode = CaptureNode()
        val imageReaderProxy = FakeImageReaderProxy(2)
        captureNodeIn =
            CaptureNode.In.of(
                Size(10, 10),
                JPEG,
                listOf(JPEG),
                /* isVirtualCamera */ true,
                { _, _, _, _, _ -> imageReaderProxy },
            )
        captureNodeOut = captureNode.transform(captureNodeIn)
        captureNodeOut.edge.setListener { imagePropagated.add(it.imageProxy) }

        // Create request
        val captureBundle = createCaptureBundle(intArrayOf(1))
        val takePictureCallback = FakeTakePictureCallback()
        val request = FakeProcessingRequest(captureBundle, takePictureCallback)
        val tagBundle =
            TagBundle.create(Pair(captureBundle.hashCode().toString(), /* stage id */ 1))

        captureNodeIn.requestEdge.accept(request)
        imageReaderProxy.triggerImageAvailableSync(tagBundle)
        shadowOf(getMainLooper()).idle()

        // Assert: captureProcessProgress is not invoked.
        assertThat(takePictureCallback.captureProcessProgressList).isEmpty()
    }

    // TODO(b/371138487): re-enable this test method once we fix the flaky issue.
    // @Test
    fun requestSentNon100Progress_progress100isInvoked() {
        // Arrange: Configure the CaptureNode and submit fake request.
        val captureNode = CaptureNode()
        val imageReaderProxy = FakeImageReaderProxy(2)
        captureNodeIn =
            CaptureNode.In.of(
                Size(10, 10),
                JPEG,
                listOf(JPEG),
                /* isVirtualCamera */ true,
                { _, _, _, _, _ -> imageReaderProxy },
            )
        captureNodeOut = captureNode.transform(captureNodeIn)
        captureNodeOut.edge.setListener { imagePropagated.add(it.imageProxy) }

        // Create request
        val captureBundle = createCaptureBundle(intArrayOf(1))
        val takePictureCallback = FakeTakePictureCallback()
        val request = FakeProcessingRequest(captureBundle, takePictureCallback)
        val tagBundle =
            TagBundle.create(Pair(captureBundle.hashCode().toString(), /* stage id */ 1))

        captureNodeIn.requestEdge.accept(request)
        // Act: notify onCaptureProcessProgressed that is not 100 after request starts.
        captureNodeIn.cameraCaptureCallback.onCaptureProcessProgressed(1, 50)
        captureNodeIn.cameraCaptureCallback.onCaptureProcessProgressed(1, 90)
        shadowOf(getMainLooper()).idle()

        imageReaderProxy.triggerImageAvailableSync(tagBundle)
        shadowOf(getMainLooper()).idle()

        // Assert: captureProcessProgress 100 is also invoked.
        assertThat(takePictureCallback.captureProcessProgressList).containsExactly(50, 90, 100)
    }

    // TODO(b/371138487): re-enable this test method once we fix the flaky issue.
    // @Test
    fun requestSent100Progress_ensureNoDuplicate() {
        // Arrange: Configure the CaptureNode and submit fake request.
        val captureNode = CaptureNode()
        val imageReaderProxy = FakeImageReaderProxy(2)
        captureNodeIn =
            CaptureNode.In.of(
                Size(10, 10),
                JPEG,
                listOf(JPEG),
                /* isVirtualCamera */ true,
                { _, _, _, _, _ -> imageReaderProxy },
            )
        captureNodeOut = captureNode.transform(captureNodeIn)
        captureNodeOut.edge.setListener { imagePropagated.add(it.imageProxy) }

        // Create request
        val captureBundle = createCaptureBundle(intArrayOf(1))
        val takePictureCallback = FakeTakePictureCallback()
        val request = FakeProcessingRequest(captureBundle, takePictureCallback)
        val tagBundle =
            TagBundle.create(Pair(captureBundle.hashCode().toString(), /* stage id */ 1))

        captureNodeIn.requestEdge.accept(request)
        // Act: notify onCaptureProcessProgressed that is not 100 after request starts.
        captureNodeIn.cameraCaptureCallback.onCaptureProcessProgressed(1, 100)

        imageReaderProxy.triggerImageAvailableSync(tagBundle)
        shadowOf(getMainLooper()).idle()

        // Assert: captureProcessProgress 100 is only sent once.
        assertThat(takePictureCallback.captureProcessProgressList).containsExactly(100)
    }

    private fun FakeImageReaderProxy.triggerImageAvailableSync(
        tagBundle: TagBundle
    ): FakeImageProxy {
        val image = triggerImageAvailable(tagBundle, 100L)
        shadowOf(getMainLooper()).idle()
        return image
    }

    @Test
    fun transformWithPostviewSizeAndYuv() {
        // Arrange: set the postview settings to the CaptureNode.In
        val postviewSettings = PostviewSettings.create(Size(640, 480), YUV_420_888)

        val input =
            CaptureNode.In.of(Size(10, 10), JPEG, listOf(JPEG), false, null, postviewSettings)

        // Act: transform.
        val node = CaptureNode()
        node.transform(input)

        // Assert: postview surface is created
        assertThat(input.postviewSurface).isNotNull()
        assertThat(input.postviewSurface!!.prescribedSize).isEqualTo(postviewSettings.resolution)
        assertThat(input.postviewSurface!!.prescribedStreamFormat).isEqualTo(YUV_420_888)
        node.release()
    }

    @Test
    fun transformWithPostviewSizeAndJpeg() {
        // Arrange: set the postview settings to the CaptureNode.In
        val postviewSettings = PostviewSettings.create(Size(640, 480), JPEG)

        val input =
            CaptureNode.In.of(Size(10, 10), JPEG, listOf(JPEG), false, null, postviewSettings)

        // Act: transform.
        val node = CaptureNode()
        node.transform(input)

        // Assert: postview surface is created
        assertThat(input.postviewSurface).isNotNull()
        assertThat(input.postviewSurface!!.prescribedSize).isEqualTo(postviewSettings.resolution)
        assertThat(input.postviewSurface!!.prescribedStreamFormat).isEqualTo(JPEG)
        node.release()
    }

    @Test
    fun imagePropagated_trackedBySafeCloseImageReaderProxy() {
        val captureNode = CaptureNode()
        val imageReaderProxy = FakeImageReaderProxy(2)
        captureNodeIn =
            CaptureNode.In.of(
                Size(10, 10),
                JPEG,
                listOf(JPEG),
                /* isVirtualCamera */ true,
                { _, _, _, _, _ -> imageReaderProxy },
            )
        captureNodeOut = captureNode.transform(captureNodeIn)
        captureNodeOut.edge.setListener { imagePropagated.add(it.imageProxy) }

        val captureBundle = createCaptureBundle(intArrayOf(1))
        val takePictureCallback = FakeTakePictureCallback()
        val request =
            FakeProcessingRequest(captureBundle, takePictureCallback, Futures.immediateFuture(null))
        val tagBundle =
            TagBundle.create(Pair(captureBundle.hashCode().toString(), /* stage id */ 1))

        assertThat(captureNode.capacity).isEqualTo(2)

        captureNodeIn.requestEdge.accept(request)
        imageReaderProxy.triggerImageAvailableSync(tagBundle)

        // While the propagated ImageProxy is still open, capacity decreases by 1
        assertThat(imagePropagated).hasSize(1)
        assertThat(captureNode.capacity).isEqualTo(1)

        // Releasing CaptureNode defers closing the underlying ImageReader until the image is closed
        captureNode.release()
        shadowOf(getMainLooper()).idle()
        assertThat(imageReaderProxy.isClosed).isFalse()

        // Closing the propagated ImageProxy restores capacity and closes the underlying ImageReader
        imagePropagated[0].close()
        assertThat(captureNode.capacity).isEqualTo(2)
        assertThat(imageReaderProxy.isClosed).isTrue()
    }

    @Test
    fun displayP3CaptureNode_tagsJpegAndPostview_skipsRaw() {
        val captureBundle = createCaptureBundle(intArrayOf(1))
        val tagBundle = TagBundle.create(Pair(captureBundle.hashCode().toString(), 1))

        // 1. JPEG + postview with DISPLAY_P3 tags both the captured image and postview image.
        val jpegNode = CaptureNode()
        val jpegReader = FakeImageReaderProxy(2)
        val postviewReader = FakeImageReaderProxy(2)
        var jpegReaderAssigned = false
        val jpegInput =
            CaptureNode.In.of(
                Size(10, 10),
                JPEG,
                listOf(JPEG),
                /* isVirtualCamera= */ true,
                { _, _, _, _, _ ->
                    if (!jpegReaderAssigned) {
                        jpegReaderAssigned = true
                        jpegReader
                    } else {
                        postviewReader
                    }
                },
                PostviewSettings.create(Size(10, 10), JPEG),
                androidx.camera.core.ColorSpace.DISPLAY_P3,
            )
        val jpegOutput = jpegNode.transform(jpegInput)
        val jpegCaptured = mutableListOf<ImageProxy>()
        val postviewImages = mutableListOf<ImageProxy>()
        jpegOutput.edge.setListener { jpegCaptured.add(it.imageProxy) }
        jpegOutput.postviewEdge.setListener { postviewImages.add(it.imageProxy) }

        try {
            assertThat(jpegOutput.colorSpace).isEqualTo(androidx.camera.core.ColorSpace.DISPLAY_P3)
            val request =
                FakeProcessingRequest(
                    captureBundle,
                    FakeTakePictureCallback(),
                    Futures.immediateFuture(null),
                )
            jpegInput.requestEdge.accept(request)
            postviewReader.triggerImageAvailableSync(tagBundle)
            jpegReader.triggerImageAvailableSync(tagBundle)

            assertThat(jpegCaptured).hasSize(1)
            assertThat(jpegCaptured[0].imageInfo.colorSpace)
                .isEqualTo(androidx.camera.core.ColorSpace.DISPLAY_P3)
            assertThat(postviewImages).hasSize(1)
            assertThat(postviewImages[0].imageInfo.colorSpace)
                .isEqualTo(androidx.camera.core.ColorSpace.DISPLAY_P3)
        } finally {
            jpegCaptured.forEach { it.close() }
            postviewImages.forEach { it.close() }
            jpegNode.release()
            shadowOf(getMainLooper()).idle()
        }

        // 2. RAW_SENSOR with DISPLAY_P3 keeps ColorSpace.UNSPECIFIED (skips RAW tagging).
        val rawNode = CaptureNode()
        val rawReader = FakeImageReaderProxy(2)
        val rawInput =
            CaptureNode.In.of(
                Size(10, 10),
                RAW_SENSOR,
                listOf(RAW_SENSOR),
                /* isVirtualCamera= */ true,
                { _, _, _, _, _ -> rawReader },
                null,
                androidx.camera.core.ColorSpace.DISPLAY_P3,
            )
        val rawOutput = rawNode.transform(rawInput)
        val rawCaptured = mutableListOf<ImageProxy>()
        rawOutput.edge.setListener { rawCaptured.add(it.imageProxy) }

        try {
            val request =
                FakeProcessingRequest(
                    captureBundle,
                    FakeTakePictureCallback(),
                    Futures.immediateFuture(null),
                )
            rawInput.requestEdge.accept(request)
            rawReader.triggerImageAvailableSync(tagBundle)

            assertThat(rawCaptured).hasSize(1)
            assertThat(rawCaptured[0].imageInfo.colorSpace)
                .isEqualTo(androidx.camera.core.ColorSpace.UNSPECIFIED)
        } finally {
            rawCaptured.forEach { it.close() }
            rawNode.release()
            shadowOf(getMainLooper()).idle()
        }
    }

    @Test
    fun displayP3CaptureNode_realCamera_configuresMetadataImageReadersAndSkipsRaw() {
        // (a) Single-stream JPEG with DISPLAY_P3 configures MetadataImageReader and output.
        val jpegNode = CaptureNode()
        val jpegInput =
            CaptureNode.In.of(
                Size(10, 10),
                JPEG,
                listOf(JPEG),
                /* isVirtualCamera= */ false,
                /* imageReaderProxyProvider= */ null,
                null,
                androidx.camera.core.ColorSpace.DISPLAY_P3,
            )
        try {
            val jpegOutput = jpegNode.transform(jpegInput)
            val jpegReader =
                jpegNode.safeCloseImageReaderProxy.imageReaderProxy as MetadataImageReader
            assertThat(jpegReader.colorSpace).isEqualTo(androidx.camera.core.ColorSpace.DISPLAY_P3)
            assertThat(jpegOutput.colorSpace).isEqualTo(androidx.camera.core.ColorSpace.DISPLAY_P3)
        } finally {
            jpegNode.release()
            shadowOf(getMainLooper()).idle()
        }

        // (b) Single-stream RAW_SENSOR keeps MetadataImageReader color space UNSPECIFIED.
        val rawNode = CaptureNode()
        val rawInput =
            CaptureNode.In.of(
                Size(10, 10),
                RAW_SENSOR,
                listOf(RAW_SENSOR),
                /* isVirtualCamera= */ false,
                /* imageReaderProxyProvider= */ null,
                null,
                androidx.camera.core.ColorSpace.DISPLAY_P3,
            )
        try {
            rawNode.transform(rawInput)
            val rawReader =
                rawNode.safeCloseImageReaderProxy.imageReaderProxy as MetadataImageReader
            assertThat(rawReader.colorSpace).isEqualTo(androidx.camera.core.ColorSpace.UNSPECIFIED)
        } finally {
            rawNode.release()
            shadowOf(getMainLooper()).idle()
        }

        // (c) Simultaneous RAW_SENSOR + JPEG keeps primary UNSPECIFIED and tags secondary P3.
        val simultaneousNode = CaptureNode()
        val simultaneousInput =
            CaptureNode.In.of(
                Size(10, 10),
                RAW_SENSOR,
                listOf(RAW_SENSOR, JPEG),
                /* isVirtualCamera= */ false,
                /* imageReaderProxyProvider= */ null,
                null,
                androidx.camera.core.ColorSpace.DISPLAY_P3,
            )
        try {
            simultaneousNode.transform(simultaneousInput)
            val primaryReader =
                simultaneousNode.safeCloseImageReaderProxy.imageReaderProxy as MetadataImageReader
            val secondaryReader =
                requireNotNull(simultaneousNode.mSecondarySafeCloseImageReaderProxy)
                    .imageReaderProxy as MetadataImageReader
            assertThat(primaryReader.colorSpace)
                .isEqualTo(androidx.camera.core.ColorSpace.UNSPECIFIED)
            assertThat(secondaryReader.colorSpace)
                .isEqualTo(androidx.camera.core.ColorSpace.DISPLAY_P3)
        } finally {
            simultaneousNode.release()
            shadowOf(getMainLooper()).idle()
        }
    }

    @Test
    fun onCaptureBufferLost_clearsCurrentRequestAndNotifiesCallback() {
        val captureBundle = createCaptureBundle(intArrayOf(1))
        val takePictureRequest = FakeTakePictureRequest(FakeTakePictureRequest.Type.IN_MEMORY)
        val requestWithCallback = RequestWithCallback(takePictureRequest, FakeRetryControl())
        val request =
            ProcessingRequest(
                captureBundle,
                takePictureRequest,
                requestWithCallback,
                requestWithCallback.captureFuture,
            )
        captureNodeIn.requestEdge.accept(request)

        captureNodeIn.cameraCaptureCallback.onCaptureBufferLost(request.requestId)
        shadowOf(getMainLooper()).idle()

        assertThat(captureNode.mCurrentRequest).isNull()
        assertThat(takePictureRequest.exceptionReceived?.imageCaptureError)
            .isEqualTo(ImageCapture.ERROR_CAPTURE_FAILED)
    }

    @Test
    fun simultaneousCapture_firstImageArrivedThenDoubleBufferLost_notifiesCallbackOnce() {
        val node = CaptureNode()
        val input =
            CaptureNode.In.of(Size(10, 10), RAW_SENSOR, listOf(RAW_SENSOR, JPEG), false, null)
        val output = node.transform(input)
        val propagated = mutableListOf<ImageProxy>()
        output.edge.setListener { propagated.add(it.imageProxy) }
        try {
            val captureBundle = createCaptureBundle(intArrayOf(1))
            val errors = mutableListOf<ImageCaptureException>()
            val takePictureRequest =
                TakePictureRequest.of(
                    mainThreadExecutor(),
                    object : ImageCapture.OnImageCapturedCallback() {
                        override fun onError(exception: ImageCaptureException) {
                            errors.add(exception)
                        }
                    },
                    /* onDiskCallback= */ null,
                    /* outputFileOptions= */ null,
                    /* secondaryOutputFileOptions= */ null,
                    CROP_RECT,
                    Matrix(),
                    /* rotationDegrees= */ 0,
                    /* jpegQuality= */ 100,
                    ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY,
                    /* isSimultaneousCapture= */ true,
                    /* sessionConfigCameraCaptureCallbacks= */ emptyList(),
                )
            val requestWithCallback = RequestWithCallback(takePictureRequest, FakeRetryControl())
            val request =
                ProcessingRequest(
                    captureBundle,
                    takePictureRequest,
                    requestWithCallback,
                    requestWithCallback.captureFuture,
                )
            input.requestEdge.accept(request)

            // Deliver the first format so mCaptureFuture completes while mCurrentRequest remains
            // active waiting for the second format.
            val jpegImage =
                FakeImageProxy(
                        createCameraCaptureResultImageInfo(captureBundle.hashCode().toString(), 1)
                    )
                    .apply { format = JPEG }
            node.onImageProxyAvailable(jpegImage)
            assertThat(requestWithCallback.captureFuture.isDone).isTrue()
            assertThat(node.mCurrentRequest).isEqualTo(request)

            input.cameraCaptureCallback.onCaptureBufferLost(request.requestId)
            requireNotNull(input.secondaryCameraCaptureCallback)
                .onCaptureBufferLost(request.requestId)
            shadowOf(getMainLooper()).idle()

            assertThat(node.mCurrentRequest).isNull()
            assertThat(requestWithCallback.completeFuture.isDone).isTrue()
            // Subsequent teardown abort must not deliver a duplicate onError callback.
            requestWithCallback.abortAndSendErrorToApp(
                ImageCaptureException(ImageCapture.ERROR_CAMERA_CLOSED, "Camera is closed.", null)
            )
            shadowOf(getMainLooper()).idle()
            assertThat(errors).hasSize(1)
            assertThat(errors[0].imageCaptureError).isEqualTo(ImageCapture.ERROR_CAPTURE_FAILED)
        } finally {
            propagated.forEach { it.close() }
            node.release()
            shadowOf(getMainLooper()).idle()
        }
    }

    @Test
    fun virtualCamera_onCaptureBufferLostWithQueuedRequest_issuesNextRequestCleanly() {
        val imageReaderProxy = FakeImageReaderProxy(2)
        val builder =
            ImageCapture.Builder()
                .setImageReaderProxyProvider { _, _, _, _, _ -> imageReaderProxy }
                .setCaptureOptionUnpacker { _, _ -> }
        builder.mutableConfig.insertOption(ImageInputConfig.OPTION_INPUT_FORMAT, JPEG)
        val imagePipeline =
            ImagePipeline(
                builder.useCaseConfig,
                Size(10, 10),
                /* cameraCharacteristics= */ null,
                /* cameraEffect= */ null,
                /* isVirtualCamera= */ true,
                /* postviewSettings= */ null,
            )
        val imageCaptureControl = FakeImageCaptureControl()
        val takePictureManager =
            TakePictureManagerImpl(imageCaptureControl).also { it.imagePipeline = imagePipeline }
        try {
            val request1 = FakeTakePictureRequest(FakeTakePictureRequest.Type.IN_MEMORY)
            val request2 = FakeTakePictureRequest(FakeTakePictureRequest.Type.IN_MEMORY)
            takePictureManager.offerRequest(request1)
            takePictureManager.offerRequest(request2)
            val request1Id = requireNotNull(imagePipeline.captureNode.mCurrentRequest).requestId

            imagePipeline.captureNode.inputEdge.cameraCaptureCallback.onCaptureBufferLost(
                request1Id
            )
            shadowOf(getMainLooper()).idle()

            assertThat(request1.exceptionReceived?.imageCaptureError)
                .isEqualTo(ImageCapture.ERROR_CAPTURE_FAILED)
            assertThat(takePictureManager.hasCapturingRequest()).isTrue()
            val nextRequest = requireNotNull(imagePipeline.captureNode.mCurrentRequest)
            assertThat(nextRequest.requestId).isNotEqualTo(request1Id)
        } finally {
            takePictureManager.abortRequests()
            imagePipeline.close()
            shadowOf(getMainLooper()).idle()
        }
    }

    @Test
    fun synchronousCaptureFailure_clearsPendingRequestInNoMetadataImageReader() {
        val node = CaptureNode()
        val imageReaderProxy = FakeImageReaderProxy(2)
        val input =
            CaptureNode.In.of(
                Size(10, 10),
                JPEG,
                listOf(JPEG),
                /* isVirtualCamera= */ true,
                { _, _, _, _, _ -> imageReaderProxy },
            )
        val output = node.transform(input)
        try {
            output.edge.setListener { imagePropagated.add(it.imageProxy) }

            val captureBundleA = createCaptureBundle(intArrayOf(1))
            val callbackA = FakeTakePictureCallback()
            val failedFuture =
                Futures.immediateFailedFuture<Void>(
                    ImageCaptureException(ImageCapture.ERROR_CAMERA_CLOSED, "aborted", null)
                )
            val requestA = FakeProcessingRequest(captureBundleA, callbackA, failedFuture)

            val captureBundleB = createCaptureBundle(intArrayOf(2))
            val callbackB = FakeTakePictureCallback()
            val requestB =
                FakeProcessingRequest(captureBundleB, callbackB, Futures.immediateFuture(null))
            val tagBundleKeyB = captureBundleB.hashCode().toString()
            val tagBundleB = TagBundle.create(Pair(tagBundleKeyB, /* stage id */ 2))

            // Act: submit synchronously failed request A, then request B and deliver image B.
            input.requestEdge.accept(requestA)
            input.requestEdge.accept(requestB)
            imageReaderProxy.triggerImageAvailableSync(tagBundleB)

            // Assert: request B succeeds without leaking request A in NoMetadataImageReader.
            assertThat(callbackA.onImageCapturedCalled).isFalse()
            assertThat(callbackB.onImageCapturedCalled).isTrue()
            assertThat(imagePropagated).hasSize(1)
            assertThat(imagePropagated[0].imageInfo.tagBundle.getTag(tagBundleKeyB)).isEqualTo(2)
        } finally {
            node.release()
        }
    }

    @Test
    fun failedRequestWithQueuedNextRequestListener_doesNotBlockNextRequest() {
        val node = CaptureNode()
        val imageReaderProxy = FakeImageReaderProxy(2)
        val input =
            CaptureNode.In.of(
                Size(10, 10),
                JPEG,
                listOf(JPEG),
                /* isVirtualCamera= */ false,
                /* isExtensionEnabled= */ true,
                { _, _, _, _, _ -> imageReaderProxy },
                /* postviewSettings= */ null,
                androidx.camera.core.ColorSpace.UNSPECIFIED,
            )
        val output = node.transform(input)
        try {
            output.edge.setListener { imagePropagated.add(it.imageProxy) }

            val captureBundleA = createCaptureBundle(intArrayOf(1))
            val callbackA = FakeTakePictureCallback()
            lateinit var completerA: CallbackToFutureAdapter.Completer<Void>
            val captureFutureA =
                CallbackToFutureAdapter.getFuture<Void> {
                    completerA = it
                    "requestA"
                }
            val requestA = FakeProcessingRequest(captureBundleA, callbackA, captureFutureA)

            val captureBundleB = createCaptureBundle(intArrayOf(2))
            val callbackB = FakeTakePictureCallback()
            val requestB =
                FakeProcessingRequest(captureBundleB, callbackB, Futures.immediateFuture(null))
            val tagBundleKeyB = captureBundleB.hashCode().toString()

            // Mimic TakePictureManagerImpl registering its FIFO issueNextRequest listener before
            // CaptureNode attaches its own captureFuture failure listener.
            captureFutureA.addListener({ input.requestEdge.accept(requestB) }, directExecutor())

            // Act: accept request A, fail it so request B is submitted re-entrantly before A's
            // CaptureNode failure listener runs, then deliver image for request B.
            input.requestEdge.accept(requestA)
            completerA.setException(
                ImageCaptureException(ImageCapture.ERROR_CAPTURE_FAILED, "fail", null)
            )
            imageReaderProxy.triggerImageAvailable(TagBundle.emptyBundle(), 200L)
            shadowOf(getMainLooper()).idle()

            // Assert: request B was not blocked or wiped by request A's late failure listener.
            assertThat(callbackA.onImageCapturedCalled).isFalse()
            assertThat(callbackB.onImageCapturedCalled).isTrue()
            assertThat(imagePropagated).hasSize(1)
            assertThat(imagePropagated[0].imageInfo.tagBundle.getTag(tagBundleKeyB)).isEqualTo(2)
        } finally {
            node.release()
        }
    }

    @Test
    fun extensionEnabled_deliversRetriedImageWithDivergentTimestamp() {
        val node = CaptureNode()
        val imageReaderProxy = FakeImageReaderProxy(2)
        val input =
            CaptureNode.In.of(
                Size(10, 10),
                JPEG,
                listOf(JPEG),
                /* isVirtualCamera= */ false,
                /* isExtensionEnabled= */ true,
                { _, _, _, _, _ -> imageReaderProxy },
                /* postviewSettings= */ null,
                androidx.camera.core.ColorSpace.UNSPECIFIED,
            )
        val output = node.transform(input)
        try {
            output.edge.setListener { imagePropagated.add(it.imageProxy) }

            val captureBundle = createCaptureBundle(intArrayOf(1))
            val callback = FakeTakePictureCallback()
            val request =
                FakeProcessingRequest(captureBundle, callback, Futures.immediateFuture(null))
            val tagBundleKey = captureBundle.hashCode().toString()
            val matchingTagBundle = TagBundle.create(Pair(tagBundleKey, /* stage id */ 1))

            // Act: submit request, fire onCaptureStarted + onCaptureCompleted(T1=100L), then
            // deliver retried JPEG with divergent timestamp T2=500L.
            input.requestEdge.accept(request)
            input.cameraCaptureCallback.onCaptureStarted(0)
            input.cameraCaptureCallback.onCaptureCompleted(
                0,
                FakeCameraCaptureResult().apply {
                    timestamp = 100L
                    flashState = CameraCaptureMetaData.FlashState.FIRED
                    tagBundle = matchingTagBundle
                },
            )
            imageReaderProxy.triggerImageAvailable(TagBundle.emptyBundle(), 500L)
            shadowOf(getMainLooper()).idle()

            // Assert: image is delivered cleanly with T2 timestamp and preserved FlashState.
            assertThat(callback.onCaptureStarted).isTrue()
            assertThat(callback.onImageCapturedCalled).isTrue()
            assertThat(imagePropagated).hasSize(1)
            assertThat(imagePropagated[0].imageInfo.timestamp).isEqualTo(500L)
            val resultImageInfo = imagePropagated[0].imageInfo as CameraCaptureResultImageInfo
            assertThat(resultImageInfo.cameraCaptureResult.flashState)
                .isEqualTo(CameraCaptureMetaData.FlashState.FIRED)
        } finally {
            node.release()
        }
    }

    @Test
    fun extensionEnabledWithoutCustomProvider_usesNoMetadataImageReader() {
        val node = CaptureNode()
        val input =
            CaptureNode.In.of(
                Size(10, 10),
                JPEG,
                listOf(JPEG),
                /* isVirtualCamera= */ false,
                /* isExtensionEnabled= */ true,
                /* imageReaderProxyProvider= */ null,
                /* postviewSettings= */ null,
                androidx.camera.core.ColorSpace.UNSPECIFIED,
            )

        node.transform(input)
        try {
            assertThat(requireNotNull(node.mSafeCloseImageReaderProxy).imageReaderProxy)
                .isInstanceOf(NoMetadataImageReader::class.java)
        } finally {
            node.release()
        }
    }
}
