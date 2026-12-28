/*
 * Copyright (C) 2026 The Android Open Source Project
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

package androidx.core.locationbutton

import android.app.Activity
import android.app.Presentation
import android.app.UiAutomation
import android.app.permissionui.LocationButtonClient
import android.app.permissionui.LocationButtonRequest
import android.app.permissionui.LocationButtonSession
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.media.ImageReader
import android.os.Build
import android.os.IBinder
import android.os.LocaleList
import android.os.SystemClock
import android.view.ContextThemeWrapper
import android.view.Display
import android.view.MotionEvent
import android.view.SurfaceControlViewHost
import android.view.View
import android.view.View.MeasureSpec
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Button
import android.widget.FrameLayout
import android.window.InputTransferToken
import androidx.annotation.RequiresApi
import androidx.core.locationbutton.test.R as TestR
import androidx.core.locationbutton.testing.TestLocationButtonProvider
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.MediumTest
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.truth.Truth.assertThat
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executor
import kotlin.math.ceil
import kotlin.math.roundToInt
import org.junit.Assert.assertThrows
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Instrumented tests for [LocationButton]. */
@MediumTest
@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = 24)
public class LocationButtonTest {

    private val isRemoteRenderingSupported =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @get:Rule public val activityRule = ActivityScenarioRule(LocationButtonTestActivity::class.java)

    @Test
    public fun testLocationButtonIsRendered() {
        lateinit var button: LocationButton

        activityRule.scenario.onActivity { activity ->
            button =
                LocationButton(activity).apply {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN) {
                        setLocationButtonProvider(TestLocationButtonProvider.create())
                    }
                    activity.setContentView(this)
                }
        }

        instrumentation.waitForIdleSync()

