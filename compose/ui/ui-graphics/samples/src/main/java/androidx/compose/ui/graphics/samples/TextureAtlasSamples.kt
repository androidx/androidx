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

package androidx.compose.ui.graphics.samples

import androidx.annotation.Sampled
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.TextureAtlas
import androidx.compose.ui.graphics.buildTextureAtlas
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Sampled
@Composable
fun BuildTextureAtlasSample() {
    val iconBitmap = remember {
        ImageBitmap(48, 48).apply {
            Canvas(this).drawRect(0f, 0f, 48f, 48f, Paint().apply { color = Color.Blue })
        }
    }
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    val atlas by
        produceState<TextureAtlas?>(initialValue = null, iconBitmap, density, layoutDirection) {
            value =
                withContext(Dispatchers.Default) {
                    buildTextureAtlas(density, layoutDirection) {
                        // spriteIndex = 0
                        addImage(iconBitmap, size = DpSize(48.dp, 48.dp))
                        // spriteIndex = 1
                        addSprite(size = DpSize(48.dp, 48.dp)) { drawCircle(Color.Red) }
                    }
                }
        }

    Canvas(Modifier.size(width = 96.dp, height = 48.dp)) {
        atlas?.let {
            var offsetX = 0
            for (i in 0 until it.spriteCount) {
                val spriteSize = it.getSpriteSize(i)
                drawImage(
                    image = it.image,
                    srcOffset = it.getSpriteOffset(i),
                    srcSize = spriteSize,
                    dstOffset = IntOffset(x = offsetX, y = 0),
                )
                offsetX += spriteSize.width
            }
        }
    }
}
