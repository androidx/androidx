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

import android.graphics.ImageFormat;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.CaptureResult;
import android.media.MediaActionSound;
import android.util.Range;
import android.view.Surface;

import androidx.annotation.FloatRange;
import androidx.annotation.IntRange;
import androidx.annotation.RestrictTo;
import androidx.annotation.RestrictTo.Scope;
import androidx.annotation.StringDef;
import androidx.annotation.VisibleForTesting;
import androidx.camera.core.impl.DynamicRanges;
import androidx.camera.core.impl.ImageOutputConfig;
import androidx.camera.core.internal.compat.MediaActionSoundCompat;
import androidx.core.util.Consumer;
import androidx.lifecycle.LifecycleOwner;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.Observer;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.util.Collections;
import java.util.Set;
import java.util.concurrent.Executor;

/**
 * An interface for retrieving camera information.
 *
 * <p>Applications can retrieve an instance for a bound camera via {@link Camera#getCameraInfo()},
 * or query camera capabilities before binding use cases via
 * {@link CameraProvider#getCameraInfo(CameraSelector)},
 * {@link CameraProvider#getCameraInfo(CameraSelector, SessionConfig)}, or
 * {@link CameraProvider#getAvailableCameraInfos()}.
 *
 * <p>The capabilities reported by a {@code CameraInfo} can depend on the {@link SessionConfig} it
 * is obtained for. For example, a {@code CameraInfo} obtained for an
 * {@link androidx.camera.extensions.ExtensionSessionConfig} reflects the supported zoom range and
 * whether flash, torch, focus and metering, and exposure compensation are supported while that
 * extension is enabled.
 */
public interface CameraInfo {

    /**
     * The torch strength level when the device doesn't have a flash unit or doesn't support
     * adjusting torch strength.
     */
    int TORCH_STRENGTH_LEVEL_UNSUPPORTED = 0;

    /**
     * An unknown intrinsic zoom ratio. Usually to indicate the camera is unable to provide
     * necessary information to resolve its intrinsic zoom ratio.
     *
     */
    @RestrictTo(Scope.LIBRARY_GROUP)
    float INTRINSIC_ZOOM_RATIO_UNKNOWN = 1.0F;

    /**
     * An unknown camera implementation type.
     *
     */
    @RestrictTo(Scope.LIBRARY_GROUP)
    @NonNull String IMPLEMENTATION_TYPE_UNKNOWN = "<unknown>";

    /**
     * A Camera2 API implementation type where the camera support level is
     * {@link android.hardware.camera2.CameraMetadata#INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED
     * LIMITED},
     * {@link android.hardware.camera2.CameraMetadata#INFO_SUPPORTED_HARDWARE_LEVEL_FULL FULL},
     * {@link android.hardware.camera2.CameraMetadata#INFO_SUPPORTED_HARDWARE_LEVEL_3 LEVEL_3} or
     * {@link android.hardware.camera2.CameraMetadata#INFO_SUPPORTED_HARDWARE_LEVEL_EXTERNAL
     * EXTRERNAL}
     *
     */
    @RestrictTo(Scope.LIBRARY_GROUP)
    @NonNull String IMPLEMENTATION_TYPE_CAMERA2 = "androidx.camera.camera2";

    /**
     * A Camera2 API implementation type where the camera support level is
     * {@link android.hardware.camera2.CameraMetadata#INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY LEGACY}.
     *
     */
    @RestrictTo(Scope.LIBRARY_GROUP)
    @NonNull String IMPLEMENTATION_TYPE_CAMERA2_LEGACY = IMPLEMENTATION_TYPE_CAMERA2 + ".legacy";

    /**
     * A fake camera implementation type.
     *
     */
    @RestrictTo(Scope.LIBRARY_GROUP)
    @NonNull String IMPLEMENTATION_TYPE_FAKE = "androidx.camera.fake";

    /**
     * Returns whether the shutter sound must be played in accordance to regional restrictions.
     *
     * <p>CameraX does not play shutter or recording sounds automatically. This method provides the
     * general rule of playing shutter sounds. The exact requirements of playing shutter sounds may
     * vary among regions.
     *
     * <p>For image capture, the shutter sound is recommended to be played when receiving
     * {@link ImageCapture.OnImageCapturedCallback#onCaptureStarted()} or
     * {@link ImageCapture.OnImageSavedCallback#onCaptureStarted()}. For video capture, it's
     * recommended to play the start recording sound when receiving
     * {@code VideoRecordEvent.Start} and the stop recording sound when receiving
     * {@code VideoRecordEvent.Finalize}.
     *
     * <p>To play the system default sounds, it's recommended to use
     * {@link MediaActionSound#play(int)}. For image capture, play
     * {@link MediaActionSound#SHUTTER_CLICK}. For video capture, play
     * {@link MediaActionSound#START_VIDEO_RECORDING} and
     * {@link MediaActionSound#STOP_VIDEO_RECORDING}.
     *
     * <p>This method and {@link MediaActionSound#mustPlayShutterSound()} serve the same purpose,
     * while this method is compatible on API level lower than
     * {@link android.os.Build.VERSION_CODES#TIRAMISU}.
     *
     * @return {@code true} if shutter sound must be played, otherwise {@code false}.
     */
    static boolean mustPlayShutterSound() {
        return MediaActionSoundCompat.mustPlayShutterSound();
    }

