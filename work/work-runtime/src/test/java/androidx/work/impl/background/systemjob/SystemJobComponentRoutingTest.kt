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

import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.os.UserManager
import androidx.work.Configuration
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.impl.ProcessIsolationConfigurationException
import androidx.work.impl.WorkManagerImpl
import androidx.work.impl.background.systemalarm.RescheduleReceiver
import androidx.work.impl.close
import androidx.work.impl.diagnostics.DiagnosticsReceiver
import androidx.work.impl.model.generationalId
import com.google.common.truth.Truth.assertThat
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [24, Config.TARGET_SDK])
class SystemJobComponentRoutingTest {

    private lateinit var harness: SystemJobIsolationTestHarness

    @Before
    fun setUp() {
        harness = SystemJobIsolationTestHarness()
    }

    @After
    fun tearDown() {
        harness.tearDown()
    }

    @Test
    fun converter_explicitComponent_setsTargetJobServiceComponent() {
        val customComponent = harness.component(TestIsolatedJobService::class.java)
        val converter = SystemJobInfoConverter(customComponent, harness.fixedClock, false, false)

        assertThat(converter.convert(harness.workSpec("work-custom"), 42).service)
            .isEqualTo(customComponent)
        assertThat(converter.workServiceComponent).isEqualTo(customComponent)
    }

    @Test
    fun converter_defaultConstructor_targetsSystemJobService() {
        val defaultComponent = harness.component(SystemJobService::class.java)
        val converter = SystemJobInfoConverter(harness.context, harness.fixedClock, false, false)

        assertThat(converter.convert(harness.workSpec("work-default"), 7).service)
            .isEqualTo(defaultComponent)
        assertThat(converter.workServiceComponent).isEqualTo(defaultComponent)
    }

    @Test
    fun systemJobScheduler_isolationEnabled_routesJobsToDeclaredProcessService() {
        val expectedComponent = harness.component(TestIsolatedJobService::class.java)
        harness.installManifest(
            harness.service(TestIsolatedJobService::class.java),
            harness.service(
                OtherProcessIsolatedJobService::class.java,
                "${harness.packageName}:other",
            ),
        )
        val scheduler = harness.createScheduler()
        assertThat(scheduler.workServiceComponent).isEqualTo(expectedComponent)

        scheduler.schedule(harness.insertWorkSpec("work-isolated"))

        assertThat(harness.activeWmJobs.map { it.service }).containsExactly(expectedComponent)
    }

    @Test
    fun systemJobScheduler_isolationEnabled_fgsRedelayRoutesToDeclaredProcessService() {
        val expectedComponent = harness.component(TestIsolatedJobService::class.java)
        harness.installManifest(harness.service(TestIsolatedJobService::class.java))
        val scheduler = harness.createScheduler()
        val workSpec = harness.insertWorkSpec("work-fgs")
        scheduler.schedule(workSpec)

        harness.database.workSpecDao().setState(WorkInfo.State.RUNNING, workSpec.id)
        val generationalId = workSpec.generationalId()
        scheduler.onForegroundChanged(generationalId, true)
        try {
            assertThat(harness.activeWmJobs).hasSize(1)
            assertThat(harness.activeWmJobs[0].service).isEqualTo(expectedComponent)
            assertThat(harness.activeWmJobs[0].minLatencyMillis)
                .isEqualTo(SystemJobScheduler.FGS_JOB_DELAY_MILLIS)
        } finally {
            scheduler.onForegroundChanged(generationalId, false)
        }
    }

    @Test
    fun systemJobScheduler_isolationEnabled_missingServiceFailsFast() {
        installOnlyOtherProcessService()

        val error =
            assertThrows(ProcessIsolationConfigurationException::class.java) {
                harness.createScheduler(ctx = harness.context)
            }
        assertThat(error).hasMessageThat().contains(harness.packageName)
    }

    @Test
    fun testWorkManagerImpl_isolationEnabled_missingServiceFailsFastAtInit() {
        installOnlyOtherProcessService()

        val error =
            assertThrows(ProcessIsolationConfigurationException::class.java) {
                harness.createWorkManager()
            }
        assertThat(error).hasMessageThat().contains(harness.packageName)
    }

    @Test
    fun initialize_isolationEnabled_missingServiceFailsFast() {
        installOnlyOtherProcessService()

        val error =
            assertThrows(ProcessIsolationConfigurationException::class.java) {
                WorkManager.initialize(harness.context, harness.configuration())
            }
        assertThat(error).hasMessageThat().contains(harness.packageName)
        assertThat(WorkManager.isInitialized()).isFalse()
    }

