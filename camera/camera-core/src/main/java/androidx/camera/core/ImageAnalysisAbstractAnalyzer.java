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

package androidx.camera.core;

import static androidx.camera.core.ImageAnalysis.OUTPUT_IMAGE_FORMAT_NV21;
import static androidx.camera.core.ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888;
import static androidx.camera.core.ImageProcessingUtil.applyPixelShiftForYUV;
import static androidx.camera.core.ImageProcessingUtil.convertYUVToRGB;
import static androidx.camera.core.ImageProcessingUtil.rotateYUV;
import static androidx.camera.core.ImageProcessingUtil.rotateYUVAndConvertToNV21;
import static androidx.camera.core.impl.utils.TransformUtils.NORMALIZED_RECT;
import static androidx.camera.core.impl.utils.TransformUtils.getNormalizedToBuffer;

import android.graphics.Matrix;
import android.graphics.Rect;
import android.graphics.RectF;
import android.media.ImageWriter;

import androidx.annotation.GuardedBy;
import androidx.annotation.IntRange;
import androidx.annotation.VisibleForTesting;
import androidx.camera.core.impl.ImageReaderProxy;
import androidx.camera.core.impl.utils.executor.CameraXExecutors;
import androidx.camera.core.impl.utils.futures.FutureCallback;
import androidx.camera.core.impl.utils.futures.Futures;
import androidx.camera.core.internal.compat.ImageWriterCompat;
import androidx.concurrent.futures.CallbackToFutureAdapter;
import androidx.core.os.OperationCanceledException;

import com.google.common.util.concurrent.ListenableFuture;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.nio.ByteBuffer;
import java.util.concurrent.Executor;

/**
 * Abstract Analyzer that wraps around {@link ImageAnalysis.Analyzer} and implements
 * {@link ImageReaderProxy.OnImageAvailableListener}.
 *
 * This is an extension of {@link ImageAnalysis}. It has the same lifecycle and share part of the
 * states.
 */
abstract class ImageAnalysisAbstractAnalyzer implements ImageReaderProxy.OnImageAvailableListener {

    private static final String TAG = "ImageAnalysisAnalyzer";

    // Member variables from ImageAnalysis.
    @GuardedBy("mAnalyzerLock")
    private ImageAnalysis.Analyzer mSubscribedAnalyzer;

    // Relative rotation degree provided to user in image info based on sensor to buffer rotation
    // degrees and target rotation degrees.
    @IntRange(from = 0, to = 359)
    private volatile int mRelativeRotation;

    // Cache buffer rotation degree for previous frame to decide whether new image reader proxy
    // needs to be created.
    @IntRange(from = 0, to = 359)
    private volatile int mPrevBufferRotationDegrees;

    @ImageAnalysis.OutputImageFormat
    private volatile int mOutputImageFormat = ImageAnalysis.OUTPUT_IMAGE_FORMAT_YUV_420_888;
    private volatile boolean mOutputImageRotationEnabled;
    private volatile boolean mOnePixelShiftEnabled;

    @GuardedBy("mAnalyzerLock")
    private Executor mUserExecutor;

    @GuardedBy("mAnalyzerLock")
    private @Nullable SafeCloseImageReaderProxy mProcessedImageReaderProxy;

    @GuardedBy("mAnalyzerLock")
    private @Nullable ImageWriter mProcessedImageWriter;

    @GuardedBy("mAnalyzerLock")
    private Rect mOriginalViewPortCropRect = new Rect();

    @GuardedBy("mAnalyzerLock")
    private Rect mUpdatedViewPortCropRect = new Rect();

    @GuardedBy("mAnalyzerLock")
    private Matrix mOriginalSensorToBufferTransformMatrix = new Matrix();

    @GuardedBy("mAnalyzerLock")
    private Matrix mUpdatedSensorToBufferTransformMatrix = new Matrix();

    @GuardedBy("mAnalyzerLock")
    @VisibleForTesting @Nullable ByteBuffer mRGBConvertedBuffer;

    @GuardedBy("mAnalyzerLock")
    @VisibleForTesting @Nullable ByteBuffer mYRotatedBuffer;

