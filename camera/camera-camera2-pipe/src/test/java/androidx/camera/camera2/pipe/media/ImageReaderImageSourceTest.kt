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

package androidx.camera.camera2.pipe.media

import android.hardware.HardwareBuffer
import android.os.Handler
import android.os.Looper
import android.util.Size
import androidx.camera.camera2.pipe.CameraStream
import androidx.camera.camera2.pipe.ImageSourceConfig
import androidx.camera.camera2.pipe.MemoryEstimator
import androidx.camera.camera2.pipe.OutputId
import androidx.camera.camera2.pipe.StreamFormat
import androidx.camera.camera2.pipe.StreamId
import androidx.camera.camera2.pipe.graph.StreamGraphImpl
import androidx.camera.camera2.pipe.testing.FakeCameraMetadata
import androidx.camera.camera2.pipe.testing.FakeImage
import androidx.camera.camera2.pipe.testing.FakeImageReader
import androidx.camera.camera2.pipe.testing.FakeThreads
import androidx.camera.common.CameraId
import androidx.camera.common.ImageWrapper
import androidx.testutils.assertThrows
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.TestScope
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Tests for [OutputImage] and [SharedOutputImage] */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Config.ALL_SDKS])
class ImageSourceTest {
    private val streamId = StreamId(32)
    private val outputId = OutputId(42)
    private val fakeImageSize = Size(640, 480)
    private val fakeImageFormat = StreamFormat.YUV_420_888
    private val fakeImageReader =
        FakeImageReader.create(
            format = fakeImageFormat,
            streamId = streamId,
            outputId = outputId,
            size = fakeImageSize,
            capacity = 10,
            usageFlags = null,
        )
    private val imageSource =
        ImageReaderImageSource(
            fakeImageReader,
            fakeImageReader.capacity - 2,
            memoryEstimator = MemoryEstimator.create(),
        )

    @After
    fun cleanup() {
        fakeImageReader.close()
    }

    @Test
    fun testImageSourceForwardsImagesFromImageReader() {
        val testListener = TestImageListener()
        imageSource.imageListener = testListener
        fakeImageReader.simulateImage(12345)

        assertThat(testListener.onImageEvents.size).isEqualTo(1)
        assertThat(testListener.onImageEvents[0].outputId).isEqualTo(outputId)
        assertThat(testListener.onImageEvents[0].outputTimestamp).isEqualTo(12345)
        assertThat(testListener.onImageEvents[0].image).isNotNull()
    }

    @Test
    fun testImageSourceForwardsEmptyImagesAfterReachingCapacity() {
        val testListener = TestImageListener()
        imageSource.imageListener = testListener

        for (i in 0..99) {
            fakeImageReader.simulateImage(12345 + (i * 10000L))
        }

        assertThat(testListener.onImageEvents.size).isEqualTo(100)
        // Spot check 11th index
        assertThat(testListener.onImageEvents[10].outputId).isEqualTo(outputId)
        assertThat(testListener.onImageEvents[10].image).isNull()

        // Spot check last index
        assertThat(testListener.onImageEvents[99].outputId).isEqualTo(outputId)
        assertThat(testListener.onImageEvents[99].image).isNull()
    }

    @Test
    fun closingImagesAllowsAllImagesToBeProduced() {
        val testListener = TestImageListener()
        imageSource.imageListener = testListener

        for (i in 0..99) {
            fakeImageReader.simulateImage(12345 + (i * 10000L))
            testListener.onImageEvents.last().image!!.close()
        }

        assertThat(testListener.onImageEvents.size).isEqualTo(100)
        // Spot check 11th index
        assertThat(testListener.onImageEvents[10].outputId).isEqualTo(outputId)
        assertThat(testListener.onImageEvents[10].image).isNotNull()

        // Spot check last index
        assertThat(testListener.onImageEvents[99].outputId).isEqualTo(outputId)
        assertThat(testListener.onImageEvents[99].image).isNotNull()
    }

    @Test
    fun imagesWithoutAListenerAreClosed() {
        val image =
            FakeImage(fakeImageSize.width, fakeImageSize.height, fakeImageFormat.value, 12345)

        fakeImageReader.simulateImage(image, outputId)
        assertThat(image.isClosed).isTrue()
    }

    @Test
    fun closingImageSourceClosesImageReader() {
        imageSource.close()
        assertThat(fakeImageReader.isClosed).isTrue()
    }

