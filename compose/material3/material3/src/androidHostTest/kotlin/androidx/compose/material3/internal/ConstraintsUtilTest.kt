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

package androidx.compose.material3.internal

import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.AlignmentLine
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4

@RunWith(JUnit4::class)
class ConstraintsUtilTest {

    private val density = Density(1f)

    @Test
    fun constrain_clampsStyleBoundsInsideIncomingConstraints() {
        val result =
            density.constrain(
                constraints =
                    Constraints(minWidth = 20, maxWidth = 100, minHeight = 20, maxHeight = 100),
                minWidth = 80.dp,
                maxWidth = 60.dp,
                minHeight = 40.dp,
                maxHeight = 120.dp,
            )

        // max takes precedence over min (matching Modifier.sizeIn):
        // width: styleMax = 60, styleMin = coerceIn(80, 0..60) = 60 -> [60, 60]
        // height: styleMax = 120 -> clamped to incoming max 100, styleMin = 40 -> [40, 100]
        assertThat(result)
            .isEqualTo(Constraints(minWidth = 60, maxWidth = 60, minHeight = 40, maxHeight = 100))
    }

    @Test
    fun constrain_unspecifiedStyleBoundsKeepIncomingConstraints() {
        val incoming = Constraints(minWidth = 24, maxWidth = 120, minHeight = 16, maxHeight = 80)
        val result =
            density.constrain(
                constraints = incoming,
                minWidth = Dp.Unspecified,
                maxWidth = Dp.Unspecified,
                minHeight = Dp.Unspecified,
                maxHeight = Dp.Unspecified,
            )

        assertThat(result).isEqualTo(incoming)
    }

    @Test
    fun constrain_infinityStyleBounds_boundedAndUnboundedIncoming() {
        val bounded = Constraints(minWidth = 10, maxWidth = 100, minHeight = 20, maxHeight = 200)
        val unbounded =
            Constraints(
                minWidth = 10,
                maxWidth = Constraints.Infinity,
                minHeight = 20,
                maxHeight = Constraints.Infinity,
            )

        // minWidth/minHeight = Dp.Infinity with unspecified max maps to 0 (matching SizeNode),
        // so incoming constraints are preserved without throwing IllegalArgumentException.
        assertThat(
                density.constrain(
                    constraints = bounded,
                    minWidth = Dp.Infinity,
                    minHeight = Dp.Infinity,
                )
            )
            .isEqualTo(bounded)
        assertThat(
                density.constrain(
                    constraints = unbounded,
                    minWidth = Dp.Infinity,
                    minHeight = Dp.Infinity,
                )
            )
            .isEqualTo(unbounded)

        // minWidth = Dp.Infinity with finite maxWidth coerces min to maxWidth (matching SizeNode).
        assertThat(
                density.constrain(
                    constraints = bounded,
                    minWidth = Dp.Infinity,
                    maxWidth = 60.dp,
                    minHeight = Dp.Infinity,
                    maxHeight = 80.dp,
                )
            )
            .isEqualTo(Constraints(minWidth = 60, maxWidth = 60, minHeight = 80, maxHeight = 80))

        // maxWidth/maxHeight = Dp.Infinity leaves upper bound unconstrained.
        assertThat(
                density.constrain(
                    constraints = bounded,
                    minWidth = 30.dp,
                    maxWidth = Dp.Infinity,
                    minHeight = 40.dp,
                    maxHeight = Dp.Infinity,
                )
            )
            .isEqualTo(Constraints(minWidth = 30, maxWidth = 100, minHeight = 40, maxHeight = 200))
        assertThat(
                density.constrain(
                    constraints = unbounded,
                    minWidth = 30.dp,
                    maxWidth = Dp.Infinity,
                    minHeight = 40.dp,
                    maxHeight = Dp.Infinity,
                )
            )
            .isEqualTo(
                Constraints(
                    minWidth = 30,
                    maxWidth = Constraints.Infinity,
                    minHeight = 40,
                    maxHeight = Constraints.Infinity,
                )
            )
    }

