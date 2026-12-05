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

package androidx.camera.camera2.compat

import android.hardware.camera2.CameraExtensionCharacteristics
import android.os.Build
import androidx.camera.core.impl.CameraExtensionMode
import androidx.testutils.assertThrows
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.internal.DoNotInstrument

@RunWith(RobolectricTestRunner::class)
@DoNotInstrument
@Config(minSdk = Build.VERSION_CODES.TIRAMISU)
class ExtensionModeConverterTest {

    @Test
    fun toCamera2Mode_mapsStandardModesCorrectly() {
        assertThat(ExtensionModeConverter.toCamera2Mode(CameraExtensionMode.AUTO))
            .isEqualTo(CameraExtensionCharacteristics.EXTENSION_AUTOMATIC)
        assertThat(ExtensionModeConverter.toCamera2Mode(CameraExtensionMode.FACE_RETOUCH))
            .isEqualTo(CameraExtensionCharacteristics.EXTENSION_FACE_RETOUCH)
        assertThat(ExtensionModeConverter.toCamera2Mode(CameraExtensionMode.BOKEH))
            .isEqualTo(CameraExtensionCharacteristics.EXTENSION_BOKEH)
        assertThat(ExtensionModeConverter.toCamera2Mode(CameraExtensionMode.HDR))
            .isEqualTo(CameraExtensionCharacteristics.EXTENSION_HDR)
        assertThat(ExtensionModeConverter.toCamera2Mode(CameraExtensionMode.NIGHT))
            .isEqualTo(CameraExtensionCharacteristics.EXTENSION_NIGHT)
    }

    @Test
    fun toCamera2Mode_passesThroughVendorHiddenModes() {
        assertThat(ExtensionModeConverter.toCamera2Mode(100)).isEqualTo(100)
        assertThat(ExtensionModeConverter.toCamera2Mode(6)).isEqualTo(6)
    }

    @Test
    fun toCamera2Mode_rejectsNoneMode() {
        assertThrows(IllegalArgumentException::class.java) {
            ExtensionModeConverter.toCamera2Mode(CameraExtensionMode.NONE)
        }
    }

    @Test
    fun fromCamera2Mode_mapsStandardModesCorrectly() {
        assertThat(
                ExtensionModeConverter.fromCamera2Mode(
                    CameraExtensionCharacteristics.EXTENSION_AUTOMATIC
                )
            )
            .isEqualTo(CameraExtensionMode.AUTO)
        assertThat(
                ExtensionModeConverter.fromCamera2Mode(
                    CameraExtensionCharacteristics.EXTENSION_FACE_RETOUCH
                )
            )
            .isEqualTo(CameraExtensionMode.FACE_RETOUCH)
        assertThat(
                ExtensionModeConverter.fromCamera2Mode(
                    CameraExtensionCharacteristics.EXTENSION_BOKEH
                )
            )
            .isEqualTo(CameraExtensionMode.BOKEH)
        assertThat(
                ExtensionModeConverter.fromCamera2Mode(CameraExtensionCharacteristics.EXTENSION_HDR)
            )
            .isEqualTo(CameraExtensionMode.HDR)
        assertThat(
                ExtensionModeConverter.fromCamera2Mode(
                    CameraExtensionCharacteristics.EXTENSION_NIGHT
                )
            )
            .isEqualTo(CameraExtensionMode.NIGHT)
    }

    @Test
    fun fromCamera2Mode_dropsEyesFreeVideographyMode5() {
        // CameraExtensionCharacteristics.EXTENSION_EYES_FREE_VIDEOGRAPHY has numeric value 5,
        // which collides with CameraExtensionMode.AUTO (5). It must not alias AUTO.
        assertThat(ExtensionModeConverter.fromCamera2Mode(5)).isNull()
    }

    @Test
    fun fromCamera2Mode_passesThroughVendorHiddenModes() {
        assertThat(ExtensionModeConverter.fromCamera2Mode(100)).isEqualTo(100)
        assertThat(ExtensionModeConverter.fromCamera2Mode(6)).isEqualTo(6)
    }
}
