/*
 * Copyright 2019 The Android Open Source Project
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

import android.content.Context
import android.content.ContextWrapper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.filters.SmallTest
import androidx.work.Configuration
import androidx.work.WorkManager
import androidx.work.impl.utils.SynchronousExecutor
import androidx.work.impl.utils.taskexecutor.InstantWorkTaskExecutor
import com.google.common.truth.Truth.assertThat
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WorkManagerInitializationTest {
    private val executor = SynchronousExecutor()
    private val configuration =
        Configuration.Builder().setExecutor(executor).setTaskExecutor(executor).build()
    private val taskExecutor = InstantWorkTaskExecutor()

    @Test(expected = IllegalStateException::class)
    @SmallTest
    @SdkSuppress(minSdkVersion = 24)
    fun directBootTest() {
        val context = DeviceProtectedStoreContext(true)
        TestWorkManagerImpl(context, configuration, taskExecutor)
    }

    @Test
    @SmallTest
    @SdkSuppress(minSdkVersion = 24)
    fun credentialBackedStorageTest() {
        val context = DeviceProtectedStoreContext(false)
        val workManager = TestWorkManagerImpl(context, configuration, taskExecutor)
        assertThat(workManager).isNotNull()
    }

    @Suppress("DEPRECATION")
    @Test
    @SmallTest
    fun initialize_withIsolationEnabled_defersUntilGetInstanceRegardlessOfDefaultProcessName() {
        withCleanInitializationState {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val isolatedConfig =
                Configuration.Builder()
                    .setExecutor(executor)
                    .setTaskExecutor(executor)
                    .setDefaultProcessName(context.packageName)
                    .setProcessIsolationEnabled(true)
                    .build()

            WorkManager.initialize(context, isolatedConfig)
            // When isolation is enabled, initialize() is agnostic to defaultProcessName and
            // records pending configuration (isInitialized() == true) while deferring
            // WorkManagerImpl creation until getInstance(context) is requested.
            assertThat(WorkManager.isInitialized()).isTrue()
            assertThat(WorkManagerImpl.getInstance()).isNull()
            assertThat(WorkManagerImpl.getPendingConfiguration()).isSameInstanceAs(isolatedConfig)
            assertThat(WorkManager.getInstance().configuration).isSameInstanceAs(isolatedConfig)
            assertThat(WorkManagerImpl.getInstance()).isNull()

            val workManager = WorkManager.getInstance(context)
            assertThat(workManager).isNotNull()
            val impl = WorkManagerImpl.getInstance()
            assertThat(impl).isNotNull()
            assertThat(WorkManager.isInitialized()).isTrue()
            assertThat(WorkManagerImpl.getPendingConfiguration()).isNull()
            assertThat(workManager.configuration).isSameInstanceAs(isolatedConfig)
            assertThat(impl!!.configuration).isSameInstanceAs(isolatedConfig)
        }
    }

    @Suppress("DEPRECATION")
    @Test
    @SmallTest
    fun initialize_withIsolationDisabled_eagerlyInitializes() {
        withCleanInitializationState {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val legacyConfig =
                Configuration.Builder()
                    .setExecutor(executor)
                    .setTaskExecutor(executor)
                    .setDefaultProcessName("${context.packageName}:other_default_process")
                    .setProcessIsolationEnabled(false)
                    .build()

            WorkManager.initialize(context, legacyConfig)
            // When isolation is disabled, legacy behavior eagerly initializes WorkManagerImpl.
            assertThat(WorkManager.isInitialized()).isTrue()
            val impl = WorkManagerImpl.getInstance()
            assertThat(impl).isNotNull()
            assertThat(WorkManagerImpl.getPendingConfiguration()).isNull()
            assertThat(WorkManager.getInstance(context).configuration)
                .isSameInstanceAs(legacyConfig)
            assertThat(impl!!.configuration).isSameInstanceAs(legacyConfig)
        }
    }

    @Suppress("DEPRECATION")
    private inline fun withCleanInitializationState(block: () -> Unit) {
        val restoreState = WorkManagerImpl.snapshotAndResetForTesting()
        try {
            block()
        } finally {
            try {
                WorkManagerImpl.getInstance()?.let { currentInstance ->
                    try {
                        currentInstance.drainAndClose()
                    } catch (t: Throwable) {
                        try {
                            currentInstance.close()
                        } catch (closeError: Throwable) {
                            t.addSuppressed(closeError)
                        }
                        throw t
                    }
                }
            } finally {
                restoreState.run()
            }
        }
    }

    // Keep in sync with WorkManagerImplTestUtils.kt in the test source set.
    private fun WorkManagerImpl.drainAndClose() {
        drainBackgroundTasks()
        runBlocking { workManagerScope.coroutineContext[Job]!!.cancelAndJoin() }
        drainBackgroundTasks()
        close()
    }

    private fun WorkManagerImpl.drainBackgroundTasks() {
        val serialExecutor = workTaskExecutor.serialTaskExecutor
        var hadPending: Boolean
        do {
            val future = FutureTask<Boolean> { serialExecutor.hasPendingTasks() }
            serialExecutor.execute(future)
            hadPending = future.get(30, TimeUnit.SECONDS)
        } while (hadPending)
    }
}

private class DeviceProtectedStoreContext(val deviceProtectedStorage: Boolean) :
    ContextWrapper(ApplicationProvider.getApplicationContext()) {
    override fun isDeviceProtectedStorage() = deviceProtectedStorage

    override fun getApplicationContext() = this
}
