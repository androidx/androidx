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

package androidx.camera.camera2.pipe.media

import android.media.Image
import android.media.ImageWriter
import android.util.Size
import androidx.camera.camera2.pipe.InputStreamId
import androidx.camera.camera2.pipe.MemoryEstimator
import androidx.camera.camera2.pipe.OutputId
import androidx.camera.camera2.pipe.StreamFormat
import androidx.camera.camera2.pipe.StreamId
import androidx.camera.camera2.pipe.testing.FakeImage
import androidx.camera.camera2.pipe.testing.FakeImageReader
import androidx.camera.common.ImageWrapper
import com.google.common.truth.Truth.assertThat
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.doThrow
import org.mockito.kotlin.mock
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Config.TARGET_SDK])
internal class AndroidImageWriterTest {
    private val streamId = StreamId(1)
    private val outputId = OutputId(2)
    private val inputStreamId = InputStreamId(3)
    private val imageSize = Size(640, 480)
    private val imageFormat = StreamFormat.YUV_420_888
    private val expectedBytes =
        StreamFormat.bytesPerImage(imageFormat, imageSize.width, imageSize.height)

    private val memoryEstimator = MemoryEstimator.create(100_000_000L)
    private val fakeImageReader =
        FakeImageReader.create(
            format = imageFormat,
            streamId = streamId,
            outputId = outputId,
            size = imageSize,
            capacity = 6,
            usageFlags = null,
        )
    private val imageSource =
        ImageReaderImageSource(
            imageReader = fakeImageReader,
            maxImages = 4,
            usageFlags = null,
            memoryEstimator = memoryEstimator,
        )

    private val mockImageWriter: ImageWriter = mock {
        whenever(it.maxImages).thenReturn(4)
        whenever(it.format).thenReturn(imageFormat.value)
    }
    private val androidImageWriter = AndroidImageWriter(mockImageWriter, inputStreamId)

    @After
    fun tearDown() {
        imageSource.close()
        fakeImageReader.close()
    }

    private fun createMockMediaImage(): Image = mock {
        whenever(it.width).thenReturn(imageSize.width)
        whenever(it.height).thenReturn(imageSize.height)
        whenever(it.format).thenReturn(imageFormat.value)
        whenever(it.timestamp).thenReturn(1234L)
    }

    private fun acquireTrackedOutputImage(image: ImageWrapper): OutputImage {
        var received: OutputImage? = null
        imageSource.imageListener = ImageListener { _, _, _, outputImage ->
            received = outputImage as OutputImage?
        }
        fakeImageReader.simulateImage(image, outputId)
        return checkNotNull(received)
    }

    @Test
    fun queueInputImage_succeeds_queuesUnwrappedImageAndClosesTrackedOutputImageOnce() {
        val mockMediaImage = createMockMediaImage()
        val trackedImage = acquireTrackedOutputImage(AndroidImage(mockMediaImage))

        assertThat(imageSource.openImages.value).isEqualTo(1)
        assertThat(imageSource.evictableImageCountFlow.value).isEqualTo(1)
        assertThat(memoryEstimator.memoryUsage.value).isEqualTo(expectedBytes)
        assertThat(memoryEstimator.evictableMemory.value).isEqualTo(expectedBytes)

        val queued = androidImageWriter.queueInputImage(trackedImage)

        assertThat(queued).isTrue()
        verify(mockImageWriter, times(1)).queueInputImage(mockMediaImage)
        verify(mockMediaImage, times(1)).close()
        assertThat(imageSource.openImages.value).isEqualTo(0)
        assertThat(imageSource.evictableImageCountFlow.value).isEqualTo(0)
        assertThat(memoryEstimator.memoryUsage.value).isEqualTo(0L)
        assertThat(memoryEstimator.evictableMemory.value).isEqualTo(0L)
    }

    @Test
    fun queueInputImage_viaSharedOutputImageFinalizer_releasesAllAccounting() {
        val mockMediaImage = createMockMediaImage()
        val trackedImage = acquireTrackedOutputImage(AndroidImage(mockMediaImage))
        val ringBufferRef = SharedOutputImage.from(trackedImage)
        val callerRef = ringBufferRef.acquire()

        var queuedResult: Boolean? = null
        callerRef.setFinalizer(
            object : Finalizer<OutputImage> {
                override fun finalize(value: OutputImage?) {
                    queuedResult = androidImageWriter.queueInputImage(checkNotNull(value))
                }
            }
        )

        callerRef.close()
        assertThat(queuedResult).isNull()
        assertThat(imageSource.openImages.value).isEqualTo(1)

        ringBufferRef.close()

        assertThat(queuedResult).isTrue()
        verify(mockImageWriter, times(1)).queueInputImage(mockMediaImage)
        verify(mockMediaImage, times(1)).close()
        assertThat(imageSource.openImages.value).isEqualTo(0)
        assertThat(imageSource.evictableImageCountFlow.value).isEqualTo(0)
        assertThat(memoryEstimator.memoryUsage.value).isEqualTo(0L)
        assertThat(memoryEstimator.evictableMemory.value).isEqualTo(0L)
    }

    @Test
    fun queueInputImage_whenImageWriterThrows_returnsFalseAndClosesTrackedOutputImageOnce() {
        val mockMediaImage = createMockMediaImage()
        doThrow(IllegalStateException("Writer closed"))
            .whenever(mockImageWriter)
            .queueInputImage(mockMediaImage)
        val trackedImage = acquireTrackedOutputImage(AndroidImage(mockMediaImage))

        val queued = androidImageWriter.queueInputImage(trackedImage)

        assertThat(queued).isFalse()
        verify(mockMediaImage, times(1)).close()
        assertThat(imageSource.openImages.value).isEqualTo(0)
        assertThat(imageSource.evictableImageCountFlow.value).isEqualTo(0)
        assertThat(memoryEstimator.memoryUsage.value).isEqualTo(0L)
        assertThat(memoryEstimator.evictableMemory.value).isEqualTo(0L)
    }

    @Test
    fun queueInputImage_whenUnwrapReturnsNull_returnsFalseAndClosesImageOnce() {
        val fakeImage = FakeImage(imageSize.width, imageSize.height, imageFormat.value, 1234L)

        val queued = androidImageWriter.queueInputImage(fakeImage)

        assertThat(queued).isFalse()
        assertThat(fakeImage.isClosed).isTrue()
        assertThat(fakeImage.numberOfTimesClosed).isEqualTo(1)
    }

    @Test
    fun queueInputImage_withSharedOutputImage_returnsFalseAndClosesReference() {
        val mockMediaImage = createMockMediaImage()
        val trackedImage = acquireTrackedOutputImage(AndroidImage(mockMediaImage))
        val sharedImage = SharedOutputImage.from(trackedImage)

        val queued = androidImageWriter.queueInputImage(sharedImage)

        assertThat(queued).isFalse()
        verify(mockMediaImage, times(1)).close()
        assertThat(imageSource.openImages.value).isEqualTo(0)
        assertThat(memoryEstimator.memoryUsage.value).isEqualTo(0L)
    }
}
