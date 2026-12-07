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

package androidx.work.impl

import java.util.concurrent.ExecutorService
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking

/**
 * Drains all pending background work owned by this [WorkManagerImpl] (its serial task executor, its
 * coroutine scope and the test-supplied [executor]) and then closes it.
 */
internal fun WorkManagerImpl.drainAndClose(executor: ExecutorService) {
    drainBackgroundTasks(executor)
    runBlocking { workManagerScope.coroutineContext[Job]!!.cancelAndJoin() }
    drainBackgroundTasks(executor)
    close()
}

/**
 * Blocks until this [WorkManagerImpl]'s serial task executor has no pending tasks and the
 * test-supplied [executor] has run every task submitted before this call.
 */
internal fun WorkManagerImpl.drainBackgroundTasks(executor: ExecutorService) {
    val serialExecutor = workTaskExecutor.serialTaskExecutor
    var hadPending: Boolean
    do {
        val future = FutureTask<Boolean> { serialExecutor.hasPendingTasks() }
        serialExecutor.execute(future)
        hadPending = future.get(30, TimeUnit.SECONDS)
    } while (hadPending)
    executor.submit {}.get(30, TimeUnit.SECONDS)
}
