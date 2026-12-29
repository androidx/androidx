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

package androidx.glance.adaptive.appwidget.components.minibulb

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.glance.adaptive.appwidget.components.iconbutton.IconButtonDefaults

/** Design geometry helpers shared by the Quick Actions mini bulb across backends. */
internal object MiniBulbDefaults {

    /** Standard mini bulb diameter (`56 dp`). */
    val DesignSize: Dp = 56.dp

    /** Large mini bulb diameter (`90 dp`). */
    val LargeSize: Dp = 90.dp

    /**
     * Edge length of the glyph centered inside a mini bulb of diameter [containerSize], delegating
     * to [IconButtonDefaults.bulbGlyphSize] (`26 dp` in `56 dp` bulbs, `44 dp` from `72 dp`) and
     * clamping to `[1.dp, containerSize]` so the glyph stays valid and never overflows small
     * containers.
     */
    fun glyphSize(containerSize: Dp): Dp {
        val clamped = containerSize.coerceAtLeast(1.dp)
        return IconButtonDefaults.bulbGlyphSize(clamped).coerceAtMost(clamped)
    }
}
