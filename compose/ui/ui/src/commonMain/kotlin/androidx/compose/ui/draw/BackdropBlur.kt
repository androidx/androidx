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

package androidx.compose.ui.draw

import androidx.annotation.FloatRange
import androidx.compose.runtime.Stable
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.ReusableGraphicsLayerScope
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.blur.BlurRadiusSpec
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.Nodes
import androidx.compose.ui.node.SemanticsModifierNode
import androidx.compose.ui.node.invalidateSemantics
import androidx.compose.ui.node.requireCoordinator
import androidx.compose.ui.node.updateLayerBlock
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.shape
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize

/**
 * Configures the layer of a [backdropBlur].
 *
 * Runs when the backdrop blur layer is configured. Inherits [Density] to resolve [Dp] values
 * directly.
 */
public sealed interface BackdropBlurScope : Density {
    /** Size of the blurred layer in [Dp], the coordinate space of gradient geometry. */
    public val size: DpSize

    /**
     * Varying blur radius configuration across the surface.
     *
     * Defaults to `BlurRadiusSpec.uniform(0.dp)` (no blur).
     */
    public var blurRadiusSpec: BlurRadiusSpec

    /**
     * Strategy used to sample pixels outside content bounds.
     *
     * Defaults to [BlurredEdgeTreatment.Rectangle].
     */
    public var edgeTreatment: BlurredEdgeTreatment

    /**
     * Intensity of monochrome procedural noise (like film grain or frosted glass texture) overlaid
     * on the blurred backdrop, in the `0f..1f` range. Values outside `0f..1f` are clamped and
     * [Float.NaN] is treated as `0f`. Defaults to `0f` (no grain).
     *
     * Grain is only rendered where a blur is active, and its cell size scales with [Density] for
     * consistent appearance across screen densities. Spatially-varying blurs scale [grainIntensity]
     * proportionally to the local blur radius relative to the configuration's maximum radius, so
     * unblurred regions stay grain-free. Applies evenly across mid-tones and fades to zero near
     * pure black and white. On Android, API 33 (Android 13) and above support grain; older versions
     * ignore it.
     *
     * @sample androidx.compose.ui.samples.BackdropBlurGrainSample
     */
    @get:FloatRange(from = 0.0, to = 1.0)
    @setparam:FloatRange(from = 0.0, to = 1.0)
    public var grainIntensity: Float
}

/**
 * Blurs content behind this composable with horizontal [radiusX] and vertical [radiusY].
 *
 * This composable's own content is drawn unblurred on top in a separate [graphicsLayer]. Draw
 * modifiers placed before [backdropBlur] are blurred as part of the backdrop, while draw modifiers
 * placed after it draw unblurred on top. To clip the blurred backdrop to a shape, pass
 * `BlurredEdgeTreatment(shape)` rather than chaining a trailing [clip] modifier.
 *
 * Captures only content drawn earlier within the same host view hierarchy; external surfaces and
 * content behind the host view are excluded. Non-positive or [Dp.Unspecified] radii apply no blur
 * along that axis, and if neither axis is positive with [BlurredEdgeTreatment.Unbounded], neither
 * blur nor clipping is applied.
 *
 * On Android, supported on API 31 (Android 12) and above. Ignored on older Android versions,
 * unsupported platforms, or when [RenderEffect.isSupported] returns `false`, while clipping from
 * [edgeTreatment] still applies. See [GraphicsLayerScope.backdropRenderEffect] for additional
 * backdrop limitations.
 *
 * @param radiusX horizontal blur radius
 * @param radiusY vertical blur radius
 * @param edgeTreatment strategy used to render pixels outside content bounds. With a shaped
 *   treatment, the layer sets [GraphicsLayerScope.clip] to that shape and samples only inside the
 *   bounds; with [BlurredEdgeTreatment.Unbounded], the layer is unclipped and samples the
 *   surrounding backdrop, fading out around its bounds.
 * @return a [Modifier] that applies the backdrop blur
 * @sample androidx.compose.ui.samples.AsymmetricBackdropBlurSample
 * @see blur
 * @see graphicsLayer
 */
