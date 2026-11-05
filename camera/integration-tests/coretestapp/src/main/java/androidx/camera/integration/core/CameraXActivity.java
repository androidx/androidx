/*
 * Copyright (C) 2019 The Android Open Source Project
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

package androidx.camera.integration.core;

import static android.os.Environment.getExternalStoragePublicDirectory;

import static androidx.camera.core.ImageCapture.ERROR_CAMERA_CLOSED;
import static androidx.camera.core.ImageCapture.ERROR_CAPTURE_FAILED;
import static androidx.camera.core.ImageCapture.ERROR_FILE_IO;
import static androidx.camera.core.ImageCapture.ERROR_INVALID_CAMERA;
import static androidx.camera.core.ImageCapture.ERROR_UNKNOWN;
import static androidx.camera.core.ImageCapture.FLASH_MODE_AUTO;
import static androidx.camera.core.ImageCapture.FLASH_MODE_OFF;
import static androidx.camera.core.ImageCapture.FLASH_MODE_ON;
import static androidx.camera.core.ImageCapture.FLASH_MODE_SCREEN;
import static androidx.camera.core.ImageCapture.FLASH_TYPE_ONE_SHOT_FLASH;
import static androidx.camera.core.ImageCapture.FLASH_TYPE_USE_TORCH_AS_FLASH;
import static androidx.camera.core.ImageCapture.OUTPUT_FORMAT_JPEG;
import static androidx.camera.core.ImageCapture.OUTPUT_FORMAT_JPEG_ULTRA_HDR;
import static androidx.camera.core.ImageCapture.OUTPUT_FORMAT_RAW;
import static androidx.camera.core.ImageCapture.OUTPUT_FORMAT_RAW_JPEG;
import static androidx.camera.core.ImageCapture.getImageCaptureCapabilities;
import static androidx.camera.core.MirrorMode.MIRROR_MODE_ON_FRONT_ONLY;
import static androidx.camera.testing.impl.FileUtil.canDeviceWriteToMediaStore;
import static androidx.camera.testing.impl.FileUtil.createFolder;
import static androidx.camera.testing.impl.FileUtil.generateVideoFileOutputOptions;
import static androidx.camera.testing.impl.FileUtil.generateVideoMediaStoreOptions;
import static androidx.camera.testing.impl.FileUtil.getAbsolutePathFromUri;
import static androidx.camera.testing.impl.FileUtil.writeTextToExternalFile;
import static androidx.camera.video.VideoRecordEvent.Finalize.ERROR_DURATION_LIMIT_REACHED;
import static androidx.camera.video.VideoRecordEvent.Finalize.ERROR_ENCODING_FAILED;
import static androidx.camera.video.VideoRecordEvent.Finalize.ERROR_FILE_SIZE_LIMIT_REACHED;
import static androidx.camera.video.VideoRecordEvent.Finalize.ERROR_INSUFFICIENT_STORAGE;
import static androidx.camera.video.VideoRecordEvent.Finalize.ERROR_INVALID_OUTPUT_OPTIONS;
import static androidx.camera.video.VideoRecordEvent.Finalize.ERROR_NONE;
import static androidx.camera.video.VideoRecordEvent.Finalize.ERROR_NO_VALID_DATA;
import static androidx.camera.video.VideoRecordEvent.Finalize.ERROR_RECORDER_ERROR;
import static androidx.camera.video.VideoRecordEvent.Finalize.ERROR_RECORDING_GARBAGE_COLLECTED;
import static androidx.camera.video.VideoRecordEvent.Finalize.ERROR_SOURCE_INACTIVE;

import static java.util.Objects.requireNonNull;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Rect;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.CaptureResult;
import android.hardware.camera2.TotalCaptureResult;
import android.hardware.display.DisplayManager;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.StrictMode;
import android.os.SystemClock;
import android.provider.MediaStore;
import android.util.DisplayMetrics;
import android.util.Log;
import android.util.Range;
import android.util.Rational;
import android.util.Size;
import android.view.Display;
import android.view.GestureDetector;
import android.view.Menu;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewStub;
import android.view.Window;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.ImageButton;
import android.widget.PopupMenu;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.ToggleButton;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.MainThread;
import androidx.annotation.OptIn;
import androidx.annotation.RequiresApi;
import androidx.annotation.UiThread;
import androidx.annotation.VisibleForTesting;
import androidx.appcompat.app.AppCompatActivity;
import androidx.camera.camera2.compat.quirk.CrashWhenTakingPhotoWithAutoFlashAEModeQuirk;
import androidx.camera.camera2.compat.quirk.DeviceQuirks;
import androidx.camera.camera2.compat.quirk.ImageCaptureFailWithAutoFlashQuirk;
import androidx.camera.camera2.compat.quirk.ImageCaptureFlashNotFireQuirk;
import androidx.camera.camera2.interop.Camera2CameraInfo;
import androidx.camera.camera2.interop.Camera2Interop;
import androidx.camera.camera2.interop.ExperimentalCamera2Interop;
import androidx.camera.core.AspectRatio;
import androidx.camera.core.Camera;
import androidx.camera.core.CameraControl;
import androidx.camera.core.CameraIdentifier;
import androidx.camera.core.CameraInfo;
import androidx.camera.core.CameraPresenceListener;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.DisplayOrientedMeteringPointFactory;
import androidx.camera.core.DynamicRange;
import androidx.camera.core.ExperimentalLensFacing;
import androidx.camera.core.ExposureState;
import androidx.camera.core.FocusMeteringAction;
import androidx.camera.core.FocusMeteringResult;
import androidx.camera.core.ImageAnalysis;
import androidx.camera.core.ImageCapture;
import androidx.camera.core.ImageCaptureCapabilities;
import androidx.camera.core.ImageCaptureException;
import androidx.camera.core.ImageProxy;
import androidx.camera.core.LowLightBoostState;
import androidx.camera.core.MeteringPointFactory;
import androidx.camera.core.Preview;
import androidx.camera.core.SessionConfig;
import androidx.camera.core.TorchState;
import androidx.camera.core.UseCase;
import androidx.camera.core.ViewPort;
import androidx.camera.core.impl.CameraInfoInternal;
import androidx.camera.core.impl.Quirks;
import androidx.camera.core.impl.StreamSpec;
import androidx.camera.core.impl.utils.AspectRatioUtil;
import androidx.camera.core.impl.utils.Exif;
import androidx.camera.core.resolutionselector.AspectRatioStrategy;
import androidx.camera.core.resolutionselector.ResolutionSelector;
import androidx.camera.integration.core.button.MirrorModeButton;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.camera.testing.impl.StreamSharingForceEnabledEffect;
import androidx.camera.testing.impl.util.EdgeToEdgeUtil;
import androidx.camera.video.AudioSpec;
import androidx.camera.video.ExperimentalPersistentRecording;
import androidx.camera.video.FileOutputOptions;
import androidx.camera.video.MediaStoreOutputOptions;
import androidx.camera.video.OutputOptions;
import androidx.camera.video.PendingRecording;
import androidx.camera.video.Quality;
import androidx.camera.video.QualitySelector;
import androidx.camera.video.Recorder;
import androidx.camera.video.Recording;
import androidx.camera.video.RecordingStats;
import androidx.camera.video.VideoCapabilities;
import androidx.camera.video.VideoCapture;
import androidx.camera.video.VideoRecordEvent;
import androidx.camera.view.ScreenFlashView;
import androidx.camera.viewfinder.core.ZoomGestureDetector;
import androidx.concurrent.futures.CallbackToFutureAdapter;
import androidx.core.content.ContextCompat;
import androidx.core.math.MathUtils;
import androidx.core.util.Consumer;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModelProvider;

import com.google.common.util.concurrent.FutureCallback;
import com.google.common.util.concurrent.Futures;
import com.google.common.util.concurrent.ListenableFuture;
import com.google.common.util.concurrent.MoreExecutors;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.text.Format;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * An activity with four use cases: (1) view finder, (2) image capture, (3) image analysis, (4)
 * video capture.
 *
 * <p>All four use cases are created with CameraX and tied to the activity's lifecycle. CameraX
 * automatically connects and disconnects the use cases from the camera in response to changes in
 * the activity's lifecycle. Therefore, the use cases function properly when the app is paused and
 * resumed and when the device is rotated. The complex interactions between the camera and these
 * lifecycle events are handled internally by CameraX.
 */
@SuppressLint("NullAnnotationGroup")
public class CameraXActivity extends AppCompatActivity {
    private static final String TAG = "CameraXActivity";
    // Log tag of the AvSyncCaptureResult lines that the A/V sync lab test parses from logcat.
    private static final String AV_SYNC_TAG = "CameraXAvSync";
    private static final String[] REQUIRED_PERMISSIONS;
    private static final List<DynamicRangeUiData> DYNAMIC_RANGE_UI_DATA = new ArrayList<>();

    // StreamSpec.FRAME_RATE_RANGE_UNSPECIFIED is not public
    @SuppressLint("RestrictedApiAndroidX")
    private static final Range<Integer> FPS_UNSPECIFIED = StreamSpec.FRAME_RATE_RANGE_UNSPECIFIED;
    private static final Map<Integer, Range<Integer>> ID_TO_FPS_RANGE_MAP = new HashMap<>();
    private static final Map<Integer, Integer> ID_TO_ASPECT_RATIO_MAP = new HashMap<>();
    private static final Map<Integer, Integer> ID_TO_AUDIO_SAMPLE_RATE_MAP = new HashMap<>();
    // Target audio sample rate that keeps the Recorder default.
    private static final int AUDIO_SAMPLE_RATE_UNSPECIFIED = 0;

