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

package androidx.camera.extensions

import android.graphics.ImageFormat
import android.os.Build
import androidx.camera.core.impl.CameraConfig
import androidx.camera.core.impl.CameraConfig.REQUIRED_RULE_COEXISTING_PREVIEW_AND_IMAGE_CAPTURE
import androidx.camera.core.impl.CameraExtensionCapabilities
import androidx.camera.core.impl.Identifier
import androidx.camera.extensions.internal.ExtensionsUseCaseConfigFactory
import androidx.camera.extensions.internal.compat.quirk.AvoidCaptureProcessProgressAvailabilityCheckQuirk
import androidx.camera.extensions.internal.compat.quirk.AvoidPostviewAvailabilityCheckQuirk
import androidx.camera.extensions.internal.compat.workaround.ExtensionCharacteristicsAccessGuard
import androidx.camera.testing.impl.fakes.FakeCameraExtensionCapabilities
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.internal.DoNotInstrument

@RunWith(RobolectricTestRunner::class)
@DoNotInstrument
@Config(minSdk = Build.VERSION_CODES.TIRAMISU)
class ExtensionsConfigTest {

    @Test
    fun getCompatibilityId_returnsExpectedIdentifierPerMode() {
        assertThat(ExtensionsConfig.getCompatibilityId(ExtensionMode.BOKEH))
            .isEqualTo(Identifier.create(":camera:camera-extensions-EXTENSION_MODE_BOKEH"))
        assertThat(ExtensionsConfig.getCompatibilityId(ExtensionMode.HDR))
            .isEqualTo(Identifier.create(":camera:camera-extensions-EXTENSION_MODE_HDR"))
        assertThat(ExtensionsConfig.getCompatibilityId(ExtensionMode.NIGHT))
            .isEqualTo(Identifier.create(":camera:camera-extensions-EXTENSION_MODE_NIGHT"))
        assertThat(ExtensionsConfig.getCompatibilityId(ExtensionMode.FACE_RETOUCH))
            .isEqualTo(Identifier.create(":camera:camera-extensions-EXTENSION_MODE_FACE_RETOUCH"))
        assertThat(ExtensionsConfig.getCompatibilityId(ExtensionMode.AUTO))
            .isEqualTo(Identifier.create(":camera:camera-extensions-EXTENSION_MODE_AUTO"))
        assertThat(ExtensionsConfig.getCompatibilityId(ExtensionMode.NONE))
            .isEqualTo(Identifier.create(":camera:camera-extensions-EXTENSION_MODE_NONE"))
        assertThat(ExtensionsConfig.getCompatibilityId(999))
            .isEqualTo(Identifier.create(":camera:camera-extensions-VENDOR_DEFINED_MODE_999"))
    }

    @Test
    fun create_populatesCoreOptionsFromModeAndCapabilities() {
        val capabilities =
            FakeCameraExtensionCapabilities(
                isPostviewSupported = true,
                isCaptureProcessProgressSupported = true,
            )

        val config = ExtensionsConfig.create(ExtensionMode.HDR, capabilities)

        assertThat(config.extensionMode).isEqualTo(ExtensionMode.HDR)
        assertThat(config.isExtensionEnabled).isTrue()
        assertThat(config.useCaseConfigFactory)
            .isInstanceOf(ExtensionsUseCaseConfigFactory::class.java)
        assertThat(config.compatibilityId)
            .isEqualTo(ExtensionsConfig.getCompatibilityId(ExtensionMode.HDR))
        assertThat(config.retrieveOption(CameraConfig.OPTION_ZSL_DISABLED)).isTrue()
        assertThat(config.useCaseCombinationRequiredRule)
            .isEqualTo(REQUIRED_RULE_COEXISTING_PREVIEW_AND_IMAGE_CAPTURE)
        assertThat(config.isPostviewSupported).isTrue()
        assertThat(config.isCaptureProcessProgressSupported).isTrue()
    }

    @Test
    fun create_respectsExtensionCharacteristicsAccessGuardQuirk() {
        val guard =
            ExtensionCharacteristicsAccessGuard(
                AvoidPostviewAvailabilityCheckQuirk(),
                AvoidCaptureProcessProgressAvailabilityCheckQuirk(),
            )
        val capabilities =
            FakeCameraExtensionCapabilities(
                isPostviewSupported = true,
                isCaptureProcessProgressSupported = true,
            )

        val config = ExtensionsConfig.create(ExtensionMode.BOKEH, capabilities, guard = guard)

        assertThat(config.isPostviewSupported).isFalse()
        assertThat(config.isCaptureProcessProgressSupported).isFalse()
    }

    @Test
    @Config(sdk = [Build.VERSION_CODES.UPSIDE_DOWN_CAKE])
    fun create_prewarmsExtensionStrengthAndCurrentModeCapabilities() {
        var requestKeysCalls = 0
        var resultKeysCalls = 0
        val delegate = FakeCameraExtensionCapabilities()
        val recordingCapabilities =
            object : CameraExtensionCapabilities by delegate {
                override fun isExtensionStrengthSupported(): Boolean =
                    super.isExtensionStrengthSupported()

                override fun isCurrentExtensionModeSupported(): Boolean =
                    super.isCurrentExtensionModeSupported()

                override fun getAvailableCaptureRequestKeys(): Set<Any> {
                    requestKeysCalls++
                    return delegate.getAvailableCaptureRequestKeys()
                }

                override fun getAvailableCaptureResultKeys(): Set<Any> {
                    resultKeysCalls++
                    return delegate.getAvailableCaptureResultKeys()
                }
            }

        ExtensionsConfig.create(ExtensionMode.BOKEH, recordingCapabilities)

        assertThat(requestKeysCalls).isEqualTo(1)
        assertThat(resultKeysCalls).isEqualTo(1)
    }

    @Test
    @Config(sdk = [Build.VERSION_CODES.TIRAMISU])
    fun create_usesDefaultPostviewFormatSelectorWhenEquivalenceQuirkAbsent() {
        val config = ExtensionsConfig.create(ExtensionMode.BOKEH, FakeCameraExtensionCapabilities())

        val selected =
            config.postviewFormatSelector.select(
                ImageFormat.JPEG,
                listOf(ImageFormat.YUV_420_888),
            )
        assertThat(selected).isEqualTo(ImageFormat.YUV_420_888)
    }

    @Test
    @Config(sdk = [Build.VERSION_CODES.UPSIDE_DOWN_CAKE])
    fun create_appliesPostviewFormatEquivalenceQuirkOnApi34() {
        val config = ExtensionsConfig.create(ExtensionMode.BOKEH, FakeCameraExtensionCapabilities())

        assertThat(
                config.postviewFormatSelector.select(
                    ImageFormat.JPEG,
                    listOf(ImageFormat.YUV_420_888),
                )
            )
            .isEqualTo(ImageFormat.UNKNOWN)
        assertThat(
                config.postviewFormatSelector.select(
                    ImageFormat.JPEG,
                    listOf(ImageFormat.YUV_420_888, ImageFormat.JPEG),
                )
            )
            .isEqualTo(ImageFormat.JPEG)
    }
}
