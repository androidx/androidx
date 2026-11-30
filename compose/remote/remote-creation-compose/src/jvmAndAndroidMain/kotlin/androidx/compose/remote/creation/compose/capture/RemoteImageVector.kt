/*
 * Copyright 2025 The Android Open Source Project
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

@file:JvmName("RemoteImageVectorKt")
@file:JvmMultifileClass

package androidx.compose.remote.creation.compose.capture

import androidx.annotation.RestrictTo
import androidx.compose.remote.creation.compose.shaders.RemoteBrush
import androidx.compose.remote.creation.compose.state.RemoteBlendMode
import androidx.compose.remote.creation.compose.state.RemoteColor
import androidx.compose.remote.creation.compose.state.RemoteDp
import androidx.compose.remote.creation.compose.state.RemoteFloat
import androidx.compose.remote.creation.compose.state.RemotePathFillType
import androidx.compose.remote.creation.compose.state.RemoteStrokeCap
import androidx.compose.remote.creation.compose.state.RemoteStrokeJoin
import androidx.compose.remote.creation.compose.state.asRemoteDp
import androidx.compose.remote.creation.compose.state.rf
import androidx.compose.remote.creation.compose.vector.RemotePathData
import androidx.compose.remote.creation.compose.vector.RemotePathNode
import androidx.compose.remote.creation.compose.vector.RemotePathScope
import androidx.compose.remote.creation.compose.vector.RemoteVectorPainter
import androidx.compose.runtime.Immutable

/**
 * A base class for defining vector graphics that can be drawn in a remote compose. It could be
 * rendered by passing it as an argument to [RemoteVectorPainter].
 *
 * @sample androidx.compose.remote.creation.compose.samples.RemoteImageVectorSample
 * @property name Name of the vector asset.
 * @property defaultWidth The default width of the vector asset in [RemoteDp].
 * @property defaultHeight The default height of the vector asset in [RemoteDp].
 * @property viewportWidth The width of the viewport space in virtual viewport units.
 * @property viewportHeight The height of the viewport space in virtual viewport units.
 * @property tintColor Optional [RemoteColor] tint applied to the vector graphic, or `null` if
 *   untinted.
 * @property tintBlendMode The [RemoteBlendMode] used to apply [tintColor].
 * @property autoMirror Determines if the vector asset should automatically be mirrored for right to
 *   left locales.
 */
