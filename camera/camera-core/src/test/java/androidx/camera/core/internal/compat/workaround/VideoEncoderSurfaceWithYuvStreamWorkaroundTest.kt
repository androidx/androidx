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

package androidx.camera.core.internal.compat.workaround

import android.util.Size
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.Preview
import androidx.camera.core.UseCase
import androidx.camera.core.impl.SessionConfig
import androidx.camera.core.impl.StreamSpec
import androidx.camera.core.impl.UseCaseConfigFactory.CaptureType
import androidx.camera.core.internal.compat.quirk.DeviceQuirks
import androidx.camera.core.internal.compat.quirk.VideoEncoderSurfaceWithYuvStreamFailureQuirk
import androidx.camera.testing.impl.fakes.FakeUseCaseConfig
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.internal.DoNotInstrument
import org.robolectric.shadows.ShadowBuild

@RunWith(RobolectricTestRunner::class)
@DoNotInstrument
@Config(sdk = [Config.TARGET_SDK])
class VideoEncoderSurfaceWithYuvStreamWorkaroundTest {

    private val preview = Preview.Builder().build()
    private val imageAnalysis = ImageAnalysis.Builder().build()
    private val imageCapture = ImageCapture.Builder().build()
    private val video = videoCapture()

    @Test
    fun quirkLoaded_onHonor90() {
        setDevice(brand = "HONOR", manufacturer = "HONOR", device = "HNREA", model = "REA-NX9")

        assertThat(isQuirkLoaded()).isTrue()
    }

    @Test
    fun quirkLoaded_onRedmiNote12() {
        setDevice(brand = "Redmi", manufacturer = "Xiaomi", device = "tapas", model = "23028RA60L")

        assertThat(isQuirkLoaded()).isTrue()
    }

    @Test
    fun quirkLoaded_onRedmiNote13() {
        setDevice(
            brand = "Redmi",
            manufacturer = "Xiaomi",
            device = "sapphire",
            model = "23129RA5FL",
        )

        assertThat(isQuirkLoaded()).isTrue()
    }

    @Test
    fun quirkLoaded_onSamsungA05s() {
        setDevice(brand = "samsung", manufacturer = "samsung", device = "a05s", model = "SM-A057F")

        assertThat(isQuirkLoaded()).isTrue()
    }

    @Test
    fun quirkLoaded_onSamsungJ6() {
        setDevice(brand = "samsung", manufacturer = "samsung", device = "j6lte", model = "SM-J600G")

        assertThat(isQuirkLoaded()).isTrue()
    }

    @Test
    fun quirkLoaded_onSamsungJ7Neo() {
        setDevice(
            brand = "samsung",
            manufacturer = "samsung",
            device = "j7velte",
            model = "SM-J701F",
        )

        assertThat(isQuirkLoaded()).isTrue()
    }

    @Test
    fun quirkLoaded_onSamsungJ7Prime() {
        setDevice(
            brand = "samsung",
            manufacturer = "samsung",
            device = "on7xelte",
            model = "SM-G610F",
        )

        assertThat(isQuirkLoaded()).isTrue()
    }

    @Test
    fun quirkNotLoaded_onOtherHonorModel() {
        setDevice(brand = "HONOR", manufacturer = "HONOR", device = "HNREA", model = "REA-AN00")

        assertThat(isQuirkLoaded()).isFalse()
    }

    @Test
    fun quirkNotLoaded_onSamsungF14WithSameDeviceName() {
        setDevice(brand = "samsung", manufacturer = "samsung", device = "a05s", model = "SM-E145F")

        assertThat(isQuirkLoaded()).isFalse()
    }

    @Test
    fun quirkNotLoaded_onOtherBrandWithSameDeviceName() {
        listOf("tapas", "sapphire", "a05s", "j6lte", "j7velte", "on7xelte").forEach { device ->
            setDevice(brand = "other", manufacturer = "other", device = device, model = "SM-A057F")

            assertThat(isQuirkLoaded()).isFalse()
        }
        setDevice(brand = "other", manufacturer = "other", device = "HNREA", model = "REA-NX9")
        assertThat(isQuirkLoaded()).isFalse()
    }

