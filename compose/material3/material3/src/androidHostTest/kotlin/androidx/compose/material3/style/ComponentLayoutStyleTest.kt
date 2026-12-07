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

@file:OptIn(ExperimentalFoundationStyleApi::class)

package androidx.compose.material3.style

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.style.ExperimentalFoundationStyleApi
import androidx.compose.foundation.style.ProvidableStyleProperty
import androidx.compose.foundation.style.StyleProperty
import androidx.compose.runtime.CompositionLocal
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4

@RunWith(JUnit4::class)
class ComponentLayoutStyleTest {

    @Test
    fun sizeBoundProperties_lerp() {
        for (property in
            listOf(MinWidthProperty, MaxWidthProperty, MinHeightProperty, MaxHeightProperty)) {
            assertThat(property.lerp(100.dp, 200.dp, 0.5f)).isEqualTo(150.dp)
            assertThat(property.lerp(Dp.Unspecified, 200.dp, 0.25f)).isEqualTo(Dp.Unspecified)
            assertThat(property.lerp(Dp.Unspecified, 200.dp, 0.5f)).isEqualTo(200.dp)
            assertThat(property.lerp(200.dp, Dp.Unspecified, 0.25f)).isEqualTo(200.dp)
            assertThat(property.lerp(200.dp, Dp.Unspecified, 0.5f)).isEqualTo(Dp.Unspecified)
            assertThat(property.lerp(Dp.Unspecified, Dp.Unspecified, 0.5f))
                .isEqualTo(Dp.Unspecified)
            assertThat(property.lerp(100.dp, Dp.Infinity, 0.25f)).isEqualTo(100.dp)
            assertThat(property.lerp(100.dp, Dp.Infinity, 0.5f)).isEqualTo(Dp.Infinity)
            assertThat(property.lerp(Dp.Infinity, 100.dp, 0.25f)).isEqualTo(Dp.Infinity)
            assertThat(property.lerp(Dp.Infinity, 100.dp, 0.5f)).isEqualTo(100.dp)
            assertThat(property.lerp((-10).dp, 100.dp, 0.5f)).isEqualTo(50.dp)
        }
    }

    @Test
    fun externalPadding_all_setsAllEdges() {
        val scope = FakeComponentLayoutStyleScope()
        scope.externalPadding(12.dp)
        assertThat(scope.provided)
            .containsExactly(
                ExternalPaddingStartProperty,
                12.dp,
                ExternalPaddingEndProperty,
                12.dp,
                ExternalPaddingTopProperty,
                12.dp,
                ExternalPaddingBottomProperty,
                12.dp,
            )

        val namedScope = FakeComponentLayoutStyleScope()
        namedScope.externalPadding(all = 8.dp)
        assertThat(namedScope.provided)
            .containsExactly(
                ExternalPaddingStartProperty,
                8.dp,
                ExternalPaddingEndProperty,
                8.dp,
                ExternalPaddingTopProperty,
                8.dp,
                ExternalPaddingBottomProperty,
                8.dp,
            )
    }

    @Test
    fun externalPadding_horizontalAndVertical_skipsUnspecifiedEdges() {
        val horizontalOnly = FakeComponentLayoutStyleScope()
        horizontalOnly.externalPadding(horizontal = 10.dp)
        assertThat(horizontalOnly.provided)
            .containsExactly(ExternalPaddingStartProperty, 10.dp, ExternalPaddingEndProperty, 10.dp)

        val verticalOnly = FakeComponentLayoutStyleScope()
        verticalOnly.externalPadding(vertical = 14.dp)
        assertThat(verticalOnly.provided)
            .containsExactly(
                ExternalPaddingTopProperty,
                14.dp,
                ExternalPaddingBottomProperty,
                14.dp,
            )

        val both = FakeComponentLayoutStyleScope()
        both.externalPadding(horizontal = 10.dp, vertical = 14.dp)
        assertThat(both.provided)
            .containsExactly(
                ExternalPaddingStartProperty,
                10.dp,
                ExternalPaddingEndProperty,
                10.dp,
                ExternalPaddingTopProperty,
                14.dp,
                ExternalPaddingBottomProperty,
                14.dp,
            )
    }

