/*
 * Copyright (C) 2024 The Android Open Source Project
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

@file:JvmName("GraphicsLayerModifierKt")

package androidx.compose.remote.creation.compose.modifier

import androidx.annotation.RestrictTo
import androidx.compose.remote.core.operations.layout.modifiers.GraphicsLayerModifierOperation
import androidx.compose.remote.creation.compose.layout.RemoteSize
import androidx.compose.remote.creation.compose.layout.remoteComponent
import androidx.compose.remote.creation.compose.shapes.RemoteCircleShape
import androidx.compose.remote.creation.compose.shapes.RemoteRectangleShape
import androidx.compose.remote.creation.compose.shapes.RemoteRoundedCornerShape
import androidx.compose.remote.creation.compose.shapes.RemoteShape
import androidx.compose.remote.creation.compose.shapes.toDimension
import androidx.compose.remote.creation.compose.state.InternalRemoteStateScope
import androidx.compose.remote.creation.compose.state.RemoteCompositingStrategy
import androidx.compose.remote.creation.compose.state.RemoteFloat
import androidx.compose.remote.creation.compose.state.RemoteStateScope
import androidx.compose.remote.creation.compose.state.RemoteTileMode
import androidx.compose.remote.creation.compose.state.densityBehavior
import androidx.compose.remote.creation.compose.state.rf
import androidx.compose.remote.creation.modifiers.GraphicsLayerModifier as CreationGraphicsLayerModifier
import androidx.compose.remote.creation.modifiers.RecordingModifier
import androidx.compose.runtime.Stable

internal data class GraphicsLayerModifier(
    val scaleX: RemoteFloat,
    val scaleY: RemoteFloat,
    val rotationX: RemoteFloat,
    val rotationY: RemoteFloat,
    val rotationZ: RemoteFloat,
    val shadowElevation: RemoteFloat,
    val transformOriginX: RemoteFloat,
    val transformOriginY: RemoteFloat,
    val translationX: RemoteFloat,
    val translationY: RemoteFloat,
    val shape: RemoteShape = RemoteRectangleShape,
    val compositingStrategy: RemoteCompositingStrategy = RemoteCompositingStrategy.Auto,
    val alpha: RemoteFloat,
    val cameraDistance: RemoteFloat,
    val renderEffect: RemoteRenderEffect?,
) : RemoteModifier.Element {

    override fun RemoteStateScope.toRecordingModifierElement(): RecordingModifier.Element =
        with(this as InternalRemoteStateScope) {
            val layer = CreationGraphicsLayerModifier()
            if (scaleX.floatId != 1f) {
                layer.setFloatAttribute(GraphicsLayerModifierOperation.SCALE_X, scaleX.floatId)
            }
            if (scaleY.floatId != 1f) {
                layer.setFloatAttribute(GraphicsLayerModifierOperation.SCALE_Y, scaleY.floatId)
            }
            if (rotationX.floatId != 0f) {
                layer.setFloatAttribute(
                    GraphicsLayerModifierOperation.ROTATION_X,
                    rotationX.floatId,
                )
            }
            if (rotationY.floatId != 0f) {
                layer.setFloatAttribute(
                    GraphicsLayerModifierOperation.ROTATION_Y,
                    rotationY.floatId,
                )
            }
            if (rotationZ.floatId != 0f) {
                layer.setFloatAttribute(
                    GraphicsLayerModifierOperation.ROTATION_Z,
                    rotationZ.floatId,
                )
            }
            if (shadowElevation.floatId != 0f) {
                layer.setFloatAttribute(
                    GraphicsLayerModifierOperation.SHADOW_ELEVATION,
                    shadowElevation.floatId,
                )
            }
            if (transformOriginX.floatId != 0f) {
                layer.setFloatAttribute(
                    GraphicsLayerModifierOperation.TRANSFORM_ORIGIN_X,
                    transformOriginX.floatId,
                )
            }
            if (transformOriginY.floatId != 0f) {
                layer.setFloatAttribute(
                    GraphicsLayerModifierOperation.TRANSFORM_ORIGIN_Y,
                    transformOriginY.floatId,
                )
            }
            if (translationX.floatId != 0f) {
                layer.setFloatAttribute(
                    GraphicsLayerModifierOperation.TRANSLATION_X,
                    translationX.floatId,
                )
            }
            if (translationY.floatId != 0f) {
                layer.setFloatAttribute(
                    GraphicsLayerModifierOperation.TRANSLATION_Y,
                    translationY.floatId,
                )
            }
            if (alpha.floatId != 1f) {
                layer.setFloatAttribute(GraphicsLayerModifierOperation.ALPHA, alpha.floatId)
            }
            if (cameraDistance.floatId != 8f) {
                layer.setFloatAttribute(
                    GraphicsLayerModifierOperation.CAMERA_DISTANCE,
                    cameraDistance.floatId,
                )
            }
            if (compositingStrategy.value != 0) {
                layer.setIntAttribute(
                    GraphicsLayerModifierOperation.COMPOSITING_STRATEGY,
                    compositingStrategy.value,
                )
            }
            if (renderEffect is RemoteBlurEffect) {
                layer.setFloatAttribute(
                    GraphicsLayerModifierOperation.BLUR_RADIUS_X,
                    renderEffect.radiusX,
                )
                layer.setFloatAttribute(
                    GraphicsLayerModifierOperation.BLUR_RADIUS_Y,
                    renderEffect.radiusY,
                )
                val tileMode =
                    when (renderEffect.edgeTreatment) {
                        RemoteTileMode.Clamp -> GraphicsLayerModifierOperation.TILE_MODE_CLAMP
                        RemoteTileMode.Repeated -> GraphicsLayerModifierOperation.TILE_MODE_REPEATED
                        RemoteTileMode.Mirror -> GraphicsLayerModifierOperation.TILE_MODE_MIRROR
                        RemoteTileMode.Decal -> GraphicsLayerModifierOperation.TILE_MODE_DECAL
                        else -> GraphicsLayerModifierOperation.TILE_MODE_CLAMP
                    }
                layer.setIntAttribute(GraphicsLayerModifierOperation.BLUR_TILE_MODE, tileMode)
            }
            when (shape) {
                RemoteCircleShape -> {
                    layer.setIntAttribute(
                        GraphicsLayerModifierOperation.SHAPE,
                        GraphicsLayerModifierOperation.SHAPE_CIRCLE,
                    )
                }
                RemoteRectangleShape -> {
                    layer.setIntAttribute(
                        GraphicsLayerModifierOperation.SHAPE,
                        GraphicsLayerModifierOperation.SHAPE_RECT,
                    )
                }
                is RemoteRoundedCornerShape -> {
                    val component = remoteComponent()
                    val remoteSize = RemoteSize(component.width, component.height)
                    layer.setIntAttribute(
                        GraphicsLayerModifierOperation.SHAPE,
                        GraphicsLayerModifierOperation.SHAPE_ROUND_RECT,
                    )
                    layer.setFloatAttribute(
                        GraphicsLayerModifierOperation.SHAPE_RADIUS,
                        shape.topStart.toDimension(remoteSize, density, densityBehavior).floatId,
                    )
                }
            }
            return@with layer
        }
}

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@Stable
public fun RemoteModifier.graphicsLayer(
    scaleX: RemoteFloat = 1f.rf,
    scaleY: RemoteFloat = 1f.rf,
    rotationX: RemoteFloat = 0f.rf,
    rotationY: RemoteFloat = 0f.rf,
    rotationZ: RemoteFloat = 0f.rf,
    shadowElevation: RemoteFloat = 0f.rf,
    transformOriginX: RemoteFloat = 0.5f.rf,
    transformOriginY: RemoteFloat = 0.5f.rf,
    translationX: RemoteFloat = 0f.rf,
    translationY: RemoteFloat = 0f.rf,
    alpha: RemoteFloat = 1f.rf,
    shape: RemoteShape = RemoteRectangleShape,
    compositingStrategy: RemoteCompositingStrategy = RemoteCompositingStrategy.Auto,
    cameraDistance: RemoteFloat = 8f.rf, // Default Value for Camera Distance
    renderEffect: RemoteRenderEffect? = null,
): RemoteModifier =
    then(
        GraphicsLayerModifier(
            scaleX = scaleX,
            scaleY = scaleY,
            rotationX = rotationX,
            rotationY = rotationY,
            rotationZ = rotationZ,
            shadowElevation = shadowElevation,
            transformOriginX = transformOriginX,
            transformOriginY = transformOriginY,
            translationX = translationX,
            translationY = translationY,
            shape = shape,
            compositingStrategy = compositingStrategy,
            alpha = alpha,
            cameraDistance = cameraDistance,
            renderEffect = renderEffect,
        )
    )

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public interface RemoteGraphicsLayerScope {
    public var scaleX: RemoteFloat

    public var scaleY: RemoteFloat

    public var rotationX: RemoteFloat

    public var rotationY: RemoteFloat

    public var rotationZ: RemoteFloat

    public var shadowElevation: RemoteFloat

    public var transformOriginX: RemoteFloat

    public var transformOriginY: RemoteFloat

    public var translationX: RemoteFloat

    public var translationY: RemoteFloat

    public var alpha: RemoteFloat

    public var cameraDistance: RemoteFloat

    public var shape: RemoteShape

    public var compositingStrategy: RemoteCompositingStrategy

    public var renderEffect: RemoteRenderEffect?
}

internal class GraphicsLayerScopeImpl : RemoteGraphicsLayerScope {
    override var scaleX: RemoteFloat = 1f.rf
    override var scaleY: RemoteFloat = 1f.rf
    override var rotationX: RemoteFloat = 0f.rf
    override var rotationY: RemoteFloat = 0f.rf
    override var rotationZ: RemoteFloat = 0f.rf
    override var shadowElevation: RemoteFloat = 0f.rf
    override var transformOriginX: RemoteFloat = 0.5f.rf
    override var transformOriginY: RemoteFloat = 0.5f.rf
    override var translationX: RemoteFloat = 0f.rf
    override var translationY: RemoteFloat = 0f.rf
    override var alpha: RemoteFloat = 1f.rf
    override var cameraDistance: RemoteFloat = 8f.rf
    override var shape: RemoteShape = RemoteRectangleShape
    override var compositingStrategy: RemoteCompositingStrategy = RemoteCompositingStrategy.Auto
    override var renderEffect: RemoteRenderEffect? = null
}

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public fun RemoteModifier.graphicsLayer(
    block: RemoteGraphicsLayerScope.() -> Unit
): RemoteModifier {
    val scope = GraphicsLayerScopeImpl().apply(block)
    return graphicsLayer(
        scaleX = scope.scaleX,
        scaleY = scope.scaleY,
        rotationX = scope.rotationX,
        rotationY = scope.rotationY,
        rotationZ = scope.rotationZ,
        shadowElevation = scope.shadowElevation,
        transformOriginX = scope.transformOriginX,
        transformOriginY = scope.transformOriginY,
        translationX = scope.translationX,
        translationY = scope.translationY,
        alpha = scope.alpha,
        shape = scope.shape,
        compositingStrategy = scope.compositingStrategy,
        cameraDistance = scope.cameraDistance,
        renderEffect = scope.renderEffect,
    )
}
