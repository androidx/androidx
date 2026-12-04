/*
 * Copyright 2025 The Android Open Source Project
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

package androidx.camera.core.internal

import android.util.Pair
import android.util.Range
import android.util.Size
import androidx.camera.core.ColorSpace
import androidx.camera.core.UseCase
import androidx.camera.core.impl.AttachedSurfaceInfo
import androidx.camera.core.impl.CameraConfig
import androidx.camera.core.impl.CameraConfigs
import androidx.camera.core.impl.CameraDeviceSurfaceManager
import androidx.camera.core.impl.CameraInfoInternal
import androidx.camera.core.impl.CameraMode
import androidx.camera.core.impl.ColorSpaceResolver
import androidx.camera.core.impl.ImageCaptureConfig
import androidx.camera.core.impl.SessionConfig.SESSION_TYPE_REGULAR
import androidx.camera.core.impl.StreamSpec
import androidx.camera.core.impl.StreamSpec.FRAME_RATE_RANGE_UNSPECIFIED
import androidx.camera.core.impl.UseCaseConfig
import androidx.camera.core.impl.UseCaseConfigFactory
import androidx.camera.core.impl.utils.TransformUtils
import androidx.camera.core.impl.utils.UseCaseUtil.containsVideoCapture
import androidx.camera.core.impl.utils.UseCaseUtil.getVideoStabilization
import androidx.camera.core.streamsharing.StreamSharing
import androidx.core.util.Predicate

/**
 * Calculates the stream specs for a given combination of use cases and other settings/capabilities.
 */
public interface StreamSpecsCalculator {
    public fun setCameraDeviceSurfaceManager(
        cameraDeviceSurfaceManager: CameraDeviceSurfaceManager
    ) {
        // no-op by default
    }

    /**
     * Calculates the stream specs for a given combination of use cases and other
     * settings/capabilities.
     *
     * @throws kotlin.UninitializedPropertyAccessException if the camera device surface manager has
     *   not been set yet.
     * @throws IllegalArgumentException if no supported combination of surfaces can be found for the
     *   given image format, size, and use case within the context of the camera device's
     *   capabilities.
     */
    public fun calculateSuggestedStreamSpecs(
        @CameraMode.Mode cameraMode: Int,
        cameraInfoInternal: CameraInfoInternal,
        newUseCases: List<UseCase>,
        attachedUseCases: List<UseCase> = emptyList(),
        cameraConfig: CameraConfig = CameraConfigs.defaultConfig(),
        sessionType: Int = SESSION_TYPE_REGULAR,
        targetFrameRate: Range<Int> = FRAME_RATE_RANGE_UNSPECIFIED,
        isFeatureComboInvocation: Boolean = false,
        findSupportedFrameRateRanges: Boolean = false,
    ): StreamSpecQueryResult

    // TODO: b/448524973 - Remove this overload and add effectResolutionValidators (defaulting to
    //  emptyMap()) to the method above, so that no implementation can ignore the validators by
    //  only overriding the method above (as FakeStreamSpecsCalculator and NO_OP currently do).
    /**
     * Calculates the stream specs for a given combination of use cases, resolved effect resolution
     * validators, and other settings/capabilities.
     *
     * The default implementation ignores [effectResolutionValidators] and delegates to the method
     * above. Implementations that support effect resolution prioritization must override this
     * method.
     */
    public fun calculateSuggestedStreamSpecs(
        @CameraMode.Mode cameraMode: Int,
        cameraInfoInternal: CameraInfoInternal,
        newUseCases: List<UseCase>,
        attachedUseCases: List<UseCase> = emptyList(),
        cameraConfig: CameraConfig = CameraConfigs.defaultConfig(),
        sessionType: Int = SESSION_TYPE_REGULAR,
        targetFrameRate: Range<Int> = FRAME_RATE_RANGE_UNSPECIFIED,
        isFeatureComboInvocation: Boolean = false,
        findSupportedFrameRateRanges: Boolean = false,
        effectResolutionValidators: Map<UseCase, Predicate<Size>>,
    ): StreamSpecQueryResult =
        calculateSuggestedStreamSpecs(
            cameraMode,
            cameraInfoInternal,
            newUseCases,
            attachedUseCases,
            cameraConfig,
            sessionType,
            targetFrameRate,
            isFeatureComboInvocation,
            findSupportedFrameRateRanges,
            effectResolutionValidators,
            ColorSpace.UNSPECIFIED,
        )

