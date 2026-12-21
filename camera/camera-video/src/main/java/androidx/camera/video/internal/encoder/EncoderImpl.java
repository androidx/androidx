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

package androidx.camera.video.internal.encoder;

import static androidx.camera.core.impl.utils.executor.CameraXExecutors.mainThreadExecutor;
import static androidx.camera.video.internal.DebugUtils.getCsdHex;
import static androidx.camera.video.internal.encoder.EncoderImpl.InternalState.CONFIGURED;
import static androidx.camera.video.internal.encoder.EncoderImpl.InternalState.ERROR;
import static androidx.camera.video.internal.encoder.EncoderImpl.InternalState.PAUSED;
import static androidx.camera.video.internal.encoder.EncoderImpl.InternalState.PENDING_RELEASE;
import static androidx.camera.video.internal.encoder.EncoderImpl.InternalState.PENDING_START;
import static androidx.camera.video.internal.encoder.EncoderImpl.InternalState.PENDING_START_PAUSED;
import static androidx.camera.video.internal.encoder.EncoderImpl.InternalState.RELEASED;
import static androidx.camera.video.internal.encoder.EncoderImpl.InternalState.STARTED;
import static androidx.camera.video.internal.encoder.EncoderImpl.InternalState.STOPPING;
import static androidx.camera.video.internal.utils.CodecUtil.createCodec;
import static androidx.camera.video.internal.utils.CodecUtil.isCodec2;
import static androidx.core.util.Preconditions.checkState;

import static java.util.Objects.requireNonNull;

import android.media.MediaCodec;
import android.media.MediaCodec.BufferInfo;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.util.Range;
import android.util.Rational;
import android.view.Surface;

import androidx.annotation.GuardedBy;
import androidx.annotation.VisibleForTesting;
import androidx.arch.core.util.Function;
import androidx.camera.core.Logger;
import androidx.camera.core.impl.Timebase;
import androidx.camera.core.impl.annotation.ExecutedBy;
import androidx.camera.core.impl.utils.executor.CameraXExecutors;
import androidx.camera.core.impl.utils.futures.FutureCallback;
import androidx.camera.core.impl.utils.futures.Futures;
import androidx.camera.video.internal.DebugUtils;
import androidx.camera.video.internal.compat.quirk.AudioEncoderIgnoresInputTimestampQuirk;
import androidx.camera.video.internal.compat.quirk.AudioEncoderPrimingDelayQuirk;
import androidx.camera.video.internal.compat.quirk.CameraUseInconsistentTimebaseQuirk;
import androidx.camera.video.internal.compat.quirk.CodecStuckOnFlushQuirk;
import androidx.camera.video.internal.compat.quirk.DeviceQuirks;
import androidx.camera.video.internal.compat.quirk.GLProcessingStuckOnCodecFlushQuirk;
import androidx.camera.video.internal.compat.quirk.PrematureEndOfStreamVideoQuirk;
import androidx.camera.video.internal.compat.quirk.PreviewFreezeAfterHighSpeedRecordingQuirk;
import androidx.camera.video.internal.compat.quirk.SignalEosOutputBufferNotComeQuirk;
import androidx.camera.video.internal.compat.quirk.StopCodecAfterSurfaceRemovalCrashMediaServerQuirk;
import androidx.camera.video.internal.compat.quirk.VideoEncoderLeaksThreadOnReleaseWithoutStartQuirk;
import androidx.camera.video.internal.compat.quirk.VideoEncoderSuspendDoesNotIncludeSuspendTimeQuirk;
import androidx.camera.video.internal.workaround.AudioEncoderDelayCompensator;
import androidx.camera.video.internal.workaround.VideoTimebaseConverter;
import androidx.concurrent.futures.CallbackToFutureAdapter;
import androidx.concurrent.futures.CallbackToFutureAdapter.Completer;
import androidx.core.util.Preconditions;

import com.google.common.util.concurrent.ListenableFuture;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * The encoder implementation.
 *
 * <p>An encoder could be either a video encoder or an audio encoder.
 */
public class EncoderImpl implements Encoder {

    enum InternalState {
        /**
         * The initial state.
         */
        CONFIGURED,

        /**
         * The state is when encoder is in {@link InternalState#CONFIGURED} state and {@link #start}
         * is called.
         */
        STARTED,

        /**
         * The state is when encoder is in {@link InternalState#STARTED} state and {@link #pause}
         * is called.
         */
        PAUSED,

        /**
         * The state is when encoder is in {@link InternalState#STARTED} state and {@link #stop} is
         * called.
         */
        STOPPING,

        /**
         * The state is when the encoder is in {@link InternalState#STOPPING} state and a
         * {@link #start} is called. It is an extension of {@link InternalState#STOPPING}.
         */
        PENDING_START,

        /**
         * The state is when the encoder is in {@link InternalState#STOPPING} state, then
         * {@link #start} and {@link #pause} is called. It is an extension of
         * {@link InternalState#STOPPING}.
         */
        PENDING_START_PAUSED,

        /**
         * The state is when the encoder is in {@link InternalState#STOPPING} state and a
         * {@link #release} is called. It is an extension of {@link InternalState#STOPPING}.
         */
        PENDING_RELEASE,

        /**
         * Then state is when the encoder encounter error. Error state is a transitional state
         * where encoder user is supposed to wait for {@link EncoderCallback#onEncodeStop} or
         * {@link EncoderCallback#onEncodeError}. Any method call during this state should be
         * ignored except {@link #release}.
         */
        ERROR,

        /** The state is when the encoder is released. */
        RELEASED,
    }

    private static final boolean DEBUG = false;
    private static final long NO_LIMIT_LONG = Long.MAX_VALUE;
    private static final Range<Long> NO_RANGE = Range.create(NO_LIMIT_LONG, NO_LIMIT_LONG);
    private static final long STOP_TIMEOUT_MS = 1000L;
    private static final long SIGNAL_EOS_TIMEOUT_MS = 1000L;

    @SuppressWarnings("WeakerAccess") // synthetic accessor
    final String mTag;
    @SuppressWarnings("WeakerAccess") // synthetic accessor
    final Object mLock = new Object();
    @SuppressWarnings("WeakerAccess") // synthetic accessor
    final boolean mIsVideoEncoder;
    @VisibleForTesting
    final MediaFormat mMediaFormat;
    @SuppressWarnings("WeakerAccess") // synthetic accessor
    final MediaCodec mMediaCodec;
    @SuppressWarnings("WeakerAccess") // synthetic accessor
    final EncoderInput mEncoderInput;
    private final EncoderInfo mEncoderInfo;
    @SuppressWarnings("WeakerAccess") // synthetic accessor
    final Executor mEncoderExecutor;
    private final AtomicBoolean mHasLoggedEncoderExecutorRejection = new AtomicBoolean(false);
    private final ListenableFuture<Void> mReleasedFuture;
    private final Completer<Void> mReleasedCompleter;
    @SuppressWarnings("WeakerAccess") // synthetic accessor
    final Queue<Integer> mFreeInputBufferIndexQueue = new ArrayDeque<>();
    private final Queue<Completer<InputBuffer>> mAcquisitionQueue = new ArrayDeque<>();
    private final Set<InputBuffer> mInputBufferSet = new HashSet<>();
    @SuppressWarnings("WeakerAccess") // synthetic accessor
    final Set<EncodedDataImpl> mEncodedDataSet = new HashSet<>();
    /*
     * mActivePauseResumeTimeRanges is a queue used to track all active pause/resume time ranges.
     * An active pause/resume range means the latest output buffer still has not exceeded this
     * range, so this range is still needed to check for later output buffers. The first element
     * in the queue is the oldest range and the last element is the newest.
     */
    @SuppressWarnings("WeakerAccess") // synthetic accessor
    final Deque<Range<Long>> mActivePauseResumeTimeRanges = new ArrayDeque<>();
    final Timebase mInputTimebase;
    final TimeProvider mTimeProvider;
    /*
     * When the rational value is not 1, it means the capture frame rate is different from the
     * encoding frame rate, and the frame timestamp needs to be adjusted to achieve the speed
     * change effect.
     */
    @NonNull
    private final Rational mCaptureToEncodeFrameRateRatio;
    /** The name of the codec, see {@link MediaCodecInfo#getName()}. */
    private final String mCodecName;
    /** The config of an audio encoder, or {@code null} for a video encoder. */
    private final @Nullable AudioEncoderConfig mAudioEncoderConfig;
    private final boolean mStopCodecInsteadOfFlush;
    private final boolean mResumeInputSurfaceOnStart;

    @SuppressWarnings("WeakerAccess") // synthetic accessor
    @GuardedBy("mLock")
    EncoderCallback mEncoderCallback = EncoderCallback.EMPTY;
    @SuppressWarnings("WeakerAccess") // synthetic accessor
    @GuardedBy("mLock")
    Executor mEncoderCallbackExecutor = CameraXExecutors.directExecutor();
    @SuppressWarnings("WeakerAccess") // synthetic accessor
    InternalState mState;
    @SuppressWarnings("WeakerAccess") // synthetic accessor
    Range<Long> mStartStopTimeRangeUs = NO_RANGE;
    @SuppressWarnings("WeakerAccess") // synthetic accessor
    boolean mPendingCodecStop = false;
    // The data timestamp that an encoding stops at. If this timestamp is null, it means the
    // encoding hasn't receiving enough data to be stopped.
    @SuppressWarnings("WeakerAccess") // synthetic accessor
    Long mLastDataStopTimestamp = null;
    @SuppressWarnings("WeakerAccess") // synthetic accessor
    Future<?> mStopTimeoutFuture = null;
    private MediaCodecCallback mMediaCodecCallback = null;

    /**
     * Whether the codec was left flushed (or stopped when {@link #mStopCodecInsteadOfFlush} is
     * {@code true}) after end of stream, deferring {@link #reset()} until source stop or next
     * start.
     */
    private boolean mIsFlushedAfterEndOfStream = false;
    private boolean mIsCodecConfigured = false;
    private boolean mSourceStoppedSignalled = false;
    boolean mMediaCodecEosSignalled = false;
    private @Nullable Future<?> mSignalEosTimeoutFuture;
    /** Whether stopMediaCodec() is waiting for the dispatched buffers to be returned. */
    private boolean mIsStoppingMediaCodec = false;
    /** The error to notify once the codec is stopped. See handleStopped(). */
    private @Nullable EncodeException mStopError = null;

