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
import static androidx.camera.core.MirrorMode.MIRROR_MODE_ON_FRONT_ONLY;
import static androidx.camera.core.impl.CaptureConfig.TEMPLATE_TYPE_NONE;
import static androidx.camera.core.impl.ImageFormatConstants.INTERNAL_DEFINED_IMAGE_FORMAT_PRIVATE;
import static androidx.camera.core.impl.ImageInputConfig.OPTION_INPUT_FORMAT;
import static androidx.camera.core.impl.ImageOutputConfig.OPTION_MIRROR_MODE;
import static androidx.camera.core.impl.SessionConfig.getHigherPriorityTemplateType;
import static androidx.camera.core.impl.UseCaseConfig.OPTION_CAPTURE_TYPE;
import static androidx.camera.core.impl.UseCaseConfig.OPTION_STREAM_USE_CASE;
import static androidx.camera.core.impl.utils.Threads.checkMainThread;
import static androidx.camera.core.impl.utils.TransformUtils.getRotatedSize;
import static androidx.camera.core.impl.utils.TransformUtils.isAspectRatioMatchingWithRoundingError;
import static androidx.camera.core.impl.utils.TransformUtils.sizeToRect;
import static androidx.core.util.Preconditions.checkNotNull;
import static androidx.core.util.Preconditions.checkState;

import static java.util.Collections.emptySet;
import static java.util.Collections.singleton;
import static java.util.Collections.singletonList;
import static java.util.Objects.requireNonNull;

import android.graphics.Rect;
import android.util.Log;
import android.util.Size;

import androidx.annotation.IntRange;
import androidx.annotation.MainThread;
import androidx.annotation.RestrictTo;
import androidx.annotation.VisibleForTesting;
import androidx.camera.core.CameraEffect;
import androidx.camera.core.CompositionSettings;
import androidx.camera.core.DynamicRange;
import androidx.camera.core.ImageCapture;
import androidx.camera.core.Logger;
import androidx.camera.core.MirrorMode;
import androidx.camera.core.UseCase;
import androidx.camera.core.impl.CameraInfoInternal;
import androidx.camera.core.impl.CameraInternal;
import androidx.camera.core.impl.Config;
import androidx.camera.core.impl.DeferrableSurface;
import androidx.camera.core.impl.ImageFormatConstants;
import androidx.camera.core.impl.ImageOutputConfig;
import androidx.camera.core.impl.MutableConfig;
import androidx.camera.core.impl.MutableOptionsBundle;
import androidx.camera.core.impl.OptionsBundle;
import androidx.camera.core.impl.SessionConfig;
import androidx.camera.core.impl.StreamSpec;
import androidx.camera.core.impl.StreamUseCase;
import androidx.camera.core.impl.UseCaseConfig;
import androidx.camera.core.impl.UseCaseConfigFactory;
import androidx.camera.core.impl.utils.futures.Futures;
import androidx.camera.core.internal.CameraUseCaseAdapter;
import androidx.camera.core.processing.DefaultSurfaceProcessor;
import androidx.camera.core.processing.SurfaceEdge;
import androidx.camera.core.processing.SurfaceProcessorNode;
import androidx.camera.core.processing.concurrent.DualOutConfig;
import androidx.camera.core.processing.concurrent.DualSurfaceProcessor;
import androidx.camera.core.processing.concurrent.DualSurfaceProcessorNode;
import androidx.camera.core.processing.util.OutConfig;
import androidx.core.util.Predicate;

import com.google.common.util.concurrent.ListenableFuture;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * A {@link UseCase} that shares one PRIV stream to multiple children {@link UseCase}s.
 */
public class StreamSharing extends UseCase {
    private static final String TAG = "StreamSharing";
    private final @NonNull StreamSharingConfig mDefaultConfig;
    @CameraEffect.Targets
    private final int mTargets;
    private final @NonNull Set<Integer> mSupportedEffectTargets;

    private final @NonNull VirtualCameraAdapter mVirtualCameraAdapter;
    // The composition settings of primary camera in dual camera case.
    private @NonNull CompositionSettings mCompositionSettings;
    // The composition settings of secondary camera in dual camera case.
    private @NonNull CompositionSettings mSecondaryCompositionSettings;
    // Node that applies effect to the input.
    private @Nullable SurfaceProcessorNode mEffectNode;
    // Effect applied to a sub-group (>= 2) of children when no top-level effect covers all.
    private final @Nullable CameraEffect mSubSharingEffect;
    // Node that applies sub-group effect before Stage 2 copy (ONE_FOR_ALL_TARGETS).
    private @Nullable SurfaceProcessorNode mSubSharingEffectNode;
    // Node that outputs processed frames to the sub-group children (and takes JPEG snapshots).
    private @Nullable SurfaceProcessorNode mSubSharingNode;
    // Node that shares a single stream to multiple UseCases.
    private @Nullable SurfaceProcessorNode mSharingNode;
    // Node that shares dual streams to multiple UseCases.
    private @Nullable DualSurfaceProcessorNode mDualSharingNode;
    // Node that shares a dual stream to multiple UseCases when effect is enabled
    private @Nullable SurfaceProcessorNode mDualSharingNodeForEffect;
    // The input edge that connects to the camera.
    private @Nullable SurfaceEdge mCameraEdge;
    // The input edge that connects to the secondary camera in dual camera case.
    private @Nullable SurfaceEdge mSecondaryCameraEdge;
    // The input edge of the sharing node.
    private @Nullable SurfaceEdge mSharingInputEdge;
    // The input edge passed from Stage 1 to Stage 2 sub-group sharing.
    private @Nullable SurfaceEdge mSubSharingInputEdge;
    // The edge transformed by mSubSharingEffectNode before Stage 2 copy.
    private @Nullable SurfaceEdge mSubSharingEffectEdge;
    // The input edge of the secondary sharing node in dual camera case.
    private @Nullable SurfaceEdge mSecondarySharingInputEdge;
    // The edge processed by the dual processor. This is used when effect is enabled.
    private @Nullable SurfaceEdge mDualProcessedEdge;
    // The input edge to be shared by multiple children use cases. This is used in dual camera case
    // with effect enabled.
    private @Nullable SurfaceEdge mDualSharingInputEdgeForEffect;

    @SuppressWarnings("WeakerAccess") // Synthetic access
    SessionConfig.Builder mSessionConfigBuilder;
    @SuppressWarnings("WeakerAccess") // Synthetic access
    SessionConfig.Builder mSecondarySessionConfigBuilder;

    private SessionConfig.@Nullable CloseableErrorListener mCloseableErrorListener;

    private static StreamSharingConfig getDefaultConfig(Set<UseCase> children) {
        MutableConfig mutableConfig = new StreamSharingBuilder().getMutableConfig();
        mutableConfig.insertOption(OPTION_INPUT_FORMAT,
                ImageFormatConstants.INTERNAL_DEFINED_IMAGE_FORMAT_PRIVATE);
        List<UseCaseConfigFactory.CaptureType> captureTypes = new ArrayList<>();
        for (UseCase child : children) {
            if (child.getCurrentConfig().containsOption(OPTION_CAPTURE_TYPE)) {
                captureTypes.add(child.getCurrentConfig().getCaptureType());
            } else {
                Log.e(TAG, "A child does not have capture type.");
            }
        }
        mutableConfig.insertOption(StreamSharingConfig.OPTION_CAPTURE_TYPES, captureTypes);
        mutableConfig.insertOption(OPTION_MIRROR_MODE, MIRROR_MODE_ON_FRONT_ONLY);
        mutableConfig.insertOption(OPTION_STREAM_USE_CASE, StreamUseCase.PREVIEW_VIDEO_STILL);
        return new StreamSharingConfig(OptionsBundle.from(mutableConfig));
    }

