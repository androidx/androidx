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

package androidx.camera.camera2.pipe.compat

import android.hardware.camera2.params.OutputConfiguration
import android.os.Build
import android.os.Looper
import android.util.Size
import android.view.Surface
import androidx.camera.camera2.pipe.CameraGraph
import androidx.camera.camera2.pipe.CameraGraph.Flags.FinalizeSessionOnCloseBehavior
import androidx.camera.camera2.pipe.CameraStream
import androidx.camera.camera2.pipe.CameraSurfaceManager
import androidx.camera.camera2.pipe.CaptureSequenceProcessor
import androidx.camera.camera2.pipe.MemoryEstimator
import androidx.camera.camera2.pipe.OutputId
import androidx.camera.camera2.pipe.OutputStream
import androidx.camera.camera2.pipe.Request
import androidx.camera.camera2.pipe.StreamFormat
import androidx.camera.camera2.pipe.StreamId
import androidx.camera.camera2.pipe.StrictMode
import androidx.camera.camera2.pipe.core.SystemTimeSource
import androidx.camera.camera2.pipe.graph.StreamGraphImpl
import androidx.camera.camera2.pipe.internal.CameraErrorListener
import androidx.camera.camera2.pipe.testing.FakeCamera2MetadataProvider
import androidx.camera.camera2.pipe.testing.FakeCaptureSequence
import androidx.camera.camera2.pipe.testing.FakeCaptureSequenceProcessor
import androidx.camera.camera2.pipe.testing.FakeGraphProcessor
import androidx.camera.camera2.pipe.testing.FakeSurfaces
import androidx.camera.camera2.pipe.testing.FakeThreads
import androidx.camera.camera2.pipe.testing.RobolectricCameraPipeTestRunner
import androidx.camera.camera2.pipe.testing.RobolectricCameras
import androidx.test.filters.SdkSuppress
import androidx.testutils.assertThrows
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.mock
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricCameraPipeTestRunner::class)
@Config(sdk = [Config.ALL_SDKS])
internal class CaptureSessionFactoryTest {
    private val mainLooper = Shadows.shadowOf(Looper.getMainLooper())
    private val cameraId = RobolectricCameras.create()
    private val testCamera = RobolectricCameras.open(cameraId)
    private val cameraErrorListener: CameraErrorListener = mock()
    private val fakeSurfaces = FakeSurfaces()

    private fun createStreamGraph(graphConfig: CameraGraph.Config): StreamGraphImpl =
        StreamGraphImpl(
            testCamera.metadata,
            graphConfig,
            mock(),
            mock(),
            MemoryEstimator.create(),
        )

    @After
    fun teardown() {
        mainLooper.idle()
        RobolectricCameras.clear()
        fakeSurfaces.close()
    }

