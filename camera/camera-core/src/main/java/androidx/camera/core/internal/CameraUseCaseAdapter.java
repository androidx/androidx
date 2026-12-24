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

package androidx.camera.core.internal;

import static androidx.camera.core.CameraEffect.IMAGE_CAPTURE;
import static androidx.camera.core.CameraEffect.PREVIEW;
import static androidx.camera.core.CameraEffect.VIDEO_CAPTURE;
import static androidx.camera.core.DynamicRange.BIT_DEPTH_10_BIT;
import static androidx.camera.core.DynamicRange.ENCODING_SDR;
import static androidx.camera.core.DynamicRange.ENCODING_UNSPECIFIED;
import static androidx.camera.core.ImageCapture.OUTPUT_FORMAT_JPEG_ULTRA_HDR;
import static androidx.camera.core.ImageCapture.OUTPUT_FORMAT_RAW;
import static androidx.camera.core.ImageCapture.OUTPUT_FORMAT_RAW_JPEG;
import static androidx.camera.core.impl.ImageCaptureConfig.OPTION_OUTPUT_FORMAT;
import static androidx.camera.core.impl.ImageOutputConfig.OPTION_RESOLUTION_SELECTOR;
import static androidx.camera.core.impl.ImageOutputConfig.OPTION_TARGET_ASPECT_RATIO;
import static androidx.camera.core.impl.SessionConfig.SESSION_TYPE_HIGH_SPEED;
import static androidx.camera.core.impl.SessionConfig.SESSION_TYPE_REGULAR;
import static androidx.camera.core.impl.StreamSpec.FRAME_RATE_RANGE_UNSPECIFIED;
import static androidx.camera.core.impl.UseCaseConfig.OPTION_COLOR_SPACE;
import static androidx.camera.core.impl.UseCaseConfig.OPTION_EFFECT_RESOLUTION_VALIDATOR;
import static androidx.camera.core.impl.UseCaseConfig.OPTION_IS_STRICT_FRAME_RATE_REQUIRED;
import static androidx.camera.core.impl.UseCaseConfig.OPTION_SESSION_TYPE;
import static androidx.camera.core.impl.UseCaseConfig.OPTION_TARGET_FRAME_RATE;
import static androidx.camera.core.streamsharing.StreamSharing.isStreamSharing;
import static androidx.core.util.Preconditions.checkArgument;
import static androidx.core.util.Preconditions.checkNotNull;
import static androidx.core.util.Preconditions.checkState;

import static java.util.Collections.emptyList;
import static java.util.Objects.requireNonNull;

import android.graphics.Matrix;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.SurfaceTexture;
import android.os.Build;
import android.util.Range;
import android.util.Size;
import android.view.Surface;

import androidx.annotation.GuardedBy;
import androidx.annotation.VisibleForTesting;
import androidx.camera.core.AspectRatio;
import androidx.camera.core.Camera;
import androidx.camera.core.CameraControl;
import androidx.camera.core.CameraEffect;
import androidx.camera.core.CameraIdentifier;
import androidx.camera.core.CameraInfo;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.ColorSpace;
import androidx.camera.core.CompositionSettings;
import androidx.camera.core.DynamicRange;
import androidx.camera.core.ImageCapture;
import androidx.camera.core.Logger;
import androidx.camera.core.Preview;
import androidx.camera.core.UseCase;
import androidx.camera.core.ViewPort;
import androidx.camera.core.concurrent.CameraCoordinator;
import androidx.camera.core.featuregroup.GroupableFeature;
import androidx.camera.core.featuregroup.impl.ResolvedFeatureGroup;
import androidx.camera.core.impl.AdapterCameraControl;
import androidx.camera.core.impl.AdapterCameraInfo;
import androidx.camera.core.impl.AdapterCameraInternal;
import androidx.camera.core.impl.CameraConfig;
import androidx.camera.core.impl.CameraConfigs;
import androidx.camera.core.impl.CameraControlInternal;
import androidx.camera.core.impl.CameraInternal;
import androidx.camera.core.impl.CameraMode;
import androidx.camera.core.impl.CaptureConfig;
import androidx.camera.core.impl.Config;
import androidx.camera.core.impl.DeferrableSurface;
import androidx.camera.core.impl.MutableOptionsBundle;
import androidx.camera.core.impl.StreamSpec;
import androidx.camera.core.impl.UseCaseConfig;
import androidx.camera.core.impl.UseCaseConfigFactory;
import androidx.camera.core.impl.stabilization.StabilizationMode;
import androidx.camera.core.impl.utils.UseCaseUtil;
import androidx.camera.core.impl.utils.executor.CameraXExecutors;
import androidx.camera.core.impl.utils.futures.Futures;
import androidx.camera.core.internal.compat.quirk.DeviceQuirks;
import androidx.camera.core.internal.compat.quirk.FastSessionSwitchDisablerQuirk;
import androidx.camera.core.internal.compat.workaround.HdrVideoAspectRatioWorkaround;
import androidx.camera.core.internal.compat.workaround.StreamSharingForceEnabler;
import androidx.camera.core.internal.compat.workaround.VideoEncoderSurfaceWithYuvStreamWorkaround;
import androidx.camera.core.resolutionselector.AspectRatioStrategy;
import androidx.camera.core.resolutionselector.ResolutionSelector;
import androidx.camera.core.streamsharing.StreamSharing;
import androidx.core.util.Preconditions;
import androidx.core.util.Predicate;

import com.google.common.util.concurrent.ListenableFuture;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;

/**
 * A {@link CameraInternal} adapter which checks that the UseCases to make sure that the resolutions
 * and image formats can be supported.
 */
public final class CameraUseCaseAdapter implements Camera {
    private final @NonNull AdapterCameraInternal mCameraInternal;
    private final @Nullable AdapterCameraInternal mSecondaryCameraInternal;
    private final UseCaseConfigFactory mUseCaseConfigFactory;

    private static final String TAG = "CameraUseCaseAdapter";

    private final CameraIdentifier mCameraIdentifier;

    // UseCases from the app. This does not include internal UseCases created by CameraX.
    @GuardedBy("mLock")
    private final List<UseCase> mAppUseCases = new ArrayList<>();
    // UseCases sent to the camera including internal UseCases created by CameraX.
    @GuardedBy("mLock")
    private final List<UseCase> mCameraUseCases = new ArrayList<>();

    @GuardedBy("mLock")
    private final CameraCoordinator mCameraCoordinator;

    @GuardedBy("mLock")
    private @Nullable ViewPort mViewPort;

    @GuardedBy("mLock")
    private @NonNull List<CameraEffect> mEffects = emptyList();

    @GuardedBy("mLock")
    private int mSessionType = SESSION_TYPE_REGULAR;

    @GuardedBy("mLock")
    private @NonNull Range<Integer> mFrameRate = FRAME_RATE_RANGE_UNSPECIFIED;

    @GuardedBy("mLock")
    private @NonNull ColorSpace mColorSpace = ColorSpace.UNSPECIFIED;

    // Additional configs to apply onto the UseCases when added to this Camera
    @GuardedBy("mLock")
    private final @NonNull CameraConfig mCameraConfig;

    private final Object mLock = new Object();

    // This indicates whether or not the UseCases that have been added to this adapter has
    // actually been attached to the CameraInternal instance.
    @GuardedBy("mLock")
    private boolean mAttached = true;

    // This holds the cached Interop config from CameraControlInternal.
    @GuardedBy("mLock")
    private Config mInteropConfig = null;

    // This holds the session Interop config from public SessionConfig.
    @GuardedBy("mLock")
    private Config mSessionInteropConfig = null;

    // This holds the bound non-legacy SessionConfig for dynamic UseCase switching.
    @GuardedBy("mLock")
    private androidx.camera.core.@Nullable SessionConfig mBoundSessionConfig = null;

    // The currently enabled app UseCases for dynamic UseCase switching, or null if dynamic
    // switching has not been activated for the current session.
    @GuardedBy("mLock")
    private @Nullable List<UseCase> mEnabledUseCases = null;

    // The placeholder UseCase created to meet combination criteria for Extensions. e.g. When
    // Extensions require both Preview and ImageCapture and app only provides one of them,
    // CameraX will create the other and track it with this variable.
    @GuardedBy("mLock")
    private @Nullable UseCase mPlaceholderForExtensions;
    // Current StreamSharing parent UseCase if exists.
    @GuardedBy("mLock")
    private @Nullable StreamSharing mStreamSharing;

    private @NonNull CompositionSettings mCompositionSettings;
    private @NonNull CompositionSettings mSecondaryCompositionSettings;
    private final StreamSharingForceEnabler mStreamSharingForceEnabler =
            new StreamSharingForceEnabler();
    private final StreamSpecsCalculator mStreamSpecsCalculator;

    /**
     * Creates a new {@link CameraUseCaseAdapter} instance.
     *
     * @param camera               The camera that is wrapped.
     * @param cameraCoordinator    Camera coordinator that exposes concurrent camera mode.
     * @param useCaseConfigFactory UseCase config factory that exposes configuration for
     *                             each UseCase.
     */
    @VisibleForTesting
    public CameraUseCaseAdapter(@NonNull CameraInternal camera,
            @NonNull CameraCoordinator cameraCoordinator,
            @NonNull StreamSpecsCalculator streamSpecsCalculator,
            @NonNull UseCaseConfigFactory useCaseConfigFactory) {
        this(camera,
                null,
                new AdapterCameraInfo(camera.getCameraInfoInternal(),
                        CameraConfigs.defaultConfig()),
                null,
                CompositionSettings.DEFAULT,
                CompositionSettings.DEFAULT,
                cameraCoordinator,
                streamSpecsCalculator,
                useCaseConfigFactory);
    }

