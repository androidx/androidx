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

package androidx.wear.compose.material3.internal.scaffold

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastForEach
import androidx.compose.ui.util.fastMap
import androidx.wear.compose.foundation.ScrollInfoProvider
import androidx.wear.compose.material3.ScreenScaffoldDefaults
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

@Composable
internal fun BoxScope.ScreenScaffoldEdgeButtonContent(
    scrollInfoProvider: ScrollInfoProvider,
    edgeButton: @Composable BoxScope.() -> Unit,
    edgeButtonSpacing: Dp,
    innerContentPadding: PaddingValues,
    content: @Composable BoxScope.(PaddingValues) -> Unit,
) {
    val localDensity = LocalDensity.current
    val effectiveEdgeButtonSpacing =
        (edgeButtonSpacing - ScreenScaffoldDefaults.EdgeButtonMinSpacing).coerceAtLeast(0.dp)
    // Adds the gap between content and edge button.
    val lastItemOffsetCorrection = with(localDensity) { effectiveEdgeButtonSpacing.toPx() }
    val edgeButtonHeightAnimationThresholdPx =
        with(localDensity) { EDGE_BUTTON_HEIGHT_ANIMATION_THRESHOLD.toPx() }
    // Previews render a single frame, so the edge button would never be revealed by the height
    // animation below. Show it at its target height directly instead.
    val isInspectionMode = LocalInspectionMode.current

    var intrinsicButtonHeight by remember(edgeButton) { mutableStateOf<Float?>(null) }
    // Shared between derivedStateOf (for the animation snapshotFlow below) and
    // dynamicHeight (which calls it directly in inspection mode because subcomposing
    // SlotsEnum.Main after measuring SlotsEnum.EdgeButton advances the global snapshot
    // mid-measure and drops DynamicHeightNode's subscription to derivedStateOf).
    val calculateEdgeButtonTargetHeightFn =
        remember(scrollInfoProvider, lastItemOffsetCorrection) {
            { (scrollInfoProvider.lastItemOffset - lastItemOffsetCorrection).coerceAtLeast(0f) }
        }
    val currentEdgeButtonTargetHeight by
        remember(calculateEdgeButtonTargetHeightFn) {
            derivedStateOf(calculateEdgeButtonTargetHeightFn)
        }
    val edgeButtonAnimatedHeight = remember { Animatable(currentEdgeButtonTargetHeight) }

    // Remember lambdas to avoid re-evaluations on recomposition.
    val edgeButtonContent: @Composable () -> Unit =
        remember(edgeButton, calculateEdgeButtonTargetHeightFn, isInspectionMode) {
            {
                Box(
                    contentAlignment = Alignment.BottomCenter,
                    content = edgeButton,
                    modifier =
                        Modifier.align(Alignment.BottomCenter).dynamicHeight(
                            onIntrinsicHeightMeasured = {
                                if (intrinsicButtonHeight != it) {
                                    intrinsicButtonHeight = it
                                }
                            }
                        ) {
                            if (isInspectionMode) {
                                calculateEdgeButtonTargetHeightFn()
                            } else {
                                edgeButtonAnimatedHeight.value
                            }
                        },
                )
            }
        }
    val mainContent: @Composable () -> Unit =
        remember(innerContentPadding, effectiveEdgeButtonSpacing, content) {
            {
                content(
                    // Replace bottom content padding adjusted for the edge button.
                    ReplacePaddingValues(
                        innerContentPadding,
                        with(localDensity) {
                            (intrinsicButtonHeight?.toDp() ?: 0.dp) + effectiveEdgeButtonSpacing
                        },
                    )
                )
            }
        }

    SubcomposeLayout { constraints ->
        // Measure the EdgeButton first, to ensure that intrinsicButtonHeight is updated
        // before we measure the rest of the content.
        val edgeButtonMeasurable =
            subcompose(SlotsEnum.EdgeButton, edgeButtonContent).first().measure(constraints)

        val mainMeasurables =
            subcompose(SlotsEnum.Main, mainContent).fastMap { it.measure(constraints) }

        layout(constraints.maxWidth, constraints.maxHeight) {
            mainMeasurables.fastForEach { it.place(0, 0) }
            edgeButtonMeasurable.place(0, 0)
        }
    }

    if (!isInspectionMode) {
        LaunchedEffect(
            scrollInfoProvider,
            lastItemOffsetCorrection,
            edgeButtonAnimatedHeight,
            edgeButtonHeightAnimationThresholdPx,
        ) {
            snapshotFlow {
                Pair(scrollInfoProvider.isScrollInProgress, currentEdgeButtonTargetHeight)
            }
                .collectLatest { (isScrollInProgress, edgeButtonTargetHeight) ->
                    if (isScrollInProgress) {
                        // During a scroll, we add no animations, just keep the animated
                        // height updated with the target.
                        edgeButtonAnimatedHeight.snapTo(edgeButtonTargetHeight)
                    } else if (
                        // Start an animation if we are far off the required target, or
                        // retarget an animation if we have one already in progress, to
                        // ensure we end where we need.
                        abs(edgeButtonTargetHeight - edgeButtonAnimatedHeight.value) >
                            edgeButtonHeightAnimationThresholdPx ||
                            edgeButtonAnimatedHeight.isRunning
                    ) {
                        launch {
                            edgeButtonAnimatedHeight.animateTo(
                                targetValue = edgeButtonTargetHeight,
                                animationSpec = DEFAULT_EDGE_BUTTON_ANIMATION_SPEC,
                            )
                        }
                    } else if (edgeButtonAnimatedHeight.value != edgeButtonTargetHeight) {
                        // We are close enough, and no animation is running, just snap to
                        // the target value.
                        edgeButtonAnimatedHeight.snapTo(edgeButtonTargetHeight)
                    }
                }
        }
    }
}

