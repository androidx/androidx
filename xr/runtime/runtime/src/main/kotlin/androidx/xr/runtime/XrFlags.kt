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

package androidx.xr.runtime

import androidx.annotation.VisibleForTesting
import androidx.xr.runtime.interfaces.XrFlags as XrFlagsInterface
import kotlin.reflect.KProperty

/**
 * Feature flags for Jetpack XR runtime and native backends.
 *
 * Individual flags are used to gate new features, refactors, and backend migrations, and may be
 * removed once their rollout is complete. Do not rely on individual flags as permanent
 * customization APIs.
 *
 * **Lifecycle:** Configure flags during application startup (for example in
 * [android.app.Application.onCreate]) before your first call into Jetpack XR (such as
 * [Session.create] or [XrDevice.getCurrentDevice]). Modifying flags after the first Jetpack XR call
 * is not supported and may throw an [IllegalStateException].
 *
 * ```kotlin
 * class MyApplication : Application() {
 *     @OptIn(ExperimentalXrFlagsApi::class)
 *     override fun onCreate() {
 *         XrFlags.isLegacyOpenXrEnabled = false
 *         XrFlags.isSpatialEntitiesEnabled = true
 *         super.onCreate()
 *     }
 * }
 * ```
 */
@ExperimentalXrFlagsApi
public object XrFlags {

    private val lock = Any()
    private val flags: MutableList<Flag> = mutableListOf()
    private var propertyReader: (String) -> String? = ::readSystemProperty
    @Volatile private var isFrozen: Boolean = false

    /**
     * Selects the legacy OpenXR runtime and perception manager implementations instead of the
     * modular implementations for ARCore-enabled Sessions. Defaults to `true`.
     */
    // TODO: b/528773428 - Remove once the legacy OpenXR manager migration is complete.
    public var isLegacyOpenXrEnabled: Boolean by
        Flag(
            systemPropertyKey = "debug.jetpack_xr_natives.use_legacy",
            defaultValue = true,
        )

    /**
     * Enables the `XR_EXT_spatial_entity` backends inside the modular OpenXR perception manager
     * when supported by the runtime for ARCore-enabled Sessions. Defaults to `false`.
     */
    // TODO: b/580076803 - Remove once the Spatial Entities backend rollout is complete.
    public var isSpatialEntitiesEnabled: Boolean by
        Flag(
            systemPropertyKey = "debug.jetpack_xr_natives.use_spatial_entities",
            defaultValue = false,
        )

    /**
     * Forces Jetpack XR to treat the device as supporting OpenXR even when it does not advertise
     * the OpenXR system feature (for example, on devices without the system feature). Defaults to
     * `false`.
     */
    // TODO: b/548083314 - Remove once OpenXR version checks are supported.
    public var isForceOpenXrEnabled: Boolean by
        Flag(
            systemPropertyKey = "androidx.xr.force_openxr",
            defaultValue = false,
        )

    /**
     * Binds the OpenXR instance to the [android.app.Activity] context instead of the application
     * context. Must be set before the first OpenXR instance is created. Defaults to `false`.
     *
     * Enabling this flag requires [isLegacyOpenXrEnabled] to be `false` (the legacy OpenXR instance
     * manager does not support activity binding and throws an [IllegalStateException] during
     * initialization) and requires passing an [android.app.Activity] context on the first call that
     * creates the OpenXR instance (passing a non-`Activity` context throws an
     * [IllegalArgumentException]). The runtime retains that `Activity` for the lifetime of the
     * OpenXR instance.
     */
    // TODO: b/571521407 - Remove once the OpenXR runtime takes Activity separately.
    public var isActivityBindingEnabled: Boolean by
        Flag(
            systemPropertyKey = "debug.androidx.xr.openxr.activity_binding",
            defaultValue = false,
        )

    /**
     * Freezes future flag writes and publishes a snapshot of the current effective flag values into
     * [androidx.xr.runtime.interfaces.XrFlags] for lower-level runtime modules (such as
     * `:xr:runtime:runtime-openxr`).
     *
     * Only the first call publishes and freezes the flags; subsequent calls are no-ops.
     */
    // TODO: b/598336708 - Enforce that XrFlags is frozen before nativeOnLoad() runs in
    // runtime-openxr, arcore-openxr, and scenecore-openxr.
    internal fun freezeAndPublish() {
        if (isFrozen) return
        synchronized(lock) {
            if (isFrozen) return
            XrFlagsInterface.instance =
                XrFlagsInterface(
                    isLegacyOpenXrEnabled = isLegacyOpenXrEnabled,
                    isSpatialEntitiesEnabled = isSpatialEntitiesEnabled,
                    isForceOpenXrEnabled = isForceOpenXrEnabled,
                    isActivityBindingEnabled = isActivityBindingEnabled,
                )
            isFrozen = true
        }
    }

    /**
     * Resets all flags to their initial defaults for unit tests, optionally using a custom
     * [propertyReader] to simulate `adb shell setprop` overrides.
     *
     * Required because [XrFlags] is a process-wide singleton `object` resolved by name from JNI, so
     * unit tests cannot instantiate isolated instances per test case.
     */
    @VisibleForTesting
    internal fun resetForTesting(propertyReader: (String) -> String? = ::readSystemProperty) {
        synchronized(lock) {
            isFrozen = false
            this.propertyReader = propertyReader
            for (flag in flags) {
                flag.reset()
            }
        }
    }

    private class Flag(
        private val systemPropertyKey: String,
        private val defaultValue: Boolean,
    ) {
        private val systemPropertyOverride: Boolean?
            get() = parseBooleanProperty(propertyReader(systemPropertyKey))

        @Volatile private var value: Boolean = defaultValue

        init {
            flags.add(this)
        }

        operator fun getValue(thisRef: Any?, property: KProperty<*>): Boolean =
            systemPropertyOverride ?: value

        operator fun setValue(thisRef: Any?, property: KProperty<*>, newValue: Boolean) {
            synchronized(lock) {
                check(!isFrozen) {
                    "XrFlags.${property.name} must be configured before the first Jetpack XR call."
                }
                value = newValue
            }
        }

        fun reset() {
            value = defaultValue
        }
    }

    // SystemProperties.getBoolean(key, def) returns a plain Boolean and cannot distinguish an unset
    // property from an explicit false/true override, so we read the string via
    // SystemProperties.get(key) and match SystemProperties.getBoolean's exact parsing rules
    // (android::base::ParseBool: 1/y/yes/on/true -> true, 0/n/no/off/false -> false).
    private fun parseBooleanProperty(rawValue: String?): Boolean? =
        when (rawValue?.trim()?.lowercase()) {
            "1",
            "y",
            "yes",
            "on",
            "true" -> true
            "0",
            "n",
            "no",
            "off",
            "false" -> false
            else -> null
        }

    // android.os.SystemProperties has no public SDK API; reflection is required to read
    // adb shell setprop overrides.
    @Suppress("BanUncheckedReflection")
    private fun readSystemProperty(key: String): String? =
        try {
            val systemPropertiesClass = Class.forName("android.os.SystemProperties")
            val getMethod = systemPropertiesClass.getMethod("get", String::class.java)
            (getMethod.invoke(/* obj= */ null, key) as? String)?.takeIf { it.isNotEmpty() }
        } catch (_: ReflectiveOperationException) {
            null
        } catch (_: SecurityException) {
            null
        }
}