    /**
     * Returns the sensor rotation in degrees, relative to the device's "natural" (default)
     * orientation.
     *
     * <p>Note that to orient {@link ImageAnalysis} or in-memory {@link ImageCapture} frames, use
     * {@link ImageInfo#getRotationDegrees()} from {@link ImageProxy#getImageInfo()} instead, which
     * already accounts for the use case's target rotation.
     *
     * <p>See <a href="https://developer.android.com/guide/topics/sensors/sensors_overview#sensors-coords">Sensor Coordinate System</a>
     * for more information.
     *
     * @return the sensor rotation in degrees, relative to device's "natural" (default) orientation.
     */
    int getSensorRotationDegrees();

    /**
     * Returns the sensor rotation, in degrees, relative to the given rotation value.
     *
     * <p>Valid values for the relative rotation are {@link Surface#ROTATION_0} (natural), {@link
     * Surface#ROTATION_90}, {@link Surface#ROTATION_180}, {@link Surface#ROTATION_270}.
     *
     * @param relativeRotation the rotation relative to which the output will be calculated.
     * @return the sensor rotation in degrees.
     */
    int getSensorRotationDegrees(@ImageOutputConfig.RotationValue int relativeRotation);

    /**
     * Returns whether a flash unit is available on this camera.
     *
     * <p>The result can depend on the {@link SessionConfig} this {@code CameraInfo} is obtained
     * for. For example, when obtained for an
     * {@link androidx.camera.extensions.ExtensionSessionConfig} (via
     * {@link CameraProvider#getCameraInfo(CameraSelector, SessionConfig)} or
     * {@link Camera#getCameraInfo()} after binding), this method returns {@code false} if the
     * extension does not support still-image flash, even when the camera has a physical flash
     * unit. Note that torch support in an extension session is independent and is reflected by
     * {@link #getTorchState()} and {@link CameraControl#enableTorch(boolean)}.
     *
     * <p>To check whether the camera has a physical flash unit regardless of extensions, query a
     * {@code CameraInfo} obtained without an
     * {@link androidx.camera.extensions.ExtensionSessionConfig} (for example, via
     * {@link CameraProvider#getCameraInfo(CameraSelector)} or
     * {@link CameraProvider#getAvailableCameraInfos()}).
     *
     * @return {@code true} if a flash unit is available for this {@code CameraInfo}, {@code false}
     * otherwise.
     */
    boolean hasFlashUnit();

    /**
     * Returns a {@link LiveData} of current {@link TorchState}.
     *
     * <p>The torch can be turned on and off via {@link CameraControl#enableTorch(boolean)} which
     * will trigger the change event to the returned {@link LiveData}. Apps can either get
     * immediate value via {@link LiveData#getValue()} or observe it via
     * {@link LiveData#observe(LifecycleOwner, Observer)} to update torch UI accordingly.
     *
     * <p>If the camera doesn't have a physical flash unit or torch is not supported by the
     * {@link SessionConfig} this {@code CameraInfo} is obtained for (such as an
     * {@link androidx.camera.extensions.ExtensionSessionConfig}), then the torch state will be
     * {@link TorchState#OFF}.
     *
     * <p>When {@link CameraControl#enableTorch(boolean)} is called while the camera is open, has a
     * physical flash unit, and torch is supported by the current {@link SessionConfig}, the value
     * is updated without waiting for the camera to apply the change. The torch state is reset to
     * {@link TorchState#OFF} when all {@link UseCase}s are unbound from the camera or the camera
     * is closed because the lifecycle it is bound to is stopped.
     *
     * @return a {@link LiveData} containing current torch state.
     */
    @NonNull LiveData<Integer> getTorchState();

