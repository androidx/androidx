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

import static androidx.camera.video.internal.audio.AudioUtils.frameCountToDurationNs;
import static androidx.camera.video.internal.audio.AudioUtils.sizeToFrameCount;
import static androidx.core.util.Preconditions.checkArgument;
import static androidx.core.util.Preconditions.checkState;

import android.media.AudioDeviceInfo;

import androidx.annotation.GuardedBy;
import androidx.camera.core.Logger;
import androidx.camera.core.impl.annotation.ExecutedBy;
import androidx.camera.core.impl.utils.executor.CameraXExecutors;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.nio.ByteBuffer;
import java.util.Queue;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.FutureTask;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RunnableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * The class implements a buffered AudioStream.
 *
 * <p>A BufferedAudioStream adds functionality to another AudioStream, the ability to buffer the
 * input audio data and to decouple audio data producing with consuming. When the
 * BufferedAudioStream is created, an internal buffer queue is created. The queue's size is limited
 * to prevent memory from being overused. When the queue's size exceeds the limit, the oldest
 * cached data will be discarded.
 *
 * <p>This class is not thread safe, it should be used on the same thread.
 */
public class BufferedAudioStream implements AudioStream {

    private static final String TAG = "BufferedAudioStream";
    private static final int DEFAULT_BUFFER_SIZE_IN_FRAME = 1024;
    private static final int DEFAULT_QUEUE_SIZE = 500;
    private static final int DATA_WAITING_TIME_MILLIS = 100;
    // An audio stream that keeps reading no data, for at least this number of consecutive reads
    // and this duration, is treated as failed, to avoid continuously reading an audio stream that
    // doesn't provide data. Both are required so that a short burst of empty reads doesn't fail
    // the audio stream.
    private static final int MAX_CONSECUTIVE_EMPTY_READS = 100;
    private static final long MAX_EMPTY_READ_DURATION_NS = TimeUnit.SECONDS.toNanos(1);
    // Only 2-3 buffers are in flight in steady state, and the pool never preallocates. After a
    // consumer stall, up to 16 drained buffers are kept until stop(), so later stalls of ~160 ms
    // with ~10 ms chunks (~340 ms with 4 KB chunks at 48 kHz stereo) need no new allocations.
    private static final int MAX_POOLED_BUFFER_COUNT = 16;

    private final AtomicBoolean mIsStarted = new AtomicBoolean(false);
    private final AtomicBoolean mIsReleased = new AtomicBoolean(false);
    // The latest field dimension to apply, or null if no task to apply it is scheduled.
    private final AtomicReference<Float> mPendingMicrophoneFieldDimension =
            new AtomicReference<>(null);
    private final BlockingQueue<AudioData> mAudioDataQueue = new LinkedBlockingQueue<>();
    // Buffers that have been fully consumed and can be reused by the producer. It is accessed by
    // both the producer and the consumer threads.
    private final Queue<ByteBuffer> mBufferPool =
            new ArrayBlockingQueue<>(MAX_POOLED_BUFFER_COUNT);
    private final Executor mProducerExecutor = CameraXExecutors.newSequentialExecutor(
            CameraXExecutors.audioExecutor());
    private final Object mLock = new Object();
    @GuardedBy("mLock")
    private @Nullable AudioData mAudioDataNotFullyRead = null;
    // The collection buffer size. It is written by the read() caller and read by the producer,
    // so it is volatile. The producer reads it once per collection.
    private volatile int mBufferSize;
    // The exception of a failed read of the underlying audio stream, which stops the audio data
    // collection. It is written by the producer and thrown to the read() caller once the queued
    // audio data is consumed.
    private volatile @Nullable AudioStreamException mReadException;

    //                      Members only accessed on mProducerExecutor                            //
    private final AudioStream mAudioStream;
    private final int mBytesPerFrame;
    private final int mSampleRate;
    private final int mQueueMaxSize;
    private final AtomicBoolean mIsCollectingAudioData = new AtomicBoolean(false);
    private int mConsecutiveEmptyReadCount = 0;
    private long mFirstEmptyReadTimeNs = 0;
    // Reused to avoid allocating a new method reference for every audio chunk.
    private final Runnable mCollectAudioDataRunnable = this::collectAudioData;

    public BufferedAudioStream(@NonNull AudioStream audioStream,
            @NonNull AudioSettings audioSettings) {
        mAudioStream = audioStream;
        mBytesPerFrame = audioSettings.getBytesPerFrame();
        mSampleRate = audioSettings.getCaptureSampleRate();

        checkArgument(mBytesPerFrame > 0L, "mBytesPerFrame must be greater than 0.");
        checkArgument(mSampleRate > 0L, "mSampleRate must be greater than 0.");

        mQueueMaxSize = DEFAULT_QUEUE_SIZE;
        mBufferSize = DEFAULT_BUFFER_SIZE_IN_FRAME * mBytesPerFrame;
    }

