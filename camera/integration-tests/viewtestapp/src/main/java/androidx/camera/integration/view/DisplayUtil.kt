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

package androidx.camera.integration.view

import android.content.Context
import android.hardware.display.DisplayManager
import android.os.Build
import android.view.Display
import androidx.annotation.RequiresApi

internal object DisplayUtil {
    /**
     * Returns [windowDisplay] if it is [Display.DEFAULT_DISPLAY] or (on API 36.1+) another built-in
     * display; otherwise returns [Display.DEFAULT_DISPLAY] obtained from [context]'s
     * [DisplayManager] (avoiding `applicationContext`, which may omit the default display when an
     * external display is connected), falling back to [windowDisplay] if unavailable.
     */
    @JvmStatic
    fun getTargetDisplay(context: Context?, windowDisplay: Display?): Display? {
        if (windowDisplay != null && windowDisplay.displayId == Display.DEFAULT_DISPLAY) {
            return windowDisplay
        }
        val displayManager = context?.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
        if (windowDisplay != null && isBuiltInDisplay(displayManager, windowDisplay)) {
            return windowDisplay
        }
        return displayManager?.getDisplay(Display.DEFAULT_DISPLAY) ?: windowDisplay
    }

    private fun isBuiltInDisplay(displayManager: DisplayManager?, display: Display): Boolean {
        if (display.displayId == Display.DEFAULT_DISPLAY) {
            return true
        }
        if (
            displayManager != null &&
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA &&
                Build.VERSION.SDK_INT_FULL >= Build.VERSION_CODES_FULL.BAKLAVA_1
        ) {
            return Api36Point1Impl.getBuiltInDisplays(displayManager).any {
                it.displayId == display.displayId
            }
        }
        return false
    }

    @RequiresApi(Build.VERSION_CODES_FULL.BAKLAVA_1)
    private object Api36Point1Impl {
        fun getBuiltInDisplays(displayManager: DisplayManager): Array<Display> =
            displayManager.getDisplays(DisplayManager.DISPLAY_CATEGORY_BUILT_IN_DISPLAYS)
    }
}
