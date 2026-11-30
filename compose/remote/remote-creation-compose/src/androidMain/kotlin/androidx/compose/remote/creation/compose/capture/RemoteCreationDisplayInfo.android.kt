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

@file:JvmName("RemoteCreationDisplayInfoKt")
@file:JvmMultifileClass

package androidx.compose.remote.creation.compose.capture

import android.content.Context
import androidx.annotation.FloatRange
import androidx.annotation.IntRange
import androidx.annotation.RestrictTo
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp

/** The width of the display in [Dp] units. */
@Stable
public val RemoteCreationDisplayInfo.widthDp: Dp
    get() = (width / density).dp

/** The height of the display in [Dp] units. */
@Stable
public val RemoteCreationDisplayInfo.heightDp: Dp
    get() = (height / density).dp

/**
 * Creates and remembers a [RemoteCreationDisplayInfo] instance from display metrics.
 *
 * This function is used to capture the essential display properties required for remote rendering.
 * By default, it uses the system's current display metrics.
 *
 * @param width The width of the display in pixels. Defaults to the system display width.
 * @param height The height of the display in pixels. Defaults to the system display height.
 * @param densityDpi The logical densityDpi of the display. Defaults to the system display density.
 * @param fontScale The user preference for the scaling factor for fonts, relative to the base
 *   density scaling. Defaults to `LocalConfiguration.current.fontScale`.
 * @param isInspectionMode Whether the capture is happening in inspection mode (e.g. for a preview).
 *   Defaults to `LocalInspectionMode.current`.
 * @param densityBehavior The [RemoteDensityBehavior] to use. Defaults to
 *   [RemoteDensityBehavior.Legacy].
 * @return A [RemoteCreationDisplayInfo] object containing the specified display metrics.
 */
@Composable
public fun rememberRemoteCreationDisplayInfo(
    @IntRange(from = 1) width: Int = LocalResources.current.displayMetrics.widthPixels,
    @IntRange(from = 1) height: Int = LocalResources.current.displayMetrics.heightPixels,
    @IntRange(from = 1) densityDpi: Int = LocalConfiguration.current.densityDpi,
    @FloatRange(from = 0.0, fromInclusive = false)
    fontScale: Float = LocalConfiguration.current.fontScale,
    isInspectionMode: Boolean = LocalInspectionMode.current,
    densityBehavior: RemoteDensityBehavior = RemoteDensityBehavior.Legacy,
): RemoteCreationDisplayInfo {
    return remember(width, height, densityDpi, fontScale, isInspectionMode, densityBehavior) {
        RemoteCreationDisplayInfo(
            width = width,
            height = height,
            densityDpi = densityDpi,
            densityBehavior = densityBehavior,
            fontScale = fontScale,
            isInspectionMode = isInspectionMode,
        )
    }
}

/**
 * Creates a [RemoteCreationDisplayInfo] instance from the provided [Context].
 *
 * This function extracts the display metrics (width, height, density, and `fontScale` from
 * `context.resources.configuration.fontScale`) from the [Context]'s resources.
 *
 * Example of creating display info with custom dimensions for document capture:
 *
 * @sample androidx.compose.remote.creation.compose.samples.CaptureSingleRemoteDocumentSample
 * @param context The [Context] used to access display metrics.
 * @param size The [IntSize] of the display in pixels. Defaults to the display metrics from
 *   [context].
 * @param isInspectionMode Whether the capture is happening in inspection mode (e.g. for a preview).
 *   Defaults to `false`.
 * @param densityBehavior The [RemoteDensityBehavior] to use. Defaults to
 *   [RemoteDensityBehavior.Legacy].
 * @return A [RemoteCreationDisplayInfo] object containing the display metrics from the context.
 */
public fun RemoteCreationDisplayInfo(
    context: Context,
    size: IntSize =
        IntSize(
            width = context.resources.displayMetrics.widthPixels,
            height = context.resources.displayMetrics.heightPixels,
        ),
    isInspectionMode: Boolean = false,
    densityBehavior: RemoteDensityBehavior = RemoteDensityBehavior.Legacy,
): RemoteCreationDisplayInfo {
    val resources = context.resources
    return RemoteCreationDisplayInfo(
        width = size.width,
        height = size.height,
        densityDpi = resources.displayMetrics.densityDpi,
        fontScale = resources.configuration.fontScale,
        isInspectionMode = isInspectionMode,
        densityBehavior = densityBehavior,
    )
}

/**
 * Alias for [RemoteCreationDisplayInfo].
 *
 * @param context The [Context] used to access display metrics.
 * @param size The size of the display in pixels. Defaults to the display metrics from [context].
 * @param isInspectionMode Whether the capture is happening in inspection mode (e.g. for a preview).
 *   Defaults to `false`.
 * @param densityBehavior The [RemoteDensityBehavior] to use. Defaults to
 *   [RemoteDensityBehavior.Legacy].
 * @return A [RemoteCreationDisplayInfo] object containing the display metrics from the context.
 */
// TODO: Deprecate once internal callers are migrated to RemoteCreationDisplayInfo.
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public fun createRemoteCreationDisplayInfo(
    context: Context,
    size: Size =
        Size(
            width = context.resources.displayMetrics.widthPixels.toFloat(),
            height = context.resources.displayMetrics.heightPixels.toFloat(),
        ),
    isInspectionMode: Boolean = false,
    densityBehavior: RemoteDensityBehavior = RemoteDensityBehavior.Legacy,
): RemoteCreationDisplayInfo =
    RemoteCreationDisplayInfo(
        context = context,
        size = IntSize(size.width.toInt(), size.height.toInt()),
        isInspectionMode = isInspectionMode,
        densityBehavior = densityBehavior,
    )

/**
 * Deprecated alias for [createRemoteCreationDisplayInfo].
 *
 * @param context The [Context] used to access display metrics.
 * @param size The size of the display in pixels. Defaults to the display metrics from [context].
 * @param isInspectionMode Whether the capture is happening in inspection mode (e.g. for a preview).
 *   Defaults to `false`.
 * @param densityBehavior The [RemoteDensityBehavior] to use. Defaults to
 *   [RemoteDensityBehavior.Legacy].
 * @return A [RemoteCreationDisplayInfo] object containing the display metrics from the context.
 */
@Deprecated(
    message = "Use createRemoteCreationDisplayInfo instead",
    replaceWith =
        ReplaceWith(
            "createRemoteCreationDisplayInfo(context, size, isInspectionMode, densityBehavior)"
        ),
)
public fun createCreationDisplayInfo(
    context: Context,
    size: Size =
        Size(
            width = context.resources.displayMetrics.widthPixels.toFloat(),
            height = context.resources.displayMetrics.heightPixels.toFloat(),
        ),
    isInspectionMode: Boolean = false,
    densityBehavior: RemoteDensityBehavior = RemoteDensityBehavior.Legacy,
): RemoteCreationDisplayInfo =
    createRemoteCreationDisplayInfo(
        context = context,
        size = size,
        isInspectionMode = isInspectionMode,
        densityBehavior = densityBehavior,
    )
