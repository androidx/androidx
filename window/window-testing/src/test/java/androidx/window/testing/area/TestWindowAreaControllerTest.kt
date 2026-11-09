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
import android.graphics.Rect
import android.os.Binder
import android.view.View
import androidx.core.util.Consumer
import androidx.window.area.WindowArea
import androidx.window.area.WindowAreaCapability.Operation.Companion.OPERATION_PRESENT_ON_AREA
import androidx.window.area.WindowAreaCapability.Operation.Companion.OPERATION_TRANSFER_TO_AREA
import androidx.window.area.WindowAreaCapability.Status.Companion.WINDOW_AREA_STATUS_ACTIVE
import androidx.window.area.WindowAreaCapability.Status.Companion.WINDOW_AREA_STATUS_AVAILABLE
import androidx.window.area.WindowAreaCapability.Status.Companion.WINDOW_AREA_STATUS_UNAVAILABLE
import androidx.window.area.WindowAreaPresentationSessionCallback
import androidx.window.area.WindowAreaSessionPresenter
import androidx.window.testing.layout.TestWindowMetrics
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Test class to verify [TestWindowAreaController]. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Config.TARGET_SDK])
class TestWindowAreaControllerTest {

    private lateinit var activity: Activity
    private val directExecutor = Executor { it.run() }

    @Before
    fun setUp() {
        activity = Robolectric.buildActivity(Activity::class.java).setup().get()
    }

    @Test
    fun testInitialWindowAreas_defaultIsEmpty() {
        val controller = TestWindowAreaController()
        val listener = RecordingWindowAreaConsumer()

        controller.addWindowAreasListener(directExecutor, listener)

        assertEquals(emptyList<WindowArea>(), controller.windowAreas)
        assertEquals(listOf(emptyList<WindowArea>()), listener.values)
    }

    @Test
    fun testInitialWindowAreas_emitsInitialListWithDefaultTokens() {
        val firstArea =
            WindowArea(
                capabilities = mapOf(OPERATION_TRANSFER_TO_AREA to WINDOW_AREA_STATUS_AVAILABLE)
            )
        val secondArea =
            WindowArea(
                capabilities = mapOf(OPERATION_PRESENT_ON_AREA to WINDOW_AREA_STATUS_AVAILABLE)
            )
        val controller = TestWindowAreaController(listOf(firstArea, secondArea))
        val listener = RecordingWindowAreaConsumer()

        controller.addWindowAreasListener(directExecutor, listener)

        assertEquals(listOf(firstArea, secondArea), controller.windowAreas)
        assertEquals(listOf(listOf(firstArea, secondArea)), listener.values)
    }

    @Test
    fun testInitialWindowAreas_activePresentationWithoutSession_throwsIllegalArgumentException() {
        val invalidArea =
            WindowArea(capabilities = mapOf(OPERATION_PRESENT_ON_AREA to WINDOW_AREA_STATUS_ACTIVE))

        assertThrows(IllegalArgumentException::class.java) {
            TestWindowAreaController(listOf(invalidArea))
        }
    }

    @Test
    fun testAddAndRemoveWindowAreasListener() {
        val controller = TestWindowAreaController()
        val listener = RecordingWindowAreaConsumer()

        controller.addWindowAreasListener(directExecutor, listener)
        // Adding duplicate listener is a no-op
        controller.addWindowAreasListener(directExecutor, listener)
        assertEquals(1, listener.values.size)

        val windowArea = WindowArea()
        controller.setWindowAreas(listOf(windowArea))
        assertEquals(2, listener.values.size)
        assertEquals(listOf(windowArea), listener.values.last())

        controller.removeWindowAreasListener(listener)
        controller.setWindowAreas(emptyList())
        assertEquals(2, listener.values.size)
    }