    @Override
    public void start() throws AudioStreamException, IllegalStateException {
        checkNotReleasedOrThrow();
        if (mIsStarted.getAndSet(true)) {
            return;
        }

        // Start internal audio data collection.
        RunnableFuture<Void> startTask = new FutureTask<>(() -> {
            try {
                mReadException = null;
                mConsecutiveEmptyReadCount = 0;
                mAudioStream.start();
                startCollectingAudioData();
            } catch (AudioStreamException e) {
                throw new RuntimeException(e);
            }
        }, null);
        mProducerExecutor.execute(startTask);

        // Wait for the internal audio stream to start.
        try {
            startTask.get();
        } catch (InterruptedException | ExecutionException e) {
            mIsStarted.set(false);
            throw new AudioStreamException(e);
        }
    }

    @Override
    public void stop() throws IllegalStateException {
        checkNotReleasedOrThrow();
        if (!mIsStarted.getAndSet(false)) {
            return;
        }

        // Stop internal audio data collection.
        mProducerExecutor.execute(() -> {
            mIsCollectingAudioData.set(false);
            mAudioStream.stop();
            mAudioDataQueue.clear();
            synchronized (mLock) {
                mAudioDataNotFullyRead = null;
            }
            mBufferPool.clear();
        });
    }

    @Override
    public void release() {
        if (mIsReleased.getAndSet(true)) {
            return;
        }

        mProducerExecutor.execute(() -> {
            mIsCollectingAudioData.set(false);
            mAudioStream.release();
            mAudioDataQueue.clear();
            synchronized (mLock) {
                mAudioDataNotFullyRead = null;
            }
            mBufferPool.clear();
        });
    }

    @Override
    public @NonNull PacketInfo read(@NonNull ByteBuffer byteBuffer) throws AudioStreamException {
        checkNotReleasedOrThrow();
        checkStartedOrThrow();

        // Match collection buffer size and read buffer size to improve read efficiency.
        updateCollectionBufferSize(byteBuffer.remaining());

        AudioData audioData;
        synchronized (mLock) {
            audioData = mAudioDataNotFullyRead;
            mAudioDataNotFullyRead = null;
        }

        if (audioData == null) {
            while (mIsStarted.get() && !mIsReleased.get()) {
                try {
                    // Throw the read failure once all the collected audio data is consumed, since
                    // no more audio data will be collected. The failure is set after the last
                    // audio data is queued, so the queue is checked again after reading it.
                    AudioStreamException readException = mReadException;
                    if (readException != null) {
                        audioData = mAudioDataQueue.poll();
                        if (audioData != null) {
                            break;
                        }
                        throw readException;
                    }
                    audioData = mAudioDataQueue.poll(DATA_WAITING_TIME_MILLIS,
                            TimeUnit.MILLISECONDS);
                    if (audioData != null) {
                        break;
                    }
                } catch (InterruptedException e) {
                    Logger.w(TAG, "Interruption while waiting for audio data", e);
                    return PacketInfo.of(0, 0);
                }
            }
        }

        if (audioData == null) {
            return PacketInfo.of(0, 0);
        }

        PacketInfo packetInfo = audioData.read(byteBuffer);

        if (audioData.getRemainingBufferSizeInBytes() > 0) {
            synchronized (mLock) {
                mAudioDataNotFullyRead = audioData;
            }
        } else {
            // The data has been fully copied to the destination, so the buffer can be reused.
            recycleBuffer(audioData);
        }

        return packetInfo;
    }

    @Override
    public void setCallback(@Nullable AudioStreamCallback callback, @Nullable Executor executor) {
        checkState(!mIsStarted.get(), "AudioStream can not be started when setCallback.");
        checkNotReleasedOrThrow();
        checkArgument(callback == null || executor != null,
                "executor can't be null with non-null callback.");

        mProducerExecutor.execute(() -> mAudioStream.setCallback(callback, executor));
    }

    @Override
    public void setPreferredDevice(@Nullable AudioDeviceInfo device) {
        checkNotReleasedOrThrow();

        mProducerExecutor.execute(() -> {
            if (!mIsReleased.get()) {
                mAudioStream.setPreferredDevice(device);
            }
        });
    }

    @Override
    public void setPreferredMicrophoneDirection(int direction) {
        checkNotReleasedOrThrow();

        mProducerExecutor.execute(() -> {
            if (!mIsReleased.get()) {
                mAudioStream.setPreferredMicrophoneDirection(direction);
            }
        });
    }

