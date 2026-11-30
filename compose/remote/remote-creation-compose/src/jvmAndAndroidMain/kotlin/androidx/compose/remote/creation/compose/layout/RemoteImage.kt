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
@file:JvmName("RemoteImageKt")

package androidx.compose.remote.creation.compose.layout

import androidx.compose.remote.creation.compose.capture.RemoteComposeCreationState
import androidx.compose.remote.creation.compose.modifier.RemoteModifier
import androidx.compose.remote.creation.compose.modifier.prepareModifiers
import androidx.compose.remote.creation.compose.state.RemoteFloat
import androidx.compose.remote.creation.compose.state.RemoteImageBitmap
import androidx.compose.remote.creation.compose.state.RemoteString
import androidx.compose.remote.creation.compose.state.rf
import androidx.compose.remote.document.RemoteBitmapId
import androidx.compose.runtime.Composable

internal class RemoteImageNode : RemoteComposeNode() {
    var image: Any? = null
    var remoteBitmap: RemoteImageBitmap? = null
    var contentScale: RemoteContentScale = RemoteContentScale.Fit
    var alpha: RemoteFloat = RemoteFloat(1f)
    var contentDescription: RemoteString? = null

    override fun render(creationState: RemoteComposeCreationState, remoteCanvas: RemoteCanvas) {
        val bitmapId =
            remoteBitmap?.let { creationState.getId(it) }
                ?: image?.let { creationState.document.addBitmap(it).id }
                ?: 0
        val scope = overriddenScope(remoteCanvas)
        val writeModifiers = scope.prepareModifiers(modifier)
        val alphaValue = creationState.getMaybeVariableFloat(alpha)
        creationState.document.imageComponent(
            RemoteBitmapId(bitmapId),
            contentScale.value,
            alphaValue,
            componentId = writeModifiers.componentId,
        ) {
            writeModifiers(creationState.document)
        }
    }
}

/**
 * Creates an image component that lays out and draws a given [RemoteImageBitmap].
 *
 * Example of displaying a cropped [RemoteImageBitmap]:
 *
 * @sample androidx.compose.remote.creation.compose.samples.RemoteImageSample
 *
 * Example of fitting a [RemoteImageBitmap] inside fixed bounds:
 *
 * @sample androidx.compose.remote.creation.compose.samples.RemoteImageFitSample
 * @param bitmap [RemoteImageBitmap] to be drawn
 * @param contentDescription text used by accessibility services to describe what this image
 *   represents. Set to `null` only for decorative images that do not convey meaningful information
 *   to accessibility services.
 * @param modifier [RemoteModifier] to be applied to this layout node. Defaults to [RemoteModifier].
 * @param contentScale The [RemoteContentScale] rule to apply to scale the image when its size does
 *   not match layout size. Defaults to [RemoteContentScale.Fit].
 * @param alpha Opacity to be applied to [bitmap] when rendered, in the range `0.0f` (fully
 *   transparent) to `1.0f` (fully opaque). Defaults to `1.0f`.
 */
@Composable
@RemoteComposable
public fun RemoteImage(
    bitmap: RemoteImageBitmap,
    contentDescription: RemoteString?,
    modifier: RemoteModifier = RemoteModifier,
    contentScale: RemoteContentScale = RemoteContentScale.Fit,
    alpha: RemoteFloat = 1f.rf,
) {
    RemoteComposeNode(
        factory = ::RemoteImageNode,
        update = {
            set(modifier) { nodeModifier -> this.modifier = nodeModifier }
            set(bitmap) { this.remoteBitmap = it }
            set(contentScale) { this.contentScale = it }
            set(alpha) { this.alpha = it }
            set(contentDescription) { this.contentDescription = it }
        },
    )
}
