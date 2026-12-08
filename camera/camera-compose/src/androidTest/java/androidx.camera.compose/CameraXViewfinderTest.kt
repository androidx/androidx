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

@file:Suppress("DEPRECATION")

package androidx.camera.compose

import android.content.Context
import android.graphics.Matrix
import android.graphics.Rect
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.TotalCaptureResult
import android.os.Build
import android.view.Surface
import android.view.SurfaceView
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import androidx.camera.camera2.Camera2Config
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.CameraXConfig
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageCapture
import androidx.camera.core.Preview
import androidx.camera.core.SurfaceOrientedMeteringPointFactory
import androidx.camera.core.SurfaceRequest
import androidx.camera.core.impl.ImageOutputConfig
import androidx.camera.extensions.ExtensionMode
import androidx.camera.extensions.ExtensionSessionConfig
import androidx.camera.extensions.ExtensionsManager
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.testing.impl.AndroidUtil
import androidx.camera.testing.impl.CameraUtil
import androidx.camera.testing.impl.CameraUtil.PreTestCameraIdList
import androidx.camera.testing.impl.ExtensionsUtil
import androidx.camera.testing.impl.RequireForegroundRule
import androidx.camera.testing.impl.fakes.FakeLifecycleOwner
import androidx.camera.viewfinder.compose.MutableCoordinateTransformer
import androidx.camera.viewfinder.core.FocusState
import androidx.camera.viewfinder.core.ImplementationMode
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.isNotDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import androidx.compose.ui.unit.dp
import androidx.concurrent.futures.await
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ApplicationProvider
import androidx.test.filters.LargeTest
import com.google.common.truth.Truth.assertThat
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.resume
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.produceIn
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assume
import org.junit.Assume.assumeFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

@LargeTest
@RunWith(Parameterized::class)
class CameraXViewfinderTest(private val implName: String, private val cameraConfig: CameraXConfig) {
    @get:Rule(order = 0)
    val requireForegroundRule = RequireForegroundRule {
        assumeFalse(
            "CameraXViewfinder tests are flaky on API 24 emulator (b/552066686, b/538633901)",
            AndroidUtil.isEmulator(24),
        )
    }

    @get:Rule(order = 1)
    val useCamera =
        CameraUtil.grantCameraPermissionAndPreTestAndPostTest(PreTestCameraIdList(cameraConfig))

    @get:Rule(order = 2) val composeTest = createComposeRule()

    @Test
    fun viewfinderIsDisplayed_withValidSurfaceRequest() = runViewfinderTest {
        composeTest.setContent {
            val currentSurfaceRequest: SurfaceRequest? by surfaceRequests.collectAsState()
            currentSurfaceRequest?.let { surfaceRequest ->
                CameraXViewfinder(
                    surfaceRequest = surfaceRequest,
                    modifier = Modifier.testTag(CAMERAX_VIEWFINDER_TEST_TAG),
                )
            }
        }

        // Start the camera
        val _ = startCamera()

        // Wait for first SurfaceRequest
        surfaceRequests.filterNotNull().first()

        composeTest.awaitIdle()

        // CameraXViewfinder should now have a child Viewfinder
        composeTest
            .onNodeWithTag(CAMERAX_VIEWFINDER_TEST_TAG)
            .assertIsDisplayed()
            .assert(SemanticsMatcher.hasChild())

        ensureCameraIsStreaming()
    }

    @OptIn(DelicateCoroutinesApi::class)
    @Test
    fun changingImplementation_sendsNewSurfaceRequest() = runViewfinderTest {
        var implementationMode: ImplementationMode by mutableStateOf(ImplementationMode.EXTERNAL)
        composeTest.setContent {
            val currentSurfaceRequest: SurfaceRequest? by surfaceRequests.collectAsState()
            currentSurfaceRequest?.let { surfaceRequest ->
                CameraXViewfinder(
                    surfaceRequest = surfaceRequest,
                    implementationMode = implementationMode,
                    modifier = Modifier.testTag(CAMERAX_VIEWFINDER_TEST_TAG),
                )
            }
        }

        // Collect expected number of SurfaceRequests for 2 mode changes
        val surfaceRequestSequence = surfaceRequests.filterNotNull().take(3).produceIn(this)

        // Start the camera
        val _ = startCamera()

        // Swap implementation modes twice to produce 3 SurfaceRequests
        val allSurfaceRequests = buildList {
            for (surfaceRequest in surfaceRequestSequence) {
                add(surfaceRequest)
                composeTest.awaitIdle()

                if (!surfaceRequestSequence.isClosedForReceive) {
                    // Changing the implementation mode will invalidate the previous SurfaceRequest
                    // and cause Preview to send a new SurfaceRequest
                    implementationMode = implementationMode.swapMode()
                    composeTest.awaitIdle()
                }
            }
        }

        assertThat(allSurfaceRequests.size).isEqualTo(3)
        assertThat(allSurfaceRequests).containsNoDuplicates()
    }

