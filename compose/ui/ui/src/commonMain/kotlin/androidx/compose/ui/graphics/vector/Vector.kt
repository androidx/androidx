/*
 * Copyright 2019 The Android Open Source Project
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

package androidx.compose.ui.graphics.vector

import androidx.collection.MutableObjectList
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Size.Companion.Unspecified
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.BlendModeColorFilter
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmapConfig
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.graphics.isUnspecified
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.util.fastForEach
import androidx.compose.ui.util.fastRoundToInt
import kotlin.math.abs
import kotlin.math.ceil

public const val DefaultGroupName: String = ""
public const val DefaultRotation: Float = 0.0f
public const val DefaultPivotX: Float = 0.0f
public const val DefaultPivotY: Float = 0.0f
public const val DefaultScaleX: Float = 1.0f
public const val DefaultScaleY: Float = 1.0f
public const val DefaultTranslationX: Float = 0.0f
public const val DefaultTranslationY: Float = 0.0f

public val EmptyPath: List<PathNode> = emptyList<PathNode>()

public const val DefaultPathName: String = ""
public const val DefaultStrokeLineWidth: Float = 0.0f
public const val DefaultStrokeLineMiter: Float = 4.0f
public const val DefaultTrimPathStart: Float = 0.0f
public const val DefaultTrimPathEnd: Float = 1.0f
public const val DefaultTrimPathOffset: Float = 0.0f

public val DefaultStrokeLineCap: StrokeCap
    get() = StrokeCap.Butt
public val DefaultStrokeLineJoin: StrokeJoin
    get() = StrokeJoin.Miter
public val DefaultTintBlendMode: BlendMode
    get() = BlendMode.SrcIn
public val DefaultTintColor: Color
    get() = Color.Transparent
public val DefaultFillType: PathFillType
    get() = PathFillType.NonZero

/**
 * Maximum distance in pixels from an integer dimension for a draw size to be considered whole-pixel
 * and eligible for sharing a [DrawCache]. Tolerates floating-point noise from density/ContentScale
 * calculations (e.g. 53.000004f) while excluding genuinely fractional sizes (e.g. 23.5f).
 */
private const val SharedSizeTolerancePx = 0.01f

public inline fun PathData(block: PathBuilder.() -> Unit): List<PathNode> =
    with(PathBuilder()) {
        block()
        nodes
    }

public fun addPathNodes(pathStr: String?): List<PathNode> =
    if (pathStr == null) {
        EmptyPath
    } else {
        PathParser().parsePathString(pathStr).toNodes()
    }

public sealed class VNode {
    /**
     * Callback invoked whenever the node in the vector tree is modified in a way that would change
     * the output of the Vector
     */
    internal open var invalidateListener: ((VNode) -> Unit)? = null

    public fun invalidate() {
        invalidateListener?.invoke(this)
    }

    public abstract fun DrawScope.draw()
}

