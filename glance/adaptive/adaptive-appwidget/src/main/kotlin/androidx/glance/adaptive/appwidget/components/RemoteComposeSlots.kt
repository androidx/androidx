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

package androidx.glance.adaptive.appwidget.components

import android.annotation.SuppressLint
import android.content.res.Resources
import android.os.Build
import androidx.annotation.ColorInt
import androidx.annotation.ColorRes
import androidx.annotation.DrawableRes
import androidx.compose.remote.creation.compose.capture.RemoteImageVector
import androidx.compose.remote.creation.compose.capture.vectorResource
import androidx.compose.remote.creation.compose.layout.RemoteBox
import androidx.compose.remote.creation.compose.layout.RemoteComposable
import androidx.compose.remote.creation.compose.layout.RemoteText
import androidx.compose.remote.creation.compose.modifier.RemoteModifier
import androidx.compose.remote.creation.compose.modifier.RemoteRole
import androidx.compose.remote.creation.compose.modifier.RemoteVisibility
import androidx.compose.remote.creation.compose.modifier.background
import androidx.compose.remote.creation.compose.modifier.clip
import androidx.compose.remote.creation.compose.modifier.contentDescription
import androidx.compose.remote.creation.compose.modifier.heightIn
import androidx.compose.remote.creation.compose.modifier.role
import androidx.compose.remote.creation.compose.modifier.semantics
import androidx.compose.remote.creation.compose.modifier.size
import androidx.compose.remote.creation.compose.modifier.visibility
import androidx.compose.remote.creation.compose.modifier.widthIn
import androidx.compose.remote.creation.compose.state.RemoteBoolean
import androidx.compose.remote.creation.compose.state.RemoteColor
import androidx.compose.remote.creation.compose.state.RemoteEnum
import androidx.compose.remote.creation.compose.state.createThemedRemoteColor
import androidx.compose.remote.creation.compose.state.lerp
import androidx.compose.remote.creation.compose.state.rc
import androidx.compose.remote.creation.compose.state.rdp
import androidx.compose.remote.creation.compose.state.rf
import androidx.compose.remote.creation.compose.state.ri
import androidx.compose.remote.creation.compose.state.rs
import androidx.compose.remote.creation.compose.state.toRemoteTextUnit
import androidx.compose.remote.creation.compose.text.RemoteFontWeight
import androidx.compose.remote.creation.compose.text.RemoteTextAlign
import androidx.compose.remote.creation.compose.text.RemoteTextDecoration
import androidx.compose.remote.creation.compose.text.RemoteTextOverflow
import androidx.compose.remote.creation.compose.text.RemoteTextStyle
import androidx.compose.remote.creation.compose.vector.RemoteVectorPainter
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.glance.adaptive.core.slots.TemplateText
import kotlin.enums.enumEntries

/*
 * Building blocks shared by the RemoteCompose slot components and the Information Matrix layouts
 * that host them.
 */

/** Opacity of chart dots that are not filled. */
private const val DOT_MUTED_ALPHA = 0.35f

/** Opacity of an icon tile's secondary state subtitle blended over its tile background. */
private const val TILE_SUBTITLE_ALPHA = 0.5f

/**
 * Provides dynamic Material You [RemoteColor] tokens shared by the Information Matrix components.
 *
 * Mirrors the RemoteViews matrix resources in `res/values-v31/remoteviews_colors.xml` and
 * `res/values/remoteviews_colors.xml`, encoding the light and dark `@android:color/system_*` tokens
 * directly into the document as themed [RemoteColor]s so the host resolves day/night and wallpaper
 * changes without recapturing.
 *
 * Workaround for `RemoteComposePlayer.setDocument()` running `applyDataOperations()` before
 * `ThemeSupport.mapColors()` and `CoreDocument` painting ellipsized `CoreText` on Frame 1 before
 * `VariableSupport` updates: on API 31+, the current dynamic system colors are baked in at capture
 * time as `lightFallback`/`darkFallback` so light-mode cold start and light/dark resize (when a
 * reused player already holds `mPaintTheme`) paint the active palette immediately. Dark-mode cold
 * start on a fresh player still reads `lightFallback` on Frame 1 because
 * `RemoteContext.mPaintTheme` defaults to `Theme.LIGHT`.
 */