    @Test
    fun cancelledSurfaceRequest_doesNotInstantiateViewfinder() = runViewfinderTest {
        // Start the camera
        val _ = startCamera()

        // Wait for first SurfaceRequest
        val surfaceRequest = surfaceRequests.filterNotNull().first()

        // Reset surface provider to cause cancellation of the last SurfaceRequest
        resetPreviewSurfaceProvider()

        // Ensure the SurfaceRequest is cancelled
        surfaceRequest.awaitCancellation()

        // Pass on cancelled SurfaceRequest to CameraXViewfinder
        composeTest.setContent {
            CameraXViewfinder(
                surfaceRequest = surfaceRequest,
                modifier = Modifier.testTag(CAMERAX_VIEWFINDER_TEST_TAG),
            )
        }

        composeTest.awaitIdle()

        // Viewfinder should not be displayed since SurfaceRequest was cancelled
        composeTest.onNodeWithTag(CAMERAX_VIEWFINDER_TEST_TAG).assertIsNotDisplayed()
    }

    @Test
    fun removingViewfinder_andAddingWithSameSurfaceRequest_recovers() = runViewfinderTest {
        val showViewfinderContent = mutableStateOf(true)
        composeTest.setContent {
            var showContent by remember { showViewfinderContent }
            val currentSurfaceRequest: SurfaceRequest? by surfaceRequests.collectAsState()
            if (showContent) {
                currentSurfaceRequest?.let { surfaceRequest ->
                    CameraXViewfinder(
                        surfaceRequest = surfaceRequest,
                        modifier = Modifier.testTag(CAMERAX_VIEWFINDER_TEST_TAG),
                    )
                }
            }
        }

        // Start the camera
        val _ = startCamera()

        // Wait for first SurfaceRequest
        val firstSurfaceRequest = surfaceRequests.filterNotNull().first()

        composeTest.awaitIdle()

        // CameraXViewfinder should now have a child Viewfinder
        composeTest
            .onNodeWithTag(CAMERAX_VIEWFINDER_TEST_TAG)
            .assertIsDisplayed()
            .assert(SemanticsMatcher.hasChild())

        ensureCameraIsStreaming()

        // Remove the Viewfinder from the composition
        showViewfinderContent.value = false

        composeTest.waitUntil(timeoutMillis = 5000) {
            composeTest.onNodeWithTag(CAMERAX_VIEWFINDER_TEST_TAG).isNotDisplayed()
        }

        // Add the Viewfinder back to the composition
        showViewfinderContent.value = true

        composeTest.awaitIdle()

        // CameraXViewfinder should now be displayed with a child viewfinder
        composeTest
            .onNodeWithTag(CAMERAX_VIEWFINDER_TEST_TAG)
            .assertIsDisplayed()
            .assert(SemanticsMatcher.hasChild())

        var newSurfaceRequest: SurfaceRequest? = null
        composeTest.waitUntil(timeoutMillis = 5000) {
            surfaceRequests.value
                .takeIf { it != null && it !== firstSurfaceRequest }
                ?.also { newSurfaceRequest = it } != null
        }

        ensureCameraIsStreaming()

        // A new surface request should have been created since the old one was invalidated
        assertThat(newSurfaceRequest).isNotNull()
        assertThat(newSurfaceRequest).isNotSameInstanceAs(firstSurfaceRequest)
    }

    @Test
    fun movableContentOf_recoversAfterMove() = runViewfinderTest {
        val moveViewfinderContent = mutableStateOf(false)
        composeTest.setContent {
            val currentSurfaceRequest: SurfaceRequest? by surfaceRequests.collectAsState()

            Column {
                val content = remember {
                    movableContentOf {
                        currentSurfaceRequest?.let { surfaceRequest ->
                            CameraXViewfinder(
                                surfaceRequest = surfaceRequest,
                                implementationMode = ImplementationMode.EXTERNAL,
                                modifier = Modifier.testTag(CAMERAX_VIEWFINDER_TEST_TAG),
                            )
                        }
                    }
                }

                var moveContent by remember { moveViewfinderContent }

                if (moveContent) {
                    content()
                } else {
                    content()
                }
            }
        }

        // Start the camera
        val _ = startCamera()

        // Wait for first SurfaceRequest
        surfaceRequests.filterNotNull().first()

        composeTest.awaitIdle()

        // CameraXViewfinder should now have a child Viewfinder
        composeTest
            .onNodeWithTag(CAMERAX_VIEWFINDER_TEST_TAG)
            .assertIsDisplayed()
            .assert(SemanticsMatcher.hasChild())

        ensureCameraIsStreaming()

        // Move the content
        moveViewfinderContent.value = true

        composeTest.awaitIdle()

        // CameraXViewfinder should still have a child Viewfinder
        composeTest
            .onNodeWithTag(CAMERAX_VIEWFINDER_TEST_TAG)
            .assertIsDisplayed()
            .assert(SemanticsMatcher.hasChild())

        ensureCameraIsStreaming()
    }

