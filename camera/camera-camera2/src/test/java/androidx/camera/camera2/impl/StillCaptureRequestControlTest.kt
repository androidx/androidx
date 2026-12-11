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

package androidx.camera.camera2.impl

import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CaptureRequest
import android.util.Range
import androidx.camera.camera2.adapter.CameraSessionLifecycleAdapter
import androidx.camera.camera2.adapter.CameraStateAdapter
import androidx.camera.camera2.adapter.CaptureConfigAdapter
import androidx.camera.camera2.adapter.GraphStateToCameraStateAdapter
import androidx.camera.camera2.adapter.RobolectricCameraPipeTestRunner
import androidx.camera.camera2.adapter.ZslControlNoOpImpl
import androidx.camera.camera2.compat.workaround.NoOpTemplateParamsOverride
import androidx.camera.camera2.compat.workaround.NotUseFlashModeTorchFor3aUpdate
import androidx.camera.camera2.compat.workaround.NotUseTorchAsFlash
import androidx.camera.camera2.config.UseCaseCameraContext
import androidx.camera.camera2.pipe.GraphState
import androidx.camera.camera2.pipe.StreamId
import androidx.camera.camera2.pipe.testing.FakeFrameInfo
import androidx.camera.camera2.pipe.testing.FakeRequestFailure
import androidx.camera.camera2.pipe.testing.FakeRequestMetadata
import androidx.camera.camera2.testing.FakeCameraGraph
import androidx.camera.camera2.testing.FakeCameraGraphSession
import androidx.camera.camera2.testing.FakeCameraProperties
import androidx.camera.camera2.testing.FakeState3AControlCreator
import androidx.camera.camera2.testing.FakeSurface
import androidx.camera.camera2.testing.FakeUseCaseCameraRequestControl
import androidx.camera.camera2.testing.FakeUseCaseSurfaceManager
import androidx.camera.common.CameraFrameNumber
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY
import androidx.camera.core.ImageCapture.FLASH_MODE_OFF
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.impl.CaptureConfig
import androidx.camera.core.impl.SessionConfig
import androidx.camera.testing.impl.fakes.FakeUseCase
import com.google.common.truth.Truth.assertThat
import com.google.common.util.concurrent.ListenableFuture
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.job
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.internal.DoNotInstrument

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricCameraPipeTestRunner::class)
@DoNotInstrument
@Config(sdk = [Config.ALL_SDKS])
class StillCaptureRequestControlTest {
    private val testScope = TestScope()
    private val testDispatcher = StandardTestDispatcher(testScope.testScheduler)

    private val fakeUseCaseThreads by lazy {
        UseCaseThreads(testScope, testDispatcher.asExecutor(), testDispatcher)
    }
    private val fakeCameraProperties = FakeCameraProperties()
    private val fakeSurface = FakeSurface()
    private val cameraSessionLifecycleAdapter = CameraSessionLifecycleAdapter()
    private val cameraStateAdapter = CameraStateAdapter(cameraSessionLifecycleAdapter)

    private lateinit var fakeCameraGraphSession: FakeCameraGraphSession
    private lateinit var fakeCameraGraph: FakeCameraGraph
    private lateinit var fakeUseCaseCameraContext: UseCaseCameraContext

    private lateinit var fakeConfigAdapter: CaptureConfigAdapter
    private lateinit var fakeUseCaseCameraState: UseCaseCameraState

    private val fakeState3ARequestControl = FakeUseCaseCameraRequestControl()

    private val fakeState3AControl: State3AControl =
        FakeState3AControlCreator.createState3AControl(
            requestControl = fakeState3ARequestControl,
            threads = fakeUseCaseThreads,
        )

    private lateinit var useCaseCameraRequestControl: UseCaseCameraRequestControlImpl

    private val flashControl =
        FlashControl(
            fakeCameraProperties,
            fakeState3AControl,
            fakeUseCaseThreads,
            TorchControl(fakeCameraProperties, fakeState3AControl, fakeUseCaseThreads),
            NotUseFlashModeTorchFor3aUpdate,
        )

    private val stillCaptureRequestControl =
        StillCaptureRequestControl(flashControl, fakeUseCaseThreads, cameraSessionLifecycleAdapter)

    private val captureConfigList =
        listOf(
            CaptureConfig.Builder().apply { addSurface(fakeSurface) }.build(),
            CaptureConfig.Builder().apply { addSurface(fakeSurface) }.build(),
        )

    @Before
    fun setUp() {
        stillCaptureRequestControl.setNewRequestControl()
    }

    @After
    fun tearDown() {
        fakeSurface.close()
    }

    @Test
    fun captureRequestsNotSubmitted_whenCameraIsSetButSurfaceSetupIncomplete() =
        runTest(testDispatcher) {
            stillCaptureRequestControl.setNewRequestControl(CompletableDeferred())
            stillCaptureRequestControl.issueCaptureRequests()

            advanceUntilIdle()
            assertThat(fakeCameraGraphSession.submittedRequests.size).isEqualTo(0)
        }

    @Test
    fun captureRequestsNotSubmitted_whenCameraIsSetButSurfaceSetupUnsuccessful() =
        runTest(testDispatcher) {
            stillCaptureRequestControl.setNewRequestControl(CompletableDeferred(false))
            stillCaptureRequestControl.issueCaptureRequests()

            advanceUntilIdle()
            assertThat(fakeCameraGraphSession.submittedRequests.size).isEqualTo(0)
        }

    @Test
    fun captureRequestsSubmitted_whenCameraIsSetAndSurfaceSetupSuccessful() =
        runTest(testDispatcher) {
            stillCaptureRequestControl.issueCaptureRequests()

            advanceUntilIdle()
            assertThat(fakeCameraGraphSession.submittedRequests.size)
                .isEqualTo(captureConfigList.size)
        }

    @Test
    fun captureRequestsSubmitted_whenSurfaceSetupCompletedAfterCaptureRequest() =
        runTest(testDispatcher) {
            val isSurfaceSetupSuccessful = CompletableDeferred<Boolean>()
            stillCaptureRequestControl.setNewRequestControl(isSurfaceSetupSuccessful)
            stillCaptureRequestControl.issueCaptureRequests()
            isSurfaceSetupSuccessful.complete(true)

            advanceUntilIdle()
            assertThat(fakeCameraGraphSession.submittedRequests.size)
                .isEqualTo(captureConfigList.size)
        }

