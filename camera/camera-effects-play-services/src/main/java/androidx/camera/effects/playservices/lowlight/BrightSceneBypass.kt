/*
 * Copyright 2026 The Android Open Source Project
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

package androidx.camera.effects.playservices.lowlight

import android.hardware.camera2.TotalCaptureResult
import androidx.annotation.WorkerThread
import androidx.camera.core.Logger

/**
 * Coordinates bright-scene passthrough bypass and 5 Hz probe/metadata pairing for
 * [LowLightBoostFrameRouter].
 *
 * When a session's boost strength stays below [BRIGHT_BYPASS_BOOST_STRENGTH_THRESHOLD] for at least
 * [BRIGHT_BYPASS_ENTER_DELAY_MS] while showing boosted frames and timestamps share a clock domain
 * with capture metadata, [BrightSceneBypass] enters bypass so downstream rendering uses 1-pass
 * passthrough while the session continues receiving a 5 Hz probe stream with matched capture
 * results.
 *
 * **Threading:** confined to the GL thread alongside [LowLightBoostFrameRouter].
 */
@WorkerThread
internal class BrightSceneBypass {
    internal var isActive: Boolean = false
        private set

    private var brightSceneStartTimeMs = NO_TIME_MS
    private var lastBrightProbeTimeMs = NO_TIME_MS
    private var lastForwardedCaptureTimestampUs = NO_TIMESTAMP_US
    private var consecutiveUnansweredProbes = 0
    private var consecutiveUnmatchedProbeMetadata = 0
    private var bypassSuspendedForSession = false
    private var hasConfirmedTimestampMatch = false
    private val recentInputTimestampsUs = ArrayDeque<Long>()
    private val recentCaptureTimestampsUs = ArrayDeque<Long>()
    private val bufferedCaptureResults = ArrayDeque<Pair<Long, TotalCaptureResult>>()
    private val pendingProbeTimestampsUs = ArrayDeque<Long>()

    /** Resets clock-domain confirmation and bypass state for a new camera stream. */
    fun resetForNewStream() {
        hasConfirmedTimestampMatch = false
        recentInputTimestampsUs.clear()
        recentCaptureTimestampsUs.clear()
        exit()
    }

    /** Clears per-session bypass suspension and exits bypass when the active session releases. */
    fun onSessionReleased() {
        bypassSuspendedForSession = false
        exit()
    }

    /** Records an incoming camera frame timestamp and returns it in microseconds. */
    fun recordInputTimestamp(timestampNs: Long): Long {
        val frameTsUs = toTimestampUs(timestampNs)
        recordForClockMatch(frameTsUs, recentInputTimestampsUs, recentCaptureTimestampsUs)
        return frameTsUs
    }

    /**
     * Evaluates a capture metadata [result] with [sensorTimestampNs]. Returns the
     * [TotalCaptureResult] that should be forwarded to the session immediately, or null if buffered
     * for 5 Hz probe pairing during bypass.
     */
    fun onCaptureResult(
        sensorTimestampNs: Long?,
        result: TotalCaptureResult,
        boostStrength: Float?,
    ): TotalCaptureResult? {
        val tsUs = sensorTimestampNs?.let(::toTimestampUs)
        if (tsUs == null || tsUs <= 0L) {
            resetForNewStream()
            return result
        }
        recordForClockMatch(tsUs, recentCaptureTimestampsUs, recentInputTimestampsUs)
        if (isActive && !isEligible(boostStrength)) {
            exit()
        }
        if (!isActive) {
            lastForwardedCaptureTimestampUs = tsUs
            return result
        }
        if (pendingProbeTimestampsUs.remove(tsUs)) {
            consecutiveUnmatchedProbeMetadata = 0
            return result
        }
        bufferedCaptureResults.addBounded(tsUs to result, MAX_TRACKED_TIMESTAMPS)
        return null
    }

    /**
     * Re-evaluates whether bright-scene bypass should start or remain active for the current frame.
     */
    fun shouldBypass(
        nowMs: Long,
        isShowingBoostedFrames: Boolean,
        boostStrength: Float?,
    ): Boolean {
        if (
            !hasConfirmedTimestampMatch || bypassSuspendedForSession || !isEligible(boostStrength)
        ) {
            exit()
            return false
        }
        if (isActive) {
            val probesUnanswered = consecutiveUnansweredProbes >= MAX_UNANSWERED_BYPASS_PROBES
            val metadataUnmatched =
                consecutiveUnmatchedProbeMetadata >= MAX_UNANSWERED_BYPASS_PROBES
            if (isProbeDue(nowMs) && (probesUnanswered || metadataUnmatched)) {
                Logger.w(
                    TAG,
                    "Low Light Boost bypass fallback " +
                        "(unansweredProbes=$consecutiveUnansweredProbes, " +
                        "unmatchedMetadata=$consecutiveUnmatchedProbeMetadata); restoring " +
                        "full-rate frames for this session",
                )
                bypassSuspendedForSession = true
                exit()
                return false
            }
            return true
        }
        if (!isShowingBoostedFrames) {
            brightSceneStartTimeMs = NO_TIME_MS
            return false
        }
        if (brightSceneStartTimeMs == NO_TIME_MS) {
            brightSceneStartTimeMs = nowMs
            return false
        }
        if (nowMs - brightSceneStartTimeMs < BRIGHT_BYPASS_ENTER_DELAY_MS) {
            return false
        }
        isActive = true
        lastBrightProbeTimeMs = NO_TIME_MS
        consecutiveUnansweredProbes = 0
        consecutiveUnmatchedProbeMetadata = 0
        Logger.d(TAG, "Entering bright-scene passthrough bypass (5 Hz probe)")
        return true
    }