internal class VectorComponent(
    // Retained as a val (not cleared on root materialization) so caches holding weak references to
    // ImageVector do not evict the source ImageVector while this painter is still composed.
    private val sourceImageVector: ImageVector? = null,
    private val drawCacheProvider: DrawCacheProvider? = null,
) : VNode() {

    private var _root: GroupComponent? = null

    val root: GroupComponent
        get() =
            _root
                ?: GroupComponent()
                    .apply {
                        sourceImageVector?.let { createGroupComponent(it.root) }
                        invalidateListener = { doInvalidate() }
                    }
                    .also { _root = it }

    internal val isRootInitialized: Boolean
        get() = _root != null

    var name: String = DefaultGroupName

    private fun doInvalidate() {
        isDirty = true
        invalidateCallback.invoke()
    }

    private var isDirty = true

    private var currentDrawCache: DrawCache? = null
    private var currentSize: IntSize = IntSize.Zero
    private var currentConfig: ImageBitmapConfig = ImageBitmapConfig.Argb8888
    private var resizedAfterFirstDraw = false

    internal val cacheBitmapConfig: ImageBitmapConfig
        get() = currentDrawCache?.mCachedImage?.config ?: ImageBitmapConfig.Argb8888

    internal var invalidateCallback = {}

    internal var intrinsicColorFilter: ColorFilter? by mutableStateOf(null)

    // Conditional filter used if the vector is all one color. In this case we allocate a
    // alpha8 channel bitmap and tint the result to the desired color
    private var tintFilter: ColorFilter? = null

    internal var viewportSize by mutableStateOf(Size.Zero)

    private var previousDrawSize = Unspecified

    private var rootScaleX = 1f
    private var rootScaleY = 1f

    /** Cached lambda used to avoid allocating the lambda on each draw invocation */
    private val drawVectorBlock: DrawScope.() -> Unit = {
        with(root) { scale(rootScaleX, rootScaleY, pivot = Offset.Zero) { draw() } }
    }

    fun DrawScope.draw(alpha: Float, colorFilter: ColorFilter?) {
        // If the content of the vector has changed, or we are drawing a different size
        // update the cached image to ensure we are scaling the vector appropriately
        val currentRoot = _root
        val rootTintColor =
            when {
                currentRoot != null ->
                    if (currentRoot.isTintable) currentRoot.tintColor else Color.Unspecified
                sourceImageVector != null -> sourceImageVector.contentTintColor
                else -> Color.Unspecified
            }
        val isOneColor = rootTintColor.isSpecified
        val targetImageConfig =
            if (
                isOneColor &&
                    intrinsicColorFilter.tintableWithAlphaMask() &&
                    colorFilter.tintableWithAlphaMask()
            ) {
                ImageBitmapConfig.Alpha8
            } else {
                ImageBitmapConfig.Argb8888
            }

        if (!resizedAfterFirstDraw && previousDrawSize != Unspecified && previousDrawSize != size) {
            resizedAfterFirstDraw = true
            if (currentSize != IntSize.Zero) {
                currentDrawCache = null
            }
        }
        val roundedWidth = size.width.fastRoundToInt()
        val roundedHeight = size.height.fastRoundToInt()
        val useSharedCache =
            drawCacheProvider != null &&
                !resizedAfterFirstDraw &&
                roundedWidth >= 1 &&
                roundedHeight >= 1 &&
                abs(size.width - roundedWidth) < SharedSizeTolerancePx &&
                abs(size.height - roundedHeight) < SharedSizeTolerancePx

        val targetSize =
            if (useSharedCache) {
                IntSize(roundedWidth, roundedHeight)
            } else {
                IntSize(ceil(size.width).toInt(), ceil(size.height).toInt())
            }

        var drawCache = currentDrawCache
        var cacheChanged = false

        if (useSharedCache) {
            if (
                drawCache == null || targetSize != currentSize || targetImageConfig != currentConfig
            ) {
                drawCache = drawCacheProvider.provide(targetSize, targetImageConfig)
                cacheChanged = drawCache !== currentDrawCache
                currentDrawCache = drawCache
                currentSize = targetSize
                currentConfig = targetImageConfig
            }
        } else if (drawCache == null) {
            drawCache = DrawCache()
            cacheChanged = true
            currentDrawCache = drawCache
        }

        val needsRender =
            if (useSharedCache) {
                drawCache.mCachedImage == null
            } else {
                isDirty ||
                    previousDrawSize != size ||
                    cacheChanged ||
                    targetImageConfig != cacheBitmapConfig
            }

        if (needsRender || cacheChanged) {
            tintFilter =
                if (targetImageConfig == ImageBitmapConfig.Alpha8) {
                    ColorFilter.tint(rootTintColor.toOpaque())
                } else {
                    null
                }
        }
        if (needsRender) {
            val scaleWidth = if (useSharedCache) targetSize.width.toFloat() else size.width
            val scaleHeight = if (useSharedCache) targetSize.height.toFloat() else size.height
            rootScaleX = scaleWidth / viewportSize.width
            rootScaleY = scaleHeight / viewportSize.height
            drawCache.drawCachedImage(
                targetImageConfig,
                targetSize,
                this@draw,
                layoutDirection,
                drawVectorBlock,
            )
        }
        if (needsRender || cacheChanged) {
            isDirty = false
            previousDrawSize = size
        }
        val targetFilter =
            if (colorFilter != null) {
                colorFilter
            } else if (intrinsicColorFilter != null) {
                intrinsicColorFilter
            } else {
                tintFilter
            }
        drawCache.drawInto(this, alpha, targetFilter)
    }

    override fun DrawScope.draw() {
        draw(1.0f, null)
    }

    override fun toString(): String {
        return buildString {
            append("Params: ")
            append("\tname: ").append(name).append("\n")
            append("\tviewportWidth: ").append(viewportSize.width).append("\n")
            append("\tviewportHeight: ").append(viewportSize.height).append("\n")
        }
    }
}

