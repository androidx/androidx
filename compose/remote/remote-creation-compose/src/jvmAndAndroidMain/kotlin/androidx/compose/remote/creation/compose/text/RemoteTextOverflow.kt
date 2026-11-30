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
public value class RemoteTextOverflow internal constructor(internal val value: Int) {
    override fun toString(): String =
        when (this) {
            Clip -> "RemoteTextOverflow.Clip"
            Ellipsis -> "RemoteTextOverflow.Ellipsis"
            Visible -> "RemoteTextOverflow.Visible"
            StartEllipsis -> "RemoteTextOverflow.StartEllipsis"
            MiddleEllipsis -> "RemoteTextOverflow.MiddleEllipsis"
            else -> "Invalid($value)"
        }

    public companion object {
        @Stable public val Clip: RemoteTextOverflow = RemoteTextOverflow(TextLayout.OVERFLOW_CLIP)

        @Stable
        public val Ellipsis: RemoteTextOverflow = RemoteTextOverflow(TextLayout.OVERFLOW_ELLIPSIS)

        @Stable
        public val Visible: RemoteTextOverflow = RemoteTextOverflow(TextLayout.OVERFLOW_VISIBLE)

        @Stable
        public val StartEllipsis: RemoteTextOverflow =
            RemoteTextOverflow(TextLayout.OVERFLOW_START_ELLIPSIS)

        @Stable
        public val MiddleEllipsis: RemoteTextOverflow =
            RemoteTextOverflow(TextLayout.OVERFLOW_MIDDLE_ELLIPSIS)
    }
}