        assertThat(button).isNotNull()
        assertThat(button.isRemoteSessionActive).isEqualTo(isRemoteRenderingSupported)
        assertThat(button.isSurfaceViewVisible).isEqualTo(isRemoteRenderingSupported)
        assertThat(button.isLocalButtonVisible).isEqualTo(!isRemoteRenderingSupported)
    }

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.CINNAMON_BUN)
    public fun testLocationButtonRequest() {
        var capturedRequest: LocationButtonRequest? = null
        val provider =
            object :
                TestLocationButtonProvider(
                    InstrumentationRegistry.getInstrumentation().targetContext
                ) {
                override fun onSessionRequestReceived(
                    request: LocationButtonRequest,
                    session: LocationButtonSession,
                ) {
                    capturedRequest = request
                }
            }
        var button: LocationButton? = null

        activityRule.scenario.onActivity { activity ->
            button =
                LocationButton(activity).apply {
                    setLocationButtonProvider(provider)

                    setCornerRadius(12f)
                    setPressedCornerRadius(8f)
                    setTextColor(android.graphics.Color.RED)
                    setIconTint(android.graphics.Color.BLUE)
                    setStrokeColor(android.graphics.Color.BLACK)
                    setStrokeWidth(4)
                    setTextType(LocationButton.TEXT_TYPE_USE_PRECISE_LOCATION)

                    activity.setContentView(this)
                }
        }

        instrumentation.waitForIdleSync()

        assertThat(button!!.isRemoteSessionActive).isTrue()
        assertThat(capturedRequest).isNotNull()

        val request = capturedRequest!!
        assertThat(request.cornerRadius).isEqualTo(12f)
        assertThat(request.pressedCornerRadius).isEqualTo(8f)
        assertThat(request.textColor).isEqualTo(android.graphics.Color.RED)
        assertThat(request.iconTint).isEqualTo(android.graphics.Color.BLUE)
        assertThat(request.strokeColor).isEqualTo(android.graphics.Color.BLACK)
        assertThat(request.strokeWidth).isEqualTo(4)
        assertThat(request.textType).isEqualTo(LocationButton.TEXT_TYPE_USE_PRECISE_LOCATION)
    }

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.CINNAMON_BUN)
    public fun testLocationButtonLocales_remoteSystemUI() {
        val provider = TestLocationButtonProvider.create()
        var button1: LocationButton? = null
        var button2: LocationButton? = null

        activityRule.scenario.onActivity { activity ->
            val parent = android.widget.LinearLayout(activity)

            button1 =
                LocationButton(activity).apply {
                    setLocationButtonProvider(provider)
                    locales = LocaleList.forLanguageTags("en-US")
                    parent.addView(this)
                }

            button2 =
                LocationButton(activity).apply {
                    setLocationButtonProvider(provider)
                    locales = LocaleList.forLanguageTags("fr-CA")
                    parent.addView(this)
                }

            activity.setContentView(parent)
        }

        instrumentation.waitForIdleSync()

        assertThat(button1!!.isRemoteSessionActive).isTrue()
        assertThat(button2!!.isRemoteSessionActive).isTrue()
        assertThat(button1!!.locales).isEqualTo(LocaleList.forLanguageTags("en-US"))
        assertThat(button2!!.locales).isEqualTo(LocaleList.forLanguageTags("fr-CA"))
    }

    @Test
    public fun testLocationButtonLocales_localFallback() {
        assumeTrue(Build.VERSION.SDK_INT < Build.VERSION_CODES.CINNAMON_BUN)
        var button1: LocationButton? = null
        var button2: LocationButton? = null

        activityRule.scenario.onActivity { activity ->
            val parent = android.widget.LinearLayout(activity)

            button1 =
                LocationButton(activity).apply {
                    locales = LocaleList.forLanguageTags("en-US")
                    parent.addView(this)
                }

            button2 =
                LocationButton(activity).apply {
                    locales = LocaleList.forLanguageTags("fr-CA")
                    parent.addView(this)
                }

            activity.setContentView(parent)
        }

        instrumentation.waitForIdleSync()

        assertThat(button1!!.locales).isEqualTo(LocaleList.forLanguageTags("en-US"))
        assertThat(button2!!.locales).isEqualTo(LocaleList.forLanguageTags("fr-CA"))
    }

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.CINNAMON_BUN)
    public fun testLocationButtonSessionClosedOnDetach() {
        val provider = TestLocationButtonProvider.create()
        lateinit var button: LocationButton
        var parent: FrameLayout? = null

        activityRule.scenario.onActivity { activity ->
            button = LocationButton(activity).apply { setLocationButtonProvider(provider) }

            // Wrap the button inside a parent container to remove it easily
            parent =
                FrameLayout(activity).apply {
                    addView(button)
                    activity.setContentView(this)
                }
        }

        // Wait for UI to settle and remote session to open
        instrumentation.waitForIdleSync()

        assertThat(button.isRemoteSessionActive).isTrue()

        // Detach the view from the layout on the Main thread
        activityRule.scenario.onActivity { _ -> parent!!.removeView(button) }

        // Wait for the detach callbacks to be processed
        instrumentation.waitForIdleSync()

        // Assert that the remote session has been closed
        assertThat(button.isRemoteSessionActive).isFalse()
    }

    @Test
    public fun testLocationButtonThrowsExceptionOnNonActivityContext() {
        activityRule.scenario.onActivity { activity ->
            // Use a ContextThemeWrapper wrapping the Application Context to provide the
            // required theme attributes so the view initializes successfully without crashing
            // in the constructor with an UnsupportedOperationException.
            val themedContext =
                androidx.appcompat.view.ContextThemeWrapper(
                    activity.applicationContext,
                    androidx.appcompat.R.style.Theme_AppCompat,
                )
            val button = LocationButton(themedContext)

            val exception =
                assertThrows(IllegalStateException::class.java) {
                    button.resolveActivityForTesting()
                }
            assertThat(exception.message)
                .contains("LocationButton must be hosted within an Activity context")
        }
    }

    @Test
    public fun testParentActivityPropertySymmetry() {
        activityRule.scenario.onActivity { activity ->
            val button = LocationButton(activity)

            // Initially null
            assertThat(button.parentActivity).isNull()

            // Set and get
            button.parentActivity = activity
            assertThat(button.parentActivity).isSameInstanceAs(activity)

            // Clear and get null
            button.parentActivity = null
            assertThat(button.parentActivity).isNull()
        }
    }

    @Test
    public fun testResolveActivityFallbackToContext() {
        activityRule.scenario.onActivity { activity ->
            // Construct with Activity context
            val button = LocationButton(activity)

            // parentActivity is null, but it should resolve to the activity context
            val resolved = button.resolveActivityForTesting()
            assertThat(resolved).isSameInstanceAs(activity)
        }
    }

    @Test
    public fun testLocationButtonWithParentActivity() {
        activityRule.scenario.onActivity { activity ->
            val themedContext =
                androidx.appcompat.view.ContextThemeWrapper(
                    activity.applicationContext,
                    androidx.appcompat.R.style.Theme_AppCompat,
                )
            val button = LocationButton(themedContext)
            button.parentActivity = activity

            // Assert that it returns the exact activity we set
            val resolvedActivity = button.resolveActivityForTesting()
            assertThat(resolvedActivity).isSameInstanceAs(activity)
        }
    }

    @Test
    public fun testLocationButtonThrowsExceptionOnAddView() {
        activityRule.scenario.onActivity { activity ->
            val button = LocationButton(activity)
            val child = android.view.View(activity)

            val exception =
                assertThrows(UnsupportedOperationException::class.java) { button.addView(child) }

            assertThat(exception.message).contains("Cannot add views to LocationButton")
        }
    }

    @Test
    public fun testLocationButtonMeasureAppliesConstraints() {
        activityRule.scenario.onActivity { activity ->
            // At 430 dpi, 136 dp is 365.5 px, so the cap must round like the system button's.
            val context = activity.withConfiguration { densityDpi = 430 }
            val button = LocationButton(context)

            // Apply large padding to test clamping (Max 8dp)
            button.setPadding(100, 100, 100, 100)

            // Request EXACTLY 500dp width and EXACTLY 300dp height
            val density = context.resources.displayMetrics.density
            val widthSpec =
                MeasureSpec.makeMeasureSpec((500 * density).toInt(), MeasureSpec.EXACTLY)
            val heightSpec =
                MeasureSpec.makeMeasureSpec((300 * density).toInt(), MeasureSpec.EXACTLY)

            button.measure(widthSpec, heightSpec)

            // Assert height is capped at 136dp
            val maxHeightPx = (136 * density).roundToInt()
            assertThat(button.measuredHeight).isEqualTo(maxHeightPx)
        }
    }

    @Test
    public fun testLocationButtonMeasureWrapContent() {
        activityRule.scenario.onActivity { activity ->
            val button = LocationButton(activity)

            // Set to wrap_content
            val wrapSpec = MeasureSpec.makeMeasureSpec(1000, MeasureSpec.AT_MOST)
            button.measure(wrapSpec, wrapSpec)

            // Ensure width and height are resolved to at least the minimum 48dp bounds, rounded
            // like the system button's.
            val density = activity.resources.displayMetrics.density
            val minSizePx = (48 * density).roundToInt()
            assertThat(button.measuredWidth).isAtLeast(minSizePx)
            assertThat(button.measuredHeight).isAtLeast(minSizePx)
        }
    }

    @Test
    public fun testLocationButtonPropertySetters() {
        activityRule.scenario.onActivity { activity ->
            val button = LocationButton(activity)

            button.setCornerRadius(12f)
            button.setPressedCornerRadius(8f)
            button.setTextColor(android.graphics.Color.RED)
            button.setIconTint(android.graphics.Color.BLUE)
            button.setStrokeColor(android.graphics.Color.BLACK)
            button.setStrokeWidth(4)
            button.setTextType(LocationButton.TEXT_TYPE_USE_PRECISE_LOCATION)
            button.setCompositionOrder(1)
            button.locales = LocaleList.forLanguageTags("en-US,fr")

            assertThat(button).isNotNull()
        }
    }

    @Test
    public fun testLocationButtonListener() {
        activityRule.scenario.onActivity { activity ->
            val button = LocationButton(activity)

            button.setOnPermissionResultListener {}
            button.setOnRequestPermissionsListener {}
            button.setOnErrorListener {}

            // Test clear listeners
            button.setOnPermissionResultListener(null)
            button.setOnRequestPermissionsListener(null)
            button.setOnErrorListener(null)
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.CINNAMON_BUN)
    public fun testLocationButtonListenerExecution() {
        var capturedSession: LocationButtonSession? = null
        val provider =
            object :
                TestLocationButtonProvider(
                    InstrumentationRegistry.getInstrumentation().targetContext
                ) {
                override fun onSessionRequestReceived(
                    request: LocationButtonRequest,
                    session: LocationButtonSession,
                ) {
                    capturedSession = session
                }
            }
        var button: LocationButton? = null
        var permissionGranted = false

        activityRule.scenario.onActivity { activity ->
            button =
                LocationButton(activity).apply {
                    setLocationButtonProvider(provider)
                    setOnPermissionResultListener { isGranted -> permissionGranted = isGranted }
                    activity.setContentView(this)
                }
        }

        instrumentation.waitForIdleSync()

        assertThat(button!!.isRemoteSessionActive).isTrue()
        assertThat(capturedSession).isNotNull()

        // Simulate permission result from system via provider helper
        activityRule.scenario.onActivity { _ ->
            provider.notifyPermissionResult(capturedSession!!, true)
        }

        instrumentation.waitForIdleSync()

        assertThat(permissionGranted).isTrue()
    }

    @Test
    public fun testCustomRequestPermissionFlow() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN) {
            return
        }

        var customRequestCallCount = 0
        var permissionResultCallCount = 0
        lateinit var button: LocationButton

        activityRule.scenario.onActivity { activity ->
            button =
                LocationButton(activity).apply {
                    setOnPermissionResultListener { isGranted -> permissionResultCallCount++ }
                    setOnRequestPermissionsListener { customRequestCallCount++ }
                    activity.setContentView(this)
                }
        }

        instrumentation.waitForIdleSync()

        activityRule.scenario.onActivity { _ -> button.performClick() }

        instrumentation.waitForIdleSync()

        // Custom flow should be called, and default result should NOT be called (since we didn't
        // run defaultRequester)
        assertThat(customRequestCallCount).isEqualTo(1)
        assertThat(permissionResultCallCount).isEqualTo(0)
    }

    // We suppress to minSdkVersion = 28 for integration tests that require UiAutomation
    // to grant permissions, as UiAutomation.grantRuntimePermission can be flaky on older APIs.
    @Test
    @SdkSuppress(minSdkVersion = 28)
    public fun testPreFlightPermissionCheck() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN) {
            return
        }

        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val packageName = context.packageName
        val uiAutomation = InstrumentationRegistry.getInstrumentation().uiAutomation
        uiAutomation.grantRuntimePermission(
            packageName,
            android.Manifest.permission.ACCESS_FINE_LOCATION,
        )

        var permissionResultCallCount = 0
        var lastGrantedResult = false
        lateinit var button: LocationButton

        activityRule.scenario.onActivity { activity ->
            button =
                LocationButton(activity).apply {
                    // Set an ID so it attempts to register (though it shouldn't need to launch)
                    id = 12345
                    setOnPermissionResultListener { isGranted ->
                        permissionResultCallCount++
                        lastGrantedResult = isGranted
                    }
                    activity.setContentView(this)
                }
        }

        instrumentation.waitForIdleSync()

        activityRule.scenario.onActivity { _ -> button.performClick() }

        instrumentation.waitForIdleSync()

        // Should immediately return true without launching the contract (since we already have
        // permission)
        assertThat(permissionResultCallCount).isEqualTo(1)
        assertThat(lastGrantedResult).isTrue()
    }

    // We suppress to minSdkVersion = 28 for integration tests that require UiAutomation
    // to grant permissions, as UiAutomation.grantRuntimePermission can be flaky on older APIs.
    @Test
    @SdkSuppress(minSdkVersion = 28)
    public fun testAttachDetachCycle() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN) {
            return
        }

        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val packageName = context.packageName
        val uiAutomation = InstrumentationRegistry.getInstrumentation().uiAutomation
        uiAutomation.grantRuntimePermission(
            packageName,
            android.Manifest.permission.ACCESS_FINE_LOCATION,
        )

        var permissionResultCallCount = 0
        lateinit var button: LocationButton
        lateinit var parent: FrameLayout

        activityRule.scenario.onActivity { activity ->
            button =
                LocationButton(activity).apply {
                    id = 12345
                    setOnPermissionResultListener { isGranted -> permissionResultCallCount++ }
                }
            parent =
                FrameLayout(activity).apply {
                    addView(button)
                    activity.setContentView(this)
                }
        }

        instrumentation.waitForIdleSync()

        // Detach
        activityRule.scenario.onActivity { _ -> parent.removeView(button) }
        instrumentation.waitForIdleSync()

        // Re-attach
        activityRule.scenario.onActivity { _ -> parent.addView(button) }
        instrumentation.waitForIdleSync()

        // Click should still work
        activityRule.scenario.onActivity { _ -> button.performClick() }
        instrumentation.waitForIdleSync()

        assertThat(permissionResultCallCount).isEqualTo(1)
    }

    @Test
    public fun testAutomaticPermissionRequestFailureWithoutId() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN) {
            return
        }

        lateinit var button: LocationButton

        activityRule.scenario.onActivity { activity ->
            button = LocationButton(activity) // No ID set
            activity.setContentView(button)
        }

        instrumentation.waitForIdleSync()

        activityRule.scenario.onActivity { _ ->
            assertThrows(IllegalStateException::class.java) {
                button.performClick()
            }
        }
    }

    @Test
    public fun testUnregisterOnDetach() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN) {
            return
        }

        lateinit var button: LocationButton
        lateinit var parent: FrameLayout

        activityRule.scenario.onActivity { activity ->
            button =
                LocationButton(activity).apply {
                    id = 12345
                    setOnPermissionResultListener {}
                }
            parent =
                FrameLayout(activity).apply {
                    addView(button)
                    activity.setContentView(this)
                }
        }

        instrumentation.waitForIdleSync()

        // Verify it is initially registered (launcher is non-null)
        assertThat(button.activityResultLauncher).isNotNull()

        // Detach the view (this should trigger unregister)
        activityRule.scenario.onActivity { _ -> parent.removeView(button) }
        instrumentation.waitForIdleSync()

        // Verify it is unregistered (launcher is set to null)
        assertThat(button.activityResultLauncher).isNull()
    }

    @Test
    public fun testClickWhileDetachedDoesNotCrash() {
        assumeTrue(Build.VERSION.SDK_INT < Build.VERSION_CODES.CINNAMON_BUN)

        var clickListenerCalled = false
        var permissionResultCallCount = 0
        lateinit var button: LocationButton
        lateinit var parent: FrameLayout

        activityRule.scenario.onActivity { activity ->
            button =
                LocationButton(activity).apply {
                    id = 12345
                    setOnPermissionResultListener { permissionResultCallCount++ }
                }
            assertThat(button.isAttachedToWindow).isFalse()
            button.performClick()
            assertThat(permissionResultCallCount).isEqualTo(0)

            parent =
                FrameLayout(activity).apply {
                    addView(button)
                    activity.setContentView(this)
                }
            button.setOnClickListener {
                clickListenerCalled = true
                parent.removeView(button)
            }
        }

        instrumentation.waitForIdleSync()

        activityRule.scenario.onActivity { _ ->
            assertThat(button.isAttachedToWindow).isTrue()
            assertThat(button.activityResultLauncher).isNotNull()
            button.performClick()
            assertThat(button.isAttachedToWindow).isFalse()
            assertThat(button.activityResultLauncher).isNull()
            button.setOnClickListener(null)
            button.performClick()
        }
        instrumentation.waitForIdleSync()

        assertThat(clickListenerCalled).isTrue()
        assertThat(permissionResultCallCount).isEqualTo(0)
    }

    @Test
    public fun testClickListenerDetachingButtonCallsCustomRequestListener() {
        assumeTrue(Build.VERSION.SDK_INT < Build.VERSION_CODES.CINNAMON_BUN)

        var clickListenerCalled = false
        var customRequestCallCount = 0
        var permissionResultCallCount = 0
        lateinit var button: LocationButton
        lateinit var parent: FrameLayout

        activityRule.scenario.onActivity { activity ->
            button =
                LocationButton(activity).apply {
                    id = 12345
                    setOnPermissionResultListener { permissionResultCallCount++ }
                    setOnRequestPermissionsListener { customRequestCallCount++ }
                }
            parent =
                FrameLayout(activity).apply {
                    addView(button)
                    activity.setContentView(this)
                }
            button.setOnClickListener {
                clickListenerCalled = true
                parent.removeView(button)
            }
        }

        instrumentation.waitForIdleSync()

        activityRule.scenario.onActivity { _ ->
            assertThat(button.isAttachedToWindow).isTrue()
            button.performClick()
            assertThat(button.isAttachedToWindow).isFalse()
        }
        instrumentation.waitForIdleSync()

        assertThat(clickListenerCalled).isTrue()
        assertThat(customRequestCallCount).isEqualTo(1)
        assertThat(permissionResultCallCount).isEqualTo(0)
    }

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.CINNAMON_BUN)
    public fun testLocationButtonCompositionOrderIsOnTop() {
        val provider = TestLocationButtonProvider.create()
        lateinit var button: LocationButton

        activityRule.scenario.onActivity { activity ->
            button =
                LocationButton(activity).apply {
                    setLocationButtonProvider(provider)
                    activity.setContentView(this)
                }
        }

        instrumentation.waitForIdleSync()

        assertThat(button.surfaceView).isNotNull()
        val compositionOrder = button.surfaceView!!.compositionOrder
        assertThat(compositionOrder).isEqualTo(LocationButton.DEFAULT_COMPOSITION_ORDER)
    }

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.CINNAMON_BUN)
    public fun testLocationButtonCustomCompositionOrderIsPreserved() {
        val provider = TestLocationButtonProvider.create()
        lateinit var button: LocationButton

        activityRule.scenario.onActivity { activity ->
            button =
                LocationButton(activity).apply {
                    setLocationButtonProvider(provider)
                    setCompositionOrder(2)
                    activity.setContentView(this)
                }
        }

        instrumentation.waitForIdleSync()

        val surfaceView = checkNotNull(button.surfaceView)
        val compositionOrder = surfaceView.compositionOrder
        assertThat(compositionOrder).isEqualTo(2)
    }

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.CINNAMON_BUN)
    public fun testSessionIsOpenedForDisplayOfHostWindow() {
        val openedDisplayIds = CopyOnWriteArrayList<Int>()
        val openedDensityDpis = CopyOnWriteArrayList<Int>()
        val provider =
            object : TestLocationButtonProvider(instrumentation.targetContext) {
                override fun openSession(
                    activity: Activity,
                    hostToken: IBinder,
                    displayId: Int,
                    request: LocationButtonRequest,
                    executor: Executor,
                    client: LocationButtonClient,
                ) {
                    openedDisplayIds.add(displayId)
                    openedDensityDpis.add(request.configuration.densityDpi)
                    super.openSession(activity, hostToken, displayId, request, executor, client)
                }
            }
        val imageReader =
            ImageReader.newInstance(
                VIRTUAL_DISPLAY_WIDTH,
                VIRTUAL_DISPLAY_HEIGHT,
                PixelFormat.RGBA_8888,
                /* maxImages= */ 2,
            )
        val virtualDisplay =
            instrumentation.targetContext
                .getSystemService(DisplayManager::class.java)
                .createVirtualDisplay(
                    "LocationButtonTest",
                    VIRTUAL_DISPLAY_WIDTH,
                    VIRTUAL_DISPLAY_HEIGHT,
                    VIRTUAL_DISPLAY_DENSITY_DPI,
                    imageReader.surface,
                    /* flags= */ 0,
                )
        var presentation: Presentation? = null
        try {
            lateinit var button: LocationButton
            activityRule.scenario.onActivity { activity ->
                // The button uses the presentation's context, like any view shown on another
                // display, so it gets that display's resources. That context isn't an activity.
                val virtualDisplayPresentation = Presentation(activity, virtualDisplay.display)
                presentation = virtualDisplayPresentation
                button =
                    LocationButton(virtualDisplayPresentation.context).apply {
                        parentActivity = activity
                        setLocationButtonProvider(provider)
                    }
                virtualDisplayPresentation.setContentView(button)
                virtualDisplayPresentation.show()
            }

            // Polls instead of waiting for idle, since a button that keeps reopening its session
            // never lets the main thread go idle.
            assertThat(waitUntilOnMainThread { button.isRemoteSessionActive }).isTrue()

            assertThat(virtualDisplay.display.displayId).isNotEqualTo(Display.DEFAULT_DISPLAY)
            assertThat(openedDisplayIds).containsExactly(virtualDisplay.display.displayId)
            assertThat(openedDensityDpis).containsExactly(VIRTUAL_DISPLAY_DENSITY_DPI)
        } finally {
            // Doesn't wait for idle first, so that a button that keeps reopening its session is
            // still removed.
            instrumentation.runOnMainSync { presentation?.dismiss() }
            instrumentation.waitForIdleSync()
            virtualDisplay.release()
            imageReader.close()
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.CINNAMON_BUN)
    public fun testSessionOpenedAfterReopeningIsClosed() {
        var pendingClient: LocationButtonClient? = null
        val provider =
            object : TestLocationButtonProvider(instrumentation.targetContext) {
                override fun openSession(
                    activity: Activity,
                    hostToken: IBinder,
                    displayId: Int,
                    request: LocationButtonRequest,
                    executor: Executor,
                    client: LocationButtonClient,
                ) {
                    // The first session stays pending, as if the system were slow to open it.
                    if (pendingClient == null) {
                        pendingClient = client
                        return
                    }
                    super.openSession(activity, hostToken, displayId, request, executor, client)
                }
            }
        lateinit var button: LocationButton
        lateinit var parent: FrameLayout
        activityRule.scenario.onActivity { activity ->
            button = LocationButton(activity).apply { setLocationButtonProvider(provider) }
            parent =
                FrameLayout(activity).apply {
                    addView(button)
                    activity.setContentView(this)
                }
        }
        instrumentation.waitForIdleSync()
        assertThat(pendingClient).isNotNull()
        assertThat(button.isRemoteSessionActive).isFalse()

        // Reattaching the button closes the pending session and opens a new one.
        activityRule.scenario.onActivity { _ ->
            parent.removeView(button)
            parent.addView(button)
        }
        instrumentation.waitForIdleSync()
        assertThat(button.isRemoteSessionActive).isTrue()

        lateinit var staleSession: RecordingLocationButtonSession
        activityRule.scenario.onActivity { activity ->
            staleSession = RecordingLocationButtonSession(activity, checkNotNull(activity.display))
            checkNotNull(pendingClient).onSessionOpened(staleSession)
        }
        instrumentation.waitForIdleSync()

        assertThat(staleSession.isClosed).isTrue()
        assertThat(staleSession.isSurfacePackageRequested).isFalse()
        assertThat(button.isRemoteSessionActive).isTrue()
    }

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.CINNAMON_BUN)
    public fun testClearingParentActivityCancelsPendingSession() {
        var openSessionCallCount = 0
        var errorCount = 0
        var pendingClient: LocationButtonClient? = null
        val provider =
            object : TestLocationButtonProvider(instrumentation.targetContext) {
                override fun openSession(
                    activity: Activity,
                    hostToken: IBinder,
                    displayId: Int,
                    request: LocationButtonRequest,
                    executor: Executor,
                    client: LocationButtonClient,
                ) {
                    openSessionCallCount++
                    pendingClient = client
                }
            }
        lateinit var button: LocationButton
        activityRule.scenario.onActivity { activity ->
            val themedContext =
                androidx.appcompat.view.ContextThemeWrapper(
                    activity.applicationContext,
                    androidx.appcompat.R.style.Theme_AppCompat,
                )
            button =
                LocationButton(themedContext).apply {
                    parentActivity = activity
                    setLocationButtonProvider(provider)
                    setOnErrorListener { errorCount++ }
                }
            activity.setContentView(button)
        }
        instrumentation.waitForIdleSync()

        // 1. Clearing parentActivity while a request is in flight ignores the late session.
        lateinit var staleSession: RecordingLocationButtonSession
        activityRule.scenario.onActivity { activity ->
            assertThat(button.isAttachedToWindow).isTrue()
            assertThat(openSessionCallCount).isEqualTo(1)
            assertThat(pendingClient).isNotNull()
            assertThat(button.isRemoteSessionActive).isFalse()

            button.parentActivity = null
            assertThat(button.isAttachedToWindow).isTrue()
            staleSession = RecordingLocationButtonSession(activity, checkNotNull(activity.display))
            checkNotNull(pendingClient).onSessionOpened(staleSession)
        }
        instrumentation.waitForIdleSync()

        // 2. Setting and immediately clearing parentActivity cancels the queued runnable.
        activityRule.scenario.onActivity { activity ->
            assertThat(staleSession.isClosed).isTrue()
            assertThat(staleSession.isSurfacePackageRequested).isFalse()
            assertThat(button.isRemoteSessionActive).isFalse()
            assertThat(button.isSurfaceViewVisible).isFalse()
            assertThat(button.isLocalButtonVisible).isTrue()

            button.parentActivity = activity
            button.parentActivity = null
        }
        instrumentation.waitForIdleSync()

        activityRule.scenario.onActivity { _ ->
            assertThat(openSessionCallCount).isEqualTo(1)
            assertThat(errorCount).isEqualTo(0)
            assertThat(button.isRemoteSessionActive).isFalse()
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.CINNAMON_BUN)
    public fun testErrorForReplacedSessionIsIgnored() {
        var pendingClient: LocationButtonClient? = null
        val provider =
            object : TestLocationButtonProvider(instrumentation.targetContext) {
                override fun openSession(
                    activity: Activity,
                    hostToken: IBinder,
                    displayId: Int,
                    request: LocationButtonRequest,
                    executor: Executor,
                    client: LocationButtonClient,
                ) {
                    // The first session stays pending, as if the system were slow to open it.
                    if (pendingClient == null) {
                        pendingClient = client
                        return
                    }
                    super.openSession(activity, hostToken, displayId, request, executor, client)
                }
            }
        val errors = CopyOnWriteArrayList<Throwable>()
        lateinit var button: LocationButton
        lateinit var parent: FrameLayout
        activityRule.scenario.onActivity { activity ->
            button =
                LocationButton(activity).apply {
                    setLocationButtonProvider(provider)
                    setOnErrorListener { errors.add(it) }
                }
            parent =
                FrameLayout(activity).apply {
                    addView(button)
                    activity.setContentView(this)
                }
        }
        instrumentation.waitForIdleSync()
        assertThat(pendingClient).isNotNull()

        // Reattaching the button replaces the pending session with a new one.
        activityRule.scenario.onActivity { _ ->
            parent.removeView(button)
            parent.addView(button)
        }
        instrumentation.waitForIdleSync()
        assertThat(button.isRemoteSessionActive).isTrue()

        activityRule.scenario.onActivity { _ ->
            checkNotNull(pendingClient).onSessionError(IllegalStateException("Replaced session"))
        }
        instrumentation.waitForIdleSync()

        assertThat(button.isRemoteSessionActive).isTrue()
        assertThat(errors).isEmpty()
    }

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.CINNAMON_BUN)
    public fun testChangesWhileSessionOpensAreSentWhenItOpens() {
        var pendingClient: LocationButtonClient? = null
        var pendingRequest: LocationButtonRequest? = null
        val provider =
            object : TestLocationButtonProvider(instrumentation.targetContext) {
                override fun openSession(
                    activity: Activity,
                    hostToken: IBinder,
                    displayId: Int,
                    request: LocationButtonRequest,
                    executor: Executor,
                    client: LocationButtonClient,
                ) {
                    // The session stays pending, as if the system were slow to open it.
                    pendingClient = client
                    pendingRequest = request
                }
            }
        lateinit var button: LocationButton
        activityRule.scenario.onActivity { activity ->
            button = LocationButton(activity).apply { setLocationButtonProvider(provider) }
            activity.setContentView(FrameLayout(activity).apply { addView(button) })
        }
        instrumentation.waitForIdleSync()
        assertThat(pendingClient).isNotNull()

        activityRule.scenario.onActivity { _ ->
            button.layoutParams = FrameLayout.LayoutParams(CHANGED_WIDTH_PX, CHANGED_HEIGHT_PX)
            // The button keeps its padding within a safe range, so the change is to the maximum.
            button.setPadding(Int.MAX_VALUE, Int.MAX_VALUE, Int.MAX_VALUE, Int.MAX_VALUE)
            button.setTextColor(Color.RED)
            // Square corners, from the unset default, which the request reads back as 0 too.
            button.setCornerRadius(0f)
            button.locales = LocaleList.forLanguageTags("fr-FR")
        }
        instrumentation.waitForIdleSync()

        val sizes = mutableListOf<List<Int>>()
        val paddings = mutableListOf<List<Int>>()
        val textColors = mutableListOf<Int>()
        val cornerRadii = mutableListOf<Float>()
        val configurationLocales = mutableListOf<LocaleList>()
        val backgroundColors = mutableListOf<Int>()
        activityRule.scenario.onActivity { activity ->
            val recordingSession =
                RecordingLocationButtonSession(activity, checkNotNull(activity.display))
            checkNotNull(pendingClient)
                .onSessionOpened(
                    object : LocationButtonSession by recordingSession {
                        override fun resize(width: Int, height: Int) {
                            sizes.add(listOf(width, height))
                        }

                        override fun setPadding(left: Int, top: Int, right: Int, bottom: Int) {
                            paddings.add(listOf(left, top, right, bottom))
                        }

                        override fun setTextColor(color: Int) {
                            textColors.add(color)
                        }

                        override fun setCornerRadius(radius: Float) {
                            cornerRadii.add(radius)
                        }

                        override fun changeConfiguration(configuration: Configuration) {
                            configurationLocales.add(configuration.locales)
                        }

                        override fun setBackgroundColor(color: Int) {
                            backgroundColors.add(color)
                        }
                    }
                )
        }
        instrumentation.waitForIdleSync()

        // The button may cap its size, so the expected size is the one it was laid out with.
        val changedSize = listOf(button.width, button.height)
        val requestedSize = checkNotNull(pendingRequest).let { listOf(it.width, it.height) }
        assertThat(changedSize).isNotEqualTo(requestedSize)
        assertThat(sizes).containsExactly(changedSize)
        val changedPadding =
            listOf(
                button.safePaddingLeft,
                button.safePaddingTop,
                button.safePaddingRight,
                button.safePaddingBottom,
            )
        val requestedPadding =
            checkNotNull(pendingRequest).let {
                listOf(it.paddingLeft, it.paddingTop, it.paddingRight, it.paddingBottom)
            }
        assertThat(changedPadding).isNotEqualTo(requestedPadding)
        assertThat(paddings).containsExactly(changedPadding)
        assertThat(textColors).containsExactly(Color.RED)
        assertThat(cornerRadii).containsExactly(0f)
        assertThat(configurationLocales).containsExactly(LocaleList.forLanguageTags("fr-FR"))
        // Properties that didn't change aren't sent again.
        assertThat(backgroundColors).isEmpty()
    }

    @Test
    public fun testSafePaddingEnforcesMinimum() {
        activityRule.scenario.onActivity { activity ->
            // At 420 dpi, 4 dp is 10.5 px, so the minimum must round like the system button's.
            val context = activity.withConfiguration { densityDpi = 420 }
            val button = LocationButton(context)

            button.setPadding(0, 0, 0, 0)

            val density = context.resources.displayMetrics.density
            val minPaddingPx = (4 * density).roundToInt()

            // Padding MUST be clamped to minimum 4dp on all platforms
            assertThat(button.safePaddingLeft).isEqualTo(minPaddingPx)
            assertThat(button.safePaddingTop).isEqualTo(minPaddingPx)
            assertThat(button.safePaddingRight).isEqualTo(minPaddingPx)
            assertThat(button.safePaddingBottom).isEqualTo(minPaddingPx)
        }
    }

    @Test
    public fun testLocalButtonIsLaidOutInsidePadding() {
        activityRule.scenario.onActivity { activity ->
            val button = LocationButton(activity)
            val wrapSpec = MeasureSpec.makeMeasureSpec(10000, MeasureSpec.AT_MOST)
            button.measure(wrapSpec, wrapSpec)
            val wrappedWidth = button.measuredWidth
            val wrappedHeight = button.measuredHeight
            val localButton = button.localButtonView
            val density = activity.resources.displayMetrics.density
            val extraSize = (40 * density).toInt()
            val tallExtraSize = (200 * density).toInt()

            for (extra in listOf(0, extraSize, tallExtraSize)) {
                val width = wrappedWidth + extra
                val height = wrappedHeight + extra
                button.measure(
                    MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY),
                )
                button.layout(0, 0, button.measuredWidth, button.measuredHeight)

                assertThat(localButton.left).isEqualTo(button.safePaddingLeft)
                assertThat(localButton.top).isEqualTo(button.safePaddingTop)
                assertThat(localButton.right)
                    .isEqualTo(button.measuredWidth - button.safePaddingRight)
                assertThat(localButton.bottom)
                    .isEqualTo(button.measuredHeight - button.safePaddingBottom)
            }
        }
    }

    @Test
    public fun testSetPaddingKeepsLocalButtonPadding() {
        activityRule.scenario.onActivity { activity ->
            val button = LocationButton(activity)
            val wrapSpec = MeasureSpec.makeMeasureSpec(10000, MeasureSpec.AT_MOST)
            button.measure(wrapSpec, wrapSpec)
            val localButton = button.localButtonView
            val paddingStart = localButton.paddingStart
            val paddingEnd = localButton.paddingEnd
            val localWidth = localButton.measuredWidth
            val padding = (8 * activity.resources.displayMetrics.density).toInt()

            button.setPadding(padding, padding, padding, padding)
            button.measure(wrapSpec, wrapSpec)

            // The padding of LocationButton goes around the local button, which keeps its own
            // Material 3 padding around the icon and the label, so it doesn't get narrower.
            assertThat(localButton.paddingStart).isEqualTo(paddingStart)
            assertThat(localButton.paddingEnd).isEqualTo(paddingEnd)
            assertThat(localButton.measuredWidth).isEqualTo(localWidth)
            assertThat(button.measuredWidth)
                .isEqualTo(localWidth + button.safePaddingLeft + button.safePaddingRight)
        }
    }

    @Test
    public fun testLocalAccessibilityTreeAndActionClickViaUiAutomation() {
        assumeTrue(Build.VERSION.SDK_INT < Build.VERSION_CODES.CINNAMON_BUN)
        var requestCount = 0
        lateinit var button: LocationButton
        lateinit var expectedText: String
        lateinit var packageName: String
        activityRule.scenario.onActivity { activity ->
            packageName = activity.packageName
            expectedText = activity.getString(R.string.location_button_precise_location)
            button =
                LocationButton(activity).apply {
                    setOnRequestPermissionsListener { requestCount++ }
                }
            activity.setContentView(FrameLayout(activity).apply { addView(button) })
        }
        instrumentation.waitForIdleSync()

        activityRule.scenario.onActivity { _ ->
            assertThat(button.localButtonView.importantForAccessibility)
                .isEqualTo(View.IMPORTANT_FOR_ACCESSIBILITY_NO)
            assertThat(button.localButtonView.isImportantForAccessibility).isFalse()

            val info = button.createAccessibilityNodeInfo()
            assertThat(info.className.toString()).isEqualTo(Button::class.java.name)
            assertThat(info.text?.toString()).isEqualTo(expectedText)
            assertThat(info.contentDescription).isNull()
            assertThat(info.isImportantForAccessibility).isTrue()
            assertThat(info.isClickable).isTrue()
            assertThat(info.isFocusable).isTrue()
            assertThat(info.isEnabled).isTrue()
            assertThat(AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK in info.actionList)
                .isTrue()
            assertThat(info.childCount).isEqualTo(0)
        }

        val uiAutomation = instrumentation.uiAutomation
        val rootNode = waitForAppRootNode(uiAutomation, packageName)
        val buttonNodes = collectNodesByClassName(rootNode, Button::class.java.name)
        assertThat(buttonNodes).hasSize(1)
        val buttonNode = buttonNodes.single()
        for (index in 0..<buttonNode.childCount) {
            val child = checkNotNull(buttonNode.getChild(index))
            assertThat(child.isImportantForAccessibility).isFalse()
            assertThat(child.isClickable).isFalse()
            assertThat(child.text).isNull()
        }

        val matchedNodes = rootNode.findAccessibilityNodeInfosByText(expectedText)
        assertThat(matchedNodes).hasSize(1)
        val matchedNode = matchedNodes.single()
        assertThat(matchedNode.className.toString()).isEqualTo(Button::class.java.name)
        assertThat(matchedNode.isClickable).isTrue()
        assertThat(AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK in matchedNode.actionList)
            .isTrue()

        val clickedEvent =
            uiAutomation.executeAndWaitForEvent(
                {
                    assertThat(matchedNode.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                        .isTrue()
                },
                { event ->
                    event.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED &&
                        event.packageName?.toString() == packageName
                },
                TIMEOUT_MILLIS,
            )
        instrumentation.waitForIdleSync()

        assertThat(requestCount).isEqualTo(1)
        assertThat(clickedEvent.className?.toString()).isEqualTo(Button::class.java.name)
        assertThat(clickedEvent.text.map { it.toString() }).containsExactly(expectedText)
    }

    @Test
    public fun testLocalAccessibilityVariants() {
        assumeTrue(Build.VERSION.SDK_INT < Build.VERSION_CODES.CINNAMON_BUN)
        lateinit var button: LocationButton
        lateinit var defaultText: String
        lateinit var packageName: String
        activityRule.scenario.onActivity { activity ->
            packageName = activity.packageName
            defaultText = activity.getString(R.string.location_button_precise_location)
            button = LocationButton(activity).apply { setTextType(LocationButton.TEXT_TYPE_NONE) }
            activity.setContentView(FrameLayout(activity).apply { addView(button) })
        }
        instrumentation.waitForIdleSync()

        // 1. Icon-only (TEXT_TYPE_NONE): info.text stays null (not ""), and event text is empty.
        activityRule.scenario.onActivity { _ ->
            val info = button.createAccessibilityNodeInfo()
            assertThat(info.text).isNull()
            val event = createAccessibilityEvent(AccessibilityEvent.TYPE_VIEW_CLICKED)
            button.onPopulateAccessibilityEvent(event)
            assertThat(event.text).isEmpty()
        }
        val uiAutomation = instrumentation.uiAutomation
        assertThat(
                waitForAppRootNode(uiAutomation, packageName)
                    .findAccessibilityNodeInfosByText(defaultText)
            )
            .isEmpty()

        // 2. Visible text + custom contentDescription: both are exposed without duplicate matches.
        activityRule.scenario.onActivity { _ ->
            button.setTextType(LocationButton.TEXT_TYPE_PRECISE_LOCATION)
            button.contentDescription = "Allow precise GPS"
            val info = button.createAccessibilityNodeInfo()
            assertThat(info.contentDescription?.toString()).isEqualTo("Allow precise GPS")
            assertThat(info.text?.toString()).isEqualTo(defaultText)
        }
        instrumentation.waitForIdleSync()

        val rootWithDescription = waitForAppRootNode(uiAutomation, packageName)
        assertThat(rootWithDescription.findAccessibilityNodeInfosByText("precise")).hasSize(1)
        val byDescription =
            rootWithDescription.findAccessibilityNodeInfosByText("Allow precise GPS")
        assertThat(byDescription).hasSize(1)
        assertThat(byDescription.single().isClickable).isTrue()

        // 3. Caller AccessibilityDelegate setting custom info.text is preserved.
        activityRule.scenario.onActivity { _ ->
            button.accessibilityDelegate =
                object : View.AccessibilityDelegate() {
                    override fun onInitializeAccessibilityNodeInfo(
                        host: View,
                        info: AccessibilityNodeInfo,
                    ) {
                        super.onInitializeAccessibilityNodeInfo(host, info)
                        info.text = "Custom delegate label"
                    }
                }
            assertThat(button.createAccessibilityNodeInfo().text?.toString())
                .isEqualTo("Custom delegate label")
            button.accessibilityDelegate = null
        }

        // 4. android:textAllCaps="true" exposes uppercase transformed text, and disabled state
        // blocks ACTION_CLICK.
        var disabledClickCount = 0
        lateinit var allCapsButton: LocationButton
        activityRule.scenario.onActivity { activity ->
            allCapsButton =
                LocationButton(
                        activity,
                        null,
                        0,
                        TestR.style.Widget_AndroidXCore_LocationButton_Test_AllCaps,
                    )
                    .apply { setOnRequestPermissionsListener { disabledClickCount++ } }
            activity.setContentView(FrameLayout(activity).apply { addView(allCapsButton) })
        }
        instrumentation.waitForIdleSync()

        val expectedUpper = defaultText.uppercase(Locale.getDefault())
        activityRule.scenario.onActivity { _ ->
            assertThat(allCapsButton.localButtonView.text.toString()).isEqualTo(defaultText)
            assertThat(allCapsButton.createAccessibilityNodeInfo().text?.toString())
                .isEqualTo(expectedUpper)
            val event = createAccessibilityEvent(AccessibilityEvent.TYPE_VIEW_CLICKED)
            allCapsButton.onPopulateAccessibilityEvent(event)
            assertThat(event.text.map { it.toString() }).containsExactly(expectedUpper)
        }
        assertThat(
                waitForAppRootNode(uiAutomation, packageName)
                    .findAccessibilityNodeInfosByText(defaultText)
            )
            .hasSize(1)

        activityRule.scenario.onActivity { _ ->
            allCapsButton.isEnabled = false
            val disabledInfo = allCapsButton.createAccessibilityNodeInfo()
            assertThat(disabledInfo.isEnabled).isFalse()
            assertThat(
                    AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK in
                        disabledInfo.actionList
                )
                .isFalse()
            assertThat(
                    allCapsButton.performAccessibilityAction(
                        AccessibilityNodeInfo.ACTION_CLICK,
                        null,
                    )
                )
                .isFalse()
        }
        instrumentation.waitForIdleSync()

        val disabledNode =
            waitForAppRootNode(uiAutomation, packageName)
                .findAccessibilityNodeInfosByText(defaultText)
                .single()
        assertThat(disabledNode.performAction(AccessibilityNodeInfo.ACTION_CLICK)).isFalse()
        assertThat(disabledClickCount).isEqualTo(0)
    }

    @Test
    public fun testLocalAccessibilityLiveLabelUpdatesEvictCache() {
        assumeTrue(Build.VERSION.SDK_INT < Build.VERSION_CODES.CINNAMON_BUN)
        lateinit var button: LocationButton
        lateinit var useText: String
        lateinit var shareText: String
        lateinit var nearMyText: String
        lateinit var packageName: String
        activityRule.scenario.onActivity { activity ->
            packageName = activity.packageName
            useText = activity.getString(R.string.location_button_use_precise_location)
            shareText = activity.getString(R.string.location_button_share_precise_location)
            nearMyText = activity.getString(R.string.location_button_near_my_precise_location)
            val density = activity.resources.displayMetrics.density
            val fixedWidthPx = (320 * density).toInt()
            val fixedHeightPx = (64 * density).toInt()
            button =
                LocationButton(activity).apply {
                    setTextType(LocationButton.TEXT_TYPE_USE_PRECISE_LOCATION)
                }
            activity.setContentView(
                FrameLayout(activity).apply {
                    addView(button, FrameLayout.LayoutParams(fixedWidthPx, fixedHeightPx))
                }
            )
        }
        instrumentation.waitForIdleSync()

        val uiAutomation = instrumentation.uiAutomation
        // Seed AccessibilityCache with LocationButton's initial node.
        val initialRoot = waitForAppRootNode(uiAutomation, packageName)
        assertThat(initialRoot.findAccessibilityNodeInfosByText(useText)).hasSize(1)

        // Updating textType inside fixed bounds must emit CONTENT_CHANGE_TYPE_TEXT and evict the
        // stale label from AccessibilityCache.
        uiAutomation.executeAndWaitForEvent(
            {
                activityRule.scenario.onActivity { _ ->
                    button.setTextType(LocationButton.TEXT_TYPE_SHARE_PRECISE_LOCATION)
                }
            },
            { event ->
                event.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED &&
                    (event.contentChangeTypes and AccessibilityEvent.CONTENT_CHANGE_TYPE_TEXT) !=
                        0 &&
                    event.packageName?.toString() == packageName
            },
            TIMEOUT_MILLIS,
        )
        instrumentation.waitForIdleSync()

        val updatedRoot = waitForAppRootNode(uiAutomation, packageName)
        assertThat(updatedRoot.findAccessibilityNodeInfosByText(useText)).isEmpty()
        val shareNodes = updatedRoot.findAccessibilityNodeInfosByText(shareText)
        assertThat(shareNodes).hasSize(1)
        assertThat(shareNodes.single().text?.toString()).isEqualTo(shareText)

        // Second live update to another label within the same fixed bounds.
        uiAutomation.executeAndWaitForEvent(
            {
                activityRule.scenario.onActivity { _ ->
                    button.setTextType(LocationButton.TEXT_TYPE_NEAR_MY_PRECISE_LOCATION)
                }
            },
            { event ->
                event.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED &&
                    (event.contentChangeTypes and AccessibilityEvent.CONTENT_CHANGE_TYPE_TEXT) !=
                        0 &&
                    event.packageName?.toString() == packageName
            },
            TIMEOUT_MILLIS,
        )
        instrumentation.waitForIdleSync()

        val secondUpdatedRoot = waitForAppRootNode(uiAutomation, packageName)
        assertThat(secondUpdatedRoot.findAccessibilityNodeInfosByText(shareText)).isEmpty()
        val nearMyNodes = secondUpdatedRoot.findAccessibilityNodeInfosByText(nearMyText)
        assertThat(nearMyNodes).hasSize(1)
        assertThat(nearMyNodes.single().text?.toString()).isEqualTo(nearMyText)
    }

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.CINNAMON_BUN)
    public fun testRemoteAccessibilityHidesLocalButtonBeforeAndAfterSessionOpens() {
        var openPendingSession: (() -> Unit)? = null
        val provider =
            object : TestLocationButtonProvider(instrumentation.targetContext) {
                override fun openSession(
                    activity: Activity,
                    hostToken: IBinder,
                    displayId: Int,
                    request: LocationButtonRequest,
                    executor: Executor,
                    client: LocationButtonClient,
                ) {
                    openPendingSession = {
                        super.openSession(activity, hostToken, displayId, request, executor, client)
                    }
                }
            }

        lateinit var button: LocationButton
        lateinit var defaultText: String
        lateinit var packageName: String
        activityRule.scenario.onActivity { activity ->
            packageName = activity.packageName
            defaultText = activity.getString(R.string.location_button_precise_location)
            button = LocationButton(activity).apply { setLocationButtonProvider(provider) }
            activity.setContentView(FrameLayout(activity).apply { addView(button) })
        }
        instrumentation.waitForIdleSync()
        assertThat(waitUntilOnMainThread { openPendingSession != null }).isTrue()

        // Before onSessionOpened: localButtonView is still visible visually, but neither
        // localButtonView nor LocationButton exposes an interactive or searchable local Button.
        activityRule.scenario.onActivity { _ ->
            assertThat(button.isLocalButtonVisible).isTrue()
            assertThat(button.localButtonView.importantForAccessibility)
                .isEqualTo(View.IMPORTANT_FOR_ACCESSIBILITY_NO)
            assertThat(button.localButtonView.isImportantForAccessibility).isFalse()
            assertThat(button.isClickable).isFalse()
            assertThat(button.isFocusable).isFalse()
            assertThat(button.isImportantForAccessibility).isFalse()
            assertThat(button.createAccessibilityNodeInfo().text).isNull()
            val outViews = ArrayList<View>()
            button.findViewsWithText(outViews, defaultText, View.FIND_VIEWS_WITH_TEXT)
            assertThat(outViews).isEmpty()
        }

        val uiAutomation = instrumentation.uiAutomation
        assertThat(
                waitForAppRootNode(uiAutomation, packageName)
                    .findAccessibilityNodeInfosByText(defaultText)
            )
            .isEmpty()

        // Complete opening the remote session and verify localButtonView remains unexposed.
        openPendingSession?.invoke()
        assertThat(waitUntilOnMainThread { button.isRemoteSessionActive }).isTrue()

        activityRule.scenario.onActivity { _ ->
            assertThat(button.isLocalButtonVisible).isFalse()
            assertThat(button.localButtonView.isImportantForAccessibility).isFalse()
            assertThat(button.isImportantForAccessibility).isFalse()
        }
        assertThat(
                waitForAppRootNode(uiAutomation, packageName)
                    .findAccessibilityNodeInfosByText(defaultText)
            )
            .isEmpty()
    }

    private fun waitForAppRootNode(
        uiAutomation: UiAutomation,
        packageName: String,
    ): AccessibilityNodeInfo {
        val deadline = SystemClock.uptimeMillis() + TIMEOUT_MILLIS
        while (SystemClock.uptimeMillis() < deadline) {
            val root = uiAutomation.rootInActiveWindow
            if (root != null && root.packageName?.toString() == packageName) {
                return root
            }
            SystemClock.sleep(POLL_INTERVAL_MILLIS)
        }
        return checkNotNull(uiAutomation.rootInActiveWindow) {
            "Timed out waiting for active window root node for $packageName"
        }
    }

    private fun collectNodesByClassName(
        node: AccessibilityNodeInfo?,
        targetClassName: String,
    ): List<AccessibilityNodeInfo> {
        if (node == null) {
            return emptyList()
        }
        val matches = ArrayList<AccessibilityNodeInfo>()
        if (node.className?.toString() == targetClassName) {
            matches.add(node)
        }
        for (index in 0..<node.childCount) {
            matches.addAll(collectNodesByClassName(node.getChild(index), targetClassName))
        }
        return matches
    }

    private fun createAccessibilityEvent(eventType: Int): AccessibilityEvent =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            AccessibilityEvent(eventType)
        } else {
            @Suppress("DEPRECATION") AccessibilityEvent.obtain(eventType)
        }

    @Test
    public fun testLocalButtonHasNoElevationWhilePressed() {
        assumeTrue(Build.VERSION.SDK_INT < Build.VERSION_CODES.CINNAMON_BUN)
        lateinit var button: LocationButton
        activityRule.scenario.onActivity { activity ->
            button = LocationButton(activity)
            activity.setContentView(FrameLayout(activity).apply { addView(button) })
        }
        instrumentation.waitForIdleSync()

        activityRule.scenario.onActivity {
            val localButton = button.localButtonView
            assertThat(localButton.stateListAnimator).isNull()
            assertThat(localButton.elevation).isEqualTo(0f)
            assertThat(localButton.translationZ).isEqualTo(0f)

            button.isPressed = true
            localButton.jumpDrawablesToCurrentState()
            assertThat(localButton.elevation).isEqualTo(0f)
            assertThat(localButton.translationZ).isEqualTo(0f)
        }
    }

    @Test
    public fun testLargePaddingDisablesClipToPadding() {
        activityRule.scenario.onActivity { activity ->
            val density = activity.resources.displayMetrics.density
            val largePaddingPx = (16 * density).toInt()
            val button =
                LocationButton(activity).apply {
                    setPadding(largePaddingPx, largePaddingPx, largePaddingPx, largePaddingPx)
                }
            val wrapSpec = MeasureSpec.makeMeasureSpec(10000, MeasureSpec.AT_MOST)
            button.measure(wrapSpec, wrapSpec)
            button.layout(0, 0, button.measuredWidth, button.measuredHeight)

            assertThat(button.clipToPadding).isFalse()
            assertThat(button.localButtonView.left).isEqualTo(button.safePaddingLeft)
            assertThat(button.localButtonView.left).isLessThan(largePaddingPx)
            assertThat(button.localButtonView.top).isEqualTo(button.safePaddingTop)
            assertThat(button.localButtonView.top).isLessThan(largePaddingPx)
        }
    }

    @Test
    public fun testTapOnPaddingRequestsPermissions() {
        assumeTrue(Build.VERSION.SDK_INT < Build.VERSION_CODES.CINNAMON_BUN)
        var requestCount = 0
        lateinit var button: LocationButton
        activityRule.scenario.onActivity { activity ->
            val density = activity.resources.displayMetrics.density
            val sizePx = (48 * density).toInt()
            val paddingPx = (8 * density).toInt()
            button =
                LocationButton(activity).apply {
                    setPadding(paddingPx, paddingPx, paddingPx, paddingPx)
                    setOnRequestPermissionsListener { requestCount++ }
                }
            activity.setContentView(FrameLayout(activity).apply { addView(button, sizePx, sizePx) })
        }
        instrumentation.waitForIdleSync()

        activityRule.scenario.onActivity { _ ->
            // Tap inside the top padding, outside the local button.
            val x = button.width / 2f
            val y = button.safePaddingTop / 2f
            assertThat(y).isLessThan(button.localButtonView.top.toFloat())
            val downTime = SystemClock.uptimeMillis()
            for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                val event =
                    MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), action, x, y, 0)
                button.dispatchTouchEvent(event)
                event.recycle()
            }
        }
        instrumentation.waitForIdleSync()

        // Like a platform Button, the whole view is the touch target, padding included.
        assertThat(requestCount).isEqualTo(1)
    }

    @Test
    public fun testStrokeDoesNotChangeLocalButtonPadding() {
        activityRule.scenario.onActivity { activity ->
            val strokeWidth = (3 * activity.resources.displayMetrics.density).roundToInt()
            val wrapSpec = MeasureSpec.makeMeasureSpec(10000, MeasureSpec.AT_MOST)
            val plainButton = LocationButton(activity)
            val strokedBeforeMeasureButton =
                LocationButton(activity).apply {
                    setStrokeColor(Color.BLACK)
                    setStrokeWidth(strokeWidth)
                }
            // A stroke set after the button was measured replaces its background, whose padding
            // must not replace the Material 3 padding either.
            val strokedAfterMeasureButton = LocationButton(activity)

            plainButton.measure(wrapSpec, wrapSpec)
            strokedBeforeMeasureButton.measure(wrapSpec, wrapSpec)
            strokedAfterMeasureButton.measure(wrapSpec, wrapSpec)
            strokedAfterMeasureButton.setStrokeColor(Color.BLACK)
            strokedAfterMeasureButton.setStrokeWidth(strokeWidth)
            strokedAfterMeasureButton.measure(wrapSpec, wrapSpec)

            // The stroke is drawn over the padding, so it changes neither the padding nor the size.
            val plainLocalButton = plainButton.localButtonView
            for (strokedButton in listOf(strokedBeforeMeasureButton, strokedAfterMeasureButton)) {
                val strokedLocalButton = strokedButton.localButtonView
                assertThat(strokedLocalButton.paddingStart).isEqualTo(plainLocalButton.paddingStart)
                assertThat(strokedLocalButton.paddingEnd).isEqualTo(plainLocalButton.paddingEnd)
                assertThat(strokedLocalButton.paddingTop).isEqualTo(plainLocalButton.paddingTop)
                assertThat(strokedButton.measuredWidth).isEqualTo(plainButton.measuredWidth)
            }
        }
    }

    @Test
    public fun testWrapContentLocalButtonIsAsWideAsSystemLabel() {
        activityRule.scenario.onActivity { activity ->
            val button = LocationButton(activity)
            val wrapSpec = MeasureSpec.makeMeasureSpec(10000, MeasureSpec.AT_MOST)
            button.measure(wrapSpec, wrapSpec)

            // Compose, which draws the system button, lays letter-spaced text out a pixel wider
            // than TextView measures it, so the local button must leave that pixel too.
            val localButton = button.localButtonView
            val textWidth =
                localButton.measuredWidth -
                    localButton.compoundPaddingLeft -
                    localButton.compoundPaddingRight
            val measuredTextWidth = ceil(localButton.layout.getLineWidth(0)).toInt()
            assertThat(textWidth).isEqualTo(measuredTextWidth + 1)
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    public fun testLocalButtonLetterSpacingFollowsNonLinearFontScale() {
        activityRule.scenario.onActivity { activity ->
            val context = activity.withConfiguration { fontScale = 2f }
            val density = context.resources.displayMetrics.density
            val button = LocationButton(context)
            // 56 dp inside the padding gives the medium size, whose label has 0.2 sp tracking.
            val heightPx =
                (56 * density).roundToInt() + button.safePaddingTop + button.safePaddingBottom
            button.measure(
                MeasureSpec.makeMeasureSpec(10000, MeasureSpec.AT_MOST),
                MeasureSpec.makeMeasureSpec(heightPx, MeasureSpec.EXACTLY),
            )

            // Like Compose, scale both 0.2 sp and the 16 sp text size with the non-linear font
            // scale: at 2.0 they become 0.4 dp and 28 dp.
            assertThat(button.localButtonView.letterSpacing).isWithin(0.0001f).of(0.4f / 28f)
        }
    }

    @Test
    public fun testLargeFontLocalButtonDoesNotClipText() {
        activityRule.scenario.onActivity { activity ->
            val context = activity.withConfiguration { fontScale = 2f }
            val density = context.resources.displayMetrics.density
            val button = LocationButton(context)
            // 48 dp inside the padding gives the small size, whose 14 sp label is about 30 dp high
            // at this font scale.
            val heightPx =
                (48 * density).roundToInt() + button.safePaddingTop + button.safePaddingBottom
            button.measure(
                MeasureSpec.makeMeasureSpec(10000, MeasureSpec.AT_MOST),
                MeasureSpec.makeMeasureSpec(heightPx, MeasureSpec.EXACTLY),
            )
            button.layout(0, 0, button.measuredWidth, button.measuredHeight)

            // Like the system button, leave the whole height to the text, so that it isn't clipped.
            val localButton = button.localButtonView
            val textBoxHeight =
                localButton.height - localButton.paddingTop - localButton.paddingBottom
            assertThat(localButton.layout.height).isAtMost(textBoxHeight)
        }
    }

    @Test
    public fun testIconOnlyLocalButtonHasNoRoomForLabel() {
        activityRule.scenario.onActivity { activity ->
            val button = LocationButton(activity)
            val sizePx = (48 * activity.resources.displayMetrics.density).roundToInt()
            val sizeSpec = MeasureSpec.makeMeasureSpec(sizePx, MeasureSpec.EXACTLY)
            button.measure(sizeSpec, sizeSpec)
            button.layout(0, 0, sizePx, sizePx)

            // A 48 dp button only shows the icon, so it leaves no room for the label, like the
            // system button.
            val localButton = button.localButtonView
            val textWidth =
                localButton.width - localButton.totalPaddingLeft - localButton.totalPaddingRight
            assertThat(textWidth).isEqualTo(0)
        }
    }

    @Test
    public fun testIconOnlyLocalButtonDrawsNoLabel() {
        activityRule.scenario.onActivity { activity ->
            val sizePx = (48 * activity.resources.displayMetrics.density).roundToInt()
            val sizeSpec = MeasureSpec.makeMeasureSpec(sizePx, MeasureSpec.EXACTLY)
            val labelPixelCounts =
                listOf("en-US", "ar").associateWith { languageTags ->
                    val button =
                        LocationButton(activity).apply {
                            locales = LocaleList.forLanguageTags(languageTags)
                            setBackgroundColor(Color.TRANSPARENT)
                            setIconTint(Color.BLUE)
                            setTextColor(Color.RED)
                        }
                    button.measure(sizeSpec, sizeSpec)
                    button.layout(0, 0, sizePx, sizePx)
                    val localButton = button.localButtonView
                    val bitmap =
                        Bitmap.createBitmap(
                            localButton.width,
                            localButton.height,
                            Bitmap.Config.ARGB_8888,
                        )
                    localButton.draw(Canvas(bitmap))
                    val pixels = IntArray(bitmap.width * bitmap.height)
                    bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
                    // Only the label is red.
                    pixels.count { Color.red(it) > 0 }
                }

            // TextView draws a left-to-right label from the start of its room, and a right-to-left
            // one from the end, so check that neither shows.
            assertThat(labelPixelCounts).containsExactly("en-US", 0, "ar", 0)
        }
    }

    @Test
    public fun testExtraSmallLocalButtonHasSystemPadding() {
        activityRule.scenario.onActivity { activity ->
            val density = activity.resources.displayMetrics.density
            val button = LocationButton(activity)
            // 32 dp inside the padding gives the extra-small size.
            val heightPx =
                (32 * density).roundToInt() + button.safePaddingTop + button.safePaddingBottom
            button.measure(
                MeasureSpec.makeMeasureSpec(10000, MeasureSpec.AT_MOST),
                MeasureSpec.makeMeasureSpec(heightPx, MeasureSpec.EXACTLY),
            )

            // Like Compose's ExtraSmallContentPadding and ExtraSmallIconSpacing, which the system
            // button uses.
            val localButton = button.localButtonView
            assertThat(localButton.paddingStart).isEqualTo((12 * density).roundToInt())
            assertThat(localButton.paddingEnd).isEqualTo((12 * density).roundToInt())
            assertThat(localButton.compoundDrawablePadding).isEqualTo((4 * density).roundToInt())
        }
    }

    @Test
    public fun testWrapContentLocalButtonPressedCornerRadiusMatchesSystemButton() {
        activityRule.scenario.onActivity { activity ->
            // At 213 dpi, 48 dp rounds to 64 px like SystemUI rounds it, so a wrap_content
            // button is 48.08 dp high. The system button gets that height and uses the
            // 12 dp pressed radius above 48 dp.
            val context = activity.withConfiguration { densityDpi = 213 }
            val density = context.resources.displayMetrics.density
            val button = LocationButton(context)
            val wrapSpec = MeasureSpec.makeMeasureSpec(10000, MeasureSpec.AT_MOST)
            button.measure(wrapSpec, wrapSpec)

            val localButton = button.localButtonView
            button.isPressed = true
            val pressedBackground = localButton.background.current as GradientDrawable
            assertThat((pressedBackground.cornerRadius / density).roundToInt()).isEqualTo(12)
        }
    }

    private fun Context.withConfiguration(update: Configuration.() -> Unit): Context {
        // Read the configuration before creating the wrapper: reading the wrapper's resources
        // would prevent it from applying the override. Use the app's theme: without one, older
        // platforms use their default theme, which lacks attributes the button's style refers to.
        val configuration = Configuration(resources.configuration).apply(update)
        return ContextThemeWrapper(this, applicationInfo.theme).apply {
            applyOverrideConfiguration(configuration)
        }
    }

    @Test
    public fun testLocalButtonPressedCornerRadiusMatchesSystemButton() {
        activityRule.scenario.onActivity { activity ->
            val density = activity.resources.displayMetrics.density
            val widthSpec = MeasureSpec.makeMeasureSpec(10000, MeasureSpec.AT_MOST)
            // Compose's ButtonDefaults.shapesFor(), which the system button uses, switches the
            // pressed shape halfway between the container heights: 8 dp up to 48 dp, 12 dp up to
            // 76 dp and 16 dp above. Keys are heights inside the padding, values are radii, in dp.
            val expectedRadii = mapOf(44 to 8, 52 to 12, 72 to 12, 80 to 16)
            val pressedRadii =
                expectedRadii.keys.associateWith { heightDp ->
                    val button = LocationButton(activity)
                    val heightPx =
                        (heightDp * density).roundToInt() +
                            button.safePaddingTop +
                            button.safePaddingBottom
                    button.measure(
                        widthSpec,
                        MeasureSpec.makeMeasureSpec(heightPx, MeasureSpec.EXACTLY),
                    )
                    val localButton = button.localButtonView
                    button.isPressed = true
                    val pressedBackground = localButton.background.current as GradientDrawable
                    (pressedBackground.cornerRadius / density).roundToInt()
                }

            assertThat(pressedRadii).isEqualTo(expectedRadii)
        }
    }

    @Test
    public fun testCornerRadiusSetAfterLayoutReachesLocalButton() {
        lateinit var button: LocationButton
        activityRule.scenario.onActivity { activity ->
            // No style, so android:maxLines is unset. Otherwise setMaxLines() would request a
            // layout by itself.
            button =
                LocationButton(activity, null, 0, 0).apply {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN) {
                        setLocationButtonProvider(TestLocationButtonProvider.create())
                    }
                }
            activity.setContentView(FrameLayout(activity).apply { addView(button) })
        }
        instrumentation.waitForIdleSync()

        activityRule.scenario.onActivity { _ -> button.setCornerRadius(2f) }
        instrumentation.waitForIdleSync()

        activityRule.scenario.onActivity { _ ->
            assertThat((button.localButtonView.background.current as GradientDrawable).cornerRadius)
                .isEqualTo(2f)
        }

        // Set the pressed radius on its own, so that only its change can request the layout.
        activityRule.scenario.onActivity { _ -> button.setPressedCornerRadius(3f) }
        instrumentation.waitForIdleSync()

        activityRule.scenario.onActivity { _ ->
            val localButton = button.localButtonView
            button.isPressed = true
            assertThat((localButton.background.current as GradientDrawable).cornerRadius)
                .isEqualTo(3f)
        }
    }

    /** Polls [condition] on the main thread until it's true or the timeout passes. */
    private fun waitUntilOnMainThread(condition: () -> Boolean): Boolean {
        val deadline = SystemClock.uptimeMillis() + TIMEOUT_MILLIS
        while (SystemClock.uptimeMillis() < deadline) {
            var isConditionMet = false
            instrumentation.runOnMainSync { isConditionMet = condition() }
            if (isConditionMet) {
                return true
            }
            SystemClock.sleep(POLL_INTERVAL_MILLIS)
        }
        return false
    }

    private companion object {
        private const val VIRTUAL_DISPLAY_WIDTH = 800
        private const val VIRTUAL_DISPLAY_HEIGHT = 600
        private const val VIRTUAL_DISPLAY_DENSITY_DPI = 160
        private const val TIMEOUT_MILLIS = 5_000L
        private const val POLL_INTERVAL_MILLIS = 100L
        private const val CHANGED_WIDTH_PX = 600
        private const val CHANGED_HEIGHT_PX = 200
    }
}

