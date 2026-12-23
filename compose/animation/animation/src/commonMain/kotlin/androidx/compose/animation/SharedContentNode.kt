/*
 * Copyright 2024 The Android Open Source Project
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

package androidx.compose.animation

import androidx.compose.animation.core.AnimationVector4D
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.spring
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.layout.ApproachLayoutModifierNode
import androidx.compose.ui.layout.ApproachMeasureScope
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.modifier.ModifierLocalModifierNode
import androidx.compose.ui.modifier.modifierLocalMapOf
import androidx.compose.ui.modifier.modifierLocalOf
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.ObserverModifierNode
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.node.observeReads
import androidx.compose.ui.node.requireDensity
import androidx.compose.ui.node.requireGraphicsContext
import androidx.compose.ui.node.requireLayoutCoordinates
import androidx.compose.ui.node.requireLayoutDirection
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalLocaleList
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
import androidx.compose.ui.unit.roundToIntSize
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.util.fastRoundToInt

internal data class SharedBoundsNodeElement(val sharedElementEntry: SharedElementEntry) :
    ModifierNodeElement<SharedBoundsNode>() {
    override fun create(): SharedBoundsNode = SharedBoundsNode(sharedElementEntry)

    override fun update(node: SharedBoundsNode) {
        node.sharedElementEntry = sharedElementEntry
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "sharedBounds"
        properties["sharedElementEntry"] = sharedElementEntry
    }
}

/**
 * SharedContentNode is a Modifier.Node that dynamically acquire target bounds and animating the
 * layout bounds for Modifier.sharedElement and Modifier.sharedBounds.
 *
 * The target bounds are calculated during the lookahead pass based for the node that is becoming
 * visible. Once the target bounds are calculated, the bounds animation will happen during the
 * approach pass.
 */
