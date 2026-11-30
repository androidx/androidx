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
import androidx.compose.remote.creation.compose.capture.RemoteDensityBehavior
import androidx.compose.remote.creation.compose.layout.RemoteLayoutDirection
import androidx.compose.remote.creation.compose.layout.RemotePaddingValues
import androidx.compose.remote.creation.compose.state.InternalRemoteStateScope
import androidx.compose.remote.creation.compose.state.RemoteDp
import androidx.compose.remote.creation.compose.state.RemoteFloat
import androidx.compose.remote.creation.compose.state.RemoteStateScope
import androidx.compose.remote.creation.compose.state.densityBehavior
import androidx.compose.remote.creation.compose.state.rdp
import androidx.compose.remote.creation.compose.state.rf
import androidx.compose.remote.creation.modifiers.PaddingModifier as CreationPaddingModifier
import androidx.compose.remote.creation.modifiers.RecordingModifier
import androidx.compose.runtime.Stable

internal data class PaddingModifier(
    @get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public val start: RemoteFloat? = null,
    @get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public val top: RemoteFloat? = null,
    @get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public val end: RemoteFloat? = null,
    @get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public val bottom: RemoteFloat? = null,
    internal val startDp: RemoteDp? = null,
    internal val topDp: RemoteDp? = null,
    internal val endDp: RemoteDp? = null,
    internal val bottomDp: RemoteDp? = null,
) : RemoteModifier.Element {

    public constructor(
        start: RemoteDp,
        top: RemoteDp,
        end: RemoteDp,
        bottom: RemoteDp,
    ) : this(startDp = start, topDp = top, endDp = end, bottomDp = bottom)

    init {
        require(
            (start == null || !start.hasConstantValue || start.constantValue >= 0f) and
                (top == null || !top.hasConstantValue || top.constantValue >= 0f) and
                (end == null || !end.hasConstantValue || end.constantValue >= 0f) and
                (bottom == null || !bottom.hasConstantValue || bottom.constantValue >= 0f)
        ) {
            "Padding must be non-negative"
        }
    }

    override fun RemoteStateScope.toRecordingModifierElement(): RecordingModifier.Element =
        with(this as InternalRemoteStateScope) {
            val resolvedLeft = resolveLeft(this)
            val resolvedTop = resolveTop(this)
            val resolvedRight = resolveRight(this)
            val resolvedBottom = resolveBottom(this)
            CreationPaddingModifier(
                resolvedLeft.floatId,
                resolvedTop.floatId,
                resolvedRight.floatId,
                resolvedBottom.floatId,
            )
        }
}

internal fun PaddingModifier.resolveStart(scope: RemoteStateScope): RemoteFloat =
    if (scope.densityBehavior == RemoteDensityBehavior.Dp) {
        startDp?.value ?: (start!! / scope.density.density)
    } else {
        startDp?.toPx(scope.density) ?: start!!
    }

internal fun PaddingModifier.resolveTop(scope: RemoteStateScope): RemoteFloat =
    if (scope.densityBehavior == RemoteDensityBehavior.Dp) {
        topDp?.value ?: (top!! / scope.density.density)
    } else {
        topDp?.toPx(scope.density) ?: top!!
    }

internal fun PaddingModifier.resolveEnd(scope: RemoteStateScope): RemoteFloat =
    if (scope.densityBehavior == RemoteDensityBehavior.Dp) {
        endDp?.value ?: (end!! / scope.density.density)
    } else {
        endDp?.toPx(scope.density) ?: end!!
    }

internal fun PaddingModifier.resolveBottom(scope: RemoteStateScope): RemoteFloat =
    if (scope.densityBehavior == RemoteDensityBehavior.Dp) {
        bottomDp?.value ?: (bottom!! / scope.density.density)
    } else {
        bottomDp?.toPx(scope.density) ?: bottom!!
    }

internal fun PaddingModifier.resolveLeft(scope: RemoteStateScope): RemoteFloat =
    if (scope.layoutDirection == RemoteLayoutDirection.Ltr) resolveStart(scope)
    else resolveEnd(scope)

internal fun PaddingModifier.resolveRight(scope: RemoteStateScope): RemoteFloat =
    if (scope.layoutDirection == RemoteLayoutDirection.Ltr) resolveEnd(scope)
    else resolveStart(scope)

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@Stable
public fun RemoteModifier.padding(
    start: RemoteFloat = 0f.rf,
    top: RemoteFloat = 0f.rf,
    end: RemoteFloat = 0f.rf,
    bottom: RemoteFloat = 0f.rf,
): RemoteModifier = then(PaddingModifier(start = start, top = top, end = end, bottom = bottom))

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@Stable
public fun RemoteModifier.padding(all: RemoteFloat): RemoteModifier = padding(all, all, all, all)

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@Stable
public fun RemoteModifier.padding(
    horizontal: RemoteFloat = 0f.rf,
    vertical: RemoteFloat = 0f.rf,
): RemoteModifier = padding(start = horizontal, top = vertical, end = horizontal, bottom = vertical)

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@Stable
public fun RemoteModifier.padding(paddingValues: RemotePaddingValues): RemoteModifier =
    padding(
        start = paddingValues.startPadding,
        top = paddingValues.topPadding,
        end = paddingValues.endPadding,
        bottom = paddingValues.bottomPadding,
    )

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@Stable
public fun RemoteModifier.padding(all: RemoteDp): RemoteModifier =
    padding(start = all, top = all, end = all, bottom = all)

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@Stable
public fun RemoteModifier.padding(
    start: RemoteDp = 0.rdp,
    top: RemoteDp = 0.rdp,
    end: RemoteDp = 0.rdp,
    bottom: RemoteDp = 0.rdp,
): RemoteModifier {
    return then(PaddingModifier(start = start, top = top, end = end, bottom = bottom))
}

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@Stable
public fun RemoteModifier.padding(
    horizontal: RemoteDp = 0.rdp,
    vertical: RemoteDp = 0.rdp,
): RemoteModifier = padding(start = horizontal, top = vertical, end = horizontal, bottom = vertical)