@SuppressLint("InlinedApi")
internal object RemoteComposePalette {
    val primary: RemoteColor
        @Composable
        @ReadOnlyComposable
        get() =
            themedColor(
                lightColorRes = android.R.color.system_accent1_600,
                darkColorRes = android.R.color.system_accent1_200,
                lightFallback = Color(0xFF6750A4),
                darkFallback = Color(0xFFD0BCFF),
            )

    val onPrimary: RemoteColor
        @Composable
        @ReadOnlyComposable
        get() =
            themedColor(
                lightColorRes = android.R.color.system_accent1_0,
                darkColorRes = android.R.color.system_accent1_800,
                lightFallback = Color(0xFFFFFFFF),
                darkFallback = Color(0xFF381E72),
            )

    val tertiary: RemoteColor
        @Composable
        @ReadOnlyComposable
        get() =
            themedColor(
                lightColorRes = android.R.color.system_accent3_600,
                darkColorRes = android.R.color.system_accent3_200,
                lightFallback = Color(0xFF7D5260),
                darkFallback = Color(0xFFEFB8C8),
            )

    val onTertiary: RemoteColor
        @Composable
        @ReadOnlyComposable
        get() =
            themedColor(
                lightColorRes = android.R.color.system_accent3_0,
                darkColorRes = android.R.color.system_accent3_800,
                lightFallback = Color(0xFFFFFFFF),
                darkFallback = Color(0xFF492532),
            )

    val tertiaryContainer: RemoteColor
        @Composable
        @ReadOnlyComposable
        get() =
            themedColor(
                lightColorRes = android.R.color.system_accent3_100,
                darkColorRes = android.R.color.system_accent3_700,
                lightFallback = Color(0xFFFFD8E4),
                darkFallback = Color(0xFF633B48),
            )

    val onTertiaryContainer: RemoteColor
        @Composable
        @ReadOnlyComposable
        get() =
            themedColor(
                lightColorRes = android.R.color.system_accent3_700,
                darkColorRes = android.R.color.system_accent3_100,
                lightFallback = Color(0xFF633B48),
                darkFallback = Color(0xFFFFD8E4),
            )

    val onSurface: RemoteColor
        @Composable
        @ReadOnlyComposable
        get() =
            themedColor(
                lightColorRes = android.R.color.system_neutral1_900,
                darkColorRes = android.R.color.system_neutral1_100,
                lightFallback = Color(0xFF1C1B1F),
                darkFallback = Color(0xFFE6E1E5),
            )

    val onSurfaceVariant: RemoteColor
        @Composable
        @ReadOnlyComposable
        get() =
            themedColor(
                lightColorRes = android.R.color.system_neutral2_700,
                darkColorRes = android.R.color.system_neutral2_200,
                lightFallback = Color(0xFF49454F),
                darkFallback = Color(0xFFCAC4D0),
            )

    val widgetBackground: RemoteColor
        @Composable
        @ReadOnlyComposable
        get() =
            themedColor(
                lightColorRes = android.R.color.system_accent2_50,
                darkColorRes = android.R.color.system_accent2_800,
                lightFallback = Color(0xFFE0F3FF),
                darkFallback = Color(0xFF20333D),
            )

    val primaryContainer: RemoteColor
        @Composable
        @ReadOnlyComposable
        get() =
            themedColor(
                lightColorRes = android.R.color.system_accent1_100,
                darkColorRes = android.R.color.system_accent1_700,
                lightFallback = Color(0xFFEADDFF),
                darkFallback = Color(0xFF4F378B),
            )

    val onPrimaryContainer: RemoteColor
        @Composable
        @ReadOnlyComposable
        get() =
            themedColor(
                lightColorRes = android.R.color.system_accent1_700,
                darkColorRes = android.R.color.system_accent1_100,
                lightFallback = Color(0xFF4F378B),
                darkFallback = Color(0xFFEADDFF),
            )

