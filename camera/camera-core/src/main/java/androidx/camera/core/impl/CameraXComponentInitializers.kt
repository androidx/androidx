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

package androidx.camera.core.impl

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.annotation.VisibleForTesting
import androidx.camera.core.Logger

/**
 * Discovers the [CameraXComponentInitializer]s registered in the merged manifest and notifies them
 * that CameraX has initialized.
 */
internal object CameraXComponentInitializers {
    private const val TAG = "CXComponentInitializers"

    /**
     * Instantiates every registered [CameraXComponentInitializer] and calls
     * [CameraXComponentInitializer.onCameraXInitialized] on each of them.
     *
     * An initializer that can't be instantiated or that throws is logged and skipped, so one
     * artifact can't break CameraX or other artifacts.
     */
    @JvmStatic
    fun notifyCameraXInitialized(info: CameraXComponentInitializer.InitializationInfo) {
        for (initializer in load(info.appContext)) {
            try {
                initializer.onCameraXInitialized(info)
            } catch (e: RuntimeException) {
                Logger.w(TAG, "Failed to run ${initializer.javaClass.name}", e)
            } catch (e: LinkageError) {
                // E.g. a class used by the initializer is missing at runtime.
                Logger.w(TAG, "Failed to run ${initializer.javaClass.name}", e)
            }
        }
    }

    /** Returns new instances of the registered initializers, ordered by class name. */
    @VisibleForTesting
    fun load(appContext: Context): List<CameraXComponentInitializer> {
        val metadata =
            try {
                appContext.packageManager
                    .getServiceInfo(
                        ComponentName(appContext, MetadataHolderService::class.java),
                        PackageManager.GET_META_DATA or PackageManager.MATCH_DISABLED_COMPONENTS,
                    )
                    .metaData
            } catch (e: PackageManager.NameNotFoundException) {
                Logger.d(TAG, "MetadataHolderService is not found.")
                null
            } catch (e: RuntimeException) {
                // E.g. the package manager died. Discovery is best-effort and must not crash.
                Logger.w(TAG, "Failed to read the MetadataHolderService meta-data.", e)
                null
            } ?: return emptyList()

        return metadata
            .keySet()
            .filter { metadata.getString(it) == CameraXComponentInitializer.METADATA_VALUE }
            .sorted()
            .mapNotNull(::instantiate)
    }

    private fun instantiate(className: String): CameraXComponentInitializer? =
        try {
            Class.forName(className)
                .asSubclass(CameraXComponentInitializer::class.java)
                .getConstructor()
                .newInstance()
        } catch (e: ReflectiveOperationException) {
            Logger.w(TAG, "Failed to instantiate $className", e)
            null
        } catch (e: ClassCastException) {
            Logger.w(TAG, "$className is not a CameraXComponentInitializer", e)
            null
        } catch (e: LinkageError) {
            Logger.w(TAG, "Failed to load $className", e)
            null
        }
}
