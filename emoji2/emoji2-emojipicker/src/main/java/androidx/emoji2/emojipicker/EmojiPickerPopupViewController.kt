package androidx.emoji2.emojipicker

/*
 * Copyright 2022 The Android Open Source Project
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

import android.content.Context
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams
import android.view.WindowManager
import android.widget.PopupWindow
import android.widget.Toast
import kotlin.math.roundToInt

/**
 * Default controller class for emoji picker popup view.
 *
 * <p>Shows the popup view above the target Emoji. View under control is a {@code
 * EmojiPickerPopupView}.
 */
internal class EmojiPickerPopupViewController(
    private val context: Context,
    private val emojiPickerPopupView: EmojiPickerPopupView,
    private val clickedEmojiView: View,
) {
    private val popupWindow: PopupWindow =
        PopupWindow(
            emojiPickerPopupView,
            LayoutParams.WRAP_CONTENT,
            LayoutParams.WRAP_CONTENT,
            /* focusable= */ false,
        )

    /**
     * Dismisses the popup once the clicked emoji leaves its window. Only used when the picker is
     * hosted in a sub-window: the popup is then parented to the application window rather than to
     * the host window, so nothing else removes it when the host window goes away.
     */
    private val dismissOnDetachListener =
        object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {}

            override fun onViewDetachedFromWindow(v: View) {
                dismiss()
            }
        }

    fun show() {
        popupWindow.apply {
            val location = IntArray(2)
            clickedEmojiView.getLocationInWindow(location)
            // Make the popup view center align with the target emoji view.
            val x =
                location[0] + clickedEmojiView.width / 2f -
                    emojiPickerPopupView.getPopupViewWidth() / 2f
            val y = location[1] - emojiPickerPopupView.getPopupViewHeight()
            // Set background drawable so that the popup window is dismissed properly when clicking
            // outside / scrolling for API < 23.
            setBackgroundDrawable(context.getDrawable(R.drawable.popup_view_rounded_background))
            isOutsideTouchable = true
            isTouchable = true
            animationStyle = R.style.VariantPopupAnimation
            elevation =
                clickedEmojiView.context.resources
                    .getDimensionPixelSize(R.dimen.emoji_picker_popup_view_elevation)
                    .toFloat()
            try {
                if (Build.VERSION.SDK_INT >= 26 && isHostedInSubWindow()) {
                    // The window manager rejects a sub-window whose parent is itself a sub-window,
                    // which is what showAtLocation asks for when the picker is inside a popup
                    // (b/278306916). From API 26, showAsDropDown parents the popup to the
                    // application window that contains the host window instead, and positions it
                    // from the anchor's location on screen.
                    // Setting overlapAnchor anchors offsets to the top-left corner of the emoji so
                    // PopupWindow.tryFitVertical() does not shift the popup up by an extra
                    // clickedEmojiView.height when the host window overlaps an IME or bottom bar.
                    // TYPE_APPLICATION_SUB_PANEL keeps the popup above the host window, which is
                    // now its sibling.
                    windowLayoutType = WindowManager.LayoutParams.TYPE_APPLICATION_SUB_PANEL
                    overlapAnchor = true
                    showAsDropDown(
                        clickedEmojiView,
                        x.roundToInt() - location[0],
                        y - location[1],
                        Gravity.NO_GRAVITY,
                    )
                    clickedEmojiView.addOnAttachStateChangeListener(dismissOnDetachListener)
                    setOnDismissListener {
                        clickedEmojiView.removeOnAttachStateChangeListener(dismissOnDetachListener)
                    }
                } else {
                    showAtLocation(clickedEmojiView, Gravity.NO_GRAVITY, x.roundToInt(), y)
                }
            } catch (e: WindowManager.BadTokenException) {
                // A failed show leaves the popup marked as showing and, with showAsDropDown,
                // attached to the clicked emoji. It would follow the emoji on the next scroll or
                // layout and update a window that was never added, which can throw. Reset it.
                dismiss()
                Toast.makeText(
                        context,
                        "Don't use EmojiPickerView inside a Popup",
                        Toast.LENGTH_LONG,
                    )
                    .show()
            }
        }
    }

    fun dismiss() {
        if (popupWindow.isShowing) {
            popupWindow.dismiss()
        }
    }

    /**
     * Whether the clicked emoji is in a sub-window, such as a [PopupWindow], rather than in a
     * top-level window, such as the window of an activity, a dialog or an input method.
     */
    private fun isHostedInSubWindow(): Boolean =
        clickedEmojiView.windowToken != clickedEmojiView.applicationWindowToken
}
