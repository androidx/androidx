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

package androidx.glance.adaptive.appwidget.templates.track.xr

import androidx.annotation.RestrictTo
import androidx.compose.remote.creation.compose.capture.RemoteImageVector
import androidx.compose.remote.creation.compose.capture.vectorResource
import androidx.compose.remote.creation.compose.layout.RemoteAlignment
import androidx.compose.remote.creation.compose.layout.RemoteArrangement
import androidx.compose.remote.creation.compose.layout.RemoteBox
import androidx.compose.remote.creation.compose.layout.RemoteCanvas
import androidx.compose.remote.creation.compose.layout.RemoteColumn
import androidx.compose.remote.creation.compose.layout.RemoteComposable
import androidx.compose.remote.creation.compose.layout.RemoteOffset
import androidx.compose.remote.creation.compose.layout.RemoteRow
import androidx.compose.remote.creation.compose.layout.RemoteSize
import androidx.compose.remote.creation.compose.layout.RemoteText
import androidx.compose.remote.creation.compose.modifier.RemoteModifier
import androidx.compose.remote.creation.compose.modifier.background
import androidx.compose.remote.creation.compose.modifier.clip
import androidx.compose.remote.creation.compose.modifier.fillMaxSize
import androidx.compose.remote.creation.compose.modifier.fillMaxWidth
import androidx.compose.remote.creation.compose.modifier.height
import androidx.compose.remote.creation.compose.modifier.heightIn
import androidx.compose.remote.creation.compose.modifier.padding
import androidx.compose.remote.creation.compose.modifier.size
import androidx.compose.remote.creation.compose.modifier.width
import androidx.compose.remote.creation.compose.state.RemoteColor
import androidx.compose.remote.creation.compose.state.RemotePaint
import androidx.compose.remote.creation.compose.state.RemotePaintingStyle
import androidx.compose.remote.creation.compose.state.RemoteStrokeCap
import androidx.compose.remote.creation.compose.state.max
import androidx.compose.remote.creation.compose.state.rc
import androidx.compose.remote.creation.compose.state.rdp
import androidx.compose.remote.creation.compose.state.rf
import androidx.compose.remote.creation.compose.state.rs
import androidx.compose.remote.creation.compose.state.rsp
import androidx.compose.remote.creation.compose.text.RemoteFontVariation
import androidx.compose.remote.creation.compose.text.RemoteFontWeight
import androidx.compose.remote.creation.compose.text.RemoteTextDecoration
import androidx.compose.remote.creation.compose.text.RemoteTextOverflow
import androidx.compose.remote.creation.compose.text.RemoteTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.glance.adaptive.appwidget.renderer.RemoteComposeTemplateRenderer
import androidx.glance.adaptive.appwidget.selection.AppWidgetSurface
import androidx.glance.adaptive.core.slots.ActionComponent
import androidx.glance.adaptive.core.slots.Badge
import androidx.glance.adaptive.core.slots.Icon
import androidx.glance.adaptive.core.slots.LeadingComponent
import androidx.glance.adaptive.core.slots.Ring
import androidx.glance.adaptive.core.slots.TemplateText
import androidx.glance.adaptive.core.templates.track.TrackTemplate
import androidx.xr.glimmer.remote.RemoteGlimmerTheme
import androidx.xr.glimmer.remote.RemoteIcon
import androidx.xr.glimmer.remote.surface

// TODO(b/590802303): Reconcile widget-specific styling and migrate remaining primitives (badge/tag
//  and headline metric typography) once Glimmer Remote components and UX alignment are finalized.
/**
 * Component-specific drawing constants for the XR Glasses Tracker widget where [RemoteGlimmerTheme]
 * does not expose a dedicated component yet. Spacing, shapes, and icon sizes come directly from
 * [RemoteGlimmerTheme].
 */
private object XrTrackStyle {
    /** Stroke thickness of the circular progress ring arc. */
    val RingStrokeWidth = 4.rdp

    /** 12 o'clock start angle for progress ring arcs (Canvas measures from 3 o'clock). */
    const val RingStartAngleDegrees = -90f

    /** Full-turn sweep angle in degrees. */
    const val FullSweepDegrees = 360f

    /** Opacity of the unfilled remainder of the XR progress ring track. */
    const val RingTrackAlpha = 0.24f

    /** Minimum height of a Glimmer pill tag rendered for a [Badge]. */
    val TagMinHeight = 24.rdp

    /**
     * Derives the headline metric style (`Title-Extended / X Large`) from [baseStyle]
     * ([androidx.xr.glimmer.remote.RemoteTypography.titleLarge]), inheriting its font family and
     * letter spacing.
     */
    fun primaryMetricTextStyle(baseStyle: RemoteTextStyle): RemoteTextStyle =
        baseStyle.copy(
            fontSize = 48.rsp,
            lineHeight = 52.rsp,
            fontWeight = RemoteFontWeight.Black,
            fontVariationSettings =
                RemoteFontVariation.Settings(
                    RemoteFontVariation.width(117f.rf),
                    RemoteFontVariation.Setting("ROND", 100f.rf),
                    RemoteFontVariation.opticalSizing(9f.rf),
                ),
        )
}

