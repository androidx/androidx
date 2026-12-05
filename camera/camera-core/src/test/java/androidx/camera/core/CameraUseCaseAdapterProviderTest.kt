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

import androidx.camera.core.impl.AdapterCameraInfo
import androidx.camera.core.impl.CameraConfig
import androidx.camera.core.impl.CameraConfigProviderFilter
import androidx.camera.core.impl.CameraConfigs
import androidx.camera.core.impl.CameraExtensionMode
import androidx.camera.core.impl.CameraRepository
import androidx.camera.core.impl.ForwardingCameraInfo
import androidx.camera.core.impl.Identifier
import androidx.camera.testing.fakes.FakeCamera
import androidx.camera.testing.fakes.FakeCameraInfoInternal
import androidx.camera.testing.impl.FakeStreamSpecsCalculator
import androidx.camera.testing.impl.fakes.FakeCameraConfig
import androidx.camera.testing.impl.fakes.FakeCameraCoordinator
import androidx.camera.testing.impl.fakes.FakeCameraExtensionCapabilities
import androidx.camera.testing.impl.fakes.FakeCameraFactory
import androidx.camera.testing.impl.fakes.FakeCameraFilter
import androidx.camera.testing.impl.fakes.FakeUseCaseConfigFactory
import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.internal.DoNotInstrument

@RunWith(RobolectricTestRunner::class)
@DoNotInstrument
@Config(sdk = [Config.ALL_SDKS])
class CameraUseCaseAdapterProviderTest {

    private val cameraCoordinator = FakeCameraCoordinator()
    private val useCaseConfigFactory = FakeUseCaseConfigFactory()
    private val streamSpecsCalculator = FakeStreamSpecsCalculator()

    @Test
    fun provide_withInvalidCameraId_throwsIllegalArgumentException() {
        // Arrange.
        val cameraId = "camera_0"
        val camera = FakeCamera(cameraId)
        val cameraFactory =
            FakeCameraFactory().apply { insertDefaultBackCamera(cameraId) { camera } }
        val cameraRepository = CameraRepository().apply { init(cameraFactory) }
        val cameraUseCaseAdapterProvider =
            CameraUseCaseAdapterProviderImpl(
                cameraRepository,
                cameraCoordinator,
                useCaseConfigFactory,
                streamSpecsCalculator,
            )

        // Act & Assert.
        assertThrows(IllegalArgumentException::class.java) {
            cameraUseCaseAdapterProvider.provide("non_existent_camera")
        }
    }

    @Test
    fun provide_withCameraId_returnsCameraUseCaseAdapter() {
        // Arrange.
        val cameraId = "camera_0"
        val camera = FakeCamera(cameraId)
        val cameraFactory =
            FakeCameraFactory().apply { insertDefaultBackCamera(cameraId) { camera } }
        val cameraRepository = CameraRepository().apply { init(cameraFactory) }
        val cameraUseCaseAdapterProvider =
            CameraUseCaseAdapterProviderImpl(
                cameraRepository,
                cameraCoordinator,
                useCaseConfigFactory,
                streamSpecsCalculator,
            )

        // Act: no exception is thrown.
        val adapter = cameraUseCaseAdapterProvider.provide(cameraId)

        // Assert.
        assertThat(adapter.adapterIdentifier.cameraIds)
            .containsExactly(CameraIdentifier.CompositeCameraId(cameraId))
    }

    @Test
    fun provide_withMultipleCamerasAndSettings_returnsCameraUseCaseAdapter() {
        // Arrange.
        val cameraId0 = "camera_0"
        val cameraInfo0 = FakeCameraInfoInternal(cameraId0)
        val camera0 = FakeCamera(cameraInfo0)
        val cameraId1 = "camera_1"
        val cameraInfo1 = FakeCameraInfoInternal(cameraId1)
        val camera1 = FakeCamera(cameraInfo1)
        val cameraFactory =
            FakeCameraFactory().apply {
                insertDefaultBackCamera(cameraId0) { camera0 }
                insertDefaultFrontCamera(cameraId1) { camera1 }
            }
        val cameraRepository = CameraRepository().apply { init(cameraFactory) }
        val cameraUseCaseAdapterProvider =
            CameraUseCaseAdapterProviderImpl(
                cameraRepository,
                cameraCoordinator,
                useCaseConfigFactory,
                streamSpecsCalculator,
            )
        val adapterCameraInfo0 =
            AdapterCameraInfo(camera0.cameraInfoInternal, CameraConfigs.defaultConfig())
        val adapterCameraInfo1 =
            AdapterCameraInfo(camera1.cameraInfoInternal, CameraConfigs.defaultConfig())

        // Act: no exception is thrown.
        val adapter =
            cameraUseCaseAdapterProvider.provide(
                camera0,
                camera1,
                adapterCameraInfo0,
                adapterCameraInfo1,
                CompositionSettings.DEFAULT,
                CompositionSettings.DEFAULT,
            )

        // Assert.
        val expectedCameraId =
            CameraIdentifier.Factory.fromAdapterInfos(adapterCameraInfo0, adapterCameraInfo1)
        assertThat(adapter.adapterIdentifier).isEqualTo(expectedCameraId)
    }

