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

import static java.lang.annotation.ElementType.FIELD;
import static java.lang.annotation.ElementType.LOCAL_VARIABLE;
import static java.lang.annotation.ElementType.PARAMETER;
import static java.lang.annotation.ElementType.TYPE;
import static java.lang.annotation.ElementType.TYPE_USE;

import android.hardware.camera2.params.SessionConfiguration;

import androidx.annotation.IntDef;
import androidx.annotation.OptIn;
import androidx.annotation.RestrictTo;
import androidx.annotation.RestrictTo.Scope;
import androidx.camera.core.impl.CameraInfoInternal;
import androidx.camera.core.impl.CameraInternal;
import androidx.camera.core.impl.LensFacingCameraFilter;
import androidx.core.util.Preconditions;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * A set of requirements and priorities used to select a camera or return a filtered set of
 * cameras.
 */
public final class CameraSelector {

    /** A camera on the device whose lens facing is not resolved. */
    public static final int LENS_FACING_UNKNOWN = -1;
    /** A camera on the device facing the same direction as the device's screen. */
    public static final int LENS_FACING_FRONT = 0;
    /** A camera on the device facing the opposite direction as the device's screen. */
    public static final int LENS_FACING_BACK = 1;
    /**
     * An external camera that has no fixed facing relative to the device's screen.
     *
     * <p>The behavior of an external camera highly depends on the manufacturer. Currently, it's
     * treated similar to a front facing camera with little verification. So it's considered
     * experimental and should be used with caution.
     */
    @ExperimentalLensFacing
    public static final int LENS_FACING_EXTERNAL = 2;

    // Group 1: Optical Categories (Focal Length Domains)
    /**
     * Ultra wide-angle lens (intrinsic zoom ratio &lt; 1.0f).
     *
     * @see CameraInfo#getIntrinsicZoomRatio()
     */
    // TODO: b/530043225 - Make this public in next alpha
    @RestrictTo(Scope.LIBRARY_GROUP)
    public static final int LENS_CATEGORY_ULTRA_WIDE = 0;

    /**
     * Standard main lens (intrinsic zoom ratio == 1.0f).
     *
     * @see CameraInfo#getIntrinsicZoomRatio()
     */
    // TODO: b/530043225 - Make this public in next alpha
    @RestrictTo(Scope.LIBRARY_GROUP)
    public static final int LENS_CATEGORY_DEFAULT = 1;

    /**
     * Telephoto lens (intrinsic zoom ratio &gt; 1.0f).
     *
     * @see CameraInfo#getIntrinsicZoomRatio()
     */
    // TODO: b/530043225 - Make this public in next alpha
    @RestrictTo(Scope.LIBRARY_GROUP)
    public static final int LENS_CATEGORY_TELEPHOTO = 2;

    // Group 2: Relative Extremes (Positional Ordering)
    /**
     * The lens with the widest field of view (minimum intrinsic zoom ratio).
     *
     * @see CameraInfo#getIntrinsicZoomRatio()
     */
    // TODO: b/530043225 - Make this public in next alpha
    @RestrictTo(Scope.LIBRARY_GROUP)
    public static final int LENS_CATEGORY_WIDEST_FOV = 3;

    /**
     * The lens with the narrowest field of view (maximum intrinsic zoom ratio).
     *
     * @see CameraInfo#getIntrinsicZoomRatio()
     */
    // TODO: b/530043225 - Make this public in next alpha
    @RestrictTo(Scope.LIBRARY_GROUP)
    public static final int LENS_CATEGORY_NARROWEST_FOV = 4;

    /**
     * Selects the default front-facing camera ({@link #LENS_FACING_FRONT}).
     *
     * <p>When a device has multiple front-facing cameras, CameraX selects the primary
     * front-facing camera without additional filter requirements.
     *
     * <p>A front-facing camera is not guaranteed to exist on all devices. Check availability with
     * {@link CameraProvider#hasCamera(CameraSelector)} before binding, or use
     * {@link #DEFAULT_ANY_CAMERA} when any available camera is acceptable.
     */
    public static final @NonNull CameraSelector DEFAULT_FRONT_CAMERA =
            new CameraSelector.Builder().requireLensFacing(LENS_FACING_FRONT).build();