    @Test
    fun streamState_transitionsToStreamingAndBackToIdle_whenRequestRemoved() = runViewfinderTest {
        assertStreamStateTest {
            // Scenario: Pipeline Reconfiguration (Request removed)
            setSurfaceRequest(null)
        }
    }

    @Test
    fun streamState_transitionsToIdle_whenRequestInvalidated() = runViewfinderTest {
        assertStreamStateTest { currentRequest ->
            // Scenario: Pipeline Reconfiguration (Invalidation)
            withContext(Dispatchers.Main) { currentRequest?.invalidate() }
        }
    }

    @Test
    fun streamState_transitionsToIdle_whenCameraStopped() = runViewfinderTest {
        assertStreamStateTest {
            // Scenario: Hardware Shutdown (Camera stopped/unbound)
            stopCamera()
        }
    }

    @Test
    fun streamState_transitionsToIdle_whenDisposed() = runViewfinderTest {
        var showViewfinder by mutableStateOf(true)
        assertStreamStateTest(shouldShowViewfinder = { showViewfinder }) {
            // Scenario: UI Detachment (Disposal)
            showViewfinder = false
        }
    }

    @Test
    fun streamState_transitionsToIdle_whenLifecycleStopped() = runViewfinderTest {
        assertStreamStateTest {
            // Scenario: Hardware Shutdown (Lifecycle STOPPED)
            val startTime = TimeSource.Monotonic.markNow()
            pauseLifecycle()

            // Verifying transition to IDLE
            composeTest.waitUntil(timeoutMillis = 5000) {
                currentStreamState.get() == Preview.STREAM_STATE_IDLE
            }
            val elapsed = startTime.elapsedNow()

            // Should be immediate (less than 1s) even if device close is delayed
            assertThat(elapsed).isLessThan(1.seconds)
        }
    }

    @Test
    fun streamState_recoversToStreaming_whenLifecycleResumed() = runViewfinderTest {
        assertStreamStateTest {
            // Pause lifecycle and wait for IDLE
            pauseLifecycle()
            composeTest.waitUntil(timeoutMillis = 5000) {
                currentStreamState.get() == Preview.STREAM_STATE_IDLE
            }

            // Resume lifecycle
            resumeLifecycle()

            // Verifying transition back to STREAMING
            composeTest.waitUntil(timeoutMillis = 10000) {
                currentStreamState.get() == Preview.STREAM_STATE_STREAMING
            }

            // Finally trigger IDLE for assertStreamStateTest to complete
            stopCamera()
        }
    }

    private suspend fun PreviewTestScope.assertStreamStateTest(
        shouldShowViewfinder: @Composable () -> Boolean = { true },
        block: suspend PreviewTestScope.(currentRequest: SurfaceRequest?) -> Unit,
    ) {
        var currentRequest: SurfaceRequest? = null
        composeTest.setContent {
            if (shouldShowViewfinder()) {
                val currentSurfaceRequest: SurfaceRequest? by surfaceRequests.collectAsState()
                currentSurfaceRequest?.let { surfaceRequest ->
                    currentRequest = surfaceRequest
                    CameraXViewfinder(
                        surfaceRequest = surfaceRequest,
                        onStreamStateChanged = { currentStreamState.set(it) },
                        modifier = Modifier.testTag(CAMERAX_VIEWFINDER_TEST_TAG),
                    )
                }
            }
        }

        // Wait for composition
        composeTest.awaitIdle()
        assertThat(currentStreamState.get()).isEqualTo(Preview.STREAM_STATE_IDLE)

        // Start the camera
        val _ = startCamera()

        // Wait for state to become STREAMING
        composeTest.waitUntil(timeoutMillis = 10000) {
            currentStreamState.get() == Preview.STREAM_STATE_STREAMING
        }

        block(currentRequest)

        // Wait for state to become IDLE (if not already handled in block)
        composeTest.waitUntil(timeoutMillis = 10000) {
            currentStreamState.get() == Preview.STREAM_STATE_IDLE
        }
    }

