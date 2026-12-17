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

package androidx.compose.ui.text.font

import android.content.Context
import android.graphics.Typeface
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4
import org.mockito.kotlin.mock

@RunWith(JUnit4::class)
class AndroidTypefaceFontHostTest {

    @Test
    fun defaultValues_normalWeightNormalStyleBlocking() {
        val typeface = mock<Typeface>()
        val font = Font(typeface)

        assertThat(font.weight).isEqualTo(FontWeight.Normal)
        assertThat(font.style).isEqualTo(FontStyle.Normal)
        assertThat(font.loadingStrategy).isEqualTo(FontLoadingStrategy.Blocking)
    }

    @Test
    fun loadBlocking_returnsSameTypefaceInstance() {
        val typeface = mock<Typeface>()
        val context = mock<Context>()
        val font = Font(typeface) as AndroidFont

        assertThat(font.typefaceLoader.loadBlocking(context, font)).isSameInstanceAs(typeface)
    }

    @Test
    fun equalsAndHashCode_dependOnTypefaceWeightAndStyle() {
        val typefaceA = mock<Typeface>()
        val typefaceB = mock<Typeface>()

        val baseline = Font(typefaceA, FontWeight.Medium, FontStyle.Italic)
        val equal = Font(typefaceA, FontWeight.Medium, FontStyle.Italic)
        val diffTypeface = Font(typefaceB, FontWeight.Medium, FontStyle.Italic)
        val diffWeight = Font(typefaceA, FontWeight.Bold, FontStyle.Italic)
        val diffStyle = Font(typefaceA, FontWeight.Medium, FontStyle.Normal)

        assertThat(baseline).isEqualTo(equal)
        assertThat(baseline.hashCode()).isEqualTo(equal.hashCode())
        assertThat(baseline).isNotEqualTo(diffTypeface)
        assertThat(baseline).isNotEqualTo(diffWeight)
        assertThat(baseline).isNotEqualTo(diffStyle)
    }

    @Test
    fun toFontFamily_wrapsFontInFontListFontFamily() {
        val typeface = mock<Typeface>()
        val font = Font(typeface)

        val family = font.toFontFamily() as FontListFontFamily
        assertThat(family).containsExactly(font)
        assertThat(FontFamily(Font(typeface))).isEqualTo(FontFamily(Font(typeface)))
    }
}
