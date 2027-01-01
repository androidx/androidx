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

package androidx.work.impl.utils

import androidx.test.filters.MediumTest
import androidx.work.ArrayCreatingInputMerger
import androidx.work.Configuration
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.InputMerger
import androidx.work.OneTimeWorkRequest
import androidx.work.OverwritingInputMerger
import androidx.work.WorkInfo
import androidx.work.impl.WorkContinuationImpl
import androidx.work.impl.WorkerWrapper
import androidx.work.impl.constraints.trackers.Trackers
import androidx.work.testutils.TestEnv
import androidx.work.testutils.WorkManager
import androidx.work.workDataOf
import androidx.work.worker.EchoingWorker
import androidx.work.worker.TestWorker
import com.google.common.truth.Truth.assertThat
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit.SECONDS
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

@RunWith(Parameterized::class)
@MediumTest
class AppendInputMergingTest(private val policy: ExistingWorkPolicy) {
    private val workerExecutor = Executors.newFixedThreadPool(2)
    private val taskExecutor = Executors.newFixedThreadPool(2)
    private val env =
        TestEnv(
            Configuration.Builder()
                .setExecutor(workerExecutor)
                .setTaskExecutor(taskExecutor)
                .build()
        )
    private val wm =
        WorkManager(
            env = env,
            schedulers = emptyList(),
            trackers = Trackers(env.context, env.taskExecutor),
        )
    private val workSpecDao = env.db.workSpecDao()
    private val dependencyDao = env.db.dependencyDao()

    @After
    fun tearDown() {
        env.taskExecutor.coroutineScope.cancel()
        workerExecutor.shutdownNow()
        try {
            assertThat(workerExecutor.awaitTermination(10, SECONDS)).isTrue()
            awaitSerialExecutorIdle()
        } finally {
            taskExecutor.shutdown()
            try {
                assertThat(taskExecutor.awaitTermination(10, SECONDS)).isTrue()
            } finally {
                env.db.close()
            }
        }
    }

    private fun awaitSerialExecutorIdle() {
        // queued tasks can enqueue more work, so a single barrier is not sufficient
        val drained = CountDownLatch(1)
        val serialExecutor = env.taskExecutor.serialTaskExecutor
        lateinit var barrier: Runnable
        barrier = Runnable {
            if (serialExecutor.hasPendingTasks()) {
                serialExecutor.execute(barrier)
            } else {
                drained.countDown()
            }
        }
        serialExecutor.execute(barrier)
        assertThat(drained.await(10, SECONDS)).isTrue()
    }

    @Test
    fun append_mergesAllLeafOutputsAndOwnInput() {
        val root = echo(workDataOf("root" to "ancestor"))
        val left = echo(workDataOf("left" to "first"))
        val right = echo(workDataOf("right" to "second"))
        enqueueFork(root, left, right)
        val child = echo(workDataOf("child" to "own"))
        append(child)

        assertThat(workSpecDao.getState(child.stringId)).isEqualTo(WorkInfo.State.BLOCKED)
        runWorker(root)
        runWorker(left)
        runWorker(right)

        assertThat(runWorker(child))
            .isEqualTo(
                workDataOf(
                    "root" to "ancestor",
                    "left" to "first",
                    "right" to "second",
                    "child" to "own",
                )
            )
        assertThat(dependencyDao.getPrerequisites(child.stringId))
            .containsExactly(left.stringId, right.stringId)
    }

    @Test
    fun append_arrayMergerPreservesBothBranchesAcrossRepeatedAppends() {
        val root = echo(workDataOf("ancestor" to "root"))
        val left = echo(workDataOf("value" to "left"))
        val right = echo(workDataOf("value" to "right"))
        enqueueFork(root, left, right)
        val child = echo(workDataOf("value" to "child"), ArrayCreatingInputMerger::class.java)
        append(child)
        runWorker(root)
        runWorker(left)
        runWorker(right)

        val childOutput = runWorker(child)
        assertThat(childOutput.keyValueMap.keys).containsExactly("ancestor", "value")
        // the ancestor reaches the child through each leaf, not through an extra dependency
        assertThat(childOutput.getStringArray("ancestor")).asList().containsExactly("root", "root")
        assertThat(childOutput.getStringArray("value"))
            .asList()
            .containsExactly("left", "right", "child")

        val next = echo(workDataOf("value" to "next"), ArrayCreatingInputMerger::class.java)
        append(next)
        val nextOutput = runWorker(next)
        assertThat(nextOutput.keyValueMap.keys).containsExactly("ancestor", "value")
        assertThat(nextOutput.getStringArray("ancestor")).asList().containsExactly("root", "root")
        assertThat(nextOutput.getStringArray("value"))
            .asList()
            .containsExactly("left", "right", "child", "next")
        assertThat(dependencyDao.getPrerequisites(next.stringId)).containsExactly(child.stringId)
    }

