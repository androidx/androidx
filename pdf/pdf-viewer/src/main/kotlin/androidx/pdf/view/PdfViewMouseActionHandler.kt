/*
 * Copyright 2025 The Android Open Source Project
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

import android.view.GestureDetector
import android.view.MotionEvent

/**
 * Performs actions in response to mouse shortcuts detected by [PdfViewExternalInputManager]
 *
 * @param pdfView The view on which the actions are to be taken.
 */
internal class PdfViewMouseActionHandler(
    pdfView: PdfView,
    private val gestureHandler: GestureTracker.GestureHandler,
) : PdfViewExternalInputHandler(pdfView) {

    override val horizontalScrollFactor = HORIZONTAL_SCROLL_FACTOR
    override val verticalScrollFactor = VERTICAL_SCROLL_FACTOR

    var isPrimaryPressInProgress = false
        private set

    private var isDraggingSelectionHandle = false

    private val clickAndDragDetector by lazy {
        val listener =
            object : GestureDetector.SimpleOnGestureListener() {
                override fun onScroll(
                    e1: MotionEvent?,
                    e2: MotionEvent,
                    distanceX: Float,
                    distanceY: Float,
                ): Boolean = pdfView.maybeDragSelection(e2, isSourceMouse = true)

                override fun onSingleTapUp(e: MotionEvent): Boolean {
                    gestureHandler.onSingleTapConfirmed(e)
                    return true
                }
            }
        GestureDetector(pdfView.context, listener).apply {
            setIsLongpressEnabled(false)
            setOnDoubleTapListener(null)
        }
    }

    fun handlePrimaryButtonEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            isPrimaryPressInProgress = handlePrimaryButtonDown(event)
        }
        if (!isPrimaryPressInProgress) return false

        clickAndDragDetector.onTouchEvent(event)

        if (
            event.actionMasked == MotionEvent.ACTION_UP ||
                event.actionMasked == MotionEvent.ACTION_CANCEL
        ) {
            pdfView.maybeDragSelection(event, isSourceMouse = true)
            isPrimaryPressInProgress = false
            isDraggingSelectionHandle = false
        }

        return true
    }

    private fun handlePrimaryButtonDown(event: MotionEvent): Boolean {
        pdfView.requestFocus()
        pdfView.commitFormFillingEditText()
        if (pdfView.isLinkAt(event) || !pdfView.maybeDragSelection(event, isSourceMouse = true)) {
            return false
        }
        // A handle press preserves the existing selection.
        isDraggingSelectionHandle = pdfView.currentSelection != null
        return true
    }

    private companion object {
        const val HORIZONTAL_SCROLL_FACTOR = 14
        const val VERTICAL_SCROLL_FACTOR = 14
    }
}
