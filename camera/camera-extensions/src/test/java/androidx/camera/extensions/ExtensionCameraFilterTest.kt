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

import android.os.Build
import androidx.camera.core.CameraInfo
import androidx.camera.core.impl.CameraExtensionMode
import androidx.camera.extensions.internal.compat.quirk.ExtensionDisabledQuirk
import androidx.camera.testing.fakes.FakeCameraInfoInternal
import androidx.camera.testing.impl.fakes.FakeCameraExtensionCapabilities
import com.google.common.truth.Truth.assertThat
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.internal.DoNotInstrument
import org.robolectric.shadows.ShadowBuild

@RunWith(RobolectricTestRunner::class)
@DoNotInstrument
@Config(minSdk = Build.VERSION_CODES.TIRAMISU)
class ExtensionCameraFilterTest {

    @After
    fun tearDown() {
        ShadowBuild.reset()
    }

    @Test
    fun identifier_matchesCompatibilityIdForExtensionMode() {
        val filter = ExtensionCameraFilter(ExtensionMode.NIGHT)
        assertThat(filter.identifier)
            .isEqualTo(ExtensionsConfig.getCompatibilityId(ExtensionMode.NIGHT))
    }

    @Test
    fun filter_returnsOnlyCamerasSupportingExtensionMode() {
        val supported =
            FakeCameraInfoInternal("0").apply {
                setSupportedExtensions(setOf(CameraExtensionMode.BOKEH, CameraExtensionMode.HDR))
            }
        val unsupported =
            FakeCameraInfoInternal("1").apply {
                setSupportedExtensions(setOf(CameraExtensionMode.HDR))
            }

        val result =
            ExtensionCameraFilter(ExtensionMode.BOKEH).filter(listOf(supported, unsupported))

        assertThat(result).containsExactly(supported)
    }

    @Test
    fun filter_excludesCameraDisabledByExtensionDisabledQuirk() {
        ShadowBuild.setBrand("Samsung")
        ShadowBuild.setModel("SM-A528B")
        val quirk = ExtensionDisabledQuirk()
        val camera0 =
            FakeCameraInfoInternal("0").apply {
                setSupportedExtensions(setOf(CameraExtensionMode.BOKEH, CameraExtensionMode.AUTO))
            }
        val camera1 =
            FakeCameraInfoInternal("1").apply {
                setSupportedExtensions(setOf(CameraExtensionMode.BOKEH))
            }

        val bokehResult =
            ExtensionCameraFilter(ExtensionMode.BOKEH, quirk).filter(listOf(camera0, camera1))
        val autoResult =
            ExtensionCameraFilter(ExtensionMode.AUTO, quirk).filter(listOf(camera0, camera1))

        assertThat(bokehResult).containsExactly(camera1)
        assertThat(autoResult).containsExactly(camera0)
    }

    @Test
    fun filter_nonCameraInfoInternal_throwsIllegalArgumentException() {
        assertThrows(IllegalArgumentException::class.java) {
            ExtensionCameraFilter(ExtensionMode.BOKEH).filter(listOf(mock(CameraInfo::class.java)))
        }
    }

    @Test
    fun getCameraConfig_returnsExtensionsConfigWhenSupportedAndEnabled() {
        val capabilities = FakeCameraExtensionCapabilities(isPostviewSupported = true)
        val cameraInfo =
            FakeCameraInfoInternal("0").apply {
                setSupportedExtensions(setOf(CameraExtensionMode.HDR))
                setCameraExtensionCapabilities(CameraExtensionMode.HDR, capabilities)
            }

        val config = ExtensionCameraFilter(ExtensionMode.HDR).getCameraConfig(cameraInfo)

        assertThat(config).isInstanceOf(ExtensionsConfig::class.java)
        assertThat(config!!.extensionMode).isEqualTo(ExtensionMode.HDR)
        assertThat(config.compatibilityId)
            .isEqualTo(ExtensionsConfig.getCompatibilityId(ExtensionMode.HDR))
        assertThat(config.isPostviewSupported).isTrue()
    }

    @Test
    fun getCameraConfig_returnsNullWhenUnsupportedOrDisabledByQuirk() {
        val unsupportedCamera = FakeCameraInfoInternal("0")
        assertThat(ExtensionCameraFilter(ExtensionMode.BOKEH).getCameraConfig(unsupportedCamera))
            .isNull()

        ShadowBuild.setBrand("Samsung")
        ShadowBuild.setModel("SM-A528B")
        val quirk = ExtensionDisabledQuirk()
        val quirkDisabledCamera =
            FakeCameraInfoInternal("0").apply {
                setSupportedExtensions(setOf(CameraExtensionMode.BOKEH))
                setCameraExtensionCapabilities(
                    CameraExtensionMode.BOKEH,
                    FakeCameraExtensionCapabilities(),
                )
            }
        assertThat(
                ExtensionCameraFilter(ExtensionMode.BOKEH, quirk)
                    .getCameraConfig(quirkDisabledCamera)
            )
            .isNull()
    }

    @Test
    fun getCameraConfig_nonCameraInfoInternal_throwsIllegalArgumentException() {
        assertThrows(IllegalArgumentException::class.java) {
            ExtensionCameraFilter(ExtensionMode.BOKEH).getCameraConfig(mock(CameraInfo::class.java))
        }
    }

    @Test
    fun equalsAndHashCode_dependOnExtensionMode() {
        val bokeh1 = ExtensionCameraFilter(ExtensionMode.BOKEH)
        val bokeh2 = ExtensionCameraFilter(ExtensionMode.BOKEH)
        val hdr = ExtensionCameraFilter(ExtensionMode.HDR)

        assertThat(bokeh1).isEqualTo(bokeh2)
        assertThat(bokeh1.hashCode()).isEqualTo(bokeh2.hashCode())
        assertThat(bokeh1).isNotEqualTo(hdr)
        assertThat(bokeh1).isNotEqualTo("not a filter")
    }
}
