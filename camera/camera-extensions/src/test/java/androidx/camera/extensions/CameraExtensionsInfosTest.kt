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

package androidx.camera.extensions

import android.hardware.camera2.CameraExtensionCharacteristics
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.os.Build
import android.os.Looper.getMainLooper
import androidx.annotation.RequiresApi
import androidx.camera.core.CameraInfo
import androidx.camera.core.impl.AdapterCameraInfo
import androidx.camera.core.impl.CameraCaptureCallback
import androidx.camera.core.impl.CameraCaptureResult
import androidx.camera.core.impl.CameraExtensionCapabilities
import androidx.camera.core.impl.CameraExtensionMode
import androidx.camera.core.impl.CameraInfoInternal
import androidx.camera.core.impl.CameraSessionLifecycleCallback
import androidx.camera.core.impl.ForwardingCameraInfo
import androidx.camera.testing.fakes.FakeCameraCaptureResult
import androidx.camera.testing.fakes.FakeCameraInfoInternal
import androidx.camera.testing.impl.fakes.FakeCameraConfig
import androidx.camera.testing.impl.fakes.FakeCameraExtensionCapabilities
import androidx.lifecycle.Observer
import com.google.common.truth.Truth.assertThat
import java.util.concurrent.Executor
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.internal.DoNotInstrument

@RunWith(RobolectricTestRunner::class)
@DoNotInstrument
@Config(minSdk = Build.VERSION_CODES.TIRAMISU)
class CameraExtensionsInfosTest {

    @Test
    fun from_nonAdapterCameraInfo_throwsIllegalArgumentException() {
        assertThrows(IllegalArgumentException::class.java) {
            CameraExtensionsInfos.from(mock(CameraInfo::class.java))
        }
        assertThrows(IllegalArgumentException::class.java) {
            CameraExtensionsInfos.from(FakeCameraInfoInternal("0"))
        }
    }

    @Test
    fun from_extensionDisabled_returnsNormalModeInfo() {
        val adapterInfo = AdapterCameraInfo(FakeCameraInfoInternal("0"), FakeCameraConfig())

        val info = CameraExtensionsInfos.from(adapterInfo)

        assertThat(info.isExtensionStrengthAvailable).isFalse()
        assertThat(info.extensionStrength).isNull()
        assertThat(info.isCurrentExtensionModeAvailable).isFalse()
        assertThat(info.currentExtensionMode).isNull()
    }

    @Test
    fun from_keysUnsupported_returnsNormalModeInfo() {
        val capabilities = FakeCameraExtensionCapabilities()
        val adapterInfo = createExtensionAdapterCameraInfo(ExtensionMode.BOKEH, capabilities)

        val info = CameraExtensionsInfos.from(adapterInfo)

        assertThat(info.isExtensionStrengthAvailable).isFalse()
        assertThat(info.extensionStrength).isNull()
        assertThat(info.isCurrentExtensionModeAvailable).isFalse()
        assertThat(info.currentExtensionMode).isNull()
    }

