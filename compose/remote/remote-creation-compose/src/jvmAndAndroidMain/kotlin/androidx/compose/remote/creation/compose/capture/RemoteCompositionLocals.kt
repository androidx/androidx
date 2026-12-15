/*
 * Copyright 2026 The Android Open Source Project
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

package androidx.compose.remote.creation.compose.capture

import androidx.annotation.RestrictTo
import androidx.compose.remote.creation.compose.layout.RemoteLayoutDirection
import androidx.compose.remote.creation.compose.state.RemoteBoolean
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.staticCompositionLocalOf

/** Composition local for [RemoteDensity]. */
@get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public val LocalRemoteDensity: ProvidableCompositionLocal<RemoteDensity> =
    staticCompositionLocalOf {
        RemoteDensity.Host
    }

/**
 * The [ProvidableCompositionLocal] providing the [RemoteLayoutDirection] for remote composables,
 * defaulting to [RemoteLayoutDirection.Ltr].
 *
 * Document capture provides the root layout direction; subtrees can override it with
 * [androidx.compose.runtime.CompositionLocalProvider].
 */
public val LocalRemoteLayoutDirection: ProvidableCompositionLocal<RemoteLayoutDirection> =
    staticCompositionLocalOf {
        RemoteLayoutDirection.Ltr
    }

/** Composition local for font weight adjustment (e.g. system bold text setting). */
internal val LocalFontWeightAdjustment: ProvidableCompositionLocal<Int> = staticCompositionLocalOf {
    0
}

/**
 * Constant creation-time display metrics used as a fallback when a wire field requires constant
 * pixels under a dynamic [LocalRemoteDensity].
 */
internal val LocalFallbackDensity: ProvidableCompositionLocal<RemoteDensity> =
    staticCompositionLocalOf {
        error("LocalFallbackDensity not provided")
    }

/** Composition local for 24-hour time format setting. */
@get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public val LocalIs24HourFormat: ProvidableCompositionLocal<RemoteBoolean> =
    staticCompositionLocalOf {
        RemoteBoolean(false)
    }
