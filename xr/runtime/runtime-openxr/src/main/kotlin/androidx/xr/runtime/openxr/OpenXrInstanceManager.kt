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
package androidx.xr.runtime.openxr

import android.app.Activity
import android.content.Context
import androidx.xr.runtime.interfaces.Feature
import androidx.xr.runtime.interfaces.XrFlags
import androidx.xr.runtime.interfaces.XrNativeInstanceProvider
import androidx.xr.runtime.interfaces.XrNativeInstanceProvider.Companion.INVALID_HANDLE

/** Implementation of native data provision for the OpenXR runtime. */
internal class OpenXrInstanceManager : XrNativeInstanceProvider {
    private val LIBRARY_NAME: String = "androidx.xr.runtime.openxr"

    override val requirements: Set<Feature> = setOf(Feature.FULLSTACK, Feature.OPEN_XR)

    internal var nativeManager: Long = INVALID_HANDLE

    override var xrInstanceProcAddr: Long = INVALID_HANDLE
        private set

    override var xrInstanceHandle: Long = INVALID_HANDLE
        private set

    override var xrSessionHandle: Long = INVALID_HANDLE
        private set

    override fun initialize(context: Context, extraExtensions: List<String>) {
        val bindActivity = XrFlags.instance.isActivityBindingEnabled
        if (bindActivity) {
            require(context is Activity) {
                "Activity binding is enabled, but the OpenXR instance is being created with " +
                    "${context.javaClass.name}; an Activity context is required."
            }
        }
        // OpenXR native handles live for the process lifetime. Using applicationContext ensures
        // that the OpenXR native runtime does not hold a reference to an Activity context, unless
        // the runtime requires the Activity binding.
        // TODO(b/571521407): temporary workaround, remove the Activity binding once the runtime
        // takes the Activity separately from the application context used for the instance.
        // TODO(b/537445115): record the Activity binding through the JXR event recording system.
        val nativeContext = if (bindActivity) context else context.applicationContext ?: context
        // Attempt to load the test library instead if it was added based on the Gradle AndroidTest
        // variant. Else this is a non-test environment.
        try {
            System.loadLibrary("${LIBRARY_NAME}.test")
        } catch (e: UnsatisfiedLinkError) {
            System.loadLibrary(LIBRARY_NAME)
        }
        // TODO: b/597093159 - Remove try/catch guard once the prebuilt runtime.so includes
        // nativeOnLoad().
        try {
            // Run one-time library init inside libandroidx.xr.runtime.openxr.so.
            nativeOnLoad()
        } catch (_: UnsatisfiedLinkError) {
            // Older runtime.so prebuilt without nativeOnLoad().
        }
        nativeManager = nativeCreateOpenXrInstanceManager(extraExtensions.toTypedArray())
        if (bindActivity) {
            check(nativeSetActivityBindingEnabled(nativeManager, true)) {
                "Activity binding was rejected: it requires XrFlags.isLegacyOpenXrEnabled = " +
                    "false and must be requested before the OpenXR instance is created."
            }
        }

        xrInstanceHandle = nativeGetOpenXrInstanceHandle(nativeContext, nativeManager)
        xrInstanceProcAddr = nativeGetGetInstanceProcAddr(nativeManager)
        xrSessionHandle =
            try {
                nativeGetOpenXrSessionHandle(nativeContext, nativeManager)
            } catch (e: UnsatisfiedLinkError) {
                INVALID_HANDLE
            }
    }

    private external fun nativeOnLoad()

    private external fun nativeCreateOpenXrInstanceManager(extensions: Array<String>): Long

    private external fun nativeSetActivityBindingEnabled(
        nativeManager: Long,
        enabled: Boolean,
    ): Boolean

    private external fun nativeGetOpenXrInstanceHandle(context: Context, nativeManager: Long): Long

    private external fun nativeGetGetInstanceProcAddr(nativeManager: Long): Long

    private external fun nativeGetOpenXrSessionHandle(context: Context, nativeManager: Long): Long
}