@Immutable
public class RemoteImageVector
internal constructor(
    public val name: String,
    public val defaultWidth: RemoteDp,
    public val defaultHeight: RemoteDp,
    public val viewportWidth: RemoteFloat,
    public val viewportHeight: RemoteFloat,
    public val tintColor: RemoteColor? = null,
    public val tintBlendMode: RemoteBlendMode = RemoteBlendMode.SrcIn,
    @get:Suppress("GetterSetterNames") public val autoMirror: Boolean = false,
) {
    internal constructor(
        name: String,
        viewportWidth: RemoteFloat,
        viewportHeight: RemoteFloat,
        tintColor: RemoteColor? = null,
        tintBlendMode: RemoteBlendMode = RemoteBlendMode.SrcIn,
        autoMirror: Boolean = false,
    ) : this(
        name = name,
        defaultWidth = viewportWidth.asRemoteDp(),
        defaultHeight = viewportHeight.asRemoteDp(),
        viewportWidth = viewportWidth,
        viewportHeight = viewportHeight,
        tintColor = tintColor,
        tintBlendMode = tintBlendMode,
        autoMirror = autoMirror,
    )

    internal lateinit var root: RemoteVectorGroup

    internal val remoteTintBlendMode: RemoteBlendMode
        get() = tintBlendMode

    /**
     * Indicates whether this [RemoteImageVector] contains any clip paths.
     *
     * Traverses the root and any nested groups in the vector hierarchy to check if any group
     * specifies non-empty clip path data. This can be used to verify compatibility with player
     * profiles that may not support clipping operations.
     */
    internal val hasClipPath: Boolean by lazy(LazyThreadSafetyMode.NONE) { root.hasClipPath }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is RemoteImageVector) return false
        if (name != other.name) return false
        if (defaultWidth != other.defaultWidth) return false
        if (defaultHeight != other.defaultHeight) return false
        if (viewportWidth != other.viewportWidth) return false
        if (viewportHeight != other.viewportHeight) return false
        if (tintColor != other.tintColor) return false
        if (tintBlendMode != other.tintBlendMode) return false
        if (autoMirror != other.autoMirror) return false
        if (root != other.root) return false
        return true
    }

    override fun hashCode(): Int {
        var result = name.hashCode()
        result = 31 * result + defaultWidth.hashCode()
        result = 31 * result + defaultHeight.hashCode()
        result = 31 * result + viewportWidth.hashCode()
        result = 31 * result + viewportHeight.hashCode()
        result = 31 * result + (tintColor?.hashCode() ?: 0)
        result = 31 * result + tintBlendMode.hashCode()
        result = 31 * result + autoMirror.hashCode()
        result = 31 * result + root.hashCode()
        return result
    }

    override fun toString(): String =
        "RemoteImageVector(name=$name, defaultWidth=$defaultWidth, defaultHeight=$defaultHeight, " +
            "viewportWidth=$viewportWidth, viewportHeight=$viewportHeight, " +
            "tintColor=$tintColor, tintBlendMode=$tintBlendMode, autoMirror=$autoMirror)"

    public companion object

    /**
     * Builder used to construct a Vector graphic tree. This is useful for caching the result of
     * expensive operations used to construct a vector graphic for compose. For example, the vector
     * graphic could be serialized and downloaded from a server and represented internally in a
     * [RemoteImageVector] before it is composed. The generated [RemoteImageVector] is recommended
     * to be memoized across composition calls to avoid doing redundant work.
     */
    @Suppress("EmptyBuilder", "OptionalBuilderConstructorArgument")
    public class Builder
    /**
     * Creates a [Builder] with the specified dimensions and configuration.
     *
     * @param defaultWidth The default width of the vector asset in [RemoteDp]
     * @param defaultHeight The default height of the vector asset in [RemoteDp]
     * @param viewportWidth The width of the viewport space in virtual viewport units (the virtual
     *   canvas coordinate space where paths are drawn).
     * @param viewportHeight The height of the viewport space in virtual viewport units (the virtual
     *   canvas coordinate space where paths are drawn).
     * @param tintColor Optional [RemoteColor] used to tint the entire vector image. Defaults to
     *   `null` (no tint).
     * @param name Name of the vector asset. Defaults to [DefaultGroupName].
     * @param tintBlendMode The [RemoteBlendMode] used to apply the tint color. Defaults to
     *   [RemoteBlendMode.SrcIn].
     * @param autoMirror Determines if the vector asset should automatically be mirrored for right
     *   to left locales. Defaults to `false`.
     */
    @Suppress("OptionalBuilderConstructorArgument")
    public constructor(
        private val defaultWidth: RemoteDp,
        private val defaultHeight: RemoteDp,
        private val viewportWidth: RemoteFloat,
        private val viewportHeight: RemoteFloat,
        @Suppress("OptionalBuilderConstructorArgument") private val tintColor: RemoteColor? = null,
        private val name: String = DefaultGroupName,
        private val tintBlendMode: RemoteBlendMode = RemoteBlendMode.SrcIn,
        private val autoMirror: Boolean = false,
    ) {
        /**
         * Create a [Builder] with default dimensions matching [viewportWidth] and [viewportHeight].
         *
         * @param viewportWidth The width of the viewport space in virtual viewport units (also used
         *   as the default width in Dp).
         * @param viewportHeight The height of the viewport space in virtual viewport units (also
         *   used as the default height in Dp).
         * @param tintColor Optional [RemoteColor] used to tint the entire vector image. Defaults to
         *   `null` (no tint).
         * @param name Name of the vector asset. Defaults to [DefaultGroupName].
         * @param tintBlendMode The [RemoteBlendMode] used to apply the tint color. Defaults to
         *   [RemoteBlendMode.SrcIn].
         * @param autoMirror Determines if the vector asset should automatically be mirrored for
         *   right to left locales. Defaults to `false`.
         */
        @Suppress("OptionalBuilderConstructorArgument")
        public constructor(
            viewportWidth: RemoteFloat,
            viewportHeight: RemoteFloat,
            @Suppress("OptionalBuilderConstructorArgument") tintColor: RemoteColor? = null,
            name: String = DefaultGroupName,
            tintBlendMode: RemoteBlendMode = RemoteBlendMode.SrcIn,
            autoMirror: Boolean = false,
        ) : this(
            defaultWidth = viewportWidth.asRemoteDp(),
            defaultHeight = viewportHeight.asRemoteDp(),
            viewportWidth = viewportWidth,
            viewportHeight = viewportHeight,
            tintColor = tintColor,
            name = name,
            tintBlendMode = tintBlendMode,
            autoMirror = autoMirror,
        )

        private val nodes = ArrayList<RemoteGroupParams>()

        private var root = RemoteGroupParams()
        private var isConsumed = false

        private val currentGroup: RemoteGroupParams
            get() = nodes.peek()

        init {
            nodes.push(root)
        }

        /**
         * Create a new group and push it to the front of the stack of ImageVector nodes
         *
         * @param name the name of the group
         * @param rotate the rotation of the group in degrees
         * @param pivotX the x coordinate of the pivot point to rotate or scale the group
         * @param pivotY the y coordinate of the pivot point to rotate or scale the group
         * @param scaleX the scale factor in the X-axis to apply to the group
         * @param scaleY the scale factor in the Y-axis to apply to the group
         * @param translationX the translation in virtual pixels to apply along the x-axis
         * @param translationY the translation in virtual pixels to apply along the y-axis
         * @param clipPathData the path information used to clip the content within the group
         * @return This ImageVector.Builder instance as a convenience for chaining calls
         */
        @Suppress("MissingGetterMatchingBuilder")
        internal fun addGroup(
            name: String = DefaultGroupName,
            rotate: RemoteFloat = DefaultRotation,
            pivotX: RemoteFloat = DefaultPivotX,
            pivotY: RemoteFloat = DefaultPivotY,
            scaleX: RemoteFloat = DefaultScaleX,
            scaleY: RemoteFloat = DefaultScaleY,
            translationX: RemoteFloat = DefaultTranslationX,
            translationY: RemoteFloat = DefaultTranslationY,
            clipPathData: List<RemotePathNode> = EmptyPath,
        ): Builder {
            ensureNotConsumed()
            val group =
                RemoteGroupParams(
                    name,
                    rotate,
                    pivotX,
                    pivotY,
                    scaleX,
                    scaleY,
                    translationX,
                    translationY,
                    clipPathData,
                )
            nodes.push(group)
            return this
        }

        /**
         * Pops the topmost VectorGroup from this ImageVector.Builder. This is used to indicate that
         * no additional ImageVector nodes will be added to the current VectorGroup
         *
         * @return This ImageVector.Builder instance as a convenience for chaining calls
         */
        internal fun clearGroup(): Builder {
            ensureNotConsumed()
            val popped = nodes.pop()
            currentGroup.children.add(popped.asVectorGroup())
            return this
        }

        /**
         * Add a path to the ImageVector graphic. This represents a leaf node in the ImageVector
         * graphics tree structure
         *
         * @param pathData path information to render the shape of the path
         * @param pathFillType rule to determine how the interior of the path is to be calculated
         * @param name the name of the path
         * @param fill specifies the [RemoteBrush] used to fill the path
         * @param fillAlpha the alpha opacity to fill the path, in the range `0.0f` to `1.0f`
         * @param stroke specifies the [RemoteBrush] used to fill the stroke
         * @param strokeAlpha the alpha opacity to stroke the path, in the range `0.0f` to `1.0f`
         * @param strokeLineWidth the width of the line to stroke the path, in virtual viewport
         *   units
         * @param strokeLineCap specifies the linecap for a stroked path
         * @param strokeLineJoin specifies the linejoin for a stroked path
         * @param strokeLineMiter specifies the miter limit for a stroked path
         * @param trimPathStart specifies the fraction of the path to trim from the start in the
         *   range `0.0f` to `1.0f`. Values outside the range will wrap around the length of the
         *   path. Default is `0.0f`.
         * @param trimPathEnd specifies the fraction of the path to trim from the end in the range
         *   `0.0f` to `1.0f`. Values outside the range will wrap around the length of the path.
         *   Default is `1.0f`.
         * @param trimPathOffset specifies the fraction to shift the path trim region in the range
         *   `0.0f` to `1.0f`. Values outside the range will wrap around the length of the path.
         *   Default is `0.0f`.
         * @return This ImageVector.Builder instance as a convenience for chaining calls
         */
        @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
        @Suppress("MissingGetterMatchingBuilder")
        public fun addPath(
            pathData: List<RemotePathNode>,
            pathFillType: RemotePathFillType = DefaultFillType,
            name: String = DefaultPathName,
            fill: RemoteBrush? = null,
            fillAlpha: RemoteFloat = 1.0f.rf,
            stroke: RemoteBrush? = null,
            strokeAlpha: RemoteFloat = 1.0f.rf,
            strokeLineWidth: RemoteFloat = DefaultStrokeLineWidth,
            strokeLineCap: RemoteStrokeCap = DefaultStrokeLineCap,
            strokeLineJoin: RemoteStrokeJoin = DefaultStrokeLineJoin,
            strokeLineMiter: RemoteFloat = DefaultStrokeLineMiter,
            trimPathStart: RemoteFloat = DefaultTrimPathStart,
            trimPathEnd: RemoteFloat = DefaultTrimPathEnd,
            trimPathOffset: RemoteFloat = DefaultTrimPathOffset,
        ): Builder {
            ensureNotConsumed()
            currentGroup.children.add(
                RemoteVectorPath(
                    name,
                    pathData,
                    pathFillType,
                    fill,
                    fillAlpha,
                    stroke,
                    strokeAlpha,
                    strokeLineWidth,
                    strokeLineCap,
                    strokeLineJoin,
                    strokeLineMiter,
                    trimPathStart,
                    trimPathEnd,
                    trimPathOffset,
                )
            )
            return this
        }

        /**
         * Construct a [RemoteImageVector]. This concludes the creation process of a
         * [RemoteImageVector] graphic. This builder cannot be re-used to create additional
         * [RemoteImageVector] instances.
         *
         * @return The newly created [RemoteImageVector] instance
         * @throws IllegalStateException if [build] has already been called on this builder.
         */
        public fun build(): RemoteImageVector {
            ensureNotConsumed()
            // pop all groups except for the root
            while (nodes.size > 1) {
                clearGroup()
            }

            val vectorImage =
                RemoteImageVector(
                        name = name,
                        defaultWidth = defaultWidth,
                        defaultHeight = defaultHeight,
                        viewportWidth = viewportWidth,
                        viewportHeight = viewportHeight,
                        tintColor = tintColor,
                        tintBlendMode = tintBlendMode,
                        autoMirror = autoMirror,
                    )
                    .apply { root = this@Builder.root.asVectorGroup() }

            isConsumed = true

            return vectorImage
        }

        /** Throws IllegalStateException if the ImageVector.Builder has already been consumed */
        private fun ensureNotConsumed() {
            if (isConsumed) {
                throw IllegalStateException(
                    "RemoteImageVector.Builder is single use, create a new instance " +
                        "to create a new ImageVector"
                )
            }
        }

        /**
         * Helper method to create an immutable VectorGroup object from an set of GroupParams which
         * represent a group that is in the middle of being constructed
         */
        private fun RemoteGroupParams.asVectorGroup(): RemoteVectorGroup =
            RemoteVectorGroup(
                name,
                rotate,
                pivotX,
                pivotY,
                scaleX,
                scaleY,
                translationX,
                translationY,
                clipPathData,
                children,
            )

        /**
         * Internal helper class to help assist with in progress creation of a vector group before
         * creating the immutable result
         */
        private class RemoteGroupParams(
            var name: String = DefaultGroupName,
            var rotate: RemoteFloat = DefaultRotation,
            var pivotX: RemoteFloat = DefaultPivotX,
            var pivotY: RemoteFloat = DefaultPivotY,
            var scaleX: RemoteFloat = DefaultScaleX,
            var scaleY: RemoteFloat = DefaultScaleY,
            var translationX: RemoteFloat = DefaultTranslationX,
            var translationY: RemoteFloat = DefaultTranslationY,
            var clipPathData: List<RemotePathNode> = EmptyPath,
            var children: MutableList<RemoteVectorNode> = mutableListOf(),
        )
    }
}

