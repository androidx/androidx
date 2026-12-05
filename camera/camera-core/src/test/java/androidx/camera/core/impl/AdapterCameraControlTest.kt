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

package androidx.camera.core.impl

import android.hardware.camera2.CaptureRequest
import android.os.Build
import android.util.Range
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.SurfaceOrientedMeteringPointFactory
import androidx.camera.testing.fakes.FakeCameraControl
import androidx.camera.testing.impl.fakes.FakeCameraConfig
import androidx.camera.testing.impl.fakes.FakeCameraExtensionCapabilities
import androidx.camera.testing.impl.fakes.FakeSessionProcessor
import com.google.common.truth.Truth.assertThat
import java.util.concurrent.ExecutionException
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.internal.DoNotInstrument

@RunWith(RobolectricTestRunner::class)
@DoNotInstrument
@Config(minSdk = 24)
class AdapterCameraControlTest {

    @Test
    fun getExtensionMode_returnsConfiguredExtensionMode() {
        val delegate = FakeCameraControl()
        val adapterControl =
            AdapterCameraControl(
                delegate,
                FakeCameraExtensionCapabilities(),
                FakeCameraConfig(extensionMode = CameraExtensionMode.BOKEH),
            )

        assertThat(adapterControl.extensionMode).isEqualTo(CameraExtensionMode.BOKEH)
        assertThat(adapterControl.isExtensionEnabled).isTrue()
    }

    @Test
    fun nativeExtensionMode_gatesOperationsAgainstCapabilities() {
        val delegate = FakeCameraControl()
        val capabilities =
            FakeCameraExtensionCapabilities(
                supportedCameraOperations =
                    setOf(
                        AdapterCameraInfo.CAMERA_OPERATION_ZOOM,
                        AdapterCameraInfo.CAMERA_OPERATION_AUTO_FOCUS,
                        AdapterCameraInfo.CAMERA_OPERATION_AF_REGION,
                    ),
                extensionZoomRange = Range(1.5f, 3.0f),
            )
        val adapterControl =
            AdapterCameraControl(
                delegate,
                capabilities,
                FakeCameraConfig(extensionMode = CameraExtensionMode.BOKEH),
            )

        // Torch and exposure compensation are omitted from supportedCameraOperations.
        val torchException =
            assertThrows(ExecutionException::class.java) {
                adapterControl.enableTorch(true).get()
            }
        assertThat(torchException).hasCauseThat().isInstanceOf(IllegalStateException::class.java)

        val evException =
            assertThrows(ExecutionException::class.java) {
                adapterControl.setExposureCompensationIndex(1).get()
            }
        assertThat(evException).hasCauseThat().isInstanceOf(IllegalStateException::class.java)

        // Zoom is supported and constrained by extensionZoomRange.
        val lowZoomException =
            assertThrows(ExecutionException::class.java) {
                adapterControl.setZoomRatio(1.0f).get()
            }
        assertThat(lowZoomException)
            .hasCauseThat()
            .isInstanceOf(IllegalArgumentException::class.java)

        adapterControl.setZoomRatio(2.0f).get()
        assertThat(delegate.zoomRatio).isEqualTo(2.0f)

        val badLinearZoom =
            assertThrows(ExecutionException::class.java) {
                adapterControl.setLinearZoom(1.5f).get()
            }
        assertThat(badLinearZoom).hasCauseThat().isInstanceOf(IllegalArgumentException::class.java)

        adapterControl.setLinearZoom(1.0f).get()
        assertThat(delegate.zoomRatio).isEqualTo(3.0f)

        // AE-only focus metering fails because AE_REGION is unsupported.
        val point = SurfaceOrientedMeteringPointFactory(1f, 1f).createPoint(0.5f, 0.5f)
        val aeAction = FocusMeteringAction.Builder(point, FocusMeteringAction.FLAG_AE).build()
        val aeException =
            assertThrows(ExecutionException::class.java) {
                adapterControl.startFocusAndMetering(aeAction).get()
            }
        assertThat(aeException).hasCauseThat().isInstanceOf(IllegalStateException::class.java)

        // Combined AF + AE keeps AF and strips AE before forwarding.
        val combinedAction =
            FocusMeteringAction.Builder(
                    point,
                    FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE,
                )
                .build()
        adapterControl.startFocusAndMetering(combinedAction).get()
        val submittedAction = delegate.lastSubmittedFocusMeteringAction!!
        assertThat(submittedAction.meteringPointsAf).hasSize(1)
        assertThat(submittedAction.meteringPointsAe).isEmpty()
    }

