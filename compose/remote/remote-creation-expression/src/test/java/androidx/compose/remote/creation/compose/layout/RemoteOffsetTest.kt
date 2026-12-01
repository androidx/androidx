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

package androidx.compose.remote.creation.compose.layout

import androidx.compose.remote.creation.compose.state.MutableRemoteFloat
import androidx.compose.remote.creation.compose.state.RemoteFloat
import androidx.compose.remote.creation.compose.state.rf
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4

@RunWith(JUnit4::class)
class RemoteOffsetTest {

    @Test
    fun equalsAndHashCode_sameConstants() {
        val a = RemoteOffset(10f.rf, 20f.rf)
        val b = RemoteOffset(10f.rf, 20f.rf)

        assertThat(a).isEqualTo(a)
        assertThat(a).isEqualTo(b)
        assertThat(a.hashCode()).isEqualTo(b.hashCode())
    }

    @Test
    fun equalsAndHashCode_companionConstants() {
        assertThat(RemoteOffset.Zero).isEqualTo(RemoteOffset(0f.rf, 0f.rf))
        assertThat(RemoteOffset.Zero.hashCode()).isEqualTo(RemoteOffset(0f.rf, 0f.rf).hashCode())

        val infinite = RemoteOffset(Float.POSITIVE_INFINITY.rf, Float.POSITIVE_INFINITY.rf)
        assertThat(RemoteOffset.Infinite).isEqualTo(infinite)
        assertThat(RemoteOffset.Infinite.hashCode()).isEqualTo(infinite.hashCode())
    }

    @Test
    fun equals_differentValues() {
        val base = RemoteOffset(10f.rf, 20f.rf)

        assertThat(base).isNotEqualTo(RemoteOffset(11f.rf, 20f.rf))
        assertThat(base).isNotEqualTo(RemoteOffset(10f.rf, 21f.rf))
        assertThat(base).isNotEqualTo(null)
        assertThat(base).isNotEqualTo("RemoteOffset")
    }

    @Test
    fun equalsAndHashCode_sameDynamicExpressions() {
        val x1 = RemoteFloat.createNamedRemoteFloat("offset_x", 5f) + 1f.rf
        val y1 = RemoteFloat.createNamedRemoteFloat("offset_y", 6f) * 2f.rf
        val x2 = RemoteFloat.createNamedRemoteFloat("offset_x", 5f) + 1f.rf
        val y2 = RemoteFloat.createNamedRemoteFloat("offset_y", 6f) * 2f.rf

        val a = RemoteOffset(x1, y1)
        val b = RemoteOffset(x2, y2)

        assertThat(a).isEqualTo(b)
        assertThat(a.hashCode()).isEqualTo(b.hashCode())
    }

    @Test
    fun equals_distinctMutableFloatsAreNotEqual() {
        val a = RemoteOffset(MutableRemoteFloat(1f), 2f.rf)
        val b = RemoteOffset(MutableRemoteFloat(1f), 2f.rf)

        assertThat(a).isNotEqualTo(b)
    }

    @Test
    fun toString_includesXAndY() {
        val x = 10f.rf
        val y = 20f.rf
        val offset = RemoteOffset(x, y)

        assertThat(offset.toString()).isEqualTo("RemoteOffset(x=$x, y=$y)")
    }
}
