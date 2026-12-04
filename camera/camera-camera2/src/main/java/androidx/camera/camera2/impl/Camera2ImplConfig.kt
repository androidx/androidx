/*
 * Copyright 2021 The Android Open Source Project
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
@file:Suppress("DEPRECATION")

package androidx.camera.camera2.impl

import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCaptureSession.CaptureCallback
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.os.Build
import androidx.annotation.OptIn
import androidx.annotation.RestrictTo
import androidx.camera.camera2.impl.Camera2ImplConfig.Companion.CAPTURE_REQUEST_ID_STEM
import androidx.camera.camera2.interop.CaptureRequestOptions
import androidx.camera.camera2.interop.CaptureRequestOptions.Builder.Companion.from
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.ExtendableBuilder
import androidx.camera.core.impl.Config
import androidx.camera.core.impl.MutableConfig
import androidx.camera.core.impl.MutableOptionsBundle
import androidx.camera.core.impl.OptionsBundle

/**
 * Internal shared implementation details for camera 2 interop.
 *
 * @property config The config that potentially contains Camera2 options.
 * @constructor Creates a Camera2ImplConfig for reading Camera2 options from the given config.
 */
@OptIn(ExperimentalCamera2Interop::class)
public class Camera2ImplConfig(config: Config) : CaptureRequestOptions(config) {

    /** Returns all capture request options contained in this configuration. */
    @get:RestrictTo(RestrictTo.Scope.LIBRARY)
    public val captureRequestOptions: CaptureRequestOptions
        get() = from(config).build()

    /**
     * Returns the CameraDevice template from the given configuration.
     *
     * See [CameraDevice] for valid template types. For example, [CameraDevice.TEMPLATE_PREVIEW].
     *
     * @param valueIfMissing The value to return if this configuration option has not been set.
     * @return The stored value or `valueIfMissing` if the value does not exist in this
     *   configuration.
     */
    public fun getCaptureRequestTemplate(valueIfMissing: Int): Int {
        return config.retrieveOption(TEMPLATE_TYPE_OPTION, valueIfMissing)!!
    }

    /**
     * Returns a CameraDevice template on the given configuration. Requires API 33 or above.
     *
     * @param valueIfMissing The value to return if this configuration option has not been set.
     * @return The stored value or `valueIfMissing` if the value does not exist in this
     *   configuration.
     * @see [android.hardware.camera2.CameraMetadata] for valid stream use cases.
     * @see [android.hardware.camera2.params.OutputConfiguration] to see how camera2 framework uses
     *   this.
     */
    public fun getStreamUseCase(valueIfMissing: Long? = null): Long? {
        return config.retrieveOption(STREAM_USE_CASE_OPTION, valueIfMissing)
    }

    /**
     * Returns a CameraDevice template on the given configuration.
     *
     * @param valueIfMissing The value to return if this configuration option has not been set.
     * @return The stored value or `valueIfMissing` if the value does not exist in this
     *   configuration.
     * @see [android.hardware.camera2.CameraMetadata] for valid stream use cases.
     * @see [android.hardware.camera2.params.OutputConfiguration] to see how camera2 framework uses
     *   this.
     */
    public fun getStreamUseHint(valueIfMissing: Long? = null): Long? {
        return config.retrieveOption(STREAM_USE_HINT_OPTION, valueIfMissing)
    }

    /**
     * Returns the stored [CameraDevice.StateCallback].
     *
     * @param valueIfMissing The value to return if this configuration option has not been set.
     *   Defaults to `null`.
     * @return The stored value or `valueIfMissing` if the value does not exist in this
     *   configuration.
     */
    public fun getDeviceStateCallback(
        valueIfMissing: CameraDevice.StateCallback? = null
    ): CameraDevice.StateCallback? {
        return config.retrieveOption(DEVICE_STATE_CALLBACK_OPTION, valueIfMissing)
    }

