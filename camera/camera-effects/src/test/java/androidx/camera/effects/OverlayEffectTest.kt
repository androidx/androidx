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

package androidx.camera.effects

import android.os.Build
import androidx.camera.core.CameraEffect
import androidx.camera.core.ColorSpace
import androidx.camera.core.SurfaceOutput
import androidx.camera.core.SurfaceProcessor
import androidx.camera.core.SurfaceRequest
import androidx.camera.core.impl.utils.executor.CameraXExecutors.directExecutor
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.internal.DoNotInstrument

/** Unit tests for [OverlayEffect]. */
@RunWith(RobolectricTestRunner::class)
@DoNotInstrument
@Config(sdk = [Config.ALL_SDKS])
class OverlayEffectTest {

    private val noOpSurfaceProcessor =
        object : SurfaceProcessor {
            override fun onInputSurface(request: SurfaceRequest) {
                request.willNotProvideSurface()
            }

            override fun onOutputSurface(surfaceOutput: SurfaceOutput) {
                surfaceOutput.close()
            }
        }

    @Test
    @Config(minSdk = Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    fun isColorSpaceSupported_api34_supportsDisplayP3AndRejectsHdr() {
        val effect = OverlayEffect(CameraEffect.PREVIEW, directExecutor(), noOpSurfaceProcessor) {}

        assertThat(effect.isColorSpaceSupported(ColorSpace.UNSPECIFIED)).isTrue()
        assertThat(effect.isColorSpaceSupported(ColorSpace.SRGB)).isTrue()
        assertThat(effect.isColorSpaceSupported(ColorSpace.DISPLAY_P3)).isTrue()
        assertThat(effect.isColorSpaceSupported(ColorSpace.BT2020_HLG)).isFalse()
        assertThat(effect.isColorSpaceSupported(ColorSpace.BT2020_PQ)).isFalse()
    }

    @Test
    @Config(maxSdk = Build.VERSION_CODES.TIRAMISU)
    fun isColorSpaceSupported_belowApi34_rejectsDisplayP3() {
        val effect = OverlayEffect(CameraEffect.PREVIEW, directExecutor(), noOpSurfaceProcessor) {}

        assertThat(effect.isColorSpaceSupported(ColorSpace.UNSPECIFIED)).isTrue()
        assertThat(effect.isColorSpaceSupported(ColorSpace.SRGB)).isTrue()
        assertThat(effect.isColorSpaceSupported(ColorSpace.DISPLAY_P3)).isFalse()
    }
}