    /**
     * Creates the encoder with a {@link EncoderConfig}
     *
     * @param executor      the executor suitable for background task
     * @param encoderConfig the encoder config
     * @throws InvalidConfigException when the encoder cannot be configured.
     */
    public EncoderImpl(@NonNull Executor executor, @NonNull EncoderConfig encoderConfig)
            throws InvalidConfigException {
        Preconditions.checkNotNull(executor);

        mMediaCodec = createCodec(encoderConfig);
        boolean initialized = false;
        boolean isHighSpeedCapture = false;
        EncoderInput encoderInput = null;
        MediaCodecInfo mediaCodecInfo;
        try {
            mediaCodecInfo = mMediaCodec.getCodecInfo();
            mCodecName = mediaCodecInfo.getName();
            mEncoderExecutor = CameraXExecutors.newSequentialExecutor(executor);
            mMediaFormat = encoderConfig.toMediaFormat();
            mInputTimebase = encoderConfig.getInputTimebase();
            mTimeProvider = transformTimeProvider(new SystemTimeProvider(),
                    this::toPresentationTimeUsByCaptureEncodeRatio);
            if (encoderConfig instanceof AudioEncoderConfig) {
                AudioEncoderConfig audioEncoderConfig = (AudioEncoderConfig) encoderConfig;
                mTag = "AudioEncoder";
                mIsVideoEncoder = false;
                encoderInput = new ByteBufferInput();
                mEncoderInput = encoderInput;
                AudioEncoderInfo audioEncoderInfo = new AudioEncoderInfoImpl(mediaCodecInfo,
                        encoderConfig.getMimeType());
                clampBitrateIfNotSupported(audioEncoderInfo, mMediaFormat);
                mEncoderInfo = audioEncoderInfo;
                mCaptureToEncodeFrameRateRatio = new Rational(
                        audioEncoderConfig.getCaptureSampleRate(),
                        audioEncoderConfig.getEncodeSampleRate());
                mAudioEncoderConfig = audioEncoderConfig;
                mResumeInputSurfaceOnStart = false;
            } else if (encoderConfig instanceof VideoEncoderConfig) {
                VideoEncoderConfig videoEncoderConfig = (VideoEncoderConfig) encoderConfig;
                mTag = "VideoEncoder";
                mIsVideoEncoder = true;
                encoderInput = new SurfaceInput();
                mEncoderInput = encoderInput;
                VideoEncoderInfo videoEncoderInfo = new VideoEncoderInfoImpl(mediaCodecInfo,
                        encoderConfig.getMimeType());
                clampBitrateIfNotSupported(videoEncoderInfo, mMediaFormat);
                mEncoderInfo = videoEncoderInfo;
                mCaptureToEncodeFrameRateRatio = new Rational(
                        videoEncoderConfig.getCaptureFrameRate(),
                        videoEncoderConfig.getEncodeFrameRate());
                mAudioEncoderConfig = null;
                isHighSpeedCapture = videoEncoderConfig.isHighSpeedCapture();
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    // Connect the persistent input surface suspended so frames rendered while the
                    // encoder is configured are dropped instead of held and submitted during
                    // MediaCodec.start() (b/579234725).
                    mMediaFormat.setInteger(MediaFormat.KEY_CREATE_INPUT_SURFACE_SUSPENDED, 1);
                    mResumeInputSurfaceOnStart = true;
                } else {
                    mResumeInputSurfaceOnStart = false;
                }
            } else {
                throw new InvalidConfigException("Unknown encoder config type");
            }

            Logger.d(mTag, "mInputTimebase = " + mInputTimebase);
            Logger.d(mTag, "mMediaFormat = " + mMediaFormat);
            Logger.d(mTag, "mCaptureToEncodeFrameRateRatio = " + mCaptureToEncodeFrameRateRatio);

            // Set state before reset() registers MediaCodecCallback so async callbacks never see
            // null.
            setState(CONFIGURED);
            reset();
            initialized = true;
        } catch (IllegalStateException e) {
            throw new InvalidConfigException(e);
        } finally {
            if (!initialized) {
                try {
                    mMediaCodec.release();
                } catch (RuntimeException e) {
                    Logger.w("EncoderImpl", "Failed to release MediaCodec on init failure", e);
                }
                if (encoderInput instanceof SurfaceInput) {
                    ((SurfaceInput) encoderInput).releaseSurface();
                }
            }
        }

        AtomicReference<Completer<Void>> releaseFutureRef = new AtomicReference<>();
        mReleasedFuture = Futures.nonCancellationPropagating(
                CallbackToFutureAdapter.getFuture(completer -> {
                    releaseFutureRef.set(completer);
                    return "mReleasedFuture";
                }));
        mReleasedCompleter = Preconditions.checkNotNull(releaseFutureRef.get());

