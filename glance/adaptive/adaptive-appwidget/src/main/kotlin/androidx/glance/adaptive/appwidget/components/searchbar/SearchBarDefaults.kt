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

package androidx.glance.adaptive.appwidget.components.searchbar

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Design geometry and typography tokens shared by the search bar across backends. */
internal object SearchBarDefaults {

    /** Total row height enforced as the search bar's minimum touch target (`48 dp`). */
    val TouchHeight: Dp = 48.dp

    /** Vertical inset above and below the visual pill inside [TouchHeight] (`4 dp`). */
    val VerticalInset: Dp = 4.dp

    /** Height of the filled pill drawn inside [TouchHeight] (`40 dp`). */
    val VisualHeight: Dp = 40.dp

    /** Corner radius that rounds the ends of the [VisualHeight] pill fully (`20 dp`). */
    val PillCornerRadius: Dp = 20.dp

    /** Leading and trailing padding inside the visual pill (`14 dp`). */
    val HorizontalPadding: Dp = 14.dp

    /** Edge length of the search glyph (`20 dp`). */
    val GlyphSize: Dp = 20.dp

    /** Horizontal gap between the search glyph and the hint text (`8 dp`). */
    val GlyphToHintGap: Dp = 8.dp

    /** Type size of the single-line hint text (`title-small`, `14 sp`). */
    val HintTextSize: TextUnit = 14.sp
}
