/*
 * Copyright 2023 The Android Open Source Project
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
package androidx.camera.core.imagecapture;

import android.util.Pair;
import android.util.Size;
import android.view.Surface;

import androidx.annotation.GuardedBy;
import androidx.camera.core.ImageProxy;
import androidx.camera.core.Logger;
import androidx.camera.core.MetadataImageReader;
import androidx.camera.core.SettableImageProxy;
import androidx.camera.core.impl.CameraCaptureCallback;
import androidx.camera.core.impl.CameraCaptureResult;
import androidx.camera.core.impl.ImageReaderProxy;
import androidx.camera.core.impl.TagBundle;
import androidx.camera.core.internal.CameraCaptureResultImageInfo;
import androidx.camera.core.streamsharing.StreamSharing;
import androidx.camera.core.streamsharing.VirtualCameraCaptureResult;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.Objects;
import java.util.concurrent.Executor;

/**
 * A {@link ImageReaderProxy} wrapper that does not rely on {@link CameraCaptureResult} to
 * deliver {@link ImageProxy}.
 *
 * <p>As opposed to {@link MetadataImageReader} which merges incoming {@link ImageProxy} with
 * {@link CameraCaptureResult}, this class delivers incoming {@link ImageProxy} with a
 * virtual {@link CameraCaptureResult}. This is useful when the {@link CameraCaptureResult}
 * cannot be merged. For example, for Extensions and {@link StreamSharing}, the incoming
 * {@link CameraCaptureResult} does not have matching timestamps with {@link ImageProxy}. Because
 * images are matched to the currently pending request rather than by timestamp, callers reusing
 * this reader across sessions should recreate the pipeline when aborting an in-flight capture
 * (e.g. {@code ImageCapture#onSessionStop()}) so late buffers cannot be attributed to a subsequent
 * request.
 */
public class NoMetadataImageReader implements ImageReaderProxy {
    private static final String TAG = "NoMetadataImageReader";
    private final Object mLock = new Object();
    private final @NonNull ImageReaderProxy mWrappedImageReader;
    @GuardedBy("mLock")
    private @Nullable ProcessingRequest mPendingRequest;
    private volatile androidx.camera.core.@NonNull ColorSpace mColorSpace =
            androidx.camera.core.ColorSpace.UNSPECIFIED;
    @GuardedBy("mLock")
    private @Nullable CameraCaptureResult mPendingCameraCaptureResult;

    private final @NonNull CameraCaptureCallback mCameraCaptureCallback =
            new CameraCaptureCallback() {
                @Override
                public void onCaptureCompleted(int captureConfigId,
                        @NonNull CameraCaptureResult cameraCaptureResult) {
                    synchronized (mLock) {
                        if (mPendingRequest != null
                                && mPendingRequest.getStageIds().size() == 1
                                && Objects.equals(
                                        cameraCaptureResult.getTagBundle()
                                                .getTag(mPendingRequest.getTagBundleKey()),
                                        mPendingRequest.getStageIds().get(0))) {
                            mPendingCameraCaptureResult = cameraCaptureResult;
                        }
                    }
                }
            };

    /**
     * Creates a new instance of {@link NoMetadataImageReader} by wrapping an existing
     * {@link ImageReaderProxy}.
     */
    NoMetadataImageReader(@NonNull ImageReaderProxy imageReaderProxy) {
        mWrappedImageReader = imageReaderProxy;
    }

    /**
     * Returns a {@link CameraCaptureCallback} that caches tag-matched {@link CameraCaptureResult}
     * metadata (such as flash state) on a best-effort basis for the active request without
     * blocking image delivery on timestamp equality. Metadata is attached when
     * {@link CameraCaptureCallback#onCaptureCompleted} arrives before the output image is acquired.
     */
    @NonNull CameraCaptureCallback getCameraCaptureCallback() {
        return mCameraCaptureCallback;
    }