    @Test
    fun constrain_negativeAndZeroStyleBounds() {
        val incoming = Constraints(minWidth = 20, maxWidth = 100, minHeight = 15, maxHeight = 80)

        // Negative max clamps to 0, then coerces inside incoming -> [min, min].
        assertThat(
                density.constrain(constraints = incoming, maxWidth = (-10).dp, maxHeight = (-5).dp)
            )
            .isEqualTo(Constraints(minWidth = 20, maxWidth = 20, minHeight = 15, maxHeight = 15))

        // Negative min clamps to 0, preserving incoming constraints.
        assertThat(
                density.constrain(constraints = incoming, minWidth = (-10).dp, minHeight = (-5).dp)
            )
            .isEqualTo(incoming)

        // Zero or negative max paired with positive min: max takes precedence -> [min, min].
        assertThat(
                density.constrain(
                    constraints = incoming,
                    minWidth = 30.dp,
                    maxWidth = 0.dp,
                    minHeight = 30.dp,
                    maxHeight = (-5).dp,
                )
            )
            .isEqualTo(Constraints(minWidth = 20, maxWidth = 20, minHeight = 15, maxHeight = 15))
    }

    @Test
    fun constrain_largeFiniteDpBoundsAgainstBoundedIncoming_doNotOverflowConstraintsPacking() {
        val highDensity = Density(3f)
        val bounded = Constraints(minWidth = 10, maxWidth = 1080, minHeight = 20, maxHeight = 2400)

        // Single-axis bound exceeding 262,142px (100_000.dp * 3f = 300_000px).
        assertThat(highDensity.constrain(constraints = bounded, maxWidth = 100_000.dp))
            .isEqualTo(bounded)
        assertThat(highDensity.constrain(constraints = bounded, minWidth = 100_000.dp))
            .isEqualTo(
                Constraints(minWidth = 1080, maxWidth = 1080, minHeight = 20, maxHeight = 2400)
            )

        // Dual-axis 16-bit bounds (12_000.dp * 3f = 36_000px on both axes -> 32 > 31 packing bits).
        assertThat(
                highDensity.constrain(
                    constraints = bounded,
                    maxWidth = 12_000.dp,
                    maxHeight = 12_000.dp,
                )
            )
            .isEqualTo(bounded)
    }

    @Test
    fun constrain_disjointBoundsRespectIncomingConstraints() {
        val incoming = Constraints(minWidth = 40, maxWidth = 100, minHeight = 50, maxHeight = 120)

        // styleMax < incoming.min -> collapses to [incoming.min, incoming.min]
        assertThat(density.constrain(constraints = incoming, maxWidth = 20.dp, maxHeight = 30.dp))
            .isEqualTo(Constraints(minWidth = 40, maxWidth = 40, minHeight = 50, maxHeight = 50))

        // styleMin > incoming.max -> collapses to [incoming.max, incoming.max]
        assertThat(density.constrain(constraints = incoming, minWidth = 150.dp, minHeight = 200.dp))
            .isEqualTo(
                Constraints(minWidth = 100, maxWidth = 100, minHeight = 120, maxHeight = 120)
            )
    }

    @Test
    fun constrain_fractionalDensityRoundsLikeSizeIn() {
        val fractionalDensity = Density(1.5f)
        val result =
            fractionalDensity.constrain(
                constraints =
                    Constraints(minWidth = 10, maxWidth = 100, minHeight = 10, maxHeight = 100),
                minWidth = 11.dp, // round(11 * 1.5) = round(16.5) = 17
                maxWidth = 31.dp, // round(31 * 1.5) = round(46.5) = 47
            )

        assertThat(result)
            .isEqualTo(Constraints(minWidth = 17, maxWidth = 47, minHeight = 10, maxHeight = 100))
    }

