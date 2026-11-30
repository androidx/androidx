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

import androidx.annotation.IntRange
import androidx.annotation.RestrictTo
import androidx.compose.runtime.Immutable

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@Immutable
public sealed interface RemoteTypeface {
    public val name: String

    public object Default : RemoteTypeface {
        override val name: String = "default"
    }

    public object DefaultBold : RemoteTypeface {
        override val name: String = "default-bold"
    }

    public object SansSerif : RemoteTypeface {
        override val name: String = "sans-serif"
    }

    public object Serif : RemoteTypeface {
        override val name: String = "serif"
    }

    public object Monospace : RemoteTypeface {
        override val name: String = "monospace"
    }

    @Immutable
    public class Named(
        private val fontName: String,
        @IntRange(from = 1, to = 1000) public val weight: Int = 400,
        public val isItalic: Boolean = false,
    ) : RemoteTypeface {
        override val name: String = fontName

        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is Named) return false
            if (name != other.name) return false
            if (weight != other.weight) return false
            if (isItalic != other.isItalic) return false
            return true
        }

        override fun hashCode(): Int {
            var result = name.hashCode()
            result = 31 * result + weight
            result = 31 * result + isItalic.hashCode()
            return result
        }

        override fun toString(): String =
            "RemoteTypeface.Named(name='$name', weight=$weight, isItalic=$isItalic)"
    }

    public enum class Style {
        Normal,
        Bold,
        Italic,
        BoldItalic,
    }

    public companion object {
        public fun create(fontName: String?, style: Style = Style.Normal): RemoteTypeface {
            if (fontName == null) {
                return when (style) {
                    Style.Normal -> Default
                    Style.Bold -> DefaultBold
                    Style.Italic -> Named("default", weight = 400, isItalic = true)
                    Style.BoldItalic -> Named("default", weight = 700, isItalic = true)
                }
            }
            val weight = if (style == Style.Bold || style == Style.BoldItalic) 700 else 400
            val isItalic = style == Style.Italic || style == Style.BoldItalic
            return Named(fontName, weight, isItalic)
        }
    }
}