@Stable
public fun Modifier.backdropBlur(
    radiusX: Dp,
    radiusY: Dp,
    edgeTreatment: BlurredEdgeTreatment = BlurredEdgeTreatment.Rectangle,
): Modifier = this then BackdropBlurElement(radiusX, radiusY, edgeTreatment)

/**
 * Blurs content behind this composable with a uniform [radius].
 *
 * This composable's own content is drawn unblurred on top in a separate [graphicsLayer]. Draw
 * modifiers placed before [backdropBlur] are blurred as part of the backdrop, while draw modifiers
 * placed after it draw unblurred on top. To clip the blurred backdrop to a shape, pass
 * `BlurredEdgeTreatment(shape)` rather than chaining a trailing [clip] modifier.
 *
 * Captures only content drawn earlier within the same host view hierarchy; external surfaces and
 * content behind the host view are excluded. A non-positive or [Dp.Unspecified] [radius] applies no
 * blur, and with [BlurredEdgeTreatment.Unbounded], neither blur nor clipping is applied.
 *
 * On Android, supported on API 31 (Android 12) and above. Ignored on older Android versions,
 * unsupported platforms, or when [RenderEffect.isSupported] returns `false`, while clipping from
 * [edgeTreatment] still applies. See [GraphicsLayerScope.backdropRenderEffect] for additional
 * backdrop limitations.
 *
 * @param radius blur radius along both the x and y axes
 * @param edgeTreatment strategy used to render pixels outside content bounds. With a shaped
 *   treatment, the layer sets [GraphicsLayerScope.clip] to that shape and samples only inside the
 *   bounds; with [BlurredEdgeTreatment.Unbounded], the layer is unclipped and samples the
 *   surrounding backdrop, fading out around its bounds.
 * @return a [Modifier] that applies the backdrop blur
 * @sample androidx.compose.ui.samples.BackdropBlurSample
 * @see blur
 * @see graphicsLayer
 */
@Stable
public fun Modifier.backdropBlur(
    radius: Dp,
    edgeTreatment: BlurredEdgeTreatment = BlurredEdgeTreatment.Rectangle,
): Modifier = backdropBlur(radius, radius, edgeTreatment)

/**
 * Blurs content behind this composable according to [blurRadiusSpec].
 *
 * This composable's own content is drawn unblurred on top in a separate [graphicsLayer]. Draw
 * modifiers placed before [backdropBlur] are blurred as part of the backdrop, while draw modifiers
 * placed after it draw unblurred on top. To clip the blurred backdrop to a shape, pass
 * `BlurredEdgeTreatment(shape)` rather than chaining a trailing [clip] modifier.
 *
 * Captures only content drawn earlier within the same host view hierarchy; external surfaces and
 * content behind the host view are excluded.
 *
 * On Android, API 31 (Android 12) and above support uniform radii, and API 33 (Android 13) and
 * above support spatially-varying radii (gradients and custom shaders) and [grainIntensity].
 * Ignored on older Android versions, unsupported platforms, or when [RenderEffect.isSupported]
 * returns `false`, while clipping from [edgeTreatment] still applies. See
 * [GraphicsLayerScope.backdropRenderEffect] for additional backdrop limitations.
 *
 * @param blurRadiusSpec blur radius configuration across the surface
 * @param edgeTreatment strategy used to render pixels outside content bounds. With a shaped
 *   treatment, the layer sets [GraphicsLayerScope.clip] to that shape and samples only inside the
 *   bounds. With [BlurredEdgeTreatment.Unbounded], the layer is unclipped; a uniform
 *   [BlurRadiusSpec] samples the surrounding backdrop and fades out around the bounds, while a
 *   spatially-varying spec stays within the bounds.
 * @param grainIntensity intensity of monochrome procedural noise (like film grain or frosted glass
 *   texture) overlaid on the blurred backdrop, in the `0f..1f` range; see
 *   [BackdropBlurScope.grainIntensity]
 * @return a [Modifier] that applies the backdrop blur
 * @sample androidx.compose.ui.samples.ProgressiveBackdropBlurSample
 * @sample androidx.compose.ui.samples.BackdropBlurGrainSample
 * @see blur
 * @see graphicsLayer
 */