    @Test
    fun externalPadding_individualEdges_skipsUnspecifiedEdges() {
        val partial = FakeComponentLayoutStyleScope()
        partial.externalPadding(start = 4.dp, bottom = 12.dp)
        assertThat(partial.provided)
            .containsExactly(
                ExternalPaddingStartProperty,
                4.dp,
                ExternalPaddingBottomProperty,
                12.dp,
            )

        val allFour = FakeComponentLayoutStyleScope()
        allFour.externalPadding(4.dp, 8.dp, 12.dp, 16.dp)
        assertThat(allFour.provided)
            .containsExactly(
                ExternalPaddingStartProperty,
                4.dp,
                ExternalPaddingTopProperty,
                8.dp,
                ExternalPaddingEndProperty,
                12.dp,
                ExternalPaddingBottomProperty,
                16.dp,
            )
    }

    @Test
    fun externalPadding_paddingValues_respectsLayoutDirection() {
        val paddingValues =
            PaddingValues.Absolute(left = 4.dp, top = 8.dp, right = 12.dp, bottom = 16.dp)

        val ltrScope = FakeComponentLayoutStyleScope(LayoutDirection.Ltr)
        ltrScope.externalPadding(paddingValues)
        assertThat(ltrScope.provided)
            .containsExactly(
                ExternalPaddingStartProperty,
                4.dp,
                ExternalPaddingTopProperty,
                8.dp,
                ExternalPaddingEndProperty,
                12.dp,
                ExternalPaddingBottomProperty,
                16.dp,
            )

        val rtlScope = FakeComponentLayoutStyleScope(LayoutDirection.Rtl)
        rtlScope.externalPadding(paddingValues)
        assertThat(rtlScope.provided)
            .containsExactly(
                ExternalPaddingStartProperty,
                12.dp,
                ExternalPaddingTopProperty,
                8.dp,
                ExternalPaddingEndProperty,
                4.dp,
                ExternalPaddingBottomProperty,
                16.dp,
            )
    }

    @Test
    fun sizeExtensions_delegateToMinAndMaxProperties() {
        val sizeScope = FakeComponentLayoutStyleScope()
        sizeScope.size(DpSize(48.dp, 32.dp))
        assertThat(sizeScope.provided)
            .containsExactly(
                MinWidthProperty,
                48.dp,
                MaxWidthProperty,
                48.dp,
                MinHeightProperty,
                32.dp,
                MaxHeightProperty,
                32.dp,
            )

        val boundsScope = FakeComponentLayoutStyleScope()
        boundsScope.minSize(Dp.Unspecified, (-4).dp)
        boundsScope.maxSize(Dp.Infinity, 120.dp)
        assertThat(boundsScope.provided)
            .containsExactly(
                MinWidthProperty,
                Dp.Unspecified,
                MinHeightProperty,
                (-4).dp,
                MaxWidthProperty,
                Dp.Infinity,
                MaxHeightProperty,
                120.dp,
            )
    }

    private class FakeComponentLayoutStyleScope(
        private val layoutDirection: LayoutDirection = LayoutDirection.Ltr
    ) : ComponentLayoutStyleScope {
        val provided = mutableMapOf<StyleProperty<*>, Any?>()

        override val density: Float = 1f
        override val fontScale: Float = 1f

        @Suppress("UNCHECKED_CAST")
        override val <T> CompositionLocal<T>.currentValue: T
            get() =
                when (this) {
                    LocalLayoutDirection -> layoutDirection as T
                    else -> error("Unexpected CompositionLocal: $this")
                }

        override fun <T> ProvidableStyleProperty<T>.provide(value: T) {
            provided[this] = value
        }
    }
}
