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

package androidx.compose.remote.creation.compose.state

import androidx.compose.remote.core.RemoteContext

/** Provides access to host display and window context variables evaluated by the host player. */
public object RemoteConfiguration {
    private val densityCacheKey: RemoteStateCacheKey =
        RemoteOperationCacheKey.create(ConfigurationOperationKey.Density)

    /**
     * The logical screen density scaling factor as a [RemoteFloat], matching the active
     * [androidx.compose.remote.creation.compose.capture.RemoteDensity.density] when written or
     * evaluated.
     */
    public val density: RemoteFloat
        get() =
            RemoteFloat(constantValueOrNull = null, cacheKey = densityCacheKey) { creationState ->
                val remoteDensity = creationState.remoteDensity.density
                if (remoteDensity.cacheKey == densityCacheKey) {
                    floatArrayOf(RemoteContext.FLOAT_DENSITY)
                } else {
                    remoteDensity.arrayForCreationState(creationState)
                }
            }

    /** The default system font size of the host in pixels as a [RemoteFloat]. */
    public val fontSizePx: RemoteFloat
        get() = RemoteFloat(RemoteContext.FLOAT_FONT_SIZE)

    /** The default system font size of the host as a [RemoteDp], using the host [density]. */
    public val fontSize: RemoteDp
        get() = RemoteDp(fontSizePx / density)

    /** The width of the host window in pixels as a [RemoteFloat]. */
    public val windowWidthPx: RemoteFloat
        get() = RemoteFloat(RemoteContext.FLOAT_WINDOW_WIDTH)

    /** The width of the host window as a [RemoteDp], using the host [density]. */
    public val windowWidth: RemoteDp
        get() = RemoteDp(windowWidthPx / density)

    /** The height of the host window in pixels as a [RemoteFloat]. */
    public val windowHeightPx: RemoteFloat
        get() = RemoteFloat(RemoteContext.FLOAT_WINDOW_HEIGHT)

    /** The height of the host window as a [RemoteDp], using the host [density]. */
    public val windowHeight: RemoteDp
        get() = RemoteDp(windowHeightPx / density)
}

private enum class ConfigurationOperationKey : RemoteOperation {
    Density;

    override fun toDebugString(args: List<RemoteStateCacheKey>): String =
        when (this) {
            Density -> "context:density"
        }

    override fun reconstruct(args: List<RemoteValue<*>>): RemoteValue<*> =
        when (this) {
            Density -> RemoteConfiguration.density
        }

    override val resultKind: RemoteValueKind
        get() = RemoteValueKind.FLOAT
}
