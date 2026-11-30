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

@file:JvmName("RemoteLinearGradientKt")
@file:JvmMultifileClass

package androidx.compose.remote.creation.compose.shaders

import androidx.annotation.RestrictTo
import androidx.compose.remote.creation.compose.capture.RemoteComposeCreationState
import androidx.compose.remote.creation.compose.layout.RemoteOffset
import androidx.compose.remote.creation.compose.layout.RemoteSize
import androidx.compose.remote.creation.compose.state.RemoteColor
import androidx.compose.remote.creation.compose.state.RemoteFloat
import androidx.compose.remote.creation.compose.state.RemoteStateScope
import androidx.compose.remote.creation.compose.state.RemoteTileMode
import androidx.compose.remote.creation.compose.state.rf
import androidx.compose.remote.creation.compose.util.fastMap
import androidx.compose.remote.document.RemotePaintWriter
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@Stable
public fun RemoteBrush.Companion.linearGradient(
    vararg colorStops: Pair<RemoteFloat, RemoteColor>,
    start: RemoteOffset? = null,
    end: RemoteOffset? = null,
    tileMode: RemoteTileMode = RemoteTileMode.Clamp,
): RemoteShaderBrush =
    RemoteLinearGradient(
        colors = List(colorStops.size) { i -> colorStops[i].second },
        stops = List(colorStops.size) { i -> colorStops[i].first },
        start = start,
        end = end,
        tileMode = tileMode,
    )

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@Stable
public fun RemoteBrush.Companion.linearGradient(
    colors: List<RemoteColor>,
    start: RemoteOffset? = null,
    end: RemoteOffset? = null,
    tileMode: RemoteTileMode = RemoteTileMode.Clamp,
): RemoteShaderBrush =
    RemoteLinearGradient(
        colors = colors,
        stops = null,
        start = start,
        end = end,
        tileMode = tileMode,
    )

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@Stable
public fun RemoteBrush.Companion.horizontalGradient(
    colors: List<RemoteColor>,
    startX: RemoteFloat? = null,
    endX: RemoteFloat? = null,
    tileMode: RemoteTileMode = RemoteTileMode.Clamp,
): RemoteShaderBrush =
    RemoteLinearGradient(
        colors = colors,
        stops = null,
        start = startX?.let { RemoteOffset(it, 0.0f.rf) },
        end = endX?.let { RemoteOffset(it, 0.0f.rf) },
        endVector = { size -> RemoteOffset(size.width, 0f.rf) },
        tileMode = tileMode,
    )

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@Stable
public fun RemoteBrush.Companion.horizontalGradient(
    vararg colorStops: Pair<RemoteFloat, RemoteColor>,
    startX: RemoteFloat? = null,
    endX: RemoteFloat? = null,
    tileMode: RemoteTileMode = RemoteTileMode.Clamp,
): RemoteShaderBrush =
    RemoteLinearGradient(
        colors = List(colorStops.size) { i -> colorStops[i].second },
        stops = List(colorStops.size) { i -> colorStops[i].first },
        start = startX?.let { RemoteOffset(startX, 0f.rf) },
        end = endX?.let { RemoteOffset(endX, 0f.rf) },
        endVector = { size -> RemoteOffset(size.width, 0f.rf) },
        tileMode = tileMode,
    )

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@Stable
@Suppress("PrimitiveInCollection")
public fun RemoteBrush.Companion.verticalGradient(
    colors: List<RemoteColor>,
    startY: RemoteFloat? = null,
    endY: RemoteFloat? = null,
    tileMode: RemoteTileMode = RemoteTileMode.Clamp,
): RemoteShaderBrush =
    RemoteLinearGradient(
        colors = colors,
        stops = null,
        start = startY?.let { RemoteOffset(0f.rf, it) },
        end = endY?.let { RemoteOffset(0f.rf, it) },
        endVector = { size -> RemoteOffset(0f.rf, size.height) },
        tileMode = tileMode,
    )

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@Stable
public fun RemoteBrush.Companion.verticalGradient(
    vararg colorStops: Pair<RemoteFloat, RemoteColor>,
    startY: RemoteFloat? = null,
    endY: RemoteFloat? = null,
    tileMode: RemoteTileMode = RemoteTileMode.Clamp,
): RemoteShaderBrush =
    RemoteLinearGradient(
        colors = List(colorStops.size) { i -> colorStops[i].second },
        stops = List(colorStops.size) { i -> colorStops[i].first },
        start = startY?.let { RemoteOffset(0.0f.rf, startY) },
        end = endY?.let { RemoteOffset(0.0f.rf, endY) },
        endVector = { size -> RemoteOffset(0f.rf, size.height) },
        tileMode = tileMode,
    )

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class RemoteLinearShader(
    @get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public val x0: RemoteFloat,
    @get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public val y0: RemoteFloat,
    @get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public val x1: RemoteFloat,
    @get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public val y1: RemoteFloat,
    @get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public val colors: List<RemoteColor>,
    @get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public val positions: List<RemoteFloat>?,
    @get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public val tileMode: RemoteTileMode,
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

        paintWriter.setLinearGradient(
            colorsArray,
            mask,
            stopsList,
            creationState.getMaybeVariableFloat(x0),
            creationState.getMaybeVariableFloat(y0),
            creationState.getMaybeVariableFloat(x1),
            creationState.getMaybeVariableFloat(y1),
            tileMode.value,
        )
    }
}

@Immutable
internal data class RemoteLinearGradient(
    private val colors: List<RemoteColor>,
    private val stops: List<RemoteFloat>? = null,
    private val start: RemoteOffset?,
    private val end: RemoteOffset?,
    private val endVector: (RemoteSize) -> RemoteOffset = { size ->
        RemoteOffset(size.width, size.height)
    },
    private val tileMode: RemoteTileMode = RemoteTileMode.Clamp,
) : RemoteShaderBrush() {

    override fun RemoteStateScope.createShader(size: RemoteSize): RemoteShader {
        val realStart = start ?: RemoteOffset(0.0f.rf, 0.0f.rf)
        val realEnd = end ?: endVector(size)

        return RemoteLinearShader(
            x0 = resolve(realStart.x, size.width),
            y0 = resolve(realStart.y, size.height),
            x1 = resolve(realEnd.x, size.width),
            y1 = resolve(realEnd.y, size.height),
            colors = colors,
            positions = stops,
            tileMode = tileMode,
        )
    }
}
