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
package androidx.compose.ui.graphics.layer

import android.graphics.Outline as AndroidOutline
import android.graphics.RectF
import android.os.Build
import androidx.annotation.IntRange
import androidx.annotation.RequiresApi
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isUnspecified
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DefaultDensity
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.draw
import androidx.compose.ui.graphics.layer.backdrop.Api31BackdropUtils
import androidx.compose.ui.graphics.layer.backdrop.BackdropHost
import androidx.compose.ui.graphics.layer.backdrop.BackdropHostProvider
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.nativePaint
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.roundToIntSize
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.util.fastRoundToInt
import org.jetbrains.annotations.TestOnly

@Suppress("NotCloseable")
public actual class GraphicsLayer internal constructor(impl: GraphicsLayerImpl) {
    /**
     * Backing implementation for this layer's properties, recording, and drawing. Replaced with an
     * observing wrapper while this layer participates in a [backdropRenderEffect].
     */
    internal var impl: GraphicsLayerImpl = impl

    internal val backdropLayer: BackdropLayer?
        get() = impl as? BackdropLayer

    private var density = DefaultDensity
    private var layoutDirection = LayoutDirection.Ltr
    private var drawBlock: DrawScope.() -> Unit = {}

    // Wrapper draw lambda used to record path clipping operations within the displaylist of
    // the layer itself when the platform outline cannot clip directly.
    private val clipDrawBlock: DrawScope.() -> Unit = {
        clipToPathOutline { drawWithChildTracking() }
    }

    private var androidOutline: AndroidOutline? = null
    private var outlineDirty = true
    private var roundRectOutlineTopLeft: Offset = Offset.Zero
    private var roundRectOutlineSize: Size = Size.Unspecified
    private var roundRectCornerRadius: Float = 0f

    private var internalOutline: Outline? = null
    private var outlinePath: Path? = null
    private var roundRectClipPath: Path? = null
    private var usePathForClip = false
    private var isDisplayListClippedByPath = false
    private var softwareDrawScope: CanvasDrawScope? = null

    // Paint used only in Software rendering scenarios for API 21 when rendering to a Bitmap
    private var softwareLayerPaint: Paint? = null

    /** Tracks the amount of the parent layers currently drawing this layer as a child. */
    private var parentLayerUsages = 0

    /** Keeps track of the child layers we currently draw into this layer. */
    private val childDependenciesTracker = ChildLayerDependenciesTracker()

    init {
        impl.clip = false
    }

    /**
     * Determines if this [GraphicsLayer] has been released. Any attempts to use a [GraphicsLayer]
     * after it has been released is an error.
     */
    public actual var isReleased: Boolean = false
        private set

    /**
     * [CompositingStrategy] determines whether or not the contents of this layer are rendered into
     * an offscreen buffer. This is useful in order to optimize alpha usages with
     * [CompositingStrategy.ModulateAlpha] which will skip the overhead of an offscreen buffer but
     * can generate different rendering results depending on whether or not the contents of the
     * layer are overlapping. Similarly leveraging [CompositingStrategy.Offscreen] is useful in
     * situations where creating an offscreen buffer is preferred usually in conjunction with
     * [BlendMode] usage.
     */
    public actual var compositingStrategy: CompositingStrategy
        get() = impl.compositingStrategy
        set(value) {
            if (impl.compositingStrategy != value) {
                impl.compositingStrategy = value
            }
        }

    /**
     * Offset in pixels where this [GraphicsLayer] will render within a provided canvas when
     * [drawLayer] is called. This is configured by calling [record]
     *
     * @sample androidx.compose.ui.graphics.samples.GraphicsLayerTopLeftSample
     */
    public actual var topLeft: IntOffset = IntOffset.Zero
        set(value) {
            if (field != value) {
                field = value
                setPosition(value, size)
            }
        }

    /**
     * Size in pixels of the [GraphicsLayer]. By default [GraphicsLayer] contents can draw outside
     * of the bounds specified by [topLeft] and [size], however, rasterization of this layer into an
     * offscreen buffer will be sized according to the specified size. This is configured by calling
     * [record]
     *
     * @sample androidx.compose.ui.graphics.samples.GraphicsLayerSizeSample
     */
    public actual var size: IntSize = IntSize.Zero
        private set(value) {
            if (field != value) {
                field = value
                setPosition(topLeft, value)
                if (roundRectOutlineSize.isUnspecified) {
                    outlineDirty = true
                    configureOutlineAndClip()
                }
            }
        }

    /** Adds to the [GraphicsLayer] size extending it to the left in pixels. */
    internal var outsetLeft: Int = 0
        private set

    /** Adds to the [GraphicsLayer] size extending its top in pixels. */
    internal var outsetTop: Int = 0
        private set

    /** Adds to the [GraphicsLayer] size extending it to the right in pixels. */
    internal var outsetRight: Int = 0
        private set

    /** Adds to the [GraphicsLayer] size extending its bottom in pixels. */
    internal var outsetBottom: Int = 0
        private set

    /**
     * Sets the outsets for this [GraphicsLayer]. GraphicsLayer implicitly clips to its bounds when
     * promoted to an offscreen buffer such as when [alpha] is set to a value less than 1.0f, a
     * [colorFilter] is applied or a [blendMode] other than [BlendMode.SrcOver] is used. Outsets can
     * be used to increase the visual bounds of the layer to avoid clipping the underlying content
     * in case the layer is promoted to an offscreen buffer. Note that increasing the outsets will
     * also increase the overhead of the Offscreen buffer since it increases its bounds. This does
     * not affect [clip], [shadowElevation] or transformations.
     *
     * @param left The outset on the left side.
     * @param top The outset on the top side.
     * @param right The outset on the right side.
     * @param bottom The outset on the bottom side.
     * @sample androidx.compose.ui.graphics.samples.GraphicsLayerOutsetsSample
     */
    public actual fun setOutsets(
        @IntRange(from = 0) left: Int,
        @IntRange(from = 0) top: Int,
        @IntRange(from = 0) right: Int,
        @IntRange(from = 0) bottom: Int,
    ) {
        if (
            left == outsetLeft && top == outsetTop && right == outsetRight && bottom == outsetBottom
        ) {
            return
        }
        impl.setOutsets(left, top, right, bottom)
        val prevLeft = outsetLeft
        val prevTop = outsetTop
        outsetLeft = left
        outsetTop = top
        outsetRight = right
        outsetBottom = bottom
        if (left != prevLeft || top != prevTop) {
            if (outlinePath == null) {
                roundRectOutlineTopLeft +=
                    Offset((left - prevLeft).toFloat(), (top - prevTop).toFloat())
            }
            internalOutline = null
            outlineDirty = true
            configureOutlineAndClip()
        }
    }

    /**
     * Alpha of the content of the [GraphicsLayer] between 0f and 1f. Any value between 0f and 1f
     * will be translucent, where 0f will cause the layer to be completely invisible and 1f will be
     * entirely opaque.
     *
     * @sample androidx.compose.ui.graphics.samples.GraphicsLayerAlphaSample
     */
    public actual var alpha: Float
        get() = impl.alpha
        set(value) {
            if (impl.alpha != value) {
                impl.alpha = value
            }
        }

    /**
     * BlendMode to use when drawing this layer to the destination in [drawLayer]. The default is
     * [BlendMode.SrcOver]. Any value other than [BlendMode.SrcOver] will force this [GraphicsLayer]
     * to use an offscreen compositing layer for rendering and is equivalent to using
     * [CompositingStrategy.Offscreen].
     *
     * @sample androidx.compose.ui.graphics.samples.GraphicsLayerBlendModeSample
     */
    public actual var blendMode: BlendMode
        get() = impl.blendMode
        set(value) {
            if (impl.blendMode != value) {
                impl.blendMode = value
            }
        }

    /**
     * ColorFilter applied when drawing this layer to the destination in [drawLayer]. Setting of
     * this to any non-null will force this [GraphicsLayer] to use an offscreen compositing layer
     * for rendering and is equivalent to using [CompositingStrategy.Offscreen]
     *
     * @sample androidx.compose.ui.graphics.samples.GraphicsLayerColorFilterSample
     */
    public actual var colorFilter: ColorFilter?
        get() = impl.colorFilter
        set(value) {
            if (impl.colorFilter != value) {
                impl.colorFilter = value
            }
        }

    /**
     * [Offset] in pixels used as the center for any rotation or scale transformation. If this value
     * is [Offset.Unspecified], then the center of the [GraphicsLayer] is used relative to [topLeft]
     * and [size]
     *
     * @sample androidx.compose.ui.graphics.samples.GraphicsLayerScaleAndPivotSample
     */
    public actual var pivotOffset: Offset = Offset.Unspecified
        set(value) {
            if (field != value) {
                field = value
                impl.pivotOffset = value
            }
        }

    /**
     * The horizontal scale of the drawn area. Default value is `1`.
     *
     * @sample androidx.compose.ui.graphics.samples.GraphicsLayerScaleAndPivotSample
     */
    public actual var scaleX: Float
        get() = impl.scaleX
        set(value) {
            if (impl.scaleX != value) {
                impl.scaleX = value
            }
        }

    /**
     * The vertical scale of the drawn area. Default value is `1`.
     *
     * @sample androidx.compose.ui.graphics.samples.GraphicsLayerScaleAndPivotSample
     */
    public actual var scaleY: Float
        get() = impl.scaleY
        set(value) {
            if (impl.scaleY != value) {
                impl.scaleY = value
            }
        }

    /**
     * Horizontal pixel offset of the layer relative to its left bound. Default value is `0`.
     *
     * @sample androidx.compose.ui.graphics.samples.GraphicsLayerTranslateSample
     */
    public actual var translationX: Float
        get() = impl.translationX
        set(value) {
            if (impl.translationX != value) {
                impl.translationX = value
            }
        }

    /**
     * Vertical pixel offset of the layer relative to its top bound. Default value is `0`
     *
     * @sample androidx.compose.ui.graphics.samples.GraphicsLayerTranslateSample
     */
    public actual var translationY: Float
        get() = impl.translationY
        set(value) {
            if (impl.translationY != value) {
                impl.translationY = value
            }
        }

    /**
     * Sets the elevation for the shadow in pixels. With the [shadowElevation] > 0f and [Outline]
     * set, a shadow is produced. Default value is `0` and the value must not be negative.
     * Configuring a non-zero [shadowElevation] enables clipping of [GraphicsLayer] content.
     *
     * Note that if you provide a non-zero [shadowElevation] and if the passed [Outline] is concave
     * the shadow will not be drawn on Android versions less than 10.
     *
     * @sample androidx.compose.ui.graphics.samples.GraphicsLayerShadowSample
     */
    public actual var shadowElevation: Float
        get() = impl.shadowElevation
        set(value) {
            if (impl.shadowElevation != value) {
                impl.shadowElevation = value
                outlineDirty = true
                configureOutlineAndClip()
            }
        }

    /**
     * The rotation, in degrees, of the contents around the horizontal axis in degrees. Default
     * value is `0`.
     *
     * @sample androidx.compose.ui.graphics.samples.GraphicsLayerRotationX
     */
    public actual var rotationX: Float
        get() = impl.rotationX
        set(value) {
            if (impl.rotationX != value) {
                impl.rotationX = value
            }
        }

    /**
     * The rotation, in degrees, of the contents around the vertical axis in degrees. Default value
     * is `0`.
     *
     * @sample androidx.compose.ui.graphics.samples.GraphicsLayerRotationYWithCameraDistance
     */
    public actual var rotationY: Float
        get() = impl.rotationY
        set(value) {
            if (impl.rotationY != value) {
                impl.rotationY = value
            }
        }

    /**
     * The rotation, in degrees, of the contents around the Z axis in degrees. Default value is `0`.
     */
    public actual var rotationZ: Float
        get() = impl.rotationZ
        set(value) {
            if (impl.rotationZ != value) {
                impl.rotationZ = value
            }
        }

    /**
     * Sets the distance along the Z axis (orthogonal to the X/Y plane on which layers are drawn)
     * from the camera to this layer. The camera's distance affects 3D transformations, for instance
     * rotations around the X and Y axis. If the rotationX or rotationY properties are changed and
     * this view is large (more than half the size of the screen), it is recommended to always use a
     * camera distance that's greater than the height (X axis rotation) or the width (Y axis
     * rotation) of this view.
     *
     * The distance of the camera from the drawing plane can have an affect on the perspective
     * distortion of the layer when it is rotated around the x or y axis. For example, a large
     * distance will result in a large viewing angle, and there will not be much perspective
     * distortion of the view as it rotates. A short distance may cause much more perspective
     * distortion upon rotation, and can also result in some drawing artifacts if the rotated view
     * ends up partially behind the camera (which is why the recommendation is to use a distance at
     * least as far as the size of the view, if the view is to be rotated.)
     *
     * The distance is expressed in pixels and must always be positive. Default value is
     * [DefaultCameraDistance]
     *
     * @sample androidx.compose.ui.graphics.samples.GraphicsLayerRotationYWithCameraDistance
     */
    public actual var cameraDistance: Float
        get() = impl.cameraDistance
        set(value) {
            if (impl.cameraDistance != value) {
                impl.cameraDistance = value
            }
        }

    /**
     * Determines if the [GraphicsLayer] should be clipped to the rectangular bounds specified by
     * [topLeft] and [size] or to the Outline if one is provided. The default is false. Note if
     * elevation is provided then clipping will be enabled.
     */
    @Suppress("GetterSetterNames")
    @get:Suppress("GetterSetterNames")
    public actual var clip: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                outlineDirty = true
                configureOutlineAndClip()
            }
        }

    /**
     * Configure the [RenderEffect] to apply to this [GraphicsLayer]. This will apply a visual
     * effect to the results of the [GraphicsLayer] before it is drawn. For example if [BlurEffect]
     * is provided, the contents will be drawn in a separate layer, then this layer will be blurred
     * when this [GraphicsLayer] is drawn.
     *
     * Note this parameter is only supported on Android 12 and above. Attempts to use this Modifier
     * on older Android versions will be ignored.
     *
     * @sample androidx.compose.ui.graphics.samples.GraphicsLayerRenderEffectSample
     */
    public actual var renderEffect: RenderEffect?
        get() = impl.renderEffect
        set(value) {
            if (impl.renderEffect != value) {
                impl.renderEffect = value
            }
        }

    /**
     * Configures the [topLeft] and [size] of this [GraphicsLayer]. For covenience in use cases
     *
     * @param topLeft Offset of the [GraphicsLayer]. For convenience, this is set to [topLeft] for
     *   use cases where only the [size] is desired to be changed.
     * @param size Size of the [GraphicsLayer]. For convenience, this is set to [size] for use cases
     *   where only the [topLeft] is desired to be changed
     */
    private fun setPosition(topLeft: IntOffset, size: IntSize) {
        impl.setPosition(topLeft.x, topLeft.y, size)
    }

    /**
     * Constructs the display list of drawing commands into this layer that will be rendered when
     * this [GraphicsLayer] is drawn elsewhere with [drawLayer].
     *
     * @param density [Density] used to assist in conversions of density independent pixels to raw
     *   pixels to draw.
     * @param layoutDirection [LayoutDirection] of the layout being drawn in.
     * @param size [Size] of the [GraphicsLayer]
     * @param block lambda that is called to issue drawing commands on this [DrawScope]
     * @sample androidx.compose.ui.graphics.samples.GraphicsLayerTopLeftSample
     * @sample androidx.compose.ui.graphics.samples.GraphicsLayerBlendModeSample
     * @sample androidx.compose.ui.graphics.samples.GraphicsLayerTranslateSample
     */
    public actual fun record(
        density: Density,
        layoutDirection: LayoutDirection,
        size: IntSize,
        block: DrawScope.() -> Unit,
    ) {
        this.size = size
        this.density = density
        this.layoutDirection = layoutDirection
        this.drawBlock = block
        impl.isInvalidated = true
        recordInternal()
    }

    private fun recordInternal() {
        isDisplayListClippedByPath = usePathForClip && clip && outlinePath != null
        impl.record(density, layoutDirection, this, clipDrawBlock)
    }

    private fun DrawScope.drawWithChildTracking() {
        childDependenciesTracker.withTracking(
            onDependencyRemoved = { it.onRemovedFromParentLayer() }
        ) {
            drawBlock()
        }
    }

    /**
     * Applies a [RenderEffect] to the content behind this [GraphicsLayer].
     *
     * Filters content drawn before this layer within its bounds expanded by [setOutsets], drawing
     * the result beneath this layer's own content. For example, a [BlurEffect] blurs content behind
     * the layer while keeping the layer's content sharp.
     *
     * The filtered backdrop is composited as part of this layer: [clip], transforms, [alpha],
     * [colorFilter], [blendMode], [renderEffect], and ancestor layer properties all apply to it.
     *
     * Notes:
     * - Sampling stays within the layer's bounds and [setOutsets], except uniform blurs
     *   ([BlurEffect] or [androidx.compose.ui.graphics.blur.BlurRadiusSpec.uniform]) with
     *   [androidx.compose.ui.graphics.TileMode.Decal], which extend by their fade-out distance.
     * - Captures only content drawn earlier by the same host view. Sibling views,
     *   [android.view.SurfaceView]s, and content behind the host view are excluded. Compose's
     *   `LocalGraphicsContext` manages draw passes automatically; standalone
     *   [androidx.compose.ui.graphics.GraphicsContext] hosts should wrap their host view's draw
     *   dispatch in [androidx.compose.ui.graphics.withDrawPass].
     * - Layers drawn multiple times in a frame, drawn into an untracked
     *   [android.graphics.RenderNode], drawn parentless into a canvas outside the host view, or
     *   drawn onto a software canvas omit the backdrop. Calling [toImageBitmap] includes the
     *   captured backdrop for layers drawn into a hardware-accelerated host view, and omits it for
     *   layers drawn outside a host view or software snapshots.
     * - Overlapping and nested backdrop layers are bounded; layers beyond the limit render their
     *   own content without a backdrop.
     * - [layerId] on this layer and its ancestor layers may change when a backdrop effect
     *   activates.
     *
     * Defaults to `null`. Supported on Android 12 (API 31) and above; on older versions this
     * property returns `null` and setting it is ignored. On API 31 and above, assigning a
     * [RenderEffect] whose [RenderEffect.isSupported] returns `false` retains the value on this
     * property without applying a backdrop effect.
     *
     * @sample androidx.compose.ui.graphics.samples.GraphicsLayerBackdropRenderEffectSample
     */
    public actual var backdropRenderEffect: RenderEffect?
        get() =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                backdropLayer?.backdropEffect
            } else {
                null
            }
        set(value) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                Api31BackdropUtils.setBackdropRenderEffect(this, value)
            }
        }

    /**
     * Whether this layer's content must composite as an isolated group (e.g. for [renderEffect],
     * [colorFilter], non-default [blendMode], or [CompositingStrategy.Offscreen]) rather than being
     * replayed inline into another canvas.
     */
    internal val requiresIsolatedCompositing: Boolean
        get() =
            renderEffect != null ||
                colorFilter != null ||
                blendMode != BlendMode.SrcOver ||
                compositingStrategy == CompositingStrategy.Offscreen

    /** Whether the content of this layer is rendered into an offscreen buffer of its bounds. */
    private val compositesOffscreen: Boolean
        get() =
            requiresIsolatedCompositing ||
                (alpha < 1f && compositingStrategy == CompositingStrategy.Auto)

    /**
     * Runs [block] clipped to the path of the outline when this layer clips with that path in its
     * draw block: on the API levels where an outline with a path cannot clip.
     */
    internal inline fun DrawScope.clipToPathOutline(block: DrawScope.() -> Unit) {
        val path = outlinePath
        if (usePathForClip && clip && path != null) clipPath(path, block = block) else block()
    }

    internal fun replayDrawBlock(scope: DrawScope) {
        scope.drawBlock()
    }

    internal fun rerecord(force: Boolean = false) {
        if (force || impl.hasDisplayList) recordInternal()
    }

    internal val recordedDensity: Density
        get() = density

    internal val recordedLayoutDirection: LayoutDirection
        get() = layoutDirection

    internal val trackedParentCount: Int
        get() = parentLayerUsages

    internal inline fun forEachChildLayer(block: (GraphicsLayer) -> Unit) {
        childDependenciesTracker.forEachDependency(block)
    }

    internal fun drawsChildLayer(layer: GraphicsLayer): Boolean =
        childDependenciesTracker.contains(layer)

    /** Copies this layer's current configuration onto [target]. */
    internal fun syncPropertiesTo(target: GraphicsLayerImpl) {
        val source = impl
        target.setPosition(topLeft.x, topLeft.y, size)
        target.setOutsets(outsetLeft, outsetTop, outsetRight, outsetBottom)
        target.pivotOffset = source.pivotOffset
        target.alpha = source.alpha
        if (target.blendMode != source.blendMode) {
            target.blendMode = source.blendMode
        }
        if (target.colorFilter != source.colorFilter) {
            target.colorFilter = source.colorFilter
        }
        target.renderEffect = source.renderEffect
        target.compositingStrategy = source.compositingStrategy
        target.scaleX = source.scaleX
        target.scaleY = source.scaleY
        target.translationX = source.translationX
        target.translationY = source.translationY
        target.shadowElevation = source.shadowElevation
        target.ambientShadowColor = source.ambientShadowColor
        target.spotShadowColor = source.spotShadowColor
        target.rotationX = source.rotationX
        target.rotationY = source.rotationY
        target.rotationZ = source.rotationZ
        target.cameraDistance = source.cameraDistance
        configureOutlineAndClip()
        val appliedOutline = if (clip || shadowElevation > 0f) androidOutline else null
        target.setOutline(appliedOutline, IntSize.Zero)
        target.clip = source.clip
    }

    internal fun obtainConfiguredAndroidOutline(): AndroidOutline? {
        configureOutlineAndClip()
        return androidOutline
    }

    /**
     * Applies this layer's position, transform, clip, and [CompositingStrategy.ModulateAlpha] alpha
     * to [canvas] so its draw block can be replayed inline. Returns the canvas save count to pass
     * to [android.graphics.Canvas.restoreToCount].
     */
    internal fun applyLayerTransformAndClip(canvas: Canvas): Int {
        val androidCanvas = canvas.nativeCanvas
        val saveCount = androidCanvas.save()
        androidCanvas.translate(topLeft.x.toFloat() - outsetLeft, topLeft.y.toFloat() - outsetTop)
        val transformationMatrix = impl.calculateMatrix()
        transformationMatrix.preTranslate(outsetLeft.toFloat(), outsetTop.toFloat())
        androidCanvas.concat(transformationMatrix)
        if (compositesOffscreen) {
            androidCanvas.clipRect(
                -outsetLeft.toFloat(),
                -outsetTop.toFloat(),
                (size.width + outsetRight).toFloat(),
                (size.height + outsetBottom).toFloat(),
            )
        }
        if (clip) {
            val path = outlinePath
            if (path != null) {
                canvas.clipPath(path)
            } else {
                resolveOutlinePosition { outlineTopLeft, outlineSize ->
                    val left = outlineTopLeft.x - outsetLeft
                    val top = outlineTopLeft.y - outsetTop
                    val right = left + outlineSize.width
                    val bottom = top + outlineSize.height
                    if (roundRectCornerRadius > 0f) {
                        val rRectPath =
                            roundRectClipPath?.apply { rewind() }
                                ?: Path().also { roundRectClipPath = it }
                        rRectPath.addRoundRect(
                            RoundRect(left, top, right, bottom, CornerRadius(roundRectCornerRadius))
                        )
                        canvas.clipPath(rRectPath)
                    } else {
                        canvas.clipRect(left, top, right, bottom)
                    }
                }
            }
        }
        if (alpha < 1f && compositingStrategy == CompositingStrategy.ModulateAlpha) {
            // Unbounded, after the transformation: only the layer's own clip bounds the content.
            androidCanvas.saveLayerAlpha(null, (alpha.coerceIn(0f, 1f) * 255f).fastRoundToInt())
        }
        return saveCount
    }

    /**
     * Maps the bounds of this layer through [canvasMatrix], the matrix of the canvas it is drawn
     * into, and returns true when everything this layer draws stays inside them. Returns false when
     * it can draw outside: it does not clip, has a [renderEffect], casts a shadow, or its transform
     * has perspective. [canvasMatrix] is modified.
     */
    internal fun mapClippedBounds(
        canvasMatrix: android.graphics.Matrix,
        outBounds: RectF,
    ): Boolean {
        if (
            !clip ||
                renderEffect != null ||
                shadowElevation > 0f ||
                rotationX != 0f ||
                rotationY != 0f
        ) {
            return false
        }
        preConcatLayerTransform(canvasMatrix)
        if (!canvasMatrix.isAffine) return false
        // A rectangular outline is in render node coordinates, which start at the outsets.
        val bounds = outline.bounds
        outBounds.set(bounds.left, bounds.top, bounds.right, bounds.bottom)
        if (outlinePath == null) outBounds.offset(-outsetLeft.toFloat(), -outsetTop.toFloat())
        canvasMatrix.mapRect(outBounds)
        return outBounds.left.isFinite() &&
            outBounds.top.isFinite() &&
            outBounds.right.isFinite() &&
            outBounds.bottom.isFinite()
    }

    /**
     * Pre-concatenates [matrix] with the mapping from this layer's content coordinates to the
     * coordinates of the canvas it is drawn into.
     */
    internal fun preConcatLayerTransform(matrix: android.graphics.Matrix) {
        matrix.preTranslate(topLeft.x.toFloat() - outsetLeft, topLeft.y.toFloat() - outsetTop)
        val transformationMatrix = impl.calculateMatrix()
        transformationMatrix.preTranslate(outsetLeft.toFloat(), outsetTop.toFloat())
        matrix.preConcat(transformationMatrix)
    }

    /**
     * Draws this layer for [toImageBitmap]: into a one-off bitmap canvas that retains no display
     * list reference, so backdrop bookkeeping is left untouched.
     */
    internal fun drawSnapshot(canvas: Canvas) {
        if (!canvas.nativeCanvas.isHardwareAccelerated) {
            draw(canvas, null)
            return
        }
        if (isReleased) return
        configureOutlineAndClip()
        recreateDisplayListIfNeeded()
        val useZ = shadowElevation > 0f
        if (useZ) canvas.enableZ()
        try {
            val backdrop = backdropLayer
            if (backdrop != null) backdrop.drawForSnapshot(canvas) else impl.draw(canvas)
        } finally {
            if (useZ) canvas.disableZ()
        }
    }

    internal fun addSubLayer(graphicsLayer: GraphicsLayer) {
        if (childDependenciesTracker.onDependencyAdded(graphicsLayer)) {
            graphicsLayer.onAddedToParentLayer()
        }
    }

    private fun transformCanvas(androidCanvas: android.graphics.Canvas) {
        val left = topLeft.x.toFloat() - outsetLeft
        val top = topLeft.y.toFloat() - outsetTop
        val right = topLeft.x + size.width.toFloat() + outsetRight
        val bottom = topLeft.y + size.height.toFloat() + outsetBottom
        // If there is alpha applied, we must render into an offscreen buffer to
        // properly blend the contents of this layer against the background content
        val layerAlpha = alpha
        val layerColorFilter = colorFilter
        val layerBlendMode = blendMode
        val useSaveLayer =
            layerAlpha < 1.0f ||
                layerBlendMode != BlendMode.SrcOver ||
                layerColorFilter != null ||
                compositingStrategy == CompositingStrategy.Offscreen
        if (useSaveLayer) {
            val paint =
                (softwareLayerPaint ?: Paint().also { softwareLayerPaint = it }).apply {
                    alpha = layerAlpha
                    blendMode = layerBlendMode
                    colorFilter = layerColorFilter
                }
            androidCanvas.saveLayer(left, top, right, bottom, paint.nativePaint)
        } else {
            androidCanvas.save()
        }
        // If we are software rendered we must translate the canvas based on the offset provided
        // in the move call which operates directly on the RenderNode
        androidCanvas.translate(left, top)
        val transformationMatrix = impl.calculateMatrix()
        transformationMatrix.preTranslate(outsetLeft.toFloat(), outsetTop.toFloat())
        androidCanvas.concat(transformationMatrix)
    }

    internal fun drawForPersistence(canvas: Canvas) {
        if (canvas.nativeCanvas.isHardwareAccelerated) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                // Drawn without a parent layer: the window may draw this display list later.
                backdropLayer?.backdropHost?.onParentlessDraw(this, canvas)?.addSubLayer(this)
            }
            recreateDisplayListIfNeeded()
            impl.draw(canvas)
        }
    }

    private fun recreateDisplayListIfNeeded() {
        // If the displaylist has been discarded from underneath us, attempt to recreate it.
        // This can happen if the application resumes from a background state after a trim memory
        // callback has been invoked with a level greater than or equal to hidden. During which
        // HWUI attempts to cull out resources that can be recreated quickly.
        // Because recording instructions invokes the draw lambda again, there can be the potential
        // for the objects referenced to be invalid for example in the case of a lazylist removal
        // animation for a Composable that has been disposed, but the GraphicsLayer is drawn
        // for a transient animation. However, when the application is backgrounded, animations are
        // stopped anyway so attempts to recreate the displaylist from the draw lambda should
        // be safe as the draw lambdas should still be valid. If not catch potential exceptions
        // and continue as UI state would be recreated on resume anyway.
        if (!impl.hasDisplayList) {
            try {
                recordInternal()
            } catch (_: Throwable) {
                // NO-OP
            }
        }
    }

    /** Draw the contents of this [GraphicsLayer] into the specified [Canvas] */
    internal actual fun draw(canvas: Canvas, parentLayer: GraphicsLayer?) {
        if (isReleased) {
            return
        }
        val androidCanvas = canvas.nativeCanvas
        val softwareRendered = !androidCanvas.isHardwareAccelerated
        if (
            parentLayer == null &&
                !softwareRendered &&
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
        ) {
            // No parent layer tracks this draw; the window may.
            backdropLayer?.backdropHost?.onParentlessDraw(this, canvas)?.addSubLayer(this)
        }
        val previousRoundRectOutlineTopLeft = roundRectOutlineTopLeft

        if (softwareRendered) {
            transformCanvas(androidCanvas)
            // The canvas in this case is already translated by the outsets so we
            // need to temporarily remove the offset from the outline
            roundRectOutlineTopLeft -= Offset(outsetLeft.toFloat(), outsetTop.toFloat())
        }
        configureOutlineAndClip()
        recreateDisplayListIfNeeded()

        val useZ = shadowElevation > 0f
        if (useZ) {
            canvas.enableZ()
        }

        val willClipPath = softwareRendered && clip
        if (willClipPath) {
            canvas.save()
            when (val tmpOutline = outline) {
                is Outline.Rectangle -> {
                    canvas.clipRect(tmpOutline.bounds)
                }
                is Outline.Rounded -> {
                    val rRectPath =
                        roundRectClipPath?.apply { rewind() }
                            ?: Path().also { roundRectClipPath = it }
                    rRectPath.addRoundRect(tmpOutline.roundRect)
                    canvas.clipPath(rRectPath)
                }
                is Outline.Generic -> {
                    canvas.clipPath(tmpOutline.path)
                }
            }
        }

        if (softwareRendered) {
            if (parentLayer?.impl is GraphicsViewLayer) {
                parentLayer.addSubLayer(this)
            }
            // The hardware display list still draws what record() tracked: keep its children.
            val drawScope = softwareDrawScope ?: CanvasDrawScope().also { softwareDrawScope = it }
            drawScope.draw(density, layoutDirection, canvas, size.toSize(), this) {
                if (impl is GraphicsViewLayer) {
                    drawWithChildTracking()
                } else {
                    drawBlock()
                }
            }
        } else {
            parentLayer?.addSubLayer(this)
            impl.draw(canvas)
        }

        if (willClipPath) {
            canvas.restore()
        }
        if (useZ) {
            canvas.disableZ()
        }
        if (softwareRendered) {
            androidCanvas.restore()
        }
        roundRectOutlineTopLeft = previousRoundRectOutlineTopLeft
    }

    private fun onAddedToParentLayer() {
        parentLayerUsages++
    }

    private fun onRemovedFromParentLayer() {
        parentLayerUsages--
        discardContentIfReleasedAndHaveNoParentLayerUsages()
    }

    private var pathBounds: RectF? = null

    private fun obtainPathBounds(): RectF = pathBounds ?: RectF().also { pathBounds = it }

    // Suppress deprecation for Path#computeBounds(RectF, boolean) as new API is hidden behind
    // flag currently
    @Suppress("deprecation")
    private fun configureOutlineAndClip() {
        if (outlineDirty) {
            val outlineIsNeeded = clip || shadowElevation > 0f
            var needsPathClipInDisplayList = false
            if (!outlineIsNeeded) {
                impl.clip = false
                impl.setOutline(null, IntSize.Zero)
            } else {
                val tmpPath = outlinePath
                if (tmpPath != null) {
                    val bounds = obtainPathBounds()
                    tmpPath.asAndroidPath().computeBounds(bounds, false)
                    val androidOutline =
                        updatePathOutline(tmpPath)?.apply { alpha = this@GraphicsLayer.alpha }
                    impl.setOutline(
                        androidOutline,
                        IntSize(bounds.width().fastRoundToInt(), bounds.height().fastRoundToInt()),
                    )
                    if (usePathForClip && clip) {
                        impl.clip = false
                        needsPathClipInDisplayList = true
                    } else {
                        impl.clip = clip
                    }
                } else {
                    impl.clip = clip
                    var tmpOutlineSize = Size.Zero
                    val roundRectOutline =
                        obtainAndroidOutline()
                            .apply {
                                resolveOutlinePosition { outlineTopLeft, outlineSize ->
                                    tmpOutlineSize = outlineSize
                                    val left = outlineTopLeft.x.fastRoundToInt()
                                    val top = outlineTopLeft.y.fastRoundToInt()
                                    val right =
                                        (outlineTopLeft.x + outlineSize.width).fastRoundToInt()
                                    val bottom =
                                        (outlineTopLeft.y + outlineSize.height).fastRoundToInt()
                                    setRoundRect(left, top, right, bottom, roundRectCornerRadius)
                                }
                            }
                            .apply { alpha = this@GraphicsLayer.alpha }
                    impl.setOutline(roundRectOutline, tmpOutlineSize.roundToIntSize())
                }
            }
            if (needsPathClipInDisplayList || isDisplayListClippedByPath) {
                // Re-record the displaylist when applying or clearing manual path clipping.
                isDisplayListClippedByPath = false
                impl.discardDisplayList()
            }
        }
        outlineDirty = false
    }

    private inline fun <T> resolveOutlinePosition(block: (Offset, Size) -> T): T {
        val layerSize = this.size.toSize()
        val rRectTopLeft = roundRectOutlineTopLeft
        val rRectSize = roundRectOutlineSize

        val outlineSize =
            if (rRectSize.isUnspecified) {
                layerSize
            } else {
                rRectSize
            }
        return block(rRectTopLeft, outlineSize)
    }

    // Suppress deprecation for usage of setConvexPath in favor of setPath on API levels that
    // previously only supported convex path outlines
    @Suppress("deprecation")
    private fun updatePathOutline(path: Path): AndroidOutline? {
        val resultOutline: AndroidOutline?
        if (Build.VERSION.SDK_INT > Build.VERSION_CODES.P || path.isConvex) {
            resultOutline = obtainAndroidOutline()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                OutlineVerificationHelper.setPath(resultOutline, path)
            } else {
                resultOutline.setConvexPath(path.asAndroidPath())
            }
            resultOutline.offset(outsetLeft, outsetTop)
            usePathForClip = !resultOutline.canClip()
        } else { // Concave outlines are not supported on older API levels
            androidOutline?.setEmpty()
            resultOutline = null
            usePathForClip = true
            impl.isInvalidated = true
        }
        outlinePath = path
        return resultOutline
    }

    /**
     * Helper method to return the previously created [AndroidOutline] instance or creates and
     * caches it if it was not created previously.
     */
    private fun obtainAndroidOutline(): AndroidOutline =
        androidOutline ?: AndroidOutline().also { androidOutline = it }

    /**
     * Determines if this [GraphicsLayer] has been released. Any attempts to use a [GraphicsLayer]
     * after it has been released is an error.
     */
    internal fun release() {
        if (!isReleased) {
            isReleased = true
            backdropLayer?.onReleased()
            discardContentIfReleasedAndHaveNoParentLayerUsages()
        }
    }

    private fun discardContentIfReleasedAndHaveNoParentLayerUsages() {
        if (isReleased && parentLayerUsages == 0) {
            discardDisplayList()
        }
    }

    /**
     * Discards the displaylist of the GraphicsLayer. Used internally for management of
     * GraphicsLayer resources
     */
    internal fun discardDisplayList() {
        // discarding means we don't draw children layer anymore and need to remove dependencies:
        childDependenciesTracker.removeDependencies { it.onRemovedFromParentLayer() }
        isDisplayListClippedByPath = false
        impl.discardDisplayList()
    }

    /**
     * When the system is sending trim memory request all the render nodes will discard their
     * display list. in this case we are not being notified about that and don't update
     * [childDependenciesTracker], as it is done when we call [discardDisplayList] manually
     */
    @TestOnly
    internal fun emulateTrimMemory() {
        isDisplayListClippedByPath = false
        impl.discardDisplayList()
    }

    /**
     * The ID of the layer. This is used by tooling to match a layer to the associated `LayoutNode`.
     * May change on this layer and its ancestor layers when [backdropRenderEffect] activates.
     */
    public val layerId: Long
        get() = impl.layerId

    /**
     * The `uniqueDrawingId` of the owner view of this graphics layer. This is used by tooling to
     * match a layer to the associated owner View.
     */
    public val ownerViewId: Long
        get() = impl.ownerId

    public actual val outline: Outline
        get() {
            val tmpOutline = internalOutline
            val tmpPath = outlinePath
            return if (tmpOutline != null) {
                tmpOutline
            } else if (tmpPath != null) {
                Outline.Generic(tmpPath).also { internalOutline = it }
            } else {
                resolveOutlinePosition { outlineTopLeft, outlineSize ->
                    val left = outlineTopLeft.x
                    val top = outlineTopLeft.y
                    val right = left + outlineSize.width
                    val bottom = top + outlineSize.height
                    val cornerRadius = this.roundRectCornerRadius
                    if (cornerRadius > 0f) {
                        Outline.Rounded(
                            RoundRect(left, top, right, bottom, CornerRadius(cornerRadius))
                        )
                    } else {
                        Outline.Rectangle(Rect(left, top, right, bottom))
                    }
                }
                    .also { internalOutline = it }
            }
        }

    private fun resetOutlineParams() {
        internalOutline = null
        outlinePath = null
        roundRectOutlineSize = Size.Unspecified
        roundRectOutlineTopLeft = Offset.Zero
        roundRectCornerRadius = 0f
        outlineDirty = true
        usePathForClip = false
    }

    /**
     * Specifies the given path to be configured as the outline for this [GraphicsLayer]. When
     * [shadowElevation] is non-zero a shadow is produced using this [Outline].
     *
     * @param path Path to be used as the Outline for the [GraphicsLayer]
     * @sample androidx.compose.ui.graphics.samples.GraphicsLayerOutlineSample
     */
    public actual fun setPathOutline(path: Path) {
        resetOutlineParams()
        this.outlinePath = path
        configureOutlineAndClip()
    }

    /**
     * Configures a rounded rect outline for this [GraphicsLayer]. By default, [topLeft] is set to
     * [Size.Zero] and [size] is set to [Size.Unspecified] indicating that the outline should match
     * the size of the [GraphicsLayer]. When [shadowElevation] is non-zero a shadow is produced
     * using an [Outline] created from the round rect parameters provided. Additionally if [clip] is
     * true, the contents of this [GraphicsLayer] will be clipped to this geometry.
     *
     * @param topLeft The top left of the rounded rect outline
     * @param size The size of the rounded rect outline
     * @param cornerRadius The corner radius of the rounded rect outline
     * @sample androidx.compose.ui.graphics.samples.GraphicsLayerRoundRectOutline
     */
    public actual fun setRoundRectOutline(topLeft: Offset, size: Size, cornerRadius: Float) {
        val topLeftWithOutsets = topLeft + Offset(outsetLeft.toFloat(), outsetTop.toFloat())
        if (
            this.roundRectOutlineTopLeft != topLeftWithOutsets ||
                this.roundRectOutlineSize != size ||
                this.roundRectCornerRadius != cornerRadius ||
                this.outlinePath != null
        ) {
            resetOutlineParams()
            this.roundRectOutlineTopLeft = topLeftWithOutsets
            this.roundRectOutlineSize = size
            this.roundRectCornerRadius = cornerRadius
            configureOutlineAndClip()
        }
    }

    /**
     * Configures a rectangular outline for this [GraphicsLayer]. By default, both [topLeft] and
     * [size] are set to [Offset.Unspecified] and [Size.Unspecified] indicating that the outline
     * should match the bounds of the [GraphicsLayer]. When [shadowElevation] is non-zero a shadow
     * is produced using with an [Outline] created from the rect parameters provided. Additionally
     * if [clip] is true, the contents of this [GraphicsLayer] will be clipped to this geometry.
     *
     * @param topLeft The top left of the rounded rect outline
     * @param size The size of the rounded rect outline
     * @sample androidx.compose.ui.graphics.samples.GraphicsLayerRectOutline
     */
    public actual fun setRectOutline(topLeft: Offset, size: Size) {
        setRoundRectOutline(topLeft, size, 0f)
    }

    /**
     * Sets the color of the ambient shadow that is drawn when [shadowElevation] > 0f.
     *
     * By default the shadow color is black. Generally, this color will be opaque so the intensity
     * of the shadow is consistent between different graphics layers with different colors.
     *
     * The opacity of the final ambient shadow is a function of the shadow caster height, the alpha
     * channel of the [ambientShadowColor] (typically opaque), and the
     * [android.R.attr.ambientShadowAlpha] theme attribute.
     *
     * Note that this parameter is only supported on Android 9 (Pie) and above. On older versions,
     * this property always returns [Color.Black] and setting new values is ignored.
     */
    public actual var ambientShadowColor: Color
        get() = impl.ambientShadowColor
        set(value) {
            if (value != impl.ambientShadowColor) {
                impl.ambientShadowColor = value
            }
        }

    /**
     * Sets the color of the spot shadow that is drawn when [shadowElevation] > 0f.
     *
     * By default the shadow color is black. Generally, this color will be opaque so the intensity
     * of the shadow is consistent between different graphics layers with different colors.
     *
     * The opacity of the final spot shadow is a function of the shadow caster height, the alpha
     * channel of the [spotShadowColor] (typically opaque), and the [android.R.attr.spotShadowAlpha]
     * theme attribute.
     *
     * Note that this parameter is only supported on Android 9 (Pie) and above. On older versions,
     * this property always returns [Color.Black] and setting new values is ignored.
     */
    public actual var spotShadowColor: Color
        get() = impl.spotShadowColor
        set(value) {
            if (value != impl.spotShadowColor) {
                impl.spotShadowColor = value
            }
        }

    /**
     * Create an [ImageBitmap] with the contents of this [GraphicsLayer] instance. Note that
     * [GraphicsLayer.record] must be invoked first to record drawing operations before invoking
     * this method.
     *
     * @sample androidx.compose.ui.graphics.samples.GraphicsLayerToImageBitmap
     */
    public actual suspend fun toImageBitmap(): ImageBitmap =
        SnapshotImpl.toBitmap(this).asImageBitmap()

    public companion object {
        private val isRobolectric
            get() = Build.FINGERPRINT == "robolectric"

        // See b/340578758, fallback to software rendering for Robolectric tests
        private val SnapshotImpl =
            if (isRobolectric) {
                LayerSnapshotV21
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                LayerSnapshotV28
            } else {
                LayerSnapshotV22
            }
    }
}

