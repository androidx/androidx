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

package androidx.compose.remote.player.view

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import androidx.compose.remote.core.CoreDocument
import androidx.compose.remote.core.RcProfiles
import androidx.compose.remote.core.RemoteContext
import androidx.compose.remote.core.focus.FocusManager
import androidx.compose.remote.core.operations.Header
import androidx.compose.remote.core.operations.RootContentBehavior
import androidx.compose.remote.core.operations.Theme
import androidx.compose.remote.core.operations.TouchExpression
import androidx.compose.remote.core.operations.layout.PropertyKeys
import androidx.compose.remote.core.operations.layout.managers.BoxLayout
import androidx.compose.remote.core.operations.layout.managers.ColumnLayout
import androidx.compose.remote.core.operations.layout.managers.RowLayout
import androidx.compose.remote.core.operations.layout.managers.TextLayout
import androidx.compose.remote.creation.Rc
import androidx.compose.remote.creation.RemoteComposeWriter
import androidx.compose.remote.creation.RemoteComposeWriterAndroid
import androidx.compose.remote.creation.actions.HostAction
import androidx.compose.remote.creation.modifiers.RecordingModifier
import androidx.compose.remote.creation.platform.AndroidxRcPlatformServices
import androidx.compose.remote.creation.profile.RcPlatformProfiles
import androidx.compose.remote.player.core.RemoteDocument
import androidx.compose.remote.player.view.platform.RemoteComposeView
import androidx.compose.remote.player.view.platform.SoundSupport
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import java.time.Duration
import kotlin.use
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Ignore
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import org.robolectric.shadows.ShadowSystemClock

@RunWith(AndroidJUnit4::class)
@Config(manifest = Config.NONE)
class RemoteComposePlayerTest {

    private var lastEventTime = SystemClock.uptimeMillis()

