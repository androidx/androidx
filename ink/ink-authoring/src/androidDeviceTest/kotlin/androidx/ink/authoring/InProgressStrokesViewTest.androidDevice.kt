/*
 * Copyright (C) 2024 The Android Open Source Project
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

package androidx.ink.authoring

import android.graphics.Matrix
import android.os.Build
import android.view.MotionEvent
import android.view.MotionEvent.PointerCoords
import android.view.MotionEvent.PointerProperties
import android.view.ViewGroup
import androidx.ink.authoring.testing.InputStreamCreator
import androidx.ink.authoring.testing.MultiTouchInputCreator
import androidx.ink.brush.Brush
import androidx.ink.brush.InputToolType
import androidx.ink.brush.StockBrushes
import androidx.ink.nativeloader.InkInternalOnlyApi
import androidx.ink.strokes.MutableStrokeInputBatch
import androidx.ink.strokes.Stroke
import androidx.ink.strokes.StrokeInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.truth.Truth.assertThat
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith

/** Emulator-based test of [InProgressStrokesView]. */
@SdkSuppress(minSdkVersion = 35, maxSdkVersion = 35)
@RunWith(AndroidJUnit4::class)
@LargeTest
@OptIn(InkInternalOnlyApi::class, ExperimentalInkHandoffApi::class)
class InProgressStrokesViewTest : InProgressStrokesViewTestBase() {

    private val testBrush = basicBrush(TestColors.AVOCADO_GREEN)

    @Test
    fun startStroke_showsStrokeWithNoCallback() {
        val stylusInputStream =
            InputStreamCreator.stylusLine(startX = 25F, startY = 25F, endX = 105F, endY = 205F)
        val downEvent = stylusInputStream.getDownEvent()
        activityScenarioRule.scenario.onActivity { activity ->
            @Suppress("UNUSED_VARIABLE")
            val unused =
                activity.inProgressStrokesView.startStroke(
                    downEvent,
                    downEvent.getPointerId(0),
                    testBrush,
                )
        }

        assertThatTakingScreenshotMatchesGolden("start")
        assertThat(finishedStrokeCohorts).isEmpty()
    }

    @Test
    fun startAndAddToStroke_showsStrokeWithNoCallback() {
        val stylusInputStream =
            InputStreamCreator.stylusLine(startX = 25F, startY = 25F, endX = 105F, endY = 205F)
        activityScenarioRule.scenario.onActivity { activity ->
            val downEvent = stylusInputStream.getDownEvent()
            val strokeId =
                activity.inProgressStrokesView.startStroke(
                    downEvent,
                    downEvent.getPointerId(0),
                    testBrush,
                )
            val moveEvent = stylusInputStream.getNextMoveEvent()
            activity.inProgressStrokesView.addToStroke(
                moveEvent,
                moveEvent.getPointerId(0),
                strokeId,
                prediction = null,
            )
        }

        assertThatTakingScreenshotMatchesGolden("start_and_add")
        assertThat(finishedStrokeCohorts).isEmpty()
    }

    @Test
    fun startAndFinishStroke_showsStrokeAndSendsCallback() {
        val stylusInputStream =
            InputStreamCreator.stylusLine(startX = 25F, startY = 25F, endX = 105F, endY = 205F)
        activityScenarioRule.scenario.onActivity { activity ->
            val downEvent = stylusInputStream.getDownEvent()
            val strokeId =
                activity.inProgressStrokesView.startStroke(
                    downEvent,
                    downEvent.getPointerId(0),
                    testBrush,
                )
            val upEvent = stylusInputStream.getUpEvent()
            activity.inProgressStrokesView.finishStroke(upEvent, upEvent.getPointerId(0), strokeId)
        }

        assertThatTakingScreenshotMatchesGolden("start_and_finish")
        awaitFinishedStrokeCohorts(1)
        assertThat(finishedStrokeCohorts).hasSize(1)
        assertThat(finishedStrokeCohorts[0]).hasSize(1)
        val stroke = finishedStrokeCohorts[0].values.iterator().next()

        // Stroke units are set to view coordinate units which by default is screen pixels, so the
        // stroke unit length should be 1/dpi inches, which is 2.54/dpi cm.
        val metrics = InstrumentationRegistry.getInstrumentation().context.resources.displayMetrics
        assertThat(stroke.inputs.getStrokeUnitLengthCm()).isWithin(1e-5f).of(2.54f / metrics.xdpi)
    }

    @Test
    fun startAndFinishStroke_strokeUnitLengthFactorsInViewScale() {
        val stylusInputStream =
            InputStreamCreator.stylusLine(startX = 25F, startY = 25F, endX = 105F, endY = 205F)
        activityScenarioRule.scenario.onActivity { activity ->
            activity.inProgressStrokesView.scaleX = 0.5f
            activity.inProgressStrokesView.scaleY = 0.5f
            val downEvent = stylusInputStream.getDownEvent()
            val strokeId =
                activity.inProgressStrokesView.startStroke(
                    downEvent,
                    downEvent.getPointerId(0),
                    testBrush,
                )
            val upEvent = stylusInputStream.getUpEvent()
            activity.inProgressStrokesView.finishStroke(upEvent, upEvent.getPointerId(0), strokeId)
        }

        assertThatTakingScreenshotMatchesGolden("start_and_finish_scaled")
        awaitFinishedStrokeCohorts(1)
        assertThat(finishedStrokeCohorts).hasSize(1)
        assertThat(finishedStrokeCohorts[0]).hasSize(1)
        val stroke = finishedStrokeCohorts[0].values.iterator().next()

        // Stroke units are set to view coordinate units which by default is screen pixels, but the
        // view
        // is scaled down by half, so the stroke unit length should be 0.5/dpi inches, which is
        // 0.5*2.54/dpi cm.
        val metrics = InstrumentationRegistry.getInstrumentation().context.resources.displayMetrics
        assertThat(stroke.inputs.getStrokeUnitLengthCm())
            .isWithin(1e-5f)
            .of(0.5f * 2.54f / metrics.xdpi)
    }

    @Test
    fun startAndFinishStroke_withNonIdentityTransforms() {
        val stylusInputStream =
            InputStreamCreator.stylusLine(startX = 25f, startY = 25f, endX = 105f, endY = 205f)
        activityScenarioRule.scenario.onActivity { activity ->
            val metrics = activity.resources.displayMetrics
            val downEvent = stylusInputStream.getDownEvent()
            val strokeId =
                activity.inProgressStrokesView.startStroke(
                    downEvent,
                    pointerId = downEvent.getPointerId(0),
                    Brush.createWithColorIntArgb(
                        family = StockBrushes.marker(),
                        colorIntArgb = TestColors.AVOCADO_GREEN,
                        size = 0.5F,
                        epsilon = 0.001F,
                    ),
                    // MotionEvent space uses pixels, so this transform sets world units equal to
                    // inches.
                    motionEventToWorldTransform =
                        Matrix().apply { setScale(1f / metrics.xdpi, 1f / metrics.ydpi) },
                    // Set one stroke unit equal to half a world unit (i.e. half an inch).
                    strokeToWorldTransform = Matrix().apply { setScale(0.5f, 0.5f) },
                )
            val upEvent = stylusInputStream.getUpEvent()
            activity.inProgressStrokesView.finishStroke(upEvent, upEvent.getPointerId(0), strokeId)
        }

        assertThatTakingScreenshotMatchesGolden("start_and_finish_non_identity")
        awaitFinishedStrokeCohorts(1)
        assertThat(finishedStrokeCohorts).hasSize(1)
        assertThat(finishedStrokeCohorts[0]).hasSize(1)
        val stroke = finishedStrokeCohorts[0].values.iterator().next()

        // With the transforms above, one stroke unit is 0.5 inches, which is 1.27 cm.
        assertThat(stroke.inputs.getStrokeUnitLengthCm()).isWithin(1e-5f).of(1.27f)
    }

