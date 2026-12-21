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

package androidx.glance.adaptive.core.templates

import androidx.annotation.ColorInt
import androidx.annotation.RestrictTo
import androidx.collection.IntList
import androidx.collection.MutableIntList
import androidx.collection.emptyIntList

/**
 * Displays a compact status pill with a short [label].
 *
 * @property label non-blank short label inside the tag (for example, `"Z2"`)
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class AdaptiveStatusTag : AdaptiveBlock {
    /** Non-blank short label inside the tag (for example, `"Z2"`). */
    public val label: String

    @get:ColorInt internal val outlineColor: Int?

    internal val dotColors: IntList

    /**
     * Creates a status tag styled with the active surface theme.
     *
     * @param label non-blank short label inside the tag (for example, `"Z2"`)
     * @throws IllegalArgumentException if [label] is blank
     */
    public constructor(label: String) : this(label, null, emptyIntList())

    /**
     * Creates a status tag with explicit outline and status-dot colors.
     *
     * @param label non-blank short label inside the tag (for example, `"Z2"`)
     * @param outlineColor optional ARGB outline color, or `null` to use the active surface theme
     * @param dotColors ARGB colors of the status dots, from leading to trailing; defensively copied
     * @throws IllegalArgumentException if [label] is blank
     */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public constructor(
        label: String,
        @ColorInt outlineColor: Int?,
        dotColors: IntList = emptyIntList(),
    ) : super() {
        require(label.isNotBlank()) { "Status tag label must not be blank." }
        this.label = label
        this.outlineColor = outlineColor
        this.dotColors = copyIntList(dotColors)
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is AdaptiveStatusTag) return false
        return label == other.label &&
            outlineColor == other.outlineColor &&
            dotColors == other.dotColors
    }

    override fun hashCode(): Int {
        var result = label.hashCode()
        result = 31 * result + (outlineColor ?: 0)
        result = 31 * result + dotColors.hashCode()
        return result
    }

    override fun toString(): String =
        "AdaptiveStatusTag(label=$label, outlineColor=$outlineColor, dotColors=$dotColors)"
}

private fun copyIntList(values: IntList): IntList =
    if (values.isEmpty()) {
        emptyIntList()
    } else {
        MutableIntList(values.size).apply { addAll(values) }
    }