internal class PathComponent : VNode() {
    var name = DefaultPathName
        set(value) {
            field = value
            invalidate()
        }

    var fill: Brush? = null
        set(value) {
            field = value
            invalidate()
        }

    var fillAlpha = 1.0f
        set(value) {
            field = value
            invalidate()
        }

    var pathData = EmptyPath
        set(value) {
            field = value
            isPathDirty = true
            invalidate()
        }

    var pathFillType = DefaultFillType
        set(value) {
            field = value
            _renderPath?.fillType = value
            invalidate()
        }

    var strokeAlpha = 1.0f
        set(value) {
            field = value
            invalidate()
        }

    var strokeLineWidth = DefaultStrokeLineWidth
        set(value) {
            field = value
            isStrokeDirty = true
            invalidate()
        }

    var stroke: Brush? = null
        set(value) {
            field = value
            invalidate()
        }

    var strokeLineCap = DefaultStrokeLineCap
        set(value) {
            field = value
            isStrokeDirty = true
            invalidate()
        }

    var strokeLineJoin = DefaultStrokeLineJoin
        set(value) {
            field = value
            isStrokeDirty = true
            invalidate()
        }

    var strokeLineMiter = DefaultStrokeLineMiter
        set(value) {
            field = value
            isStrokeDirty = true
            invalidate()
        }

    var trimPathStart = DefaultTrimPathStart
        set(value) {
            field = value
            isTrimPathDirty = true
            invalidate()
        }

    var trimPathEnd = DefaultTrimPathEnd
        set(value) {
            field = value
            isTrimPathDirty = true
            invalidate()
        }

    var trimPathOffset = DefaultTrimPathOffset
        set(value) {
            field = value
            isTrimPathDirty = true
            invalidate()
        }

    private var isPathDirty = true
    private var isStrokeDirty = true
    private var isTrimPathDirty = false

    private var strokeStyle: Stroke? = null

    private var _path: Path? = null
    private var _renderPath: Path? = null
    private var _tmpPath: Path? = null
    private var _pathMeasure: PathMeasure? = null

    internal val hasAllocatedPath: Boolean
        get() = _path != null

    internal val hasAllocatedRenderPath: Boolean
        get() = _renderPath != null && _renderPath !== _path

    private fun obtainPath(): Path {
        var target = _path
        if (target == null) {
            target = Path()
            _path = target
        }
        return target
    }

    private val tmpPath: Path
        get() {
            var localTmp = _tmpPath
            if (localTmp == null) {
                localTmp = Path()
                _tmpPath = localTmp
            }
            return localTmp
        }

    private val pathMeasure: PathMeasure
        get() {
            var measure = _pathMeasure
            if (measure == null) {
                measure = PathMeasure()
                _pathMeasure = measure
            }
            return measure
        }

    private fun updatePath(): Path {
        val targetPath = obtainPath()
        // The call below resets the path
        pathData.toPath(targetPath)
        return updateRenderPath(targetPath)
    }

