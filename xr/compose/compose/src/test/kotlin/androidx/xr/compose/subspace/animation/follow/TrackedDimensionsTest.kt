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

package androidx.xr.compose.subspace.animation.follow

import androidx.xr.compose.spatial.ExperimentalFollowingSubspaceApi
import androidx.xr.runtime.math.Pose
import androidx.xr.runtime.math.Quaternion
import androidx.xr.runtime.math.Vector3
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4

@RunWith(JUnit4::class)
@OptIn(ExperimentalFollowingSubspaceApi::class)
class TrackedDimensionsTest {

    @Test
    fun trackedDimensions_equals_sameInstance_returnsTrue() {
        val dimensions = TrackedDimensions.All

        assertThat(dimensions).isEqualTo(dimensions)
    }

    @Test
    fun trackedDimensions_equals_sameProperties_returnsTrue() {
        val dim1 =
            TrackedDimensions(
                isXTracked = true,
                isYTracked = false,
                isZTracked = true,
                isPitchTracked = false,
                isYawTracked = true,
                isRollTracked = false,
            )
        val dim2 =
            TrackedDimensions(
                isXTracked = true,
                isYTracked = false,
                isZTracked = true,
                isPitchTracked = false,
                isYawTracked = true,
                isRollTracked = false,
            )

        assertThat(dim1).isEqualTo(dim2)
    }

    @Test
    fun trackedDimensions_equals_differentDimensions_returnsFalse() {
        val base =
            TrackedDimensions(
                isXTracked = true,
                isYTracked = true,
                isZTracked = true,
                isPitchTracked = true,
                isYawTracked = true,
                isRollTracked = true,
            )

        assertThat(base).isNotEqualTo(base.copy(isXTracked = false))
        assertThat(base).isNotEqualTo(base.copy(isYTracked = false))
        assertThat(base).isNotEqualTo(base.copy(isZTracked = false))
        assertThat(base).isNotEqualTo(base.copy(isPitchTracked = false))
        assertThat(base).isNotEqualTo(base.copy(isYawTracked = false))
        assertThat(base).isNotEqualTo(base.copy(isRollTracked = false))
    }

    @Test
    fun trackedDimensions_equals_nullOrDifferentType_returnsFalse() {
        val dimensions = TrackedDimensions.All

        assertThat(dimensions).isNotEqualTo(null)
        assertThat(dimensions).isNotEqualTo("Dummy String")
    }

    @Test
    fun trackedDimensions_hashCode_sameProperties_matches() {
        val dim1 =
            TrackedDimensions(
                isXTracked = true,
                isYTracked = false,
                isZTracked = true,
                isPitchTracked = false,
                isYawTracked = true,
                isRollTracked = false,
            )
        val dim2 =
            TrackedDimensions(
                isXTracked = true,
                isYTracked = false,
                isZTracked = true,
                isPitchTracked = false,
                isYawTracked = true,
                isRollTracked = false,
            )

        assertThat(dim1.hashCode()).isEqualTo(dim2.hashCode())
    }

    @Test
    fun trackedDimensions_hashCode_differentProperties_differs() {
        val dim1 = TrackedDimensions.All
        val dim2 = TrackedDimensions.RotationOnly

        assertThat(dim1.hashCode()).isNotEqualTo(dim2.hashCode())
    }

    @Test
    fun getPoseByTrackedDimensions_allTracked_returnsCurrentPose() {
        val currentPose =
            Pose(
                translation = Vector3(1f, 2f, 3f),
                rotation = Quaternion.fromEulerAngles(pitch = 15f, yaw = 30f, roll = 45f),
            )
        val fallbackPose =
            Pose(
                translation = Vector3(10f, 20f, 30f),
                rotation = Quaternion.fromEulerAngles(pitch = 0f, yaw = 0f, roll = 0f),
            )

        val result = TrackedDimensions.All.getPoseByTrackedDimensions(currentPose, fallbackPose)

        assertThat(result.translation).isEqualTo(currentPose.translation)
        assertThat(result.rotation).isEqualTo(currentPose.rotation)
    }

    @Test
    fun getPoseByTrackedDimensions_noneTracked_returnsFallbackPose() {
        val currentPose =
            Pose(
                translation = Vector3(1f, 2f, 3f),
                rotation = Quaternion.fromEulerAngles(pitch = 15f, yaw = 30f, roll = 45f),
            )
        val fallbackPose =
            Pose(
                translation = Vector3(10f, 20f, 30f),
                rotation = Quaternion.fromEulerAngles(pitch = 90f, yaw = 45f, roll = 15f),
            )

        val result = TrackedDimensions().getPoseByTrackedDimensions(currentPose, fallbackPose)

        assertThat(result.translation).isEqualTo(fallbackPose.translation)
        assertThat(result.rotation).isEqualTo(fallbackPose.rotation)
    }

    @Test
    fun getPoseByTrackedDimensions_partialTranslation_mergesAxes() {
        val currentPose = Pose(translation = Vector3(1f, 2f, 3f))
        val fallbackPose = Pose(translation = Vector3(10f, 20f, 30f))
        val dimensions = TrackedDimensions(isXTracked = true, isYTracked = false, isZTracked = true)

        val result = dimensions.getPoseByTrackedDimensions(currentPose, fallbackPose)

        assertThat(result.translation).isEqualTo(Vector3(1f, 20f, 3f))
    }

    @Test
    fun getPoseByTrackedDimensions_partialRotation_mergesEulerAngles() {
        val currentPose =
            Pose(rotation = Quaternion.fromEulerAngles(pitch = 20f, yaw = 40f, roll = 60f))
        val fallbackPose =
            Pose(rotation = Quaternion.fromEulerAngles(pitch = 0f, yaw = 10f, roll = 0f))
        val dimensions = TrackedDimensions(isYawTracked = true)
        val result = dimensions.getPoseByTrackedDimensions(currentPose, fallbackPose)

        val expectedRotation = Quaternion.fromEulerAngles(pitch = 0f, yaw = 40f, roll = 0f)

        assertThat(Quaternion.angle(result.rotation, expectedRotation)).isWithin(0.01f).of(0f)
    }
}