    /**
     * Sets the {@link ProcessingRequest} that is pending to be processed.
     */
    void acceptProcessingRequest(@NonNull ProcessingRequest request) {
        synchronized (mLock) {
            if (mPendingRequest != null) {
                // CaptureNode owns the single active request. When a failed capture's
                // captureFuture listeners run synchronously in FIFO order, TakePictureManager may
                // issue the next queued request before CaptureNode's failure listener clears the
                // previous one; replace the stale pending request rather than blocking captures.
                Logger.w(TAG, "Replacing stale pending request id="
                        + mPendingRequest.getRequestId() + " with id=" + request.getRequestId());
            }
            mPendingRequest = request;
            mPendingCameraCaptureResult = null;
        }
    }

    /**
     * Clears the pending {@link ProcessingRequest} only if it matches {@code request}.
     */
    void clearProcessingRequest(@NonNull ProcessingRequest request) {
        synchronized (mLock) {
            if (mPendingRequest == request) {
                mPendingRequest = null;
                mPendingCameraCaptureResult = null;
            }
        }
    }

    @Override
    public @Nullable ImageProxy acquireLatestImage() {
        return createImageProxyWithMetadata(mWrappedImageReader.acquireLatestImage());
    }

    @Override
    public @Nullable ImageProxy acquireNextImage() {
        return createImageProxyWithMetadata(mWrappedImageReader.acquireNextImage());
    }

    @Override
    public void close() {
        synchronized (mLock) {
            mPendingRequest = null;
            mPendingCameraCaptureResult = null;
        }
        mWrappedImageReader.close();
    }

    @Override
    public int getHeight() {
        return mWrappedImageReader.getHeight();
    }

    @Override
    public int getWidth() {
        return mWrappedImageReader.getWidth();
    }

    @Override
    public int getImageFormat() {
        return mWrappedImageReader.getImageFormat();
    }

    @Override
    public int getMaxImages() {
        return mWrappedImageReader.getMaxImages();
    }

    @Override
    public @Nullable Surface getSurface() {
        return mWrappedImageReader.getSurface();
    }

    @Override
    public void setOnImageAvailableListener(@NonNull OnImageAvailableListener listener,
            @NonNull Executor executor) {
        mWrappedImageReader.setOnImageAvailableListener(
                imageReader -> listener.onImageAvailable(NoMetadataImageReader.this), executor);
    }

    @Override
    public void clearOnImageAvailableListener() {
        mWrappedImageReader.clearOnImageAvailableListener();
    }

    void setColorSpace(androidx.camera.core.@NonNull ColorSpace colorSpace) {
        mColorSpace = colorSpace;
    }

    private @Nullable ImageProxy createImageProxyWithMetadata(
            @Nullable ImageProxy originalImage) {
        if (originalImage == null) {
            return null;
        }
        ProcessingRequest pendingRequest;
        CameraCaptureResult pendingCaptureResult;
        synchronized (mLock) {
            pendingRequest = mPendingRequest;
            pendingCaptureResult = mPendingCameraCaptureResult;
            mPendingRequest = null;
            mPendingCameraCaptureResult = null;
        }
        TagBundle tagBundle =
                (pendingRequest == null) ? TagBundle.emptyBundle() :
                        TagBundle.create(new Pair<>(pendingRequest.getTagBundleKey(),
                                pendingRequest.getStageIds().get(0)));
        // Always keep originalImage's timestamp so retried multi-frame extension outputs (whose
        // timestamp differs from an earlier CaptureResult) never hang or report stale timestamps,
        // while preserving non-timestamp metadata (e.g. FlashState) when a tagged result arrived.
        VirtualCameraCaptureResult captureResult =
                new VirtualCameraCaptureResult(
                        tagBundle,
                        pendingCaptureResult,
                        originalImage.getImageInfo().getTimestamp());
        return new SettableImageProxy(originalImage,
                new Size(originalImage.getWidth(), originalImage.getHeight()),
                new CameraCaptureResultImageInfo(captureResult, mColorSpace));
    }
}