    @Test
    fun constrain_matchesSizeModifiers() {
        val densities = listOf(Density(1f), Density(1.5f), Density(2.5f))
        val incomingList =
            listOf(
                Constraints(minWidth = 0, maxWidth = 200, minHeight = 0, maxHeight = 150),
                Constraints(minWidth = 40, maxWidth = 120, minHeight = 30, maxHeight = 100),
                Constraints.fixed(width = 80, height = 60),
                Constraints(
                    minWidth = 20,
                    maxWidth = Constraints.Infinity,
                    minHeight = 15,
                    maxHeight = Constraints.Infinity,
                ),
            )

        data class Case(
            val label: String,
            val modifier: Modifier,
            val minWidth: Dp = Dp.Unspecified,
            val maxWidth: Dp = Dp.Unspecified,
            val minHeight: Dp = Dp.Unspecified,
            val maxHeight: Dp = Dp.Unspecified,
        )

        val cases =
            listOf(
                Case(
                    label = "widthIn + heightIn",
                    modifier = Modifier.widthIn(min = 30.dp, max = 90.dp).heightIn(min = 25.dp),
                    minWidth = 30.dp,
                    maxWidth = 90.dp,
                    minHeight = 25.dp,
                ),
                Case(
                    label = "fixed size",
                    modifier = Modifier.size(64.dp, 48.dp),
                    minWidth = 64.dp,
                    maxWidth = 64.dp,
                    minHeight = 48.dp,
                    maxHeight = 48.dp,
                ),
                Case(
                    label = "width + height",
                    modifier = Modifier.width(50.dp).height(40.dp),
                    minWidth = 50.dp,
                    maxWidth = 50.dp,
                    minHeight = 40.dp,
                    maxHeight = 40.dp,
                ),
                Case(
                    label = "max takes precedence over min (min > max)",
                    modifier =
                        Modifier.sizeIn(
                            minWidth = 80.dp,
                            maxWidth = 60.dp,
                            minHeight = 70.dp,
                            maxHeight = 50.dp,
                        ),
                    minWidth = 80.dp,
                    maxWidth = 60.dp,
                    minHeight = 70.dp,
                    maxHeight = 50.dp,
                ),
                Case(
                    label = "zero or negative max paired with positive min",
                    modifier =
                        Modifier.sizeIn(
                            minWidth = 30.dp,
                            maxWidth = 0.dp,
                            minHeight = 30.dp,
                            maxHeight = (-5).dp,
                        ),
                    minWidth = 30.dp,
                    maxWidth = 0.dp,
                    minHeight = 30.dp,
                    maxHeight = (-5).dp,
                ),
                Case(
                    label = "Dp.Infinity min with unspecified or finite max",
                    modifier =
                        Modifier.sizeIn(
                            minWidth = Dp.Infinity,
                            maxWidth = Dp.Unspecified,
                            minHeight = Dp.Infinity,
                            maxHeight = 60.dp,
                        ),
                    minWidth = Dp.Infinity,
                    maxWidth = Dp.Unspecified,
                    minHeight = Dp.Infinity,
                    maxHeight = 60.dp,
                ),
                Case(
                    label = "finite min with Dp.Infinity max",
                    modifier =
                        Modifier.sizeIn(
                            minWidth = 30.dp,
                            maxWidth = Dp.Infinity,
                            minHeight = 25.dp,
                            maxHeight = Dp.Infinity,
                        ),
                    minWidth = 30.dp,
                    maxWidth = Dp.Infinity,
                    minHeight = 25.dp,
                    maxHeight = Dp.Infinity,
                ),
                Case(
                    label = "Dp.Infinity min with Dp.Infinity max",
                    modifier =
                        Modifier.sizeIn(
                            minWidth = Dp.Infinity,
                            maxWidth = Dp.Infinity,
                            minHeight = Dp.Infinity,
                            maxHeight = Dp.Infinity,
                        ),
                    minWidth = Dp.Infinity,
                    maxWidth = Dp.Infinity,
                    minHeight = Dp.Infinity,
                    maxHeight = Dp.Infinity,
                ),
                Case(
                    label = "negative style bounds",
                    modifier =
                        Modifier.sizeIn(
                            minWidth = (-10).dp,
                            maxWidth = (-5).dp,
                            minHeight = (-8).dp,
                            maxHeight = Dp.Unspecified,
                        ),
                    minWidth = (-10).dp,
                    maxWidth = (-5).dp,
                    minHeight = (-8).dp,
                    maxHeight = Dp.Unspecified,
                ),
                Case(
                    label = "disjoint bounds",
                    modifier = Modifier.sizeIn(minWidth = 150.dp, maxHeight = 10.dp),
                    minWidth = 150.dp,
                    maxHeight = 10.dp,
                ),
            )

        for (d in densities) {
            for (incoming in incomingList) {
                for (case in cases) {
                    val expected = measureChildConstraints(case.modifier, d, incoming)
                    val actual =
                        d.constrain(
                            constraints = incoming,
                            minWidth = case.minWidth,
                            maxWidth = case.maxWidth,
                            minHeight = case.minHeight,
                            maxHeight = case.maxHeight,
                        )
                    assertWithMessage(
                            "case=%s, density=%s, incoming=%s",
                            case.label,
                            d.density,
                            incoming,
                        )
                        .that(actual)
                        .isEqualTo(expected)
                }
            }
        }
    }

