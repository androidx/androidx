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

package androidx.camera.viewfinder.core

import androidx.annotation.IntDef
import androidx.annotation.RestrictTo
import androidx.camera.viewfinder.core.TransformationInfo.Companion.CROP_NONE

/**
 * The transformation mode of the source.
 *
 * This indicates how the source has been transformed before reaching the viewfinder.
 */
public object TransformationMode {
    /**
     * Indicates that the transformation (such as rotation and scaling) is deferred to the consumer
     * (e.g., the Viewfinder).
     *
     * The consumer is responsible for applying the transformation matrix associated with the
     * buffers to make the frames appear correctly relative to the display.
     *
     * For example, when receiving buffers directly from a camera source via a
     * [android.graphics.SurfaceTexture], the viewfinder must apply the texture's transform matrix
     * (which typically encodes sensor-to-display rotation).
     *
     * Note: Different [ImplementationMode]s (such as [ImplementationMode.EXTERNAL] vs.
     * [ImplementationMode.EMBEDDED]) may apply this matrix differently due to their underlying
     * implementation.
     */
    public const val DEFERRED: Int = 0

    /**
     * Indicates that the transformation associated with the buffers has already been applied by the
     * producer or an upstream pipeline before reaching the consumer.
     *
     * The consumer should ignore the transformation matrix associated with the buffers (or assume
     * it is identity). Any clockwise rotation that remains to be applied for the frames to appear
     * upright relative to the display is described by [TransformationInfo.sourceRotation], and is
     * applied by the viewfinder. Any mirroring is assumed to have already been baked into the
     * buffers by the upstream pipeline, so [TransformationInfo.isSourceMirroredHorizontally] and
     * [TransformationInfo.isSourceMirroredVertically] are ignored in this mode.
     *
     * For example, if an OpenGL pipeline has already rotated the images to an upright orientation
     * for the current display rotation, [TransformationInfo.sourceRotation] should be `0` and the
     * viewfinder will not apply further rotation. If the display has since rotated, the pipeline
     * can report the remaining rotation through [TransformationInfo.sourceRotation] instead of
     * re-rendering the frames.
     *
     * Note: Non-zero [TransformationInfo.sourceRotation] cannot be applied in
     * [ImplementationMode.EXTERNAL] below API level 29, so `Viewfinder` and `ViewfinderView`
     * default to [ImplementationMode.EMBEDDED] there unless [ImplementationMode.EXTERNAL] is
     * explicitly requested.
     */
    public const val PRE_APPLIED: Int = 1
}

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@IntDef(TransformationMode.DEFERRED, TransformationMode.PRE_APPLIED)
@Retention(AnnotationRetention.SOURCE)
public annotation class TransformationModeValue

/**
 * Transformation information associated with the preview output.
 *
 * This information can be used to transform the Surface of a Viewfinder to be suitable to be
 * displayed.
 */
