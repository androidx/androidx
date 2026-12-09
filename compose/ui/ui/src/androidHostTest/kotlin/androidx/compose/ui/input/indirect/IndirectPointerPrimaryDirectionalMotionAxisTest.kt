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

package androidx.compose.ui.input.indirect

import android.content.Context
import android.content.ContextWrapper
import android.hardware.input.InputManager
import android.os.Build
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Recomposer
import androidx.compose.ui.ComposeUiFlags
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ExperimentalMediaQueryApi
import androidx.compose.ui.input.pointer.MotionEventAdapter
import androidx.compose.ui.platform.AndroidComposeView
import androidx.compose.ui.platform.ComposeViewContext
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import kotlin.coroutines.EmptyCoroutineContext
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.InputDeviceBuilder
import org.robolectric.shadows.ShadowInputEvent
import org.robolectric.shadows.ShadowInputManager
import org.robolectric.util.ReflectionHelpers

@RunWith(RobolectricTestRunner::class)
@Config(
    manifest = Config.NONE,
    sdk = [Build.VERSION_CODES.CINNAMON_BUN],
    shadows = [RecordingShadowInputManager::class, TestShadowViewBehavior::class],
)
class IndirectPointerPrimaryDirectionalMotionAxisTest {

    private lateinit var context: Context
    private lateinit var inputManager: InputManager
    private lateinit var shadowInputManager: RecordingShadowInputManager
    private val registeredDevices = mutableMapOf<Int, InputDevice>()
    private var savedMediaQueryFlag: Boolean? = null

    @Before
    fun setUp() {
        registeredDevices.clear()
        context = ApplicationProvider.getApplicationContext()
        inputManager = context.getSystemService(Context.INPUT_SERVICE) as InputManager
        shadowInputManager = Shadow.extract(inputManager)
    }

    @OptIn(ExperimentalComposeUiApi::class)
    @After
    fun tearDown() {
        registeredDevices.clear()
        savedMediaQueryFlag?.let { ComposeUiFlags.isMediaQueryIntegrationEnabled = it }
    }

    private fun withSdkIntFull(sdkIntFull: Int, block: () -> Unit) {
        val original = Build.VERSION.SDK_INT_FULL
        try {
            ReflectionHelpers.setStaticField(Build.VERSION::class.java, "SDK_INT_FULL", sdkIntFull)
            block()
        } finally {
            ReflectionHelpers.setStaticField(Build.VERSION::class.java, "SDK_INT_FULL", original)
        }
    }

    private fun registerTouchNavDevice(
        deviceId: Int,
        xRange: Float? = null,
        yRange: Float? = null,
    ) {
        val builder =
            InputDeviceBuilder.newBuilder()
                .setId(deviceId)
                .setSources(InputDevice.SOURCE_TOUCH_NAVIGATION)
        if (xRange != null) {
            builder.addMotionRange(
                MotionEvent.AXIS_X,
                InputDevice.SOURCE_TOUCH_NAVIGATION,
                0f,
                xRange,
                0f,
                0f,
                1f,
            )
        }
        if (yRange != null) {
            builder.addMotionRange(
                MotionEvent.AXIS_Y,
                InputDevice.SOURCE_TOUCH_NAVIGATION,
                0f,
                yRange,
                0f,
                0f,
                1f,
            )
        }
        val device = builder.build()
        shadowInputManager.addInputDevice(device)
        registeredDevices[deviceId] = device
    }

    @Suppress("NewApi")
    private fun createViewBehavior(
        hasPrimaryAxis: Boolean,
        primaryAxis: Int = 0,
    ): Pair<InputDevice.ViewBehavior, TestShadowViewBehavior> {
        val behavior = Shadow.newInstanceOf(InputDevice.ViewBehavior::class.java)
        val shadow = Shadow.extract<TestShadowViewBehavior>(behavior)
        shadow.hasPrimaryAxis = hasPrimaryAxis
        shadow.primaryAxis = primaryAxis
        return behavior to shadow
    }

