/*
 * Copyright 2020 The Android Open Source Project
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

@file:Suppress("DEPRECATION")

package androidx.camera.camera2.adapter

import android.annotation.SuppressLint
import android.graphics.Rect
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraCharacteristics.CONTROL_VIDEO_STABILIZATION_MODE_ON
import android.os.Build
import android.util.Range
import android.util.Size
import android.view.Surface
import androidx.annotation.GuardedBy
import androidx.annotation.OptIn
import androidx.annotation.VisibleForTesting
import androidx.camera.camera2.compat.DynamicRangeProfilesCompat
import androidx.camera.camera2.compat.ExtensionModeConverter
import androidx.camera.camera2.compat.StreamConfigurationMapCompat
import androidx.camera.camera2.compat.getMaximumResolutionStreamConfigurationMapCompat
import androidx.camera.camera2.compat.quirk.CameraQuirks
import androidx.camera.camera2.compat.quirk.DeviceQuirks
import androidx.camera.camera2.compat.quirk.ExcludePhysicalCameraIdQuirk
import androidx.camera.camera2.compat.quirk.ZslDisablerQuirk
import androidx.camera.camera2.compat.workaround.isFlashAvailable
import androidx.camera.camera2.config.CameraConfig
import androidx.camera.camera2.config.CameraScope
import androidx.camera.camera2.impl.Camera2Logger
import androidx.camera.camera2.impl.Camera2Logger.warn
import androidx.camera.camera2.impl.CameraCallbackMap
import androidx.camera.camera2.impl.CameraPipeCameraProperties
import androidx.camera.camera2.impl.CameraProperties
import androidx.camera.camera2.impl.DeviceInfoLogger
import androidx.camera.camera2.impl.DisplayInfoManager
import androidx.camera.camera2.impl.FastSwitchConfigQuery
import androidx.camera.camera2.impl.FocusMeteringControl
import androidx.camera.camera2.impl.MeteringRepeating
import androidx.camera.camera2.impl.NightModeIndicatorMonitor
import androidx.camera.camera2.internal.CameraCompatibilityFilter
import androidx.camera.camera2.internal.IntrinsicZoomCalculator
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.camera2.pipe.CameraMetadata
import androidx.camera.camera2.pipe.CameraMetadata.Companion.isHardwareLevelLegacy
import androidx.camera.camera2.pipe.CameraMetadata.Companion.maxTorchStrengthLevel
import androidx.camera.camera2.pipe.CameraMetadata.Companion.supportsHighSpeedVideo
import androidx.camera.camera2.pipe.CameraMetadata.Companion.supportsLogicalMultiCamera
import androidx.camera.camera2.pipe.CameraMetadata.Companion.supportsLowLightBoost
import androidx.camera.camera2.pipe.CameraMetadata.Companion.supportsPreviewStabilization
import androidx.camera.camera2.pipe.CameraMetadata.Companion.supportsPrivateReprocessing
import androidx.camera.camera2.pipe.CameraMetadata.Companion.supportsTorchStrength
import androidx.camera.camera2.pipe.CameraPipe
import androidx.camera.common.CameraId
import androidx.camera.common.UnsafeWrapper
import androidx.camera.common.unwrapAs
import androidx.camera.core.CameraInfo
import androidx.camera.core.CameraSelector
import androidx.camera.core.CameraState
import androidx.camera.core.CameraXConfig
import androidx.camera.core.DynamicRange
import androidx.camera.core.ExperimentalLensFacing
import androidx.camera.core.ExperimentalZeroShutterLag
import androidx.camera.core.ExposureState
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.UseCase
import androidx.camera.core.ZoomState
import androidx.camera.core.impl.CameraCaptureCallback
import androidx.camera.core.impl.CameraExtensionCapabilities
import androidx.camera.core.impl.CameraExtensionMode
import androidx.camera.core.impl.CameraInfoInternal
import androidx.camera.core.impl.CameraSessionLifecycleCallback
import androidx.camera.core.impl.DynamicRanges
import androidx.camera.core.impl.EncoderProfilesProvider
import androidx.camera.core.impl.HardwareConfigQueryResult
import androidx.camera.core.impl.Quirks
import androidx.camera.core.impl.ResolvedStreamInfo
import androidx.camera.core.impl.Timebase
import androidx.camera.core.impl.utils.CameraOrientationUtil
import androidx.camera.core.internal.CalculatedUseCaseInfo
import androidx.camera.core.internal.StreamSpecsCalculator
import androidx.core.util.Consumer
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import java.lang.Class
import java.util.concurrent.Executor
import javax.inject.Inject
import javax.inject.Provider

/** Adapt the [CameraInfoInternal] interface to [CameraPipe]. */
@CameraScope
public class CameraInfoAdapter
@Inject
constructor(
    private val cameraProperties: CameraProperties,
    private val cameraConfig: CameraConfig,
    private val cameraStateAdapter: CameraStateAdapter,
    private val cameraControlStateAdapter: CameraControlStateAdapter,
    private val nightModeIndicatorMonitor: NightModeIndicatorMonitor,
    private val cameraCallbackMap: CameraCallbackMap,
    private val focusMeteringControl: FocusMeteringControl,
    private val cameraQuirks: CameraQuirks,
    private val encoderProfilesProvider: EncoderProfilesProvider,
    private val streamConfigurationMapCompat: StreamConfigurationMapCompat,
    private val intrinsicZoomCalculator: IntrinsicZoomCalculator,
    private val streamSpecsCalculator: StreamSpecsCalculator,
    private val cameraSessionLifecycleAdapter: CameraSessionLifecycleAdapter,
    private val fastSwitchConfigQuery: FastSwitchConfigQuery?,
    private val supportedSurfaceCombination: Provider<SupportedSurfaceCombination>,
    private val displayInfoManager: DisplayInfoManager,
    private val cameraXConfig: CameraXConfig,
) : CameraInfoInternal, UnsafeWrapper {
    private val lock = Any()

    private val meteringRepeating by
        lazy(LazyThreadSafetyMode.PUBLICATION) {
            MeteringRepeating.Builder(cameraProperties, displayInfoManager).build()
        }

    @GuardedBy("lock")
    private val extensionCapabilitiesCache = mutableMapOf<Int, Lazy<CameraExtensionCapabilities>>()

    init {
        DeviceInfoLogger.logDeviceInfo(cameraProperties)
    }

    // CameraInfoAdapter is initialized on a background thread during CameraX initialization,
    // so loading and awaiting physical camera metadata during construction is safe.
    private val _physicalCameraInfos: Set<CameraInfo> = loadPhysicalCameraInfos()

    private fun loadPhysicalCameraInfos(): Set<CameraInfo> {
        val quirk = DeviceQuirks[ExcludePhysicalCameraIdQuirk::class.java]
        val excludedIds = quirk?.excludedPhysicalCameraIds ?: emptySet()
        return cameraProperties.metadata.physicalCameraIds
            .filter { it.value !in excludedIds }
            .mapNotNull { physicalCameraId ->
                val physicalMetadata =
                    cameraProperties.metadata.awaitPhysicalMetadata(physicalCameraId)
                if (!CameraCompatibilityFilter.isBackwardCompatible(physicalMetadata)) {
                    Camera2Logger.debug {
                        "Physical camera $physicalCameraId is filtered out because its " +
                            "capabilities do not contain REQUEST_AVAILABLE_CAPABILITIES_BACKWARD_COMPATIBLE."
                    }
                    null
                } else {
                    val cameraProperties =
                        CameraPipeCameraProperties(CameraConfig(physicalCameraId), physicalMetadata)
                    PhysicalCameraInfoAdapter(
                        cameraProperties,
                        intrinsicZoomCalculator,
                        parentCameraInfo = this,
                    )
                }
            }
            .toSet()
    }

    private val isLegacyDevice by lazy { cameraProperties.metadata.isHardwareLevelLegacy }

    @OptIn(ExperimentalCamera2Interop::class)
    internal val camera2CameraInfo: Camera2CameraInfo by lazy {
        Camera2CameraInfo.create(cameraProperties)
    }

    override fun isLogicalMultiCameraSupported(): Boolean {
        return cameraProperties.metadata.supportsLogicalMultiCamera &&
            _physicalCameraInfos.isNotEmpty()
    }

    override fun getPhysicalCameraInfos(): Set<CameraInfo> = _physicalCameraInfos

    override fun getCameraId(): String = cameraConfig.cameraId.value

    override fun getLensFacing(): @CameraSelector.LensFacing Int =
        getCameraSelectorLensFacing(cameraProperties.metadata[CameraCharacteristics.LENS_FACING]!!)

    @OptIn(ExperimentalLensFacing::class)
    override fun isExternalCamera(): Boolean {
        return lensFacing == CameraSelector.LENS_FACING_EXTERNAL ||
            cameraProperties.metadata[CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL] ==
                CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_EXTERNAL
    }

    override fun getCameraCharacteristics(): CameraCharacteristics =
        cameraProperties.metadata.unwrapAs<CameraCharacteristics>()!!

    override fun getPhysicalCameraCharacteristics(physicalCameraId: String): Any? {
        val cameraId = CameraId.fromCamera2Id(physicalCameraId)
        if (!cameraProperties.metadata.physicalCameraIds.contains(cameraId)) {
            return null
        }
        return cameraProperties.metadata
            .awaitPhysicalMetadata(cameraId)
            .unwrapAs<CameraCharacteristics>()
    }

    @OptIn(ExperimentalLensFacing::class)
    private fun getCameraSelectorLensFacing(lensFacingInt: Int): @CameraSelector.LensFacing Int {
        return when (lensFacingInt) {
            CameraCharacteristics.LENS_FACING_FRONT -> CameraSelector.LENS_FACING_FRONT
            CameraCharacteristics.LENS_FACING_BACK -> CameraSelector.LENS_FACING_BACK
            CameraCharacteristics.LENS_FACING_EXTERNAL -> CameraSelector.LENS_FACING_EXTERNAL
            else -> {
                warn { "Unrecognized lens facing: $lensFacingInt!" }
                CameraSelector.LENS_FACING_UNKNOWN
            }
        }
    }

    override fun getSensorRotationDegrees(): Int = getSensorRotationDegrees(Surface.ROTATION_0)

    override fun hasFlashUnit(): Boolean = cameraProperties.isFlashAvailable()

    override fun getSensorRotationDegrees(relativeRotation: Int): Int {
        val sensorOrientation: Int =
            cameraProperties.metadata[CameraCharacteristics.SENSOR_ORIENTATION]!!
        val relativeRotationDegrees =
            CameraOrientationUtil.surfaceRotationToDegrees(relativeRotation)
        // Currently this assumes that a back-facing camera is always opposite to the screen.
        // This may not be the case for all devices, so in the future we may need to handle that
        // scenario.
        val lensFacing = lensFacing
        val isOppositeFacingScreen = CameraSelector.LENS_FACING_BACK == lensFacing
        return CameraOrientationUtil.getRelativeImageRotation(
            relativeRotationDegrees,
            sensorOrientation,
            isOppositeFacingScreen,
        )
    }

    override fun getZoomState(): LiveData<ZoomState> = cameraControlStateAdapter.zoomStateLiveData

    override fun getTorchState(): LiveData<Int> = cameraControlStateAdapter.torchStateLiveData

    override fun isTorchStrengthSupported(): Boolean =
        cameraProperties.metadata.supportsTorchStrength

    override fun getMaxTorchStrengthLevel(): Int =
        if (isTorchStrengthSupported) cameraProperties.metadata.maxTorchStrengthLevel
        else CameraInfo.TORCH_STRENGTH_LEVEL_UNSUPPORTED

    override fun getTorchStrengthLevel(): LiveData<Int> =
        if (isTorchStrengthSupported) cameraControlStateAdapter.torchStrengthLiveData
        else MutableLiveData(CameraInfo.TORCH_STRENGTH_LEVEL_UNSUPPORTED)

    override fun isLowLightBoostSupported(): Boolean =
        cameraProperties.metadata.supportsLowLightBoost

    override fun getLowLightBoostState(): LiveData<Int> =
        cameraControlStateAdapter.lowLightBoostState

    override fun isNightModeIndicatorSupported(): Boolean = nightModeIndicatorMonitor.isSupported

    override fun getNightModeIndicator(): LiveData<Int> =
        nightModeIndicatorMonitor.nightModeIndicatorLiveData

    @SuppressLint("UnsafeOptInUsageError")
    override fun getExposureState(): ExposureState = cameraControlStateAdapter.exposureState

    override fun getCameraState(): LiveData<CameraState> = cameraStateAdapter.cameraState

    @VisibleForTesting
    override fun addCameraStateListener(executor: Executor, listener: Consumer<CameraState>) {
        cameraStateAdapter.addCameraStateListener(executor, listener)
    }

    @VisibleForTesting
    override fun removeCameraStateListener(listener: Consumer<CameraState>) {
        cameraStateAdapter.removeCameraStateListener(listener)
    }

    override fun addSessionCaptureCallback(
        executor: Executor,
        callback: CameraCaptureCallback,
    ): Unit = cameraCallbackMap.addCaptureCallback(callback, executor)

    override fun removeSessionCaptureCallback(callback: CameraCaptureCallback): Unit =
        cameraCallbackMap.removeCaptureCallback(callback)

    override fun addSessionLifecycleCallback(
        executor: Executor,
        callback: CameraSessionLifecycleCallback,
    ) {
        cameraSessionLifecycleAdapter.addSessionLifecycleCallback(executor, callback)
    }

    override fun removeSessionLifecycleCallback(callback: CameraSessionLifecycleCallback) {
        cameraSessionLifecycleAdapter.removeSessionLifecycleCallback(callback)
    }

    override fun getActiveExtensionMode(): Int = cameraSessionLifecycleAdapter.activeExtensionMode

    override fun getImplementationType(): String =
        if (isLegacyDevice) CameraInfo.IMPLEMENTATION_TYPE_CAMERA2_LEGACY
        else CameraInfo.IMPLEMENTATION_TYPE_CAMERA2

    override fun getEncoderProfilesProvider(): EncoderProfilesProvider {
        return encoderProfilesProvider
    }

    override fun getTimebase(): Timebase {
        val timeSource =
            cameraProperties.metadata[CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE]!!
        return when (timeSource) {
            CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE_REALTIME -> Timebase.REALTIME
            CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE_UNKNOWN -> Timebase.UPTIME
            else -> Timebase.UPTIME
        }
    }

    override fun getSupportedOutputFormats(): Set<Int> {
        return streamConfigurationMapCompat.getOutputFormats()?.toSet() ?: emptySet()
    }

    override fun getSupportedResolutions(format: Int): List<Size> {
        return streamConfigurationMapCompat.getOutputSizes(format)?.toList() ?: emptyList()
    }

    override fun getSupportedHighResolutions(format: Int): List<Size> {
        return streamConfigurationMapCompat.getHighResolutionOutputSizes(format)?.toList()
            ?: emptyList()
    }

    private val maximumResolutionMapCompat: StreamConfigurationMapCompat? by
        lazy(LazyThreadSafetyMode.PUBLICATION) {
            cameraProperties.metadata.getMaximumResolutionStreamConfigurationMapCompat()
        }

    override fun isUltraHighResolutionSensorSupported(): Boolean =
        maximumResolutionMapCompat != null

    override fun getSupportedUltraHighResolutions(format: Int): List<Size> =
        maximumResolutionMapCompat?.getAllOutputSizes(format) ?: emptyList()

    @Suppress("UNCHECKED_CAST")
    @OptIn(ExperimentalCamera2Interop::class)
    override fun <T : Any> unwrapAs(type: Class<T>): T? =
        when (type) {
            Camera2CameraInfo::class.java -> camera2CameraInfo as T
            CameraProperties::class.java -> cameraProperties as T
            CameraMetadata::class.java -> cameraProperties.metadata as T
            else -> cameraProperties.metadata.unwrapAs(type)
        }

    override fun toString(): String = "CameraInfoAdapter<$cameraConfig.cameraId>"

    override fun getCameraQuirks(): Quirks {
        return cameraQuirks.quirks
    }

    override fun isFocusMeteringSupported(action: FocusMeteringAction): Boolean =
        focusMeteringControl.isFocusMeteringSupported(action)

    override fun getSupportedFrameRateRanges(): Set<Range<Int>> =
        cameraProperties.metadata[CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES]
            ?.toSet() ?: emptySet()

    private val zslIntersectionSizes: List<Size> =
        ZslUtil.computeZslIntersectionSizes(
            cameraProperties.metadata,
            android.graphics.ImageFormat.PRIVATE,
        )

    @OptIn(ExperimentalZeroShutterLag::class)
    override fun isZslSupported(): Boolean {
        return isPrivateReprocessingSupported && DeviceQuirks[ZslDisablerQuirk::class.java] == null
    }

    override fun canSupportZsl(sizes: List<Size>): Boolean {
        if (!isZslSupported) {
            return false
        }
        return sizes.any { it in zslIntersectionSizes }
    }

    override fun isPrivateReprocessingSupported(): Boolean {
        return cameraProperties.metadata.supportsPrivateReprocessing
    }

    override fun getSupportedDynamicRanges(): Set<DynamicRange> {
        return DynamicRangeProfilesCompat.fromCameraMetaData(cameraProperties.metadata)
            .supportedDynamicRanges
    }

    override fun isHighSpeedSupported(): Boolean = cameraProperties.metadata.supportsHighSpeedVideo

    override fun getSupportedHighSpeedFrameRateRanges(): Set<Range<Int>> {
        return streamConfigurationMapCompat.getHighSpeedVideoFpsRanges()?.toSet() ?: emptySet()
    }

    override fun getSupportedHighSpeedFrameRateRangesFor(size: Size): Set<Range<Int>> {
        return runCatching {
            streamConfigurationMapCompat.getHighSpeedVideoFpsRangesFor(size)?.toSet()
        }
            .getOrNull() ?: emptySet()
    }

    override fun getSupportedHighSpeedResolutions(): List<Size> {
        return streamConfigurationMapCompat.getHighSpeedVideoSizes()?.toList() ?: emptyList()
    }

    override fun getSupportedHighSpeedResolutionsFor(fpsRange: Range<Int>): List<Size> {
        return runCatching {
            streamConfigurationMapCompat.getHighSpeedVideoSizesFor(fpsRange)?.toList()
        }
            .getOrNull() ?: emptyList()
    }

    override fun getSensorRect(): Rect {
        val sensorRect =
            cameraProperties.metadata[CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE]
        if ("robolectric" == Build.FINGERPRINT && sensorRect == null) {
            return Rect(0, 0, 4000, 3000)
        }
        return sensorRect!!
    }

    override fun querySupportedDynamicRanges(
        candidateDynamicRanges: Set<DynamicRange>
    ): Set<DynamicRange> {
        return DynamicRanges.findAllPossibleMatches(candidateDynamicRanges, supportedDynamicRanges)
    }

    override fun getSupportedColorSpaces(
        dynamicRange: DynamicRange
    ): Set<androidx.camera.core.ColorSpace> {
        return androidx.camera.camera2.internal.ColorSpaceResolver.getSupportedColorSpaces(
            cameraProperties.metadata,
            supportedDynamicRanges,
            dynamicRange,
        )
    }

    override fun isPreviewStabilizationSupported(): Boolean {
        return cameraProperties.metadata.supportsPreviewStabilization
    }

    override fun isVideoStabilizationSupported(): Boolean {
        val availableVideoStabilizationModes =
            cameraProperties.metadata[
                    CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES]
        return availableVideoStabilizationModes != null &&
            availableVideoStabilizationModes.contains(CONTROL_VIDEO_STABILIZATION_MODE_ON)
    }

    override fun getIntrinsicZoomRatio(): Float =
        intrinsicZoomCalculator.calculateIntrinsicZoomRatio(cameraProperties.metadata)
            ?: run {
                warn { "Failed to calculate intrinsic zoom ratio for ${cameraProperties.cameraId}" }
                CameraInfo.INTRINSIC_ZOOM_RATIO_UNKNOWN
            }

    override fun isUseCaseCombinationSupported(
        useCases: List<UseCase>,
        cameraMode: Int,
        isFeatureComboInvocation: Boolean,
        cameraConfig: androidx.camera.core.impl.CameraConfig,
    ): Boolean {
        // If the UseCases exceed the resolutions then it will throw an exception
        try {
            streamSpecsCalculator.calculateSuggestedStreamSpecs(
                cameraMode = cameraMode,
                cameraInfoInternal = this,
                newUseCases = useCases,
                cameraConfig = cameraConfig,
                isFeatureComboInvocation = isFeatureComboInvocation,
            )
        } catch (e: IllegalArgumentException) {
            Camera2Logger.debug(e) {
                "CameraInfoAdapter#isUseCaseCombinationSupported:" +
                    " calculateSuggestedStreamSpecs failed"
            }
            return false
        }
        return true
    }

    override fun getAvailableCapabilities(): Set<Int> {
        return cameraProperties.metadata[CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES]
            ?.toSet() ?: emptySet()
    }

    override fun getSupportedExtensions(): Set<Int> {
        if (Build.VERSION.SDK_INT < CameraExtensionMode.MINIMUM_SUPPORTED_API_LEVEL) {
            return emptySet()
        }
        return cameraProperties.metadata.supportedExtensions
            .mapNotNull { camera2Mode -> ExtensionModeConverter.fromCamera2Mode(camera2Mode) }
            .toSet()
    }

    override fun isExtensionSupported(extensionMode: Int): Boolean {
        if (
            Build.VERSION.SDK_INT < CameraExtensionMode.MINIMUM_SUPPORTED_API_LEVEL ||
                !CameraExtensionMode.isExtensionEnabled(extensionMode)
        ) {
            return false
        }
        return cameraProperties.metadata.isExtensionSupported(
            ExtensionModeConverter.toCamera2Mode(extensionMode)
        )
    }

    override fun getCameraExtensionCapabilities(extensionMode: Int): CameraExtensionCapabilities? {
        if (
            Build.VERSION.SDK_INT < CameraExtensionMode.MINIMUM_SUPPORTED_API_LEVEL ||
                !isExtensionSupported(extensionMode)
        ) {
            return null
        }
        val camera2Mode = ExtensionModeConverter.toCamera2Mode(extensionMode)
        val lazyCapabilities =
            synchronized(lock) {
                extensionCapabilitiesCache.getOrPut(extensionMode) {
                    lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
                        CameraExtensionCapabilitiesAdapter(
                            cameraProperties.metadata.awaitExtensionMetadata(camera2Mode)
                        )
                    }
                }
            }
        return lazyCapabilities.value
    }

    override fun isRepeatingStreamForced(): Boolean = cameraXConfig.isRepeatingStreamForced

    override fun resolveRepeatingStream(
        unionInfo: CalculatedUseCaseInfo,
        streams: List<ResolvedStreamInfo>,
    ): ResolvedStreamInfo? =
        meteringRepeating.resolveStreamInfo(
            streams,
            supportedSurfaceCombination.get(),
            unionInfo.cameraMode,
        )

    override fun queryFastSwitchHardwareSupport(
        config: androidx.camera.core.SessionConfig,
        streams: List<ResolvedStreamInfo>,
    ): HardwareConfigQueryResult =
        fastSwitchConfigQuery?.isConfigSupported(config, streams)
            ?: HardwareConfigQueryResult.UNKNOWN

    public companion object {
        public inline fun <reified T : Any> CameraInfo.unwrapAs(): T? = unwrapAs(T::class.java)

        public fun <T : Any> CameraInfo.unwrapAs(type: Class<T>): T? =
            when (this) {
                is UnsafeWrapper -> this.unwrapAs(type)
                is CameraInfoInternal -> {
                    if (this.implementation !== this) {
                        this.implementation.unwrapAs(type)
                    } else {
                        null
                    }
                }
                else -> null
            }

        public val CameraInfo.cameraId: CameraId?
            get() = this.unwrapAs<CameraMetadata>()?.camera
    }
}
