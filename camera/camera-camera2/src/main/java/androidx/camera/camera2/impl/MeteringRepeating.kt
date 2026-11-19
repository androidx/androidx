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

package androidx.camera.camera2.impl

import android.graphics.ImageFormat
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.util.Range
import android.util.Size
import android.view.Surface
import androidx.annotation.GuardedBy
import androidx.camera.camera2.adapter.CameraUseCaseAdapter
import androidx.camera.camera2.adapter.SupportedSurfaceCombination
import androidx.camera.camera2.compat.StreamConfigurationMapCompat
import androidx.camera.camera2.compat.getMaxFrameRate
import androidx.camera.camera2.compat.workaround.getSupportedRepeatingSurfaceSizes
import androidx.camera.camera2.internal.DynamicRangeResolver
import androidx.camera.core.DynamicRange
import androidx.camera.core.UseCase
import androidx.camera.core.impl.AttachedSurfaceInfo
import androidx.camera.core.impl.CameraMode
import androidx.camera.core.impl.CaptureConfig
import androidx.camera.core.impl.Config
import androidx.camera.core.impl.DeferrableSurface
import androidx.camera.core.impl.ImageCaptureConfig
import androidx.camera.core.impl.ImageFormatConstants
import androidx.camera.core.impl.ImageInputConfig
import androidx.camera.core.impl.ImmediateSurface
import androidx.camera.core.impl.MutableOptionsBundle
import androidx.camera.core.impl.ResolvedStreamInfo
import androidx.camera.core.impl.SessionConfig
import androidx.camera.core.impl.SessionConfig.CloseableErrorListener
import androidx.camera.core.impl.StreamSpec
import androidx.camera.core.impl.StreamSpec.FRAME_RATE_RANGE_UNSPECIFIED
import androidx.camera.core.impl.StreamUseCase
import androidx.camera.core.impl.SurfaceConfig
import androidx.camera.core.impl.UseCaseConfig
import androidx.camera.core.impl.UseCaseConfig.OPTION_CAPTURE_TYPE
import androidx.camera.core.impl.UseCaseConfig.OPTION_DEFAULT_SESSION_CONFIG
import androidx.camera.core.impl.UseCaseConfig.OPTION_SESSION_CONFIG_UNPACKER
import androidx.camera.core.impl.UseCaseConfigFactory
import androidx.camera.core.impl.UseCaseConfigFactory.CaptureType
import androidx.camera.core.impl.utils.UseCaseUtil.getVideoStabilization
import androidx.camera.core.impl.utils.executor.CameraXExecutors
import androidx.camera.core.internal.TargetConfig.OPTION_TARGET_NAME
import androidx.camera.core.internal.compat.workaround.HdrVideoAspectRatioWorkaround
import androidx.camera.core.streamsharing.StreamSharingConfig
import kotlin.math.min

private val DEFAULT_PREVIEW_SIZE = Size(640, 480) // VGA

/**
 * A [UseCase] used to issue repeating requests when only [androidx.camera.core.ImageCapture] is
 * enabled, since taking a picture may require a repeating surface to perform pre-capture checks,
 * mainly around 3A.
 */