    private fun obtainTouchNavMotionEvent(
        deviceId: Int = 42,
        action: Int = MotionEvent.ACTION_DOWN,
        eventTime: Long = 100L,
        pointerCount: Int = 1,
    ): MotionEvent {
        val properties =
            Array(pointerCount) { index ->
                MotionEvent.PointerProperties().apply {
                    id = index
                    toolType = MotionEvent.TOOL_TYPE_FINGER
                }
            }
        val coords =
            Array(pointerCount) { index ->
                MotionEvent.PointerCoords().apply {
                    x = 10f * (index + 1)
                    y = 20f * (index + 1)
                }
            }
        return MotionEvent.obtain(
                /* downTime = */ 0L,
                /* eventTime = */ eventTime,
                /* action = */ action,
                /* pointerCount = */ pointerCount,
                /* pointerProperties = */ properties,
                /* pointerCoords = */ coords,
                /* metaState = */ 0,
                /* buttonState = */ 0,
                /* xPrecision = */ 1f,
                /* yPrecision = */ 1f,
                /* deviceId = */ deviceId,
                /* edgeFlags = */ 0,
                /* source = */ InputDevice.SOURCE_TOUCH_NAVIGATION,
                /* flags = */ 0,
            )
            .also { event ->
                registeredDevices[deviceId]?.let { device ->
                    Shadow.extract<ShadowInputEvent>(event).setDevice(device)
                }
            }
    }

    @Test
    fun isPrimaryDirectionalMotionAxisApiAvailable_api37Minor1_returnsFalse() {
        withSdkIntFull(Build.VERSION_CODES_FULL.CINNAMON_BUN_1) {
            assertThat(isPrimaryDirectionalMotionAxisApiAvailable()).isFalse()
        }
    }

    @Test
    fun isPrimaryDirectionalMotionAxisApiAvailable_api37Minor2_returnsTrue() {
        withSdkIntFull(Build.VERSION_CODES_FULL.CINNAMON_BUN_2) {
            assertThat(isPrimaryDirectionalMotionAxisApiAvailable()).isTrue()
        }
    }

    @Test
    fun indirectScrollAxis_api37Minor1_skipsInputManagerAndUsesMotionRangeFallback() {
        registerTouchNavDevice(deviceId = 7, xRange = 6000f, yRange = 1000f)
        val (behavior, _) =
            createViewBehavior(hasPrimaryAxis = true, primaryAxis = MotionEvent.AXIS_Y)
        shadowInputManager.stubViewBehaviors[7] = behavior
        val motionEvent = obtainTouchNavMotionEvent(deviceId = 7)

        try {
            withSdkIntFull(Build.VERSION_CODES_FULL.CINNAMON_BUN_1) {
                val axis = indirectPrimaryDirectionalScrollAxis(motionEvent, inputManager)

                assertThat(axis).isEqualTo(IndirectPointerEventPrimaryDirectionalMotionAxis.X)
                assertThat(shadowInputManager.requestedViewBehaviorDeviceIds).isEmpty()
            }
        } finally {
            motionEvent.recycle()
        }
    }

    @Test
    fun indirectScrollAxis_api37Minor2_viewBehaviorAxisX_forwardsDeviceIdAndOverridesMotionRanges() {
        // Register conflicting Y-dominant MotionRanges to verify ViewBehavior takes precedence.
        registerTouchNavDevice(deviceId = 42, xRange = 1000f, yRange = 6000f)
        val (behavior, _) =
            createViewBehavior(hasPrimaryAxis = true, primaryAxis = MotionEvent.AXIS_X)
        shadowInputManager.stubViewBehaviors[42] = behavior
        val motionEvent = obtainTouchNavMotionEvent(deviceId = 42)

        try {
            withSdkIntFull(Build.VERSION_CODES_FULL.CINNAMON_BUN_2) {
                val axis = indirectPrimaryDirectionalScrollAxis(motionEvent, inputManager)

                assertThat(axis).isEqualTo(IndirectPointerEventPrimaryDirectionalMotionAxis.X)
                assertThat(shadowInputManager.requestedViewBehaviorDeviceIds).containsExactly(42)
            }
        } finally {
            motionEvent.recycle()
        }
    }

