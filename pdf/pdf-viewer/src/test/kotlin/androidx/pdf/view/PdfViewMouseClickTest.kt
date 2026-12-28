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

package androidx.pdf.view

import android.app.Activity
import android.content.ContextWrapper
import android.graphics.Point
import android.graphics.PointF
import android.graphics.Rect
import android.graphics.RectF
import android.hardware.display.DisplayManager
import android.os.SystemClock
import android.view.Display
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.EditText
import androidx.core.view.children
import androidx.pdf.FakePdfDocument
import androidx.pdf.PdfDocument
import androidx.pdf.PdfPoint
import androidx.pdf.content.PdfPageTextContent
import androidx.pdf.models.FormEditInfo
import androidx.pdf.models.FormWidgetInfo
import com.google.common.truth.Truth.assertThat
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

/** Tests for primary button mouse and touchpad clicks and drags on [PdfView]. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Config.TARGET_SDK])
class PdfViewMouseClickTest {

    private lateinit var testScope: TestScope
    private lateinit var pdfView: PdfView
    private var touchSlop = 0
    private val formEdits = mutableListOf<FormEditInfo>()
    private val eventTime: Long
        get() = SystemClock.uptimeMillis()

    @Before
    fun setUp() {
        val dispatcher = UnconfinedTestDispatcher()
        Dispatchers.setMain(dispatcher)
        testScope = TestScope(dispatcher)

        val controller = Robolectric.buildActivity(Activity::class.java).create()
        val activity = controller.get()
        val display =
            activity
                .getSystemService(DisplayManager::class.java)
                .getDisplay(Display.DEFAULT_DISPLAY)
        val context =
            object : ContextWrapper(activity) {
                override fun getDisplay(): Display = display
            }
        touchSlop = ViewConfiguration.get(context).scaledTouchSlop

        pdfView =
            PdfView(context).apply {
                isFocusable = true
                isFocusableInTouchMode = true
                isFormFillingEnabled = true
                backgroundScope = testScope
                addOnFormWidgetInfoUpdatedListener(
                    object : PdfView.OnFormWidgetInfoUpdatedListener {
                        override fun onFormWidgetInfoUpdated(formEditInfo: FormEditInfo) {
                            formEdits.add(formEditInfo)
                        }
                    }
                )
            }
        activity.setContentView(pdfView, ViewGroup.LayoutParams(VIEW_SIZE, VIEW_SIZE))
        controller.start().resume().visible()
        layoutPdfView()
        pdfView.pdfDocument = createDocument()
        // Pages load their links and form widgets only once the window is visible.
        if (pdfView.windowVisibility != View.VISIBLE) {
            pdfView.dispatchWindowVisibilityChanged(View.VISIBLE)
        }
        // Lay out again once the page dimensions have loaded.
        layoutPdfView()
    }

    @After
    fun tearDown() {
        testScope.cancel()
        Dispatchers.resetMain()
    }

    @Test
    fun mouseClick_onCheckbox_clicksTheWidget() {
        click(viewPointOf(CHECKBOX_RECT))

        assertThat(formEdits).containsExactly(CHECKBOX_CLICK)
        assertThat(pdfView.currentSelection).isNull()
    }

    @Test
    fun touchpadClick_onCheckbox_clicksTheWidget() {
        click(viewPointOf(CHECKBOX_RECT), source = InputDevice.SOURCE_TOUCHPAD)

        assertThat(formEdits).containsExactly(CHECKBOX_CLICK)
    }

    @Test
    fun mouseClick_movedWithinTouchSlop_clicksTheWidget() {
        click(viewPointOf(CHECKBOX_RECT), moveBy = touchSlop - 1f)

        assertThat(formEdits).containsExactly(CHECKBOX_CLICK)
        assertThat(pdfView.currentSelection).isNull()
    }

    @Test
    fun mouseClick_heldLongerThanTheLongPressTimeout_clicksTheWidget() {
        val point = viewPointOf(CHECKBOX_RECT)

        dispatchTouch(MotionEvent.ACTION_DOWN, point.x, point.y, MotionEvent.BUTTON_PRIMARY)
        ShadowLooper.idleMainLooper(2, TimeUnit.SECONDS)
        dispatchTouch(MotionEvent.ACTION_UP, point.x, point.y, buttonState = 0)
        idle()

        assertThat(formEdits).containsExactly(CHECKBOX_CLICK)
    }

    @Test
    fun mouseDrag_fromCheckbox_selectsTextWithoutClicking() {
        val scrollYBefore = pdfView.scrollY

        drag(viewPointOf(CHECKBOX_RECT), moveBy = touchSlop + 150f)

        assertThat(formEdits).isEmpty()
        assertThat(pdfView.currentSelection).isNotNull()
        assertThat(pdfView.scrollY).isEqualTo(scrollYBefore)
    }

    @Test
    fun mouseClick_onTextField_opensEditText_andClickElsewhereClosesIt() {
        click(viewPointOf(TEXT_FIELD_RECT))
        assertThat(activeEditText()).isNotNull()

        click(viewPointOf(BLANK_RECT))

        assertThat(activeEditText()).isNull()
    }

    @Test
    fun mousePress_elsewhere_closesEditTextBeforeTheButtonIsReleased() {
        click(viewPointOf(TEXT_FIELD_RECT))
        assertThat(activeEditText()).isNotNull()

        val point = viewPointOf(BLANK_RECT)
        dispatchTouch(MotionEvent.ACTION_DOWN, point.x, point.y, MotionEvent.BUTTON_PRIMARY)
        idle()

        assertThat(activeEditText()).isNull()
    }

    @Test
    fun mousePress_cancelled_doesNotClick() {
        val point = viewPointOf(CHECKBOX_RECT)

        dispatchTouch(MotionEvent.ACTION_DOWN, point.x, point.y, MotionEvent.BUTTON_PRIMARY)
        dispatchTouch(MotionEvent.ACTION_CANCEL, point.x, point.y, buttonState = 0)
        idle()

        assertThat(formEdits).isEmpty()
    }

    @Test
    fun mouseDoubleClick_onContent_doesNotZoom() {
        val zoomBefore = pdfView.zoom
        val point = viewPointOf(BLANK_RECT)

        click(point)
        ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS)
        click(point)
        finishAnimations()

        assertThat(pdfView.zoom).isEqualTo(zoomBefore)
    }

    @Test
    fun touchpadDoubleClick_withJitter_doesNotZoomOrSelect() {
        val point = viewPointOf(BLANK_RECT)
        val zoomBefore = pdfView.zoom

        click(point, source = InputDevice.SOURCE_TOUCHPAD)
        ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS)
        click(point, source = InputDevice.SOURCE_TOUCHPAD, moveBy = 2f)
        finishAnimations()

        assertThat(pdfView.currentSelection).isNull()
        assertThat(pdfView.zoom).isEqualTo(zoomBefore)
    }

    @Test
    fun mouseDoubleClick_onCheckbox_clicksTwiceWithoutZooming() {
        val zoomBefore = pdfView.zoom
        val point = viewPointOf(CHECKBOX_RECT)

        click(point)
        ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS)
        click(point)
        finishAnimations()

        assertThat(formEdits).containsExactly(CHECKBOX_CLICK, CHECKBOX_CLICK)
        assertThat(pdfView.zoom).isEqualTo(zoomBefore)
    }

    @Test
    fun rapidClicks_onNearbyWidgets_activateBothWithoutZooming() {
        val zoomBefore = pdfView.zoom
        click(viewPointOf(CHECKBOX_RECT))
        ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS)
        click(viewPointOf(NEARBY_RECT))
        finishAnimations()

        assertThat(formEdits)
            .containsExactly(
                CHECKBOX_CLICK,
                FormEditInfo.createClick(
                    2,
                    PdfPoint(0, NEARBY_RECT.exactCenterX(), NEARBY_RECT.exactCenterY()),
                ),
            )
            .inOrder()
        assertThat(pdfView.zoom).isEqualTo(zoomBefore)
    }

    @Test
    fun jitterNearEdge_doesNotSelectOrAutoScrollBeforeClick() {
        val point = viewPointOf(EDGE_RECT)
        val oldScroll = pdfView.scrollY
        val downTime = eventTime
        dispatchTouch(MotionEvent.ACTION_DOWN, point.x, point.y, MotionEvent.BUTTON_PRIMARY)
        dispatchTouch(
            MotionEvent.ACTION_MOVE,
            point.x + 2f,
            point.y,
            MotionEvent.BUTTON_PRIMARY,
            downTime = downTime,
        )
        ShadowLooper.idleMainLooper(150, TimeUnit.MILLISECONDS)
        idle()
        assertThat(pdfView.currentSelection).isNull()
        assertThat(pdfView.scrollY).isEqualTo(oldScroll)
        dispatchTouch(
            MotionEvent.ACTION_UP,
            point.x + 2f,
            point.y,
            buttonState = 0,
            downTime = downTime,
        )
        idle()
        assertThat(formEdits)
            .containsExactly(
                FormEditInfo.createClick(
                    3,
                    PdfPoint(0, EDGE_RECT.exactCenterX(), EDGE_RECT.exactCenterY()),
                )
            )
    }

    @Test
    fun clickThenDrag_selectsWithoutZooming() {
        val point = viewPointOf(BLANK_RECT)
        val zoomBefore = pdfView.zoom
        click(point)
        ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS)
        drag(point, moveBy = touchSlop + 80f)
        finishAnimations()
        assertThat(pdfView.zoom).isEqualTo(zoomBefore)
        assertThat(pdfView.currentSelection).isNotNull()
    }

    @Test
    fun mousePress_cancelledByTouchscreen_doesNotActivateWidget() {
        val point = viewPointOf(CHECKBOX_RECT)
        val downTime = eventTime
        dispatchTouch(MotionEvent.ACTION_DOWN, point.x, point.y, MotionEvent.BUTTON_PRIMARY)
        dispatchTouch(
            MotionEvent.ACTION_CANCEL,
            point.x,
            point.y,
            buttonState = 0,
            source = InputDevice.SOURCE_TOUCHSCREEN,
            downTime = downTime,
        )
        idle()
        assertThat(formEdits).isEmpty()

        click(point)
        assertThat(formEdits).containsExactly(CHECKBOX_CLICK)
    }

    @Test
    fun touchDoubleTap_zooms() {
        val zoomBefore = pdfView.zoom
        val point = viewPointOf(BLANK_RECT)

        touchTap(point)
        ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS)
        touchTap(point)
        finishAnimations()

        assertThat(pdfView.zoom).isNotEqualTo(zoomBefore)
    }

    private fun touchTap(point: PointF) {
        val downTime = eventTime
        val source = InputDevice.SOURCE_TOUCHSCREEN
        dispatchTouch(MotionEvent.ACTION_DOWN, point.x, point.y, buttonState = 0, source, downTime)
        dispatchTouch(MotionEvent.ACTION_UP, point.x, point.y, buttonState = 0, source, downTime)
    }

    private fun finishAnimations() {
        ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS)
        idle()
    }

    /** Sends the events of a primary button click, optionally moving before the release. */
    private fun click(point: PointF, source: Int = InputDevice.SOURCE_MOUSE, moveBy: Float = 0f) {
        val downTime = eventTime
        dispatchTouch(
            MotionEvent.ACTION_DOWN,
            point.x,
            point.y,
            MotionEvent.BUTTON_PRIMARY,
            source,
            downTime,
        )
        pdfView.onGenericMotionEvent(
            obtainEvent(
                MotionEvent.ACTION_BUTTON_PRESS,
                point.x,
                point.y,
                MotionEvent.BUTTON_PRIMARY,
                source,
                downTime,
            )
        )
        if (moveBy != 0f) {
            dispatchTouch(
                MotionEvent.ACTION_MOVE,
                point.x + moveBy,
                point.y,
                MotionEvent.BUTTON_PRIMARY,
                source,
                downTime,
            )
        }
        // The button is already released when the release events are sent.
        pdfView.onGenericMotionEvent(
            obtainEvent(
                MotionEvent.ACTION_BUTTON_RELEASE,
                point.x + moveBy,
                point.y,
                buttonState = 0,
                source,
                downTime,
            )
        )
        dispatchTouch(
            MotionEvent.ACTION_UP,
            point.x + moveBy,
            point.y,
            buttonState = 0,
            source,
            downTime,
        )
        idle()
    }

    /** Sends the events of a primary button drag that moves horizontally by [moveBy]. */
    private fun drag(point: PointF, moveBy: Float) = click(point, moveBy = moveBy)

    private fun dispatchTouch(
        action: Int,
        x: Float,
        y: Float,
        buttonState: Int,
        source: Int = InputDevice.SOURCE_MOUSE,
        downTime: Long = eventTime,
    ) {
        val event = obtainEvent(action, x, y, buttonState, source, downTime)
        assertThat(pdfView.onTouchEvent(event)).isTrue()
        event.recycle()
    }

    private fun obtainEvent(
        action: Int,
        x: Float,
        y: Float,
        buttonState: Int,
        source: Int,
        downTime: Long,
    ): MotionEvent {
        val properties = arrayOf(MotionEvent.PointerProperties().apply { id = 0 })
        val coords =
            arrayOf(
                MotionEvent.PointerCoords().apply {
                    this.x = x
                    this.y = y
                }
            )
        return MotionEvent.obtain(
            downTime,
            eventTime,
            action,
            /* pointerCount= */ 1,
            properties,
            coords,
            /* metaState= */ 0,
            buttonState,
            /* xPrecision= */ 1f,
            /* yPrecision= */ 1f,
            /* deviceId= */ 0,
            /* edgeFlags= */ 0,
            source,
            /* flags= */ 0,
        )
    }

    private fun viewPointOf(pdfRect: Rect): PointF =
        requireNotNull(
            pdfView.pdfToViewPoint(PdfPoint(0, pdfRect.exactCenterX(), pdfRect.exactCenterY()))
        )

    private fun activeEditText(): EditText? =
        pdfView.children.filterIsInstance<EditText>().firstOrNull()

    private fun layoutPdfView() {
        idle()
        val measureSpec = View.MeasureSpec.makeMeasureSpec(VIEW_SIZE, View.MeasureSpec.EXACTLY)
        pdfView.measure(measureSpec, measureSpec)
        pdfView.layout(0, 0, VIEW_SIZE, VIEW_SIZE)
        idle()
    }

    private fun idle() {
        testScope.testScheduler.advanceUntilIdle()
        ShadowLooper.idleMainLooper()
        testScope.testScheduler.advanceUntilIdle()
    }

    private fun createDocument(): PdfDocument =
        FakePdfDocument(
            pages = listOf(Point(VIEW_SIZE, 2 * VIEW_SIZE)),
            formType = PdfDocument.PDF_FORM_TYPE_ACRO_FORM,
            pageFormWidgetInfos =
                mapOf(
                    0 to
                        listOf(
                            FormWidgetInfo.createCheckbox(
                                widgetIndex = 0,
                                widgetRect = CHECKBOX_RECT,
                                textValue = "false",
                                accessibilityLabel = "Accept",
                                isReadOnly = false,
                            ),
                            FormWidgetInfo.createCheckbox(
                                widgetIndex = 2,
                                widgetRect = NEARBY_RECT,
                                textValue = "false",
                                accessibilityLabel = "Accept",
                                isReadOnly = false,
                            ),
                            FormWidgetInfo.createCheckbox(
                                widgetIndex = 3,
                                widgetRect = EDGE_RECT,
                                textValue = "false",
                                accessibilityLabel = "Accept",
                                isReadOnly = false,
                            ),
                            FormWidgetInfo.createTextField(
                                widgetIndex = 1,
                                widgetRect = TEXT_FIELD_RECT,
                                textValue = "Hello",
                                accessibilityLabel = "Name",
                                isReadOnly = false,
                                isEditableText = true,
                                isMultiLineText = false,
                                maxLength = 100,
                                fontSize = 12f,
                            ),
                        )
                ),
            textContents =
                listOf(
                    PdfPageTextContent(
                        bounds = listOf(RectF(0f, 0f, VIEW_SIZE.toFloat(), 2f * VIEW_SIZE)),
                        text = "Sample document text",
                    )
                ),
        )

    private companion object {
        val EDGE_RECT = Rect(40, 445, 80, 475)
        val NEARBY_RECT = Rect(90, 20, 130, 80)
        const val VIEW_SIZE = 500
        val CHECKBOX_RECT = Rect(20, 20, 80, 80)
        val TEXT_FIELD_RECT = Rect(20, 120, 200, 160)
        val BLANK_RECT = Rect(300, 380, 340, 420)
        val CHECKBOX_CLICK: FormEditInfo =
            FormEditInfo.createClick(
                0,
                PdfPoint(0, CHECKBOX_RECT.centerX().toFloat(), CHECKBOX_RECT.centerY().toFloat()),
            )
    }
}
