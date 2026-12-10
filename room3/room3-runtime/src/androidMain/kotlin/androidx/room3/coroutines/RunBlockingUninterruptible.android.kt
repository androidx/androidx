/*
 * Copyright 2025 The Android Open Source Project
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

package androidx.room3.coroutines

import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext

/**
 * An alternative version of [runBlocking] that is not interruptible. Used to bridge between Room's
 * existing blocking APIs, including blocking DAO functions and its coroutines internals such as the
 * connection pool and invalidation tracker.
 *
 * This function is necessary to maintain backwards compatibility with existing blocking APIs
 * behaviour as they had never been interruptible and do not throw [InterruptedException].
 *
 * See also b/400584611 and https://github.com/Kotlin/kotlinx.coroutines/issues/4384
 */
internal fun <T> runBlockingUninterruptible(block: suspend CoroutineScope.() -> T): T {
    // Preemptively clear the interrupt flag if any, otherwise `runBlocking` will throw,
    // remembering to restore it once `block` completes.
    var interrupted = Thread.interrupted()
    val result = AtomicReference<Result<T>>()
    // Repeatedly call `runBlocking` catching interruptions in case the coroutine is cancelled
    // before `withContext(NonCancellable)` starts (e.g., when nested in an outer `runBlocking`
    // with queued events). Once `withContext(NonCancellable)` starts, `runBlocking` waits for
    // `block` to finish even if the thread is interrupted.
    while (result.get() == null) {
        try {
            runBlocking { withContext(NonCancellable) { result.set(runCatching { block() }) } }
        } catch (_: InterruptedException) {
            // We got interrupted; track it so we can restore the interrupt flag before returning.
            interrupted = true
        }
    }
    if (interrupted) {
        Thread.currentThread().interrupt()
    }
    // `block` has completed (possibly with an explicit InterruptedException), return the result.
    return result.get().getOrThrow()
}