    @Test
    @Config(minSdk = Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    fun from_supportedKeys_cachesInstanceAndAttachesSingleSessionCallbacks() {
        val capabilities =
            FakeCameraExtensionCapabilities(
                availableCaptureRequestKeys = setOf(CaptureRequest.EXTENSION_STRENGTH),
                availableCaptureResultKeys = setOf(CaptureResult.EXTENSION_CURRENT_TYPE),
            )
        val cameraInfo =
            RecordingCameraInfoInternal("0").apply { setActiveExtensionMode(ExtensionMode.HDR) }
        val adapterInfo =
            createExtensionAdapterCameraInfo(ExtensionMode.HDR, capabilities, cameraInfo)

        val info = CameraExtensionsInfos.from(adapterInfo)
        val repeatedInfo = CameraExtensionsInfos.from(adapterInfo)

        assertThat(repeatedInfo).isSameInstanceAs(info)
        assertThat(repeatedInfo.extensionStrength).isSameInstanceAs(info.extensionStrength)
        assertThat(repeatedInfo.currentExtensionMode).isSameInstanceAs(info.currentExtensionMode)
        assertThat(info.isExtensionStrengthAvailable).isTrue()
        assertThat(info.extensionStrength!!.value).isEqualTo(100)
        assertThat(info.isCurrentExtensionModeAvailable).isTrue()
        assertThat(info.currentExtensionMode!!.value).isEqualTo(ExtensionMode.HDR)
        assertThat(cameraInfo.registeredCallbacks).hasSize(1)
        assertThat(cameraInfo.registeredLifecycleCallbacks).hasSize(1)

        val strengthUpdates = mutableListOf<Int>()
        val strengthObserver = Observer<Int> { strengthUpdates.add(it) }
        info.extensionStrength!!.observeForever(strengthObserver)

        val modeUpdates = mutableListOf<Int>()
        val modeObserver = Observer<Int> { modeUpdates.add(it) }
        info.currentExtensionMode!!.observeForever(modeObserver)
        assertThat(cameraInfo.registeredCallbacks).hasSize(1)
        assertThat(cameraInfo.registeredLifecycleCallbacks).hasSize(1)

        info.extensionStrength!!.removeObserver(strengthObserver)
        info.currentExtensionMode!!.removeObserver(modeObserver)
        // Session callbacks stay attached until the session stops so synchronous .value reads work.
        assertThat(cameraInfo.registeredCallbacks).hasSize(1)
        assertThat(cameraInfo.registeredLifecycleCallbacks).hasSize(1)
    }

    @Test
    @Config(minSdk = Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    fun from_sessionStopDetachesCaptureAndSessionStartResumesForActiveObserver() {
        val capabilities =
            FakeCameraExtensionCapabilities(
                availableCaptureRequestKeys = setOf(CaptureRequest.EXTENSION_STRENGTH),
                availableCaptureResultKeys = setOf(CaptureResult.EXTENSION_CURRENT_TYPE),
            )
        val cameraInfo =
            RecordingCameraInfoInternal("0").apply { setActiveExtensionMode(ExtensionMode.HDR) }
        val adapterInfo =
            createExtensionAdapterCameraInfo(ExtensionMode.HDR, capabilities, cameraInfo)
        val info = CameraExtensionsInfos.from(adapterInfo)

        val strengthUpdates = mutableListOf<Int>()
        val modeUpdates = mutableListOf<Int>()
        val strengthObserver = Observer<Int> { strengthUpdates.add(it) }
        val modeObserver = Observer<Int> { modeUpdates.add(it) }
        info.extensionStrength!!.observeForever(strengthObserver)
        info.currentExtensionMode!!.observeForever(modeObserver)

        cameraInfo.dispatchCaptureCompleted(
            captureResultWith(
                strength = 45,
                currentType = CameraExtensionCharacteristics.EXTENSION_NIGHT,
            )
        )
        assertThat(strengthUpdates).containsExactly(100, 45).inOrder()
        assertThat(modeUpdates).containsExactly(ExtensionMode.HDR, ExtensionMode.NIGHT).inOrder()

        // Stopping the session detaches the capture callback while keeping the lifecycle callback.
        cameraInfo.setActiveExtensionMode(CameraExtensionMode.NONE)
        cameraInfo.dispatchSessionStopped()
        assertThat(cameraInfo.registeredCallbacks).isEmpty()
        assertThat(cameraInfo.registeredLifecycleCallbacks).hasSize(1)

        cameraInfo.dispatchCaptureCompleted(
            captureResultWith(
                strength = 80,
                currentType = CameraExtensionCharacteristics.EXTENSION_BOKEH,
            )
        )
        assertThat(strengthUpdates).containsExactly(100, 45).inOrder()
        assertThat(modeUpdates).containsExactly(ExtensionMode.HDR, ExtensionMode.NIGHT).inOrder()

        // Restarting the session re-attaches the capture callback without duplicating registration.
        cameraInfo.setActiveExtensionMode(ExtensionMode.HDR)
        cameraInfo.dispatchSessionStarted()
        cameraInfo.dispatchSessionStarted()
        assertThat(cameraInfo.registeredCallbacks).hasSize(1)
        assertThat(cameraInfo.registeredLifecycleCallbacks).hasSize(1)

        cameraInfo.dispatchCaptureCompleted(
            captureResultWith(
                strength = 80,
                currentType = CameraExtensionCharacteristics.EXTENSION_BOKEH,
            )
        )
        assertThat(strengthUpdates).containsExactly(100, 45, 80).inOrder()
        assertThat(modeUpdates)
            .containsExactly(ExtensionMode.HDR, ExtensionMode.NIGHT, ExtensionMode.BOKEH)
            .inOrder()

        info.extensionStrength!!.removeObserver(strengthObserver)
        info.currentExtensionMode!!.removeObserver(modeObserver)
    }

    @Test
    @Config(minSdk = Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    fun from_updatesValueWithoutObserverAndResumesAfterSessionRestart() {
        val capabilities =
            FakeCameraExtensionCapabilities(
                availableCaptureRequestKeys = setOf(CaptureRequest.EXTENSION_STRENGTH),
                availableCaptureResultKeys = setOf(CaptureResult.EXTENSION_CURRENT_TYPE),
            )
        val cameraInfo =
            RecordingCameraInfoInternal("0").apply { setActiveExtensionMode(ExtensionMode.HDR) }
        val adapterInfo =
            createExtensionAdapterCameraInfo(ExtensionMode.HDR, capabilities, cameraInfo)
        val info = CameraExtensionsInfos.from(adapterInfo)

        // Updates arrive cleanly even when no observer is registered.
        cameraInfo.dispatchCaptureCompleted(
            captureResultWith(
                strength = 45,
                currentType = CameraExtensionCharacteristics.EXTENSION_NIGHT,
            )
        )
        assertThat(info.extensionStrength!!.value).isEqualTo(45)
        assertThat(info.currentExtensionMode!!.value).isEqualTo(ExtensionMode.NIGHT)

        // Stopping the session detaches capture callbacks (keeping lifecycle) and stops updates.
        cameraInfo.setActiveExtensionMode(CameraExtensionMode.NONE)
        cameraInfo.dispatchSessionStopped()
        assertThat(cameraInfo.registeredCallbacks).isEmpty()
        assertThat(cameraInfo.registeredLifecycleCallbacks).hasSize(1)

        cameraInfo.dispatchCaptureCompleted(
            captureResultWith(
                strength = 80,
                currentType = CameraExtensionCharacteristics.EXTENSION_BOKEH,
            )
        )
        assertThat(info.extensionStrength!!.value).isEqualTo(45)
        assertThat(info.currentExtensionMode!!.value).isEqualTo(ExtensionMode.NIGHT)

        // Starting a new session resumes .value updates even without any LiveData observer.
        cameraInfo.setActiveExtensionMode(ExtensionMode.HDR)
        cameraInfo.dispatchSessionStarted()
        assertThat(cameraInfo.registeredCallbacks).hasSize(1)

        cameraInfo.dispatchCaptureCompleted(
            captureResultWith(
                strength = 80,
                currentType = CameraExtensionCharacteristics.EXTENSION_BOKEH,
            )
        )
        assertThat(info.extensionStrength!!.value).isEqualTo(80)
        assertThat(info.currentExtensionMode!!.value).isEqualTo(ExtensionMode.BOKEH)
    }

    @Test
    @Config(minSdk = Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    fun from_rebindSameAdapterAfterSessionStop_resumesUpdatesWithoutObserver() {
        val capabilities =
            FakeCameraExtensionCapabilities(
                availableCaptureRequestKeys = setOf(CaptureRequest.EXTENSION_STRENGTH),
                availableCaptureResultKeys = setOf(CaptureResult.EXTENSION_CURRENT_TYPE),
            )
        val cameraInfo =
            RecordingCameraInfoInternal("0").apply { setActiveExtensionMode(ExtensionMode.HDR) }
        val adapterInfo =
            createExtensionAdapterCameraInfo(ExtensionMode.HDR, capabilities, cameraInfo)
        val info = CameraExtensionsInfos.from(adapterInfo)

        cameraInfo.dispatchCaptureCompleted(
            captureResultWith(
                strength = 50,
                currentType = CameraExtensionCharacteristics.EXTENSION_HDR,
            )
        )
        cameraInfo.setActiveExtensionMode(CameraExtensionMode.NONE)
        cameraInfo.dispatchSessionStopped()
        assertThat(cameraInfo.registeredCallbacks).isEmpty()

        cameraInfo.setActiveExtensionMode(ExtensionMode.HDR)
        val reboundInfo = CameraExtensionsInfos.from(adapterInfo)
        assertThat(reboundInfo).isSameInstanceAs(info)
        assertThat(cameraInfo.registeredCallbacks).hasSize(1)
        assertThat(cameraInfo.registeredLifecycleCallbacks).hasSize(1)

        cameraInfo.dispatchCaptureCompleted(
            captureResultWith(
                strength = 90,
                currentType = CameraExtensionCharacteristics.EXTENSION_NIGHT,
            )
        )
        assertThat(reboundInfo.extensionStrength!!.value).isEqualTo(90)
        assertThat(reboundInfo.currentExtensionMode!!.value).isEqualTo(ExtensionMode.NIGHT)
    }

    @Test
    @Config(minSdk = Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    fun from_readOnlyQueryForOtherModes_doesNotDetachOrHijackActiveSession() {
        val capabilities =
            FakeCameraExtensionCapabilities(
                availableCaptureRequestKeys = setOf(CaptureRequest.EXTENSION_STRENGTH),
                availableCaptureResultKeys = setOf(CaptureResult.EXTENSION_CURRENT_TYPE),
            )
        val cameraInfo =
            RecordingCameraInfoInternal("0").apply { setActiveExtensionMode(ExtensionMode.BOKEH) }
        val bokehAdapterInfo =
            createExtensionAdapterCameraInfo(ExtensionMode.BOKEH, capabilities, cameraInfo)
        val hdrAdapterInfo =
            createExtensionAdapterCameraInfo(ExtensionMode.HDR, capabilities, cameraInfo)
        val normalAdapterInfo = AdapterCameraInfo(cameraInfo, FakeCameraConfig())

        val bokehInfo = CameraExtensionsInfos.from(bokehAdapterInfo)
        val bokehCaptureCallback = cameraInfo.registeredCallbacks.keys.single()
        val bokehLifecycleCallback = cameraInfo.registeredLifecycleCallbacks.keys.single()

        // Read-only queries for Normal or unbound HDR modes must not supersede active BOKEH
        // or attach HDR's capture callback to BOKEH's session.
        val normalInfo = CameraExtensionsInfos.from(normalAdapterInfo)
        val hdrInfo = CameraExtensionsInfos.from(hdrAdapterInfo)

        assertThat(normalInfo.isExtensionStrengthAvailable).isFalse()
        assertThat(hdrInfo).isNotSameInstanceAs(bokehInfo)
        assertThat(cameraInfo.registeredCallbacks.keys).containsExactly(bokehCaptureCallback)
        assertThat(cameraInfo.registeredLifecycleCallbacks).containsKey(bokehLifecycleCallback)

        cameraInfo.dispatchCaptureCompleted(
            captureResultWith(
                strength = 65,
                currentType = CameraExtensionCharacteristics.EXTENSION_BOKEH,
            )
        )
        assertThat(bokehInfo.extensionStrength!!.value).isEqualTo(65)
        assertThat(hdrInfo.extensionStrength!!.value).isEqualTo(100)
        assertThat(hdrInfo.currentExtensionMode!!.value).isEqualTo(ExtensionMode.HDR)
    }

    @Test
    @Config(minSdk = Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    fun from_switchingToNormalOrAnotherMode_detachesAndDoesNotLeakOnRestartOrOnActive() {
        val capabilities =
            FakeCameraExtensionCapabilities(
                availableCaptureRequestKeys = setOf(CaptureRequest.EXTENSION_STRENGTH),
                availableCaptureResultKeys = setOf(CaptureResult.EXTENSION_CURRENT_TYPE),
            )
        val cameraInfo =
            RecordingCameraInfoInternal("0").apply { setActiveExtensionMode(ExtensionMode.BOKEH) }
        val bokehAdapterInfo =
            createExtensionAdapterCameraInfo(ExtensionMode.BOKEH, capabilities, cameraInfo)
        val hdrAdapterInfo =
            createExtensionAdapterCameraInfo(ExtensionMode.HDR, capabilities, cameraInfo)

        val bokehInfo = CameraExtensionsInfos.from(bokehAdapterInfo)
        val bokehCaptureCallback = cameraInfo.registeredCallbacks.keys.single()
        assertThat(cameraInfo.registeredCallbacks).containsKey(bokehCaptureCallback)

        // Switching to Normal mode stops BOKEH and must not re-attach BOKEH on session start.
        cameraInfo.setActiveExtensionMode(CameraExtensionMode.NONE)
        cameraInfo.dispatchSessionStopped()
        cameraInfo.dispatchSessionStarted()
        assertThat(cameraInfo.registeredCallbacks).isEmpty()

        // Calling onActive() on BOKEH while stopped / in Normal mode must not attach capture.
        val strengthUpdates = mutableListOf<Int>()
        val strengthObserver = Observer<Int> { strengthUpdates.add(it) }
        bokehInfo.extensionStrength!!.observeForever(strengthObserver)
        assertThat(cameraInfo.registeredCallbacks).isEmpty()

        // Switching to HDR attaches HDR only (after from(hdrAdapterInfo)) and keeps BOKEH
        // detached across both onSessionStarted() and direct capture result checks.
        val hdrInfo = CameraExtensionsInfos.from(hdrAdapterInfo)
        cameraInfo.setActiveExtensionMode(ExtensionMode.HDR)
        cameraInfo.dispatchSessionStarted()
        assertThat(cameraInfo.registeredCallbacks).hasSize(1)
        assertThat(cameraInfo.registeredCallbacks).doesNotContainKey(bokehCaptureCallback)

        cameraInfo.dispatchCaptureCompleted(
            captureResultWith(
                strength = 35,
                currentType = CameraExtensionCharacteristics.EXTENSION_HDR,
            )
        )
        assertThat(bokehInfo.extensionStrength!!.value).isEqualTo(100)
        assertThat(strengthUpdates).containsExactly(100)
        assertThat(hdrInfo.extensionStrength!!.value).isEqualTo(35)
        assertThat(hdrInfo.currentExtensionMode!!.value).isEqualTo(ExtensionMode.HDR)

        // Mismatched capture result delivered directly to BOKEH callback is also ignored.
        bokehCaptureCallback.onCaptureCompleted(
            0,
            captureResultWith(
                strength = 12,
                currentType = CameraExtensionCharacteristics.EXTENSION_HDR,
            ),
        )
        assertThat(bokehInfo.extensionStrength!!.value).isEqualTo(100)

        // Session error detaches capture callbacks cleanly.
        cameraInfo.dispatchSessionError()
        assertThat(cameraInfo.registeredCallbacks).isEmpty()

        bokehInfo.extensionStrength!!.removeObserver(strengthObserver)
    }

    @Test
    @Config(minSdk = Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    fun from_reactivationAfterSessionStop_retainsLastValueAndReattaches() {
        val capabilities =
            FakeCameraExtensionCapabilities(
                availableCaptureRequestKeys = setOf(CaptureRequest.EXTENSION_STRENGTH),
                availableCaptureResultKeys = setOf(CaptureResult.EXTENSION_CURRENT_TYPE),
            )
        val cameraInfo =
            RecordingCameraInfoInternal("0").apply { setActiveExtensionMode(ExtensionMode.HDR) }
        val adapterInfo =
            createExtensionAdapterCameraInfo(ExtensionMode.HDR, capabilities, cameraInfo)
        val info = CameraExtensionsInfos.from(adapterInfo)

        cameraInfo.dispatchCaptureCompleted(
            captureResultWith(
                strength = 45,
                currentType = CameraExtensionCharacteristics.EXTENSION_NIGHT,
            )
        )
        cameraInfo.setActiveExtensionMode(CameraExtensionMode.NONE)
        cameraInfo.dispatchSessionStopped()
        assertThat(cameraInfo.registeredCallbacks).isEmpty()
        assertThat(cameraInfo.registeredLifecycleCallbacks).hasSize(1)

        // Observing while session is stopped must not re-attach capture callback prematurely.
        val strengthUpdates = mutableListOf<Int>()
        val strengthObserver = Observer<Int> { strengthUpdates.add(it) }
        info.extensionStrength!!.observeForever(strengthObserver)

        assertThat(strengthUpdates).containsExactly(45)
        assertThat(cameraInfo.registeredCallbacks).isEmpty()
        assertThat(cameraInfo.registeredLifecycleCallbacks).hasSize(1)

        cameraInfo.setActiveExtensionMode(ExtensionMode.HDR)
        cameraInfo.dispatchSessionStarted()
        assertThat(cameraInfo.registeredCallbacks).hasSize(1)

        cameraInfo.dispatchCaptureCompleted(
            captureResultWith(
                strength = 75,
                currentType = CameraExtensionCharacteristics.EXTENSION_BOKEH,
            )
        )
        assertThat(strengthUpdates).containsExactly(45, 75).inOrder()
        assertThat(info.currentExtensionMode!!.value).isEqualTo(ExtensionMode.BOKEH)

        info.extensionStrength!!.removeObserver(strengthObserver)
    }

    @Test
    @Config(minSdk = Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    fun from_captureResultUpdates_convertsModeAndIgnoresEyesFreeAndDeduplicates() {
        val capabilities =
            FakeCameraExtensionCapabilities(
                availableCaptureRequestKeys = setOf(CaptureRequest.EXTENSION_STRENGTH),
                availableCaptureResultKeys = setOf(CaptureResult.EXTENSION_CURRENT_TYPE),
            )
        val cameraInfo =
            RecordingCameraInfoInternal("0").apply { setActiveExtensionMode(ExtensionMode.HDR) }
        val adapterInfo =
            createExtensionAdapterCameraInfo(ExtensionMode.HDR, capabilities, cameraInfo)
        val info = CameraExtensionsInfos.from(adapterInfo)

        val strengthUpdates = mutableListOf<Int>()
        val modeUpdates = mutableListOf<Int>()
        val strengthObserver = Observer<Int> { strengthUpdates.add(it) }
        val modeObserver = Observer<Int> { modeUpdates.add(it) }
        info.extensionStrength!!.observeForever(strengthObserver)
        info.currentExtensionMode!!.observeForever(modeObserver)
        assertThat(strengthUpdates).containsExactly(100)
        assertThat(modeUpdates).containsExactly(ExtensionMode.HDR)

        // Null CaptureResult and Eyes-Free Videography (mode 5) should be ignored.
        cameraInfo.dispatchCaptureCompleted(FakeCameraCaptureResult())
        cameraInfo.dispatchCaptureCompleted(captureResultWith(strength = null, currentType = 5))
        assertThat(strengthUpdates).containsExactly(100)
        assertThat(modeUpdates).containsExactly(ExtensionMode.HDR)

        // Initial values repeated should be deduplicated.
        cameraInfo.dispatchCaptureCompleted(
            captureResultWith(
                strength = 100,
                currentType = CameraExtensionCharacteristics.EXTENSION_HDR,
            )
        )
        assertThat(strengthUpdates).containsExactly(100)
        assertThat(modeUpdates).containsExactly(ExtensionMode.HDR)

        // New values notify observers; duplicate subsequent emissions do not.
        cameraInfo.dispatchCaptureCompleted(
            captureResultWith(
                strength = 60,
                currentType = CameraExtensionCharacteristics.EXTENSION_NIGHT,
            )
        )
        cameraInfo.dispatchCaptureCompleted(
            captureResultWith(
                strength = 60,
                currentType = CameraExtensionCharacteristics.EXTENSION_NIGHT,
            )
        )
        assertThat(strengthUpdates).containsExactly(100, 60).inOrder()
        assertThat(modeUpdates).containsExactly(ExtensionMode.HDR, ExtensionMode.NIGHT).inOrder()

        info.extensionStrength!!.removeObserver(strengthObserver)
        info.currentExtensionMode!!.removeObserver(modeObserver)
    }

    private fun createExtensionAdapterCameraInfo(
        extensionMode: Int,
        capabilities: CameraExtensionCapabilities,
        baseInfo: RecordingCameraInfoInternal = RecordingCameraInfoInternal("0"),
    ): AdapterCameraInfo {
        baseInfo.setSupportedExtensions(setOf(extensionMode))
        baseInfo.setCameraExtensionCapabilities(extensionMode, capabilities)
        val config = ExtensionsConfig.create(extensionMode, capabilities)
        return AdapterCameraInfo(baseInfo, config)
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private fun captureResultWith(strength: Int?, currentType: Int?): CameraCaptureResult {
        val captureResult = mock(CaptureResult::class.java)
        `when`(captureResult.get(CaptureResult.EXTENSION_STRENGTH)).thenReturn(strength)
        `when`(captureResult.get(CaptureResult.EXTENSION_CURRENT_TYPE)).thenReturn(currentType)
        return object : CameraCaptureResult by FakeCameraCaptureResult() {
            override fun getCaptureResult(): CaptureResult = captureResult
        }
    }

    private class RecordingCameraInfoInternal(
        private val delegate: FakeCameraInfoInternal = FakeCameraInfoInternal("0")
    ) : ForwardingCameraInfo(delegate) {
        constructor(cameraId: String) : this(FakeCameraInfoInternal(cameraId))

        val registeredCallbacks = LinkedHashMap<CameraCaptureCallback, Executor>()
        val registeredLifecycleCallbacks = LinkedHashMap<CameraSessionLifecycleCallback, Executor>()

        override fun getImplementation(): CameraInfoInternal = this

        fun setSupportedExtensions(extensions: Set<Int>) {
            delegate.setSupportedExtensions(extensions)
        }

        fun setActiveExtensionMode(extensionMode: Int) {
            delegate.setActiveExtensionMode(extensionMode)
        }

        fun setCameraExtensionCapabilities(
            extensionMode: Int,
            capabilities: CameraExtensionCapabilities?,
        ) {
            delegate.setCameraExtensionCapabilities(extensionMode, capabilities)
        }

        override fun addSessionCaptureCallback(
            executor: Executor,
            callback: CameraCaptureCallback,
        ) {
            check(!registeredCallbacks.containsKey(callback)) {
                "$callback was already registered!"
            }
            registeredCallbacks[callback] = executor
        }

        override fun removeSessionCaptureCallback(callback: CameraCaptureCallback) {
            registeredCallbacks.remove(callback)
        }

        override fun addSessionLifecycleCallback(
            executor: Executor,
            callback: CameraSessionLifecycleCallback,
        ) {
            registeredLifecycleCallbacks[callback] = executor
        }

        override fun removeSessionLifecycleCallback(callback: CameraSessionLifecycleCallback) {
            registeredLifecycleCallbacks.remove(callback)
        }

        fun dispatchCaptureCompleted(result: CameraCaptureResult) {
            registeredCallbacks.entries.toList().forEach { (callback, executor) ->
                executor.execute { callback.onCaptureCompleted(0, result) }
            }
            shadowOf(getMainLooper()).idle()
        }

        fun dispatchSessionStarted() {
            registeredLifecycleCallbacks.entries.toList().forEach { (callback, executor) ->
                executor.execute { callback.onSessionStarted() }
            }
            shadowOf(getMainLooper()).idle()
        }

        fun dispatchSessionStopped() {
            registeredLifecycleCallbacks.entries.toList().forEach { (callback, executor) ->
                executor.execute { callback.onSessionStopped() }
            }
            shadowOf(getMainLooper()).idle()
        }

        fun dispatchSessionError() {
            registeredLifecycleCallbacks.entries.toList().forEach { (callback, executor) ->
                executor.execute { callback.onSessionError() }
            }
            shadowOf(getMainLooper()).idle()
        }
    }
}
