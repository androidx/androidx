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

@file:JvmName("HeightModifierKt")
@file:JvmMultifileClass

package androidx.compose.remote.creation.compose.modifier

import androidx.annotation.RestrictTo
import androidx.compose.remote.core.operations.layout.modifiers.DimensionModifierOperation.Type
import androidx.compose.remote.creation.compose.layout.RemoteIntrinsicSize
import androidx.compose.remote.creation.compose.state.InternalRemoteStateScope
import androidx.compose.remote.creation.compose.state.RemoteDp
import androidx.compose.remote.creation.compose.state.RemoteFloat
import androidx.compose.remote.creation.compose.state.RemoteStateScope
import androidx.compose.remote.creation.compose.state.rf
import androidx.compose.remote.creation.modifiers.HeightModifier as RecordingHeightModifier
import androidx.compose.remote.creation.modifiers.RecordingModifier
import androidx.compose.runtime.Stable

internal data class HeightModifier(val type: Type, val value: RemoteFloat) :
    RemoteModifier.Element {
    internal constructor(typeInt: Int, value: RemoteFloat) : this(Type.fromInt(typeInt), value)

    override fun RemoteStateScope.toRecordingModifierElement(): RecordingModifier.Element =
        with(this as InternalRemoteStateScope) { RecordingHeightModifier(type, value.floatId) }

    override fun toString(): String = "HeightModifier(type=$type, value=$value)"
}

/**
 * Sets the height of the content using [RemoteDp].
 *
 * @param height The height to apply in [RemoteDp].
 * @return a [RemoteModifier] that sets the height to `height`
 */
@Stable
public fun RemoteModifier.height(height: RemoteDp): RemoteModifier =
    then(HeightModifier(Type.EXACT_DP, height.value))

/**
 * Sets the height of the content using [RemoteFloat].
 *
 * @param height The height to apply in pixels (not scaled by density; use the [RemoteDp] overload
 *   for density-independent sizing).
 * @return a [RemoteModifier] that sets the height to `height`
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@Stable
public fun RemoteModifier.height(height: RemoteFloat): RemoteModifier =
    then(HeightModifier(Type.EXACT, height))

/**
 * Fills the maximum available height.
 *
 * @param fraction The fraction of the maximum height to use, between `0f` and `1f`. Defaults to
 *   `1f`.
 * @return a [RemoteModifier] that fills [fraction] of the maximum available height
 */
@Stable
public fun RemoteModifier.fillMaxHeight(fraction: RemoteFloat = 1f.rf): RemoteModifier =
    then(HeightModifier(Type.FILL, fraction))

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public fun RemoteModifier.fillMaxHeight(fraction: Float): RemoteModifier =
    then(HeightModifier(Type.FILL, RemoteFloat(fraction)))

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public fun RemoteModifier.fillParentMaxHeight(fraction: Float): RemoteModifier =
    then(HeightModifier(Type.FILL_PARENT_MAX_HEIGHT, RemoteFloat(fraction)))

/**
 * Fills the parent's maximum available height.
 *
 * @param fraction The fraction of the parent's maximum height to use.
 * @return a [RemoteModifier] that fills [fraction] of the parent's maximum height
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@Stable
public fun RemoteModifier.fillParentMaxHeight(fraction: RemoteFloat = 1f.rf): RemoteModifier =
    then(HeightModifier(Type.FILL_PARENT_MAX_HEIGHT, fraction))

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public fun RemoteModifier.height(height: Int): RemoteModifier =
    then(HeightModifier(Type.EXACT, height.rf))

/**
 * Sets the height of the content to be its intrinsic size.
 *
 * @param intrinsicSize The intrinsic size to apply.
 * @return a [RemoteModifier] that sets the height to [intrinsicSize]
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public fun RemoteModifier.height(intrinsicSize: RemoteIntrinsicSize): RemoteModifier =
    then(HeightModifier(intrinsicSize.value, 0f.rf))
