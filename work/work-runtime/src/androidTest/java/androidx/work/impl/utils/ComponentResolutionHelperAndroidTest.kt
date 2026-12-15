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

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import androidx.work.impl.ProcessIsolationConfigurationException
import androidx.work.impl.background.systemjob.SystemJobService
import com.google.common.truth.Truth.assertThat
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class ComponentResolutionHelperAndroidTest {

    private lateinit var context: Context
    private lateinit var packageName: String

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        packageName = context.packageName
        resetAllComponentStates()
        ComponentResolutionHelper.clearCacheForTesting()
    }

    @After
    fun tearDown() {
        resetAllComponentStates()
        ComponentResolutionHelper.clearCacheForTesting()
    }

    @Test
    fun discover_realManifest_resolvesMainAndIsolatedWorkerAndIgnoresDisabledAndThirdParty() {
        val services = ComponentResolutionHelper.getDeclaredJobServices(context)

        assertThat(services)
            .containsExactly(
                packageName,
                ComponentName(packageName, SystemJobService::class.java.name),
                "$packageName:isolated_worker",
                ComponentName(packageName, TestIsolatedWorkerJobService::class.java.name),
            )
            .inOrder()
        assertThat(ComponentResolutionHelper.resolveCurrentProcessJobService(context))
            .isEqualTo(ComponentName(packageName, SystemJobService::class.java.name))
        assertThat(
                ComponentResolutionHelper.resolveJobServiceForProcess(context, ":isolated_worker")
            )
            .isEqualTo(ComponentName(packageName, TestIsolatedWorkerJobService::class.java.name))
    }

    @Test
    fun resolveJobServiceForProcess_manifestDisabledService_throwsConfigurationException() {
        assertThrows(ProcessIsolationConfigurationException::class.java) {
            ComponentResolutionHelper.resolveJobServiceForProcess(context, ":isolated_disabled")
        }
    }

    @Test
    fun discover_realManifest_respectsRuntimeComponentEnabledSettingToggles() {
        val disabledComponent =
            ComponentName(packageName, TestDisabledIsolatedJobService::class.java.name)
        val workerComponent =
            ComponentName(packageName, TestIsolatedWorkerJobService::class.java.name)

        context.packageManager.setComponentEnabledSetting(
            disabledComponent,
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
            PackageManager.DONT_KILL_APP,
        )
        context.packageManager.setComponentEnabledSetting(
            workerComponent,
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            PackageManager.DONT_KILL_APP,
        )
        ComponentResolutionHelper.clearCacheForTesting()

        val services = ComponentResolutionHelper.getDeclaredJobServices(context)
        assertThat(services)
            .containsExactly(
                packageName,
                ComponentName(packageName, SystemJobService::class.java.name),
                "$packageName:isolated_disabled",
                disabledComponent,
            )
            .inOrder()
    }

    @Test
    fun discover_realManifest_customSubclassOverridesBuiltInSystemJobServiceWithoutMutatingPm() {
        val overrideComponent =
            ComponentName(packageName, TestMainOverrideIsolatedJobService::class.java.name)
        val legacyComponent = ComponentName(packageName, SystemJobService::class.java.name)
        val legacyStateBefore = context.packageManager.getComponentEnabledSetting(legacyComponent)

        context.packageManager.setComponentEnabledSetting(
            overrideComponent,
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
            PackageManager.DONT_KILL_APP,
        )
        ComponentResolutionHelper.clearCacheForTesting()

        assertThat(ComponentResolutionHelper.getDeclaredJobServices(context))
            .containsExactly(
                packageName,
                overrideComponent,
                "$packageName:isolated_worker",
                ComponentName(packageName, TestIsolatedWorkerJobService::class.java.name),
            )
            .inOrder()
        assertThat(ComponentResolutionHelper.resolveCurrentProcessJobService(context))
            .isEqualTo(overrideComponent)
        assertThat(context.packageManager.getComponentEnabledSetting(legacyComponent))
            .isEqualTo(legacyStateBefore)
    }

    private fun resetAllComponentStates() {
        resetComponentState(SystemJobService::class.java)
        resetComponentState(TestIsolatedWorkerJobService::class.java)
        resetComponentState(TestDisabledIsolatedJobService::class.java)
        resetComponentState(TestMainOverrideIsolatedJobService::class.java)
    }

    private fun resetComponentState(serviceClass: Class<*>) {
        context.packageManager.setComponentEnabledSetting(
            ComponentName(packageName, serviceClass.name),
            PackageManager.COMPONENT_ENABLED_STATE_DEFAULT,
            PackageManager.DONT_KILL_APP,
        )
    }
}

class TestIsolatedWorkerJobService : SystemJobService()

class TestDisabledIsolatedJobService : SystemJobService()

class TestMainOverrideIsolatedJobService : SystemJobService()