    /**
     * Calculates the stream specs for a given combination of use cases, resolved effect resolution
     * validators, session color space, and other settings/capabilities.
     */
    public fun calculateSuggestedStreamSpecs(
        @CameraMode.Mode cameraMode: Int,
        cameraInfoInternal: CameraInfoInternal,
        newUseCases: List<UseCase>,
        attachedUseCases: List<UseCase> = emptyList(),
        cameraConfig: CameraConfig = CameraConfigs.defaultConfig(),
        sessionType: Int = SESSION_TYPE_REGULAR,
        targetFrameRate: Range<Int> = FRAME_RATE_RANGE_UNSPECIFIED,
        isFeatureComboInvocation: Boolean = false,
        findSupportedFrameRateRanges: Boolean = false,
        effectResolutionValidators: Map<UseCase, Predicate<Size>>,
        colorSpace: ColorSpace,
    ): StreamSpecQueryResult =
        calculateSuggestedStreamSpecs(
            cameraMode,
            cameraInfoInternal,
            newUseCases,
            attachedUseCases,
            cameraConfig,
            sessionType,
            targetFrameRate,
            isFeatureComboInvocation,
            findSupportedFrameRateRanges,
        )

    public companion object {
        @JvmField
        public val NO_OP_STREAM_SPECS_CALCULATOR: StreamSpecsCalculator =
            object : StreamSpecsCalculator {
                override fun calculateSuggestedStreamSpecs(
                    cameraMode: Int,
                    cameraInfoInternal: CameraInfoInternal,
                    newUseCases: List<UseCase>,
                    attachedUseCases: List<UseCase>,
                    cameraConfig: CameraConfig,
                    sessionType: Int,
                    targetFrameRate: Range<Int>,
                    isFeatureComboInvocation: Boolean,
                    findSupportedFrameRateRanges: Boolean,
                ): StreamSpecQueryResult {
                    return StreamSpecQueryResult()
                }
            }

        // Since @JvmOverloads is not supported for interface methods and we may need to call this
        // from Java codes like Camera2CameraInfoImpl, creating an extension function for Java
        // callers wanting to take advantage of the default params.
        /**
         * Calculates the stream specs for a given combination of use cases and other
         * settings/capabilities.
         *
         * @throws kotlin.UninitializedPropertyAccessException if the camera device surface manager
         *   has not been set yet.
         */
        @JvmOverloads
        public fun StreamSpecsCalculator.calculateSuggestedStreamSpecsCompat(
            @CameraMode.Mode cameraMode: Int,
            cameraInfoInternal: CameraInfoInternal,
            newUseCases: List<UseCase>,
            cameraConfig: CameraConfig = CameraConfigs.defaultConfig(),
            isFeatureComboInvocation: Boolean = false,
            attachedUseCases: List<UseCase> = emptyList(),
            sessionType: Int = SESSION_TYPE_REGULAR,
            targetFrameRate: Range<Int> = FRAME_RATE_RANGE_UNSPECIFIED,
            findSupportedFrameRateRanges: Boolean = false,
        ): StreamSpecQueryResult {
            return calculateSuggestedStreamSpecs(
                cameraMode = cameraMode,
                cameraInfoInternal = cameraInfoInternal,
                newUseCases = newUseCases,
                attachedUseCases = attachedUseCases,
                cameraConfig = cameraConfig,
                sessionType = sessionType,
                targetFrameRate = targetFrameRate,
                isFeatureComboInvocation = isFeatureComboInvocation,
                findSupportedFrameRateRanges = findSupportedFrameRateRanges,
            )
        }
    }
}

