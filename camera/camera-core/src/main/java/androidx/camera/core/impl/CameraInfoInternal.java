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

package androidx.camera.core.impl;

import static androidx.camera.core.impl.SessionConfig.SESSION_TYPE_HIGH_SPEED;
import static androidx.camera.core.impl.utils.RangeUtil.filterFixedRanges;
import static androidx.core.util.Preconditions.checkArgument;

import static java.util.Collections.emptySet;
import static java.util.Collections.unmodifiableSet;

import android.graphics.ImageFormat;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CaptureRequest;
import android.util.Range;
import android.util.Size;

import androidx.annotation.OptIn;
import androidx.camera.core.CameraFilter;
import androidx.camera.core.CameraIdentifier;
import androidx.camera.core.CameraInfo;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.CameraUseCaseAdapterProvider;
import androidx.camera.core.DynamicRange;
import androidx.camera.core.ExperimentalLensFacing;
import androidx.camera.core.ExperimentalZeroShutterLag;
import androidx.camera.core.Logger;
import androidx.camera.core.Preview;
import androidx.camera.core.SessionConfig;
import androidx.camera.core.UseCase;
import androidx.camera.core.featuregroup.GroupableFeature;
import androidx.camera.core.featuregroup.impl.ResolvedFeatureGroup;
import androidx.camera.core.internal.CalculatedUseCaseInfo;
import androidx.camera.core.internal.CameraUseCaseAdapter;
import androidx.camera.core.internal.FastSwitchSupportChecker;
import androidx.camera.core.internal.StreamSpecQueryResult;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Executor;

/**
 * An interface for retrieving camera information.
 *
 * <p>Contains methods for retrieving characteristics for a specific camera.
 *
 * <p>{@link #getImplementation()} returns a {@link CameraInfoInternal} instance
 * that contains the actual implementation and can be cast to an implementation specific class.
 * If the instance itself is the implementation instance, then it should return <code>this</code>.
 */
public interface CameraInfoInternal extends CameraInfo {
    /**
     * Returns the camera id of this camera.
     *
     * @return the camera id
     */
    @NonNull String getCameraId();

    /**
     * Returns the camera characteristics of this camera. The actual type is determined by the
     * underlying camera implementation. For camera2 implementation, the actual type of the
     * returned object is {@link CameraCharacteristics}.
     */
    @NonNull Object getCameraCharacteristics();

    /**
     * Returns the camera characteristics of the specified physical camera id associated with
     * the current camera.
     *
     * <p>It returns {@code null} if the physical camera id does not belong to
     * the current logical camera. The actual type is determined by the underlying camera
     * implementation. For camera2 implementation, the actual type of the returned object is
     * {@link CameraCharacteristics}.
     */
    @Nullable Object getPhysicalCameraCharacteristics(@NonNull String physicalCameraId);

    /**
     * Adds a {@link CameraCaptureCallback} which will be invoked when session capture request is
     * completed, failed or cancelled.
     *
     * <p>The callback will be invoked on the specified {@link Executor}.
     */
    void addSessionCaptureCallback(@NonNull Executor executor,
            @NonNull CameraCaptureCallback callback);

    /**
     * Removes the {@link CameraCaptureCallback} which was added in
     * {@link #addSessionCaptureCallback(Executor, CameraCaptureCallback)}.
     */
    void removeSessionCaptureCallback(@NonNull CameraCaptureCallback callback);

    /**
     * Adds a {@link CameraSessionLifecycleCallback} which will be invoked when the camera
     * capture session lifecycle changes.
     *
     * <p>The callback will be invoked on the specified {@link Executor}.
     *
     * @param executor The executor on which the callback will be invoked.
     * @param callback The callback to add.
     */
    default void addSessionLifecycleCallback(@NonNull Executor executor,
            @NonNull CameraSessionLifecycleCallback callback) {
    }

    /**
     * Removes the {@link CameraSessionLifecycleCallback} which was added in
     * {@link #addSessionLifecycleCallback(Executor, CameraSessionLifecycleCallback)}.
     *
     * @param callback The callback to remove.
     */
    default void removeSessionLifecycleCallback(@NonNull CameraSessionLifecycleCallback callback) {
    }

    /** Returns a list of quirks related to the camera. */
    @NonNull Quirks getCameraQuirks();

    /** Returns the {@link EncoderProfilesProvider} associated with this camera. */
    @NonNull EncoderProfilesProvider getEncoderProfilesProvider();

    /** Returns the {@link Timebase} of frame output by this camera. */
    @NonNull Timebase getTimebase();