    @Test
    fun provide_withAdapterCameraInfoContainingExtendedConfig_appliesCameraConfig() {
        val cameraId = "camera_0"
        val camera = FakeCamera(cameraId)
        val provider = createProvider(cameraId, camera)
        val extendedConfig = FakeCameraConfig(extensionMode = CameraExtensionMode.BOKEH)
        val adapterCameraInfo = AdapterCameraInfo(camera.cameraInfoInternal, extendedConfig)

        val adapter = provider.provide(adapterCameraInfo, /* cameraFilter= */ null)

        assertThat(adapter.extendedConfig).isSameInstanceAs(extendedConfig)
        assertThat((adapter.cameraInfo as AdapterCameraInfo).cameraConfig)
            .isSameInstanceAs(extendedConfig)
    }

    @Test
    fun provide_withAdapterCameraInfoHavingPhysicalCameraId_preservesPhysicalCameraId() {
        val logicalId = "0"
        val physicalId = "2"
        val physicalCameraInfo = FakePhysicalCameraInfo(physicalId, physicalCameraId = physicalId)
        val logicalCameraInfo =
            FakePhysicalCameraInfo(logicalId, physicalCameraInfos = setOf(physicalCameraInfo))
        val camera = FakeCamera(logicalId, /* cameraControl= */ null, logicalCameraInfo)
        val provider = createProvider(logicalId, camera)
        val extendedConfig = FakeCameraConfig(extensionMode = CameraExtensionMode.BOKEH)
        val adapterCameraInfo = AdapterCameraInfo(logicalCameraInfo, physicalId, extendedConfig)

        val adapter = provider.provide(adapterCameraInfo, /* cameraFilter= */ null)

        val resultInfo = adapter.cameraInfo as AdapterCameraInfo
        assertThat(resultInfo.physicalCameraId).isEqualTo(physicalId)
        assertThat(adapter.extendedConfig).isSameInstanceAs(extendedConfig)
    }

    @Test
    fun provide_withPhysicalCameraAdapterInfoAndCameraFilter_preservesPhysicalIdAndConfig() {
        val logicalId = "0"
        val physicalId = "2"
        val physicalCameraInfo = FakePhysicalCameraInfo(physicalId, physicalCameraId = physicalId)
        val logicalCameraInfo =
            FakePhysicalCameraInfo(logicalId, physicalCameraInfos = setOf(physicalCameraInfo))
        val camera = FakeCamera(logicalId, /* cameraControl= */ null, logicalCameraInfo)
        val provider = createProvider(logicalId, camera)
        val filterId = Identifier.create("ext_filter_id")
        val resolvedConfig =
            FakeCameraConfig(
                extensionMode = CameraExtensionMode.BOKEH,
                compatibilityId = filterId,
            )
        val filter = createConfigProviderFilter(filterId) { resolvedConfig }
        val adapterCameraInfo =
            AdapterCameraInfo(logicalCameraInfo, physicalId, CameraConfigs.defaultConfig())

        val adapter = provider.provide(adapterCameraInfo, filter)

        val resultInfo = adapter.cameraInfo as AdapterCameraInfo
        assertThat(resultInfo).isNotSameInstanceAs(adapterCameraInfo)
        assertThat(resultInfo.physicalCameraId).isEqualTo(physicalId)
        assertThat(adapter.extendedConfig).isSameInstanceAs(resolvedConfig)
    }

    @Test
    fun provide_withForwardingCameraInfoWrappingAdapterCameraInfo_preservesCameraConfig() {
        val cameraId = "camera_0"
        val camera = FakeCamera(cameraId)
        val provider = createProvider(cameraId, camera)
        val extendedConfig = FakeCameraConfig(extensionMode = CameraExtensionMode.BOKEH)
        val adapterCameraInfo = AdapterCameraInfo(camera.cameraInfoInternal, extendedConfig)
        val forwardingCameraInfo = ForwardingCameraInfo(adapterCameraInfo)

        val adapter = provider.provide(forwardingCameraInfo, /* cameraFilter= */ null)

        assertThat(adapter.extendedConfig).isSameInstanceAs(extendedConfig)
    }

