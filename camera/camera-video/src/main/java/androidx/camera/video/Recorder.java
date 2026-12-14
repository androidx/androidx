/*
 * Copyright 2021 The Android Open Source Project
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

package androidx.camera.video;

import static android.media.MediaFormat.MIMETYPE_AUDIO_AAC;
import static android.media.MediaFormat.MIMETYPE_AUDIO_AMR_NB;
import static android.media.MediaFormat.MIMETYPE_AUDIO_AMR_WB;
import static android.media.MediaFormat.MIMETYPE_AUDIO_OPUS;
import static android.media.MediaFormat.MIMETYPE_AUDIO_VORBIS;
import static android.media.MediaFormat.MIMETYPE_VIDEO_APV;
import static android.media.MediaFormat.MIMETYPE_VIDEO_AV1;
import static android.media.MediaFormat.MIMETYPE_VIDEO_AVC;
import static android.media.MediaFormat.MIMETYPE_VIDEO_DOLBY_VISION;
import static android.media.MediaFormat.MIMETYPE_VIDEO_H263;
import static android.media.MediaFormat.MIMETYPE_VIDEO_HEVC;
import static android.media.MediaFormat.MIMETYPE_VIDEO_MPEG4;
import static android.media.MediaFormat.MIMETYPE_VIDEO_VP8;
import static android.media.MediaFormat.MIMETYPE_VIDEO_VP9;

import static androidx.camera.core.impl.SessionConfig.SESSION_TYPE_HIGH_SPEED;
import static androidx.camera.video.AudioStats.AUDIO_AMPLITUDE_NONE;
import static androidx.camera.video.MediaConstants.MIME_TYPE_UNSPECIFIED;
import static androidx.camera.video.VideoRecordEvent.Finalize.ERROR_DURATION_LIMIT_REACHED;
import static androidx.camera.video.VideoRecordEvent.Finalize.ERROR_ENCODING_FAILED;
import static androidx.camera.video.VideoRecordEvent.Finalize.ERROR_FILE_SIZE_LIMIT_REACHED;
import static androidx.camera.video.VideoRecordEvent.Finalize.ERROR_INSUFFICIENT_STORAGE;
import static androidx.camera.video.VideoRecordEvent.Finalize.ERROR_INVALID_OUTPUT_OPTIONS;
import static androidx.camera.video.VideoRecordEvent.Finalize.ERROR_NONE;
import static androidx.camera.video.VideoRecordEvent.Finalize.ERROR_NO_VALID_DATA;
import static androidx.camera.video.VideoRecordEvent.Finalize.ERROR_RECORDER_ERROR;
import static androidx.camera.video.VideoRecordEvent.Finalize.ERROR_SOURCE_INACTIVE;
import static androidx.camera.video.VideoRecordEvent.Finalize.ERROR_UNKNOWN;
import static androidx.camera.video.VideoRecordEvent.Finalize.VideoRecordError;
import static androidx.camera.video.internal.DebugUtils.readableUs;
import static androidx.camera.video.internal.config.AudioConfigUtil.resolveAudioEncoderConfig;
import static androidx.camera.video.internal.config.AudioConfigUtil.resolveAudioSettings;
import static androidx.camera.video.internal.config.AudioConfigUtil.resolvePrivacySensitive;
import static androidx.camera.video.internal.config.MediaConfigUtil.outputFormatToMuxerFormat;
import static androidx.camera.video.internal.config.VideoConfigUtil.resolveVideoEncoderConfig;
import static androidx.camera.video.internal.config.VideoConfigUtil.workaroundDataSpaceIfRequired;
import static androidx.camera.video.internal.utils.StorageUtil.formatSize;
import static androidx.camera.video.internal.utils.StorageUtil.isStorageFullException;
import static androidx.core.util.Preconditions.checkArgument;
import static androidx.core.util.Preconditions.checkNotNull;

import static java.lang.annotation.RetentionPolicy.SOURCE;
import static java.util.Arrays.asList;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.location.Location;
import android.media.AudioDeviceInfo;
import android.media.CamcorderProfile;
import android.media.MediaFormat;
import android.media.MediaScannerConnection;
import android.media.MicrophoneDirection;
import android.net.Uri;
import android.os.Build;
import android.os.ParcelFileDescriptor;
import android.provider.MediaStore;
import android.util.Range;
import android.util.Rational;
import android.util.Size;
import android.view.Surface;

import androidx.annotation.GuardedBy;
import androidx.annotation.IntDef;
import androidx.annotation.IntRange;
import androidx.annotation.OptIn;
import androidx.annotation.RequiresApi;
import androidx.annotation.RequiresPermission;
import androidx.annotation.RestrictTo;
import androidx.annotation.VisibleForTesting;
import androidx.camera.core.AspectRatio;
import androidx.camera.core.CameraInfo;
import androidx.camera.core.DynamicRange;
import androidx.camera.core.Logger;
import androidx.camera.core.SurfaceRequest;
import androidx.camera.core.impl.CameraInfoInternal;
import androidx.camera.core.impl.MutableStateObservable;
import androidx.camera.core.impl.Observable;
import androidx.camera.core.impl.StateObservable;
import androidx.camera.core.impl.Timebase;
import androidx.camera.core.impl.annotation.ExecutedBy;
import androidx.camera.core.impl.utils.CloseGuardHelper;
import androidx.camera.core.impl.utils.executor.CameraXExecutors;
import androidx.camera.core.impl.utils.futures.FutureCallback;
import androidx.camera.core.impl.utils.futures.Futures;
import androidx.camera.core.internal.utils.ArrayRingBuffer;
import androidx.camera.core.internal.utils.RingBuffer;
import androidx.camera.video.StreamInfo.StreamState;
import androidx.camera.video.internal.OutputStorage;
import androidx.camera.video.internal.OutputStorageImpl;
import androidx.camera.video.internal.PauseResumeDataProcessor;
import androidx.camera.video.internal.VideoValidatedEncoderProfilesProxy;
import androidx.camera.video.internal.audio.AudioSettings;
import androidx.camera.video.internal.audio.AudioSource;
import androidx.camera.video.internal.audio.AudioSourceAccessException;
import androidx.camera.video.internal.audio.AudioStreamFactory;
import androidx.camera.video.internal.audio.AudioStreamImpl;
import androidx.camera.video.internal.config.AudioMimeInfo;
import androidx.camera.video.internal.config.MediaConfigUtil;
import androidx.camera.video.internal.config.MediaInfo;
import androidx.camera.video.internal.config.VideoMimeInfo;
import androidx.camera.video.internal.encoder.AudioEncoderConfig;
import androidx.camera.video.internal.encoder.AudioEncoderFactory;
import androidx.camera.video.internal.encoder.AudioEncoderInfo;
import androidx.camera.video.internal.encoder.BufferCopiedEncodedData;
import androidx.camera.video.internal.encoder.DefaultAudioEncoderFactory;
import androidx.camera.video.internal.encoder.DefaultVideoEncoderFactory;
import androidx.camera.video.internal.encoder.EncodeException;
import androidx.camera.video.internal.encoder.EncodedData;
import androidx.camera.video.internal.encoder.Encoder;
import androidx.camera.video.internal.encoder.EncoderCallback;
import androidx.camera.video.internal.encoder.EncoderImpl;
import androidx.camera.video.internal.encoder.InvalidConfigException;
import androidx.camera.video.internal.encoder.OutputConfig;
import androidx.camera.video.internal.encoder.SystemTimeProvider;
import androidx.camera.video.internal.encoder.TimeProvider;
import androidx.camera.video.internal.encoder.VideoEncoderConfig;
import androidx.camera.video.internal.encoder.VideoEncoderFactory;
import androidx.camera.video.internal.encoder.VideoEncoderInfo;
import androidx.camera.video.internal.muxer.Media3MuxerImpl;
import androidx.camera.video.internal.muxer.MediaMuxerImpl;
import androidx.camera.video.internal.muxer.Muxer;
import androidx.camera.video.internal.muxer.MuxerException;
import androidx.camera.video.internal.muxer.MuxerFactory;
import androidx.camera.video.internal.utils.CodecUtil;
import androidx.camera.video.internal.utils.OutputUtil;
import androidx.concurrent.futures.CallbackToFutureAdapter;
import androidx.core.util.Consumer;
import androidx.core.util.Preconditions;

import com.google.auto.value.AutoValue;
import com.google.common.util.concurrent.ListenableFuture;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.io.File;
import java.io.IOException;
import java.lang.annotation.Retention;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/**
 * An implementation of {@link VideoOutput} for starting video recordings that are saved
 * to a {@link File}, {@link ParcelFileDescriptor}, or {@link MediaStore}.
 *
 * <p>A recorder can be used to save the video frames sent from the {@link VideoCapture} use case
 * in common recording formats such as MPEG4.
 *
 * <p>Usage example of setting up {@link VideoCapture} with a recorder as output:
 * <pre>
 * ProcessCameraProvider cameraProvider = ...;
 * CameraSelector cameraSelector = ...;
 * ...
 * // Create our preview to show on screen
 * Preview preview = new Preview.Builder.build();
 * // Create the video capture use case with a Recorder as the output
 * VideoCapture<Recorder> videoCapture = VideoCapture.withOutput(new Recorder.Builder().build());
 *
 * // Bind use cases to Fragment/Activity lifecycle
 * cameraProvider.bindToLifecycle(this, cameraSelector, preview, videoCapture);
 * </pre>
 *
 * <p>Once the recorder is attached to a video source as a {@link VideoOutput}, e.g. using it to
 * create a {@link VideoCapture} by calling {@link VideoCapture#withOutput(VideoOutput)}, a new
 * recording can be generated with one of the {@code prepareRecording} methods, such as
 * {@link #prepareRecording(Context, MediaStoreOutputOptions)}. The {@link PendingRecording} class
 * then can be used to adjust per-recording settings and to start the recording. It also requires
 * passing a listener to {@link PendingRecording#start(Executor, Consumer)} to
 * listen for {@link VideoRecordEvent}s such as {@link VideoRecordEvent.Start},
 * {@link VideoRecordEvent.Pause}, {@link VideoRecordEvent.Resume}, and
 * {@link VideoRecordEvent.Finalize}. This listener will also receive regular recording status
 * updates via the {@link VideoRecordEvent.Status} event.
 *
 * <p>Attaching a single Recorder instance to multiple video sources at the same time may causes
 * unexpected behaviors and is not recommended.
 *
 * <p>A recorder can also capture and save audio alongside video. The audio must be explicitly
 * enabled with {@link PendingRecording#withAudioEnabled()} before starting the recording.
 *
 * @see VideoCapture#withOutput(VideoOutput)
 * @see PendingRecording
 */
public final class Recorder implements VideoOutput {

    private static final String TAG = "Recorder";

    /**
     * Video capabilities are derived from {@link CamcorderProfile}.
     *
     * <p>The {@link Quality} supported by the video capabilities of this source are determined by
     * the device's {@link CamcorderProfile}. This means that the quality of recorded videos is
     * guaranteed by the device manufacturer. This is the recommended type for recording
     * high-quality video.
     *
     * @see Builder#setVideoCapabilitiesSource(int)
     */
    public static final int VIDEO_CAPABILITIES_SOURCE_CAMCORDER_PROFILE = 0;

    /**
     * Video capabilities are derived from codec capabilities.
     *
     * <p>The {@link Quality} supported by the video capabilities of this source are determined by
     * the codec capabilities. However, the recorded videos is not guaranteed. For example, there
     * may be frame drops due to thermal throttling or memory pressure.
     * Therefore, it is recommended to use {@link #VIDEO_CAPABILITIES_SOURCE_CAMCORDER_PROFILE}
     * unless there is a specific reason. A common use case is when the application strives to
     * record UHD video whenever feasible, but the device's {@link CamcorderProfile} does not
     * include a UHD quality setting, even though the codec is capable of recording UHD video.
     *
     * @see Builder#setVideoCapabilitiesSource(int)
     */
    public static final int VIDEO_CAPABILITIES_SOURCE_CODEC_CAPABILITIES = 1;

    @RestrictTo(RestrictTo.Scope.LIBRARY)
    @Retention(SOURCE)
    @IntDef({VIDEO_CAPABILITIES_SOURCE_CAMCORDER_PROFILE,
            VIDEO_CAPABILITIES_SOURCE_CODEC_CAPABILITIES})
    @interface VideoCapabilitiesSource {
    }

    /** Regular type video recording. */
    static final int VIDEO_RECORDING_TYPE_REGULAR = 1;

    /** High-speed type video recording. */
    static final int VIDEO_RECORDING_TYPE_HIGH_SPEED = 2;

    @Retention(SOURCE)
    @IntDef({VIDEO_RECORDING_TYPE_REGULAR,
            VIDEO_RECORDING_TYPE_HIGH_SPEED})
    @interface VideoRecordingType {
    }

    enum State {
        /**
         * The Recorder is being configured.
         *
         * <p>The Recorder will reach this state whenever it is waiting for a surface request.
         */
        CONFIGURING,
        /**
         * There's a recording waiting for being started.
         *
         * <p>The Recorder will reach this state whenever a recording can not be serviced
         * immediately.
         */
        PENDING_RECORDING,
        /**
         * There's a recording waiting for being paused.
         *
         * <p>The Recorder will reach this state whenever a recording can not be serviced
         * immediately.
         */
        PENDING_PAUSED,
        /**
         * The Recorder is idling and ready to start a new recording.
         */
        IDLING,
        /**
         * There's a running recording and the Recorder is producing output.
         */
        RECORDING,
        /**
         * There's a running recording and it's paused.
         */
        PAUSED,
        /**
         * There's a recording being stopped.
         */
        STOPPING,
        /**
         * There's a running recording and the Recorder is being reset.
         */
        RESETTING,
        /**
         * The Recorder encountered errors and any operation will attempt will throw an
         * {@link IllegalStateException}. Users can handle the error by monitoring
         * {@link VideoRecordEvent}.
         */
        ERROR
    }

    enum AudioState {
        /**
         * The audio is being initializing.
         */
        INITIALIZING,
        /**
         * The audio has been initialized and is waiting for a new recording to be started.
         */
        IDLING,
        /**
         * Audio recording is disabled for the running recording.
         */
        DISABLED,
        /**
         * Audio recording is enabled for the running recording.
         */
        ENABLED,
        /**
         * The audio encoder encountered errors.
         */
        ERROR_ENCODER,
        /**
         * The audio source encountered errors.
         */
        ERROR_SOURCE,
    }

    /**
     * The subset of states considered pending states.
     */
    private static final Set<State> PENDING_STATES =
            Collections.unmodifiableSet(EnumSet.of(State.PENDING_RECORDING, State.PENDING_PAUSED));

    /**
     * The subset of states which are valid non-pending states while in a pending state.
     *
     * <p>All other states should not be possible if in a PENDING_* state. Pending states are
     * meant to be transient states that occur while waiting for another operation to finish.
     */
    private static final Set<State> VALID_NON_PENDING_STATES_WHILE_PENDING =
            Collections.unmodifiableSet(EnumSet.of(
                    State.CONFIGURING, // Waiting for camera before starting recording.
                    State.IDLING, // Waiting for sequential executor to start pending recording.
                    State.RESETTING, // Waiting for camera/encoders to reset before starting.
                    State.STOPPING, // Waiting for previous recording to finalize before starting.
                    State.ERROR // Waiting for re-initialization before starting.
            ));

    // Refer to https://developer.android.com/reference/androidx/media3/muxer/Mp4Muxer + VP8
    // Note: All MIME types in this list must be lowercase to ensure case-sensitive lookups in
    // getSupportedVideoFormats()/getSupportedAudioFormats() function correctly.
    //
    // IMPORTANT: When adding or removing MIME types here, please also update the Javadoc for
    // setVideoMimeType() and setAudioMimeType() to keep the public documentation in sync with
    // the internal allowlist.
    @VisibleForTesting
    static final List<String> SUPPORTED_VIDEO_MIME_TYPES = Arrays.asList(
            MIMETYPE_VIDEO_AV1,
            MIMETYPE_VIDEO_MPEG4,
            MIMETYPE_VIDEO_H263,
            MIMETYPE_VIDEO_AVC,
            MIMETYPE_VIDEO_HEVC,
            MIMETYPE_VIDEO_VP8,
            MIMETYPE_VIDEO_VP9,
            MIMETYPE_VIDEO_APV,
            MIMETYPE_VIDEO_DOLBY_VISION
    );
    @VisibleForTesting
    static final List<String> SUPPORTED_AUDIO_MIME_TYPES = Arrays.asList(
            MIMETYPE_AUDIO_AAC,
            MIMETYPE_AUDIO_AMR_NB,
            MIMETYPE_AUDIO_AMR_WB,
            MIMETYPE_AUDIO_OPUS,
            MIMETYPE_AUDIO_VORBIS
    );

    /**
     * Default quality selector for recordings.
     *
     * <p>The default quality selector chooses a video quality suitable for recordings based on
     * device and compatibility constraints. It is equivalent to:
     * <pre>{@code
     * QualitySelector.fromOrderedList(Arrays.asList(Quality.FHD, Quality.HD, Quality.SD),
     *         FallbackStrategy.higherQualityOrLowerThan(Quality.FHD));
     * }</pre>
     *
     * @see QualitySelector
     */
    public static final QualitySelector DEFAULT_QUALITY_SELECTOR =
            QualitySelector.fromOrderedList(
                    asList(Quality.FHD, Quality.HD, Quality.SD),
                    FallbackStrategy.higherQualityOrLowerThan(Quality.FHD)
            );

    private static final VideoSpec VIDEO_SPEC_DEFAULT =
            VideoSpec.builder()
                    .setQualitySelector(DEFAULT_QUALITY_SELECTOR)
                    .setAspectRatio(AspectRatio.RATIO_DEFAULT)
                    .build();
    private static final MediaSpec MEDIA_SPEC_DEFAULT =
            MediaSpec.builder()
                    .setOutputFormat(MediaSpec.OUTPUT_FORMAT_UNSPECIFIED)
                    .setVideoSpec(VIDEO_SPEC_DEFAULT)
                    .build();
    @SuppressWarnings({"deprecation", "RedundantSuppression"})
    private static final String MEDIA_COLUMN = MediaStore.Video.Media.DATA;
    private static final Exception PENDING_RECORDING_ERROR_CAUSE_SOURCE_INACTIVE =
            new RuntimeException("The video frame producer became inactive before any "
                    + "data was received.");
    private static final int PENDING = 1;
    private static final int NOT_PENDING = 0;
    private static final long SOURCE_NON_STREAMING_TIMEOUT_MS = 1000L;
    // The audio data is expected to be less than 1 kB, the value of the cache size is used to limit
    // the memory used within an acceptable range.
    private static final int AUDIO_CACHE_SIZE = 60;
    private static final int RETRY_SETUP_VIDEO_MAX_COUNT = 3;
    private static final long RETRY_SETUP_VIDEO_DELAY_MS = 1000L;
    private static final VideoEncoderFactory DEFAULT_VIDEO_ENCODER_FACTORY =
            DefaultVideoEncoderFactory.DEFAULT;
    private static final AudioEncoderFactory DEFAULT_AUDIO_ENCODER_FACTORY =
            DefaultAudioEncoderFactory.DEFAULT;
    private static final VideoEncoderInfo.Finder DEFAULT_VIDEO_ENCODER_INFO_FINDER =
            DefaultVideoEncoderFactory.DEFAULT_FINDER;
    private static final AudioStreamFactory DEFAULT_AUDIO_STREAM_FACTORY = AudioStreamImpl::new;
    private static final MuxerFactory DEFAULT_MUXER_FACTORY = outputFormat -> {
        switch (outputFormat) {
            case Muxer.MUXER_FORMAT_MPEG_4:
            case Muxer.MUXER_FORMAT_3GPP:
                // Media3 muxer doesn't support WebM.
                Logger.d(TAG, "Create Media3MuxerImpl");
                return new Media3MuxerImpl();
            case Muxer.MUXER_FORMAT_WEBM:
            default:
                Logger.d(TAG, "Create MediaMuxerImpl");
                return new MediaMuxerImpl();
        }
    };
    private static final OutputStorage.Factory OUTPUT_STORAGE_FACTORY_DEFAULT =
            OutputStorageImpl::new;
    static final Executor AUDIO_EXECUTOR =
            CameraXExecutors.newSequentialExecutor(CameraXExecutors.ioExecutor());
    private static final long REQUIRED_FREE_STORAGE_UNSET = -1L;
    private static final long REQUIRED_FREE_STORAGE_DEFAULT_BYTES =
            50L * 1024L * 1024L; // 50MB
    private static final String INSUFFICIENT_STORAGE_ERROR_MSG =
            "Insufficient storage space. The available storage (%d bytes) is below the required "
                    + "threshold of %d bytes.";

    @VisibleForTesting
    static int sRetrySetupVideoMaxCount = RETRY_SETUP_VIDEO_MAX_COUNT;
    @VisibleForTesting
    static long sRetrySetupVideoDelayMs = RETRY_SETUP_VIDEO_DELAY_MS;

    private final MutableStateObservable<StreamInfo> mStreamInfo;

    private final MutableStateObservable<Boolean> mIsRecording;

    // Used only by getExecutor()
    private final Executor mUserProvidedExecutor;
    // May be equivalent to mUserProvidedExecutor or an internal executor if the user did not
    // provide an executor.
    private final Executor mExecutor;
    @SuppressWarnings("WeakerAccess") /* synthetic accessor */
    final Executor mSequentialExecutor;
    private final VideoEncoderFactory mVideoEncoderFactory;
    private final VideoEncoderInfo.Finder mVideoEncoderInfoFinder;
    private final AudioEncoderFactory mAudioEncoderFactory;
    private final MuxerFactory mMuxerFactory;
    private final OutputStorage.Factory mOutputStorageFactory;
    private final AudioStreamFactory mAudioStreamFactory;
    private final Object mLock = new Object();
    private final @VideoCapabilitiesSource int mVideoCapabilitiesSource;
    private final long mRequiredFreeStorageBytes;
    private final MutableStateObservable<Range<Integer>> mVideoEncoderBitrateRange =
            MutableStateObservable.withInitialState(null);
    private final TimeProvider mTimeProvider = new SystemTimeProvider();

    //                          Members only accessed when holding mLock                          //
    @GuardedBy("mLock")
    private State mState = State.CONFIGURING;
    // Tracks the underlying state when in a PENDING_* state. When not in a PENDING_* state, this
    // should be null.
    @GuardedBy("mLock")
    private State mNonPendingState = null;
    @SuppressWarnings("WeakerAccess") /* synthetic accessor */
    @GuardedBy("mLock")
    int mStreamId = StreamInfo.STREAM_ID_ANY;
    @GuardedBy("mLock")
    @SuppressWarnings("WeakerAccess") /* synthetic accessor */
    RecordingRecord mActiveRecordingRecord = null;
    // A recording that will be started once the previous recording has finalized or the
    // recorder has finished initializing.
    @GuardedBy("mLock")
    @SuppressWarnings("WeakerAccess") /* synthetic accessor */
    RecordingRecord mPendingRecordingRecord = null;
    @GuardedBy("mLock")
    private long mLastGeneratedRecordingId = 0L;
    //--------------------------------------------------------------------------------------------//