public class MeteringRepeating(
    private val cameraProperties: CameraProperties,
    config: MeteringRepeatingConfig,
    private val displayInfoManager: DisplayInfoManager,
) : UseCase(config) {

    private val streamConfigurationMapCompat =
        StreamConfigurationMapCompat(
            cameraProperties.metadata[CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP],
            cameraProperties.metadata,
        )

    private val isManualSensorSupported =
        cameraProperties.metadata[CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES]?.contains(
            CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR
        ) ?: false

    private val dynamicRangeResolver = DynamicRangeResolver(cameraProperties.metadata)
    private val colorSpaceResolver =
        androidx.camera.camera2.internal.ColorSpaceResolver(
            cameraProperties.metadata,
            isRepeatingStreamForced = false,
        )

    private val deferrableSurfaceLock = Any()

    private var closeableErrorListener: CloseableErrorListener? = null

    @GuardedBy("deferrableSurfaceLock") private var deferrableSurface: DeferrableSurface? = null

    override fun getDefaultConfig(
        applyDefaultConfig: Boolean,
        factory: UseCaseConfigFactory,
    ): MeteringRepeatingConfig = Builder(cameraProperties, displayInfoManager).useCaseConfig

    override fun getUseCaseConfigBuilder(config: Config): Builder =
        Builder(cameraProperties, displayInfoManager)

    override fun onSuggestedStreamSpecUpdated(
        primaryStreamSpec: StreamSpec,
        secondaryStreamSpec: StreamSpec?,
    ): StreamSpec {
        val surfaceSize =
            primaryStreamSpec.resolution.takeIf { it.width > 0 && it.height > 0 }
                ?: getProperPreviewSize(primaryStreamSpec.expectedFrameRateRange)
        updateSessionConfig(
            listOf(
                createPipeline(
                        surfaceSize,
                        primaryStreamSpec.dynamicRange,
                        primaryStreamSpec.colorSpace,
                    )
                    .build()
            )
        )
        return primaryStreamSpec.toBuilder().setResolution(surfaceSize).build()
    }

    override fun onUnbind() {
        closeableErrorListener?.close()
        closeableErrorListener = null
        synchronized(deferrableSurfaceLock) {
            deferrableSurface?.close()
            deferrableSurface = null
        }
    }

    /**
     * Sets up the use case's session configuration, mainly its [DeferrableSurface].
     *
     * @param dynamicRange The resolved dynamic range for the metering surface.
     * @param expectedFrameRateRange The session frame rate range used to select a surface size
     *   whose minimum frame duration does not limit the session frame rate.
     * @param resolvedSurfaceSize Pre-validated surface size computed by [resolveStreamInfo],
     *   defaulting to the proper preview size for [expectedFrameRateRange] when called standalone.
     * @param colorSpace The resolved session [androidx.camera.core.ColorSpace].
     */
    @JvmOverloads
    public fun setupSession(
        dynamicRange: DynamicRange = DynamicRange.SDR,
        expectedFrameRateRange: Range<Int> = FRAME_RATE_RANGE_UNSPECIFIED,
        resolvedSurfaceSize: Size = getProperPreviewSize(expectedFrameRateRange),
        colorSpace: androidx.camera.core.ColorSpace = androidx.camera.core.ColorSpace.UNSPECIFIED,
    ) {
        updateSuggestedStreamSpec(
            StreamSpec.builder(resolvedSurfaceSize)
                .setDynamicRange(dynamicRange)
                .setExpectedFrameRateRange(expectedFrameRateRange)
                .setColorSpace(colorSpace)
                .build(),
            null,
        )
    }

    private fun createPipeline(
        resolution: Size,
        dynamicRange: DynamicRange,
        colorSpace: androidx.camera.core.ColorSpace = androidx.camera.core.ColorSpace.UNSPECIFIED,
    ): SessionConfig.Builder {
        val surface =
            synchronized(deferrableSurfaceLock) { createAndManageDeferrableSurface(resolution) }

        // Closes the old error listener if there is
        closeableErrorListener?.close()
        val errorListener = CloseableErrorListener { _, _ ->
            updateSessionConfig(
                listOf(createPipeline(resolution, dynamicRange, colorSpace).build())
            )
            notifyReset()
        }
        closeableErrorListener = errorListener

        return SessionConfig.Builder.createFrom(MeteringRepeatingConfig(), resolution).apply {
            setTemplateType(CameraDevice.TEMPLATE_PREVIEW)
            addSurface(surface, dynamicRange)
            setColorSpace(colorSpace)
            setErrorListener(errorListener)
        }
    }

    /**
     * Creates a new DeferrableSurface and links its lifecycle to a new Surface/SurfaceTexture. This
     * method MUST be called inside the `deferrableSurfaceLock`.
     */
    @GuardedBy("deferrableSurfaceLock")
    private fun createAndManageDeferrableSurface(resolution: Size): DeferrableSurface {
        val surfaceTexture =
            SurfaceTexture(0).apply { setDefaultBufferSize(resolution.width, resolution.height) }
        val surface = Surface(surfaceTexture)

        // Close previous surface if any
        deferrableSurface?.close()

        // Create new surface and assign it
        val newSurface = ImmediateSurface(surface, resolution, imageFormat)
        deferrableSurface = newSurface

        // Link the new surface's lifetime to the native resources
        newSurface.terminationFuture.addListener(
            {
                surface.release()
                surfaceTexture.release()
            },
            CameraXExecutors.directExecutor(),
        )
        return newSurface
    }

    internal fun resolveStreamInfo(
        streams: List<ResolvedStreamInfo>,
        supportedSurfaceCombination: SupportedSurfaceCombination,
        @CameraMode.Mode cameraMode: Int = CameraMode.DEFAULT,
        sessionSurfaceConfigsProvider:
            ((SupportedSurfaceCombination.FeatureSettings) -> List<SurfaceConfig>)? =
            null,
    ): ResolvedStreamInfo? =
        synchronized(supportedSurfaceCombination) {
            if (streams.isEmpty()) {
                return null
            }
            val expectedFrameRateRange = streams.selectExpectedFrameRateRange()
            val attachedSurfaceInfoList =
                toAttachedSurfaceInfoList(streams, supportedSurfaceCombination, cameraMode)
            val meteringDynamicRange = resolveDynamicRange(attachedSurfaceInfoList) ?: return null
            val sessionColorSpace =
                try {
                    val cs =
                        colorSpaceResolver.resolveSessionColorSpace(
                            attachedSurfaceInfoList,
                            emptyList(),
                        )
                    colorSpaceResolver.validateColorSpaceSupport(
                        cs,
                        attachedSurfaceInfoList,
                        listOf(currentConfig),
                        mapOf(currentConfig to meteringDynamicRange),
                    )
                    cs
                } catch (e: IllegalArgumentException) {
                    Camera2Logger.warn(e) {
                        "Failed to validate color space for MeteringRepeating"
                    }
                    return null
                }

            val requiredMaxBitDepth =
                if (
                    meteringDynamicRange.bitDepth == DynamicRange.BIT_DEPTH_10_BIT ||
                        attachedSurfaceInfoList.any {
                            it.dynamicRange.bitDepth == DynamicRange.BIT_DEPTH_10_BIT
                        }
                ) {
                    DynamicRange.BIT_DEPTH_10_BIT
                } else {
                    DynamicRange.BIT_DEPTH_8_BIT
                }
            val hasVideoCapture = attachedSurfaceInfoList.any {
                it.captureTypes.contains(CaptureType.VIDEO_CAPTURE)
            }
            val videoStabilization = streams.map { it.useCaseConfig }.getVideoStabilization()
            val isUltraHdrOn = streams.any {
                it.useCaseConfig is ImageCaptureConfig &&
                    it.useCaseConfig.inputFormat == ImageFormat.JPEG_R
            }

            val featureSettings =
                SupportedSurfaceCombination.FeatureSettings(
                    cameraMode,
                    requiredMaxBitDepth,
                    hasVideoCapture = hasVideoCapture,
                    videoStabilization = videoStabilization,
                    isUltraHdrOn = isUltraHdrOn,
                    colorSpace = sessionColorSpace,
                )
            // Sizes with the aspect ratio of an HDR video are tried first, see
            // HdrRepeatingRequestFailureQuirk.
            val candidateSizes = buildList {
                attachedSurfaceInfoList.getHdrVideoSize()?.let { videoSize ->
                    addAll(resolveSurfaceSizeCandidates(expectedFrameRateRange, videoSize))
                }
                addAll(resolveSurfaceSizeCandidates(expectedFrameRateRange))
            }
                .distinct()

            val sessionSurfacesConfigs =
                sessionSurfaceConfigsProvider?.invoke(featureSettings)
                    ?: buildList {
                        for (stream in streams) {
                            val isUltraHighResolution =
                                stream.streamSpec.implementationOptions
                                    .usesMaximumResolutionPixelModeOnly()
                            for (format in stream.useCaseConfig.inputFormats) {
                                add(
                                    supportedSurfaceCombination.transformSurfaceConfig(
                                        cameraMode,
                                        format,
                                        stream.streamSpec.resolution,
                                        stream.useCaseConfig.streamUseCase,
                                        featureSettings,
                                        isUltraHighResolution = isUltraHighResolution,
                                    )
                                )
                            }
                        }
                    }

            fun isCandidateSupported(candidateSize: Size): Boolean {
                val meteringSurfaceConfig =
                    supportedSurfaceCombination.transformSurfaceConfig(
                        cameraMode,
                        imageFormat,
                        candidateSize,
                        currentConfig.streamUseCase,
                        featureSettings,
                    )
                return supportedSurfaceCombination
                    .checkSupported(
                        featureSettings,
                        mutableListOf<SurfaceConfig>().apply {
                            addAll(sessionSurfacesConfigs)
                            add(meteringSurfaceConfig)
                        },
                    )
                    .also {
                        Camera2Logger.debug {
                            "Combination of $sessionSurfacesConfigs + $this ($candidateSize) " +
                                "is supported: $it"
                        }
                    }
            }

            // Retry with the <= VGA size so a constrained stream combination keeps its repeating
            // stream instead of dropping it when the larger FPS-compatible size does not fit.
            val selectedSize =
                candidateSizes.firstOrNull { isCandidateSupported(it) } ?: return null

            ResolvedStreamInfo(
                currentConfig,
                StreamSpec.builder(selectedSize)
                    .setDynamicRange(meteringDynamicRange)
                    .setExpectedFrameRateRange(expectedFrameRateRange)
                    .setColorSpace(sessionColorSpace)
                    .build(),
            )
        }

    private fun getProperPreviewSize(expectedFrameRateRange: Range<Int>): Size =
        resolveSurfaceSizeCandidates(expectedFrameRateRange).first()

    /**
     * Returns candidate surface sizes: the preferred size that supports the upper bound of
     * [expectedFrameRateRange] (or the fallback size if none does), and the fallback size that
     * ignores the frame rate, i.e. the largest size <= min(VGA, display size). If
     * [preferredAspectRatioSize] is provided, only output sizes with a matching aspect ratio are
     * considered, returning an empty list if none match.
     */
    private fun resolveSurfaceSizeCandidates(
        expectedFrameRateRange: Range<Int>,
        preferredAspectRatioSize: Size? = null,
    ): List<Size> {
        var outputSizes = streamConfigurationMapCompat.getOutputSizes(ImageFormat.PRIVATE)
        if (outputSizes.isNullOrEmpty()) {
            if (streamConfigurationMapCompat.toStreamConfigurationMap() == null) {
                Camera2Logger.error { "Can not retrieve SCALER_STREAM_CONFIGURATION_MAP." }
            }
            return if (preferredAspectRatioSize != null) {
                emptyList()
            } else {
                listOf(DEFAULT_PREVIEW_SIZE)
            }
        }

        val supportedOutputSizes = outputSizes.getSupportedRepeatingSurfaceSizes()
        if (supportedOutputSizes.isNotEmpty()) {
            outputSizes = supportedOutputSizes
        } else {
            Camera2Logger.warn { "No supported output size list, fallback to current list" }
        }

        if (preferredAspectRatioSize != null) {
            val matchingSizes = outputSizes.filter {
                HdrVideoAspectRatioWorkaround.hasSameAspectRatio(it, preferredAspectRatioSize)
            }
            if (matchingSizes.isEmpty()) {
                return emptyList()
            }
            outputSizes = matchingSizes.toTypedArray()
        }

        val fallbackSize = selectPreviewSize(outputSizes)
        if (
            expectedFrameRateRange == FRAME_RATE_RANGE_UNSPECIFIED ||
                expectedFrameRateRange.upper <= 0
        ) {
            return listOf(fallbackSize)
        }

        // A small surface can have a longer minimum frame duration than larger ones on some
        // devices, which would cap the session frame rate.
        val fpsCompatibleSizes = outputSizes.filter { size ->
            streamConfigurationMapCompat.getMaxFrameRate(
                ImageFormat.PRIVATE,
                size,
                isManualSensorSupported,
            ) >= expectedFrameRateRange.upper
        }
        val primarySize =
            if (fpsCompatibleSizes.isNotEmpty()) {
                selectPreviewSize(fpsCompatibleSizes.toTypedArray())
            } else {
                fallbackSize
            }
        return listOf(primarySize, fallbackSize)
    }

    private fun selectPreviewSize(candidateSizes: Array<Size>): Size {
        val sortedSizes = candidateSizes.sortedBy { size ->
            size.width.toLong() * size.height.toLong()
        }

        // Find maximum supported resolution that is <= min(VGA, display resolution).
        // Using minimum supported size could cause issues on certain devices.
        val previewSize = displayInfoManager.getPreviewSize()
        val maxSizeProduct =
            min(640L * 480L, previewSize.width.toLong() * previewSize.height.toLong())

        var previousSize: Size? = null
        for (outputSize in sortedSizes) {
            val product = outputSize.width.toLong() * outputSize.height.toLong()
            if (product == maxSizeProduct) {
                return outputSize
            } else if (product > maxSizeProduct) {
                // Returns the maximum supported resolution that is <= min(VGA, display resolution)
                // if it is found
                return previousSize ?: break
            }
            previousSize = outputSize
        }

        // If not found, return the minimum size.
        return previousSize ?: sortedSizes[0]
    }

    /**
     * Returns the resolution of the 10-bit HDR video stream if [HdrVideoAspectRatioWorkaround] is
     * enabled, or `null` otherwise. On the affected devices, the repeating request fails when an
     * HDR video stream and a repeating stream of a different aspect ratio are configured together.
     */
    private fun List<AttachedSurfaceInfo>.getHdrVideoSize(): Size? {
        if (!HdrVideoAspectRatioWorkaround.isQuirkEnabled()) {
            return null
        }
        return firstOrNull {
            it.captureTypes.contains(CaptureType.VIDEO_CAPTURE) && it.dynamicRange.is10BitHdr
        }
            ?.size
    }

    private fun toAttachedSurfaceInfoList(
        streams: List<ResolvedStreamInfo>,
        supportedSurfaceCombination: SupportedSurfaceCombination,
        @CameraMode.Mode cameraMode: Int,
    ): List<AttachedSurfaceInfo> = streams.map { stream ->
        val useCaseConfig = stream.useCaseConfig
        val streamSpec = stream.streamSpec
        val surfaceResolution = streamSpec.resolution
        val isUltraHighResolution =
            streamSpec.implementationOptions.usesMaximumResolutionPixelModeOnly()
        val surfaceConfig =
            supportedSurfaceCombination.transformSurfaceConfig(
                cameraMode,
                useCaseConfig.inputFormat,
                surfaceResolution,
                useCaseConfig.streamUseCase,
                isUltraHighResolution = isUltraHighResolution,
            )
        val captureTypes =
            if (useCaseConfig is StreamSharingConfig) {
                useCaseConfig.captureTypes
            } else {
                listOf(useCaseConfig.captureType)
            }
        AttachedSurfaceInfo.create(
            surfaceConfig,
            useCaseConfig.inputFormat,
            surfaceResolution,
            streamSpec.dynamicRange,
            captureTypes,
            streamSpec.implementationOptions ?: MutableOptionsBundle.create(),
            streamSpec.sessionType,
            streamSpec.expectedFrameRateRange,
            useCaseConfig.isStrictFrameRateRequired,
            useCaseConfig.getCustomMaxFrameRate(surfaceResolution),
            streamSpec.colorSpace,
        )
    }

    private fun resolveDynamicRange(
        attachedSurfaceInfoList: List<AttachedSurfaceInfo>
    ): DynamicRange? =
        try {
            val sessionColorSpace =
                colorSpaceResolver.resolveSessionColorSpace(attachedSurfaceInfoList, emptyList())
            dynamicRangeResolver
                .resolveAndValidateDynamicRanges(
                    attachedSurfaceInfoList,
                    listOf(currentConfig),
                    listOf(0),
                    sessionColorSpace,
                )[currentConfig]
        } catch (e: IllegalArgumentException) {
            Camera2Logger.warn(e) { "Failed to resolve dynamic range for MeteringRepeating" }
            null
        }

    public class MeteringRepeatingConfig : UseCaseConfig<MeteringRepeating>, ImageInputConfig {
        private val config =
            MutableOptionsBundle.create().apply {
                insertOption(
                    OPTION_SESSION_CONFIG_UNPACKER,
                    CameraUseCaseAdapter.DefaultSessionOptionsUnpacker,
                )
                insertOption(
                    OPTION_DEFAULT_SESSION_CONFIG,
                    SessionConfig.Builder()
                        .apply { setTemplateType(CameraDevice.TEMPLATE_PREVIEW) }
                        .build(),
                )
                insertOption(OPTION_TARGET_NAME, "MeteringRepeating")
                insertOption(OPTION_CAPTURE_TYPE, CaptureType.METERING_REPEATING)
            }

        override fun getCaptureType(): CaptureType = CaptureType.METERING_REPEATING

        override fun getConfig(): MutableOptionsBundle = config

        override fun getInputFormat(): Int =
            ImageFormatConstants.INTERNAL_DEFINED_IMAGE_FORMAT_PRIVATE
    }

    public class Builder(
        private val cameraProperties: CameraProperties,
        private val displayInfoManager: DisplayInfoManager,
    ) : UseCaseConfig.Builder<MeteringRepeating, MeteringRepeatingConfig, Builder> {

        override fun getMutableConfig(): MutableOptionsBundle = MutableOptionsBundle.create()

        override fun getUseCaseConfig(): MeteringRepeatingConfig = MeteringRepeatingConfig()

        override fun setTargetClass(targetClass: Class<MeteringRepeating>): Builder = this

        override fun setTargetName(targetName: String): Builder = this

        override fun setDefaultSessionConfig(sessionConfig: SessionConfig): Builder = this

        override fun setDefaultCaptureConfig(captureConfig: CaptureConfig): Builder = this

        override fun setSessionOptionUnpacker(
            optionUnpacker: SessionConfig.OptionUnpacker
        ): Builder = this

        override fun setCaptureOptionUnpacker(
            optionUnpacker: CaptureConfig.OptionUnpacker
        ): Builder = this

        override fun setSurfaceOccupancyPriority(priority: Int): Builder = this

        override fun setZslDisabled(disabled: Boolean): Builder = this

        override fun setHighResolutionDisabled(disabled: Boolean): Builder = this

        override fun setCaptureType(captureType: UseCaseConfigFactory.CaptureType): Builder = this

        override fun setStreamUseCase(streamUseCase: StreamUseCase): Builder = this

        override fun build(): MeteringRepeating {
            return MeteringRepeating(cameraProperties, useCaseConfig, displayInfoManager)
        }
    }
}

/**
 * Selects the frame rate range used to size [MeteringRepeating] as the highest upper bound among
 * streams with a specified expected frame rate range.
 */
private fun List<ResolvedStreamInfo>.selectExpectedFrameRateRange(): Range<Int> =
    map { it.streamSpec.expectedFrameRateRange }
        .filter { it != FRAME_RATE_RANGE_UNSPECIFIED }
        .maxByOrNull { it.upper } ?: FRAME_RATE_RANGE_UNSPECIFIED