    @Test
    fun closingImageSourceAfterClosingImagesClosesImageReader() {
        val testListener = TestImageListener()
        imageSource.imageListener = testListener

        // Simulate 3 images.
        fakeImageReader.simulateImage(12345)
        fakeImageReader.simulateImage(12345)
        fakeImageReader.simulateImage(12345)

        // Close all the images
        testListener.onImageEvents.forEach { it.image!!.close() }

        // Close the image source
        imageSource.close()

        // Check that the image reader is closed.
        assertThat(fakeImageReader.isClosed).isTrue()
    }

    @Test
    fun closingImageSourceBeforeClosingImagesClosesImageReader() {
        val testListener = TestImageListener()
        imageSource.imageListener = testListener

        // Simulate 3 images.
        fakeImageReader.simulateImage(12345)
        fakeImageReader.simulateImage(12345)
        fakeImageReader.simulateImage(12345)

        // Close the image source before closing images.
        imageSource.close()

        // Check that the image reader is *NOT* closed.
        assertThat(fakeImageReader.isClosed).isFalse()

        // Close all the images
        testListener.onImageEvents.forEach { it.image!!.close() }

        // Check that the image reader is now closed.
        assertThat(fakeImageReader.isClosed).isTrue()
    }

    @Test
    fun imagesAfterCloseAreClosed() {
        val testListener = TestImageListener()
        imageSource.imageListener = testListener

        // Simulate 3 images.
        fakeImageReader.simulateImage(12345)
        fakeImageReader.simulateImage(12346)
        fakeImageReader.simulateImage(12347)

        // Close the image source before closing images.
        imageSource.close()

        // Check that the image reader is *NOT* closed.
        assertThat(fakeImageReader.isClosed).isFalse()

        // Now simulate the imageReader producing images after the imageSource is closed
        val fakeImage =
            FakeImage(fakeImageSize.width, fakeImageSize.height, fakeImageFormat.value, 54321)
        fakeImageReader.simulateImage(fakeImage, outputId)
        // Image is immediately closed
        assertThat(fakeImage.isClosed).isTrue()

        // Event is fired, but the image is *not* passed down
        assertThat(testListener.onImageEvents.size).isEqualTo(4)
        assertThat(testListener.onImageEvents.last().image).isNull()
        assertThat(testListener.onImageEvents.last().outputTimestamp).isEqualTo(fakeImage.timestamp)

        // Close all the images
        testListener.onImageEvents.forEach { it.image?.close() }

        // Make sure the image reader gets closed.
        assertThat(fakeImageReader.isClosed).isTrue()
    }

    @Test
    fun expectedOutputsAreInvoked() {
        val timestamp = 123L
        val outputIds = setOf(outputId)
        val expectedOutputsListener =
            object : ExpectedOutputsListener {
                var lastOutputTimestamp: Long? = null
                var lastOutputIds: Set<OutputId>? = null

                override fun onExpectedOutputs(outputTimestamp: Long, outputIds: Set<OutputId>) {
                    lastOutputTimestamp = outputTimestamp
                    lastOutputIds = outputIds
                }
            }
        imageSource.expectedOutputsListener = expectedOutputsListener

        fakeImageReader.simulateExpectedOutputs(timestamp, outputIds)

        assertThat(expectedOutputsListener.lastOutputTimestamp).isEqualTo(timestamp)
        assertThat(expectedOutputsListener.lastOutputIds).isEqualTo(outputIds)
    }

    @Test
    fun imagesAreDroppedWhenMemoryIsLow() {
        // Create an estimator with 0 capacity so canAllocate always returns false
        val estimator = MemoryEstimator.create(0L)
        val source =
            ImageReaderImageSource(
                fakeImageReader,
                fakeImageReader.capacity - 2,
                memoryEstimator = estimator,
            )
        val testListener = TestImageListener()
        source.imageListener = testListener

        val fakeImage =
            FakeImage(fakeImageSize.width, fakeImageSize.height, fakeImageFormat.value, 12345)
        fakeImageReader.simulateImage(fakeImage, outputId)

        // The image listener should still be invoked, but with a null image because it was dropped
        assertThat(testListener.onImageEvents.size).isEqualTo(1)
        assertThat(testListener.onImageEvents[0].outputId).isEqualTo(outputId)
        assertThat(testListener.onImageEvents[0].image).isNull()

        // Ensure the dropped hardware buffer is closed immediately to prevent leaks
        assertThat(fakeImage.isClosed).isTrue()
    }