    @Test
    fun startAndFinishStroke_withNonInvertibleTransforms() {
        val stylusInputStream =
            InputStreamCreator.stylusLine(startX = 25f, startY = 25f, endX = 105f, endY = 205f)
        activityScenarioRule.scenario.onActivity { activity ->
            val downEvent = stylusInputStream.getDownEvent()
            assertThrows(IllegalArgumentException::class.java) {
                activity.inProgressStrokesView.startStroke(
                    downEvent,
                    downEvent.getPointerId(0),
                    testBrush,
                    motionEventToWorldTransform = Matrix().apply { setScale(0f, 0f) },
                )
            }
            assertThrows(IllegalArgumentException::class.java) {
                activity.inProgressStrokesView.startStroke(
                    downEvent,
                    downEvent.getPointerId(0),
                    testBrush,
                    strokeToWorldTransform = Matrix().apply { setScale(0f, 0f) },
                )
            }
        }
    }

    @Test
    fun startAndCancelStroke_hidesStrokeWithNoCallback() {
        val stylusInputStream =
            InputStreamCreator.stylusLine(
                startX = 25F,
                startY = 25F,
                endX = 105F,
                endY = 205F,
                endWithCancel = true,
            )
        lateinit var strokeId: InProgressStrokeId
        activityScenarioRule.scenario.onActivity { activity ->
            val downEvent = stylusInputStream.getDownEvent()
            strokeId =
                activity.inProgressStrokesView.startStroke(
                    downEvent,
                    downEvent.getPointerId(0),
                    testBrush,
                )
        }
        assertThatTakingScreenshotMatchesGolden("start_and_cancel_before_cancel")
        assertThat(finishedStrokeCohorts).isEmpty()

        activityScenarioRule.scenario.onActivity { activity ->
            activity.inProgressStrokesView.cancelStroke(strokeId, stylusInputStream.getUpEvent())
        }
        assertThatTakingScreenshotMatchesGolden("start_and_cancel")
        assertThat(finishedStrokeCohorts).isEmpty()
    }

    @Test
    fun startAndCancelUnfinishedStrokes_hidesStrokeWithNoCallback() {
        var eventTime = 0L
        val downEvent =
            getMotionEvent(
                MotionEvent.ACTION_DOWN,
                arrayOf(
                    PointerProperties().apply { id = 9 },
                    PointerProperties().apply { id = 10 },
                ),
                arrayOf(
                    PointerCoords().apply {
                        x = 25f
                        y = 25f
                    },
                    PointerCoords().apply {
                        x = 50f
                        y = 25f
                    },
                ),
                eventTime,
            )
        activityScenarioRule.scenario.onActivity { activity ->
            // Two strokes get started with different pointerIds.
            @Suppress("CheckReturnValue")
            activity.inProgressStrokesView.startStroke(downEvent, 9, testBrush)
            @Suppress("CheckReturnValue")
            activity.inProgressStrokesView.startStroke(downEvent, 10, basicBrush(TestColors.RED))
        }
        assertThatTakingScreenshotMatchesGolden("cancel_unfinished_strokes_two_strokes_started")
        assertThat(finishedStrokeCohorts).isEmpty()

        activityScenarioRule.scenario.onActivity { activity ->
            activity.inProgressStrokesView.cancelUnfinishedStrokes()
            eventTime += 10L
            val moveEvent =
                getMotionEvent(
                    MotionEvent.ACTION_MOVE,
                    arrayOf(PointerProperties().apply { id = 9 }),
                    arrayOf(
                        PointerCoords().apply {
                            x = 30f
                            y = 30f
                        }
                    ),
                    eventTime,
                )
            // Moving after cancelUnfinishedStrokes returns false and does not throw an exception.
            assertThat(activity.inProgressStrokesView.addToStroke(moveEvent, 9)).isFalse()
        }
        assertThatTakingScreenshotMatchesGolden("cancel_unfinished_strokes_both_strokes_canceled")
        assertThat(finishedStrokeCohorts).isEmpty()
    }

    @Test
    fun startAndCancelStroke_hidesStrokeWithNoCallback_simplifiedApiImplicitStrokeId() {
        var eventTime = 0L
        val downEvent =
            getMotionEvent(
                MotionEvent.ACTION_DOWN,
                arrayOf(
                    PointerProperties().apply { id = 9 },
                    PointerProperties().apply { id = 10 },
                ),
                arrayOf(
                    PointerCoords().apply {
                        x = 25f
                        y = 25f
                    },
                    PointerCoords().apply {
                        x = 50f
                        y = 25f
                    },
                ),
                eventTime,
            )
        eventTime += 1000L
        activityScenarioRule.scenario.onActivity { activity ->
            // Two strokes get started with different pointerIds.
            assertThat(activity.inProgressStrokesView.hasUnfinishedStrokes()).isFalse()
            activity.inProgressStrokesView.startStroke(downEvent, 9, testBrush)
            assertThat(activity.inProgressStrokesView.hasUnfinishedStrokes()).isTrue()
            activity.inProgressStrokesView.startStroke(downEvent, 10, basicBrush(TestColors.RED))
        }
        assertThatTakingScreenshotMatchesGolden("cancel_strokes_simplified_api_two_strokes_started")
        assertThat(finishedStrokeCohorts).isEmpty()

        // In practice, CANCEL events will have only one pointer. But this method doesn't actually
        // care whether or not it's a cancel event and it cancels all pointers present.
        val cancelEvent =
            getMotionEvent(
                MotionEvent.ACTION_CANCEL,
                arrayOf(
                    PointerProperties().apply { id = 9 },
                    // If the pointerId doesn't correspond to a started stroke, it's ignored.
                    PointerProperties().apply { id = 3 },
                ),
                arrayOf(PointerCoords(), PointerCoords(), PointerCoords()),
                eventTime,
            )
        activityScenarioRule.scenario.onActivity { activity ->
            assertThat(activity.inProgressStrokesView.cancelStroke(cancelEvent, 9)).isTrue()
            assertThat(activity.inProgressStrokesView.cancelStroke(cancelEvent, 3)).isFalse()
            assertThat(activity.inProgressStrokesView.hasUnfinishedStrokes()).isTrue()
        }
        assertThatTakingScreenshotMatchesGolden(
            "cancel_strokes_simplified_api_green_stroke_canceled"
        )
        assertThat(finishedStrokeCohorts).isEmpty()

        activityScenarioRule.scenario.onActivity { activity ->
            activity.inProgressStrokesView.cancelUnfinishedStrokes()
            assertThat(activity.inProgressStrokesView.hasUnfinishedStrokes()).isFalse()
        }
        assertThat(finishedStrokeCohorts).isEmpty()
    }