// Any new properties added to GraphicsLayerImpl must also be copied in
// GraphicsLayer.syncPropertiesTo().
internal interface GraphicsLayerImpl {

    /**
     * The ID of the layer. This is used by tooling to match a layer to the associated LayoutNode.
     */
    val layerId: Long

    /**
     * The uniqueDrawingId of the owner view of this graphics layer. This is used by tooling to
     * match a layer to the associated owner AndroidComposeView.
     */
    val ownerId: Long

    /** @see GraphicsLayer.compositingStrategy */
    var compositingStrategy: CompositingStrategy

    /** @see GraphicsLayer.pivotOffset */
    var pivotOffset: Offset

    /** @see GraphicsLayer.alpha */
    var alpha: Float

    /** @see GraphicsLayer.blendMode */
    var blendMode: BlendMode

    /** @see GraphicsLayer.colorFilter */
    var colorFilter: ColorFilter?

    /** @see GraphicsLayer.scaleX */
    var scaleX: Float

    /** @see GraphicsLayer.scaleY */
    var scaleY: Float

    /** @see GraphicsLayer.translationX */
    var translationX: Float

    /** @see GraphicsLayer.translationY */
    var translationY: Float

    /** @see GraphicsLayer.shadowElevation */
    var shadowElevation: Float

