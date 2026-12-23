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
package androidx.camera.view

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.ColorDrawable
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Size
import android.view.Display
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.Surface
import android.view.SurfaceView
import android.view.TextureView
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import androidx.camera.core.Camera
import androidx.camera.core.CameraEffect
import androidx.camera.core.CameraInfo
import androidx.camera.core.CameraSelector
import androidx.camera.core.CameraXConfig
import androidx.camera.core.DynamicRange
import androidx.camera.core.MeteringPoint
import androidx.camera.core.MeteringPointFactory
import androidx.camera.core.Preview
import androidx.camera.core.SurfaceRequest
import androidx.camera.core.UseCaseGroup
import androidx.camera.core.ViewPort
import androidx.camera.core.impl.CameraInfoInternal
import androidx.camera.core.impl.utils.TransformUtils
import androidx.camera.core.impl.utils.futures.Futures
import androidx.camera.core.processing.DefaultSurfaceProcessor
import androidx.camera.core.processing.SurfaceProcessorInternal
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.testing.fakes.FakeCamera
import androidx.camera.testing.fakes.FakeCameraInfoInternal
import androidx.camera.testing.impl.CameraUtil
import androidx.camera.testing.impl.CameraUtil.PreTestCameraIdList
import androidx.camera.testing.impl.CoreAppTestUtil
import androidx.camera.testing.impl.ParameterizedTestConfigUtil
import androidx.camera.testing.impl.RequireForegroundRule
import androidx.camera.testing.impl.fakes.FakeActivity
import androidx.camera.testing.impl.fakes.FakeLifecycleOwner
import androidx.camera.testing.impl.fakes.FakeSurfaceEffect
import androidx.camera.view.PreviewView.ImplementationMode
import androidx.camera.view.internal.compat.quirk.DeviceQuirks
import androidx.camera.view.internal.compat.quirk.SurfaceViewNotCroppedByParentQuirk
import androidx.camera.view.internal.compat.quirk.SurfaceViewStretchedQuirk
import androidx.camera.view.test.R
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.filters.LargeTest
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiSelector
import com.google.common.truth.Truth
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import com.google.common.util.concurrent.ListenableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import org.junit.After
import org.junit.Assume
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/** Instrumented tests for [PreviewView]. */
@LargeTest
@RunWith(Parameterized::class)
class PreviewViewDeviceTest(private val implName: String, private val cameraConfig: CameraXConfig) {

    @get:Rule(order = 0)
    val postTestCameraAvailability =
        CameraUtil.PostTestCameraAvailability(
            listOf(CameraSelector.LENS_FACING_BACK, CameraSelector.LENS_FACING_FRONT)
        )

    @get:Rule(order = 1) val requireForegroundRule = RequireForegroundRule()

    @get:Rule(order = 2)
    val useCamera =
        CameraUtil.grantCameraPermissionAndPreTestAndPostTest(
            CameraUtil.PreTestCamera(),
            PreTestCameraIdList(cameraConfig),
            /* postTestCameraAvailability= */ null,
        )

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private var activityScenario: ActivityScenario<FakeActivity>? = null
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private var cameraProvider: ProcessCameraProvider? = null
    private val surfaceRequestList: MutableList<SurfaceRequest> = ArrayList()
    private var mMeteringPointFactory: MeteringPointFactory? = null
    private val uiDevice = UiDevice.getInstance(instrumentation)

    @Before
    fun setUp() {
        ProcessCameraProvider.configureInstance(cameraConfig)
        cameraProvider = ProcessCameraProvider.getInstance(context)[10000, TimeUnit.MILLISECONDS]

        requireForegroundRule.deferCleanup {
            for (surfaceRequest in surfaceRequestList) {
                surfaceRequest.willNotProvideSurface()
                // Ensure all successful requests have their returned future finish.
                surfaceRequest.deferrableSurface.close()
            }
            if (cameraProvider != null) {
                cameraProvider!!.shutdownAsync()[10000, TimeUnit.MILLISECONDS]
            }
        }

        activityScenario = ActivityScenario.launch(FakeActivity::class.java)
    }

    @After
    fun tearDown() {
        try {
            instrumentation.runOnMainSync { cameraProvider?.unbindAll() }
        } finally {
            activityScenario?.close()
            activityScenario = null
        }
    }

    @Test
    fun previewViewSetScaleType_controllerRebinds() {
        // Arrange.
        val countDownLatch = CountDownLatch(1)
        val fitTypeSemaphore = Semaphore(0)
        val fakeController: CameraController =
            object : CameraController(context) {
                override fun attachPreviewSurface(
                    surfaceProvider: Preview.SurfaceProvider,
                    viewPort: ViewPort,
                ) {
                    if (viewPort.scaleType == ViewPort.FIT) {
                        fitTypeSemaphore.release()
                    }
                }

                override fun startCamera(): Camera? {
                    return null
                }
            }
        val previewViewAtomicReference = AtomicReference<PreviewView>()
        instrumentation.runOnMainSync {
            val previewView = PreviewView(context)
            previewViewAtomicReference.set(previewView)
            previewView.implementationMode = ImplementationMode.COMPATIBLE
            notifyLatchWhenLayoutReady(previewView, countDownLatch)
            setContentView(previewView)
        }
        // Wait for layout ready
        Truth.assertThat(countDownLatch.await(TIMEOUT_SECONDS.toLong(), TimeUnit.SECONDS)).isTrue()

        // Act: set controller then change the scale type.
        instrumentation.runOnMainSync {
            previewViewAtomicReference.get().controller = fakeController
            previewViewAtomicReference.get().scaleType = PreviewView.ScaleType.FIT_CENTER
        }

        // Assert: cameraController receives a fit type ViewPort.
        Truth.assertThat(fitTypeSemaphore.tryAcquire(TIMEOUT_SECONDS.toLong(), TimeUnit.SECONDS))
            .isTrue()
    }

    @Test
    fun receiveSurfaceRequest_transformIsValid() {
        // Arrange: set up PreviewView.
        val previewView = AtomicReference<PreviewView>()
        val countDownLatch = CountDownLatch(1)
        instrumentation.runOnMainSync {
            previewView.set(PreviewView(context))
            setContentView(previewView.get())
            // Feed the PreviewView with a fake SurfaceRequest
            val cameraInfo = createCameraInfo(CameraInfo.IMPLEMENTATION_TYPE_CAMERA2)
            previewView.get().surfaceProvider.onSurfaceRequested(createSurfaceRequest(cameraInfo))
            notifyLatchWhenLayoutReady(previewView.get(), countDownLatch)
        }
        updateCropRectAndWaitForIdle(DEFAULT_CROP_RECT)

        // Assert: OutputTransform is not null.
        Truth.assertThat(countDownLatch.await(TIMEOUT_SECONDS.toLong(), TimeUnit.SECONDS)).isTrue()
        instrumentation.runOnMainSync {
            Truth.assertThat(previewView.get().outputTransform).isNotNull()
            Truth.assertThat(previewView.get().sensorToViewTransform).isNotNull()
        }
    }

    @Test
    fun noSurfaceRequest_transformIsInvalid() {
        // Arrange: set up PreviewView.
        val previewView = AtomicReference<PreviewView>()
        val countDownLatch = CountDownLatch(1)
        instrumentation.runOnMainSync {
            previewView.set(PreviewView(context))
            setContentView(previewView.get())
            notifyLatchWhenLayoutReady(previewView.get(), countDownLatch)
        }

        // Assert: OutputTransform is null.
        Truth.assertThat(countDownLatch.await(TIMEOUT_SECONDS.toLong(), TimeUnit.SECONDS)).isTrue()
        instrumentation.runOnMainSync {
            Truth.assertThat(previewView.get().outputTransform).isNull()
            Truth.assertThat(previewView.get().sensorToViewTransform).isNull()
        }
    }

