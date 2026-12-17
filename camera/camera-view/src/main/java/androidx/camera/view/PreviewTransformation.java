/*
 * Copyright 2020 The Android Open Source Project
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

package androidx.camera.view;

import static android.graphics.Paint.ANTI_ALIAS_FLAG;
import static android.graphics.Paint.DITHER_FLAG;
import static android.graphics.Paint.FILTER_BITMAP_FLAG;

import static androidx.camera.core.impl.ImageOutputConfig.ROTATION_NOT_SPECIFIED;
import static androidx.camera.core.impl.utils.CameraOrientationUtil.surfaceRotationToDegrees;
import static androidx.camera.core.impl.utils.TransformUtils.getRectToRect;
import static androidx.camera.core.impl.utils.TransformUtils.getRotationDegrees;
import static androidx.camera.core.impl.utils.TransformUtils.is90or270;
import static androidx.camera.core.impl.utils.TransformUtils.isAspectRatioMatchingWithRoundingError;
import static androidx.camera.core.impl.utils.TransformUtils.isMirrored;
import static androidx.camera.core.impl.utils.TransformUtils.within360;
import static androidx.camera.view.PreviewView.ScaleType.FILL_CENTER;
import static androidx.camera.view.PreviewView.ScaleType.FIT_CENTER;
import static androidx.camera.view.PreviewView.ScaleType.FIT_END;
import static androidx.camera.view.PreviewView.ScaleType.FIT_START;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.Build;
import android.util.LayoutDirection;
import android.util.Size;
import android.view.Display;
import android.view.Surface;
import android.view.SurfaceView;
import android.view.TextureView;
import android.view.View;

import androidx.annotation.RequiresApi;
import androidx.annotation.VisibleForTesting;
import androidx.camera.core.CameraInfo;
import androidx.camera.core.Logger;
import androidx.camera.core.SurfaceRequest;
import androidx.camera.core.ViewPort;
import androidx.camera.core.impl.CameraInfoInternal;
import androidx.core.util.Preconditions;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

/**
 * Handles {@link PreviewView} transformation.
 *
 * <p> This class transforms the camera output and display it in a {@link PreviewView}. The goal is
 * to transform it in a way so that the entire area of
 * {@link SurfaceRequest.TransformationInfo#getCropRect()} is 1) visible to end users, and 2)
 * displayed as large as possible.
 *
 * <p> The inputs for the calculation are 1) the dimension of the Surface, 2) the crop rect, 3) the
 * dimension of the PreviewView and 4) rotation degrees:
 *
 * <pre>
 * Source: +-----Surface-----+     Destination:  +-----PreviewView----+
 *         |                 |                   |                    |
 *         |  +-crop rect-+  |                   |                    |
 *         |  |           |  |                   +--------------------+
 *         |  |           |  |
 *         |  |    -->    |  |        Rotation:        <-----+
 *         |  |           |  |                           270°|
 *         |  |           |  |                               |
 *         |  +-----------+  |
 *         +-----------------+
 *
 * By mapping the Surface crop rect to match the PreviewView, we have:
 *
 *  +------transformed Surface-------+
 *  |                                |
 *  |     +----PreviewView-----+     |
 *  |     |          ^         |     |
 *  |     |          |         |     |
 *  |     +--------------------+     |
 *  |                                |
 *  +--------------------------------+
 * </pre>
 *
 * <p> The transformed Surface is how the PreviewView's inner view should behave, to make the
 * crop rect matches the PreviewView.
 */
final class PreviewTransformation {

    private static final String TAG = "PreviewTransform";

    private static final PreviewView.ScaleType DEFAULT_SCALE_TYPE = FILL_CENTER;

    // SurfaceRequest.getResolution().
    private Size mResolution;
    // This represents the area of the Surface that should be visible to end users. The area is
    // defined by the Viewport class.
    private Rect mSurfaceCropRect;
    // TransformationInfo.getRotationDegrees().
    private int mPreviewRotationDegrees;
    // TransformationInfo.getSensorToBufferTransform().
    private Matrix mSensorToBufferTransform;
    // TransformationInfo.getTargetRotation.
    private int mTargetRotation;
    // Whether the rotation follows the front camera convention, i.e. the image rotation is
    // (sensor orientation + display rotation). This is true for any lens facing other than
    // LENS_FACING_BACK (including external cameras), matching how CameraX core calculates
    // rotation degrees for ImageCapture/VideoCapture. It doesn't imply the physical facing of
    // the camera or whether the stream is mirrored.
    private boolean mUseFrontCameraRotation;
    // TransformationInfo.isMirroring(). Whether the preview stream is mirrored.
    private boolean mIsMirrored;
    // Whether the Surface contains camera transform.
    private boolean mHasCameraTransform;
    // Whether mTargetRotation was overridden with the display rotation.
    private boolean mIsDisplayRotationOverridden;