    @GuardedBy("mAnalyzerLock")
    @VisibleForTesting @Nullable ByteBuffer mURotatedBuffer;

    @GuardedBy("mAnalyzerLock")
    @VisibleForTesting @Nullable ByteBuffer mVRotatedBuffer;

    @GuardedBy("mAnalyzerLock")
    @VisibleForTesting @Nullable ByteBuffer mNV21YDelegatedBuffer;

    @GuardedBy("mAnalyzerLock")
    @VisibleForTesting @Nullable ByteBuffer mNV21UVDelegatedBuffer;

    // Lock that synchronizes the access to mSubscribedAnalyzer/mUserExecutor to prevent mismatch.
    private final Object mAnalyzerLock = new Object();

    // Flag that reflects the attaching state of the holding ImageAnalysis object.
    protected volatile boolean mIsAttached = true;

    private volatile @NonNull ColorSpace mColorSpace = ColorSpace.UNSPECIFIED;

    void setColorSpace(@NonNull ColorSpace colorSpace) {
        mColorSpace = colorSpace;
    }

    @Override
    public void onImageAvailable(@NonNull ImageReaderProxy imageReaderProxy) {
        try {
            ImageProxy imageProxy = acquireImage(imageReaderProxy);
            if (imageProxy != null) {
                onValidImageAvailable(imageProxy);
            }
        } catch (IllegalStateException e) {
            // This happens if image is not closed in STRATEGY_BLOCK_PRODUCER mode. Catch the
            // exception and fail with an error log.
            // TODO(b/175851631): it may also happen when STRATEGY_KEEP_ONLY_LATEST not closing
            //  the cached image properly. We are unclear why it happens but catching the
            //  exception should improve the situation by not crashing.
            Logger.e(TAG, "Failed to acquire image.", e);
        }
    }

    /**
     * Implemented by children to acquireImage via {@link ImageReaderProxy#acquireLatestImage()} or
     * {@link ImageReaderProxy#acquireNextImage()}.
     */
    abstract @Nullable ImageProxy acquireImage(@NonNull ImageReaderProxy imageReaderProxy);

    /**
     * Called when a new valid {@link ImageProxy} becomes available via
     * {@link ImageReaderProxy.OnImageAvailableListener}.
     */
    abstract void onValidImageAvailable(@NonNull ImageProxy imageProxy);

    /**
     * Called by {@link ImageAnalysis} to release cached images.
     */
    abstract void clearCache();

