/*
 * Copyright 2023 The Android Open Source Project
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

import android.util.Pair
import androidx.camera.core.ImageProxy
import androidx.camera.core.imagecapture.Utils.createProcessingRequest
import androidx.camera.core.impl.CameraCaptureMetaData
import androidx.camera.core.impl.ImageReaderProxy
import androidx.camera.core.impl.TagBundle
import androidx.camera.core.impl.utils.executor.CameraXExecutors.directExecutor
import androidx.camera.core.internal.CameraCaptureResultImageInfo
import androidx.camera.testing.fakes.FakeCameraCaptureResult
import androidx.camera.testing.impl.fakes.FakeImageReaderProxy
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.internal.DoNotInstrument

/** Unit tests for [NoMetadataImageReader]. */
@RunWith(RobolectricTestRunner::class)
@DoNotInstrument
@Config(sdk = [Config.ALL_SDKS])
class NoMetadataImageReaderTest {
    @Test
    fun acquireLatestImage_receiveImageWithTimestamp() {
        verifyReceiveImageWithTimestamp { imageReader -> imageReader.acquireLatestImage()!! }
    }

    @Test
    fun acquireNextImage_receiveImageWithTimestamp() {
        verifyReceiveImageWithTimestamp { imageReader -> imageReader.acquireNextImage()!! }
    }

    private fun verifyReceiveImageWithTimestamp(
        getImageProxy: Function1<ImageReaderProxy, ImageProxy>
    ) {
        // Arrange: create a NoMetadataImageReader and set a listener to receive the image.
        val fakeImageReader = FakeImageReaderProxy(3)
        val noMetadataImageReader = NoMetadataImageReader(fakeImageReader)
        var image: ImageProxy? = null
        noMetadataImageReader.setOnImageAvailableListener(
            { imageReader -> image = getImageProxy(imageReader) },
            directExecutor(),
        )
        noMetadataImageReader.acceptProcessingRequest(createProcessingRequest())
        // Act: trigger the image available callback.
        fakeImageReader.triggerImageAvailable(TagBundle.create(Pair("key", "value")), 1L)
        // Assert: the image should be received with the timestamp.
        assertThat(image!!.imageInfo).isInstanceOf(CameraCaptureResultImageInfo::class.java)
        assertThat(image!!.imageInfo.timestamp).isEqualTo(1L)
        assertThat(image!!.imageInfo.flashState)
            .isEqualTo(CameraCaptureMetaData.FlashState.UNKNOWN.toFlashState())
    }

    @Test
    fun onCaptureCompleted_matchingTagDivergentTimestamp_preservesFlashAndTimestamp() {
        val fakeImageReader = FakeImageReaderProxy(3)
        val noMetadataImageReader = NoMetadataImageReader(fakeImageReader)
        var image: ImageProxy? = null
        noMetadataImageReader.setOnImageAvailableListener(
            { imageReader -> image = imageReader.acquireNextImage() },
            directExecutor(),
        )
        val request = createProcessingRequest()
        val matchingTagBundle = TagBundle.create(Pair(request.tagBundleKey, request.stageIds[0]))
        noMetadataImageReader.acceptProcessingRequest(request)

        // Act: CaptureResult arrives with T1=100L (e.g. Attempt #1 before extension retry), then
        // final retried JPEG arrives with T2=500L.
        val captureResult =
            FakeCameraCaptureResult().apply {
                timestamp = 100L
                flashState = CameraCaptureMetaData.FlashState.FIRED
                tagBundle = matchingTagBundle
            }
        noMetadataImageReader.cameraCaptureCallback.onCaptureCompleted(0, captureResult)
        fakeImageReader.triggerImageAvailable(TagBundle.emptyBundle(), 500L)

        // Assert: image is delivered with image's T2 timestamp and base FlashState.
        val capturedImage = requireNotNull(image)
        assertThat(capturedImage.imageInfo.timestamp).isEqualTo(500L)
        assertThat(capturedImage.imageInfo.tagBundle.getTag(request.tagBundleKey))
            .isEqualTo(request.stageIds[0])
        val resultImageInfo = capturedImage.imageInfo as CameraCaptureResultImageInfo
        assertThat(resultImageInfo.cameraCaptureResult.flashState)
            .isEqualTo(CameraCaptureMetaData.FlashState.FIRED)
    }