    private PreviewView.ScaleType mScaleType = DEFAULT_SCALE_TYPE;

    PreviewTransformation() {
    }

    /**
     * Sets the inputs.
     *
     * <p> All the values originally come from a {@link SurfaceRequest}.
     *
     * @param useFrontCameraRotation whether the rotation follows the front camera convention.
     *                               It should be true for any lens facing other than
     *                               {@code LENS_FACING_BACK}.
     */
    void setTransformationInfo(SurfaceRequest.@NonNull TransformationInfo transformationInfo,
            Size resolution, boolean useFrontCameraRotation) {
        Logger.d(TAG, "Transformation info set: " + transformationInfo + " " + resolution + " "
                + useFrontCameraRotation);
        mSurfaceCropRect = transformationInfo.getCropRect();
        mPreviewRotationDegrees = transformationInfo.getRotationDegrees();
        mTargetRotation = transformationInfo.getTargetRotation();
        mResolution = resolution;
        mUseFrontCameraRotation = useFrontCameraRotation;
        mIsMirrored = transformationInfo.isMirroring();
        mHasCameraTransform = transformationInfo.hasCameraTransform();
        mSensorToBufferTransform = transformationInfo.getSensorToBufferTransform();
        mIsDisplayRotationOverridden = false;
    }

    /**
     * Overrides the rotation with the display rotation, when Preview does not have a target
     * rotation set or the target rotation cannot be applied.
     *
     * <p>For a stream with the camera transform, the rotation is derived from the sensor
     * orientation. For a stream without the camera transform (e.g. from a {@code CameraEffect} or
     * stream sharing), it is derived from the rotation already applied to the buffer, so that the
     * preview follows the display rotation without waiting for
     * {@code Preview#setTargetRotation(int)}.
     */
    void overrideWithDisplayRotation(@NonNull CameraInfoInternal cameraInfo, int displayRotation) {
        if (mHasCameraTransform) {
            mPreviewRotationDegrees = cameraInfo.getSensorRotationDegrees(displayRotation);
        } else {
            if (mSensorToBufferTransform == null) {
                return;
            }
            mPreviewRotationDegrees = getRemainingRotationDegrees(mSensorToBufferTransform,
                    cameraInfo, displayRotation);
        }
        mTargetRotation = displayRotation;
        mIsDisplayRotationOverridden = true;
    }

    /**
     * Returns the remaining rotation of a stream without the camera transform for the given
     * display rotation.
     *
     * <p>When CameraX copies a stream (e.g. for a {@code CameraEffect} or stream sharing),
     * {@code sensorToBufferTransform} records the rotation and mirroring already applied to the
     * buffer relative to the camera sensor. Subtracting that rotation from the sensor rotation
     * for {@code displayRotation} (negated when the buffer is mirrored) gives the rotation that
     * remains to orient the buffer upright on the display, regardless of the target rotation the
     * stream was produced with.
     */
    @VisibleForTesting
    static int getRemainingRotationDegrees(@NonNull Matrix sensorToBufferTransform,
            @NonNull CameraInfoInternal cameraInfo, int displayRotation) {
        boolean isBufferMirrored = isMirrored(sensorToBufferTransform);
        Matrix unmirrored = sensorToBufferTransform;
        if (isBufferMirrored) {
            unmirrored = new Matrix(sensorToBufferTransform);
            unmirrored.postScale(-1f, 1f);
        }
        int appliedRotation = getRotationDegrees(unmirrored);
        int sensorRotation = getSensorCameraInfo(cameraInfo).getSensorRotationDegrees(
                displayRotation);
        int remaining = sensorRotation - appliedRotation;
        return within360(isBufferMirrored ? -remaining : remaining);
    }

