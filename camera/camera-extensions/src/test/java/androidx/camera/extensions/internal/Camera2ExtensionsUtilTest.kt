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

package androidx.camera.extensions.internal

import android.hardware.camera2.CameraExtensionCharacteristics
import androidx.camera.extensions.ExtensionMode
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.internal.DoNotInstrument

@RunWith(RobolectricTestRunner::class)
@DoNotInstrument
@Config(minSdk = 31)
class Camera2ExtensionsUtilTest {

    @Test
    fun convertCamera2ModeToCameraXMode_mapsStandardModesFiltersEyesFreeAndPassesThroughOthers() {
        assertThat(
                Camera2ExtensionsUtil.convertCamera2ModeToCameraXMode(
                    CameraExtensionCharacteristics.EXTENSION_BOKEH
                )
            )
            .isEqualTo(ExtensionMode.BOKEH)
        assertThat(
                Camera2ExtensionsUtil.convertCamera2ModeToCameraXMode(
                    CameraExtensionCharacteristics.EXTENSION_HDR
                )
            )
            .isEqualTo(ExtensionMode.HDR)
        assertThat(
                Camera2ExtensionsUtil.convertCamera2ModeToCameraXMode(
                    CameraExtensionCharacteristics.EXTENSION_NIGHT
                )
            )
            .isEqualTo(ExtensionMode.NIGHT)
        assertThat(
                Camera2ExtensionsUtil.convertCamera2ModeToCameraXMode(
                    CameraExtensionCharacteristics.EXTENSION_FACE_RETOUCH
                )
            )
            .isEqualTo(ExtensionMode.FACE_RETOUCH)
        assertThat(
                Camera2ExtensionsUtil.convertCamera2ModeToCameraXMode(
                    CameraExtensionCharacteristics.EXTENSION_AUTOMATIC
                )
            )
            .isEqualTo(ExtensionMode.AUTO)
        assertThat(Camera2ExtensionsUtil.convertCamera2ModeToCameraXMode(5)).isNull()
        assertThat(Camera2ExtensionsUtil.convertCamera2ModeToCameraXMode(99)).isEqualTo(99)
    }
}
