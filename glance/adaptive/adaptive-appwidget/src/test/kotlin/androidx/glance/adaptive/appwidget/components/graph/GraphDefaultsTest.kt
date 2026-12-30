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

package androidx.glance.adaptive.appwidget.components.graph

import androidx.collection.floatListOf
import androidx.compose.ui.unit.dp
import androidx.glance.adaptive.core.selection.HeightTier
import androidx.glance.adaptive.core.selection.SizeTiers
import androidx.glance.adaptive.core.selection.WidthTier
import androidx.glance.adaptive.core.slots.ChartLabel
import androidx.glance.adaptive.core.slots.Graph
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4

@RunWith(JUnit4::class)
class GraphDefaultsTest {

    @Test
    fun fit_leavesOutWhatHasNoRoom() {
        val h3 = SizeTiers(WidthTier.W2, HeightTier.H3)
        fun fit(heightDp: Int, dotted: Boolean = false, icon: Int? = null) =
            GraphDefaults.fit(
                Graph(
                    values = floatListOf(1f, 2f),
                    labels = listOf("M", "T"),
                    dotted = dotted,
                    startLabel = ChartLabel("7 Day Avg", icon),
                ),
                heightDp.dp,
                h3,
                lineHeight = 15.dp,
            )

        // 12 dp of bars, then 2 + 15 dp of axis labels and 4 + 15 dp of captions.
        assertThat(fit(48)?.hasDescription).isTrue()
        assertThat(fit(47)?.hasDescription).isFalse()
        // A 16 dp icon is taller than its caption.
        assertThat(fit(48, icon = 1)?.hasDescription).isFalse()
        assertThat(fit(23)).isNotNull()
        assertThat(fit(22)).isNull()
        // A dot cannot be shorter than 12 dp.
        assertThat(fit(29, dotted = true)).isNotNull()
        assertThat(fit(28, dotted = true)).isNull()
    }

    @Test
    fun barSpacing_leavesTheDesignsBarWidths() {
        // Inside the card's 12 dp padding, for the bars each width shows.
        for ((width, bars, barWidth) in
            listOf(
                Triple(WidthTier.W2 to 176, 4, 24f),
                Triple(WidthTier.W3 to 264, 5, 36f),
                Triple(WidthTier.W4 to 352, 7, 36f),
            )) {
            val spacing = GraphDefaults.barSpacing(SizeTiers(width.first, HeightTier.H4)).value
            val room = width.second - 24 - spacing * (bars - 1)
            assertThat(room / bars).isWithin(1f).of(barWidth)
        }
    }
}
