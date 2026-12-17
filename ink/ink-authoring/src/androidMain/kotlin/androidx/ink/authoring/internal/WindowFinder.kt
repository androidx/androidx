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

package androidx.ink.authoring.internal

import android.app.Activity
import android.content.ContextWrapper
import android.view.View
import android.view.Window
import androidx.annotation.UiThread
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentManager

internal object WindowFinder {

    /**
     * Returns the [Window] currently hosting [view], or `null` if it cannot be matched (for
     * example, when [view] is detached or hosted in a `PopupWindow` or standalone `Dialog` backed
     * by an [Activity] context).
     */
    @UiThread
    fun findWindow(view: View): Window? {
        val rootView = view.rootView

        // Unwrap the ContextWrapper hierarchy to see if its root is an Activity hosting this view.
        val rootContext = run {
            var current = view.context
            while (current !is Activity && current is ContextWrapper) current = current.baseContext
            current
        }
        if (rootContext is Activity) {
            rootContext.window
                ?.takeIf { it.hostsRootView(rootView) }
                ?.let {
                    return it
                }
        }

        // If the View is hosted inside a DialogFragment, or inside a Fragment whose wrapped Context
        // does not have the Activity as a direct ancestor, inspect the Fragment's dialog or
        // activity
        // window instead.
        val fragment =
            try {
                // There is no version of this function that returns null when no Fragment is found
                // for the
                // view, it only throws in that case, so wrap it in a try-catch.
                FragmentManager.findFragment<Fragment>(view)
            } catch (ex: IllegalStateException) {
                // Normally it's a bad idea to catch a RuntimeException like this - do not imitate!
                null
            }
        val dialogWindow = (fragment as? DialogFragment)?.dialog?.window
        if (dialogWindow != null && dialogWindow.hostsRootView(rootView)) return dialogWindow
        return fragment?.activity?.window?.takeIf { it.hostsRootView(rootView) }
    }

    private fun Window.hostsRootView(rootView: View): Boolean = peekDecorView() === rootView
}
