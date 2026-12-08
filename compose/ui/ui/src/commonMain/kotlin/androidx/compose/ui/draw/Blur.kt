/*
 * Copyright 2021 The Android Open Source Project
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
import androidx.compose.runtime.Immutable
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
 * Determines the strategy used to render pixels in the blurred result that may extend beyond the
 * bounds of the original input, for both [blur] and [backdropBlur].
 *
 * A shaped [BlurredEdgeTreatment] clips the layer to the composable's bounds and [shape]. Sampling
 * of pixels outside the bounds clamps to the nearest edge pixel. For [blur], this is recommended
 * for blurring opaque content such as an image without extending past its bounds. For
 * [backdropBlur], it restricts the blur to inside the composable's bounds and clips the
 * composable's own content to [shape].
 *
 * @see TileMode.Clamp
 *
 * Alternatively, [BlurredEdgeTreatment.Unbounded] does not clip the layer to the composable's
 * bounds. For [blur], pixels outside the bounds sample transparent black, which is recommended for
 * content that may render outside its bounds or contain transparent pixels (such as an arbitrary
 * shape or text). For [backdropBlur], a uniform blur samples the surrounding backdrop and fades out
 * around the bounds, while a spatially-varying [BlurRadiusSpec] stays within the bounds.
 *
 * @see TileMode.Decal
 */
@Immutable
@kotlin.jvm.JvmInline
public value class BlurredEdgeTreatment(public val shape: Shape?) {

    public companion object {

        /** Bounded [BlurredEdgeTreatment] that clips content bounds to a rectangular shape */
        public val Rectangle: BlurredEdgeTreatment
            get() = BlurredEdgeTreatment(RectangleShape)

        /**
         * Do not clip the layer to the composable's bounds. For [blur], sampling pixels outside the
         * bounds uses transparent black, which is recommended for content that may render outside
         * its bounds or contain transparent pixels (such as an arbitrary shape or text). For
         * [backdropBlur], a uniform blur samples the surrounding backdrop and fades out around the
         * bounds, while a spatially-varying [BlurRadiusSpec] stays within the bounds.
         *
         * @see TileMode.Decal
         */
        public val Unbounded: BlurredEdgeTreatment
            get() = BlurredEdgeTreatment(null)
    }
}

/**
 * Draws content blurred with the specified radii.
 *
 * Note this effect is only supported on Android 12 and above. Attempts to use this Modifier on
 * older Android versions will be ignored.
 *
 * Usage of this API renders the corresponding composable into a separate graphics layer. Because
 * the blurred content renders a larger area by the blur radius, this layer is explicitly clipped to
 * the content bounds. Introduce additional space around the drawn content by the specified blur
 * radius to remain within the content bounds.
 *
 * @param radiusX radius of the blur along the x axis
 * @param radiusY radius of the blur along the y axis
 * @param edgeTreatment strategy used to render pixels outside content bounds
 * @sample androidx.compose.ui.samples.BlurSample
 * @sample androidx.compose.ui.samples.ImageBlurSample
 * @see graphicsLayer
 */
@Stable
public fun Modifier.blur(
    radiusX: Dp,
    radiusY: Dp,
    edgeTreatment: BlurredEdgeTreatment = BlurredEdgeTreatment.Rectangle,
): Modifier {
    val clip: Boolean
    val tileMode: TileMode
    if (edgeTreatment.shape != null) {
        clip = true
        tileMode = TileMode.Clamp
    } else {
        clip = false
        tileMode = TileMode.Decal
    }
    return if ((radiusX > 0.dp && radiusY > 0.dp) || clip) {
        graphicsLayer {
            val horizontalBlurPixels = radiusX.toPx()
            val verticalBlurPixels = radiusY.toPx()
            this.renderEffect =
                // Only non-zero blur radii are valid BlurEffect parameters
                if (horizontalBlurPixels > 0f && verticalBlurPixels > 0f) {
                    BlurEffect(horizontalBlurPixels, verticalBlurPixels, tileMode)
                } else {
                    null
                }
            this.shape = edgeTreatment.shape ?: RectangleShape
            this.clip = clip
        }
    } else {
        this
    }
}

/**
 * Draws content blurred with the specified radius.
 *
 * Note this effect is only supported on Android 12 and above. Attempts to use this Modifier on
 * older Android versions will be ignored.
 *
 * Usage of this API renders the corresponding composable into a separate graphics layer. Because
 * the blurred content renders a larger area by the blur radius, this layer is explicitly clipped to
 * the content bounds. Introduce additional space around the drawn content by the specified blur
 * radius to remain within the content bounds.
 *
 * @param radius radius of the blur along both the x and y axis
 * @param edgeTreatment strategy used to render pixels outside content bounds
 * @sample androidx.compose.ui.samples.BlurSample
 * @sample androidx.compose.ui.samples.ImageBlurSample
 * @see graphicsLayer
 */
