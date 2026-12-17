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
package androidx.camera.core.streamsharing;

import static androidx.camera.core.CameraEffect.IMAGE_CAPTURE;
import static androidx.camera.core.CameraEffect.PREVIEW;
import static androidx.camera.core.CameraEffect.VIDEO_CAPTURE;
import static androidx.camera.core.impl.ImageFormatConstants.INTERNAL_DEFINED_IMAGE_FORMAT_PRIVATE;
import static androidx.camera.core.impl.ImageInputConfig.OPTION_INPUT_DYNAMIC_RANGE;
import static androidx.camera.core.impl.ImageInputConfig.OPTION_INPUT_SUPPORTED_DYNAMIC_RANGES;
import static androidx.camera.core.impl.ImageOutputConfig.OPTION_CUSTOM_ORDERED_RESOLUTIONS;
import static androidx.camera.core.impl.UseCaseConfig.OPTION_EFFECT_RESOLUTION_VALIDATOR;
import static androidx.camera.core.impl.UseCaseConfig.OPTION_PREVIEW_STABILIZATION_MODE;
import static androidx.camera.core.impl.UseCaseConfig.OPTION_SURFACE_OCCUPANCY_PRIORITY;
import static androidx.camera.core.impl.UseCaseConfig.OPTION_TARGET_FRAME_RATE;
import static androidx.camera.core.impl.UseCaseConfig.OPTION_VIDEO_STABILIZATION_MODE;
import static androidx.camera.core.impl.utils.Threads.checkMainThread;
import static androidx.camera.core.impl.utils.TransformUtils.getRotationDegrees;
import static androidx.camera.core.impl.utils.TransformUtils.isMirrored;
import static androidx.camera.core.impl.utils.TransformUtils.rotateSize;
import static androidx.camera.core.impl.utils.TransformUtils.within360;
import static androidx.camera.core.impl.utils.executor.CameraXExecutors.mainThreadExecutor;
import static androidx.camera.core.streamsharing.DynamicRangeUtils.resolveDynamicRange;
import static androidx.camera.core.streamsharing.DynamicRangeUtils.resolveSupportedDynamicRanges;
import static androidx.core.util.Preconditions.checkNotNull;
import static androidx.core.util.Preconditions.checkState;

import static java.util.Objects.requireNonNull;

import android.graphics.ImageFormat;
import android.graphics.Rect;
import android.util.Range;
import android.util.Size;
import android.view.Surface;

import androidx.annotation.IntRange;
import androidx.annotation.MainThread;
import androidx.annotation.VisibleForTesting;
import androidx.camera.core.CameraEffect;
import androidx.camera.core.DynamicRange;
import androidx.camera.core.ImageCapture;
import androidx.camera.core.Logger;
import androidx.camera.core.MirrorMode;
import androidx.camera.core.Preview;
import androidx.camera.core.UseCase;
import androidx.camera.core.impl.CameraCaptureCallback;
import androidx.camera.core.impl.CameraCaptureResult;
import androidx.camera.core.impl.CameraInternal;
import androidx.camera.core.impl.DeferrableSurface;
import androidx.camera.core.impl.ImageOutputConfig;
import androidx.camera.core.impl.MutableConfig;
import androidx.camera.core.impl.MutableOptionsBundle;
import androidx.camera.core.impl.SessionConfig;
import androidx.camera.core.impl.StreamSpec;
import androidx.camera.core.impl.UseCaseConfig;
import androidx.camera.core.impl.UseCaseConfigFactory;
import androidx.camera.core.impl.stabilization.StabilizationMode;
import androidx.camera.core.impl.utils.executor.CameraXExecutors;
import androidx.camera.core.processing.SurfaceEdge;
import androidx.camera.core.processing.concurrent.DualOutConfig;
import androidx.camera.core.processing.util.OutConfig;
import androidx.core.util.Predicate;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * A virtual implementation of {@link CameraInternal}.
 *
 * <p> This class manages children {@link UseCase} and connects/disconnects them to the
 * parent {@link StreamSharing}. It also forwards parent camera properties/events to the children.
 */
class VirtualCameraAdapter implements UseCase.StateChangeCallback {

