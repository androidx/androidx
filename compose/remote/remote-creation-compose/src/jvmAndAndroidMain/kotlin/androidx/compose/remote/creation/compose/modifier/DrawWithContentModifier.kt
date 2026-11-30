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

package androidx.compose.remote.creation.compose.modifier

import androidx.compose.remote.creation.compose.layout.RemoteContentDrawScope
import androidx.compose.remote.creation.compose.state.RemoteStateScope
import androidx.compose.remote.creation.modifiers.RecordingModifier
import androidx.compose.runtime.Stable

/**
 * Creates a [RemoteModifier] that allows drawing with the component's content.
 *
 * Call [RemoteContentDrawScope.drawContent] inside [onDraw] to draw the wrapped component's
 * content (otherwise the content is omitted). Drawing before [RemoteContentDrawScope.drawContent]
 * renders behind the content; drawing after renders in front of it.
 *
 * @sample androidx.compose.remote.creation.compose.samples.ModifierDrawWithContentSample
 * @param onDraw The drawing block that provides access to [RemoteContentDrawScope].
 * @return a [RemoteModifier] that draws using [onDraw]
 */
@Stable
public fun RemoteModifier.drawWithContent(
    onDraw: RemoteContentDrawScope.() -> Unit
): RemoteModifier = then(DrawWithContentModifier(onDraw))

internal open class DrawWithContentModifier(val onDraw: RemoteContentDrawScope.() -> Unit) :
    RemoteModifier.Element {
    override fun RemoteStateScope.toRecordingModifierElement(): RecordingModifier.Element {
        return androidx.compose.remote.creation.modifiers.DrawWithContentModifier()
    }
}
