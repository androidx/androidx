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

package androidx.camera.core.impl

import android.util.Range
import androidx.camera.core.CameraUseCaseAdapterProvider
import androidx.camera.core.SessionConfig
import androidx.camera.core.featuregroup.impl.ResolvedFeatureGroup
import androidx.camera.core.featuregroup.impl.ResolvedFeatureGroup.Companion.resolveFeatureGroup
import androidx.camera.core.impl.UseCaseAdditionSimulator.cameraUseCaseAdapterProvider
import androidx.camera.core.impl.UseCaseAdditionSimulator.simulateAddUseCases
import androidx.camera.core.internal.CalculatedUseCaseInfo
import androidx.camera.core.internal.CameraUseCaseAdapter
import androidx.camera.core.internal.StreamSpecQueryResult

/**
 * A simulator for the addition of use cases to a [CameraUseCaseAdapter].
 *
 * This allows for a "dry run" of adding use cases to determine how the camera would configure
 * itself without actually binding the use cases. This is useful for predicting the outcome of
 * adding use cases and validating configurations before committing to them.
 */
public object UseCaseAdditionSimulator {
    /**
     * The [CameraUseCaseAdapterProvider] used to obtain a [CameraUseCaseAdapter] instance for the
     * simulation.
     *
     * This provider allows the simulator to access the necessary camera functionalities to perform
     * the "dry run" of adding use cases and must be set before calling [simulateAddUseCases] API.
     */
    @JvmStatic public lateinit var cameraUseCaseAdapterProvider: CameraUseCaseAdapterProvider

    /**
     * Simulates adding use cases to a [CameraUseCaseAdapter] and calculates the resulting use case
     * info.
     *
     * This method allows for a "dry run" of adding use cases without actually binding them to the
     * camera. It determines how the camera would configure itself given the provided
     * [cameraInfoInternal] and [sessionConfig].
     *
     * The [CameraUseCaseAdapter] instance is obtained through the [cameraUseCaseAdapterProvider]
     * property which must be set before calling this API.
     *
     * @param cameraInfoInternal The internal information of the underlying camera to simulate on.
     * @param sessionConfig The session configuration containing the use cases and other settings.
     *   If there are any unresolved configurations in the session config (e.g.
     *   [SessionConfig.preferredFeatureGroup]]), they will be resolved in the same manner as actual
     *   binding flow.
     * @param findSupportedFrameRateRanges Whether to find the supported frame rate ranges during
     *   the simulation, false by default to improve latency in cases where this info is not
     *   required. This info will be available through the [StreamSpecQueryResult]s of the returned
     *   [CalculatedUseCaseInfo].
     * @param resolvedFeatureGroup The pre-resolved feature group to apply, or `null` to resolve
     *   from [sessionConfig].
     * @param targetFrameRate The target frame rate range to apply when
     *   [findSupportedFrameRateRanges] is `false`. Defaults to [SessionConfig.frameRateRange].
     * @return A [CalculatedUseCaseInfo] object containing the simulated configuration result.
     * @throws IllegalStateException If a [CameraUseCaseAdapterProvider] has not been set yet.
     * @throws IllegalArgumentException If the underlying camera capabilities don't support the
     *   combination of features defined by [sessionConfig], [SessionConfig.cameraFilter] rejects
     *   the camera or specifies conflicting extended camera configs, or resolving the filter's
     *   config fails.
     * @throws CameraUseCaseAdapter.CameraException If the underlying camera capabilities don't
     *   support adding use cases with the provided [sessionConfig].
     */
    @Throws(IllegalStateException::class, CameraUseCaseAdapter.CameraException::class)
    @JvmOverloads
    @JvmStatic
    public fun simulateAddUseCases(
        cameraInfoInternal: CameraInfoInternal,
        sessionConfig: SessionConfig,
        findSupportedFrameRateRanges: Boolean = false,
        resolvedFeatureGroup: ResolvedFeatureGroup? = null,
        targetFrameRate: Range<Int> = sessionConfig.frameRateRange,
    ): CalculatedUseCaseInfo {
        check(::cameraUseCaseAdapterProvider.isInitialized) {
            "mCameraUseCaseAdapterProvider must be initialized first!"
        }

        val cameraUseCaseAdapter =
            cameraUseCaseAdapterProvider.provide(cameraInfoInternal, sessionConfig.cameraFilter)
        if (sessionConfig.isInitialEnabledUseCasesSet) {
            cameraUseCaseAdapter.setBoundSessionConfig(sessionConfig)
        }
        cameraUseCaseAdapter.viewPort = sessionConfig.viewPort
        cameraUseCaseAdapter.effects = sessionConfig.effects
        cameraUseCaseAdapter.sessionType = sessionConfig.sessionType
        cameraUseCaseAdapter.colorSpace = sessionConfig.colorSpace
        // The target frame rate of the session config must not constrain the query for its
        // supported frame rate ranges, see CameraInfo#getSupportedFrameRateRanges(SessionConfig).
        cameraUseCaseAdapter.frameRate =
            if (findSupportedFrameRateRanges) {
                StreamSpec.FRAME_RATE_RANGE_UNSPECIFIED
            } else {
                targetFrameRate
            }

        val adapterCameraInfo = cameraUseCaseAdapter.cameraInfo as? CameraInfoInternal
        val effectiveCameraInfo =
            if (
                adapterCameraInfo != null &&
                    adapterCameraInfo.cameraConfig !== cameraInfoInternal.cameraConfig
            ) {
                adapterCameraInfo
            } else {
                cameraInfoInternal
            }

        return cameraUseCaseAdapter.simulateAddUseCases(
            sessionConfig.useCases,
            resolvedFeatureGroup ?: sessionConfig.resolveFeatureGroup(effectiveCameraInfo),
            /*findSupportedFrameRateRanges=*/ findSupportedFrameRateRanges,
        )
    }
}
