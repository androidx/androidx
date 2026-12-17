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
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable

/**
 * A sealed class that represents the concept of a `FontFamily` in Remote Compose.
 *
 * @property name The name used by the player to resolve the font (e.g., "serif").
 */
@Immutable
public sealed class RemoteFontFamily(public val name: String, private val fontFamilyName: String) {

    /** Represents the default system font family. */
    public object Default : RemoteFontFamily("default", "RemoteFontFamily.Default")

    /** Represents the sans-serif system font family. */
    public object SansSerif : RemoteFontFamily("sans-serif", "RemoteFontFamily.SansSerif")

    /** Represents the serif system font family. */
    public object Serif : RemoteFontFamily("serif", "RemoteFontFamily.Serif")

    /** Represents the monospace system font family. */
    public object Monospace : RemoteFontFamily("monospace", "RemoteFontFamily.Monospace")

    /** Represents the cursive system font family. */
    public object Cursive : RemoteFontFamily("cursive", "RemoteFontFamily.Cursive")

    /**
     * Represents a custom or system font family referenced by name.
     *
     * @param name The font family name resolved by the player.
     * @constructor Creates a [Named] font family.
     */
    @Immutable
    public class Named public constructor(name: String) :
        RemoteFontFamily(name, "RemoteFontFamily.Named($name)") {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is Named) return false
            if (name != other.name) return false
            return true
        }

        override fun hashCode(): Int {
            return name.hashCode()
        }
    }

    /**
     * Converts this [RemoteFontFamily] into a [RemoteTypeface].
     *
     * @param weight The font weight in the range `1..1000`. Defaults to `400` (normal).
     * @param isItalic Whether the typeface is italic. Defaults to `false`.
     * @return the corresponding [RemoteTypeface] for this [RemoteFontFamily]
     */
    @Stable
    public fun toRemoteTypeface(
        @IntRange(from = 1, to = 1000) weight: Int = 400,
        isItalic: Boolean = false,
    ): RemoteTypeface {
        if (weight == 400 && !isItalic) {
            return when (this) {
                Default -> RemoteTypeface.Default
                SansSerif -> RemoteTypeface.SansSerif
                Serif -> RemoteTypeface.Serif
                Monospace -> RemoteTypeface.Monospace
                Cursive -> RemoteTypeface.Named("cursive", weight = 400, isItalic = false)
                is Named -> RemoteTypeface.Named(name, weight = 400, isItalic = false)
                NonExhaustive -> RemoteTypeface.Default
            }
        }
        if (this === Default && weight == 700 && !isItalic) {
            return RemoteTypeface.DefaultBold
        }
        return RemoteTypeface.Named(name, weight = weight, isItalic = isItalic)
    }

    override fun toString(): String = fontFamilyName

    private object NonExhaustive : RemoteFontFamily("", "RemoteFontFamily.NonExhaustive")
}