    @Test
    fun captureRequestsNotSubmitted_whenCameraIsNull() =
        runTest(testDispatcher) {
            stillCaptureRequestControl.requestControl = null

            stillCaptureRequestControl.issueCaptureRequests()

            advanceUntilIdle()
            assertThat(fakeCameraGraphSession.submittedRequests.size).isEqualTo(0)
        }

    @Test
    fun captureRequestsSubmittedAfterCameraIsAvailable_whenCameraIsNull() =
        runTest(testDispatcher) {
            stillCaptureRequestControl.requestControl = null

            stillCaptureRequestControl.issueCaptureRequests()
            advanceUntilIdle()

            // new camera is attached
            stillCaptureRequestControl.setNewRequestControl()

            // the previous request should be submitted in the new camera
            advanceUntilIdle()
            assertThat(fakeCameraGraphSession.submittedRequests.size)
                .isEqualTo(captureConfigList.size)
        }

    @Test
    fun pendingCaptureRequestsSubmittedAfterRepeatingRequest_whenNewDeferredCameraIsSet() =
        runTest(testDispatcher) {
            stillCaptureRequestControl.requestControl = null
            stillCaptureRequestControl.issueCaptureRequests()
            advanceUntilIdle()

            initUseCaseCameraScopeObjects(CompletableDeferred(true))
            val deferredRequestControl =
                DeferredUseCaseCameraRequestControl(
                    { useCaseCameraRequestControl },
                    fakeUseCaseThreads,
                )

            // Simulate UseCaseManager.beginComponentCreation order:
            // 1. A prior control queues work that initializes DeferredUseCaseCameraRequestControl
            fakeState3AControl.requestControl = deferredRequestControl
            // 2. StillCaptureRequestControl is attached and queues trySubmitPendingRequests()
            stillCaptureRequestControl.requestControl = deferredRequestControl
            // 3. updateRunningUseCases queues updateRepeatingRequestAsync() with SessionConfig
            val expectedFpsRange = Range(15, 15)
            val fakeUseCase =
                FakeUseCase().apply {
                    updateSessionConfigForTesting(
                        SessionConfig.Builder()
                            .setTemplateType(CameraDevice.TEMPLATE_PREVIEW)
                            .addSurface(fakeSurface)
                            .setExpectedFrameRateRange(expectedFpsRange)
                            .build()
                    )
                }
            deferredRequestControl.updateRepeatingRequestAsync(
                isPrimary = true,
                runningUseCases = listOf(fakeUseCase),
            )

            advanceUntilIdle()

            // Verify repeating request ran and populated SESSION_CONFIG before capture submission
            assertThat(fakeCameraGraphSession.repeatingRequests).isNotEmpty()
            assertThat(fakeCameraGraphSession.submittedRequests).hasSize(captureConfigList.size)
            assertThat(
                    fakeCameraGraphSession.submittedRequests
                        .first()[CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE]
                )
                .isEqualTo(expectedFpsRange)
        }

    @Test
    fun captureRequestsComplete_onTotalCaptureOfAllRequests(): Unit =
        runTest(testDispatcher) {
            val requestFuture = stillCaptureRequestControl.issueCaptureRequests()

            advanceUntilIdle()
            assumeTrue(fakeCameraGraphSession.submittedRequests.size == captureConfigList.size)

            fakeCameraGraphSession.submittedRequests.forEach { request ->
                request.listeners.forEach { listener ->
                    listener.onTotalCaptureResult(
                        FakeRequestMetadata(),
                        CameraFrameNumber(0),
                        FakeFrameInfo(),
                    )
                }
            }

            advanceUntilIdle()
            requestFuture.completes()
        }

    @Test
    fun captureRequestsFailWithTimeout_onTotalCaptureOfSomeRequests(): Unit =
        runTest(testDispatcher) {
            val requestFuture = stillCaptureRequestControl.issueCaptureRequests()

            advanceUntilIdle()
            assumeTrue(fakeCameraGraphSession.submittedRequests.size == captureConfigList.size)

            fakeCameraGraphSession.submittedRequests.first().let { request ->
                request.listeners.forEach { listener ->
                    listener.onTotalCaptureResult(
                        FakeRequestMetadata(),
                        CameraFrameNumber(0),
                        FakeFrameInfo(),
                    )
                }
            }

            advanceUntilIdle()
            requestFuture.failsWithTimeout()
        }

    @Test
    fun captureRequestsFailWithCaptureFailedError_onFailed(): Unit =
        runTest(testDispatcher) {
            val requestFuture = stillCaptureRequestControl.issueCaptureRequests()
            val fakeRequestMetadata = FakeRequestMetadata()
            val frameNumber = CameraFrameNumber(0)

            advanceUntilIdle()
            assumeTrue(fakeCameraGraphSession.submittedRequests.size == captureConfigList.size)

            fakeCameraGraphSession.submittedRequests.first().let { request ->
                request.listeners.forEach { listener ->
                    listener.onFailed(
                        fakeRequestMetadata,
                        frameNumber,
                        FakeRequestFailure(fakeRequestMetadata, frameNumber),
                    )
                }
            }

            advanceUntilIdle()
            requestFuture.failsWithCaptureFailedError()
        }

    @Test
    fun captureRequestsSubmittedToNextCamera_onAborted(): Unit =
        runTest(testDispatcher) {
            stillCaptureRequestControl.issueCaptureRequests()

            // waits for requests to be submitted before camera is closing
            advanceUntilIdle()
            assumeTrue(fakeCameraGraphSession.submittedRequests.size == captureConfigList.size)

            // simulates previous camera closing and thus reporting onAborted
            fakeCameraGraphSession.submittedRequests.first().let { request ->
                request.listeners.forEach { listener -> listener.onAborted(request) }
            }

            // new camera is attached
            stillCaptureRequestControl.setNewRequestControl()

            // the previous request should be submitted again in the new camera
            advanceUntilIdle()
            assertThat(fakeCameraGraphSession.submittedRequests.size)
                .isEqualTo(captureConfigList.size)
        }

    @Test
    fun captureRequestsNotSubmittedToSameCamera_onAborted(): Unit =
        runTest(testDispatcher) {
            stillCaptureRequestControl.issueCaptureRequests()

            // waits for requests to be submitted before camera is simulated to be closed
            advanceUntilIdle()
            assumeTrue(fakeCameraGraphSession.submittedRequests.size == captureConfigList.size)
            val submittedRequests = fakeCameraGraphSession.submittedRequests.toList()

            // clear previous request submission info
            fakeCameraGraphSession.submittedRequests.clear()

            // simulates onAborted being invoked due to previous camera closing
            submittedRequests.first().let { request ->
                request.listeners.forEach { listener -> listener.onAborted(request) }
            }

            // since new camera has not been set, no other request should have been submitted
            advanceUntilIdle()
            assertThat(fakeCameraGraphSession.submittedRequests.size).isEqualTo(0)
        }