    @Test
    fun hasUnfinishedStrokes_and_cancelUnfinishedStrokes_perDevice() {
        var eventTime = 0L
        activityScenarioRule.scenario.onActivity { activity ->
            val view = activity.inProgressStrokesView
            assertThat(view.hasUnfinishedStrokes(1)).isFalse()
            assertThat(view.hasUnfinishedStrokes(2)).isFalse()

            view.startStroke(
                getMotionEvent(
                    MotionEvent.ACTION_DOWN,
                    deviceId = 1,
                    pointerId = 0,
                    x = 25f,
                    y = 25f,
                    eventTime = eventTime,
                ),
                pointerId = 0,
                brush = testBrush,
            )
            eventTime += 1000L
            assertThat(view.hasUnfinishedStrokes(1)).isTrue()
            assertThat(view.hasUnfinishedStrokes(2)).isFalse()
            assertThat(view.hasUnfinishedStrokes()).isTrue()

            view.startStroke(
                getMotionEvent(
                    MotionEvent.ACTION_DOWN,
                    deviceId = 2,
                    pointerId = 0,
                    x = 50f,
                    y = 25f,
                    eventTime = eventTime,
                ),
                pointerId = 0,
                brush = basicBrush(TestColors.RED),
            )
            assertThat(view.hasUnfinishedStrokes(1)).isTrue()
            assertThat(view.hasUnfinishedStrokes(2)).isTrue()
            assertThat(view.hasUnfinishedStrokes()).isTrue()

            // Cancel only device 1's strokes
            view.cancelUnfinishedStrokes(1)
            assertThat(view.hasUnfinishedStrokes(1)).isFalse()
            assertThat(view.hasUnfinishedStrokes(2)).isTrue()
            assertThat(view.hasUnfinishedStrokes()).isTrue()

            // Cancel device 2's strokes
            view.cancelUnfinishedStrokes(2)
            assertThat(view.hasUnfinishedStrokes(1)).isFalse()
            assertThat(view.hasUnfinishedStrokes(2)).isFalse()
            assertThat(view.hasUnfinishedStrokes()).isFalse()
        }
    }

    @Test
    fun startAndAddToAndFinishStroke_showsStrokeAndSendsCallback() {
        val stylusInputStream =
            InputStreamCreator.stylusLine(startX = 25F, startY = 25F, endX = 105F, endY = 205F)
        activityScenarioRule.scenario.onActivity { activity ->
            val downEvent = stylusInputStream.getDownEvent()
            val strokeId =
                activity.inProgressStrokesView.startStroke(
                    downEvent,
                    downEvent.getPointerId(0),
                    testBrush,
                )
            val moveEvent = stylusInputStream.getNextMoveEvent()
            activity.inProgressStrokesView.addToStroke(
                moveEvent,
                moveEvent.getPointerId(0),
                strokeId,
            )
            val upEvent = stylusInputStream.getUpEvent()
            activity.inProgressStrokesView.finishStroke(upEvent, upEvent.getPointerId(0), strokeId)
        }

        assertThatTakingScreenshotMatchesGolden("start_and_add_and_finish")
        awaitFinishedStrokeCohorts(1)
        assertThat(finishedStrokeCohorts).hasSize(1)
        assertThat(finishedStrokeCohorts[0]).hasSize(1)
    }

    @Test
    fun startAndAddToAndFinishStroke_withNoStrokeId_showsStrokeAndSendsCallback() {
        val stylusInputStream =
            InputStreamCreator.stylusLine(startX = 25F, startY = 25F, endX = 105F, endY = 205F)
        activityScenarioRule.scenario.onActivity { activity ->
            val downEvent = stylusInputStream.getDownEvent()
            // Don't keep the resulting InProgressStrokeId. Instead, rely on the pointer ID to
            // identify
            // the stroke for addToStroke and finishStroke.
            activity.inProgressStrokesView.startStroke(
                downEvent,
                downEvent.getPointerId(0),
                testBrush,
            )
            val moveEvent = stylusInputStream.getNextMoveEvent()
            activity.inProgressStrokesView.addToStroke(moveEvent, moveEvent.getPointerId(0))
            val upEvent = stylusInputStream.getUpEvent()
            activity.inProgressStrokesView.finishStroke(upEvent, upEvent.getPointerId(0))
        }

        assertThatTakingScreenshotMatchesGolden("start_and_add_and_finish_no_stroke_id")
        awaitFinishedStrokeCohorts(1)
        assertThat(finishedStrokeCohorts).hasSize(1)
        assertThat(finishedStrokeCohorts[0]).hasSize(1)
    }

    @Test
    fun startAndAddToAndFinishStroke_showsStrokeAndSendsCallback_strokeInputApi() {
        activityScenarioRule.scenario.onActivity { activity ->
            val strokeId =
                activity.inProgressStrokesView.startStroke(
                    StrokeInput.create(
                        x = 25f,
                        y = 25f,
                        elapsedTimeMillis = 0,
                        toolType = InputToolType.STYLUS,
                    ),
                    brush = testBrush,
                )
            activity.inProgressStrokesView.addToStroke(
                MutableStrokeInputBatch().apply {
                    add(
                        StrokeInput.create(
                            x = 45f,
                            y = 70f,
                            elapsedTimeMillis = 5,
                            toolType = InputToolType.STYLUS,
                        )
                    )
                    add(
                        StrokeInput.create(
                            x = 65f,
                            y = 115f,
                            elapsedTimeMillis = 10,
                            toolType = InputToolType.STYLUS,
                        )
                    )
                },
                strokeId,
            )
            activity.inProgressStrokesView.finishStroke(
                StrokeInput.create(
                    x = 105f,
                    y = 205f,
                    elapsedTimeMillis = 20,
                    toolType = InputToolType.STYLUS,
                ),
                strokeId,
            )
        }

        assertThatTakingScreenshotMatchesGolden("start_and_add_and_finish_stroke_input_api")
        awaitFinishedStrokeCohorts(1)
        assertThat(finishedStrokeCohorts).hasSize(1)
        assertThat(finishedStrokeCohorts[0]).hasSize(1)
    }

    @Test
    fun startAndAddToAndFinishStroke_withTransform_showsStrokeAndSendsCallback_strokeInputApi() {
        activityScenarioRule.scenario.onActivity { activity ->
            val strokeId =
                activity.inProgressStrokesView.startStroke(
                    StrokeInput.create(
                        x = 25f,
                        y = 25f,
                        elapsedTimeMillis = 0,
                        toolType = InputToolType.STYLUS,
                    ),
                    brush = testBrush,
                    strokeToViewTransform =
                        Matrix().apply {
                            postScale(2F, 3F)
                            postTranslate(100F, 200F)
                            postRotate(15F)
                        },
                )
            activity.inProgressStrokesView.addToStroke(
                MutableStrokeInputBatch().apply {
                    add(
                        StrokeInput.create(
                            x = 45f,
                            y = 70f,
                            elapsedTimeMillis = 5,
                            toolType = InputToolType.STYLUS,
                        )
                    )
                    add(
                        StrokeInput.create(
                            x = 65f,
                            y = 115f,
                            elapsedTimeMillis = 10,
                            toolType = InputToolType.STYLUS,
                        )
                    )
                },
                strokeId,
            )
            activity.inProgressStrokesView.finishStroke(
                StrokeInput.create(
                    x = 105f,
                    y = 205f,
                    elapsedTimeMillis = 20,
                    toolType = InputToolType.STYLUS,
                ),
                strokeId,
            )
        }

        assertThatTakingScreenshotMatchesGolden(
            "start_and_add_and_finish_stroke_input_api_with_transform"
        )
        awaitFinishedStrokeCohorts(1)
        assertThat(finishedStrokeCohorts).hasSize(1)
        assertThat(finishedStrokeCohorts[0]).hasSize(1)
    }