    /**
     * Analyzes a {@link ImageProxy} using the wrapped {@link ImageAnalysis.Analyzer}.
     *
     * <p> The analysis will run on the executor provided by {@link #setAnalyzer(Executor,
     * ImageAnalysis.Analyzer)}. Once the analysis successfully finishes the returned
     * ListenableFuture will succeed. If the future fails then it means the {@link
     * ImageAnalysis.Analyzer} was not called so the image needs to be closed.
     *
     * @return The future which will complete once analysis has finished or it failed.
     */
    ListenableFuture<Void> analyzeImage(@NonNull ImageProxy imageProxy) {
        Executor executor;
        ImageAnalysis.Analyzer analyzer;
        SafeCloseImageReaderProxy processedImageReaderProxy;
        ImageWriter processedImageWriter;
        ByteBuffer rgbConvertedBuffer;
        ByteBuffer yRotatedBuffer;
        ByteBuffer uRotatedBuffer;
        ByteBuffer vRotatedBuffer;
        ByteBuffer nv21YDelegatedBuffer;
        ByteBuffer nv21UVDelegatedBuffer;
        int currentBufferRotationDegrees = mOutputImageRotationEnabled ? mRelativeRotation : 0;
        boolean outputImageDirty;

        synchronized (mAnalyzerLock) {
            executor = mUserExecutor;
            analyzer = mSubscribedAnalyzer;

            // Set dirty flag to indicate the output image transform matrix (for both YUV and RGB)
            // and image reader proxy (for YUV) needs to be recreated.
            outputImageDirty = mOutputImageRotationEnabled
                    && currentBufferRotationDegrees != mPrevBufferRotationDegrees;

            if (mIsAttached && analyzer != null && executor != null) {
                // Cache the image reader proxy and image write for reuse and only recreate when
                // relative rotation degree changes.
                if (outputImageDirty) {
                    recreateImageReaderProxy(imageProxy, currentBufferRotationDegrees);
                }

                // Cache memory buffer for image rotation
                if (mOutputImageRotationEnabled
                        || mOutputImageFormat == OUTPUT_IMAGE_FORMAT_NV21) {
                    createHelperBuffer(imageProxy);
                }
            }

            processedImageReaderProxy = mProcessedImageReaderProxy;
            processedImageWriter = mProcessedImageWriter;
            rgbConvertedBuffer = mRGBConvertedBuffer;
            yRotatedBuffer = mYRotatedBuffer;
            uRotatedBuffer = mURotatedBuffer;
            vRotatedBuffer = mVRotatedBuffer;
            nv21YDelegatedBuffer = mNV21YDelegatedBuffer;
            nv21UVDelegatedBuffer = mNV21UVDelegatedBuffer;
        }

        ListenableFuture<Void> future;

        if (analyzer != null && executor != null && mIsAttached) {
            ImageProxy processedImageProxy = null;

            if (processedImageReaderProxy != null) {
                if (mOutputImageFormat == OUTPUT_IMAGE_FORMAT_RGBA_8888) {
                    processedImageProxy =
                            convertYUVToRGB(
                                    imageProxy,
                                    processedImageReaderProxy,
                                    rgbConvertedBuffer,
                                    currentBufferRotationDegrees,
                                    mOnePixelShiftEnabled);
                } else if (mOutputImageFormat == ImageAnalysis.OUTPUT_IMAGE_FORMAT_YUV_420_888) {
                    // Apply one pixel shift before other processing, e.g. rotation.
                    if (mOnePixelShiftEnabled) {
                        applyPixelShiftForYUV(imageProxy);
                    }
                    if (processedImageWriter != null
                            && yRotatedBuffer != null
                            && uRotatedBuffer != null
                            && vRotatedBuffer != null) {
                        processedImageProxy = rotateYUV(
                                imageProxy,
                                processedImageReaderProxy,
                                processedImageWriter,
                                yRotatedBuffer,
                                uRotatedBuffer,
                                vRotatedBuffer,
                                currentBufferRotationDegrees);
                    }
                }
            } else if (mOutputImageFormat == OUTPUT_IMAGE_FORMAT_NV21) {
                // Apply one pixel shift before other processing, e.g. rotation.
                if (mOnePixelShiftEnabled) {
                    applyPixelShiftForYUV(imageProxy);
                }
                if (yRotatedBuffer != null
                        && uRotatedBuffer != null
                        && vRotatedBuffer != null
                        && nv21YDelegatedBuffer != null
                        && nv21UVDelegatedBuffer != null) {
                    processedImageProxy = rotateYUVAndConvertToNV21(
                            imageProxy,
                            yRotatedBuffer,
                            uRotatedBuffer,
                            vRotatedBuffer,
                            nv21YDelegatedBuffer,
                            nv21UVDelegatedBuffer,
                            currentBufferRotationDegrees);
                }
            }

            // Flag to indicate YUV2RGB conversion or YUV/RGB rotation failed, not including one
            // pixel shift process for YUV.
            final boolean outputProcessedImageFailed = processedImageProxy == null;
            final ImageProxy outputImageProxy = outputProcessedImageFailed ? imageProxy :
                    processedImageProxy;

            // recalculate transform matrix and update crop rect only if
            // rotation succeeded and relative rotation degree changed
            Rect cropRect = new Rect();
            Matrix transformMatrix = new Matrix();
            synchronized (mAnalyzerLock) {
                // Recalculate transform matrix and update crop rect only if rotation succeeded or
                // relative rotation degree is 0. For 0-degree rotation,
                // outputProcessedImageFailed is expected to be true (since rotateYUV returns null
                // as a no-op), but we still need to recalculate the matrix to ensure it is reset
                // to identity.
                if (outputImageDirty && (!outputProcessedImageFailed
                        || currentBufferRotationDegrees == 0)) {
                    recalculateTransformMatrixAndCropRect(
                            imageProxy.getWidth(),
                            imageProxy.getHeight(),
                            outputImageProxy.getWidth(),
                            outputImageProxy.getHeight());
                }
                mPrevBufferRotationDegrees = currentBufferRotationDegrees;

                cropRect.set(mUpdatedViewPortCropRect);
                transformMatrix.set(mUpdatedSensorToBufferTransformMatrix);
            }

            // When the analyzer exists and ImageAnalysis is active.
            future = CallbackToFutureAdapter.getFuture(
                    completer -> {
                        try {
                            executor.execute(() -> {
                                if (mIsAttached) {
                                    try {
                                        ImageInfo imageInfo = ImmutableImageInfo.create(
                                                imageProxy.getImageInfo().getTagBundle(),
                                                imageProxy.getImageInfo().getTimestamp(),
                                                mOutputImageRotationEnabled ? 0
                                                        : mRelativeRotation,
                                                transformMatrix,
                                                imageProxy.getImageInfo().getFlashState(),
                                                mColorSpace);

                                        ImageProxy outputSettableImageProxy =
                                                new SettableImageProxy(
                                                        outputImageProxy, imageInfo);
                                        if (!cropRect.isEmpty()) {
                                            outputSettableImageProxy.setCropRect(cropRect);
                                        }
                                        analyzer.analyze(outputSettableImageProxy);
                                        completer.set(null);
                                    } catch (Throwable t) {
                                        completer.setException(t);
                                        if (t instanceof Error) {
                                            throw (Error) t;
                                        }
                                    }
                                } else {
                                    completer.setException(new OperationCanceledException(
                                            "ImageAnalysis is detached"));
                                }
                            });
                        } catch (Throwable t) {
                            completer.setException(t);
                            if (t instanceof Error) {
                                closeProcessedImageIfNeeded(outputImageProxy, imageProxy);
                                throw (Error) t;
                            }
                        }
                        return "analyzeImage";
                    });
            // Ensure processed intermediate images are closed on any failure path (including
            // silent task drops whose Completer is later GC'd), before subclass callbacks run.
            if (outputImageProxy != imageProxy) {
                Futures.addCallback(future, new FutureCallback<Void>() {
                    @Override
                    public void onSuccess(@Nullable Void result) {
                        // Analyzer succeeded and is now responsible for closing
                        // outputImageProxy.
                    }

                    @Override
                    public void onFailure(@NonNull Throwable t) {
                        outputImageProxy.close();
                    }
                }, CameraXExecutors.directExecutor());
            }
        } else {
            future = Futures.immediateFailedFuture(new OperationCanceledException(
                    "No analyzer or executor currently set."));
        }

        return future;
    }

