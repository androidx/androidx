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

package androidx.camera.camera2.config

import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.params.MeteringRectangle
import android.hardware.camera2.params.SessionConfiguration.SESSION_HIGH_SPEED
import android.hardware.camera2.params.SessionConfiguration.SESSION_REGULAR
import android.os.Build
import androidx.camera.camera2.adapter.CameraStateAdapter
import androidx.camera.camera2.adapter.GraphStateToCameraStateAdapter
import androidx.camera.camera2.adapter.SessionConfigAdapter
import androidx.camera.camera2.compat.ExtensionModeConverter
import androidx.camera.camera2.compat.workaround.CapturePipelineTorchCorrection
import androidx.camera.camera2.impl.Camera2ImplConfig
import androidx.camera.camera2.impl.Camera2Logger
import androidx.camera.camera2.impl.CameraGraphConfigProvider
import androidx.camera.camera2.impl.CapturePipeline
import androidx.camera.camera2.impl.CapturePipelineImpl
import androidx.camera.camera2.impl.GraphConfigBundle
import androidx.camera.camera2.impl.UseCaseCamera
import androidx.camera.camera2.impl.UseCaseCameraImpl
import androidx.camera.camera2.impl.UseCaseCameraRequestControlImpl
import androidx.camera.camera2.pipe.CameraGraph
import androidx.camera.camera2.pipe.CameraGraph.OperatingMode
import androidx.camera.camera2.pipe.CameraStream
import androidx.camera.camera2.pipe.OutputStream
import androidx.camera.camera2.pipe.StreamId
import androidx.camera.core.UseCase
import androidx.camera.core.impl.CameraExtensionMode
import androidx.camera.core.impl.DeferrableSurface
import dagger.Module
import dagger.Provides
import dagger.Subcomponent
import java.util.concurrent.TimeoutException
import javax.inject.Provider
import javax.inject.Scope
import kotlinx.coroutines.CancellationException

@Scope public annotation class UseCaseCameraScope

/** Dependency bindings for building a [UseCaseCamera] */
@Module(
    includes = [UseCaseCameraImpl.Bindings::class, UseCaseCameraRequestControlImpl.Bindings::class]
)
public abstract class UseCaseCameraModule {
    // Used for dagger provider methods that are static.
    public companion object {

        @UseCaseCameraScope
        @Provides
        public fun provideCapturePipeline(
            capturePipelineImplProvider: Provider<CapturePipelineImpl>,
            capturePipelineTorchCorrectionProvider: Provider<CapturePipelineTorchCorrection>,
        ): CapturePipeline {
            if (CapturePipelineTorchCorrection.isEnabled) {
                return capturePipelineTorchCorrectionProvider.get()
            }

            return capturePipelineImplProvider.get()
        }
    }
}

