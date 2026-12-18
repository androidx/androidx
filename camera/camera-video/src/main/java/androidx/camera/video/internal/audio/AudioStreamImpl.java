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

package androidx.camera.video.internal.audio;

import static androidx.camera.video.internal.audio.AudioUtils.channelCountToChannelConfig;
import static androidx.camera.video.internal.audio.AudioUtils.channelCountToChannelMask;
import static androidx.camera.video.internal.audio.AudioUtils.computeInterpolatedTimeNs;
import static androidx.camera.video.internal.audio.AudioUtils.sizeToFrameCount;
import static androidx.core.util.Preconditions.checkArgument;
import static androidx.core.util.Preconditions.checkState;

import static java.util.concurrent.TimeUnit.MILLISECONDS;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.Context;
import android.media.AudioDeviceInfo;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.AudioRecordingConfiguration;
import android.media.AudioRouting;
import android.media.AudioTimestamp;
import android.media.MicrophoneDirection;
import android.os.Build;

import androidx.annotation.RequiresApi;
import androidx.annotation.RequiresPermission;
import androidx.annotation.VisibleForTesting;
import androidx.camera.core.Logger;
import androidx.camera.core.impl.Quirks;
import androidx.camera.core.impl.utils.ContextUtil;
import androidx.camera.video.internal.compat.Api29Impl;
import androidx.camera.video.internal.compat.Api30Impl;
import androidx.camera.video.internal.compat.Api31Impl;
import androidx.camera.video.internal.compat.quirk.AudioTimestampFramePositionIncorrectQuirk;
import androidx.camera.video.internal.compat.quirk.DeviceQuirks;
import androidx.core.util.Preconditions;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.nio.ByteBuffer;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * An AudioStream implementation backed by {@link AudioRecord}.
 *
 * <p>This class is not thread safe, it should be used on the same thread.
 */
public class AudioStreamImpl implements AudioStream {
    private static final String TAG = "AudioStreamImpl";
    private static final long DIFF_LIMIT_FROM_SYSTEM_TIME_NS = MILLISECONDS.toNanos(500L);
    // The default field dimension of AudioRecord.setPreferredMicrophoneFieldDimension().
    private static final float DEFAULT_MICROPHONE_FIELD_DIMENSION = 0f;
    // Conservative cap matching the highest sample rate documented as supported by AudioFormat
    // (192 kHz for AudioRecord on API 23+, see
    // https://developer.android.com/reference/android/media/AudioFormat#sample-rate).
    // AudioRecord.getMinBufferSize() does not enforce an upper cap, and some OEM ROMs raise
    // AudioFormat.SAMPLE_RATE_HZ_MAX (e.g. to 384 kHz for Hi-Res playback) while
    // AudioRecord.Builder.build() still rejects those rates with UnsupportedOperationException
    // (b/598383603).
    private static final int MAX_SUPPORTED_SAMPLE_RATE_HZ = 192000;

    private volatile @NonNull AudioRecord mAudioRecord;
    private final AudioSettings mSettings;
    private final AtomicBoolean mIsReleased = new AtomicBoolean(false);
    private final AtomicBoolean mIsStarted = new AtomicBoolean(false);
    private final AtomicReference<Boolean> mNotifiedSilenceState = new AtomicReference<>(null);
    private final int mBufferSize;
    private final int mBytesPerFrame;
    private final AudioTimestamp mAudioTimestamp = new AudioTimestamp();
    private final boolean mHasAudioTimestampQuirk;
    private volatile @Nullable Context mAttributionContext;
    private volatile @Nullable AudioStreamCallback mAudioStreamCallback;
    private volatile @Nullable Executor mCallbackExecutor;
    private long mTotalFramesRead;
    private AudioManager.@Nullable AudioRecordingCallback mAudioRecordingCallback;
    private boolean mIsAudioRecordingCallbackRegistered = false;
    private boolean mShouldFallbackToSystemTime = false;
    private volatile @Nullable AudioDeviceInfo mPreferredDevice;
    private int mPreferredMicrophoneDirection = MicrophoneDirection.MIC_DIRECTION_UNSPECIFIED;
    // Whether mPreferredMicrophoneDirection is applied to mAudioRecord. A new AudioRecord uses
    // the unspecified direction. Like the other non-volatile fields, they are only accessed on
    // the thread of this class.
    private boolean mIsMicrophoneDirectionApplied = true;
    private float mPreferredMicrophoneFieldDimension = DEFAULT_MICROPHONE_FIELD_DIMENSION;
    // Whether mPreferredMicrophoneFieldDimension is applied to mAudioRecord. A new AudioRecord
    // uses the default field dimension.
    private boolean mIsMicrophoneFieldDimensionApplied = true;
    private final AtomicReference<AudioDeviceInfo> mNotifiedRoutedDevice = new AtomicReference<>();
    private final AudioRouting.OnRoutingChangedListener mRoutingChangedListener =
            this::notifyRoutedDeviceOf;