    @Test
    fun serviceAndReceiverEntrypoints_doNotSwallowConfigurationException() {
        installOnlyOtherProcessService()
        val providerContext = ProviderContext(harness.context, harness.configuration())

        ProviderSystemJobService.providerContext = providerContext
        try {
            assertThrows(ProcessIsolationConfigurationException::class.java) {
                Robolectric.buildService(ProviderSystemJobService::class.java).create()
            }
        } finally {
            ProviderSystemJobService.providerContext = null
        }
        assertThrows(ProcessIsolationConfigurationException::class.java) {
            RescheduleReceiver().onReceive(providerContext, Intent(Intent.ACTION_BOOT_COMPLETED))
        }
        assertThrows(ProcessIsolationConfigurationException::class.java) {
            DiagnosticsReceiver()
                .onReceive(providerContext, Intent("androidx.work.diagnostics.REQUEST_DIAGNOSTICS"))
        }
    }

    @Test
    fun workManagerWrapper_directBootLocked_doesNotWrapConfigurationException() {
        installOnlyOtherProcessService()
        val providerContext = ProviderContext(harness.context, harness.configuration())
        val shadowUserManager = shadowOf(harness.context.getSystemService(UserManager::class.java))
        shadowUserManager.setUserUnlocked(false)
        try {
            val wrapper = WorkManager.getInstance(providerContext)
            @Suppress("DEPRECATION") assertThat(WorkManagerImpl.getInstance()).isNull()

            val error =
                assertThrows(ProcessIsolationConfigurationException::class.java) {
                    wrapper.cancelAllWork()
                }
            assertThat(error).hasMessageThat().contains(harness.packageName)
            assertThat(error).hasMessageThat().doesNotContain("direct boot")
        } finally {
            shadowUserManager.setUserUnlocked(true)
        }
    }

    @Test
    fun systemJobScheduler_isolationDisabled_targetsSystemJobServiceWithoutDiscovery() {
        val legacyComponent = harness.component(SystemJobService::class.java)
        installOnlyOtherProcessService()

        val scheduler = harness.createScheduler(harness.configuration(isolationEnabled = false))
        assertThat(scheduler.workServiceComponent).isEqualTo(legacyComponent)

        scheduler.schedule(harness.insertWorkSpec("work-legacy"))

        assertThat(harness.activeWmJobs.map { it.service }).containsExactly(legacyComponent)
    }

    @Test
    fun systemJobScheduler_onToOffRollback_routesNewJobsBackToSystemJobService() {
        val isolatedComponent = harness.component(TestIsolatedJobService::class.java)
        val legacyComponent = harness.component(SystemJobService::class.java)
        harness.installManifest(harness.service(TestIsolatedJobService::class.java))

        harness
            .createScheduler(harness.configuration(isolationEnabled = true))
            .schedule(harness.insertWorkSpec("work-while-isolated"))
        harness
            .createScheduler(harness.configuration(isolationEnabled = false))
            .schedule(harness.insertWorkSpec("work-after-rollback"))

        assertThat(harness.activeWmJobs.map { it.service })
            .containsExactly(isolatedComponent, legacyComponent)
    }

    @Test
    fun createBestAvailableBackgroundScheduler_isolationEnabled_stockSystemJobServiceInDefaultProcess() {
        val legacyComponent = harness.component(SystemJobService::class.java)
        harness.installManifest(harness.service(SystemJobService::class.java))

        harness.createWorkManager().use { wm ->
            assertThat(wm.systemJobScheduler().workServiceComponent).isEqualTo(legacyComponent)
            assertThat(harness.context.packageManager.getComponentEnabledSetting(legacyComponent))
                .isEqualTo(PackageManager.COMPONENT_ENABLED_STATE_DEFAULT)
        }
    }

    @Test
    fun createBestAvailableBackgroundScheduler_isolationEnabled_targetsResolvedComponentWithoutMutatingPm() {
        val legacyComponent = harness.component(SystemJobService::class.java)
        val isolatedComponent = harness.component(TestIsolatedJobService::class.java)
        harness.installManifest(
            harness.service(TestIsolatedJobService::class.java),
            harness.service(SystemJobService::class.java),
        )

        harness.createWorkManager().use { wm ->
            assertThat(wm.systemJobScheduler().workServiceComponent).isEqualTo(isolatedComponent)
            assertThat(harness.context.packageManager.getComponentEnabledSetting(legacyComponent))
                .isEqualTo(PackageManager.COMPONENT_ENABLED_STATE_DEFAULT)
            assertThat(harness.context.packageManager.getComponentEnabledSetting(isolatedComponent))
                .isEqualTo(PackageManager.COMPONENT_ENABLED_STATE_DEFAULT)
        }
    }

