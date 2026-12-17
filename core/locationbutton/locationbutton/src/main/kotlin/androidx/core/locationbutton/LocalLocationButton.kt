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

package androidx.core.locationbutton

import android.app.permissionui.LocationButtonSession
import android.content.Context
import android.content.res.Configuration
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Build
import android.os.LocaleList
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.accessibility.AccessibilityEvent
import androidx.appcompat.view.ContextThemeWrapper
import androidx.appcompat.widget.AppCompatButton
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.DrawableCompat
import kotlin.math.ceil
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * This button acts as a fallback on older platform where the System (remotely) rendered button is
 * unavailable. To ensure a seamless user experience, this class replicates Jetpack Compose's
 * Material 3 Expressive Button layout behaviors, including:
 * - Token-based dynamic scaling
 * - Flexbox-style Row centering for icon + text clusters
 * - A smaller corner radius while pressed
 * - Precise M3 typography tracking and weight adjustments
 */
internal class LocalLocationButton
@JvmOverloads
constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = android.R.attr.buttonStyle,
) : AppCompatButton(createAppCompatThemeContext(context), attrs, defStyleAttr) {
    // Style attributes from the host wrapper.
    private var textType = -1
    private var iconTint = 0
    private var backgroundColor = 0
    private var textColor = 0
    private var cornerRadius = -1f
    private var strokeColor = 0
    private var strokeWidth = 0
    private var pressedCornerRadius = -1f

    private var backgroundDrawable: StateListDrawable? = null
    private var iconDrawable: Drawable? = null
    private var isConfigDirty = true
    private var locales: LocaleList = LocaleList.getEmptyLocaleList()

    // Internal cache of the resolved corner radiuses after applying M3 Expressive tokens.
    // These are dynamically calculated during measurement and used to build the background.
    private var resolvedCornerRadius = -1f
    private var resolvedPressedCornerRadius = -1f

    // Internal cache of the last applied hardware metrics to prevent redundant layout requests
    private var textSizeSp = -1f
    private var leadingSpace = -1
    private var trailingSpace = -1
    private var iconSize = -1

    // How much wider the system button's label is than TextView measures it, in pixels.
    private var textWidthAllowance = 0

    init {
        // Clear the platform button style's minimum height once so onMeasure can apply the
        // rounded 48 dp wrap_content minimum and smaller exact heights without calling
        // setMinimumHeight/setMinHeight during measurement.
        minimumHeight = 0
        minHeight = 0
    }

    fun configure(
        textType: Int,
        backgroundColor: Int,
        textColor: Int,
        iconTint: Int,
        cornerRadius: Float,
        strokeColor: Int,
        strokeWidth: Int,
        pressedCornerRadius: Float,
        maxLines: Int,
        textAllCaps: Boolean,
        includeFontPadding: Boolean,
        locales: LocaleList,
    ) {
        val localesChanged = this.locales != locales
        if (localesChanged) {
            this.locales = locales
        }

        val textChanged = this.textType != textType || localesChanged
        // The corner radii are resolved when measuring, so changing one needs a layout pass.
        val shapeChanged =
            this.cornerRadius != cornerRadius || this.pressedCornerRadius != pressedCornerRadius
        // Check if background or shape metrics have changed to trigger a drawable rebuild
        val visualChanged =
            (this.backgroundColor != backgroundColor ||
                this.cornerRadius != cornerRadius ||
                this.strokeColor != strokeColor ||
                this.strokeWidth != strokeWidth ||
                this.pressedCornerRadius != pressedCornerRadius ||
                this.iconTint != iconTint)

        if (visualChanged) {
            isConfigDirty = true
            this.iconTint = iconTint
            this.backgroundColor = backgroundColor
            this.cornerRadius = cornerRadius
            this.strokeColor = strokeColor

            val maxStrokeWidth =
                (MAX_STROKE_WIDTH_DP * resources.displayMetrics.density).roundToInt()
            this.strokeWidth = if (strokeWidth > maxStrokeWidth) maxStrokeWidth else strokeWidth

            this.pressedCornerRadius = pressedCornerRadius
        }

        if (maxLines != -1) {
            this.maxLines = maxLines
        }
        this.isAllCaps = textAllCaps
        this.includeFontPadding = includeFontPadding

        if (textChanged) {
            text = getTextForType(textType)
            this.textType = textType
        }

        if (this.textColor != textColor) {
            setTextColor(textColor)
            this.textColor = textColor
        }

        if (iconDrawable == null) {
            val d = ContextCompat.getDrawable(context, R.drawable.ic_location_button_my_location)
            iconDrawable = d?.let { DrawableCompat.wrap(it).mutate() }
        }
        if (visualChanged) {
            iconDrawable?.let { DrawableCompat.setTint(it, iconTint) }
            updateBackgroundIfDirty()
        }

        if (textChanged || shapeChanged || !isLaidOut) {
            requestLayout()
        } else if (visualChanged) {
            invalidate()
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration?) {
        super.onConfigurationChanged(newConfig)
        text = getTextForType(textType)
    }

    override fun findViewsWithText(
        outViews: ArrayList<View>,
        searched: CharSequence?,
        flags: Int,
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN) {
            return
        }
        super.findViewsWithText(outViews, searched, flags)
        if (outViews.remove(this)) {
            val parentView = parent as? View
            if (parentView != null && parentView !in outViews) {
                outViews.add(parentView)
            }
        }
    }

    override fun dispatchPopulateAccessibilityEvent(event: AccessibilityEvent?): Boolean = false

    override fun sendAccessibilityEventUnchecked(event: AccessibilityEvent?) {
        // TextView.sendAccessibilityEventUnchecked drops TYPE_VIEW_SCROLLED from internal text
        // scrolling; keep that filter since we forward to the parent instead of calling super.
        if (
            Build.VERSION.SDK_INT < Build.VERSION_CODES.CINNAMON_BUN &&
                event != null &&
                event.eventType != AccessibilityEvent.TYPE_VIEW_SCROLLED
        ) {
            (parent as? View)?.sendAccessibilityEventUnchecked(event)
        }
    }

    private fun updateBackgroundIfDirty() {
        if (!isConfigDirty && backgroundDrawable != null) return

        val defaultDrawable =
            GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = this@LocalLocationButton.resolvedCornerRadius
                setColor(backgroundColor)
                if (strokeWidth > 0) setStroke(strokeWidth, strokeColor)
            }

        backgroundDrawable =
            StateListDrawable().apply {
                // Apply M3 Expressive pressed-state shape morphing if requested
                if (
                    resolvedPressedCornerRadius >= 0f &&
                        resolvedPressedCornerRadius != resolvedCornerRadius
                ) {
                    val pressedDrawable =
                        GradientDrawable().apply {
                            shape = GradientDrawable.RECTANGLE
                            cornerRadius = resolvedPressedCornerRadius
                            setColor(backgroundColor)
                            if (strokeWidth > 0) setStroke(strokeWidth, strokeColor)
                        }
                    addState(intArrayOf(android.R.attr.state_pressed), pressedDrawable)
                }
                addState(intArrayOf(), defaultDrawable)
            }

        // GradientDrawable draws its stroke inside its bounds, like the system button's border,
        // but insets its fill by half the stroke width.
        // Don't inset the background: View would use the insets as its padding.
        background = backgroundDrawable
        isConfigDirty = false
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val heightMode = MeasureSpec.getMode(heightMeasureSpec)
        val heightSize = MeasureSpec.getSize(heightMeasureSpec)
        val widthMode = MeasureSpec.getMode(widthMeasureSpec)
        val widthSize = MeasureSpec.getSize(widthMeasureSpec)

        val density = resources.displayMetrics.density
        // A wrap_content button is at least 48 dp high. Round it like the system button, which
        // picks its tokens from the height it gets.
        val minTouchTargetHeight = (MIN_HEIGHT_DP * density).roundToInt()
        // Calculate width and height for M3 button tokens and styles (Small, Medium, Large etc)
        val referenceHeight =
            when (heightMode) {
                MeasureSpec.EXACTLY -> heightSize
                MeasureSpec.AT_MOST -> min(heightSize, minTouchTargetHeight)
                else -> minTouchTargetHeight
            }
        val referenceWidth =
            when (widthMode) {
                MeasureSpec.UNSPECIFIED -> Int.MAX_VALUE
                else -> widthSize
            }

        applyM3ExpressiveStyle(referenceWidth, referenceHeight, widthMode, density)

        super.onMeasure(widthMeasureSpec, heightMeasureSpec)

        // Be as wide as the system button, which lays letter-spaced text out a pixel wider than
        // TextView measures it, and at least 48 dp high when wrapping content.
        val resolvedWidth =
            if (widthMode != MeasureSpec.EXACTLY && textWidthAllowance > 0) {
                resolveSize(measuredWidth + textWidthAllowance, widthMeasureSpec)
            } else {
                measuredWidthAndState
            }
        val resolvedHeight =
            if (heightMode != MeasureSpec.EXACTLY) {
                resolveSize(maxOf(measuredHeight, minTouchTargetHeight), heightMeasureSpec)
            } else {
                measuredHeightAndState
            }
        setMeasuredDimension(resolvedWidth, resolvedHeight)
    }

    /**
     * Translates exact pixel constraints into M3 Expressive design tokens.
     *
     * This method precisely mimics the Jetpack Compose rendering logic used by the remote SystemUI
     * button. By achieving 1:1 visual parity, we ensure a seamless user experience with no
     * flickering when the local fallback is replaced by the remotely rendered button.
     *
     * Uses a Guarded Mutation pattern to apply these properties only if they differ from the
     * currently applied state, preventing redundant layout requests and infinite loops.
     */
    private fun applyM3ExpressiveStyle(
        referenceWidth: Int,
        referenceHeight: Int,
        widthMode: Int,
        density: Float,
    ) {
        val referenceWidthDp = referenceWidth / density
        val referenceHeightDp = referenceHeight / density
        // The smallest dimension dictates the button's scale tier
        val smallestDimensionDp = min(referenceWidthDp, referenceHeightDp)
        val tokens = ButtonDefaults.tokensFor(smallestDimensionDp)

        val typography = tokens.typography
        if (typeface != typography.typeface) {
            typeface = typography.typeface
        }
        val requiredTextSizeSp = typography.fontSizeSp
        // only set text size if it has changed to avoid redundant requestLayout()
        if (textSizeSp != requiredTextSizeSp) {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, requiredTextSizeSp)
            textSizeSp = requiredTextSizeSp
        }
        // Compose converts the letter spacing from sp with the font scale, which isn't linear on
        // API 34 and higher, and divides it by the text size. Do the same, so that the label is as
        // wide as the system button's at large font sizes too.
        val requiredLetterSpacing =
            TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_SP,
                typography.letterSpacingSp,
                resources.displayMetrics,
            ) / textSize
        if (letterSpacing != requiredLetterSpacing) {
            letterSpacing = requiredLetterSpacing
        }

        // Use ceil() to prevent sub-pixel rounding jitter that can cause text wrapping
        val measuredTextWidth =
            if (text.isEmpty()) 0 else ceil(paint.measureText(text, 0, text.length)).toInt()
        // Compose, which draws the system button, widens letter-spaced text by half a pixel before
        // rounding it up, so that the text doesn't wrap (b/173574230). Match its width.
        val textWidth =
            if (measuredTextWidth > 0 && letterSpacing != 0f) {
                ceil(measuredTextWidth + LETTER_SPACING_EXTRA_WIDTH_PX).toInt()
            } else {
                measuredTextWidth
            }
        textWidthAllowance = textWidth - measuredTextWidth
        // Round like Compose's roundToPx(), so that each size matches the system button's.
        val targetIconSize = (tokens.iconSizeDp * density).roundToInt()
        // Only add spacing if there is actually text to separate from the icon
        val targetIconSpace =
            if (text.isEmpty()) 0 else (tokens.iconLabelSpaceDp * density).roundToInt()
        val contentWidth = targetIconSize + targetIconSpace + textWidth

        val defaultLeadingSpace = (tokens.leadingSpaceDp * density).roundToInt()
        val defaultTrailingSpace = (tokens.trailingSpaceDp * density).roundToInt()
        val contentBlockWidth = defaultLeadingSpace + contentWidth + defaultTrailingSpace

        val finalLeadingSpace: Int
        val finalTrailingSpace: Int
        val requiredGravity: Int

        if (referenceWidthDp <= MIN_HEIGHT_DP) {
            finalLeadingSpace = ((referenceWidth - targetIconSize) / 2f).toInt()
            // Leave no room for the label, as the system button does.
            finalTrailingSpace =
                maxOf(0, referenceWidth - finalLeadingSpace - targetIconSize - targetIconSpace)
            requiredGravity = Gravity.START or Gravity.CENTER_VERTICAL
        } else if (widthMode == MeasureSpec.EXACTLY) {
            finalLeadingSpace =
                maxOf(defaultLeadingSpace, ((referenceWidth - contentWidth) / 2f).toInt())
            finalTrailingSpace = 0
            requiredGravity = Gravity.START or Gravity.CENTER_VERTICAL
        } else {
            finalLeadingSpace = defaultLeadingSpace
            finalTrailingSpace = defaultTrailingSpace
            requiredGravity =
                if (contentBlockWidth > referenceWidth) {
                    Gravity.START or Gravity.CENTER_VERTICAL
                } else {
                    Gravity.CENTER
                }
        }

        if (gravity != requiredGravity) {
            gravity = requiredGravity
        }

        if (this.iconSize != targetIconSize) {
            iconDrawable?.let {
                it.setBounds(0, 0, targetIconSize, targetIconSize)
                setCompoundDrawablesRelative(null, null, null, null)
                setCompoundDrawablesRelative(it, null, null, null)
            }
            this.iconSize = targetIconSize
        }
        if (compoundDrawablePadding != targetIconSpace) {
            compoundDrawablePadding = targetIconSpace
        }

        // No vertical padding, like the system button: it would clip large text. The
        // CENTER_VERTICAL gravity centers the text instead.
        if (this.leadingSpace != finalLeadingSpace || this.trailingSpace != finalTrailingSpace) {
            setPaddingRelative(finalLeadingSpace, 0, finalTrailingSpace, 0)
            this.leadingSpace = finalLeadingSpace
            this.trailingSpace = finalTrailingSpace
        }

        // Resolve corner radiuses dynamically if they were not explicitly set
        val targetCornerRadius = if (cornerRadius >= 0f) cornerRadius else referenceHeight / 2f
        val targetPressedCornerRadius =
            if (pressedCornerRadius >= 0f) pressedCornerRadius
            else ButtonDefaults.pressedCornerRadiusDpFor(smallestDimensionDp) * density

        if (
            resolvedCornerRadius != targetCornerRadius ||
                resolvedPressedCornerRadius != targetPressedCornerRadius
        ) {
            resolvedCornerRadius = targetCornerRadius
            resolvedPressedCornerRadius = targetPressedCornerRadius
            isConfigDirty = true
            updateBackgroundIfDirty()
        }
    }

    private fun getTextForType(textType: Int): String {
        val resId =
            when (textType) {
                LocationButtonSession.TEXT_TYPE_PRECISE_LOCATION ->
                    R.string.location_button_precise_location
                LocationButtonSession.TEXT_TYPE_USE_PRECISE_LOCATION ->
                    R.string.location_button_use_precise_location
                LocationButtonSession.TEXT_TYPE_SHARE_PRECISE_LOCATION ->
                    R.string.location_button_share_precise_location
                LocationButtonSession.TEXT_TYPE_NEAR_MY_PRECISE_LOCATION ->
                    R.string.location_button_near_my_precise_location
                LocationButtonSession.TEXT_TYPE_NEAR_YOUR_PRECISE_LOCATION ->
                    R.string.location_button_near_your_precise_location
                else -> return ""
            }

        val currentLocales = locales
        if (currentLocales.isEmpty || currentLocales == context.resources.configuration.locales) {
            return context.getString(resId)
        }

        val config = Configuration(context.resources.configuration)
        config.setLocales(currentLocales)
        return context.createConfigurationContext(config).getString(resId)
    }

    companion object {
        private fun createAppCompatThemeContext(context: Context): Context {
            return ContextThemeWrapper(context, androidx.appcompat.R.style.Theme_AppCompat)
        }

        private const val MIN_HEIGHT_DP = 48f
        private const val MAX_STROKE_WIDTH_DP = 3f
        // What Compose's LayoutIntrinsics adds to the width of letter-spaced text.
        private const val LETTER_SPACING_EXTRA_WIDTH_PX = 0.5f
    }
}

