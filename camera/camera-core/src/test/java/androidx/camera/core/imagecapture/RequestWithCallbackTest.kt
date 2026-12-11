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

package androidx.camera.core.imagecapture

import android.graphics.ImageFormat
import android.graphics.Matrix
import android.graphics.Rect
import android.os.Looper.getMainLooper
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCapture.ERROR_CAMERA_CLOSED
import androidx.camera.core.ImageCapture.ERROR_CAPTURE_FAILED
import androidx.camera.core.ImageCapture.OnImageCapturedCallback
import androidx.camera.core.ImageCapture.OnImageSavedCallback
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.impl.utils.executor.CameraXExecutors.mainThreadExecutor
import androidx.camera.testing.impl.fakes.FakeImageInfo
import androidx.camera.testing.impl.fakes.FakeImageProxy
import androidx.concurrent.futures.CallbackToFutureAdapter
import com.google.common.truth.Truth.assertThat
import com.google.common.util.concurrent.ListenableFuture
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.internal.DoNotInstrument

/** Unit tests for [RequestWithCallback] */
@RunWith(RobolectricTestRunner::class)
@DoNotInstrument
@Config(sdk = [Config.ALL_SDKS])
class RequestWithCallbackTest {

    private lateinit var abortError: ImageCaptureException
    private lateinit var otherError: ImageCaptureException
    private lateinit var imageResult: ImageProxy
    private lateinit var fileResult: ImageCapture.OutputFileResults
    private lateinit var retryControl: FakeRetryControl
    private lateinit var captureRequestFuture: ListenableFuture<Void>

    @Before
    fun setUp() {
        abortError = ImageCaptureException(ERROR_CAMERA_CLOSED, "", null)
        otherError = ImageCaptureException(ERROR_CAPTURE_FAILED, "", null)
        imageResult = FakeImageProxy(FakeImageInfo())
        fileResult = ImageCapture.OutputFileResults(null, ImageFormat.JPEG)
        retryControl = FakeRetryControl()
        captureRequestFuture = CallbackToFutureAdapter.getFuture { "captureRequestFuture" }
    }

    @After
    fun tearDown() {
        captureRequestFuture.cancel(true)

        // Process any pending looper updates to prevent leaks
        shadowOf(getMainLooper()).idle()
    }

    @Test
    fun failCaptureWithRemainingRetries_requestIsRetried() {
        // Arrange: create a request the a retry counter of 1.
        val request = FakeTakePictureRequest(FakeTakePictureRequest.Type.IN_MEMORY)
        request.incrementRetryCounter()
        assertThat(request.remainingRetries).isEqualTo(1)
        val callback = RequestWithCallback(request, retryControl)

        // Act.
        callback.onCaptureFailure(otherError)
        shadowOf(getMainLooper()).idle()

        // Assert.
        assertThat(retryControl.retriedRequest).isEqualTo(request)
        assertThat(request.remainingRetries).isEqualTo(0)
    }

    @Test
    fun failCaptureWithoutRemainingRetries_requestNotRetried() {
        // Arrange: create a request the a retry counter of 0.
        val request = FakeTakePictureRequest(FakeTakePictureRequest.Type.IN_MEMORY)
        assertThat(request.remainingRetries).isEqualTo(0)
        val callback = RequestWithCallback(request, retryControl)

        // Act.
        callback.onCaptureFailure(otherError)
        shadowOf(getMainLooper()).idle()

        // Assert.
        assertThat(retryControl.retriedRequest).isNull()
        assertThat(request.exceptionReceived).isEqualTo(otherError)
    }

    @Test
    fun abortAndRetryAfterSuccess_abortIsNoOp() {
        // Arrange.
        val request = FakeTakePictureRequest(FakeTakePictureRequest.Type.IN_MEMORY)
        val callback = RequestWithCallback(request, retryControl)

        // Act: deliver result then abort
        callback.onImageCaptured()
        callback.onFinalResult(imageResult)
        callback.abortSilentlyAndRetry()
        shadowOf(getMainLooper()).idle()

        // Assert: retry is not queued.
        assertThat(retryControl.retriedRequest).isNull()
    }

