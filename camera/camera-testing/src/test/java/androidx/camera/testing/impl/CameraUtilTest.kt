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

package androidx.camera.testing.impl

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import androidx.camera.core.CameraSelector
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.Description
import org.junit.runner.RunWith
import org.junit.runners.model.Statement
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.annotation.internal.DoNotInstrument
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowCameraCharacteristics
import org.robolectric.shadows.ShadowCameraDeviceImpl
import org.robolectric.shadows.ShadowCameraManager
import org.robolectric.shadows.ShadowLog
import org.robolectric.util.ReflectionHelpers

@RunWith(RobolectricTestRunner::class)
@DoNotInstrument
@Config(sdk = [Config.TARGET_SDK])
class CameraUtilTest {

    @After
    fun tearDown() {
        InterceptingCameraManagerShadow.reset()
    }

    @Test
    fun postTestCameraAvailability_continuesToNextLensFacingWhenPreviousMissing() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        val frontCharacteristics = ShadowCameraCharacteristics.newCameraCharacteristics()
        shadowOf(frontCharacteristics).apply {
            set(CameraCharacteristics.LENS_FACING, CameraCharacteristics.LENS_FACING_FRONT)
            set(
                CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES,
                intArrayOf(CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_BACKWARD_COMPATIBLE),
            )
        }
        // Register only a front camera; LENS_FACING_BACK is absent.
        shadowOf(cameraManager).addCamera("1", frontCharacteristics)
        ShadowLog.clear()

        val events = mutableListOf<String>()
        val rule =
            CameraUtil.PostTestCameraAvailability(
                listOf(CameraSelector.LENS_FACING_BACK, CameraSelector.LENS_FACING_FRONT),
                /* timeoutPerCameraMillis= */ 50,
            )

        rule
            .apply(
                object : Statement() {
                    override fun evaluate() {
                        events.add("testBody")
                    }
                },
                Description.EMPTY,
            )
            .evaluate()

