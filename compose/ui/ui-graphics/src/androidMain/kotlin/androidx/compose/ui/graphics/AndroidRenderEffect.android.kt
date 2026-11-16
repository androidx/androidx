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

package androidx.compose.ui.graphics

import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Immutable
import androidx.compose.ui.geometry.Offset
import kotlin.math.abs
import kotlin.math.ceil

/** Convert the [android.graphics.RenderEffect] instance into a Compose-compatible [RenderEffect] */
public fun android.graphics.RenderEffect.asComposeRenderEffect(): RenderEffect =
    AndroidRenderEffect(this)

@Immutable
public actual sealed class RenderEffect {

    private var internalRenderEffect: android.graphics.RenderEffect? = null

    /** Obtain a [android.graphics.RenderEffect] from the compose [RenderEffect] */
    @RequiresApi(Build.VERSION_CODES.S)
    public fun asAndroidRenderEffect(): android.graphics.RenderEffect =
        internalRenderEffect ?: createRenderEffect().also { internalRenderEffect = it }

    @RequiresApi(Build.VERSION_CODES.S)
    protected abstract fun createRenderEffect(): android.graphics.RenderEffect

    public actual open fun isSupported(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    /**
     * Extra margin (in pixels) that backdrop capture expands around the layer bounds so a uniform
     * [TileMode.Decal] blur fades out outside the layer instead of exposing unblurred backdrop.
     */
    internal open val backdropCaptureMarginPx: Int
        get() = 0

    /**
     * Returns the [RenderEffect] to apply on the backdrop capture layer. Spatially-varying
     * [TileMode.Decal] blurs cannot expand by a uniform margin and clamp their edges instead.
     */
    internal open fun forBackdropCapture(): RenderEffect = this

    /** True when this effect produces visible filtering and requires backdrop capture. */
    internal open val isBackdropCaptureRequired: Boolean
        get() = true
}

@Immutable
internal class AndroidRenderEffect(val androidRenderEffect: android.graphics.RenderEffect) :
    RenderEffect() {
    override fun createRenderEffect(): android.graphics.RenderEffect = androidRenderEffect
}

@Immutable
public actual class BlurEffect
public actual constructor(
    private val renderEffect: RenderEffect?,
    private val radiusX: Float,
    private val radiusY: Float,
    private val edgeTreatment: TileMode,
) : RenderEffect() {

    override val backdropCaptureMarginPx: Int
        get() {
            val hasBlur = radiusX > 0f || radiusY > 0f
            val innerMargin = renderEffect?.backdropCaptureMarginPx ?: 0
            if (!hasBlur) return innerMargin
            if (edgeTreatment != TileMode.Decal) return 0
            val ownMargin = decalBlurMarginPx(maxOf(radiusX, radiusY))
            return (ownMargin + innerMargin).coerceAtMost(MaxDecalBlurMarginPx.toInt())
        }

    override fun forBackdropCapture(): RenderEffect {
        val inner = renderEffect ?: return this
        val adapted = inner.forBackdropCapture()
        return if (adapted === inner) {
            this
        } else {
            BlurEffect(adapted, radiusX, radiusY, edgeTreatment)
        }
    }

    override val isBackdropCaptureRequired: Boolean
        get() = renderEffect != null || radiusX > 0f || radiusY > 0f

    @RequiresApi(Build.VERSION_CODES.S)
    override fun createRenderEffect(): android.graphics.RenderEffect =
        RenderEffectVerificationHelper.createBlurEffect(
            renderEffect,
            radiusX,
            radiusY,
            edgeTreatment,
        )

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is BlurEffect) return false

        if (radiusX != other.radiusX) return false
        if (radiusY != other.radiusY) return false
        if (edgeTreatment != other.edgeTreatment) return false
        if (renderEffect != other.renderEffect) return false

        return true
    }

    override fun hashCode(): Int {
        var result = renderEffect?.hashCode() ?: 0
        result = 31 * result + radiusX.hashCode()
        result = 31 * result + radiusY.hashCode()
        result = 31 * result + edgeTreatment.hashCode()
        return result
    }

    override fun toString(): String {
        return "BlurEffect(renderEffect=$renderEffect, radiusX=$radiusX, radiusY=$radiusY, " +
            "edgeTreatment=$edgeTreatment)"
    }
}