    @Test
    fun startAndAddToAndFinishStroke_implicitStrokeIdSimplifiedApi() {
        var eventTime = 0L
        val downEvent =
            getMotionEvent(
                MotionEvent.ACTION_DOWN,
                arrayOf(PointerProperties().apply { id = 9 }),
                arrayOf(
                    PointerCoords().apply {
                        x = 100f
                        y = 100f
                    }
                ),
                eventTime,
            )
        eventTime += 1000L
        // Need to validate we're storing and looking up strokeId=9 and using that as a strokeId.
        // Not storing strokeIndex=0 (so we put that pointer at a different index) and not trying
        // to use the strokeId as an index.
        val moveEvent =
            getMotionEvent(
                MotionEvent.ACTION_MOVE,
                arrayOf(PointerProperties().apply { id = 0 }, PointerProperties().apply { id = 9 }),
                arrayOf(
                    PointerCoords().apply {
                        // Should not use this
                        x = 0f
                        y = 0f
                    },
                    PointerCoords().apply {
                        // Should use this
                        x = 200f
                        y = 100f
                    },
                ),
                eventTime,
            )
        eventTime += 1000L
        val upEvent =
            getMotionEvent(
                MotionEvent.ACTION_UP,
                arrayOf(PointerProperties().apply { id = 0 }, PointerProperties().apply { id = 9 }),
                arrayOf(
                    PointerCoords().apply {
                        // Should not use this
                        x = 0f
                        y = 0f
                    },
                    PointerCoords().apply {
                        // Should use this
                        x = 200f
                        y = 200f
                    },
                ),
                eventTime,
            )
        // Hold the async render thread between draws so start, move, and up for this sharp
        // 90-degree
        // corner are always drained in a single onDraw pass (matching API < 29 and the goldens).
        runAtomicallyBeforeNextDraw { view ->
            view.startStroke(event = downEvent, pointerId = 9, brush = testBrush)

            // Updates for pointers that are not part of a started stroke are ignored.
            assertThat(view.addToStroke(moveEvent, pointerId = 0, prediction = null)).isFalse()
            assertThat(view.finishStroke(upEvent, pointerId = 0)).isFalse()

            assertThat(view.addToStroke(moveEvent, pointerId = 9, prediction = null)).isTrue()
            assertThat(view.finishStroke(upEvent, pointerId = 9)).isTrue()
        }

        assertThatTakingScreenshotMatchesGolden("start_and_add_and_finish_simplified_api")
        awaitFinishedStrokeCohorts(1)
        assertThat(finishedStrokeCohorts).hasSize(1)
        assertThat(finishedStrokeCohorts[0]).hasSize(1)
    }

    @Test
    fun startAndAddToAndFinishStroke_samePointerIdDifferentDeviceIds_implicitStrokeIdSimplifiedApi() {
        var eventTime = 0L
        lateinit var strokeId1: InProgressStrokeId
        lateinit var strokeId2: InProgressStrokeId
        activityScenarioRule.scenario.onActivity { activity ->
            // Both devices use pointerId = 0 simultaneously.
            strokeId1 =
                activity.inProgressStrokesView.startStroke(
                    event =
                        getMotionEvent(
                            MotionEvent.ACTION_DOWN,
                            deviceId = 1,
                            pointerId = 0,
                            x = 25f,
                            y = 25f,
                            eventTime = eventTime,
                        ),
                    pointerId = 0,
                    brush = testBrush,
                )
            eventTime += 1000L
            strokeId2 =
                activity.inProgressStrokesView.startStroke(
                    event =
                        getMotionEvent(
                            MotionEvent.ACTION_DOWN,
                            deviceId = 2,
                            pointerId = 0,
                            x = 50f,
                            y = 25f,
                            eventTime = eventTime,
                        ),
                    pointerId = 0,
                    brush = basicBrush(TestColors.RED),
                )
            eventTime += 1000L

            // Updates for an unstarted deviceId with the same pointerId = 0 are ignored.
            assertThat(
                    activity.inProgressStrokesView.addToStroke(
                        getMotionEvent(
                            MotionEvent.ACTION_MOVE,
                            deviceId = 3,
                            pointerId = 0,
                            x = 99f,
                            y = 99f,
                            eventTime = eventTime,
                        ),
                        pointerId = 0,
                        prediction = null,
                    )
                )
                .isFalse()
            eventTime += 1000L
            assertThat(
                    activity.inProgressStrokesView.finishStroke(
                        getMotionEvent(
                            MotionEvent.ACTION_UP,
                            deviceId = 3,
                            pointerId = 0,
                            x = 99f,
                            y = 99f,
                            eventTime = eventTime,
                        ),
                        pointerId = 0,
                    )
                )
                .isFalse()
            eventTime += 1000L

            // Interleaved move and finish events for deviceId = 1 and deviceId = 2 with pointerId =
            // 0.
            assertThat(
                    activity.inProgressStrokesView.addToStroke(
                        getMotionEvent(
                            MotionEvent.ACTION_MOVE,
                            deviceId = 1,
                            pointerId = 0,
                            x = 25f,
                            y = 100f,
                            eventTime = eventTime,
                        ),
                        pointerId = 0,
                        prediction = null,
                    )
                )
                .isTrue()
            eventTime += 1000L
            assertThat(
                    activity.inProgressStrokesView.addToStroke(
                        getMotionEvent(
                            MotionEvent.ACTION_MOVE,
                            deviceId = 2,
                            pointerId = 0,
                            x = 50f,
                            y = 120f,
                            eventTime = eventTime,
                        ),
                        pointerId = 0,
                        prediction = null,
                    )
                )
                .isTrue()
            eventTime += 1000L
            assertThat(
                    activity.inProgressStrokesView.finishStroke(
                        getMotionEvent(
                            MotionEvent.ACTION_UP,
                            deviceId = 1,
                            pointerId = 0,
                            x = 25f,
                            y = 200f,
                            eventTime = eventTime,
                        ),
                        pointerId = 0,
                    )
                )
                .isTrue()
            eventTime += 1000L
            assertThat(
                    activity.inProgressStrokesView.finishStroke(
                        getMotionEvent(
                            MotionEvent.ACTION_UP,
                            deviceId = 2,
                            pointerId = 0,
                            x = 50f,
                            y = 220f,
                            eventTime = eventTime,
                        ),
                        pointerId = 0,
                    )
                )
                .isTrue()
        }

        awaitFinishedStrokeCohorts(1)
        assertThat(finishedStrokeCohorts).hasSize(1)
        assertThat(finishedStrokeCohorts[0].keys).containsExactly(strokeId1, strokeId2)
        val stroke1 = checkNotNull(finishedStrokeCohorts[0][strokeId1])
        val stroke2 = checkNotNull(finishedStrokeCohorts[0][strokeId2])
        assertThat(stroke1.inputs.size).isEqualTo(3)
        assertThat(stroke1.inputs.get(2).x).isEqualTo(25f)
        assertThat(stroke1.inputs.get(2).y).isEqualTo(200f)
        assertThat(stroke2.inputs.size).isEqualTo(3)
        assertThat(stroke2.inputs.get(2).x).isEqualTo(50f)
        assertThat(stroke2.inputs.get(2).y).isEqualTo(220f)
    }

