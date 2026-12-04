/*
 * Copyright 2022 The Android Open Source Project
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

package androidx.camera.camera2.testing

import android.graphics.ImageFormat
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.params.StreamConfigurationMap
import android.util.Size
import androidx.camera.camera2.adapter.CameraControlStateAdapter
import androidx.camera.camera2.adapter.CameraInfoAdapter
import androidx.camera.camera2.adapter.CameraSessionLifecycleAdapter
import androidx.camera.camera2.adapter.CameraStateAdapter
import androidx.camera.camera2.adapter.SupportedSurfaceCombination
import androidx.camera.camera2.compat.StreamConfigurationMapCompat
import androidx.camera.camera2.compat.quirk.CameraQuirks
import androidx.camera.camera2.compat.workaround.ExtraSupportedSurfaceCombinationsContainer
import androidx.camera.camera2.compat.workaround.MeteringRegionCorrection
import androidx.camera.camera2.compat.workaround.NoOpAutoFlashAEModeDisabler
import androidx.camera.camera2.config.CameraConfig
import androidx.camera.camera2.impl.CameraCallbackMap
import androidx.camera.camera2.impl.CameraProperties
import androidx.camera.camera2.impl.ComboRequestListener
import androidx.camera.camera2.impl.DisplayInfoManager
import androidx.camera.camera2.impl.EvCompControl
import androidx.camera.camera2.impl.FastSwitchConfigQuery
import androidx.camera.camera2.impl.FocusMeteringControl
import androidx.camera.camera2.impl.LowLightBoostControl
import androidx.camera.camera2.impl.NightModeIndicatorMonitor
import androidx.camera.camera2.impl.State3AControl
import androidx.camera.camera2.impl.TorchControl
import androidx.camera.camera2.impl.UseCaseThreads
import androidx.camera.camera2.impl.ZoomControl
import androidx.camera.camera2.internal.IntrinsicZoomCalculatorImpl
import androidx.camera.camera2.pipe.CameraBackendId
import androidx.camera.camera2.pipe.CameraDevices
import androidx.camera.camera2.pipe.testing.FakeCameraDevices
import androidx.camera.camera2.pipe.testing.FakeCameraMetadata
import androidx.camera.camera2.pipe.testing.HighEndDeviceTemplate
import androidx.camera.common.CameraId
import androidx.camera.core.CameraXConfig
import androidx.camera.core.featuregroup.impl.FeatureCombinationQuery
import androidx.camera.core.impl.ImageFormatConstants
import androidx.camera.core.internal.StreamSpecsCalculator.Companion.NO_OP_STREAM_SPECS_CALCULATOR
import androidx.camera.testing.impl.fakes.FakeEncoderProfilesProvider
import androidx.test.core.app.ApplicationProvider
import com.google.common.util.concurrent.MoreExecutors
import javax.inject.Provider
import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.Mockito.`when`
import org.mockito.kotlin.any
import org.mockito.kotlin.mock
import org.robolectric.shadows.StreamConfigurationMapBuilder

object FakeCameraInfoAdapterCreator {
    private val CAMERA_ID_0 = CameraId("0")

    val useCaseThreads by lazy {
        val executor = MoreExecutors.directExecutor()
        val dispatcher = executor.asCoroutineDispatcher()
        val cameraScope =
            CoroutineScope(SupervisorJob() + dispatcher + CoroutineName("CameraInfoAdapterUtil"))
        UseCaseThreads(cameraScope, executor, dispatcher)
    }

    private const val formatPrivate = ImageFormatConstants.INTERNAL_DEFINED_IMAGE_FORMAT_PRIVATE

    private val streamConfigurationMap: StreamConfigurationMap =
        StreamConfigurationMapBuilder.newBuilder()
            .addOutputSize(formatPrivate, Size(1920, 1080))
            .addOutputSize(formatPrivate, Size(1280, 720))
            .addOutputSize(formatPrivate, Size(640, 480))
            .build()

    private val zoomControl = ZoomControl(FakeZoomCompat())

    /**
     * Creates a [StreamConfigurationMap] test stub with per-size [ImageFormat.PRIVATE] minimum
     * frame durations (since Robolectric's [StreamConfigurationMapBuilder] returns `0L`).
     */
    fun createMockStreamConfigurationMap(
        minFrameDurationsBySize: Map<Size, Long>,
        jpegSizes: Array<Size> = arrayOf(Size(4000, 3000)),
        rawSizes: Array<Size> = arrayOf(Size(4000, 3000)),
    ): StreamConfigurationMap {
        val privSizes = minFrameDurationsBySize.keys.toTypedArray()
        return mock<StreamConfigurationMap>().apply {
            `when`(getOutputSizes(ImageFormat.PRIVATE)).thenReturn(privSizes)
            `when`(getOutputSizes(SurfaceTexture::class.java)).thenReturn(privSizes)
            `when`(getOutputSizes(ImageFormat.JPEG)).thenReturn(jpegSizes)
            `when`(getOutputSizes(ImageFormat.RAW_SENSOR)).thenReturn(rawSizes)
            `when`(getOutputMinFrameDuration(anyInt(), any())).thenReturn(0L)
            `when`(getOutputMinFrameDuration(any<Class<*>>(), any())).thenReturn(0L)
            for ((size, durationNs) in minFrameDurationsBySize) {
                `when`(getOutputMinFrameDuration(ImageFormat.PRIVATE, size)).thenReturn(durationNs)
            }
        }
    }

    fun createCameraQuirks(
        metadata: androidx.camera.camera2.pipe.CameraMetadata =
            FakeCameraMetadata.fromTemplate(HighEndDeviceTemplate),
        streamConfigurationMapCompat: StreamConfigurationMapCompat =
            StreamConfigurationMapCompat(streamConfigurationMap, metadata),
    ): CameraQuirks {
        return CameraQuirks(metadata, streamConfigurationMapCompat)
    }

    fun createCameraInfoAdapter(
        cameraId: CameraId = CAMERA_ID_0,
        cameraProperties: CameraProperties =
            FakeCameraProperties(
                FakeCameraMetadata.fromTemplate(
                    template = HighEndDeviceTemplate,
                    cameraId = cameraId,
                    characteristicsOverrides =
                        mapOf(
                            CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP to
                                this.streamConfigurationMap
                        ),
                ),
                cameraId,
            ),
        zoomControl: ZoomControl = this.zoomControl,
        cameraDevices: CameraDevices =
            FakeCameraDevices(
                defaultCameraBackendId = CameraBackendId(cameraId.value),
                concurrentCameraBackendIds = emptySet(),
                cameraMetadataMap =
                    mapOf(CameraBackendId(cameraId.value) to listOf(cameraProperties.metadata)),
            ),
        fastSwitchConfigQuery: FastSwitchConfigQuery? = null,
        supportedSurfaceCombination: Provider<SupportedSurfaceCombination> = Provider {
            SupportedSurfaceCombination(
                ApplicationProvider.getApplicationContext(),
                cameraProperties.metadata,
                FakeEncoderProfilesProvider.Builder().build(),
                FeatureCombinationQuery.NO_OP_FEATURE_COMBINATION_QUERY,
                ExtraSupportedSurfaceCombinationsContainer(),
            )
        },
        displayInfoManager: DisplayInfoManager =
            DisplayInfoManager.getInstance(ApplicationProvider.getApplicationContext()),
        cameraXConfig: CameraXConfig = CameraXConfig.Builder().build(),
        streamConfigurationMap: StreamConfigurationMap = this.streamConfigurationMap,
    ): CameraInfoAdapter {
        val fakeRequestControl = FakeUseCaseCameraRequestControl()
        val fakeStreamConfigurationMap =
            StreamConfigurationMapCompat(streamConfigurationMap, cameraProperties.metadata)
        val fakeCameraQuirks =
            createCameraQuirks(cameraProperties.metadata, fakeStreamConfigurationMap)
        val fakeEncoderProfilesProvider = FakeEncoderProfilesProvider.Builder().build()
        val state3AControl =
            State3AControl(cameraProperties, NoOpAutoFlashAEModeDisabler, useCaseThreads).apply {
                requestControl = fakeRequestControl
            }
        val sessionLifecycleAdapter = CameraSessionLifecycleAdapter()
        return CameraInfoAdapter(
            cameraProperties,
            CameraConfig(cameraId),
            CameraStateAdapter(sessionLifecycleAdapter),
            CameraControlStateAdapter(
                zoomControl,
                EvCompControl(FakeEvCompCompat()),
                TorchControl(cameraProperties, state3AControl, useCaseThreads),
                LowLightBoostControl(
                    cameraProperties.metadata,
                    state3AControl,
                    useCaseThreads,
                    ComboRequestListener(),
                ),
            ),
            NightModeIndicatorMonitor(cameraProperties.metadata, ComboRequestListener()),
            CameraCallbackMap(),
            FocusMeteringControl(
                    cameraProperties,
                    MeteringRegionCorrection.Bindings.provideMeteringRegionCorrection(
                        fakeCameraQuirks
                    ),
                    state3AControl,
                    useCaseThreads,
                    FakeZoomCompat(),
                )
                .apply { requestControl = fakeRequestControl },
            fakeCameraQuirks,
            fakeEncoderProfilesProvider,
            fakeStreamConfigurationMap,
            IntrinsicZoomCalculatorImpl(cameraDevices),
            NO_OP_STREAM_SPECS_CALCULATOR,
            sessionLifecycleAdapter,
            fastSwitchConfigQuery,
            supportedSurfaceCombination,
            displayInfoManager,
            cameraXConfig,
        )
    }
}