    /**
     * Returns a {@link LiveData} of {@link ZoomState}.
     *
     * <p>The {@link LiveData} will be updated whenever the set zoom state has been changed. This
     * can occur when the application updates the zoom via {@link CameraControl#setZoomRatio(float)}
     * or {@link CameraControl#setLinearZoom(float)}. When a valid zoom value is set through those
     * methods, the {@link ZoomState} value in this {@link LiveData} is updated without waiting for
     * the asynchronous camera operation to complete. The zoom state can also change anytime a
     * camera starts up, for example when a {@link UseCase} is bound to it.
     *
     * @return a {@link LiveData} containing the current {@link ZoomState}.
     */
    @NonNull LiveData<ZoomState> getZoomState();

    /**
     * Returns a snapshot of the current {@link ExposureState}.
     *
     * <p>The {@link ExposureState} contains the current exposure related information. When a valid
     * exposure compensation index is set via
     * {@link CameraControl#setExposureCompensationIndex(int)} while the camera is open,
     * subsequent calls to {@code getExposureState()} immediately reflect the new index in
     * {@link ExposureState#getExposureCompensationIndex()}. The exposure compensation index is
     * reset to {@code 0} when all {@link UseCase}s are unbound from the camera or the camera is
     * closed because the lifecycle it is bound to is stopped.
     *
     * @return the current {@link ExposureState}.
     */
    @NonNull ExposureState getExposureState();

    /**
     * Returns a {@link LiveData} of the camera's state.
     *
     * <p>The {@link LiveData} will be updated whenever the {@linkplain CameraState camera's
     * state} changes, and can be any of the following: {@link CameraState.Type#PENDING_OPEN},
     * {@link CameraState.Type#OPENING}, {@link CameraState.Type#OPEN},
     * {@link CameraState.Type#CLOSING} and {@link CameraState.Type#CLOSED}.
     *
     * <p>Due to the inner workings of {@link LiveData}, some reported camera states may be
     * ignored if a newer value is posted before the observers are updated. For instance, this can
     * occur when the camera is opening or closing, the {@link CameraState.Type#OPENING} and
     * {@link CameraState.Type#CLOSING} states may not be reported to observers if they are rapidly
     * followed by the {@link CameraState.Type#OPEN} and {@link CameraState.Type#CLOSED} states
     * respectively.
     *
     * @return a {@link LiveData} of the camera's state.
     */
    @NonNull LiveData<CameraState> getCameraState();

    /**
     * Adds a listener for the camera's state.
     *
     * <p> The listener will be called on the given executor whenever the
     * {@linkplain CameraState camera's state} changes. This is helpful in tests where awaiting
     * a LiveData change is difficult due to main thread getting blocked.
     *
     * @param executor The executor on which the observer will be invoked.
     * @param listener The listener to be added.
     * @see #removeCameraStateListener(Consumer)
     */
    @VisibleForTesting
    @RestrictTo(Scope.LIBRARY_GROUP)
    default void addCameraStateListener(@NonNull Executor executor,
            @NonNull Consumer<@NonNull CameraState> listener) {
    }

    /**
     * Removes a previously added listener for the camera's state.
     *
     * @param listener The listener to be removed.
     * @see #addCameraStateListener(Executor, Consumer)
     */
    @VisibleForTesting
    @RestrictTo(Scope.LIBRARY_GROUP)
    default void removeCameraStateListener(@NonNull Consumer<@NonNull CameraState> listener) {
    }

    /**
     * Returns the implementation type of the camera, this depends on the {@link CameraXConfig}
     * used in the initialization of CameraX.
     *
     * @return the implementation type of the camera, which can be one of the following:
     * {@link #IMPLEMENTATION_TYPE_UNKNOWN}, {@link #IMPLEMENTATION_TYPE_CAMERA2_LEGACY},
     * {@link #IMPLEMENTATION_TYPE_CAMERA2}, {@link #IMPLEMENTATION_TYPE_FAKE}.
     */
    @SuppressWarnings("HiddenAbstractMethodInInterface")
    @RestrictTo(Scope.LIBRARY_GROUP)
    @ImplementationType
    @NonNull String getImplementationType();

    /**
     * Returns a {@link CameraSelector} unique to this camera.
     *
     * @return a {@link CameraSelector} unique to this camera.
     */
    @NonNull CameraSelector getCameraSelector();

    /**
     * Returns the lens facing of this camera.
     *
     * @return one of {@link CameraSelector#LENS_FACING_FRONT} and
     * {@link CameraSelector#LENS_FACING_BACK}, or {@link CameraSelector#LENS_FACING_EXTERNAL}.
     * If the lens facing of the camera can not be resolved, return
     * {@link CameraSelector#LENS_FACING_UNKNOWN}.
     *
     * @throws IllegalArgumentException If the device cannot return a valid lens facing value,
     *                                  it will throw this exception.
     */
    @CameraSelector.LensFacing
    default int getLensFacing() {
        return CameraSelector.LENS_FACING_UNKNOWN;
    }