    /**
     * Creates an AudioStreamImpl for the given settings.
     *
     * <p>It should be verified the combination of sample rate, channel count and audio format is
     * supported with {@link #isSettingsSupported(int, int, int)} before passing the settings to
     * this constructor, or an {@link UnsupportedOperationException} will be thrown.
     *
     * @param settings           The settings that will be used to configure the audio stream.
     * @param attributionContext A {@link Context} object that will be used to attribute the
     *                           audio to the contained {@link android.content.AttributionSource}.
     *                           Audio attribution is only available on API 31+. Setting this on
     *                           lower API levels or if the context does not contain an
     *                           attribution source, setting this context will have no effect.
     *                           The persistent application context may be retained until
     *                           {@link #release()} is called; the provided context itself will not
     *                           be retained beyond the scope of the constructor.
     * @throws UnsupportedOperationException if the combination of sample rate, channel count,
     *                                       and audio format in the provided settings is
     *                                       unsupported.
     * @throws AudioStreamException          if the audio device is not available or cannot be
     *                                       initialized with the given settings.
     */
    @RequiresPermission(Manifest.permission.RECORD_AUDIO)
    public AudioStreamImpl(@NonNull AudioSettings settings, @Nullable Context attributionContext)
            throws IllegalArgumentException, AudioStreamException {
        this(settings, attributionContext, DeviceQuirks.getAll());
    }

    /**
     * Creates an AudioStreamImpl with the given device quirks.
     *
     * @see #AudioStreamImpl(AudioSettings, Context)
     */
    @VisibleForTesting
    @RequiresPermission(Manifest.permission.RECORD_AUDIO)
    AudioStreamImpl(@NonNull AudioSettings settings, @Nullable Context attributionContext,
            @NonNull Quirks quirks) throws IllegalArgumentException, AudioStreamException {
        if (!isSettingsSupported(settings.getCaptureSampleRate(), settings.getChannelCount(),
                settings.getAudioFormat())) {
            throw new UnsupportedOperationException(String.format(
                    "The combination of sample rate %d, channel count %d and audio format"
                            + " %d is not supported.",
                    settings.getCaptureSampleRate(), settings.getChannelCount(),
                    settings.getAudioFormat()));
        }

        mSettings = settings;
        mBytesPerFrame = settings.getBytesPerFrame();
        mHasAudioTimestampQuirk =
                quirks.get(AudioTimestampFramePositionIncorrectQuirk.class) != null;
        mAttributionContext = mHasAudioTimestampQuirk && Build.VERSION.SDK_INT >= 31
                && attributionContext != null
                ? ContextUtil.getPersistentApplicationContext(attributionContext) : null;

        int minBufferSize = getMinBufferSize(settings.getCaptureSampleRate(),
                settings.getChannelCount(), settings.getAudioFormat());
        // The minBufferSize should be a positive value since the settings had already been checked
        // by the isSettingsSupported().
        Preconditions.checkState(minBufferSize > 0);
        mBufferSize = minBufferSize * 2;

        mAudioRecord = createAudioRecord(mBufferSize, mSettings, attributionContext);
        checkAudioRecordInitialStateOrReleaseAndThrow(mAudioRecord);
    }

