/*
 * Copyright 2025 The Android Open Source Project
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

package androidx.camera.integration.core

import android.content.Context
import androidx.camera.camera2.Camera2Config
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.CameraState
import androidx.camera.core.CameraXConfig
import androidx.camera.core.ImageCapture
import androidx.camera.core.Preview
import androidx.camera.core.SurfaceRequest
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.lifecycle.awaitInstance
import androidx.camera.testing.impl.CameraUtil
import androidx.camera.testing.impl.CameraUtil.PreTestCameraIdList
import androidx.camera.testing.impl.LabTestRule
import androidx.camera.testing.impl.SurfaceTextureProvider
import androidx.camera.testing.impl.WakelockEmptyActivityRule
import androidx.camera.testing.impl.fakes.FakeLifecycleOwner
import androidx.core.util.Consumer
import androidx.lifecycle.Observer
import androidx.test.core.app.ApplicationProvider
import androidx.test.filters.LargeTest
import com.google.common.truth.Truth.assertThat
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/** API Compat test for [CameraState] APIs */
@LargeTest
@RunWith(Parameterized::class) // Example if you parameterize by camera
class CameraStateTest(
    private val testName: String,
    private val lensFacing: Int,
    private val implName: String,
    private val cameraConfig: CameraXConfig,
) {
    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun data() =
            mutableListOf<Array<Any?>>().apply {
                CameraUtil.getAvailableCameraSelectors().forEach { selector ->
                    val lensFacing = selector.lensFacing
                    add(
                        arrayOf(
                            "config=${Camera2Config::class.simpleName} lensFacing={$lensFacing}",
                            lensFacing,
                            Camera2Config::class.simpleName,
                            Camera2Config.defaultConfig(),
                        )
                    )
                }
            }
    }

    @get:Rule(order = 0) val labTestRule = LabTestRule()

    @get:Rule(order = 1) val wakelockEmptyActivityRule = WakelockEmptyActivityRule()

    @get:Rule(order = 2)
    val cameraRule =
        CameraUtil.grantCameraPermissionAndPreTestAndPostTest(PreTestCameraIdList(cameraConfig))

    private lateinit var cameraProvider: ProcessCameraProvider
    private val lifecycleOwner = FakeLifecycleOwner()
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val cameraSelector = CameraSelector.Builder().requireLensFacing(lensFacing).build()

    @Before
    fun setUp() = runBlocking {
        ProcessCameraProvider.configureInstance(cameraConfig)
        cameraProvider = ProcessCameraProvider.awaitInstance(context)
        lifecycleOwner.startAndResume()

        // Ensure there's at least one camera available for the selector
        assumeTrue(cameraProvider.hasCamera(cameraSelector))
    }

    @After
    fun tearDown() = runBlocking {
        if (::cameraProvider.isInitialized) {
            withContext(Dispatchers.Main) { cameraProvider.unbindAll() }
            cameraProvider.shutdownAsync().get(10, TimeUnit.SECONDS)
        }
    }

    private suspend fun createPreview(): Preview {
        return withContext(Dispatchers.Main) {
            Preview.Builder().build().apply {
                surfaceProvider = SurfaceTextureProvider.createAutoDrainingSurfaceTextureProvider()
            }
        }
    }

    @Test
    fun cameraGoesToOpenState_whenUseCaseIsBound(): Unit = runBlocking {
        val preview = createPreview()
        val imageCapture = ImageCapture.Builder().build()
        val camera =
            withContext(Dispatchers.Main) {
                cameraProvider.bindToLifecycle(
                    lifecycleOwner,
                    cameraSelector,
                    preview,
                    imageCapture,
                )
            }

        camera.assertCameraState(CameraState.Type.OPEN)

        // Explicitly check current state
        val currentCameraState = camera.cameraInfo.cameraState.value
        assertThat(currentCameraState?.type).isEqualTo(CameraState.Type.OPEN)
        assertThat(currentCameraState?.error).isNull()
    }

    @Test
    fun cameraGoesToOpenState_whenLifecycleStartsLater(): Unit = runBlocking {
        val preview = createPreview()
        val imageCapture = ImageCapture.Builder().build()
        val lifecycleOwner = FakeLifecycleOwner()

        val camera =
            withContext(Dispatchers.Main) {
                cameraProvider.bindToLifecycle(
                    lifecycleOwner,
                    cameraSelector,
                    preview,
                    imageCapture,
                )
            }

        camera.assertCameraState(CameraState.Type.CLOSED)

        lifecycleOwner.startAndResume()

        camera.assertCameraState(CameraState.Type.OPEN)
        // Explicitly check current state
        val currentCameraState = camera.cameraInfo.cameraState.value
        assertThat(currentCameraState?.type).isEqualTo(CameraState.Type.OPEN)
        assertThat(currentCameraState?.error).isNull()
    }

    @Test
    fun cameraReportsStreamConfigError_whenPreviewSurfaceIsNotProvided(): Unit = runBlocking {
        // Arrange: A SurfaceProvider that initially does not provide a Surface, e.g. a
        // PreviewView that is not attached or visible.
        val pendingRequests = mutableListOf<SurfaceRequest>()
        val autoDrainingProvider = SurfaceTextureProvider.createAutoDrainingSurfaceTextureProvider()
        var provideSurface = false
        val surfaceProvider = Preview.SurfaceProvider { request ->
            if (provideSurface) {
                autoDrainingProvider.onSurfaceRequested(request)
            } else {
                pendingRequests.add(request)
            }
        }
        val errorState = CompletableDeferred<CameraState>()
        val errorObserver =
            Observer<CameraState> { state ->
                if (state.error?.code == CameraState.ERROR_STREAM_CONFIG) {
                    errorState.complete(state)
                }
            }
        val preview =
            withContext(Dispatchers.Main) {
                Preview.Builder().build().apply { this.surfaceProvider = surfaceProvider }
            }
        var camera: Camera? = null

        try {
            // Act
            camera =
                withContext(Dispatchers.Main) {
                    cameraProvider.bindToLifecycle(lifecycleOwner, cameraSelector, preview).also {
                        it.cameraInfo.cameraState.observeForever(errorObserver)
                    }
                }

            // Assert: The Surface timeout is reported as ERROR_STREAM_CONFIG while opening.
            val state = withTimeout(10.seconds) { errorState.await() }
            assertThat(state.type).isEqualTo(CameraState.Type.OPENING)
            assertThat(requireNotNull(state.error).cause).isInstanceOf(TimeoutException::class.java)

            // Act: Recover by setting the same SurfaceProvider again once it can provide a Surface.
            val recoveryStates = mutableListOf<CameraState>()
            val recoveryObserver = Observer<CameraState> { recoveryStates.add(it) }
            withContext(Dispatchers.Main) {
                camera.cameraInfo.cameraState.observeForever(recoveryObserver)
                // Discard the initial sticky delivery of OPENING(ERROR_STREAM_CONFIG).
                recoveryStates.clear()
                pendingRequests.forEach { it.willNotProvideSurface() }
                pendingRequests.clear()
                provideSurface = true
                preview.surfaceProvider = surfaceProvider
            }

            // Assert: The camera opens cleanly without spurious PENDING_OPEN or duplicate errors.
            try {
                camera.assertCameraState(CameraState.Type.OPEN)
                withContext(Dispatchers.Main) {
                    assertThat(recoveryStates.map { it.type })
                        .doesNotContain(CameraState.Type.PENDING_OPEN)
                    assertThat(recoveryStates.mapNotNull { it.error }).isEmpty()
                }
                assertThat(camera.cameraInfo.cameraState.value?.error).isNull()
            } finally {
                withContext(Dispatchers.Main) {
                    camera.cameraInfo.cameraState.removeObserver(recoveryObserver)
                }
            }
        } finally {
            withContext(Dispatchers.Main) {
                camera?.cameraInfo?.cameraState?.removeObserver(errorObserver)
                pendingRequests.forEach { it.willNotProvideSurface() }
            }
        }
    }

    private suspend fun Camera.assertCameraState(expectedType: CameraState.Type): Unit {
        val latch = CountDownLatch(1)
        withContext(Dispatchers.Main) {
            cameraInfo.cameraState.observeForever { state ->
                if (state.type == expectedType) {
                    latch.countDown()
                }
            }
        }
        assertThat(latch.await(5, TimeUnit.SECONDS)).isTrue()
    }

    @Test
    fun cameraGoesToClosedState_whenUnbound() = runBlocking {
        val preview = createPreview()
        val camera =
            withContext(Dispatchers.Main) {
                cameraProvider.bindToLifecycle(lifecycleOwner, cameraSelector, preview)
            }

        camera.assertCameraState(CameraState.Type.OPEN)

        withContext(Dispatchers.Main) { cameraProvider.unbind(preview) }

        camera.assertCameraState(CameraState.Type.CLOSED)
    }

    @Test
    fun cameraGoesToClosedState_whenLifecycleStops() = runBlocking {
        val preview = createPreview()
        val camera =
            withContext(Dispatchers.Main) {
                cameraProvider.bindToLifecycle(lifecycleOwner, cameraSelector, preview)
            }

        camera.assertCameraState(CameraState.Type.OPEN)

        lifecycleOwner.pauseAndStop()

        camera.assertCameraState(CameraState.Type.CLOSED)
    }

    @Test
    fun cameraTransitionsThroughOpeningState() = runBlocking {
        val preview = createPreview()
        val openingLatch = CountDownLatch(1)
        val openLatch = CountDownLatch(1)
        var observedOpening = false
        var observedOpen = false

        withContext(Dispatchers.Main) {
            val camera = cameraProvider.bindToLifecycle(lifecycleOwner, cameraSelector, preview)
            camera.cameraInfo.cameraState.observeForever { state ->
                when (state.type) {
                    CameraState.Type.OPENING -> {
                        observedOpening = true
                        openingLatch.countDown()
                    }

                    CameraState.Type.OPEN -> {
                        if (observedOpening) { // Ensure OPENING was seen first
                            observedOpen = true
                        }
                        openLatch.countDown()
                    }
                    else -> {}
                }
            }
        }

        assertThat(openingLatch.await(3, TimeUnit.SECONDS)).isTrue()
        assertThat(observedOpening).isTrue()
        assertThat(openLatch.await(3, TimeUnit.SECONDS)).isTrue()
        assertThat(observedOpen).isTrue() // Check if OPEN was observed after OPENING
    }

    @Test
    fun cameraStateListener_isCalled_whenStateChanges() = runBlocking {
        val preview = createPreview()

        val openListener =
            AwaitingStateListener(cameraProvider, cameraSelector, CameraState.Type.OPEN)

        withContext(Dispatchers.Main) {
            cameraProvider.bindToLifecycle(lifecycleOwner, cameraSelector, preview)
        }

        openListener.awaitState()

        val closeListener =
            AwaitingStateListener(cameraProvider, cameraSelector, CameraState.Type.CLOSED)

        withContext(Dispatchers.Main) { cameraProvider.unbindAll() }

        closeListener.awaitState()
    }

    @Test
    fun cameraStateListener_isNotCalled_afterRemoval() = runBlocking {
        val preview = createPreview()

        val openListener =
            AwaitingStateListener(cameraProvider, cameraSelector, CameraState.Type.OPEN)

        val camera =
            withContext(Dispatchers.Main) {
                cameraProvider.bindToLifecycle(lifecycleOwner, cameraSelector, preview)
            }

        openListener.awaitState()

        val closeListener =
            AwaitingStateListener(cameraProvider, cameraSelector, CameraState.Type.CLOSED)

        camera.cameraInfo.removeCameraStateListener(closeListener)

        withContext(Dispatchers.Main) { cameraProvider.unbindAll() }

        assertTimeout { closeListener.awaitState(100.milliseconds) }
    }

    private suspend fun assertTimeout(block: suspend () -> Unit) {
        try {
            block()
        } catch (_: TimeoutCancellationException) {}
    }

    /**
     * A [CameraState] listening consumer that waits for a specific [CameraState.Type].
     *
     * This listener is attached to corresponding camera upon initialization and receives camera
     * states updates on a background thread. The [awaitState] method can be used to suspend until
     * the state is observed.
     *
     * @param cameraProvider The [ProcessCameraProvider] used to get camera info.
     * @param cameraSelector The [CameraSelector] for the camera to observe.
     * @param stateType The [CameraState.Type] to wait for.
     */
    private class AwaitingStateListener(
        private val cameraProvider: ProcessCameraProvider,
        private val cameraSelector: CameraSelector,
        private val stateType: CameraState.Type,
    ) : Consumer<CameraState> {
        private val deferred = CompletableDeferred<Unit>()
        private val executorService = Executors.newSingleThreadExecutor()

        init {
            cameraProvider
                .getCameraInfo(cameraSelector)
                .addCameraStateListener(executorService, this)
        }

        override fun accept(value: CameraState) {
            if (stateType == value.type) {
                deferred.complete(Unit)
            }
        }

        suspend fun awaitState(timeout: Duration = 5.seconds) {
            withTimeout(timeout) { deferred.await() }

            cameraProvider.getCameraInfo(cameraSelector).removeCameraStateListener(this)

            executorService.shutdown()
        }
    }
}