    @Test
    fun provide_withMatchingAdapterCameraConfigAndFilter_reusesExistingConfig() {
        val cameraId = "camera_0"
        val camera = FakeCamera(cameraId)
        val provider = createProvider(cameraId, camera)
        val filterId = Identifier.create("ext_filter_id")
        val existingConfig =
            FakeCameraConfig(
                extensionMode = CameraExtensionMode.BOKEH,
                compatibilityId = filterId,
            )
        var providerInvoked = false
        val filter =
            createConfigProviderFilter(filterId) {
                providerInvoked = true
                FakeCameraConfig(compatibilityId = filterId)
            }
        val adapterCameraInfo = AdapterCameraInfo(camera.cameraInfoInternal, existingConfig)

        val adapter = provider.provide(adapterCameraInfo, filter)

        assertThat(providerInvoked).isFalse()
        assertThat(adapter.extendedConfig).isSameInstanceAs(existingConfig)
        assertThat(adapter.cameraInfo).isSameInstanceAs(adapterCameraInfo)
    }

    @Test
    fun provide_withConflictingAdapterCameraConfigAndFilter_throwsIllegalArgumentException() {
        val cameraId = "camera_0"
        val camera = FakeCamera(cameraId)
        val provider = createProvider(cameraId, camera)
        val existingConfig: CameraConfig =
            FakeCameraConfig(
                extensionMode = CameraExtensionMode.BOKEH,
                compatibilityId = Identifier.create("ext_mode_a"),
            )
        val filterId = Identifier.create("ext_mode_b")
        val filter =
            createConfigProviderFilter(filterId) {
                FakeCameraConfig(
                    extensionMode = CameraExtensionMode.NIGHT,
                    compatibilityId = filterId,
                )
            }
        val adapterCameraInfo = AdapterCameraInfo(camera.cameraInfoInternal, existingConfig)

        assertThrows(IllegalArgumentException::class.java) {
            provider.provide(adapterCameraInfo, filter)
        }
    }

    @Test
    fun provide_withRejectingCameraFilter_throwsIllegalArgumentExceptionWithoutConfigLookup() {
        val cameraId = "camera_0"
        val camera = FakeCamera(cameraId)
        val provider = createProvider(cameraId, camera)
        val filterId = Identifier.create("rejected_ext_id")
        var providerInvoked = false
        val rejectingFilter =
            object : CameraConfigProviderFilter {
                override fun filter(cameraInfos: List<CameraInfo>): List<CameraInfo> = emptyList()

                override fun getIdentifier(): Identifier = filterId

                override fun getCameraConfig(cameraInfo: CameraInfo): CameraConfig {
                    providerInvoked = true
                    return FakeCameraConfig(compatibilityId = filterId)
                }
            }

        assertThrows(IllegalArgumentException::class.java) {
            provider.provide(camera.cameraInfoInternal, rejectingFilter)
        }
        assertThat(providerInvoked).isFalse()
    }

    @Test
    fun provide_whenConfigProviderThrowsRuntimeException_rethrowsAsIllegalArgumentException() {
        val cameraId = "camera_0"
        val camera = FakeCamera(cameraId)
        val provider = createProvider(cameraId, camera)
        val filterId = Identifier.create("throwing_ext_id")
        val throwingFilter =
            createConfigProviderFilter(filterId) {
                throw NullPointerException("Simulated capability fetch failure")
            }

        val exception =
            assertThrows(IllegalArgumentException::class.java) {
                provider.provide(camera.cameraInfoInternal, throwingFilter)
            }
        assertThat(exception).hasCauseThat().isInstanceOf(NullPointerException::class.java)
    }

    @Test
    fun provide_withDefaultIdOrNonProviderFilter_keepsBaseCameraConfig() {
        val cameraId = "camera_0"
        val camera = FakeCamera(cameraId)
        val provider = createProvider(cameraId, camera)
        val existingConfig = FakeCameraConfig(extensionMode = CameraExtensionMode.BOKEH)
        val adapterCameraInfo = AdapterCameraInfo(camera.cameraInfoInternal, existingConfig)

        val adapterWithDefaultId =
            provider.provide(adapterCameraInfo, FakeCameraFilter(CameraFilter.DEFAULT_ID))
        val adapterWithOtherFilter =
            provider.provide(adapterCameraInfo, FakeCameraFilter(Identifier.create("unregistered")))

        assertThat(adapterWithDefaultId.extendedConfig).isSameInstanceAs(existingConfig)
        assertThat(adapterWithOtherFilter.extendedConfig).isSameInstanceAs(existingConfig)
    }