    @Test
    fun abortAndFailAfterFail_abortIsNoOp() {
        // Arrange.
        val request = FakeTakePictureRequest(FakeTakePictureRequest.Type.IN_MEMORY)
        val callback = RequestWithCallback(request, retryControl)

        // Fail request then abort
        callback.onCaptureFailure(otherError)
        callback.abortAndSendErrorToApp(abortError)
        shadowOf(getMainLooper()).idle()

        // Assert:
        assertThat(request.exceptionReceived).isEqualTo(otherError)
    }

    @Test
    fun abortRequestThenSendOtherErrors_receiveAbortError() {
        // Arrange.
        val request = FakeTakePictureRequest(FakeTakePictureRequest.Type.IN_MEMORY)
        val callback = RequestWithCallback(request, retryControl)
        callback.setCaptureRequestFuture(captureRequestFuture)
        // Act.
        callback.abortAndSendErrorToApp(abortError)
        callback.onCaptureFailure(otherError)
        callback.onProcessFailure(otherError)
        shadowOf(getMainLooper()).idle()
        // Assert.
        assertThat(request.exceptionReceived).isEqualTo(abortError)
        assertThat(captureRequestFuture.isCancelled).isTrue()
    }

    @Test
    fun sendOnCaptureStarted_receiveInMemoryCallback() {
        // Arrange.
        val request = FakeTakePictureRequest(FakeTakePictureRequest.Type.IN_MEMORY)
        val callback = RequestWithCallback(request, retryControl)
        // Act.
        callback.onCaptureStarted()
        shadowOf(getMainLooper()).idle()
        // Assert.
        assertThat(request.captureStarted).isTrue()
    }

    @Test
    fun sendOnCaptureStarted_receiveOnDiskCallback() {
        // Arrange.
        val request = FakeTakePictureRequest(FakeTakePictureRequest.Type.ON_DISK)
        val callback = RequestWithCallback(request, retryControl)
        // Act.
        callback.onCaptureStarted()
        shadowOf(getMainLooper()).idle()
        // Assert.
        assertThat(request.captureStarted).isTrue()
    }

    @Test
    fun sendOnCaptureProcessProgressed_receiveInMemoryCallback() {
        // Arrange.
        val request = FakeTakePictureRequest(FakeTakePictureRequest.Type.IN_MEMORY)
        val callback = RequestWithCallback(request, retryControl)
        // Act.
        callback.onCaptureProcessProgressed(20)
        shadowOf(getMainLooper()).idle()
        // Assert.
        assertThat(request.captureProcessProgress).isEqualTo(20)
    }

    @Test
    fun sendOnCaptureProcessProgressed_receiveOnDiskCallback() {
        // Arrange.
        val request = FakeTakePictureRequest(FakeTakePictureRequest.Type.ON_DISK)
        val callback = RequestWithCallback(request, retryControl)
        // Act.
        callback.onCaptureProcessProgressed(20)
        shadowOf(getMainLooper()).idle()
        // Assert.
        assertThat(request.captureProcessProgress).isEqualTo(20)
    }

    @Test
    fun sendOnCaptureStartedTwice_receiveInMemoryCallbackOnce() {
        // Arrange.
        var startedCount = 0
        val request = FakeTakePictureRequest(FakeTakePictureRequest.Type.IN_MEMORY)
        request.setInMemoryCallback(
            object : OnImageCapturedCallback() {
                override fun onCaptureStarted() {
                    startedCount++
                }
            }
        )
        val callback = RequestWithCallback(request, retryControl)
        // Act: call onCaptureStarted twice intentionally.
        callback.onCaptureStarted()
        callback.onCaptureStarted()
        shadowOf(getMainLooper()).idle()
        // Assert: receive only once in the in memory callback.
        assertThat(startedCount).isEqualTo(1)
    }

