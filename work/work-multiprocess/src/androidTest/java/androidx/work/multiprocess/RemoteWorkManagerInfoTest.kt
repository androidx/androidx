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

package androidx.work.multiprocess

import android.content.Context
import android.content.ContextWrapper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import androidx.work.Configuration
import androidx.work.WorkManager
import androidx.work.impl.WorkManagerImpl
import androidx.work.impl.utils.SynchronousExecutor
import com.google.common.truth.Truth.assertThat
import java.util.concurrent.atomic.AtomicInteger
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RemoteWorkManagerInfoTest {

    private var restoreWorkManagerState: Runnable? = null

    @Before
    fun setUp() {
        restoreWorkManagerState = WorkManagerImpl.snapshotAndResetForTesting()
        RemoteWorkManagerInfo.clearInstance()
    }

    @After
    fun tearDown() {
        RemoteWorkManagerInfo.clearInstance()
        restoreWorkManagerState?.run()
    }

    @Suppress("DEPRECATION")
    @Test
    @SmallTest
    fun getInstance_afterDeferredInitialize_usesPendingConfigurationWithoutMaterializing() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val executor = SynchronousExecutor()
        val isolatedConfig =
            Configuration.Builder()
                .setExecutor(executor)
                .setTaskExecutor(executor)
                .setProcessIsolationEnabled(true)
                .build()

        WorkManager.initialize(context, isolatedConfig)
        assertThat(WorkManager.isInitialized()).isTrue()
        assertThat(WorkManagerImpl.getInstance()).isNull()

        val remoteInfo = RemoteWorkManagerInfo.getInstance(context)
        assertThat(remoteInfo.configuration).isSameInstanceAs(isolatedConfig)
        assertThat(WorkManagerImpl.getInstance()).isNull()
    }

    @Suppress("DEPRECATION")
    @Test
    @SmallTest
    fun getInstance_afterDeferredInitializeWithProviderContext_prefersPendingConfiguration() {
        val baseContext = ApplicationProvider.getApplicationContext<Context>()
        val executor = SynchronousExecutor()
        val isolatedConfig =
            Configuration.Builder()
                .setExecutor(executor)
                .setTaskExecutor(executor)
                .setProcessIsolationEnabled(true)
                .build()
        val providerConfig =
            Configuration.Builder().setExecutor(executor).setTaskExecutor(executor).build()
        val providerCallCount = AtomicInteger(0)
        val providerContext =
            object : ContextWrapper(baseContext), Configuration.Provider {
                override val workManagerConfiguration: Configuration
                    get() {
                        providerCallCount.incrementAndGet()
                        return providerConfig
                    }

                override fun getApplicationContext(): Context = this
            }

        WorkManager.initialize(baseContext, isolatedConfig)
        assertThat(WorkManager.isInitialized()).isTrue()
        assertThat(WorkManagerImpl.getInstance()).isNull()

        val remoteInfo = RemoteWorkManagerInfo.getInstance(providerContext)
        assertThat(remoteInfo.configuration).isSameInstanceAs(isolatedConfig)
        assertThat(providerCallCount.get()).isEqualTo(0)
        assertThat(WorkManagerImpl.getInstance()).isNull()
    }
}