    @Test
    fun init_inEditMode_doesNotCrash() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val playerInEditMode =
            object : RemoteComposePlayer(context) {
                override fun isInEditMode(): Boolean = true
            }
        assertTrue("player should be in edit mode", playerInEditMode.isInEditMode)
    }

    @Test
    fun init_unimplementedAttributionContext_doesNotCrash() {
        val baseContext = ApplicationProvider.getApplicationContext<Context>()
        val contextWithUnimplementedAttribution =
            object : ContextWrapper(baseContext) {
                override fun getApplicationContext(): Context = this

                override fun createAttributionContext(attributionTag: String?): Context {
                    throw RuntimeException("Not implemented. Must override in a subclass.")
                }
            }
        val soundSupport = SoundSupport()
        soundSupport.init(contextWithUnimplementedAttribution)

        val player = RemoteComposePlayer(contextWithUnimplementedAttribution)
        assertNotNull(player)
    }

    @Test
    fun clickableComponent_consumesWhenClickingInteractiveComponent() {
        val docBytes = createLeftBoxInteractiveDocument(isClickable = true, isScrollable = false)
        var parentReceivedDown = false

        setupPlayerInParent(docBytes = docBytes, onParentDown = { parentReceivedDown = true })
            .use { (_, parent) ->
                // Click on the left side (x=75, y=150) -> inside the clickable box.
                performClick(parent, 75f, 150f)

                assertFalse(
                    "Parent should not receive down event for interactive component click",
                    parentReceivedDown,
                )
            }
    }

    @Test
    fun clickableComponent_consecutiveClicks_dispatchesEachClick() {
        val (docBytes, actionTextId) =
            createLeftBoxInteractiveDocumentWithActionId(isClickable = true, isScrollable = false)
        var clickCount = 0

        val (player, parent) = setupPlayerInParent(docBytes = docBytes)
        player.addIdActionListener { id, _ ->
            if (id == actionTextId) {
                clickCount++
            }
        }

        // First click on the clickable box (75, 150)
        performClick(parent, 75f, 150f)
        assertEquals(1, clickCount)

        // Second click on the clickable box (75, 150)
        performClick(parent, 75f, 150f)
        assertEquals(2, clickCount)
    }

    @Test
    fun clickableComponent_doesNotConsumeWhenClickingNonInteractiveComponent() {
        val docBytes = createLeftBoxInteractiveDocument(isClickable = true, isScrollable = false)
        var parentReceivedDown = false

        setupPlayerInParent(docBytes = docBytes, onParentDown = { parentReceivedDown = true })
            .use { (_, parent) ->
                // Click on the right side (x=225, y=150) -> inside the non-clickable box.
                performClick(parent, 225f, 150f)

                assertTrue(
                    "Parent should receive down event for non-interactive component click",
                    parentReceivedDown,
                )
            }
    }

    @Test
    fun clickableComponent_doesNotClickWhenReleasingDragGesture() {
        val (docBytes, actionTextId) =
            createLeftBoxInteractiveDocumentWithActionId(isClickable = true, isScrollable = false)
        var parentReceivedDown = false
        var actionTriggered = false

        val (player, parent) =
            setupPlayerInParent(docBytes = docBytes, onParentDown = { parentReceivedDown = true })
        player.addIdActionListener { id, _ ->
            if (id == actionTextId) {
                actionTriggered = true
            }
        }

        // Swipe starting inside the clickable box (75, 150) to (250, 150)
        performSwipe(parent, 75f, 150f, 250f, 150f)

        assertFalse("Action should not trigger on drag gesture release", actionTriggered)
        assertFalse(
            "Parent should not receive down event when touch starts in interactive component",
            parentReceivedDown,
        )
    }

    @Ignore("b/539940564")
    @Test
    fun touchUpComponent_doesNotTriggerActionWhenReleasingDragGesture() {
        val (docBytes, actionTextId) =
            createLeftBoxInteractiveDocumentWithActionId(
                isClickable = false,
                isScrollable = false,
                isTouchUp = true,
            )
        var actionTriggered = false

        val (player, parent) = setupPlayerInParent(docBytes = docBytes)
        player.addIdActionListener { id, _ ->
            if (id == actionTextId) {
                actionTriggered = true
            }
        }

        // Swipe starting inside the box (75, 150) to (250, 150)
        performSwipe(parent, 75f, 150f, 250f, 150f)

        assertFalse("TouchUp action should not trigger on drag gesture release", actionTriggered)
    }

    @Test
    fun scrollableComponent_propagatesClickToParentWhenClickingNonClickableScrollableComponent() {
        val docBytes = createLeftBoxInteractiveDocument(isClickable = false, isScrollable = true)
        var parentClicked = false

        setupPlayerInParent(docBytes = docBytes).use { (_, parent) ->
            parent.setOnClickListener { parentClicked = true }

            // Click on the left side (x=75, y=150) -> inside the scrollable box that is not
            // clickable.
            performClick(parent, 75f, 150f)

            assertTrue(
                "Parent should receive click event for scrollable component click when component is not clickable",
                parentClicked,
            )
        }
    }

    @Test
    fun scrollableComponent_propagatesDoubleTapToParentWhenClickingNonClickableScrollableComponent() {
        val docBytes = createLeftBoxInteractiveDocument(isClickable = false, isScrollable = true)
        var singleClickCount = 0
        var doubleClickCount = 0
        var lastClickTime = 0L
        val doubleTapTimeout = ViewConfiguration.getDoubleTapTimeout().toLong()

        setupPlayerInParent(docBytes = docBytes).use { (_, parent) ->
            parent.setOnClickListener {
                val currentTime = SystemClock.uptimeMillis()
                if (lastClickTime != 0L && currentTime - lastClickTime <= doubleTapTimeout) {
                    doubleClickCount++
                    lastClickTime = 0L
                } else {
                    singleClickCount++
                    lastClickTime = currentTime
                }
            }

            // Double click on the left side (x=75, y=150) -> inside the scrollable box that is not
            // clickable.
            performDoubleClick(parent, 75f, 150f)

            assertEquals("Parent should detect exactly 1 double click", 1, doubleClickCount)
            assertEquals(
                "First tap was registered as a single click before the second tap completed the double click",
                1,
                singleClickCount,
            )
        }
    }

    @Test
    fun scrollableComponent_propagatesLongClickToParentWhenClickingNonClickableScrollableComponent() {
        val docBytes = createLeftBoxInteractiveDocument(isClickable = false, isScrollable = true)
        var parentLongClicked = false

        setupPlayerInParent(docBytes = docBytes).use { (_, parent) ->
            parent.setOnLongClickListener {
                parentLongClicked = true
                true
            }

            // Long click on the left side (x=75, y=150) -> inside the scrollable box that is not
            // clickable.
            performLongClick(parent, 75f, 150f)

            assertTrue(
                "Parent should receive long click event for scrollable component long click when component is not clickable",
                parentLongClicked,
            )
        }
    }

    @Test
    fun scrollableComponent_propagatesLongClickDuringHoldBeforeTouchUp() {
        val docBytes = createLeftBoxInteractiveDocument(isClickable = false, isScrollable = true)
        var parentLongClicked = false

        setupPlayerInParent(docBytes = docBytes).use { (_, parent) ->
            parent.setOnLongClickListener {
                parentLongClicked = true
                true
            }

            // Perform only the hold phase (without sending ACTION_UP)
            performLongPressHold(parent, 75f, 150f)

            assertTrue(
                "Parent should receive long click during hold phase before finger is released",
                parentLongClicked,
            )
        }
    }

    @Test
    fun scrollableComponent_releasingLongPressDoesNotTriggerRegularClick() {
        val docBytes = createLeftBoxInteractiveDocument(isClickable = false, isScrollable = true)
        var parentClicked = false
        var parentLongClicked = false

        setupPlayerInParent(docBytes = docBytes).use { (_, parent) ->
            parent.setOnClickListener { parentClicked = true }
            parent.setOnLongClickListener {
                parentLongClicked = true
                true
            }

            performLongClick(parent, 75f, 150f)

            assertTrue("Parent should receive long click event", parentLongClicked)
            assertFalse(
                "Releasing touch after long press should not trigger regular click event",
                parentClicked,
            )
        }
    }

    @Test
    fun scrollableComponent_onlyConsumesWhenScrollingInteractiveComponent() {
        val docBytes = createLeftBoxInteractiveDocument(isClickable = false, isScrollable = true)
        var parentReceivedDown = false
        var parentReceivedMove = false

        val (_, parent) =
            setupPlayerInParent(
                docBytes = docBytes,
                onParentTouch = { event ->
                    when (event.action) {
                        MotionEvent.ACTION_DOWN -> parentReceivedDown = true
                        MotionEvent.ACTION_MOVE -> parentReceivedMove = true
                    }
                },
            )

        // 1. Swipe on the left side (start at 75, 250, swipe up to 75, 50) -> inside the scrollable
        // box.
        performSwipe(parent, 75f, 250f, 75f, 50f)

        assertFalse(
            "Parent should not receive down for scrollable component swipe",
            parentReceivedDown,
        )
        assertFalse(
            "Parent should not receive move for scrollable component swipe",
            parentReceivedMove,
        )

        parentReceivedDown = false
        parentReceivedMove = false

        // 2. Swipe on the right side (start at 225, 250, swipe up to 225, 50) -> inside the
        // non-scrollable box.
        performSwipe(parent, 225f, 250f, 225f, 50f)

        assertTrue(
            "Parent should receive down for non-scrollable component swipe",
            parentReceivedDown,
        )
        assertTrue(
            "Parent should receive move for non-scrollable component swipe",
            parentReceivedMove,
        )
    }

    @Test
    fun scrollableComponent_disallowsParentIntercept_soDragIsNotPropagatedToHost() {
        val docBytes = createLeftBoxInteractiveDocument(isClickable = false, isScrollable = true)

        val context = ApplicationProvider.getApplicationContext<Context>()
        val host = HostViewGroup(context)
        val player = RemoteComposePlayer(context)
        player.setDocument(docBytes)
        host.addView(player, FrameLayout.LayoutParams(300, 300))

        host.measure(
            View.MeasureSpec.makeMeasureSpec(300, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(300, View.MeasureSpec.EXACTLY),
        )
        host.layout(0, 0, 300, 300)
        val bitmap = Bitmap.createBitmap(300, 300, Bitmap.Config.ARGB_8888)
        host.draw(Canvas(bitmap))

        // Swipe inside the scrollable left box (75, 250 -> 75, 50)
        performSwipe(host, 75f, 250f, 75f, 50f)

        assertFalse(
            "Host parent should not intercept drag gesture when RemoteComposePlayer has a scrollable component",
            host.hostInterceptedDrag,
        )
    }

    @Test
    fun player_limiterConfig_andTouchBoost_updatesProperly() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val player = RemoteComposePlayer(context)
        player.maxFps = 90
        org.junit.Assert.assertEquals(90, player.maxFps)
        player.maxAvgFps = 12
        org.junit.Assert.assertEquals(12, player.maxAvgFps)
        player.fpsWindow = 8
        org.junit.Assert.assertEquals(8, player.fpsWindow)
        player.touchBoost()
    }

    @Test
    fun nonInteractiveComponent_allowsParentIntercept_soDragIsPropagatedToHost() {
        val docBytes = createLeftBoxInteractiveDocument(isClickable = false, isScrollable = false)

        val context = ApplicationProvider.getApplicationContext<Context>()
        val host = HostViewGroup(context)
        val player = RemoteComposePlayer(context)
        player.setDocument(docBytes)
        host.addView(player, FrameLayout.LayoutParams(300, 300))

        host.measure(
            View.MeasureSpec.makeMeasureSpec(300, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(300, View.MeasureSpec.EXACTLY),
        )
        host.layout(0, 0, 300, 300)
        val bitmap = Bitmap.createBitmap(300, 300, Bitmap.Config.ARGB_8888)
        host.draw(Canvas(bitmap))

        // Swipe inside the non-interactive box (75, 250 -> 75, 50)
        performSwipe(host, 75f, 250f, 75f, 50f)

        assertTrue(
            "Host parent should intercept drag gesture when RemoteComposePlayer has no interactive components",
            host.hostInterceptedDrag,
        )
        assertFalse("Host parent disallowIntercept should remain false", host.disallowIntercept)
    }

    @Test
    fun clickableComponent_allowsParentIntercept_soDragIsPropagatedToHost() {
        val docBytes = createLeftBoxInteractiveDocument(isClickable = true, isScrollable = false)
        val (_, host) = setupHostWithPlayer(docBytes)

        // Swipe inside the clickable left box (75, 250 -> 75, 50)
        performSwipe(host, 75f, 250f, 75f, 50f)

        assertTrue(
            "Host parent should intercept drag gesture when RemoteComposePlayer has a clickable component",
            host.hostInterceptedDrag,
        )
        assertFalse("Host parent disallowIntercept should remain false", host.disallowIntercept)
    }

    @Test
    fun clickableWithScrollableComponent_disallowsParentIntercept_soDragIsNotPropagatedToHost() {
        val docBytes = createLeftBoxInteractiveDocument(isClickable = true, isScrollable = true)
        val (_, host) = setupHostWithPlayer(docBytes)

        // Swipe inside the left box with clickable and scrollable (75, 250 -> 75, 50)
        performSwipe(host, 75f, 250f, 75f, 50f)

        assertFalse(
            "Host parent should not intercept drag gesture when RemoteComposePlayer has a scrollable component with clickable",
            host.hostInterceptedDrag,
        )
    }

    @Test
    fun clickableWithTouchExpression_disallowsParentIntercept_soDragIsNotPropagatedToHost() {
        val docBytes =
            createLeftBoxInteractiveDocument(isClickable = true, hasTouchExpression = true)
        val (_, host) = setupHostWithPlayer(docBytes)

        // Swipe inside the left box with clickable and TouchExpression (75, 250 -> 75, 50)
        performSwipe(host, 75f, 250f, 75f, 50f)

        assertFalse(
            "Host parent should not intercept drag gesture when RemoteComposePlayer has a TouchExpression with clickable",
            host.hostInterceptedDrag,
        )
    }

    @Test
    fun verticallyScrollableComponent_allowsParentIntercept_whenDragIsHorizontal() {
        val docBytes = createLeftBoxInteractiveDocument(isClickable = false, isScrollable = true)
        val (_, host) = setupHostWithPlayer(docBytes)

        // Swipe horizontally inside the vertically scrollable left box (75, 150 -> 225, 150)
        performSwipe(host, 75f, 150f, 225f, 150f)

        assertTrue(
            "Host parent should intercept horizontal drag gesture when RemoteComposePlayer only scrolls vertically",
            host.hostInterceptedDrag,
        )
        assertFalse(
            "Host parent disallowIntercept should be false after horizontal drag",
            host.disallowIntercept,
        )
    }

    @Test
    fun verticallyScrollableComponent_insideHorizontalScrollView_allowsScroll_whenDragIsHorizontal() {
        val docBytes = createVerticalScrollDemoDocument()
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()

        val scrollView =
            HorizontalScrollView(activity).apply { layoutParams = ViewGroup.LayoutParams(300, 300) }
        val linearLayout =
            LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams =
                    ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    )
            }

        val leftCard =
            LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(300, ViewGroup.LayoutParams.MATCH_PARENT)
            }
        linearLayout.addView(leftCard)

        val playerContainer =
            LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(300, ViewGroup.LayoutParams.MATCH_PARENT)
            }
        val playerFrame =
            FrameLayout(activity).apply {
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
            }
        val player =
            RemoteComposePlayer(activity).apply {
                layoutParams =
                    FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    )
                setDocument(docBytes)
            }
        playerFrame.addView(player)
        playerContainer.addView(playerFrame)
        linearLayout.addView(playerContainer)

        val rightCard =
            LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(300, ViewGroup.LayoutParams.MATCH_PARENT)
            }
        linearLayout.addView(rightCard)
        scrollView.addView(
            linearLayout,
            ViewGroup.LayoutParams(900, ViewGroup.LayoutParams.MATCH_PARENT),
        )

        val host = ComposeInteropHost(activity)
        host.addView(scrollView, FrameLayout.LayoutParams(300, 300))
        activity.setContentView(host)

        host.measure(
            View.MeasureSpec.makeMeasureSpec(300, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(300, View.MeasureSpec.EXACTLY),
        )
        host.layout(0, 0, 300, 300)
        scrollView.measure(
            View.MeasureSpec.makeMeasureSpec(300, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(300, View.MeasureSpec.EXACTLY),
        )
        scrollView.layout(0, 0, 300, 300)
        val bitmap = Bitmap.createBitmap(300, 300, Bitmap.Config.ARGB_8888)
        host.draw(Canvas(bitmap))

        // Scroll to player so player is visible at x=300..600
        scrollView.scrollTo(300, 0)
        assertEquals(300, scrollView.scrollX)

        // Swipe right on player (screen x=50 -> 250) to scroll towards leftCard (scrollX should
        // decrease)
        performSwipe(host, 50f, 150f, 250f, 150f, steps = 20)

        assertTrue(
            "HorizontalScrollView should have scrolled horizontally, but scrollX was ${scrollView.scrollX}",
            scrollView.scrollX < 300,
        )
    }

    @Test
    fun scrollableComponent_resetsDisallowIntercept_duringLongPressHoldBeforeTouchUp() {
        val docBytes = createLeftBoxInteractiveDocument(isClickable = false, isScrollable = true)
        val (_, host) = setupHostWithPlayer(docBytes)

        var parentLongClicked = false
        host.setOnLongClickListener {
            parentLongClicked = true
            true
        }

        // 1. Touch down on scrollable component (75, 150)
        val downTime = SystemClock.uptimeMillis()
        val downEvent =
            MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, 75f, 150f, 0)
        host.dispatchTouchEvent(downEvent)
        downEvent.recycle()

        assertTrue(
            "Disallow intercept should be true initially upon ACTION_DOWN on scrollable component",
            host.disallowIntercept,
        )

        // 2. Advance time past long-press timeout and simulate Choreographer render loop
        ShadowSystemClock.advanceBy(Duration.ofMillis(600))
        val bitmap = Bitmap.createBitmap(300, 300, Bitmap.Config.ARGB_8888)
        host.draw(Canvas(bitmap))
        ShadowLooper.idleMainLooper()

        assertTrue("Parent should have received long click during hold", parentLongClicked)
        assertFalse(
            "Disallow intercept should be reset to false when long-click is performed during hold phase",
            host.disallowIntercept,
        )

        // 3. Release finger (ACTION_UP)
        val upTime = SystemClock.uptimeMillis()
        val upEvent = MotionEvent.obtain(downTime, upTime, MotionEvent.ACTION_UP, 75f, 150f, 0)
        host.dispatchTouchEvent(upEvent)
        upEvent.recycle()

        assertFalse(
            "Disallow intercept should remain false after releasing touch (ACTION_UP)",
            host.disallowIntercept,
        )
    }

    @Test
    fun scrollableComponent_resetsDisallowIntercept_onSingleClick() {
        val docBytes = createLeftBoxInteractiveDocument(isClickable = false, isScrollable = true)
        val (_, host) = setupHostWithPlayer(docBytes)

        // 1. Touch down on scrollable component
        val downTime = SystemClock.uptimeMillis()
        val downEvent =
            MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, 75f, 150f, 0)
        host.dispatchTouchEvent(downEvent)
        downEvent.recycle()

        assertTrue(
            "Disallow intercept should be true on ACTION_DOWN for scrollable component",
            host.disallowIntercept,
        )

        // 2. Touch up without long press or drag
        val upTime = downTime + 50
        val upEvent = MotionEvent.obtain(downTime, upTime, MotionEvent.ACTION_UP, 75f, 150f, 0)
        host.dispatchTouchEvent(upEvent)
        upEvent.recycle()

        assertFalse(
            "Disallow intercept should be reset to false after click (ACTION_UP)",
            host.disallowIntercept,
        )
    }

    @Test
    fun scrollableComponent_resetsDisallowIntercept_onActionCancel() {
        val docBytes = createLeftBoxInteractiveDocument(isClickable = false, isScrollable = true)
        val (_, host) = setupHostWithPlayer(docBytes)

        // 1. Touch down on scrollable component
        val downTime = SystemClock.uptimeMillis()
        val downEvent =
            MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, 75f, 150f, 0)
        host.dispatchTouchEvent(downEvent)
        downEvent.recycle()

        assertTrue(
            "Disallow intercept should be true on ACTION_DOWN for scrollable component",
            host.disallowIntercept,
        )

        // 2. Cancel gesture
        val cancelTime = downTime + 50
        val cancelEvent =
            MotionEvent.obtain(downTime, cancelTime, MotionEvent.ACTION_CANCEL, 75f, 150f, 0)
        host.dispatchTouchEvent(cancelEvent)
        cancelEvent.recycle()

        assertFalse(
            "Disallow intercept should be reset to false after ACTION_CANCEL",
            host.disallowIntercept,
        )
    }

    @Test
    fun scrollableComponent_cancelWithoutHandledDown_isNotHandledAndKeepsHandlingTouches() {
        val docBytes = createLeftBoxInteractiveDocument(isClickable = false, isScrollable = true)
        val (player, _) = setupHostWithPlayer(docBytes)
        val inner = player.getChildAt(0) as RemoteComposeView

        // Touch down on the non-interactive right box: the document does not handle it.
        val downTime = SystemClock.uptimeMillis()
        assertWithMessage("Down on the non-interactive box should not be handled")
            .that(inner.sendTouch(downTime, MotionEvent.ACTION_DOWN, 225f, 150f))
            .isFalse()

        // b/592217475: a cancel that was not preceded by a handled down.
        assertWithMessage("Cancel without a handled down should not be handled")
            .that(inner.sendTouch(downTime, MotionEvent.ACTION_CANCEL, 225f, 150f))
            .isFalse()

        assertWithMessage("Scrollable box should still handle touches after the cancel")
            .that(inner.sendTouch(downTime + 100, MotionEvent.ACTION_DOWN, 75f, 150f))
            .isTrue()
    }

    @Test
    fun scrollableComponent_upWithoutHandledDown_isNotHandledAndKeepsHandlingTouches() {
        val docBytes = createLeftBoxInteractiveDocument(isClickable = false, isScrollable = true)
        val (player, _) = setupHostWithPlayer(docBytes)
        val inner = player.getChildAt(0) as RemoteComposeView

        // Touch down on the non-interactive right box: the document does not handle it.
        val downTime = SystemClock.uptimeMillis()
        assertWithMessage("Down on the non-interactive box should not be handled")
            .that(inner.sendTouch(downTime, MotionEvent.ACTION_DOWN, 225f, 150f))
            .isFalse()

        // b/592217475: an up that was not preceded by a handled down.
        assertWithMessage("Up without a handled down should not be handled")
            .that(inner.sendTouch(downTime, MotionEvent.ACTION_UP, 225f, 150f))
            .isFalse()

        assertWithMessage("Scrollable box should still handle touches after the up")
            .that(inner.sendTouch(downTime + 100, MotionEvent.ACTION_DOWN, 75f, 150f))
            .isTrue()
    }

    @Test
    fun scrollableComponent_cancelAfterHandledDown_isHandled() {
        val docBytes = createLeftBoxInteractiveDocument(isClickable = false, isScrollable = true)
        val (player, _) = setupHostWithPlayer(docBytes)
        val inner = player.getChildAt(0) as RemoteComposeView

        val downTime = SystemClock.uptimeMillis()
        assertWithMessage("Down on the scrollable box should be handled")
            .that(inner.sendTouch(downTime, MotionEvent.ACTION_DOWN, 75f, 150f))
            .isTrue()

        assertWithMessage("Cancel after a handled down should be handled")
            .that(inner.sendTouch(downTime, MotionEvent.ACTION_CANCEL, 75f, 150f))
            .isTrue()
    }

    private fun View.sendTouch(downTime: Long, action: Int, x: Float, y: Float): Boolean {
        val event = MotionEvent.obtain(downTime, downTime, action, x, y, 0)
        try {
            return dispatchTouchEvent(event)
        } finally {
            event.recycle()
        }
    }

    @Test
    fun scrollableComponent_resetsDisallowIntercept_onDragRelease() {
        val docBytes = createLeftBoxInteractiveDocument(isClickable = false, isScrollable = true)
        val (_, host) = setupHostWithPlayer(docBytes)

        // 1. Touch down on scrollable component (75, 250)
        val downTime = SystemClock.uptimeMillis()
        val downEvent =
            MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, 75f, 250f, 0)
        host.dispatchTouchEvent(downEvent)
        downEvent.recycle()

        assertTrue(
            "Disallow intercept should be true during touch down on scrollable component",
            host.disallowIntercept,
        )

        // 2. Drag movement
        val moveEvent =
            MotionEvent.obtain(downTime, downTime + 20, MotionEvent.ACTION_MOVE, 75f, 200f, 0)
        host.dispatchTouchEvent(moveEvent)
        moveEvent.recycle()

        assertTrue(
            "Disallow intercept should remain true during drag on scrollable component",
            host.disallowIntercept,
        )

        // 3. Release drag gesture (ACTION_UP)
        val upEvent =
            MotionEvent.obtain(downTime, downTime + 40, MotionEvent.ACTION_UP, 75f, 200f, 0)
        host.dispatchTouchEvent(upEvent)
        upEvent.recycle()

        assertFalse(
            "Disallow intercept should be reset to false when drag gesture is released",
            host.disallowIntercept,
        )
    }

    private fun setupHostWithPlayer(
        docBytes: ByteArray,
        width: Int = 300,
        height: Int = 300,
    ): Pair<RemoteComposePlayer, HostViewGroup> {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val host = HostViewGroup(activity)
        val player = RemoteComposePlayer(activity)
        player.setDocument(docBytes)
        host.addView(player, FrameLayout.LayoutParams(width, height))
        activity.setContentView(host)

        host.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY),
        )
        host.layout(0, 0, width, height)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        host.draw(Canvas(bitmap))

        return Pair(player, host)
    }

    private fun setupPlayerInParent(
        docBytes: ByteArray,
        onParentDown: () -> Unit = {},
        onParentTouch: (MotionEvent) -> Unit = {},
        width: Int = 300,
        height: Int = 300,
    ): TestFixture {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val parent = FrameLayout(activity)
        val player = RemoteComposePlayer(activity)
        player.setDocument(docBytes)

        parent.addView(player, FrameLayout.LayoutParams(width, height))
        parent.setOnTouchListener { _, event ->
            if (event.action == MotionEvent.ACTION_DOWN) {
                onParentDown()
            }
            onParentTouch(event)
            true
        }
        activity.setContentView(parent)

        // Force draw to initialize layout component bounds
        parent.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY),
        )
        parent.layout(0, 0, width, height)

        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        parent.draw(canvas)

        return TestFixture(player, parent)
    }

    private class TestFixture(val player: RemoteComposePlayer, val parent: FrameLayout) :
        AutoCloseable {
        operator fun component1(): RemoteComposePlayer = player

        operator fun component2(): FrameLayout = parent

        override fun close() {}
    }

    private class HostViewGroup(context: Context) : FrameLayout(context) {
        var disallowIntercept = false
        var hostInterceptedDrag = false

        override fun requestDisallowInterceptTouchEvent(disallowIntercept: Boolean) {
            this.disallowIntercept = disallowIntercept
            super.requestDisallowInterceptTouchEvent(disallowIntercept)
        }

        override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
            if (ev.action == MotionEvent.ACTION_DOWN) {
                disallowIntercept = false
            }
            return super.dispatchTouchEvent(ev)
        }

        override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
            if (disallowIntercept) {
                return false
            }
            if (ev.action == MotionEvent.ACTION_MOVE) {
                hostInterceptedDrag = true
                return true
            }
            return false
        }

        override fun onTouchEvent(ev: MotionEvent): Boolean {
            if (ev.action == MotionEvent.ACTION_MOVE) {
                hostInterceptedDrag = true
                return true
            }
            return super.onTouchEvent(ev)
        }
    }

    private class ComposeInteropHost(context: Context) : FrameLayout(context) {
        var disallowIntercept = false
        var isDispatching = true

        override fun requestDisallowInterceptTouchEvent(disallowIntercept: Boolean) {
            this.disallowIntercept = disallowIntercept
            super.requestDisallowInterceptTouchEvent(disallowIntercept)
        }

        override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
            if (ev.action == MotionEvent.ACTION_DOWN) {
                disallowIntercept = false
                isDispatching = true
            }
            if (!isDispatching) {
                return false
            }
            val initialDisallow = disallowIntercept
            val result = super.dispatchTouchEvent(ev)
            if (ev.action == MotionEvent.ACTION_MOVE && initialDisallow && !disallowIntercept) {
                val cancelEvent =
                    MotionEvent.obtain(
                        ev.downTime,
                        ev.eventTime,
                        MotionEvent.ACTION_CANCEL,
                        ev.x,
                        ev.y,
                        0,
                    )
                super.dispatchTouchEvent(cancelEvent)
                cancelEvent.recycle()
                isDispatching = false
            }
            return result
        }
    }

    private fun performClick(view: View, x: Float, y: Float) {
        lastEventTime += 500
        val downEvent =
            MotionEvent.obtain(lastEventTime, lastEventTime, MotionEvent.ACTION_DOWN, x, y, 0)
        view.dispatchTouchEvent(downEvent)
        downEvent.recycle()

        lastEventTime += 10
        val upEvent =
            MotionEvent.obtain(lastEventTime - 10, lastEventTime, MotionEvent.ACTION_UP, x, y, 0)
        view.dispatchTouchEvent(upEvent)
        upEvent.recycle()
    }

    private fun performDoubleClick(view: View, x: Float, y: Float) {
        val downTime1 = SystemClock.uptimeMillis()
        val downEvent1 = MotionEvent.obtain(downTime1, downTime1, MotionEvent.ACTION_DOWN, x, y, 0)
        view.dispatchTouchEvent(downEvent1)
        downEvent1.recycle()

        ShadowSystemClock.advanceBy(Duration.ofMillis(10))
        val upTime1 = SystemClock.uptimeMillis()
        val upEvent1 = MotionEvent.obtain(downTime1, upTime1, MotionEvent.ACTION_UP, x, y, 0)
        view.dispatchTouchEvent(upEvent1)
        upEvent1.recycle()

        ShadowSystemClock.advanceBy(Duration.ofMillis(50))
        val downTime2 = SystemClock.uptimeMillis()
        val downEvent2 = MotionEvent.obtain(downTime2, downTime2, MotionEvent.ACTION_DOWN, x, y, 0)
        view.dispatchTouchEvent(downEvent2)
        downEvent2.recycle()

        ShadowSystemClock.advanceBy(Duration.ofMillis(10))
        val upTime2 = SystemClock.uptimeMillis()
        val upEvent2 = MotionEvent.obtain(downTime2, upTime2, MotionEvent.ACTION_UP, x, y, 0)
        view.dispatchTouchEvent(upEvent2)
        upEvent2.recycle()

        lastEventTime = SystemClock.uptimeMillis()
    }

    private fun performLongPressHold(view: View, x: Float, y: Float, holdTimeMs: Long = 600) {
        val downTime = SystemClock.uptimeMillis()
        val downEvent = MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, x, y, 0)
        view.dispatchTouchEvent(downEvent)
        downEvent.recycle()

        // Advance system clock past the long-press timeout
        ShadowSystemClock.advanceBy(Duration.ofMillis(holdTimeMs))
        lastEventTime = SystemClock.uptimeMillis()

        // Trigger draw pass during touch hold (simulating Choreographer render loop on live device)
        val bitmap =
            Bitmap.createBitmap(
                view.width.coerceAtLeast(1),
                view.height.coerceAtLeast(1),
                Bitmap.Config.ARGB_8888,
            )
        view.draw(Canvas(bitmap))
        ShadowLooper.idleMainLooper()
    }

    private fun performLongClick(view: View, x: Float, y: Float) {
        performLongPressHold(view, x, y)
        val upTime = SystemClock.uptimeMillis()
        val downTime = upTime - 600
        val upEvent = MotionEvent.obtain(downTime, upTime, MotionEvent.ACTION_UP, x, y, 0)
        view.dispatchTouchEvent(upEvent)
        upEvent.recycle()
    }

    private fun performSwipe(
        view: View,
        startX: Float,
        startY: Float,
        endX: Float,
        endY: Float,
        steps: Int = 5,
    ) {
        lastEventTime += 500
        val downTime = lastEventTime

        val downEvent =
            MotionEvent.obtain(downTime, lastEventTime, MotionEvent.ACTION_DOWN, startX, startY, 0)
        view.dispatchTouchEvent(downEvent)
        downEvent.recycle()

        for (i in 1..steps) {
            lastEventTime += 20
            val currentX = startX + (endX - startX) * i / steps
            val currentY = startY + (endY - startY) * i / steps
            val moveEvent =
                MotionEvent.obtain(
                    downTime,
                    lastEventTime,
                    MotionEvent.ACTION_MOVE,
                    currentX,
                    currentY,
                    0,
                )
            view.dispatchTouchEvent(moveEvent)
            moveEvent.recycle()
        }

        lastEventTime += 20
        val upEvent =
            MotionEvent.obtain(downTime, lastEventTime, MotionEvent.ACTION_UP, endX, endY, 0)
        view.dispatchTouchEvent(upEvent)
        upEvent.recycle()
    }

    @Test
    fun colorTheme_coldStart_lightTheme_resolvesSystemColors() {
        val rcDoc = RemoteComposeWriter.obtain(100, 100, RcPlatformProfiles.ANDROIDX)
        val fallbackColor = 0xFFFF00FF.toInt() // Magenta fallback
        val lightColorIdx = Rc.AndroidColors.SYSTEM_ACCENT2_50
        val darkColorIdx = Rc.AndroidColors.SYSTEM_ACCENT2_800
        val colorId =
            rcDoc.addThemedColor(
                Rc.AndroidColors.GROUP,
                lightColorIdx,
                darkColorIdx,
                fallbackColor,
                fallbackColor,
            )
        rcDoc.root {
            rcDoc.box(
                RecordingModifier().backgroundId(colorId).fillMaxSize(),
                BoxLayout.CENTER,
                BoxLayout.CENTER,
            ) {}
        }
        val docBytes = rcDoc.encodeToByteArray()
        setupPlayerInParent(docBytes = docBytes, width = 100, height = 100).use { (player, parent)
            ->
            player.setTheme(Theme.LIGHT)
            val bitmap = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            parent.draw(canvas)

            val context = ApplicationProvider.getApplicationContext<Context>()
            val expectedLightColor = context.getColor(android.R.color.system_accent2_50)
            val resolvedColor =
                player.document.document.remoteComposeState.getColor(colorId.toInt())
            assertEquals(
                "Color should resolve to system_accent2_50 in light theme",
                expectedLightColor,
                resolvedColor,
            )
        }
    }

    @Test
    fun colorTheme_coldStart_darkTheme_resolvesSystemColors() {
        val rcDoc = RemoteComposeWriter.obtain(100, 100, RcPlatformProfiles.ANDROIDX)
        val fallbackColor = 0xFFFF00FF.toInt() // Magenta fallback
        val lightColorIdx = Rc.AndroidColors.SYSTEM_ACCENT2_50
        val darkColorIdx = Rc.AndroidColors.SYSTEM_ACCENT2_800
        val colorId =
            rcDoc.addThemedColor(
                Rc.AndroidColors.GROUP,
                lightColorIdx,
                darkColorIdx,
                fallbackColor,
                fallbackColor,
            )
        rcDoc.root {
            rcDoc.box(
                RecordingModifier().backgroundId(colorId).fillMaxSize(),
                BoxLayout.CENTER,
                BoxLayout.CENTER,
            ) {}
        }
        val docBytes = rcDoc.encodeToByteArray()
        setupPlayerInParent(docBytes = docBytes, width = 100, height = 100).use { (player, parent)
            ->
            player.setTheme(Theme.DARK)
            val bitmap = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            parent.draw(canvas)

            val context = ApplicationProvider.getApplicationContext<Context>()
            val expectedDarkColor = context.getColor(android.R.color.system_accent2_800)
            val resolvedColor =
                player.document.document.remoteComposeState.getColor(colorId.toInt())
            assertEquals(
                "Color should resolve to system_accent2_800 in dark theme",
                expectedDarkColor,
                resolvedColor,
            )
        }
    }

    @Test
    fun isVerticallyScrollable_returnsExpectedResult() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val emptyPlayer = RemoteComposePlayer(context)
        assertFalse(emptyPlayer.isVerticallyScrollable)
        assertFalse(emptyPlayer.isHorizontallyScrollable)

        // Non-scrollable document
        val nonScrollableBytes =
            createLeftBoxInteractiveDocument(isClickable = true, isScrollable = false)
        setupPlayerInParent(docBytes = nonScrollableBytes).use { (player, _) ->
            assertFalse(player.isVerticallyScrollable)
            assertFalse(player.isHorizontallyScrollable)
        }

        // Document with nested verticalScroll modifier
        val verticalScrollModifierBytes =
            createLeftBoxInteractiveDocument(isClickable = false, isScrollable = true)
        setupPlayerInParent(docBytes = verticalScrollModifierBytes).use { (player, _) ->
            assertTrue(player.isVerticallyScrollable)
            assertFalse(player.isHorizontallyScrollable)
        }

        // Document with RootContentBehavior.SCROLL_VERTICAL
        val rootVerticalScrollDoc =
            RemoteComposeWriter(300, 300, "test", 6, 0, RcPlatformProfiles.ANDROIDX.platform)
                .apply {
                    setRootContentBehavior(
                        RootContentBehavior.SCROLL_VERTICAL,
                        RootContentBehavior.ALIGNMENT_CENTER,
                        RootContentBehavior.NONE,
                        RootContentBehavior.NONE,
                    )
                    root {
                        box(
                            RecordingModifier().fillMaxSize(),
                            BoxLayout.CENTER,
                            BoxLayout.CENTER,
                        ) {}
                    }
                }
        setupPlayerInParent(docBytes = rootVerticalScrollDoc.encodeToByteArray()).use { (player, _)
            ->
            assertTrue(player.isVerticallyScrollable)
            assertFalse(player.isHorizontallyScrollable)
        }

        // Document with horizontalScroll modifier
        val horizontalScrollDoc =
            RemoteComposeWriter.obtain(300, 300, RcPlatformProfiles.ANDROIDX).apply {
                val scrollPos = addNamedFloat("scrollX", 0f)
                root {
                    row(
                        RecordingModifier().fillMaxSize().horizontalScroll(scrollPos),
                        RowLayout.START,
                        RowLayout.TOP,
                    ) {}
                }
            }
        setupPlayerInParent(docBytes = horizontalScrollDoc.encodeToByteArray()).use { (player, _) ->
            assertFalse(player.isVerticallyScrollable)
            assertTrue(player.isHorizontallyScrollable)
        }
    }

    @Test
    fun setDocument_compressedDocument_loads() {
        val rcDoc =
            RemoteComposeWriter(
                RcPlatformProfiles.ANDROIDX,
                RemoteComposeWriter.hTag(Header.DOC_WIDTH, 300),
                RemoteComposeWriter.hTag(Header.DOC_HEIGHT, 300),
                RemoteComposeWriter.hTag(Header.COMPRESS, Header.COMPRESSION_DEFLATE),
            )
        val scrollPositionId = rcDoc.addNamedFloat("scrollPosition", 0f)
        rcDoc.root {
            rcDoc.column(
                RecordingModifier().fillMaxSize().verticalScroll(scrollPositionId),
                ColumnLayout.START,
                ColumnLayout.TOP,
            ) {
                for (i in 1..25) {
                    rcDoc.box(
                        RecordingModifier().fillMaxWidth().height(44f),
                        BoxLayout.CENTER,
                        BoxLayout.CENTER,
                    ) {}
                }
            }
        }
        val docBytes = rcDoc.encodeToByteArray()
        assertTrue(docBytes.size < rcDoc.bufferSize())

        // setDocument() only logs load failures, so check that the content made it through.
        setupPlayerInParent(docBytes = docBytes).use { (player, _) ->
            assertTrue(player.isVerticallyScrollable)
        }
    }

    @Test
    fun isScrollable_docScrollHeader_addsDirectionsOnly() {
        // No scroll container, but the header declares vertical scrolling.
        val declared =
            RemoteComposeWriter(
                RcPlatformProfiles.ANDROIDX,
                RemoteComposeWriter.hTag(Header.DOC_WIDTH, 300),
                RemoteComposeWriter.hTag(Header.DOC_HEIGHT, 300),
                RemoteComposeWriter.hTag(Header.DOC_SCROLL, Header.SCROLL_VERTICAL),
            )
        declared.root {
            declared.box(RecordingModifier().fillMaxSize(), BoxLayout.CENTER, BoxLayout.CENTER) {}
        }
        setupPlayerInParent(docBytes = declared.encodeToByteArray()).use { (player, _) ->
            assertTrue(player.isVerticallyScrollable)
            assertFalse(player.isHorizontallyScrollable)
        }

        // A vertical scroll container, with a header that only declares horizontal scrolling: the
        // header adds its direction, and can't hide the container.
        val mixed =
            RemoteComposeWriter(
                RcPlatformProfiles.ANDROIDX,
                RemoteComposeWriter.hTag(Header.DOC_WIDTH, 300),
                RemoteComposeWriter.hTag(Header.DOC_HEIGHT, 300),
                RemoteComposeWriter.hTag(Header.DOC_SCROLL, Header.SCROLL_HORIZONTAL),
            )
        val scrollPositionId = mixed.addNamedFloat("scrollPosition", 0f)
        mixed.root {
            mixed.column(
                RecordingModifier().fillMaxSize().verticalScroll(scrollPositionId),
                ColumnLayout.START,
                ColumnLayout.TOP,
            ) {}
        }
        setupPlayerInParent(docBytes = mixed.encodeToByteArray()).use { (player, _) ->
            assertTrue(player.isVerticallyScrollable)
            assertTrue(player.isHorizontallyScrollable)
        }
    }

    @Test
    fun tabKeyTap_withTextVirtualViews_advancesFocusedPropertyOnSingleTap() {
        val writer =
            RemoteComposeWriterAndroid(
                AndroidxRcPlatformServices(),
                CoreDocument.DOCUMENT_API_LEVEL,
                RemoteComposeWriter.hTag(Header.DOC_WIDTH, 300),
                RemoteComposeWriter.hTag(Header.DOC_HEIGHT, 300),
                RemoteComposeWriter.hTag(Header.DOC_CONTENT_DESCRIPTION, "FocusTest"),
                RemoteComposeWriter.hTag(
                    Header.DOC_PROFILES,
                    RcProfiles.PROFILE_ANDROIDX or RcProfiles.PROFILE_EXPERIMENTAL,
                ),
            )
        var lookup1 = 0
        var lookup2 = 0
        var lookup3 = 0
        writer.root {
            writer.column(RecordingModifier().fillMaxSize(), ColumnLayout.START, ColumnLayout.TOP) {
                val titleId = writer.addText("Title virtual view")
                writer.textComponent(
                    RecordingModifier(),
                    titleId,
                    Color.BLACK,
                    24f,
                    0,
                    400f,
                    null,
                    TextLayout.TEXT_ALIGN_START,
                    0,
                    1,
                ) {}

                val label1 = writer.addText("Box 1")
                writer.box(
                    RecordingModifier()
                        .size(80, 80)
                        .propertyBundle(
                            1,
                            0,
                            intArrayOf(PropertyKeys.FOCUSED),
                            intArrayOf(FocusManager.FOCUSED_TRUE),
                        ),
                    BoxLayout.CENTER,
                    BoxLayout.CENTER,
                ) {
                    lookup1 =
                        (writer.addPropertyBundleLookup(
                                PropertyKeys.FOCUSED,
                                FocusManager.FOCUSED_FALSE,
                            ) - 0x100000000L)
                            .toInt()
                    writer.textComponent(
                        RecordingModifier(),
                        label1,
                        Color.BLACK,
                        18f,
                        0,
                        400f,
                        null,
                        TextLayout.TEXT_ALIGN_CENTER,
                        0,
                        1,
                    ) {}
                }

                val label2 = writer.addText("Box 2")
                writer.box(
                    RecordingModifier()
                        .size(80, 80)
                        .propertyBundle(
                            2,
                            0,
                            intArrayOf(PropertyKeys.FOCUSED),
                            intArrayOf(FocusManager.FOCUSED_FALSE),
                        ),
                    BoxLayout.CENTER,
                    BoxLayout.CENTER,
                ) {
                    lookup2 =
                        (writer.addPropertyBundleLookup(
                                PropertyKeys.FOCUSED,
                                FocusManager.FOCUSED_FALSE,
                            ) - 0x100000000L)
                            .toInt()
                    writer.textComponent(
                        RecordingModifier(),
                        label2,
                        Color.BLACK,
                        18f,
                        0,
                        400f,
                        null,
                        TextLayout.TEXT_ALIGN_CENTER,
                        0,
                        1,
                    ) {}
                }

                val label3 = writer.addText("Box 3")
                writer.box(
                    RecordingModifier()
                        .size(80, 80)
                        .propertyBundle(
                            3,
                            0,
                            intArrayOf(PropertyKeys.FOCUSED),
                            intArrayOf(FocusManager.FOCUSED_FALSE),
                        ),
                    BoxLayout.CENTER,
                    BoxLayout.CENTER,
                ) {
                    lookup3 =
                        (writer.addPropertyBundleLookup(
                                PropertyKeys.FOCUSED,
                                FocusManager.FOCUSED_FALSE,
                            ) - 0x100000000L)
                            .toInt()
                    writer.textComponent(
                        RecordingModifier(),
                        label3,
                        Color.BLACK,
                        18f,
                        0,
                        400f,
                        null,
                        TextLayout.TEXT_ALIGN_CENTER,
                        0,
                        1,
                    ) {}
                }
            }
        }

        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val parent = FrameLayout(activity)
        val player = RemoteComposePlayer(activity)
        val encoded = writer.encodeToByteArray()
        player.setDocument(RemoteDocument(encoded))
        parent.addView(player, FrameLayout.LayoutParams(300, 300))
        activity.setContentView(parent)
        parent.measure(
            View.MeasureSpec.makeMeasureSpec(300, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(300, View.MeasureSpec.EXACTLY),
        )
        parent.layout(0, 0, 300, 300)
        parent.draw(Canvas(Bitmap.createBitmap(300, 300, Bitmap.Config.ARGB_8888)))

        assertThat(player.requestFocus()).isTrue()
        val rc = player.mInner.remoteContext
        assertThat(rc.getInteger(lookup1)).isEqualTo(1)
        assertThat(rc.getInteger(lookup2)).isEqualTo(0)
        assertThat(rc.getInteger(lookup3)).isEqualTo(0)

        // 1st single TAB tap moves focus immediately from Box 1 -> Box 2 (not swallowed by a11y
        // text virtual views)
        assertThat(parent.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_TAB)))
            .isTrue()
        assertThat(parent.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_TAB)))
            .isFalse()
        assertThat(rc.getInteger(lookup1)).isEqualTo(0)
        assertThat(rc.getInteger(lookup2)).isEqualTo(1)
        assertThat(rc.getInteger(lookup3)).isEqualTo(0)

        // 2nd single TAB tap moves focus immediately from Box 2 -> Box 3
        assertThat(parent.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_TAB)))
            .isTrue()
        assertThat(parent.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_TAB)))
            .isFalse()
        assertThat(rc.getInteger(lookup1)).isEqualTo(0)
        assertThat(rc.getInteger(lookup2)).isEqualTo(0)
        assertThat(rc.getInteger(lookup3)).isEqualTo(1)

        // 3rd single TAB tap wraps focus back from Box 3 -> Box 1
        assertThat(parent.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_TAB)))
            .isTrue()
        assertThat(parent.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_TAB)))
            .isFalse()
        assertThat(rc.getInteger(lookup1)).isEqualTo(1)
        assertThat(rc.getInteger(lookup2)).isEqualTo(0)
        assertThat(rc.getInteger(lookup3)).isEqualTo(0)

        // Shift+TAB wraps focus backward from Box 1 -> Box 3
        assertThat(
                parent.dispatchKeyEvent(
                    KeyEvent(
                        0L,
                        0L,
                        KeyEvent.ACTION_DOWN,
                        KeyEvent.KEYCODE_TAB,
                        0,
                        KeyEvent.META_SHIFT_ON,
                    )
                )
            )
            .isTrue()
        assertThat(parent.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_TAB)))
            .isFalse()
        assertThat(rc.getInteger(lookup1)).isEqualTo(0)
        assertThat(rc.getInteger(lookup2)).isEqualTo(0)
        assertThat(rc.getInteger(lookup3)).isEqualTo(1)

        // Arrow keys navigate vertically between boxes without falling through to a11y text
        // virtual views, and stop at edges / directions with no neighbor.
        assertThat(
                parent.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP))
            )
            .isTrue()
        assertThat(parent.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_UP)))
            .isFalse()
        assertThat(rc.getInteger(lookup1)).isEqualTo(0)
        assertThat(rc.getInteger(lookup2)).isEqualTo(1)
        assertThat(rc.getInteger(lookup3)).isEqualTo(0)

        assertThat(
                parent.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP))
            )
            .isTrue()
        assertThat(rc.getInteger(lookup1)).isEqualTo(1)
        assertThat(rc.getInteger(lookup2)).isEqualTo(0)
        assertThat(rc.getInteger(lookup3)).isEqualTo(0)

        // Pressing UP at Box 1 stops at the edge and must not focus the title text virtual view.
        assertThat(
                parent.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP))
            )
            .isFalse()
        assertThat(rc.getInteger(lookup1)).isEqualTo(1)

        // Pressing DOWN moves Box 1 -> Box 2 -> Box 3, then stops at the bottom edge.
        assertThat(
                parent.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN))
            )
            .isTrue()
        assertThat(rc.getInteger(lookup2)).isEqualTo(1)
        assertThat(
                parent.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN))
            )
            .isTrue()
        assertThat(rc.getInteger(lookup3)).isEqualTo(1)
        assertThat(
                parent.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN))
            )
            .isFalse()

        // Horizontal arrows have no horizontal neighbor and return false without altering focus.
        for (horizontalKey in intArrayOf(KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT)) {
            assertThat(parent.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, horizontalKey)))
                .isFalse()
            assertThat(parent.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, horizontalKey)))
                .isFalse()
        }
        assertThat(rc.getInteger(lookup1)).isEqualTo(0)
        assertThat(rc.getInteger(lookup2)).isEqualTo(0)
        assertThat(rc.getInteger(lookup3)).isEqualTo(1)
    }

    @Test
    fun documentWithoutPropertyBundle_keepsFocusSystemInactive() {
        val writer =
            RemoteComposeWriterAndroid(
                AndroidxRcPlatformServices(),
                CoreDocument.DOCUMENT_API_LEVEL,
                RemoteComposeWriter.hTag(Header.DOC_WIDTH, 300),
                RemoteComposeWriter.hTag(Header.DOC_HEIGHT, 300),
                RemoteComposeWriter.hTag(Header.DOC_CONTENT_DESCRIPTION, "NoFocusTest"),
                RemoteComposeWriter.hTag(
                    Header.DOC_PROFILES,
                    RcProfiles.PROFILE_ANDROIDX or RcProfiles.PROFILE_EXPERIMENTAL,
                ),
            )
        writer.root {
            writer.column(RecordingModifier().fillMaxSize(), ColumnLayout.START, ColumnLayout.TOP) {
                writer.box(RecordingModifier().size(80, 80), BoxLayout.CENTER, BoxLayout.CENTER) {}
                writer.box(RecordingModifier().size(80, 80), BoxLayout.CENTER, BoxLayout.CENTER) {}
            }
        }

        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val parent = FrameLayout(activity)
        val player = RemoteComposePlayer(activity)
        player.setDocument(RemoteDocument(writer.encodeToByteArray()))
        parent.addView(player, FrameLayout.LayoutParams(300, 300))
        activity.setContentView(parent)
        parent.measure(
            View.MeasureSpec.makeMeasureSpec(300, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(300, View.MeasureSpec.EXACTLY),
        )
        parent.layout(0, 0, 300, 300)
        parent.draw(Canvas(Bitmap.createBitmap(300, 300, Bitmap.Config.ARGB_8888)))

        assertThat(player.mInner.hasFocusableComponents()).isFalse()
        assertThat(player.mInner.isFocusable).isFalse()
        assertThat(player.mInner.defaultFocusHighlightEnabled).isTrue()
    }

    @Test
    fun focusEntry_withInitiallyUnfocusedBoxes_focusesFirstBoxAndDisablesDefaultHighlight() {
        val writer =
            RemoteComposeWriterAndroid(
                AndroidxRcPlatformServices(),
                CoreDocument.DOCUMENT_API_LEVEL,
                RemoteComposeWriter.hTag(Header.DOC_WIDTH, 300),
                RemoteComposeWriter.hTag(Header.DOC_HEIGHT, 300),
                RemoteComposeWriter.hTag(Header.DOC_CONTENT_DESCRIPTION, "FocusEntryTest"),
                RemoteComposeWriter.hTag(
                    Header.DOC_PROFILES,
                    RcProfiles.PROFILE_ANDROIDX or RcProfiles.PROFILE_EXPERIMENTAL,
                ),
            )
        val lookups = IntArray(3)
        writer.root {
            writer.column(RecordingModifier().fillMaxSize(), ColumnLayout.START, ColumnLayout.TOP) {
                for (i in 0 until 3) {
                    writer.box(
                        RecordingModifier()
                            .size(80, 80)
                            .propertyBundle(
                                i + 1,
                                0,
                                intArrayOf(PropertyKeys.FOCUSED),
                                intArrayOf(FocusManager.FOCUSED_FALSE),
                            ),
                        BoxLayout.CENTER,
                        BoxLayout.CENTER,
                    ) {
                        lookups[i] =
                            (writer.addPropertyBundleLookup(
                                    PropertyKeys.FOCUSED,
                                    FocusManager.FOCUSED_FALSE,
                                ) - 0x100000000L)
                                .toInt()
                    }
                }
            }
        }

        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val parent = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        val externalSibling =
            View(activity).apply {
                isFocusable = true
                isFocusableInTouchMode = true
            }
        val player = RemoteComposePlayer(activity)
        player.setDocument(RemoteDocument(writer.encodeToByteArray()))
        parent.addView(externalSibling, LinearLayout.LayoutParams(300, 50))
        parent.addView(player, LinearLayout.LayoutParams(300, 300))
        activity.setContentView(parent)
        parent.measure(
            View.MeasureSpec.makeMeasureSpec(300, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(350, View.MeasureSpec.EXACTLY),
        )
        parent.layout(0, 0, 300, 350)
        parent.draw(Canvas(Bitmap.createBitmap(300, 350, Bitmap.Config.ARGB_8888)))

        val rc = player.mInner.remoteContext
        assertThat(player.mInner.defaultFocusHighlightEnabled).isFalse()

        val focusables = ArrayList<View>()
        player.addFocusables(focusables, View.FOCUS_FORWARD, View.FOCUSABLES_ALL)
        assertThat(focusables).containsExactly(player.mInner)

        // While external sibling holds focus, no box inside the player is focused.
        assertThat(externalSibling.requestFocus()).isTrue()
        assertThat(player.mInner.isFocused).isFalse()
        assertThat(rc.getInteger(lookups[0])).isEqualTo(0)
        assertThat(rc.getInteger(lookups[1])).isEqualTo(0)
        assertThat(rc.getInteger(lookups[2])).isEqualTo(0)

        // Focusing the player forward focuses Box 0 immediately on entry.
        assertThat(player.requestFocus(View.FOCUS_FORWARD, null)).isTrue()
        assertThat(player.mInner.isFocused).isTrue()
        assertThat(rc.getInteger(lookups[0])).isEqualTo(1)
        assertThat(rc.getInteger(lookups[1])).isEqualTo(0)
        assertThat(rc.getInteger(lookups[2])).isEqualTo(0)

        // TAB advances Box 0 -> Box 1 -> Box 2, then returns false at end to hand off focus.
        assertThat(parent.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_TAB)))
            .isTrue()
        assertThat(parent.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_TAB)))
            .isFalse()
        assertThat(rc.getInteger(lookups[0])).isEqualTo(0)
        assertThat(rc.getInteger(lookups[1])).isEqualTo(1)
        assertThat(rc.getInteger(lookups[2])).isEqualTo(0)

        assertThat(parent.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_TAB)))
            .isTrue()
        assertThat(parent.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_TAB)))
            .isFalse()
        assertThat(rc.getInteger(lookups[0])).isEqualTo(0)
        assertThat(rc.getInteger(lookups[1])).isEqualTo(0)
        assertThat(rc.getInteger(lookups[2])).isEqualTo(1)

        assertThat(parent.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_TAB)))
            .isFalse()

        // Moving focus back to the external sibling clears focus inside the document.
        assertThat(externalSibling.requestFocus()).isTrue()
        assertThat(player.mInner.isFocused).isFalse()
        assertThat(rc.getInteger(lookups[0])).isEqualTo(0)
        assertThat(rc.getInteger(lookups[1])).isEqualTo(0)
        assertThat(rc.getInteger(lookups[2])).isEqualTo(0)

        // Focusing the player backward focuses the last box (Box 2) immediately on entry.
        assertThat(player.requestFocus(View.FOCUS_BACKWARD, null)).isTrue()
        assertThat(player.mInner.isFocused).isTrue()
        assertThat(rc.getInteger(lookups[0])).isEqualTo(0)
        assertThat(rc.getInteger(lookups[1])).isEqualTo(0)
        assertThat(rc.getInteger(lookups[2])).isEqualTo(1)
    }

    companion object {
        private fun createLeftBoxInteractiveDocument(
            isClickable: Boolean = false,
            isScrollable: Boolean = false,
            isTouchUp: Boolean = false,
            hasTouchExpression: Boolean = false,
        ): ByteArray {
            return createLeftBoxInteractiveDocumentWithActionId(
                    isClickable,
                    isScrollable,
                    isTouchUp,
                    hasTouchExpression,
                )
                .first
        }

        private fun createVerticalScrollDemoDocument(): ByteArray {
            val rcDoc = RemoteComposeWriter.obtain(300, 300, RcPlatformProfiles.ANDROIDX)
            val scrollPositionId = rcDoc.addNamedFloat("scrollPosition", 0f)
            rcDoc.root {
                rcDoc.column(
                    RecordingModifier().fillMaxSize().verticalScroll(scrollPositionId),
                    ColumnLayout.START,
                    ColumnLayout.TOP,
                ) {
                    for (i in 1..25) {
                        rcDoc.box(
                            RecordingModifier().fillMaxWidth().height(44f),
                            BoxLayout.CENTER,
                            BoxLayout.CENTER,
                        ) {}
                    }
                }
            }
            return rcDoc.encodeToByteArray()
        }

        private fun createLeftBoxInteractiveDocumentWithActionId(
            isClickable: Boolean = false,
            isScrollable: Boolean = false,
            isTouchUp: Boolean = false,
            hasTouchExpression: Boolean = false,
        ): Pair<ByteArray, Int> {
            val rcDoc = RemoteComposeWriter.obtain(300, 300, RcPlatformProfiles.ANDROIDX)
            val actionTextId = rcDoc.addText("myActionName")
            val scrollPositionId = rcDoc.addNamedFloat("scrollPosition", 0f)
            rcDoc.root {
                rcDoc.row(RecordingModifier().fillMaxSize(), RowLayout.START, RowLayout.CENTER) {
                    var leftModifier = RecordingModifier().width(150f).fillMaxHeight()
                    if (isTouchUp) {
                        leftModifier =
                            leftModifier
                                .onTouchDown(HostAction(0))
                                .onTouchUp(HostAction(actionTextId))
                    }
                    if (isClickable) {
                        leftModifier = leftModifier.onClick(HostAction(actionTextId))
                    }
                    if (isScrollable) {
                        leftModifier = leftModifier.verticalScroll(scrollPositionId)
                    }
                    rcDoc.box(leftModifier, BoxLayout.CENTER, BoxLayout.CENTER) {
                        if (hasTouchExpression) {
                            rcDoc.addTouch(
                                0f,
                                0f,
                                100f,
                                TouchExpression.STOP_GENTLY,
                                0f,
                                0,
                                null,
                                null,
                                RemoteContext.FLOAT_TOUCH_POS_Y,
                                1f,
                                Rc.FloatExpression.MUL,
                            )
                        }
                    }
                    rcDoc.box(
                        RecordingModifier().width(150f).fillMaxHeight(),
                        BoxLayout.CENTER,
                        BoxLayout.CENTER,
                    ) {}
                }
            }
            return Pair(rcDoc.encodeToByteArray(), actionTextId)
        }
    }
}