private enum class SlotsEnum {
    Main,
    EdgeButton,
}

// Sets the height that will be used down the line, using a state as parameter, to avoid
// recompositions when the height changes.
private fun Modifier.dynamicHeight(
    onIntrinsicHeightMeasured: (Float) -> Unit,
    heightState: () -> Float,
) = this.then(DynamicHeightElement(onIntrinsicHeightMeasured, heightState))

// Following classes 'inspired' by 'WrapContentElement' / 'WrapContentNode'
private class DynamicHeightElement(
    val onIntrinsicHeightMeasured: (Float) -> Unit,
    val heightState: () -> Float,
) : ModifierNodeElement<DynamicHeightNode>() {
    override fun create(): DynamicHeightNode =
        DynamicHeightNode(onIntrinsicHeightMeasured, heightState)

    override fun update(node: DynamicHeightNode) {
        node.heightState = heightState
        node.onIntrinsicHeightMeasured = onIntrinsicHeightMeasured
        // Ensure we reset this if the node is reused in a different part of the tree.
        node.lastMeasuredIntrinsicHeight = -1
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "DynamicHeightElement"
    }

    override fun equals(other: Any?) =
        other is DynamicHeightElement &&
            heightState === other.heightState &&
            onIntrinsicHeightMeasured === other.onIntrinsicHeightMeasured

    override fun hashCode() = 31 * heightState.hashCode() + onIntrinsicHeightMeasured.hashCode()
}

private class DynamicHeightNode(
    var onIntrinsicHeightMeasured: (Float) -> Unit,
    var heightState: () -> Float,
) : LayoutModifierNode, Modifier.Node() {
    var lastMeasuredIntrinsicHeight: Int = -1

    // This modifier is similar to .fillMaxWidth().height(heightState.value) but we observe the
    // state in the measurement pass, not on Composition.
    override fun MeasureScope.measure(
        measurable: Measurable,
        constraints: Constraints,
    ): MeasureResult {
        val intrinsicHeight = measurable.maxIntrinsicHeight(constraints.maxWidth)
        if (lastMeasuredIntrinsicHeight != intrinsicHeight) {
            onIntrinsicHeightMeasured(intrinsicHeight.toFloat())
            lastMeasuredIntrinsicHeight = intrinsicHeight
        }

        val height = heightState().roundToInt()
        val wrappedConstraints =
            Constraints(constraints.maxWidth, constraints.maxWidth, height, height)
        val placeable = measurable.measure(wrappedConstraints)
        // Report that we take the full space, and BottomCenter align the content.
        val wrapperWidth = constraints.maxWidth
        val wrapperHeight = constraints.maxHeight
        return layout(wrapperWidth, wrapperHeight) {
            val position =
                IntOffset(
                    x = (wrapperWidth - placeable.width) / 2,
                    y = wrapperHeight - placeable.height,
                )
            placeable.place(position)
        }
    }
}

private class ReplacePaddingValues(paddingValues: PaddingValues, val bottomPadding: Dp) :
    PaddingValues by paddingValues {
    override fun calculateBottomPadding(): Dp = bottomPadding
}

private val EDGE_BUTTON_HEIGHT_ANIMATION_THRESHOLD = 16.dp
private val DEFAULT_EDGE_BUTTON_ANIMATION_SPEC: AnimationSpec<Float> =
    spring(stiffness = Spring.StiffnessMediumLow)
