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

import android.hardware.camera2.MultiResolutionImageReader
import android.hardware.camera2.params.MultiResolutionStreamInfo
import android.hardware.camera2.params.OutputConfiguration
import android.media.Image
import android.media.ImageReader
import android.os.Build
import android.os.Handler
import android.view.Surface
import androidx.annotation.RequiresApi
import androidx.camera.camera2.pipe.CameraStream
import androidx.camera.camera2.pipe.OutputId
import androidx.camera.camera2.pipe.OutputStream
import androidx.camera.camera2.pipe.PlatformApiCompat
import androidx.camera.camera2.pipe.StreamFormat
import androidx.camera.camera2.pipe.StreamId
import androidx.camera.camera2.pipe.compat.Api28Compat
import androidx.camera.camera2.pipe.compat.Api29Compat
import androidx.camera.camera2.pipe.compat.Api33Compat
import androidx.camera.camera2.pipe.compat.Api37Compat
import androidx.camera.camera2.pipe.core.Log
import androidx.camera.camera2.pipe.isMultiResolutionRaw
import java.lang.Class
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.Executor
import kotlinx.atomicfu.atomic

/** Implements an [ImageReaderWrapper] using an [ImageReader]. */
public class AndroidImageReader
internal constructor(
    private val imageReader: ImageReader,
    override val capacity: Int,
    override val usageFlags: Long?,
    private val streamId: StreamId,
    private val outputId: OutputId,
) : ImageReaderWrapper, ImageReader.OnImageAvailableListener {
    private val outputIdSet = setOf(outputId)

    override val surface: Surface = imageReader.surface

    override var onImageListener: ImageReaderWrapper.OnImageListener? by atomic(null)

    override var onExpectedOutputsListener: ImageReaderWrapper.OnExpectedOutputsListener? by
        atomic(null)

    override fun onImageAvailable(reader: ImageReader?) {
        if (reader == null) return

        val imageListener = onImageListener
        if (imageListener == null) {
            reader.closeNext()
            return
        }

        val expectedOutputsListener = onExpectedOutputsListener

        val wrappedImage = reader.acquireNext() ?: return
        val timestamp = wrappedImage.timestamp

        if (expectedOutputsListener != null) {
            expectedOutputsListener.onExpectedOutputs(timestamp, outputIdSet)
        }
        imageListener.onImage(streamId, outputId, wrappedImage)
    }

    override fun close(): Unit = imageReader.close()

    override fun flush() {
        // acquireLatestImage will acquire the most recent image and internally close any image that
        // is older, this call ensures any pending images are closed before calling
        // discardFreeBuffers to ensure we release as much memory as possible.
        try {
            imageReader.acquireLatestImage()?.close()
        } catch (_: IllegalStateException) {
            Log.debug {
                "Failed to acquireLatestImage for $this. Expected if invoked after close()."
            }
        }

        discardFreeBuffers()
    }

    override fun discardFreeBuffers() {
        // ImageReaders are pools of shared memory that is not actively released until the
        // ImageReader is closed. This method call actively frees these unused buffers from the
        // internal buffer pool.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                Api28Compat.discardFreeBuffers(imageReader)
            } catch (_: IllegalStateException) {
                // When ImageSource is closed, the underlying ImageReader is not immediately closed,
                // because there may be outstanding images. At that point,  whenever an image is
                // closed, the wrapped image calls discardFreeBuffers under the hood to immediately
                // deallocate memory. Hence, it's reasonable for discardFreeBuffers or flush to
                // still be callable even after close.
                Log.debug {
                    "Failed to discardFreeBuffers on $this. Expected if invoked after close()."
                }
            }
        }
    }

    @Suppress("UNCHECKED_CAST")
    override fun <T : Any> unwrapAs(type: Class<T>): T? =
        when (type) {
            ImageReader::class.java -> imageReader as T?
            else -> null
        }

    override fun toString(): String {
        return "ImageReader@${super.hashCode().toString(16)}" +
            "-${StreamFormat(imageReader.imageFormat).name}" +
            "-w${imageReader.width}h${imageReader.height}"
    }

    public companion object {
        /**
         * Create and configure a new ImageReader instance as an [ImageReaderWrapper].
         *
         * See [ImageReader.newInstance] for details.
         */
        public fun create(
            width: Int,
            height: Int,
            format: Int,
            capacity: Int,
            usageFlags: Long?,
            defaultDataSpace: Int?,
            defaultHardwareBufferFormat: Int?,
            streamId: StreamId,
            outputId: OutputId,
            handler: Handler,
        ): ImageReaderWrapper {
            require(width > 0) { "Width ($width) must be > 0" }
            require(height > 0) { "Height ($height) must be > 0" }
            require(capacity > 0) { "Capacity ($capacity) must be > 0" }

            // Warnings for unsupported features:
            if (usageFlags != null && Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                Log.warn {
                    "Ignoring ImageReader usage ($usageFlags) " +
                        "for $outputId. Android ${Build.VERSION.SDK_INT} does not " +
                        "support creating ImageReaders with usage flags. " +
                        "This may lead to unexpected behaviors."
                }
            }
            if (defaultDataSpace != null && Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                Log.warn {
                    "Ignoring defaultDataSpace ($defaultDataSpace) " +
                        "for $outputId. Android ${Build.VERSION.SDK_INT} does not " +
                        "support creating ImageReaders with defaultDataSpace. " +
                        "This may lead to unexpected behaviors."
                }
            }
            if (
                defaultHardwareBufferFormat != null &&
                    Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU
            ) {
                Log.warn {
                    "Ignoring defaultHardwareBufferFormat ($defaultHardwareBufferFormat) " +
                        "for $outputId. Android ${Build.VERSION.SDK_INT} does not " +
                        "support creating ImageReaders with defaultHardwareBufferFormat. " +
                        "This may lead to unexpected behaviors."
                }
            }

            // Create and configure a new ImageReader based on the current Android SDK
            val imageReader =
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    Api33Compat.newImageReaderFromImageReaderBuilder(
                        width = width,
                        height = height,
                        imageFormat = format,
                        maxImages = capacity,
                        usage = usageFlags,
                        defaultDataSpace = defaultDataSpace,
                        defaultHardwareBufferFormat = defaultHardwareBufferFormat,
                    )
                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    if (usageFlags != null) {
                        Api29Compat.imageReaderNewInstance(
                            width,
                            height,
                            format,
                            capacity,
                            usageFlags,
                        )
                    } else {
                        ImageReader.newInstance(width, height, format, capacity)
                    }
                } else {
                    ImageReader.newInstance(width, height, format, capacity)
                }

            // Create the ImageSource and wire it up to the onImageAvailableListener
            val androidImageReader =
                AndroidImageReader(imageReader, capacity, usageFlags, streamId, outputId)
            imageReader.setOnImageAvailableListener(androidImageReader, handler)
            return androidImageReader
        }
    }
}