    /**
     * Closes the processed image proxy if it is different from the original image proxy.
     *
     * <p>When image processing (such as rotation or YUV-to-RGB conversion) occurs, a new
     * intermediate {@link ImageProxy} is created. If the analysis task fails or is cancelled,
     * this intermediate image must be closed to avoid resource leaks in the processing
     * pipeline. The original image's lifecycle is managed separately by the caller via the future.
     */
    private static void closeProcessedImageIfNeeded(
            @NonNull ImageProxy outputImage, @NonNull ImageProxy originalImage) {
        if (outputImage != originalImage) {
            outputImage.close();
        }
    }

    private static @NonNull SafeCloseImageReaderProxy createImageReaderProxy(
            int imageWidth,
            int imageHeight,
            int rotation,
            int format,
            int maxImages) {
        boolean flipWH = (rotation == 90 || rotation == 270);
        int width = flipWH ? imageHeight : imageWidth;
        int height = flipWH ? imageWidth : imageHeight;

        return new SafeCloseImageReaderProxy(
                ImageReaderProxys.createIsolatedReader(
                        width,
                        height,
                        format,
                        maxImages));
    }

    void setRelativeRotation(int relativeRotation) {
        mRelativeRotation = relativeRotation;
    }

    void setOutputImageRotationEnabled(boolean outputImageRotationEnabled) {
        mOutputImageRotationEnabled = outputImageRotationEnabled;
    }