public class StreamSpecsCalculatorImpl(
    private val useCaseConfigFactory: UseCaseConfigFactory,
    private var cameraDeviceSurfaceManager: CameraDeviceSurfaceManager? = null,
) : StreamSpecsCalculator {
    override fun setCameraDeviceSurfaceManager(
        cameraDeviceSurfaceManager: CameraDeviceSurfaceManager
    ) {
        this.cameraDeviceSurfaceManager = cameraDeviceSurfaceManager
    }

    override fun calculateSuggestedStreamSpecs(
        @CameraMode.Mode cameraMode: Int,
        cameraInfoInternal: CameraInfoInternal,
        newUseCases: List<UseCase>,
        attachedUseCases: List<UseCase>,
        cameraConfig: CameraConfig,
        sessionType: Int,
        targetFrameRate: Range<Int>,
        isFeatureComboInvocation: Boolean,
        findSupportedFrameRateRanges: Boolean,
    ): StreamSpecQueryResult =
        calculateSuggestedStreamSpecs(
            cameraMode,
            cameraInfoInternal,
            newUseCases,
            attachedUseCases,
            cameraConfig,
            sessionType,
            targetFrameRate,
            isFeatureComboInvocation,
            findSupportedFrameRateRanges,
            emptyMap(),
            ColorSpace.UNSPECIFIED,
        )

    override fun calculateSuggestedStreamSpecs(
        @CameraMode.Mode cameraMode: Int,
        cameraInfoInternal: CameraInfoInternal,
        newUseCases: List<UseCase>,
        attachedUseCases: List<UseCase>,
        cameraConfig: CameraConfig,
        sessionType: Int,
        targetFrameRate: Range<Int>,
        isFeatureComboInvocation: Boolean,
        findSupportedFrameRateRanges: Boolean,
        effectResolutionValidators: Map<UseCase, Predicate<Size>>,
        colorSpace: ColorSpace,
    ): StreamSpecQueryResult {
        // Calculate stream specs for use cases already attached.
        val result =
            calculateSuggestedStreamSpecsForAttachedUseCases(
                cameraMode,
                cameraInfoInternal,
                attachedUseCases,
            )

        // Calculate and add the stream specs for new use cases.
        val surfaceStreamSpecQueryResult =
            calculateSuggestedStreamSpecsForNewUseCases(
                cameraMode,
                cameraInfoInternal,
                newUseCases,
                result.second,
                CameraUseCaseAdapter.getConfigs(
                    newUseCases,
                    cameraConfig.useCaseConfigFactory,
                    useCaseConfigFactory,
                    sessionType,
                    targetFrameRate,
                    effectResolutionValidators,
                    colorSpace,
                ),
                isFeatureComboInvocation,
                findSupportedFrameRateRanges,
                colorSpace,
            )

        return StreamSpecQueryResult(
            result.first + surfaceStreamSpecQueryResult.streamSpecs,
            surfaceStreamSpecQueryResult.supportedFrameRateRanges,
        )
    }

    private fun calculateSuggestedStreamSpecsForAttachedUseCases(
        @CameraMode.Mode cameraMode: Int,
        cameraInfoInternal: CameraInfoInternal,
        attachedUseCases: List<UseCase>,
    ): Pair<Map<UseCase, StreamSpec>, Map<AttachedSurfaceInfo, UseCase>> {
        val existingSurfaces = mutableListOf<AttachedSurfaceInfo>()
        val cameraId = cameraInfoInternal.getCameraId()
        val suggestedStreamSpecs = mutableMapOf<UseCase, StreamSpec>()
        val surfaceInfoUseCaseMap = mutableMapOf<AttachedSurfaceInfo, UseCase>()

        // Get resolution for current use cases.
        for (useCase in attachedUseCases) {
            val attachedStreamSpec =
                requireNotNull(useCase.attachedStreamSpec) {
                    "Attached stream spec cannot be null for already attached use cases."
                }

            val surfaceConfig =
                checkNotNull(cameraDeviceSurfaceManager)
                    .transformSurfaceConfig(
                        cameraMode,
                        cameraId,
                        useCase.imageFormat,
                        requireNotNull(useCase.attachedSurfaceResolution) {
                            "Attached surface resolution cannot be null for already attached use cases."
                        },
                        useCase.currentConfig.streamUseCase,
                        ImageCaptureConfig.isUltraHighResolutionSensorEnabled(
                            useCase.currentConfig
                        ),
                    )

            val attachedSurfaceInfo =
                AttachedSurfaceInfo.create(
                    surfaceConfig,
                    useCase.imageFormat,
                    useCase.attachedSurfaceResolution!!,
                    attachedStreamSpec.dynamicRange,
                    StreamSharing.getCaptureTypes(useCase),
                    attachedStreamSpec.getImplementationOptions(),
                    useCase.currentConfig.getSessionType(SESSION_TYPE_REGULAR),
                    requireNotNull(
                        useCase.currentConfig.getTargetFrameRate(FRAME_RATE_RANGE_UNSPECIFIED)
                    ),
                    useCase.currentConfig.isStrictFrameRateRequired,
                    useCase.currentConfig.getCustomMaxFrameRate(
                        useCase.attachedSurfaceResolution!!
                    ),
                    attachedStreamSpec.colorSpace,
                )
            existingSurfaces.add(attachedSurfaceInfo)
            surfaceInfoUseCaseMap.put(attachedSurfaceInfo, useCase)
            suggestedStreamSpecs.put(useCase, attachedStreamSpec)
        }

        return Pair(suggestedStreamSpecs, surfaceInfoUseCaseMap)
    }

    private fun calculateSuggestedStreamSpecsForNewUseCases(
        @CameraMode.Mode cameraMode: Int,
        cameraInfoInternal: CameraInfoInternal,
        newUseCases: List<UseCase>,
        attachedSurfaceInfoToUseCaseMap: Map<AttachedSurfaceInfo, UseCase>,
        configPairMap: Map<UseCase, CameraUseCaseAdapter.ConfigPair>,
        isFeatureComboInvocation: Boolean,
        findSupportedFrameRateRanges: Boolean,
        colorSpace: ColorSpace,
    ): StreamSpecQueryResult {
        val cameraId = cameraInfoInternal.getCameraId()
        val suggestedStreamSpecs = mutableMapOf<UseCase, StreamSpec>()
        var supportedFrameRateRanges: Set<Range<Int>>? = null

        // Calculate resolution for new use cases.
        if (!newUseCases.isEmpty()) {
            val configToUseCaseMap = mutableMapOf<UseCaseConfig<*>, UseCase>()
            val configToSupportedSizesMap = mutableMapOf<UseCaseConfig<*>, MutableList<Size>>()
            val sensorRect =
                try {
                    cameraInfoInternal.getSensorRect()
                } catch (_: NullPointerException) {
                    // TODO(b/274531208): Remove the unnecessary SENSOR_INFO_ACTIVE_ARRAY_SIZE NPE
                    //  check related code only which is used for robolectric tests
                    null
                }
            val supportedOutputSizesSorter =
                SupportedOutputSizesSorter(
                    cameraInfoInternal,
                    if (sensorRect != null) TransformUtils.rectToSize(sensorRect) else null,
                )
            for (useCase in newUseCases) {
                val configPair: CameraUseCaseAdapter.ConfigPair =
                    requireNotNull(configPairMap[useCase])

                // Combine with default configuration.
                val combinedUseCaseConfig =
                    useCase.mergeConfigs(
                        cameraInfoInternal,
                        configPair.mExtendedConfig,
                        configPair.mCameraConfig,
                    )
                configToUseCaseMap[combinedUseCaseConfig] = useCase
                configToSupportedSizesMap[combinedUseCaseConfig] =
                    supportedOutputSizesSorter.getSortedSupportedOutputSizes(combinedUseCaseConfig)
            }

            ColorSpaceResolver.validateDynamicRangeCompatibility(
                colorSpace,
                configToUseCaseMap.keys,
                attachedSurfaceInfoToUseCaseMap.keys,
            )

            // Reuse the use case configs merged above instead of merging them again.
            val videoStabilization = configToUseCaseMap.keys.getVideoStabilization()

            // Get suggested stream specifications and update the use case session configuration
            val (
                streamSpecMapForNewUseCases,
                streamSpecMapForAttachedSurfaces,
                supportedFpsRanges,
            ) = checkNotNull(cameraDeviceSurfaceManager)
                .getSuggestedStreamSpecs(
                    cameraMode,
                    cameraId,
                    ArrayList<AttachedSurfaceInfo?>(attachedSurfaceInfoToUseCaseMap.keys),
                    configToSupportedSizesMap,
                    videoStabilization,
                    newUseCases.containsVideoCapture(),
                    isFeatureComboInvocation,
                    findSupportedFrameRateRanges,
                )

            for (entry in configToUseCaseMap.entries) {
                suggestedStreamSpecs.put(
                    entry.value,
                    requireNotNull(streamSpecMapForNewUseCases[entry.key]),
                )
            }
            for (entry in streamSpecMapForAttachedSurfaces.entries) {
                if (attachedSurfaceInfoToUseCaseMap.containsKey(entry.key)) {
                    suggestedStreamSpecs.put(
                        requireNotNull(attachedSurfaceInfoToUseCaseMap[entry.key]),
                        entry.value,
                    )
                }
            }

            supportedFrameRateRanges = supportedFpsRanges
        }
        return StreamSpecQueryResult(suggestedStreamSpecs, supportedFrameRateRanges)
    }

    private companion object {
        private const val TAG = "StreamSpecsCalculatorImpl"
    }
}
