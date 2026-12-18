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
import android.os.UserManager
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.OneTimeWorkRequest
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import androidx.work.impl.utils.ComponentResolutionHelper
import androidx.work.impl.utils.SynchronousExecutor
import androidx.work.impl.utils.clearManifestDefaultCache
import androidx.work.impl.utils.taskexecutor.WorkManagerTaskExecutor
import com.google.common.truth.Truth.assertThat
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowUserManager

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, minSdk = 24)
class WorkManagerImplInitializationTest {

    companion object {
        private const val TEST_TIMEOUT_SECONDS = 30L
    }

    private lateinit var context: Context
    private lateinit var shadowUserManager: ShadowUserManager
    private lateinit var taskExecutor: ExecutorService
    @Volatile private var initializationException: Throwable? = null

    class TestWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
        override fun doWork(): Result = Result.success()
    }

    private open class ProviderContext(base: Context, private val config: Configuration) :
        ContextWrapper(base), Configuration.Provider {
        val configCallCount = AtomicInteger(0)

        override val workManagerConfiguration: Configuration
            get() {
                configCallCount.incrementAndGet()
                return config
            }

        override fun getApplicationContext(): Context = this
    }

    @Before
    fun setUp() {
        initializationException = null
        WorkManagerImpl.resetInstanceForTesting()
        ComponentResolutionHelper.clearCacheForTesting()
        clearManifestDefaultCache()
        context = ApplicationProvider.getApplicationContext()
        shadowUserManager = shadowOf(context.getSystemService(UserManager::class.java))
        shadowUserManager.setUserUnlocked(true)
        taskExecutor = Executors.newSingleThreadExecutor()
    }

    @After
    fun tearDown() {
        try {
            try {
                @Suppress("DEPRECATION")
                WorkManagerImpl.getInstance()?.let { wm ->
                    try {
                        wm.drainAndClose(taskExecutor)
                    } catch (t: Throwable) {
                        try {
                            wm.close()
                        } catch (closeError: Throwable) {
                            t.addSuppressed(closeError)
                        }
                        throw t
                    }
                }
            } finally {
                WorkManagerImpl.resetInstanceForTesting()
            }
        } finally {
            try {
                taskExecutor.shutdownNow()
            } finally {
                clearManifestDefaultCache()
                ComponentResolutionHelper.clearCacheForTesting()
            }
        }
    }

    private fun buildConfig(
        isolationEnabled: Boolean,
        defaultProcessName: String? = null,
    ): Configuration {
        val builder =
            Configuration.Builder()
                .setExecutor(SynchronousExecutor())
                .setTaskExecutor(taskExecutor)
                .setGreedySchedulerEnabled(false)
                .setInitializationExceptionHandler { initializationException = it }
                .setProcessIsolationEnabled(isolationEnabled)
        if (defaultProcessName != null) {
            builder.setDefaultProcessName(defaultProcessName)
        }
        return builder.build()
    }

    // ---- Isolation ON + Unlocked + initialize() ----

    @Suppress("DEPRECATION")
    @Test
    fun initialize_isolatedUnlocked_defersUntilGetInstanceWithContext() {
        val isolatedConfig =
            buildConfig(
                isolationEnabled = true,
                defaultProcessName = "${context.packageName}:other_default_process",
            )

        WorkManager.initialize(context, isolatedConfig)
        assertThat(WorkManager.isInitialized()).isTrue()
        assertThat(WorkManagerImpl.isInitialized()).isTrue()
        assertThat(WorkManagerImpl.getInstance()).isNull()
        assertThat(WorkManagerImpl.getPendingConfiguration()).isSameInstanceAs(isolatedConfig)
        assertThat(WorkManagerImpl.getAssignedConfiguration()).isSameInstanceAs(isolatedConfig)

        // Calling initialize() again while pending throws.
        val pendingError =
            assertThrows(IllegalStateException::class.java) {
                WorkManager.initialize(context, isolatedConfig)
            }
        assertThat(pendingError.message).contains("already initialized")

        // No-arg getInstance() and .configuration do not materialize WorkManagerImpl.
        val noArgWrapper = WorkManager.getInstance()
        assertThat(noArgWrapper.configuration).isSameInstanceAs(isolatedConfig)
        assertThat(WorkManagerImpl.getInstance()).isNull()

        // getInstance(context) materializes eagerly while unlocked and binds the same wrapper.
        val resolvedWrapper = WorkManager.getInstance(context)
        assertThat(resolvedWrapper).isSameInstanceAs(noArgWrapper)
        val impl = WorkManagerImpl.getInstance()
        assertThat(impl).isNotNull()
        assertThat(WorkManagerImpl.getPendingConfiguration()).isNull()
        assertThat(WorkManagerImpl.getAssignedConfiguration()).isSameInstanceAs(isolatedConfig)
        assertThat(impl!!.configuration).isSameInstanceAs(isolatedConfig)
        assertThat(resolvedWrapper.configuration).isSameInstanceAs(isolatedConfig)

        // Calling initialize() again after materialization still throws.
        val materializedError =
            assertThrows(IllegalStateException::class.java) {
                WorkManager.initialize(context, isolatedConfig)
            }
        assertThat(materializedError.message).contains("already initialized")
    }

    @Suppress("DEPRECATION")
    @Test
    fun initialize_isolatedDefaultProcessUnlocked_defersAgnostically() {
        val isolatedConfig =
            buildConfig(isolationEnabled = true, defaultProcessName = context.packageName)

        WorkManager.initialize(context, isolatedConfig)
        assertThat(WorkManager.isInitialized()).isTrue()
        assertThat(WorkManagerImpl.getInstance()).isNull()
        assertThat(WorkManagerImpl.getPendingConfiguration()).isSameInstanceAs(isolatedConfig)

        val impl = WorkManagerImpl.getInstance(context)
        assertThat(impl).isNotNull()
        assertThat(WorkManagerImpl.getPendingConfiguration()).isNull()
        assertThat(impl.configuration).isSameInstanceAs(isolatedConfig)
        assertThat(WorkManager.getInstance(context).configuration).isSameInstanceAs(isolatedConfig)
    }

    @Suppress("DEPRECATION")
    @Test
    fun initialize_isolatedUnlocked_apiCallOnNoArgWrapperMaterializes() {
        val isolatedConfig = buildConfig(isolationEnabled = true)

        WorkManager.initialize(context, isolatedConfig)
        val wrapper = WorkManager.getInstance()
        assertThat(WorkManagerImpl.getInstance()).isNull()

        val request = OneTimeWorkRequest.Builder(TestWorker::class.java).build()
        wrapper.enqueue(request).result.get(TEST_TIMEOUT_SECONDS, TimeUnit.SECONDS)

        val impl = WorkManagerImpl.getInstance()
        assertThat(impl).isNotNull()
        assertThat(WorkManagerImpl.getPendingConfiguration()).isNull()
        assertThat(impl!!.configuration).isSameInstanceAs(isolatedConfig)
        assertThat(initializationException).isNull()
    }

    @Suppress("DEPRECATION")
    @Test
    fun initialize_directWorkManagerImplInitializeIsolated_populatesDeferredWrapper() {
        val isolatedConfig = buildConfig(isolationEnabled = true)

        WorkManagerImpl.initialize(context, isolatedConfig)
        assertThat(WorkManager.isInitialized()).isTrue()
        assertThat(WorkManagerImpl.getInstance()).isNull()
        assertThat(WorkManager.getInstance().configuration).isSameInstanceAs(isolatedConfig)
        assertThat(WorkManagerImpl.getInstance()).isNull()

        val wm = WorkManager.getInstance(context)
        assertThat(WorkManagerImpl.getInstance()).isNotNull()
        assertThat(wm.configuration).isSameInstanceAs(isolatedConfig)
    }

    // ---- Isolation ON + Locked (Direct Boot) + initialize() ----

    @Suppress("DEPRECATION")
    @Test
    fun initialize_isolatedLocked_defersAcrossGetInstanceAndMaterializesAfterUnlock() {
        shadowUserManager.setUserUnlocked(false)
        val isolatedConfig = buildConfig(isolationEnabled = true)

        WorkManager.initialize(context, isolatedConfig)
        assertThat(WorkManager.isInitialized()).isTrue()
        assertThat(WorkManagerImpl.getInstance()).isNull()
        assertThat(initializationException).isNull()

        // While locked, getInstance(context), getInstance(), and .configuration all stay deferred.
        val wrapper = WorkManager.getInstance(context)
        assertThat(WorkManager.getInstance()).isSameInstanceAs(wrapper)
        assertThat(wrapper.configuration).isSameInstanceAs(isolatedConfig)
        assertThat(WorkManagerImpl.getInstance()).isNull()
        assertThat(initializationException).isNull()

        // After unlock, getInstance(context) materializes cleanly without Direct Boot errors.
        shadowUserManager.setUserUnlocked(true)
        assertThat(WorkManager.getInstance(context)).isSameInstanceAs(wrapper)
        val impl = WorkManagerImpl.getInstance()
        assertThat(impl).isNotNull()
        assertThat(WorkManagerImpl.getPendingConfiguration()).isNull()
        assertThat(impl!!.configuration).isSameInstanceAs(isolatedConfig)
        impl.drainBackgroundTasks(taskExecutor)
        assertThat(initializationException).isNull()
    }

    @Suppress("DEPRECATION")
    @Test
    fun initialize_isolatedLocked_apiCallMaterializesAndReportsDirectBootException() {
        shadowUserManager.setUserUnlocked(false)
        val isolatedConfig = buildConfig(isolationEnabled = true)

        WorkManager.initialize(context, isolatedConfig)
        val wrapper = WorkManager.getInstance(context)
        assertThat(WorkManagerImpl.getInstance()).isNull()

        val request = OneTimeWorkRequest.Builder(TestWorker::class.java).build()
        wrapper.enqueue(request).result.get(TEST_TIMEOUT_SECONDS, TimeUnit.SECONDS)

        val impl = WorkManagerImpl.getInstance()
        assertThat(impl).isNotNull()
        impl!!.drainBackgroundTasks(taskExecutor)
        assertThat(initializationException).isInstanceOf(IllegalStateException::class.java)
        assertThat(initializationException!!.message).contains("direct boot")
    }

    @Suppress("DEPRECATION")
    @Test
    fun initialize_isolatedLocked_directWorkManagerImplGetInstanceMaterializes() {
        shadowUserManager.setUserUnlocked(false)
        val isolatedConfig = buildConfig(isolationEnabled = true)

        WorkManager.initialize(context, isolatedConfig)
        assertThat(WorkManagerImpl.getInstance()).isNull()

        val impl = WorkManagerImpl.getInstance(context)
        assertThat(impl).isNotNull()
        assertThat(WorkManagerImpl.getPendingConfiguration()).isNull()
        impl.drainBackgroundTasks(taskExecutor)
        assertThat(initializationException).isInstanceOf(IllegalStateException::class.java)
        assertThat(initializationException!!.message).contains("direct boot")
    }

    @Suppress("DEPRECATION")
    @Test
    fun initialize_isolatedAfterLockedGetInstance_preservesWrapperAndDefersUntilUnlock() {
        shadowUserManager.setUserUnlocked(false)
        val isolatedConfig = buildConfig(isolationEnabled = true)
        val preInitContext =
            object : ContextWrapper(context) {
                override fun getApplicationContext(): Context? = null
            }
        val initAppContext =
            object : ContextWrapper(context) {
                override fun getApplicationContext(): Context = this
            }

        val preInitWrapper = WorkManager.getInstance(preInitContext)
        assertThat(WorkManager.isInitialized()).isFalse()

        WorkManager.initialize(initAppContext, isolatedConfig)
        assertThat(WorkManager.isInitialized()).isTrue()
        assertThat(WorkManagerImpl.getInstance()).isNull()
        assertThat(WorkManager.getInstance()).isSameInstanceAs(preInitWrapper)
        assertThat(preInitWrapper.configuration).isSameInstanceAs(isolatedConfig)
        assertThat(WorkManagerImpl.getInstance()).isNull()

        // After unlock, invoking a WorkManager API on the existing wrapper exercises the updated
        // implSingletonSupplier and binds to the initialization application context.
        shadowUserManager.setUserUnlocked(true)
        val request = OneTimeWorkRequest.Builder(TestWorker::class.java).build()
        preInitWrapper.enqueue(request).result.get(TEST_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        val impl = WorkManagerImpl.getInstance()
        assertThat(impl).isNotNull()
        assertThat(impl!!.applicationContext).isSameInstanceAs(initAppContext)
        assertThat(impl.configuration).isSameInstanceAs(isolatedConfig)
        assertThat(WorkManager.getInstance(initAppContext)).isSameInstanceAs(preInitWrapper)
    }

    @Test
    fun initialize_isolatedAfterLockedGetInstance_updatesWrapperContextForDirectBootError() {
        shadowUserManager.setUserUnlocked(false)
        val isolatedConfig = buildConfig(isolationEnabled = true)
        var failUserService = false
        val preInitContext =
            object : ContextWrapper(context) {
                override fun getApplicationContext(): Context? = null

                override fun getSystemService(name: String): Any? =
                    if (failUserService && Context.USER_SERVICE == name) {
                        null
                    } else {
                        super.getSystemService(name)
                    }
            }
        val initDirectBootContext =
            object : ContextWrapper(context) {
                override fun isDeviceProtectedStorage(): Boolean = true

                override fun getApplicationContext(): Context = this
            }

        val wrapper = WorkManager.getInstance(preInitContext)
        // If onDeferredInitialized() failed to replace wrapper.context with initDirectBootContext,
        // getWorkManagerImplLocked() would query preInitContext (whose USER_SERVICE now returns
        // null), treat the user as unlocked, and fail to wrap the direct boot error.
        failUserService = true

        WorkManager.initialize(initDirectBootContext, isolatedConfig)
        val request = OneTimeWorkRequest.Builder(TestWorker::class.java).build()
        val error = assertThrows(IllegalStateException::class.java) { wrapper.enqueue(request) }
        assertThat(error.message).contains("WorkManager can't be accessed from direct boot")
        assertThat(error.cause).isInstanceOf(IllegalStateException::class.java)
        assertThat(error.cause!!.message)
            .contains("Cannot initialize WorkManager in direct boot mode")
    }

    // ---- Isolation ON + Configuration.Provider (locked and unlocked) ----

    @Suppress("DEPRECATION")
    @Test
    fun getInstance_isolatedProviderUnlocked_initializesEagerly() {
        val isolatedConfig =
            buildConfig(
                isolationEnabled = true,
                defaultProcessName = "${context.packageName}:other_default_process",
            )
        val providerContext = ProviderContext(context, isolatedConfig)

        assertThat(WorkManager.isInitialized()).isFalse()
        val wm = WorkManager.getInstance(providerContext)
        assertThat(WorkManager.isInitialized()).isTrue()
        assertThat(WorkManagerImpl.getInstance()).isNotNull()
        assertThat(WorkManagerImpl.getPendingConfiguration()).isNull()
        assertThat(wm.configuration).isSameInstanceAs(isolatedConfig)
        assertThat(providerContext.configCallCount.get()).isEqualTo(1)
    }

    @Suppress("DEPRECATION")
    @Test
    fun getInstance_isolatedProviderLocked_defersUntilUnlock() {
        shadowUserManager.setUserUnlocked(false)
        val isolatedConfig = buildConfig(isolationEnabled = true)
        val providerContext = ProviderContext(context, isolatedConfig)

        val wrapper = WorkManager.getInstance(providerContext)
        assertThat(WorkManager.isInitialized()).isFalse()
        assertThat(WorkManagerImpl.getInstance()).isNull()
        assertThat(providerContext.configCallCount.get()).isEqualTo(0)

        shadowUserManager.setUserUnlocked(true)
        assertThat(WorkManager.getInstance(providerContext)).isSameInstanceAs(wrapper)
        assertThat(WorkManager.isInitialized()).isTrue()
        assertThat(WorkManagerImpl.getInstance()).isNotNull()
        assertThat(providerContext.configCallCount.get()).isEqualTo(1)
        assertThat(wrapper.configuration).isSameInstanceAs(isolatedConfig)
    }

    @Suppress("DEPRECATION")
    @Test
    fun getInstance_isolatedProviderDirectImplCall_initializesImmediately() {
        val isolatedConfig = buildConfig(isolationEnabled = true)
        val providerContext = ProviderContext(context, isolatedConfig)

        val impl = WorkManagerImpl.getInstance(providerContext)
        assertThat(impl).isNotNull()
        assertThat(WorkManagerImpl.isInitialized()).isTrue()
        assertThat(WorkManagerImpl.getPendingConfiguration()).isNull()
        assertThat(impl.configuration).isSameInstanceAs(isolatedConfig)
    }

    @Test
    fun getInstance_isolatedProvider_whenCreationFails_doesNotStayInitialized() {
        val isolatedConfig = buildConfig(isolationEnabled = true)
        val failingProviderContext =
            object : ProviderContext(context, isolatedConfig) {
                override fun getResources(): Resources {
                    throw IllegalStateException("Simulated failure in createWorkManager")
                }
            }

        val error =
            assertThrows(IllegalStateException::class.java) {
                WorkManagerImpl.getInstance(failingProviderContext)
            }
        assertThat(error.message).contains("Simulated failure in createWorkManager")
        assertThat(WorkManagerImpl.isInitialized()).isFalse()
        assertThat(WorkManagerImpl.getPendingConfiguration()).isNull()
    }

    // ---- Isolation OFF (unlocked and locked) ----

    @Suppress("DEPRECATION")
    @Test
    fun initialize_nonIsolatedUnlocked_eagerlyInitializes() {
        val legacyConfig =
            buildConfig(
                isolationEnabled = false,
                defaultProcessName = "${context.packageName}:other_default_process",
            )

        WorkManager.initialize(context, legacyConfig)
        assertThat(WorkManager.isInitialized()).isTrue()
        val impl = WorkManagerImpl.getInstance()
        assertThat(impl).isNotNull()
        assertThat(WorkManagerImpl.getPendingConfiguration()).isNull()
        assertThat(WorkManager.getInstance(context).configuration).isSameInstanceAs(legacyConfig)
        assertThat(impl!!.configuration).isSameInstanceAs(legacyConfig)
    }

    @Suppress("DEPRECATION")
    @Test
    fun initialize_nonIsolatedLocked_eagerlyInitializesAndReportsDirectBootException() {
        shadowUserManager.setUserUnlocked(false)
        val legacyConfig = buildConfig(isolationEnabled = false)

        WorkManager.initialize(context, legacyConfig)
        assertThat(WorkManager.isInitialized()).isTrue()
        val impl = WorkManagerImpl.getInstance()
        assertThat(impl).isNotNull()
        assertThat(WorkManagerImpl.getPendingConfiguration()).isNull()
        impl!!.drainBackgroundTasks(taskExecutor)
        assertThat(initializationException).isInstanceOf(IllegalStateException::class.java)
        assertThat(initializationException!!.message).contains("direct boot")
    }

    @Suppress("DEPRECATION")
    @Test
    fun getInstance_nonIsolatedProviderLocked_defersUntilUnlock() {
        shadowUserManager.setUserUnlocked(false)
        val legacyConfig = buildConfig(isolationEnabled = false)
        val providerContext = ProviderContext(context, legacyConfig)

        val wrapper = WorkManager.getInstance(providerContext)
        assertThat(WorkManager.isInitialized()).isFalse()
        assertThat(WorkManagerImpl.getInstance()).isNull()
        assertThat(providerContext.configCallCount.get()).isEqualTo(0)

        shadowUserManager.setUserUnlocked(true)
        assertThat(WorkManager.getInstance(providerContext)).isSameInstanceAs(wrapper)
        assertThat(WorkManager.isInitialized()).isTrue()
        assertThat(WorkManagerImpl.getInstance()).isNotNull()
        assertThat(wrapper.configuration).isSameInstanceAs(legacyConfig)
    }

    // ---- Context retention, retry after failure, setDelegate, and reset ----

    @Test
    fun initialize_retainsInitializationContextForDeferredGetInstance() {
        val isolatedConfig = buildConfig(isolationEnabled = true)
        val initAppContext =
            object : ContextWrapper(context) {
                override fun getApplicationContext(): Context = this
            }
        val directBootCallerContext =
            object : ContextWrapper(context) {
                override fun isDeviceProtectedStorage(): Boolean = true

                override fun getApplicationContext(): Context = this
            }

        WorkManager.initialize(initAppContext, isolatedConfig)
        val impl = WorkManagerImpl.getInstance(directBootCallerContext)
        assertThat(impl).isNotNull()
        assertThat(impl.applicationContext).isSameInstanceAs(initAppContext)
    }

    @Suppress("DEPRECATION")
    @Test
    fun getInstance_afterIsolatedInitialize_whenCreationFails_preservesPendingConfiguration() {
        val isolatedConfig = buildConfig(isolationEnabled = true)
        var failResources = true
        val initContext =
            object : ContextWrapper(context) {
                override fun getResources(): Resources {
                    if (failResources) {
                        throw IllegalStateException("Simulated failure in createWorkManager")
                    }
                    return super.getResources()
                }

                override fun getApplicationContext(): Context = this
            }

        WorkManager.initialize(initContext, isolatedConfig)
        assertThat(WorkManager.isInitialized()).isTrue()

        val error =
            assertThrows(IllegalStateException::class.java) { WorkManager.getInstance(context) }
        assertThat(error.message).contains("Simulated failure in createWorkManager")
        assertThat(WorkManager.isInitialized()).isTrue()
        assertThat(WorkManagerImpl.getInstance()).isNull()
        assertThat(WorkManagerImpl.getPendingConfiguration()).isSameInstanceAs(isolatedConfig)

        failResources = false
        val wm = WorkManager.getInstance(context)
        assertThat(WorkManagerImpl.getInstance()).isNotNull()
        assertThat(WorkManagerImpl.getPendingConfiguration()).isNull()
        assertThat(wm.configuration).isSameInstanceAs(isolatedConfig)
    }

    @Suppress("DEPRECATION")
    @Test
    fun setDelegate_whileIsolatedPending_swapsWrapperAndRestoresDeferredFallbackOnNull() {
        val isolatedConfig = buildConfig(isolationEnabled = true)
        val delegateConfig = buildConfig(isolationEnabled = false)
        val delegateImpl =
            TestWorkManagerImpl(
                context,
                delegateConfig,
                WorkManagerTaskExecutor(delegateConfig.taskExecutor),
            )

        try {
            WorkManager.initialize(context, isolatedConfig)
            val initialWrapper = WorkManager.getInstance()
            assertThat(WorkManagerImpl.getPendingConfiguration()).isSameInstanceAs(isolatedConfig)

            // Setting a test delegate binds the active wrapper and overrides assigned config.
            WorkManagerImpl.setDelegate(delegateImpl)
            assertThat(WorkManager.getInstance(context)).isSameInstanceAs(initialWrapper)
            assertThat(WorkManagerImpl.getInstance(context)).isSameInstanceAs(delegateImpl)
            assertThat(WorkManagerImpl.getPendingConfiguration()).isNull()
            assertThat(WorkManagerImpl.getAssignedConfiguration()).isSameInstanceAs(delegateConfig)
            assertThat(initialWrapper.configuration).isSameInstanceAs(delegateConfig)

            val delegateError =
                assertThrows(IllegalStateException::class.java) {
                    WorkManager.initialize(context, isolatedConfig)
                }
            assertThat(delegateError.message).contains("already initialized")

            // Clearing the delegate restores a fresh deferred wrapper backed by pending config,
            // while keeping the previously bound wrapper pointing at delegateImpl.
            WorkManagerImpl.setDelegate(null)
            assertThat(WorkManager.isInitialized()).isTrue()
            assertThat(WorkManagerImpl.getInstance()).isNull()
            assertThat(WorkManagerImpl.getPendingConfiguration()).isSameInstanceAs(isolatedConfig)
            assertThat(WorkManagerImpl.getAssignedConfiguration()).isSameInstanceAs(isolatedConfig)
            assertThat(initialWrapper.configuration).isSameInstanceAs(delegateConfig)

            val restoredWrapper = WorkManager.getInstance()
            assertThat(restoredWrapper).isNotSameInstanceAs(initialWrapper)
            assertThat(restoredWrapper.configuration).isSameInstanceAs(isolatedConfig)
            assertThat(WorkManagerImpl.getInstance()).isNull()

            // Calling getInstance(context) while unlocked materializes the pending configuration.
            assertThat(WorkManager.getInstance(context)).isSameInstanceAs(restoredWrapper)
            val materialized = WorkManagerImpl.getInstance()
            assertThat(materialized).isNotNull()
            assertThat(materialized!!.configuration).isSameInstanceAs(isolatedConfig)
            assertThat(WorkManagerImpl.getPendingConfiguration()).isNull()
        } finally {
            try {
                WorkManagerImpl.setDelegate(null)
            } finally {
                delegateImpl.drainAndClose(taskExecutor)
            }
        }
    }

    @Suppress("DEPRECATION")
    @Test
    fun setDelegateNull_whileIsolatedPending_isIdempotentAndPreservesWrapper() {
        val isolatedConfig = buildConfig(isolationEnabled = true)

        WorkManager.initialize(context, isolatedConfig)
        val initialWrapper = WorkManager.getInstance()
        assertThat(WorkManagerImpl.getInstance()).isNull()

        // Calling setDelegate(null) with no prior delegate must preserve the deferred wrapper.
        WorkManagerImpl.setDelegate(null)
        assertThat(WorkManager.isInitialized()).isTrue()
        assertThat(WorkManagerImpl.getInstance()).isNull()
        assertThat(WorkManager.getInstance()).isSameInstanceAs(initialWrapper)
        assertThat(initialWrapper.configuration).isSameInstanceAs(isolatedConfig)

        // Calling setDelegate(null) again remains idempotent.
        WorkManagerImpl.setDelegate(null)
        assertThat(WorkManager.getInstance()).isSameInstanceAs(initialWrapper)
        assertThat(initialWrapper.configuration).isSameInstanceAs(isolatedConfig)

        // Materializing via getInstance(context) still binds the preserved wrapper.
        assertThat(WorkManager.getInstance(context)).isSameInstanceAs(initialWrapper)
        val impl = WorkManagerImpl.getInstance()
        assertThat(impl).isNotNull()
        assertThat(impl!!.configuration).isSameInstanceAs(isolatedConfig)
    }

    @Suppress("DEPRECATION")
    @Test
    fun initialize_isolatedWhenTestDelegateActive_isNoOpAndPreservesDelegate() {
        val isolatedConfig = buildConfig(isolationEnabled = true)
        val delegateConfig = buildConfig(isolationEnabled = false)
        val delegateImpl =
            TestWorkManagerImpl(
                context,
                delegateConfig,
                WorkManagerTaskExecutor(delegateConfig.taskExecutor),
            )

        try {
            WorkManagerImpl.setDelegate(delegateImpl)
            val delegateWrapper = WorkManager.getInstance(context)
            assertThat(delegateWrapper.configuration).isSameInstanceAs(delegateConfig)

            // When only a test delegate is active (sDelegatedInstance != null, sDefaultInstance ==
            // null), initialize() must be a no-op even with isolation enabled.
            WorkManager.initialize(context, isolatedConfig)
            assertThat(WorkManager.isInitialized()).isTrue()
            assertThat(WorkManagerImpl.getInstance()).isSameInstanceAs(delegateImpl)
            assertThat(WorkManagerImpl.getPendingConfiguration()).isNull()
            assertThat(WorkManagerImpl.getAssignedConfiguration()).isSameInstanceAs(delegateConfig)
            assertThat(WorkManager.getInstance(context)).isSameInstanceAs(delegateWrapper)
            assertThat(delegateWrapper.configuration).isSameInstanceAs(delegateConfig)
        } finally {
            try {
                WorkManagerImpl.setDelegate(null)
            } finally {
                delegateImpl.drainAndClose(taskExecutor)
            }
        }
    }

    @Suppress("DEPRECATION")
    @Test
    fun getInstance_reentrantProviderCallingIsolatedInitialize_throwsAndKeepsSingletonUsable() {
        val isolatedConfig = buildConfig(isolationEnabled = true)
        val reentrantProviderContext =
            object : ContextWrapper(context), Configuration.Provider {
                override val workManagerConfiguration: Configuration
                    get() {
                        WorkManager.initialize(this, isolatedConfig)
                        return isolatedConfig
                    }

                override fun getApplicationContext(): Context = this
            }

        val error =
            assertThrows(IllegalStateException::class.java) {
                WorkManager.getInstance(reentrantProviderContext)
            }
        assertThat(error.message).contains("already initialized")

        // The re-entrant initialize() succeeded before the outer getInstance() threw, so the
        // singleton wrapper must remain intact and usable rather than being rolled back to null.
        assertThat(WorkManager.isInitialized()).isTrue()
        assertThat(WorkManagerImpl.getInstance()).isNull()
        assertThat(WorkManagerImpl.getPendingConfiguration()).isSameInstanceAs(isolatedConfig)
        val deferredWrapper = WorkManager.getInstance()
        assertThat(deferredWrapper.configuration).isSameInstanceAs(isolatedConfig)
        assertThat(WorkManagerImpl.getInstance()).isNull()

        val resolvedWrapper = WorkManager.getInstance(context)
        assertThat(resolvedWrapper).isSameInstanceAs(deferredWrapper)
        val impl = WorkManagerImpl.getInstance()
        assertThat(impl).isNotNull()
        assertThat(impl!!.configuration).isSameInstanceAs(isolatedConfig)
    }

    @Suppress("DEPRECATION")
    @Test
    fun getInstance_reentrantProviderCallingNonIsolatedInitialize_throwsAndKeepsSingletonUsable() {
        val nonIsolatedConfig = buildConfig(isolationEnabled = false)
        val reentrantProviderContext =
            object : ContextWrapper(context), Configuration.Provider {
                override val workManagerConfiguration: Configuration
                    get() {
                        WorkManager.initialize(this, nonIsolatedConfig)
                        return nonIsolatedConfig
                    }

                override fun getApplicationContext(): Context = this
            }

        val error =
            assertThrows(IllegalStateException::class.java) {
                WorkManager.getInstance(reentrantProviderContext)
            }
        assertThat(error.message).contains("already initialized")

        // The re-entrant non-isolated initialize() eagerly initialized WorkManagerImpl and bound
        // the wrapper before the outer getInstance() threw, so the singleton wrapper must remain
        // intact rather than being rolled back to null.
        assertThat(WorkManager.isInitialized()).isTrue()
        val impl = WorkManagerImpl.getInstance()
        assertThat(impl).isNotNull()
        assertThat(WorkManagerImpl.getPendingConfiguration()).isNull()
        val wrapper = WorkManager.getInstance()
        assertThat(wrapper.configuration).isSameInstanceAs(nonIsolatedConfig)
        assertThat(WorkManager.getInstance(context)).isSameInstanceAs(wrapper)
        assertThat(impl!!.configuration).isSameInstanceAs(nonIsolatedConfig)
    }

    @Suppress("DEPRECATION")
    @Test
    fun getInstance_afterIsolatedInit_reentrantGetInstanceDuringCreation_buildsSingleInstance() {
        shadowUserManager.setUserUnlocked(false)
        val synchronousExecutor = SynchronousExecutor()
        val reentrantErrors = mutableListOf<Throwable>()
        val reentrantCalls = AtomicInteger(0)
        val isolatedConfig =
            Configuration.Builder()
                .setExecutor(synchronousExecutor)
                .setTaskExecutor(synchronousExecutor)
                .setGreedySchedulerEnabled(false)
                .setProcessIsolationEnabled(true)
                .setInitializationExceptionHandler {
                    if (reentrantCalls.getAndIncrement() == 0) {
                        try {
                            WorkManagerImpl.getInstance(context)
                        } catch (reentrantError: Throwable) {
                            reentrantErrors.add(reentrantError)
                        }
                    }
                }
                .build()

        WorkManager.initialize(context, isolatedConfig)
        val wrapper = WorkManager.getInstance()
        assertThat(WorkManagerImpl.getInstance()).isNull()

        // ForceStopRunnable runs inline on SynchronousExecutor while locked and invokes the
        // InitializationExceptionHandler synchronously inside createWorkManager(). Clearing pending
        // state before initializeEagerLocked() prevents the re-entrant getInstance(context) from
        // constructing a second WorkManagerImpl or leaving WorkManagerWrapper out of sync.
        val impl = WorkManagerImpl.getInstance(context)
        assertThat(reentrantCalls.get()).isEqualTo(1)
        assertThat(reentrantErrors).hasSize(1)
        assertThat(reentrantErrors.single()).isInstanceOf(IllegalStateException::class.java)
        assertThat(reentrantErrors.single().message).contains("not initialized properly")
        assertThat(WorkManagerImpl.getInstance()).isSameInstanceAs(impl)
        assertThat(WorkManager.getInstance(context)).isSameInstanceAs(wrapper)

        val request = OneTimeWorkRequest.Builder(TestWorker::class.java).build()
        wrapper.enqueue(request).result.get(TEST_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        assertThat(WorkManagerImpl.getInstance()).isSameInstanceAs(impl)
    }

    @Suppress("DEPRECATION")
    @Test
    fun snapshotAndResetForTesting_restoresDelegateOnlyAndPendingStatesAccurately() {
        val delegateConfig = buildConfig(isolationEnabled = false)
        val isolatedConfig = buildConfig(isolationEnabled = true)
        val delegateImpl =
            TestWorkManagerImpl(
                context,
                delegateConfig,
                WorkManagerTaskExecutor(delegateConfig.taskExecutor),
            )

        try {
            // 1. Delegate-only state (sDefaultInstance == null, sDelegatedInstance == delegateImpl)
            WorkManagerImpl.setDelegate(delegateImpl)
            val restoreDelegateOnly = WorkManagerImpl.snapshotAndResetForTesting()
            assertThat(WorkManager.isInitialized()).isFalse()

            restoreDelegateOnly.run()
            assertThat(WorkManagerImpl.getInstance()).isSameInstanceAs(delegateImpl)
            // Must not promote delegateImpl to sDefaultInstance: initialize() stays a no-op.
            WorkManager.initialize(context, isolatedConfig)
            assertThat(WorkManagerImpl.getInstance()).isSameInstanceAs(delegateImpl)
            assertThat(WorkManagerImpl.getPendingConfiguration()).isNull()

            // 2. Pending deferred state
            WorkManagerImpl.resetInstanceForTesting()
            WorkManager.initialize(context, isolatedConfig)
            val restorePending = WorkManagerImpl.snapshotAndResetForTesting()
            assertThat(WorkManager.isInitialized()).isFalse()

            restorePending.run()
            assertThat(WorkManager.isInitialized()).isTrue()
            assertThat(WorkManagerImpl.getInstance()).isNull()
            assertThat(WorkManagerImpl.getPendingConfiguration()).isSameInstanceAs(isolatedConfig)
            assertThat(WorkManager.getInstance().configuration).isSameInstanceAs(isolatedConfig)
        } finally {
            try {
                WorkManagerImpl.resetInstanceForTesting()
            } finally {
                delegateImpl.drainAndClose(taskExecutor)
            }
        }
    }

    @Suppress("DEPRECATION")
    @Test
    fun configuration_onDeferredProviderWrapper_materializesWorkManager() {
        shadowUserManager.setUserUnlocked(false)
        val providerConfig = buildConfig(isolationEnabled = true)
        val providerContext = ProviderContext(context, providerConfig)

        val wrapper = WorkManager.getInstance(providerContext)
        assertThat(WorkManager.isInitialized()).isFalse()
        assertThat(WorkManagerImpl.getInstance()).isNull()

        // Reading .configuration on a deferred Configuration.Provider wrapper (with no pending
        // initialize() configuration) falls through to getWorkManagerImplLocked() and materializes.
        shadowUserManager.setUserUnlocked(true)
        assertThat(wrapper.configuration).isSameInstanceAs(providerConfig)
        assertThat(WorkManager.isInitialized()).isTrue()
        assertThat(WorkManagerImpl.getInstance()).isNotNull()
        assertThat(providerContext.configCallCount.get()).isEqualTo(1)
    }

    @Suppress("DEPRECATION")
    @Test
    fun resetInstanceForTesting_clearsPendingStateAndStaleWrapperFailsFastOnConfiguration() {
        val isolatedConfig1 = buildConfig(isolationEnabled = true)
        val isolatedConfig2 = buildConfig(isolationEnabled = true)

        WorkManager.initialize(context, isolatedConfig1)
        val staleWrapper = WorkManager.getInstance()
        assertThat(staleWrapper.configuration).isSameInstanceAs(isolatedConfig1)

        WorkManagerImpl.resetInstanceForTesting()
        assertThat(WorkManager.isInitialized()).isFalse()
        assertThat(WorkManagerImpl.getPendingConfiguration()).isNull()
        assertThat(WorkManagerImpl.getAssignedConfiguration()).isNull()

        // Even after re-initializing with a new isolated config, the stale wrapper must fail fast.
        WorkManager.initialize(context, isolatedConfig2)
        assertThrows(IllegalStateException::class.java) { staleWrapper.configuration }
        assertThat(WorkManagerImpl.getInstance()).isNull()

        val freshWrapper = WorkManager.getInstance()
        assertThat(freshWrapper).isNotSameInstanceAs(staleWrapper)
        assertThat(freshWrapper.configuration).isSameInstanceAs(isolatedConfig2)
    }

    @Test
    fun initialize_isolatedWithNullApplicationContext_throwsWithoutLeavingPendingState() {
        val isolatedConfig = buildConfig(isolationEnabled = true)
        val nullAppContext =
            object : ContextWrapper(context) {
                override fun getApplicationContext(): Context? = null
            }

        assertThrows(IllegalStateException::class.java) {
            WorkManager.initialize(nullAppContext, isolatedConfig)
        }
        assertThat(WorkManager.isInitialized()).isFalse()
        assertThat(WorkManagerImpl.getPendingConfiguration()).isNull()
        assertThat(WorkManagerImpl.getAssignedConfiguration()).isNull()
    }
}
