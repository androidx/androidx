/*
 * Copyright 2024 The Android Open Source Project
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

package androidx.emoji2.emojipicker

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.graphics.drawable.LayerDrawable
import android.util.Log
import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.core.content.res.ResourcesCompat
import com.google.common.collect.ImmutableMap
import com.google.common.primitives.ImmutableIntArray

/** Emoji picker popup with multi-skintone selection panel. */
internal class EmojiPickerPopupMultiSkintoneDesign(
    override val context: Context,
    override val targetEmojiView: View,
    override val variants: List<String>,
    override val popupView: LinearLayout,
    override val emojiViewOnClickListener: View.OnClickListener,
    targetEmoji: String,
) : EmojiPickerPopupDesign() {

    private val inflater = LayoutInflater.from(context)
    private val resultRow =
        LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams =
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                )
        }

    private var selectedLeftSkintone = -1
    private var selectedRightSkintone = -1

    // Resolved once per popup: the check can run an EmojiCompat lookup, so it must not be repeated
    // for every selector cell.
    private val use3dCoupleEmojis = EmojiFontRevisionUtil.is3dCoupleEmojisEnabled()

    init {
        val triggerVariantIndex: Int = variants.indexOf(targetEmoji)
        if (triggerVariantIndex > 0) {
            selectedLeftSkintone = (triggerVariantIndex - 1) / getNumberOfColumns()
            selectedRightSkintone =
                triggerVariantIndex - selectedLeftSkintone * getNumberOfColumns() - 1
        }
    }

    override fun addRowsToPopupView() {
        for (row in 0 until getActualNumberOfRows()) {
            val rowLayout =
                LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    layoutParams =
                        LinearLayout.LayoutParams(
                            FrameLayout.LayoutParams.WRAP_CONTENT,
                            FrameLayout.LayoutParams.WRAP_CONTENT,
                        )
                }
            for (column in 0 until getNumberOfColumns()) {
                inflater.inflate(R.layout.emoji_picker_popup_image_view, rowLayout)
                val imageView = rowLayout.getChildAt(column) as ImageView
                imageView.apply {
                    layoutParams =
                        LinearLayout.LayoutParams(targetEmojiView.width, targetEmojiView.height)
                    isClickable = true
                    contentDescription = getImageContentDescription(context, row, column)
                    if (
                        (hasLeftSkintone() && row == 0 && selectedLeftSkintone == column) ||
                            (hasRightSkintone() && row == 1 && selectedRightSkintone == column)
                    ) {
                        isSelected = true
                        isClickable = false
                    }
                    setImageDrawable(getDrawableRes(context, row, column))
                    setOnClickListener {
                        var unSelectedView: View? = null
                        if (row == 0) {
                            if (hasLeftSkintone()) {
                                unSelectedView = rowLayout.getChildAt(selectedLeftSkintone)
                            }
                            selectedLeftSkintone = column
                        } else {
                            if (hasRightSkintone()) {
                                unSelectedView = rowLayout.getChildAt(selectedRightSkintone)
                            }
                            selectedRightSkintone = column
                        }
                        if (unSelectedView != null) {
                            unSelectedView.isSelected = false
                            unSelectedView.isClickable = true
                        }
                        isClickable = false
                        isSelected = true
                        processResultView()
                    }
                }
            }
            popupView.addView(rowLayout)
        }
    }

    private fun processResultView() {
        val childCount = resultRow.childCount
        if (childCount < 1 || childCount > 2) {
            Log.e(TAG, "processResultEmojiForRectangleLayout(): unexpected emoji result row size")
            return
        }
        // Remove the result emoji if it's already available. It will be available after the row is
        // inflated the first time.
        if (childCount == 2) {
            resultRow.removeViewAt(1)
        }
        if (hasLeftSkintone() && hasRightSkintone()) {
            inflater.inflate(R.layout.emoji_picker_popup_emoji_view, resultRow)
            val layout = resultRow.getChildAt(1) as LinearLayout
            layout.findViewById<EmojiView>(R.id.emoji_picker_popup_emoji_view).apply {
                willDrawVariantIndicator = false
                isClickable = true
                emoji =
                    variants[
                        selectedLeftSkintone * getNumberOfColumns() + selectedRightSkintone + 1]
                setOnClickListener(emojiViewOnClickListener)
                layoutParams =
                    LinearLayout.LayoutParams(targetEmojiView.width, targetEmojiView.height)
            }
            layout.findViewById<LinearLayout>(R.id.emoji_picker_popup_emoji_view_wrapper).apply {
                layoutParams =
                    LinearLayout.LayoutParams(
                        targetEmojiView.width * getNumberOfColumns() / 2,
                        targetEmojiView.height,
                    )
            }
        } else if (hasLeftSkintone()) {
            drawImageView(
                drawable =
                    getDrawableRes(context, /* row= */ 0, /* column= */ selectedLeftSkintone),
                applyGrayTint = false,
            )
        } else if (hasRightSkintone()) {
            drawImageView(
                drawable =
                    getDrawableRes(context, /* row= */ 1, /* column= */ selectedRightSkintone),
                applyGrayTint = false,
            )
        } else {
            val unselectedDrawable =
                if (use3dCoupleEmojis) {
                    getDoubleShadowDrawable(context)
                } else {
                    null
                }
            if (unselectedDrawable != null) {
                drawImageView(drawable = unselectedDrawable, applyGrayTint = false)
            } else {
                drawImageView(
                    drawable = getDrawableRes(context, /* row= */ 0, /* column= */ 0),
                    applyGrayTint = true,
                )
            }
        }
    }

    private fun drawImageView(drawable: Drawable?, applyGrayTint: Boolean) {
        inflater
            .inflate(R.layout.emoji_picker_popup_image_view, resultRow)
            .findViewById<ImageView>(R.id.emoji_picker_popup_image_view)
            .apply {
                layoutParams = LinearLayout.LayoutParams(0, targetEmojiView.height, 1f)
                setImageDrawable(drawable)
                if (applyGrayTint) {
                    imageTintList = ColorStateList.valueOf(Color.GRAY)
                }

                var contentDescriptionRow = selectedLeftSkintone
                var contentDescriptionColumn = selectedRightSkintone
                if (hasLeftSkintone()) {
                    contentDescriptionRow = 0
                    contentDescriptionColumn = selectedLeftSkintone
                } else if (hasRightSkintone()) {
                    contentDescriptionRow = 1
                    contentDescriptionColumn = selectedRightSkintone
                }
                contentDescription =
                    getImageContentDescription(
                        context,
                        contentDescriptionRow,
                        contentDescriptionColumn,
                    )
            }
    }

    override fun addLayoutFooter() {
        inflater.inflate(R.layout.emoji_picker_popup_emoji_view, resultRow)
        val layout = resultRow.getChildAt(0) as LinearLayout
        layout.findViewById<EmojiView>(R.id.emoji_picker_popup_emoji_view).apply {
            willDrawVariantIndicator = false
            emoji = variants[0]
            layoutParams = LinearLayout.LayoutParams(targetEmojiView.width, targetEmojiView.height)
            isClickable = true
            setOnClickListener(emojiViewOnClickListener)
        }
        layout.findViewById<LinearLayout>(R.id.emoji_picker_popup_emoji_view_wrapper).apply {
            layoutParams =
                LinearLayout.LayoutParams(
                    targetEmojiView.width * getNumberOfColumns() / 2,
                    targetEmojiView.height,
                )
        }
        processResultView()
        popupView.addView(resultRow)
    }

    override fun getNumberOfRows(): Int {
        // Add one extra row for the neutral skin tone combination
        return LAYOUT_ROWS + 1
    }

    override fun getNumberOfColumns(): Int {
        return LAYOUT_COLUMNS
    }

    private fun getActualNumberOfRows(): Int {
        return LAYOUT_ROWS
    }

    private fun hasLeftSkintone(): Boolean {
        return selectedLeftSkintone != -1
    }

    private fun hasRightSkintone(): Boolean {
        return selectedRightSkintone != -1
    }

    private fun getShadowResources(): ImmutableIntArray? {
        val masks = SKIN_TONES_EMOJI_TO_SHADOW_MASKS[variants[0]] ?: return null
        return if (EmojiFontRevisionUtil.isNotoColorEmojiFontRevisionAbove3052()) {
            masks.aboveRevision3052
        } else {
            masks.revision3052
        }
    }

    private fun getDoubleShadowDrawable(context: Context): Drawable? {
        val shadowResArray = getShadowResources()
        if (shadowResArray != null && shadowResArray.length() >= 2) {
            val shadowRight =
                ResourcesCompat.getDrawable(context.resources, shadowResArray[0], context.theme)
            val shadowLeft =
                ResourcesCompat.getDrawable(context.resources, shadowResArray[1], context.theme)
            return when {
                shadowLeft != null && shadowRight != null ->
                    LayerDrawable(arrayOf(shadowLeft, shadowRight))
                shadowLeft != null -> shadowLeft
                else -> shadowRight
            }
        }
        return null
    }

    private fun get3dCoupleEmojiDrawable(context: Context, row: Int, column: Int): Drawable? {
        val shadowResArray = getShadowResources()
        if (shadowResArray == null || row < 0 || row >= shadowResArray.length()) {
            return null
        }
        val labelIndex = column * getNumberOfColumns() + column + 1
        if (labelIndex >= variants.size) {
            return null
        }
        val sameSkinToneEmoji = variants[labelIndex]
        val shadowMask =
            ResourcesCompat.getDrawable(context.resources, shadowResArray[row], context.theme)
        val maskWidth =
            if (shadowMask != null && shadowMask.intrinsicWidth > 0) {
                shadowMask.intrinsicWidth
            } else {
                DEFAULT_3D_MASK_SIZE
            }
        val maskHeight =
            if (shadowMask != null && shadowMask.intrinsicHeight > 0) {
                shadowMask.intrinsicHeight
            } else {
                DEFAULT_3D_MASK_SIZE
            }
        val baseEmojiDrawable = EmojiTextDrawable(sameSkinToneEmoji, maskWidth, maskHeight)
        return if (shadowMask != null) {
            LayerDrawable(arrayOf(baseEmojiDrawable, shadowMask))
        } else {
            baseEmojiDrawable
        }
    }

    private fun getDrawableRes(context: Context, row: Int, column: Int): Drawable? {
        if (use3dCoupleEmojis) {
            val drawable = get3dCoupleEmojiDrawable(context, row, column)
            if (drawable != null) {
                return drawable
            }
        }
        val resArray: ImmutableIntArray? = SKIN_TONES_EMOJI_TO_RESOURCES[variants[0]]
        if (resArray != null) {
            val contextThemeWrapper = ContextThemeWrapper(context, VARIANT_STYLES[column])
            return ResourcesCompat.getDrawable(
                context.resources,
                resArray[row],
                contextThemeWrapper.getTheme(),
            )
        }
        return null
    }

    private class EmojiTextDrawable(
        private val emoji: String,
        private val intrinsicWidth: Int,
        private val intrinsicHeight: Int,
    ) : Drawable() {
        private val paint =
            Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                textAlign = Paint.Align.LEFT
            }

        // Reused across draw() calls so that drawing does not allocate.
        private val fontMetrics = Paint.FontMetrics()

        override fun getIntrinsicWidth(): Int = intrinsicWidth

        override fun getIntrinsicHeight(): Int = intrinsicHeight

        override fun draw(canvas: Canvas) {
            val viewBounds = bounds
            if (viewBounds.isEmpty) {
                return
            }
            paint.textSize = viewBounds.height() * BASE_EMOJI_SCALE
            paint.getFontMetrics(fontMetrics)
            val drawX = viewBounds.left.toFloat()
            val drawY = viewBounds.top - fontMetrics.ascent
            canvas.drawText(emoji, drawX, drawY, paint)
        }

        override fun setAlpha(alpha: Int) {
            paint.alpha = alpha
        }

        override fun setColorFilter(colorFilter: ColorFilter?) {
            paint.colorFilter = colorFilter
        }

        @Suppress("OVERRIDE_DEPRECATION") override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

        companion object {
            // Ratio between the font's embedded bitmap strike resolution (164 ppem) and the bitmap
            // size (192x192 px) in NotoColorEmoji.ttf. Setting text size to viewBounds.height() *
            // BASE_EMOJI_SCALE causes the 164 ppem strike to fill the view bounds exactly, matching
            // the vector shadow masks traced from the full 192x192 emoji canvas.
            private const val FONT_STRIKE_PPEM = 164f
            private const val FONT_BITMAP_SIZE = 192f
            const val BASE_EMOJI_SCALE = FONT_STRIKE_PPEM / FONT_BITMAP_SIZE
        }
    }

    private data class ShadowMasks(
        val revision3052: ImmutableIntArray,
        val aboveRevision3052: ImmutableIntArray,
    ) {
        companion object {
            fun of(@DrawableRes right: Int, @DrawableRes left: Int): ShadowMasks =
                of(right, left, right, left)

            fun of(
                @DrawableRes right: Int,
                @DrawableRes left: Int,
                @DrawableRes rightAbove3052: Int,
                @DrawableRes leftAbove3052: Int,
            ): ShadowMasks =
                ShadowMasks(
                    ImmutableIntArray.of(right, left),
                    ImmutableIntArray.of(rightAbove3052, leftAbove3052),
                )
        }
    }

    private fun getImageContentDescription(context: Context, row: Int, column: Int): String {
        return context.getString(
            R.string.emoji_variant_content_desc_template,
            context.getString(getSkintoneStringRes(/* isLeft= */ true, row, column)),
            context.getString(getSkintoneStringRes(/* isLeft= */ false, row, column)),
        )
    }

    @StringRes
    private fun getSkintoneStringRes(isLeft: Boolean, row: Int, column: Int): Int {
        // When there is no column, the selected position -1 will be passed in as column.
        if (column == -1) {
            return R.string.emoji_skin_tone_shadow_content_desc
        }
        return if (isLeft) {
            if (row == 0) SKIN_TONE_CONTENT_DESC_RES_IDS[column]
            else R.string.emoji_skin_tone_shadow_content_desc
        } else {
            if (row == 0) R.string.emoji_skin_tone_shadow_content_desc
            else SKIN_TONE_CONTENT_DESC_RES_IDS[column]
        }
    }

    companion object {
        private const val TAG = "MultiSkintoneDesign"
        private const val LAYOUT_ROWS = 2
        private const val LAYOUT_COLUMNS = 5
        private const val DEFAULT_3D_MASK_SIZE = 192

        private val SKIN_TONE_CONTENT_DESC_RES_IDS =
            ImmutableIntArray.of(
                R.string.emoji_skin_tone_light_content_desc,
                R.string.emoji_skin_tone_medium_light_content_desc,
                R.string.emoji_skin_tone_medium_content_desc,
                R.string.emoji_skin_tone_medium_dark_content_desc,
                R.string.emoji_skin_tone_dark_content_desc,
            )

        private val VARIANT_STYLES =
            ImmutableIntArray.of(
                R.style.EmojiSkintoneSelectorLight,
                R.style.EmojiSkintoneSelectorMediumLight,
                R.style.EmojiSkintoneSelectorMedium,
                R.style.EmojiSkintoneSelectorMediumDark,
                R.style.EmojiSkintoneSelectorDark,
            )

        /**
         * Map from emoji that use the square layout strategy with skin tone swatches or rectangle
         * strategy to their resources.
         */
        private val SKIN_TONES_EMOJI_TO_RESOURCES =
            ImmutableMap.Builder<String, ImmutableIntArray>()
                .put(
                    "🤝",
                    ImmutableIntArray.of(
                        R.drawable.handshake_skintone_shadow,
                        R.drawable.handshake_shadow_skintone,
                    ),
                )
                .put(
                    "👭",
                    ImmutableIntArray.of(
                        R.drawable.holding_women_skintone_shadow,
                        R.drawable.holding_women_shadow_skintone,
                    ),
                )
                .put(
                    "👫",
                    ImmutableIntArray.of(
                        R.drawable.holding_woman_man_skintone_shadow,
                        R.drawable.holding_woman_man_shadow_skintone,
                    ),
                )
                .put(
                    "👬",
                    ImmutableIntArray.of(
                        R.drawable.holding_men_skintone_shadow,
                        R.drawable.holding_men_shadow_skintone,
                    ),
                )
                .put(
                    "🧑‍🤝‍🧑",
                    ImmutableIntArray.of(
                        R.drawable.holding_people_skintone_shadow,
                        R.drawable.holding_people_shadow_skintone,
                    ),
                )
                .put(
                    "💏",
                    ImmutableIntArray.of(
                        R.drawable.kiss_people_skintone_shadow,
                        R.drawable.kiss_people_shadow_skintone,
                    ),
                )
                .put(
                    "👩‍❤️‍💋‍👨",
                    ImmutableIntArray.of(
                        R.drawable.kiss_woman_man_skintone_shadow,
                        R.drawable.kiss_woman_man_shadow_skintone,
                    ),
                )
                .put(
                    "👨‍❤️‍💋‍👨",
                    ImmutableIntArray.of(
                        R.drawable.kiss_men_skintone_shadow,
                        R.drawable.kiss_men_shadow_skintone,
                    ),
                )
                .put(
                    "👩‍❤️‍💋‍👩",
                    ImmutableIntArray.of(
                        R.drawable.kiss_women_skintone_shadow,
                        R.drawable.kiss_women_shadow_skintone,
                    ),
                )
                .put(
                    "💑",
                    ImmutableIntArray.of(
                        R.drawable.couple_heart_people_skintone_shadow,
                        R.drawable.couple_heart_people_shadow_skintone,
                    ),
                )
                .put(
                    "👩‍❤️‍👨",
                    ImmutableIntArray.of(
                        R.drawable.couple_heart_woman_man_skintone_shadow,
                        R.drawable.couple_heart_woman_man_shadow_skintone,
                    ),
                )
                .put(
                    "👨‍❤️‍👨",
                    ImmutableIntArray.of(
                        R.drawable.couple_heart_men_skintone_shadow,
                        R.drawable.couple_heart_men_shadow_skintone,
                    ),
                )
                .put(
                    "👩‍❤️‍👩",
                    ImmutableIntArray.of(
                        R.drawable.couple_heart_women_skintone_shadow,
                        R.drawable.couple_heart_women_shadow_skintone,
                    ),
                )
                .put(
                    "👯",
                    ImmutableIntArray.of(
                        R.drawable.bunny_dancers_people_skintone_shadow,
                        R.drawable.bunny_dancers_people_shadow_skintone,
                    ),
                )
                .put(
                    "👯‍♀️",
                    ImmutableIntArray.of(
                        R.drawable.bunny_dancers_women_skintone_shadow,
                        R.drawable.bunny_dancers_women_shadow_skintone,
                    ),
                )
                .put(
                    "👯‍♂️",
                    ImmutableIntArray.of(
                        R.drawable.bunny_dancers_men_skintone_shadow,
                        R.drawable.bunny_dancers_men_shadow_skintone,
                    ),
                )
                .put(
                    "🤼",
                    ImmutableIntArray.of(
                        R.drawable.wrestlers_people_skintone_shadow,
                        R.drawable.wrestlers_people_shadow_skintone,
                    ),
                )
                .put(
                    "🤼‍♀️",
                    ImmutableIntArray.of(
                        R.drawable.wrestlers_women_skintone_shadow,
                        R.drawable.wrestlers_women_shadow_skintone,
                    ),
                )
                .put(
                    "🤼‍♂️",
                    ImmutableIntArray.of(
                        R.drawable.wrestlers_men_skintone_shadow,
                        R.drawable.wrestlers_men_shadow_skintone,
                    ),
                )
                .buildOrThrow()

        /**
         * Map from couple emoji to their 3D [ShadowMasks] on Android 17+.
         *
         * Only the wrestlers emojis were redrawn above revision 3.052; all other couple emojis
         * share the same masks across supported font revisions.
         */
        private val SKIN_TONES_EMOJI_TO_SHADOW_MASKS =
            ImmutableMap.Builder<String, ShadowMasks>()
                .put(
                    "🤝",
                    ShadowMasks.of(
                        R.drawable.handshake_shadow_right,
                        R.drawable.handshake_shadow_left,
                    ),
                )
                .put(
                    "👭",
                    ShadowMasks.of(
                        R.drawable.holding_women_shadow_right,
                        R.drawable.holding_women_shadow_left,
                    ),
                )
                .put(
                    "👫",
                    ShadowMasks.of(
                        R.drawable.holding_woman_man_shadow_right,
                        R.drawable.holding_woman_man_shadow_left,
                    ),
                )
                .put(
                    "👬",
                    ShadowMasks.of(
                        R.drawable.holding_men_shadow_right,
                        R.drawable.holding_men_shadow_left,
                    ),
                )
                .put(
                    "🧑‍🤝‍🧑",
                    ShadowMasks.of(
                        R.drawable.holding_people_shadow_right,
                        R.drawable.holding_people_shadow_left,
                    ),
                )
                .put(
                    "💏",
                    ShadowMasks.of(
                        R.drawable.kiss_people_shadow_right,
                        R.drawable.kiss_people_shadow_left,
                    ),
                )
                .put(
                    "👩‍❤️‍💋‍👨",
                    ShadowMasks.of(
                        R.drawable.kiss_woman_man_shadow_right,
                        R.drawable.kiss_woman_man_shadow_left,
                    ),
                )
                .put(
                    "👨‍❤️‍💋‍👨",
                    ShadowMasks.of(
                        R.drawable.kiss_men_shadow_right,
                        R.drawable.kiss_men_shadow_left,
                    ),
                )
                .put(
                    "👩‍❤️‍💋‍👩",
                    ShadowMasks.of(
                        R.drawable.kiss_women_shadow_right,
                        R.drawable.kiss_women_shadow_left,
                    ),
                )
                .put(
                    "💑",
                    ShadowMasks.of(
                        R.drawable.couple_heart_people_shadow_right,
                        R.drawable.couple_heart_people_shadow_left,
                    ),
                )
                .put(
                    "👩‍❤️‍👨",
                    ShadowMasks.of(
                        R.drawable.couple_heart_woman_man_shadow_right,
                        R.drawable.couple_heart_woman_man_shadow_left,
                    ),
                )
                .put(
                    "👨‍❤️‍👨",
                    ShadowMasks.of(
                        R.drawable.couple_heart_men_shadow_right,
                        R.drawable.couple_heart_men_shadow_left,
                    ),
                )
                .put(
                    "👩‍❤️‍👩",
                    ShadowMasks.of(
                        R.drawable.couple_heart_women_shadow_right,
                        R.drawable.couple_heart_women_shadow_left,
                    ),
                )
                .put(
                    "👯",
                    ShadowMasks.of(
                        R.drawable.bunny_dancers_people_shadow_right,
                        R.drawable.bunny_dancers_people_shadow_left,
                    ),
                )
                .put(
                    "👯‍♀️",
                    ShadowMasks.of(
                        R.drawable.bunny_dancers_women_shadow_right,
                        R.drawable.bunny_dancers_women_shadow_left,
                    ),
                )
                .put(
                    "👯‍♂️",
                    ShadowMasks.of(
                        R.drawable.bunny_dancers_men_shadow_right,
                        R.drawable.bunny_dancers_men_shadow_left,
                    ),
                )
                .put(
                    "🤼",
                    ShadowMasks.of(
                        R.drawable.wrestlers_people_shadow_right,
                        R.drawable.wrestlers_people_shadow_left,
                        R.drawable.wrestlers_people_shadow_right_v2,
                        R.drawable.wrestlers_people_shadow_left_v2,
                    ),
                )
                .put(
                    "🤼‍♀️",
                    ShadowMasks.of(
                        R.drawable.wrestlers_women_shadow_right,
                        R.drawable.wrestlers_women_shadow_left,
                        R.drawable.wrestlers_women_shadow_right_v2,
                        R.drawable.wrestlers_women_shadow_left_v2,
                    ),
                )
                .put(
                    "🤼‍♂️",
                    ShadowMasks.of(
                        R.drawable.wrestlers_men_shadow_right,
                        R.drawable.wrestlers_men_shadow_left,
                        R.drawable.wrestlers_men_shadow_right_v2,
                        R.drawable.wrestlers_men_shadow_left_v2,
                    ),
                )
                .buildOrThrow()
    }
}
