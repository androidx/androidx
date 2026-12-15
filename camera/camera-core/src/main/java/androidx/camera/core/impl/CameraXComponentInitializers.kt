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

import androidx.annotation.VisibleForTesting
import androidx.camera.core.Logger

/**
 * Creates the [CameraXComponentInitializer]s of the CameraX artifacts included in the app and
 * notifies them that CameraX has initialized.
 *
 * The initializers are looked up by class name, from a list of the known artifacts. An artifact
 * that isn't included in the app is skipped.
 */
internal object CameraXComponentInitializers {
    private const val TAG = "CXComponentInitializers"

    /**
     * The class names of the known initializers. Each class must implement
     * [CameraXComponentInitializer] and have a public no-argument constructor. A class that is
     * renamed or moved must be updated here too.
     */
    private val KNOWN_INITIALIZER_CLASS_NAMES =
        listOf("androidx.camera.video.internal.VideoComponentInitializer")

    /** The class names to look up, which tests can replace. */
    @Volatile
    @VisibleForTesting
    internal var initializerClassNames: List<String> = KNOWN_INITIALIZER_CLASS_NAMES

    /** Restores the known initializer class names after a test replaced them. */
    @VisibleForTesting
    internal fun resetInitializerClassNames() {
        initializerClassNames = KNOWN_INITIALIZER_CLASS_NAMES
    }

    /**
     * Instantiates every available [CameraXComponentInitializer] and calls
     * [CameraXComponentInitializer.onCameraXInitialized] on each of them.
     *
     * An initializer that can't be instantiated or that throws is logged and skipped, so one
     * artifact can't break CameraX or other artifacts.
     */
    @JvmStatic
    fun notifyCameraXInitialized(info: CameraXComponentInitializer.InitializationInfo) {
        for (initializer in load()) {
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

    /** Returns new instances of the initializers whose classes are available, in list order. */
    @VisibleForTesting
    fun load(classNames: List<String> = initializerClassNames): List<CameraXComponentInitializer> =
        classNames.mapNotNull(::instantiate)

    private fun instantiate(className: String): CameraXComponentInitializer? =
        try {
            Class.forName(className)
                .asSubclass(CameraXComponentInitializer::class.java)
                .getConstructor()
                .newInstance()
        } catch (e: ClassNotFoundException) {
            // Expected when the app doesn't include the artifact.
            Logger.d(TAG, "$className isn't available.")
            null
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
