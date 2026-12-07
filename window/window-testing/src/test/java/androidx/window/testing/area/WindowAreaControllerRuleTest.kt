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

package androidx.window.testing.area

import android.app.Activity
import android.os.Binder
import android.view.View
import androidx.core.util.Consumer
import androidx.window.area.WindowArea
import androidx.window.area.WindowAreaCapability.Operation.Companion.OPERATION_PRESENT_ON_AREA
import androidx.window.area.WindowAreaCapability.Operation.Companion.OPERATION_TRANSFER_TO_AREA
import androidx.window.area.WindowAreaCapability.Status.Companion.WINDOW_AREA_STATUS_ACTIVE
import androidx.window.area.WindowAreaCapability.Status.Companion.WINDOW_AREA_STATUS_AVAILABLE
import androidx.window.area.WindowAreaCapability.Status.Companion.WINDOW_AREA_STATUS_UNAVAILABLE
import androidx.window.area.WindowAreaController
import androidx.window.area.WindowAreaPresentationSessionCallback
import androidx.window.area.WindowAreaSessionPresenter
import java.util.concurrent.Executor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.Description
import org.junit.runner.RunWith
import org.junit.runners.model.Statement
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Test class to verify [WindowAreaControllerRule]. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Config.TARGET_SDK])
class WindowAreaControllerRuleTest {

    @get:Rule val windowAreaRule = WindowAreaControllerRule()

    private val directExecutor = Executor { it.run() }

    @Test
    fun testGetOrCreate_returnsTestControllerWithEmptyInitialAreas() {
        assertTrue(WindowAreaController.getOrCreate() is TestWindowAreaController)
        assertEquals(emptyList<WindowArea>(), windowAreaRule.windowAreas)
    }

    @Test
    fun testInitialWindowAreasConstructor_emitsInitialAreasAndResetsAfterwards() {
        WindowAreaController.reset()
        val area =
            WindowArea(
                capabilities = mapOf(OPERATION_TRANSFER_TO_AREA to WINDOW_AREA_STATUS_AVAILABLE)
            )
        val customRule = WindowAreaControllerRule(listOf(area))
        assertEquals(listOf(area), customRule.windowAreas)

        customRule
            .apply(
                object : Statement() {
                    override fun evaluate() {
                        val controller = WindowAreaController.getOrCreate()
                        assertTrue(controller is TestWindowAreaController)
                        val received = mutableListOf<List<WindowArea>>()
                        controller.addWindowAreasListener(directExecutor, Consumer(received::add))
                        assertEquals(listOf(listOf(area)), received)
                    }
                },
                Description.EMPTY,
            )
            .evaluate()

        assertFalse(WindowAreaController.getOrCreate() is TestWindowAreaController)
    }

    @Test
    fun testInitialWindowAreasConstructor_invalidAreas_throwsIllegalArgumentException() {
        val sharedToken = Binder()
        val firstArea = WindowArea(token = sharedToken)
        val duplicateArea = WindowArea(token = sharedToken)

        assertThrows(IllegalArgumentException::class.java) {
            WindowAreaControllerRule(listOf(firstArea, duplicateArea))
        }

        val activePresentationArea =
            WindowArea(capabilities = mapOf(OPERATION_PRESENT_ON_AREA to WINDOW_AREA_STATUS_ACTIVE))
        assertThrows(IllegalArgumentException::class.java) {
            WindowAreaControllerRule(listOf(activePresentationArea))
        }
    }

    @Test
    fun testSetWindowAreas_updatesWindowAreasAndNotifiesListeners() {
        val received = mutableListOf<List<WindowArea>>()
        WindowAreaController.getOrCreate()
            .addWindowAreasListener(directExecutor, Consumer(received::add))
        assertEquals(listOf(emptyList<WindowArea>()), received)

        val area =
            WindowArea(
                capabilities = mapOf(OPERATION_TRANSFER_TO_AREA to WINDOW_AREA_STATUS_AVAILABLE)
            )
        windowAreaRule.setWindowAreas(listOf(area))

        assertEquals(listOf(area), windowAreaRule.windowAreas)
        assertEquals(listOf(emptyList(), listOf(area)), received)
    }

    @Test
    fun testUpdateWindowAreaCapabilityStatus_updatesStatusAndNotifiesListeners() {
        val area =
            WindowArea(
                capabilities = mapOf(OPERATION_TRANSFER_TO_AREA to WINDOW_AREA_STATUS_AVAILABLE)
            )
        windowAreaRule.setWindowAreas(listOf(area))
        val received = mutableListOf<List<WindowArea>>()
        WindowAreaController.getOrCreate()
            .addWindowAreasListener(directExecutor, Consumer(received::add))

        windowAreaRule.updateWindowAreaCapabilityStatus(
            area.token,
            OPERATION_TRANSFER_TO_AREA,
            WINDOW_AREA_STATUS_UNAVAILABLE,
        )

        assertEquals(
            WINDOW_AREA_STATUS_UNAVAILABLE,
            windowAreaRule.windowAreas.single().getCapability(OPERATION_TRANSFER_TO_AREA).status,
        )
        assertEquals(
            WINDOW_AREA_STATUS_UNAVAILABLE,
            received.last().single().getCapability(OPERATION_TRANSFER_TO_AREA).status,
        )
    }

    @Test
    fun testGetPresentedContentView_returnsPresentedViewDuringActiveSession() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val area =
            WindowArea(
                capabilities = mapOf(OPERATION_PRESENT_ON_AREA to WINDOW_AREA_STATUS_AVAILABLE)
            )
        windowAreaRule.setWindowAreas(listOf(area))
        assertNull(windowAreaRule.getPresentedContentView(area.token))

        var activePresenter: WindowAreaSessionPresenter? = null
        WindowAreaController.getOrCreate()
            .presentContentOnWindowArea(
                area.token,
                activity,
                directExecutor,
                object : WindowAreaPresentationSessionCallback {
                    override fun onSessionStarted(session: WindowAreaSessionPresenter) {
                        activePresenter = session
                    }

                    override fun onSessionEnded(t: Throwable?) {
                        activePresenter = null
                    }

                    override fun onContainerVisibilityChanged(isVisible: Boolean) {}
                },
            )

        val contentView = View(activity)
        activePresenter!!.setContentView(contentView)
        assertSame(contentView, windowAreaRule.getPresentedContentView(area.token))

        activePresenter!!.close()
        assertNull(windowAreaRule.getPresentedContentView(area.token))
    }

    @Test
    fun testRuleResetsOnException() {
        WindowAreaController.reset()
        val customRule = WindowAreaControllerRule()

        assertThrows(TestException::class.java) {
            customRule
                .apply(
                    object : Statement() {
                        override fun evaluate() {
                            assertTrue(
                                WindowAreaController.getOrCreate() is TestWindowAreaController
                            )
                            throw TestException()
                        }
                    },
                    Description.EMPTY,
                )
                .evaluate()
        }

        assertFalse(WindowAreaController.getOrCreate() is TestWindowAreaController)
    }

    private class TestException : RuntimeException("Expected test failure")
}
