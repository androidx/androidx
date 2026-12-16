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
@file:Suppress("DEPRECATION")

package androidx.camera.camera2.impl

import android.content.Context
import android.content.ContextWrapper
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraCharacteristics.REQUEST_AVAILABLE_DYNAMIC_RANGE_PROFILES
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraDevice.TEMPLATE_MANUAL
import android.hardware.camera2.CameraDevice.TEMPLATE_PREVIEW
import android.hardware.camera2.CameraDevice.TEMPLATE_RECORD
import android.hardware.camera2.CameraDevice.TEMPLATE_STILL_CAPTURE
import android.hardware.camera2.CameraExtensionCharacteristics
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CameraMetadata.CONTROL_AE_MODE_ON_LOW_LIGHT_BOOST_BRIGHTNESS_PRIORITY
import android.hardware.camera2.CameraMetadata.CONTROL_CAPTURE_INTENT_PREVIEW
import android.hardware.camera2.CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_DYNAMIC_RANGE_TEN_BIT
import android.hardware.camera2.CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE
import android.hardware.camera2.CaptureRequest.CONTROL_CAPTURE_INTENT
import android.hardware.camera2.params.DynamicRangeProfiles
import android.hardware.camera2.params.SessionConfiguration.SESSION_HIGH_SPEED
import android.media.MediaCodec
import android.os.Build
import android.util.Range
import android.util.Size
import android.view.Display
import android.view.Surface
import androidx.camera.camera2.adapter.CameraCoordinatorAdapter
import androidx.camera.camera2.adapter.CameraInternalAdapter
import androidx.camera.camera2.adapter.CameraSessionLifecycleAdapter
import androidx.camera.camera2.adapter.CameraStateAdapter
import androidx.camera.camera2.adapter.CameraUseCaseAdapter
import androidx.camera.camera2.adapter.CaptureConfigAdapter
import androidx.camera.camera2.adapter.GraphStateToCameraStateAdapter
import androidx.camera.camera2.adapter.RobolectricCameraPipeTestRunner
import androidx.camera.camera2.adapter.SessionConfigAdapter
import androidx.camera.camera2.adapter.SupportedSurfaceCombination
import androidx.camera.camera2.adapter.TestDeferrableSurface
import androidx.camera.camera2.adapter.ZslControl
import androidx.camera.camera2.adapter.ZslControlNoOpImpl
import androidx.camera.camera2.compat.StreamConfigurationMapCompat
import androidx.camera.camera2.compat.quirk.CameraQuirks
import androidx.camera.camera2.compat.quirk.CaptureIntentPreviewQuirk
import androidx.camera.camera2.compat.workaround.ExtraSupportedSurfaceCombinationsContainer
import androidx.camera.camera2.compat.workaround.NoOpAutoFlashAEModeDisabler
import androidx.camera.camera2.compat.workaround.NoOpTemplateParamsOverride
import androidx.camera.camera2.compat.workaround.TemplateParamsOverride
import androidx.camera.camera2.compat.workaround.TemplateParamsQuirkOverride
import androidx.camera.camera2.config.CameraConfig
import androidx.camera.camera2.config.UseCaseCameraComponent
import androidx.camera.camera2.config.UseCaseCameraConfig
import androidx.camera.camera2.config.UseCaseCameraContext
import androidx.camera.camera2.interop.Camera2CameraControl
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.camera2.interop.camera2Interop
import androidx.camera.camera2.interop.setCamera2CaptureRequestConfigurator
import androidx.camera.camera2.pipe.CameraBackendId
import androidx.camera.camera2.pipe.CameraDevices
import androidx.camera.camera2.pipe.CameraGraph
import androidx.camera.camera2.pipe.CameraGraph.OperatingMode.Companion.EXTENSION
import androidx.camera.camera2.pipe.CameraGraph.OperatingMode.Companion.HIGH_SPEED
import androidx.camera.camera2.pipe.CameraGraph.OperatingMode.Companion.NORMAL
import androidx.camera.camera2.pipe.CameraInterop
import androidx.camera.camera2.pipe.CameraPipe
import androidx.camera.camera2.pipe.GraphState
import androidx.camera.camera2.pipe.OutputStream.DynamicRangeProfile
import androidx.camera.camera2.pipe.Request
import androidx.camera.camera2.pipe.RequestMetadata
import androidx.camera.camera2.pipe.RequestTemplate
import androidx.camera.camera2.pipe.StreamId
import androidx.camera.camera2.pipe.compat.CameraPipeKeys
import androidx.camera.camera2.pipe.testing.FakeCameraDevices
import androidx.camera.camera2.pipe.testing.FakeCameraMetadata
import androidx.camera.camera2.pipe.testing.FakeRequestMetadata
import androidx.camera.camera2.pipe.testing.HighEndDeviceTemplate
import androidx.camera.camera2.testing.FakeCamera2CameraControlCompat
import androidx.camera.camera2.testing.FakeCameraGraph
import androidx.camera.camera2.testing.FakeCameraInfoAdapterCreator
import androidx.camera.camera2.testing.FakeCameraProperties
import androidx.camera.camera2.testing.FakeCapturePipeline
import androidx.camera.camera2.testing.FakeUseCaseCameraComponentBuilder
import androidx.camera.camera2.testing.FakeUseCaseCameraRequestControl
import androidx.camera.camera2.testing.FakeUseCaseSurfaceManager
import androidx.camera.camera2.testing.TestShadowWindowManager
import androidx.camera.common.CameraFrameNumber
import androidx.camera.common.CameraId
import androidx.camera.core.CameraEffect
import androidx.camera.core.CameraState
import androidx.camera.core.CameraXConfig
import androidx.camera.core.CompositionSettings
import androidx.camera.core.DynamicRange
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.Preview
import androidx.camera.core.UseCase
import androidx.camera.core.featuregroup.impl.FeatureCombinationQuery
import androidx.camera.core.impl.AdapterCameraInfo
import androidx.camera.core.impl.CameraConfigs
import androidx.camera.core.impl.CameraExtensionMode
import androidx.camera.core.impl.CaptureConfig
import androidx.camera.core.impl.DeferrableSurface
import androidx.camera.core.impl.ImageFormatConstants
import androidx.camera.core.impl.ImmediateSurface
import androidx.camera.core.impl.Quirks
import androidx.camera.core.impl.SessionConfig
import androidx.camera.core.impl.StreamSpec
import androidx.camera.core.impl.UseCaseConfig
import androidx.camera.core.impl.UseCaseConfigFactory
import androidx.camera.core.impl.stabilization.StabilizationMode
import androidx.camera.core.impl.utils.executor.CameraXExecutors
import androidx.camera.core.internal.StreamSpecsCalculatorImpl
import androidx.camera.core.processing.DefaultSurfaceProcessor
import androidx.camera.core.streamsharing.StreamSharing
import androidx.camera.testing.fakes.FakeCamera
import androidx.camera.testing.fakes.FakeCameraControl
import androidx.camera.testing.fakes.FakeCameraInfoInternal
import androidx.camera.testing.impl.GarbageCollectionUtil
import androidx.camera.testing.impl.SurfaceTextureProvider
import androidx.camera.testing.impl.fakes.FakeCameraCoordinator
import androidx.camera.testing.impl.fakes.FakeCameraDeviceSurfaceManager
import androidx.camera.testing.impl.fakes.FakeEncoderProfilesProvider
import androidx.camera.testing.impl.fakes.FakeSurfaceProcessorInternal
import androidx.camera.testing.impl.fakes.FakeUseCase
import androidx.camera.testing.impl.fakes.FakeUseCaseConfig
import androidx.test.core.app.ApplicationProvider
import androidx.testutils.assertThrows
import com.google.common.truth.Truth.assertThat
import java.lang.ref.WeakReference
import javax.inject.Provider
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.robolectric.annotation.Config
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowCameraCharacteristics
import org.robolectric.shadows.ShadowCameraManager
import org.robolectric.shadows.ShadowDisplayManager
import org.robolectric.shadows.ShadowLooper
import org.robolectric.shadows.StreamConfigurationMapBuilder

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricCameraPipeTestRunner::class)
@Config(sdk = [Config.ALL_SDKS])
class UseCaseManagerTest {
    private val supportedSizes = arrayOf(Size(640, 480))
    private val streamConfigurationMap =
        StreamConfigurationMapBuilder.newBuilder()
            .apply { supportedSizes.forEach(::addOutputSize) }
            .build()
    private val adaptersToDetach =
        mutableListOf<androidx.camera.core.internal.CameraUseCaseAdapter>()
    private val surfaceProcessorsToCleanUp = mutableListOf<FakeSurfaceProcessorInternal>()
    private val testSurfacesToClose = mutableListOf<DeferrableSurface>()
    private val useCaseManagerList = mutableListOf<UseCaseManager>()
    private val useCaseList = mutableListOf<UseCase>()
    private lateinit var useCaseThreads: UseCaseThreads
    private lateinit var lowLightBoostControl: LowLightBoostControl

    @After
    fun tearDown() = runBlocking {
        adaptersToDetach.forEach { it.removeAllUseCases() }
        surfaceProcessorsToCleanUp.forEach { it.cleanUp() }
        testSurfacesToClose.forEach { it.close() }
        useCaseManagerList.forEach { it.close() }
        useCaseList.forEach { it.onUnbind() }
        DisplayInfoManager.releaseInstance()

        // Drains the main looper's queue to ensure all CameraStateAdapter updates are processed.
        ShadowLooper.idleMainLooper()
    }

    @Test
    fun enabledUseCasesEmpty_whenUseCaseAttachedOnly() = runTest {
        // Arrange
        initializeUseCaseThreads(this)
        val useCaseManager = createUseCaseManager()
        val useCase = createPreview()

        // Act
        useCaseManager.attach(listOf(useCase))

        // Assert
        val enabledUseCases = useCaseManager.getRunningUseCasesForTest()
        assertThat(enabledUseCases).isEmpty()
    }

    @Test
    fun enabledUseCasesNotEmpty_whenUseCaseEnabled() = runTest {
        // Arrange
        initializeUseCaseThreads(this)
        val useCaseManager = createUseCaseManager()
        val useCase = createPreview()
        useCaseManager.attach(listOf(useCase))

        // Act
        useCaseManager.activate(useCase)

        // Assert
        val enabledUseCases = useCaseManager.getRunningUseCasesForTest()
        assertThat(enabledUseCases).containsExactly(useCase)
    }

    @Test
    fun meteringRepeatingNotEnabled_whenPreviewEnabled() = runTest {
        // Arrange
        initializeUseCaseThreads(this)
        val useCaseManager = createUseCaseManager()
        val preview = createPreview()
        val imageCapture = createImageCapture()
        useCaseManager.attach(listOf(preview, imageCapture))

        // Act
        useCaseManager.activate(preview)
        useCaseManager.activate(imageCapture)

        // Assert
        val enabledUseCases = useCaseManager.getRunningUseCasesForTest()
        assertThat(enabledUseCases).containsExactly(preview, imageCapture)
    }

    @Test
    fun meteringRepeatingEnabled_whenPreviewEnabledWithNoSurfaceProvider() = runTest {
        // Arrange
        initializeUseCaseThreads(this)
        val useCaseManager = createUseCaseManager()
        val preview = createPreview(/* withSurfaceProvider= */ false)
        val imageCapture = createImageCapture()
        useCaseManager.attach(listOf(preview, imageCapture))

        // Act
        useCaseManager.activate(preview)
        useCaseManager.activate(imageCapture)

        // Assert
        val enabledUseCaseClasses =
            useCaseManager.getRunningUseCasesForTest().map { it::class.java }
        assertThat(enabledUseCaseClasses)
            .containsExactly(
                Preview::class.java,
                ImageCapture::class.java,
                MeteringRepeating::class.java,
            )
    }

    @Test
    fun meteringRepeatingNotEnabled_whenImageAnalysisAndPreviewWithNoSurfaceProvider() = runTest {
        // Arrange
        initializeUseCaseThreads(this)
        val useCaseManager = createUseCaseManager()
        val preview = createPreview(/* withSurfaceProvider= */ false)
        val imageAnalysis =
            ImageAnalysis.Builder().build().apply {
                setAnalyzer(useCaseThreads.backgroundExecutor) { image -> image.close() }
            }
        useCaseManager.attach(listOf(preview, imageAnalysis))

        // Act
        useCaseManager.activate(preview)
        useCaseManager.activate(imageAnalysis)

        // Assert
        val enabledUseCases = useCaseManager.getRunningUseCasesForTest()
        assertThat(enabledUseCases).containsExactly(preview, imageAnalysis)
    }

    @Test
    fun meteringRepeatingNotEnabled_whenOnlyPreviewWithNoSurfaceProvider() = runTest {
        // Arrange
        initializeUseCaseThreads(this)
        val useCaseManager = createUseCaseManager()
        val preview = createPreview(/* withSurfaceProvider= */ false)
        useCaseManager.attach(listOf(preview))

        // Act
        useCaseManager.activate(preview)

        // Assert
        val enabledUseCases = useCaseManager.getRunningUseCasesForTest()
        assertThat(enabledUseCases).containsExactly(preview)
    }

    @Test
    fun meteringRepeatingEnabled_whenOnlyImageCaptureEnabled() = runTest {
        // Arrange
        initializeUseCaseThreads(this)
        val useCaseManager = createUseCaseManager()
        val imageCapture = createImageCapture()
        useCaseManager.attach(listOf(imageCapture))

        // Act
        useCaseManager.activate(imageCapture)

        // Assert
        val enabledUseCaseClasses =
            useCaseManager.getRunningUseCasesForTest().map { it::class.java }
        assertThat(enabledUseCaseClasses)
            .containsExactly(ImageCapture::class.java, MeteringRepeating::class.java)
    }

    @Config(minSdk = Build.VERSION_CODES.S)
    @Test
    fun meteringRepeatingEnabled_withUltraHighResolutionImageCaptureOnly() = runTest {
        // Arrange
        initializeUseCaseThreads(this)
        val ultraHighSize = Size(8000, 6000)
        val defaultMap =
            StreamConfigurationMapBuilder.newBuilder()
                .apply {
                    addOutputSize(Size(640, 480))
                    addOutputSize(/* format= */ 0x21, Size(4000, 3000))
                }
                .build()
        val maxResMap =
            StreamConfigurationMapBuilder.newBuilder()
                // 0x21 is HAL_PIXEL_FORMAT_BLOB, which maps to ImageFormat.JPEG.
                .apply { addOutputSize(/* format= */ 0x21, ultraHighSize) }
                .build()
        val useCaseManager =
            createUseCaseManager(
                characteristicsMap =
                    mapOf(
                        CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP to defaultMap,
                        CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES to
                            intArrayOf(
                                CameraMetadata
                                    .REQUEST_AVAILABLE_CAPABILITIES_ULTRA_HIGH_RESOLUTION_SENSOR
                            ),
                        CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP_MAXIMUM_RESOLUTION to
                            maxResMap,
                    )
            )
        val imageCapture =
            ImageCapture.Builder()
                .setUltraHighResolutionSensorEnabled(true)
                .setCaptureOptionUnpacker(
                    CameraUseCaseAdapter.DefaultCaptureOptionsUnpacker.INSTANCE
                )
                .setSessionOptionUnpacker(CameraUseCaseAdapter.DefaultSessionOptionsUnpacker)
                .build()
                .apply {
                    bindToCamera(
                        FakeCamera("0"),
                        null,
                        null,
                        getDefaultConfig(
                            true,
                            CameraUseCaseAdapter(ApplicationProvider.getApplicationContext()),
                        ),
                    )
                    updateSuggestedStreamSpec(
                        StreamSpec.builder(ultraHighSize)
                            .setImplementationOptions(
                                Camera2ImplConfig.Builder()
                                    .addSensorPixelModeUsed(
                                        CameraMetadata.SENSOR_PIXEL_MODE_MAXIMUM_RESOLUTION
                                    )
                                    .build()
                            )
                            .build(),
                        null,
                    )
                    useCaseList.add(this)
                }

        // Act
        useCaseManager.attach(listOf(imageCapture))
        useCaseManager.activate(imageCapture)

        // Assert: MeteringRepeating must be added alongside the UHR ImageCapture stream.
        val enabledUseCaseClasses =
            useCaseManager.getRunningUseCasesForTest().map { it::class.java }
        assertThat(enabledUseCaseClasses)
            .containsExactly(ImageCapture::class.java, MeteringRepeating::class.java)
    }

    @Test
    fun meteringRepeatingDisabled_whenPreviewBecomesEnabled() = runTest {
        // Arrange
        initializeUseCaseThreads(this)
        val useCaseManager = createUseCaseManager()
        val imageCapture = createImageCapture()
        useCaseManager.attach(listOf(imageCapture))
        useCaseManager.activate(imageCapture)

        // Act
        val preview = createPreview()
        useCaseManager.attach(listOf(preview))
        useCaseManager.activate(preview)

        // Assert
        val activeUseCases = useCaseManager.getRunningUseCasesForTest()
        assertThat(activeUseCases).containsExactly(preview, imageCapture)
    }

    @Test
    fun meteringRepeatingEnabled_afterAllUseCasesButImageCaptureDisabled() = runTest {
        // Arrange
        initializeUseCaseThreads(this)
        val useCaseManager = createUseCaseManager()
        val preview = createPreview()
        val imageCapture = createImageCapture()
        useCaseManager.attach(listOf(preview, imageCapture))
        useCaseManager.activate(preview)
        useCaseManager.activate(imageCapture)

        // Act
        useCaseManager.detach(listOf(preview))

        // Assert
        val enabledUseCaseClasses =
            useCaseManager.getRunningUseCasesForTest().map { it::class.java }
        assertThat(enabledUseCaseClasses)
            .containsExactly(ImageCapture::class.java, MeteringRepeating::class.java)
    }

    @Test
    fun onlyOneUseCaseCameraBuilt_whenAllUseCasesButImageCaptureDisabled() = runTest {
        // Arrange
        initializeUseCaseThreads(this)
        val useCaseCameraBuilder = FakeUseCaseCameraComponentBuilder()
        val useCaseManager =
            createUseCaseManager(
                useCaseCameraComponentBuilderProvider =
                    Provider<UseCaseCameraComponent.Builder> { useCaseCameraBuilder }
            )

        val preview = createPreview()
        val imageCapture = createImageCapture()
        useCaseManager.attach(listOf(preview, imageCapture))
        useCaseManager.activate(preview)
        useCaseManager.activate(imageCapture)
        useCaseCameraBuilder.buildInvocationCount = 0

        // Act
        useCaseManager.detach(listOf(preview))

        // Assert
        assertThat(useCaseCameraBuilder.buildInvocationCount).isEqualTo(1)
    }

    @Test
    fun meteringRepeatingDisabled_whenAllUseCasesDisabled() = runTest {
        // Arrange
        initializeUseCaseThreads(this)
        val useCaseManager = createUseCaseManager()
        val imageCapture = createImageCapture()
        useCaseManager.attach(listOf(imageCapture))
        useCaseManager.activate(imageCapture)

        // Act
        useCaseManager.deactivate(imageCapture)

        // Assert
        val enabledUseCases = useCaseManager.getRunningUseCasesForTest()
        assertThat(enabledUseCases).isEmpty()
    }

