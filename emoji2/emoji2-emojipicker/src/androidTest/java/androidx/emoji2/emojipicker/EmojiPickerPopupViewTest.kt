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

package androidx.emoji2.emojipicker

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.graphics.drawable.LayerDrawable
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.emoji2.emojipicker.EmojiFontRevisionUtil.Emoji3dFontRevision
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class EmojiPickerPopupViewTest {
    private lateinit var context: Context
    private var savedEmojiCompatLoaded: Boolean = false

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        savedEmojiCompatLoaded = EmojiPickerView.emojiCompatLoaded
        // Isolate from earlier tests (e.g. EmojiPickerViewTest) that may have marked EmojiCompat
        // loaded on older API levels where EmojiCompat replaces couple emojis.
        EmojiPickerView.emojiCompatLoaded = false
    }

    @After
    fun tearDown() {
        EmojiFontRevisionUtil.setEmoji3dFontRevisionForTesting(null)
        EmojiPickerView.emojiCompatLoaded = savedEmojiCompatLoaded
    }

    @Test
    fun testMultiSkintonePopup_drawablesLoadedForAllCoupleEmojis() {
        EmojiFontRevisionUtil.setEmoji3dFontRevisionForTesting(Emoji3dFontRevision.UNSUPPORTED)
        for (baseEmoji in COUPLE_EMOJIS) {
            val variants =
                List(26) { index -> if (index == 0) baseEmoji else "${baseEmoji}_$index" }
            val popupView =
                EmojiPickerPopupView(
                    context = context,
                    attrs = null,
                    targetEmojiView = View(context),
                    targetEmojiItem = EmojiViewItem(baseEmoji, variants),
                    emojiViewOnClickListener = {},
                )

            val container = popupView.findViewById<LinearLayout>(R.id.variant_popup)
            // 2 skin-tone selector rows + 1 result row
            assertEquals("Unexpected row count for $baseEmoji", 3, container.childCount)

            for (rowIndex in 0..1) {
                val row = container.getChildAt(rowIndex) as LinearLayout
                assertEquals("Unexpected column count for $baseEmoji", 5, row.childCount)
                for (colIndex in 0 until 5) {
                    val imageView = row.getChildAt(colIndex) as ImageView
                    assertNotNull(
                        "Missing drawable for $baseEmoji at ($rowIndex, $colIndex)",
                        imageView.drawable,
                    )
                }
            }

            // Result row should have base EmojiView + unselected preview ImageView
            val resultRow = container.getChildAt(2) as LinearLayout
            assertEquals(
                "Unexpected result row child count for $baseEmoji",
                2,
                resultRow.childCount,
            )
            val previewImage = resultRow.getChildAt(1) as ImageView
            assertNotNull("Missing preview drawable for $baseEmoji", previewImage.drawable)
            assertNotNull(
                "Expected gray tint in 2D mode for $baseEmoji",
                previewImage.imageTintList,
            )
        }
    }

    @Test
    fun testMultiSkintonePopup_3dShadowMasksLoadedForAllCoupleEmojis() {
        for (revision in
            listOf(Emoji3dFontRevision.REVISION_3052, Emoji3dFontRevision.ABOVE_REVISION_3052)) {
            EmojiFontRevisionUtil.setEmoji3dFontRevisionForTesting(revision)
            for (baseEmoji in COUPLE_EMOJIS) {
                val variants =
                    List(26) { index -> if (index == 0) baseEmoji else "${baseEmoji}_$index" }
                val popupView =
                    EmojiPickerPopupView(
                        context = context,
                        attrs = null,
                        targetEmojiView = View(context),
                        targetEmojiItem = EmojiViewItem(baseEmoji, variants),
                        emojiViewOnClickListener = {},
                    )

                val container = popupView.findViewById<LinearLayout>(R.id.variant_popup)
                assertEquals("Unexpected row count for $baseEmoji", 3, container.childCount)

                for (rowIndex in 0..1) {
                    val row = container.getChildAt(rowIndex) as LinearLayout
                    assertEquals("Unexpected column count for $baseEmoji", 5, row.childCount)
                    for (colIndex in 0 until 5) {
                        val imageView = row.getChildAt(colIndex) as ImageView
                        val drawable = imageView.drawable
                        assertTrue(
                            "Expected LayerDrawable for $baseEmoji ($revision) at ($rowIndex, $colIndex)",
                            drawable is LayerDrawable && drawable.numberOfLayers == 2,
                        )
                    }
                }

                val resultRow = container.getChildAt(2) as LinearLayout
                val previewImage = resultRow.getChildAt(1) as ImageView
                val previewDrawable = previewImage.drawable
                assertTrue(
                    "Expected 2-layer double shadow drawable for $baseEmoji ($revision)",
                    previewDrawable is LayerDrawable && previewDrawable.numberOfLayers == 2,
                )
                assertNull(
                    "Expected no tint for 3D double shadow preview for $baseEmoji",
                    previewImage.imageTintList,
                )
            }
        }
    }

    @Test
    fun testMultiSkintonePopup_3dDrawablesRenderAndWrestlersUseV2MasksAbove3052() {
        val sameSkintoneVariantsByEmoji =
            mapOf(
                "🤼" to listOf("🤼🏻", "🤼🏼", "🤼🏽", "🤼🏾", "🤼🏿"),
                "🤼‍♀️" to listOf("🤼🏻‍♀️", "🤼🏼‍♀️", "🤼🏽‍♀️", "🤼🏾‍♀️", "🤼🏿‍♀️"),
                "🤼‍♂️" to listOf("🤼🏻‍♂️", "🤼🏼‍♂️", "🤼🏽‍♂️", "🤼🏾‍♂️", "🤼🏿‍♂️"),
                "🤝" to listOf("🤝🏻", "🤝🏼", "🤝🏽", "🤝🏾", "🤝🏿"),
            )

        fun buildVariants(baseEmoji: String): List<String> {
            val diagonal = sameSkintoneVariantsByEmoji.getValue(baseEmoji)
            val variants =
                MutableList(26) { index -> if (index == 0) baseEmoji else "${baseEmoji}_$index" }
            for (col in 0 until 5) {
                variants[col * 5 + col + 1] = diagonal[col]
            }
            return variants
        }

        for (baseEmoji in listOf("🤼", "🤼‍♀️", "🤼‍♂️")) {
            val variants = buildVariants(baseEmoji)
            val v1Container =
                createPopupContainer(baseEmoji, Emoji3dFontRevision.REVISION_3052, variants)
            val v2Container =
                createPopupContainer(baseEmoji, Emoji3dFontRevision.ABOVE_REVISION_3052, variants)
            for (rowIndex in 0..1) {
                val v1Drawable =
                    ((v1Container.getChildAt(rowIndex) as LinearLayout).getChildAt(0) as ImageView)
                        .drawable as LayerDrawable
                val v2Drawable =
                    ((v2Container.getChildAt(rowIndex) as LinearLayout).getChildAt(0) as ImageView)
                        .drawable as LayerDrawable

                // Exercise EmojiTextDrawable (layer 0) directly with empty and non-empty bounds.
                val emojiTextDrawable = v2Drawable.getDrawable(0)
                val emptyBitmap = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
                emojiTextDrawable.setBounds(0, 0, 0, 0)
                emojiTextDrawable.draw(Canvas(emptyBitmap))
                assertFalse(hasNonTransparentPixel(emptyBitmap))
                assertTrue(
                    "Expected EmojiTextDrawable pixels for $baseEmoji row $rowIndex",
                    hasNonTransparentPixel(renderToBitmap(emojiTextDrawable)),
                )

                val v1MaskBitmap = renderToBitmap(v1Drawable.getDrawable(1))
                val v2MaskBitmap = renderToBitmap(v2Drawable.getDrawable(1))
                assertTrue(hasNonTransparentPixel(v1MaskBitmap))
                assertTrue(hasNonTransparentPixel(v2MaskBitmap))
                assertFalse(
                    "Expected distinct v1 and v2 shadow masks for $baseEmoji row $rowIndex",
                    v1MaskBitmap.sameAs(v2MaskBitmap),
                )
            }
        }

        // Non-wrestler couple emojis share the same masks across revisions.
        val handshakeVariants = buildVariants("🤝")
        val handshakeV1 =
            ((createPopupContainer("🤝", Emoji3dFontRevision.REVISION_3052, handshakeVariants)
                        .getChildAt(0) as LinearLayout)
                    .getChildAt(0) as ImageView)
                .drawable as LayerDrawable
        val handshakeV2 =
            ((createPopupContainer("🤝", Emoji3dFontRevision.ABOVE_REVISION_3052, handshakeVariants)
                        .getChildAt(0) as LinearLayout)
                    .getChildAt(0) as ImageView)
                .drawable as LayerDrawable
        assertTrue(
            "Expected EmojiTextDrawable pixels for 🤝",
            hasNonTransparentPixel(renderToBitmap(handshakeV2.getDrawable(0))),
        )
        assertTrue(
            renderToBitmap(handshakeV1.getDrawable(1))
                .sameAs(renderToBitmap(handshakeV2.getDrawable(1)))
        )
    }

    @Test
    fun testMultiSkintonePopup_selectingLeftAndRightSkintoneUpdatesResultEmoji() {
        val baseEmoji = "🤼‍♀️"
        val variants = List(26) { index -> if (index == 0) baseEmoji else "${baseEmoji}_$index" }

        for (revision in
            listOf(Emoji3dFontRevision.UNSUPPORTED, Emoji3dFontRevision.ABOVE_REVISION_3052)) {
            EmojiFontRevisionUtil.setEmoji3dFontRevisionForTesting(revision)
            val is3d = revision != Emoji3dFontRevision.UNSUPPORTED

            // Select left first (light, index 0), then right (medium, index 2) -> variant 3.
            val container = createPopupContainer(baseEmoji, revision, variants)
            val leftRow = container.getChildAt(0) as LinearLayout
            val rightRow = container.getChildAt(1) as LinearLayout
            val resultRow = container.getChildAt(2) as LinearLayout

            leftRow.getChildAt(0).performClick()
            val leftPreview = resultRow.getChildAt(1) as ImageView
            assertNotNull(leftPreview.drawable)
            if (is3d) {
                assertTrue(leftPreview.drawable is LayerDrawable)
                assertNull(leftPreview.imageTintList)
            }

            rightRow.getChildAt(2).performClick()
            val resultWrapper = resultRow.getChildAt(1) as LinearLayout
            val resultEmojiView =
                resultWrapper.findViewById<EmojiView>(R.id.emoji_picker_popup_emoji_view)
            assertEquals(variants[3], resultEmojiView.emoji.toString())

            // Select right first (dark, index 4), then left (medium-light, index 1) -> variant 10.
            val container2 = createPopupContainer(baseEmoji, revision, variants)
            val leftRow2 = container2.getChildAt(0) as LinearLayout
            val rightRow2 = container2.getChildAt(1) as LinearLayout
            val resultRow2 = container2.getChildAt(2) as LinearLayout

            rightRow2.getChildAt(4).performClick()
            val rightPreview = resultRow2.getChildAt(1) as ImageView
            assertNotNull(rightPreview.drawable)
            if (is3d) {
                assertTrue(rightPreview.drawable is LayerDrawable)
                assertNull(rightPreview.imageTintList)
            }

            leftRow2.getChildAt(1).performClick()
            val resultWrapper2 = resultRow2.getChildAt(1) as LinearLayout
            val resultEmojiView2 =
                resultWrapper2.findViewById<EmojiView>(R.id.emoji_picker_popup_emoji_view)
            assertEquals(variants[10], resultEmojiView2.emoji.toString())
        }
    }

    private fun createPopupContainer(
        baseEmoji: String,
        revision: Emoji3dFontRevision,
        variants: List<String> =
            List(26) { index -> if (index == 0) baseEmoji else "${baseEmoji}_$index" },
    ): LinearLayout {
        EmojiFontRevisionUtil.setEmoji3dFontRevisionForTesting(revision)
        val popupView =
            EmojiPickerPopupView(
                context = context,
                attrs = null,
                targetEmojiView = View(context),
                targetEmojiItem = EmojiViewItem(baseEmoji, variants),
                emojiViewOnClickListener = {},
            )
        return popupView.findViewById(R.id.variant_popup)
    }

    private fun renderToBitmap(drawable: Drawable, size: Int = 64): Bitmap {
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawable.setBounds(0, 0, size, size)
        drawable.draw(canvas)
        return bitmap
    }

    private fun hasNonTransparentPixel(bitmap: Bitmap): Boolean {
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        return pixels.any { (it ushr 24) != 0 }
    }

    companion object {
        private val COUPLE_EMOJIS =
            listOf(
                "🤝",
                "👭",
                "👫",
                "👬",
                "🧑‍🤝‍🧑",
                "💏",
                "👩‍❤️‍💋‍👨",
                "👨‍❤️‍💋‍👨",
                "👩‍❤️‍💋‍👩",
                "💑",
                "👩‍❤️‍👨",
                "👨‍❤️‍👨",
                "👩‍❤️‍👩",
                "👯",
                "👯‍♀️",
                "👯‍♂️",
                "🤼",
                "🤼‍♀️",
                "🤼‍♂️",
            )
    }
}