    @Test
    fun indirectScrollAxis_api37Minor2_viewBehaviorAxisY_returnsY() {
        registerTouchNavDevice(deviceId = 9, xRange = 6000f, yRange = 1000f)
        val (behavior, _) =
            createViewBehavior(hasPrimaryAxis = true, primaryAxis = MotionEvent.AXIS_Y)
        shadowInputManager.stubViewBehaviors[9] = behavior
        val motionEvent = obtainTouchNavMotionEvent(deviceId = 9)

        try {
            withSdkIntFull(Build.VERSION_CODES_FULL.CINNAMON_BUN_2) {
                val axis = indirectPrimaryDirectionalScrollAxis(motionEvent, inputManager)

                assertThat(axis).isEqualTo(IndirectPointerEventPrimaryDirectionalMotionAxis.Y)
                assertThat(shadowInputManager.requestedViewBehaviorDeviceIds).containsExactly(9)
            }
        } finally {
            motionEvent.recycle()
        }
    }

    @Test
    fun indirectScrollAxis_api37Minor2_viewBehaviorUnsupportedAxis_returnsNoneWithoutFallback() {
        // Even though MotionRanges would resolve to X, explicit AXIS_Z must return None.
        registerTouchNavDevice(deviceId = 42, xRange = 6000f, yRange = 1000f)
        val (behavior, _) =
            createViewBehavior(hasPrimaryAxis = true, primaryAxis = MotionEvent.AXIS_Z)
        shadowInputManager.stubViewBehaviors[42] = behavior
        val motionEvent = obtainTouchNavMotionEvent(deviceId = 42)

        try {
            withSdkIntFull(Build.VERSION_CODES_FULL.CINNAMON_BUN_2) {
                val axis = indirectPrimaryDirectionalScrollAxis(motionEvent, inputManager)

                assertThat(axis).isEqualTo(IndirectPointerEventPrimaryDirectionalMotionAxis.None)
                assertThat(shadowInputManager.requestedViewBehaviorDeviceIds).containsExactly(42)
            }
        } finally {
            motionEvent.recycle()
        }
    }

    @Test
    fun indirectScrollAxis_api37Minor2_hasPrimaryAxisFalse_fallsBackWithoutCallingGetter() {
        registerTouchNavDevice(deviceId = 42, xRange = 6000f, yRange = 1000f)
        val (behavior, shadowBehavior) = createViewBehavior(hasPrimaryAxis = false)
        shadowInputManager.stubViewBehaviors[42] = behavior
        val motionEvent = obtainTouchNavMotionEvent(deviceId = 42)

        try {
            withSdkIntFull(Build.VERSION_CODES_FULL.CINNAMON_BUN_2) {
                val axis = indirectPrimaryDirectionalScrollAxis(motionEvent, inputManager)

                assertThat(axis).isEqualTo(IndirectPointerEventPrimaryDirectionalMotionAxis.X)
                assertThat(shadowInputManager.requestedViewBehaviorDeviceIds).containsExactly(42)
                assertThat(shadowBehavior.getPrimaryAxisCallCount).isEqualTo(0)
            }
        } finally {
            motionEvent.recycle()
        }
    }

    @Test
    fun indirectScrollAxis_api37Minor2_nullViewBehavior_fallsBackToMotionRanges() {
        registerTouchNavDevice(deviceId = 42, xRange = 1000f, yRange = 6000f)
        shadowInputManager.stubViewBehaviors[42] = null
        val motionEvent = obtainTouchNavMotionEvent(deviceId = 42)

        try {
            withSdkIntFull(Build.VERSION_CODES_FULL.CINNAMON_BUN_2) {
                val axis = indirectPrimaryDirectionalScrollAxis(motionEvent, inputManager)

                assertThat(axis).isEqualTo(IndirectPointerEventPrimaryDirectionalMotionAxis.Y)
                assertThat(shadowInputManager.requestedViewBehaviorDeviceIds).containsExactly(42)
            }
        } finally {
            motionEvent.recycle()
        }
    }

