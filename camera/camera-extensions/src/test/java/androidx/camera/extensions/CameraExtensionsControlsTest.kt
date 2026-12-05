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

import android.hardware.camera2.CaptureRequest
import android.os.Build
import androidx.camera.core.CameraControl
import androidx.camera.core.impl.AdapterCameraControl
import androidx.camera.testing.fakes.FakeCameraControl
import androidx.camera.testing.impl.fakes.FakeCameraConfig
import androidx.camera.testing.impl.fakes.FakeCameraExtensionCapabilities
import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.internal.DoNotInstrument

@RunWith(RobolectricTestRunner::class)
@DoNotInstrument
@Config(minSdk = Build.VERSION_CODES.TIRAMISU)
class CameraExtensionsControlsTest {

    @Test
    fun from_nonAdapterCameraControl_throwsIllegalArgumentException() {
        assertThrows(IllegalArgumentException::class.java) {
            CameraExtensionsControls.from(mock(CameraControl::class.java))
        }
        assertThrows(IllegalArgumentException::class.java) {
            CameraExtensionsControls.from(FakeCameraControl())
        }
    }

    @Test
    fun from_extensionDisabled_returnsNull() {
        val adapterControl = AdapterCameraControl(FakeCameraControl(), null, FakeCameraConfig())

        assertThat(CameraExtensionsControls.from(adapterControl)).isNull()
    }

    @Test
    @Config(minSdk = Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    fun from_extensionEnabledAndStrengthSupported_forwardsSetExtensionStrength() {
        val fakeControl = FakeCameraControl()
        val capabilities =
            FakeCameraExtensionCapabilities(
                availableCaptureRequestKeys = setOf(CaptureRequest.EXTENSION_STRENGTH)
            )
        val config = ExtensionsConfig.create(ExtensionMode.BOKEH, capabilities)
        val adapterControl = AdapterCameraControl(fakeControl, capabilities, config)

        val extensionsControl = CameraExtensionsControls.from(adapterControl)
        assertThat(extensionsControl).isNotNull()

        extensionsControl!!.setExtensionStrength(42)
        assertThat(fakeControl.lastExtensionStrength).isEqualTo(42)
    }

    @Test
    fun from_extensionEnabledAndStrengthUnsupported_noOpsSetExtensionStrength() {
        val fakeControl = FakeCameraControl()
        val capabilities = FakeCameraExtensionCapabilities()
        val config = ExtensionsConfig.create(ExtensionMode.BOKEH, capabilities)
        val adapterControl = AdapterCameraControl(fakeControl, capabilities, config)

        val extensionsControl = CameraExtensionsControls.from(adapterControl)
        assertThat(extensionsControl).isNotNull()

        extensionsControl!!.setExtensionStrength(42)
        assertThat(fakeControl.lastExtensionStrength).isNull()
    }
}
