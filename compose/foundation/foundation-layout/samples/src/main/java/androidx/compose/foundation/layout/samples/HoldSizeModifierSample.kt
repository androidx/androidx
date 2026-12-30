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

package androidx.compose.foundation.layout.samples

import androidx.annotation.Sampled
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.holdSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

@Sampled
@Composable
fun HoldSizeModifierSample() {
    var inBottomSlot by remember { mutableStateOf(false) }
    val playerBar = remember {
        movableContentOf {
            Box(
                Modifier.fillMaxWidth()
                    .height(56.dp)
                    .background(Color(0xff2a9d84), RoundedCornerShape(12.dp))
                    .padding(16.dp)
            ) {
                Text("Now Playing")
            }
        }
    }

    Column(Modifier.clickable { inBottomSlot = !inBottomSlot }.fillMaxSize().padding(16.dp)) {
        // Hold the top slot's 56.dp size when playerBar moves to the bottom slot so the middle
        // content's top edge does not jump.
        Box(Modifier.holdSize(enabled = inBottomSlot)) {
            if (!inBottomSlot) {
                playerBar()
            }
        }
        Box(
            Modifier.weight(1f)
                .fillMaxWidth()
                .background(Color(0xffffcc5c), RoundedCornerShape(12.dp))
        )
        Box(Modifier.holdSize(enabled = !inBottomSlot)) {
            if (inBottomSlot) {
                playerBar()
            }
        }
    }
}