    @Test
    fun cameraxViewfinder_tapToFocus_triggersCallback() = runViewfinderTest {
        val events = CopyOnWriteArrayList<Pair<Offset, Int>>()
        composeTest.setContent {
            val currentSurfaceRequest: SurfaceRequest? by surfaceRequests.collectAsState()
            currentSurfaceRequest?.let { surfaceRequest ->
                CameraXViewfinder(
                    surfaceRequest = surfaceRequest,
                    isTapToFocusEnabled = true,
                    autoCancelDurationMillis = 8000L,
                    onTapToFocus = { offset, state -> events.add(offset to state) },
                    modifier = Modifier.testTag(CAMERAX_VIEWFINDER_TEST_TAG),
                )
            }
        }

        val camera = startCamera()
        surfaceRequests.filterNotNull().first()
        composeTest.awaitIdle()
        ensureCameraIsStreaming()

        var expectedOffset = Offset.Zero
        composeTest.onNodeWithTag(CAMERAX_VIEWFINDER_TEST_TAG).performTouchInput {
            expectedOffset = center
            click(center)
        }

        composeTest.waitUntil(timeoutMillis = 10_000) { events.size >= 2 }

        assertThat(events.first()).isEqualTo(expectedOffset to FocusState.STARTED)
        assertThat(events.map { it.first }).containsExactly(expectedOffset, expectedOffset)

        val probeAction =
            FocusMeteringAction.Builder(
                    SurfaceOrientedMeteringPointFactory(1f, 1f).createPoint(0.5f, 0.5f)
                )
                .build()
        if (camera.cameraInfo.isFocusMeteringSupported(probeAction)) {
            assertThat(events.last().second)
                .isIn(listOf(FocusState.FOCUSED, FocusState.NOT_FOCUSED))
        } else {
            assertThat(events.last().second).isEqualTo(FocusState.FAILED)
        }
    }

    @Test
    fun cameraxViewfinder_pinchToZoom_triggersCallback() = runViewfinderTest {
        var latestZoomRatio = 1f
        composeTest.setContent {
            val currentSurfaceRequest: SurfaceRequest? by surfaceRequests.collectAsState()
            currentSurfaceRequest?.let { surfaceRequest ->
                CameraXViewfinder(
                    surfaceRequest = surfaceRequest,
                    isPinchToZoomEnabled = true,
                    onZoomRatioChanged = { ratio -> latestZoomRatio = ratio },
                    modifier = Modifier.testTag(CAMERAX_VIEWFINDER_TEST_TAG),
                )
            }
        }

        val camera = startCamera()
        Assume.assumeTrue(
            camera.cameraInfo.zoomState.value!!.maxZoomRatio >
                camera.cameraInfo.zoomState.value!!.minZoomRatio
        )
        surfaceRequests.filterNotNull().first()
        composeTest.awaitIdle()
        composeTest.waitUntil(5_000) {
            composeTest
                .onAllNodesWithTag(CAMERAX_VIEWFINDER_TEST_TAG)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }

        composeTest.onNodeWithTag(CAMERAX_VIEWFINDER_TEST_TAG).performTouchInput {
            pinch(
                start0 = Offset(centerX - 10f, centerY),
                end0 = Offset(width * 0.05f, centerY),
                start1 = Offset(centerX + 10f, centerY),
                end1 = Offset(width * 0.95f, centerY),
            )
        }

        composeTest.awaitIdle()
        assertThat(latestZoomRatio).isGreaterThan(1f)
    }

    @Test
    fun cameraxViewfinder_screenFlashReady_triggersCallback() = runViewfinderTest {
        var isScreenFlashReady = false
        composeTest.setContent {
            val currentSurfaceRequest: SurfaceRequest? by surfaceRequests.collectAsState()
            val context = LocalContext.current
            (context as? android.app.Activity)?.window
            currentSurfaceRequest?.let { surfaceRequest ->
                CameraXViewfinder(
                    surfaceRequest = surfaceRequest,
                    onScreenFlashReady = { isScreenFlashReady = true },
                    modifier = Modifier.testTag(CAMERAX_VIEWFINDER_TEST_TAG),
                )
            }
        }

        val _ = startCamera()
        surfaceRequests.filterNotNull().first()
        composeTest.awaitIdle()

        assertThat(isScreenFlashReady).isTrue()
    }