    private fun updateRenderPath(sourcePath: Path = obtainPath()): Path {
        val targetRenderPath: Path
        if (trimPathStart == DefaultTrimPathStart && trimPathEnd == DefaultTrimPathEnd) {
            targetRenderPath = sourcePath
            _renderPath = targetRenderPath
        } else {
            val currentRenderPath = _renderPath
            if (currentRenderPath == null || currentRenderPath === sourcePath) {
                targetRenderPath = Path()
                _renderPath = targetRenderPath
            } else {
                targetRenderPath = currentRenderPath
                targetRenderPath.rewind()
            }

            val measure = pathMeasure
            measure.setPath(sourcePath, false)
            val length = measure.length
            val start = ((trimPathStart + trimPathOffset) % 1f) * length
            val end = ((trimPathEnd + trimPathOffset) % 1f) * length
            if (start > end) {
                val dstPath = tmpPath
                dstPath.reset()
                measure.getSegment(start, length, dstPath, true)
                targetRenderPath.addPath(dstPath)
                dstPath.reset()
                measure.getSegment(0f, end, dstPath, true)
                targetRenderPath.addPath(dstPath)
            } else {
                measure.getSegment(start, end, targetRenderPath, true)
            }
        }
        targetRenderPath.fillType = pathFillType
        return targetRenderPath
    }

    override fun DrawScope.draw() {
        if (fill == null && stroke == null) {
            return
        }
        val targetRenderPath =
            if (isPathDirty) {
                updatePath()
            } else if (isTrimPathDirty) {
                updateRenderPath()
            } else {
                _renderPath ?: updatePath()
            }
        isPathDirty = false
        isTrimPathDirty = false

        fill?.let { drawPath(targetRenderPath, brush = it, alpha = fillAlpha) }
        stroke?.let {
            var targetStroke = strokeStyle
            if (isStrokeDirty || targetStroke == null) {
                targetStroke =
                    Stroke(strokeLineWidth, strokeLineMiter, strokeLineCap, strokeLineJoin)
                strokeStyle = targetStroke
                isStrokeDirty = false
            }
            drawPath(targetRenderPath, brush = it, alpha = strokeAlpha, style = targetStroke)
        }
    }

    override fun toString() = _path?.toString() ?: ""
}

internal class GroupComponent : VNode() {
    private var groupMatrix: Matrix? = null

    internal val hasAllocatedMatrix: Boolean
        get() = groupMatrix != null

    private val children = mutableListOf<VNode>()

    /**
     * Flag to determine if the contents of this group can be rendered with a single color This is
     * true if all the paths and groups within this group can be rendered with the same color
     */
    var isTintable = true
        private set

    /**
     * Tint color to render all the contents of this group. This is configured only if all the
     * contents within the group are the same color
     */
    var tintColor = Color.Unspecified
        private set

    /**
     * Helper method to inspect whether the provided brush matches the current color of paths within
     * the group in order to help determine if only an alpha channel bitmap can be allocated and
     * tinted in order to save on memory overhead.
     */
    private fun markTintForBrush(brush: Brush?) {
        if (!isTintable) return
        mergeTintForBrush(
            brush = brush,
            currentTint = tintColor,
            onTintColor = { tintColor = it },
            onNotTintable = { markNotTintable() },
        )
    }

    /**
     * Helper method to inspect whether the provided color matches the current color of paths within
     * the group in order to help determine if only an alpha channel bitmap can be allocated and
     * tinted in order to save on memory overhead.
     */
    private fun markTintForColor(color: Color) {
        if (!isTintable) return
        mergeTintForColor(
            color = color,
            currentTint = tintColor,
            onTintColor = { tintColor = it },
            onNotTintable = { markNotTintable() },
        )
    }

    private fun markTintForVNode(node: VNode) {
        if (node is PathComponent) {
            markTintForBrush(node.fill)
            markTintForBrush(node.stroke)
        } else if (node is GroupComponent) {
            if (node.isTintable && isTintable) {
                markTintForColor(node.tintColor)
            } else {
                markNotTintable()
            }
        }
    }

    private fun markNotTintable() {
        isTintable = false
        tintColor = Color.Unspecified
    }

    var clipPathData = EmptyPath
        set(value) {
            field = value
            isClipPathDirty = true
            invalidate()
        }