    private static final String TAG = "VirtualCameraAdapter";
    // Children UseCases associated with this virtual camera.
    final @NonNull Set<UseCase> mChildren;
    // Specs for children UseCase, calculated and set by StreamSharing.
    final @NonNull Map<UseCase, SurfaceEdge> mChildrenEdges = new HashMap<>();
    private final @NonNull Map<UseCase, VirtualCamera> mChildrenVirtualCameras = new HashMap<>();
    // Whether a child is in the active state. See: UseCase.State.ACTIVE
    final @NonNull Map<UseCase, Boolean> mChildrenActiveState = new HashMap<>();
    // Whether the children are in a session, i.e. between notifySessionStart() and
    // notifySessionStop().
    private boolean mIsInSession = false;
    // Config factory for getting children's config.
    private final @NonNull UseCaseConfigFactory mUseCaseConfigFactory;
    // The parent camera instance.
    private final @NonNull CameraInternal mParentCamera;
    // The parent secondary camera instance in dual camera case.
    private final @Nullable CameraInternal mSecondaryParentCamera;
    // The callback that receives the parent camera's metadata.
    private final @NonNull CameraCaptureCallback mParentMetadataCallback =
            createCameraCaptureCallback();
    private final @NonNull Set<UseCaseConfig<?>> mChildrenBindConfigs;
    private final @NonNull Map<UseCase, UseCaseConfig<?>> mChildrenBindConfigsMap;
    private final @NonNull Map<UseCase, UseCaseConfig<?>> mChildrenPipelineConfigsMap =
            new HashMap<>();
    private boolean mPendingUpdateConfigAndOutput = false;
    private final @NonNull ResolutionsMerger mResolutionsMerger;
    private @Nullable ResolutionsMerger mSecondaryResolutionsMerger;
    private final StreamSharing.@NonNull Control mStreamSharingControl;

    /**
     * @param parentCamera                      the parent {@link CameraInternal} instance. For
     *                                          example, the real camera.
     * @param children                          the children {@link UseCase}.
     * @param useCaseConfigFactory              the factory for configuring children
     *                                          {@link UseCase}.
     * @param childrenEffectResolutionValidators the resolved children effect resolution
     *                                          validators.
     */
    VirtualCameraAdapter(@NonNull CameraInternal parentCamera,
            @Nullable CameraInternal secondaryParentCamera,
            @NonNull Set<UseCase> children,
            @NonNull UseCaseConfigFactory useCaseConfigFactory,
            @NonNull Map<UseCase, Predicate<Size>> childrenEffectResolutionValidators,
            StreamSharing.@NonNull Control streamSharingControl) {
        mParentCamera = parentCamera;
        mSecondaryParentCamera = secondaryParentCamera;
        mUseCaseConfigFactory = useCaseConfigFactory;
        mStreamSharingControl = streamSharingControl;
        mChildren = children;
        // No need to create a new instance for secondary camera.
        mChildrenBindConfigsMap = toChildrenConfigsMap(parentCamera, children,
                useCaseConfigFactory, childrenEffectResolutionValidators);
        mChildrenPipelineConfigsMap.putAll(mChildrenBindConfigsMap);
        mChildrenBindConfigs = new HashSet<>(mChildrenBindConfigsMap.values());
        mResolutionsMerger = new ResolutionsMerger(parentCamera, mChildrenBindConfigs);
        if (mSecondaryParentCamera != null) {
            mSecondaryResolutionsMerger = new ResolutionsMerger(
                    mSecondaryParentCamera, mChildrenBindConfigs);
        }
        // Set children state to inactive by default.
        for (UseCase child : children) {
            mChildrenActiveState.put(child, false);
            // No need to create a new instance for secondary camera.
            mChildrenVirtualCameras.put(child, new VirtualCamera(
                    parentCamera,
                    this,
                    streamSharingControl));
        }
    }