    @Test
    fun sendOnCaptureStartedTwice_receiveOnDiskCallbackOnce() {
        // Arrange.
        var startedCount = 0
        val request = FakeTakePictureRequest(FakeTakePictureRequest.Type.ON_DISK)
        request.setOnDiskCallback(
            object : OnImageSavedCallback {
                override fun onCaptureStarted() {
                    startedCount++
                }

                override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {}

                override fun onError(exception: ImageCaptureException) {}
            }
        )
        val callback = RequestWithCallback(request, retryControl)
        // Act: call onCaptureStarted twice intentionally.
        callback.onCaptureStarted()
        callback.onCaptureStarted()
        shadowOf(getMainLooper()).idle()
        // Assert: receive only once in the on disk callback.
        assertThat(startedCount).isEqualTo(1)
    }

    @Test
    fun sendOnCaptureStarted_dispatchesToAppExecutor_inMemory() {
        verifyOnCaptureStartedDispatchesToAppExecutor(FakeTakePictureRequest.Type.IN_MEMORY)
    }

    @Test
    fun sendOnCaptureStarted_dispatchesToAppExecutor_onDisk() {
        verifyOnCaptureStartedDispatchesToAppExecutor(FakeTakePictureRequest.Type.ON_DISK)
    }

    @Test
    fun sendOnCaptureStartedTwice_dispatchesOnceToAppExecutor_inMemory() {
        var startedCount = 0
        val request = FakeTakePictureRequest(FakeTakePictureRequest.Type.IN_MEMORY)
        request.setInMemoryCallback(
            object : OnImageCapturedCallback() {
                override fun onCaptureStarted() {
                    startedCount++
                }
            }
        )
        verifyOnCaptureStartedDeduplicatedOnAppExecutor(request) { startedCount }
    }

    @Test
    fun sendOnCaptureStartedTwice_dispatchesOnceToAppExecutor_onDisk() {
        var startedCount = 0
        val request = FakeTakePictureRequest(FakeTakePictureRequest.Type.ON_DISK)
        request.setOnDiskCallback(
            object : OnImageSavedCallback {
                override fun onCaptureStarted() {
                    startedCount++
                }

                override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {}

                override fun onError(exception: ImageCaptureException) {}
            }
        )
        verifyOnCaptureStartedDeduplicatedOnAppExecutor(request) { startedCount }
    }

    @Test
    fun abortRequestThenSendOnCaptureStarted_doesNotDispatch_inMemory() {
        verifyAbortedRequestSuppressesOnCaptureStarted(FakeTakePictureRequest.Type.IN_MEMORY)
    }

    @Test
    fun abortRequestThenSendOnCaptureStarted_doesNotDispatch_onDisk() {
        verifyAbortedRequestSuppressesOnCaptureStarted(FakeTakePictureRequest.Type.ON_DISK)
    }

    private fun verifyOnCaptureStartedDispatchesToAppExecutor(type: FakeTakePictureRequest.Type) {
        // Arrange: use an executor that queues runnables instead of running synchronously on main.
        val queuedTasks = ArrayDeque<Runnable>()
        val request =
            FakeTakePictureRequest(type).apply { executor = Executor { queuedTasks.add(it) } }
        val callback = RequestWithCallback(request, retryControl)

        // Act.
        callback.onCaptureStarted()

        // Assert: callback is not invoked synchronously on the main thread.
        assertThat(request.captureStarted).isFalse()
        assertThat(queuedTasks).hasSize(1)

        // Act: run the queued task on the app executor.
        queuedTasks.removeFirst().run()

        // Assert.
        assertThat(request.captureStarted).isTrue()
    }