    @Test
    fun previewViewPinched_pinchToZoomInvokedOnController() {
        // TODO(b/169058735): investigate and enable on Cuttlefish.
        Assume.assumeFalse(
            "Skip Cuttlefish until further investigation.",
            Build.MODEL.contains("Cuttlefish"),
        )
        val cameraSelector = CameraUtil.assumeFirstAvailableCameraSelector()

        // Arrange.
        val countDownLatch = CountDownLatch(1)
        val semaphore = Semaphore(0)
        var previewViewHashCode = ""
        val fakeController: CameraController =
            object : CameraController(context) {
                public override fun onPinchToZoom(pinchToZoomScale: Float) {
                    semaphore.release()
                }

                public override fun startCamera(): Camera? {
                    return null
                }
            }
        instrumentation.runOnMainSync {
            fakeController.cameraSelector = cameraSelector

            val previewView = PreviewView(context)
            previewViewHashCode = previewView.hashCode().toString()
            previewView.contentDescription = previewViewHashCode
            previewView.controller = fakeController
            previewView.implementationMode = ImplementationMode.COMPATIBLE
            notifyLatchWhenLayoutReady(previewView, countDownLatch)
            setContentView(previewView)
        }
        // Wait for layout ready
        Truth.assertThat(countDownLatch.await(TIMEOUT_SECONDS.toLong(), TimeUnit.SECONDS)).isTrue()
        uiDevice.waitForIdle()

        // Act: pinch-in 80% in 100 steps.
        uiDevice.findObject(UiSelector().descriptionContains(previewViewHashCode)).pinchIn(80, 100)

        // Assert: pinch-to-zoom is called.
        Truth.assertThat(semaphore.tryAcquire(TIMEOUT_SECONDS.toLong(), TimeUnit.SECONDS)).isTrue()
    }

    @Test
    fun previewViewClicked_tapToFocusInvokedOnController() {
        // Arrange.
        val countDownLatch = CountDownLatch(1)
        val semaphore = Semaphore(0)
        val fakeController: CameraController =
            object : CameraController(context) {
                public override fun onTapToFocus(
                    meteringPointFactory: MeteringPointFactory,
                    x: Float,
                    y: Float,
                ) {
                    semaphore.release()
                }

                public override fun startCamera(): Camera? {
                    return null
                }
            }

        var clickEventHelper: ClickEventHelper? = null

        instrumentation.runOnMainSync {
            val previewView = PreviewView(context)
            // Specifies the content description and uses it to find the view to click
            previewView.contentDescription = previewView.hashCode().toString()
            clickEventHelper = ClickEventHelper(previewView)
            previewView.setOnTouchListener(clickEventHelper)
            previewView.controller = fakeController
            notifyLatchWhenLayoutReady(previewView, countDownLatch)
            setContentView(previewView)
        }
        // Wait for layout ready
        Truth.assertThat(countDownLatch.await(TIMEOUT_SECONDS.toLong(), TimeUnit.SECONDS)).isTrue()
        uiDevice.waitForIdle()

        // Act: click on PreviewView
        clickEventHelper!!.performSingleClick(uiDevice, 3)

        // Assert: tap-to-focus is invoked.
        Truth.assertThat(semaphore.tryAcquire(TIMEOUT_SECONDS.toLong(), TimeUnit.SECONDS)).isTrue()
    }

    @Test
    fun clickEventHelper_retriesLongPressOffMainThreadAndTriggersTapToFocus() {
        // Arrange.
        val layoutReadyLatch = CountDownLatch(1)
        val tapToFocusCount = AtomicInteger(0)
        val fakeController: CameraController =
            object : CameraController(context) {
                public override fun onTapToFocus(
                    meteringPointFactory: MeteringPointFactory,
                    x: Float,
                    y: Float,
                ) {
                    tapToFocusCount.incrementAndGet()
                }

                public override fun startCamera(): Camera? {
                    return null
                }
            }

        lateinit var previewView: PreviewView
        val longPressTimeout = ViewConfiguration.getLongPressTimeout().toLong()
        val attemptCount = AtomicInteger(0)
        // Each entry is (endActionOrNull, durationMs, clickActionReturnValue):
        // 1-2: long press (> and == longPressTimeout) -> retry
        // 3: ACTION_CANCEL -> retry
        // 4: failed injection (no touch delivered, returns false) -> retry immediately
        // 5: valid short click returning false (simulates UiObject.click() a11y ack timeout) ->
        //    must stop without issuing an extra retry (retryCount = 5 allows up to 6 attempts)
        val clickSteps =
            listOf(
                Triple(MotionEvent.ACTION_UP, longPressTimeout + 500L, true),
                Triple(MotionEvent.ACTION_UP, longPressTimeout, true),
                Triple(MotionEvent.ACTION_CANCEL, 10L, true),
                Triple(null, 0L, false),
                Triple(MotionEvent.ACTION_UP, 10L, false),
            )
        lateinit var clickEventHelper: ClickEventHelper

        instrumentation.runOnMainSync {
            previewView = PreviewView(context)
            clickEventHelper =
                ClickEventHelper(previewView) { _ ->
                    val index = attemptCount.getAndIncrement()
                    assertWithMessage(
                            "Click action attempt ${index + 1} must not run on the main thread."
                        )
                        .that(Looper.myLooper())
                        .isNotEqualTo(Looper.getMainLooper())
                    val (endAction, durationMs, clickAcknowledged) = clickSteps[index]
                    if (endAction != null) {
                        instrumentation.runOnMainSync {
                            val downTime = 1_000L
                            val centerX = previewView.width / 2f
                            val centerY = previewView.height / 2f
                            val downEvent =
                                MotionEvent.obtain(
                                    downTime,
                                    downTime,
                                    MotionEvent.ACTION_DOWN,
                                    centerX,
                                    centerY,
                                    0,
                                )
                            val endEvent =
                                MotionEvent.obtain(
                                    downTime,
                                    downTime + durationMs,
                                    endAction,
                                    centerX,
                                    centerY,
                                    0,
                                )
                            try {
                                previewView.dispatchTouchEvent(downEvent)
                                previewView.dispatchTouchEvent(endEvent)
                            } finally {
                                downEvent.recycle()
                                endEvent.recycle()
                            }
                        }
                    }
                    clickAcknowledged
                }
            previewView.setOnTouchListener(clickEventHelper)
            previewView.controller = fakeController
            notifyLatchWhenLayoutReady(previewView, layoutReadyLatch)
            setContentView(previewView)
        }
        assertThat(layoutReadyLatch.await(TIMEOUT_SECONDS.toLong(), TimeUnit.SECONDS)).isTrue()

        // Act: allow 6 attempts total so a spurious retry after step 5 would be caught.
        clickEventHelper.performSingleClick(uiDevice, retryCount = 5)

        // Assert.
        assertThat(attemptCount.get()).isEqualTo(clickSteps.size)
        assertThat(tapToFocusCount.get()).isEqualTo(1)
    }