    /**
     * Selects the default back-facing camera ({@link #LENS_FACING_BACK}).
     *
     * <p>When a device has multiple back-facing cameras, CameraX selects the primary
     * back-facing camera without additional filter requirements.
     *
     * <p>A back-facing camera is not guaranteed to exist on all devices. Check availability with
     * {@link CameraProvider#hasCamera(CameraSelector)} before binding, or use
     * {@link #DEFAULT_ANY_CAMERA} when any available camera is acceptable.
     */
    public static final @NonNull CameraSelector DEFAULT_BACK_CAMERA =
            new CameraSelector.Builder().requireLensFacing(LENS_FACING_BACK).build();

    /**
     * Selects the default available camera without requiring a specific lens facing.
     *
     * <p>When a device has multiple cameras, CameraX selects a suitable default camera internally
     * without lens-facing or custom filter requirements. Use this selector when any available
     * camera is acceptable, such as on devices that only have a front-facing or external camera.
     *
     * <p>Check availability with {@link CameraProvider#hasCamera(CameraSelector)} before binding
     * if the device may have no cameras.
     */
    public static final @NonNull CameraSelector DEFAULT_ANY_CAMERA =
            new CameraSelector.Builder().build();

    private final @NonNull LinkedHashSet<CameraFilter> mCameraFilterSet;

    private final @Nullable String mPhysicalCameraId;

    private final @Nullable @LensCategory Integer mLensCategory;

    CameraSelector(@NonNull LinkedHashSet<CameraFilter> cameraFilterSet,
            @Nullable String physicalCameraId) {
        this(cameraFilterSet, physicalCameraId, null);
    }

    CameraSelector(@NonNull LinkedHashSet<CameraFilter> cameraFilterSet,
            @Nullable String physicalCameraId,
            @Nullable @LensCategory Integer lensCategory) {
        mCameraFilterSet = cameraFilterSet;
        mPhysicalCameraId = physicalCameraId;
        mLensCategory = lensCategory;
    }

    /**
     * Selects the first camera that filtered by the {@link CameraFilter}s assigned to this
     * {@link CameraSelector}.
     *
     * <p>When filtering with {@link CameraFilter}, the output set must be contained in the input
     * set, otherwise an {@link IllegalArgumentException} will be thrown.
     *
     * @param cameras The camera set being filtered.
     * @return The first camera filtered.
     * @throws IllegalArgumentException If there's no available camera after filtering or the
     * filtered cameras aren't contained in the input set.
     */
    @RestrictTo(Scope.LIBRARY_GROUP)
    public @NonNull CameraInternal select(@NonNull LinkedHashSet<CameraInternal> cameras) {
        Iterator<CameraInternal> cameraInternalIterator = filter(cameras).iterator();
        if (cameraInternalIterator.hasNext()) {
            return cameraInternalIterator.next();
        } else {
            String errorMessage = String.format(
                    "No available camera can be found. %s %s", logCameras(cameras), logSelector());
            throw new IllegalArgumentException(errorMessage);
        }
    }

    private String logCameras(@NonNull Set<CameraInternal> cameras) {
        StringBuilder sb = new StringBuilder();
        sb.append("Cams:").append(cameras.size());
        for (CameraInternal camera : cameras) {
            CameraInfoInternal info = camera.getCameraInfoInternal();
            sb.append(String.format(" Id:%s  Lens:%s", info.getCameraId(), info.getLensFacing()));
        }
        return sb.toString();
    }

    private String logSelector() {
        StringBuilder sb = new StringBuilder();
        sb.append(
                String.format("PhyId:%s  LensCategory:%s  Filters:%s",
                        mPhysicalCameraId, mLensCategory, mCameraFilterSet.size()));
        for (CameraFilter filter : mCameraFilterSet) {
            sb.append(" Id:").append(filter.getIdentifier());
            if (filter instanceof LensFacingCameraFilter) {
                sb.append(" LensFilter:").append(
                        ((LensFacingCameraFilter) filter).getLensFacing());
            }
        }
        return sb.toString();
    }