    /**
     * Returns the intrinsic zoom ratio of this camera.
     *
     * <p>The intrinsic zoom ratio is defined as the ratio between the angle of view of
     * the default camera and this camera. The default camera is the camera selected by
     * {@link CameraSelector#DEFAULT_FRONT_CAMERA} or {@link CameraSelector#DEFAULT_BACK_CAMERA}
     * depending on the lens facing of this camera. For example, if the default camera has angle of
     * view 60 degrees and this camera has 30 degrees, this camera will have intrinsic zoom ratio
     * {@code 2.0}.
     *
     * <p>The intrinsic zoom ratio is calculated approximately based on the focal length and the
     * sensor size. It's considered an inexact attribute of the camera and might not be hundred
     * percent accurate when compared with the output image. Especially for the case that the
     * camera doesn't read the whole sensor area due to cropping being applied.
     *
     * <p>The default camera is guaranteed to have intrinsic zoom ratio {@code 1.0}. Other cameras
     * that have intrinsic zoom ratio greater than {@code 1.0} are considered telephoto cameras and
     * cameras that have intrinsic zoom ratio less than {@code 1.0} are considered ultra
     * wide-angle cameras.
     *
     * <p>If the camera is unable to provide necessary information to resolve its intrinsic zoom
     * ratio, it will be considered as a standard camera which has intrinsic zoom ratio {@code 1.0}.
     *
     * @return the intrinsic zoom ratio of this camera.
     */
    @FloatRange(from = 0, fromInclusive = false)
    default float getIntrinsicZoomRatio() {
        return INTRINSIC_ZOOM_RATIO_UNKNOWN;
    }

    /**
     * Returns whether the given {@link FocusMeteringAction} is supported on this camera.
     *
     * <p>It returns {@code true} if at least one valid AF/AE/AWB region generated by the given
     * {@link FocusMeteringAction} is supported on the current camera. For example, on a camera
     * supporting only AF regions, passing in a {@link FocusMeteringAction} specifying AF/AE regions
     * to this API will still return {@code true}. But it will return {@code false} if the
     * {@link FocusMeteringAction} specifies only the AE region since none of the specified
     * regions are supported.
     *
     * <p>If it returns {@code false}, invoking
     * {@link CameraControl#startFocusAndMetering(FocusMeteringAction)} with the given
     * {@link FocusMeteringAction} will always fail.
     *
     * @param action the {@link FocusMeteringAction} to check.
     * @return {@code true} if the given {@link FocusMeteringAction} is supported on this camera,
     * {@code false} otherwise.
     */
    default boolean isFocusMeteringSupported(@NonNull FocusMeteringAction action) {
        return false;
    }

    /**
     * Returns whether {@link ImageCapture#CAPTURE_MODE_ZERO_SHUTTER_LAG} is supported on this
     * camera.
     *
     * <p>Zero-shutter lag requires API level 23 or higher and {@link ImageFormat#PRIVATE}
     * reprocessing support, and may be unavailable on some devices even when these requirements
     * are met.
     *
     * @return {@code true} if {@link ImageCapture#CAPTURE_MODE_ZERO_SHUTTER_LAG} is supported on
     * this camera, {@code false} otherwise.
     */
    @ExperimentalZeroShutterLag
    default boolean isZslSupported() {
        return false;
    }

    /**
     * Returns an unordered set of the frame rate ranges, in frames per second, supported by this
     * device's AE algorithm.
     *
     * <p>These are the frame rate ranges that the AE algorithm on the device can support. When
     * CameraX is configured to run with the camera2 implementation, this list will be derived
     * from {@link android.hardware.camera2.CameraCharacteristics
     * #CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES}, though ranges may be added or removed for
     * compatibility reasons.
     *
     * <p>There is no guarantee that these ranges can be used for every size surface or
     * combination of use cases. If attempting to run the device using an unsupported range, there
     * may be stability issues or the device may quietly choose another frame rate operating range.
     * The returned set does not have any ordering guarantees. To get the guaranteed supported
     * frame rate ranges under {@link UseCase} combination constraints, use
     * {@link #getSupportedFrameRateRanges(SessionConfig)}.
     *
     * @return The set of FPS ranges supported by the device's AE algorithm
     * @see androidx.camera.video.VideoCapture.Builder#setTargetFrameRate(Range)
     */
    default @NonNull Set<Range<Integer>> getSupportedFrameRateRanges() {
        return Collections.emptySet();
    }

