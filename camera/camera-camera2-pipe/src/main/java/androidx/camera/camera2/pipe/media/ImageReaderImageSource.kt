/*
 * Copyright 2024 The Android Open Source Project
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

import android.hardware.camera2.CameraCharacteristics
import android.media.ImageReader
import android.os.Build
import android.os.Handler
import android.view.Surface
import androidx.camera.camera2.pipe.CameraMetadata
import androidx.camera.camera2.pipe.CameraPipe
import androidx.camera.camera2.pipe.CameraStream
import androidx.camera.camera2.pipe.ImageSourceConfig
import androidx.camera.camera2.pipe.MemoryEstimator
import androidx.camera.camera2.pipe.OutputId
import androidx.camera.camera2.pipe.StreamFormat
import androidx.camera.camera2.pipe.StreamId
import androidx.camera.camera2.pipe.core.HandlerExecutor
import androidx.camera.camera2.pipe.core.Log
import androidx.camera.camera2.pipe.core.Threads
import androidx.camera.common.ImageWrapper
import java.lang.Class
import java.util.concurrent.Executor
import javax.inject.Inject
import kotlinx.atomicfu.atomic
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet

internal class ImageReaderImageSources
@Inject
constructor(
    private val threads: Threads,
    cameraMetadata: CameraMetadata,
    private val memoryEstimator: MemoryEstimator,
    private val cameraPipeConfig: CameraPipe.Config? = null,
) : ImageSources {

    // See: b/172464059
    //
    // The ImageReader has an internal limit of 64 images by design, but depending on the device
    // specific camera HAL (Which can be different per device) there is an additional number of
    // images that are reserved by the Camera HAL which reduces this number. If, for example,
    // the HAL reserves 8 images, you have a maximum of 56 (64 - 8).
    private val maxImageReaderCapacity by lazy {
        ImageReaderImageSource.BUFFER_QUEUE_MAX_CAPACITY -
            (cameraMetadata[CameraCharacteristics.REQUEST_PIPELINE_MAX_DEPTH]
                ?: ImageReaderImageSource.DEFAULT_PIPELINE_MAX_DEPTH)
    }

    override fun createImageSource(
        cameraStream: CameraStream,
        imageSourceConfig: ImageSourceConfig,
    ): ImageSource {
        return create(
            cameraStream,
            imageSourceConfig.capacity,
            imageSourceConfig.usageFlags,
            imageSourceConfig.defaultDataSpace,
            imageSourceConfig.defaultHardwareBufferFormat,
            imageSourceConfig.enableConcurrentOutputs,
            @Suppress("DEPRECATION") imageSourceConfig.handler,
            @Suppress("DEPRECATION") imageSourceConfig.executor,
            imageSourceConfig.enforceMemoryLimits,
        )
    }

    fun create(
        cameraStream: CameraStream,
        capacity: Int,
        usageFlags: Long?,
        defaultDataSpace: Int?,
        defaultHardwareBufferFormat: Int?,
        enableConcurrentOutputs: Boolean,
        handler: Handler? = null,
        executor: Executor? = null,
        enforceMemoryLimits: Boolean = true,
    ): ImageSource {
        require(cameraStream.outputs.isNotEmpty()) { "$cameraStream must have outputs." }
        require(capacity > 0) { "Capacity ($capacity) must be > 0" }
        if (enableConcurrentOutputs) {
            check(cameraStream.outputs.size > 1) {
                "Cannot enable concurrent outputs for a single output camera stream."
            }
        }

        val handlerProvider = { handler ?: threads.camera2Handler }
        val executorProvider = {
            executor ?: handler?.let { HandlerExecutor(it) } ?: threads.lightweightExecutor
        }

        val imageReaderCapacity = clampImageReaderCapacity(capacity, maxImageReaderCapacity)

        if (cameraStream.outputs.size == 1) {
            if (executor != null) {
                Log.warn {
                    "Ignoring executor ($executor) for $cameraStream. Single-output ImageReader " +
                        "only supports setting a Handler."
                }
            }
            val output = cameraStream.outputs.single()
            val imageReader =
                AndroidImageReader.create(
                    output.size.width,
                    output.size.height,
                    output.format.value,
                    imageReaderCapacity,
                    usageFlags,
                    defaultDataSpace,
                    defaultHardwareBufferFormat,
                    cameraStream.id,
                    output.id,
                    handlerProvider(),
                )
            return ImageReaderImageSource.create(imageReader, memoryEstimator, enforceMemoryLimits)
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (defaultDataSpace != null) {
                Log.warn {
                    "Ignoring DataSpace ($defaultDataSpace) " +
                        "for $cameraStream. MultiResolutionImageReader does not support " +
                        "setting the default DataSpace."
                }
            }
            if (defaultHardwareBufferFormat != null) {
                Log.warn {
                    "Ignoring HardwareBufferFormat ($defaultHardwareBufferFormat) " +
                        "for $cameraStream. MultiResolutionImageReader does not support " +
                        "setting the default HardwareBufferFormat."
                }
            }
            if (executor != null && handler != null) {
                Log.warn {
                    "Both handler ($handler) and executor ($executor) were provided for " +
                        "$cameraStream. MultiResolutionImageReader will use executor and ignore " +
                        "handler."
                }
            }
            val imageReader =
                AndroidMultiResolutionImageReader.create(
                    cameraStream,
                    imageReaderCapacity,
                    executorProvider(),
                    usageFlags,
                    enableConcurrentOutputs,
                    cameraPipeConfig?.platformApiCompat,
                )
            return ImageReaderImageSource.create(imageReader, memoryEstimator, enforceMemoryLimits)
        }

        // If we reach this point, it's likely the user asked for MultiResolutionImageReader,
        // but it was not possible to create it due to the SDK the code is running on.
        throw IllegalStateException("Failed to create an ImageSource for $cameraStream!")
    }

    private fun clampImageReaderCapacity(desired: Int, maxImageReaderCapacity: Int): Int {
        // Increase the internal capacity of the ImageReader so that the final capacity of the
        // ImageSource matches the requested capacity.
        //
        // As an example, if the consumer requests "40", the ImageReader will be created with
        // a capacity of "42", which will allow the consumer to hold exactly 40 images without
        // stalling the camera pipeline.
        return maxOf(
            1 + ImageReaderImageSource.IMAGE_SOURCE_CAPACITY_MARGIN,
            minOf(
                desired + ImageReaderImageSource.IMAGE_SOURCE_CAPACITY_MARGIN,
                maxImageReaderCapacity,
            ),
        )
    }
}

/** An ImageReaderImageSource implements an [ImageSource] using an [ImageReader] */
public class ImageReaderImageSource(
    private val imageReader: ImageReaderWrapper,
    internal val maxImages: Int,
    internal val usageFlags: Long? = imageReader.usageFlags,
    private val memoryEstimator: MemoryEstimator,
    internal val enforceMemoryLimits: Boolean = true,
) : ImageSource {
    public companion object {
        public const val BUFFER_QUEUE_MAX_CAPACITY: Int = 64
        public const val DEFAULT_PIPELINE_MAX_DEPTH: Byte = 10
        public const val IMAGE_SOURCE_CAPACITY_MARGIN: Int = 2

        public fun create(
            imageReader: ImageReaderWrapper,
            memoryEstimator: MemoryEstimator,
            enforceMemoryLimits: Boolean = true,
        ): ImageSource {
            // Reduce the maxImages of the ImageSource relative to the ImageReader to ensure there
            // is enough headroom to avoid acquiring too many images that could otherwise stall the
            // camera or trigger IllegalStateExceptions from the underlying ImageReader.
            val maxImages = imageReader.capacity - IMAGE_SOURCE_CAPACITY_MARGIN
            return ImageReaderImageSource(
                imageReader,
                maxImages,
                memoryEstimator = memoryEstimator,
                enforceMemoryLimits = enforceMemoryLimits,
            )
        }
    }

    private val state = atomic(State.ACTIVE)

    private val _imageCountFlow = MutableStateFlow(0)
    override val openImages: StateFlow<Int> = _imageCountFlow.asStateFlow()

    private val _nonEvictableImages = MutableStateFlow(0)

    /**
     * Flow of the count of open images that are currently held externally and cannot be evicted.
     */
    internal val nonEvictableImages: StateFlow<Int> = _nonEvictableImages.asStateFlow()

    private val _primaryOutputIdFlow = MutableStateFlow<OutputId?>(null)

    /**
     * Flow of the primary OutputId for this ImageSource. It is chosen by picking the first output
     * in the list of outputs of the associated Stream. As the expected set of outputs change this
     * value may change if the new expected outputs list doesn't contain the current default output.
     */
    internal val primaryOutputIdFlow: StateFlow<OutputId?> = _primaryOutputIdFlow.asStateFlow()

    private val ImageWrapper.estimatedBytes: Long
        get() = StreamFormat.bytesPerImage(StreamFormat(format), width, height)

    override val surface: Surface = imageReader.surface

    override var imageListener: ImageListener? by atomic(null)
    override var expectedOutputsListener: ExpectedOutputsListener? by atomic(null)
    internal var onOverCapacity: (() -> Boolean)? by atomic(null)

    init {
        imageReader.onImageListener =
            ImageReaderWrapper.OnImageListener { streamId, outputId, image ->
                onImage(streamId, outputId, image)
            }

        imageReader.onExpectedOutputsListener =
            ImageReaderWrapper.OnExpectedOutputsListener { timestamp, outputIds ->
                if (!outputIds.contains(_primaryOutputIdFlow.value)) {
                    _primaryOutputIdFlow.value = outputIds.firstOrNull()
                }
                expectedOutputsListener?.onExpectedOutputs(timestamp, outputIds)
            }
    }

    @Suppress("UNCHECKED_CAST")
    override fun <T : Any> unwrapAs(type: Class<T>): T? =
        when (type) {
            ImageReaderImageSource::class.java -> this as T?
            else -> imageReader.unwrapAs(type)
        }

    override fun close() {
        // If this is the first time this is invoked, update the state from ACTIVE to CLOSING and
        // flush unused images from the pool. This does *not* immediately close the underlying
        // ImageReader unless there are no outstanding images.
        if (state.compareAndSet(expect = State.ACTIVE, update = State.CLOSING)) {
            flushOrCloseIfEmpty()
        }
    }

    override fun toString(): String = "ImageSource($imageReader)"

    override fun discardFreeBuffers() {
        if (state.value == State.CLOSED) {
            Log.debug { "Calling discardFreeBuffers on $this on closed image source." }
            return
        }
        imageReader.discardFreeBuffers()
    }

    override fun flush() {
        if (state.value == State.CLOSED) {
            Log.debug { "Calling flush on $this on closed image source." }
            return
        }
        imageReader.flush()
    }

    internal fun incrementNonEvictableImages() = _nonEvictableImages.update { it + 1 }

    internal fun decrementNonEvictableImages() = _nonEvictableImages.update { it - 1 }

    /**
     * Returns true if at least one image delivered from this source is open and not held
     * externally. Only call this from [onImage]: the open image count then includes the arriving
     * image, which has not been delivered yet and so is excluded here.
     */
    private fun hasEvictableImages(): Boolean =
        _imageCountFlow.value - 1 > _nonEvictableImages.value

    private fun onImage(streamId: StreamId, outputId: OutputId, image: ImageWrapper) {
        // Always increment the imageCount before acquireNextImage
        val currentImageCount = _imageCountFlow.updateAndGet { it + 1 }

        val outputListener = imageListener
        if (outputListener == null) {
            // If there is nowhere to send the image, close it and decrement the imageCount.
            closeAndDecrementImageCount(image)
            return
        }

        val isInactive = state.value != State.ACTIVE
        val isLowMemory =
            enforceMemoryLimits && !memoryEstimator.canAllocateNow(image.estimatedBytes)
        var isOverCapacity = currentImageCount > maxImages
        if (isOverCapacity && !isInactive && !isLowMemory) {
            val evict = onOverCapacity
            while (
                evict != null &&
                    _imageCountFlow.value > maxImages &&
                    hasEvictableImages() &&
                    evict()
            ) {
                // Evicted a buffered frame; re-check count.
            }
            isOverCapacity = _imageCountFlow.value > maxImages
        }
        // If there are too many images that are currently being held or the ImageSource is in
        // a CLOSING or CLOSED state, or we are low on memory budget: close the image, decrement the
        // imageCount, and let the outputListener know that an image was received but that it was
        // dropped (by passing null for the image).
        if (isOverCapacity || isInactive || isLowMemory) {
            when {
                isLowMemory ->
                    Log.warn {
                        "Dropping image from $streamId at ${image.timestamp} due to low memory budget. " +
                            "Usage: ${memoryEstimator.memoryUsage.value} bytes, requested: ${image.estimatedBytes} bytes."
                    }
                isInactive ->
                    Log.warn {
                        "Dropping image from $streamId at ${image.timestamp} because ImageSource is not active. " +
                            "State: ${state.value}."
                    }

                else ->
                    Log.warn {
                        "Dropping $image from $streamId, ${_imageCountFlow.value - 1} / $maxImages acquired."
                    }
            }
            val outputTimestamp = image.timestamp
            closeAndDecrementImageCount(image)
            outputListener.onImage(streamId, outputId, outputTimestamp, image = null)
            return
        }

        // Wrap and track the image, and pass it along to the outputListener, which is now
        // responsible for closing the image when it is done with it.
        outputListener.onImage(
            streamId,
            outputId,
            image.timestamp,
            TrackedOutputImage(
                this,
                image,
                streamId,
                outputId,
                memoryEstimator,
                enforceMemoryLimits = enforceMemoryLimits,
            ),
        )
    }

    internal fun closeAndDecrementImageCount(image: ImageWrapper) {
        // This must be called *exactly* once for each image that is closed.
        image.close()
        _imageCountFlow.updateAndGet { it - 1 }
        if (state.value != State.ACTIVE) {
            flushOrCloseIfEmpty()
        }
    }

    private fun flushOrCloseIfEmpty() {
        // Assumption: This method is ONLY called if the current state is CLOSING or CLOSED.
        if (state.value == State.CLOSED) {
            return
        }

        // If the imageCount is zero, or has just reached zero, update the state to CLOSED and call
        // close on the imageReader exactly once.
        if (_imageCountFlow.value == 0) {
            if (state.compareAndSet(State.CLOSING, State.CLOSED)) {
                imageReader.close()
            }
            return
        }

        // If we reach this point, this ImageSource is CLOSING. Actively flush and discard free
        // buffers to reduce memory usage as individual images are closed.
        imageReader.flush()
    }

    private enum class State {
        ACTIVE,
        CLOSING,
        CLOSED,
    }
}
