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

package androidx.camera.camera2.compat.quirk

import android.graphics.ImageFormat
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraMetadata.SCALER_AVAILABLE_STREAM_USE_CASES_DEFAULT
import android.hardware.camera2.CameraMetadata.SCALER_AVAILABLE_STREAM_USE_CASES_PREVIEW
import android.hardware.camera2.CameraMetadata.SCALER_AVAILABLE_STREAM_USE_CASES_STILL_CAPTURE
import android.hardware.camera2.CameraMetadata.SCALER_AVAILABLE_STREAM_USE_CASES_VIDEO_CALL
import android.hardware.camera2.CameraMetadata.SCALER_AVAILABLE_STREAM_USE_CASES_VIDEO_RECORD
import android.os.Build
import android.util.Size
import android.view.Surface
import androidx.camera.camera2.adapter.SurfaceConfigOptions
import androidx.camera.camera2.adapter.ZslControlNoOpImpl
import androidx.camera.camera2.compat.StreamConfigurationMapCompat
import androidx.camera.camera2.compat.workaround.NoOpTemplateParamsOverride
import androidx.camera.camera2.config.CameraConfig
import androidx.camera.camera2.impl.CameraCallbackMap
import androidx.camera.camera2.impl.CameraGraphConfigProvider
import androidx.camera.camera2.impl.ComboRequestListener
import androidx.camera.camera2.pipe.CameraGraph.OperatingMode
import androidx.camera.camera2.pipe.OutputStream
import androidx.camera.camera2.pipe.testing.FakeCameraMetadata
import androidx.camera.common.CameraId
import androidx.camera.core.impl.DeferrableSurface
import androidx.camera.core.impl.ImageFormatConstants.INTERNAL_DEFINED_IMAGE_FORMAT_PRIVATE
import androidx.camera.core.impl.ImmediateSurface
import androidx.camera.core.impl.QuirkSettings
import androidx.camera.core.impl.QuirkSettingsHolder
import androidx.camera.core.impl.SessionConfig
import com.google.common.truth.Truth.assertThat
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.internal.DoNotInstrument
import org.robolectric.shadows.ShadowBuild
import org.robolectric.shadows.StreamConfigurationMapBuilder

@RunWith(RobolectricTestRunner::class)
@DoNotInstrument
@Config(sdk = [Config.TARGET_SDK])
class VideoCall1x1StreamUseCaseQuirkTest {

    private val surfacesToClose = mutableListOf<DeferrableSurface>()
    private val rawSurfaces = mutableListOf<Surface>()
    private val surfaceTextures = mutableListOf<SurfaceTexture>()
    private lateinit var originalQuirkSettings: QuirkSettings

    @Before
    fun setUp() {
        ShadowBuild.reset()
        originalQuirkSettings = QuirkSettingsHolder.instance().get()
        QuirkSettingsHolder.instance().set(QuirkSettings.withAllQuirksDisabled())
        QuirkSettingsHolder.instance().set(originalQuirkSettings)
    }

    @After
    fun tearDown() {
        surfacesToClose.forEach { it.close() }
        surfacesToClose.clear()
        rawSurfaces.forEach { it.release() }
        rawSurfaces.clear()
        surfaceTextures.forEach { it.release() }
        surfaceTextures.clear()
        ShadowBuild.reset()
        QuirkSettingsHolder.instance().set(QuirkSettings.withAllQuirksDisabled())
        QuirkSettingsHolder.instance().set(originalQuirkSettings)
    }

