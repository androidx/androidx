/*
 * Copyright 2022 The Android Open Source Project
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

package androidx.camera.camera2.pipe.compat

import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraDevice
import android.os.Build
import androidx.camera.camera2.pipe.CameraError
import androidx.camera.camera2.pipe.CameraError.Companion.ERROR_CAMERA_DISABLED
import androidx.camera.camera2.pipe.CameraError.Companion.ERROR_CAMERA_DISCONNECTED
import androidx.camera.camera2.pipe.CameraError.Companion.ERROR_CAMERA_IN_USE
import androidx.camera.camera2.pipe.CameraError.Companion.ERROR_CAMERA_LIMIT_EXCEEDED
import androidx.camera.camera2.pipe.CameraError.Companion.ERROR_CAMERA_OPEN_TIMEOUT
import androidx.camera.camera2.pipe.CameraError.Companion.ERROR_CAMERA_SERVICE
import androidx.camera.camera2.pipe.CameraError.Companion.ERROR_DO_NOT_DISTURB_ENABLED
import androidx.camera.camera2.pipe.CameraError.Companion.ERROR_ILLEGAL_ARGUMENT_EXCEPTION
import androidx.camera.camera2.pipe.CameraError.Companion.ERROR_SECURITY_EXCEPTION
import androidx.camera.camera2.pipe.CameraError.Companion.ERROR_UNDETERMINED
import androidx.camera.camera2.pipe.CameraError.Companion.ERROR_UNKNOWN_EXCEPTION
import androidx.camera.camera2.pipe.CameraPipe
import androidx.camera.camera2.pipe.StrictMode
import androidx.camera.camera2.pipe.core.Timestamps
import androidx.camera.camera2.pipe.internal.CameraErrorListener
import androidx.camera.camera2.pipe.testing.FakeAudioRestrictionController
import androidx.camera.camera2.pipe.testing.FakeCamera2DeviceCloser
import androidx.camera.camera2.pipe.testing.FakeCamera2MetadataProvider
import androidx.camera.camera2.pipe.testing.FakeCameraMetadata
import androidx.camera.camera2.pipe.testing.FakeThreads
import androidx.camera.camera2.pipe.testing.FakeTimeSource
import androidx.camera.camera2.pipe.testing.HighEndDeviceTemplate
import androidx.camera.camera2.pipe.testing.RobolectricCameraPipeTestRunner
import androidx.camera.common.CameraId
import com.google.common.truth.Truth.assertThat
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricCameraPipeTestRunner::class)
@Config(sdk = [Config.ALL_SDKS])
class RetryingCameraStateOpenerTest {
    private val cameraId0 = CameraId("0")
    private val camera2MetadataProvider =
        FakeCamera2MetadataProvider(
            mapOf(
                cameraId0 to
                    FakeCameraMetadata.fromTemplate(
                        template = HighEndDeviceTemplate,
                        cameraId = cameraId0,
                    )
            )
        )

    // TODO(lnishan): Consider mocking this object when Mockito works well with value classes.
    private val cameraOpener =
        object : CameraOpener {
            var toBlock: Boolean = false
            var toThrow: Throwable? = null
            var numberOfOpens = 0
            var lastCameraId: CameraId? = null
            var lastStateCallback: CameraDevice.StateCallback? = null

            override suspend fun openCamera(
                cameraId: CameraId,
                stateCallback: CameraDevice.StateCallback,
            ) {
                numberOfOpens++
                if (toBlock) {
                    delay(10.seconds)
                }
                toThrow?.let { throw it }

                lastCameraId = cameraId
                lastStateCallback = stateCallback
            }

            fun simulateCameraOpen() {
                val cameraId = checkNotNull(lastCameraId)
                val stateCallback = checkNotNull(lastStateCallback)

                val cameraDevice: CameraDevice = mock()
                whenever(cameraDevice.id).thenReturn(cameraId.value)
                stateCallback.onOpened(cameraDevice)
            }
        }

    private val fakeCamera2Quirks = Camera2Quirks(camera2MetadataProvider, StrictMode(false))
    private val fakeTimeSource = FakeTimeSource()
    private val cameraDeviceCloser = FakeCamera2DeviceCloser()

    // TODO(lnishan): Consider mocking this object when Mockito works well with value classes.
    private val fakeCameraErrorListener =
        object : CameraErrorListener {
            var numberOfErrorCalls = 0

            override fun onCameraError(
                cameraId: CameraId,
                cameraError: CameraError,
                willAttemptRetry: Boolean,
            ) {
                numberOfErrorCalls++
            }
        }

    private val fakeCamera2SystemState =
        Camera2SystemState(CameraPipe.CameraInteropConfig(), FakeThreads.fromTestScope(TestScope()))

    private val cameraStateOpener =
        CameraStateOpener(
            cameraOpener,
            camera2MetadataProvider,
            fakeCameraErrorListener,
            fakeCamera2Quirks,
            fakeCamera2SystemState,
            fakeTimeSource,
            cameraInteropConfig = null,
            FakeThreads.fromTestScope(TestScope()),
        )

    private val cameraAvailabilityMonitor =
        object : CameraAvailabilityMonitor {
            /**
             * Optional per-wait elapsed-time jumps added to [fakeTimeSource] instead of `timeout`
             * so retry-exhaustion tests can cross long active-resume windows without spinning
             * hundreds of loop iterations.
             */
            var elapsedTimeJumps: ArrayDeque<Duration>? = null

            private val _recordedTimeouts = mutableListOf<Duration>()

            /**
             * Recorded wait timeouts passed to
             * [CameraAvailabilityMonitor.Session.awaitAvailableCamera].
             */
            val recordedTimeouts: List<Duration>
                get() = _recordedTimeouts

            override suspend fun startMonitoring(
                cameraId: CameraId
            ): CameraAvailabilityMonitor.Session {
                return object : CameraAvailabilityMonitor.Session {
                    override suspend fun awaitAvailableCamera(
                        timeout: Duration,
                        cancelled: Deferred<Unit>,
                    ): Boolean {
                        _recordedTimeouts.add(timeout)
                        delay(timeout)
                        fakeTimeSource.currentTimestamp +=
                            elapsedTimeJumps?.removeFirstOrNull() ?: timeout
                        return true
                    }

                    override fun close() {}
                }
            }
        }

    private val fakeDevicePolicyManager: DevicePolicyManagerWrapper = mock()
    private val audioRestrictionController = FakeAudioRestrictionController()
    private val fakeThreads = FakeThreads.fromDispatcher(StandardTestDispatcher())

    private val isActiveResumeSdk =
        Build.VERSION.SDK_INT in Build.VERSION_CODES.Q..Build.VERSION_CODES.S_V2

    private val retryingCameraStateOpener =
        RetryingCameraStateOpenerImpl(
            cameraStateOpener,
            fakeCameraErrorListener,
            cameraAvailabilityMonitor,
            fakeTimeSource,
            fakeDevicePolicyManager,
            audioRestrictionController,
            cameraInteropConfig = null,
            fakeThreads,
        )

    // Steps elapsed time across the 10s default cutoff and the 2m / 5m / 30m active-resume
    // thresholds (10.5s, 2m 10.5s, 5m 10.5s, 30m 10.5s) in 5 opens instead of 707.
    private fun configureActiveResumeElapsedJumps() {
        if (isActiveResumeSdk) {
            cameraAvailabilityMonitor.elapsedTimeJumps =
                ArrayDeque(listOf(10.5.seconds, 2.minutes, 3.minutes, 25.minutes))
        }
    }

    @Test
    fun testShouldRetryReturnsTrueWithinTimeout() {
        assertThat(
                RetryingCameraStateOpenerImpl.shouldRetry(
                    ERROR_CAMERA_IN_USE,
                    1,
                    1.seconds, // 1 second
                    camerasDisabledByDevicePolicy = false,
                    isForeground = true,
                )
            )
            .isTrue()
    }

    @Test
    fun testShouldRetryReturnsFalseWhenTimeoutExpires() {
        assertThat(
                RetryingCameraStateOpenerImpl.shouldRetry(
                    ERROR_CAMERA_IN_USE,
                    1,
                    60.minutes, // 3600 seconds (60 minutes)
                    camerasDisabledByDevicePolicy = false,
                    isForeground = true,
                )
            )
            .isFalse()
    }

    @Test
    fun testShouldRetryUndetermined() {
        assertThat(
                RetryingCameraStateOpenerImpl.shouldRetry(
                    ERROR_UNDETERMINED,
                    1,
                    1.seconds, // 1 second
                    camerasDisabledByDevicePolicy = false,
                    isForeground = true,
                )
            )
            .isTrue()

        // The second retry attempt should fail.
        val secondRetry =
            RetryingCameraStateOpenerImpl.shouldRetry(
                ERROR_UNDETERMINED,
                2,
                2.seconds,
                camerasDisabledByDevicePolicy = false,
                isForeground = true,
            )
        assertThat(secondRetry).isFalse()
    }

    @Test
    fun testShouldRetryCameraInUse() {
        assertThat(
                RetryingCameraStateOpenerImpl.shouldRetry(
                    ERROR_CAMERA_IN_USE,
                    1,
                    1.seconds, // 1 second
                    camerasDisabledByDevicePolicy = false,
                    isForeground = true,
                )
            )
            .isTrue()

        // The second retry attempt should fail if SDK version < S, and succeed otherwise.
        val secondRetry =
            RetryingCameraStateOpenerImpl.shouldRetry(
                ERROR_CAMERA_IN_USE,
                2,
                2.seconds,
                camerasDisabledByDevicePolicy = false,
                isForeground = true,
            )
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            assertThat(secondRetry).isFalse()
        } else {
            assertThat(secondRetry).isTrue()
        }
    }

    @Test
    fun testShouldRetryCameraLimitExceeded() {
        assertThat(
                RetryingCameraStateOpenerImpl.shouldRetry(
                    ERROR_CAMERA_LIMIT_EXCEEDED,
                    1,
                    1.seconds, // 1 second
                    camerasDisabledByDevicePolicy = false,
                    isForeground = true,
                )
            )
            .isTrue()

        // Second attempt should succeed as well.
        assertThat(
                RetryingCameraStateOpenerImpl.shouldRetry(
                    ERROR_CAMERA_LIMIT_EXCEEDED,
                    2,
                    2.seconds,
                    camerasDisabledByDevicePolicy = false,
                    isForeground = true,
                )
            )
            .isTrue()
    }

    @Test
    fun testShouldRetryOnceCameraDisabledWhenDpcCameraDisabled() {
        assertThat(
                RetryingCameraStateOpenerImpl.shouldRetry(
                    ERROR_CAMERA_DISABLED,
                    1,
                    1.seconds, // 1 second
                    camerasDisabledByDevicePolicy = true,
                    isForeground = true,
                )
            )
            .isTrue()

        // Second attempt should fail if camera is disabled.
        assertThat(
                RetryingCameraStateOpenerImpl.shouldRetry(
                    ERROR_CAMERA_DISABLED,
                    2,
                    2.seconds,
                    camerasDisabledByDevicePolicy = true,
                    isForeground = true,
                )
            )
            .isFalse()
    }

    @Test
    fun testShouldRetryRepeatedlyCameraDisabledWhenDpcCameraEnabled() {
        assertThat(
                RetryingCameraStateOpenerImpl.shouldRetry(
                    ERROR_CAMERA_DISABLED,
                    1,
                    1.seconds, // 1 second
                    camerasDisabledByDevicePolicy = false,
                    isForeground = true,
                )
            )
            .isTrue()

        // Second attempt should success if camera is not disabled.
        assertThat(
                RetryingCameraStateOpenerImpl.shouldRetry(
                    ERROR_CAMERA_DISABLED,
                    2,
                    2.seconds,
                    camerasDisabledByDevicePolicy = false,
                    isForeground = true,
                )
            )
            .isTrue()
    }

    @Test
    fun testShouldRetryCameraDevice() {
        assertThat(
                RetryingCameraStateOpenerImpl.shouldRetry(
                    CameraError.ERROR_CAMERA_DEVICE,
                    1,
                    1.seconds, // 1 second
                    camerasDisabledByDevicePolicy = false,
                    isForeground = true,
                )
            )
            .isTrue()

        // Second attempt should succeed as well.
        assertThat(
                RetryingCameraStateOpenerImpl.shouldRetry(
                    CameraError.ERROR_CAMERA_DEVICE,
                    2,
                    2.seconds,
                    camerasDisabledByDevicePolicy = false,
                    isForeground = true,
                )
            )
            .isTrue()
    }

    @Test
    fun testShouldRetryCameraService() {
        assertThat(
                RetryingCameraStateOpenerImpl.shouldRetry(
                    ERROR_CAMERA_SERVICE,
                    1,
                    1.seconds, // 1 second
                    camerasDisabledByDevicePolicy = false,
                    isForeground = true,
                )
            )
            .isTrue()

        // Second attempt should succeed as well.
        assertThat(
                RetryingCameraStateOpenerImpl.shouldRetry(
                    ERROR_CAMERA_SERVICE,
                    2,
                    2.seconds,
                    camerasDisabledByDevicePolicy = false,
                    isForeground = true,
                )
            )
            .isTrue()
    }

    @Test
    fun testShouldRetryCameraDisconnected() {
        assertThat(
                RetryingCameraStateOpenerImpl.shouldRetry(
                    ERROR_CAMERA_DISCONNECTED,
                    1,
                    1.seconds, // 1 second
                    camerasDisabledByDevicePolicy = false,
                    isForeground = true,
                )
            )
            .isTrue()

        // Second attempt should succeed as well.
        assertThat(
                RetryingCameraStateOpenerImpl.shouldRetry(
                    ERROR_CAMERA_DISCONNECTED,
                    2,
                    2.seconds,
                    camerasDisabledByDevicePolicy = false,
                    isForeground = true,
                )
            )
            .isTrue()
    }

    @Test
    fun testShouldRetryIllegalArgumentException() {
        assertThat(
                RetryingCameraStateOpenerImpl.shouldRetry(
                    ERROR_ILLEGAL_ARGUMENT_EXCEPTION,
                    1,
                    1.seconds, // 1 second
                    camerasDisabledByDevicePolicy = false,
                    isForeground = true,
                )
            )
            .isTrue()

        // Second attempt should succeed as well.
        assertThat(
                RetryingCameraStateOpenerImpl.shouldRetry(
                    ERROR_ILLEGAL_ARGUMENT_EXCEPTION,
                    2,
                    2.seconds,
                    camerasDisabledByDevicePolicy = false,
                    isForeground = true,
                )
            )
            .isTrue()
    }

    @Test
    fun testShouldRetrySecurityException() {
        assertThat(
                RetryingCameraStateOpenerImpl.shouldRetry(
                    ERROR_SECURITY_EXCEPTION,
                    1,
                    1.seconds, // 1 second
                    camerasDisabledByDevicePolicy = false,
                    isForeground = true,
                )
            )
            .isTrue()

        // Second attempt should fail.
        assertThat(
                RetryingCameraStateOpenerImpl.shouldRetry(
                    ERROR_SECURITY_EXCEPTION,
                    2,
                    2.seconds,
                    camerasDisabledByDevicePolicy = false,
                    isForeground = true,
                )
            )
            .isFalse()
    }

    @Test
    fun testShouldNotRetryDoNotDisturbModeEnabled() {
        assertThat(
                RetryingCameraStateOpenerImpl.shouldRetry(
                    ERROR_DO_NOT_DISTURB_ENABLED,
                    1,
                    1.seconds, // 1 second
                    camerasDisabledByDevicePolicy = false,
                    isForeground = true,
                )
            )
            .isFalse()
    }

    @Test
    fun testShouldRetryCameraInUseOnLongerTimeoutWhenActiveResume() {
        if (Build.VERSION.SDK_INT !in (Build.VERSION_CODES.Q..Build.VERSION_CODES.S_V2)) {
            // We won't activate active resume mode when the API level is not in [Q, S_V2].
            return
        }
        assertThat(
                RetryingCameraStateOpenerImpl.shouldRetry(
                    ERROR_CAMERA_IN_USE,
                    1,
                    1.seconds,
                    camerasDisabledByDevicePolicy = false,
                    isForeground = true,
                )
            )
            .isTrue()

        val secondRetry =
            RetryingCameraStateOpenerImpl.shouldRetry(
                ERROR_CAMERA_IN_USE,
                2,
                30.seconds, // 30s
                camerasDisabledByDevicePolicy = false,
                isForeground = true,
            )
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) { // Multi-window available
            assertThat(secondRetry).isFalse()
        } else {
            assertThat(secondRetry).isTrue()
        }
    }

    @Test
    fun testShouldRetryCameraLimitExceededOnLongerTimeoutWhenActiveResume() {
        if (Build.VERSION.SDK_INT !in (Build.VERSION_CODES.Q..Build.VERSION_CODES.S_V2)) {
            // We won't activate active resume mode when the API level is not in [Q, S_V2].
            return
        }
        assertThat(
                RetryingCameraStateOpenerImpl.shouldRetry(
                    ERROR_CAMERA_LIMIT_EXCEEDED,
                    1,
                    1.seconds,
                    camerasDisabledByDevicePolicy = false,
                    isForeground = true,
                )
            )
            .isTrue()

        assertThat(
                RetryingCameraStateOpenerImpl.shouldRetry(
                    ERROR_CAMERA_LIMIT_EXCEEDED,
                    2,
                    30.seconds, // 30s
                    camerasDisabledByDevicePolicy = false,
                    isForeground = true,
                )
            )
            .isTrue()
    }

    @Test
    fun testShouldRetryCameraDisconnectedOnLongerTimeoutWhenActiveResume() {
        if (Build.VERSION.SDK_INT !in (Build.VERSION_CODES.Q..Build.VERSION_CODES.S_V2)) {
            // We won't activate active resume mode when the API level is not in [Q, S_V2].
            return
        }
        assertThat(
                RetryingCameraStateOpenerImpl.shouldRetry(
                    ERROR_CAMERA_DISCONNECTED,
                    1,
                    1.seconds,
                    camerasDisabledByDevicePolicy = false,
                    isForeground = true,
                )
            )
            .isTrue()

        assertThat(
                RetryingCameraStateOpenerImpl.shouldRetry(
                    ERROR_CAMERA_DISCONNECTED,
                    2,
                    30.seconds, // 30s
                    camerasDisabledByDevicePolicy = false,
                    isForeground = true,
                )
            )
            .isTrue()
    }

    @Test
    fun testShouldActivateActiveResume() {
        assertThat(
                RetryingCameraStateOpenerImpl.shouldActivateActiveResume(
                    isForeground = false,
                    errorCode = ERROR_CAMERA_IN_USE,
                )
            )
            .isFalse()
        if (Build.VERSION.SDK_INT in (Build.VERSION_CODES.Q..Build.VERSION_CODES.S_V2)) {
            // Regardless of what error it is, we should only activate active resume mode when the
            // API level is [Q, S_V2], where multi-resume is supported and camera access priority
            // changes aren't properly notified.
            assertThat(
                    RetryingCameraStateOpenerImpl.shouldActivateActiveResume(
                        isForeground = true,
                        errorCode = ERROR_CAMERA_SERVICE,
                    )
                )
                .isFalse()
            assertThat(
                    RetryingCameraStateOpenerImpl.shouldActivateActiveResume(
                        isForeground = true,
                        errorCode = ERROR_CAMERA_IN_USE,
                    )
                )
                .isTrue()
            assertThat(
                    RetryingCameraStateOpenerImpl.shouldActivateActiveResume(
                        isForeground = true,
                        errorCode = ERROR_CAMERA_LIMIT_EXCEEDED,
                    )
                )
                .isTrue()
            assertThat(
                    RetryingCameraStateOpenerImpl.shouldActivateActiveResume(
                        isForeground = true,
                        errorCode = ERROR_CAMERA_DISCONNECTED,
                    )
                )
                .isTrue()
        } else {
            assertThat(
                    RetryingCameraStateOpenerImpl.shouldActivateActiveResume(
                        isForeground = true,
                        errorCode = ERROR_CAMERA_SERVICE,
                    )
                )
                .isFalse()
            assertThat(
                    RetryingCameraStateOpenerImpl.shouldActivateActiveResume(
                        isForeground = true,
                        errorCode = ERROR_CAMERA_IN_USE,
                    )
                )
                .isFalse()
        }
    }

    @Config(sdk = [Config.NEWEST_SDK])
    @Test
    fun testGetRetryTimeout() {
        assertThat(RetryingCameraStateOpenerImpl.getRetryTimeout(activeResumeActivated = false))
            .isEqualTo(10.seconds)
        assertThat(
                RetryingCameraStateOpenerImpl.getRetryTimeout(
                    activeResumeActivated = false,
                    cameraOpenRetryMaxTimeout = 5.seconds,
                )
            )
            .isEqualTo(5.seconds)
        assertThat(
                RetryingCameraStateOpenerImpl.getRetryTimeout(
                    activeResumeActivated = false,
                    cameraOpenRetryMaxTimeout = 20.seconds,
                )
            )
            .isEqualTo(10.seconds)
        assertThat(RetryingCameraStateOpenerImpl.getRetryTimeout(activeResumeActivated = true))
            .isEqualTo(30.minutes)
        assertThat(
                RetryingCameraStateOpenerImpl.getRetryTimeout(
                    activeResumeActivated = true,
                    cameraOpenRetryMaxTimeout = 10.seconds,
                )
            )
            .isEqualTo(10.seconds)
        assertThat(
                RetryingCameraStateOpenerImpl.getRetryTimeout(
                    activeResumeActivated = true,
                    cameraOpenRetryMaxTimeout = 60.minutes,
                )
            )
            .isEqualTo(30.minutes)
    }

    @Config(sdk = [Config.NEWEST_SDK])
    @Test
    fun testGetRetryDelay() {
        assertThat(
                RetryingCameraStateOpenerImpl.getRetryDelay(
                    elapsed = 10.minutes,
                    activeResumeActivated = false,
                )
            )
            .isEqualTo(500.milliseconds)
        assertThat(
                RetryingCameraStateOpenerImpl.getRetryDelay(
                    elapsed = 1.minutes,
                    activeResumeActivated = true,
                )
            )
            .isEqualTo(500.milliseconds)
        assertThat(
                RetryingCameraStateOpenerImpl.getRetryDelay(
                    elapsed = 2.minutes - 1.milliseconds,
                    activeResumeActivated = true,
                )
            )
            .isEqualTo(500.milliseconds)
        assertThat(
                RetryingCameraStateOpenerImpl.getRetryDelay(
                    elapsed = 2.minutes,
                    activeResumeActivated = true,
                )
            )
            .isEqualTo(2.seconds)
        assertThat(
                RetryingCameraStateOpenerImpl.getRetryDelay(
                    elapsed = 5.minutes - 1.milliseconds,
                    activeResumeActivated = true,
                )
            )
            .isEqualTo(2.seconds)
        assertThat(
                RetryingCameraStateOpenerImpl.getRetryDelay(
                    elapsed = 5.minutes,
                    activeResumeActivated = true,
                )
            )
            .isEqualTo(4.seconds)
    }

    @Test
    fun cameraStateOpenerOpensCamera() = runTest {
        val resultDeferred = async {
            cameraStateOpener.tryOpenCamera(
                cameraId0,
                1,
                Timestamps.now(fakeTimeSource),
                cameraDeviceCloser,
                audioRestrictionController,
            )
        }

        // Simulate the opening of a camera that takes 1s.
        advanceTimeBy(1.seconds)
        cameraOpener.simulateCameraOpen()

        advanceUntilIdle()
        val result = resultDeferred.getCompleted()
        assertThat(result.cameraState).isNotNull()
        assertThat(result.errorCode).isNull()
    }

    @Test
    fun cameraStateOpenerSucceedsOnLongCameraOpens() = runTest {
        val resultDeferred = async {
            cameraStateOpener.tryOpenCamera(
                cameraId0,
                1,
                Timestamps.now(fakeTimeSource),
                cameraDeviceCloser,
                audioRestrictionController,
            )
        }

        // Simulate the opening of a camera that takes 10s.
        advanceTimeBy(10.seconds)
        cameraOpener.simulateCameraOpen()

        advanceUntilIdle()
        val result = resultDeferred.getCompleted()
        assertThat(result.cameraState).isNotNull()
        assertThat(result.errorCode).isNull()
    }

    @Test
    fun cameraStateOpenerTimesOutWhenOpenCameraBlocks() = runTest {
        cameraOpener.toBlock = true
        val resultDeferred = async {
            cameraStateOpener.tryOpenCamera(
                cameraId0,
                1,
                Timestamps.now(fakeTimeSource),
                cameraDeviceCloser,
                audioRestrictionController,
            )
        }

        advanceUntilIdle()
        val result = resultDeferred.getCompleted()
        assertThat(result.cameraState).isNull()
        assertThat(result.errorCode).isNotNull()
        assertThat(result.errorCode).isEqualTo(CameraError.ERROR_CAMERA_OPEN_TIMEOUT)
    }

    @Test
    fun cameraStateOpenerCancelsCameraOpens() = runTest {
        val resultDeferred = async {
            cameraStateOpener.tryOpenCamera(
                cameraId0,
                1,
                Timestamps.now(fakeTimeSource),
                cameraDeviceCloser,
                audioRestrictionController,
            )
        }

        advanceUntilIdle()

        // When camera open is cancelled, we should stop the wait for camera open result after a
        // timeout.
        cameraStateOpener.cancelOpen()
        advanceTimeBy(10.seconds)

        val result = resultDeferred.getCompleted()
        assertThat(result.cameraState).isNull()
        assertThat(result.errorCode).isNotNull()
        assertThat(result.errorCode).isEqualTo(CameraError.ERROR_CAMERA_OPEN_TIMEOUT)
    }

    @Test
    fun cameraStateOpenerReturnsCorrectError() = runTest {
        cameraOpener.toThrow = CameraAccessException(CameraAccessException.CAMERA_IN_USE)
        val result =
            cameraStateOpener.tryOpenCamera(
                cameraId0,
                1,
                Timestamps.now(fakeTimeSource),
                cameraDeviceCloser,
                audioRestrictionController,
            )

        assertThat(result.errorCode).isEqualTo(ERROR_CAMERA_IN_USE)
    }

    @Test
    fun cameraStateOpenerHandlesUnknownException() = runTest {
        cameraOpener.toThrow = IllegalStateException()
        val result =
            cameraStateOpener.tryOpenCamera(
                cameraId0,
                1,
                Timestamps.now(fakeTimeSource),
                cameraDeviceCloser,
                audioRestrictionController,
            )

        assertThat(result.errorCode).isEqualTo(ERROR_UNKNOWN_EXCEPTION)
    }

    @Test
    fun cameraStateOpenerReturnsCorrectErrorWhenDoNotDisturbModeEnabledOnApi28() = runTest {
        val throwable = RuntimeException("Camera is being used after Camera.release() was called")
        throwable.stackTrace =
            arrayOf(
                StackTraceElement(
                    "android.hardware.Camera",
                    "_enableShutterSound",
                    "Native Method",
                    0,
                ),
                StackTraceElement(
                    "android.hardware.Camera",
                    "updateAppOpsPlayAudio",
                    "Camera.java",
                    1770,
                ),
            )
        cameraOpener.toThrow = throwable

        try {
            val result =
                cameraStateOpener.tryOpenCamera(
                    cameraId0,
                    1,
                    Timestamps.now(fakeTimeSource),
                    cameraDeviceCloser,
                    audioRestrictionController,
                )
            assertThat(result.errorCode).isEqualTo(ERROR_DO_NOT_DISTURB_ENABLED)
        } catch (throwable: Throwable) {
            // Only non-28 SDK levels should throw an exception.
            assertThat(Build.VERSION.SDK_INT).isNotEqualTo(28)
        }
    }

    @Test
    fun retryingCameraStateOpenerRetriesCorrectlyOnCameraInUse() = runTest {
        configureActiveResumeElapsedJumps()
        whenever(fakeDevicePolicyManager.camerasDisabled).thenReturn(false)
        cameraOpener.toThrow = CameraAccessException(CameraAccessException.CAMERA_IN_USE)
        val result = async {
            retryingCameraStateOpener.openCameraWithRetry(cameraId0, cameraDeviceCloser)
        }

        // Advance virtual clock to move past the retry timeout.
        advanceTimeBy(30.seconds)
        advanceUntilIdle()

        val openResult = result.await()
        assertThat(openResult.cameraState).isNull()
        assertThat(openResult.errorCode).isEqualTo(ERROR_CAMERA_IN_USE)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            assertThat(cameraOpener.numberOfOpens).isEqualTo(2)
        } else if (isActiveResumeSdk) {
            assertThat(cameraOpener.numberOfOpens).isEqualTo(5)
            assertThat(cameraAvailabilityMonitor.recordedTimeouts)
                .containsExactly(500.milliseconds, 500.milliseconds, 2.seconds, 4.seconds)
                .inOrder()
        } else {
            assertThat(cameraOpener.numberOfOpens).isGreaterThan(2)
        }
        // The first retry should be hidden. Therefore the number of onGraphError() calls should be
        // exactly the number of camera opens minus 1.
        assertThat(fakeCameraErrorListener.numberOfErrorCalls)
            .isEqualTo(cameraOpener.numberOfOpens - 1)
    }

    @Test
    fun retryingCameraStateOpenerRetriesCorrectlyOnCameraLimitExceeded() = runTest {
        configureActiveResumeElapsedJumps()
        whenever(fakeDevicePolicyManager.camerasDisabled).thenReturn(false)
        cameraOpener.toThrow = CameraAccessException(CameraAccessException.MAX_CAMERAS_IN_USE)
        val result = async {
            retryingCameraStateOpener.openCameraWithRetry(cameraId0, cameraDeviceCloser)
        }

        // Advance virtual clock to move past the retry timeout.
        advanceTimeBy(30.seconds)
        advanceUntilIdle()

        val openResult = result.await()
        assertThat(openResult.cameraState).isNull()
        assertThat(openResult.errorCode).isEqualTo(ERROR_CAMERA_LIMIT_EXCEEDED)
        if (isActiveResumeSdk) {
            assertThat(cameraOpener.numberOfOpens).isEqualTo(5)
            assertThat(cameraAvailabilityMonitor.recordedTimeouts)
                .containsExactly(500.milliseconds, 500.milliseconds, 2.seconds, 4.seconds)
                .inOrder()
        } else {
            assertThat(cameraOpener.numberOfOpens).isGreaterThan(2)
        }
        // The first retry should be hidden. Therefore the number of onGraphError() calls should be
        // exactly the number of camera opens minus 1.
        assertThat(fakeCameraErrorListener.numberOfErrorCalls)
            .isEqualTo(cameraOpener.numberOfOpens - 1)
    }

    @Test
    fun retryingCameraStateOpenerRetriesCorrectlyOnCameraDisabledWhenDpcCameraDisabled() = runTest {
        whenever(fakeDevicePolicyManager.camerasDisabled).thenReturn(true)
        cameraOpener.toThrow = CameraAccessException(CameraAccessException.CAMERA_DISABLED)
        val result = async {
            retryingCameraStateOpener.openCameraWithRetry(cameraId0, cameraDeviceCloser)
        }

        // Advance virtual clock with just enough time for 1 camera retry (we wait 500ms before the
        // next retry).
        advanceTimeBy(750.milliseconds)
        advanceUntilIdle()

        val openResult = result.getCompleted()
        assertThat(openResult.cameraState).isNull()
        assertThat(openResult.errorCode).isEqualTo(ERROR_CAMERA_DISABLED)
        assertThat(cameraOpener.numberOfOpens).isEqualTo(2)
        // The first retry should be hidden. Therefore the number of onGraphError() calls should be
        // exactly 1.
        assertThat(fakeCameraErrorListener.numberOfErrorCalls).isEqualTo(1)
    }

    @Test
    fun retryingCameraStateOpenerRetriesCorrectlyOnCameraDisabledWhenDpcCameraEnabled() = runTest {
        whenever(fakeDevicePolicyManager.camerasDisabled).thenReturn(false)
        cameraOpener.toThrow = CameraAccessException(CameraAccessException.CAMERA_DISABLED)
        val result = async {
            retryingCameraStateOpener.openCameraWithRetry(cameraId0, cameraDeviceCloser)
        }

        // Advance virtual clock to move past the retry timeout.
        advanceTimeBy(30.seconds)
        advanceUntilIdle()

        val openResult = result.await()
        assertThat(openResult.cameraState).isNull()
        assertThat(openResult.errorCode).isEqualTo(ERROR_CAMERA_DISABLED)
        assertThat(cameraOpener.numberOfOpens).isGreaterThan(2)
        // The first retry should be hidden. Therefore the number of onGraphError() calls should be
        // exactly the number of camera opens minus 1.
        assertThat(fakeCameraErrorListener.numberOfErrorCalls)
            .isEqualTo(cameraOpener.numberOfOpens - 1)
    }

    @Test
    fun retryingCameraStateOpenerRetriesCorrectlyOnCameraDisconnected() = runTest {
        configureActiveResumeElapsedJumps()
        whenever(fakeDevicePolicyManager.camerasDisabled).thenReturn(false)
        cameraOpener.toThrow = CameraAccessException(CameraAccessException.CAMERA_DISCONNECTED)
        val result = async {
            retryingCameraStateOpener.openCameraWithRetry(cameraId0, cameraDeviceCloser)
        }

        // Advance virtual clock to move past the retry timeout.
        advanceTimeBy(30.seconds)
        advanceUntilIdle()

        val openResult = result.await()
        assertThat(openResult.cameraState).isNull()
        assertThat(openResult.errorCode).isEqualTo(ERROR_CAMERA_DISCONNECTED)
        if (isActiveResumeSdk) {
            assertThat(cameraOpener.numberOfOpens).isEqualTo(5)
            assertThat(cameraAvailabilityMonitor.recordedTimeouts)
                .containsExactly(500.milliseconds, 500.milliseconds, 2.seconds, 4.seconds)
                .inOrder()
        } else {
            assertThat(cameraOpener.numberOfOpens).isGreaterThan(2)
        }
        // The first retry should be hidden. Therefore the number of onGraphError() calls should be
        // exactly the number of camera opens minus 1.
        assertThat(fakeCameraErrorListener.numberOfErrorCalls)
            .isEqualTo(cameraOpener.numberOfOpens - 1)
    }

    @Test
    fun retryingCameraStateOpenerRetriesCorrectlyOnIllegalArgumentException() = runTest {
        whenever(fakeDevicePolicyManager.camerasDisabled).thenReturn(false)
        cameraOpener.toThrow = IllegalArgumentException()
        val result = async {
            retryingCameraStateOpener.openCameraWithRetry(cameraId0, cameraDeviceCloser)
        }

        // Advance virtual clock to move past the retry timeout.
        advanceTimeBy(30.seconds)
        advanceUntilIdle()

        val openResult = result.await()
        assertThat(openResult.cameraState).isNull()
        assertThat(openResult.errorCode).isEqualTo(ERROR_ILLEGAL_ARGUMENT_EXCEPTION)
        assertThat(cameraOpener.numberOfOpens).isGreaterThan(2)
        // The first retry should be hidden. Therefore the number of onGraphError() calls should be
        // exactly the number of camera opens minus 1.
        assertThat(fakeCameraErrorListener.numberOfErrorCalls)
            .isEqualTo(cameraOpener.numberOfOpens - 1)
    }

    @Test
    fun retryingCameraStateOpenerRetriesCorrectlyOnSecurityException() = runTest {
        whenever(fakeDevicePolicyManager.camerasDisabled).thenReturn(false)
        cameraOpener.toThrow = SecurityException()
        val result = async {
            retryingCameraStateOpener.openCameraWithRetry(cameraId0, cameraDeviceCloser)
        }

        // Advance virtual clock with just enough time for 1 camera retry (we wait 500ms before the
        // next retry).
        advanceTimeBy(750.milliseconds)
        advanceUntilIdle()

        val openResult = result.getCompleted()
        assertThat(openResult.cameraState).isNull()
        assertThat(openResult.errorCode).isEqualTo(ERROR_SECURITY_EXCEPTION)
        assertThat(cameraOpener.numberOfOpens).isEqualTo(2)
        // The first retry should be hidden. Therefore the number of onGraphError() calls should be
        // exactly 1.
        assertThat(fakeCameraErrorListener.numberOfErrorCalls).isEqualTo(1)
    }

    @Test
    fun retryingCameraStateOpenerAbortsCameraRetries() = runTest {
        whenever(fakeDevicePolicyManager.camerasDisabled).thenReturn(false)
        cameraOpener.toThrow = CameraAccessException(CameraAccessException.CAMERA_DISCONNECTED)
        val cameraOpenAborted = CompletableDeferred<Unit>()
        val result = async {
            retryingCameraStateOpener.openCameraWithRetry(
                cameraId0,
                cameraDeviceCloser,
                cameraOpenAborted = cameraOpenAborted,
            )
        }

        // Advance time to start the camera open (retries).
        advanceTimeBy(1_000)

        // Now abort the camera open, which can happen if a superseding request is received.
        cameraOpenAborted.complete(Unit)

        // Advance time by a little bit but before the total timeout expires (10 seconds), and see
        // if the camera open attempt is aborted.
        advanceTimeBy(500)

        val openResult = result.getCompleted()
        assertThat(openResult.cameraState).isNull()
        assertThat(openResult.errorCode).isEqualTo(ERROR_CAMERA_OPEN_TIMEOUT)
    }
}
