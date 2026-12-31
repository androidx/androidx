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

package androidx.glance.adaptive.appwidget.components.ring

import androidx.compose.ui.unit.dp
import androidx.glance.adaptive.appwidget.components.fitMetric
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4

@RunWith(JUnit4::class)
class RingDefaultsTest {

    @Test
    fun leadingRing_keepsItsWeightAndIconAtBothOfTheDesignsSizes() {
        for (size in listOf(48.dp, 56.dp)) {
            assertThat(RingDefaults.strokeRatio(size) * size.value).isWithin(0.01f).of(5.09f)
            assertThat(RingDefaults.iconSize(size).value).isWithin(0.01f).of(24f)
            // The round ends are 1 dp apart, so their centers are 1 dp more than the stroke.
            val radius = (size.value - 5.09f) / 2f
            val gap = Math.toRadians(RingDefaults.gapDegrees(size).toDouble()) * radius
            assertThat(gap).isWithin(0.01).of(6.09)
        }
        // The lock screen's 40 dp ring shrinks its icon, whose corners stay inside the stroke.
        val innerRadius = 40f / 2f - 5.09f
        val halfDiagonal = RingDefaults.iconSize(40.dp).value * 0.7071f
        assertThat(halfDiagonal).isLessThan(innerRadius)
    }

    @Test
    fun leadingRing_isValidWithoutASize() {
        assertThat(RingDefaults.strokeRatio(0.dp)).isEqualTo(0f)
        assertThat(RingDefaults.strokeRatio(5.dp)).isEqualTo(0.5f)
        assertThat(RingDefaults.iconSize(8.dp)).isEqualTo(0.dp)
        assertThat(RingDefaults.gapDegrees(0.dp)).isEqualTo(0f)
        assertThat(RingDefaults.gapDegrees(6.dp)).isEqualTo(360f)
    }

    @Test
    fun containedRingGeometry_scalesItsValueDownWithASmallerRing() {
        val design = RingDefaults.containedRingGeometry(88.dp)
        assertThat(design.ringSize).isEqualTo(80.dp)
        assertThat(design.fontSize.value).isEqualTo(20f)

        val small = RingDefaults.containedRingGeometry(48.dp)
        assertThat(small.ringSize).isEqualTo(40.dp)
        assertThat(small.fontSize.value).isEqualTo(10f)
        assertThat(small.valueMaxWidth.value)
            .isWithin(0.01f)
            .of(design.valueMaxWidth.value * small.ringSize.value / design.ringSize.value)
    }

    @Test
    fun containedRingGeometry_insetsItsValueTenDpFromTheRingsInnerEdge() {
        val design = RingDefaults.containedRingGeometry(88.dp)
        val innerDiameter = design.ringSize.value * (1f - 2f * RingDefaults.ContainedStrokeRatio)

        assertThat((innerDiameter - design.valueMaxWidth.value) / 2f).isWithin(0.01f).of(10f)
    }

    @Test
    fun containedRing_abbreviatesFiveDigitsInEveryRing() {
        // 109 dp is the largest circle the W1 x H1 bulb gives the ring, 48 dp the smallest.
        for (container in 48..109) {
            assertThat(fitted("11,056", container)).isEqualTo("11K")
            assertThat(fitted("10,000", container)).isEqualTo("10K")
            assertThat(fitted("10,999", container)).isEqualTo("10K")
            assertThat(fitted("123,456", container)).isEqualTo("123K")
        }
    }

    @Test
    fun containedRing_keepsEveryDigitBelowTenThousand() {
        for (container in 48..109) {
            assertThat(fitted("9,999", container)).isEqualTo("9999")
            assertThat(fitted("48", container)).isEqualTo("48")
        }
    }

    @Test
    fun containedRingGeometry_valueStopsGrowingAtTheDesignsRing() {
        val design = RingDefaults.containedRingGeometry(88.dp)
        val large = RingDefaults.containedRingGeometry(109.dp)

        assertThat(large.ringSize).isEqualTo(101.dp)
        assertThat(large.valueMaxWidth).isEqualTo(design.valueMaxWidth)
        assertThat(large.fontSize).isEqualTo(design.fontSize)
    }

    @Test
    fun containedRingGeometry_contentCircleGrowsWithTheRingAsTheGlyphDoes() {
        val design = RingDefaults.containedRingGeometry(88.dp)
        val large = RingDefaults.containedRingGeometry(109.dp)

        assertThat(design.contentDiameter).isEqualTo(65.dp)
        assertThat(large.contentDiameter.value / large.glyphSize.value)
            .isWithin(0.001f)
            .of(design.contentDiameter.value / design.glyphSize.value)
    }

    @Test
    fun trackSweep_leavesAGapOnBothSidesOfTheProgress() {
        assertThat(RingDefaults.trackSweep(progressSweep = 180f, gapDegrees = 10f)).isEqualTo(160f)
        assertThat(RingDefaults.trackSweep(progressSweep = 350f, gapDegrees = 10f)).isEqualTo(0f)
        assertThat(RingDefaults.trackSweep(progressSweep = 0f, gapDegrees = 10f)).isEqualTo(360f)
        assertThat(RingDefaults.trackSweep(progressSweep = 360f, gapDegrees = 10f)).isEqualTo(0f)
        assertThat(RingDefaults.trackSweep(progressSweep = 180f, gapDegrees = 0f)).isEqualTo(360f)
    }

    @Test
    fun trackGap_opensWithTheProgress() {
        assertThat(RingDefaults.trackGap(progressSweep = 0f, gapDegrees = 10f)).isEqualTo(0f)
        assertThat(RingDefaults.trackGap(progressSweep = 4f, gapDegrees = 10f)).isEqualTo(4f)
        assertThat(RingDefaults.trackSweep(progressSweep = 4f, gapDegrees = 10f)).isEqualTo(348f)
        assertThat(RingDefaults.trackGap(progressSweep = 90f, gapDegrees = 10f)).isEqualTo(10f)
    }

    private fun fitted(value: String, containerDp: Int): String {
        val geometry = RingDefaults.containedRingGeometry(containerDp.dp)
        return fitMetric(value, geometry.valueMaxWidth.value, geometry.fontSize.value)
    }
}
