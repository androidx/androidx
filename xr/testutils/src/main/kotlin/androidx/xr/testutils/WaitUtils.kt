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

@file:JvmName("WaitUtils")

package androidx.xr.testutils

import android.os.Looper
import androidx.test.platform.app.InstrumentationRegistry
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/**
 * Default timeout applied by [waitUntil], [waitUntilNotNull], and [XrSessionRule.captureToBitmap].
 */
internal val DEFAULT_WAIT_TIMEOUT = 5.seconds

/**
 * Default polling interval used by [waitUntil] and [waitUntilNotNull] on the instrumentation
 * thread.
 */
private val DEFAULT_POLL_INTERVAL = 50.milliseconds

/**
 * Internal polling helper that polls [probe] serially on the instrumentation thread, syncing with
 * the main thread between attempts, until [probe] returns a non-null value of type [T] or [timeout]
 * elapses.
 *
 * Used by [waitUntilNotNull] and internal scene-capture helpers that attach custom timeout
 * diagnostics.
 *
 * Must be called from the instrumentation thread, not the Android main thread.
 *
 * @param timeout maximum duration to poll before returning `null`
 * @param pollInterval delay between polling attempts
 * @param probe callback evaluated on the instrumentation thread until it returns non-null
 * @return the first non-null value returned by [probe], or `null` if [timeout] elapses
 * @throws IllegalArgumentException if [timeout] or [pollInterval] is negative
 * @throws IllegalStateException if called from the main thread or if [probe] returns a [Boolean]
 */
internal fun <T : Any> waitUntilOrNull(
    timeout: Duration = DEFAULT_WAIT_TIMEOUT,
    pollInterval: Duration = DEFAULT_POLL_INTERVAL,
    probe: () -> T?,
): T? {
    require(!timeout.isNegative()) { "timeout must be non-negative, was $timeout" }
    require(!pollInterval.isNegative()) { "pollInterval must be non-negative, was $pollInterval" }
    check(Looper.myLooper() != Looper.getMainLooper()) {
        "Polling wait helpers must be called from the instrumentation thread, not the main thread."
    }
    val start = TimeSource.Monotonic.markNow()
    while (true) {
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
        val result = probe()
        check(result !is Boolean) {
            "Value probe cannot return Boolean; use waitUntil for boolean conditions."
        }
        if (result != null) {
            return result
        }
        if (start.elapsedNow() >= timeout) {
            return null
        }
        CountDownLatch(1).await(pollInterval.inWholeNanoseconds, TimeUnit.NANOSECONDS)
    }
}

/**
 * Polls [probe] serially on the instrumentation thread, syncing with the main thread between
 * attempts, until [probe] returns a non-null value of type [T] or [timeout] elapses.
 *
 * Must be called from the instrumentation thread, not the Android main thread.
 *
 * @param description human-readable value description included in timeout errors
 * @param timeout maximum duration to poll before throwing [AssertionError]
 * @param pollInterval delay between polling attempts
 * @param probe callback evaluated on the instrumentation thread until it returns non-null
 * @return the first non-null value returned by [probe]
 * @throws IllegalArgumentException if [timeout] or [pollInterval] is negative
 * @throws IllegalStateException if called from the main thread or if [probe] returns a [Boolean]
 * @throws AssertionError if [probe] does not return a non-null value within [timeout]
 */
@JvmOverloads
public fun <T : Any> waitUntilNotNull(
    description: String = "non-null value",
    timeout: Duration = DEFAULT_WAIT_TIMEOUT,
    pollInterval: Duration = DEFAULT_POLL_INTERVAL,
    probe: () -> T?,
): T =
    waitUntilOrNull(timeout = timeout, pollInterval = pollInterval, probe = probe)
        ?: throw AssertionError("Timed out after $timeout waiting for $description.")

/**
 * Polls [condition] serially on the instrumentation thread, syncing with the main thread between
 * attempts, until [condition] returns `true` or [timeout] elapses.
 *
 * Must be called from the instrumentation thread, not the Android main thread.
 *
 * @param description human-readable condition description included in timeout errors
 * @param timeout maximum duration to poll before throwing [AssertionError]
 * @param pollInterval delay between polling attempts
 * @param condition predicate evaluated on the instrumentation thread
 * @throws IllegalArgumentException if [timeout] or [pollInterval] is negative
 * @throws IllegalStateException if called from the main thread
 * @throws AssertionError if [condition] does not return `true` within [timeout]
 */
@JvmOverloads
public fun waitUntil(
    description: String = "condition",
    timeout: Duration = DEFAULT_WAIT_TIMEOUT,
    pollInterval: Duration = DEFAULT_POLL_INTERVAL,
    condition: () -> Boolean,
) {
    waitUntilNotNull(
        description = description,
        timeout = timeout,
        pollInterval = pollInterval,
    ) {
        if (condition()) Unit else null
    }
}