    /**
     * Returns an unordered set of the frame rate ranges, in frames per second, supported by this
     * device's AE algorithm for a specific {@link SessionConfig}.
     *
     * <p>These are the frame rate ranges that the AE algorithm on the device can support when a
     * particular {@link SessionConfig} is applied. This allows for querying supported frame rates
     * based on the specific configuration of {@link UseCase}s, which might influence the
     * available ranges.
     *
     * <p>If the provided {@link SessionConfig} has a target frame rate range already set (e.g.,
     * set via {@link androidx.camera.video.VideoCapture.Builder#setTargetFrameRate(Range)}),
     * this method will ignore that specific setting. The returned set represents all ranges the
     * device can support under the given {@link SessionConfig}, irrespective of any pre-defined
     * target frame rate within the config itself.
     *
     * <p>When CameraX is configured to run with the camera2 implementation, this list will be
     * derived from
     * {@link android.hardware.camera2.CameraCharacteristics#CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES}
     * , though ranges may be added or removed for compatibility reasons or due to constraints
     * imposed by the {@link SessionConfig}.
     *
     * <p>The returned set of frame rate ranges is guaranteed to be supported with the given
     * {@link SessionConfig}. An empty set will be returned if the provided {@link SessionConfig}
     * is invalid. The returned set does not have any ordering guarantees.
     *
     * @param sessionConfig The {@link SessionConfig} to query supported frame rate ranges for.
     * @return The set of FPS ranges supported by the device's AE algorithm for the given session
     * config.
     * @see SessionConfig.Builder#setFrameRateRange(Range)
     */
    default @NonNull Set<Range<Integer>> getSupportedFrameRateRanges(
            @NonNull SessionConfig sessionConfig) {
        return Collections.emptySet();
    }

    /**
     * Returns whether logical multi-camera is supported on this camera.
     *
     * <p>A logical camera is a grouping of two or more physical cameras. See
     * <a href="https://developer.android.com/media/camera/camera2/multi-camera">Multi-camera API</a>.
     *
     * @return {@code true} if logical multi-camera is supported on this camera, {@code false}
     * otherwise.
     * @see android.hardware.camera2.CameraMetadata
     * #REQUEST_AVAILABLE_CAPABILITIES_LOGICAL_MULTI_CAMERA
     */
    default boolean isLogicalMultiCameraSupported() {
        return false;
    }

    /**
     * Returns if {@link ImageFormat#PRIVATE} reprocessing is supported on the device.
     *
     * @return true if supported, otherwise false.
     * @see android.hardware.camera2.CameraMetadata
     * #REQUEST_AVAILABLE_CAPABILITIES_PRIVATE_REPROCESSING
     */
    @RestrictTo(Scope.LIBRARY_GROUP)
    default boolean isPrivateReprocessingSupported() {
        return false;
    }

