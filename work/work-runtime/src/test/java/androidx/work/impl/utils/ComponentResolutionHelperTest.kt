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

import android.app.job.JobParameters
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Bundle
import androidx.test.core.app.ApplicationProvider
import androidx.work.impl.ProcessIsolationConfigurationException
import androidx.work.impl.background.systemjob.SystemJobService
import com.google.common.truth.Truth.assertThat
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.eq
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.mockito.stubbing.OngoingStubbing
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [24, 33, Config.TARGET_SDK])
class ComponentResolutionHelperTest {

    private lateinit var context: Context
    private lateinit var packageName: String

    @Before
    fun setUp() {
        ComponentResolutionHelper.clearCacheForTesting()
        context = ApplicationProvider.getApplicationContext()
        packageName = context.packageName
    }

    @After
    fun tearDown() {
        ComponentResolutionHelper.clearCacheForTesting()
    }

    @Test
    fun discover_multipleIsolatedServices_sortsLexicographicallyAndNormalizesProcessNames() {
        installWorkManagerServices(
            context,
            service(WorkerZJobService::class.java, "$packageName:z_worker"),
            service(SystemJobService::class.java, packageName),
            service(WorkerAJobService::class.java, "$packageName:a_worker"),
        )

        val map = ComponentResolutionHelper.getDeclaredJobServices(context)
        assertThat(map.keys.toList())
            .containsExactly(packageName, "$packageName:a_worker", "$packageName:z_worker")
            .inOrder()
        assertThat(ComponentResolutionHelper.resolveJobServiceForProcess(context, ":a_worker"))
            .isEqualTo(ComponentName(packageName, WorkerAJobService::class.java.name))
        assertThat(
                ComponentResolutionHelper.resolveJobServiceForProcess(
                    context,
                    "$packageName:z_worker",
                )
            )
            .isEqualTo(ComponentName(packageName, WorkerZJobService::class.java.name))
        assertThrows(UnsupportedOperationException::class.java) {
            @Suppress("UNCHECKED_CAST")
            (map as MutableMap<String, ComponentName>)["$packageName:injected"] =
                ComponentName(packageName, WorkerAJobService::class.java.name)
        }
    }

    @Test
    fun discover_ignoresUnrelatedThirdPartyJobServices() {
        installWorkManagerServices(
            context,
            service(SystemJobService::class.java, packageName),
            service(
                UnrelatedThirdPartyJobService::class.java,
                "$packageName:third_party",
                metaData = isolationMetadata(),
            ),
        )

        assertThat(ComponentResolutionHelper.getDeclaredJobServices(context).keys)
            .containsExactly(packageName)
        val error =
            assertThrows(ProcessIsolationConfigurationException::class.java) {
                ComponentResolutionHelper.resolveJobServiceForProcess(
                    context,
                    "$packageName:third_party",
                )
            }
        assertThat(error).hasMessageThat().contains("$packageName:third_party")
        assertThat(error).hasMessageThat().contains(JobService.PERMISSION_BIND)
    }

    @Test
    fun discover_respectsManifestAndRuntimeEnabledStates() {
        val runtimeDisabled = ComponentName(packageName, WorkerZJobService::class.java.name)
        val runtimeEnabled = ComponentName(packageName, RuntimeEnabledJobService::class.java.name)

        installWorkManagerServices(
            context,
            service(SystemJobService::class.java, packageName, enabled = true),
            service(
                WorkerAJobService::class.java,
                "$packageName:disabled_manifest",
                enabled = false,
            ),
            service(WorkerZJobService::class.java, "$packageName:disabled_runtime", enabled = true),
            service(
                RuntimeEnabledJobService::class.java,
                "$packageName:enabled_runtime",
                enabled = false,
            ),
        )
        context.packageManager.setComponentEnabledSetting(
            runtimeDisabled,
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            PackageManager.DONT_KILL_APP,
        )
        context.packageManager.setComponentEnabledSetting(
            runtimeEnabled,
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
            PackageManager.DONT_KILL_APP,
        )

        assertThat(ComponentResolutionHelper.getDeclaredJobServices(context).keys)
            .containsExactly(packageName, "$packageName:enabled_runtime")
            .inOrder()
    }