    /**
     * Constructs a {@link StreamSharing} with a parent {@link CameraInternal}, children
     * {@link UseCase}s, the active {@link CameraEffect}s used to resolve the sub-group effect and
     * child effect resolution validators, and a {@link UseCaseConfigFactory} for getting default
     * {@link UseCase} configurations.
     */
    public StreamSharing(@NonNull CameraInternal camera,
            @Nullable CameraInternal secondaryCamera,
            @NonNull CompositionSettings compositionSettings,
            @NonNull CompositionSettings secondaryCompositionSettings,
            @NonNull Set<UseCase> children,
            @NonNull List<CameraEffect> effects,
            @NonNull UseCaseConfigFactory useCaseConfigFactory) {
        super(getDefaultConfig(children));
        mDefaultConfig = getDefaultConfig(children);
        // Must initialize before VirtualCameraAdapter, whose validator resolution queries
        // isEffectTargetsSupported() on this StreamSharing instance.
        mTargets = resolveTargets(children);
        mSupportedEffectTargets = singleton(mTargets);
        mSubSharingEffect = resolveSubSharingEffect(children, effects);
        mCompositionSettings = compositionSettings;
        mSecondaryCompositionSettings = secondaryCompositionSettings;
        mVirtualCameraAdapter = new VirtualCameraAdapter(
                camera, secondaryCamera, children, useCaseConfigFactory,
                resolveChildrenEffectResolutionValidators(children, effects, mSubSharingEffect),
                new Control() {
                    @Override
                    public @NonNull ListenableFuture<Void> jpegSnapshot(
                            @IntRange(from = 0, to = 100) int jpegQuality,
                            @IntRange(from = 0, to = 359) int rotationDegrees) {
                        SurfaceProcessorNode snapshotNode = getSnapshotNode();
                        if (snapshotNode != null) {
                            return snapshotNode.getSurfaceProcessor().snapshot(
                                    jpegQuality, rotationDegrees);
                        } else {
                            return Futures.immediateFailedFuture(new Exception(
                                    "Failed to take picture: pipeline is not ready."));
                        }
                    }

                    @Override
                    public void updateConfigAndOutput() {
                        checkMainThread();
                        if (getCamera() == null) {
                            return;
                        }
                        Logger.d(TAG, "StreamSharing.Control updateConfigAndOutput");
                        StreamSharing.this.updateConfigAndOutput(
                                getCameraId(), getSecondaryCameraId(), getCurrentConfig(),
                                requireNonNull(getAttachedStreamSpec()),
                                getSecondaryAttachedStreamSpec());
                        notifyReset();
                        // Connect the latest {@link Surface} to newly created children edges.
                        mVirtualCameraAdapter.resetChildren();
                    }
                });

        updateFeatureGroup(children);
    }

    /**
     * Updates the feature group of the StreamSharing based on its children.
     *
     * <p>The feature group is used to determine which features are available for this
     * UseCase. By design, it should be consistent across all children already.
     *
     * @param children The set of child UseCases from which to derive the feature group.
     */
    public void updateFeatureGroup(@NonNull Set<UseCase> children) {
        // All use cases should have same feature group, so using only the first child
        setFeatureGroup(children.iterator().next().getFeatureGroup());
    }

    /**
     * Updates the composition settings.
     */
    public void updateCompositionSettings(
            @NonNull CompositionSettings primaryCompositionSettings,
            @NonNull CompositionSettings secondaryCompositionSettings) {
        mCompositionSettings = primaryCompositionSettings;
        mSecondaryCompositionSettings = secondaryCompositionSettings;
        if (mDualSharingNode != null) {
            mDualSharingNode.updateCompositionSettings(
                    primaryCompositionSettings, secondaryCompositionSettings);
        }
    }

    @Override
    public @Nullable UseCaseConfig<?> getDefaultConfig(boolean applyDefaultConfig,
            @NonNull UseCaseConfigFactory factory) {
        // The shared stream optimizes for VideoCapture.
        Config captureConfig = factory.getConfig(
                mDefaultConfig.getCaptureType(),
                ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY);

        if (applyDefaultConfig) {
            captureConfig = Config.mergeConfigs(captureConfig, mDefaultConfig.getConfig());
        }
        return captureConfig == null ? null :
                getUseCaseConfigBuilder(captureConfig).getUseCaseConfig();
    }

    @Override
    public UseCaseConfig.@NonNull Builder<?, ?, ?> getUseCaseConfigBuilder(@NonNull Config config) {
        return new StreamSharingBuilder(MutableOptionsBundle.from(config));
    }

    @Override
    protected @NonNull UseCaseConfig<?> onMergeConfig(@NonNull CameraInfoInternal cameraInfo,
            UseCaseConfig.@NonNull Builder<?, ?, ?> builder) {
        mVirtualCameraAdapter.mergeChildrenConfigs(builder.getMutableConfig());
        return builder.getUseCaseConfig();
    }

