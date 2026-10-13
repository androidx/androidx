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

package androidx.compose.ui.graphics

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection

/**
 * Builds and remembers a [TextureAtlas].
 *
 * Runs [block] and draws all added sprites during composition, so call [buildTextureAtlas] off the
 * main thread for large atlases.
 *
 * Rebuilds when [LocalDensity] or [LocalLayoutDirection] changes, not when values captured in
 * [block] change. Pass captured values (such as a sprite size or a
 * [TextMeasurer][androidx.compose.ui.text.TextMeasurer] used with
 * [addText][androidx.compose.ui.text.addText]) to a keyed overload to rebuild when they change.
 *
 * @sample androidx.compose.ui.samples.RememberTextureAtlasSample
 * @param block adds sprites to the atlas
 * @return the remembered [TextureAtlas]
 * @throws IllegalArgumentException if [block] adds no sprites, any sprite size does not have finite
 *   positive width and height, or packed atlas dimensions exceed `4096x4096` pixels
 */
@Composable
public fun rememberTextureAtlas(block: TextureAtlasScope.() -> Unit): TextureAtlas {
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    return remember(density, layoutDirection) {
        buildTextureAtlas(density = density, layoutDirection = layoutDirection, block = block)
    }
}

/**
 * Builds and remembers a [TextureAtlas], rebuilding when [key1] changes.
 *
 * Runs [block] and draws all added sprites during composition, so call [buildTextureAtlas] off the
 * main thread for large atlases.
 *
 * Rebuilds when [key1], [LocalDensity], or [LocalLayoutDirection] changes, not when other values
 * captured in [block] change. Pass captured values (such as a sprite size or a
 * [TextMeasurer][androidx.compose.ui.text.TextMeasurer] used with
 * [addText][androidx.compose.ui.text.addText]) as [key1] to rebuild when they change.
 *
 * @sample androidx.compose.ui.samples.RememberTextureAtlasSample
 * @param key1 value that triggers a rebuild when it changes
 * @param block adds sprites to the atlas
 * @return the remembered [TextureAtlas]
 * @throws IllegalArgumentException if [block] adds no sprites, any sprite size does not have finite
 *   positive width and height, or packed atlas dimensions exceed `4096x4096` pixels
 */
@Composable
public fun rememberTextureAtlas(key1: Any?, block: TextureAtlasScope.() -> Unit): TextureAtlas {
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    return remember(density, layoutDirection, key1) {
        buildTextureAtlas(density = density, layoutDirection = layoutDirection, block = block)
    }
}

/**
 * Builds and remembers a [TextureAtlas], rebuilding when any of [keys] changes.
 *
 * Runs [block] and draws all added sprites during composition, so call [buildTextureAtlas] off the
 * main thread for large atlases.
 *
 * Rebuilds when any of [keys], [LocalDensity], or [LocalLayoutDirection] changes, not when other
 * values captured in [block] change. Pass captured values (such as a sprite size or a
 * [TextMeasurer][androidx.compose.ui.text.TextMeasurer] used with
 * [addText][androidx.compose.ui.text.addText]) in [keys] to rebuild when they change.
 *
 * @sample androidx.compose.ui.samples.RememberTextureAtlasSample
 * @param keys values that trigger a rebuild when any of them changes
 * @param block adds sprites to the atlas
 * @return the remembered [TextureAtlas]
 * @throws IllegalArgumentException if [block] adds no sprites, any sprite size does not have finite
 *   positive width and height, or packed atlas dimensions exceed `4096x4096` pixels
 */
@Composable
public fun rememberTextureAtlas(
    vararg keys: Any?,
    block: TextureAtlasScope.() -> Unit,
): TextureAtlas {
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    return remember(density, layoutDirection, *keys) {
        buildTextureAtlas(density = density, layoutDirection = layoutDirection, block = block)
    }
}