    /**
     * Returns the supported output formats of this camera.
     *
     * @return a set of supported output format, or an empty set if no output format is supported.
     */
    @NonNull Set<Integer> getSupportedOutputFormats();

    /**
     * Returns the supported resolutions of this camera based on the input image format.
     *
     * @param format an image format from {@link ImageFormat} or {@link PixelFormat}.
     * @return a list of supported resolutions, or an empty list if the format is not supported.
     */
    @NonNull List<Size> getSupportedResolutions(int format);

    /**
     * Returns the supported high resolutions of this camera based on the input image format.
     *
     * @param format an image format from {@link ImageFormat} or {@link PixelFormat}.
     * @return a list of supported resolutions, or an empty list if the format is not supported.
     */
    @NonNull List<Size> getSupportedHighResolutions(int format);

    /**
     * Returns all distinct output sizes (both normal and high-resolution) supported in
     * maximum-resolution sensor pixel mode for the input image format.
     *
     * @param format an image format from {@link ImageFormat} or {@link PixelFormat}.
     * @return a list of maximum-resolution output sizes, or an empty list if none are supported.
     */
    default @NonNull List<Size> getSupportedUltraHighResolutions(int format) {
        return Collections.emptyList();
    }

    /** Returns if ultra high resolution sensor is supported on the device. */
    default boolean isUltraHighResolutionSensorSupported() {
        return false;
    }

    /**
     * Returns the supported dynamic ranges of this camera.
     *
     * @return a set of supported dynamic range, or an empty set if no dynamic range is supported.
     */
    @NonNull Set<DynamicRange> getSupportedDynamicRanges();

    /** Returns if high speed capturing is supported on the device. */
    boolean isHighSpeedSupported();

    /** Returns the supported high speed frame rate ranges. */
    @NonNull
    Set<Range<Integer>> getSupportedHighSpeedFrameRateRanges();

    /**
     * Returns the supported high speed frame rate ranges for a given size.
     *
     * @param size one of the sizes returned by {@link #getSupportedHighSpeedResolutions()}.
     * @return a set of supported high speed frame rate ranges for a given size, or an empty set
     * if the size is not supported.
     */
    @NonNull
    Set<Range<Integer>> getSupportedHighSpeedFrameRateRangesFor(@NonNull Size size);

    /** Returns the supported high speed resolutions. */
    @NonNull
    List<Size> getSupportedHighSpeedResolutions();

    /**
     * Returns the supported high speed resolutions for a given frame rate range.
     *
     * @param fpsRange one of the frame rate ranges returned by
     * {@link #getSupportedHighSpeedFrameRateRanges()}.
     * @return a list of supported high speed resolutions for the given frame rate range, or an
     * empty list if the frame rate range is not supported.
     */
    @NonNull
    List<Size> getSupportedHighSpeedResolutionsFor(@NonNull Range<Integer> fpsRange);

    /**
     * Gets the full sensor rect.
     */
    @NonNull
    Rect getSensorRect();

    @Override
    default @NonNull Set<Range<Integer>> getSupportedFrameRateRanges(
            @NonNull SessionConfig sessionConfig) {
        CameraFilter cameraFilter = sessionConfig.getCameraFilter();
        if (cameraFilter != null
                && cameraFilter.filter(Collections.singletonList(this)).isEmpty()) {
            return emptySet();
        }

        boolean isFastSwitchSession = sessionConfig.isInitialEnabledUseCasesSet();
        if (isFastSwitchSession && !FastSwitchSupportChecker.isFastSwitchPreconditionsMet(
                this, sessionConfig)) {
            return emptySet();
        }

        Set<Range<Integer>> streamSpecSupportedFrameRateRanges;
        try {
            CalculatedUseCaseInfo info = UseCaseAdditionSimulator.simulateAddUseCases(this,
                    sessionConfig, /*findSupportedFrameRateRanges=*/ true);
            StreamSpecQueryResult streamSpecQueryResult = info.getPrimaryStreamSpecResult();
            streamSpecSupportedFrameRateRanges =
                    streamSpecQueryResult.getSupportedFrameRateRanges();
        } catch (Throwable t) {
            Logger.w("CameraInfoInternal",
                    "Failed to get supported frame rate ranges by SessionConfig: "
                            + sessionConfig, t);
            return emptySet();
        }

        Set<Range<Integer>> deviceSupportedFrameRates =
                sessionConfig.getSessionType() == SESSION_TYPE_HIGH_SPEED
                        ? filterFixedRanges(getSupportedHighSpeedFrameRateRanges())
                        : getSupportedFrameRateRanges();

        if (deviceSupportedFrameRates.isEmpty()) {
            return emptySet();
        }

        // Null means the stream spec query didn't calculate the ranges, e.g. there were no new
        // use cases to configure, so there is no additional constraint to apply.
        Set<Range<Integer>> candidateFrameRates;
        if (streamSpecSupportedFrameRateRanges == null) {
            candidateFrameRates = deviceSupportedFrameRates;
        } else {
            LinkedHashSet<Range<Integer>> filteredFrameRates = new LinkedHashSet<>();
            for (Range<Integer> frameRate : deviceSupportedFrameRates) {
                if (streamSpecSupportedFrameRateRanges.contains(frameRate)) {
                    filteredFrameRates.add(frameRate);
                }
            }
            candidateFrameRates = filteredFrameRates;
        }

        if (isFastSwitchSession) {
            return unmodifiableSet(
                    FastSwitchSupportChecker.filterFastSwitchSupportedFrameRates(
                            this, sessionConfig, candidateFrameRates));
        }
        return unmodifiableSet(candidateFrameRates);
    }