@Stable
public fun Modifier.backdropBlur(
    blurRadiusSpec: BlurRadiusSpec,
    edgeTreatment: BlurredEdgeTreatment = BlurredEdgeTreatment.Rectangle,
    @FloatRange(from = 0.0, to = 1.0) grainIntensity: Float = 0f,
): Modifier =
    this then BackdropBlurSpecElement(blurRadiusSpec, edgeTreatment, clampGrain(grainIntensity))

/**
 * Blurs content behind this composable with properties configured in [block].
 *
 * This composable's own content is drawn unblurred on top in a separate [graphicsLayer]. Draw
 * modifiers placed before [backdropBlur] are blurred as part of the backdrop, while draw modifiers
 * placed after it draw unblurred on top. To clip the blurred backdrop to a shape, set
 * [BackdropBlurScope.edgeTreatment] to `BlurredEdgeTreatment(shape)` rather than chaining a
 * trailing [clip] modifier.
 *
 * Reading state inside [block] updates the layer during the draw phase without triggering
 * recomposition or relayout. [block] may be invoked multiple times (for example when configuring
 * the layer or resolving semantics) and should avoid heavy work or side effects. If [block] assigns
 * [BackdropBlurScope.blurRadiusSpec] multiple times, the last assignment wins.
 *
 * Captures only content drawn earlier within the same host view hierarchy; external surfaces and
 * content behind the host view are excluded. With a shaped [BackdropBlurScope.edgeTreatment], the
 * layer sets [GraphicsLayerScope.clip] to that shape and samples only inside the bounds; with
 * [BlurredEdgeTreatment.Unbounded], a uniform [BlurRadiusSpec] samples the surrounding backdrop and
 * fades out around the bounds, while a spatially-varying spec stays within the bounds.
 *
 * On Android, API 31 (Android 12) and above support uniform radii, and API 33 (Android 13) and
 * above support spatially-varying radii (gradients and custom shaders) and
 * [BackdropBlurScope.grainIntensity]. Ignored on older Android versions, unsupported platforms, or
 * when [RenderEffect.isSupported] returns `false`, while clipping from
 * [BackdropBlurScope.edgeTreatment] still applies. See [GraphicsLayerScope.backdropRenderEffect]
 * for additional backdrop limitations.
 *
 * @param block configuration block run against [BackdropBlurScope]
 * @return a [Modifier] that applies the backdrop blur
 * @sample androidx.compose.ui.samples.ScrollDrivenBackdropBlurSample
 * @see blur
 * @see graphicsLayer
 */
@Stable
public fun Modifier.backdropBlur(block: BackdropBlurScope.() -> Unit): Modifier =
    this then BackdropBlurBlockElement(block)

private val BackdropUniformZero: BlurRadiusSpec = BlurRadiusSpec.uniform(0.dp)

private class BackdropBlurScopeImpl : BackdropBlurScope {
    override var size: DpSize = DpSize.Zero
    override var blurRadiusSpec: BlurRadiusSpec = BackdropUniformZero
    override var edgeTreatment: BlurredEdgeTreatment = BlurredEdgeTreatment.Rectangle
    override var grainIntensity: Float = 0f
        set(value) {
            field = clampGrain(value)
        }

    var currentDensity: Density = Density(1f)
    override val density: Float
        get() = currentDensity.density

    override val fontScale: Float
        get() = currentDensity.fontScale

    fun reset() {
        blurRadiusSpec = BackdropUniformZero
        edgeTreatment = BlurredEdgeTreatment.Rectangle
        grainIntensity = 0f
    }
}