    /**
     * Returns the {@link CameraInfo} of the camera whose sensor {@code sensorToBufferTransform}
     * is relative to.
     *
     * <p>The {@link CameraInfoInternal} of a {@link SurfaceRequest} may wrap the camera, e.g. a
     * virtual camera for stream sharing that reports the sensor rotation minus the rotation it
     * has already applied. Unwrap it to the implementation camera, or to its physical camera if
     * one is selected.
     */
    @VisibleForTesting
    static @NonNull CameraInfo getSensorCameraInfo(@NonNull CameraInfoInternal cameraInfo) {
        CameraInfoInternal implementation = cameraInfo.getImplementation();
        String physicalCameraId = cameraInfo.getCameraSelector().getPhysicalCameraId();
        if (physicalCameraId != null) {
            for (CameraInfo physicalCameraInfo : implementation.getPhysicalCameraInfos()) {
                if (physicalCameraId.equals(
                        physicalCameraInfo.getCameraSelector().getPhysicalCameraId())) {
                    return physicalCameraInfo;
                }
            }
        }
        return implementation;
    }

    /**
     * Creates a matrix that makes {@link TextureView}'s rotation matches the
     * {@link #mTargetRotation}.
     *
     * <p> The value should be applied by calling {@link TextureView#setTransform(Matrix)}. Usually
     * {@link #mTargetRotation} is the display rotation. In that case, this
     * matrix will just make a {@link TextureView} works like a {@link SurfaceView}. If not, then
     * it will further correct it to the desired rotation.
     *
     * <p> This method is also needed in {@link #createTransformedBitmap} to correct the screenshot.
     */
    @VisibleForTesting
    Matrix getTextureViewCorrectionMatrix() {
        Preconditions.checkState(isTransformationInfoReady());
        RectF surfaceRect = new RectF(0, 0, mResolution.getWidth(), mResolution.getHeight());
        int rotationDegrees = getRemainingRotationDegrees();
        return getRectToRect(surfaceRect, surfaceRect, rotationDegrees);
    }


    /**
     * Gets the remaining rotation degrees after the preview is transformed by Android Views.
     *
     * <p>Both {@link TextureView} or {@link SurfaceView} uses the camera transform encoded in
     * the {@link Surface} to correct the output. The remaining rotation degrees depends on
     * whether the camera transform is present.
     */
    private int getRemainingRotationDegrees() {
        if (!mHasCameraTransform) {
            // If the Surface is not connected to the camera, then the SurfaceView/TextureView will
            // not apply any transformation. In that case, we need to apply the rotation
            // calculated by CameraX.
            return mPreviewRotationDegrees;
        } else {
            // If the Surface is connected to the camera, then the SurfaceView/TextureView
            // will be the one to apply the camera orientation. In that case, only the Surface
            // rotation needs to be applied by PreviewView.
            int degrees = surfaceRotationToDegrees(mTargetRotation);
            // The camera transform rotates the buffer to the device natural orientation and then
            // flips it horizontally if the stream is mirrored. The remaining rotation is
            // +degrees for the front camera convention and -degrees otherwise. Mirroring
            // reverses the direction, which makes a 180-degree difference when the target
            // rotation is 90 or 270 degrees.
            return mUseFrontCameraRotation == mIsMirrored ? -degrees : degrees;
        }
    }

    /**
     * Gets the rotation degrees that a {@link SurfaceView} needs to apply to its content.
     *
     * <p>A {@link SurfaceView} applies the camera transform encoded in the {@link Surface}, but
     * not the remaining rotation of a {@link Surface} without the camera transform. Returns 0 if
     * the transformation info is not ready.
     */
    int getSurfaceViewContentRotationDegrees() {
        if (!isTransformationInfoReady() || mHasCameraTransform) {
            return 0;
        }
        return getRemainingRotationDegrees();
    }

    /**
     * Calculates the transformation and applies it to the inner view of {@link PreviewView}.
     *
     * <p> The inner view could be {@link SurfaceView} or a {@link TextureView}.
     * {@link TextureView} needs a preliminary correction since it doesn't handle the
     * display rotation.
     */
    void transformView(Size previewViewSize, int layoutDirection, @NonNull View preview) {
        if (previewViewSize.getHeight() == 0 || previewViewSize.getWidth() == 0) {
            Logger.w(TAG, "Transform not applied due to PreviewView size: " + previewViewSize);
            return;
        }
        if (!isTransformationInfoReady()) {
            return;
        }

        if (preview instanceof TextureView) {
            // For TextureView, correct the orientation to match the target rotation.
            TextureView textureView = (TextureView) preview;
            Matrix correction = getTextureViewCorrectionMatrix();
            if (!correction.equals(textureView.getTransform(null))) {
                textureView.setTransform(correction);
                // TextureView only applies a new transform when it redraws, so redraw it together
                // with the View transformation below instead of waiting for the next frame.
                textureView.invalidate();
            }
        } else {
            // Logs an error if non-display rotation is used with SurfaceView. The remaining
            // rotation of a Surface without the camera transform is applied by
            // SurfaceViewImplementation.
            Display display = preview.getDisplay();
            boolean mismatchedDisplayRotation = mHasCameraTransform
                    && !mIsDisplayRotationOverridden && display != null
                    && display.getRotation() != mTargetRotation;
            if (mismatchedDisplayRotation) {
                Logger.e(TAG, "Custom rotation not supported with SurfaceView/PERFORMANCE mode.");
            }
        }

        RectF surfaceRectInPreviewView = getTransformedSurfaceRect(previewViewSize,
                layoutDirection);
        preview.setPivotX(0);
        preview.setPivotY(0);
        preview.setScaleX(surfaceRectInPreviewView.width() / mResolution.getWidth());
        preview.setScaleY(surfaceRectInPreviewView.height() / mResolution.getHeight());
        preview.setTranslationX(surfaceRectInPreviewView.left - preview.getLeft());
        preview.setTranslationY(surfaceRectInPreviewView.top - preview.getTop());
    }

