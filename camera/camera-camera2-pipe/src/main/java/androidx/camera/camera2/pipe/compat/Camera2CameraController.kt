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

package androidx.camera.camera2.pipe.compat

import android.os.Build
import android.view.Surface
import androidx.annotation.GuardedBy
import androidx.annotation.VisibleForTesting
import androidx.camera.camera2.pipe.CameraController
import androidx.camera.camera2.pipe.CameraController.ControllerState
import androidx.camera.camera2.pipe.CameraError
import androidx.camera.camera2.pipe.CameraGraph
import androidx.camera.camera2.pipe.CameraGraphId
import androidx.camera.camera2.pipe.CameraSurfaceManager
import androidx.camera.camera2.pipe.StreamGraph
import androidx.camera.camera2.pipe.StreamId
import androidx.camera.camera2.pipe.StrictMode
import androidx.camera.camera2.pipe.SurfaceTracker
import androidx.camera.camera2.pipe.config.Camera2ControllerScope
import androidx.camera.camera2.pipe.core.Log
import androidx.camera.camera2.pipe.core.Threads
import androidx.camera.camera2.pipe.core.TimeSource
import androidx.camera.camera2.pipe.core.TimestampNs
import androidx.camera.camera2.pipe.graph.GraphListener
import androidx.camera.camera2.pipe.graph.StreamGraphImpl
import androidx.camera.camera2.pipe.internal.CameraStatusMonitor
import androidx.camera.camera2.pipe.internal.CameraStatusMonitor.CameraStatus
import androidx.camera.common.CameraId
import javax.inject.Inject
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * This represents the core state loop for a CameraGraph instance.
 *
 * A camera graph will receive start / stop signals from the application. When started, it will do
 * everything possible to bring up and maintain an active camera instance with the given
 * configuration.
 */