    @Test
    fun discover_isReadOnlyAndDoesNotCallComponentEnabledSettingApis() {
        val pkg = "com.example.noextraipc"
        val (mockContext, mockPm) =
            mockPmContext(
                pkg,
                service(SystemJobService::class.java, pkg, pkgName = pkg),
                service(WorkerAJobService::class.java, pkg, pkgName = pkg),
                service(
                    UnrelatedThirdPartyJobService::class.java,
                    "$pkg:third_party",
                    pkgName = pkg,
                ),
            )

        assertThat(ComponentResolutionHelper.resolveJobServiceForProcess(mockContext, pkg))
            .isEqualTo(ComponentName(pkg, WorkerAJobService::class.java.name))
        verify(mockPm, never()).getComponentEnabledSetting(any())
        verify(mockPm, never()).setComponentEnabledSetting(any(), anyInt(), anyInt())
    }

    @Test
    fun discover_isolatedSplitsFallback_usesMetadataOnlyForUnloadableClasses() {
        val splitWithMeta = "com.example.split.DynamicIsolatedJobService"
        val splitWithoutMeta = "com.example.split.DynamicOtherJobService"
        installWorkManagerServices(
            context,
            service(SystemJobService::class.java, packageName),
            service(splitWithMeta, "$packageName:split_worker", metaData = isolationMetadata()),
            service(splitWithoutMeta, "$packageName:split_other"),
        )
        assertThat(ComponentResolutionHelper.getDeclaredJobServices(context).keys)
            .containsExactly(packageName, "$packageName:split_worker")
            .inOrder()
        assertThat(ComponentResolutionHelper.resolveJobServiceForProcess(context, ":split_worker"))
            .isEqualTo(ComponentName(packageName, splitWithMeta))
    }

    @Test
    fun discover_linkageErrorFallback_usesIsolationMetadata() {
        val pkg = "com.example.linkage"
        val linkageWithMeta = "com.example.broken.LinkageWithMetaJobService"
        val linkageWithoutMeta = "com.example.broken.LinkageWithoutMetaJobService"
        val throwingLoader =
            object : ClassLoader(context.classLoader) {
                override fun loadClass(name: String, resolve: Boolean): Class<*> =
                    if (name == linkageWithMeta || name == linkageWithoutMeta) {
                        throw NoClassDefFoundError(name)
                    } else {
                        super.loadClass(name, resolve)
                    }
            }
        val (linkageContext, _) =
            mockPmContext(
                pkg,
                service(
                    linkageWithMeta,
                    "$pkg:with_meta",
                    metaData = isolationMetadata(),
                    pkgName = pkg,
                ),
                service(linkageWithoutMeta, "$pkg:without_meta", pkgName = pkg),
                classLoader = throwingLoader,
            )

        assertThat(ComponentResolutionHelper.getDeclaredJobServices(linkageContext).keys)
            .containsExactly("$pkg:with_meta")
        assertThat(
                ComponentResolutionHelper.resolveJobServiceForProcess(linkageContext, ":with_meta")
            )
            .isEqualTo(ComponentName(pkg, linkageWithMeta))
    }

    @Test
    fun discover_missingBindJobServicePermission_ignoresServicesAndHintsOnResolve() {
        val pkg = "com.example.noperm"
        val (mockContext, _) =
            mockPmContext(
                pkg,
                service(SystemJobService::class.java, pkg, permission = null, pkgName = pkg),
                service(
                    WorkerAJobService::class.java,
                    "$pkg:worker",
                    permission = null,
                    pkgName = pkg,
                ),
                service(
                    UnrelatedThirdPartyJobService::class.java,
                    "$pkg:unrelated",
                    permission = null,
                    metaData = isolationMetadata(),
                    pkgName = pkg,
                ),
                service(RuntimeEnabledJobService::class.java, "$pkg:valid_worker", pkgName = pkg),
            )

        assertThat(ComponentResolutionHelper.getDeclaredJobServices(mockContext).keys)
            .containsExactly("$pkg:valid_worker")
        val error =
            assertThrows(ProcessIsolationConfigurationException::class.java) {
                ComponentResolutionHelper.resolveJobServiceForProcess(mockContext, "$pkg:worker")
            }
        assertThat(error).hasMessageThat().contains("$pkg:worker")
        assertThat(error).hasMessageThat().contains(JobService.PERMISSION_BIND)
    }

    @Test
    fun discover_isolatedProcessFlag_throwsForEnabledWorkManagerService() {
        val pkg = "com.example.isolatedflag"
        val (invalidContext, _) =
            mockPmContext(
                pkg,
                service(
                    WorkerAJobService::class.java,
                    "$pkg:sandboxed",
                    flags = ServiceInfo.FLAG_ISOLATED_PROCESS,
                    pkgName = pkg,
                ),
            )
        val error =
            assertThrows(ProcessIsolationConfigurationException::class.java) {
                ComponentResolutionHelper.getDeclaredJobServices(invalidContext)
            }
        assertThat(error).hasMessageThat().contains("isolatedProcess")
        assertThat(error).hasMessageThat().contains(WorkerAJobService::class.java.name)
    }