    static {
        // From Android T, skips the permission check of WRITE_EXTERNAL_STORAGE since it won't be
        // granted anymore.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            REQUIRED_PERMISSIONS = new String[]{
                    Manifest.permission.CAMERA,
                    Manifest.permission.RECORD_AUDIO
            };
        } else {
            REQUIRED_PERMISSIONS = new String[]{
                    Manifest.permission.CAMERA,
                    Manifest.permission.RECORD_AUDIO,
                    Manifest.permission.WRITE_EXTERNAL_STORAGE
            };
        }

        DYNAMIC_RANGE_UI_DATA.add(new DynamicRangeUiData(
                DynamicRange.SDR,
                "SDR",
                R.string.toggle_video_dyn_rng_sdr));
        DYNAMIC_RANGE_UI_DATA.add(new DynamicRangeUiData(
                DynamicRange.HDR_UNSPECIFIED_10_BIT,
                "HDR (Auto, 10-bit)",
                R.string.toggle_video_dyn_rng_hdr_auto));
        DYNAMIC_RANGE_UI_DATA.add(new DynamicRangeUiData(
                DynamicRange.HLG_10_BIT,
                "HDR (HLG, 10-bit)",
                R.string.toggle_video_dyn_rng_hlg));
        DYNAMIC_RANGE_UI_DATA.add(new DynamicRangeUiData(
                DynamicRange.HDR10_10_BIT,
                "HDR (HDR10, 10-bit)",
                R.string.toggle_video_dyn_rng_hdr_ten));
        DYNAMIC_RANGE_UI_DATA.add(new DynamicRangeUiData(
                DynamicRange.HDR10_PLUS_10_BIT,
                "HDR (HDR10+, 10-bit)",
                R.string.toggle_video_dyn_rng_hdr_ten_plus));
        DYNAMIC_RANGE_UI_DATA.add(new DynamicRangeUiData(
                DynamicRange.DOLBY_VISION_8_BIT,
                "HDR (Dolby Vision, 8-bit)",
                R.string.toggle_video_dyn_rng_hdr_dolby_vision_8));
        DYNAMIC_RANGE_UI_DATA.add(new DynamicRangeUiData(
                DynamicRange.DOLBY_VISION_10_BIT,
                "HDR (Dolby Vision, 10-bit)",
                R.string.toggle_video_dyn_rng_hdr_dolby_vision_10));

        // TODO - Indicate whether the FPS ranges are supported with
        //  `CameraInfo.getSupportedFrameRateRanges()`, but we may want to try unsupported cases too
        //  sometimes for testing, so the unsupported ones still should be options (perhaps greyed
        //  out or struck-through).
        ID_TO_FPS_RANGE_MAP.put(R.id.fps_unspecified, FPS_UNSPECIFIED);
        ID_TO_FPS_RANGE_MAP.put(R.id.fps_15, new Range<>(15, 15));
        ID_TO_FPS_RANGE_MAP.put(R.id.fps_30, new Range<>(30, 30));
        ID_TO_FPS_RANGE_MAP.put(R.id.fps_60, new Range<>(60, 60));

        ID_TO_AUDIO_SAMPLE_RATE_MAP.put(
                R.id.audio_sample_rate_unspecified, AUDIO_SAMPLE_RATE_UNSPECIFIED);
        ID_TO_AUDIO_SAMPLE_RATE_MAP.put(R.id.audio_sample_rate_192000, 192000);
        ID_TO_AUDIO_SAMPLE_RATE_MAP.put(R.id.audio_sample_rate_48000, 48000);
        ID_TO_AUDIO_SAMPLE_RATE_MAP.put(R.id.audio_sample_rate_44100, 44100);
        ID_TO_AUDIO_SAMPLE_RATE_MAP.put(R.id.audio_sample_rate_24000, 24000);
        ID_TO_AUDIO_SAMPLE_RATE_MAP.put(R.id.audio_sample_rate_22050, 22050);
        ID_TO_AUDIO_SAMPLE_RATE_MAP.put(R.id.audio_sample_rate_16000, 16000);
        ID_TO_AUDIO_SAMPLE_RATE_MAP.put(R.id.audio_sample_rate_12000, 12000);
        ID_TO_AUDIO_SAMPLE_RATE_MAP.put(R.id.audio_sample_rate_11025, 11025);
        ID_TO_AUDIO_SAMPLE_RATE_MAP.put(R.id.audio_sample_rate_8000, 8000);

        ID_TO_ASPECT_RATIO_MAP.put(R.id.aspect_ratio_default, AspectRatio.RATIO_DEFAULT);
        ID_TO_ASPECT_RATIO_MAP.put(R.id.aspect_ratio_4_3, AspectRatio.RATIO_4_3);
        ID_TO_ASPECT_RATIO_MAP.put(R.id.aspect_ratio_16_9, AspectRatio.RATIO_16_9);
    }

    // Possible values for this intent key: "backward" or "forward".
    private static final String INTENT_EXTRA_CAMERA_DIRECTION = "camera_direction";
    // Possible values for this intent key: "switch_test_case", "preview_test_case" or
    // "default_test_case".
    private static final String INTENT_EXTRA_E2E_TEST_CASE = "e2e_test_case";
    // Launch the activity with the specified video quality.
    private static final String INTENT_EXTRA_VIDEO_QUALITY = "video_quality";
    // Launch the activity with the view finder position log into a text file.
    private static final String INTENT_EXTRA_LOG_VIEWFINDER_POSITION = "log_view_finder_position";
    // Launch the activity with the specified video mirror mode.
    private static final String INTENT_EXTRA_VIDEO_MIRROR_MODE = "video_mirror_mode";
    // Launch the activity with the specified target FPS for Preview and VideoCapture (int extra,
    // e.g. adb shell am start --ei target_fps 30; values other than 15, 30 or 60 are ignored).
    // It requests [fps, fps]; the camera may pick the closest supported range; the logged
    // ae_fps_range shows the applied range.
    private static final String INTENT_EXTRA_TARGET_FPS = "target_fps";
    // Launch the activity logging one AvSyncCaptureResult line per frame under the CameraXAvSync
    // tag when true (boolean extra, e.g. adb shell am start --ez log_capture_results true).
    private static final String INTENT_EXTRA_LOG_CAPTURE_RESULTS = "log_capture_results";

    // Launch the activity with the specified target aspect ratio.
    public static final String INTENT_EXTRA_TARGET_ASPECT_RATIO = "target_aspect_ratio";

    // Launch the activity with the specified scale type. The default value is FILL_CENTER.
    public static final String INTENT_EXTRA_SCALE_TYPE = "scale_type";
    public static final int INTENT_EXTRA_FILL_CENTER = 1;
    public static final int INTENT_EXTRA_FIT_CENTER = 4;

    // Launch the activity with the specified camera id.
    @VisibleForTesting
    public static final String INTENT_EXTRA_CAMERA_ID = "camera_id";
    // Launch the activity with the specified use case combination.
    @VisibleForTesting
    public static final String INTENT_EXTRA_USE_CASE_COMBINATION = "use_case_combination";
    @VisibleForTesting
    // Sets this bit to bind Preview when using INTENT_EXTRA_USE_CASE_COMBINATION
    public static final int BIND_PREVIEW = 0x1;
    @VisibleForTesting
    // Sets this bit to bind ImageCapture when using INTENT_EXTRA_USE_CASE_COMBINATION
    public static final int BIND_IMAGE_CAPTURE = 0x2;
    @VisibleForTesting
    // Sets this bit to bind VideoCapture when using INTENT_EXTRA_USE_CASE_COMBINATION
    public static final int BIND_VIDEO_CAPTURE = 0x4;
    @VisibleForTesting
    // Sets this bit to bind ImageAnalysis when using INTENT_EXTRA_USE_CASE_COMBINATION
    public static final int BIND_IMAGE_ANALYSIS = 0x8;
    // Launch the activity with the specified stream sharing force enable settings. Note that
    // StreamSharing will only take effect when both Preview and VideoCapture are bound.
    @VisibleForTesting
    public static final String INTENT_EXTRA_FORCE_ENABLE_STREAM_SHARING =
            "force_enable_stream_sharing";
    // Launch the activity with the specified audio source (MediaRecorder.AudioSource / AudioSpec
    // value, e.g. MIC = 1, CAMCORDER = 5; unsupported values keep the Recorder default).
    @VisibleForTesting
    public static final String INTENT_EXTRA_AUDIO_SOURCE = "audio_source";
    // Launch the activity with the specified target audio channel count (>= 1, e.g. 1 = mono,
    // 2 = stereo; invalid values keep the Recorder default).
    @VisibleForTesting
    public static final String INTENT_EXTRA_AUDIO_CHANNEL_COUNT = "audio_channel_count";
    // Launch the activity with ultra high resolution capture enabled.
    @VisibleForTesting
    public static final String INTENT_EXTRA_ULTRA_HIGH_RESOLUTION_CAPTURE =
            "ultra_high_resolution_capture";

    private final AtomicLong mImageAnalysisFrameCount = new AtomicLong(0);
    private final AtomicInteger mCaptureFrameCount = new AtomicInteger(0);
    private final AtomicLong mLastFrameNumber = new AtomicLong(-1);
    private long mLastFpsTime = 0;
    private int mLastCaptureFrameCount = 0;
    // Set from INTENT_EXTRA_LOG_CAPTURE_RESULTS on the main thread, read on the CameraX callback
    // executor.
    private volatile boolean mLogCaptureResults = false;

    private final CameraCaptureSession.CaptureCallback mCaptureCallback =
            new CameraCaptureSession.CaptureCallback() {
                @Override
                public void onCaptureCompleted(
                        @NonNull CameraCaptureSession session,
                        @NonNull CaptureRequest request,
                        @NonNull TotalCaptureResult result) {
                    long currentFrame = result.getFrameNumber();
                    // Skip consecutive duplicate results for the same frame number.
                    if (mLastFrameNumber.getAndSet(currentFrame) != currentFrame) {
                        mCaptureFrameCount.incrementAndGet();
                        if (mLogCaptureResults) {
                            logCaptureResult(result, currentFrame);
                        }
                    }
                }
            };

    private final AtomicLong mPreviewFrameCount = new AtomicLong(0);
    // Automatically stops the video recording when this length value is set to be non-zero and
    // video length reaches the length in ms.
    private long mVideoCaptureAutoStopLength = 0;
    final MutableLiveData<String> mImageAnalysisResult = new MutableLiveData<>();
    private String mLastImageAnalysisText = "";
    private String mLastVideoStatsText = "";
    private double mLastCaptureFps = 0.0;
    private final Handler mFpsHandler = new Handler(Looper.getMainLooper());
    private final Runnable mFpsRunnable = new Runnable() {
        @Override
        public void run() {
            long currentTime = SystemClock.elapsedRealtime();
            int currentFrameCount = mCaptureFrameCount.get();
            if (mLastFpsTime > 0) {
                long timeDiff = currentTime - mLastFpsTime;
                int frameDiff = currentFrameCount - mLastCaptureFrameCount;
                mLastCaptureFps = frameDiff * 1000.0 / timeDiff;
            }
            mLastFpsTime = currentTime;
            mLastCaptureFrameCount = currentFrameCount;

            updateTextView();
            mFpsHandler.postDelayed(this, 1000);
        }
    };

    private void updateTextView() {
        String fpsText = String.format(java.util.Locale.US, "Capture FPS: %.2f", mLastCaptureFps);

        // Update the main textView
        String text = "";
        if (mAnalysisToggle != null && mAnalysisToggle.isChecked()
                && !mLastImageAnalysisText.isEmpty()) {
            text += mLastImageAnalysisText + "\n";
        }
        text += fpsText;
        if (mTextView != null) {
            mTextView.setText(text);
            mTextView.setVisibility(View.VISIBLE);
        }

        // Update the video stats textView if video is active (since it overlaps mTextView)
        if (mVideoToggle != null && mVideoToggle.isChecked() && mRecordUi != null) {
            String videoText = mLastVideoStatsText;
            if (!videoText.isEmpty()) {
                videoText += "\n";
            }
            videoText += fpsText;
            mRecordUi.getTextStats().setText(videoText);
        }
    }
    private static final String BACKWARD = "BACKWARD";
    private static final String SWITCH_TEST_CASE = "switch_test_case";
    private static final String PREVIEW_TEST_CASE = "preview_test_case";

    /** Represents screen flash is set and fully supported (non-legacy device) */
    private static final String DESCRIPTION_FLASH_MODE_SCREEN = "FLASH_MODE_SCREEN";
    /** Represents screen flash is set, but not supported due to being legacy device */
    private static final String DESCRIPTION_SCREEN_FLASH_NOT_SUPPORTED_LEGACY =
            "SCREEN_FLASH_NOT_SUPPORTED_LEGACY";
    /** Represents the lack of physical flash unit for current camera */
    private static final String DESCRIPTION_FLASH_UNIT_NOT_AVAILABLE = "FLASH_UNIT_NOT_AVAILABLE";
    /** Represents current (if any) flash mode not being supported */
    private static final String DESCRIPTION_FLASH_MODE_NOT_SUPPORTED = "FLASH_MODE_NOT_SUPPORTED";
    private static final Quality QUALITY_AUTO = null;

    // The target aspect ratio of Preview and ImageCapture. It can be adjusted by setting
    // INTENT_EXTRA_TARGET_ASPECT_RATIO for the e2e testing.
    private int mTargetAspectRatio = AspectRatio.RATIO_DEFAULT;
    private Recording mActiveRecording;
    /** The camera to use */
    private final CameraSwitcher mCameraSwitcher = new CameraSwitcher();
    private CameraSelector mCurrentCameraSelector = mCameraSwitcher.getCurrentSelector();
    ProcessCameraProvider mCameraProvider;
    private CameraXViewModel.CameraProviderResult mCameraProviderResult;

    // TODO: Move the analysis processing, capture processing to separate threads, so
    // there is smaller impact on the preview.
    View mViewFinder;
    private List<UseCase> mUseCases;
    ExecutorService mFileWriterExecutorService;
    ExecutorService mImageCaptureExecutorService;
    private VideoCapture<Recorder> mVideoCapture;
    private Recorder mRecorder;
    Camera mCamera;

    private ToggleButton mVideoToggle;
    private ToggleButton mPhotoToggle;
    private ToggleButton mAnalysisToggle;
    private ToggleButton mPreviewToggle;

    private Button mTakePicture;
    private ImageButton mCameraDirectionButton;
    private ImageButton mCameraIterateButton;
    private ImageButton mFlashButton;
    private ScreenFlashView mScreenFlashView;
    private TextView mTextView;
    private ImageButton mTorchButton;
    private TextView mTorchStrengthText;
    private SeekBar mTorchStrengthSeekBar;
    private ToggleButton mCaptureQualityToggle;
    private Button mPlusEV;
    private Button mDecEV;
    private ToggleButton mZslToggle;
    private TextView mZoomRatioLabel;
    private SeekBar mZoomSeekBar;
    private Button mZoomIn2XToggle;
    private Button mZoomResetToggle;
    private Button mButtonImageOutputFormat;
    private MirrorModeButton mMirrorButton;
    private Toast mEvToast = null;
    private Toast mPSToast = null;
    private ToggleButton mPreviewStabilizationToggle;
    private ToggleButton mLowLightBoostToggle;

    private OpenGLRenderer mPreviewRenderer;
    private DisplayManager.DisplayListener mDisplayListener;
    private @Nullable CameraPresenceListener mCameraPresenceListener;
    private RecordUi mRecordUi;
    private DynamicRangeUi mDynamicRangeUi;
    private Quality mVideoQuality;
    private boolean mAudioMuted = false;

    @SuppressLint("RestrictedApiAndroidX")
    @AudioSpec.Source
    private int mAudioSource = AudioSpec.SOURCE_UNSPECIFIED;

    private int mTargetAudioChannelCount = 0;
    private int mTargetAudioSampleRate = AUDIO_SAMPLE_RATE_UNSPECIFIED;
    private DynamicRange mDynamicRange = DynamicRange.SDR;
    private @ImageCapture.OutputFormat int mImageOutputFormat = OUTPUT_FORMAT_JPEG;
    private final Set<DynamicRange> mSelectableDynamicRanges = new HashSet<>();
    private int mMirrorMode = MIRROR_MODE_ON_FRONT_ONLY;
    private boolean mIsPreviewStabilizationOn = false;
    private Range<Integer> mFpsRange = FPS_UNSPECIFIED;
    private boolean mForceEnableStreamSharing;
    private boolean mDisableViewPort = true;
    private boolean mEnableTorchAsFlash;
    private boolean mAutoRotationEnabled = true;
    private boolean mTapToFocusAeAwbLockEnabled = false;
    private boolean mEnableUltraHighResolutionCapture = false;

    private SessionMediaUriSet mSessionImagesUriSet = new SessionMediaUriSet();
    private SessionMediaUriSet mSessionVideosUriSet = new SessionMediaUriSet();

    // Analyzer to be used with ImageAnalysis.
    private final ImageAnalysis.Analyzer mAnalyzer = new ImageAnalysis.Analyzer() {
        @Override
        public void analyze(@NonNull ImageProxy image) {
            // Since we set the callback handler to a main thread handler, we can call
            // setValue() here. If we weren't on the main thread, we would have to call
            // postValue() instead.
            mImageAnalysisResult.setValue(
                    Long.toString(image.getImageInfo().getTimestamp()));
            if (mImageAnalysisFrameCount.get() >= FRAMES_UNTIL_IMAGE_ANALYSIS_IS_READY) {
                mAnalysisIdlingLatch.countDown();
            }
            image.close();
        }
    };

    private final FutureCallback<Integer> mEVFutureCallback = new FutureCallback<Integer>() {

        @Override
        public void onSuccess(@Nullable Integer result) {
            if (result == null) {
                return;
            }
            CameraInfo cameraInfo = getCameraInfo();
            if (cameraInfo != null) {
                ExposureState exposureState = cameraInfo.getExposureState();
                float ev = result * exposureState.getExposureCompensationStep().floatValue();
                Log.d(TAG, "success new EV: " + ev);
                showEVToast(String.format("EV: %.2f", ev));
            }
        }

        @Override
        public void onFailure(@NonNull Throwable t) {
            Log.d(TAG, "failed " + t);
            showEVToast("Fail to set EV");
        }
    };

    // Listener that handles all ToggleButton events.
    private final CompoundButton.OnCheckedChangeListener mOnCheckedChangeListener =
            (compoundButton, isChecked) -> tryBindUseCases();

    private final Consumer<Long> mFrameUpdateListener = timestamp -> {
        if (mPreviewFrameCount.getAndIncrement() >= FRAMES_UNTIL_VIEW_IS_READY) {
            this.mViewIdlingLatch.countDown();
        } else {
            Log.d(TAG, mPreviewFrameCount.get() + " frames counted on preview.");
        }
    };

    private static final int FRAMES_UNTIL_VIEW_IS_READY = 5;
    private static final int FRAMES_UNTIL_IMAGE_ANALYSIS_IS_READY = 5;
    private final @NonNull CountDownLatch mInitializationIdlingLatch = new CountDownLatch(1);
    private volatile @NonNull CountDownLatch mViewIdlingLatch = new CountDownLatch(0);
    private volatile @NonNull CountDownLatch mAnalysisIdlingLatch = new CountDownLatch(0);
    private volatile @NonNull CountDownLatch mImageSavedIdlingLatch = new CountDownLatch(0);
    private volatile @NonNull CountDownLatch mVideoSavedIdlingLatch = new CountDownLatch(0);

    /**
     * Saves the error message of the last take picture action if any error occurs. This will be
     * null which means no error occurs.
     */
    private volatile @Nullable String mLastTakePictureErrorMessage = null;

    /**
     * Saves the error message of the last video recording action if any error occurs. This will be
     * null which means no error occurs.
     */
    private volatile @Nullable String mLastVideoRecordingErrorMessage = null;

    /**
     * Retrieve idling resource that waits for initialization to finish.
     */
    @VisibleForTesting
    public @NonNull CountDownLatch getInitializationIdlingLatch() {
        return mInitializationIdlingLatch;
    }

    /**
     * Returns the result of CameraX initialization.
     *
     * <p>This will only be set after initialization has finished, which will occur once
     * {@link #getInitializationIdlingLatch()} is idle.
     *
     * <p>Should only be called on the main thread.
     */
    @VisibleForTesting
    @MainThread
    public CameraXViewModel.@Nullable CameraProviderResult getCameraProviderResult() {
        return mCameraProviderResult;
    }

    /**
     * Retrieve idling resource that waits for view to display frames before proceeding.
     */
    @VisibleForTesting
    public @NonNull CountDownLatch resetViewIdlingLatch() {
        mPreviewFrameCount.set(0);
        mViewIdlingLatch = new CountDownLatch(1);
        return mViewIdlingLatch;
    }

    /**
     * Retrieve idling resource that waits for ImageAnalysis to receive images.
     */
    @VisibleForTesting
    public @NonNull CountDownLatch resetAnalysisIdlingLatch() {
        mImageAnalysisFrameCount.set(0);
        mAnalysisIdlingLatch = new CountDownLatch(1);
        return mAnalysisIdlingLatch;
    }

    /**
     * Retrieve idling resource that waits for VideoCapture to record a video.
     */
    @VisibleForTesting
    public @NonNull CountDownLatch resetVideoSavedIdlingLatch() {
        mVideoSavedIdlingLatch = new CountDownLatch(1);
        return mVideoSavedIdlingLatch;
    }

    /**
     * Delete images that were taking during this session so far.
     * May leak images if pending captures not completed.
     */
    @VisibleForTesting
    public @NonNull CountDownLatch resetImageSavedIdlingLatch(int count) {
        mImageSavedIdlingLatch = new CountDownLatch(count);
        return mImageSavedIdlingLatch;
    }

    public void deleteSessionImages() {
        mSessionImagesUriSet.deleteAllUris();
    }

    /**
     * Delete videos that were taking during this session so far.
     */
    @VisibleForTesting
    public void deleteSessionVideos() {
        mSessionVideosUriSet.deleteAllUris();
    }

    @OptIn(markerClass = androidx.camera.core.ExperimentalZeroShutterLag.class)
    @ImageCapture.CaptureMode
    int getCaptureMode() {
        if (mZslToggle.isChecked()) {
            return ImageCapture.CAPTURE_MODE_ZERO_SHUTTER_LAG;
        } else {
            return mCaptureQualityToggle.isChecked() ? ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY :
                    ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY;
        }
    }

    /** Returns whether any kind of flash (physical/screen) is available */
    private boolean isFlashAvailable() {
        return isFlashUnitAvailable() || isScreenFlashAvailable();
    }

    /** Returns whether physical flash unit is available */
    private boolean isFlashUnitAvailable() {
        CameraInfo cameraInfo = getCameraInfo();
        return mPhotoToggle.isChecked() && cameraInfo != null && cameraInfo.hasFlashUnit();
    }

    /** Returns whether screen flash is available */
    private boolean isScreenFlashAvailable() {
        return mPhotoToggle.isChecked() && isFrontCamera();
    }

    @SuppressLint("RestrictedApiAndroidX")
    private boolean isFlashTestSupported(@ImageCapture.FlashMode int flashMode) {
        switch (flashMode) {
            case FLASH_MODE_OFF:
                return false;
            case FLASH_MODE_AUTO:
                CameraInfo cameraInfo = getCameraInfo();
                if (cameraInfo instanceof CameraInfoInternal) {

                    Quirks deviceQuirks = DeviceQuirks.getAll();
                    Quirks cameraQuirks = ((CameraInfoInternal) cameraInfo).getCameraQuirks();

                    if (deviceQuirks.contains(CrashWhenTakingPhotoWithAutoFlashAEModeQuirk.class)
                            || cameraQuirks.contains(ImageCaptureFailWithAutoFlashQuirk.class)
                            || cameraQuirks.contains(ImageCaptureFlashNotFireQuirk.class)) {

                        Toast.makeText(this, DESCRIPTION_FLASH_MODE_NOT_SUPPORTED,
                                Toast.LENGTH_SHORT).show();
                        return false;
                    }
                }
                break;
            default: // fall out
        }
        return true;
    }

    private boolean isExposureCompensationSupported() {
        CameraInfo cameraInfo = getCameraInfo();
        return cameraInfo != null
                && cameraInfo.getExposureState().isExposureCompensationSupported();
    }

    private void setUpFlashButton() {
        mFlashButton.setOnClickListener(v -> {
            @ImageCapture.FlashMode int flashMode = getImageCapture().getFlashMode();

            if (flashMode == FLASH_MODE_OFF) {
                if (isFlashUnitAvailable()) {
                    getImageCapture().setFlashMode(FLASH_MODE_AUTO);
                } else if (isScreenFlashAvailable()) {
                    setUpScreenFlash();
                } else {
                    Log.e(TAG,
                            "Flash button clicked despite lack of both physical and screen flash");
                }
            } else if (flashMode == FLASH_MODE_AUTO) {
                getImageCapture().setFlashMode(FLASH_MODE_ON);
            } else if (flashMode == FLASH_MODE_ON) {
                if (!isScreenFlashAvailable()) {
                    getImageCapture().setFlashMode(FLASH_MODE_OFF);
                } else {
                    setUpScreenFlash();
                }
            } else if (flashMode == FLASH_MODE_SCREEN) {
                getImageCapture().setFlashMode(FLASH_MODE_OFF);
            }
            updateButtonsUi();
        });
    }

    private void setUpScreenFlash() {
        if (!isFrontCamera()) {
            return;
        }

        mScreenFlashView.setScreenFlashWindow(getWindow());
        getImageCapture().setScreenFlash(
                mScreenFlashView.getScreenFlash());
        getImageCapture().setFlashMode(FLASH_MODE_SCREEN);
    }

    @SuppressLint("MissingPermission")
    @OptIn(markerClass = ExperimentalPersistentRecording.class)
    private void setUpRecordButton() {
        mRecordUi.getButtonRecord().setOnClickListener((view) -> {
            RecordUi.State state = mRecordUi.getState();
            switch (state) {
                case IDLE:
                    final PendingRecording pendingRecording;
                    String fileName = "video_" + System.currentTimeMillis();
                    String extension = "mp4";
                    if (canDeviceWriteToMediaStore()) {
                        // Use MediaStoreOutputOptions for public share media storage.
                        pendingRecording = getVideoCapture().getOutput().prepareRecording(
                                this,
                                generateVideoMediaStoreOptions(getContentResolver(), fileName));
                    } else {
                        // Use FileOutputOption for devices in MediaStoreVideoCannotWrite Quirk.
                        pendingRecording = getVideoCapture().getOutput().prepareRecording(
                                this, generateVideoFileOutputOptions(fileName, extension));
                    }

                    if (isPersistentRecordingEnabled()) {
                        pendingRecording.asPersistentRecording();
                    }
                    mActiveRecording = pendingRecording
                            .withAudioEnabled(mAudioMuted)
                            .start(ContextCompat.getMainExecutor(CameraXActivity.this),
                                    mVideoRecordEventListener);
                    mRecordUi.setState(RecordUi.State.RECORDING);
                    break;
                case RECORDING:
                case PAUSED:
                    mActiveRecording.stop();
                    mActiveRecording = null;
                    mRecordUi.setState(RecordUi.State.STOPPING);
                    break;
                case STOPPING:
                    // Record button should be disabled.
                default:
                    throw new IllegalStateException(
                            "Unexpected state when click record button: " + state);
            }
        });

        mRecordUi.getButtonPause().setOnClickListener(view -> {
            RecordUi.State state = mRecordUi.getState();
            switch (state) {
                case RECORDING:
                    mActiveRecording.pause();
                    mRecordUi.setState(RecordUi.State.PAUSED);
                    break;
                case PAUSED:
                    mActiveRecording.resume();
                    mRecordUi.setState(RecordUi.State.RECORDING);
                    break;
                case IDLE:
                case STOPPING:
                    // Pause button should be invisible.
                default:
                    throw new IllegalStateException(
                            "Unexpected state when click pause button: " + state);
            }
        });

        // Final reference to this record UI
        mRecordUi.getButtonQuality().setText(getQualityIconName(mVideoQuality));
        mRecordUi.getButtonQuality().setOnClickListener(view -> {
            PopupMenu popup = new PopupMenu(this, view);
            Menu menu = popup.getMenu();

            // Add Auto item
            final int groupId = Menu.NONE;
            final int autoOrder = 0;
            final int autoMenuId = qualityToItemId(QUALITY_AUTO);
            menu.add(groupId, autoMenuId, autoOrder, getQualityMenuItemName(QUALITY_AUTO));
            if (mVideoQuality == QUALITY_AUTO) {
                menu.findItem(autoMenuId).setChecked(true);
            }

            // Add device supported qualities
            VideoCapabilities videoCapabilities = Recorder.getVideoCapabilities(
                    mCamera.getCameraInfo());
            List<Quality> supportedQualities = videoCapabilities.getSupportedQualities(
                    mDynamicRange);
            // supportedQualities has been sorted by descending order.
            for (int i = 0; i < supportedQualities.size(); i++) {
                Quality quality = supportedQualities.get(i);
                int itemId = qualityToItemId(quality);
                menu.add(groupId, itemId, autoOrder + 1 + i, getQualityMenuItemName(quality));
                if (mVideoQuality == quality) {
                    menu.findItem(itemId).setChecked(true);
                }

            }
            // Make menu single checkable
            menu.setGroupCheckable(groupId, true, true);

            popup.setOnMenuItemClickListener(item -> {
                Quality quality = itemIdToQuality(item.getItemId());
                if (quality != mVideoQuality) {
                    mVideoQuality = quality;
                    mRecordUi.getButtonQuality().setText(getQualityIconName(mVideoQuality));
                    // Quality changed, rebind UseCases
                    tryBindUseCases();
                }
                return true;
            });

            popup.show();
        });

        Runnable buttonMuteUpdater = () -> mRecordUi.getButtonMute().setImageResource(
                mAudioMuted ? R.drawable.ic_mic_off : R.drawable.ic_mic_on);
        buttonMuteUpdater.run();
        mRecordUi.getButtonMute().setOnClickListener(view -> {
            mAudioMuted = !mAudioMuted;
            if (mActiveRecording != null) {
                mActiveRecording.mute(mAudioMuted);
            }
            buttonMuteUpdater.run();
        });
    }

    private void setUpDynamicRangeButton() {
        mDynamicRangeUi.setDisplayedDynamicRange(mDynamicRange);
        mDynamicRangeUi.getButton().setOnClickListener(view -> {
            PopupMenu popup = new PopupMenu(this, view);
            Menu menu = popup.getMenu();

            final int groupId = Menu.NONE;
            for (DynamicRange dynamicRange : mSelectableDynamicRanges) {
                int itemId = dynamicRangeToItemId(dynamicRange);
                menu.add(groupId, itemId, itemId, getDynamicRangeMenuItemName(dynamicRange));
                if (Objects.equals(dynamicRange, mDynamicRange)) {
                    // Apply the checked item for the selected dynamic range to the menu.
                    menu.findItem(itemId).setChecked(true);
                }
            }

            // Make menu single checkable
            menu.setGroupCheckable(groupId, true, true);

            popup.setOnMenuItemClickListener(item -> {
                DynamicRange dynamicRange = itemIdToDynamicRange(item.getItemId());
                if (!Objects.equals(dynamicRange, mDynamicRange)) {
                    setSelectedDynamicRange(dynamicRange);
                    // Dynamic range changed, rebind UseCases
                    tryBindUseCases();
                }
                return true;
            });

            popup.show();
        });
    }

    private void setUpImageOutputFormatButton() {
        mButtonImageOutputFormat.setText(getImageOutputFormatIconName(mImageOutputFormat));
        mButtonImageOutputFormat.setOnClickListener(view -> {
            PopupMenu popup = new PopupMenu(this, view);
            Menu menu = popup.getMenu();
            final int groupId = Menu.NONE;

            // Add device supported output formats.
            ImageCaptureCapabilities capabilities = getImageCaptureCapabilities(
                    mCamera.getCameraInfo());
            Set<Integer> supportedOutputFormats = capabilities.getSupportedOutputFormats();
            for (int supportedOutputFormat : supportedOutputFormats) {
                // Add output format item to menu.
                final int menuItemId = imageOutputFormatToItemId(supportedOutputFormat);
                final int order = menu.size();
                final String menuItemName = getImageOutputFormatMenuItemName(supportedOutputFormat);

                menu.add(groupId, menuItemId, order, menuItemName);
                if (mImageOutputFormat == supportedOutputFormat) {
                    menu.findItem(menuItemId).setChecked(true);
                }
            }

            // Make menu single checkable.
            menu.setGroupCheckable(groupId, true, true);

            // Set item click listener.
            popup.setOnMenuItemClickListener(item -> {
                int outputFormat = itemIdToImageOutputFormat(item.getItemId());
                if (outputFormat != mImageOutputFormat) {
                    mImageOutputFormat = outputFormat;
                    final String newIconName = getImageOutputFormatIconName(mImageOutputFormat);
                    mButtonImageOutputFormat.setText(newIconName);

                    // Output format changed, rebind UseCases.
                    tryBindUseCases();
                }
                return true;
            });

            popup.show();
        });
    }

    private void setSelectedDynamicRange(@NonNull DynamicRange dynamicRange) {
        mDynamicRange = dynamicRange;
        if (Build.VERSION.SDK_INT >= 26) {
            updateWindowColorMode();
        }
        mDynamicRangeUi.setDisplayedDynamicRange(mDynamicRange);
    }

    @RequiresApi(26)
    private void updateWindowColorMode() {
        int colorMode = ActivityInfo.COLOR_MODE_DEFAULT;
        if (!Objects.equals(mDynamicRange, DynamicRange.SDR)) {
            colorMode = ActivityInfo.COLOR_MODE_HDR;
        }
        Api26Impl.setColorMode(requireNonNull(getWindow()), colorMode);
    }

    private static boolean hasTenBitDynamicRange(@NonNull Set<DynamicRange> dynamicRanges) {
        for (DynamicRange dynamicRange : dynamicRanges) {
            if (dynamicRange.getBitDepth() == DynamicRange.BIT_DEPTH_10_BIT) {
                return true;
            }
        }
        return false;
    }

    private final Consumer<VideoRecordEvent> mVideoRecordEventListener = event -> {
        updateRecordingStats(event.getRecordingStats());

        if (event instanceof VideoRecordEvent.Finalize) {
            VideoRecordEvent.Finalize finalize = (VideoRecordEvent.Finalize) event;

            int errorCode = finalize.getError();
            mLastVideoRecordingErrorMessage = getVideoRecordingErrorMessage(errorCode);

            switch (errorCode) {
                case ERROR_NONE:
                case ERROR_FILE_SIZE_LIMIT_REACHED:
                case ERROR_DURATION_LIMIT_REACHED:
                case ERROR_INSUFFICIENT_STORAGE:
                case ERROR_SOURCE_INACTIVE:
                    Uri uri = finalize.getOutputResults().getOutputUri();
                    OutputOptions outputOptions = finalize.getOutputOptions();
                    if (!(outputOptions instanceof MediaStoreOutputOptions
                            || outputOptions instanceof FileOutputOptions)) {
                        throw new AssertionError("Unknown or unsupported OutputOptions type: "
                                + outputOptions.getClass().getSimpleName());
                    }

                    if (uri.equals(Uri.EMPTY)) {
                        if (errorCode == ERROR_NONE) {
                            throw new AssertionError("Uri is EMPTY but Error Code is ERROR_NONE");
                        }
                        // Decrement mVideoSavedIdlingResource to make the tests be terminated
                        // ASAP. The tests should check whether the video recording message is
                        // null to determine whether the video is recorded successfully or saved
                        // under some specific conditions.
                        mVideoSavedIdlingLatch.countDown();
                        break;
                    }

                    String msg;
                    String videoFilePath;
                    if (outputOptions instanceof MediaStoreOutputOptions) {
                        msg = "Saved uri " + uri;
                        videoFilePath = getAbsolutePathFromUri(
                                getApplicationContext().getContentResolver(),
                                uri
                        );
                        updateVideoSavedSessionData(uri);
                    } else {
                        videoFilePath = ((FileOutputOptions) outputOptions).getFile().getPath();
                        MediaScannerConnection.scanFile(this,
                                new String[]{videoFilePath}, null,
                                (path, uri1) -> {
                                    Log.i(TAG, "Scanned " + path + " -> uri= " + uri1);
                                    updateVideoSavedSessionData(Objects.requireNonNull(uri1));
                                });
                        msg = "Saved file " + videoFilePath;
                    }

                    // The video file path is used in tracing e2e test log. Don't remove it.
                    Log.d(TAG, "Saved video file: " + videoFilePath);

                    if (finalize.getError() != ERROR_NONE) {
                        msg += " with code (" + errorCode + ")";
                    }
                    Log.d(TAG, msg, finalize.getCause());
                    Toast.makeText(CameraXActivity.this, msg, Toast.LENGTH_LONG).show();
                    break;
                default:
                    String errMsg = "Video capture failed by (" + errorCode + "): "
                            + finalize.getCause();
                    Log.e(TAG, errMsg, finalize.getCause());
                    Toast.makeText(CameraXActivity.this, errMsg, Toast.LENGTH_LONG).show();
                    // Decrement mVideoSavedIdlingLatch so that the tests fail with the recording
                    // error message ASAP instead of waiting for the latch to time out.
                    mVideoSavedIdlingLatch.countDown();
            }
            mRecordUi.setState(RecordUi.State.IDLE);
        }
    };

    private void updateVideoSavedSessionData(@NonNull Uri uri) {
        if (mSessionVideosUriSet != null) {
            mSessionVideosUriSet.add(uri);
        }

        mVideoSavedIdlingLatch.countDown();
    }

    private void updateRecordingStats(@NonNull RecordingStats stats) {
        double durationMs = TimeUnit.NANOSECONDS.toMillis(stats.getRecordedDurationNanos());
        // Show megabytes in International System of Units (SI)
        double sizeMb = stats.getNumBytesRecorded() / (1000d * 1000d);
        mLastVideoStatsText = String.format(java.util.Locale.US, "%.2f sec\n%.2f MB",
                durationMs / 1000d, sizeMb);
        updateTextView();

        if (mVideoCaptureAutoStopLength > 0 && durationMs >= mVideoCaptureAutoStopLength
                && mRecordUi.getState() == RecordUi.State.RECORDING) {
            mRecordUi.getButtonRecord().callOnClick();
        }
    }

    private void setUpTakePictureButton() {
        mTakePicture.setOnClickListener(
                new View.OnClickListener() {
                    @Override
                    public void onClick(View view) {
                        final long startCaptureTime = SystemClock.elapsedRealtime();
                        final CountDownLatch imageSavedLatch = mImageSavedIdlingLatch;

                        ImageCapture.OnImageSavedCallback callback = new ImageCapture
                                .OnImageSavedCallback() {
                            @Override
                            public void onImageSaved(
                                    ImageCapture.@NonNull OutputFileResults
                                            outputFileResults) {
                                try {
                                    Uri savedUri = outputFileResults.getSavedUri();
                                    Log.d(TAG, "Saved image to " + savedUri);
                                    if (mSessionImagesUriSet != null && savedUri != null) {
                                        mSessionImagesUriSet.add(savedUri);
                                    }

                                    long duration =
                                            SystemClock.elapsedRealtime() - startCaptureTime;
                                    Size size = mEnableUltraHighResolutionCapture
                                            ? getImageDimensions(savedUri) : null;
                                    String message = size != null
                                            ? "Image captured: " + size + " in " + duration + " ms"
                                            : "Image captured in " + duration + " ms";
                                    Log.d(TAG, message);
                                    runOnUiThread(() -> Toast.makeText(CameraXActivity.this,
                                            message,
                                            Toast.LENGTH_SHORT).show());
                                } finally {
                                    // Count down only after recording the URI so test teardown
                                    // deletes every captured image deterministically.
                                    imageSavedLatch.countDown();
                                }
                            }

                            @Override
                            public void onError(
                                    @NonNull ImageCaptureException exception) {
                                try {
                                    Log.e(TAG, "Failed to save image.", exception);

                                    mLastTakePictureErrorMessage =
                                            getImageCaptureErrorMessage(exception);
                                } finally {
                                    imageSavedLatch.countDown();
                                }
                            }
                        };

                        if (mImageOutputFormat == OUTPUT_FORMAT_RAW_JPEG) {
                            ImageCapture.OutputFileOptions rawOutputFileOptions =
                                    createOutputFileOptions(OUTPUT_FORMAT_RAW);
                            ImageCapture.OutputFileOptions jpegOutputFileOptions =
                                    createOutputFileOptions(OUTPUT_FORMAT_JPEG);
                            getImageCapture().takePicture(
                                    rawOutputFileOptions,
                                    jpegOutputFileOptions,
                                    mImageCaptureExecutorService,
                                    callback);
                        } else {
                            ImageCapture.OutputFileOptions outputFileOptions =
                                    createOutputFileOptions(mImageOutputFormat);
                            getImageCapture().takePicture(
                                    outputFileOptions,
                                    mImageCaptureExecutorService,
                                    callback);
                        }
                    }
                });
    }

    @SuppressLint("RestrictedApiAndroidX")
    private @Nullable Size getImageDimensions(@Nullable Uri uri) {
        if (uri == null) {
            return null;
        }
        try (InputStream is = getContentResolver().openInputStream(uri)) {
            if (is != null) {
                Exif exif = Exif.createFromInputStream(is);
                if (exif.getWidth() > 0 && exif.getHeight() > 0) {
                    return new Size(exif.getWidth(), exif.getHeight());
                }
            }
        } catch (IOException e) {
            Log.e(TAG, "Failed to read image dimensions for: " + uri, e);
        }
        return null;
    }

    @SuppressLint("RestrictedApiAndroidX")
    private ImageCapture.@NonNull OutputFileOptions createOutputFileOptions(
            @ImageCapture.OutputFormat int imageOutputFormat) {
        Format formatter = new SimpleDateFormat("yyyy-MM-dd-HH-mm-ss-SSS",
                Locale.US);

        String suffix = "";
        String mimetype = "";
        switch (imageOutputFormat) {
            case OUTPUT_FORMAT_RAW:
                suffix = ".dng";
                mimetype = "image/x-adobe-dng";
                break;
            case OUTPUT_FORMAT_JPEG_ULTRA_HDR:
            case OUTPUT_FORMAT_JPEG:
                suffix = ".jpg";
                mimetype = "image/jpeg";
                break;
        }
        String fileName = "CoreTestApp-" + formatter.format(
                Calendar.getInstance().getTime()) + suffix;

        ContentValues contentValues = new ContentValues();
        contentValues.put(MediaStore.MediaColumns.DISPLAY_NAME, fileName);
        contentValues.put(MediaStore.MediaColumns.MIME_TYPE, mimetype);
        return new ImageCapture.OutputFileOptions.Builder(
                getContentResolver(),
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                contentValues).build();
    }


    private String getImageCaptureErrorMessage(@NonNull ImageCaptureException exception) {
        String errorCodeString;
        int errorCode = exception.getImageCaptureError();

        switch (errorCode) {
            case ERROR_UNKNOWN:
                errorCodeString = "ImageCaptureErrorCode: ERROR_UNKNOWN";
                break;
            case ERROR_FILE_IO:
                errorCodeString = "ImageCaptureErrorCode: ERROR_FILE_IO";
                break;
            case ERROR_CAPTURE_FAILED:
                errorCodeString = "ImageCaptureErrorCode: ERROR_CAPTURE_FAILED";
                break;
            case ERROR_CAMERA_CLOSED:
                errorCodeString = "ImageCaptureErrorCode: ERROR_CAMERA_CLOSED";
                break;
            case ERROR_INVALID_CAMERA:
                errorCodeString = "ImageCaptureErrorCode: ERROR_INVALID_CAMERA";
                break;
            default:
                errorCodeString = "ImageCaptureErrorCode: " + errorCode;
                break;
        }

        return errorCodeString + ", Message: " + exception.getMessage() + ", Cause: "
                + exception.getCause();
    }

    @SuppressWarnings("ObjectToString")
    private void setUpCameraSwitchButton() {
        mCameraDirectionButton.setOnClickListener(
                v -> switchCamera(mCameraSwitcher.getNextLensFacingSelector()));
        mCameraIterateButton.setOnClickListener(
                v -> switchCamera(mCameraSwitcher.getNextSelector()));
    }

    @SuppressWarnings("ObjectToString") // Log.d with switchedCameraSelector
    private void switchCamera(@NonNull CameraSelector switchedCameraSelector) {
        Log.d(TAG,
                "Current camera selector: " + mCurrentCameraSelector + " Try next camera selector: "
                        + switchedCameraSelector);
        try {
            if (isUseCasesCombinationSupported(switchedCameraSelector, mUseCases)) {
                mCurrentCameraSelector = switchedCameraSelector;
                tryBindUseCases();
            } else {
                String msg = "Camera of the other lens facing can't support current use case "
                        + "combination.";
                Log.d(TAG, msg);
                Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
            }
        } catch (IllegalArgumentException e) {
            Toast.makeText(this, "Failed to switch Camera. Error:" + e.getMessage(),
                    Toast.LENGTH_SHORT).show();
        }
    }

    private boolean isUseCasesCombinationSupported(@NonNull CameraSelector cameraSelector,
            @NonNull List<UseCase> useCases) {
        if (mCameraProvider == null) {
            throw new IllegalStateException("Need to obtain mCameraProvider first!");
        }

        Camera targetCamera = mCameraProvider.bindToLifecycle(this, cameraSelector);
        return targetCamera.isUseCasesCombinationSupported(useCases.toArray(new UseCase[0]));
    }

    private void setUpTorchButton() {
        mTorchButton.setOnClickListener(v -> {
            requireNonNull(getCameraInfo());
            requireNonNull(getCameraControl());
            Integer torchState = getCameraInfo().getTorchState().getValue();
            boolean toggledState = !Objects.equals(torchState, TorchState.ON);
            Log.d(TAG, "Set camera torch: " + toggledState);
            ListenableFuture<Void> future = getCameraControl().enableTorch(toggledState);
            Futures.addCallback(future, new FutureCallback<Void>() {
                @Override
                public void onSuccess(@Nullable Void result) {
                }

                @Override
                public void onFailure(@NonNull Throwable t) {
                    throw new RuntimeException(t);
                }
            }, MoreExecutors.directExecutor());
        });
    }

    private void setUpEVButton() {
        mPlusEV.setOnClickListener(v -> {
            requireNonNull(getCameraInfo());
            requireNonNull(getCameraControl());

            ExposureState exposureState = getCameraInfo().getExposureState();
            Range<Integer> range = exposureState.getExposureCompensationRange();
            int ec = exposureState.getExposureCompensationIndex();

            if (range.contains(ec + 1)) {
                ListenableFuture<Integer> future =
                        getCameraControl().setExposureCompensationIndex(ec + 1);
                Futures.addCallback(future, mEVFutureCallback,
                        ContextCompat.getMainExecutor(this));
            } else {
                showEVToast(String.format("EV: %.2f", range.getUpper()
                        * exposureState.getExposureCompensationStep().floatValue()));
            }
        });

        mDecEV.setOnClickListener(v -> {
            requireNonNull(getCameraInfo());
            requireNonNull(getCameraControl());

            ExposureState exposureState = getCameraInfo().getExposureState();
            Range<Integer> range = exposureState.getExposureCompensationRange();
            int ec = exposureState.getExposureCompensationIndex();

            if (range.contains(ec - 1)) {
                ListenableFuture<Integer> future =
                        getCameraControl().setExposureCompensationIndex(ec - 1);
                Futures.addCallback(future, mEVFutureCallback,
                        ContextCompat.getMainExecutor(this));
            } else {
                showEVToast(String.format("EV: %.2f", range.getLower()
                        * exposureState.getExposureCompensationStep().floatValue()));
            }
        });
    }

    void showEVToast(String message) {
        if (mEvToast != null) {
            mEvToast.cancel();
        }
        mEvToast = Toast.makeText(getApplicationContext(), message, Toast.LENGTH_SHORT);
        mEvToast.show();
    }

    void showPreviewStabilizationToast(String message) {
        if (mPSToast != null) {
            mPSToast.cancel();
        }
        mPSToast = Toast.makeText(getApplicationContext(), message, Toast.LENGTH_SHORT);
        mPSToast.show();
    }

    private void updateAppUIForE2ETest() {
        Bundle bundle = getIntent().getExtras();
        if (bundle == null) {
            return;
        }

        String testCase = bundle.getString(INTENT_EXTRA_E2E_TEST_CASE);
        if (testCase == null) {
            return;
        }

        if (getSupportActionBar() != null) {
            getSupportActionBar().hide();
        }
        mCaptureQualityToggle.setVisibility(View.GONE);
        mZslToggle.setVisibility(View.GONE);
        mPlusEV.setVisibility(View.GONE);
        mDecEV.setVisibility(View.GONE);
        mZoomSeekBar.setVisibility(View.GONE);
        mZoomRatioLabel.setVisibility(View.GONE);
        mTextView.setVisibility(View.GONE);

        if (testCase.equals(PREVIEW_TEST_CASE) || testCase.equals(SWITCH_TEST_CASE)) {
            mTorchButton.setVisibility(View.GONE);
            mFlashButton.setVisibility(View.GONE);
            mTakePicture.setVisibility(View.GONE);
            mZoomIn2XToggle.setVisibility(View.GONE);
            mZoomResetToggle.setVisibility(View.GONE);
            mVideoToggle.setVisibility(View.GONE);
            mPhotoToggle.setVisibility(View.GONE);
            mPreviewToggle.setVisibility(View.GONE);
            mAnalysisToggle.setVisibility(View.GONE);
            mDynamicRangeUi.getButton().setVisibility(View.GONE);
            mButtonImageOutputFormat.setVisibility(View.GONE);
            mRecordUi.hideUi();
            mPreviewStabilizationToggle.setVisibility(View.GONE);
            mLowLightBoostToggle.setVisibility(View.GONE);
            if (!testCase.equals(SWITCH_TEST_CASE)) {
                mCameraDirectionButton.setVisibility(View.GONE);
                mCameraIterateButton.setVisibility(View.GONE);
            }
        }
    }

    private void updatePreviewRatioAndScaleTypeByIntent(ViewStub viewFinderStub) {
        Bundle bundle = this.getIntent().getExtras();
        if (bundle != null) {
            mTargetAspectRatio = bundle.getInt(INTENT_EXTRA_TARGET_ASPECT_RATIO,
                    AspectRatio.RATIO_DEFAULT);
            int scaleType = bundle.getInt(INTENT_EXTRA_SCALE_TYPE, INTENT_EXTRA_FILL_CENTER);
            if (scaleType == INTENT_EXTRA_FIT_CENTER) {
                // Scale the view according to the target aspect ratio, display size and device
                // orientation, so preview can be entirely contained within the view.
                DisplayMetrics displayMetrics = getResources().getDisplayMetrics();
                Rational ratio = (mTargetAspectRatio == AspectRatio.RATIO_16_9)
                        ? AspectRatioUtil.ASPECT_RATIO_16_9 : AspectRatioUtil.ASPECT_RATIO_4_3;
                int orientation = getResources().getConfiguration().orientation;
                ViewGroup.LayoutParams lp = viewFinderStub.getLayoutParams();
                if (orientation == Configuration.ORIENTATION_PORTRAIT) {
                    lp.width = displayMetrics.widthPixels;
                    lp.height = displayMetrics.widthPixels / ratio.getDenominator()
                            * ratio.getNumerator();
                } else {
                    lp.height = displayMetrics.heightPixels;
                    lp.width = displayMetrics.heightPixels / ratio.getDenominator()
                            * ratio.getNumerator();
                }
                viewFinderStub.setLayoutParams(lp);
            }
        }
    }

    private void updateDynamicRangeUiState() {
        // Only show dynamic range if video or preview are enabled
        boolean visible = (mVideoToggle.isChecked() || mPreviewToggle.isChecked());
        // Dynamic range is configurable if it's visible, there's more than 1 choice, and there
        // isn't a recording in progress
        boolean configurable = visible
                && mSelectableDynamicRanges.size() > 1
                && mRecordUi.getState() != RecordUi.State.RECORDING;

        if (configurable) {
            mDynamicRangeUi.setState(DynamicRangeUi.State.CONFIGURABLE);
        } else if (visible) {
            mDynamicRangeUi.setState(DynamicRangeUi.State.VISIBLE);
        } else {
            mDynamicRangeUi.setState(DynamicRangeUi.State.HIDDEN);
        }
    }

    private void updateImageOutputFormatUiState() {
        int visible = mPhotoToggle.isChecked() ? View.VISIBLE : View.GONE;
        mButtonImageOutputFormat.setVisibility(visible);
    }

    private void updateMirrorModeUiState() {
        boolean enabled = mPreviewToggle.isChecked() || mVideoToggle.isChecked();
        if (mMirrorButton != null) {
            mMirrorButton.setVisibility(enabled ? View.VISIBLE : View.GONE);
            mMirrorButton.setEnabled(enabled);
            mMirrorButton.setSelectedItem(mMirrorMode);
        }
    }

    @SuppressLint("RestrictedApiAndroidX")
    @OptIn(markerClass = androidx.camera.core.ExperimentalZeroShutterLag.class)
    private void updateButtonsUi() {
        mRecordUi.setEnabled(mVideoToggle.isChecked());
        updateDynamicRangeUiState();
        updateImageOutputFormatUiState();
        updateMirrorModeUiState();

        mTakePicture.setEnabled(mPhotoToggle.isChecked());
        mCaptureQualityToggle.setEnabled(mPhotoToggle.isChecked());
        mZslToggle.setVisibility(getCameraInfo() != null
                && getCameraInfo().isZslSupported() ? View.VISIBLE : View.GONE);
        mZslToggle.setEnabled(mPhotoToggle.isChecked());
        mCameraDirectionButton.setEnabled(getCameraInfo() != null);
        mCameraIterateButton.setEnabled(getCameraInfo() != null);
        mPreviewStabilizationToggle.setEnabled(mCamera != null
                && Preview.getPreviewCapabilities(getCameraInfo()).isStabilizationSupported());
        mLowLightBoostToggle.setEnabled(
                mCamera != null && mCamera.getCameraInfo().isLowLightBoostSupported());
        mTorchButton.setEnabled(isFlashUnitAvailable());
        // Flash button
        mFlashButton.setEnabled(isFlashAvailable());
        if (mPhotoToggle.isChecked()) {
            int flashMode = getImageCapture().getFlashMode();
            switch (flashMode) {
                case FLASH_MODE_ON:
                    mFlashButton.setImageResource(R.drawable.ic_flash_on);
                    break;
                case FLASH_MODE_OFF:
                    mFlashButton.setImageResource(R.drawable.ic_flash_off);
                    break;
                case FLASH_MODE_AUTO:
                    mFlashButton.setImageResource(R.drawable.ic_flash_auto);
                    break;
                case FLASH_MODE_SCREEN:
                    mFlashButton.setImageResource(R.drawable.ic_flash_screen);
                    break;
            }
        }
        setFlashButtonContentDescription();

        mPlusEV.setEnabled(isExposureCompensationSupported());
        mDecEV.setEnabled(isExposureCompensationSupported());
        mZoomIn2XToggle.setEnabled(is2XZoomSupported());

        // this function may make some view visible again, so need to update for E2E tests again
        updateAppUIForE2ETest();

        invalidateOptionsMenu();
    }

    // Set or reset content description for e2e testing.
    private void setFlashButtonContentDescription() {
        // This is set even if button is not enabled, to better represent why it is not enabled.
        if (!isFlashUnitAvailable()) {
            mFlashButton.setContentDescription(DESCRIPTION_FLASH_UNIT_NOT_AVAILABLE);
        }

        if (!mPhotoToggle.isChecked()) {
            return;
        }

        int flashMode = getImageCapture().getFlashMode();

        // Button may be enabled even when flash unit is not available, due to screen flash.
        if (isFlashUnitAvailable()) {
            // Even if flash unit is available, some flash modes still may not be suitable for tests
            if (isFlashTestSupported(flashMode)) {
                // Reset content description if flash is ready for test.
                // TODO: Set content description specific to flash mode, may need to check the
                //  E2E tests first if that will be okay.
                mFlashButton.setContentDescription("");
            } else {
                mFlashButton.setContentDescription(DESCRIPTION_FLASH_MODE_NOT_SUPPORTED);
            }
        }

        // Screen flash does not depend on flash unit or the quirks in isFlashTestSupported, so
        // will override the previously set descriptions without any concern to those.
        if (flashMode == FLASH_MODE_SCREEN) {
            if (isLegacyDevice(requireNonNull(getCameraInfo()))) {
                mFlashButton.setContentDescription(
                        DESCRIPTION_SCREEN_FLASH_NOT_SUPPORTED_LEGACY);
            } else {
                mFlashButton.setContentDescription(DESCRIPTION_FLASH_MODE_SCREEN);
            }
        }

        Log.d(TAG, "Flash Button content description = " + mFlashButton.getContentDescription());
    }

    private void setUpButtonEvents() {
        mVideoToggle.setOnCheckedChangeListener(mOnCheckedChangeListener);
        mPhotoToggle.setOnCheckedChangeListener(mOnCheckedChangeListener);
        mAnalysisToggle.setOnCheckedChangeListener(mOnCheckedChangeListener);
        mPreviewToggle.setOnCheckedChangeListener(mOnCheckedChangeListener);

        setUpRecordButton();
        setUpDynamicRangeButton();
        setUpImageOutputFormatButton();
        setUpFlashButton();
        setUpTakePictureButton();
        setUpCameraSwitchButton();
        setUpTorchButton();
        setUpEVButton();
        setUpZoomButton();
        setUpPreviewStabilizationButton();
        setUpMirrorModeButton();
        mCaptureQualityToggle.setOnCheckedChangeListener(mOnCheckedChangeListener);
        mZslToggle.setOnCheckedChangeListener(mOnCheckedChangeListener);
    }

    private void updateUseCaseCombinationByIntent(@NonNull Intent intent) {
        Bundle bundle = intent.getExtras();

        if (bundle == null) {
            return;
        }

        int useCaseCombination = bundle.getInt(INTENT_EXTRA_USE_CASE_COMBINATION, 0);

        if (useCaseCombination == 0) {
            return;
        }

        mPreviewToggle.setChecked((useCaseCombination & BIND_PREVIEW) != 0L);
        mPhotoToggle.setChecked((useCaseCombination & BIND_IMAGE_CAPTURE) != 0L);
        mVideoToggle.setChecked((useCaseCombination & BIND_VIDEO_CAPTURE) != 0L);
        mAnalysisToggle.setChecked((useCaseCombination & BIND_IMAGE_ANALYSIS) != 0L);
    }

    private void updateStreamSharingForceEnableStateByIntent(@NonNull Intent intent) {
        Bundle bundle = intent.getExtras();
        if (bundle == null) {
            return;
        }

        mForceEnableStreamSharing = bundle.getBoolean(INTENT_EXTRA_FORCE_ENABLE_STREAM_SHARING,
                false);
    }

    private void updateUltraHighResolutionCaptureStateByIntent(@NonNull Intent intent) {
        Bundle bundle = intent.getExtras();
        if (bundle == null) {
            return;
        }

        mEnableUltraHighResolutionCapture = bundle.getBoolean(
                INTENT_EXTRA_ULTRA_HIGH_RESOLUTION_CAPTURE,
                false);
    }

    private void updateVideoMirrorModeByIntent(@NonNull Intent intent) {
        int mirrorMode = intent.getIntExtra(INTENT_EXTRA_VIDEO_MIRROR_MODE, -1);
        if (mirrorMode != -1) {
            Log.d(TAG, "updateVideoMirrorModeByIntent: mirrorMode = " + mirrorMode);
            mMirrorMode = mirrorMode;
        }
    }

    @SuppressLint("RestrictedApiAndroidX")
    private void updateAudioConfigByIntent(@NonNull Intent intent) {
        if (intent.hasExtra(INTENT_EXTRA_AUDIO_SOURCE)) {
            int rawAudioSource =
                    intent.getIntExtra(INTENT_EXTRA_AUDIO_SOURCE, AudioSpec.SOURCE_UNSPECIFIED);
            mAudioSource = toAudioSpecSource(rawAudioSource);
            Log.d(TAG, "updateAudioConfigByIntent: audioSource = " + mAudioSource);
        }
        if (intent.hasExtra(INTENT_EXTRA_AUDIO_CHANNEL_COUNT)) {
            int channelCount = intent.getIntExtra(INTENT_EXTRA_AUDIO_CHANNEL_COUNT, 0);
            if (channelCount >= 1) {
                mTargetAudioChannelCount = channelCount;
                Log.d(
                        TAG,
                        "updateAudioConfigByIntent: targetAudioChannelCount = "
                                + mTargetAudioChannelCount);
            } else {
                Log.w(TAG, "Ignoring invalid audio channel count extra: " + channelCount);
            }
        }
    }

    @SuppressLint("RestrictedApiAndroidX")
    @AudioSpec.Source
    private static int toAudioSpecSource(int audioSource) {
        if (Build.VERSION.SDK_INT >= 29 && audioSource == AudioSpec.SOURCE_VOICE_PERFORMANCE) {
            return AudioSpec.SOURCE_VOICE_PERFORMANCE;
        }
        switch (audioSource) {
            case AudioSpec.SOURCE_DEFAULT:
                return AudioSpec.SOURCE_DEFAULT;
            case AudioSpec.SOURCE_MIC:
                return AudioSpec.SOURCE_MIC;
            case AudioSpec.SOURCE_CAMCORDER:
                return AudioSpec.SOURCE_CAMCORDER;
            case AudioSpec.SOURCE_VOICE_RECOGNITION:
                return AudioSpec.SOURCE_VOICE_RECOGNITION;
            case AudioSpec.SOURCE_VOICE_COMMUNICATION:
                return AudioSpec.SOURCE_VOICE_COMMUNICATION;
            case AudioSpec.SOURCE_UNPROCESSED:
                return AudioSpec.SOURCE_UNPROCESSED;
            case AudioSpec.SOURCE_UNSPECIFIED:
                return AudioSpec.SOURCE_UNSPECIFIED;
            default:
                Log.w(TAG, "Ignoring unsupported audio source extra: " + audioSource);
                return AudioSpec.SOURCE_UNSPECIFIED;
        }
    }

    private void updateTargetFpsRangeByIntent(@NonNull Intent intent) {
        if (!intent.hasExtra(INTENT_EXTRA_TARGET_FPS)) {
            return;
        }
        int targetFps = intent.getIntExtra(INTENT_EXTRA_TARGET_FPS, 0);
        Range<Integer> fpsRange = new Range<>(targetFps, targetFps);
        // updateMenuItems() requires mFpsRange to be one of the ranges offered by the FPS menu.
        // 0 maps to FPS_UNSPECIFIED (the default), so it is treated as invalid.
        if (fpsRange.equals(FPS_UNSPECIFIED) || !ID_TO_FPS_RANGE_MAP.containsValue(fpsRange)) {
            Log.w(TAG, "Ignoring unsupported target FPS extra: " + targetFps);
            return;
        }
        mFpsRange = fpsRange;
        Log.i(TAG, "Target FPS range from intent: " + mFpsRange);
    }

    /**
     * Logs the sensor timing, frame number and AE target FPS range of a capture result, with -1 for
     * missing values. The A/V sync lab test parses this format from logcat to compute the
     * exposure-center time of each frame, so keep the existing fields and only append new ones.
     */
    private static void logCaptureResult(@NonNull TotalCaptureResult result, long frameNumber) {
        Log.i(
                AV_SYNC_TAG,
                "AvSyncCaptureResult"
                        + " timestamp_ns="
                        + valueOrMinusOne(result.get(CaptureResult.SENSOR_TIMESTAMP))
                        + " exposure_ns="
                        + valueOrMinusOne(result.get(CaptureResult.SENSOR_EXPOSURE_TIME))
                        + " skew_ns="
                        + valueOrMinusOne(result.get(CaptureResult.SENSOR_ROLLING_SHUTTER_SKEW))
                        + " frame_duration_ns="
                        + valueOrMinusOne(result.get(CaptureResult.SENSOR_FRAME_DURATION))
                        + " frame_number="
                        + frameNumber
                        + " ae_fps_range="
                        + formatFpsRange(result.get(CaptureResult.CONTROL_AE_TARGET_FPS_RANGE)));
    }

    private static long valueOrMinusOne(@Nullable Long value) {
        return value == null ? -1L : value;
    }

    // Formats the range as "<lower>-<upper>", or "-1" if it is null.
    private static @NonNull String formatFpsRange(@Nullable Range<Integer> range) {
        return range == null ? "-1" : range.getLower() + "-" + range.getUpper();
    }

    private void updateVideoQualityByIntent(@NonNull Intent intent) {
        Bundle bundle = intent.getExtras();
        if (bundle == null) {
            return;
        }

        Quality quality = itemIdToQuality(bundle.getInt(INTENT_EXTRA_VIDEO_QUALITY, 0));
        if (quality == QUALITY_AUTO || !mVideoToggle.isChecked()) {
            return;
        }

        if (mCameraProvider == null) {
            throw new IllegalStateException("Need to obtain mCameraProvider first!");
        }

        // Check and set specific quality.
        Camera targetCamera = mCameraProvider.bindToLifecycle(this, mCurrentCameraSelector);
        VideoCapabilities videoCapabilities = Recorder.getVideoCapabilities(
                targetCamera.getCameraInfo());
        List<Quality> supportedQualities = videoCapabilities.getSupportedQualities(mDynamicRange);
        if (supportedQualities.contains(quality)) {
            mVideoQuality = quality;
            mRecordUi.getButtonQuality().setText(getQualityIconName(mVideoQuality));
        }
    }

    @SuppressWarnings("RestrictedApiAndroidX")
    @OptIn(markerClass = ExperimentalLensFacing.class)
    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        setContentView(R.layout.activity_camera_xmain);

        EdgeToEdgeUtil.enableEdgeToEdge(this, R.id.constraintLayout,
                Collections.singletonList(R.id.top_buttons_layout));

        mFileWriterExecutorService = Executors.newSingleThreadExecutor();
        ListenableFuture<Void> folderFuture = ensureDefaultFoldersExist();
        mImageCaptureExecutorService = Executors.newSingleThreadExecutor();
        Set<DynamicRange> displaySupportedHighDynamicRanges = Collections.emptySet();
        if (Build.VERSION.SDK_INT >= 30) {
            Display display = OpenGLActivity.Api30Impl.getDisplay(this);
            displaySupportedHighDynamicRanges =
                    OpenGLActivity.getHighDynamicRangesSupportedByDisplay(display);
        }
        OpenGLRenderer previewRenderer = mPreviewRenderer =
                new OpenGLRenderer(displaySupportedHighDynamicRanges);
        ViewStub viewFinderStub = findViewById(R.id.viewFinderStub);
        updatePreviewRatioAndScaleTypeByIntent(viewFinderStub);
        updateVideoMirrorModeByIntent(getIntent());
        updateAudioConfigByIntent(getIntent());
        updateTargetFpsRangeByIntent(getIntent());
        mLogCaptureResults = getIntent().getBooleanExtra(INTENT_EXTRA_LOG_CAPTURE_RESULTS, false);

        Bundle bundle = this.getIntent().getExtras();

        mViewFinder = OpenGLActivity.chooseViewFinder(getIntent().getExtras(), viewFinderStub,
                previewRenderer);
        mViewFinder.addOnLayoutChangeListener(
                (v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom)
                        -> {
                    // OnLayoutChangeListener also fires for layout passes that preserve the
                    // viewfinder size (e.g. FPS/recording stats TextView updates); rebinding
                    // there would stop an in-progress recording with ERROR_SOURCE_INACTIVE.
                    boolean isSizeChanged = (right - left) != (oldRight - oldLeft)
                            || (bottom - top) != (oldBottom - oldTop);
                    if (isSizeChanged && (mUseCases == null || !mDisableViewPort)) {
                        // With ViewPort disabled, viewfinder bounds only gate initial binding;
                        // rebinding on SystemUI/insets resizes would abort active recordings.
                        tryBindUseCases();
                    }

                    if (bundle == null) {
                        return;
                    }

                    if (!bundle.getBoolean(INTENT_EXTRA_LOG_VIEWFINDER_POSITION)) {
                        return;
                    }

                    Rect rect = new Rect();
                    v.getGlobalVisibleRect(rect);

                    String viewFinderPositionText =
                            rect.left + "," + rect.top + "," + rect.right + "," + rect.bottom;
                    String fileName = "camerax_view_finder_position_" + System.currentTimeMillis();
                    writeTextToExternalStorage(viewFinderPositionText, fileName, "txt");
                });

        mVideoToggle = findViewById(R.id.VideoToggle);
        mPhotoToggle = findViewById(R.id.PhotoToggle);
        mAnalysisToggle = findViewById(R.id.AnalysisToggle);
        mPreviewToggle = findViewById(R.id.PreviewToggle);

        updateUseCaseCombinationByIntent(getIntent());
        updateStreamSharingForceEnableStateByIntent(getIntent());
        updateUltraHighResolutionCaptureStateByIntent(getIntent());

        mTakePicture = findViewById(R.id.Picture);
        mFlashButton = findViewById(R.id.flash_toggle);
        mScreenFlashView = findViewById(R.id.screen_flash_view);
        mCameraDirectionButton = findViewById(R.id.direction_toggle);
        mCameraIterateButton = findViewById(R.id.iterate_camera_toggle);
        mTorchButton = findViewById(R.id.torch_toggle);
        mTorchStrengthText = findViewById(R.id.torchStrength);
        mTorchStrengthSeekBar = findViewById(R.id.torchStrengthBar);
        mCaptureQualityToggle = findViewById(R.id.capture_quality);
        mPlusEV = findViewById(R.id.plus_ev_toggle);
        mDecEV = findViewById(R.id.dec_ev_toggle);
        mZslToggle = findViewById(R.id.zsl_toggle);
        mPreviewStabilizationToggle = findViewById(R.id.preview_stabilization);
        mLowLightBoostToggle = findViewById(R.id.low_light_boost);
        mZoomSeekBar = findViewById(R.id.seekBar);
        mZoomRatioLabel = findViewById(R.id.zoomRatio);
        mZoomIn2XToggle = findViewById(R.id.zoom_in_2x_toggle);
        mZoomResetToggle = findViewById(R.id.zoom_reset_toggle);

        mTextView = findViewById(R.id.textView);
        mDynamicRangeUi = new DynamicRangeUi(findViewById(R.id.dynamic_range));
        mButtonImageOutputFormat = findViewById(R.id.image_output_format);
        mMirrorButton = findViewById(R.id.mirror_button);
        mRecordUi = new RecordUi(
                findViewById(R.id.Video),
                findViewById(R.id.video_pause),
                findViewById(R.id.video_stats),
                findViewById(R.id.video_quality),
                findViewById(R.id.video_persistent),
                findViewById(R.id.video_mute),
                (newState) -> updateDynamicRangeUiState()
        );

        setUpButtonEvents();
        setupViewFinderGestureControls();
        mFpsHandler.post(mFpsRunnable);

        mImageAnalysisResult.observe(
                this,
                text -> {
                    if (mImageAnalysisFrameCount.getAndIncrement() % 30 == 0) {
                        mLastImageAnalysisText = "ImgCount: " + mImageAnalysisFrameCount.get()
                                + " @ts: " + text;
                        updateTextView();
                    }
                });

        mDisplayListener = new DisplayManager.DisplayListener() {
            @Override
            public void onDisplayAdded(int displayId) {

            }

            @Override
            public void onDisplayRemoved(int displayId) {

            }

            @SuppressLint("WrongConstant")
            @Override
            public void onDisplayChanged(int displayId) {
                Display viewFinderDisplay = mViewFinder.getDisplay();
                if (viewFinderDisplay != null && viewFinderDisplay.getDisplayId() == displayId) {
                    previewRenderer.invalidateSurface(
                            Surfaces.toSurfaceRotationDegrees(viewFinderDisplay.getRotation()));
                }
            }
        };

        DisplayManager dpyMgr =
                requireNonNull(ContextCompat.getSystemService(this, DisplayManager.class));
        dpyMgr.registerDisplayListener(mDisplayListener, new Handler(Looper.getMainLooper()));

        StrictMode.VmPolicy vmPolicy =
                new StrictMode.VmPolicy.Builder().detectAll().penaltyLog().build();
        StrictMode.setVmPolicy(vmPolicy);
        StrictMode.ThreadPolicy threadPolicy =
                new StrictMode.ThreadPolicy.Builder().detectAll().penaltyLog().build();
        StrictMode.setThreadPolicy(threadPolicy);

        // Get params from adb extra string
        if (bundle != null) {
            String launchingCameraId = bundle.getString(INTENT_EXTRA_CAMERA_ID, null);

            if (launchingCameraId != null) {
                mCameraSwitcher.onLaunchCameraIdUpdated(launchingCameraId);
            } else {
                String newCameraDirection = bundle.getString(INTENT_EXTRA_CAMERA_DIRECTION, null);
                mCameraSwitcher.onLaunchDirectionUpdated(newCameraDirection);
            }

            // Update the app UI according to the e2e test case.
            updateAppUIForE2ETest();
        }

        CameraXViewModel viewModel = new ViewModelProvider(this).get(CameraXViewModel.class);
        viewModel.getCameraProvider().observe(this, cameraProviderResult -> {
            mCameraProviderResult = cameraProviderResult;
            folderFuture.addListener(() -> {
                mInitializationIdlingLatch.countDown();
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                if (cameraProviderResult.hasProvider()) {

                    mCameraProvider = cameraProviderResult.getProvider();
                    if (mCameraPresenceListener != null) {
                        requireNonNull(mCameraProvider)
                                .removeCameraPresenceListener(mCameraPresenceListener);
                    }
                    mCameraPresenceListener =
                            new CameraPresenceChangeListener(CameraXActivity.this,
                                    mCameraIterateButton);
                    requireNonNull(mCameraProvider).addCameraPresenceListener(
                            ContextCompat.getMainExecutor(CameraXActivity.this),
                            mCameraPresenceListener);

                    // Initialize CameraSelectorList
                    mCameraSwitcher.updateCameraInfos(
                            mCameraProvider.getAvailableCameraInfos());
                    mCurrentCameraSelector = mCameraSwitcher.getCurrentSelector();

                    updateVideoQualityByIntent(getIntent());
                    tryBindUseCases();
                } else {
                    Log.e(TAG, "Failed to retrieve ProcessCameraProvider",
                            cameraProviderResult.getError());
                    Toast.makeText(getApplicationContext(),
                            "Unable to initialize CameraX. See logs "
                                    + "for details.", Toast.LENGTH_LONG).show();
                }
            }, ContextCompat.getMainExecutor(this));
        });

        setupPermissions();
    }

    @SuppressWarnings("RestrictedApiAndroidX")
    private class CameraPresenceChangeListener implements CameraPresenceListener {

        private final Context mContext;
        private final ImageButton mSwitchButton;

        CameraPresenceChangeListener(@NonNull Context context,
                @NonNull ImageButton switchButton) {
            mContext = context;
            mSwitchButton = switchButton;
        }

        @Override
        public void onCamerasAdded(@NonNull Set<CameraIdentifier> cameraIdentifiers) {
            if (isFinishing() || isDestroyed()) {
                return;
            }
            // The Set contains all cameras that were just made available.
            // This includes the full list on initial registration.
            String message = cameraIdentifiers.size() + " camera(s) now available.";
            Log.i(TAG, message + " IDs: " + cameraIdentifiers);
            Toast.makeText(mContext, message, Toast.LENGTH_SHORT).show();

            // Refresh the list of cameras for the UI switcher.
            mCameraSwitcher.updateCameraInfos(mCameraProvider.getAvailableCameraInfos());
        }

        @Override
        public void onCamerasRemoved(@NonNull Set<CameraIdentifier> removedIdentifiers) {
            if (isFinishing() || isDestroyed()) {
                return;
            }
            String message = removedIdentifiers.size() + " camera(s) removed.";
            Log.w(TAG, message + " IDs: " + removedIdentifiers);

            boolean activeCameraWasRemoved = false;
            // Assume getCameraInfo() returns the active CameraInfo, null if no camera is bound.
            CameraInfo currentCameraInfo = getCameraInfo();

            if (currentCameraInfo != null) {
                // Check if the set of removed cameras contains our currently active camera.
                if (removedIdentifiers.contains(currentCameraInfo.getCameraIdentifier())) {
                    activeCameraWasRemoved = true;
                }
            }

            // Always refresh the UI list with the new set of available cameras.
            mCameraSwitcher.updateCameraInfos(mCameraProvider.getAvailableCameraInfos());

            // If our active camera was removed, we must take action.
            if (activeCameraWasRemoved) {
                Log.w(TAG, "The active camera was removed! Triggering switch.");
                Toast.makeText(mContext, "Active camera disconnected. Switching...",
                        Toast.LENGTH_LONG).show();

                // Programmatically "click" the switch button to select the next available camera.
                mSwitchButton.performClick();
            } else {
                Toast.makeText(mContext, message, Toast.LENGTH_SHORT).show();
            }
        }
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.actionbar_menu, menu);
        return true;
    }

    @Override
    public boolean onPrepareOptionsMenu(Menu menu) {
        updateMenuItems(menu);
        return true;
    }

    @SuppressLint("RestrictedApiAndroidX")
    private void updateMenuItems(Menu menu) {
        menu.findItem(requireNonNull(getKeyByValue(ID_TO_FPS_RANGE_MAP, mFpsRange))).setChecked(
                true);
        menu.findItem(R.id.fps).setEnabled(mPreviewToggle.isChecked() || mVideoToggle.isChecked());

        menu.findItem(requireNonNull(getKeyByValue(ID_TO_AUDIO_SAMPLE_RATE_MAP,
                mTargetAudioSampleRate))).setChecked(true);
        menu.findItem(R.id.audio_sample_rate).setEnabled(mVideoToggle.isChecked());

        menu.findItem(requireNonNull(
                getKeyByValue(ID_TO_ASPECT_RATIO_MAP, mTargetAspectRatio))).setChecked(true);

        menu.findItem(R.id.stream_sharing).setChecked(mForceEnableStreamSharing);
        // StreamSharing requires both Preview & VideoCapture use cases in core-test-app
        // (since ImageCapture can't be added due to lack of effect)
        menu.findItem(R.id.stream_sharing).setEnabled(
                mPreviewToggle.isChecked() && mVideoToggle.isChecked());

        menu.findItem(R.id.auto_rotation).setChecked(mAutoRotationEnabled);
        menu.findItem(R.id.view_port).setChecked(mDisableViewPort);
        menu.findItem(R.id.torch_as_flash).setChecked(mEnableTorchAsFlash);
        menu.findItem(R.id.tap_to_focus_ae_awb_lock).setChecked(mTapToFocusAeAwbLockEnabled);
        CameraInfo cameraInfo = getCameraInfo();
        menu.findItem(R.id.ultra_high_resolution_capture).setChecked(
                mEnableUltraHighResolutionCapture);
        menu.findItem(R.id.ultra_high_resolution_capture).setEnabled(
                mPhotoToggle.isChecked()
                        && cameraInfo != null
                        && ImageCapture.getImageCaptureCapabilities(cameraInfo)
                                .isUltraHighResolutionSensorSupported());
    }

    private static <T, E> T getKeyByValue(Map<T, E> map, E value) {
        for (Map.Entry<T, E> entry : map.entrySet()) {
            if (Objects.equals(value, entry.getValue())) {
                return entry.getKey();
            }
        }
        return null; // No key found for the given value
    }

    @Override
    public boolean onOptionsItemSelected(@NonNull MenuItem item) {
        // Handle item selection.
        Log.d(TAG, "onOptionsItemSelected: item = " + item);

        int groupId = item.getGroupId();
        int itemId = item.getItemId();

        if (groupId == R.id.fps_group) {
            if (ID_TO_FPS_RANGE_MAP.containsKey(itemId)) {
                mFpsRange = ID_TO_FPS_RANGE_MAP.get(itemId);
            } else {
                Log.e(TAG, "Unknown item " + item.getTitle());
                return super.onOptionsItemSelected(item);
            }
        } else if (groupId == R.id.audio_sample_rate_group) {
            if (ID_TO_AUDIO_SAMPLE_RATE_MAP.containsKey(itemId)) {
                mTargetAudioSampleRate = requireNonNull(ID_TO_AUDIO_SAMPLE_RATE_MAP.get(itemId));
            } else {
                Log.e(TAG, "Unknown item " + item.getTitle());
                return super.onOptionsItemSelected(item);
            }
        } else if (groupId == R.id.aspect_ratio_group) {
            if (ID_TO_ASPECT_RATIO_MAP.containsKey(itemId)) {
                mTargetAspectRatio = requireNonNull(ID_TO_ASPECT_RATIO_MAP.get(itemId));
            } else {
                Log.e(TAG, "Unknown item " + item.getTitle());
                return super.onOptionsItemSelected(item);
            }
        } else if (itemId == R.id.stream_sharing) {
            mForceEnableStreamSharing = !mForceEnableStreamSharing;
        } else if (itemId == R.id.auto_rotation) {
            mAutoRotationEnabled = !mAutoRotationEnabled;
        } else if (itemId == R.id.view_port) {
            mDisableViewPort = !mDisableViewPort;
        } else if (itemId == R.id.torch_as_flash) {
            mEnableTorchAsFlash = !mEnableTorchAsFlash;
        } else if (itemId == R.id.tap_to_focus_ae_awb_lock) {
            mTapToFocusAeAwbLockEnabled = !mTapToFocusAeAwbLockEnabled;
        } else if (itemId == R.id.ultra_high_resolution_capture) {
            mEnableUltraHighResolutionCapture = !mEnableUltraHighResolutionCapture;
        } else {
            Log.d(TAG, "Not handling item " + item.getTitle());
            return super.onOptionsItemSelected(item);
        }

        item.setChecked(!item.isChecked());

        // Some configuration option may be changed, rebind UseCases
        tryBindUseCases();

        return super.onOptionsItemSelected(item);
    }

    /**
     * Writes text data to a file in public external directory for reading during tests.
     */
    private void writeTextToExternalStorage(@NonNull String text, @NonNull String filename,
            @NonNull String extension) {
        mFileWriterExecutorService.execute(() -> {
            writeTextToExternalFile(text, filename, extension);
        });
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        if (mCameraProvider != null && mCameraPresenceListener != null) {
            mCameraProvider.removeCameraPresenceListener(mCameraPresenceListener);
            mCameraPresenceListener = null;
        }
        mFpsHandler.removeCallbacks(mFpsRunnable);
        DisplayManager dpyMgr =
                requireNonNull(ContextCompat.getSystemService(this, DisplayManager.class));
        dpyMgr.unregisterDisplayListener(mDisplayListener);
        mPreviewRenderer.shutdown();
        mFileWriterExecutorService.shutdown();
        mImageCaptureExecutorService.shutdown();
    }

    void tryBindUseCases() {
        tryBindUseCases(false);
    }

    /**
     * Try building and binding current use cases.
     *
     * @param calledBySelf flag indicates if this is a recursive call.
     */
    void tryBindUseCases(boolean calledBySelf) {
        mLastImageAnalysisText = "";
        mLastVideoStatsText = "";
        boolean isViewFinderReady = mViewFinder.getWidth() != 0 && mViewFinder.getHeight() != 0;
        boolean isCameraReady = mCameraProvider != null;
        if (isPermissionMissing() || !isCameraReady || !isViewFinderReady) {
            // No-op if permission if something is not ready. It will try again upon the
            // next thing being ready.
            return;
        }
        // Clear listening frame update before unbind all.
        mPreviewRenderer.clearFrameUpdateListener();

        // Remove ZoomState observer from old CameraInfo to prevent from receiving event from old
        // CameraInfo
        if (mCamera != null) {
            mCamera.getCameraInfo().getZoomState().removeObservers(this);
        }

        // Stop in-progress video recording if it's not a persistent recording.
        if (hasRunningRecording() && !isPersistentRecordingEnabled()) {
            mActiveRecording.stop();
            mActiveRecording = null;
            mRecordUi.setState(RecordUi.State.STOPPING);
        }

        try {
            // Binds to lifecycle without use cases to make sure mCamera can be retrieved for
            // tests to do necessary checks.
            mCamera = mCameraProvider.bindToLifecycle(this, mCurrentCameraSelector);

            List<UseCase> useCases = buildUseCases();
            mCamera = bindToLifecycleSafely(useCases);

            // Set the use cases after a successful binding.
            mUseCases = useCases;
        } catch (IllegalArgumentException ex) {
            String msg = getBindFailedErrorMessage();
            Log.e(TAG, "bindToLifecycle() failed. " + msg, ex);
            Toast.makeText(this, msg, Toast.LENGTH_LONG).show();

            // Restore toggle buttons to the previous state if the bind failed.
            if (mUseCases != null) {
                mPreviewToggle.setChecked(getPreview() != null);
                mPhotoToggle.setChecked(getImageCapture() != null);
                mAnalysisToggle.setChecked(getImageAnalysis() != null);
                mVideoToggle.setChecked(getVideoCapture() != null);
            }
            // Reset video quality to avoid always fail by quality too large.
            mRecordUi.getButtonQuality().setText(getQualityIconName(mVideoQuality = QUALITY_AUTO));
            // Reset video dynamic range to avoid failure
            setSelectedDynamicRange(DynamicRange.SDR);

            reduceUseCaseToFindSupportedCombination();

            if (!calledBySelf) {
                // Only call self if not already calling self to avoid an infinite loop.
                tryBindUseCases(true);
            }
        }
        updateButtonsUi();
    }

    private @NonNull String getBindFailedErrorMessage() {
        if (mVideoQuality != QUALITY_AUTO) {
            return "Bind too many use cases or video quality is too large.";
        } else if (mImageOutputFormat == OUTPUT_FORMAT_JPEG_ULTRA_HDR
                && Objects.equals(mDynamicRange, DynamicRange.SDR)) {
            return "Bind too many use cases or device does not support concurrent SDR and HDR.";
        } else if (!Objects.equals(mDynamicRange, DynamicRange.SDR)) {
            return "Bind too many use cases or unsupported dynamic range combination.";
        }
        return "Bind too many use cases.";
    }

    private boolean hasRunningRecording() {
        RecordUi.State recordState = mRecordUi.getState();
        return recordState == RecordUi.State.RECORDING || recordState == RecordUi.State.PAUSED;
    }

    private boolean isPersistentRecordingEnabled() {
        return mRecordUi.getButtonPersistent().isChecked();
    }

    /**
     * Checks whether currently checked use cases combination can be supported or not.
     */
    private boolean isCheckedUseCasesCombinationSupported() {
        return mCamera.isUseCasesCombinationSupported(buildUseCases().toArray(new UseCase[0]));
    }

    /**
     * Unchecks use case to find a supported use cases combination.
     *
     * <p>Only VideoCapture or ImageAnalysis will be tried to uncheck. If only Preview and
     * ImageCapture are remained, the combination should always be supported.
     */
    private void reduceUseCaseToFindSupportedCombination() {
        // Checks whether current combination can be supported
        if (isCheckedUseCasesCombinationSupported()) {
            return;
        }

        // Remove VideoCapture to check whether the new use cases combination can be supported.
        if (mVideoToggle.isChecked()) {
            mVideoToggle.setChecked(false);
            if (isCheckedUseCasesCombinationSupported()) {
                return;
            }
        }

        // Remove ImageAnalysis to check whether the new use cases combination can be supported.
        if (mAnalysisToggle.isChecked()) {
            mAnalysisToggle.setChecked(false);
            // No need to do further use case combination check since Preview + ImageCapture
            // should be always supported.
        }
    }

    @OptIn(markerClass = ExperimentalCamera2Interop.class)
    @SuppressWarnings("deprecation")
    private <T> void setCaptureCallback(androidx.camera.core.ExtendableBuilder<T> builder) {
        new Camera2Interop.Extender<>(builder).setSessionCaptureCallback(mCaptureCallback);
    }

    /**
     * Builds all use cases based on current settings and return as an array.
     */
    @SuppressLint("RestrictedApiAndroidX")
    private List<UseCase> buildUseCases() {
        List<UseCase> useCases = new ArrayList<>();
        if (mVideoToggle.isChecked() || mPreviewToggle.isChecked()) {
            // Update possible dynamic ranges for current camera
            updateDynamicRangeConfiguration();
        }

        if (mPreviewToggle.isChecked()) {
            Preview.Builder builder = new Preview.Builder()
                    .setTargetName("Preview")
                    .setMirrorMode(mMirrorMode)
                    .setResolutionSelector(
                            new ResolutionSelector.Builder()
                                    .setAspectRatioStrategy(getTargetAspectRatioStrategy())
                                    .build()
                    )
                    .setPreviewStabilizationEnabled(mIsPreviewStabilizationOn)
                    .setDynamicRange(
                            mVideoToggle.isChecked() ? DynamicRange.UNSPECIFIED : mDynamicRange)
                    .setTargetFrameRate(mFpsRange);
            setCaptureCallback(builder);
            Preview preview = builder.build();
            mPreviewFrameCount.set(0);
            // Use the listener of the future to make sure the Preview set up the new surface.
            mPreviewRenderer.attachInputPreview(preview).addListener(() -> {
                Log.d(TAG, "OpenGLRenderer get the new surface for the Preview");
                mPreviewRenderer.setFrameUpdateListener(
                        ContextCompat.getMainExecutor(this), mFrameUpdateListener
                );
            }, ContextCompat.getMainExecutor(this));

            useCases.add(preview);
        }

        if (mPhotoToggle.isChecked()) {
            int flashType = FLASH_TYPE_ONE_SHOT_FLASH;
            if (mEnableTorchAsFlash) {
                flashType = FLASH_TYPE_USE_TORCH_AS_FLASH;
            }

            if (mEnableUltraHighResolutionCapture) {
                CameraInfo cameraInfo = getCameraInfo();
                if (cameraInfo == null
                        || !ImageCapture.getImageCaptureCapabilities(cameraInfo)
                                .isUltraHighResolutionSensorSupported()) {
                    mEnableUltraHighResolutionCapture = false;
                }
            }

            ImageCapture.Builder builder = new ImageCapture.Builder()
                    .setFlashType(flashType)
                    .setCaptureMode(getCaptureMode())
                    .setResolutionSelector(
                            new ResolutionSelector.Builder()
                                    .setAspectRatioStrategy(getTargetAspectRatioStrategy())
                                    .build()
                    )
                    .setUltraHighResolutionSensorEnabled(mEnableUltraHighResolutionCapture)
                    .setOutputFormat(mImageOutputFormat)
                    .setTargetName("ImageCapture");
            setCaptureCallback(builder);
            ImageCapture imageCapture = builder.build();
            useCases.add(imageCapture);
        }

        if (mAnalysisToggle.isChecked()) {
            ImageAnalysis.Builder builder = new ImageAnalysis.Builder()
                    .setTargetName("ImageAnalysis")
                    .setResolutionSelector(
                            new ResolutionSelector.Builder()
                                    .setAspectRatioStrategy(getTargetAspectRatioStrategy())
                                    .build()
                    );
            setCaptureCallback(builder);
            ImageAnalysis imageAnalysis = builder.build();
            useCases.add(imageAnalysis);
            mImageAnalysisFrameCount.set(0);
            imageAnalysis.setAnalyzer(ContextCompat.getMainExecutor(this), mAnalyzer);
        }

        if (mVideoToggle.isChecked()) {
            // Recreate the Recorder except there's a running persistent recording, existing
            // Recorder. We may later consider reuse the Recorder everytime if the quality didn't
            // change.
            if (mVideoCapture == null
                    || mRecorder == null
                    || !(hasRunningRecording() && isPersistentRecordingEnabled())) {
                Recorder.Builder builder = new Recorder.Builder();
                if (mVideoQuality != QUALITY_AUTO) {
                    builder.setQualitySelector(QualitySelector.from(mVideoQuality));
                }
                if (mAudioSource != AudioSpec.SOURCE_UNSPECIFIED) {
                    builder.setAudioSource(mAudioSource);
                }
                if (mTargetAudioChannelCount >= 1) {
                    builder.setTargetAudioChannelCount(mTargetAudioChannelCount);
                }
                if (mTargetAudioSampleRate != AUDIO_SAMPLE_RATE_UNSPECIFIED) {
                    builder.setTargetAudioSampleRate(mTargetAudioSampleRate);
                }
                mRecorder = builder.setAspectRatio(mTargetAspectRatio).build();
                VideoCapture.Builder<Recorder> videoCaptureBuilder =
                        new VideoCapture.Builder<>(mRecorder)
                                .setMirrorMode(mMirrorMode)
                                .setDynamicRange(mDynamicRange)
                                .setTargetFrameRate(mFpsRange);
                setCaptureCallback(videoCaptureBuilder);
                mVideoCapture = videoCaptureBuilder.build();
            }
            useCases.add(mVideoCapture);
        }
        return useCases;
    }

    private void updateDynamicRangeConfiguration() {
        mSelectableDynamicRanges.clear();

        Set<DynamicRange> supportedDynamicRanges = Collections.singleton(DynamicRange.SDR);
        // The dynamic range here (mDynamicRange) is considered the dynamic range for
        // Preview/VideoCapture for following reasons:
        // 1. ImageAnalysis currently only support SDR, so only update supported ranges if
        // ImageAnalysis is not enabled.
        // 2. ImageCapture's dynamic range is determined by its output format (JPEG -> SDR,
        // Ultra HDR -> HDR unspecified), so mDynamicRange can be updated but does not affect
        // ImageCapture's configuration.
        if (!mAnalysisToggle.isChecked()) {
            if (mVideoToggle.isChecked()) {
                // Get the list of available dynamic ranges for the current quality
                VideoCapabilities videoCapabilities = Recorder.getVideoCapabilities(
                        mCamera.getCameraInfo());
                supportedDynamicRanges = videoCapabilities.getSupportedDynamicRanges();
            } else if (mPreviewToggle.isChecked()) {
                supportedDynamicRanges = new HashSet<>();
                // Add SDR as its always available
                supportedDynamicRanges.add(DynamicRange.SDR);

                // Add all HDR dynamic ranges supported by the display
                Set<DynamicRange> queryResult = mCamera.getCameraInfo()
                        .querySupportedDynamicRanges(
                                Collections.singleton(DynamicRange.UNSPECIFIED));
                supportedDynamicRanges.addAll(queryResult);
            }
        }

        if (supportedDynamicRanges.size() > 1) {
            if (hasTenBitDynamicRange(supportedDynamicRanges)) {
                mSelectableDynamicRanges.add(DynamicRange.HDR_UNSPECIFIED_10_BIT);
            }
        }
        mSelectableDynamicRanges.addAll(supportedDynamicRanges);

        // In case the previous dynamic range held in mDynamicRange isn't supported, reset
        // to SDR.
        if (!mSelectableDynamicRanges.contains(mDynamicRange)) {
            setSelectedDynamicRange(DynamicRange.SDR);
        }
    }

    /**
     * Request permission if missing.
     */
    private void setupPermissions() {
        if (isPermissionMissing()) {
            ActivityResultLauncher<String[]> permissionLauncher =
                    registerForActivityResult(
                            new ActivityResultContracts.RequestMultiplePermissions(),
                            result -> {
                                for (String permission : REQUIRED_PERMISSIONS) {
                                    if (!requireNonNull(result.get(permission))) {
                                        Toast.makeText(getApplicationContext(),
                                                        "Camera permission denied.",
                                                        Toast.LENGTH_SHORT)
                                                .show();
                                        finish();
                                        return;
                                    }
                                }
                                tryBindUseCases();
                            });

            permissionLauncher.launch(REQUIRED_PERMISSIONS);
        } else {
            // Permissions already granted. Start camera.
            tryBindUseCases();
        }
    }

    /** Returns true if any of the required permissions is missing. */
    private boolean isPermissionMissing() {
        for (String permission : REQUIRED_PERMISSIONS) {
            if (ContextCompat.checkSelfPermission(this, permission)
                    != PackageManager.PERMISSION_GRANTED) {
                return true;
            }
        }
        return false;
    }

    private ListenableFuture<Void> ensureDefaultFoldersExist() {
        return CallbackToFutureAdapter.getFuture(completer -> {
            mFileWriterExecutorService.execute(() -> {
                try {
                    createDefaultPictureFolderIfNotExist();
                    createDefaultVideoFolderIfNotExist();
                    completer.set(null);
                } catch (Exception e) {
                    completer.setException(e);
                }
            });
            return "ensureDefaultFoldersExist";
        });
    }

    void createDefaultPictureFolderIfNotExist() {
        File pictureFolder = getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES);
        if (!createFolder(pictureFolder)) {
            Log.e(TAG, "Failed to create directory: " + pictureFolder);
        }
    }

    @SuppressLint("RestrictedApiAndroidX")
    private void createDefaultVideoFolderIfNotExist() {
        File videoFolder = getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES);
        if (!createFolder(videoFolder)) {
            Log.e(TAG, "Failed to create directory: " + videoFolder);
        }
    }

    /**
     * Binds use cases to the current lifecycle.
     */
    @SuppressLint("RestrictedApiAndroidX")
    private Camera bindToLifecycleSafely(List<UseCase> useCases) {
        Log.d(TAG, "bindToLifecycleSafely: mDisableViewPort = " + mDisableViewPort
                + ", mForceEnableStreamSharing = " + mForceEnableStreamSharing
                + ", mEnableUltraHighResolutionCapture = " + mEnableUltraHighResolutionCapture);

        SessionConfig.Builder sessionConfigBuilder = new SessionConfig.Builder(useCases);

        if (!mDisableViewPort) {
            @SuppressLint("WrongConstant")
            ViewPort viewPort = new ViewPort.Builder(
                    new Rational(mViewFinder.getWidth(), mViewFinder.getHeight()),
                    mViewFinder.getDisplay().getRotation()
            ).setScaleType(ViewPort.FILL_CENTER).build();
            sessionConfigBuilder.setViewPort(viewPort);
        }

        // Force-enable stream sharing
        if (mForceEnableStreamSharing) {
            StreamSharingForceEnabledEffect effect = new StreamSharingForceEnabledEffect();
            sessionConfigBuilder.addEffect(effect);
        }

        sessionConfigBuilder.setAutoRotationEnabled(mAutoRotationEnabled);

        mCamera = mCameraProvider.bindToLifecycle(this, mCurrentCameraSelector,
                sessionConfigBuilder.build());
        setupZoomSeeker();
        setupTorchStrengthSeeker();
        setUpLowLightBoostButton();
        return mCamera;
    }

    private static final int MAX_SEEKBAR_VALUE = 100000;

    void showZoomRatioIsAlive() {
        mZoomRatioLabel.setTextColor(getResources().getColor(R.color.zoom_ratio_activated));
    }

    void showNormalZoomRatio() {
        mZoomRatioLabel.setTextColor(getResources().getColor(R.color.zoom_ratio_set));
    }

    @SuppressLint("RestrictedApiAndroidX")
    ZoomGestureDetector.OnZoomGestureListener mZoomGestureListener = zoomEvent -> {
        if (mCamera != null && zoomEvent instanceof ZoomGestureDetector.ZoomEvent.Move) {
            CameraInfo cameraInfo = mCamera.getCameraInfo();
            float newZoom =
                    requireNonNull(cameraInfo.getZoomState().getValue()).getZoomRatio()
                            * ((ZoomGestureDetector.ZoomEvent.Move) zoomEvent)
                            .getIncrementalScaleFactor();
            setZoomRatio(newZoom);
        }
        return true;
    };

    GestureDetector.OnGestureListener onTapGestureListener =
            new GestureDetector.SimpleOnGestureListener() {
                @Override
                public boolean onSingleTapUp(@NonNull MotionEvent e) {
                    if (mCamera == null) {
                        return false;
                    }
                    // Since we are showing full camera preview we will be using
                    // DisplayOrientedMeteringPointFactory to map the view's (x, y) to a
                    // metering point.
                    MeteringPointFactory factory =
                            new DisplayOrientedMeteringPointFactory(
                                    mViewFinder.getDisplay(),
                                    mCamera.getCameraInfo(),
                                    mViewFinder.getWidth(),
                                    mViewFinder.getHeight());
                    FocusMeteringAction.Builder actionBuilder = new FocusMeteringAction.Builder(
                            factory.createPoint(e.getX(), e.getY())
                    );
                    if (mTapToFocusAeAwbLockEnabled) {
                        actionBuilder.setLockingMode(FocusMeteringAction.FLAG_AF
                                | FocusMeteringAction.FLAG_AE | FocusMeteringAction.FLAG_AWB);
                    }
                    FocusMeteringAction action = actionBuilder.build();
                    Futures.addCallback(
                            mCamera.getCameraControl().startFocusAndMetering(action),
                            new FutureCallback<FocusMeteringResult>() {
                                @Override
                                public void onSuccess(FocusMeteringResult result) {
                                    Log.d(TAG, "Focus and metering succeeded.");
                                }

                                @Override
                                public void onFailure(@NonNull Throwable t) {
                                    Log.e(TAG, "Focus and metering failed.", t);
                                }
                            },
                            ContextCompat.getMainExecutor(CameraXActivity.this));
                    return true;
                }
            };

    @SuppressLint("NewApi")
    @SuppressWarnings("FutureReturnValueIgnored") // getCameraControl().setTorchStrengthLevel()
    private void setupTorchStrengthSeeker() {
        if (mCamera.getCameraInfo().isTorchStrengthSupported()) {
            mTorchStrengthText.setVisibility(View.VISIBLE);
            mTorchStrengthText.setText(
                    "L" + mCamera.getCameraInfo().getTorchStrengthLevel().getValue());

            mTorchStrengthSeekBar.setVisibility(View.VISIBLE);
            mTorchStrengthSeekBar.setMin(1);
            mTorchStrengthSeekBar.setMax(mCamera.getCameraInfo().getMaxTorchStrengthLevel());
            mTorchStrengthSeekBar.setProgress(
                    mCamera.getCameraInfo().getTorchStrengthLevel().getValue());
            mTorchStrengthSeekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override
                public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                    if (!fromUser) {
                        return;
                    }
                    mCamera.getCameraControl().setTorchStrengthLevel(progress);
                    mTorchStrengthText.setText("L" + progress);
                }

                @Override
                public void onStartTrackingTouch(SeekBar seekBar) {
                    // No-op
                }

                @Override
                public void onStopTrackingTouch(SeekBar seekBar) {
                    // No-op
                }
            });
        } else {
            mTorchStrengthText.setVisibility(View.GONE);
            mTorchStrengthSeekBar.setVisibility(View.GONE);
        }
    }

    private void setupZoomSeeker() {
        CameraControl cameraControl = mCamera.getCameraControl();
        CameraInfo cameraInfo = mCamera.getCameraInfo();

        mZoomSeekBar.setMax(MAX_SEEKBAR_VALUE);
        mZoomSeekBar.setProgress(
                (int) (requireNonNull(cameraInfo.getZoomState().getValue()).getLinearZoom()
                        * MAX_SEEKBAR_VALUE));
        mZoomSeekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (!fromUser) {
                    return;
                }

                float percentage = (float) progress / MAX_SEEKBAR_VALUE;
                showNormalZoomRatio();
                ListenableFuture<Void> listenableFuture =
                        cameraControl.setLinearZoom(percentage);

                Futures.addCallback(listenableFuture, new FutureCallback<Void>() {
                    @Override
                    public void onSuccess(@Nullable Void result) {
                        Log.d(TAG, "setZoomPercentage " + percentage + " onSuccess");
                        showZoomRatioIsAlive();
                    }

                    @Override
                    public void onFailure(@NonNull Throwable t) {
                        Log.d(TAG, "setZoomPercentage " + percentage + " failed, " + t);
                    }
                }, ContextCompat.getMainExecutor(CameraXActivity.this));
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {

            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {

            }
        });

        cameraInfo.getZoomState().removeObservers(this);
        cameraInfo.getZoomState().observe(this,
                state -> {
                    String str = String.format("%.2fx", state.getZoomRatio());
                    mZoomRatioLabel.setText(str);
                    mZoomSeekBar.setProgress((int) (MAX_SEEKBAR_VALUE * state.getLinearZoom()));
                });
    }

    private boolean is2XZoomSupported() {
        CameraInfo cameraInfo = getCameraInfo();
        return cameraInfo != null
                && requireNonNull(cameraInfo.getZoomState().getValue()).getMaxZoomRatio() >= 2.0f;
    }

    private void setUpZoomButton() {
        mZoomIn2XToggle.setOnClickListener(v -> setZoomRatio(2.0f));

        mZoomResetToggle.setOnClickListener(v -> setZoomRatio(1.0f));
    }

    private void setUpPreviewStabilizationButton() {
        mPreviewStabilizationToggle.setOnClickListener(v -> {
            mIsPreviewStabilizationOn = !mIsPreviewStabilizationOn;
            if (mIsPreviewStabilizationOn) {
                showPreviewStabilizationToast("Preview Stabilization On, FOV changes");
            }
            tryBindUseCases();
        });
    }

    private void setUpMirrorModeButton() {
        mMirrorButton.setSelectedItem(mMirrorMode);
        mMirrorButton.setOnItemChangedListener(mirrorMode -> {
            if (mirrorMode != null && mirrorMode != mMirrorMode) {
                mMirrorMode = mirrorMode;
                applyMirrorMode();
            }
        });
    }

    private void applyMirrorMode() {
        VideoCapture<Recorder> videoCapture = getVideoCapture();
        if (videoCapture != null) {
            videoCapture.setMirrorMode(mMirrorMode);
        }
        Preview preview = getPreview();
        if (preview != null) {
            preview.setMirrorMode(mMirrorMode);
        }
    }

    @SuppressWarnings("FutureReturnValueIgnored")
    private void setUpLowLightBoostButton() {
        if (mCamera == null || !mCamera.getCameraInfo().isLowLightBoostSupported()) {
            mLowLightBoostToggle.setVisibility(View.GONE);
            return;
        }
        mLowLightBoostToggle.setVisibility(View.VISIBLE);
        mCamera.getCameraInfo().getLowLightBoostState().removeObservers(this);
        mCamera.getCameraInfo().getLowLightBoostState().observe(
                this,
                state -> {
                    int resId;
                    switch (state) {
                        case LowLightBoostState.INACTIVE:
                            resId = R.string.toggle_low_light_boost_inactive;
                            mLowLightBoostToggle.setChecked(true);
                            break;
                        case LowLightBoostState.ACTIVE:
                            resId = R.string.toggle_low_light_boost_active;
                            mLowLightBoostToggle.setChecked(true);
                            break;
                        default:
                            resId = R.string.toggle_low_light_boost_off;
                            mLowLightBoostToggle.setChecked(false);
                            break;
                    }
                    mLowLightBoostToggle.setText(resId);
                }
        );
        if (mLowLightBoostToggle.hasOnClickListeners()) {
            return;
        }
        mLowLightBoostToggle.setOnClickListener(v -> {
            if (mCamera == null) {
                return;
            }
            Integer llbState = mCamera.getCameraInfo().getLowLightBoostState().getValue();
            boolean isLlbOn = Objects.equals(llbState, LowLightBoostState.ACTIVE)
                    || Objects.equals(llbState, LowLightBoostState.INACTIVE);
            mCamera.getCameraControl().enableLowLightBoostAsync(!isLlbOn);
        });
    }

    void setZoomRatio(float newZoom) {
        if (mCamera == null) {
            return;
        }

        CameraInfo cameraInfo = mCamera.getCameraInfo();
        CameraControl cameraControl = mCamera.getCameraControl();
        float clampedNewZoom = MathUtils.clamp(newZoom,
                requireNonNull(cameraInfo.getZoomState().getValue()).getMinZoomRatio(),
                cameraInfo.getZoomState().getValue().getMaxZoomRatio());

        Log.d(TAG, "setZoomRatio ratio: " + clampedNewZoom);
        showNormalZoomRatio();
        ListenableFuture<Void> listenableFuture = cameraControl.setZoomRatio(
                clampedNewZoom);
        Futures.addCallback(listenableFuture, new FutureCallback<Void>() {
            @Override
            public void onSuccess(@Nullable Void result) {
                Log.d(TAG, "setZoomRatio onSuccess: " + clampedNewZoom);
                showZoomRatioIsAlive();
            }

            @Override
            public void onFailure(@NonNull Throwable t) {
                Log.d(TAG, "setZoomRatio failed, " + t);
            }
        }, ContextCompat.getMainExecutor(CameraXActivity.this));
    }

    @SuppressLint("RestrictedApiAndroidX")
    private void setupViewFinderGestureControls() {
        GestureDetector tapGestureDetector = new GestureDetector(this, onTapGestureListener);
        ZoomGestureDetector scaleDetector = new ZoomGestureDetector(this, mZoomGestureListener);
        mViewFinder.setOnTouchListener((view, e) -> {
            boolean tapEventProcessed = tapGestureDetector.onTouchEvent(e);
            boolean scaleEventProcessed = scaleDetector.onTouchEvent(e);
            return tapEventProcessed || scaleEventProcessed;
        });
    }

    private class SessionMediaUriSet {
        private final Set<Uri> mSessionMediaUris;

        SessionMediaUriSet() {
            mSessionMediaUris = Collections.synchronizedSet(new HashSet<>());
        }

        public void add(@NonNull Uri uri) {
            mSessionMediaUris.add(uri);
        }

        public void deleteAllUris() {
            synchronized (mSessionMediaUris) {
                Iterator<Uri> it = mSessionMediaUris.iterator();
                while (it.hasNext()) {
                    try {
                        getContentResolver().delete(it.next(), null, null);
                    } catch (SecurityException e) {
                        Log.w(TAG, "Cannot delete the content.", e);
                    }
                    it.remove();
                }
            }
        }
    }

    private AspectRatioStrategy getTargetAspectRatioStrategy() {
        if (mTargetAspectRatio == AspectRatio.RATIO_DEFAULT) {
            // Since there's no easy way to get the default aspect ratio strategy,
            // resolution selector default builder is used.
            return new ResolutionSelector.Builder().build().getAspectRatioStrategy();
        }
        return new AspectRatioStrategy(mTargetAspectRatio, AspectRatioStrategy.FALLBACK_RULE_AUTO);
    }

    private static class DynamicRangeUi {

        enum State {
            // Button can be selected to choose dynamic range
            CONFIGURABLE,
            // Button is visible, but cannot be selected
            VISIBLE,
            // Button is not visible, cannot be selected
            HIDDEN
        }

        private State mState = State.HIDDEN;

        private final Button mButtonDynamicRange;

        DynamicRangeUi(@NonNull Button buttonDynamicRange) {
            mButtonDynamicRange = buttonDynamicRange;
        }

        void setState(@NonNull State newState) {
            if (newState != mState) {
                mState = newState;
                switch (newState) {
                    case HIDDEN: {
                        mButtonDynamicRange.setEnabled(false);
                        mButtonDynamicRange.setVisibility(View.INVISIBLE);
                        break;
                    }
                    case VISIBLE: {
                        mButtonDynamicRange.setEnabled(false);
                        mButtonDynamicRange.setVisibility(View.VISIBLE);
                        break;
                    }
                    case CONFIGURABLE: {
                        mButtonDynamicRange.setEnabled(true);
                        mButtonDynamicRange.setVisibility(View.VISIBLE);
                        break;
                    }
                }
            }
        }

        @NonNull Button getButton() {
            return mButtonDynamicRange;
        }

        void setDisplayedDynamicRange(@NonNull DynamicRange dynamicRange) {
            int resId = R.string.toggle_video_dyn_rng_unknown;
            for (DynamicRangeUiData uiData : DYNAMIC_RANGE_UI_DATA) {
                if (Objects.equals(dynamicRange, uiData.mDynamicRange)) {
                    resId = uiData.mToggleLabelRes;
                    break;
                }
            }
            mButtonDynamicRange.setText(resId);
        }
    }

    @UiThread
    private static class RecordUi {

        enum State {
            IDLE, RECORDING, PAUSED, STOPPING
        }

        private final Button mButtonRecord;
        private final Button mButtonPause;
        private final TextView mTextStats;
        private final Button mButtonQuality;
        private final ToggleButton mButtonPersistent;
        private final ImageButton mButtonMute;
        private boolean mEnabled = false;
        private State mState = State.IDLE;
        private final Consumer<State> mNewStateConsumer;

        RecordUi(@NonNull Button buttonRecord, @NonNull Button buttonPause,
                @NonNull TextView textStats, @NonNull Button buttonQuality,
                @NonNull ToggleButton buttonPersistent, @NonNull ImageButton buttonMute,
                @NonNull Consumer<State> onNewState) {
            mButtonRecord = buttonRecord;
            mButtonPause = buttonPause;
            mTextStats = textStats;
            mButtonQuality = buttonQuality;
            mButtonPersistent = buttonPersistent;
            mButtonMute = buttonMute;
            mNewStateConsumer = onNewState;
        }

        void setEnabled(boolean enabled) {
            mEnabled = enabled;
            if (enabled) {
                mTextStats.setText("");
                mTextStats.setVisibility(View.VISIBLE);
                mButtonQuality.setVisibility(View.VISIBLE);
                mButtonPersistent.setVisibility(View.VISIBLE);
                mButtonMute.setVisibility(View.VISIBLE);
                updateUi();
            } else {
                mButtonRecord.setText("Record");
                mButtonRecord.setEnabled(false);
                mButtonPause.setVisibility(View.INVISIBLE);
                mButtonQuality.setVisibility(View.GONE);
                mTextStats.setVisibility(View.GONE);
                mButtonPersistent.setVisibility(View.GONE);
                mButtonMute.setVisibility(View.GONE);
            }
        }

        void setState(@NonNull State state) {
            if (state != mState) {
                mState = state;
                updateUi();
                mNewStateConsumer.accept(state);
            }
        }

        @NonNull State getState() {
            return mState;
        }

        void hideUi() {
            mButtonRecord.setVisibility(View.GONE);
            mButtonPause.setVisibility(View.GONE);
            mTextStats.setVisibility(View.GONE);
            mButtonPersistent.setVisibility(View.GONE);
            mButtonMute.setVisibility(View.GONE);
        }

        private void updateUi() {
            if (!mEnabled) {
                return;
            }
            switch (mState) {
                case IDLE:
                    mButtonRecord.setText("Record");
                    mButtonRecord.setEnabled(true);
                    mButtonPause.setText("Pause");
                    mButtonPause.setVisibility(View.INVISIBLE);
                    mButtonPersistent.setEnabled(true);
                    mButtonMute.setEnabled(true);
                    mButtonQuality.setEnabled(true);
                    break;
                case RECORDING:
                    mButtonRecord.setText("Stop");
                    mButtonRecord.setEnabled(true);
                    mButtonPause.setText("Pause");
                    mButtonPause.setVisibility(View.VISIBLE);
                    mButtonPersistent.setEnabled(false);
                    mButtonMute.setEnabled(true);
                    mButtonQuality.setEnabled(false);
                    break;
                case STOPPING:
                    mButtonRecord.setText("Saving");
                    mButtonRecord.setEnabled(false);
                    mButtonPause.setText("Pause");
                    mButtonPause.setVisibility(View.INVISIBLE);
                    mButtonPersistent.setEnabled(false);
                    mButtonMute.setEnabled(false);
                    mButtonQuality.setEnabled(true);
                    break;
                case PAUSED:
                    mButtonRecord.setText("Stop");
                    mButtonRecord.setEnabled(true);
                    mButtonPause.setText("Resume");
                    mButtonPause.setVisibility(View.VISIBLE);
                    mButtonPersistent.setEnabled(false);
                    mButtonMute.setEnabled(true);
                    mButtonQuality.setEnabled(true);
                    break;
            }
        }

        Button getButtonRecord() {
            return mButtonRecord;
        }

        Button getButtonPause() {
            return mButtonPause;
        }

        TextView getTextStats() {
            return mTextStats;
        }

        @NonNull Button getButtonQuality() {
            return mButtonQuality;
        }

        ToggleButton getButtonPersistent() {
            return mButtonPersistent;
        }

        ImageButton getButtonMute() {
            return mButtonMute;
        }
    }

    Preview getPreview() {
        return findUseCase(Preview.class);
    }

    ImageAnalysis getImageAnalysis() {
        return findUseCase(ImageAnalysis.class);
    }

    ImageCapture getImageCapture() {
        return findUseCase(ImageCapture.class);
    }

    @Nullable View getViewFinder() {
        return mViewFinder;
    }

    /**
     * Returns the error message of the last take picture action if any error occurs. Returns
     * null if no error occurs.
     */
    @VisibleForTesting
    @Nullable String getLastTakePictureErrorMessage() {
        return mLastTakePictureErrorMessage;
    }

    @VisibleForTesting
    void cleanTakePictureErrorMessage() {
        mLastTakePictureErrorMessage = null;
    }

    /**
     * Returns the error message of the last video recording action if any error occurs. Returns
     * null if no error occurs.
     */
    @VisibleForTesting
    @Nullable String getLastVideoRecordingErrorMessage() {
        return mLastVideoRecordingErrorMessage;
    }

    @VisibleForTesting
    void cleanVideoRecordingErrorMessage() {
        mLastVideoRecordingErrorMessage = null;
    }

    private @Nullable String getVideoRecordingErrorMessage(
            @VideoRecordEvent.Finalize.VideoRecordError int error) {
        switch (error) {
            case ERROR_NONE:
                return null;
            case VideoRecordEvent.Finalize.ERROR_UNKNOWN:
                return "ERROR_UNKNOWN";
            case ERROR_FILE_SIZE_LIMIT_REACHED:
                return "ERROR_FILE_SIZE_LIMIT_REACHED";
            case ERROR_INSUFFICIENT_STORAGE:
                return "ERROR_INSUFFICIENT_STORAGE";
            case ERROR_INVALID_OUTPUT_OPTIONS:
                return "ERROR_INVALID_OUTPUT_OPTIONS";
            case ERROR_ENCODING_FAILED:
                return "ERROR_ENCODING_FAILED";
            case ERROR_RECORDER_ERROR:
                return "ERROR_RECORDER_ERROR";
            case ERROR_NO_VALID_DATA:
                return "ERROR_NO_VALID_DATA";
            case ERROR_SOURCE_INACTIVE:
                return "ERROR_SOURCE_INACTIVE";
            case ERROR_DURATION_LIMIT_REACHED:
                return "ERROR_DURATION_LIMIT_REACHED";
            case ERROR_RECORDING_GARBAGE_COLLECTED:
                return "ERROR_RECORDING_GARBAGE_COLLECTED";
        }

        // Should never reach here, but just in case...
        return "Unknown(" + error + ")";
    }

    @SuppressWarnings("unchecked")
    VideoCapture<Recorder> getVideoCapture() {
        return findUseCase(VideoCapture.class);
    }

    @VisibleForTesting
    void setVideoCaptureAutoStopLength(long autoStopLengthInMs) {
        mVideoCaptureAutoStopLength = autoStopLengthInMs;
    }

    /**
     * Finds the use case by the given class.
     */
    private <T extends UseCase> @Nullable T findUseCase(Class<T> useCaseSubclass) {
        if (mUseCases != null) {
            for (UseCase useCase : mUseCases) {
                if (useCaseSubclass.isInstance(useCase)) {
                    return useCaseSubclass.cast(useCase);
                }
            }
        }
        return null;
    }

    @VisibleForTesting
    public @Nullable Camera getCamera() {
        return mCamera;
    }

    @VisibleForTesting
    @Nullable CameraInfo getCameraInfo() {
        return mCamera != null ? mCamera.getCameraInfo() : null;
    }

    @VisibleForTesting
    @Nullable CameraControl getCameraControl() {
        return mCamera != null ? mCamera.getCameraControl() : null;
    }

    private static @NonNull String getQualityIconName(@Nullable Quality quality) {
        if (quality == QUALITY_AUTO) {
            return "Auto";
        } else if (quality == Quality.UHD) {
            return "UHD";
        } else if (quality == Quality.QHD) {
            return "QHD";
        } else if (quality == Quality.FHD) {
            return "FHD";
        } else if (quality == Quality.HD) {
            return "HD";
        } else if (quality == Quality.SD) {
            return "SD";
        }
        return "?";
    }

    private static @NonNull String getQualityMenuItemName(@Nullable Quality quality) {
        if (quality == QUALITY_AUTO) {
            return "Auto";
        } else if (quality == Quality.UHD) {
            return "UHD (2160P)";
        } else if (quality == Quality.QHD) {
            return "QHD (1440P)";
        } else if (quality == Quality.FHD) {
            return "FHD (1080P)";
        } else if (quality == Quality.HD) {
            return "HD (720P)";
        } else if (quality == Quality.SD) {
            return "SD (480P)";
        }
        return "Unknown quality";
    }

    private static int qualityToItemId(@Nullable Quality quality) {
        if (quality == QUALITY_AUTO) {
            return 0;
        } else if (quality == Quality.UHD) {
            return 1;
        } else if (quality == Quality.QHD) {
            return 2;
        } else if (quality == Quality.FHD) {
            return 3;
        } else if (quality == Quality.HD) {
            return 4;
        } else if (quality == Quality.SD) {
            return 5;
        } else {
            throw new IllegalArgumentException("Undefined quality: " + quality);
        }
    }

    private static @Nullable Quality itemIdToQuality(int itemId) {
        switch (itemId) {
            case 0:
                return QUALITY_AUTO;
            case 1:
                return Quality.UHD;
            case 2:
                return Quality.QHD;
            case 3:
                return Quality.FHD;
            case 4:
                return Quality.HD;
            case 5:
                return Quality.SD;
            default:
                throw new IllegalArgumentException("Undefined item id: " + itemId);
        }
    }

    private static @NonNull String getDynamicRangeMenuItemName(@NonNull DynamicRange dynamicRange) {
        String menuItemName = dynamicRange.toString();
        for (DynamicRangeUiData uiData : DYNAMIC_RANGE_UI_DATA) {
            if (Objects.equals(dynamicRange, uiData.mDynamicRange)) {
                menuItemName = uiData.mMenuItemName;
                break;
            }
        }
        return menuItemName;
    }

    private static int dynamicRangeToItemId(@NonNull DynamicRange dynamicRange) {
        int itemId = -1;
        for (int i = 0; i < DYNAMIC_RANGE_UI_DATA.size(); i++) {
            DynamicRangeUiData uiData = DYNAMIC_RANGE_UI_DATA.get(i);
            if (Objects.equals(dynamicRange, uiData.mDynamicRange)) {
                itemId = i;
                break;
            }
        }
        if (itemId == -1) {
            throw new IllegalArgumentException("Unsupported dynamic range: " + dynamicRange);
        }
        return itemId;
    }

    private static @NonNull DynamicRange itemIdToDynamicRange(int itemId) {
        if (itemId < 0 || itemId >= DYNAMIC_RANGE_UI_DATA.size()) {
            throw new IllegalArgumentException("Undefined item id: " + itemId);
        }
        return DYNAMIC_RANGE_UI_DATA.get(itemId).mDynamicRange;
    }

    @SuppressLint("RestrictedApiAndroidX")
    private static @NonNull String getImageOutputFormatIconName(
            @ImageCapture.OutputFormat int format) {
        if (format == OUTPUT_FORMAT_JPEG) {
            return "Jpeg";
        } else if (format == OUTPUT_FORMAT_JPEG_ULTRA_HDR) {
            return "Ultra HDR";
        } else if (format == OUTPUT_FORMAT_RAW) {
            return "Raw";
        } else if (format == OUTPUT_FORMAT_RAW_JPEG) {
            return "Raw + Jpeg";
        }
        return "?";
    }

    @SuppressLint("RestrictedApiAndroidX")
    private static @NonNull String getImageOutputFormatMenuItemName(
            @ImageCapture.OutputFormat int format) {
        if (format == OUTPUT_FORMAT_JPEG) {
            return "Jpeg";
        } else if (format == OUTPUT_FORMAT_JPEG_ULTRA_HDR) {
            return "Ultra HDR";
        } else if (format == OUTPUT_FORMAT_RAW) {
            return "Raw";
        } else if (format == OUTPUT_FORMAT_RAW_JPEG) {
            return "Raw + Jpeg";
        }
        return "Unknown format";
    }

    @SuppressLint("RestrictedApiAndroidX")
    private static int imageOutputFormatToItemId(@ImageCapture.OutputFormat int format) {
        if (format == OUTPUT_FORMAT_JPEG) {
            return 0;
        } else if (format == OUTPUT_FORMAT_JPEG_ULTRA_HDR) {
            return 1;
        } else if (format == OUTPUT_FORMAT_RAW) {
            return 2;
        } else if (format == OUTPUT_FORMAT_RAW_JPEG) {
            return 3;
        } else {
            throw new IllegalArgumentException("Undefined output format: " + format);
        }
    }

    @SuppressLint("RestrictedApiAndroidX")
    @ImageCapture.OutputFormat
    private static int itemIdToImageOutputFormat(int itemId) {
        switch (itemId) {
            case 0:
                return OUTPUT_FORMAT_JPEG;
            case 1:
                return OUTPUT_FORMAT_JPEG_ULTRA_HDR;
            case 2:
                return OUTPUT_FORMAT_RAW;
            case 3:
                return OUTPUT_FORMAT_RAW_JPEG;
            default:
                throw new IllegalArgumentException("Undefined item id: " + itemId);
        }
    }

    private boolean isFrontCamera() {
        return Objects.requireNonNull(getCameraInfo()).getLensFacing()
                == CameraSelector.LENS_FACING_FRONT;
    }

    private static boolean isLegacyDevice(@NonNull CameraInfo cameraInfo) {
        return isCamera2LegacyDevice(cameraInfo);
    }

    @OptIn(markerClass = ExperimentalCamera2Interop.class)
    @SuppressWarnings("deprecation")
    private static boolean isCamera2LegacyDevice(@NonNull CameraInfo cameraInfo) {
        return Camera2CameraInfo.from(cameraInfo).getCameraCharacteristic(
                CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL
        ) == CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY;
    }

    private static @NonNull String getCameraId(@NonNull CameraInfo cameraInfo) {
        return getCamera2CameraId(cameraInfo);
    }

    @OptIn(markerClass = ExperimentalCamera2Interop.class)
    @SuppressWarnings("deprecation")
    private static @NonNull String getCamera2CameraId(@NonNull CameraInfo cameraInfo) {
        return Camera2CameraInfo.from(cameraInfo).getCameraId();
    }

    private static final class DynamicRangeUiData {
        private DynamicRangeUiData(
                @NonNull DynamicRange dynamicRange,
                @NonNull String menuItemName,
                int toggleLabelRes) {
            mDynamicRange = dynamicRange;
            mMenuItemName = menuItemName;
            mToggleLabelRes = toggleLabelRes;
        }

        DynamicRange mDynamicRange;
        String mMenuItemName;
        int mToggleLabelRes;
    }

    @RequiresApi(26)
    static class Api26Impl {
        private Api26Impl() {
            // This class is not instantiable.
        }

        static void setColorMode(@NonNull Window window, int colorMode) {
            window.setColorMode(colorMode);
        }

    }

    private static final class CameraSwitcher {
        private int mCurrentSelectorIndex = 0;
        private String mLaunchCameraId = null;
        private String mLaunchDirection = null;
        private final ArrayList<CameraSelectorInfo> mCameraSelectorInfos = new ArrayList<>();

        public void updateCameraInfos(@Nullable List<CameraInfo> cameraInfos) {
            mCameraSelectorInfos.clear();
            if (cameraInfos != null) {
                for (CameraInfo info : cameraInfos) {
                    mCameraSelectorInfos.add(
                            new CameraSelectorInfo(info.getCameraSelector(), info.getLensFacing(),
                                    getCameraId(info)));
                }
            }
            updateIndex();
        }

        public void onLaunchCameraIdUpdated(@Nullable String launchCameraId) {
            mLaunchCameraId = launchCameraId;
            updateIndex();
        }

        public void onLaunchDirectionUpdated(@Nullable String launchDirection) {
            mLaunchDirection = launchDirection;
            updateIndex();
        }

        private void updateIndex() {
            if (mCameraSelectorInfos.isEmpty()) {
                mCurrentSelectorIndex = 0;
                return;
            }

            if (mLaunchCameraId != null) {
                for (int i = 0; i < mCameraSelectorInfos.size(); i++) {
                    if (Objects.equals(mLaunchCameraId, mCameraSelectorInfos.get(i).mCameraId)) {
                        mCurrentSelectorIndex = i;
                        mLaunchCameraId = null;
                        break;
                    }
                }
            } else if (mLaunchDirection != null) {
                int targetLensFacing = mLaunchDirection.equals(BACKWARD)
                        ? CameraSelector.LENS_FACING_BACK : CameraSelector.LENS_FACING_FRONT;
                for (int i = 0; i < mCameraSelectorInfos.size(); i++) {
                    if (targetLensFacing == mCameraSelectorInfos.get(i).mLensFacing) {
                        mCurrentSelectorIndex = i;
                        mLaunchDirection = null;
                        break;
                    }
                }
            }

            if (mCurrentSelectorIndex >= mCameraSelectorInfos.size()) {
                mCurrentSelectorIndex = mCameraSelectorInfos.size() - 1;
            }
        }

        public @NonNull CameraSelector getCurrentSelector() {
            if (mCameraSelectorInfos.isEmpty()) {
                return CameraSelector.DEFAULT_BACK_CAMERA;
            }

            return mCameraSelectorInfos.get(mCurrentSelectorIndex).mSelector;
        }

        public @NonNull CameraSelector getNextSelector() {
            if (mCameraSelectorInfos.isEmpty()) {
                return CameraSelector.DEFAULT_BACK_CAMERA;
            }

            mCurrentSelectorIndex = (mCurrentSelectorIndex + 1) % mCameraSelectorInfos.size();
            return mCameraSelectorInfos.get(mCurrentSelectorIndex).mSelector;
        }

        @NonNull
        public CameraSelector getNextLensFacingSelector() {
            if (mCameraSelectorInfos.isEmpty()) {
                return CameraSelector.DEFAULT_BACK_CAMERA;
            }
            if (mCameraSelectorInfos.size() == 1) {
                return mCameraSelectorInfos.get(mCurrentSelectorIndex).mSelector; // Only one camera
            }

            int initialIndex = mCurrentSelectorIndex;
            @CameraSelector.LensFacing int currentLensFacing =
                    mCameraSelectorInfos.get(initialIndex).mLensFacing;
            int newIndex = (initialIndex + 1) % mCameraSelectorInfos.size();
            while (newIndex != initialIndex) {
                if (currentLensFacing != mCameraSelectorInfos.get(newIndex).mLensFacing) {
                    mCurrentSelectorIndex = newIndex;
                    return mCameraSelectorInfos.get(newIndex).mSelector;
                }
                newIndex = (newIndex + 1) % mCameraSelectorInfos.size();
            }
            // If loop completes, no camera with a different lens facing was found.
            return mCameraSelectorInfos.get(initialIndex).mSelector;
        }

        private static final class CameraSelectorInfo {
            public final CameraSelector mSelector;
            public @CameraSelector.LensFacing final int mLensFacing;
            public final String mCameraId;

            CameraSelectorInfo(@NonNull CameraSelector selector,
                    @CameraSelector.LensFacing int lensFacing,
                    @NonNull String cameraId) {
                mSelector = selector;
                mLensFacing = lensFacing;
                mCameraId = cameraId;
            }
        }
    }
}
