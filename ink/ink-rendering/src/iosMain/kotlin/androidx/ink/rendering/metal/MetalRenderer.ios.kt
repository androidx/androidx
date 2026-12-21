/*
 * Copyright (C) 2026 The Android Open Source Project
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

package androidx.ink.rendering.metal

import androidx.ink.brush.ExperimentalInkAnimationApi
import androidx.ink.brush.ExperimentalInkCrossPlatformRenderingApi
import androidx.ink.brush.TextureImageStore
import androidx.ink.geometry.AffineTransform
import androidx.ink.nativeloader.InkInternalOnlyApi
import androidx.ink.nativeloader.NativePointer
import androidx.ink.nativeloader.cinterop.MetalRendererNative_create
import androidx.ink.nativeloader.cinterop.MetalRendererNative_drawInProgressStroke
import androidx.ink.nativeloader.cinterop.MetalRendererNative_drawStroke
import androidx.ink.nativeloader.cinterop.MetalRendererNative_free
import androidx.ink.nativeloader.throwForNonOkStatusCallback
import androidx.ink.strokes.InProgressStroke
import androidx.ink.strokes.Stroke
import kotlin.experimental.ExperimentalNativeApi
import kotlin.native.ref.WeakReference
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.CFunction
import kotlinx.cinterop.COpaque
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.StableRef
import kotlinx.cinterop.asStableRef
import kotlinx.cinterop.interpretCPointer
import kotlinx.cinterop.objcPtr
import kotlinx.cinterop.staticCFunction
import kotlinx.cinterop.toKString
import platform.Foundation.CFBridgingRetain
import platform.Metal.MTLDeviceProtocol
import platform.Metal.MTLPixelFormat
import platform.Metal.MTLRenderCommandEncoderProtocol

/**
 * Ink renderer for iOS, using Metal.
 *
 * @param device `MTLDevice` to use for rendering.
 * @param colorPixelFormat Format of the color texture being rendered.
 * @param stencilPixelFormat Format of the stencil texture being rendered. If a stencil texture is
 *   not being used, this should be `MTLPixelFormatInvalid`.
 * @param sampleCount The number of samples per pixel for MSAA. If unset or null, shader-based
 *   antialiasing will be used instead.
 * @param textureImageStore An optional callback for retrieving texture images by ID.
 */