    // --- API for StreamSharing ---
    void mergeChildrenConfigs(@NonNull MutableConfig mutableConfig) {
        // Merge resolution configs.
        List<Size> mergedResolutions = mResolutionsMerger.getMergedResolutions(mutableConfig);
        mutableConfig.insertOption(OPTION_CUSTOM_ORDERED_RESOLUTIONS, mergedResolutions);
        // The merged resolutions already reflect the effect resolution validator, so remove it to
        // keep the size sorter from reordering them again.
        mutableConfig.removeOption(OPTION_EFFECT_RESOLUTION_VALIDATOR);

        // Merge Surface occupancy priority.
        mutableConfig.insertOption(OPTION_SURFACE_OCCUPANCY_PRIORITY,
                getHighestSurfacePriority(mChildrenBindConfigs));

        // Merge dynamic range configs. Try to find a dynamic range that can match all child
        // requirements, or throw an exception if no matching dynamic range.
        //  TODO: This approach works for the current code base, where only VideoCapture can be
        //   configured (Preview follows the settings, ImageCapture is fixed as SDR). When
        //   dynamic range APIs opened on other use cases, we might want a more advanced approach
        //   that allows conflicts, e.g. converting HDR stream to SDR stream.
        DynamicRange dynamicRange = resolveDynamicRange(mChildrenBindConfigs);
        if (dynamicRange == null) {
            throw new IllegalArgumentException("Failed to merge child dynamic ranges, can not find"
                    + " a dynamic range that satisfies all children.");
        }
        mutableConfig.insertOption(OPTION_INPUT_DYNAMIC_RANGE, dynamicRange);
        Set<DynamicRange> supportedDynamicRanges =
                resolveSupportedDynamicRanges(mChildrenBindConfigs);
        if (supportedDynamicRanges != null) {
            mutableConfig.insertOption(OPTION_INPUT_SUPPORTED_DYNAMIC_RANGES,
                    supportedDynamicRanges);
        }

        mutableConfig.insertOption(OPTION_TARGET_FRAME_RATE,
                resolveTargetFrameRate(mChildrenBindConfigs));

        boolean isZslDisabled = false;
        List<UseCaseConfig<?>> childrenConfigs = new ArrayList<>(mChildren.size());

        // Merge Preview stabilization, video stabilization and ZSL configs.
        for (UseCase useCase : mChildren) {
            UseCaseConfig<?> useCaseConfig = requireNonNull(mChildrenBindConfigsMap.get(useCase));
            childrenConfigs.add(useCaseConfig);
            if (useCaseConfig.getVideoStabilizationMode()
                    != StabilizationMode.UNSPECIFIED) {
                mutableConfig.insertOption(OPTION_VIDEO_STABILIZATION_MODE,
                        useCaseConfig.getVideoStabilizationMode());
            }

            if (useCaseConfig.getPreviewStabilizationMode()
                    != StabilizationMode.UNSPECIFIED) {
                mutableConfig.insertOption(OPTION_PREVIEW_STABILIZATION_MODE,
                        useCaseConfig.getPreviewStabilizationMode());
            }

            if (!isZslDisabled && useCaseConfig.isZslDisabled(false)) {
                isZslDisabled = true;
            }
        }
        if (isZslDisabled) {
            mutableConfig.insertOption(UseCaseConfig.OPTION_ZSL_DISABLED, true);
        }
        mutableConfig.insertOption(StreamSharingConfig.OPTION_CHILDREN_CONFIGS, childrenConfigs);
    }

    void bindChildren() {
        for (UseCase useCase : mChildren) {
            useCase.bindToCamera(
                    requireNonNull(mChildrenVirtualCameras.get(useCase)),
                    null,
                    null,
                    useCase.getDefaultConfig(true, mUseCaseConfigFactory));
        }
    }

    void unbindChildren() {
        for (UseCase useCase : mChildren) {
            mChildrenActiveState.put(useCase, false);
            useCase.unbindFromCamera(requireNonNull(mChildrenVirtualCameras.get(useCase)));
        }
    }

    void notifySessionStart() {
        mIsInSession = true;
        for (UseCase useCase : mChildren) {
            useCase.onSessionStart();
        }
        // Sync the children's state once their SessionConfigs are up to date, like
        // CameraUseCaseAdapter does after attaching use cases to the camera.
        for (UseCase useCase : mChildren) {
            useCase.notifyState();
        }
    }

    void notifySessionStop() {
        for (UseCase useCase : mChildren) {
            useCase.onSessionStop();
        }
        // Treat the children as inactive when the session stops, like a camera does when use
        // cases are detached. Their state is synced again when the next session starts.
        for (UseCase useCase : mChildren) {
            mChildrenActiveState.put(useCase, false);
        }
        mIsInSession = false;
    }

    void notifyCameraControlReady() {
        for (UseCase useCase : mChildren) {
            useCase.onCameraControlReady();
        }
    }

    @NonNull Set<UseCase> getChildren() {
        return mChildren;
    }

    boolean hasSameChildrenEffectResolutionValidators(
            @NonNull Map<UseCase, Predicate<Size>> effectResolutionValidators) {
        for (UseCase child : mChildren) {
            UseCaseConfig<?> childConfig = mChildrenBindConfigsMap.get(child);
            Predicate<Size> currentValidator = childConfig != null
                    ? childConfig.getEffectResolutionValidator(null) : null;
            if (!Objects.equals(currentValidator, effectResolutionValidators.get(child))) {
                return false;
            }
        }
        return true;
    }

    /**
     * Gets {@link OutConfig} for children {@link UseCase} based on the input edge.
     */
    @NonNull Map<UseCase, OutConfig> getChildrenOutConfigs(
            @NonNull SurfaceEdge sharingInputEdge,
            @ImageOutputConfig.RotationValue int parentTargetRotation, boolean isViewportSet,
            boolean skipMirroring) {
        return getChildrenOutConfigs(sharingInputEdge, mChildren, parentTargetRotation,
                isViewportSet, skipMirroring);
    }