    /**
     * A helper to perform single click
     *
     * Some devices might have incorrect [MotionEvent#getEventTime()] and
     * [MotionEvent#getDownTime()] info when issuing click event via UiDevice in the first time. The
     * system time only occupies around 100ms but the event time difference is around 1000ms and
     * then the click event is incorrectly recognized as long-click. The issue is caused by RPC
     * operation handling timing issue. The issue causes [PreviewView] to ignore the click operation
     * and then onTapToFocus event can't be received. The issue might be recovered in the new
     * UiDevice click actions.
     *
     * This helper performs clicks on the calling (non-main) thread and monitors motion events on
     * the main thread without blocking, retrying off the main thread if a long click or
     * cancellation is detected.
     */
    private class ClickEventHelper(
        private val targetView: View,
        private val clickAction: (UiDevice) -> Boolean = { device ->
            device
                .findObject(UiSelector().descriptionContains(targetView.hashCode().toString()))
                .click()
        },
    ) : View.OnTouchListener {
        private companion object {
            val ATTEMPT_TIMEOUT_MS = TimeUnit.SECONDS.toMillis(5)
        }

        private enum class TouchOutcome {
            SHORT_CLICK,
            LONG_PRESS,
            CANCELLED,
        }

        private class Attempt {
            val latch = CountDownLatch(1)
            @Volatile var outcome: TouchOutcome? = null

            fun complete(result: TouchOutcome) {
                outcome = result
                latch.countDown()
            }
        }

        private val isPerformingClick = AtomicBoolean(false)
        private val currentAttempt = AtomicReference<Attempt?>(null)

        override fun onTouch(view: View, event: MotionEvent): Boolean {
            if (view != targetView) {
                return false
            }

            val outcome =
                when {
                    event.action == MotionEvent.ACTION_UP && event.pointerCount == 1 -> {
                        // Match PreviewView.onTouchEvent, which treats
                        // eventTime - downTime >= getLongPressTimeout() as a long press.
                        val isLongPress =
                            event.eventTime - event.downTime >=
                                ViewConfiguration.getLongPressTimeout()
                        if (isLongPress) TouchOutcome.LONG_PRESS else TouchOutcome.SHORT_CLICK
                    }
                    event.action == MotionEvent.ACTION_CANCEL -> TouchOutcome.CANCELLED
                    else -> null
                }

            if (outcome != null) {
                // Complete the active attempt non-blockingly so retries execute on the
                // instrumentation thread; invoking UiDevice.click() on the main thread deadlocks
                // InputDispatcher.
                currentAttempt.getAndSet(null)?.complete(outcome)
            }

            return false
        }

        /**
         * Performs a single click action on the calling (non-main) thread and retries up to
         * [retryCount] times when an incorrect long click, cancellation, or undelivered click is
         * detected.
         *
         * New single click request will be ignored if the previous request is still performing.
         */
        fun performSingleClick(uiDevice: UiDevice, retryCount: Int = 0) {
            check(Looper.myLooper() != Looper.getMainLooper()) {
                "performSingleClick must not be called on the main thread."
            }
            if (!isPerformingClick.compareAndSet(false, true)) {
                return
            }
            try {
                val maxAttempts = 1 + retryCount.coerceAtLeast(0)
                repeat(maxAttempts) {
                    val attempt = Attempt()
                    currentAttempt.set(attempt)
                    val clickAcknowledged = clickAction(uiDevice)
                    val received =
                        if (clickAcknowledged) {
                            attempt.latch.await(ATTEMPT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
                        } else {
                            // UiObject.click() uses clickAndSync(), which returns false when
                            // tapping PreviewView emits no accessibility event even though
                            // ACTION_UP was already delivered synchronously. Check whether
                            // onTouch() already recorded an outcome without waiting
                            // ATTEMPT_TIMEOUT_MS on a genuine injection failure.
                            attempt.latch.await(0, TimeUnit.MILLISECONDS)
                        }
                    currentAttempt.compareAndSet(attempt, null)
                    if (received && attempt.outcome == TouchOutcome.SHORT_CLICK) {
                        return
                    }
                }
            } finally {
                currentAttempt.set(null)
                isPerformingClick.set(false)
            }
        }
    }

    @Test
    fun previewView_onClickListenerWorks() {
        // Arrange.
        val semaphore = Semaphore(0)
        val countDownLatch = CountDownLatch(1)
        var previewViewHashCode = ""
        instrumentation.runOnMainSync {
            val previewView = PreviewView(context)
            previewViewHashCode = previewView.hashCode().toString()
            previewView.contentDescription = previewViewHashCode
            previewView.setOnClickListener { semaphore.release() }
            notifyLatchWhenLayoutReady(previewView, countDownLatch)
            setContentView(previewView)
        }
        // Wait for layout ready
        Truth.assertThat(countDownLatch.await(TIMEOUT_SECONDS.toLong(), TimeUnit.SECONDS)).isTrue()
        uiDevice.waitForIdle()

        // Act: click on PreviewView.
        uiDevice.findObject(UiSelector().descriptionContains(previewViewHashCode)).click()

        // Assert: view is clicked.
        Truth.assertThat(semaphore.tryAcquire(TIMEOUT_SECONDS.toLong(), TimeUnit.SECONDS)).isTrue()
    }

    @Test
    fun clearCameraController_controllerIsNull() = instrumentation.runOnMainSync {
        // Arrange.
        val previewView = PreviewView(context)
        setContentView(previewView)
        val cameraController: CameraController = LifecycleCameraController(context)
        previewView.controller = cameraController
        Truth.assertThat(previewView.controller).isEqualTo(cameraController)

        // Act and Assert.
        previewView.controller = null

        // Assert
        Truth.assertThat(previewView.controller).isNull()
    }

    @Test
    fun setNewCameraController_oldControllerIsCleared() {
        instrumentation.runOnMainSync {
            // Arrange.
            val previewView = PreviewView(context)
            setContentView(previewView)
            val previewClearSemaphore = Semaphore(0)
            val oldController: CameraController =
                object : CameraController(context) {
                    public override fun startCamera(): Camera? {
                        return null
                    }

                    public override fun clearPreviewSurface() {
                        previewClearSemaphore.release()
                    }
                }
            previewView.controller = oldController
            Truth.assertThat(previewView.controller).isEqualTo(oldController)
            val newController: CameraController = LifecycleCameraController(context)

            // Act and Assert.
            previewView.controller = newController

            // Assert
            Truth.assertThat(previewView.controller).isEqualTo(newController)
            Truth.assertThat(
                    previewClearSemaphore.tryAcquire(TIMEOUT_SECONDS.toLong(), TimeUnit.SECONDS)
                )
                .isTrue()
        }
    }

    @Test
    fun usesTextureView_whenLegacyDevice() {
        instrumentation.runOnMainSync {
            val cameraInfo = createCameraInfo(CameraInfo.IMPLEMENTATION_TYPE_CAMERA2_LEGACY)
            val previewView = PreviewView(context)
            setContentView(previewView)
            previewView.implementationMode = ImplementationMode.PERFORMANCE
            val surfaceProvider = previewView.surfaceProvider
            surfaceProvider.onSurfaceRequested(createSurfaceRequest(cameraInfo))
            Truth.assertThat(previewView.mImplementation)
                .isInstanceOf(TextureViewImplementation::class.java)
        }
    }

    @Test
    fun usesTextureView_whenAPILevelNotNewerThanN() {
        instrumentation.runOnMainSync {
            Assume.assumeTrue(Build.VERSION.SDK_INT <= 24)
            val cameraInfo = createCameraInfo(CameraInfo.IMPLEMENTATION_TYPE_CAMERA2)
            val previewView = PreviewView(context)
            setContentView(previewView)
            previewView.implementationMode = ImplementationMode.PERFORMANCE
            val surfaceProvider = previewView.surfaceProvider
            surfaceProvider.onSurfaceRequested(createSurfaceRequest(cameraInfo))
            Truth.assertThat(previewView.mImplementation)
                .isInstanceOf(TextureViewImplementation::class.java)
        }
    }

    @Test
    fun usesSurfaceView_whenNonLegacyDevice_andAPILevelNewerThanN() {
        instrumentation.runOnMainSync {
            Assume.assumeTrue(Build.VERSION.SDK_INT > 24)
            Assume.assumeFalse(hasSurfaceViewQuirk())
            val cameraInfo = createCameraInfo(CameraInfo.IMPLEMENTATION_TYPE_CAMERA2)
            val previewView = PreviewView(context)
            setContentView(previewView)
            previewView.implementationMode = ImplementationMode.PERFORMANCE
            val surfaceProvider = previewView.surfaceProvider
            surfaceProvider.onSurfaceRequested(createSurfaceRequest(cameraInfo))
            Truth.assertThat(previewView.mImplementation)
                .isInstanceOf(SurfaceViewImplementation::class.java)
        }
    }

    @Test
    fun usesTextureView_whenNonLegacyDevice_andImplModeIsTextureView() {
        instrumentation.runOnMainSync {
            val cameraInfo = createCameraInfo(CameraInfo.IMPLEMENTATION_TYPE_CAMERA2)
            val previewView = PreviewView(context)
            setContentView(previewView)
            previewView.implementationMode = ImplementationMode.COMPATIBLE
            val surfaceProvider = previewView.surfaceProvider
            surfaceProvider.onSurfaceRequested(createSurfaceRequest(cameraInfo))
            Truth.assertThat(previewView.mImplementation)
                .isInstanceOf(TextureViewImplementation::class.java)
        }
    }

    @Test
    fun reuseImpl_whenImplModeIsSurfaceView_andSurfaceRequestCompatibleWithSurfaceView() {
        instrumentation.runOnMainSync {
            // Arrange.
            Assume.assumeTrue(Build.VERSION.SDK_INT > 24)
            Assume.assumeFalse(hasSurfaceViewQuirk())
            val cameraInfo = createCameraInfo(CameraInfo.IMPLEMENTATION_TYPE_CAMERA2)
            val previewView = PreviewView(context)
            setContentView(previewView)

            // Act.
            previewView.implementationMode = ImplementationMode.PERFORMANCE
            val surfaceProvider = previewView.surfaceProvider
            surfaceProvider.onSurfaceRequested(createSurfaceRequest(cameraInfo))
            val previousImplementation = previewView.mImplementation
            assertThat(previousImplementation).isInstanceOf(SurfaceViewImplementation::class.java)
            surfaceProvider.onSurfaceRequested(createSurfaceRequest(cameraInfo))

            // Assert.
            val newImplementation = previewView.mImplementation
            assertThat(newImplementation).isEqualTo(previousImplementation)
        }
    }

    @Test
    fun notReuseImpl_whenImplIsTextureView() {
        instrumentation.runOnMainSync {
            // Arrange.
            val cameraInfo = createCameraInfo(CameraInfo.IMPLEMENTATION_TYPE_CAMERA2)
            val previewView = PreviewView(context)
            setContentView(previewView)

            // Act.
            previewView.implementationMode = ImplementationMode.COMPATIBLE
            val surfaceProvider = previewView.surfaceProvider
            surfaceProvider.onSurfaceRequested(createSurfaceRequest(cameraInfo))
            val previousImplementation = previewView.mImplementation
            assertThat(previousImplementation).isInstanceOf(TextureViewImplementation::class.java)
            surfaceProvider.onSurfaceRequested(createSurfaceRequest(cameraInfo))

            // Assert.
            val newImplementation = previewView.mImplementation
            assertThat(newImplementation).isNotEqualTo(previousImplementation)
        }
    }

    @Test
    fun canCreateValidMeteringPoint() {
        val cameraInfo =
            createCameraInfo(
                90,
                CameraInfo.IMPLEMENTATION_TYPE_CAMERA2,
                CameraSelector.LENS_FACING_BACK,
            )
        val countDownLatch = CountDownLatch(1)
        lateinit var previewView: PreviewView
        instrumentation.runOnMainSync {
            previewView = PreviewView(context)
            notifyLatchWhenLayoutReady(previewView, countDownLatch)
            setContentView(previewView)
            val surfaceProvider = previewView.surfaceProvider
            surfaceProvider.onSurfaceRequested(createSurfaceRequest(cameraInfo))
        }
        // Wait for layout ready
        Truth.assertThat(countDownLatch.await(TIMEOUT_SECONDS.toLong(), TimeUnit.SECONDS)).isTrue()
        updateCropRectAndWaitForIdle(DEFAULT_CROP_RECT)
        instrumentation.runOnMainSync {
            val factory = previewView.meteringPointFactory
            val point = factory.createPoint(100f, 100f)
            assertPointIsValid(point)
        }
    }

    private fun assertPointIsValid(point: MeteringPoint) {
        Truth.assertThat(point.x in 0f..1.0f).isTrue()
        Truth.assertThat(point.y in 0f..1.0f).isTrue()
    }

    @Test
    fun meteringPointFactoryAutoAdjusted_whenViewSizeChange() {
        val cameraInfo =
            createCameraInfo(
                90,
                CameraInfo.IMPLEMENTATION_TYPE_CAMERA2,
                CameraSelector.LENS_FACING_BACK,
            )
        lateinit var previewView: PreviewView
        instrumentation.runOnMainSync {
            previewView = PreviewView(context)
            mMeteringPointFactory = previewView.meteringPointFactory
            setContentView(previewView)
            val surfaceProvider = previewView.surfaceProvider
            surfaceProvider.onSurfaceRequested(createSurfaceRequest(cameraInfo))
        }
        updateCropRectAndWaitForIdle(DEFAULT_CROP_RECT)
        changeViewSize(previewView, 1000, 1000)
        val point1 = mMeteringPointFactory!!.createPoint(100f, 100f)
        changeViewSize(previewView, 500, 400)
        val point2 = mMeteringPointFactory!!.createPoint(100f, 100f)
        assertPointIsValid(point1)
        assertPointIsValid(point2)
        // These points should be different because the layout is changed.
        assertPointsAreDifferent(point1, point2)
    }

    private fun changeViewSize(previewView: PreviewView?, newWidth: Int, newHeight: Int) {
        val latchToWaitForLayoutChange = CountDownLatch(1)
        instrumentation.runOnMainSync {
            previewView!!.addOnLayoutChangeListener(
                object : View.OnLayoutChangeListener {
                    override fun onLayoutChange(
                        v: View,
                        left: Int,
                        top: Int,
                        right: Int,
                        bottom: Int,
                        oldLeft: Int,
                        oldTop: Int,
                        oldRight: Int,
                        oldBottom: Int,
                    ) {
                        if (previewView.width == newWidth && previewView.height == newHeight) {
                            latchToWaitForLayoutChange.countDown()
                            previewView.removeOnLayoutChangeListener(this)
                        }
                    }
                }
            )
            previewView.layoutParams = FrameLayout.LayoutParams(newWidth, newHeight)
        }

        // Wait until the new layout is changed.
        Truth.assertThat(
                latchToWaitForLayoutChange.await(TIMEOUT_SECONDS.toLong(), TimeUnit.SECONDS)
            )
            .isTrue()
    }

    @Test
    fun meteringPointFactoryAutoAdjusted_whenScaleTypeChanged() {
        val cameraInfo =
            createCameraInfo(
                90,
                CameraInfo.IMPLEMENTATION_TYPE_CAMERA2,
                CameraSelector.LENS_FACING_BACK,
            )
        lateinit var previewView: PreviewView
        instrumentation.runOnMainSync {
            previewView = PreviewView(context)
            mMeteringPointFactory = previewView.meteringPointFactory
            setContentView(previewView)
            val surfaceProvider = previewView.surfaceProvider
            surfaceProvider.onSurfaceRequested(createSurfaceRequest(cameraInfo))
        }
        updateCropRectAndWaitForIdle(DEFAULT_CROP_RECT)

        // Surface resolution is 640x480 , set a different size for PreviewView.
        changeViewSize(previewView, 800, 700)
        instrumentation.runOnMainSync { previewView.scaleType = PreviewView.ScaleType.FILL_CENTER }
        val point1 = mMeteringPointFactory!!.createPoint(100f, 100f)
        instrumentation.runOnMainSync { previewView.scaleType = PreviewView.ScaleType.FIT_START }
        val point2 = mMeteringPointFactory!!.createPoint(100f, 100f)
        assertPointIsValid(point1)
        assertPointIsValid(point2)
        // These points should be different
        assertPointsAreDifferent(point1, point2)
    }

    @Test
    fun meteringPointFactoryAutoAdjusted_whenTransformationInfoChanged() {
        val cameraInfo1 =
            createCameraInfo(
                90,
                CameraInfo.IMPLEMENTATION_TYPE_CAMERA2,
                CameraSelector.LENS_FACING_BACK,
            )
        val cameraInfo2 =
            createCameraInfo(
                270,
                CameraInfo.IMPLEMENTATION_TYPE_CAMERA2,
                CameraSelector.LENS_FACING_FRONT,
            )

        lateinit var previewView: PreviewView
        instrumentation.runOnMainSync {
            previewView = PreviewView(context)
            mMeteringPointFactory = previewView.meteringPointFactory
            setContentView(previewView)
            val surfaceProvider = previewView.surfaceProvider
            surfaceProvider.onSurfaceRequested(createSurfaceRequest(cameraInfo1))
        }
        changeViewSize(previewView, 1000, 1000)
        updateCropRectAndWaitForIdle(DEFAULT_CROP_RECT)

        // get a MeteringPoint from a non-center point.
        val point1 = mMeteringPointFactory!!.createPoint(100f, 120f)
        instrumentation.runOnMainSync {
            setContentView(previewView)
            val surfaceProvider = previewView.surfaceProvider
            surfaceProvider.onSurfaceRequested(createSurfaceRequest(cameraInfo2))
        }
        updateCropRectAndWaitForIdle(SMALLER_CROP_RECT)
        val point2 = mMeteringPointFactory!!.createPoint(100f, 120f)
        assertPointIsValid(point1)
        assertPointIsValid(point2)
        // These points should be different
        assertPointsAreDifferent(point1, point2)
    }

    private fun assertPointsAreDifferent(point1: MeteringPoint, point2: MeteringPoint) {
        Truth.assertThat(point1.x != point2.x || point1.y != point2.y).isTrue()
    }

    private fun notifyLatchWhenLayoutReady(
        previewView: PreviewView,
        countDownLatch: CountDownLatch,
    ) {
        previewView.addOnLayoutChangeListener(
            object : View.OnLayoutChangeListener {
                override fun onLayoutChange(
                    v: View,
                    left: Int,
                    top: Int,
                    right: Int,
                    bottom: Int,
                    oldLeft: Int,
                    oldTop: Int,
                    oldRight: Int,
                    oldBottom: Int,
                ) {
                    if (v.width > 0 && v.height > 0) {
                        countDownLatch.countDown()
                        previewView.removeOnLayoutChangeListener(this)
                    }
                }
            }
        )
    }

    @Test
    fun meteringPointInvalid_whenPreviewViewWidthOrHeightIs0() {
        instrumentation.runOnMainSync {
            val cameraInfo =
                createCameraInfo(
                    90,
                    CameraInfo.IMPLEMENTATION_TYPE_CAMERA2,
                    CameraSelector.LENS_FACING_BACK,
                )
            val previewView = PreviewView(context)
            val surfaceProvider = previewView.surfaceProvider
            surfaceProvider.onSurfaceRequested(createSurfaceRequest(cameraInfo))
            val factory = previewView.meteringPointFactory

            // Width and height is 0,  but surface is requested,
            // verifying the factory only creates invalid points.
            val point = factory.createPoint(100f, 100f)
            assertPointIsInvalid(point)
        }
    }

    private fun assertPointIsInvalid(point: MeteringPoint) {
        Truth.assertThat(point.x < 0f || point.x > 1.0f).isTrue()
        Truth.assertThat(point.y < 0f || point.y > 1.0f).isTrue()
    }

    @Test
    fun meteringPointInvalid_beforeCreatingSurfaceProvider() {
        instrumentation.runOnMainSync {
            val previewView = PreviewView(context)
            // make PreviewView.getWidth() getHeight not 0.
            setContentView(previewView)
            val factory = previewView.meteringPointFactory

            // verifying the factory only creates invalid points.
            val point = factory.createPoint(100f, 100f)
            assertPointIsInvalid(point)
        }
    }

    @Test
    fun getsImplementationMode() {
        instrumentation.runOnMainSync {
            val previewView = PreviewView(context)
            previewView.implementationMode = ImplementationMode.PERFORMANCE
            Truth.assertThat(previewView.implementationMode)
                .isEqualTo(ImplementationMode.PERFORMANCE)
        }
    }

    @Test
    fun getsScaleTypeProgrammatically() {
        instrumentation.runOnMainSync {
            val previewView = PreviewView(context)
            previewView.scaleType = PreviewView.ScaleType.FIT_END
            Truth.assertThat(previewView.scaleType).isEqualTo(PreviewView.ScaleType.FIT_END)
        }
    }

    @Test
    fun getsScaleTypeFromXMLLayout() {
        instrumentation.runOnMainSync {
            val previewView =
                LayoutInflater.from(context).inflate(R.layout.preview_view_scale_type_fit_end, null)
                    as PreviewView
            Truth.assertThat(previewView.scaleType).isEqualTo(PreviewView.ScaleType.FIT_END)
        }
    }

    @Test
    fun defaultImplementationMode_isPerformance() {
        instrumentation.runOnMainSync {
            val previewView = PreviewView(context)
            Truth.assertThat(previewView.implementationMode)
                .isEqualTo(ImplementationMode.PERFORMANCE)
        }
    }

    @Test
    fun getsImplementationModeFromXmlLayout() {
        instrumentation.runOnMainSync {
            val previewView =
                LayoutInflater.from(context)
                    .inflate(R.layout.preview_view_implementation_mode_compatible, null)
                    as PreviewView
            Truth.assertThat(previewView.implementationMode)
                .isEqualTo(ImplementationMode.COMPATIBLE)
        }
    }

    @Test
    fun redrawsPreview_whenScaleTypeChanges() {
        instrumentation.runOnMainSync {
            val previewView = PreviewView(context)
            val implementation =
                TestPreviewViewImplementation(previewView, previewView.mPreviewTransform)
            previewView.mImplementation = implementation
            previewView.scaleType = PreviewView.ScaleType.FILL_START
            Truth.assertThat(implementation.redrawPreviewCount).isAtLeast(1)
        }
    }

    @Test
    fun redrawsPreview_whenLayoutResized() {
        val previewView = AtomicReference<PreviewView>()
        val container = AtomicReference<FrameLayout>()
        val implementation = AtomicReference<TestPreviewViewImplementation>()
        activityScenario!!.onActivity {
            previewView.set(PreviewView(context))
            implementation.set(
                TestPreviewViewImplementation(
                    previewView.get(),
                    previewView.get().mPreviewTransform,
                )
            )
            previewView.get().mImplementation = implementation.get()
            container.set(FrameLayout(context))
            container.get().addView(previewView.get())
            setContentView(container.get())

            // Resize container in order to trigger PreviewView's onLayoutChanged listener.
            val params = container.get().layoutParams as FrameLayout.LayoutParams
            params.width = params.width / 2
            container.get().requestLayout()
        }
        Truth.assertThat(implementation.get().redrawPreviewLatch.await(1000, TimeUnit.MILLISECONDS))
            .isTrue()
        Truth.assertThat(implementation.get().redrawPreviewCount).isAtLeast(1)
    }

    @Test
    fun doesNotRedrawPreview_whenDetachedFromWindow() {
        val previewView = AtomicReference<PreviewView>()
        val container = AtomicReference<FrameLayout>()
        val implementation = AtomicReference<TestPreviewViewImplementation>()
        activityScenario!!.onActivity {
            previewView.set(PreviewView(context))
            implementation.set(
                TestPreviewViewImplementation(
                    previewView.get(),
                    previewView.get().mPreviewTransform,
                )
            )
            previewView.get().mImplementation = implementation.get()
            container.set(FrameLayout(context))
            container.get().addView(previewView.get())
            setContentView(container.get())
            container.get().removeView(previewView.get())

            // Resize container
            val params = container.get().layoutParams as FrameLayout.LayoutParams
            params.width = params.width / 2
            container.get().requestLayout()
        }
        Truth.assertThat(implementation.get().redrawPreviewCount).isEqualTo(0)
    }

    @Test
    fun redrawsPreview_whenReattachedToWindow() {
        val previewView = AtomicReference<PreviewView>()
        val container = AtomicReference<FrameLayout>()
        val implementation = AtomicReference<TestPreviewViewImplementation>()
        activityScenario!!.onActivity {
            previewView.set(PreviewView(context))
            implementation.set(
                TestPreviewViewImplementation(
                    previewView.get(),
                    previewView.get().mPreviewTransform,
                )
            )
            previewView.get().mImplementation = implementation.get()
            container.set(FrameLayout(context))
            container.get().addView(previewView.get())
            setContentView(container.get())
            container.get().removeView(previewView.get())
            container.get().addView(previewView.get())
        }
        Truth.assertThat(implementation.get().redrawPreviewLatch.await(1000, TimeUnit.MILLISECONDS))
            .isTrue()
        Truth.assertThat(implementation.get().redrawPreviewCount).isAtLeast(1)
    }

    @Test
    fun setsDefaultBackground_whenBackgroundNotExplicitlySet() {
        instrumentation.runOnMainSync {
            val previewView = PreviewView(context)
            Truth.assertThat(previewView.background).isInstanceOf(ColorDrawable::class.java)
            val actualBackground = previewView.background as ColorDrawable
            val expectedBackground =
                ContextCompat.getColor(context, PreviewView.DEFAULT_BACKGROUND_COLOR)
            Truth.assertThat(actualBackground.color).isEqualTo(expectedBackground)
        }
    }

    @Test
    fun overridesDefaultBackground_whenBackgroundExplicitlySet_programmatically() {
        instrumentation.runOnMainSync {
            val previewView = PreviewView(context)
            val backgroundColor = ContextCompat.getColor(context, android.R.color.white)
            previewView.setBackgroundColor(backgroundColor)
            Truth.assertThat(previewView.background).isInstanceOf(ColorDrawable::class.java)
            val actualBackground = previewView.background as ColorDrawable
            Truth.assertThat(actualBackground.color).isEqualTo(backgroundColor)
        }
    }

    @Test
    fun overridesDefaultBackground_whenBackgroundExplicitlySet_xml() {
        instrumentation.runOnMainSync {
            val previewView =
                LayoutInflater.from(context).inflate(R.layout.preview_view_background_white, null)
                    as PreviewView
            Truth.assertThat(previewView.background).isInstanceOf(ColorDrawable::class.java)
            val actualBackground = previewView.background as ColorDrawable
            val expectedBackground = ContextCompat.getColor(context, android.R.color.white)
            Truth.assertThat(actualBackground.color).isEqualTo(expectedBackground)
        }
    }

    @Test
    fun doNotRemovePreview_whenCreatingNewSurfaceProvider() {
        instrumentation.runOnMainSync {
            val previewView = PreviewView(context)
            setContentView(previewView)

            // Start a preview stream
            val surfaceProvider = previewView.surfaceProvider
            val cameraInfo = createCameraInfo(CameraInfo.IMPLEMENTATION_TYPE_CAMERA2)
            surfaceProvider.onSurfaceRequested(createSurfaceRequest(cameraInfo))

            // Create a new surfaceProvider
            previewView.surfaceProvider

            // Assert PreviewView doesn't remove the current preview TextureView/SurfaceView
            var wasPreviewRemoved = true
            for (i in 0 until previewView.childCount) {
                if (
                    previewView.getChildAt(i) is TextureView ||
                        previewView.getChildAt(i) is SurfaceView
                ) {
                    wasPreviewRemoved = false
                    break
                }
            }
            Truth.assertThat(wasPreviewRemoved).isFalse()
        }
    }

    @Test
    fun canSetFrameUpdateListener() {
        val cameraSelector = CameraUtil.assumeFirstAvailableCameraSelector()

        lateinit var previewView: PreviewView
        activityScenario!!.onActivity { activity ->
            previewView = PreviewView(context)
            previewView.implementationMode = ImplementationMode.COMPATIBLE
            activity.setContentView(previewView)
            val preview = Preview.Builder().build()
            preview.surfaceProvider = previewView.surfaceProvider
            cameraProvider!!.bindToLifecycle(activity, cameraSelector, preview)
        }

        var executedOnExecutor = false
        val executor = Executor {
            it.run()
            executedOnExecutor = true
        }

        val frameUpdateCountDownLatch = CountDownLatch(5)
        previewView.setFrameUpdateListener(executor) { frameUpdateCountDownLatch.countDown() }

        assertThat(frameUpdateCountDownLatch.await(5, TimeUnit.SECONDS)).isTrue()
        assertThat(executedOnExecutor).isTrue()
    }

    @Test
    fun displayRotationChange_updatesSensorToViewTransformAndViewPort() {
        assertDisplayRotationChangeUpdatesSensorToViewTransform(
            ImplementationMode.COMPATIBLE,
            withPreviewEffect = false,
        )
    }

    @Test
    fun displayRotationChange_withPreviewEffect_updatesTransformWithoutTargetRotation() {
        // Preview.setTargetRotation() is intentionally never called, so the stream without the
        // camera transform must follow the display rotation through PreviewView alone.
        assertDisplayRotationChangeUpdatesSensorToViewTransform(
            ImplementationMode.PERFORMANCE,
            withPreviewEffect = true,
        )
    }

    @Test
    fun displayRotationChange_compatibleWithEffect_updatesTransformWithoutTargetRotation() {
        assertDisplayRotationChangeUpdatesSensorToViewTransform(
            ImplementationMode.COMPATIBLE,
            withPreviewEffect = true,
        )
    }

    /**
     * Rotates the device from the natural orientation in an activity that handles configuration
     * changes itself, and asserts that [PreviewView.getSensorToViewTransform] and
     * [PreviewView.getViewPort] follow the new display rotation.
     *
     * @param withPreviewEffect whether to apply a [CameraEffect.PREVIEW], which makes the stream
     *   not have the camera transform.
     */
    private fun assertDisplayRotationChangeUpdatesSensorToViewTransform(
        implementationMode: ImplementationMode,
        withPreviewEffect: Boolean,
    ) {
        val cameraSelector = CameraUtil.assumeFirstAvailableCameraSelector()
        CoreAppTestUtil.checkKeyguard(context)
        activityScenario?.close()
        activityScenario = null

        val lifecycleOwner = FakeLifecycleOwner()
        // RequireForegroundRule freezes the rotation in its setup and unfreezes it in teardown.
        ActivityScenario.launch(ConfigChangesFakeActivity::class.java).use { scenario ->
            var processor: SurfaceProcessorInternal? = null
            try {
                // Freeze at ROTATION_0 while ConfigChangesFakeActivity is already in the
                // foreground, after leaving any SCREEN_ORIENTATION_NOSENSOR launcher behind.
                setDeviceOrientationNatural()
                Assume.assumeTrue(
                    "Device could not settle to natural orientation",
                    awaitUiDeviceDisplayRotation(Surface.ROTATION_0),
                )
                val previewProcessor =
                    if (withPreviewEffect) {
                        DefaultSurfaceProcessor.Factory.newInstance(DynamicRange.SDR)
                    } else {
                        null
                    }
                processor = previewProcessor

                lateinit var previewView: PreviewView
                lateinit var sensorRect: Rect
                lateinit var cameraInfo: CameraInfoInternal
                val streamingLatch = CountDownLatch(1)
                scenario.onActivity { activity ->
                    previewView = PreviewView(activity)
                    previewView.implementationMode = implementationMode
                    activity.setContentView(previewView)
                    previewView.previewStreamState.observe(lifecycleOwner) { state ->
                        if (state == PreviewView.StreamState.STREAMING) {
                            streamingLatch.countDown()
                        }
                    }
                    val preview = Preview.Builder().build()
                    preview.surfaceProvider = previewView.surfaceProvider
                    val useCaseGroup =
                        UseCaseGroup.Builder()
                            .addUseCase(preview)
                            .apply {
                                if (previewProcessor != null) {
                                    addEffect(
                                        FakeSurfaceEffect(CameraEffect.PREVIEW, previewProcessor)
                                    )
                                }
                            }
                            .build()
                    lifecycleOwner.startAndResume()
                    val camera =
                        checkNotNull(cameraProvider)
                            .bindToLifecycle(
                                lifecycleOwner,
                                cameraSelector,
                                useCaseGroup,
                            )
                    cameraInfo = camera.cameraInfo as CameraInfoInternal
                    sensorRect = cameraInfo.sensorRect
                }
                assertThat(streamingLatch.await(TIMEOUT_SECONDS.toLong(), TimeUnit.SECONDS))
                    .isTrue()

                val (initialTransform, initialViewPort, initialSize) =
                    awaitInitialSensorToViewTransformAndViewPort(previewView)
                assertThat(initialViewPort.rotation).isEqualTo(Surface.ROTATION_0)

                val result =
                    rotateLeftAndAwaitSettledTransform(previewView, initialTransform, initialSize)

                val uiDisplayRotation = getUiDeviceDisplayRotation()
                Assume.assumeTrue(
                    "Device display did not rotate from ROTATION_0",
                    uiDisplayRotation != Surface.ROTATION_0,
                )
                assertThat(result.attachedAfterRotation).isTrue()
                assertThat(result.settled).isTrue()
                // The new rotation must not be applied while PreviewView still has the bounds of
                // the previous rotation, which would stretch the preview. On API 26 and lower,
                // ViewRootImpl#updateConfiguration does not set mForceNextWindowRelayout after
                // dispatching onConfigurationChanged(), so the next Choreographer traversal can
                // lay out with stale window bounds before MSG_RESIZED_REPORT arrives while
                // WindowManager keeps the display frozen behind the rotation screenshot
                // (b/588422721).
                if (Build.VERSION.SDK_INT > Build.VERSION_CODES.O) {
                    assertThat(result.prematureTransformBeforeResize).isFalse()
                }

                val finalTransform = checkNotNull(result.transform)
                val finalViewPort = checkNotNull(result.viewPort)
                assertThat(finalViewPort.rotation).isEqualTo(uiDisplayRotation)
                assertThat(finalTransform).isNotEqualTo(initialTransform)

                val mappedSensor = RectF(sensorRect)
                assertThat(finalTransform.mapRect(mappedSensor)).isTrue()
                assertThat(mappedSensor.contains(result.viewCenterX, result.viewCenterY)).isTrue()

                assertRotatedOrthogonally(
                    initialTransform,
                    finalTransform,
                    finalViewPort.rotation,
                    useFrontCameraRotation =
                        cameraInfo.lensFacing != CameraSelector.LENS_FACING_BACK,
                )
                assertThat(extractUnmirroredRotationDegrees(finalTransform))
                    .isEqualTo(cameraInfo.getSensorRotationDegrees(finalViewPort.rotation))
            } finally {
                try {
                    instrumentation.runOnMainSync {
                        cameraProvider?.unbindAll()
                        when (lifecycleOwner.lifecycle.currentState) {
                            Lifecycle.State.RESUMED -> {
                                lifecycleOwner.pauseAndStop()
                                lifecycleOwner.destroy()
                            }
                            Lifecycle.State.STARTED -> {
                                lifecycleOwner.stop()
                                lifecycleOwner.destroy()
                            }
                            Lifecycle.State.CREATED -> lifecycleOwner.destroy()
                            else -> {}
                        }
                    }
                } finally {
                    try {
                        processor?.release()
                    } finally {
                        setDeviceOrientationNatural()
                        awaitUiDeviceDisplayRotation(Surface.ROTATION_0)
                    }
                }
            }
        }
    }

    /**
     * Waits until [previewView] is laid out with a non-null sensor-to-view transform and view port,
     * and returns a copy of the transform with the view port and the size of [previewView].
     */
    private fun awaitInitialSensorToViewTransformAndViewPort(
        previewView: PreviewView
    ): Triple<Matrix, ViewPort, Size> {
        var initialTransform: Matrix? = null
        var initialViewPort: ViewPort? = null
        var initialSize: Size? = null
        val initialReadyLatch = CountDownLatch(1)
        val tryCaptureInitial = {
            val currentTransform = previewView.sensorToViewTransform
            val currentViewPort = previewView.viewPort
            if (
                initialTransform == null &&
                    previewView.isAttachedToWindow &&
                    !previewView.isLayoutRequested &&
                    previewView.width > 0 &&
                    previewView.height > 0 &&
                    currentTransform != null &&
                    currentViewPort != null
            ) {
                initialTransform = Matrix(currentTransform)
                initialViewPort = currentViewPort
                initialSize = Size(previewView.width, previewView.height)
                initialReadyLatch.countDown()
            }
        }
        val layoutListener = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            tryCaptureInitial()
        }
        val preDrawListener = ViewTreeObserver.OnPreDrawListener {
            tryCaptureInitial()
            true
        }
        instrumentation.runOnMainSync {
            previewView.addOnLayoutChangeListener(layoutListener)
            previewView.viewTreeObserver.addOnPreDrawListener(preDrawListener)
            tryCaptureInitial()
        }
        val initialReady =
            try {
                initialReadyLatch.await(TIMEOUT_SECONDS.toLong(), TimeUnit.SECONDS)
            } finally {
                instrumentation.runOnMainSync {
                    previewView.removeOnLayoutChangeListener(layoutListener)
                    if (previewView.viewTreeObserver.isAlive) {
                        previewView.viewTreeObserver.removeOnPreDrawListener(preDrawListener)
                    }
                }
            }
        assertThat(initialReady).isTrue()
        return Triple(
            checkNotNull(initialTransform),
            checkNotNull(initialViewPort),
            checkNotNull(initialSize),
        )
    }