    /** @see GraphicsLayer.ambientShadowColor */
    var ambientShadowColor: Color

    /** @see GraphicsLayer.spotShadowColor */
    var spotShadowColor: Color

    /** @see GraphicsLayer.rotationX */
    var rotationX: Float

    /** @see GraphicsLayer.rotationY */
    var rotationY: Float

    /** @see GraphicsLayer.rotationZ */
    var rotationZ: Float

    /** @see GraphicsLayer.cameraDistance */
    var cameraDistance: Float

    /** @see GraphicsLayer.clip */
    var clip: Boolean

    /** @see GraphicsLayer.renderEffect */
    var renderEffect: RenderEffect?

    /** Determine whether the GraphicsLayer implementation should invalidate itself */
    var isInvalidated: Boolean

    /** @see GraphicsLayer.setPosition */
    fun setPosition(x: Int, y: Int, size: IntSize)

    /**
     * @see GraphicsLayer.setPathOutline
     * @see GraphicsLayer.setRoundRectOutline
     */
    fun setOutline(outline: AndroidOutline?, outlineSize: IntSize)

    /** Draw the GraphicsLayer into the provided canvas */
    fun draw(canvas: Canvas)

    /** @see GraphicsLayer.record */
    fun record(
        density: Density,
        layoutDirection: LayoutDirection,
        layer: GraphicsLayer,
        block: DrawScope.() -> Unit,
    )