    /**
     * Creates a new {@link CameraUseCaseAdapter} instance.
     *
     * @param camera                     The camera that is wrapped.
     * @param secondaryCamera            The secondary camera that is wrapped.
     * @param adapterCameraInfo       The {@link AdapterCameraInfo} that contains the extra
     *                                   information to configure the {@link CameraInternal} when
     *                                   attaching the uses cases of this adapter to the camera.
     * @param secondaryAdapterCameraInfo The {@link AdapterCameraInfo} of secondary camera.
     * @param compositionSettings        The composition settings that will be used to configure the
     *                                   camera.
     * @param secondaryCompositionSettings  The composition settings that will be used to configure
     *                                      the secondary camera.
     * @param cameraCoordinator          Camera coordinator that exposes concurrent camera mode.
     * @param streamSpecsCalculator      A class that calculates the suggested stream specs for
     *                                   a given combination of use cases and other settings.
     * @param useCaseConfigFactory       UseCase config factory that exposes configuration for
     *                                   each UseCase.
     */
    public CameraUseCaseAdapter(
            @NonNull CameraInternal camera,
            @Nullable CameraInternal secondaryCamera,
            @NonNull AdapterCameraInfo adapterCameraInfo,
            @Nullable AdapterCameraInfo secondaryAdapterCameraInfo,
            @NonNull CompositionSettings compositionSettings,
            @NonNull CompositionSettings secondaryCompositionSettings,
            @NonNull CameraCoordinator cameraCoordinator,
            @NonNull StreamSpecsCalculator streamSpecsCalculator,
            @NonNull UseCaseConfigFactory useCaseConfigFactory) {
        mCameraConfig = adapterCameraInfo.getCameraConfig();
        mCameraInternal = new AdapterCameraInternal(camera, adapterCameraInfo);
        ((AdapterCameraControl) mCameraInternal.getCameraControlInternal())
                .setEnabledUseCasesHandler(new AdapterCameraControl.EnabledUseCasesHandler() {
                    @Override
                    public @NonNull ListenableFuture<Void> setEnabledUseCasesAsync(
                            @NonNull List<UseCase> useCases) {
                        return CameraUseCaseAdapter.this.setEnabledUseCasesAsync(useCases);
                    }

                    @Override
                    public boolean areCaptureRequestsEnabled(
                            @NonNull List<CaptureConfig> captureConfigs) {
                        return CameraUseCaseAdapter.this.areCaptureRequestsEnabled(captureConfigs);
                    }
                });
        if (secondaryCamera != null && secondaryAdapterCameraInfo != null) {
            mSecondaryCameraInternal = new AdapterCameraInternal(secondaryCamera,
                    secondaryAdapterCameraInfo);
        } else {
            mSecondaryCameraInternal = null;
        }
        mCompositionSettings = compositionSettings;
        mSecondaryCompositionSettings = secondaryCompositionSettings;
        mCameraCoordinator = cameraCoordinator;
        mUseCaseConfigFactory = useCaseConfigFactory;
        mCameraIdentifier = CameraIdentifier.Factory.fromAdapterInfos(adapterCameraInfo,
                secondaryAdapterCameraInfo);
        mStreamSpecsCalculator = streamSpecsCalculator;
    }

    public @NonNull CameraIdentifier getAdapterIdentifier() {
        return mCameraIdentifier;
    }

    /**
     * Updates the composition settings.
     *
     * @throws IllegalStateException if the camera is not in concurrent camera composition mode.
     * @throws IllegalArgumentException if the size of the composition settings list does not
     *                                  match the number of cameras bound.
     */
    @Override
    public void setCompositionSettings(
            @NonNull List<CompositionSettings> compositionSettings) {
        synchronized (mLock) {
            if (mSecondaryCameraInternal == null || mStreamSharing == null) {
                throw new IllegalStateException("The camera is not in concurrent camera "
                        + "composition mode.");
            }
            Preconditions.checkArgument(compositionSettings.size() == 2,
                    "CompositionSettings list size should be 2.");
            mCompositionSettings = compositionSettings.get(0);
            mSecondaryCompositionSettings = compositionSettings.get(1);
            mStreamSharing.updateCompositionSettings(
                    mCompositionSettings, mSecondaryCompositionSettings);
        }
    }

    /**
     * Returns true if the {@link CameraUseCaseAdapter} is an equivalent camera.
     */
    public boolean isEquivalent(@NonNull CameraUseCaseAdapter cameraUseCaseAdapter) {
        return getAdapterIdentifier().equals(cameraUseCaseAdapter.getAdapterIdentifier());
    }

    /**
     * Returns the {@link CompositionSettings}.
     */
    @VisibleForTesting
    public @NonNull List<CompositionSettings> getCompositionSettings() {
        synchronized (mLock) {
            return Arrays.asList(mCompositionSettings, mSecondaryCompositionSettings);
        }
    }

    /**
     * Sets the viewport that will be used for the {@link UseCase} attached to the camera.
     */
    public void setViewPort(@Nullable ViewPort viewPort) {
        synchronized (mLock) {
            mViewPort = viewPort;
        }
    }

    /**
     * Sets the effects that will be used for the {@link UseCase} attached to the camera.
     */
    public void setEffects(@NonNull List<CameraEffect> effects) {
        synchronized (mLock) {
            mEffects = effects;
        }
    }

    /**
     * Sets the session interop config that will be applied to the camera session.
     */
    public void setSessionInteropConfig(@Nullable Config config) {
        synchronized (mLock) {
            mSessionInteropConfig = config;
        }
    }

    /**
     * Gets the {@link ViewPort} that is attached to the camera.
     */
    @Nullable
    public ViewPort getViewPort() {
        synchronized (mLock) {
            return mViewPort;
        }
    }

    /**
     * Gets the {@link CameraEffect}s that are attached to the camera.
     */
    @NonNull
    public List<CameraEffect> getEffects() {
        synchronized (mLock) {
            return mEffects;
        }
    }

    /**
     * Sets the session type.
     */
    public void setSessionType(int sessionType) {
        synchronized (mLock) {
            mSessionType = sessionType;
        }
    }


    /**
     * Gets the session type.
     */
    public int getSessionType() {
        synchronized (mLock) {
            return mSessionType;
        }
    }

    /**
     * Sets the frame rate that will be used for the {@link UseCase} attached to the camera.
     */
    public void setFrameRate(@NonNull Range<Integer> frameRate) {
        synchronized (mLock) {
            mFrameRate = frameRate;
        }
    }


    /**
     * Gets the frame rate.
     */
    @NonNull
    public Range<Integer> getFrameRate() {
        synchronized (mLock) {
            return mFrameRate;
        }
    }

    /**
     * Sets the {@link ColorSpace} that will be used for the camera session.
     */
    public void setColorSpace(@NonNull ColorSpace colorSpace) {
        synchronized (mLock) {
            mColorSpace = colorSpace;
        }
    }

    /**
     * Gets the {@link ColorSpace} configured on this adapter.
     */
    public @NonNull ColorSpace getColorSpace() {
        synchronized (mLock) {
            return mColorSpace;
        }
    }

    /**
     * Add the specified collection of {@link UseCase} to the adapter with dual camera support.
     *
     * @throws CameraException Thrown if the combination of newly added UseCases and the
     *                         currently added UseCases exceed the capability of the camera.
     */
    public void addUseCases(@NonNull Collection<UseCase> appUseCasesToAdd) throws CameraException {
        addUseCases(appUseCasesToAdd, /* featureGroup = */ null);
    }

    /**
     * Add the specified collection of {@link UseCase} to the adapter with dual camera support and
     * a feature group.
     *
     * <p> If a non-null feature group is set, the features are set to all the use cases, not
     * only the new use cases. This ensures that all use case configs are updated with the correct
     * feature group-related values and there's no inconsistency among the use cases. On the
     * other hand, a null feature group represents that the feature group API is not
     * being used and all use cases should be updated accordingly just-in-case they were not unbound
     * or cleaned up properly before. See {@link UseCase#setFeatureGroup(Set)} for details.
     * Note that the new SessionConfig design prevents mixing use cases with and without feature
     * group, but it's still being handled here to some extent just-in-case.
     *
     * <p> For example, if there were some use cases already added before without a non-null feature
     * group, they also should be using feature group configs if the new use cases are
     * being added with a feature group. Conversely, if the new use cases are being added
     * with a null feature group, all use cases are reset to use configs without using
     * feature group.
     *
     * @param appUseCasesToAdd The use cases an application wants to add.
     * @param featureGroup     A {@link ResolvedFeatureGroup} to use for all the use cases
     *                         after adding these use cases. A null value represents that the
     *                         feature combination API is not being used.
     * @throws CameraException Thrown if the combination of newly added UseCases and the
     *                         currently added UseCases exceed the capability of the camera, or
     *                         if the frame rate is not supported by the camera.
     */
    public void addUseCases(@NonNull Collection<UseCase> appUseCasesToAdd,
            @Nullable ResolvedFeatureGroup featureGroup) throws CameraException {
        Logger.d(TAG, "addUseCases: appUseCasesToAdd = " + appUseCasesToAdd
                + ", featureGroup = " + featureGroup);

        synchronized (mLock) {
            applyCameraConfig();
            Set<UseCase> appUseCases = new LinkedHashSet<>(mAppUseCases);
            appUseCases.addAll(appUseCasesToAdd);

            Map<UseCase, Set<GroupableFeature>> previousFeatureGroupMap =
                    applyFeatureGroup(appUseCases, featureGroup);

            try {
                applyCalculatedUseCaseChanges(calculateAndValidateUseCases(
                        appUseCases,
                        mSecondaryCameraInternal != null,
                        false
                ));
            } catch (IllegalArgumentException e) {
                restoreFeatureGroup(previousFeatureGroupMap);
                throw new CameraException(e);
            }
        }
    }

    /**
     * Simulates to add the specified collection of {@link UseCase} to the adapter with an
     * optional feature group, performing a dry-run to validate the configuration without
     * applying any changes to the camera's active state.
     *
     * <p>This method performs all necessary calculations and validations to determine if the
     * combination of newly added UseCases and the currently active UseCases is supported by the
     * camera. If the combination is not supported, a [CameraException] will be thrown.
     *
     * @param appUseCasesToAdd          The use cases an application wants to add.
     * @param featureGroup              A {@link ResolvedFeatureGroup} to use for all the use cases
     *                                  after adding these use cases. A null value represents
     *                                  that the feature combination API is not being used.
     * @param findSupportedFrameRateRanges whether to find the supported frame rate ranges. If true,
     *                                     the
     *                                   {@link StreamSpecQueryResult#getSupportedFrameRateRanges()}
     *                                     in returned {@link CalculatedUseCaseInfo} will contain
     *                                     the supported frame rate ranges. However, the calculation
     *                                     of {@link StreamSpecQueryResult} will ignore the target
     *                                     frame rate settings in SessionConfig and UseCases. So the
     *                                     flag shouldn't be set for normal flow of adding UseCases.
     * @return the CalculatedUseCaseInfo
     * @throws CameraException Thrown if the combination of newly added UseCases and the
     *                         currently added UseCases exceed the capability of the camera.
     */
    @NonNull
    public CalculatedUseCaseInfo simulateAddUseCases(
            @NonNull Collection<UseCase> appUseCasesToAdd,
            @Nullable ResolvedFeatureGroup featureGroup,
            boolean findSupportedFrameRateRanges)
            throws CameraException {
        Logger.d(TAG, "simulateAddUseCases: appUseCasesToAdd = " + appUseCasesToAdd
                + ", featureGroup = " + featureGroup);

        synchronized (mLock) {
            Set<UseCase> appUseCases = new LinkedHashSet<>(mAppUseCases);
            appUseCases.addAll(appUseCasesToAdd);

            Map<UseCase, Set<GroupableFeature>> previousFeatureGroupMap =
                    applyFeatureGroup(appUseCases, featureGroup);

            try {
                return calculateAndValidateUseCases(
                        appUseCases,
                        mSecondaryCameraInternal != null,
                        findSupportedFrameRateRanges
                );
            } catch (IllegalArgumentException e) {
                throw new CameraException(e);
            } finally {
                restoreFeatureGroup(previousFeatureGroupMap);
            }
        }
    }

    /**
     * Remove the specified collection of {@link UseCase} from the adapter.
     */
    public void removeUseCases(@NonNull Collection<UseCase> useCasesToRemove) {
        synchronized (mLock) {
            clearFeatureGroup(useCasesToRemove);

            Set<UseCase> appUseCases = new LinkedHashSet<>(mAppUseCases);
            appUseCases.removeAll(useCasesToRemove);
            applyCalculatedUseCaseChanges(calculateAndValidateUseCases(
                    appUseCases,
                    mSecondaryCameraInternal != null,
                    /*findSupportedFrameRateRanges=*/false
            ));
        }
    }

