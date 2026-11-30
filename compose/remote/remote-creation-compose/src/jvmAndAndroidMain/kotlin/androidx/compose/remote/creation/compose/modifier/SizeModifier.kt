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

package androidx.compose.remote.creation.compose.modifier

import androidx.annotation.RestrictTo
import androidx.compose.remote.core.operations.layout.modifiers.DimensionModifierOperation.Type
import androidx.compose.remote.creation.compose.state.RemoteDp
import androidx.compose.remote.creation.compose.state.RemoteFloat
import androidx.compose.remote.creation.compose.state.rf
import androidx.compose.runtime.Stable

/**
 * Sets the width and height of the content.
 *
 * @param width The width to apply in [RemoteDp].
 * @param height The height to apply in [RemoteDp].
 * @return a [RemoteModifier] that sets the size to `width` by `height`
 */
@Stable
public fun RemoteModifier.size(width: RemoteDp, height: RemoteDp): RemoteModifier =
    width(width).height(height)

/**
 * Sets both the width and height of the content to `size`.
 *
 * @param size The width and height to apply in [RemoteDp].
 * @return a [RemoteModifier] that sets both width and height to `size`
 */
@Stable public fun RemoteModifier.size(size: RemoteDp): RemoteModifier = width(size).height(size)

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public fun RemoteModifier.fillMaxSize(fraction: Float): RemoteModifier =
    fillMaxWidth(fraction).fillMaxHeight(fraction)

/**
 * Fills the parent's maximum available width and height.
 *
 * @param fraction The fraction of the parent's maximum size to use.
 * @return a [RemoteModifier] that fills [fraction] of the parent's maximum size
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public fun RemoteModifier.fillParentMaxSize(fraction: Float): RemoteModifier =
    fillParentMaxWidth(fraction).fillParentMaxHeight(fraction)

/**
 * Fills the maximum available width and height.
 *
 * @param fraction The fraction of the maximum available size to use, between `0f` and `1f`.
 *   Defaults to `1f`.
 * @return a [RemoteModifier] that fills [fraction] of the maximum available size
 */
@Stable
public fun RemoteModifier.fillMaxSize(fraction: RemoteFloat = 1f.rf): RemoteModifier =
    fillMaxWidth(fraction).fillMaxHeight(fraction)

/**
 * Wraps the content width to its intrinsic dimensions.
 *
 * @return a [RemoteModifier] that wraps the content width
 */
@Stable
public fun RemoteModifier.wrapContentWidth(): RemoteModifier =
    then(WidthModifier(Type.WRAP, RemoteFloat(1f)))

/**
 * Wraps the content height to its intrinsic dimensions.
 *
 * @return a [RemoteModifier] that wraps the content height
 */
@Stable
public fun RemoteModifier.wrapContentHeight(): RemoteModifier =
    then(HeightModifier(Type.WRAP, RemoteFloat(1f)))

/**
 * Wraps the content size to its intrinsic dimensions.
 *
 * @return a [RemoteModifier] that wraps the content size
 */
@Stable
public fun RemoteModifier.wrapContentSize(): RemoteModifier = wrapContentWidth().wrapContentHeight()