    @Test
    fun onlyOneUseCaseCameraBuilt_whenAllUseCasesDisabled() = runTest {
        // Arrange
        initializeUseCaseThreads(this)
        val useCaseCameraBuilder = FakeUseCaseCameraComponentBuilder()
        val useCaseManager =
            createUseCaseManager(
                useCaseCameraComponentBuilderProvider =
                    Provider<UseCaseCameraComponent.Builder> { useCaseCameraBuilder }
            )

        val imageCapture = createImageCapture()
        useCaseManager.attach(listOf(imageCapture))
        useCaseManager.activate(imageCapture)
        useCaseCameraBuilder.buildInvocationCount = 0

        // Act
        useCaseManager.deactivate(imageCapture)

        // Assert
        assertThat(useCaseCameraBuilder.buildInvocationCount).isEqualTo(1)
    }

    @Test
    fun onSessionStartInvokedExactlyOnce_whenUseCaseAttachedAndMeteringRepeatingAdded() = runTest {
        // Arrange
        initializeUseCaseThreads(this)
        val useCaseManager = createUseCaseManager()
        val imageCapture = createImageCapture()
        val useCase = FakeUseCase().also { it.simulateActivation() }

        // Act
        useCaseManager.activate(imageCapture)
        useCaseManager.activate(useCase)
        useCaseManager.attach(listOf(imageCapture, useCase))

        // Assert
        assertThat(useCase.stateAttachedCount).isEqualTo(1)
    }

    @Test
    fun onSessionStopInvokedExactlyOnce_whenUseCaseAttachedAndMeteringRepeatingNotAdded() =
        runTest {
            // Arrange
            initializeUseCaseThreads(this)
            val useCaseManager = createUseCaseManager()
            val preview = createPreview()
            val useCase = FakeUseCase()

            // Act
            useCaseManager.activate(preview)
            useCaseManager.activate(useCase)
            useCaseManager.attach(listOf(preview, useCase))

            // Assert
            assertThat(useCase.stateAttachedCount).isEqualTo(1)
        }

    @Test
    fun controlsNotified_whenRunningUseCasesChanged() = runTest {
        // Arrange
        initializeUseCaseThreads(this)
        val fakeControl =
            object : UseCaseCameraControl, UseCaseManager.RunningUseCasesChangeListener {
                var runningUseCaseSet: Set<UseCase> = emptySet()

                override var requestControl: UseCaseCameraRequestControl?
                    get() = TODO("Not yet implemented")
                    set(_) {}

                override fun reset() {}

                override fun onRunningUseCasesChanged(runningUseCases: Set<UseCase>) {
                    runningUseCaseSet = runningUseCases
                }
            }

        val useCaseManager = createUseCaseManager(controls = setOf(fakeControl))
        val preview = createPreview()
        val useCase = FakeUseCase()

        // Act
        useCaseManager.activate(preview)
        useCaseManager.activate(useCase)
        useCaseManager.attach(listOf(preview, useCase))

        // Assert
        assertThat(fakeControl.runningUseCaseSet).isEqualTo(setOf(preview, useCase))
    }

    @Test
    fun close_detachesControlsFromClosedRequestControl() = runTest {
        // Arrange
        initializeUseCaseThreads(this)
        val fakeControl =
            object : UseCaseCameraControl {
                var resetCount = 0

                override var requestControl: UseCaseCameraRequestControl? = null

                override fun reset() {
                    resetCount++
                }
            }
        val useCaseManager = createUseCaseManager(controls = setOf(fakeControl))
        val preview = createPreview()
        useCaseManager.activate(preview)
        useCaseManager.attach(listOf(preview))
        assertThat(fakeControl.requestControl).isNotNull()

        // Act
        useCaseManager.close()

        // Assert. The @CameraScope control must not keep the closed request control alive.
        assertThat(fakeControl.requestControl).isNull()
        assertThat(fakeControl.resetCount).isEqualTo(1)
    }

    @Test
    fun createCameraGraphConfig_propagateUseCaseConfigToGraphConfig() = runTest {
        // Arrange
        initializeUseCaseThreads(this)
        val useCaseManager = createUseCaseManager()
        val fakeUseCase =
            FakeUseCase().apply {
                updateSessionConfigForTesting(
                    SessionConfig.Builder()
                        .setSessionType(SESSION_HIGH_SPEED)
                        .setTemplateType(TEMPLATE_RECORD)
                        .setImplementationOptions(
                            Camera2ImplConfig.Builder()
                                .setCaptureRequestOption(
                                    CONTROL_CAPTURE_INTENT,
                                    CONTROL_CAPTURE_INTENT_PREVIEW,
                                )
                                .build()
                        )
                        .build()
                )
            }
        val sessionConfigAdapter = SessionConfigAdapter(setOf(fakeUseCase))

        // Act
        val graphConfig =
            useCaseManager.createUseCaseCameraConfig(sessionConfigAdapter, null).cameraGraphConfig

        // Assert
        assertThat(graphConfig.sessionMode).isEqualTo(HIGH_SPEED)
        assertThat(graphConfig.sessionTemplate).isEqualTo(RequestTemplate(TEMPLATE_RECORD))
        assertThat(graphConfig.sessionParameters)
            .isEqualTo(mapOf(CONTROL_CAPTURE_INTENT to CONTROL_CAPTURE_INTENT_PREVIEW))
    }

    @Test
    fun createCameraGraphConfig_propagatesSessionConfigInteropToGraphConfig() = runTest {
        // Arrange
        initializeUseCaseThreads(this)
        val useCaseManager = createUseCaseManager()
        val fakeUseCase = FakeUseCase()

        val testSurface = TestDeferrableSurface()
        val sessionConfigBuilder = SessionConfig.Builder()
        sessionConfigBuilder.addSurface(testSurface)
        sessionConfigBuilder.setTemplateType(TEMPLATE_PREVIEW)
        sessionConfigBuilder.setSessionType(SESSION_HIGH_SPEED)

        val mutableConfig = androidx.camera.core.impl.MutableOptionsBundle.create()
        val opt =
            androidx.camera.core.impl.Config.Option.create<Any>(
                "camera2.sessionParameter.option." +
                    android.hardware.camera2.CaptureRequest.CONTROL_EFFECT_MODE.name,
                Any::class.java,
                android.hardware.camera2.CaptureRequest.CONTROL_EFFECT_MODE,
            )
        mutableConfig.insertOption(
            opt,
            androidx.camera.core.impl.Config.OptionPriority.ALWAYS_OVERRIDE,
            android.hardware.camera2.CaptureRequest.CONTROL_EFFECT_MODE_MONO,
        )
        mutableConfig.insertOption(Camera2ImplConfig.SESSION_COLOR_SPACE_OPTION, 0)
        sessionConfigBuilder.addImplementationOptions(mutableConfig)

        val sessionConfig = sessionConfigBuilder.build()
        fakeUseCase.updateSessionConfigForTesting(sessionConfig)
        val sessionConfigAdapter = SessionConfigAdapter(setOf(fakeUseCase))

        // Act
        val graphConfig =
            useCaseManager.createUseCaseCameraConfig(sessionConfigAdapter, null).cameraGraphConfig

        // Assert
        assertThat(graphConfig.sessionMode)
            .isEqualTo(androidx.camera.camera2.pipe.CameraGraph.OperatingMode.HIGH_SPEED)
        assertThat(
                graphConfig.sessionParameters[
                        android.hardware.camera2.CaptureRequest.CONTROL_EFFECT_MODE]
            )
            .isEqualTo(android.hardware.camera2.CaptureRequest.CONTROL_EFFECT_MODE_MONO)
        if (android.os.Build.VERSION.SDK_INT >= 34) {
            assertThat(graphConfig.sessionColorSpace)
                .isEqualTo(androidx.camera.camera2.pipe.CameraColorSpace.SRGB)
        }
        testSurface.close()
    }

    @Config(minSdk = 34)
    @Test
    fun createCameraGraphConfig_withoutColorSpaceCapability_leavesSessionColorSpaceNull() =
        runTest {
            initializeUseCaseThreads(this)
            val useCaseManager = createUseCaseManager()
            val previewDeferrableSurface = createTestDeferrableSurface(Preview::class.java)
            try {
                val outputConfig =
                    SessionConfig.OutputConfig.builder(previewDeferrableSurface).build()
                val fakeUseCase =
                    FakeUseCase().apply {
                        updateSessionConfigForTesting(
                            SessionConfig.Builder()
                                .setTemplateType(TEMPLATE_PREVIEW)
                                .addOutputConfig(outputConfig)
                                .setColorSpace(androidx.camera.core.ColorSpace.DISPLAY_P3)
                                .build()
                        )
                    }
                val sessionConfigAdapter = SessionConfigAdapter(setOf(fakeUseCase))

                val graphConfig =
                    useCaseManager
                        .createUseCaseCameraConfig(sessionConfigAdapter, null)
                        .cameraGraphConfig

                assertThat(graphConfig.sessionColorSpace).isNull()
            } finally {
                previewDeferrableSurface.close()
            }
        }

    @Config(minSdk = 34)
    @Test
    fun createCameraGraphConfig_withColorSpaceCapability_propagatesSessionColorSpace() = runTest {
        initializeUseCaseThreads(this)
        val useCaseManager = createColorSpaceCapableUseCaseManager()
        val previewDeferrableSurface = createTestDeferrableSurface(Preview::class.java)
        try {
            val outputConfig = SessionConfig.OutputConfig.builder(previewDeferrableSurface).build()
            val fakeUseCase =
                FakeUseCase().apply {
                    updateSessionConfigForTesting(
                        SessionConfig.Builder()
                            .setTemplateType(TEMPLATE_PREVIEW)
                            .addOutputConfig(outputConfig)
                            .setColorSpace(androidx.camera.core.ColorSpace.DISPLAY_P3)
                            .build()
                    )
                }
            val sessionConfigAdapter = SessionConfigAdapter(setOf(fakeUseCase))

            val graphConfig =
                useCaseManager
                    .createUseCaseCameraConfig(sessionConfigAdapter, null)
                    .cameraGraphConfig

            assertThat(graphConfig.sessionColorSpace)
                .isEqualTo(androidx.camera.camera2.pipe.CameraColorSpace.DISPLAY_P3)
        } finally {
            previewDeferrableSurface.close()
        }
    }

    @Config(minSdk = 34)
    @Test
    fun createCameraGraphConfig_camera2InteropColorSpace_overridesSessionColorSpace() = runTest {
        initializeUseCaseThreads(this)
        val useCaseManager = createColorSpaceCapableUseCaseManager()
        val previewDeferrableSurface = createTestDeferrableSurface(Preview::class.java)
        try {
            val outputConfig = SessionConfig.OutputConfig.builder(previewDeferrableSurface).build()
            val interopOptions =
                androidx.camera.core.impl.MutableOptionsBundle.create().apply {
                    insertOption(
                        Camera2ImplConfig.SESSION_COLOR_SPACE_OPTION,
                        androidx.camera.core.ColorSpace.SRGB.namedOrdinal,
                    )
                }
            val fakeUseCase =
                FakeUseCase().apply {
                    updateSessionConfigForTesting(
                        SessionConfig.Builder()
                            .setTemplateType(TEMPLATE_PREVIEW)
                            .addOutputConfig(outputConfig)
                            .setColorSpace(androidx.camera.core.ColorSpace.DISPLAY_P3)
                            .addImplementationOptions(interopOptions)
                            .build()
                    )
                }
            val sessionConfigAdapter = SessionConfigAdapter(setOf(fakeUseCase))

            val graphConfig =
                useCaseManager
                    .createUseCaseCameraConfig(sessionConfigAdapter, null)
                    .cameraGraphConfig

            assertThat(graphConfig.sessionColorSpace)
                .isEqualTo(androidx.camera.camera2.pipe.CameraColorSpace.SRGB)
        } finally {
            previewDeferrableSurface.close()
        }
    }

    @Config(minSdk = 34)
    @Test
    fun createCameraGraphConfig_withUnspecifiedColorSpace_leavesSessionColorSpaceNull() = runTest {
        initializeUseCaseThreads(this)
        val useCaseManager = createColorSpaceCapableUseCaseManager()
        val previewDeferrableSurface = createTestDeferrableSurface(Preview::class.java)
        try {
            val outputConfig = SessionConfig.OutputConfig.builder(previewDeferrableSurface).build()
            val fakeUseCase =
                FakeUseCase().apply {
                    updateSessionConfigForTesting(
                        SessionConfig.Builder()
                            .setTemplateType(TEMPLATE_PREVIEW)
                            .addOutputConfig(outputConfig)
                            .setColorSpace(androidx.camera.core.ColorSpace.UNSPECIFIED)
                            .build()
                    )
                }
            val sessionConfigAdapter = SessionConfigAdapter(setOf(fakeUseCase))

            val graphConfig =
                useCaseManager
                    .createUseCaseCameraConfig(sessionConfigAdapter, null)
                    .cameraGraphConfig

            assertThat(graphConfig.sessionColorSpace).isNull()
        } finally {
            previewDeferrableSurface.close()
        }
    }

    @Config(maxSdk = Build.VERSION_CODES.TIRAMISU)
    @Test
    fun createCameraGraphConfig_belowApi34_leavesSessionColorSpaceNull() = runTest {
        initializeUseCaseThreads(this)
        val useCaseManager = createColorSpaceCapableUseCaseManager()
        val previewDeferrableSurface = createTestDeferrableSurface(Preview::class.java)
        try {
            val outputConfig = SessionConfig.OutputConfig.builder(previewDeferrableSurface).build()
            val fakeUseCase =
                FakeUseCase().apply {
                    updateSessionConfigForTesting(
                        SessionConfig.Builder()
                            .setTemplateType(TEMPLATE_PREVIEW)
                            .addOutputConfig(outputConfig)
                            .setColorSpace(androidx.camera.core.ColorSpace.DISPLAY_P3)
                            .build()
                    )
                }
            val sessionConfigAdapter = SessionConfigAdapter(setOf(fakeUseCase))

            val graphConfig =
                useCaseManager
                    .createUseCaseCameraConfig(sessionConfigAdapter, null)
                    .cameraGraphConfig

            assertThat(graphConfig.sessionColorSpace).isNull()
        } finally {
            previewDeferrableSurface.close()
        }
    }

    private fun createColorSpaceCapableUseCaseManager(): UseCaseManager =
        createUseCaseManager(
            characteristicsMap =
                mapOf(
                    CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP to streamConfigurationMap,
                    CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES to
                        intArrayOf(
                            CameraCharacteristics
                                .REQUEST_AVAILABLE_CAPABILITIES_COLOR_SPACE_PROFILES
                        ),
                )
        )

    @Config(maxSdk = 32)
    @Test
    fun createCameraGraphConfig_underTiramisu_notSetDynamicRangeToGraphConfig() = runTest {
        // Arrange
        initializeUseCaseThreads(this)
        val useCaseManager = createUseCaseManager()
        val previewDeferrableSurface = createTestDeferrableSurface(Preview::class.java)
        val outputConfig =
            SessionConfig.OutputConfig.builder(previewDeferrableSurface)
                .setDynamicRange(DynamicRange.SDR)
                .build()
        val fakeUseCase =
            FakeUseCase().apply {
                updateSessionConfigForTesting(
                    SessionConfig.Builder()
                        .setTemplateType(TEMPLATE_PREVIEW)
                        .addOutputConfig(outputConfig)
                        .build()
                )
            }
        val sessionConfigAdapter = SessionConfigAdapter(setOf(fakeUseCase))

        // Act
        val graphConfig =
            useCaseManager.createUseCaseCameraConfig(sessionConfigAdapter, null).cameraGraphConfig

        // Assert
        assertThat(graphConfig.streams.size).isEqualTo(1)
        val streamConfig = graphConfig.streams[0]
        assertThat(streamConfig.outputs.size).isEqualTo(1)
        val dynamicRangeProfile = streamConfig.outputs[0].dynamicRangeProfile
        assertThat(dynamicRangeProfile).isEqualTo(null)
    }

    @Config(minSdk = 33)
    @Test
    fun createCameraGraphConfig_propagateDynamicRangeSdrToGraphConfig() = runTest {
        // Arrange
        initializeUseCaseThreads(this)
        val useCaseManager = createUseCaseManager()
        val previewDeferrableSurface = createTestDeferrableSurface(Preview::class.java)
        val outputConfig =
            SessionConfig.OutputConfig.builder(previewDeferrableSurface)
                .setDynamicRange(DynamicRange.SDR)
                .build()
        val fakeUseCase =
            FakeUseCase().apply {
                updateSessionConfigForTesting(
                    SessionConfig.Builder()
                        .setTemplateType(TEMPLATE_PREVIEW)
                        .addOutputConfig(outputConfig)
                        .build()
                )
            }
        val sessionConfigAdapter = SessionConfigAdapter(setOf(fakeUseCase))

        // Act
        val graphConfig =
            useCaseManager.createUseCaseCameraConfig(sessionConfigAdapter, null).cameraGraphConfig

        // Assert
        assertThat(graphConfig.streams.size).isEqualTo(1)
        val streamConfig = graphConfig.streams[0]
        assertThat(streamConfig.outputs.size).isEqualTo(1)
        val dynamicRangeProfile = streamConfig.outputs[0].dynamicRangeProfile
        assertThat(dynamicRangeProfile).isEqualTo(DynamicRangeProfile.STANDARD)
    }

    @Config(minSdk = 33)
    @Test
    fun createCameraGraphConfig_propagateDynamicRangeHlg10ToGraphConfig() = runTest {
        // Arrange
        initializeUseCaseThreads(this)
        val useCaseManager =
            createUseCaseManager(
                characteristicsMap =
                    mapOf(
                        CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP to
                            streamConfigurationMap,
                        CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES to
                            intArrayOf(REQUEST_AVAILABLE_CAPABILITIES_DYNAMIC_RANGE_TEN_BIT),
                        REQUEST_AVAILABLE_DYNAMIC_RANGE_PROFILES to
                            DynamicRangeProfiles(
                                longArrayOf(
                                    DynamicRangeProfiles.HLG10,
                                    DynamicRangeProfiles.HLG10,
                                    0L,
                                )
                            ),
                    )
            )
        val previewDeferrableSurface = createTestDeferrableSurface(Preview::class.java)
        val outputConfig =
            SessionConfig.OutputConfig.builder(previewDeferrableSurface)
                .setDynamicRange(DynamicRange.HLG_10_BIT)
                .build()
        val fakeUseCase =
            FakeUseCase().apply {
                updateSessionConfigForTesting(
                    SessionConfig.Builder()
                        .setTemplateType(TEMPLATE_PREVIEW)
                        .addOutputConfig(outputConfig)
                        .build()
                )
            }
        val sessionConfigAdapter = SessionConfigAdapter(setOf(fakeUseCase))

        // Act
        val graphConfig =
            useCaseManager.createUseCaseCameraConfig(sessionConfigAdapter, null).cameraGraphConfig

        // Assert
        assertThat(graphConfig.streams.size).isEqualTo(1)
        val streamConfig = graphConfig.streams[0]
        assertThat(streamConfig.outputs.size).isEqualTo(1)
        val dynamicRangeProfile = streamConfig.outputs[0].dynamicRangeProfile
        assertThat(dynamicRangeProfile).isEqualTo(DynamicRangeProfile.HLG10)
    }

