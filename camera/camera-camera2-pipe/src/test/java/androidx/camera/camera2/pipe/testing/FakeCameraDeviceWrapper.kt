/*
 * Copyright 2021 The Android Open Source Project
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

package androidx.camera.camera2.pipe.testing

import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.TotalCaptureResult
import android.hardware.camera2.params.InputConfiguration
import android.view.Surface
import androidx.annotation.RequiresApi
import androidx.camera.camera2.pipe.AudioRestrictionMode
import androidx.camera.camera2.pipe.RequestTemplate
import androidx.camera.camera2.pipe.compat.CameraCaptureSessionWrapper
import androidx.camera.camera2.pipe.compat.CameraDeviceWrapper
import androidx.camera.camera2.pipe.compat.CameraExtensionSessionWrapper
import androidx.camera.camera2.pipe.compat.ExtensionSessionConfigData
import androidx.camera.camera2.pipe.compat.InputConfigData
import androidx.camera.camera2.pipe.compat.OutputConfigurationWrapper
import androidx.camera.camera2.pipe.compat.SessionConfigData
import androidx.camera.common.CameraId
import java.lang.Class

/** Fake implementation of [CameraDeviceWrapper] for tests. */
internal class FakeCameraDeviceWrapper(
    val fakeCamera: RobolectricCameras.FakeCamera,
    /**
     * Whether [createFakeCaptureSession] automatically invokes
     * [CameraCaptureSessionWrapper.StateCallback.onConfigured] (and
     * [CameraCaptureSessionWrapper.StateCallback.onClosed] if closed during configuration).
     */
    var autoConfigureCaptureSession: Boolean = false,
) : CameraDeviceWrapper {
    override val cameraId: CameraId
        get() = fakeCamera.cameraId

    /** Last session state callback passed to [createFakeCaptureSession]. */
    var currentStateCallback: CameraCaptureSessionWrapper.StateCallback? = null

    /** Last extension session state callback passed to [createFakeExtensionSession]. */
    var currentExtensionStateCallback: CameraExtensionSessionWrapper.StateCallback? = null

    /** Most recently created [FakeCaptureSessionWrapper]. */
    var currentSession: FakeCaptureSessionWrapper? = null

    /** Whether [onDeviceClosing] was invoked on this wrapper. */
    var deviceClosingInvoked = false
        private set

    /** Whether [onDeviceClosed] was invoked on this wrapper. */
    var deviceClosedInvoked = false
        private set

    /** Physical camera IDs passed to the most recent [createCaptureRequest] call. */
    var lastPhysicalCameraIds: Set<CameraId> = emptySet()
        private set

    override fun createCaptureRequest(template: RequestTemplate): CaptureRequest.Builder {
        lastPhysicalCameraIds = emptySet()
        return fakeCamera.cameraDevice.createCaptureRequest(template.value)
    }

    override fun createCaptureRequest(
        template: RequestTemplate,
        physicalCameraIds: Set<CameraId>,
    ): CaptureRequest.Builder {
        lastPhysicalCameraIds = physicalCameraIds.toSet()
        // Robolectric's ShadowCameraDeviceImpl only shadows single-arg createCaptureRequest(int);
        // calling the 2-arg overload invokes the real CameraDeviceImpl where mRemoteDevice is null.
        return fakeCamera.cameraDevice.createCaptureRequest(template.value)
    }

    override fun createReprocessCaptureRequest(
        inputResult: TotalCaptureResult
    ): CaptureRequest.Builder {
        // Robolectric's CameraDeviceImpl.createReprocessCaptureRequest copies hidden native
        // metadata from TotalCaptureResult, which is null on test doubles.
        return fakeCamera.cameraDevice.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE)
    }

    override fun createCaptureSession(
        outputs: List<Surface>,
        stateCallback: CameraCaptureSessionWrapper.StateCallback,
    ): Boolean {
        createFakeCaptureSession(stateCallback)
        return true
    }

    override fun createCaptureSession(config: SessionConfigData): Boolean {
        createFakeCaptureSession(config.stateCallback)
        return true
    }

    override fun createReprocessableCaptureSession(
        input: InputConfiguration,
        outputs: List<Surface>,
        stateCallback: CameraCaptureSessionWrapper.StateCallback,
    ): Boolean {
        createFakeCaptureSession(stateCallback)
        return true
    }

    override fun createConstrainedHighSpeedCaptureSession(
        outputs: List<Surface>,
        stateCallback: CameraCaptureSessionWrapper.StateCallback,
    ): Boolean {
        createFakeCaptureSession(stateCallback)
        return true
    }

    override fun createCaptureSessionByOutputConfigurations(
        outputConfigurations: List<OutputConfigurationWrapper>,
        stateCallback: CameraCaptureSessionWrapper.StateCallback,
    ): Boolean {
        createFakeCaptureSession(stateCallback)
        return true
    }

    override fun createReprocessableCaptureSessionByConfigurations(
        inputConfig: InputConfigData,
        outputs: List<OutputConfigurationWrapper>,
        stateCallback: CameraCaptureSessionWrapper.StateCallback,
    ): Boolean {
        createFakeCaptureSession(stateCallback)
        return true
    }

    override fun createExtensionSession(config: ExtensionSessionConfigData): Boolean {
        createFakeExtensionSession(config.extensionStateCallback)
        return true
    }

    @RequiresApi(30)
    override fun getCameraAudioRestriction(): AudioRestrictionMode {
        return AudioRestrictionMode(fakeCamera.cameraDevice.cameraAudioRestriction)
    }

    @RequiresApi(30)
    override fun onCameraAudioRestrictionUpdated(mode: AudioRestrictionMode) {
        fakeCamera.cameraDevice.cameraAudioRestriction = mode.value
    }

    override fun onDeviceClosing() {
        deviceClosingInvoked = true
        currentStateCallback?.onSessionDisconnected()
        currentExtensionStateCallback?.onSessionDisconnected()
    }

    override fun onDeviceClosed() {
        deviceClosedInvoked = true
        currentStateCallback?.onSessionFinalized()
        currentExtensionStateCallback?.onSessionFinalized()
    }

    fun createFakeCaptureSession(
        stateCallback: CameraCaptureSessionWrapper.StateCallback? = null
    ): FakeCaptureSessionWrapper {
        val nextSession = FakeCaptureSessionWrapper(this)
        currentSession = nextSession
        currentStateCallback = stateCallback
        if (autoConfigureCaptureSession) {
            stateCallback?.onConfigured(nextSession)
            if (nextSession.closed) {
                stateCallback?.onClosed(nextSession)
            }
        }
        return nextSession
    }

    private fun createFakeExtensionSession(
        stateCallback: CameraExtensionSessionWrapper.StateCallback? = null
    ): FakeCaptureSessionWrapper {
        val nextSession = FakeCaptureSessionWrapper(this)
        currentSession = nextSession
        currentExtensionStateCallback = stateCallback
        return nextSession
    }

    @Suppress("UNCHECKED_CAST")
    override fun <T : Any> unwrapAs(type: Class<T>): T? =
        when (type) {
            CameraDevice::class.java -> fakeCamera.cameraDevice as T
            else -> null
        }
}
