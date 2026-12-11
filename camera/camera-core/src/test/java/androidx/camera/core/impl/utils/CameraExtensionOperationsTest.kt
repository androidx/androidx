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

package androidx.camera.core.impl.utils

import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.SurfaceOrientedMeteringPointFactory
import androidx.camera.core.impl.AdapterCameraInfo
import androidx.camera.testing.impl.fakes.FakeCameraExtensionCapabilities
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.internal.DoNotInstrument

@RunWith(RobolectricTestRunner::class)
@DoNotInstrument
@Config(sdk = [Config.ALL_SDKS])
class CameraExtensionOperationsTest {

    private val point = SurfaceOrientedMeteringPointFactory(1f, 1f).createPoint(0.5f, 0.5f)

    @Test
    fun nullCapabilities_allowsAllOperationsAndPreservesFocusMeteringAction() {
        assertThat(
                CameraExtensionOperations.isOperationSupported(
                    null,
                    AdapterCameraInfo.CAMERA_OPERATION_ZOOM,
                    AdapterCameraInfo.CAMERA_OPERATION_FLASH,
                )
            )
            .isTrue()

        val action =
            FocusMeteringAction.Builder(
                    point,
                    FocusMeteringAction.FLAG_AF or
                        FocusMeteringAction.FLAG_AE or
                        FocusMeteringAction.FLAG_AWB,
                )
                .build()
        assertThat(CameraExtensionOperations.getModifiedFocusMeteringAction(null, action))
            .isSameInstanceAs(action)
    }

    @Test
    fun isOperationSupported_checksAllRequestedOperations() {
        val capabilities =
            FakeCameraExtensionCapabilities(
                supportedCameraOperations =
                    setOf(
                        AdapterCameraInfo.CAMERA_OPERATION_ZOOM,
                        AdapterCameraInfo.CAMERA_OPERATION_TORCH,
                    )
            )

        assertThat(
                CameraExtensionOperations.isOperationSupported(
                    capabilities,
                    AdapterCameraInfo.CAMERA_OPERATION_ZOOM,
                )
            )
            .isTrue()
        assertThat(
                CameraExtensionOperations.isOperationSupported(
                    capabilities,
                    AdapterCameraInfo.CAMERA_OPERATION_ZOOM,
                    AdapterCameraInfo.CAMERA_OPERATION_TORCH,
                )
            )
            .isTrue()
        assertThat(
                CameraExtensionOperations.isOperationSupported(
                    capabilities,
                    AdapterCameraInfo.CAMERA_OPERATION_ZOOM,
                    AdapterCameraInfo.CAMERA_OPERATION_FLASH,
                )
            )
            .isFalse()
    }

    @Test
    fun getModifiedFocusMeteringAction_filtersUnsupportedRegions() {
        val capabilities =
            FakeCameraExtensionCapabilities(
                supportedCameraOperations =
                    setOf(
                        AdapterCameraInfo.CAMERA_OPERATION_AUTO_FOCUS,
                        AdapterCameraInfo.CAMERA_OPERATION_AF_REGION,
                    )
            )
        val action =
            FocusMeteringAction.Builder(
                    point,
                    FocusMeteringAction.FLAG_AF or
                        FocusMeteringAction.FLAG_AE or
                        FocusMeteringAction.FLAG_AWB,
                )
                .build()

        val modified =
            CameraExtensionOperations.getModifiedFocusMeteringAction(capabilities, action)!!
        assertThat(modified.meteringPointsAf).hasSize(1)
        assertThat(modified.meteringPointsAe).isEmpty()
        assertThat(modified.meteringPointsAwb).isEmpty()
    }

    @Test
    fun getModifiedFocusMeteringAction_returnsNullWhenAllRegionsUnsupported() {
        val capabilities = FakeCameraExtensionCapabilities(supportedCameraOperations = emptySet())
        val action =
            FocusMeteringAction.Builder(
                    point,
                    FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE,
                )
                .build()

        assertThat(CameraExtensionOperations.getModifiedFocusMeteringAction(capabilities, action))
            .isNull()
    }
}