    /**
     * Rotates the device to the left and waits until [previewView] is laid out for the new display
     * rotation with a sensor-to-view transform different from [initialTransform].
     *
     * The settled state is checked on layout, pre-draw and display change callbacks only, so that
     * the test verifies that [PreviewView] follows the display rotation without any delayed sync.
     * Since the device rotates by a quarter turn, a non-square [previewView] is only settled once
     * its size differs from [initialSize], and the result records whether the transform changed
     * while [previewView] still had [initialSize] before it was resized.
     */
    private fun rotateLeftAndAwaitSettledTransform(
        previewView: PreviewView,
        initialTransform: Matrix,
        initialSize: Size,
    ): DisplayRotationResult {
        val displayManager = context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
        val mainHandler = Handler(Looper.getMainLooper())
        var attachedAfterRotation = false
        var updatedTransform: Matrix? = null
        var updatedViewPort: ViewPort? = null
        var viewCenterX = 0f
        var viewCenterY = 0f
        var sawResizedBounds = false
        var updatedWhileInitialSize = false
        val requiresResize = initialSize.width != initialSize.height
        val settledLatch = CountDownLatch(1)
        val tryCaptureSettled = {
            attachedAfterRotation = previewView.isAttachedToWindow
            val displayRotation = previewView.targetDisplay?.rotation
            val currentSize = Size(previewView.width, previewView.height)
            val currentTransform = previewView.sensorToViewTransform
            if (currentSize != initialSize) {
                sawResizedBounds = true
            } else if (
                !sawResizedBounds &&
                    currentTransform != null &&
                    currentTransform != initialTransform
            ) {
                updatedWhileInitialSize = true
            }
            if (
                updatedTransform == null &&
                    attachedAfterRotation &&
                    displayRotation != null &&
                    displayRotation != Surface.ROTATION_0 &&
                    !previewView.isLayoutRequested &&
                    previewView.width > 0 &&
                    previewView.height > 0 &&
                    (!requiresResize || currentSize != initialSize)
            ) {
                val currentViewPort = previewView.viewPort
                if (
                    currentTransform != null &&
                        currentTransform != initialTransform &&
                        currentViewPort != null &&
                        currentViewPort.rotation == displayRotation
                ) {
                    updatedTransform = Matrix(currentTransform)
                    updatedViewPort = currentViewPort
                    viewCenterX = previewView.width / 2f
                    viewCenterY = previewView.height / 2f
                    settledLatch.countDown()
                }
            }
        }
        val checkSettledRunnable = Runnable { tryCaptureSettled() }
        val layoutListener = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            tryCaptureSettled()
        }
        val preDrawListener = ViewTreeObserver.OnPreDrawListener {
            tryCaptureSettled()
            true
        }
        val displayListener =
            object : DisplayManager.DisplayListener {
                override fun onDisplayAdded(displayId: Int) {}