    @Test
    fun memoryIsTrackedWhenImagesAreAcquiredAndClosed() {
        val expectedBytes =
            StreamFormat.bytesPerImage(fakeImageFormat, fakeImageSize.width, fakeImageSize.height)

        // Set capacity so the estimator can hold EXACTLY one image
        val estimator = MemoryEstimator.create(expectedBytes)
        val source =
            ImageReaderImageSource(
                fakeImageReader,
                fakeImageReader.capacity - 2,
                memoryEstimator = estimator,
            )
        val testListener = TestImageListener()
        source.imageListener = testListener

        // 1. Acquire first image (Should succeed, filling the memory budget)
        val firstFakeImage =
            FakeImage(fakeImageSize.width, fakeImageSize.height, fakeImageFormat.value, 1000)
        fakeImageReader.simulateImage(firstFakeImage, outputId)
        val firstTrackedImage = testListener.onImageEvents[0].image
        assertThat(firstTrackedImage).isNotNull()

        // 2. Acquire second image (Should fail and drop because the memory budget is full)
        val secondFakeImage =
            FakeImage(fakeImageSize.width, fakeImageSize.height, fakeImageFormat.value, 2000)
        fakeImageReader.simulateImage(secondFakeImage, outputId)
        val secondTrackedImage = testListener.onImageEvents[1].image
        assertThat(secondTrackedImage).isNull()
        assertThat(secondFakeImage.isClosed).isTrue()

        // 3. Close the first image (Should free the memory budget!)
        firstTrackedImage!!.close()

        // 4. Acquire third image (Should succeed again because the budget was restored)
        val thirdFakeImage =
            FakeImage(fakeImageSize.width, fakeImageSize.height, fakeImageFormat.value, 3000)
        fakeImageReader.simulateImage(thirdFakeImage, outputId)
        val thirdTrackedImage = testListener.onImageEvents[2].image
        assertThat(thirdTrackedImage).isNotNull()

        // Clean up
        thirdTrackedImage?.close()
    }

    @Test
    @Config(minSdk = 31, maxSdk = 35)
    fun imageReaderImageSources_multiResolutionUsageFlagsBelowApi36_throws() {
        val output1 =
            StreamGraphImpl.OutputStreamImpl(
                id = outputId,
                size = Size(640, 480),
                format = fakeImageFormat,
                camera = CameraId("0"),
            )
        val output2 =
            StreamGraphImpl.OutputStreamImpl(
                id = OutputId(43),
                size = Size(1280, 720),
                format = fakeImageFormat,
                camera = CameraId("1"),
            )
        val cameraStream = CameraStream(streamId, listOf(output1, output2))
        val imageSources =
            ImageReaderImageSources(
                threads = FakeThreads.fromTestScope(TestScope()),
                cameraMetadata = FakeCameraMetadata(),
                memoryEstimator = MemoryEstimator.create(),
            )
        val imageSourceConfig =
            ImageSourceConfig(capacity = 10, usageFlags = HardwareBuffer.USAGE_VIDEO_ENCODE)

        assertThrows<IllegalArgumentException> {
            imageSources.createImageSource(cameraStream, imageSourceConfig)
        }
    }

    @Test
    fun onOverCapacity_evictsOldImageAndDeliversNewImage() {
        val testListener = TestImageListener()
        imageSource.imageListener = testListener

        val openImages = ArrayDeque<ImageWrapper>()
        imageSource.onOverCapacity = {
            val evicted = openImages.removeFirstOrNull()
            evicted?.close()
            evicted != null
        }

        // Fill to maxImages (capacity 10 - margin 2 = 8).
        repeat(imageSource.maxImages) { i ->
            fakeImageReader.simulateImage(1000L + i)
            val delivered = testListener.onImageEvents.last().image
            assertThat(delivered).isNotNull()
            openImages.addLast(delivered!!)
        }
        assertThat(imageSource.openImages.value).isEqualTo(imageSource.maxImages)

        // Next image exceeds maxImages; onOverCapacity closes the oldest image so the new one is
        // delivered instead of dropped.
        fakeImageReader.simulateImage(9999L)
        val newImage = testListener.onImageEvents.last().image
        assertThat(newImage).isNotNull()
        assertThat(newImage!!.timestamp).isEqualTo(9999L)
        assertThat(imageSource.openImages.value).isEqualTo(imageSource.maxImages)

        newImage.close()
        openImages.forEach { it.close() }
    }