    /**
     * Checks whether ZSL can be supported with the given list of sizes.
     *
     * @param sizes a list of sizes
     * @return true if ZSL can be supported, false otherwise
     */
    @OptIn(markerClass = ExperimentalZeroShutterLag.class)
    default boolean canSupportZsl(@NonNull List<Size> sizes) {
        return isZslSupported();
    }

    /**
     * Returns if preview stabilization is supported on the device.
     *
     * @return true if
     * {@link CaptureRequest#CONTROL_VIDEO_STABILIZATION_MODE_PREVIEW_STABILIZATION} is supported,
     * otherwise false.
     *
     * @see CaptureRequest#CONTROL_VIDEO_STABILIZATION_MODE
     */
    boolean isPreviewStabilizationSupported();

    /**
     * Returns if video stabilization is supported on the device.
     *
     * @return true if {@link CaptureRequest#CONTROL_VIDEO_STABILIZATION_MODE_ON} is supported,
     * otherwise false.
     *
     * @see CaptureRequest#CONTROL_VIDEO_STABILIZATION_MODE
     */
    boolean isVideoStabilizationSupported();

    /**
     * Gets the underlying implementation instance which could be cast into an implementation
     * specific class for further use in implementation module. Returns <code>this</code> if this
     * instance is the implementation instance.
     */
    default @NonNull CameraInfoInternal getImplementation() {
        return this;
    }

    /**
     * Returns if postview is supported or not.
     */
    default boolean isPostviewSupported() {
        return false;
    }

    /**
     * Returns if capture process progress is supported or not.
     */
    default boolean isCaptureProcessProgressSupported() {
        return false;
    }

    /** {@inheritDoc} */
    @Override
    default @NonNull CameraSelector getCameraSelector() {
        return new CameraSelector.Builder()
                .addCameraFilter(cameraInfos -> {
                    final String cameraId = getCameraId();
                    for (CameraInfo cameraInfo : cameraInfos) {
                        checkArgument(cameraInfo instanceof CameraInfoInternal);
                        final CameraInfoInternal cameraInfoInternal =
                                (CameraInfoInternal) cameraInfo;
                        if (cameraInfoInternal.getCameraId().equals(cameraId)) {
                            return Collections.singletonList(cameraInfo);
                        }
                    }
                    throw new IllegalStateException("Unable to find camera with id " + cameraId
                            + " from list of available cameras.");
                })
                .addCameraFilter(new LensFacingCameraFilter(getLensFacing()))
                .build();
    }

    /** Checks if a use case combination is supported. */
    default boolean isUseCaseCombinationSupported(@NonNull List<@NonNull UseCase> useCases) {
        return isUseCaseCombinationSupported(useCases, CameraMode.DEFAULT);
    }

    /** Checks if a use case combination is supported for some specific camera mode. */
    default boolean isUseCaseCombinationSupported(
            @NonNull List<@NonNull UseCase> useCases,
            @CameraMode.Mode int cameraMode
    ) {
        return isUseCaseCombinationSupported(useCases, cameraMode, false);
    }

    /**
     * Checks if a use case combination is supported for some specific camera mode and the option to
     * allow feature group resolutions.
     */
    default boolean isUseCaseCombinationSupported(@NonNull List<@NonNull UseCase> useCases,
            int cameraMode, boolean isFeatureComboInvocation) {
        return isUseCaseCombinationSupported(useCases, cameraMode,
                isFeatureComboInvocation, CameraConfigs.defaultConfig());
    }