/** Dagger module for binding the [UseCase]'s to the [UseCaseCamera]. */
@Module
public data class UseCaseCameraConfig(
    private val cameraGraphFactory: (CameraGraph.Config) -> CameraGraph,
    private val graphStateToCameraStateAdapter: GraphStateToCameraStateAdapter,
    private val sessionConfigAdapter: SessionConfigAdapter,
    private val lazyGraphConfigBundle: Lazy<GraphConfigBundle>,
    private val camera2ExtensionMode: Int? = null,
) {
    public val cameraGraphConfig: CameraGraph.Config
        get() = lazyGraphConfigBundle.value.graphConfig

    @UseCaseCameraScope
    @Provides
    public fun provideSessionConfigAdapter(): SessionConfigAdapter {
        return sessionConfigAdapter
    }

    /**
     * [UseCaseCameraContext] would store the CameraGraph and related surface map that would be used
     * for [UseCaseCamera].
     */
    @UseCaseCameraScope
    @Provides
    public fun provideUseCaseCameraContext(
        cameraStateAdapter: CameraStateAdapter
    ): UseCaseCameraContext {
        Camera2Logger.debug { "Prepared UseCaseCameraContext (Deferred)" }
        val cameraXExtensionMode =
            if (
                Build.VERSION.SDK_INT >= CameraExtensionMode.MINIMUM_SUPPORTED_API_LEVEL &&
                    camera2ExtensionMode != null
            ) {
                ExtensionModeConverter.fromCamera2Mode(camera2ExtensionMode)
                    ?: CameraExtensionMode.NONE
            } else {
                CameraExtensionMode.NONE
            }
        return UseCaseCameraContext(
            cameraGraphProvider = { cameraGraphFactory(cameraGraphConfig) },
            cameraStateAdapter = cameraStateAdapter,
            streamConfigMapProvider = { lazyGraphConfigBundle.value.streamToSurfaceMap },
            graphStateToCameraStateAdapter = graphStateToCameraStateAdapter,
            extensionMode = cameraXExtensionMode,
        )
    }

    /**
     * Manually implemented equals() to ignore [lazyGraphConfigBundle] and [cameraGraphFactory].
     *
     * The [lazyGraphConfigBundle] is an object instance that uses reference equality. If we use the
     * default data class equals, two configs with identical inputs will never be equal because the
     * lazy instances are different objects.
     */
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (javaClass != other?.javaClass) return false

        other as UseCaseCameraConfig

        if (sessionConfigAdapter != other.sessionConfigAdapter) return false
        if (graphStateToCameraStateAdapter != other.graphStateToCameraStateAdapter) return false
        if (camera2ExtensionMode != other.camera2ExtensionMode) return false

        // Intentionally exclude:
        // 1. lazyCreationResult: It is a stateful wrapper, not a configuration input.
        // 2. cameraGraphFactory: Lambdas generally do not support value equality.
        return true
    }

    override fun hashCode(): Int {
        var result = sessionConfigAdapter.hashCode()
        result = 31 * result + graphStateToCameraStateAdapter.hashCode()
        result = 31 * result + (camera2ExtensionMode ?: 0)
        // Intentionally exclude lazyCreationResult and cameraGraphFactory from hash
        return result
    }

    public companion object {
        public fun create(
            sessionConfigAdapter: SessionConfigAdapter,
            cameraGraphConfigProvider: CameraGraphConfigProvider,
            cameraGraphFactory: (CameraGraph.Config) -> CameraGraph,
            cameraStateAdapter: CameraStateAdapter,
            extensionMode: Int?,
        ): UseCaseCameraConfig {
            val graphStateToCameraStateAdapter = GraphStateToCameraStateAdapter(cameraStateAdapter)
            // We use a lazy value here to defer the heavy creation of CameraGraph.Config.
            // Importantly, we pass this lazy instance into the constructor.
            // This ensures that if this data class is copied (via .copy()), the *same*
            // lazy instance (and its cached result) is carried over to the new object,
            // preserving the identity of the StreamIds within the GraphConfig.
            val lazyGraphConfigBundle = lazy {
                val sessionConfig = sessionConfigAdapter.getValidSessionConfigOrNull()
                val effectiveSessionType =
                    sessionConfig?.let {
                        Camera2ImplConfig(it.implementationOptions).getSessionType(it.sessionType)
                    } ?: sessionConfig?.sessionType

                val operatingMode =
                    when {
                        extensionMode != null -> OperatingMode.EXTENSION
                        sessionConfig == null -> OperatingMode.NORMAL
                        effectiveSessionType == SESSION_HIGH_SPEED -> OperatingMode.HIGH_SPEED
                        effectiveSessionType == SESSION_REGULAR -> OperatingMode.NORMAL
                        else -> OperatingMode.custom(effectiveSessionType!!)
                    }

                cameraGraphConfigProvider.create(
                    operatingMode = operatingMode,
                    sessionConfig = sessionConfig,
                    setOutputType = false,
                    graphStateToCameraStateAdapter = graphStateToCameraStateAdapter,
                    camera2ExtensionMode = extensionMode,
                    surfaceConfigOptionsMap = sessionConfigAdapter.surfaceConfigOptionsMap,
                )
            }

            return UseCaseCameraConfig(
                sessionConfigAdapter = sessionConfigAdapter,
                graphStateToCameraStateAdapter = graphStateToCameraStateAdapter,
                cameraGraphFactory = cameraGraphFactory,
                lazyGraphConfigBundle = lazyGraphConfigBundle,
                camera2ExtensionMode = extensionMode,
            )
        }
    }
}