internal sealed class RemoteVectorNode

/**
 * Defines a group of paths or subgroups, plus transformation information. The transformations are
 * defined in the same coordinates as the viewport. The transformations are applied in the order of
 * scale, rotate then translate.
 */
internal class RemoteVectorGroup
internal constructor(
    /** Name of the corresponding group */
    val name: String = DefaultGroupName,

    /** Rotation of the group in degrees */
    val rotation: RemoteFloat = DefaultRotation,

    /** X coordinate of the pivot point to rotate or scale the group */
    val pivotX: RemoteFloat = DefaultPivotX,

    /** Y coordinate of the pivot point to rotate or scale the group */
    val pivotY: RemoteFloat = DefaultPivotY,

    /** Scale factor in the X-axis to apply to the group */
    val scaleX: RemoteFloat = DefaultScaleX,

    /** Scale factor in the Y-axis to apply to the group */
    val scaleY: RemoteFloat = DefaultScaleY,

    /** Translation in virtual pixels to apply along the x-axis */
    val translationX: RemoteFloat = DefaultTranslationX,

    /** Translation in virtual pixels to apply along the y-axis */
    val translationY: RemoteFloat = DefaultTranslationY,

    /** Path information used to clip the content within the group */
    val clipPathData: List<RemotePathNode> = EmptyPath,

    /** Child Vector nodes that are part of this group, this can contain paths or other groups */
    private val children: List<RemoteVectorNode> = emptyList(),
) : RemoteVectorNode(), Iterable<RemoteVectorNode> {

    /** Whether this group or any of its child groups contain clip path data. */
    val hasClipPath: Boolean
        get() {
            if (clipPathData.isNotEmpty()) {
                return true
            }
            for (i in 0 until children.size) {
                val child = children[i]
                if (child is RemoteVectorGroup && child.hasClipPath) {
                    return true
                }
            }
            return false
        }

    val size: Int
        get() = children.size

    operator fun get(index: Int): RemoteVectorNode {
        return children[index]
    }

    override fun iterator(): Iterator<RemoteVectorNode> {
        return object : Iterator<RemoteVectorNode> {

            val it = children.iterator()

            override fun hasNext(): Boolean = it.hasNext()

            override fun next(): RemoteVectorNode = it.next()
        }
    }
}