    /**
     * Returns the stored [CameraCaptureSession.StateCallback].
     *
     * @param valueIfMissing The value to return if this configuration option has not been set.
     *   Defaults to `null`.
     * @return The stored value or `valueIfMissing` if the value does not exist in this
     *   configuration.
     */
    public fun getSessionStateCallback(
        valueIfMissing: CameraCaptureSession.StateCallback? = null
    ): CameraCaptureSession.StateCallback? {
        return config.retrieveOption(SESSION_STATE_CALLBACK_OPTION, valueIfMissing)
    }

    /**
     * Returns the stored [CameraCaptureSession.CaptureCallback].
     *
     * @param valueIfMissing The value to return if this configuration option has not been set.
     *   Defaults to `null`.
     * @return The stored value or `valueIfMissing` if the value does not exist in this
     *   configuration.
     */
    public fun getSessionCaptureCallback(
        valueIfMissing: CaptureCallback? = null
    ): CaptureCallback? {
        return config.retrieveOption(SESSION_CAPTURE_CALLBACK_OPTION, valueIfMissing)
    }

    public fun getSessionRepeatingCaptureCallback(
        valueIfMissing: CaptureCallback? = null
    ): CaptureCallback? {
        return config.retrieveOption(SESSION_REPEATING_CAPTURE_CALLBACK_OPTION, valueIfMissing)
    }

    public fun getStillCaptureTemplateType(valueIfMissing: Int): Int {
        return config.retrieveOption(TEMPLATE_TYPE_OPTION, valueIfMissing)!!
    }

    public fun <ValueT> getStillCaptureOption(
        key: CaptureRequest.Key<ValueT>,
        valueIfMissing: ValueT? = null,
    ): ValueT? {
        @Suppress("UNCHECKED_CAST")
        val opt = key.createStillCaptureRequestOption() as Config.Option<ValueT>
        return config.retrieveOption(opt, valueIfMissing)
    }

    /** Returns the color space of the session. */
    public fun getColorSpace(valueIfMissing: Int? = null): Int? {
        return config.retrieveOption(SESSION_COLOR_SPACE_OPTION, valueIfMissing)
    }

    /**
     * Returns the capture request tag.
     *
     * @param valueIfMissing The value to return if this configuration option has not been set.
     *   Defaults to `null`.
     * @return The stored value or `valueIfMissing` if the value does not exist in this
     *   configuration.
     */
    public fun getCaptureRequestTag(valueIfMissing: Any? = null): Any? {
        return config.retrieveOption(CAPTURE_REQUEST_TAG_OPTION, valueIfMissing)
    }

    /**
     * Returns the physical camera ID.
     *
     * @param valueIfMissing The value to return if this configuration option has not been set.
     *   Defaults to `null`.
     * @return The stored value or `valueIfMissing` if the value does not exist in this
     *   configuration.
     */
    public fun getPhysicalCameraId(valueIfMissing: String? = null): String? {
        return config.retrieveOption(SESSION_PHYSICAL_CAMERA_ID_OPTION, valueIfMissing)
    }

    public fun getTimestampBase(valueIfMissing: Int? = null): Int? {
        return config.retrieveOption(TIMESTAMP_BASE_OPTION, valueIfMissing)
    }

    public fun getDynamicRangeProfile(valueIfMissing: Long? = null): Long? {
        return config.retrieveOption(DYNAMIC_RANGE_PROFILE_OPTION, valueIfMissing)
    }

    public fun getSurfaceGroupId(valueIfMissing: Int): Int {
        return config.retrieveOption(SURFACE_GROUP_ID_OPTION, valueIfMissing)!!
    }

    public fun getMirrorMode(valueIfMissing: Int? = null): Int? {
        return config.retrieveOption(SESSION_MIRROR_MODE_OPTION, valueIfMissing)
    }

    public fun getSessionType(valueIfMissing: Int? = null): Int? {
        return config.retrieveOption(SESSION_TYPE_OPTION, valueIfMissing)
    }

