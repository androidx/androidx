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

package androidx.camera.camera2.impl

import android.hardware.camera2.CameraCharacteristics
import androidx.camera.camera2.adapter.RobolectricCameraPipeTestRunner
import androidx.camera.camera2.compat.workaround.NoOpAutoFlashAEModeDisabler
import androidx.camera.camera2.pipe.CameraGraph
import androidx.camera.camera2.pipe.Result3A
import androidx.camera.camera2.pipe.testing.FakeCameraMetadata
import androidx.camera.camera2.pipe.testing.HighEndDeviceTemplate
import androidx.camera.camera2.testing.FakeCameraProperties
import androidx.camera.camera2.testing.FakeUseCaseCameraRequestControl
import androidx.camera.core.CameraControl
import androidx.camera.core.TorchState
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.Observer
import androidx.lifecycle.testing.TestLifecycleOwner
import androidx.testutils.assertThrows
import com.google.common.truth.Truth
import com.google.common.util.concurrent.MoreExecutors
import java.util.Objects
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.withTimeout
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.internal.DoNotInstrument

@RunWith(RobolectricCameraPipeTestRunner::class)
@DoNotInstrument
@Config(sdk = [Config.ALL_SDKS])
@OptIn(ExperimentalCoroutinesApi::class)
class TorchControlTest {

    companion object {
        private val executor = MoreExecutors.directExecutor()
        private val fakeUseCaseThreads by lazy {
            val dispatcher = executor.asCoroutineDispatcher()
            val cameraScope = CoroutineScope(Job() + dispatcher)

            UseCaseThreads(cameraScope, executor, dispatcher)
        }
    }

    private val metadata = FakeCameraMetadata.fromTemplate(HighEndDeviceTemplate)

    private val neverCompleteTorchRequestControl =
        FakeUseCaseCameraRequestControl().apply {
            // Set a CompletableDeferred without set it to completed.
            setTorchResult = CompletableDeferred()
        }

    private lateinit var torchControl: TorchControl

    @Before
    fun setUp() {
        val fakeUseCaseCameraRequestControl = FakeUseCaseCameraRequestControl()
        val fakeCameraProperties = FakeCameraProperties(metadata)
        torchControl =
            TorchControl(
                fakeCameraProperties,
                State3AControl(
                        fakeCameraProperties,
                        NoOpAutoFlashAEModeDisabler,
                        fakeUseCaseThreads,
                    )
                    .apply { requestControl = fakeUseCaseCameraRequestControl },
                fakeUseCaseThreads,
            )
        torchControl.requestControl = fakeUseCaseCameraRequestControl
    }

    @Test
    fun enableTorch_whenNoFlashUnit(): Unit = runBlocking {
        assertThrows<IllegalStateException> {
            val fakeUseCaseCameraRequestControl = FakeUseCaseCameraRequestControl()
            val fakeCameraProperties =
                FakeCameraProperties(
                    FakeCameraMetadata.fromTemplate(
                        template = HighEndDeviceTemplate,
                        characteristicsOverrides =
                            mapOf(CameraCharacteristics.FLASH_INFO_AVAILABLE to false),
                    )
                )

            // Without a flash unit, this Job will complete immediately with a IllegalStateException
            TorchControl(
                    fakeCameraProperties,
                    State3AControl(
                            fakeCameraProperties,
                            NoOpAutoFlashAEModeDisabler,
                            fakeUseCaseThreads,
                        )
                        .apply { requestControl = fakeUseCaseCameraRequestControl },
                    fakeUseCaseThreads,
                )
                .also { it.requestControl = fakeUseCaseCameraRequestControl }
                .setTorchAsync(true)
                .await()
        }
    }

