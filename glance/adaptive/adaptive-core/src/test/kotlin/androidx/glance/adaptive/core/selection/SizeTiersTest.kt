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

package androidx.glance.adaptive.core.selection

import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test

class SizeTiersTest {

    @Test
    fun widthTier_enumEntries() {
        assertThat(WidthTier.values())
            .asList()
            .containsExactly(WidthTier.W1, WidthTier.W2, WidthTier.W3, WidthTier.W4)
            .inOrder()
    }

    @Test
    fun heightTier_enumEntries() {
        assertThat(HeightTier.values())
            .asList()
            .containsExactly(
                HeightTier.H0,
                HeightTier.H1,
                HeightTier.H2,
                HeightTier.H3,
                HeightTier.H4,
                HeightTier.H5,
            )
            .inOrder()
    }

    @Test
    fun sizeTiers_propertiesAndDestructuring() {
        val tiers = SizeTiers(WidthTier.W3, HeightTier.H2)

        assertThat(tiers.width).isEqualTo(WidthTier.W3)
        assertThat(tiers.height).isEqualTo(HeightTier.H2)

        val (w, h) = tiers
        assertThat(w).isEqualTo(WidthTier.W3)
        assertThat(h).isEqualTo(HeightTier.H2)
    }

    @Test
    fun sizeTiers_equalsHashCodeToString() {
        val tiers1 = SizeTiers(WidthTier.W2, HeightTier.H1)
        val tiers2 = SizeTiers(WidthTier.W2, HeightTier.H1)
        val diffTiers = SizeTiers(WidthTier.W3, HeightTier.H1)

        assertThat(tiers1).isEqualTo(tiers2)
        assertThat(tiers1.hashCode()).isEqualTo(tiers2.hashCode())
        assertThat(tiers1).isNotEqualTo(diffTiers)
        assertThat(tiers1.toString()).isEqualTo("SizeTiers(width=W2, height=H1)")
    }

    @Test
    fun glanceSurfaceSize_equalsHashCodeToString() {
        val dim1 = GlanceSurfaceSize(100, 200)
        val dim2 = GlanceSurfaceSize(100, 200)
        val dimDiff = GlanceSurfaceSize(100, 300)

        assertThat(dim1).isEqualTo(dim2)
        assertThat(dim1.hashCode()).isEqualTo(dim2.hashCode())
        assertThat(dim1).isNotEqualTo(dimDiff)
        assertThat(dim1.toString()).isEqualTo("GlanceSurfaceSize(widthDp=100, heightDp=200)")
    }

    @Test
    fun glanceSurfaceSize_zeroValues_areAllowed() {
        val zero = GlanceSurfaceSize(0, 0)

        assertThat(zero.widthDp).isEqualTo(0)
        assertThat(zero.heightDp).isEqualTo(0)
    }

    @Test
    fun glanceSurfaceSize_negativeWidthOrHeight_throwsIllegalArgumentException() {
        assertThrows(IllegalArgumentException::class.java) { GlanceSurfaceSize(-1, 100) }
        assertThrows(IllegalArgumentException::class.java) { GlanceSurfaceSize(100, -1) }
    }

    @Test
    fun widthTier_fromDp_baselineResolution() {
        // The design's columns: 88, 176, 264, 352 dp, split at the midpoints between them.
        assertThat(WidthTier.fromDp(88)).isEqualTo(WidthTier.W1)
        assertThat(WidthTier.fromDp(131)).isEqualTo(WidthTier.W1)
        assertThat(WidthTier.fromDp(132)).isEqualTo(WidthTier.W2)
        assertThat(WidthTier.fromDp(176)).isEqualTo(WidthTier.W2)
        assertThat(WidthTier.fromDp(220)).isEqualTo(WidthTier.W3)
        assertThat(WidthTier.fromDp(264)).isEqualTo(WidthTier.W3)
        assertThat(WidthTier.fromDp(307)).isEqualTo(WidthTier.W3)
        assertThat(WidthTier.fromDp(308)).isEqualTo(WidthTier.W4)
        assertThat(WidthTier.fromDp(352)).isEqualTo(WidthTier.W4)
    }

    @Test
    fun heightTier_fromDp_baselineResolution() {
        // The design's rows: 56, 88, 132, 176, 264, 352 dp, split at the midpoints between them.
        assertThat(HeightTier.fromDp(56)).isEqualTo(HeightTier.H0)
        assertThat(HeightTier.fromDp(71)).isEqualTo(HeightTier.H0)
        assertThat(HeightTier.fromDp(72)).isEqualTo(HeightTier.H1)
        assertThat(HeightTier.fromDp(88)).isEqualTo(HeightTier.H1)
        assertThat(HeightTier.fromDp(110)).isEqualTo(HeightTier.H2)
        assertThat(HeightTier.fromDp(132)).isEqualTo(HeightTier.H2)
        assertThat(HeightTier.fromDp(154)).isEqualTo(HeightTier.H3)
        assertThat(HeightTier.fromDp(176)).isEqualTo(HeightTier.H3)
        assertThat(HeightTier.fromDp(220)).isEqualTo(HeightTier.H4)
        assertThat(HeightTier.fromDp(264)).isEqualTo(HeightTier.H4)
        assertThat(HeightTier.fromDp(307)).isEqualTo(HeightTier.H4)
        assertThat(HeightTier.fromDp(308)).isEqualTo(HeightTier.H5)
        assertThat(HeightTier.fromDp(352)).isEqualTo(HeightTier.H5)
    }

    @Test
    fun sizeTiers_from_baselineDimensions() {
        val tiers = SizeTiers.from(GlanceSurfaceSize(180, 150))
        assertThat(tiers.width).isEqualTo(WidthTier.W2)
        assertThat(tiers.height).isEqualTo(HeightTier.H2)
    }
}
