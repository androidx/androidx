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

import androidx.annotation.RestrictTo
import androidx.compose.remote.core.operations.layout.managers.TextLayout
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import kotlin.jvm.JvmInline

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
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
        @Stable public val Unspecified: RemoteTextAlign = RemoteTextAlign(Int.MIN_VALUE)

        @Stable public val Left: RemoteTextAlign = RemoteTextAlign(TextLayout.TEXT_ALIGN_LEFT)

        @Stable public val Right: RemoteTextAlign = RemoteTextAlign(TextLayout.TEXT_ALIGN_RIGHT)

        @Stable public val Center: RemoteTextAlign = RemoteTextAlign(TextLayout.TEXT_ALIGN_CENTER)

        @Stable public val Justify: RemoteTextAlign = RemoteTextAlign(TextLayout.TEXT_ALIGN_JUSTIFY)

        @Stable public val Start: RemoteTextAlign = RemoteTextAlign(TextLayout.TEXT_ALIGN_START)

        @Stable public val End: RemoteTextAlign = RemoteTextAlign(TextLayout.TEXT_ALIGN_END)
    }
}