    @Test
    fun provide_withCameraConfigProviderFilter_resolvesConfigWithoutGlobalStore() {
        val cameraId = "camera_0"
        val cameraInfo =
            FakeCameraInfoInternal(cameraId).apply {
                setSupportedExtensions(setOf(CameraExtensionMode.NIGHT))
                setCameraExtensionCapabilities(
                    CameraExtensionMode.NIGHT,
                    FakeCameraExtensionCapabilities(isPostviewSupported = true),
                )
            }
        val camera = FakeCamera(cameraId, null, cameraInfo)
        val provider = createProvider(cameraId, camera)
        val filterId = Identifier.create("config_provider_filter")
        val providedConfig =
            FakeCameraConfig(
                postviewSupported = true,
                compatibilityId = filterId,
                extensionMode = CameraExtensionMode.NIGHT,
            )
        val filter = createConfigProviderFilter(filterId) { providedConfig }

        val adapter = provider.provide(camera.cameraInfoInternal, filter)

        assertThat(adapter.extendedConfig).isSameInstanceAs(providedConfig)
        val adapterInfo = adapter.cameraInfo as AdapterCameraInfo
        assertThat(adapterInfo.extensionMode).isEqualTo(CameraExtensionMode.NIGHT)
        assertThat(adapterInfo.isPostviewSupported).isTrue()
    }

    @Test
    fun provide_withCameraConfigProviderFilterUsingDefaultId_resolvesConfig() {
        val cameraId = "camera_0"
        val camera = FakeCamera(cameraId)
        val provider = createProvider(cameraId, camera)
        val providedConfig =
            FakeCameraConfig(
                postviewSupported = true,
                compatibilityId = Identifier.create("default_id_config_provider"),
                extensionMode = CameraExtensionMode.BOKEH,
            )
        val filter =
            object : CameraConfigProviderFilter {
                override fun filter(cameraInfos: MutableList<CameraInfo>): MutableList<CameraInfo> =
                    ArrayList(cameraInfos)

                override fun getCameraConfig(cameraInfo: CameraInfo): CameraConfig = providedConfig
            }

        assertThat(filter.identifier).isEqualTo(CameraFilter.DEFAULT_ID)
        val adapter = provider.provide(camera.cameraInfoInternal, filter)

        assertThat(adapter.extendedConfig).isSameInstanceAs(providedConfig)
        assertThat((adapter.cameraInfo as AdapterCameraInfo).extensionMode)
            .isEqualTo(CameraExtensionMode.BOKEH)
    }

    private fun createConfigProviderFilter(
        identifier: Identifier,
        configProvider: (CameraInfo) -> CameraConfig?,
    ): CameraConfigProviderFilter =
        object : CameraConfigProviderFilter {
            override fun filter(cameraInfos: MutableList<CameraInfo>): MutableList<CameraInfo> =
                ArrayList(cameraInfos)

            override fun getIdentifier(): Identifier = identifier

            override fun getCameraConfig(cameraInfo: CameraInfo): CameraConfig? =
                configProvider(cameraInfo)
        }

    private fun createProvider(
        cameraId: String,
        camera: FakeCamera,
    ): CameraUseCaseAdapterProviderImpl {
        val cameraFactory =
            FakeCameraFactory().apply { insertDefaultBackCamera(cameraId) { camera } }
        val cameraRepository = CameraRepository().apply { init(cameraFactory) }
        return CameraUseCaseAdapterProviderImpl(
            cameraRepository,
            cameraCoordinator,
            useCaseConfigFactory,
            streamSpecsCalculator,
        )
    }

    private class FakePhysicalCameraInfo(
        cameraId: String,
        private val physicalCameraId: String? = null,
        private val physicalCameraInfos: Set<CameraInfo> = emptySet(),
    ) : ForwardingCameraInfo(FakeCameraInfoInternal(cameraId)) {
        override fun getCameraSelector(): CameraSelector {
            val base = super.getCameraSelector()
            return if (physicalCameraId != null) {
                CameraSelector.Builder.fromSelector(base)
                    .setPhysicalCameraId(physicalCameraId)
                    .build()
            } else {
                base
            }
        }

        override fun getPhysicalCameraInfos(): Set<CameraInfo> = physicalCameraInfos
    }
}