private abstract class BaseBackdropBlurNode :
    Modifier.Node(), LayoutModifierNode, SemanticsModifierNode {

    override val shouldAutoInvalidate: Boolean
        get() = false

    override val isImportantForBounds: Boolean
        get() = false

    private var previousEffect: RenderEffect? = null

    protected abstract val layerBlock: GraphicsLayerScope.() -> Unit

    protected fun reuseOrCache(created: RenderEffect): RenderEffect {
        val previous = previousEffect
        if (created == previous) return previous
        previousEffect = created
        return created
    }

    protected fun clearCachedEffect() {
        previousEffect = null
    }

    protected fun GraphicsLayerScope.applyBackdropLayer(
        effect: RenderEffect?,
        treatment: BlurredEdgeTreatment,
    ) {
        val maskShape = treatment.shape
        backdropRenderEffect = effect
        clip = maskShape != null
        shape = maskShape ?: RectangleShape
    }

    protected fun GraphicsLayerScope.applyBackdropSpec(
        spec: BlurRadiusSpec,
        treatment: BlurredEdgeTreatment,
        grainIntensity: Float,
    ) {
        val tileMode = if (treatment.shape == null) TileMode.Decal else TileMode.Clamp
        val effect =
            if (spec == BackdropUniformZero) {
                clearCachedEffect()
                null
            } else {
                val snapshotDensity =
                    (this as? ReusableGraphicsLayerScope)?.graphicsDensity
                        ?: Density(density, fontScale)
                reuseOrCache(
                    spec.createRenderEffect(size, snapshotDensity, tileMode, grainIntensity)
                )
            }
        applyBackdropLayer(effect, treatment)
    }

    override fun onDetach() {
        clearCachedEffect()
    }

    /** Re-applies the layer block (e.g. after properties are updated) without re-measuring. */
    fun invalidateBlock() {
        updateLayerBlock(layerBlock)
    }

    override fun MeasureScope.measure(
        measurable: Measurable,
        constraints: Constraints,
    ): MeasureResult {
        val placeable = measurable.measure(constraints)
        return layout(placeable.width, placeable.height) {
            placeable.placeWithLayer(0, 0, layerBlock = layerBlock)
        }
    }
}

private class BackdropBlurRadiiNode(
    var radiusX: Dp,
    var radiusY: Dp,
    var edgeTreatment: BlurredEdgeTreatment,
) : BaseBackdropBlurNode() {

    override val layerBlock: GraphicsLayerScope.() -> Unit = {
        val treatment = edgeTreatment
        val tileMode = if (treatment.shape == null) TileMode.Decal else TileMode.Clamp
        val horizontalBlurPixels = radiusX.toPx()
        val verticalBlurPixels = radiusY.toPx()
        val rx =
            if (horizontalBlurPixels.isFinite() && horizontalBlurPixels > 0f) {
                horizontalBlurPixels
            } else {
                0f
            }
        val ry =
            if (verticalBlurPixels.isFinite() && verticalBlurPixels > 0f) {
                verticalBlurPixels
            } else {
                0f
            }
        val effect =
            if (rx > 0f || ry > 0f) {
                reuseOrCache(BlurEffect(rx, ry, tileMode))
            } else {
                clearCachedEffect()
                null
            }
        applyBackdropLayer(effect, treatment)
    }

    override fun SemanticsPropertyReceiver.applySemantics() {
        val maskShape = edgeTreatment.shape ?: return
        this.shape = maskShape
    }
}

private class BackdropBlurSpecNode(
    var blurRadiusSpec: BlurRadiusSpec,
    var edgeTreatment: BlurredEdgeTreatment,
    var grainIntensity: Float,
) : BaseBackdropBlurNode() {

    override val layerBlock: GraphicsLayerScope.() -> Unit = {
        applyBackdropSpec(blurRadiusSpec, edgeTreatment, grainIntensity)
    }

    override fun SemanticsPropertyReceiver.applySemantics() {
        val maskShape = edgeTreatment.shape ?: return
        this.shape = maskShape
    }
}

