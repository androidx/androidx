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

package androidx.camera.camera2.pipe.compat

import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.params.ColorSpaceProfiles
import android.hardware.camera2.params.MultiResolutionStreamConfigurationMap
import android.hardware.camera2.params.MultiResolutionStreamInfo
import android.hardware.camera2.params.StreamConfigurationMap
import android.os.Build
import androidx.camera.camera2.pipe.CameraMetadata.Companion.CAMERA_AVAILABLE_COLOR_SPACE_PROFILES
import androidx.camera.camera2.pipe.CameraMetadata.Companion.CAMERA_MULTI_RESOLUTION_STREAM_CONFIGURATION_MAP
import androidx.camera.camera2.pipe.CameraMetadata.Companion.availableColorSpaceProfiles
import androidx.camera.camera2.pipe.CameraMetadata.Companion.multiResolutionStreamConfigurationMap
import androidx.camera.camera2.pipe.CameraMetadata.Companion.streamConfigurationMap
import androidx.camera.camera2.pipe.PlatformApiCompat
import androidx.camera.camera2.pipe.StreamFormat
import androidx.camera.camera2.pipe.UnsupportedCameraColorSpaceProfiles
import androidx.camera.camera2.pipe.testing.FakeCamera2MetadataProvider
import androidx.camera.camera2.pipe.testing.FakeCameraColorSpaceProfiles
import androidx.camera.camera2.pipe.testing.FakeCameraMultiResolutionStreamConfigurationMap
import androidx.camera.camera2.pipe.testing.RobolectricCameraPipeTestRunner
import androidx.camera.common.CameraId
import androidx.camera.common.Metadata
import androidx.test.filters.SdkSuppress
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.mock
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.verifyNoInteractions
import org.mockito.kotlin.whenever
import org.robolectric.annotation.Config
import org.robolectric.annotation.internal.DoNotInstrument

@RunWith(RobolectricCameraPipeTestRunner::class)
@DoNotInstrument
@Config(sdk = [Config.ALL_SDKS])
internal class Camera2CameraMetadataTest {
    private class WrappedValue(val raw: Int)

    @Test
    fun get_wrappedKey_cachesWrappedInstanceAcrossCalls() {
        val mockCharacteristics = mock<CameraCharacteristics>()
        whenever(mockCharacteristics.get(CameraCharacteristics.LENS_FACING))
            .thenReturn(CameraCharacteristics.LENS_FACING_BACK)
        val metadata = createCamera2CameraMetadata(characteristics = mockCharacteristics)
        val key = Metadata.Key<WrappedValue>("androidx.camera.camera2.pipe.test.cachedWrapped")
        var wrapCount = 0

        val first =
            metadata.get(key, CameraCharacteristics.LENS_FACING) {
                wrapCount++
                WrappedValue(it)
            }
        val second =
            metadata.get(key, CameraCharacteristics.LENS_FACING) {
                wrapCount++
                WrappedValue(it)
            }

        assertThat(first?.raw).isEqualTo(CameraCharacteristics.LENS_FACING_BACK)
        assertThat(second).isSameInstanceAs(first)
        assertThat(wrapCount).isEqualTo(1)
        verify(mockCharacteristics, times(1)).get(CameraCharacteristics.LENS_FACING)
    }

    @Test
    fun get_wrappedKey_alsoCachesUnderlyingCharacteristicWithoutKeyCollision() {
        val mockCharacteristics = mock<CameraCharacteristics>()
        whenever(mockCharacteristics.get(CameraCharacteristics.LENS_FACING))
            .thenReturn(CameraCharacteristics.LENS_FACING_BACK)
        val metadata = createCamera2CameraMetadata(characteristics = mockCharacteristics)
        val key = Metadata.Key<WrappedValue>("androidx.camera.camera2.pipe.test.sharedCacheMap")

        val wrapped = metadata.get(key, CameraCharacteristics.LENS_FACING) { WrappedValue(it) }
        val raw = metadata[CameraCharacteristics.LENS_FACING]

        assertThat(wrapped?.raw).isEqualTo(CameraCharacteristics.LENS_FACING_BACK)
        assertThat(raw).isEqualTo(CameraCharacteristics.LENS_FACING_BACK)
        assertThat(metadata.get(key, CameraCharacteristics.LENS_FACING) { WrappedValue(it) })
            .isSameInstanceAs(wrapped)
        verify(mockCharacteristics, times(1)).get(CameraCharacteristics.LENS_FACING)
    }