    @Config(minSdk = 33)
    @Test
    fun meteringRepeatingEnabled_withHlg10VideoOnly_resolvesMeteringRepeatingToHlg10() = runTest {
        // Arrange: Configure HLG10 constrained to HLG10 only (matching Pixel 7+ behavior)
        initializeUseCaseThreads(this)
        val useCaseManager =
            createUseCaseManager(
                characteristicsMap =
                    mapOf(
                        CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP to
                            streamConfigurationMap,
                        CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES to
                            intArrayOf(REQUEST_AVAILABLE_CAPABILITIES_DYNAMIC_RANGE_TEN_BIT),
                        REQUEST_AVAILABLE_DYNAMIC_RANGE_PROFILES to
                            DynamicRangeProfiles(
                                longArrayOf(
                                    DynamicRangeProfiles.HLG10,
                                    DynamicRangeProfiles.HLG10,
                                    0L,
                                )
                            ),
                    )
            )
        val videoSurface = createTestDeferrableSurface(MediaCodec::class.java)
        val fakeVideoUseCase =
            FakeUseCase().apply {
                bindToCamera(
                    FakeCamera("0"),
                    null,
                    null,
                    getDefaultConfig(
                        true,
                        CameraUseCaseAdapter(ApplicationProvider.getApplicationContext()),
                    ),
                )
                updateSuggestedStreamSpec(
                    StreamSpec.builder(supportedSizes[0])
                        .setDynamicRange(DynamicRange.HLG_10_BIT)
                        .build(),
                    null,
                )
                updateSessionConfigForTesting(
                    SessionConfig.Builder()
                        .setTemplateType(TEMPLATE_RECORD)
                        .addSurface(videoSurface, DynamicRange.HLG_10_BIT)
                        .build()
                )
                useCaseList.add(this)
            }

        // Act
        useCaseManager.attach(listOf(fakeVideoUseCase))
        useCaseManager.activate(fakeVideoUseCase)

        // Assert
        val runningUseCases = useCaseManager.getRunningUseCasesForTest()
        val meteringRepeating = runningUseCases.filterIsInstance<MeteringRepeating>().single()
        assertThat(meteringRepeating.attachedStreamSpec?.dynamicRange)
            .isEqualTo(DynamicRange.HLG_10_BIT)
        assertThat(meteringRepeating.sessionConfig.outputConfigs.single().dynamicRange)
            .isEqualTo(DynamicRange.HLG_10_BIT)

        val graphConfig =
            useCaseManager
                .createUseCaseCameraConfig(SessionConfigAdapter(runningUseCases), null)
                .cameraGraphConfig
        assertThat(graphConfig.streams).hasSize(2)
        for (stream in graphConfig.streams) {
            assertThat(stream.outputs.single().dynamicRangeProfile)
                .isEqualTo(DynamicRangeProfile.HLG10)
        }
        videoSurface.close()
    }

    @Config(minSdk = 33)
    @Test
    fun meteringRepeatingDynamicRangeUpdates_whenHlg10AttachedWhileMeteringAttached() = runTest {
        // Arrange: Configure HLG10 unconstrained (supports STANDARD | HLG10)
        initializeUseCaseThreads(this)
        val useCaseManager =
            createUseCaseManager(
                characteristicsMap =
                    mapOf(
                        CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP to
                            streamConfigurationMap,
                        CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES to
                            intArrayOf(REQUEST_AVAILABLE_CAPABILITIES_DYNAMIC_RANGE_TEN_BIT),
                        REQUEST_AVAILABLE_DYNAMIC_RANGE_PROFILES to
                            DynamicRangeProfiles(
                                longArrayOf(
                                    DynamicRangeProfiles.HLG10,
                                    DynamicRangeProfiles.STANDARD or DynamicRangeProfiles.HLG10,
                                    0L,
                                )
                            ),
                    )
            )
        val imageCapture = createImageCapture()
        useCaseManager.attach(listOf(imageCapture))
        useCaseManager.activate(imageCapture)

        val initialMetering =
            useCaseManager
                .getRunningUseCasesForTest()
                .filterIsInstance<MeteringRepeating>()
                .single()
        assertThat(initialMetering.attachedStreamSpec?.dynamicRange).isEqualTo(DynamicRange.SDR)

        val videoSurface = createTestDeferrableSurface(MediaCodec::class.java)
        val fakeVideoUseCase =
            FakeUseCase().apply {
                bindToCamera(
                    FakeCamera("0"),
                    null,
                    null,
                    getDefaultConfig(
                        true,
                        CameraUseCaseAdapter(ApplicationProvider.getApplicationContext()),
                    ),
                )
                updateSuggestedStreamSpec(
                    StreamSpec.builder(supportedSizes[0])
                        .setDynamicRange(DynamicRange.HLG_10_BIT)
                        .build(),
                    null,
                )
                updateSessionConfigForTesting(
                    SessionConfig.Builder()
                        .setTemplateType(TEMPLATE_RECORD)
                        .addNonRepeatingSurface(videoSurface, DynamicRange.HLG_10_BIT)
                        .build()
                )
                useCaseList.add(this)
            }

        // Act: Attach HLG10 non-repeating use case while MeteringRepeating is already attached
        useCaseManager.attach(listOf(fakeVideoUseCase))
        useCaseManager.activate(fakeVideoUseCase)

        // Assert: MeteringRepeating updates its dynamic range to HLG_10_BIT
        val updatedMetering =
            useCaseManager
                .getRunningUseCasesForTest()
                .filterIsInstance<MeteringRepeating>()
                .single()
        assertThat(updatedMetering.attachedStreamSpec?.dynamicRange)
            .isEqualTo(DynamicRange.HLG_10_BIT)
        assertThat(updatedMetering.sessionConfig.outputConfigs.single().dynamicRange)
            .isEqualTo(DynamicRange.HLG_10_BIT)
        videoSurface.close()
    }

    @Test
    fun createCameraGraphConfig_setTargetFpsRange() = runTest {
        // Arrange
        initializeUseCaseThreads(this)
        val useCaseManager = createUseCaseManager()
        val fakeUseCase =
            FakeUseCase().apply {
                updateSessionConfigForTesting(
                    SessionConfig.Builder()
                        .setTemplateType(TEMPLATE_PREVIEW)
                        .setExpectedFrameRateRange(Range(15, 24))
                        .build()
                )
            }
        val sessionConfigAdapter = SessionConfigAdapter(setOf(fakeUseCase))

        // Act
        val graphConfig =
            useCaseManager.createUseCaseCameraConfig(sessionConfigAdapter, null).cameraGraphConfig

        // Assert
        assertThat(graphConfig.sessionTemplate).isEqualTo(RequestTemplate(TEMPLATE_PREVIEW))
        assertThat(graphConfig.sessionParameters).containsKey(CONTROL_AE_TARGET_FPS_RANGE)
        assertThat(graphConfig.sessionParameters[CONTROL_AE_TARGET_FPS_RANGE])
            .isEqualTo(Range(15, 24))
        assertThat(graphConfig.defaultParameters).containsKey(CONTROL_AE_TARGET_FPS_RANGE)
        assertThat(graphConfig.defaultParameters[CONTROL_AE_TARGET_FPS_RANGE])
            .isEqualTo(Range(15, 24))
    }

    @Test
    fun overrideTemplateParams() = runTest {
        // Arrange
        initializeUseCaseThreads(this)
        val useCaseManager =
            createUseCaseManager(
                templateParamsOverride =
                    TemplateParamsQuirkOverride(
                        Quirks(listOf(object : CaptureIntentPreviewQuirk {}))
                    )
            )
        val fakeUseCase =
            FakeUseCase().apply {
                updateSessionConfigForTesting(
                    SessionConfig.Builder().setTemplateType(TEMPLATE_RECORD).build()
                )
            }
        val sessionConfigAdapter = SessionConfigAdapter(setOf(fakeUseCase))

        // Act.
        val cameraGraphConfig =
            useCaseManager.createUseCaseCameraConfig(sessionConfigAdapter, null).cameraGraphConfig

        // Assert
        assertThat(cameraGraphConfig.sessionParameters[CONTROL_CAPTURE_INTENT])
            .isEqualTo(CONTROL_CAPTURE_INTENT_PREVIEW)
    }

    @Test
    @Config(minSdk = 35)
    fun enableLowLightBoost_whenFpsRangeExceed30() = runTest {
        // Arrange
        initializeUseCaseThreads(this)
        val useCaseManager =
            createUseCaseManager(
                characteristicsMap =
                    mapOf(
                        CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP to
                            streamConfigurationMap,
                        CameraCharacteristics.CONTROL_AE_AVAILABLE_MODES to
                            intArrayOf(CONTROL_AE_MODE_ON_LOW_LIGHT_BOOST_BRIGHTNESS_PRIORITY),
                    )
            )
        val fakeUseCase =
            FakeUseCase().apply {
                updateSessionConfigForTesting(
                    SessionConfig.Builder()
                        .setTemplateType(TEMPLATE_PREVIEW)
                        .setExpectedFrameRateRange(Range(30, 60))
                        .build()
                )
            }
        useCaseManager.attach(listOf(fakeUseCase))

        assertThrows<IllegalStateException> {
            lowLightBoostControl.setLowLightBoostAsync(true).await()
        }
    }

    @Test
    fun cameraXConfig_camera2CaptureRequestConfiguratorCalled() = runTest {
        // Arrange.
        initializeUseCaseThreads(this)
        val fpsRange = Range(15, 15)
        lateinit var resultFpsRange: Range<Int>
        val useCaseManager =
            createUseCaseManager(
                cameraXConfig =
                    CameraXConfig.Builder()
                        .setCamera2CaptureRequestConfigurator { parameters ->
                            parameters.forEach { (key, value) ->
                                if (key == CONTROL_AE_TARGET_FPS_RANGE) {
                                    @Suppress("UNCHECKED_CAST")
                                    resultFpsRange = value as Range<Int>
                                }
                            }
                        }
                        .build()
            )
        val fakeUseCase =
            FakeUseCase().apply {
                updateSessionConfigForTesting(
                    SessionConfig.Builder()
                        .setTemplateType(TEMPLATE_PREVIEW)
                        .setExpectedFrameRateRange(fpsRange)
                        .build()
                )
            }
        val sessionConfigAdapter = SessionConfigAdapter(setOf(fakeUseCase))

        // Act.
        useCaseManager.createUseCaseCameraConfig(sessionConfigAdapter, null).cameraGraphConfig

        // Assert.
        assertThat(resultFpsRange).isEqualTo(fpsRange)
    }

    @androidx.annotation.OptIn(ExperimentalCamera2Interop::class)
    @Suppress("UNCHECKED_CAST", "PLATFORM_CLASS_MAPPED_TO_KOTLIN")
    private fun createUseCaseManager(
        controls: Set<UseCaseCameraControl> = emptySet(),
        useCaseCameraComponentBuilderProvider: Provider<UseCaseCameraComponent.Builder>? = null,
        templateParamsOverride: TemplateParamsOverride = NoOpTemplateParamsOverride,
        characteristicsMap: Map<CameraCharacteristics.Key<*>, Any?> =
            mapOf(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP to streamConfigurationMap),
        cameraXConfig: CameraXConfig? = null,
        zslControl: ZslControl = ZslControlNoOpImpl(),
        fakeCamera: FakeCamera = FakeCamera(),
        context: Context = ApplicationProvider.getApplicationContext(),
        cameraStateAdapter: CameraStateAdapter =
            CameraStateAdapter(CameraSessionLifecycleAdapter()),
        cameraInteropStateCallbackRepository: CameraInteropStateCallbackRepository? = null,
    ): UseCaseManager {
        val cameraId = CameraId("0")

        val characteristics = ShadowCameraCharacteristics.newCameraCharacteristics()
        (Shadow.extract<Any>(
                ApplicationProvider.getApplicationContext<Context>()
                    .getSystemService(Context.CAMERA_SERVICE)
            ) as ShadowCameraManager)
            .addCamera("0", characteristics)

        val fakeCameraMetadata =
            FakeCameraMetadata.fromTemplate(
                template = HighEndDeviceTemplate,
                cameraId = cameraId,
                characteristicsOverrides = characteristicsMap,
            )
        val cameraPipe = CameraPipe(CameraPipe.Config(ApplicationProvider.getApplicationContext()))
        val cameraProperties =
            CameraPipeCameraProperties(CameraConfig(cameraId), fakeCameraMetadata)
        lowLightBoostControl =
            LowLightBoostControl(
                fakeCameraMetadata,
                State3AControl(cameraProperties, NoOpAutoFlashAEModeDisabler, useCaseThreads),
                useCaseThreads,
                ComboRequestListener(),
            )
        val cameraQuirks =
            CameraQuirks(fakeCameraMetadata, StreamConfigurationMapCompat(null, fakeCameraMetadata))
        val configProvider =
            CameraGraphConfigProvider(
                callbackMap = CameraCallbackMap(),
                requestListener = ComboRequestListener(),
                cameraConfig = CameraConfig(cameraId),
                cameraQuirks = cameraQuirks,
                zslControl = zslControl,
                templateParamsOverride = templateParamsOverride,
                cameraMetadata = fakeCameraMetadata,
                cameraXConfig = cameraXConfig,
                cameraInteropStateCallbackRepository = cameraInteropStateCallbackRepository,
            )
        val builderProvider: Provider<UseCaseCameraComponent.Builder> =
            useCaseCameraComponentBuilderProvider
                ?: Provider<UseCaseCameraComponent.Builder> { FakeUseCaseCameraComponentBuilder() }
        return UseCaseManager(
                cameraPipe = cameraPipe,
                cameraCoordinator = CameraCoordinatorAdapter(cameraPipe, cameraPipe.cameras()),
                builder = builderProvider,
                zslControl = zslControl,
                lowLightBoostControl = lowLightBoostControl,
                controls = controls as java.util.Set<UseCaseCameraControl>,
                camera2CameraControl =
                    Camera2CameraControl.create(
                        FakeCamera2CameraControlCompat(),
                        ComboRequestListener(),
                    ),
                cameraStateAdapter = cameraStateAdapter,
                cameraInternal = { fakeCamera },
                useCaseThreads = { useCaseThreads },
                cameraInfoInternal = { fakeCamera.cameraInfoInternal },
                encoderProfilesProvider = FakeEncoderProfilesProvider.Builder().build(),
                context = context,
                cameraProperties = cameraProperties,
                displayInfoManager =
                    DisplayInfoManager.getInstance(ApplicationProvider.getApplicationContext()),
                cameraXConfig = cameraXConfig ?: CameraXConfig.Builder().build(),
                cameraGraphConfigProvider = configProvider,
                supportedSurfaceCombination =
                    SupportedSurfaceCombination(
                        ApplicationProvider.getApplicationContext(),
                        cameraProperties.metadata,
                        FakeEncoderProfilesProvider.Builder().build(),
                        FeatureCombinationQuery.NO_OP_FEATURE_COMBINATION_QUERY,
                        ExtraSupportedSurfaceCombinationsContainer(),
                    ),
            )
            .also { useCaseManagerList.add(it) }
    }

    private fun initializeUseCaseThreads(testScope: TestScope) {
        val dispatcher = StandardTestDispatcher(testScope.testScheduler)
        useCaseThreads = UseCaseThreads(testScope, dispatcher.asExecutor(), dispatcher)
    }

    private fun <T> createTestDeferrableSurface(containerClass: Class<T>): TestDeferrableSurface {
        return TestDeferrableSurface().apply {
            setContainerClass(containerClass)
            terminationFuture.addListener({ cleanUp() }, useCaseThreads.backgroundExecutor)
        }
    }

    private fun createImageCapture(activate: Boolean = true): ImageCapture =
        ImageCapture.Builder()
            .setCaptureOptionUnpacker(CameraUseCaseAdapter.DefaultCaptureOptionsUnpacker.INSTANCE)
            .setSessionOptionUnpacker(CameraUseCaseAdapter.DefaultSessionOptionsUnpacker)
            .build()
            .also {
                if (activate) {
                    it.simulateActivation()
                }
                useCaseList.add(it)
            }

    private fun createPreview(withSurfaceProvider: Boolean = true): Preview =
        Preview.Builder()
            .setCaptureOptionUnpacker(CameraUseCaseAdapter.DefaultCaptureOptionsUnpacker.INSTANCE)
            .setSessionOptionUnpacker(CameraUseCaseAdapter.DefaultSessionOptionsUnpacker)
            .build()
            .apply {
                if (withSurfaceProvider) {
                    setSurfaceProvider(
                        CameraXExecutors.mainThreadExecutor(),
                        SurfaceTextureProvider.createSurfaceTextureProvider(),
                    )
                }
            }
            .also {
                it.simulateActivation()
                useCaseList.add(it)
            }

    private fun UseCase.simulateActivation() {
        bindToCamera(
            FakeCamera("0"),
            null,
            null,
            getDefaultConfig(
                true,
                CameraUseCaseAdapter(ApplicationProvider.getApplicationContext()),
            ),
        )
        updateSuggestedStreamSpec(StreamSpec.builder(supportedSizes[0]).build(), null)
    }

    @Test
    fun useCase_isGarbageCollectedAfterDetach_normalMode() = runTest {
        initializeUseCaseThreads(this)
        val useCaseManager = createUseCaseManager()
        var useCase: Preview? = createPreview()
        val weakRef = WeakReference(useCase)

        useCaseManager.attach(listOf(useCase!!))
        useCaseManager.activate(useCase!!)

        useCaseManager.deactivate(useCase!!)
        useCaseManager.detach(listOf(useCase!!))

        useCaseList.remove(useCase!!)
        @Suppress("ASSIGNED_VALUE_IS_NEVER_READ")
        useCase = null
        testScheduler.advanceUntilIdle()
        ShadowLooper.idleMainLooper()
        GarbageCollectionUtil.runFinalization()

        assertThat(weakRef.get()).isNull()
    }

    @Test
    fun useCase_isGarbageCollectedAfterDetach_deferredMode() = runTest {
        initializeUseCaseThreads(this)
        val useCaseManager = createUseCaseManager()
        useCaseManager.setCameraGraphCreationMode(false)
        var useCase: Preview? = createPreview()
        val weakRef = WeakReference(useCase)

        useCaseManager.attach(listOf(useCase!!))
        useCaseManager.activate(useCase!!)

        useCaseManager.deactivate(useCase!!)
        useCaseManager.detach(listOf(useCase!!))

        useCaseList.remove(useCase!!)
        @Suppress("ASSIGNED_VALUE_IS_NEVER_READ")
        useCase = null
        testScheduler.advanceUntilIdle()
        ShadowLooper.idleMainLooper()
        GarbageCollectionUtil.runFinalization()

        assertThat(weakRef.get()).isNull()
    }

    @Test
    fun useCase_isLeaked_whenBuilderIsReused() = runTest {
        initializeUseCaseThreads(this)
        val sharedBuilder = FakeUseCaseCameraComponentBuilder()
        val useCaseManager =
            createUseCaseManager(
                useCaseCameraComponentBuilderProvider =
                    Provider<UseCaseCameraComponent.Builder> { sharedBuilder }
            )
        var useCase: Preview? = createPreview()
        val weakRef = WeakReference(useCase)

        useCaseManager.attach(listOf(useCase!!))
        useCaseManager.activate(useCase!!)

        useCaseManager.deactivate(useCase!!)
        useCaseManager.detach(listOf(useCase!!))

        useCaseList.remove(useCase!!)
        @Suppress("ASSIGNED_VALUE_IS_NEVER_READ")
        useCase = null
        testScheduler.advanceUntilIdle()
        ShadowLooper.idleMainLooper()
        GarbageCollectionUtil.runFinalization()

        assertThat(weakRef.get()).isNotNull()
    }

