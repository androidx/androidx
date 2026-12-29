/*
 * Copyright 2021 The Android Open Source Project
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

package androidx.camera.camera2.pipe

import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL
import android.hardware.camera2.CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY
import android.hardware.camera2.CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_3
import android.hardware.camera2.CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_EXTERNAL
import android.hardware.camera2.CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_FULL
import android.hardware.camera2.CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.os.Build
import androidx.annotation.RestrictTo
import androidx.camera.camera2.pipe.compat.Api33Compat
import androidx.camera.camera2.pipe.compat.Api34Compat
import androidx.camera.camera2.pipe.compat.Api35Compat
import androidx.camera.camera2.pipe.compat.Camera2CameraMetadata
import androidx.camera.camera2.pipe.compat.Camera2ColorSpaceProfiles
import androidx.camera.camera2.pipe.compat.Camera2MultiResolutionStreamConfigurationMap
import androidx.camera.camera2.pipe.compat.Camera2StreamConfigurationMap
import androidx.camera.common.CameraCharacteristicsWrapper
import androidx.camera.common.CameraId
import androidx.camera.common.Metadata

/**
 * [CameraMetadata] is a compatibility wrapper around [CameraCharacteristics].
 *
 * Applications should, in most situations, prefer using this interface to using the unwrapping and
 * using the underlying [CameraCharacteristics] object directly. Implementation(s) of this interface
 * provide compatibility guarantees and performance improvements over using [CameraCharacteristics]
 * directly. This allows code to get reasonable behavior for all properties across all OS levels and
 * makes behavior that depends on [CameraMetadata] easier to test and reason about.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public interface CameraMetadata : CameraCharacteristicsWrapper {
    public val camera: CameraId

    @Suppress("INAPPLICABLE_JVM_NAME")
    @get:JvmName("getCameraId")
    @get:Suppress("ValueClassUsageWithoutJvmName")
    override val cameraId: CameraId
        get() = camera

    public val isRedacted: Boolean

    override val isRestricted: Boolean
        get() = isRedacted

    override val keys: Set<CameraCharacteristics.Key<*>>
    public val requestKeys: Set<CaptureRequest.Key<*>>
    override val captureRequestKeys: Set<CaptureRequest.Key<*>>
        get() = requestKeys

    public val resultKeys: Set<CaptureResult.Key<*>>
    override val captureResultKeys: Set<CaptureResult.Key<*>>
        get() = resultKeys

    override val sessionKeys: Set<CameraCharacteristics.Key<*>>
        get() = sessionCharacteristicsKeys

    public val sessionCharacteristicsKeys: Set<CameraCharacteristics.Key<*>>
    override val sessionCaptureRequestKeys: Set<CaptureRequest.Key<*>>

    override val restrictedKeys: Set<CameraCharacteristics.Key<*>>
        get() = emptySet()

    override val dynamicKeys: Set<CameraCharacteristics.Key<*>>
        get() = emptySet()

    override val physicalCameraIds: Set<CameraId>
    public val physicalRequestKeys: Set<CaptureRequest.Key<*>>
    override val physicalCaptureRequestKeys: Set<CaptureRequest.Key<*>>
        get() = physicalRequestKeys

    public val supportedExtensions: Set<Int>

    /**
     * Check if a specific extension mode is supported.
     *
     * On API 37+, this delegates to
     * [android.hardware.camera2.CameraExtensionCharacteristics.isExtensionSupported]. On API levels
     * below 37, this checks if the extension is present in [supportedExtensions].
     *
     * The default implementation checks if the extension is present in [supportedExtensions].
     */
    public fun isExtensionSupported(extension: Int): Boolean = extension in supportedExtensions

    public suspend fun getPhysicalMetadata(cameraId: CameraId): CameraMetadata

    public fun awaitPhysicalMetadata(cameraId: CameraId): CameraMetadata

    public suspend fun getExtensionMetadata(extension: Int): CameraExtensionMetadata

    public fun awaitExtensionMetadata(extension: Int): CameraExtensionMetadata

    /**
     * Retrieves the value for [key] if present, or otherwise reads [cameraCharacteristicKey],
     * transforms it with [wrapper], and caches the wrapped value when supported by the
     * implementation.
     *
     * Returns `null` if neither [key] nor [cameraCharacteristicKey] is present.
     */
    public fun <T : Any, TActual : Any> get(
        key: Metadata.Key<T>,
        cameraCharacteristicKey: CameraCharacteristics.Key<TActual>,
        wrapper: (TActual) -> T,
    ): T? = this[key] ?: this[cameraCharacteristicKey]?.let(wrapper)

    /**
     * Retrieves the value for [key] if present, or otherwise reads [cameraCharacteristicKey],
     * transforms it with [wrapper], and caches the wrapped value when supported by the
     * implementation.
     *
     * Returns [default] if neither [key] nor [cameraCharacteristicKey] is present.
     */
    public fun <T : Any, TActual : Any> getOrDefault(
        key: Metadata.Key<T>,
        cameraCharacteristicKey: CameraCharacteristics.Key<TActual>,
        default: T,
        wrapper: (TActual) -> T,
    ): T = get(key, cameraCharacteristicKey, wrapper) ?: default

    public companion object {

        /**
         * Replacement for [CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP] in conjunction
         * with the [CameraMetadata.streamConfigurationMap] extension function.
         *
         * Associated android key name is `android.scalar.streamConfigurationMap`
         */
        @JvmStatic
        public val CAMERA_STREAM_CONFIGURATION_MAP: Metadata.Key<CameraStreamConfigurationMap> =
            Metadata.Key("androidx.camera.camera2.pipe.scalar.streamConfigurationMap")

        /**
         * Replacement for [CameraCharacteristics.SCALER_MULTI_RESOLUTION_STREAM_CONFIGURATION_MAP]
         * in conjunction with the [CameraMetadata.multiResolutionStreamConfigurationMap] extension
         * function.
         *
         * Associated android key name is
         * `androidx.camera.camera2.pipe.scalar.multiResolutionStreamConfigurationMap`
         */
        @JvmStatic
        public val CAMERA_MULTI_RESOLUTION_STREAM_CONFIGURATION_MAP:
            Metadata.Key<CameraMultiResolutionStreamConfigurationMap> =
            Metadata.Key(
                "androidx.camera.camera2.pipe.scalar.multiResolutionStreamConfigurationMap"
            )

        /**
         * Replacement for [CameraCharacteristics.REQUEST_AVAILABLE_COLOR_SPACE_PROFILES] in
         * conjunction with the [CameraMetadata.availableColorSpaceProfiles] extension function.
         *
         * Associated android key name is `android.request.availableColorSpaceProfilesMap`
         */
        @JvmStatic
        public val CAMERA_AVAILABLE_COLOR_SPACE_PROFILES: Metadata.Key<CameraColorSpaceProfiles> =
            Metadata.Key("androidx.camera.camera2.pipe.request.availableColorSpaceProfilesMap")

        /**
         * Extension properties for querying the available capabilities of a camera device across
         * all API levels.
         */
        public var EMPTY_INT_ARRAY: IntArray = IntArray(0)

        public const val CAPABILITIES_MANUAL_SENSOR: Int = 1
        public const val CAPABILITIES_MANUAL_POST_PROCESSING: Int = 2
        public const val CAPABILITIES_RAW: Int = 3
        public const val CAPABILITIES_PRIVATE_REPROCESSING: Int = 4
        public const val CAPABILITIES_READ_SENSOR_SETTINGS: Int = 5
        public const val CAPABILITIES_BURST_CAPTURE: Int = 6
        public const val CAPABILITIES_YUV_REPROCESSING: Int = 7
        public const val CAPABILITIES_DEPTH_OUTPUT: Int = 8
        public const val CAPABILITIES_CONSTRAINED_HIGH_SPEED_VIDEO: Int = 9
        public const val CAPABILITIES_MOTION_TRACKING: Int = 10
        public const val CAPABILITIES_LOGICAL_MULTI_CAMERA: Int = 11
        public const val CAPABILITIES_MONOCHROME: Int = 12
        public const val CAPABILITIES_SECURE_IMAGE_DATA: Int = 13
        public const val CAPABILITIES_SYSTEM_CAMERA: Int = 14
        public const val CAPABILITIES_OFFLINE_REPROCESSING: Int = 15
        public const val CAPABILITIES_ULTRA_HIGH_RESOLUTION_SENSOR: Int = 16
        public const val CAPABILITIES_REMOSAIC_REPROCESSING: Int = 17
        public const val CAPABILITIES_DYNAMIC_RANGE_TEN_BIT: Int = 18
        public const val CAPABILITIES_STREAM_USE_CASE: Int = 19
        public const val CAPABILITIES_COLOR_SPACE_PROFILES: Int = 20

        public val CameraMetadata.availableCapabilities: IntArray
            @JvmStatic
            get() = this[CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES] ?: EMPTY_INT_ARRAY

        public val CameraMetadata.availableVideoStabilizationModes: IntArray
            @JvmStatic
            get() =
                this[CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES]
                    ?: EMPTY_INT_ARRAY

        public val CameraMetadata.availableAeModes: IntArray
            @JvmStatic
            get() = this[CameraCharacteristics.CONTROL_AE_AVAILABLE_MODES] ?: EMPTY_INT_ARRAY

        public val CameraMetadata.availableAfModes: IntArray
            @JvmStatic
            get() = this[CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES] ?: EMPTY_INT_ARRAY

        public val CameraMetadata.availableAwbModes: IntArray
            @JvmStatic
            get() = this[CameraCharacteristics.CONTROL_AWB_AVAILABLE_MODES] ?: EMPTY_INT_ARRAY

        public val CameraMetadata.availableControlModes: IntArray
            @JvmStatic
            get() = this[CameraCharacteristics.CONTROL_AVAILABLE_MODES] ?: EMPTY_INT_ARRAY

        public val CameraMetadata.isHardwareLevelExternal: Boolean
            @JvmStatic
            get() = this[INFO_SUPPORTED_HARDWARE_LEVEL] == INFO_SUPPORTED_HARDWARE_LEVEL_EXTERNAL

        public val CameraMetadata.isHardwareLevelLegacy: Boolean
            @JvmStatic
            get() = this[INFO_SUPPORTED_HARDWARE_LEVEL] == INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY

        public val CameraMetadata.isHardwareLevelLimited: Boolean
            @JvmStatic
            get() = this[INFO_SUPPORTED_HARDWARE_LEVEL] == INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED

        public val CameraMetadata.isHardwareLevelFull: Boolean
            @JvmStatic
            get() = this[INFO_SUPPORTED_HARDWARE_LEVEL] == INFO_SUPPORTED_HARDWARE_LEVEL_FULL

        public val CameraMetadata.isHardwareLevel3: Boolean
            @JvmStatic
            get() = this[INFO_SUPPORTED_HARDWARE_LEVEL] == INFO_SUPPORTED_HARDWARE_LEVEL_3

        public val CameraMetadata.supportsManualSensor: Boolean
            @JvmStatic get() = this.availableCapabilities.contains(CAPABILITIES_MANUAL_SENSOR)

        public val CameraMetadata.supportsManualPostProcessing: Boolean
            @JvmStatic
            get() = this.availableCapabilities.contains(CAPABILITIES_MANUAL_POST_PROCESSING)

        public val CameraMetadata.supportsRaw: Boolean
            @JvmStatic get() = this.availableCapabilities.contains(CAPABILITIES_RAW)

        public val CameraMetadata.supportsPrivateReprocessing: Boolean
            @JvmStatic
            get() = this.availableCapabilities.contains(CAPABILITIES_PRIVATE_REPROCESSING)

        public val CameraMetadata.supportsSensorSettings: Boolean
            @JvmStatic
            get() = this.availableCapabilities.contains(CAPABILITIES_READ_SENSOR_SETTINGS)

        public val CameraMetadata.supportsBurstCapture: Boolean
            @JvmStatic get() = this.availableCapabilities.contains(CAPABILITIES_BURST_CAPTURE)

        public val CameraMetadata.supportsYuvReprocessing: Boolean
            @JvmStatic get() = this.availableCapabilities.contains(CAPABILITIES_YUV_REPROCESSING)

        public val CameraMetadata.supportsDepthOutput: Boolean
            @JvmStatic get() = this.availableCapabilities.contains(CAPABILITIES_DEPTH_OUTPUT)

        public val CameraMetadata.supportsHighSpeedVideo: Boolean
            @JvmStatic
            get() = this.availableCapabilities.contains(CAPABILITIES_CONSTRAINED_HIGH_SPEED_VIDEO)

        public val CameraMetadata.supportsMotionTracking: Boolean
            @JvmStatic get() = this.availableCapabilities.contains(CAPABILITIES_MOTION_TRACKING)

        public val CameraMetadata.supportsLogicalMultiCamera: Boolean
            @JvmStatic
            get() = this.availableCapabilities.contains(CAPABILITIES_LOGICAL_MULTI_CAMERA)

        public val CameraMetadata.supportsMonochrome: Boolean
            @JvmStatic get() = this.availableCapabilities.contains(CAPABILITIES_MONOCHROME)

        public val CameraMetadata.supportsSecureImageData: Boolean
            @JvmStatic get() = this.availableCapabilities.contains(CAPABILITIES_SECURE_IMAGE_DATA)

        public val CameraMetadata.supportsSystemCamera: Boolean
            @JvmStatic get() = this.availableCapabilities.contains(CAPABILITIES_SYSTEM_CAMERA)

        public val CameraMetadata.supportsOfflineReprocessing: Boolean
            @JvmStatic
            get() = this.availableCapabilities.contains(CAPABILITIES_OFFLINE_REPROCESSING)

        public val CameraMetadata.supportsUltraHighResolutionSensor: Boolean
            @JvmStatic
            get() = this.availableCapabilities.contains(CAPABILITIES_ULTRA_HIGH_RESOLUTION_SENSOR)

        public val CameraMetadata.supportsRemosaicProcessing: Boolean
            @JvmStatic
            get() = this.availableCapabilities.contains(CAPABILITIES_REMOSAIC_REPROCESSING)

        public val CameraMetadata.supportsDynamicRangeTenBit: Boolean
            @JvmStatic
            get() = this.availableCapabilities.contains(CAPABILITIES_DYNAMIC_RANGE_TEN_BIT)

        public val CameraMetadata.supportsStreamUseCase: Boolean
            @JvmStatic get() = this.availableCapabilities.contains(CAPABILITIES_STREAM_USE_CASE)

        public val CameraMetadata.supportsColorSpaceProfiles: Boolean
            @JvmStatic
            get() = this.availableCapabilities.contains(CAPABILITIES_COLOR_SPACE_PROFILES)

        public val CameraMetadata.availableColorSpaceProfiles: CameraColorSpaceProfiles?
            @JvmStatic
            get() =
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    get(
                        CAMERA_AVAILABLE_COLOR_SPACE_PROFILES,
                        CameraCharacteristics.REQUEST_AVAILABLE_COLOR_SPACE_PROFILES,
                    ) {
                        Camera2ColorSpaceProfiles(it)
                    }
                } else {
                    getOrDefault(
                        CAMERA_AVAILABLE_COLOR_SPACE_PROFILES,
                        UnsupportedCameraColorSpaceProfiles,
                    )
                }

        public val CameraMetadata.streamConfigurationMap: CameraStreamConfigurationMap?
            @JvmStatic
            get() =
                get(
                    CAMERA_STREAM_CONFIGURATION_MAP,
                    CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP,
                ) {
                    Camera2StreamConfigurationMap(it)
                }

        public val CameraMetadata.multiResolutionStreamConfigurationMap:
            CameraMultiResolutionStreamConfigurationMap?
            @JvmStatic
            get() =
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    get(
                        CAMERA_MULTI_RESOLUTION_STREAM_CONFIGURATION_MAP,
                        CameraCharacteristics.SCALER_MULTI_RESOLUTION_STREAM_CONFIGURATION_MAP,
                    ) {
                        Camera2MultiResolutionStreamConfigurationMap(
                            multiResolutionStreamConfigurationMap = it,
                            platformApiCompat = (this as? Camera2CameraMetadata)?.platformApiCompat,
                        )
                    }
                } else {
                    this[CAMERA_MULTI_RESOLUTION_STREAM_CONFIGURATION_MAP]
                }

        public val CameraMetadata.supportsAutoFocusTrigger: Boolean
            @JvmStatic
            get() {
                val minFocusDistance = this[CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE]
                if (minFocusDistance != null) {
                    return minFocusDistance > 0
                }
                val availableAfModes =
                    this[CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES] ?: return false
                return availableAfModes.contains(CaptureRequest.CONTROL_AF_MODE_AUTO) ||
                    availableAfModes.contains(CaptureRequest.CONTROL_AF_MODE_MACRO) ||
                    availableAfModes.contains(CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE) ||
                    availableAfModes.contains(CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO)
            }

        public val CameraMetadata.supportsAeLock: Boolean
            @JvmStatic get() = this[CameraCharacteristics.CONTROL_AE_LOCK_AVAILABLE] ?: false

        public val CameraMetadata.supportsAwbLock: Boolean
            @JvmStatic get() = this[CameraCharacteristics.CONTROL_AWB_LOCK_AVAILABLE] ?: false

        /**
         * Returns `true` if the camera device has a flash unit, otherwise `false`.
         *
         * When this is `false`, [CaptureRequest.FLASH_MODE] settings are ignored by the camera
         * device and the torch cannot be turned on. See
         * [CameraCharacteristics.FLASH_INFO_AVAILABLE].
         */
        public val CameraMetadata.hasFlashUnit: Boolean
            @JvmStatic get() = this[CameraCharacteristics.FLASH_INFO_AVAILABLE] ?: false

        /**
         * Returns `true` if overriding zoom settings is supported on the device, otherwise `false`.
         */
        public val CameraMetadata.supportsZoomOverride: Boolean
            @JvmStatic
            get() =
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
                    Api34Compat.isZoomOverrideSupported(this)

        /**
         * Returns `true` if configuring torch strength is supported on the device, otherwise
         * `false`.
         */
        public val CameraMetadata.supportsTorchStrength: Boolean
            @JvmStatic
            get() =
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM &&
                    Api35Compat.isTorchStrengthSupported(this)

        /**
         * Returns the maximum torch strength level supported by the device.
         *
         * The torch strength is applied only when [CaptureRequest.CONTROL_AE_MODE] is set to
         * [CaptureRequest.CONTROL_AE_MODE_ON] and [CaptureRequest.FLASH_MODE] is set to
         * [CaptureRequest.FLASH_MODE_TORCH].
         *
         * Framework returns `1` when configuring torch strength is not supported on the device.
         * This method also returns `1` when the API level doesn't met to align the behavior.
         */
        public val CameraMetadata.maxTorchStrengthLevel: Int
            @JvmStatic
            get() =
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM)
                    Api35Compat.getMaxTorchStrengthLevel(this)
                else 1

        /**
         * Returns the default torch strength level.
         *
         * The torch strength is applied only when [CaptureRequest.CONTROL_AE_MODE] is set to
         * [CaptureRequest.CONTROL_AE_MODE_ON] and [CaptureRequest.FLASH_MODE] is set to
         * [CaptureRequest.FLASH_MODE_TORCH].
         *
         * Framework returns `1` when configuring torch strength is not supported on the device.
         * This method also returns `1` when the API level doesn't met to align the behavior.
         */
        public val CameraMetadata.defaultTorchStrengthLevel: Int
            @JvmStatic
            get() =
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM)
                    Api35Compat.getDefaultTorchStrengthLevel(this)
                else 1

        /**
         * Returns `true` if the given [AeMode] is supported by the camera device, otherwise
         * `false`.
         *
         * See [CameraCharacteristics.CONTROL_AE_AVAILABLE_MODES].
         */
        public fun CameraMetadata.isSupported(aeMode: AeMode): Boolean =
            this.availableAeModes.contains(aeMode.value)

        /**
         * Returns `true` if the given [AfMode] is supported by the camera device, otherwise
         * `false`.
         *
         * See [CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES].
         */
        public fun CameraMetadata.isSupported(afMode: AfMode): Boolean =
            this.availableAfModes.contains(afMode.value)

        /**
         * Returns `true` if the given [AwbMode] is supported by the camera device, otherwise
         * `false`.
         *
         * See [CameraCharacteristics.CONTROL_AWB_AVAILABLE_MODES].
         */
        public fun CameraMetadata.isSupported(awbMode: AwbMode): Boolean =
            this.availableAwbModes.contains(awbMode.value)

        /**
         * Returns `true` if the given [ControlMode] is supported by the camera device, otherwise
         * `false`.
         *
         * See [CameraCharacteristics.CONTROL_AVAILABLE_MODES].
         */
        public fun CameraMetadata.isSupported(controlMode: ControlMode): Boolean =
            this.availableControlModes.contains(controlMode.value)

        /**
         * Returns `true` if the given [FlashMode] is supported by the camera device, otherwise
         * `false`.
         *
         * Only standard Camera2 flash modes ([FlashMode.OFF], [FlashMode.SINGLE], and
         * [FlashMode.TORCH]) can be verified via [CameraCharacteristics.FLASH_INFO_AVAILABLE].
         * [FlashMode.OFF] is always supported, [FlashMode.SINGLE] and [FlashMode.TORCH] are
         * supported when [hasFlashUnit] is `true`, and non-standard or vendor [FlashMode] values
         * return `false`. See [CameraCharacteristics.FLASH_INFO_AVAILABLE] and
         * [CaptureRequest.FLASH_MODE].
         */
        public fun CameraMetadata.isSupported(flashMode: FlashMode): Boolean =
            when (flashMode) {
                FlashMode.OFF -> true
                FlashMode.SINGLE,
                FlashMode.TORCH -> hasFlashUnit
                else -> false
            }

        public val CameraMetadata.supportsLowLightBoost: Boolean
            @JvmStatic
            get() {
                val availableAeModes =
                    this[CameraCharacteristics.CONTROL_AE_AVAILABLE_MODES] ?: return false
                return availableAeModes.contains(
                    android.hardware.camera2.CameraMetadata
                        .CONTROL_AE_MODE_ON_LOW_LIGHT_BOOST_BRIGHTNESS_PRIORITY
                )
            }

        public val CameraMetadata.supportsPreviewStabilization: Boolean
            @JvmStatic
            get() {
                return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    Api33Compat.supportsPreviewStabilization(this)
                } else {
                    false
                }
            }
    }
}