    private fun verifyOnCaptureStartedDeduplicatedOnAppExecutor(
        request: FakeTakePictureRequest,
        startedCount: () -> Int,
    ) {
        val queuedTasks = ArrayDeque<Runnable>()
        request.executor = Executor { queuedTasks.add(it) }
        val callback = RequestWithCallback(request, retryControl)

        // Act.
        callback.onCaptureStarted()
        callback.onCaptureStarted()

        // Assert: only one runnable is enqueued and executed.
        assertThat(startedCount()).isEqualTo(0)
        assertThat(queuedTasks).hasSize(1)
        queuedTasks.removeFirst().run()
        assertThat(startedCount()).isEqualTo(1)
    }

    private fun verifyAbortedRequestSuppressesOnCaptureStarted(type: FakeTakePictureRequest.Type) {
        // Arrange.
        val queuedTasks = ArrayDeque<Runnable>()
        val request =
            FakeTakePictureRequest(type).apply { executor = Executor { queuedTasks.add(it) } }
        val callback = RequestWithCallback(request, retryControl)
        callback.setCaptureRequestFuture(captureRequestFuture)

        // Act: abort first (queues onError), then send onCaptureStarted.
        callback.abortAndSendErrorToApp(abortError)
        assertThat(queuedTasks).hasSize(1)
        queuedTasks.removeFirst().run()
        callback.onCaptureStarted()

        // Assert: no onCaptureStarted runnable is queued or delivered.
        assertThat(queuedTasks).isEmpty()
        assertThat(request.captureStarted).isFalse()
        assertThat(request.exceptionReceived).isEqualTo(abortError)
    }

    @Test
    fun multiThreadedExecutor_onCaptureStartedCompletesBeforeOnCaptureSuccess() {
        verifyMultiThreadedCaptureStartedOrdering(
            type = FakeTakePictureRequest.Type.IN_MEMORY,
            triggerFallbackFromOnImageCaptured = false,
        )
    }

    @Test
    fun multiThreadedExecutor_onCaptureStartedCompletesBeforeOnImageSaved() {
        verifyMultiThreadedCaptureStartedOrdering(
            type = FakeTakePictureRequest.Type.ON_DISK,
            triggerFallbackFromOnImageCaptured = false,
        )
    }

    @Test
    fun multiThreadedExecutor_onImageCapturedFallback_completesBeforeOnCaptureSuccess() {
        verifyMultiThreadedCaptureStartedOrdering(
            type = FakeTakePictureRequest.Type.IN_MEMORY,
            triggerFallbackFromOnImageCaptured = true,
        )
    }

    @Test
    fun multiThreadedExecutor_onImageCapturedFallback_completesBeforeOnImageSaved() {
        verifyMultiThreadedCaptureStartedOrdering(
            type = FakeTakePictureRequest.Type.ON_DISK,
            triggerFallbackFromOnImageCaptured = true,
        )
    }

