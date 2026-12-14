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

package androidx.camera.core

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageFormat
import android.os.Looper
import androidx.camera.core.imagecapture.RequestWithCallback
import androidx.camera.core.impl.utils.executor.CameraXExecutors
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.testing.fakes.FakeAppConfig
import androidx.camera.testing.fakes.FakeCameraControl
import androidx.camera.testing.imagecapture.CaptureResult
import androidx.camera.testing.impl.fakes.FakeImageInfo
import androidx.camera.testing.impl.fakes.FakeImageProxy
import androidx.camera.testing.impl.fakes.FakeLifecycleOwner
import androidx.test.core.app.ApplicationProvider
import androidx.testutils.assertThrows
import com.google.common.truth.Truth.assertThat
import java.io.File
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.internal.DoNotInstrument

@RunWith(RobolectricTestRunner::class)
@DoNotInstrument
@Config(sdk = [Config.ALL_SDKS])
class ImageCaptureExtTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val fakeOutputFileOptions =
        ImageCapture.OutputFileOptions.Builder(File("fake_path")).build()
    private lateinit var cameraProvider: ProcessCameraProvider
    private lateinit var imageCapture: ImageCapture
    private val backgroundExecutors = mutableListOf<ExecutorService>()

    @Before
    fun setup() {
        val latch = CountDownLatch(1)
        ProcessCameraProvider.configureInstance(FakeAppConfig.create())
        ProcessCameraProvider.getInstance(context)
            .addListener(
                {
                    cameraProvider = ProcessCameraProvider.getInstance(context).get()
                    latch.countDown()
                },
                CameraXExecutors.directExecutor(),
            )

        assertThat(latch.await(5, TimeUnit.SECONDS)).isTrue()

        imageCapture = ImageCapture.Builder().build()

        cameraProvider.bindToLifecycle(
            FakeLifecycleOwner().apply { startAndResume() },
            CameraSelector.DEFAULT_BACK_CAMERA,
            imageCapture,
        )
    }

    @After
    fun tearDown() {
        try {
            if (::cameraProvider.isInitialized) {
                cameraProvider.shutdownAsync()[10, TimeUnit.SECONDS]
            }

            // Process any pending looper updates to prevent leaks
            Shadows.shadowOf(Looper.getMainLooper()).idle()
        } finally {
            val unterminated = mutableListOf<ExecutorService>()
            backgroundExecutors.forEach {
                it.shutdown()
                if (!it.awaitTermination(5, TimeUnit.SECONDS)) {
                    it.shutdownNow()
                    unterminated.add(it)
                }
            }
            backgroundExecutors.clear()
            assertThat(unterminated).isEmpty()
        }
    }

    @Test
    fun takePicture_inMemory_canGetImage(): Unit = runTest {
        // Arrange
        val imageProxy = FakeImageProxy(FakeImageInfo())

        // Arrange & Act.
        val takePictureAsync = MainScope().async { imageCapture.takePicture() }
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        val imageCaptureCallback = imageCapture.getTakePictureRequest()?.inMemoryCallback
        imageCaptureCallback?.onCaptureSuccess(imageProxy)

        // Assert.
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertThat(takePictureAsync.await()).isSameInstanceAs(imageProxy)
    }

    @Test
    fun takePicture_inMemory_imageProxyIsNotDeliveredClosed(): Unit = runTest {
        // Arrange
        val imageProxy = FakeImageProxy(FakeImageInfo())

        // Arrange & Act.
        val takePictureAsync = MainScope().async { imageCapture.takePicture() }
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        val imageCaptureCallback = imageCapture.getTakePictureRequest()?.inMemoryCallback
        imageCaptureCallback?.onCaptureSuccess(imageProxy)

        // Assert.
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertThat(takePictureAsync.await()).isEqualTo(imageProxy)
        assertThat(imageProxy.isClosed).isFalse()
    }

    @Test
    fun takePicture_inMemory_canCancel(): Unit = runTest {
        // Arrange & Act.
        val takePictureAsync = MainScope().async { imageCapture.takePicture() }

        // Assert: cancel() should complete the coroutine.
        takePictureAsync.cancel()
    }

    @Test
    fun takePicture_inMemory_cancelClosesUndeliveredImage(): Unit = runTest {
        // Arrange
        val imageProxy = FakeImageProxy(FakeImageInfo())

        // Arrange & Act.
        val takePictureAsync = MainScope().async { imageCapture.takePicture() }
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        val imageCaptureCallback = imageCapture.getTakePictureRequest()?.inMemoryCallback
        takePictureAsync.cancel()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        imageCaptureCallback?.onCaptureSuccess(imageProxy)

        // Assert.
        assertThrows<CancellationException> { takePictureAsync.await() }
        assertThat(imageProxy.isClosed).isTrue()
    }

    @Test
    fun takePicture_inMemory_canPropagateCaptureStarted(): Unit = runTest {
        // Arrange.
        var callbackCalled = false

        // Act.
        val takePictureAsync =
            MainScope().async {
                imageCapture.takePicture(onCaptureStarted = { callbackCalled = true })
            }
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        val imageCaptureCallback = imageCapture.getTakePictureRequest()?.inMemoryCallback
        imageCaptureCallback?.onCaptureStarted()

        // Assert.
        assertThat(callbackCalled).isTrue()

        takePictureAsync.cancel()
    }

    @Test
    fun takePicture_inMemory_dispatchesCaptureStartedToCallerDispatcher() {
        verifyOnCaptureStartedDispatchedToCallerDispatcher { onCaptureStarted ->
            imageCapture.takePicture(onCaptureStarted = onCaptureStarted)
        }
    }

    @Test
    fun takePicture_inMemory_multiThreadedDispatcher_onCaptureStartedCompletesBeforeReturn() {
        val imageProxy = FakeImageProxy(FakeImageInfo())
        verifyOnCaptureStartedCompletesBeforeTakePictureReturns(
            takePictureCall = { onCaptureStarted ->
                imageCapture.takePicture(onCaptureStarted = onCaptureStarted)
            },
            triggerFinalResult = { request -> request.onFinalResult(imageProxy) },
        )
    }

    @Test
    fun takePicture_inMemory_canPropagateCaptureProcessProgressed(): Unit = runTest {
        // Arrange.
        var callbackCalled = false
        val progress = 100
        var resultProgress = 0

        // Act.
        val takePictureAsync =
            MainScope().async {
                imageCapture.takePicture(
                    onCaptureProcessProgressed = {
                        resultProgress = it
                        callbackCalled = true
                    }
                )
            }
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        val imageCaptureCallback = imageCapture.getTakePictureRequest()?.inMemoryCallback
        imageCaptureCallback?.onCaptureProcessProgressed(progress)

        // Assert.
        assertThat(callbackCalled).isTrue()
        assertThat(resultProgress).isEqualTo(progress)

        takePictureAsync.cancel()
    }

    @Test
    fun takePicture_inMemory_canPropagatePostviewBitmapAvailable(): Unit = runTest {
        // Arrange.
        var callbackCalled = false
        val bitmap = Bitmap.createBitmap(800, 600, Bitmap.Config.ARGB_8888)
        lateinit var resultBitmap: Bitmap

        // Act.
        val takePictureAsync =
            MainScope().async {
                imageCapture.takePicture(
                    onPostviewBitmapAvailable = {
                        resultBitmap = it
                        callbackCalled = true
                    }
                )
            }
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        val imageCaptureCallback = imageCapture.getTakePictureRequest()?.inMemoryCallback
        imageCaptureCallback?.onPostviewBitmapAvailable(bitmap)

        // Assert.
        assertThat(callbackCalled).isTrue()
        assertThat(resultBitmap).isSameInstanceAs(bitmap)

        takePictureAsync.cancel()
    }

    @Test
    fun takePicture_onDisk_canGetResult(): Unit = runTest {
        // Arrange
        val outputFileResults = ImageCapture.OutputFileResults(null, ImageFormat.JPEG)

        // Arrange & Act.
        val takePictureAsync =
            MainScope().async {
                imageCapture.takePicture(outputFileOptions = fakeOutputFileOptions)
            }
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        val imageCaptureCallback = imageCapture.getTakePictureRequest()?.onDiskCallback
        imageCaptureCallback?.onImageSaved(outputFileResults)

        // Assert.
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertThat(takePictureAsync.await()).isSameInstanceAs(outputFileResults)
    }

    @Test
    fun takePicture_onDisk_canCancel(): Unit = runTest {
        // Arrange & Act.
        val takePictureAsync =
            MainScope().async {
                imageCapture.takePicture(outputFileOptions = fakeOutputFileOptions)
            }

        // Assert: cancel() should complete the coroutine.
        takePictureAsync.cancel()
    }

    @Test
    fun takePicture_canPropagateCaptureStarted(): Unit = runTest {
        // Arrange.
        var callbackCalled = false

        // Act.
        val takePictureAsync =
            MainScope().async {
                imageCapture.takePicture(
                    outputFileOptions = fakeOutputFileOptions,
                    onCaptureStarted = { callbackCalled = true },
                )
            }
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        val imageCaptureCallback = imageCapture.getTakePictureRequest()?.onDiskCallback
        imageCaptureCallback?.onCaptureStarted()

        // Assert.
        assertThat(callbackCalled).isTrue()

        takePictureAsync.cancel()
    }

    @Test
    fun takePicture_canPropagateCaptureProcessProgressed(): Unit = runTest {
        // Arrange.
        var callbackCalled = false
        val progress = 100
        var resultProgress = 0

        // Act.
        val takePictureAsync =
            MainScope().async {
                imageCapture.takePicture(
                    outputFileOptions = fakeOutputFileOptions,
                    onCaptureProcessProgressed = {
                        resultProgress = it
                        callbackCalled = true
                    },
                )
            }
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        val onImageCaptureCallback = imageCapture.getTakePictureRequest()?.onDiskCallback
        onImageCaptureCallback?.onCaptureProcessProgressed(progress)

        // Assert.
        assertThat(callbackCalled).isTrue()
        assertThat(resultProgress).isEqualTo(progress)

        takePictureAsync.cancel()
    }

    @Test
    fun takePicture_canPropagatePostviewBitmapAvailable(): Unit = runTest {
        // Arrange.
        var callbackCalled = false
        val bitmap = Bitmap.createBitmap(800, 600, Bitmap.Config.ARGB_8888)
        lateinit var resultBitmap: Bitmap

        // Act.
        val takePictureAsync =
            MainScope().async {
                imageCapture.takePicture(
                    outputFileOptions = fakeOutputFileOptions,
                    onPostviewBitmapAvailable = {
                        resultBitmap = it
                        callbackCalled = true
                    },
                )
            }
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        val onImageCaptureCallback = imageCapture.getTakePictureRequest()?.onDiskCallback
        onImageCaptureCallback?.onPostviewBitmapAvailable(bitmap)

        // Assert.
        assertThat(callbackCalled).isTrue()
        assertThat(resultBitmap).isSameInstanceAs(bitmap)

        takePictureAsync.cancel()
    }

    @Test
    fun takePicture_onDisk_dispatchesCaptureStartedToCallerDispatcher() {
        verifyOnCaptureStartedDispatchedToCallerDispatcher { onCaptureStarted ->
            imageCapture.takePicture(
                outputFileOptions = fakeOutputFileOptions,
                onCaptureStarted = onCaptureStarted,
            )
        }
    }

    @Test
    fun takePicture_onDisk_multiThreadedDispatcher_onCaptureStartedCompletesBeforeReturn() {
        val outputFileResults = ImageCapture.OutputFileResults(null, ImageFormat.JPEG)
        verifyOnCaptureStartedCompletesBeforeTakePictureReturns(
            takePictureCall = { onCaptureStarted ->
                imageCapture.takePicture(
                    outputFileOptions = fakeOutputFileOptions,
                    onCaptureStarted = onCaptureStarted,
                )
            },
            triggerFinalResult = { request -> request.onFinalResult(outputFileResults) },
        )
    }

    private fun verifyOnCaptureStartedDispatchedToCallerDispatcher(
        takePictureCall: suspend (onCaptureStarted: () -> Unit) -> Any
    ) {
        // Arrange.
        val executor =
            Executors.newSingleThreadExecutor { Thread(it, "CaptureStartedDispatcher") }
                .also { backgroundExecutors.add(it) }
        val dispatcherThread =
            executor.submit<Thread> { Thread.currentThread() }.get(5, TimeUnit.SECONDS)
        val dispatcher = executor.asCoroutineDispatcher()
        val callbackThread = AtomicReference<Thread?>()
        val callbackLatch = CountDownLatch(1)

        // Act.
        val takePictureAsync =
            CoroutineScope(dispatcher).async {
                takePictureCall {
                    callbackThread.set(Thread.currentThread())
                    callbackLatch.countDown()
                }
            }
        try {
            // Wait for the coroutine start block on `dispatcher` to post `takePicture(...)` to
            // main.
            executor.submit {}.get(5, TimeUnit.SECONDS)
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            val capturingRequest = requireNotNull(imageCapture.takePictureManager.capturingRequest)
            capturingRequest.onCaptureStarted()

            // Assert.
            assertThat(callbackLatch.await(5, TimeUnit.SECONDS)).isTrue()
            assertThat(callbackThread.get()).isSameInstanceAs(dispatcherThread)
            assertThat(callbackThread.get()).isNotSameInstanceAs(Looper.getMainLooper().thread)
        } finally {
            takePictureAsync.cancel()
        }
    }

    private fun verifyOnCaptureStartedCompletesBeforeTakePictureReturns(
        takePictureCall: suspend (onCaptureStarted: () -> Unit) -> Any,
        triggerFinalResult: (RequestWithCallback) -> Unit,
    ) {
        // Arrange.
        val executor = Executors.newFixedThreadPool(2).also { backgroundExecutors.add(it) }
        val dispatcher = executor.asCoroutineDispatcher()
        val events = Collections.synchronizedList(mutableListOf<String>())
        val startedEntered = CountDownLatch(1)
        val releaseStarted = CountDownLatch(1)
        val resultReturned = CountDownLatch(1)
        val startedFinished = AtomicBoolean(false)
        val startedCompletedBeforeReturn = AtomicBoolean(false)

        // Act.
        val takePictureAsync =
            CoroutineScope(dispatcher).async(start = CoroutineStart.UNDISPATCHED) {
                val result = takePictureCall {
                    events.add("onCaptureStarted:enter")
                    startedEntered.countDown()
                    assertThat(releaseStarted.await(5, TimeUnit.SECONDS)).isTrue()
                    startedFinished.set(true)
                    events.add("onCaptureStarted:exit")
                }
                startedCompletedBeforeReturn.set(startedFinished.get())
                events.add("takePicture:return")
                resultReturned.countDown()
                result
            }
        try {
            val capturingRequest = requireNotNull(imageCapture.takePictureManager.capturingRequest)
            capturingRequest.onCaptureStarted()
            assertThat(startedEntered.await(5, TimeUnit.SECONDS)).isTrue()

            // Trigger final result immediately while thread 1 is blocked inside onCaptureStarted.
            capturingRequest.onImageCaptured()
            triggerFinalResult(capturingRequest)

            // Drain thread 2 with two probe tasks (covering both continuation.resume and the
            // resumed coroutine hop) to confirm final result is queued, not dispatched, and
            // delegatingCallback.dispose() has not run yet.
            assertThat(executor.submit<Boolean> { true }.get(5, TimeUnit.SECONDS)).isTrue()
            assertThat(executor.submit<Boolean> { true }.get(5, TimeUnit.SECONDS)).isTrue()
            assertThat(resultReturned.count).isEqualTo(1)
            assertThat(events).containsExactly("onCaptureStarted:enter")

            // Unblock onCaptureStarted and verify it finishes before takePicture returns.
            releaseStarted.countDown()
            assertThat(resultReturned.await(5, TimeUnit.SECONDS)).isTrue()
            assertThat(startedCompletedBeforeReturn.get()).isTrue()
            assertThat(events)
                .containsExactly(
                    "onCaptureStarted:enter",
                    "onCaptureStarted:exit",
                    "takePicture:return",
                )
                .inOrder()
        } finally {
            releaseStarted.countDown()
            (FakeAppConfig.getBackCamera().cameraControlInternal as FakeCameraControl)
                .completeAllCaptureRequests(CaptureResult.successfulResult())
            takePictureAsync.cancel()
        }
    }
}