    @Test
    fun createBestAvailableBackgroundScheduler_isolationDisabled_enablesSystemJobService() {
        val legacyComponent = harness.component(SystemJobService::class.java)
        harness.installManifest(harness.service(SystemJobService::class.java, enabled = false))

        harness.createWorkManager(harness.configuration(isolationEnabled = false)).use { wm ->
            assertThat(wm.systemJobScheduler().workServiceComponent).isEqualTo(legacyComponent)
            assertThat(harness.context.packageManager.getComponentEnabledSetting(legacyComponent))
                .isEqualTo(PackageManager.COMPONENT_ENABLED_STATE_ENABLED)
        }
    }

    @Test
    fun createBestAvailableBackgroundScheduler_upgradedInstallOptOut_clearsStaleEnabledOverrideBeforeDiscovery() {
        val legacyComponent = harness.component(SystemJobService::class.java)
        val pm = harness.context.packageManager
        harness.installManifest(harness.service(SystemJobService::class.java, enabled = false))

        harness.createWorkManager(harness.configuration(isolationEnabled = false)).close()
        assertThat(pm.getComponentEnabledSetting(legacyComponent))
            .isEqualTo(PackageManager.COMPONENT_ENABLED_STATE_ENABLED)

        assertThrows(ProcessIsolationConfigurationException::class.java) {
            harness.createWorkManager()
        }
        assertThat(pm.getComponentEnabledSetting(legacyComponent))
            .isEqualTo(PackageManager.COMPONENT_ENABLED_STATE_DEFAULT)
    }

    @Test
    fun systemJobScheduler_directConstructor_upgradedInstallOptOut_clearsStaleEnabledOverrideBeforeDiscovery() {
        val legacyComponent = harness.component(SystemJobService::class.java)
        val pm = harness.context.packageManager
        harness.installManifest(harness.service(SystemJobService::class.java, enabled = false))
        pm.setComponentEnabledSetting(
            legacyComponent,
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
            PackageManager.DONT_KILL_APP,
        )

        assertThrows(ProcessIsolationConfigurationException::class.java) {
            harness.createScheduler(ctx = harness.context)
        }
        assertThat(pm.getComponentEnabledSetting(legacyComponent))
            .isEqualTo(PackageManager.COMPONENT_ENABLED_STATE_DEFAULT)
    }

    @Test
    fun systemJobScheduler_isolationEnabled_preservesExplicitRuntimeDisabledOverride() {
        val legacyComponent = harness.component(SystemJobService::class.java)
        val pm = harness.context.packageManager
        harness.installManifest(harness.service(SystemJobService::class.java, enabled = true))
        pm.setComponentEnabledSetting(
            legacyComponent,
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            PackageManager.DONT_KILL_APP,
        )

        assertThrows(ProcessIsolationConfigurationException::class.java) {
            harness.createScheduler(ctx = harness.context)
        }
        assertThat(pm.getComponentEnabledSetting(legacyComponent))
            .isEqualTo(PackageManager.COMPONENT_ENABLED_STATE_DISABLED)
    }

    @Test
    fun createBestAvailableBackgroundScheduler_upgradedInstallStockService_resetsOverrideAndStillResolves() {
        val legacyComponent = harness.component(SystemJobService::class.java)
        val pm = harness.context.packageManager
        harness.installManifest(harness.service(SystemJobService::class.java, enabled = true))
        pm.setComponentEnabledSetting(
            legacyComponent,
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
            PackageManager.DONT_KILL_APP,
        )

        harness.createWorkManager().use { wm ->
            assertThat(wm.systemJobScheduler().workServiceComponent).isEqualTo(legacyComponent)
            assertThat(pm.getComponentEnabledSetting(legacyComponent))
                .isEqualTo(PackageManager.COMPONENT_ENABLED_STATE_DEFAULT)
        }
    }

    private fun installOnlyOtherProcessService() {
        harness.installManifest(
            harness.service(
                OtherProcessIsolatedJobService::class.java,
                "${harness.packageName}:other",
            )
        )
    }

    private fun WorkManagerImpl.systemJobScheduler(): SystemJobScheduler =
        schedulers.filterIsInstance<SystemJobScheduler>().single()

    private inline fun <T> WorkManagerImpl.use(block: (WorkManagerImpl) -> T): T =
        try {
            block(this)
        } finally {
            close()
        }

    private class ProviderContext(
        base: Context,
        override val workManagerConfiguration: Configuration,
    ) : ContextWrapper(base), Configuration.Provider {
        override fun getApplicationContext(): Context = this
    }

    internal class ProviderSystemJobService : SystemJobService() {
        override fun getApplicationContext(): Context =
            providerContext ?: super.getApplicationContext()

        companion object {
            var providerContext: Context? = null
        }
    }

    internal class TestIsolatedJobService : SystemJobService()

    internal class OtherProcessIsolatedJobService : SystemJobService()
}