internal class SharedBoundsNode(entry: SharedElementEntry) :
    ApproachLayoutModifierNode,
    Modifier.Node(),
    DrawModifierNode,
    ModifierLocalModifierNode,
    ObserverModifierNode,
    BoundsProvider,
    CompositionLocalConsumerModifierNode {

    private var forcedHandoffBounds: Rect? = null
    private var forcedHandoffVelocity: AnimationVector4D? = null
    private var boundsBeforeDetached: Rect? = null
    override val lastBoundsInSharedTransitionScope: Rect?
        get() {
            // If the node was detached, or detached and re-attached between the query and
            // last placement, the last position is no longer attainable. Early return.
            if (!isAttached) return null

            // Is attached, but not yet placed
            if (!isPlaced) return boundsBeforeDetached
            // TODO: Use the local bounding box and convert the size back to local size to
            // animate constraints when we build support for matrix transform in lookahead
            // coordinates, hence shared elements.
            return Rect(
                rootCoords.localPositionOf(approachCoordinates),
                approachCoordinates.size.toSize(),
            )
        }

    override fun calculateAlternativeTargetBounds(targetBoundsBeforeDisposed: Rect): Rect? {
        return sharedElementEntry.calculateTargetBounds(targetBoundsBeforeDisposed)
    }

    private var resolvedTransformState: SharedMutableTransformState? = null

    override val modifierLocalTransformState: SharedMutableTransformState?
        get() {
            if (!isAttached) return null
            var state = resolvedTransformState
            if (state == null) {
                state = ModifierLocalSharedMutableTransformState.current
                resolvedTransformState = state
            }
            return state
        }

    override val layoutDirection: LayoutDirection?
        get() = if (isAttached) requireLayoutDirection() else null

    override val density: Density?
        get() = if (isAttached) requireDensity() else null

    private val approachCoordinates: LayoutCoordinates
        get() = requireLayoutCoordinates()

    private var isPlaced: Boolean = false

    private val rootCoords: LayoutCoordinates
        get() = sharedElement.scope.root

    var sharedElementEntry: SharedElementEntry = entry
        internal set(value) {
            if (value != field) {
                // State changed!
                field.isAttached = false
                field = value
                value.isAttached = isAttached
                if (isAttached) {
                    setup()
                    onObservedReadsChanged()
                }
            }
        }

    private fun requireLookaheadLayoutCoordinates(): LayoutCoordinates =
        with(sharedElementEntry.sharedElement.scope) {
            requireLayoutCoordinates().toLookaheadCoordinates()
        }

    private val boundsAnimation: BoundsAnimation
        get() = sharedElementEntry.boundsAnimation

    private var layer: GraphicsLayer?
        get() = sharedElementEntry.layer
        set(value) {
            val oldLayer = sharedElementEntry.layer
            if (value != oldLayer) {
                oldLayer?.let { requireGraphicsContext().releaseGraphicsLayer(it) }
                sharedElementEntry.layer = value
            }
        }

    private val sharedElement: SharedElement
        get() = sharedElementEntry.sharedElement

    override val providedValues =
        modifierLocalMapOf(ModifierLocalSharedElementInternalState to entry)

    private fun setup() {
        provide(ModifierLocalSharedElementInternalState, sharedElementEntry)
        sharedElementEntry.parentState = ModifierLocalSharedElementInternalState.current
        layer = null
        isPlaced = false
        sharedElementEntry.boundsProvider = this
    }

    @Suppress("SuspiciousCompositionLocalModifierRead")
    override fun onAttach() {
        super.onAttach()
        setup()
        sharedElementEntry.isAttached = true
        onObservedReadsChanged()
    }

    override fun onDetach() {
        super.onDetach()
        resolvedTransformState = null
        val rootCoords = sharedElement.scope.nullableRoot
        // If rootCoords is null, it means the shared transition root has never been placed when
        // this detaching happens. Skip the last-bounds calculation in that case.
        if (rootCoords != null) {
            boundsBeforeDetached =
                if (rootCoords.isAttached && isPlaced) {
                    // Grab the bounds position using positionInRoot to leverage cached positions
                    // from
                    // RectList.
                    Rect(
                        approachCoordinates.positionInRoot() - rootCoords.positionInRoot(),
                        approachCoordinates.size.toSize(),
                    )
                } else {
                    // SharedTransitionLayout has been detached already. No need to track position
                    // any more, as the shared element will no longer be valid.
                    null
                }
        }
        layer = null
        sharedElementEntry.parentState = null
        sharedElementEntry.boundsProvider = null
        sharedElementEntry.isAttached = false
        isPlaced = false
    }

    override fun onReset() {
        super.onReset()
        boundsBeforeDetached = null
        layer = null
    }

    override fun MeasureScope.measure(
        measurable: Measurable,
        constraints: Constraints,
    ): MeasureResult {
        // Lookahead pass: Record lookahead size and lookahead coordinates
        val placeable = measurable.measure(constraints)
        return layout(placeable.width, placeable.height) {
            placeable.place(0, 0)
            // Update the lookahead result after child placement, so that child has an
            // opportunity to use its placement to influence the bounds animation.
            sharedElement.onLookaheadPlaced(this, sharedElementEntry)
        }
    }

    private var textMeasurer: TextMeasurer? = null
    private var lookaheadAnimationVisualDebugHelper: LookaheadAnimationVisualDebugHelper? = null
    private var currentResolver: FontFamily.Resolver? = null
    private var currentLocaleList: LocaleList? = null
    private var currentDensity: Density? = null
    private var currentLayoutDirection: LayoutDirection? = null

    // Match outlives transition. i.e. user didn't remove the not-visible shared element from
    // the tree. In this case, the not visible shared element follows the visible shared
    // element layout.
    private fun Placeable.PlacementScope.approachPlaceMatchBeyondTransition(
        placeable: Placeable,
        currentBounds: Rect,
    ) {
        if (!boundsAnimation.target) {
            // Match is found, but is not visible: Derive measured size & position
            // from the target bounds.
            val bounds = currentBounds
            // If current bounds is null in this case, it means the target has never
            // been placed.
            val (x, y) =
                coordinates?.let {
                    val positionInScope = rootCoords.localPositionOf(it, Offset.Zero)
                    (bounds.topLeft - positionInScope).round()
                } ?: IntOffset.Zero

            placeable.place(x, y)
        } else {
            placeable.place(0, 0)
        }
    }

    /**
     * Places *matched* shared element during transition. In this placement, we will be placing
     * based on the bounds transform of shared elements. Animations are also initialized in this
     * placement.
     */
    internal fun Placeable.PlacementScope.approachPlaceMatchInTransition(
        placeable: Placeable,
        targetData: TargetData,
        currentBounds: Rect,
    ) {
        val coordinates = coordinates
        if (coordinates == null) {
            // Shallow placement. Skip this placement and defer to the real placement.
            placeable.place(0, 0)
            return
        }

        val activeMatchRemoved = !sharedElement.state.activeMatchFound
        val positionInScope = rootCoords.localPositionOf(coordinates, Offset.Zero)
        // Start animation if needed
        // Once the animation starts, we will only change target bounds when the target
        // structural offset changes. When MFR (e.g. scrolling) changes, we will track the
        // current MFR, and apply the total offset incurred since the start of the animation
        // (i.e. currentMfr - initialMfr) directly to the animated value.
        val targetBounds = targetData.targetBounds
        var spec: FiniteAnimationSpec<Rect>? = null
        var actualIsLookaheadAnimationVisualDebuggingEnabled = false
        if (isLookaheadAnimationVisualDebuggingEnabled) {
            actualIsLookaheadAnimationVisualDebuggingEnabled =
                currentValueOf(LocalLookaheadAnimationVisualDebugConfig) != null
        }
        if (activeMatchRemoved) {
            if (actualIsLookaheadAnimationVisualDebuggingEnabled) {
                val boundsTransform = BoundsTransform { _, _ ->
                    spring(visibilityThreshold = Rect.VisibilityThreshold)
                }
                spec = boundsTransform.createAnimationSpec(currentBounds, targetBounds)
            }
            boundsAnimation.animate(
                currentBounds,
                targetData.targetBounds,
                BoundsTransform { _, _ -> spring(visibilityThreshold = Rect.VisibilityThreshold) },
                forcedInitialValue = forcedHandoffBounds,
                forcedInitialVelocity = forcedHandoffVelocity,
            )
        } else {
            if (actualIsLookaheadAnimationVisualDebuggingEnabled) {
                spec = spring()
            }
            boundsAnimation.animate(
                currentBounds,
                targetData.targetBounds,
                forcedInitialValue = forcedHandoffBounds,
                forcedInitialVelocity = forcedHandoffVelocity,
            )
        }
        if (actualIsLookaheadAnimationVisualDebuggingEnabled) {
            if (lookaheadAnimationVisualDebugHelper != null) {
                lookaheadAnimationVisualDebugHelper!!.calculatePath(
                    spec!!,
                    currentBounds,
                    targetBounds,
                )
            }
        }
        forcedHandoffBounds = null
        forcedHandoffVelocity = null

        val animatedBounds = boundsAnimation.value
        val topLeft: Offset
        val animatedTopLeft = animatedBounds?.let {
            targetData.calculateOffsetFromDirectManipulation(it)
        }

        val mutableTransformState = sharedElementEntry.activeMutableTransformState
        val isMutating = mutableTransformState != null && mutableTransformState.isMutating
        val baseBounds =
            if (animatedTopLeft == null) {
                Rect(positionInScope, coordinates.size.toSize())
            } else {
                Rect(animatedTopLeft, animatedBounds.size)
            }
        val soughtBounds =
            if (isMutating && sharedElementEntry.shouldSeekDuringDeferredTransition) {
                seekBounds(baseBounds, mutableTransformState)
            } else {
                null
            }

        if (boundsAnimation.target || activeMatchRemoved) {
            // The visible shared element defines the current bounds, either through animation
            // or when the animation is finished through its own position.

            val bounds = soughtBounds ?: baseBounds
            topLeft = bounds.topLeft

            sharedElement.state.updateBounds(bounds)
            sharedTransitionDebug {
                "animated bounds: $bounds," +
                    " target: ${targetData.targetBounds}," +
                    " scope size: ${sharedElement.scope.lookaheadRoot.size}," +
                    " ${sharedElement.state}"
            }
        } else {
            topLeft = soughtBounds?.topLeft ?: animatedTopLeft ?: currentBounds.topLeft
        }

        var finalTopLeft = topLeft
        if (isMutating && sharedElementEntry.shouldApplyContainerTransform) {
            if (!boundsAnimation.isRunning) {
                finalTopLeft = positionInScope
            }
            val parentCoords = mutableTransformState.parentLayoutCoordinates
            if (parentCoords != null && parentCoords.isAttached && rootCoords.isAttached) {
                val scale = mutableTransformState.activeScale
                val offset = mutableTransformState.activeOffset
                val transformOrigin = mutableTransformState.activeTransformOrigin

                val pivot = calculatePivot(parentCoords, rootCoords, transformOrigin)
                finalTopLeft = topLeft.transform(pivot, scale, offset)
            }
        }

        val localOffset = coordinates.localPositionOf(rootCoords, finalTopLeft)
        placeable.place(localOffset.x.fastRoundToInt(), localOffset.y.fastRoundToInt())
    }

    private fun MeasureScope.approachPlace(placeable: Placeable): MeasureResult {
        val (w, h) =
            if (sharedElement.state.matchIsOrHasBeenConfigured) {
                // found match && actively animating
                sharedElementEntry.placeholderSize.calculateSize(
                    requireLookaheadLayoutCoordinates().size,
                    IntSize(placeable.width, placeable.height),
                )
            } else {
                IntSize(placeable.width, placeable.height)
            }
        return layout(w, h) {
            isPlaced = true
            boundsBeforeDetached = null

            val matchState = sharedElement.state
            if (!sharedElementEntry.isEnabled) {
                // Early return if the state isn't enabled.
                placeable.place(0, 0)
            } else if (matchState.matchIsOrHasBeenConfigured) {
                val targetData =
                    requireNotNull(matchState.targetData) {
                        "Match State is configured, but target data is null. State = $matchState"
                    }
                val currentBounds =
                    requireNotNull(matchState.currentBounds) {
                        "Match State is configured, but current bounds is null. State = $matchState"
                    }
                if (sharedElement.scope.isTransitionActive) {
                    approachPlaceMatchInTransition(placeable, targetData, currentBounds)
                } else {
                    // Match outlives transition. i.e. user didn't remove the not-visible shared
                    // element from
                    // the tree. In this case, the not visible shared element follows the visible
                    // shared
                    // element layout.
                    approachPlaceMatchBeyondTransition(placeable, currentBounds)
                }
            } else {
                // Not matched yet, or active match not configured yet.
                placeable.place(0, 0)
            }
        }
    }

    override fun isMeasurementApproachInProgress(lookaheadSize: IntSize): Boolean {
        return sharedElementEntry.isEnabled &&
            sharedElement.foundMatch &&
            (sharedElement.scope.isTransitionActive ||
                sharedElementEntry.isDeferredEntering() ||
                sharedElementEntry.isDeferredExiting())
    }

    private fun seekBounds(
        baseBounds: Rect,
        mutableTransformState: SharedMutableTransformState,
    ): Rect? {
        val progress = mutableTransformState.resolveSharedElementProgress()
        val pendingTargetBounds = sharedElement.pendingTargetBounds
        return if (progress > 0f && pendingTargetBounds != null) {
            lerp(baseBounds, pendingTargetBounds, progress)
        } else {
            null
        }
    }

    override fun ApproachMeasureScope.approachMeasure(
        measurable: Measurable,
        constraints: Constraints,
    ): MeasureResult {
        val mutableTransformState = sharedElementEntry.activeMutableTransformState
        updateDeferredHandoffValues(mutableTransformState)

        val isSeeking =
            mutableTransformState != null &&
                sharedElementEntry.shouldSeekDuringDeferredTransition &&
                mutableTransformState.isMutating
        val baseBounds =
            forcedHandoffBounds
                ?: boundsAnimation.value
                ?: (if (isSeeking) sharedElement.state.targetData?.targetBounds else null)
                ?: sharedElement.tryInitializingCurrentBounds()

        // Approach pass. Animation may not have started, or if the animation isn't
        // running, we'll measure with current bounds.
        val resolvedConstraints =
            // When a match is found, all matches will be measured using the constraints
            // created by the target bounds, **even when there is no active transition**.
            (baseBounds?.let { if (isSeeking) seekBounds(it, mutableTransformState) ?: it else it })
                ?.let {
                    val (width, height) = it.size.roundToIntSize()
                    require(width != Constraints.Infinity && height != Constraints.Infinity) {
                        "Error: Infinite width/height is invalid. " +
                            "animated bounds: ${boundsAnimation.value}," +
                            " current bounds: ${sharedElement.state.currentBounds}"
                    }
                    Constraints.fixed(width.coerceAtLeast(0), height.coerceAtLeast(0))
                } ?: constraints
        sharedTransitionDebug {
            "approach measure constraints: $resolvedConstraints," +
                " key = ${sharedElement.key}, state: ${sharedElement.state}"
        }
        val placeable = measurable.measure(resolvedConstraints)
        return approachPlace(placeable)
    }

    private fun updateDeferredHandoffValues(mutableState: SharedMutableTransformState?) {
        val targetData = sharedElement.state.targetData ?: return
        val currentBounds = sharedElement.state.currentBounds ?: return

        if (mutableState == null || !mutableState.isHandoffActive) {
            sharedElementEntry.hasHandoffOccurred = false
            return
        }

        if (sharedElementEntry.hasHandoffOccurred) {
            return
        }

        val mfrDelta = targetData.currentMfrOffset - targetData.initialMfrOffset
        if (!sharedElementEntry.shouldApplyContainerTransform) {
            if (sharedElementEntry.shouldSeekDuringDeferredTransition) {
                forcedHandoffBounds = currentBounds.translate(-mfrDelta)
                val progressVelocity = mutableState.sharedElementProgressHandoffVelocity
                val baseBounds = boundsAnimation.value?.translate(mfrDelta)
                val targetBounds = sharedElement.pendingTargetBounds
                forcedHandoffVelocity =
                    if (baseBounds != null && targetBounds != null && progressVelocity != 0f) {
                        AnimationVector4D(
                            (targetBounds.left - baseBounds.left) * progressVelocity,
                            (targetBounds.top - baseBounds.top) * progressVelocity,
                            (targetBounds.right - baseBounds.right) * progressVelocity,
                            (targetBounds.bottom - baseBounds.bottom) * progressVelocity,
                        )
                    } else {
                        null
                    }
                sharedElementEntry.hasHandoffOccurred = true
            }
            return
        }

        val parentCoords = mutableState.parentLayoutCoordinates
        if (parentCoords == null || !parentCoords.isAttached || !rootCoords.isAttached) {
            return
        }

        val manualScale = mutableState.lastManualScale
        val manualOffset = mutableState.lastManualSlide
        val transformOrigin = mutableState.lastTransformOrigin

        val pivot = calculatePivot(parentCoords, rootCoords, transformOrigin)
        val newTopLeft = currentBounds.topLeft.transform(pivot, manualScale, manualOffset)

        val isOwnContainerMutating =
            sharedElementEntry.boundsProvider?.modifierLocalTransformState === mutableState
        val containerAppliesTransforms =
            !sharedElementEntry.shouldRenderInOverlay && isOwnContainerMutating

        val scale = if (containerAppliesTransforms) 1f else manualScale
        val newRight = newTopLeft.x + currentBounds.width * scale
        val newBottom = newTopLeft.y + currentBounds.height * scale

        forcedHandoffBounds =
            Rect(newTopLeft.x, newTopLeft.y, newRight, newBottom).translate(-mfrDelta)

        if (!containerAppliesTransforms) {
            val scaleVelocity = mutableState.scaleHandoffVelocity?.value ?: 0f
            val offsetVelocity = mutableState.slideHandoffVelocity
            val offsetVelocityX = offsetVelocity?.v1 ?: 0f
            val offsetVelocityY = offsetVelocity?.v2 ?: 0f

            val velocityLeft = (currentBounds.left - pivot.x) * scaleVelocity + offsetVelocityX
            val velocityTop = (currentBounds.top - pivot.y) * scaleVelocity + offsetVelocityY
            val velocityRight = (currentBounds.right - pivot.x) * scaleVelocity + offsetVelocityX
            val velocityBottom = (currentBounds.bottom - pivot.y) * scaleVelocity + offsetVelocityY

            forcedHandoffVelocity =
                AnimationVector4D(velocityLeft, velocityTop, velocityRight, velocityBottom)
        } else {
            forcedHandoffVelocity = null
        }

        sharedElementEntry.hasHandoffOccurred = true
    }

    override fun ContentDrawScope.draw() {
        val sharedElement = sharedElement
        val matchState = sharedElement.state
        val bounds = matchState.currentBounds
        sharedTransitionDebug {
            "ContentDrawScope.draw() invoked. Bounds size: ${bounds?.size}" +
                " for key = ${sharedElement.key}, ${sharedElementEntry.shouldRenderInOverlay}," +
                " becoming visible? ${sharedElementEntry.target}, " +
                "should render in overlay? ${sharedElementEntry.shouldRenderInOverlay}"
        }
        if (!sharedElementEntry.shouldRenderInOverlay) {
            sharedElementEntry.clipPathInOverlay = null
            layer = null
            if (sharedElementEntry.shouldRenderInPlace) {
                drawContentWithOptionalDebug(layer = null, bounds)
            }
            return
        }

        // Update clipPath
        sharedElementEntry.clipPathInOverlay =
            if (bounds != null) {
                sharedElementEntry.overlayClip.getClipPath(
                    sharedElementEntry.userState,
                    bounds,
                    layoutDirection,
                    requireDensity(),
                )
            } else {
                null
            }

        if (layer == null) {
            layer = requireGraphicsContext().createGraphicsLayer()
        }
        val layer =
            checkNotNull(sharedElementEntry.layer) {
                "Error: shared element does not have a layer for rendering in the overlay."
            }

        drawContentWithOptionalDebug(layer, bounds)
        if (sharedElementEntry.shouldRenderInPlace) {
            sharedTransitionDebug { "drawing in place. key = ${sharedElement.key}" }
            drawLayer(layer)
        }
    }

    private fun ContentDrawScope.drawContentWithOptionalDebug(
        layer: GraphicsLayer?,
        bounds: Rect?,
    ) {
        val visualDebugConfig =
            if (isLookaheadAnimationVisualDebuggingEnabled) {
                currentValueOf(LocalLookaheadAnimationVisualDebugConfig)
            } else {
                null
            }
        if (visualDebugConfig != null) {
            drawContentWithLookaheadAnimationDebug(layer, bounds, visualDebugConfig)
        } else if (layer != null) {
            layer.record {
                sharedTransitionDebug {
                    "record layer at size: ${bounds?.size} for key = ${sharedElement.key}"
                }
                this@drawContentWithOptionalDebug.drawContent()
            }
        } else {
            drawContent()
        }
    }

    private fun ContentDrawScope.drawContentWithLookaheadAnimationDebug(
        layer: GraphicsLayer?,
        bounds: Rect?,
        visualDebugConfig: LookaheadAnimationVisualDebugConfig,
    ) {

        if (lookaheadAnimationVisualDebugHelper == null) {
            lookaheadAnimationVisualDebugHelper = LookaheadAnimationVisualDebugHelper()
        }
        if (currentDensity == null) {
            currentDensity = currentValueOf(LocalDensity)
            currentLayoutDirection = currentValueOf(LocalLayoutDirection)
        }
        val strokeWeight = 2.5.dp.toPx()
        val targetData = sharedElement.state.targetData
        updateTextMeasurer(currentValueOf(LocalFontFamilyResolver), currentValueOf(LocalLocaleList))

        fun drawDebug(drawScope: ContentDrawScope) {
            if (!sharedElementEntry.isEnabled) return
            with(lookaheadAnimationVisualDebugHelper!!) {
                if (sharedElement.scope.isTransitionActive) {
                    if (sharedElement.boundsTransformIsActive) {
                        if (sharedElement.enabledEntries.size > 2) {
                            drawScope.drawMultipleMatchesElement(
                                visualDebugConfig.multipleMatchesColor,
                                visualDebugConfig.showKeyLabels,
                                sharedElement.key,
                                sharedElement.enabledEntries.size - 1,
                                textMeasurer!!,
                                strokeWeight * 3,
                            )
                        } else if (targetData != null && bounds != null) {
                            if (bounds != targetData.targetBounds) {
                                if (visualDebugConfig.showActiveElementVisualizations) {
                                    drawScope.drawLocalVisualizations(
                                        visualDebugConfig.activeElementColor,
                                        targetData.targetBounds.topLeft,
                                        targetData.size,
                                        bounds,
                                        drawScope.center,
                                        visualDebugConfig.showKeyLabels,
                                        strokeWeight,
                                        sharedElement.key,
                                        textMeasurer,
                                    )
                                }
                            } else {
                                drawScope.drawInactiveVisualizations(
                                    visualDebugConfig.inactiveElementColor,
                                    visualDebugConfig.showKeyLabels,
                                    strokeWeight,
                                    sharedElement.key,
                                    textMeasurer,
                                )
                            }
                        }
                    } else {
                        if (!sharedElement.foundMatch) {
                            drawScope.drawUnmatchedElement(
                                visualDebugConfig.unmatchedElementColor,
                                visualDebugConfig.showKeyLabels,
                                sharedElement.key,
                                textMeasurer!!,
                                strokeWeight,
                            )
                        } else {
                            drawScope.drawInactiveVisualizations(
                                visualDebugConfig.inactiveElementColor,
                                visualDebugConfig.showKeyLabels,
                                strokeWeight,
                                sharedElement.key,
                                textMeasurer,
                            )
                        }
                    }
                } else {
                    drawScope.drawInactiveVisualizations(
                        visualDebugConfig.inactiveElementColor,
                        visualDebugConfig.showKeyLabels,
                        strokeWeight,
                        sharedElement.key,
                        textMeasurer,
                    )
                }
            }
        }

        if (layer != null) {
            layer.record {
                val drawScope = this@drawContentWithLookaheadAnimationDebug
                drawScope.drawContent()
                drawDebug(drawScope)
            }
        } else {
            drawContent()
            drawDebug(this)
        }
    }

    override fun onObservedReadsChanged() {
        sharedElement.updateMatch()
        observeReads(sharedElementEntry.observationBlock)
    }

    private fun updateTextMeasurer(
        fontFamilyResolver: FontFamily.Resolver,
        localeList: LocaleList,
    ) {
        if (
            textMeasurer == null ||
                currentResolver != fontFamilyResolver ||
                currentLocaleList != localeList
        ) {
            textMeasurer =
                TextMeasurer(
                    defaultFontFamilyResolver = fontFamilyResolver,
                    defaultLocaleList = localeList,
                    defaultDensity = currentDensity!!,
                    defaultLayoutDirection = currentLayoutDirection!!,
                )
            currentResolver = fontFamilyResolver
            currentLocaleList = localeList
        }
    }
}

