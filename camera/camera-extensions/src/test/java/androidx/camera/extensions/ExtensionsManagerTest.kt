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

package androidx.camera.extensions

import android.content.Context
import android.graphics.ImageFormat
import android.util.Range
import android.util.Size
import androidx.camera.core.CameraInfo
import androidx.camera.core.CameraProvider
import androidx.camera.core.CameraSelector
import androidx.camera.core.impl.CameraExtensionMode
import androidx.camera.core.impl.QuirkSettings
import androidx.camera.core.impl.QuirkSettingsHolder
import androidx.camera.core.internal.utils.SizeUtil
import androidx.camera.testing.fakes.FakeCameraInfoInternal
import androidx.camera.testing.impl.fakes.FakeCameraExtensionCapabilities
import androidx.camera.testing.impl.fakes.FakeCameraExtensionCapabilities.CaptureConfig
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.internal.DoNotInstrument
import org.robolectric.shadows.ShadowBuild

@RunWith(RobolectricTestRunner::class)
@DoNotInstrument
@Config(minSdk = 33)
class ExtensionsManagerTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var extensionsManager: ExtensionsManager

    @After
    fun tearDown() {
        ShadowBuild.reset()
        reloadDeviceQuirks()
        if (::extensionsManager.isInitialized) {
            extensionsManager.shutdown()[10000, TimeUnit.MILLISECONDS]
        }
    }

    @Test
    fun getEstimatedCaptureLatencyRangeMillis_returnsValueFromCapabilities() = runBlocking {
        val extensionMode = ExtensionMode.BOKEH
        val latencyRange = Range(100L, 500L)
        val captureSize = Size(1920, 1080)

        val capabilities =
            FakeCameraExtensionCapabilities(
                estimatedCaptureLatencyRangeMillis =
                    mapOf(CaptureConfig(captureSize, ImageFormat.JPEG) to latencyRange),
                outputSizesFormat = mapOf(ImageFormat.JPEG to setOf(captureSize)),
            )

        val cameraInfo =
            FakeCameraInfoInternal("0").apply {
                setSupportedExtensions(setOf(CameraExtensionMode.BOKEH))
                setCameraExtensionCapabilities(CameraExtensionMode.BOKEH, capabilities)
            }

        extensionsManager =
            ExtensionsManager.getInstance(context, createFakeCameraProvider(cameraInfo))
        val baseCameraSelector =
            CameraSelector.Builder().requireLensFacing(cameraInfo.lensFacing).build()

        assertThat(
                extensionsManager.getEstimatedCaptureLatencyRange(baseCameraSelector, extensionMode)
            )
            .isEqualTo(latencyRange)
    }

    @Test
    fun getEstimatedCaptureLatencyRangeMillis_selectsLargestJpegSizeFromCapabilities() =
        runBlocking {
            val extensionMode = ExtensionMode.BOKEH
            val latencyRange = Range(100L, 500L)
            val smallSize = Size(640, 480)
            val largeSize = Size(1920, 1080)

            val capabilities =
                FakeCameraExtensionCapabilities(
                    estimatedCaptureLatencyRangeMillis =
                        mapOf(CaptureConfig(largeSize, ImageFormat.JPEG) to latencyRange),
                    outputSizesFormat = mapOf(ImageFormat.JPEG to setOf(largeSize, smallSize)),
                )

            val cameraInfo =
                FakeCameraInfoInternal("0").apply {
                    setSupportedExtensions(setOf(CameraExtensionMode.BOKEH))
                    setCameraExtensionCapabilities(CameraExtensionMode.BOKEH, capabilities)
                }

            extensionsManager =
                ExtensionsManager.getInstance(context, createFakeCameraProvider(cameraInfo))
            val baseCameraSelector =
                CameraSelector.Builder().requireLensFacing(cameraInfo.lensFacing).build()

            assertThat(
                    extensionsManager.getEstimatedCaptureLatencyRange(
                        baseCameraSelector,
                        extensionMode,
                    )
                )
                .isEqualTo(latencyRange)
        }

    @Test
    fun getEstimatedCaptureLatencyRange_emptyJpegSizes_fallsBackToResolutionZero() = runBlocking {
        val extensionMode = ExtensionMode.BOKEH
        val latencyRange = Range(50L, 200L)
        val capabilities =
            FakeCameraExtensionCapabilities(
                estimatedCaptureLatencyRangeMillis =
                    mapOf(
                        CaptureConfig(SizeUtil.RESOLUTION_ZERO, ImageFormat.JPEG) to latencyRange
                    ),
                outputSizesFormat = emptyMap(),
            )
        val cameraInfo =
            FakeCameraInfoInternal("0").apply {
                setSupportedExtensions(setOf(CameraExtensionMode.BOKEH))
                setCameraExtensionCapabilities(CameraExtensionMode.BOKEH, capabilities)
            }

        extensionsManager =
            ExtensionsManager.getInstance(context, createFakeCameraProvider(cameraInfo))
        val baseCameraSelector =
            CameraSelector.Builder().requireLensFacing(cameraInfo.lensFacing).build()

        assertThat(
                extensionsManager.getEstimatedCaptureLatencyRange(baseCameraSelector, extensionMode)
            )
            .isEqualTo(latencyRange)
    }

    @Test
    fun getEstimatedCaptureLatencyRange_noneMode_returnsNull() = runBlocking {
        val cameraInfo =
            FakeCameraInfoInternal("0").apply {
                setSupportedExtensions(setOf(CameraExtensionMode.BOKEH))
                setCameraExtensionCapabilities(
                    CameraExtensionMode.BOKEH,
                    FakeCameraExtensionCapabilities(),
                )
            }
        extensionsManager =
            ExtensionsManager.getInstance(context, createFakeCameraProvider(cameraInfo))
        val baseCameraSelector =
            CameraSelector.Builder().requireLensFacing(cameraInfo.lensFacing).build()

        assertThat(
                extensionsManager.getEstimatedCaptureLatencyRange(
                    baseCameraSelector,
                    ExtensionMode.NONE,
                )
            )
            .isNull()
    }

    @Suppress("DEPRECATION")
    @Test
    fun getExtensionEnabledCameraSelector_noneReturnsOriginalSelector() = runBlocking {
        val cameraInfo =
            FakeCameraInfoInternal("0").apply {
                setSupportedExtensions(setOf(CameraExtensionMode.BOKEH))
            }
        extensionsManager =
            ExtensionsManager.getInstance(context, createFakeCameraProvider(cameraInfo))
        val baseSelector = CameraSelector.DEFAULT_BACK_CAMERA

        assertThat(
                extensionsManager.getExtensionEnabledCameraSelector(
                    baseSelector,
                    ExtensionMode.NONE,
                )
            )
            .isSameInstanceAs(baseSelector)
    }

    @Suppress("DEPRECATION")
    @Test
    fun getExtensionEnabledCameraSelector_throwsWhenAlreadyAppliedOrUnsupported(): Unit =
        runBlocking {
            val cameraInfo =
                FakeCameraInfoInternal("0").apply {
                    setSupportedExtensions(setOf(CameraExtensionMode.BOKEH))
                }
            extensionsManager =
                ExtensionsManager.getInstance(context, createFakeCameraProvider(cameraInfo))
            val bokehSelector =
                extensionsManager.getExtensionEnabledCameraSelector(
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    ExtensionMode.BOKEH,
                )

            assertThat(bokehSelector.cameraFilterSet)
                .contains(ExtensionCameraFilter(ExtensionMode.BOKEH))

            assertThrows(IllegalArgumentException::class.java) {
                extensionsManager.getExtensionEnabledCameraSelector(
                    bokehSelector,
                    ExtensionMode.BOKEH,
                )
            }
            assertThrows(IllegalArgumentException::class.java) {
                extensionsManager.getExtensionEnabledCameraSelector(
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    ExtensionMode.HDR,
                )
            }
        }

    @Test
    fun isImageAnalysisSupported_returnsTrueForNoneAndFalseForEnabledModes() = runBlocking {
        val cameraInfo =
            FakeCameraInfoInternal("0").apply {
                setSupportedExtensions(setOf(CameraExtensionMode.BOKEH))
            }
        extensionsManager =
            ExtensionsManager.getInstance(context, createFakeCameraProvider(cameraInfo))

        assertThat(
                extensionsManager.isImageAnalysisSupported(
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    ExtensionMode.NONE,
                )
            )
            .isTrue()
        assertThat(
                extensionsManager.isImageAnalysisSupported(
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    ExtensionMode.BOKEH,
                )
            )
            .isFalse()
    }

    @Test
    fun extensionModeConstants_matchCameraExtensionMode() {
        assertThat(ExtensionMode.NONE).isEqualTo(CameraExtensionMode.NONE)
        assertThat(ExtensionMode.BOKEH).isEqualTo(CameraExtensionMode.BOKEH)
        assertThat(ExtensionMode.HDR).isEqualTo(CameraExtensionMode.HDR)
        assertThat(ExtensionMode.NIGHT).isEqualTo(CameraExtensionMode.NIGHT)
        assertThat(ExtensionMode.FACE_RETOUCH).isEqualTo(CameraExtensionMode.FACE_RETOUCH)
        assertThat(ExtensionMode.AUTO).isEqualTo(CameraExtensionMode.AUTO)
    }

    @Test
    fun isExtensionAvailable_returnsFalseWhenDisabledByQuirk() = runBlocking {
        ShadowBuild.setBrand("Samsung")
        ShadowBuild.setModel("SM-A528B")
        reloadDeviceQuirks()
        val cameraInfo =
            FakeCameraInfoInternal("0").apply {
                setSupportedExtensions(setOf(CameraExtensionMode.BOKEH, CameraExtensionMode.AUTO))
            }
        extensionsManager =
            ExtensionsManager.getInstance(context, createFakeCameraProvider(cameraInfo))

        assertThat(
                extensionsManager.isExtensionAvailable(
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    ExtensionMode.BOKEH,
                )
            )
            .isFalse()
        assertThat(
                extensionsManager.isExtensionAvailable(
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    ExtensionMode.AUTO,
                )
            )
            .isTrue()
    }

    private fun reloadDeviceQuirks() {
        QuirkSettingsHolder.instance().set(QuirkSettings.withAllQuirksDisabled())
        QuirkSettingsHolder.instance().set(QuirkSettings.withDefaultBehavior())
    }

    private fun createFakeCameraProvider(cameraInfo: CameraInfo) =
        object : CameraProvider {
            override val availableCameraInfos: List<CameraInfo>
                get() = listOf(cameraInfo)

            override val availableConcurrentCameraInfos: List<List<CameraInfo>>
                get() = emptyList()

            override val isConcurrentCameraModeOn: Boolean = false

            override fun hasCamera(cameraSelector: CameraSelector): Boolean = true

            override fun getCameraInfo(cameraSelector: CameraSelector): CameraInfo = cameraInfo
        }
}