        mStopCodecInsteadOfFlush =
                shouldStopCodecInsteadOfFlush(mediaCodecInfo, isHighSpeedCapture);
    }

    /**
     * Clamps the bitrate in MediaFormat if the bitrate is not supported by the
     * supplied EncoderInfo.
     *
     * @param encoderInfo EncoderInfo object
     * @param mediaFormat MediaFormat object
     */
    private void clampBitrateIfNotSupported(@NonNull EncoderInfo encoderInfo,
            @NonNull MediaFormat mediaFormat) {
        if (mediaFormat.containsKey(MediaFormat.KEY_BIT_RATE)) {
            int origBitrate = mediaFormat.getInteger(MediaFormat.KEY_BIT_RATE);
            Range<Integer> supportedBitrateRange;
            if (mIsVideoEncoder) {
                supportedBitrateRange = ((VideoEncoderInfo) encoderInfo).getSupportedBitrateRange();
            } else {
                supportedBitrateRange = ((AudioEncoderInfo) encoderInfo).getBitrateRange();
            }
            int newBitrate = supportedBitrateRange.clamp(origBitrate);
            if (origBitrate != newBitrate) {
                mediaFormat.setInteger(MediaFormat.KEY_BIT_RATE, newBitrate);
                Logger.d(mTag, "updated bitrate from " + origBitrate + " to " + newBitrate);
            }
        }
    }

    @ExecutedBy("mEncoderExecutor")
    private void reset() {
        mStartStopTimeRangeUs = NO_RANGE;
        mActivePauseResumeTimeRanges.clear();
        stopDispatchingBuffers();

        mIsFlushedAfterEndOfStream = false;
        mSourceStoppedSignalled = false;
        mMediaCodecEosSignalled = false;

        mIsCodecConfigured = false;
        Logger.d(mTag, "mMediaCodec.reset()");
        mMediaCodec.reset();
        mMediaCodecCallback = new MediaCodecCallback();
        Logger.d(mTag, "mMediaCodec.setCallback()");
        mMediaCodec.setCallback(mMediaCodecCallback);

        Logger.d(mTag, "mMediaCodec.configure()");
        mMediaCodec.configure(mMediaFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);

        if (mEncoderInput instanceof SurfaceInput) {
            ((SurfaceInput) mEncoderInput).resetSurface();
        }
        mIsCodecConfigured = true;
    }

    /** Gets the {@link EncoderInput} of the encoder */
    @Override
    public @NonNull EncoderInput getInput() {
        return mEncoderInput;
    }

    @Override
    public @NonNull EncoderInfo getEncoderInfo() {
        return mEncoderInfo;
    }

    @Override
    public int getConfiguredBitrate() {
        int configuredBitrate = 0;
        if (mMediaFormat.containsKey(MediaFormat.KEY_BIT_RATE)) {
            configuredBitrate = mMediaFormat.getInteger(MediaFormat.KEY_BIT_RATE);
        }
        return configuredBitrate;
    }

    @SuppressWarnings("StatementWithEmptyBody") // to better organize the logic and comments
    @Override
    public void start(long expectedStartTimeUs) {
        final long startTriggerTimeUs =
                expectedStartTimeUs != NO_TIMESTAMP
                        ? expectedStartTimeUs
                        : generatePresentationTimeUs();
        mEncoderExecutor.execute(() -> {
            switch (mState) {
                case CONFIGURED:
                    mLastDataStopTimestamp = null;

                    Logger.d(mTag, "Start on " + DebugUtils.readableUs(startTriggerTimeUs));
                    try {
                        if (mIsFlushedAfterEndOfStream || !mIsCodecConfigured) {
                            // Reset before starting if the codec was left flushed after
                            // end-of-stream or if a previous reset/configure attempt failed.
                            reset();
                        }
                        mStartStopTimeRangeUs = Range.create(startTriggerTimeUs, NO_LIMIT_LONG);
                        Logger.d(mTag, "mMediaCodec.start()");
                        mMediaCodec.start();
                        if (mResumeInputSurfaceOnStart) {
                            setMediaCodecPaused(false);
                        }
                    } catch (IllegalStateException e) {
                        handleEncodeError(e);
                        return;
                    }
                    if (mEncoderInput instanceof ByteBufferInput) {
                        ((ByteBufferInput) mEncoderInput).setActive(true);
                    }
                    setState(STARTED);
                    break;
                case PAUSED:
                    if (mIsStoppingMediaCodec) {
                        // The codec reached end of stream on its own and is stopping; the session
                        // is ending and onEncodeStop() will follow, so ignore the resume.
                        break;
                    }
                    // Resume

                    // The Encoder has been resumed, so reset the stop timestamp flags.
                    mLastDataStopTimestamp = null;

                    final Range<Long> pauseRange = mActivePauseResumeTimeRanges.removeLast();
                    checkState(
                            pauseRange != null && pauseRange.getUpper() == NO_LIMIT_LONG,
                            "There should be a \"pause\" before \"resume\"");
                    final long pauseTimeUs = pauseRange.getLower();
                    mActivePauseResumeTimeRanges.addLast(
                            Range.create(pauseTimeUs, startTriggerTimeUs));
                    // Do not update total paused duration here since current output buffer may
                    // still before the pause range.

                    Logger.d(mTag, "Resume on " + DebugUtils.readableUs(startTriggerTimeUs)
                            + "\nPaused duration = " + DebugUtils.readableUs(
                            (startTriggerTimeUs - pauseTimeUs))
                    );

                    boolean resumeByteBufferInput = false;
                    try {
                        if (!mIsVideoEncoder && DeviceQuirks.get(
                                AudioEncoderIgnoresInputTimestampQuirk.class) != null) {
                            // Do nothing. Since we keep handling audio data in the codec after
                            // paused, we don't have to resume the codec and the input source.
                        } else if (mIsVideoEncoder && DeviceQuirks.get(
                                VideoEncoderSuspendDoesNotIncludeSuspendTimeQuirk.class) != null) {
                            // Do nothing. Since we don't pause the codec when paused, we don't have
                            // to resume the codec.
                        } else {
                            setMediaCodecPaused(false);
                            resumeByteBufferInput = mEncoderInput instanceof ByteBufferInput;
                        }
                        // If this is a video encoder, then request a key frame in order to complete
                        // the resume process as soon as possible in MediaCodec.Callback
                        // .onOutputBufferAvailable().
                        if (mIsVideoEncoder) {
                            requestKeyFrameToMediaCodec();
                        }
                    } catch (IllegalStateException e) {
                        handleEncodeError(e);
                        return;
                    }
                    if (resumeByteBufferInput) {
                        ((ByteBufferInput) mEncoderInput).setActive(true);
                    }
                    setState(STARTED);
                    break;
                case STARTED:
                case ERROR:
                case PENDING_START:
                    // Do nothing
                    break;
                case STOPPING:
                case PENDING_START_PAUSED:
                    setState(PENDING_START);
                    break;
                case PENDING_RELEASE:
                case RELEASED:
                    throw new IllegalStateException("Encoder is released");
                default:
                    throw new IllegalStateException("Unknown state: " + mState);
            }
        });
    }

    @Override
    public void stop(long expectedStopTimeUs) {
        final long stopTriggerTimeUs = generatePresentationTimeUs();
        mEncoderExecutor.execute(() -> {
            switch (mState) {
                case CONFIGURED:
                case STOPPING:
                case ERROR:
                    // Do nothing
                    break;
                case STARTED:
                case PAUSED:
                    InternalState currentState = mState;
                    setState(STOPPING);
                    final long startTimeUs = mStartStopTimeRangeUs.getLower();
                    if (startTimeUs == NO_LIMIT_LONG) {
                        throw new AssertionError("There should be a \"start\" before \"stop\"");
                    }
                    long stopTimeUs;
                    if (expectedStopTimeUs == NO_TIMESTAMP) {
                        stopTimeUs = stopTriggerTimeUs;
                    } else if (expectedStopTimeUs < startTimeUs) {
                        // If the recording is stopped immediately after started, it's possible
                        // that the expected stop time is less than the start time because the
                        // encoder is run on different executor. Ignore the expected stop time in
                        // this case so that the recording can be stopped correctly.
                        Logger.w(mTag, "The expected stop time is less than the start time. Use "
                                + "current time as stop time.");
                        stopTimeUs = stopTriggerTimeUs;
                    } else {
                        stopTimeUs = expectedStopTimeUs;
                    }
                    if (stopTimeUs < startTimeUs) {
                        throw new AssertionError("The start time should be before the stop time.");
                    }
                    // Store the stop time. The codec will be stopped after receiving the data
                    // that has a timestamp equal or greater than the stop time.
                    mStartStopTimeRangeUs = Range.create(startTimeUs, stopTimeUs);
                    Logger.d(mTag, "Stop on " + DebugUtils.readableUs(stopTimeUs));
                    // If the codec is already stopping (e.g. unexpected EOS), wait for it to
                    // finish without arming a new stop timeout or signalling EOS again.
                    if (mIsStoppingMediaCodec) {
                        break;
                    }
                    // If the Encoder is paused and has received enough data, directly signal
                    // the codec to stop.
                    if (currentState == PAUSED && mLastDataStopTimestamp != null) {
                        signalCodecStop();
                    } else {
                        mPendingCodecStop = true;
                        // If somehow the data doesn't reach the expected timestamp before it
                        // times out, stop the codec so that the Encoder can at least be stopped.
                        // Set mDataStopTimeStamp to be null in order to catch this issue in test.
                        mStopTimeoutFuture =
                                mainThreadExecutor().schedule(
                                        () -> tryExecuteOnEncoderExecutor("stopTimeout", () -> {
                                            if (mPendingCodecStop) {
                                                Logger.w(mTag,
                                                        "The data didn't reach the expected "
                                                                + "timestamp before timeout, stop"
                                                                + " the codec.");
                                                mLastDataStopTimestamp = null;
                                                signalCodecStop();
                                                mPendingCodecStop = false;
                                            }
                                        }), STOP_TIMEOUT_MS, TimeUnit.MILLISECONDS);
                    }
                    break;
                case PENDING_START:
                case PENDING_START_PAUSED:
                    // The codec is still being stopped, so cancel the pending start but stay in
                    // STOPPING until the stop is done. Otherwise, the encoder would appear
                    // CONFIGURED while the codec is still executing, e.g. release() or start()
                    // would then act on the codec before the stop is done.
                    setState(STOPPING);
                    break;
                case PENDING_RELEASE:
                case RELEASED:
                    throw new IllegalStateException("Encoder is released");
                default:
                    throw new IllegalStateException("Unknown state: " + mState);
            }
        });
    }

    @SuppressWarnings("WeakerAccess") // synthetic accessor
    @ExecutedBy("mEncoderExecutor")
    void signalCodecStop() {
        Logger.d(mTag, "signalCodecStop");
        if (mEncoderInput instanceof ByteBufferInput) {
            ((ByteBufferInput) mEncoderInput).setActive(false);
            // Wait for all issued input buffer done to avoid input loss.
            List<ListenableFuture<Void>> futures = new ArrayList<>();
            for (InputBuffer inputBuffer : mInputBufferSet) {
                futures.add(inputBuffer.getTerminationFuture());
            }
            Futures.successfulAsList(futures).addListener(this::signalEndOfInputStream,
                    mEncoderExecutor);
        } else if (mEncoderInput instanceof SurfaceInput) {
            try {
                addSignalEosTimeoutIfNeeded();
                Logger.d(mTag, "mMediaCodec.signalEndOfInputStream()");
                mMediaCodec.signalEndOfInputStream();
                mMediaCodecEosSignalled = true;
            } catch (IllegalStateException e) {
                handleEncodeError(e);
            }
        }
    }

    @Override
    public void pause(long expectedPauseTimeUs) {
        final long pauseTriggerTimeUs =
                expectedPauseTimeUs != NO_TIMESTAMP
                        ? expectedPauseTimeUs
                        : generatePresentationTimeUs();
        mEncoderExecutor.execute(() -> {
            switch (mState) {
                case CONFIGURED:
                case PAUSED:
                case ERROR:
                case STOPPING:
                case PENDING_START_PAUSED:
                    // Do nothing
                    break;
                case PENDING_START:
                    setState(PENDING_START_PAUSED);
                    break;
                case STARTED:
                    if (mIsStoppingMediaCodec) {
                        // The codec is already stopping after an unexpected end of stream.
                        break;
                    }
                    // Create and insert a pause/resume range.
                    Logger.d(mTag, "Pause on " + DebugUtils.readableUs(pauseTriggerTimeUs));
                    mActivePauseResumeTimeRanges.addLast(
                            Range.create(pauseTriggerTimeUs, NO_LIMIT_LONG));
                    setState(PAUSED);
                    break;
                case PENDING_RELEASE:
                case RELEASED:
                    throw new IllegalStateException("Encoder is released");
                default:
                    throw new IllegalStateException("Unknown state: " + mState);
            }
        });
    }

    /**
     * Releases the encoder.
     *
     * <p>Once the encoder is released, it cannot be used anymore. Any other method call after
     * the encoder is released will get {@link IllegalStateException}. If it is in encoding, make
     * sure call {@link #stop} before {@code release} to normally end the stream. Releasing the
     * encoder while encoding aborts the encoding without notifying
     * {@link EncoderCallback#onEncodeStop()} or {@link EncoderCallback#onEncodeError}.
     */
    @Override
    public void release() {
        mEncoderExecutor.execute(() -> {
            if (!isStopRequested()) {
                // Releasing the encoder without a requested stop aborts the encoding, e.g. the
                // encoder of a persistent recording, so don't notify the stop or an error
                // anymore. See Encoder#release().
                setEncoderCallback(EncoderCallback.EMPTY, CameraXExecutors.directExecutor());
            }
            switch (mState) {
                case CONFIGURED:
                    releaseInternal();
                    break;
                case ERROR:
                    if (mIsStoppingMediaCodec) {
                        // The codec is already being stopped after the error. Release the codec
                        // once the dispatched buffers are returned. See handleStopped().
                        setState(PENDING_RELEASE);
                    } else {
                        // No stop is in progress. No buffers are dispatched in ERROR, so release
                        // it directly.
                        releaseInternal();
                    }
                    break;
                case STARTED:
                case PAUSED:
                    // The encoder is released without being stopped, e.g. the encoder of a
                    // persistent recording. Stop dispatching new buffers via stopMediaCodec(), then
                    // release the codec once the dispatched buffers are returned. See
                    // handleStopped().
                    setState(PENDING_RELEASE);
                    stopMediaCodec();
                    break;
                case STOPPING:
                case PENDING_START:
                case PENDING_START_PAUSED:
                    setState(PENDING_RELEASE);
                    break;
                case PENDING_RELEASE:
                case RELEASED:
                    // Do nothing
                    break;
                default:
                    throw new IllegalStateException("Unknown state: " + mState);
            }
        });
    }

    /**
     * Stops dispatching new {@link InputBuffer}s and {@link EncodedData}, and gives up the end of
     * stream, so that {@link #stopMediaCodec()} waits for all the buffers dispatched before the
     * codec is released.
     */
    @ExecutedBy("mEncoderExecutor")
    private void stopDispatchingBuffers() {
        if (mEncoderInput instanceof ByteBufferInput) {
            ((ByteBufferInput) mEncoderInput).setActive(false);
        }
        if (mMediaCodecCallback != null) {
            mMediaCodecCallback.stop();
        }
        // Don't provide the input buffers that are already available or being acquired, e.g. to
        // signal the end of stream.
        mFreeInputBufferIndexQueue.clear();
        for (Completer<InputBuffer> completer : mAcquisitionQueue) {
            completer.setCancelled();
        }
        mAcquisitionQueue.clear();
        // The codec won't wait for the end of stream anymore.
        cancelStopTimeouts();
    }

    /** Cancels the pending codec stop and the end of stream timeout. */
    @ExecutedBy("mEncoderExecutor")
    private void cancelStopTimeouts() {
        mPendingCodecStop = false;
        if (mStopTimeoutFuture != null) {
            mStopTimeoutFuture.cancel(false);
            mStopTimeoutFuture = null;
        }
        if (mSignalEosTimeoutFuture != null) {
            mSignalEosTimeoutFuture.cancel(false);
            mSignalEosTimeoutFuture = null;
        }
    }

    /** Returns whether a stop is requested, i.e. {@link #stop} is called since the last start. */
    @ExecutedBy("mEncoderExecutor")
    private boolean isStopRequested() {
        return mStartStopTimeRangeUs.getUpper() != NO_LIMIT_LONG;
    }

    /** {@inheritDoc} */
    @Override
    public @NonNull ListenableFuture<Void> getReleasedFuture() {
        return mReleasedFuture;
    }

    /**
     * Sends a hint to the encoder that the source has stopped producing data.
     *
     * <p>This will allow the encoder to reset when it is stopped and no more input data is
     * incoming. This can optimize the time needed to start the next session with
     * {@link #start()} and can regenerate a {@link Surface} on devices that don't support
     * persistent input surfaces.
     */
    public void signalSourceStopped() {
        Logger.d(mTag, "signalSourceStopped");
        mEncoderExecutor.execute(() -> {
            mSourceStoppedSignalled = true;
            if (mIsFlushedAfterEndOfStream) {
                // stop() was already called in stopOrFlushMediaCodec() if enabled.
                if (!mStopCodecInsteadOfFlush) {
                    Logger.d(mTag, "mMediaCodec.stop()");
                    try {
                        mMediaCodec.stop();
                    } catch (IllegalStateException e) {
                        Logger.w(mTag, "Failed to stop MediaCodec on source stop", e);
                    }
                }
                try {
                    reset();
                } catch (IllegalStateException e) {
                    Logger.w(mTag, "Failed to reset MediaCodec on source stop", e);
                }
            }
        });
    }

    @ExecutedBy("mEncoderExecutor")
    private void releaseInternal() {
        Logger.d(mTag, "releaseInternal");
        // The encoder may be released while it is stopping, so stop dispatching buffers,
        // deactivate ByteBufferInput, and cancel stop timeouts before releasing the codec.
        stopDispatchingBuffers();
        // Must be evaluated before the flush handling below, which resets
        // mIsFlushedAfterEndOfStream.
        boolean startCodecBeforeRelease = shouldStartCodecBeforeRelease();
        if (mIsFlushedAfterEndOfStream) {
            // stop() was already called in stopOrFlushMediaCodec() if enabled.
            if (!mStopCodecInsteadOfFlush) {
                Logger.d(mTag, "mMediaCodec.stop()");
                try {
                    mMediaCodec.stop();
                } catch (IllegalStateException e) {
                    Logger.w(mTag, "Failed to stop MediaCodec before release", e);
                }
            }
            mIsFlushedAfterEndOfStream = false;
        }

        if (startCodecBeforeRelease) {
            // See VideoEncoderLeaksThreadOnReleaseWithoutStartQuirk. Releasing a surface-input
            // codec that was never started leaks a native thread, so start it before release.
            Logger.d(mTag, "mMediaCodec.start() before release to avoid thread leak");
            try {
                mMediaCodec.start();
            } catch (RuntimeException e) {
                Logger.w(mTag, "Failed to start MediaCodec before release", e);
            }
        }

        Logger.d(mTag, "mMediaCodec.release()");
        try {
            mMediaCodec.release();
        } catch (RuntimeException e) {
            Logger.w(mTag, "Failed to release MediaCodec", e);
        }

        if (mEncoderInput instanceof SurfaceInput) {
            ((SurfaceInput) mEncoderInput).releaseSurface();
        }

        setState(RELEASED);

        mReleasedCompleter.set(null);
    }

    /**
     * Returns whether the codec should be started right before it is released.
     *
     * <p>This is only needed when the codec has a surface input and has been configured but not
     * started since the last configuration. A codec that was flushed after end of stream has
     * been started, so it is excluded.
     */
    @ExecutedBy("mEncoderExecutor")
    private boolean shouldStartCodecBeforeRelease() {
        return mState == CONFIGURED
                && mIsCodecConfigured
                && !mIsFlushedAfterEndOfStream
                && mEncoderInput instanceof SurfaceInput
                && DeviceQuirks.get(VideoEncoderLeaksThreadOnReleaseWithoutStartQuirk.class)
                != null;
    }

    /**
     * Sets callback to encoder.
     *
     * @param encoderCallback the encoder callback
     * @param executor the callback executor
     */
    @Override
    public void setEncoderCallback(
            @NonNull EncoderCallback encoderCallback,
            @NonNull Executor executor) {
        synchronized (mLock) {
            mEncoderCallback = encoderCallback;
            mEncoderCallbackExecutor = executor;
        }
    }

    /** {@inheritDoc} */
    @Override
    public void requestKeyFrame() {
        mEncoderExecutor.execute(() -> {
            switch (mState) {
                case STARTED:
                    if (mIsStoppingMediaCodec) {
                        // The codec is already stopping after an unexpected end of stream.
                        break;
                    }
                    try {
                        requestKeyFrameToMediaCodec();
                    } catch (IllegalStateException e) {
                        handleEncodeError(e);
                    }
                    break;
                case CONFIGURED:
                case PAUSED:
                case ERROR:
                case STOPPING:
                case PENDING_START:
                case PENDING_START_PAUSED:
                    // No-op
                    break;
                case RELEASED:
                case PENDING_RELEASE:
                    throw new IllegalStateException("Encoder is released");
            }
        });
    }

    @ExecutedBy("mEncoderExecutor")
    private void setState(InternalState state) {
        if (mState == state) {
            return;
        }
        Logger.d(mTag, "Transitioning encoder internal state: " + mState + " --> " + state);
        mState = state;
    }

    @SuppressWarnings("WeakerAccess") // synthetic accessor
    @ExecutedBy("mEncoderExecutor")
    void setMediaCodecPaused(boolean paused) {
        Bundle bundle = new Bundle();
        bundle.putInt(MediaCodec.PARAMETER_KEY_SUSPEND, paused ? 1 : 0);
        Logger.d(mTag, "mMediaCodec.setParameters - setMediaCodecPaused: " + paused);
        mMediaCodec.setParameters(bundle);
    }

    @SuppressWarnings("WeakerAccess") // synthetic accessor
    @ExecutedBy("mEncoderExecutor")
    void requestKeyFrameToMediaCodec() {
        Bundle bundle = new Bundle();
        bundle.putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0);
        Logger.d(mTag, "mMediaCodec.setParameters - requestKeyFrameToMediaCodec");
        mMediaCodec.setParameters(bundle);
    }

    @ExecutedBy("mEncoderExecutor")
    private void addSignalEosTimeoutIfNeeded() {
        if (DeviceQuirks.get(SignalEosOutputBufferNotComeQuirk.class) != null) {
            MediaCodecCallback codecCallback = mMediaCodecCallback;
            if (mSignalEosTimeoutFuture != null) {
                mSignalEosTimeoutFuture.cancel(false);
            }
            mSignalEosTimeoutFuture = mainThreadExecutor().schedule(
                    () -> tryExecuteOnEncoderExecutor("signalEosTimeout",
                            codecCallback::reachEndData),
                    SIGNAL_EOS_TIMEOUT_MS, TimeUnit.MILLISECONDS);
        }
    }

    @ExecutedBy("mEncoderExecutor")
    private void signalEndOfInputStream() {
        if (mIsStoppingMediaCodec || (mState != STOPPING && mState != PENDING_START
                && mState != PENDING_START_PAUSED && mState != PENDING_RELEASE)) {
            return;
        }
        Logger.d(mTag, "signalEndOfInputStream");
        Futures.addCallback(acquireInputBuffer(),
                new FutureCallback<>() {
                    @Override
                    public void onSuccess(InputBuffer inputBuffer) {
                        inputBuffer.setPresentationTimeUs(generatePresentationTimeUs());
                        inputBuffer.setEndOfStream(true);
                        inputBuffer.submit();
                    }

                    @Override
                    public void onFailure(@NonNull Throwable t) {
                        if (t instanceof IllegalStateException) {
                            // Cancelled by stopDispatchingBuffers(), or already reported by
                            // matchAcquisitionsAndFreeBufferIndexes().
                            return;
                        }
                        handleEncodeError(EncodeException.ERROR_UNKNOWN,
                                "Unable to acquire InputBuffer.", t);
                    }
                }, mEncoderExecutor);
    }

    /**
     * Posts a task to the encoder executor from a thread that must not throw, such as the
     * MediaCodec callback looper or the main thread.
     *
     * <p>The encoder executor wraps the executor supplied by the app, e.g. via
     * {@code Recorder.Builder#setExecutor(Executor)}, which rejects tasks if the app shuts it
     * down while the encoder is still active. An uncaught exception on those threads (typically
     * the main thread) would crash the app, so the rejection is logged and the task is dropped
     * instead. Dropping is acceptable only because a rejecting executor is treated as terminal:
     * the encoder can no longer make progress either way.
     *
     * @return {@code true} if the task was accepted, {@code false} if it was rejected.
     */
    @SuppressWarnings("WeakerAccess") // synthetic accessor
    boolean tryExecuteOnEncoderExecutor(@NonNull String taskName, @NonNull Runnable task) {
        try {
            mEncoderExecutor.execute(task);
            return true;
        } catch (RejectedExecutionException e) {
            // Log the first rejection with the stack trace to avoid flooding the log at frame
            // rate, then log subsequent drops briefly.
            if (mHasLoggedEncoderExecutorRejection.compareAndSet(false, true)) {
                Logger.w(mTag, "Unable to post " + taskName + " to the encoder executor. The"
                        + " supplied executor may have been shut down while the encoder is still"
                        + " active.", e);
            } else {
                Logger.w(mTag, "Dropped " + taskName + ": encoder executor rejected the task.");
            }
            return false;
        }
    }

    /** Handles an error from {@link MediaCodec}, including {@link MediaCodec.CodecException}. */
    @SuppressWarnings("WeakerAccess") // synthetic accessor
    @ExecutedBy("mEncoderExecutor")
    void handleEncodeError(@NonNull IllegalStateException e) {
        handleEncodeError(EncodeException.ERROR_CODEC, e.getMessage(), e);
    }

    @SuppressWarnings("WeakerAccess") // synthetic accessor
    @ExecutedBy("mEncoderExecutor")
    void handleEncodeError(@EncodeException.ErrorType int error, @Nullable String message,
            @Nullable Throwable throwable) {
        switch (mState) {
            case CONFIGURED:
                // Unable to start MediaCodec. This is a fatal error. Try to reset the encoder if
                // it was already configured.
                notifyError(new EncodeException(error, message, throwable));
                if (mIsCodecConfigured) {
                    try {
                        reset();
                    } catch (IllegalStateException e) {
                        Logger.w(mTag, "Failed to reset MediaCodec after start error", e);
                    }
                }
                break;
            case STARTED:
            case PAUSED:
            case STOPPING:
            case PENDING_START_PAUSED:
            case PENDING_START:
                setState(ERROR);
                mStopError = new EncodeException(error, message, throwable);
                stopMediaCodec();
                break;
            case PENDING_RELEASE:
                // Keep the PENDING_RELEASE state so that the encoder is released rather than
                // reset once the codec is stopped. The release won't wait for the end of stream
                // anymore, so stopMediaCodec() stops dispatching new buffers.
                if (mStopError == null) {
                    mStopError = new EncodeException(error, message, throwable);
                }
                stopMediaCodec();
                break;
            case ERROR:
                //noinspection ConstantConditions
                Logger.w(mTag, "Get more than one error: " + message + "(" + error + ")",
                        throwable);
                break;
            case RELEASED:
                // Do nothing
                break;
        }
    }

    private void notifyError(@NonNull EncodeException encodeException) {
        EncoderCallback callback;
        Executor executor;
        synchronized (mLock) {
            callback = mEncoderCallback;
            executor = mEncoderCallbackExecutor;
        }
        try {
            executor.execute(() -> callback.onEncodeError(encodeException));
        } catch (RejectedExecutionException e) {
            Logger.e(mTag, "Unable to post to the supplied executor.", e);
        }
    }

    /**
     * Stops the codec once the dispatched {@link EncodedData} and {@link InputBuffer}s are
     * returned, and then handles the result according to the state, see {@link #handleStopped()}.
     *
     * <p>Only one stop is in progress at a time. Calling this method while a stop is in progress
     * has no effect, since the encoder doesn't dispatch new buffers once it starts stopping the
     * codec, e.g. after the end of stream, an error, or while a release is pending.
     */
    @SuppressWarnings("WeakerAccess") // synthetic accessor
    @ExecutedBy("mEncoderExecutor")
    void stopMediaCodec() {
        Logger.d(mTag, "stopMediaCodec");
        if (mIsStoppingMediaCodec) {
            Logger.d(mTag, "The codec is already being stopped.");
            return;
        }
        mIsStoppingMediaCodec = true;
        // Don't dispatch new buffers while waiting for the dispatched ones, see the Javadoc.
        stopDispatchingBuffers();
        /*
         * MediaCodec#stop will free all its input/output ByteBuffers. Therefore, before calling
         * MediaCodec#stop, it must ensure all dispatched EncodedData(output ByteBuffers) and
         * InputBuffer(input ByteBuffers) are complete. Otherwise, the ByteBuffer receiver will
         * get buffer overflow when accessing the ByteBuffers.
         */
        List<ListenableFuture<Void>> futures = new ArrayList<>();
        for (EncodedDataImpl dataToClose : mEncodedDataSet) {
            futures.add(dataToClose.getClosedFuture());
        }
        for (InputBuffer inputBuffer : mInputBufferSet) {
            futures.add(inputBuffer.getTerminationFuture());
        }
        boolean hasOutstandingBuffers = !futures.isEmpty();
        if (hasOutstandingBuffers) {
            Logger.d(mTag, "Waiting for resources to return."
                    + " encoded data = " + mEncodedDataSet.size()
                    + ", input buffers = " + mInputBufferSet.size());
        }
        Futures.successfulAsList(futures).addListener(() -> {
            mIsStoppingMediaCodec = false;
            if (hasOutstandingBuffers) {
                Logger.d(mTag, "encoded data and input buffers are returned");
            }
            handleStopped();
        }, mEncoderExecutor);
    }

    /**
     * Handles the codec once the dispatched buffers are returned, according to the state.
     *
     * <ul>
     *   <li>{@link InternalState#ERROR}: notifies the error and resets the codec.
     *   <li>{@link InternalState#STOPPING}, {@link InternalState#PENDING_START} and
     *   {@link InternalState#PENDING_START_PAUSED}: stops the codec, notifies the stop, then
     *   resets the codec and starts it again if a start is pending.
     *   <li>{@link InternalState#STARTED} and {@link InternalState#PAUSED}: the codec reached the
     *   end of stream on its own, so it is handled like {@link InternalState#STOPPING}.
     *   <li>{@link InternalState#PENDING_RELEASE}: notifies the error or the stop, if any, then
     *   releases the codec.
     *   <li>{@link InternalState#RELEASED}: nothing to do.
     * </ul>
     */
    @SuppressWarnings("WeakerAccess") // synthetic accessor
    @ExecutedBy("mEncoderExecutor")
    void handleStopped() {
        EncodeException stopError = mStopError;
        mStopError = null;
        switch (mState) {
            case ERROR:
                // The codec may be broken, so reset it directly without stopping it.
                notifyError(requireNonNull(stopError));
                resetStoppedCodec();
                break;
            case STARTED:
            case PAUSED:
                // The encoder only signals the end of stream when it is stopped, so this is an
                // end-of-stream buffer the codec sent on its own and isEndOfStream() doesn't
                // skip. Stop the codec like a requested stop.
                Logger.w(mTag, "The codec reached the end of stream unexpectedly in " + mState);
                // Fall-through
            case STOPPING:
                finishCodecStop();
                break;
            case PENDING_START:
            case PENDING_START_PAUSED: {
                boolean startPaused = mState == PENDING_START_PAUSED;
                finishCodecStop();
                start();
                if (startPaused) {
                    pause();
                }
                break;
            }
            case PENDING_RELEASE:
                // The codec is released directly, without stopping it. Notify the result of the
                // stop if there is one: the error, or the stop if the end of stream was reached.
                // An encoder released without a requested stop, e.g. the encoder of a persistent
                // recording, has no callback anymore, see release().
                if (stopError != null) {
                    notifyError(stopError);
                } else if (mMediaCodecCallback != null && mMediaCodecCallback.mHasEndData) {
                    notifyStopped();
                }
                releaseInternal();
                break;
            case RELEASED:
                // The encoder was released while the codec was being stopped.
                break;
            case CONFIGURED:
            default:
                throw new IllegalStateException("Unexpected state after stopping: " + mState);
        }
    }

    /** Stops or flushes the codec after end of stream, notifies the stop, and resets if needed. */
    @ExecutedBy("mEncoderExecutor")
    private void finishCodecStop() {
        try {
            stopOrFlushMediaCodec();
        } catch (IllegalStateException e) {
            // All data up to EOS has been delivered; reset() below recovers the codec from any
            // state.
            Logger.w(mTag, "Failed to stop/flush MediaCodec after end of stream", e);
            mIsFlushedAfterEndOfStream = false;
        }
        notifyStopped();
        resetStoppedCodec();
    }

    /** Resets the stopped codec, if needed, and transitions to {@link InternalState#CONFIGURED}. */
    @ExecutedBy("mEncoderExecutor")
    private void resetStoppedCodec() {
        if (!mIsFlushedAfterEndOfStream) {
            // Only reset if the codec is stopped (not flushed). If the codec is flushed, we
            // want it to continue to discard buffers. We will reset before starting the
            // codec again.
            try {
                reset();
            } catch (IllegalStateException e) {
                Logger.w(mTag, "Failed to reset MediaCodec in " + mState, e);
            }
        }
        setState(CONFIGURED);
    }

    @ExecutedBy("mEncoderExecutor")
    private void stopOrFlushMediaCodec() {
        if (mEncoderInput instanceof SurfaceInput && !mSourceStoppedSignalled
                && !hasStopCodecAfterSurfaceRemovalCrashMediaServerQuirk()
        ) {
            // For a SurfaceInput, legacy OMX (ACodec) codecs keep discarding incoming buffers in
            // async mode after flush(), whereas stopping them could stall the BufferQueue while
            // the camera is still streaming. On Codec2 (CCodec), however, flush() without start()
            // pauses input buffer feeding and can stall the BufferQueue if EOS was not submitted,
            // while stop() disconnects the input surface so it actively discards incoming frames
            // (b/597974919, b/405846107). In both cases, defer reset() until signalSourceStopped()
            // or the next start().
            if (mStopCodecInsteadOfFlush) {
                Logger.d(mTag, "mMediaCodec.stop()");
                mMediaCodec.stop();
            } else {
                Logger.d(mTag, "mMediaCodec.flush()");
                mMediaCodec.flush();
            }
            mIsFlushedAfterEndOfStream = true;
        } else {
            // Non-SurfaceInputs give us more control over input buffers. We can directly
            // stop the codec instead of flushing.
            // Additionally, if we already received a signal that the source is stopped,
            // then there shouldn't be new buffers being produced, and we don't need to
            // flush.
            Logger.d(mTag, "mMediaCodec.stop()");
            mMediaCodec.stop();
        }
    }

    @ExecutedBy("mEncoderExecutor")
    private void notifyStopped() {
        EncoderCallback callback;
        Executor executor;
        synchronized (mLock) {
            callback = mEncoderCallback;
            executor = mEncoderCallbackExecutor;
        }
        try {
            executor.execute(callback::onEncodeStop);
        } catch (RejectedExecutionException e) {
            Logger.e(mTag, "Unable to post to the supplied executor.", e);
        }
    }

    @SuppressWarnings("WeakerAccess") // synthetic accessor
    @ExecutedBy("mEncoderExecutor")
    void dropClosedPauseRanges(long bufferPresentationTimeUs) {
        while (!mActivePauseResumeTimeRanges.isEmpty()) {
            Range<Long> pauseRange = mActivePauseResumeTimeRanges.getFirst();
            if (bufferPresentationTimeUs > pauseRange.getUpper()) {
                mActivePauseResumeTimeRanges.removeFirst();
            } else {
                break;
            }
        }
    }

    @SuppressWarnings("WeakerAccess") // synthetic accessor
    @ExecutedBy("mEncoderExecutor")
    boolean isInPauseRange(long timeUs) {
        for (Range<Long> range : mActivePauseResumeTimeRanges) {
            if (range.contains(timeUs)) {
                return true;
            } else if (timeUs < range.getLower()) {
                // Earlier than pause range.
                return false;
            }
            // Later than current pause, keep searching.
        }
        return false;
    }

    @SuppressWarnings("WeakerAccess") // synthetic accessor
    @ExecutedBy("mEncoderExecutor")
    @NonNull ListenableFuture<InputBuffer> acquireInputBuffer() {
        switch (mState) {
            case CONFIGURED:
                return Futures.immediateFailedFuture(new IllegalStateException(
                        "Encoder is not started yet."));
            case STARTED:
            case PAUSED:
            case STOPPING:
            case PENDING_START:
            case PENDING_START_PAUSED:
            case PENDING_RELEASE:
                AtomicReference<Completer<InputBuffer>> ref = new AtomicReference<>();
                ListenableFuture<InputBuffer> future = CallbackToFutureAdapter.getFuture(
                        completer -> {
                            ref.set(completer);
                            return "acquireInputBuffer";
                        });
                Completer<InputBuffer> completer = Preconditions.checkNotNull(ref.get());
                mAcquisitionQueue.offer(completer);
                completer.addCancellationListener(() -> mAcquisitionQueue.remove(completer),
                        mEncoderExecutor);
                matchAcquisitionsAndFreeBufferIndexes();
                return future;
            case ERROR:
                return Futures.immediateFailedFuture(new IllegalStateException(
                        "Encoder is in error state."));
            case RELEASED:
                return Futures.immediateFailedFuture(new IllegalStateException(
                        "Encoder is released."));
            default:
                throw new IllegalStateException("Unknown state: " + mState);
        }
    }

    @SuppressWarnings("WeakerAccess") // synthetic accessor
    @ExecutedBy("mEncoderExecutor")
    void matchAcquisitionsAndFreeBufferIndexes() {
        while (!mAcquisitionQueue.isEmpty() && !mFreeInputBufferIndexQueue.isEmpty()) {
            Completer<InputBuffer> completer = requireNonNull(mAcquisitionQueue.poll());
            int bufferIndex = requireNonNull(mFreeInputBufferIndexQueue.poll());
            AudioEncoderDelayCompensator audioDelayCompensator =
                    mMediaCodecCallback != null ? mMediaCodecCallback.mAudioDelayCompensator : null;

            InputBufferImpl inputBuffer;
            try {
                inputBuffer = new InputBufferImpl(mMediaCodec, bufferIndex) {
                    private long mAudioPresentationTimeUs = NO_TIMESTAMP;

                    @Override
                    public void setPresentationTimeUs(long presentationTimeUs) {
                        // For slow-motion effect, audio timestamps are adjusted here. Video uses
                        // SurfaceInput and the timestamps are adjusted by MediaCodec by setting
                        // different KEY_CAPTURE_RATE and KEY_FRAME_RATE. BufferInput for video
                        // is currently unverified.
                        long timeUs = mIsVideoEncoder ? presentationTimeUs
                                : toPresentationTimeUsByCaptureEncodeRatio(presentationTimeUs);
                        super.setPresentationTimeUs(timeUs);
                        mAudioPresentationTimeUs = timeUs;
                    }

                    @Override
                    public boolean submit() {
                        // Record before queueing, so it's known when the output arrives.
                        if (audioDelayCompensator != null
                                && audioDelayCompensator.needsInputTimestamp()
                                && mAudioPresentationTimeUs != NO_TIMESTAMP
                                && !getTerminationFuture().isDone()
                                && getByteBuffer().hasRemaining()) {
                            audioDelayCompensator.recordInputTimestampUs(mAudioPresentationTimeUs);
                        }
                        return super.submit();
                    }
                };
            } catch (IllegalStateException e) {
                completer.setException(e);
                handleEncodeError(e);
                return;
            }
            trackDispatchedBuffer(mInputBufferSet, inputBuffer,
                    inputBuffer.getTerminationFuture());
            if (!completer.set(inputBuffer)) {
                inputBuffer.cancel();
            }
        }
    }

    @SuppressWarnings("WeakerAccess") // synthetic accessor
    @ExecutedBy("mEncoderExecutor")
    <T> void trackDispatchedBuffer(@NonNull Set<T> bufferSet, @NonNull T buffer,
            @NonNull ListenableFuture<Void> completionFuture) {
        bufferSet.add(buffer);
        Futures.addCallback(completionFuture, new FutureCallback<>() {
            @Override
            public void onSuccess(@Nullable Void result) {
                bufferSet.remove(buffer);
            }

            @Override
            public void onFailure(@NonNull Throwable t) {
                bufferSet.remove(buffer);
                if (t instanceof CancellationException) {
                    return;
                }
                if (t instanceof IllegalStateException) {
                    handleEncodeError((IllegalStateException) t);
                } else {
                    handleEncodeError(EncodeException.ERROR_UNKNOWN, t.getMessage(), t);
                }
            }
        }, mEncoderExecutor);
    }

    @SuppressWarnings("WeakerAccess") // synthetic accessor
    long generatePresentationTimeUs() {
        return mTimeProvider.uptimeUs();
    }

    @SuppressWarnings("WeakerAccess") // synthetic accessor
    static boolean isKeyFrame(@NonNull BufferInfo bufferInfo) {
        return (bufferInfo.flags & MediaCodec.BUFFER_FLAG_KEY_FRAME) != 0;
    }

    @SuppressWarnings("WeakerAccess") // synthetic accessor
    static boolean hasEndOfStreamFlag(@NonNull BufferInfo bufferInfo) {
        return (bufferInfo.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
    }

    private boolean hasStopCodecAfterSurfaceRemovalCrashMediaServerQuirk() {
        return DeviceQuirks.get(StopCodecAfterSurfaceRemovalCrashMediaServerQuirk.class) != null;
    }

    private boolean shouldStopCodecInsteadOfFlush(@NonNull MediaCodecInfo mediaCodecInfo,
            boolean isHighSpeedCapture) {
        if (!mIsVideoEncoder) {
            return false;
        }
        boolean hasHighSpeedQuirk = isHighSpeedCapture
                && DeviceQuirks.get(PreviewFreezeAfterHighSpeedRecordingQuirk.class) != null;
        boolean hasGlFlushQuirk =
                DeviceQuirks.get(GLProcessingStuckOnCodecFlushQuirk.class) != null;
        return isCodec2(mediaCodecInfo) || hasHighSpeedQuirk || hasGlFlushQuirk;
    }

    private long toPresentationTimeUsByCaptureEncodeRatio(long systemTimeUs) {
        // Multiplying systemTimeUs by the capture-to-encode frame rate ratio is safe from overflow.
        // Even with extreme slowdowns (e.g., 1920fps to 30fps, a 64x ratio), the resulting
        // microsecond timestamp remains significantly below Long.MAX_VALUE.
        return isSlowMotion()
                ? Math.round(systemTimeUs * mCaptureToEncodeFrameRateRatio.doubleValue())
                : systemTimeUs;
    }

    @NonNull
    private static TimeProvider transformTimeProvider(@NonNull TimeProvider baseTimeProvider,
            @NonNull Function<Long, Long> transform) {
        return new TimeProvider() {
            @Override
            public long uptimeUs() {
                return transform.apply(baseTimeProvider.uptimeUs());
            }

            @Override
            public long realtimeUs() {
                return transform.apply(baseTimeProvider.realtimeUs());
            }
        };
    }

    private boolean isSlowMotion() {
        return !isRationalOne(mCaptureToEncodeFrameRateRatio);
    }

    private static boolean isRationalOne(@Nullable Rational rational) {
        return rational != null && rational.getDenominator() == rational.getNumerator();
    }

    @SuppressWarnings("WeakerAccess") // synthetic accessor
    class MediaCodecCallback extends MediaCodec.Callback {
        private final @Nullable VideoTimebaseConverter mVideoTimestampConverter;
        /** See {@link AudioEncoderPrimingDelayQuirk}. {@code null} if not needed. */
        final @Nullable AudioEncoderDelayCompensator mAudioDelayCompensator;
        // See b/255209101. On some devices, MediaCodec#signalEndOfInputStream() doesn't trigger
        // an end-of-stream buffer. This flag is used for a general workaround to take an output
        // buffer which reaches stop timestamp as an end-of-stream buffer. It should be true by
        // default to enable the workaround.
        private boolean mReachStopTimeAsEos = true;

        private boolean mHasSendStartCallback = false;
        private boolean mHasFirstData = false;
        private boolean mHasEndData = false;
        /** The last presentation time of BufferInfo without modified. */
        private long mLastPresentationTimeUs = 0L;
        /** The last sent presentation time of BufferInfo. */
        private long mLastSentPresentationTimeUs = 0L;
        private boolean mIsOutputBufferInPauseState = false;
        private boolean mIsKeyFrameRequired = false;
        private boolean mStopped = false;
        private boolean mIsFirstVideoOutput = mIsVideoEncoder;

        MediaCodecCallback() {
            if (mIsVideoEncoder) {
                mVideoTimestampConverter = new VideoTimebaseConverter(mTimeProvider,
                        mInputTimebase, DeviceQuirks.get(CameraUseInconsistentTimebaseQuirk.class));
                mAudioDelayCompensator = null;
            } else {
                mVideoTimestampConverter = null;
                AudioEncoderConfig audioConfig = requireNonNull(mAudioEncoderConfig);
                mAudioDelayCompensator = AudioEncoderDelayCompensator.create(mCodecName,
                        audioConfig.getMimeType(), audioConfig.getProfile(),
                        audioConfig.getEncodeSampleRate(),
                        DeviceQuirks.get(AudioEncoderPrimingDelayQuirk.class));
            }

            CodecStuckOnFlushQuirk codecStuckOnFlushQuirk = DeviceQuirks.get(
                    CodecStuckOnFlushQuirk.class);
            if (codecStuckOnFlushQuirk != null && codecStuckOnFlushQuirk.isProblematicMimeType(
                    mMediaFormat.getString(MediaFormat.KEY_MIME))) {
                mReachStopTimeAsEos = false;
            }
        }

        @Override
        public void onInputBufferAvailable(@NonNull MediaCodec mediaCodec, int index) {
            tryExecuteOnEncoderExecutor("onInputBufferAvailable", () -> {
                if (mStopped) {
                    Logger.w(mTag, "Receives input frame after codec is reset.");
                    return;
                }
                switch (mState) {
                    case STARTED:
                    case PAUSED:
                    case STOPPING:
                    case PENDING_START:
                    case PENDING_START_PAUSED:
                    case PENDING_RELEASE:
                        mFreeInputBufferIndexQueue.offer(index);
                        matchAcquisitionsAndFreeBufferIndexes();
                        break;
                    case CONFIGURED:
                    case ERROR:
                    case RELEASED:
                        // Do nothing
                        break;
                    default:
                        throw new IllegalStateException("Unknown state: " + mState);
                }
            });
        }

        @Override
        public void onOutputBufferAvailable(@NonNull MediaCodec mediaCodec, int index,
                @NonNull BufferInfo bufferInfo) {
            boolean posted = tryExecuteOnEncoderExecutor("onOutputBufferAvailable", () -> {
                if (mStopped) {
                    Logger.w(mTag, "Receives frame after codec is reset.");
                    return;
                }
                switch (mState) {
                    case STARTED:
                    case PAUSED:
                    case STOPPING:
                    case PENDING_START:
                    case PENDING_START_PAUSED:
                    case PENDING_RELEASE:
                        final EncoderCallback encoderCallback;
                        final Executor executor;
                        synchronized (mLock) {
                            encoderCallback = mEncoderCallback;
                            executor = mEncoderCallbackExecutor;
                        }

                        if (Build.VERSION.SDK_INT < 30 && mIsVideoEncoder && isSlowMotion()) {
                            // Timestamps for slow-motion recording are automatically adjusted by
                            // the GraphicBufferSource from API 30 onward (specifically when
                            // configuring codec with different KEY_CAPTURE_RATE and
                            // KEY_FRAME_RATE). For devices on earlier API levels, we manually
                            // adjust the timestamp.
                            // See ACodec.cpp/CCodec.cpp/GraphicBufferSource.cpp for details.
                            bufferInfo.presentationTimeUs =
                                    toPresentationTimeUsByCaptureEncodeRatio(
                                            bufferInfo.presentationTimeUs);
                        }

                        if (DEBUG) {
                            Logger.d(mTag, DebugUtils.readableBufferInfo(bufferInfo));
                        }

                        // Handle start of stream
                        if (!mHasSendStartCallback) {
                            mHasSendStartCallback = true;
                            try {
                                executor.execute(encoderCallback::onEncodeStart);
                            } catch (RejectedExecutionException e) {
                                Logger.e(mTag, "Unable to post to the supplied executor.", e);
                            }
                        }

                        if (checkBufferInfo(bufferInfo)) {
                            if (!mHasFirstData) {
                                mHasFirstData = true;
                                // Only print the first data to avoid flooding the log.
                                Logger.d(mTag,
                                        "data timestampUs = " + bufferInfo.presentationTimeUs
                                                + ", data timebase = " + mInputTimebase
                                                + ", current system uptimeMs = "
                                                + SystemClock.uptimeMillis()
                                                + ", current system realtimeMs = "
                                                + SystemClock.elapsedRealtime()
                                );
                            }
                            mLastSentPresentationTimeUs = bufferInfo.presentationTimeUs;
                            final EncodedDataImpl encodedData;
                            try {
                                encodedData = new EncodedDataImpl(mediaCodec, index, bufferInfo);
                            } catch (IllegalStateException e) {
                                handleEncodeError(e);
                                return;
                            }
                            sendEncodedData(encodedData, encoderCallback, executor);
                        } else if (!mStopped) {
                            try {
                                mMediaCodec.releaseOutputBuffer(index, false);
                            } catch (IllegalStateException e) {
                                handleEncodeError(e);
                                return;
                            }
                        } else {
                            return;
                        }

                        // Handle end of stream
                        if (!mHasEndData && isEndOfStream(bufferInfo)) {
                            reachEndData();
                        }

                        // Clear fist video output flag.
                        if (mIsFirstVideoOutput) {
                            mIsFirstVideoOutput = false;
                        }
                        break;
                    case CONFIGURED:
                    case ERROR:
                    case RELEASED:
                        // Do nothing
                        break;
                    default:
                        throw new IllegalStateException("Unknown state: " + mState);
                }
            });
            if (!posted) {
                // The task was dropped, so nothing else will return this buffer to the codec.
                // Release it here to avoid the codec holding it indefinitely. Like
                // EncodedDataImpl#close(), releasing an output buffer doesn't need to run on
                // the encoder executor.
                try {
                    mediaCodec.releaseOutputBuffer(index, false);
                } catch (IllegalStateException e) {
                    // The codec may have been stopped or released already. Includes
                    // MediaCodec.CodecException.
                    Logger.w(mTag, "Unable to release output buffer " + index, e);
                }
            }
        }

        @ExecutedBy("mEncoderExecutor")
        void reachEndData() {
            Logger.d(mTag, "reachEndData");
            if (mHasEndData) {
                return;
            }
            mHasEndData = true;
            stopMediaCodec();
        }

        @ExecutedBy("mEncoderExecutor")
        private void sendEncodedData(@NonNull EncodedDataImpl encodedData,
                @NonNull EncoderCallback callback, @NonNull Executor executor) {
            trackDispatchedBuffer(mEncodedDataSet, encodedData, encodedData.getClosedFuture());
            try {
                executor.execute(() -> callback.onEncodedData(encodedData));
            } catch (RejectedExecutionException e) {
                Logger.e(mTag, "Unable to post to the supplied executor.", e);
                encodedData.close();
            }
        }

        /**
         * Checks the {@link BufferInfo} and updates related states.
         *
         * @return {@code true} if the buffer is valid, otherwise {@code false}.
         */
        @ExecutedBy("mEncoderExecutor")
        private boolean checkBufferInfo(@NonNull BufferInfo bufferInfo) {
            if (mHasEndData) {
                Logger.d(mTag, "Drop buffer by already reach end of stream.");
                return false;
            }

            if (bufferInfo.size <= 0) {
                Logger.d(mTag, "Drop buffer by invalid buffer size.");
                return false;
            }

            // Sometimes the codec config data was notified by output callback, they should have
            // been sent out by onOutputFormatChanged(), so ignore it.
            if ((bufferInfo.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) {
                Logger.d(mTag, "Drop buffer by codec config.");
                return false;
            }

            if (mVideoTimestampConverter != null) {
                bufferInfo.presentationTimeUs =
                        mVideoTimestampConverter.convertToUptimeUs(bufferInfo.presentationTimeUs);
            }

            if (mAudioDelayCompensator != null) {
                bufferInfo.presentationTimeUs =
                        mAudioDelayCompensator.compensateTimestampUs(bufferInfo.presentationTimeUs);
            }

            // MediaCodec may send out of order buffer
            if (bufferInfo.presentationTimeUs <= mLastPresentationTimeUs) {
                Logger.d(mTag, "Drop buffer by out of order buffer from MediaCodec.");
                return false;
            }
            mLastPresentationTimeUs = bufferInfo.presentationTimeUs;

            // Ignore buffers are not in start/stop range. One situation is to ignore outdated
            // frames when using the Surface of MediaCodec#createPersistentInputSurface. After
            // the persistent Surface stops, it will keep a small number of old frames in its
            // buffer, and send those old frames in the next startup.
            if (!mStartStopTimeRangeUs.contains(bufferInfo.presentationTimeUs)) {
                Logger.d(mTag, "Drop buffer by not in start-stop range.");
                // If data hasn't reached the expected stop timestamp, set the stop timestamp.
                if (mPendingCodecStop
                        && bufferInfo.presentationTimeUs >= mStartStopTimeRangeUs.getUpper()) {
                    if (mStopTimeoutFuture != null) {
                        mStopTimeoutFuture.cancel(true);
                    }
                    mLastDataStopTimestamp = bufferInfo.presentationTimeUs;
                    signalCodecStop();
                    mPendingCodecStop = false;
                }
                return false;
            }

            if (updatePauseRangeStateAndCheckIfBufferPaused(bufferInfo)) {
                Logger.d(mTag, "Drop buffer by pause.");
                return false;
            }

            // We should check if the presentation time is valid. see b/189114207.
            if (bufferInfo.presentationTimeUs <= mLastSentPresentationTimeUs) {
                Logger.d(mTag,
                        "Drop buffer because presentation time is less than or equal to the last "
                                + "sent time.");
                if (mIsVideoEncoder && isKeyFrame(bufferInfo)) {
                    mIsKeyFrameRequired = true;
                }
                return false;
            }

            if (!mHasFirstData && !mIsKeyFrameRequired && mIsVideoEncoder) {
                mIsKeyFrameRequired = true;
            }

            if (mIsKeyFrameRequired) {
                if (!isKeyFrame(bufferInfo)) {
                    Logger.d(mTag, "Drop buffer by not a key frame.");
                    try {
                        requestKeyFrameToMediaCodec();
                    } catch (IllegalStateException e) {
                        handleEncodeError(e);
                    }
                    return false;
                }
                mIsKeyFrameRequired = false;
            }

            return true;
        }

        @ExecutedBy("mEncoderExecutor")
        private boolean isEndOfStream(@NonNull BufferInfo bufferInfo) {
            return (hasEndOfStreamFlag(bufferInfo) && !shouldSkipPrematureEos())
                    || (mReachStopTimeAsEos && isEosSignalledAndStopTimeReached(bufferInfo));
        }

        @ExecutedBy("mEncoderExecutor")
        private boolean shouldSkipPrematureEos() {
            // This check handles a quirk where some devices incorrectly send an EOS signal
            // at the beginning of the second recording session.
            return mIsFirstVideoOutput
                    && DeviceQuirks.get(PrematureEndOfStreamVideoQuirk.class) != null;
        }

        @ExecutedBy("mEncoderExecutor")
        private boolean isEosSignalledAndStopTimeReached(@NonNull BufferInfo bufferInfo) {
            return mMediaCodecEosSignalled
                    && bufferInfo.presentationTimeUs > mStartStopTimeRangeUs.getUpper();
        }

        @SuppressWarnings("StatementWithEmptyBody") // to better organize the logic and comments
        @ExecutedBy("mEncoderExecutor")
        private boolean updatePauseRangeStateAndCheckIfBufferPaused(
                @NonNull BufferInfo bufferInfo) {
            dropClosedPauseRanges(bufferInfo.presentationTimeUs);
            boolean isInPauseRange = isInPauseRange(bufferInfo.presentationTimeUs);
            if (!mIsOutputBufferInPauseState && isInPauseRange) {
                Logger.d(mTag, "Switch to pause state");
                // From resume to pause
                mIsOutputBufferInPauseState = true;

                // Invoke paused callback
                Executor executor;
                EncoderCallback encoderCallback;
                synchronized (mLock) {
                    executor = mEncoderCallbackExecutor;
                    encoderCallback = mEncoderCallback;
                }
                try {
                    executor.execute(encoderCallback::onEncodePaused);
                } catch (RejectedExecutionException e) {
                    Logger.e(mTag, "Unable to post to the supplied executor.", e);
                }

                // We must ensure that the current state is PAUSED before we stop the input
                // source and pause the codec. This is because start() may be called before the
                // output buffer reaches the pause range.
                if (mState == PAUSED) {
                    if (!mIsVideoEncoder && DeviceQuirks.get(
                            AudioEncoderIgnoresInputTimestampQuirk.class) != null) {
                        // Do nothing, which means keep handling audio data in the codec.
                    } else if (mIsVideoEncoder && DeviceQuirks.get(
                            VideoEncoderSuspendDoesNotIncludeSuspendTimeQuirk.class) != null) {
                        // Do nothing, which means don't pause the codec.
                    } else {
                        if (mEncoderInput instanceof ByteBufferInput) {
                            ((ByteBufferInput) mEncoderInput).setActive(false);
                        }
                        try {
                            setMediaCodecPaused(true);
                        } catch (IllegalStateException e) {
                            handleEncodeError(e);
                            return true;
                        }
                    }
                }

                // An encoding session could be paused/resumed for multiple times. So a later pause
                // should overwrite the previous data stop time.
                mLastDataStopTimestamp = bufferInfo.presentationTimeUs;
                // If the encoder has been stopped before the data enters pause period, stop the
                // codec directly.
                if (mPendingCodecStop) {
                    if (mStopTimeoutFuture != null) {
                        mStopTimeoutFuture.cancel(true);
                    }
                    signalCodecStop();
                    mPendingCodecStop = false;
                }
            } else if (mIsOutputBufferInPauseState && !isInPauseRange) {
                // From pause to resume
                Logger.d(mTag, "Switch to resume state");
                mIsOutputBufferInPauseState = false;
                if (mIsVideoEncoder && !isKeyFrame(bufferInfo)) {
                    mIsKeyFrameRequired = true;
                }
            }

            return mIsOutputBufferInPauseState;
        }

        @Override
        public void onError(@NonNull MediaCodec mediaCodec, MediaCodec.@NonNull CodecException e) {
            tryExecuteOnEncoderExecutor("onError", () -> {
                if (this != mMediaCodecCallback) {
                    // Ignore stale error callbacks from a previous codec session after reset().
                    Logger.w(mTag, "Receives onError after codec is reset.");
                    return;
                }
                switch (mState) {
                    case STARTED:
                    case PAUSED:
                    case STOPPING:
                    case PENDING_START:
                    case PENDING_START_PAUSED:
                    case PENDING_RELEASE:
                        handleEncodeError(e);
                        break;
                    case CONFIGURED:
                    case ERROR:
                    case RELEASED:
                        // Do nothing
                        break;
                    default:
                        throw new IllegalStateException("Unknown state: " + mState);
                }
            });
        }

        @Override
        public void onOutputFormatChanged(@NonNull MediaCodec mediaCodec,
                @NonNull MediaFormat mediaFormat) {
            Logger.d(mTag, "onOutputFormatChanged: mediaFormat = " + mediaFormat
                    + ", CSD data = " + getCsdHex(mediaFormat));
            tryExecuteOnEncoderExecutor("onOutputFormatChanged", () -> {
                if (mStopped) {
                    Logger.w(mTag, "Receives onOutputFormatChanged after codec is reset.");
                    return;
                }
                switch (mState) {
                    case STARTED:
                    case PAUSED:
                    case STOPPING:
                    case PENDING_START:
                    case PENDING_START_PAUSED:
                    case PENDING_RELEASE:
                        if (mAudioDelayCompensator != null) {
                            // Before the muxer gets the format.
                            mAudioDelayCompensator.onOutputFormatChanged(mediaFormat);
                        }
                        EncoderCallback encoderCallback;
                        Executor executor;
                        synchronized (mLock) {
                            encoderCallback = mEncoderCallback;
                            executor = mEncoderCallbackExecutor;
                        }
                        try {
                            executor.execute(
                                    () -> encoderCallback.onOutputConfigUpdate(() -> mediaFormat));
                        } catch (RejectedExecutionException e) {
                            Logger.e(mTag, "Unable to post to the supplied executor.", e);
                        }
                        break;
                    case CONFIGURED:
                    case ERROR:
                    case RELEASED:
                        // Do nothing
                        break;
                    default:
                        throw new IllegalStateException("Unknown state: " + mState);
                }
            });
        }

        /** Stop process further frame output. */
        @ExecutedBy("mEncoderExecutor")
        void stop() {
            mStopped = true;
        }
    }

    @SuppressWarnings("WeakerAccess") // synthetic accessor
    class SurfaceInput implements Encoder.SurfaceInput {

        private final Object mLock = new Object();

        @GuardedBy("mLock")
        private Surface mSurface;

        void resetSurface() {
            mMediaCodec.setInputSurface(getSurface());
        }

        void releaseSurface() {
            Surface surface;
            synchronized (mLock) {
                surface = mSurface;
                mSurface = null;
            }
            if (surface != null) {
                surface.release();
            }
        }

        @Override
        public @NonNull Surface getSurface() {
            synchronized (mLock) {
                if (mSurface == null) {
                    mSurface = MediaCodec.createPersistentInputSurface();
                }
                return mSurface;
            }
        }
    }

    @SuppressWarnings("WeakerAccess") // synthetic accessor
    class ByteBufferInput implements Encoder.ByteBufferInput {

        private final Map<Observer<? super State>, Executor> mStateObservers =
                new LinkedHashMap<>();

        private State mBufferProviderState = State.INACTIVE;

        private final List<ListenableFuture<InputBuffer>> mAcquisitionList = new ArrayList<>();

        /** {@inheritDoc} */
        @Override
        public @NonNull ListenableFuture<State> fetchData() {
            return CallbackToFutureAdapter.getFuture(completer -> {
                mEncoderExecutor.execute(() -> completer.set(mBufferProviderState));
                return "fetchData";
            });
        }

        /** {@inheritDoc} */
        @Override
        public @NonNull ListenableFuture<InputBuffer> acquireBuffer() {
            return CallbackToFutureAdapter.getFuture(completer -> {
                mEncoderExecutor.execute(() -> {
                    if (mBufferProviderState == State.ACTIVE) {
                        ListenableFuture<InputBuffer> future = acquireInputBuffer();
                        Futures.propagate(future, completer);
                        // Cancel by outer, also cancel internal future.
                        completer.addCancellationListener(() -> cancelInputBuffer(future),
                                CameraXExecutors.directExecutor());

                        // Keep tracking the acquisition by internal future. Once the provider state
                        // transition to inactive, cancel the internal future can also send signal
                        // to outer future since we propagate the internal result to the completer.
                        mAcquisitionList.add(future);
                        future.addListener(() -> mAcquisitionList.remove(future), mEncoderExecutor);
                    } else if (mBufferProviderState == State.INACTIVE) {
                        completer.setException(
                                new IllegalStateException("BufferProvider is not active."));
                    } else {
                        completer.setException(
                                new IllegalStateException(
                                        "Unknown state: " + mBufferProviderState));
                    }
                });
                return "acquireBuffer";
            });
        }

        private void cancelInputBuffer(@NonNull ListenableFuture<InputBuffer> inputBufferFuture) {
            if (!inputBufferFuture.cancel(true)) {
                // Not able to cancel the future, need to cancel the input buffer as possible.
                checkState(inputBufferFuture.isDone());
                try {
                    inputBufferFuture.get().cancel();
                } catch (ExecutionException | InterruptedException | CancellationException e) {
                    Logger.w(mTag, "Unable to cancel the input buffer: " + e);
                }
            }
        }

        /** {@inheritDoc} */
        @Override
        public void addObserver(@NonNull Executor executor,
                @NonNull Observer<? super State> observer) {
            mEncoderExecutor.execute(() -> {
                mStateObservers.put(Preconditions.checkNotNull(observer),
                        Preconditions.checkNotNull(executor));
                final State state = mBufferProviderState;
                executor.execute(() -> observer.onNewData(state));
            });
        }

        /** {@inheritDoc} */
        @Override
        public void removeObserver(@NonNull Observer<? super State> observer) {
            mEncoderExecutor.execute(
                    () -> mStateObservers.remove(Preconditions.checkNotNull(observer)));
        }

        @ExecutedBy("mEncoderExecutor")
        void setActive(boolean isActive) {
            final State newState = isActive ? State.ACTIVE : State.INACTIVE;
            if (mBufferProviderState == newState) {
                return;
            }
            mBufferProviderState = newState;

            if (newState == State.INACTIVE) {
                for (ListenableFuture<InputBuffer> future : mAcquisitionList) {
                    future.cancel(true);
                }
                mAcquisitionList.clear();
            }

            for (Map.Entry<Observer<? super State>, Executor> entry : mStateObservers.entrySet()) {
                try {
                    entry.getValue().execute(() -> entry.getKey().onNewData(newState));
                } catch (RejectedExecutionException e) {
                    Logger.e(mTag, "Unable to post to the supplied executor.", e);
                }
            }
        }
    }
}