    @Override
    public void start() throws AudioStreamException {
        checkNotReleasedOrThrow();
        if (mIsStarted.get()) {
            return;
        }

        if (mHasAudioTimestampQuirk) {
            // Check if the re-created AudioRecord is in the correct state.
            checkAudioRecordInitialStateOrReleaseAndThrow(mAudioRecord);
        }

        mTotalFramesRead = 0;
        mShouldFallbackToSystemTime = false;
        mNotifiedSilenceState.set(null);
        mAudioRecord.startRecording();
        if (mAudioRecord.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING) {
            throw new AudioStreamException("Unable to start AudioRecord with state: "
                    + mAudioRecord.getRecordingState());
        }
        mIsStarted.set(true);
        // Always notify the routed device on start, even if it is unknown, so that a device
        // notified before the stream was stopped isn't kept.
        notifyRoutedDevice(mAudioRecord.getRoutedDevice(), /*forceNotify=*/true);
        if (Build.VERSION.SDK_INT >= 29) {
            AudioRecordingConfiguration config = Api29Impl.getActiveRecordingConfiguration(
                    mAudioRecord);
            if (config != null) {
                notifySilenced(Api29Impl.isClientSilenced(config));
            } else {
                notifyDefaultSilencedIfNeeded();
            }
        } else {
            notifySilenced(false);
        }
    }

    @SuppressLint("MissingPermission")
    @Override
    public void stop() {
        checkNotReleasedOrThrow();
        if (!mIsStarted.getAndSet(false)) {
            return;
        }
        mAudioRecord.stop();
        if (mAudioRecord.getRecordingState() != AudioRecord.RECORDSTATE_STOPPED) {
            Logger.w(TAG, "Failed to stop AudioRecord with state: "
                    + mAudioRecord.getRecordingState());
        }

        if (mHasAudioTimestampQuirk) {
            // Release and re-create the AudioRecord to workaround the frame position issue,
            // preserving attributionContext on API 31+. The AudioRecordingCallback, if any, is
            // moved from the released AudioRecord to the re-created one so that silence state
            // changes are still reported for the following recordings.
            unregisterAudioRecordingCallback();
            unregisterRoutingChangedListener();
            mIsMicrophoneDirectionApplied = false;
            mIsMicrophoneFieldDimensionApplied = false;
            mAudioRecord.release();
            mAudioRecord = createAudioRecord(mBufferSize, mSettings, mAttributionContext);
            applyPreferredDevice();
            if (mPreferredMicrophoneDirection != MicrophoneDirection.MIC_DIRECTION_UNSPECIFIED) {
                applyPreferredMicrophoneDirection();
            } else {
                mIsMicrophoneDirectionApplied = true;
            }
            if (mPreferredMicrophoneFieldDimension != DEFAULT_MICROPHONE_FIELD_DIMENSION) {
                applyPreferredMicrophoneFieldDimension();
            } else {
                mIsMicrophoneFieldDimensionApplied = true;
            }
            registerAudioRecordingCallback();
            registerRoutingChangedListener();
        }
    }

    @Override
    public void release() {
        if (mIsReleased.getAndSet(true)) {
            return;
        }
        mAttributionContext = null;
        mPreferredDevice = null;
        try {
            unregisterAudioRecordingCallback();
            unregisterRoutingChangedListener();
        } finally {
            mAudioRecord.release();
        }
    }

    /**
     * {@inheritDoc}
     *
     * <p>The preference is applied to the underlying {@link AudioRecord} immediately, and is kept
     * when the {@link AudioRecord} is re-created.
     */
    @Override
    public void setPreferredDevice(@Nullable AudioDeviceInfo device) {
        checkNotReleasedOrThrow();
        mPreferredDevice = device;
        applyPreferredDevice();
    }

    /**
     * {@inheritDoc}
     *
     * <p>The direction is applied to the underlying {@link AudioRecord} unless it is already
     * applied, and is kept when the {@link AudioRecord} is re-created. It is ignored below API 29.
     */
    @Override
    public void setPreferredMicrophoneDirection(int direction) {
        checkNotReleasedOrThrow();
        if (mPreferredMicrophoneDirection == direction && mIsMicrophoneDirectionApplied) {
            return;
        }
        mPreferredMicrophoneDirection = direction;
        mIsMicrophoneDirectionApplied = false;
        applyPreferredMicrophoneDirection();
    }

    /**
     * {@inheritDoc}
     *
     * <p>The field dimension is applied to the underlying {@link AudioRecord} unless it is
     * already applied, and is kept when the {@link AudioRecord} is re-created. It is ignored below
     * API 29.
     */
    @Override
    public void setPreferredMicrophoneFieldDimension(float zoom) {
        checkNotReleasedOrThrow();
        checkArgument(zoom >= -1f && zoom <= 1f, "zoom " + zoom + " is not in the range [-1, 1].");
        // Compare with == so that -0 and 0 are treated as the same value. NaN is rejected above.
        if (mPreferredMicrophoneFieldDimension == zoom && mIsMicrophoneFieldDimensionApplied) {
            return;
        }
        mPreferredMicrophoneFieldDimension = zoom;
        mIsMicrophoneFieldDimensionApplied = false;
        applyPreferredMicrophoneFieldDimension();
    }