    /**
     * Runs the real [LayoutModifierNode]s created by [modifier] (e.g. `Modifier.sizeIn`) and
     * returns the [Constraints] delivered to the innermost child.
     */
    private fun measureChildConstraints(
        modifier: Modifier,
        density: Density,
        incoming: Constraints,
    ): Constraints {
        val nodes = mutableListOf<LayoutModifierNode>()
        modifier.foldIn(Unit) { _, element ->
            @Suppress("UNCHECKED_CAST")
            val node = (element as ModifierNodeElement<Modifier.Node>).create()
            nodes.add(node as LayoutModifierNode)
        }
        var captured: Constraints? = null
        val leaf =
            object : Measurable {
                override val parentData: Any? = null

                override fun measure(constraints: Constraints): Placeable {
                    captured = constraints
                    return FakePlaceable(constraints.minWidth, constraints.minHeight)
                }

                override fun minIntrinsicWidth(height: Int): Int = 0

                override fun maxIntrinsicWidth(height: Int): Int = 0

                override fun minIntrinsicHeight(width: Int): Int = 0

                override fun maxIntrinsicHeight(width: Int): Int = 0
            }

        val scope = FakeMeasureScope(density)
        var current: Measurable = leaf
        for (i in nodes.lastIndex downTo 0) {
            val node = nodes[i]
            val next = current
            current =
                object : Measurable {
                    override val parentData: Any? = null

                    override fun measure(constraints: Constraints): Placeable {
                        val result = with(node) { scope.measure(next, constraints) }
                        return FakePlaceable(result.width, result.height)
                    }

                    override fun minIntrinsicWidth(height: Int): Int = 0

                    override fun maxIntrinsicWidth(height: Int): Int = 0

                    override fun minIntrinsicHeight(width: Int): Int = 0

                    override fun maxIntrinsicHeight(width: Int): Int = 0
                }
        }
        current.measure(incoming)
        return requireNotNull(captured)
    }

    private class FakePlaceable(width: Int, height: Int) : Placeable() {
        init {
            measuredSize = IntSize(width, height)
        }

        override fun get(alignmentLine: AlignmentLine): Int = AlignmentLine.Unspecified

        override fun placeAt(
            position: IntOffset,
            zIndex: Float,
            layerBlock: (androidx.compose.ui.graphics.GraphicsLayerScope.() -> Unit)?,
        ) {}
    }

    private class FakeMeasureScope(private val backingDensity: Density) : MeasureScope {
        override val density: Float
            get() = backingDensity.density

        override val fontScale: Float
            get() = backingDensity.fontScale

        override val layoutDirection: LayoutDirection = LayoutDirection.Ltr

        override fun layout(
            width: Int,
            height: Int,
            alignmentLines: Map<AlignmentLine, Int>,
            rulers: (androidx.compose.ui.layout.RulerScope.() -> Unit)?,
            placementBlock: Placeable.PlacementScope.() -> Unit,
        ): MeasureResult =
            object : MeasureResult {
                override val width: Int = width
                override val height: Int = height
                override val alignmentLines: Map<AlignmentLine, Int> = alignmentLines
                override val rulers = rulers

                override fun placeChildren() {}
            }
    }
}