    @Test
    fun isEnabled_onlyOnAffectedPixelFrontCameras() {
        val frontMetadata = createMetadata(CameraCharacteristics.LENS_FACING_FRONT)
        val backMetadata = createMetadata(CameraCharacteristics.LENS_FACING_BACK)
        val affectedDevices =
            listOf("panther", "shiba", "tokay", "caiman", "komodo", "frankel", "mustang", "grizzly")

        ShadowBuild.setBrand("google")
        ShadowBuild.setManufacturer("Google")
        for (device in affectedDevices) {
            ShadowBuild.setDevice(device)
            assertThat(
                    createCameraQuirks(frontMetadata)
                        .contains(VideoCall1x1StreamUseCaseQuirk::class.java)
                )
                .isTrue()
            assertThat(
                    createCameraQuirks(backMetadata)
                        .contains(VideoCall1x1StreamUseCaseQuirk::class.java)
                )
                .isFalse()
        }

        // Case-insensitive brand and device check
        ShadowBuild.setBrand("GOOGLE")
        ShadowBuild.setDevice("TOKAY")
        assertThat(
                createCameraQuirks(frontMetadata)
                    .contains(VideoCall1x1StreamUseCaseQuirk::class.java)
            )
            .isTrue()

        // Empirically verified unaffected Google Pixel devices are not enabled
        for (unaffected in
            listOf(
                "oriole",
                "raven",
                "cheetah",
                "lynx",
                "felix",
                "akita",
                "comet",
                "tegu",
                "rango",
                "stallion",
            )) {
            ShadowBuild.setBrand("google")
            ShadowBuild.setManufacturer("Google")
            ShadowBuild.setDevice(unaffected)
            assertThat(
                    createCameraQuirks(frontMetadata)
                        .contains(VideoCall1x1StreamUseCaseQuirk::class.java)
                )
                .isFalse()
        }

        // Non-Google brand with same device string is not enabled
        ShadowBuild.setBrand("Samsung")
        ShadowBuild.setManufacturer("Samsung")
        ShadowBuild.setDevice("shiba")
        assertThat(
                createCameraQuirks(frontMetadata)
                    .contains(VideoCall1x1StreamUseCaseQuirk::class.java)
            )
            .isFalse()
    }

    @Test
    fun shibaFrontCamera_1080x1080VideoCall_fallsBackAllSessionStreamsToDefaultAndKeepsHint() {
        ShadowBuild.setBrand("google")
        ShadowBuild.setManufacturer("Google")
        ShadowBuild.setDevice("shiba")

        val previewSurface =
            createTestSurface(Size(1080, 1080), INTERNAL_DEFINED_IMAGE_FORMAT_PRIVATE)
        val jpegSurface = createTestSurface(Size(1920, 1080), ImageFormat.JPEG)
        val sessionConfig =
            SessionConfig.Builder().addSurface(previewSurface).addSurface(jpegSurface).build()
        val optionsMap =
            mapOf(
                previewSurface to
                    SurfaceConfigOptions(
                        streamUseCase = SCALER_AVAILABLE_STREAM_USE_CASES_VIDEO_CALL.toLong(),
                        streamUseHint = OutputStream.StreamUseHint.VIDEO_RECORD.value,
                    ),
                jpegSurface to
                    SurfaceConfigOptions(
                        streamUseCase = SCALER_AVAILABLE_STREAM_USE_CASES_STILL_CAPTURE.toLong()
                    ),
            )

        val bundle =
            createConfigProvider(CameraCharacteristics.LENS_FACING_FRONT)
                .create(
                    operatingMode = OperatingMode.NORMAL,
                    sessionConfig = sessionConfig,
                    setOutputType = false,
                    surfaceConfigOptionsMap = optionsMap,
                )

        val outputs = bundle.graphConfig.streams.map { it.outputs.single() }
        assertThat(outputs).hasSize(2)
        // Both streams fall back to null (DEFAULT) together, avoiding mixed DEFAULT/non-DEFAULT
        assertThat(outputs.map { it.streamUseCase }).containsExactly(null, null)
        // StreamUseHint remains intact for surface ordering in NORMAL mode
        assertThat(outputs.first { it.size == Size(1080, 1080) }.streamUseHint)
            .isEqualTo(OutputStream.StreamUseHint.VIDEO_RECORD)

        // In EXTENSION mode, both streamUseCase and streamUseHint remain null
        val extensionBundle =
            createConfigProvider(CameraCharacteristics.LENS_FACING_FRONT)
                .create(
                    operatingMode = OperatingMode.EXTENSION,
                    sessionConfig = sessionConfig,
                    setOutputType = false,
                    camera2ExtensionMode = 1,
                    surfaceConfigOptionsMap = optionsMap,
                )
        val extensionOutputs = extensionBundle.graphConfig.streams.map { it.outputs.single() }
        assertThat(extensionOutputs.map { it.streamUseCase }).containsExactly(null, null)
        assertThat(extensionOutputs.map { it.streamUseHint }).containsExactly(null, null)
    }