    @Test
    fun discover_isolatedProcessFlag_ignoresUnrelatedThirdPartyJobService() {
        val pkg = "com.example.isolatedflag.unrelated"
        val (validContext, _) =
            mockPmContext(
                pkg,
                service(SystemJobService::class.java, pkg, pkgName = pkg),
                service(
                    UnrelatedThirdPartyJobService::class.java,
                    "$pkg:third_party",
                    flags = ServiceInfo.FLAG_ISOLATED_PROCESS,
                    pkgName = pkg,
                ),
            )
        assertThat(ComponentResolutionHelper.getDeclaredJobServices(validContext).keys)
            .containsExactly(pkg)
    }

    @Test
    fun discover_customSubclassWinsOverBuiltInInEitherManifestOrder() {
        val builtIn = service(SystemJobService::class.java, packageName)
        val custom = service(WorkerAJobService::class.java, packageName)
        for (order in listOf(arrayOf(builtIn, custom), arrayOf(custom, builtIn))) {
            ComponentResolutionHelper.clearCacheForTesting()
            installWorkManagerServices(context, *order)
            assertThat(ComponentResolutionHelper.resolveJobServiceForProcess(context, packageName))
                .isEqualTo(ComponentName(packageName, WorkerAJobService::class.java.name))
        }
    }

    @Test
    fun discover_duplicateCustomSubclassesInSameProcess_throwsConfigurationException() {
        val builtIn = service(SystemJobService::class.java, packageName)
        val workerA = service(WorkerAJobService::class.java, packageName)
        val workerZ = service(WorkerZJobService::class.java, packageName)
        val invalidManifests =
            listOf(
                arrayOf(workerA, workerZ),
                arrayOf(builtIn, workerA, workerZ),
                arrayOf(workerA, builtIn, workerZ),
            )
        for (services in invalidManifests) {
            ComponentResolutionHelper.clearCacheForTesting()
            installWorkManagerServices(context, *services)
            val error =
                assertThrows(ProcessIsolationConfigurationException::class.java) {
                    ComponentResolutionHelper.getDeclaredJobServices(context)
                }
            assertThat(error).hasMessageThat().contains(packageName)
            assertThat(error).hasMessageThat().contains(WorkerAJobService::class.java.name)
            assertThat(error).hasMessageThat().contains(WorkerZJobService::class.java.name)
        }
    }

    @Test
    fun discover_nullServicesArray_returnsEmptyMap() {
        val pkg = "com.example.nullservices"
        val (nullServicesContext, _) = mockPmContextWithNullServices(pkg)
        assertThat(ComponentResolutionHelper.getDeclaredJobServices(nullServicesContext)).isEmpty()
    }

    @Test
    fun discover_concurrentFirstCalls_returnConsistentTopologyWithoutErrors() {
        installWorkManagerServices(
            context,
            service(SystemJobService::class.java, packageName),
            service(WorkerAJobService::class.java, "$packageName:worker_a"),
        )

        val threadCount = 4
        val executor = Executors.newFixedThreadPool(threadCount)
        val ready = CountDownLatch(threadCount)
        val go = CountDownLatch(1)
        val done = CountDownLatch(threadCount)
        val failure = AtomicReference<Throwable?>(null)
        val results = arrayOfNulls<Map<String, ComponentName>>(threadCount)

        try {
            repeat(threadCount) { idx ->
                executor.execute {
                    ready.countDown()
                    try {
                        check(go.await(5, TimeUnit.SECONDS))
                        results[idx] = ComponentResolutionHelper.getDeclaredJobServices(context)
                    } catch (t: Throwable) {
                        failure.compareAndSet(null, t)
                    } finally {
                        done.countDown()
                    }
                }
            }
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue()
            go.countDown()
            assertThat(done.await(5, TimeUnit.SECONDS)).isTrue()
        } finally {
            executor.shutdownNow()
            assertThat(executor.awaitTermination(5, TimeUnit.SECONDS)).isTrue()
        }

        assertThat(failure.get()).isNull()
        val expected =
            mapOf(
                packageName to ComponentName(packageName, SystemJobService::class.java.name),
                "$packageName:worker_a" to
                    ComponentName(packageName, WorkerAJobService::class.java.name),
            )
        results.forEach { assertThat(it).containsExactlyEntriesIn(expected).inOrder() }
    }