    @Test
    fun getOrDefault_wrappedKey_cachesWrappedInstanceAcrossCalls() {
        val mockCharacteristics = mock<CameraCharacteristics>()
        whenever(mockCharacteristics.get(CameraCharacteristics.LENS_FACING))
            .thenReturn(CameraCharacteristics.LENS_FACING_FRONT)
        val metadata = createCamera2CameraMetadata(characteristics = mockCharacteristics)
        val key =
            Metadata.Key<WrappedValue>("androidx.camera.camera2.pipe.test.cachedWrappedOrDefault")
        val defaultValue = WrappedValue(-1)
        var wrapCount = 0

        val first =
            metadata.getOrDefault(key, CameraCharacteristics.LENS_FACING, defaultValue) {
                wrapCount++
                WrappedValue(it)
            }
        val second =
            metadata.getOrDefault(key, CameraCharacteristics.LENS_FACING, defaultValue) {
                wrapCount++
                WrappedValue(it)
            }

        assertThat(first.raw).isEqualTo(CameraCharacteristics.LENS_FACING_FRONT)
        assertThat(second).isSameInstanceAs(first)
        assertThat(wrapCount).isEqualTo(1)
        verify(mockCharacteristics, times(1)).get(CameraCharacteristics.LENS_FACING)
    }

    @Test
    fun get_wrappedKey_prefersExplicitMetadataWithoutQueryingCharacteristics() {
        val mockCharacteristics = mock<CameraCharacteristics>()
        val key = Metadata.Key<WrappedValue>("androidx.camera.camera2.pipe.test.explicitWrapped")
        val explicitValue = WrappedValue(42)
        val metadata =
            createCamera2CameraMetadata(
                characteristics = mockCharacteristics,
                metadata = mapOf(key to explicitValue),
            )
        var wrapCount = 0

        val result =
            metadata.get(key, CameraCharacteristics.LENS_FACING) {
                wrapCount++
                WrappedValue(it)
            }

        assertThat(result).isSameInstanceAs(explicitValue)
        assertThat(wrapCount).isEqualTo(0)
        verifyNoInteractions(mockCharacteristics)
    }

    @Test
    fun getOrDefault_wrappedKey_doesNotCacheNullOrDefaultBeforeCharacteristicBecomesAvailable() {
        val mockCharacteristics = mock<CameraCharacteristics>()
        whenever(mockCharacteristics.get(CameraCharacteristics.LENS_FACING))
            .thenReturn(null, null, CameraCharacteristics.LENS_FACING_BACK)
        val metadata = createCamera2CameraMetadata(characteristics = mockCharacteristics)
        val key = Metadata.Key<WrappedValue>("androidx.camera.camera2.pipe.test.nullThenAvailable")
        val default1 = WrappedValue(-1)
        val default2 = WrappedValue(-2)
        var wrapCount = 0

        val first =
            metadata.getOrDefault(key, CameraCharacteristics.LENS_FACING, default1) {
                wrapCount++
                WrappedValue(it)
            }
        val second =
            metadata.getOrDefault(key, CameraCharacteristics.LENS_FACING, default2) {
                wrapCount++
                WrappedValue(it)
            }
        val third =
            metadata.getOrDefault(key, CameraCharacteristics.LENS_FACING, default1) {
                wrapCount++
                WrappedValue(it)
            }
        val fourth =
            metadata.getOrDefault(key, CameraCharacteristics.LENS_FACING, default1) {
                wrapCount++
                WrappedValue(it)
            }

        assertThat(first).isSameInstanceAs(default1)
        assertThat(second).isSameInstanceAs(default2)
        assertThat(third.raw).isEqualTo(CameraCharacteristics.LENS_FACING_BACK)
        assertThat(fourth).isSameInstanceAs(third)
        assertThat(wrapCount).isEqualTo(1)
        verify(mockCharacteristics, times(3)).get(CameraCharacteristics.LENS_FACING)
    }

