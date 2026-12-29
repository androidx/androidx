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

package androidx.camera.camera2.pipe.compat

import android.graphics.ImageFormat
import android.hardware.camera2.params.MultiResolutionStreamConfigurationMap
import android.hardware.camera2.params.MultiResolutionStreamInfo
import android.os.Build
import androidx.camera.camera2.pipe.CameraMultiResolutionStreamConfigurationMap
import androidx.camera.camera2.pipe.PlatformApiCompat
import androidx.camera.camera2.pipe.StreamFormat
import androidx.camera.common.unwrapAs
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mock
import org.mockito.junit.MockitoJUnit
import org.mockito.junit.MockitoRule
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.verifyNoInteractions
import org.mockito.kotlin.whenever
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Tests for [Camera2MultiResolutionStreamConfigurationMap] */
@RunWith(RobolectricTestRunner::class)
@Config(minSdk = Build.VERSION_CODES.S)
class Camera2MultiResolutionStreamConfigurationMapTest {
    @get:Rule val mocks: MockitoRule = MockitoJUnit.rule()

    @Mock private lateinit var mockedConfigMap: MultiResolutionStreamConfigurationMap

    private lateinit var camera2MultiResolutionStreamConfigurationMap:
        Camera2MultiResolutionStreamConfigurationMap

    @Before
    fun setUp() {
        camera2MultiResolutionStreamConfigurationMap =
            Camera2MultiResolutionStreamConfigurationMap(mockedConfigMap)
    }

    @Test
    fun getOutputFormats_returnsConvertedFormats() {
        val frameworkFormats = intArrayOf(ImageFormat.JPEG, ImageFormat.YUV_420_888)
        whenever(mockedConfigMap.outputFormats) doReturn frameworkFormats
        val expectedFormats = listOf(StreamFormat.JPEG, StreamFormat.YUV_420_888)

        val result = camera2MultiResolutionStreamConfigurationMap.getOutputFormats()

        verify(mockedConfigMap, times(1)).outputFormats
        assertThat(result).containsExactlyElementsIn(expectedFormats)
    }

    @Test
    fun getInputFormats_returnsConvertedFormats() {
        val frameworkFormats = intArrayOf(ImageFormat.PRIVATE, ImageFormat.RAW_SENSOR)
        whenever(mockedConfigMap.inputFormats) doReturn frameworkFormats
        val expectedFormats = listOf(StreamFormat.PRIVATE, StreamFormat.RAW_SENSOR)

        val result = camera2MultiResolutionStreamConfigurationMap.getInputFormats()

        verify(mockedConfigMap, times(1)).inputFormats
        assertThat(result).containsExactlyElementsIn(expectedFormats)
    }

    @Test
    fun getOutputInfo_returnsCollectionFromParams() {
        val format = StreamFormat.JPEG
        val streamInfo1 = MultiResolutionStreamInfo(1920, 1080, "0")
        val streamInfo2 = MultiResolutionStreamInfo(1280, 720, "0")
        val expectedInfo: Collection<MultiResolutionStreamInfo> = listOf(streamInfo1, streamInfo2)
        whenever(mockedConfigMap.getOutputInfo(format.value)) doReturn expectedInfo

        val result = camera2MultiResolutionStreamConfigurationMap.getOutputInfo(format)

        verify(mockedConfigMap, times(1)).getOutputInfo(format.value)
        assertThat(result).containsExactlyElementsIn(expectedInfo)
    }

    @Test
    fun getInputInfo_returnsCollectionFromParams() {
        val format = StreamFormat.PRIVATE
        val streamInfo1 = MultiResolutionStreamInfo(4032, 3024, "1")
        val expectedInfo: Collection<MultiResolutionStreamInfo> = listOf(streamInfo1)
        whenever(mockedConfigMap.getInputInfo(format.value)) doReturn expectedInfo

        val result = camera2MultiResolutionStreamConfigurationMap.getInputInfo(format)

        verify(mockedConfigMap, times(1)).getInputInfo(format.value)
        assertThat(result).containsExactlyElementsIn(expectedInfo)
    }

    @Test
    fun unwrapAs_supportedType_returnsWrappedParams() {
        val unwrapped =
            camera2MultiResolutionStreamConfigurationMap.unwrapAs<
                MultiResolutionStreamConfigurationMap
            >()

        assertThat(unwrapped).isNotNull()
        assertThat(unwrapped).isSameInstanceAs(mockedConfigMap)
    }

    @Test
    fun unwrapAs_selfType_returnsSelf() {
        val unwrapped =
            camera2MultiResolutionStreamConfigurationMap.unwrapAs<
                Camera2MultiResolutionStreamConfigurationMap
            >()

        assertThat(unwrapped).isNotNull()
        assertThat(unwrapped).isSameInstanceAs(camera2MultiResolutionStreamConfigurationMap)
    }

    @Test
    fun unwrapAs_unsupportedType_returnsNull() {
        val unwrapped = camera2MultiResolutionStreamConfigurationMap.unwrapAs<String>()

        assertThat(unwrapped).isNull()
    }

    @Test
    @Config(maxSdk = 36)
    fun isConcurrentReadersSupported_belowApi37_returnsFalse() {
        val result =
            camera2MultiResolutionStreamConfigurationMap.isConcurrentReadersSupported(
                StreamFormat.JPEG
            )

        assertThat(result).isFalse()
        verifyNoInteractions(mockedConfigMap)
    }

