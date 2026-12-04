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

package androidx.camera.camera2.pipe.testing

import androidx.camera.camera2.pipe.StreamFormat
import androidx.camera.camera2.pipe.media.ImageWriterWrapper
import androidx.camera.common.ImageWrapper
import java.lang.Class

/**
 * Fake implementation of [ImageWriterWrapper] for unit tests.
 *
 * Enforces [maxImages] capacity and [ImageWriterWrapper.queueInputImage] ownership transfer
 * semantics (closing every passed [ImageWrapper] whether queueing succeeds or fails).
 */
internal class FakeImageWriter(
    override val format: Int = StreamFormat.YUV_420_888.value,
    override val maxImages: Int = 4,
    /** When true, [queueInputImage] rejects incoming images and returns `false`. */
    var rejectQueueInputImage: Boolean = false,
) : ImageWriterWrapper {
    /** Backing list of images successfully queued via [queueInputImage]. */
    private val _queuedImages = mutableListOf<ImageWrapper>()

    /** Read-only view of images successfully queued via [queueInputImage], in submission order. */
    val queuedImages: List<ImageWrapper>
        get() = _queuedImages

    /** Total number of calls to [queueInputImage], including rejected attempts. */
    var queueAttemptCount: Int = 0
        private set

    /** Whether [close] has been invoked on this writer. */
    var isClosed: Boolean = false
        private set

    /** Most recently registered [ImageWriterWrapper.OnImageReleasedListener], if any. */
    var onImageReleasedListener: ImageWriterWrapper.OnImageReleasedListener? = null
        private set

    override fun queueInputImage(image: ImageWrapper): Boolean {
        queueAttemptCount++
        return try {
            if (isClosed || rejectQueueInputImage || _queuedImages.size >= maxImages) {
                false
            } else {
                _queuedImages.add(image)
                true
            }
        } finally {
            image.close()
        }
    }

    override fun dequeueInputImage(): ImageWrapper {
        check(!isClosed) { "ImageWriter is closed" }
        return FakeImage(640, 480, format, 0L)
    }

    override fun setOnImageReleasedListener(
        onImageReleasedListener: ImageWriterWrapper.OnImageReleasedListener
    ) {
        this.onImageReleasedListener = onImageReleasedListener
    }

    override fun close() {
        isClosed = true
    }

    override fun <T : Any> unwrapAs(type: Class<T>): T? = null
}