    @Test
    fun onCaptureCompletedWithMismatchedTag_doesNotContaminatePendingRequest() {
        val fakeImageReader = FakeImageReaderProxy(3)
        val noMetadataImageReader = NoMetadataImageReader(fakeImageReader)
        var image: ImageProxy? = null
        noMetadataImageReader.setOnImageAvailableListener(
            { imageReader -> image = imageReader.acquireNextImage() },
            directExecutor(),
        )
        val request = createProcessingRequest()
        noMetadataImageReader.acceptProcessingRequest(request)

        // Act: stale CaptureResult with a different tag arrives, then current request's image.
        val staleResult =
            FakeCameraCaptureResult().apply {
                timestamp = 100L
                flashState = CameraCaptureMetaData.FlashState.FIRED
                tagBundle = TagBundle.create(Pair("stale-key", 99))
            }
        noMetadataImageReader.cameraCaptureCallback.onCaptureCompleted(0, staleResult)
        fakeImageReader.triggerImageAvailable(TagBundle.emptyBundle(), 200L)

        // Assert: stale FlashState is ignored.
        val capturedImage = requireNotNull(image)
        val resultImageInfo = capturedImage.imageInfo as CameraCaptureResultImageInfo
        assertThat(resultImageInfo.cameraCaptureResult.flashState)
            .isEqualTo(CameraCaptureMetaData.FlashState.UNKNOWN)
    }

    @Test
    fun clearProcessingRequest_clearsPendingCaptureResult() {
        val fakeImageReader = FakeImageReaderProxy(3)
        val noMetadataImageReader = NoMetadataImageReader(fakeImageReader)
        var image: ImageProxy? = null
        noMetadataImageReader.setOnImageAvailableListener(
            { imageReader -> image = imageReader.acquireNextImage() },
            directExecutor(),
        )
        val request1 = createProcessingRequest()
        noMetadataImageReader.acceptProcessingRequest(request1)
        val result1 =
            FakeCameraCaptureResult().apply {
                timestamp = 100L
                flashState = CameraCaptureMetaData.FlashState.FIRED
                tagBundle = TagBundle.create(Pair(request1.tagBundleKey, request1.stageIds[0]))
            }
        noMetadataImageReader.cameraCaptureCallback.onCaptureCompleted(0, result1)

        // Act: abort request1, then accept request2 and deliver image without onCaptureCompleted.
        noMetadataImageReader.clearProcessingRequest(request1)
        val request2 = createProcessingRequest()
        noMetadataImageReader.acceptProcessingRequest(request2)
        fakeImageReader.triggerImageAvailable(TagBundle.emptyBundle(), 300L)

        // Assert: request1's FlashState did not leak into request2.
        val capturedImage = requireNotNull(image)
        val resultImageInfo = capturedImage.imageInfo as CameraCaptureResultImageInfo
        assertThat(resultImageInfo.cameraCaptureResult.flashState)
            .isEqualTo(CameraCaptureMetaData.FlashState.UNKNOWN)
    }

    @Test
    fun acceptProcessingRequest_replacesStalePendingRequest_andOldClearIsIgnored() {
        val fakeImageReader = FakeImageReaderProxy(3)
        val noMetadataImageReader = NoMetadataImageReader(fakeImageReader)
        var image: ImageProxy? = null
        noMetadataImageReader.setOnImageAvailableListener(
            { imageReader -> image = imageReader.acquireNextImage() },
            directExecutor(),
        )
        val request1 = createProcessingRequest()
        val request2 = createProcessingRequest()
        noMetadataImageReader.acceptProcessingRequest(request1)

        // Act: request2 arrives before request1's failure listener runs clearProcessingRequest.
        noMetadataImageReader.acceptProcessingRequest(request2)
        noMetadataImageReader.clearProcessingRequest(request1)
        fakeImageReader.triggerImageAvailable(TagBundle.emptyBundle(), 400L)

        // Assert: request2 remained active and tagged the delivered image.
        val capturedImage = requireNotNull(image)
        assertThat(capturedImage.imageInfo.tagBundle.getTag(request2.tagBundleKey))
            .isEqualTo(request2.stageIds[0])
    }

