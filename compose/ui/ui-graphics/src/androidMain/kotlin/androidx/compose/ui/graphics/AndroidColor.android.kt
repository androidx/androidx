/*
 * Copyright 2025 The Android Open Source Project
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

package androidx.compose.ui.graphics

import android.os.Build
import androidx.annotation.ColorLong
import androidx.annotation.DoNotInline
import androidx.compose.ui.graphics.colorspace.ColorSpaces

// Compose IDs up to CieLab match Android's ColorSpace.Named directly.
private const val MaxDirectColorSpaceId = ColorSpaces.CieLabId

// Acescg is the last directly mapped ID that Paint and Shader can render.
private const val MaxDirectRenderableColorSpaceId = ColorSpaces.AcescgId

/**
 * Converts the [Color] to a 64-bit [ColorLong] value that can be used by Android's framework.
 * [Color.value] isn't fully compatible with Android's 64-bit [ColorLong] values as some color
 * spaces differ, so this method handles the conversion. Color spaces that are not supported by the
 * current Android API level will safely fallback to the [ColorSpaces.Srgb] color space.
 */
@ColorLong
public fun Color.toColorLong(): Long {
    val packed = value.toLong()
    val id = packed.toInt() and 0x3F
    return if (id <= MaxDirectColorSpaceId) packed else toColorLongOutline(id)
}

// Outlined so toColorLong() stays small enough for ART to inline at call sites.
@DoNotInline
private fun Color.toColorLongOutline(id: Int): Long {
    val supported =
        when (id) {
            ColorSpaces.Bt2020HlgId,
            ColorSpaces.Bt2020PqId -> Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE
            ColorSpaces.OklabId -> Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA
            else -> false
        }
    if (supported) {
        return value.toLong() - 1L
    }
    // Color.Unspecified maps to transparent sRGB (0L). Other colors fall back to sRGB.
    return if (isUnspecified) 0L else convertToSrgbColorLong()
}

/**
 * Creates a Color from an Android 64-bit color value. This differs from the [Color] constructor
 * accepting a [Long] in that the constructor assumes the incoming value is a 32-bit ARGB color,
 * while this is a 64-bit [ColorLong] color from Android. [Color.value] isn't fully compatible with
 * Android's 64-bit [ColorLong] values as some color spaces differ, so this method handles the
 * conversion.
 */
public fun Color.Companion.fromColorLong(@ColorLong colorLong: Long): Color {
    // Platform IDs 0..15 match Compose IDs directly (bits 4..5 are 0). Platform IDs 16..18 shift
    // up by 1 to skip Compose's Unspecified (16), which cannot carry into bit 6 (alpha).
    val color = if ((colorLong.toInt() and 0x30) == 0) colorLong else colorLong + 1L
    return Color(color.toULong())
}

/**
 * Converts this [Color] to a platform-compatible [ColorLong] suitable for use with
 * [android.graphics.Paint] and [android.graphics.Shader] APIs. Color spaces that are not supported
 * for rendering (e.g., CIE XYZ, CIE Lab, Oklab) are converted to [ColorSpaces.Srgb] before
 * encoding.
 */
@ColorLong
internal fun Color.toSupportedColorLong(): Long {
    val packed = value.toLong()
    val id = packed.toInt() and 0x3F
    return if (id <= MaxDirectRenderableColorSpaceId) packed else toSupportedColorLongOutline(id)
}

// Outlined so toSupportedColorLong() stays small enough for ART to inline at call sites.
@DoNotInline
private fun Color.toSupportedColorLongOutline(id: Int): Long {
    if (
        (id == ColorSpaces.Bt2020HlgId || id == ColorSpaces.Bt2020PqId) &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE
    ) {
        return value.toLong() - 1L
    }
    // Color.Unspecified maps to transparent sRGB (0L). Other non-renderable colors convert to sRGB.
    return if (isUnspecified) 0L else convertToSrgbColorLong()
}

private fun Color.convertToSrgbColorLong(): Long = convert(ColorSpaces.Srgb).value.toLong()