    @Override
    public void setPreferredMicrophoneFieldDimension(float zoom) {
        checkNotReleasedOrThrow();
        checkArgument(zoom >= -1f && zoom <= 1f, "zoom " + zoom + " is not in the range [-1, 1].");

        // The field dimension may be updated frequently, e.g. along with a zoom gesture. Only the
        // latest value is applied, so that the updates don't flood the producer executor between
        // the audio data collections. The value is applied in place of the first pending update,
        // which is fine since it is independent of the other operations.
        if (mPendingMicrophoneFieldDimension.getAndSet(zoom) != null) {
            return;
        }
        mProducerExecutor.execute(() -> {
            Float latestZoom = mPendingMicrophoneFieldDimension.getAndSet(null);
            if (latestZoom != null && !mIsReleased.get()) {
                mAudioStream.setPreferredMicrophoneFieldDimension(latestZoom);
            }
        });
    }

    private void checkNotReleasedOrThrow() {
        checkState(!mIsReleased.get(), "AudioStream has been released.");
    }

    private void checkStartedOrThrow() {
        checkState(mIsStarted.get(), "AudioStream has not been started.");
    }

    private void updateCollectionBufferSize(int bufferSize) {
        // Ensure buffer size is multiple of the frame size.
        int newBufferSize = bufferSize / mBytesPerFrame * mBytesPerFrame;
        if (newBufferSize <= 0) {
            // The destination can't hold a frame. Keep the current size, since collecting audio
            // into an empty buffer would never read any data.
            return;
        }
        int originalBufferSize = mBufferSize;
        if (originalBufferSize == newBufferSize) {
            return;
        }
        mBufferSize = newBufferSize;
        Logger.d(TAG, "Update buffer size from " + originalBufferSize + " to " + newBufferSize);
    }

    @ExecutedBy("mProducerExecutor")
    private void startCollectingAudioData() {
        if (mIsCollectingAudioData.getAndSet(true)) {
            return;
        }

        collectAudioData();
    }

    @ExecutedBy("mProducerExecutor")
    private void collectAudioData() {
        if (!mIsCollectingAudioData.get()) {
            return;
        }

        // Read audio data.
        ByteBuffer byteBuffer = acquireBuffer();
        AudioData audioData = null;
        try {
            PacketInfo packetInfo = mAudioStream.read(byteBuffer);
            if (packetInfo.getSizeInBytes() > 0) {
                audioData = new AudioData(byteBuffer, packetInfo, mBytesPerFrame, mSampleRate);
            }
        } catch (AudioStreamException | RuntimeException e) {
            // The read failed, e.g. the AudioRecord became invalid and couldn't be restored. Stop
            // collecting audio data and report the failure to the read() caller. An unexpected
            // exception is reported as a read failure too, since it would otherwise end the audio
            // data collection while the read() caller keeps waiting for audio data.
            if (e instanceof AudioStreamException) {
                Logger.w(TAG, "Failed to read audio data from the audio stream.", e);
            } else {
                Logger.e(TAG, "Unexpected error when reading the audio stream.", e);
            }
            mBufferPool.offer(byteBuffer);
            stopCollectingAudioDataWithFailure(e instanceof AudioStreamException
                    ? (AudioStreamException) e : new AudioStreamException(e));
            return;
        }
        if (audioData != null) {
            mConsecutiveEmptyReadCount = 0;

            // Push audio data to the queue.
            if (!mAudioDataQueue.offer(audioData)) {
                Logger.w(TAG, "Failed to offer audio data to queue.");
            }

            // Pop audio data when the queue size exceeds the limit.
            while (mAudioDataQueue.size() > mQueueMaxSize) {
                recycleBuffer(mAudioDataQueue.poll());
                Logger.w(TAG, "Drop audio data due to full of queue.");
            }
        } else {
            // No data is read, e.g. the AudioRecord returned no data. Reuse the buffer for the
            // next read.
            mBufferPool.offer(byteBuffer);
            long nowNs = System.nanoTime();
            if (mConsecutiveEmptyReadCount++ == 0) {
                mFirstEmptyReadTimeNs = nowNs;
            }
            if (mConsecutiveEmptyReadCount >= MAX_CONSECUTIVE_EMPTY_READS
                    && nowNs - mFirstEmptyReadTimeNs >= MAX_EMPTY_READ_DURATION_NS) {
                AudioStreamException e = new AudioStreamException(
                        "No audio data is read in " + mConsecutiveEmptyReadCount
                                + " consecutive reads.");
                Logger.w(TAG, "Failed to read audio data from the audio stream.", e);
                stopCollectingAudioDataWithFailure(e);
                return;
            }
        }

        // Start next data collection.
        if (mIsCollectingAudioData.get()) {
            mProducerExecutor.execute(mCollectAudioDataRunnable);
        }
    }