internal val ModifierLocalSharedElementInternalState = modifierLocalOf<SharedElementEntry?> { null }

/**
 * To make the shared element appear visually attached to its parent container during manual
 * scaling, we must apply the exact same scale transformation. Since the shared element is drawn in
 * the global overlay coordinate space, we must calculate the parent's scale pivot point in the root
 * coordinate space and use it as the pivot for the shared element's scale operation. Without this,
 * the shared element would scale around its own local center and visually drift away from its
 * expected position within the parent.
 */
internal fun calculatePivot(
    parentCoords: LayoutCoordinates,
    rootCoords: LayoutCoordinates,
    transformOrigin: TransformOrigin,
): Offset {
    val parentBoundsInRoot = rootCoords.localBoundingBoxOf(parentCoords, clipBounds = false)
    return Offset(
        parentBoundsInRoot.left + parentBoundsInRoot.width * transformOrigin.pivotFractionX,
        parentBoundsInRoot.top + parentBoundsInRoot.height * transformOrigin.pivotFractionY,
    )
}

internal fun Offset.transform(pivot: Offset, scale: Float, offset: IntOffset): Offset =
    Offset(
        x = (this.x - pivot.x) * scale + pivot.x + offset.x,
        y = (this.y - pivot.y) * scale + pivot.y + offset.y,
    )