    public fun getSensorPixelModesUsed(valueIfMissing: Set<Int>? = null): Set<Int>? {
        return config.retrieveOption(SENSOR_PIXEL_MODES_USED_OPTION, valueIfMissing)
    }

    /**
     * Builder for creating [Camera2ImplConfig] instance.
     *
     * Use [Builder] for creating [Config] which contains camera2 options only. And use
     * [androidx.camera.camera2.interop.Camera2Interop.Extender] to add Camera2 options on existing
     * other [ExtendableBuilder].
     */
    public class Builder : ExtendableBuilder<Camera2ImplConfig?> {

        private val mutableOptionsBundle = MutableOptionsBundle.create()

        override fun getMutableConfig(): MutableConfig {
            return mutableOptionsBundle
        }

        /** Inserts new capture request option with specific [CaptureRequest.Key] setting. */
        public fun <ValueT> setCaptureRequestOption(
            key: CaptureRequest.Key<ValueT>,
            value: ValueT,
        ): Builder {
            val opt = key.createCaptureRequestOption()
            mutableOptionsBundle.insertOption(opt, value)
            return this
        }

        /**
         * Adds a sensor pixel mode that this output configuration will be used in.
         *
         * @see android.hardware.camera2.params.OutputConfiguration.addSensorPixelModeUsed
         */
        public fun addSensorPixelModeUsed(sensorPixelMode: Int): Builder {
            val current =
                mutableOptionsBundle.retrieveOption(SENSOR_PIXEL_MODES_USED_OPTION, emptySet())!!
            mutableOptionsBundle.insertOption(
                SENSOR_PIXEL_MODES_USED_OPTION,
                current + sensorPixelMode,
            )
            return this
        }

        /** Clears a [CaptureRequest.Key] previously set on this builder. */
        public fun <ValueT> clearCaptureRequestOption(key: CaptureRequest.Key<ValueT>): Builder {
            val opt = key.createCaptureRequestOption()
            mutableOptionsBundle.removeOption(opt)
            return this
        }

        /**
         * Inserts new capture request option with specific [CaptureRequest.Key] setting and
         * [Config.OptionPriority].
         */
        public fun <ValueT> setCaptureRequestOptionWithPriority(
            key: CaptureRequest.Key<ValueT>,
            value: ValueT,
            priority: Config.OptionPriority,
        ): Builder {
            val opt = key.createCaptureRequestOption()
            mutableOptionsBundle.insertOption(opt, priority, value)
            return this
        }

        /**
         * Inserts all capture request options in the map to the setting with
         * [Config.OptionPriority].
         */
        public fun addAllCaptureRequestOptionsWithPriority(
            values: Map<CaptureRequest.Key<*>, Any>,
            priority: Config.OptionPriority,
        ): Builder {
            values.forEach { (key, value) ->
                val opt = key.createCaptureRequestOption()
                mutableOptionsBundle.insertOption(opt, priority, value)
            }
            return this
        }

        /**
         * Removes the capture request options in the map with the specified [CaptureRequest.Key].
         */
        public fun removeCaptureRequestOptions(keys: List<CaptureRequest.Key<*>>): Builder {
            keys.forEach { key ->
                val opt = key.createCaptureRequestOption()
                mutableOptionsBundle.removeOption(opt)
            }
            return this
        }

        /** Inserts options from other [Config] objects. */
        public fun insertAllOptions(config: Config): Builder {
            for (option in config.listOptions()) {
                // Options/values and priority are being copied directly
                @Suppress("UNCHECKED_CAST") val objectOpt = option as Config.Option<Any>
                mutableOptionsBundle.insertOption(
                    objectOpt,
                    config.getOptionPriority(option),
                    config.retrieveOption(objectOpt),
                )
            }
            return this
        }