/**
 * Renders a [TrackTemplate] for [AppWidgetSurface.XR] using Remote Compose Glimmer components.
 *
 * Draws the surface container with [RemoteModifier.surface] (`RemoteGlimmerTheme.shapes.large` pill
 * corners for [XrTrackLayout.Compact], `RemoteGlimmerTheme.shapes.medium` `36.dp` corners for
 * [XrTrackLayout.Expanded]), a main row containing the leading visual, headline metric, and
 * optional trailing unit label, and (in [XrTrackLayout.Expanded]) a supporting row of up to 3 text
 * values or Glimmer pill tags.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public object XrTrackTemplateRenderer :
    RemoteComposeTemplateRenderer<TrackTemplate, AppWidgetSurface, XrTrackContent> {

    override fun renderRemoteCompose(
        template: TrackTemplate,
        archetype: XrTrackContent,
        surface: AppWidgetSurface,
    ): @RemoteComposable @Composable () -> Unit = { XrTrackWidget(archetype) }
}

@RemoteComposable
@Composable
private fun XrTrackWidget(content: XrTrackContent) {
    RemoteGlimmerTheme {
        val spacing = RemoteGlimmerTheme.componentSpacingValues
        val containerShape =
            when (content.layout) {
                XrTrackLayout.Compact -> RemoteGlimmerTheme.shapes.large
                XrTrackLayout.Expanded -> RemoteGlimmerTheme.shapes.medium
            }
        // TODO(b/572035689): Remove outer wrapper RemoteBox once RootLayoutComponent re-evaluates
        //  dirty FloatExpressions on paint; without a parent LayoutComponent, RemoteCircleShape's
        //  clip radius stays stuck at its initial placeholder value and leaks the outer border.
        RemoteBox(modifier = RemoteModifier.fillMaxSize()) {
            // TODO(b/591152035): Wire host-driven focus state into surface(focused = ...) once XR
            //  widgets support click actions and Glasses SysUI defines a focus contract.
            RemoteBox(modifier = RemoteModifier.fillMaxSize().surface(shape = containerShape)) {
                RemoteColumn(
                    modifier = RemoteModifier.fillMaxSize().padding(spacing.extraLarge),
                    verticalArrangement = RemoteArrangement.Center,
                ) {
                    MainContentRow(content)
                    if (
                        content.layout == XrTrackLayout.Expanded && content.supporting.isNotEmpty()
                    ) {
                        RemoteBox(modifier = RemoteModifier.height(spacing.small))
                        SupportingRow(content.supporting)
                    }
                }
            }
        }
    }
}

@RemoteComposable
@Composable
private fun MainContentRow(content: XrTrackContent) {
    val spacing = RemoteGlimmerTheme.componentSpacingValues
    RemoteRow(
        modifier = RemoteModifier.fillMaxWidth(),
        verticalAlignment = RemoteAlignment.CenterVertically,
    ) {
        content.leading?.let { leading ->
            XrLeadingSlot(leading)
            RemoteBox(modifier = RemoteModifier.width(spacing.large))
        }
        RemoteBox(
            modifier = RemoteModifier.weight(1f.rf),
            contentAlignment = RemoteAlignment.CenterStart,
        ) {
            content.primary?.let { primary ->
                val baseStyle =
                    XrTrackStyle.primaryMetricTextStyle(RemoteGlimmerTheme.typography.titleLarge)
                XrText(
                    text = primary.value,
                    style = primary.applyTextDecoration(baseStyle),
                )
            }
        }
        content.secondary?.let { secondary ->
            RemoteBox(modifier = RemoteModifier.width(spacing.large))
            XrText(
                text = secondary.value,
                modifier = RemoteModifier.padding(end = spacing.small),
                style = secondary.applyTextDecoration(RemoteGlimmerTheme.typography.titleSmall),
            )
        }
    }
}

@RemoteComposable
@Composable
private fun XrLeadingSlot(leading: LeadingComponent) {
    val modifier = RemoteModifier.size(RemoteGlimmerTheme.iconSizes.large)
    when (leading) {
        is Ring -> XrProgressRing(leading, modifier)
        is Icon ->
            RemoteIcon(
                imageVector = RemoteImageVector.vectorResource(leading.icon),
                contentDescription = leading.contentDescription?.rs,
                modifier = modifier,
                tint = RemoteGlimmerTheme.colors.primary,
            )
    }
}

// TODO(b/590734285): Replace this custom RemoteCanvas progress ring with a Glimmer Remote
//  circular progress indicator once :xr:glimmer:glimmer-remote provides one.
@RemoteComposable
@Composable
private fun XrProgressRing(ring: Ring, modifier: RemoteModifier = RemoteModifier) {
    val clampedProgress = ring.progress.coerceIn(0f, 1f)
    val primaryColor = RemoteGlimmerTheme.colors.primary
    val trackColor = primaryColor.copy(alpha = XrTrackStyle.RingTrackAlpha.rf)
    RemoteBox(
        modifier = modifier,
        contentAlignment = RemoteAlignment.Center,
    ) {
        RemoteCanvas(modifier = RemoteModifier.fillMaxSize()) {
            val strokePx = XrTrackStyle.RingStrokeWidth.toPx()
            val halfStroke = strokePx / 2f.rf
            val arcTopLeft = RemoteOffset(halfStroke, halfStroke)
            val arcDiameter = max(width - strokePx, 0f.rf)
            val arcSize = RemoteSize(arcDiameter, arcDiameter)

            drawArc(
                paint =
                    RemotePaint {
                        color = trackColor
                        style = RemotePaintingStyle.Stroke
                        strokeCap = RemoteStrokeCap.Round
                        strokeWidth = strokePx
                    },
                startAngle = XrTrackStyle.RingStartAngleDegrees.rf,
                sweepAngle = XrTrackStyle.FullSweepDegrees.rf,
                useCenter = false,
                topLeft = arcTopLeft,
                size = arcSize,
            )
            if (clampedProgress > 0f) {
                drawArc(
                    paint =
                        RemotePaint {
                            color = primaryColor
                            style = RemotePaintingStyle.Stroke
                            strokeCap = RemoteStrokeCap.Round
                            strokeWidth = strokePx
                        },
                    startAngle = XrTrackStyle.RingStartAngleDegrees.rf,
                    sweepAngle = (clampedProgress * XrTrackStyle.FullSweepDegrees).rf,
                    useCenter = false,
                    topLeft = arcTopLeft,
                    size = arcSize,
                )
            }
        }
        ring.icon?.let { iconRes ->
            RemoteIcon(
                imageVector = RemoteImageVector.vectorResource(iconRes),
                contentDescription = null,
                modifier = RemoteModifier.size(RemoteGlimmerTheme.iconSizes.small),
                tint = primaryColor,
            )
        }
    }
}

@RemoteComposable
@Composable
private fun SupportingRow(supporting: List<ActionComponent>) {
    RemoteRow(
        modifier =
            RemoteModifier.fillMaxWidth()
                .padding(vertical = RemoteGlimmerTheme.componentSpacingValues.extraSmall),
        verticalAlignment = RemoteAlignment.CenterVertically,
    ) {
        for (i in supporting.indices) {
            if (i > 0) {
                RemoteBox(modifier = RemoteModifier.weight(1f.rf))
            }
            SupportingItem(supporting[i])
        }
    }
}

@RemoteComposable
@Composable
private fun SupportingItem(item: ActionComponent) {
    when (item) {
        is TemplateText ->
            XrText(
                text = item.value,
                style = item.applyTextDecoration(RemoteGlimmerTheme.typography.caption),
            )
        is Badge -> XrBadgeTag(item)
        else -> Unit
    }
}

// TODO(b/590802303): Replace with a Glimmer Remote badge/tag component and contrast-aware content
//  color once :xr:glimmer:glimmer-remote provides them.
@RemoteComposable
@Composable
private fun XrBadgeTag(badge: Badge) {
    val fillColor = badge.outlineColor?.let { Color(it).rc } ?: RemoteGlimmerTheme.colors.primary
    RemoteBox(
        modifier =
            RemoteModifier.heightIn(min = XrTrackStyle.TagMinHeight)
                .clip(RemoteGlimmerTheme.shapes.large)
                .background(fillColor)
                .padding(horizontal = RemoteGlimmerTheme.componentSpacingValues.extraSmall),
        contentAlignment = RemoteAlignment.Center,
    ) {
        XrText(
            text = badge.label,
            color = RemoteGlimmerTheme.colors.background,
            style = RemoteGlimmerTheme.typography.caption,
        )
    }
}

// TODO(b/560193421): Replace with Glimmer Remote's RemoteText component once available.
@RemoteComposable
@Composable
private fun XrText(
    text: String,
    style: RemoteTextStyle,
    modifier: RemoteModifier = RemoteModifier,
    color: RemoteColor = RemoteGlimmerTheme.colors.content,
) {
    RemoteText(
        text = text.rs,
        modifier = modifier,
        color = color,
        overflow = RemoteTextOverflow.Ellipsis,
        maxLines = 1,
        style = style,
    )
}

private fun TemplateText.applyTextDecoration(style: RemoteTextStyle): RemoteTextStyle =
    if (isStruckThrough) {
        style.copy(textDecoration = RemoteTextDecoration.LineThrough)
    } else {
        style
    }
