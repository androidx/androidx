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

package androidx.camera.core.impl

import android.graphics.ImageFormat
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.os.Build
import android.util.Pair
import android.util.Range
import android.util.Size
import androidx.annotation.RestrictTo
import androidx.camera.core.Logger
import java.util.Collections

/** Camera extension capabilities. */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public interface CameraExtensionCapabilities {
    /** Gets the extension characteristic value for the given key. */
    public fun <T> get(key: Any): T?

    /** Returns whether postview is supported or not. */
    public fun isPostviewSupported(): Boolean

    /** Returns whether capture process progress is supported or not. */
    public fun isCaptureProcessProgressSupported(): Boolean

    /** Returns whether extension strength is supported or not. */
    public fun isExtensionStrengthSupported(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            return getAvailableCaptureRequestKeys().contains(CaptureRequest.EXTENSION_STRENGTH)
        }
        return false
    }

    /** Returns whether current extension mode is supported or not. */
    public fun isCurrentExtensionModeSupported(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            return getAvailableCaptureResultKeys().contains(CaptureResult.EXTENSION_CURRENT_TYPE)
        }
        return false
    }

    /** Returns the supported output sizes for the given format. */
    public fun getOutputSizes(format: Int): Set<Size>

    /** Returns the supported output sizes for the given class. */
    public fun getOutputSizes(klass: Class<*>): Set<Size>

    /** Returns the supported postview sizes for the given capture size and format. */
    public fun getPostviewSizes(captureSize: Size, format: Int): Set<Size>

    /**
     * Returns the estimated capture latency range for the given capture size and format in
     * milliseconds.
     */
    public fun getEstimatedCaptureLatencyRangeMillis(captureSize: Size, format: Int): Range<Long>?

    /**
     * Returns the supported camera operations (see `@AdapterCameraInfo.CameraOperation`) for this
     * extension mode.
     */
    @AdapterCameraInfo.CameraOperation
    public fun getSupportedCameraOperations(): Set<Int> {
        val requestKeys = getAvailableCaptureRequestKeys()
        val operations = mutableSetOf<Int>()
        if (
            (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
                requestKeys.contains(CaptureRequest.CONTROL_ZOOM_RATIO)) ||
                requestKeys.contains(CaptureRequest.SCALER_CROP_REGION)
        ) {
            operations.add(AdapterCameraInfo.CAMERA_OPERATION_ZOOM)
        }
        if (
            requestKeys.contains(CaptureRequest.CONTROL_AF_TRIGGER) &&
                requestKeys.contains(CaptureRequest.CONTROL_AF_MODE)
        ) {
            operations.add(AdapterCameraInfo.CAMERA_OPERATION_AUTO_FOCUS)
        }
        if (requestKeys.contains(CaptureRequest.CONTROL_AF_REGIONS)) {
            operations.add(AdapterCameraInfo.CAMERA_OPERATION_AF_REGION)
        }
        if (requestKeys.contains(CaptureRequest.CONTROL_AE_REGIONS)) {
            operations.add(AdapterCameraInfo.CAMERA_OPERATION_AE_REGION)
        }
        if (requestKeys.contains(CaptureRequest.CONTROL_AWB_REGIONS)) {
            operations.add(AdapterCameraInfo.CAMERA_OPERATION_AWB_REGION)
        }
        if (
            requestKeys.contains(CaptureRequest.CONTROL_AE_MODE) &&
                requestKeys.contains(CaptureRequest.CONTROL_AE_PRECAPTURE_TRIGGER)
        ) {
            operations.add(AdapterCameraInfo.CAMERA_OPERATION_FLASH)
        }
        if (
            requestKeys.contains(CaptureRequest.CONTROL_AE_MODE) &&
                requestKeys.contains(CaptureRequest.FLASH_MODE)
        ) {
            operations.add(AdapterCameraInfo.CAMERA_OPERATION_TORCH)
        }
        if (requestKeys.contains(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION)) {
            operations.add(AdapterCameraInfo.CAMERA_OPERATION_EXPOSURE_COMPENSATION)
        }
        if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
                requestKeys.contains(CaptureRequest.EXTENSION_STRENGTH)
        ) {
            operations.add(AdapterCameraInfo.CAMERA_OPERATION_EXTENSION_STRENGTH)
        }
        return Collections.unmodifiableSet(operations)
    }

    /** Returns the extension-specific zoom ratio range, or `null` if unavailable. */
    public fun getExtensionZoomRange(): Range<Float>? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE)
        } else {
            null
        }

    /** Returns the extension-specific available video stabilization modes, or `null`. */
    public fun getExtensionAvailableStabilizationModes(): IntArray? =
        get(CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES)

    /** Returns the supported postview resolutions keyed by image format for [captureSize]. */
    public fun getSupportedPostviewResolutions(captureSize: Size): Map<Int, List<Size>> {
        val result = mutableMapOf<Int, List<Size>>()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            return result
        }
        for (format in getSupportedStillCaptureFormats()) {
            try {
                getPostviewSizes(captureSize, format).let { sizes ->
                    if (sizes.isNotEmpty()) {
                        result[format] = ArrayList(sizes)
                    }
                }
            } catch (e: IllegalArgumentException) {
                Logger.e(
                    TAG,
                    "Failed to retrieve postview supported sizes for format $format",
                    e,
                )
            }
        }
        return result
    }

    /** Returns the available capture request keys. */
    public fun getAvailableCaptureRequestKeys(): Set<Any>

    /** Returns the available capture result keys. */
    public fun getAvailableCaptureResultKeys(): Set<Any>

    /** Returns the available characteristics key values. */
    public fun getAvailableCharacteristicsKeyValues(): List<Pair<Any, Any>> = emptyList()
}

private const val TAG = "CameraExtensionCaps"

/**
 * [ImageFormat.JPEG_R] is only accepted by `CameraExtensionCharacteristics` starting in Android 15
 * (API 35). API 34 throws `IllegalArgumentException("Unsupported format: 4101")`.
 */
private fun getSupportedStillCaptureFormats(): IntArray =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
        intArrayOf(ImageFormat.JPEG, ImageFormat.YUV_420_888, ImageFormat.JPEG_R)
    } else {
        intArrayOf(ImageFormat.JPEG, ImageFormat.YUV_420_888)
    }