    //                      Members only accessed on mSequentialExecutor                          //
    // Volatile since it is also read under mLock on other threads, e.g. to publish StreamInfo.
    @SuppressWarnings("WeakerAccess") /* synthetic accessor */
    volatile RecordingRecord mInProgressRecording = null;
    @SuppressWarnings("WeakerAccess") /* synthetic accessor */
    boolean mInProgressRecordingStopping = false;
    private SurfaceRequest.@Nullable TransformationInfo mSourceTransformationInfo = null;
    private @Nullable MediaInfo mResolvedMediaInfo = null;
    private @Nullable ListenableFuture<Void> mVideoEncodingFuture = null;
    private @Nullable ListenableFuture<Void> mAudioEncodingFuture = null;
    private CallbackToFutureAdapter.@Nullable Completer<Void> mVideoEncoderCompleter = null;
    // The video encoder that the in-progress recording's video encoding future is waiting on. It
    // differs from mVideoEncoder when the encoder of a retained recording has been released and a
    // new one is configured but not attached to the recording, e.g. the recording is stopping.
    private @Nullable Encoder mInProgressVideoEncoder = null;
    @SuppressWarnings("WeakerAccess") /* synthetic accessor */
    Integer mAudioTrackIndex = null;
    @SuppressWarnings("WeakerAccess") /* synthetic accessor */
    Integer mVideoTrackIndex = null;
    @SuppressWarnings("WeakerAccess") /* synthetic accessor */
    SurfaceRequest mLatestSurfaceRequest;
    @SuppressWarnings("WeakerAccess") /* synthetic accessor */
    Timebase mVideoSourceTimebase;
    @SuppressWarnings("WeakerAccess") /* synthetic accessor */
    Surface mLatestSurface = null;
    @SuppressWarnings("WeakerAccess") /* synthetic accessor */
    Surface mActiveSurface = null;
    @SuppressWarnings("WeakerAccess") /* synthetic accessor */
    Muxer mMuxer = null;
    @SuppressWarnings("WeakerAccess") /* synthetic accessor */
    final MutableStateObservable<MediaSpec> mMediaSpec;
    @SuppressWarnings("WeakerAccess") /* synthetic accessor */
    AudioSource mAudioSource = null;
    @SuppressWarnings("WeakerAccess") /* synthetic accessor */
    Encoder mVideoEncoder = null;
    @SuppressWarnings("WeakerAccess") /* synthetic accessor */
    OutputConfig mVideoOutputConfig = null;
    @SuppressWarnings("WeakerAccess") /* synthetic accessor */
    Encoder mAudioEncoder = null;
    @SuppressWarnings("WeakerAccess") /* synthetic accessor */
    OutputConfig mAudioOutputConfig = null;
    @SuppressWarnings("WeakerAccess") /* synthetic accessor */
    AudioState mAudioState = AudioState.INITIALIZING;
    @SuppressWarnings("WeakerAccess") /* synthetic accessor */
    @NonNull Uri mOutputUri = Uri.EMPTY;
    @SuppressWarnings("WeakerAccess") /* synthetic accessor */
    long mRecordingBytes = 0L;
    long mRecordingAudioBytes = 0L;
    @SuppressWarnings("WeakerAccess") /* synthetic accessor */
    long mRecordingDurationUs = 0L;
    @VisibleForTesting
    @SuppressWarnings("WeakerAccess") /* synthetic accessor */
    long mFirstRecordingVideoDataTimeUs = Long.MAX_VALUE;
    @VisibleForTesting
    @SuppressWarnings("WeakerAccess") /* synthetic accessor */
    int mFirstRecordingVideoBitrate = 0;
    @VisibleForTesting
    @SuppressWarnings("WeakerAccess") /* synthetic accessor */
    long mFirstRecordingAudioDataTimeUs = Long.MAX_VALUE;
    @SuppressWarnings("WeakerAccess") /* synthetic accessor */
    long mPreviousRecordingVideoDataTimeUs = Long.MAX_VALUE;
    @SuppressWarnings("WeakerAccess") /* synthetic accessor */
    long mPreviousRecordingAudioDataTimeUs = Long.MAX_VALUE;
    @SuppressWarnings("WeakerAccess") /* synthetic accessor */
    long mFileSizeLimitInBytes = OutputOptions.FILE_SIZE_UNLIMITED;
    @SuppressWarnings("WeakerAccess") /* synthetic accessor */
    long mDurationLimitUs = OutputOptions.DURATION_UNLIMITED;
    @SuppressWarnings("WeakerAccess") /* synthetic accessor */
    @VideoRecordError
    int mRecordingStopError = ERROR_UNKNOWN;
    @SuppressWarnings("WeakerAccess") /* synthetic accessor */
    Throwable mRecordingStopErrorCause = null;
    @SuppressWarnings("WeakerAccess") /* synthetic accessor */
    EncodedData mPendingFirstVideoData = null;
    // A cache that hold audio data created before the muxer starts to prevent A/V out of sync in
    // the beginning of the recording.
    @SuppressWarnings("WeakerAccess") /* synthetic accessor */
    final @NonNull RingBuffer<EncodedData> mPendingAudioRingBuffer = new ArrayRingBuffer<>(
            AUDIO_CACHE_SIZE);
    @SuppressWarnings("WeakerAccess") /* synthetic accessor */
    Throwable mAudioErrorCause = null;
    @SuppressWarnings("WeakerAccess") /* synthetic accessor */
    boolean mIsAudioSourceSilenced = false;
    @SuppressWarnings("WeakerAccess") /* synthetic accessor */
    SourceState mSourceState = SourceState.INACTIVE;
    @SuppressWarnings("WeakerAccess") /* synthetic accessor */
    ScheduledFuture<?> mSourceNonStreamingTimeout = null;
    // The Recorder has to be reset first before being configured again.
    private boolean mNeedsResetBeforeNextStart = false;
    private boolean mRetainRecordingOnReconfiguring = false;
    @SuppressWarnings("WeakerAccess") /* synthetic accessor */
    @NonNull VideoEncoderSession mVideoEncoderSession;
    private @Nullable VideoEncoderConfig mVideoEncoderConfig = null;
    private @Nullable AudioEncoderConfig mAudioEncoderConfig = null;
    @SuppressWarnings("WeakerAccess") /* synthetic accessor */
    @Nullable VideoEncoderSession mVideoEncoderSessionToRelease = null;
    double mAudioAmplitude = 0;
    @SuppressWarnings("WeakerAccess") /* synthetic accessor */
    @Nullable AudioDeviceInfo mRoutedAudioDevice = null;
    private boolean mShouldSendResumeEvent = false;
    // Tracks the currently in-flight SetupVideoTask, or null when no setup is in progress.
    // Must remain non-null only while a setup is active: SetupVideoTask clears this field on every
    // terminal path (cancel, ignore, success, or final failure), and configureInternal() replaces
    // it when starting a new task. onResetVideo() relies on this invariant to avoid restarting an
    // in-flight setup for the same SurfaceRequest.
    private @Nullable SetupVideoTask mSetupVideoTask = null;
    private @Nullable OutputStorage mOutputStorage = null;
    private long mAvailableBytesAboveRequired = Long.MAX_VALUE;
    private boolean mHasGlProcessing = false;
    @OptIn(markerClass = ExperimentalAudioApi.class)
    final List<AudioProcessor> mAudioProcessors;
    //--------------------------------------------------------------------------------------------//

    @OptIn(markerClass = ExperimentalAudioApi.class)
    Recorder(@Nullable Executor executor, @NonNull MediaSpec mediaSpec,
            @VideoCapabilitiesSource int videoCapabilitiesSource,
            @NonNull VideoEncoderFactory videoEncoderFactory,
            @NonNull AudioEncoderFactory audioEncoderFactory,
            @NonNull MuxerFactory muxerFactory,
            OutputStorage.@NonNull Factory outputStorageFactory,
            @NonNull AudioStreamFactory audioStreamFactory,
            long requiredFreeStorageBytes,
            @NonNull List<AudioProcessor> audioProcessors) {
        mUserProvidedExecutor = executor;
        mExecutor = executor != null ? executor : CameraXExecutors.ioExecutor();
        mSequentialExecutor = CameraXExecutors.newSequentialExecutor(mExecutor);

        mMediaSpec = MutableStateObservable.withInitialState(mediaSpec);
        mVideoCapabilitiesSource = videoCapabilitiesSource;
        mStreamInfo = MutableStateObservable.withInitialState(
                StreamInfo.of(mStreamId, internalStateToStreamState(mState)));
        mIsRecording = MutableStateObservable.withInitialState(false);
        mVideoEncoderFactory = videoEncoderFactory;
        mVideoEncoderInfoFinder = VideoEncoderInfo.Finder.from(videoEncoderFactory);
        mAudioEncoderFactory = audioEncoderFactory;
        mMuxerFactory = muxerFactory;
        mOutputStorageFactory = outputStorageFactory;
        mAudioStreamFactory = audioStreamFactory;
        mVideoEncoderSession =
                new VideoEncoderSession(mVideoEncoderFactory, mSequentialExecutor, mExecutor);
        mRequiredFreeStorageBytes =
                requiredFreeStorageBytes != REQUIRED_FREE_STORAGE_UNSET
                        ? requiredFreeStorageBytes : REQUIRED_FREE_STORAGE_DEFAULT_BYTES;
        mAudioProcessors = audioProcessors;

        Logger.d(TAG, "mediaSpec = " + mediaSpec);
        Logger.d(TAG, "mRequiredFreeStorageBytes = " + formatSize(mRequiredFreeStorageBytes));
    }

    @RestrictTo(RestrictTo.Scope.LIBRARY)
    @Override
    public void onValidateConfig() throws IllegalArgumentException {
        MediaSpec mediaSpec = getObservableData(mMediaSpec);

        checkMimeTypeSupportOrThrow(mediaSpec);
    }

    @OptIn(markerClass = ExperimentalMimeTypeApi.class)
    private void checkMimeTypeSupportOrThrow(@NonNull MediaSpec mediaSpec)
            throws IllegalArgumentException {
        // Validate Video MIME Type
        String videoMime = mediaSpec.getVideoSpec().getMimeType();
        if (!Objects.equals(videoMime, MIME_TYPE_UNSPECIFIED)) {
            List<String> supportedVideoMimes = getSupportedVideoMimeTypes();
            checkArgument(supportedVideoMimes.contains(videoMime),
                    "The requested video MIME type " + videoMime
                            + " is not supported by this device.");
        }

        // Validate Audio MIME Type
        String audioMime = mediaSpec.getAudioSpec().getMimeType();
        if (!Objects.equals(audioMime, MIME_TYPE_UNSPECIFIED)) {
            List<String> supportedAudioMimes = getSupportedAudioMimeTypes();
            checkArgument(supportedAudioMimes.contains(audioMime),
                    "The requested audio MIME type " + audioMime
                            + " is not supported by this device.");
        }
    }

    @Override
    public void onSurfaceRequested(@NonNull SurfaceRequest request) {
        onSurfaceRequested(request, Timebase.UPTIME, false);
    }

    @RestrictTo(RestrictTo.Scope.LIBRARY)
    @Override
    public void onSurfaceRequested(@NonNull SurfaceRequest request, @NonNull Timebase timebase,
            boolean hasGlProcessing) {
        synchronized (mLock) {
            Logger.d(TAG, "Surface is requested in state: " + mState + ", Current surface: "
                    + mStreamId);
            if (mState == State.ERROR) {
                setState(State.CONFIGURING);
            }
        }
        mSequentialExecutor.execute(
                () -> onSurfaceRequestedInternal(request, timebase, hasGlProcessing));
    }

    @RestrictTo(RestrictTo.Scope.LIBRARY)
    @Override
    public @NonNull Observable<MediaSpec> getMediaSpec() {
        return mMediaSpec;
    }

    @RestrictTo(RestrictTo.Scope.LIBRARY)
    @Override
    public @NonNull Observable<StreamInfo> getStreamInfo() {
        return mStreamInfo;
    }

    @RestrictTo(RestrictTo.Scope.LIBRARY)
    @Override
    public @NonNull Observable<Boolean> isSourceStreamRequired() {
        return mIsRecording;
    }

    @RestrictTo(RestrictTo.Scope.LIBRARY)
    @Override
    public void onSourceStateChanged(@NonNull SourceState newState) {
        mSequentialExecutor.execute(() -> onSourceStateChangedInternal(newState));
    }

    @RestrictTo(RestrictTo.Scope.LIBRARY)
    @Override
    public @NonNull VideoCapabilities getMediaCapabilities(@NonNull CameraInfo cameraInfo,
            int sessionType) {
        int videoCaptureType = sessionType == SESSION_TYPE_HIGH_SPEED
                ? VIDEO_RECORDING_TYPE_HIGH_SPEED : VIDEO_RECORDING_TYPE_REGULAR;
        String videoMimeType = getObservableData(mMediaSpec).getVideoSpec().getMimeType();

        return getVideoCapabilitiesInternal(videoCaptureType, cameraInfo, mVideoCapabilitiesSource,
                videoMimeType, mVideoEncoderInfoFinder);
    }

    @RestrictTo(RestrictTo.Scope.LIBRARY)
    @Override
    public VideoEncoderInfo.@NonNull Finder getVideoEncoderInfoFinder() {
        return mVideoEncoderInfoFinder;
    }

    /**
     * Prepares a recording that will be saved to a {@link File}.
     *
     * <p>The provided {@link FileOutputOptions} specifies the file to use.
     *
     * <p>Calling this method multiple times will generate multiple {@link PendingRecording}s,
     * each of the recordings can be used to adjust per-recording settings individually. The
     * recording will not begin until {@link PendingRecording#start(Executor, Consumer)} is called.
     * Only a single pending recording can be started per {@link Recorder} instance.
     *
     * @param context the context used to enforce runtime permissions, interface with the media
     *                scanner service, and attribute access to permission protected data, such as
     *                audio. If using this context to <a href="{@docRoot}guide
     *                /topics/data/audit-access#audit-by-attribution-tagaudit">audit audio
     *                access</a> on API level 31+, a context created with
     *                {@link Context#createAttributionContext(String)} should be used.
     * @param fileOutputOptions the options that configures how the output will be handled.
     * @return a {@link PendingRecording} that is associated with this Recorder.
     * @see FileOutputOptions
     */
    public @NonNull PendingRecording prepareRecording(@NonNull Context context,
            @NonNull FileOutputOptions fileOutputOptions) {
        return prepareRecordingInternal(context, fileOutputOptions);
    }

