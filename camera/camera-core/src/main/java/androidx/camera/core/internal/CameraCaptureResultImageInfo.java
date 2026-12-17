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

package androidx.camera.core.internal;

import android.graphics.Matrix;

import androidx.camera.core.ColorSpace;
import androidx.camera.core.FlashState;
import androidx.camera.core.ImageInfo;
import androidx.camera.core.impl.CameraCaptureResult;
import androidx.camera.core.impl.TagBundle;
import androidx.camera.core.impl.utils.ExifData;

import org.jspecify.annotations.NonNull;

/** An ImageInfo that is created by a {@link CameraCaptureResult}. */
public final class CameraCaptureResultImageInfo implements ImageInfo {
    private final CameraCaptureResult mCameraCaptureResult;
    private final @NonNull ColorSpace mColorSpace;

    /** Create an {@link ImageInfo} using data from {@link CameraCaptureResult}. */
    public CameraCaptureResultImageInfo(@NonNull CameraCaptureResult cameraCaptureResult) {
        this(cameraCaptureResult, ColorSpace.UNSPECIFIED);
    }

    /**
     * Create an {@link ImageInfo} using data from {@link CameraCaptureResult} and
     * {@link ColorSpace}.
     */
    public CameraCaptureResultImageInfo(
            @NonNull CameraCaptureResult cameraCaptureResult,
            @NonNull ColorSpace colorSpace) {
        mCameraCaptureResult = cameraCaptureResult;
        mColorSpace = colorSpace;
    }

    @Override
    public @NonNull TagBundle getTagBundle() {
        return mCameraCaptureResult.getTagBundle();
    }

    @Override
    public long getTimestamp() {
        return mCameraCaptureResult.getTimestamp();
    }

    @Override
    public int getRotationDegrees() {
        return 0;
    }

    @Override
    public @NonNull Matrix getSensorToBufferTransformMatrix() {
        return new Matrix();
    }

    @FlashState.FlashState
    @Override
    public int getFlashState() {
        return mCameraCaptureResult.getFlashState().toFlashState();
    }

    @Override
    public @NonNull ColorSpace getColorSpace() {
        return mColorSpace;
    }

    @Override
    public void populateExifData(ExifData.@NonNull Builder exifBuilder) {
        mCameraCaptureResult.populateExifData(exifBuilder);
    }

    public @NonNull CameraCaptureResult getCameraCaptureResult() {
        return mCameraCaptureResult;
    }
}