        assertThat(events).containsExactly("testBody")
        val logs = ShadowLog.getLogsForTag("CameraUtil").map { it.msg }
        assertThat(logs.any { it.contains("Waiting for camera[1] to be available!") }).isTrue()
    }

    @Test
    @Config(shadows = [InterceptingCameraManagerShadow::class])
    fun cameraDeviceHolder_syncThrow_propagatesCauseAndQuitsHandlerThread() {
        val syncFailure =
            NullPointerException(
                "Attempt to invoke virtual method 'int java.lang.String.length()' on a null object"
            )
        InterceptingCameraManagerShadow.openHandler = { _, _, _ -> throw syncFailure }

        val cameraManager = getCameraManager()
        val thrown =
            assertThrows(ExecutionException::class.java) {
                CameraUtil.CameraDeviceHolder(cameraManager, "0", null)
            }

        assertThat(thrown.cause).isSameInstanceAs(syncFailure)
        val handlerThread = requireNotNull(InterceptingCameraManagerShadow.lastHandlerThread.get())
        handlerThread.join(2_000)
        assertThat(handlerThread.isAlive).isFalse()
    }

    @Test
    @Config(
        shadows = [InterceptingCameraManagerShadow::class, InterceptingCameraDeviceShadow::class]
    )
    fun cameraDeviceHolder_asyncOnError_propagatesErrorAndQuitsAfterOnClosed() {
        val deviceClosedLatch = CountDownLatch(1)
        val extraOnErrorCount = AtomicInteger(0)
        val extraOnClosedLatch = CountDownLatch(1)
        val pendingOnClosed = AtomicReference<Runnable>()

        InterceptingCameraManagerShadow.openHandler = { cameraId, callback, handler ->
            val fakeDevice = newFakeCameraDevice(cameraId)
            val shadowDevice = Shadow.extract<InterceptingCameraDeviceShadow>(fakeDevice)
            shadowDevice.onCloseAction = {
                pendingOnClosed.set(Runnable { handler.post { callback.onClosed(fakeDevice) } })
                deviceClosedLatch.countDown()
            }
            handler.post {
                callback.onError(fakeDevice, CameraDevice.StateCallback.ERROR_CAMERA_IN_USE)
            }
        }

        val extraCallback =
            object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {}

                override fun onDisconnected(camera: CameraDevice) {}

                override fun onError(camera: CameraDevice, error: Int) {
                    extraOnErrorCount.incrementAndGet()
                }

                override fun onClosed(camera: CameraDevice) {
                    extraOnClosedLatch.countDown()
                }
            }

        val thrown =
            assertThrows(ExecutionException::class.java) {
                CameraUtil.CameraDeviceHolder(getCameraManager(), "0", extraCallback)
            }

        assertThat(thrown.cause).isInstanceOf(RuntimeException::class.java)
        assertThat(thrown.cause?.message).contains("error code: 1")
        assertThat(extraOnErrorCount.get()).isEqualTo(1)
        assertThat(deviceClosedLatch.await(2, TimeUnit.SECONDS)).isTrue()

        val handlerThread = requireNotNull(InterceptingCameraManagerShadow.lastHandlerThread.get())
        // HandlerThread must still be alive so the pending onClosed callback is not dropped.
        assertThat(handlerThread.isAlive).isTrue()
        requireNotNull(pendingOnClosed.get()).run()
        assertThat(extraOnClosedLatch.await(2, TimeUnit.SECONDS)).isTrue()
        handlerThread.join(2_000)
        assertThat(handlerThread.isAlive).isFalse()
    }

    @Test
    @Config(
        shadows = [InterceptingCameraManagerShadow::class, InterceptingCameraDeviceShadow::class]
    )
    fun cameraDeviceHolder_timeoutThenLateOnOpened_closesDeviceAndQuitsHandlerThread() {
        val capturedCallback = AtomicReference<CameraDevice.StateCallback>()
        val capturedHandler = AtomicReference<Handler>()
        val lateDeviceClosedLatch = CountDownLatch(1)

        InterceptingCameraManagerShadow.openHandler = { _, callback, handler ->
            capturedCallback.set(callback)
            capturedHandler.set(handler)
            // Do not invoke callback before the 2 s open timeout expires.
        }

        assertThrows(TimeoutException::class.java) {
            CameraUtil.CameraDeviceHolder(getCameraManager(), "0", null)
        }

        val handlerThread = requireNotNull(InterceptingCameraManagerShadow.lastHandlerThread.get())
        val handler = requireNotNull(capturedHandler.get())
        val callback = requireNotNull(capturedCallback.get())
        assertThat(handlerThread.isAlive).isTrue()

        val lateDevice = newFakeCameraDevice("0")
        val shadowDevice = Shadow.extract<InterceptingCameraDeviceShadow>(lateDevice)
        shadowDevice.onCloseAction = {
            lateDeviceClosedLatch.countDown()
            handler.post { callback.onClosed(lateDevice) }
        }
        handler.post { callback.onOpened(lateDevice) }

        assertThat(lateDeviceClosedLatch.await(2, TimeUnit.SECONDS)).isTrue()
        handlerThread.join(2_000)
        assertThat(handlerThread.isAlive).isFalse()
    }

    @Test
    @Config(
        shadows = [InterceptingCameraManagerShadow::class, InterceptingCameraDeviceShadow::class]
    )
    fun cameraDeviceHolder_onDisconnectedBeforeOpen_propagatesErrorAndQuitsHandlerThread() {
        val deviceClosedCount = AtomicInteger(0)

        InterceptingCameraManagerShadow.openHandler = { cameraId, callback, handler ->
            val fakeDevice = newFakeCameraDevice(cameraId)
            val shadowDevice = Shadow.extract<InterceptingCameraDeviceShadow>(fakeDevice)
            shadowDevice.onCloseAction = {
                deviceClosedCount.incrementAndGet()
                handler.post { callback.onClosed(fakeDevice) }
            }
            handler.post { callback.onDisconnected(fakeDevice) }
        }

        val thrown =
            assertThrows(ExecutionException::class.java) {
                CameraUtil.CameraDeviceHolder(getCameraManager(), "0", null)
            }

        assertThat(thrown.cause).isInstanceOf(RuntimeException::class.java)
        assertThat(thrown.cause?.message).contains("disconnected before opening")
        assertThat(deviceClosedCount.get()).isEqualTo(1)
        val handlerThread = requireNotNull(InterceptingCameraManagerShadow.lastHandlerThread.get())
        handlerThread.join(2_000)
        assertThat(handlerThread.isAlive).isFalse()
    }

    @Test
    @Config(
        shadows = [InterceptingCameraManagerShadow::class, InterceptingCameraDeviceShadow::class]
    )
    fun cameraDeviceHolder_onOpenedBeforeInterrupt_closesDeviceAndQuitsHandlerThread() {
        val deviceClosedCount = AtomicInteger(0)

        InterceptingCameraManagerShadow.openHandler = { cameraId, callback, handler ->
            val fakeDevice = newFakeCameraDevice(cameraId)
            val shadowDevice = Shadow.extract<InterceptingCameraDeviceShadow>(fakeDevice)
            shadowDevice.onCloseAction = {
                deviceClosedCount.incrementAndGet()
                handler.post { callback.onClosed(fakeDevice) }
            }
            // Complete onOpened synchronously before interrupting caller so openFuture is already
            // done when get() throws InterruptedException (cancel() returns false).
            callback.onOpened(fakeDevice)
            Thread.currentThread().interrupt()
        }

        try {
            assertThrows(InterruptedException::class.java) {
                CameraUtil.CameraDeviceHolder(getCameraManager(), "0", null)
            }
        } finally {
            Thread.interrupted()
        }

        assertThat(deviceClosedCount.get()).isEqualTo(1)
        val handlerThread = requireNotNull(InterceptingCameraManagerShadow.lastHandlerThread.get())
        handlerThread.join(2_000)
        assertThat(handlerThread.isAlive).isFalse()
    }

    @Test
    @Config(shadows = [InterceptingCameraManagerShadow::class])
    fun tryOpenCamera_logsExceptionOnFailure() {
        val failure = IllegalStateException("simulated open failure")
        InterceptingCameraManagerShadow.openHandler = { _, _, _ -> throw failure }
        ShadowLog.clear()

        assertThat(CameraUtil.tryOpenCamera("0")).isFalse()

        val errorLogs = ShadowLog.getLogsForTag("CameraUtil").filter { it.type == Log.ERROR }
        assertThat(errorLogs).isNotEmpty()
        assertThat(errorLogs.any { it.msg.contains("Cannot open cameraDevice with id: 0") })
            .isTrue()
        assertThat(errorLogs.any { it.throwable?.cause === failure }).isTrue()
        val handlerThread = requireNotNull(InterceptingCameraManagerShadow.lastHandlerThread.get())
        handlerThread.join(2_000)
        assertThat(handlerThread.isAlive).isFalse()
    }

    private fun getCameraManager(): CameraManager =
        ApplicationProvider.getApplicationContext<Context>()
            .getSystemService(Context.CAMERA_SERVICE) as CameraManager

    private fun newFakeCameraDevice(cameraId: String): CameraDevice {
        val device =
            Shadow.newInstanceOf("android.hardware.camera2.impl.CameraDeviceImpl") as CameraDevice
        ReflectionHelpers.setField(device, "mCameraId", cameraId)
        return device
    }

    @Implements(CameraManager::class)
    class InterceptingCameraManagerShadow : ShadowCameraManager() {
        @Implementation
        fun openCamera(
            cameraId: String,
            callback: CameraDevice.StateCallback,
            handler: Handler?,
        ) {
            val handlerThread = handler?.looper?.thread as? HandlerThread
            if (handlerThread != null) {
                lastHandlerThread.set(handlerThread)
            }
            val custom =
                requireNotNull(openHandler) {
                    "InterceptingCameraManagerShadow.openHandler not set"
                }
            custom.invoke(cameraId, callback, requireNotNull(handler))
        }

        companion object {
            @Volatile
            var openHandler: ((String, CameraDevice.StateCallback, Handler) -> Unit)? = null
            val lastHandlerThread = AtomicReference<HandlerThread?>()

            fun reset() {
                openHandler = null
                lastHandlerThread.getAndSet(null)?.let {
                    it.quitSafely()
                    it.join(2_000)
                }
            }
        }
    }

    @Implements(
        className = "android.hardware.camera2.impl.CameraDeviceImpl",
        isInAndroidSdk = false,
    )
    class InterceptingCameraDeviceShadow : ShadowCameraDeviceImpl() {
        @Volatile var onCloseAction: (() -> Unit)? = null
        private val closed = AtomicBoolean(false)

        @Implementation
        override fun close() {
            val action = onCloseAction
            if (action != null) {
                if (closed.compareAndSet(false, true)) {
                    action.invoke()
                }
                return
            }
            super.close()
        }
    }
}
