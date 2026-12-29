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

import androidx.testutils.assertThrows
import com.google.common.truth.Truth.assertThat
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.Continuation
import kotlin.coroutines.ContinuationInterceptor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.isActive
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(JUnit4::class)
internal class GraphSessionLockTest {
    private val testScope = TestScope()

    @Test
    fun tryAcquireToken_returnsNullAfterClose() {
        val sessionLock = GraphSessionLock()
        sessionLock.close()

        assertThat(sessionLock.tryAcquireToken()).isNull()
    }

    @Test
    fun acquireToken_throwsCancellationExceptionAfterClose() = testScope.runTest {
        val sessionLock = GraphSessionLock()
        sessionLock.close()

        assertThrows<CancellationException> { sessionLock.acquireToken() }
    }

    @Test
    fun close_immediatelyCancelsPendingWaitersWhileActiveTokenIsHeld() = testScope.runTest {
        val sessionLock = GraphSessionLock()
        val activeToken = sessionLock.acquireToken()
        assertThat(activeToken.released).isFalse()

        val pendingAcquire = async { sessionLock.acquireToken() }
        val pendingWithToken = sessionLock.withTokenIn(testScope) { 42 }
        val pendingWithTokenAsync =
            sessionLock.withTokenInAsync(testScope) { CompletableDeferred(99) }
        advanceUntilIdle()

        assertThat(pendingAcquire.isCompleted).isFalse()
        assertThat(pendingWithToken.isCompleted).isFalse()
        assertThat(pendingWithTokenAsync.isCompleted).isFalse()

        sessionLock.close()
        advanceUntilIdle()

        // Pending waiters cancel immediately while the active caller-owned token remains held.
        assertThat(activeToken.released).isFalse()
        assertThat(pendingAcquire.isCancelled).isTrue()
        assertThat(pendingWithToken.isCancelled).isTrue()
        assertThat(pendingWithTokenAsync.isCancelled).isTrue()
        assertThrows<CancellationException> { pendingAcquire.await() }
        assertThrows<CancellationException> { pendingWithToken.await() }
        assertThrows<CancellationException> { pendingWithTokenAsync.await() }
        assertThat(sessionLock.tryAcquireToken()).isNull()

        // Releasing the active token afterward still succeeds cleanly.
        assertThat(activeToken.release()).isTrue()
        assertThat(activeToken.released).isTrue()
        assertThat(activeToken.release()).isFalse()
        advanceUntilIdle()
        assertThat(sessionLock.tryAcquireToken()).isNull()
    }

    @Test
    fun close_calledMultipleTimes_remainsClosedAndAllowsActiveTokenRelease() = testScope.runTest {
        val sessionLock = GraphSessionLock()
        val activeToken = sessionLock.acquireToken()
        val pendingAcquire = async { sessionLock.acquireToken() }
        advanceUntilIdle()

        sessionLock.close()
        sessionLock.close()
        advanceUntilIdle()

        assertThat(pendingAcquire.isCancelled).isTrue()
        assertThrows<CancellationException> { pendingAcquire.await() }
        assertThat(activeToken.released).isFalse()
        assertThat(activeToken.release()).isTrue()
        assertThat(activeToken.released).isTrue()

        sessionLock.close()
        assertThat(sessionLock.tryAcquireToken()).isNull()
        assertThrows<CancellationException> { sessionLock.acquireToken() }
    }

    @Test
    fun cancelQueuedWaiter_beforeRelease_handsOffToNextWaiterWithoutLeakingLock() =
        testScope.runTest {
            val sessionLock = GraphSessionLock()
            val firstToken = sessionLock.acquireToken()

            val cancelledWaiter = async { sessionLock.acquireToken() }
            val nextWaiter = async { sessionLock.acquireToken() }
            advanceUntilIdle()

            assertThat(cancelledWaiter.isCompleted).isFalse()
            assertThat(nextWaiter.isCompleted).isFalse()

            cancelledWaiter.cancel()
            advanceUntilIdle()

            assertThat(cancelledWaiter.isCancelled).isTrue()
            assertThat(nextWaiter.isCompleted).isFalse()

            assertThat(firstToken.release()).isTrue()
            advanceUntilIdle()

            assertThat(nextWaiter.isCompleted).isTrue()
            assertThat(nextWaiter.isCancelled).isFalse()
            val secondToken = nextWaiter.await()
            assertThat(secondToken.released).isFalse()
            assertThat(secondToken.release()).isTrue()

            val thirdToken = sessionLock.tryAcquireToken()
            assertThat(thirdToken).isNotNull()
            assertThat(thirdToken!!.release()).isTrue()
        }

    @Test
    fun cancelQueuedWaiter_afterReleaseBeforeResume_handsOffToNextWaiterWithoutLeakingLock() =
        testScope.runTest {
            val sessionLock = GraphSessionLock()
            val firstToken = sessionLock.acquireToken()

            val cancelledWaiter = async { sessionLock.acquireToken() }
            val nextWaiter = async { sessionLock.acquireToken() }
            advanceUntilIdle()

            assertThat(firstToken.release()).isTrue()
            cancelledWaiter.cancel()
            advanceUntilIdle()

            assertThat(cancelledWaiter.isCancelled).isTrue()
            assertThat(nextWaiter.isCompleted).isTrue()
            assertThat(nextWaiter.isCancelled).isFalse()
            val secondToken = nextWaiter.await()
            assertThat(secondToken.released).isFalse()
            assertThat(secondToken.release()).isTrue()

            val thirdToken = sessionLock.tryAcquireToken()
            assertThat(thirdToken).isNotNull()
            assertThat(thirdToken!!.release()).isTrue()
        }