    /**
     * Returns the supported dynamic ranges of this camera from a set of candidate dynamic ranges.
     *
     * <p>Dynamic range specifies how the range of colors, highlights and shadows captured by
     * the frame producer are represented on a display. Some dynamic ranges allow the preview
     * surface to make full use of the extended range of brightness of the display.
     *
     * <p>The returned dynamic ranges are those which the camera can produce. However, because
     * care usually needs to be taken to ensure the frames produced can be displayed correctly,
     * the returned dynamic ranges will be limited to those passed in to {@code
     * candidateDynamicRanges}. For example, if the device display supports HLG, HDR10 and
     * HDR10+, and you're attempting to use a UI component to receive frames from those dynamic
     * ranges that you know will be display correctly, you would use a {@code
     * candidateDynamicRanges} set consisting of {@code {DynamicRange.HLG_10_BIT,
     * DynamicRange.HDR10_10_BIT, DynamicRange.HDR10_PLUS_10_BIT}}. If the only 10-bit/HDR {@code
     * DynamicRange} the camera can produce is {@code HLG_10_BIT}, then that will be the only
     * dynamic range returned by this method given the above candidate list.
     *
     * <p>Consult the documentation of each use case to determine whether using the dynamic ranges
     * published here are appropriate. Some use cases may have complex requirements that prohibit
     * them from publishing a candidate list for use with this method, such as
     * {@link androidx.camera.video.Recorder Recorder}. For those cases, alternative APIs may be
     * present for querying the supported dynamic ranges that can be set on the use case.
     *
     * <p>The dynamic ranges published as return values by this method are fully-defined. That is,
     * the resulting set will not contain dynamic ranges such as {@link DynamicRange#UNSPECIFIED} or
     * {@link DynamicRange#HDR_UNSPECIFIED_10_BIT}. However, non-fully-defined dynamic ranges can
     * be used in {@code candidateDynamicRanges}, and will resolve to fully-defined dynamic ranges
     * in the resulting set. To query all dynamic ranges the camera can produce, {@code
     * Collections.singleton(DynamicRange.UNSPECIFIED}} can be used as the candidate set.
     *
     * <p>Because SDR is always supported, including {@link DynamicRange#SDR} in {@code
     * candidateDynamicRanges} will always result in {@code SDR} being present in the result set.
     * If an empty candidate set is provided, an {@link IllegalArgumentException} will be thrown.
     *
     * @param candidateDynamicRanges a set of dynamic ranges representing the dynamic ranges the
     *                               consumer of frames can support. Note that each use case may
     *                               have its own requirements on which dynamic ranges it can
     *                               consume based on how it is configured, and those dynamic
     *                               ranges may not be published as a set of candidate dynamic
     *                               ranges. In that case, this API may not be appropriate. An
     *                               example of this is
     *                               {@link androidx.camera.video.VideoCapture VideoCapture}'s
     *                               {@link androidx.camera.video.Recorder Recorder} class, which
     *                               must also take into account the dynamic ranges supported by
     *                               the media codecs on the device, and the quality of the video
     *                               being recorded. For that class, it is recommended to use
     *            {@link androidx.camera.video.RecorderVideoCapabilities#getSupportedDynamicRanges()
     *                               RecorderVideoCapabilities.getSupportedDynamicRanges()}
     *                               instead.
     * @return a set of dynamic ranges supported by the camera based on the candidate dynamic ranges
     * @throws IllegalArgumentException if an empty candidate dynamic range set is provided.
     *
     * @see Preview.Builder#setDynamicRange(DynamicRange)
     * @see androidx.camera.video.RecorderVideoCapabilities#getSupportedDynamicRanges()
     */
    default @NonNull Set<DynamicRange> querySupportedDynamicRanges(
            @NonNull Set<DynamicRange> candidateDynamicRanges) {
        // For the default implementation, only assume SDR is supported.
        return DynamicRanges.findAllPossibleMatches(candidateDynamicRanges,
                Collections.singleton(DynamicRange.SDR));
    }

    /**
     * Returns the set of {@link ColorSpace}s supported by this camera for the given
     * {@link DynamicRange}.
     *
     * <p>The returned set contains concrete color spaces (such as {@link ColorSpace#SRGB} or
     * {@link ColorSpace#DISPLAY_P3}) and never includes {@link ColorSpace#UNSPECIFIED}. Note that
     * camera-level support for a color space does not guarantee support for every combination of
     * {@link UseCase}s, output formats, or effects; use
     * {@link #isSessionConfigSupported(SessionConfig)} to verify a complete {@link SessionConfig}
     * before binding.
     *
     * <p>On Android 13 (API 33), HDR color spaces such as {@link ColorSpace#BT2020_HLG} and
     * {@link ColorSpace#BT2020_PQ} may be supported by the camera as part of configuring a 10-bit
     * HDR {@link DynamicRange} (for example, {@link DynamicRange#HLG_10_BIT} or
     * {@link DynamicRange#HDR10_10_BIT}), but cannot be set directly via
     * {@link SessionConfig.Builder#setColorSpace(ColorSpace)} because explicit session color space
     * configuration requires Android 14 (API 34) or higher. Accordingly, on API 33 and below, this
     * method returns at most {@link ColorSpace#SRGB} for SDR-compatible dynamic ranges and an empty
     * set for HDR dynamic ranges.
     *
     * <pre>{@code
     * Set<ColorSpace> supportedColorSpaces =
     *         cameraInfo.getSupportedColorSpaces(DynamicRange.SDR);
     * if (supportedColorSpaces.contains(ColorSpace.DISPLAY_P3)) {
     *     SessionConfig sessionConfig = new SessionConfig.Builder(preview, imageCapture)
     *             .setColorSpace(ColorSpace.DISPLAY_P3)
     *             .build();
     *     if (cameraInfo.isSessionConfigSupported(sessionConfig)) {
     *         cameraProvider.bindToLifecycle(lifecycleOwner, cameraSelector, sessionConfig);
     *     }
     * }
     * }</pre>
     *
     * @param dynamicRange The {@link DynamicRange} to query compatible color spaces for.
     * @return An unmodifiable set of supported {@link ColorSpace}s, or an empty set if no color
     * spaces are supported for the given {@code dynamicRange}.
     * @see SessionConfig.Builder#setColorSpace(ColorSpace)
     * @see #isSessionConfigSupported(SessionConfig)
     */
    // TODO: b/561876511 - Make this public
    @RestrictTo(Scope.LIBRARY_GROUP)
    default @NonNull Set<ColorSpace> getSupportedColorSpaces(
            @NonNull DynamicRange dynamicRange) {
        if (DynamicRanges.canResolve(dynamicRange, Collections.singleton(DynamicRange.SDR))) {
            return Collections.singleton(ColorSpace.SRGB);
        }
        return Collections.emptySet();
    }