/**
 * Leaf node of a Vector graphics tree. This specifies a path shape and parameters to color and
 * style the shape itself
 */
internal class RemoteVectorPath
internal constructor(
    /** Name of the corresponding path */
    val name: String,

    /** Path information to render the shape of the path */
    val pathData: List<RemotePathNode>,

    /** Rule to determine how the interior of the path is to be calculated */
    val pathFillType: RemotePathFillType,

    /** Specifies the brush used to fill the path */
    val fill: RemoteBrush? = null,

    /** Opacity to fill the path */
    val fillAlpha: RemoteFloat = 1.0f.rf,

    /** Specifies the brush used to fill the stroke */
    val stroke: RemoteBrush? = null,

    /** Opacity to stroke the path */
    val strokeAlpha: RemoteFloat = 1.0f.rf,

    /** Width of the line to stroke the path */
    val strokeLineWidth: RemoteFloat = DefaultStrokeLineWidth,

    /**
     * Specifies the linecap for a stroked path, either butt, round, or square. The default is butt.
     */
    val strokeLineCap: RemoteStrokeCap = DefaultStrokeLineCap,

    /**
     * Specifies the linejoin for a stroked path, either miter, round or bevel. The default is miter
     */
    val strokeLineJoin: RemoteStrokeJoin = DefaultStrokeLineJoin,

    /** Specifies the miter limit for a stroked path, the default is 4 */
    val strokeLineMiter: RemoteFloat = DefaultStrokeLineMiter,

    /**
     * Specifies the fraction of the path to trim from the start, in the range from 0 to 1. The
     * default is 0.
     */
    val trimPathStart: RemoteFloat = DefaultTrimPathStart,

    /**
     * Specifies the fraction of the path to trim from the end, in the range from 0 to 1. The
     * default is 1.
     */
    val trimPathEnd: RemoteFloat = DefaultTrimPathEnd,

    /**
     * Specifies the offset of the trim region (allows showed region to include the start and end),
     * in the range from 0 to 1. The default is 0.
     */
    val trimPathOffset: RemoteFloat = DefaultTrimPathOffset,
) : RemoteVectorNode() {

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other == null || this::class != other::class) return false

        other as RemoteVectorPath

        if (name != other.name) return false
        if (fill != other.fill) return false
        if (fillAlpha != other.fillAlpha) return false
        if (stroke != other.stroke) return false
        if (strokeAlpha != other.strokeAlpha) return false
        if (strokeLineWidth != other.strokeLineWidth) return false
        if (strokeLineCap != other.strokeLineCap) return false
        if (strokeLineJoin != other.strokeLineJoin) return false
        if (strokeLineMiter != other.strokeLineMiter) return false
        if (trimPathStart != other.trimPathStart) return false
        if (trimPathEnd != other.trimPathEnd) return false
        if (trimPathOffset != other.trimPathOffset) return false
        if (pathFillType != other.pathFillType) return false
        if (pathData != other.pathData) return false

        return true
    }

    override fun hashCode(): Int {
        var result = name.hashCode()
        result = 31 * result + pathData.hashCode()
        result = 31 * result + (fill?.hashCode() ?: 0)
        result = 31 * result + fillAlpha.hashCode()
        result = 31 * result + (stroke?.hashCode() ?: 0)
        result = 31 * result + strokeAlpha.hashCode()
        result = 31 * result + strokeLineWidth.hashCode()
        result = 31 * result + strokeLineCap.hashCode()
        result = 31 * result + strokeLineJoin.hashCode()
        result = 31 * result + strokeLineMiter.hashCode()
        result = 31 * result + trimPathStart.hashCode()
        result = 31 * result + trimPathEnd.hashCode()
        result = 31 * result + trimPathOffset.hashCode()
        result = 31 * result + pathFillType.hashCode()
        return result
    }
}