    /**
     * Filters the input {@link CameraInfo}s using the {@link CameraFilter}s assigned to the
     * selector.
     *
     * <p>If the {@link CameraFilter}s assigned to this selector produce a camera info that
     * is not part of the input list, the output list will be empty.
     *
     * <p>An example use case for using this function is when you want to get all
     * {@link CameraInfo}s for all available back facing cameras.
     * <pre>
     * eg.
     * {@code
     * CameraInfo defaultBackCameraInfo = null;
     * CameraSelector selector = new CameraSelector.Builder()
     *      .requireLensFacing(LENS_FACING_BACK).build();
     * List<CameraInfo> cameraInfos = selector.filter(cameraProvider.getAvailableCameraInfos());
     * }
     * </pre>
     *
     * @param cameraInfos The camera infos list being filtered.
     * @return The remaining list of camera infos.
     * @throws UnsupportedOperationException If the {@link CameraFilter}s assigned to the selector
     * try to modify the input camera infos list.
     * @throws IllegalArgumentException If the device cannot return the necessary information for
     * filtering, it will throw this exception.
     */
    public @NonNull List<CameraInfo> filter(@NonNull List<CameraInfo> cameraInfos) {
        List<CameraInfo> output = new ArrayList<>(cameraInfos);
        for (CameraFilter filter : mCameraFilterSet) {
            output = filter.filter(Collections.unmodifiableList(output));
        }

        output.retainAll(cameraInfos);
        return output;
    }

    /**
     * Filters the input cameras using the {@link CameraFilter} assigned to the selector.
     *
     * <p>The cameras filtered must be contained in the input set. Otherwise, it will throw an
     * exception.
     *
     * @param cameras The camera set being filtered.
     * @return The remaining set of cameras.
     *
     */
    @RestrictTo(Scope.LIBRARY_GROUP)
    public @NonNull LinkedHashSet<CameraInternal> filter(
            @NonNull LinkedHashSet<CameraInternal> cameras) {
        List<CameraInfo> input = new ArrayList<>();
        for (CameraInternal camera : cameras) {
            input.add(camera.getCameraInfo());
        }

        List<CameraInfo> result = filter(input);

        LinkedHashSet<CameraInternal> output = new LinkedHashSet<>();
        for (CameraInternal camera : cameras) {
            if (result.contains(camera.getCameraInfo())) {
                output.add(camera);
            }
        }

        return output;
    }

    /**
     * Gets the set of {@link CameraFilter} assigned to this camera selector.
     */
    @RestrictTo(Scope.LIBRARY_GROUP)
    public @NonNull LinkedHashSet<CameraFilter> getCameraFilterSet() {
        return mCameraFilterSet;
    }

    /**
     * Returns a single lens facing from this camera selector, or null if lens facing has not
     * been set.
     *
     * @return The lens facing.
     * @throws IllegalStateException If a single lens facing cannot be resolved, such as if
     * multiple conflicting lens facing requirements exist in this camera selector.
     */
    @RestrictTo(Scope.LIBRARY_GROUP)
    public @Nullable Integer getLensFacing() {
        Integer currentLensFacing = null;
        for (CameraFilter filter : mCameraFilterSet) {
            if (filter instanceof LensFacingCameraFilter) {
                Integer newLensFacing = ((LensFacingCameraFilter) filter).getLensFacing();
                if (currentLensFacing == null) {
                    currentLensFacing = newLensFacing;
                } else if (!currentLensFacing.equals(newLensFacing)) {
                    // TODO(b/122975195): Now we assume the lens facing of a camera is either
                    //  FRONT or BACK, so if there's conflicting lens facings set, throws an
                    //  exception. It needs to be revisited if we have a third lens facing enum
                    //  in the future.
                    throw new IllegalStateException(
                            "Multiple conflicting lens facing requirements exist.");
                }
            }
        }

        return currentLensFacing;
    }

    /**
     * Returns the physical camera id.
     *
     * <p>If physical camera id is not set via {@link Builder#setPhysicalCameraId(String)},
     * it will return {@code null}.
     *
     * @return Physical camera id.
     * @see Builder#setPhysicalCameraId(String)
     */
    public @Nullable String getPhysicalCameraId() {
        return mPhysicalCameraId;
    }

    /**
     * Returns the requested lens category.
     *
     * <p>If lens category is not set via {@link Builder#setLensCategory(int)},
     * it will return {@code null}.
     *
     * @return Lens category, or {@code null} if unset.
     * @see Builder#setLensCategory(int)
     */
    // TODO: b/530043225 - Make this public in next alpha
    @RestrictTo(Scope.LIBRARY_GROUP)
    public @Nullable @LensCategory Integer getLensCategory() {
        return mLensCategory;
    }

