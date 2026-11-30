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

package androidx.compose.remote.creation.compose.state

import androidx.annotation.RestrictTo
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import kotlin.jvm.JvmInline

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@Immutable
@JvmInline
public value class RemoteBlendMode internal constructor(internal val value: Int) {
    override fun toString(): String =
        when (this) {
            Clear -> "Clear"
            Src -> "Src"
            Dst -> "Dst"
            SrcOver -> "SrcOver"
            DstOver -> "DstOver"
            SrcIn -> "SrcIn"
            DstIn -> "DstIn"
            SrcOut -> "SrcOut"
            DstOut -> "DstOut"
            SrcAtop -> "SrcAtop"
            DstAtop -> "DstAtop"
            Xor -> "Xor"
            Plus -> "Plus"
            Modulate -> "Modulate"
            Screen -> "Screen"
            Overlay -> "Overlay"
            Darken -> "Darken"
            Lighten -> "Lighten"
            ColorDodge -> "ColorDodge"
            ColorBurn -> "ColorBurn"
            Hardlight -> "Hardlight"
            Softlight -> "Softlight"
            Difference -> "Difference"
            Exclusion -> "Exclusion"
            Multiply -> "Multiply"
            Hue -> "Hue"
            Saturation -> "Saturation"
            Color -> "Color"
            Luminosity -> "Luminosity"
            else -> "Unknown"
        }

    public companion object {
        @Stable public val Clear: RemoteBlendMode = RemoteBlendMode(0)

        @Stable public val Src: RemoteBlendMode = RemoteBlendMode(1)

        @Stable public val Dst: RemoteBlendMode = RemoteBlendMode(2)

        @Stable public val SrcOver: RemoteBlendMode = RemoteBlendMode(3)

        @Stable public val DstOver: RemoteBlendMode = RemoteBlendMode(4)

        @Stable public val SrcIn: RemoteBlendMode = RemoteBlendMode(5)

        @Stable public val DstIn: RemoteBlendMode = RemoteBlendMode(6)

        @Stable public val SrcOut: RemoteBlendMode = RemoteBlendMode(7)

        @Stable public val DstOut: RemoteBlendMode = RemoteBlendMode(8)

        @Stable public val SrcAtop: RemoteBlendMode = RemoteBlendMode(9)

        @Stable public val DstAtop: RemoteBlendMode = RemoteBlendMode(10)

        @Stable public val Xor: RemoteBlendMode = RemoteBlendMode(11)

        @Stable public val Plus: RemoteBlendMode = RemoteBlendMode(12)

        @Stable public val Modulate: RemoteBlendMode = RemoteBlendMode(13)

        @Stable public val Screen: RemoteBlendMode = RemoteBlendMode(14)

        @Stable public val Overlay: RemoteBlendMode = RemoteBlendMode(15)

        @Stable public val Darken: RemoteBlendMode = RemoteBlendMode(16)

        @Stable public val Lighten: RemoteBlendMode = RemoteBlendMode(17)

        @Stable public val ColorDodge: RemoteBlendMode = RemoteBlendMode(18)

        @Stable public val ColorBurn: RemoteBlendMode = RemoteBlendMode(19)

        @Stable public val Hardlight: RemoteBlendMode = RemoteBlendMode(20)

        @Stable public val Softlight: RemoteBlendMode = RemoteBlendMode(21)

        @Stable public val Difference: RemoteBlendMode = RemoteBlendMode(22)

        @Stable public val Exclusion: RemoteBlendMode = RemoteBlendMode(23)

        @Stable public val Multiply: RemoteBlendMode = RemoteBlendMode(24)

        @Stable public val Hue: RemoteBlendMode = RemoteBlendMode(25)

        @Stable public val Saturation: RemoteBlendMode = RemoteBlendMode(26)

        @Stable public val Color: RemoteBlendMode = RemoteBlendMode(27)

        @Stable public val Luminosity: RemoteBlendMode = RemoteBlendMode(28)
    }
}