    /**
     * Prepares a recording that will be saved to a {@link ParcelFileDescriptor}.
     *
     * <p>The provided {@link FileDescriptorOutputOptions} specifies the
     * {@link ParcelFileDescriptor} to use.
     *
     * <p>Currently, file descriptors as output destinations are not supported on pre-Android O
     * (API 26) devices.
     *
     * <p>Calling this method multiple times will generate multiple {@link PendingRecording}s,
     * each of the recordings can be used to adjust per-recording settings individually. The
     * recording will not begin until {@link PendingRecording#start(Executor, Consumer)} is called.
     * Only a single pending recording can be started per {@link Recorder} instance.
     *
     * @param context the context used to enforce runtime permissions, interface with the media
     *                scanner service, and attribute access to permission protected data, such as
     *                audio. If using this context to <a href="{@docRoot}guide
     *                /topics/data/audit-access#audit-by-attribution-tagaudit">audit audio
     *                access</a> on API level 31+, a context created with
     *                {@link Context#createAttributionContext(String)} should be used.
     * @param fileDescriptorOutputOptions the options that configures how the output will be
     *                                    handled.
     * @return a {@link PendingRecording} that is associated with this Recorder.
     * @throws UnsupportedOperationException if this method is called on per-Android O (API 26)
     * devices.
     * @see FileDescriptorOutputOptions
     */
    @SuppressLint("ObsoleteSdkInt")
    @RequiresApi(26)
    public @NonNull PendingRecording prepareRecording(@NonNull Context context,
            @NonNull FileDescriptorOutputOptions fileDescriptorOutputOptions) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            throw new UnsupportedOperationException(
                    "File descriptors as output destinations are not supported on pre-Android O "
                            + "(API 26) devices.");
        }
        return prepareRecordingInternal(context, fileDescriptorOutputOptions);
    }

    /**
     * Prepares a recording that will be saved to a {@link MediaStore}.
     *
     * <p>The provided {@link MediaStoreOutputOptions} specifies the options which will be used
     * to save the recording to a {@link MediaStore}.
     *
     * <p>Calling this method multiple times will generate multiple {@link PendingRecording}s,
     * each of the recordings can be used to adjust per-recording settings individually. The
     * recording will not begin until {@link PendingRecording#start(Executor, Consumer)} is called.
     * Only a single pending recording can be started per {@link Recorder} instance.
     *
     * @param context the context used to enforce runtime permissions, interface with the media
     *                scanner service, and attribute access to permission protected data, such as
     *                audio. If using this context to <a href="{@docRoot}guide
     *                /topics/data/audit-access#audit-by-attribution-tagaudit">audit audio
     *                access</a> on API level 31+, a context created with
     *                {@link Context#createAttributionContext(String)} should be used.
     * @param mediaStoreOutputOptions the options that configures how the output will be handled.
     * @return a {@link PendingRecording} that is associated with this Recorder.
     * @see MediaStoreOutputOptions
     */
    public @NonNull PendingRecording prepareRecording(@NonNull Context context,
            @NonNull MediaStoreOutputOptions mediaStoreOutputOptions) {
        return prepareRecordingInternal(context, mediaStoreOutputOptions);
    }

    private @NonNull PendingRecording prepareRecordingInternal(@NonNull Context context,
            @NonNull OutputOptions options) {
        Preconditions.checkNotNull(options, "The OutputOptions cannot be null.");
        return new PendingRecording(context, this, options);
    }

    /** Gets the output format. */
    @RestrictTo(RestrictTo.Scope.LIBRARY)
    public @MediaSpec.OutputFormat int getOutputFormat() {
        return getObservableData(mMediaSpec).getOutputFormat();
    }

    /**
     * Gets the video MIME type of this Recorder.
     *
     * @return the video MIME type provided to {@link Builder#setVideoMimeType(String)}.
     * @see Builder#setVideoMimeType(String)
     */
    public @NonNull String getVideoMimeType() {
        return getObservableData(mMediaSpec).getVideoSpec().getMimeType();
    }

    /**
     * Gets the audio MIME type of this Recorder.
     *
     * @return the audio MIME type provided to {@link Builder#setAudioMimeType(String)}.
     * @see Builder#setAudioMimeType(String)
     */
    public @NonNull String getAudioMimeType() {
        return getObservableData(mMediaSpec).getAudioSpec().getMimeType();
    }

    /**
     * Gets the quality selector of this Recorder.
     *
     * @return the {@link QualitySelector} provided to
     * {@link Builder#setQualitySelector(QualitySelector)} on the builder used to create this
     * recorder, or the default value of {@link Recorder#DEFAULT_QUALITY_SELECTOR} if no quality
     * selector was provided.
     */
    public @NonNull QualitySelector getQualitySelector() {
        return getObservableData(mMediaSpec).getVideoSpec().getQualitySelector();
    }

    /**
     * Gets the muxer factory of this Recorder.
     */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public @NonNull MuxerFactory getMuxerFactory() {
        return mMuxerFactory;
    }

    @Override
    @RestrictTo(RestrictTo.Scope.LIBRARY)
    public boolean isQualitySelectorDefault() {
        return getQualitySelector() == DEFAULT_QUALITY_SELECTOR;
    }

    /**
     * Gets the video capabilities source of this Recorder.
     *
     * @return the value provided to {@link Builder#setVideoCapabilitiesSource(int)} on the builder
     * used to create this recorder, or the default value
     * {@link #VIDEO_CAPABILITIES_SOURCE_CAMCORDER_PROFILE} if not set.
     */
    @VideoCapabilitiesSource
    public int getVideoCapabilitiesSource() {
        return mVideoCapabilitiesSource;
    }

    /**
     * Gets the audio source of this Recorder.
     *
     * @return the value provided to {@link Builder#setAudioSource(int)} on the builder used to
     * create this recorder, or the default value of {@link AudioSpec#SOURCE_UNSPECIFIED} if no
     * source was set.
     */
    @RestrictTo(RestrictTo.Scope.LIBRARY)
    @AudioSpec.Source
    public int getAudioSource() {
        return getObservableData(mMediaSpec).getAudioSpec().getSource();
    }

    /**
     * Gets the audio privacy sensitive setting of this Recorder.
     *
     * @return the value provided to {@link Builder#setAudioPrivacySensitive(boolean)} on the
     * builder used to create this recorder, or {@code true} if it is not called.
     */
    @RestrictTo(RestrictTo.Scope.LIBRARY)
    public boolean isAudioPrivacySensitive() {
        return resolvePrivacySensitive(getObservableData(mMediaSpec).getAudioSpec());
    }

    /**
     * Returns the executor provided to the builder for this recorder.
     *
     * @return the {@link Executor} provided to {@link Builder#setExecutor(Executor)} on the
     * builder used to create this recorder. If no executor was provided, returns {code null}.
     */
    public @Nullable Executor getExecutor() {
        return mUserProvidedExecutor;
    }

    /**
     * Gets the target video encoding bitrate of this Recorder.
     *
     * @return the value provided to {@link Builder#setTargetVideoEncodingBitRate(int)} on the
     * builder used to create this recorder. Returns 0, if
     * {@link Builder#setTargetVideoEncodingBitRate(int)} is not called.
     */
    @IntRange(from = 0)
    public int getTargetVideoEncodingBitRate() {
        return getObservableData(mMediaSpec).getVideoSpec().getBitrate();
    }

    /**
     * Gets the target audio encoding bitrate of this Recorder.
     *
     * @return the value provided to {@link Builder#setTargetAudioEncodingBitRate(int)} on the
     * builder used to create this recorder. Returns 0, if
     * {@link Builder#setTargetAudioEncodingBitRate(int)} is not called.
     */
    @IntRange(from = 0)
    public int getTargetAudioEncodingBitRate() {
        return getObservableData(mMediaSpec).getAudioSpec().getBitrate();
    }

    /**
     * Returns the target audio channel count of this Recorder, before any audio processing is
     * applied.
     *
     * @return the value provided to {@link Builder#setTargetAudioChannelCount(int)} on the
     * builder used to create this recorder. Returns 0 if
     * {@link Builder#setTargetAudioChannelCount(int)} is not called.
     */
    @IntRange(from = 0)
    public int getTargetAudioChannelCount() {
        int channelCount = getObservableData(mMediaSpec).getAudioSpec().getChannelCount();
        return channelCount == AudioSpec.CHANNEL_COUNT_UNSPECIFIED ? 0 : channelCount;
    }

    /**
     * Returns the target audio sample rate of this Recorder, before any audio processing is
     * applied.
     *
     * @return the value provided to {@link Builder#setTargetAudioSampleRate(int)} on the
     * builder used to create this recorder. Returns 0 if
     * {@link Builder#setTargetAudioSampleRate(int)} is not called.
     */
    @IntRange(from = 0)
    public int getTargetAudioSampleRate() {
        int sampleRate = getObservableData(mMediaSpec).getAudioSpec().getSampleRate();
        return sampleRate == AudioSpec.SAMPLE_RATE_UNSPECIFIED ? 0 : sampleRate;
    }

    /**
     * Returns an unmodifiable list of {@link AudioProcessor}s configured on this {@link Recorder}.
     *
     * <p>If no processors were configured via {@link Builder#setAudioProcessors(List)}, returns
     * an empty list.
     *
     * @return unmodifiable list of audio processors in processing order
     * @see Builder#setAudioProcessors(List)
     */
    @ExperimentalAudioApi
    public @NonNull List<@NonNull AudioProcessor> getAudioProcessors() {
        return mAudioProcessors;
    }

    /** Gets an {@link Observable} of the video encoder's supported bitrate range. */
    @VisibleForTesting
    @RestrictTo(RestrictTo.Scope.LIBRARY)
    public @NonNull Observable<Range<Integer>> getVideoEncoderBitrateRange() {
        return mVideoEncoderBitrateRange;
    }

    /**
     * Gets the video encoding frame rate of the Recorder.
     *
     * @return the value provided to {@link Builder#setVideoEncodingFrameRate(int)} on the builder
     * used to create this recorder. Returns 0, if {@link Builder#setVideoEncodingFrameRate(int)}
     * is not called.
     */
    @RestrictTo(RestrictTo.Scope.LIBRARY)
    public int getVideoEncodingFrameRate() {
        return getObservableData(mMediaSpec).getVideoSpec().getEncodeFrameRate();
    }

    /**
     * Sets the intended video encoding frame rate for recording, enabling video speed
     * adjustment.
     *
     * <p>This method is primarily intended for creating slow-motion video effects. It allows
     * you to specify a different frame rate for the encoded video than the actual capture
     * frame rate. Timestamps of the captured frames will be adjusted to achieve the desired
     * encoding frame rate, resulting in a speed adjustment.
     *
     * <p>For example, to create a 1/4 slow-motion effect, you could configure the capture
     * frame rate to 120fps and set the encoding frame rate to 30fps using this method.
     *
     * <p>If you only need to configure the capture frame rate without any speed adjustment,
     * use {@link VideoCapture.Builder#setTargetFrameRate(Range)} instead.
     *
     * <p>By default, if this method is not called, the incoming frame rate from the camera
     * will be used for encoding, resulting in no speed adjustment.
     *
     * @param frameRate the video encoding frame rate in frames per second.
     * @throws IllegalArgumentException if frame rate is 0 or less.
     */
    @RestrictTo(RestrictTo.Scope.LIBRARY)
    public void setVideoEncodingFrameRate(@IntRange(from = 1) int frameRate) {
        checkArgument(frameRate >= 1, "frameRate must be greater than 0.");
        mMediaSpec.setState(getObservableData(mMediaSpec).toBuilder().configureVideo(
                builder -> builder.setEncodeFrameRate(frameRate)).build());
    }

    /**
     * Gets the aspect ratio of this Recorder.
     *
     * @return the value from {@link Builder#setAspectRatio(int)} or
     * {@link AspectRatio#RATIO_DEFAULT} if not set.
     */
    @AspectRatio.Ratio
    public int getAspectRatio() {
        return getObservableData(mMediaSpec).getVideoSpec().getAspectRatio();
    }

    /**
     * Starts a pending recording and returns an active recording instance.
     *
     * <p>If the Recorder is already running a recording, an {@link IllegalStateException} will
     * be thrown when calling this method.
     *
     * <p>If the video encoder hasn't been setup with {@link #onSurfaceRequested(SurfaceRequest)}
     * , the {@link PendingRecording} specified will be started once the video encoder setup
     * completes. The recording will be considered active, so before it's finalized, an
     * {@link IllegalStateException} will be thrown if this method is called for a second time.
     *
     * <p>If the video producer stops sending frames to the provided surface, the recording will
     * be automatically finalized with {@link VideoRecordEvent.Finalize#ERROR_SOURCE_INACTIVE}.
     * This can happen, for example, when the {@link VideoCapture} this Recorder is associated
     * with is detached from the camera.
     *
     * @throws IllegalStateException if there's an active recording, or the audio is
     *                               {@link PendingRecording#withAudioEnabled() enabled} for the
     *                               recording but
     *                               {@link android.Manifest.permission#RECORD_AUDIO} is not
     *                               granted.
     */
    @NonNull Recording start(@NonNull PendingRecording pendingRecording) {
        Preconditions.checkNotNull(pendingRecording, "The given PendingRecording cannot be null.");
        RecordingRecord alreadyInProgressRecording = null;
        @VideoRecordError int error = ERROR_NONE;
        Throwable errorCause = null;
        long recordingId;
        synchronized (mLock) {
            recordingId = ++mLastGeneratedRecordingId;
            switch (mState) {
                case PAUSED:
                    // Fall-through
                case RECORDING:
                    alreadyInProgressRecording = mActiveRecordingRecord;
                    break;
                case PENDING_PAUSED:
                    // Fall-through
                case PENDING_RECORDING:
                    // There is already a recording pending that hasn't been stopped.
                    alreadyInProgressRecording =
                            Preconditions.checkNotNull(mPendingRecordingRecord);
                    break;
                case RESETTING:
                    // Fall-through
                case STOPPING:
                    // Fall-through
                case CONFIGURING:
                    // Fall-through
                case ERROR:
                    // Fall-through
                case IDLING:
                    if (mState == State.IDLING) {
                        // The active recording may still be finalizing if the Recorder was reset
                        // and reconfigured before it was finalized. In that case, the new pending
                        // recording will be serviced in onRecordingFinalized().
                        Preconditions.checkState(mPendingRecordingRecord == null,
                                "Expected recorder to be idle but a recording is pending.");
                    }
                    try {
                        RecordingRecord recordingRecord = RecordingRecord.from(pendingRecording,
                                recordingId);
                        recordingRecord.initializeRecording(
                                pendingRecording.getApplicationContext(), mMuxerFactory,
                                mAudioStreamFactory);
                        mPendingRecordingRecord = recordingRecord;
                        if (mState == State.IDLING) {
                            setState(State.PENDING_RECORDING);
                            mSequentialExecutor.execute(this::tryServicePendingRecording);
                        } else if (mState == State.ERROR) {
                            setState(State.PENDING_RECORDING);
                            // Retry initialization.
                            mSequentialExecutor.execute(() -> {
                                if (mLatestSurfaceRequest == null) {
                                    throw new AssertionError(
                                            "surface request is required to retry "
                                                    + "initialization.");
                                }
                                configureInternal(mLatestSurfaceRequest, mVideoSourceTimebase,
                                        false);
                            });
                        } else {
                            setState(State.PENDING_RECORDING);
                            // The recording will automatically start once the initialization
                            // completes.
                        }
                    } catch (IOException e) {
                        error = ERROR_INVALID_OUTPUT_OPTIONS;
                        errorCause = e;
                    }
                    break;
            }
        }

        if (alreadyInProgressRecording != null) {
            throw new IllegalStateException("A recording is already in progress. Previous "
                    + "recordings must be stopped before a new recording can be started.");
        } else if (error != ERROR_NONE) {
            Logger.e(TAG,
                    "Recording was started when the Recorder had encountered error " + errorCause);
            // Immediately update the listener if the Recorder encountered an error.
            finalizePendingRecording(RecordingRecord.from(pendingRecording, recordingId),
                    error, errorCause);
            return Recording.createFinalizedFrom(pendingRecording, recordingId);
        }

        return Recording.from(pendingRecording, recordingId);
    }

    void pause(@NonNull Recording activeRecording) {
        synchronized (mLock) {
            if (!isSameRecording(activeRecording, mPendingRecordingRecord) && !isSameRecording(
                    activeRecording, mActiveRecordingRecord)) {
                // If this Recording is no longer active, log and treat as a no-op.
                // This is not technically an error since the recording can be finalized
                // asynchronously.
                Logger.d(TAG,
                        "pause() called on a recording that is no longer active: "
                                + activeRecording.getOutputOptions());
                return;
            }

            switch (mState) {
                case PENDING_RECORDING:
                    // The recording will automatically pause once the initialization completes.
                    setState(State.PENDING_PAUSED);
                    break;
                case CONFIGURING:
                    // Fall-through
                case IDLING:
                    throw new IllegalStateException("Called pause() from invalid state: " + mState);
                case RECORDING:
                    setState(State.PAUSED);
                    RecordingRecord finalActiveRecordingRecord = mActiveRecordingRecord;
                    mSequentialExecutor.execute(() -> pauseInternal(finalActiveRecordingRecord));
                    break;
                case PENDING_PAUSED:
                    // Fall-through
                case PAUSED:
                    // No-op when the recording is already paused.
                    break;
                case RESETTING:
                    // Fall-through
                case STOPPING:
                    // If recorder is resetting or stopping, then pause is a no-op.
                    break;
                case ERROR:
                    // In an error state, the recording will already be finalized. Treat as a
                    // no-op in pause()
                    break;
            }
        }
    }

    void resume(@NonNull Recording activeRecording) {
        synchronized (mLock) {
            if (!isSameRecording(activeRecording, mPendingRecordingRecord) && !isSameRecording(
                    activeRecording, mActiveRecordingRecord)) {
                // If this Recording is no longer active, log and treat as a no-op.
                // This is not technically an error since the recording can be finalized
                // asynchronously.
                Logger.d(TAG,
                        "resume() called on a recording that is no longer active: "
                                + activeRecording.getOutputOptions());
                return;
            }
            switch (mState) {
                case PENDING_PAUSED:
                    // The recording will automatically start once the initialization completes.
                    setState(State.PENDING_RECORDING);
                    break;
                case CONFIGURING:
                    // Should not be able to resume when initializing. Should be in a PENDING state.
                    // Fall-through
                case IDLING:
                    throw new IllegalStateException("Called resume() from invalid state: "
                            + mState);
                case RESETTING:
                    // Fall-through
                case STOPPING:
                    // If recorder is stopping or resetting, then resume is a no-op.
                    // Fall-through
                case PENDING_RECORDING:
                    // Fall-through
                case RECORDING:
                    // No-op when the recording is running.
                    break;
                case PAUSED:
                    setState(State.RECORDING);
                    RecordingRecord finalActiveRecordingRecord = mActiveRecordingRecord;
                    mSequentialExecutor.execute(() -> resumeInternal(finalActiveRecordingRecord));
                    break;
                case ERROR:
                    // In an error state, the recording will already be finalized. Treat as a
                    // no-op in resume()
                    break;
            }
        }
    }

    void stop(@NonNull Recording activeRecording, @VideoRecordError int error,
            @Nullable Throwable errorCause) {
        RecordingRecord pendingRecordingToFinalize = null;
        synchronized (mLock) {
            if (!isSameRecording(activeRecording, mPendingRecordingRecord) && !isSameRecording(
                    activeRecording, mActiveRecordingRecord)) {
                // If this Recording is no longer active, log and treat as a no-op.
                // This is not technically an error since the recording can be finalized
                // asynchronously.
                Logger.d(TAG,
                        "stop() called on a recording that is no longer active: "
                                + activeRecording.getOutputOptions());
                return;
            }
            switch (mState) {
                case PENDING_RECORDING:
                    // Fall-through
                case PENDING_PAUSED:
                    // Immediately finalize pending recording since it never started.
                    Preconditions.checkState(isSameRecording(activeRecording,
                            mPendingRecordingRecord));
                    pendingRecordingToFinalize = mPendingRecordingRecord;
                    mPendingRecordingRecord = null;
                    restoreNonPendingState(); // Equivalent to setState(mNonPendingState)
                    break;
                case STOPPING:
                    // Fall-through
                case RESETTING:
                    // We are already resetting, likely due to an error that stopped the recording.
                    // Ensure this is the current active recording and treat as a no-op. The
                    // active recording will be cleared once stop/reset is complete.
                    Preconditions.checkState(isSameRecording(activeRecording,
                            mActiveRecordingRecord));
                    break;
                case CONFIGURING:
                    // Fall-through
                case IDLING:
                    throw new IllegalStateException("Calling stop() while idling or initializing "
                            + "is invalid.");
                case PAUSED:
                    // Fall-through
                case RECORDING:
                    setState(State.STOPPING);
                    long explicitlyStopTimeUs = mTimeProvider.uptimeUs();
                    RecordingRecord finalActiveRecordingRecord = mActiveRecordingRecord;
                    mSequentialExecutor.execute(() -> stopInternal(finalActiveRecordingRecord,
                            explicitlyStopTimeUs, error, errorCause));
                    break;
                case ERROR:
                    // In an error state, the recording will already be finalized. Treat as a
                    // no-op in stop()
                    break;
            }
        }

        if (pendingRecordingToFinalize != null) {
            if (error == VideoRecordEvent.Finalize.ERROR_RECORDING_GARBAGE_COLLECTED) {
                Logger.e(TAG, "Recording was stopped due to recording being garbage collected "
                        + "before any valid data has been produced.");
            }
            finalizePendingRecording(pendingRecordingToFinalize, ERROR_NO_VALID_DATA,
                    new RuntimeException("Recording was stopped before any data could be "
                            + "produced.", errorCause));
        }
    }

    void mute(@NonNull Recording activeRecording, boolean muted) {
        synchronized (mLock) {
            if (!isSameRecording(activeRecording, mPendingRecordingRecord) && !isSameRecording(
                    activeRecording, mActiveRecordingRecord)) {
                // If this Recording is no longer active, log and treat as a no-op.
                // This is not technically an error since the recording can be finalized
                // asynchronously.
                Logger.d(TAG,
                        "mute() called on a recording that is no longer active: "
                                + activeRecording.getOutputOptions());
                return;
            }
            RecordingRecord finalRecordingRecord = isSameRecording(activeRecording,
                    mPendingRecordingRecord) ? mPendingRecordingRecord : mActiveRecordingRecord;
            mSequentialExecutor.execute(() -> muteInternal(finalRecordingRecord, muted));
        }
    }

    void setPreferredAudioDevice(@NonNull Recording activeRecording,
            @Nullable AudioDeviceInfo device) {
        synchronized (mLock) {
            if (!isSameRecording(activeRecording, mPendingRecordingRecord) && !isSameRecording(
                    activeRecording, mActiveRecordingRecord)) {
                // If this Recording is no longer active, log and treat as a no-op.
                // This is not technically an error since the recording can be finalized
                // asynchronously.
                Logger.d(TAG,
                        "setPreferredAudioDevice() called on a recording that is no longer "
                                + "active: " + activeRecording.getOutputOptions());
                return;
            }
            RecordingRecord finalRecordingRecord = isSameRecording(activeRecording,
                    mPendingRecordingRecord) ? mPendingRecordingRecord : mActiveRecordingRecord;
            mSequentialExecutor.execute(
                    () -> setPreferredAudioDeviceInternal(finalRecordingRecord, device));
        }
    }

    void setPreferredMicrophoneDirection(@NonNull Recording activeRecording, int direction) {
        synchronized (mLock) {
            if (!isSameRecording(activeRecording, mPendingRecordingRecord) && !isSameRecording(
                    activeRecording, mActiveRecordingRecord)) {
                // If this Recording is no longer active, log and treat as a no-op.
                // This is not technically an error since the recording can be finalized
                // asynchronously.
                Logger.d(TAG,
                        "setPreferredMicrophoneDirection() called on a recording that is no "
                                + "longer active: " + activeRecording.getOutputOptions());
                return;
            }
            RecordingRecord finalRecordingRecord = isSameRecording(activeRecording,
                    mPendingRecordingRecord) ? mPendingRecordingRecord : mActiveRecordingRecord;
            mSequentialExecutor.execute(
                    () -> setPreferredMicrophoneDirectionInternal(finalRecordingRecord,
                            direction));
        }
    }

    void setPreferredMicrophoneFieldDimension(@NonNull Recording activeRecording, float zoom) {
        synchronized (mLock) {
            if (!isSameRecording(activeRecording, mPendingRecordingRecord) && !isSameRecording(
                    activeRecording, mActiveRecordingRecord)) {
                // If this Recording is no longer active, log and treat as a no-op.
                // This is not technically an error since the recording can be finalized
                // asynchronously.
                Logger.d(TAG,
                        "setPreferredMicrophoneFieldDimension() called on a recording that is "
                                + "no longer active: " + activeRecording.getOutputOptions());
                return;
            }
            RecordingRecord finalRecordingRecord = isSameRecording(activeRecording,
                    mPendingRecordingRecord) ? mPendingRecordingRecord : mActiveRecordingRecord;
            mSequentialExecutor.execute(
                    () -> setPreferredMicrophoneFieldDimensionInternal(finalRecordingRecord,
                            zoom));
        }
    }

    private void finalizePendingRecording(@NonNull RecordingRecord recordingToFinalize,
            @VideoRecordError int error, @Nullable Throwable cause) {
        recordingToFinalize.finalizeRecording(Uri.EMPTY);
        recordingToFinalize.updateVideoRecordEvent(
                VideoRecordEvent.finalizeWithError(
                        recordingToFinalize.getOutputOptions(),
                        RecordingStats.of(/*duration=*/0L,
                                /*bytes=*/0L,
                                AudioStats.of(AudioStats.AUDIO_STATE_DISABLED, mAudioErrorCause,
                                        AUDIO_AMPLITUDE_NONE, /*audioBytes=*/0L)),
                        OutputResults.of(Uri.EMPTY),
                        error,
                        cause));
    }

    @ExecutedBy("mSequentialExecutor")
    private void onSurfaceRequestedInternal(@NonNull SurfaceRequest request,
            @NonNull Timebase timebase, boolean hasGlProcessing) {
        if (mLatestSurfaceRequest != null && !mLatestSurfaceRequest.isServiced()) {
            mLatestSurfaceRequest.willNotProvideSurface();
        }
        mHasGlProcessing = hasGlProcessing;
        stopRecordingIfResolutionChanged(request);
        configureInternal(mLatestSurfaceRequest = request, mVideoSourceTimebase = timebase, true);
    }

    /**
     * Stops the in-progress recording if it would be retained with a different video resolution.
     *
     * <p>A retained recording continues with a new video encoder for the new
     * {@link SurfaceRequest}, e.g. when the video source is reconfigured. The muxer's video track
     * is created with the resolution of the first video encoder and can't change it, so writing
     * the output of a video encoder with a different resolution corrupts the file. Stop the
     * recording instead, so the file written so far stays valid.
     */
    @ExecutedBy("mSequentialExecutor")
    private void stopRecordingIfResolutionChanged(@NonNull SurfaceRequest request) {
        // The recording info is set when the muxer starts. Until then, there's no video track and
        // the recording can continue with any resolution.
        RecordingInfo recordingInfo = getInProgressRecordingInfo();
        if (!shouldRetainRecording() || mInProgressRecordingStopping || recordingInfo == null) {
            return;
        }
        Size videoResolution = recordingInfo.getVideoEncoderConfig().getResolution();
        if (videoResolution.equals(request.getResolution())) {
            return;
        }
        Logger.w(TAG, "Stop the in-progress recording since the video resolution changes from "
                + videoResolution + " to " + request.getResolution());
        mRetainRecordingOnReconfiguring = false;
        onInProgressRecordingInternalError(checkNotNull(mInProgressRecording),
                ERROR_SOURCE_INACTIVE, new IllegalStateException(
                        "The video resolution changed during the recording."));
    }

    @ExecutedBy("mSequentialExecutor")
    void onSourceStateChangedInternal(@NonNull SourceState newState) {
        SourceState oldState = mSourceState;
        mSourceState = newState;
        if (oldState != newState) {
            Logger.d(TAG, "Video source has transitioned to state: " + newState);
        } else {
            Logger.d(TAG, "Video source transitions to the same state: " + newState);
            return;
        }

        if (newState == SourceState.CONFIGURING) {
            if (mInProgressRecording != null) {
                mRetainRecordingOnReconfiguring = true;
            }
        } else if (newState == SourceState.INACTIVE) {
            // Reset the retain recording flag. If INACTIVE is triggered (e.g. by unbind) during
            // an active reconfiguration, we must stop retaining the recording to avoid hanging.
            mRetainRecordingOnReconfiguring = false;
            if (mActiveSurface == null) {
                if (mSetupVideoTask != null) {
                    mSetupVideoTask.cancel();
                }
                // If we're inactive and have no active surface, we'll reset the encoder directly.
                // Otherwise, we'll wait for the active surface's surface request listener to
                // reset the encoder.
                requestReset(ERROR_SOURCE_INACTIVE, null, shouldRetainRecording());
            } else {
                // The source becomes inactive, the incoming new surface request has to be cached
                // and be serviced after the Recorder is reset when receiving the previous
                // surface request complete callback.
                mNeedsResetBeforeNextStart = true;
                if (mInProgressRecording != null && !shouldRetainRecording()) {
                    onInProgressRecordingInternalError(mInProgressRecording, ERROR_SOURCE_INACTIVE,
                            null);
                }
            }
        } else if (newState == SourceState.ACTIVE_NON_STREAMING) {
            // We are expecting the source to transition to NON_STREAMING state.
            if (mSourceNonStreamingTimeout != null && mSourceNonStreamingTimeout.cancel(false)
                    && mVideoEncoder != null) {
                notifyEncoderSourceStopped(mVideoEncoder);
            }
        }
    }

    /**
     * Requests the Recorder to be reset.
     *
     * <p>If a recording is in progress, it will be stopped asynchronously and reset once it has
     * been finalized.
     *
     * <p>The Recorder is expected to be reset when there's no active surface. Otherwise, wait for
     * the surface request complete callback first.
     */
    @SuppressWarnings("SameParameterValue")
    @ExecutedBy("mSequentialExecutor")
    void requestReset(@VideoRecordError int errorCode, @Nullable Throwable errorCause,
            boolean videoOnly) {
        boolean shouldReset = false;
        boolean shouldStop = false;
        synchronized (mLock) {
            switch (mState) {
                case PENDING_RECORDING:
                    // Fall-through
                case PENDING_PAUSED:
                    // Fall-through
                    shouldReset = true;
                    updateNonPendingState(State.RESETTING);
                    break;
                case ERROR:
                    // Fall-through
                case IDLING:
                    // Fall-through
                case CONFIGURING:
                    shouldReset = true;
                    break;
                case PAUSED:
                    // Fall-through
                case RECORDING:
                    Preconditions.checkState(mInProgressRecording != null, "In-progress recording"
                            + " shouldn't be null when in state " + mState);
                    if (mActiveRecordingRecord != mInProgressRecording) {
                        throw new AssertionError("In-progress recording does not match the active"
                                + " recording. Unable to reset encoder.");
                    }
                    // If the active recording should be retained, reset the Recorder directly.
                    // Otherwise, stop the recording first then release the Recorder at
                    // onRecordingFinalized().
                    if (shouldRetainRecording()) {
                        shouldReset = true;
                    } else {
                        shouldStop = true;
                        setState(State.RESETTING);
                    }
                    break;
                case STOPPING:
                    // Already stopping. Set state to RESETTING so resources will be released once
                    // onRecordingFinalized() runs.
                    setState(State.RESETTING);
                    break;
                case RESETTING:
                    // No-Op, the Recorder is already being reset.
                    break;
            }
        }

        // These calls must not be posted to the executor to ensure they are executed inline on
        // the sequential executor and the state changes above are correctly handled.
        if (shouldReset) {
            if (videoOnly) {
                resetVideo();
            } else {
                reset();
            }
        } else if (shouldStop) {
            stopInternal(mInProgressRecording, Encoder.NO_TIMESTAMP, errorCode, errorCause);
        }
    }

    @ExecutedBy("mSequentialExecutor")
    private void configureInternal(@NonNull SurfaceRequest surfaceRequest,
            @NonNull Timebase videoSourceTimebase, boolean enableRetrySetupVideo) {
        if (surfaceRequest.isServiced()) {
            Logger.w(TAG, "Ignore the SurfaceRequest since it is already served.");
            return;
        }
        surfaceRequest.setTransformationInfoListener(mSequentialExecutor,
                (transformationInfo) -> mSourceTransformationInfo = transformationInfo);
        Size surfaceSize = surfaceRequest.getResolution();
        // Fetch and cache nearest encoder profiles, if one exists.
        DynamicRange dynamicRange = surfaceRequest.getDynamicRange();
        EncoderProfilesResolver profilesResolver = getEncoderProfilesResolver(
                surfaceRequest.getCamera().getCameraInfo(),
                surfaceRequest.getSessionType());
        VideoValidatedEncoderProfilesProxy resolvedEncoderProfiles =
                profilesResolver.findNearestHigherSupportedEncoderProfilesFor(surfaceSize,
                        dynamicRange);
        Logger.d(TAG, "resolvedEncoderProfiles = " + resolvedEncoderProfiles);

        MediaSpec mediaSpec = getObservableData(mMediaSpec);
        MediaInfo resolvedMediaInfo = MediaConfigUtil.resolveMediaInfo(mediaSpec, dynamicRange,
                resolvedEncoderProfiles);
        Logger.d(TAG, "resolvedMediaInfo = " + resolvedMediaInfo);
        mResolvedMediaInfo = resolvedMediaInfo;

        if (mSetupVideoTask != null) {
            mSetupVideoTask.cancel();
        }
        mSetupVideoTask = new SetupVideoTask(surfaceRequest, videoSourceTimebase,
                resolvedMediaInfo, mHasGlProcessing,
                enableRetrySetupVideo ? sRetrySetupVideoMaxCount : 0);
        mSetupVideoTask.start();
    }

    /** A class for setting up video encoder with a retry mechanism. */
    private class SetupVideoTask {
        private final SurfaceRequest mSurfaceRequest;
        private final Timebase mTimebase;
        private final MediaInfo mMediaInfo;
        private final int mMaxRetryCount;

        private boolean mIsCanceled = false;
        private int mRetryCount = 0;
        private @Nullable ScheduledFuture<?> mRetryFuture = null;

        SetupVideoTask(@NonNull SurfaceRequest surfaceRequest, @NonNull Timebase timebase,
                @NonNull MediaInfo mediaInfo, boolean hasGlProcessing, int maxRetryCount) {
            mSurfaceRequest = surfaceRequest;
            mTimebase = timebase;
            mMediaInfo = mediaInfo;
            mHasGlProcessing = hasGlProcessing;
            mMaxRetryCount = maxRetryCount;
        }

        @ExecutedBy("mSequentialExecutor")
        void start() {
            setupVideo(mSurfaceRequest, mTimebase, mMediaInfo);
        }

        /**
         * Cancels this task so it drops any pending setup, scheduled retry, and subsequent failure
         * result, and clears {@code mSetupVideoTask} if it still references this task.
         *
         * <p>If a {@link VideoEncoderSession} has already succeeded before cancellation,
         * {@code onSuccess} still runs to take ownership of that session so it can be released
         * cleanly.
         */
        @ExecutedBy("mSequentialExecutor")
        void cancel() {
            if (mIsCanceled) {
                return;
            }
            mIsCanceled = true;
            if (mRetryFuture != null) {
                mRetryFuture.cancel(false);
                mRetryFuture = null;
            }
            clearCurrentSetupVideoTask();
        }

        @ExecutedBy("mSequentialExecutor")
        private void clearCurrentSetupVideoTask() {
            if (mSetupVideoTask == this) {
                mSetupVideoTask = null;
            }
        }

        @SuppressWarnings("ObjectToString")
        @ExecutedBy("mSequentialExecutor")
        private void setupVideo(@NonNull SurfaceRequest request, @NonNull Timebase timebase,
                @NonNull MediaInfo mediaInfo) {
            safeToCloseVideoEncoder().addListener(() -> {
                if (mIsCanceled) {
                    Logger.d(TAG, "Ignore the SurfaceRequest " + request
                            + " because the SetupVideoTask is canceled.");
                    return;
                }
                if (request.isServiced()
                        || (mVideoEncoderSession.isConfiguredSurfaceRequest(request)
                        && !shouldRetainRecording())) {
                    Logger.w(TAG, "Ignore the SurfaceRequest " + request + " isServiced: "
                            + request.isServiced() + " VideoEncoderSession: " + mVideoEncoderSession
                            + " is already configured and the active recording does not need to "
                            + "be retained.");
                    clearCurrentSetupVideoTask();
                    return;
                }
                // The previous video encoder may have started the muxer after the request was
                // received, so check the resolution again before continuing the recording.
                stopRecordingIfResolutionChanged(request);
                VideoEncoderSession videoEncoderSession =
                        new VideoEncoderSession(mVideoEncoderFactory, mSequentialExecutor,
                                mExecutor);
                MediaSpec mediaSpec = getObservableData(mMediaSpec);
                DynamicRange dynamicRange = request.getDynamicRange();
                VideoMimeInfo videoMimeInfo = mediaInfo.getVideoMimeInfo();
                // The VideoSpec from mediaSpec only contains settings requested by the recorder,
                // but the actual settings may need to differ depending on the FPS chosen by the
                // camera. The expected frame rate from the camera is passed on here from the
                // SurfaceRequest.
                VideoEncoderConfig config = resolveVideoEncoderConfig(
                        videoMimeInfo,
                        timebase,
                        mediaSpec.getVideoSpec(),
                        request.getResolution(),
                        dynamicRange,
                        request.getExpectedFrameRate(),
                        request.getSessionType() == SESSION_TYPE_HIGH_SPEED);
                config = workaroundDataSpaceIfRequired(config, mHasGlProcessing);
                mVideoEncoderConfig = config;

                ListenableFuture<Encoder> configureFuture = videoEncoderSession.configure(request,
                        config);
                mVideoEncoderSession = videoEncoderSession;
                Futures.addCallback(configureFuture, new FutureCallback<>() {
                    @Override
                    public void onSuccess(@Nullable Encoder result) {
                        Logger.d(TAG, "VideoEncoder is created. " + result);
                        clearCurrentSetupVideoTask();
                        if (result == null) {
                            return;
                        }
                        // Intentionally not gated by mIsCanceled: by the time onSuccess() runs,
                        // configure() has already provided the surface (request is serviced) and
                        // mVideoEncoderSession points to this session. onVideoEncoderReady() must
                        // still take ownership so the ReadyToRelease -> tryReleaseVideoEncoder()
                        // path can terminate it; otherwise a subsequent SetupVideoTask would wait
                        // forever on safeToCloseVideoEncoder().
                        Preconditions.checkState(mVideoEncoderSession == videoEncoderSession);
                        Preconditions.checkState(mVideoEncoder == null);
                        onVideoEncoderReady(videoEncoderSession);
                        onConfigured();
                    }

                    @Override
                    public void onFailure(@NonNull Throwable t) {
                        Logger.w(TAG, "VideoEncoder Setup error: " + t, t);
                        if (mIsCanceled) {
                            // Task was canceled; ignore stale error and do not retry.
                            return;
                        }
                        if (mRetryCount < mMaxRetryCount) {
                            mRetryCount++;
                            mRetryFuture = scheduleTask(() -> {
                                if (!mIsCanceled) {
                                    Logger.d(TAG, "Retry setupVideo #" + mRetryCount);
                                    setupVideo(mSurfaceRequest, mTimebase, mediaInfo);
                                }
                            }, mSequentialExecutor, sRetrySetupVideoDelayMs, TimeUnit.MILLISECONDS);
                        } else {
                            clearCurrentSetupVideoTask();
                            onEncoderSetupError(t);
                        }
                    }
                }, mSequentialExecutor);
            }, mSequentialExecutor);
        }
    }

    @SuppressWarnings("WeakerAccess") /* synthetic accessor */
    @ExecutedBy("mSequentialExecutor")
    boolean shouldRetainRecording() {
        return mInProgressRecording != null
                && (mInProgressRecording.isPersistent() || mRetainRecordingOnReconfiguring);
    }

    @ExecutedBy("mSequentialExecutor")
    private @NonNull ListenableFuture<Void> safeToCloseVideoEncoder() {
        Logger.d(TAG, "Try to safely release video encoder: " + mVideoEncoder);
        return mVideoEncoderSession.signalTermination();
    }

    @ExecutedBy("mSequentialExecutor")
    @SuppressWarnings("WeakerAccess") /* synthetic accessor */
    void onVideoEncoderReady(@NonNull VideoEncoderSession videoEncoderSession) {
        mVideoEncoder = checkNotNull(videoEncoderSession.getVideoEncoder());
        mVideoEncoderBitrateRange.setState(
                ((VideoEncoderInfo) mVideoEncoder.getEncoderInfo()).getSupportedBitrateRange());
        mFirstRecordingVideoBitrate = mVideoEncoder.getConfiguredBitrate();
        final Surface activeSurface = videoEncoderSession.getActiveSurface();
        mActiveSurface = activeSurface;
        setLatestSurface(activeSurface);

        Futures.addCallback(videoEncoderSession.getReadyToReleaseFuture(),
                new FutureCallback<>() {
                    @Override
                    public void onSuccess(@Nullable Encoder result) {
                        Logger.d(TAG, "VideoEncoder can be released: " + result);
                        // Null out the active surface so a subsequent INACTIVE source state can
                        // reset the Recorder directly instead of waiting for surface termination.
                        if (mActiveSurface == activeSurface) {
                            mActiveSurface = null;
                        }
                        if (result == null) {
                            return;
                        }
                        if (mSourceNonStreamingTimeout != null
                                && mSourceNonStreamingTimeout.cancel(false)
                                && mVideoEncoder != null && mVideoEncoder == result) {
                            notifyEncoderSourceStopped(mVideoEncoder);
                        }

                        mVideoEncoderSessionToRelease = videoEncoderSession;
                        setLatestSurface(null);
                        requestReset(ERROR_SOURCE_INACTIVE, null, shouldRetainRecording());
                    }

                    @Override
                    public void onFailure(@NonNull Throwable t) {
                        Logger.d(TAG, "Error in ReadyToReleaseFuture: " + t);
                        if (mActiveSurface == activeSurface) {
                            mActiveSurface = null;
                        }
                    }
                }, mSequentialExecutor);
    }

    @ExecutedBy("mSequentialExecutor")
    @SuppressWarnings("WeakerAccess") /* synthetic accessor */
    void onConfigured() {
        RecordingRecord recordingToStart = null;
        RecordingRecord pendingRecordingToFinalize = null;
        boolean continueRecording = false;
        @VideoRecordError int error = ERROR_NONE;
        Throwable errorCause = null;
        boolean recordingPaused = false;
        synchronized (mLock) {
            switch (mState) {
                case IDLING:
                    // Fall-through
                case RESETTING:
                    throw new AssertionError(
                            "Incorrectly invoke onConfigured() in state " + mState);
                case STOPPING:
                    // A retained recording, e.g. a persistent recording, can be stopped while a
                    // new video encoder is being set up after its previous one was released, e.g.
                    // the camera is rebound. The stopping recording doesn't use the new encoder,
                    // so keep it for the next recording. The Recorder becomes IDLING once the
                    // recording is finalized.
                    Logger.d(TAG, "onConfigured() was invoked while the recording is stopping.");
                    break;
                case PAUSED:
                    recordingPaused = true;
                    // Fall-through
                case RECORDING:
                    Preconditions.checkState(shouldRetainRecording(),
                            "Unexpectedly invoke onConfigured() when the active recording "
                                    + "should not be retained");
                    continueRecording = true;
                    break;
                case CONFIGURING:
                    setState(State.IDLING);
                    break;
                case ERROR:
                    Logger.e(TAG,
                            "onConfigured() was invoked when the Recorder had encountered error");
                    break;
                case PENDING_PAUSED:
                    recordingPaused = true;
                    // Fall through
                case PENDING_RECORDING:
                    if (mActiveRecordingRecord != null) {
                        // Active recording is still finalizing. Pending recording will be
                        // serviced in onRecordingFinalized().
                        break;
                    }
                    if (mSourceState == SourceState.INACTIVE) {
                        pendingRecordingToFinalize = mPendingRecordingRecord;
                        mPendingRecordingRecord = null;
                        restoreNonPendingState(); // Equivalent to setState(mNonPendingState)
                        error = ERROR_SOURCE_INACTIVE;
                        errorCause = PENDING_RECORDING_ERROR_CAUSE_SOURCE_INACTIVE;
                    } else if (isVideoEncoderReadyForNewRecording()) {
                        recordingToStart = makePendingRecordingActiveLocked(mState);
                    }
                    // Otherwise, a newer SurfaceRequest has arrived and the just configured
                    // VideoEncoderSession is pending release. The pending recording will be
                    // serviced when the new VideoEncoderSession is configured.
                    break;
            }
        }

        if (continueRecording) {
            updateEncoderCallbacks(mInProgressRecording, true);
            long continueTimeUs = mTimeProvider.uptimeUs();
            mVideoEncoder.start(continueTimeUs);
            if (mShouldSendResumeEvent) {
                mInProgressRecording.updateVideoRecordEvent(VideoRecordEvent.resume(
                        mInProgressRecording.getOutputOptions(),
                        getInProgressRecordingStats()));
                mShouldSendResumeEvent = false;
            }
            if (recordingPaused) {
                mVideoEncoder.pause(continueTimeUs);
            }
        } else if (recordingToStart != null) {
            // Start new active recording inline on sequential executor (but unlocked).
            startRecording(recordingToStart, recordingPaused);
        } else if (pendingRecordingToFinalize != null) {
            finalizePendingRecording(pendingRecordingToFinalize, error, errorCause);
        }
        mRetainRecordingOnReconfiguring = false;
    }

    /**
     * Returns whether the current video encoder can be used to start a new recording.
     *
     * <p>The video encoder can't be used if it doesn't exist, or if its
     * {@link VideoEncoderSession} is not ready, e.g. it is pending release because a new
     * {@link SurfaceRequest} has arrived. Starting a recording on such an encoder would bind the
     * recording to a surface that the camera is about to release, which leads to
     * {@link VideoRecordEvent.Finalize#ERROR_SOURCE_INACTIVE}. In that case, the pending
     * recording will be started in {@link #onConfigured()} once the new video encoder is
     * configured.
     */
    @ExecutedBy("mSequentialExecutor")
    private boolean isVideoEncoderReadyForNewRecording() {
        if (mVideoEncoder != null && mVideoEncoderSession.isReady()) {
            return true;
        }
        Logger.d(TAG, "Defer the pending recording since the video encoder is not ready. "
                + "VideoEncoder: " + mVideoEncoder + ", VideoEncoderSession: "
                + mVideoEncoderSession);
        return false;
    }

    private static boolean isSameRecording(@NonNull Recording activeRecording,
            @Nullable RecordingRecord recordingRecord) {
        if (recordingRecord == null) {
            return false;
        }

        return activeRecording.getRecordingId() == recordingRecord.getRecordingId();
    }

    /**
     * Setup audio related resources.
     *
     * @throws AudioSourceAccessException if the audio source failed to be setup.
     * @throws InvalidConfigException if the audio encoder failed to be setup.
     */
    @RequiresPermission(Manifest.permission.RECORD_AUDIO)
    @ExecutedBy("mSequentialExecutor")
    private void setupAudio(@NonNull RecordingRecord recordingToStart)
            throws AudioSourceAccessException, InvalidConfigException {
        MediaSpec mediaSpec = getObservableData(mMediaSpec);
        // Resolve the audio mime info
        AudioMimeInfo audioMimeInfo = checkNotNull(mResolvedMediaInfo).getAudioMimeInfo();
        if (audioMimeInfo == null) {
            throw new InvalidConfigException("Audio is required but no audio mime info was found");
        }

        Timebase audioSourceTimebase = Timebase.UPTIME;

        // Gets the expected sample rate ratio for slow-motion effect.
        VideoEncoderConfig videoEncoderConfig = checkNotNull(mVideoEncoderConfig);
        Rational expectedSampleRateRatio;
        if (videoEncoderConfig.isSlowMotion()) {
            expectedSampleRateRatio = new Rational(videoEncoderConfig.getCaptureFrameRate(),
                    videoEncoderConfig.getEncodeFrameRate());
        } else {
            expectedSampleRateRatio = null;
        }

        // Select and create the audio source. Query the audio encoder capabilities up front so the
        // resolved sample rate is supported by both the audio source and the audio encoder.
        AudioEncoderInfo audioEncoderInfo =
                mAudioEncoderFactory.getEncoderInfo(audioMimeInfo.getMimeType());
        AudioSettings audioSettings = resolveAudioSettings(mediaSpec.getAudioSpec(),
                audioMimeInfo.getCompatibleAudioProfile(), expectedSampleRateRatio,
                audioMimeInfo.getMimeType(), audioEncoderInfo);
        if (mAudioSource != null) {
            releaseCurrentAudioSource();
        }
        // TODO: set audioSourceTimebase to AudioSource. Currently AudioSource hard code
        //  AudioTimestamp.TIMEBASE_MONOTONIC.
        mAudioSource = setupAudioSource(recordingToStart, audioSettings);
        AudioSettings audioSourceOutputSettings = mAudioSource.getOutputAudioSettings();
        Logger.d(TAG, String.format("Set up new audio source: 0x%x", mAudioSource.hashCode()));

        // Select and create the audio encoder
        AudioEncoderConfig audioEncoderConfig = resolveAudioEncoderConfig(audioMimeInfo,
                audioSourceTimebase, audioSourceOutputSettings, mediaSpec.getAudioSpec());
        mAudioEncoder = mAudioEncoderFactory.createEncoder(mExecutor, audioEncoderConfig);
        mAudioEncoderConfig = audioEncoderConfig;

        // Connect the audio source to the audio encoder
        Encoder.EncoderInput bufferProvider = mAudioEncoder.getInput();
        if (!(bufferProvider instanceof Encoder.ByteBufferInput)) {
            throw new AssertionError("The EncoderInput of audio isn't a ByteBufferInput.");
        }
        mAudioSource.setBufferProvider((Encoder.ByteBufferInput) bufferProvider);
    }

    @RequiresPermission(Manifest.permission.RECORD_AUDIO)
    @OptIn(markerClass = ExperimentalAudioApi.class)
    private @NonNull AudioSource setupAudioSource(@NonNull RecordingRecord recordingToStart,
            @NonNull AudioSettings audioSettings)
            throws AudioSourceAccessException {
        return recordingToStart.performOneTimeAudioSourceCreation(audioSettings, mAudioProcessors);
    }

    private void releaseCurrentAudioSource() {
        if (mAudioSource == null) {
            throw new AssertionError("Cannot release null audio source.");
        }
        AudioSource audioSource = mAudioSource;
        mAudioSource = null;
        Logger.d(TAG, String.format("Releasing audio source: 0x%x", audioSource.hashCode()));
        // Run callback on direct executor since it is only logging
        Futures.addCallback(audioSource.release(), new FutureCallback<>() {
            @Override
            public void onSuccess(@Nullable Void result) {
                Logger.d(TAG, String.format("Released audio source successfully: 0x%x",
                        audioSource.hashCode()));
            }

            @Override
            public void onFailure(@NonNull Throwable t) {
                Logger.d(TAG, String.format("An error occurred while attempting to "
                        + "release audio source: 0x%x", audioSource.hashCode()));
            }
        }, CameraXExecutors.directExecutor());
    }

    @ExecutedBy("mSequentialExecutor")
    @SuppressWarnings("WeakerAccess") /* synthetic accessor */
    void onEncoderSetupError(@Nullable Throwable cause) {
        RecordingRecord pendingRecordingToFinalize = null;
        synchronized (mLock) {
            switch (mState) {
                case PENDING_PAUSED:
                    // Fall-through
                case PENDING_RECORDING:
                    pendingRecordingToFinalize = mPendingRecordingRecord;
                    mPendingRecordingRecord = null;
                    // Fall-through
                case CONFIGURING:
                    setStreamId(StreamInfo.STREAM_ID_ERROR);
                    setState(State.ERROR);
                    break;
                case ERROR:
                    // Already in an error state. Ignore new error.
                    break;
                case PAUSED:
                    // Fall-through
                case RECORDING:
                    // Fall-through
                case IDLING:
                    // Fall-through
                case RESETTING:
                    // Fall-through
                case STOPPING:
                    throw new AssertionError("Encountered encoder setup error while in unexpected"
                            + " state " + mState + ": " + cause);
            }
        }

        if (pendingRecordingToFinalize != null) {
            finalizePendingRecording(pendingRecordingToFinalize, ERROR_RECORDER_ERROR, cause);
        }
    }

    @ExecutedBy("mSequentialExecutor")
    @SuppressWarnings("WeakerAccess") /* synthetic accessor */
    void setupAndStartMuxer(@NonNull RecordingRecord recordingToStart) {
        if (mMuxer != null) {
            throw new AssertionError("Unable to set up muxer when one already exists.");
        }

        if (isAudioEnabled() && mPendingAudioRingBuffer.isEmpty()) {
            throw new AssertionError("Audio is enabled but no audio sample is ready. Cannot start"
                    + " muxer.");
        }

        if (mPendingFirstVideoData == null) {
            throw new AssertionError("Muxer cannot be started without an encoded video frame.");
        }

        try (EncodedData videoDataToWrite = mPendingFirstVideoData) {
            mPendingFirstVideoData = null;
            List<EncodedData> audioDataToWrite = getAudioDataToWriteAndClearCache(
                    videoDataToWrite.getPresentationTimeUs()
            );
            // Make sure we can write the first audio and video data without hitting the file size
            // limit. Otherwise we will be left with a malformed (empty) track on stop.
            long firstDataSize = videoDataToWrite.size();
            for (EncodedData data : audioDataToWrite) {
                firstDataSize += data.size();
            }
            if (mFileSizeLimitInBytes != OutputOptions.FILE_SIZE_UNLIMITED
                    && firstDataSize > mFileSizeLimitInBytes) {
                Logger.d(TAG,
                        String.format("Initial data exceeds file size limit %d > %d", firstDataSize,
                                mFileSizeLimitInBytes));
                onInProgressRecordingInternalError(recordingToStart,
                        ERROR_FILE_SIZE_LIMIT_REACHED, null);
                return;
            }

            Muxer muxer;
            try {
                int muxerOutputFormat = outputFormatToMuxerFormat(
                        checkNotNull(mResolvedMediaInfo).getContainerInfo().getOutputFormat());
                muxer = recordingToStart.performOneTimeMuxerCreation(muxerOutputFormat,
                        uri -> mOutputUri = uri);
            } catch (IOException e) {
                int error = hasInsufficientStorageOrException(e) ? ERROR_INSUFFICIENT_STORAGE
                        : ERROR_INVALID_OUTPUT_OPTIONS;
                onInProgressRecordingInternalError(recordingToStart, error, e);
                return;
            }

            // A transformation update can arrive asynchronously after start(), e.g. a target
            // rotation change set right before start(), so read the latest one here.
            SurfaceRequest.TransformationInfo transformationInfo = mSourceTransformationInfo;
            if (transformationInfo != null) {
                try {
                    muxer.setOrientationDegrees(transformationInfo.getRotationDegrees());
                } catch (IllegalArgumentException e) {
                    muxer.release();
                    onInProgressRecordingInternalError(recordingToStart,
                            ERROR_INVALID_OUTPUT_OPTIONS, e);
                    return;
                }
            }
            Location location = recordingToStart.getOutputOptions().getLocation();
            if (location != null) {
                try {
                    muxer.setLocation(location.getLatitude(), location.getLongitude());
                } catch (IllegalArgumentException e) {
                    muxer.release();
                    onInProgressRecordingInternalError(recordingToStart,
                            ERROR_INVALID_OUTPUT_OPTIONS, e);
                    return;
                }
            }
            VideoEncoderConfig videoEncoderConfig = checkNotNull(mVideoEncoderConfig);
            if (videoEncoderConfig.isSlowMotion()) {
                try {
                    muxer.setCaptureFps(videoEncoderConfig.getCaptureFrameRate());
                } catch (IllegalArgumentException e) {
                    muxer.release();
                    onInProgressRecordingInternalError(recordingToStart,
                            ERROR_INVALID_OUTPUT_OPTIONS, e);
                    return;
                }
            }

            try {
                Logger.d(TAG, "Muxer.addTrack() for video " + mVideoOutputConfig.getMediaFormat());
                mVideoTrackIndex = muxer.addTrack(
                        checkNotNull(mVideoOutputConfig.getMediaFormat()));
                if (isAudioEnabled()) {
                    Logger.d(TAG,
                            "Muxer.addTrack() for audio " + mAudioOutputConfig.getMediaFormat());
                    mAudioTrackIndex = muxer.addTrack(
                            checkNotNull(mAudioOutputConfig.getMediaFormat()));
                }
                Logger.d(TAG, "Muxer.start()");
                muxer.start();
            } catch (MuxerException e) {
                Logger.w(TAG, "Failed to setup and start muxer", e);
                muxer.release();
                int error = hasInsufficientStorageOrException(e) ? ERROR_INSUFFICIENT_STORAGE
                        : ERROR_UNKNOWN;
                onInProgressRecordingInternalError(recordingToStart, error, e);
                return;
            }

            // Muxer is successfully initialized, transfer the ownership to Recorder.
            mMuxer = muxer;
            // The recording info is set once the muxer has started, since the tracks are created
            // with these configs and the orientation is written above.
            recordingToStart.setRecordingInfo(RecordingInfo.of(videoEncoderConfig,
                    isAudioEnabled() ? mAudioEncoderConfig : null, transformationInfo));
            updateInProgressStreamInfo();

            // Write first data to ensure tracks are not empty
            writeVideoData(videoDataToWrite, recordingToStart);
            for (EncodedData data : audioDataToWrite) {
                writeAudioData(data, recordingToStart);
            }
        }
    }

    @ExecutedBy("mSequentialExecutor")
    private @NonNull List<EncodedData> getAudioDataToWriteAndClearCache(long firstVideoDataTimeUs) {
        List<EncodedData> res = new ArrayList<>();

        while (!mPendingAudioRingBuffer.isEmpty()) {
            EncodedData data = mPendingAudioRingBuffer.dequeue();

            // Add all audio data that has timestamp greater than or equal to the first video data
            // timestamp.
            if (data.getPresentationTimeUs() >= firstVideoDataTimeUs) {
                res.add(data);
            }
        }

        return res;
    }

    @SuppressLint("MissingPermission")
    @ExecutedBy("mSequentialExecutor")
    private void startInternal(@NonNull RecordingRecord recordingToStart) {
        if (mInProgressRecording != null) {
            throw new AssertionError("Attempted to start a new recording while another was in "
                    + "progress.");
        }
        mInProgressRecording = recordingToStart;

        mOutputStorage = mOutputStorageFactory.create(recordingToStart.getOutputOptions());
        long availableBytes = mOutputStorage.getAvailableBytes();
        Logger.d(TAG, "availableBytes = " + formatSize(availableBytes));
        if (hasInsufficientStorage(availableBytes)) {
            finalizeInProgressRecording(ERROR_INSUFFICIENT_STORAGE,
                    new IOException(String.format(INSUFFICIENT_STORAGE_ERROR_MSG, availableBytes,
                            mRequiredFreeStorageBytes)));
            return;
        }
        mAvailableBytesAboveRequired = availableBytes - mRequiredFreeStorageBytes;

        if (recordingToStart.getOutputOptions().getFileSizeLimit() > 0) {
            // Use %95 of the given file size limit as the criteria, which refers to the
            // MPEG4Writer.cpp in libstagefright.
            mFileSizeLimitInBytes = Math.round(
                    recordingToStart.getOutputOptions().getFileSizeLimit() * 0.95);
            Logger.d(TAG, "File size limit in bytes: " + mFileSizeLimitInBytes);
        } else {
            mFileSizeLimitInBytes = OutputOptions.FILE_SIZE_UNLIMITED;
        }

        if (recordingToStart.getOutputOptions().getDurationLimitMillis() > 0) {
            mDurationLimitUs = TimeUnit.MILLISECONDS.toMicros(
                    recordingToStart.getOutputOptions().getDurationLimitMillis());
            Logger.d(TAG, "Duration limit in microseconds: " + mDurationLimitUs);
        } else {
            mDurationLimitUs = OutputOptions.DURATION_UNLIMITED;
        }

        // Configure audio based on the current audio state.
        switch (mAudioState) {
            case ERROR_ENCODER:
                // Fall-through
            case ERROR_SOURCE:
                // Fall-through
            case ENABLED:
                // Fall-through
            case DISABLED:
                throw new AssertionError(
                        "Incorrectly invoke startInternal in audio state " + mAudioState);
            case IDLING:
                setAudioState(recordingToStart.hasAudioEnabled() ? AudioState.ENABLED
                        : AudioState.DISABLED);
                break;
            case INITIALIZING:
                if (recordingToStart.hasAudioEnabled()) {
                    if (!isAudioSupported()) {
                        throw new AssertionError(
                                "The Recorder doesn't support recording with audio");
                    }
                    try {
                        if (!shouldRetainRecording() || mAudioEncoder == null) {
                            setupAudio(recordingToStart);
                        }
                        setAudioState(AudioState.ENABLED);
                    } catch (AudioSourceAccessException | InvalidConfigException e) {
                        Logger.e(TAG, "Unable to create audio resource with error: ", e);
                        AudioState audioState;
                        if (e instanceof InvalidConfigException) {
                            audioState = AudioState.ERROR_ENCODER;
                        } else {
                            audioState = AudioState.ERROR_SOURCE;
                        }
                        setAudioState(audioState);
                        mAudioErrorCause = e;
                    }
                }
                break;
        }

        updateEncoderCallbacks(recordingToStart, false);
        long startTimeUs = mTimeProvider.uptimeUs();
        if (isAudioEnabled()) {
            mAudioSource.setPreferredDevice(recordingToStart.getPreferredAudioDevice());
            mAudioSource.setPreferredMicrophoneDirection(
                    recordingToStart.getPreferredMicrophoneDirection());
            mAudioSource.setPreferredMicrophoneFieldDimension(
                    recordingToStart.getPreferredMicrophoneFieldDimension());
            mAudioSource.start(recordingToStart.isMuted());
            mAudioEncoder.start(startTimeUs);
        }
        mVideoEncoder.start(startTimeUs);

        mInProgressRecording.updateVideoRecordEvent(VideoRecordEvent.start(
                mInProgressRecording.getOutputOptions(),
                getInProgressRecordingStats()));
    }

    @ExecutedBy("mSequentialExecutor")
    private void updateEncoderCallbacks(@NonNull RecordingRecord recordingToStart,
            boolean videoOnly) {
        if (mVideoEncodingFuture != null) {
            mVideoEncodingFuture.cancel(true);
            mVideoEncodingFuture = null;
        }
        if (!videoOnly && mAudioEncodingFuture != null) {
            mAudioEncodingFuture.cancel(true);
            mAudioEncodingFuture = null;
        }

        mVideoEncodingFuture = CallbackToFutureAdapter.getFuture(
                completer -> {
                    mVideoEncoderCompleter = completer;
                    mInProgressVideoEncoder = mVideoEncoder;
                    mVideoEncoder.setEncoderCallback(new EncoderCallback() {
                        @ExecutedBy("mSequentialExecutor")
                        @Override
                        public void onEncodeStart() {
                            // No-op.
                        }

                        @ExecutedBy("mSequentialExecutor")
                        @Override
                        public void onEncodeStop() {
                            if (mVideoEncoderCompleter == completer) {
                                mVideoEncoderCompleter = null;
                            }
                            completer.set(null);
                        }

                        @ExecutedBy("mSequentialExecutor")
                        @Override
                        public void onEncodeError(@NonNull EncodeException e) {
                            if (mVideoEncoderCompleter == completer) {
                                mVideoEncoderCompleter = null;
                            }
                            completer.setException(e);
                        }

                        @ExecutedBy("mSequentialExecutor")
                        @Override
                        public void onEncodedData(@NonNull EncodedData encodedData) {
                            if (!recordingToStart.getPauseResumeDataProcessor()
                                    .processEncodedData(encodedData, true)) {
                                encodedData.close();
                                return;
                            }

                            // If the muxer doesn't yet exist, we may need to create and
                            // start it. Otherwise we can write the data.
                            if (mMuxer == null) {
                                if (mVideoEncoder == null) {
                                    // The video encoder has been released, e.g. the camera is
                                    // unbound during a persistent recording. Drop its data so
                                    // that the encoder can be released, and wait for the next
                                    // video encoder to provide a keyframe.
                                    Logger.d(TAG, "Drop video data since the video encoder has "
                                            + "been released.");
                                    encodedData.close();
                                } else if (!mInProgressRecordingStopping) {
                                    // Clear any previously pending video data since we now
                                    // have newer data.
                                    boolean cachedDataDropped = false;
                                    if (mPendingFirstVideoData != null) {
                                        cachedDataDropped = true;
                                        mPendingFirstVideoData.close();
                                        mPendingFirstVideoData = null;
                                    }

                                    if (encodedData.isKeyFrame()) {
                                        // We have a keyframe. Cache it in case we need to wait
                                        // for audio data.
                                        mPendingFirstVideoData = encodedData;
                                        // If first pending audio data exists or audio is
                                        // disabled, we can start the muxer.
                                        if (!isAudioEnabled()
                                                || !mPendingAudioRingBuffer.isEmpty()) {
                                            Logger.d(TAG, "Received video keyframe. Starting "
                                                    + "muxer...");
                                            setupAndStartMuxer(recordingToStart);
                                        } else {
                                            if (cachedDataDropped) {
                                                Logger.d(TAG, "Replaced cached video keyframe "
                                                        + "with newer keyframe.");
                                            } else {
                                                Logger.d(TAG, "Cached video keyframe while we wait "
                                                        + "for first audio sample before starting "
                                                        + "muxer.");
                                            }
                                        }
                                    } else {
                                        // The first video frame must be key frame, otherwise
                                        // drop it.
                                        if (cachedDataDropped) {
                                            Logger.d(TAG, "Dropped cached keyframe since we have "
                                                    + "new video data and have not yet received "
                                                    + "audio data.");
                                        }
                                        Logger.d(TAG, "Dropped video data since muxer has not yet "
                                                + "started and data is not a keyframe.");
                                        mVideoEncoder.requestKeyFrame();
                                        encodedData.close();
                                    }
                                } else {
                                    // Recording is stopping before muxer has been started.
                                    Logger.d(TAG, "Drop video data since recording is stopping.");
                                    encodedData.close();
                                }
                            } else {
                                // Muxer is already started, write the data.
                                try (EncodedData videoDataToWrite = encodedData) {
                                    writeVideoData(videoDataToWrite, recordingToStart);
                                }
                            }
                        }

                        @ExecutedBy("mSequentialExecutor")
                        @Override
                        public void onOutputConfigUpdate(@NonNull OutputConfig outputConfig) {
                            mVideoOutputConfig = outputConfig;
                        }
                    }, mSequentialExecutor);
                    return "videoEncodingFuture";
                });

        if (isAudioEnabled() && !videoOnly) {
            mAudioEncodingFuture = CallbackToFutureAdapter.getFuture(
                    completer -> {
                        Consumer<Throwable> audioErrorConsumer = throwable -> {
                            if (mAudioErrorCause == null) {
                                // If the audio source or encoder encounters error, update the
                                // status event to notify users. Then continue recording without
                                // audio data.
                                if (throwable instanceof EncodeException) {
                                    setAudioState(AudioState.ERROR_ENCODER);
                                } else {
                                    setAudioState(AudioState.ERROR_SOURCE);
                                }
                                mAudioErrorCause = throwable;
                                mRoutedAudioDevice = null;
                                // The recording continues without an audio track, so drop the
                                // audio data cached before the muxer is started. Otherwise, it
                                // would be written to the muxer without an audio track.
                                clearPendingAudioRingBuffer();
                                updateInProgressStatusEvent(/*printLog=*/true);
                                completer.set(null);
                            }
                        };

                        AudioSource audioSource = mAudioSource;
                        audioSource.setAudioSourceCallback(mSequentialExecutor,
                                new AudioSource.AudioSourceCallback() {
                                    @Override
                                    public void onSilenceStateChanged(boolean silenced) {
                                        if (mIsAudioSourceSilenced != silenced) {
                                            mIsAudioSourceSilenced = silenced;
                                            updateInProgressStatusEvent(/*printLog=*/true);
                                        } else {
                                            Logger.w(TAG, "Audio source silenced transitions"
                                                    + " to the same state " + silenced);
                                        }
                                    }

                                    @Override
                                    public void onError(@NonNull Throwable throwable) {
                                        Logger.e(TAG, "Error occurred after audio source started.",
                                                throwable);
                                        if (throwable instanceof AudioSourceAccessException) {
                                            audioErrorConsumer.accept(throwable);
                                        }
                                    }

                                    @Override
                                    public void onAmplitudeValue(double maxAmplitude) {
                                        mAudioAmplitude = maxAmplitude;
                                    }

                                    @Override
                                    public void onRoutedDeviceChanged(
                                            @Nullable AudioDeviceInfo routedDevice) {
                                        // Ignore the routed device reported after the audio is
                                        // disabled, failed or the audio source is replaced.
                                        // Also ignore it if it was reported for a finalized
                                        // recording, which may share the audio source.
                                        if (mAudioSource != audioSource || !isAudioEnabled()
                                                || mInProgressRecording != recordingToStart
                                                || Objects.equals(mRoutedAudioDevice,
                                                routedDevice)) {
                                            return;
                                        }
                                        mRoutedAudioDevice = routedDevice;
                                        updateInProgressStatusEvent(/*printLog=*/true);
                                    }
                                });

                        mAudioEncoder.setEncoderCallback(new EncoderCallback() {
                            @ExecutedBy("mSequentialExecutor")
                            @Override
                            public void onEncodeStart() {
                                // No-op.
                            }

                            @ExecutedBy("mSequentialExecutor")
                            @Override
                            public void onEncodeStop() {
                                completer.set(null);
                            }

                            @ExecutedBy("mSequentialExecutor")
                            @Override
                            public void onEncodeError(@NonNull EncodeException e) {
                                if (mAudioErrorCause == null) {
                                    audioErrorConsumer.accept(e);
                                }
                            }

                            @ExecutedBy("mSequentialExecutor")
                            @Override
                            public void onEncodedData(@NonNull EncodedData encodedData) {
                                if (mAudioState == AudioState.DISABLED) {
                                    encodedData.close();
                                    throw new AssertionError("Audio is not enabled but audio "
                                            + "encoded data is being produced.");
                                }

                                // The recording proceeds without audio after an audio error, so
                                // drop the audio data still produced by the audio encoder.
                                if (mAudioState == AudioState.ERROR_SOURCE
                                        || mAudioState == AudioState.ERROR_ENCODER) {
                                    encodedData.close();
                                    return;
                                }

                                if (!recordingToStart.getPauseResumeDataProcessor()
                                        .processEncodedData(encodedData, false)) {
                                    encodedData.close();
                                    return;
                                }

                                // If the muxer doesn't yet exist, we may need to create and
                                // start it. Otherwise we can write the data.
                                if (mMuxer == null) {
                                    if (!mInProgressRecordingStopping) {
                                        // BufferCopiedEncodedData is used to copy the content of
                                        // the encoded data, preventing byte buffers of the media
                                        // codec from being occupied. Also, since the resources of
                                        // BufferCopiedEncodedData will be automatically released
                                        // by garbage collection, there is no need to call its
                                        // close() function.
                                        mPendingAudioRingBuffer.enqueue(
                                                new BufferCopiedEncodedData(encodedData));

                                        if (mPendingFirstVideoData != null) {
                                            // Both audio and data are ready. Start the muxer.
                                            Logger.d(TAG, "Received audio data. Starting muxer...");
                                            setupAndStartMuxer(recordingToStart);
                                        } else {
                                            Logger.d(TAG, "Cached audio data while we wait"
                                                    + " for video keyframe before starting muxer.");
                                        }
                                    } else {
                                        // Recording is stopping before muxer has been started.
                                        Logger.d(TAG,
                                                "Drop audio data since recording is stopping.");
                                    }
                                    encodedData.close();
                                } else {
                                    try (EncodedData audioDataToWrite = encodedData) {
                                        writeAudioData(audioDataToWrite, recordingToStart);
                                    }
                                }
                            }

                            @ExecutedBy("mSequentialExecutor")
                            @Override
                            public void onOutputConfigUpdate(@NonNull OutputConfig outputConfig) {
                                mAudioOutputConfig = outputConfig;
                            }
                        }, mSequentialExecutor);
                        return "audioEncodingFuture";
                    });
        }

        // Aggregate non-cancellation-propagating views of the futures. Futures.allAsList() cancels
        // all its inputs once any input is cancelled, so without the wrapping, cancelling a
        // replaced video future would also cancel the retained audio future through the previous
        // aggregated future.
        List<ListenableFuture<Void>> encodingFutures = new ArrayList<>();
        encodingFutures.add(Futures.nonCancellationPropagating(checkNotNull(mVideoEncodingFuture)));
        ListenableFuture<Void> audioEncodingFuture = mAudioEncodingFuture;
        if (audioEncodingFuture != null) {
            encodingFutures.add(Futures.nonCancellationPropagating(audioEncodingFuture));
        }
        Futures.addCallback(Futures.allAsList(encodingFutures),
                new FutureCallback<>() {
                    @Override
                    public void onSuccess(@Nullable List<Void> result) {
                        Logger.d(TAG, "Encodings end successfully.");
                        finalizeInProgressRecording(mRecordingStopError, mRecordingStopErrorCause);
                    }

                    @Override
                    public void onFailure(@NonNull Throwable t) {
                        Preconditions.checkState(mInProgressRecording != null,
                                "In-progress recording shouldn't be null");
                        // If the active recording should be retained, the previous encoder future
                        // has to be canceled without finalizing the recording.
                        if (!shouldRetainRecording() || mInProgressRecordingStopping) {
                            Logger.d(TAG, "Encodings end with error: " + t);
                            finalizeInProgressRecording(mMuxer == null ? ERROR_NO_VALID_DATA
                                    : ERROR_ENCODING_FAILED, t);
                        }
                    }
                },
                // Can use direct executor since completers are always completed on sequential
                // executor.
                CameraXExecutors.directExecutor());
    }

    @ExecutedBy("mSequentialExecutor")
    @SuppressWarnings("WeakerAccess") /* synthetic accessor */
    void writeVideoData(@NonNull EncodedData encodedData,
            @NonNull RecordingRecord recording) {
        // If the video encoder has been released, we should stop writing data to the muxer.
        // This prevents MuxerExceptions and prevents triggering stopInternal() which would
        // incorrectly stop a recording that should be kept. See b/480772922.
        if (mVideoEncoder == null) {
            Logger.d(TAG, "Ignore the video data since the video encoder has been released.");
            return;
        }

        if (mVideoTrackIndex == null) {
            // Throw an exception if the data comes before the track is added.
            throw new AssertionError("Video data comes before the track is added to Muxer.");
        }

        long newRecordingBytes = mRecordingBytes + encodedData.size();
        if (mFileSizeLimitInBytes != OutputOptions.FILE_SIZE_UNLIMITED
                && newRecordingBytes > mFileSizeLimitInBytes) {
            Logger.d(TAG,
                    String.format("Reach file size limit %d > %d", newRecordingBytes,
                            mFileSizeLimitInBytes));
            onInProgressRecordingInternalError(recording, ERROR_FILE_SIZE_LIMIT_REACHED, null);
            return;
        }

        long newRecordingDurationUs = 0L;
        long currentPresentationTimeUs = encodedData.getPresentationTimeUs();
        if (mFirstRecordingVideoDataTimeUs == Long.MAX_VALUE) {
            mFirstRecordingVideoDataTimeUs = currentPresentationTimeUs;
            Logger.d(TAG, String.format("First video time: %d (%s)", mFirstRecordingVideoDataTimeUs,
                    readableUs(mFirstRecordingVideoDataTimeUs)));
        } else {
            newRecordingDurationUs = currentPresentationTimeUs - mFirstRecordingVideoDataTimeUs;

            if (mDurationLimitUs != OutputOptions.DURATION_UNLIMITED) {
                Preconditions.checkState(mPreviousRecordingVideoDataTimeUs != Long.MAX_VALUE,
                        "There should be a previous data for adjusting the duration.");
                // We currently don't send an additional empty buffer (bufferInfo.size = 0) with
                // MediaCodec.BUFFER_FLAG_END_OF_STREAM to let the muxer know the duration of the
                // last data, so it will be assumed to have the same duration as the data before
                // add the estimated value to the duration to ensure the final duration will not
                // exceed the limit.
                long estimatedVideoDataDurationUs =
                        currentPresentationTimeUs - mPreviousRecordingVideoDataTimeUs;
                long estimatedRecordingDurationUs =
                        newRecordingDurationUs + estimatedVideoDataDurationUs;
                if (estimatedRecordingDurationUs > mDurationLimitUs) {
                    Logger.d(TAG, String.format("Video data reaches duration limit %d > %d",
                            estimatedRecordingDurationUs, mDurationLimitUs));
                    onInProgressRecordingInternalError(recording, ERROR_DURATION_LIMIT_REACHED,
                            null);
                    return;
                }
            }
        }

        encodedData.getBufferInfo().presentationTimeUs = newRecordingDurationUs;
        try {
            mMuxer.writeSampleData(mVideoTrackIndex, encodedData.getByteBuffer(),
                    encodedData.getBufferInfo());
        } catch (MuxerException e) {
            Logger.w(TAG, "writeVideoData failed", e);
            int error = hasInsufficientStorageOrException(e) ? ERROR_INSUFFICIENT_STORAGE
                    : ERROR_UNKNOWN;
            onInProgressRecordingInternalError(recording, error, e);
            return;
        }

        mRecordingBytes = newRecordingBytes;
        mRecordingDurationUs = newRecordingDurationUs;
        mPreviousRecordingVideoDataTimeUs = currentPresentationTimeUs;

        updateInProgressStatusEvent(encodedData.isKeyFrame());

        if (newRecordingBytes > mAvailableBytesAboveRequired) {
            long availableBytes = checkNotNull(mOutputStorage).getAvailableBytes();
            Logger.d(TAG, "availableBytes = " + formatSize(availableBytes));
            if (hasInsufficientStorage(availableBytes)) {
                onInProgressRecordingInternalError(recording, ERROR_INSUFFICIENT_STORAGE,
                        new IOException(
                                String.format(INSUFFICIENT_STORAGE_ERROR_MSG, availableBytes,
                                        mRequiredFreeStorageBytes)));
                return;
            }
            mAvailableBytesAboveRequired = availableBytes - mRequiredFreeStorageBytes;
        }
    }

    @ExecutedBy("mSequentialExecutor")
    @SuppressWarnings("WeakerAccess") /* synthetic accessor */
    void writeAudioData(@NonNull EncodedData encodedData,
            @NonNull RecordingRecord recording) {
        // If the audio encoder has been released, we should stop writing data to the muxer.
        // This prevents MuxerExceptions and prevents triggering stopInternal() which would
        // incorrectly stop a recording that should be kept. See b/480772922.
        if (mAudioEncoder == null) {
            Logger.d(TAG, "Ignore the audio data since the audio encoder has been released.");
            return;
        }

        // The muxer may be started without an audio track, e.g. when the audio source or encoder
        // encountered an error before the muxer is started. Audio data encoded after the error
        // can't be written in that case.
        if (mAudioTrackIndex == null) {
            Logger.d(TAG, "Ignore the audio data since the muxer has no audio track.");
            return;
        }

        // Ensure audio starts after the first video frame. This aligns with the logic in
        // #getAudioDataToWriteAndClearCache() and prevents negative duration values when writing
        // to the muxer.
        if (encodedData.getPresentationTimeUs() < mFirstRecordingVideoDataTimeUs) {
            Logger.d(TAG, "Skipping audio data: timestamp precedes first video frame.");
            return;
        }

        long newRecordingBytes = mRecordingBytes + encodedData.size();
        if (mFileSizeLimitInBytes != OutputOptions.FILE_SIZE_UNLIMITED
                && newRecordingBytes > mFileSizeLimitInBytes) {
            Logger.d(TAG,
                    String.format("Reach file size limit %d > %d",
                            newRecordingBytes,
                            mFileSizeLimitInBytes));
            onInProgressRecordingInternalError(recording, ERROR_FILE_SIZE_LIMIT_REACHED, null);
            return;
        }

        long currentPresentationTimeUs = encodedData.getPresentationTimeUs();
        long newRecordingDurationUs = currentPresentationTimeUs - mFirstRecordingVideoDataTimeUs;
        if (mFirstRecordingAudioDataTimeUs == Long.MAX_VALUE) {
            mFirstRecordingAudioDataTimeUs = currentPresentationTimeUs;
            Logger.d(TAG, String.format("First audio time: %d (%s)", mFirstRecordingAudioDataTimeUs,
                    readableUs(mFirstRecordingAudioDataTimeUs)));
        } else {
            if (mDurationLimitUs != OutputOptions.DURATION_UNLIMITED) {
                Preconditions.checkState(mPreviousRecordingAudioDataTimeUs != Long.MAX_VALUE,
                        "There should be a previous data for adjusting the duration.");
                // We currently don't send an additional empty buffer (bufferInfo.size = 0) with
                // MediaCodec.BUFFER_FLAG_END_OF_STREAM to let the muxer know the duration of the
                // last data, so it will be assumed to have the same duration as the data before
                // it. So add the estimated value to the duration to ensure the final duration
                // will not exceed the limit.
                long estimatedAudioDataDurationUs =
                        currentPresentationTimeUs - mPreviousRecordingAudioDataTimeUs;
                long estimatedRecordingDurationUs =
                        newRecordingDurationUs + estimatedAudioDataDurationUs;
                if (estimatedRecordingDurationUs > mDurationLimitUs) {
                    Logger.d(TAG, String.format("Audio data reaches duration limit %d > %d",
                            estimatedRecordingDurationUs, mDurationLimitUs));
                    onInProgressRecordingInternalError(recording, ERROR_DURATION_LIMIT_REACHED,
                            null);
                    return;
                }
            }
        }

        encodedData.getBufferInfo().presentationTimeUs = newRecordingDurationUs;
        try {
            mMuxer.writeSampleData(mAudioTrackIndex,
                    encodedData.getByteBuffer(),
                    encodedData.getBufferInfo());
        } catch (MuxerException e) {
            Logger.w(TAG, "writeAudioData failed", e);
            int error = hasInsufficientStorageOrException(e) ? ERROR_INSUFFICIENT_STORAGE
                    : ERROR_UNKNOWN;
            onInProgressRecordingInternalError(recording, error, e);
            return;
        }

        mRecordingBytes = newRecordingBytes;
        mRecordingAudioBytes += encodedData.size();
        mPreviousRecordingAudioDataTimeUs = currentPresentationTimeUs;
    }

    @ExecutedBy("mSequentialExecutor")
    private void pauseInternal(@NonNull RecordingRecord recordingToPause) {
        // Only pause recording if recording is in-progress and it is not stopping.
        if (mInProgressRecording == recordingToPause && !mInProgressRecordingStopping) {
            long pauseUptimeUs = mTimeProvider.uptimeUs();
            recordingToPause.getPauseResumeDataProcessor().pause(pauseUptimeUs);
            if (isAudioEnabled()) {
                mAudioEncoder.pause(pauseUptimeUs);
            }
            mVideoEncoder.pause(pauseUptimeUs);

            mInProgressRecording.updateVideoRecordEvent(VideoRecordEvent.pause(
                    mInProgressRecording.getOutputOptions(),
                    getInProgressRecordingStats()));
        }
    }

    @ExecutedBy("mSequentialExecutor")
    private void resumeInternal(@NonNull RecordingRecord recordingToResume) {
        // Only resume recording if recording is in-progress and it is not stopping.
        if (mInProgressRecording == recordingToResume && !mInProgressRecordingStopping) {
            long resumeUptimeUs = mTimeProvider.uptimeUs();
            recordingToResume.getPauseResumeDataProcessor().resume(resumeUptimeUs);
            if (isAudioEnabled()) {
                mAudioEncoder.start(resumeUptimeUs);
            }
            // If the recording is resumed while the video encoder is being reconfigured,
            // it's possible that the encoder hasn't been created yet. Then the encoder will
            // be started once it's initialized. So only start the encoder when it's not null.
            if (mVideoEncoder != null) {
                mVideoEncoder.start(resumeUptimeUs);
                mInProgressRecording.updateVideoRecordEvent(VideoRecordEvent.resume(
                        mInProgressRecording.getOutputOptions(),
                        getInProgressRecordingStats()));
            } else {
                // Instead sending here, send the Resume event once the encoder is initialized
                // and started.
                mShouldSendResumeEvent = true;
            }
        }
    }

    @SuppressWarnings("WeakerAccess") /* synthetic accessor */
    @ExecutedBy("mSequentialExecutor")
    void stopInternal(@NonNull RecordingRecord recordingToStop,
            long explicitlyStopTime, @VideoRecordError int stopError,
            @Nullable Throwable errorCause) {
        // Only stop recording if recording is in-progress and it is not already stopping.
        if (mInProgressRecording == recordingToStop && !mInProgressRecordingStopping) {
            mInProgressRecordingStopping = true;
            mRecordingStopError = stopError;
            mRecordingStopErrorCause = errorCause;
            if (isAudioEnabled()) {
                clearPendingAudioRingBuffer();
                mAudioEncoder.stop(explicitlyStopTime);
            }
            if (mPendingFirstVideoData != null) {
                mPendingFirstVideoData.close();
                mPendingFirstVideoData = null;
            }

            // The video encoder may not be attached to the recording if the recording is retained
            // and its encoder has been released, e.g. a new video encoder is configured before
            // stopInternal() runs. Stopping that encoder never completes the video encoding future.
            if (mVideoEncoder != null && mVideoEncoder == mInProgressVideoEncoder) {
                if (mSourceState != SourceState.ACTIVE_NON_STREAMING) {
                    // As b/197047288, if the source is still ACTIVE, we will wait for the source
                    // to become non-streaming before notifying the encoder the source has stopped.
                    // Similarly, if the source is already INACTIVE, we won't know that the source
                    // has stopped until the surface request callback, so we'll wait for that.
                    // In both cases, we set a timeout to ensure the source is always signalled
                    // on devices that require it and to act as a flag that we need to signal the
                    // source stopped.
                    mSourceNonStreamingTimeout = scheduleTask(() ->
                        Logger.d(TAG, "The source didn't become non-streaming "
                                + "before timeout. Waited " + SOURCE_NON_STREAMING_TIMEOUT_MS
                                + "ms"),
                            mSequentialExecutor, SOURCE_NON_STREAMING_TIMEOUT_MS,
                            TimeUnit.MILLISECONDS);
                } else {
                    // Source is already non-streaming. Signal source is stopped right away.
                    notifyEncoderSourceStopped(mVideoEncoder);
                }

                // Stop the encoder. This will tell the encoder to stop encoding new data. We'll
                // notify the encoder when the source has actually stopped in the FutureCallback.
                // If the recording is explicitly stopped by the user, pass the stop timestamp to
                // the encoder so that the encoding can be stop as close as to the actual stop time.
                mVideoEncoder.stop(explicitlyStopTime);
            } else if (mVideoEncoderCompleter != null) {
                CallbackToFutureAdapter.Completer<Void> completer = mVideoEncoderCompleter;
                mVideoEncoderCompleter = null;
                completer.set(null);
            }
        }
    }

    @ExecutedBy("mSequentialExecutor")
    private void muteInternal(@NonNull RecordingRecord recordingToMute, boolean muted) {
        if (recordingToMute.isMuted() == muted) {
            return;
        }
        recordingToMute.mute(muted);
        // Only mute/unmute audio source if recording is in-progress and it is not already stopping.
        if (mInProgressRecording == recordingToMute && !mInProgressRecordingStopping
                && mAudioSource != null) {
            mAudioSource.mute(muted);
        }
    }

    @ExecutedBy("mSequentialExecutor")
    private void setPreferredAudioDeviceInternal(@NonNull RecordingRecord recording,
            @Nullable AudioDeviceInfo device) {
        recording.setPreferredAudioDevice(device);
        // Only apply to the audio source if the recording is in-progress and not stopping. A
        // pending recording applies its preference when its audio source starts.
        if (mInProgressRecording == recording && !mInProgressRecordingStopping
                && isAudioEnabled() && mAudioSource != null) {
            mAudioSource.setPreferredDevice(device);
        }
    }

    @ExecutedBy("mSequentialExecutor")
    private void setPreferredMicrophoneDirectionInternal(@NonNull RecordingRecord recording,
            int direction) {
        recording.setPreferredMicrophoneDirection(direction);
        // Only apply to the audio source if the recording is in-progress and not stopping. A
        // pending recording applies its direction when its audio source starts.
        if (mInProgressRecording == recording && !mInProgressRecordingStopping
                && isAudioEnabled() && mAudioSource != null) {
            mAudioSource.setPreferredMicrophoneDirection(direction);
        }
    }

    @ExecutedBy("mSequentialExecutor")
    private void setPreferredMicrophoneFieldDimensionInternal(@NonNull RecordingRecord recording,
            float zoom) {
        recording.setPreferredMicrophoneFieldDimension(zoom);
        // Only apply to the audio source if the recording is in-progress and not stopping. A
        // pending recording applies its field dimension when its audio source starts.
        if (mInProgressRecording == recording && !mInProgressRecordingStopping
                && isAudioEnabled() && mAudioSource != null) {
            mAudioSource.setPreferredMicrophoneFieldDimension(zoom);
        }
    }

    @SuppressWarnings("WeakerAccess") /* synthetic accessor */
    static void notifyEncoderSourceStopped(@NonNull Encoder encoder) {
        if (encoder instanceof EncoderImpl) {
            ((EncoderImpl) encoder).signalSourceStopped();
        }
    }

    @ExecutedBy("mSequentialExecutor")
    private void clearPendingAudioRingBuffer() {
        while (!mPendingAudioRingBuffer.isEmpty()) {
            mPendingAudioRingBuffer.dequeue().close();
        }
    }

    @ExecutedBy("mSequentialExecutor")
    private void reset() {
        mRetainRecordingOnReconfiguring = false;
        if (mAudioEncoder != null) {
            Logger.d(TAG, "Releasing audio encoder.");
            mAudioEncoder.release();
            mAudioEncoder = null;
            mAudioEncoderConfig = null;
            mAudioOutputConfig = null;
        }
        if (mAudioSource != null) {
            releaseCurrentAudioSource();
        }

        setAudioState(AudioState.INITIALIZING);
        resetVideo();
    }

    @SuppressWarnings("FutureReturnValueIgnored")
    @ExecutedBy("mSequentialExecutor")
    private void tryReleaseVideoEncoder() {
        if (mVideoEncoderSessionToRelease != null) {
            Preconditions.checkState(
                    mVideoEncoderSessionToRelease.getVideoEncoder() == mVideoEncoder);

            Logger.d(TAG, "Releasing video encoder: " + mVideoEncoder);
            // The video encoder waits for its encoded data to be returned before it is released,
            // so return the cached keyframe of the encoder. A retained recording gets a new
            // keyframe from the next video encoder.
            if (mPendingFirstVideoData != null) {
                mPendingFirstVideoData.close();
                mPendingFirstVideoData = null;
            }
            mVideoEncoderSessionToRelease.terminateNow();
            mVideoEncoderSessionToRelease = null;
            mVideoEncoder = null;
            mVideoOutputConfig = null;
            setLatestSurface(null);
        } else {
            safeToCloseVideoEncoder();
        }
    }

    @ExecutedBy("mSequentialExecutor")
    private void onResetVideo() {
        boolean shouldConfigure = true;
        synchronized (mLock) {
            switch (mState) {
                case PENDING_PAUSED:
                    // Fall-through
                case PENDING_RECORDING:
                    updateNonPendingState(State.CONFIGURING);
                    break;
                case ERROR:
                    // Fall-through
                case PAUSED:
                    // Fall-through
                case RECORDING:
                    if (shouldRetainRecording()) {
                        shouldConfigure = false;
                        break;
                    }
                    // Fall-through
                case IDLING:
                    // Fall-through
                case RESETTING:
                    // Fall-through
                case STOPPING:
                    setState(State.CONFIGURING);
                    break;
                case CONFIGURING:
                    // No-op
                    break;
            }
        }

        mNeedsResetBeforeNextStart = false;

        // If the latest surface request hasn't been serviced, use it to re-configure the Recorder.
        // Skip if an active SetupVideoTask is already configuring this request (e.g. when the new
        // request arrived before the previous encoder released), so its retry budget is preserved.
        if (shouldConfigure && mLatestSurfaceRequest != null
                && !mLatestSurfaceRequest.isServiced()
                && (mSetupVideoTask == null
                        || mSetupVideoTask.mSurfaceRequest != mLatestSurfaceRequest)) {
            configureInternal(mLatestSurfaceRequest, mVideoSourceTimebase, false);
        }
    }

    @ExecutedBy("mSequentialExecutor")
    private void resetVideo() {
        if (mVideoEncoder != null) {
            Logger.d(TAG, "Releasing video encoder.");
            tryReleaseVideoEncoder();
        }
        onResetVideo();
    }

    @ExecutedBy("mSequentialExecutor")
    private int internalAudioStateToAudioStatsState(@NonNull AudioState audioState) {
        switch (audioState) {
            case DISABLED:
                // Fall-through
            case IDLING:
                // Audio state will be transitioning to IDLING after the recording is stopped. If
                // the next recording is stopped immediately such as encounter insufficient storage,
                // consider the audio is disabled.
                // Fall-through
            case INITIALIZING:
                // Audio will not be initialized until the first recording with audio enabled is
                // started. So if the audio state is INITIALIZING, consider the audio is disabled.
                return AudioStats.AUDIO_STATE_DISABLED;
            case ENABLED:
                if (mInProgressRecording != null && mInProgressRecording.isMuted()) {
                    return AudioStats.AUDIO_STATE_MUTED;
                } else if (mIsAudioSourceSilenced) {
                    return AudioStats.AUDIO_STATE_SOURCE_SILENCED;
                } else {
                    return AudioStats.AUDIO_STATE_ACTIVE;
                }
            case ERROR_ENCODER:
                return AudioStats.AUDIO_STATE_ENCODER_ERROR;
            case ERROR_SOURCE:
                return AudioStats.AUDIO_STATE_SOURCE_ERROR;
        }
        // Should not reach.
        throw new AssertionError("Invalid internal audio state: " + audioState);
    }

    private @NonNull StreamState internalStateToStreamState(@NonNull State state) {
        return state == State.RECORDING || state == State.STOPPING
                ? StreamState.ACTIVE : StreamState.INACTIVE;
    }

    @SuppressWarnings("WeakerAccess") /* synthetic accessor */
    @ExecutedBy("mSequentialExecutor")
    boolean isAudioEnabled() {
        return mAudioState == AudioState.ENABLED;
    }

    @ExecutedBy("mSequentialExecutor")
    private boolean hasInsufficientStorage(long availableStorageBytes) {
        return availableStorageBytes < mRequiredFreeStorageBytes;
    }

    @ExecutedBy("mSequentialExecutor")
    private boolean hasInsufficientStorageOrException(@Nullable Throwable throwable) {
        if (isStorageFullException(throwable)) {
            return true;
        }
        return hasInsufficientStorage(checkNotNull(mOutputStorage).getAvailableBytes());
    }

    @ExecutedBy("mSequentialExecutor")
    private boolean hasInvalidRecordData() {
        return mRecordingBytes <= 0 || (isAudioEnabled() && mRecordingAudioBytes <= 0);
    }

    @SuppressWarnings("WeakerAccess") /* synthetic accessor */
    @ExecutedBy("mSequentialExecutor")
    void finalizeInProgressRecording(@VideoRecordError int error, @Nullable Throwable throwable) {
        if (mInProgressRecording == null) {
            throw new AssertionError("Attempted to finalize in-progress recording, but no "
                    + "recording is in progress.");
        }

        @VideoRecordError int errorToSend = error;
        Throwable throwableToSend = throwable;
        if (mMuxer != null) {
            try {
                Logger.d(TAG, "Muxer.stop()");
                mMuxer.stop();
            } catch (MuxerException e) {
                Logger.w(TAG, "Muxer failed to stop with error: " + e, e);
                if (errorToSend == ERROR_NONE) {
                    if (hasInsufficientStorageOrException(e)) {
                        errorToSend = ERROR_INSUFFICIENT_STORAGE;
                    } else if (hasInvalidRecordData()) {
                        errorToSend = ERROR_NO_VALID_DATA;
                    } else {
                        errorToSend = ERROR_UNKNOWN;
                    }
                    throwableToSend = e;
                }
            } finally {
                Logger.d(TAG, "Muxer.release()");
                mMuxer.release();
                mMuxer = null;
            }
        } else if (errorToSend == ERROR_NONE) {
            // Muxer was never started, so recording has no data.
            errorToSend = ERROR_NO_VALID_DATA;
        }

        mInProgressRecording.finalizeRecording(mOutputUri);

        OutputOptions outputOptions = mInProgressRecording.getOutputOptions();
        RecordingStats stats = getInProgressRecordingStats();
        OutputResults outputResults = OutputResults.of(mOutputUri);
        mInProgressRecording.updateVideoRecordEvent(errorToSend == ERROR_NONE
                ? VideoRecordEvent.finalize(
                outputOptions,
                stats,
                outputResults)
                : VideoRecordEvent.finalizeWithError(
                        outputOptions,
                        stats,
                        outputResults,
                        errorToSend,
                        throwableToSend));

        RecordingRecord finalizedRecording = mInProgressRecording;
        mInProgressRecording = null;
        mInProgressRecordingStopping = false;
        mAudioTrackIndex = null;
        mVideoTrackIndex = null;
        mVideoEncodingFuture = null;
        mAudioEncodingFuture = null;
        mVideoEncoderCompleter = null;
        mInProgressVideoEncoder = null;
        mOutputUri = Uri.EMPTY;
        mRecordingBytes = 0L;
        mRecordingAudioBytes = 0L;
        mRecordingDurationUs = 0L;
        mFirstRecordingVideoDataTimeUs = Long.MAX_VALUE;
        mFirstRecordingAudioDataTimeUs = Long.MAX_VALUE;
        mPreviousRecordingVideoDataTimeUs = Long.MAX_VALUE;
        mPreviousRecordingAudioDataTimeUs = Long.MAX_VALUE;
        mRecordingStopError = ERROR_UNKNOWN;
        mRecordingStopErrorCause = null;
        mAudioErrorCause = null;
        mAudioAmplitude = AUDIO_AMPLITUDE_NONE;
        mRoutedAudioDevice = null;
        mOutputStorage = null;
        mAvailableBytesAboveRequired = Long.MAX_VALUE;
        clearPendingAudioRingBuffer();
        updateInProgressStreamInfo();

        switch (mAudioState) {
            case IDLING:
                // No-op, the audio is not started, Keep it in IDLING state.
                break;
            case INITIALIZING:
                // No-op, the audio hasn't been initialized. Keep it in INITIALIZING state.
                break;
            case DISABLED:
                // Fall-through
            case ENABLED:
                setAudioState(AudioState.IDLING);
                mAudioSource.stop();
                break;
            case ERROR_ENCODER:
                // Fall-through
            case ERROR_SOURCE:
                // Reset audio state to INITIALIZING if the audio encoder encountered error, so
                // that it can be setup again when the next recording with audio enabled is started.
                setAudioState(AudioState.INITIALIZING);
                // The audio source may have already been started when the error occurred, e.g.
                // the error was reported by the audio source or encoder callback during
                // recording. Since stopInternal() doesn't stop the audio encoder once the audio
                // state is in error, the audio source is still streaming audio data and holding
                // the microphone. Stop it to avoid leaking these resources into the next
                // recording. The audio source can be null if the error occurred while creating
                // it, and stopping an audio source that has never been started is a no-op.
                if (mAudioSource != null) {
                    mAudioSource.stop();
                }
                break;
        }

        onRecordingFinalized(finalizedRecording);
    }

    @ExecutedBy("mSequentialExecutor")
    private void onRecordingFinalized(@NonNull RecordingRecord finalizedRecording) {
        mRetainRecordingOnReconfiguring = false;
        boolean needsReset = false;
        boolean startRecordingPaused = false;
        RecordingRecord recordingToStart = null;
        RecordingRecord pendingRecordingToFinalize = null;
        @VideoRecordError int error = ERROR_NONE;
        Throwable errorCause = null;
        synchronized (mLock) {
            if (mActiveRecordingRecord != finalizedRecording) {
                throw new AssertionError("Active recording did not match finalized recording on "
                        + "finalize.");
            }

            mActiveRecordingRecord.getRecordingState().removeObservers();
            mActiveRecordingRecord = null;
            switch (mState) {
                case RESETTING:
                    needsReset = true;
                    break;
                case PAUSED:
                    // Fall-through
                case RECORDING:
                    // If finalized while in a RECORDING or PAUSED state, then the recording was
                    // likely finalized due to an error.
                    // Fall-through
                case STOPPING:
                    // A retained recording can be finalized after its video encoder has been
                    // released, e.g. it is stopped while the camera is unbound. Then wait for a
                    // new video encoder to be configured.
                    setState(mVideoEncoder == null ? State.CONFIGURING : State.IDLING);
                    break;
                case PENDING_PAUSED:
                    startRecordingPaused = true;
                    // Fall-through
                case PENDING_RECORDING:
                    if (mNonPendingState == State.RESETTING) {
                        needsReset = true;
                    }
                    if (mSourceState == SourceState.INACTIVE) {
                        pendingRecordingToFinalize = mPendingRecordingRecord;
                        mPendingRecordingRecord = null;
                        setState(State.CONFIGURING);
                        error = ERROR_SOURCE_INACTIVE;
                        errorCause = PENDING_RECORDING_ERROR_CAUSE_SOURCE_INACTIVE;
                    } else if (!needsReset) {
                        if (isVideoEncoderReadyForNewRecording()) {
                            recordingToStart = makePendingRecordingActiveLocked(mState);
                        } else {
                            // If there's no VideoEncoder or the session is not ready, it may need
                            // to wait for the new VideoEncoder to be configured.
                            updateNonPendingState(State.CONFIGURING);
                        }
                    }
                    break;
                case ERROR:
                    // Error state is non-recoverable. Nothing to do here.
                    break;
                case CONFIGURING:
                    // Fall-through
                case IDLING:
                    // No-op, the Recorder has been reset (and possibly reconfigured) before the
                    // recording is finalized. So keep the current state.
                    break;
            }
        }

        // Perform required actions from state changes inline on sequential executor but unlocked.
        if (needsReset) {
            reset();
        }
        if (recordingToStart != null) {
            startRecording(recordingToStart, startRecordingPaused);
        } else if (pendingRecordingToFinalize != null) {
            finalizePendingRecording(pendingRecordingToFinalize, error, errorCause);
        }
    }

    @ExecutedBy("mSequentialExecutor")
    void onInProgressRecordingInternalError(@NonNull RecordingRecord recording,
            @VideoRecordError int error, @Nullable Throwable cause) {
        if (recording != mInProgressRecording) {
            throw new AssertionError("Internal error occurred on recording that is not the current "
                    + "in-progress recording.");
        }

        boolean needsStop = false;
        synchronized (mLock) {
            switch (mState) {
                case PAUSED:
                    // Fall-through
                case RECORDING:
                    setState(State.STOPPING);
                    needsStop = true;
                    // Fall-through
                case STOPPING:
                    // Fall-through
                case RESETTING:
                    // Fall-through
                case PENDING_RECORDING:
                    // Fall-through
                case PENDING_PAUSED:
                    // Fall-through
                    if (recording != mActiveRecordingRecord) {
                        throw new AssertionError("Internal error occurred for recording but it is"
                                + " not the active recording.");
                    }
                    break;
                case CONFIGURING:
                    // Fall-through
                case IDLING:
                    // Fall-through
                case ERROR:
                    // The Recorder can be reset (and reconfigured) while the in-progress
                    // recording is still being finalized, e.g. a recording is started while the
                    // previous one is stopping, the camera is unbound and the pending recording
                    // is then stopped. The in-progress recording is normally already stopping,
                    // so stopInternal() is a no-op and it is finalized once its encoders stop.
                    Logger.w(TAG, "In-progress recording error " + error + " occurred in state "
                            + mState + ", stopping: " + mInProgressRecordingStopping);
                    needsStop = true;
                    break;
            }
        }

        if (needsStop) {
            stopInternal(recording, Encoder.NO_TIMESTAMP, error, cause);
        }
    }

    @ExecutedBy("mSequentialExecutor")
    void tryServicePendingRecording() {
        boolean startRecordingPaused = false;
        RecordingRecord recordingToStart = null;
        RecordingRecord pendingRecordingToFinalize = null;
        @VideoRecordError int error = ERROR_NONE;
        Throwable errorCause = null;
        synchronized (mLock) {
            Logger.d(TAG, "tryServicePendingRecording on state: " + mState);
            switch (mState) {
                case PENDING_PAUSED:
                    startRecordingPaused = true;
                    // Fall-through
                case PENDING_RECORDING:
                    if (mSourceState == SourceState.INACTIVE) {
                        pendingRecordingToFinalize = mPendingRecordingRecord;
                        mPendingRecordingRecord = null;
                        restoreNonPendingState(); // Equivalent to setState(mNonPendingState)
                        error = ERROR_SOURCE_INACTIVE;
                        errorCause = PENDING_RECORDING_ERROR_CAUSE_SOURCE_INACTIVE;
                    } else if (mActiveRecordingRecord != null || mNeedsResetBeforeNextStart) {
                        Logger.w(TAG, "PendingRecording is not handled"
                                + ", active recording = " + mActiveRecordingRecord
                                + ", need reset flag = " + mNeedsResetBeforeNextStart);
                        // Active recording is still finalizing or the Recorder is expected to be
                        // reset. Pending recording will be serviced in onRecordingFinalized() or
                        // in onReset().
                    } else if (isVideoEncoderReadyForNewRecording()) {
                        // If there's no VideoEncoder or the session is not ready, it may need to
                        // wait for the new VideoEncoder to be configured.
                        recordingToStart = makePendingRecordingActiveLocked(mState);
                    }
                    break;
                case CONFIGURING:
                    // Fall-through
                case IDLING:
                    // Fall-through
                case RECORDING:
                    // Fall-through
                case PAUSED:
                    // Fall-through
                case STOPPING:
                    // Fall-through
                case RESETTING:
                    // Fall-through
                case ERROR:
                    break;
            }
        }

        if (recordingToStart != null) {
            // Start new active recording inline on sequential executor (but unlocked).
            startRecording(recordingToStart, startRecordingPaused);
        } else if (pendingRecordingToFinalize != null) {
            finalizePendingRecording(pendingRecordingToFinalize, error, errorCause);
        }
    }

    /**
     * Makes the pending recording active and returns the new active recording.
     *
     * <p>This method will not actually start the recording. It is up to the caller to start the
     * returned recording. However, the Recorder.State will be updated to reflect what the state
     * should be after the recording is started. This allows the recording to be started when no
     * longer under lock.
     */
    @GuardedBy("mLock")
    private @NonNull RecordingRecord makePendingRecordingActiveLocked(@NonNull State state) {
        boolean startRecordingPaused = false;
        if (state == State.PENDING_PAUSED) {
            startRecordingPaused = true;
        } else if (state != State.PENDING_RECORDING) {
            throw new AssertionError("makePendingRecordingActiveLocked() can only be called from "
                    + "a pending state.");
        }
        if (mActiveRecordingRecord != null) {
            throw new AssertionError("Cannot make pending recording active because another "
                    + "recording is already active.");
        }
        if (mPendingRecordingRecord == null) {
            throw new AssertionError("Pending recording should exist when in a PENDING"
                    + " state.");
        }
        // Swap the pending recording to the active recording and start it
        RecordingRecord recordingToStart = mActiveRecordingRecord = mPendingRecordingRecord;
        mActiveRecordingRecord.getRecordingState().addObserver(CameraXExecutors.directExecutor(),
                new Observable.Observer<>() {
                    @Override
                    public void onNewData(@Nullable Boolean value) {
                        mIsRecording.setState(value);
                    }

                    @Override
                    public void onError(@NonNull Throwable t) {
                        mIsRecording.setError(t);
                    }
                });
        mPendingRecordingRecord = null;
        // Start recording if start() has been called before video encoder is setup.
        if (startRecordingPaused) {
            setState(State.PAUSED);
        } else {
            setState(State.RECORDING);
        }

        return recordingToStart;
    }

    /**
     * Actually starts a recording on the sequential executor.
     *
     * <p>This is intended to be called while unlocked on the sequential executor. It should only
     * be called immediately after a pending recording has just been made active. The recording
     * passed to this method should be the newly-made-active recording.
     */
    @ExecutedBy("mSequentialExecutor")
    private void startRecording(@NonNull RecordingRecord recordingToStart,
            boolean startRecordingPaused) {
        // Start pending recording inline since we are already on sequential executor.
        startInternal(recordingToStart);
        if (startRecordingPaused) {
            pauseInternal(recordingToStart);
        }
    }

    @SuppressWarnings("WeakerAccess") /* synthetic accessor */
    @ExecutedBy("mSequentialExecutor")
    void updateInProgressStatusEvent(boolean printLog) {
        if (mInProgressRecording != null) {
            mInProgressRecording.updateVideoRecordEvent(
                    VideoRecordEvent.status(
                            mInProgressRecording.getOutputOptions(),
                            getInProgressRecordingStats()),
                    printLog);
        }
    }

    @SuppressWarnings("WeakerAccess") /* synthetic accessor */
    @ExecutedBy("mSequentialExecutor")
    @NonNull RecordingStats getInProgressRecordingStats() {
        return RecordingStats.of(TimeUnit.MICROSECONDS.toNanos(mRecordingDurationUs),
                mRecordingBytes,
                AudioStats.of(internalAudioStateToAudioStatsState(mAudioState), mAudioErrorCause,
                        mAudioAmplitude, mRecordingAudioBytes, mRoutedAudioDevice));
    }

    @SuppressWarnings("WeakerAccess") /* synthetic accessor */
    <T> T getObservableData(@NonNull StateObservable<T> observable) {
        ListenableFuture<T> future = observable.fetchData();
        try {
            // A StateObservable always has a state available and the future got from fetchData()
            // will complete immediately.
            return future.get();
        } catch (ExecutionException | InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }

    boolean isAudioSupported() {
        return getObservableData(mMediaSpec).getAudioSpec().getChannelCount()
                != AudioSpec.CHANNEL_COUNT_NONE;
    }

    @GuardedBy("mLock")
    @SuppressWarnings("WeakerAccess") /* synthetic accessor */
    void setState(@NonNull State state) {
        // If we're attempt to transition to the same state, then we likely have a logic error.
        // All state transitions should be intentional, so throw an AssertionError here.
        if (mState == state) {
            throw new AssertionError("Attempted to transition to state " + state + ", but "
                    + "Recorder is already in state " + state);
        }

        Logger.d(TAG, "Transitioning Recorder internal state: " + mState + " --> " + state);
        // If we are transitioning from a non-pending state to a pending state, we need to store
        // the non-pending state so we can transition back if the pending recording is stopped
        // before it becomes active.
        StreamInfo.StreamState streamState = null;
        if (PENDING_STATES.contains(state)) {
            if (!PENDING_STATES.contains(mState)) {
                if (!VALID_NON_PENDING_STATES_WHILE_PENDING.contains(mState)) {
                    throw new AssertionError(
                            "Invalid state transition. Should not be transitioning "
                                    + "to a PENDING state from state " + mState);
                }
                mNonPendingState = mState;
                streamState = internalStateToStreamState(mNonPendingState);
            }
        } else if (mNonPendingState != null) {
            // Transitioning out of a pending state. Clear the non-pending state.
            mNonPendingState = null;
        }

        mState = state;
        if (streamState == null) {
            streamState = internalStateToStreamState(mState);
        }
        mStreamInfo.setState(StreamInfo.of(mStreamId, streamState,
                getInProgressTransformationInfo()));
    }

    @ExecutedBy("mSequentialExecutor")
    @SuppressWarnings("WeakerAccess") /* synthetic accessor */
    void setLatestSurface(@Nullable Surface surface) {
        if (mLatestSurface == surface) {
            return;
        }
        mLatestSurface = surface;
        synchronized (mLock) {
            setStreamId(surface != null ? surface.hashCode() : StreamInfo.STREAM_ID_ANY);
        }
    }

    @GuardedBy("mLock")
    private void setStreamId(int streamId) {
        if (mStreamId == streamId) {
            return;
        }
        Logger.d(TAG, "Transitioning streamId: " + mStreamId + " --> " + streamId);
        mStreamId = streamId;
        mStreamInfo.setState(StreamInfo.of(streamId, internalStateToStreamState(mState),
                getInProgressTransformationInfo()));
    }

    /**
     * Publishes the transformation info of the in-progress recording via the {@link StreamInfo}.
     */
    @ExecutedBy("mSequentialExecutor")
    private void updateInProgressStreamInfo() {
        synchronized (mLock) {
            SurfaceRequest.TransformationInfo transformationInfo =
                    getInProgressTransformationInfo();
            Logger.d(TAG, "Update stream transformation info: " + transformationInfo);
            mStreamInfo.setState(StreamInfo.of(mStreamId, internalStateToStreamState(mState),
                    transformationInfo));
        }
    }

    /**
     * Returns the transformation info of the in-progress recording, or null if there's no
     * in-progress recording, its muxer hasn't started, or the info isn't available.
     */
    private SurfaceRequest.@Nullable TransformationInfo getInProgressTransformationInfo() {
        RecordingInfo recordingInfo = getInProgressRecordingInfo();
        return recordingInfo != null ? recordingInfo.getTransformationInfo() : null;
    }

    /**
     * Returns the info of the in-progress recording, or null if there's no in-progress recording
     * or its muxer hasn't started.
     */
    private @Nullable RecordingInfo getInProgressRecordingInfo() {
        RecordingRecord inProgressRecording = mInProgressRecording;
        return inProgressRecording != null ? inProgressRecording.getRecordingInfo() : null;
    }

    /**
     * Updates the non-pending state while in a pending state.
     *
     * <p>If called from a non-pending state, an assertion error will be thrown.
     */
    @GuardedBy("mLock")
    private void updateNonPendingState(@NonNull State state) {
        if (!PENDING_STATES.contains(mState)) {
            throw new AssertionError("Can only updated non-pending state from a pending state, "
                    + "but state is " + mState);
        }

        if (!VALID_NON_PENDING_STATES_WHILE_PENDING.contains(state)) {
            throw new AssertionError(
                    "Invalid state transition. State is not a valid non-pending state while in a "
                            + "pending state: " + state);
        }

        if (mNonPendingState != state) {
            mNonPendingState = state;
            mStreamInfo.setState(StreamInfo.of(mStreamId, internalStateToStreamState(state),
                    getInProgressTransformationInfo()));
        }
    }

    /**
     * Convenience for restoring the state to the non-pending state.
     *
     * <p>This is equivalent to calling setState(mNonPendingState), but performs a few safety
     * checks. This can only be called while in a pending state.
     */
    @GuardedBy("mLock")
    private void restoreNonPendingState() {
        if (!PENDING_STATES.contains(mState)) {
            throw new AssertionError("Cannot restore non-pending state when in state " + mState);
        }

        setState(mNonPendingState);
    }

    @SuppressWarnings("WeakerAccess") /* synthetic accessor */
    @ExecutedBy("mSequentialExecutor")
    void setAudioState(@NonNull AudioState audioState) {
        Logger.d(TAG, "Transitioning audio state: " + mAudioState + " --> " + audioState);
        mAudioState = audioState;
    }

    private static @NonNull ScheduledFuture<?> scheduleTask(@NonNull Runnable task,
            @NonNull Executor executor, long delay,
            @SuppressWarnings("SameParameterValue") TimeUnit timeUnit) {
        return CameraXExecutors.mainThreadExecutor().schedule(() -> executor.execute(task), delay,
                timeUnit);
    }

    /**
     * Returns the video MIME types supported by the device that are compatible with Recorder.
     *
     * <p>The returned list contains only those MIME types that are supported by the device's
     * hardware-accelerated encoders and are compatible with Recorder. MIME types that are only
     * supported by software encoders are excluded, since software encoders may not sustain
     * real-time recording. {@link MediaFormat#MIMETYPE_VIDEO_AVC} is the exception: it is also
     * included when the device only has a software AVC encoder, since AVC is the codec Recorder
     * uses by default. This list is a subset of the formats accepted
     * by {@link Builder#setVideoMimeType(String)}.
     *
     * <p>This method should be used to discover available formats at runtime. Once a MIME type is
     * selected from this list, it can be passed to {@link Builder#setVideoMimeType(String)} to
     * configure the recorder. To query specific camera-dependent capabilities for a chosen MIME
     * type, such as supported qualities or dynamic ranges, use
     * {@link #getVideoCapabilities(CameraInfo, String)}.
     *
     * @return A list of strings representing the supported video MIME types.
     * @see Builder#setVideoMimeType(String)
     * @see #getVideoCapabilities(CameraInfo, String)
     */
    @ExperimentalMimeTypeApi
    public static @NonNull List<String> getSupportedVideoMimeTypes() {
        List<String> encoderMimes = CodecUtil.getHardwareVideoEncoderMimeTypes();
        List<String> filteredMimes = new ArrayList<>(encoderMimes);
        // AVC is Recorder's default video codec, and recording without a MIME type already uses
        // whatever AVC encoder the device has, hardware or software. An explicit AVC request
        // must not be stricter than the default, so AVC is exempt from the hardware encoder
        // requirement and is also reported when only a software AVC encoder exists, e.g. on
        // emulators.
        //
        // This matches the Android CDD, which requires an H.264 AVC encoder on handheld devices
        // (CDD 2.2.2 [5.2/H-0-1]) and an H.264 or VP8 encoder on any device with a camera
        // (CDD 5.2 [C-1-1]), but does not require that encoder to be hardware-accelerated.
        if (!filteredMimes.contains(MIMETYPE_VIDEO_AVC)
                && CodecUtil.getVideoEncoderMimeTypes().contains(MIMETYPE_VIDEO_AVC)) {
            filteredMimes.add(MIMETYPE_VIDEO_AVC);
        }
        filteredMimes.retainAll(SUPPORTED_VIDEO_MIME_TYPES);
        return filteredMimes;
    }

    /**
     * Returns the audio MIME types supported by the device that are compatible with Recorder.
     *
     * <p>The returned list contains only those MIME types that are supported by the device's
     * encoders and are compatible with Recorder. This list is a subset of the formats accepted
     * by {@link Builder#setAudioMimeType(String)}.
     *
     * <p>This method should be used to discover available formats at runtime. Once a MIME type is
     * selected from this list, it can be passed to {@link Builder#setAudioMimeType(String)} to
     * configure the recorder.
     *
     * @return A list of strings representing the supported audio MIME types.
     * @see Builder#setAudioMimeType(String)
     */
    @ExperimentalMimeTypeApi
    public static @NonNull List<String> getSupportedAudioMimeTypes() {
        List<String> encoderMimes = CodecUtil.getAudioEncoderMimeTypes();
        List<String> filteredMimes = new ArrayList<>(encoderMimes);
        filteredMimes.retainAll(SUPPORTED_AUDIO_MIME_TYPES);
        return filteredMimes;
    }

    /**
     * Returns the {@link VideoCapabilities} of Recorder with respect to input camera information.
     *
     * <p>{@link VideoCapabilities} provides methods to query supported dynamic ranges and
     * qualities. This information can be used for things like checking if HDR is supported for
     * configuring {@link VideoCapture} to record HDR video.
     *
     * <p>The source of the returned {@link VideoCapabilities} is
     * {@link #VIDEO_CAPABILITIES_SOURCE_CAMCORDER_PROFILE}. To get a {@link VideoCapabilities}
     * from a different source, use {@link Recorder#getVideoCapabilities(CameraInfo, int)}.
     *
     * @param cameraInfo info about the camera.
     * @return VideoCapabilities with respect to the input camera info.
     */
    public static @NonNull VideoCapabilities getVideoCapabilities(@NonNull CameraInfo cameraInfo) {
        return getVideoCapabilitiesInternal(VIDEO_RECORDING_TYPE_REGULAR, cameraInfo,
                VIDEO_CAPABILITIES_SOURCE_CAMCORDER_PROFILE, MIME_TYPE_UNSPECIFIED,
                DEFAULT_VIDEO_ENCODER_INFO_FINDER);
    }

    /**
     * Returns the {@link VideoCapabilities} of Recorder with respect to input camera information
     * and video MIME type.
     *
     * <p>{@link VideoCapabilities} provides methods to query supported dynamic ranges and
     * qualities. This information can be used for things like checking if HDR is supported for
     * configuring {@link VideoCapture} to record HDR video.
     *
     * <p>This method provides an aggregated view of the combined capabilities of the
     * selected camera and the device's video encoder for the specified format. It allows
     * discovery of supported qualities, dynamic ranges, and other constraints associated
     * with a specific encoding format without the need to manually cross-reference
     * camera and encoder capabilities.
     *
     * @param cameraInfo info about the camera.
     * @param mimeType the video MIME type to query capabilities for (e.g., "video/hevc").
     * @return VideoCapabilities with respect to the input camera info and video MIME type, or
     * {@code null} if no capabilities are found for the given MIME type.
     * @see #getSupportedVideoMimeTypes()
     * @see Builder#setVideoMimeType(String)
     */
    public static @Nullable VideoCapabilities getVideoCapabilities(@NonNull CameraInfo cameraInfo,
            @NonNull String mimeType) {
        VideoCapabilities videoCapabilities = getVideoCapabilitiesInternal(
                VIDEO_RECORDING_TYPE_REGULAR, cameraInfo,
                VIDEO_CAPABILITIES_SOURCE_CAMCORDER_PROFILE, mimeType,
                DEFAULT_VIDEO_ENCODER_INFO_FINDER);
        return videoCapabilities == VideoCapabilities.EMPTY ? null : videoCapabilities;
    }

    /**
     * Returns the {@link VideoCapabilities} of Recorder with respect to input camera information
     * and video capabilities source.
     *
     * <p>{@link VideoCapabilities} provides methods to query supported dynamic ranges and
     * qualities. This information can be used for things like checking if HDR is supported for
     * configuring {@link VideoCapture} to record HDR video.
     *
     * <p>The possible video capabilities sources include
     * {@link #VIDEO_CAPABILITIES_SOURCE_CAMCORDER_PROFILE} and
     * {@link #VIDEO_CAPABILITIES_SOURCE_CODEC_CAPABILITIES}.
     *
     * @param cameraInfo              info about the camera.
     * @param videoCapabilitiesSource the video capabilities source.
     * @return VideoCapabilities with respect to the input camera info and video capabilities
     * source.
     */
    public static @NonNull VideoCapabilities getVideoCapabilities(@NonNull CameraInfo cameraInfo,
            @VideoCapabilitiesSource int videoCapabilitiesSource) {
        return getVideoCapabilitiesInternal(VIDEO_RECORDING_TYPE_REGULAR, cameraInfo,
                videoCapabilitiesSource, MIME_TYPE_UNSPECIFIED, DEFAULT_VIDEO_ENCODER_INFO_FINDER);
    }

    /**
     * Returns the high-speed {@link VideoCapabilities} of Recorder with respect to input camera
     * information.
     *
     * <p>The returned {@link VideoCapabilities} provides methods to query supported dynamic
     * ranges, qualities for high-speed video. For recording high-speed and slow-motion
     * videos, refer to {@link HighSpeedVideoSessionConfig}.
     *
     * @param cameraInfo info about the camera.
     * @return high-speed VideoCapabilities with respect to the input camera info, or null if
     * high-speed video is not supported.
     * @see HighSpeedVideoSessionConfig
     */
    public static @Nullable VideoCapabilities getHighSpeedVideoCapabilities(
            @NonNull CameraInfo cameraInfo) {
        return getHighSpeedVideoCapabilities(cameraInfo,
                VIDEO_CAPABILITIES_SOURCE_CAMCORDER_PROFILE);
    }

    /**
     * Returns the high-speed {@link VideoCapabilities} of Recorder with respect to input camera
     * information and video capabilities source.
     *
     * <p>The returned {@link VideoCapabilities} provides methods to query supported dynamic
     * ranges, qualities for high-speed video. For recording high-speed and slow-motion
     * videos, refer to {@link HighSpeedVideoSessionConfig}.
     *
     * <p>The possible video capabilities sources include
     * {@link #VIDEO_CAPABILITIES_SOURCE_CAMCORDER_PROFILE} and
     * {@link #VIDEO_CAPABILITIES_SOURCE_CODEC_CAPABILITIES}.
     *
     * @param cameraInfo              info about the camera.
     * @param videoCapabilitiesSource the video capabilities source.
     * @return high-speed VideoCapabilities with respect to the input camera info and video
     * capabilities source, or null if high-speed video is not supported.
     * @see HighSpeedVideoSessionConfig
     */
    @RestrictTo(RestrictTo.Scope.LIBRARY) // Don't expose this API for the initial version.
    public static @Nullable VideoCapabilities getHighSpeedVideoCapabilities(
            @NonNull CameraInfo cameraInfo,
            @VideoCapabilitiesSource int videoCapabilitiesSource) {
        VideoCapabilities videoCapabilities = getVideoCapabilitiesInternal(
                VIDEO_RECORDING_TYPE_HIGH_SPEED, cameraInfo, videoCapabilitiesSource,
                MIME_TYPE_UNSPECIFIED, DEFAULT_VIDEO_ENCODER_INFO_FINDER);
        return videoCapabilities.getSupportedDynamicRanges().isEmpty() ? null : videoCapabilities;
    }

    @OptIn(markerClass = ExperimentalMimeTypeApi.class)
    private static @NonNull VideoCapabilities getVideoCapabilitiesInternal(
            @VideoRecordingType int videoRecordingType, @NonNull CameraInfo cameraInfo,
            @VideoCapabilitiesSource int videoCapabilitiesSource, @NonNull String mimeType,
            VideoEncoderInfo.@NonNull Finder videoEncoderInfoFinder) {

        CameraInfoInternal cameraInfoInternal = (CameraInfoInternal) cameraInfo;
        if (MIME_TYPE_UNSPECIFIED.equals(mimeType)) {
            EncoderProfilesResolver profilesResolver = getEncoderProfilesResolverInternal(
                    videoRecordingType, cameraInfo, videoCapabilitiesSource,
                    videoEncoderInfoFinder);
            return new RecorderVideoCapabilities(profilesResolver, cameraInfoInternal);
        } else {
            return getSupportedVideoMimeTypes().contains(mimeType)
                    ? new MimeMatchedVideoCapabilities(mimeType, cameraInfoInternal,
                    videoEncoderInfoFinder) : VideoCapabilities.EMPTY;
        }
    }

    /** Gets the {@link EncoderProfilesResolver} for the given camera info. */
    @RestrictTo(RestrictTo.Scope.LIBRARY)
    @Override
    public @NonNull EncoderProfilesResolver getEncoderProfilesResolver(
            @NonNull CameraInfo cameraInfo, int sessionType) {
        int videoCaptureType = sessionType == SESSION_TYPE_HIGH_SPEED
                ? VIDEO_RECORDING_TYPE_HIGH_SPEED : VIDEO_RECORDING_TYPE_REGULAR;

        return getEncoderProfilesResolverInternal(videoCaptureType, cameraInfo,
                mVideoCapabilitiesSource, mVideoEncoderInfoFinder);
    }

    private static @NonNull EncoderProfilesResolver getEncoderProfilesResolverInternal(
            @VideoRecordingType int videoRecordingType,
            @NonNull CameraInfo cameraInfo,
            @VideoCapabilitiesSource int videoCapabilitiesSource,
            VideoEncoderInfo.@NonNull Finder videoEncoderInfoFinder) {
        return EncoderProfilesResolverFactory.getResolver(cameraInfo, videoRecordingType,
                videoCapabilitiesSource, videoEncoderInfoFinder);
    }

    /**
     * Sets the output of the muxer to a newly inserted {@link MediaStore} entry.
     *
     * <p>If the output can't be set, the inserted entry is deleted on a best-effort basis so
     * that no orphaned entry is left in {@link MediaStore}, since no output file is generated
     * for a recording that fails with
     * {@link VideoRecordEvent.Finalize#ERROR_INVALID_OUTPUT_OPTIONS}.
     *
     * @throws IOException if the output can't be set.
     */
    private static void setMuxerOutputToMediaStoreEntry(@NonNull Muxer muxer,
            @Muxer.Format int muxerOutputFormat, @NonNull ContentResolver resolver,
            @NonNull Uri outputUri) throws IOException {
        try {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
                String path = OutputUtil.getAbsolutePathFromUri(resolver, outputUri, MEDIA_COLUMN);
                if (path == null) {
                    throw new IOException("Unable to get path from uri " + outputUri);
                }
                if (!OutputUtil.createParentFolder(new File(path))) {
                    Logger.w(TAG, "Failed to create folder for " + path);
                }
                Logger.d(TAG, "Muxer.setOutput by path = " + path);
                muxer.setOutput(path, muxerOutputFormat);
            } else {
                ParcelFileDescriptor parcelFileDescriptor =
                        OutputUtil.openMediaStoreFileDescriptor(resolver, outputUri);
                try {
                    Logger.d(TAG, "Muxer.setOutput by ParcelFileDescriptor");
                    muxer.setOutput(parcelFileDescriptor, muxerOutputFormat);
                } catch (IOException | RuntimeException e) {
                    try {
                        parcelFileDescriptor.close();
                    } catch (IOException | RuntimeException closeException) {
                        e.addSuppressed(closeException);
                    }
                    throw e;
                }
            }
        } catch (IOException | RuntimeException e) {
            OutputUtil.deleteMediaStoreEntryQuietly(resolver, outputUri);
            throw e;
        }
    }

    /**
     * The info of a recording, e.g. its video and audio encoder configs and orientation.
     *
     * <p>It is set once when the muxer of the recording starts, i.e. when the tracks are created
     * and the orientation is written, and doesn't change for the rest of the recording, e.g. when
     * the recording is retained with a new video encoder. Runtime state, e.g. an audio failure
     * during the recording, is reported via {@link RecordingStats} instead.
     */
    @AutoValue
    abstract static class RecordingInfo {
        /**
         * Returns the config of the video encoder that the video track is created from, e.g. its
         * resolution, frame rate and bitrate.
         */
        abstract @NonNull VideoEncoderConfig getVideoEncoderConfig();

        /**
         * Returns the config of the audio encoder that the audio track is created from, e.g. its
         * sample rate, channel count and bitrate. Null if there's no audio track.
         */
        abstract @Nullable AudioEncoderConfig getAudioEncoderConfig();

        /**
         * Returns the transformation info of the video source when the muxer starts, e.g. its
         * rotation is written as the orientation metadata. Null if it's not available.
         */
        abstract SurfaceRequest.@Nullable TransformationInfo getTransformationInfo();

        static @NonNull RecordingInfo of(@NonNull VideoEncoderConfig videoEncoderConfig,
                @Nullable AudioEncoderConfig audioEncoderConfig,
                SurfaceRequest.@Nullable TransformationInfo transformationInfo) {
            return new AutoValue_Recorder_RecordingInfo(videoEncoderConfig, audioEncoderConfig,
                    transformationInfo);
        }
    }

    @AutoValue
    @OptIn(markerClass = ExperimentalAudioApi.class)
    abstract static class RecordingRecord implements AutoCloseable {

        private final CloseGuardHelper mCloseGuard = CloseGuardHelper.create();

        private final AtomicBoolean mInitialized = new AtomicBoolean(false);

        private final PauseResumeDataProcessor mPauseResumeDataProcessor =
                new PauseResumeDataProcessor();

        private final AtomicReference<MuxerSupplier> mMuxerSupplier = new AtomicReference<>(null);

        private final AtomicReference<AudioSourceSupplier> mAudioSourceSupplier =
                new AtomicReference<>(null);

        private final AtomicReference<Consumer<Uri>> mRecordingFinalizer =
                new AtomicReference<>(ignored -> {
                    /* no-op by default */
                });

        private final AtomicBoolean mMuted = new AtomicBoolean(false);

        private final AtomicReference<AudioDeviceInfo> mPreferredAudioDevice =
                new AtomicReference<>(null);

        private final AtomicInteger mPreferredMicrophoneDirection =
                new AtomicInteger(MicrophoneDirection.MIC_DIRECTION_UNSPECIFIED);

        private volatile float mPreferredMicrophoneFieldDimension = 0f;

        private final AtomicReference<RecordingInfo> mRecordingInfo =
                new AtomicReference<>(null);

        private final @NonNull MutableStateObservable<Boolean> mRecordingState =
                MutableStateObservable.withInitialState(false);

        static @NonNull RecordingRecord from(@NonNull PendingRecording pendingRecording,
                long recordingId) {
            RecordingRecord recordingRecord = new AutoValue_Recorder_RecordingRecord(
                    pendingRecording.getOutputOptions(),
                    pendingRecording.getListenerExecutor(),
                    pendingRecording.getEventListener(),
                    pendingRecording.isAudioEnabled(),
                    pendingRecording.isPersistent(),
                    recordingId
            );
            recordingRecord.mute(pendingRecording.isAudioInitialMuted());
            recordingRecord.setPreferredAudioDevice(pendingRecording.getPreferredAudioDevice());
            recordingRecord.setPreferredMicrophoneDirection(
                    pendingRecording.getPreferredMicrophoneDirection());
            recordingRecord.setPreferredMicrophoneFieldDimension(
                    pendingRecording.getPreferredMicrophoneFieldDimension());
            return recordingRecord;
        }

        abstract @NonNull OutputOptions getOutputOptions();

        abstract @Nullable Executor getCallbackExecutor();

        abstract @Nullable Consumer<VideoRecordEvent> getEventListener();

        abstract boolean hasAudioEnabled();

        abstract boolean isPersistent();

        abstract long getRecordingId();

        /**
         * Sets the info of this recording when its muxer starts.
         *
         * @throws IllegalStateException if the recording info has already been set.
         */
        void setRecordingInfo(@NonNull RecordingInfo recordingInfo) {
            Preconditions.checkState(mRecordingInfo.compareAndSet(null, recordingInfo),
                    "The recording info of recording " + this + " has already been set.");
        }

        /**
         * Returns the info of this recording, or null if its muxer hasn't started.
         */
        @Nullable RecordingInfo getRecordingInfo() {
            return mRecordingInfo.get();
        }

        /**
         * Performs initialization for this recording.
         *
         * @throws AssertionError if this recording has already been initialized.
         * @throws IOException if it fails to duplicate the file descriptor when the
         * {@link #getOutputOptions() OutputOptions} is {@link FileDescriptorOutputOptions}.
         */
        void initializeRecording(@NonNull Context context, @NonNull MuxerFactory muxerFactory,
                @NonNull AudioStreamFactory audioStreamFactory)
                throws IOException {
            if (mInitialized.getAndSet(true)) {
                throw new AssertionError("Recording " + this + " has already been initialized");
            }
            OutputOptions outputOptions = getOutputOptions();

            final ParcelFileDescriptor dupedParcelFileDescriptor;
            if (outputOptions instanceof FileDescriptorOutputOptions) {
                // Duplicate ParcelFileDescriptor to make input descriptor can be safely closed,
                // or throw an IOException if it fails.
                //noinspection resource
                dupedParcelFileDescriptor =
                        ((FileDescriptorOutputOptions) outputOptions)
                                .getParcelFileDescriptor().dup();
            } else {
                dupedParcelFileDescriptor = null;
            }

            mCloseGuard.open("finalizeRecording");

            MuxerSupplier muxerSupplier =
                    (muxerOutputFormat, outputUriCreatedCallback) -> {
                        Muxer muxer = muxerFactory.create(muxerOutputFormat);
                        Uri outputUri = Uri.EMPTY;
                        if (outputOptions instanceof FileOutputOptions) {
                            FileOutputOptions fileOutputOptions = (FileOutputOptions) outputOptions;
                            File file = fileOutputOptions.getFile();
                            if (!OutputUtil.createParentFolder(file)) {
                                Logger.w(TAG,
                                        "Failed to create folder for " + file.getAbsolutePath());
                            }
                            Logger.d(TAG, "Muxer.setOutput by path = " + file.getAbsolutePath());
                            muxer.setOutput(file.getAbsolutePath(), muxerOutputFormat);
                            outputUri = Uri.fromFile(file);
                        } else if (outputOptions instanceof FileDescriptorOutputOptions) {
                            // Use dup'd ParcelFileDescriptor to prevent the descriptor in
                            // OutputOptions from being closed.
                            Logger.d(TAG, "Muxer.setOutput by ParcelFileDescriptor");
                            muxer.setOutput(dupedParcelFileDescriptor, muxerOutputFormat);
                        } else if (outputOptions instanceof MediaStoreOutputOptions) {
                            MediaStoreOutputOptions mediaStoreOutputOptions =
                                    (MediaStoreOutputOptions) outputOptions;

                            ContentValues contentValues = resolveContentValues(
                                    mediaStoreOutputOptions, muxer);
                            try {
                                outputUri = mediaStoreOutputOptions.getContentResolver().insert(
                                        mediaStoreOutputOptions.getCollectionUri(), contentValues);
                            } catch (RuntimeException e) {
                                throw new IOException("Unable to create MediaStore entry by " + e,
                                        e);
                            }
                            if (outputUri == null) {
                                throw new IOException("Unable to create MediaStore entry.");
                            }
                            setMuxerOutputToMediaStoreEntry(muxer, muxerOutputFormat,
                                    mediaStoreOutputOptions.getContentResolver(), outputUri);
                        } else {
                            throw new AssertionError(
                                    "Invalid output options type: "
                                            + outputOptions.getClass().getSimpleName());
                        }
                        outputUriCreatedCallback.accept(outputUri);
                        return muxer;
                    };
            mMuxerSupplier.set(muxerSupplier);

            Consumer<Uri> recordingFinalizer = null;
            if (hasAudioEnabled()) {
                mAudioSourceSupplier.set(getAudioSourceSupplier(context, audioStreamFactory));
            }

            if (outputOptions instanceof MediaStoreOutputOptions) {
                MediaStoreOutputOptions mediaStoreOutputOptions =
                        (MediaStoreOutputOptions) outputOptions;
                // TODO(b/201946954): Investigate whether we should add a setting to disable
                //  scan/update to allow users to perform it themselves.
                if (Build.VERSION.SDK_INT >= 29) {
                    recordingFinalizer = outputUri -> {
                        if (outputUri.equals(Uri.EMPTY)) {
                            return;
                        }
                        // Workaround: Explicitly update to NOT_PENDING even if it wasn't set.
                        // This helps display the video duration on the Google Photos thumbnails.
                        ContentValues contentValues = new ContentValues();
                        contentValues.put(MediaStore.Video.Media.IS_PENDING, NOT_PENDING);
                        try {
                            mediaStoreOutputOptions.getContentResolver().update(outputUri,
                                    contentValues, null, null);
                        } catch (RuntimeException e) {
                            Logger.w(TAG, "Unable to update MediaStoreOutputOptions with URI: "
                                    + outputUri, e);
                        }
                    };
                } else {
                    // Context will only be held in local scope of the consumer so it will not be
                    // retained after finalizeOutputFile() is called.
                    recordingFinalizer = outputUri -> {
                        if (outputUri.equals(Uri.EMPTY)) {
                            return;
                        }
                        String filePath = OutputUtil.getAbsolutePathFromUri(
                                mediaStoreOutputOptions.getContentResolver(), outputUri,
                                MEDIA_COLUMN);
                        if (filePath != null) {
                            // Use null mime type list to have MediaScanner derive mime type from
                            // extension
                            MediaScannerConnection.scanFile(context,
                                    new String[]{filePath}, /*mimeTypes=*/null, (path, uri) -> {
                                        if (uri == null) {
                                            Logger.e(TAG, String.format("File scanning operation "
                                                    + "failed [path: %s]", path));
                                        } else {
                                            Logger.d(TAG, String.format("File scan completed "
                                                    + "successfully [path: %s, URI: %s]", path,
                                                    uri));
                                        }
                                    });
                        } else {
                            Logger.d(TAG,
                                    "Skipping media scanner scan. Unable to retrieve file path "
                                            + "from URI: " + outputUri);
                        }
                    };
                }
            }

            if (recordingFinalizer != null) {
                mRecordingFinalizer.set(recordingFinalizer);
            }
        }

        @NonNull
        private ContentValues resolveContentValues(
                @NonNull MediaStoreOutputOptions mediaStoreOutputOptions, @NonNull Muxer muxer) {
            ContentValues contentValues =
                    new ContentValues(mediaStoreOutputOptions.getContentValues());
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
                    && !muxer.isInterruptionResilient()) {
                // Toggle on pending status for the video file. The saved file
                // will be hidden until the pending flag is changed to NOT_PENDING.
                contentValues.put(MediaStore.Video.Media.IS_PENDING, PENDING);
            }
            return contentValues;
        }

        @NonNull
        private static AudioSourceSupplier getAudioSourceSupplier(@NonNull Context context,
                @NonNull AudioStreamFactory audioStreamFactory) {
            Context attributionContext;
            if (Build.VERSION.SDK_INT >= 31) {
                // Context is the persistent application context from PendingRecording. The
                // supplier reference is cleared after performOneTimeAudioSourceCreation(), though
                // AudioStreamImpl may retain the persistent application context until release().
                attributionContext = context;
            } else {
                // Do not set (or retain) context on other API levels
                attributionContext = null;
            }

            // Use anonymous inner class instead of lambda since we need to propagate
            // permission requirements
            @SuppressWarnings("Convert2Lambda")
            AudioSourceSupplier audioSourceSupplier = new AudioSourceSupplier() {
                @Override
                @RequiresPermission(Manifest.permission.RECORD_AUDIO)
                public @NonNull AudioSource get(@NonNull AudioSettings settings,
                        @NonNull Executor executor,
                        @NonNull List<AudioProcessor> audioProcessors)
                        throws AudioSourceAccessException {
                    return new AudioSource(settings, executor, attributionContext, audioProcessors,
                            audioStreamFactory);
                }
            };

            return audioSourceSupplier;
        }

        @NonNull PauseResumeDataProcessor getPauseResumeDataProcessor() {
            return mPauseResumeDataProcessor;
        }

        /** Updates the recording status and callback to users. */
        void updateVideoRecordEvent(@NonNull VideoRecordEvent event) {
            updateVideoRecordEvent(event, /*printLog=*/true);
        }

        /**
         * Updates the recording status and callback to users.
         */
        void updateVideoRecordEvent(@NonNull VideoRecordEvent event, boolean printLog) {
            if (!Objects.equals(event.getOutputOptions(), getOutputOptions())) {
                throw new AssertionError("Attempted to update event listener with event from "
                    + "incorrect recording [Recording: " + event.getOutputOptions()
                        + ", Expected: " + getOutputOptions() + "]");
            }
            if (printLog) {
                String message = "Sending VideoRecordEvent " + event.getClass().getSimpleName();
                if (event instanceof VideoRecordEvent.Finalize) {
                    VideoRecordEvent.Finalize finalizeEvent = (VideoRecordEvent.Finalize) event;
                    if (finalizeEvent.hasError()) {
                        message += String.format(" [error: %s]",
                                VideoRecordEvent.Finalize.errorToString(
                                        finalizeEvent.getError()));
                    }
                }
                Logger.d(TAG, message);
            }
            updateRecordingState(event);
            if (getCallbackExecutor() != null && getEventListener() != null) {
                try {
                    getCallbackExecutor().execute(() -> getEventListener().accept(event));
                } catch (RejectedExecutionException e) {
                    Logger.e(TAG, "The callback executor is invalid.", e);
                }
            }
        }

        private void updateRecordingState(@NonNull VideoRecordEvent event) {
            if (event instanceof VideoRecordEvent.Start
                    || event instanceof VideoRecordEvent.Resume) {
                mRecordingState.setState(true);
            } else if (event instanceof VideoRecordEvent.Pause
                    || event instanceof VideoRecordEvent.Finalize) {
                mRecordingState.setState(false);
            }
        }

        // Provides only true/false i.e. whether recording or not right now. More states can be
        // added later if ever required.
        @NonNull StateObservable<Boolean> getRecordingState() {
            return mRecordingState;
        }

        /**
         * Creates an {@link AudioSource} for this recording.
         *
         * <p>An audio source can only be created once per recording, so subsequent calls to this
         * method will throw an {@link AssertionError}.
         *
         * <p>Calling this method when audio is not enabled for this recording will also throw an
         * {@link AssertionError}.
         */
        @RequiresPermission(Manifest.permission.RECORD_AUDIO)
        @NonNull AudioSource performOneTimeAudioSourceCreation(@NonNull AudioSettings settings,
                @NonNull List<AudioProcessor> audioProcessors)
                throws AudioSourceAccessException {
            if (!hasAudioEnabled()) {
                throw new AssertionError("Recording does not have audio enabled. Unable to create"
                        + " audio source for recording " + this);
            }

            AudioSourceSupplier audioSourceSupplier = mAudioSourceSupplier.getAndSet(null);
            if (audioSourceSupplier == null) {
                throw new AssertionError("One-time audio source creation has already occurred for"
                        + " recording " + this);
            }

            return audioSourceSupplier.get(settings, AUDIO_EXECUTOR, audioProcessors);
        }

        /**
         * Creates a {@link Muxer} for this recording.
         *
         * <p>A muxer can only be created once per recording, so subsequent calls to this method
         * will throw an {@link AssertionError}.
         *
         * @param muxerOutputFormat the output file format.
         * @param outputUriCreatedCallback A callback that will send the returned muxer's
         *                                 output {@link Uri}. It will be {@link Uri#EMPTY} if the
         *                                 {@link #getOutputOptions() OutputOptions} is
         *                                 {@link FileDescriptorOutputOptions}.
         *                                 Note: This callback will be called inline.
         * @return the muxer.
         * @throws IOException if the creation of the muxer fails.
         * @throws AssertionError if the recording is not initialized or subsequent calls to this
         * method.
         */
        @NonNull Muxer performOneTimeMuxerCreation(@Muxer.Format int muxerOutputFormat,
                @NonNull Consumer<Uri> outputUriCreatedCallback) throws IOException {
            if (!mInitialized.get()) {
                throw new AssertionError("Recording " + this + " has not been initialized");
            }
            MuxerSupplier muxerSupplier = mMuxerSupplier.getAndSet(null);
            if (muxerSupplier == null) {
                throw new AssertionError("One-time muxer creation has already occurred for"
                        + " recording " + this);
            }

            try {
                return muxerSupplier.get(muxerOutputFormat, outputUriCreatedCallback);
            } catch (RuntimeException e) {
                throw new IOException("Failed to create Muxer by " + e, e);
            }
        }

        /**
         * Performs final operations required to finalize this recording.
         *
         * <p>Recording finalization can only occur once. Any subsequent calls to this method or
         * {@link #close()} will throw an {@link AssertionError}.
         *
         * <p>Finalizing an uninitialized recording is no-op.
         *
         * @param uri The uri of the output file.
         */
        void finalizeRecording(@NonNull Uri uri) {
            if (!mInitialized.get()) {
                return;
            }
            finalizeRecordingInternal(mRecordingFinalizer.getAndSet(null), uri);
        }

        void mute(boolean muted) {
            mMuted.set(muted);
        }

        boolean isMuted() {
            return mMuted.get();
        }

        void setPreferredAudioDevice(@Nullable AudioDeviceInfo device) {
            mPreferredAudioDevice.set(device);
        }

        @Nullable AudioDeviceInfo getPreferredAudioDevice() {
            return mPreferredAudioDevice.get();
        }

        void setPreferredMicrophoneDirection(int direction) {
            mPreferredMicrophoneDirection.set(direction);
        }

        int getPreferredMicrophoneDirection() {
            return mPreferredMicrophoneDirection.get();
        }

        void setPreferredMicrophoneFieldDimension(float zoom) {
            mPreferredMicrophoneFieldDimension = zoom;
        }

        float getPreferredMicrophoneFieldDimension() {
            return mPreferredMicrophoneFieldDimension;
        }

        /**
         * Close this recording, as if calling {@link #finalizeRecording(Uri)} with parameter
         * {@link Uri#EMPTY}.
         *
         * <p>This method is equivalent to calling {@link #finalizeRecording(Uri)} with parameter
         * {@link Uri#EMPTY}.
         *
         * <p>Recording finalization can only occur once. Any subsequent calls to this method or
         * {@link #finalizeRecording(Uri)} will throw an {@link AssertionError}.
         *
         * <p>Closing an uninitialized recording is no-op.
         */
        @Override
        public void close() {
            finalizeRecording(Uri.EMPTY);
        }

        @Override
        @SuppressWarnings({"GenericException", "removal"}) // super.finalize() throws Throwable
        protected void finalize() throws Throwable {
            try {
                mCloseGuard.warnIfOpen();
                Consumer<Uri> finalizer = mRecordingFinalizer.getAndSet(null);
                if (finalizer != null) {
                    finalizeRecordingInternal(finalizer, Uri.EMPTY);
                }
            } finally {
                super.finalize();
            }
        }

        private void finalizeRecordingInternal(@Nullable Consumer<Uri> finalizer,
                @NonNull Uri uri) {
            if (finalizer == null) {
                throw new AssertionError(
                        "Recording " + this + " has already been finalized");
            }
            mCloseGuard.close();
            finalizer.accept(uri);
        }

        private interface MuxerSupplier {
            @NonNull Muxer get(@Muxer.Format int muxerOutputFormat,
                    @NonNull Consumer<Uri> outputUriCreatedCallback) throws IOException;
        }

        private interface AudioSourceSupplier {
            @RequiresPermission(Manifest.permission.RECORD_AUDIO)
            @NonNull AudioSource get(@NonNull AudioSettings settings,
                    @NonNull Executor audioSourceExecutor,
                    @NonNull List<AudioProcessor> audioProcessors)
                    throws AudioSourceAccessException;
        }
    }

    /**
     * Builder class for {@link Recorder} objects.
     */
    public static final class Builder {

        private final MediaSpec.Builder mMediaSpecBuilder;
        private @VideoCapabilitiesSource int mVideoCapabilitiesSource =
                VIDEO_CAPABILITIES_SOURCE_CAMCORDER_PROFILE;
        private Executor mExecutor = null;
        private VideoEncoderFactory mVideoEncoderFactory = DEFAULT_VIDEO_ENCODER_FACTORY;
        private AudioEncoderFactory mAudioEncoderFactory = DEFAULT_AUDIO_ENCODER_FACTORY;
        private MuxerFactory mMuxerFactory = DEFAULT_MUXER_FACTORY;
        private OutputStorage.Factory mOutputStorageFactory = OUTPUT_STORAGE_FACTORY_DEFAULT;
        private AudioStreamFactory mAudioStreamFactory = DEFAULT_AUDIO_STREAM_FACTORY;
        private long mRequiredFreeStorageBytes = REQUIRED_FREE_STORAGE_UNSET;
        @OptIn(markerClass = ExperimentalAudioApi.class)
        private List<AudioProcessor> mAudioProcessors = Collections.emptyList();

        /**
         * Constructor for {@code Recorder.Builder}.
         *
         * <p>Creates a builder which is pre-populated with appropriate default configuration
         * options.
         */
        public Builder() {
            mMediaSpecBuilder = MEDIA_SPEC_DEFAULT.toBuilder();
        }

        /** Sets the output format. */
        @RestrictTo(RestrictTo.Scope.LIBRARY)
        public @NonNull Builder setOutputFormat(@MediaSpec.OutputFormat int outputFormat) {
            mMediaSpecBuilder.setOutputFormat(outputFormat);
            return this;
        }

        /**
         * Sets the desired video MIME type for the recording.
         *
         * <p>If not set, CameraX automatically chooses an appropriate video codec based on
         * device capabilities. Only call this method if a specific override is required.
         *
         * <p>The supported formats will depend on the device capability and can be queried by
         * {@link Recorder#getSupportedVideoMimeTypes()} at runtime. The Recorder is designed to
         * support the following MIME types:
         * <ul>
         * <li>AV1 ({@link MediaFormat#MIMETYPE_VIDEO_AV1})</li>
         * <li>MPEG-4 ({@link MediaFormat#MIMETYPE_VIDEO_MPEG4})</li>
         * <li>H.263 ({@link MediaFormat#MIMETYPE_VIDEO_H263})</li>
         * <li>H.264 ({@link MediaFormat#MIMETYPE_VIDEO_AVC})</li>
         * <li>H.265 ({@link MediaFormat#MIMETYPE_VIDEO_HEVC})</li>
         * <li>VP8 ({@link MediaFormat#MIMETYPE_VIDEO_VP8})</li>
         * <li>VP9 ({@link MediaFormat#MIMETYPE_VIDEO_VP9})</li>
         * <li>APV ({@link MediaFormat#MIMETYPE_VIDEO_APV})</li>
         * <li>Dolby Vision ({@link MediaFormat#MIMETYPE_VIDEO_DOLBY_VISION})</li>
         * </ul>
         *
         * If a MIME type supported by Recorder is provided, but that MIME type is not supported
         * by the device, an {@link IllegalArgumentException} will be thrown when binding the
         * {@link VideoCapture} use case that uses this recorder. A MIME type that is only
         * supported by software encoders on the device is treated as not supported, except
         * {@link MediaFormat#MIMETYPE_VIDEO_AVC}, which is also supported with a software
         * encoder.
         *
         * <p>If a custom video MIME type is set but an audio MIME type is left as unspecified,
         * CameraX will automatically select a compatible audio codec and container format based
         * on the chosen video format.
         *
         * <p>MIME type specific capabilities for a given camera, such as supported qualities and
         * dynamic ranges, can be queried using
         * {@link Recorder#getVideoCapabilities(CameraInfo, String)}.
         *
         * @param mimeType The desired video MIME type.
         * @return This {@link Builder} instance.
         * @throws IllegalArgumentException if {@code mimeType} is not a video format supported
         * by the Recorder (listed above).
         * @see Recorder#getSupportedVideoMimeTypes()
         * @see Recorder#getVideoCapabilities(CameraInfo, String)
         */
        public @NonNull Builder setVideoMimeType(@NonNull String mimeType) {
            checkArgument(SUPPORTED_VIDEO_MIME_TYPES.contains(mimeType),
                    "Unsupported video MIME type: " + mimeType);
            mMediaSpecBuilder.configureVideo(builder -> builder.setMimeType(mimeType));
            return this;
        }

        /**
         * Sets the desired audio MIME type for the recording.
         *
         * <p>If not set, CameraX automatically chooses an appropriate audio codec based on
         * device capabilities. Only call this method if a specific override is required.
         *
         * <p>The supported formats will depend on the device capability and can be queried by
         * {@link Recorder#getSupportedAudioMimeTypes()} at runtime. The Recorder is designed to
         * support the following MIME types:
         * <ul>
         * <li>AAC ({@link MediaFormat#MIMETYPE_AUDIO_AAC})</li>
         * <li>AMR-NB ({@link MediaFormat#MIMETYPE_AUDIO_AMR_NB})</li>
         * <li>AMR-WB ({@link MediaFormat#MIMETYPE_AUDIO_AMR_WB})</li>
         * <li>Opus ({@link MediaFormat#MIMETYPE_AUDIO_OPUS})</li>
         * <li>Vorbis ({@link MediaFormat#MIMETYPE_AUDIO_VORBIS})</li>
         * </ul>
         *
         * If a MIME type supported by Recorder is provided, but that MIME type is not supported
         * by the device, an {@link IllegalArgumentException} will be thrown when binding the
         * {@link VideoCapture} use case that uses this recorder.
         *
         * <p>If a custom audio MIME type is set but a video MIME type is left as unspecified,
         * CameraX will automatically select a compatible video codec and container format based
         * on the chosen audio format.
         *
         * @param mimeType The desired audio MIME type.
         * @return This {@link Builder} instance.
         * @throws IllegalArgumentException if {@code mimeType} is not an audio format supported
         * by the Recorder (listed above).
         * @see Recorder#getSupportedAudioMimeTypes()
         */
        public @NonNull Builder setAudioMimeType(@NonNull String mimeType) {
            checkArgument(SUPPORTED_AUDIO_MIME_TYPES.contains(mimeType),
                    "Unsupported audio MIME type: " + mimeType);
            mMediaSpecBuilder.configureAudio(builder -> builder.setMimeType(mimeType));
            return this;
        }

        /**
         * Sets the {@link Executor} that runs the Recorder background task.
         *
         * <p>The executor is used to run the Recorder tasks, the audio encoding and the video
         * encoding. For the best performance, it's recommended to be an {@link Executor} that is
         * capable of running at least two tasks concurrently, such as a
         * {@link java.util.concurrent.ThreadPoolExecutor} backed by 2 or more threads.
         *
         * <p>The executor must keep accepting tasks for the lifetime of the Recorder. It should
         * not reject tasks, e.g. by using a bounded queue with an abort policy. If the executor
         * is an {@link java.util.concurrent.ExecutorService}, do not shut it down while the
         * Recorder may still be used, including while any recording is finalizing. Otherwise,
         * encoding tasks will be dropped and recordings may fail or stop producing data.
         *
         * <p>If not set, the Recorder will be run on the IO executor internally managed by CameraX.
         */
        public @NonNull Builder setExecutor(@NonNull Executor executor) {
            Preconditions.checkNotNull(executor, "The specified executor can't be null.");
            mExecutor = executor;
            return this;
        }

        // Usually users can use the CameraX predefined configuration for creating a recorder. We
        // may see which options of MediaSpec to be exposed.

        /**
         * Sets the {@link QualitySelector} of this Recorder.
         *
         * <p>The provided quality selector is used to select the resolution of the recording
         * depending on the resolutions supported by the camera and codec capabilities.
         *
         * <p>If no quality selector is provided, the default is
         * {@link Recorder#DEFAULT_QUALITY_SELECTOR}.
         *
         * <p>{@link #setAspectRatio(int)} can be used with to specify the intended video aspect
         * ratio.
         *
         * @see QualitySelector
         * @see #setAspectRatio(int)
         */
        public @NonNull Builder setQualitySelector(@NonNull QualitySelector qualitySelector) {
            Preconditions.checkNotNull(qualitySelector,
                    "The specified quality selector can't be null.");
            mMediaSpecBuilder.configureVideo(
                    builder -> builder.setQualitySelector(qualitySelector));
            return this;
        }

        /** Sets the {@link MuxerFactory} of this Recorder. */
        @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
        public @NonNull Builder setMuxerFactory(@NonNull MuxerFactory muxerFactory) {
            mMuxerFactory = muxerFactory;
            return this;
        }

        /**
         * Sets the video capabilities source.
         *
         * <p>Possible values include {@link #VIDEO_CAPABILITIES_SOURCE_CAMCORDER_PROFILE} and
         * {@link #VIDEO_CAPABILITIES_SOURCE_CODEC_CAPABILITIES}. The final selected quality
         * from the {@link QualitySelector} will be affected by the source. See the document of
         * the constants for more detail.
         *
         * <p>{@link #VIDEO_CAPABILITIES_SOURCE_CAMCORDER_PROFILE} will be the default if not set.
         *
         * @param videoCapabilitiesSource the video capabilities source.
         * @return the builder instance.
         * @throws IllegalArgumentException if videoCapabilitiesSource is not one of the possible
         * values.
         */
        public @NonNull Builder setVideoCapabilitiesSource(
                @VideoCapabilitiesSource int videoCapabilitiesSource) {
            checkArgument(videoCapabilitiesSource == VIDEO_CAPABILITIES_SOURCE_CAMCORDER_PROFILE
                            || videoCapabilitiesSource
                            == VIDEO_CAPABILITIES_SOURCE_CODEC_CAPABILITIES,
                    "Not a supported video capabilities source: " + videoCapabilitiesSource);
            mVideoCapabilitiesSource = videoCapabilitiesSource;
            return this;
        }

        /**
         * Sets the intended video encoding bitrate for recording.
         *
         * <p>The target video encoding bitrate attempts to keep the actual video encoding
         * bitrate close to the requested {@code bitrate}. Bitrate may vary during a recording
         * depending on the scene being recorded.
         *
         * <p>Additional checks will be performed on the requested {@code bitrate} to make sure the
         * specified bitrate is applicable, and sometimes the passed bitrate will be changed
         * internally to ensure the video recording can proceed smoothly based on the
         * capabilities of the platform.
         *
         * <p>This API only affects the video stream and should not be considered the
         * target for the entire recording. The audio stream's bitrate is not affected by this API.
         *
         * <p>If this method isn't called, an appropriate bitrate for normal video
         * recording is selected by default. Only call this method if a custom bitrate is desired.
         *
         * @param bitrate the target video encoding bitrate in bits per second.
         * @throws IllegalArgumentException if bitrate is 0 or less.
         */
        public @NonNull Builder setTargetVideoEncodingBitRate(@IntRange(from = 1) int bitrate) {
            if (bitrate <= 0) {
                throw new IllegalArgumentException("The requested target bitrate " + bitrate
                        + " is not supported. Target bitrate must be greater than 0.");
            }

            mMediaSpecBuilder.configureVideo(builder -> builder.setBitrate(bitrate));
            return this;
        }

        /**
         * Sets the target audio encoding bitrate of this Recorder.
         *
         * <p>Additional checks will be performed on the requested {@code bitrate} to make sure the
         * specified bitrate is applicable, and sometimes the passed bitrate will be changed
         * internally to ensure the audio recording can proceed smoothly based on the
         * capabilities of the platform.
         *
         * <p>This API only affects the audio stream and should not be considered the
         * target for the entire recording. The video stream's bitrate is not affected by this API.
         *
         * <p>If this method isn't called, an appropriate bitrate for normal audio
         * recording is selected by default. Only call this method if a custom bitrate is desired.
         *
         * @param bitrate the target audio encoding bitrate in bits per second.
         * @throws IllegalArgumentException if bitrate is 0 or less.
         */
        public @NonNull Builder setTargetAudioEncodingBitRate(@IntRange(from = 1) int bitrate) {
            if (bitrate <= 0) {
                throw new IllegalArgumentException("The requested target bitrate " + bitrate
                        + " is not supported. Target bitrate must be greater than 0.");
            }

            mMediaSpecBuilder.configureAudio(builder -> builder.setBitrate(bitrate));
            return this;
        }

        /**
         * Sets the intended audio channel count for recording, before any audio processing is
         * applied.
         *
         * <p>Common values are 1 for mono and 2 for stereo. If the requested channel count is
         * not supported by the device, CameraX will fall back to a supported channel count. If
         * this method is not called, an appropriate default channel count will be selected.
         *
         * @param channelCount the target audio channel count.
         * @return the builder instance.
         * @throws IllegalArgumentException if {@code channelCount} is less than 1.
         */
        public @NonNull Builder setTargetAudioChannelCount(@IntRange(from = 1) int channelCount) {
            if (channelCount < 1) {
                throw new IllegalArgumentException("Target channel count must be greater than 0, "
                        + "but was " + channelCount);
            }

            mMediaSpecBuilder.configureAudio(builder -> builder.setChannelCount(channelCount));
            return this;
        }

        /**
         * Sets the intended audio sample rate for recording, before any audio processing is
         * applied.
         *
         * <p>Common values are 44100 Hz and 48000 Hz. If the requested sample rate is not
         * supported by the device or the selected audio codec, CameraX will fall back to a
         * supported sample rate, preferring the closest one. If this method is not called, an
         * appropriate default sample rate will be selected.
         *
         * @param sampleRate the target audio sample rate in Hz.
         * @return the builder instance.
         * @throws IllegalArgumentException if {@code sampleRate} is less than 1.
         */
        public @NonNull Builder setTargetAudioSampleRate(@IntRange(from = 1) int sampleRate) {
            if (sampleRate < 1) {
                throw new IllegalArgumentException("Target sample rate must be greater than 0, "
                        + "but was " + sampleRate);
            }

            mMediaSpecBuilder.configureAudio(builder -> builder.setSampleRate(sampleRate));
            return this;
        }

        /**
         * Sets the video aspect ratio of this Recorder.
         *
         * <p>The final video resolution will be based on the input aspect ratio and the
         * {@link QualitySelector} in {@link #setQualitySelector(QualitySelector)}. Both settings will be
         * respected. For example, if the aspect ratio is 4:3 and the preferred quality in
         * {@link QualitySelector} is HD, then a HD quality resolution with 4:3 aspect ratio such as
         * 1280x960 or 960x720 will be used. CameraX will choose an appropriate one depending on
         * the resolutions supported by the camera and the codec capabilities. With this setting,
         * no other aspect ratios (such as 16:9) will be used, nor any other qualities (such as
         * UHD, FHD and SD). If no resolution with the settings can be found, it will fail to
         * bind {@link VideoCapture}. Therefore, a recommended way is to provide a flexible
         * {@link QualitySelector} if there is no specific video quality requirement, such as the setting
         * in {@link Recorder#DEFAULT_QUALITY_SELECTOR}.
         *
         * <p>The default value is {@link AspectRatio#RATIO_DEFAULT}. If no aspect ratio is set, the
         * selected resolution will be based only on the {@link QualitySelector}.
         *
         * @param aspectRatio the aspect ratio. Possible values are {@link AspectRatio#RATIO_4_3}
         *                    and {@link AspectRatio#RATIO_16_9}.
         *
         * @see #setQualitySelector(QualitySelector)
         */
        public @NonNull Builder setAspectRatio(@AspectRatio.Ratio int aspectRatio) {
            mMediaSpecBuilder.configureVideo(builder -> builder.setAspectRatio(aspectRatio));
            return this;
        }

        /**
         * Sets the required free storage space, in bytes, needed for recording.
         *
         * <p>The recording will be finalized automatically with
         * {@link VideoRecordEvent.Finalize#ERROR_INSUFFICIENT_STORAGE} if the available storage
         * space drops below this value. Any data already recorded will still be saved to
         * the output file.
         *
         * <p>Note: This check is not performed when using {@link FileDescriptorOutputOptions} as
         * the output.
         *
         * <p>The default value is 50 MB.
         *
         * @param bytes The required free storage space in bytes. Must be positive.
         * @return The builder instance for chaining calls.
         * @throws IllegalArgumentException If {@code bytes} is not positive.
         */
        @RestrictTo(RestrictTo.Scope.LIBRARY)
        public @NonNull Builder setRequiredFreeStorageBytes(@IntRange(from = 1L) long bytes) {
            Preconditions.checkArgument(bytes > 0L);
            mRequiredFreeStorageBytes = bytes;
            return this;
        }

        /**
         * Sets the audio source for recordings with audio enabled.
         *
         * <p>This will only set the source of audio for recordings, but audio must still be
         * enabled on a per-recording basis with {@link PendingRecording#withAudioEnabled()}
         * before starting the recording.
         *
         * @param source The audio source to use. One of {@link AudioSpec#SOURCE_UNSPECIFIED} or
         *               {@link AudioSpec#SOURCE_CAMCORDER}. Default is
         *               {@link AudioSpec#SOURCE_UNSPECIFIED}.
         */
        @RestrictTo(RestrictTo.Scope.LIBRARY)
        public @NonNull Builder setAudioSource(@AudioSpec.Source int source) {
            mMediaSpecBuilder.configureAudio(builder -> builder.setSource(source));
            return this;
        }

        /**
         * Sets whether the audio capture is privacy sensitive. The default is {@code true}.
         *
         * <p>The setting only takes effect on API 30 and above, when the audio source is one of:
         * <ul>
         *     <li>{@link AudioSpec#SOURCE_UNSPECIFIED}</li>
         *     <li>{@link AudioSpec#SOURCE_MIC}</li>
         *     <li>{@link AudioSpec#SOURCE_CAMCORDER}</li>
         *     <li>{@link AudioSpec#SOURCE_VOICE_RECOGNITION}</li>
         *     <li>{@link AudioSpec#SOURCE_VOICE_COMMUNICATION}</li>
         *     <li>{@link AudioSpec#SOURCE_UNPROCESSED}</li>
         *     <li>{@link AudioSpec#SOURCE_VOICE_PERFORMANCE}</li>
         * </ul>
         * Otherwise, the setting is ignored and the platform default applies.
         *
         * @param privacySensitive whether the audio capture is privacy sensitive.
         * @see android.media.AudioRecord.Builder#setPrivacySensitive(boolean)
         */
        @RestrictTo(RestrictTo.Scope.LIBRARY)
        public @NonNull Builder setAudioPrivacySensitive(boolean privacySensitive) {
            mMediaSpecBuilder.configureAudio(
                    builder -> builder.setPrivacySensitive(privacySensitive));
            return this;
        }

        /**
         * Sets the ordered list of {@link AudioProcessor}s to run sequentially on the audio stream.
         *
         * <p>Audio processors intercept, analyze, or transform audio samples in real time before
         * they are encoded and muxed into the video container.
         *
         * <p>Processors run strictly in the order provided: the output of processor {@code i}
         * is supplied as the input to processor {@code i + 1}. The first processor receives raw
         * audio from the audio source. Mutative processors (custom {@link AudioProcessor}
         * implementations) and non-destructive inspection processors (subclasses of
         * {@link PassthroughAudioProcessor}) may be freely combined in the chain.
         *
         * <h3>Contract Requirements</h3>
         * <ul>
         *   <li><b>Terminal Format:</b> The final processor in the chain (or the only
         *       processor if only one is provided) must output audio in
         *       {@link android.media.AudioFormat#ENCODING_PCM_16BIT}. If the terminal
         *       processor outputs any other encoding, fails configuration, or throws an
         *       unhandled exception during streaming, audio recording will fail with
         *       {@link AudioStats#AUDIO_STATE_SOURCE_ERROR} and recording will proceed
         *       without audio. The underlying exception can be inspected via
         *       {@link AudioStats#getErrorCause()}.</li>
         *   <li><b>Threading:</b> {@link AudioProcessor#configure} is called on a
         *       background setup thread during recording initialization. Streaming methods
         *       run synchronously on an internal audio worker thread. Implementations must
         *       be non-blocking.</li>
         *   <li><b>Timing:</b> Processors may delay output by buffering input, but must not add
         *       or drop audio frames. See {@link AudioProcessor} for details.</li>
         *   <li><b>Reuse:</b> The same processor instances are reused for every recording made
         *       with the built {@link Recorder}, and are flushed or reset between them. Do not
         *       share processor instances between {@link Recorder}s.</li>
         *   <li><b>Audio Settings:</b> The first processor receives audio at the channel count
         *       and sample rate resolved from {@link #setTargetAudioChannelCount(int)} and
         *       {@link #setTargetAudioSampleRate(int)}. Processors may change them, in which case
         *       the audio output by the final processor is what gets encoded. Avoid changing the
         *       sample rate unless needed, and prefer common rates such as 44100 Hz or 48000 Hz.
         *       If the processed audio cannot be encoded, audio recording will fail with
         *       {@link AudioStats#AUDIO_STATE_ENCODER_ERROR} and recording will proceed without
         *       audio.</li>
         * </ul>
         *
         * <p>See {@link AudioProcessor} for the complete contract.
         *
         * @param audioProcessors ordered list of non-null audio processors
         * @return this builder
         * @throws NullPointerException if {@code audioProcessors} or any element within it is null
         * @see AudioProcessor
         * @see PassthroughAudioProcessor
         * @see Recorder#getAudioProcessors()
         */
        @ExperimentalAudioApi
        public @NonNull Builder setAudioProcessors(
                @NonNull List<@NonNull AudioProcessor> audioProcessors) {
            Preconditions.checkNotNull(audioProcessors, "The audioProcessors cannot be null.");
            for (AudioProcessor processor : audioProcessors) {
                Preconditions.checkNotNull(processor,
                        "The audioProcessors cannot contain null elements.");
            }
            mAudioProcessors = Collections.unmodifiableList(new ArrayList<>(audioProcessors));
            return this;
        }

        @RestrictTo(RestrictTo.Scope.LIBRARY)
        @NonNull Builder setVideoEncoderFactory(
                @NonNull VideoEncoderFactory videoEncoderFactory) {
            mVideoEncoderFactory = videoEncoderFactory;
            return this;
        }

        @RestrictTo(RestrictTo.Scope.LIBRARY)
        @NonNull Builder setAudioEncoderFactory(
                @NonNull AudioEncoderFactory audioEncoderFactory) {
            mAudioEncoderFactory = audioEncoderFactory;
            return this;
        }

        @NonNull Builder setOutputStorageFactory(
                OutputStorage.@NonNull Factory outputStorageFactory) {
            mOutputStorageFactory = outputStorageFactory;
            return this;
        }

        @RestrictTo(RestrictTo.Scope.LIBRARY)
        @NonNull Builder setAudioStreamFactory(@NonNull AudioStreamFactory audioStreamFactory) {
            mAudioStreamFactory = audioStreamFactory;
            return this;
        }

        /**
         * Builds the {@link Recorder} instance.
         *
         * <p>The {code build()} method can be called multiple times, generating a new
         * {@link Recorder} instance each time. The returned instance is configured with the
         * options set on this builder.
         */
        @OptIn(markerClass = ExperimentalAudioApi.class)
        public @NonNull Recorder build() {
            return new Recorder(mExecutor, mMediaSpecBuilder.build(), mVideoCapabilitiesSource,
                    mVideoEncoderFactory, mAudioEncoderFactory, mMuxerFactory,
                    mOutputStorageFactory, mAudioStreamFactory, mRequiredFreeStorageBytes,
                    mAudioProcessors);
        }
    }
}
