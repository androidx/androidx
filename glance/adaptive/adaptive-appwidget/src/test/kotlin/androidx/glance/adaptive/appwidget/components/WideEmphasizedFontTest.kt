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

import android.content.Context
import android.util.DisplayMetrics
import android.util.TypedValue
import androidx.compose.ui.unit.sp
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Config.TARGET_SDK])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WideEmphasizedFontTest {

    private val font = WideEmphasizedFont.Default

    @Test
    fun fitTextSizeDp_keepsTheSizeOfAValueThatFits() {
        assertThat(fit("11K")).isEqualTo(20f)
    }

    @Test
    fun fitTextSizeDp_growsWithTheFontScaleWhileThereIsRoom() {
        assertThat(fit("48", maxDiagonalDp = 200f, fontScale = 1.3f)).isGreaterThan(20f)
    }

    @Test
    fun fitTextSizeDp_shrinksAValueToItsWidth() {
        val fitted = fit("100K", maxWidthDp = 40f)

        assertThat(fitted).isLessThan(20f)
        assertThat(fit("100K", maxWidthDp = 40f, fontScale = 2f)).isWithin(0.01f).of(fitted)
    }

    @Test
    fun fitTextSizeDp_keepsAScaledShortValueAndItsGlyphInTheRing() {
        val withoutGlyph = fit("48", glyphSizeDp = 0f, fontScale = 2f)
        val withGlyph = fit("48", fontScale = 2f)

        assertThat(withGlyph).isLessThan(withoutGlyph)
        assertThat(16f + withGlyph).isLessThan(65f)
    }

    @Test
    fun fitTextSizeDp_stopsShrinkingALongValue() {
        assertThat(fit("Morning Run", maxWidthDp = 10f)).isWithin(0.01f).of(12f)
        assertThat(fit("Morning Run", maxWidthDp = 10f, fontScale = 2f)).isWithin(0.01f).of(12f)
    }

    @Test
    fun fitTextSizeDp_neverEnlargesASmallFontScale() {
        assertThat(fit("Morning Run", maxWidthDp = 10f, fontScale = 0.5f)).isWithin(0.01f).of(10f)
    }

    @Test
    fun dpToSp_undoesTheFontScale() {
        for (fontScale in listOf(0.85f, 1f, 1.3f, 1.5f, 2f)) {
            val metrics = metrics(fontScale)
            val px =
                TypedValue.applyDimension(
                    TypedValue.COMPLEX_UNIT_SP,
                    dpToSp(18f, metrics),
                    metrics,
                )
            assertThat(px / metrics.density).isWithin(0.05f).of(18f)
        }
    }

    private fun fit(
        text: String,
        maxWidthDp: Float = 100f,
        glyphSizeDp: Float = 16f,
        maxDiagonalDp: Float = 65f,
        fontScale: Float = 1f,
    ): Float =
        font.fitTextSizeDp(
            text = text,
            fontSize = 20.sp,
            maxWidthDp = maxWidthDp,
            glyphSizeDp = glyphSizeDp,
            maxDiagonalDp = maxDiagonalDp,
            metrics = metrics(fontScale),
        )

    private fun metrics(fontScale: Float): DisplayMetrics =
        ApplicationProvider.getApplicationContext<Context>()
            .withFontScale(fontScale)
            .resources
            .displayMetrics
}
