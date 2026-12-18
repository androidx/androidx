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

package androidx.work.impl.background.systemjob

import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.PersistableBundle
import androidx.test.core.app.ApplicationProvider
import androidx.work.Clock
import androidx.work.Configuration
import androidx.work.impl.TestWorkManagerImpl
import androidx.work.impl.WorkDatabase
import androidx.work.impl.WorkManagerImpl
import androidx.work.impl.background.systemjob.SystemJobInfoConverter.EXTRA_WORK_SPEC_GENERATION
import androidx.work.impl.background.systemjob.SystemJobInfoConverter.EXTRA_WORK_SPEC_ID
import androidx.work.impl.close
import androidx.work.impl.model.WorkSpec
import androidx.work.impl.utils.ComponentResolutionHelper
import androidx.work.impl.utils.SynchronousExecutor
import androidx.work.impl.utils.clearManifestDefaultCache
import androidx.work.impl.utils.installWorkManagerServices
import androidx.work.impl.utils.taskexecutor.WorkManagerTaskExecutor
import androidx.work.impl.utils.workManagerServiceInfo
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`

/**
 * Shared Robolectric test harness for process-isolated [SystemJobScheduler] tests, providing an
 * in-memory [WorkDatabase], namespace-aware mocked [JobScheduler], and manifest/WorkSpec factories.
 */
internal class SystemJobIsolationTestHarness {
    val context: Context
    val packageName: String
    val directExecutor = SynchronousExecutor()
    val fixedClock = Clock { 1_700_000_000_000L }
    val database: WorkDatabase
    val defaultJobScheduler: JobScheduler
    val namespacedJobScheduler: JobScheduler
    val schedulerContext: Context
    val defaultJobs = mutableListOf<JobInfo>()
    val namespacedJobs = mutableListOf<JobInfo>()
    val cancelledJobIds = mutableListOf<Int>()

    val activeWmScheduler: JobScheduler
        get() = if (Build.VERSION.SDK_INT >= 34) namespacedJobScheduler else defaultJobScheduler

    val activeWmJobs: MutableList<JobInfo>
        get() = if (Build.VERSION.SDK_INT >= 34) namespacedJobs else defaultJobs

    init {
        WorkManagerImpl.resetInstanceForTesting()
        ComponentResolutionHelper.clearCacheForTesting()
        clearManifestDefaultCache()
        context = ApplicationProvider.getApplicationContext()
        packageName = context.packageName
        database = WorkDatabase.create(context, directExecutor, fixedClock, true)
        defaultJobScheduler = mock(JobScheduler::class.java)
        namespacedJobScheduler =
            if (Build.VERSION.SDK_INT >= 34) {
                mock(JobScheduler::class.java).also { namespaced ->
                    `when`(defaultJobScheduler.forNamespace(WORKMANAGER_NAMESPACE))
                        .thenReturn(namespaced)
                }
            } else {
                defaultJobScheduler
            }
        wireJobSchedulerMock(defaultJobScheduler, defaultJobs)
        if (namespacedJobScheduler !== defaultJobScheduler) {
            wireJobSchedulerMock(namespacedJobScheduler, namespacedJobs)
        }
        schedulerContext =
            object : ContextWrapper(context) {
                override fun getApplicationContext(): Context = this

                override fun getSystemService(name: String): Any? =
                    if (name == Context.JOB_SCHEDULER_SERVICE) {
                        defaultJobScheduler
                    } else {
                        super.getSystemService(name)
                    }
            }
    }

    fun tearDown() {
        try {
            @Suppress("DEPRECATION") WorkManagerImpl.getInstance()?.close()
        } finally {
            try {
                WorkManagerImpl.resetInstanceForTesting()
            } finally {
                try {
                    defaultJobs.clear()
                    namespacedJobs.clear()
                    cancelledJobIds.clear()
                    database.close()
                } finally {
                    clearManifestDefaultCache()
                    ComponentResolutionHelper.clearCacheForTesting()
                }
            }
        }
    }

    fun installManifest(vararg services: ServiceInfo) {
        installWorkManagerServices(context, *services)
        for (service in services) {
            context.packageManager.setComponentEnabledSetting(
                ComponentName(service.packageName, service.name),
                PackageManager.COMPONENT_ENABLED_STATE_DEFAULT,
                PackageManager.DONT_KILL_APP,
            )
        }
        ComponentResolutionHelper.clearCacheForTesting()
    }

    fun service(
        serviceClass: Class<*>,
        processName: String = packageName,
        enabled: Boolean = true,
        flags: Int = 0,
    ): ServiceInfo =
        workManagerServiceInfo(
            packageName = packageName,
            className = serviceClass.name,
            processName = processName,
            enabled = enabled,
            flags = flags,
        )

    fun component(serviceClass: Class<*>): ComponentName =
        ComponentName(packageName, serviceClass.name)

    fun jobInfo(
        jobId: Int,
        componentName: ComponentName,
        workSpecId: String? = null,
        generation: Int = 0,
    ): JobInfo {
        val builder = JobInfo.Builder(jobId, componentName).setMinimumLatency(1000L)
        if (workSpecId != null) {
            builder.setExtras(
                PersistableBundle().apply {
                    putString(EXTRA_WORK_SPEC_ID, workSpecId)
                    putInt(EXTRA_WORK_SPEC_GENERATION, generation)
                }
            )
        }
        return builder.build()
    }

    fun workSpec(
        id: String,
        scheduleRequestedAt: Long = WorkSpec.SCHEDULE_NOT_REQUESTED_YET,
        block: WorkSpec.() -> Unit = {},
    ): WorkSpec =
        WorkSpec(id = id, workerClassName = "androidx.work.worker.TestWorker").apply {
            lastEnqueueTime = fixedClock.currentTimeMillis()
            this.scheduleRequestedAt = scheduleRequestedAt
            block()
        }

    fun insertWorkSpec(
        id: String,
        scheduleRequestedAt: Long = WorkSpec.SCHEDULE_NOT_REQUESTED_YET,
        block: WorkSpec.() -> Unit = {},
    ): WorkSpec =
        workSpec(id, scheduleRequestedAt, block).also { database.workSpecDao().insertWorkSpec(it) }

    fun configuration(
        isolationEnabled: Boolean = true,
        minId: Int = 0,
        maxId: Int = Int.MAX_VALUE,
        maxSchedulerLimit: Int = Configuration.MIN_SCHEDULER_LIMIT,
        block: Configuration.Builder.() -> Unit = {},
    ): Configuration =
        Configuration.Builder()
            .setProcessIsolationEnabled(isolationEnabled)
            .setJobSchedulerJobIdRange(minId, maxId)
            .setMaxSchedulerLimit(maxSchedulerLimit)
            .setClock(fixedClock)
            .setExecutor(directExecutor)
            .setTaskExecutor(directExecutor)
            .apply(block)
            .build()

    fun createScheduler(
        config: Configuration = configuration(),
        ctx: Context = schedulerContext,
    ): SystemJobScheduler =
        SystemJobScheduler(ctx, database, config, WorkManagerTaskExecutor(directExecutor))

    fun createWorkManager(
        config: Configuration = configuration(),
        ctx: Context = context,
    ): WorkManagerImpl = TestWorkManagerImpl(ctx, config, WorkManagerTaskExecutor(directExecutor))

    private fun wireJobSchedulerMock(
        mockScheduler: JobScheduler,
        backingJobs: MutableList<JobInfo>,
    ) {
        `when`(mockScheduler.schedule(any(JobInfo::class.java))).thenAnswer { invocation ->
            val jobInfo = invocation.getArgument<JobInfo>(0)
            backingJobs.removeAll { it.id == jobInfo.id }
            backingJobs.add(jobInfo)
            JobScheduler.RESULT_SUCCESS
        }
        `when`(mockScheduler.allPendingJobs).thenAnswer { ArrayList(backingJobs) }
        `when`(mockScheduler.getPendingJob(anyInt())).thenAnswer { invocation ->
            val id = invocation.getArgument<Int>(0)
            backingJobs.firstOrNull { it.id == id }
        }
        doAnswer { invocation ->
                val id = invocation.getArgument<Int>(0)
                cancelledJobIds.add(id)
                backingJobs.removeAll { it.id == id }
                null
            }
            .`when`(mockScheduler)
            .cancel(anyInt())
        doAnswer {
                backingJobs.clear()
                null
            }
            .`when`(mockScheduler)
            .cancelAll()
    }
}