    @Test
    fun captureRequestsSubmittedToSameCamera_onAbortedAndSessionRestarted(): Unit =
        runTest(testDispatcher) {
            stillCaptureRequestControl.issueCaptureRequests()

            // waits for requests to be submitted before camera session is aborted
            advanceUntilIdle()
            assumeTrue(fakeCameraGraphSession.submittedRequests.size == captureConfigList.size)
            val submittedRequests = fakeCameraGraphSession.submittedRequests.toList()

            // clear previous request submission info
            fakeCameraGraphSession.submittedRequests.clear()

            // simulates onAborted being invoked due to in-place session disconnect (e.g.
            // ERROR_CAMERA_DEVICE recovery)
            submittedRequests.first().let { request ->
                request.listeners.forEach { listener -> listener.onAborted(request) }
            }

            // before session restarts, no request should have been resubmitted
            advanceUntilIdle()
            assertThat(fakeCameraGraphSession.submittedRequests.size).isEqualTo(0)

            // simulates the same CameraGraph restarting and entering GraphStateStarted
            cameraStateAdapter.onGraphStateUpdated(fakeCameraGraph, GraphState.GraphStateStarted)

            // the pending request should now be resubmitted to the same camera
            advanceUntilIdle()
            assertThat(fakeCameraGraphSession.submittedRequests.size)
                .isEqualTo(captureConfigList.size)
        }

    @Test
    fun captureRequestsSubmittedToSameCamera_whenSessionRestartedBeforeOnAbortedDispatched(): Unit =
        runTest(testDispatcher) {
            stillCaptureRequestControl.issueCaptureRequests()

            // waits for requests to be submitted before camera session is aborted
            advanceUntilIdle()
            assumeTrue(fakeCameraGraphSession.submittedRequests.size == captureConfigList.size)
            val submittedRequests = fakeCameraGraphSession.submittedRequests.toList()
            fakeCameraGraphSession.submittedRequests.clear()

            // Simulate a fast in-place session restart where GraphStateStarted (onSessionStarted)
            // fires before or concurrently with onAborted (without draining the sequential
            // executor in between).
            cameraStateAdapter.onGraphStateUpdated(fakeCameraGraph, GraphState.GraphStateStarted)
            submittedRequests.first().let { request ->
                request.listeners.forEach { listener -> listener.onAborted(request) }
            }

            advanceUntilIdle()
            assertThat(fakeCameraGraphSession.submittedRequests.size)
                .isEqualTo(captureConfigList.size)
        }

    @Test
    fun captureRequestsNotImmediatelyRetriedWhenSessionStopped_afterInitialSessionStart(): Unit =
        runTest(testDispatcher) {
            // Capture is submitted right after surface setup (during GraphStateStarting, before
            // the initial GraphStateStarted increments sessionStartCount from 0 to 1).
            stillCaptureRequestControl.issueCaptureRequests()
            advanceUntilIdle()
            assumeTrue(fakeCameraGraphSession.submittedRequests.size == captureConfigList.size)
            val submittedRequests = fakeCameraGraphSession.submittedRequests.toList()
            fakeCameraGraphSession.submittedRequests.clear()

            // Initial session finishes starting (sessionStartCount becomes 1, isSessionStarted =
            // true).
            cameraStateAdapter.onGraphStateUpdated(fakeCameraGraph, GraphState.GraphStateStarted)
            advanceUntilIdle()

            // The session later stops and aborts the capture with ERROR_CAMERA_CLOSED.
            cameraStateAdapter.onGraphStateUpdated(fakeCameraGraph, GraphState.GraphStateStopped)
            submittedRequests.first().let { request ->
                request.listeners.forEach { listener -> listener.onAborted(request) }
            }

            // Even though submittedSessionStartCount (0) != sessionStartCount (1), the session is
            // currently stopped, so it must wait in pendingRequests instead of retrying
            // immediately.
            advanceUntilIdle()
            assertThat(fakeCameraGraphSession.submittedRequests.size).isEqualTo(0)

            // When the session starts again, the pending request is retried.
            cameraStateAdapter.onGraphStateUpdated(fakeCameraGraph, GraphState.GraphStateStarted)
            advanceUntilIdle()
            assertThat(fakeCameraGraphSession.submittedRequests.size)
                .isEqualTo(captureConfigList.size)
        }

    @Test
    fun captureRequestsSubmittedToNextCamera_whenCameraIsClosed(): Unit =
        runTest(testDispatcher) {
            fakeCameraGraph.close()

            stillCaptureRequestControl.issueCaptureRequests()

            // making sure issuing is attempted before new camera is not attached
            advanceUntilIdle()

            stillCaptureRequestControl.setNewRequestControl()

            // the previous request should be submitted in the new camera
            advanceUntilIdle()
            assertThat(fakeCameraGraphSession.submittedRequests.size)
                .isEqualTo(captureConfigList.size)
        }

    @Test
    fun captureRequestsNotResubmitted_whenNewCameraIsSet() =
        runTest(testDispatcher) {
            stillCaptureRequestControl.issueCaptureRequests()
            advanceUntilIdle()

            // simulates previous camera closing and new camera being set
            stillCaptureRequestControl.setNewRequestControl()

            advanceUntilIdle()
            assertThat(fakeCameraGraphSession.submittedRequests.size).isEqualTo(0)
        }

    @Test
    fun notSubmittedAgain_whenNewCameraIsSetAfterSuccessfullySubmittingPendingRequests() =
        runTest(testDispatcher) {
            stillCaptureRequestControl.issueCaptureRequests()

            // waits for requests to be submitted before camera is closing
            advanceUntilIdle()

            // simulates previous camera closing
            fakeCameraGraphSession.submittedRequests.first().let { request ->
                request.listeners.forEach { listener -> listener.onAborted(request) }
            }

            // new camera is attached
            stillCaptureRequestControl.setNewRequestControl()

            // the previous request should be submitted again in the new camera
            advanceUntilIdle()

            // new camera is attached again
            stillCaptureRequestControl.setNewRequestControl()

            // since the previous request was successful, it should not be submitted again
            assertThat(fakeCameraGraphSession.submittedRequests.size).isEqualTo(0)
        }