    /**
     * {@inheritDoc}
     *
     * <p>Reads audio data from the audio hardware for recording into a direct buffer.
     *
     * @param byteBuffer the buffer to which the audio data is written.
     * @return the retrieved information by this read operation.
     *
     * @throws AudioStreamException if {@link AudioRecord#read(ByteBuffer, int)} returns an error
     * code.
     * @throws IllegalStateException if the stream has not been started or has been released.
     */
    @Override
    public @NonNull PacketInfo read(@NonNull ByteBuffer byteBuffer) throws AudioStreamException {
        checkNotReleasedOrThrow();
        checkStartedOrThrow();

        int sizeInBytes = mAudioRecord.read(byteBuffer, mBufferSize);
        if (sizeInBytes < 0) {
            throw new AudioStreamException("Failed to read from AudioRecord: " + sizeInBytes);
        }
        long timestampNs = 0;
        if (sizeInBytes > 0) {
            byteBuffer.limit(sizeInBytes);
            timestampNs = generatePresentationTimeNs();
            mTotalFramesRead += sizeToFrameCount(sizeInBytes, mBytesPerFrame);
        }
        return PacketInfo.of(sizeInBytes, timestampNs);
    }

    @Override
    public void setCallback(@Nullable AudioStreamCallback callback, @Nullable Executor executor) {
        checkState(!mIsStarted.get(), "AudioStream can not be started when setCallback.");
        checkNotReleasedOrThrow();
        checkArgument(callback == null || executor != null,
                "executor can't be null with non-null callback.");
        mAudioStreamCallback = callback;
        mCallbackExecutor = executor;
        unregisterAudioRecordingCallback();
        registerAudioRecordingCallback();
        unregisterRoutingChangedListener();
        registerRoutingChangedListener();
    }

    private void applyPreferredMicrophoneDirection() {
        if (Build.VERSION.SDK_INT < 29) {
            mIsMicrophoneDirectionApplied = true;
            return;
        }
        int direction = mPreferredMicrophoneDirection;
        mIsMicrophoneDirectionApplied = Api29Impl.setPreferredMicrophoneDirection(mAudioRecord,
                direction);
        if (!mIsMicrophoneDirectionApplied) {
            Logger.w(TAG, "Unable to set preferred microphone direction: " + direction);
        }
    }

    private void applyPreferredMicrophoneFieldDimension() {
        if (Build.VERSION.SDK_INT < 29) {
            mIsMicrophoneFieldDimensionApplied = true;
            return;
        }
        float zoom = mPreferredMicrophoneFieldDimension;
        mIsMicrophoneFieldDimensionApplied = Api29Impl.setPreferredMicrophoneFieldDimension(
                mAudioRecord, zoom);
        if (!mIsMicrophoneFieldDimensionApplied) {
            Logger.w(TAG, "Unable to set preferred microphone field dimension: " + zoom);
        }
    }

    private void applyPreferredDevice() {
        AudioDeviceInfo device = mPreferredDevice;
        if (!mAudioRecord.setPreferredDevice(device)) {
            Logger.w(TAG, "Unable to set preferred input device: "
                    + (device != null ? "id=" + device.getId() + ", type=" + device.getType()
                    : null));
        }
    }

    /**
     * Notifies the routed device of the given router if it is the current {@link #mAudioRecord}
     * and the stream is started.
     *
     * <p>This is called by the routing listener on another thread. Like the silence state, a
     * change that races with {@link #start()} or {@link #stop()} may be reported out of order,
     * until the next routing change.
     */
    private void notifyRoutedDeviceOf(@NonNull AudioRouting router) {
        if (!mIsStarted.get() || mIsReleased.get() || router != mAudioRecord) {
            return;
        }
        notifyRoutedDevice(router.getRoutedDevice(), /*forceNotify=*/false);
    }