    /**
     * Sets the {@link PreviewView.ScaleType}.
     */
    void setScaleType(PreviewView.ScaleType scaleType) {
        mScaleType = scaleType;
    }

    /**
     * Gets the {@link PreviewView.ScaleType}.
     */
    PreviewView.ScaleType getScaleType() {
        return mScaleType;
    }

    /**
     * Gets the transformed {@link Surface} rect in PreviewView coordinates.
     *
     * <p> Returns desired rect of the inner view that once applied, the only part visible to
     * end users is the crop rect.
     */
    private RectF getTransformedSurfaceRect(Size previewViewSize, int layoutDirection) {
        Preconditions.checkState(isTransformationInfoReady());
        Matrix surfaceToPreviewView =
                getSurfaceToPreviewViewMatrix(previewViewSize, layoutDirection);
        RectF rect = new RectF(0, 0, mResolution.getWidth(), mResolution.getHeight());
        surfaceToPreviewView.mapRect(rect);
        return rect;
    }

    /**
     * Gets the camera sensor to {@link PreviewView} transform.
     *
     * <p>Returns null when it's not ready.
     */
    @Nullable Matrix getSensorToViewTransform(@NonNull Size previewViewSize, int layoutDirection) {
        if (!isTransformationInfoReady()) {
            return null;
        }
        // The matrix is calculated as the sensor -> buffer transform concatenated with the
        // buffer -> view transform.
        Matrix matrix = new Matrix(mSensorToBufferTransform);
        matrix.postConcat(getSurfaceToPreviewViewMatrix(previewViewSize, layoutDirection));
        return matrix;
    }

    /**
     * Calculates the transformation from {@link Surface} coordinates to {@link PreviewView}
     * coordinates.
     *
     * <p> The calculation is based on making the crop rect to fill or fit the {@link PreviewView}.
     */
    Matrix getSurfaceToPreviewViewMatrix(Size previewViewSize, int layoutDirection) {
        Preconditions.checkState(isTransformationInfoReady());

        // Get the target of the mapping, the coordinates of the crop rect in PreviewView.
        RectF previewViewCropRect;
        if (isViewportAspectRatioMatchPreviewView(previewViewSize)) {
            // If crop rect has the same aspect ratio as PreviewView, scale the crop rect to fill
            // the entire PreviewView. This happens if the scale type is FILL_* AND a
            // PreviewView-based viewport is used.
            previewViewCropRect = new RectF(0, 0, previewViewSize.getWidth(),
                    previewViewSize.getHeight());
        } else {
            // If the aspect ratios don't match, it could be 1) scale type is FIT_*, 2) the
            // Viewport is not based on the PreviewView or 3) both.
            previewViewCropRect = getPreviewViewViewportRectForMismatchedAspectRatios(
                    previewViewSize, layoutDirection);
        }
        Matrix matrix = getRectToRect(new RectF(mSurfaceCropRect), previewViewCropRect,
                mPreviewRotationDegrees);
        if (mIsMirrored && mHasCameraTransform) {
            // SurfaceView/TextureView automatically mirrors the Surface when mirroring is active,
            // which needs to be compensated by mirroring the Surface around the upright direction
            // of the output image. This is only necessary if the stream has camera transform.
            // Otherwise, an internal GL processor would have mirrored it already.
            if (is90or270(mPreviewRotationDegrees)) {
                // If the rotation is 90/270, the Surface should be flipped vertically.
                //   +---+     90 +---+  270 +---+
                //   | ^ | -->    | < |      | > |
                //   +---+        +---+      +---+
                matrix.preScale(1F, -1F, mSurfaceCropRect.centerX(), mSurfaceCropRect.centerY());
            } else {
                // If the rotation is 0/180, the Surface should be flipped horizontally.
                //   +---+      0 +---+  180 +---+
                //   | ^ | -->    | ^ |      | v |
                //   +---+        +---+      +---+
                matrix.preScale(-1F, 1F, mSurfaceCropRect.centerX(), mSurfaceCropRect.centerY());
            }
        }
        return matrix;
    }