    @Test
    fun testUpdateWindowAreaCapabilityStatus() {
        val initialArea =
            WindowArea(
                capabilities = mapOf(OPERATION_TRANSFER_TO_AREA to WINDOW_AREA_STATUS_UNAVAILABLE)
            )
        val controller = TestWindowAreaController(listOf(initialArea))
        val listener = RecordingWindowAreaConsumer()
        controller.addWindowAreasListener(directExecutor, listener)

        controller.updateWindowAreaCapabilityStatus(
            initialArea.token,
            OPERATION_TRANSFER_TO_AREA,
            WINDOW_AREA_STATUS_AVAILABLE,
        )

        val updatedArea = listener.values.last().single()
        assertEquals(
            WINDOW_AREA_STATUS_AVAILABLE,
            updatedArea.getCapability(OPERATION_TRANSFER_TO_AREA).status,
        )
    }

    @Test
    fun testUpdateWindowAreaCapabilityStatus_errorCases() {
        val area =
            WindowArea(
                capabilities = mapOf(OPERATION_PRESENT_ON_AREA to WINDOW_AREA_STATUS_AVAILABLE)
            )
        val controller = TestWindowAreaController(listOf(area))
        val unknownArea = WindowArea()

        assertThrows(IllegalArgumentException::class.java) {
            controller.updateWindowAreaCapabilityStatus(
                unknownArea.token,
                OPERATION_TRANSFER_TO_AREA,
                WINDOW_AREA_STATUS_AVAILABLE,
            )
        }

        assertThrows(IllegalArgumentException::class.java) {
            controller.updateWindowAreaCapabilityStatus(
                area.token,
                OPERATION_PRESENT_ON_AREA,
                WINDOW_AREA_STATUS_ACTIVE,
            )
        }
    }

    @Test
    fun testTransferToWindowArea_transitionsToActiveAndBackToAvailable() {
        val initialArea =
            WindowArea(
                capabilities = mapOf(OPERATION_TRANSFER_TO_AREA to WINDOW_AREA_STATUS_AVAILABLE)
            )
        val controller = TestWindowAreaController(listOf(initialArea))
        val listener = RecordingWindowAreaConsumer()
        controller.addWindowAreasListener(directExecutor, listener)

        // Returning to default area when none is active is a no-op
        controller.transferToWindowArea(null, activity)
        assertEquals(1, listener.values.size)

        controller.transferToWindowArea(initialArea.token, activity)

        val activeArea = listener.values.last().single()
        assertEquals(
            WINDOW_AREA_STATUS_ACTIVE,
            activeArea.getCapability(OPERATION_TRANSFER_TO_AREA).status,
        )

        controller.transferToWindowArea(null, activity)

        val restoredArea = listener.values.last().single()
        assertEquals(
            WINDOW_AREA_STATUS_AVAILABLE,
            restoredArea.getCapability(OPERATION_TRANSFER_TO_AREA).status,
        )
    }

    @Test
    fun testTransferToWindowArea_errorCases() {
        val unavailableArea =
            WindowArea(
                capabilities = mapOf(OPERATION_TRANSFER_TO_AREA to WINDOW_AREA_STATUS_UNAVAILABLE)
            )
        val controller = TestWindowAreaController(listOf(unavailableArea))
        val unknownArea = WindowArea()

        assertThrows(IllegalArgumentException::class.java) {
            controller.transferToWindowArea(unknownArea.token, activity)
        }

        assertThrows(IllegalStateException::class.java) {
            controller.transferToWindowArea(unavailableArea.token, activity)
        }

        controller.updateWindowAreaCapabilityStatus(
            unavailableArea.token,
            OPERATION_TRANSFER_TO_AREA,
            WINDOW_AREA_STATUS_ACTIVE,
        )
        val activeException =
            assertThrows(IllegalStateException::class.java) {
                controller.transferToWindowArea(unavailableArea.token, activity)
            }
        assertTrue(activeException.message!!.contains("transferToWindowArea"))
    }