    /**
     * Gets {@link OutConfig} for the given subset of children {@link UseCase}s based on the input
     * edge.
     */
    @NonNull Map<UseCase, OutConfig> getChildrenOutConfigs(
            @NonNull SurfaceEdge sharingInputEdge,
            @NonNull Collection<UseCase> children,
            @ImageOutputConfig.RotationValue int parentTargetRotation, boolean isViewportSet,
            boolean skipMirroring) {
        Map<UseCase, OutConfig> outConfigs = new HashMap<>();
        for (UseCase useCase : children) {
            OutConfig outConfig = calculateOutConfig(useCase, mResolutionsMerger,
                    mParentCamera, sharingInputEdge, parentTargetRotation, isViewportSet,
                    skipMirroring);
            updateVirtualCameraRotationDegrees(useCase);

            outConfigs.put(useCase, outConfig);
        }

        return outConfigs;
    }

    private void updateVirtualCameraRotationDegrees(UseCase useCase) {
        int childRotationDegrees = getChildRotationDegrees(useCase, mParentCamera);
        requireNonNull(mChildrenVirtualCameras.get(useCase))
                .setRotationDegrees(childRotationDegrees);
    }

    /**
     * Gets original selected size for children {@link UseCase} based on the input edge.
     */
    @NonNull Map<UseCase, Size> getSelectedChildSizes(@NonNull SurfaceEdge sharingInputEdge,
            boolean isViewportSet) {
        return getSelectedChildSizes(sharingInputEdge, mChildren, isViewportSet);
    }

    /**
     * Gets original selected size for the given subset of children {@link UseCase}s based on the
     * input edge.
     */
    @NonNull Map<UseCase, Size> getSelectedChildSizes(@NonNull SurfaceEdge sharingInputEdge,
            @NonNull Collection<UseCase> children, boolean isViewportSet) {
        Map<UseCase, Size> selectedChildSizes = new HashMap<>();
        for (UseCase useCase : children) {
            PreferredChildSize preferredChildSize = mResolutionsMerger
                    .getPreferredChildSize(
                            requireNonNull(mChildrenBindConfigsMap.get(useCase)),
                            sharingInputEdge.getCropRect(),
                            getRotationDegrees(sharingInputEdge.getSensorToBufferTransform()),
                            isViewportSet);
            selectedChildSizes.put(useCase, preferredChildSize.getOriginalSelectedChildSize());
            Logger.d(TAG,
                    "Selected child size: " + preferredChildSize.getOriginalSelectedChildSize()
                            + ", useCase: " + useCase);
        }
        return selectedChildSizes;
    }

    /**
     * Returns whether a sub-group stage input should be downscaled to satisfy {@code validator}.
     */
    boolean shouldDownscaleSubGroupForValidator(
            @NonNull Collection<UseCase> children,
            @NonNull Predicate<Size> validator) {
        List<UseCaseConfig<?>> childConfigs = new ArrayList<>(children.size());
        for (UseCase child : children) {
            childConfigs.add(requireNonNull(mChildrenBindConfigsMap.get(child)));
        }
        return mResolutionsMerger.shouldDownscaleForEffectValidator(childConfigs, validator);
    }

    @Nullable
    private Preview getPreviewFromChildren() {
        for (UseCase child : mChildren) {
            if (child instanceof Preview) {
                return (Preview) child;
            }
        }
        return null;
    }

    @NonNull DualOutConfig getChildPreviewOutConfig(
            @NonNull SurfaceEdge primaryInputSurfaceEdge,
            @NonNull SurfaceEdge secondaryInputSurfaceEdge,
            @ImageOutputConfig.RotationValue int parentTargetRotation,
            boolean isViewportSet
    ) {
        Preview preview = checkNotNull(getPreviewFromChildren());
        OutConfig primaryoutConfig = calculateOutConfig(
                preview, mResolutionsMerger,
                mParentCamera, primaryInputSurfaceEdge, parentTargetRotation, isViewportSet,
                /* skipMirroring */ false);
        OutConfig secondaryOutConfig = calculateOutConfig(
                preview, mResolutionsMerger,
                requireNonNull(mSecondaryParentCamera), secondaryInputSurfaceEdge,
                parentTargetRotation, isViewportSet, /* skipMirroring */ false);
        return DualOutConfig.of(primaryoutConfig, secondaryOutConfig);
    }

