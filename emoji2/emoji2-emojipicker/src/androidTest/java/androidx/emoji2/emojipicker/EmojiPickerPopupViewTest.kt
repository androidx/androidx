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
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class EmojiPickerPopupViewTest {
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
    }

    @Test
    fun testMultiSkintonePopup_drawablesLoadedForAllCoupleEmojis() {
        val coupleEmojis =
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

        for (baseEmoji in coupleEmojis) {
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
        }
    }

    @Test
    fun testMultiSkintonePopup_selectingLeftAndRightSkintoneUpdatesResultEmoji() {
        val baseEmoji = "🤼‍♀️"
        val variants = List(26) { index -> if (index == 0) baseEmoji else "${baseEmoji}_$index" }
        val popupView =
            EmojiPickerPopupView(
                context = context,
                attrs = null,
                targetEmojiView = View(context),
                targetEmojiItem = EmojiViewItem(baseEmoji, variants),
                emojiViewOnClickListener = {},
            )

        val container = popupView.findViewById<LinearLayout>(R.id.variant_popup)
        val leftRow = container.getChildAt(0) as LinearLayout
        val rightRow = container.getChildAt(1) as LinearLayout
        val resultRow = container.getChildAt(2) as LinearLayout

        // Select light (index 0) on left and medium (index 2) on right
        // Expected variant index: 0 * 5 + 2 + 1 = 3
        leftRow.getChildAt(0).performClick()
        assertNotNull((resultRow.getChildAt(1) as ImageView).drawable)

        rightRow.getChildAt(2).performClick()
        val resultWrapper = resultRow.getChildAt(1) as LinearLayout
        val resultEmojiView =
            resultWrapper.findViewById<EmojiView>(R.id.emoji_picker_popup_emoji_view)
        assertEquals(variants[3], resultEmojiView.emoji.toString())
    }
}
