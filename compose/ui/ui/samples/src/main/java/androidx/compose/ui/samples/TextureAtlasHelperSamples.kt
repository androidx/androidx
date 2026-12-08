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

package androidx.compose.ui.samples

import androidx.annotation.Sampled
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.rememberTextureAtlas
import androidx.compose.ui.text.addText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp

@Sampled
@Composable
fun RememberTextureAtlasSample() {
    val textMeasurer = rememberTextMeasurer()
    val textureAtlas =
        rememberTextureAtlas(textMeasurer) {
            addText(textMeasurer, "🎉", size = DpSize(48.dp, 48.dp)) // spriteIndex = 0
            addText(textMeasurer, "✨", size = DpSize(48.dp, 48.dp)) // spriteIndex = 1
            addSprite(size = DpSize(48.dp, 48.dp)) { drawCircle(Color.Red) } // spriteIndex = 2
        }

    Canvas(Modifier.size(width = 144.dp, height = 48.dp)) {
        var offsetX = 0
        for (i in 0 until textureAtlas.spriteCount) {
            val spriteSize = textureAtlas.getSpriteSize(i)
            drawImage(
                image = textureAtlas.image,
                srcOffset = textureAtlas.getSpriteOffset(i),
                srcSize = spriteSize,
                dstOffset = IntOffset(x = offsetX, y = 0),
            )
            offsetX += spriteSize.width
        }
    }
}