public class TransformationInfo
@JvmOverloads
constructor(
    /**
     * Clockwise rotation in degrees required for the source to appear upright relative to the
     * display orientation.
     *
     * For [TransformationMode.DEFERRED] sources, this is the source's clockwise rotation relative
     * to the display rotation. For [TransformationMode.PRE_APPLIED] sources, this is the clockwise
     * rotation relative to the display that remains to be applied after the upstream pipeline's own
     * transformation (`0` when the upstream pipeline has already rotated frames to match the
     * display).
     */
    public val sourceRotation: Int = 0,

    /**
     * Indicates whether the source has been mirrored horizontally.
     *
     * This is common if the source comes from a camera that is front-facing.
     *
     * Applies only to [TransformationMode.DEFERRED] sources. For [TransformationMode.PRE_APPLIED]
     * sources, upstream pipelines are responsible for baking any mirroring into the rendered buffer
     * contents and this property is ignored by the viewfinder.
     *
     * It is not common for both [isSourceMirroredHorizontally] and [isSourceMirroredVertically] to
     * be set to `true`. This is equivalent to [sourceRotation] being rotated by an additional 180
     * degrees.
     *
     * @see android.hardware.camera2.params.OutputConfiguration.MIRROR_MODE_AUTO
     * @see android.hardware.camera2.params.OutputConfiguration.MIRROR_MODE_H
     * @see androidx.camera.core.SurfaceRequest.TransformationInfo.isMirroring
     */
    public val isSourceMirroredHorizontally: Boolean = false,

    /**
     * Indicates whether the source has been mirrored vertically.
     *
     * It is not common for a camera source to be mirror vertically, and typically
     * [isSourceMirroredHorizontally] will be the appropriate property.
     *
     * Applies only to [TransformationMode.DEFERRED] sources. For [TransformationMode.PRE_APPLIED]
     * sources, upstream pipelines are responsible for baking any mirroring into the rendered buffer
     * contents and this property is ignored by the viewfinder.
     *
     * It is not common for both [isSourceMirroredHorizontally] and [isSourceMirroredVertically] to
     * be set to `true`. This is equivalent to [sourceRotation] being rotated by an additional 180
     * degrees.
     *
     * @see android.hardware.camera2.params.OutputConfiguration.MIRROR_MODE_V
     */
    public val isSourceMirroredVertically: Boolean = false,

    /**
     * Left offset of the `cropRect` in pixels.
     *
     * The offset is in the coordinates of the original surface, before rotation or mirroring.
     *
     * If not set, this value will default to [CROP_NONE], which is equivalent to an offset of 0.
     */
    public val cropRectLeft: Float = CROP_NONE,

    /**
     * Top offset of the `cropRect` in pixels
     *
     * The offset is in the coordinates of the original surface, before rotation or mirroring.
     *
     * If not set, this value will default to [CROP_NONE], which is equivalent to an offset of 0.
     */
    public val cropRectTop: Float = CROP_NONE,

    /**
     * Right offset of the `cropRect` in pixels
     *
     * The offset is in the coordinates of the original surface, before rotation or mirroring.
     *
     * If not set, this value will default to [CROP_NONE], which is equivalent to an offset of the
     * width of the surface.
     */
    public val cropRectRight: Float = CROP_NONE,

    /**
     * Bottom offset of the `cropRect` in pixels
     *
     * The offset is in the coordinates of the original surface, before rotation or mirroring.
     *
     * If not set, this value will default to [CROP_NONE], which is equivalent to an offset of the
     * height of the surface.
     */
    public val cropRectBottom: Float = CROP_NONE,

    /**
     * The transformation mode of the source.
     *
     * This indicates how the source has been transformed before reaching the viewfinder.
     *
     * If not set, this value will default to [TransformationMode.DEFERRED].
     */
    @get:JvmName("getTransformationMode")
    @TransformationModeValue
    public val transformationMode: Int = TransformationMode.DEFERRED,
) {

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is TransformationInfo) return false

        if (sourceRotation != other.sourceRotation) return false
        if (isSourceMirroredHorizontally != other.isSourceMirroredHorizontally) return false
        if (isSourceMirroredVertically != other.isSourceMirroredVertically) return false
        if (cropRectLeft.compareTo(other.cropRectLeft) != 0) return false
        if (cropRectTop.compareTo(other.cropRectTop) != 0) return false
        if (cropRectRight.compareTo(other.cropRectRight) != 0) return false
        if (cropRectBottom.compareTo(other.cropRectBottom) != 0) return false
        if (transformationMode != other.transformationMode) return false

        return true
    }

    override fun hashCode(): Int {
        var result = sourceRotation
        result = 31 * result + isSourceMirroredHorizontally.hashCode()
        result = 31 * result + isSourceMirroredVertically.hashCode()
        result = 31 * result + cropRectLeft.hashCode()
        result = 31 * result + cropRectTop.hashCode()
        result = 31 * result + cropRectRight.hashCode()
        result = 31 * result + cropRectBottom.hashCode()
        result = 31 * result + transformationMode.hashCode()
        return result
    }

    override fun toString(): String {
        return "TransformationInfo(" +
            "sourceRotation=$sourceRotation, " +
            "isSourceMirroredHorizontally=$isSourceMirroredHorizontally, " +
            "isSourceMirroredVertically=$isSourceMirroredVertically, " +
            "cropRectLeft=$cropRectLeft, " +
            "cropRectTop=$cropRectTop, " +
            "cropRectRight=$cropRectRight, " +
            "cropRectBottom=$cropRectBottom, " +
            "transformationMode=$transformationMode" +
            ")"
    }

    public companion object {
        /**
         * A crop value specifying no crop should be applied.
         *
         * When used as a value for [TransformationInfo.cropRectLeft],
         * [TransformationInfo.cropRectTop], [TransformationInfo.cropRectRight], or
         * [TransformationInfo.cropRectBottom], the crop rect dimension will be equivalent to the
         * resolution of the untransformed surface.
         */
        public const val CROP_NONE: Float = Float.NaN

        /**
         * A [TransformationInfo] with default values.
         *
         * This transformation info instance has no source rotation, no mirroring, and no crop
         * rectangle.
         */
        @JvmField public val DEFAULT: TransformationInfo = TransformationInfo()
    }
}
