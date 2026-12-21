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

package androidx.camera.camera2.config

import android.graphics.Rect
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.params.MeteringRectangle
import android.os.Build
import android.util.Size
import androidx.camera.camera2.adapter.CameraSessionLifecycleAdapter
import androidx.camera.camera2.adapter.CameraStateAdapter
import androidx.camera.camera2.adapter.GraphStateToCameraStateAdapter
import androidx.camera.camera2.adapter.RobolectricCameraPipeTestRunner
import androidx.camera.camera2.adapter.SessionConfigAdapter
import androidx.camera.camera2.adapter.ZslControlNoOpImpl
import androidx.camera.camera2.compat.StreamConfigurationMapCompat
import androidx.camera.camera2.compat.quirk.CameraQuirks
import androidx.camera.camera2.compat.workaround.TemplateParamsQuirkOverride
import androidx.camera.camera2.impl.CameraCallbackMap
import androidx.camera.camera2.impl.CameraGraphConfigProvider
import androidx.camera.camera2.impl.ComboRequestListener
import androidx.camera.camera2.pipe.CameraGraph
import androidx.camera.camera2.pipe.CameraStream
import androidx.camera.camera2.pipe.GraphState
import androidx.camera.camera2.pipe.OutputStream
import androidx.camera.camera2.pipe.StreamFormat
import androidx.camera.camera2.pipe.StreamId
import androidx.camera.camera2.pipe.testing.CameraGraphSimulator
import androidx.camera.camera2.pipe.testing.FakeCameraMetadata
import androidx.camera.camera2.pipe.testing.HighEndDeviceTemplate
import androidx.camera.camera2.testing.FakeCameraGraph
import androidx.camera.camera2.testing.FakeSurface
import androidx.camera.core.CameraState
import androidx.camera.core.impl.DeferrableSurface
import androidx.camera.core.impl.SessionConfig
import androidx.camera.testing.impl.GarbageCollectionUtil
import androidx.camera.testing.impl.fakes.FakeUseCase
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.google.common.util.concurrent.MoreExecutors
import java.lang.ref.WeakReference
import java.util.concurrent.TimeoutException
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.internal.DoNotInstrument
import org.robolectric.shadows.StreamConfigurationMapBuilder

@RunWith(RobolectricCameraPipeTestRunner::class)
@DoNotInstrument
@Config(sdk = [Config.ALL_SDKS])
class UseCaseCameraContextTest {
    private val cameraStateAdapter = CameraStateAdapter(CameraSessionLifecycleAdapter())
    private val surfacesToClose = mutableListOf<FakeSurface>()

    @Test
    fun closeGraph_clearsSurfaceToStreamMap() {
        val surface = FakeSurface()
        val context = createContext(surface)
        assertThat(context.surfaceToStreamMap).containsExactly(surface, StreamId(0))

        context.closeGraph()
        surface.close()

        assertThat(context.surfaceToStreamMap).isEmpty()
        assertThat(context.getStreamIdsFromSurfaces(listOf(surface))).isEmpty()
    }

    @Test
    fun closeGraph_releasesConfigUseCasesAndSurfaces_whenGraphInitialized() = runTest {
        val (context, surfaceRef, useCaseRef) =
            createProductionContextWithWeakRefs(testScope = this, initializeGraphAndMap = true)
        val retainedGraph: CameraGraph = context.graph

        context.closeGraph()
        GarbageCollectionUtil.runFinalization()

        assertThat(context.surfaceToStreamMap).isEmpty()
        assertThat(retainedGraph).isNotNull()
        assertThat(surfaceRef.get()).isNull()
        assertThat(useCaseRef.get()).isNull()
    }

    @Test
    fun closeGraph_releasesConfigUseCasesAndSurfaces_whenGraphNotInitialized() = runTest {
        val (context, surfaceRef, useCaseRef) =
            createProductionContextWithWeakRefs(testScope = this, initializeGraphAndMap = false)

        context.closeGraph()
        GarbageCollectionUtil.runFinalization()

        assertThat(context.surfaceToStreamMap).isEmpty()
        assertThat(surfaceRef.get()).isNull()
        assertThat(useCaseRef.get()).isNull()
    }