    val secondaryContainer: RemoteColor
        @Composable
        @ReadOnlyComposable
        get() =
            themedColor(
                lightColorRes = android.R.color.system_accent2_100,
                darkColorRes = android.R.color.system_accent2_700,
                lightFallback = Color(0xFFE8DEF8),
                darkFallback = Color(0xFF4A4458),
            )

    val onSecondaryContainer: RemoteColor
        @Composable
        @ReadOnlyComposable
        get() =
            themedColor(
                lightColorRes = android.R.color.system_accent2_700,
                darkColorRes = android.R.color.system_accent2_100,
                lightFallback = Color(0xFF4A4458),
                darkFallback = Color(0xFFE8DEF8),
            )

    val surfaceContainerHighest: RemoteColor
        @Composable
        @ReadOnlyComposable
        get() =
            themedColor(
                lightColorRes = android.R.color.system_neutral1_100,
                darkColorRes = android.R.color.system_neutral1_800,
                lightFallback = Color(0xFFE6E0E9),
                darkFallback = Color(0xFF36343B),
            )

    val surfaceContainerLowest: RemoteColor
        @Composable
        @ReadOnlyComposable
        get() =
            themedColor(
                lightColorRes = android.R.color.system_neutral1_0,
                darkColorRes = android.R.color.system_neutral1_900,
                lightFallback = Color(0xFFFFFFFF),
                darkFallback = Color(0xFF0F0D13),
            )

    val dotMuted: RemoteColor
        @Composable @ReadOnlyComposable get() = primary.copy(alpha = DOT_MUTED_ALPHA.rf)

    val outlineVariant: RemoteColor
        @Composable
        @ReadOnlyComposable
        get() =
            themedColor(
                lightColorRes = android.R.color.system_neutral2_200,
                darkColorRes = android.R.color.system_neutral2_700,
                lightFallback = Color(0xFFCAC4D0),
                darkFallback = Color(0xFF49454F),
            )

    val tileSubtitle: RemoteColor
        @Composable
        @ReadOnlyComposable
        get() = lerp(primaryContainer, onPrimaryContainer, TILE_SUBTITLE_ALPHA.rf)

    @Composable
    @ReadOnlyComposable
    private fun themedColor(
        @ColorRes lightColorRes: Int,
        @ColorRes darkColorRes: Int,
        lightFallback: Color,
        darkFallback: Color,
    ): RemoteColor {
        val resources = LocalResources.current
        return RemoteColor.createThemedRemoteColor(
            lightColorRes = lightColorRes,
            darkColorRes = darkColorRes,
            lightFallback = resolveSystemColorOrFallback(resources, lightColorRes, lightFallback),
            darkFallback = resolveSystemColorOrFallback(resources, darkColorRes, darkFallback),
        )
    }

    // TODO(b/586433578): Remove dynamic fallback resolution once the platform-bundled launcher
    //  RemoteComposePlayer resolves ColorTheme before Frame 1.
    @ColorInt
    private fun resolveSystemColorOrFallback(
        resources: Resources,
        @ColorRes colorRes: Int,
        fallback: Color,
    ): Int {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return fallback.toArgb()
        return try {
            resources.getColor(colorRes, null)
        } catch (_: Resources.NotFoundException) {
            // Non-AOSP or Robolectric resource tables may omit system Material You color entries.
            fallback.toArgb()
        }
    }
}

/**
 * The design's `650` font weight for supporting values, badges, and compact headers, matching
 * `GlanceAdaptiveAppwidgetRemoteviews.TextAppearance.SemiBold` (`android:textFontWeight="650"`) in
 * `res/values-v29/remoteviews_styles.xml` rather than Material 3's `600`
 * [RemoteFontWeight.SemiBold].
 */
private const val DESIGN_SEMIBOLD_WEIGHT = 650

