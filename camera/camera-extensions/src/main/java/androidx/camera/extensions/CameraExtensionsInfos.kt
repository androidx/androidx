/*
 * Copyright 2024 The Android Open Source Project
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

package androidx.camera.extensions

import android.hardware.camera2.CaptureResult
import android.os.Build
import androidx.annotation.GuardedBy
import androidx.camera.core.CameraInfo
import androidx.camera.core.impl.AdapterCameraInfo
import androidx.camera.core.impl.CameraCaptureCallback
import androidx.camera.core.impl.CameraCaptureResult
import androidx.camera.core.impl.CameraInfoInternal
import androidx.camera.core.impl.CameraSessionLifecycleCallback
import androidx.camera.core.impl.utils.executor.CameraXExecutors
import androidx.camera.extensions.internal.Camera2ExtensionsUtil
import androidx.core.util.Preconditions
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import java.lang.ref.WeakReference
import java.util.WeakHashMap
import java.util.concurrent.atomic.AtomicBoolean

/** Utility methods for operating on [CameraExtensionsInfo] instances. */
internal object CameraExtensionsInfos {
    private const val INITIAL_EXTENSION_STRENGTH = 100

    private val NORMAL_MODE_CAMERA_EXTENSIONS_INFO = object : CameraExtensionsInfo {}
    private val cacheLock = Any()

    @GuardedBy("cacheLock")
    private val cachedInfos = WeakHashMap<AdapterCameraInfo, ExtensionInfoState>()

    /** Returns a [CameraExtensionsInfo] instance converted from a [CameraInfo] object. */
    fun from(cameraInfo: CameraInfo): CameraExtensionsInfo {
        Preconditions.checkArgument(
            cameraInfo is AdapterCameraInfo,
            "The input camera info must be an instance retrieved from the camera that is returned " +
                "by invoking CameraProvider#bindToLifecycle() with an extension enabled camera " +
                "selector.",
        )

        val adapterCameraInfo = cameraInfo as AdapterCameraInfo
        val capabilities =
            if (adapterCameraInfo.cameraConfig.isExtensionEnabled) {
                adapterCameraInfo.extensionCapabilities
            } else {
                null
            }
        val strengthAvailable = capabilities?.isExtensionStrengthSupported() == true
        val currentModeAvailable = capabilities?.isCurrentExtensionModeSupported() == true
        if (!strengthAvailable && !currentModeAvailable) {
            return NORMAL_MODE_CAMERA_EXTENSIONS_INFO
        }

        val state =
            synchronized(cacheLock) {
                cachedInfos.getOrPut(adapterCameraInfo) {
                    ExtensionInfoState(
                        baseCameraInfo = adapterCameraInfo.implementation,
                        extensionMode = adapterCameraInfo.extensionMode,
                        strengthAvailable = strengthAvailable,
                        currentModeAvailable = currentModeAvailable,
                    )
                }
            }
        state.ensureAttached()
        return state
    }