    private val willClipPath: Boolean
        get() = clipPathData.isNotEmpty()

    private var isClipPathDirty = true

    private var clipPath: Path? = null

    override var invalidateListener: ((VNode) -> Unit)? = null

    private val wrappedListener: (VNode) -> Unit = { node ->
        markTintForVNode(node)
        invalidateListener?.invoke(node)
    }

    private fun updateClipPath() {
        if (willClipPath) {
            var targetClip = clipPath
            if (targetClip == null) {
                targetClip = Path()
                clipPath = targetClip
            }

            // toPath() will reset the path we send
            clipPathData.toPath(targetClip)
        }
    }

    // If the name changes we should re-draw as individual nodes could
    // be modified based off of this name parameter.
    var name = DefaultGroupName
        set(value) {
            field = value
            invalidate()
        }

    var rotation = DefaultRotation
        set(value) {
            field = value
            isMatrixDirty = true
            invalidate()
        }

    var pivotX = DefaultPivotX
        set(value) {
            field = value
            isMatrixDirty = true
            invalidate()
        }

    var pivotY = DefaultPivotY
        set(value) {
            field = value
            isMatrixDirty = true
            invalidate()
        }

    var scaleX = DefaultScaleX
        set(value) {
            field = value
            isMatrixDirty = true
            invalidate()
        }

    var scaleY = DefaultScaleY
        set(value) {
            field = value
            isMatrixDirty = true
            invalidate()
        }

    var translationX = DefaultTranslationX
        set(value) {
            field = value
            isMatrixDirty = true
            invalidate()
        }

    var translationY = DefaultTranslationY
        set(value) {
            field = value
            isMatrixDirty = true
            invalidate()
        }

    val numChildren: Int
        get() = children.size

    private var isMatrixDirty = true
    private var hasMatrixTransform = false

    private fun updateMatrix() {
        if (
            rotation == DefaultRotation &&
                scaleX == DefaultScaleX &&
                scaleY == DefaultScaleY &&
                translationX == DefaultTranslationX &&
                translationY == DefaultTranslationY
        ) {
            hasMatrixTransform = false
            return
        }
        hasMatrixTransform = true
        val matrix: Matrix
        val target = groupMatrix
        if (target == null) {
            matrix = Matrix()
            groupMatrix = matrix
        } else {
            matrix = target
            matrix.reset()
        }
        // M = T(translationX + pivotX, translationY + pivotY) *
        //     R(rotation) * S(scaleX, scaleY) *
        //     T(-pivotX, -pivotY)
        matrix.translate(translationX + pivotX, translationY + pivotY)
        matrix.rotateZ(degrees = rotation)
        matrix.scale(scaleX, scaleY, 1f)
        matrix.translate(-pivotX, -pivotY)
    }

    fun insertAt(index: Int, instance: VNode) {
        if (index < numChildren) {
            children[index] = instance
        } else {
            children.add(instance)
        }

        markTintForVNode(instance)

        instance.invalidateListener = wrappedListener
        invalidate()
    }

    fun move(from: Int, to: Int, count: Int) {
        if (from > to) {
            var current = to
            repeat(count) {
                val node = children[from]
                children.removeAt(from)
                children.add(current, node)
                current++
            }
        } else {
            repeat(count) {
                val node = children[from]
                children.removeAt(from)
                children.add(to - 1, node)
            }
        }
        invalidate()
    }

    fun remove(index: Int, count: Int) {
        repeat(count) {
            if (index < children.size) {
                children[index].invalidateListener = null
                children.removeAt(index)
            }
        }
        invalidate()
    }

    override fun DrawScope.draw() {
        if (isMatrixDirty) {
            updateMatrix()
            isMatrixDirty = false
        }

        if (isClipPathDirty) {
            updateClipPath()
            isClipPathDirty = false
        }

        val matrix = if (hasMatrixTransform) groupMatrix else null
        val targetClip = if (willClipPath) clipPath else null
        if (matrix != null || targetClip != null) {
            withTransform({
                if (matrix != null) {
                    transform(matrix)
                }
                if (targetClip != null) {
                    clipPath(targetClip)
                }
            }) {
                children.fastForEach { node -> with(node) { this@draw.draw() } }
            }
        } else {
            children.fastForEach { node -> with(node) { this@draw.draw() } }
        }
    }