    void setOutputImageFormat(@ImageAnalysis.OutputImageFormat int outputImageFormat) {
        mOutputImageFormat = outputImageFormat;
    }

    void setOnePixelShiftEnabled(boolean onePixelShiftEnabled) {
        mOnePixelShiftEnabled = onePixelShiftEnabled;
    }

    void setViewPortCropRect(@NonNull Rect viewPortCropRect) {
        synchronized (mAnalyzerLock) {
            mOriginalViewPortCropRect = viewPortCropRect;
            mUpdatedViewPortCropRect = new Rect(mOriginalViewPortCropRect);
        }
    }

    void setSensorToBufferTransformMatrix(@NonNull Matrix sensorToBufferTransformMatrix) {
        synchronized (mAnalyzerLock) {
            mOriginalSensorToBufferTransformMatrix = sensorToBufferTransformMatrix;
            mUpdatedSensorToBufferTransformMatrix =
                    new Matrix(mOriginalSensorToBufferTransformMatrix);
        }
    }

    @GuardedBy("mAnalyzerLock")
    private void closeProcessedFormatProperties() {
        if (mProcessedImageReaderProxy != null) {
            mProcessedImageReaderProxy.safeClose();
            mProcessedImageReaderProxy = null;
        }
        if (mProcessedImageWriter != null) {
            ImageWriterCompat.close(mProcessedImageWriter);
            mProcessedImageWriter = null;
        }
    }

    void setProcessedImageReaderProxy(
            @NonNull SafeCloseImageReaderProxy processedImageReaderProxy) {
        synchronized (mAnalyzerLock) {
            closeProcessedFormatProperties();
            mProcessedImageReaderProxy = processedImageReaderProxy;
        }
    }

    @VisibleForTesting
    @Nullable SafeCloseImageReaderProxy getProcessedImageReaderProxy() {
        synchronized (mAnalyzerLock) {
            return mProcessedImageReaderProxy;
        }
    }

    void setAnalyzer(@Nullable Executor userExecutor,
            ImageAnalysis.@Nullable Analyzer subscribedAnalyzer) {
        // Keep clearCache out of mAnalyzerLock critical section to avoid deadlock.
        if (subscribedAnalyzer == null) {
            clearCache();
        }
        synchronized (mAnalyzerLock) {
            mSubscribedAnalyzer = subscribedAnalyzer;
            mUserExecutor = userExecutor;
        }
    }

    /**
     * Initialize the callback.
     */
    void attach() {
        mIsAttached = true;
    }

    /**
     * Closes the callback so that it will stop posting to analyzer.
     */
    void detach() {
        mIsAttached = false;
        clearCache();
        synchronized (mAnalyzerLock) {
            closeProcessedFormatProperties();
            mRGBConvertedBuffer = null;
            mYRotatedBuffer = null;
            mURotatedBuffer = null;
            mVRotatedBuffer = null;
            mNV21YDelegatedBuffer = null;
            mNV21UVDelegatedBuffer = null;
        }
    }