    @Test
    fun viewfinderCanEnterStreamingState_withExtensionSessionConfig() = runViewfinderTest {
        Assume.assumeTrue(!Build.MODEL.contains("Cuttlefish", true))
        val context = ApplicationProvider.getApplicationContext<Context>()
        ExtensionsUtil.assumePcsSupportedForImageCapture(context)

        var hostView: View? = null
        composeTest.setContent {
            val view = LocalView.current
            SideEffect { hostView = view }
            val currentSurfaceRequest: SurfaceRequest? by surfaceRequests.collectAsState()
            currentSurfaceRequest?.let { surfaceRequest ->
                CameraXViewfinder(
                    surfaceRequest = surfaceRequest,
                    onStreamStateChanged = { currentStreamState.set(it) },
                    modifier = Modifier.testTag(CAMERAX_VIEWFINDER_TEST_TAG),
                )
            }
        }

        composeTest.awaitIdle()
        assertThat(currentStreamState.get()).isEqualTo(Preview.STREAM_STATE_IDLE)

        val _ = startCameraWithExtension()

        composeTest.waitUntil(timeoutMillis = 10000) {
            currentStreamState.get() == Preview.STREAM_STATE_STREAMING
        }

        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.TIRAMISU) {
            // Assert: SurfaceView isn't supported by Camera2 Extensions on API 33 and below, so the
            // default implementation mode should fall back to EMBEDDED (TextureView).
            composeTest.runOnIdle {
                val rootView = checkNotNull(hostView)
                assertThat(rootView.containsViewOfType(SurfaceView::class.java)).isFalse()
                assertThat(rootView.containsViewOfType(TextureView::class.java)).isTrue()
            }
        }
    }

    @Test
    fun preAppliedTransformationInfoUpdate_updatesCoordinateTransformerOnNextFrame() =
        runViewfinderTest {
            runManualClockTransformationTest { surfaceRequest, displayRotation, transformer ->
                val displaySensorRotation =
                    surfaceRequest.camera.cameraInfo.getSensorRotationDegrees(displayRotation)
                val sensorToBufferAt0 =
                    Matrix().apply { setRotate(displaySensorRotation.toFloat()) }
                val sensorToBufferAt180 =
                    Matrix().apply { setRotate(((displaySensorRotation + 180) % 360).toFloat()) }
                val cropRect =
                    Rect(0, 0, surfaceRequest.resolution.width, surfaceRequest.resolution.height)
                composeTest.runOnUiThread {
                    surfaceRequest.updateTransformationInfo(
                        SurfaceRequest.TransformationInfo.of(
                            cropRect,
                            /* rotationDegrees= */ 0,
                            ImageOutputConfig.ROTATION_NOT_SPECIFIED,
                            /* hasCameraTransform= */ false,
                            sensorToBufferAt0,
                            /* mirroring= */ false,
                        )
                    )
                }
                composeTest.mainClock.advanceTimeByFrame()
                val pointAt0Degrees = with(transformer) { Offset(10f, 20f).transform() }

                composeTest.runOnUiThread {
                    surfaceRequest.updateTransformationInfo(
                        SurfaceRequest.TransformationInfo.of(
                            cropRect,
                            /* rotationDegrees= */ 180,
                            ImageOutputConfig.ROTATION_NOT_SPECIFIED,
                            /* hasCameraTransform= */ false,
                            sensorToBufferAt180,
                            /* mirroring= */ false,
                        )
                    )
                }
                // Advance a single frame without pumping extra coroutine dispatches: the updated
                // TransformationInfo should take effect immediately in the next composition pass.
                composeTest.mainClock.advanceTimeByFrame()
                val pointAt180Degrees = with(transformer) { Offset(10f, 20f).transform() }

                assertThat(pointAt180Degrees).isNotEqualTo(pointAt0Degrees)
                assertThat(pointAt0Degrees.x + pointAt180Degrees.x)
                    .isWithin(1f)
                    .of(surfaceRequest.resolution.width.toFloat())
                assertThat(pointAt0Degrees.y + pointAt180Degrees.y)
                    .isWithin(1f)
                    .of(surfaceRequest.resolution.height.toFloat())
            }
        }

    @Test
    fun deferredTransformationInfo_alwaysUsesDisplayRotation() = runViewfinderTest {
        runManualClockTransformationTest { surfaceRequest, displayRotation, transformer ->
            val displaySourceRotation =
                surfaceRequest.camera.cameraInfo.getSensorRotationDegrees(displayRotation)
            val staleRotation = (displaySourceRotation + 180) % 360
            val cropRect =
                Rect(0, 0, surfaceRequest.resolution.width, surfaceRequest.resolution.height)

            // First, record the expected transformed point when the source rotation is
            // displaySourceRotation (identity sensorToBufferTransform -> bakedRotation = 0).
            composeTest.runOnUiThread {
                surfaceRequest.updateTransformationInfo(
                    SurfaceRequest.TransformationInfo.of(
                        cropRect,
                        displaySourceRotation,
                        displayRotation,
                        /* hasCameraTransform= */ false,
                        Matrix(),
                        /* mirroring= */ false,
                    )
                )
            }
            composeTest.mainClock.advanceTimeByFrame()
            val expectedPointForDisplayRotation = with(transformer) { Offset(10f, 20f).transform() }

            // Now send DEFERRED (hasCameraTransform = true) TransformationInfo updates whose
            // rotationDegrees is stale (180 degrees off from the current display rotation), both
            // with ROTATION_NOT_SPECIFIED and with an explicit non-display targetRotation.
            // CameraXViewfinder should orient the preview upright for the display in both cases.
            for (targetRotation in
                listOf(ImageOutputConfig.ROTATION_NOT_SPECIFIED, (displayRotation + 2) % 4)) {
                composeTest.runOnUiThread {
                    surfaceRequest.updateTransformationInfo(
                        SurfaceRequest.TransformationInfo.of(
                            cropRect,
                            staleRotation,
                            targetRotation,
                            /* hasCameraTransform= */ true,
                            Matrix(),
                            /* mirroring= */ false,
                        )
                    )
                }
                composeTest.mainClock.advanceTimeByFrame()
                val pointWithDeferredTransform = with(transformer) { Offset(10f, 20f).transform() }

                assertThat(pointWithDeferredTransform.x)
                    .isWithin(1f)
                    .of(expectedPointForDisplayRotation.x)
                assertThat(pointWithDeferredTransform.y)
                    .isWithin(1f)
                    .of(expectedPointForDisplayRotation.y)
            }
        }
    }

    /**
     * Shows an [ImplementationMode.EMBEDDED] [CameraXViewfinder], starts the camera and waits for
     * it to stream, then runs [block] with the first [SurfaceRequest], the display rotation, and
     * the viewfinder's [MutableCoordinateTransformer] while the compose clock only advances
     * manually.
     */
    private suspend fun PreviewTestScope.runManualClockTransformationTest(
        block:
            suspend (
                surfaceRequest: SurfaceRequest,
                displayRotation: Int,
                coordinateTransformer: MutableCoordinateTransformer,
            ) -> Unit
    ) {
        val coordinateTransformer = MutableCoordinateTransformer()
        var displayRotation = Surface.ROTATION_0
        composeTest.setContent {
            displayRotation = LocalView.current.display?.rotation ?: Surface.ROTATION_0
            val currentSurfaceRequest: SurfaceRequest? by surfaceRequests.collectAsState()
            currentSurfaceRequest?.let { surfaceRequest ->
                CameraXViewfinder(
                    surfaceRequest = surfaceRequest,
                    implementationMode = ImplementationMode.EMBEDDED,
                    coordinateTransformer = coordinateTransformer,
                    modifier = Modifier.size(100.dp, 200.dp).testTag(CAMERAX_VIEWFINDER_TEST_TAG),
                )
            }
        }

        val _ = startCamera()
        val surfaceRequest = surfaceRequests.filterNotNull().first()
        composeTest.awaitIdle()
        ensureCameraIsStreaming()

        composeTest.mainClock.autoAdvance = false
        try {
            block(surfaceRequest, displayRotation, coordinateTransformer)
        } finally {
            composeTest.mainClock.autoAdvance = true
        }
    }

    @Test
    fun cancelledReplacementSurfaceRequest_tearsDownPreviousViewfinder() = runViewfinderTest {
        var displayedSurfaceRequest by mutableStateOf<SurfaceRequest?>(null)
        composeTest.setContent {
            displayedSurfaceRequest?.let { surfaceRequest ->
                CameraXViewfinder(
                    surfaceRequest = surfaceRequest,
                    modifier = Modifier.testTag(CAMERAX_VIEWFINDER_TEST_TAG),
                )
            }
        }

        val _ = startCamera()
        val firstRequest = surfaceRequests.filterNotNull().first()
        displayedSurfaceRequest = firstRequest
        composeTest.awaitIdle()
        composeTest
            .onNodeWithTag(CAMERAX_VIEWFINDER_TEST_TAG)
            .assertIsDisplayed()
            .assert(SemanticsMatcher.hasChild())
        ensureCameraIsStreaming()

        // Trigger a replacement SurfaceRequest, cancel it before handing it to CameraXViewfinder,
        // and verify that the previous Viewfinder is torn down rather than stranded.
        firstRequest.invalidate()
        val secondRequest = surfaceRequests.filterNotNull().first { it !== firstRequest }
        resetPreviewSurfaceProvider()
        secondRequest.awaitCancellation()

        displayedSurfaceRequest = secondRequest
        composeTest.awaitIdle()

        composeTest.onNodeWithTag(CAMERAX_VIEWFINDER_TEST_TAG).assertIsNotDisplayed()
    }

    @Test
    fun newSurfaceRequest_withSameResolution_reusesSurface() = runViewfinderTest {
        composeTest.setContent {
            val currentSurfaceRequest: SurfaceRequest? by surfaceRequests.collectAsState()
            currentSurfaceRequest?.let { surfaceRequest ->
                CameraXViewfinder(
                    surfaceRequest = surfaceRequest,
                    modifier = Modifier.testTag(CAMERAX_VIEWFINDER_TEST_TAG),
                )
            }
        }

        val _ = startCamera()
        val firstRequest = surfaceRequests.filterNotNull().first()
        composeTest.awaitIdle()
        ensureCameraIsStreaming()
        val firstSurface = firstRequest.deferrableSurface.surface.get(5, TimeUnit.SECONDS)

        // Invalidating the request makes the Preview send a new request with the same resolution.
        firstRequest.invalidate()
        val secondRequest = surfaceRequests.filterNotNull().first { it !== firstRequest }
        composeTest.awaitIdle()
        ensureCameraIsStreaming()
        val secondSurface = secondRequest.deferrableSurface.surface.get(5, TimeUnit.SECONDS)

        assertThat(secondRequest.resolution).isEqualTo(firstRequest.resolution)
        assertThat(secondSurface).isSameInstanceAs(firstSurface)
    }

    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun data() = listOf(arrayOf(Camera2Config::class.simpleName, Camera2Config.defaultConfig()))

        private const val CAMERAX_VIEWFINDER_TEST_TAG = "CameraXViewfinderTestTag"
        private const val NUM_FRAMES_TO_WAIT_FOR = 10

        private val EXTENSION_MODES =
            listOf(
                ExtensionMode.BOKEH,
                ExtensionMode.HDR,
                ExtensionMode.NIGHT,
                ExtensionMode.FACE_RETOUCH,
                ExtensionMode.AUTO,
            )
    }

    private inline fun runViewfinderTest(crossinline block: suspend PreviewTestScope.() -> Unit) =
        runBlocking {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val cameraProvider =
                withTimeout(10.seconds) {
                    ProcessCameraProvider.configureInstance(cameraConfig)
                    ProcessCameraProvider.getInstance(context).await()
                }

            var fakeLifecycleOwner: FakeLifecycleOwner? = null
            val extensionsManagerRef = AtomicReference<ExtensionsManager?>(null)
            try {
                val deliveredFrameCount = AtomicLong(0)
                val preview =
                    Preview.Builder()
                        .also {
                            Camera2Interop.Extender(it)
                                .setSessionCaptureCallback(
                                    object : CameraCaptureSession.CaptureCallback() {
                                        override fun onCaptureCompleted(
                                            session: CameraCaptureSession,
                                            request: CaptureRequest,
                                            result: TotalCaptureResult,
                                        ) {
                                            super.onCaptureCompleted(session, request, result)
                                            deliveredFrameCount.incrementAndGet()
                                        }
                                    }
                                )
                        }
                        .build()

                val surfaceRequests = MutableStateFlow<SurfaceRequest?>(null)
                val resetPreviewSurfaceProvider = suspend {
                    withContext(Dispatchers.Main) {
                        // Reset the surface provider to a new lambda that will continue to
                        // publish to surfaceRequests
                        preview.setSurfaceProvider { surfaceRequest ->
                            surfaceRequests.value = surfaceRequest
                        }
                    }
                }
                    .also { it.invoke() }

                val startCamera = suspend {
                    withContext(Dispatchers.Main) {
                        val lifecycleOwner =
                            FakeLifecycleOwner().apply {
                                startAndResume()
                                fakeLifecycleOwner = this
                            }

                        val firstAvailableCameraSelector =
                            cameraProvider.availableCameraInfos
                                .asSequence()
                                .map { it.cameraSelector }
                                .first()
                        cameraProvider.bindToLifecycle(
                            lifecycleOwner,
                            firstAvailableCameraSelector,
                            preview,
                        )
                    }
                }

                val startCameraWithExtension = suspend {
                    // ExtensionsManager.getInstanceAsync and isExtensionAvailable query OEM vendor
                    // characteristics synchronously on the caller thread, so run them on a
                    // dedicated daemon executor (shut down in finally) rather than blocking the
                    // test thread or stranding a Dispatchers.IO worker if an OEM binder hangs.
                    val initExecutor = Executors.newSingleThreadExecutor { runnable ->
                        Thread(runnable, "ExtensionsManagerInit").apply { isDaemon = true }
                    }
                    val selectorAndMode =
                        try {
                            initExecutor
                                .submit<Pair<CameraSelector, Int>?> {
                                    val manager =
                                        ExtensionsManager.getInstanceAsync(context, cameraProvider)
                                            .get()
                                            .also { extensionsManagerRef.set(it) }
                                    // Prefers the back camera since Extensions are usually best
                                    // supported on it.
                                    listOf(
                                            CameraSelector.DEFAULT_BACK_CAMERA,
                                            CameraSelector.DEFAULT_FRONT_CAMERA,
                                        )
                                        .filter { cameraProvider.hasCamera(it) }
                                        .firstNotNullOfOrNull { selector ->
                                            EXTENSION_MODES.firstOrNull {
                                                    manager.isExtensionAvailable(selector, it)
                                                }
                                                ?.let { mode -> selector to mode }
                                        }
                                }
                                .get(10, TimeUnit.SECONDS)
                        } finally {
                            // Interrupts the init task if it is still blocked in an OEM binder
                            // call.
                            initExecutor.shutdownNow()
                        }
                    Assume.assumeTrue(
                        "No camera supports any Extension mode.",
                        selectorAndMode != null,
                    )
                    val (cameraSelector, extensionMode) = checkNotNull(selectorAndMode)
                    val manager = checkNotNull(extensionsManagerRef.get())
                    val imageCapture = ImageCapture.Builder().build()
                    val extensionSessionConfig =
                        ExtensionSessionConfig(extensionMode, manager, preview, imageCapture)
                    withContext(Dispatchers.Main) {
                        val lifecycleOwner =
                            FakeLifecycleOwner().apply {
                                startAndResume()
                                fakeLifecycleOwner = this
                            }
                        cameraProvider.bindToLifecycle(
                            lifecycleOwner,
                            cameraSelector,
                            extensionSessionConfig,
                        )
                    }
                }

                val stopCamera = suspend {
                    withContext(Dispatchers.Main) {
                        fakeLifecycleOwner?.apply {
                            if (lifecycle.currentState == Lifecycle.State.RESUMED) {
                                pauseAndStop()
                            }
                            if (lifecycle.currentState == Lifecycle.State.STARTED) {
                                stop()
                            }
                            if (lifecycle.currentState == Lifecycle.State.CREATED) {
                                destroy()
                            }
                        }
                        fakeLifecycleOwner = null
                        cameraProvider.unbindAll()
                    }
                }

                val pauseLifecycle = suspend {
                    withContext(Dispatchers.Main) {
                        fakeLifecycleOwner?.apply {
                            if (lifecycle.currentState == Lifecycle.State.RESUMED) {
                                pauseAndStop()
                            } else if (lifecycle.currentState == Lifecycle.State.STARTED) {
                                stop()
                            }
                        }
                    }
                    Unit
                }

                val resumeLifecycle = suspend {
                    withContext(Dispatchers.Main) {
                        if (
                            fakeLifecycleOwner?.lifecycle?.currentState == Lifecycle.State.CREATED
                        ) {
                            fakeLifecycleOwner?.startAndResume()
                        } else if (
                            fakeLifecycleOwner?.lifecycle?.currentState == Lifecycle.State.STARTED
                        ) {
                            fakeLifecycleOwner?.start()
                        }
                    }
                    Unit
                }

                with(
                    PreviewTestScope(
                        surfaceRequests = surfaceRequests.asStateFlow(),
                        setSurfaceRequest = { surfaceRequests.value = it },
                        resetPreviewSurfaceProvider = resetPreviewSurfaceProvider,
                        startCamera = startCamera,
                        startCameraWithExtension = startCameraWithExtension,
                        stopCamera = stopCamera,
                        pauseLifecycle = pauseLifecycle,
                        resumeLifecycle = resumeLifecycle,
                        coroutineContext = coroutineContext,
                        frameCount = deliveredFrameCount,
                    )
                ) {
                    block()
                }
            } finally {
                withContext(Dispatchers.Main) {
                    fakeLifecycleOwner?.apply {
                        if (lifecycle.currentState == Lifecycle.State.RESUMED) {
                            pauseAndStop()
                        }
                        if (lifecycle.currentState == Lifecycle.State.STARTED) {
                            stop()
                        }
                        if (lifecycle.currentState == Lifecycle.State.CREATED) {
                            destroy()
                        }
                    }
                }
                try {
                    extensionsManagerRef.get()?.let {
                        withTimeout(10.seconds) { it.shutdown().await() }
                    }
                } finally {
                    withTimeout(30.seconds) { cameraProvider.shutdownAsync().await() }
                }
            }
        }

    /**
     * Waits for [NUM_FRAMES_TO_WAIT_FOR] new capture results while pumping the compose test clock.
     * The v2 compose rule runs effects on a StandardTestDispatcher, so surface-session coroutines
     * (e.g. the replacement SurfaceView session after a move on API < 29) only make progress while
     * the test waits through the rule.
     */
    private fun PreviewTestScope.ensureCameraIsStreaming(timeout: Duration = 5.seconds) {
        val targetFrameCount = frameCount.get() + NUM_FRAMES_TO_WAIT_FOR
        composeTest.waitUntil(timeoutMillis = timeout.inWholeMilliseconds) {
            frameCount.get() >= targetFrameCount
        }
    }

    private data class PreviewTestScope(
        val surfaceRequests: StateFlow<SurfaceRequest?>,
        val setSurfaceRequest: (SurfaceRequest?) -> Unit,
        val resetPreviewSurfaceProvider: suspend () -> Unit,
        val startCamera: suspend () -> Camera,
        val startCameraWithExtension: suspend () -> Camera,
        val stopCamera: suspend () -> Unit,
        val pauseLifecycle: suspend () -> Unit,
        val resumeLifecycle: suspend () -> Unit,
        override val coroutineContext: CoroutineContext,
        val frameCount: AtomicLong,
        val currentStreamState: AtomicInteger = AtomicInteger(Preview.STREAM_STATE_IDLE),
    ) : CoroutineScope
}

private fun ImplementationMode.swapMode(): ImplementationMode {
    return when (this) {
        ImplementationMode.EXTERNAL -> ImplementationMode.EMBEDDED
        ImplementationMode.EMBEDDED -> ImplementationMode.EXTERNAL
    }
}

private fun View.containsViewOfType(type: Class<out View>): Boolean =
    type.isInstance(this) ||
        (this is ViewGroup && (0 until childCount).any { getChildAt(it).containsViewOfType(type) })

private fun SemanticsMatcher.Companion.hasChild() =
    SemanticsMatcher("Has child") { node -> node.children.isNotEmpty() }

private suspend fun SurfaceRequest.awaitCancellation(): Unit = suspendCancellableCoroutine { cont ->
    addRequestCancellationListener(Runnable::run) { cont.resume(Unit) }
}