    /** Returns true if a 5 Hz probe frame should be sent to the session at [nowMs]. */
    fun shouldSendProbe(nowMs: Long): Boolean = isProbeDue(nowMs)

    /**
     * Records that a 5 Hz probe with [frameTsUs] was sent at [nowMs], returning any
     * already-buffered matching [TotalCaptureResult] for immediate forwarding or queuing
     * [frameTsUs] for late delivery.
     */
    fun onProbeSent(nowMs: Long, frameTsUs: Long): TotalCaptureResult? {
        lastBrightProbeTimeMs = nowMs
        consecutiveUnansweredProbes++
        val matchedResult = consumeBufferedCaptureResult(frameTsUs)
        val alreadyForwarded = frameTsUs > 0L && frameTsUs == lastForwardedCaptureTimestampUs
        lastForwardedCaptureTimestampUs = NO_TIMESTAMP_US
        if (matchedResult != null || alreadyForwarded) {
            consecutiveUnmatchedProbeMetadata = 0
        } else {
            consecutiveUnmatchedProbeMetadata++
            if (frameTsUs > 0L) {
                pendingProbeTimestampsUs.addBounded(frameTsUs, MAX_PENDING_PROBES)
            }
        }
        return matchedResult
    }

    /** Resets unanswered-probe tracking when a boosted frame arrives from the active session. */
    fun onBoostedOutputReceived() {
        consecutiveUnansweredProbes = 0
    }

    /** Exits bright-scene bypass and resets transient bypass and metadata-pairing buffers. */
    fun exit() {
        if (isActive) {
            Logger.d(TAG, "Exiting bright-scene passthrough bypass")
        }
        isActive = false
        brightSceneStartTimeMs = NO_TIME_MS
        lastBrightProbeTimeMs = NO_TIME_MS
        lastForwardedCaptureTimestampUs = NO_TIMESTAMP_US
        consecutiveUnansweredProbes = 0
        consecutiveUnmatchedProbeMetadata = 0
        pendingProbeTimestampsUs.clear()
        bufferedCaptureResults.clear()
    }

    private fun isProbeDue(nowMs: Long): Boolean =
        lastBrightProbeTimeMs == NO_TIME_MS ||
            nowMs - lastBrightProbeTimeMs >= BRIGHT_PROBE_INTERVAL_MS

    private fun recordForClockMatch(
        tsUs: Long,
        own: ArrayDeque<Long>,
        other: ArrayDeque<Long>,
    ) {
        if (hasConfirmedTimestampMatch || tsUs <= 0L) {
            return
        }
        if (tsUs in other) {
            hasConfirmedTimestampMatch = true
            recentInputTimestampsUs.clear()
            recentCaptureTimestampsUs.clear()
        } else {
            own.addBounded(tsUs, MAX_TRACKED_TIMESTAMPS)
        }
    }

    private fun isEligible(boostStrength: Float?): Boolean {
        val boost = boostStrength ?: return false
        return !boost.isNaN() && boost < BRIGHT_BYPASS_BOOST_STRENGTH_THRESHOLD
    }

    private fun consumeBufferedCaptureResult(frameTsUs: Long): TotalCaptureResult? {
        while (
            bufferedCaptureResults.isNotEmpty() && bufferedCaptureResults.first().first < frameTsUs
        ) {
            bufferedCaptureResults.removeFirst()
        }
        return if (bufferedCaptureResults.firstOrNull()?.first == frameTsUs) {
            bufferedCaptureResults.removeFirst().second
        } else {
            null
        }
    }

    // Compared in µs because floor division truncates sub-µs digits between
    // SurfaceTexture.getTimestamp() and SENSOR_TIMESTAMP; both use the sensor clock unless a
    // timestamp base override applies, in which case no match is confirmed and bypass stays off.
    private fun toTimestampUs(timestampNs: Long): Long = timestampNs / 1000L

    private fun <T> ArrayDeque<T>.addBounded(value: T, maxSize: Int) {
        if (size >= maxSize) {
            removeFirst()
        }
        addLast(value)
    }

    private companion object {
        private const val TAG = "LlbFrameRouter"

        /** Unset sentinel for [brightSceneStartTimeMs] and [lastBrightProbeTimeMs]. */
        private const val NO_TIME_MS = -1L

        /** Unset sentinel for microsecond capture timestamp tracking. */
        private const val NO_TIMESTAMP_US = -1L

        /** Boost strength threshold below which enhancement is negligible and can be bypassed. */
        private const val BRIGHT_BYPASS_BOOST_STRENGTH_THRESHOLD = 0.05f

        /** Sustained duration below [BRIGHT_BYPASS_BOOST_STRENGTH_THRESHOLD] before bypassing. */
        private const val BRIGHT_BYPASS_ENTER_DELAY_MS = 1000L

        /** Interval between probe frames sent to Play Services during bright-scene bypass. */
        private const val BRIGHT_PROBE_INTERVAL_MS = 200L

        /**
         * Consecutive unanswered or metadata-unmatched 5 Hz probes (~1.2s) before falling back to
         * full-rate feeding for the active session, leaving headroom before the 3000ms dead-session
         * watchdog fires.
         */
        private const val MAX_UNANSWERED_BYPASS_PROBES = 6

        private const val MAX_TRACKED_TIMESTAMPS = 16
        private const val MAX_PENDING_PROBES = 4
    }
}
