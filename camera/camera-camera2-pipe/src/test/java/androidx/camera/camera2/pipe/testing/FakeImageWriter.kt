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

import androidx.annotation.GuardedBy
import androidx.camera.camera2.pipe.StreamFormat
import androidx.camera.camera2.pipe.media.ImageWriterWrapper
import androidx.camera.common.ImageWrapper
import java.lang.Class
import kotlinx.atomicfu.atomic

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
    /** Guard protecting [_queuedImages]. */
    private val lock = Any()

    /** Backing list of images successfully queued via [queueInputImage]. */
    @GuardedBy("lock") private val _queuedImages = mutableListOf<ImageWrapper>()

    /** Read-only view of images successfully queued via [queueInputImage], in submission order. */
    val queuedImages: List<ImageWrapper>
        get() = synchronized(lock) { _queuedImages.toList() }

    /** Atomic counter backing [queueAttemptCount]. */
    private val _queueAttemptCount = atomic(0)

    /** Total number of calls to [queueInputImage], including rejected attempts. */
    val queueAttemptCount: Int
        get() = _queueAttemptCount.value

    /** Atomic closed flag backing [isClosed]. */
    private val _isClosed = atomic(false)

    /** Whether [close] has been invoked on this writer. */
    val isClosed: Boolean
        get() = _isClosed.value

    /** Optional callback invoked inside [queueInputImage] to observe concurrency and ordering. */
    var onQueueInputImage: ((ImageWrapper) -> Unit)? = null

    /** Atomic listener backing [onImageReleasedListener]. */
    private val _onImageReleasedListener = atomic<ImageWriterWrapper.OnImageReleasedListener?>(null)

    /** Most recently registered [ImageWriterWrapper.OnImageReleasedListener], if any. */
    val onImageReleasedListener: ImageWriterWrapper.OnImageReleasedListener?
        get() = _onImageReleasedListener.value

    override fun queueInputImage(image: ImageWrapper): Boolean {
        _queueAttemptCount.incrementAndGet()
        return try {
            onQueueInputImage?.invoke(image)
            synchronized(lock) {
                if (isClosed || rejectQueueInputImage || _queuedImages.size >= maxImages) {
                    false
                } else {
                    _queuedImages.add(image)
                    true
                }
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
        _onImageReleasedListener.value = onImageReleasedListener
    }

    override fun close() {
        _isClosed.value = true
    }

    override fun <T : Any> unwrapAs(type: Class<T>): T? = null
}
