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

package androidx.appstate.transform.testing

import androidx.appstate.transform.RunnableTransformScope
import androidx.appstate.transform.TransformScope
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.snapshots.Snapshot
import kotlin.coroutines.ContinuationInterceptor
import kotlin.coroutines.CoroutineContext
import kotlin.time.Duration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.TestResult
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext

internal fun runTransformTest(
    context: CoroutineContext,
    block: suspend TransformTestScope.() -> Unit,
): TestResult = runTest(context) { TransformTestScopeImpl(this).block() }

@OptIn(ExperimentalCoroutinesApi::class)
internal class TransformTestScopeImpl(private val testScope: TestScope) :
    TransformTestScope, CoroutineScope by testScope {

    override val testCoroutineScheduler: TestCoroutineScheduler
        get() = testScope.testScheduler

    override val testDispatcher: TestDispatcher =
        testScope.coroutineContext[ContinuationInterceptor] as TestDispatcher

    override val backgroundScope: CoroutineScope
        get() = testScope.backgroundScope

    override fun TransformScope(): TransformScope = RunnableTransformScope()

    override suspend fun TransformScope.run() {
        val context = currentCoroutineContext()
        lateinit var clock: BroadcastFrameClock
        clock = BroadcastFrameClock {
            CoroutineScope(context).launch {
                clock.sendFrame(testCoroutineScheduler.currentTime * 1_000_000)
            }
        }
        try {
            withContext(clock) { (this@run as RunnableTransformScope).run() }
        } finally {
            clock.cancel()
        }
    }

    override fun advance() {
        testCoroutineScheduler.runCurrent()
        Snapshot.sendApplyNotifications()
        while (Snapshot.isApplyObserverNotificationPending) {
            // TODO(b/583929056): Wait for any concurrent thread (e.g. GlobalSnapshotManager) that
            // claimed pending snapshot changes to finish running apply observers so that resulting
            // recomposition work is scheduled before runCurrent() below.
        }
        testCoroutineScheduler.runCurrent()
    }

    override fun advanceTimeBy(duration: Duration) = testCoroutineScheduler.advanceTimeBy(duration)

    override fun advanceUntilIdle() = testCoroutineScheduler.advanceUntilIdle()
}