    @Test
    fun resolveCurrentProcessJobService_oneArgOverloadResolvesActiveProcess() {
        installWorkManagerServices(context, service(SystemJobService::class.java, packageName))

        // Default parameter exercises real ProcessUtils.getProcessName() across SDK 24/33/TARGET.
        assertThat(getProcessName(context)).isEqualTo(packageName)
        assertThat(ComponentResolutionHelper.resolveCurrentProcessJobService(context))
            .isEqualTo(ComponentName(packageName, SystemJobService::class.java.name))
    }

    @Test
    fun resolveCurrentProcessJobService_customProviderResolvesMatchingProcess() {
        installWorkManagerServices(
            context,
            service(WorkerAJobService::class.java, "$packageName:worker_a"),
        )

        val resolved =
            ComponentResolutionHelper.resolveCurrentProcessJobService(context) {
                "$packageName:worker_a"
            }
        assertThat(resolved)
            .isEqualTo(ComponentName(packageName, WorkerAJobService::class.java.name))
    }

    @Test
    fun resolveCurrentProcessJobService_undeclaredProcessThrowsConfigurationException() {
        installWorkManagerServices(
            context,
            service(WorkerAJobService::class.java, "$packageName:worker_a"),
        )

        val missingError =
            assertThrows(ProcessIsolationConfigurationException::class.java) {
                ComponentResolutionHelper.resolveCurrentProcessJobService(context) {
                    "$packageName:undeclared"
                }
            }
        assertThat(missingError).hasMessageThat().contains("$packageName:undeclared")
        assertThat(missingError).hasMessageThat().contains(JobService.PERMISSION_BIND)
    }

    @Test
    fun resolveCurrentProcessJobService_nullActiveProcessThrowsConfigurationException() {
        val error =
            assertThrows(ProcessIsolationConfigurationException::class.java) {
                ComponentResolutionHelper.resolveCurrentProcessJobService(context) { null }
            }
        assertThat(error).hasMessageThat().contains("active process name")
    }

    @Test
    fun resolveCurrentProcessJobService_blankActiveProcessThrowsConfigurationException() {
        val error =
            assertThrows(ProcessIsolationConfigurationException::class.java) {
                ComponentResolutionHelper.resolveCurrentProcessJobService(context) { "   " }
            }
        assertThat(error).hasMessageThat().contains("active process name")
    }

    @Test
    fun resolveJobServiceForProcess_blankProcessName_throwsIllegalArgumentException() {
        assertThrows(IllegalArgumentException::class.java) {
            ComponentResolutionHelper.resolveJobServiceForProcess(context, "   ")
        }
    }

    @Test
    fun resolveJobServiceForProcess_doesNotTrimSurroundingWhitespace() {
        installWorkManagerServices(
            context,
            service(WorkerAJobService::class.java, "$packageName:worker_a"),
        )

        assertThrows(ProcessIsolationConfigurationException::class.java) {
            ComponentResolutionHelper.resolveJobServiceForProcess(context, " :worker_a ")
        }
    }

    @Test
    fun discover_nameNotFoundException_throwsConfigurationExceptionWithCause() {
        val pkg = "com.example.missing"
        val mockPm = mock(PackageManager::class.java)
        val notFound = PackageManager.NameNotFoundException(pkg)
        whenGetPackageInfo(mockPm, pkg).thenThrow(notFound)

        val error =
            assertThrows(ProcessIsolationConfigurationException::class.java) {
                ComponentResolutionHelper.getDeclaredJobServices(contextWithMockPm(pkg, mockPm))
            }
        assertThat(error).hasCauseThat().isSameInstanceAs(notFound)
        assertThat(error).hasMessageThat().contains(pkg)
    }

    @Test
    fun discover_cachesTopologyWithExactDirectBootFlagsAndClearsCache() {
        val pkg = "com.example.cached"
        val (mockContext, mockPm) =
            mockPmContext(pkg, service(SystemJobService::class.java, pkg, pkgName = pkg))
        val expectedFlags =
            PackageManager.GET_SERVICES or
                PackageManager.GET_META_DATA or
                PackageManager.MATCH_DIRECT_BOOT_AWARE or
                PackageManager.MATCH_DIRECT_BOOT_UNAWARE

        assertThat(ComponentResolutionHelper.getDeclaredJobServices(mockContext).keys)
            .containsExactly(pkg)
        assertThat(ComponentResolutionHelper.getDeclaredJobServices(mockContext).keys)
            .containsExactly(pkg)
        verifyGetPackageInfoCalls(mockPm, pkg, expectedCount = 1, expectedFlags = expectedFlags)

        ComponentResolutionHelper.clearCacheForTesting()
        assertThat(ComponentResolutionHelper.getDeclaredJobServices(mockContext).keys)
            .containsExactly(pkg)
        verifyGetPackageInfoCalls(mockPm, pkg, expectedCount = 2, expectedFlags = expectedFlags)
    }

