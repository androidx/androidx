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

package androidx.camera.integration.core

import android.os.Looper
import androidx.camera.core.ColorSpace
import androidx.camera.core.CompositionSettings
import androidx.camera.core.DynamicRange
import androidx.camera.core.Preview
import androidx.camera.core.SessionConfig
import androidx.camera.core.impl.AdapterCameraInfo
import androidx.camera.core.impl.CameraConfigs
import androidx.camera.core.internal.CameraUseCaseAdapter
import androidx.camera.core.internal.StreamSpecsCalculatorImpl
import androidx.camera.testing.fakes.FakeCamera
import androidx.camera.testing.fakes.FakeCameraInfoInternal
import androidx.camera.testing.impl.fakes.FakeCameraCoordinator
import androidx.camera.testing.impl.fakes.FakeCameraDeviceSurfaceManager
import androidx.camera.testing.impl.fakes.FakeUseCaseConfigFactory
import androidx.camera.video.Recorder
import androidx.camera.video.VideoCapture
import com.google.common.truth.Truth.assertThat
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.internal.DoNotInstrument

/** Cross-module Robolectric integration tests for Display P3 [ColorSpace] co-binding rules. */
@RunWith(RobolectricTestRunner::class)
@DoNotInstrument
@Config(sdk = [Config.TARGET_SDK])
class DisplayP3IntegrationRobolectricTest {

    private lateinit var adapter: CameraUseCaseAdapter

    @Before
    fun setUp() {
        val cameraInfo =
            FakeCameraInfoInternal("0").apply {
                setSupportedDynamicRanges(setOf(DynamicRange.SDR, DynamicRange.HLG_10_BIT))
                setSupportedColorSpaces(
                    DynamicRange.SDR,
                    setOf(ColorSpace.SRGB, ColorSpace.DISPLAY_P3),
                )
                setSupportedColorSpaces(DynamicRange.HLG_10_BIT, setOf(ColorSpace.BT2020_HLG))
            }
        val fakeCamera = FakeCamera("0", null, cameraInfo)
        val configFactory = FakeUseCaseConfigFactory()
        val streamSpecsCalculator =
            StreamSpecsCalculatorImpl(configFactory, FakeCameraDeviceSurfaceManager())
        adapter =
            CameraUseCaseAdapter(
                fakeCamera,
                null,
                AdapterCameraInfo(cameraInfo, CameraConfigs.defaultConfig()),
                null,
                CompositionSettings.DEFAULT,
                CompositionSettings.DEFAULT,
                FakeCameraCoordinator(),
                streamSpecsCalculator,
                configFactory,
            )
    }

    @After
    fun tearDown() {
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun sessionConfigWithVideoCapture_buildsCleanlyThenFailsOnBind() {
        val preview = Preview.Builder().build()
        val videoCapture = VideoCapture.withOutput(Recorder.Builder().build())

        val sessionConfig =
            SessionConfig.Builder(listOf(preview, videoCapture))
                .setColorSpace(ColorSpace.DISPLAY_P3)
                .build()
        assertThat(sessionConfig.colorSpace).isEqualTo(ColorSpace.DISPLAY_P3)

        adapter.colorSpace = sessionConfig.colorSpace
        val exception =
            assertThrows(CameraUseCaseAdapter.CameraException::class.java) {
                adapter.addUseCases(sessionConfig.useCases)
            }
        assertThat(exception.cause?.message)
            .contains("VideoCapture does not support explicit session color space")
    }
}