@Camera2ControllerScope
internal class Camera2CameraController
@Inject
constructor(
    // Config & Identifiers
    override val cameraGraphId: CameraGraphId,
    private val graphConfig: CameraGraph.Config,

    // Execution Context
    private val scope: CoroutineScope,
    private val threads: Threads,

    // Core Infrastructure
    private val strictMode: StrictMode,
    private val timeSource: TimeSource,
    private val camera2Quirks: Camera2Quirks,

    // Camera & Device Management
    private val camera2DeviceManager: Camera2DeviceManager,
    private val camera2SystemState: Camera2SystemState,
    private val cameraStatusMonitor: CameraStatusMonitor,
    concurrentSessionSequencers: ConcurrentSessionSequencers,

    // Stream & Surface Management
    private val streamGraph: StreamGraphImpl,
    private val cameraSurfaceManager: CameraSurfaceManager,
    private val surfaceTracker: SurfaceTracker,

    // Capture Session Factories
    private val captureSessionFactory: CaptureSessionFactory,
    private val captureSequenceProcessorFactory: Camera2CaptureSequenceProcessorFactory,

    // Listeners
    private val graphListener: GraphListener,
    private val shutdownListener: ShutdownListener,
) : CameraController {
    private val lock = Any()

    override val cameraId: CameraId
        get() = graphConfig.camera

    override var isForeground: Boolean
        get() = synchronized(lock) { _isForeground }
        set(value) = synchronized(lock) { _isForeground = value }

    @GuardedBy("lock") private var _isForeground: Boolean = true

    @VisibleForTesting
    @GuardedBy("lock")
    internal var controllerState: ControllerState = ControllerState.STOPPED

    @GuardedBy("lock")
    private var cameraAvailability: CameraStatus = CameraStatus.CameraUnavailable(cameraId)

    @GuardedBy("lock") private var lastCameraError: CameraError? = null
    @GuardedBy("lock") private var lastCameraPrioritiesChangedTs: TimestampNs? = null

    @GuardedBy("lock") private var restartJob: Job? = null

    private val concurrentSessionSequencer =
        graphConfig.concurrentCameraGraphs?.let {
            concurrentSessionSequencers.getSequencer(cameraGraphId, it)
        }

    private val closedDeferred = CompletableDeferred<Unit>()

    private var currentCamera: VirtualCamera? = null
    private var currentSession: CaptureSessionState? = null
    private var currentSurfaceMap: Map<StreamId, Surface>? = null

    private var currentCameraStateJob: Job? = null
    private var cameraAvailabilityJob: Job? = null
    private var cameraPrioritiesJob: Job? = null

    init {
        cameraAvailabilityJob = scope.launch {
            cameraStatusMonitor.cameraAvailability.collect { cameraStatus ->
                when (cameraStatus) {
                    is CameraStatus.CameraAvailable -> {
                        check(cameraStatus.cameraId == cameraId)
                        onCameraStatusChanged(cameraStatus)
                    }
                    is CameraStatus.CameraUnavailable -> {
                        check(cameraStatus.cameraId == cameraId)
                        onCameraStatusChanged(cameraStatus)
                    }
                }
            }
        }

        cameraPrioritiesJob = scope.launch {
            cameraStatusMonitor.cameraPriorities.collect {
                onCameraStatusChanged(CameraStatus.CameraPrioritiesChanged)
            }
        }
    }

    override fun start() {
        synchronized(lock) { startLocked() }
    }

    override fun stop() {
        synchronized(lock) { stopLocked() }
    }

    @GuardedBy("lock")
    private fun tryRestart() {
        val currentTimestampTs = timeSource.now()
        if (
            !shouldRestart(
                controllerState,
                lastCameraError,
                cameraAvailability,
                lastCameraPrioritiesChangedTs,
                currentTimestampTs,
            )
        ) {
            if (DEBUG) {
                Log.debug {
                    "$this: Not restarting. " +
                        "Controller state = $controllerState, last camera error = $lastCameraError, " +
                        "camera availability = $cameraAvailability, " +
                        "last camera priorities changed = $lastCameraPrioritiesChangedTs, " +
                        "current timestamp = $currentTimestampTs."
                }
            }
            return
        }

        val restartDelay =
            if (graphConfig.flags.enableRestartDelays) RESTART_TIMEOUT_WHEN_ENABLED
            else 0.milliseconds
        restartJob?.cancel()
        restartJob = scope.launch {
            delay(restartDelay)
            synchronized(lock) {
                if (
                    !isClosed() &&
                        controllerState != ControllerState.STOPPING &&
                        controllerState != ControllerState.STOPPED
                ) {
                    Log.debug { "Restarting ${this@Camera2CameraController}..." }
                    surfaceTracker.registerAllSurfaces()
                    stopLocked()
                    startLocked()
                }
            }
        }
    }

    @GuardedBy("lock")
    private fun startLocked() {
        if (isClosed()) {
            Log.info { "Ignoring start(): $this is already closed" }
            return
        } else if (controllerState == ControllerState.STARTED) {
            Log.warn { "Ignoring start(): $this is already started" }
            return
        }

        // Before opening the camera, make sure the camera2SystemState knows that the graph
        // is now in an active state.
        camera2SystemState.onGraphStarting(cameraGraphId)

        lastCameraError = null
        val cameraId = graphConfig.camera
        val allCameraIds = graphConfig.concurrentCameraGraphs?.cameraIds ?: setOf(cameraId)
        val camera =
            camera2DeviceManager.open(
                cameraId = cameraId,
                sharedCameraIds = (allCameraIds - cameraId).toList(),
                graphListener = graphListener,
                isPrewarm = false,
            ) { _ ->
                isForeground
            }
        if (camera == null) {
            Log.error { "Failed to start $this: Open request submission failed" }
            return
        }

        check(currentCamera == null)
        check(currentSession == null)

        currentCamera = camera
        val session =
            CaptureSessionState(
                graphListener,
                captureSessionFactory,
                captureSequenceProcessorFactory,
                cameraSurfaceManager,
                timeSource,
                graphConfig.flags,
                concurrentSessionSequencer,
                streamGraph,
                strictMode,
                threads,
                scope,
            )
        currentSession = session

        val surfaces: Map<StreamId, Surface>? = currentSurfaceMap
        if (surfaces != null) {
            session.configureSurfaceMap(surfaces)
        }

        controllerState = ControllerState.STARTED
        Log.debug { "Started $this" }
        currentCameraStateJob?.cancel()
        currentCameraStateJob = scope.launch { bindSessionToCamera() }
    }

    @GuardedBy("lock")
    private fun stopLocked() {
        if (isClosed()) {
            Log.warn { "Ignoring stop(): $this is already closed" }
            return
        } else if (
            controllerState == ControllerState.STOPPING ||
                controllerState == ControllerState.STOPPED
        ) {
            Log.warn { "Ignoring stop(): $this already stopping or stopped" }
            return
        }

        val camera = currentCamera
        val session = currentSession

        currentCamera = null
        currentSession = null

        controllerState = ControllerState.STOPPING
        Log.debug { "Stopping $this" }
        detachSessionAndCamera(session, camera)
    }

    private fun onCameraStatusChanged(cameraStatus: CameraStatus) {
        if (DEBUG) {
            Log.debug { "$this ($cameraId) camera status changed: $cameraStatus" }
        }
        synchronized(lock) {
            if (isClosed()) {
                return
            }
            when (cameraStatus) {
                is CameraStatus.CameraAvailable -> cameraAvailability = cameraStatus
                is CameraStatus.CameraUnavailable -> cameraAvailability = cameraStatus
                is CameraStatus.CameraPrioritiesChanged ->
                    lastCameraPrioritiesChangedTs = timeSource.now()
            }
            tryRestart()
        }
    }

    override fun close(): Unit =
        synchronized(lock) {
            if (isClosed()) {
                return
            }
            controllerState = ControllerState.CLOSING
            Log.debug { "Closed $this" }

            val camera = currentCamera
            val session = currentSession

            currentCamera = null
            currentSession = null

            restartJob?.cancel()
            currentCameraStateJob?.cancel()
            currentCameraStateJob = null
            cameraAvailabilityJob?.cancel()
            cameraAvailabilityJob = null
            cameraPrioritiesJob?.cancel()
            cameraPrioritiesJob = null
            cameraStatusMonitor.close()

            detachSessionAndCamera(session, camera)
            if (
                graphConfig.flags.closeCameraDeviceOnClose ||
                    camera2Quirks.shouldCloseCameraBeforeCreatingCaptureSession(cameraId)
            ) {
                Log.debug { "Quirk: Closing $cameraId during $this#close" }
                camera2DeviceManager.close(cameraId)
            }
        }

    override suspend fun awaitClosed(): Boolean {
        Log.debug { "$this#awaitClosed" }
        synchronized(lock) {
            if (controllerState == ControllerState.CLOSED) {
                Log.debug { "$this#awaitClosed: Controller is already closed." }
                return true
            }

            if (controllerState != ControllerState.CLOSING) {
                Log.warn { "$this#awaitClosed: Controller isn't closing!" }
                return false
            }
        }
        closedDeferred.await()
        return true
    }

    override fun updateSurfaceMap(surfaceMap: Map<StreamId, Surface>) {
        // TODO: Add logic to decide if / when to re-configure the Camera2 CaptureSession.
        synchronized(lock) {
                if (isClosed()) {
                    return
                }
                currentSurfaceMap = surfaceMap
                currentSession
            }
            ?.configureSurfaceMap(surfaceMap)
    }

    override fun getOutputLatency(streamId: StreamId?): StreamGraph.OutputLatency? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            return currentSession?.getRealtimeCaptureLatency()?.let {
                // Convert output latency to ns for consistency with stall duration.
                val captureLatencyNs = it.captureLatency * MS_TO_NS
                val processingLatencyNs = it.processingLatency * MS_TO_NS
                StreamGraph.OutputLatency(captureLatencyNs, processingLatencyNs)
            }
        }
        return null
    }

    override fun toString(): String = "Camera2CameraController($cameraGraphId)"

    private suspend fun bindSessionToCamera() {
        val camera: VirtualCamera?
        val session: CaptureSessionState?

        synchronized(lock) {
            camera = currentCamera
            session = currentSession
        }

        if (camera != null && session != null) {
            camera.state.collect { cameraState ->
                when (cameraState) {
                    is CameraStateOpen -> {
                        session.cameraDevice = cameraState.cameraDevice
                    }
                    is CameraStateClosing -> {
                        session.shutdown()
                    }
                    is CameraStateClosed -> {
                        session.shutdown()
                        camera.disconnect()
                        onStateClosed(cameraState, camera, session)
                    }
                    else -> {
                        // Do nothing
                    }
                }
            }
        }
    }

    private fun onStateClosed(
        cameraState: CameraStateClosed,
        camera: VirtualCamera,
        session: CaptureSessionState,
    ) {
        synchronized(lock) {
            if (isClosed()) {
                return
            }
            if (currentCamera == null || currentSession == null) {
                // Another transition (e.g. stop or close) is already in progress; ignore late
                // events.
                return
            }
            if (currentCamera != camera || currentSession != session) {
                // Ignore stale callbacks from a previous camera/session after a newer start.
                return
            }
            currentCamera = null
            currentSession = null
            if (cameraState.cameraErrorCode != null) {
                lastCameraError = cameraState.cameraErrorCode
                if (cameraState.cameraErrorCode.isDisconnected()) {
                    controllerState = ControllerState.DISCONNECTED
                    Log.debug { "$this is disconnected" }
                } else {
                    controllerState = ControllerState.ERROR
                    Log.debug { "$this encountered error: ${cameraState.cameraErrorCode}" }
                }
            } else {
                controllerState = ControllerState.STOPPED
            }

            surfaceTracker.unregisterAllSurfaces()
            tryRestart()
        }
    }

    @GuardedBy("lock")
    private fun detachSessionAndCamera(session: CaptureSessionState?, camera: VirtualCamera?) {
        camera2SystemState.onGraphStopped(cameraGraphId)
        val job = scope.launch {
            session?.shutdown()
            camera?.disconnect()
        }
        if (controllerState == ControllerState.CLOSING) {
            job.invokeOnCompletion {
                synchronized(lock) {
                    controllerState = ControllerState.CLOSED
                    Log.debug { "$this is closed" }
                }

                shutdownListener.onControllerClosed(this)
                closedDeferred.complete(Unit)
                scope.cancel()
            }
        }
    }

    @GuardedBy("lock")
    private fun isClosed() =
        controllerState == ControllerState.CLOSING || controllerState == ControllerState.CLOSED

    internal interface ShutdownListener {
        /**
         * Internally invoked by Camera2CameraController to indicate that it has completed close
         * (i.e., completed its shutdown, notably closing the Surface tokens).
         */
        fun onControllerClosed(cameraController: CameraController)
    }

    companion object {
        private const val DEBUG = false
        private val RESTART_TIMEOUT_WHEN_ENABLED = 700.milliseconds
        private const val MS_TO_NS = 1_000_000
        private val PRIORITIES_CHANGED_THRESHOLD = 200.milliseconds

        @VisibleForTesting
        internal fun shouldRestart(
            controllerState: ControllerState,
            lastCameraError: CameraError?,
            cameraAvailability: CameraStatus,
            lastCameraPrioritiesChangedTs: TimestampNs?,
            currentTs: TimestampNs,
        ): Boolean {
            val cameraAvailableAndOpenable =
                cameraAvailability is CameraStatus.CameraAvailable &&
                    lastCameraError != CameraError.ERROR_CAMERA_DISABLED

            // Camera priorities changed is a on-the-spot signal that doesn't actually indicate
            // whether we do have camera priority. The signal may come in early or late, and other
            // associated signals (e.g., camera disconnect) may also be processed slightly later in
            // CameraPipe. To address the racey nature of these camera signals, here we consider
            // camera priorities changed if we've received such a signal within the last 200ms.
            val prioritiesChanged =
                if (lastCameraPrioritiesChangedTs == null) false
                else (currentTs - lastCameraPrioritiesChangedTs) <= PRIORITIES_CHANGED_THRESHOLD

            when (controllerState) {
                ControllerState.DISCONNECTED ->
                    if (cameraAvailableAndOpenable || prioritiesChanged) {
                        return true
                    } else if (
                        Build.VERSION.SDK_INT in (Build.VERSION_CODES.Q..Build.VERSION_CODES.S_V2)
                    ) {
                        // The camera priorities changed signal experiences issues during [Q, S_V2]
                        // where it might not be invoked as expected. Hence we restart whenever
                        // an opportunity arises.
                        Log.debug { "Quirk for multi-resume activated: Kicking off restart." }
                        return true
                    }
                ControllerState.ERROR ->
                    // If the camera is available, we should restart, provided that we didn't get
                    // an error during graph (session) configuration or the user lacks camera
                    // permission, since we'd be unlikely to succeed under these scenarios.
                    if (
                        cameraAvailableAndOpenable &&
                            lastCameraError != CameraError.ERROR_GRAPH_CONFIG &&
                            lastCameraError != CameraError.ERROR_SECURITY_EXCEPTION
                    ) {
                        return true
                    }
            }

            return false
        }
    }
}
