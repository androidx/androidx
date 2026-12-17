/*
 * Copyright (C) 2025 The Android Open Source Project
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

package androidx.ink.authoring.compose

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import androidx.activity.compose.setContent
import androidx.annotation.ColorInt
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.ink.authoring.testing.InputStreamCreator
import androidx.ink.authoring.testing.MultiTouchInputCreator
import androidx.ink.brush.Brush
import androidx.ink.brush.BrushFamily
import androidx.ink.brush.BrushPaint
import androidx.ink.brush.BrushTip
import androidx.ink.brush.ExperimentalInkAnimationApi
import androidx.ink.brush.StockBrushes
import androidx.ink.brush.StockBrushes.MarkerVersion
import androidx.ink.brush.TextureBitmapStore
import androidx.ink.nativeloader.InkInternalOnlyApi
import androidx.ink.rendering.android.canvas.CanvasStrokeRenderer
import androidx.ink.strokes.InProgressStroke
import androidx.ink.strokes.Stroke
import androidx.ink.strokes.StrokePaintAnimationClock
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.Espresso.onIdle
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.screenshot.AndroidXScreenshotTestRule
import androidx.test.screenshot.assertAgainstGolden
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@SdkSuppress(minSdkVersion = 35, maxSdkVersion = 35)
@RunWith(AndroidJUnit4::class)
@LargeTest
@OptIn(InkInternalOnlyApi::class)
class InProgressStrokesTest {

    @get:Rule
    val activityScenarioRule = ActivityScenarioRule(InProgressStrokesTestActivity::class.java)

    private val context = ApplicationProvider.getApplicationContext<Context>()

    @get:Rule val screenshotRule = AndroidXScreenshotTestRule(SCREENSHOT_GOLDEN_DIRECTORY)

    /**
     * Accumulates results for the entire test to minimize how often the tests need to be repeated
     * when updates to the goldens are necessary.
     */
    private val screenshotFailureMessages = mutableListOf<String>()

    @Test
    fun downEvent_showsStrokeWithNoCallback() {
        val stylusInputStream =
            InputStreamCreator.stylusLine(startX = 25F, startY = 25F, endX = 105F, endY = 205F)
        activityScenarioRule.scenario.onActivity { activity ->
            activity.init(
                nextBrush = {
                    Brush.createWithColorIntArgb(
                        StockBrushes.marker(MarkerVersion.V1),
                        AVOCADO_GREEN,
                        25F,
                        0.1F,
                    )
                }
            )
        }
        yieldingSleep()

        activityScenarioRule.scenario.onActivity { activity ->
            activity.rootView.dispatchTouchEvent(stylusInputStream.getDownEvent())
        }

        // Single dot.
        assertThatTakingScreenshotMatchesGolden("down")
        activityScenarioRule.scenario.onActivity { activity ->
            assertThat(activity.finishedStrokeCohorts).isEmpty()
        }
    }

    @Test
    fun downAndMoveEvents_showsStrokeWithNoCallback() {
        val stylusInputStream =
            InputStreamCreator.stylusLine(startX = 25F, startY = 25F, endX = 105F, endY = 205F)
        activityScenarioRule.scenario.onActivity { activity ->
            activity.init(
                nextBrush = {
                    Brush.createWithColorIntArgb(
                        StockBrushes.marker(MarkerVersion.V1),
                        AVOCADO_GREEN,
                        25F,
                        0.1F,
                    )
                }
            )
        }
        yieldingSleep()

        activityScenarioRule.scenario.onActivity { activity ->
            activity.rootView.dispatchTouchEvent(stylusInputStream.getDownEvent())
            activity.rootView.dispatchTouchEvent(stylusInputStream.getNextMoveEvent())
        }

        // Line with constant thickness.
        assertThatTakingScreenshotMatchesGolden("down_and_move")
        activityScenarioRule.scenario.onActivity { activity ->
            assertThat(activity.finishedStrokeCohorts).isEmpty()
        }
    }

    @Test
    fun downAndUpEvents_sendsCallback() {
        val stylusInputStream =
            InputStreamCreator.stylusLine(startX = 25F, startY = 25F, endX = 105F, endY = 205F)
        val testActivity = initAndAwaitLayout { activity ->
            activity.init(
                nextBrush = {
                    Brush.createWithColorIntArgb(
                        StockBrushes.marker(MarkerVersion.V1),
                        AVOCADO_GREEN,
                        25F,
                        0.1F,
                    )
                }
            )
        }

        activityScenarioRule.scenario.onActivity { activity ->
            activity.rootView.dispatchTouchEvent(stylusInputStream.getDownEvent())
            activity.rootView.dispatchTouchEvent(stylusInputStream.getUpEvent())
        }
        awaitCondition("Expected finished stroke cohort") {
            testActivity.finishedStrokeCohortCount.get() >= 1
        }

        activityScenarioRule.scenario.onActivity { activity ->
            assertThat(activity.finishedStrokeCohorts).hasSize(1)
            assertThat(activity.finishedStrokeCohorts[0]).hasSize(1)
        }
    }

    @Test
    fun downAndMoveAndUpEvents_sendsCallback() {
        val stylusInputStream =
            InputStreamCreator.stylusLine(startX = 25F, startY = 25F, endX = 105F, endY = 205F)
        val testActivity = initAndAwaitLayout { activity ->
            activity.init(
                nextBrush = {
                    Brush.createWithColorIntArgb(
                        StockBrushes.marker(MarkerVersion.V1),
                        AVOCADO_GREEN,
                        25F,
                        0.1F,
                    )
                }
            )
        }

        activityScenarioRule.scenario.onActivity { activity ->
            activity.rootView.dispatchTouchEvent(stylusInputStream.getDownEvent())
            activity.rootView.dispatchTouchEvent(stylusInputStream.getNextMoveEvent())
            activity.rootView.dispatchTouchEvent(stylusInputStream.getUpEvent())
        }
        awaitCondition("Expected finished stroke cohort") {
            testActivity.finishedStrokeCohortCount.get() >= 1
        }

        activityScenarioRule.scenario.onActivity { activity ->
            assertThat(activity.finishedStrokeCohorts).hasSize(1)
            assertThat(activity.finishedStrokeCohorts[0]).hasSize(1)
        }
    }

    @Test
    fun downAndMoveEvents_withNonIdentityTransforms_showsStrokeWithNoCallback() {
        val stylusInputStream =
            InputStreamCreator.stylusLine(startX = 25F, startY = 25F, endX = 105F, endY = 205F)
        activityScenarioRule.scenario.onActivity { activity ->
            activity.init(
                nextBrush = {
                    Brush.createWithColorIntArgb(
                        StockBrushes.marker(MarkerVersion.V1),
                        AVOCADO_GREEN,
                        25F,
                        0.1F,
                    )
                },
                nextPointerEventToWorldTransform = { Matrix().apply { scale(x = 2F, y = 3F) } },
                nextStrokeToWorldTransform = { Matrix().apply { translate(x = 50F, y = 100F) } },
            )
        }
        yieldingSleep()

        activityScenarioRule.scenario.onActivity { activity ->
            activity.rootView.dispatchTouchEvent(stylusInputStream.getDownEvent())
            activity.rootView.dispatchTouchEvent(stylusInputStream.getNextMoveEvent())
        }

        // Line that matches start and end point of down_and_move, but is thinner and skewed.
        assertThatTakingScreenshotMatchesGolden("down_and_move_non_identity_transform")
        activityScenarioRule.scenario.onActivity { activity ->
            assertThat(activity.finishedStrokeCohorts).isEmpty()
        }
    }

    @Test
    fun downAndConsumedMoveEvents_cancelsStrokeWithNoCallback() {
        val stylusInputStream =
            InputStreamCreator.stylusLine(startX = 25F, startY = 25F, endX = 105F, endY = 205F)
        activityScenarioRule.scenario.onActivity { activity ->
            activity.init(
                consumeMoveTouchEventOfPointerNumber = 0,
                nextBrush = {
                    Brush.createWithColorIntArgb(
                        StockBrushes.marker(MarkerVersion.V1),
                        AVOCADO_GREEN,
                        25F,
                        0.1F,
                    )
                },
            )
        }
        yieldingSleep()

        activityScenarioRule.scenario.onActivity { activity ->
            activity.rootView.dispatchTouchEvent(stylusInputStream.getDownEvent())
            activity.rootView.dispatchTouchEvent(stylusInputStream.getNextMoveEvent())
        }

        // Empty screen.
        assertThatTakingScreenshotMatchesGolden("down_and_consumed_move")
        activityScenarioRule.scenario.onActivity { activity ->
            assertThat(activity.finishedStrokeCohorts).isEmpty()
        }
    }

    @Test
    fun twoSimultaneousStrokesDownAndMoveAndFinish_oneCallbackWithBothStrokes() {
        val inputStream =
            MultiTouchInputCreator.rotate90DegreesClockwise(centerX = 200F, centerY = 300F)
        var usedFirstBrush = false
        val testActivity = initAndAwaitLayout { activity ->
            activity.init(
                nextBrush = {
                    Brush.createWithColorIntArgb(
                            StockBrushes.marker(MarkerVersion.V1),
                            if (!usedFirstBrush) AVOCADO_GREEN else DEEP_PURPLE,
                            if (!usedFirstBrush) 25F else 15F,
                            0.1F,
                        )
                        .also { usedFirstBrush = true }
                }
            )
        }

        activityScenarioRule.scenario.onActivity { activity ->
            inputStream.runGestureWith { event -> activity.rootView.dispatchTouchEvent(event) }
        }
        awaitCondition("Expected finished stroke cohort with both strokes") {
            testActivity.finishedStrokeCohortCount.get() >= 1
        }

        activityScenarioRule.scenario.onActivity { activity ->
            assertThat(activity.finishedStrokeCohorts).hasSize(1)
            assertThat(activity.finishedStrokeCohorts[0]).hasSize(2)
        }
    }

    @Test
    fun twoSimultaneousStrokesDownAndMove_moveOfFirstConsumed_showsSecondStrokeWithNoCallback() {
        val inputStream =
            MultiTouchInputCreator.rotate90DegreesClockwise(centerX = 200F, centerY = 300F)
        var usedFirstBrush = false
        activityScenarioRule.scenario.onActivity { activity ->
            activity.init(
                nextBrush = {
                    Brush.createWithColorIntArgb(
                            StockBrushes.marker(MarkerVersion.V1),
                            if (!usedFirstBrush) AVOCADO_GREEN else DEEP_PURPLE,
                            if (!usedFirstBrush) 25F else 15F,
                            0.1F,
                        )
                        .also { usedFirstBrush = true }
                },
                consumeMoveTouchEventOfPointerNumber = 0,
            )
        }
        yieldingSleep()

        activityScenarioRule.scenario.onActivity { activity ->
            inputStream.runGestureWith { event ->
                when (event.actionMasked) {
                    // Don't process any up events to keep the strokes as in progress.
                    MotionEvent.ACTION_UP,
                    MotionEvent.ACTION_POINTER_UP -> return@runGestureWith
                    else -> activity.rootView.dispatchTouchEvent(event)
                }
            }
        }
        yieldingSleep()

        // Just a purple stroke.
        assertThatTakingScreenshotMatchesGolden("two_simultaneous_down_and_move_first_consumed")
        activityScenarioRule.scenario.onActivity { activity ->
            assertThat(activity.finishedStrokeCohorts).isEmpty()
        }
    }

    @Test
    fun twoSimultaneousStrokesDownAndMove_moveOfSecondConsumed_showsFirstStrokeWithNoCallback() {
        val inputStream =
            MultiTouchInputCreator.rotate90DegreesClockwise(centerX = 200F, centerY = 300F)
        var usedFirstBrush = false
        activityScenarioRule.scenario.onActivity { activity ->
            activity.init(
                nextBrush = {
                    Brush.createWithColorIntArgb(
                            StockBrushes.marker(MarkerVersion.V1),
                            if (!usedFirstBrush) AVOCADO_GREEN else DEEP_PURPLE,
                            if (!usedFirstBrush) 25F else 15F,
                            0.1F,
                        )
                        .also { usedFirstBrush = true }
                },
                consumeMoveTouchEventOfPointerNumber = 1,
            )
        }
        yieldingSleep()

        activityScenarioRule.scenario.onActivity { activity ->
            inputStream.runGestureWith { event ->
                when (event.action) {
                    // Don't process any up events to keep the strokes as in progress.
                    MotionEvent.ACTION_UP,
                    MotionEvent.ACTION_POINTER_UP -> return@runGestureWith
                    else -> activity.rootView.dispatchTouchEvent(event)
                }
            }
        }
        yieldingSleep()

        // Just a green stroke.
        assertThatTakingScreenshotMatchesGolden("two_simultaneous_down_and_move_second_consumed")
        activityScenarioRule.scenario.onActivity { activity ->
            assertThat(activity.finishedStrokeCohorts).isEmpty()
        }
    }

    @Test
    fun downEvent_withMaskPath_showsMaskedStrokeWithNoCallback() {
        val stylusInputStream =
            InputStreamCreator.stylusLine(startX = 25F, startY = 25F, endX = 105F, endY = 205F)
        activityScenarioRule.scenario.onActivity { activity ->
            activity.init(
                nextBrush = {
                    Brush.createWithColorIntArgb(
                        StockBrushes.marker(MarkerVersion.V1),
                        AVOCADO_GREEN,
                        25F,
                        0.1F,
                    )
                },
                // A rounded rectangle cutout in the center of the first input point.
                maskPath =
                    Path().apply {
                        addRoundRect(
                            RoundRect(
                                left = 20F,
                                top = 20F,
                                right = 30F,
                                bottom = 30F,
                                radiusX = 3F,
                                radiusY = 3F,
                            )
                        )
                    },
            )
        }
        yieldingSleep()

        activityScenarioRule.scenario.onActivity { activity ->
            activity.rootView.dispatchTouchEvent(stylusInputStream.getDownEvent())
        }

        // Single dot.
        assertThatTakingScreenshotMatchesGolden("down_with_mask_path")
        activityScenarioRule.scenario.onActivity { activity ->
            assertThat(activity.finishedStrokeCohorts).isEmpty()
        }
    }

    /**
     * Verifies that when a stroke is started on one input device and interrupted by a second input
     * device with a different source and tool type (causing Compose to issue a synthetic cancel
     * while the first device remains pressed), continuing move and up events from the first device
     * do not crash and a subsequent stroke completes normally.
     */
    @Test
    fun concurrentInputFromDifferentDevicesAndToolTypes_doesNotCrashAndAllowsSubsequentStroke() {
        val testActivity = initAndAwaitLayout { activity ->
            activity.init(
                nextBrush = {
                    Brush.createWithColorIntArgb(
                        StockBrushes.marker(MarkerVersion.V1),
                        AVOCADO_GREEN,
                        25F,
                        0.1F,
                    )
                }
            )
        }

        val baseTime = SystemClock.uptimeMillis()
        activityScenarioRule.scenario.onActivity { activity ->
            // Device 1 (mouse) starts a stroke.
            dispatchMotionEvent(
                activity = activity,
                downTime = baseTime,
                eventTime = baseTime,
                action = MotionEvent.ACTION_DOWN,
                x = 25F,
                y = 25F,
                toolType = MotionEvent.TOOL_TYPE_MOUSE,
                source = InputDevice.SOURCE_MOUSE,
                deviceId = 1,
            )
            dispatchMotionEvent(
                activity = activity,
                downTime = baseTime,
                eventTime = baseTime + 10,
                action = MotionEvent.ACTION_MOVE,
                x = 50F,
                y = 50F,
                toolType = MotionEvent.TOOL_TYPE_MOUSE,
                source = InputDevice.SOURCE_MOUSE,
                deviceId = 1,
            )

            // Device 2 (touchpad/finger) interrupts while device 1 is active.
            dispatchMotionEvent(
                activity = activity,
                downTime = baseTime + 20,
                eventTime = baseTime + 20,
                action = MotionEvent.ACTION_DOWN,
                x = 100F,
                y = 100F,
                toolType = MotionEvent.TOOL_TYPE_FINGER,
                source = InputDevice.SOURCE_TOUCHSCREEN,
                deviceId = 2,
            )
            dispatchMotionEvent(
                activity = activity,
                downTime = baseTime + 20,
                eventTime = baseTime + 30,
                action = MotionEvent.ACTION_MOVE,
                x = 120F,
                y = 120F,
                toolType = MotionEvent.TOOL_TYPE_FINGER,
                source = InputDevice.SOURCE_TOUCHSCREEN,
                deviceId = 2,
            )

            // Device 1 continues moving while device 2 is down, then both lift up.
            dispatchMotionEvent(
                activity = activity,
                downTime = baseTime,
                eventTime = baseTime + 40,
                action = MotionEvent.ACTION_MOVE,
                x = 75F,
                y = 75F,
                toolType = MotionEvent.TOOL_TYPE_MOUSE,
                source = InputDevice.SOURCE_MOUSE,
                deviceId = 1,
            )
            dispatchMotionEvent(
                activity = activity,
                downTime = baseTime + 20,
                eventTime = baseTime + 50,
                action = MotionEvent.ACTION_UP,
                x = 120F,
                y = 120F,
                toolType = MotionEvent.TOOL_TYPE_FINGER,
                source = InputDevice.SOURCE_TOUCHSCREEN,
                deviceId = 2,
            )
            dispatchMotionEvent(
                activity = activity,
                downTime = baseTime,
                eventTime = baseTime + 60,
                action = MotionEvent.ACTION_MOVE,
                x = 90F,
                y = 90F,
                toolType = MotionEvent.TOOL_TYPE_MOUSE,
                source = InputDevice.SOURCE_MOUSE,
                deviceId = 1,
            )
            dispatchMotionEvent(
                activity = activity,
                downTime = baseTime,
                eventTime = baseTime + 70,
                action = MotionEvent.ACTION_UP,
                x = 90F,
                y = 90F,
                toolType = MotionEvent.TOOL_TYPE_MOUSE,
                source = InputDevice.SOURCE_MOUSE,
                deviceId = 1,
            )
        }
        yieldingSleep()

        // Subsequent clean stroke completes and delivers callback.
        val stylusInputStream =
            InputStreamCreator.stylusLine(startX = 25F, startY = 25F, endX = 105F, endY = 205F)
        activityScenarioRule.scenario.onActivity { activity ->
            stylusInputStream.runInputStreamWith { event ->
                activity.rootView.dispatchTouchEvent(event)
            }
        }
        awaitCondition("Expected subsequent finished stroke cohort") {
            testActivity.finishedStrokeCohortCount.get() >= 1
        }

        activityScenarioRule.scenario.onActivity { activity ->
            assertThat(activity.finishedStrokeCohorts).hasSize(1)
            assertThat(activity.finishedStrokeCohorts[0]).hasSize(1)
        }
    }

    /**
     * Verifies that when two input devices share the same source and tool type but have different
     * device IDs, events from the second device cancel the in-progress stroke from the first device
     * rather than merging coordinates into it or crashing on subsequent move events.
     */
    @Test
    fun concurrentInputFromSameSourceAndToolTypeDifferentDeviceIds_cancelsStrokeWithNoCallback() {
        activityScenarioRule.scenario.onActivity { activity ->
            activity.init(
                nextBrush = {
                    Brush.createWithColorIntArgb(
                        StockBrushes.marker(MarkerVersion.V1),
                        AVOCADO_GREEN,
                        25F,
                        0.1F,
                    )
                }
            )
        }
        yieldingSleep()

        val baseTime = SystemClock.uptimeMillis()
        activityScenarioRule.scenario.onActivity { activity ->
            dispatchMotionEvent(
                activity = activity,
                downTime = baseTime,
                eventTime = baseTime,
                action = MotionEvent.ACTION_DOWN,
                x = 25F,
                y = 25F,
                deviceId = 1,
            )
            dispatchMotionEvent(
                activity = activity,
                downTime = baseTime,
                eventTime = baseTime + 10,
                action = MotionEvent.ACTION_MOVE,
                x = 50F,
                y = 50F,
                deviceId = 1,
            )

            // Second device with same source and toolType but different deviceId sends move and up.
            dispatchMotionEvent(
                activity = activity,
                downTime = baseTime,
                eventTime = baseTime + 20,
                action = MotionEvent.ACTION_MOVE,
                x = 200F,
                y = 200F,
                deviceId = 2,
            )
            dispatchMotionEvent(
                activity = activity,
                downTime = baseTime,
                eventTime = baseTime + 30,
                action = MotionEvent.ACTION_UP,
                x = 200F,
                y = 200F,
                deviceId = 2,
            )

            // First device continues moving and lifts up.
            dispatchMotionEvent(
                activity = activity,
                downTime = baseTime,
                eventTime = baseTime + 40,
                action = MotionEvent.ACTION_MOVE,
                x = 75F,
                y = 75F,
                deviceId = 1,
            )
            dispatchMotionEvent(
                activity = activity,
                downTime = baseTime,
                eventTime = baseTime + 50,
                action = MotionEvent.ACTION_UP,
                x = 75F,
                y = 75F,
                deviceId = 1,
            )
        }
        yieldingSleep()

        activityScenarioRule.scenario.onActivity { activity ->
            assertThat(activity.finishedStrokeCohorts).isEmpty()
        }
    }

    /**
     * Verifies that if an in-progress stroke is canceled and the pointer continues sending move and
     * up events without a new down event, those unmapped move and up events are ignored without
     * crashing or producing a finished stroke.
     */
    @Test
    fun moveWithoutPriorDownAfterCancel_ignoresMoveWithNoCallback() {
        activityScenarioRule.scenario.onActivity { activity ->
            activity.init(
                nextBrush = {
                    Brush.createWithColorIntArgb(
                        StockBrushes.marker(MarkerVersion.V1),
                        AVOCADO_GREEN,
                        25F,
                        0.1F,
                    )
                }
            )
        }
        yieldingSleep()

        val baseTime = SystemClock.uptimeMillis()
        activityScenarioRule.scenario.onActivity { activity ->
            dispatchMotionEvent(
                activity = activity,
                downTime = baseTime,
                eventTime = baseTime,
                action = MotionEvent.ACTION_DOWN,
                x = 25F,
                y = 25F,
            )
            dispatchMotionEvent(
                activity = activity,
                downTime = baseTime,
                eventTime = baseTime + 10,
                action = MotionEvent.ACTION_CANCEL,
                x = 25F,
                y = 25F,
            )
            dispatchMotionEvent(
                activity = activity,
                downTime = baseTime,
                eventTime = baseTime + 20,
                action = MotionEvent.ACTION_MOVE,
                x = 50F,
                y = 50F,
            )
            dispatchMotionEvent(
                activity = activity,
                downTime = baseTime,
                eventTime = baseTime + 30,
                action = MotionEvent.ACTION_UP,
                x = 50F,
                y = 50F,
            )
        }
        yieldingSleep()

        activityScenarioRule.scenario.onActivity { activity ->
            assertThat(activity.finishedStrokeCohorts).isEmpty()
        }
    }

    @Test
    fun recompositionUpdatingNextBrush_usesUpdatedBrushForNextStroke() {
        val firstBrush =
            Brush.createWithColorIntArgb(
                StockBrushes.marker(MarkerVersion.V1),
                AVOCADO_GREEN,
                25F,
                0.1F,
            )
        val secondBrush =
            Brush.createWithColorIntArgb(
                StockBrushes.marker(MarkerVersion.V1),
                DEEP_PURPLE,
                15F,
                0.1F,
            )
        val testActivity = initAndAwaitLayout { activity ->
            activity.init(nextBrush = { firstBrush })
        }

        val firstBaseTime = SystemClock.uptimeMillis()
        activityScenarioRule.scenario.onActivity { activity ->
            dispatchMotionEvent(
                activity = activity,
                downTime = firstBaseTime,
                eventTime = firstBaseTime,
                action = MotionEvent.ACTION_DOWN,
                x = 25F,
                y = 25F,
            )
            dispatchMotionEvent(
                activity = activity,
                downTime = firstBaseTime,
                eventTime = firstBaseTime + 10,
                action = MotionEvent.ACTION_UP,
                x = 50F,
                y = 50F,
            )
        }
        awaitCondition("Expected first finished stroke cohort") {
            testActivity.finishedStrokeCohortCount.get() >= 1
        }

        val updatedNextBrush: () -> Brush? = { secondBrush }
        activityScenarioRule.scenario.onActivity { activity ->
            activity.nextBrushState = updatedNextBrush
            Snapshot.sendApplyNotifications()
        }
        awaitCondition("Expected recomposition to commit updated nextBrush") {
            testActivity.appliedNextBrush.get() === updatedNextBrush
        }

        val secondBaseTime = maxOf(SystemClock.uptimeMillis(), firstBaseTime + 20)
        activityScenarioRule.scenario.onActivity { activity ->
            dispatchMotionEvent(
                activity = activity,
                downTime = secondBaseTime,
                eventTime = secondBaseTime,
                action = MotionEvent.ACTION_DOWN,
                x = 25F,
                y = 25F,
            )
            dispatchMotionEvent(
                activity = activity,
                downTime = secondBaseTime,
                eventTime = secondBaseTime + 10,
                action = MotionEvent.ACTION_UP,
                x = 50F,
                y = 50F,
            )
        }
        awaitCondition("Expected second finished stroke cohort") {
            testActivity.finishedStrokeCohortCount.get() >= 2
        }

        activityScenarioRule.scenario.onActivity { activity ->
            assertThat(activity.finishedStrokeCohorts).hasSize(2)
            assertThat(activity.finishedStrokeCohorts[0].single().brush).isEqualTo(firstBrush)
            assertThat(activity.finishedStrokeCohorts[1].single().brush).isEqualTo(secondBrush)
        }
    }

    @Test
    fun recompositionUpdatingTransformDuringStroke_completesStrokeAndAppliesNewTransformToNext() {
        val brush =
            Brush.createWithColorIntArgb(
                StockBrushes.marker(MarkerVersion.V1),
                AVOCADO_GREEN,
                25F,
                0.1F,
            )
        val testActivity = initAndAwaitLayout { activity -> activity.init(nextBrush = { brush }) }

        val firstBaseTime = SystemClock.uptimeMillis()
        activityScenarioRule.scenario.onActivity { activity ->
            dispatchMotionEvent(
                activity = activity,
                downTime = firstBaseTime,
                eventTime = firstBaseTime,
                action = MotionEvent.ACTION_DOWN,
                x = 25F,
                y = 25F,
            )
            dispatchMotionEvent(
                activity = activity,
                downTime = firstBaseTime,
                eventTime = firstBaseTime + 10,
                action = MotionEvent.ACTION_MOVE,
                x = 50F,
                y = 50F,
            )
        }

        val updatedTransform: () -> Matrix = { Matrix().apply { translate(x = 100F, y = 200F) } }
        activityScenarioRule.scenario.onActivity { activity ->
            activity.nextPointerEventToWorldTransformState = updatedTransform
            Snapshot.sendApplyNotifications()
        }
        awaitCondition(
            "Expected recomposition to commit updated nextPointerEventToWorldTransform"
        ) {
            testActivity.appliedNextPointerEventToWorldTransform.get() === updatedTransform
        }

        activityScenarioRule.scenario.onActivity { activity ->
            dispatchMotionEvent(
                activity = activity,
                downTime = firstBaseTime,
                eventTime = firstBaseTime + 20,
                action = MotionEvent.ACTION_UP,
                x = 75F,
                y = 75F,
            )
        }
        awaitCondition("Expected first finished stroke cohort") {
            testActivity.finishedStrokeCohortCount.get() >= 1
        }

        val secondBaseTime = maxOf(SystemClock.uptimeMillis(), firstBaseTime + 30)
        activityScenarioRule.scenario.onActivity { activity ->
            dispatchMotionEvent(
                activity = activity,
                downTime = secondBaseTime,
                eventTime = secondBaseTime,
                action = MotionEvent.ACTION_DOWN,
                x = 25F,
                y = 25F,
            )
            dispatchMotionEvent(
                activity = activity,
                downTime = secondBaseTime,
                eventTime = secondBaseTime + 10,
                action = MotionEvent.ACTION_UP,
                x = 50F,
                y = 50F,
            )
        }
        awaitCondition("Expected second finished stroke cohort") {
            testActivity.finishedStrokeCohortCount.get() >= 2
        }

        activityScenarioRule.scenario.onActivity { activity ->
            assertThat(activity.finishedStrokeCohorts).hasSize(2)
            val firstStart = activity.finishedStrokeCohorts[0].single().inputs[0]
            val secondStart = activity.finishedStrokeCohorts[1].single().inputs[0]
            assertThat(secondStart.x).isWithin(1F).of(firstStart.x + 100F)
            assertThat(secondStart.y).isWithin(1F).of(firstStart.y + 200F)
        }
    }

    @Test
    fun recompositionUpdatingOnStrokesFinished_invokesUpdatedCallback() {
        val brush =
            Brush.createWithColorIntArgb(
                StockBrushes.marker(MarkerVersion.V1),
                AVOCADO_GREEN,
                25F,
                0.1F,
            )
        val updatedCallbackCohorts = mutableListOf<List<Stroke>>()
        val updatedCallbackLatch = CountDownLatch(1)
        val updatedCallback: (List<Stroke>) -> Unit = { strokes ->
            updatedCallbackCohorts.add(strokes)
            updatedCallbackLatch.countDown()
        }
        val testActivity = initAndAwaitLayout { activity -> activity.init(nextBrush = { brush }) }

        activityScenarioRule.scenario.onActivity { activity ->
            activity.onStrokesFinishedState = updatedCallback
            Snapshot.sendApplyNotifications()
        }
        awaitCondition("Expected recomposition to commit updated onStrokesFinished") {
            testActivity.appliedOnStrokesFinished.get() === updatedCallback
        }

        val baseTime = SystemClock.uptimeMillis()
        activityScenarioRule.scenario.onActivity { activity ->
            dispatchMotionEvent(
                activity = activity,
                downTime = baseTime,
                eventTime = baseTime,
                action = MotionEvent.ACTION_DOWN,
                x = 25F,
                y = 25F,
            )
            dispatchMotionEvent(
                activity = activity,
                downTime = baseTime,
                eventTime = baseTime + 10,
                action = MotionEvent.ACTION_UP,
                x = 50F,
                y = 50F,
            )
        }
        assertWithMessage("Expected updated onStrokesFinished callback to be invoked")
            .that(updatedCallbackLatch.await(DEFAULT_WAIT_TIMEOUT_MS, TimeUnit.MILLISECONDS))
            .isTrue()

        activityScenarioRule.scenario.onActivity { activity ->
            assertThat(activity.finishedStrokeCohorts).isEmpty()
            assertThat(updatedCallbackCohorts).hasSize(1)
            assertThat(updatedCallbackCohorts[0]).hasSize(1)
        }
    }

    /**
     * Verifies that the non-experimental public [InProgressStrokes] overload can be called with
     * default arguments without opting in to [ExperimentalInkAnimationApi] and delivers finished
     * strokes.
     */
    @Test
    fun publicInProgressStrokes_withDefaultArguments_finishesStroke() {
        val brush =
            Brush.createWithColorIntArgb(
                StockBrushes.marker(MarkerVersion.V1),
                AVOCADO_GREEN,
                25F,
                0.1F,
            )
        val finishedStrokeCohorts = mutableListOf<List<Stroke>>()
        val finishedLatch = CountDownLatch(1)
        activityScenarioRule.scenario.onActivity { activity ->
            activity.setContent {
                InProgressStrokes(
                    defaultBrush = brush,
                    onStrokesFinished = { strokes ->
                        finishedStrokeCohorts.add(strokes)
                        finishedLatch.countDown()
                    },
                )
            }
        }
        waitForUi()

        val stylusInputStream =
            InputStreamCreator.stylusLine(startX = 25F, startY = 25F, endX = 105F, endY = 205F)
        activityScenarioRule.scenario.onActivity { activity ->
            stylusInputStream.runInputStreamWith { event ->
                activity.rootView.dispatchTouchEvent(event)
            }
        }

        assertThat(finishedLatch.await(5, TimeUnit.SECONDS)).isTrue()
        activityScenarioRule.scenario.onActivity {
            assertThat(finishedStrokeCohorts).hasSize(1)
            assertThat(finishedStrokeCohorts[0]).hasSize(1)
            assertThat(finishedStrokeCohorts[0][0].brush).isEqualTo(brush)
        }
    }

    /**
     * Verifies that a caller opted in to [ExperimentalInkAnimationApi] can call [InProgressStrokes]
     * without specifying a [StrokePaintAnimationClock] (using default arguments and trailing-lambda
     * syntax) without overload resolution ambiguity and receives finished strokes.
     */
    @Test
    @OptIn(ExperimentalInkAnimationApi::class)
    fun publicInProgressStrokes_optedInWithoutAnimationClock_finishesStroke() {
        val brush =
            Brush.createWithColorIntArgb(
                StockBrushes.marker(MarkerVersion.V1),
                AVOCADO_GREEN,
                25F,
                0.1F,
            )
        val finishedStrokeCohorts = mutableListOf<List<Stroke>>()
        val finishedLatch = CountDownLatch(1)
        activityScenarioRule.scenario.onActivity { activity ->
            activity.setContent {
                InProgressStrokes(defaultBrush = brush) { strokes ->
                    finishedStrokeCohorts.add(strokes)
                    finishedLatch.countDown()
                }
            }
        }
        waitForUi()

        val stylusInputStream =
            InputStreamCreator.stylusLine(startX = 25F, startY = 25F, endX = 105F, endY = 205F)
        activityScenarioRule.scenario.onActivity { activity ->
            stylusInputStream.runInputStreamWith { event ->
                activity.rootView.dispatchTouchEvent(event)
            }
        }

        assertThat(finishedLatch.await(5, TimeUnit.SECONDS)).isTrue()
        activityScenarioRule.scenario.onActivity {
            assertThat(finishedStrokeCohorts).hasSize(1)
            assertThat(finishedStrokeCohorts[0]).hasSize(1)
            assertThat(finishedStrokeCohorts[0][0].brush).isEqualTo(brush)
        }
    }

    /**
     * Verifies that the experimental [InProgressStrokes] overload with an explicit
     * [StrokePaintAnimationClock] uses the provided clock to set the finished stroke's base paint
     * animation phase.
     */
    @Test
    @OptIn(ExperimentalInkAnimationApi::class)
    fun publicInProgressStrokes_withStrokePaintAnimationClock_setsBasePaintAnimationPhase() {
        val brush =
            Brush.createWithColorIntArgb(
                family =
                    BrushFamily(
                        paint =
                            BrushPaint(
                                listOf(
                                    BrushPaint.StampingTexture(
                                        clientTextureId = "test",
                                        animationFrames = 4,
                                        animationRows = 2,
                                        animationColumns = 2,
                                        animationDurationMillis = 1000L,
                                    )
                                )
                            )
                    ),
                colorIntArgb = AVOCADO_GREEN,
                size = 25F,
                epsilon = 0.1F,
            )
        val clock = StrokePaintAnimationClock { 250L }
        val finishedStrokeCohorts = mutableListOf<List<Stroke>>()
        val finishedLatch = CountDownLatch(1)
        activityScenarioRule.scenario.onActivity { activity ->
            activity.setContent {
                InProgressStrokes(
                    defaultBrush = brush,
                    strokePaintAnimationClock = clock,
                    onStrokesFinished = { strokes ->
                        finishedStrokeCohorts.add(strokes)
                        finishedLatch.countDown()
                    },
                )
            }
        }
        waitForUi()

        val stylusInputStream =
            InputStreamCreator.stylusLine(startX = 25F, startY = 25F, endX = 105F, endY = 205F)
        activityScenarioRule.scenario.onActivity { activity ->
            stylusInputStream.runInputStreamWith { event ->
                activity.rootView.dispatchTouchEvent(event)
            }
        }

        assertThat(finishedLatch.await(5, TimeUnit.SECONDS)).isTrue()
        activityScenarioRule.scenario.onActivity {
            assertThat(finishedStrokeCohorts).hasSize(1)
            assertThat(finishedStrokeCohorts[0]).hasSize(1)
            val finishedStroke = finishedStrokeCohorts[0][0]
            assertThat(finishedStroke.brush).isEqualTo(brush)
            // For a 1000ms animation loop started at clock state 250ms, the base phase is
            // (1000 - 250) / 1000 = 0.75f.
            assertThat(finishedStroke.inputs.getBasePaintAnimationPhase()).isEqualTo(0.75F)
        }
    }

    /**
     * Verifies that recomposing [InProgressStrokes] with a new [pointerEventToWorldTransform] while
     * a stroke is in progress keeps the active stroke alive and remaps subsequent pointer inputs
     * through the updated transform.
     */
    @Test
    fun publicInProgressStrokes_recomposedWithNewPointerEventToWorldTransform_remapsActiveStrokeWithoutCanceling() {
        val brush =
            Brush.createWithColorIntArgb(
                StockBrushes.marker(MarkerVersion.V1),
                AVOCADO_GREEN,
                25F,
                0.1F,
            )
        val finishedStrokeCohorts = mutableListOf<List<Stroke>>()
        val finishedLatch = CountDownLatch(1)
        var activeTransform by mutableStateOf(Matrix())
        activityScenarioRule.scenario.onActivity { activity ->
            activity.setContent {
                InProgressStrokes(
                    defaultBrush = brush,
                    pointerEventToWorldTransform = activeTransform,
                    onStrokesFinished = { strokes ->
                        finishedStrokeCohorts.add(strokes)
                        finishedLatch.countDown()
                    },
                )
            }
        }
        waitForUi()

        val baseTime = SystemClock.uptimeMillis()
        activityScenarioRule.scenario.onActivity { activity ->
            dispatchMotionEvent(
                activity = activity,
                downTime = baseTime,
                eventTime = baseTime,
                action = MotionEvent.ACTION_DOWN,
                x = 25F,
                y = 25F,
            )
        }
        waitForUi(200)

        // Pan rendered content by (+100, +50) (view -> world translates by (-100, -50)) while the
        // stroke is still active.
        activityScenarioRule.scenario.onActivity {
            val pannedViewToWorld = Matrix()
            pannedViewToWorld.translate(x = -100F, y = -50F)
            activeTransform = pannedViewToWorld
        }
        waitForUi()

        activityScenarioRule.scenario.onActivity { activity ->
            dispatchMotionEvent(
                activity = activity,
                downTime = baseTime,
                eventTime = baseTime + 20,
                action = MotionEvent.ACTION_MOVE,
                x = 50F,
                y = 50F,
            )
            dispatchMotionEvent(
                activity = activity,
                downTime = baseTime,
                eventTime = baseTime + 40,
                action = MotionEvent.ACTION_UP,
                x = 60F,
                y = 60F,
            )
        }

        assertThat(finishedLatch.await(5, TimeUnit.SECONDS)).isTrue()
        activityScenarioRule.scenario.onActivity {
            assertThat(finishedStrokeCohorts).hasSize(1)
            assertThat(finishedStrokeCohorts[0]).hasSize(1)
            val inputs = finishedStrokeCohorts[0][0].inputs
            assertThat(inputs.size).isAtLeast(3)
            // Start point before transform update is at (25, 25); end point after (+100, +50) pan
            // remaps screen (60, 60) to stroke (-40, 10).
            assertThat(inputs[0].x).isWithin(1F).of(25F)
            assertThat(inputs[0].y).isWithin(1F).of(25F)
            val lastInput = inputs[inputs.size - 1]
            assertThat(lastInput.x).isWithin(1F).of(-40F)
            assertThat(lastInput.y).isWithin(1F).of(10F)
        }
    }

    /**
     * Verifies that recomposing [InProgressStrokesImpl] with a new [StrokePaintAnimationClock]
     * instance updates the clock observed by both in-progress rendering and subsequent strokes
     * without reallocating [CanvasStrokeRenderer] instances.
     */
    @Test
    @OptIn(ExperimentalInkAnimationApi::class)
    fun recompositionUpdatingStrokePaintAnimationClock_usesUpdatedClockWithoutReallocatingRenderers() {
        val animatedBrush =
            Brush.createWithColorIntArgb(
                family =
                    BrushFamily(
                        tip = BrushTip(particleGapDistanceScale = 1.5F),
                        paint =
                            BrushPaint(
                                listOf(
                                    BrushPaint.StampingTexture(
                                        clientTextureId = "animated_texture",
                                        animationFrames = 4,
                                        animationRows = 2,
                                        animationColumns = 2,
                                        animationDurationMillis = 1000L,
                                    )
                                )
                            ),
                    ),
                colorIntArgb = AVOCADO_GREEN,
                size = 25F,
                epsilon = 0.1F,
            )
        val rendererCreateCount = AtomicInteger(0)
        val firstClockCalls = AtomicInteger(0)
        val firstClockDrawnLatch = CountDownLatch(1)
        val secondClockCalls = AtomicInteger(0)
        val secondClockDrawnLatch = CountDownLatch(1)
        val firstClock = StrokePaintAnimationClock {
            firstClockCalls.incrementAndGet()
            250L
        }
        val secondClock = StrokePaintAnimationClock {
            secondClockCalls.incrementAndGet()
            500L
        }
        val testActivity = initActivity { activity ->
            activity.init(
                nextBrush = { animatedBrush },
                strokePaintAnimationClock = firstClock,
                createCanvasStrokeRenderer = { store ->
                    rendererCreateCount.incrementAndGet()
                    val delegate = CanvasStrokeRenderer.create(store)
                    object : CanvasStrokeRenderer by delegate {
                        override fun draw(
                            canvas: Canvas,
                            inProgressStroke: InProgressStroke,
                            strokeToScreenTransform: android.graphics.Matrix,
                            animatorClockStateMillis: Long,
                        ) {
                            delegate.draw(
                                canvas = canvas,
                                inProgressStroke = inProgressStroke,
                                strokeToScreenTransform = strokeToScreenTransform,
                                animatorClockStateMillis = animatorClockStateMillis,
                            )
                            if (animatorClockStateMillis == 250L) {
                                firstClockDrawnLatch.countDown()
                            } else if (animatorClockStateMillis == 500L) {
                                secondClockDrawnLatch.countDown()
                            }
                        }
                    }
                },
            )
        }
        awaitCondition("Expected initial composition and layout to complete") {
            testActivity.appliedStrokePaintAnimationClock.get() === firstClock &&
                testActivity.isContentLaidOut.get()
        }
        // InkShapeWorkflow creates one renderer for the render thread and one for the UI thread.
        assertThat(rendererCreateCount.get()).isEqualTo(2)

        val firstBaseTime = SystemClock.uptimeMillis()
        activityScenarioRule.scenario.onActivity { activity ->
            dispatchMotionEvent(
                activity = activity,
                downTime = firstBaseTime,
                eventTime = firstBaseTime,
                action = MotionEvent.ACTION_DOWN,
                x = 25F,
                y = 25F,
            )
            dispatchMotionEvent(
                activity = activity,
                downTime = firstBaseTime,
                eventTime = firstBaseTime + 10,
                action = MotionEvent.ACTION_MOVE,
                x = 50F,
                y = 50F,
            )
        }
        assertWithMessage("Expected first stroke to draw with initial StrokePaintAnimationClock")
            .that(firstClockDrawnLatch.await(DEFAULT_WAIT_TIMEOUT_MS, TimeUnit.MILLISECONDS))
            .isTrue()
        assertThat(firstClockCalls.get()).isGreaterThan(0)
        assertThat(secondClockCalls.get()).isEqualTo(0)

        // Recompose with a new clock instance while the first stroke is still in progress.
        activityScenarioRule.scenario.onActivity { activity ->
            activity.strokePaintAnimationClockState = secondClock
            Snapshot.sendApplyNotifications()
        }
        awaitCondition("Expected recomposition to commit updated StrokePaintAnimationClock") {
            testActivity.appliedStrokePaintAnimationClock.get() === secondClock
        }
        activityScenarioRule.scenario.onActivity { activity ->
            dispatchMotionEvent(
                activity = activity,
                downTime = firstBaseTime,
                eventTime = firstBaseTime + 20,
                action = MotionEvent.ACTION_MOVE,
                x = 75F,
                y = 75F,
            )
        }
        assertWithMessage("Expected first stroke to draw with updated StrokePaintAnimationClock")
            .that(secondClockDrawnLatch.await(DEFAULT_WAIT_TIMEOUT_MS, TimeUnit.MILLISECONDS))
            .isTrue()
        assertThat(secondClockCalls.get()).isGreaterThan(0)
        assertThat(rendererCreateCount.get()).isEqualTo(2)

        activityScenarioRule.scenario.onActivity { activity ->
            dispatchMotionEvent(
                activity = activity,
                downTime = firstBaseTime,
                eventTime = firstBaseTime + 30,
                action = MotionEvent.ACTION_UP,
                x = 90F,
                y = 90F,
            )
        }
        awaitCondition("Expected first finished stroke cohort") {
            testActivity.finishedStrokeCohortCount.get() >= 1
        }

        val firstClockCallsAfterFirstStroke = firstClockCalls.get()
        val secondBaseTime = maxOf(SystemClock.uptimeMillis(), firstBaseTime + 40)
        activityScenarioRule.scenario.onActivity { activity ->
            dispatchMotionEvent(
                activity = activity,
                downTime = secondBaseTime,
                eventTime = secondBaseTime,
                action = MotionEvent.ACTION_DOWN,
                x = 25F,
                y = 25F,
            )
            dispatchMotionEvent(
                activity = activity,
                downTime = secondBaseTime,
                eventTime = secondBaseTime + 10,
                action = MotionEvent.ACTION_MOVE,
                x = 50F,
                y = 50F,
            )
            dispatchMotionEvent(
                activity = activity,
                downTime = secondBaseTime,
                eventTime = secondBaseTime + 20,
                action = MotionEvent.ACTION_UP,
                x = 75F,
                y = 75F,
            )
        }
        awaitCondition("Expected second finished stroke cohort") {
            testActivity.finishedStrokeCohortCount.get() >= 2
        }

        activityScenarioRule.scenario.onActivity { activity ->
            assertThat(activity.finishedStrokeCohorts).hasSize(2)
            // First stroke started at 250ms of a 1000ms loop -> base phase = 0.75.
            assertThat(
                    activity.finishedStrokeCohorts[0].single().inputs.getBasePaintAnimationPhase()
                )
                .isWithin(1e-5F)
                .of(0.75F)
            // Second stroke started at 500ms of a 1000ms loop -> base phase = 0.5.
            assertThat(
                    activity.finishedStrokeCohorts[1].single().inputs.getBasePaintAnimationPhase()
                )
                .isWithin(1e-5F)
                .of(0.5F)
        }
        assertThat(firstClockCalls.get()).isEqualTo(firstClockCallsAfterFirstStroke)
        assertThat(rendererCreateCount.get()).isEqualTo(2)
    }

    /**
     * Verifies that recomposing [InProgressStrokesImpl] with a new [TextureBitmapStore] instance
     * delegates texture lookups to the updated store without reallocating [CanvasStrokeRenderer]
     * instances.
     */
    @Test
    fun recompositionUpdatingTextureBitmapStore_usesUpdatedStoreWithoutReallocatingRenderers() {
        val solidBrush =
            Brush.createWithColorIntArgb(
                StockBrushes.marker(MarkerVersion.V1),
                AVOCADO_GREEN,
                25F,
                0.1F,
            )
        val texturedBrush =
            Brush.createWithColorIntArgb(
                family =
                    BrushFamily(
                        paint =
                            BrushPaint(
                                listOf(
                                    BrushPaint.TilingTexture(
                                        clientTextureId = "test_texture",
                                        sizeX = 10F,
                                        sizeY = 10F,
                                    )
                                )
                            )
                    ),
                colorIntArgb = AVOCADO_GREEN,
                size = 25F,
                epsilon = 0.1F,
            )
        val rendererCreateCount = AtomicInteger(0)
        val firstStoreLookups = CopyOnWriteArrayList<String>()
        val secondStoreLookups = CopyOnWriteArrayList<String>()
        val secondStoreLookupLatch = CountDownLatch(1)
        val textureBitmap = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)
        val firstStore = TextureBitmapStore { clientTextureId ->
            firstStoreLookups.add(clientTextureId)
            null
        }
        val secondStore = TextureBitmapStore { clientTextureId ->
            secondStoreLookups.add(clientTextureId)
            secondStoreLookupLatch.countDown()
            if (clientTextureId == "test_texture") textureBitmap else null
        }
        val testActivity = initActivity { activity ->
            activity.init(
                nextBrush = { solidBrush },
                textureBitmapStore = firstStore,
                createCanvasStrokeRenderer = { store ->
                    rendererCreateCount.incrementAndGet()
                    CanvasStrokeRenderer.create(store)
                },
            )
        }
        awaitCondition("Expected initial composition and layout to complete") {
            testActivity.appliedTextureBitmapStore.get() === firstStore &&
                testActivity.isContentLaidOut.get()
        }
        assertThat(rendererCreateCount.get()).isEqualTo(2)

        val updatedNextBrush: () -> Brush? = { texturedBrush }
        activityScenarioRule.scenario.onActivity { activity ->
            activity.textureBitmapStoreState = secondStore
            activity.nextBrushState = updatedNextBrush
            Snapshot.sendApplyNotifications()
        }
        awaitCondition(
            "Expected recomposition to commit updated TextureBitmapStore and nextBrush"
        ) {
            testActivity.appliedTextureBitmapStore.get() === secondStore &&
                testActivity.appliedNextBrush.get() === updatedNextBrush
        }

        val baseTime = SystemClock.uptimeMillis()
        activityScenarioRule.scenario.onActivity { activity ->
            dispatchMotionEvent(
                activity = activity,
                downTime = baseTime,
                eventTime = baseTime,
                action = MotionEvent.ACTION_DOWN,
                x = 25F,
                y = 25F,
            )
            dispatchMotionEvent(
                activity = activity,
                downTime = baseTime,
                eventTime = baseTime + 10,
                action = MotionEvent.ACTION_MOVE,
                x = 50F,
                y = 50F,
            )
            dispatchMotionEvent(
                activity = activity,
                downTime = baseTime,
                eventTime = baseTime + 20,
                action = MotionEvent.ACTION_UP,
                x = 75F,
                y = 75F,
            )
        }
        awaitCondition("Expected finished stroke cohort") {
            testActivity.finishedStrokeCohortCount.get() >= 1
        }
        assertWithMessage("Expected updated TextureBitmapStore to be queried")
            .that(secondStoreLookupLatch.await(DEFAULT_WAIT_TIMEOUT_MS, TimeUnit.MILLISECONDS))
            .isTrue()

        activityScenarioRule.scenario.onActivity { activity ->
            assertThat(activity.finishedStrokeCohorts).hasSize(1)
            assertThat(activity.finishedStrokeCohorts[0]).hasSize(1)
        }
        assertThat(firstStoreLookups).isEmpty()
        assertThat(secondStoreLookups).contains("test_texture")
        assertThat(rendererCreateCount.get()).isEqualTo(2)
    }

    private fun initAndAwaitLayout(
        init: (InProgressStrokesTestActivity) -> Unit
    ): InProgressStrokesTestActivity =
        initActivity(init).also { activity ->
            awaitCondition("Expected initial composition and layout to complete") {
                activity.isContentLaidOut.get()
            }
        }

    private fun initActivity(
        init: (InProgressStrokesTestActivity) -> Unit
    ): InProgressStrokesTestActivity {
        var result: InProgressStrokesTestActivity? = null
        activityScenarioRule.scenario.onActivity { activity ->
            result = activity
            init(activity)
        }
        return checkNotNull(result)
    }

    /**
     * Polls [condition] on the instrumentation thread until it returns `true` or [timeoutMs]
     * elapses, without blocking the UI thread so Compose recompositions, Choreographer frames, and
     * async render-thread handoffs can make progress.
     */
    private fun awaitCondition(
        message: String,
        timeoutMs: Long = DEFAULT_WAIT_TIMEOUT_MS,
        condition: () -> Boolean,
    ) {
        val deadlineMillis = SystemClock.uptimeMillis() + timeoutMs
        while (!condition() && SystemClock.uptimeMillis() < deadlineMillis) {
            SystemClock.sleep(POLL_INTERVAL_MS)
        }
        assertWithMessage(message).that(condition()).isTrue()
    }

    private fun dispatchMotionEvent(
        activity: InProgressStrokesTestActivity,
        downTime: Long,
        eventTime: Long,
        action: Int,
        x: Float,
        y: Float,
        toolType: Int = MotionEvent.TOOL_TYPE_STYLUS,
        source: Int = InputDevice.SOURCE_STYLUS,
        deviceId: Int = 1,
    ) {
        val event =
            MotionEvent.obtain(
                /* downTime = */ downTime,
                /* eventTime = */ eventTime,
                /* action = */ action,
                /* pointerCount = */ 1,
                /* pointerProperties = */ arrayOf(
                    MotionEvent.PointerProperties().apply {
                        id = 0
                        this.toolType = toolType
                    }
                ),
                /* pointerCoords = */ arrayOf(
                    MotionEvent.PointerCoords().apply {
                        this.x = x
                        this.y = y
                    }
                ),
                /* metaState = */ 0,
                /* buttonState = */ 0,
                /* xPrecision = */ 0.001f,
                /* yPrecision = */ 0.001f,
                /* deviceId = */ deviceId,
                /* edgeFlags = */ 0,
                /* source = */ source,
                /* flags = */ 0,
            )
        activity.rootView.dispatchTouchEvent(event)
        event.recycle()
    }

    /**
     * Waits for actions to complete, both on the render thread and the UI thread, for a specified
     * period of time. The default time is 1 second.
     */
    private fun yieldingSleep(timeMs: Long = 1000) {
        onIdle()
        activityScenarioRule.scenario.onActivity { activity ->
            // Ensures that everything in the action queue before this point has been processed.
            activity.sync(timeMs, TimeUnit.MILLISECONDS)
        }
        waitForUi(timeMs)
    }

    /**
     * Waits for UI thread work (such as initial Compose layout and view attachment) to settle when
     * [InProgressStrokesTestActivity.sync] is not available.
     */
    private fun waitForUi(timeMs: Long = 1000) {
        repeat((timeMs / SLEEP_INTERVAL_MS).toInt()) {
            onIdle()
            SystemClock.sleep(SLEEP_INTERVAL_MS)
        }
    }

    /**
     * Take screenshots of the entire device rather than just a View in order to include all layers
     * being composed on screen. This will include the front buffer layer.
     * [InProgressStrokesViewTestActivity] is set up to exclude parts of the screen that are
     * irrelevant and may just cause flakes, such as the status bar and toolbar.
     */
    private fun assertThatTakingScreenshotMatchesGolden(key: String) {
        // Save just one failure message despite multiple attempts to improve the signal-to-noise
        // ratio.
        var lastFailureMessage: String? = null
        for (attempt in 0 until SCREENSHOT_RETRY_COUNT) {
            val bitmap = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
            if (bitmap != null) {
                val failure = compareAgainstGolden(bitmap, key) ?: return
                lastFailureMessage = failure.message
                if (!failure.retryable) break
            }
            yieldingSleep(500L * (1 shl attempt))
        }
        // Don't fail right away, but accumulate results for the entire test.
        screenshotFailureMessages.add(checkNotNull(lastFailureMessage))
    }

    private data class ComparisonFailure(val message: String, val retryable: Boolean)

    /**
     * Returns `null` if [bitmap] matches the golden image for [key], or a [ComparisonFailure] with
     * whether another retry could succeed.
     */
    private fun compareAgainstGolden(bitmap: Bitmap, key: String): ComparisonFailure? {
        // The only function available is an assertion, so wrap the thrown exception and treat it as
        // a single failure in a sequence of retries. Will be rethrown at the end of the test if
        // appropriate (see `cleanup`).
        try {
            bitmap.assertAgainstGolden(screenshotRule, "${this::class.simpleName}_$key")
            return null
        } catch (e: AssertionError) {
            return ComparisonFailure(e.message ?: "Image comparison failure", retryable = true)
        }
    }

    @After
    fun cleanup() {
        if (screenshotFailureMessages.isNotEmpty()) {
            throw AssertionError(
                "At least one screenshot did not match goldens:\n$screenshotFailureMessages"
            )
        }
    }

    private companion object {
        const val SLEEP_INTERVAL_MS = 100L
        const val POLL_INTERVAL_MS = 20L
        const val DEFAULT_WAIT_TIMEOUT_MS = 10_000L
        const val SCREENSHOT_RETRY_COUNT = 4
        @ColorInt const val AVOCADO_GREEN = 0xff558b2f.toInt()
        @ColorInt const val DEEP_PURPLE = 0xff8e24aa.toInt()
    }
}