        /**
         * Builds an immutable [Camera2ImplConfig] from the current state.
         *
         * @return A [Camera2ImplConfig] populated with the current state.
         */
        override fun build(): Camera2ImplConfig {
            return Camera2ImplConfig(OptionsBundle.from(mutableOptionsBundle))
        }
    }

    @RestrictTo(RestrictTo.Scope.LIBRARY)
    public companion object {
        public const val CAPTURE_REQUEST_ID_STEM: String = "camera2.captureRequest.option."
        public const val STILL_CAPTURE_REQUEST_ID_STEM: String = "camera2.stillCapture.option."
        public const val SESSION_PARAMETER_ID_STEM: String = "camera2.sessionParameter.option."

        @JvmField
        public val TEMPLATE_TYPE_OPTION: Config.Option<Int> =
            Config.Option.create(
                "camera2.captureRequest.templateType",
                Int::class.javaPrimitiveType!!,
            )

        @JvmField
        public val DEVICE_STATE_CALLBACK_OPTION: Config.Option<CameraDevice.StateCallback> =
            Config.Option.create(
                "camera2.cameraDevice.stateCallback",
                CameraDevice.StateCallback::class.java,
            )

        @JvmField
        public val SESSION_STATE_CALLBACK_OPTION:
            Config.Option<CameraCaptureSession.StateCallback> =
            Config.Option.create(
                "camera2.cameraCaptureSession.stateCallback",
                CameraCaptureSession.StateCallback::class.java,
            )

        @JvmField
        public val SESSION_CAPTURE_CALLBACK_OPTION: Config.Option<CaptureCallback> =
            Config.Option.create(
                "camera2.cameraCaptureSession.captureCallback",
                CaptureCallback::class.java,
            )

        @JvmField
        public val SESSION_REPEATING_CAPTURE_CALLBACK_OPTION: Config.Option<CaptureCallback> =
            Config.Option.create(
                "camera2.cameraCaptureSession.repeatingCaptureCallback",
                CaptureCallback::class.java,
            )

        @JvmField
        public val STREAM_USE_CASE_OPTION: Config.Option<Long> =
            Config.Option.create(
                "camera2.cameraCaptureSession.streamUseCase",
                Long::class.javaPrimitiveType!!,
            )

        @JvmField
        public val STREAM_USE_HINT_OPTION: Config.Option<Long> =
            Config.Option.create(
                "camera2.cameraCaptureSession.streamUseHint",
                Long::class.javaPrimitiveType!!,
            )

        @JvmField
        public val CAPTURE_REQUEST_TAG_OPTION: Config.Option<Any> =
            Config.Option.create("camera2.captureRequest.tag", Any::class.java)

        @JvmField
        public val SESSION_PHYSICAL_CAMERA_ID_OPTION: Config.Option<String> =
            Config.Option.create(
                "camera2.cameraCaptureSession.physicalCameraId",
                String::class.java,
            )

        @JvmField
        public val TIMESTAMP_BASE_OPTION: Config.Option<Int> =
            Config.Option.create(
                "camera2.cameraCaptureSession.timestampBase",
                Int::class.javaPrimitiveType!!,
            )

        @JvmField
        public val DYNAMIC_RANGE_PROFILE_OPTION: Config.Option<Long> =
            Config.Option.create(
                "camera2.cameraCaptureSession.dynamicRangeProfile",
                Long::class.javaPrimitiveType!!,
            )

        @JvmField
        public val SURFACE_GROUP_ID_OPTION: Config.Option<Int> =
            Config.Option.create(
                "camera2.cameraCaptureSession.surfaceGroupId",
                Int::class.javaPrimitiveType!!,
            )

        @JvmField
        public val STILL_CAPTURE_CALLBACK_OPTION: Config.Option<CaptureCallback> =
            Config.Option.create(
                "camera2.cameraCaptureSession.stillCaptureCallback",
                CaptureCallback::class.java,
            )

        @JvmField
        public val SESSION_COLOR_SPACE_OPTION: Config.Option<Int> =
            Config.Option.create(
                "camera2.cameraCaptureSession.colorSpace",
                Int::class.javaPrimitiveType!!,
            )

        @JvmField
        public val SESSION_MIRROR_MODE_OPTION: Config.Option<Int> =
            Config.Option.create(
                "camera2.cameraCaptureSession.mirrorMode",
                Int::class.javaPrimitiveType!!,
            )

        @JvmField
        public val SESSION_TYPE_OPTION: Config.Option<Int> =
            Config.Option.create(
                "camera2.cameraCaptureSession.sessionType",
                Int::class.javaPrimitiveType!!,
            )

        @JvmField
        public val SENSOR_PIXEL_MODES_USED_OPTION: Config.Option<Set<Int>> =
            Config.Option.create(
                "camera2.cameraCaptureSession.sensorPixelModesUsed",
                Set::class.java,
            )
    }
}

