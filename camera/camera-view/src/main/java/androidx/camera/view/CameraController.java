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

package androidx.camera.view;

import static androidx.camera.core.impl.utils.Threads.checkMainThread;
import static androidx.camera.core.impl.utils.executor.CameraXExecutors.directExecutor;
import static androidx.camera.core.impl.utils.executor.CameraXExecutors.mainThreadExecutor;
import static androidx.camera.core.impl.utils.futures.Futures.transform;
import static androidx.camera.view.internal.ScreenFlashUiInfo.ProviderType.PREVIEW_VIEW;
import static androidx.camera.view.internal.ScreenFlashUiInfo.ProviderType.SCREEN_FLASH_VIEW;
import static androidx.core.content.ContextCompat.getMainExecutor;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Matrix;
import android.graphics.PointF;
import android.hardware.camera2.CaptureResult;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Range;
import android.util.Rational;
import android.util.Size;
import android.view.Window;

import androidx.annotation.FloatRange;
import androidx.annotation.IntDef;
import androidx.annotation.IntRange;
import androidx.annotation.MainThread;
import androidx.annotation.OptIn;
import androidx.annotation.RequiresApi;
import androidx.annotation.RequiresPermission;
import androidx.annotation.RestrictTo;
import androidx.annotation.VisibleForTesting;
import androidx.camera.core.AspectRatio;
import androidx.camera.core.Camera;
import androidx.camera.core.CameraControl;
import androidx.camera.core.CameraEffect;
import androidx.camera.core.CameraInfo;
import androidx.camera.core.CameraInfoUnavailableException;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.CameraUnavailableException;
import androidx.camera.core.DynamicRange;
import androidx.camera.core.ExperimentalLensFacing;
import androidx.camera.core.ExperimentalUseCaseApi;
import androidx.camera.core.FocusMeteringAction;
import androidx.camera.core.FocusMeteringResult;
import androidx.camera.core.ImageAnalysis;
import androidx.camera.core.ImageCapture;
import androidx.camera.core.ImageCapture.ScreenFlash;
import androidx.camera.core.ImageProxy;
import androidx.camera.core.InitializationException;
import androidx.camera.core.Logger;
import androidx.camera.core.MeteringPoint;
import androidx.camera.core.MeteringPointFactory;
import androidx.camera.core.MirrorMode;
import androidx.camera.core.Preview;
import androidx.camera.core.SessionConfig;
import androidx.camera.core.TorchState;
import androidx.camera.core.UseCase;
import androidx.camera.core.UseCaseGroup;
import androidx.camera.core.ViewPort;
import androidx.camera.core.ZoomState;
import androidx.camera.core.impl.ImageCaptureConfig;
import androidx.camera.core.impl.ImageOutputConfig;
import androidx.camera.core.impl.StreamSpec;
import androidx.camera.core.impl.utils.AspectRatioUtil;
import androidx.camera.core.impl.utils.CameraOrientationUtil;
import androidx.camera.core.impl.utils.ContextUtil;
import androidx.camera.core.impl.utils.LiveDataUtil;
import androidx.camera.core.impl.utils.Threads;
import androidx.camera.core.impl.utils.UseCaseUtil;
import androidx.camera.core.impl.utils.futures.FutureCallback;
import androidx.camera.core.impl.utils.futures.Futures;
import androidx.camera.core.resolutionselector.AspectRatioStrategy;
import androidx.camera.core.resolutionselector.ResolutionSelector;
import androidx.camera.core.resolutionselector.ResolutionStrategy;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.camera.video.FileDescriptorOutputOptions;
import androidx.camera.video.FileOutputOptions;
import androidx.camera.video.HighSpeedVideoSessionConfig;
import androidx.camera.video.MediaStoreOutputOptions;
import androidx.camera.video.OutputOptions;
import androidx.camera.video.PendingRecording;
import androidx.camera.video.QualitySelector;
import androidx.camera.video.Recorder;
import androidx.camera.video.Recording;
import androidx.camera.video.VideoCapture;
import androidx.camera.video.VideoRecordEvent;
import androidx.camera.video.internal.muxer.MuxerFactory;
import androidx.camera.view.internal.ScreenFlashUiInfo;
import androidx.camera.view.video.AudioConfig;
import androidx.core.content.PermissionChecker;
import androidx.core.util.Consumer;
import androidx.core.util.Preconditions;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.google.common.util.concurrent.ListenableFuture;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;

/**
 * The abstract base camera controller class.
 *
 * <p> This a high level controller that provides most of the CameraX core features
 * in a single class. It handles camera initialization, creates and configures {@link UseCase}s.
 * It also listens to device motion sensor and set the target rotation for the use cases.
 *
 * <p> The controller is required to be used with a {@link PreviewView}. {@link PreviewView}
 * provides the UI elements to display camera preview. The layout of the {@link PreviewView} is
 * used to set the crop rect so the output from other use cases matches the preview display in a
 * WYSIWYG way. The controller also listens to {@link PreviewView}'s touch events to handle
 * tap-to-focus and pinch-to-zoom features.
 *
 * <p> This class provides features of 4 {@link UseCase}s: {@link Preview}, {@link ImageCapture},
 * {@link ImageAnalysis} and {@link VideoCapture}. {@link Preview} is required and always enabled.
 * {@link ImageCapture} and {@link ImageAnalysis} are enabled by default. The video capture is
 * disabled by default because it might affect other use cases, especially on lower end devices.
 * It might be necessary to disable {@link ImageCapture} and/or {@link ImageAnalysis} before the
 * video capture feature can be enabled. Disabling/enabling {@link UseCase}s freezes the preview for
 * a short period of time. To avoid the glitch, the {@link UseCase}s need to be enabled/disabled
 * before the controller is set on {@link PreviewView}.
 *
 * <p>There are two main approaches to configure the {@link CameraController}:
 * <ol>
 *     <li><b>Use {@link #setEnabledUseCases(int)}</b>: This is for basic usage scenarios. The
 *     {@link CameraController} will manage the {@link UseCase} lifecycles and configurations for
 *     you. You can enable or disable features like image capture, image analysis, and video
 *     capture as needed.
 *     </li>
 *     <li><b>Use {@link #setSessionConfig(SessionConfig, CameraSelector)}</b>: This approach is
 *     for apps where the methods exposed from the {@link CameraController} can't fulfill their
 *     requirements. Apps can use this to configure the {@link UseCase}s via {@link SessionConfig}
 *     and then they can access those methods via the {@link UseCase}s directly. If apps need to
 *     access many advanced methods from {@link UseCase}s that are not exposed from the
 *     {@link CameraController}, it is recommended to directly use {@link UseCase}s,
 *     {@link PreviewView} and {@code setViewPort} to do the implementation.
 *     When using this approach, a {@link Preview} use case is mandatory. </li> </ol>
 *
 * <p><b>Note on default camera selection and fallback:</b> By default, {@link CameraController}
 * prefers {@link CameraSelector#DEFAULT_BACK_CAMERA}. When using the default selector or
 * {@link #setCameraSelector(CameraSelector)}, if the selected camera is not available on the
 * device (for example, on certain tablets, Chromebooks, or kiosks without a back camera),
 * {@link CameraController} will automatically fall back in order:
 * {@link CameraSelector#DEFAULT_BACK_CAMERA}, {@link CameraSelector#DEFAULT_FRONT_CAMERA}, and
 * finally the first available camera once initialization completes. If no camera is available on
 * the device, binding is skipped without crashing (resulting in a blank preview).
 *
 * <p>Apps that must lock to a specific camera and opt out of automatic fallback should either:
 * <ul>
 *     <li>Wait for {@link #getInitializationFuture()} and check {@link #hasCamera(CameraSelector)}
 *     before binding to a lifecycle or attaching a {@link PreviewView} (see the sample in
 *     {@link #hasCamera(CameraSelector)}), since no camera is opened until both lifecycle binding
 *     and {@link PreviewView} attachment occur; or
 *     <li>Use {@link #setSessionConfig(SessionConfig, CameraSelector)}, which does not perform
 *     automatic camera fallback.
 * </ul>
 */
public abstract class CameraController {

    private static final String TAG = "CameraController";

    // Externally visible error messages.
    private static final String CAMERA_NOT_INITIALIZED = "Camera not initialized.";
    private static final String PREVIEW_VIEW_NOT_ATTACHED =
            "PreviewView not attached to CameraController.";
    private static final String CAMERA_NOT_ATTACHED = "Use cases not attached to camera.";
    private static final String IMAGE_CAPTURE_DISABLED = "ImageCapture disabled.";
    private static final String VIDEO_CAPTURE_DISABLED = "VideoCapture disabled.";
    private static final String VIDEO_RECORDING_UNFINISHED = "Recording video. Only one recording"
            + " can be active at a time.";

    // Auto focus is 1/6 of the area.
    private static final float AF_SIZE = 1.0f / 6.0f;
    private static final float AE_SIZE = AF_SIZE * 1.5f;

    /**
     * {@link ImageAnalysis.Analyzer} option for returning {@link PreviewView} coordinates.
     *
     * <p>When the {@link ImageAnalysis.Analyzer} is configured with this option, it will receive a
     * {@link Matrix} that will receive a value that represents the transformation from camera
     * sensor to the {@link PreviewView}, which can be used for highlighting detected result in
     * {@link PreviewView}. For example, laying over a bounding box on top of the detected face.
     *
     * <p>Note this option only works if the {@link ImageAnalysis.Analyzer} is set via
     * {@link CameraController#setImageAnalysisAnalyzer}. It will not be effective when used with
     * camera-core directly.
     *
     * @see ImageAnalysis.Analyzer
     * @deprecated Use {@link ImageAnalysis#COORDINATE_SYSTEM_VIEW_REFERENCED} instead.
     */
    @Deprecated
    public static final int COORDINATE_SYSTEM_VIEW_REFERENCED = 1;

    /**
     * No tap-to-focus action has been started by the end user.
     */
    public static final int TAP_TO_FOCUS_NOT_STARTED = 0;

    /**
     * A tap-to-focus action has started but not completed. The app also gets notified with this
     * state if a new action happens before the previous one could finish.
     */
    public static final int TAP_TO_FOCUS_STARTED = 1;

    /**
     * The previous tap-to-focus action was completed successfully and the camera is focused.
     */
    public static final int TAP_TO_FOCUS_FOCUSED = 2;

    /**
     * The previous tap-to-focus action was completed successfully but the camera is still
     * unfocused, similar to the {@link CaptureResult#CONTROL_AF_STATE_NOT_FOCUSED_LOCKED} state.
     * The end user might be able to get a better result by trying again with different camera
     * distances and/or lighting.
     */
    public static final int TAP_TO_FOCUS_NOT_FOCUSED = 3;

    /**
     * The previous tap-to-focus action was failed to complete. This is usually due to device
     * limitations.
     */
    public static final int TAP_TO_FOCUS_FAILED = 4;

    /**
     * Bitmask options to enable/disable use cases.
     */
    @Retention(RetentionPolicy.SOURCE)
    @RestrictTo(RestrictTo.Scope.LIBRARY)
    @IntDef(flag = true, value = {IMAGE_CAPTURE, IMAGE_ANALYSIS, VIDEO_CAPTURE})
    public @interface UseCases {
    }

    /**
     * Bitmask option to enable {@link ImageCapture}. In {@link #setEnabledUseCases}, if
     * {@code (enabledUseCases & IMAGE_CAPTURE) != 0}, then controller will enable image capture
     * features.
     */
    public static final int IMAGE_CAPTURE = 1;
    /**
     * Bitmask option to enable {@link ImageAnalysis}. In {@link #setEnabledUseCases}, if
     * {@code (enabledUseCases & IMAGE_ANALYSIS) != 0}, then controller will enable image
     * analysis features.
     */
    public static final int IMAGE_ANALYSIS = 1 << 1;
    /**
     * Bitmask option to enable video capture use case. In {@link #setEnabledUseCases}, if
     * {@code (enabledUseCases & VIDEO_CAPTURE) != 0}, then controller will enable video capture
     * features.
     */
    public static final int VIDEO_CAPTURE = 1 << 2;

    private static final ScreenFlash NO_OP_SCREEN_FLASH =
            new ScreenFlash() {
                @Override
                public void apply(long expirationTimeMillis,
                        ImageCapture.@NonNull ScreenFlashListener screenFlashListener) {
                    screenFlashListener.onCompleted();
                }

                @Override
                public void clear() {

                }
            };

    CameraSelector mCameraSelector = CameraSelector.DEFAULT_BACK_CAMERA;

    // By default, ImageCapture and ImageAnalysis are enabled. VideoCapture is disabled.
    private int mEnabledUseCases = IMAGE_CAPTURE | IMAGE_ANALYSIS;

    // CameraController and PreviewView hold reference to each other. The 2-way link is managed
    // by PreviewView.
    // Synthetic access
    @SuppressWarnings("WeakerAccess")
    @NonNull Preview mPreview;

    @Nullable OutputSize mPreviewTargetSize;
    @Nullable ResolutionSelector mPreviewResolutionSelector;

    // Synthetic access
    @SuppressWarnings("WeakerAccess")
    @NonNull ImageCapture mImageCapture;

    @Nullable OutputSize mImageCaptureTargetSize;
    @Nullable ResolutionSelector mImageCaptureResolutionSelector;

    @Nullable Executor mImageCaptureIoExecutor;

    private @Nullable Executor mAnalysisExecutor;

    private @Nullable Executor mAnalysisBackgroundExecutor;

    private ImageAnalysis.@Nullable Analyzer mAnalysisAnalyzer;

    @NonNull ImageAnalysis mImageAnalysis;

    @Nullable OutputSize mImageAnalysisTargetSize;
    @Nullable ResolutionSelector mImageAnalysisResolutionSelector;

    @NonNull VideoCapture<Recorder> mVideoCapture;

    @Nullable Recording mActiveRecording = null;

    @NonNull Map<Consumer<VideoRecordEvent>, Recording> mRecordingMap = new HashMap<>();

    @NonNull QualitySelector mVideoCaptureQualitySelector = Recorder.DEFAULT_QUALITY_SELECTOR;

    @Nullable MuxerFactory mVideoCaptureMuxerFactory = null;

    @MirrorMode.Mirror
    private int mVideoCaptureMirrorMode = MirrorMode.MIRROR_MODE_OFF;

    private @NonNull DynamicRange mVideoCaptureDynamicRange = DynamicRange.UNSPECIFIED;

    private @NonNull DynamicRange mPreviewDynamicRange = DynamicRange.UNSPECIFIED;

    private @NonNull Range<Integer> mVideoCaptureTargetFrameRate =
            StreamSpec.FRAME_RATE_RANGE_UNSPECIFIED;

    // The latest bound camera.
    // Synthetic access
    @SuppressWarnings("WeakerAccess")
    @Nullable Camera mCamera;

    // Synthetic access
    @SuppressWarnings("WeakerAccess")
    @Nullable ProcessCameraProviderWrapper mCameraProvider;

    // Synthetic access
    @SuppressWarnings("WeakerAccess")
    @Nullable ViewPort mViewPort;

    // Synthetic access
    @SuppressWarnings("WeakerAccess")
    Preview.@Nullable SurfaceProvider mSurfaceProvider;

    private boolean mPinchToZoomEnabled = true;
    private boolean mTapToFocusEnabled = true;
    private FocusMeteringResultCallback mFocusMeteringResultCallback;

    private final ForwardingLiveData<ZoomState> mZoomState = new ForwardingLiveData<>();
    private final ForwardingLiveData<Integer> mTorchState = new ForwardingLiveData<>();
    final MutableLiveData<TapToFocusInfo> mTapToFocusInfoState = new MutableLiveData<>(
            new TapToFocusInfo(TAP_TO_FOCUS_NOT_STARTED, /* tapPoint = */ null));
    final LiveData<Integer> mTapToFocusState = LiveDataUtil.map(mTapToFocusInfoState,
            TapToFocusInfo::getFocusState);

    private final @NonNull PendingValue<Boolean> mPendingEnableTorch = new PendingValue<>();

    private final @NonNull PendingValue<Float> mPendingLinearZoom = new PendingValue<>();

    private final @NonNull PendingValue<Float> mPendingZoomRatio = new PendingValue<>();

    private final @NonNull Set<CameraEffect> mEffects = new HashSet<>();

    private final Context mAppContext;

    private final @NonNull ListenableFuture<Void> mInitializationFuture;

    private final Map<ScreenFlashUiInfo.ProviderType, ScreenFlashUiInfo>
            mScreenFlashUiInfoMap = new HashMap<>();

    private long mTapToFocusAutoCancelDurationNanos = TimeUnit.MILLISECONDS.toNanos(
            FocusMeteringAction.DEFAULT_AUTO_CANCEL_DURATION_MILLIS);

    private boolean mAutoRotationEnabled = true;

    private @Nullable SessionConfig mSessionConfig = null;
    private @Nullable SessionConfig mBoundSessionConfig = null;

    CameraController(@NonNull Context context) {
        this(context, transform(ProcessCameraProvider.getInstance(context),
                ProcessCameraProviderWrapperImpl::new, directExecutor()));
    }

