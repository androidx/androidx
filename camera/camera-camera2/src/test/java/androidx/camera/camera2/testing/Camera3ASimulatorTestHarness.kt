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

package androidx.camera.camera2.testing

import android.graphics.Rect
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraMetadata.CONTROL_AE_MODE_OFF
import android.hardware.camera2.CameraMetadata.CONTROL_AE_MODE_ON
import android.hardware.camera2.CameraMetadata.CONTROL_AE_MODE_ON_ALWAYS_FLASH
import android.hardware.camera2.CameraMetadata.CONTROL_AE_MODE_ON_AUTO_FLASH
import android.hardware.camera2.CameraMetadata.CONTROL_AE_MODE_ON_EXTERNAL_FLASH
import android.hardware.camera2.CameraMetadata.CONTROL_AE_MODE_ON_LOW_LIGHT_BOOST_BRIGHTNESS_PRIORITY
import android.hardware.camera2.params.MeteringRectangle
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Size
import android.view.Surface
import androidx.camera.camera2.adapter.CameraSessionLifecycleAdapter
import androidx.camera.camera2.adapter.CameraStateAdapter
import androidx.camera.camera2.adapter.CaptureConfigAdapter
import androidx.camera.camera2.adapter.GraphStateToCameraStateAdapter
import androidx.camera.camera2.adapter.ZslControlNoOpImpl
import androidx.camera.camera2.compat.workaround.AutoFlashAEModeDisabler
import androidx.camera.camera2.compat.workaround.NoOpAutoFlashAEModeDisabler
import androidx.camera.camera2.compat.workaround.NoOpTemplateParamsOverride
import androidx.camera.camera2.compat.workaround.NotUseFlashModeTorchFor3aUpdate
import androidx.camera.camera2.compat.workaround.NotUseTorchAsFlash
import androidx.camera.camera2.compat.workaround.TemplateParamsOverride
import androidx.camera.camera2.compat.workaround.UseFlashModeTorchFor3aUpdate
import androidx.camera.camera2.config.UseCaseCameraContext
import androidx.camera.camera2.impl.CapturePipelineImpl
import androidx.camera.camera2.impl.ComboRequestListener
import androidx.camera.camera2.impl.FlashControl
import androidx.camera.camera2.impl.LowLightBoostControl
import androidx.camera.camera2.impl.State3AControl
import androidx.camera.camera2.impl.TorchControl
import androidx.camera.camera2.impl.UseCaseCameraControl
import androidx.camera.camera2.impl.UseCaseCameraRequestControlImpl
import androidx.camera.camera2.impl.UseCaseCameraState
import androidx.camera.camera2.impl.UseCaseThreads
import androidx.camera.camera2.impl.VideoUsageControl
import androidx.camera.camera2.pipe.AeMode
import androidx.camera.camera2.pipe.AfMode
import androidx.camera.camera2.pipe.AwbMode
import androidx.camera.camera2.pipe.CameraGraph
import androidx.camera.camera2.pipe.CameraMetadata
import androidx.camera.camera2.pipe.CameraStream
import androidx.camera.camera2.pipe.ControlMode
import androidx.camera.camera2.pipe.Converge3ABehavior
import androidx.camera.camera2.pipe.FlashMode
import androidx.camera.camera2.pipe.FrameMetadata
import androidx.camera.camera2.pipe.Lock3ABehavior
import androidx.camera.camera2.pipe.Request
import androidx.camera.camera2.pipe.RequestMetadata
import androidx.camera.camera2.pipe.Result3A
import androidx.camera.camera2.pipe.StreamFormat
import androidx.camera.camera2.pipe.testing.CameraGraphSimulator
import androidx.camera.camera2.pipe.testing.FakeCameraMetadata
import androidx.camera.camera2.pipe.testing.HighEndDeviceTemplate
import androidx.camera.core.impl.CaptureConfig
import androidx.camera.core.impl.DeferrableSurface
import androidx.camera.core.impl.ImmediateSurface
import androidx.camera.core.impl.SessionConfig
import androidx.camera.testing.impl.fakes.FakeUseCase
import androidx.test.core.app.ApplicationProvider
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import org.robolectric.Shadows

