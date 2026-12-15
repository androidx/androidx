/*
 * Copyright 2020 The Android Open Source Project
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

package androidx.camera.camera2.pipe

import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraConstrainedHighSpeedCaptureSession
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.params.MeteringRectangle
import android.hardware.camera2.params.SessionConfiguration
import android.os.Build
import android.view.Surface
import androidx.annotation.RestrictTo
import androidx.camera.camera2.pipe.CameraGraph.Constants3A.DEFAULT_FRAME_LIMIT
import androidx.camera.camera2.pipe.CameraGraph.Constants3A.DEFAULT_TIME_LIMIT_NS
import androidx.camera.camera2.pipe.CameraGraph.Flags.FinalizeSessionOnCloseBehavior.Companion.OFF
import androidx.camera.camera2.pipe.CameraGraph.OperatingMode.Companion.EXTENSION
import androidx.camera.camera2.pipe.CameraGraph.OperatingMode.Companion.HIGH_SPEED
import androidx.camera.camera2.pipe.CameraGraph.OperatingMode.Companion.NORMAL
import androidx.camera.camera2.pipe.CameraGraph.RepeatingRequestRequirementsBeforeCapture.CompletionBehavior.AT_LEAST
import androidx.camera.camera2.pipe.CameraGraph.RepeatingRequestRequirementsBeforeCapture.CompletionBehavior.EXACT
import androidx.camera.camera2.pipe.CameraGraph.Session
import androidx.camera.camera2.pipe.compat.Camera2Quirks
import androidx.camera.camera2.pipe.core.Log
import androidx.camera.common.CameraFrameNumber
import androidx.camera.common.CameraId
import androidx.camera.common.Metadata
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.map

/** A [CameraGraph] represents the combined configuration and state of a camera. */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public interface CameraGraph : CameraGraphBase<Session>, CameraControls3A {
    /**
     * This defines the configuration, flags, and pre-defined structure of a [CameraGraph] instance.
     * Note that for parameters, null is considered a valid value, and unset keys are ignored.
     *
     * @param camera The Camera2 [CameraId] that this [CameraGraph] represents.
     * @param streams A list of [CameraStream]s to use when building the configuration.
     * @param exclusiveStreamGroups A list of [CameraStream] groups where the [CameraStream]s in a
     *   group aren't expected to used simultaneously.
     * @param input A list of input configurations to support Camera2 Reprocessing.
     * @param sessionTemplate The template id to use when creating the [CaptureRequest] to supply
     *   the default parameters for a [SessionConfiguration] object.
     * @param sessionParameters the extra parameters to apply to the [CaptureRequest] used to supply
     *   the default parameters for a [SessionConfiguration] object. These parameters are *only*
     *   used to create the [CaptureRequest] for session configuration. Use [defaultParameters] or
     *   [requiredParameters] to enforce that the key is set for every request.
     * @param sessionMode defines the [OperatingMode] of the session. May be used to configure a
     *   [CameraConstrainedHighSpeedCaptureSession] for slow motion capture (If available)
     * @param defaultTemplate The default template to be used if a [Request] does not specify one.
     * @param defaultParameters The default parameters to be used for a [Request].
     * @param defaultPhysicalParameters Default per-physical-camera parameters (supporting
     *   [CaptureRequest.Key] and [Metadata.Key]) applied to requests targeting streams on those
     *   physical cameras. Keys must refer to physical cameras configured in [streams] and must not
     *   be the logical [camera].
     * @param defaultListeners A default set of listeners that will be added to every [Request].
     * @param requiredParameters Will override any other configured parameter, and can be used to
     *   enforce that specific keys are always set to specific value for every [CaptureRequest].
     * @param requiredPhysicalParameters Required per-physical-camera parameters (supporting
     *   [CaptureRequest.Key] and [Metadata.Key]) that override other physical parameters for
     *   requests targeting streams on those physical cameras. Logical [requiredParameters] and
     *   physical [requiredPhysicalParameters] are independent namespaces. Keys must refer to
     *   physical cameras configured in [streams] and must not be the logical [camera].
     * @param cameraBackendId If defined, this tells the [CameraGraph] to use a specific
     *   [CameraBackend] to open and operate the camera. The defined [camera] parameter must be a
     *   camera that can be opened by this [CameraBackend]. If this value is null it will use the
     *   default backend that has been configured by [CameraPipe].
     * @param customCameraBackend If defined, this [customCameraBackend] will be created an used for
     *   _only_ this [CameraGraph]. This cannot be defined if [cameraBackendId] is defined.
     */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public data class Config(
        val camera: CameraId,
        val streams: List<CameraStream.Config>,
        val exclusiveStreamGroups: List<List<CameraStream.Config>> = listOf(),
        val input: List<InputStream.Config>? = null,
        val postviewStream: CameraStream.Config? = null,
        val sessionTemplate: RequestTemplate = RequestTemplate(1),
        val sessionParameters: Map<*, Any?> = emptyMap<Any, Any?>(),
        val sessionMode: OperatingMode = NORMAL,
        val defaultTemplate: RequestTemplate = RequestTemplate(1),
        val defaultParameters: Map<*, Any?> = emptyMap<Any, Any?>(),
        val defaultPhysicalParameters: Map<CameraId, Map<*, Any?>> = emptyMap(),
        val defaultListeners: List<Request.Listener> = listOf(),
        val graphStateListeners: List<GraphStateListener> = emptyList(),
        val requiredParameters: Map<*, Any?> = emptyMap<Any, Any?>(),
        val requiredPhysicalParameters: Map<CameraId, Map<*, Any?>> = emptyMap(),
        val cameraBackendId: CameraBackendId? = null,
        val customCameraBackend: CameraBackendFactory? = null,
        val metadataTransform: MetadataTransform = MetadataTransform(),
        val flags: Flags = Flags(),
        val sessionColorSpace: CameraColorSpace? = null,
        // TODO: Internal error handling. May be better at the CameraPipe level.
    ) {
        internal var concurrentCameraGraphs: ConcurrentCameraGraphs? = null

        init {
            check(cameraBackendId == null || customCameraBackend == null) {
                "Setting both cameraBackendId and customCameraBackend is not supported."
            }
            if (defaultPhysicalParameters.isNotEmpty() || requiredPhysicalParameters.isNotEmpty()) {
                val configuredPhysicalCameras = buildSet {
                    for (stream in streams) {
                        for (output in stream.outputs) {
                            val outputCamera = output.camera
                            if (outputCamera != null && outputCamera != camera) {
                                add(outputCamera)
                            }
                        }
                    }
                }
                validatePhysicalParameters(
                    name = "defaultPhysicalParameters",
                    physicalParameters = defaultPhysicalParameters,
                    configuredPhysicalCameras = configuredPhysicalCameras,
                )
                validatePhysicalParameters(
                    name = "requiredPhysicalParameters",
                    physicalParameters = requiredPhysicalParameters,
                    configuredPhysicalCameras = configuredPhysicalCameras,
                )
            }
        }

        private fun validatePhysicalParameters(
            name: String,
            physicalParameters: Map<CameraId, Map<*, Any?>>,
            configuredPhysicalCameras: Set<CameraId>,
        ) {
            for ((physicalCameraId, params) in physicalParameters) {
                require(physicalCameraId != camera) {
                    "$name cannot target logical camera $camera. Use logical parameters instead."
                }
                require(physicalCameraId in configuredPhysicalCameras) {
                    "$name contains unconfigured physical camera $physicalCameraId. " +
                        "Configured physical cameras: $configuredPhysicalCameras"
                }
                for (key in params.keys) {
                    require(key is CaptureRequest.Key<*> || key is Metadata.Key<*>) {
                        "$name for camera $physicalCameraId contains unsupported key: $key " +
                            "(expected CaptureRequest.Key or Metadata.Key)"
                    }
                }
            }
        }
    }

    public class ConcurrentConfig(public val graphConfigs: List<Config>) {
        init {
            check(graphConfigs.size >= 2) {
                "Cannot create ConcurrentGraphConfig without 2 or more CameraGraph.Config(s)"
            }
            val firstConfig = graphConfigs.first()
            check(graphConfigs.all { it.cameraBackendId == firstConfig.cameraBackendId }) {
                "Each CameraGraph.Config must use the same camera backend!"
            }

            val distinctCameraIds = graphConfigs.map { it.camera }.distinct()
            check(distinctCameraIds.size == graphConfigs.size) {
                "Each CameraGraph.Config must have a distinct camera id!"
            }
        }
    }

    /**
     * Defines the repeating request requirements before a non-repeating capture.
     *
     * If `completionBehavior` is [AT_LEAST], repeating frames are completed at least
     * `repeatingFramesToComplete` number of times before submitting capture. However, CameraPipe
     * may wait for more repeating capture frames if required.
     *
     * If [EXACT] is used, any CameraPipe behavior is overwritten and exactly
     * `repeatingFramesToComplete` number of frames are completed before submitting capture. This
     * can be used in conjunction with a `repeatingFramesToComplete` value of zero to disable any
     * CameraPipe quirky behavior added as a workaround. See
     * [Camera2Quirks.getRepeatingRequestFrameCountForCapture] for details.
     *
     * @param repeatingFramesToComplete Number of repeating frames to complete before submitting a
     *   capture. A value of zero implies no such requirement.
     * @param completionBehavior The behavior for how `repeatingFramesToComplete` is handled.
     */
    public class RepeatingRequestRequirementsBeforeCapture(
        public val repeatingFramesToComplete: UInt = 0u,
        public val completionBehavior: CompletionBehavior = AT_LEAST,
    ) {
        /**
         * Defines the behavior for how [repeatingFramesToComplete] parameter of
         * `RepeatingRequestRequirementsBeforeCapture` is handled.
         *
         * @see RepeatingRequestRequirementsBeforeCapture
         */
        public enum class CompletionBehavior {
            AT_LEAST,
            EXACT,
        }
    }

    /**
     * Flags define boolean values that are used to adjust the behavior and interactions with
     * camera2. These flags should default to the ideal behavior and should be overridden on
     * specific devices to be faster or to work around bad behavior.
     */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public data class Flags(
        val configureBlankSessionOnStop: Boolean = false,

        /**
         * When creating a new capture session, the camera framework waits for all the inflight
         * capture requests from the prior session before creating the new session. Calling
         * abortCaptures() triggers an explicit flush on the camera HAL side. Therefore, aborting
         * the captures allows us to switch to a new capture session sooner (see the referenced bug
         * for more info).
         *
         * However, there might be cases where we might not want to trigger the flush. For example,
         * if we're recording a video, we may not want the video recording to be disrupted too
         * early. Hence, this flag is provided so that we can override this behavior.
         *
         * Ideally we should be able to invoke abortCaptures() every time during close. However,
         * improper flush implementations, which seem to occur largely on older devices, have shown
         * to cause irregular behaviors, such as NPEs (b/139448807), capture session entering
         * abnormal states (b/162314023), and (potentially) camera device close stalling based on
         * testing, etc. Hence, we're enabling this behavior by default on API level >= R (30) for
         * now.
         * - Bug(s): b/287020251
         * - API levels: R (30) and above
         */
        val abortCapturesOnStop: Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R,

        /**
         * An override flag for quirk that requires waiting for the last repeating capture request
         * (if any) to start before submitting a non-repeating capture request in case no repeating
         * request has started yet.
         *
         * The value represents how many repeating request captures need to be completed before a
         * non-repeating capture. Note that CameraPipe may have its own logic too. When null,
         * CameraPipe will use its own logic to decide whether such a workaround is required. When
         * zero or negative, CameraPipe will disable such behavior.
         *
         * Please refer to the bugs linked here, or
         * [Camera2Quirks.getRepeatingRequestFrameCountForCapture] for more information. This flag
         * provides the overrides for you to enable a workaround to fix such issues.
         * - Bug(s): b/356792665
         * - API levels: All
         */
        val awaitRepeatingRequestBeforeCapture: RepeatingRequestRequirementsBeforeCapture =
            RepeatingRequestRequirementsBeforeCapture(),

        /**
         * Flag to wait for the last repeating capture request to start before stopping the current
         * capture session. Please refer to the bugs linked here, or
         * [Camera2Quirks.shouldWaitForRepeatingRequestStartOnDisconnect] for more information.
         *
         * This flag provides the overrides for you to override the default behavior (CameraPipe
         * would turn on/off the quirk automatically based on device information).
         * - Bug(s): b/146773463, b/267557892
         * - Device(s): Camera devices on hardware level LEGACY
         * - API levels: All
         */
        val awaitRepeatingRequestOnDisconnect: Boolean? = null,

        /**
         * Flag to finalize [androidx.camera.camera2.pipe.compat.CaptureSessionState] when the
         * CameraGraph is stopped or closed. When a CameraGraph is started, the app might wait for
         * the Surfaces to be released before setting the new Surfaces. This creates a potential
         * deadlock, and this quirk is aimed to mitigate such behavior by releasing the Surfaces
         * (finalizing the session) when the graph is stopped or closed.
         * - Bug(s): b/277310425
         * - Device(s): All (but behaviors might differ across devices)
         * - API levels: All
         */
        val finalizeSessionOnCloseBehavior: FinalizeSessionOnCloseBehavior = OFF,

        /**
         * Flag to close the camera capture session when the CameraGraph is stopped or closed. This
         * is needed in cases where the app does not wish to receive further frames, or in cases
         * where not closing the capture session before closing the camera device might cause the
         * camera close call itself to hang indefinitely.
         * - Bug(s): b/277310425
         * - Device(s): Depends on the situation and the use case.
         * - API levels: All
         */
        val closeCaptureSessionOnDisconnect: Boolean =
            Camera2Quirks.shouldCloseCaptureSessionOnDisconnect(),

        /**
         * Flag to close the camera device when the CameraGraph is closed. This is needed on devices
         * where not closing the camera device before creating a new capture session can lead to
         * crashes.
         * - Bug(s): b/282871038
         * - Device(s): Exynos7870 platforms.
         * - API levels: All
         */
        val closeCameraDeviceOnClose: Boolean = false,

        /**
         * Flag to enable CameraGraph to restart its internal camera controller(s) with a delay. The
         * delay might be needed during Activity switching, to allow time for the preceding Activity
         * to close its CameraGraphs to allow for the succeeding Activity to acquire the same
         * camera.
         * - Bug(s): b/344752133, b/153714651
         * - Device(s): CameraX users
         */
        val enableRestartDelays: Boolean = false,

        /**
         * Extra [FlashMode] values that 3A calls on this CameraGraph should accept, even when the
         * [CameraMetadata] says that the camera device does not support them.
         *
         * By default, unsupported flash modes passed to 3A calls such as
         * [CameraControls3A.update3A] are ignored, leaving the current flash mode unchanged (see
         * `CameraMetadata.isSupported(FlashMode)`). Vendor flash modes are never reported as
         * supported, and [FlashMode.TORCH] is not supported when the camera device has no flash
         * unit. Some devices still need these modes, for example a vendor torch mode, or
         * [FlashMode.TORCH] on a camera without a flash unit to tell the camera device that an
         * external flash (such as a screen flash) is in use. Add those modes here to allow them.
         */
        val additionalSupportedFlashModes: Set<FlashMode> = emptySet(),
    ) {

        @JvmInline
        public value class FinalizeSessionOnCloseBehavior
        private constructor(public val value: Int) {
            public companion object {
                /**
                 * OFF indicates that the CameraGraph only finalizes capture session under regular
                 * conditions, i.e., when the camera device is closed, or when a new capture session
                 * is created.
                 */
                public val OFF: FinalizeSessionOnCloseBehavior = FinalizeSessionOnCloseBehavior(0)

                /**
                 * IMMEDIATE indicates that the CameraGraph will finalize the current session
                 * immediately when the CameraGraph is stopped or closed. This should be the default
                 * behavior for devices that allows for immediate Surface reuse.
                 */
                public val IMMEDIATE: FinalizeSessionOnCloseBehavior =
                    FinalizeSessionOnCloseBehavior(1)

                /**
                 * TIMEOUT indicates that the CameraGraph will finalize the current session on a 2s
                 * timeout when the CameraGraph is stopped or closed. This should only be enabled
                 * for devices that require waiting for Surfaces to be released.
                 */
                public val TIMEOUT: FinalizeSessionOnCloseBehavior =
                    FinalizeSessionOnCloseBehavior(2)
            }
        }
    }

    /**
     * Operating mode defines the major categories of how a CameraGraph instance will operate when
     * not operating a [NORMAL] camera graph.
     *
     * @property NORMAL represents standard camera operation and behavior.
     * @property HIGH_SPEED represents a camera operating at high frame rate, usually used to
     *   produce slow motion videos.
     * @property EXTENSION represents device-specific modes that may operate differently or have
     *   significant limitations in order to produce specific kinds of camera results.
     */
    @JvmInline
    public value class OperatingMode private constructor(internal val mode: Int) {
        public companion object {
            public val NORMAL: OperatingMode = OperatingMode(0)
            public val HIGH_SPEED: OperatingMode = OperatingMode(1)
            public val EXTENSION: OperatingMode = OperatingMode(2)

            public fun custom(mode: Int): OperatingMode {
                require(mode != NORMAL.mode && mode != HIGH_SPEED.mode) {
                    Log.error { "Custom operating mode $mode conflicts with standard modes" }
                }
                return OperatingMode(mode)
            }
        }
    }

    public object Constants3A {
        // Constants related to controlling the time or frame budget a 3A operation should get.
        public const val DEFAULT_FRAME_LIMIT: Int = 60
        public const val DEFAULT_TIME_LIMIT_MS: Int = 3_000
        public const val DEFAULT_TIME_LIMIT_NS: Long = 3_000_000_000L

        // Constants related to metering regions.
        /** No metering region is specified. */
        public val METERING_REGIONS_EMPTY: Array<MeteringRectangle> = emptyArray()

        /**
         * No-op metering regions, this will tell camera device to pick the right metering region
         * for us.
         */
        public val METERING_REGIONS_DEFAULT: Array<MeteringRectangle> =
            arrayOf(MeteringRectangle(0, 0, 0, 0, 0))
    }

    /**
     * A [Session] is an interactive lock for [CameraGraph] and allows state to be changed.
     *
     * Holding this object prevents other systems from acquiring a [Session] until the currently
     * held session is released. Because of its exclusive nature, [Session]s are intended for fast,
     * short-lived state updates, or for interactive capture sequences that must not be altered.
     * (Flash photo sequences, for example).
     *
     * While this object is thread-safe, it should not shared or held for long periods of time.
     * Example: A [Session] should *not* be held during video recording.
     */
    @JvmDefaultWithCompatibility
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public interface Session : CameraControls3A, AutoCloseable {
        /**
         * The currently configured repeating request. If there's no active repeating request, the
         * method would return null.
         *
         * Setting this value to null will attempt to call stopRepeating on the Camera.
         */
        public var repeatingRequest: Request?

        /**
         * Causes the CameraGraph to start or update the current repeating request with the provided
         * [Request] object. The [Request] object may be cached, and may be used for other
         * interactions with the camera (such as updating 3A, or issuing 3A triggers). Note that
         * parameter values set in the request here would override the ones in [Parameters] but
         * would be overwritten by the ones in [Config.requiredParameters].
         */
        public fun startRepeating(request: Request)

        /** Stop the current repeating request. */
        public fun stopRepeating()

        /**
         * Submit the [Request]s to the camera. [Request]s are issued to the Camera, in order, on a
         * background queue. Each call to submit will issue the List of [Request]s to the camera
         * exactly once unless the one or more of the requests are invalid, or unless the requests
         * are aborted via [abort]. The same list of [Request]s may be submitted multiple times.
         */
        public fun submit(requests: List<Request>)

        /**
         * Abort in-flight requests. This will abort *all* requests in the current
         * CameraCaptureSession as well as any requests that are enqueued, but that have not yet
         * been submitted to the camera.
         */
        public fun abort()

        /**
         * Submit the [Request] to the camera. Requests are issued to the Camera, in order, on a
         * background queue. Each call to submit will issue the [Request] to the camera exactly once
         * unless the request is invalid, or unless the requests are aborted via [abort]. The same
         * request can be submitted multiple times.
         */
        public fun submit(request: Request)

        /**
         * Locks the auto-exposure, auto-focus and auto-whitebalance as per the given desired
         * behaviors. This given 3A parameters are applied before the lock is obtained. If 'null'
         * value is passed for a parameter, that parameter is ignored, and the current value for
         * that parameter continues to be applied.
         *
         * If any of the requested modes ([aeMode], [afMode], [awbMode], or [afTriggerStartAeMode])
         * is not supported by the camera device, that mode is ignored (leaving the current value
         * for that mode unchanged) while all other supported parameters in the call are still
         * applied.
         *
         * If convergence is requested ([Lock3ABehavior.AFTER_CURRENT_SCAN] or
         * [Lock3ABehavior.AFTER_NEW_SCAN]) and reaches [frameLimit] or [convergedTimeLimitNs]:
         * - When [lockOnConvergeTimeout] is `false` (default), this method returns early with
         *   [Result3A.Status.FRAME_LIMIT_REACHED] or [Result3A.Status.TIME_LIMIT_REACHED] without
         *   locking.
         * - When [lockOnConvergeTimeout] is `true`, this method proceeds to lock the requested 3A
         *   controls on a best-effort basis; the returned [Deferred] then reflects the outcome of
         *   the locking step ([Result3A.Status.OK] once locked, or
         *   [Result3A.Status.FRAME_LIMIT_REACHED] / [Result3A.Status.TIME_LIMIT_REACHED] if locking
         *   itself reaches its limit).
         *
         * Non-timeout errors during convergence (such as [Result3A.Status.SUBMIT_CANCELLED] or
         * [Result3A.Status.SUBMIT_FAILED]) always return early without locking.
         *
         * @param afTriggerStartAeMode the AeMode value that should override current AeMode for
         *   AF_TRIGGER_START request, this value should not be retained for following requests
         * @param convergedCondition an optional function can be used to identify if the result
         *   frame with correct 3A converge state is received. Returns true to complete the 3A scan
         *   and proceed to lock the 3A state; otherwise it continues receiving frame results until
         *   [frameLimit] or [convergedTimeLimitNs] is reached.
         * @param lockedCondition an optional function can be used to identify if the result frame
         *   with correct 3A lock states are received. Returns true to complete lock 3A task,
         *   otherwise it will continue to receive the frame results until the [frameLimit] or
         *   [lockedTimeLimitNs] is reached.
         * @param frameLimit the maximum number of frames to wait before we give up waiting for each
         *   phase (convergence and locking) to complete.
         * @param convergedTimeLimitNs the maximum time limit in ns we wait before we give up
         *   waiting for 3A convergence to complete.
         * @param lockedTimeLimitNs the maximum time limit in ns we wait before we give up waiting
         *   for 3A locking to complete.
         * @param lockOnConvergeTimeout if `true`, proceeds to lock 3A on a best-effort basis when
         *   convergence reaches [frameLimit] or [convergedTimeLimitNs]; if `false` (default),
         *   returns early without locking on convergence timeout.
         * @return [Result3A], which will contain the latest frame number at which the locks were
         *   applied ([Result3A.Status.OK]) or the frame number at which the method returned early
         *   because either frame limit or time limit was reached, or a non-timeout error status if
         *   submission failed or was cancelled.
         *
         * TODO(sushilnath@): Add support for specifying the AE, AF and AWB modes as well. The
         *   update of modes require special care if the desired lock behavior is immediate. In that
         *   case we have to submit a combination of repeating and single requests so that the AF
         *   skips the initial state of the new mode's state machine and stays locked in the new
         *   mode as well.
         */
        public suspend fun lock3A(
            aeMode: AeMode? = null,
            afMode: AfMode? = null,
            awbMode: AwbMode? = null,
            aeRegions: List<MeteringRectangle>? = null,
            afRegions: List<MeteringRectangle>? = null,
            awbRegions: List<MeteringRectangle>? = null,
            aeLockBehavior: Lock3ABehavior? = null,
            afLockBehavior: Lock3ABehavior? = null,
            awbLockBehavior: Lock3ABehavior? = null,
            afTriggerStartAeMode: AeMode? = null,
            convergedCondition: ((FrameMetadata) -> Boolean)? = null,
            lockedCondition: ((FrameMetadata) -> Boolean)? = null,
            frameLimit: Int = DEFAULT_FRAME_LIMIT,
            convergedTimeLimitNs: Long = DEFAULT_TIME_LIMIT_NS,
            lockedTimeLimitNs: Long = DEFAULT_TIME_LIMIT_NS,
            lockOnConvergeTimeout: Boolean = false,
        ): Deferred<Result3A>

        /**
         * Unlocks auto-exposure, auto-focus, auto-whitebalance. Once they are unlocked they get
         * back to their initial state or resume their auto scan depending on the current mode they
         * are operating in.
         *
         * Providing 'true' for a parameter in this method will unlock that component and if 'false'
         * is provided or the parameter is not specified then it will have no effect on the lock of
         * that component, i.e. if it was locked earlier it will stay locked and if it was already
         * unlocked, it will stay unlocked.
         *
         * @param unlockedCondition an optional function can be used to identify if the result frame
         *   with correct ae, af and awb states are received. Returns true to complete the unlock 3A
         *   task, otherwise it will continue to receive the frame results until the [frameLimit] or
         *   [timeLimitNs] is reached.
         * @param frameLimit the maximum number of frames to wait before we give up waiting for this
         *   operation to complete.
         * @param timeLimitNs the maximum time limit in ns we wait before we give up waiting for
         *   this operation to complete.
         * @return [Result3A], which will contain the latest frame number at which the auto-focus,
         *   auto-exposure, auto-white balance were unlocked as per the method arguments.
         */
        public suspend fun unlock3A(
            ae: Boolean? = null,
            af: Boolean? = null,
            awb: Boolean? = null,
            unlockedCondition: ((FrameMetadata) -> Boolean)? = null,
            frameLimit: Int = DEFAULT_FRAME_LIMIT,
            timeLimitNs: Long = DEFAULT_TIME_LIMIT_NS,
        ): Deferred<Result3A>

        /**
         * This method does pre-capture metering sequence and locks auto-focus. Once the operation
         * completes, we can proceed to take high-quality pictures.
         *
         * Note: Flash will be used during pre-capture metering and during image capture if the AE
         * mode was set to [AeMode.ON_AUTO_FLASH] or [AeMode.ON_ALWAYS_FLASH], thus firing it for
         * low light captures or for every capture, respectively.
         *
         * @param lockedCondition an optional function can be used to identify if the result frame
         *   with correct lock states for ae, af and awb is received. Returns true to complete lock
         *   3A task, otherwise it will continue to receive the frame results until the [frameLimit]
         *   or [timeLimitNs] is reached.
         * @param frameLimit the maximum number of frames to wait before we give up waiting for this
         *   operation to complete.
         * @param timeLimitNs the maximum time limit in ns we wait before we give up waiting for
         *   this operation to complete.
         * @return [Result3A], which will contain the latest frame number at which the locks were
         *   applied or the frame number at which the method returned early because either frame
         *   limit or time limit was reached.
         */
        public suspend fun lock3AForCapture(
            lockedCondition: ((FrameMetadata) -> Boolean)? = null,
            frameLimit: Int = DEFAULT_FRAME_LIMIT,
            timeLimitNs: Long = DEFAULT_TIME_LIMIT_NS,
        ): Deferred<Result3A>

        /**
         * This method does pre-capture metering sequence and locks auto-focus. Once the operation
         * completes, we can proceed to take high-quality pictures.
         *
         * Note: Flash will be used during pre-capture metering and during image capture if the AE
         * mode was set to [AeMode.ON_AUTO_FLASH] or [AeMode.ON_ALWAYS_FLASH], thus firing it for
         * low light captures or for every capture, respectively.
         *
         * @param triggerAf Whether to trigger AF, enabled by default.
         * @param waitForAwb Whether to wait for AWB to converge/lock, disabled by default.
         * @param frameLimit the maximum number of frames to wait before we give up waiting for this
         *   operation to complete.
         * @param timeLimitNs the maximum time limit in ns we wait before we give up waiting for
         *   this operation to complete.
         * @return [Result3A], which will contain the latest frame number at which the locks were
         *   applied or the frame number at which the method returned early because either frame
         *   limit or time limit was reached.
         */
        public suspend fun lock3AForCapture(
            triggerAf: Boolean = true,
            waitForAwb: Boolean = false,
            frameLimit: Int = DEFAULT_FRAME_LIMIT,
            timeLimitNs: Long = DEFAULT_TIME_LIMIT_NS,
        ): Deferred<Result3A>

        /**
         * After submitting pre-capture metering sequence needed by [lock3AForCapture] method, the
         * camera system can internally lock the auto-exposure routine for subsequent still image
         * capture, and if no image capture request is submitted the auto-exposure may not resume
         * its normal scan. This method brings focus and exposure back to normal after high quality
         * image captures using [lock3AForCapture] method.
         *
         * @param cancelAf Whether to trigger AF cancel, enabled by default.
         */
        public suspend fun unlock3APostCapture(cancelAf: Boolean = true): Deferred<Result3A>
    }
}