    @Test
    fun getTorchState_whenNoFlashUnit() {
        val fakeUseCaseCameraRequestControl = FakeUseCaseCameraRequestControl()
        val fakeCameraProperties = FakeCameraProperties()

        val torchState =
            TorchControl(
                    fakeCameraProperties,
                    State3AControl(
                            fakeCameraProperties,
                            NoOpAutoFlashAEModeDisabler,
                            fakeUseCaseThreads,
                        )
                        .apply { requestControl = fakeUseCaseCameraRequestControl },
                    fakeUseCaseThreads,
                )
                .also { it.requestControl = fakeUseCaseCameraRequestControl }
                .torchStateLiveData
                .value

        Truth.assertThat(torchState).isEqualTo(TorchState.OFF)
    }

    @Test
    fun enableTorch_whenInactive(): Unit = runBlocking {
        assertThrows<CameraControl.OperationCanceledException> {
            val fakeUseCaseCameraRequestControl = FakeUseCaseCameraRequestControl()
            val fakeCameraProperties = FakeCameraProperties(metadata)

            TorchControl(
                    fakeCameraProperties,
                    State3AControl(
                            fakeCameraProperties,
                            NoOpAutoFlashAEModeDisabler,
                            fakeUseCaseThreads,
                        )
                        .apply { requestControl = fakeUseCaseCameraRequestControl },
                    fakeUseCaseThreads,
                )
                .setTorchAsync(true)
                .await()
        }
    }

    @Test
    fun getTorchState_whenInactive() {
        torchControl.requestControl = null
        Truth.assertThat(torchControl.torchStateLiveData.value).isEqualTo(TorchState.OFF)
    }

    @Test
    fun enableTorch_torchStateOn(): Unit = runBlocking {
        torchControl.setTorchAsync(true)
        // LiveData is updated synchronously. Don't need to wait for the result of the setTorchAsync
        Truth.assertThat(torchControl.torchStateLiveData.value).isEqualTo(TorchState.ON)
    }

    @Test
    fun enableTorch_torchStateOn_whenNoFlashUnit_butFlashUnitAvailabilityIsIgnored() = runBlocking {
        val fakeUseCaseCameraRequestControl = FakeUseCaseCameraRequestControl()
        val fakeCameraProperties = FakeCameraProperties()

        val torchControl =
            TorchControl(
                    fakeCameraProperties,
                    State3AControl(
                            fakeCameraProperties,
                            NoOpAutoFlashAEModeDisabler,
                            fakeUseCaseThreads,
                        )
                        .apply { requestControl = fakeUseCaseCameraRequestControl },
                    fakeUseCaseThreads,
                )
                .also {
                    it.requestControl = fakeUseCaseCameraRequestControl
                    it.setTorchAsync(torch = true, ignoreFlashUnitAvailability = true)
                }

        // LiveData is updated synchronously. Don't need to wait for the result of the setTorchAsync
        Truth.assertThat(torchControl.torchStateLiveData.value).isEqualTo(TorchState.ON)
    }

    @Test
    fun disableTorch_TorchStateOff() {
        torchControl.setTorchAsync(true)
        // LiveData is updated synchronously. Don't need to wait for the result of the setTorchAsync
        val firstTorchState = Objects.requireNonNull<Int>(torchControl.torchStateLiveData.value)
        torchControl.setTorchAsync(false)
        // LiveData is updated synchronously. Don't need to wait for the result of the setTorchAsync
        val secondTorchState = torchControl.torchStateLiveData.value
        Truth.assertThat(firstTorchState).isEqualTo(TorchState.ON)
        Truth.assertThat(secondTorchState).isEqualTo(TorchState.OFF)
    }

    @Test
    fun enableDisableTorch_futureWillCompleteSuccessfully(): Unit = runBlocking {
        // Job should be completed without exception
        torchControl.setTorchAsync(true).await()

        // Job should be completed without exception
        torchControl.setTorchAsync(false).await()
    }

    @Test
    fun enableTorchTwice_cancelPreviousFuture(): Unit = runBlocking {
        val deferred =
            torchControl
                .also { it.requestControl = neverCompleteTorchRequestControl }
                .setTorchAsync(true)

        torchControl.setTorchAsync(true)

        assertThrows<CameraControl.OperationCanceledException> { deferred.await() }
    }

