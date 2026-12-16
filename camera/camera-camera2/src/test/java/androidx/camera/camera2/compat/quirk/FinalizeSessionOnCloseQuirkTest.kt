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

import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL
import android.hardware.camera2.CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY
import android.hardware.camera2.CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED
import androidx.camera.camera2.adapter.ZslControlNoOpImpl
import androidx.camera.camera2.compat.StreamConfigurationMapCompat
import androidx.camera.camera2.compat.workaround.NoOpTemplateParamsOverride
import androidx.camera.camera2.config.CameraConfig
import androidx.camera.camera2.impl.CameraCallbackMap
import androidx.camera.camera2.impl.CameraGraphConfigProvider
import androidx.camera.camera2.impl.ComboRequestListener
import androidx.camera.camera2.pipe.CameraGraph.Flags.FinalizeSessionOnCloseBehavior
import androidx.camera.camera2.pipe.CameraGraph.OperatingMode
import androidx.camera.camera2.pipe.CameraMetadata
import androidx.camera.camera2.pipe.testing.FakeCameraMetadata
import androidx.camera.camera2.pipe.testing.HighEndDeviceTemplate
import androidx.camera.common.CameraId
import androidx.camera.core.impl.QuirkSettings
import androidx.camera.core.impl.QuirkSettingsHolder
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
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
class FinalizeSessionOnCloseQuirkTest {
    private data class DeviceCase(
        val manufacturer: String,
        val brand: String,
        val model: String,
        val hardwareLevel: Int,
        val expectedEnabled: Boolean,
    )

    @Before
    fun setUp() {
        resetState()
    }

    @After
    fun tearDown() {
        resetState()
    }

    @Test
    fun defaultSettings_matchesExpectedQuirkAndGraphBehavior() {
        val cases =
            listOf(
                DeviceCase("OPPO", "OPPO", "CPH1803", INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY, false),
                DeviceCase("oppo", "oppo", "cph1931", INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY, false),
                DeviceCase("OPPO", "OPPO", "CPH2437", INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED, true),
                DeviceCase(
                    "OnePlus",
                    "OnePlus",
                    "CPH2449",
                    INFO_SUPPORTED_HARDWARE_LEVEL_FULL,
                    true,
                ),
                DeviceCase("OPPO", "OnePlus", "CPH2449", INFO_SUPPORTED_HARDWARE_LEVEL_FULL, true),
                DeviceCase(
                    "Unknown",
                    "realme",
                    "CPH2387",
                    INFO_SUPPORTED_HARDWARE_LEVEL_FULL,
                    true,
                ),
                DeviceCase(
                    "realme",
                    "Unknown",
                    "CPH2387",
                    INFO_SUPPORTED_HARDWARE_LEVEL_FULL,
                    true,
                ),
                DeviceCase(
                    "Unknown",
                    "Unknown",
                    "CPH2525",
                    INFO_SUPPORTED_HARDWARE_LEVEL_FULL,
                    false,
                ),
                DeviceCase("OPPO", "OPPO", "PHT110", INFO_SUPPORTED_HARDWARE_LEVEL_FULL, false),
                DeviceCase(
                    "Google",
                    "google",
                    "Pixel 8",
                    INFO_SUPPORTED_HARDWARE_LEVEL_FULL,
                    false,
                ),
                DeviceCase(
                    "samsung",
                    "samsung",
                    "SM-G930F",
                    INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY,
                    false,
                ),
            )

        for (case in cases) {
            resetState()
            setDevice(case.manufacturer, case.brand, case.model)
            val metadata = createCameraMetadata(case.hardwareLevel)
            val cameraQuirks = createCameraQuirks(metadata)
            val expectedBehavior =
                if (case.expectedEnabled) {
                    FinalizeSessionOnCloseBehavior.IMMEDIATE
                } else {
                    FinalizeSessionOnCloseBehavior.OFF
                }

            assertWithMessage(case.toString())
                .that(FinalizeSessionOnCloseQuirk.isEnabled(metadata))
                .isEqualTo(case.expectedEnabled)
            assertWithMessage(case.toString())
                .that(cameraQuirks.quirks.contains(FinalizeSessionOnCloseQuirk::class.java))
                .isEqualTo(case.expectedEnabled)
            assertWithMessage(case.toString())
                .that(resolveGraphFinalizeBehavior(metadata, cameraQuirks))
                .isEqualTo(expectedBehavior)
        }
    }