    @Test
    fun get_wrappedKey_doesNotCacheBlocklistedCharacteristic() {
        val mockCharacteristics = mock<CameraCharacteristics>()
        whenever(mockCharacteristics.get(CameraCharacteristics.SENSOR_ORIENTATION))
            .thenReturn(90, 270)
        val metadata =
            createCamera2CameraMetadata(
                characteristics = mockCharacteristics,
                cacheBlocklist = setOf(CameraCharacteristics.SENSOR_ORIENTATION),
            )
        val key = Metadata.Key<WrappedValue>("androidx.camera.camera2.pipe.test.blocklistedWrapped")
        var wrapCount = 0

        val first =
            metadata.get(key, CameraCharacteristics.SENSOR_ORIENTATION) {
                wrapCount++
                WrappedValue(it)
            }
        val second =
            metadata.get(key, CameraCharacteristics.SENSOR_ORIENTATION) {
                wrapCount++
                WrappedValue(it)
            }

        assertThat(first?.raw).isEqualTo(90)
        assertThat(second?.raw).isEqualTo(270)
        assertThat(second).isNotSameInstanceAs(first)
        assertThat(wrapCount).isEqualTo(2)
        verify(mockCharacteristics, times(2)).get(CameraCharacteristics.SENSOR_ORIENTATION)
    }

    @Test
    fun streamConfigurationMap_cachesWrappedInstance() {
        val mockCharacteristics = mock<CameraCharacteristics>()
        val mockStreamMap = mock<StreamConfigurationMap>()
        whenever(mockCharacteristics.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP))
            .thenReturn(mockStreamMap)
        val metadata = createCamera2CameraMetadata(characteristics = mockCharacteristics)

        val first = metadata.streamConfigurationMap
        val second = metadata.streamConfigurationMap

