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
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.ServiceInfo
import android.os.Bundle
import org.robolectric.Shadows.shadowOf

/**
 * Installs a synthetic [PackageInfo] with the given [services] into Robolectric's
 * `ShadowPackageManager` for `context.packageName`.
 */
internal fun installWorkManagerServices(context: Context, vararg services: ServiceInfo) {
    val pkg = context.packageName
    val packageInfo =
        PackageInfo().apply {
            packageName = pkg
            applicationInfo =
                ApplicationInfo().apply {
                    packageName = pkg
                    processName = pkg
                }
            this.services = arrayOf(*services)
        }
    shadowOf(context.packageManager).installPackage(packageInfo)
}

/** Creates a [ServiceInfo] for manifest discovery and JobScheduler routing tests. */
internal fun workManagerServiceInfo(
    packageName: String,
    className: String,
    processName: String? = packageName,
    enabled: Boolean = true,
    permission: String? = JobService.PERMISSION_BIND,
    flags: Int = 0,
    metaData: Bundle? = null,
): ServiceInfo =
    ServiceInfo().apply {
        this.packageName = packageName
        this.name = className
        this.processName = processName
        this.enabled = enabled
        this.permission = permission
        this.flags = flags
        this.metaData = metaData
    }