    private class ExtensionInfoState(
        private val baseCameraInfo: CameraInfoInternal,
        private val extensionMode: Int,
        private val strengthAvailable: Boolean,
        private val currentModeAvailable: Boolean,
    ) : CameraExtensionsInfo {
        private val valueLock = Any()

        @GuardedBy("valueLock") private var extensionStrengthValue = INITIAL_EXTENSION_STRENGTH

        @GuardedBy("valueLock") private var currentExtensionModeValue = extensionMode

        private val attachLock = Any()

        @GuardedBy("attachLock") private var isLifecycleAttached = false

        // Mutated strictly under attachLock; read lock-free in onCaptureCompleted().
        private val isCaptureAttached = AtomicBoolean(false)

        private val captureCallback = WeakCaptureCallback(WeakReference(this), baseCameraInfo)
        private val lifecycleCallback =
            WeakLifecycleCallback(WeakReference(this), baseCameraInfo, captureCallback)

        private val strengthLiveData: MutableLiveData<Int>? =
            if (strengthAvailable) {
                ExtensionLiveData(INITIAL_EXTENSION_STRENGTH, ::ensureAttached)
            } else {
                null
            }

        private val currentModeLiveData: MutableLiveData<Int>? =
            if (currentModeAvailable) {
                ExtensionLiveData(extensionMode, ::ensureAttached)
            } else {
                null
            }

        override fun isExtensionStrengthAvailable(): Boolean = strengthAvailable

        override fun getExtensionStrength(): LiveData<Int>? = strengthLiveData

        override fun isCurrentExtensionModeAvailable(): Boolean = currentModeAvailable

        override fun getCurrentExtensionMode(): LiveData<Int>? = currentModeLiveData

        fun ensureAttached() {
            synchronized(attachLock) {
                attachLifecycleCallbackLocked()
                if (baseCameraInfo.activeExtensionMode == extensionMode) {
                    attachCaptureCallbackLocked()
                } else {
                    detachCaptureCallbackLocked()
                }
            }
        }

        fun onSessionStarted() {
            synchronized(attachLock) {
                if (baseCameraInfo.activeExtensionMode == extensionMode) {
                    attachCaptureCallbackLocked()
                } else {
                    detachCaptureCallbackLocked()
                }
            }
        }

        fun onSessionStopped() {
            synchronized(attachLock) { detachCaptureCallbackLocked() }
        }

        @GuardedBy("attachLock")
        private fun attachLifecycleCallbackLocked() {
            if (isLifecycleAttached) {
                return
            }
            isLifecycleAttached = true
            try {
                baseCameraInfo.addSessionLifecycleCallback(
                    CameraXExecutors.directExecutor(),
                    lifecycleCallback,
                )
            } catch (t: Throwable) {
                isLifecycleAttached = false
                throw t
            }
        }

        @GuardedBy("attachLock")
        private fun attachCaptureCallbackLocked() {
            if (!isCaptureAttached.compareAndSet(false, true)) {
                return
            }
            try {
                baseCameraInfo.addSessionCaptureCallback(
                    CameraXExecutors.directExecutor(),
                    captureCallback,
                )
            } catch (t: Throwable) {
                isCaptureAttached.set(false)
                throw t
            }
        }

        @GuardedBy("attachLock")
        private fun detachCaptureCallbackLocked() {
            if (!isCaptureAttached.compareAndSet(true, false)) {
                return
            }
            baseCameraInfo.removeSessionCaptureCallback(captureCallback)
        }

        fun onCaptureCompleted(cameraCaptureResult: CameraCaptureResult) {
            if (
                !isCaptureAttached.get() ||
                    baseCameraInfo.activeExtensionMode != extensionMode ||
                    Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE
            ) {
                return
            }
            val captureResult = cameraCaptureResult.captureResult ?: return
            if (strengthLiveData != null) {
                captureResult.get(CaptureResult.EXTENSION_STRENGTH)?.let { strength ->
                    synchronized(valueLock) {
                        if (extensionStrengthValue != strength) {
                            extensionStrengthValue = strength
                            strengthLiveData.postValue(strength)
                        }
                    }
                }
            }
            if (currentModeLiveData != null) {
                captureResult.get(CaptureResult.EXTENSION_CURRENT_TYPE)?.let { camera2Mode ->
                    Camera2ExtensionsUtil.convertCamera2ModeToCameraXMode(camera2Mode)?.let {
                        cameraXMode ->
                        synchronized(valueLock) {
                            if (currentExtensionModeValue != cameraXMode) {
                                currentExtensionModeValue = cameraXMode
                                currentModeLiveData.postValue(cameraXMode)
                            }
                        }
                    }
                }
            }
        }
    }

    private class ExtensionLiveData(
        initialValue: Int,
        private val onActiveCallback: () -> Unit,
    ) : MutableLiveData<Int>(initialValue) {
        override fun onActive() {
            super.onActive()
            onActiveCallback()
        }
    }

    private class WeakCaptureCallback(
        private val stateRef: WeakReference<ExtensionInfoState>,
        private val cameraInfo: CameraInfoInternal,
    ) : CameraCaptureCallback() {
        override fun onCaptureCompleted(
            captureConfigId: Int,
            cameraCaptureResult: CameraCaptureResult,
        ) {
            val state = stateRef.get()
            if (state == null) {
                cameraInfo.removeSessionCaptureCallback(this)
                return
            }
            state.onCaptureCompleted(cameraCaptureResult)
        }
    }

    private class WeakLifecycleCallback(
        private val stateRef: WeakReference<ExtensionInfoState>,
        private val cameraInfo: CameraInfoInternal,
        private val captureCallback: CameraCaptureCallback,
    ) : CameraSessionLifecycleCallback() {
        private fun unregisterIfCollected(): ExtensionInfoState? {
            val state = stateRef.get()
            if (state == null) {
                cameraInfo.removeSessionLifecycleCallback(this)
                cameraInfo.removeSessionCaptureCallback(captureCallback)
            }
            return state
        }

        override fun onSessionStarted() {
            unregisterIfCollected()?.onSessionStarted()
        }

        override fun onSessionStopped() {
            unregisterIfCollected()?.onSessionStopped()
        }

        override fun onSessionError() {
            unregisterIfCollected()?.onSessionStopped()
        }
    }
}
