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

import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraExtensionSession
import android.os.Build
import android.view.Surface
import androidx.annotation.GuardedBy
import androidx.camera.camera2.pipe.CameraError
import androidx.camera.camera2.pipe.CameraGraph
import androidx.camera.camera2.pipe.CameraGraph.Flags.FinalizeSessionOnCloseBehavior
import androidx.camera.camera2.pipe.CameraSurfaceManager
import androidx.camera.camera2.pipe.GraphState
import androidx.camera.camera2.pipe.OutputId
import androidx.camera.camera2.pipe.StreamGraph
import androidx.camera.camera2.pipe.StreamId
import androidx.camera.camera2.pipe.StrictMode
import androidx.camera.camera2.pipe.core.Debug
import androidx.camera.camera2.pipe.core.Log
import androidx.camera.camera2.pipe.core.Threads
import androidx.camera.camera2.pipe.core.TimeSource
import androidx.camera.camera2.pipe.core.TimestampNs
import androidx.camera.camera2.pipe.core.Timestamps
import androidx.camera.camera2.pipe.core.Timestamps.formatMs
import androidx.camera.camera2.pipe.graph.GraphListener
import androidx.camera.camera2.pipe.graph.GraphRequestProcessor
import java.util.Collections.synchronizedMap
import java.util.concurrent.CountDownLatch
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.atomicfu.atomic
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal val captureSessionDebugIds = atomic(0)

/**
 * This class encapsulates the state and logic required to manage the lifecycle of a single Camera2
 * [CameraCaptureSession], and subsequently wrapping it into a [GraphRequestProcessor] and passing
 * it to the [GraphListener].
 *
 * After this object is created, it waits for:
 * - A valid CameraDevice via [cameraDevice]
 * - A valid map of Surfaces via [configureSurfaceMap] Once these objects are available, it will
 *   create the [CameraCaptureSession].
 *
 * If at any time this object is put into a COSING or CLOSED state the session will either never be
 * created, or if the session has already been created, it will be de-referenced and ignored. This
 * object goes into a CLOSING or CLOSED state if disconnect or shutdown is called, or if the created
 * [CameraCaptureSession] invokes onClosed or onConfigureFailed.
 *
 * This class is thread safe.
 */
