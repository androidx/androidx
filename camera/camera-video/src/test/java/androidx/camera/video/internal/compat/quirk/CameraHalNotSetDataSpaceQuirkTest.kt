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

package androidx.camera.video.internal.compat.quirk

import android.util.Size
import androidx.camera.core.impl.QuirkSettings
import androidx.camera.video.internal.encoder.VideoEncoderDataSpace.ENCODER_DATA_SPACE_BT709
import androidx.camera.video.internal.encoder.VideoEncoderDataSpace.ENCODER_DATA_SPACE_UNSPECIFIED
import com.google.common.truth.Truth.assertThat
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.internal.DoNotInstrument
import org.robolectric.shadows.ShadowBuild

@RunWith(RobolectricTestRunner::class)
@DoNotInstrument
@Config(sdk = [Config.TARGET_SDK])
class CameraHalNotSetDataSpaceQuirkTest {

    @After
    fun tearDown() {
        ShadowBuild.reset()
    }

    @Test
    fun load_matchesAffectedDevicesOnly() {
        val cases =
            listOf(
                Triple("motorola", "motorola", "motorola edge 30") to true,
                Triple("Motorola", "Motorola", "Motorola Edge 30") to true,
                Triple("xiaomi", "Xiaomi", "Redmi Note 8") to true,
                Triple("Redmi", "Xiaomi", "Redmi Note 8") to true,
                Triple("xiaomi", "xiaomi", "redmi note 8") to true,
                Triple("Redmi", "Xiaomi", "M2101K7AG") to true,
                Triple("xiaomi", "Xiaomi", "m2101k7ag") to true,
                Triple("POCO", "Xiaomi", "M2102J20SG") to true,
                Triple("poco", "xiaomi", "m2102j20sg") to true,
                Triple("xiaomi", "Xiaomi", "Redmi Note 8 Pro") to false,
                Triple("unknown", "unknown", "M2101K7AG") to false,
                Triple("unknown", "unknown", "M2102J20SG") to false,
                Triple("motorola", "motorola", "motorola razr plus 2024") to false,
                Triple("google", "Google", "Pixel 9") to false,
                Triple("unknown", "unknown", "Redmi Note 8") to false,
                Triple("unknown", "unknown", "motorola edge 30") to false,
            )

        for ((device, expectedEnabled) in cases) {
            ShadowBuild.reset()
            ShadowBuild.setBrand(device.first)
            ShadowBuild.setManufacturer(device.second)
            ShadowBuild.setModel(device.third)

            assertThat(CameraHalNotSetDataSpaceQuirk.load()).isEqualTo(expectedEnabled)
            assertThat(DeviceQuirks.get(CameraHalNotSetDataSpaceQuirk::class.java) != null)
                .isEqualTo(expectedEnabled)
        }
    }

    @Test
    fun getSuggestedDataSpace_returnsBt709OnlyAtUhdThreshold() {
        val uhdSizes =
            listOf(
                Size(3840, 2160),
                Size(2160, 3840),
                Size(3840, 1634),
                Size(4096, 2160),
                Size(2560, 2452),
            )
        for (size in uhdSizes) {
            assertThat(CameraHalNotSetDataSpaceQuirk.getSuggestedDataSpace(size))
                .isEqualTo(ENCODER_DATA_SPACE_BT709)
        }

        val nonUhdSizes =
            listOf(
                Size(3839, 1634),
                Size(2560, 1440),
                Size(1920, 1080),
                Size(1280, 720),
                Size(720, 480),
                Size(0, 0),
                Size(-3840, -2160),
            )
        for (size in nonUhdSizes) {
            assertThat(CameraHalNotSetDataSpaceQuirk.getSuggestedDataSpace(size))
                .isEqualTo(ENCODER_DATA_SPACE_UNSPECIFIED)
        }
    }

    @Test
    fun quirkSettings_canForceEnableAndForceDisableIndependently() {
        ShadowBuild.setBrand("google")
        ShadowBuild.setManufacturer("Google")
        ShadowBuild.setModel("Pixel 9")

        val forceEnabled =
            DeviceQuirksLoader.loadQuirks(
                QuirkSettings.Builder()
                    .forceEnableQuirks(setOf(CameraHalNotSetDataSpaceQuirk::class.java))
                    .build()
            )
        val enabledQuirk =
            requireNotNull(
                forceEnabled.filterIsInstance<CameraHalNotSetDataSpaceQuirk>().singleOrNull()
            )
        assertThat(enabledQuirk.getSuggestedDataSpace(Size(3840, 2160)))
            .isEqualTo(ENCODER_DATA_SPACE_BT709)

        ShadowBuild.reset()
        ShadowBuild.setBrand("motorola")
        ShadowBuild.setManufacturer("motorola")
        ShadowBuild.setModel("motorola edge 30")

        val forceDisabled =
            DeviceQuirksLoader.loadQuirks(
                QuirkSettings.Builder()
                    .forceDisableQuirks(setOf(CameraHalNotSetDataSpaceQuirk::class.java))
                    .build()
            )
        assertThat(forceDisabled.filterIsInstance<CameraHalNotSetDataSpaceQuirk>()).isEmpty()
        assertThat(forceDisabled.filterIsInstance<MediaCodecDefaultDataSpaceQuirk>()).hasSize(1)
    }
}