    @Test
    fun startAndCancelStroke_samePointerIdDifferentDeviceIds_implicitStrokeIdSimplifiedApi() {
        var eventTime = 0L
        activityScenarioRule.scenario.onActivity { activity ->
            // Two strokes get started on different devices with the same pointerId (9).
            assertThat(activity.inProgressStrokesView.hasUnfinishedStrokes()).isFalse()
            activity.inProgressStrokesView.startStroke(
                getMotionEvent(
                    MotionEvent.ACTION_DOWN,
                    deviceId = 1,
                    pointerId = 9,
                    x = 25f,
                    y = 25f,
                    eventTime = eventTime,
                ),
                pointerId = 9,
                brush = testBrush,
            )
            eventTime += 1000L
            assertThat(activity.inProgressStrokesView.hasUnfinishedStrokes()).isTrue()
            activity.inProgressStrokesView.startStroke(
                getMotionEvent(
                    MotionEvent.ACTION_DOWN,
                    deviceId = 2,
                    pointerId = 9,
                    x = 50f,
                    y = 25f,
                    eventTime = eventTime,
                ),
                pointerId = 9,
                brush = basicBrush(TestColors.RED),
            )
            eventTime += 1000L
        }
        assertThatTakingScreenshotMatchesGolden("cancel_strokes_simplified_api_two_strokes_started")
        assertThat(finishedStrokeCohorts).isEmpty()

        activityScenarioRule.scenario.onActivity { activity ->
            // Canceling pointerId 9 on deviceId 1 cancels only device 1's stroke, not device 2's.
            assertThat(
                    activity.inProgressStrokesView.cancelStroke(
                        getMotionEvent(
                            MotionEvent.ACTION_CANCEL,
                            deviceId = 1,
                            pointerId = 9,
                            x = 25f,
                            y = 25f,
                            eventTime = eventTime,
                        ),
                        pointerId = 9,
                    )
                )
                .isTrue()
            eventTime += 1000L
            // Canceling pointerId 9 on an unknown deviceId 3 is ignored.
            assertThat(
                    activity.inProgressStrokesView.cancelStroke(
                        getMotionEvent(
                            MotionEvent.ACTION_CANCEL,
                            deviceId = 3,
                            pointerId = 9,
                            x = 25f,
                            y = 25f,
                            eventTime = eventTime,
                        ),
                        pointerId = 9,
                    )
                )
                .isFalse()
            eventTime += 1000L
            assertThat(activity.inProgressStrokesView.hasUnfinishedStrokes()).isTrue()
        }
        assertThatTakingScreenshotMatchesGolden(
            "cancel_strokes_simplified_api_green_stroke_canceled"
        )
        assertThat(finishedStrokeCohorts).isEmpty()

        activityScenarioRule.scenario.onActivity { activity ->
            assertThat(
                    activity.inProgressStrokesView.cancelStroke(
                        getMotionEvent(
                            MotionEvent.ACTION_CANCEL,
                            deviceId = 2,
                            pointerId = 9,
                            x = 50f,
                            y = 25f,
                            eventTime = eventTime,
                        ),
                        pointerId = 9,
                    )
                )
                .isTrue()
            assertThat(activity.inProgressStrokesView.hasUnfinishedStrokes()).isFalse()
        }
        assertThat(finishedStrokeCohorts).isEmpty()
    }

    @Test
    fun motionEventToViewAndStartAddFinishStroke_showsRepositionedStrokeAndSendsCallback() {
        val stylusInputStream =
            InputStreamCreator.stylusLine(startX = 25F, startY = 25F, endX = 105F, endY = 205F)
        activityScenarioRule.scenario.onActivity { activity ->
            activity.inProgressStrokesView.motionEventToViewTransform =
                Matrix().apply {
                    postScale(1.5F, 1.5F)
                    postRotate(/* degrees= */ 15F)
                    postTranslate(100F, 200F)
                }
            val downEvent = stylusInputStream.getDownEvent()
            val strokeId =
                activity.inProgressStrokesView.startStroke(
                    downEvent,
                    downEvent.getPointerId(0),
                    testBrush,
                )
            val moveEvent = stylusInputStream.getNextMoveEvent()
            activity.inProgressStrokesView.addToStroke(
                moveEvent,
                moveEvent.getPointerId(0),
                strokeId,
                prediction = null,
            )
            val upEvent = stylusInputStream.getUpEvent()
            activity.inProgressStrokesView.finishStroke(upEvent, upEvent.getPointerId(0), strokeId)
        }

        assertThatTakingScreenshotMatchesGolden("motion_event_to_view_transform")
        awaitFinishedStrokeCohorts(1)
        assertThat(finishedStrokeCohorts).hasSize(1)
        assertThat(finishedStrokeCohorts[0]).hasSize(1)
    }

    @Test
    fun twoSimultaneousStrokes_bothFinish_showsStrokesAndSendsCallbackAfterBothFinish() {
        val inputStream =
            MultiTouchInputCreator.rotate90DegreesClockwise(centerX = 200F, centerY = 300F)
        runMultiTouchGesture(inputStream)

        assertThatTakingScreenshotMatchesGolden("two_simultaneous_both_finish")
        awaitFinishedStrokeCohorts(1)
        assertThat(finishedStrokeCohorts).hasSize(1)
        assertThat(finishedStrokeCohorts[0]).hasSize(2)
    }

    @Test
    fun twoSimultaneousStrokes_cancelThenFinish_showsFinishedStrokeAndSendsCallback() {
        val inputStream =
            MultiTouchInputCreator.rotate90DegreesClockwise(centerX = 200F, centerY = 300F)
        runMultiTouchGesture(inputStream, actionToCancel = MotionEvent.ACTION_POINTER_UP)

        assertThatTakingScreenshotMatchesGolden("two_simultaneous_cancel_then_finish")
        awaitFinishedStrokeCohorts(1)
        assertThat(finishedStrokeCohorts).hasSize(1)
        assertThat(finishedStrokeCohorts[0]).hasSize(1)
    }

    @Test
    fun twoSimultaneousStrokes_finishThenCancel_showsFinishedStrokeAndSendsCallback() {
        val inputStream =
            MultiTouchInputCreator.rotate90DegreesClockwise(centerX = 200F, centerY = 300F)
        runMultiTouchGesture(inputStream, actionToCancel = MotionEvent.ACTION_UP)

        assertThatTakingScreenshotMatchesGolden("two_simultaneous_finish_then_cancel")
        awaitFinishedStrokeCohorts(1)
        assertThat(finishedStrokeCohorts).hasSize(1)
        assertThat(finishedStrokeCohorts[0]).hasSize(1)
    }

