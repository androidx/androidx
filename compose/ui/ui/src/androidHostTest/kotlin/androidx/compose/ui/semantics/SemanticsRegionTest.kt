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

package androidx.compose.ui.semantics

import android.graphics.Rect
import android.graphics.Region
import android.graphics.RegionIterator
import androidx.compose.ui.AndroidComposeUiFlags
import androidx.compose.ui.ExperimentalComposeUiApi
import com.google.common.truth.Truth.assertThat
import kotlin.random.Random
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// minSdk = 29 matches this module's other native-graphics host tests. Robolectric bundles one
// Skia build for all SDK levels, so pre-29 Region behavior can't be tested here (see the
// BandedSemanticsRegion KDoc).
@OptIn(ExperimentalComposeUiApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, minSdk = 29)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SemanticsRegionTest {

    private var previousFlagValue = true

    @Before
    fun setUp() {
        previousFlagValue = AndroidComposeUiFlags.isPureKotlinSemanticsRegionEnabled
        AndroidComposeUiFlags.isPureKotlinSemanticsRegionEnabled = true
    }

    @After
    fun tearDown() {
        AndroidComposeUiFlags.isPureKotlinSemanticsRegionEnabled = previousFlagValue
    }

    @Test
    fun flagControlsImplementationSelection() {
        AndroidComposeUiFlags.isPureKotlinSemanticsRegionEnabled = true
        assertThat(SemanticsRegion()).isInstanceOf(BandedSemanticsRegion::class.java)

        AndroidComposeUiFlags.isPureKotlinSemanticsRegionEnabled = false
        assertThat(SemanticsRegion()).isNotInstanceOf(BandedSemanticsRegion::class.java)
    }

    @Test
    fun legacyAndBandedImplementations_bothPassCoreOperations() {
        for (useBanded in listOf(false, true)) {
            AndroidComposeUiFlags.isPureKotlinSemanticsRegionEnabled = useBanded

            val unaccounted = SemanticsRegion()
            assertThat(unaccounted.isEmpty).isTrue()
            assertBounds(unaccounted, 0, 0, 0, 0)

            unaccounted.set(0, 0, 100, 100)
            assertThat(unaccounted.difference(50, 0, 100, 50)).isTrue()
            unaccounted.updateBounds()
            assertBounds(unaccounted, 0, 0, 100, 100)

            val probe = SemanticsRegion()
            probe.set(60, 10, 90, 40)
            assertThat(probe.intersect(unaccounted)).isFalse()
            assertThat(probe.isEmpty).isTrue()

            probe.set(40, 10, 90, 40)
            assertThat(probe.intersect(unaccounted)).isTrue()
            probe.updateBounds()
            assertBounds(probe, 40, 10, 50, 40)
        }
    }

    @Test
    fun initialState_isEmptyAndBoundsAreZero() {
        val region = SemanticsRegion()
        assertThat(region.isEmpty).isTrue()
        assertBounds(region, 0, 0, 0, 0)

        region.updateBounds()
        assertBounds(region, 0, 0, 0, 0)
    }

    @Test
    fun boundsSnapshot_onlyUpdatesWhenUpdateBoundsCalled() {
        val region = SemanticsRegion()
        region.set(10, 20, 100, 200)
        // Before updateBounds(), bounds remain at initial (0, 0, 0, 0).
        assertBounds(region, 0, 0, 0, 0)

        region.updateBounds()
        assertBounds(region, 10, 20, 100, 200)

        // Mutating via difference must not change snapshot bounds until updateBounds().
        assertThat(region.difference(10, 20, 100, 50)).isTrue()
        assertBounds(region, 10, 20, 100, 200)

        region.updateBounds()
        assertBounds(region, 10, 50, 100, 200)

        // Emptying via difference must not clear snapshot bounds until updateBounds().
        assertThat(region.difference(0, 0, 200, 300)).isFalse()
        assertThat(region.isEmpty).isTrue()
        assertBounds(region, 10, 50, 100, 200)

        region.updateBounds()
        assertBounds(region, 0, 0, 0, 0)
    }

    @Test
    fun emptyAndInvertedRectangles_matchAndroidRegionSemantics() {
        val region = SemanticsRegion()
        region.set(10, 10, 10, 20)
        assertThat(region.isEmpty).isTrue()

        region.set(20, 10, 10, 20)
        assertThat(region.isEmpty).isTrue()

        region.set(10, 20, 20, 10)
        assertThat(region.isEmpty).isTrue()

        // Difference on empty region returns false.
        assertThat(region.difference(0, 0, 10, 10)).isFalse()
        assertThat(region.difference(10, 10, 10, 10)).isFalse()

        // Difference with empty or inverted rect on non-empty region is a no-op returning true.
        region.set(5, 6, 50, 60)
        assertThat(region.difference(10, 10, 10, 30)).isTrue()
        assertThat(region.difference(30, 10, 10, 30)).isTrue()
        assertThat(region.difference(10, 30, 30, 10)).isTrue()
        region.updateBounds()
        assertBounds(region, 5, 6, 50, 60)

        // Setting an empty/inverted rect clears a previously multi-band region.
        assertThat(region.difference(20, 20, 30, 30)).isTrue()
        region.set(10, 10, 10, 10)
        assertThat(region.isEmpty).isTrue()
        region.updateBounds()
        assertBounds(region, 0, 0, 0, 0)
    }

    @Test
    fun singleRectDifference_allTopologicalCases_matchAndroidRegion() {
        val cases =
            listOf(
                intArrayOf(0, 0, 100, 100), // full cover
                intArrayOf(200, 200, 300, 300), // disjoint
                intArrayOf(0, 0, 100, 30), // top trim
                intArrayOf(0, 70, 100, 100), // bottom trim
                intArrayOf(0, 0, 30, 100), // left trim
                intArrayOf(70, 0, 100, 100), // right trim
                intArrayOf(0, 30, 100, 70), // horizontal split (2 bands)
                intArrayOf(30, 0, 70, 100), // vertical split (1 band, 2 rects)
                intArrayOf(50, 0, 100, 50), // corner L-cut
                intArrayOf(25, 25, 75, 75), // center donut hole
            )

        val actual = SemanticsRegion()
        val expected = Region()
        val probeActual = SemanticsRegion()
        val probeExpected = Region()

        for (cut in cases) {
            actual.set(0, 0, 100, 100)
            expected.set(0, 0, 100, 100)
            assertParityDiff(actual, expected, cut[0], cut[1], cut[2], cut[3])

            for (y in 0 until 100 step 25) {
                for (x in 0 until 100 step 25) {
                    probeActual.set(x, y, x + 25, y + 25)
                    probeExpected.set(x, y, x + 25, y + 25)
                    assertThat(probeActual.intersect(actual))
                        .isEqualTo(probeExpected.op(expected, Region.Op.INTERSECT))
                    assertBoundsEqual(probeActual, probeExpected)
                }
            }
        }
    }

    @Test
    fun lShapeOcclusion_rejectsCutoutCornerInsideBoundingBox() {
        val unaccounted = SemanticsRegion()
        unaccounted.set(0, 0, 100, 100)
        // Cut top-right quadrant [50, 0, 100, 50] leaving an L-shape with bbox [0, 0, 100, 100].
        assertThat(unaccounted.difference(50, 0, 100, 50)).isTrue()
        unaccounted.updateBounds()
        assertBounds(unaccounted, 0, 0, 100, 100)

        val probe = SemanticsRegion()
        // Inside the cut-out corner -> empty intersection despite overlapping bbox!
        probe.set(60, 10, 90, 40)
        assertThat(probe.intersect(unaccounted)).isFalse()
        assertThat(probe.isEmpty).isTrue()
        probe.updateBounds()
        assertBounds(probe, 0, 0, 0, 0)

        // Subtracting inside an already cut-out hole is a no-op that preserves the L-shape.
        assertThat(unaccounted.difference(60, 10, 90, 40)).isTrue()
        unaccounted.updateBounds()
        assertBounds(unaccounted, 0, 0, 100, 100)

        // Straddling boundary into the L-shape -> clipped to the uncovered portion.
        probe.set(40, 10, 90, 40)
        assertThat(probe.intersect(unaccounted)).isTrue()
        probe.updateBounds()
        assertBounds(probe, 40, 10, 50, 40)

        // Full-cover subtraction empties the multi-band region in O(1).
        assertThat(unaccounted.difference(0, 0, 100, 100)).isFalse()
        assertThat(unaccounted.isEmpty).isTrue()
        unaccounted.updateBounds()
        assertBounds(unaccounted, 0, 0, 0, 0)
    }

    @Test
    fun bandedAndSingleRectIntersect_containmentAndClipping_matchAndroidRegion() {
        val donut = SemanticsRegion()
        val refDonut = Region()
        donut.set(0, 0, 100, 100)
        refDonut.set(0, 0, 100, 100)
        assertParityDiff(donut, refDonut, 25, 25, 75, 75)

        // Single-rect `this` fully containing banded `other` -> copies full banded interior.
        val outer = SemanticsRegion()
        val refOuter = Region()
        outer.set(-10, -10, 110, 110)
        refOuter.set(-10, -10, 110, 110)
        assertThat(outer.intersect(donut)).isEqualTo(refOuter.op(refDonut, Region.Op.INTERSECT))
        assertBoundsEqual(outer, refOuter)

        // Verify the hole was preserved in `outer`.
        val holeProbe = SemanticsRegion()
        holeProbe.set(30, 30, 70, 70)
        assertThat(holeProbe.intersect(outer)).isFalse()

        // Banded `this` intersected with containing single-rect `other` -> unchanged.
        val container = SemanticsRegion()
        val refContainer = Region()
        container.set(-20, -20, 120, 120)
        refContainer.set(-20, -20, 120, 120)
        assertThat(outer.intersect(container))
            .isEqualTo(refOuter.op(refContainer, Region.Op.INTERSECT))
        assertBoundsEqual(outer, refOuter)
        holeProbe.set(30, 30, 70, 70)
        assertThat(holeProbe.intersect(outer)).isFalse()

        // Banded `this` clipped by smaller single-rect `other`.
        val partial = SemanticsRegion()
        val refPartial = Region()
        partial.set(0, 0, 60, 80)
        refPartial.set(0, 0, 60, 80)
        assertThat(outer.intersect(partial)).isEqualTo(refOuter.op(refPartial, Region.Op.INTERSECT))
        assertBoundsEqual(outer, refOuter)
        holeProbe.set(30, 30, 55, 70)
        assertThat(holeProbe.intersect(outer)).isFalse()
        holeProbe.set(0, 30, 20, 70)
        assertThat(holeProbe.intersect(outer)).isTrue()
    }

    @Test
    fun selfAliasing_intersectWithSelfPreservesRegion() {
        val empty = SemanticsRegion()
        assertThat(empty.intersect(empty)).isFalse()
        assertThat(empty.isEmpty).isTrue()

        val single = SemanticsRegion()
        single.set(10, 20, 30, 40)
        assertThat(single.intersect(single)).isTrue()
        single.updateBounds()
        assertBounds(single, 10, 20, 30, 40)

        // Multi-band donut region.
        val donut = SemanticsRegion()
        donut.set(0, 0, 100, 100)
        assertThat(donut.difference(25, 25, 75, 75)).isTrue()
        assertThat(donut.intersect(donut)).isTrue()
        donut.updateBounds()
        assertBounds(donut, 0, 0, 100, 100)

        val holeProbe = SemanticsRegion()
        holeProbe.set(30, 30, 70, 70)
        assertThat(holeProbe.intersect(donut)).isFalse()
    }

    @Test
    fun extremeCoordinates_matchAndroidGraphicsRegionParity() {
        val setCases =
            listOf(
                intArrayOf(0, 0, Int.MAX_VALUE, 100), // Skia sentinel right
                intArrayOf(0, 0, 100, Int.MAX_VALUE), // Skia sentinel bottom
                intArrayOf(0, 0, Int.MAX_VALUE - 1, 100), // max valid right
                intArrayOf(-1, 0, Int.MAX_VALUE - 1, 100), // width == Int.MAX_VALUE (valid)
                intArrayOf(-2, 0, Int.MAX_VALUE - 1, 100), // width == Int.MAX_VALUE + 1 (empty)
                intArrayOf(0, -1, 100, Int.MAX_VALUE - 1), // height == Int.MAX_VALUE (valid)
                intArrayOf(0, -2, 100, Int.MAX_VALUE - 1), // height == Int.MAX_VALUE + 1 (empty)
                intArrayOf(Int.MIN_VALUE, 0, 0, 100), // width overflow
                intArrayOf(
                    Int.MIN_VALUE,
                    Int.MIN_VALUE,
                    Int.MIN_VALUE + 100,
                    Int.MIN_VALUE + 100,
                ), // valid at Int.MIN_VALUE
                intArrayOf(-2_000_000_000, 0, 2_000_000_000, 100), // signed width overflow
                intArrayOf(Int.MIN_VALUE, Int.MIN_VALUE, Int.MAX_VALUE, Int.MAX_VALUE),
            )

        AndroidComposeUiFlags.isPureKotlinSemanticsRegionEnabled = true
        val v2 = SemanticsRegion()
        AndroidComposeUiFlags.isPureKotlinSemanticsRegionEnabled = false
        val v1 = SemanticsRegion()

        for (c in setCases) {
            v2.set(c[0], c[1], c[2], c[3])
            v1.set(c[0], c[1], c[2], c[3])
            assertSameState(v2, v1)
        }

        // Difference with Skia sentinel / span overflow rects must match V1 (no-op).
        val diffCases =
            listOf(
                intArrayOf(50, 0, Int.MAX_VALUE, 100),
                intArrayOf(0, 50, 100, Int.MAX_VALUE),
                intArrayOf(-2_000_000_000, 0, 2_000_000_000, 50),
                intArrayOf(Int.MIN_VALUE, 0, 0, 50),
            )
        for (c in diffCases) {
            v2.set(0, 0, 100, 100)
            v1.set(0, 0, 100, 100)
            assertThat(v2.difference(c[0], c[1], c[2], c[3]))
                .isEqualTo(v1.difference(c[0], c[1], c[2], c[3]))
            assertSameState(v2, v1)
        }

        // Multi-band donut across large negative-to-positive coordinates (span < Int.MAX_VALUE).
        v2.set(-1_000_000_000, -1_000_000_000, 1_000_000_000, 1_000_000_000)
        v1.set(-1_000_000_000, -1_000_000_000, 1_000_000_000, 1_000_000_000)
        assertThat(v2.difference(-1000, -1000, 1000, 1000))
            .isEqualTo(v1.difference(-1000, -1000, 1000, 1000))
        assertSameState(v2, v1)

        AndroidComposeUiFlags.isPureKotlinSemanticsRegionEnabled = true
        val probeV2 = SemanticsRegion()
        AndroidComposeUiFlags.isPureKotlinSemanticsRegionEnabled = false
        val probeV1 = SemanticsRegion()

        probeV2.set(-500, -500, 500, 500)
        probeV1.set(-500, -500, 500, 500)
        assertThat(probeV2.intersect(v2)).isEqualTo(probeV1.intersect(v1))
        assertSameState(probeV2, probeV1)

        assertThat(v2.difference(-1_000_000_000, -1_000_000_000, 0, 1_000_000_000))
            .isEqualTo(v1.difference(-1_000_000_000, -1_000_000_000, 0, 1_000_000_000))
        assertSameState(v2, v1)

        probeV2.set(999_999_950, -1_000_000_000, 1_000_000_000, -999_999_950)
        probeV1.set(999_999_950, -1_000_000_000, 1_000_000_000, -999_999_950)
        assertThat(probeV2.intersect(v2)).isEqualTo(probeV1.intersect(v1))
        assertSameState(probeV2, probeV1)
    }

    @Test
    fun canonicalBandCoalescing_sequentialFullWidthSubtractionsAndSuffixCoalesce() {
        val region = SemanticsRegion() as BandedSemanticsRegion
        val expected = Region()
        region.set(0, 0, 100, 100)
        expected.set(0, 0, 100, 100)
        assertThat(region.rectCount).isEqualTo(1)

        // Create 4 bands with distinct X-spans:
        // [0, 20): [0, 100]
        // [20, 40): [0, 30] and [60, 100]
        // [40, 60): [0, 30] and [80, 100]
        // [60, 100): [0, 100]
        assertParityDiff(region, expected, 30, 20, 60, 40)
        assertThat(region.rectCount).isEqualTo(4)
        assertParityDiff(region, expected, 30, 40, 80, 60)
        assertThat(region.rectCount).isEqualTo(6)

        // Subtract [60, 80] from [20, 40) so [20, 40) matches [40, 60) and coalesces with the
        // first untouched suffix band (6 -> 4 rects), while [60, 100) remains a trailing suffix.
        assertParityDiff(region, expected, 60, 20, 80, 40)
        assertThat(region.rectCount).isEqualTo(4)

        // Verify interior geometry across all tiles.
        val probe = SemanticsRegion()
        val refProbe = Region()
        for (y in 0 until 100 step 10) {
            for (x in 0 until 100 step 10) {
                probe.set(x, y, x + 10, y + 10)
                refProbe.set(x, y, x + 10, y + 10)
                assertThat(probe.intersect(region))
                    .isEqualTo(refProbe.op(expected, Region.Op.INTERSECT))
                assertBoundsEqual(probe, refProbe)
            }
        }

        // Remove all rows incrementally like LazyColumn rows until completely empty.
        region.set(0, 0, 1080, 2400)
        expected.set(0, 0, 1080, 2400)
        assertParityDiff(region, expected, 0, 200, 540, 400)
        assertParityDiff(region, expected, 540, 200, 1080, 400)
        assertThat(region.rectCount).isEqualTo(2)
        for (row in 0 until 20) {
            val top = row * 120
            assertParityDiff(region, expected, 0, top, 1080, top + 120)
        }
        assertThat(region.isEmpty).isTrue()
        assertThat(region.rectCount).isEqualTo(0)
        assertThat(expected.isEmpty).isTrue()
    }

    @Test
    fun difference_shrinksBandedToSingleRect_thenSplitsAgainWithoutSet() {
        val region = SemanticsRegion() as BandedSemanticsRegion
        val expected = Region()
        region.set(0, 0, 100, 100)
        expected.set(0, 0, 100, 100)

        // 1 -> 4 rects (banded).
        assertParityDiff(region, expected, 20, 20, 80, 80)
        assertThat(region.rectCount).isEqualTo(4)

        // 4 -> 1 rect (shrinks back to inline single rect with stale rects array still allocated).
        assertParityDiff(region, expected, 0, 20, 100, 100)
        assertThat(region.rectCount).isEqualTo(1)
        assertBounds(region, 0, 0, 100, 20)

        // Split again with NO set() in between: 1 -> 3 rects across 2 bands.
        assertParityDiff(region, expected, 30, 0, 70, 10)
        assertThat(region.rectCount).isEqualTo(3)

        val probe = SemanticsRegion()
        val refProbe = Region()
        for (y in 0 until 100 step 10) {
            for (x in 0 until 100 step 10) {
                probe.set(x, y, x + 10, y + 10)
                refProbe.set(x, y, x + 10, y + 10)
                assertThat(probe.intersect(region))
                    .isEqualTo(refProbe.op(expected, Region.Op.INTERSECT))
                assertBoundsEqual(probe, refProbe)
            }
        }
    }

    @Test
    fun intersect_singleRectWithAllocatedSmallArray_growsToCopyLargerBandedRegion() {
        // Small banded region (4 rects = 16 ints, fits in initial 32-int capacity).
        val small = SemanticsRegion() as BandedSemanticsRegion
        val refSmall = Region()
        small.set(0, 0, 100, 100)
        refSmall.set(0, 0, 100, 100)
        assertParityDiff(small, refSmall, 25, 25, 75, 75)
        assertThat(small.rectCount).isEqualTo(4)

        // Large banded region (17 rects = 68 ints, exceeding 2x the initial 32-int buffer so
        // growing `probe.rects` requires `maxOf(len, dst.size shl 1)`, not doubling alone).
        val large = SemanticsRegion() as BandedSemanticsRegion
        val refLarge = Region()
        large.set(0, 0, 200, 200)
        refLarge.set(0, 0, 200, 200)
        assertParityDiff(large, refLarge, 20, 10, 50, 40)
        assertParityDiff(large, refLarge, 100, 20, 140, 60)
        assertParityDiff(large, refLarge, 40, 80, 90, 120)
        assertParityDiff(large, refLarge, 120, 100, 170, 160)
        assertThat(large.rectCount).isEqualTo(17)

        // Reused probe: first copy `small` so `probe.rects` is allocated (32 ints).
        val probe = SemanticsRegion() as BandedSemanticsRegion
        val refProbe = Region()
        probe.set(-10, -10, 110, 110)
        refProbe.set(-10, -10, 110, 110)
        assertThat(probe.intersect(small)).isEqualTo(refProbe.op(refSmall, Region.Op.INTERSECT))
        assertThat(probe.rectCount).isEqualTo(4)
        assertBoundsEqual(probe, refProbe)

        // Reset to a single rect containing `large` and intersect: must grow non-empty `rects`.
        probe.set(-10, -10, 210, 210)
        refProbe.set(-10, -10, 210, 210)
        assertThat(probe.intersect(large)).isEqualTo(refProbe.op(refLarge, Region.Op.INTERSECT))
        assertThat(probe.rectCount).isEqualTo(large.rectCount)
        assertBoundsEqual(probe, refProbe)

        // Verify full interior geometry copied intact.
        val tile = SemanticsRegion()
        val refTile = Region()
        for (y in 0 until 200 step 20) {
            for (x in 0 until 200 step 20) {
                tile.set(x, y, x + 20, y + 20)
                refTile.set(x, y, x + 20, y + 20)
                assertThat(tile.intersect(probe))
                    .isEqualTo(refTile.op(refProbe, Region.Op.INTERSECT))
                assertBoundsEqual(tile, refTile)
            }
        }
    }

    @Test
    fun generalComplexIntersectComplex_matchesAndroidGraphicsRegion() {
        val a = SemanticsRegion()
        val b = SemanticsRegion()
        val refA = Region()
        val refB = Region()

        // Build staggered Swiss-cheese region A.
        a.set(0, 0, 120, 120)
        refA.set(0, 0, 120, 120)
        for (y in 10 until 110 step 25) {
            for (x in 10 until 110 step 30) {
                assertParityDiff(a, refA, x, y, x + 15, y + 12)
            }
        }

        // Build shifted Swiss-cheese region B.
        b.set(15, 15, 135, 135)
        refB.set(15, 15, 135, 135)
        for (y in 20 until 125 step 20) {
            for (x in 20 until 125 step 25) {
                assertParityDiff(b, refB, x, y, x + 12, y + 10)
            }
        }

        val actualNonEmpty = a.intersect(b)
        val expectedNonEmpty = refA.op(refB, Region.Op.INTERSECT)
        assertThat(actualNonEmpty).isEqualTo(expectedNonEmpty)
        assertBoundsEqual(a, refA)

        // Probe every 5x5 tile to prove full interior geometric equivalence, not just outer bbox.
        val probe = SemanticsRegion()
        val refProbe = Region()
        for (y in 0 until 140 step 5) {
            for (x in 0 until 140 step 5) {
                probe.set(x, y, x + 5, y + 5)
                refProbe.set(x, y, x + 5, y + 5)
                val pActual = probe.intersect(a)
                val pExpected = refProbe.op(refA, Region.Op.INTERSECT)
                assertThat(pActual).isEqualTo(pExpected)
                assertBoundsEqual(probe, refProbe)
            }
        }
    }

    @Test
    fun deepMultiBandFuzz_matchesAndroidRegionAndBruteForceGrid() {
        val gridSize = 40
        val rectScratch = IntArray(4)
        val probe = SemanticsRegion()
        val scratchClone = SemanticsRegion()
        val iterRect = Rect()

        for (seed in 0 until 20) {
            val rng = Random(seed)
            val pool = 4
            val v2 = Array(pool) { SemanticsRegion() }
            val sk = Array(pool) { Region() }
            val ref = Array(pool) { BooleanArray(gridSize * gridSize) }
            for (p in 0 until pool) {
                v2[p].set(0, 0, gridSize, gridSize)
                sk[p].set(0, 0, gridSize, gridSize)
                ref[p].fill(true)
            }

            for (step in 0 until 1_500) {
                val idx = rng.nextInt(pool)
                val a = v2[idx]
                val e = sk[idx]
                val m = ref[idx]
                val op = rng.nextInt(100)

                if (a.isEmpty || op < 2) {
                    val l = rng.nextInt(0, 6)
                    val t = rng.nextInt(0, 6)
                    val r = gridSize - rng.nextInt(0, 6)
                    val b = gridSize - rng.nextInt(0, 6)
                    a.set(l, t, r, b)
                    e.set(l, t, r, b)
                    m.fill(false)
                    paintGrid(m, gridSize, l, t, r, b, true)
                } else if (op < 82) {
                    nextSmallGridRect(rng, gridSize, rectScratch)
                    val l = rectScratch[0]
                    val t = rectScratch[1]
                    val r = rectScratch[2]
                    val b = rectScratch[3]
                    assertThat(a.difference(l, t, r, b))
                        .isEqualTo(e.op(l, t, r, b, Region.Op.DIFFERENCE))
                    paintGrid(m, gridSize, l, t, r, b, false)
                } else {
                    val otherIdx = rng.nextInt(pool)
                    assertThat(a.intersect(v2[otherIdx]))
                        .isEqualTo(e.op(sk[otherIdx], Region.Op.INTERSECT))
                    if (otherIdx != idx) {
                        val otherGrid = ref[otherIdx]
                        for (k in m.indices) m[k] = m[k] && otherGrid[k]
                    }
                }

                assertBoundsEqual(a, e)
                assertThat(a.isEmpty).isEqualTo(m.none { it })

                if (step % 25 == 0) {
                    assertRegionIteratorParity(a, e, probe, scratchClone, iterRect)
                }
                if (step % 50 == 0) {
                    for (y in 0 until gridSize) {
                        for (x in 0 until gridSize) {
                            probe.set(x, y, x + 1, y + 1)
                            assertThat(probe.intersect(a)).isEqualTo(m[y * gridSize + x])
                        }
                    }
                }
            }
        }
    }

    @Test
    fun semanticsOwnerHotLoopPattern_matchesAndroidRegion() {
        val probeV2 = SemanticsRegion()
        val probeSk = Region()
        val verifyProbe = SemanticsRegion()
        val verifyClone = SemanticsRegion()
        val iterRect = Rect()

        for (seed in 0 until 30) {
            val rng = Random(1000 + seed)
            val unV2 = SemanticsRegion()
            val unSk = Region()
            unV2.set(0, 0, 1080, 2400)
            unSk.set(0, 0, 1080, 2400)

            for (step in 0 until 300) {
                val w = if (rng.nextInt(10) == 0) 1080 else 8 + rng.nextInt(500)
                val h = 8 + rng.nextInt(300)
                val l = if (w == 1080) 0 else rng.nextInt(-50, 1080)
                val t = rng.nextInt(-50, 2400)
                val r = l + w
                val b = t + h

                probeV2.set(l, t, r, b)
                probeSk.set(l, t, r, b)
                val hitA = probeV2.intersect(unV2)
                val hitE = probeSk.op(unSk, Region.Op.INTERSECT)
                assertThat(hitA).isEqualTo(hitE)
                assertBoundsEqual(probeV2, probeSk)

                if (hitA && rng.nextInt(10) < 7) {
                    assertThat(unV2.difference(l, t, r, b))
                        .isEqualTo(unSk.op(l, t, r, b, Region.Op.DIFFERENCE))
                    assertBoundsEqual(unV2, unSk)
                }

                if (step % 30 == 0) {
                    assertRegionIteratorParity(unV2, unSk, verifyProbe, verifyClone, iterRect)
                    assertRegionIteratorParity(probeV2, probeSk, verifyProbe, verifyClone, iterRect)
                }
            }
        }
    }

    @Test
    fun differentialFuzz_bandedAgainstLegacy_100kOps() {
        val rng = Random(589942991)
        val poolSize = 6
        AndroidComposeUiFlags.isPureKotlinSemanticsRegionEnabled = true
        val actual = Array(poolSize) { SemanticsRegion() }
        val probeActual = SemanticsRegion()
        AndroidComposeUiFlags.isPureKotlinSemanticsRegionEnabled = false
        val legacy = Array(poolSize) { SemanticsRegion() }
        val probeLegacy = SemanticsRegion()

        val rectScratch = IntArray(4)

        for (step in 0 until 100_000) {
            // Alternate between dense small grid (high overlap/coalescing) and realistic screen
            // coords.
            val dense = (step and 1) == 0
            val idx = rng.nextInt(poolSize)
            val a = actual[idx]
            val e = legacy[idx]

            val prevL = a.boundsLeft
            val prevT = a.boundsTop
            val prevR = a.boundsRight
            val prevB = a.boundsBottom

            when (val op = rng.nextInt(10)) {
                0,
                1 -> {
                    nextRect(rng, dense, allowInvalid = true, out = rectScratch)
                    a.set(rectScratch[0], rectScratch[1], rectScratch[2], rectScratch[3])
                    e.set(rectScratch[0], rectScratch[1], rectScratch[2], rectScratch[3])
                }
                2,
                3,
                4,
                5 -> {
                    nextRect(rng, dense, allowInvalid = true, out = rectScratch)
                    val resA =
                        a.difference(rectScratch[0], rectScratch[1], rectScratch[2], rectScratch[3])
                    val resE =
                        e.difference(rectScratch[0], rectScratch[1], rectScratch[2], rectScratch[3])
                    assertThat(resA).isEqualTo(resE)
                }
                6,
                7 -> {
                    val otherIdx = if (op == 6) rng.nextInt(poolSize) else idx // include self-alias
                    val resA = a.intersect(actual[otherIdx])
                    val resE = e.intersect(legacy[otherIdx])
                    assertThat(resA).isEqualTo(resE)
                }
                8 -> {
                    // Single-rect set + intersect (the SemanticsOwner hot path).
                    val otherIdx = rng.nextInt(poolSize)
                    nextRect(rng, dense, allowInvalid = true, out = rectScratch)
                    a.set(rectScratch[0], rectScratch[1], rectScratch[2], rectScratch[3])
                    e.set(rectScratch[0], rectScratch[1], rectScratch[2], rectScratch[3])
                    val resA = a.intersect(actual[otherIdx])
                    val resE = e.intersect(legacy[otherIdx])
                    assertThat(resA).isEqualTo(resE)
                }
                else -> {
                    // Pure updateBounds check.
                }
            }

            // Bounds must not have changed prior to updateBounds().
            assertBounds(a, prevL, prevT, prevR, prevB)
            assertThat(a.isEmpty).isEqualTo(e.isEmpty)

            a.updateBounds()
            e.updateBounds()
            assertBounds(a, e.boundsLeft, e.boundsTop, e.boundsRight, e.boundsBottom)

            // Every 50 steps, assert canonical Y-X form and probe interior geometry.
            if (step % 50 == 0) {
                assertCanonicalForm(a)
                nextRect(rng, dense, allowInvalid = false, out = rectScratch)
                probeActual.set(rectScratch[0], rectScratch[1], rectScratch[2], rectScratch[3])
                probeLegacy.set(rectScratch[0], rectScratch[1], rectScratch[2], rectScratch[3])
                assertThat(probeActual.intersect(a)).isEqualTo(probeLegacy.intersect(e))
                probeActual.updateBounds()
                probeLegacy.updateBounds()
                assertBounds(
                    probeActual,
                    probeLegacy.boundsLeft,
                    probeLegacy.boundsTop,
                    probeLegacy.boundsRight,
                    probeLegacy.boundsBottom,
                )
            }
        }
    }

    private fun nextSmallGridRect(rng: Random, gridSize: Int, out: IntArray) {
        val kind = rng.nextInt(100)
        when {
            kind < 6 -> {
                val t = rng.nextInt(gridSize)
                out[0] = 0
                out[1] = t
                out[2] = gridSize
                out[3] = minOf(gridSize, t + 1 + rng.nextInt(6))
            }
            kind < 12 -> {
                val l = rng.nextInt(gridSize)
                out[0] = l
                out[1] = 0
                out[2] = minOf(gridSize, l + 1 + rng.nextInt(6))
                out[3] = gridSize
            }
            kind < 15 -> {
                val l = rng.nextInt(gridSize)
                val t = rng.nextInt(gridSize)
                out[0] = l
                out[1] = t
                out[2] = l - rng.nextInt(3)
                out[3] = t + rng.nextInt(3)
            }
            else -> {
                val l = rng.nextInt(-3, gridSize)
                val t = rng.nextInt(-3, gridSize)
                out[0] = l
                out[1] = t
                out[2] = l + 1 + rng.nextInt(10)
                out[3] = t + 1 + rng.nextInt(10)
            }
        }
    }

    private fun paintGrid(
        cells: BooleanArray,
        gridSize: Int,
        l: Int,
        t: Int,
        r: Int,
        b: Int,
        value: Boolean,
    ) {
        if (l >= r || t >= b) return
        for (y in maxOf(t, 0) until minOf(b, gridSize)) {
            for (x in maxOf(l, 0) until minOf(r, gridSize)) {
                cells[y * gridSize + x] = value
            }
        }
    }

    /**
     * Checks interior consistency against Skia's [RegionIterator] decomposition using only the
     * [SemanticsRegion] API:
     * 1. Subtracting every Skia rect from a copy of [actual] leaves it empty (`actual <= skia`).
     * 2. Intersecting each Skia rect (and its center 1x1 pixel) with [actual] preserves exact
     *    bounds (full bidirectional pixel equivalence is verified by the 40x40 brute-force grid
     *    check in `deepMultiBandFuzz_matchesAndroidRegionAndBruteForceGrid`).
     */
    private fun assertRegionIteratorParity(
        actual: SemanticsRegion,
        expected: Region,
        probe: SemanticsRegion,
        clone: SemanticsRegion,
        iterRect: Rect,
    ) {
        assertBoundsEqual(actual, expected)
        if (expected.isEmpty) return

        actual.updateBounds()
        clone.set(actual.boundsLeft, actual.boundsTop, actual.boundsRight, actual.boundsBottom)
        assertThat(clone.intersect(actual)).isTrue()

        val iterator = RegionIterator(expected)
        while (iterator.next(iterRect)) {
            probe.set(iterRect.left, iterRect.top, iterRect.right, iterRect.bottom)
            assertThat(probe.intersect(actual)).isTrue()
            probe.updateBounds()
            assertBounds(probe, iterRect.left, iterRect.top, iterRect.right, iterRect.bottom)

            val cx = iterRect.left + ((iterRect.right - iterRect.left) ushr 1)
            val cy = iterRect.top + ((iterRect.bottom - iterRect.top) ushr 1)
            probe.set(cx, cy, cx + 1, cy + 1)
            assertThat(probe.intersect(actual)).isTrue()

            clone.difference(iterRect.left, iterRect.top, iterRect.right, iterRect.bottom)
        }
        assertThat(clone.isEmpty).isTrue()
    }

    private fun nextRect(rng: Random, dense: Boolean, allowInvalid: Boolean, out: IntArray) {
        val min = if (dense) -16 else -200
        val max = if (dense) 16 else 2400
        var l = rng.nextInt(min, max)
        var t = rng.nextInt(min, max)
        var r = rng.nextInt(min, max)
        var b = rng.nextInt(min, max)
        if (!allowInvalid || rng.nextInt(8) != 0) {
            if (l > r) {
                val tmp = l
                l = r
                r = tmp
            }
            if (t > b) {
                val tmp = t
                t = b
                b = tmp
            }
            if (!allowInvalid) {
                if (l == r) r++
                if (t == b) b++
            }
        }
        out[0] = l
        out[1] = t
        out[2] = r
        out[3] = b
    }

    private fun assertParityDiff(
        actual: SemanticsRegion,
        expected: Region,
        l: Int,
        t: Int,
        r: Int,
        b: Int,
    ) {
        val resA = actual.difference(l, t, r, b)
        val resE = expected.op(l, t, r, b, Region.Op.DIFFERENCE)
        assertThat(resA).isEqualTo(resE)
        assertBoundsEqual(actual, expected)
    }

    private fun assertSameState(actual: SemanticsRegion, expected: SemanticsRegion) {
        assertThat(actual.isEmpty).isEqualTo(expected.isEmpty)
        actual.updateBounds()
        expected.updateBounds()
        assertBounds(
            actual,
            expected.boundsLeft,
            expected.boundsTop,
            expected.boundsRight,
            expected.boundsBottom,
        )
        assertCanonicalForm(actual)
    }

    private fun assertBoundsEqual(actual: SemanticsRegion, expected: Region) {
        assertThat(actual.isEmpty).isEqualTo(expected.isEmpty)
        actual.updateBounds()
        val rect = Rect()
        expected.getBounds(rect)
        assertBounds(actual, rect.left, rect.top, rect.right, rect.bottom)
        assertCanonicalForm(actual)
    }

    /**
     * Asserts all canonical Y-X invariants on a [BandedSemanticsRegion] whose [updateBounds]
     * snapshot is up to date: positive non-overlapping Y-bands, strictly separated sorted X-spans
     * per band, no unmerged touching bands with equal X-spans, and exact tight bounding box.
     */
    private fun assertCanonicalForm(region: SemanticsRegion) {
        val banded = region as? BandedSemanticsRegion ?: return
        val expectedCount = banded.rectCount
        if (expectedCount == 0) {
            assertThat(banded.isEmpty).isTrue()
            assertBounds(banded, 0, 0, 0, 0)
            return
        }
        assertThat(banded.isEmpty).isFalse()

        var seen = 0
        var minLeft = Int.MAX_VALUE
        var maxRight = Int.MIN_VALUE
        var firstTop = 0
        var lastBottom = 0

        var prevBandBottom = Int.MIN_VALUE
        var prevBandSpans: List<Long> = emptyList()
        var curBandTop = 0
        var curBandBottom = 0
        var curBandPrevRight = Int.MIN_VALUE
        val curBandSpans = ArrayList<Long>()

        fun finishCurrentBand() {
            if (curBandSpans.isEmpty()) return
            if (prevBandSpans.isNotEmpty() && prevBandBottom == curBandTop) {
                assertThat(curBandSpans).isNotEqualTo(prevBandSpans)
            }
            prevBandBottom = curBandBottom
            prevBandSpans = curBandSpans.toList()
            curBandSpans.clear()
        }

        banded.forEachRect { l, t, r, b ->
            assertThat(l).isLessThan(r)
            assertThat(t).isLessThan(b)
            assertThat(r).isNotEqualTo(Int.MAX_VALUE)
            assertThat(b).isNotEqualTo(Int.MAX_VALUE)
            assertThat(r.toLong() - l.toLong()).isAtMost(Int.MAX_VALUE.toLong())
            assertThat(b.toLong() - t.toLong()).isAtMost(Int.MAX_VALUE.toLong())

            if (seen == 0) {
                firstTop = t
                curBandTop = t
                curBandBottom = b
                curBandPrevRight = r
            } else if (t == curBandTop) {
                assertThat(b).isEqualTo(curBandBottom)
                assertThat(curBandPrevRight).isLessThan(l)
                curBandPrevRight = r
            } else {
                assertThat(curBandBottom).isAtMost(t)
                finishCurrentBand()
                curBandTop = t
                curBandBottom = b
                curBandPrevRight = r
            }
            curBandSpans.add((l.toLong() shl 32) or (r.toLong() and 0xFFFFFFFFL))
            if (l < minLeft) minLeft = l
            if (r > maxRight) maxRight = r
            lastBottom = b
            seen++
        }
        finishCurrentBand()

        assertThat(seen).isEqualTo(expectedCount)
        assertBounds(banded, minLeft, firstTop, maxRight, lastBottom)
    }

    private fun assertBounds(region: SemanticsRegion, l: Int, t: Int, r: Int, b: Int) {
        assertThat(region.boundsLeft).isEqualTo(l)
        assertThat(region.boundsTop).isEqualTo(t)
        assertThat(region.boundsRight).isEqualTo(r)
        assertThat(region.boundsBottom).isEqualTo(b)
    }
}