    @Test
    fun onOverCapacity_skipsEvictionWhenNoEvictableImages() {
        val testListener = TestImageListener()
        imageSource.imageListener = testListener

        var evictCalls = 0
        imageSource.onOverCapacity = {
            evictCalls++
            true
        }

        val heldImages = mutableListOf<ImageWrapper>()
        repeat(imageSource.maxImages) { i ->
            fakeImageReader.simulateImage(1000L + i)
            val delivered = testListener.onImageEvents.last().image!!
            // Mark every image as externally held so evictable count drops to 0.
            delivered.unwrapAs(TrackedOutputImage::class.java)!!.incrementExternalUse()
            heldImages.add(delivered)
        }
        assertThat(imageSource.nonEvictableImages.value).isEqualTo(imageSource.maxImages)

        fakeImageReader.simulateImage(9999L)
        assertThat(evictCalls).isEqualTo(0)
        assertThat(testListener.onImageEvents.last().image).isNull()

        heldImages.forEach { it.close() }
    }

    @Test
    fun onOverCapacity_dropsNewImageWhenEvictionReturnsFalse() {
        val testListener = TestImageListener()
        imageSource.imageListener = testListener

        var evictCalls = 0
        imageSource.onOverCapacity = {
            evictCalls++
            false
        }

        val heldImages = mutableListOf<ImageWrapper>()
        repeat(imageSource.maxImages) { i ->
            fakeImageReader.simulateImage(1000L + i)
            heldImages.add(testListener.onImageEvents.last().image!!)
        }

        fakeImageReader.simulateImage(9999L)
        assertThat(evictCalls).isEqualTo(1)
        assertThat(testListener.onImageEvents.last().image).isNull()

        heldImages.forEach { it.close() }
    }

    @Test
    fun imagesAreDeliveredWhenMemoryIsLowAndEnforceMemoryLimitsIsFalse() {
        val expectedBytes =
            StreamFormat.bytesPerImage(fakeImageFormat, fakeImageSize.width, fakeImageSize.height)
        val estimator = MemoryEstimator.create(0L)
        val source =
            ImageReaderImageSource(
                fakeImageReader,
                fakeImageReader.capacity - 2,
                memoryEstimator = estimator,
                enforceMemoryLimits = false,
            )
        val testListener = TestImageListener()
        source.imageListener = testListener

        val fakeImage =
            FakeImage(fakeImageSize.width, fakeImageSize.height, fakeImageFormat.value, 12345)
        fakeImageReader.simulateImage(fakeImage, outputId)

        assertThat(testListener.onImageEvents.size).isEqualTo(1)
        val deliveredImage = testListener.onImageEvents[0].image
        assertThat(deliveredImage).isNotNull()
        assertThat(fakeImage.isClosed).isFalse()
        assertThat(estimator.memoryUsage.value).isEqualTo(expectedBytes)
        assertThat(estimator.evictableMemory.value).isEqualTo(0L)

        deliveredImage!!.close()
        assertThat(fakeImage.isClosed).isTrue()
        assertThat(estimator.memoryUsage.value).isEqualTo(0L)
        assertThat(estimator.evictableMemory.value).isEqualTo(0L)
    }

