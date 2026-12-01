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

@file:JvmName("RemoteVectorPainterKt")

package androidx.compose.remote.creation.compose.vector

import androidx.compose.remote.creation.compose.capture.DefaultIconSize
import androidx.compose.remote.creation.compose.capture.RemoteImageVector
import androidx.compose.remote.creation.compose.capture.RemoteVectorGroup
import androidx.compose.remote.creation.compose.capture.RemoteVectorPath
import androidx.compose.remote.creation.compose.layout.RemoteCanvas
import androidx.compose.remote.creation.compose.layout.RemoteDrawScope
import androidx.compose.remote.creation.compose.layout.RemoteLayoutDirection
import androidx.compose.remote.creation.compose.layout.RemoteOffset
import androidx.compose.remote.creation.compose.layout.RemoteSize
import androidx.compose.remote.creation.compose.painter.RemotePainter
import androidx.compose.remote.creation.compose.state.RemoteBlendMode
import androidx.compose.remote.creation.compose.state.RemoteBlendModeColorFilter
import androidx.compose.remote.creation.compose.state.RemoteColor
import androidx.compose.remote.creation.compose.state.RemoteColorFilter
import androidx.compose.remote.creation.compose.state.rf
import androidx.compose.runtime.Stable

/** A [RemotePainter] that draws a [RemoteImageVector] into the provided [RemoteCanvas]. */
internal class RemoteVectorPainterImpl(
    private val sourceVector: RemoteImageVector? = null,
    private val sourceTintColor: RemoteColor? = null,
    private val sourceBlendMode: RemoteBlendMode? = null,
) : RemotePainter() {

    internal var root: RemoteGroupComponent
        get() = RemoteGroupComponent()
        set(value) {
            vector = RemoteVectorComponent(value)
        }

    internal var vector = RemoteVectorComponent(root)

    internal var autoMirror = false

    internal var defaultSize: RemoteSize = RemoteSize(DefaultIconSize.rf, DefaultIconSize.rf)

    /** configures the intrinsic tint that may be defined on a VectorPainter */
    internal var intrinsicColorFilter: RemoteColorFilter?
        get() = vector.intrinsicColorFilter
        set(value) {
            vector.intrinsicColorFilter = value
        }

    internal var viewportSize: RemoteSize
        get() = (vector.viewportSize)
        set(value) {
            vector.viewportSize = value
        }

    internal var name: String
        get() = vector.name
        set(value) {
            vector.name = value
        }

    override fun RemoteDrawScope.onDraw() {
        with(vector) {
            val shouldMirror = autoMirror && layoutDirection == RemoteLayoutDirection.Rtl
            if (shouldMirror) {
                withTransform({
                    translate(size.width, 0f.rf)
                    scale(-1f.rf, 1f.rf, RemoteOffset.Zero)
                }) {
                    draw(null)
                }
            } else {
                draw(null)
            }
        }
    }

    override val intrinsicSize: RemoteSize
        get() = defaultSize

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is RemoteVectorPainterImpl) return false
        if (sourceVector == null || other.sourceVector == null) return false
        return sourceVector == other.sourceVector &&
            sourceTintColor == other.sourceTintColor &&
            sourceBlendMode == other.sourceBlendMode
    }

    override fun hashCode(): Int {
        if (sourceVector == null) return super.hashCode()
        var result = sourceVector.hashCode()
        result = 31 * result + (sourceTintColor?.hashCode() ?: 0)
        result = 31 * result + (sourceBlendMode?.hashCode() ?: 0)
        return result
    }

    override fun toString(): String =
        "RemoteVectorPainter(name=$name, defaultSize=$defaultSize, viewportSize=$viewportSize, autoMirror=$autoMirror)"
}

/**
 * Creates a [RemotePainter] from a [RemoteImageVector].
 *
 * @param vector The [RemoteImageVector] to create the painter for.
 * @param tintColor The optional [RemoteColor] tint to apply to the image, or `null` for no tint.
 *   Defaults to [RemoteImageVector.tintColor].
 * @return a [RemotePainter] that draws [vector] with [tintColor]
 */
@Stable
public fun RemoteVectorPainter(
    vector: RemoteImageVector,
    tintColor: RemoteColor? = vector.tintColor,
): RemotePainter {
    return createVectorPainterFromRemoteImageVector(vector, tintColor, vector.remoteTintBlendMode)
}