    @Test
    fun imageArrivesBeforeOnCaptureCompleted_deliversImmediatelyAndDoesNotContaminateNextRequest() {
        val fakeImageReader = FakeImageReaderProxy(3)
        val noMetadataImageReader = NoMetadataImageReader(fakeImageReader)
        val images = mutableListOf<ImageProxy>()
        noMetadataImageReader.setOnImageAvailableListener(
            { imageReader -> imageReader.acquireNextImage()?.let { images.add(it) } },
            directExecutor(),
        )
        val request1 = createProcessingRequest()
        val request2 = createProcessingRequest()

        // Act: request1's image arrives before its onCaptureCompleted, then request2 starts before
        // request1's late onCaptureCompleted arrives.
        noMetadataImageReader.acceptProcessingRequest(request1)
        fakeImageReader.triggerImageAvailable(TagBundle.emptyBundle(), 100L)
        noMetadataImageReader.acceptProcessingRequest(request2)
        noMetadataImageReader.cameraCaptureCallback.onCaptureCompleted(
            0,
            FakeCameraCaptureResult().apply {
                timestamp = 100L
                flashState = CameraCaptureMetaData.FlashState.FIRED
                tagBundle = TagBundle.create(Pair(request1.tagBundleKey, request1.stageIds[0]))
            },
        )
        fakeImageReader.triggerImageAvailable(TagBundle.emptyBundle(), 200L)

        // Assert: both images delivered cleanly and request1's late result did not contaminate
        // request2.
        assertThat(images).hasSize(2)
        assertThat(
                (images[0].imageInfo as CameraCaptureResultImageInfo).cameraCaptureResult.flashState
            )
            .isEqualTo(CameraCaptureMetaData.FlashState.UNKNOWN)
        assertThat(
                (images[1].imageInfo as CameraCaptureResultImageInfo).cameraCaptureResult.flashState
            )
            .isEqualTo(CameraCaptureMetaData.FlashState.UNKNOWN)
    }

    @Test
    fun close_clearsPendingRequestAndCaptureResult() {
        val fakeImageReader = FakeImageReaderProxy(3)
        val noMetadataImageReader = NoMetadataImageReader(fakeImageReader)
        val request = createProcessingRequest()
        var deliveredImage: ImageProxy? = null
        noMetadataImageReader.setOnImageAvailableListener(
            { imageReader -> deliveredImage = imageReader.acquireNextImage() },
            directExecutor(),
        )
        noMetadataImageReader.acceptProcessingRequest(request)
        noMetadataImageReader.cameraCaptureCallback.onCaptureCompleted(
            0,
            FakeCameraCaptureResult().apply {
                timestamp = 100L
                flashState = CameraCaptureMetaData.FlashState.FIRED
                tagBundle = TagBundle.create(Pair(request.tagBundleKey, request.stageIds[0]))
            },
        )

        noMetadataImageReader.close()
        assertThat(fakeImageReader.isClosed).isTrue()

        // Even if a wrapped reader still delivers a buffer, pending request and metadata are clear.
        fakeImageReader.triggerImageAvailable(TagBundle.emptyBundle(), 200L)
        val image = requireNotNull(deliveredImage)
        assertThat(image.imageInfo.tagBundle.listKeys()).isEmpty()
        assertThat((image.imageInfo as CameraCaptureResultImageInfo).cameraCaptureResult.flashState)
            .isEqualTo(CameraCaptureMetaData.FlashState.UNKNOWN)
    }
}