    /**
     * Stops collecting audio data and stores the failure, which is thrown to the read() caller
     * once the collected audio data is consumed.
     */
    @ExecutedBy("mProducerExecutor")
    private void stopCollectingAudioDataWithFailure(@NonNull AudioStreamException e) {
        mIsCollectingAudioData.set(false);
        mReadException = e;
    }

    /**
     * Returns a buffer with a capacity of exactly the current {@link #mBufferSize}, reusing a
     * pooled buffer when possible.
     *
     * <p>The capacity must match exactly because the underlying {@link AudioStream} may write up
     * to the buffer's capacity regardless of its position and limit.
     */
    @ExecutedBy("mProducerExecutor")
    private @NonNull ByteBuffer acquireBuffer() {
        // Read the volatile once so the capacity check and the allocation use the same size.
        int bufferSize = mBufferSize;
        ByteBuffer byteBuffer;
        // Buffers of the previous size can still be recycled into the pool after mBufferSize
        // changes. Drop them instead of reusing them, since the capacity must match exactly. Fall
        // back to allocating a new buffer if the pool is empty or has no buffer of the right size.
        while ((byteBuffer = mBufferPool.poll()) != null) {
            if (byteBuffer.capacity() == bufferSize) {
                byteBuffer.clear();
                return byteBuffer;
            }
        }
        return ByteBuffer.allocateDirect(bufferSize);
    }

    /**
     * Returns the buffer of the given audio data to the pool. The buffer is dropped if the pool is
     * full.
     *
     * <p>The caller must guarantee that the audio data is no longer referenced or read.
     */
    private void recycleBuffer(@Nullable AudioData audioData) {
        if (audioData != null) {
            mBufferPool.offer(audioData.mByteBuffer);
        }
    }

    private static class AudioData {

        private final int mBytesPerFrame;
        private final int mSampleRate;
        private final ByteBuffer mByteBuffer;
        private long mTimestampNs;

        AudioData(@NonNull ByteBuffer byteBuffer, @NonNull PacketInfo packetInfo,
                int bytesPerFrame, int sampleRate) {
            // Make the buffer ready for reading.
            byteBuffer.rewind();

            // Check if byte buffer match with packet info.
            int bufferSize = byteBuffer.limit() - byteBuffer.position();
            if (bufferSize != packetInfo.getSizeInBytes()) {
                throw new IllegalStateException(
                        "Byte buffer size is not match with packet info: " + bufferSize + " != "
                                + packetInfo.getSizeInBytes());
            }

            mBytesPerFrame = bytesPerFrame;
            mSampleRate = sampleRate;
            mByteBuffer = byteBuffer;
            mTimestampNs = packetInfo.getTimestampNs();
        }

        public int getRemainingBufferSizeInBytes() {
            return mByteBuffer.remaining();
        }

        public PacketInfo read(@NonNull ByteBuffer byteBuffer) {
            long timestampNs = mTimestampNs;

            // Check the read size, read data and handle timestamp for the remaining data.
            int readSizeInBytes;
            int originalSourcePosition = mByteBuffer.position();
            int originalDestinationPosition = byteBuffer.position();
            if (mByteBuffer.remaining() > byteBuffer.remaining()) {
                readSizeInBytes = byteBuffer.remaining();

                // Update the next timestamp to the start of the unread part.
                long readFrames = sizeToFrameCount(readSizeInBytes, mBytesPerFrame);
                long readDurationNs = frameCountToDurationNs(readFrames, mSampleRate);
                mTimestampNs += readDurationNs;

                // Use the duplicated byte buffer to put data into the destination to limit the
                // read size and to not corrupt the source.
                ByteBuffer duplicatedByteBuffer = mByteBuffer.duplicate();
                duplicatedByteBuffer.position(originalSourcePosition)
                        .limit(originalSourcePosition + readSizeInBytes);
                byteBuffer.put(duplicatedByteBuffer)
                        .limit(originalDestinationPosition + readSizeInBytes)
                        .position(originalDestinationPosition);

            } else {
                readSizeInBytes = mByteBuffer.remaining();

                // Put data into byte buffer.
                byteBuffer.put(mByteBuffer)
                        .limit(originalDestinationPosition + readSizeInBytes)
                        .position(originalDestinationPosition);
            }

            // Point to the start of the unread part.
            mByteBuffer.position(originalSourcePosition + readSizeInBytes);

            return PacketInfo.of(readSizeInBytes, timestampNs);
        }
    }
}
