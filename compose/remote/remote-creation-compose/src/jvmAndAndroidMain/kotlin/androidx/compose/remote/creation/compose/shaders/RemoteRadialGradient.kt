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

@file:JvmName("RemoteRadialGradientKt")

package androidx.compose.remote.creation.compose.shaders

import androidx.annotation.RestrictTo
import androidx.compose.remote.creation.compose.capture.RemoteComposeCreationState
import androidx.compose.remote.creation.compose.layout.RemoteOffset
import androidx.compose.remote.creation.compose.layout.RemoteSize
import androidx.compose.remote.creation.compose.state.RemoteColor
import androidx.compose.remote.creation.compose.state.RemoteFloat
import androidx.compose.remote.creation.compose.state.RemoteStateScope
import androidx.compose.remote.creation.compose.state.RemoteTileMode
import androidx.compose.remote.creation.compose.util.fastMap
import androidx.compose.remote.document.RemotePaintWriter
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@Stable
public fun RemoteBrush.Companion.radialGradient(
    vararg colorStops: Pair<RemoteFloat, RemoteColor>,
    center: RemoteOffset? = null,
    radius: RemoteFloat? = null,
    tileMode: RemoteTileMode = RemoteTileMode.Clamp,
): RemoteShaderBrush =
    RemoteRadialGradient(
        colors = List(colorStops.size) { i -> colorStops[i].second },
        stops = List(colorStops.size) { i -> colorStops[i].first },
        center = center,
        radius = radius,
        tileMode = tileMode,
    )

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@Stable
public fun RemoteBrush.Companion.radialGradient(
    colors: List<RemoteColor>,
    center: RemoteOffset? = null,
    radius: RemoteFloat? = null,
    tileMode: RemoteTileMode = RemoteTileMode.Clamp,
): RemoteShaderBrush =
    RemoteRadialGradient(
        colors = colors,
        stops = null,
        center = center,
        radius = radius,
        tileMode = tileMode,
    )

@Immutable
internal data class RemoteRadialGradient(
    private val colors: List<RemoteColor>,
    private val stops: List<RemoteFloat>? = null,
    private val center: RemoteOffset?,
    private val radius: RemoteFloat?,
    private val tileMode: RemoteTileMode = RemoteTileMode.Clamp,
) : RemoteShaderBrush() {

    override fun RemoteStateScope.createShader(size: RemoteSize): RemoteShader {
        val realCenter = center ?: size.center
        val realRadius = radius ?: (size.width.min(size.height) / 2f)

        val centerX = resolve(realCenter.x, size.width)
        val centerY = resolve(realCenter.y, size.height)
        val resolvedRadius = resolve(realRadius, size.minDimension / 2f)

        return RemoteRadialShader(
            centerX = centerX,
            centerY = centerY,
            radius = resolvedRadius,
            colors = colors,
            positions = stops,
            tileMode = tileMode,
        )
    }
}

internal class RemoteRadialShader(
    val centerX: RemoteFloat,
    val centerY: RemoteFloat,
    val radius: RemoteFloat,
    val colors: List<RemoteColor>,
    val positions: List<RemoteFloat>?,
    val tileMode: RemoteTileMode,
) : RemoteShader() {

    override fun apply(creationState: RemoteComposeCreationState, paintWriter: RemotePaintWriter) {
        var mask = 0
        val colorsArray =
            IntArray(colors.size) { i ->
                val color = colors[i]
                val constantValue = color.constantValueOrNull
                if (constantValue != null) {
                    constantValue
                } else {
                    mask = mask or (1 shl i)
                    creationState.getId(color)
                }
            }
        @Suppress("PrimitiveInCollection")
        val stopsList = positions?.fastMap { creationState.getMaybeVariableFloat(it) }

        paintWriter.setRadialGradient(
            colorsArray,
            mask,
            stopsList,
            creationState.getMaybeVariableFloat(centerX),
            creationState.getMaybeVariableFloat(centerY),
            creationState.getMaybeVariableFloat(radius),
            tileMode.value,
        )
    }
}