@Stable
public fun Modifier.blur(
    radius: Dp,
    edgeTreatment: BlurredEdgeTreatment = BlurredEdgeTreatment.Rectangle,
): Modifier = blur(radius, radius, edgeTreatment)

@Deprecated(message = "Use the overload accepting grainIntensity", level = DeprecationLevel.HIDDEN)
@Stable
public fun Modifier.blur(
    blurRadiusSpec: BlurRadiusSpec,
    edgeTreatment: BlurredEdgeTreatment = BlurredEdgeTreatment.Rectangle,
    alpha: Float = 1f,
): Modifier = blur(blurRadiusSpec, edgeTreatment, alpha, grainIntensity = 0f)

/**
 * Draws content with a blur specified by [blurRadiusSpec].
 *
 * On Android, API 31 (Android 12) and above support uniform radii, and API 33 (Android 13) and
 * above support spatially-varying radii (gradients and custom shaders) and [grainIntensity]. Below
 * these versions, unsupported features are ignored.
 *
 * Usage of this API renders the corresponding composable into a separate graphics layer. Because
 * the blurred content renders a larger area by the blur radius, this layer is explicitly clipped to
 * the content bounds. Introduce additional space around the drawn content by the specified blur
 * radius to remain within content bounds.
 *
 * @param blurRadiusSpec varying blur radius configuration across the surface
 * @param edgeTreatment strategy used to render pixels outside content bounds
 * @param alpha opacity of the blurred content in the `0f..1f` range
 * @param grainIntensity intensity of monochrome procedural noise (like film grain or frosted glass
 *   texture) overlaid on the blurred output, in the `0f..1f` range; see [BlurScope.grainIntensity]
 * @sample androidx.compose.ui.samples.ProgressiveBlurSample
 * @see graphicsLayer
 */
@Stable
public fun Modifier.blur(
    blurRadiusSpec: BlurRadiusSpec,
    edgeTreatment: BlurredEdgeTreatment = BlurredEdgeTreatment.Rectangle,
    @FloatRange(from = 0.0, to = 1.0) alpha: Float = 1f,
    @FloatRange(from = 0.0, to = 1.0) grainIntensity: Float = 0f,
): Modifier =
    this then BlurSpecElement(blurRadiusSpec, edgeTreatment, alpha, clampGrain(grainIntensity))

/**
 * Draws content with a blur whose radius can vary across the surface.
 *
 * When [block] assigns [BlurScope.blurRadiusSpec] multiple times, the last assignment wins.
 *
 * On Android, API 31 (Android 12) and above support uniform radii, and API 33 (Android 13) and
 * above support spatially-varying radii (gradients and custom shaders) and
 * [BlurScope.grainIntensity]. Below these versions, unsupported features are ignored.
 *
 * Usage of this API renders the corresponding composable into a separate graphics layer. Because
 * the blurred content renders a larger area by the blur radius, this layer is explicitly clipped to
 * the content bounds. Introduce additional space around the drawn content by the specified blur
 * radius to remain within the content bounds.
 *
 * @param block configuration block run against [BlurScope]
 * @sample androidx.compose.ui.samples.ProgressiveBlurSample
 * @sample androidx.compose.ui.samples.AnimatedProgressiveBlurSample
 * @sample androidx.compose.ui.samples.MultiStopProgressiveBlurSample
 * @sample androidx.compose.ui.samples.AngledProgressiveBlurSample
 * @sample androidx.compose.ui.samples.RadialProgressiveBlurSample
 * @sample androidx.compose.ui.samples.ShaderProgressiveBlurSample
 * @see graphicsLayer
 */
@Stable
public fun Modifier.blur(block: BlurScope.() -> Unit): Modifier =
    this then ProgressiveBlurElement(block)

/**
 * Configures the layer of a progressive [blur].
 *
 * Runs when the blur layer is configured. Inherits [Density] to resolve [Dp] values directly.
 */
public sealed interface BlurScope : Density {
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
     * Opacity of the blurred content in the `0f..1f` range.
     *
     * Defaults to `1f`.
     */
    public var alpha: Float

