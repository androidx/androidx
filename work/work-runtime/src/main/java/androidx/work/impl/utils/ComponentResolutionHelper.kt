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

import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.annotation.VisibleForTesting
import androidx.work.Logger
import androidx.work.impl.ProcessIsolationConfigurationException
import androidx.work.impl.background.systemjob.SystemJobService
import java.util.Collections

private val TAG = Logger.tagWithPrefix("ComponentResolver")

/**
 * Read-only manifest discovery and validation for per-process WorkManager [JobService] components
 * when `Configuration.isProcessIsolationEnabled` is enabled.
 *
 * Queries `PackageManager.getPackageInfo` with `GET_SERVICES | GET_META_DATA |
 * MATCH_DIRECT_BOOT_AWARE | MATCH_DIRECT_BOOT_UNAWARE` (omitting `MATCH_DISABLED_COMPONENTS` so
 * disabled services are filtered out without mutating [PackageManager] state). Validates every
 * enabled WorkManager [JobService] in the manifest—not only the calling process—so all processes
 * observe the same lexicographically sorted topology for ID partitioning and quota floors.
 *
 * If a process declares both the built-in [SystemJobService] and a custom [SystemJobService]
 * subclass, the custom subclass wins deterministically; multiple custom subclasses in the same
 * process or `android:isolatedProcess="true"` fail fast with
 * [ProcessIsolationConfigurationException]. Discovery runs lazily outside any lock (read-only and
 * idempotent) and caches the topology for the lifetime of the process, assuming enabled WorkManager
 * service declarations remain static during a process's lifetime.
 */
internal object ComponentResolutionHelper {
    /**
     * Manifest `<meta-data>` boolean key identifying a WorkManager isolation [JobService] whose
     * class cannot be loaded by this process's [ClassLoader] (e.g., under `isolatedSplits`).
     */
    const val METADATA_PROCESS_ISOLATION_JOB_SERVICE: String =
        "androidx.work.ProcessIsolationJobService"

    private val LEGACY_SYSTEM_JOB_SERVICE_CLASS_NAME: String = SystemJobService::class.java.name

    @Volatile private var cachedSnapshot: ComponentSnapshot? = null

    /** Resolves the enabled WorkManager [SystemJobService] for the active OS process. */
    fun resolveCurrentProcessJobService(
        context: Context,
        activeProcessNameProvider: (Context) -> String? = ::getProcessName,
    ): ComponentName {
        val appContext = context.applicationContext ?: context
        val activeProcessName =
            activeProcessNameProvider(appContext)?.takeIf { it.isNotBlank() }
                ?: throw ProcessIsolationConfigurationException(
                    "Unable to determine the active process name for WorkManager process isolation."
                )
        return resolveJobServiceForProcess(appContext, activeProcessName)
    }

    /**
     * Resolves the enabled WorkManager [SystemJobService] for [processName] (accepting either a
     * full process name or a private `":suffix"`).
     */
    fun resolveJobServiceForProcess(context: Context, processName: String): ComponentName {
        require(processName.isNotBlank()) { "Process name must not be blank." }
        val appContext = context.applicationContext ?: context
        val packageName = appContext.packageName
        val normalized = normalizeRequestedProcessName(packageName, processName)
        val discovery = getOrDiscover(appContext, packageName)
        return discovery.processToComponent[normalized]
            ?: throw ProcessIsolationConfigurationException(
                "Process '$normalized' does not declare an enabled WorkManager " +
                    "SystemJobService in AndroidManifest.xml. " +
                    "Ensure a WorkManager JobService is enabled for this process and declares " +
                    "android:permission=\"${JobService.PERMISSION_BIND}\". " +
                    "Enabled WorkManager job service processes: " +
                    "${discovery.processToComponent.keys}"
            )
    }

    /**
     * Returns an unmodifiable `processName -> ComponentName` map for all enabled WorkManager job
     * services in lexicographical process-name order.
     */
    fun getDeclaredJobServices(context: Context): Map<String, ComponentName> {
        val appContext = context.applicationContext ?: context
        return getOrDiscover(appContext, appContext.packageName).processToComponent
    }

    @VisibleForTesting
    fun clearCacheForTesting() {
        cachedSnapshot = null
    }

    private fun getOrDiscover(appContext: Context, packageName: String): ComponentSnapshot {
        cachedSnapshot?.let {
            return it
        }
        return discoverUncached(appContext, packageName).also { cachedSnapshot = it }
    }