    /**
     * Creates a {@link CameraSelector} that specifically targets the camera(s)
     * represented by the given {@link CameraIdentifier}s.
     *
     * <p>When multiple identifiers are provided, they are treated as a prioritized list.
     * CameraX will attempt to select and bind the camera for the first identifier. If that
     * camera is not available, it will attempt to use the second, and so on.
     *
     * @param cameraIdentifiers A varargs array of one or more non-null {@link CameraIdentifier}s.
     * @return A non-null {@link CameraSelector} configured to select one of the specific cameras.
     * @throws IllegalArgumentException if no identifiers are provided.
     */
    @NonNull
    public static CameraSelector of(@NonNull CameraIdentifier @NonNull ... cameraIdentifiers) {
        if (cameraIdentifiers == null || cameraIdentifiers.length == 0) {
            throw new IllegalArgumentException("At least one CameraIdentifier must be provided.");
        }

        // The core of the implementation is to add a custom CameraFilter.
        Builder builder = new Builder();

        // This filter is responsible for matching and prioritizing the given identifiers.
        builder.addCameraFilter(availableCameras -> {
            List<CameraInfo> result = new ArrayList<>();
            Set<CameraIdentifier> seenIdentifiers = new HashSet<>();

            // 1. Iterate through the user-provided identifiers IN ORDER to respect priority.
            for (CameraIdentifier priorityId : cameraIdentifiers) {
                // 2. Iterate through all available cameras to find a match.
                for (CameraInfo cameraInfo : availableCameras) {
                    // 3. If a match is found...
                    if (Objects.equals(cameraInfo.getCameraIdentifier(), priorityId)) {
                        if (!seenIdentifiers.contains(priorityId)) {
                            result.add(cameraInfo);
                            seenIdentifiers.add(priorityId);
                            break;
                        }
                    }
                }
            }
            // The returned list is now filtered and sorted according to the input priority.
            return result;
        });

        return builder.build();
    }

    /** Builder for a {@link CameraSelector}. */
    public static final class Builder {
        private final @NonNull LinkedHashSet<CameraFilter> mCameraFilterSet;

        private @Nullable String mPhysicalCameraId;

        private @Nullable @LensCategory Integer mLensCategory;

        public Builder() {
            mCameraFilterSet = new LinkedHashSet<>();
        }

        private Builder(@NonNull LinkedHashSet<CameraFilter> cameraFilterSet) {
            mCameraFilterSet = new LinkedHashSet<>(cameraFilterSet);
        }

        /**
         * Requires a camera with the specified lens facing.
         *
         * <p>Valid values for lens facing are {@link CameraSelector#LENS_FACING_FRONT},
         * {@link CameraSelector#LENS_FACING_BACK} and
         * {@link CameraSelector#LENS_FACING_EXTERNAL}. However, requiring
         * {@link CameraSelector#LENS_FACING_EXTERNAL} is currently experimental and may produce
         * unexpected behaviors.
         *
         * <p>If lens facing is already set, this will add extra requirement for lens facing
         * instead of replacing the previous setting.
         *
         * @param lensFacing The lens facing for selecting cameras with.
         * @return This builder.
         */
        public @NonNull Builder requireLensFacing(@LensFacing int lensFacing) {
            Preconditions.checkState(lensFacing != LENS_FACING_UNKNOWN, "The specified lens "
                    + "facing is invalid.");
            mCameraFilterSet.add(new LensFacingCameraFilter(lensFacing));
            return this;
        }

        /**
         * Adds a {@link CameraFilter} to the current set of filters. It can be used to select a
         * specific camera based on customized criteria like Camera2 characteristics.
         *
         * <p>Multiple filters can be added. All filters will be applied by the order they were
         * added when the {@link CameraSelector} is used, and the first camera output from the
         * filters will be selected.
         *
         * @param cameraFilter The {@link CameraFilter} for selecting cameras with.
         * @return This builder.
         */
        public @NonNull Builder addCameraFilter(@NonNull CameraFilter cameraFilter) {
            mCameraFilterSet.add(cameraFilter);
            return this;
        }

        /**
         * Generates a Builder from another CameraSelector object.
         *
         * @param cameraSelector An existing CameraSelector.
         * @return The new Builder.
         */
        @RestrictTo(Scope.LIBRARY_GROUP)
        public static @NonNull Builder fromSelector(@NonNull CameraSelector cameraSelector) {
            CameraSelector.Builder builder = new CameraSelector.Builder(
                    cameraSelector.getCameraFilterSet());
            String physicalCameraId = cameraSelector.getPhysicalCameraId();
            if (physicalCameraId != null) {
                builder.setPhysicalCameraId(physicalCameraId);
            }
            Integer lensCategory = cameraSelector.getLensCategory();
            if (lensCategory != null) {
                builder.setLensCategory(lensCategory);
            }
            return builder;
        }

