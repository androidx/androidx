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

package androidx.glance.adaptive.appwidget.components.icongrid

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Design values of an action tile that every backend draws it with.
 *
 * The tile's corner radius is declared by its drawable
 * (`@android:dimen/system_app_widget_inner_radius` from API 31, with a 16 dp fallback below API
 * 31).
 */
internal object ActionTileDefaults {

    /** Gap between tiles in a grid, across and down. */
    val GridSpacing: Dp = 8.dp

    /** Edge length of a tile's glyph. */
    val GlyphSize: Dp = 24.dp

    /** Inner padding of a tile that draws its label beneath the glyph. */
    val Padding: Dp = 8.dp

    /** Inner padding of a glyph-only tile whose glyph is centered. */
    val IconOnlyPadding: Dp = 6.dp

    /** Vertical gap between a tile's glyph and its text block. */
    val GlyphToTextGap: Dp = 4.dp

    /** Vertical gap between a tile's label and its caption. */
    val LabelToCaptionGap: Dp = 1.dp

    /** Type size of a tile's label and caption (`label-medium`). */
    val TextSize: TextUnit = 12.sp

    /** Height of a line of a tile's label or caption at the default font scale. */
    val LineHeight: Dp = 16.dp

    /** Most text lines a tile draws in total (label lines plus optional single-line caption). */
    const val MaxTextLines: Int = 3

    /** Most label lines a tile draws when its caption is also shown. */
    const val MaxLabelLinesWithCaption: Int = 2

    /**
     * Vertical chrome a labelled tile takes besides its text: top and bottom [Padding], [GlyphSize]
     * and [GlyphToTextGap].
     */
    val TileChromeHeight: Dp = 44.dp

    /**
     * Minimum row height a tile needs to draw a line of its label beneath its glyph:
     * [TileChromeHeight] and [LineHeight].
     */
    val LabelledTileMinHeight: Dp = 60.dp

    /**
     * Lines of text a tile in a row [rowHeightDp] tall has room for beneath its glyph, at the
     * user's [fontScale], or [MaxTextLines] when the row height is unknown.
     */
    fun textLines(rowHeightDp: Float?, fontScale: Float): Int {
        if (rowHeightDp == null) return MaxTextLines
        val room = rowHeightDp - TileChromeHeight.value
        val lineHeightDp = LineHeight.value * fontScale
        return (room / lineHeightDp).toInt().coerceIn(0, MaxTextLines)
    }

    /**
     * Lines of text each tile in a [rows]-row action tile grid has room for inside [heroHeight], or
     * `0` when [showLabels] is `false`.
     */
    fun gridTextLines(rows: Int, heroHeight: Dp?, showLabels: Boolean, fontScale: Float): Int {
        if (!showLabels) return 0
        val gapsDp = (rows - 1) * GridSpacing.value
        val rowHeightDp = heroHeight?.let { (it.value - gapsDp) / rows }
        return textLines(rowHeightDp, fontScale)
    }

    /**
     * Whether a tile with [textLines] available draws its caption: only when [hasCaption] is `true`
     * and the label still keeps at least one line.
     */
    fun showsCaption(textLines: Int, hasCaption: Boolean): Boolean = hasCaption && textLines >= 2

    /**
     * Maximum number of label lines a tile draws given [textLines] available and [hasCaption].
     *
     * Without a caption, the label takes up to [MaxTextLines] lines; with a caption shown, the
     * caption takes one line and the label takes the rest up to [MaxLabelLinesWithCaption].
     */
    fun labelMaxLines(textLines: Int, hasCaption: Boolean): Int {
        if (textLines <= 0) return 0
        return if (showsCaption(textLines, hasCaption)) {
            (textLines - 1).coerceAtMost(MaxLabelLinesWithCaption)
        } else {
            textLines.coerceAtMost(MaxTextLines)
        }
    }
}