    @Config(minSdk = Build.VERSION_CODES.S)
    @Test
    fun maximumResolutionSurfaces_includesOnlyMaxResOnlySurfaces_andClearedOnCloseGraph() {
        val maxResOnlySurface = FakeSurface()
        val dualModeSurface = FakeSurface()
        val defaultSurface = FakeSurface()
        val maxResOnlyStream =
            CameraStream.Config.create(
                size = Size(8000, 6000),
                format = StreamFormat.UNKNOWN,
                sensorPixelModes = listOf(OutputStream.SensorPixelMode.MAXIMUM_RESOLUTION),
            )
        val dualModeStream =
            CameraStream.Config.create(
                size = Size(4000, 3000),
                format = StreamFormat.UNKNOWN,
                sensorPixelModes =
                    listOf(
                        OutputStream.SensorPixelMode.DEFAULT,
                        OutputStream.SensorPixelMode.MAXIMUM_RESOLUTION,
                    ),
            )
        val defaultStream =
            CameraStream.Config.create(
                size = Size(1920, 1080),
                format = StreamFormat.UNKNOWN,
                sensorPixelModes = listOf(OutputStream.SensorPixelMode.DEFAULT),
            )
        val context =
            UseCaseCameraContext(
                cameraGraphProvider = { FakeCameraGraph() },
                cameraStateAdapter = cameraStateAdapter,
                graphStateToCameraStateAdapter = GraphStateToCameraStateAdapter(cameraStateAdapter),
                streamConfigMapProvider = {
                    mapOf(
                        maxResOnlyStream to maxResOnlySurface,
                        dualModeStream to dualModeSurface,
                        defaultStream to defaultSurface,
                    )
                },
                defaultSurfaceToStreamMap =
                    mapOf(
                        maxResOnlySurface to StreamId(0),
                        dualModeSurface to StreamId(1),
                        defaultSurface to StreamId(2),
                    ),
            )

        assertThat(context.maximumResolutionSurfaces).containsExactly(maxResOnlySurface)
        val aeRegion = listOf(MeteringRectangle(Rect(0, 0, 100, 100), 1000))
        context.updateActive3aRegions(aeRegions = aeRegion)
        assertThat(context.getActive3aRegions(CaptureRequest.CONTROL_AE_REGIONS))
            .isEqualTo(aeRegion)
        context.updateActive3aRegions(aeRegions = emptyList())
        assertThat(context.getActive3aRegions(CaptureRequest.CONTROL_AE_REGIONS))
            .isEqualTo(aeRegion)

        context.closeGraph()
        maxResOnlySurface.close()
        dualModeSurface.close()
        defaultSurface.close()

        assertThat(context.maximumResolutionSurfaces).isEmpty()
        assertThat(context.getActive3aRegions(CaptureRequest.CONTROL_AE_REGIONS)).isNull()
    }

    @Test
    fun onSurfaceSetupTimeout_reportsStreamConfigErrorForConfiguredGraph() {
        val context = createContext(FakeSurface().also { surfacesToClose.add(it) })
        context.configureCameraStateListener()
        cameraStateAdapter.onGraphStateUpdated(context.graph, GraphState.GraphStateStarting)
        val cause = TimeoutException()

        context.onSurfaceSetupTimeout(cause)

        val cameraState = cameraStateAdapter.cameraState.value!!
        assertThat(cameraState.type).isEqualTo(CameraState.Type.OPENING)
        assertThat(cameraState.error?.code).isEqualTo(CameraState.ERROR_STREAM_CONFIG)
        assertThat(cameraState.error?.cause).isSameInstanceAs(cause)
    }