    @Test
    fun noPendingRequestRemaining_whenReset() =
        runTest(testDispatcher) {
            // simulate adding to pending list
            stillCaptureRequestControl.requestControl = null
            stillCaptureRequestControl.issueCaptureRequests()
            stillCaptureRequestControl.issueCaptureRequests()

            // reset after all operations are done
            advanceUntilIdle()
            stillCaptureRequestControl.reset()

            // new camera is attached
            stillCaptureRequestControl.setNewRequestControl()

            // if no new request submitted, it should imply all pending requests were cleared
            advanceUntilIdle()
            assertThat(fakeCameraGraphSession.submittedRequests.size).isEqualTo(0)
        }

    @Test
    fun allPendingRequestsAreCancelled_whenReset() =
        runTest(testDispatcher) {
            // simulate adding to pending list
            stillCaptureRequestControl.requestControl = null
            val requestFutures =
                listOf(
                    stillCaptureRequestControl.issueCaptureRequests(),
                    stillCaptureRequestControl.issueCaptureRequests(),
                )

            // reset after all operations are done
            advanceUntilIdle()
            stillCaptureRequestControl.reset()

            advanceUntilIdle()
            requestFutures.forEach { it.failsWithCameraClosedError() }
        }

    @Test
    fun cancelledInFlightRequest_onSessionStopThenRestart_notResubmitted() =
        runTest(testDispatcher) {
            cameraStateAdapter.onGraphStateUpdated(fakeCameraGraph, GraphState.GraphStateStarted)
            val requestFuture = stillCaptureRequestControl.issueCaptureRequests()
            advanceUntilIdle()
            assertThat(fakeCameraGraphSession.submittedRequests).hasSize(captureConfigList.size)
            val submittedRequests = fakeCameraGraphSession.submittedRequests.toList()
            fakeCameraGraphSession.submittedRequests.clear()

            // Simulate ImageCapture.onSessionStop() -> RequestWithCallback.abort() cancelling the
            // capture request future before the HAL reports ERROR_CAMERA_CLOSED.
            requestFuture.cancel(true)
            cameraStateAdapter.onGraphStateUpdated(fakeCameraGraph, GraphState.GraphStateStopped)
            submittedRequests.first().let { request ->
                request.listeners.forEach { listener -> listener.onAborted(request) }
            }
            advanceUntilIdle()

            // Simulate ON_START restarting the session (and also attaching a new camera).
            cameraStateAdapter.onGraphStateUpdated(fakeCameraGraph, GraphState.GraphStateStarted)
            advanceUntilIdle()
            assertThat(fakeCameraGraphSession.submittedRequests).isEmpty()

            stillCaptureRequestControl.setNewRequestControl()
            advanceUntilIdle()
            assertThat(fakeCameraGraphSession.submittedRequests).isEmpty()
        }

    @Test
    fun cancelledInFlightRequest_preservesCapturePipelinePostCaptureRestoration() =
        runTest(testDispatcher) {
            val preCaptureGate = CompletableDeferred<Unit>()
            fakeCameraGraphSession.lock3ASuspendGate = preCaptureGate

            // MAXIMIZE_QUALITY + USE_TORCH_AS_FLASH with FLASH_MODE_OFF routes through
            // CapturePipelineImpl.defaultNoFlashCapture(lock3ARequired = true), locking AF in
            // PRE_CAPTURE and unlocking AF in NonCancellable POST_CAPTURE.
            val requestFuture =
                stillCaptureRequestControl.issueCaptureRequests(
                    captureConfigList,
                    ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY,
                    ImageCapture.FLASH_TYPE_USE_TORCH_AS_FLASH,
                )
            advanceUntilIdle()
            assertThat(fakeCameraGraphSession.lock3ACallCount).isEqualTo(1)
            assertThat(fakeCameraGraphSession.unlock3ACallCount).isEqualTo(0)

            // Cancel while CapturePipeline is suspended in PRE_CAPTURE.
            requestFuture.cancel(true)
            preCaptureGate.complete(Unit)
            advanceUntilIdle()

            assertThat(fakeCameraGraphSession.submittedRequests).hasSize(captureConfigList.size)
            val submittedRequests = fakeCameraGraphSession.submittedRequests.toList()
            fakeCameraGraphSession.submittedRequests.clear()

            submittedRequests.forEach { request ->
                request.listeners.forEach { listener ->
                    listener.onTotalCaptureResult(
                        FakeRequestMetadata(),
                        CameraFrameNumber(0),
                        FakeFrameInfo(),
                    )
                }
            }
            advanceUntilIdle()

            assertThat(requestFuture.isCancelled).isTrue()
            assertThat(fakeCameraGraphSession.unlock3ACallCount).isEqualTo(1)
            assertThat(fakeCameraGraphSession.submittedRequests).isEmpty()
        }

    @Test
    fun cancelledInFlightRequest_withNewCameraBeforeOnAborted_notImmediatelyRetried() =
        runTest(testDispatcher) {
            val requestFuture = stillCaptureRequestControl.issueCaptureRequests()
            advanceUntilIdle()
            assertThat(fakeCameraGraphSession.submittedRequests).hasSize(captureConfigList.size)
            val oldSubmittedRequests = fakeCameraGraphSession.submittedRequests.toList()

            // Simulate partial unbind of ImageCapture while Preview stays bound: requestFuture is
            // cancelled and a new UseCaseCamera is attached before old HAL reports onAborted.
            requestFuture.cancel(true)
            stillCaptureRequestControl.setNewRequestControl()
            oldSubmittedRequests.first().let { request ->
                request.listeners.forEach { listener -> listener.onAborted(request) }
            }
            advanceUntilIdle()

            assertThat(fakeCameraGraphSession.submittedRequests).isEmpty()
        }

    @Test
    fun cancelledPendingRequest_whenCameraIsNull_notSubmittedWhenCameraAttached() =
        runTest(testDispatcher) {
            stillCaptureRequestControl.requestControl = null
            val requestFuture = stillCaptureRequestControl.issueCaptureRequests()
            advanceUntilIdle()

            requestFuture.cancel(true)
            stillCaptureRequestControl.setNewRequestControl()
            advanceUntilIdle()

            assertThat(fakeCameraGraphSession.submittedRequests).isEmpty()
        }

    @Test
    fun cancelledRequest_whileAwaitingSurfaceSetup_notSubmittedWhenSurfaceSetupCompletes() =
        runTest(testDispatcher) {
            val isSurfaceSetupSuccessful = CompletableDeferred<Boolean>()
            stillCaptureRequestControl.setNewRequestControl(isSurfaceSetupSuccessful)

            val requestFuture = stillCaptureRequestControl.issueCaptureRequests()
            advanceUntilIdle()

            requestFuture.cancel(true)
            isSurfaceSetupSuccessful.complete(true)
            advanceUntilIdle()

            assertThat(fakeCameraGraphSession.submittedRequests).isEmpty()
        }