    CameraController(@NonNull Context context,
            @NonNull ListenableFuture<ProcessCameraProviderWrapper> cameraProviderFuture) {
        mAppContext = ContextUtil.getPersistentApplicationContext(context);
        mPreview = createPreview();
        mImageCapture = createImageCapture(null);
        mImageAnalysis = createImageAnalysis(null, null, null);
        mVideoCapture = createVideoCapture();

        // Wait for camera to be initialized before binding use cases.
        mInitializationFuture = transform(
                cameraProviderFuture,
                provider -> {
                    mCameraProvider = provider;
                    resolveCameraSelector();
                    if (mSessionConfig == null) {
                        unbindAllAndRecreate();
                    }
                    startCameraAndTrackStates();
                    return null;
                }, mainThreadExecutor());
    }

    /**
     * Resolves an available {@link CameraSelector} if the current {@link #mCameraSelector} is not
     * available on the device and no {@link SessionConfig} is set.
     *
     * <p>Falls back in the order: {@link CameraSelector#DEFAULT_BACK_CAMERA},
     * {@link CameraSelector#DEFAULT_FRONT_CAMERA}, and then the first available camera.
     */
    @MainThread
    private void resolveCameraSelector() {
        if (mCameraProvider == null || mSessionConfig != null || hasCamera(mCameraSelector)) {
            return;
        }
        CameraSelector fallbackSelector = findFallbackCameraSelector();
        if (fallbackSelector == null) {
            Logger.w(TAG, "No available cameras found on this device.");
            return;
        }
        Logger.w(TAG, "Selected camera is not available. Falling back to "
                + getReadableSelectorString(fallbackSelector));
        mCameraSelector = fallbackSelector;
        resetScreenFlashIfNotFrontCamera(mImageCapture, mCameraSelector);
    }

    private void resetScreenFlashIfNotFrontCamera(@NonNull ImageCapture imageCapture,
            @NonNull CameraSelector cameraSelector) {
        // Reset FLASH_MODE_SCREEN if falling back to a non-front camera to preserve the
        // front-camera screen flash invariant.
        Integer lensFacing = cameraSelector.getLensFacing();
        if (imageCapture.getFlashMode() == ImageCapture.FLASH_MODE_SCREEN
                && (lensFacing == null || lensFacing != CameraSelector.LENS_FACING_FRONT)) {
            Logger.w(TAG, "Resetting FLASH_MODE_SCREEN to FLASH_MODE_OFF because fallback camera "
                    + "is not front-facing.");
            imageCapture.setFlashMode(ImageCapture.FLASH_MODE_OFF);
        }
    }

