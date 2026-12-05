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

package androidx.camera.core

import android.content.Context
import androidx.annotation.RestrictTo
import androidx.camera.core.concurrent.CameraCoordinator
import androidx.camera.core.impl.AdapterCameraInfo
import androidx.camera.core.impl.CameraConfig
import androidx.camera.core.impl.CameraConfigProviderFilter
import androidx.camera.core.impl.CameraConfigs
import androidx.camera.core.impl.CameraInfoInternal
import androidx.camera.core.impl.CameraInternal
import androidx.camera.core.impl.CameraRepository
import androidx.camera.core.impl.ExtendedCameraConfigProviderStore
import androidx.camera.core.impl.UseCaseConfigFactory
import androidx.camera.core.internal.CameraUseCaseAdapter
import androidx.camera.core.internal.StreamSpecsCalculator

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public interface CameraUseCaseAdapterProvider {
    /**
     * Provides a [CameraUseCaseAdapter] for a single camera.
     *
     * @param cameraId The ID of the camera to provide the adapter for.
     * @return A [CameraUseCaseAdapter] instance.
     * @throws IllegalArgumentException If the specified camera id is unavailable.
     */
    @Throws(IllegalArgumentException::class)
    public fun provide(cameraId: String): CameraUseCaseAdapter

    /**
     * Provides a [CameraUseCaseAdapter] for a single camera based on the given [cameraInfoInternal]
     * and optional [cameraFilter].
     *
     * Implementations supporting extended [CameraConfig]s (such as camera extensions) should
     * override this method so the returned adapter carries the effective [CameraConfig] (from
     * [cameraInfoInternal] and/or [cameraFilter]) and physical camera ID.
     *
     * The default implementation delegates to [provide] with [CameraInfoInternal.getCameraId],
     * which ignores extended camera configs and is intended only for legacy/test fakes.
     *
     * @param cameraInfoInternal The [CameraInfoInternal] of the camera to provide the adapter for.
     * @param cameraFilter An optional [CameraFilter] (e.g., from [SessionConfig.cameraFilter]) that
     *   may specify an extended [CameraConfig] via [ExtendedCameraConfigProviderStore].
     * @return A [CameraUseCaseAdapter] instance.
     * @throws IllegalArgumentException If the specified camera is unavailable, rejected by
     *   [cameraFilter], or specifies conflicting extended camera configs.
     */
    @Throws(IllegalArgumentException::class)
    public fun provide(
        cameraInfoInternal: CameraInfoInternal,
        cameraFilter: CameraFilter?,
    ): CameraUseCaseAdapter = provide(cameraInfoInternal.cameraId)

    /**
     * Provides a [CameraUseCaseAdapter] for one or two cameras, allowing for advanced multi-camera
     * use cases.
     *
     * @param camera The primary [CameraInternal] instance.
     * @param secondaryCamera The secondary [CameraInternal] instance, or `null` if not used.
     * @param adapterCameraInfo The [AdapterCameraInfo] for the primary camera.
     * @param secondaryAdapterCameraInfo The [AdapterCameraInfo] for the secondary camera, or
     *   `null`.
     * @param compositionSettings The [CompositionSettings] for the primary camera.
     * @param secondaryCompositionSettings The [CompositionSettings] for the secondary camera.
     * @return A [CameraUseCaseAdapter] instance.
     */
    public fun provide(
        camera: CameraInternal,
        secondaryCamera: CameraInternal?,
        adapterCameraInfo: AdapterCameraInfo,
        secondaryAdapterCameraInfo: AdapterCameraInfo?,
        compositionSettings: CompositionSettings,
        secondaryCompositionSettings: CompositionSettings,
    ): CameraUseCaseAdapter
}

