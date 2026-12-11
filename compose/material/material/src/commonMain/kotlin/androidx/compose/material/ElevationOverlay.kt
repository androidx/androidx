/*
 * Copyright 2020 The Android Open Source Project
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

@file:Suppress("DEPRECATION")

package androidx.compose.material

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.ln

/**
 * CompositionLocal containing the [ElevationOverlay] used by [Surface] components. Provide `null`
 * to turn off [ElevationOverlay]s for the children within this CompositionLocal..
 *
 * @see ElevationOverlay
 */
@Deprecated(
    message =
        "Compose Material 2 (androidx.compose.material) is deprecated and no longer recommended; " +
            "it has been superseded by Material 3. In Material 3, tonal elevation is controlled " +
            "via Surface(tonalElevation = ...) and " +
            "androidx.compose.material3.LocalTonalElevationEnabled instead. " +
            "See https://developer.android.com/develop/ui/compose/designsystems/material2-material3"
)
public val LocalElevationOverlay: ProvidableCompositionLocal<ElevationOverlay?> =
    staticCompositionLocalOf {
        DefaultElevationOverlay
    }

// TODO: make this a fun interface
/**
 * An ElevationOverlay is an overlay applied to the background color of [Surface] components, used
 * to emphasize elevation in dark theme, where shadows are not as visible. An ElevationOverlay does
 * not replace the shadows drawn by a [Surface], but is used as an additional representation of
 * elevation.
 *
 * The default ElevationOverlay only applies in dark theme (![Colors.isLight]), in accordance with
 * the Material specification for
 * [Dark Theme](https://material.io/design/color/dark-theme.html#properties).
 *
 * See [LocalElevationOverlay] to provide your own [ElevationOverlay]. You can provide `null` to
 * have no ElevationOverlay applied.
 */
@Deprecated(
    message =
        "Compose Material 2 (androidx.compose.material) is deprecated and no longer recommended; " +
            "it has been superseded by Material 3. In Material 3, use tonal elevation via " +
            "Surface(tonalElevation = ...) and ColorScheme.surfaceColorAtElevation instead. " +
            "See https://developer.android.com/develop/ui/compose/designsystems/material2-material3"
)
public interface ElevationOverlay {
    /**
     * Returns the new background [Color] to use, representing the original background [color] with
     * an overlay corresponding to [elevation] applied. Typically this should only be applied to
     * [Colors.surface].
     */
    @Composable public fun apply(color: Color, elevation: Dp): Color
}

/** The default [ElevationOverlay] implementation. */
private object DefaultElevationOverlay : ElevationOverlay {
    @ReadOnlyComposable
    @Composable
    override fun apply(color: Color, elevation: Dp): Color {
        val colors = MaterialTheme.colors
        return if (elevation > 0.dp && !colors.isLight) {
            val foregroundColor = calculateForegroundColor(color, elevation)
            foregroundColor.compositeOver(color)
        } else {
            color
        }
    }
}

/**
 * @return the alpha-modified foreground color to overlay on top of the surface color to produce the
 *   resultant color. This color is the [contentColorFor] the [backgroundColor], with alpha applied
 *   depending on the value of [elevation].
 */
@ReadOnlyComposable
@Composable
private fun calculateForegroundColor(backgroundColor: Color, elevation: Dp): Color {
    val alpha = ((4.5f * ln(elevation.value + 1)) + 2f) / 100f
    val baseForegroundColor = contentColorFor(backgroundColor)
    return baseForegroundColor.copy(alpha = alpha)
}

/**
 * CompositionLocal containing the current absolute elevation provided by [Surface] components. This
 * absolute elevation is a sum of all the previous elevations. Absolute elevation is only used for
 * calculating elevation overlays in dark theme, and is *not* used for drawing the shadow in a
 * [Surface]. See [ElevationOverlay] for more information on elevation overlays.
 *
 * @sample androidx.compose.material.samples.AbsoluteElevationSample
 */
@Deprecated(
    message =
        "Compose Material 2 (androidx.compose.material) is deprecated and no longer recommended; " +
            "it has been superseded by Material 3. The Material 3 equivalent is " +
            "androidx.compose.material3.LocalAbsoluteTonalElevation. " +
            "See https://developer.android.com/develop/ui/compose/designsystems/material2-material3",
    replaceWith =
        ReplaceWith(
            expression = "LocalAbsoluteTonalElevation",
            imports = ["androidx.compose.material3.LocalAbsoluteTonalElevation"],
        ),
)
public val LocalAbsoluteElevation: ProvidableCompositionLocal<Dp> = compositionLocalOf { 0.dp }
