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

package androidx.compose.ui.test

import android.os.Handler
import android.os.Looper
import androidx.test.platform.app.InstrumentationRegistry
import java.util.concurrent.ExecutionException
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlin.math.min

/**
 * Runs the given action on the UI thread.
 *
 * This method is blocking until the action is complete.
 *
 * @throws Throwable Any exception that is thrown on the UI thread during execution of [action]. The
 *   thrown exception contains a suppressed [ExecutionException] that contains the stacktrace on the
 *   calling side.
 */
internal fun <T> runOnUiThread(action: () -> T): T {
    if (isOnUiThread()) {
        return action()
    }

    // Note: This implementation is directly taken from ActivityTestRule
    val task: FutureTask<T> = FutureTask(action)
    InstrumentationRegistry.getInstrumentation().runOnMainSync(task)
    try {
        return task.get()
    } catch (e: ExecutionException) {
        // Throw the original exception, but add a new ExecutionException as a suppressed error
        // to expose the caller's thread's stacktrace. We have to create a new ExecutionException
        // to be able to remove the cause, for otherwise we would create a circular reference
        // (cause --suppresses--> e --causedBy--> cause --suppresses--> e --etc-->)
        throw e.cause?.also {
            it.addSuppressed(
                ExecutionException(
                    "An Exception occurred on the UI thread during runOnUiThread()",
                    null,
                )
            )
        } ?: e
    }
}

/**
 * Runs the given [action] on the UI thread with a [timeoutMs] limit.
 *
 * If called on the UI thread, [action] executes immediately. Otherwise, it posts to the main
 * [Handler] and blocks until completion or until [timeoutMs] expires.
 *
 * @param timeoutMs duration in milliseconds to wait for [action] to complete
 * @param action block of code to run on the UI thread
 * @return result of [action]
 * @throws TimeoutException if execution exceeds [timeoutMs]
 * @throws Throwable any exception that is thrown during execution of [action].
 */
internal fun <T> runOnUiThreadWithTimeout(timeoutMs: Long = 2000L, action: () -> T): T {
    if (isOnUiThread()) {
        return action()
    }

    val task: FutureTask<T> = FutureTask(action)
    val handler = Handler(Looper.getMainLooper())
    if (!handler.post(task)) {
        throw IllegalStateException("Failed to post action to main thread looper")
    }

    try {
        return task.get(timeoutMs, TimeUnit.MILLISECONDS)
    } catch (e: Exception) {
        handler.removeCallbacks(task)
        task.cancel(false)
        throw e
    }
}

/** Returns if the call is made on the main thread. */
internal fun isOnUiThread(): Boolean {
    return Looper.myLooper() == Looper.getMainLooper()
}

internal const val WindowFocusTimeoutMillis = 5_000L

/**
 * Polls [condition] on the UI thread every 10 ms until it's true or [timeoutMillis] passes. Unlike
 * waitUntil, this doesn't advance the main test clock. Returns whether [condition] became true;
 * returns false right away on Robolectric or when called on the UI thread.
 */
@Suppress("BanThreadSleep")
internal fun pollOnUiThread(
    timeoutMillis: Long = WindowFocusTimeoutMillis,
    condition: () -> Boolean,
): Boolean {
    if (HasRobolectricFingerprint || isOnUiThread()) return false
    val deadlineNanos = System.nanoTime() + timeoutMillis * NanoSecondsPerMilliSecond
    while (!runOnUiThread(condition)) {
        if (System.nanoTime() > deadlineNanos) return false
        Thread.sleep(10)
    }
    return true
}

/**
 * Waits until [condition] returns `true`, for at most [timeoutMillis], checking it every 10 ms,
 * while keeping the main thread running.
 *
 * When called on the main thread, it runs the work that became due on the main thread with
 * [runMainThreadWork] before each check, as nothing else can run it while the main thread waits. On
 * Robolectric, where tests run on the main thread, that's the only way that work posted to the main
 * thread gets to run.
 *
 * @param runMainThreadWork runs the work that is due on the main thread
 * @return whether [condition] returned `true` before [timeoutMillis] passed
 * @throws InterruptedException if the thread is interrupted while it waits
 */
@Suppress("BanThreadSleep") // Polls, as Android can't notify when work is posted to a thread
internal fun waitUntilKeepingMainThreadRunning(
    timeoutMillis: Long,
    runMainThreadWork: () -> Unit,
    condition: () -> Boolean,
): Boolean {
    // Only the main thread may run the main thread's work
    val runWork = runMainThreadWork.takeIf { isOnUiThread() }
    val mainQueue = Looper.getMainLooper().queue
    val deadlineNanos = System.nanoTime() + timeoutMillis * NanoSecondsPerMilliSecond
    while (true) {
        // Right before checking the condition, as the work may make it true
        if (runWork != null && !mainQueue.isIdle) runWork()
        if (condition()) return true
        val remainingNanos = deadlineNanos - System.nanoTime()
        if (remainingNanos <= 0) return false
        // Round up, so the last sleep isn't 0 ms
        val remainingMillis =
            (remainingNanos + NanoSecondsPerMilliSecond - 1) / NanoSecondsPerMilliSecond
        Thread.sleep(min(PollIntervalMillis, remainingMillis))
    }
}

/**
 * How often [waitUntilKeepingMainThreadRunning] runs the main thread's due work and checks its
 * condition.
 */
private const val PollIntervalMillis = 10L
