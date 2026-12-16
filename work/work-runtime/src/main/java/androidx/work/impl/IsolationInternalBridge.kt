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

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.annotation.RestrictTo
import androidx.work.Configuration
import androidx.work.Logger
import androidx.work.impl.background.systemjob.SystemJobService
import androidx.work.impl.utils.ComponentResolutionHelper

private val TAG = Logger.tagWithPrefix("IsolationBridge")

/**
 * Internal Java bridge exposing `work-runtime`'s Kotlin-`internal` multiprocess-isolation helpers
 * to Java callers within `work-runtime` without adding `LIBRARY_GROUP` methods to public classes.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY)
public object IsolationInternalBridge {
    /** Returns whether process isolation is enabled in [configuration]. */
    @JvmStatic
    public fun isProcessIsolationEnabled(configuration: Configuration): Boolean =
        configuration.isProcessIsolationEnabled

    /** Resolves the active process's enabled WorkManager `SystemJobService` without mutating PM. */
    @JvmStatic
    public fun resolveCurrentProcessJobService(context: Context): ComponentName =
        ComponentResolutionHelper.resolveCurrentProcessJobService(context)

    /**
     * Resets a stale runtime `ENABLED` override on [SystemJobService] back to `DEFAULT` without
     * disturbing explicit `DISABLED` overrides.
     *
     * Non-isolated runs persist `COMPONENT_ENABLED_STATE_ENABLED` on [SystemJobService], which
     * overrides manifest `android:enabled="false"` after upgrading to process isolation. Isolated
     * callers must invoke this before first [ComponentResolutionHelper] discovery.
     */
    // TODO(b/571495222): Move to IsolationEnableMigrator once M6 flag migration lands.
    @JvmStatic
    public fun clearStaleLegacySystemJobServiceOverride(context: Context) {
        try {
            val targetContext = context.applicationContext ?: context
            val legacyComponent = ComponentName(targetContext, SystemJobService::class.java)
            val packageManager = targetContext.packageManager
            if (
                packageManager.getComponentEnabledSetting(legacyComponent) ==
                    PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            ) {
                packageManager.setComponentEnabledSetting(
                    legacyComponent,
                    PackageManager.COMPONENT_ENABLED_STATE_DEFAULT,
                    PackageManager.DONT_KILL_APP,
                )
                Logger.get()
                    .debug(
                        TAG,
                        "Reset stale runtime ENABLED override on SystemJobService to DEFAULT.",
                    )
            }
        } catch (e: Exception) {
            Logger.get().warning(TAG, "Unable to reset stale SystemJobService enabled state.", e)
        }
    }
}