@Immutable
public actual class OffsetEffect
public actual constructor(private val renderEffect: RenderEffect?, private val offset: Offset) :
    RenderEffect() {

    override val backdropCaptureMarginPx: Int
        get() {
            val innerMargin = renderEffect?.backdropCaptureMarginPx ?: 0
            if (innerMargin <= 0) return 0
            val shift =
                if (offset.x.isFinite() && offset.y.isFinite()) {
                    ceil(maxOf(abs(offset.x), abs(offset.y)))
                        .coerceAtMost(MaxDecalBlurMarginPx)
                        .toInt()
                } else {
                    0
                }
            return (innerMargin + shift).coerceAtMost(MaxDecalBlurMarginPx.toInt())
        }

    override fun forBackdropCapture(): RenderEffect {
        val inner = renderEffect ?: return this
        val adapted = inner.forBackdropCapture()
        return if (adapted === inner) this else OffsetEffect(adapted, offset)
    }

    @RequiresApi(Build.VERSION_CODES.S)
    override fun createRenderEffect(): android.graphics.RenderEffect =
        RenderEffectVerificationHelper.createOffsetEffect(renderEffect, offset)

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is OffsetEffect) return false

        if (renderEffect != other.renderEffect) return false
        if (offset != other.offset) return false

        return true
    }

    override fun hashCode(): Int {
        var result = renderEffect?.hashCode() ?: 0
        result = 31 * result + offset.hashCode()
        return result
    }

    override fun toString(): String {
        return "OffsetEffect(renderEffect=$renderEffect, offset=$offset)"
    }
}

@RequiresApi(Build.VERSION_CODES.S)
private object RenderEffectVerificationHelper {

    fun createBlurEffect(
        inputRenderEffect: RenderEffect?,
        radiusX: Float,
        radiusY: Float,
        edgeTreatment: TileMode,
    ): android.graphics.RenderEffect =
        if (radiusX == 0f && radiusY == 0f) {
            // Workaround for preventing exceptions to be thrown if apps animate blur radii values
            // through 0f. In which case the visual effect should be a no-op.
            // The return value for each of the RenderEffect API is an opaque RenderEffect instance
            // that wraps a native pointer, so return a no-op offset effect instead
            // See b/241546169
            android.graphics.RenderEffect.createOffsetEffect(0f, 0f)
        } else if (inputRenderEffect == null) {
            android.graphics.RenderEffect.createBlurEffect(
                radiusX,
                radiusY,
                edgeTreatment.toAndroidTileMode(),
            )
        } else {
            android.graphics.RenderEffect.createBlurEffect(
                radiusX,
                radiusY,
                inputRenderEffect.asAndroidRenderEffect(),
                edgeTreatment.toAndroidTileMode(),
            )
        }

    fun createOffsetEffect(
        inputRenderEffect: RenderEffect?,
        offset: Offset,
    ): android.graphics.RenderEffect =
        if (inputRenderEffect == null) {
            android.graphics.RenderEffect.createOffsetEffect(offset.x, offset.y)
        } else {
            android.graphics.RenderEffect.createOffsetEffect(
                offset.x,
                offset.y,
                inputRenderEffect.asAndroidRenderEffect(),
            )
        }
}

/** 3-sigma fade-out reach of a uniform [TileMode.Decal] blur (`sigma = 0.57735 * r + 0.5`). */
internal fun decalBlurMarginPx(radiusPx: Float): Int {
    if (radiusPx.isNaN() || radiusPx <= 0f) return 0
    return ceil(3f * (0.57735f * radiusPx + 0.5f)).coerceAtMost(MaxDecalBlurMarginPx).toInt()
}

private const val MaxDecalBlurMarginPx = 2048f