    /** Notifies the routed device if it is changed or {@code forceNotify} is {@code true}. */
    private void notifyRoutedDevice(@Nullable AudioDeviceInfo routedDevice,
            boolean forceNotify) {
        Executor executor = mCallbackExecutor;
        AudioStreamCallback callback = mAudioStreamCallback;
        if (executor != null && callback != null) {
            AudioDeviceInfo previous = mNotifiedRoutedDevice.getAndSet(routedDevice);
            if (forceNotify || !Objects.equals(previous, routedDevice)) {
                executor.execute(() -> callback.onRoutedDeviceChanged(routedDevice));
            }
        }
    }

    /**
     * Registers {@link #mRoutingChangedListener} on the current {@link #mAudioRecord}.
     *
     * <p>Does nothing if no {@link AudioStreamCallback} is set. The listener isn't called on the
     * thread of this class, and forwards the routed device to {@link #mCallbackExecutor}.
     */
    private void registerRoutingChangedListener() {
        if (mAudioStreamCallback == null || mCallbackExecutor == null) {
            return;
        }
        mAudioRecord.addOnRoutingChangedListener(mRoutingChangedListener, null);
    }

    private void unregisterRoutingChangedListener() {
        mAudioRecord.removeOnRoutingChangedListener(mRoutingChangedListener);
    }

    void notifySilenced(boolean isSilenced) {
        Executor executor = mCallbackExecutor;
        AudioStreamCallback callback = mAudioStreamCallback;
        if (executor != null && callback != null) {
            if (!Objects.equals(mNotifiedSilenceState.getAndSet(isSilenced), isSilenced)) {
                executor.execute(() -> callback.onSilenceStateChanged(isSilenced));
            }
        }
    }

    private void notifyDefaultSilencedIfNeeded() {
        Executor executor = mCallbackExecutor;
        AudioStreamCallback callback = mAudioStreamCallback;
        if (executor != null && callback != null) {
            if (mNotifiedSilenceState.compareAndSet(null, false)) {
                executor.execute(() -> callback.onSilenceStateChanged(false));
            }
        }
    }

    /**
     * Registers {@link #mAudioRecordingCallback} on the current {@link #mAudioRecord} with
     * {@link #mCallbackExecutor}, creating the callback if needed.
     *
     * <p>Does nothing below API 29, if it is already registered, or if no
     * {@link AudioStreamCallback} is set.
     */
    private void registerAudioRecordingCallback() {
        if (Build.VERSION.SDK_INT < 29) {
            return;
        }
        if (mIsAudioRecordingCallbackRegistered || mAudioStreamCallback == null
                || mCallbackExecutor == null) {
            return;
        }
        if (mAudioRecordingCallback == null) {
            mAudioRecordingCallback = new AudioRecordingApi29Callback();
        }
        Api29Impl.registerAudioRecordingCallback(mAudioRecord, mCallbackExecutor,
                mAudioRecordingCallback);
        mIsAudioRecordingCallbackRegistered = true;
    }

    /**
     * Unregisters the {@link AudioManager.AudioRecordingCallback} from the current
     * {@link AudioRecord} if it is registered. Does nothing below API 29.
     *
     * <p>The platform throws {@link IllegalArgumentException} if the callback was not registered
     * to the {@link AudioRecord}. It is caught and logged defensively so that callers can
     * continue to release the resources.
     */
    private void unregisterAudioRecordingCallback() {
        if (Build.VERSION.SDK_INT < 29) {
            return;
        }
        if (!mIsAudioRecordingCallbackRegistered || mAudioRecordingCallback == null) {
            return;
        }
        mIsAudioRecordingCallbackRegistered = false;
        try {
            Api29Impl.unregisterAudioRecordingCallback(mAudioRecord, mAudioRecordingCallback);
        } catch (IllegalArgumentException e) {
            Logger.w(TAG, "Failed to unregister AudioRecordingCallback.", e);
        }
    }

    private long generatePresentationTimeNs() {
        long presentationTimeNs = -1;
        if (!mShouldFallbackToSystemTime) {
            if (mAudioRecord.getTimestamp(mAudioTimestamp,
                    AudioTimestamp.TIMEBASE_MONOTONIC) == AudioRecord.SUCCESS) {
                presentationTimeNs = computeInterpolatedTimeNs(mSettings.getCaptureSampleRate(),
                        mTotalFramesRead, mAudioTimestamp);

                // Once timestamp difference is out of limit, fallback to system time.
                long timestampDiff = Math.abs(presentationTimeNs - System.nanoTime());
                if (timestampDiff > DIFF_LIMIT_FROM_SYSTEM_TIME_NS) {
                    mShouldFallbackToSystemTime = true;
                    presentationTimeNs = -1;
                }
            } else {
                Logger.w(TAG, "Unable to get audio timestamp");
            }
        }
        if (presentationTimeNs == -1) {
            presentationTimeNs = System.nanoTime();
        }
        return presentationTimeNs;
    }