    private fun discoverUncached(appContext: Context, packageName: String): ComponentSnapshot {
        val packageInfo =
            try {
                getPackageInfoWithServicesAndMetaData(appContext.packageManager, packageName)
            } catch (e: PackageManager.NameNotFoundException) {
                throw ProcessIsolationConfigurationException(
                    "Unable to inspect AndroidManifest.xml services for package '$packageName'.",
                    e,
                )
            }

        val classLoader = appContext.classLoader
        val discoveredByProcess = HashMap<String, ComponentName>()

        for (serviceInfo in packageInfo.services ?: emptyArray()) {
            if (serviceInfo.permission != JobService.PERMISSION_BIND) continue
            val serviceClassName = serviceInfo.name ?: continue
            if (!isWorkManagerJobService(serviceInfo, serviceClassName, classLoader)) continue

            val componentName = ComponentName(packageName, serviceClassName)
            val processName =
                serviceInfo.processName ?: appContext.applicationInfo?.processName ?: packageName
            if (serviceInfo.flags and ServiceInfo.FLAG_ISOLATED_PROCESS != 0) {
                throw ProcessIsolationConfigurationException(
                    "WorkManager JobService '${componentName.className}' in process " +
                        "'$processName' must not set android:isolatedProcess=\"true\". " +
                        "Use android:process=\":<name>\" for multiprocess isolation instead."
                )
            }

            val existing = discoveredByProcess[processName]
            when {
                existing == null -> discoveredByProcess[processName] = componentName
                existing.className == LEGACY_SYSTEM_JOB_SERVICE_CLASS_NAME &&
                    componentName.className != LEGACY_SYSTEM_JOB_SERVICE_CLASS_NAME -> {
                    // Custom SystemJobService subclass wins over built-in SystemJobService.
                    discoveredByProcess[processName] = componentName
                }
                componentName.className == LEGACY_SYSTEM_JOB_SERVICE_CLASS_NAME &&
                    existing.className != LEGACY_SYSTEM_JOB_SERVICE_CLASS_NAME -> {
                    // Keep previously discovered custom SystemJobService subclass.
                }
                else -> {
                    throw ProcessIsolationConfigurationException(
                        "Process '$processName' declares multiple enabled WorkManager " +
                            "JobServices: '${existing.className}' and " +
                            "'${componentName.className}'. Each isolated process must " +
                            "declare at most one enabled WorkManager SystemJobService."
                    )
                }
            }
        }

        val orderedMap =
            discoveredByProcess.keys.sorted().associateWithTo(LinkedHashMap()) {
                discoveredByProcess.getValue(it)
            }
        return ComponentSnapshot(processToComponent = Collections.unmodifiableMap(orderedMap))
    }

    private fun isWorkManagerJobService(
        serviceInfo: ServiceInfo,
        serviceClassName: String,
        classLoader: ClassLoader?,
    ): Boolean {
        if (serviceClassName == LEGACY_SYSTEM_JOB_SERVICE_CLASS_NAME) {
            return true
        }
        val clazz =
            try {
                Class.forName(serviceClassName, /* initialize= */ false, classLoader)
            } catch (e: ClassNotFoundException) {
                return fallbackToIsolationMetadata(serviceInfo, serviceClassName, e)
            } catch (e: LinkageError) {
                return fallbackToIsolationMetadata(serviceInfo, serviceClassName, e)
            }
        return SystemJobService::class.java.isAssignableFrom(clazz)
    }

    private fun fallbackToIsolationMetadata(
        serviceInfo: ServiceInfo,
        serviceClassName: String,
        error: Throwable,
    ): Boolean {
        // Under isolatedSplits, another process's service may live in an unloaded split DEX.
        Logger.get()
            .debug(
                TAG,
                "Could not load $serviceClassName; falling back to " +
                    "$METADATA_PROCESS_ISOLATION_JOB_SERVICE metadata.",
                error,
            )
        return serviceInfo.metaData?.getBoolean(METADATA_PROCESS_ISOLATION_JOB_SERVICE, false) ==
            true
    }

    private fun normalizeRequestedProcessName(packageName: String, processName: String): String =
        if (processName.startsWith(":")) "$packageName$processName" else processName

    private fun getPackageInfoWithServicesAndMetaData(
        packageManager: PackageManager,
        packageName: String,
    ): PackageInfo {
        val flags =
            PackageManager.GET_SERVICES or
                PackageManager.GET_META_DATA or
                PackageManager.MATCH_DIRECT_BOOT_AWARE or
                PackageManager.MATCH_DIRECT_BOOT_UNAWARE
        return if (Build.VERSION.SDK_INT >= 33) {
            Api33Impl.getPackageInfo(packageManager, packageName, flags.toLong())
        } else {
            @Suppress("DEPRECATION") packageManager.getPackageInfo(packageName, flags)
        }
    }

    @RequiresApi(33)
    private object Api33Impl {
        fun getPackageInfo(
            packageManager: PackageManager,
            packageName: String,
            flags: Long,
        ): PackageInfo =
            packageManager.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(flags))
    }

    private class ComponentSnapshot(val processToComponent: Map<String, ComponentName>)
}