    @Test
    fun onSurfaceSetupTimeout_afterCloseGraph_isIgnored() {
        val context = createContext(FakeSurface().also { surfacesToClose.add(it) })
        context.configureCameraStateListener()
        cameraStateAdapter.onGraphStateUpdated(context.graph, GraphState.GraphStateStarting)
        context.closeGraph()

        context.onSurfaceSetupTimeout(TimeoutException())

        assertThat(cameraStateAdapter.cameraState.value!!.error).isNull()
    }

    @Test
    fun closeGraph_afterSurfaceSetupTimeout_doesNotEmitPendingOpenError() {
        val observedStates = mutableListOf<CameraState>()
        cameraStateAdapter.addCameraStateListener(MoreExecutors.directExecutor()) {
            observedStates.add(it)
        }
        val graphDelegate = FakeCameraGraph()
        lateinit var cameraGraph: CameraGraph
        cameraGraph =
            object : CameraGraph by graphDelegate {
                override fun close() {
                    graphDelegate.close()
                    cameraStateAdapter.onGraphStateUpdated(
                        cameraGraph,
                        GraphState.GraphStateStopping,
                    )
                    cameraStateAdapter.onGraphStateUpdated(
                        cameraGraph,
                        GraphState.GraphStateStopped,
                    )
                }
            }
        val context = createContext(FakeSurface().also { surfacesToClose.add(it) }, cameraGraph)
        context.configureCameraStateListener()
        cameraStateAdapter.onGraphStateUpdated(context.graph, GraphState.GraphStateStarting)
        context.onSurfaceSetupTimeout(TimeoutException())
        observedStates.clear()

        context.closeGraph()

        assertThat(observedStates.map { it.type })
            .containsExactly(CameraState.Type.CLOSING, CameraState.Type.CLOSED)
            .inOrder()
        assertThat(observedStates.mapNotNull { it.error }).isEmpty()
    }

    @Test
    fun onSurfaceSetupTimeoutRecovered_clearsStreamConfigErrorForConfiguredGraph() {
        val context = createContext(FakeSurface().also { surfacesToClose.add(it) })
        context.configureCameraStateListener()
        cameraStateAdapter.onGraphStateUpdated(context.graph, GraphState.GraphStateStarting)
        context.onSurfaceSetupTimeout(TimeoutException())

        context.onSurfaceSetupTimeoutRecovered()

        val cameraState = cameraStateAdapter.cameraState.value!!
        assertThat(cameraState.type).isEqualTo(CameraState.Type.OPENING)
        assertThat(cameraState.error).isNull()
    }

    @Test
    fun onSurfaceSetupTimeoutRecovered_afterCloseGraph_isIgnored() {
        val context1 = createContext(FakeSurface().also { surfacesToClose.add(it) })
        context1.configureCameraStateListener()
        context1.closeGraph()

        val context2 = createContext(FakeSurface().also { surfacesToClose.add(it) })
        context2.configureCameraStateListener()
        cameraStateAdapter.onGraphStateUpdated(context2.graph, GraphState.GraphStateStarting)
        context2.onSurfaceSetupTimeout(TimeoutException())

        context1.onSurfaceSetupTimeoutRecovered()

        assertThat(cameraStateAdapter.cameraState.value?.error?.code)
            .isEqualTo(CameraState.ERROR_STREAM_CONFIG)
    }

    @After
    fun tearDown() {
        surfacesToClose.forEach { it.close() }
    }