    @Test
    fun detachAllUseCases_clearsZslRingBuffer() = runTest {
        initializeUseCaseThreads(this)
        var clearRingBufferCallCount = 0
        var isDisabledByDetach = false
        val fakeZslControl =
            object : ZslControl by ZslControlNoOpImpl() {
                override fun clearRingBuffer() {
                    clearRingBufferCallCount++
                }

                override fun setZslDisabledByDetach(disabled: Boolean) {
                    isDisabledByDetach = disabled
                }
            }
        val useCaseManager = createUseCaseManager(zslControl = fakeZslControl)
        val preview = createPreview()

        useCaseManager.attach(listOf(preview))
        useCaseManager.activate(preview)
        assertThat(isDisabledByDetach).isFalse()
        clearRingBufferCallCount = 0

        useCaseManager.deactivate(preview)
        useCaseManager.detach(listOf(preview))

        assertThat(isDisabledByDetach).isTrue()
        assertThat(clearRingBufferCallCount).isAtLeast(1)
    }

    @Test
    fun detachThenReattachBeforeCloseJobCompletes_keepsZslEnabled() = runTest {
        initializeUseCaseThreads(this)
        var clearRingBufferCallCount = 0
        var isDisabledByDetach = false
        val fakeZslControl =
            object : ZslControl by ZslControlNoOpImpl() {
                override fun clearRingBuffer() {
                    clearRingBufferCallCount++
                }

                override fun setZslDisabledByDetach(disabled: Boolean) {
                    isDisabledByDetach = disabled
                }
            }
        val firstCameraCloseJob = kotlinx.coroutines.CompletableDeferred<Unit>()
        var buildCount = 0
        val customBuilderProvider =
            Provider<UseCaseCameraComponent.Builder> {
                val delegateBuilder = FakeUseCaseCameraComponentBuilder()
                object : UseCaseCameraComponent.Builder by delegateBuilder {
                    override fun build(): UseCaseCameraComponent {
                        buildCount++
                        val isFirstCamera = buildCount == 1
                        val delegateComponent = delegateBuilder.build()
                        val delegateCamera = delegateComponent.getUseCaseCamera()
                        val customCamera =
                            object : UseCaseCamera by delegateCamera {
                                override fun close(
                                    disconnectCameraDevice: Boolean
                                ): kotlinx.coroutines.Job =
                                    if (isFirstCamera) {
                                        firstCameraCloseJob
                                    } else {
                                        delegateCamera.close(disconnectCameraDevice)
                                    }
                            }
                        return object : UseCaseCameraComponent by delegateComponent {
                            override fun getUseCaseCamera(): UseCaseCamera = customCamera
                        }
                    }
                }
            }
        val useCaseManager =
            createUseCaseManager(
                useCaseCameraComponentBuilderProvider = customBuilderProvider,
                zslControl = fakeZslControl,
            )
        val preview = createPreview()

        useCaseManager.attach(listOf(preview))
        useCaseManager.activate(preview)
        assertThat(isDisabledByDetach).isFalse()

        // Detach all use cases (firstCameraCloseJob is still in-flight)
        useCaseManager.deactivate(preview)
        useCaseManager.detach(listOf(preview))
        assertThat(isDisabledByDetach).isTrue()

        // Re-attach before firstCameraCloseJob completes
        useCaseManager.attach(listOf(preview))
        useCaseManager.activate(preview)
        assertThat(isDisabledByDetach).isFalse()
        clearRingBufferCallCount = 0

        // Complete the prior UseCaseCamera's close job; ZSL must remain enabled for the active
        // session and its ring buffer must not be cleared.
        firstCameraCloseJob.complete(Unit)

        assertThat(isDisabledByDetach).isFalse()
        assertThat(clearRingBufferCallCount).isEqualTo(0)
    }

    @Test
    @Config(minSdk = 33, qualifiers = "w1080dp-h1920dp-mdpi")
    fun meteringRepeatingEnabled_whenS1440pVideoCaptureWithPreviewStabilization() = runTest {
        // Arrange: Configure a StreamConfigurationMap where 1920x1440 (S1440P_4_3) is larger than
        // PREVIEW (1920x1080) and maps to RECORD under CAPTURE_SESSION_TABLES, but maps to
        // S1440P_4_3 under PREVIEW_STABILIZATION_TABLE.
        initializeUseCaseThreads(this)
        val s1440pSize = Size(1920, 1440)
        val privFormat = ImageFormatConstants.INTERNAL_DEFINED_IMAGE_FORMAT_PRIVATE
        val customStreamConfigMap =
            StreamConfigurationMapBuilder.newBuilder()
                .apply {
                    addOutputSize(privFormat, Size(640, 480))
                    addOutputSize(privFormat, Size(1920, 1080))
                    addOutputSize(privFormat, s1440pSize)
                    addOutputSize(privFormat, Size(3840, 2160))
                }
                .build()
        val useCaseManager =
            createUseCaseManager(
                characteristicsMap =
                    mapOf(
                        CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP to
                            customStreamConfigMap,
                        CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL to
                            CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_3,
                    )
            )

        val videoCaptureConfig =
            FakeUseCaseConfig.Builder(UseCaseConfigFactory.CaptureType.VIDEO_CAPTURE)
                .setBufferFormat(privFormat)
                .apply {
                    mutableConfig.insertOption(
                        UseCaseConfig.OPTION_PREVIEW_STABILIZATION_MODE,
                        StabilizationMode.ON,
                    )
                }
                .useCaseConfig
        val surfaceTexture = SurfaceTexture(0)
        val surface = Surface(surfaceTexture)
        val nonRepeatingSurface =
            ImmediateSurface(surface, s1440pSize, privFormat).apply {
                setContainerClass(MediaCodec::class.java)
                terminationFuture.addListener(
                    {
                        surface.release()
                        surfaceTexture.release()
                    },
                    useCaseThreads.backgroundExecutor,
                )
            }
        try {
            val fakeVideoCapture =
                FakeUseCase(videoCaptureConfig, UseCaseConfigFactory.CaptureType.VIDEO_CAPTURE)
                    .apply {
                        bindToCamera(FakeCamera("0"), null, null, null)
                        updateSuggestedStreamSpec(StreamSpec.builder(s1440pSize).build(), null)
                        updateSessionConfigForTesting(
                            SessionConfig.Builder()
                                .setTemplateType(TEMPLATE_RECORD)
                                .addNonRepeatingSurface(nonRepeatingSurface)
                                .build()
                        )
                        useCaseList.add(this)
                    }

            // Act
            useCaseManager.attach(listOf(fakeVideoCapture))
            useCaseManager.activate(fakeVideoCapture)

            // Assert: MeteringRepeating must be enabled because S1440P_4_3 + PREVIEW is supported
            // in the preview stabilization table.
            val enabledUseCaseClasses =
                useCaseManager.getRunningUseCasesForTest().map { it::class.java }
            assertThat(enabledUseCaseClasses)
                .containsExactly(FakeUseCase::class.java, MeteringRepeating::class.java)
        } finally {
            nonRepeatingSurface.close()
        }
    }

    @Test
    fun sessionConfigCamera2Interop_previewAndVideoCapture_overridesRecordTemplate() = runTest {
        initializeUseCaseThreads(this)
        val harness = createSessionInteropEndToEndHarness()

        // Baseline: Preview + VideoCapture without interop defaults to TEMPLATE_RECORD.
        val baselinePreview = createBoundPreview()
        val baselineVideo = createTestVideoUseCase()
        harness.bindSessionConfig(
            androidx.camera.core.SessionConfig.Builder(baselinePreview, baselineVideo).build()
        )
        assertThat(harness.builtConfig.cameraGraphConfig.sessionTemplate)
            .isEqualTo(RequestTemplate(TEMPLATE_RECORD))
        val baselineRepeating = harness.submitRepeatingRequest(this)
        assertThat(baselineRepeating.template).isEqualTo(RequestTemplate(TEMPLATE_RECORD))
        assertThat(harness.state3AControl.template).isEqualTo(TEMPLATE_RECORD)
        assertThat(baselineRepeating.parameters[CaptureRequest.CONTROL_AF_MODE])
            .isEqualTo(CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO)
        harness.unbindAll()

        // Act 1: SessionConfigCamera2Interop sets TEMPLATE_PREVIEW (lower priority than
        // TEMPLATE_RECORD in UseCase template merging, so session-level interop must override).
        val preview = createBoundPreview()
        val videoCapture = createTestVideoUseCase()
        val sessionConfig =
            androidx.camera.core.SessionConfig.Builder(preview, videoCapture)
                .camera2Interop {
                    repeatingCaptureRequestTemplate = TEMPLATE_PREVIEW
                    captureRequest[CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION] = 4
                }
                .build()
        harness.bindSessionConfig(sessionConfig)

        // Assert 1: Both CameraGraph.Config, UseCaseCameraRequestControlImpl, and State3AControl
        // use TEMPLATE_PREVIEW and continuous picture AF mode, without polluting UseCaseConfig.
        assertThat(harness.builtConfig.cameraGraphConfig.sessionTemplate)
            .isEqualTo(RequestTemplate(TEMPLATE_PREVIEW))
        assertThat(
                harness.builtConfig.cameraGraphConfig.sessionParameters[
                        CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION]
            )
            .isEqualTo(4)
        val repeatingRequest = harness.submitRepeatingRequest(this)
        assertThat(repeatingRequest.template).isEqualTo(RequestTemplate(TEMPLATE_PREVIEW))
        assertThat(repeatingRequest.parameters[CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION])
            .isEqualTo(4)
        assertThat(harness.state3AControl.template).isEqualTo(TEMPLATE_PREVIEW)
        assertThat(repeatingRequest.parameters[CaptureRequest.CONTROL_AF_MODE])
            .isEqualTo(CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
        assertThat(preview.currentConfig.containsOption(Camera2ImplConfig.TEMPLATE_TYPE_OPTION))
            .isFalse()
        assertThat(
                videoCapture.currentConfig.containsOption(Camera2ImplConfig.TEMPLATE_TYPE_OPTION)
            )
            .isFalse()
        harness.unbindAll()

        // Act 2: SessionConfigCamera2Interop sets TEMPLATE_MANUAL.
        val manualPreview = createBoundPreview()
        val manualVideo = createTestVideoUseCase()
        harness.bindSessionConfig(
            androidx.camera.core.SessionConfig.Builder(manualPreview, manualVideo)
                .camera2Interop { repeatingCaptureRequestTemplate = TEMPLATE_MANUAL }
                .build()
        )
        assertThat(harness.builtConfig.cameraGraphConfig.sessionTemplate)
            .isEqualTo(RequestTemplate(TEMPLATE_MANUAL))
        val manualRepeating = harness.submitRepeatingRequest(this)
        assertThat(manualRepeating.template).isEqualTo(RequestTemplate(TEMPLATE_MANUAL))
        assertThat(harness.state3AControl.template).isEqualTo(TEMPLATE_MANUAL)
    }

    @Test
    fun sessionConfigCamera2Interop_previewAndImageCapture_recordTemplate_configuresContinuousVideoAfMode() =
        runTest {
            initializeUseCaseThreads(this)
            val harness = createSessionInteropEndToEndHarness()
            val preview = createBoundPreview()
            val imageCapture = ImageCapture.Builder().build()
            val sessionConfig =
                androidx.camera.core.SessionConfig.Builder(preview, imageCapture)
                    .camera2Interop { repeatingCaptureRequestTemplate = TEMPLATE_RECORD }
                    .build()
            harness.bindSessionConfig(sessionConfig)

            assertThat(harness.builtConfig.cameraGraphConfig.sessionTemplate)
                .isEqualTo(RequestTemplate(TEMPLATE_RECORD))
            val repeatingRequest = harness.submitRepeatingRequest(this)
            assertThat(repeatingRequest.template).isEqualTo(RequestTemplate(TEMPLATE_RECORD))
            assertThat(harness.state3AControl.template).isEqualTo(TEMPLATE_RECORD)
            assertThat(repeatingRequest.parameters[CaptureRequest.CONTROL_AF_MODE])
                .isEqualTo(CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO)
        }

    @Test
    fun sessionConfigCamera2Interop_withStreamSharing_propagatesTemplateCallbacksAndOptions() =
        runTest {
            initializeUseCaseThreads(this)
            val harness = createSessionInteropEndToEndHarness()
            val preview = createBoundPreview()
            val videoCapture = createTestVideoUseCase()
            val imageCapture = ImageCapture.Builder().build()

            var repeatingCallbackCount = 0
            val repeatingCallback =
                object : CameraCaptureSession.CaptureCallback() {
                    override fun onCaptureSequenceCompleted(
                        session: CameraCaptureSession,
                        sequenceId: Int,
                        frameNumber: Long,
                    ) {
                        repeatingCallbackCount++
                    }
                }

            val sessionConfig =
                androidx.camera.core.SessionConfig.Builder(preview, videoCapture, imageCapture)
                    .camera2Interop {
                        repeatingCaptureRequestTemplate = TEMPLATE_PREVIEW
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                            sessionParameter[CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION] = 3
                        }
                        captureRequest[CaptureRequest.CONTROL_AWB_LOCK] = true
                        setRepeatingCaptureCallback(
                            CameraXExecutors.directExecutor(),
                            repeatingCallback,
                        )
                    }
                    .build()

            // Act: FakeCameraDeviceSurfaceManager wraps Preview + VideoCapture in StreamSharing.
            harness.bindSessionConfig(sessionConfig)

            // Assert: StreamSharing is active and SessionConfigCamera2Interop overrides
            // StreamSharing's TEMPLATE_RECORD without merging into any UseCase's currentConfig.
            val streamSharing =
                harness.cameraUseCaseAdapter.cameraUseCases
                    .filterIsInstance<StreamSharing>()
                    .single()
            val graphConfig = harness.builtConfig.cameraGraphConfig
            assertThat(graphConfig.sessionTemplate).isEqualTo(RequestTemplate(TEMPLATE_PREVIEW))
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                assertThat(
                        graphConfig.sessionParameters[
                                CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION]
                    )
                    .isEqualTo(3)
            }
            assertThat(graphConfig.sessionParameters[CaptureRequest.CONTROL_AWB_LOCK])
                .isEqualTo(true)

            for (useCase in listOf(preview, videoCapture, imageCapture, streamSharing)) {
                assertThat(
                        useCase.currentConfig.containsOption(Camera2ImplConfig.TEMPLATE_TYPE_OPTION)
                    )
                    .isFalse()
                assertThat(
                        useCase.currentConfig.containsOption(
                            Camera2ImplConfig.SESSION_CAPTURE_CALLBACK_OPTION
                        )
                    )
                    .isFalse()
            }

            val repeatingRequest = harness.submitRepeatingRequest(this)
            assertThat(repeatingRequest.template).isEqualTo(RequestTemplate(TEMPLATE_PREVIEW))
            assertThat(repeatingRequest.parameters[CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION])
                .isNull()
            assertThat(repeatingRequest.parameters[CaptureRequest.CONTROL_AWB_LOCK]).isEqualTo(true)