    @Test
    @Config(minSdk = Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    fun setExtensionStrength_delegatesOnlyWhenEnabledModeMatchesAndSupported() {
        val delegate = FakeCameraControl()
        val supportedControl =
            AdapterCameraControl(
                delegate,
                FakeCameraExtensionCapabilities(
                    availableCaptureRequestKeys = setOf(CaptureRequest.EXTENSION_STRENGTH)
                ),
                FakeCameraConfig(extensionMode = CameraExtensionMode.BOKEH),
            )
        supportedControl.setExtensionStrength(75)
        assertThat(delegate.lastExtensionMode).isEqualTo(CameraExtensionMode.BOKEH)
        assertThat(delegate.lastExtensionStrength).isEqualTo(75)

        // Mismatched target mode must not forward to the underlying camera control.
        val mismatchedDelegate = FakeCameraControl()
        val mismatchedControl =
            AdapterCameraControl(
                mismatchedDelegate,
                FakeCameraExtensionCapabilities(
                    availableCaptureRequestKeys = setOf(CaptureRequest.EXTENSION_STRENGTH)
                ),
                FakeCameraConfig(extensionMode = CameraExtensionMode.BOKEH),
            )
        mismatchedControl.setExtensionStrength(CameraExtensionMode.HDR, 50)
        assertThat(mismatchedDelegate.lastExtensionStrength).isNull()

        val unsupportedDelegate = FakeCameraControl()
        val unsupportedControl =
            AdapterCameraControl(
                unsupportedDelegate,
                FakeCameraExtensionCapabilities(),
                FakeCameraConfig(extensionMode = CameraExtensionMode.BOKEH),
            )
        unsupportedControl.setExtensionStrength(75)
        assertThat(unsupportedDelegate.lastExtensionStrength).isNull()

        val nullCapabilitiesDelegate = FakeCameraControl()
        val nullCapabilitiesControl =
            AdapterCameraControl(
                nullCapabilitiesDelegate,
                null,
                FakeCameraConfig(extensionMode = CameraExtensionMode.BOKEH),
            )
        nullCapabilitiesControl.setExtensionStrength(75)
        assertThat(nullCapabilitiesDelegate.lastExtensionStrength).isNull()

        val disabledDelegate = FakeCameraControl()
        val disabledControl =
            AdapterCameraControl(
                disabledDelegate,
                FakeCameraExtensionCapabilities(
                    availableCaptureRequestKeys = setOf(CaptureRequest.EXTENSION_STRENGTH)
                ),
                FakeCameraConfig(extensionMode = CameraExtensionMode.NONE),
            )
        disabledControl.setExtensionStrength(75)
        assertThat(disabledDelegate.lastExtensionStrength).isNull()

        val sessionProcessorSupportedDelegate = FakeCameraControl()
        val sessionProcessorSupportedControl =
            AdapterCameraControl(
                sessionProcessorSupportedDelegate,
                null,
                FakeCameraConfig(
                    sessionProcessor =
                        FakeSessionProcessor(
                            supportedCameraOperations =
                                setOf(AdapterCameraInfo.CAMERA_OPERATION_EXTENSION_STRENGTH)
                        ),
                    extensionMode = CameraExtensionMode.BOKEH,
                ),
            )
        sessionProcessorSupportedControl.setExtensionStrength(CameraExtensionMode.HDR, 50)
        assertThat(sessionProcessorSupportedDelegate.lastExtensionStrength).isNull()

        sessionProcessorSupportedControl.setExtensionStrength(CameraExtensionMode.BOKEH, 60)
        assertThat(sessionProcessorSupportedDelegate.lastExtensionMode)
            .isEqualTo(CameraExtensionMode.BOKEH)
        assertThat(sessionProcessorSupportedDelegate.lastExtensionStrength).isEqualTo(60)

        val sessionProcessorUnsupportedDelegate = FakeCameraControl()
        val sessionProcessorUnsupportedControl =
            AdapterCameraControl(
                sessionProcessorUnsupportedDelegate,
                FakeCameraExtensionCapabilities(
                    availableCaptureRequestKeys = setOf(CaptureRequest.EXTENSION_STRENGTH)
                ),
                FakeCameraConfig(
                    sessionProcessor = FakeSessionProcessor(supportedCameraOperations = emptySet()),
                    extensionMode = CameraExtensionMode.BOKEH,
                ),
            )
        sessionProcessorUnsupportedControl.setExtensionStrength(CameraExtensionMode.BOKEH, 60)
        assertThat(sessionProcessorUnsupportedDelegate.lastExtensionStrength).isNull()
    }

    @Test
    fun sessionProcessorTakesPrecedenceOverExtensionMode_duringDualTransition() {
        val delegate = FakeCameraControl()
        val sessionProcessor =
            FakeSessionProcessor(
                supportedCameraOperations = setOf(AdapterCameraInfo.CAMERA_OPERATION_TORCH)
            )
        val capabilities =
            FakeCameraExtensionCapabilities(
                supportedCameraOperations = setOf(AdapterCameraInfo.CAMERA_OPERATION_ZOOM)
            )
        val adapterControl =
            AdapterCameraControl(
                delegate,
                capabilities,
                FakeCameraConfig(
                    sessionProcessor = sessionProcessor,
                    extensionMode = CameraExtensionMode.BOKEH,
                ),
            )

        adapterControl.enableTorch(true).get()
        assertThat(delegate.torchEnabled).isTrue()

        assertThrows(ExecutionException::class.java) {
                adapterControl.setZoomRatio(1.0f).get()
            }
            .also { assertThat(it).hasCauseThat().isInstanceOf(IllegalStateException::class.java) }
    }

    @Test
    fun nativeExtensionEnabled_withNullCapabilities_rejectsOperationsAndClampsFocusMetering() {
        val delegate = FakeCameraControl()
        val adapterControl =
            AdapterCameraControl(
                delegate,
                null,
                FakeCameraConfig(extensionMode = CameraExtensionMode.BOKEH),
            )
        val point = SurfaceOrientedMeteringPointFactory(1.0f, 1.0f).createPoint(0.5f, 0.5f)
        val action = FocusMeteringAction.Builder(point, FocusMeteringAction.FLAG_AF).build()

        val torchException =
            assertThrows(ExecutionException::class.java) { adapterControl.enableTorch(true).get() }
        assertThat(torchException).hasCauseThat().isInstanceOf(IllegalStateException::class.java)

        val zoomException =
            assertThrows(ExecutionException::class.java) {
                adapterControl.setZoomRatio(1.0f).get()
            }
        assertThat(zoomException).hasCauseThat().isInstanceOf(IllegalStateException::class.java)

        val linearZoomException =
            assertThrows(ExecutionException::class.java) {
                adapterControl.setLinearZoom(0.5f).get()
            }
        assertThat(linearZoomException)
            .hasCauseThat()
            .isInstanceOf(IllegalStateException::class.java)

        val evException =
            assertThrows(ExecutionException::class.java) {
                adapterControl.setExposureCompensationIndex(1).get()
            }
        assertThat(evException).hasCauseThat().isInstanceOf(IllegalStateException::class.java)

        val focusException =
            assertThrows(ExecutionException::class.java) {
                adapterControl.startFocusAndMetering(action).get()
            }
        assertThat(focusException).hasCauseThat().isInstanceOf(IllegalStateException::class.java)
    }

    @Test
    fun setExtensionStrength_withSessionProcessorAndNoneMode_isIgnored() {
        val delegate = FakeCameraControl()
        val sessionProcessor =
            FakeSessionProcessor(
                supportedCameraOperations =
                    setOf(AdapterCameraInfo.CAMERA_OPERATION_EXTENSION_STRENGTH)
            )
        val adapterControl =
            AdapterCameraControl(
                delegate,
                null,
                FakeCameraConfig(
                    sessionProcessor = sessionProcessor,
                    extensionMode = CameraExtensionMode.BOKEH,
                ),
            )

        adapterControl.setExtensionStrength(CameraExtensionMode.NONE, 50)
        assertThat(delegate.lastExtensionStrength).isNull()
    }
}