    private fun mockPmContext(
        pkg: String,
        vararg services: ServiceInfo,
        classLoader: ClassLoader? = null,
    ): Pair<Context, PackageManager> =
        mockPmContextWithServices(pkg, services.asList().toTypedArray(), classLoader)

    private fun mockPmContextWithNullServices(pkg: String): Pair<Context, PackageManager> =
        mockPmContextWithServices(pkg, services = null)

    private fun mockPmContextWithServices(
        pkg: String,
        services: Array<ServiceInfo>?,
        classLoader: ClassLoader? = null,
    ): Pair<Context, PackageManager> {
        val mockPm = mock(PackageManager::class.java)
        val pkgInfo =
            PackageInfo().apply {
                packageName = pkg
                applicationInfo = ApplicationInfo().apply { processName = pkg }
                this.services = services
            }
        whenGetPackageInfo(mockPm, pkg).thenReturn(pkgInfo)
        return contextWithMockPm(pkg, mockPm, classLoader) to mockPm
    }

    @Suppress("DEPRECATION")
    private fun whenGetPackageInfo(
        mockPm: PackageManager,
        pkg: String,
    ): OngoingStubbing<PackageInfo> =
        if (Build.VERSION.SDK_INT >= 33) {
            `when`(mockPm.getPackageInfo(eq(pkg), any(PackageManager.PackageInfoFlags::class.java)))
        } else {
            `when`(mockPm.getPackageInfo(eq(pkg), anyInt()))
        }

    @Suppress("DEPRECATION")
    private fun verifyGetPackageInfoCalls(
        mockPm: PackageManager,
        pkg: String,
        expectedCount: Int,
        expectedFlags: Int,
    ) {
        if (Build.VERSION.SDK_INT >= 33) {
            val captor = ArgumentCaptor.forClass(PackageManager.PackageInfoFlags::class.java)
            verify(mockPm, times(expectedCount)).getPackageInfo(eq(pkg), captor.capture())
            captor.allValues.forEach { assertThat(it.value).isEqualTo(expectedFlags.toLong()) }
        } else {
            verify(mockPm, times(expectedCount)).getPackageInfo(eq(pkg), eq(expectedFlags))
        }
    }

    private fun contextWithMockPm(
        pkg: String,
        mockPm: PackageManager,
        customClassLoader: ClassLoader? = null,
    ): Context =
        object : ContextWrapper(context) {
            override fun getApplicationContext(): Context = this

            override fun getPackageName(): String = pkg

            override fun getPackageManager(): PackageManager = mockPm

            override fun getClassLoader(): ClassLoader = customClassLoader ?: super.getClassLoader()
        }

    private fun isolationMetadata(): Bundle =
        Bundle().apply {
            putBoolean(ComponentResolutionHelper.METADATA_PROCESS_ISOLATION_JOB_SERVICE, true)
        }

    private fun service(
        serviceClass: Class<*>,
        processName: String?,
        enabled: Boolean = true,
        permission: String? = JobService.PERMISSION_BIND,
        flags: Int = 0,
        metaData: Bundle? = null,
        pkgName: String = packageName,
    ): ServiceInfo =
        service(serviceClass.name, processName, enabled, permission, flags, metaData, pkgName)

    private fun service(
        className: String,
        processName: String?,
        enabled: Boolean = true,
        permission: String? = JobService.PERMISSION_BIND,
        flags: Int = 0,
        metaData: Bundle? = null,
        pkgName: String = packageName,
    ): ServiceInfo =
        workManagerServiceInfo(
            packageName = pkgName,
            className = className,
            processName = processName,
            enabled = enabled,
            permission = permission,
            flags = flags,
            metaData = metaData,
        )

    private class WorkerAJobService : SystemJobService()

    private class WorkerZJobService : SystemJobService()

    private class RuntimeEnabledJobService : SystemJobService()

    private class UnrelatedThirdPartyJobService : JobService() {
        override fun onStartJob(params: JobParameters?): Boolean = false

        override fun onStopJob(params: JobParameters?): Boolean = false
    }
}
