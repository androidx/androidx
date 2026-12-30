/*
 * Copyright 2022 The Android Open Source Project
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

package androidx.camera.camera2.pipe.testing

import android.os.Handler
import android.os.HandlerThread
import androidx.camera.camera2.pipe.core.Threads
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope

public object FakeThreads {
    /**
     * Creates a [Threads] instance backed by [dispatcher] for all executors and dispatchers,
     * including [Threads.blockingDispatcher] and [Threads.backgroundDispatcher].
     *
     * Pass a real multi-threaded dispatcher (such as `Dispatchers.IO`) when testing code that calls
     * [Threads.runBlockingChecked] or [Threads.runBlockingCheckedOrNull]. A
     * [StandardTestDispatcher] deadlocks those calls indefinitely, and a single-threaded dispatcher
     * can hang past the timeout.
     */
    public fun fromDispatcher(dispatcher: CoroutineDispatcher): Threads {
        val scope = CoroutineScope(dispatcher + CoroutineName("CXCP-TestScope"))
        return create(scope, dispatcher)
    }

    /**
     * Creates a [Threads] instance backed by a [StandardTestDispatcher] sharing
     * [TestScope.testScheduler].
     *
     * Do not use this factory for tests that call [Threads.runBlockingChecked] or
     * [Threads.runBlockingCheckedOrNull]: they block the test thread on the paused
     * [StandardTestDispatcher], so the test hangs and the timeout does not fire. Use
     * [fromDispatcher] with a real multi-threaded dispatcher such as `Dispatchers.IO` instead.
     */
    public fun fromTestScope(scope: TestScope): Threads {
        val dispatcher = StandardTestDispatcher(scope.testScheduler, "CXCP-TestScope")
        return create(scope, dispatcher)
    }

    private fun create(scope: CoroutineScope, dispatcher: CoroutineDispatcher): Threads {
        val cameraPipeDispatchScope =
            CoroutineScope(SupervisorJob() + CoroutineName("CXCP-Dispatch"))
        val executor = dispatcher.asExecutor()

        @Suppress("deprecation")
        val fakeHandler = {
            val handlerThread =
                HandlerThread("FakeHandlerThread").apply {
                    // Mark daemon as a fallback so uncancelled scopes cannot block JVM exit.
                    isDaemon = true
                    start()
                }
            // Read looper before registering invokeOnCompletion: an already-completed scope runs
            // quitSafely() synchronously, which can exit the thread before getLooper() returns.
            val handler = Handler(handlerThread.looper)
            scope.coroutineContext[Job]?.invokeOnCompletion { handlerThread.quitSafely() }
            handler
        }

        return Threads(
            cameraPipeScope = scope,
            cameraPipeDispatchScope = cameraPipeDispatchScope,
            blockingExecutor = executor,
            blockingDispatcher = dispatcher,
            backgroundExecutor = executor,
            backgroundDispatcher = dispatcher,
            lightweightExecutor = executor,
            lightweightDispatcher = dispatcher,
            camera2Handler = fakeHandler,
            camera2Executor = { executor },
        )
    }
}
