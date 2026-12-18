/*
 * Copyright 2024 The Android Open Source Project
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

package androidx.xr.arcore.openxr

import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.xr.arcore.runtime.PerceptionRuntime
import androidx.xr.runtime.Config
import androidx.xr.runtime.DepthEstimationMode
import androidx.xr.runtime.DeviceTrackingMode
import androidx.xr.runtime.DisplayBlendMode
import androidx.xr.runtime.FaceTrackingMode
import androidx.xr.runtime.GeospatialMode
import androidx.xr.runtime.HandTrackingMode
import androidx.xr.runtime.PlaneTrackingMode
import androidx.xr.runtime.QrCodeTrackingMode
import androidx.xr.runtime.SpatialAnnotationTrackingMode
import androidx.xr.runtime.XrDevice
import androidx.xr.runtime.getNativeInstanceData
import androidx.xr.runtime.interfaces.XrNativeInstanceProvider.Companion.INVALID_HANDLE
import androidx.xr.runtime.internal.FaceTrackingNotCalibratedException
import androidx.xr.runtime.manifest.HAND_TRACKING
import kotlin.properties.Delegates
import kotlin.time.ComparableTimeMark
import kotlin.time.Duration.Companion.nanoseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay

/**
 * Implementation of the [PerceptionRuntime] interface using OpenXR.
 *
 * @property perceptionManager that manages the perception capabilities of a runtime using OpenXR
 */