    @Test
    fun cancelledRequest_whileAwaitingFlashModeUpdate_notSubmittedWhenFlashUpdateCompletes() =
        runTest(testDispatcher) {
            val flashUpdateGate = CompletableDeferred<Unit>()
            fakeState3ARequestControl.addParameterResult = flashUpdateGate
            flashControl.requestControl = fakeState3ARequestControl
            flashControl.setFlashAsync(FLASH_MODE_OFF)

            val requestFuture = stillCaptureRequestControl.issueCaptureRequests()
            advanceUntilIdle()
            assertThat(fakeCameraGraphSession.submittedRequests).isEmpty()

            requestFuture.cancel(true)
            flashUpdateGate.complete(Unit)
            advanceUntilIdle()

            assertThat(fakeCameraGraphSession.submittedRequests).isEmpty()
        }

    @Test
    fun inFlightRequestsAreFailedWithCameraClosed_whenResetAndNeverResubmittedOnNewCamera() =
        runTest(testDispatcher) {
            val requestFuture = stillCaptureRequestControl.issueCaptureRequests()
            advanceUntilIdle()
            assertThat(fakeCameraGraphSession.submittedRequests).hasSize(captureConfigList.size)
            val oldSubmittedRequests = fakeCameraGraphSession.submittedRequests.toList()

            // Simulate camera removal/unbind (reset) while capture is still in flight with no
            // terminal callback from CameraPipe.
            stillCaptureRequestControl.requestControl = null
            stillCaptureRequestControl.reset()
            advanceUntilIdle()

            requestFuture.failsWithCameraClosedError()
            // The awaitAll waiter coroutine must also be cancelled so the closed requestControl is
            // not retained on @CameraScope's sequentialScope when no terminal callback arrives.
            assertThat(
                    fakeUseCaseThreads.sequentialScope.coroutineContext.job.children
                        .filter { it.isActive }
                        .toList()
                )
                .isEmpty()

            // Late onAborted from old session must not re-enqueue the reset request.
            oldSubmittedRequests.first().let { request ->
                request.listeners.forEach { listener -> listener.onAborted(request) }
            }
            stillCaptureRequestControl.setNewRequestControl()
            advanceUntilIdle()

            assertThat(fakeCameraGraphSession.submittedRequests).isEmpty()
        }

    @Test
    fun inFlightRequestAwaitingSurfaceSetup_failedImmediatelyOnReset() =
        runTest(testDispatcher) {
            val surfaceSetupGate = CompletableDeferred<Boolean>()
            stillCaptureRequestControl.setNewRequestControl(surfaceSetupGate)

            val requestFuture = stillCaptureRequestControl.issueCaptureRequests()
            advanceUntilIdle()
            assertThat(requestFuture.isDone).isFalse()

            stillCaptureRequestControl.reset()
            advanceUntilIdle()
            requestFuture.failsWithCameraClosedError()

            surfaceSetupGate.complete(true)
            advanceUntilIdle()
            assertThat(fakeCameraGraphSession.submittedRequests).isEmpty()
        }

    @Test
    fun inFlightRequestAwaitingFlashModeUpdate_failedImmediatelyOnReset() =
        runTest(testDispatcher) {
            val flashUpdateGate = CompletableDeferred<Unit>()
            fakeState3ARequestControl.addParameterResult = flashUpdateGate
            flashControl.requestControl = fakeState3ARequestControl
            flashControl.setFlashAsync(FLASH_MODE_OFF)

            val requestFuture = stillCaptureRequestControl.issueCaptureRequests()
            advanceUntilIdle()
            assertThat(requestFuture.isDone).isFalse()
            assertThat(fakeCameraGraphSession.submittedRequests).isEmpty()

            stillCaptureRequestControl.reset()
            advanceUntilIdle()
            requestFuture.failsWithCameraClosedError()

            flashUpdateGate.complete(Unit)
            advanceUntilIdle()
            assertThat(fakeCameraGraphSession.submittedRequests).isEmpty()
        }

    @Test
    fun newRequestIssuedImmediatelyAfterReset_isNotCancelledByEarlierReset() =
        runTest(testDispatcher) {
            val oldFuture = stillCaptureRequestControl.issueCaptureRequests()
            advanceUntilIdle()
            assertThat(fakeCameraGraphSession.submittedRequests).hasSize(captureConfigList.size)
            fakeCameraGraphSession.submittedRequests.clear()

            // Call reset() and immediately issue a new capture before sequentialScope drains.
            stillCaptureRequestControl.reset()
            val newFuture = stillCaptureRequestControl.issueCaptureRequests()
            advanceUntilIdle()

            oldFuture.failsWithCameraClosedError()
            assertThat(newFuture.isDone).isFalse()
            assertThat(fakeCameraGraphSession.submittedRequests).hasSize(captureConfigList.size)

            fakeCameraGraphSession.submittedRequests.forEach { request ->
                request.listeners.forEach { listener ->
                    listener.onTotalCaptureResult(
                        FakeRequestMetadata(),
                        CameraFrameNumber(1),
                        FakeFrameInfo(),
                    )
                }
            }
            advanceUntilIdle()
            newFuture.completes()
        }

    @Test
    fun inFlightCaptureAwaitingSurfaceSetup_retriesOnNewCameraWhenOldControlCancelled() =
        runTest(testDispatcher) {
            val surfaceSetupGate = CompletableDeferred<Boolean>()
            stillCaptureRequestControl.setNewRequestControl(surfaceSetupGate)

            val requestFuture = stillCaptureRequestControl.issueCaptureRequests()
            advanceUntilIdle()
            assertThat(requestFuture.isDone).isFalse()

            // Simulate a partial rebind installing a new UseCaseCamera before the old control's
            // awaitSurfaceSetup() throws CancellationException.
            stillCaptureRequestControl.setNewRequestControl()
            advanceUntilIdle()
            assertThat(fakeCameraGraphSession.submittedRequests).isEmpty()

            surfaceSetupGate.cancel()
            advanceUntilIdle()

            // StillCaptureRequestControl must catch the old control's CancellationException, move
            // the capture to pending, and immediately retry on the already-installed new camera.
            assertThat(fakeCameraGraphSession.submittedRequests).hasSize(captureConfigList.size)
            fakeCameraGraphSession.submittedRequests.forEach { request ->
                request.listeners.forEach { listener ->
                    listener.onTotalCaptureResult(
                        FakeRequestMetadata(),
                        CameraFrameNumber(7),
                        FakeFrameInfo(),
                    )
                }
            }
            advanceUntilIdle()
            requestFuture.completes()
        }