    @GuardedBy("mAnalyzerLock")
    private void createHelperBuffer(@NonNull ImageProxy imageProxy) {
        if (mOutputImageFormat == ImageAnalysis.OUTPUT_IMAGE_FORMAT_YUV_420_888
                || mOutputImageFormat == OUTPUT_IMAGE_FORMAT_NV21) {
            if (mYRotatedBuffer == null) {
                mYRotatedBuffer = ByteBuffer.allocateDirect(
                        imageProxy.getWidth() * imageProxy.getHeight());
            }
            mYRotatedBuffer.position(0);

            if (mURotatedBuffer == null) {
                mURotatedBuffer = ByteBuffer.allocateDirect(
                        imageProxy.getWidth() * imageProxy.getHeight() / 4);
            }
            mURotatedBuffer.position(0);

            if (mVRotatedBuffer == null) {
                mVRotatedBuffer = ByteBuffer.allocateDirect(
                        imageProxy.getWidth() * imageProxy.getHeight() / 4);
            }
            mVRotatedBuffer.position(0);
            if (mOutputImageFormat == OUTPUT_IMAGE_FORMAT_NV21) {
                if (mNV21YDelegatedBuffer == null) {
                    mNV21YDelegatedBuffer = ByteBuffer.allocateDirect(
                            imageProxy.getWidth() * imageProxy.getHeight());
                }
                mNV21YDelegatedBuffer.position(0);
                if (mNV21UVDelegatedBuffer == null) {
                    // This will be converted into U, V child ByteBuffers for NV21 format
                    // conversion process
                    mNV21UVDelegatedBuffer = ByteBuffer.allocateDirect(
                            imageProxy.getWidth() * imageProxy.getHeight() / 2);
                }
                mNV21UVDelegatedBuffer.position(0);
            }
        } else if (mOutputImageFormat == OUTPUT_IMAGE_FORMAT_RGBA_8888) {
            if (mRGBConvertedBuffer == null) {
                mRGBConvertedBuffer = ByteBuffer.allocateDirect(
                        imageProxy.getWidth() * imageProxy.getHeight() * 4);
            }
        }
    }

    @GuardedBy("mAnalyzerLock")
    private void recreateImageReaderProxy(
            @NonNull ImageProxy imageProxy,
            @IntRange(from = 0, to = 359) int relativeRotation) {
        if (mProcessedImageReaderProxy == null) {
            return;
        }

        mProcessedImageReaderProxy.safeClose();
        mProcessedImageReaderProxy = createImageReaderProxy(
                imageProxy.getWidth(),
                imageProxy.getHeight(),
                relativeRotation,
                mProcessedImageReaderProxy.getImageFormat(),
                mProcessedImageReaderProxy.getMaxImages());

        if (mOutputImageFormat == ImageAnalysis.OUTPUT_IMAGE_FORMAT_YUV_420_888) {

            if (mProcessedImageWriter != null) {
                ImageWriterCompat.close(mProcessedImageWriter);
            }

            mProcessedImageWriter = ImageWriterCompat.newInstance(
                    mProcessedImageReaderProxy.getSurface(),
                    mProcessedImageReaderProxy.getMaxImages());
        }
    }

    @GuardedBy("mAnalyzerLock")
    private void recalculateTransformMatrixAndCropRect(
            int originalWidth,
            int originalHeight,
            int rotatedWidth,
            int rotatedHeight) {
        Matrix additionalTransformMatrix = getAdditionalTransformMatrixAppliedByProcessor(
                originalWidth,
                originalHeight,
                rotatedWidth,
                rotatedHeight,
                mRelativeRotation);
        mUpdatedViewPortCropRect = getUpdatedCropRect(
                mOriginalViewPortCropRect, additionalTransformMatrix);
        mUpdatedSensorToBufferTransformMatrix.setConcat(mOriginalSensorToBufferTransformMatrix,
                additionalTransformMatrix);
    }

    static @NonNull Rect getUpdatedCropRect(
            @NonNull Rect originalCropRect,
            @NonNull Matrix additionalTransformMatrix) {
        RectF rectF = new RectF(originalCropRect);
        additionalTransformMatrix.mapRect(rectF);
        Rect rect = new Rect();
        rectF.round(rect);
        return rect;
    }

    @VisibleForTesting
    static @NonNull Matrix getAdditionalTransformMatrixAppliedByProcessor(
            int originalWidth,
            int originalHeight,
            int rotatedWidth,
            int rotatedHeight,
            @IntRange(from = 0, to = 359) int relativeRotation) {
        Matrix matrix = new Matrix();
        if (relativeRotation > 0) {
            matrix.setRectToRect(
                    new RectF(0, 0, originalWidth, originalHeight),
                    NORMALIZED_RECT,
                    Matrix.ScaleToFit.FILL);
            matrix.postRotate(relativeRotation);
            matrix.postConcat(getNormalizedToBuffer(new RectF(0, 0, rotatedWidth,
                    rotatedHeight)));
        }
        return matrix;
    }
}
