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

/**
 * The default camera distance for 3D transforms in [graphicsLayer] (matching
 * `androidx.compose.ui.graphics.DefaultCameraDistance`).
 */
public const val DefaultCameraDistance: Float = 8.0f

/**
 * Applies visual effects such as scaling, rotation, translation, shadow, alpha, or clipping to
 * content using individual parameters (as opposed to the [RemoteGraphicsLayerScope] lambda
 * overload).
 *
 * Supported [shape] implementations are [RemoteRectangleShape],
 * [androidx.compose.remote.creation.compose.shapes.RemoteCircleShape], and
 * [RemoteRoundedCornerShape]; other [RemoteShape] implementations are ignored. For
 * [RemoteRoundedCornerShape], only a uniform corner radius is supported (asymmetric shapes use
 * [RemoteRoundedCornerShape.topStart] for all corners). Content is clipped to [shape] when a
 * non-rectangular shape is supplied.
 *
 * @sample androidx.compose.remote.creation.compose.samples.ModifierGraphicsLayerSample
 * @param scaleX horizontal scale factor. Defaults to `1f.rf`.
 * @param scaleY vertical scale factor. Defaults to `1f.rf`.
 * @param alpha alpha (opacity) of the layer, in the range `0f` (transparent) to `1f` (opaque).
 *   Defaults to `1f.rf`.
 * @param translationX horizontal translation of the layer in pixels. Defaults to `0f.rf`.
 * @param translationY vertical translation of the layer in pixels. Defaults to `0f.rf`.
 * @param shadowElevation shadow elevation of the layer in pixels. Defaults to `0f.rf`.
 * @param rotationX rotation of the layer around the X axis in degrees. Defaults to `0f.rf`.
 * @param rotationY rotation of the layer around the Y axis in degrees. Defaults to `0f.rf`.
 * @param rotationZ rotation of the layer around the Z axis in degrees. Defaults to `0f.rf`.
 * @param cameraDistance camera distance for 3D transforms. Defaults to `DefaultCameraDistance.rf`
 *   ([DefaultCameraDistance]).
 * @param transformOriginX horizontal center of the transform, as a fraction of the layer width
 *   (typically `0f..1f`). Defaults to `0.5f.rf`.
 * @param transformOriginY vertical center of the transform, as a fraction of the layer height
 *   (typically `0f..1f`). Defaults to `0.5f.rf`.
 * @param shape [RemoteShape] of the layer. Defaults to [RemoteRectangleShape].
 * @param renderEffect [RemoteRenderEffect] to apply, or `null` for no render effect. Defaults to
 *   `null`.
 * @param compositingStrategy [RemoteCompositingStrategy] to use for the layer. Defaults to
 *   [RemoteCompositingStrategy.Auto].
 * @return a [RemoteModifier] that applies the graphics layer effects
 */
