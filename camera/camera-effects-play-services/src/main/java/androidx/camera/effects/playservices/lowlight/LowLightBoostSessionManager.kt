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

package androidx.camera.effects.playservices.lowlight

import android.content.Context
import android.hardware.camera2.TotalCaptureResult
import android.os.Build
import android.os.Handler
import android.os.SystemClock
import android.util.Size
import android.view.Surface
import androidx.annotation.IntRange
import androidx.annotation.RequiresApi
import androidx.annotation.VisibleForTesting
import androidx.annotation.WorkerThread
import androidx.camera.core.Logger
import androidx.camera.core.SurfaceRequest
import androidx.camera.core.impl.CameraCaptureCallback
import androidx.camera.core.impl.CameraCaptureResult
import androidx.camera.core.impl.CameraInfoInternal
import androidx.camera.core.processing.OpenGlRenderer
import androidx.concurrent.futures.CallbackToFutureAdapter
import com.google.android.gms.cameralowlight.LowLightBoostSession
import com.google.android.gms.cameralowlight.SceneDetectorCallback
import java.util.concurrent.Executor

/**
 * Manages the process-wide Google Play Services [LowLightBoostSession] and the camera frames routed
 * through it.
 *
 * The manager owns the shared state: the processor that owns the session (the most recently bound
 * one), the current [SurfaceRequest] and its errors, and the session state (idle, being created, or
 * active). It applies the owner's enabled setting, reports its [LowLightBoostStateSnapshot], reuses
 * the session for the same camera stream, triggers the recovery of a session that died, and
 * releases the session after the camera stream has been idle for a while. It delegates to these
 * collaborators, which keep their own state and report events back to it:
 * - [InputSurfaceProvider]: provides a new camera input [Surface] to each [SurfaceRequest].
 * - [LowLightBoostSessionCreator]: checks the support, installs the Play Services module, and
 *   creates sessions with retries.
 * - [LowLightBoostFrameRouter]: routes camera, passthrough and boosted frames, and detects a
 *   session that stopped producing boosted frames.
 * - [SessionRecoveryPolicy]: throttles and caps background recovery.
 * - [BlockingCallTracker]: runs synchronous Google Play Services calls and tracks how long they
 *   blocked the GL thread.
 * - [LowLightBoostSupport]: checks the resolution and the cached device and camera support.
 *
 * The manager owns [renderPipeline], which is shared with the collaborators:
 * - [InputSurfaceProvider] replaces the input bridge resources for each [SurfaceRequest], and binds
 *   the camera surface of a reusable session to the new input renderer.
 * - [LowLightBoostSessionCreator] prepares the output bridge for each session it creates and owns
 *   delayed cleanup of detached output-bridge resources across session releases and aborted
 *   creations (detaching the output bridge if an uninstalled session was still using it).
 * - [LowLightBoostFrameRouter] renders frames, and binds the session camera surface to the input
 *   bridge if it isn't bound.
 * - The manager binds the camera surface of a created or reused session, detaches the output bridge
 *   and releases the session on active teardown, and releases both bridges on full teardown.
 *
 * Google Play Services allows only one Low Light Boost session at a time, so the session is shared
 * by all [PlayServicesLowLightBoostSurfaceProcessor] instances. Binding Low Light Boost to more
 * than one camera at the same time isn't supported.
 *
 * **Threading:** all instance methods must be called on a single GL thread. [glExecutor] and
 * [glHandler] both run on it, and the processor's [androidx.camera.core.SurfaceProcessor] callbacks
 * are delivered on it. Callbacks from Google Play Services are moved to it, except for the
 * thread-safe marking of a terminated session. So the state needs no locks.
 *
 * The [LowLightBoostSession] requires Android 11 (API level 30). Below that, no session is ever
 * created: the device is reported as unsupported and frames are rendered in passthrough mode.
 */