    val hasDisplayList: Boolean
        get() = true

    /** @see GraphicsLayer.discardDisplayList */
    fun discardDisplayList()

    /** Calculate the current transformation matrix for the layer implementation */
    fun calculateMatrix(): android.graphics.Matrix

    /** @see androidx.compose.ui.graphics.LayerOutsets */
    fun setOutsets(
        @IntRange(from = 0) left: Int,
        @IntRange(from = 0) top: Int,
        @IntRange(from = 0) right: Int,
        @IntRange(from = 0) bottom: Int,
    )

    companion object {
        val DefaultDrawBlock: DrawScope.() -> Unit = { drawRect(Color.Transparent) }
    }
}

/**
 * Optional capability interface implemented alongside [GraphicsLayerImpl] by RenderNode-backed
 * layers that can participate in [GraphicsLayer.backdropRenderEffect].
 */
internal interface BackdropLayer {

    /** Draws the layer's recorded display list directly, bypassing backdrop bookkeeping. */
    fun drawForSnapshot(canvas: Canvas)

    /**
     * Lazy provider of the host view's [BackdropHost], or `null` when this implementation cannot
     * participate in backdrop effects.
     */
    val backdropHostProvider: BackdropHostProvider?

    /**
     * Active host-view [BackdropHost] for this layer, or `null` when no backdrop effect is active
     * or this implementation does not support backdrop effects.
     */
    val backdropHost: BackdropHost?

    /** Called when the owning [GraphicsLayer] is released, even if parents still reference it. */
    fun onReleased()

    /** The [GraphicsLayer.backdropRenderEffect] set on this layer, if any. */
    val backdropEffect: RenderEffect?

    /**
     * The reusable [Canvas] wrapper passed to the draw block while this layer records, or `null` if
     * unsupported. Implementations must return the same wrapper instance across recordings so
     * identity checks against `drawContext.canvas` remain valid.
     */
    val recordingCanvas: Canvas?

    /** Returns true while this layer records into [canvas]. */
    fun isRecordingInto(canvas: android.graphics.Canvas): Boolean

    /**
     * Returns a fresh unrecorded [GraphicsLayerImpl] sharing this layer's owner and host so old
     * untracked display lists retain the previous backing node, or `null` if unsupported.
     */
    fun recreateImpl(): GraphicsLayerImpl?
}

@RequiresApi(Build.VERSION_CODES.R)
internal object OutlineVerificationHelper {

    fun setPath(outline: AndroidOutline, path: Path) {
        outline.setPath(path.asAndroidPath())
    }
}
