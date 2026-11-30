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

package androidx.compose.remote.creation.compose.text

import androidx.compose.remote.core.operations.layout.managers.TextLayout
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import kotlin.jvm.JvmInline

/** Defines how text is aligned horizontally in Remote Compose. */
@Immutable
@JvmInline
public value class RemoteTextAlign internal constructor(internal val value: Int) {
    override fun toString(): String =
        when (this) {
            Unspecified -> "RemoteTextAlign.Unspecified"
            Left -> "RemoteTextAlign.Left"
            Right -> "RemoteTextAlign.Right"
            Center -> "RemoteTextAlign.Center"
            Justify -> "RemoteTextAlign.Justify"
            Start -> "RemoteTextAlign.Start"
            End -> "RemoteTextAlign.End"
            else -> "Invalid($value)"
        }

    public companion object {
        /** Represents an unset [RemoteTextAlign] value. */
        @Stable public val Unspecified: RemoteTextAlign = RemoteTextAlign(Int.MIN_VALUE)

        /** Align the text on the left edge of the container. */
        @Stable public val Left: RemoteTextAlign = RemoteTextAlign(TextLayout.TEXT_ALIGN_LEFT)

        /** Align the text on the right edge of the container. */
        @Stable public val Right: RemoteTextAlign = RemoteTextAlign(TextLayout.TEXT_ALIGN_RIGHT)

        /** Align the text in the center of the container. */
        @Stable public val Center: RemoteTextAlign = RemoteTextAlign(TextLayout.TEXT_ALIGN_CENTER)

        /**
         * Stretches wrapped lines of text to fill the container width. Lines ending with hard line
         * breaks align to [Start].
         */
        @Stable public val Justify: RemoteTextAlign = RemoteTextAlign(TextLayout.TEXT_ALIGN_JUSTIFY)

        /**
         * Align the text on the leading edge of the container (the left edge in LTR layouts and the
         * right edge in RTL layouts).
         */
        @Stable public val Start: RemoteTextAlign = RemoteTextAlign(TextLayout.TEXT_ALIGN_START)

        /**
         * Align the text on the trailing edge of the container (the right edge in LTR layouts and
         * the left edge in RTL layouts).
         */
        @Stable public val End: RemoteTextAlign = RemoteTextAlign(TextLayout.TEXT_ALIGN_END)
    }
}

/** `true` when this [RemoteTextAlign] is not [RemoteTextAlign.Unspecified]. */
@Stable
public inline val RemoteTextAlign.isSpecified: Boolean
    get() = this != RemoteTextAlign.Unspecified

/**
 * Returns this [RemoteTextAlign] if [isSpecified], or the result of [block] otherwise.
 *
 * @param block Fallback value provider invoked when this value is [RemoteTextAlign.Unspecified].
 * @return this [RemoteTextAlign] if specified, or the result of [block]
 */
@Stable
public inline fun RemoteTextAlign.takeOrElse(block: () -> RemoteTextAlign): RemoteTextAlign =
    if (isSpecified) this else block()