    private void checkNotReleasedOrThrow() {
        checkState(!mIsReleased.get(), "AudioStream has been released.");
    }

    private void checkStartedOrThrow() {
        checkState(mIsStarted.get(), "AudioStream has not been started.");
    }

    @RequiresPermission(Manifest.permission.RECORD_AUDIO)
    private static @NonNull AudioRecord createAudioRecord(int bufferSizeInByte,
            @NonNull AudioSettings settings, @Nullable Context context)
            throws IllegalArgumentException {
        AudioFormat audioFormatObj = createAudioFormat(settings);
        AudioRecord.Builder audioRecordBuilder = new AudioRecord.Builder();
        if (Build.VERSION.SDK_INT >= 31 && context != null) {
            Api31Impl.setContext(audioRecordBuilder, context);
        }
        audioRecordBuilder.setAudioSource(settings.getAudioSource());
        audioRecordBuilder.setAudioFormat(audioFormatObj);
        audioRecordBuilder.setBufferSizeInBytes(bufferSizeInByte);
        Boolean privacySensitive = settings.getPrivacySensitive();
        // The privacy sensitive setting is only available from API 30, and ignored below it.
        if (privacySensitive != null && Build.VERSION.SDK_INT >= 30) {
            Api30Impl.setPrivacySensitive(audioRecordBuilder, privacySensitive);
        }
        try {
            return audioRecordBuilder.build();
        } catch (UnsupportedOperationException e) {
            throw new IllegalArgumentException(e);
        }
    }

    @NonNull
    private static AudioFormat createAudioFormat(@NonNull AudioSettings settings)
            throws IllegalArgumentException {
        return createAudioFormat(settings.getCaptureSampleRate(), settings.getChannelCount(),
                settings.getAudioFormat());
    }

    @NonNull
    private static AudioFormat createAudioFormat(int sampleRate, int channelCount,
            int audioFormat) throws IllegalArgumentException {
        return new AudioFormat.Builder()
                .setSampleRate(sampleRate)
                .setChannelMask(channelCountToChannelMask(channelCount))
                .setEncoding(audioFormat)
                .build();
    }

    private static void checkAudioRecordInitialStateOrReleaseAndThrow(
            @NonNull AudioRecord audioRecord) throws AudioStreamException {
        if (audioRecord.getState() != AudioRecord.STATE_INITIALIZED) {
            audioRecord.release();
            throw new AudioStreamException("Unable to initialize AudioRecord");
        }
    }

    /**
     * Checks if the combination of sample rate, channel count and audio format is supported.
     *
     * <p>Sample rates above 192 kHz are conservatively rejected to stay within the highest sample
     * rate documented as supported by {@link AudioFormat}.
     */
    public static boolean isSettingsSupported(int sampleRate, int channelCount, int audioFormat) {
        if (sampleRate <= 0 || sampleRate > MAX_SUPPORTED_SAMPLE_RATE_HZ || channelCount <= 0) {
            return false;
        }
        if (getMinBufferSize(sampleRate, channelCount, audioFormat) <= 0) {
            return false;
        }
        try {
            createAudioFormat(sampleRate, channelCount, audioFormat);
        } catch (IllegalArgumentException e) {
            return false;
        }
        return true;
    }

    private static int getMinBufferSize(int sampleRate, int channelCount, int audioFormat) {
        return AudioRecord.getMinBufferSize(sampleRate, channelCountToChannelConfig(channelCount),
                audioFormat);
    }

    @SuppressWarnings("WeakerAccess") /* synthetic accessor */
    @RequiresApi(29)
    class AudioRecordingApi29Callback extends AudioManager.AudioRecordingCallback {
        @Override
        public void onRecordingConfigChanged(List<AudioRecordingConfiguration> configs) {
            for (AudioRecordingConfiguration config : configs) {
                if (config.getClientAudioSessionId() == mAudioRecord.getAudioSessionId()) {
                    boolean isSilenced = Api29Impl.isClientSilenced(config);
                    notifySilenced(isSilenced);
                    break;
                }
            }
        }
    }
}
