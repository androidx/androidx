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

package androidx.compose.remote.creation.compose.capture

import androidx.compose.remote.creation.compose.state.MutableRemoteFloat
import androidx.compose.remote.creation.compose.state.RemoteFloat
import androidx.compose.remote.creation.compose.state.rf
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4

@RunWith(JUnit4::class)
class RemoteDensityTest {

    @Test
    fun equalsAndHashCode_sameConstants() {
        val a = RemoteDensity(2f.rf, 1.5f.rf)
        val b = RemoteDensity(2f.rf, 1.5f.rf)

        assertThat(a).isEqualTo(a)
        assertThat(a).isEqualTo(b)
        assertThat(a.hashCode()).isEqualTo(b.hashCode())
    }

    @Test
    fun equalsAndHashCode_hostDensity() {
        val a = RemoteDensity.Host
        val b = RemoteDensity.Host

        assertThat(a).isEqualTo(b)
        assertThat(a.hashCode()).isEqualTo(b.hashCode())
    }

    @Test
    fun equals_differentValues() {
        val base = RemoteDensity(2f.rf, 1.5f.rf)

        assertThat(base).isNotEqualTo(RemoteDensity(3f.rf, 1.5f.rf))
        assertThat(base).isNotEqualTo(RemoteDensity(2f.rf, 1f.rf))
        assertThat(base).isNotEqualTo(null)
        assertThat(base).isNotEqualTo("RemoteDensity")
    }

    @Test
    fun equalsAndHashCode_sameDynamicExpressions() {
        val d1 = RemoteFloat.createNamedRemoteFloat("density_val", 2f)
        val fs1 = RemoteFloat.createNamedRemoteFloat("font_scale_val", 1f)
        val d2 = RemoteFloat.createNamedRemoteFloat("density_val", 2f)
        val fs2 = RemoteFloat.createNamedRemoteFloat("font_scale_val", 1f)

        val a = RemoteDensity(d1, fs1)
        val b = RemoteDensity(d2, fs2)

        assertThat(a).isEqualTo(b)
        assertThat(a.hashCode()).isEqualTo(b.hashCode())
    }

    @Test
    fun equals_distinctMutableFloatsAreNotEqual() {
        val a = RemoteDensity(MutableRemoteFloat(2f), 1f.rf)
        val b = RemoteDensity(MutableRemoteFloat(2f), 1f.rf)

        assertThat(a).isNotEqualTo(b)
    }

    @Test
    fun toString_includesDensityAndFontScale() {
        val density = 2f.rf
        val fontScale = 1.5f.rf
        val remoteDensity = RemoteDensity(density, fontScale)

        assertThat(remoteDensity.toString())
            .isEqualTo("RemoteDensity(density=$density, fontScale=$fontScale)")
    }
}
