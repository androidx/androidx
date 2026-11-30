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

package androidx.compose.remote.creation.compose.samples

import androidx.annotation.DrawableRes
import androidx.annotation.Sampled
import androidx.compose.remote.creation.compose.capture.RemoteImageVector
import androidx.compose.remote.creation.compose.capture.path
import androidx.compose.remote.creation.compose.capture.vectorResource
import androidx.compose.remote.creation.compose.layout.RemoteAlignment
import androidx.compose.remote.creation.compose.layout.RemoteAllStatesLayout
import androidx.compose.remote.creation.compose.layout.RemoteBox
import androidx.compose.remote.creation.compose.layout.RemoteContentScale
import androidx.compose.remote.creation.compose.layout.RemoteText
import androidx.compose.remote.creation.compose.modifier.RemoteModifier
import androidx.compose.remote.creation.compose.modifier.RemoteRole
import androidx.compose.remote.creation.compose.modifier.RemoteVisibility
import androidx.compose.remote.creation.compose.modifier.background
import androidx.compose.remote.creation.compose.modifier.clip
import androidx.compose.remote.creation.compose.modifier.contentDescription
import androidx.compose.remote.creation.compose.modifier.role
import androidx.compose.remote.creation.compose.modifier.semantics
import androidx.compose.remote.creation.compose.modifier.sharedElement
import androidx.compose.remote.creation.compose.modifier.size
import androidx.compose.remote.creation.compose.modifier.visibility
import androidx.compose.remote.creation.compose.painter.RemoteColorPainter
import androidx.compose.remote.creation.compose.painter.RemoteImageBitmapPainter
import androidx.compose.remote.creation.compose.shaders.RemoteBrush
import androidx.compose.remote.creation.compose.shaders.image
import androidx.compose.remote.creation.compose.shaders.solidColor
import androidx.compose.remote.creation.compose.shapes.RemoteRoundedCornerShape
import androidx.compose.remote.creation.compose.state.RemoteColor
import androidx.compose.remote.creation.compose.state.RemoteImageBitmap
import androidx.compose.remote.creation.compose.state.rc
import androidx.compose.remote.creation.compose.state.rdp
import androidx.compose.remote.creation.compose.state.rememberNamedRemoteEnum
import androidx.compose.remote.creation.compose.state.rememberNamedRemoteInt
import androidx.compose.remote.creation.compose.state.rf
import androidx.compose.remote.creation.compose.state.rs
import androidx.compose.remote.creation.compose.vector.RemoteVectorPainter
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

@Sampled
@Composable
fun RemoteImageBrushSample(bitmap: RemoteImageBitmap) {
    val brush = RemoteBrush.image(image = bitmap, contentScale = RemoteContentScale.Crop)
    RemoteBox(modifier = RemoteModifier.size(120.rdp).background(brush)) {}
}

@Sampled
@Composable
fun RemoteRoundedCornerShapeSample() {
    RemoteBox(
        modifier =
            RemoteModifier.size(100.rdp)
                .clip(RemoteRoundedCornerShape(topStart = 16.rdp, bottomEnd = 16.rdp))
                .background(Color(0xFF1E88E5).rc)
    ) {}
}

@Sampled
@Composable
fun RemoteColorPainterSample() {
    val painter = RemoteColorPainter(Color(0xFF1E88E5).rc)
    RemoteBox(modifier = RemoteModifier.size(80.rdp).background(painter)) {}
}

@Sampled
@Composable
fun RemoteImageBitmapPainterSample(bitmap: RemoteImageBitmap) {
    val painter = RemoteImageBitmapPainter(bitmap)
    RemoteBox(modifier = RemoteModifier.size(80.rdp).background(painter)) {}
}

@Sampled
@Composable
fun RemoteImageVectorSample() {
    val vector =
        RemoteImageVector.Builder(
                defaultWidth = 24.rdp,
                defaultHeight = 24.rdp,
                viewportWidth = 24f.rf,
                viewportHeight = 24f.rf,
            )
            .path(fill = RemoteBrush.solidColor(RemoteColor.White)) {
                moveTo(12f.rf, 2f.rf)
                lineTo(22f.rf, 22f.rf)
                lineTo(2f.rf, 22f.rf)
                close()
            }
            .build()
    RemoteBox(modifier = RemoteModifier.size(24.rdp).background(RemoteVectorPainter(vector))) {}
}

@Sampled
@Composable
fun RemoteImageVectorResourceSample(@DrawableRes iconResId: Int) {
    val vector = RemoteImageVector.vectorResource(iconResId)
    RemoteBox(
        modifier =
            RemoteModifier.size(24.rdp)
                .background(RemoteVectorPainter(vector, tintColor = Color.White.rc))
    ) {}
}

@Sampled
@Composable
fun SharedElementSample() {
    val currentState = rememberNamedRemoteInt("state", 0)
    RemoteAllStatesLayout(currentState = currentState, stateCount = 2) { index ->
        val boxSize = if (index == 0) 48.rdp else 96.rdp
        RemoteBox(
            modifier = RemoteModifier.size(boxSize).sharedElement(key = 1).background(Color.Blue.rc)
        ) {}
    }
}

@Sampled
@Composable
fun VisibilityModifierSample() {
    val badgeVisibility = rememberNamedRemoteEnum("badgeVisibility", RemoteVisibility.Visible)
    RemoteBox(
        modifier = RemoteModifier.visibility(badgeVisibility).size(24.rdp).background(Color.Red.rc)
    ) {}
}

@Sampled
@Composable
fun RemoteRoleSample() {
    RemoteBox(
        modifier =
            RemoteModifier.semantics {
                role = RemoteRole.Button
                contentDescription = "Play".rs
            },
        contentAlignment = RemoteAlignment.Center,
    ) {
        RemoteText(text = "Play".rs)
    }
}
