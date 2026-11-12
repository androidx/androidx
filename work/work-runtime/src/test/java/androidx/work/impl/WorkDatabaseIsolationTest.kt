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

import android.content.Context
import android.content.ContextWrapper
import android.content.res.Resources
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.R
import androidx.work.SystemClock
import androidx.work.impl.utils.ProcessIsolationHelper
import androidx.work.impl.utils.isDefaultProcess
import com.google.common.truth.Truth.assertThat
import java.io.File
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.doReturn
import org.mockito.Mockito.spy
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [24, Config.TARGET_SDK])
class WorkDatabaseIsolationTest {

    private lateinit var context: Context
    private val executor = Executors.newSingleThreadExecutor()

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        ProcessIsolationHelper.resetCachedDatabaseNameForTesting()
        cleanupNoBackupFilesDir()
    }

    @After
    fun tearDown() {
        executor.shutdownNow()
        try {
            executor.awaitTermination(5, TimeUnit.SECONDS)
        } finally {
            if (::context.isInitialized) {
                cleanupNoBackupFilesDir()
            }
        }
    }

    @After
    fun resetProcessIsolationCache() {
        ProcessIsolationHelper.resetCachedDatabaseNameForTesting()
    }

    private fun cleanupNoBackupFilesDir() {
        context.noBackupFilesDir?.listFiles()?.forEach { it.deleteRecursively() }
    }

    /**
     * Returns a [Context] whose [Resources] report `workmanager_test_configuration = false` so the
     * [WorkManagerImpl] factory opens an on-disk [WorkDatabase] rather than the in-memory Room
     * database enabled by `src/test/res/values/values.xml`.
     */
    private fun contextWithOnDiskDatabase(base: Context = context): Context {
        assertThat(base.resources.getBoolean(R.bool.workmanager_test_configuration)).isTrue()
        val onDiskResources = spy(base.resources)
        doReturn(false).`when`(onDiskResources).getBoolean(R.bool.workmanager_test_configuration)
        return object : ContextWrapper(base) {
            override fun getResources(): Resources = onDiskResources

            override fun getApplicationContext(): Context = this
        }
    }

    private fun WorkManagerImpl.drainAndClose(executor: ExecutorService) {
        try {
            // Drain ForceStopRunnable dispatched on serialTaskExecutor during construction before
            // closing the database.
            val serialExecutor = workTaskExecutor.serialTaskExecutor
            var hadPending: Boolean
            do {
                val future = FutureTask<Boolean> { serialExecutor.hasPendingTasks() }
                serialExecutor.execute(future)
                hadPending = future.get(30, TimeUnit.SECONDS)
            } while (hadPending)
            executor.submit {}.get(30, TimeUnit.SECONDS)
        } finally {
            close()
        }
    }

    @Test
    fun workDatabasePathHelper_getDatabaseNameAndPath_respectsIsolationFlag() {
        val expectedIsolatedName = ProcessIsolationHelper.getDatabaseNameForProcess(context)

        assertThat(
                WorkDatabasePathHelper.getDatabaseName(context, isProcessIsolationEnabled = false)
            )
            .isEqualTo(WORK_DATABASE_NAME)
        assertThat(WorkDatabasePathHelper.getDatabasePath(context))
            .isEqualTo(File(context.noBackupFilesDir, WORK_DATABASE_NAME))
        assertThat(
                WorkDatabasePathHelper.getDatabasePath(context, isProcessIsolationEnabled = false)
            )
            .isEqualTo(WorkDatabasePathHelper.getDatabasePath(context))

        assertThat(
                WorkDatabasePathHelper.getDatabaseName(context, isProcessIsolationEnabled = true)
            )
            .isEqualTo(expectedIsolatedName)
        assertThat(
                WorkDatabasePathHelper.getDatabasePath(context, isProcessIsolationEnabled = true)
            )
            .isEqualTo(File(context.noBackupFilesDir, expectedIsolatedName))
        assertThat(expectedIsolatedName).isNotEqualTo(WORK_DATABASE_NAME)
    }

    @Test
    fun workDatabaseCreate_isolationDisabled_usesLegacyDatabaseName() {
        val legacyPath =
            WorkDatabasePathHelper.getDatabasePath(context, isProcessIsolationEnabled = false)
        val db =
            WorkDatabase.create(
                context = context,
                queryExecutor = executor,
                clock = SystemClock(),
                useTestDatabase = false,
                isProcessIsolationEnabled = false,
            )
        try {
            assertThat(db.openHelper.databaseName).isEqualTo(WORK_DATABASE_NAME)
            db.openHelper.writableDatabase
            assertThat(legacyPath.exists()).isTrue()
        } finally {
            db.close()
        }

        cleanupNoBackupFilesDir()

        // Also verify the 4-argument public WorkDatabase.create overload delegates with
        // `isProcessIsolationEnabled = false`.
        val publicOverloadDb =
            WorkDatabase.create(
                context = context,
                queryExecutor = executor,
                clock = SystemClock(),
                useTestDatabase = false,
            )
        try {
            assertThat(publicOverloadDb.openHelper.databaseName).isEqualTo(WORK_DATABASE_NAME)
            publicOverloadDb.openHelper.writableDatabase
            assertThat(legacyPath.exists()).isTrue()
        } finally {
            publicOverloadDb.close()
        }
    }

    @Test
    fun workDatabaseCreate_useTestDatabaseTrue_usesInMemoryDatabaseEvenWhenIsolated() {
        val db =
            WorkDatabase.create(
                context = context,
                queryExecutor = executor,
                clock = SystemClock(),
                useTestDatabase = true,
                isProcessIsolationEnabled = true,
            )
        try {
            assertThat(db.openHelper.databaseName).isNull()
            db.openHelper.writableDatabase
            assertThat(
                    WorkDatabasePathHelper.getDatabasePath(
                            context,
                            isProcessIsolationEnabled = true,
                        )
                        .exists()
                )
                .isFalse()
            assertThat(
                    WorkDatabasePathHelper.getDatabasePath(
                            context,
                            isProcessIsolationEnabled = false,
                        )
                        .exists()
                )
                .isFalse()
        } finally {
            db.close()
        }
    }

    @Test
    fun workDatabaseCreate_isolationEnabled_usesPerProcessDatabaseName() {
        val expectedIsolatedName = ProcessIsolationHelper.getDatabaseNameForProcess(context)
        val isolatedPath =
            WorkDatabasePathHelper.getDatabasePath(context, isProcessIsolationEnabled = true)
        val legacyPath =
            WorkDatabasePathHelper.getDatabasePath(context, isProcessIsolationEnabled = false)
        val db =
            WorkDatabase.create(
                context = context,
                queryExecutor = executor,
                clock = SystemClock(),
                useTestDatabase = false,
                isProcessIsolationEnabled = true,
            )
        try {
            assertThat(db.openHelper.databaseName).isEqualTo(expectedIsolatedName)
            assertThat(db.openHelper.databaseName).isNotEqualTo(WORK_DATABASE_NAME)
            db.openHelper.writableDatabase
            assertThat(isolatedPath.exists()).isTrue()
            assertThat(legacyPath.exists()).isFalse()
        } finally {
            db.close()
        }
    }

    @Test
    fun workManagerImpl_withIsolationDisabled_usesLegacyDatabaseName() {
        val onDiskContext = contextWithOnDiskDatabase()
        val isolatedPath =
            WorkDatabasePathHelper.getDatabasePath(context, isProcessIsolationEnabled = true)
        val legacyPath =
            WorkDatabasePathHelper.getDatabasePath(context, isProcessIsolationEnabled = false)
        val configuration =
            Configuration.Builder()
                .setExecutor(executor)
                .setTaskExecutor(executor)
                .setProcessIsolationEnabled(false)
                .build()

        val workManager =
            WorkManagerImpl(onDiskContext, configuration, schedulersCreator = schedulers())
        try {
            assertThat(workManager.workDatabase.openHelper.databaseName)
                .isEqualTo(WORK_DATABASE_NAME)
            workManager.workDatabase.openHelper.writableDatabase
            assertThat(legacyPath.exists()).isTrue()
            assertThat(isolatedPath.exists()).isFalse()
        } finally {
            workManager.drainAndClose(executor)
        }
    }

    @Test
    fun workManagerImpl_withIsolationEnabled_ignoresMatchingDefaultProcessName() {
        val onDiskContext = contextWithOnDiskDatabase()
        val expectedIsolatedName = ProcessIsolationHelper.getDatabaseNameForProcess(context)
        val isolatedPath =
            WorkDatabasePathHelper.getDatabasePath(context, isProcessIsolationEnabled = true)
        val legacyPath =
            WorkDatabasePathHelper.getDatabasePath(context, isProcessIsolationEnabled = false)
        val configuration =
            Configuration.Builder()
                .setExecutor(executor)
                .setTaskExecutor(executor)
                .setDefaultProcessName(context.packageName)
                .setProcessIsolationEnabled(true)
                .build()
        assertThat(isDefaultProcess(context, configuration)).isTrue()

        val workManager =
            WorkManagerImpl(onDiskContext, configuration, schedulersCreator = schedulers())
        try {
            assertThat(workManager.workDatabase.openHelper.databaseName)
                .isEqualTo(expectedIsolatedName)
            assertThat(workManager.workDatabase.openHelper.databaseName)
                .isNotEqualTo(WORK_DATABASE_NAME)
            workManager.workDatabase.openHelper.writableDatabase
            assertThat(isolatedPath.exists()).isTrue()
            assertThat(legacyPath.exists()).isFalse()
        } finally {
            workManager.drainAndClose(executor)
        }
    }

    @Test
    fun workManagerImpl_withIsolationEnabled_ignoresNonMatchingDefaultProcessName() {
        val onDiskContext = contextWithOnDiskDatabase()
        val expectedIsolatedName = ProcessIsolationHelper.getDatabaseNameForProcess(context)
        val isolatedPath =
            WorkDatabasePathHelper.getDatabasePath(context, isProcessIsolationEnabled = true)
        val legacyPath =
            WorkDatabasePathHelper.getDatabasePath(context, isProcessIsolationEnabled = false)
        val configuration =
            Configuration.Builder()
                .setExecutor(executor)
                .setTaskExecutor(executor)
                .setDefaultProcessName("${context.packageName}:other_default")
                .setProcessIsolationEnabled(true)
                .build()
        assertThat(isDefaultProcess(context, configuration)).isFalse()

        val workManager =
            WorkManagerImpl(onDiskContext, configuration, schedulersCreator = schedulers())
        try {
            assertThat(workManager.workDatabase.openHelper.databaseName)
                .isEqualTo(expectedIsolatedName)
            assertThat(workManager.workDatabase.openHelper.databaseName)
                .isNotEqualTo(WORK_DATABASE_NAME)
            workManager.workDatabase.openHelper.writableDatabase
            assertThat(isolatedPath.exists()).isTrue()
            assertThat(legacyPath.exists()).isFalse()
        } finally {
            workManager.drainAndClose(executor)
        }
    }
}