@ExperimentalInkCrossPlatformRenderingApi
@OptIn(
    InkInternalOnlyApi::class,
    ExperimentalForeignApi::class,
    ExperimentalInkAnimationApi::class,
    ExperimentalNativeApi::class,
)
public class MetalRenderer(
    device: MTLDeviceProtocol,
    colorPixelFormat: MTLPixelFormat,
    stencilPixelFormat: MTLPixelFormat,
    sampleCount: Int? = null,
    private val textureImageStore: TextureImageStore? = null,
) {

    private val nativePointer: Long by
        createNativePointer(
            device = device,
            colorPixelFormat = colorPixelFormat,
            stencilPixelFormat = stencilPixelFormat,
            sampleCount = sampleCount,
            weakRenderer = if (textureImageStore != null) WeakReference(this) else null,
        )

    private companion object {
        // Defined on the companion object with a WeakReference (not `this`) so the NativePointer
        // cleaner lambda cannot accidentally capture the MetalRenderer instance and prevent GC.
        private fun createNativePointer(
            device: MTLDeviceProtocol,
            colorPixelFormat: MTLPixelFormat,
            stencilPixelFormat: MTLPixelFormat,
            sampleCount: Int?,
            weakRenderer: WeakReference<MetalRenderer>?,
        ): NativePointer {
            // Wrap WeakReference inside StableRef because StableRef pins its referent as a global
            // GC root until dispose(); a strong reference (even to TextureImageStore, which may
            // capture an indirect reference to this renderer) would prevent collection.
            val weakRendererRef = weakRenderer?.let { StableRef.create(it) }
            return NativePointer(
                pointerAlloc = {
                    var ptr = 0L
                    try {
                        ptr =
                            MetalRendererNative_create(
                                interpretCPointer<COpaque>(device.objcPtr()),
                                colorPixelFormat,
                                stencilPixelFormat,
                                sampleCount ?: -1,
                                texture_store_pass_through = weakRendererRef?.asCPointer(),
                                texture_for_id_callback =
                                    if (weakRendererRef != null) textureForIdCallback else null,
                                throw_from_status_callback = throwForNonOkStatusCallback,
                            )
                    } finally {
                        if (ptr == 0L) {
                            weakRendererRef?.dispose()
                        }
                    }
                    ptr
                },
                pointerFree = { ptr ->
                    // Free native first so texture_store_pass_through stays valid for its full
                    // lifetime.
                    MetalRendererNative_free(ptr)
                    weakRendererRef?.dispose()
                },
            )
        }

        @OptIn(ExperimentalForeignApi::class)
        private val textureForIdCallback:
            CPointer<CFunction<(COpaquePointer?, CPointer<ByteVar>?) -> COpaquePointer?>> =
            staticCFunction { passThrough, textureIdPtr ->
                // Transfer a +1 retained reference across the C boundary;
                // KotlinTextureStoreWrapper::textureForID: consumes it via __bridge_transfer.
                passThrough
                    ?.asStableRef<WeakReference<MetalRenderer>>()
                    ?.get()
                    ?.get()
                    ?.textureImageStore
                    ?.let { store ->
                        textureIdPtr
                            ?.toKString()
                            ?.let { textureId -> store[textureId] }
                            ?.let { image -> CFBridgingRetain(image) }
                    }
            }
    }

    /**
     * Draws an in-progress stroke using the given render encoder.
     *
     * @param renderEncoder `MTLRenderCommandEncoder` to draw with.
     * @param inProgressStroke The in-progress stroke to draw.
     * @param textureWidth Width of the texture [renderEncoder] is drawing to, used to compute the
     *   projection transform.
     * @param textureHeight Height of the texture [renderEncoder] is drawing to, used to compute the
     *   projection transform.
     * @param strokeToScreenTransform Affine transform from stroke coordinates to view coordinates.
     */
    public fun draw(
        renderEncoder: MTLRenderCommandEncoderProtocol,
        inProgressStroke: InProgressStroke,
        textureWidth: Double,
        textureHeight: Double,
        strokeToScreenTransform: AffineTransform,
    ) {
        draw(
            renderEncoder,
            inProgressStroke,
            textureWidth,
            textureHeight,
            strokeToScreenTransform,
            animatorClockStateMillis = 0L,
        )
    }

    /**
     * Draws an in-progress stroke using the given render encoder, using the specified
     * [animatorClockStateMillis] value for the stroke's animated textures, if any.
     *
     * @param renderEncoder `MTLRenderCommandEncoder` to draw with.
     * @param inProgressStroke The in-progress stroke to draw.
     * @param textureWidth Width of the texture [renderEncoder] is drawing to, used to compute the
     *   projection transform.
     * @param textureHeight Height of the texture [renderEncoder] is drawing to, used to compute the
     *   projection transform.
     * @param strokeToScreenTransform Affine transform from stroke coordinates to view coordinates.
     * @param animatorClockStateMillis If any of the stroke's [androidx.ink.brush.BrushPaint]
     *   elements has animated textures, the state of the animation clock at the point in time that
     *   is currently being rendered; typically comes from `CADisplayLink` or
     *   `CALayer.convertTime(CACurrentMediaTime(), fromLayer = null)` converted to milliseconds.
     */
    @ExperimentalInkAnimationApi
    public fun draw(
        renderEncoder: MTLRenderCommandEncoderProtocol,
        inProgressStroke: InProgressStroke,
        textureWidth: Double,
        textureHeight: Double,
        strokeToScreenTransform: AffineTransform,
        animatorClockStateMillis: Long,
    ) {
        MetalRendererNative_drawInProgressStroke(
            nativePointer,
            interpretCPointer<COpaque>(renderEncoder.objcPtr()),
            inProgressStroke.nativePointer,
            textureWidth,
            textureHeight,
            strokeToScreenTransform.m00,
            strokeToScreenTransform.m10,
            strokeToScreenTransform.m20,
            strokeToScreenTransform.m01,
            strokeToScreenTransform.m11,
            strokeToScreenTransform.m21,
            animatorClockStateMillis,
        )
    }

    /**
     * Draws a completed stroke using the given render encoder.
     *
     * @param renderEncoder `MTLRenderCommandEncoder` to draw with.
     * @param stroke The stroke to draw.
     * @param textureWidth Width of the texture [renderEncoder] is drawing to, used to compute the
     *   projection transform.
     * @param textureHeight Height of the texture [renderEncoder] is drawing to, used to compute the
     *   projection transform.
     * @param strokeToScreenTransform Affine transform from stroke coordinates to view coordinates.
     */
    public fun draw(
        renderEncoder: MTLRenderCommandEncoderProtocol,
        stroke: Stroke,
        textureWidth: Double,
        textureHeight: Double,
        strokeToScreenTransform: AffineTransform,
    ) {
        draw(
            renderEncoder,
            stroke,
            textureWidth,
            textureHeight,
            strokeToScreenTransform,
            animatorClockStateMillis = 0L,
        )
    }

    /**
     * Draws a completed stroke using the given render encoder, using the specified
     * [animatorClockStateMillis] value for the stroke's animated textures, if any.
     *
     * @param renderEncoder `MTLRenderCommandEncoder` to draw with.
     * @param stroke The stroke to draw.
     * @param textureWidth Width of the texture [renderEncoder] is drawing to, used to compute the
     *   projection transform.
     * @param textureHeight Height of the texture [renderEncoder] is drawing to, used to compute the
     *   projection transform.
     * @param strokeToScreenTransform Affine transform from stroke coordinates to view coordinates.
     * @param animatorClockStateMillis If any of the stroke's [androidx.ink.brush.BrushPaint]
     *   elements has animated textures, the state of the animation clock at the point in time that
     *   is currently being rendered; typically comes from `CADisplayLink` or
     *   `CALayer.convertTime(CACurrentMediaTime(), fromLayer = null)` converted to milliseconds.
     */
    @ExperimentalInkAnimationApi
    public fun draw(
        renderEncoder: MTLRenderCommandEncoderProtocol,
        stroke: Stroke,
        textureWidth: Double,
        textureHeight: Double,
        strokeToScreenTransform: AffineTransform,
        animatorClockStateMillis: Long,
    ) {
        MetalRendererNative_drawStroke(
            nativePointer,
            interpretCPointer<COpaque>(renderEncoder.objcPtr()),
            stroke.nativePointer,
            textureWidth,
            textureHeight,
            strokeToScreenTransform.m00,
            strokeToScreenTransform.m10,
            strokeToScreenTransform.m20,
            strokeToScreenTransform.m01,
            strokeToScreenTransform.m11,
            strokeToScreenTransform.m21,
            animatorClockStateMillis,
        )
    }
}