    @Test
    fun setInActive_cancelPreviousFuture(): Unit = runBlocking {
        val deferred =
            torchControl
                .also { it.requestControl = neverCompleteTorchRequestControl }
                .setTorchAsync(true)

        // reset() will be called after all the UseCases are detached.
        torchControl.reset()

        assertThrows<CameraControl.OperationCanceledException> { deferred.await() }
    }

    @Test
    fun setInActiveWhenTorchOn_changeToTorchOff() {
        torchControl.setTorchAsync(true)
        val initialTorchState = torchControl.torchStateLiveData.value

        // reset() will be called after all the UseCases are detached.
        torchControl.reset()

        val torchStateAfterInactive = torchControl.torchStateLiveData.value
        Truth.assertThat(initialTorchState).isEqualTo(TorchState.ON)
        Truth.assertThat(torchStateAfterInactive).isEqualTo(TorchState.OFF)
    }

    @Test
    fun enableDisableTorch_observeTorchStateLiveData() {
        val receivedTorchState = mutableListOf<Int?>()
        // The observer should be notified of initial state
        torchControl.torchStateLiveData.observe(
            TestLifecycleOwner(Lifecycle.State.STARTED, UnconfinedTestDispatcher()),
            object : Observer<Int?> {
                private var mValue: Int? = null

                override fun onChanged(value: Int?) {
                    if (mValue != value) {
                        mValue = value
                        receivedTorchState.add(value)
                    }
                }
            },
        )
        torchControl.setTorchAsync(true)
        torchControl.setTorchAsync(false)
        Truth.assertThat(receivedTorchState[0]).isEqualTo(TorchState.OFF) // initial state
        Truth.assertThat(receivedTorchState[1]).isEqualTo(TorchState.ON) // by setTorchAsync(true)
        Truth.assertThat(receivedTorchState[2]).isEqualTo(TorchState.OFF) // by setTorchAsync(false)
    }

    @Test
    fun useCaseCameraUpdated_setTorchResultShouldPropagate(): Unit = runBlocking {
        // Arrange.
        torchControl.requestControl = neverCompleteTorchRequestControl

        val deferred = torchControl.setTorchAsync(true)
        val fakeRequestControl =
            FakeUseCaseCameraRequestControl().apply {
                setTorchResult = CompletableDeferred<Result3A>()
            }

        // Act. Simulate the UseCaseCamera is recreated.
        torchControl.requestControl = fakeRequestControl

        // Simulate setTorch is completed in the recreated UseCaseCamera
        fakeRequestControl.setTorchResult.complete(Result3A(status = Result3A.Status.OK))

        // Assert. The setTorch task should be completed.
        Truth.assertThat(deferred.awaitWithTimeout()).isNotNull()
    }

    @Test
    fun useCaseCameraUpdated_onlyCompleteLatestRequest(): Unit = runBlocking {
        // Arrange.
        torchControl.requestControl = neverCompleteTorchRequestControl

        val deferred = torchControl.setTorchAsync(true)
        val fakeRequestControl =
            FakeUseCaseCameraRequestControl().apply { setTorchResult = CompletableDeferred() }

        // Act. Simulate the UseCaseCamera is recreated.
        torchControl.requestControl = fakeRequestControl
        // Act. Set Torch mode again.
        val deferred2 = torchControl.setTorchAsync(false)
        // Simulate setTorch is completed in the recreated UseCaseCamera
        fakeRequestControl.setTorchResult.complete(Result3A(status = Result3A.Status.OK))

        // Assert. The previous setTorch task should be cancelled
        assertThrows<CameraControl.OperationCanceledException> { deferred.awaitWithTimeout() }
        // Assert. The latest setTorch task should be completed.
        Truth.assertThat(deferred2.awaitWithTimeout()).isNotNull()
    }