/**
 * A [CameraGraphBase] represents common properties of CameraGraph and ways to acquire a session for
 * exclusive access.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public interface CameraGraphBase<TSession : Session> : AutoCloseable {
    /**
     * A unique identifier for this camera graph instance. This can be used to identify the graph
     * without holding a hard reference to the camera graph itself.
     */
    public val id: CameraGraphId

    /**
     * This will cause the camera graph to start opening the [CameraDevice] and configuring a
     * [CameraCaptureSession]. While the camera graph is alive it will attempt to keep the camera
     * open, active, and in a configured running state.
     */
    public fun start()

    /**
     * This will cause the camera graph to stop executing requests and close the current Camera2
     * [CameraCaptureSession] (if one is active). The most recent repeating request will be
     * preserved, and any calls to submit a request to a session will be enqueued. To stop requests
     * from being enqueued, close the camera graph.
     */
    public fun stop()

    /**
     * This enables setting parameter values directly without having callers of camera graph to
     * acquire sessions manually, but instead session is acquired on callers' behalf when making
     * changes in [Parameters]. For detailed usage see [Parameters].
     */
    public val parameters: Parameters

    /**
     * This enables setting listeners directly. The listeners would receive callbacks similar to
     * ones added in a [Request]. For detailed usage see [RequestListeners].
     */
    public val listeners: RequestListeners

    /** The [StreamGraph] for this camera graph instance. */
    public val streams: StreamGraph

    /**
     * Returns the state flow of [GraphState], which emits the current state of the camera graph,
     * including when a camera graph is stopped, starting or started.
     */
    public val graphState: StateFlow<GraphState>

    /** Conflated flow of the most recent [CameraFrameNumber]s emitted by this CameraGraph. */
    public val latestFrameNumber: Flow<CameraFrameNumber>

    /** Conflated flow of the most recent [FrameInfo] instances emitted by this CameraGraph. */
    public val latestFrameInfo: Flow<FrameInfo>

    /**
     * This is a hint an app can give to a camera graph to indicate whether the camera is being used
     * in a foreground setting, for example whether the user could see the app itself. This would
     * inform the underlying implementation to open cameras more actively (e.g., longer timeout).
     */
    public var isForeground: Boolean

    /**
     * This configures the camera graph to use a specific Surface for the given stream.
     *
     * Changing a surface may cause the camera to stall and/or reconfigure.
     */
    public fun setSurface(stream: StreamId, surface: Surface?)

    /**
     * CameraPipe allows setting the global audio restriction through [CameraPipe] and audio
     * restrictions on individual camera graphs. When multiple settings are present, the highest
     * level of audio restriction across global and individual camera graphs is used as the device's
     * audio restriction.
     *
     * Sets the audio restriction of camera graph.
     */
    public fun updateAudioRestrictionMode(mode: AudioRestrictionMode)

    /**
     * Locks the auto-exposure, auto-focus and auto-whitebalance as per the given desired behaviors.
     * This given 3A parameters are applied before the lock is obtained. If 'null' value is passed
     * for a parameter, that parameter is ignored, and the current value for that parameter
     * continues to be applied.
     *
     * If any of the requested modes ([aeMode], [afMode], [awbMode], or [afTriggerStartAeMode]) is
     * not supported by the camera device, that mode is ignored (leaving the current value for that
     * mode unchanged) while all other supported parameters in the call are still applied.
     *
     * If convergence is requested ([Lock3ABehavior.AFTER_CURRENT_SCAN] or
     * [Lock3ABehavior.AFTER_NEW_SCAN]) and reaches [frameLimit] or [convergedTimeLimitNs]:
     * - When [lockOnConvergeTimeout] is `false` (default), this method returns early with
     *   [Result3A.Status.FRAME_LIMIT_REACHED] or [Result3A.Status.TIME_LIMIT_REACHED] without
     *   locking.
     * - When [lockOnConvergeTimeout] is `true`, this method proceeds to lock the requested 3A
     *   controls on a best-effort basis; the returned [Deferred] then reflects the outcome of the
     *   locking step ([Result3A.Status.OK] once locked, or [Result3A.Status.FRAME_LIMIT_REACHED] /
     *   [Result3A.Status.TIME_LIMIT_REACHED] if locking itself reaches its limit).
     *
     * Non-timeout errors during convergence (such as [Result3A.Status.SUBMIT_CANCELLED] or
     * [Result3A.Status.SUBMIT_FAILED]) always return early without locking.
     *
     * @param afTriggerStartAeMode the AeMode value that should override current AeMode for
     *   AF_TRIGGER_START request, this value should not be retained for following requests
     * @param convergedCondition an optional function can be used to identify if the result frame
     *   with correct 3A converge state is received. Returns true to complete the 3A scan and
     *   proceed to lock the 3A state; otherwise it continues receiving frame results until
     *   [frameLimit] or [convergedTimeLimitNs] is reached.
     * @param lockedCondition an optional function can be used to identify if the result frame with
     *   correct 3A lock states are received. Returns true to complete lock 3A task, otherwise it
     *   will continue to receive the frame results until the [frameLimit] or [lockedTimeLimitNs] is
     *   reached.
     * @param frameLimit the maximum number of frames to wait before we give up waiting for each
     *   phase (convergence and locking) to complete.
     * @param convergedTimeLimitNs the maximum time limit in ns we wait before we give up waiting
     *   for 3A convergence to complete.
     * @param lockedTimeLimitNs the maximum time limit in ns we wait before we give up waiting for
     *   3A locking to complete.
     * @param lockOnConvergeTimeout if `true`, proceeds to lock 3A on a best-effort basis when
     *   convergence reaches [frameLimit] or [convergedTimeLimitNs]; if `false` (default), returns
     *   early without locking on convergence timeout.
     * @return [Result3A], which will contain the latest frame number at which the locks were
     *   applied ([Result3A.Status.OK]) or the frame number at which the method returned early
     *   because either frame limit or time limit was reached, or a non-timeout error status if
     *   submission failed or was cancelled.
     *
     * TODO(sushilnath@): Add support for specifying the AE, AF and AWB modes as well. The update of
     *   modes require special care if the desired lock behavior is immediate. In that case we have
     *   to submit a combination of repeating and single requests so that the AF skips the initial
     *   state of the new mode's state machine and stays locked in the new mode as well.
     */
    public fun lock3A(
        aeMode: AeMode? = null,
        afMode: AfMode? = null,
        awbMode: AwbMode? = null,
        aeRegions: List<MeteringRectangle>? = null,
        afRegions: List<MeteringRectangle>? = null,
        awbRegions: List<MeteringRectangle>? = null,
        aeLockBehavior: Lock3ABehavior? = null,
        afLockBehavior: Lock3ABehavior? = null,
        awbLockBehavior: Lock3ABehavior? = null,
        afTriggerStartAeMode: AeMode? = null,
        convergedCondition: ((FrameMetadata) -> Boolean)? = null,
        lockedCondition: ((FrameMetadata) -> Boolean)? = null,
        frameLimit: Int = DEFAULT_FRAME_LIMIT,
        convergedTimeLimitNs: Long = DEFAULT_TIME_LIMIT_NS,
        lockedTimeLimitNs: Long = DEFAULT_TIME_LIMIT_NS,
        lockOnConvergeTimeout: Boolean = false,
    ): Deferred<Result3A>

    /**
     * Unlocks auto-exposure, auto-focus, auto-whitebalance. Once they are unlocked they get back to
     * their initial state or resume their auto scan depending on the current mode they are
     * operating in.
     *
     * Providing 'true' for a parameter in this method will unlock that component and if 'false' is
     * provided or the parameter is not specified then it will have no effect on the lock of that
     * component, i.e. if it was locked earlier it will stay locked and if it was already unlocked,
     * it will stay unlocked.
     *
     * @param unlockedCondition an optional function can be used to identify if the result frame
     *   with correct ae, af and awb states are received. Returns true to complete the unlock 3A
     *   task, otherwise it will continue to receive the frame results until the [frameLimit] or
     *   [timeLimitNs] is reached.
     * @param frameLimit the maximum number of frames to wait before we give up waiting for this
     *   operation to complete.
     * @param timeLimitNs the maximum time limit in ns we wait before we give up waiting for this
     *   operation to complete.
     * @return [Result3A], which will contain the latest frame number at which the auto-focus,
     *   auto-exposure, auto-white balance were unlocked as per the method arguments.
     */
    public fun unlock3A(
        ae: Boolean? = null,
        af: Boolean? = null,
        awb: Boolean? = null,
        unlockedCondition: ((FrameMetadata) -> Boolean)? = null,
        frameLimit: Int = DEFAULT_FRAME_LIMIT,
        timeLimitNs: Long = DEFAULT_TIME_LIMIT_NS,
    ): Deferred<Result3A>

    /**
     * Used exclusively interact with the camera via a [TSession] from within an existing suspending
     * function. This function will suspend until the internal mutex lock can be acquired and
     * returned. When possible, prefer [useSession] when possible as it will guarantee that the
     * session will be closed.
     *
     * The returned [TSession] **must** be closed.
     */
    public suspend fun acquireSession(): TSession

    /**
     * Immediately try to acquire access to the internal mutex lock, and return null if it is not
     * currently available.
     *
     * The returned [TSession] **must** be closed.
     */
    public fun acquireSessionOrNull(): TSession?

    /**
     * Used exclusively interact with the camera via a [TSession] from within an existing suspending
     * function. This method will suspend until the internal mutex lock can be acquired. This is
     * similar to [acquireSession] and use with the additional guarantee that all launch and async
     * calls will complete before the lock is released (unless the [TSession] is closed early). The
     * [action] will always execute unless parent scope has been canceled.
     *
     * Example:
     * ```
     * suspend fun process(frameGraph: FrameGraph, analysisStream: CameraStream) {
     *     frameGraph.useSession { session ->
     *         session.capture(
     *             Request(streams = listOf(analysisStream.id))
     *         ).use { frameCapture ->
     *             frameCapture.awaitFrame()?.use { frame ->
     *                 frame.awaitImage(analysisStream.id)?.use { image ->
     *                     // Process image
     *                 }
     *             }
     *         }
     *     }
     * }
     * ```
     */
    public suspend fun <T> useSession(action: suspend CoroutineScope.(TSession) -> T): T

    /**
     * Used to exclusively interact with the camera from a normal function with a [TSession] by
     * acquiring a lock to the internal mutex and running the [action] in the provided [scope]. This
     * is similar to [useSession] with the additional guarantee that multiple calls to
     * [useSessionIn] will be executed in the same order they are invoked in, which is not the case
     * for `scope.launch` or `scope.async`. When possible, prefer using this function when
     * interacting with a [TSession] from non-suspending code. The [action] will always execute
     * unless parent scope has been canceled.
     *
     * Example:
     * ```
     * fun capture(
     *     frameGraph: FrameGraph, jpegStream: CameraStream, scope: CoroutineScope
     * ) {
     *     frameGraph.useSessionIn(scope) { session ->
     *         session.capture(
     *             Request(streams = listOf(jpegStream.id))
     *         ).use { frameCapture ->
     *             frameCapture.awaitFrame()?.use { frame ->
     *                 frame.awaitImage(jpegStream.id)?.use { jpeg ->
     *                     // Save jpeg
     *                 }
     *             }
     *         }
     *     }
     * }
     * ```
     */
    public fun <T> useSessionIn(
        scope: CoroutineScope,
        action: suspend CoroutineScope.(TSession) -> T,
    ): Deferred<T>

    public companion object {
        /**
         * Subscribe to the latest values of a combined set of [CaptureResult.Key]s and
         * [Metadata.Key]s.
         *
         * At least one of [resultKeys] or [metadataKeys] must be non-empty, otherwise
         * [IllegalArgumentException] is thrown.
         *
         * The [listener] will be invoked synchronously on the calling thread (the camera callback
         * thread). Ensure the callback executes quickly to avoid blocking internal camera
         * processing.
         *
         * The callback is triggered only when the resolved value of any tracked key changes, or
         * when a key transitions between being present and absent.
         *
         * Because the aggregator uses a sliding window to reconcile values across partial and total
         * capture results, the returned parameters in [LatestFrameMetadata] may be skewed (i.e.,
         * values for different keys may originate from different frame numbers).
         * - If you require frame-aligned parameters (e.g., matching a specific image for
         *   post-processing), use `latestFrameMetadata` or register a frame listener.
         * - If you require the lowest possible latency for camera state changes (e.g., drawing
         *   active AF/AE indicator regions on a viewfinder overlay), use this subscription
         *   function.
         */
        /**
         * Returns a [Flow] emitting the latest aggregated parameters for the requested set of
         * [CaptureResult.Key]s and [Metadata.Key]s.
         *
         * Emits new values on the camera callback thread. Flow collections should map to a
         * different dispatcher if performing heavy operations.
         *
         * Emits only when the resolved value of any tracked key changes, or when a key transitions
         * between being present and absent.
         *
         * The flow is always conflated (slow consumers will drop intermediate updates to receive
         * the most recent state).
         * - Use frame-aligned listener versions (e.g. `latestFrameMetadata`) if values must align
         *   perfectly to a single frame.
         * - Use this Flow if low-latency updates are preferred (e.g. tracking viewfinder overlays).
         */
        @JvmStatic
        @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
        public fun CameraGraphBase<*>.subscribeToLatestFrameResults(
            captureResultKeys: Set<CaptureResult.Key<*>> = emptySet(),
            metadataKeys: Set<Metadata.Key<*>> = emptySet(),
            filter: ((RequestMetadata) -> Boolean)? = null,
        ): Flow<LatestFrameMetadata> {
            return callbackFlow {
                val listener =
                    RequestListeners.createLatestFrameMetadataListener(
                        captureResultKeys = captureResultKeys,
                        metadataKeys = metadataKeys,
                        filter = filter,
                        listener = { trySend(it) },
                    )
                listeners.add(listener)
                awaitClose { listeners.remove(listener) }
            }
                .conflate()
        }

        /**
         * Returns a [Flow] emitting the latest value of a single [CaptureResult.Key].
         *
         * Emits new values on the camera callback thread.
         *
         * Emits only when the resolved value changes, or when it transitions between being present
         * and absent.
         *
         * The flow is always conflated.
         * - Use frame-aligned listener versions if values must align perfectly to a single frame.
         * - Use this Flow if low-latency updates are preferred.
         */
        @JvmStatic
        @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
        public fun <T : Any> CameraGraphBase<*>.subscribeToLatestFrameResult(
            captureResultKey: CaptureResult.Key<T>,
            filter: ((RequestMetadata) -> Boolean)? = null,
        ): Flow<T?> =
            subscribeToLatestFrameResults(
                    captureResultKeys = setOf(captureResultKey),
                    filter = filter,
                )
                .map { it[captureResultKey] }

        /**
         * Returns a [Flow] emitting the latest value of a single [Metadata.Key].
         *
         * Emits new values on the camera callback thread.
         *
         * Emits only when the resolved value changes, or when it transitions between being present
         * and absent.
         *
         * The flow is always conflated.
         * - Use frame-aligned listener versions if values must align perfectly to a single frame.
         * - Use this Flow if low-latency updates are preferred.
         */
        @JvmStatic
        @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
        public fun <T : Any> CameraGraphBase<*>.subscribeToLatestFrameResult(
            metadataKey: Metadata.Key<T>,
            filter: ((RequestMetadata) -> Boolean)? = null,
        ): Flow<T?> =
            subscribeToLatestFrameResults(metadataKeys = setOf(metadataKey), filter = filter).map {
                it[metadataKey]
            }
    }
}