    @Test
    fun motionEventAdapter_api37Minor2_forwardsInputManagerAndCachesPerGesture() {
        val (behavior, shadowBehavior) =
            createViewBehavior(hasPrimaryAxis = true, primaryAxis = MotionEvent.AXIS_X)
        shadowInputManager.stubViewBehaviors[11] = behavior

        val adapter = MotionEventAdapter()
        val down =
            obtainTouchNavMotionEvent(
                deviceId = 11,
                action = MotionEvent.ACTION_DOWN,
                eventTime = 10L,
            )
        val move1 =
            obtainTouchNavMotionEvent(
                deviceId = 11,
                action = MotionEvent.ACTION_MOVE,
                eventTime = 20L,
            )
        val move2 =
            obtainTouchNavMotionEvent(
                deviceId = 11,
                action = MotionEvent.ACTION_MOVE,
                eventTime = 30L,
            )
        val up =
            obtainTouchNavMotionEvent(
                deviceId = 11,
                action = MotionEvent.ACTION_UP,
                eventTime = 40L,
            )
        val moveAfterUp =
            obtainTouchNavMotionEvent(
                deviceId = 11,
                action = MotionEvent.ACTION_MOVE,
                eventTime = 50L,
            )
        val nextDown =
            obtainTouchNavMotionEvent(
                deviceId = 11,
                action = MotionEvent.ACTION_DOWN,
                eventTime = 60L,
            )

        try {
            withSdkIntFull(Build.VERSION_CODES_FULL.CINNAMON_BUN_2) {
                assertThat(
                        adapter
                            .convertToIndirectPointerEvent(down, inputManager)
                            ?.primaryDirectionalMotionAxis
                    )
                    .isEqualTo(IndirectPointerEventPrimaryDirectionalMotionAxis.X)
                assertThat(
                        adapter
                            .convertToIndirectPointerEvent(move1, inputManager)
                            ?.primaryDirectionalMotionAxis
                    )
                    .isEqualTo(IndirectPointerEventPrimaryDirectionalMotionAxis.X)
                assertThat(
                        adapter
                            .convertToIndirectPointerEvent(move2, inputManager)
                            ?.primaryDirectionalMotionAxis
                    )
                    .isEqualTo(IndirectPointerEventPrimaryDirectionalMotionAxis.X)
                assertThat(
                        adapter
                            .convertToIndirectPointerEvent(up, inputManager)
                            ?.primaryDirectionalMotionAxis
                    )
                    .isEqualTo(IndirectPointerEventPrimaryDirectionalMotionAxis.X)

                // Only queried once for the entire DOWN -> MOVE -> MOVE -> UP gesture.
                assertThat(shadowInputManager.requestedViewBehaviorDeviceIds).containsExactly(11)

                // ACTION_UP clears the cache, so a subsequent ACTION_MOVE on the same deviceId
                // queries ViewBehavior again instead of reusing the prior gesture's cached axis.
                shadowBehavior.primaryAxis = MotionEvent.AXIS_Y
                assertThat(
                        adapter
                            .convertToIndirectPointerEvent(moveAfterUp, inputManager)
                            ?.primaryDirectionalMotionAxis
                    )
                    .isEqualTo(IndirectPointerEventPrimaryDirectionalMotionAxis.Y)
                assertThat(shadowInputManager.requestedViewBehaviorDeviceIds)
                    .containsExactly(11, 11)

                // Next ACTION_DOWN also queries ViewBehavior fresh even with a populated cache.
                shadowBehavior.primaryAxis = MotionEvent.AXIS_X
                assertThat(
                        adapter
                            .convertToIndirectPointerEvent(nextDown, inputManager)
                            ?.primaryDirectionalMotionAxis
                    )
                    .isEqualTo(IndirectPointerEventPrimaryDirectionalMotionAxis.X)
                assertThat(shadowInputManager.requestedViewBehaviorDeviceIds)
                    .containsExactly(11, 11, 11)
            }
        } finally {
            down.recycle()
            move1.recycle()
            move2.recycle()
            up.recycle()
            moveAfterUp.recycle()
            nextDown.recycle()
        }
    }