/** Implements an [ImageReaderWrapper] using a [MultiResolutionImageReader]. */
@RequiresApi(31)
public class AndroidMultiResolutionImageReader(
    private val multiResolutionImageReader: MultiResolutionImageReader,
    private val streamFormat: StreamFormat?,
    override val capacity: Int,
    override val usageFlags: Long?,
    private val streamId: StreamId,
    internal val outputConfigurations: List<OutputConfiguration>,
    private val streamInfoToOutputIdMap: Map<MultiResolutionStreamInfo, OutputId>,
    private val surfaceToOutputIdMap: Map<Surface, OutputId>,
    private val concurrentOutputsEnabled: Boolean,
    private val outputIdToFormatMap: Map<OutputId, StreamFormat> = emptyMap(),
) : ImageReaderWrapper, ImageReader.OnImageAvailableListener, CameraOnActiveOutputSurfacesListener {
    private val singleOutputIdSets = surfaceToOutputIdMap.mapValues { setOf(it.value) }
    private val imageReaderSet = CopyOnWriteArraySet<ImageReader>()

    override val surface: Surface
        get() = multiResolutionImageReader.surface

    override var onImageListener: ImageReaderWrapper.OnImageListener? by atomic(null)

    override var onExpectedOutputsListener: ImageReaderWrapper.OnExpectedOutputsListener? by
        atomic(null)

    override fun onImageAvailable(reader: ImageReader?) {
        if (reader == null) return
        imageReaderSet.add(reader)

        val imageListener = onImageListener
        if (imageListener == null) {
            reader.closeNext()
            return
        }

        val expectedOutputsListener = onExpectedOutputsListener

        val wrappedImage = reader.acquireNext() ?: return
        val timestamp = wrappedImage.timestamp

        // MultiResolutionImageReaders produce images from multiple sub-ImageReaders, in order
        // to figure out which output the image is from, we have to first look up the
        // StreamInfo from the MultiResolutionImageReader instance, and then use it to look it
        // up in the outputMap that was used to create the MultiResolutionImageReader.
        val streamInfo = multiResolutionImageReader.getStreamInfoForImageReader(reader)
        val outputId =
            checkNotNull(streamInfoToOutputIdMap[streamInfo]) {
                "$this: Failed to find OutputId for $reader based on streamInfo $streamInfo!"
            }

        if (expectedOutputsListener != null && !concurrentOutputsEnabled) {
            // For non-concurrent streams, we cannot rely on onActiveOutputSurfaces. Hence, we
            // fire the expected outputs listener here.
            expectedOutputsListener.onExpectedOutputs(timestamp, setOf(outputId))
        }

        // Note: During camera switches, MultiResolutionImageReader does not guarantee that
        // images will always be in monotonically increasing order. The primary reason for this
        // is when a camera switches from one lens to another, which can cause the camera
        // to produce overlapping images from each sensor and can be delivered out of order.
        imageListener.onImage(streamId, outputId, wrappedImage)
    }

    override fun onActiveOutputSurfaces(
        activeOutputSurfaces: List<Surface>,
        timestamp: Long,
        frameNumber: Long,
    ) {
        val expectedOutputs =
            if (activeOutputSurfaces.size == 1) {
                // Optimization: Since most calls on this listener are expected to have just one
                // Surface. Use the precomputed sets to avoid creating a new one each time.
                val surface = activeOutputSurfaces[0]
                checkNotNull(singleOutputIdSets[surface]) {
                    "Unrecognized active surface in $streamId: $surface"
                }
            } else {
                activeOutputSurfaces
                    .map { surface ->
                        checkNotNull(surfaceToOutputIdMap[surface]) {
                            "Unrecognized active surface in $streamId: $surface"
                        }
                    }
                    .toSet()
            }
        onExpectedOutputsListener?.onExpectedOutputs(timestamp, expectedOutputs)
    }

    override fun close(): Unit = multiResolutionImageReader.close()

    override fun flush() {
        // ImageReaders are pools of shared memory that is not actively released until the
        // ImageReader is closed. This method call actively frees these unused buffers from the
        // internal buffer pool(s).
        try {
            multiResolutionImageReader.flush()
        } catch (_: IllegalStateException) {
            // See [AndroidImageReaders.discardFreeBuffers].
            Log.debug { "Failed to flush $this. Expected if invoked after close()." }
        }
    }

    override fun discardFreeBuffers() {
        for (imageReader in imageReaderSet) {
            try {
                imageReader.discardFreeBuffers()
            } catch (_: IllegalStateException) {
                // See [AndroidImageReaders.discardFreeBuffers].
                Log.debug {
                    "Failed to discardFreeBuffers on $this. Expected if invoked after close()."
                }
            }
        }
    }

    @Suppress("UNCHECKED_CAST")
    override fun <T : Any> unwrapAs(type: Class<T>): T? =
        when (type) {
            AndroidMultiResolutionImageReader::class.java -> this as T?
            MultiResolutionImageReader::class.java -> multiResolutionImageReader as T?
            else -> null
        }

    override fun toString(): String {
        val sizeString =
            streamInfoToOutputIdMap.entries.joinToString(prefix = "[", postfix = "]") {
                (streamInfo, outputId) ->
                val formatSuffix =
                    if (streamFormat == null) {
                        outputIdToFormatMap[outputId]?.let { ":${it.name}" } ?: ""
                    } else {
                        ""
                    }
                "${streamInfo.physicalCameraId}:w${streamInfo.width}h${streamInfo.height}$formatSuffix"
            }
        val formatString = streamFormat?.let { "-${it.name}" } ?: ""
        return "MultiResolutionImageReader@${super.hashCode().toString(16)}" +
            formatString +
            "-$sizeString"
    }

    public companion object {
        @RequiresApi(31)
        public fun create(
            outputFormat: Int?,
            streamId: StreamId,
            outputs: List<OutputStream>,
            capacity: Int,
            executor: Executor,
            usageFlags: Long?,
            enableConcurrentOutputs: Boolean,
            platformApiCompat: PlatformApiCompat? = null,
        ): ImageReaderWrapper {
            require(outputs.isNotEmpty()) { "Outputs cannot be empty!" }
            require(capacity > 0) { "Capacity ($capacity) must be > 0" }
            if (enableConcurrentOutputs) {
                require(Build.VERSION.SDK_INT >= 37) {
                    "Concurrent MultiResolutionImageReaders are not supported on this device"
                }
            }

            if (usageFlags != null) {
                // Usage flags affect output timestamp base matching in FrameDistributor; silently
                // ignoring them below API 36 would cause timestamp offset mismatches.
                require(Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
                    "Usage flags for MultiResolutionImageReaders are only supported on API >= 36"
                }
            }

            // Create and configure a new MultiResolutionImageReader
            val firstOutputFormat = outputs.first().format
            val hasTheSameFormat = outputs.all { it.format == firstOutputFormat }
            val streamInfoToOutputIdMap: Map<MultiResolutionStreamInfo, OutputId>
            val multiResolutionImageReader: MultiResolutionImageReader
            val streamFormat: StreamFormat?

            if (hasTheSameFormat) {
                val singleFormat = outputFormat ?: firstOutputFormat.value
                streamInfoToOutputIdMap = outputs.associate {
                    MultiResolutionStreamInfo(it.size.width, it.size.height, it.camera.value) to
                        it.id
                }
                val streamInfos = streamInfoToOutputIdMap.keys
                multiResolutionImageReader =
                    if (Build.VERSION.SDK_INT >= 37) {
                        Api37Compat.buildMultiResolutionImageReader(
                            streamInfos,
                            singleFormat,
                            capacity,
                            usageFlags,
                            enableConcurrentOutputs,
                        )
                    } else if (
                        usageFlags != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA
                    ) {
                        MultiResolutionImageReader(streamInfos, singleFormat, capacity, usageFlags)
                    } else {
                        check(usageFlags == null)
                        MultiResolutionImageReader(streamInfos, singleFormat, capacity)
                    }
                streamFormat = StreamFormat(singleFormat)
            } else {
                require(outputs.all { it.format.isMultiResolutionRaw() }) {
                    "Differing formats in MultiResolutionImageReader are only supported for RAW formats"
                }
                require(
                    platformApiCompat != null &&
                        platformApiCompat.isMultiResolutionRawFormatsEnabled()
                ) {
                    "Mixed-format RAW MultiResolutionImageReaders are not supported on this device"
                }
                streamInfoToOutputIdMap = outputs.associate {
                    platformApiCompat.newMultiResolutionStreamInfo(
                        it.size.width,
                        it.size.height,
                        it.camera.value,
                        it.format.value,
                    ) to it.id
                }
                multiResolutionImageReader =
                    platformApiCompat.buildMultiResolutionImageReader(
                        streamInfoToOutputIdMap.keys,
                        capacity,
                        usageFlags,
                        enableConcurrentOutputs,
                    )
                streamFormat = null
            }

            val outputConfigurations =
                OutputConfiguration.createInstancesForMultiResolutionOutput(
                        multiResolutionImageReader
                    )
                    .toList()
            check(outputConfigurations.size == outputs.size)

            val surfaceToOutputIdMap = buildMap {
                for ((outputConfiguration, output) in outputConfigurations.zip(outputs)) {
                    put(checkNotNull(outputConfiguration.surface), output.id)
                }
            }

            val androidMultiResolutionImageReader =
                AndroidMultiResolutionImageReader(
                    multiResolutionImageReader,
                    streamFormat,
                    capacity,
                    usageFlags,
                    streamId,
                    outputConfigurations,
                    streamInfoToOutputIdMap,
                    surfaceToOutputIdMap,
                    enableConcurrentOutputs,
                    outputIdToFormatMap =
                        if (hasTheSameFormat) {
                            emptyMap()
                        } else {
                            outputs.associate { it.id to it.format }
                        },
                )
            if (Build.VERSION.SDK_INT >= 37 && enableConcurrentOutputs) {
                Api37Compat.setOnActiveOutputSurfacesListener(
                    multiResolutionImageReader,
                    executor,
                    androidMultiResolutionImageReader::onActiveOutputSurfaces,
                )
            }

            multiResolutionImageReader.setOnImageAvailableListener(
                androidMultiResolutionImageReader,
                executor,
            )

            return androidMultiResolutionImageReader
        }

        @RequiresApi(31)
        public fun create(
            cameraStream: CameraStream,
            capacity: Int,
            executor: Executor,
            usageFlags: Long?,
            enableConcurrentOutputs: Boolean,
            platformApiCompat: PlatformApiCompat? = null,
        ): ImageReaderWrapper {
            val outputs = cameraStream.outputs
            require(outputs.isNotEmpty()) { "$cameraStream outputs cannot be empty!" }
            val firstFormat = outputs.first().format
            val outputFormat =
                if (outputs.all { it.format == firstFormat }) {
                    firstFormat.value
                } else {
                    null
                }
            return create(
                outputFormat,
                cameraStream.id,
                outputs,
                capacity,
                executor,
                usageFlags,
                enableConcurrentOutputs,
                platformApiCompat,
            )
        }
    }
}

private fun ImageReader.acquireNext(): AndroidImage? {
    var image: Image? = null
    return try {
        image = this.acquireNextImage()
        if (image == null) return null
        val wrapped = AndroidImage(image)
        // b/520091791: Eagerly touch the timestamp to cache it while we are still inside the safety
        // of the try-catch block.
        wrapped.timestamp
        wrapped
    } catch (e: IllegalStateException) {
        // b/520091791: Suppress failures that can occur when an Image or ImageReader is
        // concurrently closed while the callback is being invoked.
        try {
            image?.close()
        } catch (_: Exception) {
            // Ignore
        }
        null
    }
}

private fun ImageReader.closeNext() {
    try {
        this.acquireNextImage()?.close()
    } catch (e: IllegalStateException) {
        // b/520091791: Suppress failures that can occur when an Image or ImageReader is
        // concurrently closed while the callback is being invoked.
    }
}
