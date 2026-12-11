/*
 * Copyright 2023 The Android Open Source Project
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

package androidx.camera.camera2.adapter

import android.hardware.camera2.CaptureRequest
import android.os.Build
import androidx.camera.camera2.pipe.testing.FakeCameraExtensionMetadata
import androidx.camera.common.CameraId
import androidx.camera.core.impl.AdapterCameraInfo
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.internal.DoNotInstrument

@RunWith(RobolectricTestRunner::class)
@DoNotInstrument
@Config(minSdk = Build.VERSION_CODES.TIRAMISU)
class SupportedCameraOperationsTest {

    private fun testSupportedCameraOperation(
        supportedCaptureRequestKeys: Set<CaptureRequest.Key<*>>,
        @AdapterCameraInfo.CameraOperation expectSupportedOperations: Set<Int>,
    ) {
        val adapter =
            CameraExtensionCapabilitiesAdapter(
                FakeCameraExtensionMetadata(
                    camera = CameraId("0"),
                    cameraExtension = 0,
                    requestKeys = supportedCaptureRequestKeys,
                )
            )
        assertThat(adapter.getSupportedCameraOperations())
            .containsExactlyElementsIn(expectSupportedOperations)
    }

    @Test
    fun supportedCameraOperations_zoomIsEnabled_androidR() {
        testSupportedCameraOperation(
            supportedCaptureRequestKeys = setOf(CaptureRequest.CONTROL_ZOOM_RATIO),
            expectSupportedOperations = setOf(AdapterCameraInfo.CAMERA_OPERATION_ZOOM),
        )
    }

    @Test
    fun supportedCameraOperations_cropregion_zoomIsEnabled_androidR() {
        testSupportedCameraOperation(
            supportedCaptureRequestKeys = setOf(CaptureRequest.SCALER_CROP_REGION),
            expectSupportedOperations = setOf(AdapterCameraInfo.CAMERA_OPERATION_ZOOM),
        )
    }

    @Test
    fun supportedCameraOperations_autoFocusIsEnabled() {
        testSupportedCameraOperation(
            supportedCaptureRequestKeys =
                setOf(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_TRIGGER),
            expectSupportedOperations = setOf(AdapterCameraInfo.CAMERA_OPERATION_AUTO_FOCUS),
        )
    }

    @Test
    fun supportedCameraOperations_afRegionIsEnabled() {
        testSupportedCameraOperation(
            supportedCaptureRequestKeys = setOf(CaptureRequest.CONTROL_AF_REGIONS),
            expectSupportedOperations = setOf(AdapterCameraInfo.CAMERA_OPERATION_AF_REGION),
        )
    }

    @Test
    fun supportedCameraOperations_aeRegionIsEnabled() {
        testSupportedCameraOperation(
            supportedCaptureRequestKeys = setOf(CaptureRequest.CONTROL_AE_REGIONS),
            expectSupportedOperations = setOf(AdapterCameraInfo.CAMERA_OPERATION_AE_REGION),
        )
    }

    @Test
    fun supportedCameraOperations_awbRegionIsEnabled() {
        testSupportedCameraOperation(
            supportedCaptureRequestKeys = setOf(CaptureRequest.CONTROL_AWB_REGIONS),
            expectSupportedOperations = setOf(AdapterCameraInfo.CAMERA_OPERATION_AWB_REGION),
        )
    }

    @Test
    fun supportedCameraOperations_torchIsEnabled() {
        testSupportedCameraOperation(
            supportedCaptureRequestKeys =
                setOf(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.FLASH_MODE),
            expectSupportedOperations = setOf(AdapterCameraInfo.CAMERA_OPERATION_TORCH),
        )
    }

    @Test
    fun supportedCameraOperations_flashIsEnabled() {
        testSupportedCameraOperation(
            supportedCaptureRequestKeys =
                setOf(
                    CaptureRequest.CONTROL_AE_MODE,
                    CaptureRequest.CONTROL_AE_PRECAPTURE_TRIGGER,
                ),
            expectSupportedOperations = setOf(AdapterCameraInfo.CAMERA_OPERATION_FLASH),
        )
    }

    @Test
    fun supportedCameraOperations_exposureCompensationIsEnabled() {
        testSupportedCameraOperation(
            supportedCaptureRequestKeys = setOf(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION),
            expectSupportedOperations =
                setOf(AdapterCameraInfo.CAMERA_OPERATION_EXPOSURE_COMPENSATION),
        )
    }

    @Config(minSdk = Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    @Test
    fun supportedCameraOperations_extensionStrengthIsEnabled() {
        testSupportedCameraOperation(
            supportedCaptureRequestKeys = setOf(CaptureRequest.EXTENSION_STRENGTH),
            expectSupportedOperations =
                setOf(AdapterCameraInfo.CAMERA_OPERATION_EXTENSION_STRENGTH),
        )
    }
}
