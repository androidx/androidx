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

import androidx.camera.camera2.pipe.MemoryEstimator
import androidx.camera.camera2.pipe.OutputId
import androidx.camera.camera2.pipe.StreamFormat
import androidx.camera.camera2.pipe.StreamId
import androidx.camera.camera2.pipe.media.OutputImage.Companion.toLogString
import androidx.camera.common.ImageWrapper
import kotlinx.atomicfu.atomic

/**
 * Immutable value class to encode external use count (bits 1..31) and closed state (bit 0) into a
 * single primitive int. This allows the state transitions can be performed atomically without
 * locks.
 */
@JvmInline
internal value class TrackedOutputImageState(val value: Int = 0) {
    val externalUseCount: Int
        get() = value ushr 1

    val isClosed: Boolean
        get() = (value and 1) != 0

    val isEvictable: Boolean
        get() = value == 0

    val isNonEvictable: Boolean
        get() = !isClosed && externalUseCount > 0

    fun withClosed(): TrackedOutputImageState = TrackedOutputImageState(value or 1)

    fun withIncrementedUse(count: Int = 1): TrackedOutputImageState =
        TrackedOutputImageState(value + (count shl 1))

    fun withDecrementedUse(): TrackedOutputImageState = TrackedOutputImageState(value - 2)
}

/**
 * Base image type for images coming out of [ImageReaderImageSource]. It additionally tracks the
 * external usage of this image and updates the evictable math at appropriate state changes.
 */
internal class TrackedOutputImage(
    private val imageReaderImageSource: ImageReaderImageSource,
    private val image: ImageWrapper,
    override val streamId: StreamId,
    override val outputId: OutputId,
    private val memoryEstimator: MemoryEstimator,
    private val enforceMemoryLimits: Boolean = true,
) : ImageWrapper by image, OutputImage {
    val bytesPerImage =
        StreamFormat.bytesPerImage(StreamFormat(image.format), image.width, image.height)

    // TrackedOutputImageState to track external use count and closed state.
    // Initial state is 0: closed = false, externalUseCount = 0, isEvictable = true.
    private val state = atomic(TrackedOutputImageState(0).value)

    /** True when this image is open and not held for external use by the app. */
    val isEvictable: Boolean
        get() = TrackedOutputImageState(state.value).isEvictable

    init {
        if (bytesPerImage > 0) {
            // A newly created image with 0 external uses and not closed is evictable unless global
            // memory limits are disabled for this stream (in which case it still counts toward
            // memoryUsage without being counted as globally evictable).
            memoryEstimator.incrementUsage(bytesPerImage, evictable = enforceMemoryLimits)
        }
    }

    @Suppress("UNCHECKED_CAST")
    override fun <T : Any> unwrapAs(type: Class<T>): T? =
        when (type) {
            TrackedOutputImage::class.java -> this as T?
            OutputImage::class.java -> this as T?
            ImageWrapper::class.java -> this as T?
            else -> image.unwrapAs(type)
        }

    fun incrementExternalUse() = updateState { it.withIncrementedUse(1) }

    fun decrementExternalUse() = updateState { it.withDecrementedUse() }

    fun addExternalUse(count: Int) {
        if (count == 0) {
            return
        }
        updateState { it.withIncrementedUse(count) }
    }

    private inline fun updateState(
        transform: (TrackedOutputImageState) -> TrackedOutputImageState
    ) {
        while (true) {
            val currentStateValue = state.value
            val currentState = TrackedOutputImageState(currentStateValue)
            val nextState = transform(currentState)

            if (currentState == nextState) {
                return
            }

            if (state.compareAndSet(currentStateValue, nextState.value)) {
                if (currentState.isNonEvictable != nextState.isNonEvictable) {
                    onNonEvictableStateChanged(nextState.isNonEvictable)
                }
                return
            }
        }
    }

    private fun onNonEvictableStateChanged(isNonEvictable: Boolean) {
        if (isNonEvictable) {
            imageReaderImageSource.incrementNonEvictableImages()
            if (enforceMemoryLimits && bytesPerImage > 0) {
                memoryEstimator.markNonEvictable(bytesPerImage)
            }
        } else {
            imageReaderImageSource.decrementNonEvictableImages()
            if (enforceMemoryLimits && bytesPerImage > 0) {
                memoryEstimator.markEvictable(bytesPerImage)
            }
        }
    }

    private fun closeState(): TrackedOutputImageState? {
        while (true) {
            val currentStateValue = state.value
            val currentState = TrackedOutputImageState(currentStateValue)
            if (currentState.isClosed) {
                return null
            }
            val nextState = currentState.withClosed()
            if (state.compareAndSet(currentStateValue, nextState.value)) {
                return currentState
            }
        }
    }

    override fun close() {
        val previousState = closeState() ?: return
        // Close underlying image exactly once, and close it *before* updating counts or memory so
        // capacity observers never see a freed slot before the ImageReader buffer is returned.
        imageReaderImageSource.closeAndDecrementImageCount(image)

        if (previousState.isNonEvictable) {
            imageReaderImageSource.decrementNonEvictableImages()
            if (bytesPerImage > 0) {
                memoryEstimator.decrementUsage(bytesPerImage)
            }
        } else if (bytesPerImage > 0) {
            memoryEstimator.decrementUsage(bytesPerImage, evictable = enforceMemoryLimits)
        }
    }

    protected fun finalize() {
        // https://kotlinlang.org/docs/java-interop.html#finalize
        // Wrapper images that are no longer reachable should be closed to avoid memory leaks.
        close()
    }

    override fun toString(): String = this.toLogString()
}