    /**
     * Returns a set of physical camera {@link CameraInfo}s.
     *
     * <p>A logical camera is a grouping of two or more physical cameras. See
     * <a href="https://developer.android.com/media/camera/camera2/multi-camera">Multi-camera API</a>.
     *
     * <p>Use {@link #isLogicalMultiCameraSupported()} to check whether logical multi-camera is
     * supported on this camera. If it isn't, an empty set is returned.
     *
     * <p>Each returned {@code CameraInfo} represents a physical camera of this logical camera and
     * can be used to query its static properties, such as {@link #getCameraIdentifier()},
     * {@link #getLensFacing()}, {@link #getSensorRotationDegrees()}, and
     * {@link #getIntrinsicZoomRatio()}. Camera states and supported capabilities should be queried
     * on the logical camera.
     *
     * @return the set of physical {@code CameraInfo} instances of this logical camera, or an empty
     * set if logical multi-camera is not supported on this camera.
     * @see #isLogicalMultiCameraSupported()
     */
    default @NonNull Set<CameraInfo> getPhysicalCameraInfos() {
        return Collections.emptySet();
    }

    /**
     * Returns the maximum torch strength level.
     *
     * @return the maximum strength level, or {@link #TORCH_STRENGTH_LEVEL_UNSUPPORTED} if the
     * device doesn't have a flash unit or doesn't support configuring torch strength.
     */
    @IntRange(from = 0)
    default int getMaxTorchStrengthLevel() {
        return TORCH_STRENGTH_LEVEL_UNSUPPORTED;
    }

    /**
     * Returns the {@link LiveData} of the torch strength level.
     *
     * <p>The value of the {@link LiveData} will be the default torch strength level of this
     * device if {@link CameraControl#setTorchStrengthLevel(int)} hasn't been called.
     *
     * <p>The value of the {@link LiveData} will be {@link #TORCH_STRENGTH_LEVEL_UNSUPPORTED} if
     * the device doesn't have a flash unit or doesn't support configuring torch strength.
     *
     * @return a {@link LiveData} containing the current torch strength level.
     */
    default @NonNull LiveData<Integer> getTorchStrengthLevel() {
        return new MutableLiveData<>(TORCH_STRENGTH_LEVEL_UNSUPPORTED);
    }

    /**
     * Returns whether configuring torch strength is supported on this camera.
     *
     * <p>If supported, {@link CameraControl#setTorchStrengthLevel(int)} can be used to configure
     * torch strength.
     *
     * <p>If not supported, {@link #getMaxTorchStrengthLevel()} and
     * {@link #getTorchStrengthLevel()} will return {@link #TORCH_STRENGTH_LEVEL_UNSUPPORTED}
     * when called.
     *
     * @return {@code true} if configuring torch strength is supported on the device, otherwise
     * {@code false}.
     * @see CameraControl#setTorchStrengthLevel(int)
     */
    default boolean isTorchStrengthSupported() {
        return false;
    }

    @StringDef(open = true, value = {IMPLEMENTATION_TYPE_UNKNOWN,
            IMPLEMENTATION_TYPE_CAMERA2_LEGACY, IMPLEMENTATION_TYPE_CAMERA2,
            IMPLEMENTATION_TYPE_FAKE})
    @Retention(RetentionPolicy.SOURCE)
    @RestrictTo(Scope.LIBRARY_GROUP)
    @interface ImplementationType {
    }

    /**
     * Returns whether low-light boost is supported on this camera. Low-light boost can be turned
     * on via {@link CameraControl#enableLowLightBoostAsync(boolean)}.
     *
     * @return {@code true} if low-light boost is supported on this camera, {@code false}
     * otherwise.
     * @see CameraControl#enableLowLightBoostAsync(boolean)
     * @see CaptureRequest#CONTROL_AE_MODE_ON_LOW_LIGHT_BOOST_BRIGHTNESS_PRIORITY
     */
    default boolean isLowLightBoostSupported() {
        return false;
    }