    @Test
    fun setRequestControl_whenTorchModeIsNull_requestControlNotCalled(): Unit = runBlocking {
        // Arrange: torchMode is initially null
        val requestControl = FakeUseCaseCameraRequestControl()
        torchControl.torchMode = null // Ensure torchMode is null

        // Act: Set requestControl again without explicitly setting torchMode
        torchControl.requestControl = requestControl

        // Assert: setTorchOnAsync or setTorchOffAsync should not be called on
        // UseCaseCameraRequestControl
        Truth.assertThat(requestControl.setTorchCalls).isEmpty()
    }

    @Test
    fun setRequestControl_afterTorchEnabled_requestControlCalledWithTorchOn(): Unit = runBlocking {
        // Arrange: torchMode is initially null
        val requestControl = FakeUseCaseCameraRequestControl()
        torchControl.setTorchAsync(true)

        // Act: Set requestControl again without explicitly setting torchMode
        torchControl.requestControl = requestControl

        // Assert: setTorchOnAsync or setTorchOffAsync should not be called on
        // UseCaseCameraRequestControl
        Truth.assertThat(requestControl.setTorchCalls).contains(true)
    }

    @Test
    fun setRequestControl_afterTorchDisabled_requestControlCalledWithTorchOff(): Unit =
        runBlocking {
            // Arrange: torchMode is initially null
            val requestControl = FakeUseCaseCameraRequestControl()
            torchControl.setTorchAsync(false)

            // Act: Set requestControl again without explicitly setting torchMode
            torchControl.requestControl = requestControl

            // Assert: setTorchOnAsync or setTorchOffAsync should not be called on
            // UseCaseCameraRequestControl
            Truth.assertThat(requestControl.setTorchCalls).contains(false)
        }

    @Test
    fun torchMode_isNull_afterReset() {
        // Arrange: Set torch to ON, so torchMode is not null
        torchControl.setTorchAsync(true)
        Truth.assertThat(torchControl.torchStateLiveData.value).isEqualTo(TorchState.ON)
        Truth.assertThat(torchControl.torchMode).isNotNull()

        // Act: Call reset
        torchControl.reset()

        // Assert: torchMode should be null after reset
        Truth.assertThat(torchControl.torchMode).isNull()
    }

    @Test
    fun setTorchAsync_waitsForBothState3AAndSetTorchCompletion(): Unit = runBlocking {
        val pendingRequestControl =
            FakeUseCaseCameraRequestControl().apply {
                addParameterResult = CompletableDeferred()
                setTorchResult = CompletableDeferred()
            }
        val fakeCameraProperties = FakeCameraProperties(metadata)
        val state3A =
            State3AControl(fakeCameraProperties, NoOpAutoFlashAEModeDisabler, fakeUseCaseThreads)
                .apply { requestControl = pendingRequestControl }
        val control =
            TorchControl(fakeCameraProperties, state3A, fakeUseCaseThreads).apply {
                requestControl = pendingRequestControl
            }

        val signal = control.setTorchAsync(true)
        Truth.assertThat(signal.isCompleted).isFalse()

        // Completing only setTorchResult (e.g. SUBMIT_FAILED or cancelled update3A) must not
        // complete setTorchAsync before State3AControl's repeating request lands.
        pendingRequestControl.setTorchResult.complete(Result3A(status = Result3A.Status.OK))
        Truth.assertThat(signal.isCompleted).isFalse()

        pendingRequestControl.addParameterResult.complete(Unit)
        Truth.assertThat(signal.awaitWithTimeout()).isNotNull()
    }

