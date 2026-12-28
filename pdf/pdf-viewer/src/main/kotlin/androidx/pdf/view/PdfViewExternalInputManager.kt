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

import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent

/**
 * This manager acts as a central dispatcher for external input. It inspects each event to determine
 * if an action, such as scrolling, should be performed. If so, it delegates the action to a
 * [PdfViewExternalInputHandler].
 *
 * @param pdfView The view on which the actions are to performed.
 */
internal class PdfViewExternalInputManager(
    pdfView: PdfView,
    gestureHandler: GestureTracker.GestureHandler,
) {

    private val keyboardActionHandler: PdfViewKeyboardActionHandler =
        PdfViewKeyboardActionHandler(pdfView)
    private val mouseActionHandler: PdfViewMouseActionHandler =
        PdfViewMouseActionHandler(pdfView, gestureHandler)

    /**
     * Handles a [KeyEvent] and triggers the corresponding action if it's a recognized key press.
     *
     * This method only processes `ACTION_DOWN` events for supported key codes.
     *
     * @param event The [KeyEvent] to process.
     * @return `true` if the key event was handled, `false` otherwise.
     */
    fun handleKeyEvent(event: KeyEvent): Boolean {
        if (event.action != KeyEvent.ACTION_DOWN) {
            return false
        }
        return when (event.keyCode) {
            KeyEvent.KEYCODE_0,
            KeyEvent.KEYCODE_NUMPAD_0 -> {
                if (event.isCtrlPressed) {
                    keyboardActionHandler.zoomFitToWidth()
                    return true
                }
                false
            }
            KeyEvent.KEYCODE_A -> {
                if (event.isCtrlPressed) {
                    keyboardActionHandler.selectAllText()
                    return true
                }
                false
            }
            KeyEvent.KEYCODE_C -> {
                if (event.isCtrlPressed) {
                    keyboardActionHandler.copySelection()
                    true
                } else {
                    false
                }
            }
            KeyEvent.KEYCODE_DPAD_DOWN -> {
                keyboardActionHandler.scrollDown()
                true
            }
            KeyEvent.KEYCODE_DPAD_LEFT -> {
                keyboardActionHandler.scrollLeftOrScrollToPreviousPage()
            }
            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                keyboardActionHandler.scrollRightOrScrollToNextPage()
                true
            }
            KeyEvent.KEYCODE_DPAD_UP -> {
                keyboardActionHandler.scrollUp()
                true
            }
            KeyEvent.KEYCODE_ESCAPE -> {
                keyboardActionHandler.clearSelection()
            }
            KeyEvent.KEYCODE_EQUALS,
            KeyEvent.KEYCODE_PLUS,
            KeyEvent.KEYCODE_NUMPAD_ADD -> {
                if (event.isCtrlPressed) {
                    keyboardActionHandler.zoomIn()
                    return true
                }
                false
            }
            KeyEvent.KEYCODE_MINUS,
            KeyEvent.KEYCODE_NUMPAD_SUBTRACT -> {
                if (event.isCtrlPressed) {
                    keyboardActionHandler.zoomOut()
                    return true
                }
                false
            }
            else -> false
        }
    }

    /**
     * Handles a [MotionEvent] and triggers the corresponding action if it's a recognized mouse
     * shortcut.
     *
     * @param event The [MotionEvent] to process.
     * @return `true` if the key event was handled, `false` otherwise.
     */
    fun handleMouseEvent(event: MotionEvent): Boolean {
        if (
            event.actionMasked == MotionEvent.ACTION_CANCEL &&
                mouseActionHandler.isPrimaryPressInProgress
        ) {
            return mouseActionHandler.handlePrimaryButtonEvent(event)
        }

        if (
            event.source != InputDevice.SOURCE_MOUSE && event.source != InputDevice.SOURCE_TOUCHPAD
        ) {
            return false
        }

        val isTouchAction =
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN,
                MotionEvent.ACTION_MOVE,
                MotionEvent.ACTION_UP,
                MotionEvent.ACTION_CANCEL -> true
                else -> false
            }

        if (
            isTouchAction &&
                (mouseActionHandler.isPrimaryPressInProgress ||
                    event.buttonState == MotionEvent.BUTTON_PRIMARY)
        ) {
            return mouseActionHandler.handlePrimaryButtonEvent(event)
        }

        if (event.action == MotionEvent.ACTION_SCROLL) {
            val vscroll = event.getAxisValue(MotionEvent.AXIS_VSCROLL)
            val isCtrlPressed = event.metaState and KeyEvent.META_CTRL_ON != 0
            when {
                vscroll > 0 -> {
                    if (isCtrlPressed) mouseActionHandler.zoomOut(event.x, event.y)
                    else mouseActionHandler.scrollUp()
                }
                vscroll < 0 -> {
                    if (isCtrlPressed) mouseActionHandler.zoomIn(event.x, event.y)
                    else mouseActionHandler.scrollDown()
                }
            }

            val hscroll = event.getAxisValue(MotionEvent.AXIS_HSCROLL)
            when {
                hscroll > 0 -> mouseActionHandler.scrollRight()
                hscroll < 0 -> mouseActionHandler.scrollLeft()
            }

            return (hscroll != 0f || vscroll != 0f)
        }
        return false
    }
}
