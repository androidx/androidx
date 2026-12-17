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

package androidx.camera.core

import android.util.Pair
import androidx.camera.core.impl.CaptureConfig
import androidx.camera.core.impl.TagBundle
import androidx.camera.core.impl.utils.executor.CameraXExecutors
import androidx.camera.testing.fakes.FakeCameraCaptureResult
import androidx.camera.testing.impl.fakes.FakeImageReaderProxy
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.internal.DoNotInstrument

/** Robolectric unit tests for [MetadataImageReader]. */
@RunWith(RobolectricTestRunner::class)
@DoNotInstrument
@Config(sdk = [Config.ALL_SDKS])
class MetadataImageReaderRobolectricTest {

    @Test
    fun onCaptureBufferLost_discardsPendingResultSoOlderZslFrameMatches() {
        val fakeReader = FakeImageReaderProxy(4)
        val metadataImageReader = MetadataImageReader(fakeReader)
        val matchedImages = mutableListOf<ImageProxy>()
        metadataImageReader.setOnImageAvailableListener(
            { reader -> reader.acquireNextImage()?.let { matchedImages.add(it) } },
            CameraXExecutors.directExecutor(),
        )
        try {
            val droppedLiveResult =
                FakeCameraCaptureResult().apply {
                    timestamp = 200L
                    setTagBundle(TagBundle.create(Pair(CaptureConfig.CAPTURE_CONFIG_ID_TAG_KEY, 1)))
                }
            metadataImageReader.cameraCaptureCallback.onCaptureCompleted(1, droppedLiveResult)
            metadataImageReader.cameraCaptureCallback.onCaptureBufferLost(1)

            // An older ZSL reprocessed frame arrives before its capture result; without discarding
            // the orphaned live result (200L), removeStaleData() would close this image (100L).
            val zslTag = TagBundle.create(Pair(CaptureConfig.CAPTURE_CONFIG_ID_TAG_KEY, 2))
            fakeReader.triggerImageAvailable(zslTag, 100L)
            val zslResult =
                FakeCameraCaptureResult().apply {
                    timestamp = 100L
                    setTagBundle(zslTag)
                }
            metadataImageReader.cameraCaptureCallback.onCaptureCompleted(2, zslResult)

            assertThat(matchedImages).hasSize(1)
            assertThat(matchedImages[0].imageInfo.timestamp).isEqualTo(100L)
            matchedImages[0].close()
        } finally {
            metadataImageReader.close()
        }
    }

    @Test
    fun onCaptureBufferLost_defaultOrMismatchedId_preservesPendingResult() {
        val fakeReader = FakeImageReaderProxy(4)
        val metadataImageReader = MetadataImageReader(fakeReader)
        val matchedImages = mutableListOf<ImageProxy>()
        metadataImageReader.setOnImageAvailableListener(
            { reader -> reader.acquireNextImage()?.let { matchedImages.add(it) } },
            CameraXExecutors.directExecutor(),
        )
        try {
            val tag = TagBundle.create(Pair(CaptureConfig.CAPTURE_CONFIG_ID_TAG_KEY, 5))
            val result =
                FakeCameraCaptureResult().apply {
                    timestamp = 150L
                    setTagBundle(tag)
                }
            metadataImageReader.cameraCaptureCallback.onCaptureCompleted(5, result)
            metadataImageReader.cameraCaptureCallback.onCaptureBufferLost(CaptureConfig.DEFAULT_ID)
            metadataImageReader.cameraCaptureCallback.onCaptureBufferLost(6)

            fakeReader.triggerImageAvailable(tag, 150L)

            assertThat(matchedImages).hasSize(1)
            assertThat(matchedImages[0].imageInfo.timestamp).isEqualTo(150L)
            matchedImages[0].close()
        } finally {
            metadataImageReader.close()
        }
    }

    @Test
    fun onCaptureBufferLost_closesLateSurvivingImageWithoutExhaustingCapacity() {
        val maxImages = 2
        val fakeReader = FakeImageReaderProxy(maxImages)
        val metadataImageReader = MetadataImageReader(fakeReader)
        val matchedImages = mutableListOf<ImageProxy>()
        metadataImageReader.setOnImageAvailableListener(
            { reader -> reader.acquireNextImage()?.let { matchedImages.add(it) } },
            CameraXExecutors.directExecutor(),
        )
        try {
            // Simulate repeated simultaneous captures where another stream lost its buffer after
            // onCaptureCompleted, and this surviving stream's image arrives afterward.
            for (i in 1..maxImages + 1) {
                val timestamp = i * 100L
                val tag = TagBundle.create(Pair(CaptureConfig.CAPTURE_CONFIG_ID_TAG_KEY, i))
                val result =
                    FakeCameraCaptureResult().apply {
                        this.timestamp = timestamp
                        setTagBundle(tag)
                    }
                metadataImageReader.cameraCaptureCallback.onCaptureCompleted(i, result)
                metadataImageReader.cameraCaptureCallback.onCaptureBufferLost(i)

                val lateSurvivingImage = fakeReader.triggerImageAvailable(tag, timestamp)
                assertThat(lateSurvivingImage.isClosed).isTrue()
            }
            assertThat(matchedImages).isEmpty()

            // A subsequent capture delivering image before capture result must still match
            // cleanly without stalling on MAX_IMAGES.
            val nextId = maxImages + 2
            val nextTimestamp = nextId * 100L
            val nextTag = TagBundle.create(Pair(CaptureConfig.CAPTURE_CONFIG_ID_TAG_KEY, nextId))
            fakeReader.triggerImageAvailable(nextTag, nextTimestamp)
            val nextResult =
                FakeCameraCaptureResult().apply {
                    timestamp = nextTimestamp
                    setTagBundle(nextTag)
                }
            metadataImageReader.cameraCaptureCallback.onCaptureCompleted(nextId, nextResult)

            assertThat(matchedImages).hasSize(1)
            assertThat(matchedImages[0].imageInfo.timestamp).isEqualTo(nextTimestamp)
            matchedImages[0].close()
        } finally {
            metadataImageReader.close()
        }
    }

    @Test
    fun close_closesPendingUnmatchedImages() {
        val fakeReader = FakeImageReaderProxy(2)
        val metadataImageReader = MetadataImageReader(fakeReader)
        metadataImageReader.setOnImageAvailableListener({}, CameraXExecutors.directExecutor())

        val tag = TagBundle.create(Pair(CaptureConfig.CAPTURE_CONFIG_ID_TAG_KEY, 1))
        val pendingImage = fakeReader.triggerImageAvailable(tag, 100L)
        assertThat(pendingImage.isClosed).isFalse()

        metadataImageReader.close()

        assertThat(pendingImage.isClosed).isTrue()
    }
}