internal class LowLightBoostSessionManager(
    internal val glExecutor: Executor,
    private val glHandler: Handler,
    rendererFactory: () -> OpenGlRenderer = { ContextAwareOpenGlRenderer() },
    jpegWriter: (Surface, ByteArray) -> Boolean = LowLightBoostRenderPipeline.DEFAULT_JPEG_WRITER,
) {
    internal val renderPipeline =
        LowLightBoostRenderPipeline(
            glHandler = glHandler,
            rendererFactory = rendererFactory,
            onInputFrameAvailable = ::onInputBridgeFrameAvailable,
            onOutputFrameAvailable = ::onOutputBridgeFrameAvailable,
            jpegWriter = jpegWriter,
        )

    private val blockingCalls = BlockingCallTracker()

    private val recoveryPolicy = SessionRecoveryPolicy()

    private val inputSurfaceProvider = InputSurfaceProvider(renderPipeline, glExecutor)

    private val sessionCreator =
        LowLightBoostSessionCreator(
            glExecutor,
            glHandler,
            renderPipeline,
            blockingCalls,
            SessionCreatorHost(),
        )

    private val frameRouter =
        LowLightBoostFrameRouter(renderPipeline, blockingCalls, FrameRouterHost())

    /** The state of the Low Light Boost session. */
    private sealed interface SessionState {
        /** No session exists or is being created. */
        data object Idle : SessionState

        /** A session is being created. Results of other creations are stale. */
        class Creating(val id: Long, val target: SessionTarget) : SessionState

        /** A session exists for [target]. */
        class Active(
            val session: LowLightBoostSession,
            val target: SessionTarget,
            val startTimeMs: Long,
        ) : SessionState
    }

    private var sessionState: SessionState = SessionState.Idle

    private var isModuleInstalling = false

    private var lastCreationId = 0L

    private var currentSurfaceRequest: SurfaceRequest? = null

    // The camera and resolution of currentSurfaceRequest, which background recovery creates a
    // session for. A creation for the current SurfaceRequest always has this target: a request
    // for another stream either starts its own creation or fails, which stops recovery.
    private var currentRequestStream: SessionTarget? = null

    private var currentProcessor: PlayServicesLowLightBoostSurfaceProcessor? = null

    // The last state of the previous owner when the latest SurfaceRequest moved the ownership to
    // another processor, or null. A creation in flight for the same target continues for the new
    // owner, which then reports this state.
    private var previousOwnerState: LowLightBoostStateSnapshot? = null

    private var registeredCameraInfoInternal: CameraInfoInternal? = null

    private var lastBoostStrength: Float? = null

    // The error that makes Low Light Boost unusable for the current camera stream, if any. It is
    // cleared by a SurfaceRequest that starts over (see bindInputSurfaceRequest()), a created
    // session or the full idle release, so toggling Low Light Boost doesn't retry it.
    private var unrecoverableErrorForCurrentStream: LowLightBoostException? = null

    // Whether the last session creation for the current camera stream failed after all retries,
    // the module installation failed, the support check found the device or camera unsupported,
    // or the boosted OpenGL pipeline couldn't be initialized.
    // Background recovery then stops, so the app doesn't see an error change to INACTIVE much
    // later.
    // It is cleared by a SurfaceRequest that starts over, a created session, the app enabling Low
    // Light Boost, the camera stream resuming after a pause, or the full idle release.
    private var creationFailedForCurrentStream = false

    private val idleReleaseRunnable = Runnable { releaseSessionIfStillIdle() }

    private var isIdleReleaseScheduled = false

    private val activeSession: LowLightBoostSession?
        get() = (sessionState as? SessionState.Active)?.session

    /**
     * Forwards camera [TotalCaptureResult] metadata (such as exposure time and ISO sensitivity)
     * from CameraX's capture session to the active [LowLightBoostSession] for scene brightness
     * detection.
     */
    private val sessionCaptureCallback =
        object : CameraCaptureCallback() {
            override fun onCaptureCompleted(
                captureConfigId: Int,
                cameraCaptureResult: CameraCaptureResult,
            ) {
                val totalCaptureResult =
                    cameraCaptureResult.captureResult as? TotalCaptureResult ?: return
                processCaptureResult(totalCaptureResult, cameraCaptureResult.timestamp)
            }
        }

    /**
     * Runs [block] on [session] and returns true if it succeeds. If it throws, e.g. because the
     * session died in Google Play Services, the session is treated as dead via [handleSessionDeath]
     * and false is returned.
     */
    @WorkerThread
    @RequiresApi(Build.VERSION_CODES.R)
    private inline fun runSessionCall(
        session: LowLightBoostSession,
        operation: String,
        block: (LowLightBoostSession) -> Unit,
    ): Boolean {
        return try {
            blockingCalls.call { block(session) }
            true
        } catch (e: Exception) {
            Logger.w(TAG, "LowLightBoostSession $operation failed; treating the session as dead", e)
            handleSessionDeath(session, "LowLightBoostSession $operation failed: ${e.message}", e)
            false
        }
    }

    // Ownership and state: applies the owner's enabled setting and reports its state.

    /** Returns the active [LowLightBoostSession], or null if none is active. */
    @VisibleForTesting internal fun getCurrentSession(): LowLightBoostSession? = activeSession

    /**
     * Called when [processor] toggles Low Light Boost via
     * [PlayServicesLowLightBoostSurfaceProcessor.isLowLightBoostEnabled]. When enabled, resets the
     * recovery throttling, the recovery cap and the failed-creation flag, so a session can be
     * created again, and reports the unrecoverable error of the current [SurfaceRequest] again, if
     * any. Updates the processor's [LowLightBoostStateSnapshot] and the session. When enabled and
     * no session exists, validates the stream and starts a session creation if a downstream output
     * is registered. The output switches between boosted and passthrough frames with the next
     * frames.
     *
     * If another processor owns the session, or no processor does, [processor] reports
     * [LowLightBoostStateSnapshot.OFF], since it isn't processing a camera stream. So does an
     * enabled owner without an active session or an unrecoverable error, unless the Play Services
     * module is still being installed.
     */
    @WorkerThread
    internal fun onBoostEnabledChanged(
        processor: PlayServicesLowLightBoostSurfaceProcessor,
        enabled: Boolean,
    ) {
        val owner = currentProcessor
        if (owner != null && owner !== processor) {
            // The session, its recovery and the request state belong to the owner.
            processor.postState(LowLightBoostStateSnapshot.OFF)
            return
        }
        if (!enabled) {
            lastBoostStrength = null
            processor.postState(LowLightBoostStateSnapshot.OFF)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                activeSession?.let { session ->
                    runSessionCall(session, "enableLowLightBoost") {
                        it.enableLowLightBoost(false)
                    }
                }
            }
            return
        }

        // Enabling is an explicit request from the app, so allow an immediate recovery attempt
        // and reset the recovery cap. Otherwise, after the cap was reached, the state would not
        // retry when enabled again.
        allowNewCreationRound()
        val unrecoverableError = unrecoverableErrorForCurrentStream
        val isOwner = processor === currentProcessor
        if (unrecoverableError != null && isOwner) {
            // Low Light Boost still can't be used for the current SurfaceRequest.
            processor.notifyError(unrecoverableError)
            return
        }

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            processor.postState(LowLightBoostStateSnapshot.OFF)
            return
        }

        val session = activeSession
        if (session != null) {
            if (!runSessionCall(session, "enableLowLightBoost") { it.enableLowLightBoost(true) }) {
                return
            }
            processor.postState(
                if (currentSurfaceRequest != null && isOwner) {
                    stateForBoostStrength(lastBoostStrength)
                } else {
                    LowLightBoostStateSnapshot.OFF
                }
            )
            return
        }

        if (isOwner && sessionState is SessionState.Creating && isModuleInstalling) {
            processor.postState(LowLightBoostStateSnapshot.PENDING_INSTALLATION)
        } else {
            processor.postState(LowLightBoostStateSnapshot.OFF)
        }
        // Start a validated creation once an output can show boosted frames without consuming a
        // background recovery attempt; otherwise the next onOutputSurface() or camera frame
        // triggers it.
        if (!renderPipeline.isOutputSurfacesEmpty()) {
            startSessionCreation(processor)
        }
    }

    /**
     * Allows a new session creation round for the current camera stream after a failed one, and
     * resets the recovery throttling and cap.
     */
    private fun allowNewCreationRound() {
        creationFailedForCurrentStream = false
        recoveryPolicy.reset()
    }

    /** Returns the ACTIVE or INACTIVE state for the scene's [boostStrength]. */
    private fun stateForBoostStrength(boostStrength: Float?): LowLightBoostStateSnapshot =
        if (boostStrength != null && boostStrength >= ACTIVE_BOOST_STRENGTH_THRESHOLD) {
            LowLightBoostStateSnapshot.ACTIVE
        } else {
            LowLightBoostStateSnapshot.INACTIVE
        }

    // Camera input: binds each SurfaceRequest and prepares a session for it.

    /**
     * Binds a new upstream [SurfaceRequest] of the camera [cameraId] to [processor] and registers
     * [sessionCaptureCallback] on the camera's [cameraInfoInternal].
     */
    @WorkerThread
    internal fun bindInputSurfaceRequest(
        processor: PlayServicesLowLightBoostSurfaceProcessor,
        surfaceRequest: SurfaceRequest,
        cameraInfoInternal: CameraInfoInternal,
        cameraId: String,
    ) {
        cancelScheduledSessionRelease()
        val stream = SessionTarget(surfaceRequest.resolution, cameraId)
        // CameraX sends a new SurfaceRequest for the same camera stream when it recreates the
        // pipeline, e.g. after a Preview target rotation change. If it arrives before the current
        // one completes, it keeps the current errors and recovery count, so a failed attempt isn't
        // repeated or reported again. Otherwise, e.g. after the camera stream stopped, it starts
        // over.
        val isSameStream =
            currentSurfaceRequest != null &&
                currentProcessor === processor &&
                currentRequestStream == stream
        if (!isSameStream) {
            unrecoverableErrorForCurrentStream = null
            allowNewCreationRound()
        }
        val previousSurfaceRequest = currentSurfaceRequest
        currentSurfaceRequest = surfaceRequest
        currentRequestStream = stream
        // The camera timestamps of a new stream may not follow the previous ones.
        frameRouter.resetCameraStreamTimestamps()
        previousOwnerState = null
        val previousProcessor = currentProcessor
        currentProcessor = processor
        if (previousProcessor != null && previousProcessor !== processor) {
            // The previous processor no longer owns the session.
            previousOwnerState = previousProcessor.lastPostedState
            previousProcessor.postState(LowLightBoostStateSnapshot.OFF)
            renderPipeline.failAllPendingSnapshots(
                Exception("Failed to snapshot: processor replaced.")
            )
        } else if (previousSurfaceRequest != null && previousSurfaceRequest !== surfaceRequest) {
            renderPipeline.failAllPendingSnapshots(
                Exception("Failed to snapshot: camera stream replaced.")
            )
        }
        updateRegisteredCameraInfo(cameraInfoInternal)
    }

    /**
     * Moves [sessionCaptureCallback] from the previous [CameraInfoInternal], if any, to
     * [newCameraInfoInternal].
     */
    private fun updateRegisteredCameraInfo(newCameraInfoInternal: CameraInfoInternal?) {
        val oldCameraInfoInternal = registeredCameraInfoInternal
        if (oldCameraInfoInternal === newCameraInfoInternal) {
            return
        }
        if (oldCameraInfoInternal != null) {
            try {
                oldCameraInfoInternal.removeSessionCaptureCallback(sessionCaptureCallback)
            } catch (e: RuntimeException) {
                Logger.w(TAG, "Failed to remove session capture callback", e)
            }
            registeredCameraInfoInternal = null
        }
        if (newCameraInfoInternal != null) {
            try {
                newCameraInfoInternal.addSessionCaptureCallback(glExecutor, sessionCaptureCallback)
                registeredCameraInfoInternal = newCameraInfoInternal
            } catch (e: RuntimeException) {
                Logger.w(TAG, "Failed to add session capture callback", e)
            }
        }
    }

    /**
     * Routes [result] to the active [LowLightBoostSession] via [frameRouter] when one exists and
     * Low Light Boost is enabled.
     */
    @WorkerThread
    private fun processCaptureResult(result: TotalCaptureResult, sensorTimestampNs: Long?) {
        if (
            Build.VERSION.SDK_INT < Build.VERSION_CODES.R ||
                currentProcessor?.isLowLightBoostEnabled != true
        ) {
            return
        }
        val session = activeSession ?: return
        frameRouter.onCaptureResult(session, result, sensorTimestampNs)
    }

    /**
     * Provides a new input [Surface] to [surfaceRequest] (see [InputSurfaceProvider]), and when Low
     * Light Boost is enabled either reuses a warm [LowLightBoostSession] or initiates a new session
     * for [resolution] and [cameraId]. When disabled, keeps passthrough rendering and defers
     * session creation until enabled.
     */
    @WorkerThread
    internal fun provideInputSurfaceAndPrepareSession(
        processor: PlayServicesLowLightBoostSurfaceProcessor,
        surfaceRequest: SurfaceRequest,
        resolution: Size,
        cameraId: String,
    ) {
        val previousOwnerState = this.previousOwnerState
        this.previousOwnerState = null

        // Step 1: Provide a new input Surface to CameraX. Only a session that can be reused for
        // this request has its camera surface bound to the new input renderer. Another session is
        // destroyed below.
        val reusableSession =
            (sessionState as? SessionState.Active)
                ?.takeIf { it.target == SessionTarget(resolution, cameraId) }
                ?.session
        val activeCamSurface =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                reusableSession?.let { blockingCalls.cameraSurfaceOf(it) }
            } else {
                null
            }
        val isSurfaceProvided =
            inputSurfaceProvider.provideNewInputSurface(
                surfaceRequest,
                resolution,
                activeCamSurface,
            ) {
                onInputSurfaceClosed(surfaceRequest)
            }
        if (!isSurfaceProvided) {
            failCurrentRequest(
                processor = processor,
                error =
                    LowLightBoostException(
                        LowLightBoostException.ERROR_UNKNOWN,
                        "Failed to initialize the OpenGL pipeline for Low Light Boost",
                    ),
                logMessage = "Failed to initialize the OpenGL pipeline; no Surface is provided.",
            )
            // The SurfaceRequest won't complete, so release its state here.
            onInputSurfaceClosed(surfaceRequest)
            return
        }

        // LowLightBoostSession requires API level 30, so treat the device as unsupported and keep
        // rendering in passthrough mode below it.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            val reason = LowLightBoostSupport.unsupportedDeviceReason()
            failCurrentRequest(processor, reason.error, reason.logMessage)
            return
        }

        // A new SurfaceRequest for the same camera stream that arrives before the current one
        // completes keeps the result of a failed attempt, whose state is already reported. See
        // bindInputSurfaceRequest().
        if (unrecoverableErrorForCurrentStream != null || creationFailedForCurrentStream) {
            Logger.d(TAG, "Low Light Boost already failed for this camera stream; passing through")
            return
        }

        // Step 2: Reuse the active session if it is for the same camera and resolution.
        val target = SessionTarget(resolution, cameraId)
        if (tryReuseExistingSession(processor, target)) {
            return
        }

        // Step 3: Keep a creation in flight for the same target, or cancel one for another target.
        val creating = sessionState as? SessionState.Creating
        if (creating != null) {
            if (creating.target == target) {
                Logger.d(
                    TAG,
                    "LowLightBoostSession creation already in flight for $resolution, camera " +
                        "$cameraId; linking new SurfaceRequest",
                )
                // The creation, e.g. while the module is installed, continues for a new owner, so
                // it reports the same state as the previous owner, including an error, whose
                // status is STATUS_OFF too.
                if (processor.isLowLightBoostEnabled) {
                    if (isModuleInstalling) {
                        processor.postState(LowLightBoostStateSnapshot.PENDING_INSTALLATION)
                    } else if (
                        previousOwnerState != null &&
                            previousOwnerState != LowLightBoostStateSnapshot.OFF
                    ) {
                        processor.postState(previousOwnerState)
                    }
                }
                return
            }
            releaseDetachedSessionState(detachSessionState())
        }
        if (!processor.isLowLightBoostEnabled) {
            processor.postState(LowLightBoostStateSnapshot.OFF)
            return
        }
        startSessionCreation(processor)
    }

    /**
     * Called when the Surface of [surfaceRequest] is no longer used. Unregisters
     * [sessionCaptureCallback] if [surfaceRequest] is still the active request and schedules an
     * idle session release check.
     */
    private fun onInputSurfaceClosed(surfaceRequest: SurfaceRequest) {
        if (currentSurfaceRequest === surfaceRequest) {
            currentSurfaceRequest = null
            currentRequestStream = null
            updateRegisteredCameraInfo(null)
            renderPipeline.failAllPendingSnapshots(
                Exception("Failed to snapshot: camera stream closed.")
            )
        }
        scheduleSessionReleaseIfIdle()
    }

    // Session state: creation, reuse, failures and the created session.

    /** Returns true if the session creation [creationId] is still the current one. */
    private fun isCurrentCreation(creationId: Long): Boolean =
        (sessionState as? SessionState.Creating)?.id == creationId

    /** Starts creating a session for [target] and returns the creation ID. */
    private fun beginSessionCreation(target: SessionTarget): Long {
        val creationId = ++lastCreationId
        sessionState = SessionState.Creating(creationId, target)
        return creationId
    }

    /**
     * Reuses the active session if it is for [target] and its camera/GL surfaces are still valid.
     * Destroys the active session if it can't be reused.
     *
     * @return true if the active session was reused, false if a new session needs to be created.
     */
    @WorkerThread
    @RequiresApi(Build.VERSION_CODES.R)
    private fun tryReuseExistingSession(
        processor: PlayServicesLowLightBoostSurfaceProcessor,
        target: SessionTarget,
    ): Boolean {
        val active = sessionState as? SessionState.Active ?: return false
        if (active.target != target) {
            releaseSessionKeepingInput()
            return false
        }
        val session = active.session
        val camSurface = blockingCalls.cameraSurfaceOf(session)
        val isEnabled = processor.isLowLightBoostEnabled
        if (camSurface == null || !camSurface.isValid || !renderPipeline.outputBridge.isValid()) {
            Logger.w(TAG, "Existing session camera surface or GL intermediate is invalid")
            releaseSessionKeepingInput()
            return false
        }
        try {
            blockingCalls.call { session.enableLowLightBoost(isEnabled) }
        } catch (e: Exception) {
            Logger.w(TAG, "Existing LowLightBoostSession is dead; will recreate", e)
            releaseSessionKeepingInput()
            return false
        }
        Logger.d(
            TAG,
            "Reusing existing LowLightBoostSession for ${target.resolution}, camera " +
                target.cameraId,
        )
        renderPipeline.bindSessionCameraSurfaceToInputBridge(camSurface)
        if (!isEnabled) {
            lastBoostStrength = null
        }
        processor.postState(
            if (isEnabled) {
                stateForBoostStrength(lastBoostStrength)
            } else {
                LowLightBoostStateSnapshot.OFF
            }
        )
        return true
    }

    /**
     * Records [error] as unrecoverable for the current [SurfaceRequest], so no further session is
     * created for it, ends a session creation, if any, and falls back to passthrough mode with
     * [error] reported when [processor] is enabled.
     */
    private fun failCurrentRequest(
        processor: PlayServicesLowLightBoostSurfaceProcessor,
        error: Throwable,
        logMessage: String,
    ) {
        val publicError = LowLightBoostSupport.toPublicError(error)
        unrecoverableErrorForCurrentStream = publicError
        Logger.w(TAG, logMessage)
        if (sessionState is SessionState.Creating) {
            isModuleInstalling = false
            sessionState = SessionState.Idle
        }
        if (processor.isLowLightBoostEnabled) {
            processor.notifyError(publicError)
        } else {
            processor.postState(LowLightBoostStateSnapshot.OFF)
        }
    }

    /**
     * Installs [createdSession] as the active session: enables it, reports the state, registers the
     * scene detector callback and binds its camera surface to
     * [LowLightBoostRenderPipeline.inputBridge]. The output switches to boosted frames when the
     * first one arrives.
     */
    @WorkerThread
    @RequiresApi(Build.VERSION_CODES.R)
    private fun installCreatedSession(
        processor: PlayServicesLowLightBoostSurfaceProcessor,
        createdSession: LowLightBoostSession,
        target: SessionTarget,
    ) {
        isModuleInstalling = false
        sessionState = SessionState.Active(createdSession, target, SystemClock.elapsedRealtime())
        unrecoverableErrorForCurrentStream = null
        creationFailedForCurrentStream = false
        val isEnabled = processor.isLowLightBoostEnabled
        if (
            !runSessionCall(createdSession, "enableLowLightBoost") {
                it.enableLowLightBoost(isEnabled)
            }
        ) {
            return
        }
        processor.postState(
            if (isEnabled) {
                LowLightBoostStateSnapshot.INACTIVE
            } else {
                LowLightBoostStateSnapshot.OFF
            }
        )
        val sceneCallback = SceneDetectorCallback { _, boostStrength ->
            // Ignore late callbacks from a session that is no longer active or while disabled.
            val proc = currentProcessor
            if (activeSession !== createdSession || proc == null || !proc.isLowLightBoostEnabled) {
                return@SceneDetectorCallback
            }
            lastBoostStrength = boostStrength
            proc.postState(stateForBoostStrength(boostStrength))
        }
        try {
            blockingCalls.call {
                createdSession.setSceneDetectorCallback(sceneCallback, glExecutor)
            }
        } catch (e: Exception) {
            Logger.w(TAG, "Failed to setSceneDetectorCallback", e)
        }

        val cameraSurface = blockingCalls.cameraSurfaceOf(createdSession)
        if (cameraSurface != null && cameraSurface.isValid) {
            renderPipeline.bindSessionCameraSurfaceToInputBridge(cameraSurface)
        } else {
            Logger.w(TAG, "Created session has invalid cameraSurface")
            handleSessionDeath(createdSession, "LowLightBoostSession camera surface is invalid")
        }
    }

    /** Receives the outcomes of [sessionCreator]. */
    private inner class SessionCreatorHost : LowLightBoostSessionCreator.Host {
        override val ownerContext: Context?
            get() = currentProcessor?.appContext

        override fun isBoostEnabled(): Boolean = currentProcessor?.isLowLightBoostEnabled ?: false

        override fun isCurrentCreation(creationId: Long): Boolean =
            this@LowLightBoostSessionManager.isCurrentCreation(creationId)

        @RequiresApi(Build.VERSION_CODES.R)
        override fun onCreationAborted() {
            isModuleInstalling = false
            sessionState = SessionState.Idle
        }

        @RequiresApi(Build.VERSION_CODES.R)
        override fun onModuleInstallationStarted() {
            isModuleInstalling = true
            currentProcessor?.let { proc ->
                if (proc.isLowLightBoostEnabled) {
                    proc.postState(LowLightBoostStateSnapshot.PENDING_INSTALLATION)
                }
            }
        }

        @RequiresApi(Build.VERSION_CODES.R)
        override fun onModuleInstalled() {
            isModuleInstalling = false
            currentProcessor?.let { proc ->
                if (proc.lastPostedState == LowLightBoostStateSnapshot.PENDING_INSTALLATION) {
                    proc.postState(LowLightBoostStateSnapshot.OFF)
                }
            }
        }

        @RequiresApi(Build.VERSION_CODES.R)
        override fun onCreationFailed(error: Throwable, unrecoverable: Boolean) {
            isModuleInstalling = false
            val publicError = LowLightBoostSupport.toPublicError(error)
            if (unrecoverable) {
                unrecoverableErrorForCurrentStream = publicError
            }
            creationFailedForCurrentStream = true
            sessionState = SessionState.Idle
            currentProcessor?.let { proc ->
                if (proc.isLowLightBoostEnabled) {
                    proc.notifyError(publicError)
                } else {
                    proc.postState(LowLightBoostStateSnapshot.OFF)
                }
            }
        }

        @RequiresApi(Build.VERSION_CODES.R)
        override fun onCreatedSessionTerminated() {
            isModuleInstalling = false
            sessionState = SessionState.Idle
            val processor = currentProcessor ?: return
            if (!processor.isLowLightBoostEnabled) {
                return
            }
            processor.notifyError(
                LowLightBoostException(
                    LowLightBoostException.ERROR_SESSION_FAILED,
                    "LowLightBoostSession was terminated during creation",
                )
            )
            triggerAutoRecoveryIfNeeded(processor)
        }

        @RequiresApi(Build.VERSION_CODES.R)
        override fun onSessionCreated(session: LowLightBoostSession, target: SessionTarget) {
            // The creator checked that a processor owns the creation right before, on this thread.
            val processor = checkNotNull(currentProcessor)
            installCreatedSession(processor, session, target)
        }

        @RequiresApi(Build.VERSION_CODES.R)
        override fun onSessionTerminated(session: LowLightBoostSession, errorMessage: String) {
            handleSessionDeath(session, errorMessage)
        }
    }

    // Frame routing: wires the frame callbacks of renderPipeline to frameRouter.

    /** Called when a camera frame arrives. See [LowLightBoostFrameRouter.onInputFrameAvailable]. */
    @WorkerThread
    @VisibleForTesting
    internal fun onInputBridgeFrameAvailable(timestampNs: Long, textureTransform: FloatArray) {
        frameRouter.onInputFrameAvailable(timestampNs, textureTransform)
    }

    /**
     * Called when a boosted frame arrives. See [LowLightBoostFrameRouter.onOutputFrameAvailable].
     */
    @WorkerThread
    @VisibleForTesting
    internal fun onOutputBridgeFrameAvailable(timestampNs: Long, textureTransform: FloatArray) {
        frameRouter.onOutputFrameAvailable(timestampNs, textureTransform)
    }

    /** Provides the session state to [frameRouter] and receives its events. */
    private inner class FrameRouterHost : LowLightBoostFrameRouter.Host {
        override val activeSession: LowLightBoostSession?
            get() = this@LowLightBoostSessionManager.activeSession

        override val boostStrength: Float?
            get() = lastBoostStrength

        override fun isBoostEnabled(): Boolean = currentProcessor?.isLowLightBoostEnabled ?: false

        @RequiresApi(Build.VERSION_CODES.R)
        override fun onCameraStreamResumed() {
            // Allow a new creation round and reset the recovery cap if the last one failed, since
            // the cause, e.g. another app holding the session, may be gone now.
            allowNewCreationRound()
        }

        @RequiresApi(Build.VERSION_CODES.R)
        override fun onSessionUnusable(session: LowLightBoostSession, errorMessage: String) {
            handleSessionDeath(session, errorMessage)
        }

        @RequiresApi(Build.VERSION_CODES.R)
        override fun onSessionNeeded() {
            currentProcessor?.let { triggerAutoRecoveryIfNeeded(it) }
        }

        @RequiresApi(Build.VERSION_CODES.R)
        override fun forwardCaptureResult(
            session: LowLightBoostSession,
            result: TotalCaptureResult,
        ) {
            runSessionCall(session, "processCaptureResult") { it.processCaptureResult(result) }
        }
    }

    // Recovery: session death and background recovery.

    /**
     * Handles the death of [session] if it is still the active session: releases it, reports an
     * error while frames are rendered in passthrough mode, and triggers a capped background
     * recovery.
     */
    @WorkerThread
    @RequiresApi(Build.VERSION_CODES.R)
    private fun handleSessionDeath(
        session: LowLightBoostSession,
        errorMessage: String,
        cause: Throwable? = null,
    ) {
        val active = sessionState as? SessionState.Active
        if (active?.session !== session) {
            Logger.d(TAG, "Ignoring death of non-current session $session")
            return
        }
        recoveryPolicy.onSessionDied(active.startTimeMs, SystemClock.elapsedRealtime())
        releaseSessionKeepingInput()
        val processor = currentProcessor
        if (processor == null || !processor.isLowLightBoostEnabled) {
            // Keep the OFF state while Low Light Boost is disabled. A session is created again
            // when it is enabled.
            return
        }
        processor.notifyError(
            LowLightBoostException(LowLightBoostException.ERROR_SESSION_FAILED, errorMessage, cause)
        )
        triggerAutoRecoveryIfNeeded(processor)
    }

    /**
     * Starts a background session recovery for [processor] if it owns the session, there is a
     * current [SurfaceRequest] and a registered output, no session is active or being created, no
     * unrecoverable error occurred for the current [SurfaceRequest], the last session creation
     * didn't fail after all retries, and [SessionRecoveryPolicy.canAttemptRecovery] allows it.
     *
     * Each recovery is one session creation with its own retries, and may report stream validation
     * or lazy client initialization errors through [failCurrentRequest].
     */
    @WorkerThread
    internal fun triggerAutoRecoveryIfNeeded(processor: PlayServicesLowLightBoostSurfaceProcessor) {
        if (
            Build.VERSION.SDK_INT < Build.VERSION_CODES.R ||
                processor !== currentProcessor ||
                !processor.isLowLightBoostEnabled
        ) {
            return
        }
        // Without an output, nothing would show the boosted frames, e.g. after the session was
        // released because the output was removed.
        if (renderPipeline.isOutputSurfacesEmpty()) {
            return
        }
        val now = SystemClock.elapsedRealtime()
        if (!recoveryPolicy.canAttemptRecovery(now)) {
            return
        }
        startSessionCreation(processor) { target ->
            // Record recovery attempt before creation begins so synchronous settlements respect the
            // interval throttle and attempt cap.
            recoveryPolicy.onRecoveryAttempted(now)
            Logger.i(
                TAG,
                "Triggering background Low Light Boost session recovery for " +
                    "${target.resolution}, camera ${target.cameraId}",
            )
        }
    }

    /**
     * Starts creating a [LowLightBoostSession] for [processor] if it owns the current
     * [SurfaceRequest], Low Light Boost is enabled, no unrecoverable or failed attempt blocks this
     * stream, and stream validation and client initialization succeed. Invokes [onBeforeCreate]
     * after validation succeeds and immediately before starting session creation.
     */
    @WorkerThread
    @RequiresApi(Build.VERSION_CODES.R)
    private fun startSessionCreation(
        processor: PlayServicesLowLightBoostSurfaceProcessor,
        onBeforeCreate: (SessionTarget) -> Unit = {},
    ) {
        if (processor !== currentProcessor || !processor.isLowLightBoostEnabled) {
            return
        }
        if (
            sessionState !is SessionState.Idle ||
                unrecoverableErrorForCurrentStream != null ||
                creationFailedForCurrentStream
        ) {
            return
        }
        if (currentSurfaceRequest == null) {
            return
        }
        val target = currentRequestStream ?: return

        // Validate the resolution and cached device/camera support before consuming a recovery
        // attempt or making any Google Play Services IPC calls.
        val unsupportedReason =
            LowLightBoostSupport.unsupportedReasonOrNull(target.resolution, target.cameraId)
        if (unsupportedReason != null) {
            failCurrentRequest(processor, unsupportedReason.error, unsupportedReason.logMessage)
            return
        }
        val client = processor.client
        if (client == null) {
            failCurrentRequest(
                processor = processor,
                error =
                    processor.clientInitializationError
                        ?: IllegalStateException("LowLightBoostClient is null"),
                logMessage = "LowLightBoostClient is null; falling back to passthrough mode.",
            )
            return
        }
        val creationId = beginSessionCreation(target)
        onBeforeCreate(target)
        sessionCreator.checkModuleAndCreateSession(creationId, client, target)
    }

    /**
     * Queues a JPEG snapshot request on [renderPipeline] if [processor] owns the active stream and
     * its OpenGL input bridge is initialized; otherwise fails [completer] immediately.
     */
    @WorkerThread
    internal fun enqueueSnapshot(
        processor: PlayServicesLowLightBoostSurfaceProcessor,
        @IntRange(from = 0, to = 100) jpegQuality: Int,
        @IntRange(from = 0, to = 359) rotationDegrees: Int,
        completer: CallbackToFutureAdapter.Completer<Void>,
    ) {
        if (
            processor !== currentProcessor ||
                currentSurfaceRequest == null ||
                !renderPipeline.inputBridge.isValid()
        ) {
            completer.setException(Exception("Failed to snapshot: pipeline is not ready."))
            return
        }
        renderPipeline.enqueueSnapshot(jpegQuality, rotationDegrees, completer)
    }

    // Idle release and teardown.

    /** Cancels the pending idle session release, if any. */
    @WorkerThread
    internal fun cancelScheduledSessionRelease() {
        if (isIdleReleaseScheduled) {
            glHandler.removeCallbacks(idleReleaseRunnable)
            isIdleReleaseScheduled = false
            Logger.d(TAG, "Cancelled pending session release; keeping session warm")
        }
    }

    /**
     * Schedules a delayed ([SESSION_RELEASE_DELAY_MS]) session teardown if either the downstream
     * output has been removed or the upstream [SurfaceRequest] has closed. Keeping the session warm
     * avoids expensive session re-creation across quick rebinds or lifecycle restarts.
     */
    @WorkerThread
    internal fun scheduleSessionReleaseIfIdle() {
        val isIdle = renderPipeline.isOutputSurfacesEmpty() || currentSurfaceRequest == null
        // Also release the state of an owner without OpenGL resources, e.g. after an OpenGL
        // initialization failure, so its state returns to OFF.
        val hasSession =
            activeSession != null ||
                renderPipeline.inputBridge.inputSurface != null ||
                currentProcessor != null ||
                sessionState !is SessionState.Idle
        if (isIdle && hasSession) {
            cancelScheduledSessionRelease()
            Logger.d(
                TAG,
                "Camera stream idle. Scheduling session release in ${SESSION_RELEASE_DELAY_MS}ms",
            )
            isIdleReleaseScheduled = true
            glHandler.postDelayed(idleReleaseRunnable, SESSION_RELEASE_DELAY_MS)
        }
    }

    /**
     * If the camera stream is still idle, releases the session, and also the OpenGL resources if
     * both the input and the output are gone.
     */
    @WorkerThread
    private fun releaseSessionIfStillIdle() {
        isIdleReleaseScheduled = false
        val processor = currentProcessor
        val outputsEmpty = renderPipeline.isOutputSurfacesEmpty()
        val noRequest = currentSurfaceRequest == null
        if (outputsEmpty && noRequest) {
            Logger.i(
                TAG,
                "Idle timeout reached with no active input or output surfaces; releasing " +
                    "session and all GL resources",
            )
            currentProcessor = null
            destroySessionInternal()
            // Also replaces a state reported without an active session, e.g.
            // PENDING_INSTALLATION or an error, since no camera stream is processed anymore.
            processor?.postState(LowLightBoostStateSnapshot.OFF)
        } else if (outputsEmpty || noRequest) {
            Logger.i(
                TAG,
                "Idle timeout reached; releasing LowLightBoostSession while keeping input " +
                    "bridge warm",
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val detached = detachSessionState()
                val releasedSession = releaseDetachedSessionState(detached)
                // An aborted module installation would otherwise keep reporting
                // PENDING_INSTALLATION. It is reported again if a creation finds the module still
                // missing, e.g. when the output returns.
                val abortedInstallation =
                    detached.wasCreating &&
                        processor?.lastPostedState ==
                            LowLightBoostStateSnapshot.PENDING_INSTALLATION
                if (releasedSession || abortedInstallation) {
                    processor?.postState(LowLightBoostStateSnapshot.OFF)
                }
            }
        }
    }

    private class DetachedSessionState(
        val sessionToRelease: LowLightBoostSession?,
        val wasCreating: Boolean,
    )

    /** Ends the active session or the session creation, if any, without releasing anything. */
    private fun detachSessionState(): DetachedSessionState {
        val state = sessionState
        val detached =
            DetachedSessionState(
                sessionToRelease = (state as? SessionState.Active)?.session,
                wasCreating = state is SessionState.Creating,
            )
        isModuleInstalling = false
        sessionState = SessionState.Idle
        lastBoostStrength = null
        return detached
    }

    /**
     * Releases the session and the boosted OpenGL resources detached by [detachSessionState].
     * Detached resources of a released session or aborted creation are drained and released after
     * [LowLightBoostSessionCreator] cleans up.
     *
     * @return true if a session was released.
     */
    @WorkerThread
    @RequiresApi(Build.VERSION_CODES.R)
    private fun releaseDetachedSessionState(state: DetachedSessionState): Boolean {
        frameRouter.onSessionReleased()
        val detachedOutputResources =
            renderPipeline.detachBoostedSessionResources(
                state.sessionToRelease?.let { blockingCalls.cameraSurfaceOf(it) }
            )
        if (state.sessionToRelease != null) {
            try {
                Logger.d(TAG, "Releasing LowLightBoostSession only (input bridge kept alive)")
                blockingCalls.call { state.sessionToRelease.release() }
            } catch (e: Exception) {
                Logger.w(TAG, "Error releasing LowLightBoostSession", e)
            }
        }
        if (state.sessionToRelease != null || state.wasCreating) {
            sessionCreator.onSessionReleased()
        }
        sessionCreator.releaseAfterCleanupDelay(detachedOutputResources)
        return state.sessionToRelease != null
    }

    /**
     * Destroys only the active [LowLightBoostSession] and detaches
     * [LowLightBoostRenderPipeline.outputBridge] while keeping
     * [LowLightBoostRenderPipeline.inputBridge] alive for uninterrupted passthrough preview.
     *
     * @return true if an active [LowLightBoostSession] was released.
     */
    @WorkerThread
    @RequiresApi(Build.VERSION_CODES.R)
    private fun releaseSessionKeepingInput(): Boolean =
        releaseDetachedSessionState(detachSessionState())

    /**
     * Destroys the active [LowLightBoostSession], unregisters [sessionCaptureCallback], detaches
     * any active [LowLightBoostRenderPipeline.outputBridge] resources for drained delayed cleanup
     * via [LowLightBoostSessionCreator.releaseAfterCleanupDelay], and releases both OpenGL bridges.
     *
     * @return true if an active [LowLightBoostSession] was released.
     */
    @WorkerThread
    internal fun destroySessionInternal(): Boolean {
        cancelScheduledSessionRelease()
        val hadLlbSession =
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && releaseSessionKeepingInput()
        // No SurfaceRequest is bound anymore, so its errors don't apply to the next one.
        currentRequestStream = null
        unrecoverableErrorForCurrentStream = null
        creationFailedForCurrentStream = false
        updateRegisteredCameraInfo(null)
        frameRouter.resetCameraStreamTimestamps()
        // This runs when no SurfaceRequest is bound anymore, after an idle delay, or when tearing
        // down, so the input Surfaces are released even if an older request hasn't completed.
        renderPipeline.releaseBridges()
        inputSurfaceProvider.releaseDetachedResources()
        return hadLlbSession
    }

    private companion object {
        private const val TAG = "LlbSessionManager"

        /**
         * How long the session is kept after the camera stream becomes idle, so a quick rebind,
         * e.g. after a configuration change, reuses it instead of creating a new one. Tuned for
         * Google Play Services Low Light Boost behavior (b/448524973).
         */
        private const val SESSION_RELEASE_DELAY_MS = 2000L

        /** The scene brightness boost strength from which the state is reported as ACTIVE. */
        private const val ACTIVE_BOOST_STRENGTH_THRESHOLD = 0.5f
    }
}