    @Test
    fun nullMetadataOnCphDevice_setsFinalizeSessionOnCloseOff() {
        setDevice(manufacturer = "OPPO", brand = "OPPO", model = "CPH2525")

        assertThat(resolveGraphFinalizeBehavior(metadata = null))
            .isEqualTo(FinalizeSessionOnCloseBehavior.OFF)
    }

    @Test
    fun quirkSettingsForceDisabledOnNonLegacyCph_setsFinalizeSessionOnCloseOff() {
        setDevice(manufacturer = "OPPO", brand = "OPPO", model = "CPH2525")
        QuirkSettingsHolder.instance()
            .set(
                QuirkSettings.Builder()
                    .forceDisableQuirks(setOf(FinalizeSessionOnCloseQuirk::class.java))
                    .build()
            )
        val metadata = createCameraMetadata(INFO_SUPPORTED_HARDWARE_LEVEL_FULL)

        assertThat(resolveGraphFinalizeBehavior(metadata))
            .isEqualTo(FinalizeSessionOnCloseBehavior.OFF)
    }

    @Test
    fun quirkSettingsForceEnabledOnNonLegacy_setsFinalizeSessionOnCloseImmediate() {
        setDevice(manufacturer = "Google", brand = "google", model = "Pixel 8")
        QuirkSettingsHolder.instance()
            .set(
                QuirkSettings.withQuirksForceEnabled(setOf(FinalizeSessionOnCloseQuirk::class.java))
            )
        val metadata = createCameraMetadata(INFO_SUPPORTED_HARDWARE_LEVEL_FULL)

        assertThat(resolveGraphFinalizeBehavior(metadata))
            .isEqualTo(FinalizeSessionOnCloseBehavior.IMMEDIATE)
    }

    @Test
    fun quirkSettingsForceEnabledOnLegacy_keepsFinalizeSessionOnCloseOff() {
        setDevice(manufacturer = "OPPO", brand = "OPPO", model = "CPH1803")
        QuirkSettingsHolder.instance()
            .set(
                QuirkSettings.withQuirksForceEnabled(setOf(FinalizeSessionOnCloseQuirk::class.java))
            )
        val metadata = createCameraMetadata(INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY)

        assertThat(resolveGraphFinalizeBehavior(metadata))
            .isEqualTo(FinalizeSessionOnCloseBehavior.OFF)
    }

    private fun resetState() {
        ShadowBuild.reset()
        QuirkSettingsHolder.instance().set(QuirkSettings.withAllQuirksDisabled())
        QuirkSettingsHolder.instance().set(QuirkSettings.withDefaultBehavior())
    }

    private fun setDevice(manufacturer: String, brand: String, model: String) {
        ShadowBuild.setManufacturer(manufacturer)
        ShadowBuild.setBrand(brand)
        ShadowBuild.setModel(model)
    }

    private fun createCameraMetadata(hardwareLevel: Int): CameraMetadata =
        FakeCameraMetadata.fromTemplate(
            template = HighEndDeviceTemplate,
            characteristicsOverrides =
                mapOf(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL to hardwareLevel),
        )

    private fun createCameraQuirks(metadata: CameraMetadata?): CameraQuirks =
        CameraQuirks(
            metadata,
            StreamConfigurationMapCompat(
                StreamConfigurationMapBuilder.newBuilder().build(),
                metadata,
            ),
        )

    private fun resolveGraphFinalizeBehavior(
        metadata: CameraMetadata?,
        cameraQuirks: CameraQuirks = createCameraQuirks(metadata),
    ): FinalizeSessionOnCloseBehavior =
        CameraGraphConfigProvider(
                callbackMap = CameraCallbackMap(),
                requestListener = ComboRequestListener(),
                cameraConfig = CameraConfig(metadata?.camera ?: CameraId("0")),
                cameraQuirks = cameraQuirks,
                zslControl = ZslControlNoOpImpl(),
                templateParamsOverride = NoOpTemplateParamsOverride,
                cameraMetadata = metadata,
            )
            .create(
                operatingMode = OperatingMode.NORMAL,
                sessionConfig = null,
                setOutputType = false,
            )
            .graphConfig
            .flags
            .finalizeSessionOnCloseBehavior
}