    @Test
    fun quirkNotLoaded_onOtherDevice() {
        setDevice(brand = "samsung", manufacturer = "samsung", device = "other", model = "other")

        assertThat(isQuirkLoaded()).isFalse()
    }

    @Test
    fun forceSurfaceProcessing_videoWithImageAnalysis() {
        setAffectedDevice()

        assertThat(
                shouldForceEnableSurfaceProcessing(
                    video,
                    imageAnalysis to streamSpec(),
                    video to streamSpec(),
                )
            )
            .isTrue()
    }

    @Test
    fun notForceSurfaceProcessing_videoWithPreviewAndImageAnalysis() {
        setAffectedDevice()

        assertThat(
                shouldForceEnableSurfaceProcessing(
                    video,
                    preview to streamSpec(),
                    imageAnalysis to streamSpec(),
                    video to streamSpec(),
                )
            )
            .isFalse()
    }

    @Test
    fun notForceSurfaceProcessing_videoWithoutImageAnalysis() {
        setAffectedDevice()

        assertThat(
                shouldForceEnableSurfaceProcessing(
                    video,
                    preview to streamSpec(),
                    imageCapture to streamSpec(),
                    video to streamSpec(),
                )
            )
            .isFalse()
    }

    @Test
    fun notForceSurfaceProcessing_nonVideoUseCase() {
        setAffectedDevice()

        assertThat(
                shouldForceEnableSurfaceProcessing(
                    preview,
                    preview to streamSpec(),
                    imageAnalysis to streamSpec(),
                )
            )
            .isFalse()
    }

    @Test
    fun notForceSurfaceProcessing_videoNotBound() {
        setAffectedDevice()

        assertThat(shouldForceEnableSurfaceProcessing(video, imageAnalysis to streamSpec()))
            .isFalse()
    }

    @Test
    fun notForceSurfaceProcessing_highSpeedSession() {
        setAffectedDevice()
        val highSpeedStreamSpec =
            StreamSpec.builder(SIZE).setSessionType(SessionConfig.SESSION_TYPE_HIGH_SPEED).build()

        assertThat(
                shouldForceEnableSurfaceProcessing(
                    video,
                    imageAnalysis to streamSpec(),
                    video to highSpeedStreamSpec,
                )
            )
            .isFalse()
    }

    @Test
    fun notForceSurfaceProcessing_onOtherDevice() {
        setDevice(brand = "samsung", manufacturer = "samsung", device = "other", model = "other")

        assertThat(
                shouldForceEnableSurfaceProcessing(
                    video,
                    imageAnalysis to streamSpec(),
                    video to streamSpec(),
                )
            )
            .isFalse()
    }

    private fun setAffectedDevice() =
        setDevice(brand = "Redmi", manufacturer = "Xiaomi", device = "tapas", model = "23028RA60L")

    private fun setDevice(brand: String, manufacturer: String, device: String, model: String) {
        ShadowBuild.setBrand(brand)
        ShadowBuild.setManufacturer(manufacturer)
        ShadowBuild.setDevice(device)
        ShadowBuild.setModel(model)
    }

    private fun isQuirkLoaded() =
        DeviceQuirks.get(VideoEncoderSurfaceWithYuvStreamFailureQuirk::class.java) != null

    private fun shouldForceEnableSurfaceProcessing(
        useCase: UseCase,
        vararg streamSpecs: Pair<UseCase, StreamSpec>,
    ): Boolean =
        VideoEncoderSurfaceWithYuvStreamWorkaround.shouldForceEnableSurfaceProcessing(
            useCase,
            streamSpecs.toMap(),
        )

    private fun videoCapture(): UseCase =
        FakeUseCaseConfig.Builder().setCaptureType(CaptureType.VIDEO_CAPTURE).build()

    private fun streamSpec(): StreamSpec = StreamSpec.builder(SIZE).build()

    private companion object {
        val SIZE = Size(1920, 1080)
    }
}
