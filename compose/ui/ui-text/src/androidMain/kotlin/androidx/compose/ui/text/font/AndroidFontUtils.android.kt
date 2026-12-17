/*
 * Copyright 2021 The Android Open Source Project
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

import android.graphics.Typeface
import android.os.Build
import androidx.annotation.RequiresApi

internal val FontWeight.Companion.AndroidBold
    get() = W600

/**
 * Lookup style used by [android.graphics.Typeface].
 *
 * May return one of:
 * - [Typeface.BOLD_ITALIC]
 * - [Typeface.BOLD]
 * - [Typeface.ITALIC]
 * - [Typeface.NORMAL]
 */
internal fun getAndroidTypefaceStyle(fontWeight: FontWeight, fontStyle: FontStyle): Int {
    val isBold = fontWeight >= FontWeight.AndroidBold
    val isItalic = fontStyle == FontStyle.Italic
    return getAndroidTypefaceStyle(isBold, isItalic)
}

/**
 * Lookup android typeface style without requiring a [FontWeight] or [FontStyle] object.
 *
 * May return one of:
 * - [Typeface.BOLD_ITALIC]
 * - [Typeface.BOLD]
 * - [Typeface.ITALIC]
 * - [Typeface.NORMAL]
 */
internal fun getAndroidTypefaceStyle(isBold: Boolean, isItalic: Boolean): Int {
    return if (isItalic && isBold) {
        Typeface.BOLD_ITALIC
    } else if (isBold) {
        Typeface.BOLD
    } else if (isItalic) {
        Typeface.ITALIC
    } else {
        Typeface.NORMAL
    }
}

/**
 * This class is here to ensure that the classes that use this API will get verified and can be AOT
 * compiled. It is expected that this class will soft-fail verification, but the classes which use
 * this method will pass.
 */
@RequiresApi(28)
internal object TypefaceHelperMethodsApi28 {
    @RequiresApi(28)
    fun create(typeface: Typeface, finalFontWeight: Int, finalFontStyle: Boolean) =
        Typeface.create(typeface, finalFontWeight, finalFontStyle)

    /** Returns the numeric weight (`1..1000`) of [typeface] on API 28+. */
    @RequiresApi(28) fun getWeight(typeface: Typeface): Int = typeface.weight
}

/**
 * Resolves a system-installed font family name (such as `sans-serif-condensed` or
 * `sans-serif-medium`) to a [FontFamily] backed by [Font], preserving its intrinsic weight so
 * nested bold and italic styles synthesize without altering legacy `FontFamily(Typeface)` behavior.
 * Returns `null` if [familyName] is blank or falls back to [Typeface.DEFAULT].
 */
internal fun optionalFontFamilyFromName(familyName: String?): FontFamily? {
    if (familyName.isNullOrEmpty()) return null
    val typeface = Typeface.create(familyName, Typeface.NORMAL)
    if (
        typeface == Typeface.DEFAULT ||
            typeface == Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
    ) {
        return null
    }
    val weight =
        if (Build.VERSION.SDK_INT >= 28) {
            val nativeWeight = TypefaceHelperMethodsApi28.getWeight(typeface)
            if (nativeWeight in 1..1000) FontWeight(nativeWeight) else FontWeight.Normal
        } else {
            systemFontFamilyWeight(familyName)
        }
    return FontFamily(Font(typeface, weight))
}

/** Infers the intrinsic [FontWeight] of a pre-API 28 system font alias from its family suffix. */
private fun systemFontFamilyWeight(familyName: String): FontWeight {
    return when {
        familyName.endsWith("-thin", ignoreCase = true) -> FontWeight.Thin
        familyName.endsWith("-extralight", ignoreCase = true) ||
            familyName.endsWith("-ultralight", ignoreCase = true) -> FontWeight.ExtraLight
        familyName.endsWith("-light", ignoreCase = true) -> FontWeight.Light
        familyName.endsWith("-medium", ignoreCase = true) -> FontWeight.Medium
        familyName.endsWith("-semibold", ignoreCase = true) ||
            familyName.endsWith("-demibold", ignoreCase = true) -> FontWeight.SemiBold
        familyName.endsWith("-bold", ignoreCase = true) -> FontWeight.Bold
        familyName.endsWith("-extrabold", ignoreCase = true) ||
            familyName.endsWith("-ultrabold", ignoreCase = true) -> FontWeight.ExtraBold
        familyName.endsWith("-black", ignoreCase = true) ||
            familyName.endsWith("-heavy", ignoreCase = true) -> FontWeight.Black
        else -> FontWeight.Normal
    }
}