    @Test
    fun shibaFrontCamera_non1080x1080OrNonVideoCallOrStill_preservesStreamUseCase() {
        ShadowBuild.setBrand("google")
        ShadowBuild.setManufacturer("Google")
        ShadowBuild.setDevice("shiba")
        val provider = createConfigProvider(CameraCharacteristics.LENS_FACING_FRONT)

        // 16:9 1280x720 with VIDEO_CALL preserves VIDEO_CALL
        val hdSurface = createTestSurface(Size(1280, 720), INTERNAL_DEFINED_IMAGE_FORMAT_PRIVATE)
        val hdBundle =
            provider.create(
                operatingMode = OperatingMode.NORMAL,
                sessionConfig = SessionConfig.Builder().addSurface(hdSurface).build(),
                setOutputType = false,
                surfaceConfigOptionsMap =
                    mapOf(
                        hdSurface to
                            SurfaceConfigOptions(
                                streamUseCase =
                                    SCALER_AVAILABLE_STREAM_USE_CASES_VIDEO_CALL.toLong()
                            )
                    ),
            )
        assertThat(hdBundle.graphConfig.streams.single().outputs.single().streamUseCase)
            .isEqualTo(
                OutputStream.StreamUseCase(SCALER_AVAILABLE_STREAM_USE_CASES_VIDEO_CALL.toLong())
            )

        // 1080x1080 PRIVATE with PREVIEW stream use case preserves PREVIEW
        val squarePreviewSurface =
            createTestSurface(Size(1080, 1080), INTERNAL_DEFINED_IMAGE_FORMAT_PRIVATE)
        val squarePreviewBundle =
            provider.create(
                operatingMode = OperatingMode.NORMAL,
                sessionConfig = SessionConfig.Builder().addSurface(squarePreviewSurface).build(),
                setOutputType = false,
                surfaceConfigOptionsMap =
                    mapOf(
                        squarePreviewSurface to
                            SurfaceConfigOptions(
                                streamUseCase = SCALER_AVAILABLE_STREAM_USE_CASES_PREVIEW.toLong()
                            )
                    ),
            )
        assertThat(squarePreviewBundle.graphConfig.streams.single().outputs.single().streamUseCase)
            .isEqualTo(
                OutputStream.StreamUseCase(SCALER_AVAILABLE_STREAM_USE_CASES_PREVIEW.toLong())
            )

        // 1080x1080 JPEG with VIDEO_CALL preserves stream use case
        val squareJpegSurface = createTestSurface(Size(1080, 1080), ImageFormat.JPEG)
        val squareJpegBundle =
            provider.create(
                operatingMode = OperatingMode.NORMAL,
                sessionConfig = SessionConfig.Builder().addSurface(squareJpegSurface).build(),
                setOutputType = false,
                surfaceConfigOptionsMap =
                    mapOf(
                        squareJpegSurface to
                            SurfaceConfigOptions(
                                streamUseCase =
                                    SCALER_AVAILABLE_STREAM_USE_CASES_VIDEO_CALL.toLong()
                            )
                    ),
            )
        assertThat(squareJpegBundle.graphConfig.streams.single().outputs.single().streamUseCase)
            .isEqualTo(
                OutputStream.StreamUseCase(SCALER_AVAILABLE_STREAM_USE_CASES_VIDEO_CALL.toLong())
            )
    }

