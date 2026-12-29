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

package androidx.camera.camera2.pipe.internal

import androidx.camera.camera2.pipe.config.CameraGraphScope
import androidx.camera.camera2.pipe.core.Token
import javax.inject.Inject
import kotlinx.atomicfu.atomic
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.yield

/**
 * Manages mutual exclusion for camera graph operations using a token-based system.
 *
 * This class ensures that actions are executed sequentially and provides utilities to run code
 * within a specific [CoroutineScope] while holding a session lock.
 */
@CameraGraphScope
internal class GraphSessionLock @Inject constructor() : AutoCloseable {
    private val closed = atomic(false)
    private val permits =
        Channel<Unit>(capacity = 1, onUndeliveredElement = { releasePermit() }).apply {
            check(trySend(Unit).isSuccess)
        }

    internal suspend fun acquireToken(): Token {
        permits.receive()
        if (closed.value) {
            throw CancellationException(CLOSED_MESSAGE)
        }
        return ChannelToken()
    }

    internal fun tryAcquireToken(): Token? =
        if (permits.tryReceive().isSuccess) {
            ChannelToken()
        } else {
            null
        }

    internal fun <T> withTokenIn(
        scope: CoroutineScope,
        action: suspend (token: Token) -> T,
    ): Deferred<T> = asyncUndispatched(scope) { withToken(action) }

    internal fun <T> withTokenInAsync(
        scope: CoroutineScope,
        action: suspend (token: Token) -> Deferred<T>,
    ): Deferred<T> =
        asyncUndispatched(scope) {
            val deferred = withToken(action)
            ensureActive()
            deferred.await()
        }

    override fun close() {
        permits.cancel(CancellationException(CLOSED_MESSAGE))
        closed.value = true
    }

    private suspend fun <T> withToken(action: suspend (token: Token) -> T): T {
        val token = acquireToken()
        try {
            // Note: It is very important to suspend here so that action executes on the target
            // scope even when the permit was acquired synchronously without suspending.
            yield()
            if (closed.value) {
                throw CancellationException(CLOSED_MESSAGE)
            }
            return action(token)
        } finally {
            token.release()
        }
    }

    private fun releasePermit() {
        permits.trySend(Unit)
    }

    private fun <T> asyncUndispatched(
        scope: CoroutineScope,
        block: suspend CoroutineScope.() -> T,
    ): Deferred<T> {
        // https://github.com/Kotlin/kotlinx.coroutines/issues/1578
        // To handle `runBlocking` we need to use `job.complete()` in `result.invokeOnCompletion`.
        // However, if we do this directly on the scope that is provided it will cause
        // SupervisorScopes to block and never complete. To work around this, we create a childJob,
        // propagate the existing context, and use that as the context for scope.async.
        val childJob = Job(scope.coroutineContext[Job.Key])
        val context = scope.coroutineContext + childJob
        val result =
            scope.async(context = context, start = CoroutineStart.UNDISPATCHED) {
                ensureActive() // Exit early if the parent scope has been canceled.

                // It is very important to acquire *and* suspend here. Invoking a coroutine using
                // UNDISPATCHED will execute on the current thread until the suspension point, and
                // this will force the execution to switch to the provided scope after ensuring the
                // lock is acquired or in the queue. This guarantees exclusion, ordering, and
                // execution within the correct scope.
                block()
            }
        result.invokeOnCompletion { childJob.complete() }
        return result
    }

    private inner class ChannelToken : Token {
        private val _released = atomic(false)
        override val released: Boolean
            get() = _released.value

        override fun release(): Boolean {
            if (_released.compareAndSet(expect = false, update = true)) {
                releasePermit()
                return true
            }
            return false
        }
    }

    private companion object {
        const val CLOSED_MESSAGE = "GraphSessionLock is closed"
    }
}
