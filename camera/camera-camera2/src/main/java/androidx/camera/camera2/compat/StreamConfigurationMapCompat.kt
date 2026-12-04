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

package androidx.camera.camera2.compat

import android.graphics.ImageFormat
import android.graphics.PixelFormat
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.params.StreamConfigurationMap
import android.os.Build
import android.util.Range
import android.util.Size
import androidx.annotation.GuardedBy
import androidx.camera.camera2.compat.quirk.DeviceQuirks
import androidx.camera.camera2.compat.quirk.UnsupportedFormatsQuirk
import androidx.camera.camera2.compat.workaround.OutputSizesCorrector
import androidx.camera.camera2.config.CameraScope
import androidx.camera.camera2.impl.Camera2Logger
import androidx.camera.camera2.pipe.CameraMetadata
import androidx.camera.camera2.pipe.CameraMetadata.Companion.supportsUltraHighResolutionSensor
import androidx.camera.core.Logger
import androidx.camera.core.impl.FrameRates.FRAME_RATE_UNLIMITED
import androidx.camera.core.impl.ImageFormatConstants
import java.util.Collections
import javax.inject.Inject

/**
 * Helper for accessing features in [StreamConfigurationMap] in a backwards compatible fashion.
 *
 * @param map [StreamConfigurationMap] class to wrap workarounds when output sizes are retrieved.
 * @param cameraMetadata [CameraMetadata] class.
 */