    private fun verifyMultiThreadedCaptureStartedOrdering(
        type: FakeTakePictureRequest.Type,
        triggerFallbackFromOnImageCaptured: Boolean,
    ) {
        // Arrange.
        val executor = Executors.newFixedThreadPool(2)
        val events = Collections.synchronizedList(mutableListOf<String>())
        val isStartedRunning = AtomicBoolean(false)
        val overlapDetected = AtomicBoolean(false)
        val startedEntered = CountDownLatch(1)
        val releaseStarted = CountDownLatch(1)
        val terminalDone = CountDownLatch(1)
        val request = FakeTakePictureRequest(type).apply { this.executor = executor }
        val terminalEventName =
            when (type) {
                FakeTakePictureRequest.Type.IN_MEMORY -> {
                    request.setInMemoryCallback(
                        object : OnImageCapturedCallback() {
                            override fun onCaptureStarted() {
                                if (!isStartedRunning.compareAndSet(false, true)) {
                                    overlapDetected.set(true)
                                }
                                events.add("onCaptureStarted")
                                startedEntered.countDown()
                                assertThat(releaseStarted.await(5, TimeUnit.SECONDS)).isTrue()
                                isStartedRunning.set(false)
                            }

                            override fun onCaptureSuccess(image: ImageProxy) {
                                if (isStartedRunning.get()) {
                                    overlapDetected.set(true)
                                }
                                events.add("onCaptureSuccess")
                                terminalDone.countDown()
                            }
                        }
                    )
                    "onCaptureSuccess"
                }
                FakeTakePictureRequest.Type.ON_DISK -> {
                    request.setOnDiskCallback(
                        object : OnImageSavedCallback {
                            override fun onCaptureStarted() {
                                if (!isStartedRunning.compareAndSet(false, true)) {
                                    overlapDetected.set(true)
                                }
                                events.add("onCaptureStarted")
                                startedEntered.countDown()
                                assertThat(releaseStarted.await(5, TimeUnit.SECONDS)).isTrue()
                                isStartedRunning.set(false)
                            }

                            override fun onImageSaved(
                                outputFileResults: ImageCapture.OutputFileResults
                            ) {
                                if (isStartedRunning.get()) {
                                    overlapDetected.set(true)
                                }
                                events.add("onImageSaved")
                                terminalDone.countDown()
                            }

                            override fun onError(exception: ImageCaptureException) {}
                        }
                    )
                    "onImageSaved"
                }
            }
        val callback = RequestWithCallback(request, retryControl)

        try {
            // Act: start onCaptureStarted (directly or via onImageCaptured fallback) and block
            // thread 1.
            if (triggerFallbackFromOnImageCaptured) {
                callback.onImageCaptured()
            } else {
                callback.onCaptureStarted()
            }
            assertThat(startedEntered.await(5, TimeUnit.SECONDS)).isTrue()

            // Immediately submit terminal result while thread 1 is still inside onCaptureStarted.
            if (!triggerFallbackFromOnImageCaptured) {
                callback.onImageCaptured()
            }
            when (type) {
                FakeTakePictureRequest.Type.IN_MEMORY -> callback.onFinalResult(imageResult)
                FakeTakePictureRequest.Type.ON_DISK -> callback.onFinalResult(fileResult)
            }

            // Drain thread 2 with a probe task: if terminal callback were dispatched immediately to
            // the 2-thread pool, thread 2 would run it before this probe returns.
            assertThat(executor.submit<Boolean> { true }.get(5, TimeUnit.SECONDS)).isTrue()
            assertThat(terminalDone.count).isEqualTo(1)
            assertThat(events).containsExactly("onCaptureStarted")
            assertThat(overlapDetected.get()).isFalse()

            // Unblock onCaptureStarted and verify terminal callback runs strictly afterward.
            releaseStarted.countDown()
            assertThat(terminalDone.await(5, TimeUnit.SECONDS)).isTrue()
            assertThat(overlapDetected.get()).isFalse()
            assertThat(events).containsExactly("onCaptureStarted", terminalEventName).inOrder()
        } finally {
            releaseStarted.countDown()
            executor.shutdown()
            val terminated = executor.awaitTermination(5, TimeUnit.SECONDS)
            if (!terminated) {
                executor.shutdownNow()
            }
            assertThat(terminated).isTrue()
        }
    }

    @Test
    fun sendInMemoryResult_receiveResult() {
        // Arrange.
        val request = FakeTakePictureRequest(FakeTakePictureRequest.Type.IN_MEMORY)
        val callback = RequestWithCallback(request, retryControl)
        // Act.
        callback.onImageCaptured()
        callback.onFinalResult(imageResult)
        shadowOf(getMainLooper()).idle()
        // Assert.
        assertThat(request.imageReceived).isEqualTo(imageResult)
    }

    @Test
    fun abortRequestAndSendInMemoryResult_doNotReceiveResult() {
        // Arrange.
        val request = FakeTakePictureRequest(FakeTakePictureRequest.Type.IN_MEMORY)
        val callback = RequestWithCallback(request, retryControl)
        callback.setCaptureRequestFuture(captureRequestFuture)
        // Act.
        callback.abortAndSendErrorToApp(abortError)
        callback.onFinalResult(imageResult)
        shadowOf(getMainLooper()).idle()
        // Assert.
        assertThat(request.imageReceived).isNull()
        assertThat(captureRequestFuture.isCancelled).isTrue()
    }