            dispatchSequenceCompleted(repeatingRequest, this)
            assertThat(repeatingCallbackCount).isEqualTo(1)
        }

    @Test
    fun sessionConfigCamera2Interop_sessionParameterIsolatedFromCaptureRequest() = runTest {
        initializeUseCaseThreads(this)
        val harness = createSessionInteropEndToEndHarness()
        val preview = createBoundPreview()
        val sessionConfig =
            androidx.camera.core.SessionConfig.Builder(preview)
                .camera2Interop {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        sessionParameter[CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION] = 1
                    }
                    captureRequest[CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION] = 2
                }
                .build()

        harness.bindSessionConfig(sessionConfig)

        val graphConfig = harness.builtConfig.cameraGraphConfig
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            assertThat(
                    graphConfig.sessionParameters[CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION]
                )
                .isEqualTo(1)
        }

        val repeatingRequest = harness.submitRepeatingRequest(this)
        assertThat(repeatingRequest.parameters[CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION])
            .isEqualTo(2)
    }

    @Test
    fun sessionConfigCamera2Interop_withImageCapture_preservesStillCaptureTemplateAndIsolatesCallback() =
        runTest {
            initializeUseCaseThreads(this)
            val harness = createSessionInteropEndToEndHarness()

            // Subcase A: ImageCapture is index 0 in SessionConfig(imageCapture, preview).
            val imageCaptureFirst =
                ImageCapture.Builder()
                    .camera2Interop {
                        stillCaptureRequest[CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION] = -2
                    }
                    .build()
            val preview = createBoundPreview()
            var indexZeroRepeatingCallbackCount = 0
            val indexZeroRepeatingCallback =
                object : CameraCaptureSession.CaptureCallback() {
                    override fun onCaptureSequenceCompleted(
                        session: CameraCaptureSession,
                        sequenceId: Int,
                        frameNumber: Long,
                    ) {
                        indexZeroRepeatingCallbackCount++
                    }
                }

            harness.bindSessionConfig(
                androidx.camera.core.SessionConfig.Builder(imageCaptureFirst, preview)
                    .camera2Interop {
                        repeatingCaptureRequestTemplate = TEMPLATE_MANUAL
                        captureRequest[CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION] = 2
                        captureRequest[CaptureRequest.CONTROL_AWB_LOCK] = true
                        setRepeatingCaptureCallback(
                            CameraXExecutors.directExecutor(),
                            indexZeroRepeatingCallback,
                        )
                    }
                    .build()
            )

            // Repeating request uses TEMPLATE_MANUAL and invokes repeatingCallback even though
            // ImageCapture (at index 0) is inactive during normal preview.
            assertThat(harness.builtConfig.cameraGraphConfig.sessionTemplate)
                .isEqualTo(RequestTemplate(TEMPLATE_MANUAL))
            val repeatingRequestA = harness.submitRepeatingRequest(this)
            assertThat(repeatingRequestA.template).isEqualTo(RequestTemplate(TEMPLATE_MANUAL))
            assertThat(
                    repeatingRequestA.parameters[CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION]
                )
                .isEqualTo(2)
            assertThat(repeatingRequestA.parameters[CaptureRequest.CONTROL_AWB_LOCK])
                .isEqualTo(true)
            dispatchSequenceCompleted(repeatingRequestA, this)
            assertThat(indexZeroRepeatingCallbackCount).isEqualTo(1)

            // One-shot still capture preserves TEMPLATE_STILL_CAPTURE, inherits session repeating
            // captureRequest keys with still-capture override precedence, and does not invoke
            // repeatingCallback.
            val (stillConfigA, stillRequestA) = harness.submitStillCapture(imageCaptureFirst, this)
            assertThat(stillConfigA.templateType).isEqualTo(TEMPLATE_STILL_CAPTURE)
            assertThat(stillRequestA.template).isEqualTo(RequestTemplate(TEMPLATE_STILL_CAPTURE))
            assertThat(stillRequestA.parameters[CaptureRequest.CONTROL_AWB_LOCK]).isEqualTo(true)
            assertThat(stillRequestA.parameters[CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION])
                .isEqualTo(-2)
            dispatchSequenceCompleted(stillRequestA, this)
            assertThat(indexZeroRepeatingCallbackCount).isEqualTo(1)
            harness.unbindAll()

            // Subcase B: ImageCapture alongside StreamSharing(Preview, VideoCapture).
            val sharedPreview = createBoundPreview()
            val sharedVideo = createTestVideoUseCase()
            val sharedImageCapture = ImageCapture.Builder().build()
            var sharedRepeatingCallbackCount = 0
            val sharedRepeatingCallback =
                object : CameraCaptureSession.CaptureCallback() {
                    override fun onCaptureSequenceCompleted(
                        session: CameraCaptureSession,
                        sequenceId: Int,
                        frameNumber: Long,
                    ) {
                        sharedRepeatingCallbackCount++
                    }
                }

            harness.bindSessionConfig(
                androidx.camera.core.SessionConfig.Builder(
                        sharedPreview,
                        sharedVideo,
                        sharedImageCapture,
                    )
                    .camera2Interop {
                        repeatingCaptureRequestTemplate = TEMPLATE_MANUAL
                        captureRequest[CaptureRequest.CONTROL_AWB_LOCK] = true
                        setRepeatingCaptureCallback(
                            CameraXExecutors.directExecutor(),
                            sharedRepeatingCallback,
                        )
                    }
                    .build()
            )
            assertThat(
                    harness.cameraUseCaseAdapter.cameraUseCases.filterIsInstance<StreamSharing>()
                )
                .hasSize(1)

            val repeatingRequestB = harness.submitRepeatingRequest(this)
            assertThat(repeatingRequestB.template).isEqualTo(RequestTemplate(TEMPLATE_MANUAL))
            dispatchSequenceCompleted(repeatingRequestB, this)
            assertThat(sharedRepeatingCallbackCount).isEqualTo(1)

            val (stillConfigB, stillRequestB) = harness.submitStillCapture(sharedImageCapture, this)
            assertThat(stillConfigB.templateType).isEqualTo(TEMPLATE_STILL_CAPTURE)
            assertThat(stillRequestB.template).isEqualTo(RequestTemplate(TEMPLATE_STILL_CAPTURE))
            assertThat(stillRequestB.parameters[CaptureRequest.CONTROL_AWB_LOCK]).isEqualTo(true)
            dispatchSequenceCompleted(stillRequestB, this)
            assertThat(sharedRepeatingCallbackCount).isEqualTo(1)
        }

    private inner class SessionInteropEndToEndHarness(
        val useCaseManager: UseCaseManager,
        val cameraUseCaseAdapter: androidx.camera.core.internal.CameraUseCaseAdapter,
        private val createdBuilders: List<FakeUseCaseCameraComponentBuilder>,
    ) {
        val builtConfig: UseCaseCameraConfig
            get() = checkNotNull(createdBuilders.last().lastBuiltConfig)

        private var fakeCameraGraph: FakeCameraGraph? = null
        private var requestControl: UseCaseCameraRequestControlImpl? = null
        private val submittedStillRequests = mutableListOf<Request>()
        val state3AControl =
            State3AControl(FakeCameraProperties(), NoOpAutoFlashAEModeDisabler, useCaseThreads)

        fun bindSessionConfig(sessionConfig: androidx.camera.core.SessionConfig) {
            cameraUseCaseAdapter.setSessionInteropConfig(sessionConfig.interopConfig)
            cameraUseCaseAdapter.addUseCases(sessionConfig.useCases)
            ShadowLooper.idleMainLooper()
        }

        fun unbindAll() {
            state3AControl.reset()
            requestControl?.close()
            requestControl = null
            fakeCameraGraph = null
            cameraUseCaseAdapter.removeAllUseCases()
            ShadowLooper.idleMainLooper()
        }

        private fun ensureRequestControl(): Pair<FakeCameraGraph, UseCaseCameraRequestControlImpl> {
            val existingGraph = fakeCameraGraph
            val existingControl = requestControl
            if (existingGraph != null && existingControl != null) {
                return existingGraph to existingControl
            }
            val graph = FakeCameraGraph()
            val stateAdapter = CameraStateAdapter(CameraSessionLifecycleAdapter())
            val sessionConfigAdapter = builtConfig.provideSessionConfigAdapter()
            val surfaceToStreamMap =
                buildMap<DeferrableSurface, StreamId> {
                    var index = 0
                    for (useCase in cameraUseCaseAdapter.cameraUseCases) {
                        for (surface in useCase.sessionConfig.surfaces) {
                            put(surface, StreamId(index++))
                        }
                    }
                }
            val context =
                UseCaseCameraContext(
                    cameraGraphProvider = { graph },
                    cameraStateAdapter = stateAdapter,
                    graphStateToCameraStateAdapter = GraphStateToCameraStateAdapter(stateAdapter),
                    streamConfigMapProvider = { emptyMap() },
                    defaultSurfaceToStreamMap = surfaceToStreamMap,
                )
            val captureConfigAdapter =
                CaptureConfigAdapter(
                    cameraProperties = FakeCameraProperties(),
                    useCaseCameraContext = context,
                    zslControl = ZslControlNoOpImpl(),
                    threads = useCaseThreads,
                    templateParamsOverride = NoOpTemplateParamsOverride,
                )
            val capturePipeline =
                object : CapturePipeline by FakeCapturePipeline() {
                    override suspend fun submitStillCaptures(
                        configs: List<CaptureConfig>,
                        requestTemplate: RequestTemplate,
                        sessionConfigOptions: () -> androidx.camera.core.impl.Config?,
                        captureMode: Int,
                        flashType: Int,
                        flashMode: Int,
                    ): List<Deferred<Void?>> {
                        val resolvedSessionOptions = checkNotNull(sessionConfigOptions())
                        configs.forEach { config ->
                            submittedStillRequests.add(
                                captureConfigAdapter.mapToRequest(
                                    captureConfig = config,
                                    requestTemplate = requestTemplate,
                                    sessionConfigOptions = resolvedSessionOptions,
                                )
                            )
                        }
                        return configs.map {
                            CompletableDeferred<Void?>().apply { complete(null) }
                        }
                    }
                }
            val control =
                UseCaseCameraRequestControlImpl(
                    capturePipelineProvider = { capturePipeline },
                    state3AControlProvider = { state3AControl },
                    useCaseCameraStateProvider = {
                        UseCaseCameraState(
                            useCaseCameraContext = context,
                            templateParamsOverride = NoOpTemplateParamsOverride,
                        )
                    },
                    useCaseCameraContext = context,
                    useCaseSurfaceManagerProvider = {
                        FakeUseCaseSurfaceManager(threads = useCaseThreads)
                    },
                    threads = useCaseThreads,
                    sessionConfigAdapterProvider = { sessionConfigAdapter },
                )
            state3AControl.requestControl = control
            fakeCameraGraph = graph
            requestControl = control
            return graph to control
        }

        suspend fun submitRepeatingRequest(testScope: TestScope): Request {
            val (graph, control) = ensureRequestControl()
            val deferred =
                control.updateRepeatingRequestAsync(
                    isPrimary = true,
                    runningUseCases = useCaseManager.getRunningUseCasesForTest(),
                )
            testScope.testScheduler.advanceUntilIdle()
            deferred.await()
            return graph.fakeCameraGraphSession.repeatingRequests.last()
        }

        suspend fun submitStillCapture(
            imageCapture: ImageCapture,
            testScope: TestScope,
        ): Pair<CaptureConfig, Request> {
            val (_, control) = ensureRequestControl()
            val stillConfig =
                CaptureConfig.Builder.createFrom(imageCapture.currentConfig)
                    .apply { addSurface(imageCapture.sessionConfig.surfaces.single()) }
                    .build()
            val deferreds =
                control.issueSingleCaptureAsync(
                    captureSequence = listOf(stillConfig),
                    captureMode = ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY,
                    flashType = ImageCapture.FLASH_TYPE_ONE_SHOT_FLASH,
                    flashMode = ImageCapture.FLASH_MODE_OFF,
                )
            testScope.testScheduler.advanceUntilIdle()
            deferreds.forEach { it.await() }
            return stillConfig to submittedStillRequests.last()
        }
    }

    private fun createSessionInteropEndToEndHarness(): SessionInteropEndToEndHarness {
        val surfaceProcessor = FakeSurfaceProcessorInternal(CameraXExecutors.mainThreadExecutor())
        surfaceProcessorsToCleanUp.add(surfaceProcessor)
        DefaultSurfaceProcessor.Factory.setSupplier { surfaceProcessor }

        val createdBuilders = mutableListOf<FakeUseCaseCameraComponentBuilder>()
        val useCaseManager =
            createUseCaseManager(
                useCaseCameraComponentBuilderProvider =
                    Provider {
                        FakeUseCaseCameraComponentBuilder().also { createdBuilders.add(it) }
                    }
            )
        val useCaseConfigFactory = CameraUseCaseAdapter(ApplicationProvider.getApplicationContext())
        val streamSpecsCalculator =
            StreamSpecsCalculatorImpl(useCaseConfigFactory, FakeCameraDeviceSurfaceManager())
        val fakeCameraInfo = FakeCameraInfoInternal("0", streamSpecsCalculator)
        val cameraInternalAdapter =
            CameraInternalAdapter(
                config = CameraConfig(CameraId("0")),
                useCaseManager = useCaseManager,
                cameraInfo = fakeCameraInfo,
                cameraController = FakeCameraControl(),
                threads = useCaseThreads,
                cameraStateAdapter = CameraStateAdapter(CameraSessionLifecycleAdapter()),
            )
        val cameraUseCaseAdapter =
            androidx.camera.core.internal.CameraUseCaseAdapter(
                cameraInternalAdapter,
                null,
                AdapterCameraInfo(
                    cameraInternalAdapter.cameraInfoInternal,
                    CameraConfigs.defaultConfig(),
                ),
                null,
                CompositionSettings.DEFAULT,
                CompositionSettings.DEFAULT,
                FakeCameraCoordinator(),
                streamSpecsCalculator,
                useCaseConfigFactory,
            )
        adaptersToDetach.add(cameraUseCaseAdapter)
        return SessionInteropEndToEndHarness(
            useCaseManager = useCaseManager,
            cameraUseCaseAdapter = cameraUseCaseAdapter,
            createdBuilders = createdBuilders,
        )
    }

    private fun createBoundPreview(): Preview =
        Preview.Builder().build().apply {
            setSurfaceProvider(
                CameraXExecutors.directExecutor(),
                SurfaceTextureProvider.createSurfaceTextureProvider(),
            )
        }

    private fun createTestVideoUseCase(): FakeUseCase {
        val config =
            FakeUseCaseConfig.Builder()
                .setCaptureType(UseCaseConfigFactory.CaptureType.VIDEO_CAPTURE)
                .setSurfaceOccupancyPriority(0)
                .useCaseConfig
        return object : FakeUseCase(config, UseCaseConfigFactory.CaptureType.VIDEO_CAPTURE) {
                override fun getUseCaseConfigBuilder(
                    config: androidx.camera.core.impl.Config
                ): UseCaseConfig.Builder<*, *, *> =
                    FakeUseCaseConfig.Builder(config)
                        .setCaptureType(UseCaseConfigFactory.CaptureType.VIDEO_CAPTURE)
                        .setSessionOptionUnpacker(
                            CameraUseCaseAdapter.DefaultSessionOptionsUnpacker
                        )
                        .setCaptureOptionUnpacker(
                            CameraUseCaseAdapter.DefaultCaptureOptionsUnpacker.INSTANCE
                        )

                override fun onSuggestedStreamSpecUpdated(
                    primaryStreamSpec: StreamSpec,
                    secondaryStreamSpec: StreamSpec?,
                ): StreamSpec {
                    val surfaceTexture = SurfaceTexture(0)
                    val rawSurface = Surface(surfaceTexture)
                    val surface =
                        ImmediateSurface(
                                rawSurface,
                                primaryStreamSpec.resolution,
                                ImageFormatConstants.INTERNAL_DEFINED_IMAGE_FORMAT_PRIVATE,
                            )
                            .apply {
                                setContainerClass(MediaCodec::class.java)
                                terminationFuture.addListener(
                                    {
                                        rawSurface.release()
                                        surfaceTexture.release()
                                    },
                                    CameraXExecutors.directExecutor(),
                                )
                            }
                            .also { testSurfacesToClose.add(it) }
                    val sessionConfig =
                        SessionConfig.Builder.createFrom(
                                currentConfig,
                                primaryStreamSpec.resolution,
                            )
                            .addSurface(surface, primaryStreamSpec.dynamicRange)
                            .build()
                    updateSessionConfigForTesting(sessionConfig)
                    notifyActiveForTesting()
                    return primaryStreamSpec
                }
            }
            .apply { supportedEffectTargets = setOf(CameraEffect.VIDEO_CAPTURE) }
    }

    private fun dispatchSequenceCompleted(request: Request, testScope: TestScope) {
        val mockSession = mock(CameraCaptureSession::class.java)
        val mockCaptureRequest = mock(CaptureRequest::class.java)
        val delegate = FakeRequestMetadata(request = request)
        val metadata =
            object : RequestMetadata by delegate {
                @Suppress("UNCHECKED_CAST")
                override fun <T : Any> unwrapAs(type: Class<T>): T? =
                    when (type) {
                        CameraCaptureSession::class.java -> mockSession as T
                        CaptureRequest::class.java -> mockCaptureRequest as T
                        else -> delegate.unwrapAs(type)
                    }
            }
        request.listeners.forEach { listener ->
            listener.onRequestSequenceCompleted(metadata, CameraFrameNumber(1L))
        }
        testScope.testScheduler.advanceUntilIdle()
    }

    @Test
    fun setEnabledUseCases_filtersRunningUseCasesAndNotifiesControls() = runTest {
        initializeUseCaseThreads(this)
        val notifiedRunningUseCases = mutableListOf<Set<UseCase>>()
        val fakeControl =
            object : UseCaseCameraControl, UseCaseManager.RunningUseCasesChangeListener {
                override var requestControl: UseCaseCameraRequestControl? = null

                override fun reset() {}

                override fun onRunningUseCasesChanged(runningUseCases: Set<UseCase>) {
                    notifiedRunningUseCases.add(runningUseCases)
                }
            }
        val useCaseManager = createUseCaseManager(controls = setOf(fakeControl))
        val preview = createPreview()
        val imageCapture = createImageCapture()

        useCaseManager.setEnabledUseCases(listOf(preview))
        useCaseManager.attach(listOf(preview, imageCapture))
        useCaseManager.activate(preview)
        useCaseManager.activate(imageCapture)

        assertThat(useCaseManager.getRunningUseCasesForTest()).containsExactly(preview)
        assertThat(notifiedRunningUseCases.last()).containsExactly(preview)

        val switchDeferred = useCaseManager.setEnabledUseCases(listOf(preview, imageCapture))
        assertThat(switchDeferred).isNotNull()
        switchDeferred!!.await()

        assertThat(useCaseManager.getRunningUseCasesForTest())
            .containsExactly(preview, imageCapture)
        assertThat(notifiedRunningUseCases.last()).containsExactly(preview, imageCapture)
    }

    @Test
    fun setEnabledUseCases_supersedesPendingSwitchWithOperationCanceledException() = runTest {
        initializeUseCaseThreads(this)
        val useCaseCameraBuilder = FakeUseCaseCameraComponentBuilder()
        val useCaseManager =
            createUseCaseManager(
                useCaseCameraComponentBuilderProvider =
                    Provider<UseCaseCameraComponent.Builder> { useCaseCameraBuilder }
            )
        val preview = createPreview()
        val imageCapture = createImageCapture()

        useCaseManager.setEnabledUseCases(listOf(preview))
        useCaseManager.attach(listOf(preview, imageCapture))
        useCaseManager.activate(preview)
        useCaseManager.activate(imageCapture)

        val firstJob = kotlinx.coroutines.CompletableDeferred<Unit>()
        useCaseCameraBuilder.fakeUseCaseCamera.updateRepeatingRequestResult = firstJob
        val firstSwitch = useCaseManager.setEnabledUseCases(listOf(preview, imageCapture))!!
        assertThat(firstSwitch.isCompleted).isFalse()

        val secondJob = kotlinx.coroutines.CompletableDeferred(Unit)
        useCaseCameraBuilder.fakeUseCaseCamera.updateRepeatingRequestResult = secondJob
        val secondSwitch = useCaseManager.setEnabledUseCases(listOf(preview))!!
        secondSwitch.await()

        assertThat(firstSwitch.isCancelled).isTrue()
        assertThat(firstSwitch.getCompletionExceptionOrNull())
            .isInstanceOf(androidx.camera.core.CameraControl.OperationCanceledException::class.java)
    }

    @Test
    fun setEnabledUseCases_withInitialImageCaptureOnly_doesNotRecreateGraphOnSwitch() = runTest {
        initializeUseCaseThreads(this)
        val useCaseCameraBuilder = FakeUseCaseCameraComponentBuilder()
        val useCaseManager =
            createUseCaseManager(
                useCaseCameraComponentBuilderProvider =
                    Provider<UseCaseCameraComponent.Builder> { useCaseCameraBuilder }
            )
        val preview = createPreview()
        val imageCapture = createImageCapture()

        useCaseManager.setEnabledUseCases(listOf(imageCapture))
        useCaseManager.attach(listOf(preview, imageCapture))
        useCaseManager.activate(preview)
        useCaseManager.activate(imageCapture)

        assertThat(useCaseManager.getRunningUseCasesForTest().map { it::class.java })
            .containsExactly(ImageCapture::class.java, MeteringRepeating::class.java)

        useCaseCameraBuilder.buildInvocationCount = 0

        // Switching to preview + imageCapture excludes MeteringRepeating from runningUseCases
        // without detaching it or recreating the CameraGraph.
        useCaseManager.setEnabledUseCases(listOf(preview, imageCapture))!!.await()

        assertThat(useCaseCameraBuilder.buildInvocationCount).isEqualTo(0)
        assertThat(useCaseManager.getRunningUseCasesForTest())
            .containsExactly(preview, imageCapture)

        // Switching back to imageCapture alone re-includes MeteringRepeating without recreating the
        // CameraGraph.
        useCaseManager.setEnabledUseCases(listOf(imageCapture))!!.await()

        assertThat(useCaseCameraBuilder.buildInvocationCount).isEqualTo(0)
        assertThat(useCaseManager.getRunningUseCasesForTest().map { it::class.java })
            .containsExactly(ImageCapture::class.java, MeteringRepeating::class.java)
    }

    @Test
    fun setEnabledUseCases_fromPreviewToImageCaptureAndBack_doesNotRecreateGraph() = runTest {
        initializeUseCaseThreads(this)
        val useCaseCameraBuilder = FakeUseCaseCameraComponentBuilder()
        val useCaseManager =
            createUseCaseManager(
                useCaseCameraComponentBuilderProvider =
                    Provider<UseCaseCameraComponent.Builder> { useCaseCameraBuilder }
            )
        val preview = createPreview()
        val imageCapture = createImageCapture()

        useCaseManager.setEnabledUseCases(listOf(preview))
        useCaseManager.attach(listOf(preview, imageCapture))
        useCaseManager.activate(preview)
        useCaseManager.activate(imageCapture)

        assertThat(useCaseManager.getRunningUseCasesForTest()).containsExactly(preview)
        useCaseCameraBuilder.buildInvocationCount = 0

        // Switch from [preview] -> [imageCapture]: MeteringRepeating is already attached up-front.
        useCaseManager.setEnabledUseCases(listOf(imageCapture))!!.await()
        assertThat(useCaseCameraBuilder.buildInvocationCount).isEqualTo(0)
        assertThat(useCaseManager.getRunningUseCasesForTest().map { it::class.java })
            .containsExactly(ImageCapture::class.java, MeteringRepeating::class.java)

        // Switch from [imageCapture] -> [preview, imageCapture]: MeteringRepeating is excluded from
        // runningUseCases without tearing down the CameraGraph.
        useCaseManager.setEnabledUseCases(listOf(preview, imageCapture))!!.await()
        assertThat(useCaseCameraBuilder.buildInvocationCount).isEqualTo(0)
        assertThat(useCaseManager.getRunningUseCasesForTest())
            .containsExactly(preview, imageCapture)

        // Switch back to [preview]: still zero CameraGraph recreations.
        useCaseManager.setEnabledUseCases(listOf(preview))!!.await()
        assertThat(useCaseCameraBuilder.buildInvocationCount).isEqualTo(0)
        assertThat(useCaseManager.getRunningUseCasesForTest()).containsExactly(preview)
    }

    @Test
    fun detachAllUseCases_withDynamicSwitchMeteringRepeating_removesMeteringRepeatingAndClosesCamera() =
        runTest {
            initializeUseCaseThreads(this)
            val useCaseManager = createUseCaseManager()
            val preview = createPreview()
            val imageCapture = createImageCapture()

            useCaseManager.setEnabledUseCases(listOf(imageCapture))
            useCaseManager.attach(listOf(preview, imageCapture))
            useCaseManager.activate(preview)
            useCaseManager.activate(imageCapture)
            assertThat(useCaseManager.camera).isNotNull()
            assertThat(useCaseManager.getRunningUseCasesForTest().map { it::class.java })
                .containsExactly(ImageCapture::class.java, MeteringRepeating::class.java)

            // Detaching all app UseCases (e.g. Lifecycle ON_STOP) must also remove
            // MeteringRepeating and close the UseCaseCamera.
            useCaseManager.detach(listOf(preview, imageCapture))

            assertThat(useCaseManager.camera).isNull()
            assertThat(useCaseManager.getRunningUseCasesForTest()).isEmpty()
        }

    @Test
    fun setEnabledUseCases_whenMeteringRepeatingCombinationUnsupported_throwsIllegalArgumentException() =
        runTest {
            initializeUseCaseThreads(this)
            val useCaseManager =
                createUseCaseManager(
                    characteristicsMap =
                        mapOf(
                            CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP to
                                streamConfigurationMap,
                            CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL to
                                CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY,
                        )
                )
            val preview = createPreview()
            val imageCapture = createImageCapture()
            val imageAnalysis =
                ImageAnalysis.Builder()
                    .setCaptureOptionUnpacker(
                        CameraUseCaseAdapter.DefaultCaptureOptionsUnpacker.INSTANCE
                    )
                    .setSessionOptionUnpacker(CameraUseCaseAdapter.DefaultSessionOptionsUnpacker)
                    .build()
                    .apply {
                        setAnalyzer(useCaseThreads.backgroundExecutor) { image -> image.close() }
                        simulateActivation()
                        useCaseList.add(this)
                    }
            // On a LEGACY device, PRIV (Preview) + YUV (ImageAnalysis) + JPEG (ImageCapture) is
            // supported, but adding a 2nd PRIV stream (MeteringRepeating) is not supported.
            useCaseManager.attach(listOf(preview, imageCapture, imageAnalysis))
            useCaseManager.activate(preview)
            useCaseManager.activate(imageCapture)
            useCaseManager.activate(imageAnalysis)

            assertThrows<IllegalArgumentException> {
                useCaseManager.setEnabledUseCases(listOf(imageCapture))
            }
        }

    @Test
    fun attach_whenInitialEnabledUseCasesRequiresMeteringRepeatingButUnsupported_keepsRepeatingUseCase() =
        runTest {
            initializeUseCaseThreads(this)
            val useCaseManager =
                createUseCaseManager(
                    characteristicsMap =
                        mapOf(
                            CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP to
                                streamConfigurationMap,
                            CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL to
                                CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY,
                        )
                )
            val preview = createPreview()
            val imageCapture = createImageCapture()
            val imageAnalysis =
                ImageAnalysis.Builder()
                    .setCaptureOptionUnpacker(
                        CameraUseCaseAdapter.DefaultCaptureOptionsUnpacker.INSTANCE
                    )
                    .setSessionOptionUnpacker(CameraUseCaseAdapter.DefaultSessionOptionsUnpacker)
                    .build()
                    .apply {
                        setAnalyzer(useCaseThreads.backgroundExecutor) { image -> image.close() }
                        simulateActivation()
                        useCaseList.add(this)
                    }

            useCaseManager.setEnabledUseCases(listOf(imageCapture))
            useCaseManager.attach(listOf(preview, imageCapture, imageAnalysis))
            useCaseManager.activate(preview)
            useCaseManager.activate(imageCapture)
            useCaseManager.activate(imageAnalysis)

            // Since MeteringRepeating cannot be added on LEGACY alongside PRIV + YUV + JPEG, one
            // configured repeating UseCase (preview) is kept running so the capture session retains
            // a repeating stream.
            assertThat(useCaseManager.getRunningUseCasesForTest())
                .containsExactly(preview, imageCapture)
        }

    @Test
    fun setInitialEnabledUseCases_withAllUseCases_preAttachesMeteringRepeatingAndAvoidsGraphRecreation() =
        runTest {
            initializeUseCaseThreads(this)
            val useCaseCameraBuilder = FakeUseCaseCameraComponentBuilder()
            val useCaseManager =
                createUseCaseManager(
                    useCaseCameraComponentBuilderProvider =
                        Provider<UseCaseCameraComponent.Builder> { useCaseCameraBuilder }
                )
            val preview = createPreview()
            val imageCapture = createImageCapture()

            useCaseManager.setEnabledUseCases(listOf(preview, imageCapture))
            useCaseManager.attach(listOf(preview, imageCapture))
            useCaseManager.activate(preview)
            useCaseManager.activate(imageCapture)

            assertThat(useCaseManager.getRunningUseCasesForTest())
                .containsExactly(preview, imageCapture)
            useCaseCameraBuilder.buildInvocationCount = 0

            // Switching to imageCapture alone does not recreate the CameraGraph because
            // setEnabledUseCases(preview, imageCapture) before attach pre-configured
            // MeteringRepeating.
            useCaseManager.setEnabledUseCases(listOf(imageCapture))!!.await()

            assertThat(useCaseCameraBuilder.buildInvocationCount).isEqualTo(0)
            assertThat(useCaseManager.getRunningUseCasesForTest().map { it::class.java })
                .containsExactly(ImageCapture::class.java, MeteringRepeating::class.java)
        }

    @Test
    fun setEnabledUseCases_whenCameraNotActive_returnsNullWithoutMutatingEnabledSet() = runTest {
        initializeUseCaseThreads(this)
        val useCaseManager = createUseCaseManager()
        val preview = createPreview()
        val imageCapture = createImageCapture()

        useCaseManager.setCameraGraphCreationMode(createImmediately = false)
        useCaseManager.setEnabledUseCases(listOf(preview))
        useCaseManager.attach(listOf(preview, imageCapture))
        useCaseManager.activate(preview)
        useCaseManager.activate(imageCapture)
        assertThat(useCaseManager.camera).isNull()

        val result = useCaseManager.setEnabledUseCases(listOf(preview, imageCapture))
        assertThat(result).isNull()

        // Starting deferred creation now uses the original [preview] enabled subset because the
        // failed switch while `camera == null` was not retained.
        useCaseManager.setCameraGraphCreationMode(createImmediately = true)
        assertThat(useCaseManager.getRunningUseCasesForTest()).containsExactly(preview)
    }

    @Test
    fun rapidSetEnabledUseCasesAndBindUnbindStress_cancelsInFlightAndSettlesCleanly() = runTest {
        initializeUseCaseThreads(this)
        val useCaseCameraBuilder = FakeUseCaseCameraComponentBuilder()
        val useCaseManager =
            createUseCaseManager(
                useCaseCameraComponentBuilderProvider =
                    Provider<UseCaseCameraComponent.Builder> { useCaseCameraBuilder }
            )
        val preview = createPreview()
        val imageCapture = createImageCapture()

        useCaseManager.setEnabledUseCases(listOf(preview))
        useCaseManager.attach(listOf(preview, imageCapture))
        useCaseManager.activate(preview)
        useCaseManager.activate(imageCapture)
        useCaseCameraBuilder.buildInvocationCount = 0

        // Issue 20 rapid back-to-back switches while repeating updates are in-flight.
        val deferreds = mutableListOf<kotlinx.coroutines.Deferred<Unit>>()
        val jobs = mutableListOf<kotlinx.coroutines.CompletableDeferred<Unit>>()
        for (i in 0 until 20) {
            val job = kotlinx.coroutines.CompletableDeferred<Unit>()
            jobs.add(job)
            useCaseCameraBuilder.fakeUseCaseCamera.updateRepeatingRequestResult = job
            val target = if (i % 2 == 0) listOf(preview, imageCapture) else listOf(preview)
            deferreds.add(useCaseManager.setEnabledUseCases(target)!!)
        }

        // First 19 switches must immediately be cancelled with OperationCanceledException.
        for (i in 0 until 19) {
            assertThat(deferreds[i].isCancelled).isTrue()
            assertThat(deferreds[i].getCompletionExceptionOrNull())
                .isInstanceOf(
                    androidx.camera.core.CameraControl.OperationCanceledException::class.java
                )
        }
        assertThat(deferreds[19].isCompleted).isFalse()

        // Complete the final repeating request update; the 20th switch completes normally and zero
        // CameraGraph recreations occurred.
        jobs[19].complete(Unit)
        deferreds[19].await()
        assertThat(useCaseCameraBuilder.buildInvocationCount).isEqualTo(0)
        assertThat(useCaseManager.getRunningUseCasesForTest()).containsExactly(preview)

        // Start another switch and immediately detach before it completes; the in-flight switch
        // must fail with OperationCanceledException.
        val inFlightJob = kotlinx.coroutines.CompletableDeferred<Unit>()
        useCaseCameraBuilder.fakeUseCaseCamera.updateRepeatingRequestResult = inFlightJob
        val switchBeforeUnbind = useCaseManager.setEnabledUseCases(listOf(preview, imageCapture))!!
        assertThat(switchBeforeUnbind.isCompleted).isFalse()

        useCaseManager.detach(listOf(preview, imageCapture))

        assertThat(switchBeforeUnbind.isCancelled).isTrue()
        assertThat(switchBeforeUnbind.getCompletionExceptionOrNull())
            .isInstanceOf(androidx.camera.core.CameraControl.OperationCanceledException::class.java)
    }

    @Test
    fun setEnabledUseCases_withVideoUseCase_managesMeteringRepeatingWithoutRecreatingCameraGraph() =
        runTest {
            initializeUseCaseThreads(this)
            val useCaseCameraBuilder = FakeUseCaseCameraComponentBuilder()
            val useCaseManager =
                createUseCaseManager(
                    useCaseCameraComponentBuilderProvider =
                        Provider<UseCaseCameraComponent.Builder> { useCaseCameraBuilder }
                )
            val preview = createPreview()
            val imageCapture = createImageCapture()
            val videoSurface = createTestDeferrableSurface(MediaCodec::class.java)
            val videoUseCase =
                FakeUseCase().apply {
                    simulateActivation()
                    updateSessionConfigForTesting(
                        SessionConfig.Builder()
                            .setTemplateType(TEMPLATE_RECORD)
                            .addSurface(videoSurface)
                            .build()
                    )
                    useCaseList.add(this)
                }

            // 1. Preview (PRIV) + Video (PRIV): disabling Video keeps Preview running without
            // recreating the CameraGraph, while disabling Preview is rejected because a 3rd PRIV
            // stream (MeteringRepeating: PRIV + PRIV + PRIV) is not supported by Camera2 tables.
            useCaseManager.setEnabledUseCases(listOf(preview, videoUseCase))
            useCaseManager.attach(listOf(preview, videoUseCase))
            useCaseManager.activate(preview)
            useCaseManager.activate(videoUseCase)
            useCaseCameraBuilder.buildInvocationCount = 0

            assertThat(useCaseManager.getRunningUseCasesForTest())
                .containsExactly(preview, videoUseCase)

            useCaseManager.setEnabledUseCases(listOf(preview))!!.await()
            assertThat(useCaseCameraBuilder.buildInvocationCount).isEqualTo(0)
            assertThat(useCaseManager.getRunningUseCasesForTest()).containsExactly(preview)

            assertThrows<IllegalArgumentException> {
                useCaseManager.setEnabledUseCases(listOf(videoUseCase))
            }

            useCaseManager.setEnabledUseCases(listOf(preview, videoUseCase))!!.await()
            assertThat(useCaseCameraBuilder.buildInvocationCount).isEqualTo(0)
            assertThat(useCaseManager.getRunningUseCasesForTest())
                .containsExactly(preview, videoUseCase)

            useCaseManager.detach(listOf(preview, videoUseCase))

            // 2. ImageCapture (JPEG) + Video (PRIV): MeteringRepeating (PRIV) is pre-attached
            // (JPEG + PRIV + PRIV) and automatically included when switching to [imageCapture]
            // (Video disabled) or [videoUseCase] (ImageCapture disabled) with zero CameraGraph
            // recreations.
            useCaseManager.setEnabledUseCases(listOf(imageCapture, videoUseCase))
            useCaseManager.attach(listOf(imageCapture, videoUseCase))
            useCaseManager.activate(imageCapture)
            useCaseManager.activate(videoUseCase)
            useCaseCameraBuilder.buildInvocationCount = 0

            assertThat(useCaseManager.getRunningUseCasesForTest())
                .containsExactly(imageCapture, videoUseCase)

            // Disabling videoUseCase includes MeteringRepeating alongside imageCapture.
            useCaseManager.setEnabledUseCases(listOf(imageCapture))!!.await()
            assertThat(useCaseCameraBuilder.buildInvocationCount).isEqualTo(0)
            assertThat(useCaseManager.getRunningUseCasesForTest().map { it::class.java })
                .containsExactly(ImageCapture::class.java, MeteringRepeating::class.java)

            // Disabling imageCapture includes MeteringRepeating alongside videoUseCase.
            useCaseManager.setEnabledUseCases(listOf(videoUseCase))!!.await()
            assertThat(useCaseCameraBuilder.buildInvocationCount).isEqualTo(0)
            assertThat(useCaseManager.getRunningUseCasesForTest().map { it::class.java })
                .containsExactly(FakeUseCase::class.java, MeteringRepeating::class.java)

            videoSurface.close()
        }

    @Test
    fun setEnabledUseCases_whenBoundWithoutInitialEnabledUseCases_addsMeteringRepeatingAndUpdatesOnce() =
        runTest {
            initializeUseCaseThreads(this)
            val useCaseCameraBuilder = FakeUseCaseCameraComponentBuilder()
            val notifiedRunningUseCases = mutableListOf<Set<UseCase>>()
            val listenerControl =
                object : UseCaseCameraControl, UseCaseManager.RunningUseCasesChangeListener {
                    override var requestControl: UseCaseCameraRequestControl? = null

                    override fun reset() {}

                    override fun onRunningUseCasesChanged(runningUseCases: Set<UseCase>) {
                        notifiedRunningUseCases.add(runningUseCases)
                    }
                }
            val useCaseManager =
                createUseCaseManager(
                    controls = setOf(listenerControl),
                    useCaseCameraComponentBuilderProvider =
                        Provider<UseCaseCameraComponent.Builder> { useCaseCameraBuilder },
                )
            val preview = createPreview()
            val imageCapture = createImageCapture()

            // Attach and activate without setInitialEnabledUseCases; MeteringRepeating is NOT
            // pre-attached because Preview provides a repeating stream.
            useCaseManager.attach(listOf(preview, imageCapture))
            useCaseManager.activate(preview)
            useCaseManager.activate(imageCapture)
            assertThat(useCaseManager.getRunningUseCasesForTest())
                .containsExactly(preview, imageCapture)

            useCaseCameraBuilder.buildInvocationCount = 0
            notifiedRunningUseCases.clear()

            // Dynamically switch to [imageCapture] alone: addRepeatingUseCase() recreates the
            // session once with MeteringRepeating already in activeUseCases, and
            // updateRunningUseCases is invoked only once with [imageCapture, meteringRepeating]
            // (never including preview as a fallback).
            useCaseManager.setEnabledUseCases(listOf(imageCapture))!!.await()

            assertThat(useCaseCameraBuilder.buildInvocationCount).isEqualTo(1)
            assertThat(notifiedRunningUseCases).hasSize(1)
            assertThat(notifiedRunningUseCases.single().map { it::class.java })
                .containsExactly(ImageCapture::class.java, MeteringRepeating::class.java)
        }

    @Test
    fun setSessionInteropConfig_preservesTemplateCallbacksAndParametersAcrossEnabledUseCaseSwitches() =
        runTest {
            initializeUseCaseThreads(this)
            val useCaseCameraBuilder = FakeUseCaseCameraComponentBuilder()
            val useCaseManager =
                createUseCaseManager(
                    useCaseCameraComponentBuilderProvider =
                        Provider<UseCaseCameraComponent.Builder> { useCaseCameraBuilder }
                )
            val preview = createPreview()
            val imageCapture = createImageCapture()
            val repeatingCallback =
                object : android.hardware.camera2.CameraCaptureSession.CaptureCallback() {}

            val interopConfig =
                androidx.camera.core.impl.MutableOptionsBundle.create().apply {
                    insertOption(
                        Camera2ImplConfig.TEMPLATE_TYPE_OPTION,
                        android.hardware.camera2.CameraDevice.TEMPLATE_MANUAL,
                    )
                    insertOption(
                        Camera2ImplConfig.SESSION_REPEATING_CAPTURE_CALLBACK_OPTION,
                        repeatingCallback,
                    )
                    insertOption(
                        android.hardware.camera2.CaptureRequest.CONTROL_EFFECT_MODE
                            .createSessionParameterOption(),
                        androidx.camera.core.impl.Config.OptionPriority.ALWAYS_OVERRIDE,
                        android.hardware.camera2.CaptureRequest.CONTROL_EFFECT_MODE_MONO,
                    )
                    insertOption(
                        android.hardware.camera2.CaptureRequest.CONTROL_AE_MODE
                            .createCaptureRequestOption(),
                        androidx.camera.core.impl.Config.OptionPriority.ALWAYS_OVERRIDE,
                        android.hardware.camera2.CaptureRequest.CONTROL_AE_MODE_OFF,
                    )
                }

            useCaseManager.setSessionInteropConfig(interopConfig)
            useCaseManager.setEnabledUseCases(listOf(preview))
            useCaseManager.attach(listOf(preview, imageCapture))
            useCaseManager.activate(preview)
            useCaseManager.activate(imageCapture)

            // 1. Neither preview nor imageCapture has sessionInteropConfig merged into its
            // UseCaseConfig, so ImageCapture's one-shot still capture config never inherits the
            // session repeating callback or template.
            assertThat(
                    imageCapture.currentConfig.containsOption(
                        Camera2ImplConfig.SESSION_REPEATING_CAPTURE_CALLBACK_OPTION
                    )
                )
                .isFalse()
            assertThat(
                    imageCapture.currentConfig.containsOption(
                        Camera2ImplConfig.TEMPLATE_TYPE_OPTION
                    )
                )
                .isFalse()

            // 2. When switching to [imageCapture] alone (runningUseCases = [imageCapture,
            // meteringRepeating]), SessionConfigAdapter with sessionInteropConfig preserves
            // TEMPLATE_MANUAL (not clobbered by MeteringRepeating's TEMPLATE_PREVIEW),
            // repeatingCaptureCallback, sessionParameters, and captureRequest options.
            useCaseManager.setEnabledUseCases(listOf(imageCapture))!!.await()
            val runningUseCases = useCaseManager.getRunningUseCasesForTest()
            assertThat(runningUseCases.map { it::class.java })
                .containsExactly(ImageCapture::class.java, MeteringRepeating::class.java)

            val runningAdapter =
                SessionConfigAdapter(
                    runningUseCases,
                    isPrimary = true,
                    sessionInteropConfig = interopConfig,
                )
            val resolvedSessionConfig = runningAdapter.getValidSessionConfigOrNull()!!
            assertThat(resolvedSessionConfig.templateType)
                .isEqualTo(android.hardware.camera2.CameraDevice.TEMPLATE_MANUAL)
            assertThat(resolvedSessionConfig.repeatingCameraCaptureCallbacks).isNotEmpty()

            val graphConfig =
                useCaseManager.createUseCaseCameraConfig(runningAdapter, null).cameraGraphConfig
            assertThat(graphConfig.sessionTemplate)
                .isEqualTo(
                    androidx.camera.camera2.pipe.RequestTemplate(
                        android.hardware.camera2.CameraDevice.TEMPLATE_MANUAL
                    )
                )
            assertThat(
                    graphConfig.sessionParameters[
                            android.hardware.camera2.CaptureRequest.CONTROL_EFFECT_MODE]
                )
                .isEqualTo(android.hardware.camera2.CaptureRequest.CONTROL_EFFECT_MODE_MONO)
            assertThat(
                    graphConfig.sessionParameters[
                            android.hardware.camera2.CaptureRequest.CONTROL_AE_MODE]
                )
                .isEqualTo(android.hardware.camera2.CaptureRequest.CONTROL_AE_MODE_OFF)
        }

    @Test
    @Config(shadows = [TestShadowWindowManager::class])
    fun videoOnly60Fps_attachesFpsCompatibleMeteringRepeating() = runTest {
        initializeUseCaseThreads(this)
        val useCaseManager = createFpsUseCaseManager()
        val video60Fps = createVideoUseCase(Range(60, 60))

        useCaseManager.attach(listOf(video60Fps))
        useCaseManager.activate(video60Fps)

        val runningUseCases = useCaseManager.getRunningUseCasesForTest()
        val meteringRepeating = runningUseCases.filterIsInstance<MeteringRepeating>().single()
        assertThat(meteringRepeating.attachedSurfaceResolution).isEqualTo(Size(1280, 720))
        assertThat(meteringRepeating.sessionConfig.expectedFrameRateRange)
            .isEqualTo(StreamSpec.FRAME_RATE_RANGE_UNSPECIFIED)
        val graphConfig =
            useCaseManager
                .createUseCaseCameraConfig(SessionConfigAdapter(runningUseCases), null)
                .cameraGraphConfig
        assertThat(graphConfig.sessionParameters[CONTROL_AE_TARGET_FPS_RANGE])
            .isEqualTo(Range(60, 60))
    }

    @Test
    @Config(shadows = [TestShadowWindowManager::class])
    fun meteringRepeatingColorSpaceUpdates_whenImageCaptureReboundWithDifferentColorSpace() =
        runTest {
            initializeUseCaseThreads(this)
            val useCaseManager = createFpsUseCaseManager()
            val imageCaptureUnspecified =
                createImageCaptureWithStreamSpec(
                    colorSpace = androidx.camera.core.ColorSpace.UNSPECIFIED
                )

            useCaseManager.attach(listOf(imageCaptureUnspecified))
            useCaseManager.activate(imageCaptureUnspecified)
            val meteringRepeating =
                useCaseManager
                    .getRunningUseCasesForTest()
                    .filterIsInstance<MeteringRepeating>()
                    .single()
            assertThat(meteringRepeating.sessionConfig.colorSpace)
                .isEqualTo(androidx.camera.core.ColorSpace.UNSPECIFIED)
            val initialSurface = meteringRepeating.sessionConfig.surfaces.single()

            // Re-binding an ImageCapture with SRGB updates MeteringRepeating's session colorSpace.
            val imageCaptureSrgb =
                createImageCaptureWithStreamSpec(colorSpace = androidx.camera.core.ColorSpace.SRGB)
            useCaseManager.attach(listOf(imageCaptureSrgb))
            useCaseManager.activate(imageCaptureSrgb)
            useCaseManager.detach(listOf(imageCaptureUnspecified))

            assertThat(meteringRepeating.attachedStreamSpec?.colorSpace)
                .isEqualTo(androidx.camera.core.ColorSpace.SRGB)
            assertThat(meteringRepeating.sessionConfig.colorSpace)
                .isEqualTo(androidx.camera.core.ColorSpace.SRGB)
            assertThat(initialSurface.terminationFuture.isDone).isTrue()
        }

    @Test
    @Config(shadows = [TestShadowWindowManager::class])
    fun meteringRepeatingResolutionUpdatesBidirectionally_acrossPartialRebind() = runTest {
        initializeUseCaseThreads(this)
        val useCaseManager = createFpsUseCaseManager()
        val imageCapture = createImageCaptureWithStreamSpec()

        // 1. ImageCapture alone binds MeteringRepeating at 640x480.
        useCaseManager.attach(listOf(imageCapture))
        useCaseManager.activate(imageCapture)
        val meteringRepeating =
            useCaseManager
                .getRunningUseCasesForTest()
                .filterIsInstance<MeteringRepeating>()
                .single()
        assertThat(meteringRepeating.attachedSurfaceResolution).isEqualTo(Size(640, 480))
        val vgaSurface = meteringRepeating.sessionConfig.surfaces.single()

        // 2. Attaching a 60 FPS VideoCapture upgrades MeteringRepeating to 1280x720.
        val video60Fps = createVideoUseCase(Range(60, 60))
        useCaseManager.attach(listOf(video60Fps))
        useCaseManager.activate(video60Fps)
        assertThat(meteringRepeating.attachedSurfaceResolution).isEqualTo(Size(1280, 720))
        assertThat(vgaSurface.terminationFuture.isDone).isTrue()
        val hdSurface = meteringRepeating.sessionConfig.surfaces.single()

        // 3. Detaching the VideoCapture shrinks MeteringRepeating back to 640x480.
        useCaseManager.detach(listOf(video60Fps))
        assertThat(meteringRepeating.attachedSurfaceResolution).isEqualTo(Size(640, 480))
        assertThat(hdSurface.terminationFuture.isDone).isTrue()
    }

    @Test
    @Config(shadows = [TestShadowWindowManager::class])
    fun staleInherited30Fps_isIgnored_whenAttaching60FpsVideo() = runTest {
        initializeUseCaseThreads(this)
        val useCaseManager = createFpsUseCaseManager()
        // ImageCapture inherits the session's (30, 30) in its StreamSpec without requesting it.
        val preview30Fps = createPreviewWithTargetFrameRate(Range(30, 30))
        val imageCapture = createImageCaptureWithStreamSpec(Range(30, 30))
        useCaseManager.attach(listOf(preview30Fps, imageCapture))
        useCaseManager.activate(preview30Fps)
        useCaseManager.activate(imageCapture)

        useCaseManager.detach(listOf(preview30Fps))
        val meteringRepeating =
            useCaseManager
                .getRunningUseCasesForTest()
                .filterIsInstance<MeteringRepeating>()
                .single()
        assertThat(meteringRepeating.attachedSurfaceResolution).isEqualTo(Size(640, 480))

        val video60Fps = createVideoUseCase(Range(60, 60))
        useCaseManager.attach(listOf(video60Fps))
        useCaseManager.activate(video60Fps)

        assertThat(meteringRepeating.attachedSurfaceResolution).isEqualTo(Size(1280, 720))
        val validSessionConfig =
            SessionConfigAdapter(useCaseManager.getRunningUseCasesForTest())
                .getValidSessionConfigOrNull()
        assertThat(requireNotNull(validSessionConfig).expectedFrameRateRange)
            .isEqualTo(Range(60, 60))
    }

    @Test
    @Config(shadows = [TestShadowWindowManager::class])
    fun staleInherited60Fps_isIgnored_afterDetachingPreview() = runTest {
        initializeUseCaseThreads(this)
        val useCaseManager = createFpsUseCaseManager()
        // ImageCapture inherits the session's (60, 60) in its StreamSpec without requesting it.
        val preview60Fps = createPreviewWithTargetFrameRate(Range(60, 60))
        val imageCapture = createImageCaptureWithStreamSpec(Range(60, 60))
        useCaseManager.attach(listOf(preview60Fps, imageCapture))
        useCaseManager.activate(preview60Fps)
        useCaseManager.activate(imageCapture)

        useCaseManager.detach(listOf(preview60Fps))

        // MeteringRepeating is not pinned to the stale (60, 60) of the remaining ImageCapture.
        val meteringRepeating =
            useCaseManager
                .getRunningUseCasesForTest()
                .filterIsInstance<MeteringRepeating>()
                .single()
        assertThat(meteringRepeating.attachedSurfaceResolution).isEqualTo(Size(640, 480))
        assertThat(meteringRepeating.attachedStreamSpec?.expectedFrameRateRange)
            .isEqualTo(StreamSpec.FRAME_RATE_RANGE_UNSPECIFIED)
    }

    @Test
    @Config(shadows = [TestShadowWindowManager::class])
    fun keptSessionFpsVideo_retains60FpsMeteringRepeating_afterDetachingPreview() = runTest {
        initializeUseCaseThreads(this)
        val useCaseManager = createFpsUseCaseManager()
        val preview60Fps = createPreviewWithTargetFrameRate(Range(60, 60))
        // VideoUseCase carries (60, 60) via its SessionConfig without OPTION_TARGET_FRAME_RATE.
        val video60Fps = createVideoUseCase(Range(60, 60))
        useCaseManager.attach(listOf(preview60Fps, video60Fps))
        useCaseManager.activate(preview60Fps)
        useCaseManager.activate(video60Fps)

        useCaseManager.detach(listOf(preview60Fps))

        val meteringRepeating =
            useCaseManager
                .getRunningUseCasesForTest()
                .filterIsInstance<MeteringRepeating>()
                .single()
        assertThat(meteringRepeating.attachedSurfaceResolution).isEqualTo(Size(1280, 720))
    }

    @Test
    @Config(shadows = [TestShadowWindowManager::class])
    fun fastSwitch60Fps_preAttachesAndSwitchesToFpsCompatibleMeteringRepeating() = runTest {
        initializeUseCaseThreads(this)
        val useCaseManager = createFpsUseCaseManager()
        val preview60Fps = createPreviewWithTargetFrameRate(Range(60, 60))
        val imageCapture = createImageCaptureWithStreamSpec(Range(60, 60))

        useCaseManager.setEnabledUseCases(listOf(preview60Fps))
        useCaseManager.attach(listOf(preview60Fps, imageCapture))
        useCaseManager.activate(preview60Fps)
        useCaseManager.activate(imageCapture)
        assertThat(useCaseManager.getRunningUseCasesForTest()).containsExactly(preview60Fps)

        requireNotNull(useCaseManager.setEnabledUseCases(listOf(imageCapture))).await()

        val runningUseCases = useCaseManager.getRunningUseCasesForTest()
        val meteringRepeating = runningUseCases.filterIsInstance<MeteringRepeating>().single()
        assertThat(runningUseCases).containsExactly(imageCapture, meteringRepeating)
        assertThat(meteringRepeating.attachedSurfaceResolution).isEqualTo(Size(1280, 720))
    }

    @Test
    @Config(shadows = [TestShadowWindowManager::class])
    fun legacyAeFpsRangeQuirk_doesNotLeakOntoMeteringRepeating() = runTest {
        initializeUseCaseThreads(this)
        val useCaseManager =
            createFpsUseCaseManager(
                mapOf(
                    CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL to
                        CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY
                )
            )
        // With UNSPECIFIED app FPS, AeFpsRangeLegacyQuirk only sets (15, 30) on the UseCase's
        // SessionConfig, while its StreamSpec keeps UNSPECIFIED.
        val video =
            createVideoUseCase(
                StreamSpec.FRAME_RATE_RANGE_UNSPECIFIED,
                sessionFrameRateRange = Range(15, 30),
            )

        useCaseManager.attach(listOf(video))
        useCaseManager.activate(video)

        val runningUseCases = useCaseManager.getRunningUseCasesForTest()
        val meteringRepeating = runningUseCases.filterIsInstance<MeteringRepeating>().single()
        assertThat(meteringRepeating.attachedSurfaceResolution).isEqualTo(Size(640, 480))
        assertThat(meteringRepeating.attachedStreamSpec?.expectedFrameRateRange)
            .isEqualTo(StreamSpec.FRAME_RATE_RANGE_UNSPECIFIED)
        assertThat(meteringRepeating.sessionConfig.expectedFrameRateRange)
            .isEqualTo(StreamSpec.FRAME_RATE_RANGE_UNSPECIFIED)
        val graphConfig =
            useCaseManager
                .createUseCaseCameraConfig(SessionConfigAdapter(runningUseCases), null)
                .cameraGraphConfig
        assertThat(graphConfig.sessionParameters[CONTROL_AE_TARGET_FPS_RANGE])
            .isEqualTo(Range(15, 30))
    }

    @Test
    @Config(minSdk = 33, shadows = [TestShadowWindowManager::class])
    fun hlg10And60Fps_configuresMeteringRepeatingWithBoth() = runTest {
        initializeUseCaseThreads(this)
        val useCaseManager =
            createFpsUseCaseManager(
                mapOf(
                    REQUEST_AVAILABLE_DYNAMIC_RANGE_PROFILES to
                        DynamicRangeProfiles(
                            longArrayOf(
                                DynamicRangeProfiles.HLG10,
                                DynamicRangeProfiles.STANDARD or DynamicRangeProfiles.HLG10,
                                0L,
                            )
                        )
                ),
                capabilities =
                    intArrayOf(
                        REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR,
                        REQUEST_AVAILABLE_CAPABILITIES_DYNAMIC_RANGE_TEN_BIT,
                    ),
            )
        val imageCapture = createImageCapture()
        val hlgVideo60Fps =
            createVideoUseCase(Range(60, 60), dynamicRange = DynamicRange.HLG_10_BIT)

        useCaseManager.attach(listOf(imageCapture, hlgVideo60Fps))
        useCaseManager.activate(imageCapture)
        useCaseManager.activate(hlgVideo60Fps)

        val meteringRepeating =
            useCaseManager
                .getRunningUseCasesForTest()
                .filterIsInstance<MeteringRepeating>()
                .single()
        assertThat(meteringRepeating.attachedStreamSpec?.dynamicRange)
            .isEqualTo(DynamicRange.HLG_10_BIT)
        assertThat(meteringRepeating.attachedSurfaceResolution).isEqualTo(Size(1280, 720))
    }

    /**
     * Creates a [UseCaseManager] whose PRIVATE sizes support 60 FPS only at 1280x720 and above,
     * while 640x480 is limited to 30 FPS.
     */
    private fun createFpsUseCaseManager(
        extraCharacteristics: Map<CameraCharacteristics.Key<*>, Any?> = emptyMap(),
        capabilities: IntArray = intArrayOf(REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR),
    ): UseCaseManager {
        ShadowDisplayManager.changeDisplay(Display.DEFAULT_DISPLAY, "w1920dp-h1080dp")
        DisplayInfoManager.releaseInstance()
        val fpsMap =
            FakeCameraInfoAdapterCreator.createMockStreamConfigurationMap(
                mapOf(
                    Size(1920, 1080) to 16_666_666L,
                    Size(1280, 720) to 16_666_666L,
                    Size(640, 480) to 33_333_332L,
                )
            )
        return createUseCaseManager(
            characteristicsMap =
                mapOf(
                    CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP to fpsMap,
                    CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES to capabilities,
                ) + extraCharacteristics
        )
    }

    /** Creates a VideoCapture-like [FakeUseCase] with a non-repeating [MediaCodec] surface. */
    private fun createVideoUseCase(
        frameRateRange: Range<Int>,
        dynamicRange: DynamicRange = DynamicRange.SDR,
        sessionFrameRateRange: Range<Int> = frameRateRange,
    ): FakeUseCase {
        val videoSurface =
            createTestDeferrableSurface(MediaCodec::class.java).also { testSurfacesToClose.add(it) }
        return FakeUseCase().apply {
            bindToCamera(
                FakeCamera("0"),
                null,
                null,
                getDefaultConfig(
                    true,
                    CameraUseCaseAdapter(ApplicationProvider.getApplicationContext()),
                ),
            )
            updateSuggestedStreamSpec(
                StreamSpec.builder(Size(1280, 720))
                    .setDynamicRange(dynamicRange)
                    .setExpectedFrameRateRange(frameRateRange)
                    .build(),
                null,
            )
            updateSessionConfigForTesting(
                SessionConfig.Builder()
                    .setTemplateType(TEMPLATE_RECORD)
                    .setExpectedFrameRateRange(sessionFrameRateRange)
                    .addNonRepeatingSurface(videoSurface, dynamicRange)
                    .build()
            )
            useCaseList.add(this)
        }
    }

    private fun createImageCaptureWithStreamSpec(
        frameRateRange: Range<Int> = StreamSpec.FRAME_RATE_RANGE_UNSPECIFIED,
        colorSpace: androidx.camera.core.ColorSpace = androidx.camera.core.ColorSpace.UNSPECIFIED,
    ): ImageCapture =
        createImageCapture(activate = false).apply {
            bindToCamera(
                FakeCamera("0"),
                null,
                null,
                getDefaultConfig(
                    true,
                    CameraUseCaseAdapter(ApplicationProvider.getApplicationContext()),
                ),
            )
            updateSuggestedStreamSpec(
                StreamSpec.builder(Size(4000, 3000))
                    .setExpectedFrameRateRange(frameRateRange)
                    .setColorSpace(colorSpace)
                    .build(),
                null,
            )
        }

    private fun createPreviewWithTargetFrameRate(frameRateRange: Range<Int>): Preview =
        Preview.Builder()
            .setTargetFrameRate(frameRateRange)
            .setCaptureOptionUnpacker(CameraUseCaseAdapter.DefaultCaptureOptionsUnpacker.INSTANCE)
            .setSessionOptionUnpacker(CameraUseCaseAdapter.DefaultSessionOptionsUnpacker)
            .build()
            .apply {
                setSurfaceProvider(
                    CameraXExecutors.mainThreadExecutor(),
                    SurfaceTextureProvider.createSurfaceTextureProvider(),
                )
                bindToCamera(
                    FakeCamera("0"),
                    null,
                    null,
                    getDefaultConfig(
                        true,
                        CameraUseCaseAdapter(ApplicationProvider.getApplicationContext()),
                    ),
                )
                updateSuggestedStreamSpec(
                    StreamSpec.builder(Size(1920, 1080))
                        .setExpectedFrameRateRange(frameRateRange)
                        .build(),
                    null,
                )
                useCaseList.add(this)
            }

    @Test
    @Config(minSdk = Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    fun nativeExtensionMode_setsOperatingModeAndUpdatesOnModeSwitch() = runTest {
        initializeUseCaseThreads(this)
        val createdBuilders = mutableListOf<FakeUseCaseCameraComponentBuilder>()
        val useCaseManager =
            createUseCaseManager(
                useCaseCameraComponentBuilderProvider =
                    Provider {
                        FakeUseCaseCameraComponentBuilder().also { createdBuilders.add(it) }
                    }
            )

        useCaseManager.extensionMode = CameraExtensionMode.BOKEH
        useCaseManager.attach(listOf(createPreview()))

        assertThat(createdBuilders).hasSize(1)
        assertThat(createdBuilders[0].lastBuiltConfig!!.cameraGraphConfig.sessionMode)
            .isEqualTo(EXTENSION)
        assertThat(
                createdBuilders[0]
                    .lastBuiltConfig!!
                    .cameraGraphConfig
                    .sessionParameters[CameraPipeKeys.camera2ExtensionMode]
            )
            .isEqualTo(CameraExtensionCharacteristics.EXTENSION_BOKEH)

        // Switching mode updates the recreated CameraGraph operating mode parameter cleanly.
        useCaseManager.extensionMode = CameraExtensionMode.NIGHT
        useCaseManager.attach(listOf(createImageCapture()))
        assertThat(createdBuilders).hasSize(2)
        assertThat(createdBuilders[1].lastBuiltConfig!!.cameraGraphConfig.sessionMode)
            .isEqualTo(EXTENSION)
        assertThat(
                createdBuilders[1]
                    .lastBuiltConfig!!
                    .cameraGraphConfig
                    .sessionParameters[CameraPipeKeys.camera2ExtensionMode]
            )
            .isEqualTo(CameraExtensionCharacteristics.EXTENSION_NIGHT)

        // Switching back to NONE restores OperatingMode.NORMAL and clears extension parameter.
        useCaseManager.extensionMode = CameraExtensionMode.NONE
        useCaseManager.attach(listOf(createPreview()))
        assertThat(createdBuilders).hasSize(3)
        assertThat(createdBuilders[2].lastBuiltConfig!!.cameraGraphConfig.sessionMode)
            .isEqualTo(NORMAL)
        assertThat(
                createdBuilders[2]
                    .lastBuiltConfig!!
                    .cameraGraphConfig
                    .sessionParameters
                    .containsKey(CameraPipeKeys.camera2ExtensionMode)
            )
            .isFalse()
    }

    @Test
    @Config(maxSdk = Build.VERSION_CODES.S_V2)
    fun nativeExtensionMode_preApi33_fallsBackToNormalMode() = runTest {
        initializeUseCaseThreads(this)
        val createdBuilders = mutableListOf<FakeUseCaseCameraComponentBuilder>()
        val useCaseManager =
            createUseCaseManager(
                useCaseCameraComponentBuilderProvider =
                    Provider {
                        FakeUseCaseCameraComponentBuilder().also { createdBuilders.add(it) }
                    }
            )

        useCaseManager.extensionMode = CameraExtensionMode.BOKEH
        useCaseManager.attach(listOf(createPreview()))

        assertThat(createdBuilders).hasSize(1)
        val graphConfig = createdBuilders[0].lastBuiltConfig!!.cameraGraphConfig
        assertThat(graphConfig.sessionMode).isEqualTo(NORMAL)
        assertThat(graphConfig.sessionParameters[CameraPipeKeys.camera2ExtensionMode]).isNull()
    }

    @Test
    @Config(minSdk = Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    fun setExtensionStrength_enforcesActiveModeAndClamping() = runTest {
        initializeUseCaseThreads(this)
        val createdBuilders = mutableListOf<FakeUseCaseCameraComponentBuilder>()
        val useCaseManager =
            createUseCaseManager(
                useCaseCameraComponentBuilderProvider =
                    Provider {
                        FakeUseCaseCameraComponentBuilder().also { createdBuilders.add(it) }
                    }
            )

        // Before attaching any UseCaseCamera, setExtensionStrength is ignored.
        useCaseManager.extensionMode = CameraExtensionMode.HDR
        useCaseManager.setExtensionStrength(CameraExtensionMode.HDR, 50)

        useCaseManager.attach(listOf(createPreview()))
        val hdrCamera = createdBuilders.last().fakeUseCaseCamera

        // Matching mode forwards & clamps [0, 100]; mismatch & NONE ignored.
        useCaseManager.setExtensionStrength(CameraExtensionMode.BOKEH, 55)
        useCaseManager.setExtensionStrength(CameraExtensionMode.NONE, 66)
        useCaseManager.setExtensionStrength(CameraExtensionMode.HDR, 150)
        useCaseManager.setExtensionStrength(CameraExtensionMode.HDR, -10)
        useCaseManager.setExtensionStrength(CameraExtensionMode.HDR, 42)
        assertThat(hdrCamera.extensionStrengthCalls).containsExactly(100, 0, 42).inOrder()

        // Updating extensionMode without attaching does not leak new mode's strength to active
        // camera.
        useCaseManager.extensionMode = CameraExtensionMode.BOKEH
        useCaseManager.setExtensionStrength(CameraExtensionMode.BOKEH, 99)
        assertThat(hdrCamera.extensionStrengthCalls).containsExactly(100, 0, 42).inOrder()

        // Attaching recreates UseCaseCamera with BOKEH: BOKEH forwards & HDR is ignored.
        useCaseManager.attach(listOf(createPreview()))
        val bokehCamera = createdBuilders.last().fakeUseCaseCamera
        useCaseManager.setExtensionStrength(CameraExtensionMode.HDR, 15)
        useCaseManager.setExtensionStrength(CameraExtensionMode.BOKEH, 75)
        assertThat(bokehCamera.extensionStrengthCalls).containsExactly(75)

        // Clearing extensionMode and attaching disables further extension strength dispatches.
        useCaseManager.extensionMode = CameraExtensionMode.NONE
        useCaseManager.attach(listOf(createPreview()))
        val normalCamera = createdBuilders.last().fakeUseCaseCamera
        useCaseManager.setExtensionStrength(CameraExtensionMode.BOKEH, 50)
        assertThat(normalCamera.extensionStrengthCalls).isEmpty()
    }

    @Test
    @Config(minSdk = Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    fun virtualDevice_detachLastUseCase_disconnectsAfterStateClosedAndGraphClose() = runTest {
        val fixture = createDisconnectTestFixture()
        val preview = createPreview()

        fixture.useCaseManager.attach(listOf(preview))
        fixture.useCaseManager.activate(preview)
        testScheduler.advanceUntilIdle()
        fixture.cameraStateAdapter.onGraphStateUpdated(
            fixture.createdGraphs.single(),
            GraphState.GraphStateStarted,
        )
        fixture.cameraStateAdapter.addCameraStateListener(CameraXExecutors.directExecutor()) {
            fixture.events.add("cameraState:${it.type}")
        }
        fixture.events.clear()

        fixture.useCaseManager.deactivate(preview)
        fixture.useCaseManager.detach(listOf(preview))
        testScheduler.advanceUntilIdle()

        assertThat(fixture.events)
            .containsExactly(
                "cameraState:${CameraState.Type.CLOSING}",
                "cameraState:${CameraState.Type.CLOSED}",
                "graph.close",
                "cameraDevices.disconnect:0",
            )
            .inOrder()
    }

    @Test
    @Config(minSdk = Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    fun virtualDevice_closeUseCaseManager_disconnectsCameraDevice() = runTest {
        val fixture = createDisconnectTestFixture()

        fixture.useCaseManager.attach(listOf(createPreview()))
        testScheduler.advanceUntilIdle()

        val closeJob = launch { fixture.useCaseManager.close() }
        testScheduler.advanceUntilIdle()
        closeJob.join()

        assertThat(fixture.disconnectedCameraIds).containsExactly(CameraId("0"))
    }

    @Test
    @Config(minSdk = Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    fun virtualDevice_partialRebind_doesNotDisconnectUntilFullUnbind() = runTest {
        val fixture = createDisconnectTestFixture()
        val preview = createPreview()
        val imageCapture = createImageCapture()

        fixture.useCaseManager.attach(listOf(preview))
        testScheduler.advanceUntilIdle()

        // Partial re-bind (add, then detach one of two) keeps the camera device open.
        fixture.useCaseManager.attach(listOf(imageCapture))
        testScheduler.advanceUntilIdle()
        fixture.useCaseManager.detach(listOf(imageCapture))
        testScheduler.advanceUntilIdle()
        assertThat(fixture.disconnectedCameraIds).isEmpty()

        // Detaching the final UseCase disconnects the virtual camera device.
        fixture.useCaseManager.detach(listOf(preview))
        testScheduler.advanceUntilIdle()
        assertThat(fixture.disconnectedCameraIds).containsExactly(CameraId("0"))
    }

    @Test
    @Config(minSdk = Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    fun virtualDevice_rapidPartialRebindThenDetachAll_disconnectsWhenGraphUninitialized() =
        runTest {
            val fixture = createDisconnectTestFixture()
            val preview = createPreview()
            val imageCapture = createImageCapture()

            fixture.useCaseManager.attach(listOf(preview))
            testScheduler.advanceUntilIdle()
            assertThat(fixture.createdGraphs).hasSize(1)
            fixture.events.clear()

            // Partial re-bind then immediate full unbind before the second start() initializes
            // _graph.
            fixture.useCaseManager.attach(listOf(imageCapture))
            fixture.useCaseManager.detach(listOf(preview, imageCapture))
            testScheduler.advanceUntilIdle()

            assertThat(fixture.createdGraphs).hasSize(1)
            assertThat(fixture.events)
                .containsExactly("graph.close", "cameraDevices.disconnect:0")
                .inOrder()
        }

    @Test
    fun defaultDevice_fullUnbindAndClose_doesNotDisconnectCameraDevice() = runTest {
        val fixture = createDisconnectTestFixture(isVirtualDevice = false)
        val preview = createPreview()

        fixture.useCaseManager.attach(listOf(preview))
        testScheduler.advanceUntilIdle()
        fixture.useCaseManager.detach(listOf(preview))
        testScheduler.advanceUntilIdle()
        assertThat(fixture.disconnectedCameraIds).isEmpty()

        fixture.useCaseManager.attach(listOf(preview))
        testScheduler.advanceUntilIdle()
        val closeJob = launch { fixture.useCaseManager.close() }
        testScheduler.advanceUntilIdle()
        closeJob.join()

        assertThat(fixture.disconnectedCameraIds).isEmpty()
    }

    @Test
    @Config(minSdk = Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    fun virtualDevice_fullUnbind_propagatesDeviceClosedToInteropRepository() = runTest {
        val repository = CameraInteropStateCallbackRepository()
        val fixture = createDisconnectTestFixture(repository = repository)
        var gen1ClosedCount = 0
        var gen2ClosedCount = 0
        fun useCaseWithOnClosed(onClosed: () -> Unit): UseCase =
            FakeUseCase().apply {
                updateSessionConfigForTesting(
                    SessionConfig.Builder()
                        .setTemplateType(TEMPLATE_PREVIEW)
                        .addDeviceStateCallback(
                            object : CameraDevice.StateCallback() {
                                override fun onOpened(camera: CameraDevice) {}

                                override fun onClosed(camera: CameraDevice) = onClosed()

                                override fun onDisconnected(camera: CameraDevice) {}

                                override fun onError(camera: CameraDevice, error: Int) {}
                            }
                        )
                        .build()
                )
                useCaseList.add(this)
            }
        val useCase1 = useCaseWithOnClosed { gen1ClosedCount++ }
        val useCase2 = useCaseWithOnClosed { gen2ClosedCount++ }
        val device1 = mock(CameraDevice::class.java).also { `when`(it.id).thenReturn("0") }

        fixture.useCaseManager.attach(listOf(useCase1))
        testScheduler.advanceUntilIdle()
        repository.deviceStateCallback.onOpened(device1)

        // Full unbind on a virtual device must propagate deviceClosed = true so the next bind
        // passes reuseOpenDevices = false to CameraInteropStateCallbackRepository.
        fixture.useCaseManager.detach(listOf(useCase1))
        testScheduler.advanceUntilIdle()

        fixture.useCaseManager.attach(listOf(useCase2))
        testScheduler.advanceUntilIdle()
        repository.sessionStateCallback.onConfigured(
            CameraId("0"),
            CameraInterop.CameraCaptureSessionId(2),
        )
        repository.deviceStateCallback.onClosed(device1)

        assertThat(gen1ClosedCount).isEqualTo(1)
        assertThat(gen2ClosedCount).isEqualTo(0)

        fixture.useCaseManager.detach(listOf(useCase2))
        testScheduler.advanceUntilIdle()
    }

    @Test
    @Config(minSdk = Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    fun virtualDevice_rebindFromClosedListenerWhileStopAsyncPending_disconnectsBeforeGraphStart() =
        runTest {
            val fixture = createDisconnectTestFixture()
            val preview1 = createPreview()
            val preview2 = createPreview()

            fixture.useCaseManager.attach(listOf(preview1))
            fixture.useCaseManager.activate(preview1)
            ShadowLooper.idleMainLooper()
            testScheduler.advanceUntilIdle()
            val surface = preview1.sessionConfig.surfaces.single().surface.get()
            fixture.createdSurfaceManagers.single().onSurfaceActive(surface)

            fixture.cameraStateAdapter.onGraphStateUpdated(
                fixture.createdGraphs.single(),
                GraphState.GraphStateStarted,
            )
            var rebound = false
            fixture.cameraStateAdapter.addCameraStateListener(CameraXExecutors.directExecutor()) {
                state ->
                fixture.events.add("cameraState:${state.type}")
                if (state.type == CameraState.Type.CLOSED && !rebound) {
                    rebound = true
                    fixture.useCaseManager.attach(listOf(preview2))
                    fixture.useCaseManager.activate(preview2)
                }
            }
            fixture.events.clear()

            try {
                fixture.useCaseManager.deactivate(preview1)
                fixture.useCaseManager.detach(listOf(preview1))
                ShadowLooper.idleMainLooper()
                testScheduler.advanceUntilIdle()

                assertThat(fixture.events)
                    .containsExactly(
                        "cameraState:${CameraState.Type.CLOSING}",
                        "cameraState:${CameraState.Type.CLOSED}",
                        "graph.close",
                        "cameraDevices.disconnect:0",
                        "graph.start",
                    )
                    .inOrder()
            } finally {
                fixture.createdSurfaceManagers.first().onSurfaceInactive(surface)
                fixture.useCaseManager.deactivate(preview2)
                fixture.useCaseManager.detach(listOf(preview2))
                testScheduler.advanceUntilIdle()
            }
        }

    private class DisconnectTestFixture(
        val useCaseManager: UseCaseManager,
        val cameraStateAdapter: CameraStateAdapter,
        val events: MutableList<String>,
        val disconnectedCameraIds: MutableList<CameraId>,
        val createdGraphs: MutableList<CameraGraph>,
        val createdSurfaceManagers: MutableList<UseCaseSurfaceManager>,
    )

    private fun TestScope.createDisconnectTestFixture(
        isVirtualDevice: Boolean = true,
        repository: CameraInteropStateCallbackRepository? = null,
    ): DisconnectTestFixture {
        initializeUseCaseThreads(this)
        val cameraId = CameraId("0")
        val events = mutableListOf<String>()
        val disconnectedCameraIds = mutableListOf<CameraId>()
        val createdGraphs = mutableListOf<CameraGraph>()
        val createdSurfaceManagers = mutableListOf<UseCaseSurfaceManager>()
        val cameraStateAdapter = CameraStateAdapter(CameraSessionLifecycleAdapter())
        val backendId = CameraBackendId("fake-backend")
        val delegateDevices =
            FakeCameraDevices(
                defaultCameraBackendId = backendId,
                concurrentCameraBackendIds = emptySet(),
                cameraMetadataMap =
                    mapOf(
                        backendId to
                            listOf(
                                FakeCameraMetadata.fromTemplate(
                                    template = HighEndDeviceTemplate,
                                    cameraId = cameraId,
                                )
                            )
                    ),
            )
        val recordingDevices =
            object : CameraDevices by delegateDevices {
                override fun disconnect(cameraId: CameraId) = disconnect(cameraId, null)

                override fun disconnect(cameraId: CameraId, cameraBackendId: CameraBackendId?) {
                    disconnectedCameraIds.add(cameraId)
                    events.add("cameraDevices.disconnect:${cameraId.value}")
                    delegateDevices.disconnect(cameraId, cameraBackendId)
                }
            }
        val builderProvider =
            Provider<UseCaseCameraComponent.Builder> {
                object : UseCaseCameraComponent.Builder {
                    private lateinit var config: UseCaseCameraConfig

                    override fun config(config: UseCaseCameraConfig) = apply {
                        this.config = config
                    }

                    override fun build(): UseCaseCameraComponent {
                        val builtConfig = config
                        val context =
                            UseCaseCameraContext(
                                cameraGraphProvider = {
                                    // Trigger CameraGraphConfigProvider.create() as in production.
                                    builtConfig.cameraGraphConfig
                                    object : CameraGraph by FakeCameraGraph() {
                                            override fun start() {
                                                events.add("graph.start")
                                            }

                                            override fun close() {
                                                events.add("graph.close")
                                            }
                                        }
                                        .also(createdGraphs::add)
                                },
                                cameraStateAdapter = cameraStateAdapter,
                                graphStateToCameraStateAdapter =
                                    GraphStateToCameraStateAdapter(cameraStateAdapter),
                                streamConfigMapProvider = { emptyMap() },
                                defaultSurfaceToStreamMap = emptyMap(),
                            )
                        val useCaseCamera =
                            UseCaseCameraImpl(
                                useCaseCameraContext = context,
                                threads = useCaseThreads,
                                requestControl = FakeUseCaseCameraRequestControl(),
                                useCaseSurfaceManagerProvider = {
                                    FakeUseCaseSurfaceManager(useCaseThreads)
                                        .also(createdSurfaceManagers::add)
                                },
                                sessionConfigAdapterProvider = {
                                    builtConfig.provideSessionConfigAdapter()
                                },
                                capturePipelineProvider = { FakeCapturePipeline() },
                                cameraDevices = recordingDevices,
                                cameraConfig = CameraConfig(cameraId),
                            )
                        return object : UseCaseCameraComponent {
                            override fun getUseCaseCamera(): UseCaseCamera = useCaseCamera

                            override fun getUseCaseCameraContext(): UseCaseCameraContext = context
                        }
                    }
                }
            }
        val appContext = ApplicationProvider.getApplicationContext<Context>()
        val context =
            if (isVirtualDevice) {
                object : ContextWrapper(appContext) {
                    override fun getDeviceId(): Int = 2
                }
            } else {
                appContext
            }
        val useCaseManager =
            createUseCaseManager(
                useCaseCameraComponentBuilderProvider = builderProvider,
                context = context,
                cameraStateAdapter = cameraStateAdapter,
                cameraInteropStateCallbackRepository = repository,
            )
        return DisconnectTestFixture(
            useCaseManager = useCaseManager,
            cameraStateAdapter = cameraStateAdapter,
            events = events,
            disconnectedCameraIds = disconnectedCameraIds,
            createdGraphs = createdGraphs,
            createdSurfaceManagers = createdSurfaceManagers,
        )
    }
}