@CameraScope
public class StreamConfigurationMapCompat
internal constructor(
    map: StreamConfigurationMap?,
    private val cameraMetadata: CameraMetadata?,
    applyOutputSizesCorrector: Boolean,
) {
    @Inject
    public constructor(
        map: StreamConfigurationMap?,
        cameraMetadata: CameraMetadata? = null,
    ) : this(map, cameraMetadata, applyOutputSizesCorrector = true)

    private val outputSizesCorrector =
        if (applyOutputSizesCorrector) OutputSizesCorrector(cameraMetadata, map) else null
    private val tag = "StreamConfigurationMapCompat"
    private val lock = Any()
    @GuardedBy("lock") private val cachedFormatOutputSizes = mutableMapOf<Int, Array<Size>>()
    @GuardedBy("lock")
    private val cachedFormatHighResolutionOutputSizes = mutableMapOf<Int, Array<Size>?>()
    @GuardedBy("lock") private val cachedClassOutputSizes = mutableMapOf<Class<*>, Array<Size>>()
    private val unsupportedFormats: Set<Int> by lazy {
        DeviceQuirks[UnsupportedFormatsQuirk::class.java]?.getUnsupportedFormats(cameraMetadata)
            ?.toSet() ?: emptySet()
    }
    private val impl: StreamConfigurationMapCompatImpl =
        if (Build.VERSION.SDK_INT >= 34) {
            StreamConfigurationMapCompatApi34Impl(map)
        } else {
            StreamConfigurationMapCompatBaseImpl(map)
        }

    /**
     * Get the image format output formats in this stream configuration.
     *
     * All image formats returned by this function will be defined in either ImageFormat or in
     * PixelFormat.
     *
     * @return an array of integer format
     * @see [ImageFormat]
     * @see [PixelFormat]
     */
    public fun getOutputFormats(): Array<Int>? {
        val formats = impl.getOutputFormats() ?: return null
        if (unsupportedFormats.isEmpty()) return formats
        return formats.filter { !unsupportedFormats.contains(it) }.toTypedArray()
    }

    /**
     * Get a list of sizes compatible with the requested image `format`.
     *
     * Output sizes related quirks will be applied onto the returned sizes list.
     *
     * @param format an image format from [ImageFormat] or [PixelFormat]
     * @return an array of supported sizes, or `null` if the `format` is not a supported output
     */
    public fun getOutputSizes(format: Int): Array<Size>? {
        if (unsupportedFormats.contains(format)) {
            return null
        }
        val cachedSizes = synchronized(lock) { cachedFormatOutputSizes[format] }
        if (cachedSizes != null) {
            return cachedSizes.clone()
        }

        val outputSizes =
            try {
                // b/378508360: try-catch to workaround the exception when using
                // StreamConfigurationMap provided by Robolectric.
                impl.getOutputSizes(format)
            } catch (t: Throwable) {
                Logger.w(tag, "Failed to get output sizes for $format", t)
                null
            }

        if (outputSizes.isNullOrEmpty()) {
            Logger.w(tag, "Retrieved output sizes array is null or empty for format $format")
            return outputSizes
        }

        val correctedSizes = outputSizesCorrector?.applyQuirks(outputSizes, format) ?: outputSizes
        return synchronized(lock) {
            cachedFormatOutputSizes.getOrPut(format) { correctedSizes }.clone()
        }
    }

    /**
     * Get a list of sizes compatible with `klass` to use as an output.
     *
     * Output sizes related quirks will be applied onto the returned sizes list.
     *
     * @param klass a non-`null` [Class] object reference
     * @return an array of supported sizes for [ImageFormat#PRIVATE] format, or `null` if the
     *   `klass` is not a supported output.
     * @throws NullPointerException if `klass` was `null`
     */
    public fun <T> getOutputSizes(klass: Class<T>): Array<Size>? {
        val cachedSizes = synchronized(lock) { cachedClassOutputSizes[klass] }
        if (cachedSizes != null) {
            return cachedSizes.clone()
        }

        val outputSizes =
            try {
                // b/378508360: try-catch to workaround the exception when using
                // StreamConfigurationMap provided by Robolectric.
                impl.getOutputSizes(klass)
            } catch (t: Throwable) {
                Logger.w(tag, "Failed to get output sizes for $klass", t)
                null
            }

        if (outputSizes.isNullOrEmpty()) {
            Logger.w(tag, "Retrieved output sizes array is null or empty for class $klass")
            return outputSizes
        }

        val correctedSizes = outputSizesCorrector?.applyQuirks(outputSizes, klass) ?: outputSizes
        return synchronized(lock) {
            cachedClassOutputSizes.getOrPut(klass) { correctedSizes }.clone()
        }
    }

    /**
     * Get a list of supported high resolution sizes, which cannot operate at full
     * [CameraMetadata#REQUEST_AVAILABLE_CAPABILITIES_BURST_CAPTURE] rate.
     *
     * Output sizes related quirks will be applied onto the returned sizes list.
     *
     * @param format an image format from [ImageFormat] or [PixelFormat]
     * @return an array of supported sizes, or `null` if the `format` is not a supported output
     */
    public fun getHighResolutionOutputSizes(format: Int): Array<Size>? {
        if (unsupportedFormats.contains(format)) {
            return null
        }
        synchronized(lock) {
            if (cachedFormatHighResolutionOutputSizes.containsKey(format)) {
                return cachedFormatHighResolutionOutputSizes[format]?.clone()
            }
        }

        var outputSizes =
            try {
                // b/378508360: try-catch to workaround the exception when using
                // StreamConfigurationMap provided by Robolectric.
                impl.getHighResolutionOutputSizes(format)
            } catch (t: Throwable) {
                Logger.w(tag, "Failed to get high-resolution output sizes for $format", t)
                null
            }

        // High resolution output sizes can be null.
        if (!outputSizes.isNullOrEmpty()) {
            outputSizes = outputSizesCorrector?.applyQuirks(outputSizes, format) ?: outputSizes
        }

        return synchronized(lock) {
            if (cachedFormatHighResolutionOutputSizes.containsKey(format)) {
                cachedFormatHighResolutionOutputSizes[format]?.clone()
            } else {
                cachedFormatHighResolutionOutputSizes[format] = outputSizes
                outputSizes?.clone()
            }
        }
    }

    /** Get a list of supported high speed video recording FPS ranges. */
    public fun getHighSpeedVideoFpsRanges(): Array<Range<Int>>? {
        return impl.getHighSpeedVideoFpsRanges()
    }

    /** Get the frame per second ranges (fpsMin, fpsMax) for input high speed video size. */
    @Throws(IllegalArgumentException::class)
    public fun getHighSpeedVideoFpsRangesFor(size: Size): Array<Range<Int>>? {
        return impl.getHighSpeedVideoFpsRangesFor(size)
    }

    /** Get a list of supported high speed video recording sizes. */
    public fun getHighSpeedVideoSizes(): Array<Size>? {
        return impl.getHighSpeedVideoSizes()
    }

    /** Get the supported video sizes for an input high speed FPS range. */
    @Throws(IllegalArgumentException::class)
    public fun getHighSpeedVideoSizesFor(fpsRange: Range<Int>): Array<Size>? {
        return impl.getHighSpeedVideoSizesFor(fpsRange)
    }

    /**
     * Get the minimum frame duration for the format/size combination (in nanoseconds).
     *
     * @return a minimum frame duration > 0 in nanoseconds, or 0 if the minimum frame duration is
     *   not available.
     * @see StreamConfigurationMap.getOutputMinFrameDuration
     */
    public fun getOutputMinFrameDuration(format: Int, size: Size): Long {
        try {
            return impl.getOutputMinFrameDuration(format, size)
        } catch (e: RuntimeException) {
            Camera2Logger.warn(e) {
                "Unable to get min frame duration for format = $format and size = $size"
            }
        }
        return 0
    }

    /** Returns the [StreamConfigurationMap] represented by this object. */
    public fun toStreamConfigurationMap(): StreamConfigurationMap? {
        return impl.unwrap()
    }

    /**
     * Returns all distinct output sizes (normal and high-resolution) reported by this map for
     * [format].
     */
    internal fun getAllOutputSizes(format: Int): List<Size> {
        val outputSizes =
            if (format == ImageFormatConstants.INTERNAL_DEFINED_IMAGE_FORMAT_PRIVATE) {
                getOutputSizes(SurfaceTexture::class.java)
            } else {
                getOutputSizes(format)
            }
        val highResSizes = getHighResolutionOutputSizes(format)
        return Collections.unmodifiableList(
            buildList {
                outputSizes?.let(::addAll)
                highResSizes?.let(::addAll)
            }
                .distinct()
        )
    }

    internal interface StreamConfigurationMapCompatImpl {
        fun getOutputFormats(): Array<Int>?

        fun getOutputSizes(format: Int): Array<Size>?

        fun <T> getOutputSizes(klass: Class<T>): Array<Size>?

        fun getHighResolutionOutputSizes(format: Int): Array<Size>?

        fun getHighSpeedVideoFpsRanges(): Array<Range<Int>>?

        @Throws(IllegalArgumentException::class)
        fun getHighSpeedVideoFpsRangesFor(size: Size): Array<Range<Int>>?

        fun getHighSpeedVideoSizes(): Array<Size>?

        @Throws(IllegalArgumentException::class)
        fun getHighSpeedVideoSizesFor(fpsRange: Range<Int>): Array<Size>?

        fun getOutputMinFrameDuration(format: Int, size: Size): Long

        /** Returns the underlying [StreamConfigurationMap] instance. */
        fun unwrap(): StreamConfigurationMap?
    }
}

