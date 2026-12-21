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

package androidx.glance.adaptive.wear.templates

import androidx.compose.remote.creation.compose.capture.RemoteImageVector
import androidx.compose.remote.creation.compose.capture.vectorResource
import androidx.compose.remote.creation.compose.layout.RemoteAlignment
import androidx.compose.remote.creation.compose.layout.RemoteBox
import androidx.compose.remote.creation.compose.layout.RemoteComposable
import androidx.compose.remote.creation.compose.modifier.RemoteModifier
import androidx.compose.remote.creation.compose.modifier.RemoteRole
import androidx.compose.remote.creation.compose.modifier.background
import androidx.compose.remote.creation.compose.modifier.clip
import androidx.compose.remote.creation.compose.modifier.contentDescription
import androidx.compose.remote.creation.compose.modifier.role
import androidx.compose.remote.creation.compose.modifier.semantics
import androidx.compose.remote.creation.compose.modifier.size
import androidx.compose.remote.creation.compose.modifier.text
import androidx.compose.remote.creation.compose.shapes.RemoteCircleShape
import androidx.compose.remote.creation.compose.state.rdp
import androidx.compose.remote.creation.compose.state.rs
import androidx.compose.remote.creation.compose.text.RemoteTextDecoration
import androidx.compose.remote.creation.compose.text.RemoteTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp
import androidx.glance.adaptive.core.slots.Icon
import androidx.glance.adaptive.core.slots.IconButton
import androidx.glance.adaptive.wear.action.isWearActionTappable
import androidx.glance.adaptive.wear.action.wearClickable
import androidx.wear.compose.remote.material3.RemoteIcon
import androidx.wear.compose.remote.material3.RemoteMaterialTheme

/** Applies strikethrough decoration to this [RemoteTextStyle] when [isStruckThrough] is `true`. */
internal fun RemoteTextStyle.withStrikethrough(isStruckThrough: Boolean): RemoteTextStyle =
    if (isStruckThrough) copy(textDecoration = RemoteTextDecoration.LineThrough) else this

/**
 * Merges an icon's [description] as semantic text rather than `contentDescription`.
 *
 * Inside a `semantics(mergeDescendants = true)` container, emitting `contentDescription` on a child
 * icon sets `AccessibilityNodeInfo.contentDescription` on the merged node and shadows sibling text
 * in TalkBack.
 */
internal fun RemoteModifier.mergedIconSemantics(description: String?): RemoteModifier =
    if (description != null) semantics { text = description.rs } else this

/**
 * Renders a compact header leading [icon], drawing a circular container when [Icon.contained] is
 * `true` or a bare glyph otherwise.
 *
 * Pass [mergeIntoRowText] = `true` when rendering inside a `semantics(mergeDescendants = true)` row
 * so non-null [Icon.contentDescription] is merged as semantic text instead of shadowing the row's
 * text via `AccessibilityNodeInfo.contentDescription`.
 */
@RemoteComposable
@Composable
internal fun WearHeaderLeadingIcon(
    icon: Icon,
    containerSize: Dp,
    glyphSize: Dp,
    mergeIntoRowText: Boolean = false,
) {
    val colorScheme = RemoteMaterialTheme.colorScheme
    val iconContentDescription = if (mergeIntoRowText) null else icon.contentDescription?.rs
    val mergedDescription = if (mergeIntoRowText) icon.contentDescription else null
    if (icon.contained) {
        RemoteBox(
            modifier =
                RemoteModifier.size(containerSize.rdp)
                    .clip(RemoteCircleShape)
                    .background(colorScheme.surfaceContainerHigh)
                    .mergedIconSemantics(mergedDescription),
            contentAlignment = RemoteAlignment.Center,
        ) {
            RemoteIcon(
                imageVector = RemoteImageVector.vectorResource(icon.icon),
                contentDescription = iconContentDescription,
                modifier = RemoteModifier.size(glyphSize.rdp),
                tint = colorScheme.primary,
            )
        }
    } else {
        RemoteIcon(
            imageVector = RemoteImageVector.vectorResource(icon.icon),
            contentDescription = iconContentDescription,
            modifier = RemoteModifier.size(glyphSize.rdp).mergedIconSemantics(mergedDescription),
            tint = colorScheme.primary,
        )
    }
}

/**
 * Renders a compact circular header [IconButton], wiring its tap action via [wearClickable] and
 * announcing [IconButton.contentDescription] to accessibility services.
 */
@RemoteComposable
@Composable
internal fun WearHeaderIconButton(button: IconButton, size: Dp, glyphSize: Dp) {
    val colorScheme = RemoteMaterialTheme.colorScheme
    val tappable = isWearActionTappable(button.action)
    val baseModifier =
        if (button.contained) {
            RemoteModifier.size(size.rdp)
                .clip(RemoteCircleShape)
                .background(colorScheme.secondaryContainer)
        } else {
            RemoteModifier.size(size.rdp)
        }
    val tint = if (button.contained) colorScheme.onSecondaryContainer else colorScheme.primary

    RemoteBox(
        modifier =
            baseModifier.wearClickable(button.action).semantics(mergeDescendants = true) {
                contentDescription = button.contentDescription.rs
                if (tappable) {
                    role = RemoteRole.Button
                }
            },
        contentAlignment = RemoteAlignment.Center,
    ) {
        RemoteIcon(
            imageVector = RemoteImageVector.vectorResource(button.icon),
            contentDescription = null,
            modifier = RemoteModifier.size(glyphSize.rdp),
            tint = tint,
        )
    }
}