@OptIn(androidx.xr.runtime.ExperimentalSpatialAnnotationsApi::class)
internal class OpenXrRuntime(
    private val context: Context,
    override val perceptionManager: OpenXrPerceptionManager,
    val timeSource: OpenXrTimeSource,
) : PerceptionRuntime {

    companion object {
        private const val KEY_API_KEY = "com.google.android.ar.API_KEY"
        private val contextList = mutableListOf<Context>()

        private const val TARGET_UPDATE_HZ = 50.0
        val TARGET_UPDATE_DURATION = 1.0.seconds / TARGET_UPDATE_HZ
    }

    /** Start time of the previous iteration of the update loop. */
    private var startTimePreviousIteration = 0.nanoseconds

    /**
     * A pointer to the native OpenXrManager. Only valid after [initialize] and before [destroy]
     * have been called.
     */
    var nativePointer: Long = INVALID_HANDLE
        private set(value) {
            field = value
        }

    /**
     * A pointer to the native XrSession. Only valid after [initialize] and before [destroy] have
     * been called.
     */
    override var sessionPointer: Long = INVALID_HANDLE
        private set(value) {
            field = value
        }

    /**
     * A pointer to the native XrInstance. Only valid after [initialize] and before [destroy] have
     * been called.
     */
    var instancePointer: Long = INVALID_HANDLE
        private set(value) {
            field = value
        }

    /** The current state of the runtime configuration for the session. */
    override var config: Config = Config.Builder().build()
        private set

    var instanceProcAddr: Long = INVALID_HANDLE
        private set

    private var isSessionProvidedByRuntime: Boolean by Delegates.notNull()

    override fun initialize() {
        // TODO: b/597093159 - Remove try/catch guard once the prebuilt arcore.so includes
        // nativeOnLoad().
        try {
            // Run one-time library init inside libandroidx.xr.arcore.openxr.so.
            nativeOnLoad()
        } catch (_: UnsatisfiedLinkError) {
            // Older arcore.so prebuilt without nativeOnLoad().
        }
        nativePointer = nativeGetPointer()
        val nativeInstanceData = XrDevice.getCurrentDevice(context).getNativeInstanceData(context)
        instancePointer = nativeInstanceData.instancePointer
        instanceProcAddr = nativeInstanceData.functionTablePointer
        val nativeSessionPointer = nativeInstanceData.sessionPointer

        // TODO(b/543942634): Remove this once we migrate off of legacy natives.
        if (nativeSessionPointer == INVALID_HANDLE) {
            check(
                nativeInit(context, startPollingThread = false, instancePointer, instanceProcAddr)
            )
            sessionPointer = nativeGetXrSessionHandle()
            isSessionProvidedByRuntime = false
        } else {
            sessionPointer = nativeSessionPointer
            check(
                nativeInit(
                    context,
                    startPollingThread = false,
                    instancePointer,
                    sessionPointer,
                    instanceProcAddr,
                )
            )
            isSessionProvidedByRuntime = true
        }
        contextList.add(context)
        setAuthentication(context)
    }

    override fun resume() {
        // (b/412663675): This is a temporary solution to split the init and resume portions of the
        // lifecycle. Ideally make this two different functions.
        // The initialization will be a no-op but it will start the polling loop for the resumed
        // lifecycle.
        if (isSessionProvidedByRuntime) {
            check(
                nativeInit(
                    context,
                    startPollingThread = true,
                    instancePointer,
                    sessionPointer,
                    instanceProcAddr,
                )
            )
        } else {
            check(nativeInit(context, startPollingThread = true, instancePointer, instanceProcAddr))
        }
    }

    override fun pause() {
        if (!nativePause()) {
            // Native pause fails when the OpenXR runtime is not running, so
            // we should clean up its state so that it can be re-initialized
            // later when resume() is called.
            nativeDeInit()
        }
    }

    /** Pace the update loop cadence according to [TARGET_UPDATE_HZ]. */
    override suspend fun prepareForUpdate() {
        // Determine how long to delay based on the start time of the previous iteration.
        val now = System.nanoTime().nanoseconds
        val previousIterationDuration = now - startTimePreviousIteration
        val delayDuration = TARGET_UPDATE_DURATION - previousIterationDuration

        if (delayDuration > 0.nanoseconds) {
            delay(delayDuration)
            // In case the delay woke us up late, use the time when we should have awoken to
            // preserve the update loop cadence.
            startTimePreviousIteration += TARGET_UPDATE_DURATION
        } else {
            // The previous iteration took longer than expected. Proceed immediately. Also, the
            // previous iteration's start time is too far in the past, reset it to now.
            startTimePreviousIteration = now
        }
    }

    override suspend fun update(): ComparableTimeMark {
        // TODO: b/345314364 - Implement this method properly once the native manager supports it.
        // Currently the native manager handles this via an internal looping mechanism.
        val now = timeSource.markNow()
        val xrTime = timeSource.getXrTime(now)

        if (config.planeTracking != PlaneTrackingMode.DISABLED) {
            perceptionManager.updatePlanes(xrTime)
        }

        if (!config.augmentedObjectCategories.isEmpty()) {
            perceptionManager.updateAugmentedObjects(xrTime)
        }

        if (config.augmentedImageDatabase?.entries?.isNotEmpty() == true) {
            perceptionManager.updateAugmentedImages(xrTime)
        }

        if (config.qrCodeTracking != QrCodeTrackingMode.DISABLED) {
            perceptionManager.updateQrCode(xrTime)
        }

        if (config.getSpatialAnnotationTracking() != SpatialAnnotationTrackingMode.DISABLED) {
            perceptionManager.updateSpatialAnnotations(xrTime)
        }

        perceptionManager.update(xrTime)
        return now
    }

    override fun configure(config: Config) {
        if (config.geospatial == GeospatialMode.INERTIAL) {
            throw UnsupportedOperationException(
                "Failed to configure session, runtime does not support GeospatialMode.INERTIAL"
            )
        }

        if (config.depthEstimation == DepthEstimationMode.SMOOTH_AND_RAW) {
            throw UnsupportedOperationException(
                "Failed to configure session, runtime does not support raw and smooth depth simultaneously."
            )
        }

        // TODO(b/422808099): OpenXR does not properly return
        // XR_ERROR_PERMISSION_INSUFFICIENT when the HAND_TRACKING permission is not
        // granted, so we manually check it here.
        if (
            config.handTracking != HandTrackingMode.DISABLED &&
                ContextCompat.checkSelfPermission(context, HAND_TRACKING) !=
                    PackageManager.PERMISSION_GRANTED
        ) {
            throw SecurityException()
        }

        config.augmentedImageDatabase?.let {
            if (perceptionManager.imageDatabaseMaxLoadedImageCount == 0) {
                throw UnsupportedOperationException(
                    "Failed to configure session, augmented image tracking is not supported."
                )
            }

            if (
                it.entries.isEmpty() ||
                    it.entries.size > perceptionManager.imageDatabaseMaxLoadedImageCount
            ) {
                throw IllegalArgumentException(
                    "Failed to configure session, the image database has exceeded the maximum number of entries."
                )
            }

            val isPhysicalSizeEstimationSupported =
                perceptionManager.isPhysicalSizeEstimationSupported
            it.entries.forEach { entry ->
                if (entry.widthInMeters <= 0f && !isPhysicalSizeEstimationSupported) {
                    throw IllegalArgumentException(
                        "Failed to configure session, the image database entries requires the widthInMeters parameter to be higher than 0f."
                    )
                }
            }
        }

        if (config.qrCodeTracking != QrCodeTrackingMode.DISABLED) {
            if (
                config.qrCodeSizeMeters < 0f ||
                    (config.qrCodeSizeMeters == 0f &&
                        !perceptionManager.isQrCodeSizeEstimationSupported)
            ) {
                throw IllegalArgumentException(
                    "Failed to configure session: " +
                        if (config.qrCodeSizeMeters < 0f) {
                            "qrCodeSizeMeters must be a non-negative value."
                        } else {
                            "the device does not support QR code size estimation and " +
                                "qrCodeSizeMeters is 0, which requires size estimation."
                        }
                )
            }
        }

        val objectLabels: MutableList<Long> = mutableListOf()
        var objectMode: Int = 0

        for (category in config.augmentedObjectCategories) {
            objectLabels.add(nativeValueFromCategory(category))
            // Set objectMode to 1 to indicate that object tracking is enabled.
            objectMode = 1
        }

        // TODO(b/425697141): Remove this when instrumentation tests support HEAD_TRACKING
        // permission so we can call native functions.
        if (!Build.FINGERPRINT.contains("robolectric")) {
            when (
                nativeConfigureSession(
                    planeTracking = config.planeTracking.mode,
                    handTracking = config.handTracking.mode,
                    deviceTracking = config.deviceTracking.mode,
                    depthEstimation = config.depthEstimation.mode,
                    anchorPersistence = config.anchorPersistence.mode,
                    faceTracking = config.faceTracking.mode,
                    eyeTracking = config.eyeTracking.mode,
                    objectTracking = objectMode,
                    objectLabels = objectLabels.toLongArray(),
                    geospatial = config.geospatial.mode,
                    augmentedImageDatabase =
                        config.augmentedImageDatabase?.let {
                            OpenXrAugmentedImageDatabase.fromAugmentedImageDatabase(it)
                        },
                    qrCodeTracking = config.qrCodeTracking.mode,
                    qrCodeSizeMeters = config.qrCodeSizeMeters,
                    spatialAnnotationTracking = config.getSpatialAnnotationTracking().mode,
                )
            ) {
                -2L ->
                    throw RuntimeException(
                        "There was an unknown runtime error configuring the session."
                    ) // XR_ERROR_RUNTIME_FAILURE
                -8L ->
                    throw UnsupportedOperationException(
                        "Feature not supported."
                    ) // XR_ERROR_FEATURE_UNSUPPORTED
                -12L ->
                    throw IllegalStateException(
                        "One or more objects are null. Has the OpenXrManager been created?"
                    ) // XR_ERROR_HANDLE_INVALID
                -1000710000L -> throw SecurityException() // XR_ERROR_PERMISSION_INSUFFICIENT
            }
        }

        if (config.handTracking != this.config.handTracking) {
            if (config.handTracking == HandTrackingMode.BOTH) {
                perceptionManager.xrResources.addUpdatable(perceptionManager.xrResources.leftHand)
                perceptionManager.xrResources.addUpdatable(perceptionManager.xrResources.rightHand)
            } else {
                perceptionManager.xrResources.removeUpdatable(
                    perceptionManager.xrResources.leftHand
                )
                perceptionManager.xrResources.removeUpdatable(
                    perceptionManager.xrResources.rightHand
                )
            }
        }

        if (config.deviceTracking != this.config.deviceTracking) {
            if (config.deviceTracking == DeviceTrackingMode.SPATIAL) {
                perceptionManager.xrResources.addUpdatable(perceptionManager.xrResources.arDevice)
            } else {
                perceptionManager.xrResources.removeUpdatable(
                    perceptionManager.xrResources.arDevice
                )
                perceptionManager.xrResources.arDevice.resetTrackingState()
            }
        }

        if (config.depthEstimation != this.config.depthEstimation) {
            perceptionManager.xrResources.leftDepth.updateDepthEstimationMode(
                config.depthEstimation
            )
            perceptionManager.xrResources.rightDepth.updateDepthEstimationMode(
                config.depthEstimation
            )
            perceptionManager.depthEstimationMode = config.depthEstimation
        }

        if (config.faceTracking != this.config.faceTracking) {
            if (config.faceTracking == FaceTrackingMode.BLEND_SHAPES) {
                if (!nativeGetFaceTrackerCalibration()) {
                    throw FaceTrackingNotCalibratedException()
                }
                perceptionManager.xrResources.addUpdatable(perceptionManager.xrResources.userFace)
            } else {
                perceptionManager.xrResources.removeUpdatable(
                    perceptionManager.xrResources.userFace
                )
            }
        }

        if (config.eyeTracking != this.config.eyeTracking) {
            perceptionManager.eyeTrackingMode = config.eyeTracking
        }

        if (config.geospatial != this.config.geospatial) {
            if (config.geospatial == GeospatialMode.SPATIAL) {
                perceptionManager.xrResources.addUpdatable(perceptionManager.xrResources.geospatial)
            } else {
                perceptionManager.xrResources.removeUpdatable(
                    perceptionManager.xrResources.geospatial
                )
            }
        }

        if (config.getSpatialAnnotationTracking() != this.config.getSpatialAnnotationTracking()) {
            if (config.getSpatialAnnotationTracking() == SpatialAnnotationTrackingMode.DISABLED) {
                perceptionManager.stopSpatialAnnotationTracking(emptyList())
            }
        }

        this.config = config
    }

    override fun destroy() {
        // TODO: b/422830134 - Remove this check once there are multiple OpenXrManagers.
        contextList.remove(context)
        if (contextList.isEmpty()) {
            try {
                perceptionManager.clear()
            } finally {
                nativeDeInit()
                nativePointer = INVALID_HANDLE
                sessionPointer = INVALID_HANDLE
                instancePointer = INVALID_HANDLE
                isSessionProvidedByRuntime = false
            }
        }
    }

    @Suppress("RestrictedApiAndroidX")
    private fun setAuthentication(context: Context) {
        var apiKey: String? = null
        try {
            val appInfo =
                context.packageManager.getApplicationInfo(
                    context.packageName,
                    PackageManager.GET_META_DATA,
                )
            apiKey = appInfo.metaData?.getString(KEY_API_KEY)?.takeIf { it.isNotEmpty() }
        } catch (e: PackageManager.NameNotFoundException) {
            // Did not read an API key from Application
        }

        if (apiKey == null && context is Activity) {
            try {
                val activityInfo =
                    context.packageManager.getActivityInfo(
                        context.componentName,
                        PackageManager.GET_META_DATA,
                    )
                apiKey = activityInfo.metaData?.getString(KEY_API_KEY)?.takeIf { it.isNotEmpty() }
            } catch (e: PackageManager.NameNotFoundException) {
                // Did not read an API key from Activity
            }
        }

        if (apiKey == null) {
            nativeSetKeylessAuth()
        } else {
            nativeSetApiKeyAuth(apiKey)
        }
    }

    private external fun nativeOnLoad()

    private external fun nativeGetPointer(): Long

    private external fun nativeInit(
        context: Context,
        startPollingThread: Boolean,
        instancePointer: Long,
        instanceProcAddr: Long,
    ): Boolean

    private external fun nativeInit(
        context: Context,
        startPollingThread: Boolean,
        instancePointer: Long,
        sessionPointer: Long,
        instanceProcAddr: Long,
    ): Boolean

    private external fun nativeDeInit(): Boolean

    private external fun nativePause(): Boolean

    private external fun nativeConfigureSession(
        planeTracking: Int,
        handTracking: Int,
        deviceTracking: Int,
        depthEstimation: Int,
        anchorPersistence: Int,
        faceTracking: Int = 0,
        eyeTracking: Int,
        objectTracking: Int,
        objectLabels: LongArray,
        geospatial: Int,
        augmentedImageDatabase: OpenXrAugmentedImageDatabase? = null,
        qrCodeTracking: Int,
        qrCodeSizeMeters: Float = 0f,
        spatialAnnotationTracking: Int,
    ): Long

    private external fun nativeGetFaceTrackerCalibration(): Boolean

    private external fun nativeGetXrSessionHandle(): Long

    private external fun nativeSetApiKeyAuth(apiKey: String)

    private external fun nativeSetKeylessAuth()
}

internal fun DisplayBlendMode.Companion.fromOpenXrEnvironmentBlendMode(
    type: Int
): DisplayBlendMode =
    when (type) {
        1 -> NO_DISPLAY // XR_ENVIRONMENT_BLEND_MODE_OPAQUE
        2 -> ADDITIVE // XR_ENVIRONMENT_BLEND_MODE_ADDITIVE
        3 -> ALPHA_BLEND // XR_ENVIRONMENT_BLEND_MODE_ALPHA_BLEND
        else -> {
            throw IllegalStateException("Invalid environment blend mode.")
        }
    }