    @Test
    fun fiveSuccessiveStrokes_showsStrokesAndSendsFiveCallbacks() {
        /**
         * The key is chosen such that the resulting screenshot filenames are alphabetically in the
         * same order in which they are produced, making it easier to follow the sequence of stroke
         * events. To aid in that, choose [action] names that are in alphabetical order, e.g.
         * prefixing their readable name with an action number.
         *
         * For successive strokes, each stroke has all the actions applied to it before moving onto
         * the next stroke, so the stroke number comes before the action name in the file name.
         */
        fun screenshotKey(strokeCount: Int, action: String) =
            "five_successive_stroke${strokeCount}_after_$action"

        repeat(BRUSH_COLORS.size) { strokeIndex ->
            val strokeCount = strokeIndex + 1
            val stylusInputStream =
                InputStreamCreator.stylusLine(
                    startX = 15F * strokeCount,
                    startY = 45F * strokeCount,
                    endX = 400F - 10F * strokeCount,
                    endY = 600F - 35F * strokeCount,
                )
            lateinit var strokeId: InProgressStrokeId
            activityScenarioRule.scenario.onActivity { activity ->
                val downEvent = stylusInputStream.getDownEvent()
                strokeId =
                    activity.inProgressStrokesView.startStroke(
                        downEvent,
                        downEvent.getPointerId(0),
                        basicBrush(BRUSH_COLORS[strokeIndex]),
                    )
            }
            assertThatTakingScreenshotMatchesGolden(screenshotKey(strokeCount, "step1start"))
            assertThat(finishedStrokeCohorts).hasSize(strokeIndex)

            activityScenarioRule.scenario.onActivity { activity ->
                val moveEvent = stylusInputStream.getNextMoveEvent()
                activity.inProgressStrokesView.addToStroke(
                    moveEvent,
                    moveEvent.getPointerId(0),
                    strokeId,
                    prediction = null,
                )
            }
            assertThatTakingScreenshotMatchesGolden(screenshotKey(strokeCount, "step2add"))
            assertThat(finishedStrokeCohorts).hasSize(strokeIndex)

            activityScenarioRule.scenario.onActivity { activity ->
                val upEvent = stylusInputStream.getUpEvent()
                activity.inProgressStrokesView.finishStroke(
                    upEvent,
                    upEvent.getPointerId(0),
                    strokeId,
                )
            }
            assertThatTakingScreenshotMatchesGolden(screenshotKey(strokeCount, "step3finish"))
            awaitFinishedStrokeCohorts(strokeCount)
            assertThat(finishedStrokeCohorts).hasSize(strokeCount)
            assertThat(finishedStrokeCohorts[strokeIndex]).hasSize(1)
        }
    }

    @Test
    fun fiveSimultaneousStokes_showsStrokesAndSendsOneCallback() {
        /**
         * The key is chosen such that the resulting screenshot filenames are alphabetically in the
         * same order in which they are produced, making it easier to follow the sequence of stroke
         * events. To aid in that, choose [action] names that are in alphabetical order, e.g.
         * prefixing their readable name with an action number.
         *
         * For simultaneous strokes, each action is applied to all the strokes before moving onto
         * the next action, so the action name comes before the stroke number in the file name.
         */
        fun screenshotKey(strokeCount: Int, action: String) =
            "five_simultaneous_after_${action}_stroke$strokeCount"

        val stylusInputStreams =
            BRUSH_COLORS.indices.mapIndexed { i, strokeIndex ->
                val strokeCount = strokeIndex + 1
                InputStreamCreator.stylusLine(
                    startX = 15F * strokeCount,
                    startY = 45F * strokeCount,
                    endX = 400F - 10F * strokeCount,
                    endY = 600F - 35F * strokeCount,
                    pointerId = i,
                )
            }
        val strokeIds = Array<InProgressStrokeId?>(stylusInputStreams.size) { null }
        for (strokeIndex in strokeIds.indices) {
            val strokeCount = strokeIndex + 1
            activityScenarioRule.scenario.onActivity { activity ->
                val downEvent = stylusInputStreams[strokeIndex].getDownEvent()
                strokeIds[strokeIndex] =
                    activity.inProgressStrokesView.startStroke(
                        downEvent,
                        downEvent.getPointerId(0),
                        basicBrush(BRUSH_COLORS[strokeIndex]),
                    )
            }
            assertThatTakingScreenshotMatchesGolden(screenshotKey(strokeCount, "step1start"))
            assertThat(finishedStrokeCohorts).isEmpty()
        }

        for (strokeIndex in strokeIds.indices) {
            val strokeCount = strokeIndex + 1
            activityScenarioRule.scenario.onActivity { activity ->
                val moveEvent = stylusInputStreams[strokeIndex].getNextMoveEvent()
                activity.inProgressStrokesView.addToStroke(
                    moveEvent,
                    moveEvent.getPointerId(0),
                    checkNotNull(strokeIds[strokeIndex]),
                    prediction = null,
                )
            }
            assertThatTakingScreenshotMatchesGolden(screenshotKey(strokeCount, "step2add"))
            assertThat(finishedStrokeCohorts).isEmpty()
        }

        for (strokeIndex in strokeIds.indices) {
            val strokeCount = strokeIndex + 1
            activityScenarioRule.scenario.onActivity { activity ->
                val upEvent = stylusInputStreams[strokeIndex].getUpEvent()
                activity.inProgressStrokesView.finishStroke(
                    upEvent,
                    upEvent.getPointerId(0),
                    checkNotNull(strokeIds[strokeIndex]),
                )
            }
            assertThatTakingScreenshotMatchesGolden(screenshotKey(strokeCount, "step3finish"))
            if (strokeCount == strokeIds.size) {
                awaitFinishedStrokeCohorts(1)
                assertThat(finishedStrokeCohorts).hasSize(1)
                assertThat(finishedStrokeCohorts[0]).hasSize(strokeIds.size)
            } else {
                assertThat(finishedStrokeCohorts).isEmpty()
            }
        }
    }

    @Test
    fun removeFinishedStrokes_showsNoMoreStrokes() {
        val strokeIds = mutableSetOf<InProgressStrokeId>()
        activityScenarioRule.scenario.onActivity { activity ->
            repeat(BRUSH_COLORS.size) { strokeIndex ->
                val strokeCount = strokeIndex + 1
                val stylusInputStream =
                    InputStreamCreator.stylusLine(
                        startX = 15F * strokeCount,
                        startY = 45F * strokeCount,
                        endX = 400F - 10F * strokeCount,
                        endY = 600F - 35F * strokeCount,
                    )
                val downEvent = stylusInputStream.getDownEvent()
                val strokeId =
                    activity.inProgressStrokesView.startStroke(
                        downEvent,
                        downEvent.getPointerId(0),
                        basicBrush(BRUSH_COLORS[strokeIndex]),
                    )
                strokeIds.add(strokeId)
                val moveEvent = stylusInputStream.getNextMoveEvent()
                activity.inProgressStrokesView.addToStroke(
                    moveEvent,
                    moveEvent.getPointerId(0),
                    strokeId,
                    prediction = null,
                )
                val upEvent = stylusInputStream.getUpEvent()
                activity.inProgressStrokesView.finishStroke(
                    upEvent,
                    upEvent.getPointerId(0),
                    strokeId,
                )
            }
        }

        assertThatTakingScreenshotMatchesGolden("remove_finished_before_remove")
        // Don't care how they were grouped together for the callback, just that they all arrived.
        awaitCondition({
            "Expected 5 finished strokes, got ${finishedStrokeCohorts.sumOf(Map<InProgressStrokeId, Stroke>::size)}"
        }) {
            finishedStrokeCohorts.sumOf(Map<InProgressStrokeId, Stroke>::size) >= 5
        }
        assertThat(finishedStrokeCohorts.sumOf(Map<InProgressStrokeId, Stroke>::size)).isEqualTo(5)
        val finishedStrokeIds = mutableSetOf<InProgressStrokeId>()
        for (cohort in finishedStrokeCohorts) {
            finishedStrokeIds.addAll(cohort.keys)
        }
        assertThat(finishedStrokeIds).containsExactlyElementsIn(strokeIds)

        assertThat(strokeIds).hasSize(5)
        activityScenarioRule.scenario.onActivity { activity ->
            activity.inProgressStrokesView.removeFinishedStrokes(strokeIds)
        }
        assertThatTakingScreenshotMatchesGolden("remove_finished")
    }