    @Test
    fun testPresentContentOnWindowArea_lifecycleAndContentViewTracking() {
        val initialArea =
            WindowArea(
                capabilities = mapOf(OPERATION_PRESENT_ON_AREA to WINDOW_AREA_STATUS_AVAILABLE)
            )
        val controller = TestWindowAreaController(listOf(initialArea))
        val events = mutableListOf<String>()
        val listener =
            Consumer<List<WindowArea>> { areas ->
                val status = areas.single().getCapability(OPERATION_PRESENT_ON_AREA).status
                events.add("listener:$status")
            }
        controller.addWindowAreasListener(directExecutor, listener)
        events.clear()

        val callback = RecordingPresentationSessionCallback(events)

        assertNull(controller.getActivePresentationSession(initialArea.token))
        assertNull(controller.getPresentedContentView(initialArea.token))

        controller.presentContentOnWindowArea(
            initialArea.token,
            activity,
            directExecutor,
            callback,
        )

        assertTrue(callback.sessionActive)
        assertEquals(emptyList<Boolean>(), callback.visibilityEvents)
        val presenter = callback.presenter
        assertNotNull(presenter)
        assertSame(presenter, controller.getActivePresentationSession(initialArea.token))
        assertNull(controller.getPresentedContentView(initialArea.token))
        val presentationWindow = presenter!!.window
        assertNotNull(presentationWindow)
        assertNotSame(activity.window, presentationWindow)
        assertSame(presentationWindow!!.context, presenter.context)

        val firstView = View(presenter.context).apply { id = View.generateViewId() }
        presenter.setContentView(firstView)
        assertSame(firstView, controller.getPresentedContentView(initialArea.token))
        assertSame(firstView, presentationWindow.findViewById(firstView.id))
        assertEquals(listOf(true), callback.visibilityEvents)

        // Swapping content view updates the tracked view without firing duplicate visibility true
        val secondView = View(presenter.context).apply { id = View.generateViewId() }
        presenter.setContentView(secondView)
        assertSame(secondView, controller.getPresentedContentView(initialArea.token))
        assertNull(presentationWindow.findViewById(firstView.id))
        assertSame(secondView, presentationWindow.findViewById(secondView.id))
        assertEquals(listOf(true), callback.visibilityEvents)

        events.clear()
        presenter.close()
        assertEquals(listOf(true, false), callback.visibilityEvents)
        assertFalse(callback.sessionActive)
        assertNull(callback.sessionError)
        assertNull(presenter.window)
        assertNull(controller.getActivePresentationSession(initialArea.token))
        assertNull(controller.getPresentedContentView(initialArea.token))
        assertEquals(
            listOf("visibility:false", "sessionEnded", "listener:AVAILABLE"),
            events,
        )

        // Subsequent close() and setContentView() calls after close() are no-ops
        events.clear()
        presenter.setContentView(View(activity))
        presenter.close()
        assertEquals(emptyList<String>(), events)
        assertNull(controller.getPresentedContentView(initialArea.token))
    }

    @Test
    fun testPresentContentOnWindowArea_closeBeforeSetContentView_doesNotEmitVisibilityChanged() {
        val initialArea =
            WindowArea(
                capabilities = mapOf(OPERATION_PRESENT_ON_AREA to WINDOW_AREA_STATUS_AVAILABLE)
            )
        val controller = TestWindowAreaController(listOf(initialArea))
        val callback = RecordingPresentationSessionCallback()

        controller.presentContentOnWindowArea(
            initialArea.token,
            activity,
            directExecutor,
            callback,
        )
        assertTrue(callback.sessionActive)
        assertEquals(emptyList<Boolean>(), callback.visibilityEvents)

        callback.presenter!!.close()

        assertFalse(callback.sessionActive)
        assertEquals(emptyList<Boolean>(), callback.visibilityEvents)
        assertNull(callback.sessionError)
    }

