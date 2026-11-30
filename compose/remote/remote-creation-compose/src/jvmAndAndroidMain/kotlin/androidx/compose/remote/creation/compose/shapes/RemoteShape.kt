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

package androidx.compose.remote.creation.compose.shapes

import androidx.compose.remote.creation.compose.capture.RemoteDensity
import androidx.compose.remote.creation.compose.layout.RemoteLayoutDirection
import androidx.compose.remote.creation.compose.layout.RemoteSize
import androidx.compose.runtime.Stable

/** Defines a generic remote shape. */
@Stable
public fun interface RemoteShape {
    /**
     * Creates [RemoteOutline] of this shape for the given [size].
     *
     * @param size The [RemoteSize] of the shape boundary, in pixels.
     * @param layoutDirection The current [RemoteLayoutDirection].
     * @param density The [RemoteDensity] to apply to the shape.
     * @return [RemoteOutline] of this shape for the given [size].
     */
    public fun createOutline(
        size: RemoteSize,
        layoutDirection: RemoteLayoutDirection,
        density: RemoteDensity,
    ): RemoteOutline
}
