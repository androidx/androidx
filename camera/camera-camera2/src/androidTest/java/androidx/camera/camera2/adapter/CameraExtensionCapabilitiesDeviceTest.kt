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

package androidx.camera.camera2.adapter

import android.content.Context
import android.graphics.ImageFormat
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraExtensionCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.os.Build
import android.util.Size
import androidx.annotation.RequiresApi
import androidx.camera.camera2.Camera2Config
import androidx.camera.camera2.compat.ExtensionModeConverter
import androidx.camera.core.CameraSelector
import androidx.camera.core.impl.CameraExtensionCapabilities
import androidx.camera.core.impl.CameraExtensionMode
import androidx.camera.core.impl.CameraInfoInternal
import androidx.camera.core.internal.utils.SizeUtil.RESOLUTION_VGA
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.testing.impl.CameraUtil
import androidx.camera.testing.impl.CameraUtil.PreTestCameraIdList
import androidx.camera.testing.impl.WakelockEmptyActivityRule
import androidx.camera.testing.impl.fakes.FakeLifecycleOwner
import androidx.test.core.app.ApplicationProvider
import androidx.test.filters.MediumTest
import androidx.test.filters.SdkSuppress
import com.google.common.truth.Truth.assertThat
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

@MediumTest
@RunWith(Parameterized::class)
@SdkSuppress(minSdkVersion = 33)
class CameraExtensionCapabilitiesDeviceTest(
    @field:CameraSelector.LensFacing @param:CameraSelector.LensFacing private val lensFacing: Int,
    private val mode: Int,
) {
    @get:Rule(order = 0) val wakelockEmptyActivityRule = WakelockEmptyActivityRule()

    @get:Rule(order = 1)
    val useCamera =
        CameraUtil.grantCameraPermissionAndPreTestAndPostTest(
            PreTestCameraIdList(Camera2Config.defaultConfig())
        )

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var cameraProvider: ProcessCameraProvider
    private lateinit var cameraInfo: CameraInfoInternal
    private lateinit var cameraId: String
    private lateinit var cameraExtensionCharacteristics: CameraExtensionCharacteristics
    private val camera2ExtensionMode = ExtensionModeConverter.toCamera2Mode(mode)

    @Before
    fun setUp(): Unit = runBlocking {
        cameraId = CameraUtil.getCameraIdWithLensFacing(lensFacing)!!
        val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        cameraExtensionCharacteristics = cameraManager.getCameraExtensionCharacteristics(cameraId)
        cameraProvider = ProcessCameraProvider.getInstance(context)[10000, TimeUnit.MILLISECONDS]
        withContext(Dispatchers.Main) {
            cameraInfo =
                cameraProvider
                    .bindToLifecycle(
                        FakeLifecycleOwner(),
                        CameraSelector.Builder().requireLensFacing(lensFacing).build(),
                    )
                    .cameraInfo as CameraInfoInternal
        }
    }

    @After
    fun tearDown() {
        if (::cameraProvider.isInitialized) {
            cameraProvider.shutdownAsync()[10000, TimeUnit.MILLISECONDS]
        }
    }

    @Test
    fun isExtensionSupported_returnsCorrectValue() {
        assertThat(cameraInfo.isExtensionSupported(mode))
            .isEqualTo(
                cameraExtensionCharacteristics.supportedExtensions.contains(camera2ExtensionMode)
            )
    }

    @Test
    fun getOutputSizes_returnsCorrectValue() {
        val capabilities = requireSupportedCapabilities()
        assertThat(capabilities.getOutputSizes(SurfaceTexture::class.java))
            .containsExactlyElementsIn(getExpectedSupportedSizes(SurfaceTexture::class.java))
        assertThat(capabilities.getOutputSizes(ImageFormat.YUV_420_888))
            .containsExactlyElementsIn(getExpectedSupportedSizes(ImageFormat.YUV_420_888))
        assertThat(capabilities.getOutputSizes(ImageFormat.JPEG))
            .containsExactlyElementsIn(getExpectedSupportedSizes(ImageFormat.JPEG))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            assertThat(capabilities.getOutputSizes(ImageFormat.JPEG_R))
                .containsExactlyElementsIn(getExpectedSupportedSizes(ImageFormat.JPEG_R))
        }
    }

    private fun getExpectedSupportedSizes(format: Int): Set<Size> =
        try {
            cameraExtensionCharacteristics
                .getExtensionSupportedSizes(camera2ExtensionMode, format)
                .toSet()
        } catch (_: IllegalArgumentException) {
            emptySet()
        }

    private fun getExpectedSupportedSizes(klass: Class<*>): Set<Size> =
        try {
            cameraExtensionCharacteristics
                .getExtensionSupportedSizes(camera2ExtensionMode, klass)
                .toSet()
        } catch (_: IllegalArgumentException) {
            emptySet()
        }

    @SdkSuppress(minSdkVersion = 34)
    @Test
    fun getSupportedPostviewResolutions_returnsCorrectValue() {
        val capabilities = requireSupportedCapabilities()
        val formats =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                intArrayOf(ImageFormat.JPEG, ImageFormat.YUV_420_888, ImageFormat.JPEG_R)
            } else {
                intArrayOf(ImageFormat.JPEG, ImageFormat.YUV_420_888)
            }
        val expected = buildMap {
            for (format in formats) {
                try {
                    val sizes =
                        cameraExtensionCharacteristics
                            .getPostviewSupportedSizes(
                                camera2ExtensionMode,
                                RESOLUTION_VGA,
                                format,
                            )
                            .toSet()
                    if (sizes.isNotEmpty()) {
                        put(format, sizes)
                    }
                } catch (_: IllegalArgumentException) {
                    // Unsupported format for postview on this API/device.
                }
            }
        }
        assertThat(
                capabilities.getSupportedPostviewResolutions(RESOLUTION_VGA).mapValues {
                    it.value.toSet()
                }
            )
            .isEqualTo(expected)
    }

    @SdkSuppress(minSdkVersion = 34)
    @Test
    fun isPostviewSupported_returnsCorrectValue() {
        val capabilities = requireSupportedCapabilities()
        val expected =
            try {
                cameraExtensionCharacteristics.isPostviewAvailable(camera2ExtensionMode)
            } catch (_: IllegalArgumentException) {
                false
            } catch (_: NoSuchMethodError) {
                false
            }
        assertThat(capabilities.isPostviewSupported()).isEqualTo(expected)
    }

    @SdkSuppress(minSdkVersion = 34)
    @Test
    fun isCaptureProcessProgressSupported_returnsCorrectValue() {
        val capabilities = requireSupportedCapabilities()
        val expected =
            try {
                cameraExtensionCharacteristics.isCaptureProcessProgressAvailable(
                    camera2ExtensionMode
                )
            } catch (_: IllegalArgumentException) {
                false
            } catch (_: NoSuchMethodError) {
                false
            }
        assertThat(capabilities.isCaptureProcessProgressSupported()).isEqualTo(expected)
    }

    @SdkSuppress(minSdkVersion = 34)
    @Test
    fun isExtensionStrengthSupported_returnsCorrectValue() {
        val capabilities = requireSupportedCapabilities()
        assertThat(capabilities.isExtensionStrengthSupported())
            .isEqualTo(
                cameraExtensionCharacteristics
                    .getAvailableCaptureRequestKeys(camera2ExtensionMode)
                    .contains(CaptureRequest.EXTENSION_STRENGTH)
            )
    }

    @SdkSuppress(minSdkVersion = 34)
    @Test
    fun isCurrentExtensionModeSupported_returnsCorrectValue() {
        val capabilities = requireSupportedCapabilities()
        assertThat(capabilities.isCurrentExtensionModeSupported())
            .isEqualTo(
                cameraExtensionCharacteristics
                    .getAvailableCaptureResultKeys(camera2ExtensionMode)
                    .contains(CaptureResult.EXTENSION_CURRENT_TYPE)
            )
    }

    @SdkSuppress(minSdkVersion = 35)
    @Test
    fun getExtensionZoomRange_returnsCorrectValue() {
        val capabilities = requireSupportedCapabilities()
        val expectedZoomRange =
            getExtensionCharacteristicSafely(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE)
        assertThat(capabilities.getExtensionZoomRange()).isEqualTo(expectedZoomRange)
    }

    @SdkSuppress(minSdkVersion = 35)
    @Test
    fun getExtensionAvailableStabilizationModes_returnsCorrectValue() {
        val capabilities = requireSupportedCapabilities()
        val expectedModes =
            getExtensionCharacteristicSafely(
                    CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES
                )
                ?.toList()
        assertThat(capabilities.getExtensionAvailableStabilizationModes()?.toList())
            .isEqualTo(expectedModes)
    }

    @RequiresApi(35)
    private fun <T> getExtensionCharacteristicSafely(key: CameraCharacteristics.Key<T>): T? =
        try {
            cameraExtensionCharacteristics.get(camera2ExtensionMode, key)
        } catch (_: IllegalArgumentException) {
            null
        } catch (_: AssertionError) {
            null
        }

    private fun requireSupportedCapabilities(): CameraExtensionCapabilities {
        assumeTrue(cameraInfo.isExtensionSupported(mode))
        return checkNotNull(cameraInfo.getCameraExtensionCapabilities(mode))
    }

    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "lensFacing = {0}, mode = {1}")
        fun data(): Collection<Array<Any>> =
            mutableListOf<Array<Any>>().apply {
                listOf(CameraSelector.LENS_FACING_BACK, CameraSelector.LENS_FACING_FRONT).forEach {
                    lensFacing ->
                    CameraUtil.getCameraIdWithLensFacing(lensFacing)?.let {
                        listOf(
                                CameraExtensionMode.BOKEH,
                                CameraExtensionMode.HDR,
                                CameraExtensionMode.NIGHT,
                                CameraExtensionMode.FACE_RETOUCH,
                                CameraExtensionMode.AUTO,
                            )
                            .forEach { mode -> add(arrayOf(lensFacing, mode)) }
                    }
                }
            }
    }
}