    @Test
    fun flush_whenNoStrokesInProgress_returnsWithoutCallingStrokesFinishedListener() {
        activityScenarioRule.scenario.onActivity { activity ->
            assertThat(
                    activity.inProgressStrokesView.flush(
                        DEFAULT_WAIT_TIMEOUT_MS,
                        TimeUnit.MILLISECONDS,
                        cancelAllInProgress = false,
                    )
                )
                .isTrue()
            assertThat(finishedStrokeCohorts).isEmpty()
        }
    }

    @Test
    fun flush_whenUnfinishedStrokesFinished_shouldFinishAllAndCallStrokesFinishedListener() {
        activityScenarioRule.scenario.onActivity { activity ->
            if (!activity.inProgressStrokesView.canSynchronouslyWaitForFlush()) {
                return@onActivity
            }
            val downEvent = MotionEvent.obtain(321, 321, MotionEvent.ACTION_DOWN, 10f, 20f, 0)
            val inProgressStrokeId1 =
                activity.inProgressStrokesView.startStroke(downEvent, 0, testBrush)
            val inProgressStrokeId2 =
                activity.inProgressStrokesView.startStroke(downEvent, 0, testBrush)

            assertThat(
                    activity.inProgressStrokesView.flush(
                        DEFAULT_WAIT_TIMEOUT_MS,
                        TimeUnit.MILLISECONDS,
                        cancelAllInProgress = false,
                    )
                )
                .isTrue()

            assertThat(finishedStrokeCohorts.flatMap { it.keys })
                .containsExactly(inProgressStrokeId1, inProgressStrokeId2)
        }
    }

    @Test
    fun flush_whenUnfinishedStrokesCanceled_shouldCancelAllAndNotCallStrokesFinishedListener() {
        activityScenarioRule.scenario.onActivity { activity ->
            val downEvent = MotionEvent.obtain(321, 321, MotionEvent.ACTION_DOWN, 10f, 20f, 0)
            @Suppress("UNUSED_VARIABLE")
            val unused1 = activity.inProgressStrokesView.startStroke(downEvent, 0, testBrush)
            @Suppress("UNUSED_VARIABLE")
            val unused2 = activity.inProgressStrokesView.startStroke(downEvent, 0, testBrush)

            assertThat(
                    activity.inProgressStrokesView.flush(
                        DEFAULT_WAIT_TIMEOUT_MS,
                        TimeUnit.MILLISECONDS,
                        cancelAllInProgress = true,
                    )
                )
                .isTrue()

            assertThat(finishedStrokeCohorts).isEmpty()
        }
    }

    @Test
    fun flush_whenFinishedStrokesAreDebounced_shouldCallStrokesFinishedListener() {
        activityScenarioRule.scenario.onActivity { activity ->
            if (!activity.inProgressStrokesView.canSynchronouslyWaitForFlush()) {
                return@onActivity
            }
            activity.inProgressStrokesView.handoffDebounceTimeMs = 100000
            val downEvent = MotionEvent.obtain(321, 321, MotionEvent.ACTION_DOWN, 10f, 20f, 0)
            val inProgressStrokeId1 =
                activity.inProgressStrokesView.startStroke(downEvent, 0, testBrush)
            val inProgressStrokeId2 =
                activity.inProgressStrokesView.startStroke(downEvent, 0, testBrush)
            val upEvent = MotionEvent.obtain(321, 333, MotionEvent.ACTION_UP, 12f, 22f, 0)
            activity.inProgressStrokesView.finishStroke(upEvent, 0, inProgressStrokeId1)
            activity.inProgressStrokesView.finishStroke(upEvent, 0, inProgressStrokeId2)

            // These strokes aren't still in progress, they just haven't been handed off yet, so
            // they
            // shouldn't be canceled.
            assertThat(
                    activity.inProgressStrokesView.flush(
                        DEFAULT_WAIT_TIMEOUT_MS,
                        TimeUnit.MILLISECONDS,
                        cancelAllInProgress = true,
                    )
                )
                .isTrue()

            assertThat(finishedStrokeCohorts.flatMap { it.keys })
                .containsExactly(inProgressStrokeId1, inProgressStrokeId2)
        }
    }

    @Test
    fun flush_whenFinishedStrokesButHandoffsPaused_shouldCallStrokesFinishedListener() {
        activityScenarioRule.scenario.onActivity { activity ->
            if (!activity.inProgressStrokesView.canSynchronouslyWaitForFlush()) {
                return@onActivity
            }
            val event = MotionEvent.obtain(321, 321, MotionEvent.ACTION_DOWN, 10f, 20f, 0)
            val inProgressStrokeId1 =
                activity.inProgressStrokesView.startStroke(event, 0, testBrush)
            val inProgressStrokeId2 =
                activity.inProgressStrokesView.startStroke(event, 0, testBrush)

            // These strokes aren't still in progress, they just haven't been handed off yet, so
            // they
            // shouldn't be canceled. It does need to wait for handoffs to be unpaused to attempt
            // another
            // handoff, though.
            val flushInProgressLatch = CountDownLatch(1)
            val afterStartOfHandoffLatch = CountDownLatch(1)
            activity.inProgressStrokesView.countDownWhenFlushInProgressTestLatch =
                flushInProgressLatch
            activity.inProgressStrokesView.awaitAfterStartOfHandoffTestLatch =
                afterStartOfHandoffLatch
            val coordinationExecutor = Executors.newSingleThreadExecutor()
            try {
                coordinationExecutor.execute {
                    // As soon as flush starts, continue the handoff.
                    assertThat(
                            flushInProgressLatch.await(
                                DEFAULT_WAIT_TIMEOUT_MS,
                                TimeUnit.MILLISECONDS,
                            )
                        )
                        .isTrue()
                    // When this gets here, flush has started, the handoff has just started, the
                    // render thread
                    // is blocked, and there is an action that needs to be processed on the next
                    // draw (the
                    // StartCohortAction which is supposed to resume after the handoff).
                    afterStartOfHandoffLatch.countDown()
                }
                val upEvent = MotionEvent.obtain(321, 333, MotionEvent.ACTION_UP, 12f, 22f, 0)
                activity.inProgressStrokesView.finishStroke(
                    upEvent,
                    upEvent.getPointerId(0),
                    inProgressStrokeId1,
                )
                activity.inProgressStrokesView.finishStroke(
                    upEvent,
                    upEvent.getPointerId(0),
                    inProgressStrokeId2,
                )

                // Flush works when unpause happens during flush.
                assertThat(
                        activity.inProgressStrokesView.flush(
                            DEFAULT_WAIT_TIMEOUT_MS,
                            TimeUnit.MILLISECONDS,
                            cancelAllInProgress = true,
                        )
                    )
                    .isTrue()
                assertThat(finishedStrokeCohorts.flatMap { it.keys })
                    .containsExactly(inProgressStrokeId1, inProgressStrokeId2)
            } finally {
                flushInProgressLatch.countDown()
                afterStartOfHandoffLatch.countDown()
                coordinationExecutor.shutdown()
            }
        }
    }