    @MainThread
    private @Nullable CameraSelector findFallbackCameraSelector() {
        if (hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)) {
            return CameraSelector.DEFAULT_BACK_CAMERA;
        }
        if (hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA)) {
            return CameraSelector.DEFAULT_FRONT_CAMERA;
        }
        List<CameraInfo> availableCameraInfos = mCameraProvider.getAvailableCameraInfos();
        if (!availableCameraInfos.isEmpty()) {
            return availableCameraInfos.get(0).getCameraSelector();
        }
        return null;
    }

    /**
     * Gets a {@link ListenableFuture} that completes when camera initialization completes.
     *
     * <p>This future may fail with an {@link InitializationException} and associated cause that
     * can be retrieved by {@link Throwable#getCause()}. The cause will be a
     * {@link CameraUnavailableException} if it fails to access any camera during initialization.
     *
     * <p>In the rare case that the future fails with {@link CameraUnavailableException}, the
     * camera will become unusable. This could happen for various reasons, for example hardware
     * failure or the camera being held by another process. If the failure is temporary, killing
     * and restarting the app might fix the issue.
     *
     * <p>The initialization also tries to bind use cases before completing the
     * {@link ListenableFuture}. The {@link ListenableFuture} will complete successfully
     * regardless of whether the use cases are ready to be bound, e.g. it will complete
     * successfully even if the controller is not set on a {@link PreviewView} or if no cameras are
     * available on the device. However, the {@link ListenableFuture} will fail if the enabled use
     * cases are not supported by the resolved camera.
     *
     * @see ProcessCameraProvider#getInstance
     */
    public @NonNull ListenableFuture<Void> getInitializationFuture() {
        return mInitializationFuture;
    }

    /**
     * Implemented by children to refresh after {@link UseCase} is changed.
     *
     * @throws IllegalStateException For invalid {@link UseCase} combinations.
     * @throws RuntimeException For invalid {@link CameraEffect} combinations.
     */
    abstract @Nullable Camera startCamera();

    private boolean isCameraInitialized() {
        return mCameraProvider != null;
    }

    private boolean isPreviewViewAttached() {
        return mSurfaceProvider != null && mViewPort != null;
    }

    private boolean isCameraAttached() {
        return mCamera != null;
    }

    /**
     * Sets whether to enable auto-rotation.
     *
     * <p>When enabled, {@link CameraController} will monitor the device rotation changes and set
     * the target rotation for non-preview use cases (e.g. image capture, video capture, and image
     * analysis). This ensures the output images/videos are oriented correctly relative to the
     * device.
     *
     * <p>Auto-rotation is enabled by default.
     *
     * <p>If a {@link SessionConfig} is set via
     * {@link #setSessionConfig(SessionConfig, CameraSelector)}, the auto-rotation setting in the
     * provided {@link SessionConfig} will be overridden by the state of this controller.
     *
     * <p>Changing the value will reconfigure the camera which will cause additional latency. To
     * avoid this, set the value before controller is bound to the lifecycle.
     *
     * @param enabled {@code true} to enable auto-rotation, {@code false} to disable.
     */
    @MainThread
    public void setAutoRotationEnabled(boolean enabled) {
        checkMainThread();
        if (mAutoRotationEnabled == enabled) {
            return;
        }
        mAutoRotationEnabled = enabled;
        unbindSessionConfig();
        startCameraAndTrackStates();
    }

    /**
     * Returns whether auto-rotation is enabled.
     *
     * @return {@code true} if auto-rotation is enabled, {@code false} otherwise.
     * @see #setAutoRotationEnabled(boolean)
     */
    @MainThread
    public boolean isAutoRotationEnabled() {
        checkMainThread();
        return mAutoRotationEnabled;
    }

    /**
     * Enables or disables use cases.
     *
     * <p>Use cases need to be enabled before they can be used. By default, {@link #IMAGE_CAPTURE}
     * and {@link #IMAGE_ANALYSIS} are enabled, and {@link #VIDEO_CAPTURE} is disabled. This is
     * necessary because {@link #VIDEO_CAPTURE} may affect the available resolutions for other use
     * cases, especially on lower end devices.
     *
     * <p>To make sure getting the maximum resolution, only enable {@link #VIDEO_CAPTURE} when
     * shooting video. For example:
     *
     * <pre><code>
     * // By default, image capture is enabled. Taking picture works.
     * controller.takePicture(...);
     *
     * // Switch to video capture to shoot video.
     * controller.setEnabledUseCases(VIDEO_CAPTURE);
     * controller.startRecording(...);
     *
     * // Switch back to image capture and image analysis before taking another picture.
     * controller.setEnabledUseCases(IMAGE_CAPTURE|IMAGE_ANALYSIS);
     * controller.takePicture(...);
     *
     * </code></pre>
     *
     * @param enabledUseCases one or more of the following use cases, bitwise-OR-ed together:
     * {@link #IMAGE_CAPTURE}, {@link #IMAGE_ANALYSIS} and/or {@link #VIDEO_CAPTURE}.
     * @throws IllegalStateException If the current camera selector is unable to resolve a camera
     * to be used for the enabled use cases, or if a {@link SessionConfig} has been set to the
     * CameraController.
     * @see UseCase
     * @see ImageCapture
     * @see ImageAnalysis
     */
    @MainThread
    public void setEnabledUseCases(@UseCases int enabledUseCases) {
        checkMainThread();
        throwExceptionIfSessionConfigExists("setEnabledUseCases");
        if (enabledUseCases == mEnabledUseCases) {
            return;
        }
        int oldEnabledUseCases = mEnabledUseCases;
        mEnabledUseCases = enabledUseCases;
        if (!isVideoCaptureEnabled() && isRecording()) {
            stopRecording();
        }
        startCameraAndTrackStates(() -> {
            mEnabledUseCases = oldEnabledUseCases;
            Logger.w(TAG,
                    "setEnabledUseCases: failed to enable use cases properly for enabledUseCases = "
                            + Integer.toBinaryString(enabledUseCases)
                            + ", restoring back previous values " + Integer.toBinaryString(
                            oldEnabledUseCases));
        });
    }

    /**
     * Sets the {@link SessionConfig} with the {@link CameraSelector} for the
     * {@link CameraController}.
     *
     * <p>When a {@link SessionConfig} is provided, {@link CameraController} will connect to the
     * {@link UseCase}s in the session config. This is useful for accessing the methods that are
     * not exposed from the {@link CameraController} directly.
     *
     * <p>The following code sample shows how to create a {@link SessionConfig} with a
     * {@link Preview} and an {@link ImageCapture} use case and set it to the controller.
     * <pre><code>
     *     // Create a LifecycleCameraController instance.
     *     LifecycleCameraController controller = new LifecycleCameraController(context);
     *
     *     // Create the UseCases.
     *     Preview preview = new Preview.Builder().build();
     *     ImageCapture imageCapture = new ImageCapture.Builder().build();
     *
     *     // Create the SessionConfig.
     *     SessionConfig sessionConfig = new SessionConfig.Builder()
     *             .addUseCase(preview)
     *             .addUseCase(imageCapture)
     *             .build();
     *
     *     // Set the SessionConfig to the controller.
     *     controller.setSessionConfig(sessionConfig, CameraSelector.DEFAULT_BACK_CAMERA);
     *
     *     // The controller can now be used with a PreviewView to display the preview.
     *     previewView.setController(controller);
     *
     *     // Bind the controller to a LifecycleOwner.
     *     controller.bindToLifecycle(lifecycleOwner);
     * </code></pre>
     *
     * <p><b>Requirements:</b>
     * <ul>
     * <li>The provided {@link SessionConfig} must contain a {@link Preview}.
     * <li>The controller must be set on a {@link PreviewView} for the preview to be displayed.
     * The {@link PreviewView}'s {@link Preview.SurfaceProvider} will overwrite the one in the
     * {@link Preview} use case within the {@code SessionConfig}.
     * <li>If the {@link SessionConfig} includes a {@link VideoCapture} use case, it must be
     * created with a {@link Recorder} instance for video recording to work correctly.
     * </ul>
     *
     * <p>Once a {@link SessionConfig} is set, most setter functions will result in an
     * {@link IllegalStateException} because the {@link UseCase} configuration is considered
     * immutable. The only exceptions are methods that do not modify the {@link UseCase}
     * configuration. These methods are:
     * <ul>
     * <li>{@link #setImageCaptureFlashMode(int)}</li>
     * <li>{@link #setCameraSelector(CameraSelector)}</li>
     * <li>{@link #setPinchToZoomEnabled(boolean)}</li>
     * <li>{@link #setTapToFocusEnabled(boolean)}</li>
     * <li>{@link #setTapToFocusAutoCancelDuration(long, TimeUnit)}</li>
     * <li>{@link #setZoomRatio(float)}</li>
     * <li>{@link #setLinearZoom(float)}</li>
     * <li>{@link #enableTorch(boolean)}</li>
     * </ul>
     *
     * <p>The {@link ViewPort} in the given {@link SessionConfig} will be overwritten by the
     * value according to layout of the associated {@link PreviewView}. This is to maintain the
     * WYSIWYG design purpose of {@link CameraController}.
     *
     * <p>For {@link SessionConfig} with advanced settings that might only be supported on specific
     * camera devices, it is recommended to check whether it can be supported via
     * {@link CameraInfo#isSessionConfigSupported(SessionConfig)} before setting to the
     * {@link CameraController}.
     *
     * <p>{@link HighSpeedVideoSessionConfig} is not supported because it is not compatible with
     * {@link ViewPort}, which is always enabled by {@link CameraController}.
     *
     * <p>{@link CameraController} will override the {@code autoRotationEnabled} setting in the
     * provided {@link SessionConfig} to match its current state. See {@link
     * #setAutoRotationEnabled(boolean)} for more information.
     *
     * <p>Unlike {@link #setCameraSelector(CameraSelector)}, this method does <b>not</b> fall back
     * to another camera if the provided {@code cameraSelector} is unavailable on the device. If
     * {@code cameraSelector} cannot resolve an available camera, binding is skipped without
     * throwing an exception (resulting in a blank preview). If {@code cameraSelector} resolves to
     * an available camera that does not support {@code sessionConfig}, an
     * {@link IllegalArgumentException} will be thrown. To check camera availability beforehand,
     * use {@link #hasCamera(CameraSelector)} after {@link #getInitializationFuture()} completes.
     *
     * @param sessionConfig  The {@link SessionConfig} to be used. This can be a standard
     *                       {@link SessionConfig} or an
     *                       {@link androidx.camera.extensions.ExtensionSessionConfig}.
     * @param cameraSelector The {@link CameraSelector} for choosing the camera to which the
     *                       {@code sessionConfig} is applied.
     * @throws IllegalArgumentException if the provided {@code sessionConfig} is invalid (e.g.
     *                                  missing a required {@link Preview}, or containing an
     *                                  unsupported {@link UseCase} combination) or cannot be used
     *                                  to create a functional camera capture session.
     */
    @MainThread
    public void setSessionConfig(@NonNull SessionConfig sessionConfig,
            @NonNull CameraSelector cameraSelector) {
        checkMainThread();
        if (mSessionConfig == sessionConfig && mCameraSelector == cameraSelector) {
            return;
        }

        if (sessionConfig instanceof HighSpeedVideoSessionConfig) {
            throw new IllegalArgumentException(
                    "CameraController does not support HighSpeedVideoSessionConfig!");
        }

        ImageCapture imageCapture = UseCaseUtil.findImageCapture(sessionConfig.getUseCases());
        if (imageCapture != null) {
            validateFlashModeScreenConditions(imageCapture, cameraSelector);
        }

        if (isRecording()) {
            stopRecording();
        }

        unbindSessionConfig();

        if (isCameraInitialized()) {
            if (!hasCamera(cameraSelector)) {
                Logger.w(TAG, "Selected camera is not available for SessionConfig: "
                        + getReadableSelectorString(cameraSelector));
            } else if (!isConfigurationSupported(cameraSelector, sessionConfig)) {
                throw new IllegalArgumentException(
                        "The camera resolved by the camera selector can not support the session "
                                + "config.");
            }
        }
        int oldEnabledUseCases = mEnabledUseCases;
        mEnabledUseCases = initializeStateFromSessionConfig(sessionConfig);

        SessionConfig oldSessionConfig = mSessionConfig;
        CameraSelector oldCameraSelector = mCameraSelector;
        mSessionConfig = sessionConfig;
        mCameraSelector = cameraSelector;

        startCameraAndTrackStates(() -> {
            mEnabledUseCases = oldEnabledUseCases;
            mSessionConfig = oldSessionConfig;
            mCameraSelector = oldCameraSelector;
            if (mSessionConfig != null) {
                initializeStateFromSessionConfig(mSessionConfig);
            }
            Logger.w(TAG, "Failed to set the session config, restoring back previous values!");
        });
    }

    @SuppressWarnings("unchecked")
    private int initializeStateFromSessionConfig(@NonNull SessionConfig sessionConfig) {
        List<UseCase> useCases = sessionConfig.getUseCases();
        Preview preview = UseCaseUtil.findPreview(useCases);

        // Preview with PreviewView surface provider must be included.
        Preconditions.checkArgument(preview != null,
                "A Preview is required for using CameraController!");

        int enabledUseCases = 0;

        // If VideoCapture is included, it must use Recorder as its Output.
        UseCase videoCapture = UseCaseUtil.findVideoCapture(useCases);
        if (videoCapture instanceof VideoCapture) {
            Preconditions.checkArgument(
                    ((VideoCapture<?>) videoCapture).getOutput() instanceof Recorder,
                    "To set a SessionConfig to the CameraController, the VideoCapture inside must"
                            + " use a Recorder as its Output!");
            enabledUseCases |= VIDEO_CAPTURE;
            //noinspection unchecked
            mVideoCapture = (VideoCapture<Recorder>) videoCapture;
        } else {
            mVideoCapture = createVideoCapture();
        }

        mPreview = preview;
        mPreview.setSurfaceProvider(mSurfaceProvider);

        ImageCapture imageCapture = UseCaseUtil.findImageCapture(useCases);
        if (imageCapture != null) {
            enabledUseCases |= IMAGE_CAPTURE;
            mImageCapture = imageCapture;
        } else {
            mImageCapture = createImageCapture(null);
        }
        ImageAnalysis imageAnalysis = UseCaseUtil.findImageAnalysis(useCases);
        if (imageAnalysis != null) {
            enabledUseCases |= IMAGE_ANALYSIS;
            mImageAnalysis = imageAnalysis;
        } else {
            mImageAnalysis = createImageAnalysis(null, null, null);
        }

        return enabledUseCases;
    }

    /**
     * Checks if the given use case mask is enabled.
     *
     * @param useCaseMask One of the {@link #IMAGE_CAPTURE}, {@link #IMAGE_ANALYSIS} or
     * {@link #VIDEO_CAPTURE}.
     * @return {@code true} if the use case is enabled.
     */
    private boolean isUseCaseEnabled(int useCaseMask) {
        return (mEnabledUseCases & useCaseMask) != 0;
    }

    /**
     * Configures the resolution on the config.
     *
     * <p>If the {@link ResolutionSelector} and the {@link OutputSize} are set at the same time,
     * the {@link ResolutionSelector} takes precedence.
     *
     * <p>If the given {@link ResolutionSelector} is {@code null} and {@link OutputSize}, the
     * {@link AspectRatioStrategy} will be override to match the {@link ViewPort}.
     */
    private void configureResolution(ImageOutputConfig.@NonNull Builder<?> builder,
            @Nullable ResolutionSelector resolutionSelector, @Nullable OutputSize outputSize) {
        if (resolutionSelector != null) {
            builder.setResolutionSelector(resolutionSelector);
        } else if (outputSize != null) {
            setTargetOutputSize(builder, outputSize);
        } else if (mViewPort != null) {
            // Override the aspect ratio strategy if viewport is set and there's no resolution
            // selector explicitly set by the user.
            AspectRatioStrategy aspectRatioStrategy = getViewportAspectRatioStrategy(mViewPort);
            if (aspectRatioStrategy != null) {
                builder.setResolutionSelector(
                        new ResolutionSelector.Builder().setAspectRatioStrategy(
                                aspectRatioStrategy).build());
            }
        }
    }

    /**
     * Sets the target aspect ratio or target resolution based on {@link OutputSize}.
     */
    private void setTargetOutputSize(ImageOutputConfig.@NonNull Builder<?> builder,
            @Nullable OutputSize outputSize) {
        if (outputSize == null) {
            return;
        }
        if (outputSize.getResolution() != null) {
            builder.setTargetResolution(outputSize.getResolution());
        } else if (outputSize.getAspectRatio() != OutputSize.UNASSIGNED_ASPECT_RATIO) {
            builder.setTargetAspectRatio(outputSize.getAspectRatio());
        } else {
            Logger.e(TAG, "Invalid target surface size. " + outputSize);
        }
    }

    /**
     * Checks if two {@link OutputSize} are equal.
     */
    private boolean isOutputSizeEqual(
            @Nullable OutputSize currentSize,
            @Nullable OutputSize newSize) {
        if (currentSize == newSize) {
            return true;
        }
        return currentSize != null && currentSize.equals(newSize);
    }

    // ------------------
    // Preview use case.
    // ------------------

    /**
     * Internal API used by {@link PreviewView} to notify changes.
     */
    @SuppressLint({"MissingPermission", "WrongConstant"})
    @MainThread
    void attachPreviewSurface(Preview.@NonNull SurfaceProvider surfaceProvider,
            @NonNull ViewPort viewPort) {
        checkMainThread();
        if (mSurfaceProvider != surfaceProvider) {
            mSurfaceProvider = surfaceProvider;
            mPreview.setSurfaceProvider(surfaceProvider);
        }
        boolean shouldUnbindAndRecreate =
                mSessionConfig == null && (mViewPort == null || getViewportAspectRatioStrategy(
                        viewPort) != getViewportAspectRatioStrategy(mViewPort));
        mViewPort = viewPort;
        if (shouldUnbindAndRecreate) {
            unbindAllAndRecreate();
        }
        startCameraAndTrackStates();
    }

    /**
     * Clears {@link PreviewView} to remove the UI reference.
     */
    @MainThread
    void clearPreviewSurface() {
        checkMainThread();
        unbindSessionConfig();
        mPreview.setSurfaceProvider(null);
        mCamera = null;
        mSurfaceProvider = null;
        mViewPort = null;
    }

    /**
     * Sets the intended output size for {@link Preview}.
     *
     * <p>The value is used as a hint when determining the resolution and aspect ratio of the
     * preview. The actual output may differ from the requested value due to device constraints.
     *
     * <p>When set to {@code null}, the output will be based on the default config of
     * {@link Preview}.
     *
     * <p>Changing the value will reconfigure the camera which will cause additional latency. To
     * avoid this, set the value before controller is bound to lifecycle.
     *
     * @param targetSize the intended output size for {@link Preview}.
     * @throws IllegalStateException if a {@link SessionConfig} has been set to the
     * CameraController.
     * @see Preview.Builder#setTargetAspectRatio(int)
     * @see Preview.Builder#setTargetResolution(Size)
     * @deprecated Use {@link #setPreviewResolutionSelector(ResolutionSelector)} instead.
     */
    @MainThread
    @Deprecated
    public void setPreviewTargetSize(@Nullable OutputSize targetSize) {
        checkMainThread();
        throwExceptionIfSessionConfigExists("setPreviewTargetSize");
        if (isOutputSizeEqual(mPreviewTargetSize, targetSize)) {
            return;
        }
        mPreviewTargetSize = targetSize;
        recreatePreview(/* shouldUnbind= */ true);
        startCameraAndTrackStates();
    }

    /**
     * Returns the intended output size for {@link Preview} set by
     * {@link #setPreviewTargetSize(OutputSize)}, or {@code null} if not set.
     *
     * @deprecated Use {@link #getPreviewResolutionSelector()} instead.
     */
    @MainThread
    @Deprecated
    public @Nullable OutputSize getPreviewTargetSize() {
        checkMainThread();
        return mSessionConfig == null ? mPreviewTargetSize : null;
    }

    /**
     * Sets the {@link ResolutionSelector} for {@link Preview}.
     *
     * <p>CameraX uses this value as a hint to select the resolution for preview. The actual
     * output may differ from the requested value due to device constraints. When set to
     * {@code null}, CameraX will use the default config of {@link Preview}. By default, the
     * selected resolution will be limited by the {@code PREVIEW} size which is defined as the best
     * size match to the device's screen resolution, or to 1080p (1920x1080), whichever is smaller.
     *
     * <p>Changing the value will reconfigure the camera which will cause additional latency. To
     * avoid this, set the value before controller is bound to lifecycle.
     *
     * @throws IllegalStateException if a {@link SessionConfig} has been set to the
     * CameraController.
     * @see Preview.Builder#setResolutionSelector(ResolutionSelector)
     */
    @MainThread
    public void setPreviewResolutionSelector(@Nullable ResolutionSelector resolutionSelector) {
        checkMainThread();
        throwExceptionIfSessionConfigExists("setPreviewResolutionSelector");
        if (mPreviewResolutionSelector == resolutionSelector) {
            return;
        }
        mPreviewResolutionSelector = resolutionSelector;
        recreatePreview(/* shouldUnbind= */ true);
        startCameraAndTrackStates();
    }

    /**
     * Returns the {@link ResolutionSelector} for {@link Preview}.
     *
     * <p>This method returns the value set by
     * {@link #setPreviewResolutionSelector(ResolutionSelector)}. It returns {@code null} if
     * the value has not been set.
     */
    @MainThread
    public @Nullable ResolutionSelector getPreviewResolutionSelector() {
        checkMainThread();
        if (mSessionConfig != null) {
            return mPreview.getResolutionSelector();
        } else {
            return mPreviewResolutionSelector;
        }
    }

    /**
     * Sets the {@link DynamicRange} for preview.
     *
     * <p>The dynamic range specifies how the range of colors, highlights and shadows that
     * are displayed on a display. Some dynamic ranges will allow the preview to make full use of
     * the extended range of brightness of a display.
     *
     * <p>The supported dynamic ranges of the camera can be queried using
     * {@link CameraInfo#querySupportedDynamicRanges(Set)}.
     *
     * <p>It is possible to choose a high dynamic range (HDR) with unspecified encoding by providing
     * {@link DynamicRange#HDR_UNSPECIFIED_10_BIT}. If the dynamic range is not provided, the
     * default value is {@link DynamicRange#SDR}.
     *
     * @throws IllegalStateException if a {@link SessionConfig} has been set to the
     * CameraController.
     * @see Preview.Builder#setDynamicRange(DynamicRange)
     *
     * TODO: make this public in the next release.
     */
    @MainThread
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public void setPreviewDynamicRange(@NonNull DynamicRange dynamicRange) {
        checkMainThread();
        throwExceptionIfSessionConfigExists("setPreviewDynamicRange");
        mPreviewDynamicRange = dynamicRange;
        recreatePreview(/* shouldUnbind= */ true);
        startCameraAndTrackStates();
    }

    /**
     * Gets the {@link DynamicRange} for preview.
     *
     * TODO: make this public in the next release.
     */
    @MainThread
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public @NonNull DynamicRange getPreviewDynamicRange() {
        checkMainThread();
        return mSessionConfig == null ? mPreviewDynamicRange : mPreview.getDynamicRange();
    }

    /**
     * Recreates {@link Preview} with the latest parameters.
     */
    @MainThread
    private void recreatePreview(boolean shouldUnbind) {
        if (shouldUnbind) {
            unbindSessionConfig();
        }

        mPreview = createPreview();
        if (mSurfaceProvider != null) {
            mPreview.setSurfaceProvider(mSurfaceProvider);
        }
    }

    private Preview createPreview() {
        Preview.Builder builder = new Preview.Builder();
        configureResolution(builder, mPreviewResolutionSelector, mPreviewTargetSize);
        builder.setDynamicRange(mPreviewDynamicRange);
        return builder.build();
    }

    // ----------------------
    // ImageCapture UseCase.
    // ----------------------

    /**
     * Checks if {@link ImageCapture} is enabled.
     *
     * <p>{@link ImageCapture} is enabled by default. It has to be enabled before
     * {@link #takePicture} can be called.
     *
     * @see ImageCapture
     */
    @MainThread
    public boolean isImageCaptureEnabled() {
        checkMainThread();
        return isUseCaseEnabled(IMAGE_CAPTURE);
    }

    /**
     * Gets the flash mode for {@link ImageCapture}.
     *
     * @return the flashMode. Value is {@link ImageCapture#FLASH_MODE_AUTO},
     * {@link ImageCapture#FLASH_MODE_ON}, or {@link ImageCapture#FLASH_MODE_OFF}.
     * @see ImageCapture
     */
    @MainThread
    @ImageCapture.FlashMode
    public int getImageCaptureFlashMode() {
        checkMainThread();
        return mImageCapture.getFlashMode();
    }

    /**
     * Sets the flash mode for {@link ImageCapture}.
     *
     * <p>If not set, the flash mode will default to {@link ImageCapture#FLASH_MODE_OFF}.
     *
     * <p>If {@link ImageCapture#FLASH_MODE_SCREEN} is set, a valid {@link android.view.Window}
     * instance must be set to a {@link PreviewView} or {@link ScreenFlashView} which this
     * controller is set to. Trying to use {@link ImageCapture#FLASH_MODE_SCREEN} with a non-front
     * camera or without setting a non-null window will throw an exception. While switching the
     * camera, it is the application's responsibility to change flash mode to the desired one if
     * it leads to a no-op case (e.g. switching to rear camera while {@code FLASH_MODE_SCREEN} is
     * still set). Otherwise, {@code FLASH_MODE_OFF} will be set.
     *
     * @param flashMode the flash mode for {@link ImageCapture}.
     * @throws IllegalArgumentException If flash mode is invalid or
     * {@link ImageCapture#FLASH_MODE_SCREEN} is used without a front camera or a non-null window.
     * @see PreviewView#setScreenFlashWindow(Window)
     * @see ScreenFlashView#setScreenFlashWindow(Window)
     */
    @MainThread
    public void setImageCaptureFlashMode(@ImageCapture.FlashMode int flashMode) {
        checkMainThread();

        if (mSessionConfig != null && !isImageCaptureEnabled()) {
            throw new IllegalStateException(
                    "A SessionConfig is set and it doesn't contain an ImageCapture.");
        }

        if (flashMode == ImageCapture.FLASH_MODE_SCREEN) {
            Integer lensFacing = mCameraSelector.getLensFacing();
            if (lensFacing != null && lensFacing != CameraSelector.LENS_FACING_FRONT) {
                throw new IllegalArgumentException(
                        "Not a front camera despite setting FLASH_MODE_SCREEN");
            }

            updateScreenFlashToImageCapture();
        }

        mImageCapture.setFlashMode(flashMode);
    }

    /**
     * Internal API used by {@link PreviewView} and {@link ScreenFlashView} to provide a
     * {@link ScreenFlash}.
     */
    @RestrictTo(RestrictTo.Scope.LIBRARY)
    public void setScreenFlashUiInfo(@NonNull ScreenFlashUiInfo screenFlashUiInfo) {
        ScreenFlashUiInfo previousInfo = getScreenFlashUiInfoByPriority();
        mScreenFlashUiInfoMap.put(screenFlashUiInfo.getProviderType(), screenFlashUiInfo);
        ScreenFlashUiInfo prioritizedInfo = getScreenFlashUiInfoByPriority();
        if (prioritizedInfo != null && !prioritizedInfo.equals(previousInfo)) {
            updateScreenFlashToImageCapture();
        }
    }

    /**
     * Internal API used by {@link PreviewView} and {@link ScreenFlashView} to update screen
     * flash mode to ImageCapture in case it's pending.
     */
    @RestrictTo(RestrictTo.Scope.LIBRARY)
    public void updateScreenFlashToImageCapture() {
        ScreenFlashUiInfo screenFlashUiInfo = getScreenFlashUiInfoByPriority();

        if (screenFlashUiInfo == null) {
            // PreviewView/ScreenFlashView may have not been attached yet, so setting a NO-OP
            // ScreenFlash until one of the views is attached
            Logger.d(TAG, "No ScreenFlash instance set yet, need to wait for "
                    + "controller to be set to either ScreenFlashView or PreviewView");
            mImageCapture.setScreenFlash(NO_OP_SCREEN_FLASH);
            return;
        }

        mImageCapture.setScreenFlash(screenFlashUiInfo.getScreenFlash());
        Logger.d(TAG, "Set ScreenFlash instance to ImageCapture, provided by "
                + screenFlashUiInfo.getProviderType().name());
    }

    /**
     * Returns a {@link ScreenFlashUiInfo} by prioritizing {@link ScreenFlashView} over
     * {@link PreviewView}.
     *
     * <p>{@link PreviewView} always has a {@link ScreenFlashView} internally and does not know
     * if user is using another {@link ScreenFlashView} themselves. This API prioritizes user's
     * {@link ScreenFlashView} over the internal one in {@link PreviewView} and provides the
     * {@link ScreenFlashUiInfo} accordingly.
     */
    @RestrictTo(RestrictTo.Scope.LIBRARY)
    public @Nullable ScreenFlashUiInfo getScreenFlashUiInfoByPriority() {
        if (mScreenFlashUiInfoMap.get(SCREEN_FLASH_VIEW) != null) {
            return mScreenFlashUiInfoMap.get(SCREEN_FLASH_VIEW);
        }
        if (mScreenFlashUiInfoMap.get(PREVIEW_VIEW) != null) {
            return mScreenFlashUiInfoMap.get(PREVIEW_VIEW);
        }
        return null;
    }

    /**
     * Captures a new still image and saves to a file along with application specified metadata.
     *
     * <p>The callback will be called only once for every invocation of this method.
     *
     * <p>By default, the saved image is mirrored to match the output of the preview if front
     * camera is used. To override this behavior, the app needs to explicitly set the flag to
     * {@code false} using {@link ImageCapture.Metadata#setReversedHorizontal} and
     * {@link ImageCapture.OutputFileOptions.Builder#setMetadata}.
     *
     * <p>The saved image is cropped to match the aspect ratio of the {@link PreviewView}. To
     * take a picture with the maximum available resolution, make sure that the
     * {@link PreviewView}'s aspect ratio matches the max JPEG resolution supported by the camera.
     *
     * @param outputFileOptions  Options to store the newly captured image.
     * @param executor The executor in which the callback methods will be run.
     * @param imageSavedCallback Callback to be called for the newly captured image.
     * @throws IllegalStateException If {@link ImageCapture#FLASH_MODE_SCREEN} is set to the
     * {@link CameraController}, but a non-null {@link Window} instance has not been set with
     * {@link PreviewView#setScreenFlashWindow}.
     * @see ImageCapture#takePicture(
     * ImageCapture.OutputFileOptions, Executor, ImageCapture.OnImageSavedCallback)
     */
    @MainThread
    public void takePicture(
            ImageCapture.@NonNull OutputFileOptions outputFileOptions,
            @NonNull Executor executor,
            ImageCapture.@NonNull OnImageSavedCallback imageSavedCallback) {
        checkMainThread();
        Preconditions.checkState(isCameraInitialized(), CAMERA_NOT_INITIALIZED);
        Preconditions.checkState(isImageCaptureEnabled(), IMAGE_CAPTURE_DISABLED);

        throwExceptionForInvalidScreenFlashCapture();

        updateMirroringFlagInOutputFileOptions(outputFileOptions);
        mImageCapture.takePicture(outputFileOptions, executor, imageSavedCallback);
    }

    /**
     * Updates {@link ImageCapture.OutputFileOptions} based on config.
     *
     * <p>Mirror the output image if front camera is used and if the flag is not set explicitly by
     * the app.
     */
    @VisibleForTesting
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    void updateMirroringFlagInOutputFileOptions(
            ImageCapture.@NonNull OutputFileOptions outputFileOptions) {
        if (mCameraSelector.getLensFacing() != null
                && !outputFileOptions.getMetadata().isReversedHorizontalSet()) {
            outputFileOptions.getMetadata().setReversedHorizontal(
                    mCameraSelector.getLensFacing() == CameraSelector.LENS_FACING_FRONT);
        }
    }

    /**
     * Captures a new still image for in memory access.
     *
     * <p>The listener is responsible for calling {@link ImageProxy#close()} on the returned image.
     *
     * @param executor The executor in which the callback methods will be run.
     * @param callback Callback to be invoked for the newly captured image
     * @throws IllegalStateException If {@link ImageCapture#FLASH_MODE_SCREEN} is set to the
     * {@link CameraController}, but a non-null {@link Window} instance has not been set with
     * {@link PreviewView#setScreenFlashWindow}.
     * @see ImageCapture#takePicture(Executor, ImageCapture.OnImageCapturedCallback)
     */
    @MainThread
    public void takePicture(
            @NonNull Executor executor,
            ImageCapture.@NonNull OnImageCapturedCallback callback) {
        checkMainThread();
        Preconditions.checkState(isCameraInitialized(), CAMERA_NOT_INITIALIZED);
        Preconditions.checkState(isImageCaptureEnabled(), IMAGE_CAPTURE_DISABLED);

        throwExceptionForInvalidScreenFlashCapture();

        mImageCapture.takePicture(executor, callback);
    }

    private void throwExceptionForInvalidScreenFlashCapture() {
        if (getImageCaptureFlashMode() == ImageCapture.FLASH_MODE_SCREEN && (
                getScreenFlashUiInfoByPriority() == null
                        || getScreenFlashUiInfoByPriority().getScreenFlash() == null)) {
            // ScreenFlash instance won't be found at this point only if a non-null window was not
            // set to PreviewView.
            throw new IllegalStateException(
                    "No window set in PreviewView despite setting FLASH_MODE_SCREEN");
        }
    }

    /**
     * Sets the image capture mode.
     *
     * <p>Valid capture modes are {@link ImageCapture.CaptureMode#CAPTURE_MODE_MINIMIZE_LATENCY},
     * which prioritizes latency over image quality, or
     * {@link ImageCapture.CaptureMode#CAPTURE_MODE_MAXIMIZE_QUALITY},
     * which prioritizes image quality over latency.
     *
     * <p>Changing the value will reconfigure the camera which will cause additional latency. To
     * avoid this, set the value before controller is bound to lifecycle.
     *
     * @throws IllegalStateException if a {@link SessionConfig} has been set to the
     * CameraController.
     * @param captureMode The requested image capture mode.
     */
    @MainThread
    public void setImageCaptureMode(@ImageCapture.CaptureMode int captureMode) {
        checkMainThread();
        throwExceptionIfSessionConfigExists("setImageCaptureMode");
        if (mImageCapture.getCaptureMode() == captureMode) {
            return;
        }
        recreateImageCapture(captureMode, /* shouldUnbind= */ true);
        startCameraAndTrackStates();
    }

    /**
     * Returns the image capture mode.
     *
     * @see ImageCapture#getCaptureMode()
     */
    @MainThread
    public int getImageCaptureMode() {
        checkMainThread();
        return mImageCapture.getCaptureMode();
    }

    /**
     * Sets the intended image size for {@link ImageCapture}.
     *
     * <p>The value is used as a hint when determining the resolution and aspect ratio of the
     * captured image. The actual output may differ from the requested value due to device
     * constraints.
     *
     * <p>When set to {@code null}, the output will be based on the default config of
     * {@link ImageCapture}.
     *
     * <p>Changing the value will reconfigure the camera which will cause additional latency. To
     * avoid this, set the value before controller is bound to lifecycle.
     *
     * @param targetSize The intended image size for {@link ImageCapture}.
     * @throws IllegalStateException if a {@link SessionConfig} has been set to the
     * CameraController.
     * @deprecated Use {@link #setImageCaptureResolutionSelector(ResolutionSelector)} instead.
     */
    @MainThread
    @Deprecated
    public void setImageCaptureTargetSize(@Nullable OutputSize targetSize) {
        checkMainThread();
        throwExceptionIfSessionConfigExists("setImageCaptureTargetSize");
        if (isOutputSizeEqual(mImageCaptureTargetSize, targetSize)) {
            return;
        }
        mImageCaptureTargetSize = targetSize;
        recreateImageCapture(getImageCaptureMode(), /* shouldUnbind= */ true);
        startCameraAndTrackStates();
    }

    /**
     * Returns the intended output size for {@link ImageCapture} set by
     * {@link #setImageCaptureTargetSize(OutputSize)}, or {@code null} if not set.
     *
     * @deprecated Use {@link #getImageCaptureResolutionSelector()} instead.
     */
    @Deprecated
    @MainThread
    public @Nullable OutputSize getImageCaptureTargetSize() {
        checkMainThread();
        return mSessionConfig == null ? mImageCaptureTargetSize : null;
    }

    /**
     * Sets the {@link ResolutionSelector} for {@link ImageCapture}.
     *
     * <p>CameraX uses this value as a hint to select the resolution for captured images. The actual
     * output may differ from the requested value due to device constraints. When set to
     * {@code null}, CameraX will use the default config of {@link ImageCapture}. The default
     * resolution strategy for {@link ImageCapture} is
     * {@link ResolutionStrategy#HIGHEST_AVAILABLE_STRATEGY}, which will select the largest
     * available resolution to use.
     *
     * <p>Changing the value will reconfigure the camera which will cause additional latency. To
     * avoid this, set the value before controller is bound to lifecycle.
     *
     * @throws IllegalStateException if a {@link SessionConfig} has been set to the
     * CameraController.
     * @see ImageCapture.Builder#setResolutionSelector(ResolutionSelector)
     */
    @MainThread
    public void setImageCaptureResolutionSelector(@Nullable ResolutionSelector resolutionSelector) {
        checkMainThread();
        throwExceptionIfSessionConfigExists("setImageCaptureResolutionSelector");
        if (mImageCaptureResolutionSelector == resolutionSelector) {
            return;
        }
        mImageCaptureResolutionSelector = resolutionSelector;
        recreateImageCapture(getImageCaptureMode(), /* shouldUnbind= */ true);
        startCameraAndTrackStates();
    }

    /**
     * Returns the {@link ResolutionSelector} for {@link ImageCapture}.
     *
     * <p>This method returns the value set by
     * {@link #setImageCaptureResolutionSelector(ResolutionSelector)}. It returns {@code null} if
     * the value has not been set.
     */
    @MainThread
    public @Nullable ResolutionSelector getImageCaptureResolutionSelector() {
        checkMainThread();
        if (mSessionConfig != null) {
            return mImageCapture.getResolutionSelector();
        } else {
            return mImageCaptureResolutionSelector;
        }
    }

    /**
     * Sets the default executor that will be used for {@link ImageCapture} IO tasks.
     *
     * <p>This executor will be used for any IO tasks specifically for {@link ImageCapture},
     * such as {@link #takePicture(ImageCapture.OutputFileOptions, Executor,
     * ImageCapture.OnImageSavedCallback)}. If no executor is set, then a default Executor
     * specifically for IO will be used instead.
     *
     * <p>Changing the value will reconfigure the camera which will cause additional latency.
     * To avoid this, set the value before controller is bound to lifecycle.
     *
     * @throws IllegalStateException if a {@link SessionConfig} has been set to the
     * CameraController.
     * @param executor The executor which will be used for IO tasks.
     */
    @MainThread
    public void setImageCaptureIoExecutor(@Nullable Executor executor) {
        checkMainThread();
        throwExceptionIfSessionConfigExists("setImageCaptureIoExecutor");
        if (mImageCaptureIoExecutor == executor) {
            return;
        }
        mImageCaptureIoExecutor = executor;
        recreateImageCapture(getImageCaptureMode(), /* shouldUnbind= */ true);
        startCameraAndTrackStates();
    }

    /**
     * Gets the default executor for {@link ImageCapture} IO tasks.
     */
    @MainThread
    public @Nullable Executor getImageCaptureIoExecutor() {
        checkMainThread();
        if (mSessionConfig != null) {
            return ((ImageCaptureConfig) mImageCapture.getCurrentConfig()).getIoExecutor(null);
        }
        return mImageCaptureIoExecutor;
    }

    /**
     * Recreates {@link ImageCapture} with the latest parameters.
     */
    @MainThread
    private void recreateImageCapture(Integer imageCaptureMode, boolean shouldUnbind) {
        if (shouldUnbind) {
            unbindSessionConfig();
        }

        int flashMode = mImageCapture.getFlashMode();
        mImageCapture = createImageCapture(imageCaptureMode);
        setImageCaptureFlashMode(flashMode);
    }

    @SuppressLint("WrongConstant")
    private ImageCapture createImageCapture(Integer imageCaptureMode) {
        ImageCapture.Builder builder = new ImageCapture.Builder();
        if (imageCaptureMode != null) {
            builder.setCaptureMode(imageCaptureMode);
        }
        configureResolution(builder, mImageCaptureResolutionSelector, mImageCaptureTargetSize);
        if (mImageCaptureIoExecutor != null) {
            builder.setIoExecutor(mImageCaptureIoExecutor);
        }

        return builder.build();
    }

    // -----------------
    // Image analysis
    // -----------------

    /**
     * Checks if {@link ImageAnalysis} is enabled.
     *
     * @see ImageAnalysis
     */
    @MainThread
    public boolean isImageAnalysisEnabled() {
        checkMainThread();
        return isUseCaseEnabled(IMAGE_ANALYSIS);
    }

    /**
     * Sets an analyzer to receive and analyze images.
     *
     * <p>Applications can process or copy the image by implementing the
     * {@link ImageAnalysis.Analyzer}. The image needs to be closed by calling
     * {@link ImageProxy#close()} when the analyzing is done.
     *
     * <p>Setting an analyzer function replaces any previous analyzer. Only one analyzer can be
     * set at any time.
     *
     * <p>If the {@link ImageAnalysis.Analyzer#getTargetCoordinateSystem()} returns
     * {@link ImageAnalysis#COORDINATE_SYSTEM_VIEW_REFERENCED}, the analyzer will receive a
     * transformation via {@link ImageAnalysis.Analyzer#updateTransform} that converts
     * coordinates from the {@link ImageAnalysis}'s coordinate system to the {@link PreviewView}'s
     * coordinate system.
     *
     * <p>If the {@link ImageAnalysis.Analyzer#getDefaultTargetResolution()} returns a non-null
     * value, calling this method will reconfigure the camera which might cause additional
     * latency. To avoid this, set the value before controller is bound to the lifecycle.
     *
     * @param executor The executor in which the
     * {@link ImageAnalysis.Analyzer#analyze(ImageProxy)} will be run.
     * @param analyzer of the images.
     * @throws IllegalStateException if a {@link SessionConfig} has been set to the
     * CameraController.
     * @see ImageAnalysis#setAnalyzer(Executor, ImageAnalysis.Analyzer)
     */
    @MainThread
    public void setImageAnalysisAnalyzer(@NonNull Executor executor,
            ImageAnalysis.@NonNull Analyzer analyzer) {
        checkMainThread();
        throwExceptionIfSessionConfigExists("setImageAnalysisAnalyzer");
        if (mAnalysisAnalyzer == analyzer && mAnalysisExecutor == executor) {
            return;
        }
        ImageAnalysis.Analyzer oldAnalyzer = mAnalysisAnalyzer;
        mAnalysisExecutor = executor;
        mAnalysisAnalyzer = analyzer;
        mImageAnalysis.setAnalyzer(executor, analyzer);
        restartCameraIfAnalyzerResolutionChanged(oldAnalyzer, analyzer);
    }

    /**
     * Removes a previously set analyzer.
     *
     * <p>This will stop data from streaming to the {@link ImageAnalysis}.
     *
     * <p>If the current {@link ImageAnalysis.Analyzer#getDefaultTargetResolution()} returns
     * non-null value, calling this method will reconfigure the camera which might cause additional
     * latency. To avoid this, call this method when the lifecycle is not active.
     *
     * @throws IllegalStateException if a {@link SessionConfig} has been set to the
     * CameraController.
     * @see ImageAnalysis#clearAnalyzer().
     */
    @MainThread
    public void clearImageAnalysisAnalyzer() {
        checkMainThread();
        throwExceptionIfSessionConfigExists("clearImageAnalysisAnalyzer");
        ImageAnalysis.Analyzer oldAnalyzer = mAnalysisAnalyzer;
        mAnalysisExecutor = null;
        mAnalysisAnalyzer = null;
        mImageAnalysis.clearAnalyzer();
        restartCameraIfAnalyzerResolutionChanged(oldAnalyzer, null);
    }

    private void restartCameraIfAnalyzerResolutionChanged(
            ImageAnalysis.@Nullable Analyzer oldAnalyzer,
            ImageAnalysis.@Nullable Analyzer newAnalyzer) {
        Size oldResolution = oldAnalyzer == null ? null :
                oldAnalyzer.getDefaultTargetResolution();
        Size newResolution = newAnalyzer == null ? null :
                newAnalyzer.getDefaultTargetResolution();
        if (!Objects.equals(oldResolution, newResolution)) {
            // Rebind ImageAnalysis to reconfigure target resolution.
            recreateImageAnalysis(mImageAnalysis.getBackpressureStrategy(),
                    mImageAnalysis.getImageQueueDepth(), mImageAnalysis.getOutputImageFormat(),
                    /* shouldUnbind= */ true);
            startCameraAndTrackStates();
        }
    }

    /**
     * Returns the mode with which images are acquired.
     *
     * <p>If not set, it defaults to {@link ImageAnalysis#STRATEGY_KEEP_ONLY_LATEST}.
     *
     * @return The backpressure strategy applied to the image producer.
     * @see ImageAnalysis.Builder#getBackpressureStrategy()
     */
    @MainThread
    @ImageAnalysis.BackpressureStrategy
    public int getImageAnalysisBackpressureStrategy() {
        checkMainThread();
        return mImageAnalysis.getBackpressureStrategy();
    }

    /**
     * Sets the backpressure strategy to apply to the image producer to deal with scenarios
     * where images may be produced faster than they can be analyzed.
     *
     * <p>The available values are {@link ImageAnalysis#STRATEGY_BLOCK_PRODUCER} and
     * {@link ImageAnalysis#STRATEGY_KEEP_ONLY_LATEST}. If not set, the backpressure strategy
     * will default to {@link ImageAnalysis#STRATEGY_KEEP_ONLY_LATEST}.
     *
     * <p>Changing the value will reconfigure the camera which will cause additional latency. To
     * avoid this, set the value before controller is bound to lifecycle.
     *
     * @param strategy The strategy to use.
     * @throws IllegalStateException if a {@link SessionConfig} has been set to the
     * CameraController.
     * @see ImageAnalysis.Builder#setBackpressureStrategy(int)
     */
    @MainThread
    public void setImageAnalysisBackpressureStrategy(
            @ImageAnalysis.BackpressureStrategy int strategy) {
        checkMainThread();
        throwExceptionIfSessionConfigExists("setImageAnalysisBackpressureStrategy");
        if (mImageAnalysis.getBackpressureStrategy() == strategy) {
            return;
        }

        recreateImageAnalysis(strategy, mImageAnalysis.getImageQueueDepth(),
                mImageAnalysis.getOutputImageFormat(), /* shouldUnbind= */ true);
        startCameraAndTrackStates();
    }

    /**
     * Sets the image queue depth of {@link ImageAnalysis}.
     *
     * <p>This sets the number of images available in parallel to {@link ImageAnalysis.Analyzer}.
     * The value is only used if the backpressure strategy is
     * {@link ImageAnalysis.BackpressureStrategy#STRATEGY_BLOCK_PRODUCER}.
     *
     * <p>Changing the value will reconfigure the camera which will cause additional latency. To
     * avoid this, set the value before controller is bound to lifecycle.
     *
     * @param depth The total number of images available.
     * @throws IllegalStateException if a {@link SessionConfig} has been set to the
     * CameraController.
     * @see ImageAnalysis.Builder#setImageQueueDepth(int)
     */
    @MainThread
    public void setImageAnalysisImageQueueDepth(int depth) {
        checkMainThread();
        throwExceptionIfSessionConfigExists("setImageAnalysisImageQueueDepth");
        if (mImageAnalysis.getImageQueueDepth() == depth) {
            return;
        }
        recreateImageAnalysis(mImageAnalysis.getBackpressureStrategy(), depth,
                mImageAnalysis.getOutputImageFormat(), /* shouldUnbind= */ true);
        startCameraAndTrackStates();
    }

    /**
     * Gets the image queue depth of {@link ImageAnalysis}.
     *
     * @see ImageAnalysis#getImageQueueDepth()
     */
    @MainThread
    public int getImageAnalysisImageQueueDepth() {
        checkMainThread();
        return mImageAnalysis.getImageQueueDepth();
    }

    /**
     * Sets the intended output size for {@link ImageAnalysis}.
     *
     * <p>The value is used as a hint when determining the resolution and aspect ratio of
     * the output buffer. The actual output may differ from the requested value due to device
     * constraints.
     *
     * <p>When set to {@code null}, the output will be based on the default config of
     * {@link ImageAnalysis}.
     *
     * <p>Changing the value will reconfigure the camera which will cause additional latency.
     * To avoid this, set the value before controller is bound to lifecycle.
     *
     * @param targetSize The intended output size for {@link ImageAnalysis}.
     * @see ImageAnalysis.Builder#setTargetAspectRatio(int)
     * @see ImageAnalysis.Builder#setTargetResolution(Size)
     * @throws IllegalStateException if a {@link SessionConfig} has been set to the
     * CameraController.
     * @deprecated Use {@link #setImageAnalysisResolutionSelector(ResolutionSelector)} instead.
     */
    @MainThread
    @Deprecated
    public void setImageAnalysisTargetSize(@Nullable OutputSize targetSize) {
        checkMainThread();
        throwExceptionIfSessionConfigExists("setImageAnalysisTargetSize");
        if (isOutputSizeEqual(mImageAnalysisTargetSize, targetSize)) {
            return;
        }
        mImageAnalysisTargetSize = targetSize;
        recreateImageAnalysis(
                mImageAnalysis.getBackpressureStrategy(),
                mImageAnalysis.getImageQueueDepth(),
                mImageAnalysis.getOutputImageFormat(),
                /* shouldUnbind= */ true);
        startCameraAndTrackStates();
    }

    /**
     * Returns the intended output size for {@link ImageAnalysis} set by
     * {@link #setImageAnalysisTargetSize(OutputSize)}, or {@code null} if not set.
     *
     * @deprecated Use {@link #getImageAnalysisResolutionSelector()} instead.
     */
    @MainThread
    @Deprecated
    public @Nullable OutputSize getImageAnalysisTargetSize() {
        checkMainThread();
        return mSessionConfig == null ? mImageAnalysisTargetSize : null;
    }

    /**
     * Sets the {@link ResolutionSelector} for {@link ImageAnalysis}.
     *
     * <p>CameraX uses this value as a hint to select the resolution for images. The actual output
     * may differ from the requested value due to device constraints. When set to {@code null},
     * CameraX will use the default config of {@link ImageAnalysis}. {@link ImageAnalysis} has a
     * default {@link ResolutionStrategy} with bound size as 640x480 and fallback rule of
     * {@link ResolutionStrategy#FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER}.
     *
     * <p>Changing the value will reconfigure the camera which will cause additional latency. To
     * avoid this, set the value before controller is bound to lifecycle.
     *
     * @throws IllegalStateException if a {@link SessionConfig} has been set to the
     * CameraController.
     * @see ImageAnalysis.Builder#setResolutionSelector(ResolutionSelector)
     */
    @MainThread
    public void setImageAnalysisResolutionSelector(
            @Nullable ResolutionSelector resolutionSelector) {
        checkMainThread();
        throwExceptionIfSessionConfigExists("setImageAnalysisResolutionSelector");
        if (mImageAnalysisResolutionSelector == resolutionSelector) {
            return;
        }
        mImageAnalysisResolutionSelector = resolutionSelector;
        recreateImageAnalysis(
                mImageAnalysis.getBackpressureStrategy(),
                mImageAnalysis.getImageQueueDepth(),
                mImageAnalysis.getOutputImageFormat(),
                /* shouldUnbind= */ true);
        startCameraAndTrackStates();
    }

    /**
     * Returns the {@link ResolutionSelector} for {@link ImageAnalysis}.
     *
     * <p>This method returns the value set by
     * {@link #setImageAnalysisResolutionSelector(ResolutionSelector)}. It returns {@code null} if
     * the value has not been set.
     */
    @MainThread
    public @Nullable ResolutionSelector getImageAnalysisResolutionSelector() {
        checkMainThread();
        if (mSessionConfig != null) {
            return mImageAnalysis.getResolutionSelector();
        } else {
            return mImageAnalysisResolutionSelector;
        }
    }

    /**
     * Sets the executor that will be used for {@link ImageAnalysis} background tasks.
     *
     * <p>If not set, the background executor will default to an automatically generated
     * {@link Executor}.
     *
     * <p>Changing the value will reconfigure the camera, which will cause additional latency. To
     * avoid this, set the value before controller is bound to lifecycle.
     *
     * @param executor The executor for {@link ImageAnalysis} background tasks.
     * @throws IllegalStateException if a {@link SessionConfig} has been set to the
     * CameraController.
     * @see ImageAnalysis.Builder#setBackgroundExecutor(Executor)
     */
    @MainThread
    public void setImageAnalysisBackgroundExecutor(@Nullable Executor executor) {
        checkMainThread();
        throwExceptionIfSessionConfigExists("setImageAnalysisBackgroundExecutor");
        if (mAnalysisBackgroundExecutor == executor) {
            return;
        }
        mAnalysisBackgroundExecutor = executor;
        recreateImageAnalysis(mImageAnalysis.getBackpressureStrategy(),
                mImageAnalysis.getImageQueueDepth(),
                mImageAnalysis.getOutputImageFormat(), /* shouldUnbind= */ true);
        startCameraAndTrackStates();
    }

    /**
     * Gets the default executor for {@link ImageAnalysis} background tasks.
     *
     * @see ImageAnalysis.Builder#setBackgroundExecutor(Executor)
     */
    @OptIn(markerClass = ExperimentalUseCaseApi.class)
    @MainThread
    public @Nullable Executor getImageAnalysisBackgroundExecutor() {
        checkMainThread();
        if (mSessionConfig != null) {
            return mImageAnalysis.getBackgroundExecutor();
        } else {
            return mAnalysisBackgroundExecutor;
        }
    }

    /**
     * Sets the output image format for {@link ImageAnalysis}.
     *
     * <p>The supported output image format
     * are {@link ImageAnalysis.OutputImageFormat#OUTPUT_IMAGE_FORMAT_YUV_420_888} and
     * {@link ImageAnalysis.OutputImageFormat#OUTPUT_IMAGE_FORMAT_RGBA_8888}.
     *
     * <p>If not set, {@link ImageAnalysis.OutputImageFormat#OUTPUT_IMAGE_FORMAT_YUV_420_888}
     * will be used.
     *
     * <p>Requesting {@link ImageAnalysis.OutputImageFormat#OUTPUT_IMAGE_FORMAT_RGBA_8888} or
     * {@link ImageAnalysis.OutputImageFormat#OUTPUT_IMAGE_FORMAT_NV21} causes extra overhead
     * because format conversion takes time.
     *
     * <p>Changing the value will reconfigure the camera, which may cause additional latency. To
     * avoid this, set the value before controller is bound to lifecycle. If the value is changed
     * when the camera is active, check the {@link ImageProxy#getFormat()} value to determine
     * when the new format takes effect.
     *
     * @throws IllegalStateException if a {@link SessionConfig} has been set to the
     * CameraController.
     * @see ImageAnalysis.Builder#setOutputImageFormat(int)
     * @see ImageAnalysis.Builder#getOutputImageFormat()
     * @see ImageAnalysis#getOutputImageFormat()
     */
    @MainThread
    public void setImageAnalysisOutputImageFormat(
            @ImageAnalysis.OutputImageFormat int imageAnalysisOutputImageFormat) {
        checkMainThread();
        throwExceptionIfSessionConfigExists("setImageAnalysisOutputImageFormat");
        if (imageAnalysisOutputImageFormat == mImageAnalysis.getOutputImageFormat()) {
            // No-op if the value is not changed.
            return;
        }
        recreateImageAnalysis(mImageAnalysis.getBackpressureStrategy(),
                mImageAnalysis.getImageQueueDepth(),
                imageAnalysisOutputImageFormat, /* shouldUnbind= */ true);
    }

    /**
     * Gets the output image format for {@link ImageAnalysis}.
     *
     * <p>The returned image format can be either
     * {@link ImageAnalysis#OUTPUT_IMAGE_FORMAT_YUV_420_888},
     * {@link ImageAnalysis#OUTPUT_IMAGE_FORMAT_RGBA_8888} or
     * {@link ImageAnalysis#OUTPUT_IMAGE_FORMAT_NV21}.
     *
     * @see ImageAnalysis.Builder#setOutputImageFormat(int)
     * @see ImageAnalysis.Builder#getOutputImageFormat()
     * @see ImageAnalysis#getOutputImageFormat()
     */
    @MainThread
    @ImageAnalysis.OutputImageFormat
    public int getImageAnalysisOutputImageFormat() {
        checkMainThread();
        return mImageAnalysis.getOutputImageFormat();
    }

    /**
     * Recreates {@link ImageAnalysis} with the latest parameters.
     */
    @MainThread
    private void recreateImageAnalysis(Integer strategy, Integer imageQueueDepth,
            Integer outputFormat, boolean shouldUnbind) {
        checkMainThread();

        if (shouldUnbind) {
            unbindSessionConfig();
        }

        mImageAnalysis = createImageAnalysis(strategy, imageQueueDepth, outputFormat);
        if (mAnalysisExecutor != null && mAnalysisAnalyzer != null) {
            mImageAnalysis.setAnalyzer(mAnalysisExecutor, mAnalysisAnalyzer);
        }
    }

    @SuppressLint("WrongConstant")
    private ImageAnalysis createImageAnalysis(Integer strategy, Integer imageQueueDepth,
            Integer outputFormat) {
        ImageAnalysis.Builder builder = new ImageAnalysis.Builder();
        if (strategy != null) {
            builder.setBackpressureStrategy(strategy);
        }
        if (imageQueueDepth != null) {
            builder.setImageQueueDepth(imageQueueDepth);
        }
        if (outputFormat != null) {
            builder.setOutputImageFormat(outputFormat);
        }
        configureResolution(builder, mImageAnalysisResolutionSelector, mImageAnalysisTargetSize);
        if (mAnalysisBackgroundExecutor != null) {
            builder.setBackgroundExecutor(mAnalysisBackgroundExecutor);
        }

        return builder.build();
    }

    @OptIn(markerClass = {TransformExperimental.class})
    @MainThread
    void updatePreviewViewTransform(@Nullable Matrix matrix) {
        checkMainThread();
        if (mAnalysisAnalyzer == null) {
            return;
        }
        if (mAnalysisAnalyzer.getTargetCoordinateSystem()
                == ImageAnalysis.COORDINATE_SYSTEM_VIEW_REFERENCED) {
            mAnalysisAnalyzer.updateTransform(matrix);
        }
    }

    // -----------------
    // Video capture
    // -----------------

    /**
     * Checks if video capture is enabled.
     *
     * <p>Video capture is disabled by default. It has to be enabled before {@link #startRecording}
     * can be called.
     */
    @MainThread
    public boolean isVideoCaptureEnabled() {
        checkMainThread();
        return isUseCaseEnabled(VIDEO_CAPTURE);
    }

    /**
     * Takes a video to a given file.
     *
     * <p>Only a single recording can be active at a time, so if {@link #isRecording()} is
     * {@code true}, this will throw an {@link IllegalStateException}.
     *
     * <p>Upon successfully starting the recording, a {@link VideoRecordEvent.Start} event will
     * be the first event sent to the provided event listener.
     *
     * <p>If errors occur while starting the recording, a {@link VideoRecordEvent.Finalize} event
     * will be the first event sent to the provided listener, and information about the error can
     * be found in that event's {@link VideoRecordEvent.Finalize#getError()} method.
     *
     * <p>Recording with audio requires the {@link android.Manifest.permission#RECORD_AUDIO}
     * permission; without it, starting a recording will fail with a {@link SecurityException}.
     *
     * @param outputOptions The options to store the newly captured video.
     * @param audioConfig The configuration of audio.
     * @param executor The executor that the event listener will be run on.
     * @param listener The event listener to handle video record events.
     * @return a {@link Recording} that provides controls for new active recordings.
     * @throws IllegalStateException if there is an unfinished active recording.
     * @throws SecurityException if the audio config specifies audio should be enabled but the
     * {@link android.Manifest.permission#RECORD_AUDIO} permission is denied.
     */
    @SuppressLint("MissingPermission")
    @MainThread
    public @NonNull Recording startRecording(
            @NonNull FileOutputOptions outputOptions,
            @NonNull AudioConfig audioConfig,
            @NonNull Executor executor,
            @NonNull Consumer<VideoRecordEvent> listener) {
        return startRecordingInternal(outputOptions, audioConfig, executor, listener);
    }

    /**
     * Takes a video to a given file descriptor.
     *
     * <p>Currently, file descriptors as output destinations are not supported on pre-Android O
     * (API 26) devices.
     *
     * <p>Only a single recording can be active at a time, so if {@link #isRecording()} is true,
     * this will throw an {@link IllegalStateException}.
     *
     * <p>Upon successfully starting the recording, a {@link VideoRecordEvent.Start} event will
     * be the first event sent to the provided event listener.
     *
     * <p>If errors occur while starting the recording, a {@link VideoRecordEvent.Finalize} event
     * will be the first event sent to the provided listener, and information about the error can
     * be found in that event's {@link VideoRecordEvent.Finalize#getError()} method.
     *
     * <p>Recording with audio requires the {@link android.Manifest.permission#RECORD_AUDIO}
     * permission; without it, starting a recording will fail with a {@link SecurityException}.
     *
     * @param outputOptions The options to store the newly captured video.
     * @param audioConfig The configuration of audio.
     * @param executor The executor that the event listener will be run on.
     * @param listener The event listener to handle video record events.
     * @return a {@link Recording} that provides controls for new active recordings.
     * @throws IllegalStateException if there is an unfinished active recording.
     * @throws SecurityException if the audio config specifies audio should be enabled but the
     * {@link android.Manifest.permission#RECORD_AUDIO} permission is denied.
     */
    @SuppressLint("MissingPermission")
    @RequiresApi(26)
    @MainThread
    public @NonNull Recording startRecording(
            @NonNull FileDescriptorOutputOptions outputOptions,
            @NonNull AudioConfig audioConfig,
            @NonNull Executor executor,
            @NonNull Consumer<VideoRecordEvent> listener) {
        return startRecordingInternal(outputOptions, audioConfig, executor, listener);
    }

    /**
     * Takes a video to {@link android.provider.MediaStore}.
     *
     * <p>Only a single recording can be active at a time, so if {@link #isRecording()} is
     * {@code true}, this will throw an {@link IllegalStateException}.
     *
     * <p>Upon successfully starting the recording, a {@link VideoRecordEvent.Start} event will
     * be the first event sent to the provided event listener.
     *
     * <p>If errors occur while starting the recording, a {@link VideoRecordEvent.Finalize} event
     * will be the first event sent to the provided listener, and information about the error can
     * be found in that event's {@link VideoRecordEvent.Finalize#getError()} method.
     *
     * <p>Recording with audio requires the {@link android.Manifest.permission#RECORD_AUDIO}
     * permission; without it, starting a recording will fail with a {@link SecurityException}.
     *
     * @param outputOptions The options to store the newly captured video.
     * @param audioConfig The configuration of audio.
     * @param executor The executor that the event listener will be run on.
     * @param listener The event listener to handle video record events.
     * @return a {@link Recording} that provides controls for new active recordings.
     * @throws IllegalStateException if there is an unfinished active recording.
     * @throws SecurityException if the audio config specifies audio should be enabled but the
     * {@link android.Manifest.permission#RECORD_AUDIO} permission is denied.
     */
    @SuppressLint("MissingPermission")
    @MainThread
    public @NonNull Recording startRecording(
            @NonNull MediaStoreOutputOptions outputOptions,
            @NonNull AudioConfig audioConfig,
            @NonNull Executor executor,
            @NonNull Consumer<VideoRecordEvent> listener) {
        return startRecordingInternal(outputOptions, audioConfig, executor, listener);
    }

    @RequiresPermission(Manifest.permission.RECORD_AUDIO)
    @MainThread
    private Recording startRecordingInternal(
            @NonNull OutputOptions outputOptions,
            @NonNull AudioConfig audioConfig,
            @NonNull Executor executor,
            @NonNull Consumer<VideoRecordEvent> listener) {
        checkMainThread();
        Preconditions.checkState(isCameraInitialized(), CAMERA_NOT_INITIALIZED);
        Preconditions.checkState(isVideoCaptureEnabled(), VIDEO_CAPTURE_DISABLED);
        Preconditions.checkState(!isRecording(), VIDEO_RECORDING_UNFINISHED);

        Consumer<VideoRecordEvent> wrappedListener =
                wrapListenerToDeactivateRecordingOnFinalized(listener);
        PendingRecording pendingRecording = prepareRecording(outputOptions);
        boolean isAudioEnabled = audioConfig.getAudioEnabled();
        if (isAudioEnabled) {
            checkAudioPermissionGranted();
            pendingRecording.withAudioEnabled();
        }
        Recording recording = pendingRecording.start(executor, wrappedListener);
        setActiveRecording(recording, wrappedListener);

        return recording;
    }

    private void checkAudioPermissionGranted() {
        int permissionState = PermissionChecker.checkSelfPermission(mAppContext,
                Manifest.permission.RECORD_AUDIO);
        if (permissionState == PermissionChecker.PERMISSION_DENIED) {
            throw new SecurityException("Attempted to start recording with audio, but "
                    + "application does not have RECORD_AUDIO permission granted.");
        }
    }

    /**
     * Generates a {@link PendingRecording} instance for starting a recording.
     *
     * <p>This method handles {@code prepareRecording()} methods for different output formats,
     * and makes {@link #startRecordingInternal(OutputOptions, AudioConfig, Executor, Consumer)}
     * only handle the general flow.
     *
     * <p>This method uses the parent class {@link OutputOptions} as the parameter. On the other
     * hand, the public {@code startRecording()} is overloaded with subclasses. The reason is to
     * enforce compile-time check for API levels.
     */
    @MainThread
    private PendingRecording prepareRecording(@NonNull OutputOptions options) {
        Recorder recorder = mVideoCapture.getOutput();
        if (options instanceof FileOutputOptions) {
            return recorder.prepareRecording(mAppContext, (FileOutputOptions) options);
        } else if (options instanceof FileDescriptorOutputOptions) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
                throw new UnsupportedOperationException(
                        "File descriptors are not supported on pre-Android O (API 26) devices."
                );
            }
            return recorder.prepareRecording(mAppContext, (FileDescriptorOutputOptions) options);
        } else if (options instanceof MediaStoreOutputOptions) {
            return recorder.prepareRecording(mAppContext, (MediaStoreOutputOptions) options);
        } else {
            throw new IllegalArgumentException("Unsupported OutputOptions type.");
        }
    }

    private Consumer<VideoRecordEvent> wrapListenerToDeactivateRecordingOnFinalized(
            final @NonNull Consumer<VideoRecordEvent> listener) {
        final Executor mainExecutor = getMainExecutor(mAppContext);

        return new Consumer<VideoRecordEvent>() {
            @Override
            public void accept(VideoRecordEvent videoRecordEvent) {
                if (videoRecordEvent instanceof VideoRecordEvent.Finalize) {
                    if (!Threads.isMainThread()) {
                        // Post on main thread to ensure thread safety.
                        mainExecutor.execute(() -> deactivateRecordingByListener(this));
                    } else {
                        deactivateRecordingByListener(this);
                    }
                }
                listener.accept(videoRecordEvent);
            }
        };
    }

    @MainThread
    void deactivateRecordingByListener(@NonNull Consumer<VideoRecordEvent> listener) {
        Recording recording = mRecordingMap.remove(listener);
        if (recording != null) {
            deactivateRecording(recording);
        }
    }

    /**
     * Clears the active video recording reference if the recording to be deactivated matches.
     */
    @MainThread
    private void deactivateRecording(@NonNull Recording recording) {
        if (mActiveRecording == recording) {
            mActiveRecording = null;
        }
    }

    @MainThread
    private void setActiveRecording(
            @NonNull Recording recording,
            @NonNull Consumer<VideoRecordEvent> listener) {
        mRecordingMap.put(listener, recording);
        mActiveRecording = recording;
    }

    /**
     * Stops an in-progress video recording.
     *
     * <p>Once the current recording has been stopped, the next recording can be started.
     *
     * <p>If the recording completes successfully, a {@link VideoRecordEvent.Finalize} event with
     * {@link VideoRecordEvent.Finalize#ERROR_NONE} will be sent to the provided listener.
     */
    @MainThread
    private void stopRecording() {
        checkMainThread();

        if (mActiveRecording != null) {
            mActiveRecording.stop();
            deactivateRecording(mActiveRecording);
        }
    }

    /**
     * Returns whether there is an in-progress video recording.
     */
    @MainThread
    public boolean isRecording() {
        checkMainThread();
        return mActiveRecording != null && !mActiveRecording.isClosed();
    }

    /**
     * Sets the {@link QualitySelector} for {@link #VIDEO_CAPTURE}.
     *
     * <p>The provided quality selector is used to select the resolution of the recording
     * depending on the resolutions supported by the camera and codec capabilities.
     *
     * <p>If no quality selector is provided, the default is
     * {@link Recorder#DEFAULT_QUALITY_SELECTOR}.
     *
     * <p>Changing the value will reconfigure the camera which will cause video capture to stop. To
     * avoid this, set the value before controller is bound to lifecycle.
     *
     * @param qualitySelector The quality selector for {@link #VIDEO_CAPTURE}.
     * @throws IllegalStateException if a {@link SessionConfig} has been set to the
     * CameraController.
     * @see QualitySelector
     */
    @MainThread
    public void setVideoCaptureQualitySelector(@NonNull QualitySelector qualitySelector) {
        checkMainThread();
        throwExceptionIfSessionConfigExists("setVideoCaptureQualitySelector");
        mVideoCaptureQualitySelector = qualitySelector;
        recreateVideoCapture(/* shouldUnbind= */ true);
        startCameraAndTrackStates();
    }

    /**
     * Returns the {@link QualitySelector} for {@link #VIDEO_CAPTURE}.
     *
     * @return the {@link QualitySelector} provided to
     * {@link #setVideoCaptureQualitySelector(QualitySelector)} or the default value of
     * {@link Recorder#DEFAULT_QUALITY_SELECTOR} if no quality selector was provided.
     */
    @MainThread
    public @NonNull QualitySelector getVideoCaptureQualitySelector() {
        checkMainThread();
        if (mSessionConfig != null) {
            return mVideoCapture.getOutput().getQualitySelector();
        } else {
            return mVideoCaptureQualitySelector;
        }
    }

    /**
     * Sets the mirror mode for video capture.
     *
     * <p>Valid values include: {@link MirrorMode#MIRROR_MODE_OFF},
     * {@link MirrorMode#MIRROR_MODE_ON} and {@link MirrorMode#MIRROR_MODE_ON_FRONT_ONLY}.
     * If not set, it defaults to {@link MirrorMode#MIRROR_MODE_OFF}.
     *
     * @throws IllegalStateException if a {@link SessionConfig} has been set to the
     * CameraController.
     * @see VideoCapture.Builder#setMirrorMode(int)
     */
    @MainThread
    public void setVideoCaptureMirrorMode(@MirrorMode.Mirror int mirrorMode) {
        checkMainThread();
        throwExceptionIfSessionConfigExists("setVideoCaptureMirrorMode");
        mVideoCaptureMirrorMode = mirrorMode;
        recreateVideoCapture(/* shouldUnbind= */ true);
        startCameraAndTrackStates();
    }

    /**
     * Gets the mirror mode for video capture.
     */
    @MainThread
    @MirrorMode.Mirror
    public int getVideoCaptureMirrorMode() {
        checkMainThread();
        if (mSessionConfig != null) {
            return mVideoCapture.getMirrorMode();
        } else {
            return mVideoCaptureMirrorMode;
        }
    }

    /**
     * Sets the {@link DynamicRange} for video capture.
     *
     * <p>The dynamic range specifies how the range of colors, highlights and shadows that
     * are captured by the video producer are displayed on a display. Some dynamic ranges will
     * allow the video to make full use of the extended range of brightness of a display when
     * the video is played back.
     *
     * <p>The supported dynamic ranges for video capture can be queried through the
     * {@link androidx.camera.video.VideoCapabilities} returned by
     * {@link Recorder#getVideoCapabilities(CameraInfo)} via
     * {@link androidx.camera.video.VideoCapabilities#getSupportedDynamicRanges()}.
     *
     * <p>It is possible to choose a high dynamic range (HDR) with unspecified encoding by providing
     * {@link DynamicRange#HDR_UNSPECIFIED_10_BIT}.
     *
     * <p>If the dynamic range is not provided, the default value is {@link DynamicRange#SDR}.
     *
     * @throws IllegalStateException if a {@link SessionConfig} has been set to the
     * CameraController.
     * @see VideoCapture.Builder#setDynamicRange(DynamicRange)
     */
    @MainThread
    public void setVideoCaptureDynamicRange(@NonNull DynamicRange dynamicRange) {
        checkMainThread();
        throwExceptionIfSessionConfigExists("setVideoCaptureDynamicRange");
        mVideoCaptureDynamicRange = dynamicRange;
        recreateVideoCapture(/* shouldUnbind= */ true);
        startCameraAndTrackStates();
    }

    /**
     * Gets the {@link DynamicRange} for video capture.
     */
    @MainThread
    public @NonNull DynamicRange getVideoCaptureDynamicRange() {
        checkMainThread();
        if (mSessionConfig != null) {
            return mVideoCapture.getDynamicRange();
        } else {
            return mVideoCaptureDynamicRange;
        }
    }

    /**
     * Sets the target frame rate range in frames per second for video capture.
     *
     * <p>This target will be used as a part of the heuristics for the algorithm that determines
     * the final frame rate range and resolution of all concurrently bound use cases.
     *
     * <p>It is not guaranteed that this target frame rate will be the final range,
     * as other use cases as well as frame rate restrictions of the device may affect the
     * outcome of the algorithm that chooses the actual frame rate.
     *
     * <p>By default, the value is {@link StreamSpec#FRAME_RATE_RANGE_UNSPECIFIED}. For supported
     * frame rates, see {@link CameraInfo#getSupportedFrameRateRanges()}.
     *
     * @throws IllegalStateException if a {@link SessionConfig} has been set to the
     * CameraController.
     * @see VideoCapture.Builder#setTargetFrameRate(Range)
     */
    @MainThread
    public void setVideoCaptureTargetFrameRate(@NonNull Range<Integer> targetFrameRate) {
        checkMainThread();
        throwExceptionIfSessionConfigExists("setVideoCaptureTargetFrameRate");
        mVideoCaptureTargetFrameRate = targetFrameRate;
        recreateVideoCapture(/* shouldUnbind= */ true);
        startCameraAndTrackStates();
    }

    /**
     * Gets the target frame rate in frames per second for video capture.
     */
    @MainThread
    public @NonNull Range<Integer> getVideoCaptureTargetFrameRate() {
        checkMainThread();
        if (mSessionConfig != null) {
            return mVideoCapture.getTargetFrameRate();
        } else {
            return mVideoCaptureTargetFrameRate;
        }
    }

    /** Sets the {@link MuxerFactory} of this CameraController. */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    @MainThread
    public void setVideoCaptureMuxerFactory(@NonNull MuxerFactory muxerFactory) {
        checkMainThread();
        throwExceptionIfSessionConfigExists("setVideoCaptureMuxerFactory");
        if (mVideoCaptureMuxerFactory != muxerFactory) {
            mVideoCaptureMuxerFactory = muxerFactory;
            recreateVideoCapture(/* shouldUnbind= */ true);
            startCameraAndTrackStates();
        }
    }

    /**
     * Recreates VideoCapture with the latest parameters.
     */
    @MainThread
    private void recreateVideoCapture(boolean shouldUnbind) {
        if (shouldUnbind) {
            unbindSessionConfig();
        }

        mVideoCapture = createVideoCapture();
    }

    @SuppressLint("WrongConstant")
    private VideoCapture<Recorder> createVideoCapture() {
        Recorder.Builder videoRecorderBuilder = new Recorder.Builder().setQualitySelector(
                mVideoCaptureQualitySelector);
        if (mViewPort != null
                && mVideoCaptureQualitySelector == Recorder.DEFAULT_QUALITY_SELECTOR) {
            int aspectRatioInt = getViewportAspectRatioInt(mViewPort);
            if (aspectRatioInt != AspectRatio.RATIO_DEFAULT) {
                videoRecorderBuilder.setAspectRatio(aspectRatioInt);
            }
        }
        if (mVideoCaptureMuxerFactory != null) {
            videoRecorderBuilder.setMuxerFactory(mVideoCaptureMuxerFactory);
        }

        VideoCapture.Builder<Recorder> builder = new VideoCapture.Builder<>(
                videoRecorderBuilder.build())
                .setTargetFrameRate(mVideoCaptureTargetFrameRate)
                .setMirrorMode(mVideoCaptureMirrorMode)
                .setDynamicRange(mVideoCaptureDynamicRange);
        return builder.build();
    }

    private @Nullable AspectRatioStrategy getViewportAspectRatioStrategy(
            @NonNull ViewPort viewPort) {
        int aspectRatioInt = getViewportAspectRatioInt(viewPort);
        if (aspectRatioInt != AspectRatio.RATIO_DEFAULT) {
            return new AspectRatioStrategy(aspectRatioInt, AspectRatioStrategy.FALLBACK_RULE_AUTO);
        } else {
            return null;
        }
    }

    /**
     * If the aspect ratio of the viewport is one of the {@link AspectRatio.Ratio}, returns it,
     * otherwise returns {@link AspectRatio.Ratio#RATIO_DEFAULT}.
     */
    @AspectRatio.Ratio
    private int getViewportAspectRatioInt(@NonNull ViewPort viewPort) {
        int surfaceRotationDegrees =
                viewPort == null ? 0 : CameraOrientationUtil.surfaceRotationToDegrees(
                        viewPort.getRotation());
        int sensorRotationDegrees = 0;
        boolean isOppositeFacing = true;
        try {
            if (mCameraProvider != null) {
                CameraInfo cameraInfo = mCameraProvider.getCameraInfo(mCameraSelector);
                sensorRotationDegrees = cameraInfo.getSensorRotationDegrees();
                isOppositeFacing = cameraInfo.getLensFacing() == CameraSelector.LENS_FACING_BACK;
            }
        } catch (IllegalArgumentException e) {
            String readableSelector = getReadableSelectorString(mCameraSelector);
            Logger.w(TAG, "Failed to retrieve CameraInfo for selector: " + readableSelector, e);
        }
        int relativeRotation = CameraOrientationUtil.getRelativeImageRotation(
                surfaceRotationDegrees, sensorRotationDegrees, isOppositeFacing);
        Rational aspectRatio = viewPort.getAspectRatio();
        if (relativeRotation == 90 || relativeRotation == 270) {
            aspectRatio = new Rational(/* numerator= */ aspectRatio.getDenominator(),
                    /* denominator= */ aspectRatio.getNumerator());
        }

        if (aspectRatio.equals(AspectRatioUtil.ASPECT_RATIO_4_3)) {
            return AspectRatio.RATIO_4_3;
        } else if (aspectRatio.equals(AspectRatioUtil.ASPECT_RATIO_16_9)) {
            return AspectRatio.RATIO_16_9;
        } else {
            return AspectRatio.RATIO_DEFAULT;
        }
    }

    /**
     * Creates a human-readable string from a CameraSelector for logging purposes.
     */
    @OptIn(markerClass = ExperimentalLensFacing.class)
    private String getReadableSelectorString(CameraSelector selector) {
        if (selector == null) {
            return "null";
        }
        StringBuilder description = new StringBuilder("CameraSelector{");
        // Get the lens facing, as it's the most common and useful identifier.
        Integer lensFacing = selector.getLensFacing();
        if (lensFacing != null) {
            switch (lensFacing) {
                case CameraSelector.LENS_FACING_BACK:
                    description.append("lensFacing=BACK");
                    break;
                case CameraSelector.LENS_FACING_FRONT:
                    description.append("lensFacing=FRONT");
                    break;
                case CameraSelector.LENS_FACING_EXTERNAL:
                    description.append("lensFacing=EXTERNAL");
                    break;
                default:
                    description.append("lensFacing=UNKNOWN(").append(lensFacing).append(")");
                    break;
            }
        } else {
            description.append("lensFacing=NOT_SPECIFIED");
        }
        // In the future, you could add other filters here if needed.
        description.append("}");
        return description.toString();
    }

    @MainThread
    private void unbindSessionConfig() {
        if (!isCameraInitialized() || mBoundSessionConfig == null) {
            return;
        }

        // Invokes the unbind() method to unbind all use cases created by the CameraController.
        // This can avoid to unbind the UseCases bound with the other lifecycle owner unexpectedly.
        mCameraProvider.unbind(mBoundSessionConfig);
        mBoundSessionConfig = null;
    }

    /**
     * Unbinds all the use cases and recreate with the latest parameters.
     */
    @MainThread
    private void unbindAllAndRecreate() {
        unbindSessionConfig();
        recreatePreview(/* shouldUnbind= */ false);
        recreateImageCapture(getImageCaptureMode(), /* shouldUnbind= */ false);
        recreateImageAnalysis(mImageAnalysis.getBackpressureStrategy(),
                mImageAnalysis.getImageQueueDepth(),
                mImageAnalysis.getOutputImageFormat(), /* shouldUnbind= */ false);
        recreateVideoCapture(/* shouldUnbind= */ false);
    }

    // -----------------
    // Camera control
    // -----------------

    /**
     * Sets the {@link CameraSelector}.
     *
     * <p>Calling this method with a {@link CameraSelector} that resolves to a different camera
     * will change the camera being used by the controller. If camera initialization is complete,
     * the controller will immediately rebind use cases with the new {@link CameraSelector};
     * otherwise, the new {@link CameraSelector} will be used when the camera becomes ready.
     *
     * <p>If this method is not called, the default value is
     * {@link CameraSelector#DEFAULT_BACK_CAMERA}. When no {@link SessionConfig} is set, if the
     * selected camera (whether the default or explicitly set via this method) is not available on
     * the device once camera initialization completes, the controller will automatically fall back
     * in order: {@link CameraSelector#DEFAULT_BACK_CAMERA},
     * {@link CameraSelector#DEFAULT_FRONT_CAMERA}, and finally the first available camera. To opt
     * out of fallback and lock to a specific camera, wait for {@link #getInitializationFuture()}
     * and check {@link #hasCamera(CameraSelector)} before binding or attaching a
     * {@link PreviewView}. When a {@link SessionConfig} is set, fallback is not performed; if the
     * selected camera is unavailable, binding is skipped without throwing an exception.
     *
     * <p>If a {@link SessionConfig} with advanced settings is set, it might only be supported on
     * specific camera devices, it is recommended to check whether it can be supported via
     * {@link CameraInfo#isSessionConfigSupported(SessionConfig)} before switching the camera
     * selector. It is also recommended to use
     * {@link #setSessionConfig(SessionConfig, CameraSelector)} to switch camera with
     * {@link SessionConfig} in one function call, in case the camera resolved by the new
     * {@link CameraSelector} can't support current {@link SessionConfig} and then make the camera
     * switching operation failed.
     *
     * @throws IllegalStateException If the resolved camera does not support the enabled use cases.
     * @see CameraSelector
     * @see #hasCamera(CameraSelector)
     */
    @MainThread
    public void setCameraSelector(@NonNull CameraSelector cameraSelector) {
        checkMainThread();
        if (mCameraSelector == cameraSelector) {
            return;
        }

        validateFlashModeScreenConditions(mImageCapture, cameraSelector);

        CameraSelector oldCameraSelector = mCameraSelector;
        int oldFlashMode = mImageCapture.getFlashMode();
        mCameraSelector = cameraSelector;
        resolveCameraSelector();
        if (mCameraSelector == oldCameraSelector) {
            return;
        }

        unbindSessionConfig();
        startCameraAndTrackStates(() -> {
            mCameraSelector = oldCameraSelector;
            if (mImageCapture.getFlashMode() != oldFlashMode) {
                mImageCapture.setFlashMode(oldFlashMode);
            }
        });
    }

    private void validateFlashModeScreenConditions(@NonNull ImageCapture imageCapture,
            @NonNull CameraSelector cameraSelector) {
        Integer lensFacing = cameraSelector.getLensFacing();
        if (imageCapture.getFlashMode() == ImageCapture.FLASH_MODE_SCREEN && lensFacing != null
                && lensFacing != CameraSelector.LENS_FACING_FRONT) {
            throw new IllegalStateException("Not a front camera despite setting FLASH_MODE_SCREEN");
        }
    }

    private boolean isConfigurationSupported(@NonNull CameraSelector cameraSelector,
            @NonNull SessionConfig sessionConfig) {
        Preconditions.checkState(isCameraInitialized(), CAMERA_NOT_INITIALIZED);
        CameraInfo cameraInfo = mCameraProvider.getCameraInfo(cameraSelector);

        return cameraInfo.isSessionConfigSupported(sessionConfig);
    }

    /**
     * Checks if the given {@link CameraSelector} can be resolved to a camera.
     *
     * <p>Use this method to check if the device has the given camera.
     *
     * <p>Only call this method after camera is initialized. e.g. after the {@link ListenableFuture}
     * from {@link #getInitializationFuture()} is finished. Calling it prematurely throws
     * {@link IllegalStateException}. To lock to a specific camera and prevent automatic fallback
     * from opening another camera, check {@code hasCamera(CameraSelector)} before binding to a
     * lifecycle and attaching {@link PreviewView}. Example:
     *
     * <pre><code>
     * controller.getInitializationFuture().addListener(() -> {
     *     if (controller.hasCamera(cameraSelector)) {
     *         controller.setCameraSelector(cameraSelector);
     *         controller.bindToLifecycle(lifecycleOwner);
     *         previewView.setController(controller);
     *     } else {
     *         // Update UI if the required camera is not available.
     *     }
     * }, ContextCompat.getMainExecutor(requireContext()));
     * </code></pre>
     *
     * @return {@code true} if the {@link CameraSelector} can be resolved to a camera.
     * @throws IllegalStateException if the camera is not initialized.
     */
    @MainThread
    public boolean hasCamera(@NonNull CameraSelector cameraSelector) {
        checkMainThread();
        Preconditions.checkNotNull(cameraSelector);

        if (mCameraProvider == null) {
            throw new IllegalStateException("Camera not initialized. Please wait for "
                    + "the initialization future to finish. See #getInitializationFuture().");
        }

        try {
            return mCameraProvider.hasCamera(cameraSelector);
        } catch (CameraInfoUnavailableException e) {
            Logger.w(TAG, "Failed to check camera availability", e);
            return false;
        }
    }

    /**
     * Gets the {@link CameraSelector}.
     *
     * <p>The default value is {@link CameraSelector#DEFAULT_BACK_CAMERA}, which may fall back to
     * {@link CameraSelector#DEFAULT_FRONT_CAMERA} or the first available camera after
     * initialization if the selected camera is not available (unless a {@link SessionConfig} is
     * set). Callers can inspect this value after {@link #getInitializationFuture()} completes or
     * after calling {@link #setCameraSelector(CameraSelector)} to check whether fallback occurred.
     *
     * @see CameraSelector
     */
    @MainThread
    public @NonNull CameraSelector getCameraSelector() {
        checkMainThread();
        return mCameraSelector;
    }

    /**
     * Returns whether pinch-to-zoom is enabled.
     *
     * <p>By default pinch-to-zoom is enabled.
     *
     * @return {@code true} if pinch-to-zoom is enabled.
     */
    @MainThread
    public boolean isPinchToZoomEnabled() {
        checkMainThread();
        return mPinchToZoomEnabled;
    }

    /**
     * Enables/disables pinch-to-zoom.
     *
     * <p>Once enabled, end user can pinch on the {@link PreviewView} to zoom in/out if the bound
     * camera supports zooming.
     *
     * @param enabled {@code true} to enable pinch-to-zoom.
     */
    @MainThread
    public void setPinchToZoomEnabled(boolean enabled) {
        checkMainThread();
        mPinchToZoomEnabled = enabled;
    }

    /**
     * Called by {@link PreviewView} for a pinch-to-zoom event.
     */
    @SuppressWarnings("FutureReturnValueIgnored")
    void onPinchToZoom(float pinchToZoomScale) {
        if (!isCameraAttached()) {
            Logger.w(TAG, CAMERA_NOT_ATTACHED);
            return;
        }
        if (!mPinchToZoomEnabled) {
            Logger.d(TAG, "Pinch to zoom disabled.");
            return;
        }
        Logger.d(TAG, "Pinch to zoom with scale: " + pinchToZoomScale);

        ZoomState zoomState = getZoomState().getValue();
        if (zoomState == null) {
            return;
        }
        float clampedRatio = zoomState.getZoomRatio() * speedUpZoomBy2X(pinchToZoomScale);
        // Clamp the ratio with the zoom range.
        clampedRatio = Math.min(Math.max(clampedRatio, zoomState.getMinZoomRatio()),
                zoomState.getMaxZoomRatio());
        setZoomRatio(clampedRatio);
    }

    private float speedUpZoomBy2X(float scaleFactor) {
        if (scaleFactor > 1f) {
            return 1.0f + (scaleFactor - 1.0f) * 2;
        } else {
            return 1.0f - (1.0f - scaleFactor) * 2;
        }
    }

    /**
     * Called by {@link PreviewView} for a tap-to-focus event.
     */
    @SuppressWarnings("FutureReturnValueIgnored")
    void onTapToFocus(MeteringPointFactory meteringPointFactory, float x, float y) {
        if (!isCameraAttached()) {
            Logger.w(TAG, CAMERA_NOT_ATTACHED);
            return;
        }
        if (!mTapToFocusEnabled) {
            Logger.d(TAG, "Tap to focus disabled. ");
            return;
        }

        PointF tapPoint = new PointF(x, y);
        FocusMeteringAction focusMeteringAction = createFocusMeteringAction(meteringPointFactory,
                tapPoint);

        Logger.d(TAG, "Tap to focus started: " + x + ", " + y);

        // Previous callback closed first so that TAP_TO_FOCUS_STARTED of this operation is not
        // overwritten by any event from previous operations.
        if (mFocusMeteringResultCallback != null) {
            mFocusMeteringResultCallback.close();
        }

        mTapToFocusInfoState.postValue(new TapToFocusInfo(TAP_TO_FOCUS_STARTED, tapPoint));

        FocusMeteringResultCallback focusMeteringResultCallback = new FocusMeteringResultCallback(
                tapPoint, mTapToFocusInfoState);
        mFocusMeteringResultCallback = focusMeteringResultCallback;
        Futures.addCallback(mCamera.getCameraControl().startFocusAndMetering(focusMeteringAction),
                focusMeteringResultCallback, directExecutor());

        long cancelDuration = TimeUnit.NANOSECONDS.toMillis(mTapToFocusAutoCancelDurationNanos);
        Logger.d(TAG, "Tap to focus auto cancel duration: " + cancelDuration + " ms");

        if (cancelDuration > 0L) {
            new Handler(Looper.getMainLooper()).postDelayed(
                    focusMeteringResultCallback::resetStateAndClose, cancelDuration);
        }
    }

    private FocusMeteringAction createFocusMeteringAction(MeteringPointFactory meteringPointFactory,
            PointF tapPoint) {
        MeteringPoint afPoint = meteringPointFactory.createPoint(tapPoint.x, tapPoint.y, AF_SIZE);
        MeteringPoint aePoint = meteringPointFactory.createPoint(tapPoint.x, tapPoint.y, AE_SIZE);
        FocusMeteringAction.Builder focusMeteringActionBuilder = new FocusMeteringAction
                .Builder(afPoint, FocusMeteringAction.FLAG_AF)
                .addPoint(aePoint, FocusMeteringAction.FLAG_AE);
        if (mTapToFocusAutoCancelDurationNanos > 0L) {
            focusMeteringActionBuilder = focusMeteringActionBuilder.setAutoCancelDuration(
                    mTapToFocusAutoCancelDurationNanos, TimeUnit.NANOSECONDS);
        } else {
            focusMeteringActionBuilder = focusMeteringActionBuilder.disableAutoCancel();
        }
        return focusMeteringActionBuilder.build();
    }

    /**
     * Returns whether tap-to-focus is enabled.
     *
     * <p>By default tap-to-focus is enabled.
     *
     * @return {@code true} if tap-to-focus is enabled.
     */
    @MainThread
    public boolean isTapToFocusEnabled() {
        checkMainThread();
        return mTapToFocusEnabled;
    }

    /**
     * Enables/disables tap-to-focus.
     *
     * <p>Once enabled, end user can tap on the {@link PreviewView} to set focus point.
     *
     * @param enabled {@code true} to enable tap-to-focus.
     */
    @MainThread
    public void setTapToFocusEnabled(boolean enabled) {
        checkMainThread();
        mTapToFocusEnabled = enabled;
    }

    /**
     * Returns a {@link LiveData} with the latest tap-to-focus state.
     *
     * <p>When tap-to-focus feature is enabled, the {@link LiveData} will receive updates of
     * focusing states. This happens when the end user taps on {@link PreviewView}, and then again
     * when focusing is finished either successfully or unsuccessfully. The following table
     * displays the states the {@link LiveData} can be in, and the possible transitions between
     * them.
     *
     * <table>
     * <tr>
     *     <th>State</th>
     *     <th>Transition cause</th>
     *     <th>New State</th>
     * </tr>
     * <tr>
     *     <td>TAP_TO_FOCUS_NOT_STARTED</td>
     *     <td>User taps on {@link PreviewView}</td>
     *     <td>TAP_TO_FOCUS_STARTED</td>
     * </tr>
     * <tr>
     *     <td>TAP_TO_FOCUS_FOCUSED</td>
     *     <td>User taps on {@link PreviewView}</td>
     *     <td>TAP_TO_FOCUS_STARTED</td>
     * </tr>
     * <tr>
     *     <td>TAP_TO_FOCUS_NOT_FOCUSED</td>
     *     <td>User taps on {@link PreviewView}</td>
     *     <td>TAP_TO_FOCUS_STARTED</td>
     * </tr>
     * <tr>
     *     <td>TAP_TO_FOCUS_FAILED</td>
     *     <td>User taps on {@link PreviewView}</td>
     *     <td>TAP_TO_FOCUS_STARTED</td>
     * </tr>
     * <tr>
     *     <td rowspan="3">TAP_TO_FOCUS_STARTED</td>
     *     <td>Focusing succeeded</td>
     *     <td>TAP_TO_FOCUS_FOCUSED</td>
     * </tr>
     * <tr>
     *     <td>Focusing failed due to lighting and/or camera distance</td>
     *     <td>TAP_TO_FOCUS_NOT_FOCUSED</td>
     * </tr>
     * <tr>
     *     <td>Focusing failed due to device constraints</td>
     *     <td>TAP_TO_FOCUS_FAILED</td>
     * </tr>
     * <tr>
     *     <td>TAP_TO_FOCUS_FOCUSED</td>
     *     <td>Auto-cancel duration elapses</td>
     *     <td>TAP_TO_FOCUS_NOT_STARTED</td>
     * </tr>
     * <tr>
     *     <td>TAP_TO_FOCUS_NOT_FOCUSED</td>
     *     <td>Auto-cancel duration elapses</td>
     *     <td>TAP_TO_FOCUS_NOT_STARTED</td>
     * </tr>
     * <tr>
     *     <td>TAP_TO_FOCUS_FAILED</td>
     *     <td>Auto-cancel duration elapses</td>
     *     <td>TAP_TO_FOCUS_NOT_STARTED</td>
     * </tr>
     * </table>
     *
     * @see #setTapToFocusEnabled(boolean)
     * @see CameraControl#startFocusAndMetering(FocusMeteringAction)
     *
     * @deprecated Use {@link #getTapToFocusInfoState()} instead.
     */
    @Deprecated
    @MainThread
    public @NonNull LiveData<Integer> getTapToFocusState() {
        checkMainThread();
        return mTapToFocusState;
    }

    /**
     * Returns a {@link LiveData} with a {@link TapToFocusInfo} containing the latest focus state
     * and corresponding tap position.
     *
     * <p>When tap-to-focus feature is enabled, the {@link LiveData} will receive updates of
     * focusing states. This usually happens when the end user taps on {@link PreviewView}, and then
     * again when focusing is finished either successfully or unsuccessfully. The following table
     * displays the states the {@link LiveData} can be in, and the possible transitions between
     * them.
     *
     * <table>
     * <tr>
     *     <th>State</th>
     *     <th>Transition cause</th>
     *     <th>New State</th>
     * </tr>
     * <tr>
     *     <td>{@link #TAP_TO_FOCUS_NOT_STARTED}</td>
     *     <td>User taps on {@link PreviewView}</td>
     *     <td>{@link #TAP_TO_FOCUS_STARTED}</td>
     * </tr>
     * <tr>
     *     <td>{@link #TAP_TO_FOCUS_FOCUSED}</td>
     *     <td>User taps on {@link PreviewView}</td>
     *     <td>{@link #TAP_TO_FOCUS_STARTED}</td>
     * </tr>
     * <tr>
     *     <td>{@link #TAP_TO_FOCUS_NOT_FOCUSED}</td>
     *     <td>User taps on {@link PreviewView}</td>
     *     <td>{@link #TAP_TO_FOCUS_STARTED}</td>
     * </tr>
     * <tr>
     *     <td>{@link #TAP_TO_FOCUS_FAILED}</td>
     *     <td>User taps on {@link PreviewView}</td>
     *     <td>{@link #TAP_TO_FOCUS_STARTED}</td>
     * </tr>
     * <tr>
     *     <td rowspan="3">{@link #TAP_TO_FOCUS_STARTED}</td>
     *     <td>Focusing succeeded</td>
     *     <td>{@link #TAP_TO_FOCUS_FOCUSED}</td>
     * </tr>
     * <tr>
     *     <td>Focusing failed due to lighting and/or camera distance</td>
     *     <td>{@link #TAP_TO_FOCUS_NOT_FOCUSED}</td>
     * </tr>
     * <tr>
     *     <td>Focusing failed due to device constraints</td>
     *     <td>{@link #TAP_TO_FOCUS_FAILED}</td>
     * </tr>
     * <tr>
     *     <td>{@link #TAP_TO_FOCUS_FOCUSED}</td>
     *     <td>Auto-cancel duration elapses</td>
     *     <td>{@link #TAP_TO_FOCUS_NOT_STARTED}</td>
     * </tr>
     * <tr>
     *     <td>{@link #TAP_TO_FOCUS_NOT_FOCUSED}</td>
     *     <td>Auto-cancel duration elapses</td>
     *     <td>{@link #TAP_TO_FOCUS_NOT_STARTED}</td>
     * </tr>
     * <tr>
     *     <td>{@link #TAP_TO_FOCUS_FAILED}</td>
     *     <td>Auto-cancel duration elapses</td>
     *     <td>{@link #TAP_TO_FOCUS_NOT_STARTED}</td>
     * </tr>
     * </table>
     *
     * @see #setTapToFocusEnabled(boolean)
     * @see CameraControl#startFocusAndMetering(FocusMeteringAction)
     */
    @MainThread
    public @NonNull LiveData<TapToFocusInfo> getTapToFocusInfoState() {
        checkMainThread();
        return mTapToFocusInfoState;
    }

    /**
     * Sets the auto-cancel duration for tap-to-focus events.
     *
     * <p> By default, CameraX uses a value of 5 seconds.
     *
     * @param duration The duration after which CameraX automatically cancels a tap-to-focus event.
     *   A value of 0 will disable the auto-cancellation behavior.
     * @param timeUnit The {@link TimeUnit} for the {@code duration} parameter.
     *
     * @see #getTapToFocusInfoState()
     */
    @MainThread
    public void setTapToFocusAutoCancelDuration(
            @IntRange(from = 0) long duration,
            @NonNull TimeUnit timeUnit
    ) {
        Preconditions.checkArgument(
                duration >= 0,
                "Tap-to-focus auto-cancellation duration must be at least 0"
        );
        mTapToFocusAutoCancelDurationNanos = timeUnit.toNanos(duration);
        Logger.d(TAG, "setTapToFocusAutoCancelDuration: " + mTapToFocusAutoCancelDurationNanos
                + " ns set!");
    }

    /**
     * Returns a {@link LiveData} of {@link ZoomState}.
     *
     * <p>The {@link LiveData} will be updated whenever the set zoom state has been changed. This
     * can occur when the application updates the zoom via {@link #setZoomRatio(float)} or
     * {@link #setLinearZoom(float)}. The zoom state can also change anytime a camera starts up,
     * for example when {@link #setCameraSelector} is called.
     *
     * @see CameraInfo#getZoomState()
     */
    @MainThread
    public @NonNull LiveData<ZoomState> getZoomState() {
        checkMainThread();
        return mZoomState;
    }

    /**
     * Gets the {@link CameraInfo} of the currently attached camera.
     *
     * <p>For info available directly through {@link CameraController} as well as
     * {@link CameraInfo}, it's recommended to use the ones with {@link CameraController}, e.g.
     * {@link #getTorchState()} vs. {@link CameraInfo#getTorchState()}. {@link CameraInfo} is a
     * lower-layer API and may require more steps to achieve the same effect, and will not maintain
     * values when switching between cameras.
     *
     * @return The {@link CameraInfo} of the current camera. Returns {@code null} if camera is not
     * ready.
     * @see Camera#getCameraInfo()
     */
    @MainThread
    public @Nullable CameraInfo getCameraInfo() {
        checkMainThread();
        return mCamera == null ? null : mCamera.getCameraInfo();
    }

    /**
     * Gets the {@link CameraControl} of the currently attached camera.
     *
     * <p>For controls available directly through {@link CameraController} as well as
     * {@link CameraControl}, it's recommended to use the ones with {@link CameraController}, e.g.
     * {@link #setLinearZoom(float)} vs. {@link CameraControl#setLinearZoom(float)}.
     * {@link CameraControl} is a lower-layer API and may require more steps to achieve the same
     * effect, and will not maintain control values when switching between cameras.
     *
     * @return The {@link CameraControl} of the current camera. Returns {@code null} if camera is
     * not ready.
     * @see Camera#getCameraControl()
     */
    @MainThread
    public @Nullable CameraControl getCameraControl() {
        checkMainThread();
        return mCamera == null ? null : mCamera.getCameraControl();
    }

    /**
     * Sets current zoom by ratio.
     *
     * <p>Valid zoom values range from {@link ZoomState#getMinZoomRatio()} to
     * {@link ZoomState#getMaxZoomRatio()}.
     *
     * <p>If the value is set before the camera is ready, {@link CameraController} waits for the
     * camera to be ready and then sets the zoom ratio.
     *
     * @param zoomRatio The requested zoom ratio.
     * @return A {@link ListenableFuture} which is finished when camera is set to the given ratio.
     * It fails with {@link CameraControl.OperationCanceledException} if there is newer value
     * being set or camera is closed. If the ratio is out of range, it fails with
     * {@link IllegalArgumentException}. Cancellation of this future is a no-op.
     * @see #getZoomState()
     * @see CameraControl#setZoomRatio(float)
     */
    @MainThread
    public @NonNull ListenableFuture<Void> setZoomRatio(float zoomRatio) {
        checkMainThread();
        if (!isCameraAttached()) {
            return mPendingZoomRatio.setValue(zoomRatio);
        }
        return mCamera.getCameraControl().setZoomRatio(zoomRatio);
    }

    /**
     * Sets current zoom by a linear zoom value ranging from 0f to 1.0f.
     *
     * <p>{@code linearZoom} 0f represents the minimum zoom while {@code linearZoom} 1.0f
     * represents the maximum zoom. The advantage of {@code linearZoom} is that it ensures the
     * field of view (FOV) varies linearly with the {@code linearZoom} value, for use with slider
     * UI elements (while {@link #setZoomRatio(float)} works well for pinch-zoom gestures).
     *
     * <p>If the value is set before the camera is ready, {@link CameraController} waits for the
     * camera to be ready and then sets the linear zoom.
     *
     * @return A {@link ListenableFuture} which is finished when camera is set to the given ratio.
     * It fails with {@link CameraControl.OperationCanceledException} if there is newer value
     * being set or camera is closed. If the ratio is out of range, it fails with
     * {@link IllegalArgumentException}. Cancellation of this future is a no-op.
     * @see CameraControl#setLinearZoom(float)
     */
    @MainThread
    public @NonNull ListenableFuture<Void> setLinearZoom(
            @FloatRange(from = 0f, to = 1f) float linearZoom) {
        checkMainThread();
        if (!isCameraAttached()) {
            return mPendingLinearZoom.setValue(linearZoom);
        }
        return mCamera.getCameraControl().setLinearZoom(linearZoom);
    }

    /**
     * Returns a {@link LiveData} of current {@link TorchState}.
     *
     * <p>The torch can be turned on and off via {@link #enableTorch(boolean)} which will trigger
     * the change event to the returned {@link LiveData}.
     *
     * @return A {@link LiveData} containing current torch state.
     * @see CameraInfo#getTorchState()
     */
    @MainThread
    public @NonNull LiveData<Integer> getTorchState() {
        checkMainThread();
        return mTorchState;
    }

    /**
     * Enable the torch or disable the torch.
     *
     * <p>If the value is set before the camera is ready, {@link CameraController} waits for the
     * camera to be ready and then enables the torch.
     *
     * @param torchEnabled {@code true} to turn on the torch, {@code false} to turn it off.
     * @return A {@link ListenableFuture} which is successful when the torch was changed to the
     * value specified. It fails when it is unable to change the torch state. Cancellation of
     * this future is a no-op.
     * @see CameraControl#enableTorch(boolean)
     */
    @MainThread
    public @NonNull ListenableFuture<Void> enableTorch(boolean torchEnabled) {
        checkMainThread();
        if (!isCameraAttached()) {
            return mPendingEnableTorch.setValue(torchEnabled);
        }
        return mCamera.getCameraControl().enableTorch(torchEnabled);
    }

    // ------------------------
    // Effects and extensions
    // ------------------------

    /**
     * Sets {@link CameraEffect}.
     *
     * <p>Call this method to set a list of active effects. There is maximum one effect per
     * {@link UseCase}. Adding effects with duplicate or invalid targets throws
     * {@link IllegalArgumentException}. Once called, CameraX will rebind the {@link UseCase}
     * with the effects applied. Effects not in the list are automatically removed.
     *
     * <p>The method throws {@link IllegalArgumentException} if the effects combination is not
     * supported by CameraX. Please see the Javadoc of {@link UseCaseGroup.Builder#addEffect} to
     * see the supported effects combinations.
     *
     * @param effects The effects applied to camera output.
     * @throws IllegalArgumentException if the combination of effects is not supported by CameraX.
     * @throws IllegalStateException if a {@link SessionConfig} has been set to the
     * CameraController.
     * @see UseCaseGroup.Builder#addEffect
     */
    @MainThread
    public void setEffects(@NonNull Set<CameraEffect> effects) {
        checkMainThread();
        throwExceptionIfSessionConfigExists("setEffects");
        if (Objects.equals(mEffects, effects)) {
            // Same effect. No change needed.
            return;
        }
        if (mCameraProvider != null) {
            // Unbind to make sure the pipelines will be recreated.
            unbindSessionConfig();
        }
        validateEffects(effects);
        mEffects.clear();
        mEffects.addAll(effects);
        startCameraAndTrackStates();
    }

    /**
     * Checks effect targets and throw {@link IllegalArgumentException}.
     *
     * <p>Throws exception if the effects 1) contains conflicting targets or 2) contains
     * effects that is not in the allowlist.
     */
    private void validateEffects(@NonNull Set<CameraEffect> effects) {
        UseCaseGroup.Builder builder = new UseCaseGroup.Builder();
        // UseCaseGroup does not allow empty UseCases. Add mPreview to run the check because
        // CameraController should always have Preview.
        builder.addUseCase(mPreview);
        for (CameraEffect effect : effects) {
            builder.addEffect(effect);
        }
        // Throws exception if the effects 1) contains conflicting targets or 2) contains effects
        // that is not in the allowlist.
        builder.build();
    }

    /**
     * Removes all effects.
     *
     * <p>Once called, CameraX will remove all the effects and rebind the {@link UseCase}.
     *
     * @throws IllegalStateException if a {@link SessionConfig} has been set to the
     * CameraController.
     */
    @MainThread
    public void clearEffects() {
        checkMainThread();
        throwExceptionIfSessionConfigExists("clearEffects");
        if (mCameraProvider != null) {
            // Unbind to make sure the pipelines will be recreated.
            unbindSessionConfig();
        }
        mEffects.clear();
        startCameraAndTrackStates();
    }

    // ------------------------------
    // Binding to lifecycle
    // ------------------------------

    /**
     * Binds use cases, gets a new {@link Camera} instance and tracks the state of the camera.
     */
    void startCameraAndTrackStates() {
        startCameraAndTrackStates(null);
    }

    /**
     * @param restoreStateRunnable {@link Runnable} to restore the controller to the previous good
     *                                            state if the binding fails.
     * @throws IllegalStateException for invalid {@link UseCase} combinations.
     * @throws RuntimeException for invalid {@link CameraEffect} combinations.
     */
    void startCameraAndTrackStates(@Nullable Runnable restoreStateRunnable) {
        try {
            mCamera = startCamera();
        } catch (RuntimeException exception) {
            // Restore the previous state before re-throwing the exception.
            if (restoreStateRunnable != null) {
                restoreStateRunnable.run();
            }
            throw exception;
        }
        if (!isCameraAttached()) {
            Logger.d(TAG, CAMERA_NOT_ATTACHED);
            return;
        }
        mZoomState.setSource(mCamera.getCameraInfo().getZoomState());
        mTorchState.setSource(mCamera.getCameraInfo().getTorchState());
        mPendingEnableTorch.propagateIfHasValue(this::enableTorch);
        mPendingLinearZoom.propagateIfHasValue(this::setLinearZoom);
        mPendingZoomRatio.propagateIfHasValue(this::setZoomRatio);
    }

    /**
     * Obtains a session config for calling bindToLifecycle.
     */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    protected @Nullable SessionConfig getBoundSessionConfig() {
        if (!isCameraInitialized()) {
            Logger.d(TAG, CAMERA_NOT_INITIALIZED);
            return null;
        }
        if (!isPreviewViewAttached()) {
            // Preview is required. Return early if preview Surface is not ready.
            Logger.d(TAG, PREVIEW_VIEW_NOT_ATTACHED);
            return null;
        }

        SessionConfig.Builder builder;
        if (mSessionConfig != null) {
            builder = new SessionConfig.Builder(mSessionConfig);
        } else {
            List<UseCase> useCases = new ArrayList<>();
            useCases.add(mPreview);

            if (isImageCaptureEnabled()) {
                useCases.add(mImageCapture);
            }

            if (isImageAnalysisEnabled()) {
                useCases.add(mImageAnalysis);
            }

            if (isVideoCaptureEnabled()) {
                useCases.add(mVideoCapture);
            }

            builder = new SessionConfig.Builder(useCases);

            for (CameraEffect effect : mEffects) {
                builder.addEffect(effect);
            }
        }

        mBoundSessionConfig = builder
                .setViewPort(mViewPort)
                .setAutoRotationEnabled(mAutoRotationEnabled)
                .build();
        return mBoundSessionConfig;
    }

    private void throwExceptionIfSessionConfigExists(@NonNull String functionName) {
        if (mSessionConfig != null) {
            throw new IllegalStateException(functionName
                    + " function call is not allowed when a SessionConfig has been set because "
                    + "this might cause UseCases to be recreated and conflict with the UseCases "
                    + "set by the SessionConfig. Please clear the session config if you want "
                    + "CameraController to help you create and manage the UseCases.");
        }
    }

    /**
     * Represents the output size of a {@link UseCase}.
     *
     * <p>This class is a preferred output size to be used with {@link CameraController}. The
     * preferred output size can be based on either resolution or aspect ratio, but not both.
     *
     * @see #setImageAnalysisTargetSize(OutputSize)
     * @see #setPreviewTargetSize(OutputSize)
     * @see #setImageCaptureTargetSize(OutputSize)
     * @deprecated Use {@link ResolutionSelector} instead.
     */
    @Deprecated
    public static final class OutputSize {

        /**
         * A value that represents the aspect ratio is not assigned.
         */
        public static final int UNASSIGNED_ASPECT_RATIO = -1;

        /**
         * Possible value for {@link #getAspectRatio()}
         */
        @RestrictTo(RestrictTo.Scope.LIBRARY)
        @Retention(RetentionPolicy.SOURCE)
        @IntDef(value = {UNASSIGNED_ASPECT_RATIO, AspectRatio.RATIO_4_3, AspectRatio.RATIO_16_9})
        public @interface OutputAspectRatio {
        }

        @OutputAspectRatio
        private final int mAspectRatio;

        private final @Nullable Size mResolution;

        /**
         * Creates a {@link OutputSize} that is based on aspect ratio.
         *
         * @see Preview.Builder#setTargetAspectRatio(int)
         * @see ImageAnalysis.Builder#setTargetAspectRatio(int)
         */
        public OutputSize(@AspectRatio.Ratio int aspectRatio) {
            Preconditions.checkArgument(aspectRatio != UNASSIGNED_ASPECT_RATIO);
            mAspectRatio = aspectRatio;
            mResolution = null;
        }

        /**
         * Creates a {@link OutputSize} that is based on resolution.
         *
         * @see Preview.Builder#setTargetResolution(Size)
         * @see ImageAnalysis.Builder#setTargetResolution(Size)
         */
        public OutputSize(@NonNull Size resolution) {
            Preconditions.checkNotNull(resolution);
            mAspectRatio = UNASSIGNED_ASPECT_RATIO;
            mResolution = resolution;
        }

        /**
         * Gets the value of aspect ratio.
         *
         * @return {@link #UNASSIGNED_ASPECT_RATIO} if the size is not based on aspect ratio.
         */
        @OutputAspectRatio
        public int getAspectRatio() {
            return mAspectRatio;
        }

        /**
         * Gets the value of resolution.
         *
         * @return {@code null} if the size is not based on resolution.
         */
        public @Nullable Size getResolution() {
            return mResolution;
        }

        @Override
        public @NonNull String toString() {
            return "aspect ratio: " + mAspectRatio + " resolution: " + mResolution;
        }
    }

    static class FocusMeteringResultCallback implements FutureCallback<FocusMeteringResult> {
        private boolean mIsCanceled = false;
        private final PointF mTapPoint;
        private final MutableLiveData<TapToFocusInfo> mTapToFocusInfoState;

        private final Object mLock = new Object();

        FocusMeteringResultCallback(PointF tapPoint,
                MutableLiveData<TapToFocusInfo> tapToFocusInfoState) {
            mTapPoint = tapPoint;
            mTapToFocusInfoState = tapToFocusInfoState;
        }

        @Override
        public void onSuccess(@Nullable FocusMeteringResult result) {
            synchronized (mLock) {
                if (mIsCanceled) return;

                if (result == null) {
                    return;
                }

                Logger.d(TAG, "Tap-to-focus onSuccess: " + result.isFocusSuccessful());
                mTapToFocusInfoState.postValue(new TapToFocusInfo(
                        result.isFocusSuccessful() ? TAP_TO_FOCUS_FOCUSED
                                : TAP_TO_FOCUS_NOT_FOCUSED, mTapPoint));
            }
        }

        @Override
        public void onFailure(@NonNull Throwable t) {
            synchronized (mLock) {
                if (mIsCanceled) return;

                if (t instanceof CameraControl.OperationCanceledException) {
                    Logger.d(TAG, "Tap-to-focus canceled", t);

                    // Resetting focus state, also closing earlier to avoid multiple reset updates.
                    mTapToFocusInfoState.postValue(
                            new TapToFocusInfo(TAP_TO_FOCUS_NOT_STARTED, null));
                    close();

                    return;
                }

                Logger.d(TAG, "Tap-to-focus failed.", t);
                mTapToFocusInfoState.postValue(
                        new TapToFocusInfo(TAP_TO_FOCUS_FAILED, mTapPoint));
            }
        }

        /**
         * Resets the tap-to-focus state and closes this callback class.
         *
         * <P> This method, like the other callback methods in this class, is no-op if the class has
         * already been closed once.
         *
         * @see #close
         */
        void resetStateAndClose() {
            synchronized (mLock) {
                if (mIsCanceled) return;

                Logger.d(TAG, "Tap-to-focus reset.");
                mTapToFocusInfoState.postValue(new TapToFocusInfo(TAP_TO_FOCUS_NOT_STARTED, null));
                mIsCanceled = true;
            }
        }

        /** Closes the callback class to ignore all future callback invocations. */
        void close() {
            synchronized (mLock) {
                mIsCanceled = true;
            }
        }
    }
}