public class UseCaseCameraContext(
    cameraGraphProvider: Provider<CameraGraph>,
    private val cameraStateAdapter: CameraStateAdapter,
    private val graphStateToCameraStateAdapter: GraphStateToCameraStateAdapter,
    streamConfigMapProvider: Provider<Map<CameraStream.Config, DeferrableSurface>>,
    defaultSurfaceToStreamMap: Map<DeferrableSurface, StreamId>? = null,
    public val extensionMode: Int = CameraExtensionMode.NONE,
) {
    public val isExtensionSession: Boolean
        get() = CameraExtensionMode.isExtensionEnabled(extensionMode)

    // Nulled out once _graph initializes or in closeGraph() so a closed context does not retain
    // UseCaseCameraConfig (or its DeferrableSurfaces and UseCases) via the provider lambda.
    @Volatile private var _cameraGraphProvider: Provider<CameraGraph>? = cameraGraphProvider

    private val _graph = lazy {
        checkNotNull(_cameraGraphProvider) { "UseCaseCameraContext is closed" }
            .also { _cameraGraphProvider = null }
            .get()
    }

    @Volatile
    public var isGraphClosed: Boolean = false
        private set

    public val graph: CameraGraph by _graph

    // Nulled out in closeGraph() so a closed context releases both the cached maps and
    // streamConfigMapProvider (which captures UseCaseCameraConfig and its DeferrableSurfaces).
    @Volatile
    private var lazyStreamConfigMap: Lazy<Map<CameraStream.Config, DeferrableSurface>>? = lazy {
        if (isGraphClosed) {
            emptyMap()
        } else {
            streamConfigMapProvider.get()
        }
    }

    @Volatile
    private var lazyMaximumResolutionSurfaces: Lazy<Set<DeferrableSurface>>? = lazy {
        if (isGraphClosed) {
            emptySet()
        } else {
            val surfaces = mutableSetOf<DeferrableSurface>()
            (lazyStreamConfigMap?.value ?: emptyMap()).forEach { (streamConfig, deferrableSurface)
                ->
                if (
                    streamConfig.outputs.any { output ->
                        output.sensorPixelModes.size == 1 &&
                            output.sensorPixelModes.contains(
                                OutputStream.SensorPixelMode.MAXIMUM_RESOLUTION
                            )
                    }
                ) {
                    surfaces.add(deferrableSurface)
                }
            }
            surfaces.toSet()
        }
    }

    @Volatile
    private var lazySurfaceToStreamMap: Lazy<Map<DeferrableSurface, StreamId>>? = lazy {
        defaultSurfaceToStreamMap
            ?: if (isGraphClosed) {
                emptyMap()
            } else {
                val map = mutableMapOf<DeferrableSurface, StreamId>()
                (lazyStreamConfigMap?.value ?: emptyMap()).forEach {
                    (streamConfig, deferrableSurface) ->
                    graph.streams[streamConfig]?.let { map[deferrableSurface] = it.id }
                }
                map.toMap()
            }
    }

    public val maximumResolutionSurfaces: Set<DeferrableSurface>
        get() = lazyMaximumResolutionSurfaces?.value ?: emptySet()

    public val surfaceToStreamMap: Map<DeferrableSurface, StreamId>
        get() = lazySurfaceToStreamMap?.value ?: emptyMap()

    private data class Regions3A(
        val ae: List<MeteringRectangle>? = null,
        val af: List<MeteringRectangle>? = null,
        val awb: List<MeteringRectangle>? = null,
    )

    // Mirrors the latest 3A metering regions submitted through UseCaseCameraRequestControlImpl so
    // CaptureConfigAdapter can rescale them to maximum-resolution active-array coordinates without
    // introducing a Dagger cycle between RequestControl and CapturePipeline.
    @Volatile private var active3aRegions = Regions3A()

    public fun updateActive3aRegions(
        aeRegions: List<MeteringRectangle>? = null,
        afRegions: List<MeteringRectangle>? = null,
        awbRegions: List<MeteringRectangle>? = null,
    ) {
        if (isGraphClosed) {
            return
        }
        val current = active3aRegions
        active3aRegions =
            Regions3A(
                ae = aeRegions?.ifEmpty { null } ?: current.ae,
                af = afRegions?.ifEmpty { null } ?: current.af,
                awb = awbRegions?.ifEmpty { null } ?: current.awb,
            )
    }

    public fun getActive3aRegions(
        key: CaptureRequest.Key<Array<MeteringRectangle>>
    ): List<MeteringRectangle>? {
        val current = active3aRegions
        return when (key) {
            CaptureRequest.CONTROL_AE_REGIONS -> current.ae
            CaptureRequest.CONTROL_AF_REGIONS -> current.af
            CaptureRequest.CONTROL_AWB_REGIONS -> current.awb
            else -> null
        }
    }

    public fun onClose() {
        isGraphClosed = true
    }

    public fun closeGraph() {
        isGraphClosed = true
        lazyStreamConfigMap = null
        lazyMaximumResolutionSurfaces = null
        lazySurfaceToStreamMap = null
        active3aRegions = Regions3A()
        _cameraGraphProvider = null
        if (_graph.isInitialized()) {
            val initializedGraph = graph
            // Notify CameraStateAdapter before closing so GraphStateStopping emitted during close
            // is treated as an intentional close rather than an active-graph error -> PENDING_OPEN.
            cameraStateAdapter.onGraphClosed(initializedGraph)
            initializedGraph.close()
        }
    }

    public fun getStreamIdsFromSurfaces(
        deferrableSurfaces: Collection<DeferrableSurface>
    ): Set<StreamId> {
        val streamIds = mutableSetOf<StreamId>()
        deferrableSurfaces.forEach {
            surfaceToStreamMap[it]?.let { streamId -> streamIds.add(streamId) }
        }
        return streamIds
    }

    public fun configureCameraStateListener() {
        graphStateToCameraStateAdapter.cameraGraph = graph
        cameraStateAdapter.onGraphUpdated(graph, extensionMode)
    }

    /** Reports that the Surfaces of [graph] were not provided in time to configure it. */
    public fun onSurfaceSetupTimeout(cause: TimeoutException) {
        if (!isGraphClosed && _graph.isInitialized()) {
            cameraStateAdapter.onSurfaceSetupTimeout(graph, cause)
        }
    }

    /** Reports that the Surfaces of [graph] were configured after an earlier setup timeout. */
    public fun onSurfaceSetupTimeoutRecovered() {
        if (!isGraphClosed && _graph.isInitialized()) {
            cameraStateAdapter.onSurfaceSetupTimeoutRecovered(graph)
        }
    }

    public suspend fun acquireSession(): CameraGraph.Session {
        if (isGraphClosed) {
            throw CancellationException("UseCaseCameraContext is closed")
        }
        val session = graph.acquireSession()
        if (isGraphClosed) {
            session.close()
            throw CancellationException("UseCaseCameraContext is closed")
        }
        return session
    }

    public suspend inline fun <T> useGraphSession(block: (CameraGraph.Session) -> T): T {
        return acquireSession().use { block(it) }
    }
}

/** Dagger subcomponent for a single [UseCaseCamera] instance. */
@UseCaseCameraScope
@Subcomponent(modules = [UseCaseCameraModule::class, UseCaseCameraConfig::class])
public interface UseCaseCameraComponent {
    public fun getUseCaseCamera(): UseCaseCamera

    public fun getUseCaseCameraContext(): UseCaseCameraContext

    @Subcomponent.Builder
    public interface Builder {
        public fun config(config: UseCaseCameraConfig): Builder

        public fun build(): UseCaseCameraComponent
    }
}