    /**
     * Intensity of monochrome procedural noise (like film grain or frosted glass texture) overlaid
     * on the blurred output, in the `0f..1f` range. Values outside `0f..1f` are clamped and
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

private val UniformZero: BlurRadiusSpec = BlurRadiusSpec.uniform(0.dp)

internal fun clampGrain(value: Float): Float = if (value > 0f) value.coerceAtMost(1f) else 0f

internal class BlurScopeImpl : BlurScope {
    override var size: DpSize = DpSize.Zero
    override var blurRadiusSpec: BlurRadiusSpec = UniformZero
    override var edgeTreatment: BlurredEdgeTreatment = BlurredEdgeTreatment.Rectangle
    override var alpha: Float = 1f
    override var grainIntensity: Float = 0f
        set(value) {
            field = clampGrain(value)
        }

    internal var currentDensity: Density = Density(1f)
    override val density: Float
        get() = currentDensity.density

    override val fontScale: Float
        get() = currentDensity.fontScale

    fun reset() {
        blurRadiusSpec = UniformZero // shared instance, no per-frame alloc
        edgeTreatment = BlurredEdgeTreatment.Rectangle
        alpha = 1f
        grainIntensity = 0f
    }
}

private abstract class BaseBlurNode : Modifier.Node(), LayoutModifierNode, SemanticsModifierNode {

    // The blur is expressed as graphics-layer properties (renderEffect/alpha/clip/shape), applied
    // via placeWithLayer rather than by recording content in a draw node. This mirrors how
    // Modifier.graphicsLayer animates properties: changing only the radius re-runs the layer block
    // (observed by the layer system) to push a new renderEffect onto the existing RenderNode,
    // without re-recording the content display list. The content is re-recorded only when the
    // content itself is invalidated.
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

    protected fun GraphicsLayerScope.applyBlurSpec(
        spec: BlurRadiusSpec,
        treatment: BlurredEdgeTreatment,
        layerAlpha: Float,
        layerGrainIntensity: Float,
    ) {
        val maskShape = treatment.shape
        val tileMode = if (maskShape == null) TileMode.Decal else TileMode.Clamp
        val effect =
            if (spec == UniformZero) {
                // The blur radius is at (or equal to) the shared no-blur default: clear the
                // layer's effect and cached reference instead of constructing one. This is the
                // common no-blur case and keeps a radius animated down to uniform zero from pinning
                // a stale effect.
                clearCachedEffect()
                null
            } else {
                val snapshotDensity =
                    (this as? ReusableGraphicsLayerScope)?.graphicsDensity
                        ?: Density(density, fontScale)
                reuseOrCache(
                    spec.createRenderEffect(size, snapshotDensity, tileMode, layerGrainIntensity)
                )
            }
        renderEffect = effect
        alpha = layerAlpha
        clip = maskShape != null
        shape = maskShape ?: RectangleShape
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

private class BlurSpecNode(
    var blurRadiusSpec: BlurRadiusSpec,
    var edgeTreatment: BlurredEdgeTreatment,
    var alpha: Float,
    var grainIntensity: Float,
) : BaseBlurNode() {

    override val layerBlock: GraphicsLayerScope.() -> Unit = {
        applyBlurSpec(blurRadiusSpec, edgeTreatment, this@BlurSpecNode.alpha, grainIntensity)
    }

    override fun SemanticsPropertyReceiver.applySemantics() {
        val maskShape = edgeTreatment.shape ?: return
        this.shape = maskShape
    }
}

private class BlurBlockNode(var block: BlurScope.() -> Unit) : BaseBlurNode() {

    private val scope = BlurScopeImpl()

    override val layerBlock: GraphicsLayerScope.() -> Unit = {
        scope.size = size.toDpSize()
        scope.currentDensity = this
        scope.reset()
        scope.block()
        applyBlurSpec(scope.blurRadiusSpec, scope.edgeTreatment, scope.alpha, scope.grainIntensity)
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

private data class BlurSpecElement(
    val blurRadiusSpec: BlurRadiusSpec,
    val edgeTreatment: BlurredEdgeTreatment,
    val alpha: Float,
    val grainIntensity: Float,
) : ModifierNodeElement<BlurSpecNode>() {
    override fun create(): BlurSpecNode =
        BlurSpecNode(
            blurRadiusSpec = blurRadiusSpec,
            edgeTreatment = edgeTreatment,
            alpha = alpha,
            grainIntensity = grainIntensity,
        )

    override fun update(node: BlurSpecNode) {
        val edgeTreatmentChanged = node.edgeTreatment != edgeTreatment
        node.blurRadiusSpec = blurRadiusSpec
        node.edgeTreatment = edgeTreatment
        node.alpha = alpha
        node.grainIntensity = grainIntensity
        node.invalidateBlock()
        if (edgeTreatmentChanged) {
            node.invalidateSemantics()
        }
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "blur"
        properties["blurRadiusSpec"] = blurRadiusSpec
        properties["edgeTreatment"] = edgeTreatment
        properties["alpha"] = alpha
        properties["grainIntensity"] = grainIntensity
    }
}

private class ProgressiveBlurElement(val block: BlurScope.() -> Unit) :
    ModifierNodeElement<BlurBlockNode>() {
    override fun create(): BlurBlockNode = BlurBlockNode(block = block)

    override fun update(node: BlurBlockNode) {
        node.block = block
        node.invalidateBlock()
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "blur"
        properties["block"] = block
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ProgressiveBlurElement) return false
        return block === other.block
    }

    override fun hashCode(): Int = block.hashCode()
}