    @Test
    fun provideSessionFactorySelectsImplementationBySdkAndOperatingMode() {
        val threads = FakeThreads.fromTestScope(TestScope())
        val streamConfig = CameraStream.Config.create(Size(640, 480), StreamFormat.YUV_420_888)
        val normalConfig =
            CameraGraph.Config(camera = testCamera.cameraId, streams = listOf(streamConfig))
        val streamGraph = createStreamGraph(normalConfig)
        val highSpeedFactory = AndroidHighSpeedSessionFactory(streamGraph, threads)
        val androidNFactory = AndroidNSessionFactory(threads, streamGraph, normalConfig)

        fun provide(config: CameraGraph.Config): CaptureSessionFactory =
            Camera2CaptureSessionsModule.provideSessionFactory(
                highSpeedProvider = { highSpeedFactory },
                androidNProvider = { androidNFactory },
                androidPProvider = {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        AndroidPSessionFactory(threads, config, streamGraph)
                    } else {
                        error(
                            "Unexpected AndroidPSessionFactory request on API ${Build.VERSION.SDK_INT}"
                        )
                    }
                },
                androidExtensionProvider = {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        AndroidExtensionSessionFactory(
                            threads,
                            config,
                            streamGraph,
                            FakeCamera2MetadataProvider(
                                mapOf(testCamera.cameraId to testCamera.metadata)
                            ),
                            StrictMode(true),
                        )
                    } else {
                        error(
                            "Unexpected AndroidExtensionSessionFactory request on API ${Build.VERSION.SDK_INT}"
                        )
                    }
                },
                graphConfig = config,
            )

        val normalFactory = provide(normalConfig)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            assertThat(normalFactory).isInstanceOf(AndroidPSessionFactory::class.java)
        } else {
            assertThat(normalFactory).isSameInstanceAs(androidNFactory)
        }

        val highSpeedConfig =
            CameraGraph.Config(
                camera = testCamera.cameraId,
                streams = listOf(streamConfig),
                sessionMode = CameraGraph.OperatingMode.HIGH_SPEED,
            )
        val highSpeedResult = provide(highSpeedConfig)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            assertThat(highSpeedResult).isInstanceOf(AndroidPSessionFactory::class.java)
        } else {
            assertThat(highSpeedResult).isSameInstanceAs(highSpeedFactory)
        }

        val extensionConfig =
            CameraGraph.Config(
                camera = testCamera.cameraId,
                streams = listOf(streamConfig),
                sessionMode = CameraGraph.OperatingMode.EXTENSION,
            )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            assertThat(provide(extensionConfig))
                .isInstanceOf(AndroidExtensionSessionFactory::class.java)
        } else {
            assertThrows<IllegalStateException> { provide(extensionConfig) }
        }
    }

    @Test
    // Robolectric doesn't stub out older create capture session methods pre-P.
    @Config(minSdk = Build.VERSION_CODES.P)
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.P)
    fun createCameraCaptureSession() = runTest {
        val cameraStreamConfig =
            CameraStream.Config.create(Size(640, 480), StreamFormat.YUV_420_888)
        val graphConfig =
            CameraGraph.Config(camera = testCamera.cameraId, streams = listOf(cameraStreamConfig))
        val streamGraph = createStreamGraph(graphConfig)
        val threads = FakeThreads.fromTestScope(this)
        val sessionFactory = AndroidPSessionFactory(threads, graphConfig, streamGraph)
        val stream1 = streamGraph[cameraStreamConfig]!!
        val stream1Output = stream1.outputs.first()

        val surface = fakeSurfaces.createFakeSurface(stream1Output.size)

        val result =
            sessionFactory.create(
                AndroidCameraDevice(
                    testCamera.metadata,
                    testCamera.cameraDevice,
                    testCamera.cameraId,
                    cameraErrorListener,
                    threads = threads,
                ),
                mapOf(stream1.id to surface),
                captureSessionState =
                    CaptureSessionState(
                        FakeGraphProcessor(),
                        sessionFactory,
                        object : Camera2CaptureSequenceProcessorFactory {
                            override fun create(
                                session: CameraCaptureSessionWrapper,
                                streamToSurfaceMap: Map<StreamId, Surface>,
                                outputToSurfaceMap: Map<OutputId, Surface>,
                            ): CaptureSequenceProcessor<Request, FakeCaptureSequence> =
                                FakeCaptureSequenceProcessor()
                        },
                        CameraSurfaceManager(),
                        SystemTimeSource(),
                        CameraGraph.Flags(
                            finalizeSessionOnCloseBehavior = FinalizeSessionOnCloseBehavior.OFF,
                            closeCaptureSessionOnDisconnect = false,
                        ),
                        concurrentSessionSequencer = null,
                        streamGraph,
                        StrictMode(true),
                        threads,
                        this,
                    ),
            )

        assertThat(result).isInstanceOf(CaptureSessionFactory.Result.Success::class.java)
        val pendingOutputs = (result as CaptureSessionFactory.Result.Success).deferred
        assertThat(pendingOutputs).isNotNull()
        assertThat(pendingOutputs).isEmpty()
    }

    @Test
    @Config(minSdk = Build.VERSION_CODES.P)
    fun buildOutputConfigurationsWithPartiallyAvailableSharedDeferrableStream() {
        val sharedOutputConfig =
            OutputStream.Config.create(
                size = Size(640, 480),
                format = StreamFormat.UNKNOWN,
                outputType = OutputStream.OutputType.SURFACE_VIEW,
            )
        val streamConfig1 = CameraStream.Config.create(sharedOutputConfig)
        val streamConfig2 = CameraStream.Config.create(sharedOutputConfig)
        val graphConfig =
            CameraGraph.Config(
                camera = testCamera.cameraId,
                streams = listOf(streamConfig1, streamConfig2),
            )
        val streamGraph =
            StreamGraphImpl(
                testCamera.metadata,
                graphConfig,
                mock(),
                mock(),
                MemoryEstimator.create(),
            )
        val stream1 = checkNotNull(streamGraph[streamConfig1])
        val stream2 = checkNotNull(streamGraph[streamConfig2])

        val surface1 = fakeSurfaces.createFakeSurface(Size(640, 480))

        val outputs =
            buildOutputConfigurations(graphConfig, streamGraph, mapOf(stream1.id to surface1))

        assertThat(outputs.all).hasSize(1)
        assertThat(outputs.all.single().surface).isEqualTo(surface1)
        assertThat(outputs.all.single().surfaces).containsExactly(surface1)
        assertThat(outputs.deferred.keys).containsExactly(stream2.id)
        assertThat(outputs.outputSurfaceMap).containsExactly(stream1.outputs.single().id, surface1)
    }

    @Test
    @Config(minSdk = Build.VERSION_CODES.P)
    fun buildOutputConfigurationsWithFullyMissingSharedDeferrableStream() {
        val sharedOutputConfig =
            OutputStream.Config.create(
                size = Size(640, 480),
                format = StreamFormat.UNKNOWN,
                outputType = OutputStream.OutputType.SURFACE_VIEW,
            )
        val streamConfig1 = CameraStream.Config.create(sharedOutputConfig)
        val streamConfig2 = CameraStream.Config.create(sharedOutputConfig)
        val graphConfig =
            CameraGraph.Config(
                camera = testCamera.cameraId,
                streams = listOf(streamConfig1, streamConfig2),
            )
        val streamGraph =
            StreamGraphImpl(
                testCamera.metadata,
                graphConfig,
                mock(),
                mock(),
                MemoryEstimator.create(),
            )
        val stream1 = checkNotNull(streamGraph[streamConfig1])
        val stream2 = checkNotNull(streamGraph[streamConfig2])

        val outputs = buildOutputConfigurations(graphConfig, streamGraph, emptyMap())

        assertThat(outputs.all).hasSize(1)
        assertThat(outputs.all.single().surface).isNull()
        assertThat(outputs.all.single().surfaces).isEmpty()
        assertThat(outputs.deferred.keys).containsExactly(stream1.id, stream2.id)
        assertThat(outputs.outputSurfaceMap).isEmpty()
    }

    @Test
    @Config(minSdk = Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    fun androidOutputConfiguration_create_withUseReadoutTimestamp_enablesReadoutTimestampOnApi34() {
        val surface = fakeSurfaces.createFakeSurface(Size(640, 480))

        val enabledWrapper = AndroidOutputConfiguration.create(surface, useReadoutTimestamp = true)
        assertThat(enabledWrapper).isNotNull()
        val enabledConfig = enabledWrapper!!.unwrapAs(OutputConfiguration::class.java)
        assertThat(enabledConfig).isNotNull()
        assertThat(Api34Compat.isReadoutTimestampEnabled(enabledConfig!!)).isTrue()
    }

    @Test
    @Config(maxSdk = Build.VERSION_CODES.TIRAMISU)
    fun androidOutputConfiguration_create_withUseReadoutTimestamp_preApi34_throwsIfNotNull() {
        val surface = fakeSurfaces.createFakeSurface(Size(640, 480))

        assertThat(AndroidOutputConfiguration.create(surface, useReadoutTimestamp = null))
            .isNotNull()
        assertThrows<IllegalStateException> {
            AndroidOutputConfiguration.create(surface, useReadoutTimestamp = false)
        }
        assertThrows<IllegalStateException> {
            AndroidOutputConfiguration.create(surface, useReadoutTimestamp = true)
        }
    }

    @Test
    @Config(minSdk = Build.VERSION_CODES.VANILLA_ICE_CREAM)
    fun androidOutputConfiguration_create_mediaOutputsApi35AndAbove_succeeds() {
        val mediaCodecWrapper =
            AndroidOutputConfiguration.create(
                surface = null,
                size = Size(640, 480),
                outputType = OutputStream.OutputType.MEDIA_CODEC,
            )
        assertThat(mediaCodecWrapper).isNotNull()
        assertThat(mediaCodecWrapper!!.unwrapAs(OutputConfiguration::class.java)).isNotNull()
        assertThat(mediaCodecWrapper.surface).isNull()
        assertThat(mediaCodecWrapper.surfaces).isEmpty()

        val mediaRecorderWrapper =
            AndroidOutputConfiguration.create(
                surface = null,
                size = Size(640, 480),
                outputType = OutputStream.OutputType.MEDIA_RECORDER,
            )
        assertThat(mediaRecorderWrapper).isNotNull()
        assertThat(mediaRecorderWrapper!!.unwrapAs(OutputConfiguration::class.java)).isNotNull()
        assertThat(mediaRecorderWrapper.surface).isNull()
        assertThat(mediaRecorderWrapper.surfaces).isEmpty()
    }

    @Test
    @Config(minSdk = Build.VERSION_CODES.O, maxSdk = Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    fun androidOutputConfiguration_create_mediaOutputsBeforeApi35_throwsIllegalArgumentException() {
        assertThrows<IllegalArgumentException> {
            AndroidOutputConfiguration.create(
                surface = null,
                size = Size(640, 480),
                outputType = OutputStream.OutputType.MEDIA_CODEC,
            )
        }
        assertThrows<IllegalArgumentException> {
            AndroidOutputConfiguration.create(
                surface = null,
                size = Size(640, 480),
                outputType = OutputStream.OutputType.MEDIA_RECORDER,
            )
        }
    }

    @Test
    @Config(minSdk = Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    fun buildOutputConfigurations_wiresUseReadoutTimestamp() {
        val surface1 = fakeSurfaces.createFakeSurface(Size(640, 480))
        val surface2 = fakeSurfaces.createFakeSurface(Size(640, 480))

        val streamWithReadout =
            CameraStream.Config.create(
                Size(640, 480),
                StreamFormat.YUV_420_888,
                useReadoutTimestamp = true,
            )
        val streamWithoutReadout =
            CameraStream.Config.create(
                Size(640, 480),
                StreamFormat.YUV_420_888,
                useReadoutTimestamp = false,
            )
        val deferredStreamWithReadout =
            CameraStream.Config.create(
                Size(640, 480),
                StreamFormat.PRIVATE,
                outputType = OutputStream.OutputType.SURFACE_TEXTURE,
                useReadoutTimestamp = true,
            )

        val customGraphConfig =
            CameraGraph.Config(
                camera = testCamera.cameraId,
                streams =
                    listOf(streamWithReadout, streamWithoutReadout, deferredStreamWithReadout),
            )

        val streamMap = createStreamGraph(customGraphConfig)
        val s1 = streamMap[streamWithReadout]!!
        val s2 = streamMap[streamWithoutReadout]!!
        val s3 = streamMap[deferredStreamWithReadout]!!

        val outputConfigurations =
            buildOutputConfigurations(
                customGraphConfig,
                streamMap,
                mapOf(s1.id to surface1, s2.id to surface2),
            )

        assertThat(outputConfigurations.all).hasSize(3)
        assertThat(outputConfigurations.deferred).containsKey(s3.id)

        val deferredConfig =
            outputConfigurations.deferred[s3.id]!!.unwrapAs(OutputConfiguration::class.java)!!
        val surfaceToConfig =
            outputConfigurations.all.associateBy {
                it.unwrapAs(OutputConfiguration::class.java)!!.surface
            }

        assertThat(
                Api34Compat.isReadoutTimestampEnabled(
                    surfaceToConfig[surface1]!!.unwrapAs(OutputConfiguration::class.java)!!
                )
            )
            .isTrue()
        assertThat(
                Api34Compat.isReadoutTimestampEnabled(
                    surfaceToConfig[surface2]!!.unwrapAs(OutputConfiguration::class.java)!!
                )
            )
            .isFalse()
        assertThat(Api34Compat.isReadoutTimestampEnabled(deferredConfig)).isTrue()
    }
}