    @Test
    fun sendOnDiskResult_receiveResult() {
        // Arrange.
        val request = FakeTakePictureRequest(FakeTakePictureRequest.Type.ON_DISK)
        val callback = RequestWithCallback(request, retryControl)
        // Act.
        callback.onImageCaptured()
        callback.onFinalResult(fileResult)
        shadowOf(getMainLooper()).idle()
        // Assert.
        assertThat(request.fileReceived).isEqualTo(fileResult)
    }

    @Test
    fun abortRequestAndSendOnDiskResult_doNotReceiveResult() {
        // Arrange.
        val request = FakeTakePictureRequest(FakeTakePictureRequest.Type.ON_DISK)
        val callback = RequestWithCallback(request, retryControl)
        callback.setCaptureRequestFuture(captureRequestFuture)
        // Act.
        callback.abortAndSendErrorToApp(abortError)
        callback.onFinalResult(imageResult)
        shadowOf(getMainLooper()).idle()
        // Assert.
        assertThat(request.imageReceived).isNull()
        assertThat(captureRequestFuture.isCancelled).isTrue()
    }

    @Test
    fun simultaneousCaptureFailureThenLateResults_closesImageAndNotifiesErrorOnce() {
        // Arrange: simultaneous in-memory capture where format 1 captured and entered processing,
        // then format 2 fails via onCaptureFailure.
        var inMemorySuccessCount = 0
        var inMemoryErrorCount = 0
        val inMemoryRequest =
            TakePictureRequest.of(
                mainThreadExecutor(),
                object : OnImageCapturedCallback() {
                    override fun onCaptureSuccess(image: ImageProxy) {
                        inMemorySuccessCount++
                    }

                    override fun onError(exception: ImageCaptureException) {
                        inMemoryErrorCount++
                    }
                },
                /* onDiskCallback= */ null,
                /* outputFileOptions= */ null,
                /* secondaryOutputFileOptions= */ null,
                Rect(0, 0, 640, 480),
                Matrix(),
                /* rotationDegrees= */ 0,
                /* jpegQuality= */ 100,
                ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY,
                /* isSimultaneousCapture= */ true,
                /* sessionConfigCameraCaptureCallbacks= */ emptyList(),
            )
        val inMemoryCallback = RequestWithCallback(inMemoryRequest, retryControl)
        val lateImage = FakeImageProxy(FakeImageInfo())

        // Act.
        inMemoryCallback.onImageCaptured()
        inMemoryCallback.onCaptureFailure(otherError)
        inMemoryCallback.onFinalResult(lateImage)
        inMemoryCallback.onProcessFailure(otherError)
        shadowOf(getMainLooper()).idle()

        // Assert: terminal capture failure closes late images, suppresses post-error results and
        // duplicate errors, and keeps isAborted() false so flash unlock still runs.
        assertThat(inMemoryCallback.isAborted).isFalse()
        assertThat(inMemoryCallback.completeFuture.isDone).isTrue()
        assertThat(lateImage.isClosed).isTrue()
        assertThat(inMemorySuccessCount).isEqualTo(0)
        assertThat(inMemoryErrorCount).isEqualTo(1)

        // Arrange & Act: simultaneous on-disk capture suppresses post-error onImageSaved/onError.
        var onDiskSavedCount = 0
        var onDiskErrorCount = 0
        val onDiskRequest =
            TakePictureRequest.of(
                mainThreadExecutor(),
                /* inMemoryCallback= */ null,
                object : OnImageSavedCallback {
                    override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                        onDiskSavedCount++
                    }

                    override fun onError(exception: ImageCaptureException) {
                        onDiskErrorCount++
                    }
                },
                ImageCapture.OutputFileOptions.Builder(java.io.File("primary.dng")).build(),
                ImageCapture.OutputFileOptions.Builder(java.io.File("secondary.jpg")).build(),
                Rect(0, 0, 640, 480),
                Matrix(),
                /* rotationDegrees= */ 0,
                /* jpegQuality= */ 100,
                ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY,
                /* isSimultaneousCapture= */ true,
                /* sessionConfigCameraCaptureCallbacks= */ emptyList(),
            )
        val onDiskCallback = RequestWithCallback(onDiskRequest, retryControl)
        onDiskCallback.onImageCaptured()
        onDiskCallback.onCaptureFailure(otherError)
        onDiskCallback.onFinalResult(fileResult)
        onDiskCallback.onProcessFailure(otherError)
        shadowOf(getMainLooper()).idle()