        /**
         * Sets the physical camera id.
         *
         * <p>A logical camera is a grouping of two or more of those physical cameras.
         * See <a href="https://developer.android.com/media/camera/camera2/multi-camera">Multi-camera API</a>
         *
         * <p>If we want to open one physical camera, for example ultra wide, we just need to set
         * physical camera id in {@link CameraSelector} and bind to lifecycle. All CameraX features
         * will work normally when only a single physical camera is used.
         *
         * <p>If we want to open multiple physical cameras, we need to have multiple
         * {@link CameraSelector}s and set physical camera id on each, then bind to lifecycle with
         * the {@link CameraSelector}s. Internally each physical camera id will be set on
         * {@link UseCase}, for example, {@link Preview} and call
         * {@link android.hardware.camera2.params.OutputConfiguration#setPhysicalCameraId(String)}.
         *
         * <p>Currently only two physical cameras for the same logical camera id are allowed
         * and the device needs to support physical cameras by checking
         * {@link CameraInfo#isLogicalMultiCameraSupported()}. In addition, there is no guarantee
         * or API to query whether the device supports multiple physical camera opening or not.
         * Internally the library checks
         * {@link android.hardware.camera2.CameraDevice#isSessionConfigurationSupported(SessionConfiguration)},
         * if the device does not support the multiple physical camera configuration,
         * {@link IllegalArgumentException} will be thrown when binding to lifecycle.
         *
         * <p>Setting both a physical camera ID via {@link #setPhysicalCameraId(String)} and a lens
         * category via {@link #setLensCategory(int)} on the same builder will cause
         * {@link #build()} to throw an {@link IllegalArgumentException}.
         *
         * @param physicalCameraId Physical camera id.
         * @return this builder.
         */
        public @NonNull Builder setPhysicalCameraId(@NonNull String physicalCameraId) {
            mPhysicalCameraId = physicalCameraId;
            return this;
        }

        /**
         * Requests a specific optical lens category for camera selection.
         *
         * <p>If this method is not called, no lens category requirement is applied during
         * camera selection.
         *
         * <p>Setting both a physical camera ID via {@link #setPhysicalCameraId(String)} and a lens
         * category via {@link #setLensCategory(int)} on the same builder will cause
         * {@link #build()} to throw an {@link IllegalArgumentException}.
         *
         * @param category The desired {@link LensCategory}.
         * @return This builder.
         */
        // TODO: b/530043225 - Make this public in next alpha
        @RestrictTo(Scope.LIBRARY_GROUP)
        public @NonNull Builder setLensCategory(@LensCategory int category) {
            mLensCategory = category;
            return this;
        }

        /** Builds the {@link CameraSelector}. */
        public @NonNull CameraSelector build() {
            Preconditions.checkArgument(
                    !(mPhysicalCameraId != null && mLensCategory != null),
                    "Cannot set both physical camera ID and lens category.");
            return new CameraSelector(mCameraFilterSet, mPhysicalCameraId, mLensCategory);
        }
    }

    /**
     * The direction the camera faces relative to device screen.
     */
    @Target({TYPE, TYPE_USE, FIELD, PARAMETER, LOCAL_VARIABLE})
    @OptIn(markerClass = ExperimentalLensFacing.class)
    @IntDef({LENS_FACING_UNKNOWN, LENS_FACING_FRONT, LENS_FACING_BACK, LENS_FACING_EXTERNAL})
    @Retention(RetentionPolicy.SOURCE)
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public @interface LensFacing {
    }

    /**
     * The category of the lens based on optical capabilities and focal length domains.
     */
    @Target({TYPE, TYPE_USE, FIELD, PARAMETER, LOCAL_VARIABLE})
    @IntDef({
            LENS_CATEGORY_ULTRA_WIDE,
            LENS_CATEGORY_DEFAULT,
            LENS_CATEGORY_TELEPHOTO,
            LENS_CATEGORY_WIDEST_FOV,
            LENS_CATEGORY_NARROWEST_FOV
    })
    @Retention(RetentionPolicy.SOURCE)
    @RestrictTo(Scope.LIBRARY_GROUP)
    public @interface LensCategory {
    }
}