    @Test
    fun enforceMemoryLimitsFalseStillEnforcesMaxImagesCapacity() {
        val expectedBytes =
            StreamFormat.bytesPerImage(fakeImageFormat, fakeImageSize.width, fakeImageSize.height)
        val estimator = MemoryEstimator.create(0L)
        val source =
            ImageReaderImageSource.create(
                fakeImageReader,
                memoryEstimator = estimator,
                enforceMemoryLimits = false,
            )
        val testListener = TestImageListener()
        source.imageListener = testListener
        val maxImages =
            fakeImageReader.capacity - ImageReaderImageSource.IMAGE_SOURCE_CAPACITY_MARGIN

        // Deliver up to maxImages despite 0 memory capacity.
        for (i in 0 until maxImages) {
            fakeImageReader.simulateImage(1000L + i)
            assertThat(testListener.onImageEvents[i].image).isNotNull()
        }
        assertThat(estimator.memoryUsage.value).isEqualTo(expectedBytes * maxImages)
        assertThat(estimator.evictableMemory.value).isEqualTo(0L)

        // The next image exceeds maxImages and must still be dropped.
        val overflowImage =
            FakeImage(fakeImageSize.width, fakeImageSize.height, fakeImageFormat.value, 9999L)
        fakeImageReader.simulateImage(overflowImage, outputId)
        assertThat(testListener.onImageEvents.last().image).isNull()
        assertThat(overflowImage.isClosed).isTrue()
        assertThat(estimator.memoryUsage.value).isEqualTo(expectedBytes * maxImages)

        // Closing all open images releases all memory usage without drifting negative.
        testListener.onImageEvents.forEach { it.image?.close() }
        assertThat(estimator.memoryUsage.value).isEqualTo(0L)
        assertThat(estimator.evictableMemory.value).isEqualTo(0L)
        source.close()
    }

    @Test
    fun enforceMemoryLimitsFalseStillDropsImagesWhenSourceIsClosing() {
        val estimator = MemoryEstimator.create(0L)
        val source =
            ImageReaderImageSource.create(
                fakeImageReader,
                memoryEstimator = estimator,
                enforceMemoryLimits = false,
            )
        val testListener = TestImageListener()
        source.imageListener = testListener

        fakeImageReader.simulateImage(1000L)
        assertThat(testListener.onImageEvents[0].image).isNotNull()

        source.close()
        assertThat(fakeImageReader.isClosed).isFalse()

        val imageAfterClose =
            FakeImage(fakeImageSize.width, fakeImageSize.height, fakeImageFormat.value, 2000L)
        fakeImageReader.simulateImage(imageAfterClose, outputId)
        assertThat(imageAfterClose.isClosed).isTrue()
        assertThat(testListener.onImageEvents[1].image).isNull()

        testListener.onImageEvents[0].image!!.close()
        assertThat(estimator.memoryUsage.value).isEqualTo(0L)
        assertThat(fakeImageReader.isClosed).isTrue()
    }

    @Test
    fun imageReaderImageSources_forwardsEnforceMemoryLimitsForSingleOutputStream() {
        val output =
            StreamGraphImpl.OutputStreamImpl(
                id = outputId,
                size = fakeImageSize,
                format = fakeImageFormat,
                camera = CameraId("0"),
            )
        val cameraStream = CameraStream(streamId, listOf(output))
        val imageSources =
            ImageReaderImageSources(
                threads = FakeThreads.fromTestScope(TestScope()),
                cameraMetadata = FakeCameraMetadata(),
                memoryEstimator = MemoryEstimator.create(),
            )
        val defaultConfig =
            ImageSourceConfig(capacity = 4).apply {
                @Suppress("DEPRECATION")
                handler = Handler(Looper.getMainLooper())
            }
        val disabledMemoryLimitsConfig =
            ImageSourceConfig(capacity = 4).apply {
                enforceMemoryLimits = false
                @Suppress("DEPRECATION")
                handler = Handler(Looper.getMainLooper())
            }

        val defaultSource = imageSources.createImageSource(cameraStream, defaultConfig)
        val disabledMemoryLimitsSource =
            imageSources.createImageSource(cameraStream, disabledMemoryLimitsConfig)
        try {
            assertThat(
                    defaultSource.unwrapAs(ImageReaderImageSource::class.java)?.enforceMemoryLimits
                )
                .isTrue()
            assertThat(
                    disabledMemoryLimitsSource
                        .unwrapAs(ImageReaderImageSource::class.java)
                        ?.enforceMemoryLimits
                )
                .isFalse()
        } finally {
            defaultSource.close()
            disabledMemoryLimitsSource.close()
        }
    }

    private class TestImageListener : ImageListener {
        val onImageEvents = mutableListOf<OnImage>()

        data class OnImage(
            val streamId: StreamId,
            val outputId: OutputId,
            val outputTimestamp: Long,
            val image: ImageWrapper?,
        )

        override fun onImage(
            streamId: StreamId,
            outputId: OutputId,
            outputTimestamp: Long,
            image: ImageWrapper?,
        ) {
            onImageEvents.add(OnImage(streamId, outputId, outputTimestamp, image))
        }
    }
}