// ============================================================================
// MATERIAL 3 EXPRESSIVE TOKENS
// ============================================================================
// These tokens map to frameworks/support/compose/material3/.../tokens/, except the ExtraSmall
// padding and icon spacing: the system button uses the values in material3's ButtonDefaults.

/** Standardized M3 Typography scale parameters. */
private data class TypographyTokens(
    val fontSizeSp: Float,
    val lineHeightSp: Float,
    val letterSpacingSp: Float,
    val typeface: Typeface,
)

private object TypographyScale {
    val LabelLarge =
        TypographyTokens(
            fontSizeSp = 14f,
            lineHeightSp = 20f,
            letterSpacingSp = 0.1f,
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL),
        )
    val TitleMedium =
        TypographyTokens(
            fontSizeSp = 16f,
            lineHeightSp = 24f,
            letterSpacingSp = 0.2f,
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL),
        )
    val HeadlineSmall =
        TypographyTokens(
            fontSizeSp = 24f,
            lineHeightSp = 32f,
            letterSpacingSp = 0f,
            typeface =
                Typeface.create(
                    "sans-serif",
                    Typeface.NORMAL,
                ), // Headline uses Regular (400) weight
        )
}

/** Encapsulates layout dimensions required to draw an M3 button. */
private data class ButtonTokens(
    val containerHeightDp: Float,
    val typography: TypographyTokens,
    val iconSizeDp: Float,
    val iconLabelSpaceDp: Float,
    val leadingSpaceDp: Float,
    val trailingSpaceDp: Float,
    val pressedCornerRadiusDp: Float,
)