/**
 * DSL extension for adding a [RemoteVectorGroup] to [this].
 *
 * @param name the name of the group
 * @param rotate the rotation of the group in degrees
 * @param pivotX the x coordinate of the pivot point in virtual viewport units to rotate or scale
 *   the group
 * @param pivotY the y coordinate of the pivot point in virtual viewport units to rotate or scale
 *   the group
 * @param scaleX the scale factor in the X-axis to apply to the group
 * @param scaleY the scale factor in the Y-axis to apply to the group
 * @param translationX the translation in virtual viewport units to apply along the x-axis
 * @param translationY the translation in virtual viewport units to apply along the y-axis
 * @param clipPathData the path information used to clip the content within the group
 * @param block builder lambda to add children to this group
 * @return this [RemoteImageVector.Builder] instance for chaining calls
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public fun RemoteImageVector.Builder.group(
    name: String = DefaultGroupName,
    rotate: RemoteFloat = DefaultRotation,
    pivotX: RemoteFloat = DefaultPivotX,
    pivotY: RemoteFloat = DefaultPivotY,
    scaleX: RemoteFloat = DefaultScaleX,
    scaleY: RemoteFloat = DefaultScaleY,
    translationX: RemoteFloat = DefaultTranslationX,
    translationY: RemoteFloat = DefaultTranslationY,
    clipPathData: List<RemotePathNode>,
    block: RemoteImageVector.Builder.() -> Unit,
): RemoteImageVector.Builder = apply {
    addGroup(name, rotate, pivotX, pivotY, scaleX, scaleY, translationX, translationY, clipPathData)
    block()
    clearGroup()
}

/**
 * Adds a group to this [RemoteImageVector.Builder].
 *
 * @param name the name of the group
 * @param rotate the rotation of the group in degrees
 * @param pivotX the x coordinate of the pivot point in virtual viewport units to rotate or scale
 *   the group
 * @param pivotY the y coordinate of the pivot point in virtual viewport units to rotate or scale
 *   the group
 * @param scaleX the scale factor in the X-axis to apply to the group
 * @param scaleY the scale factor in the Y-axis to apply to the group
 * @param translationX the translation in virtual viewport units to apply along the x-axis
 * @param translationY the translation in virtual viewport units to apply along the y-axis
 * @param clipPath optional [RemotePathScope] lambda describing the clip path for the group's
 *   content, or `null` for no clip path
 * @param block builder lambda to add children to this group
 * @return this [RemoteImageVector.Builder] instance for chaining calls
 */
