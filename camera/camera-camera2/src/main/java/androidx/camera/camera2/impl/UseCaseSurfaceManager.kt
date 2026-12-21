/*
 * Copyright 2022 The Android Open Source Project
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

package androidx.camera.camera2.impl

import android.view.Surface
import androidx.annotation.GuardedBy
import androidx.camera.camera2.adapter.SessionConfigAdapter
import androidx.camera.camera2.compat.workaround.InactiveSurfaceCloser
import androidx.camera.camera2.config.UseCaseCameraScope
import androidx.camera.camera2.pipe.CameraGraph
import androidx.camera.camera2.pipe.CameraPipe
import androidx.camera.camera2.pipe.CameraSurfaceManager
import androidx.camera.camera2.pipe.StreamId
import androidx.camera.core.impl.DeferrableSurface
import androidx.camera.core.impl.DeferrableSurface.SurfaceClosedException
import androidx.camera.core.impl.DeferrableSurface.SurfaceUnavailableException
import androidx.camera.core.impl.DeferrableSurfaces
import androidx.camera.core.impl.utils.futures.Futures
import androidx.concurrent.futures.await
import com.google.common.util.concurrent.ListenableFuture
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeoutException
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

private const val TIMEOUT_GET_SURFACE_IN_MS = 5_000L

/** Configure the [DeferrableSurface]s to the [CameraGraph] and monitor the usage. */
@UseCaseCameraScope
public open class UseCaseSurfaceManager
@Inject
constructor(
    private val threads: UseCaseThreads,
    private val cameraPipe: CameraPipe,
    private val inactiveSurfaceCloser: InactiveSurfaceCloser,
    private val sessionConfigAdapter: SessionConfigAdapter,
) : CameraSurfaceManager.SurfaceListener {

    private val lock = Any()

    @GuardedBy("lock") private var setupDeferred: Deferred<Boolean>? = null

    @GuardedBy("lock") private var lateSetupDeferred: Deferred<Boolean>? = null

    @GuardedBy("lock") private val activeSurfaceMap = mutableMapOf<Surface, DeferrableSurface>()

    @GuardedBy("lock") private var configuredSurfaceMap: Map<Surface, DeferrableSurface>? = null

    @GuardedBy("lock") private var stopDeferred: CompletableDeferred<Unit>? = null

    @GuardedBy("lock") private var isConfiguringSurfaces = false

    /**
     * Async set up the Surfaces to the [CameraGraph].
     *
     * @param onTimeout invoked when the Surfaces are not provided within [timeoutMillis], in which
     *   case the returned [Deferred] completes with `false` while continuing to wait for those
     *   Surfaces until they complete, fail, or [stopAsync] is called. It is not invoked when the
     *   setup is stopped or fails for any other reason.
     * @param onTimeoutRecovered invoked if the Surfaces arrive and are configured on [graph] after
     *   [onTimeout] was already called, before [stopAsync] stops setup.
     */
    public fun setupAsync(
        graph: CameraGraph,
        sessionConfigAdapter: SessionConfigAdapter,
        surfaceToStreamMap: Map<DeferrableSurface, StreamId>,
        timeoutMillis: Long = TIMEOUT_GET_SURFACE_IN_MS,
        onTimeout: (TimeoutException) -> Unit = {},
        onTimeoutRecovered: () -> Unit = {},
    ): Deferred<Boolean> =
        synchronized(lock) {
            check(setupDeferred == null) { "Surfaces should only be set up once!" }
            check(stopDeferred == null) { "Surfaces being setup after stopped!" }
            check(configuredSurfaceMap == null)

            val deferrableSurfaces = sessionConfigAdapter.deferrableSurfaces
            try {
                DeferrableSurfaces.incrementAll(deferrableSurfaces)
            } catch (e: SurfaceClosedException) {
                Camera2Logger.warn { "Failed to increment DeferrableSurfaces: Surfaces closed" }
                // Report Surface invalid by launching a coroutine to avoid cyclic Dagger injection.
                threads.scope.launch {
                    sessionConfigAdapter.reportSurfaceInvalid(e.deferrableSurface)
                }
                return@synchronized CompletableDeferred(false)
            }

            val deferred =
                threads.scope
                    .async {
                        check(sessionConfigAdapter.isSessionConfigValid())
                        val surfaceFutures = deferrableSurfaces.map { it.surface }
                        val surfaces =
                            try {
                                getSurfaces(surfaceFutures, timeoutMillis)
                            } catch (e: SurfaceClosedException) {
                                Camera2Logger.warn(e) { "Failed to get Surfaces: Surfaces closed" }
                                sessionConfigAdapter.reportSurfaceInvalid(e.deferrableSurface)
                                return@async false
                            }
                        if (surfaces == null) {
                            // Only report the timeout if the setup was not stopped in the meantime.
                            if (canContinueSetup()) {
                                Camera2Logger.warn {
                                    "Failed to get Surfaces within $timeoutMillis ms; continuing " +
                                        "to wait"
                                }
                                onTimeout(
                                    TimeoutException(
                                        "Surfaces are not ready within $timeoutMillis ms"
                                    )
                                )
                                startLateSurfaceSetup(
                                    graph = graph,
                                    deferrableSurfaces = deferrableSurfaces,
                                    surfaceFutures = surfaceFutures,
                                    sessionConfigAdapter = sessionConfigAdapter,
                                    surfaceToStreamMap = surfaceToStreamMap,
                                    onTimeoutRecovered = onTimeoutRecovered,
                                )
                            }
                            return@async false
                        }
                        val validSurfaces =
                            validateSurfaces(
                                deferrableSurfaces = deferrableSurfaces,
                                surfaceFutures = surfaceFutures,
                                surfaces = surfaces,
                                sessionConfigAdapter = sessionConfigAdapter,
                            ) ?: return@async false

                        configureSurfaces(
                            graph = graph,
                            deferrableToSurface = deferrableSurfaces.zip(validSurfaces).toMap(),
                            surfaceToStreamMap = surfaceToStreamMap,
                        )
                    }
                    .apply {
                        // When setup is done or cancelled, decrement the DeferrableSurfaces.
                        invokeOnCompletion { DeferrableSurfaces.decrementAll(deferrableSurfaces) }
                    }
            setupDeferred = deferred
            return@synchronized deferred
        }

    /** Cancel the Surface set up and stop the monitoring of Surface usage. */
    public fun stopAsync(): Deferred<Unit> =
        synchronized(lock) {
            val currentStopDeferred = stopDeferred
            if (currentStopDeferred != null) {
                Camera2Logger.warn { "UseCaseSurfaceManager is already stopping!" }
                return@synchronized currentStopDeferred
            }
            setupDeferred?.cancel()
            setupDeferred = null
            lateSetupDeferred?.cancel()
            lateSetupDeferred = null
            inactiveSurfaceCloser.closeAll()
            configuredSurfaceMap = null

            val deferred = CompletableDeferred<Unit>()
            this.stopDeferred = deferred
            // This may complete stopDeferred immediately
            tryClearSurfaceListener()

            return@synchronized deferred
        }

    /**
     * Waits for any ongoing [setupAsync] to be completed and returns a boolean value to indicate if
     * a successful setup exists.
     *
     * Returns `false` if [setupAsync] timed out and the Surfaces are still pending, and returns
     * `true` once late Surfaces are successfully configured. If [stopAsync] is called after a
     * successful setup, this function returns `false` since the setup was terminated.
     */
    public open suspend fun awaitSetupCompletion(): Boolean {
        val setupDeferred =
            synchronized(lock) {
                val setupDeferredSnapshot = setupDeferred

                if (setupDeferredSnapshot == null || stopDeferred != null) {
                    return false
                }

                setupDeferredSnapshot
            }

        try {
            return setupDeferred.await()
        } catch (e: CancellationException) {
            Camera2Logger.warn { "Surface setup was cancelled" }
            return false
        }
    }

    override fun onSurfaceActive(surface: Surface) {
        synchronized(lock) {
            configuredSurfaceMap?.get(surface)?.let {
                if (!activeSurfaceMap.containsKey(surface)) {
                    Camera2Logger.debug { "SurfaceActive $it in ${this@UseCaseSurfaceManager}" }
                    activeSurfaceMap[surface] = it
                    try {
                        it.incrementUseCount()
                    } catch (e: SurfaceClosedException) {
                        Camera2Logger.warn(e) {
                            "Error when $surface going to increase the use count."
                        }
                        sessionConfigAdapter.reportSurfaceInvalid(e.deferrableSurface)
                    }
                }
            }
        }
    }

    override fun onSurfaceInactive(surface: Surface) {
        synchronized(lock) {
            activeSurfaceMap.remove(surface)?.let {
                Camera2Logger.debug { "SurfaceInactive $it in ${this@UseCaseSurfaceManager}" }
                inactiveSurfaceCloser.onSurfaceInactive(it)
                try {
                    it.decrementUseCount()
                } catch (e: IllegalStateException) {
                    Camera2Logger.warn(e) { "Error when $surface going to decrease the use count." }
                }
                tryClearSurfaceListener()
            }
        }
    }

    private fun CoroutineScope.startLateSurfaceSetup(
        graph: CameraGraph,
        deferrableSurfaces: List<DeferrableSurface>,
        surfaceFutures: List<ListenableFuture<Surface>>,
        sessionConfigAdapter: SessionConfigAdapter,
        surfaceToStreamMap: Map<DeferrableSurface, StreamId>,
        onTimeoutRecovered: () -> Unit,
    ) {
        val deferred =
            synchronized(lock) {
                if (!isActive || stopDeferred != null || lateSetupDeferred != null) {
                    return
                }
                lateinit var lateDeferred: Deferred<Boolean>
                // Start lazily so configuration never runs while holding lock (e.g. on a direct
                // executor when the Surfaces complete just after the timeout), while still allowing
                // stopAsync() to cancel it before start() executes.
                lateDeferred =
                    threads.scope.async(start = CoroutineStart.LAZY) {
                        val surfaces = awaitSurfaceList(surfaceFutures)
                        if (!canContinueSetup()) {
                            return@async false
                        }
                        val validSurfaces =
                            validateSurfaces(
                                deferrableSurfaces = deferrableSurfaces,
                                surfaceFutures = surfaceFutures,
                                surfaces = surfaces,
                                sessionConfigAdapter = sessionConfigAdapter,
                            ) ?: return@async false
                        try {
                            DeferrableSurfaces.incrementAll(deferrableSurfaces)
                        } catch (e: SurfaceClosedException) {
                            if (canContinueSetup()) {
                                Camera2Logger.warn(e) {
                                    "Failed to increment late DeferrableSurfaces: Surfaces closed"
                                }
                                sessionConfigAdapter.reportSurfaceInvalid(e.deferrableSurface)
                            }
                            return@async false
                        }
                        try {
                            val closedSurface = deferrableSurfaces.firstOrNull { it.isClosed }
                            if (closedSurface != null) {
                                if (canContinueSetup()) {
                                    Camera2Logger.warn {
                                        "Failed to configure late Surfaces: $closedSurface closed"
                                    }
                                    sessionConfigAdapter.reportSurfaceInvalid(closedSurface)
                                }
                                return@async false
                            }
                            val configured =
                                configureSurfaces(
                                    graph = graph,
                                    deferrableToSurface =
                                        deferrableSurfaces.zip(validSurfaces).toMap(),
                                    surfaceToStreamMap = surfaceToStreamMap,
                                    lateSetup = lateDeferred,
                                )
                            if (configured && canContinueSetup()) {
                                onTimeoutRecovered()
                            }
                            configured
                        } finally {
                            DeferrableSurfaces.decrementAll(deferrableSurfaces)
                        }
                    }
                lateDeferred.invokeOnCompletion {
                    synchronized(lock) {
                        if (lateSetupDeferred === lateDeferred) {
                            lateSetupDeferred = null
                        }
                        if (setupDeferred === lateDeferred) {
                            setupDeferred = CompletableDeferred(false)
                        }
                    }
                }
                lateSetupDeferred = lateDeferred
                lateDeferred
            }
        deferred.start()
    }

    private fun CoroutineScope.validateSurfaces(
        deferrableSurfaces: List<DeferrableSurface>,
        surfaceFutures: List<ListenableFuture<Surface>>,
        surfaces: List<Surface?>,
        sessionConfigAdapter: SessionConfigAdapter,
    ): List<Surface>? {
        if (!isActive || surfaces.isEmpty()) {
            Camera2Logger.info { "Failed to get Surfaces: isActive=$isActive, surfaces=$surfaces" }
            return null
        }
        if (!surfaces.areValid()) {
            // Skip Surfaces whose provider declined to provide one (e.g. via
            // SurfaceRequest#willNotProvideSurface()): resetting them would issue a new request
            // that is declined again, looping indefinitely. Only handle the first other failed
            // Surface since subsequent calls to CameraInternal#onUseCaseReset() will handle the
            // other failed Surfaces if there are any.
            val failedIndex =
                deferrableSurfaces.indices.firstOrNull {
                    surfaces[it] == null && !surfaceFutures[it].isSurfaceUnavailable()
                }
            if (failedIndex == null) {
                Camera2Logger.warn { "Surface setup failed: Surfaces will not be provided" }
            } else {
                Camera2Logger.warn { "Surface setup failed: Some Surfaces are invalid" }
                sessionConfigAdapter.reportSurfaceInvalid(deferrableSurfaces[failedIndex])
            }
            return null
        }
        return surfaces.requireNoNulls()
    }

    private fun CoroutineScope.configureSurfaces(
        graph: CameraGraph,
        deferrableToSurface: Map<DeferrableSurface, Surface>,
        surfaceToStreamMap: Map<DeferrableSurface, StreamId>,
        lateSetup: Deferred<Boolean>? = null,
    ): Boolean {
        val surfaceToDeferrable =
            deferrableToSurface.entries.associate { (deferrable, surface) -> surface to deferrable }
        if (!tryStartConfiguration(surfaceToDeferrable, lateSetup)) {
            return false
        }

        val configuredStreams = mutableListOf<StreamId>()
        var setupCompleted = false
        try {
            for ((deferrableSurface, stream) in surfaceToStreamMap) {
                if (!canContinueSetup()) return false
                val surface = checkNotNull(deferrableToSurface[deferrableSurface])
                Camera2Logger.debug { "Configured $surface for $stream" }
                graph.setSurface(stream = stream, surface = surface)
                configuredStreams.add(stream)
                inactiveSurfaceCloser.configure(stream, deferrableSurface, graph)
            }
            setupCompleted = tryCommitConfiguration(isLateSetup = lateSetup != null)
            return setupCompleted
        } finally {
            if (!setupCompleted) {
                rollbackConfiguration(graph, configuredStreams)
            }
        }
    }

    private fun CoroutineScope.canContinueSetup(): Boolean =
        synchronized(lock) { isActive && stopDeferred == null }

    private fun CoroutineScope.tryStartConfiguration(
        surfaceToDeferrable: Map<Surface, DeferrableSurface>,
        lateSetup: Deferred<Boolean>? = null,
    ): Boolean =
        synchronized(lock) {
            if (!isActive || stopDeferred != null) {
                Camera2Logger.info {
                    "Failed to configure Surfaces: isActive=$isActive, stopDeferred=$stopDeferred"
                }
                return false
            }
            if (lateSetup != null) {
                // Expose the in-flight late setup so awaitSetupCompletion() waits for
                // configuration to finish rather than returning stale `false` if the session starts
                // before tryCommitConfiguration() completes.
                setupDeferred = lateSetup
            }
            configuredSurfaceMap = surfaceToDeferrable
            isConfiguringSurfaces = true
            setSurfaceListener()
            true
        }

    private fun CoroutineScope.tryCommitConfiguration(isLateSetup: Boolean = false): Boolean =
        synchronized(lock) {
            if (isActive && stopDeferred == null) {
                isConfiguringSurfaces = false
                if (isLateSetup) {
                    // Replace the in-flight Deferred so its coroutine closure cannot retain
                    // CameraGraph or SessionConfigAdapter until stopAsync().
                    setupDeferred = CompletableDeferred(true)
                }
                Camera2Logger.info { "Surface setup complete" }
                true
            } else {
                false
            }
        }

    private fun rollbackConfiguration(
        graph: CameraGraph,
        configuredStreams: List<StreamId>,
    ) {
        // Clear configuredSurfaceMap first so concurrent onSurfaceActive callbacks are ignored
        // while we detach streams outside the lock. Keep isConfiguringSurfaces = true until
        // detaching finishes so stopDeferred is not completed prematurely.
        synchronized(lock) { configuredSurfaceMap = null }
        for (stream in configuredStreams) {
            graph.setSurface(stream = stream, surface = null)
        }
        synchronized(lock) {
            isConfiguringSurfaces = false
            configuredSurfaceMap = null
            inactiveSurfaceCloser.closeAll()
            tryClearSurfaceListener()
        }
    }

    @GuardedBy("lock")
    private fun setSurfaceListener() {
        cameraPipe.cameraSurfaceManager().addListener(this)
    }

    @GuardedBy("lock")
    private fun tryClearSurfaceListener() {
        synchronized(lock) {
            if (
                activeSurfaceMap.isEmpty() && configuredSurfaceMap == null && !isConfiguringSurfaces
            ) {
                Camera2Logger.debug { "${this@UseCaseSurfaceManager} remove surface listener" }
                cameraPipe.cameraSurfaceManager().removeListener(this)
                stopDeferred?.complete(Unit)
            }
        }
    }

    /** Returns the Surfaces, or `null` if they are not all completed within [timeoutMillis]. */
    private suspend fun getSurfaces(
        surfaceFutures: List<ListenableFuture<Surface>>,
        timeoutMillis: Long,
    ): List<Surface?>? =
        withTimeoutOrNull(timeMillis = timeoutMillis) { awaitSurfaceList(surfaceFutures) }

    private suspend fun awaitSurfaceList(
        surfaceFutures: List<ListenableFuture<Surface>>
    ): List<Surface?> =
        Futures.successfulAsList(surfaceFutures.map { Futures.nonCancellationPropagating(it) })
            .await()

    private fun ListenableFuture<Surface>.isSurfaceUnavailable(): Boolean =
        isDone &&
            !isCancelled &&
            try {
                Futures.getDone(this)
                false
            } catch (e: ExecutionException) {
                e.cause is SurfaceUnavailableException
            }

    private fun List<Surface?>.areValid(): Boolean {
        // If a Surface in configuredSurfaces is null it means the
        // Surface was not retrieved from the ListenableFuture.
        return isNotEmpty() && !contains(null)
    }
}
