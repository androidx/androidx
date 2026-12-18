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

package androidx.xr.runtime.interfaces

import androidx.annotation.RestrictTo

/**
 * Read-only snapshot of Jetpack XR runtime feature flags for lower-level runtime modules (such as
 * `:xr:runtime:runtime-openxr`) that cannot depend on `:xr:runtime:runtime`.
 *
 * `androidx.xr.runtime.XrFlags` is the single source of truth for all flag definitions, defaults,
 * and system property overrides; this snapshot holds the values published by
 * `androidx.xr.runtime.XrFlags.freezeAndPublish()`.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class XrFlags(
    public val isLegacyOpenXrEnabled: Boolean,
    public val isSpatialEntitiesEnabled: Boolean,
    public val isForceOpenXrEnabled: Boolean,
    public val isActivityBindingEnabled: Boolean,
) {
    public companion object {
        /**
         * Process-wide flag snapshot populated by `:xr:runtime:runtime` before initializing runtime
         * providers.
         *
         * Throws [UninitializedPropertyAccessException] if read before `:xr:runtime:runtime`
         * initializes it.
         */
        @Volatile public lateinit var instance: XrFlags
    }
}
