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

@file:OptIn(ExperimentalFoundationStyleApi::class)

package androidx.compose.remote.integration.demos.style.standardvsremote

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.style.ExperimentalFoundationStyleApi
import androidx.compose.foundation.style.state
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal val coloredBoxStyle = DemoStyle {
    size(width = 120.dp, height = 48.dp)
    background(Color(0xFF1E88E5))
}

private val buttonTextStyle =
    TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Medium, color = Color.White)

internal val demoButtonStyle = DemoStyle {
    size(width = 120.dp, height = 36.dp)
    shape(RoundedCornerShape(18.dp))
    clip()
    background(Color(0xFF1976D2))
    contentPadding(horizontal = 14.dp, vertical = 8.dp)
    textStyle(buttonTextStyle)
    state(demoDisabledKey) {
        background(Color(0xFFE0E0E0))
        textStyle(buttonTextStyle.copy(color = Color(0xFF9E9E9E)))
        alpha(0.5f)
    }
}