    @Test
    fun pendingRequestDrainedAndAwaitingFlashModeUpdate_failedImmediatelyOnReset() =
        runTest(testDispatcher) {
            stillCaptureRequestControl.requestControl = null
            val requestFuture1 = stillCaptureRequestControl.issueCaptureRequests()
            val requestFuture2 = stillCaptureRequestControl.issueCaptureRequests()
            advanceUntilIdle()
            assertThat(requestFuture1.isDone).isFalse()
            assertThat(requestFuture2.isDone).isFalse()

            val flashUpdateGate = CompletableDeferred<Unit>()
            fakeState3ARequestControl.addParameterResult = flashUpdateGate
            flashControl.requestControl = fakeState3ARequestControl
            flashControl.setFlashAsync(FLASH_MODE_OFF)

            stillCaptureRequestControl.setNewRequestControl()
            advanceUntilIdle()
            assertThat(requestFuture1.isDone).isFalse()
            assertThat(requestFuture2.isDone).isFalse()
            assertThat(fakeCameraGraphSession.submittedRequests).isEmpty()

            // reset() must immediately fail all drained pending requests from the reset generation
            // and finish without blocking on mutex while submitRequest awaits flash mode update.
            stillCaptureRequestControl.reset()
            advanceUntilIdle()
            requestFuture1.failsWithCameraClosedError()
            requestFuture2.failsWithCameraClosedError()
            assertThat(
                    fakeUseCaseThreads.sequentialScope.coroutineContext.job.children.count {
                        it.isActive
                    }
                )
                .isEqualTo(1)

            flashUpdateGate.complete(Unit)
            advanceUntilIdle()
            assertThat(fakeCameraGraphSession.submittedRequests).isEmpty()
            assertThat(
                    fakeUseCaseThreads.sequentialScope.coroutineContext.job.children.count {
                        it.isActive
                    }
                )
                .isEqualTo(0)
        }

    @Test
    fun requestIssuedJustBeforeReset_failedWithoutSubmitting() =
        runTest(testDispatcher) {
            val requestFuture = stillCaptureRequestControl.issueCaptureRequests()
            stillCaptureRequestControl.reset()
            advanceUntilIdle()

            requestFuture.failsWithCameraClosedError()
            assertThat(fakeCameraGraphSession.submittedRequests).isEmpty()
        }

    @Test
    fun captureOnClosedDeferredRequestControl_retriesOnNewCamera() =
        runTest(testDispatcher) {
            val closedDeferredControl =
                DeferredUseCaseCameraRequestControl(
                    { error("Closed control must not initialize impl") },
                    fakeUseCaseThreads,
                )
            stillCaptureRequestControl.requestControl = closedDeferredControl
            closedDeferredControl.close()

            val requestFuture = stillCaptureRequestControl.issueCaptureRequests()
            advanceUntilIdle()
            assertThat(requestFuture.isDone).isFalse()

            stillCaptureRequestControl.setNewRequestControl()
            advanceUntilIdle()

            assertThat(fakeCameraGraphSession.submittedRequests).hasSize(captureConfigList.size)
            fakeCameraGraphSession.submittedRequests.forEach { request ->
                request.listeners.forEach { listener ->
                    listener.onTotalCaptureResult(
                        FakeRequestMetadata(),
                        CameraFrameNumber(8),
                        FakeFrameInfo(),
                    )
                }
            }
            advanceUntilIdle()
            requestFuture.completes()
        }

    @Test
    fun flashUpdateCompletesJustBeforeReset_failedWithoutSubmitting() =
        runTest(testDispatcher) {
            val flashUpdateGate = CompletableDeferred<Unit>()
            fakeState3ARequestControl.addParameterResult = flashUpdateGate
            flashControl.requestControl = fakeState3ARequestControl
            flashControl.setFlashAsync(FLASH_MODE_OFF)

            val requestFuture = stillCaptureRequestControl.issueCaptureRequests()
            advanceUntilIdle()
            assertThat(fakeCameraGraphSession.submittedRequests).isEmpty()

            // Completing the gate queues submitRequest's resume before reset()'s cancel task on
            // sequentialScope; the generation check must still prevent submitting after reset().
            flashUpdateGate.complete(Unit)
            stillCaptureRequestControl.reset()
            advanceUntilIdle()

            requestFuture.failsWithCameraClosedError()
            assertThat(fakeCameraGraphSession.submittedRequests).isEmpty()
        }

    @Test
    fun inFlightCaptureAwaitingSurfaceSetup_retriesOnNewCameraWhenOldControlReplaced() =
        runTest(testDispatcher) {
            val surfaceSetupGate = CompletableDeferred<Boolean>()
            stillCaptureRequestControl.setNewRequestControl(surfaceSetupGate)

            val requestFuture = stillCaptureRequestControl.issueCaptureRequests()
            advanceUntilIdle()
            assertThat(requestFuture.isDone).isFalse()

            // Install a new camera while the old control's surface setup is still in flight, then
            // complete the old gate with true; the capture must submit on the new camera instead.
            val oldCameraGraphSession = fakeCameraGraphSession
            stillCaptureRequestControl.setNewRequestControl()
            advanceUntilIdle()
            assertThat(fakeCameraGraphSession.submittedRequests).isEmpty()

            surfaceSetupGate.complete(true)
            advanceUntilIdle()

            assertThat(oldCameraGraphSession.submittedRequests).isEmpty()
            assertThat(fakeCameraGraphSession.submittedRequests).hasSize(captureConfigList.size)
            fakeCameraGraphSession.submittedRequests.forEach { request ->
                request.listeners.forEach { listener ->
                    listener.onTotalCaptureResult(
                        FakeRequestMetadata(),
                        CameraFrameNumber(9),
                        FakeFrameInfo(),
                    )
                }
            }
            advanceUntilIdle()
            requestFuture.completes()
        }

