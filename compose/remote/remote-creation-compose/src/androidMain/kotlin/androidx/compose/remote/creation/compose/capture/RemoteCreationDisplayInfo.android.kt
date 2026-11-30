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
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

@get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public val RemoteCreationDisplayInfo.widthDp: Dp
    get() = (width / density).dp

@get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public val RemoteCreationDisplayInfo.heightDp: Dp
    get() = (height / density).dp

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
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
): RemoteCreationDisplayInfo {
    val resources = context.resources
    return RemoteCreationDisplayInfo(
        width = size.width.toInt(),
        height = size.height.toInt(),
        densityDpi = resources.displayMetrics.densityDpi,
        fontScale = resources.configuration.fontScale,
        isInspectionMode = isInspectionMode,
        densityBehavior = densityBehavior,
    )
}

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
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