    /** Remove all  {@link UseCase} from the adapter. */
    public void removeAllUseCases() {
        synchronized (mLock) {
            removeUseCases(mAppUseCases);
        }
    }

    @GuardedBy("mLock")
    private CalculatedUseCaseInfo calculateAndValidateUseCases(
            @NonNull Collection<UseCase> appUseCases,
            boolean applyStreamSharing,
            boolean findSupportedFrameRateRanges)
            throws IllegalArgumentException {
        checkUnsupportedFeatureCombinationAndThrow(appUseCases);

        // Force enable StreamSharing for Extensions to support VideoCapture. This means that
        // applyStreamSharing is set to true when the use case combination contains
        // VideoCapture and Extensions is enabled.
        if (!applyStreamSharing && shouldForceEnableStreamSharing(appUseCases)) {
            return calculateAndValidateUseCases(appUseCases, /*applyStreamSharing*/true,
                    findSupportedFrameRateRanges);
        }

        // Calculate camera UseCases and keep the result in local variables in case they don't
        // meet the stream combination rules.
        StreamSharing streamSharing = createOrReuseStreamSharing(appUseCases,
                applyStreamSharing);
        if (streamSharing != null
                && hasUltraHighResolutionSensorEnabled(streamSharing.getChildren())) {
            throw new IllegalArgumentException(
                    "Ultra-high-resolution sensor is not supported with StreamSharing.");
        }
        UseCase placeholderForExtensions = calculatePlaceholderForExtensions(appUseCases,
                streamSharing);
        Collection<UseCase> cameraUseCases =
                calculateCameraUseCases(appUseCases, placeholderForExtensions, streamSharing);

        // Calculate the action items.
        List<UseCase> cameraUseCasesToAttach = new ArrayList<>(cameraUseCases);
        cameraUseCasesToAttach.removeAll(mCameraUseCases);
        List<UseCase> cameraUseCasesToKeep = new ArrayList<>(cameraUseCases);
        cameraUseCasesToKeep.retainAll(mCameraUseCases);
        List<UseCase> cameraUseCasesToDetach = new ArrayList<>(mCameraUseCases);
        cameraUseCasesToDetach.removeAll(cameraUseCases);

        // Calculate suggested resolutions. This step throws exception if the camera UseCases
        // fails the supported stream combination rules.
        // Only a color space set explicitly through SessionConfig is plumbed and validated. A
        // Camera2Interop session color space is passed through to the camera unchanged so that
        // existing interop users keep their current behavior.
        ColorSpace effectiveColorSpace = mColorSpace;
        Collection<UseCase> effectCameraUseCases =
                filterOutPlaceholder(cameraUseCases, placeholderForExtensions);
        Map<UseCase, Predicate<Size>> effectResolutionValidators =
                resolveEffectResolutionValidators(mEffects, effectCameraUseCases, appUseCases);
        Map<UseCase, ConfigPair> configs = getConfigs(cameraUseCasesToAttach,
                mCameraConfig.getUseCaseConfigFactory(), mUseCaseConfigFactory,
                mSessionType, mFrameRate, effectResolutionValidators, effectiveColorSpace);

        boolean isFeatureComboInvocation = isFeatureComboInvocation(cameraUseCasesToAttach,
                cameraUseCasesToKeep);

        int cameraMode = getCameraMode(cameraUseCases);
        StreamSpecQueryResult primaryStreamSpecResult;
        StreamSpecQueryResult secondaryStreamSpecResult = null;
        try {
            primaryStreamSpecResult = mStreamSpecsCalculator.calculateSuggestedStreamSpecs(
                    cameraMode,
                    mCameraInternal.getCameraInfoInternal(),
                    /* newUseCases = */ cameraUseCasesToAttach,
                    /* attachedUseCases = */ cameraUseCasesToKeep,
                    mCameraConfig,
                    mSessionType,
                    mFrameRate,
                    isFeatureComboInvocation,
                    findSupportedFrameRateRanges,
                    effectResolutionValidators,
                    effectiveColorSpace);
            if (mSecondaryCameraInternal != null) {
                secondaryStreamSpecResult = mStreamSpecsCalculator.calculateSuggestedStreamSpecs(
                        cameraMode,
                        requireNonNull(mSecondaryCameraInternal).getCameraInfoInternal(),
                        /* newUseCases = */ cameraUseCasesToAttach,
                        /* attachedUseCases = */ cameraUseCasesToKeep,
                        mCameraConfig,
                        mSessionType,
                        mFrameRate,
                        isFeatureComboInvocation,
                        findSupportedFrameRateRanges,
                        effectResolutionValidators,
                        effectiveColorSpace);
            }
            // TODO(b/265704882): enable stream sharing for LEVEL_3 and high preview
            //  resolution. Throw exception here if (applyStreamSharing == false), both video
            //  and preview are used and preview resolution is lower than user configuration.
        } catch (IllegalArgumentException exception) {
            // TODO(b/270187871): instead of catch and retry, we can check UseCase
            //  combination directly with #isUseCasesCombinationSupported(). However
            //  calculateSuggestedStreamSpecs() is currently slow. We will do it after it's
            //  optimized
            if (!applyStreamSharing && isStreamSharingAllowed()) {
                // Try again and see if StreamSharing resolves the issue.
                return calculateAndValidateUseCases(appUseCases, /*applyStreamSharing*/true,
                        findSupportedFrameRateRanges);
            } else {
                // If StreamSharing already on or not enabled, throw exception.
                throw exception;
            }
        }

        applySurfaceProcessingWorkaround(configs, primaryStreamSpecResult.getStreamSpecs());

        return new CalculatedUseCaseInfo(
                appUseCases,
                cameraUseCases,
                cameraUseCasesToAttach,
                cameraUseCasesToKeep,
                cameraUseCasesToDetach,
                streamSharing,
                placeholderForExtensions,
                configs,
                primaryStreamSpecResult,
                secondaryStreamSpecResult,
                cameraMode
        );
    }

    @GuardedBy("mLock")
    private void applyCalculatedUseCaseChanges(@NonNull CalculatedUseCaseInfo info) {
        // Update properties.
        updateViewPortAndSensorToBufferMatrix(
                info.getPrimaryStreamSpecResult().getStreamSpecs(),
                info.getCameraUseCases());
        updateEffects(mEffects,
                filterOutPlaceholder(info.getCameraUseCases(), info.getPlaceholderForExtensions()),
                info.getAppUseCases());
        // Don't retain CameraEffect references in UseCases that are no longer bound.
        for (UseCase useCase : mAppUseCases) {
            if (!info.getAppUseCases().contains(useCase)) {
                useCase.setEffect(null);
            }
        }

        // Detach unused UseCases.
        for (UseCase useCase : info.getCameraUseCasesToDetach()) {
            useCase.unbindFromCamera(mCameraInternal);
        }
        mCameraInternal.detachUseCases(info.getCameraUseCasesToDetach());

        // Detach unused UseCases for secondary camera.
        if (mSecondaryCameraInternal != null) {
            for (UseCase useCase : info.getCameraUseCasesToDetach()) {
                useCase.unbindFromCamera(requireNonNull(mSecondaryCameraInternal));
            }
            requireNonNull(mSecondaryCameraInternal)
                    .detachUseCases(info.getCameraUseCasesToDetach());
        }

        boolean hadAppUseCases = !mAppUseCases.isEmpty();
        if (info.getAppUseCases().isEmpty()) {
            mBoundSessionConfig = null;
            mEnabledUseCases = null;
            mSessionInteropConfig = null;
            mColorSpace = ColorSpace.UNSPECIFIED;
            if (mAttached && hadAppUseCases) {
                syncSessionInteropConfigToCamera();
                syncEnabledUseCasesToCamera(null);
            }
        }

        // Update StreamSpec for UseCases to keep.
        if (info.getCameraUseCasesToDetach().isEmpty()
                || !info.getCameraUseCasesToAttach().isEmpty()) {
            // Skip this when only removing UseCases, because updating SessionConfig then may lead
            // to flickering. When new UseCases are attached (including UseCase swaps such as
            // enabling or disabling StreamSharing), the capture session is reconfigured anyway, so
            // kept UseCases should be updated with newly calculated implementation options (e.g.
            // stream use cases).
            for (UseCase useCase : info.getCameraUseCasesToKeep()) {
                // Assume secondary camera will not have implementation options in dual camera.
                Map<UseCase, StreamSpec> primaryStreamSpecMap =
                        info.getPrimaryStreamSpecResult().getStreamSpecs();
                if (primaryStreamSpecMap.containsKey(useCase)) {
                    StreamSpec newStreamSpec = primaryStreamSpecMap.get(useCase);
                    Config config = requireNonNull(newStreamSpec).getImplementationOptions();
                    if (config != null && hasImplementationOptionChanged(config,
                            useCase.getAttachedStreamSpec())) {
                        useCase.updateSuggestedStreamSpecImplementationOptions(config);
                        if (mAttached) {
                            mCameraInternal.onUseCaseUpdated(useCase);
                            if (mSecondaryCameraInternal != null) {
                                requireNonNull(mSecondaryCameraInternal)
                                        .onUseCaseUpdated(useCase);
                            }
                        }
                    }
                }
            }
        }

        // Attach new UseCases.
        UseCase placeholder = info.getPlaceholderForExtensions();
        if (placeholder instanceof Preview && placeholder != mPlaceholderForExtensions) {
            setPlaceholderSurfaceProvider((Preview) placeholder);
        }
        for (UseCase useCase : info.getCameraUseCasesToAttach()) {
            ConfigPair configPair = requireNonNull(info.getUseCaseConfigs().get(useCase));
            if (mSecondaryCameraInternal != null) {
                useCase.bindToCamera(mCameraInternal,
                        requireNonNull(mSecondaryCameraInternal),
                        configPair.mExtendedConfig,
                        configPair.mCameraConfig);
                useCase.updateSuggestedStreamSpec(Preconditions.checkNotNull(
                                info.getPrimaryStreamSpecResult().getStreamSpecs().get(useCase)),
                        Preconditions.checkNotNull(
                                info.getSecondaryStreamSpecResult()).getStreamSpecs().get(useCase));
            } else {
                useCase.bindToCamera(mCameraInternal,
                        null,
                        configPair.mExtendedConfig,
                        configPair.mCameraConfig);
                useCase.updateSuggestedStreamSpec(Preconditions.checkNotNull(
                                info.getPrimaryStreamSpecResult().getStreamSpecs().get(useCase)),
                        null);
            }
        }
        if (mAttached) {
            if (!info.getCameraUseCases().isEmpty()) {
                syncEnabledUseCasesToCamera(info.getStreamSharing());
            }
            mCameraInternal.attachUseCases(info.getCameraUseCasesToAttach());
            if (mSecondaryCameraInternal != null) {
                requireNonNull(mSecondaryCameraInternal)
                        .attachUseCases(info.getCameraUseCasesToAttach());
            }
        }

        // Once UseCases are detached/attached, notify the camera.
        for (UseCase useCase : info.getCameraUseCasesToAttach()) {
            useCase.notifyState();
        }

        // The changes are successful. Update the states of this class.
        mAppUseCases.clear();
        mAppUseCases.addAll(info.getAppUseCases());
        mCameraUseCases.clear();
        mCameraUseCases.addAll(info.getCameraUseCases());
        mPlaceholderForExtensions = info.getPlaceholderForExtensions();
        mStreamSharing = info.getStreamSharing();
    }