    @Test
    fun withQuirksForceEnabled_onUnaffectedDevice_safelyFallsBackOnly1080x1080VideoCall() {
        ShadowBuild.setBrand("Samsung")
        ShadowBuild.setManufacturer("Samsung")
        ShadowBuild.setDevice("e1s")
        QuirkSettingsHolder.instance()
            .set(
                QuirkSettings.withQuirksForceEnabled(
                    setOf(VideoCall1x1StreamUseCaseQuirk::class.java)
                )
            )

        val provider = createConfigProvider(CameraCharacteristics.LENS_FACING_BACK)
        val yuvSquareSurface = createTestSurface(Size(1080, 1080), ImageFormat.YUV_420_888)
        val fallbackBundle =
            provider.create(
                operatingMode = OperatingMode.NORMAL,
                sessionConfig = SessionConfig.Builder().addSurface(yuvSquareSurface).build(),
                setOutputType = false,
                surfaceConfigOptionsMap =
                    mapOf(
                        yuvSquareSurface to
                            SurfaceConfigOptions(
                                streamUseCase =
                                    SCALER_AVAILABLE_STREAM_USE_CASES_VIDEO_CALL.toLong()
                            )
                    ),
            )
        assertThat(fallbackBundle.graphConfig.streams.single().outputs.single().streamUseCase)
            .isNull()

        val hdSurface = createTestSurface(Size(1280, 720), INTERNAL_DEFINED_IMAGE_FORMAT_PRIVATE)
        val preservedBundle =
            provider.create(
                operatingMode = OperatingMode.NORMAL,
                sessionConfig = SessionConfig.Builder().addSurface(hdSurface).build(),
                setOutputType = false,
                surfaceConfigOptionsMap =
                    mapOf(
                        hdSurface to
                            SurfaceConfigOptions(
                                streamUseCase =
                                    SCALER_AVAILABLE_STREAM_USE_CASES_VIDEO_CALL.toLong()
                            )
                    ),
            )
        assertThat(preservedBundle.graphConfig.streams.single().outputs.single().streamUseCase)
            .isEqualTo(
                OutputStream.StreamUseCase(SCALER_AVAILABLE_STREAM_USE_CASES_VIDEO_CALL.toLong())
            )
    }

    private fun createTestSurface(size: Size, format: Int): DeferrableSurface {
        val texture = SurfaceTexture(0).also { surfaceTextures.add(it) }
        val surface = Surface(texture).also { rawSurfaces.add(it) }
        return ImmediateSurface(surface, size, format).also { surfacesToClose.add(it) }
    }

    private fun createMetadata(lensFacing: Int): FakeCameraMetadata {
        val characteristics =
            mutableMapOf<CameraCharacteristics.Key<*>, Any>(
                CameraCharacteristics.LENS_FACING to lensFacing
            )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            characteristics[CameraCharacteristics.SCALER_AVAILABLE_STREAM_USE_CASES] =
                longArrayOf(
                    SCALER_AVAILABLE_STREAM_USE_CASES_DEFAULT.toLong(),
                    SCALER_AVAILABLE_STREAM_USE_CASES_PREVIEW.toLong(),
                    SCALER_AVAILABLE_STREAM_USE_CASES_STILL_CAPTURE.toLong(),
                    SCALER_AVAILABLE_STREAM_USE_CASES_VIDEO_RECORD.toLong(),
                    SCALER_AVAILABLE_STREAM_USE_CASES_VIDEO_CALL.toLong(),
                )
        }
        return FakeCameraMetadata(cameraId = CameraId("1"), characteristics = characteristics)
    }

    private fun createCameraQuirks(metadata: FakeCameraMetadata) =
        CameraQuirks(
                metadata,
                StreamConfigurationMapCompat(
                    StreamConfigurationMapBuilder.newBuilder().build(),
                    metadata,
                ),
            )
            .quirks

    private fun createConfigProvider(lensFacing: Int): CameraGraphConfigProvider {
        val metadata = createMetadata(lensFacing)
        val streamMap =
            StreamConfigurationMapCompat(
                StreamConfigurationMapBuilder.newBuilder().build(),
                metadata,
            )
        return CameraGraphConfigProvider(
            callbackMap = CameraCallbackMap(),
            requestListener = ComboRequestListener(),
            cameraConfig = CameraConfig(CameraId("1")),
            cameraQuirks = CameraQuirks(metadata, streamMap),
            zslControl = ZslControlNoOpImpl(),
            templateParamsOverride = NoOpTemplateParamsOverride,
            cameraMetadata = metadata,
        )
    }
}