    @Test
    fun withTokenIn_uncontendedThenClosedBeforeResume_cancelsWithoutRunningAction() =
        testScope.runTest {
            val sessionLock = GraphSessionLock()
            var actionExecuted = false

            val deferred =
                sessionLock.withTokenIn(testScope) {
                    actionExecuted = true
                    42
                }
            assertThat(actionExecuted).isFalse()

            sessionLock.close()
            advanceUntilIdle()

            assertThat(actionExecuted).isFalse()
            assertThat(deferred.isCancelled).isTrue()
            assertThrows<CancellationException> { deferred.await() }
            assertThat(sessionLock.tryAcquireToken()).isNull()
        }

    @Test
    fun withTokenIn_afterClose_returnsCancelledDeferredWithoutCancellingCallerScope() =
        testScope.runTest {
            val sessionLock = GraphSessionLock()
            sessionLock.close()

            val callerScope = CoroutineScope(testScope.coroutineContext + Job())
            val deferred = sessionLock.withTokenIn(callerScope) { 123 }
            deferred.join()

            assertThat(deferred.isCancelled).isTrue()
            assertThrows<CancellationException> { deferred.await() }
            assertThat(callerScope.isActive).isTrue()
        }

    @Test
    fun withTokenIn_waiterCompletedBeforeSuspend_dispatchesActionOnScope() = testScope.runTest {
        val sessionLock = GraphSessionLock()
        val activeToken = sessionLock.acquireToken()
        val scopeDispatcher = StandardTestDispatcher(testScope.testScheduler)
        val interceptingScope =
            CoroutineScope(
                Job() + OnFirstInterceptInterceptor(scopeDispatcher) { activeToken.release() }
            )
        var actionExecuted = false

        val deferred =
            sessionLock.withTokenIn(interceptingScope) {
                actionExecuted = true
                42
            }

        // The waiter completed synchronously before suspending, yet action must still be
        // dispatched onto the target scope rather than running inline on the caller thread.
        assertThat(activeToken.released).isTrue()
        assertThat(actionExecuted).isFalse()
        assertThat(deferred.isCompleted).isFalse()

        advanceUntilIdle()

        assertThat(actionExecuted).isTrue()
        assertThat(deferred.await()).isEqualTo(42)

        val nextToken = sessionLock.tryAcquireToken()
        assertThat(nextToken).isNotNull()
        assertThat(nextToken!!.release()).isTrue()
    }

    @Test
    fun withTokenIn_waiterCompletedBeforeSuspendThenClosed_cancelsWithoutRunningAction() =
        testScope.runTest {
            val sessionLock = GraphSessionLock()
            val activeToken = sessionLock.acquireToken()
            val scopeDispatcher = StandardTestDispatcher(testScope.testScheduler)
            val interceptingScope =
                CoroutineScope(
                    Job() + OnFirstInterceptInterceptor(scopeDispatcher) { activeToken.release() }
                )
            var actionExecuted = false

            val deferred =
                sessionLock.withTokenIn(interceptingScope) {
                    actionExecuted = true
                    42
                }

            assertThat(activeToken.released).isTrue()
            assertThat(actionExecuted).isFalse()

            sessionLock.close()
            advanceUntilIdle()

            assertThat(actionExecuted).isFalse()
            assertThat(deferred.isCancelled).isTrue()
            assertThrows<CancellationException> { deferred.await() }
            assertThat(sessionLock.tryAcquireToken()).isNull()
        }

    @Test
    fun withTokenIn_waiterCompletedBeforeSuspendThenCancelled_cancelsAndReleasesLock() =
        testScope.runTest {
            val sessionLock = GraphSessionLock()
            val activeToken = sessionLock.acquireToken()
            val scopeDispatcher = StandardTestDispatcher(testScope.testScheduler)
            val interceptingScope =
                CoroutineScope(
                    Job() + OnFirstInterceptInterceptor(scopeDispatcher) { activeToken.release() }
                )
            var actionExecuted = false

            val deferred =
                sessionLock.withTokenIn(interceptingScope) {
                    actionExecuted = true
                    42
                }

            assertThat(activeToken.released).isTrue()
            assertThat(actionExecuted).isFalse()

            deferred.cancel()
            advanceUntilIdle()

            assertThat(actionExecuted).isFalse()
            assertThat(deferred.isCancelled).isTrue()
            assertThrows<CancellationException> { deferred.await() }

            val nextToken = sessionLock.tryAcquireToken()
            assertThat(nextToken).isNotNull()
            assertThat(nextToken!!.release()).isTrue()
        }

    private class OnFirstInterceptInterceptor(
        private val delegate: ContinuationInterceptor,
        private val onFirstIntercept: () -> Unit,
    ) : AbstractCoroutineContextElement(ContinuationInterceptor), ContinuationInterceptor {
        private var interceptedOnce = false

        override fun <T> interceptContinuation(continuation: Continuation<T>): Continuation<T> {
            if (!interceptedOnce) {
                interceptedOnce = true
                onFirstIntercept()
            }
            return delegate.interceptContinuation(continuation)
        }

        override fun releaseInterceptedContinuation(continuation: Continuation<*>) {
            delegate.releaseInterceptedContinuation(continuation)
        }
    }
}