internal fun CaptureRequest.Key<*>.createCaptureRequestOption(): Config.Option<Any> {
    /**
     * Unfortunately, we can't get the Class<T> from the CaptureRequest.Key, so we're forced to
     * erase the type. This shouldn't be a problem as long as we are only using these options within
     * the Camera2ImplConfig and Camera2ImplConfig.Builder classes.
     */
    return Config.Option.create(CAPTURE_REQUEST_ID_STEM + name, Any::class.java, this)
}

internal fun CaptureRequest.Key<*>.createStillCaptureRequestOption(): Config.Option<Any> {
    return Config.Option.create(
        Camera2ImplConfig.STILL_CAPTURE_REQUEST_ID_STEM + name,
        Any::class.java,
        this,
    )
}

internal fun CaptureRequest.Key<*>.createSessionParameterOption(): Config.Option<Any> {
    return Config.Option.create(
        Camera2ImplConfig.SESSION_PARAMETER_ID_STEM + name,
        Any::class.java,
        this,
    )
}

/** Convert the Config to the CaptureRequest key-value map. */
public fun Config.toParameters(): Map<CaptureRequest.Key<*>, Any> {
    val parameters = mutableMapOf<CaptureRequest.Key<*>, Any>()
    for (configOption in listOptions()) {
        if (configOption.id.startsWith(Camera2ImplConfig.SESSION_PARAMETER_ID_STEM)) {
            continue
        }
        val requestKey = configOption.token as? CaptureRequest.Key<*> ?: continue
        val value = retrieveOption(configOption) ?: continue
        parameters[requestKey] = value
    }

    return parameters
}

/**
 * Returns `true` if this [Config] explicitly configures
 * [CameraMetadata.SENSOR_PIXEL_MODE_MAXIMUM_RESOLUTION] as its sole sensor pixel mode (i.e., a
 * maximum-resolution-only stream, excluding dual-mode `{DEFAULT, MAXIMUM_RESOLUTION}` interop
 * streams).
 */
internal fun Config?.usesMaximumResolutionPixelModeOnly(): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || this == null) {
        return false
    }
    val modes = Camera2ImplConfig(this).getSensorPixelModesUsed()
    return modes != null &&
        modes.size == 1 &&
        modes.contains(CameraMetadata.SENSOR_PIXEL_MODE_MAXIMUM_RESOLUTION)
}

/** Convert the Config to the session parameters key-value map. */
public fun Config.extractSessionParameters(): Map<CaptureRequest.Key<*>, Any> {
    val parameters = mutableMapOf<CaptureRequest.Key<*>, Any>()
    for (configOption in listOptions()) {
        if (configOption.id.startsWith(Camera2ImplConfig.SESSION_PARAMETER_ID_STEM)) {
            val requestKey = configOption.token as? CaptureRequest.Key<*> ?: continue
            val value = retrieveOption(configOption) ?: continue
            parameters[requestKey] = value
        }
    }

    return parameters
}