        assertThat(first).isNotNull()
        assertThat(second).isSameInstanceAs(first)
        verify(mockCharacteristics, times(1))
            .get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
    }

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.S)
    @Config(minSdk = Build.VERSION_CODES.S)
    fun multiResolutionStreamConfigurationMap_cachesWrappedInstance() {
        val mockCharacteristics = mock<CameraCharacteristics>()
        val mockMultiResMap = mock<MultiResolutionStreamConfigurationMap>()
        whenever(
                mockCharacteristics.get(
                    CameraCharacteristics.SCALER_MULTI_RESOLUTION_STREAM_CONFIGURATION_MAP
                )
            )
            .thenReturn(mockMultiResMap)
        val streamInfo = MultiResolutionStreamInfo(4000, 3000, "2")
        val platformApiCompat =
            object : PlatformApiCompat {
                override fun isMultiResolutionRawFormatsEnabled(): Boolean = true

                override fun getMixedRawOutputInfo(
                    multiResolutionStreamConfigurationMap: MultiResolutionStreamConfigurationMap
                ): Collection<MultiResolutionStreamInfo> = listOf(streamInfo)

                override fun getFormat(multiResolutionStreamInfo: MultiResolutionStreamInfo): Int =
                    StreamFormat.RAW12.value
            }
        val metadata =
            createCamera2CameraMetadata(
                characteristics = mockCharacteristics,
                platformApiCompat = platformApiCompat,
            )

        val first = checkNotNull(metadata.multiResolutionStreamConfigurationMap)
        val second = metadata.multiResolutionStreamConfigurationMap

        assertThat(second).isSameInstanceAs(first)
        assertThat(first.getMixedRawOutputInfo()).containsExactly(streamInfo)
        assertThat(first.getFormat(streamInfo)).isEqualTo(StreamFormat.RAW12)
        verify(mockCharacteristics, times(1))
            .get(CameraCharacteristics.SCALER_MULTI_RESOLUTION_STREAM_CONFIGURATION_MAP)
    }

    @Test
    @Config(maxSdk = Build.VERSION_CODES.R)
    fun multiResolutionStreamConfigurationMap_belowApi31_returnsNullOrMetadataOverride() {
        val mockCharacteristics = mock<CameraCharacteristics>()
        val withoutOverride = createCamera2CameraMetadata(characteristics = mockCharacteristics)
        assertThat(withoutOverride.multiResolutionStreamConfigurationMap).isNull()

        val fakeMap = FakeCameraMultiResolutionStreamConfigurationMap()
        val withOverride =
            createCamera2CameraMetadata(
                characteristics = mockCharacteristics,
                metadata = mapOf(CAMERA_MULTI_RESOLUTION_STREAM_CONFIGURATION_MAP to fakeMap),
            )
        assertThat(withOverride.multiResolutionStreamConfigurationMap).isSameInstanceAs(fakeMap)
        verifyNoInteractions(mockCharacteristics)
    }

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    @Config(minSdk = Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    fun availableColorSpaceProfiles_cachesWrappedInstance() {
        val mockCharacteristics = mock<CameraCharacteristics>()
        val mockProfiles = mock<ColorSpaceProfiles>()
        whenever(
                mockCharacteristics.get(
                    CameraCharacteristics.REQUEST_AVAILABLE_COLOR_SPACE_PROFILES
                )
            )
            .thenReturn(mockProfiles)
        val metadata = createCamera2CameraMetadata(characteristics = mockCharacteristics)

        val first = metadata.availableColorSpaceProfiles
        val second = metadata.availableColorSpaceProfiles

        assertThat(first).isNotNull()
        assertThat(second).isSameInstanceAs(first)
        verify(mockCharacteristics, times(1))
            .get(CameraCharacteristics.REQUEST_AVAILABLE_COLOR_SPACE_PROFILES)
    }

    @Test
    @Config(maxSdk = Build.VERSION_CODES.TIRAMISU)
    fun availableColorSpaceProfiles_belowApi34_returnsUnsupportedOrMetadataOverride() {
        val mockCharacteristics = mock<CameraCharacteristics>()
        val withoutOverride = createCamera2CameraMetadata(characteristics = mockCharacteristics)
        assertThat(withoutOverride.availableColorSpaceProfiles)
            .isSameInstanceAs(UnsupportedCameraColorSpaceProfiles)

        val fakeProfiles = FakeCameraColorSpaceProfiles()
        val withOverride =
            createCamera2CameraMetadata(
                characteristics = mockCharacteristics,
                metadata = mapOf(CAMERA_AVAILABLE_COLOR_SPACE_PROFILES to fakeProfiles),
            )
        assertThat(withOverride.availableColorSpaceProfiles).isSameInstanceAs(fakeProfiles)
        verifyNoInteractions(mockCharacteristics)
    }

    private fun createCamera2CameraMetadata(
        characteristics: CameraCharacteristics,
        metadata: Map<Metadata.Key<*>, Any?> = emptyMap(),
        cacheBlocklist: Set<CameraCharacteristics.Key<*>> = emptySet(),
        platformApiCompat: PlatformApiCompat? = null,
    ): Camera2CameraMetadata =
        Camera2CameraMetadata(
            camera = CameraId("0"),
            isRedacted = false,
            characteristics = characteristics,
            metadataProvider = FakeCamera2MetadataProvider(),
            metadata = metadata,
            cacheBlocklist = cacheBlocklist,
            platformApiCompat = platformApiCompat,
        )
}