/** Helper method to configure the properties of a VectorPainter that maybe re-used */
internal fun RemoteVectorPainterImpl.configureRemoteVectorPainter(
    root: RemoteGroupComponent,
    viewportSize: RemoteSize,
    name: String,
    intrinsicColorFilter: RemoteColorFilter?,
    autoMirror: Boolean = false,
    defaultSize: RemoteSize = RemoteSize(DefaultIconSize.rf, DefaultIconSize.rf),
): RemoteVectorPainterImpl = apply {
    this.root = root
    this.autoMirror = autoMirror
    this.intrinsicColorFilter = intrinsicColorFilter
    this.viewportSize = viewportSize
    this.name = name
    this.defaultSize = defaultSize
}

internal fun createColorFilter(
    tintColor: RemoteColor?,
    tintBlendMode: RemoteBlendMode,
): RemoteColorFilter? =
    if (tintColor == null || tintColor == RemoteColor.Transparent) {
        null
    } else {
        RemoteBlendModeColorFilter(tintColor, tintBlendMode)
    }

/** Helper method to create a VectorPainter instance from a RemoteImageVector */
internal fun createVectorPainterFromRemoteImageVector(
    imageVector: RemoteImageVector,
    tintColor: RemoteColor?,
    blendMode: RemoteBlendMode,
): RemoteVectorPainterImpl {
    val root = RemoteGroupComponent().createGroupComponent(imageVector.root)
    val viewport = RemoteSize(imageVector.viewportWidth, imageVector.viewportHeight)
    val defaultSize = RemoteSize(imageVector.defaultWidth.toPx(), imageVector.defaultHeight.toPx())
    return RemoteVectorPainterImpl(
            sourceVector = imageVector,
            sourceTintColor = tintColor,
            sourceBlendMode = blendMode,
        )
        .configureRemoteVectorPainter(
            root = root,
            viewportSize = viewport,
            name = imageVector.name,
            intrinsicColorFilter = createColorFilter(tintColor, blendMode),
            autoMirror = imageVector.autoMirror,
            defaultSize = defaultSize,
        )
}

internal fun RemoteGroupComponent.createGroupComponent(
    currentGroup: RemoteVectorGroup
): RemoteGroupComponent {
    for (index in 0 until currentGroup.size) {
        val vectorNode = currentGroup[index]
        if (vectorNode is RemoteVectorPath) {
            val remotePathComponent =
                RemotePathComponent().apply {
                    pathData = vectorNode.pathData
                    name = vectorNode.name
                    pathFillType = vectorNode.pathFillType
                    fill = vectorNode.fill
                    fillAlpha = vectorNode.fillAlpha
                    stroke = vectorNode.stroke
                    strokeAlpha = vectorNode.strokeAlpha
                    strokeLineWidth = vectorNode.strokeLineWidth
                    strokeLineCap = vectorNode.strokeLineCap
                    strokeLineJoin = vectorNode.strokeLineJoin
                    strokeLineMiter = vectorNode.strokeLineMiter
                    trimPathStart = vectorNode.trimPathStart
                    trimPathEnd = vectorNode.trimPathEnd
                    trimPathOffset = vectorNode.trimPathOffset
                }
            insertAt(index, remotePathComponent)
        } else if (vectorNode is RemoteVectorGroup) {
            val remoteGroupComponent =
                RemoteGroupComponent().apply {
                    name = vectorNode.name
                    rotation = vectorNode.rotation
                    scaleX = vectorNode.scaleX
                    scaleY = vectorNode.scaleY
                    translationX = vectorNode.translationX
                    translationY = vectorNode.translationY
                    pivotX = vectorNode.pivotX
                    pivotY = vectorNode.pivotY
                    clipPathData = vectorNode.clipPathData
                    createGroupComponent(vectorNode)
                }
            insertAt(index, remoteGroupComponent)
        }
    }
    return this
}

/**
 * Draws the vector painter into the provided [canvas].
 *
 * @param canvas The [RemoteCanvas] to draw onto.
 */
internal fun RemoteVectorPainterImpl.draw(canvas: RemoteCanvas) {
    with(canvas.drawScope) { draw() }
}

/**
 * Draws the [RemoteImageVector] directly into the provided [canvas].
 *
 * @param canvas The [RemoteCanvas] to draw onto.
 * @param tintColor The tint color to apply to the vector.
 */
internal fun RemoteImageVector.draw(
    canvas: RemoteCanvas,
    tintColor: RemoteColor? = this.tintColor,
) {
    val painter = RemoteVectorPainter(this, tintColor) as RemoteVectorPainterImpl
    painter.draw(canvas)
}
