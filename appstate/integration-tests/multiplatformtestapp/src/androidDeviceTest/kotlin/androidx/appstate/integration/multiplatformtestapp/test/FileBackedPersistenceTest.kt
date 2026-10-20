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

package androidx.appstate.integration.multiplatformtestapp.test

import android.content.Context
import androidx.appstate.datastore.StateStoreSerializer
import androidx.appstate.datastore.syncToDataStore
import androidx.appstate.integration.multiplatformtestapp.FocusConfig
import androidx.appstate.integration.multiplatformtestapp.FocusConfigKey
import androidx.appstate.integration.multiplatformtestapp.FocusSessionKey
import androidx.appstate.integration.multiplatformtestapp.SettingsRepository
import androidx.appstate.statestore.StateStore
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.okio.OkioStorage
import androidx.kruth.assertThat
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import okio.FileSystem
import okio.Path.Companion.toOkioPath
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * `statestore-datastore` end to end on the device file system: a key implementing
 * `PersistToDataStore` written through one StateStore is restored into a fresh StateStore synced to
 * the same file, the way [FocusConfigKey] survives process death in the app.
 * [StateStorePersistenceTest] covers the same round trip on every target.
 */
@LargeTest
@RunWith(AndroidJUnit4::class)
class FileBackedPersistenceTest {

    private lateinit var file: File

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        file = File(context.cacheDir, "persist-test-${System.nanoTime()}.json")
    }

    @After
    fun tearDown() {
        file.delete()
    }

    @Test
    fun persistedKeyIsRestoredIntoANewStateStore() = runTest {
        // 1st store: write a config and await the DataStore emission when it lands on disk
        val firstScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val firstDataStore =
            DataStoreFactory.create(
                storage =
                    OkioStorage(FileSystem.SYSTEM, StateStoreSerializer) { file.toOkioPath() },
                scope = firstScope,
            )
        val first = StateStore()
        firstScope.launch { first.syncToDataStore(firstDataStore) }
        SettingsRepository(first).updateFocusMinutes(17)
        // Not persisted: FocusSessionKey does not implement PersistToDataStore
        first.update(FocusSessionKey) { it.copy(completedPomodoros = 3) }
        firstDataStore.awaitContains("\"focusMinutes\":17")
        firstScope.coroutineContext.job.cancelAndJoin()

        // 2nd store: same file, fresh process state
        val secondScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val second = StateStore()
        val restored = second[FocusConfigKey] // registers the key before syncing
        secondScope.launch { second.syncToDataStore(file.absolutePath, secondScope) }

        assertThat(restored.awaitValue { it.focusMinutes == 17 })
            .isEqualTo(FocusConfig(focusMinutes = 17))
        assertThat(second[FocusSessionKey].value.completedPomodoros).isEqualTo(0)
        secondScope.coroutineContext.job.cancelAndJoin()
    }
}
