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

package androidx.work.impl.utils

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.MediumTest
import androidx.work.Configuration
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequest
import androidx.work.WorkInfo
import androidx.work.impl.Scheduler
import androidx.work.impl.WorkContinuationImpl
import androidx.work.impl.constraints.trackers.Trackers
import androidx.work.impl.model.WorkSpec
import androidx.work.testutils.TestEnv
import androidx.work.testutils.WorkManager
import androidx.work.worker.TestWorker
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@MediumTest
class EnqueueRunnableTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private var scheduled = false
    private val trackingScheduler =
        object : Scheduler {
            override fun schedule(vararg workSpecs: WorkSpec?) {
                scheduled = true
            }

            override fun cancel(workSpecId: String) {}

            override fun hasLimitedSchedulingSlots() = false
        }
    private val env = TestEnv(Configuration.Builder().build())
    private val wm =
        WorkManager(
            env = env,
            schedulers = listOf(trackingScheduler),
            Trackers(context, env.taskExecutor),
        )

    @Test
    fun testCheckScheduling() {
        val request1 = OneTimeWorkRequest.Builder(TestWorker::class.java).build()
        val impl1 = WorkContinuationImpl(wm, "name", ExistingWorkPolicy.KEEP, listOf(request1))
        EnqueueRunnable.enqueue(impl1)
        assertThat(wm.getWorkInfoById(request1.id).get()).isNotNull()
        // it is first time enqueued and show be requested to scheduled
        assertThat(scheduled).isTrue()
        scheduled = false
        val request2 = OneTimeWorkRequest.Builder(TestWorker::class.java).build()
        // there is already a work with this name + policy keep, it shouldn't be scheduled
        val impl2 = WorkContinuationImpl(wm, "name", ExistingWorkPolicy.KEEP, listOf(request2))
        EnqueueRunnable.enqueue(impl2)
        assertThat(scheduled).isFalse()
    }

    @Test
    fun testAppend_dependsOnAllLeaves() {
        for (policy in listOf(ExistingWorkPolicy.APPEND, ExistingWorkPolicy.APPEND_OR_REPLACE)) {
            val name = "fan-out-$policy"
            val root = createRequest()
            val leaves = listOf(createRequest(), createRequest())
            val chain = WorkContinuationImpl(wm, name, ExistingWorkPolicy.KEEP, listOf(root))
            EnqueueRunnable.enqueue(chain.then(leaves) as WorkContinuationImpl)

            val appended = append(name, policy)

            assertThat(prerequisitesOf(appended))
                .containsExactlyElementsIn(leaves.map { it.stringId })
            assertThat(stateOf(appended)).isEqualTo(WorkInfo.State.BLOCKED)
        }
    }

    @Test
    fun testAppend_repeatedly_buildsLinearChain() {
        val requests = List(20) { append("linear", ExistingWorkPolicy.APPEND_OR_REPLACE) }

        assertThat(prerequisitesOf(requests.first())).isEmpty()
        requests.zipWithNext { previous, next ->
            assertThat(prerequisitesOf(next)).containsExactly(previous.stringId)
        }
        val leaves = env.db.workSpecDao().getLeafWorkSpecIdAndStatesForName("linear")
        assertThat(leaves.map { it.id }).containsExactly(requests.last().stringId)
    }

    @Test
    fun testAppend_ignoresWorkWithOtherNames() {
        append("other", ExistingWorkPolicy.APPEND)

        val appended = append("name", ExistingWorkPolicy.APPEND)

        assertThat(prerequisitesOf(appended)).isEmpty()
        assertThat(stateOf(appended)).isEqualTo(WorkInfo.State.ENQUEUED)
    }

    private fun createRequest() = OneTimeWorkRequest.Builder(TestWorker::class.java).build()

    private fun append(name: String, policy: ExistingWorkPolicy): OneTimeWorkRequest {
        val request = createRequest()
        EnqueueRunnable.enqueue(WorkContinuationImpl(wm, name, policy, listOf(request)))
        return request
    }

    private fun prerequisitesOf(request: OneTimeWorkRequest) =
        env.db.dependencyDao().getPrerequisites(request.stringId)

    private fun stateOf(request: OneTimeWorkRequest) =
        env.db.workSpecDao().getState(request.stringId)
}