    /**
     * Returns a {@link LiveData} of current {@link LowLightBoostState}.
     *
     * <p>Low-light boost can be turned on via
     * {@link CameraControl#enableLowLightBoostAsync(boolean)} which will trigger the change
     * event to the returned {@link LiveData}. Apps can either get immediate value via
     * {@link LiveData#getValue()} or observe it via
     * {@link LiveData#observe(LifecycleOwner, Observer)} to update low-light boost UI accordingly.
     *
     * <p>If the camera doesn't support low-light boost, then the state will always be
     * {@link LowLightBoostState#OFF}.
     *
     * @return a {@link LiveData} containing current low-light boost state.
     */
    default @NonNull LiveData<Integer> getLowLightBoostState() {
        return new MutableLiveData<>(LowLightBoostState.OFF);
    }

    /**
     * Returns whether the night mode indicator is supported on this camera.
     *
     * @return {@code true} if the night mode indicator is supported on this camera, {@code false}
     * otherwise.
     * @see CaptureResult#EXTENSION_NIGHT_MODE_INDICATOR
     */
    default boolean isNightModeIndicatorSupported() {
        return false;
    }

    /**
     * Returns a {@link LiveData} which observes the night mode indicator changes.
     *
     * <p>The night mode indicator indicates whether the current environment conditions meet the
     * criteria for Night Mode.
     *
     * <p>The value will be one of {@link NightModeIndicator#UNKNOWN},
     * {@link NightModeIndicator#NOT_RECOMMENDED} or {@link NightModeIndicator#RECOMMENDED}.
     * Meaningful values can only be reported when a camera capture session is in active state
     * after binding {@link UseCase}s with repeating surfaces.
     *
     * <p>If the camera doesn't support night mode indicator, then the value will always be
     * {@link NightModeIndicator#UNKNOWN}.
     *
     * @return a {@link LiveData} of {@link Integer} type to observe the night mode indicator
     * changes.
     */
    default @NonNull LiveData<Integer> getNightModeIndicator() {
        return new MutableLiveData<>(NightModeIndicator.UNKNOWN);
    }

    /**
     * Returns if the provided {@link SessionConfig} is supported by the camera.
     *
     * <p>This method checks if the camera can support the configuration contained within the given
     * {@link SessionConfig}. This includes surfaces, features, and other parameters. It can also be
     * used with subtypes of {@link SessionConfig}, such as
     * {@link androidx.camera.video.HighSpeedVideoSessionConfig} or
     * {@link androidx.camera.extensions.ExtensionSessionConfig}, to verify if those specific
     * configurations are supported.
     *
     * <p>This API can be used before calling {@code bindToLifecycle} API to know if binding a
     * {@link SessionConfig} with some given combination of feature groups will work or not.
     *
     * <p> The following pseudo-code shows an example of how to use this API:
     * <pre>{@code
     * // Disable the unsupported feature options in app feature menu UI once some features have
     * // already been selected and adding these features will lead to an unsupported configuration.
     * void disableUnsupportedFeatures(Set<GroupableFeature> selectedFeatures,
     *         Set<GroupableFeature> appFeatureOptions) {
     *     for (GroupableFeature featureOption : appFeatureOptions) {
     *         if (selectedFeatures.contains(featureOption)) { continue; }
     *
     *         List<GroupableFeature> combinedFeatures = new ArrayList<>(selectedFeatures);
     *         combinedFeatures.add(featureOption);
     *         SessionConfig sessionConfig =
     *             new SessionConfig.Builder(useCases)
     *                 .addRequiredFeatureGroup(combinedFeatures.toArray(new Feature[0]))
     *                 .build();
     *
     *         if (!cameraInfo.isSessionConfigSupported(sessionConfig)) {
     *             disableFeatureOptionInUi(featureOption); // e.g. app logic to disable a menu item
     *         }
     *     }
     * }}</pre>
     *
     * @param sessionConfig The {@link SessionConfig} to be checked.
     * @return Whether the provided {@link SessionConfig} is supported or not.
     * @throws IllegalArgumentException If some features conflict with each other by having
     *   different values for the same feature type and can thus never be supported together.
     * @see androidx.camera.core.featuregroup.GroupableFeature
     */
    default boolean isSessionConfigSupported(@NonNull SessionConfig sessionConfig) {
        return false;
    }

    /**
     * Returns the unique, stable CameraX identifier for this camera, if available.
     *
     * <p>For most standard CameraX implementations, this will return a non-null identifier.
     * However, some legacy or testing implementations may not have a valid identifier, in which
     * case this method will return {@code null}.
     *
     * @return The {@link CameraIdentifier} for this camera, or {@code null} if one is not
     * available.
     */
    @Nullable
    default CameraIdentifier getCameraIdentifier() {
        // For classes that implement CameraInfo but do not override this method,
        // return null to indicate that no identifier is available.
        return null;
    }
}