/** Threshold mapping to determine the correct M3 Expressive layout tier. */
private object ButtonDefaults {

    private val ExtraSmall =
        ButtonTokens(
            containerHeightDp = 32f,
            typography = TypographyScale.LabelLarge,
            iconSizeDp = 20f,
            iconLabelSpaceDp = 4f,
            leadingSpaceDp = 12f,
            trailingSpaceDp = 12f,
            pressedCornerRadiusDp = 8f,
        )

    private val Small =
        ButtonTokens(
            containerHeightDp = 40f,
            typography = TypographyScale.LabelLarge,
            iconSizeDp = 20f,
            iconLabelSpaceDp = 8f,
            leadingSpaceDp = 16f,
            trailingSpaceDp = 16f,
            pressedCornerRadiusDp = 8f,
        )

    private val Medium =
        ButtonTokens(
            containerHeightDp = 56f,
            typography = TypographyScale.TitleMedium,
            iconSizeDp = 24f,
            iconLabelSpaceDp = 8f,
            leadingSpaceDp = 24f,
            trailingSpaceDp = 24f,
            pressedCornerRadiusDp = 12f,
        )

    private val Large =
        ButtonTokens(
            containerHeightDp = 96f,
            typography = TypographyScale.HeadlineSmall,
            iconSizeDp = 32f,
            iconLabelSpaceDp = 12f,
            leadingSpaceDp = 48f,
            trailingSpaceDp = 48f,
            pressedCornerRadiusDp = 16f,
        )