    /**
     * Checks if a use case combination is supported for some specific camera mode,
     * {@link CameraConfig}, and the option to allow feature group resolutions.
     */
    default boolean isUseCaseCombinationSupported(@NonNull List<@NonNull UseCase> useCases,
            int cameraMode, boolean isFeatureComboInvocation, @NonNull CameraConfig cameraConfig) {
        return false;
    }

    /** {@inheritDoc} */
    @Override
    default boolean isSessionConfigSupported(@NonNull SessionConfig sessionConfig) {
        try {
            // The session config might contain a camera filter, like ExtensionSessionConfig. For
            // such kind of session config, retrieving the camera filter to ensure whether the
            // camera info instance can fulfill the camera filter's requirements.
            CameraFilter cameraFilter = sessionConfig.getCameraFilter();
            if (cameraFilter != null) {
                if (cameraFilter.filter(Collections.singletonList(this)).isEmpty()) {
                    return false;
                }
            }

            boolean isFastSwitchSession = sessionConfig.isInitialEnabledUseCasesSet();
            if (isFastSwitchSession && !FastSwitchSupportChecker.isFastSwitchPreconditionsMet(
                    this, sessionConfig)) {
                return false;
            }

            CalculatedUseCaseInfo info = UseCaseAdditionSimulator.simulateAddUseCases(this,
                    sessionConfig, /*findSupportedFrameRateRanges=*/ false);
            if (isFastSwitchSession) {
                return FastSwitchSupportChecker.isSessionConfigFastSwitchSupported(
                        this, sessionConfig, info);
            }
            return true;
        } catch (IllegalArgumentException | CameraUseCaseAdapter.CameraException e) {
            Logger.d("CameraInfoInternal",
                    "CameraInfoInternal.isSessionConfigSupported failed: " + e);
        }

        return false;
    }

    /**
     * Returns whether the camera implementation forces a repeating stream (e.g.
     * {@code MeteringRepeating}) to be attached when only non-repeating use cases are running.
     */
    default boolean isRepeatingStreamForced() {
        return true;
    }

    /**
     * Returns the {@link CameraConfig} associated with this {@link CameraInfoInternal}.
     */
    default @NonNull CameraConfig getCameraConfig() {
        return CameraConfigs.defaultConfig();
    }

    /**
     * Resolves the internal repeating stream (e.g. {@code MeteringRepeating}) that would be
     * attached alongside the given {@code streams} if the combination is supported by the camera,
     * or returns {@code null} if the combination with the internal repeating stream is not
     * supported.
     *
     * <p>By default, this falls back to checking {@link #isUseCaseCombinationSupported} with an
     * extra {@link Preview} use case for non-camera2 implementations (such as test fakes).
     */
    default @Nullable ResolvedStreamInfo resolveRepeatingStream(
            @NonNull CalculatedUseCaseInfo unionInfo,
            @NonNull List<@NonNull ResolvedStreamInfo> streams) {
        CameraConfig cameraConfig = getCameraConfig();
        List<UseCase> useCasesWithMetering = new ArrayList<>(unionInfo.getCameraUseCases());
        Preview placeholderPreview = new Preview.Builder().build();
        useCasesWithMetering.add(placeholderPreview);
        if (!isUseCaseCombinationSupported(
                useCasesWithMetering,
                unionInfo.getCameraMode(),
                /* isFeatureComboInvocation= */ false,
                cameraConfig)) {
            return null;
        }
        UseCaseConfig<?> config = placeholderPreview.mergeConfigs(
                getImplementation(), null, null);
        return new ResolvedStreamInfo(
                config,
                StreamSpec.builder(new Size(640, 480)).build());
    }

    /**
     * Queries the camera device whether it supports a session configured with the given streams,
     * e.g. with {@code CameraDevice.CameraDeviceSetup#isSessionConfigurationSupported}.
     *
     * <p>This is used by {@link #isSessionConfigSupported(SessionConfig)} after the stream
     * combination of the union of all use cases has been validated against the stream combination
     * tables, to also catch configurations that the tables allow but the device rejects.
     *
     * @param config  The {@link SessionConfig} being checked, which provides the session level
     *                settings, e.g. the frame rate range.
     * @param streams The streams of the union of all use cases, as resolved by the simulation.
     * @return {@link HardwareConfigQueryResult#UNKNOWN} by default, i.e. if the query is not
     * available.
     */
    default @NonNull HardwareConfigQueryResult queryFastSwitchHardwareSupport(
            @NonNull SessionConfig config, @NonNull List<ResolvedStreamInfo> streams) {
        return HardwareConfigQueryResult.UNKNOWN;
    }