/** Font weights shared by the Information Matrix text slots, matching `remoteviews_styles.xml`. */
internal object RemoteComposeFonts {
    val Black: RemoteFontWeight = RemoteFontWeight.Black
    val Bold: RemoteFontWeight = RemoteFontWeight.Bold
    val SemiBold: RemoteFontWeight = RemoteFontWeight(DESIGN_SEMIBOLD_WEIGHT)
    val Medium: RemoteFontWeight = RemoteFontWeight.Medium
    val Regular: RemoteFontWeight = RemoteFontWeight.Normal
}

/**
 * Returns [RemoteTextDecoration.LineThrough] when [TemplateText.isStruckThrough] is `true`, or
 * `null` otherwise.
 */
internal fun TemplateText.remoteTextDecoration(): RemoteTextDecoration? =
    if (isStruckThrough) RemoteTextDecoration.LineThrough else null

/**
 * Draws a [RemoteText], ellipsized at its end unless [overflow] says otherwise, matching
 * `GlanceAdaptiveAppwidgetRemoteviews.Text` in `remoteviews_styles.xml`.
 */
@RemoteComposable
@Composable
internal fun SlotText(
    text: String,
    fontSize: TextUnit,
    fontWeight: RemoteFontWeight,
    color: RemoteColor,
    modifier: RemoteModifier = RemoteModifier,
    maxLines: Int = 1,
    textAlign: RemoteTextAlign? = null,
    textDecoration: RemoteTextDecoration? = null,
    overflow: RemoteTextOverflow = RemoteTextOverflow.Ellipsis,
    style: RemoteTextStyle = RemoteTextStyle.Default,
) {
    RemoteText(
        text = text.rs,
        modifier = modifier,
        color = color,
        fontSize = fontSize.toRemoteTextUnit(),
        fontWeight = fontWeight,
        textAlign = textAlign,
        overflow = overflow,
        maxLines = maxLines,
        style = if (textDecoration != null) style.copy(textDecoration = textDecoration) else style,
    )
}

/** Draws vector drawable [icon] tinted with [tint], [size] across. */
@RemoteComposable
@Composable
internal fun RemoteVectorGlyph(
    @DrawableRes icon: Int,
    size: Dp,
    tint: RemoteColor,
    modifier: RemoteModifier = RemoteModifier,
    contentDescription: String? = null,
) {
    val vector = RemoteImageVector.vectorResource(icon)
    val semanticsModifier =
        if (contentDescription != null) {
            RemoteModifier.semantics {
                this.contentDescription = contentDescription.rs
                role = RemoteRole.Image
            }
        } else {
            RemoteModifier
        }
    RemoteBox(
        modifier =
            modifier
                .then(semanticsModifier)
                .size(size.rdp)
                .registerDynamicColor(tint)
                .background(RemoteVectorPainter(vector, tintColor = tint))
    )
}

/**
 * Attaches optional [description] and [RemoteRole.Button] (when [tappable] is `true`) semantics to
 * this modifier, returning `this` unchanged when neither applies.
 */
internal fun RemoteModifier.buttonSemantics(
    tappable: Boolean,
    description: String? = null,
): RemoteModifier {
    if (!tappable && description == null) return this
    return semantics {
        if (description != null) {
            contentDescription = description.rs
        }
        if (tappable) {
            role = RemoteRole.Button
        }
    }
}

/**
 * Distinct fully-transparent color used by [registerBoolean] so `RemoteBoolean.select` emits a
 * dynamic color expression (and materializes the boolean's underlying condition in the enclosing
 * layout component) without folding away or painting visible pixels.
 */
private val TRANSPARENT_BOOLEAN_ANCHOR = Color(0x00000001)

/**
 * Registers [color] on the enclosing layout component before a `drawWithContent` modifier opens a
 * `CanvasOperations` block, so `CoreDocument.getThemedColors()` discovers any [RemoteColor] backed
 * by a `ColorTheme` even when its first visual use is on a canvas or vector painter.
 */
internal fun RemoteModifier.registerDynamicColor(color: RemoteColor): RemoteModifier {
    if (color.constantValueOrNull != null) return this
    return background(lerp(color, Color.Transparent.rc, 1f.rf))
}