    @Test
    fun pendingRequestAwaitingSurfaceSetup_notSubmittedToReplacedControlAndSubmittedToNewCamera() =
        runTest(testDispatcher) {
            stillCaptureRequestControl.requestControl = null
            val requestFuture = stillCaptureRequestControl.issueCaptureRequests()
            advanceUntilIdle()
            assertThat(requestFuture.isDone).isFalse()

            val surfaceSetupGate1 = CompletableDeferred<Boolean>()
            stillCaptureRequestControl.setNewRequestControl(surfaceSetupGate1)
            val oldCameraGraphSession = fakeCameraGraphSession
            advanceUntilIdle()

            // Replace the camera before gate1 completes; completing gate1 must not drain or submit
            // the queued request to the replaced control.
            val surfaceSetupGate2 = CompletableDeferred<Boolean>()
            stillCaptureRequestControl.setNewRequestControl(surfaceSetupGate2)
            advanceUntilIdle()

            surfaceSetupGate1.complete(true)
            advanceUntilIdle()
            assertThat(oldCameraGraphSession.submittedRequests).isEmpty()
            assertThat(fakeCameraGraphSession.submittedRequests).isEmpty()

            surfaceSetupGate2.complete(true)
            advanceUntilIdle()
            assertThat(fakeCameraGraphSession.submittedRequests).hasSize(captureConfigList.size)
            fakeCameraGraphSession.submittedRequests.forEach { request ->
                request.listeners.forEach { listener ->
                    listener.onTotalCaptureResult(
                        FakeRequestMetadata(),
                        CameraFrameNumber(10),
                        FakeFrameInfo(),
                    )
                }
            }
            advanceUntilIdle()
            requestFuture.completes()
        }

    @Test
    fun pendingRequestWithClosedDeferredRequestControl_retriesOnNewCamera() =
        runTest(testDispatcher) {
            stillCaptureRequestControl.requestControl = null
            val requestFuture = stillCaptureRequestControl.issueCaptureRequests()
            advanceUntilIdle()
            assertThat(requestFuture.isDone).isFalse()

            val closedDeferredControl =
                DeferredUseCaseCameraRequestControl(
                    { error("Closed control must not initialize impl") },
                    fakeUseCaseThreads,
                )
            closedDeferredControl.close()
            stillCaptureRequestControl.requestControl = closedDeferredControl
            advanceUntilIdle()
            assertThat(requestFuture.isDone).isFalse()

            stillCaptureRequestControl.setNewRequestControl()
            advanceUntilIdle()

            assertThat(fakeCameraGraphSession.submittedRequests).hasSize(captureConfigList.size)
            fakeCameraGraphSession.submittedRequests.forEach { request ->
                request.listeners.forEach { listener ->
                    listener.onTotalCaptureResult(
                        FakeRequestMetadata(),
                        CameraFrameNumber(11),
                        FakeFrameInfo(),
                    )
                }
            }
            advanceUntilIdle()
            requestFuture.completes()
        }

    @Test
    fun pendingRequestDrainedJustBeforeReset_failedWithoutSubmitting() =
        runTest(testDispatcher) {
            stillCaptureRequestControl.requestControl = null
            val requestFuture = stillCaptureRequestControl.issueCaptureRequests()
            advanceUntilIdle()
            assertThat(requestFuture.isDone).isFalse()

            // Queue trySubmitPendingRequests() right before reset() so the stale PendingRequest is
            // drained while result.isActive is still true (before previous.cancel() runs).
            stillCaptureRequestControl.setNewRequestControl()
            stillCaptureRequestControl.reset()
            advanceUntilIdle()

            requestFuture.failsWithCameraClosedError()
            assertThat(fakeCameraGraphSession.submittedRequests).isEmpty()
        }

    @Test
    fun abortedInFlightRequestJustBeforeReset_failedWithCameraClosedAndNeverResubmitted() =
        runTest(testDispatcher) {
            val requestFuture = stillCaptureRequestControl.issueCaptureRequests()
            advanceUntilIdle()
            assertThat(fakeCameraGraphSession.submittedRequests).hasSize(captureConfigList.size)
            val oldSubmittedRequests = fakeCameraGraphSession.submittedRequests.toList()

            // Trigger onAborted immediately before reset() so resultDeferred completes with
            // ERROR_CAMERA_CLOSED and queues the retry coroutine before previous.cancel() runs.
            oldSubmittedRequests.first().let { request ->
                request.listeners.forEach { listener -> listener.onAborted(request) }
            }
            stillCaptureRequestControl.reset()
            val surfaceSetupGate = CompletableDeferred<Boolean>()
            stillCaptureRequestControl.setNewRequestControl(surfaceSetupGate)
            advanceUntilIdle()

            requestFuture.failsWithCameraClosedError()
            // Only trySubmitPendingRequests() from the new control should await surfaceSetupGate;
            // the aborted retry coroutine must exit at the generation guard without retrying.
            assertThat(
                    fakeUseCaseThreads.sequentialScope.coroutineContext.job.children.count {
                        it.isActive
                    }
                )
                .isEqualTo(1)

            surfaceSetupGate.complete(true)
            advanceUntilIdle()
            assertThat(fakeCameraGraphSession.submittedRequests).isEmpty()
            assertThat(
                    fakeUseCaseThreads.sequentialScope.coroutineContext.job.children.count {
                        it.isActive
                    }
                )
                .isEqualTo(0)
        }

    @Test
    fun abortedCaptureRetryingOnClosedDeferredRequestControl_retriesOnNextCamera() =
        runTest(testDispatcher) {
            val requestFuture = stillCaptureRequestControl.issueCaptureRequests()
            advanceUntilIdle()
            assertThat(fakeCameraGraphSession.submittedRequests).hasSize(captureConfigList.size)
            val oldSubmittedRequests = fakeCameraGraphSession.submittedRequests.toList()

            // Install a closed, uninitialized DeferredUseCaseCameraRequestControl before rc1
            // reports onAborted (simulating rapid partial rebind rc1 -> rc2 -> rc3).
            val closedDeferredControl =
                DeferredUseCaseCameraRequestControl(
                    { error("Closed control must not initialize impl") },
                    fakeUseCaseThreads,
                )
            closedDeferredControl.close()
            stillCaptureRequestControl.requestControl = closedDeferredControl

            oldSubmittedRequests.first().let { request ->
                request.listeners.forEach { listener -> listener.onAborted(request) }
            }
            advanceUntilIdle()
            assertThat(requestFuture.isDone).isFalse()

            stillCaptureRequestControl.setNewRequestControl()
            advanceUntilIdle()

            assertThat(fakeCameraGraphSession.submittedRequests).hasSize(captureConfigList.size)
            fakeCameraGraphSession.submittedRequests.forEach { request ->
                request.listeners.forEach { listener ->
                    listener.onTotalCaptureResult(
                        FakeRequestMetadata(),
                        CameraFrameNumber(12),
                        FakeFrameInfo(),
                    )
                }
            }
            advanceUntilIdle()
            requestFuture.completes()
        }

