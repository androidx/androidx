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

package androidx.glance.adaptive.wear.templates.track

import androidx.annotation.VisibleForTesting
import androidx.compose.remote.creation.compose.capture.RemoteImageVector
import androidx.compose.remote.creation.compose.capture.vectorResource
import androidx.compose.remote.creation.compose.layout.RemoteAlignment
import androidx.compose.remote.creation.compose.layout.RemoteArrangement
import androidx.compose.remote.creation.compose.layout.RemoteBox
import androidx.compose.remote.creation.compose.layout.RemoteColumn
import androidx.compose.remote.creation.compose.layout.RemoteComposable
import androidx.compose.remote.creation.compose.layout.RemoteRow
import androidx.compose.remote.creation.compose.modifier.RemoteModifier
import androidx.compose.remote.creation.compose.modifier.fillMaxSize
import androidx.compose.remote.creation.compose.modifier.fillMaxWidth
import androidx.compose.remote.creation.compose.modifier.padding
import androidx.compose.remote.creation.compose.modifier.size
import androidx.compose.remote.creation.compose.modifier.width
import androidx.compose.remote.creation.compose.state.rdp
import androidx.compose.remote.creation.compose.state.rf
import androidx.compose.remote.creation.compose.state.rs
import androidx.compose.remote.creation.compose.text.RemoteTextDecoration
import androidx.compose.remote.creation.compose.text.RemoteTextOverflow
import androidx.compose.remote.creation.compose.text.RemoteTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.glance.adaptive.core.slots.ActionComponent
import androidx.glance.adaptive.core.slots.Badge
import androidx.glance.adaptive.core.slots.Icon
import androidx.glance.adaptive.core.slots.IconButton
import androidx.glance.adaptive.core.slots.LeadingComponent
import androidx.glance.adaptive.core.slots.Ring
import androidx.glance.adaptive.core.slots.TemplateText
import androidx.glance.adaptive.core.templates.track.TrackTemplate
import androidx.glance.adaptive.wear.renderer.WearRemoteComposeTemplateRenderer
import androidx.glance.adaptive.wear.selection.WearWidgetSurface
import androidx.wear.compose.remote.material3.RemoteCircularProgressIndicator
import androidx.wear.compose.remote.material3.RemoteIcon
import androidx.wear.compose.remote.material3.RemoteMaterialTheme
import androidx.wear.compose.remote.material3.RemoteProgressIndicatorDefaults
import androidx.wear.compose.remote.material3.RemoteText

/** Stroke width of the circular progress ring in the leading slot. */
private val RingStrokeWidth = 4.dp

/** Interpunct separator joining multiple supporting values on expanded Wear containers. */
private const val SupportingSeparator = " \u00B7 "

/**
 * RemoteCompose renderer for [TrackTemplate] on Wear OS widget surfaces.
 *
 * Implements [WearRemoteComposeTemplateRenderer]: [renderRemoteCompose] returns the RemoteCompose
 * composable lambda for the [WearTrackSlots] plan resolved by [WearTrackSizeSelector].
 */
internal object WearTrackTemplateRenderer :
    WearRemoteComposeTemplateRenderer<TrackTemplate, WearTrackSlots> {

    override fun renderRemoteCompose(
        template: TrackTemplate,
        archetype: WearTrackSlots,
        surface: WearWidgetSurface,
    ): @RemoteComposable @Composable () -> Unit = { WearTrackLayout(template, archetype) }
}

/**
 * Emits the Wear Material 3 RemoteCompose hierarchy for [template] according to [slots].
 *
 * Outer container background, corner clipping, and safe padding are owned by `WearWidgetContainer`.
 */
// TODO(b/595287309): Adopt edgeToEdge with 4.dp outer padding and concentric 56.dp ring on Small
//  containers once edgeToEdge support is wired through WearWidgetRenderOutput.
@RemoteComposable
@Composable
@VisibleForTesting
internal fun WearTrackLayout(template: TrackTemplate, slots: WearTrackSlots) {
    RemoteMaterialTheme {
        val colorScheme = RemoteMaterialTheme.colorScheme
        val typography = RemoteMaterialTheme.typography
        val supportingText =
            if (slots.showSupporting) {
                formatSupportingText(template.supporting, slots.maxSupportingItems)
            } else {
                null
            }
        val showCaption = slots.showCaption || supportingText == null

        RemoteColumn(
            modifier = RemoteModifier.fillMaxSize(),
            verticalArrangement = RemoteArrangement.Center,
            horizontalAlignment = RemoteAlignment.Start,
        ) {
            WearTrackPrimaryRow(template = template, slots = slots, showCaption = showCaption)

            if (supportingText != null) {
                RemoteText(
                    text = supportingText.rs,
                    modifier =
                        RemoteModifier.fillMaxWidth().padding(top = slots.verticalSpacing.rdp),
                    color = colorScheme.onSurface,
                    style = typography.titleMedium,
                    maxLines = 1,
                    overflow = RemoteTextOverflow.Ellipsis,
                )
            }
        }
    }
}

