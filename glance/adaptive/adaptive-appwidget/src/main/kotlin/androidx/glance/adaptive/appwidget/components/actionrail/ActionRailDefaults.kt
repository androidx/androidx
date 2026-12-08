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

package androidx.glance.adaptive.appwidget.components.actionrail

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.glance.adaptive.core.selection.HeightTier

/**
 * Design geometry and capacity tokens shared by the trailing vertical action rail across backends.
 */
internal object ActionRailDefaults {

    /** Maximum number of actions shown in the trailing vertical rail at [HeightTier.H3]. */
    const val MAX_ACTIONS_H3: Int = 3

    /** Maximum number of actions shown in the trailing vertical rail at [HeightTier.H4] and up. */
    const val MAX_ACTIONS_H4: Int = 5

    /** Width of the trailing vertical action rail on expanded cards (`W3–W4 × H3+`). */
    val Width: Dp = 48.dp

    /** Horizontal gap between the main card column and the trailing action rail. */
    val Spacing: Dp = 6.dp

    /** Square touch-target size (`48 × 48 dp`) enforced for every action slot in the rail. */
    val SlotSize: Dp = 48.dp

    /** Visual edge length of the primary rounded-square button centered inside [SlotSize]. */
    val PrimaryVisualSize: Dp = 38.dp

    /** Corner radius of the primary rounded-square action button at the top of the rail. */
    val PrimaryCornerRadius: Dp = 12.dp

    /** Glyph size of both primary and secondary action buttons in the trailing action rail. */
    val GlyphSize: Dp = 20.dp

    /**
     * Maximum number of rail buttons that fit without clipping inside [availableHeightDp] at
     * [heightTier], or the tier cap when [availableHeightDp] is `null` (unsized container).
     */
    fun maxFittingActions(availableHeightDp: Float?, heightTier: HeightTier): Int {
        val tierCap = if (heightTier >= HeightTier.H4) MAX_ACTIONS_H4 else MAX_ACTIONS_H3
        if (availableHeightDp == null) return tierCap
        return (availableHeightDp / SlotSize.value).toInt().coerceAtLeast(1).coerceAtMost(tierCap)
    }
}