    @NonNull Map<UseCase, DualOutConfig> getChildrenOutConfigs(
            @NonNull SurfaceEdge primaryInputEdge,
            @NonNull SurfaceEdge secondaryInputEdge,
            @ImageOutputConfig.RotationValue int parentTargetRotation,
            boolean isViewportSet) {
        return getChildrenOutConfigs(primaryInputEdge, secondaryInputEdge, mChildren,
                parentTargetRotation, isViewportSet);
    }

    @NonNull Map<UseCase, DualOutConfig> getChildrenOutConfigs(
            @NonNull SurfaceEdge primaryInputEdge,
            @NonNull SurfaceEdge secondaryInputEdge,
            @NonNull Collection<UseCase> children,
            @ImageOutputConfig.RotationValue int parentTargetRotation,
            boolean isViewportSet) {
        Map<UseCase, DualOutConfig> outConfigs = new HashMap<>();
        for (UseCase useCase : children) {
            // primary
            OutConfig primaryOutConfig = calculateOutConfig(
                    useCase, mResolutionsMerger,
                    mParentCamera, primaryInputEdge,
                    parentTargetRotation, isViewportSet,
                    /* skipMirroring */ false);
            // secondary
            OutConfig secondaryOutConfig = calculateOutConfig(
                    useCase, requireNonNull(mSecondaryResolutionsMerger),
                    requireNonNull(mSecondaryParentCamera),
                    secondaryInputEdge,
                    parentTargetRotation, isViewportSet,
                    /* skipMirroring */ false);

            updateVirtualCameraRotationDegrees(useCase);
            outConfigs.put(useCase, DualOutConfig.of(
                    primaryOutConfig, secondaryOutConfig));
        }
        return outConfigs;
    }

    private @NonNull OutConfig calculateOutConfig(
            @NonNull UseCase useCase,
            @NonNull ResolutionsMerger resolutionsMerger,
            @NonNull CameraInternal cameraInternal,
            @NonNull SurfaceEdge cameraInputEdge,
            @ImageOutputConfig.RotationValue int parentTargetRotation,
            boolean isViewportSet,
            boolean skipMirroring) {
        // TODO: we might be able to extract parent rotation degrees from the input edge's
        //  sensor-to-buffer matrix and the mirroring bit.
        int parentRotationDegrees = cameraInternal.getCameraInfo()
                .getSensorRotationDegrees(parentTargetRotation);
        boolean parentIsMirrored = isMirrored(
                cameraInputEdge.getSensorToBufferTransform());
        PreferredChildSize preferredChildSize = resolutionsMerger
                .getPreferredChildSize(
                        requireNonNull(mChildrenBindConfigsMap.get(useCase)),
                        cameraInputEdge.getCropRect(),
                        getRotationDegrees(cameraInputEdge.getSensorToBufferTransform()),
                        isViewportSet);
        Rect cropRectBeforeScaling = preferredChildSize.getCropRectBeforeScaling();
        Size childSizeToScale = preferredChildSize.getChildSizeToScale();

        int childRotationDegrees = getChildRotationDegrees(useCase, cameraInternal);
        int childParentDelta = within360(cameraInputEdge.getRotationDegrees()
                + childRotationDegrees - parentRotationDegrees);
        // if not skipMirroring, we do the mirroring if the parent and the child disagrees.
        boolean doMirroring = !skipMirroring
                && (useCase.isMirroringRequired(cameraInternal) ^ parentIsMirrored);
        return OutConfig.of(
                getChildTargetType(useCase),
                getChildFormat(useCase),
                cropRectBeforeScaling,
                rotateSize(childSizeToScale, childParentDelta),
                childParentDelta,
                doMirroring);
    }

    /**
     * Updates children {@link SurfaceEdge}, selected sizes, and upstream effect state calculated
     * by {@link StreamSharing}.
     */
    void setChildrenEdges(@NonNull Map<UseCase, SurfaceEdge> childrenEdges,
            @NonNull Map<UseCase, @NonNull Size> selectedChildSizes,
            @NonNull Set<UseCase> effectAppliedChildren) {
        mChildrenEdges.clear();
        mChildrenEdges.putAll(childrenEdges);
        for (Map.Entry<UseCase, SurfaceEdge> entry : mChildrenEdges.entrySet()) {
            UseCase useCase = entry.getKey();
            SurfaceEdge surfaceEdge = entry.getValue();
            useCase.setHasUpstreamEffect(effectAppliedChildren.contains(useCase));
            useCase.setViewPortCropRect(surfaceEdge.getCropRect());
            useCase.setSensorToBufferTransformMatrix(surfaceEdge.getSensorToBufferTransform());
            StreamSpec streamSpec = getChildStreamSpec(useCase, surfaceEdge.getStreamSpec(),
                    selectedChildSizes);
            useCase.updateSuggestedStreamSpec(streamSpec, null);
            // Before the session starts, a child's SessionConfig may be stale, e.g. VideoCapture
            // creates its pipeline in onSessionStart(). The state is synced in
            // notifySessionStart() in that case.
            if (mIsInSession) {
                useCase.notifyState();
            }
        }
    }