    @Test
    fun testPresentContentOnWindowArea_errorCases() {
        val unavailableArea =
            WindowArea(
                capabilities = mapOf(OPERATION_PRESENT_ON_AREA to WINDOW_AREA_STATUS_UNAVAILABLE)
            )
        val controller = TestWindowAreaController(listOf(unavailableArea))
        val unknownArea = WindowArea()

        val unknownTokenCallback = RecordingPresentationSessionCallback()
        controller.presentContentOnWindowArea(
            unknownArea.token,
            activity,
            directExecutor,
            unknownTokenCallback,
        )
        assertFalse(unknownTokenCallback.sessionActive)
        assertTrue(unknownTokenCallback.sessionError is IllegalArgumentException)

        val unavailableCallback = RecordingPresentationSessionCallback()
        controller.presentContentOnWindowArea(
            unavailableArea.token,
            activity,
            directExecutor,
            unavailableCallback,
        )
        assertFalse(unavailableCallback.sessionActive)
        assertTrue(unavailableCallback.sessionError is IllegalStateException)

        controller.updateWindowAreaCapabilityStatus(
            unavailableArea.token,
            OPERATION_PRESENT_ON_AREA,
            WINDOW_AREA_STATUS_AVAILABLE,
        )
        val firstCallback = RecordingPresentationSessionCallback()
        controller.presentContentOnWindowArea(
            unavailableArea.token,
            activity,
            directExecutor,
            firstCallback,
        )
        assertTrue(firstCallback.sessionActive)

        val duplicateCallback = RecordingPresentationSessionCallback()
        controller.presentContentOnWindowArea(
            unavailableArea.token,
            activity,
            directExecutor,
            duplicateCallback,
        )
        assertFalse(duplicateCallback.sessionActive)
        assertTrue(duplicateCallback.sessionError is IllegalStateException)
    }

    @Test
    fun testPresentContentOnWindowArea_endsWhenCapabilityBecomesUnavailable() {
        val initialArea =
            WindowArea(
                capabilities = mapOf(OPERATION_PRESENT_ON_AREA to WINDOW_AREA_STATUS_AVAILABLE)
            )
        val controller = TestWindowAreaController(listOf(initialArea))
        val callback = RecordingPresentationSessionCallback()

        controller.presentContentOnWindowArea(
            initialArea.token,
            activity,
            directExecutor,
            callback,
        )
        callback.presenter!!.setContentView(View(activity))
        assertTrue(callback.sessionActive)
        assertEquals(listOf(true), callback.visibilityEvents)

        controller.updateWindowAreaCapabilityStatus(
            initialArea.token,
            OPERATION_PRESENT_ON_AREA,
            WINDOW_AREA_STATUS_UNAVAILABLE,
        )

        assertEquals(listOf(true, false), callback.visibilityEvents)
        assertFalse(callback.sessionActive)
        assertNull(callback.sessionError)
        assertNull(controller.getActivePresentationSession(initialArea.token))
        assertNull(controller.getPresentedContentView(initialArea.token))
    }