/**
 * Materializes [condition] on the enclosing layout component so its cached expression ID is
 * evaluated before any descendant components run, returning `this` unchanged when [condition] is
 * `null` or constant.
 *
 * `RemoteComposeCreationState` deduplicates float expressions document-wide; if a shared condition
 * is first materialized inside a nested child and later referenced from an ancestor component,
 * Frame 1 evaluates the ancestor's operations before recursing into the child and reads `0`.
 * Calling [registerBoolean] on a non-collapsing ancestor guarantees the condition is emitted and
 * evaluated first.
 */
internal fun RemoteModifier.registerBoolean(condition: RemoteBoolean?): RemoteModifier {
    if (condition == null || condition.constantValueOrNull != null) return this
    return background(condition.select(TRANSPARENT_BOOLEAN_ANCHOR.rc, Color.Transparent.rc))
}

private const val COLLAPSE_UNBOUNDED_DP = 10_000f

/**
 * Canonical home-screen lower bounds (in DP) matching
 * [androidx.glance.adaptive.core.selection.WidthTier.fromDp] and
 * [androidx.glance.adaptive.core.selection.HeightTier.fromDp], for RemoteCompose live-resize
 * expressions evaluated against `RemoteConfiguration.windowWidth` and `windowHeight`.
 */
internal object RemoteComposeTierBreakpoints {
    const val W2_MIN_WIDTH_DP: Float = 132f
    const val W3_MIN_WIDTH_DP: Float = 220f
    const val W4_MIN_WIDTH_DP: Float = 308f
    const val H2_MIN_HEIGHT_DP: Float = 110f
    const val H3_MIN_HEIGHT_DP: Float = 154f
    const val H4_MIN_HEIGHT_DP: Float = 220f
}

/**
 * Collapses this element vertically (marking it [RemoteVisibility.Gone] and clamping its maximum
 * height to `0.dp`) whenever [visible] evaluates to `false` on the host player.
 *
 * Prepending [visibility] and [heightIn] ahead of `this` guarantees both operations run before any
 * width or height modifier short-circuits modifier variable updates during measure. Do not pass a
 * receiver modifier that already sets [heightIn] (wrap in a `RemoteBox` instead), because
 * `LayoutComponent` inflation keeps only the last `heightIn` constraint in the chain.
 */
internal fun RemoteModifier.collapseHeightWhenNot(visible: RemoteBoolean): RemoteModifier {
    visible.constantValueOrNull?.let { isVisible -> if (isVisible) return this }
    return RemoteModifier.visibility(visible.toRemoteVisibility())
        .heightIn(max = visible.select(COLLAPSE_UNBOUNDED_DP.rdp, 0.rdp))
        .clip()
        .then(this)
}

/**
 * Collapses this element in both dimensions (marking it [RemoteVisibility.Gone] and clamping its
 * maximum width and height to `0.dp`) whenever [visible] evaluates to `false` on the host player,
 * so a hidden child inside a `RemoteRow` does not hold the row open horizontally or vertically.
 *
 * Prepending [visibility], [widthIn], and [heightIn] ahead of `this` guarantees all operations run
 * before any width or height modifier short-circuits modifier variable updates during measure. Do
 * not pass a receiver modifier that already sets [widthIn] or [heightIn] (wrap in a `RemoteBox`
 * instead), because `LayoutComponent` inflation keeps only the last dimension constraint per axis.
 */
internal fun RemoteModifier.collapseWhenNot(visible: RemoteBoolean): RemoteModifier {
    visible.constantValueOrNull?.let { isVisible -> if (isVisible) return this }
    val maxBound = visible.select(COLLAPSE_UNBOUNDED_DP.rdp, 0.rdp)
    return RemoteModifier.visibility(visible.toRemoteVisibility())
        .widthIn(max = maxBound)
        .heightIn(max = maxBound)
        .clip()
        .then(this)
}

private fun RemoteBoolean.toRemoteVisibility(): RemoteEnum<RemoteVisibility> =
    RemoteEnum(
        select(RemoteVisibility.Visible.ordinal.ri, RemoteVisibility.Gone.ordinal.ri),
        enumEntries<RemoteVisibility>(),
    )