    @Test
    fun abortedCaptureRetryingOnNewCamera_awaitsSurfaceSetupAndRetriesIfReplaced() =
        runTest(testDispatcher) {
            val requestFuture = stillCaptureRequestControl.issueCaptureRequests()
            advanceUntilIdle()
            assertThat(fakeCameraGraphSession.submittedRequests).hasSize(captureConfigList.size)
            val oldSubmittedRequests = fakeCameraGraphSession.submittedRequests.toList()

            val surfaceSetupGate2 = CompletableDeferred<Boolean>()
            stillCaptureRequestControl.setNewRequestControl(surfaceSetupGate2)
            val secondCameraGraphSession = fakeCameraGraphSession

            oldSubmittedRequests.first().let { request ->
                request.listeners.forEach { listener -> listener.onAborted(request) }
            }
            advanceUntilIdle()
            assertThat(secondCameraGraphSession.submittedRequests).isEmpty()

            // Replace rc2 with rc3 before rc2's surface setup completes; the retry must move to
            // rc3 instead of submitting onto rc2.
            stillCaptureRequestControl.setNewRequestControl()
            advanceUntilIdle()
            assertThat(fakeCameraGraphSession.submittedRequests).isEmpty()

            surfaceSetupGate2.complete(true)
            advanceUntilIdle()

            assertThat(secondCameraGraphSession.submittedRequests).isEmpty()
            assertThat(fakeCameraGraphSession.submittedRequests).hasSize(captureConfigList.size)
            fakeCameraGraphSession.submittedRequests.forEach { request ->
                request.listeners.forEach { listener ->
                    listener.onTotalCaptureResult(
                        FakeRequestMetadata(),
                        CameraFrameNumber(13),
                        FakeFrameInfo(),
                    )
                }
            }
            advanceUntilIdle()
            requestFuture.completes()
        }

    private fun StillCaptureRequestControl.issueCaptureRequests() =
        issueCaptureRequests(captureConfigList, CAPTURE_MODE_MINIMIZE_LATENCY, FLASH_MODE_OFF)

    private fun <T> ListenableFuture<T>.completes(timeoutMs: Long = 1000) {
        get(timeoutMs, TimeUnit.MILLISECONDS)
    }

    private fun <T> ListenableFuture<T>.failsWithTimeout(timeoutMs: Long = 1000) {
        assertThrows(TimeoutException::class.java) { get(timeoutMs, TimeUnit.MILLISECONDS) }
    }

    private fun <T> ListenableFuture<T>.failsWithCaptureFailedError(timeoutMs: Long = 1000) {
        assertThrows(ExecutionException::class.java) { get(timeoutMs, TimeUnit.MILLISECONDS) }
            .apply {
                assertThat(cause).isInstanceOf(ImageCaptureException::class.java)
                assertThat((cause as ImageCaptureException).imageCaptureError)
                    .isEqualTo(ImageCapture.ERROR_CAPTURE_FAILED)
            }
    }

    private fun <T> ListenableFuture<T>.failsWithCameraClosedError(timeoutMs: Long = 1000) {
        assertThrows(ExecutionException::class.java) { get(timeoutMs, TimeUnit.MILLISECONDS) }
            .apply {
                assertThat(cause).isInstanceOf(ImageCaptureException::class.java)
                assertThat((cause as ImageCaptureException).imageCaptureError)
                    .isEqualTo(ImageCapture.ERROR_CAMERA_CLOSED)
            }
    }

    private fun initUseCaseCameraScopeObjects(isSurfaceSetupSuccessful: Deferred<Boolean>) {
        fakeCameraGraphSession = FakeCameraGraphSession()
        fakeCameraGraph = FakeCameraGraph(fakeCameraGraphSession = fakeCameraGraphSession)
        fakeUseCaseCameraContext =
            UseCaseCameraContext(
                    cameraGraphProvider = { fakeCameraGraph },
                    cameraStateAdapter = cameraStateAdapter,
                    graphStateToCameraStateAdapter =
                        GraphStateToCameraStateAdapter(cameraStateAdapter),
                    streamConfigMapProvider = { emptyMap() },
                    defaultSurfaceToStreamMap = mapOf(fakeSurface to StreamId(0)),
                )
                .apply { configureCameraStateListener() }
        fakeConfigAdapter =
            CaptureConfigAdapter(
                useCaseCameraContext = fakeUseCaseCameraContext,
                cameraProperties = fakeCameraProperties,
                zslControl = ZslControlNoOpImpl(),
                threads = fakeUseCaseThreads,
                templateParamsOverride = NoOpTemplateParamsOverride,
            )
        fakeUseCaseCameraState =
            UseCaseCameraState(
                useCaseCameraContext = fakeUseCaseCameraContext,
                templateParamsOverride = NoOpTemplateParamsOverride,
            )
        val torchControl =
            TorchControl(fakeCameraProperties, fakeState3AControl, fakeUseCaseThreads)
        val useCaseSurfaceManager =
            FakeUseCaseSurfaceManager(
                threads = fakeUseCaseThreads,
                isSurfaceSetupSuccessful = isSurfaceSetupSuccessful,
            )
        useCaseCameraRequestControl =
            UseCaseCameraRequestControlImpl(
                capturePipelineProvider = {
                    CapturePipelineImpl(
                        configAdapter = fakeConfigAdapter,
                        cameraProperties = fakeCameraProperties,
                        requestListener = ComboRequestListener(),
                        threads = fakeUseCaseThreads,
                        torchControl = torchControl,
                        useCaseCameraContext = fakeUseCaseCameraContext,
                        useCaseCameraStateProvider = { fakeUseCaseCameraState },
                        useTorchAsFlash = NotUseTorchAsFlash,
                        flashControl =
                            FlashControl(
                                cameraProperties = fakeCameraProperties,
                                state3AControl = fakeState3AControl,
                                threads = fakeUseCaseThreads,
                                torchControl = torchControl,
                                useFlashModeTorchFor3aUpdate = NotUseFlashModeTorchFor3aUpdate,
                            ),
                        videoUsageControl = VideoUsageControl(),
                    )
                },
                useCaseCameraStateProvider = { fakeUseCaseCameraState },
                useCaseCameraContext = fakeUseCaseCameraContext,
                useCaseSurfaceManagerProvider = { useCaseSurfaceManager },
                threads = fakeUseCaseThreads,
            )
    }

    private fun StillCaptureRequestControl.setNewRequestControl(
        isSurfaceSetupSuccessful: Deferred<Boolean> = CompletableDeferred(true)
    ) {
        initUseCaseCameraScopeObjects(isSurfaceSetupSuccessful)
        requestControl = useCaseCameraRequestControl
    }
}