    @Override
    protected @NonNull StreamSpec onSuggestedStreamSpecUpdated(
            @NonNull StreamSpec primaryStreamSpec,
            @Nullable StreamSpec secondaryStreamSpec) {
        Logger.d(TAG, "onSuggestedStreamSpecUpdated: primaryStreamSpec = " + primaryStreamSpec
                + ", secondaryStreamSpec " + secondaryStreamSpec);
        updateConfigAndOutput(
                getCameraId(),
                getSecondaryCameraId(),
                getCurrentConfig(),
                primaryStreamSpec, secondaryStreamSpec);
        notifyActive();
        return primaryStreamSpec;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    protected @NonNull StreamSpec onSuggestedStreamSpecImplementationOptionsUpdated(
            @NonNull Config config) {
        mSessionConfigBuilder.addImplementationOptions(config);
        updateSessionConfig(List.of(mSessionConfigBuilder.build()));
        return requireNonNull(getAttachedStreamSpec()).toBuilder()
                .setImplementationOptions(config).build();
    }

    @Override
    public void onBind() {
        super.onBind();
        mVirtualCameraAdapter.bindChildren();
    }

    @Override
    public void onUnbind() {
        super.onUnbind();
        clearPipeline();
        mVirtualCameraAdapter.unbindChildren();
    }

    @Override
    @MainThread
    public void onSessionStart() {
        super.onSessionStart();
        mVirtualCameraAdapter.notifySessionStart();
    }

    @Override
    @MainThread
    public void onSessionStop() {
        super.onSessionStop();
        mVirtualCameraAdapter.notifySessionStop();
    }

    @Override
    public void onCameraControlReady() {
        super.onCameraControlReady();
        mVirtualCameraAdapter.notifyCameraControlReady();
    }

    public @NonNull Set<UseCase> getChildren() {
        return mVirtualCameraAdapter.getChildren();
    }

    /**
     * Returns whether the children's configured effect resolution validators match those resolved
     * from the given {@link CameraEffect} list.
     */
    public boolean hasSameChildrenEffectResolutionValidators(@NonNull List<CameraEffect> effects) {
        Set<UseCase> children = getChildren();
        return mVirtualCameraAdapter.hasSameChildrenEffectResolutionValidators(
                resolveChildrenEffectResolutionValidators(
                        children, effects, resolveSubSharingEffect(children, effects)));
    }

    /**
     * Returns whether the configured sub-group {@link CameraEffect} matches the one resolved from
     * the given {@link CameraEffect} list.
     */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public boolean hasSameSubSharingEffect(@NonNull List<CameraEffect> effects) {
        return Objects.equals(mSubSharingEffect, resolveSubSharingEffect(getChildren(), effects));
    }

    /**
     * Gets the {@link CameraEffect} applied to a sub-group of children, or {@code null} if none.
     */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public @Nullable CameraEffect getSubSharingEffect() {
        return mSubSharingEffect;
    }

    private @Nullable CameraEffect resolveSubSharingEffect(
            @NonNull Set<UseCase> children,
            @NonNull List<CameraEffect> effects) {
        for (CameraEffect effect : effects) {
            if (isEffectTargetsSupported(effect.getTargets())) {
                return null;
            }
        }
        CameraEffect matched = null;
        for (CameraEffect effect : effects) {
            int matchCount = 0;
            for (UseCase child : children) {
                if (child.isEffectTargetsSupported(effect.getTargets())) {
                    matchCount++;
                }
            }
            if (matchCount >= 2) {
                checkState(matched == null,
                        "Multiple effects match a sub-group of StreamSharing children.");
                matched = effect;
            }
        }
        return matched;
    }

    /**
     * Resolves the effect resolution validator for each child, using the same effect assignment
     * as {@link CameraUseCaseAdapter#resolveEffects}.
     *
     * <p>Called before {@code mVirtualCameraAdapter} is initialized, so {@code children} is used
     * directly rather than {@link #getChildren()}.
     *
     * <p>A child without its own effect inherits the validator of the sub-group effect (if part of
     * a matched sub-group) or top-level effect applied to this {@link StreamSharing}, since the
     * child's output is derived from the shared stream.
     */
    private @NonNull Map<UseCase, Predicate<Size>> resolveChildrenEffectResolutionValidators(
            @NonNull Set<UseCase> children,
            @NonNull List<CameraEffect> effects,
            @Nullable CameraEffect subSharingEffect) {
        CameraEffect sharingEffect = null;
        List<CameraEffect> remaining = new ArrayList<>(effects.size());
        for (CameraEffect effect : effects) {
            if (isEffectTargetsSupported(effect.getTargets())) {
                checkState(sharingEffect == null,
                        this + " already has effect" + sharingEffect);
                sharingEffect = effect;
            } else {
                remaining.add(effect);
            }
        }
        if (subSharingEffect != null) {
            remaining.remove(subSharingEffect);
        }
        Map<UseCase, CameraEffect> childEffects = new HashMap<>();
        for (UseCase child : children) {
            for (CameraEffect effect : remaining) {
                if (child.isEffectTargetsSupported(effect.getTargets())) {
                    checkState(!childEffects.containsKey(child),
                            child + " already has effect" + childEffects.get(child));
                    childEffects.put(child, effect);
                }
            }
        }
        Predicate<Size> parentValidator =
                sharingEffect != null ? sharingEffect.getResolutionValidator() : null;
        Predicate<Size> subSharingValidator =
                subSharingEffect != null ? subSharingEffect.getResolutionValidator() : null;
        Map<UseCase, Predicate<Size>> validators = new HashMap<>();
        for (UseCase child : children) {
            CameraEffect childEffect = childEffects.get(child);
            Predicate<Size> validator;
            if (childEffect != null) {
                validator = childEffect.getResolutionValidator();
            } else if (subSharingEffect != null
                    && child.isEffectTargetsSupported(subSharingEffect.getTargets())) {
                validator = subSharingValidator;
            } else {
                validator = parentValidator;
            }
            if (validator != null) {
                validators.put(child, validator);
            }
        }
        return validators;
    }

    /**
     * Returns the effect target combinations supported by this {@link StreamSharing}.
     *
     * <p>An effect applied to {@link StreamSharing} processes the shared stream upstream of all
     * children, so its targets must cover every child's target type: {@link CameraEffect#PREVIEW}
     * plus {@link CameraEffect#VIDEO_CAPTURE} and/or {@link CameraEffect#IMAGE_CAPTURE} when
     * present among the children. An effect that targets a subset (such as
     * {@link CameraEffect#PREVIEW} | {@link CameraEffect#IMAGE_CAPTURE} when {@code VideoCapture}
     * is also a child) is excluded here so it applies either via sub-group sharing or directly to
     * the matching child.
     */
    @Override
    public @NonNull Set<Integer> getSupportedEffectTargets() {
        return mSupportedEffectTargets;
    }

    @CameraEffect.Targets
    private static int resolveTargets(@NonNull Set<UseCase> children) {
        // Require PREVIEW plus any non-preview child targets so a narrower effect does not leak
        // onto unrelated child streams (e.g., a PREVIEW-only effect reaching VideoCapture).
        int targets = PREVIEW;
        for (UseCase child : children) {
            if (child.isEffectTargetsSupported(VIDEO_CAPTURE)) {
                targets |= VIDEO_CAPTURE;
            }
            if (child.isEffectTargetsSupported(IMAGE_CAPTURE)) {
                targets |= IMAGE_CAPTURE;
            }
        }
        return targets;
    }

    @MainThread
    private @NonNull List<SessionConfig> createPipelineAndUpdateChildrenSpecs(
            @NonNull String cameraId,
            @Nullable String secondaryCameraId,
            @NonNull UseCaseConfig<?> config,
            @NonNull StreamSpec primaryStreamSpec,
            @Nullable StreamSpec secondaryStreamSpec) {
        checkMainThread();
        clearPipeline();

        mVirtualCameraAdapter.updateChildrenPipelineConfigs();

        if (secondaryStreamSpec == null) {
            // primary
            SurfaceEdge inputSurfaceEdge = createPrimaryCameraInputSurface(cameraId,
                    secondaryCameraId, config, primaryStreamSpec, null);

            // sharing node
            mSharingNode = createEffectOrCopyNode(requireNonNull(getCamera()), primaryStreamSpec);

            transformAndOutputToChildUseCases(inputSurfaceEdge, mSharingNode,
                    primaryStreamSpec,
                    // Use children useCases's mirroring for single camera stream sharing.
                    /* skipMirroring */ false);
            return List.of(mSessionConfigBuilder.build());
        } else {
            // primary
            SurfaceEdge inputSurfacePrimary =
                    createPrimaryCameraInputSurface(cameraId, secondaryCameraId, config,
                            primaryStreamSpec, secondaryStreamSpec);

            // secondary
            SurfaceEdge inputSurfaceSecondary =
                    createSecondaryCameraInputSurface(cameraId, secondaryCameraId, config,
                            primaryStreamSpec, secondaryStreamSpec);

            // Dual sharing node
            mDualSharingNode = createDualSharingNode(
                    requireNonNull(getCamera()),
                    requireNonNull(getSecondaryCamera()),
                    primaryStreamSpec, // use primary stream spec
                    mCompositionSettings,
                    mSecondaryCompositionSettings);

            transformDualSurfacesAndOutputToChildUseCases(inputSurfacePrimary,
                    inputSurfaceSecondary, mDualSharingNode, primaryStreamSpec);
            return List.of(mSessionConfigBuilder.build(),
                    mSecondarySessionConfigBuilder.build());
        }
    }

    private void transformAndOutputToChildUseCases(
            @NonNull SurfaceEdge inputSurfaceEdge,
            @NonNull SurfaceProcessorNode processorNode,
            @NonNull StreamSpec streamSpec,
            boolean skipMirroring) {
        boolean isViewportSet = getViewPortCropRect() != null;
        if (getEffect() == null && mSubSharingEffect != null) {
            Set<UseCase> subGroupChildren = new HashSet<>();
            Set<UseCase> directChildren = new HashSet<>();
            partitionSubSharingChildren(mSubSharingEffect, subGroupChildren, directChildren);
            if (subGroupChildren.size() >= 2 && !directChildren.isEmpty()) {
                Map<UseCase, OutConfig> directOutConfigMap =
                        mVirtualCameraAdapter.getChildrenOutConfigs(inputSurfaceEdge,
                                directChildren, getTargetRotationInternal(), isViewportSet,
                                skipMirroring);
                OutConfig subGroupOutConfig = createSubGroupOutConfig(
                        inputSurfaceEdge, subGroupChildren, mSubSharingEffect);
                List<OutConfig> stage1OutConfigs = new ArrayList<>(directOutConfigMap.values());
                stage1OutConfigs.add(subGroupOutConfig);

                SurfaceProcessorNode.Out stage1Out = processorNode.transform(
                        SurfaceProcessorNode.In.of(inputSurfaceEdge, stage1OutConfigs));
                Map<UseCase, SurfaceEdge> outputEdges = new HashMap<>();
                for (Map.Entry<UseCase, OutConfig> entry : directOutConfigMap.entrySet()) {
                    outputEdges.put(entry.getKey(), stage1Out.get(entry.getValue()));
                }
                mSubSharingInputEdge = requireNonNull(stage1Out.get(subGroupOutConfig));

                applySubGroupOutputsAndSelectChildSizes(inputSurfaceEdge, mSubSharingInputEdge,
                        directChildren, subGroupChildren, mSubSharingEffect, streamSpec,
                        isViewportSet, skipMirroring, outputEdges);
                return;
            }
        }

        Map<UseCase, OutConfig> outConfigMap =
                mVirtualCameraAdapter.getChildrenOutConfigs(inputSurfaceEdge,
                        getTargetRotationInternal(), isViewportSet, skipMirroring);
        SurfaceProcessorNode.Out out = processorNode.transform(
                SurfaceProcessorNode.In.of(inputSurfaceEdge,
                        new ArrayList<>(outConfigMap.values())));

        Map<UseCase, SurfaceEdge> outputEdges = new HashMap<>();
        for (Map.Entry<UseCase, OutConfig> entry : outConfigMap.entrySet()) {
            outputEdges.put(entry.getKey(), out.get(entry.getValue()));
        }

        Map<UseCase, Size> selectedChildSizeMap = mVirtualCameraAdapter.getSelectedChildSizes(
                inputSurfaceEdge, isViewportSet);

        CameraEffect effect = getEffect();
        Set<UseCase> effectAppliedChildren =
                effect != null && effect.getTransformation()
                        != CameraEffect.TRANSFORMATION_PASSTHROUGH
                        ? getChildren()
                        : emptySet();
        mVirtualCameraAdapter.setChildrenEdges(outputEdges, selectedChildSizeMap,
                effectAppliedChildren);
    }

    private void partitionSubSharingChildren(
            @NonNull CameraEffect subSharingEffect,
            @NonNull Set<UseCase> subGroupChildren,
            @NonNull Set<UseCase> directChildren) {
        for (UseCase child : getChildren()) {
            if (child.isEffectTargetsSupported(subSharingEffect.getTargets())) {
                subGroupChildren.add(child);
            } else {
                directChildren.add(child);
            }
        }
    }

    private @NonNull OutConfig createSubGroupOutConfig(
            @NonNull SurfaceEdge inputSurfaceEdge,
            @NonNull Set<UseCase> subGroupChildren,
            @NonNull CameraEffect subSharingEffect) {
        Size inputSize = inputSurfaceEdge.getStreamSpec().getResolution();
        Size subGroupSize = resolveSubGroupResolution(
                inputSurfaceEdge, subGroupChildren, subSharingEffect);
        return OutConfig.of(
                resolveTargets(subGroupChildren),
                inputSurfaceEdge.getFormat(),
                sizeToRect(inputSize),
                subGroupSize,
                /* rotationDegrees= */ 0,
                /* mirroring= */ false,
                /* shouldRespectInputCropRect= */ true);
    }

    private @NonNull Size resolveSubGroupResolution(
            @NonNull SurfaceEdge inputSurfaceEdge,
            @NonNull Set<UseCase> subGroupChildren,
            @NonNull CameraEffect subSharingEffect) {
        Size inputSize = inputSurfaceEdge.getStreamSpec().getResolution();
        Predicate<Size> validator = subSharingEffect.getResolutionValidator();
        if (validator == null || validator.test(inputSize)
                || !mVirtualCameraAdapter.shouldDownscaleSubGroupForValidator(
                        subGroupChildren, validator)) {
            return inputSize;
        }
        Size bestSize = null;
        long bestArea = -1L;
        List<Size> supportedSizes = requireNonNull(getCamera()).getCameraInfoInternal()
                .getSupportedResolutions(inputSurfaceEdge.getFormat());
        for (Size candidate : supportedSizes) {
            if (candidate.getWidth() <= inputSize.getWidth()
                    && candidate.getHeight() <= inputSize.getHeight()
                    && isAspectRatioMatchingWithRoundingError(inputSize, candidate)
                    && validator.test(candidate)) {
                long area = (long) candidate.getWidth() * candidate.getHeight();
                if (area > bestArea) {
                    bestArea = area;
                    bestSize = candidate;
                }
            }
        }
        if (bestSize == null) {
            Logger.w(TAG, "No supported size satisfies sub-group effect resolution validator; "
                    + "keeping " + inputSize);
            return inputSize;
        }
        return bestSize;
    }

    private void applySubGroupOutputsAndSelectChildSizes(
            @NonNull SurfaceEdge stage1InputEdge,
            @NonNull SurfaceEdge subInputSurfaceEdge,
            @NonNull Set<UseCase> directChildren,
            @NonNull Set<UseCase> subGroupChildren,
            @NonNull CameraEffect subSharingEffect,
            @NonNull StreamSpec streamSpec,
            boolean isViewportSet,
            boolean skipMirroring,
            @NonNull Map<UseCase, SurfaceEdge> outputEdges) {
        SurfaceEdge subInputEdge = transformSubGroupAndOutput(subInputSurfaceEdge,
                subGroupChildren, subSharingEffect, streamSpec, isViewportSet, skipMirroring,
                outputEdges);
        Map<UseCase, Size> selectedChildSizeMap = new HashMap<>(
                mVirtualCameraAdapter.getSelectedChildSizes(stage1InputEdge,
                        directChildren, isViewportSet));
        selectedChildSizeMap.putAll(mVirtualCameraAdapter.getSelectedChildSizes(
                subInputEdge, subGroupChildren, isViewportSet));
        Set<UseCase> effectAppliedChildren =
                subSharingEffect.getTransformation() != CameraEffect.TRANSFORMATION_PASSTHROUGH
                        ? subGroupChildren
                        : emptySet();
        mVirtualCameraAdapter.setChildrenEdges(outputEdges, selectedChildSizeMap,
                effectAppliedChildren);
    }

    private @NonNull SurfaceEdge transformSubGroupAndOutput(
            @NonNull SurfaceEdge subInputSurfaceEdge,
            @NonNull Set<UseCase> subGroupChildren,
            @NonNull CameraEffect subSharingEffect,
            @NonNull StreamSpec streamSpec,
            boolean isViewportSet,
            boolean skipMirroring,
            @NonNull Map<UseCase, SurfaceEdge> outputEdges) {
        CameraInternal camera = requireNonNull(getCamera());
        SurfaceEdge subInputEdge;
        if (subSharingEffect.getOutputOption() == CameraEffect.OUTPUT_OPTION_ONE_FOR_EACH_TARGET) {
            mSubSharingNode = new SurfaceProcessorNode(camera,
                    subSharingEffect.createSurfaceProcessorInternal(), TAG);
            subInputEdge = subInputSurfaceEdge;
        } else {
            if (subSharingEffect.getTransformation() == CameraEffect.TRANSFORMATION_PASSTHROUGH) {
                subInputEdge = subInputSurfaceEdge;
            } else {
                mSubSharingEffectNode = new SurfaceProcessorNode(camera,
                        subSharingEffect.createSurfaceProcessorInternal(), TAG);
                mSubSharingEffectEdge = transformWithEffectNode(subInputSurfaceEdge,
                        mSubSharingEffectNode, subSharingEffect,
                        resolveTargets(subGroupChildren));
                subInputEdge = mSubSharingEffectEdge;
            }
            mSubSharingNode = new SurfaceProcessorNode(camera,
                    DefaultSurfaceProcessor.Factory.newInstance(streamSpec.getDynamicRange()),
                    TAG);
        }

        Map<UseCase, OutConfig> subOutConfigMap = mVirtualCameraAdapter.getChildrenOutConfigs(
                subInputEdge, subGroupChildren, getTargetRotationInternal(), isViewportSet,
                skipMirroring);
        SurfaceProcessorNode.Out subOut = mSubSharingNode.transform(
                SurfaceProcessorNode.In.of(subInputEdge,
                        new ArrayList<>(subOutConfigMap.values())));
        for (Map.Entry<UseCase, OutConfig> entry : subOutConfigMap.entrySet()) {
            outputEdges.put(entry.getKey(), subOut.get(entry.getValue()));
        }
        return subInputEdge;
    }

    private void transformDualSurfacesAndOutputToChildUseCases(SurfaceEdge inputSurfacePrimary,
            SurfaceEdge inputSurfaceSecondary, DualSurfaceProcessorNode dualProcessorNode,
            StreamSpec streamSpec) {
        if (getEffect() != null) {
            boolean isViewportSet = getViewPortCropRect() != null;
            // When Effect is enabled, apply dual processing on Preview stream only,
            // and then apply the effect and copy the processed stream to child useCases.
            // If effect is OUTPUT_OPTION_ONE_FOR_EACH_TARGET type, then let the effect do the
            // copy instead.
            DualOutConfig dualOutConfig = mVirtualCameraAdapter
                    .getChildPreviewOutConfig(
                            inputSurfacePrimary, inputSurfaceSecondary,
                            getTargetRotationInternal(), isViewportSet);

            DualSurfaceProcessorNode.Out out = dualProcessorNode.transform(
                    DualSurfaceProcessorNode.In.of(
                            inputSurfacePrimary,
                            inputSurfaceSecondary,
                            singletonList(dualOutConfig)));

            mDualProcessedEdge = out.values().iterator().next();

            if (getEffect().getOutputOption() == CameraEffect.OUTPUT_OPTION_ONE_FOR_EACH_TARGET) {
                // Let the Effect output to children edges directly.
                mDualSharingInputEdgeForEffect = mDualProcessedEdge;
            } else {
                // Effect can't output to multiple edges, so we apply the effect and the copy by
                // ourselves
                mDualSharingInputEdgeForEffect = getEffectTransformedEdge(
                        requireNonNull(mDualProcessedEdge), requireNonNull(getCamera()));
            }

            mDualSharingNodeForEffect = createEffectOrCopyNode(
                    requireNonNull(getCamera()), streamSpec);

            // We have processed the mirroring in the beginning and the input edge contains
            // the composition content which should not be mirrored.
            transformAndOutputToChildUseCases(mDualSharingInputEdgeForEffect,
                    mDualSharingNodeForEffect, streamSpec, /* skipMirroring */ true);
        } else {
            boolean isViewportSet = getViewPortCropRect() != null;
            if (mSubSharingEffect != null) {
                Set<UseCase> subGroupChildren = new HashSet<>();
                Set<UseCase> directChildren = new HashSet<>();
                partitionSubSharingChildren(mSubSharingEffect, subGroupChildren, directChildren);
                if (subGroupChildren.size() >= 2 && !directChildren.isEmpty()) {
                    Map<UseCase, DualOutConfig> directOutConfigMap =
                            mVirtualCameraAdapter.getChildrenOutConfigs(inputSurfacePrimary,
                                    inputSurfaceSecondary, directChildren,
                                    getTargetRotationInternal(), isViewportSet);
                    // Dual-camera Stage 1 already sizes the composed preview edge using
                    // Preview's validator-sorted config, matching top-level dual effect handling.
                    DualOutConfig subGroupDualOutConfig =
                            mVirtualCameraAdapter.getChildPreviewOutConfig(inputSurfacePrimary,
                                    inputSurfaceSecondary, getTargetRotationInternal(),
                                    isViewportSet);
                    List<DualOutConfig> stage1OutConfigs =
                            new ArrayList<>(directOutConfigMap.values());
                    stage1OutConfigs.add(subGroupDualOutConfig);

                    DualSurfaceProcessorNode.Out out =
                            requireNonNull(mDualSharingNode).transform(
                                    DualSurfaceProcessorNode.In.of(
                                            inputSurfacePrimary,
                                            inputSurfaceSecondary,
                                            stage1OutConfigs));

                    Map<UseCase, SurfaceEdge> outputEdges = new HashMap<>();
                    for (Map.Entry<UseCase, DualOutConfig> entry : directOutConfigMap.entrySet()) {
                        outputEdges.put(entry.getKey(), out.get(entry.getValue()));
                    }
                    mSubSharingInputEdge = requireNonNull(out.get(subGroupDualOutConfig));

                    applySubGroupOutputsAndSelectChildSizes(inputSurfacePrimary,
                            mSubSharingInputEdge, directChildren, subGroupChildren,
                            mSubSharingEffect, streamSpec, isViewportSet,
                            /* skipMirroring */ true, outputEdges);
                    return;
                }
            }
            Map<UseCase, DualOutConfig> outConfigMap =
                    mVirtualCameraAdapter.getChildrenOutConfigs(
                            inputSurfacePrimary,
                            inputSurfaceSecondary,
                            getTargetRotationInternal(),
                            isViewportSet);
            DualSurfaceProcessorNode.Out out = requireNonNull(mDualSharingNode).transform(
                    DualSurfaceProcessorNode.In.of(
                            inputSurfacePrimary,
                            inputSurfaceSecondary,
                            new ArrayList<>(outConfigMap.values())));

            Map<UseCase, SurfaceEdge> outputEdges = new HashMap<>();
            for (Map.Entry<UseCase, DualOutConfig> entry : outConfigMap.entrySet()) {
                outputEdges.put(entry.getKey(), out.get(entry.getValue()));
            }

            Map<UseCase, Size> primarySelectedChildSizes =
                    mVirtualCameraAdapter.getSelectedChildSizes(inputSurfacePrimary, isViewportSet);

            mVirtualCameraAdapter.setChildrenEdges(outputEdges, primarySelectedChildSizes,
                    emptySet());
        }
    }

    private SurfaceEdge createPrimaryCameraInputSurface(
            @NonNull String cameraId,
            @Nullable String secondaryCameraId,
            @NonNull UseCaseConfig<?> config,
            @NonNull StreamSpec primaryStreamSpec,
            @Nullable StreamSpec secondaryStreamSpec) {
        mCameraEdge = new SurfaceEdge(
                /*targets=*/mTargets,
                INTERNAL_DEFINED_IMAGE_FORMAT_PRIVATE,
                primaryStreamSpec,
                getSensorToBufferTransformMatrix(),
                requireNonNull(getCamera()).getHasTransform(),
                requireNonNull(getCropRect(primaryStreamSpec.getResolution())),
                getRelativeRotation(requireNonNull(getCamera())),
                ImageOutputConfig.ROTATION_NOT_SPECIFIED,
                isMirroringRequired(requireNonNull(getCamera())));
        boolean isDualCamera = secondaryCameraId != null;
        mSharingInputEdge = getSharingInputEdge(
                mCameraEdge, requireNonNull(getCamera()), isDualCamera);

        mSessionConfigBuilder = createSessionConfigBuilder(
                mCameraEdge, config, primaryStreamSpec, requireNonNull(getCamera()));
        addCameraErrorListener(mSessionConfigBuilder,
                cameraId, secondaryCameraId, config,
                primaryStreamSpec, secondaryStreamSpec);
        return mSharingInputEdge;
    }

    private SurfaceEdge createSecondaryCameraInputSurface(
            @NonNull String cameraId,
            @Nullable String secondaryCameraId,
            @NonNull UseCaseConfig<?> config,
            @NonNull StreamSpec primaryStreamSpec,
            @NonNull StreamSpec secondaryStreamSpec) {
        mSecondaryCameraEdge = new SurfaceEdge(
                /*targets=*/mTargets,
                INTERNAL_DEFINED_IMAGE_FORMAT_PRIVATE,
                secondaryStreamSpec,
                getSensorToBufferTransformMatrix(),
                requireNonNull(getSecondaryCamera()).getHasTransform(),
                requireNonNull(getCropRect(secondaryStreamSpec.getResolution())),
                getRelativeRotation(requireNonNull(getSecondaryCamera())),
                ImageOutputConfig.ROTATION_NOT_SPECIFIED,
                isMirroringRequired(requireNonNull(getSecondaryCamera())));
        mSecondarySharingInputEdge = getSharingInputEdge(mSecondaryCameraEdge,
                requireNonNull(getSecondaryCamera()), /* isDualCamera */ true);

        mSecondarySessionConfigBuilder = createSessionConfigBuilder(
                mSecondaryCameraEdge, config, secondaryStreamSpec,
                requireNonNull(getSecondaryCamera()));
        addCameraErrorListener(mSecondarySessionConfigBuilder,
                cameraId, secondaryCameraId, config,
                primaryStreamSpec, secondaryStreamSpec);
        return mSecondarySharingInputEdge;
    }

    private SessionConfig.@NonNull Builder createSessionConfigBuilder(
            @NonNull SurfaceEdge surfaceEdge,
            @NonNull UseCaseConfig<?> config,
            @NonNull StreamSpec streamSpec,
            @NonNull CameraInternal camera) {
        // Send the camera edge Surface to the camera2.
        SessionConfig.Builder builder = SessionConfig.Builder.createFrom(config,
                streamSpec.getResolution());
        builder.setColorSpace(streamSpec.getColorSpace());
        List<UseCaseConfig<?>> childrenConfigs = new ArrayList<>(getChildren().size());
        for (UseCase child : getChildren()) {
            childrenConfigs.add(child.getCurrentConfig());
        }
        propagateChildrenConfigsToSessionConfig(childrenConfigs, streamSpec.getResolution(),
                builder);

        DeferrableSurface deferrableSurface = surfaceEdge.getDeferrableSurface();
        builder.addSurface(deferrableSurface,
                streamSpec.getDynamicRange(),
                getPhysicalCameraId(),
                MirrorMode.MIRROR_MODE_UNSPECIFIED);
        builder.addRepeatingCameraCaptureCallback(
                mVirtualCameraAdapter.getParentMetadataCallback());
        if (streamSpec.getImplementationOptions() != null) {
            builder.addImplementationOptions(streamSpec.getImplementationOptions());
        }
        builder.setSessionType(streamSpec.getSessionType());
        // Applies the AE fps range to the session config builder according to the stream spec,
        // quirk values and the default range of the camera this session runs on.
        applyExpectedFrameRateRange(builder, streamSpec, camera);
        return builder;
    }

    /**
     * Propagates children template and Camera2Interop settings from merged child
     * {@link UseCaseConfig}s to a {@link SessionConfig.Builder}.
     */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public static void propagateChildrenConfigsToSessionConfig(
            @NonNull List<UseCaseConfig<?>> childrenConfigs,
            @NonNull Size resolution,
            SessionConfig.@NonNull Builder builder) {
        int targetTemplate = TEMPLATE_TYPE_NONE;
        for (UseCaseConfig<?> childConfig : childrenConfigs) {
            SessionConfig defaultSessionConfig = childConfig.getDefaultSessionConfig(null);
            if (defaultSessionConfig != null) {
                targetTemplate = getHigherPriorityTemplateType(
                        targetTemplate, defaultSessionConfig.getTemplateType());
            }
            SessionConfig childSessionConfig =
                    SessionConfig.Builder.createFrom(childConfig, resolution).build();
            builder.addAllRepeatingCameraCaptureCallbacks(
                    childSessionConfig.getRepeatingCameraCaptureCallbacks());
            builder.addAllCameraCaptureCallbacks(
                    childSessionConfig.getSingleCameraCaptureCallbacks());
            builder.addAllSessionStateCallbacks(
                    childSessionConfig.getSessionStateCallbacks());
            builder.addAllDeviceStateCallbacks(
                    childSessionConfig.getDeviceStateCallbacks());
            builder.addImplementationOptions(
                    childSessionConfig.getImplementationOptions());
        }
        if (targetTemplate != TEMPLATE_TYPE_NONE) {
            builder.setTemplateType(targetTemplate);
        }
    }

    /**
     * Creates the input {@link SurfaceEdge} for {@link #mSharingNode}.
     */
    private @NonNull SurfaceEdge getSharingInputEdge(@NonNull SurfaceEdge cameraEdge,
            @NonNull CameraInternal camera, boolean isDualCamera) {
        if (getEffect() == null) {
            // No effect. The input edge is the camera edge.
            return cameraEdge;
        }
        if (getEffect().getTransformation() == CameraEffect.TRANSFORMATION_PASSTHROUGH) {
            // This is a passthrough effect for testing.
            return cameraEdge;
        }
        if (isDualCamera) {
            // For dual camera processing, the effect should be applied on the composition output
            // instead of individual input surface.
            return cameraEdge;
        }
        if (getEffect().getOutputOption() == CameraEffect.OUTPUT_OPTION_ONE_FOR_EACH_TARGET) {
            // When OUTPUT_OPTION_ONE_FOR_EACH_TARGET is used, we will apply the effect at the
            // sharing stage.
            return cameraEdge;
        }
        // Transform the camera edge to get the input edge.
        return getEffectTransformedEdge(cameraEdge, camera);
    }

    private @NonNull SurfaceEdge getEffectTransformedEdge(@NonNull SurfaceEdge inputEdge,
            @NonNull CameraInternal camera) {
        CameraEffect effect = requireNonNull(getEffect());
        mEffectNode = new SurfaceProcessorNode(camera,
                effect.createSurfaceProcessorInternal(), TAG);
        return transformWithEffectNode(inputEdge, mEffectNode, effect, mTargets);
    }

    private @NonNull SurfaceEdge transformWithEffectNode(
            @NonNull SurfaceEdge inputEdge,
            @NonNull SurfaceProcessorNode effectNode,
            @NonNull CameraEffect effect,
            @CameraEffect.Targets int outputTargets) {
        int rotationAppliedByEffect = getRotationAppliedByEffect(effect);
        Rect cropRectAppliedByEffect = getCropRectAppliedByEffect(inputEdge, effect);
        OutConfig outConfig = OutConfig.of(
                outputTargets,
                inputEdge.getFormat(),
                cropRectAppliedByEffect,
                getRotatedSize(cropRectAppliedByEffect, rotationAppliedByEffect),
                rotationAppliedByEffect,
                getMirroringAppliedByEffect(inputEdge, effect),
                /*shouldRespectInputCropRect=*/true);
        SurfaceProcessorNode.In in = SurfaceProcessorNode.In.of(inputEdge,
                singletonList(outConfig));
        SurfaceProcessorNode.Out out = effectNode.transform(in);
        return requireNonNull(out.get(outConfig));
    }

    private @NonNull SurfaceProcessorNode createEffectOrCopyNode(@NonNull CameraInternal camera,
            @NonNull StreamSpec streamSpec) {
        if (getEffect() != null
                && getEffect().getOutputOption()
                == CameraEffect.OUTPUT_OPTION_ONE_FOR_EACH_TARGET) {
            // The effect wants to handle the sharing itself. Use the effect's node for sharing.
            mEffectNode = new SurfaceProcessorNode(camera,
                    getEffect().createSurfaceProcessorInternal(), TAG);
            return mEffectNode;
        } else {
            // Create an internal node for copying.
            return new SurfaceProcessorNode(camera,
                    DefaultSurfaceProcessor.Factory.newInstance(streamSpec.getDynamicRange()),
                    TAG);
        }
    }

    private @NonNull DualSurfaceProcessorNode createDualSharingNode(
            @NonNull CameraInternal primaryCamera,
            @NonNull CameraInternal secondaryCamera,
            @NonNull StreamSpec streamSpec,
            @NonNull CompositionSettings primaryCompositionSettings,
            @NonNull CompositionSettings secondaryCompositionSettings) {
        // TODO: handle EffectNode for dual camera case
        return new DualSurfaceProcessorNode(primaryCamera, secondaryCamera,
                DualSurfaceProcessor.Factory.newInstance(
                        streamSpec.getDynamicRange(),
                        primaryCompositionSettings,
                        secondaryCompositionSettings), TAG);
    }

    private int getRotationAppliedByEffect(@NonNull CameraEffect effect) {
        if (effect.getTransformation() == CameraEffect.TRANSFORMATION_CAMERA_AND_SURFACE_ROTATION) {
            // Apply the rotation degrees if the effect is configured to do so.
            // TODO: handle this option in VideoCapture.
            return getRelativeRotation(checkNotNull(getCamera()));
        } else {
            // By default, the effect node does not apply any rotation.
            return 0;
        }
    }

    private boolean getMirroringAppliedByEffect(
            @NonNull SurfaceEdge inputEdge,
            @NonNull CameraEffect effect) {
        if (effect.getTransformation() == CameraEffect.TRANSFORMATION_CAMERA_AND_SURFACE_ROTATION) {
            // TODO: handle this option in VideoCapture.
            // For a Surface that connects to the front camera directly, the texture
            // transformation contains mirroring bit which will be applied by libraries using the
            // TRANSFORMATION_CAMERA_AND_SURFACE_ROTATION option. When inputEdge was already
            // copied by Stage 1, inputEdge.hasCameraTransform() is false, so do not double-mirror.
            CameraInternal camera = checkNotNull(getCamera());
            return camera.isFrontFacing() && inputEdge.hasCameraTransform();
        } else {
            // By default, the effect node does not apply any mirroring.
            return false;
        }
    }

    private Rect getCropRectAppliedByEffect(
            @NonNull SurfaceEdge inputEdge,
            @NonNull CameraEffect effect) {
        if (effect.getTransformation() == CameraEffect.TRANSFORMATION_CAMERA_AND_SURFACE_ROTATION) {
            // TODO: handle this option in VideoCapture.
            // Do not apply the crop rect if the effect is configured to do so.
            Size parentSize = inputEdge.getStreamSpec().getResolution();
            return sizeToRect(parentSize);
        } else {
            // By default, the effect node does not apply any crop rect.
            return inputEdge.getCropRect();
        }
    }

    private void addCameraErrorListener(
            SessionConfig.@NonNull Builder sessionConfigBuilder,
            @NonNull String cameraId,
            @Nullable String secondaryCameraId,
            @NonNull UseCaseConfig<?> config,
            @NonNull StreamSpec primaryStreamSpec,
            @Nullable StreamSpec secondaryStreamSpec) {
        if (mCloseableErrorListener != null) {
            mCloseableErrorListener.close();
        }
        mCloseableErrorListener = new SessionConfig.CloseableErrorListener(
                (sessionConfig, error) -> {
                    if (getCamera() == null) {
                        return;
                    }
                    Logger.w(TAG, "SessionConfig onError: error = " + error);
                    updateConfigAndOutput(cameraId, secondaryCameraId, config,
                            primaryStreamSpec, secondaryStreamSpec);
                    notifyReset();
                    // Connect the latest {@link Surface} to newly created children edges.
                    // Currently, children UseCase does not have additional logic in SessionConfig
                    // error listener so this is OK. If they do, we need to invoke the children's
                    // SessionConfig error listeners instead.
                    mVirtualCameraAdapter.resetChildren();
                });
        sessionConfigBuilder.setErrorListener(mCloseableErrorListener);
    }

    @MainThread
    private void updateConfigAndOutput(
            @NonNull String cameraId,
            @Nullable String secondaryCameraId,
            @NonNull UseCaseConfig<?> config,
            @NonNull StreamSpec primaryStreamSpec,
            @Nullable StreamSpec secondaryStreamSpec) {
        checkMainThread();

        // Clear both StreamSharing and the children.
        updateSessionConfig(
                createPipelineAndUpdateChildrenSpecs(cameraId, secondaryCameraId,
                        config, primaryStreamSpec, secondaryStreamSpec));
    }

    @MainThread
    private void clearPipeline() {
        // Closes the old error listener
        if (mCloseableErrorListener != null) {
            mCloseableErrorListener.close();
            mCloseableErrorListener = null;
        }

        mVirtualCameraAdapter.clearChildrenPipelineConfigs();

        if (mCameraEdge != null) {
            mCameraEdge.close();
            mCameraEdge = null;
        }
        if (mSecondaryCameraEdge != null) {
            mSecondaryCameraEdge.close();
            mSecondaryCameraEdge = null;
        }
        if (mSharingInputEdge != null) {
            mSharingInputEdge.close();
            mSharingInputEdge = null;
        }
        if (mSecondarySharingInputEdge != null) {
            mSecondarySharingInputEdge.close();
            mSecondarySharingInputEdge = null;
        }

        if (mDualProcessedEdge != null) {
            mDualProcessedEdge.close();
            mDualProcessedEdge = null;
        }

        if (mDualSharingInputEdgeForEffect != null) {
            mDualSharingInputEdgeForEffect.close();
            mDualSharingInputEdgeForEffect = null;
        }

        if (mSubSharingInputEdge != null) {
            mSubSharingInputEdge.close();
            mSubSharingInputEdge = null;
        }

        if (mSubSharingEffectEdge != null) {
            mSubSharingEffectEdge.close();
            mSubSharingEffectEdge = null;
        }

        if (mSharingNode != null) {
            mSharingNode.release();
            mSharingNode = null;
        }
        if (mSubSharingNode != null) {
            mSubSharingNode.release();
            mSubSharingNode = null;
        }
        if (mSubSharingEffectNode != null) {
            mSubSharingEffectNode.release();
            mSubSharingEffectNode = null;
        }
        if (mDualSharingNode != null) {
            mDualSharingNode.release();
            mDualSharingNode = null;
        }
        if (mEffectNode != null) {
            mEffectNode.release();
            mEffectNode = null;
        }

        if (mDualSharingNodeForEffect != null) {
            mDualSharingNodeForEffect.release();
            mDualSharingNodeForEffect = null;
        }
    }

    private @Nullable SurfaceProcessorNode getSnapshotNode() {
        SurfaceProcessorNode subSharingNode = mSubSharingNode;
        CameraEffect subSharingEffect = mSubSharingEffect;
        if (subSharingNode != null
                && subSharingEffect != null
                && (subSharingEffect.getTargets() & IMAGE_CAPTURE) != 0) {
            return subSharingNode;
        }
        SurfaceProcessorNode sharingNode = mSharingNode;
        return sharingNode != null ? sharingNode : mDualSharingNodeForEffect;
    }

    private @Nullable Rect getCropRect(@NonNull Size surfaceResolution) {
        if (getViewPortCropRect() != null) {
            return getViewPortCropRect();
        }
        return new Rect(0, 0, surfaceResolution.getWidth(), surfaceResolution.getHeight());
    }

    /**
     * Interface for controlling the {@link StreamSharing}.
     */
    interface Control {

        /**
         * Takes a snapshot of the current stream and write it to the children with JPEG Surface.
         */
        @NonNull ListenableFuture<Void> jpegSnapshot(
                @IntRange(from = 0, to = 100) int jpegQuality,
                @IntRange(from = 0, to = 359) int rotationDegrees);

        /**
         * Updates the StreamSharing config and output.
         */
        default void updateConfigAndOutput() {
        }
    }

    @VisibleForTesting
    @Nullable SurfaceEdge getCameraEdge() {
        return mCameraEdge;
    }

    @VisibleForTesting
    @Nullable SurfaceProcessorNode getSharingNode() {
        return mSharingNode;
    }

    @VisibleForTesting
    @Nullable SurfaceProcessorNode getSubSharingNode() {
        return mSubSharingNode;
    }

    @VisibleForTesting
    @Nullable SurfaceProcessorNode getSubSharingEffectNode() {
        return mSubSharingEffectNode;
    }

    @VisibleForTesting
    @Nullable SurfaceEdge getSubSharingInputEdge() {
        return mSubSharingInputEdge;
    }

    @VisibleForTesting
    @Nullable SurfaceEdge getSubSharingEffectEdge() {
        return mSubSharingEffectEdge;
    }

    @VisibleForTesting
    @NonNull VirtualCameraAdapter getVirtualCameraAdapter() {
        return mVirtualCameraAdapter;
    }

    /**
     * Gets the capture types of all the children use cases when use case is StreamSharing, or just
     * the capture type of the use case itself otherwise.
     */
    public static @NonNull List<UseCaseConfigFactory.CaptureType> getCaptureTypes(
            @NonNull UseCase useCase) {
        List<UseCaseConfigFactory.CaptureType> result = new ArrayList<>();
        if (isStreamSharing(useCase)) {
            for (UseCase child : ((StreamSharing) useCase).getChildren()) {
                result.add(child.getCurrentConfig().getCaptureType());
            }
        } else {
            result.add(useCase.getCurrentConfig().getCaptureType());
        }
        return result;
    }

    /**
     * Checks if the provided use case is a StreamSharing use case.
     */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public static boolean isStreamSharing(@Nullable UseCase useCase) {
        return useCase instanceof StreamSharing;
    }

    @VisibleForTesting
    public @Nullable SurfaceEdge getSharingInputEdge() {
        return mSharingInputEdge;
    }

    @Override
    public @Nullable Set<@NonNull DynamicRange> getSupportedDynamicRanges(
            @NonNull CameraInfoInternal cameraInfo) {
        Set<UseCase> children = getChildren();

        if (children.isEmpty()) {
            return null;
        }

        Set<DynamicRange> intersectedRanges = null;

        for (UseCase child : children) {
            Set<DynamicRange> childSupportedRanges = child.getSupportedDynamicRanges(cameraInfo);

            if (childSupportedRanges == null) {
                continue;
            }

            if (intersectedRanges == null) {
                // For the first child, initialize the set with the child supported ranges.
                intersectedRanges = new HashSet<>(childSupportedRanges);
            } else {
                // For subsequent children, retain only the ranges also supported by this child.
                intersectedRanges.retainAll(childSupportedRanges);
            }
        }

        // If intersectedRanges is null here, it means all child also returned null.
        return intersectedRanges;
    }
}
