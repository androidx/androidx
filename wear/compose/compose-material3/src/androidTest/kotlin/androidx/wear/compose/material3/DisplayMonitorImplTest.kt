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

package androidx.wear.compose.material3

import android.content.Context
import android.content.ContextWrapper
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.view.Display
import androidx.test.core.app.ApplicationProvider
import androidx.test.filters.MediumTest
import androidx.wear.compose.material3.onehandedgesture.DisplayMonitorImpl
import com.google.testing.junit.testparameterinjector.TestParameter
import com.google.testing.junit.testparameterinjector.TestParameterInjector
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@MediumTest
@RunWith(TestParameterInjector::class)
class DisplayMonitorImplTest {
    enum class DisplayState(val state: Int?, val expectedIsDisplayOn: Boolean) {
        ON(Display.STATE_ON, expectedIsDisplayOn = true),
        UNKNOWN(Display.STATE_UNKNOWN, expectedIsDisplayOn = true),
        VR(Display.STATE_VR, expectedIsDisplayOn = true),
        UNAVAILABLE(null, expectedIsDisplayOn = true),
        FUTURE_STATE(99, expectedIsDisplayOn = true),
        DOZE(Display.STATE_DOZE, expectedIsDisplayOn = false),
        DOZE_SUSPEND(Display.STATE_DOZE_SUSPEND, expectedIsDisplayOn = false),
        OFF(Display.STATE_OFF, expectedIsDisplayOn = false),
        ON_SUSPEND(Display.STATE_ON_SUSPEND, expectedIsDisplayOn = false),
    }

    @Test
    fun is_display_on_matches_default_display_state() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val displayManager = context.getSystemService(DisplayManager::class.java)
        val display = displayManager?.getDisplay(Display.DEFAULT_DISPLAY)
        val stateBefore = display?.state

        val isDisplayOn = DisplayMonitorImpl(context).isDisplayOn
        val stateAfter = display?.state
        assumeTrue(stateBefore == stateAfter)

        val expected =
            when (stateBefore) {
                Display.STATE_OFF,
                Display.STATE_DOZE,
                Display.STATE_DOZE_SUSPEND,
                Display.STATE_ON_SUSPEND -> false
                else -> true
            }
        assertEquals(expected, isDisplayOn)
    }

    @Test
    fun is_display_on_returns_expected_value(@TestParameter displayState: DisplayState) {
        val monitor = DisplayListenerRecorder(initialState = displayState.state).monitor

        assertEquals(displayState.expectedIsDisplayOn, monitor.isDisplayOn)
    }

    @Test
    fun register_display_off_handler_handles_display_change(
        @TestParameter targetState: DisplayState
    ) {
        val recorder = DisplayListenerRecorder(initialState = Display.STATE_ON)
        var callbackCount = 0

        // Register display-off handler and verify listener registration
        val unregister = recorder.monitor.registerDisplayOffHandler { callbackCount++ }
        val listener = assertNotNull(recorder.registeredListener)
        assertEquals(Looper.getMainLooper(), recorder.registeredHandler?.looper)
        assertEquals(0, callbackCount)

        // Change default display state and verify callback invocation
        recorder.displayState = targetState.state
        listener.onDisplayChanged(Display.DEFAULT_DISPLAY)
        val expectedCallbackCount = if (targetState.expectedIsDisplayOn) 0 else 1
        assertEquals(expectedCallbackCount, callbackCount)
        assertEquals(0, recorder.unregisterCount)

        // Unregister handler and verify listener unregistration
        unregister()
        assertEquals(listener, recorder.unregisteredListener)
        assertEquals(1, recorder.unregisterCount)
    }

    @Test
    fun register_display_off_handler_ignores_non_default_display_changes() {
        val recorder = DisplayListenerRecorder(initialState = Display.STATE_ON)
        var callbackCount = 0

        // Register display-off handler and verify listener registration
        val unregister = recorder.monitor.registerDisplayOffHandler { callbackCount++ }
        val listener = assertNotNull(recorder.registeredListener)

        // Change non-default display state and verify callback is ignored
        recorder.displayState = Display.STATE_DOZE
        listener.onDisplayChanged(Display.DEFAULT_DISPLAY + 1)
        assertEquals(0, callbackCount)

        // Unregister handler and verify listener unregistration
        unregister()
        assertEquals(listener, recorder.unregisteredListener)
        assertEquals(1, recorder.unregisterCount)
    }

    @Test
    fun unavailable_display_manager_defaults_to_on_and_registers_noop() {
        val baseContext = ApplicationProvider.getApplicationContext<Context>()
        val noDisplayManagerContext =
            object : ContextWrapper(baseContext) {
                override fun getApplicationContext(): Context = this

                override fun getSystemService(name: String): Any? =
                    if (name == Context.DISPLAY_SERVICE) null else super.getSystemService(name)
            }
        val monitor = DisplayMonitorImpl(noDisplayManagerContext)

        // Verify display defaults to on when DisplayManager is unavailable
        assertTrue(monitor.isDisplayOn)

        // Register and invoke the no-op display-off handler unregister callback
        val unregister = monitor.registerDisplayOffHandler {}
        unregister()
    }

    @Test
    fun null_application_context_falls_back_to_context() {
        val baseContext = ApplicationProvider.getApplicationContext<Context>()
        val nullAppContext =
            object : ContextWrapper(baseContext) {
                override fun getApplicationContext(): Context? = null
            }
        val monitor = DisplayMonitorImpl(nullAppContext)

        val unregister = monitor.registerDisplayOffHandler {}
        unregister()
    }

    @Test
    fun register_display_off_handler_succeeds_with_real_display_manager() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val monitor = DisplayMonitorImpl(context)

        val unregister = monitor.registerDisplayOffHandler {}
        unregister()
    }

    private class DisplayListenerRecorder(initialState: Int?) {
        var displayState: Int? = initialState
        var registeredListener: DisplayManager.DisplayListener? = null
        var registeredHandler: Handler? = null
        var unregisteredListener: DisplayManager.DisplayListener? = null
        var unregisterCount: Int = 0

        val monitor =
            DisplayMonitorImpl(
                getDisplayState = { displayState },
                registerDisplayListener = { listener, handler ->
                    registeredListener = listener
                    registeredHandler = handler
                },
                unregisterDisplayListener = { listener ->
                    unregisteredListener = listener
                    unregisterCount++
                },
            )
    }
}
