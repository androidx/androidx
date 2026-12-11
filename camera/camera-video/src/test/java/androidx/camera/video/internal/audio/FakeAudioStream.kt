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

package androidx.camera.video.internal.audio

import android.annotation.SuppressLint
import android.media.AudioDeviceInfo
import android.media.MicrophoneDirection
import androidx.camera.testing.impl.mocks.MockConsumer
import androidx.camera.testing.impl.mocks.helpers.CallTimes
import androidx.camera.video.internal.audio.AudioStream.PacketInfo
import androidx.core.util.Preconditions.checkArgument
import java.nio.ByteBuffer
import java.util.Collections
import java.util.concurrent.Executor
import kotlin.math.min

class FakeAudioStream(
    private val audioDataProvider: (index: Int) -> AudioData,
    isSilenced: Boolean = false,
    private val exceptionOnStart: AudioStream.AudioStreamException? = null,
    private val exceptionOnStartMaxTimes: Int = Int.MAX_VALUE,
    private val readDelayMs: Long = 0,
    private val onRead: () -> Unit = {},
    /**
     * Returns whether the read of the given index fails with an [AudioStream.AudioStreamException].
     */
    private val readFailureProvider: (index: Int) -> Boolean = { false },
    /** Returns the unexpected exception thrown by the read of the given index, if any. */
    private val readRuntimeExceptionProvider: (index: Int) -> RuntimeException? = { null },
) : AudioStream {
    var isSilenced: Boolean = isSilenced
        set(value) {
            if (field != value) {
                field = value
                notifySilence()
            }
        }

    private val _audioDataList = mutableListOf<AudioData>()
    private val readByteBuffers = Collections.synchronizedList(mutableListOf<ByteBuffer>())
    private val startCalls = MockConsumer<Unit>()
    private val stopCalls = MockConsumer<Unit>()
    private val releaseCalls = MockConsumer<Unit>()
    private val readCalls = MockConsumer<Unit>()
    private val setPreferredDeviceCalls = MockConsumer<AudioDeviceInfo>()
    private val setPreferredMicrophoneDirectionCalls = MockConsumer<Int>()
    private val setPreferredMicrophoneFieldDimensionCalls = MockConsumer<Float>()
    private var bufferIndex = 0
    private var isReleased = false
    private var isStarted = false
    private var audioStreamCallback: AudioStream.AudioStreamCallback? = null
    private var callbackExecutor: Executor? = null
    private var exceptionOnStartTimes = 0

    /** The latest device set by [setPreferredDevice], or `null` if it's not set. */
    @Volatile
    var preferredDevice: AudioDeviceInfo? = null
        private set

    /** The devices set by [setPreferredDevice], in call order. */
    val preferredDeviceHistory: MutableList<AudioDeviceInfo?> =
        Collections.synchronizedList(mutableListOf())

    /** The directions set by [setPreferredMicrophoneDirection], in call order. */
    val microphoneDirectionHistory: MutableList<Int> = Collections.synchronizedList(mutableListOf())

    /** The latest direction set by [setPreferredMicrophoneDirection]. */
    @Volatile
    var preferredMicrophoneDirection: Int = MicrophoneDirection.MIC_DIRECTION_UNSPECIFIED
        private set

    /** The field dimensions set by [setPreferredMicrophoneFieldDimension], in call order. */
    val microphoneFieldDimensionHistory: MutableList<Float> =
        Collections.synchronizedList(mutableListOf())

    /** The latest field dimension set by [setPreferredMicrophoneFieldDimension]. */
    @Volatile
    var preferredMicrophoneFieldDimension: Float = 0f
        private set

    /** The preferred microphone field dimension when [start] is last called. */
    @Volatile
    var preferredMicrophoneFieldDimensionAtStart: Float = 0f
        private set

    /** The preferred microphone direction when [start] is last called. */
    @Volatile
    var preferredMicrophoneDirectionAtStart: Int = MicrophoneDirection.MIC_DIRECTION_UNSPECIFIED
        private set

    /** The preferred device when [start] is last called. */
    @Volatile
    var preferredDeviceAtStart: AudioDeviceInfo? = null
        private set

    override fun start() {
        if (isReleased) {
            throw IllegalStateException()
        }
        if (exceptionOnStart != null && exceptionOnStartTimes++ < exceptionOnStartMaxTimes) {
            throw exceptionOnStart
        }
        if (isStarted) {
            return
        }
        isStarted = true
        preferredDeviceAtStart = preferredDevice
        preferredMicrophoneDirectionAtStart = preferredMicrophoneDirection
        preferredMicrophoneFieldDimensionAtStart = preferredMicrophoneFieldDimension
        startCalls.accept(Unit)
        notifySilence()
    }

    override fun stop() {
        if (isReleased) {
            throw IllegalStateException()
        }
        if (!isStarted) {
            return
        }
        isStarted = false
        exceptionOnStartTimes = 0
        stopCalls.accept(Unit)
        readCalls.clearAcceptCalls()
    }

    override fun release() {
        if (isReleased) {
            return
        }
        isReleased = true
        releaseCalls.accept(Unit)
    }

    @SuppressLint("BanThreadSleep")
    override fun read(byteBuffer: ByteBuffer): PacketInfo {
        if (isReleased || !isStarted) {
            throw IllegalStateException()
        }
        if (readDelayMs > 0) {
            Thread.sleep(readDelayMs)
        }
        onRead()
        readRuntimeExceptionProvider.invoke(bufferIndex)?.let {
            bufferIndex++
            readCalls.accept(Unit)
            throw it
        }
        if (readFailureProvider.invoke(bufferIndex)) {
            bufferIndex++
            readCalls.accept(Unit)
            throw AudioStream.AudioStreamException("Read failure on purpose.")
        }
        val audioData = audioDataProvider.invoke(bufferIndex++)
        _audioDataList.add(audioData)
        readByteBuffers.add(byteBuffer)
        val readSizeInByte = min(audioData.byteBuffer.remaining(), byteBuffer.remaining())
        val packet = PacketInfo.of(readSizeInByte, audioData.timestampNs)
        if (packet.sizeInBytes > 0) {
            // Duplicate and limit source size to prevent BufferOverflowException.
            val sourceByteBuffer = audioData.byteBuffer.duplicate()
            sourceByteBuffer.limit(readSizeInByte)

            val originalPosition = byteBuffer.position()
            byteBuffer.put(sourceByteBuffer)
            byteBuffer.limit(byteBuffer.position())
            byteBuffer.position(originalPosition)
        }
        readCalls.accept(Unit)
        return packet
    }

    override fun setCallback(callback: AudioStream.AudioStreamCallback?, executor: Executor?) {
        checkArgument(
            callback == null || executor != null,
            "executor can't be null with non-null callback.",
        )
        audioStreamCallback = callback
        callbackExecutor = executor
        notifySilence()
    }

    override fun setPreferredDevice(device: AudioDeviceInfo?) {
        preferredDevice = device
        preferredDeviceHistory.add(device)
        setPreferredDeviceCalls.accept(device)
    }

    /** Called by [setPreferredMicrophoneDirection] before it records the direction. */
    @Volatile var onSetPreferredMicrophoneDirection: (() -> Unit)? = null

    override fun setPreferredMicrophoneDirection(direction: Int) {
        onSetPreferredMicrophoneDirection?.invoke()
        preferredMicrophoneDirection = direction
        microphoneDirectionHistory.add(direction)
        setPreferredMicrophoneDirectionCalls.accept(direction)
    }

    override fun setPreferredMicrophoneFieldDimension(zoom: Float) {
        preferredMicrophoneFieldDimension = zoom
        microphoneFieldDimensionHistory.add(zoom)
        setPreferredMicrophoneFieldDimensionCalls.accept(zoom)
    }

    /** Notifies the callback that the stream is routed to [routedDevice]. */
    fun notifyRoutedDevice(routedDevice: AudioDeviceInfo?) {
        callbackExecutor?.execute { audioStreamCallback?.onRoutedDeviceChanged(routedDevice) }
    }

    fun getAudioDataList(): List<AudioData> {
        return _audioDataList
    }

    /** Returns the destination buffers passed to [read], in call order. */
    fun getReadByteBuffers(): List<ByteBuffer> {
        synchronized(readByteBuffers) {
            return readByteBuffers.toList()
        }
    }

    fun verifyStartCall(
        callTimes: CallTimes,
        timeoutMs: Long = MockConsumer.NO_TIMEOUT,
        inOder: Boolean = false,
    ) = startCalls.verifyAcceptCall(Unit::class.java, inOder, timeoutMs, callTimes)

    fun verifyStopCall(
        callTimes: CallTimes,
        timeoutMs: Long = MockConsumer.NO_TIMEOUT,
        inOder: Boolean = false,
    ) = stopCalls.verifyAcceptCall(Unit::class.java, inOder, timeoutMs, callTimes)

    fun verifyReleaseCall(
        callTimes: CallTimes,
        timeoutMs: Long = MockConsumer.NO_TIMEOUT,
        inOder: Boolean = false,
    ) = releaseCalls.verifyAcceptCall(Unit::class.java, inOder, timeoutMs, callTimes)

    fun verifySetPreferredDeviceCall(
        callTimes: CallTimes,
        timeoutMs: Long = MockConsumer.NO_TIMEOUT,
        inOder: Boolean = false,
    ) =
        setPreferredDeviceCalls.verifyAcceptCall(
            AudioDeviceInfo::class.java,
            inOder,
            timeoutMs,
            callTimes,
        )

    fun verifySetPreferredMicrophoneDirectionCall(
        callTimes: CallTimes,
        timeoutMs: Long = MockConsumer.NO_TIMEOUT,
        inOder: Boolean = false,
    ) =
        setPreferredMicrophoneDirectionCalls.verifyAcceptCall(
            Int::class.javaObjectType,
            inOder,
            timeoutMs,
            callTimes,
        )

    fun verifySetPreferredMicrophoneFieldDimensionCall(
        callTimes: CallTimes,
        timeoutMs: Long = MockConsumer.NO_TIMEOUT,
        inOder: Boolean = false,
    ) =
        setPreferredMicrophoneFieldDimensionCalls.verifyAcceptCall(
            Float::class.javaObjectType,
            inOder,
            timeoutMs,
            callTimes,
        )

    fun verifyReadCall(
        callTimes: CallTimes,
        timeoutMs: Long = MockConsumer.NO_TIMEOUT,
        inOder: Boolean = false,
    ) = readCalls.verifyAcceptCall(Unit::class.java, inOder, timeoutMs, callTimes)

    private fun notifySilence() {
        if (!isStarted || isReleased) {
            return
        }
        callbackExecutor?.execute { audioStreamCallback?.onSilenceStateChanged(isSilenced) }
    }

    data class AudioData(val byteBuffer: ByteBuffer, val timestampNs: Long)
}