        assertThat(onDiskCallback.isAborted).isFalse()
        assertThat(onDiskCallback.completeFuture.isDone).isTrue()
        assertThat(onDiskSavedCount).isEqualTo(0)
        assertThat(onDiskErrorCount).isEqualTo(1)
    }

    @Test
    fun simultaneousCaptureFailureAfterImageCaptured_doesNotRetry() {
        // Arrange: simultaneous capture with a remaining retry where format 1 was already captured.
        var errorCount = 0
        val request =
            TakePictureRequest.of(
                mainThreadExecutor(),
                object : OnImageCapturedCallback() {
                    override fun onError(exception: ImageCaptureException) {
                        errorCount++
                    }
                },
                /* onDiskCallback= */ null,
                /* outputFileOptions= */ null,
                /* secondaryOutputFileOptions= */ null,
                Rect(0, 0, 640, 480),
                Matrix(),
                /* rotationDegrees= */ 0,
                /* jpegQuality= */ 100,
                ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY,
                /* isSimultaneousCapture= */ true,
                /* sessionConfigCameraCaptureCallbacks= */ emptyList(),
            )
        request.incrementRetryCounter()
        val callback = RequestWithCallback(request, retryControl)

        // Act: format 1 captured, then format 2 fails capture.
        callback.onImageCaptured()
        callback.onCaptureFailure(otherError)
        shadowOf(getMainLooper()).idle()

        // Assert: does not retry with stale per-format state; reports error once and completes.
        assertThat(retryControl.retriedRequest).isNull()
        assertThat(request.remainingRetries).isEqualTo(1)
        assertThat(errorCount).isEqualTo(1)
        assertThat(callback.completeFuture.isDone).isTrue()
    }

    @Test
    fun simultaneousCaptureFailureBeforeImageCaptured_retriesWhenRemainingRetries() {
        // Arrange: simultaneous capture with a remaining retry before any format is captured.
        var errorCount = 0
        val request =
            TakePictureRequest.of(
                mainThreadExecutor(),
                object : OnImageCapturedCallback() {
                    override fun onError(exception: ImageCaptureException) {
                        errorCount++
                    }
                },
                /* onDiskCallback= */ null,
                /* outputFileOptions= */ null,
                /* secondaryOutputFileOptions= */ null,
                Rect(0, 0, 640, 480),
                Matrix(),
                /* rotationDegrees= */ 0,
                /* jpegQuality= */ 100,
                ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY,
                /* isSimultaneousCapture= */ true,
                /* sessionConfigCameraCaptureCallbacks= */ emptyList(),
            )
        request.incrementRetryCounter()
        val callback = RequestWithCallback(request, retryControl)

        // Act: capture fails before any format arrives.
        callback.onCaptureFailure(otherError)
        shadowOf(getMainLooper()).idle()

        // Assert: retried cleanly.
        assertThat(retryControl.retriedRequest).isEqualTo(request)
        assertThat(request.remainingRetries).isEqualTo(0)
        assertThat(errorCount).isEqualTo(0)
    }
}