    @GuardedBy("mLock")
    private void applyCameraConfig() {
        mCameraInternal.setExtendedConfig(mCameraConfig);
        if (mSecondaryCameraInternal != null) {
            mSecondaryCameraInternal.setExtendedConfig(mCameraConfig);
        }
    }

    @NonNull
    private static Map<UseCase, Set<GroupableFeature>> applyFeatureGroup(
            @NonNull Collection<UseCase> useCases,
            @Nullable ResolvedFeatureGroup featureGroup) {
        Map<UseCase, Set<GroupableFeature>> previousFeatureComboMap = new HashMap<>();
        for (UseCase useCase : useCases) {
            previousFeatureComboMap.put(useCase, useCase.getFeatureGroup());
            useCase.setFeatureGroup(
                    featureGroup != null ? featureGroup.getFeatures() : null);
        }
        return previousFeatureComboMap;
    }

    private static void restoreFeatureGroup(
            Map<UseCase, @Nullable Set<@NonNull GroupableFeature>> previousFeatureComboMap) {
        for (Map.Entry<UseCase, Set<GroupableFeature>> entry : previousFeatureComboMap.entrySet()) {
            entry.getKey().setFeatureGroup(entry.getValue());
        }
    }

    private static void clearFeatureGroup(@NonNull Collection<UseCase> useCases) {
        for (UseCase useCase : useCases) {
            useCase.setFeatureGroup(null);
        }
    }

    @SafeVarargs
    private static boolean isFeatureComboInvocation(
            @NonNull Collection<@NonNull UseCase>... useCaseCollections) {
        boolean isFeatureComboInvocation = false;

        for (Collection<UseCase> useCases : useCaseCollections) {
            for (UseCase useCase : useCases) {
                if (useCase.getFeatureGroup() != null) {
                    isFeatureComboInvocation = true;
                    break;
                }
            }

            if (isFeatureComboInvocation) {
                break;
            }
        }

        return isFeatureComboInvocation;
    }

    /**
     * Checks if StreamSharing is allowed under the current configuration.
     *
     * <p>StreamSharing is only allowed when the following conditions are met:
     * <ul>
     * <li>When extension is not enabled.</li>
     * <li>When concurrent camera v2(Same Preview/VideoCapture) is not enabled.</li>
     * <li>When high-speed session is not enabled.</li>
     * </ul>
     */
    @GuardedBy("mLock")
    private boolean isStreamSharingAllowed() {
        return !hasExtension()
                && mSecondaryCameraInternal == null
                && mSessionType != SESSION_TYPE_HIGH_SPEED;
    }

    /**
     * Force enables surface processing in the camera default configs of the use cases that need
     * it after their stream specs are decided.
     */
    private void applySurfaceProcessingWorkaround(@NonNull Map<UseCase, ConfigPair> configs,
            @NonNull Map<UseCase, StreamSpec> streamSpecs) {
        for (Map.Entry<UseCase, ConfigPair> entry : configs.entrySet()) {
            UseCase useCase = entry.getKey();
            if (!HdrVideoAspectRatioWorkaround.shouldForceEnableSurfaceProcessing(useCase,
                    streamSpecs)
                    && !VideoEncoderSurfaceWithYuvStreamWorkaround
                    .shouldForceEnableSurfaceProcessing(useCase, streamSpecs)) {
                continue;
            }
            ConfigPair configPair = entry.getValue();
            MutableOptionsBundle cameraConfig = configPair.mCameraConfig != null
                    ? MutableOptionsBundle.from(configPair.mCameraConfig)
                    : MutableOptionsBundle.create();
            HdrVideoAspectRatioWorkaround.applySurfaceProcessingToVideoDefaultConfig(cameraConfig);
            configPair.mCameraConfig = useCase.getUseCaseConfigBuilder(
                    cameraConfig).getUseCaseConfig();
        }
    }

    private boolean shouldForceEnableStreamSharing(@NonNull Collection<UseCase> appUseCases) {
        if (hasExtension() && UseCaseUtil.containsVideoCapture(appUseCases)) {
            return true;
        }

        return mStreamSharingForceEnabler.shouldForceEnableStreamSharing(
                mCameraInternal.getCameraInfoInternal().getCameraId(), appUseCases);
    }

    /**
     * Returns true if the given new implementation options differ from the implementation options
     * of the currently attached StreamSpec, i.e. any option was added, removed or changed.
     */
    private static boolean hasImplementationOptionChanged(
            @NonNull Config newStreamSpecOptions, @Nullable StreamSpec attachedStreamSpec) {
        if (attachedStreamSpec == null) {
            return false;
        }
        Config attachedStreamSpecOptions = attachedStreamSpec.getImplementationOptions();
        if (attachedStreamSpecOptions == null) {
            return !newStreamSpecOptions.listOptions().isEmpty();
        }
        if (newStreamSpecOptions.listOptions().size()
                != attachedStreamSpecOptions.listOptions().size()) {
            return true;
        }
        for (Config.Option<?> newOption : newStreamSpecOptions.listOptions()) {
            if (!attachedStreamSpecOptions.containsOption(newOption)
                    || !Objects.equals(attachedStreamSpecOptions.retrieveOption(newOption),
                    newStreamSpecOptions.retrieveOption(newOption))) {
                return true;
            }
        }
        return false;
    }

    @CameraMode.Mode
    private int getCameraMode(@NonNull Collection<UseCase> useCases) {
        synchronized (mLock) {
            if (mCameraCoordinator.getCameraOperatingMode()
                    == CameraCoordinator.CAMERA_OPERATING_MODE_CONCURRENT) {
                return CameraMode.CONCURRENT_CAMERA;
            }
            if (hasUltraHighResolutionSensorEnabled(useCases)) {
                return CameraMode.ULTRA_HIGH_RESOLUTION_CAMERA;
            }
        }

        return CameraMode.DEFAULT;
    }

    @GuardedBy("mLock")
    private void checkUltraHighResolutionConstraintsAndThrow(
            @NonNull Collection<UseCase> useCases) {
        if (!hasUltraHighResolutionSensorEnabled(useCases)) {
            return;
        }
        if (mCameraCoordinator.getCameraOperatingMode()
                == CameraCoordinator.CAMERA_OPERATING_MODE_CONCURRENT) {
            throw new IllegalArgumentException(
                    "Ultra-high-resolution sensor is not supported in concurrent camera mode.");
        }
        if (mSecondaryCameraInternal != null) {
            throw new IllegalArgumentException(
                    "Ultra-high-resolution sensor is not supported in dual camera mode.");
        }
        if (mSessionType == SESSION_TYPE_HIGH_SPEED) {
            throw new IllegalArgumentException(
                    "Ultra-high-resolution sensor is not supported in high-speed sessions.");
        }
        if (hasExtension()) {
            throw new IllegalArgumentException(
                    "Ultra-high-resolution sensor is not supported with Camera Extensions.");
        }
        if (hasPhysicalCameraId(useCases)) {
            throw new IllegalArgumentException(
                    "Ultra-high-resolution sensor is not supported on physical cameras.");
        }
        if (!mCameraInternal.getCameraInfoInternal().isUltraHighResolutionSensorSupported()) {
            throw new IllegalArgumentException(
                    "Ultra-high-resolution sensor is not supported on this camera.");
        }
        if (isFeatureComboInvocation(useCases)) {
            throw new IllegalArgumentException(
                    "Ultra-high-resolution sensor is not supported with feature groups.");
        }
        if (hasUltraHdrImageCapture(useCases)) {
            throw new IllegalArgumentException(
                    "Ultra-high-resolution sensor is not supported with Ultra HDR image capture.");
        }
        if (hasRawJpegImageCapture(useCases)) {
            throw new IllegalArgumentException(
                    "Ultra-high-resolution sensor is not supported with simultaneous RAW and JPEG"
                            + " capture.");
        }
        if (hasPreviewStabilization(useCases)) {
            throw new IllegalArgumentException(
                    "Ultra-high-resolution sensor is not supported with preview stabilization.");
        }
        if (hasNonSdrConfig(useCases)) {
            throw new IllegalArgumentException(
                    "Ultra-high-resolution sensor is only supported with standard dynamic range.");
        }
    }

    private static boolean hasPreviewStabilization(@NonNull Collection<UseCase> useCases) {
        for (UseCase useCase : useCases) {
            if (useCase.getCurrentConfig().getPreviewStabilizationMode()
                    == StabilizationMode.ON) {
                return true;
            }
        }
        return false;
    }