    @Test
    fun motionEventAdapter_api37Minor2_multiFingerGestureReusesCachedAxis() {
        val (behavior, shadowBehavior) =
            createViewBehavior(hasPrimaryAxis = true, primaryAxis = MotionEvent.AXIS_X)
        shadowInputManager.stubViewBehaviors[11] = behavior

        val adapter = MotionEventAdapter()
        val down =
            obtainTouchNavMotionEvent(
                deviceId = 11,
                action = MotionEvent.ACTION_DOWN,
                eventTime = 10L,
                pointerCount = 1,
            )
        val pointerDown =
            obtainTouchNavMotionEvent(
                deviceId = 11,
                action =
                    MotionEvent.ACTION_POINTER_DOWN or
                        (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),
                eventTime = 20L,
                pointerCount = 2,
            )
        val move =
            obtainTouchNavMotionEvent(
                deviceId = 11,
                action = MotionEvent.ACTION_MOVE,
                eventTime = 30L,
                pointerCount = 2,
            )
        val pointerUp =
            obtainTouchNavMotionEvent(
                deviceId = 11,
                action =
                    MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),
                eventTime = 40L,
                pointerCount = 2,
            )
        val up =
            obtainTouchNavMotionEvent(
                deviceId = 11,
                action = MotionEvent.ACTION_UP,
                eventTime = 50L,
                pointerCount = 1,
            )