    @Test
    fun flush_afterViewDetachedWithDebouncedFinishedStroke_returnsTrueAndDeliversStroke() {
        activityScenarioRule.scenario.onActivity { activity ->
            if (!activity.inProgressStrokesView.canSynchronouslyWaitForFlush()) {
                return@onActivity
            }
            activity.inProgressStrokesView.handoffDebounceTimeMs = 100_000
            val downEvent = MotionEvent.obtain(321, 321, MotionEvent.ACTION_DOWN, 10f, 20f, 0)
            val strokeId = activity.inProgressStrokesView.startStroke(downEvent, 0, testBrush)
            val upEvent = MotionEvent.obtain(321, 333, MotionEvent.ACTION_UP, 12f, 22f, 0)
            activity.inProgressStrokesView.finishStroke(upEvent, 0, strokeId)
            activity.inProgressStrokesView.sync(5, TimeUnit.SECONDS)

            (activity.inProgressStrokesView.parent as ViewGroup).removeView(
                activity.inProgressStrokesView
            )

            assertThat(
                    activity.inProgressStrokesView.flush(
                        DEFAULT_WAIT_TIMEOUT_MS,
                        TimeUnit.MILLISECONDS,
                        cancelAllInProgress = false,
                    )
                )
                .isTrue()
            assertThat(finishedStrokeCohorts.flatMap { it.keys }).containsExactly(strokeId)
        }
    }

    @Test
    fun flush_afterViewDetachedDuringPausedHandoff_returnsTrueAndDeliversStrokes() {
        activityScenarioRule.scenario.onActivity { activity ->
            if (
                !activity.inProgressStrokesView.canSynchronouslyWaitForFlush() ||
                    Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU
            ) {
                return@onActivity
            }
            val downEvent1 = MotionEvent.obtain(321, 321, MotionEvent.ACTION_DOWN, 10f, 20f, 0)
            val strokeId1 = activity.inProgressStrokesView.startStroke(downEvent1, 0, testBrush)
            val upEvent1 = MotionEvent.obtain(321, 333, MotionEvent.ACTION_UP, 12f, 22f, 0)
            activity.inProgressStrokesView.finishStroke(upEvent1, 0, strokeId1)
            // Synchronously hands off stroke 1 and pauses handoffs on V33 while the hide
            // transaction is
            // still pending on draw.
            assertThat(
                    activity.inProgressStrokesView.flush(
                        5,
                        TimeUnit.SECONDS,
                        cancelAllInProgress = false,
                    )
                )
                .isTrue()

            val downEvent2 = MotionEvent.obtain(400, 400, MotionEvent.ACTION_DOWN, 30f, 40f, 0)
            val strokeId2 = activity.inProgressStrokesView.startStroke(downEvent2, 0, testBrush)
            val upEvent2 = MotionEvent.obtain(400, 412, MotionEvent.ACTION_UP, 32f, 42f, 0)
            activity.inProgressStrokesView.finishStroke(upEvent2, 0, strokeId2)
            activity.inProgressStrokesView.sync(5, TimeUnit.SECONDS)

            (activity.inProgressStrokesView.parent as ViewGroup).removeView(
                activity.inProgressStrokesView
            )

            assertThat(
                    activity.inProgressStrokesView.flush(
                        DEFAULT_WAIT_TIMEOUT_MS,
                        TimeUnit.MILLISECONDS,
                        cancelAllInProgress = false,
                    )
                )
                .isTrue()
            assertThat(finishedStrokeCohorts.flatMap { it.keys })
                .containsExactly(strokeId1, strokeId2)
        }
    }

    @Test
    fun deviceAndPointerId_andUnpackDeviceId_roundTripsDeviceIdAndDistinguishesPairs() {
        for (deviceId in listOf(0, 1, 2, -1, Int.MAX_VALUE, Int.MIN_VALUE)) {
            for (pointerId in listOf(0, 1, 9, -1, Int.MAX_VALUE, Int.MIN_VALUE)) {
                val event =
                    getMotionEvent(
                        MotionEvent.ACTION_DOWN,
                        deviceId = deviceId,
                        pointerId = pointerId,
                        x = 0f,
                        y = 0f,
                        eventTime = 0L,
                    )
                val packed = InProgressShapesView.deviceAndPointerId(event, pointerId)
                assertThat(InProgressShapesView.unpackDeviceId(packed)).isEqualTo(deviceId)
            }
        }

        val eventDevice1 =
            getMotionEvent(
                MotionEvent.ACTION_DOWN,
                deviceId = 1,
                pointerId = 0,
                x = 0f,
                y = 0f,
                eventTime = 0L,
            )
        val eventDevice2 =
            getMotionEvent(
                MotionEvent.ACTION_DOWN,
                deviceId = 2,
                pointerId = 0,
                x = 0f,
                y = 0f,
                eventTime = 0L,
            )
        assertThat(InProgressShapesView.deviceAndPointerId(eventDevice1, pointerId = 0))
            .isEqualTo(InProgressShapesView.deviceAndPointerId(eventDevice1, pointerId = 0))
        assertThat(InProgressShapesView.deviceAndPointerId(eventDevice1, pointerId = 0))
            .isNotEqualTo(InProgressShapesView.deviceAndPointerId(eventDevice2, pointerId = 0))
        assertThat(InProgressShapesView.deviceAndPointerId(eventDevice1, pointerId = 0))
            .isNotEqualTo(InProgressShapesView.deviceAndPointerId(eventDevice1, pointerId = 1))
    }

    private fun runAtomicallyBeforeNextDraw(block: (InProgressStrokesView) -> Unit) {
        var hasAsyncRenderThread = false
        val renderThreadPaused = CountDownLatch(1)
        val releaseRenderThread = CountDownLatch(1)
        activityScenarioRule.scenario.onActivity { activity ->
            hasAsyncRenderThread = activity.inProgressStrokesView.canSynchronouslyWaitForFlush()
            if (hasAsyncRenderThread) {
                activity.inProgressStrokesView.executeOnRenderThread {
                    renderThreadPaused.countDown()
                    releaseRenderThread.await(DEFAULT_WAIT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
                }
            }
        }
        try {
            if (hasAsyncRenderThread) {
                assertThat(renderThreadPaused.await(DEFAULT_WAIT_TIMEOUT_MS, TimeUnit.MILLISECONDS))
                    .isTrue()
            }
            activityScenarioRule.scenario.onActivity { activity ->
                block(activity.inProgressStrokesView)
            }
        } finally {
            releaseRenderThread.countDown()
        }
    }

    private fun getMotionEvent(
        action: Int,
        pointerProperties: Array<PointerProperties>,
        pointerCoords: Array<PointerCoords>,
        eventTime: Long,
        deviceId: Int = 0,
    ): MotionEvent =
        MotionEvent.obtain(
            /*downTime=*/ 0L,
            /*eventTime=*/ eventTime,
            /*action=*/ action,
            /*pointerCount=*/ pointerProperties.size,
            /*pointerProperties=*/ pointerProperties,
            /*pointerCoords=*/ pointerCoords,
            /*metaState=*/ 0,
            /*buttonState=*/ 0,
            /*xPrecision=*/ 1f,
            /*yPrecision=*/ 1f,
            /*deviceId=*/ deviceId,
            /*edgeFlags=*/ 0,
            /*source=*/ 0,
            /*flags=*/ 0,
        )

    private fun getMotionEvent(
        action: Int,
        deviceId: Int,
        pointerId: Int,
        x: Float,
        y: Float,
        eventTime: Long,
    ): MotionEvent =
        getMotionEvent(
            action = action,
            pointerProperties = arrayOf(PointerProperties().apply { id = pointerId }),
            pointerCoords =
                arrayOf(
                    PointerCoords().apply {
                        this.x = x
                        this.y = y
                    }
                ),
            eventTime = eventTime,
            deviceId = deviceId,
        )
}