    @Test
    @Config(minSdk = 37)
    fun isConcurrentReadersSupported_api37AndAbove_delegatesToFramework() {
        whenever(mockedConfigMap.isConcurrentReadersSupported(ImageFormat.JPEG)) doReturn true
        whenever(mockedConfigMap.isConcurrentReadersSupported(ImageFormat.YUV_420_888)) doReturn
            false

        assertThat(
                camera2MultiResolutionStreamConfigurationMap.isConcurrentReadersSupported(
                    StreamFormat.JPEG
                )
            )
            .isTrue()
        assertThat(
                camera2MultiResolutionStreamConfigurationMap.isConcurrentReadersSupported(
                    StreamFormat.YUV_420_888
                )
            )
            .isFalse()
        verify(mockedConfigMap, times(1)).isConcurrentReadersSupported(ImageFormat.JPEG)
        verify(mockedConfigMap, times(1)).isConcurrentReadersSupported(ImageFormat.YUV_420_888)
    }

    @Test
    fun mixedRawApis_withoutPlatformApiCompat_returnDefaults() {
        val streamInfo = MultiResolutionStreamInfo(4000, 3000, "2")

        assertThat(camera2MultiResolutionStreamConfigurationMap.getMixedRawOutputInfo()).isEmpty()
        assertThat(camera2MultiResolutionStreamConfigurationMap.isMixedRawConcurrencySupported())
            .isFalse()
        assertThat(camera2MultiResolutionStreamConfigurationMap.getFormat(streamInfo))
            .isEqualTo(StreamFormat.UNKNOWN)
        verifyNoInteractions(mockedConfigMap)
    }

    @Test
    fun mixedRawApis_whenPlatformApiCompatDisabled_returnDefaults() {
        val streamInfo = MultiResolutionStreamInfo(4000, 3000, "2")
        val disabledCompat =
            object : PlatformApiCompat {
                override fun isMultiResolutionRawFormatsEnabled(): Boolean = false
            }
        val configMap =
            Camera2MultiResolutionStreamConfigurationMap(mockedConfigMap, disabledCompat)

        assertThat(configMap.getMixedRawOutputInfo()).isEmpty()
        assertThat(configMap.isMixedRawConcurrencySupported()).isFalse()
        assertThat(configMap.getFormat(streamInfo)).isEqualTo(StreamFormat.UNKNOWN)
        verifyNoInteractions(mockedConfigMap)
    }

    @Test
    fun mixedRawApis_whenPlatformApiCompatEnabled_delegatesToPlatformApiCompat() {
        val streamInfo1 = MultiResolutionStreamInfo(4000, 3000, "2")
        val streamInfo2 = MultiResolutionStreamInfo(2000, 1500, "3")
        val enabledCompat =
            object : PlatformApiCompat {
                override fun isMultiResolutionRawFormatsEnabled(): Boolean = true

                override fun getMixedRawOutputInfo(
                    multiResolutionStreamConfigurationMap: MultiResolutionStreamConfigurationMap
                ): Collection<MultiResolutionStreamInfo> {
                    assertThat(multiResolutionStreamConfigurationMap)
                        .isSameInstanceAs(mockedConfigMap)
                    return listOf(streamInfo1, streamInfo2)
                }

                override fun isMixedRawConcurrencySupported(
                    multiResolutionStreamConfigurationMap: MultiResolutionStreamConfigurationMap
                ): Boolean {
                    assertThat(multiResolutionStreamConfigurationMap)
                        .isSameInstanceAs(mockedConfigMap)
                    return true
                }

                override fun getFormat(multiResolutionStreamInfo: MultiResolutionStreamInfo): Int =
                    when (multiResolutionStreamInfo) {
                        streamInfo1 -> StreamFormat.RAW10.value
                        streamInfo2 -> StreamFormat.RAW14.value
                        else -> StreamFormat.UNKNOWN.value
                    }
            }
        val configMap = Camera2MultiResolutionStreamConfigurationMap(mockedConfigMap, enabledCompat)

        assertThat(configMap.getMixedRawOutputInfo())
            .containsExactly(streamInfo1, streamInfo2)
            .inOrder()
        assertThat(configMap.isMixedRawConcurrencySupported()).isTrue()
        assertThat(configMap.getFormat(streamInfo1)).isEqualTo(StreamFormat.RAW10)
        assertThat(configMap.getFormat(streamInfo2)).isEqualTo(StreamFormat.RAW14)
    }

    @Test
    fun interfaceDefaultMixedRawMethods_returnDefaults() {
        val streamInfo = MultiResolutionStreamInfo(4000, 3000, "2")
        val minimalMap =
            object : CameraMultiResolutionStreamConfigurationMap {
                override fun getOutputFormats(): List<StreamFormat> = emptyList()

                override fun getInputFormats(): List<StreamFormat> = emptyList()

                override fun getOutputInfo(format: StreamFormat): List<MultiResolutionStreamInfo> =
                    emptyList()

                override fun getInputInfo(format: StreamFormat): List<MultiResolutionStreamInfo> =
                    emptyList()

                override fun isConcurrentReadersSupported(format: StreamFormat): Boolean = false

                override fun <T : Any> unwrapAs(type: Class<T>): T? = null
            }

        assertThat(minimalMap.getMixedRawOutputInfo()).isEmpty()
        assertThat(minimalMap.isMixedRawConcurrencySupported()).isFalse()
        assertThat(minimalMap.getFormat(streamInfo)).isEqualTo(StreamFormat.UNKNOWN)
    }
}