/**
 * Provides instances of [CameraUseCaseAdapter].
 *
 * This class is responsible for creating [CameraUseCaseAdapter] objects.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class CameraUseCaseAdapterProviderImpl(
    private val cameraRepository: CameraRepository,
    private val cameraCoordinator: CameraCoordinator,
    private val useCaseConfigFactory: UseCaseConfigFactory,
    private val streamSpecsCalculator: StreamSpecsCalculator,
    private val appContext: Context,
) : CameraUseCaseAdapterProvider {
    @Throws(IllegalArgumentException::class)
    public override fun provide(cameraId: String): CameraUseCaseAdapter {
        val camera = cameraRepository.getCamera(cameraId)
        return provideInternal(
            camera = camera,
            adapterCameraInfo =
                AdapterCameraInfo(camera.cameraInfoInternal, CameraConfigs.defaultConfig()),
        )
    }

    @Throws(IllegalArgumentException::class)
    public override fun provide(
        cameraInfoInternal: CameraInfoInternal,
        cameraFilter: CameraFilter?,
    ): CameraUseCaseAdapter {
        val camera = cameraRepository.getCamera(cameraInfoInternal.cameraId)
        val baseCameraConfig = cameraInfoInternal.cameraConfig
        val resolvedCameraConfig =
            resolveCameraConfig(
                cameraInfoForFilter = cameraInfoInternal,
                rawCameraInfo = camera.cameraInfoInternal,
                baseCameraConfig = baseCameraConfig,
                cameraFilter = cameraFilter,
            )
        val physicalCameraId = (cameraInfoInternal as? AdapterCameraInfo)?.physicalCameraId
        val adapterCameraInfo =
            if (
                cameraInfoInternal is AdapterCameraInfo &&
                    cameraInfoInternal.implementation === camera.cameraInfoInternal &&
                    resolvedCameraConfig === baseCameraConfig
            ) {
                cameraInfoInternal
            } else {
                AdapterCameraInfo(camera.cameraInfoInternal, physicalCameraId, resolvedCameraConfig)
            }
        return provideInternal(camera = camera, adapterCameraInfo = adapterCameraInfo)
    }

    private fun resolveCameraConfig(
        cameraInfoForFilter: CameraInfoInternal,
        rawCameraInfo: CameraInfoInternal,
        baseCameraConfig: CameraConfig,
        cameraFilter: CameraFilter?,
    ): CameraConfig {
        if (cameraFilter == null) {
            return baseCameraConfig
        }

        if (cameraFilter.filter(listOf(cameraInfoForFilter)).isEmpty()) {
            throw IllegalArgumentException(
                "Camera ${cameraInfoForFilter.cameraId} is not supported by the camera filter."
            )
        }

        val providerFilter = cameraFilter as? CameraConfigProviderFilter
        if (providerFilter == null && cameraFilter.identifier == CameraFilter.DEFAULT_ID) {
            return baseCameraConfig
        }

        val isBaseExtendedConfig = baseCameraConfig !== CameraConfigs.defaultConfig()
        if (
            isBaseExtendedConfig &&
                cameraFilter.identifier != CameraFilter.DEFAULT_ID &&
                baseCameraConfig.compatibilityId == cameraFilter.identifier
        ) {
            return baseCameraConfig
        }

        val filterCameraConfig =
            try {
                if (providerFilter != null) {
                    providerFilter.getCameraConfig(rawCameraInfo)
                } else {
                    ExtendedCameraConfigProviderStore.getConfigProvider(cameraFilter.identifier)
                        .getConfig(rawCameraInfo, appContext)
                }
            } catch (e: IllegalArgumentException) {
                throw e
            } catch (e: RuntimeException) {
                throw IllegalArgumentException(
                    "Failed to resolve CameraConfig for filter ${cameraFilter.identifier}.",
                    e,
                )
            } ?: return baseCameraConfig

        if (
            isBaseExtendedConfig &&
                baseCameraConfig.compatibilityId != filterCameraConfig.compatibilityId
        ) {
            throw IllegalArgumentException(
                "Cannot apply multiple extended camera configs at the same time."
            )
        }

        return filterCameraConfig
    }

    public override fun provide(
        camera: CameraInternal,
        secondaryCamera: CameraInternal?,
        adapterCameraInfo: AdapterCameraInfo,
        secondaryAdapterCameraInfo: AdapterCameraInfo?,
        compositionSettings: CompositionSettings,
        secondaryCompositionSettings: CompositionSettings,
    ): CameraUseCaseAdapter {
        return provideInternal(
            camera = camera,
            secondaryCamera = secondaryCamera,
            adapterCameraInfo = adapterCameraInfo,
            secondaryAdapterCameraInfo = secondaryAdapterCameraInfo,
            compositionSettings = compositionSettings,
            secondaryCompositionSettings = secondaryCompositionSettings,
        )
    }

    private fun provideInternal(
        camera: CameraInternal,
        secondaryCamera: CameraInternal? = null,
        adapterCameraInfo: AdapterCameraInfo,
        secondaryAdapterCameraInfo: AdapterCameraInfo? = null,
        compositionSettings: CompositionSettings = CompositionSettings.DEFAULT,
        secondaryCompositionSettings: CompositionSettings = CompositionSettings.DEFAULT,
    ): CameraUseCaseAdapter {
        return CameraUseCaseAdapter(
            camera,
            secondaryCamera,
            adapterCameraInfo,
            secondaryAdapterCameraInfo,
            compositionSettings,
            secondaryCompositionSettings,
            cameraCoordinator,
            streamSpecsCalculator,
            useCaseConfigFactory,
        )
    }
}