@Stable
public fun RemoteModifier.graphicsLayer(
    scaleX: RemoteFloat = 1f.rf,
    scaleY: RemoteFloat = 1f.rf,
    alpha: RemoteFloat = 1f.rf,
    translationX: RemoteFloat = 0f.rf,
    translationY: RemoteFloat = 0f.rf,
    shadowElevation: RemoteFloat = 0f.rf,
    rotationX: RemoteFloat = 0f.rf,
    rotationY: RemoteFloat = 0f.rf,
    rotationZ: RemoteFloat = 0f.rf,
    cameraDistance: RemoteFloat = DefaultCameraDistance.rf,
    transformOriginX: RemoteFloat = 0.5f.rf,
    transformOriginY: RemoteFloat = 0.5f.rf,
    shape: RemoteShape = RemoteRectangleShape,
    renderEffect: RemoteRenderEffect? = null,
    compositingStrategy: RemoteCompositingStrategy = RemoteCompositingStrategy.Auto,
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

/** DSL marker for [RemoteGraphicsLayerScope]. */
@DslMarker public annotation class RemoteGraphicsLayerScopeMarker

/** Scope for configuring graphics layer properties in a type-safe builder lambda. */
@RemoteGraphicsLayerScopeMarker
public sealed interface RemoteGraphicsLayerScope {
    /** The horizontal scale factor. Defaults to `1f.rf`. */
    public var scaleX: RemoteFloat

    /** The vertical scale factor. Defaults to `1f.rf`. */
    public var scaleY: RemoteFloat

    /** The rotation of the layer around the X axis, in degrees. Defaults to `0f.rf`. */
    public var rotationX: RemoteFloat

    /** The rotation of the layer around the Y axis, in degrees. Defaults to `0f.rf`. */
    public var rotationY: RemoteFloat

    /** The rotation of the layer around the Z axis, in degrees. Defaults to `0f.rf`. */
    public var rotationZ: RemoteFloat

    /** The shadow elevation of the layer in pixels. Defaults to `0f.rf`. */
    public var shadowElevation: RemoteFloat

    /**
     * The horizontal center of the transform, as a fraction of the layer width (typically
     * `0f..1f`). Defaults to `0.5f.rf`.
     */
    public var transformOriginX: RemoteFloat

    /**
     * The vertical center of the transform, as a fraction of the layer height (typically `0f..1f`).
     * Defaults to `0.5f.rf`.
     */
    public var transformOriginY: RemoteFloat

    /** The horizontal translation of the layer in pixels. Defaults to `0f.rf`. */
    public var translationX: RemoteFloat

    /** The vertical translation of the layer in pixels. Defaults to `0f.rf`. */
    public var translationY: RemoteFloat

    /**
     * The alpha (opacity) of the layer, from `0f` (transparent) to `1f` (opaque). Defaults to
     * `1f.rf`.
     */
    public var alpha: RemoteFloat

    /**
     * The camera distance for 3D transforms. Defaults to `DefaultCameraDistance.rf`
     * ([DefaultCameraDistance]).
     */
    public var cameraDistance: RemoteFloat

    /**
     * The shape of the layer. Used for clipping and outline shadows. Defaults to
     * [RemoteRectangleShape].
     */
    public var shape: RemoteShape

    /**
     * The compositing strategy to use for the layer. Defaults to [RemoteCompositingStrategy.Auto].
     */
    public var compositingStrategy: RemoteCompositingStrategy

    /**
     * The [RemoteRenderEffect] to apply to this layer, or `null` for no render effect. Defaults to
     * `null`.
     */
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
    override var cameraDistance: RemoteFloat = DefaultCameraDistance.rf
    override var shape: RemoteShape = RemoteRectangleShape
    override var compositingStrategy: RemoteCompositingStrategy = RemoteCompositingStrategy.Auto
    override var renderEffect: RemoteRenderEffect? = null
}

/**
 * Applies a graphics layer modifier to the [RemoteModifier] using a type-safe builder lambda.
 *
 * Unlike standard Compose's `Modifier.graphicsLayer { ... }` (which defers block execution to the
 * draw phase to avoid recomposition), this overload evaluates [block] eagerly during modifier
 * construction to capture the remote properties.
 *
 * @sample androidx.compose.remote.creation.compose.samples.ModifierGraphicsLayerSample
 * @param block The lambda block to configure the [RemoteGraphicsLayerScope].
 * @return a [RemoteModifier] that applies the graphics layer configured by [block]
 */
@Stable
public fun RemoteModifier.graphicsLayer(
    block: RemoteGraphicsLayerScope.() -> Unit
): RemoteModifier {
    val scope = GraphicsLayerScopeImpl().apply(block)
    return graphicsLayer(
        scaleX = scope.scaleX,
        scaleY = scope.scaleY,
        alpha = scope.alpha,
        translationX = scope.translationX,
        translationY = scope.translationY,
        shadowElevation = scope.shadowElevation,
        rotationX = scope.rotationX,
        rotationY = scope.rotationY,
        rotationZ = scope.rotationZ,
        cameraDistance = scope.cameraDistance,
        transformOriginX = scope.transformOriginX,
        transformOriginY = scope.transformOriginY,
        shape = scope.shape,
        renderEffect = scope.renderEffect,
        compositingStrategy = scope.compositingStrategy,
    )
}