@RemoteComposable
@Composable
private fun WearTrackPrimaryRow(
    template: TrackTemplate,
    slots: WearTrackSlots,
    showCaption: Boolean,
) {
    val colorScheme = RemoteMaterialTheme.colorScheme
    val typography = RemoteMaterialTheme.typography

    RemoteRow(
        modifier = RemoteModifier.fillMaxWidth(),
        verticalAlignment = RemoteAlignment.CenterVertically,
    ) {
        val leading = template.leading
        if (leading != null) {
            WearTrackLeading(leading = leading, slots = slots)
            RemoteBox(modifier = RemoteModifier.width(slots.leadingSpacing.rdp))
        }

        RemoteColumn(
            modifier = RemoteModifier.weight(1f.rf),
            horizontalAlignment = RemoteAlignment.Start,
        ) {
            val primary = template.primary as? TemplateText
            if (primary != null) {
                RemoteText(
                    text = primary.value.rs,
                    modifier = RemoteModifier.fillMaxWidth(),
                    color = colorScheme.primary,
                    style = typography.displaySmall.withStrikethrough(primary.isStruckThrough),
                    maxLines = 1,
                    overflow = RemoteTextOverflow.Ellipsis,
                )
            }

            val secondary = template.secondary as? TemplateText
            if (showCaption && secondary != null) {
                RemoteText(
                    text = secondary.value.rs,
                    modifier = RemoteModifier.fillMaxWidth(),
                    color = colorScheme.onSurfaceVariant,
                    style = typography.bodySmall.withStrikethrough(secondary.isStruckThrough),
                    maxLines = 1,
                    overflow = RemoteTextOverflow.Ellipsis,
                )
            }
        }
    }
}

@RemoteComposable
@Composable
private fun WearTrackLeading(leading: LeadingComponent, slots: WearTrackSlots) {
    val colorScheme = RemoteMaterialTheme.colorScheme
    when (leading) {
        is Ring -> {
            RemoteBox(
                modifier = RemoteModifier.size(slots.ringSize.rdp),
                contentAlignment = RemoteAlignment.Center,
            ) {
                RemoteCircularProgressIndicator(
                    progress = leading.progress.rf,
                    colors =
                        RemoteProgressIndicatorDefaults.colors(
                            indicatorColor = colorScheme.primary,
                            trackColor = colorScheme.surfaceContainerHigh,
                        ),
                    strokeWidth = RingStrokeWidth.rdp,
                )
                val iconRes = leading.icon
                if (iconRes != null) {
                    RemoteIcon(
                        imageVector = RemoteImageVector.vectorResource(iconRes),
                        contentDescription = null,
                        modifier = RemoteModifier.size(slots.iconSize.rdp),
                        tint = colorScheme.primary,
                    )
                }
            }
        }
        is Icon -> {
            RemoteBox(
                modifier = RemoteModifier.size(slots.ringSize.rdp),
                contentAlignment = RemoteAlignment.Center,
            ) {
                RemoteIcon(
                    imageVector = RemoteImageVector.vectorResource(leading.icon),
                    contentDescription = leading.contentDescription?.rs,
                    modifier = RemoteModifier.size(slots.iconSize.rdp),
                    tint = colorScheme.primary,
                )
            }
        }
    }
}

/**
 * Formats up to [maxItems] displayable supporting items (`TemplateText` and `Badge`) joined with `"
 * · "`, returning `null` when none can be displayed.
 */
@VisibleForTesting
internal fun formatSupportingText(supporting: List<ActionComponent>, maxItems: Int): String? {
    if (maxItems <= 0 || supporting.isEmpty()) return null
    var builder: StringBuilder? = null
    var count = 0
    for (i in supporting.indices) {
        val text =
            when (val item = supporting[i]) {
                is TemplateText -> item.value
                is Badge -> item.label
                is IconButton -> null
            }
        if (text != null) {
            val sb = builder ?: StringBuilder().also { builder = it }
            if (count > 0) sb.append(SupportingSeparator)
            sb.append(text)
            count++
            if (count >= maxItems) break
        }
    }
    return builder?.toString()
}

private fun RemoteTextStyle.withStrikethrough(isStruckThrough: Boolean): RemoteTextStyle =
    if (isStruckThrough) copy(textDecoration = RemoteTextDecoration.LineThrough) else this