    @Test
    fun testSetWindowAreas_managesActivePresentationSessions() {
        val binder = Binder()
        val initialArea =
            WindowArea(
                metrics = TestWindowMetrics(bounds = Rect(0, 0, 500, 500)),
                token = binder,
                capabilities = mapOf(OPERATION_PRESENT_ON_AREA to WINDOW_AREA_STATUS_AVAILABLE),
            )
        val controller = TestWindowAreaController(listOf(initialArea))

        // Setting ACTIVE on windowAreas before starting a session throws
        val invalidActiveArea =
            WindowArea(
                token = binder,
                capabilities = mapOf(OPERATION_PRESENT_ON_AREA to WINDOW_AREA_STATUS_ACTIVE),
            )
        assertThrows(IllegalArgumentException::class.java) {
            controller.setWindowAreas(listOf(invalidActiveArea))
        }

        val callback = RecordingPresentationSessionCallback()
        controller.presentContentOnWindowArea(
            initialArea.token,
            activity,
            directExecutor,
            callback,
        )
        val presentedView = View(activity)
        callback.presenter!!.setContentView(presentedView)

        // Updating metrics while keeping WINDOW_AREA_STATUS_ACTIVE preserves the active session
        val resizedActiveArea =
            WindowArea(
                metrics = TestWindowMetrics(bounds = Rect(0, 0, 1080, 1080)),
                token = binder,
                capabilities = mapOf(OPERATION_PRESENT_ON_AREA to WINDOW_AREA_STATUS_ACTIVE),
            )
        controller.setWindowAreas(listOf(resizedActiveArea))
        assertTrue(callback.sessionActive)
        assertSame(presentedView, controller.getPresentedContentView(initialArea.token))

        // Replacing with non-ACTIVE status ends the session
        val nonActiveArea =
            WindowArea(
                metrics = TestWindowMetrics(bounds = Rect(0, 0, 1080, 1080)),
                token = binder,
                capabilities = mapOf(OPERATION_PRESENT_ON_AREA to WINDOW_AREA_STATUS_AVAILABLE),
            )
        controller.setWindowAreas(listOf(nonActiveArea))
        assertFalse(callback.sessionActive)
        assertEquals(listOf(true, false), callback.visibilityEvents)
        assertNull(controller.getActivePresentationSession(initialArea.token))

        // Replacing the collection with a different WindowArea ends the previous area's session
        val secondCallback = RecordingPresentationSessionCallback()
        controller.presentContentOnWindowArea(
            initialArea.token,
            activity,
            directExecutor,
            secondCallback,
        )
        assertTrue(secondCallback.sessionActive)

        val replacementArea =
            WindowArea(
                capabilities = mapOf(OPERATION_PRESENT_ON_AREA to WINDOW_AREA_STATUS_AVAILABLE)
            )
        controller.setWindowAreas(listOf(replacementArea))
        assertFalse(secondCallback.sessionActive)
        assertEquals(emptyList<Boolean>(), secondCallback.visibilityEvents)
        assertNull(controller.getActivePresentationSession(initialArea.token))

        // Start a session on the new area and verify clearing the list ends the session
        val thirdCallback = RecordingPresentationSessionCallback()
        controller.presentContentOnWindowArea(
            replacementArea.token,
            activity,
            directExecutor,
            thirdCallback,
        )
        assertTrue(thirdCallback.sessionActive)

        controller.setWindowAreas(emptyList())
        assertFalse(thirdCallback.sessionActive)
        assertEquals(emptyList<Boolean>(), thirdCallback.visibilityEvents)
        assertNull(controller.getActivePresentationSession(replacementArea.token))
    }

    @Test
    fun testDuplicateTokens_throwIllegalArgumentException() {
        val binder = Binder()
        val firstArea = WindowArea(token = binder)
        val duplicateArea =
            WindowArea(
                token = binder,
                capabilities = mapOf(OPERATION_TRANSFER_TO_AREA to WINDOW_AREA_STATUS_AVAILABLE),
            )

        assertThrows(IllegalArgumentException::class.java) {
            TestWindowAreaController(listOf(firstArea, duplicateArea))
        }

        val controller = TestWindowAreaController(listOf(firstArea))
        assertThrows(IllegalArgumentException::class.java) {
            controller.setWindowAreas(listOf(firstArea, duplicateArea))
        }
        // A rejected update leaves the existing state untouched
        assertEquals(listOf(firstArea), controller.windowAreas)
    }