    private val ExtraLarge =
        ButtonTokens(
            containerHeightDp = 136f,
            typography = TypographyScale.HeadlineSmall,
            iconSizeDp = 40f,
            iconLabelSpaceDp = 16f,
            leadingSpaceDp = 64f,
            trailingSpaceDp = 64f,
            pressedCornerRadiusDp = 16f,
        )

    /** Translates the available reference height into the appropriate sizing tier. */
    fun tokensFor(referenceHeightDp: Float): ButtonTokens {
        return when {
            referenceHeightDp < 40f -> ExtraSmall
            referenceHeightDp < 56f -> Small
            referenceHeightDp < 96f -> Medium
            referenceHeightDp < 136f -> Large
            else -> ExtraLarge
        }
    }

    /**
     * Picks the pressed corner radius like Compose's ButtonDefaults.shapesFor(), which the system
     * button uses: it switches sizes halfway between their container heights.
     */
    fun pressedCornerRadiusDpFor(referenceHeightDp: Float): Float {
        val tokens =
            when {
                referenceHeightDp <= midpoint(ExtraSmall, Small) -> ExtraSmall
                referenceHeightDp <= midpoint(Small, Medium) -> Small
                referenceHeightDp <= midpoint(Medium, Large) -> Medium
                referenceHeightDp <= midpoint(Large, ExtraLarge) -> Large
                else -> ExtraLarge
            }
        return tokens.pressedCornerRadiusDp
    }

    private fun midpoint(smaller: ButtonTokens, larger: ButtonTokens): Float =
        (smaller.containerHeightDp + larger.containerHeightDp) / 2
}