                override fun onDisplayRemoved(displayId: Int) {}

                override fun onDisplayChanged(displayId: Int) {
                    if (displayId == Display.DEFAULT_DISPLAY) {
                        mainHandler.post(checkSettledRunnable)
                    }
                }
            }
        instrumentation.runOnMainSync {
            displayManager.registerDisplayListener(displayListener, mainHandler)
            previewView.addOnLayoutChangeListener(layoutListener)
            previewView.viewTreeObserver.addOnPreDrawListener(preDrawListener)
        }
        val settled =
            try {
                setDeviceOrientationLeft()
                uiDevice.waitForIdle()
                instrumentation.runOnMainSync { tryCaptureSettled() }
                settledLatch.await(TIMEOUT_SECONDS.toLong(), TimeUnit.SECONDS)
            } finally {
                displayManager.unregisterDisplayListener(displayListener)
                instrumentation.runOnMainSync {
                    mainHandler.removeCallbacks(checkSettledRunnable)
                    previewView.removeOnLayoutChangeListener(layoutListener)
                    if (previewView.viewTreeObserver.isAlive) {
                        previewView.viewTreeObserver.removeOnPreDrawListener(preDrawListener)
                    }
                    attachedAfterRotation = previewView.isAttachedToWindow
                }
            }
        return DisplayRotationResult(
            settled = settled,
            attachedAfterRotation = attachedAfterRotation,
            transform = updatedTransform,
            viewPort = updatedViewPort,
            viewCenterX = viewCenterX,
            viewCenterY = viewCenterY,
            prematureTransformBeforeResize = sawResizedBounds && updatedWhileInitialSize,
        )
    }

    /**
     * Asserts that [finalTransform] maps the sensor x-axis orthogonally to [initialTransform], in
     * the rotation direction expected for [displayRotation].
     */
    private fun assertRotatedOrthogonally(
        initialTransform: Matrix,
        finalTransform: Matrix,
        displayRotation: Int,
        useFrontCameraRotation: Boolean,
    ) {
        val (v0x, v0y) = mapUnitXVector(initialTransform)
        val (v1x, v1y) = mapUnitXVector(finalTransform)
        assertThat(kotlin.math.abs(v0x * v1x + v0y * v1y)).isLessThan(0.05f)
        val cross = v0x * v1y - v0y * v1x
        val isMirrored = TransformUtils.isMirrored(finalTransform)
        val signedCross = if (useFrontCameraRotation == isMirrored) cross else -cross
        if (displayRotation == Surface.ROTATION_90) {
            assertThat(signedCross).isLessThan(-0.5f)
        } else if (displayRotation == Surface.ROTATION_270) {
            assertThat(signedCross).isGreaterThan(0.5f)
        }
    }

    /** Returns the normalized vector that [matrix] maps the unit x-axis vector to. */
    private fun mapUnitXVector(matrix: Matrix): Pair<Float, Float> {
        val vector = floatArrayOf(1f, 0f)
        matrix.mapVectors(vector)
        val length = kotlin.math.hypot(vector[0].toDouble(), vector[1].toDouble()).toFloat()
        return Pair(vector[0] / length, vector[1] / length)
    }

    private class DisplayRotationResult(
        val settled: Boolean,
        val attachedAfterRotation: Boolean,
        val transform: Matrix?,
        val viewPort: ViewPort?,
        val viewCenterX: Float,
        val viewCenterY: Float,
        val prematureTransformBeforeResize: Boolean,
    )

    private fun extractUnmirroredRotationDegrees(matrix: Matrix): Int {
        val unmirrored = Matrix(matrix)
        if (TransformUtils.isMirrored(unmirrored)) {
            unmirrored.postScale(-1f, 1f)
        }
        return TransformUtils.getRotationDegrees(unmirrored)
    }

    private fun getUiDeviceDisplayRotation(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            uiDevice.getDisplayRotation(Display.DEFAULT_DISPLAY)
        } else {
            uiDevice.displayRotation
        }

    private fun awaitUiDeviceDisplayRotation(expectedRotation: Int): Boolean {
        val displayManager = context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
        val rotationLatch = CountDownLatch(1)
        val displayListener =
            object : DisplayManager.DisplayListener {
                override fun onDisplayAdded(displayId: Int) {}

                override fun onDisplayRemoved(displayId: Int) {}

                override fun onDisplayChanged(displayId: Int) {
                    if (
                        displayId == Display.DEFAULT_DISPLAY &&
                            getUiDeviceDisplayRotation() == expectedRotation
                    ) {
                        rotationLatch.countDown()
                    }
                }
            }
        displayManager.registerDisplayListener(displayListener, Handler(Looper.getMainLooper()))
        try {
            // Check after registering, so that a rotation in between is not missed.
            if (getUiDeviceDisplayRotation() == expectedRotation) {
                rotationLatch.countDown()
            }
            rotationLatch.await(5, TimeUnit.SECONDS)
        } finally {
            displayManager.unregisterDisplayListener(displayListener)
        }
        uiDevice.waitForIdle()
        instrumentation.waitForIdleSync()
        return getUiDeviceDisplayRotation() == expectedRotation
    }

    private fun setDeviceOrientationNatural() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            uiDevice.setOrientationNatural(Display.DEFAULT_DISPLAY)
        } else {
            uiDevice.setOrientationNatural()
        }
    }

    private fun setDeviceOrientationLeft() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            uiDevice.setOrientationLeft(Display.DEFAULT_DISPLAY)
        } else {
            uiDevice.setOrientationLeft()
        }
    }

    private fun setContentView(view: View?) {
        activityScenario!!.onActivity { activity: FakeActivity ->
            activity.setContentView(view)
        }
    }

    private fun createSurfaceRequest(cameraInfo: CameraInfoInternal): SurfaceRequest {
        val fakeCamera = FakeCamera(/* cameraControl= */ null, cameraInfo)
        val surfaceRequest = SurfaceRequest(DEFAULT_SURFACE_SIZE, fakeCamera) {}
        surfaceRequestList.add(surfaceRequest)
        return surfaceRequest
    }

    private fun createCameraInfo(implementationType: String): CameraInfoInternal {
        val cameraInfoInternal = FakeCameraInfoInternal()
        cameraInfoInternal.implementationType = implementationType
        return cameraInfoInternal
    }

    private fun createCameraInfo(
        rotationDegrees: Int,
        implementationType: String,
        @CameraSelector.LensFacing lensFacing: Int,
    ): CameraInfoInternal {
        val cameraInfoInternal = FakeCameraInfoInternal(rotationDegrees, lensFacing)
        cameraInfoInternal.implementationType = implementationType
        return cameraInfoInternal
    }

    private fun updateCropRectAndWaitForIdle(cropRect: Rect) {
        for (surfaceRequest in surfaceRequestList) {
            surfaceRequest.updateTransformationInfo(
                SurfaceRequest.TransformationInfo.of(
                    cropRect,
                    0,
                    Surface.ROTATION_0,
                    /*hasCameraTransform=*/ true,
                    /*sensorToBufferTransform=*/ Matrix(),
                    /*mirroring=*/ false,
                )
            )
        }
        instrumentation.waitForIdleSync()
    }

    private fun hasSurfaceViewQuirk(): Boolean {
        return DeviceQuirks.get(SurfaceViewStretchedQuirk::class.java) != null ||
            DeviceQuirks.get(SurfaceViewNotCroppedByParentQuirk::class.java) != null
    }

    /**
     * An empty implementation of [PreviewViewImplementation] used for testing. It allows mocking
     * [PreviewViewImplementation] since the latter is package private.
     */
    private class TestPreviewViewImplementation(
        parent: FrameLayout,
        previewTransform: PreviewTransformation,
    ) : PreviewViewImplementation(parent, previewTransform) {
        val redrawPreviewLatch = CountDownLatch(1)
        var redrawPreviewCount = 0

        override fun initializePreview() {}

        override fun getPreview(): View? {
            return null
        }

        override fun onSurfaceRequested(
            surfaceRequest: SurfaceRequest,
            onSurfaceNotInUseListener: OnSurfaceNotInUseListener?,
        ) {}

        override fun redrawPreview() {
            redrawPreviewCount++
            redrawPreviewLatch.countDown()
        }

        override fun onAttachedToWindow() {}

        override fun onDetachedFromWindow() {}

        override fun waitForNextFrame(): ListenableFuture<Void> {
            return Futures.immediateFuture(null)
        }

        override fun getPreviewBitmap(): Bitmap? {
            return null
        }
    }

    companion object {
        private val DEFAULT_SURFACE_SIZE: Size by lazy { Size(640, 480) }
        private val DEFAULT_CROP_RECT = Rect(0, 0, 640, 480)
        private val SMALLER_CROP_RECT = Rect(20, 20, 600, 400)
        private const val TIMEOUT_SECONDS = 10

        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun data() =
            ParameterizedTestConfigUtil.generateCameraXConfigParameterizedTestConfigs(
                inLabTestRequired = true
            )
    }
}

class ConfigChangesFakeActivity : FakeActivity()