/**
 * Reusable host-side test harness wiring real CameraX 3A controls (`State3AControl`,
 * `TorchControl`, `FlashControl`, `LowLightBoostControl`, `UseCaseCameraState`,
 * `UseCaseCameraRequestControlImpl`, `CapturePipelineImpl`) onto a real CameraPipe
 * [CameraGraphSimulator] (`GraphLoop`, `Controller3A`, `GraphState3A`, `Simulated3AStateMachine`,
 * and `FakeCaptureSequence` `REQUEST_3A_KEYS` filtering).
 *
 * Uses two independent [TestScope] schedulers so tests can run deterministically under:
 * - [DrainMode.STEP_AFTER_CALL]: drains `GraphLoop` immediately after each `CameraGraph.Session`
 *   call, exposing non-atomic multi-command ordering issues.
 * - [DrainMode.BATCH_AT_END]: batches queued commands before draining `GraphLoop`, exposing
 *   `GraphLoop` priority-reordering races (`Parameters` / `Trigger` overtaking `Repeat`).
 *
 * Callers may attach additional [UseCaseCameraControl]s (such as `FocusMeteringControl` or
 * `Camera2CameraControl`) via [attachControl] and must call [close] in `@After`.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal class Camera3ASimulatorTestHarness(
    val drainMode: DrainMode = DrainMode.STEP_AFTER_CALL,
    val metadata: CameraMetadata = createCameraMetadata(),
    private val additionalStreamConfigs: List<CameraStream.Config> = emptyList(),
    autoFlashAEModeDisabler: AutoFlashAEModeDisabler = NoOpAutoFlashAEModeDisabler,
    private val templateParamsOverride: TemplateParamsOverride = NoOpTemplateParamsOverride,
    useFlashModeTorchFor3aUpdate: UseFlashModeTorchFor3aUpdate = NotUseFlashModeTorchFor3aUpdate,
) : AutoCloseable {

    enum class DrainMode {
        STEP_AFTER_CALL,
        BATCH_AT_END,
    }

    enum class ControlAttachOrder {
        STATE3A_FIRST,
        FLASH_FIRST,
        TORCH_FIRST,
    }

    val controlScope = TestScope()
    private val controlDispatcher = StandardTestDispatcher(controlScope.testScheduler)
    private val graphScope = TestScope()
    val threads =
        UseCaseThreads(
            controlScope,
            controlDispatcher.asExecutor(),
            controlDispatcher,
            schedulerHandler = Handler(Looper.getMainLooper()),
        )

    val submittedRequests = CopyOnWriteArrayList<RequestMetadata>()
    val comboRequestListener = ComboRequestListener()
    val videoUsageControl = VideoUsageControl()
    val cameraProperties = FakeCameraProperties(metadata)

    val state3AControl = State3AControl(cameraProperties, autoFlashAEModeDisabler, threads)
    val torchControl = TorchControl(cameraProperties, state3AControl, threads)
    val flashControl =
        FlashControl(
            cameraProperties,
            state3AControl,
            threads,
            torchControl,
            useFlashModeTorchFor3aUpdate,
        )
    val lowLightBoostControl =
        LowLightBoostControl(metadata, state3AControl, threads, comboRequestListener)

    private val attachedExtraControls = mutableListOf<UseCaseCameraControl>()
    private val openSimulators = mutableListOf<CameraGraphSimulator>()
    private val openSurfaces = mutableListOf<ImmediateSurface>()
    private val openRawSurfaces = mutableListOf<Surface>()
    private val openTextures = mutableListOf<SurfaceTexture>()

    /** Whether [requestControl] is open; it stays initialized but closed while detached. */
    private var hasActiveSession = false

    lateinit var simulator: CameraGraphSimulator
        private set

    lateinit var surface: ImmediateSurface
        private set

    var additionalSurfaces: Map<CameraStream.Config, ImmediateSurface> = emptyMap()
        private set

    lateinit var useCaseCameraContext: UseCaseCameraContext
        private set

    lateinit var capturePipeline: CapturePipelineImpl
        private set

    lateinit var requestControl: UseCaseCameraRequestControlImpl
        private set

    init {
        try {
            attachNewSession()
        } catch (t: Throwable) {
            runCatching { close() }
            throw t
        }
    }

    /**
     * Registers an extra `@CameraScope` control and attaches it to the active session, or defers
     * attaching until the next [attachNewSession] when no session is active.
     */
    fun attachControl(control: UseCaseCameraControl) {
        if (control !in attachedExtraControls) {
            attachedExtraControls.add(control)
        }
        if (hasActiveSession) {
            control.requestControl = requestControl
        }
    }

    /**
     * Simulates creating a new `@UseCaseCameraScope` session (initial bind or partial re-bind).
     * When an existing session is active, synchronously closes the previous [UseCaseCameraContext],
     * [UseCaseCameraRequestControlImpl], and `CameraGraph` so in-flight 3A requests on the closed
     * graph resolve with `SUBMIT_CANCELLED`.
     */
    fun attachNewSession(
        controlAttachOrder: ControlAttachOrder = ControlAttachOrder.STATE3A_FIRST
    ) {
        closeActiveSession()

        val repeatingStreamConfig =
            CameraStream.Config.create(size = Size(640, 480), format = StreamFormat.PRIVATE)
        val allStreamConfigs = listOf(repeatingStreamConfig) + additionalStreamConfigs

        val recordingListener =
            object : Request.Listener {
                override fun onRequestSequenceCreated(requestMetadata: RequestMetadata) {
                    submittedRequests.add(requestMetadata)
                }
            }
        val graphConfig =
            CameraGraph.Config(
                camera = metadata.camera,
                streams = allStreamConfigs,
                defaultListeners = listOf(recordingListener, comboRequestListener),
            )
        val newSimulator =
            CameraGraphSimulator.create(
                testScope = graphScope,
                testContext = ApplicationProvider.getApplicationContext(),
                cameraMetadata = metadata,
                graphConfig = graphConfig,
            )
        openSimulators.add(newSimulator)
        newSimulator.start()
        newSimulator.initializeSurfaces()
        newSimulator.simulateCameraStarted()
        graphScope.testScheduler.runCurrent()

        val streamToSurfaceMap = linkedMapOf<CameraStream.Config, DeferrableSurface>()
        val extraSurfaceMap = linkedMapOf<CameraStream.Config, ImmediateSurface>()
        val repeatingSurface = createSurface(Size(640, 480))
        streamToSurfaceMap[repeatingStreamConfig] = repeatingSurface
        for (extraConfig in additionalStreamConfigs) {
            val size = extraConfig.outputs.firstOrNull()?.size ?: Size(640, 480)
            val extraSurface = createSurface(size)
            streamToSurfaceMap[extraConfig] = extraSurface
            extraSurfaceMap[extraConfig] = extraSurface
        }

        val wrappedGraph: CameraGraph =
            if (drainMode == DrainMode.STEP_AFTER_CALL) {
                StepDrainingCameraGraph(newSimulator) { graphScope.testScheduler.runCurrent() }
            } else {
                newSimulator
            }

        val cameraStateAdapter = CameraStateAdapter(CameraSessionLifecycleAdapter())
        val context =
            UseCaseCameraContext(
                cameraGraphProvider = { wrappedGraph },
                cameraStateAdapter = cameraStateAdapter,
                graphStateToCameraStateAdapter = GraphStateToCameraStateAdapter(cameraStateAdapter),
                streamConfigMapProvider = { streamToSurfaceMap.toMap() },
            )
        val state = UseCaseCameraState(context, templateParamsOverride)
        val configAdapter =
            CaptureConfigAdapter(
                cameraProperties,
                context,
                ZslControlNoOpImpl(),
                threads,
                templateParamsOverride,
            )
        val pipeline =
            CapturePipelineImpl(
                configAdapter = configAdapter,
                flashControl = flashControl,
                torchControl = torchControl,
                videoUsageControl = videoUsageControl,
                threads = threads,
                requestListener = comboRequestListener,
                useTorchAsFlash = NotUseTorchAsFlash,
                cameraProperties = cameraProperties,
                useCaseCameraStateProvider = { state },
                useCaseCameraContext = context,
                lowLightBoostControl = lowLightBoostControl,
            )
        val rc =
            UseCaseCameraRequestControlImpl(
                capturePipelineProvider = { pipeline },
                state3AControlProvider = { state3AControl },
                useCaseCameraStateProvider = { state },
                useCaseCameraContext = context,
                useCaseSurfaceManagerProvider = { FakeUseCaseSurfaceManager(threads = threads) },
                threads = threads,
            )

        simulator = newSimulator
        surface = repeatingSurface
        additionalSurfaces = extraSurfaceMap.toMap()
        useCaseCameraContext = context
        capturePipeline = pipeline
        requestControl = rc
        hasActiveSession = true

        val orderedCoreControls =
            when (controlAttachOrder) {
                ControlAttachOrder.FLASH_FIRST ->
                    listOf(flashControl, state3AControl, lowLightBoostControl, torchControl)
                ControlAttachOrder.TORCH_FIRST ->
                    listOf(torchControl, flashControl, lowLightBoostControl, state3AControl)
                ControlAttachOrder.STATE3A_FIRST ->
                    listOf(state3AControl, torchControl, flashControl, lowLightBoostControl)
            }
        for (control in orderedCoreControls) {
            control.requestControl = rc
        }
        videoUsageControl.requestControl = rc
        for (control in attachedExtraControls) {
            control.requestControl = rc
        }

        setRepeatingTemplate(CameraDevice.TEMPLATE_PREVIEW)
    }

    /**
     * Simulates full unbind in `UseCaseManager` order: closes the active session/graph first, then
     * clears `requestControl` and calls `reset()` on all `@CameraScope` controls.
     */
    fun detachAndResetAllControls() {
        closeActiveSession()
        val allControls =
            listOf(
                torchControl,
                flashControl,
                lowLightBoostControl,
                state3AControl,
                videoUsageControl,
            ) + attachedExtraControls
        for (control in allControls) {
            control.requestControl = null
            control.reset()
        }
        drainSchedulers()
    }

    fun setRepeatingTemplate(template: Int) {
        val sessionConfig =
            SessionConfig.Builder()
                .apply {
                    setTemplateType(template)
                    addSurface(surface)
                }
                .build()
        val fakeUseCase = FakeUseCase().apply { updateSessionConfigForTesting(sessionConfig) }
        requestControl.updateRepeatingRequestAsync(
            isPrimary = true,
            runningUseCases = listOf(fakeUseCase),
        )
        pumpUntilIdle()
    }

    fun singleCaptureConfig(targetSurface: DeferrableSurface = surface): CaptureConfig =
        CaptureConfig.Builder().apply { addSurface(targetSurface) }.build()

    /** Drains MainLooper, [controlScope], and [graphScope] without simulating camera frames. */
    fun drainSchedulers() {
        val mainLooper = Shadows.shadowOf(Looper.getMainLooper())
        repeat(MAX_DRAIN_PASSES) {
            mainLooper.idle()
            controlScope.testScheduler.runCurrent()
            graphScope.testScheduler.runCurrent()
        }
        mainLooper.idle()
    }

    /**
     * Advances [controlScope] and [threads] virtual timers and drains all schedulers.
     *
     * `threads.scope` timers run on the [controlScope] clock while `threads.sequentialScope` timers
     * run on the MainLooper clock. Both clocks advance in lockstep at their 1 ms timer resolution
     * so a timer on one scope that schedules a timer on the other never observes a skewed clock.
     */
    fun advanceControlTimeBy(delayTimeMillis: Long) {
        require(delayTimeMillis >= 0) { "Cannot advance time by $delayTimeMillis ms" }
        val mainLooper = Shadows.shadowOf(Looper.getMainLooper())
        // Let already queued work schedule its timers before either clock moves.
        drainSchedulers()
        for (elapsedMillis in 1..delayTimeMillis) {
            // advanceTimeBy() leaves tasks due at the new time pending, so both clocks agree before
            // idleFor() and drainSchedulers() run any task due at this step.
            controlScope.testScheduler.advanceTimeBy(1L)
            mainLooper.idleFor(1L, TimeUnit.MILLISECONDS)
            drainSchedulers()
        }
    }

    /**
     * Pumps up to [maxFrames] simulated frames, relying on [CameraGraphSimulator]'s built-in
     * `Simulated3AStateMachine`.
     */
    fun pumpUntilIdle(maxFrames: Int = 12) {
        repeat(maxFrames) {
            drainSchedulers()
            val frame = simulateNextFrameOrNull() ?: return
            frame.simulateTotalCaptureResult(emptyMap())
            frame.simulateComplete(emptyMap())
            drainSchedulers()
        }
    }

    override fun close() {
        closeActiveSession()
        openSimulators.forEach { it.close() }
        openSimulators.clear()
        graphScope.testScheduler.runCurrent()
        openSurfaces.forEach { it.close() }
        openSurfaces.clear()
        openRawSurfaces.forEach { it.release() }
        openRawSurfaces.clear()
        openTextures.forEach { it.release() }
        openTextures.clear()
        threads.sequentialScope.cancel()
        controlScope.cancel()
        graphScope.cancel()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
    }

    private fun closeActiveSession() {
        if (hasActiveSession) {
            hasActiveSession = false
            useCaseCameraContext.onClose()
            requestControl.close()
            useCaseCameraContext.closeGraph()
        }
    }

    private fun createSurface(size: Size): ImmediateSurface {
        val texture = SurfaceTexture(0).apply { setDefaultBufferSize(size.width, size.height) }
        openTextures.add(texture)
        val rawSurface = Surface(texture)
        openRawSurfaces.add(rawSurface)
        return ImmediateSurface(rawSurface).also { openSurfaces.add(it) }
    }

    private fun simulateNextFrameOrNull(): CameraGraphSimulator.FrameSimulator? =
        try {
            simulator.simulateNextFrame(advanceClockByNanos = FRAME_INTERVAL_NS)
        } catch (e: IllegalStateException) {
            if (e.message?.startsWith("Failed to simulate a CaptureSequence") == true) {
                null
            } else {
                throw e
            }
        }

    companion object {
        private const val FRAME_INTERVAL_NS: Long = 33_333_333L
        private const val MAX_DRAIN_PASSES: Int = 8

        fun createCameraMetadata(
            hasFlashUnit: Boolean = true,
            supportsLowLightBoost: Boolean = true,
            supportsExternalFlash: Boolean = true,
            supportsTorchStrength: Boolean = false,
            supportedAeModes: IntArray? = null,
            maxAeRegions: Int = 1,
            maxAfRegions: Int = 1,
            maxAwbRegions: Int = 1,
            activeArraySize: Rect? = null,
            maxResActiveArraySize: Rect? = null,
        ): FakeCameraMetadata {
            val aeModes =
                supportedAeModes
                    ?: buildList {
                        add(CONTROL_AE_MODE_OFF)
                        add(CONTROL_AE_MODE_ON)
                        add(CONTROL_AE_MODE_ON_AUTO_FLASH)
                        add(CONTROL_AE_MODE_ON_ALWAYS_FLASH)
                        if (supportsExternalFlash) {
                            add(CONTROL_AE_MODE_ON_EXTERNAL_FLASH)
                        }
                        if (
                            supportsLowLightBoost &&
                                Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM
                        ) {
                            add(CONTROL_AE_MODE_ON_LOW_LIGHT_BOOST_BRIGHTNESS_PRIORITY)
                        }
                    }
                        .toIntArray()
            val overrides =
                mutableMapOf<CameraCharacteristics.Key<*>, Any>(
                    CameraCharacteristics.FLASH_INFO_AVAILABLE to hasFlashUnit,
                    CameraCharacteristics.CONTROL_AE_AVAILABLE_MODES to aeModes,
                    CameraCharacteristics.CONTROL_MAX_REGIONS_AE to maxAeRegions,
                    CameraCharacteristics.CONTROL_MAX_REGIONS_AF to maxAfRegions,
                    CameraCharacteristics.CONTROL_MAX_REGIONS_AWB to maxAwbRegions,
                    CameraCharacteristics.CONTROL_AE_LOCK_AVAILABLE to true,
                    CameraCharacteristics.CONTROL_AWB_LOCK_AVAILABLE to true,
                )
            if (activeArraySize != null) {
                overrides[CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE] = activeArraySize
            }
            if (maxResActiveArraySize != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                overrides[CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE_MAXIMUM_RESOLUTION] =
                    maxResActiveArraySize
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                overrides[CameraCharacteristics.FLASH_TORCH_STRENGTH_MAX_LEVEL] =
                    if (supportsTorchStrength) 5 else 1
                overrides[CameraCharacteristics.FLASH_TORCH_STRENGTH_DEFAULT_LEVEL] = 1
            }
            return FakeCameraMetadata.fromTemplate(
                template = HighEndDeviceTemplate,
                characteristicsOverrides = overrides,
            )
        }
    }

    /**
     * Wraps a [CameraGraph] so every session mutation immediately drains `GraphLoop` on its own
     * scheduler, deterministically exposing non-atomic multi-command races (such as
     * `startRepeating` followed by `setTorchOff`).
     */
    private class StepDrainingCameraGraph(
        private val delegate: CameraGraph,
        private val drainGraph: () -> Unit,
    ) : CameraGraph by delegate {
        override suspend fun acquireSession(): CameraGraph.Session =
            StepDrainingSession(delegate.acquireSession(), drainGraph)

        override fun acquireSessionOrNull(): CameraGraph.Session? =
            delegate.acquireSessionOrNull()?.let { StepDrainingSession(it, drainGraph) }

        override suspend fun <T> useSession(
            action: suspend CoroutineScope.(CameraGraph.Session) -> T
        ): T = acquireSession().use { session -> coroutineScope { action(session) } }

        override fun <T> useSessionIn(
            scope: CoroutineScope,
            action: suspend CoroutineScope.(CameraGraph.Session) -> T,
        ): Deferred<T> =
            delegate
                .useSessionIn(scope) { session -> action(StepDrainingSession(session, drainGraph)) }
                // The delegate closes its own unwrapped session just before completing.
                .also { it.invokeOnCompletion { drainGraph() } }
    }

    private class StepDrainingSession(
        private val delegate: CameraGraph.Session,
        private val drainGraph: () -> Unit,
    ) : CameraGraph.Session by delegate {
        override var repeatingRequest: Request?
            get() = delegate.repeatingRequest
            set(value) {
                delegate.repeatingRequest = value
                drainGraph()
            }

        override fun close() {
            try {
                delegate.close()
            } finally {
                drainGraph()
            }
        }

        override fun startRepeating(request: Request) {
            delegate.startRepeating(request)
            drainGraph()
        }

        override fun stopRepeating() {
            delegate.stopRepeating()
            drainGraph()
        }

        override fun abort() {
            delegate.abort()
            drainGraph()
        }

        override fun submit(request: Request) {
            delegate.submit(request)
            drainGraph()
        }

        override fun submit(requests: List<Request>) {
            delegate.submit(requests)
            drainGraph()
        }

        override fun setTorchOn(): Deferred<Result3A> = delegate.setTorchOn().also { drainGraph() }

        override fun setTorchOff(aeMode: AeMode?): Deferred<Result3A> =
            delegate.setTorchOff(aeMode).also { drainGraph() }

        override fun update3A(
            aeMode: AeMode?,
            afMode: AfMode?,
            awbMode: AwbMode?,
            controlMode: ControlMode?,
            flashMode: FlashMode?,
            aeRegions: List<MeteringRectangle>?,
            afRegions: List<MeteringRectangle>?,
            awbRegions: List<MeteringRectangle>?,
            retainLocks: Boolean,
            frameLimit: Int,
            timeLimitNs: Long,
        ): Deferred<Result3A> =
            delegate
                .update3A(
                    aeMode = aeMode,
                    afMode = afMode,
                    awbMode = awbMode,
                    controlMode = controlMode,
                    flashMode = flashMode,
                    aeRegions = aeRegions,
                    afRegions = afRegions,
                    awbRegions = awbRegions,
                    retainLocks = retainLocks,
                    frameLimit = frameLimit,
                    timeLimitNs = timeLimitNs,
                )
                .also { drainGraph() }

        override fun submit3A(
            aeMode: AeMode?,
            afMode: AfMode?,
            awbMode: AwbMode?,
            aeRegions: List<MeteringRectangle>?,
            afRegions: List<MeteringRectangle>?,
            awbRegions: List<MeteringRectangle>?,
            frameLimit: Int,
            timeLimitNs: Long,
        ): Deferred<Result3A> =
            delegate
                .submit3A(
                    aeMode = aeMode,
                    afMode = afMode,
                    awbMode = awbMode,
                    aeRegions = aeRegions,
                    afRegions = afRegions,
                    awbRegions = awbRegions,
                    frameLimit = frameLimit,
                    timeLimitNs = timeLimitNs,
                )
                .also { drainGraph() }

        override fun converge3A(
            aeRegions: List<MeteringRectangle>?,
            afRegions: List<MeteringRectangle>?,
            awbRegions: List<MeteringRectangle>?,
            aeBehavior: Converge3ABehavior?,
            afBehavior: Converge3ABehavior?,
            awbBehavior: Converge3ABehavior?,
            convergedCondition: ((FrameMetadata) -> Boolean)?,
            frameLimit: Int?,
            timeLimitNs: Long?,
        ): Deferred<Result3A> =
            delegate
                .converge3A(
                    aeRegions = aeRegions,
                    afRegions = afRegions,
                    awbRegions = awbRegions,
                    aeBehavior = aeBehavior,
                    afBehavior = afBehavior,
                    awbBehavior = awbBehavior,
                    convergedCondition = convergedCondition,
                    frameLimit = frameLimit,
                    timeLimitNs = timeLimitNs,
                )
                .also { drainGraph() }

        override suspend fun lock3A(
            aeMode: AeMode?,
            afMode: AfMode?,
            awbMode: AwbMode?,
            aeRegions: List<MeteringRectangle>?,
            afRegions: List<MeteringRectangle>?,
            awbRegions: List<MeteringRectangle>?,
            aeLockBehavior: Lock3ABehavior?,
            afLockBehavior: Lock3ABehavior?,
            awbLockBehavior: Lock3ABehavior?,
            afTriggerStartAeMode: AeMode?,
            convergedCondition: ((FrameMetadata) -> Boolean)?,
            lockedCondition: ((FrameMetadata) -> Boolean)?,
            frameLimit: Int,
            convergedTimeLimitNs: Long,
            lockedTimeLimitNs: Long,
            lockOnConvergeTimeout: Boolean,
        ): Deferred<Result3A> =
            delegate
                .lock3A(
                    aeMode = aeMode,
                    afMode = afMode,
                    awbMode = awbMode,
                    aeRegions = aeRegions,
                    afRegions = afRegions,
                    awbRegions = awbRegions,
                    aeLockBehavior = aeLockBehavior,
                    afLockBehavior = afLockBehavior,
                    awbLockBehavior = awbLockBehavior,
                    afTriggerStartAeMode = afTriggerStartAeMode,
                    convergedCondition = convergedCondition,
                    lockedCondition = lockedCondition,
                    frameLimit = frameLimit,
                    convergedTimeLimitNs = convergedTimeLimitNs,
                    lockedTimeLimitNs = lockedTimeLimitNs,
                    lockOnConvergeTimeout = lockOnConvergeTimeout,
                )
                .also { drainGraph() }

        override suspend fun unlock3A(
            ae: Boolean?,
            af: Boolean?,
            awb: Boolean?,
            unlockedCondition: ((FrameMetadata) -> Boolean)?,
            frameLimit: Int,
            timeLimitNs: Long,
        ): Deferred<Result3A> =
            delegate
                .unlock3A(
                    ae = ae,
                    af = af,
                    awb = awb,
                    unlockedCondition = unlockedCondition,
                    frameLimit = frameLimit,
                    timeLimitNs = timeLimitNs,
                )
                .also { drainGraph() }

        override suspend fun lock3AForCapture(
            lockedCondition: ((FrameMetadata) -> Boolean)?,
            frameLimit: Int,
            timeLimitNs: Long,
        ): Deferred<Result3A> =
            delegate.lock3AForCapture(lockedCondition, frameLimit, timeLimitNs).also {
                drainGraph()
            }

        override suspend fun lock3AForCapture(
            triggerAf: Boolean,
            waitForAwb: Boolean,
            frameLimit: Int,
            timeLimitNs: Long,
        ): Deferred<Result3A> =
            delegate.lock3AForCapture(triggerAf, waitForAwb, frameLimit, timeLimitNs).also {
                drainGraph()
            }

        override suspend fun unlock3APostCapture(cancelAf: Boolean): Deferred<Result3A> =
            delegate.unlock3APostCapture(cancelAf).also { drainGraph() }
    }
}