    @Test
    fun setTorchAsync_completesAfterTimeout_whenState3AStalls() {
        val testScope = TestScope()
        val testDispatcher = StandardTestDispatcher(testScope.testScheduler)
        val threads = UseCaseThreads(testScope, testDispatcher.asExecutor(), testDispatcher)
        val stalledRequestControl =
            FakeUseCaseCameraRequestControl().apply {
                addParameterResult = CompletableDeferred()
                setTorchResult = CompletableDeferred(Result3A(status = Result3A.Status.OK))
            }
        val fakeCameraProperties = FakeCameraProperties(metadata)
        val state3A =
            State3AControl(fakeCameraProperties, NoOpAutoFlashAEModeDisabler, threads).apply {
                requestControl = stalledRequestControl
            }
        val control =
            TorchControl(fakeCameraProperties, state3A, threads).apply {
                requestControl = stalledRequestControl
            }

        val signal = control.setTorchAsync(true)
        testScope.testScheduler.runCurrent()
        Truth.assertThat(signal.isCompleted).isFalse()

        val timeoutMs =
            TimeUnit.NANOSECONDS.toMillis(CameraGraph.Constants3A.DEFAULT_TIME_LIMIT_NS) +
                CHECK_3A_TIMEOUT_BUFFER_IN_MS
        testScope.testScheduler.advanceTimeBy(timeoutMs - 1)
        testScope.testScheduler.runCurrent()
        Truth.assertThat(signal.isCompleted).isFalse()

        testScope.testScheduler.advanceTimeBy(1)
        testScope.testScheduler.runCurrent()
        Truth.assertThat(signal.isCompleted).isTrue()
    }

    @Test
    fun setTorchAsync_completesImmediatelyWithoutExtraWait_whenTorch3ATimesOut() {
        val testScope = TestScope()
        val testDispatcher = StandardTestDispatcher(testScope.testScheduler)
        val threads = UseCaseThreads(testScope, testDispatcher.asExecutor(), testDispatcher)
        val stalledRequestControl =
            FakeUseCaseCameraRequestControl().apply {
                addParameterResult = CompletableDeferred()
                setTorchResult =
                    CompletableDeferred(Result3A(status = Result3A.Status.TIME_LIMIT_REACHED))
            }
        val fakeCameraProperties = FakeCameraProperties(metadata)
        val state3A =
            State3AControl(fakeCameraProperties, NoOpAutoFlashAEModeDisabler, threads).apply {
                requestControl = stalledRequestControl
            }
        val control =
            TorchControl(fakeCameraProperties, state3A, threads).apply {
                requestControl = stalledRequestControl
            }

        val signal = control.setTorchAsync(true)
        testScope.testScheduler.runCurrent()
        Truth.assertThat(signal.isCompleted).isTrue()
    }

    @Test
    fun setTorchAsync_failsWithOperationCanceled_whenScopeCancelledWithoutReset(): Unit =
        runBlocking {
            val testScope = TestScope()
            val testDispatcher = StandardTestDispatcher(testScope.testScheduler)
            val threads = UseCaseThreads(testScope, testDispatcher.asExecutor(), testDispatcher)
            val stalledRequestControl =
                FakeUseCaseCameraRequestControl().apply {
                    addParameterResult = CompletableDeferred()
                    setTorchResult = CompletableDeferred()
                }
            val fakeCameraProperties = FakeCameraProperties(metadata)
            val state3A =
                State3AControl(fakeCameraProperties, NoOpAutoFlashAEModeDisabler, threads).apply {
                    requestControl = stalledRequestControl
                }
            val control =
                TorchControl(fakeCameraProperties, state3A, threads).apply {
                    requestControl = stalledRequestControl
                }

            val signal = control.setTorchAsync(true)
            testScope.testScheduler.runCurrent()
            Truth.assertThat(signal.isCompleted).isFalse()

            testScope.cancel()
            testScope.testScheduler.runCurrent()
            assertThrows<CameraControl.OperationCanceledException> { signal.awaitWithTimeout() }
        }

    private suspend fun <T> Deferred<T>.awaitWithTimeout(
        timeMillis: Long = TimeUnit.SECONDS.toMillis(5)
    ) = withTimeout(timeMillis) { await() }
}
