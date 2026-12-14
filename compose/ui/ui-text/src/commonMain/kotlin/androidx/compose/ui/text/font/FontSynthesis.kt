/*
 * Copyright 2019 The Android Open Source Project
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
package androidx.compose.ui.text.font

import androidx.compose.ui.text.internal.requirePrecondition

private const val AllFlags = 0xffff
private const val WeightFlag = 0x1
private const val StyleFlag = 0x2

/**
 * Possible options for font synthesis.
 *
 * `FontSynthesis` is used to specify whether the system should fake bold or slanted glyphs when the
 * [FontFamily] used does not contain bold or oblique [Font]s.
 *
 * If the font family does not include a requested [FontWeight] or [FontStyle], the system fakes
 * bold or slanted glyphs when the [Weight] or [Style], respectively, or both when [All] is set. If
 * this is not desired, use [None] to disable font synthesis.
 *
 * It is possible to fake an increase of [FontWeight] but not a decrease. It is possible to fake a
 * regular font slanted, but not vice versa.
 *
 * `FontSynthesis` works the same way as the
 * [CSS font-synthesis](https://www.w3.org/TR/css-fonts-4/#font-synthesis) property.
 *
 * @property value The integer representation of the [FontSynthesis].
 * @sample androidx.compose.ui.text.samples.FontFamilySynthesisSample
 */
@kotlin.jvm.JvmInline
public value class FontSynthesis internal constructor(public val value: Int) {

    public override fun toString(): String {
        return when (this) {
            None -> "None"
            Weight -> "Weight"
            Style -> "Style"
            All -> "All"
            else -> "Invalid"
        }
    }

    // NOTE: The values below are selected to be used as flags. See isWeightOn for instance.
    public companion object {
        /**
         * Turns off font synthesis. Neither bold nor slanted faces are synthesized if they don't
         * exist in the [FontFamily]
         */
        public val None: FontSynthesis
            get() = FontSynthesis(0)

        /**
         * Only a bold font is synthesized, if it is not available in the [FontFamily]. Slanted
         * fonts will not be synthesized.
         */
        public val Weight: FontSynthesis
            get() = FontSynthesis(WeightFlag)

        /**
         * Only an slanted font is synthesized, if it is not available in the [FontFamily]. Bold
         * fonts will not be synthesized.
         */
        public val Style: FontSynthesis
            get() = FontSynthesis(StyleFlag)

        /**
         * The system synthesizes both bold and slanted fonts if either of them are not available in
         * the [FontFamily]
         */
        public val All: FontSynthesis
            get() = FontSynthesis(AllFlags)

        /**
         * Mask of the packed flags (`WeightFlag or StyleFlag = 0b11`). Update
         * [androidx.compose.ui.text.SpanStyle] bit pack code if you add a new flag.
         */
        internal const val MAX_FONT_SYNTHESIS_MASK = WeightFlag or StyleFlag

        /**
         * Creates a [FontSynthesis] from the given integer value. This can be useful if you need to
         * serialize/deserialize [FontSynthesis] values.
         *
         * @param value The integer representation of the [FontSynthesis].
         * @throws IllegalArgumentException if the given [value] is not recognized.
         * @see androidx.compose.ui.text.font.FontSynthesis.value
         */
        public fun valueOf(value: Int): FontSynthesis {
            requirePrecondition(
                value == 0 || value == WeightFlag || value == StyleFlag || value == AllFlags
            ) {
                "The given value=$value is not recognized by FontSynthesis."
            }
            return FontSynthesis(value)
        }
    }

    internal val isWeightOn: Boolean
        get() = value and WeightFlag != 0

    internal val isStyleOn: Boolean
        get() = value and StyleFlag != 0
}

/**
 * Perform platform-specific font synthesis such as fake bold or fake italic.
 *
 * Platforms are not required to support synthesis, in which case they should return [typeface].
 *
 * Platforms that support synthesis should check [FontSynthesis.isWeightOn] and
 * [FontSynthesis.isStyleOn] in this method before synthesizing bold or italic, respectively.
 *
 * @param typeface a platform-specific typeface
 * @param font initial font that generated the typeface via loading
 * @param requestedWeight app-requested weight (may be different than the font's weight)
 * @param requestedStyle app-requested style (may be different than the font's style)
 * @return a synthesized typeface, or the passed [typeface] if synthesis is not needed or supported.
 */
internal expect fun FontSynthesis.synthesizeTypeface(
    typeface: Any,
    font: Font,
    requestedWeight: FontWeight,
    requestedStyle: FontStyle,
): Any