    private fun createProductionContextWithWeakRefs(
        testScope: TestScope,
        initializeGraphAndMap: Boolean,
    ): Triple<UseCaseCameraContext, WeakReference<DeferrableSurface>, WeakReference<FakeUseCase>> {
        val cameraMetadata = FakeCameraMetadata.fromTemplate(HighEndDeviceTemplate)
        val cameraQuirks =
            CameraQuirks(
                cameraMetadata,
                StreamConfigurationMapCompat(
                    StreamConfigurationMapBuilder.newBuilder().build(),
                    cameraMetadata,
                ),
            )
        val configProvider =
            CameraGraphConfigProvider(
                callbackMap = CameraCallbackMap(),
                requestListener = ComboRequestListener(),
                cameraConfig = CameraConfig(cameraMetadata.camera),
                cameraQuirks = cameraQuirks,
                zslControl = ZslControlNoOpImpl(),
                templateParamsOverride = TemplateParamsQuirkOverride(cameraQuirks.quirks),
                cameraMetadata = cameraMetadata,
            )
        val surface = FakeSurface()
        val useCase =
            FakeUseCase().apply {
                updateSessionConfigForTesting(
                    SessionConfig.Builder()
                        .apply {
                            setTemplateType(CameraDevice.TEMPLATE_PREVIEW)
                            addSurface(surface)
                        }
                        .build()
                )
            }
        val config =
            UseCaseCameraConfig.create(
                sessionConfigAdapter = SessionConfigAdapter(listOf(useCase)),
                cameraGraphConfigProvider = configProvider,
                cameraGraphFactory = { graphConfig ->
                    CameraGraphSimulator.create(
                        testScope = testScope,
                        testContext = ApplicationProvider.getApplicationContext(),
                        cameraMetadata = cameraMetadata,
                        graphConfig = graphConfig,
                    )
                },
                cameraStateAdapter = cameraStateAdapter,
                extensionMode = null,
            )
        val context = config.provideUseCaseCameraContext(cameraStateAdapter)
        if (initializeGraphAndMap) {
            assertThat(context.surfaceToStreamMap).containsKey(surface)
        }
        // Close the test surface before releasing its strong reference so GC does not trigger
        // DeferrableSurface's unclosed-termination-future detector.
        surface.close()
        return Triple(context, WeakReference(surface), WeakReference(useCase))
    }

    private fun createContext(
        surface: FakeSurface,
        cameraGraph: CameraGraph = FakeCameraGraph(),
    ): UseCaseCameraContext {
        return UseCaseCameraContext(
            cameraGraphProvider = { cameraGraph },
            cameraStateAdapter = cameraStateAdapter,
            graphStateToCameraStateAdapter = GraphStateToCameraStateAdapter(cameraStateAdapter),
            streamConfigMapProvider = { emptyMap() },
            defaultSurfaceToStreamMap = mapOf(surface to StreamId(0)),
        )
    }

    @Test
    fun useCaseCameraConfig_equalsAndHashCode_distinguishExtensionMode() = runTest {
        val cameraMetadata = FakeCameraMetadata.fromTemplate(HighEndDeviceTemplate)
        val cameraQuirks =
            CameraQuirks(
                cameraMetadata,
                StreamConfigurationMapCompat(
                    StreamConfigurationMapBuilder.newBuilder().build(),
                    cameraMetadata,
                ),
            )
        val configProvider =
            CameraGraphConfigProvider(
                callbackMap = CameraCallbackMap(),
                requestListener = ComboRequestListener(),
                cameraConfig = CameraConfig(cameraMetadata.camera),
                cameraQuirks = cameraQuirks,
                zslControl = ZslControlNoOpImpl(),
                templateParamsOverride = TemplateParamsQuirkOverride(cameraQuirks.quirks),
                cameraMetadata = cameraMetadata,
            )
        val sessionConfigAdapter = SessionConfigAdapter(emptyList())
        val configBokeh1 =
            UseCaseCameraConfig.create(
                sessionConfigAdapter = sessionConfigAdapter,
                cameraGraphConfigProvider = configProvider,
                cameraGraphFactory = { FakeCameraGraph() },
                cameraStateAdapter = cameraStateAdapter,
                extensionMode = 1,
            )
        val configNone = configBokeh1.copy(camera2ExtensionMode = null)
        val configHdr = configBokeh1.copy(camera2ExtensionMode = 2)
        val configBokeh2 = configBokeh1.copy(cameraGraphFactory = { FakeCameraGraph() })

        assertThat(configBokeh1).isNotEqualTo(configNone)
        assertThat(configBokeh1).isNotEqualTo(configHdr)
        assertThat(configBokeh1).isEqualTo(configBokeh2)
        assertThat(configBokeh1.hashCode()).isEqualTo(configBokeh2.hashCode())
    }
}