        try {
            withSdkIntFull(Build.VERSION_CODES_FULL.CINNAMON_BUN_2) {
                assertThat(
                        adapter
                            .convertToIndirectPointerEvent(down, inputManager)
                            ?.primaryDirectionalMotionAxis
                    )
                    .isEqualTo(IndirectPointerEventPrimaryDirectionalMotionAxis.X)

                // Mutate underlying ViewBehavior to prove subsequent events use the cached axis.
                shadowBehavior.primaryAxis = MotionEvent.AXIS_Y

                assertThat(
                        adapter
                            .convertToIndirectPointerEvent(pointerDown, inputManager)
                            ?.primaryDirectionalMotionAxis
                    )
                    .isEqualTo(IndirectPointerEventPrimaryDirectionalMotionAxis.X)
                assertThat(
                        adapter
                            .convertToIndirectPointerEvent(move, inputManager)
                            ?.primaryDirectionalMotionAxis
                    )
                    .isEqualTo(IndirectPointerEventPrimaryDirectionalMotionAxis.X)
                assertThat(
                        adapter
                            .convertToIndirectPointerEvent(pointerUp, inputManager)
                            ?.primaryDirectionalMotionAxis
                    )
                    .isEqualTo(IndirectPointerEventPrimaryDirectionalMotionAxis.X)
                assertThat(
                        adapter
                            .convertToIndirectPointerEvent(up, inputManager)
                            ?.primaryDirectionalMotionAxis
                    )
                    .isEqualTo(IndirectPointerEventPrimaryDirectionalMotionAxis.X)

                assertThat(shadowInputManager.requestedViewBehaviorDeviceIds).containsExactly(11)
            }
        } finally {
            down.recycle()
            pointerDown.recycle()
            move.recycle()
            pointerUp.recycle()
            up.recycle()
        }
    }

    @Test
    fun motionEventAdapter_api37Minor2_deviceIdChangeAndCancelInvalidateCache() {
        val (behavior1, _) =
            createViewBehavior(hasPrimaryAxis = true, primaryAxis = MotionEvent.AXIS_X)
        val (behavior2, _) =
            createViewBehavior(hasPrimaryAxis = true, primaryAxis = MotionEvent.AXIS_Y)
        shadowInputManager.stubViewBehaviors[1] = behavior1
        shadowInputManager.stubViewBehaviors[2] = behavior2

        val adapter = MotionEventAdapter()
        val downDev1 =
            obtainTouchNavMotionEvent(
                deviceId = 1,
                action = MotionEvent.ACTION_DOWN,
                eventTime = 10L,
            )
        val moveDev2 =
            obtainTouchNavMotionEvent(
                deviceId = 2,
                action = MotionEvent.ACTION_MOVE,
                eventTime = 20L,
            )
        val cancelDev2 =
            obtainTouchNavMotionEvent(
                deviceId = 2,
                action = MotionEvent.ACTION_CANCEL,
                eventTime = 30L,
            )
        val moveDev2AfterCancel =
            obtainTouchNavMotionEvent(
                deviceId = 2,
                action = MotionEvent.ACTION_MOVE,
                eventTime = 40L,
            )

        try {
            withSdkIntFull(Build.VERSION_CODES_FULL.CINNAMON_BUN_2) {
                assertThat(
                        adapter
                            .convertToIndirectPointerEvent(downDev1, inputManager)
                            ?.primaryDirectionalMotionAxis
                    )
                    .isEqualTo(IndirectPointerEventPrimaryDirectionalMotionAxis.X)
                assertThat(
                        adapter
                            .convertToIndirectPointerEvent(moveDev2, inputManager)
                            ?.primaryDirectionalMotionAxis
                    )
                    .isEqualTo(IndirectPointerEventPrimaryDirectionalMotionAxis.Y)
                assertThat(adapter.convertToIndirectPointerEvent(cancelDev2, inputManager)).isNull()

                // After ACTION_CANCEL, cache is cleared so next event queries InputManager again.
                assertThat(
                        adapter
                            .convertToIndirectPointerEvent(moveDev2AfterCancel, inputManager)
                            ?.primaryDirectionalMotionAxis
                    )
                    .isEqualTo(IndirectPointerEventPrimaryDirectionalMotionAxis.Y)
                assertThat(shadowInputManager.requestedViewBehaviorDeviceIds)
                    .containsExactly(1, 2, 2)
                    .inOrder()
            }
        } finally {
            downDev1.recycle()
            moveDev2.recycle()
            cancelDev2.recycle()
            moveDev2AfterCancel.recycle()
        }
    }

    @Test
    fun motionEventAdapter_api37Minor2_overrideTakesPrecedenceOverViewBehavior() {
        val (behavior, _) =
            createViewBehavior(hasPrimaryAxis = true, primaryAxis = MotionEvent.AXIS_X)
        shadowInputManager.stubViewBehaviors[42] = behavior
        val adapter = MotionEventAdapter()
        val down = obtainTouchNavMotionEvent(deviceId = 42, action = MotionEvent.ACTION_DOWN)

        try {
            withSdkIntFull(Build.VERSION_CODES_FULL.CINNAMON_BUN_2) {
                val event =
                    adapter.convertToIndirectPointerEvent(
                        motionEvent = down,
                        inputManager = inputManager,
                        primaryDirectionalMotionAxisOverride =
                            IndirectPointerEventPrimaryDirectionalMotionAxis.Y,
                    )

                assertThat(event?.primaryDirectionalMotionAxis)
                    .isEqualTo(IndirectPointerEventPrimaryDirectionalMotionAxis.Y)
                assertThat(shadowInputManager.requestedViewBehaviorDeviceIds).isEmpty()
            }
        } finally {
            down.recycle()
        }
    }

    @OptIn(ExperimentalComposeUiApi::class, ExperimentalMediaQueryApi::class)
    @Test
    fun androidComposeView_inputManagerLookup_lazyCachedAndSkippedWhenNotNeeded() {
        savedMediaQueryFlag = ComposeUiFlags.isMediaQueryIntegrationEnabled
        ComposeUiFlags.isMediaQueryIntegrationEnabled = true

        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        var inputServiceLookupCount = 0
        val countingContext =
            object : ContextWrapper(activity) {
                override fun getSystemService(name: String): Any? {
                    if (name == Context.INPUT_SERVICE) {
                        inputServiceLookupCount++
                    }
                    return super.getSystemService(name)
                }
            }

        val recomposer = Recomposer(EmptyCoroutineContext)
        val hostView = View(countingContext)
        val composeViewContext =
            ComposeViewContext(
                view = hostView,
                compositionContext = recomposer,
                lifecycleOwner = activity,
                savedStateRegistryOwner = activity,
                viewModelStoreOwner = activity,
            )
        val composeView = AndroidComposeView(countingContext, composeViewContext)
        activity.setContentView(composeView)

        // Construction and attachment must not eagerly query INPUT_SERVICE.
        assertThat(inputServiceLookupCount).isEqualTo(0)

        val touchNavEvent =
            obtainTouchNavMotionEvent(deviceId = 42, action = MotionEvent.ACTION_DOWN)

        try {
            // API 37.1 (< 37.2) skips InputManager lookup.
            withSdkIntFull(Build.VERSION_CODES_FULL.CINNAMON_BUN_1) {
                composeView.dispatchGenericMotionEvent(touchNavEvent)
            }
            assertThat(inputServiceLookupCount).isEqualTo(0)

            // API 37.2 with an override also skips InputManager lookup.
            composeView.primaryDirectionalMotionAxisOverride =
                IndirectPointerEventPrimaryDirectionalMotionAxis.X
            withSdkIntFull(Build.VERSION_CODES_FULL.CINNAMON_BUN_2) {
                composeView.dispatchGenericMotionEvent(touchNavEvent)
            }
            assertThat(inputServiceLookupCount).isEqualTo(0)

            // API 37.2 without override looks up InputManager once and caches it on
            // ComposeViewContext.
            composeView.primaryDirectionalMotionAxisOverride = null
            withSdkIntFull(Build.VERSION_CODES_FULL.CINNAMON_BUN_2) {
                composeView.dispatchGenericMotionEvent(touchNavEvent)
                composeView.dispatchGenericMotionEvent(touchNavEvent)
            }
            assertThat(inputServiceLookupCount).isEqualTo(1)

            // uiMediaScope reuses the same cached InputManager instance without another lookup.
            val mediaScope = composeView.uiMediaScope
            assertThat(mediaScope).isNotNull()
            assertThat(mediaScope!!.inputManager).isSameInstanceAs(composeViewContext.inputManager)
            assertThat(inputServiceLookupCount).isEqualTo(1)
        } finally {
            touchNavEvent.recycle()
            recomposer.cancel()
        }
    }
}

@Implements(InputManager::class)
class RecordingShadowInputManager : ShadowInputManager() {
    val requestedViewBehaviorDeviceIds = mutableListOf<Int>()
    val stubViewBehaviors = mutableMapOf<Int, InputDevice.ViewBehavior?>()

    @Implementation
    protected fun getInputDeviceViewBehavior(deviceId: Int): InputDevice.ViewBehavior? {
        requestedViewBehaviorDeviceIds.add(deviceId)
        return stubViewBehaviors[deviceId]
    }
}

@Implements(InputDevice.ViewBehavior::class)
class TestShadowViewBehavior {
    var hasPrimaryAxis: Boolean = false
    var primaryAxis: Int = 0
    var getPrimaryAxisCallCount: Int = 0

    @Implementation protected fun hasPrimaryDirectionalMotionAxis(): Boolean = hasPrimaryAxis

    @Implementation
    protected fun getPrimaryDirectionalMotionAxis(): Int {
        getPrimaryAxisCallCount++
        return primaryAxis
    }
}