public fun RemoteImageVector.Builder.group(
    name: String = DefaultGroupName,
    rotate: RemoteFloat = DefaultRotation,
    pivotX: RemoteFloat = DefaultPivotX,
    pivotY: RemoteFloat = DefaultPivotY,
    scaleX: RemoteFloat = DefaultScaleX,
    scaleY: RemoteFloat = DefaultScaleY,
    translationX: RemoteFloat = DefaultTranslationX,
    translationY: RemoteFloat = DefaultTranslationY,
    clipPath: (RemotePathScope.() -> Unit)? = null,
    block: RemoteImageVector.Builder.() -> Unit,
): RemoteImageVector.Builder =
    group(
        name = name,
        rotate = rotate,
        pivotX = pivotX,
        pivotY = pivotY,
        scaleX = scaleX,
        scaleY = scaleY,
        translationX = translationX,
        translationY = translationY,
        clipPathData = if (clipPath != null) RemotePathData(clipPath) else EmptyPath,
        block = block,
    )

/**
 * Adds a path to this [RemoteImageVector.Builder].
 *
 * @param name name for this path. Defaults to [DefaultPathName].
 * @param fill [RemoteBrush] used to fill the path. Defaults to `null`.
 * @param fillAlpha alpha opacity to fill the path, in the range `0.0f` to `1.0f`. Defaults to
 *   `1.0f.rf`.
 * @param stroke [RemoteBrush] used to stroke the path. Defaults to `null`.
 * @param strokeAlpha alpha opacity to stroke the path, in the range `0.0f` to `1.0f`. Defaults to
 *   `1.0f.rf`.
 * @param strokeLineWidth width of the line to stroke the path, in virtual viewport units. Defaults
 *   to [DefaultStrokeLineWidth].
 * @param strokeLineCap [RemoteStrokeCap] for a stroked path. Defaults to [DefaultStrokeLineCap].
 * @param strokeLineJoin [RemoteStrokeJoin] for a stroked path. Defaults to [DefaultStrokeLineJoin].
 * @param strokeLineMiter miter limit for a stroked path. Defaults to [DefaultStrokeLineMiter].
 * @param pathFillType [RemotePathFillType] winding rule that decides how the interior of a path is
 *   calculated. Defaults to [DefaultFillType].
 * @param pathBuilder [RemotePathScope] lambda for drawing commands in this path
 * @return this [RemoteImageVector.Builder] instance for chaining calls
 */