    /**
     * Gets the viewport rect in {@link PreviewView} coordinates for the case where viewport's
     * aspect ratio doesn't match {@link PreviewView}'s aspect ratio.
     *
     * <p> When aspect ratios don't match, additional calculation is needed to figure out how to
     * fit crop rect into the{@link PreviewView}.
     */
    RectF getPreviewViewViewportRectForMismatchedAspectRatios(Size previewViewSize,
            int layoutDirection) {
        RectF previewViewRect = new RectF(0, 0, previewViewSize.getWidth(),
                previewViewSize.getHeight());
        Size rotatedViewportSize = getRotatedViewportSize();
        RectF rotatedViewportRect = new RectF(0, 0, rotatedViewportSize.getWidth(),
                rotatedViewportSize.getHeight());
        Matrix matrix = new Matrix();
        setMatrixRectToRect(matrix, rotatedViewportRect, previewViewRect, mScaleType);
        matrix.mapRect(rotatedViewportRect);
        if (layoutDirection == LayoutDirection.RTL) {
            return flipHorizontally(rotatedViewportRect, (float) previewViewSize.getWidth() / 2);
        }
        return rotatedViewportRect;
    }

    /**
     * Set the matrix that maps the source rectangle to the destination rectangle.
     *
     * <p> This static method is an extension of {@link Matrix#setRectToRect} with an additional
     * support for FILL_* types.
     */
    private static void setMatrixRectToRect(Matrix matrix, RectF source, RectF destination,
            PreviewView.ScaleType scaleType) {
        Matrix.ScaleToFit matrixScaleType;
        switch (scaleType) {
            case FIT_CENTER:
                // Fallthrough.
            case FILL_CENTER:
                matrixScaleType = Matrix.ScaleToFit.CENTER;
                break;
            case FIT_END:
                // Fallthrough.
            case FILL_END:
                matrixScaleType = Matrix.ScaleToFit.END;
                break;
            case FIT_START:
                // Fallthrough.
            case FILL_START:
                matrixScaleType = Matrix.ScaleToFit.START;
                break;
            default:
                Logger.e(TAG, "Unexpected crop rect: " + scaleType);
                matrixScaleType = Matrix.ScaleToFit.FILL;
        }
        boolean isFitTypes =
                scaleType == FIT_CENTER || scaleType == FIT_START || scaleType == FIT_END;
        if (isFitTypes) {
            matrix.setRectToRect(source, destination, matrixScaleType);
        } else {
            // android.graphics.Matrix doesn't support fill scale types. The workaround is
            // mapping inversely from destination to source, then invert the matrix.
            matrix.setRectToRect(destination, source, matrixScaleType);
            matrix.invert(matrix);
        }
    }

    /**
     * Flips the given rect along a vertical line for RTL layout direction.
     */
    private static RectF flipHorizontally(RectF original, float flipLineX) {
        return new RectF(
                flipLineX + flipLineX - original.right,
                original.top,
                flipLineX + flipLineX - original.left,
                original.bottom);
    }

    /**
     * Returns viewport size with target rotation applied.
     */
    private Size getRotatedViewportSize() {
        if (is90or270(mPreviewRotationDegrees)) {
            return new Size(mSurfaceCropRect.height(), mSurfaceCropRect.width());
        }
        return new Size(mSurfaceCropRect.width(), mSurfaceCropRect.height());
    }

    /**
     * Checks if the viewport's aspect ratio matches that of the {@link PreviewView}.
     *
     * <p> The mismatch could happen if the {@link ViewPort} is not based on the
     * {@link PreviewView}, or the {@link PreviewView#getScaleType()} is FIT_*. In this case, we
     * need to calculate how the crop rect should be fitted.
     */
    @VisibleForTesting
    boolean isViewportAspectRatioMatchPreviewView(Size previewViewSize) {
        // Using viewport rect to check if the viewport is based on the PreviewView.
        Size rotatedViewportSize = getRotatedViewportSize();
        return isAspectRatioMatchingWithRoundingError(
                previewViewSize, /* isAccurate1= */ true,
                rotatedViewportSize,  /* isAccurate2= */ false);
    }