    @GuardedBy("mLock")
    private boolean hasPhysicalCameraId(@NonNull Collection<UseCase> useCases) {
        CameraInfo cameraInfo = mCameraInternal.getCameraInfoInternal();
        if (cameraInfo instanceof AdapterCameraInfo
                && ((AdapterCameraInfo) cameraInfo).getPhysicalCameraId() != null) {
            return true;
        }
        for (UseCase useCase : useCases) {
            if (isImageCapture(useCase)
                    && ((ImageCapture) useCase).isUltraHighResolutionSensorEnabled()
                    && useCase.getPhysicalCameraId() != null) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasUltraHighResolutionSensorEnabled(
            @NonNull Collection<UseCase> useCases) {
        for (UseCase useCase : useCases) {
            if (isImageCapture(useCase)
                    && ((ImageCapture) useCase).isUltraHighResolutionSensorEnabled()) {
                return true;
            }
        }
        return false;
    }

    private boolean hasExtension() {
        synchronized (mLock) {
            return mCameraConfig.isExtensionEnabled();
        }
    }

    /**
     * Returns {@link UseCase}s qualified for {@link StreamSharing}.
     */
    private @NonNull Set<UseCase> getStreamSharingChildren(@NonNull Collection<UseCase> appUseCases,
            boolean forceSharingToPreviewAndVideo) {
        Set<UseCase> children = new HashSet<>();
        int sharingTargets = getSharingTargets(forceSharingToPreviewAndVideo, appUseCases);
        for (UseCase useCase : appUseCases) {
            checkArgument(!isStreamSharing(useCase), "Only support one level of sharing for now.");
            if (useCase.isEffectTargetsSupported(sharingTargets)) {
                children.add(useCase);
            }
        }
        return children;
    }

    @CameraEffect.Targets
    private int getSharingTargets(boolean forceSharingToPreviewAndVideo,
            @NonNull Collection<UseCase> appUseCases) {
        synchronized (mLock) {
            // Find the only effect that requires sharing across multiple targets/use cases.
            CameraEffect sharingEffect = null;
            for (CameraEffect effect : mEffects) {
                if (isSharingEffect(effect, appUseCases)) {
                    checkState(sharingEffect == null, "Can only have one sharing effect.");
                    sharingEffect = effect;
                }
            }
            int sharingTargets = sharingEffect == null ? 0 : sharingEffect.getTargets();

            // Share stream to preview and video capture if the device requires it.
            if (forceSharingToPreviewAndVideo) {
                sharingTargets |= PREVIEW | VIDEO_CAPTURE;
            }
            return sharingTargets;
        }
    }

    private static boolean isSharingEffect(@NonNull CameraEffect effect,
            @NonNull Collection<UseCase> appUseCases) {
        int matchingUseCases = 0;
        for (UseCase useCase : appUseCases) {
            if (useCase.isEffectTargetsSupported(effect.getTargets())) {
                matchingUseCases++;
            }
        }
        return matchingUseCases > 1;
    }

    /**
     * Creates a new {@link StreamSharing} or returns the existing one.
     *
     * <p>Returns the existing {@link StreamSharing} if the children have not changed.
     * Otherwise, create a new {@link StreamSharing} and return.
     *
     * <p>Returns null when there is no need to share the stream, or the combination of children
     * UseCase are invalid(e.g. contains more than 1 UseCase per type).
     */
    private @Nullable StreamSharing createOrReuseStreamSharing(
            @NonNull Collection<UseCase> appUseCases, boolean forceSharingToPreviewAndVideo) {
        synchronized (mLock) {
            Set<UseCase> newChildren = getStreamSharingChildren(appUseCases,
                    forceSharingToPreviewAndVideo);
            if (newChildren.size() < 2) {
                // No need to share the stream for 1 or less children. Except the case that
                // StreamSharing is enabled for Extensions to support VideoCapture.
                if (!(hasExtension() && UseCaseUtil.containsVideoCapture(newChildren))) {
                    return null;
                }
            }
            String physicalCameraId = resolvePhysicalCameraIdForUseCases(newChildren);
            if (mStreamSharing != null
                    && mStreamSharing.getChildren().equals(newChildren)
                    && Objects.equals(mStreamSharing.getPhysicalCameraId(), physicalCameraId)
                    && mStreamSharing.hasSameChildrenEffectResolutionValidators(mEffects)
                    && mStreamSharing.hasSameSubSharingEffect(mEffects)) {
                // Returns the current instance if the new children, physical camera ID, child
                // effect validators, and sub-sharing effect equal the old.
                mStreamSharing.updateFeatureGroup(newChildren);
                return requireNonNull(mStreamSharing);
            }

            if (!isStreamSharingChildrenCombinationValid(newChildren)) {
                return null;
            }

            StreamSharing streamSharing = new StreamSharing(mCameraInternal,
                    mSecondaryCameraInternal,
                    mCompositionSettings,
                    mSecondaryCompositionSettings,
                    newChildren,
                    mEffects,
                    mUseCaseConfigFactory);
            if (physicalCameraId != null) {
                streamSharing.setPhysicalCameraId(physicalCameraId);
            }
            return streamSharing;
        }
    }

    private @Nullable String resolvePhysicalCameraIdForUseCases(
            @NonNull Collection<UseCase> useCases) {
        if (mSecondaryCameraInternal != null) {
            return null;
        }
        String commonPhysicalCameraId = null;
        for (UseCase useCase : useCases) {
            String id = useCase.getPhysicalCameraId();
            if (id == null) {
                return null;
            }
            if (commonPhysicalCameraId == null) {
                commonPhysicalCameraId = id;
            } else if (!commonPhysicalCameraId.equals(id)) {
                return null;
            }
        }
        return commonPhysicalCameraId;
    }

    /**
     * Returns true if the children are valid for {@link StreamSharing}.
     */
    static boolean isStreamSharingChildrenCombinationValid(
            @NonNull Collection<UseCase> children) {
        int[] validChildrenTypes = {PREVIEW, VIDEO_CAPTURE, IMAGE_CAPTURE};
        Set<Integer> childrenTypes = new HashSet<>();
        // Loop through all children and add supported types.
        for (UseCase child : children) {
            for (int type : validChildrenTypes) {
                if (child.isEffectTargetsSupported(type)) {
                    if (type != PREVIEW && childrenTypes.contains(type)) {
                        // Return false if there are 2 use case supporting the same type except
                        // Preview.
                        return false;
                    }
                    childrenTypes.add(type);
                }
            }
        }
        return true;
    }

    /**
     * Returns {@link UseCase} that connects to the camera.
     */
    static Collection<UseCase> calculateCameraUseCases(@NonNull Collection<UseCase> appUseCases,
            @Nullable UseCase placeholderForExtensions,
            @Nullable StreamSharing streamSharing) {
        List<UseCase> useCases = new ArrayList<>(appUseCases);
        if (placeholderForExtensions != null) {
            useCases.add(placeholderForExtensions);
        }
        if (streamSharing != null) {
            useCases.add(streamSharing);
            useCases.removeAll(streamSharing.getChildren());
        }
        return useCases;
    }

    /**
     * Returns the UseCases currently associated with the adapter.
     *
     * <p> The UseCases may or may not be actually attached to the underlying
     * {@link CameraInternal} instance.
     */
    public @NonNull List<UseCase> getUseCases() {
        synchronized (mLock) {
            return new ArrayList<>(mAppUseCases);
        }
    }

    @VisibleForTesting
    public @NonNull Collection<UseCase> getCameraUseCases() {
        synchronized (mLock) {
            return new ArrayList<>(mCameraUseCases);
        }
    }

    /**
     * Attach the UseCases to the {@link CameraInternal} camera so that the UseCases can receive
     * data if they are active.
     *
     * <p> This will start the underlying {@link CameraInternal} instance.
     *
     * <p> This will restore the cached Interop config to the {@link CameraInternal}.
     */
    public void attachUseCases() {
        synchronized (mLock) {
            if (!mAttached) {
                // Ensure the current opening camera has the right camera config.
                if (!mCameraUseCases.isEmpty()) {
                    mCameraInternal.setExtendedConfig(mCameraConfig);
                    if (mSecondaryCameraInternal != null) {
                        mSecondaryCameraInternal.setExtendedConfig(mCameraConfig);
                    }
                    syncEnabledUseCasesToCamera(mStreamSharing);
                }
                mCameraInternal.attachUseCases(mCameraUseCases);
                if (mSecondaryCameraInternal != null) {
                    mSecondaryCameraInternal.attachUseCases(mCameraUseCases);
                }
                restoreInteropConfig();

                // Notify to update the use case's active state because it may be cleared if the
                // use case was ever detached from a camera previously.
                for (UseCase useCase : mCameraUseCases) {
                    useCase.notifyState();
                }

                mAttached = true;
            }
        }
    }

    /**
     * When in active resuming mode, it will actively retry opening the camera periodically to
     * resume regardless of the camera availability if the camera is interrupted in
     * OPEN/OPENING/PENDING_OPEN state.
     *
     * <p>When not in actively resuming mode, it will retry opening camera only when camera
     * becomes available.
     */
    public void setActiveResumingMode(boolean enabled) {
        mCameraInternal.setActiveResumingMode(enabled);
    }

    /**
     * Detach the UseCases from the {@link CameraInternal} so that the UseCases stop receiving data.
     *
     * <p> This will stop the underlying {@link CameraInternal} instance.
     *
     * <p> This will cache the Interop config from the {@link CameraInternal}.
     */
    public void detachUseCases() {
        synchronized (mLock) {
            if (mAttached) {
                mCameraInternal.detachUseCases(new ArrayList<>(mCameraUseCases));
                if (mSecondaryCameraInternal != null) {
                    mSecondaryCameraInternal.detachUseCases(new ArrayList<>(mCameraUseCases));
                }
                cacheInteropConfig();
                mAttached = false;
            }
        }
    }

    /**
     * Restores the cached InteropConfig to the camera.
     */
    private void restoreInteropConfig() {
        synchronized (mLock) {
            if (mInteropConfig != null) {
                mCameraInternal.getCameraControlInternal().addInteropConfig(mInteropConfig);
            }
        }
    }

    /**
     * Caches and clears the InteropConfig from the camera.
     */
    private void cacheInteropConfig() {
        synchronized (mLock) {
            CameraControlInternal cameraControlInternal =
                    mCameraInternal.getCameraControlInternal();
            mInteropConfig = cameraControlInternal.getInteropConfig();
            cameraControlInternal.clearInteropConfig();
        }
    }

    @VisibleForTesting
    static void updateEffects(@NonNull List<CameraEffect> effects,
            @NonNull Collection<UseCase> cameraUseCases,
            @NonNull Collection<UseCase> appUseCases) {
        Map<UseCase, CameraEffect> resolvedEffects =
                resolveEffects(effects, cameraUseCases, appUseCases);
        Set<UseCase> useCases = new LinkedHashSet<>(cameraUseCases);
        useCases.addAll(appUseCases);
        setEffectsOnUseCases(resolvedEffects, useCases);

        List<CameraEffect> unusedEffects = new ArrayList<>(effects);
        unusedEffects.removeAll(resolvedEffects.values());
        removeSubSharingEffects(cameraUseCases, resolvedEffects, unusedEffects);
        if (!unusedEffects.isEmpty()) {
            Logger.w(TAG, "Unused effects: " + unusedEffects);
        }
    }

    /**
     * Sets the resolved effect, or {@code null} if none, on each of the given {@link UseCase}s.
     */
    private static void setEffectsOnUseCases(
            @NonNull Map<UseCase, CameraEffect> resolvedEffects,
            @NonNull Collection<UseCase> useCases) {
        for (UseCase useCase : useCases) {
            useCase.setEffect(resolvedEffects.get(useCase));
        }
    }

    /**
     * Resolves which {@link CameraEffect} applies to each {@link UseCase} without mutating any
     * {@link UseCase}.
     *
     * <p>Camera {@link UseCase}s are matched first so that effects are applied as early in the
     * pipeline as possible. Effects not used by any camera {@link UseCase} or
     * {@link StreamSharing} sub-group are then matched with app-only {@link UseCase}s.
     *
     * @return a map from each matched {@link UseCase} to its effect. {@link UseCase}s without a
     * matching effect are not included.
     * @throws IllegalStateException if a {@link UseCase} matches more than one effect.
     */
    public static @NonNull Map<UseCase, CameraEffect> resolveEffects(
            @NonNull List<CameraEffect> effects,
            @NonNull Collection<UseCase> cameraUseCases,
            @NonNull Collection<UseCase> appUseCases) {
        Map<UseCase, CameraEffect> resolvedEffects = new HashMap<>();
        if (effects.isEmpty()) {
            return resolvedEffects;
        }
        // Match camera UseCases first. Apply the effect early in the pipeline if possible.
        List<CameraEffect> unusedEffects = new ArrayList<>(effects);
        matchEffects(effects, cameraUseCases, resolvedEffects, unusedEffects);
        // Exclude effects already handled by a StreamSharing sub-group from child UseCases.
        removeSubSharingEffects(cameraUseCases, resolvedEffects, unusedEffects);

        // Match unused effects with app only UseCases.
        List<UseCase> appOnlyUseCases = new ArrayList<>(appUseCases);
        appOnlyUseCases.removeAll(cameraUseCases);
        matchEffects(new ArrayList<>(unusedEffects), appOnlyUseCases, resolvedEffects,
                unusedEffects);
        return resolvedEffects;
    }

    private static void removeSubSharingEffects(
            @NonNull Collection<UseCase> cameraUseCases,
            @NonNull Map<UseCase, CameraEffect> resolvedEffects,
            @NonNull List<CameraEffect> unusedEffects) {
        for (UseCase useCase : cameraUseCases) {
            if (isStreamSharing(useCase) && !resolvedEffects.containsKey(useCase)) {
                CameraEffect subEffect = ((StreamSharing) useCase).getSubSharingEffect();
                if (subEffect != null) {
                    unusedEffects.remove(subEffect);
                }
            }
        }
    }

    private static @NonNull Collection<UseCase> filterOutPlaceholder(
            @NonNull Collection<UseCase> cameraUseCases,
            @Nullable UseCase placeholderForExtensions) {
        if (placeholderForExtensions == null) {
            return cameraUseCases;
        }
        List<UseCase> filtered = new ArrayList<>(cameraUseCases);
        filtered.remove(placeholderForExtensions);
        return filtered;
    }

    private static void matchEffects(@NonNull List<CameraEffect> candidateEffects,
            @NonNull Collection<UseCase> useCases,
            @NonNull Map<UseCase, CameraEffect> resolvedEffects,
            @NonNull List<CameraEffect> unusedEffects) {
        for (UseCase useCase : useCases) {
            for (CameraEffect effect : candidateEffects) {
                if (useCase.isEffectTargetsSupported(effect.getTargets())) {
                    checkState(!resolvedEffects.containsKey(useCase),
                            useCase + " already has effect" + resolvedEffects.get(useCase));
                    resolvedEffects.put(useCase, effect);
                    unusedEffects.remove(effect);
                }
            }
        }
    }

    /**
     * Resolves the resolution validator of the {@link CameraEffect} applied to each camera
     * {@link UseCase}, using the same effect assignment as {@link #updateEffects}.
     */
    static @NonNull Map<UseCase, Predicate<Size>> resolveEffectResolutionValidators(
            @NonNull List<CameraEffect> effects,
            @NonNull Collection<UseCase> cameraUseCases,
            @NonNull Collection<UseCase> appUseCases) {
        Map<UseCase, Predicate<Size>> validators = new HashMap<>();
        Map<UseCase, CameraEffect> resolvedEffects =
                resolveEffects(effects, cameraUseCases, appUseCases);
        for (UseCase useCase : cameraUseCases) {
            CameraEffect effect = resolvedEffects.get(useCase);
            Predicate<Size> validator = effect != null ? effect.getResolutionValidator() : null;
            if (validator != null) {
                validators.put(useCase, validator);
            }
        }
        return validators;
    }

    private void updateViewPortAndSensorToBufferMatrix(
            @NonNull Map<UseCase, StreamSpec> suggestedStreamSpecMap,
            @NonNull Collection<UseCase> useCases) {
        synchronized (mLock) {
            if (mViewPort != null && !useCases.isEmpty()) {
                int lensFacing = mCameraInternal.getCameraInfoInternal().getLensFacing();
                boolean isFrontCamera = lensFacing == CameraSelector.LENS_FACING_FRONT;
                // Calculate crop rect if view port is provided.
                Map<UseCase, Rect> cropRectMap = ViewPorts.calculateViewPortRects(
                        mCameraInternal.getCameraInfoInternal().getSensorRect(),
                        isFrontCamera,
                        mViewPort.getAspectRatio(),
                        mCameraInternal.getCameraInfoInternal().getSensorRotationDegrees(
                                mViewPort.getRotation()),
                        mViewPort.getScaleType(),
                        mViewPort.getLayoutDirection(),
                        suggestedStreamSpecMap);
                for (UseCase useCase : useCases) {
                    useCase.setViewPortCropRect(
                            Preconditions.checkNotNull(cropRectMap.get(useCase)));
                }
            }

            // Regardless of having ViewPort, SensorToBufferTransformMatrix must be set correctly
            // in order for get the correct meteringPoint coordinates.
            for (UseCase useCase : useCases) {
                useCase.setSensorToBufferTransformMatrix(
                        calculateSensorToBufferTransformMatrix(
                                mCameraInternal.getCameraInfoInternal().getSensorRect(),
                                Preconditions.checkNotNull(
                                        suggestedStreamSpecMap.get(useCase)).getResolution()));
            }
        }
    }

    private static @NonNull Matrix calculateSensorToBufferTransformMatrix(
            @NonNull Rect fullSensorRect,
            @NonNull Size useCaseSize) {
        checkArgument(
                fullSensorRect.width() > 0 && fullSensorRect.height() > 0,
                "Cannot compute viewport crop rects zero sized sensor rect.");
        RectF fullSensorRectF = new RectF(fullSensorRect);
        Matrix sensorToUseCaseTransformation = new Matrix();
        RectF srcRect = new RectF(0, 0, useCaseSize.getWidth(),
                useCaseSize.getHeight());
        sensorToUseCaseTransformation.setRectToRect(srcRect, fullSensorRectF,
                Matrix.ScaleToFit.CENTER);
        sensorToUseCaseTransformation.invert(sensorToUseCaseTransformation);
        return sensorToUseCaseTransformation;
    }

    // Pair of UseCase configs. One for the extended config applied on top of the use case and
    // the camera default which applied underneath the use case's config.
    public static class ConfigPair {
        ConfigPair(UseCaseConfig<?> extendedConfig, UseCaseConfig<?> cameraConfig) {
            mExtendedConfig = extendedConfig;
            mCameraConfig = cameraConfig;
        }

        UseCaseConfig<?> mExtendedConfig;
        UseCaseConfig<?> mCameraConfig;
    }

    /**
     * Gets a map of the configs for the use cases from the respective factories.
     */
    static Map<UseCase, ConfigPair> getConfigs(@NonNull Collection<UseCase> useCases,
            @NonNull UseCaseConfigFactory extendedFactory,
            @NonNull UseCaseConfigFactory cameraFactory,
            int sessionType,
            @NonNull Range<Integer> targetFrameRate,
            @NonNull Map<UseCase, Predicate<Size>> effectResolutionValidators) {
        return getConfigs(useCases, extendedFactory, cameraFactory, sessionType, targetFrameRate,
                effectResolutionValidators, ColorSpace.UNSPECIFIED);
    }

    /**
     * Gets a map of the configs for the use cases from the respective factories, including the
     * session {@link ColorSpace}.
     */
    static Map<UseCase, ConfigPair> getConfigs(@NonNull Collection<UseCase> useCases,
            @NonNull UseCaseConfigFactory extendedFactory,
            @NonNull UseCaseConfigFactory cameraFactory,
            int sessionType,
            @NonNull Range<Integer> targetFrameRate,
            @NonNull Map<UseCase, Predicate<Size>> effectResolutionValidators,
            @NonNull ColorSpace colorSpace) {
        Map<UseCase, ConfigPair> configs = new HashMap<>();
        @AspectRatio.Ratio
        int defaultPreviewAspectRatio =
                HdrVideoAspectRatioWorkaround.getDefaultPreviewAspectRatio(useCases);

        for (UseCase useCase : useCases) {
            UseCaseConfig<?> extendedConfig;
            if (isStreamSharing(useCase)) {
                extendedConfig = generateExtendedStreamSharingConfigFromPreview(extendedFactory,
                        (StreamSharing) useCase);
            } else {
                extendedConfig = useCase.getDefaultConfig(false, extendedFactory);
            }
            UseCaseConfig<?> cameraConfig = useCase.getDefaultConfig(true, cameraFactory);
            cameraConfig = attachUseCaseSharedConfigs(useCase, cameraConfig, sessionType,
                    targetFrameRate, effectResolutionValidators.get(useCase), colorSpace);
            if (isPreview(useCase) && defaultPreviewAspectRatio != AspectRatio.RATIO_DEFAULT) {
                cameraConfig = overrideDefaultAspectRatio(useCase, cameraConfig,
                        defaultPreviewAspectRatio);
            }
            configs.put(useCase, new ConfigPair(extendedConfig, cameraConfig));
        }
        return configs;
    }

    /**
     * Overrides the default aspect ratio in {@code useCaseConfig} (the camera default config).
     *
     * <p>Only updates options that are already present in the default config, so configs without
     * default resolution settings are left unchanged. App-level resolution settings have higher
     * priority during {@link UseCase#mergeConfigs} and are not affected.
     */
    @NonNull
    private static UseCaseConfig<?> overrideDefaultAspectRatio(
            @NonNull UseCase useCase,
            @NonNull UseCaseConfig<?> useCaseConfig,
            @AspectRatio.Ratio int defaultAspectRatio) {
        ResolutionSelector resolutionSelector =
                useCaseConfig.retrieveOption(OPTION_RESOLUTION_SELECTOR, null);
        boolean hasTargetAspectRatio = useCaseConfig.containsOption(OPTION_TARGET_ASPECT_RATIO);
        if (resolutionSelector == null && !hasTargetAspectRatio) {
            return useCaseConfig;
        }
        MutableOptionsBundle mutableConfig = MutableOptionsBundle.from(useCaseConfig);
        // ResolutionSelector takes precedence over the legacy OPTION_TARGET_ASPECT_RATIO in
        // SupportedOutputSizesSorter, so update its AspectRatioStrategy while preserving other
        // default strategies (e.g. ResolutionStrategy).
        if (resolutionSelector != null) {
            AspectRatioStrategy aspectRatioStrategy = new AspectRatioStrategy(
                    defaultAspectRatio, AspectRatioStrategy.FALLBACK_RULE_AUTO);
            mutableConfig.insertOption(OPTION_RESOLUTION_SELECTOR,
                    ResolutionSelector.Builder.fromResolutionSelector(resolutionSelector)
                            .setAspectRatioStrategy(aspectRatioStrategy)
                            .build());
        }
        // Keep the legacy OPTION_TARGET_ASPECT_RATIO consistent when present in the default config.
        if (hasTargetAspectRatio) {
            mutableConfig.insertOption(OPTION_TARGET_ASPECT_RATIO, defaultAspectRatio);
        }
        return useCase.getUseCaseConfigBuilder(mutableConfig).getUseCaseConfig();
    }

    @NonNull
    private static UseCaseConfig<?> attachUseCaseSharedConfigs(
            @NonNull UseCase useCase,
            @Nullable UseCaseConfig<?> useCaseConfig,
            int sessionType,
            @NonNull Range<Integer> targetFrameRate,
            @Nullable Predicate<Size> effectResolutionValidator,
            @NonNull ColorSpace colorSpace) {
        MutableOptionsBundle mutableConfig = useCaseConfig != null
                ? MutableOptionsBundle.from(useCaseConfig) : MutableOptionsBundle.create();

        mutableConfig.insertOption(OPTION_SESSION_TYPE, sessionType);
        // In case useCase already contains target frame rate, only set target frame rate when it
        // is not the default value, i.e. FRAME_RATE_RANGE_UNSPECIFIED.
        if (!FRAME_RATE_RANGE_UNSPECIFIED.equals(targetFrameRate)) {
            // Use OptionPriority.HIGH_PRIORITY_REQUIRED to avoid frame rate is overridden by
            // UseCase's target frame rate during UseCase.mergeConfigs().
            mutableConfig.insertOption(OPTION_TARGET_FRAME_RATE,
                    Config.OptionPriority.HIGH_PRIORITY_REQUIRED, targetFrameRate);

            // If the frame rate is from SessionConfig, enable strict frame rate.
            mutableConfig.insertOption(OPTION_IS_STRICT_FRAME_RATE_REQUIRED, true);
        }

        if (effectResolutionValidator != null) {
            mutableConfig.insertOption(OPTION_EFFECT_RESOLUTION_VALIDATOR,
                    effectResolutionValidator);
        }

        if (!ColorSpace.UNSPECIFIED.equals(colorSpace)) {
            mutableConfig.insertOption(OPTION_COLOR_SPACE, colorSpace);
        }

        return useCase.getUseCaseConfigBuilder(mutableConfig).getUseCaseConfig();
    }

    private static UseCaseConfig<?> generateExtendedStreamSharingConfigFromPreview(
            @NonNull UseCaseConfigFactory extendedFactory, @NonNull StreamSharing streamSharing) {
        Preview preview = new Preview.Builder().build();
        Config previewConfig = preview.getDefaultConfig(false, extendedFactory);
        if (previewConfig == null) {
            return null;
        }

        // Remove OPTION_TARGET_CLASS, since its value would be "Preview".
        MutableOptionsBundle mutableConfig = MutableOptionsBundle.from(previewConfig);
        mutableConfig.removeOption(TargetConfig.OPTION_TARGET_CLASS);

        return streamSharing.getUseCaseConfigBuilder(mutableConfig).getUseCaseConfig();
    }

    /**
     * Checks for any unsupported feature combinations and throws an exception if found.
     *
     * @throws IllegalArgumentException if any feature combination is not supported.
     */
    private void checkUnsupportedFeatureCombinationAndThrow(@NonNull Collection<UseCase> useCases)
            throws IllegalArgumentException {
        // TODO(b/309900490): since there are other places (e.g. SupportedSurfaceCombination in
        //  camera2) that feature combination constraints are enforced, it would be nice if they
        //  followed a similar pattern for checking constraints.
        if (hasExtension()) {
            if (hasNonSdrConfig(useCases)) {
                throw new IllegalArgumentException("Extensions are only supported for use with "
                        + "standard dynamic range.");
            }

            if (hasRawImageCapture(useCases)) {
                throw new IllegalArgumentException("Extensions are not supported for use with "
                        + "Raw image capture.");
            }
        }

        // TODO(b/322311893): throw exception to block feature combination of effect with Ultra
        //  HDR, until ImageProcessor and SurfaceProcessor can support JPEG/R format.
        synchronized (mLock) {
            checkUltraHighResolutionConstraintsAndThrow(useCases);

            if (!mEffects.isEmpty() && (hasUltraHdrImageCapture(useCases)
                    || hasRawImageCapture(useCases))) {
                throw new IllegalArgumentException("Ultra HDR image and Raw capture does not "
                        + "support for use with CameraEffect.");
            }

            if (!useCases.isEmpty()) {
                ColorSpace effectiveColorSpace = mColorSpace;
                if (!ColorSpace.UNSPECIFIED.equals(effectiveColorSpace)) {
                    if (UseCaseUtil.containsVideoCapture(useCases)
                            && !isVideoCaptureSupportedColorSpace(effectiveColorSpace)) {
                        throw new IllegalArgumentException(
                                "VideoCapture does not support explicit session color space "
                                        + effectiveColorSpace + ".");
                    }
                    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                        if (!ColorSpace.SRGB.equals(effectiveColorSpace)) {
                            throw new IllegalArgumentException("Color space " + effectiveColorSpace
                                    + " requires Android 14 (API 34) or higher.");
                        }
                    } else if (effectiveColorSpace.toNamed() == null) {
                        throw new IllegalArgumentException(
                                "Unsupported color space: " + effectiveColorSpace);
                    }
                    if (hasExtension() && !ColorSpace.SRGB.equals(effectiveColorSpace)) {
                        throw new IllegalArgumentException(
                                "Extensions do not support non-sRGB color space "
                                        + effectiveColorSpace + ".");
                    }
                    if (mSessionType == SESSION_TYPE_HIGH_SPEED
                            && !ColorSpace.SRGB.equals(effectiveColorSpace)) {
                        throw new IllegalArgumentException(
                                "High-speed sessions do not support non-sRGB color space "
                                        + effectiveColorSpace + ".");
                    }
                    for (CameraEffect effect : mEffects) {
                        if (!effect.isColorSpaceSupported(effectiveColorSpace)) {
                            throw new IllegalArgumentException("CameraEffect " + effect
                                    + " does not support color space " + effectiveColorSpace + ".");
                        }
                    }
                }
            }
        }
    }

    private static boolean isVideoCaptureSupportedColorSpace(@NonNull ColorSpace colorSpace) {
        return ColorSpace.SRGB.equals(colorSpace)
                || ColorSpace.BT2020_HLG.equals(colorSpace)
                || ColorSpace.BT2020_PQ.equals(colorSpace);
    }

    private static boolean hasNonSdrConfig(@NonNull Collection<UseCase> useCases) {
        for (UseCase useCase : useCases) {
            DynamicRange dynamicRange = useCase.getCurrentConfig().getDynamicRange();
            if (isNotSdr(dynamicRange)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isNotSdr(@NonNull DynamicRange dynamicRange) {
        boolean is10Bit = dynamicRange.getBitDepth() == BIT_DEPTH_10_BIT;
        boolean isHdr = dynamicRange.getEncoding() != ENCODING_SDR
                && dynamicRange.getEncoding() != ENCODING_UNSPECIFIED;

        return is10Bit || isHdr;
    }

    private static boolean hasUltraHdrImageCapture(@NonNull Collection<UseCase> useCases) {
        for (UseCase useCase : useCases) {
            if (!isImageCapture(useCase)) {
                continue;
            }

            UseCaseConfig<?> config = useCase.getCurrentConfig();
            if (config.containsOption(OPTION_OUTPUT_FORMAT) && checkNotNull(
                    config.retrieveOption(OPTION_OUTPUT_FORMAT)) == OUTPUT_FORMAT_JPEG_ULTRA_HDR) {
                return true;
            }

        }
        return false;
    }

    private static boolean hasRawImageCapture(@NonNull Collection<UseCase> useCases) {
        for (UseCase useCase : useCases) {
            if (!isImageCapture(useCase)) {
                continue;
            }

            UseCaseConfig<?> config = useCase.getCurrentConfig();
            if (config.containsOption(OPTION_OUTPUT_FORMAT)
                    && (checkNotNull(config.retrieveOption(OPTION_OUTPUT_FORMAT))
                    == OUTPUT_FORMAT_RAW)) {
                return true;
            }

        }
        return false;
    }

    private static boolean hasRawJpegImageCapture(@NonNull Collection<UseCase> useCases) {
        for (UseCase useCase : useCases) {
            if (!isImageCapture(useCase)) {
                continue;
            }

            UseCaseConfig<?> config = useCase.getCurrentConfig();
            if (config.containsOption(OPTION_OUTPUT_FORMAT)
                    && checkNotNull(config.retrieveOption(OPTION_OUTPUT_FORMAT))
                            == OUTPUT_FORMAT_RAW_JPEG) {
                return true;
            }
        }
        return false;
    }

    /**
     * An exception thrown when the {@link CameraUseCaseAdapter} errors in one of its operations.
     */
    public static final class CameraException extends Exception {
        public CameraException() {
            super();
        }

        public CameraException(@NonNull String message) {
            super(message);
        }

        public CameraException(@NonNull Throwable cause) {
            super(cause);
        }
    }

    // Camera interface
    @Override
    public @NonNull CameraControl getCameraControl() {
        return mCameraInternal.getCameraControl();
    }

    @Override
    public @NonNull CameraInfo getCameraInfo() {
        return mCameraInternal.getCameraInfo();
    }

    public @Nullable CameraInfo getSecondaryCameraInfo() {
        return mSecondaryCameraInternal != null ? mSecondaryCameraInternal.getCameraInfo() : null;
    }

    @Override
    public @NonNull CameraConfig getExtendedConfig() {
        synchronized (mLock) {
            return mCameraConfig;
        }
    }

    @Override
    public boolean isUseCasesCombinationSupported(boolean withStreamSharing,
            UseCase @NonNull ... useCases) {
        Collection<UseCase> appUseCases = Arrays.asList(useCases);
        Collection<UseCase> useCasesToVerify = appUseCases;
        if (withStreamSharing) {
            try {
                StreamSharing streamSharing = createOrReuseStreamSharing(useCasesToVerify, true);
                if (streamSharing != null
                        && hasUltraHighResolutionSensorEnabled(streamSharing.getChildren())) {
                    return false;
                }
                useCasesToVerify = calculateCameraUseCases(useCasesToVerify, null, streamSharing);
            } catch (IllegalArgumentException e) {
                Logger.d(TAG, "Unable to apply StreamSharing", e);
                return false;
            }
        }
        synchronized (mLock) {
            try {
                checkUltraHighResolutionConstraintsAndThrow(appUseCases);
            } catch (IllegalArgumentException e) {
                Logger.d(TAG, "Unsupported ultra-high-resolution combination", e);
                return false;
            }
            int cameraMode = getCameraMode(useCasesToVerify);
            return mCameraInternal.getCameraInfoInternal().isUseCaseCombinationSupported(
                    new ArrayList<>(useCasesToVerify), cameraMode, false,
                    mCameraConfig);
        }
    }

    /**
     * Calculate the internal created placeholder UseCase for Extensions.
     *
     * @param appUseCases UseCase provided by the app.
     */
    private @Nullable UseCase calculatePlaceholderForExtensions(
            @NonNull Collection<UseCase> appUseCases, @Nullable StreamSharing streamSharing) {
        synchronized (mLock) {
            // Replace children with StreamSharing before calculation.
            List<UseCase> useCasesToCheck = new ArrayList<>(appUseCases);
            if (streamSharing != null) {
                useCasesToCheck.add(streamSharing);
                useCasesToCheck.removeAll(streamSharing.getChildren());
            }

            // Perform calculation.
            UseCase placeholder = null;
            if (isCoexistingPreviewImageCaptureRequired()) {
                if (isExtraPreviewRequired(useCasesToCheck)) {
                    if (isPreview(mPlaceholderForExtensions)) {
                        placeholder = mPlaceholderForExtensions;
                    } else {
                        placeholder = createExtraPreview();
                    }
                } else if (isExtraImageCaptureRequired(useCasesToCheck)) {
                    if (isImageCapture(mPlaceholderForExtensions)) {
                        placeholder = mPlaceholderForExtensions;
                    } else {
                        placeholder = createExtraImageCapture();
                    }
                }
            }
            return placeholder;
        }
    }

    private boolean isCoexistingPreviewImageCaptureRequired() {
        synchronized (mLock) {
            return mCameraConfig.getUseCaseCombinationRequiredRule()
                    == CameraConfig.REQUIRED_RULE_COEXISTING_PREVIEW_AND_IMAGE_CAPTURE;
        }
    }

    /**
     * Returns true if the input use case list contains a {@link ImageCapture} but does not
     * contain a {@link Preview}.
     *
     * <p> Note that {@link StreamSharing} provides preview output surface to extension session
     * and is therefore considered a {@link Preview}.
     */
    private static boolean isExtraPreviewRequired(@NonNull Collection<UseCase> useCases) {
        boolean hasPreviewOrStreamSharing = false;
        boolean hasImageCapture = false;

        for (UseCase useCase : useCases) {
            if (isPreview(useCase) || isStreamSharing(useCase)) {
                hasPreviewOrStreamSharing = true;
            } else if (isImageCapture(useCase)) {
                hasImageCapture = true;
            }
        }

        return hasImageCapture && !hasPreviewOrStreamSharing;
    }

    /**
     * Returns true if the input use case list contains a {@link Preview} but does not contain an
     * {@link ImageCapture}.
     *
     * <p> Note that {@link StreamSharing} provides preview output surface to extension session
     * and is therefore considered a {@link Preview}.
     */
    private static boolean isExtraImageCaptureRequired(@NonNull Collection<UseCase> useCases) {
        boolean hasPreviewOrStreamSharing = false;
        boolean hasImageCapture = false;

        for (UseCase useCase : useCases) {
            if (isPreview(useCase) || isStreamSharing(useCase)) {
                hasPreviewOrStreamSharing = true;
            } else if (isImageCapture(useCase)) {
                hasImageCapture = true;
            }
        }

        return hasPreviewOrStreamSharing && !hasImageCapture;
    }

    private static boolean isPreview(@Nullable UseCase useCase) {
        return useCase instanceof Preview;
    }

    private static boolean isImageCapture(@Nullable UseCase useCase) {
        return useCase instanceof ImageCapture;
    }

    private Preview createExtraPreview() {
        // Also used by dry-run simulations (e.g. CameraInfo#isSessionConfigSupported), which may
        // run on any thread. Keep placeholder creation free of main-thread-only calls and attach
        // the SurfaceProvider in applyCalculatedUseCaseChanges() when actually binding.
        return new Preview.Builder().setTargetName("Preview-Extra").build();
    }

    private static void setPlaceholderSurfaceProvider(@NonNull Preview preview) {
        // Sets a SurfaceProvider to provide the needed surface and release it
        preview.setSurfaceProvider((surfaceRequest) -> {
            SurfaceTexture surfaceTexture = new SurfaceTexture(0);
            surfaceTexture.setDefaultBufferSize(surfaceRequest.getResolution().getWidth(),
                    surfaceRequest.getResolution().getHeight());
            surfaceTexture.detachFromGLContext();
            Surface surface = new Surface(surfaceTexture);
            surfaceRequest.provideSurface(surface,
                    CameraXExecutors.directExecutor(),
                    (surfaceResponse) -> {
                        surface.release();
                        surfaceTexture.release();
                    });
        });
    }

    /**
     * Checks if the underlying camera(s) are still valid.
     *
     * @return true if any of the CameraInternal instances has been removed.
     */
    public boolean isRemoved() {
        return mCameraInternal.isRemoved()
                || (mSecondaryCameraInternal != null && mSecondaryCameraInternal.isRemoved());
    }

    private ImageCapture createExtraImageCapture() {
        return new ImageCapture.Builder().setTargetName("ImageCapture-Extra").build();
    }

    /**
     * Checks that the given {@link androidx.camera.core.SessionConfig} and current camera state
     * support dynamic {@link UseCase} switching.
     *
     * @throws IllegalArgumentException if dynamic {@link UseCase} switching is not supported
     *                                  because the camera is in dual or concurrent mode, an
     *                                  extension, camera filter, or feature group is enabled, or
     *                                  the session is not a regular session.
     */
    public void checkDynamicUseCaseSwitchingSupported(
            androidx.camera.core.@NonNull SessionConfig sessionConfig) {
        synchronized (mLock) {
            checkArgument(DeviceQuirks.get(FastSessionSwitchDisablerQuirk.class) == null,
                    "Dynamic UseCase switching is disabled on this device due to hardware"
                            + " limitations.");
            checkArgument(mSecondaryCameraInternal == null,
                    "Dynamic UseCase switching is not supported for dual cameras.");
            checkArgument(mCameraCoordinator.getCameraOperatingMode()
                            != CameraCoordinator.CAMERA_OPERATING_MODE_CONCURRENT,
                    "Dynamic UseCase switching is not supported for concurrent cameras.");
            checkArgument(!hasExtension(),
                    "Dynamic UseCase switching is not supported with extensions.");
            checkArgument(sessionConfig.getCameraFilter() == null,
                    "Dynamic UseCase switching is not supported with a camera filter.");
            checkArgument(FastSwitchSupportChecker.isRegularSession(sessionConfig),
                    "Dynamic UseCase switching is only supported for regular sessions.");
            checkArgument(
                    sessionConfig.getRequiredFeatureGroup().isEmpty()
                            && sessionConfig.getPreferredFeatureGroup().isEmpty(),
                    "Dynamic UseCase switching is not supported with feature groups.");
            for (UseCase useCase : sessionConfig.getUseCases()) {
                checkArgument(!FastSwitchSupportChecker.isZeroShutterLagEnabled(useCase),
                        "Dynamic UseCase switching is not supported with zero-shutter lag.");
            }
        }
    }

    /**
     * Sets the bound {@link androidx.camera.core.SessionConfig} for dynamic UseCase switching, or
     * {@code null} to clear it.
     *
     * <p>This must be called before the use cases of the config are added, so the capture session
     * is configured with {@link androidx.camera.core.SessionConfig#getInitialEnabledUseCases()}
     * from the start.
     *
     * @throws IllegalArgumentException if a config with a subset of initial enabled use cases is
     *                                  set for a concurrent or dual camera, while an extension,
     *                                  camera filter, or feature group is enabled, or for a
     *                                  non-regular session.
     */
    public void setBoundSessionConfig(
            androidx.camera.core.@Nullable SessionConfig sessionConfig) {
        synchronized (mLock) {
            if (sessionConfig == null || sessionConfig.isLegacy()) {
                mBoundSessionConfig = null;
                mEnabledUseCases = null;
                if (mAttached && !mCameraUseCases.isEmpty()) {
                    syncEnabledUseCasesToCamera(mStreamSharing);
                }
                return;
            }
            if (sessionConfig.isInitialEnabledUseCasesSet()) {
                checkDynamicUseCaseSwitchingSupported(sessionConfig);
                mEnabledUseCases = new ArrayList<>(sessionConfig.getInitialEnabledUseCases());
            } else {
                mEnabledUseCases = null;
            }
            mBoundSessionConfig = sessionConfig;
        }
    }

    @GuardedBy("mLock")
    private void syncSessionInteropConfigToCamera() {
        mCameraInternal.setSessionInteropConfig(mSessionInteropConfig);
        if (mSecondaryCameraInternal != null) {
            mSecondaryCameraInternal.setSessionInteropConfig(mSessionInteropConfig);
        }
    }

    @SuppressWarnings("FutureReturnValueIgnored")
    private void syncEnabledUseCasesToCamera(@Nullable StreamSharing streamSharing) {
        synchronized (mLock) {
            syncSessionInteropConfigToCamera();
            mCameraInternal.setEnabledUseCases(toCameraUseCases(mEnabledUseCases, streamSharing));
        }
    }

    /**
     * Returns the bound non-legacy {@link androidx.camera.core.SessionConfig}, or {@code null} if
     * none is bound.
     */
    @VisibleForTesting
    public androidx.camera.core.@Nullable SessionConfig getBoundSessionConfig() {
        synchronized (mLock) {
            return mBoundSessionConfig;
        }
    }

    @NonNull ListenableFuture<Void> setEnabledUseCasesAsync(@NonNull List<UseCase> useCases) {
        synchronized (mLock) {
            if (mBoundSessionConfig == null) {
                return Futures.immediateFailedFuture(
                        new IllegalStateException("No SessionConfig bound"));
            }
            // Re-validate in case the SessionConfig was bound without initialEnabledUseCases or
            // the camera operating mode changed after binding.
            try {
                checkDynamicUseCaseSwitchingSupported(mBoundSessionConfig);
            } catch (IllegalArgumentException e) {
                return Futures.immediateFailedFuture(
                        new IllegalStateException(e.getMessage(), e));
            }
            if (useCases.isEmpty()) {
                return Futures.immediateFailedFuture(
                        new IllegalArgumentException("useCases cannot be empty"));
            }
            if (!mBoundSessionConfig.getUseCases().containsAll(useCases)) {
                return Futures.immediateFailedFuture(new IllegalArgumentException(
                        "All useCases (" + useCases + ") must be part of the bound SessionConfig ("
                                + mBoundSessionConfig.getUseCases() + ")"));
            }
            if (!mAttached) {
                return Futures.immediateFailedFuture(
                        new CameraControl.OperationCanceledException("Camera is not active."));
            }
            Set<UseCase> cameraUseCases = toCameraUseCases(useCases, mStreamSharing);
            ListenableFuture<Void> future;
            try {
                future = mCameraInternal.setEnabledUseCases(cameraUseCases);
            } catch (IllegalStateException | IllegalArgumentException e) {
                return Futures.immediateFailedFuture(e);
            }
            if (future.isDone()) {
                try {
                    future.get();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return future;
                } catch (ExecutionException | CancellationException e) {
                    return future;
                }
            }
            mEnabledUseCases = new ArrayList<>(useCases);
            return future;
        }
    }

    boolean areCaptureRequestsEnabled(@NonNull List<CaptureConfig> captureConfigs) {
        synchronized (mLock) {
            if (mBoundSessionConfig == null || mEnabledUseCases == null) {
                return true;
            }
            Set<UseCase> disabledUseCases = new HashSet<>(mBoundSessionConfig.getUseCases());
            disabledUseCases.removeAll(mEnabledUseCases);
            if (disabledUseCases.isEmpty()) {
                return true;
            }
            Set<DeferrableSurface> disabledSurfaces = new HashSet<>();
            for (UseCase useCase : disabledUseCases) {
                disabledSurfaces.addAll(useCase.getSessionConfig().getSurfaces());
            }
            for (CaptureConfig config : captureConfigs) {
                for (DeferrableSurface surface : config.getSurfaces()) {
                    if (disabledSurfaces.contains(surface)) {
                        return false;
                    }
                }
            }
            return true;
        }
    }

    private static @Nullable Set<UseCase> toCameraUseCases(
            @Nullable Collection<UseCase> appUseCases, @Nullable StreamSharing streamSharing) {
        if (appUseCases == null) {
            return null;
        }
        Set<UseCase> result = new LinkedHashSet<>();
        for (UseCase useCase : appUseCases) {
            if (streamSharing != null && streamSharing.getChildren().contains(useCase)) {
                result.add(streamSharing);
            } else {
                result.add(useCase);
            }
        }
        return result;
    }
}