public fun RemoteImageVector.Builder.path(
    name: String = DefaultPathName,
    fill: RemoteBrush? = null,
    fillAlpha: RemoteFloat = 1.0f.rf,
    stroke: RemoteBrush? = null,
    strokeAlpha: RemoteFloat = 1.0f.rf,
    strokeLineWidth: RemoteFloat = DefaultStrokeLineWidth,
    strokeLineCap: RemoteStrokeCap = DefaultStrokeLineCap,
    strokeLineJoin: RemoteStrokeJoin = DefaultStrokeLineJoin,
    strokeLineMiter: RemoteFloat = DefaultStrokeLineMiter,
    pathFillType: RemotePathFillType = DefaultFillType,
    pathBuilder: RemotePathScope.() -> Unit,
): RemoteImageVector.Builder =
    addPath(
        RemotePathData(pathBuilder),
        pathFillType,
        name,
        fill,
        fillAlpha,
        stroke,
        strokeAlpha,
        strokeLineWidth,
        strokeLineCap,
        strokeLineJoin,
        strokeLineMiter,
    )

private fun <T> ArrayList<T>.push(value: T): Boolean = add(value)

private fun <T> ArrayList<T>.pop(): T = this.removeAt(size - 1)

private fun <T> ArrayList<T>.peek(): T = this[size - 1]

/** For image vectors that don't have an intrinsic size. */
internal val DefaultIconSize = 24f

internal val DefaultGroupName = ""
internal val DefaultRotation = 0.0f.rf
internal val DefaultPivotX = 0.0f.rf
internal val DefaultPivotY = 0.0f.rf
internal val DefaultScaleX = 1.0f.rf
internal val DefaultScaleY = 1.0f.rf
internal val DefaultTranslationX = 0.0f.rf
internal val DefaultTranslationY = 0.0f.rf

internal val EmptyPath = emptyList<RemotePathNode>()

internal val DefaultPathName = ""
internal val DefaultStrokeLineWidth = 0.0f.rf
internal val DefaultStrokeLineMiter = 4.0f.rf
internal val DefaultTrimPathStart = 0.0f.rf
internal val DefaultTrimPathEnd = 1.0f.rf
internal val DefaultTrimPathOffset = 0.0f.rf

internal val DefaultStrokeLineCap = RemoteStrokeCap.Butt
internal val DefaultStrokeLineJoin = RemoteStrokeJoin.Miter
internal val DefaultFillType = RemotePathFillType.NonZero