    override fun toString(): String {
        val sb = StringBuilder().append("VGroup: ").append(name)
        children.fastForEach { node -> sb.append("\t").append(node.toString()).append("\n") }
        return sb.toString()
    }
}

/**
 * Merges [brush] into a single-color tint state represented by [currentTint], invoking
 * [onTintColor] when the first specified solid color is encountered or [onNotTintable] if [brush]
 * is not a [SolidColor] or conflicts with [currentTint]'s RGB channels.
 */
private inline fun mergeTintForBrush(
    brush: Brush?,
    currentTint: Color,
    onTintColor: (Color) -> Unit,
    onNotTintable: () -> Unit,
) {
    if (brush == null) return
    if (brush is SolidColor) {
        mergeTintForColor(brush.value, currentTint, onTintColor, onNotTintable)
    } else {
        // If the brush is not a solid color then we require explicit ARGB channels in the cached
        // bitmap
        onNotTintable()
    }
}

/**
 * Merges [color] into a single-color tint state represented by [currentTint], invoking
 * [onTintColor] when [currentTint] is unspecified or [onNotTintable] if [color]'s RGB channels
 * conflict with [currentTint].
 */
private inline fun mergeTintForColor(
    color: Color,
    currentTint: Color,
    onTintColor: (Color) -> Unit,
    onNotTintable: () -> Unit,
) {
    if (color.isSpecified) {
        if (currentTint.isUnspecified) {
            onTintColor(color)
        } else if (!currentTint.rgbEqual(color)) {
            onNotTintable()
        }
    }
}

/**
 * Computes the opaque single solid RGB [Color] shared by all paths in [root], or
 * [Color.Unspecified] if [root] contains no specified solid color, multiple distinct RGB colors, or
 * any non-[SolidColor] brush.
 */
internal fun computeSingleTintColor(root: VectorGroup): Color {
    var tintColor = Color.Unspecified
    var pending: MutableObjectList<VectorGroup>? = null
    var current: VectorGroup? = root
    while (current != null) {
        for (i in 0 until current.size) {
            when (val child = current[i]) {
                is VectorPath -> {
                    mergeTintForBrush(
                        brush = child.fill,
                        currentTint = tintColor,
                        onTintColor = { tintColor = it },
                        onNotTintable = {
                            return Color.Unspecified
                        },
                    )
                    mergeTintForBrush(
                        brush = child.stroke,
                        currentTint = tintColor,
                        onTintColor = { tintColor = it },
                        onNotTintable = {
                            return Color.Unspecified
                        },
                    )
                }
                is VectorGroup -> {
                    val stack = pending ?: MutableObjectList<VectorGroup>(4).also { pending = it }
                    stack.add(child)
                }
            }
        }
        current =
            if (pending != null && pending.isNotEmpty()) {
                pending.removeAt(pending.size - 1)
            } else {
                null
            }
    }
    return if (tintColor.isSpecified) tintColor.toOpaque() else Color.Unspecified
}

/**
 * helper method to verify if the rgb channels are equal excluding comparison of the alpha channel
 */
internal fun Color.rgbEqual(other: Color) =
    this.red == other.red && this.green == other.green && this.blue == other.blue

/** helper method to get the opaque version of color */
internal fun Color.toOpaque(): Color = if (this.alpha != 1.0F) this.copy(alpha = 1.0F) else this

/**
 * Helper method to determine if a particular ColorFilter will generate the same output if the
 * bitmap has an Alpha8 or ARGB8888 configuration
 */
internal fun ColorFilter?.tintableWithAlphaMask() =
    if (this is BlendModeColorFilter) {
        this.blendMode == BlendMode.SrcIn || this.blendMode == BlendMode.SrcOver
    } else {
        this == null
    }