/**
 * Computes the maximum supported frame rate for [imageFormat] and [size] from its minimum frame
 * duration, applying [CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR] semantics
 * for non-positive durations.
 */
internal fun StreamConfigurationMapCompat.getMaxFrameRate(
    imageFormat: Int,
    size: Size,
    isManualSensorSupported: Boolean,
): Int {
    val minFrameDuration = getOutputMinFrameDuration(imageFormat, size)
    if (minFrameDuration <= 0L) {
        if (isManualSensorSupported) {
            Camera2Logger.warn {
                "minFrameDuration: $minFrameDuration is invalid for " +
                    "imageFormat = $imageFormat, size = $size"
            }
            return 0
        }
        // According to the doc, getOutputMinFrameDuration may return 0 if device doesn't
        // support manual sensor. Return MAX_VALUE indicates no limit.
        return FRAME_RATE_UNLIMITED
    }
    return (1_000_000_000.0 / minFrameDuration + 0.5).toInt()
}

/**
 * Returns a [StreamConfigurationMapCompat] wrapping
 * [CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP_MAXIMUM_RESOLUTION] if the device runs
 * Android 12+ and advertises the ultra-high-resolution sensor capability, or `null` otherwise.
 *
 * Default-mode [OutputSizesCorrector] quirks are disabled because `ExtraSupportedOutputSizeQuirk`
 * injects default-mode sizes and `DngCreatorSizeMismatch` compares RAW sizes against the default
 * `SENSOR_INFO_PIXEL_ARRAY_SIZE`.
 */
internal fun CameraMetadata.getMaximumResolutionStreamConfigurationMapCompat():
    StreamConfigurationMapCompat? =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && supportsUltraHighResolutionSensor) {
        this[CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP_MAXIMUM_RESOLUTION]?.let {
            StreamConfigurationMapCompat(
                it,
                cameraMetadata = this,
                applyOutputSizesCorrector = false,
            )
        }
    } else {
        null
    }