internal class CaptureSessionState(
    private val graphListener: GraphListener,
    private val captureSessionFactory: CaptureSessionFactory,
    private val captureSequenceProcessorFactory: Camera2CaptureSequenceProcessorFactory,
    private val cameraSurfaceManager: CameraSurfaceManager,
    private val timeSource: TimeSource,
    private val cameraGraphFlags: CameraGraph.Flags,
    private val concurrentSessionSequencer: ConcurrentSessionSequencer?,
    private val streamGraph: StreamGraph,
    private val strictMode: StrictMode,
    private val threads: Threads,
    private val scope: CoroutineScope,
) : CameraCaptureSessionWrapper.StateCallback {
    private val debugId = captureSessionDebugIds.incrementAndGet()
    private val lock = Any()
    private val finalized = atomic<Boolean>(false)

    private val activeStreamSurfaceMap = synchronizedMap(HashMap<StreamId, Surface>())
    private val activeOutputSurfaceMap = synchronizedMap(HashMap<OutputId, Surface>())

    private var sessionCreatingTimestamp: TimestampNs? = null
    private val sessionSequencer = concurrentSessionSequencer?.let { SessionSequencer(it) }

    @GuardedBy("lock") private var _cameraDevice: CameraDeviceWrapper? = null
    var cameraDevice: CameraDeviceWrapper?
        get() = synchronized(lock) { _cameraDevice }
        set(value) =
            synchronized(lock) {
                if (state == State.CLOSING || state == State.CLOSED) {
                    return
                }

                _cameraDevice = value
                if (value != null) {
                    scope.launch { tryCreateCaptureSession() }
                }
            }

    @GuardedBy("lock") private var cameraCaptureSession: ConfiguredCameraCaptureSession? = null

    @GuardedBy("lock")
    private var pendingOutputMap: Map<StreamId, OutputConfigurationWrapper>? = null

    @GuardedBy("lock") private var pendingSurfaceMap: Map<StreamId, Surface>? = null

    @GuardedBy("lock") private var state = State.PENDING

    private enum class State {
        PENDING,
        CREATING,
        CREATED,
        STARTED,
        CLOSING,
        CLOSED,
    }

    private val sessionDisconnected = CountDownLatch(1)

    @GuardedBy("lock") private var hasAttemptedCaptureSession = false
    private val captureSessionAttemptCompleted = CountDownLatch(1)

    @GuardedBy("lock") private var _surfaceMap: Map<StreamId, Surface>? = null

    @GuardedBy("lock")
    private val _surfaceTokenMap: MutableMap<Surface, AutoCloseable> = mutableMapOf()

    fun configureSurfaceMap(surfaces: Map<StreamId, Surface>) {
        synchronized(lock) {
            if (state == State.CLOSING || state == State.CLOSED) {
                return@synchronized
            }

            updateTrackedSurfaces(_surfaceMap ?: emptyMap(), surfaces)
            _surfaceMap = surfaces

            val pendingOutputs = pendingOutputMap
            if (pendingOutputs != null && pendingSurfaceMap == null) {

                // Filter the list of current surfaces down ones that are present in the set of
                // deferred outputs.
                val pendingSurfaces = surfaces.filter { pendingOutputs.containsKey(it.key) }

                // We can only invoke finishDeferredOutputs after we have a surface for ALL
                // of the deferred outputs.
                if (pendingSurfaces.size == pendingOutputs.size) {
                    pendingSurfaceMap = pendingSurfaces
                    scope.launch { finalizeOutputsIfAvailable() }
                }
            }
            scope.launch { tryCreateCaptureSession() }
        }
    }

    fun getRealtimeCaptureLatency(): CameraExtensionSession.StillCaptureLatency? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val extensionSession = cameraCaptureSession?.session as? AndroidCameraExtensionSession
            return extensionSession?.getRealTimeCaptureLatency()
        }
        return null
    }

    override fun onActive(session: CameraCaptureSessionWrapper) {
        Log.debug { "$this Active" }
    }

    override fun onClosed(session: CameraCaptureSessionWrapper) {
        Log.debug { "$this Closed" }
        Debug.trace({ "$this#onClosed" }) {
            // Mark the attempt as completed first: if the session closes before it is configured,
            // disconnect() would otherwise wait on a signal that only this call delivers.
            captureSessionAttemptCompleted.countDown()
            shutdown()
            sessionSequencer?.release()
        }
    }

    override fun onConfigureFailed(session: CameraCaptureSessionWrapper) {
        Log.warn { "$this Configuration Failed" }
        Debug.trace({ "$this#onConfigureFailed" }) {
            graphListener.onGraphError(
                GraphState.GraphStateError(CameraError.ERROR_GRAPH_CONFIG, willAttemptRetry = false)
            )
            // Mark the attempt as completed first, so disconnect() does not wait on a signal that
            // only this call delivers, stalling the callback thread for CAPTURE_SESSION_TIMEOUT.
            captureSessionAttemptCompleted.countDown()
            shutdown()
            sessionSequencer?.release()
        }
    }

    override fun onConfigured(session: CameraCaptureSessionWrapper) {
        Log.debug { "$this Configured" }
        Debug.trace({ "$this#configure" }) {
            configure(session)
            captureSessionAttemptCompleted.countDown()
            sessionSequencer?.release()
        }
    }

    override fun onReady(session: CameraCaptureSessionWrapper) {
        Log.debug { "$this Ready" }
    }

    override fun onCaptureQueueEmpty(session: CameraCaptureSessionWrapper) {
        Log.debug { "$this CaptureQueueEmpty" }
    }

    override fun onSessionDisconnected() {
        Log.debug { "$this session disconnecting" }
        Debug.trace({ "$this#onSessionDisconnected" }) {
            disconnect()
            // Important: CaptureSessionState can be disconnected on a separate path, and we may
            // lose the race if another disconnect call was invoked in parallel. When that happens,
            // we get an early return, but the winning disconnect call may still be in the process
            // of disconnecting - notably doing stopRepeating() and abortCaptures(). We wait here
            // such that we don't prematurely create a new capture session, which would close the
            // capture session that is still being disconnected. See b/383434693 for details.
            Debug.trace({ "$this#onSessionDisconnected Await" }) { sessionDisconnected.await() }
        }
    }

    override fun onSessionFinalized() {
        // Only invoke finalizeSession once regardless of the number of times it is invoked.
        if (finalized.compareAndSet(expect = false, update = true)) {
            Log.debug { "$this session finalizing" }
            Debug.trace({ "$this#onSessionFinalized" }) {
                // It is possible that the session configuration fails before us making the
                // framework createCaptureSession() call. In such cases, we need to mark the capture
                // session attempt as completed, too.
                captureSessionAttemptCompleted.countDown()
                shutdown()
                finalizeSession()
            }
        }
    }

    private fun configure(session: CameraCaptureSessionWrapper?) {
        var tryConfigureDeferred = false

        // This block is designed to do two things:
        // 1. Get or create a GraphRequestProcessor instance.
        // 2. Pass the GraphRequestProcessor to the graphProcessor after the session is fully
        //    created and the onConfigured callback has been invoked.
        synchronized(lock) {
            if (cameraCaptureSession == null && session != null) {
                val captureSequenceProcessor =
                    captureSequenceProcessorFactory.create(
                        session,
                        activeStreamSurfaceMap,
                        activeOutputSurfaceMap,
                    )
                cameraCaptureSession =
                    if (captureSequenceProcessor is Camera2CaptureSequenceProcessor) {
                        ConfiguredCameraCaptureSession(
                            session,
                            GraphRequestProcessor.from(captureSequenceProcessor),
                            captureSequenceProcessor,
                        )
                    } else {
                        ConfiguredCameraCaptureSession(
                            session,
                            GraphRequestProcessor.from(captureSequenceProcessor),
                            null,
                        )
                    }
            }
            val captureSession = cameraCaptureSession ?: return

            if (state != State.CREATED && state != State.STARTED) {
                return
            }

            if (state == State.CREATED) {
                Log.info {
                    val duration = Timestamps.now(timeSource) - sessionCreatingTimestamp!!
                    "Configured $this in ${duration.formatMs()}"
                }
                graphListener.onGraphStarted(captureSession.processor)
                state = State.STARTED
            }

            // Finalize deferredConfigs if finalizeOutputConfigurations was previously invoked.
            if (pendingOutputMap != null && pendingSurfaceMap != null) {
                tryConfigureDeferred = true
            }
        }

        if (tryConfigureDeferred) {
            finalizeOutputsIfAvailable()
        }
    }

    /**
     * This is used to disconnect the cached [CameraCaptureSessionWrapper] and put this object into
     * a closing state. This may stop the repeating request, abort captures, as well as release
     * resources and perform any further actions to facilitate/enable the creation of the next
     * capture session.
     */
    fun disconnect() {
        var configuredCaptureSession: ConfiguredCameraCaptureSession? = null
        var shouldAwaitCaptureSessionCallback = false

        synchronized(lock) {
            if (state == State.CLOSING || state == State.CLOSED) {
                return
            }
            state = State.CLOSING

            if (cameraCaptureSession != null) {
                configuredCaptureSession = cameraCaptureSession
                cameraCaptureSession = null
            } else if (
                cameraGraphFlags.closeCaptureSessionOnDisconnect && hasAttemptedCaptureSession
            ) {
                // This is a very rare edge case: Some devices require the capture session to be
                // explicitly closed before shutting down. Otherwise, CameraDevice.close() may block
                // indefinitely. If we've instructed the framework to create a capture session, and
                // we do need to close it, wait for the capture session to be configured so that
                // we can close it.
                shouldAwaitCaptureSessionCallback = true
            }
        }

        // Release the session sequencer, which would unblock the sibling camera graphs under
        // concurrent camera scenarios. Doing it here allows us to release it just once during
        // disconnect and shutdown, though it isn't strictly required.
        sessionSequencer?.release()

        if (shouldAwaitCaptureSessionCallback) {
            Log.debug { "Waiting for CameraCaptureSession configuration" }
            // Important: Wait for session configuration with a timeout. From b/146773463, it was
            // observed that both onConfigured() and onClosed() may not be called at all by the
            // camera framework. If we really cannot get a configured session after a timeout, just
            // proceed with the rest of the shutdown.
            threads.runBlockingCheckedOrNull(CAPTURE_SESSION_TIMEOUT) {
                captureSessionAttemptCompleted.await()
            } ?: Log.error { "Waiting for CameraCaptureSession configuration timed out" }

            synchronized(lock) {
                configuredCaptureSession = cameraCaptureSession
                cameraCaptureSession = null
            }
        }

        Debug.trace({ "$graphListener#onGraphStopping" }) { graphListener.onGraphStopping() }

        val captureSession = configuredCaptureSession
        if (captureSession != null) {
            val graphProcessor = captureSession.processor
            // WARNING:
            // This normally does NOT call close on the captureSession to avoid potentially slow
            // reconfiguration during mode switch and shutdown. This avoids unintentional restarts
            // by clearing the internal captureSession variable, clearing all repeating requests,
            // and by aborting any pending single requests.
            //
            // The reason we do not call close is that the android camera HAL doesn't shut down
            // cleanly unless the device is also closed. See b/135125484 for example.
            //
            // WARNING - DO NOT CALL session.close().
            Log.debug { "$this Shutdown" }
            Debug.trace({ "$this#shutdown" }) {
                // On newer API levels, aborting capture allows us to switch to a new capture
                // session sooner [1]. However, it has been shown during field metrics, that faulty
                // HAL implementations may block abortCaptures() indefinitely [2]. Hence here we
                // wrap the framework calls with a timeout.
                //
                // [1] b/287020251
                // [2] b/379855962
                if (cameraGraphFlags.abortCapturesOnStop) {
                    threads.runBlockingCheckedOrNull(ABORT_CAPTURES_TIMEOUT) {
                        Debug.trace({ "$this stopRepeating" }) { graphProcessor.stopRepeating() }
                        Debug.trace({ "$this abortCaptures" }) { graphProcessor.abortCaptures() }
                    } ?: Log.error { "Failed to abort captures in $ABORT_CAPTURES_TIMEOUT" }
                }

                // Explicitly release ImageWriter resources for the edge case when two capture
                // sessions share the same input surface.
                // b/369203626
                Debug.trace({ "$this#disconnect" }) {
                    captureSession.captureSequenceProcessor?.disconnect()
                }

                // There are rare, extraordinary circumstances where we might need to close the
                // capture session. It is possible the app might explicitly wait for the captures to
                // be completely stopped through signals from CameraSurfaceManager, and in which
                // case closing the capture session would eventually release the Surfaces [1].
                // Additionally, on certain devices, we need to close the capture session, or else
                // the camera device close call might stall indefinitely [2].
                //
                // Additional considerations: It seems that on certain devices,
                // CameraCaptureSession.close() can block for an extended period of time [3]. Hence,
                // here we wrap the close call with a timeout to prevent us from getting blocked.
                //
                // [1] b/277310425
                // [2] b/277675483
                // [3] b/307594946 - [ANR] at Camera2CameraController.disconnectSessionAndCamera
                if (cameraGraphFlags.closeCaptureSessionOnDisconnect) {
                    threads.runBlockingCheckedOrNull(CLOSE_SESSION_TIMEOUT) {
                        Debug.trace({ "$this CameraCaptureSessionWrapper#close" }) {
                            Log.debug { "Closing capture session for $this" }
                            captureSession.session.close()
                        }
                    }
                        ?: Log.error {
                            "Failed to close the capture session in $CLOSE_SESSION_TIMEOUT"
                        }
                }

                Debug.trace({ "$graphListener#onGraphStopped" }) {
                    graphListener.onGraphStopped(graphProcessor)
                }
            }
        } else {
            // We still need to indicate the stop signal because the graph state would transition to
            // GraphStateStarting when the graph is being started.
            Debug.trace({ "$graphListener#onGraphStopped" }) { graphListener.onGraphStopped(null) }
        }

        /** Do not remove - see [onSessionDisconnected] for details. */
        sessionDisconnected.countDown()
    }

    /**
     * This is used to disconnect, shutdown the cached [CameraCaptureSessionWrapper] and put this
     * object into a closed state. This would finalize pending resources if any, such as surface
     * usage tracking.
     */
    fun shutdown() {
        disconnect()

        var shouldFinalizeSession = false
        var finalizeSessionDelay = 0.milliseconds
        synchronized(lock) {
            // If the CameraDevice is never opened, the session will never be created. For cleanup
            // reasons, make sure the session is finalized after shutdown if the cameraDevice was
            // never set.
            if (state != State.CLOSED) {
                if (_cameraDevice == null || !hasAttemptedCaptureSession) {
                    shouldFinalizeSession = true
                } else {
                    when (cameraGraphFlags.finalizeSessionOnCloseBehavior) {
                        FinalizeSessionOnCloseBehavior.IMMEDIATE -> {
                            shouldFinalizeSession = true
                        }
                        FinalizeSessionOnCloseBehavior.TIMEOUT -> {
                            shouldFinalizeSession = true
                            finalizeSessionDelay = 2.seconds
                        }
                    }
                }
            }
            _cameraDevice = null
            state = State.CLOSED
        }

        if (shouldFinalizeSession) {
            finalizeSession(finalizeSessionDelay)
        }
    }

    internal fun finalizeSession(delay: Duration = 0.milliseconds) {
        if (delay != 0.milliseconds) {
            scope.launch {
                Log.debug { "Finalizing $this in $delay" }
                delay(delay)
                finalizeSession()
            }
        } else {
            Log.debug { "Finalizing $this" }
            val tokenList =
                synchronized(lock) {
                    val tokens = _surfaceTokenMap.values.toList()
                    _surfaceTokenMap.clear()
                    tokens
                }
            tokenList.forEach { it.close() }
        }
    }

    private fun finalizeOutputsIfAvailable() {
        val captureSession: ConfiguredCameraCaptureSession?
        val pendingOutputs: Map<StreamId, OutputConfigurationWrapper>?
        val pendingSurfaces: Map<StreamId, Surface>?
        synchronized(lock) {
            captureSession = cameraCaptureSession
            pendingOutputs = pendingOutputMap
            pendingSurfaces = pendingSurfaceMap

            // Cannot finalize the output configuration just yet. Return.
            if (captureSession == null || pendingOutputs == null || pendingSurfaces == null) {
                return
            }

            // The capture session is configured and pending outputs and surfaces are available.
            // Clear out the pending variables so that they are not used again
            // (finalizeOutputsIfAvailable may be invoked in parallel).
            pendingOutputMap = null
            pendingSurfaceMap = null
        }

        // If any of these were null, we would've returned early. These checks are made to make
        // the Kotlin compiler happy.
        checkNotNull(captureSession)
        checkNotNull(pendingOutputs)
        checkNotNull(pendingSurfaces)

        Debug.trace({ "$this#finalizeOutputConfigurations" }) {
            val finalizedStartTime = Timestamps.now(timeSource)
            for ((streamId, outputConfig) in pendingOutputs) {
                // TODO: Consider adding support for experimental libraries on older devices.

                val surface = checkNotNull(pendingSurfaces[streamId])
                outputConfig.addSurface(surface)
            }

            // It's possible that more than one stream maps to the same output configuration since
            // output configurations support multiple surfaces. If this happens, we may have more
            // deferred outputs than outputConfiguration objects.
            val distinctOutputs = pendingOutputs.mapTo(mutableSetOf()) { it.value }.toList()
            captureSession.session.finalizeOutputConfigurations(distinctOutputs)

            var tryResubmit = false
            synchronized(lock) {
                if (state == State.CREATED || state == State.STARTED) {
                    activeStreamSurfaceMap.putAll(pendingSurfaces)
                    for ((streamId, surface) in pendingSurfaces) {
                        val cameraStream = checkNotNull(streamGraph[streamId])
                        check(cameraStream.outputs.size == 1) {
                            "Cannot finalize a multi-output stream!"
                        }
                        activeOutputSurfaceMap[cameraStream.outputs.single().id] = surface
                    }
                    Log.info {
                        val finalizationTime = Timestamps.now(timeSource) - finalizedStartTime
                        "Finalized ${pendingOutputs.map { it.key }} for $this in " +
                            finalizationTime.formatMs()
                    }
                    tryResubmit = true
                }
            }

            if (tryResubmit) {
                graphListener.onGraphModified(captureSession.processor)
            }
        }
    }

    private suspend fun tryCreateCaptureSession() {
        val surfaces: Map<StreamId, Surface>?
        val device: CameraDeviceWrapper?
        synchronized(lock) {
            if (state != State.PENDING) {
                return
            }

            surfaces = _surfaceMap
            device = _cameraDevice
            if (surfaces == null || device == null) {
                return
            }

            state = State.CREATING
            hasAttemptedCaptureSession = true
            sessionCreatingTimestamp = Timestamps.now(timeSource)
        }

        // Acquire session lock if session sequencer is present. This is needed to work around
        // b/422329694 where under concurrent camera configurations, one is less likely to run into
        // camera platform issues if one creates capture sessions serially (one after another).
        sessionSequencer?.let {
            Log.debug { "Awaiting session lock" }
            it.awaitSessionLock()
        }

        // Create the capture session and return a Map of StreamId -> OutputConfiguration for any
        // outputs that were not initially available. These will be configured later.
        Log.info {
            "Creating CameraCaptureSession from ${device?.cameraId} using $this with: \n" +
                Debug.formatSurfaceMap(surfaces!!)
        }
        val result =
            Debug.trace({ "CameraDevice-${device?.cameraId?.value}#createCaptureSession" }) {
                captureSessionFactory.create(device!!, surfaces!!, this)
            }
        if (result !is CaptureSessionFactory.Result.Success) {
            Log.error { "Failed to create capture session for $this!" }
            return
        }

        synchronized(lock) {
            if (state == State.CLOSING || state == State.CLOSED) {
                Log.info { "Warning: $this was $state while configuration was in progress." }
                return
            }
            check(state == State.CREATING) { "Unexpected state: $state" }
            state = State.CREATED

            activeStreamSurfaceMap.putAll(surfaces!!)
            activeOutputSurfaceMap.putAll(result.outputSurfaceMap)

            val deferred = result.deferred
            if (deferred.isNotEmpty()) {
                Log.info {
                    "Created $this with ${surfaces.keys.toList()}. " +
                        "Waiting to finalize ${deferred.keys.toList()}"
                }
                pendingOutputMap = deferred

                val availableDeferredSurfaces = _surfaceMap?.filter { deferred.containsKey(it.key) }

                if (
                    availableDeferredSurfaces != null &&
                        availableDeferredSurfaces.size == deferred.size
                ) {
                    pendingSurfaceMap = availableDeferredSurfaces
                }
            }
        }

        // There are rare cases where the onConfigured call may be invoked synchronously. If this
        // happens, we need to invoke configure here to make sure the session ends up in a valid
        // state.
        configure(session = null)
    }

    @GuardedBy("lock")
    private fun updateTrackedSurfaces(
        oldSurfaceMap: Map<StreamId, Surface>,
        newSurfaceMap: Map<StreamId, Surface>,
    ) {
        val oldSurfaces = oldSurfaceMap.values.toSet()
        val newSurfaces = newSurfaceMap.values.toSet()

        // Close the Surfaces that were removed (unset).
        val removedSurfaces = oldSurfaces - newSurfaces
        for (surface in removedSurfaces) {
            val surfaceToken = _surfaceTokenMap.remove(surface)?.also { it.close() }
            checkNotNull(surfaceToken) { "Surface $surface doesn't have a matching surface token!" }
        }

        // Register new Surfaces.
        val addedSurfaces = newSurfaces - oldSurfaces
        for (surface in addedSurfaces) {
            val surfaceToken = cameraSurfaceManager.registerSurface(surface)
            _surfaceTokenMap[surface] = surfaceToken
        }
    }

    override fun toString(): String = "CaptureSessionState-$debugId"

    private data class ConfiguredCameraCaptureSession(
        val session: CameraCaptureSessionWrapper,
        val processor: GraphRequestProcessor,
        val captureSequenceProcessor: Camera2CaptureSequenceProcessor?,
    )

    private companion object {
        val CAPTURE_SESSION_TIMEOUT = 3.seconds
        val ABORT_CAPTURES_TIMEOUT = 2.seconds
        val CLOSE_SESSION_TIMEOUT = 3.seconds
    }
}