    /**
     * Invokes {@link UseCase.StateChangeCallback#onUseCaseReset} for all children.
     */
    void resetChildren() {
        checkMainThread();
        for (UseCase useCase : mChildren) {
            onUseCaseReset(useCase);
        }
    }

    /**
     * Gets the callback for receiving parent camera's metadata.
     */
    @NonNull CameraCaptureCallback getParentMetadataCallback() {
        return mParentMetadataCallback;
    }

    // --- Handle children state change ---
    @MainThread
    @Override
    public void onUseCaseActive(@NonNull UseCase useCase) {
        checkMainThread();
        if (isUseCaseActive(useCase)) {
            return;
        }
        mChildrenActiveState.put(useCase, true);

        if (shouldUpdateConfigAndOutput(useCase)) {
            requestUpdateConfigAndOutput();
            return;
        }

        DeferrableSurface childSurface = getChildSurface(useCase);
        if (childSurface != null) {
            forceSetProvider(getUseCaseEdge(useCase), childSurface, useCase);
        }
    }

    @MainThread
    @Override
    public void onUseCaseInactive(@NonNull UseCase useCase) {
        checkMainThread();
        if (!isUseCaseActive(useCase)) {
            return;
        }
        mChildrenActiveState.put(useCase, false);
        getUseCaseEdge(useCase).disconnect();
    }

    @MainThread
    @Override
    public void onUseCaseUpdated(@NonNull UseCase useCase) {
        checkMainThread();
        if (!isUseCaseActive(useCase)) {
            // No-op if the child is inactive. It will connect when it becomes active.
            return;
        }

        if (shouldUpdateConfigAndOutput(useCase)) {
            requestUpdateConfigAndOutput();
            return;
        }

        SurfaceEdge edge = getUseCaseEdge(useCase);
        DeferrableSurface childSurface = getChildSurface(useCase);
        if (childSurface != null) {
            // If the child has a Surface, connect. VideoCapture uses this mechanism to
            // resume/start recording.
            forceSetProvider(edge, childSurface, useCase);
        } else {
            // If the child has no Surface, disconnect. VideoCapture uses this mechanism to
            // pause/stop recording.
            edge.disconnect();
        }
    }

    @MainThread
    @Override
    public void onUseCaseReset(@NonNull UseCase useCase) {
        checkMainThread();
        if (!isUseCaseActive(useCase)) {
            // No-op if the child is inactive. It will connect when it becomes active.
            return;
        }

        if (shouldUpdateConfigAndOutput(useCase)) {
            requestUpdateConfigAndOutput();
            return;
        }

        DeferrableSurface childSurface = getChildSurface(useCase);
        if (childSurface != null) {
            SurfaceEdge edge = getUseCaseEdge(useCase);
            forceSetProvider(edge, childSurface, useCase);
        }
    }

    // --- private methods ---

    @IntRange(from = 0, to = 359)
    private int getChildRotationDegrees(@NonNull UseCase child,
            @NonNull CameraInternal cameraInternal) {
        int childTargetRotation = ((ImageOutputConfig) child.getCurrentConfig())
                .getTargetRotation(Surface.ROTATION_0);
        return cameraInternal.getCameraInfo().getSensorRotationDegrees(childTargetRotation);
    }

    @NonNull
    private static StreamSpec getChildStreamSpec(@NonNull UseCase useCase,
            @NonNull StreamSpec baseStreamSpec, @NonNull Map<UseCase, Size> selectedChildSizes) {
        StreamSpec.Builder builder = baseStreamSpec.toBuilder();
        Size selectedChildSize = selectedChildSizes.get(useCase);
        if (selectedChildSize != null) {
            builder.setOriginalConfiguredResolution(selectedChildSize);
        }
        return builder.build();
    }

    private static int getChildFormat(@NonNull UseCase useCase) {
        return useCase instanceof ImageCapture ? ImageFormat.JPEG
                : INTERNAL_DEFINED_IMAGE_FORMAT_PRIVATE;
    }

    @CameraEffect.Targets
    private static int getChildTargetType(@NonNull UseCase useCase) {
        if (useCase instanceof Preview) {
            return PREVIEW;
        } else if (useCase instanceof ImageCapture) {
            return IMAGE_CAPTURE;
        } else {
            return VIDEO_CAPTURE;
        }
    }

