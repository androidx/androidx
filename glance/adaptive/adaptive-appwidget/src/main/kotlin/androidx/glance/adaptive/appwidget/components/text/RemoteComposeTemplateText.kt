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

package androidx.glance.adaptive.appwidget.components.text

import androidx.compose.remote.creation.compose.layout.RemoteComposable
import androidx.compose.remote.creation.compose.modifier.RemoteModifier
import androidx.compose.remote.creation.compose.modifier.fillMaxWidth
import androidx.compose.remote.creation.compose.text.RemoteTextAlign
import androidx.compose.runtime.Composable
import androidx.glance.adaptive.appwidget.components.RemoteComposeFonts
import androidx.glance.adaptive.appwidget.components.RemoteComposePalette
import androidx.glance.adaptive.appwidget.components.SlotText
import androidx.glance.adaptive.appwidget.components.remoteTextDecoration
import androidx.glance.adaptive.core.slots.TemplateText

/**
 * Draws this text as a supporting value, for an action slot — the RemoteCompose counterpart of
 * [TemplateText.buildSupportingRemoteViews]. Every supporting value is drawn in the color of the
 * card's text.
 *
 * @param narrow Whether the card is a narrow column, which has room for a small label only.
 * @param fillsRow Whether the text takes the whole row, with its lines centered in it.
 */
@RemoteComposable
@Composable
internal fun TemplateText.SupportingContent(narrow: Boolean, fillsRow: Boolean) {
    SlotText(
        text = value,
        fontSize = TemplateTextDefaults.supportingTextSize(narrow),
        fontWeight = if (narrow) RemoteComposeFonts.Medium else RemoteComposeFonts.SemiBold,
        color = RemoteComposePalette.onSurface,
        maxLines = TemplateTextDefaults.supportingMaxLines(narrow),
        // Some players center a text in the width it could have had, then cut it to the width it
        // has,
        // so it takes all of it.
        modifier = if (fillsRow) RemoteModifier.fillMaxWidth() else RemoteModifier,
        textAlign = if (fillsRow) RemoteTextAlign.Center else null,
        textDecoration = remoteTextDecoration(),
    )
}