/** A [LocationButtonSession] that records whether it was attached to a surface and closed. */
@RequiresApi(Build.VERSION_CODES.CINNAMON_BUN)
private class RecordingLocationButtonSession(context: Context, display: Display) :
    LocationButtonSession {
    private val host =
        SurfaceControlViewHost(context, display, null as InputTransferToken?).apply {
            setView(View(context), /* width= */ 1, /* height= */ 1)
        }

    var isClosed = false
        private set

    var isSurfacePackageRequested = false
        private set

    override fun close() {
        isClosed = true
        host.release()
    }

    override fun getSurfacePackage(): SurfaceControlViewHost.SurfacePackage {
        isSurfacePackageRequested = true
        return checkNotNull(host.surfacePackage)
    }

    override fun resize(width: Int, height: Int) {}

    override fun setPadding(left: Int, top: Int, right: Int, bottom: Int) {}

    override fun changeConfiguration(configuration: Configuration) {}

    override fun setCornerRadius(radius: Float) {}

    override fun setPressedCornerRadius(radius: Float) {}

    override fun setTextColor(color: Int) {}

    override fun setBackgroundColor(color: Int) {}

    override fun setIconTint(color: Int) {}

    override fun setStrokeColor(color: Int) {}

    override fun setStrokeWidth(width: Int) {}

    override fun setTextType(textType: Int) {}
}