    private static @NonNull Map<UseCase, UseCaseConfig<?>> toChildrenConfigsMap(
            @NonNull CameraInternal parentCamera, @NonNull Set<UseCase> children,
            @NonNull UseCaseConfigFactory useCaseConfigFactory,
            @NonNull Map<UseCase, Predicate<Size>> childrenEffectResolutionValidators) {
        Map<UseCase, UseCaseConfig<?>> result = new HashMap<>();
        for (UseCase useCase : children) {
            UseCaseConfig<?> defaultConfig = getChildDefaultConfig(
                    useCase, useCaseConfigFactory,
                    childrenEffectResolutionValidators.get(useCase));
            UseCaseConfig<?> config = useCase.mergeConfigs(parentCamera.getCameraInfoInternal(),
                    null, defaultConfig);
            result.put(useCase, config);
        }

        return result;
    }

    private static @Nullable UseCaseConfig<?> getChildDefaultConfig(
            @NonNull UseCase useCase,
            @NonNull UseCaseConfigFactory useCaseConfigFactory,
            @Nullable Predicate<Size> childEffectResolutionValidator) {
        UseCaseConfig<?> defaultConfig = useCase.getDefaultConfig(true, useCaseConfigFactory);
        if (childEffectResolutionValidator == null) {
            return defaultConfig;
        }
        MutableOptionsBundle mutableConfig = defaultConfig != null
                ? MutableOptionsBundle.from(defaultConfig)
                : MutableOptionsBundle.create();
        mutableConfig.insertOption(UseCaseConfig.OPTION_EFFECT_RESOLUTION_VALIDATOR,
                childEffectResolutionValidator);
        return useCase.getUseCaseConfigBuilder(mutableConfig).getUseCaseConfig();
    }

    private static int getHighestSurfacePriority(Set<UseCaseConfig<?>> childrenConfigs) {
        int highestPriority = 0;
        for (UseCaseConfig<?> childConfig : childrenConfigs) {
            highestPriority = Math.max(highestPriority,
                    childConfig.getSurfaceOccupancyPriority(0));
        }
        return highestPriority;
    }

    private @NonNull SurfaceEdge getUseCaseEdge(@NonNull UseCase useCase) {
        return requireNonNull(mChildrenEdges.get(useCase));
    }

    private boolean isUseCaseActive(@NonNull UseCase useCase) {
        return requireNonNull(mChildrenActiveState.get(useCase));
    }

    @MainThread
    private void forceSetProvider(@NonNull SurfaceEdge edge,
            @NonNull DeferrableSurface childSurface, @NonNull UseCase useCase) {
        edge.invalidate();
        try {
            edge.setProvider(childSurface);
        } catch (DeferrableSurface.SurfaceClosedException e) {
            // The Surface is closed by the child. This will happen when e.g. the child is Preview
            // with SurfaceView implementation, or its SurfaceProvider invalidated the
            // SurfaceRequest. Invoke the error listener so it will recreate the pipeline. Post it
            // since this may be called from a callback of the child's pipeline, e.g. when its
            // SurfaceRequest is invalidated, and skip it if the child has recreated its pipeline in
            // the meantime.
            mainThreadExecutor().execute(() -> {
                if (!Boolean.TRUE.equals(mChildrenActiveState.get(useCase))
                        || useCase.getCamera() != mChildrenVirtualCameras.get(useCase)
                        || getChildSurface(useCase) != childSurface) {
                    return;
                }
                SessionConfig sessionConfig = useCase.getSessionConfig();
                SessionConfig.ErrorListener errorListener = sessionConfig.getErrorListener();
                if (errorListener != null) {
                    errorListener.onError(sessionConfig,
                            SessionConfig.SessionError.SESSION_ERROR_SURFACE_NEEDS_RESET);
                }
            });
        }
    }

    /**
     * Gets the {@link DeferrableSurface} associated with the child.
     */
    @VisibleForTesting
    static @Nullable DeferrableSurface getChildSurface(@NonNull UseCase child) {
        // Get repeating Surface for preview & video, regular Surface for image capture.
        List<DeferrableSurface> surfaces = child instanceof ImageCapture
                ? child.getSessionConfig().getSurfaces() :
                child.getSessionConfig().getRepeatingCaptureConfig().getSurfaces();
        checkState(surfaces.size() <= 1);
        if (surfaces.size() == 1) {
            return surfaces.get(0);
        }
        return null;
    }

    CameraCaptureCallback createCameraCaptureCallback() {
        // Use static class + WeakReference to avoid the reference being held in
        // CameraCaptureCallback. On some device, the cameraCaptureCallback could be held in
        // camera framework.
        return new VirtualCameraCaptureCallback(this);
    }