private class BackdropBlurBlockNode(var block: BackdropBlurScope.() -> Unit) :
    BaseBackdropBlurNode() {

    private val scope = BackdropBlurScopeImpl()

    override val layerBlock: GraphicsLayerScope.() -> Unit = {
        scope.size = size.toDpSize()
        scope.currentDensity = this
        scope.reset()
        scope.block()
        applyBackdropSpec(scope.blurRadiusSpec, scope.edgeTreatment, scope.grainIntensity)
    }

    override fun onDetach() {
        super.onDetach()
        scope.reset()
        scope.currentDensity = Density(1f)
    }

    override fun SemanticsPropertyReceiver.applySemantics() {
        val layerCoordinator = requireCoordinator(Nodes.Layout).wrapped ?: return
        val shape: Shape
        val clip: Boolean
        if (!layerCoordinator.wasLayerBlockInvoked) {
            val layoutDensity = layerCoordinator.layoutNode.density
            scope.size = with(layoutDensity) { layerCoordinator.size.toSize().toDpSize() }
            scope.currentDensity = layoutDensity
            scope.reset()
            Snapshot.withoutReadObservation { scope.block() }
            val maskShape = scope.edgeTreatment.shape
            shape = maskShape ?: RectangleShape
            clip = maskShape != null
        } else {
            shape = layerCoordinator.lastShape
            clip = layerCoordinator.lastClip
        }

        if (clip) {
            this.shape = shape
        }
    }
}

private data class BackdropBlurElement(
    val radiusX: Dp,
    val radiusY: Dp,
    val edgeTreatment: BlurredEdgeTreatment,
) : ModifierNodeElement<BackdropBlurRadiiNode>() {
    override fun create(): BackdropBlurRadiiNode =
        BackdropBlurRadiiNode(
            radiusX = radiusX,
            radiusY = radiusY,
            edgeTreatment = edgeTreatment,
        )

    override fun update(node: BackdropBlurRadiiNode) {
        val edgeTreatmentChanged = node.edgeTreatment != edgeTreatment
        node.radiusX = radiusX
        node.radiusY = radiusY
        node.edgeTreatment = edgeTreatment
        node.invalidateBlock()
        if (edgeTreatmentChanged) {
            node.invalidateSemantics()
        }
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "backdropBlur"
        properties["radiusX"] = radiusX
        properties["radiusY"] = radiusY
        properties["edgeTreatment"] = edgeTreatment
    }
}

private data class BackdropBlurSpecElement(
    val blurRadiusSpec: BlurRadiusSpec,
    val edgeTreatment: BlurredEdgeTreatment,
    val grainIntensity: Float,
) : ModifierNodeElement<BackdropBlurSpecNode>() {
    override fun create(): BackdropBlurSpecNode =
        BackdropBlurSpecNode(
            blurRadiusSpec = blurRadiusSpec,
            edgeTreatment = edgeTreatment,
            grainIntensity = grainIntensity,
        )

    override fun update(node: BackdropBlurSpecNode) {
        val edgeTreatmentChanged = node.edgeTreatment != edgeTreatment
        node.blurRadiusSpec = blurRadiusSpec
        node.edgeTreatment = edgeTreatment
        node.grainIntensity = grainIntensity
        node.invalidateBlock()
        if (edgeTreatmentChanged) {
            node.invalidateSemantics()
        }
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "backdropBlur"
        properties["blurRadiusSpec"] = blurRadiusSpec
        properties["edgeTreatment"] = edgeTreatment
        properties["grainIntensity"] = grainIntensity
    }
}

private class BackdropBlurBlockElement(val block: BackdropBlurScope.() -> Unit) :
    ModifierNodeElement<BackdropBlurBlockNode>() {
    override fun create(): BackdropBlurBlockNode = BackdropBlurBlockNode(block = block)

    override fun update(node: BackdropBlurBlockNode) {
        node.block = block
        node.invalidateBlock()
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "backdropBlur"
        properties["block"] = block
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is BackdropBlurBlockElement) return false
        return block === other.block
    }

    override fun hashCode(): Int = block.hashCode()
}