    /**
     * Checks if a combination of the provided {@link ResolvedFeatureGroup} and
     * {@link SessionConfig} is supported.
     *
     * <p> This API works by using a simulation of how {@link UseCase}s are added to the camera
     * and seeing if the proposed combination can be successfully added to the camera.
     *
     * @param resolvedFeatureGroup The {@link ResolvedFeatureGroup} to check.
     * @param sessionConfig The {@link SessionConfig} to check.
     * @return {@code true} if the combination is supported, {@code false} otherwise.
     * @throws IllegalStateException If
     * {@link CameraInfoInternal#setCameraUseCaseAdapterProvider(CameraUseCaseAdapterProvider)} has
     * not been called yet.
     */
    default boolean isResolvedFeatureGroupSupported(
            @NonNull ResolvedFeatureGroup resolvedFeatureGroup,
            @NonNull SessionConfig sessionConfig) {
        CameraFilter cameraFilter = sessionConfig.getCameraFilter();
        if (cameraFilter != null
                && cameraFilter.filter(Collections.singletonList(this)).isEmpty()) {
            return false;
        }

        if (sessionConfig.isInitialEnabledUseCasesSet()
                && (!resolvedFeatureGroup.getFeatures().isEmpty()
                        || !FastSwitchSupportChecker.isFastSwitchPreconditionsMet(
                                this, sessionConfig))) {
            return false;
        }
        for (GroupableFeature feature : resolvedFeatureGroup.getFeatures()) {
            if (!feature.isSupportedIndividually(this, sessionConfig)) {
                Logger.d("CameraInfoInternal", feature + " is not supported.");
                return false;
            }
        }

        try {
            CalculatedUseCaseInfo info = UseCaseAdditionSimulator.simulateAddUseCases(this,
                    sessionConfig, /*findSupportedFrameRateRanges=*/ false,
                    resolvedFeatureGroup);
            if (sessionConfig.isInitialEnabledUseCasesSet()) {
                return FastSwitchSupportChecker.isSessionConfigFastSwitchSupported(
                        this, sessionConfig, info);
            }
            return true;
        } catch (IllegalArgumentException | CameraUseCaseAdapter.CameraException e) {
            Logger.d("CameraInfoInternal",
                    "CameraInfoInternal.isResolvedFeatureGroupSupported failed: " + e);
        }

        return false;
    }

    /**
     * Sets the {@link CameraUseCaseAdapterProvider}.
     */
    default void setCameraUseCaseAdapterProvider(
            @NonNull CameraUseCaseAdapterProvider cameraUseCaseAdapterProvider) {
        UseCaseAdditionSimulator.setCameraUseCaseAdapterProvider(cameraUseCaseAdapterProvider);
    }

    @Override
    default @NonNull CameraIdentifier getCameraIdentifier() {
        return CameraIdentifier.Factory.create(getCameraId());
    }

    /**
     * Returns the available capabilities of this camera, based on
     * {@link CameraCharacteristics#REQUEST_AVAILABLE_CAPABILITIES}.
     *
     * @return a set of available capabilities, or an empty set if available capabilities could not
     * be retrieved.
     */
    default @NonNull Set<@NonNull Integer> getAvailableCapabilities() {
        return Collections.emptySet();
    }

    /**
     * Returns true if the camera is an external camera.
     */
    @OptIn(markerClass = ExperimentalLensFacing.class)
    default boolean isExternalCamera() {
        return getLensFacing() == CameraSelector.LENS_FACING_EXTERNAL;
    }

    /**
     * Returns the supported {@link CameraExtensionMode} values for this camera.
     */
    default @NonNull Set<Integer> getSupportedExtensions() {
        return Collections.emptySet();
    }

    /**
     * Returns true if the {@link CameraExtensionMode} is supported by the camera device.
     *
     * <p>This method can return true for modes not included in {@link #getSupportedExtensions()}
     * (e.g. vendor-defined hidden modes). Implementations with hidden modes must override this
     * default implementation.
     */
    default boolean isExtensionSupported(int extensionMode) {
        return getSupportedExtensions().contains(extensionMode);
    }

    /**
     * Returns the camera extension capabilities for the specified {@link CameraExtensionMode}.
     *
     * @param extensionMode the {@link CameraExtensionMode} (or vendor-defined hidden mode)
     * @return the camera extension capabilities, or null if the extension mode is not supported
     */
    default @Nullable CameraExtensionCapabilities getCameraExtensionCapabilities(
            int extensionMode) {
        return null;
    }

    /**
     * Returns the active {@link CameraExtensionMode} of the camera session, or
     * {@link CameraExtensionMode#NONE} when stopped or running in normal mode.
     */
    default int getActiveExtensionMode() {
        return CameraExtensionMode.NONE;
    }
}