    @Test
    fun append_afterCompletionPreservesInputAcrossRepeatedAppends() {
        val first = echo(workDataOf("first" to "one"))
        append(first)
        runWorker(first)
        val second = echo(workDataOf("second" to "two"))
        append(second)
        assertThat(runWorker(second)).isEqualTo(workDataOf("first" to "one", "second" to "two"))

        val third = echo(workDataOf("third" to "three"))
        append(third)
        assertThat(runWorker(third))
            .isEqualTo(workDataOf("first" to "one", "second" to "two", "third" to "three"))
        assertThat(dependencyDao.getPrerequisites(third.stringId)).containsExactly(second.stringId)
    }

    @Test
    fun append_doesNotMergeConsumedAncestorOutputAgain() {
        val root = echo(workDataOf("ancestor" to "consumed"))
        // TestWorker consumes its input and succeeds without forwarding it as output
        val leaf = OneTimeWorkRequest.Builder(TestWorker::class.java).build()
        val chain = WorkContinuationImpl(wm, NAME, ExistingWorkPolicy.KEEP, listOf(root))
        EnqueueRunnable.enqueue(chain.then(listOf(leaf)) as WorkContinuationImpl)
        runWorker(root)
        runWorker(leaf)

        val child = echo(workDataOf("child" to "own"))
        append(child)
        assertThat(runWorker(child)).isEqualTo(workDataOf("child" to "own"))
        assertThat(dependencyDao.getPrerequisites(child.stringId)).containsExactly(leaf.stringId)
    }

    @Test
    fun append_failedLeafPreservesPolicy() {
        assertUnsuccessfulLeaf(WorkInfo.State.FAILED)
    }

    @Test
    fun append_cancelledLeafPreservesPolicy() {
        assertUnsuccessfulLeaf(WorkInfo.State.CANCELLED)
    }

    private fun assertUnsuccessfulLeaf(state: WorkInfo.State) {
        val root = echo(workDataOf("ancestor" to "old"))
        val left = echo(workDataOf("left" to "old"))
        val right = echo(workDataOf("right" to "old"))
        enqueueFork(root, left, right)
        runWorker(root)
        runWorker(right)
        workSpecDao.setState(state, left.stringId)
        val child = echo(workDataOf("child" to "new"))
        append(child)

        if (policy == ExistingWorkPolicy.APPEND) {
            assertThat(workSpecDao.getState(child.stringId)).isEqualTo(state)
            assertThat(dependencyDao.getPrerequisites(child.stringId))
                .containsExactly(left.stringId, right.stringId)
            return
        }

        assertThat(dependencyDao.getPrerequisites(child.stringId)).isEmpty()
        assertThat(workSpecDao.getWorkSpec(root.stringId)).isNull()
        assertThat(workSpecDao.getWorkSpec(left.stringId)).isNull()
        assertThat(workSpecDao.getWorkSpec(right.stringId)).isNull()
        assertThat(runWorker(child)).isEqualTo(workDataOf("child" to "new"))
    }

    private fun echo(
        input: Data,
        merger: Class<out InputMerger> = OverwritingInputMerger::class.java,
    ) =
        OneTimeWorkRequest.Builder(EchoingWorker::class.java)
            .setInputData(input)
            .setInputMerger(merger)
            .build()

    private fun enqueueFork(
        root: OneTimeWorkRequest,
        left: OneTimeWorkRequest,
        right: OneTimeWorkRequest,
    ) {
        val chain = WorkContinuationImpl(wm, NAME, ExistingWorkPolicy.KEEP, listOf(root))
        EnqueueRunnable.enqueue(chain.then(listOf(left, right)) as WorkContinuationImpl)
    }

    private fun append(request: OneTimeWorkRequest) {
        EnqueueRunnable.enqueue(WorkContinuationImpl(wm, NAME, policy, listOf(request)))
    }

    private fun runWorker(request: OneTimeWorkRequest): Data {
        val spec = checkNotNull(workSpecDao.getWorkSpec(request.stringId))
        assertThat(spec.state).isEqualTo(WorkInfo.State.ENQUEUED)
        WorkerWrapper.Builder(
                env.context,
                env.configuration,
                env.taskExecutor,
                env.processor,
                env.db,
                spec,
                env.db.workTagDao().getTagsForWorkSpecId(request.stringId),
            )
            .build()
            .launch()
            .get(10, SECONDS)
        val completed = checkNotNull(workSpecDao.getWorkSpec(request.stringId))
        assertThat(completed.state).isEqualTo(WorkInfo.State.SUCCEEDED)
        return completed.output
    }

    companion object {
        private const val NAME = "append-input-merging"

        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun policies() = listOf(ExistingWorkPolicy.APPEND, ExistingWorkPolicy.APPEND_OR_REPLACE)
    }
}