    /**
     * Return the crop rect of the preview surface.
     */
    @Nullable Rect getSurfaceCropRect() {
        return mSurfaceCropRect;
    }

    /**
     * Creates a transformed screenshot of {@link PreviewView}.
     *
     * <p> Creates the transformed {@link Bitmap} by applying the same transformation applied to
     * the inner view. T
     *
     * @param original a snapshot of the untransformed inner view.
     */
    Bitmap createTransformedBitmap(@NonNull Bitmap original, Size previewViewSize,
            int layoutDirection) {
        if (!isTransformationInfoReady()) {
            return original;
        }
        Matrix textureViewCorrection = getTextureViewCorrectionMatrix();
        RectF surfaceRectInPreviewView = getTransformedSurfaceRect(previewViewSize,
                layoutDirection);

        Bitmap transformed = createBitmapWithSameColorSpace(
                previewViewSize.getWidth(), previewViewSize.getHeight(), original);
        Canvas canvas = new Canvas(transformed);

        Matrix canvasTransform = new Matrix();
        canvasTransform.postConcat(textureViewCorrection);
        canvasTransform.postScale(surfaceRectInPreviewView.width() / mResolution.getWidth(),
                surfaceRectInPreviewView.height() / mResolution.getHeight());
        canvasTransform.postTranslate(surfaceRectInPreviewView.left, surfaceRectInPreviewView.top);

        canvas.drawBitmap(original, canvasTransform,
                new Paint(ANTI_ALIAS_FLAG | FILTER_BITMAP_FLAG | DITHER_FLAG));
        return transformed;
    }

    private static @NonNull Bitmap createBitmapWithSameColorSpace(
            int width, int height, @NonNull Bitmap original) {
        Bitmap.Config config = original.getConfig() != null
                ? original.getConfig() : Bitmap.Config.ARGB_8888;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Bitmap tagged = Api26Impl.createBitmapWithColorSpace(width, height, config, original);
            if (tagged != null) {
                return tagged;
            }
        }
        return Bitmap.createBitmap(width, height, config);
    }

    /**
     * Calculates the mapping from a UI touch point (0, 0) - (width, height) to normalized
     * space (-1, -1) - (1, 1).
     *
     * <p> This is used by {@link PreviewViewMeteringPointFactory}.
     *
     * @return null if transformation info is not set.
     */
    @Nullable Matrix getPreviewViewToNormalizedSensorMatrix(
            Size previewViewSize, int layoutDirection, Rect sensorRect) {
        if (!isTransformationInfoReady()) {
            return null;
        }
        Matrix matrix = new Matrix();

        // Map PreviewView coordinates to Surface coordinates.
        getSensorToViewTransform(previewViewSize, layoutDirection).invert(matrix);

        // Map Surface coordinates to normalized coordinates (-1, -1) - (1, 1).
        Matrix normalization = new Matrix();
        normalization.setRectToRect(
                new RectF(0, 0, sensorRect.width(), sensorRect.height()),
                new RectF(0, 0, 1, 1), Matrix.ScaleToFit.FILL);
        matrix.postConcat(normalization);

        return matrix;
    }

    private boolean isTransformationInfoReady() {
        // Ignore target rotation if Surface doesn't have camera transform.
        boolean isTargetRotationSpecified =
                !mHasCameraTransform || (mTargetRotation != ROTATION_NOT_SPECIFIED);
        return mSurfaceCropRect != null && mResolution != null
                && isTargetRotationSpecified;
    }

    @RequiresApi(26)
    private static final class Api26Impl {
        private Api26Impl() {
        }

        static @Nullable Bitmap createBitmapWithColorSpace(
                int width, int height, Bitmap.@NonNull Config config, @NonNull Bitmap original) {
            android.graphics.ColorSpace colorSpace = original.getColorSpace();
            if (colorSpace instanceof android.graphics.ColorSpace.Rgb
                    && ((android.graphics.ColorSpace.Rgb) colorSpace).getTransferParameters()
                            != null) {
                try {
                    return Bitmap.createBitmap(
                            width, height, config, /* hasAlpha= */ true, colorSpace);
                } catch (IllegalArgumentException ignored) {
                    // Fall back to default sRGB Bitmap if config cannot accept this color space.
                }
            }
            return null;
        }
    }
}