/**
 * GraphState represents the public-facing state of a [CameraGraph] instance. When created, a
 * [CameraGraph] starts in [GraphStateStopped]. Calling [CameraGraph.start] puts the graph into
 * [GraphStateStarting], and [CameraGraph.stop] puts the graph into [GraphStateStopping]. Remaining
 * states are produced by the underlying camera as a result of these start/stop calls.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public abstract class GraphState internal constructor(private val name: String) {
    /**
     * When the [CameraGraph] is starting. This means we're in the process of opening a (virtual)
     * camera and creating a capture session.
     */
    public object GraphStateStarting : GraphState("GRAPH_STARTING")

    /**
     * When the [CameraGraph] is started. This means a capture session has been successfully created
     * for the [CameraGraph].
     */
    public object GraphStateStarted : GraphState("GRAPH_STARTED")

    /**
     * When the [CameraGraph] is stopping. This means we're in the process of stopping the graph.
     */
    public object GraphStateStopping : GraphState("GRAPH_STOPPING")

    /**
     * When the [CameraGraph] hasn't been started, or stopped. This does not guarantee the closure
     * of the capture session or the camera device itself.
     */
    public object GraphStateStopped : GraphState("GRAPH_STOPPED")

    /**
     * When the [CameraGraph] has encountered an error. If [willAttemptRetry] is true, CameraPipe
     * will retry opening the camera (and creating a capture session).
     */
    public class GraphStateError(
        public val cameraError: CameraError,
        public val willAttemptRetry: Boolean,
    ) : GraphState("GRAPH_ERROR") {
        override fun toString(): String =
            super.toString() + "(cameraError=$cameraError, willAttemptRetry=$willAttemptRetry)"
    }

    override fun toString(): String = name
}

/** @see [CameraDevice.AUDIO_RESTRICTION_NONE] and other constants. */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@JvmInline
public value class AudioRestrictionMode internal constructor(public val value: Int) {
    public companion object {
        public val AUDIO_RESTRICTION_NONE: AudioRestrictionMode = AudioRestrictionMode(0)
        public val AUDIO_RESTRICTION_VIBRATION: AudioRestrictionMode = AudioRestrictionMode(1)
        public val AUDIO_RESTRICTION_VIBRATION_SOUND: AudioRestrictionMode = AudioRestrictionMode(3)
    }
}
