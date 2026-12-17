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

import android.media.ImageReader;
import android.util.LongSparseArray;
import android.view.Surface;

import androidx.annotation.GuardedBy;
import androidx.annotation.RestrictTo;
import androidx.camera.core.impl.CameraCaptureCallback;
import androidx.camera.core.impl.CameraCaptureResult;
import androidx.camera.core.impl.CaptureConfig;
import androidx.camera.core.impl.ImageReaderProxy;
import androidx.camera.core.internal.CameraCaptureResultImageInfo;
import androidx.core.util.Preconditions;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;

/**
 * An {@link ImageReaderProxy} which matches the incoming {@link android.media.Image} with its
 * {@link ImageInfo}.
 *
 * <p>MetadataImageReader holds an ImageReaderProxy and listens to
 * {@link CameraCaptureCallback}. Then compose them into an {@link ImageProxy} with same
 * timestamp and output it to
 * {@link ImageReaderProxy.OnImageAvailableListener}. User who acquires the
 * ImageProxy is responsible for closing it after use. A limited number of ImageProxy may be
 * acquired at one time as defined by <code>maxImages</code> in the constructor. Any ImageProxy
 * produced after that will be dropped unless one of the ImageProxy currently acquired is closed.
 *
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class MetadataImageReader implements ImageReaderProxy,
        ForwardingImageProxy.OnImageCloseListener {
    private static final String TAG = "MetadataImageReader";
    // Bounded FIFO of timestamps whose ImageInfo was evicted by onCaptureBufferLost before the
    // corresponding ImageProxy arrived (e.g., the surviving stream in simultaneous RAW + JPEG
    // capture). Matching late images are closed immediately in imageIncoming() so they do not
    // hold a MAX_IMAGES buffer slot.
    private static final int MAX_DROPPED_IMAGE_TIMESTAMPS = 16;
    private final Object mLock = new Object();

    @GuardedBy("mLock")
    private final ArrayDeque<Long> mDroppedImageTimestamps = new ArrayDeque<>();

    // Callback when camera capture is completed.
    private CameraCaptureCallback mCameraCaptureCallback = new CameraCaptureCallback() {
        @Override
        public void onCaptureCompleted(int captureConfigId,
                @NonNull CameraCaptureResult cameraCaptureResult) {
            super.onCaptureCompleted(captureConfigId, cameraCaptureResult);
            resultIncoming(cameraCaptureResult);
        }

        @Override
        public void onCaptureBufferLost(int captureConfigId) {
            if (captureConfigId == CaptureConfig.DEFAULT_ID) {
                return;
            }
            synchronized (mLock) {
                if (mClosed) {
                    return;
                }
                for (int i = mPendingImageInfos.size() - 1; i >= 0; i--) {
                    Object id = mPendingImageInfos.valueAt(i)
                            .getTagBundle()
                            .getTag(CaptureConfig.CAPTURE_CONFIG_ID_TAG_KEY);
                    if (id instanceof Integer && ((Integer) id) == captureConfigId) {
                        recordDroppedImageTimestampLocked(mPendingImageInfos.keyAt(i));
                        mPendingImageInfos.removeAt(i);
                    }
                }
            }
        }
    };

    /**
     * Used to record how many OnImageAvailable callback has been called but the images are not
     * acquired yet.
     */
    @GuardedBy("mLock")
    private int mUnAcquiredAvailableImageCount = 0;

    // Callback when Image is ready from the underlying ImageReader.
    private ImageReaderProxy.OnImageAvailableListener mTransformedListener =
            (reader) -> {
                synchronized (mLock) {
                    // Increases the un-acquired images count when receiving the image available
                    // callback.
                    mUnAcquiredAvailableImageCount++;
                }
                imageIncoming(reader);
            };

    @GuardedBy("mLock")
    private boolean mClosed = false;

    @GuardedBy("mLock")
    private final ImageReaderProxy mImageReaderProxy;

    @GuardedBy("mLock")
    ImageReaderProxy.@Nullable OnImageAvailableListener mListener;

    @GuardedBy("mLock")
    private @Nullable Executor mExecutor;

    /** ImageInfos haven't been matched with Image. */
    @GuardedBy("mLock")
    private final LongSparseArray<ImageInfo> mPendingImageInfos = new LongSparseArray<>();

    /** Images haven't been matched with ImageInfo. */
    @GuardedBy("mLock")
    private final LongSparseArray<ImageProxy> mPendingImages = new LongSparseArray<>();

    @GuardedBy("mLock")
    private int mImageProxiesIndex;

    /** ImageProxies with matched Image and ImageInfo and are ready to be acquired. */
    @GuardedBy("mLock")
    private final List<ImageProxy> mMatchedImageProxies;

    /** ImageProxies which are already acquired. */
    @GuardedBy("mLock")
    private final List<ImageProxy> mAcquiredImageProxies = new ArrayList<>();

    @GuardedBy("mLock")
    private @NonNull ColorSpace mColorSpace = ColorSpace.UNSPECIFIED;

    /**
     * Create a {@link MetadataImageReader} with specific configurations.
     *
     * @param width     Width of the ImageReader
     * @param height    Height of the ImageReader
     * @param format    Image format
     * @param maxImages Maximum Image number the ImageReader can hold.
     */
    public MetadataImageReader(int width, int height, int format, int maxImages) {
        this(createImageReaderProxy(width, height, format, maxImages));
    }

    /** Sets the stream {@link ColorSpace} to attach to produced {@link ImageInfo} instances. */
    public void setColorSpace(@NonNull ColorSpace colorSpace) {
        synchronized (mLock) {
            mColorSpace = colorSpace;
        }
    }

    /** Returns the stream {@link ColorSpace} attached to produced {@link ImageInfo} instances. */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public @NonNull ColorSpace getColorSpace() {
        synchronized (mLock) {
            return mColorSpace;
        }
    }

    /**
     * To workaround the robolectric issue b/151870335. The line breaks is not allowed in the
     * 'this (...)' keyword in the constructor. This workaround is extracted the operation out of
     * 'this (...)' to avoid the issue happen.
     */
    private static ImageReaderProxy createImageReaderProxy(int width, int height, int format,
            int maxImages) {
        return new AndroidImageReaderProxy(
                ImageReader.newInstance(width, height, format, maxImages));
    }

    /**
     * Create a {@link MetadataImageReader} with a already created {@link ImageReaderProxy}.
     *
     * @param imageReaderProxy The existed ImageReaderProxy to be set underlying this
     *                         MetadataImageReader.
     */
    MetadataImageReader(@NonNull ImageReaderProxy imageReaderProxy) {
        mImageReaderProxy = imageReaderProxy;
        mImageProxiesIndex = 0;
        mMatchedImageProxies = new ArrayList<>(getMaxImages());
    }

    @Override
    public @Nullable ImageProxy acquireLatestImage() {
        synchronized (mLock) {
            if (mMatchedImageProxies.isEmpty()) {
                return null;
            }
            if (mImageProxiesIndex >= mMatchedImageProxies.size()) {
                throw new IllegalStateException("Maximum image number reached.");
            }

            // Release those older ImageProxies which haven't been acquired.
            List<ImageProxy> toClose = new ArrayList<>();
            for (int i = 0; i < mMatchedImageProxies.size() - 1; i++) {
                if (!mAcquiredImageProxies.contains(mMatchedImageProxies.get(i))) {
                    toClose.add(mMatchedImageProxies.get(i));
                }
            }
            for (ImageProxy image : toClose) {
                image.close();
            }

            // Pop the latest ImageProxy and set the index to the end of list.
            mImageProxiesIndex = mMatchedImageProxies.size() - 1;
            ImageProxy acquiredImage = mMatchedImageProxies.get(mImageProxiesIndex++);
            mAcquiredImageProxies.add(acquiredImage);

            return acquiredImage;
        }
    }

    @Override
    public @Nullable ImageProxy acquireNextImage() {
        synchronized (mLock) {
            if (mMatchedImageProxies.isEmpty()) {
                return null;
            }

            if (mImageProxiesIndex >= mMatchedImageProxies.size()) {
                throw new IllegalStateException("Maximum image number reached.");
            }

            // Pop the next matched ImageProxy.
            ImageProxy acquiredImage = mMatchedImageProxies.get(mImageProxiesIndex++);
            mAcquiredImageProxies.add(acquiredImage);

            return acquiredImage;
        }
    }

    @Override
    public void close() {
        synchronized (mLock) {
            if (mClosed) {
                return;
            }

            List<ImageProxy> imagesToClose = new ArrayList<>(mMatchedImageProxies);
            for (ImageProxy image : imagesToClose) {
                image.close();
            }
            mMatchedImageProxies.clear();
            for (int i = 0; i < mPendingImages.size(); i++) {
                mPendingImages.valueAt(i).close();
            }
            mPendingImages.clear();
            mPendingImageInfos.clear();
            mDroppedImageTimestamps.clear();

            mImageReaderProxy.close();
            mClosed = true;
        }
    }

    @Override
    public int getHeight() {
        synchronized (mLock) {
            return mImageReaderProxy.getHeight();
        }
    }

    @Override
    public int getWidth() {
        synchronized (mLock) {
            return mImageReaderProxy.getWidth();
        }
    }

    @Override
    public int getImageFormat() {
        synchronized (mLock) {
            return mImageReaderProxy.getImageFormat();
        }
    }

    @Override
    public int getMaxImages() {
        synchronized (mLock) {
            return mImageReaderProxy.getMaxImages();
        }
    }

    @Override
    public @Nullable Surface getSurface() {
        synchronized (mLock) {
            return mImageReaderProxy.getSurface();
        }
    }

    @Override
    public void setOnImageAvailableListener(@NonNull OnImageAvailableListener listener,
            @NonNull Executor executor) {
        synchronized (mLock) {
            mListener = Preconditions.checkNotNull(listener);
            mExecutor = Preconditions.checkNotNull(executor);
            mImageReaderProxy.setOnImageAvailableListener(mTransformedListener, executor);
        }
    }

    @Override
    public void clearOnImageAvailableListener() {
        synchronized (mLock) {
            mImageReaderProxy.clearOnImageAvailableListener();
            mListener = null;
            mExecutor = null;
            mUnAcquiredAvailableImageCount = 0;
        }
    }

    @Override
    public void onImageClose(@NonNull ImageProxy image) {
        synchronized (mLock) {
            dequeImageProxy(image);
        }
    }

    private void enqueueImageProxy(SettableImageProxy image) {
        ImageReaderProxy.OnImageAvailableListener listener;
        Executor executor;
        synchronized (mLock) {
            if (mMatchedImageProxies.size() < getMaxImages()) {
                image.addOnImageCloseListener(this);
                mMatchedImageProxies.add(image);
                listener = mListener;
                executor = mExecutor;
            } else {
                Logger.d("TAG", "Maximum image number reached.");
                image.close();
                listener = null;
                executor = null;
            }
        }
        if (listener != null) {
            if (executor != null) {
                executor.execute(() -> listener.onImageAvailable(this));
            } else {
                listener.onImageAvailable(this);
            }
        }
    }

    private void dequeImageProxy(ImageProxy image) {
        synchronized (mLock) {
            int index = mMatchedImageProxies.indexOf(image);
            if (index >= 0) {
                mMatchedImageProxies.remove(index);
                if (index <= mImageProxiesIndex) {
                    mImageProxiesIndex--;
                }
            }
            mAcquiredImageProxies.remove(image);

            // Calls the imageIncoming() function to acquire next images from the image reader if
            // the un-acquired available image count is larger than 0.
            if (mUnAcquiredAvailableImageCount > 0) {
                imageIncoming(mImageReaderProxy);
            }
        }
    }

    // Return the necessary CameraCaptureCallback, which needs to register to capture session.
    public @NonNull CameraCaptureCallback getCameraCaptureCallback() {
        return mCameraCaptureCallback;
    }

    // Incoming Image from underlying ImageReader. Matches it with pending ImageInfo.
    void imageIncoming(ImageReaderProxy imageReader) {
        synchronized (mLock) {
            if (mClosed) {
                return;
            }

            int numAcquired = mPendingImages.size() + mMatchedImageProxies.size();
            // Do not acquire the next image if unclosed images count has reached the max images
            // count.
            if (numAcquired >= imageReader.getMaxImages()) {
                Logger.d(TAG, "Skip to acquire the next image because the acquired image count "
                        + "has reached the max images count.");
                return;
            }

            // Acquires currently pending images as more as possible to prevent backing up of the
            // queue. MetadataImageReader's user also needs to close the acquired images ASAP.
            // However don't use acquireLatestImage() to make sure that all images are matched.
            ImageProxy image;
            do {
                image = null;
                try {
                    image = imageReader.acquireNextImage();
                } catch (IllegalStateException e) {
                    Logger.d(TAG, "Failed to acquire next image.", e);
                } finally {
                    if (image != null) {
                        // Decreases the un-acquired images count after successfully acquiring an
                        // image.
                        mUnAcquiredAvailableImageCount--;
                        long timestamp = image.getImageInfo().getTimestamp();
                        if (mDroppedImageTimestamps.remove(timestamp)) {
                            // Close late surviving-stream images from an already-dropped capture
                            // immediately so they do not hold a MAX_IMAGES buffer slot.
                            image.close();
                        } else {
                            numAcquired++;
                            // Add the incoming Image to pending list and do the matching logic.
                            mPendingImages.put(timestamp, image);
                            matchImages();
                        }
                    }
                }
                // Only acquires more images if the un-acquired available images count is larger
                // than 0 and the currently non-closed acquired images count doesn't exceed the
                // max images count.
            } while (image != null && mUnAcquiredAvailableImageCount > 0
                    && numAcquired < imageReader.getMaxImages());
        }
    }

    @GuardedBy("mLock")
    private void recordDroppedImageTimestampLocked(long timestamp) {
        if (!mDroppedImageTimestamps.contains(timestamp)) {
            if (mDroppedImageTimestamps.size() >= MAX_DROPPED_IMAGE_TIMESTAMPS) {
                mDroppedImageTimestamps.removeFirst();
            }
            mDroppedImageTimestamps.addLast(timestamp);
        }
    }

    // Incoming result from camera callback. Creates corresponding ImageInfo and matches it with
    // pending Image.
    void resultIncoming(CameraCaptureResult cameraCaptureResult) {
        synchronized (mLock) {
            if (mClosed) {
                return;
            }

            long timestamp = cameraCaptureResult.getTimestamp();
            if (!mDroppedImageTimestamps.isEmpty()) {
                mDroppedImageTimestamps.remove(timestamp);
            }

            // Add the incoming CameraCaptureResult to pending list and do the matching logic.
            mPendingImageInfos.put(timestamp,
                    new CameraCaptureResultImageInfo(cameraCaptureResult, mColorSpace));

            matchImages();
        }
    }

    // Remove the stale {@link ImageProxy} and {@link ImageInfo} from the pending queue if there are
    // any missing which can happen if the camera is momentarily shut off.
    // The ImageProxy and ImageInfo timestamps are assumed to be monotonically increasing. This
    // means any ImageProxy or ImageInfo which has a timestamp older (smaller in value) than the
    // oldest timestamp in the other queue will never get matched, so they should be removed.
    //
    // This should only be called at the end of matchImages(). The assumption is that there are no
    // matching timestamps.
    private void removeStaleData() {
        synchronized (mLock) {
            // No stale data to remove
            if (mPendingImages.size() == 0 || mPendingImageInfos.size() == 0) {
                return;
            }

            Long minImageProxyTimestamp = mPendingImages.keyAt(0);
            Long minImageInfoTimestamp = mPendingImageInfos.keyAt(0);

            // If timestamps are equal then matchImages did not correctly match up the ImageInfo
            // and ImageProxy
            Preconditions.checkArgument(!minImageInfoTimestamp.equals(minImageProxyTimestamp));

            if (minImageInfoTimestamp > minImageProxyTimestamp) {
                for (int i = mPendingImages.size() - 1; i >= 0; i--) {
                    if (mPendingImages.keyAt(i) < minImageInfoTimestamp) {
                        ImageProxy imageProxy = mPendingImages.valueAt(i);
                        imageProxy.close();
                        mPendingImages.removeAt(i);
                    }
                }
            } else {
                for (int i = mPendingImageInfos.size() - 1; i >= 0; i--) {
                    if (mPendingImageInfos.keyAt(i) < minImageProxyTimestamp) {
                        mPendingImageInfos.removeAt(i);
                    }
                }
            }

        }
    }

    // Match incoming Image from the ImageReader with the corresponding ImageInfo.
    private void matchImages() {
        synchronized (mLock) {
            // Iterate in reverse order so that ImageInfo can be removed in place
            for (int i = mPendingImageInfos.size() - 1; i >= 0; i--) {
                ImageInfo imageInfo = mPendingImageInfos.valueAt(i);
                long timestamp = imageInfo.getTimestamp();

                ImageProxy image = mPendingImages.get(timestamp);

                if (image != null) {
                    mPendingImages.remove(timestamp);
                    mPendingImageInfos.removeAt(i);
                    // Got a match. Add the ImageProxy to matched list and invoke
                    // onImageAvailableListener.
                    enqueueImageProxy(new SettableImageProxy(image, imageInfo));
                }
            }

            removeStaleData();
        }
    }
}