    static class VirtualCameraCaptureCallback extends CameraCaptureCallback {
        private final WeakReference<VirtualCameraAdapter> mVirtualCameraAdapterRef;
        VirtualCameraCaptureCallback(VirtualCameraAdapter virtualCameraAdapter) {
            mVirtualCameraAdapterRef = new WeakReference<>(virtualCameraAdapter);
        }
        @Override
        public void onCaptureCompleted(int captureConfigId,
                @NonNull CameraCaptureResult cameraCaptureResult) {
            VirtualCameraAdapter virtualCameraAdapter = mVirtualCameraAdapterRef.get();
            if (virtualCameraAdapter != null) {
                for (UseCase child : virtualCameraAdapter.mChildren) {
                    sendCameraCaptureResultToChild(cameraCaptureResult,
                            child.getSessionConfig(), captureConfigId);
                }
            }
        }
    }

    static void sendCameraCaptureResultToChild(
            @NonNull CameraCaptureResult cameraCaptureResult,
            @NonNull SessionConfig sessionConfig,
            int captureConfigId) {
        for (CameraCaptureCallback callback :
                sessionConfig.getRepeatingCameraCaptureCallbacks()) {
            callback.onCaptureCompleted(captureConfigId, new VirtualCameraCaptureResult(
                    sessionConfig.getRepeatingCaptureConfig().getTagBundle(),
                    cameraCaptureResult));
        }
    }

    /**
     * Resolves target frame rate from use case configs.
     *
     * <p>Tries to return an intersected frame rate range in priority. If it can't be found, return
     * the smallest range that includes both frame rate ranges.
     */
    private static @NonNull Range<Integer> resolveTargetFrameRate(
            @NonNull Set<UseCaseConfig<?>> useCaseConfigs) {
        Range<Integer> resolvedTargetFrameRate = StreamSpec.FRAME_RATE_RANGE_UNSPECIFIED;

        for (UseCaseConfig<?> useCaseConfig : useCaseConfigs) {
            Range<Integer> targetFrameRate = requireNonNull(useCaseConfig.getTargetFrameRate(
                    resolvedTargetFrameRate));

            if (StreamSpec.FRAME_RATE_RANGE_UNSPECIFIED.equals(resolvedTargetFrameRate)) {
                resolvedTargetFrameRate = targetFrameRate;
                continue;
            }

            try {
                resolvedTargetFrameRate = resolvedTargetFrameRate.intersect(targetFrameRate);
            } catch (IllegalArgumentException e) {
                Logger.d(TAG,
                        "No intersected frame rate can be found from the target frame rate "
                                + "settings of the UseCases! Resolved: " + resolvedTargetFrameRate
                                + " <<>> " + targetFrameRate);
                return resolvedTargetFrameRate.extend(targetFrameRate);
            }
        }

        return resolvedTargetFrameRate;
    }

    @MainThread
    void updateChildrenPipelineConfigs() {
        checkMainThread();
        mChildrenPipelineConfigsMap.clear();
        for (UseCase useCase : mChildren) {
            mChildrenPipelineConfigsMap.put(useCase, useCase.getCurrentConfig());
        }
    }

    @MainThread
    void clearChildrenPipelineConfigs() {
        checkMainThread();
        mChildrenPipelineConfigsMap.clear();
    }

    @MainThread
    private void requestUpdateConfigAndOutput() {
        checkMainThread();
        if (mPendingUpdateConfigAndOutput) {
            return;
        }
        mPendingUpdateConfigAndOutput = true;
        CameraXExecutors.mainThreadExecutor().execute(() -> {
            if (mPendingUpdateConfigAndOutput) {
                mPendingUpdateConfigAndOutput = false;
                mStreamSharingControl.updateConfigAndOutput();
            }
        });
    }

    private boolean shouldUpdateConfigAndOutput(@NonNull UseCase useCase) {
        checkMainThread();
        UseCaseConfig<?> pipelineConfig = mChildrenPipelineConfigsMap.get(useCase);
        if (pipelineConfig == null) {
            return true;
        }
        UseCaseConfig<?> currentConfig = useCase.getCurrentConfig();
        return getMirrorMode(pipelineConfig) != getMirrorMode(currentConfig);
    }

    @MirrorMode.Mirror
    private static int getMirrorMode(@NonNull UseCaseConfig<?> config) {
        if (config instanceof ImageOutputConfig) {
            return ((ImageOutputConfig) config).getMirrorMode(MirrorMode.MIRROR_MODE_UNSPECIFIED);
        }
        return MirrorMode.MIRROR_MODE_UNSPECIFIED;
    }
}
