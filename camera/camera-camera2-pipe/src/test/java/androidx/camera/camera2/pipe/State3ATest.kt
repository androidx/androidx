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

package androidx.camera.camera2.pipe

import android.hardware.camera2.params.MeteringRectangle
import androidx.camera.camera2.pipe.testing.RobolectricCameraPipeTestRunner
import androidx.testutils.assertThrows
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(RobolectricCameraPipeTestRunner::class)
@Config(sdk = [Config.TARGET_SDK])
internal class State3ATest {
    @Test
    fun defaultState3A_hasAllNullProperties() {
        val state = State3A()

        assertThat(state.aeMode).isNull()
        assertThat(state.afMode).isNull()
        assertThat(state.awbMode).isNull()
        assertThat(state.controlMode).isNull()
        assertThat(state.flashMode).isNull()
        assertThat(state.aeRegions).isNull()
        assertThat(state.afRegions).isNull()
        assertThat(state.awbRegions).isNull()
        assertThat(state.aeLock).isNull()
        assertThat(state.afLock).isNull()
        assertThat(state.awbLock).isNull()
    }

    @Test
    fun equalsAndHashCode_matchStructuralEquality() {
        val region = MeteringRectangle(10, 20, 100, 200, 1)
        val state1 =
            State3A(
                aeMode = AeMode.ON,
                afMode = AfMode.CONTINUOUS_PICTURE,
                awbMode = AwbMode.AUTO,
                controlMode = ControlMode.AUTO,
                flashMode = FlashMode.TORCH,
                aeRegions = listOf(region),
                afRegions = listOf(region),
                awbRegions = listOf(region),
                aeLock = true,
                afLock = true,
                awbLock = false,
            )
        val state2 =
            State3A(
                aeMode = AeMode.ON,
                afMode = AfMode.CONTINUOUS_PICTURE,
                awbMode = AwbMode.AUTO,
                controlMode = ControlMode.AUTO,
                flashMode = FlashMode.TORCH,
                aeRegions = listOf(MeteringRectangle(10, 20, 100, 200, 1)),
                afRegions = listOf(MeteringRectangle(10, 20, 100, 200, 1)),
                awbRegions = listOf(MeteringRectangle(10, 20, 100, 200, 1)),
                aeLock = true,
                afLock = true,
                awbLock = false,
            )
        val differentState = State3A(aeMode = AeMode.OFF)

        assertThat(state1).isEqualTo(state2)
        assertThat(state1.hashCode()).isEqualTo(state2.hashCode())
        assertThat(state1).isNotEqualTo(differentState)
        assertThat(state1.toString()).contains("aeMode=${AeMode.ON}")
        assertThat(state1.toString()).contains("flashMode=${FlashMode.TORCH}")
    }

    @Test
    fun meteringRegions_areDefensivelyCopiedAndUnmodifiable() {
        val aeRegion = MeteringRectangle(1, 2, 30, 40, 1)
        val afRegion = MeteringRectangle(5, 6, 50, 60, 2)
        val awbRegion = MeteringRectangle(7, 8, 70, 80, 3)
        val callerAeRegions = mutableListOf(aeRegion)
        val callerAfRegions = mutableListOf(afRegion)
        val callerAwbRegions = mutableListOf(awbRegion)

        val state =
            State3A(
                aeRegions = callerAeRegions,
                afRegions = callerAfRegions,
                awbRegions = callerAwbRegions,
            )

        callerAeRegions.clear()
        callerAfRegions.add(MeteringRectangle(9, 9, 90, 90, 4))
        callerAwbRegions.clear()

        assertThat(state.aeRegions).containsExactly(aeRegion)
        assertThat(state.afRegions).containsExactly(afRegion)
        assertThat(state.awbRegions).containsExactly(awbRegion)

        @Suppress("UNCHECKED_CAST")
        assertThrows<UnsupportedOperationException> {
            (state.aeRegions as MutableList<MeteringRectangle>).clear()
        }
        @Suppress("UNCHECKED_CAST")
        assertThrows<UnsupportedOperationException> {
            (state.afRegions as MutableList<MeteringRectangle>).clear()
        }
        @Suppress("UNCHECKED_CAST")
        assertThrows<UnsupportedOperationException> {
            (state.awbRegions as MutableList<MeteringRectangle>).clear()
        }
    }
}