    @Test
    fun testPresentContentOnWindowArea_fromThreadWithoutLooper_startsSession() {
        val initialArea =
            WindowArea(
                capabilities = mapOf(OPERATION_PRESENT_ON_AREA to WINDOW_AREA_STATUS_AVAILABLE)
            )
        val controller = TestWindowAreaController(listOf(initialArea))
        val callback = RecordingPresentationSessionCallback()

        var failure: Throwable? = null
        val backgroundThread = Thread {
            try {
                controller.presentContentOnWindowArea(
                    initialArea.token,
                    activity,
                    directExecutor,
                    callback,
                )
            } catch (t: Throwable) {
                failure = t
            }
        }
        backgroundThread.start()
        backgroundThread.join(THREAD_TIMEOUT_MS)

        assertNull(failure)
        assertTrue(callback.sessionActive)
        assertSame(callback.presenter, controller.getActivePresentationSession(initialArea.token))
    }

    @Test
    fun testListenerDelivery_serializesAndDeliversEverySnapshotInOrder() {
        val queuedTasks = ArrayDeque<Runnable>()
        val queueingExecutor = Executor { queuedTasks.addLast(it) }
        val controller = TestWindowAreaController()
        val listener = RecordingWindowAreaConsumer()
        controller.addWindowAreasListener(queueingExecutor, listener)

        val firstArea = WindowArea()
        val secondArea = WindowArea()
        controller.setWindowAreas(listOf(firstArea))
        controller.setWindowAreas(listOf(secondArea))
        // SerialExecutor dispatches only one task at a time to the wrapped executor
        assertEquals(1, queuedTasks.size)

        while (queuedTasks.isNotEmpty()) {
            queuedTasks.removeLast().run()
        }

        // No snapshot is dropped, including the initial emission, and order is preserved
        assertEquals(
            listOf(emptyList(), listOf(firstArea), listOf(secondArea)),
            listener.values,
        )
    }

    @Test
    fun testListenerDelivery_preservesOrderAcrossMultiThreadedExecutor() {
        val executor = Executors.newFixedThreadPool(4)
        try {
            val controller = TestWindowAreaController()
            val firstArea = WindowArea()
            val secondArea = WindowArea()
            val thirdArea = WindowArea()
            val latch = CountDownLatch(4)
            val received = mutableListOf<List<WindowArea>>()
            val listener =
                Consumer<List<WindowArea>> { areas ->
                    received.add(areas)
                    latch.countDown()
                }

            controller.addWindowAreasListener(executor, listener)
            controller.setWindowAreas(listOf(firstArea))
            controller.setWindowAreas(listOf(secondArea))
            controller.setWindowAreas(listOf(thirdArea))

            assertTrue(latch.await(THREAD_TIMEOUT_MS, TimeUnit.MILLISECONDS))
            assertEquals(
                listOf(emptyList(), listOf(firstArea), listOf(secondArea), listOf(thirdArea)),
                received,
            )
        } finally {
            executor.shutdownNow()
        }
    }

    private companion object {
        const val THREAD_TIMEOUT_MS = 5_000L
    }

    private class RecordingWindowAreaConsumer : Consumer<List<WindowArea>> {
        val values = mutableListOf<List<WindowArea>>()

        override fun accept(value: List<WindowArea>) {
            values.add(value)
        }
    }

    private class RecordingPresentationSessionCallback(
        private val eventLog: MutableList<String>? = null
    ) : WindowAreaPresentationSessionCallback {
        var sessionActive = false
        val visibilityEvents = mutableListOf<Boolean>()
        var presenter: WindowAreaSessionPresenter? = null
        var sessionError: Throwable? = null

        override fun onSessionStarted(session: WindowAreaSessionPresenter) {
            sessionActive = true
            presenter = session
            eventLog?.add("sessionStarted")
        }

        override fun onSessionEnded(t: Throwable?) {
            sessionActive = false
            presenter = null
            sessionError = t
            eventLog?.add("sessionEnded")
        }

        override fun onContainerVisibilityChanged(isVisible: Boolean) {
            visibilityEvents.add(isVisible)
            eventLog?.add("visibility:$isVisible")
        }
    }
}
