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

@file:JvmName("RemoteImageVectorKt")
@file:JvmMultifileClass

package androidx.compose.remote.creation.compose.capture

import android.content.res.Resources
import androidx.annotation.DrawableRes
import androidx.compose.remote.creation.compose.layout.RemoteComposable
import androidx.compose.remote.creation.compose.layout.toRemoteBlendMode
import androidx.compose.remote.creation.compose.layout.toRemotePathFillType
import androidx.compose.remote.creation.compose.layout.toRemoteStrokeCap
import androidx.compose.remote.creation.compose.layout.toRemoteStrokeJoin
import androidx.compose.remote.creation.compose.state.RemoteColor
import androidx.compose.remote.creation.compose.state.rdp
import androidx.compose.remote.creation.compose.state.rf
import androidx.compose.remote.creation.compose.vector.toRemoteBrush
import androidx.compose.remote.creation.compose.vector.toRemotePathNodes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.VectorGroup
import androidx.compose.ui.graphics.vector.VectorPath
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.unit.isSpecified

/**
 * Load a [RemoteImageVector] from an Android vector resource.
 *
 * @sample androidx.compose.remote.creation.compose.samples.RemoteImageVectorResourceSample
 * @param id the drawable resource identifier of the vector drawable
 * @return the [RemoteImageVector] associated with the resource
 */
@RemoteComposable
@Composable
public fun RemoteImageVector.Companion.vectorResource(@DrawableRes id: Int): RemoteImageVector {
    val imageVector = ImageVector.vectorResource(id)
    return remember(imageVector) { imageVector.toRemoteImageVector() }
}

/**
 * Load a [RemoteImageVector] from an Android vector resource outside of composition.
 *
 * @param res The [Resources] instance used to load the drawable.
 * @param resId The drawable resource identifier of the vector drawable.
 * @param theme Optional [Resources.Theme] used to resolve theme attributes in the vector drawable.
 * @return The [RemoteImageVector] associated with the resource.
 */
public fun RemoteImageVector.Companion.vectorResource(
    res: Resources,
    @DrawableRes resId: Int,
    theme: Resources.Theme? = null,
): RemoteImageVector = ImageVector.vectorResource(theme, res, resId).toRemoteImageVector()

/**
 * Converts a Compose UI [ImageVector] to a [RemoteImageVector].
 *
 * Note: [androidx.compose.ui.graphics.ShaderBrush] fills and strokes are not currently supported
 * and are omitted (`null`).
 *
 * @return a [RemoteImageVector] with the paths and groups of this [ImageVector]
 */
@Stable
public fun ImageVector.toRemoteImageVector(): RemoteImageVector {
    val defWidth = if (defaultWidth.isSpecified) defaultWidth.rdp else DefaultIconSize.rdp
    val defHeight = if (defaultHeight.isSpecified) defaultHeight.rdp else DefaultIconSize.rdp
    val vWidth = if (viewportWidth.isNaN()) defWidth.value else viewportWidth.rf
    val vHeight = if (viewportHeight.isNaN()) defHeight.value else viewportHeight.rf

    val builder =
        RemoteImageVector.Builder(
            defaultWidth = defWidth,
            defaultHeight = defHeight,
            viewportWidth = vWidth,
            viewportHeight = vHeight,
            tintColor = if (tintColor == Color.Unspecified) null else RemoteColor(tintColor),
            name = name,
            tintBlendMode = tintBlendMode.toRemoteBlendMode(),
            autoMirror = autoMirror,
        )

    fun addGroupToBuilder(group: VectorGroup) {
        for (i in 0 until group.size) {
            val node = group[i]
            if (node is VectorPath) {
                builder.addPath(
                    pathData = node.pathData.toRemotePathNodes(),
                    pathFillType = node.pathFillType.toRemotePathFillType(),
                    name = node.name,
                    fill = node.fill?.toRemoteBrush(),
                    fillAlpha = node.fillAlpha.rf,
                    stroke = node.stroke?.toRemoteBrush(),
                    strokeAlpha = node.strokeAlpha.rf,
                    strokeLineWidth = node.strokeLineWidth.rf,
                    strokeLineCap = node.strokeLineCap.toRemoteStrokeCap(),
                    strokeLineJoin = node.strokeLineJoin.toRemoteStrokeJoin(),
                    strokeLineMiter = node.strokeLineMiter.rf,
                    trimPathStart = node.trimPathStart.rf,
                    trimPathEnd = node.trimPathEnd.rf,
                    trimPathOffset = node.trimPathOffset.rf,
                )
            } else if (node is VectorGroup) {
                builder.addGroup(
                    name = node.name,
                    rotate = node.rotation.rf,
                    pivotX = node.pivotX.rf,
                    pivotY = node.pivotY.rf,
                    scaleX = node.scaleX.rf,
                    scaleY = node.scaleY.rf,
                    translationX = node.translationX.rf,
                    translationY = node.translationY.rf,
                    clipPathData = node.clipPathData.toRemotePathNodes(),
                )
                addGroupToBuilder(node)
                builder.clearGroup()
            }
        }
    }

    addGroupToBuilder(root)
    return builder.build()
}
