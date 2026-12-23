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
package androidx.camera.camera2.adapter

import android.content.Context
import android.content.pm.PackageManager
import android.graphics.ImageFormat
import android.graphics.ImageFormat.JPEG
import android.graphics.ImageFormat.JPEG_R
import android.graphics.ImageFormat.PRIVATE
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraCharacteristics.REQUEST_AVAILABLE_DYNAMIC_RANGE_PROFILES
import android.hardware.camera2.CameraCharacteristics.REQUEST_RECOMMENDED_TEN_BIT_DYNAMIC_RANGE_PROFILE
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED
import android.hardware.camera2.CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_CONSTRAINED_HIGH_SPEED_VIDEO
import android.hardware.camera2.CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_DYNAMIC_RANGE_TEN_BIT
import android.hardware.camera2.CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR
import android.hardware.camera2.params.DynamicRangeProfiles
import android.hardware.camera2.params.StreamConfigurationMap
import android.media.CamcorderProfile.QUALITY_1080P
import android.media.CamcorderProfile.QUALITY_2160P
import android.media.CamcorderProfile.QUALITY_480P
import android.media.CamcorderProfile.QUALITY_720P
import android.media.MediaRecorder
import android.os.Build
import android.util.Range
import android.util.Size
import android.view.WindowManager
import androidx.camera.camera2.Camera2Config
import androidx.camera.camera2.adapter.GuaranteedConfigurationsUtil.getConcurrentSupportedCombinationList
import androidx.camera.camera2.adapter.GuaranteedConfigurationsUtil.getFullSupportedCombinationList
import androidx.camera.camera2.adapter.GuaranteedConfigurationsUtil.getLegacySupportedCombinationList
import androidx.camera.camera2.adapter.GuaranteedConfigurationsUtil.getLevel3SupportedCombinationList
import androidx.camera.camera2.adapter.GuaranteedConfigurationsUtil.getLimitedSupportedCombinationList
import androidx.camera.camera2.adapter.GuaranteedConfigurationsUtil.getRAWSupportedCombinationList
import androidx.camera.camera2.config.CameraAppComponent
import androidx.camera.camera2.impl.Camera2ImplConfig
import androidx.camera.camera2.impl.DisplayInfoManager
import androidx.camera.camera2.internal.DOLBY_VISION_10B_UNCONSTRAINED
import androidx.camera.camera2.internal.DOLBY_VISION_8B_SDR_UNCONSTRAINED
import androidx.camera.camera2.internal.DOLBY_VISION_8B_UNCONSTRAINED
import androidx.camera.camera2.internal.DOLBY_VISION_8B_UNCONSTRAINED_HLG10_UNCONSTRAINED
import androidx.camera.camera2.internal.DOLBY_VISION_CONSTRAINED
import androidx.camera.camera2.internal.HDR10_HDR10_PLUS_UNCONSTRAINED
import androidx.camera.camera2.internal.HDR10_UNCONSTRAINED
import androidx.camera.camera2.internal.HLG10_CONSTRAINED
import androidx.camera.camera2.internal.HLG10_SDR_CONSTRAINED
import androidx.camera.camera2.internal.HLG10_UNCONSTRAINED
import androidx.camera.camera2.internal.HighSpeedResolver
import androidx.camera.camera2.internal.LATENCY_NONE
import androidx.camera.camera2.internal.StreamUseCaseUtil
import androidx.camera.camera2.pipe.CameraBackendId
import androidx.camera.camera2.pipe.testing.CameraPipeSimulator
import androidx.camera.camera2.pipe.testing.FakeCameraBackend
import androidx.camera.camera2.pipe.testing.FakeCameraDevices
import androidx.camera.camera2.pipe.testing.FakeCameraMetadata
import androidx.camera.camera2.pipe.testing.HighEndDeviceTemplate
import androidx.camera.camera2.testing.TestShadowWindowManager
import androidx.camera.common.CameraId
import androidx.camera.core.CameraInfo
import androidx.camera.core.CameraSelector
import androidx.camera.core.CameraSelector.LensFacing
import androidx.camera.core.CameraX
import androidx.camera.core.CameraXConfig
import androidx.camera.core.CompositionSettings
import androidx.camera.core.DynamicRange
import androidx.camera.core.DynamicRange.BIT_DEPTH_10_BIT
import androidx.camera.core.DynamicRange.HLG_10_BIT
import androidx.camera.core.DynamicRange.SDR
import androidx.camera.core.ImageCapture
import androidx.camera.core.Preview
import androidx.camera.core.UseCase
import androidx.camera.core.concurrent.CameraCoordinator
import androidx.camera.core.featuregroup.impl.FeatureCombinationQuery
import androidx.camera.core.featuregroup.impl.FeatureCombinationQuery.Companion.NO_OP_FEATURE_COMBINATION_QUERY
import androidx.camera.core.featuregroup.impl.UseCaseType
import androidx.camera.core.impl.AttachedSurfaceInfo
import androidx.camera.core.impl.CameraMode
import androidx.camera.core.impl.CameraMode.ULTRA_HIGH_RESOLUTION_CAMERA
import androidx.camera.core.impl.CameraThreadConfig
import androidx.camera.core.impl.EncoderProfilesProxy
import androidx.camera.core.impl.EncoderProfilesProxy.VideoProfileProxy
import androidx.camera.core.impl.FrameRates.FRAME_RATE_UNLIMITED
import androidx.camera.core.impl.ImageCaptureConfig
import androidx.camera.core.impl.ImageFormatConstants
import androidx.camera.core.impl.ImageInputConfig
import androidx.camera.core.impl.ImageOutputConfig
import androidx.camera.core.impl.MutableOptionsBundle
import androidx.camera.core.impl.SessionConfig
import androidx.camera.core.impl.SessionConfig.SESSION_TYPE_HIGH_SPEED
import androidx.camera.core.impl.SessionConfig.SESSION_TYPE_REGULAR
import androidx.camera.core.impl.StreamSpec
import androidx.camera.core.impl.StreamSpec.FRAME_RATE_RANGE_UNSPECIFIED
import androidx.camera.core.impl.StreamUseCase
import androidx.camera.core.impl.SurfaceCombination
import androidx.camera.core.impl.SurfaceConfig
import androidx.camera.core.impl.SurfaceConfig.Companion.DEFAULT_STREAM_USE_CASE
import androidx.camera.core.impl.SurfaceConfig.ConfigSize
import androidx.camera.core.impl.SurfaceConfig.ConfigSize.S1440P_16_9
import androidx.camera.core.impl.SurfaceConfig.ConfigSize.S1440P_4_3
import androidx.camera.core.impl.SurfaceConfig.ConfigSize.S720P_16_9
import androidx.camera.core.impl.SurfaceConfig.ConfigType
import androidx.camera.core.impl.SurfaceStreamSpecQueryResult
import androidx.camera.core.impl.UseCaseConfig
import androidx.camera.core.impl.UseCaseConfigFactory
import androidx.camera.core.impl.UseCaseConfigFactory.CaptureType
import androidx.camera.core.impl.stabilization.StabilizationMode
import androidx.camera.core.impl.stabilization.VideoStabilization
import androidx.camera.core.impl.utils.CompareSizesByArea
import androidx.camera.core.internal.StreamSpecsCalculator
import androidx.camera.core.internal.utils.SizeUtil.RESOLUTION_1080P
import androidx.camera.core.internal.utils.SizeUtil.RESOLUTION_1440P
import androidx.camera.core.internal.utils.SizeUtil.RESOLUTION_1440P_16_9
import androidx.camera.core.internal.utils.SizeUtil.RESOLUTION_720P
import androidx.camera.core.internal.utils.SizeUtil.RESOLUTION_UHD
import androidx.camera.core.internal.utils.SizeUtil.RESOLUTION_VGA
import androidx.camera.core.streamsharing.StreamSharing
import androidx.camera.testing.fakes.FakeCamera
import androidx.camera.testing.fakes.FakeCameraControl
import androidx.camera.testing.fakes.FakeCameraInfoInternal
import androidx.camera.testing.impl.CameraUtil
import androidx.camera.testing.impl.CameraXUtil
import androidx.camera.testing.impl.EncoderProfilesUtil
import androidx.camera.testing.impl.fakes.FakeCameraCoordinator
import androidx.camera.testing.impl.fakes.FakeCameraFactory
import androidx.camera.testing.impl.fakes.FakeEncoderProfilesProvider
import androidx.camera.testing.impl.fakes.FakeFeatureCombinationQuery
import androidx.camera.testing.impl.fakes.FakeUseCase
import androidx.camera.testing.impl.fakes.FakeUseCaseConfig
import androidx.camera.testing.impl.fakes.FakeUseCaseConfigFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import androidx.testutils.assertThrows
import com.google.common.truth.Truth.assertThat
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import kotlin.math.floor
import kotlinx.coroutines.test.TestScope
import org.junit.After
import org.junit.Assert
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.Mockito
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.internal.DoNotInstrument
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowBuild
import org.robolectric.shadows.ShadowCameraCharacteristics
import org.robolectric.shadows.ShadowCameraManager
import org.robolectric.shadows.ShadowLooper

@Suppress("DEPRECATION")
@RunWith(RobolectricTestRunner::class)
@DoNotInstrument
@Config(sdk = [Config.ALL_SDKS], shadows = [TestShadowWindowManager::class])
class SupportedSurfaceCombinationTest {
    private val streamUseCaseOption: androidx.camera.core.impl.Config.Option<Long> =
        androidx.camera.core.impl.Config.Option.create(
            "camera2.cameraCaptureSession.streamUseCase",
            Long::class.javaPrimitiveType!!,
        )
    private val sensorOrientation90 = 90
    private val landscapePixelArraySize = Size(4032, 3024)
    private val displaySize = Size(720, 1280)
    private val vgaSize = Size(640, 480)
    private val previewSize = Size(1280, 720)
    private val recordSize = Size(3840, 2160)
    private val maximumSize = Size(4032, 3024)
    private val legacyVideoMaximumSize = Size(1920, 1080)
    private val profileUhd = EncoderProfilesUtil.createFakeEncoderProfilesProxy(recordSize)
    private val profileFhd = EncoderProfilesUtil.createFakeEncoderProfilesProxy(Size(1920, 1080))
    private val profileHd = EncoderProfilesUtil.createFakeEncoderProfilesProxy(previewSize)
    private val profileSd = EncoderProfilesUtil.createFakeEncoderProfilesProxy(vgaSize)
    private val supportedSizes =
        arrayOf(
            Size(4032, 3024), // 4:3
            Size(3840, 2160), // 16:9
            Size(1920, 1440), // 4:3
            Size(1920, 1080), // 16:9
            Size(1280, 960), // 4:3
            Size(1280, 720), // 16:9
            Size(1280, 720), // duplicate the size since Nexus 5X emulator has the
            Size(960, 544), // a mod16 version of resolution with 16:9 aspect ratio.
            Size(800, 450), // 16:9
            Size(640, 480), // 4:3
        )
    private val highResolutionMaximumSize = Size(6000, 4500)
    private val highResolutionSupportedSizes =
        arrayOf(
            Size(6000, 4500), // 4:3
            Size(6000, 3375), // 16:9
        )
    private val ultraHighMaximumSize = Size(8000, 6000)
    private val maximumResolutionSupportedSizes =
        arrayOf(
            Size(7200, 5400), // 4:3
            Size(7200, 4050), // 16:9
        )
    private val maximumResolutionHighResolutionSupportedSizes = arrayOf(Size(8000, 6000))
    private val commonHighSpeedSupportedSizeFpsMap =
        mapOf(
            RESOLUTION_1080P to
                listOf(
                    Range.create(30, 120),
                    Range.create(120, 120),
                    Range.create(30, 240),
                    Range.create(240, 240),
                ),
            RESOLUTION_720P to
                listOf(
                    Range.create(30, 120),
                    Range.create(120, 120),
                    Range.create(30, 240),
                    Range.create(240, 240),
                    Range.create(30, 480),
                    Range.create(480, 480),
                ),
        )

    private val defaultFpsRanges: Array<Range<Int>> =
        arrayOf(
            Range(10, 22),
            Range(22, 22),
            Range(30, 30),
            Range(30, 50),
            Range(30, 40),
            Range(30, 60),
            Range(50, 60),
            Range(60, 60),
        )

    private val NO_STREAM_USE_CASE: StreamUseCase? = null

    private val context = InstrumentationRegistry.getInstrumentation().context
    private var cameraFactory: FakeCameraFactory? = null
    private var useCaseConfigFactory: UseCaseConfigFactory = mock()
    private lateinit var fakeCameraMetadata: FakeCameraMetadata
    private lateinit var cameraCoordinator: CameraCoordinator

    private val mockCameraAppComponent: CameraAppComponent = mock()
    private val mockEncoderProfilesAdapter: EncoderProfilesProviderAdapter = mock()
    private val mockEncoderProfilesProxy: EncoderProfilesProxy = mock()
    private val mockVideoProfileProxy: VideoProfileProxy = mock()
    private val mockEmptyEncoderProfilesAdapter: EncoderProfilesProviderAdapter = mock()
    private val fakeFeatureCombinationQuery = FakeFeatureCombinationQuery()

    @Before
    fun setUp() {
        // Release display info caches to prevent the static instance include infos for other tests.
        DisplayInfoManager.releaseInstance()
        val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        Shadows.shadowOf(windowManager.defaultDisplay).setRealWidth(displaySize.width)
        Shadows.shadowOf(windowManager.defaultDisplay).setRealHeight(displaySize.height)
        whenever(mockEncoderProfilesAdapter.hasProfile(anyInt())).thenReturn(true)
        whenever(mockVideoProfileProxy.width).thenReturn(3840)
        whenever(mockVideoProfileProxy.height).thenReturn(2160)
        whenever(mockVideoProfileProxy.resolution).thenReturn(Size(3840, 2160))
        whenever(mockEncoderProfilesProxy.videoProfiles).thenReturn(listOf(mockVideoProfileProxy))
        whenever(mockEncoderProfilesAdapter.getAll(anyInt())).thenReturn(mockEncoderProfilesProxy)
        whenever(mockEmptyEncoderProfilesAdapter.hasProfile(anyInt())).thenReturn(false)
        whenever(mockEmptyEncoderProfilesAdapter.getAll(anyInt())).thenReturn(null)
        cameraCoordinator = FakeCameraCoordinator()
    }

    @After
    fun tearDown() {
        CameraXUtil.shutdown()[10000, TimeUnit.MILLISECONDS]
        // Release display info caches.
        DisplayInfoManager.releaseInstance()
        // Drain the main looper to clear LiveData observers triggered by shutdown
        ShadowLooper.idleMainLooper()
        // Restore Build fields (e.g. BRAND, MANUFACTURER) overridden by device-specific tests.
        ShadowBuild.reset()
    }

    // //////////////////////////////////////////////////////////////////////////////////////////
    //
    // Surface combination support tests for guaranteed configurations
    //
    // //////////////////////////////////////////////////////////////////////////////////////////

    @Test
    fun checkLegacySurfaceCombinationSupportedInLegacyDevice() {
        setupCamera(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY)
        val supportedSurfaceCombination =
            SupportedSurfaceCombination(
                context,
                fakeCameraMetadata,
                mockEncoderProfilesAdapter,
                NO_OP_FEATURE_COMBINATION_QUERY,
            )
        val combinationList = getLegacySupportedCombinationList()
        for (combination in combinationList) {
            val isSupported =
                supportedSurfaceCombination.checkSupported(
                    SupportedSurfaceCombination.FeatureSettings(
                        CameraMode.DEFAULT,
                        DynamicRange.BIT_DEPTH_8_BIT,
                    ),
                    combination.surfaceConfigList,
                )
            assertThat(isSupported).isTrue()
        }
    }

    @Test
    fun checkLimitedSurfaceCombinationNotSupportedInLegacyDevice() {
        setupCamera(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY)
        val supportedSurfaceCombination =
            SupportedSurfaceCombination(
                context,
                fakeCameraMetadata,
                mockEncoderProfilesAdapter,
                NO_OP_FEATURE_COMBINATION_QUERY,
            )
        val combinationList = getLimitedSupportedCombinationList()
        for (combination in combinationList) {
            val isSupported =
                supportedSurfaceCombination.checkSupported(
                    SupportedSurfaceCombination.FeatureSettings(
                        CameraMode.DEFAULT,
                        DynamicRange.BIT_DEPTH_8_BIT,
                    ),
                    combination.surfaceConfigList,
                )
            assertThat(isSupported).isFalse()
        }
    }

    @Test
    fun checkFullSurfaceCombinationNotSupportedInLegacyDevice() {
        setupCamera(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY)
        val supportedSurfaceCombination =
            SupportedSurfaceCombination(
                context,
                fakeCameraMetadata,
                mockEncoderProfilesAdapter,
                NO_OP_FEATURE_COMBINATION_QUERY,
            )
        val combinationList = getFullSupportedCombinationList()
        for (combination in combinationList) {
            val isSupported =
                supportedSurfaceCombination.checkSupported(
                    SupportedSurfaceCombination.FeatureSettings(
                        CameraMode.DEFAULT,
                        DynamicRange.BIT_DEPTH_8_BIT,
                    ),
                    combination.surfaceConfigList,
                )
            assertThat(isSupported).isFalse()
        }
    }

    @Test
    fun checkLevel3SurfaceCombinationNotSupportedInLegacyDevice() {
        setupCamera(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY)
        val supportedSurfaceCombination =
            SupportedSurfaceCombination(
                context,
                fakeCameraMetadata,
                mockEncoderProfilesAdapter,
                NO_OP_FEATURE_COMBINATION_QUERY,
            )
        val combinationList = getLevel3SupportedCombinationList()
        for (combination in combinationList) {
            val isSupported =
                supportedSurfaceCombination.checkSupported(
                    SupportedSurfaceCombination.FeatureSettings(
                        CameraMode.DEFAULT,
                        DynamicRange.BIT_DEPTH_8_BIT,
                    ),
                    combination.surfaceConfigList,
                )
            assertThat(isSupported).isFalse()
        }
    }

    @Test
    fun checkLimitedSurfaceCombinationSupportedInLimitedDevice() {
        setupCamera(INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED)
        val supportedSurfaceCombination =
            SupportedSurfaceCombination(
                context,
                fakeCameraMetadata,
                mockEncoderProfilesAdapter,
                NO_OP_FEATURE_COMBINATION_QUERY,
            )
        val combinationList = getLimitedSupportedCombinationList()
        for (combination in combinationList) {
            val isSupported =
                supportedSurfaceCombination.checkSupported(
                    SupportedSurfaceCombination.FeatureSettings(
                        CameraMode.DEFAULT,
                        DynamicRange.BIT_DEPTH_8_BIT,
                    ),
                    combination.surfaceConfigList,
                )
            assertThat(isSupported).isTrue()
        }
    }

    @Test
    fun checkFullSurfaceCombinationNotSupportedInLimitedDevice() {
        setupCamera(INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED)
        val supportedSurfaceCombination =
            SupportedSurfaceCombination(
                context,
                fakeCameraMetadata,
                mockEncoderProfilesAdapter,
                NO_OP_FEATURE_COMBINATION_QUERY,
            )
        val combinationList = getFullSupportedCombinationList()
        for (combination in combinationList) {
            val isSupported =
                supportedSurfaceCombination.checkSupported(
                    SupportedSurfaceCombination.FeatureSettings(
                        CameraMode.DEFAULT,
                        DynamicRange.BIT_DEPTH_8_BIT,
                    ),
                    combination.surfaceConfigList,
                )
            assertThat(isSupported).isFalse()
        }
    }

    @Test
    fun checkLevel3SurfaceCombinationNotSupportedInLimitedDevice() {
        setupCamera(INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED)
        val supportedSurfaceCombination =
            SupportedSurfaceCombination(
                context,
                fakeCameraMetadata,
                mockEncoderProfilesAdapter,
                NO_OP_FEATURE_COMBINATION_QUERY,
            )
        val combinationList = getLevel3SupportedCombinationList()
        for (combination in combinationList) {
            val isSupported =
                supportedSurfaceCombination.checkSupported(
                    SupportedSurfaceCombination.FeatureSettings(
                        CameraMode.DEFAULT,
                        DynamicRange.BIT_DEPTH_8_BIT,
                    ),
                    combination.surfaceConfigList,
                )
            assertThat(isSupported).isFalse()
        }
    }

    @Test
    fun checkFullSurfaceCombinationSupportedInFullDevice() {
        setupCamera(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL)
        val supportedSurfaceCombination =
            SupportedSurfaceCombination(
                context,
                fakeCameraMetadata,
                mockEncoderProfilesAdapter,
                NO_OP_FEATURE_COMBINATION_QUERY,
            )
        val combinationList = getFullSupportedCombinationList()
        for (combination in combinationList) {
            val isSupported =
                supportedSurfaceCombination.checkSupported(
                    SupportedSurfaceCombination.FeatureSettings(
                        CameraMode.DEFAULT,
                        DynamicRange.BIT_DEPTH_8_BIT,
                    ),
                    combination.surfaceConfigList,
                )
            assertThat(isSupported).isTrue()
        }
    }

    @Test
    fun checkLevel3SurfaceCombinationNotSupportedInFullDevice() {
        setupCamera(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL)
        val supportedSurfaceCombination =
            SupportedSurfaceCombination(
                context,
                fakeCameraMetadata,
                mockEncoderProfilesAdapter,
                NO_OP_FEATURE_COMBINATION_QUERY,
            )
        val combinationList = getLevel3SupportedCombinationList()
        for (combination in combinationList) {
            val isSupported =
                supportedSurfaceCombination.checkSupported(
                    SupportedSurfaceCombination.FeatureSettings(
                        CameraMode.DEFAULT,
                        DynamicRange.BIT_DEPTH_8_BIT,
                    ),
                    combination.surfaceConfigList,
                )
            assertThat(isSupported).isFalse()
        }
    }

    @Test
    fun checkLimitedSurfaceCombinationSupportedInRawDevice() {
        setupCamera(
            CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL,
            capabilities = intArrayOf(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_RAW),
        )
        val supportedSurfaceCombination =
            SupportedSurfaceCombination(
                context,
                fakeCameraMetadata,
                mockEncoderProfilesAdapter,
                NO_OP_FEATURE_COMBINATION_QUERY,
            )
        val combinationList = getLimitedSupportedCombinationList()
        for (combination in combinationList) {
            val isSupported =
                supportedSurfaceCombination.checkSupported(
                    SupportedSurfaceCombination.FeatureSettings(
                        CameraMode.DEFAULT,
                        DynamicRange.BIT_DEPTH_8_BIT,
                    ),
                    combination.surfaceConfigList,
                )
            assertThat(isSupported).isTrue()
        }
    }

    @Test
    fun checkLegacySurfaceCombinationSupportedInRawDevice() {
        setupCamera(
            CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL,
            capabilities = intArrayOf(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_RAW),
        )
        val supportedSurfaceCombination =
            SupportedSurfaceCombination(
                context,
                fakeCameraMetadata,
                mockEncoderProfilesAdapter,
                NO_OP_FEATURE_COMBINATION_QUERY,
            )
        val combinationList = getLegacySupportedCombinationList()
        for (combination in combinationList) {
            val isSupported =
                supportedSurfaceCombination.checkSupported(
                    SupportedSurfaceCombination.FeatureSettings(
                        CameraMode.DEFAULT,
                        DynamicRange.BIT_DEPTH_8_BIT,
                    ),
                    combination.surfaceConfigList,
                )
            assertThat(isSupported).isTrue()
        }
    }

    @Test
    fun checkFullSurfaceCombinationSupportedInRawDevice() {
        setupCamera(
            CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL,
            capabilities = intArrayOf(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_RAW),
        )
        val supportedSurfaceCombination =
            SupportedSurfaceCombination(
                context,
                fakeCameraMetadata,
                mockEncoderProfilesAdapter,
                NO_OP_FEATURE_COMBINATION_QUERY,
            )
        val combinationList = getFullSupportedCombinationList()
        for (combination in combinationList) {
            val isSupported =
                supportedSurfaceCombination.checkSupported(
                    SupportedSurfaceCombination.FeatureSettings(
                        CameraMode.DEFAULT,
                        DynamicRange.BIT_DEPTH_8_BIT,
                    ),
                    combination.surfaceConfigList,
                )
            assertThat(isSupported).isTrue()
        }
    }

    @Test
    fun checkRawSurfaceCombinationSupportedInRawDevice() {
        setupCamera(
            CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL,
            capabilities = intArrayOf(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_RAW),
        )
        val supportedSurfaceCombination =
            SupportedSurfaceCombination(
                context,
                fakeCameraMetadata,
                mockEncoderProfilesAdapter,
                NO_OP_FEATURE_COMBINATION_QUERY,
            )
        val combinationList = getRAWSupportedCombinationList()
        for (combination in combinationList) {
            val isSupported =
                supportedSurfaceCombination.checkSupported(
                    SupportedSurfaceCombination.FeatureSettings(
                        CameraMode.DEFAULT,
                        DynamicRange.BIT_DEPTH_8_BIT,
                    ),
                    combination.surfaceConfigList,
                )
            assertThat(isSupported).isTrue()
        }
    }

    @Test
    fun checkLevel3SurfaceCombinationSupportedInLevel3Device() {
        setupCamera(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_3)
        val supportedSurfaceCombination =
            SupportedSurfaceCombination(
                context,
                fakeCameraMetadata,
                mockEncoderProfilesAdapter,
                NO_OP_FEATURE_COMBINATION_QUERY,
            )
        val combinationList = getLevel3SupportedCombinationList()
        for (combination in combinationList) {
            val isSupported =
                supportedSurfaceCombination.checkSupported(
                    SupportedSurfaceCombination.FeatureSettings(
                        CameraMode.DEFAULT,
                        DynamicRange.BIT_DEPTH_8_BIT,
                    ),
                    combination.surfaceConfigList,
                )
            assertThat(isSupported).isTrue()
        }
    }

    @Test
    fun checkConcurrentSurfaceCombinationSupportedInConcurrentCameraMode() {
        Shadows.shadowOf(context.packageManager)
            .setSystemFeature(PackageManager.FEATURE_CAMERA_CONCURRENT, true)
        setupCamera(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_3)
        val supportedSurfaceCombination =
            SupportedSurfaceCombination(
                context,
                fakeCameraMetadata,
                mockEncoderProfilesAdapter,
                NO_OP_FEATURE_COMBINATION_QUERY,
            )
        val combinationList = getConcurrentSupportedCombinationList()
        for (combination in combinationList) {
            val isSupported =
                supportedSurfaceCombination.checkSupported(
                    SupportedSurfaceCombination.FeatureSettings(
                        CameraMode.CONCURRENT_CAMERA,
                        DynamicRange.BIT_DEPTH_8_BIT,
                    ),
                    combination.surfaceConfigList,
                )
            assertThat(isSupported).isTrue()
        }
    }

    @Test
    @Config(minSdk = Build.VERSION_CODES.S)
    fun checkUltraHighResolutionSurfaceCombinationSupportedInUltraHighCameraMode() {
        setupCamera(
            maximumResolutionSupportedSizes = maximumResolutionSupportedSizes,
            maximumResolutionHighResolutionSupportedSizes =
                maximumResolutionHighResolutionSupportedSizes,
            capabilities =
                intArrayOf(
                    CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_ULTRA_HIGH_RESOLUTION_SENSOR
                ),
        )
        val supportedSurfaceCombination =
            SupportedSurfaceCombination(
                context,
                fakeCameraMetadata,
                mockEncoderProfilesAdapter,
                NO_OP_FEATURE_COMBINATION_QUERY,
            )
        GuaranteedConfigurationsUtil.getUltraHighResolutionSupportedCombinationList().forEach {
            assertThat(
                    supportedSurfaceCombination.checkSupported(
                        SupportedSurfaceCombination.FeatureSettings(
                            ULTRA_HIGH_RESOLUTION_CAMERA,
                            DynamicRange.BIT_DEPTH_8_BIT,
                        ),
                        it.surfaceConfigList,
                    )
                )
                .isTrue()
        }
    }

    @Test
    fun checkSurfaceCombinationSupportForHighSpeed() {
        setupCamera(
            capabilities = intArrayOf(REQUEST_AVAILABLE_CAPABILITIES_CONSTRAINED_HIGH_SPEED_VIDEO),
            supportedHighSpeedSizeAndFpsMap = commonHighSpeedSupportedSizeFpsMap,
        )
        val supportedSurfaceCombination =
            SupportedSurfaceCombination(
                context,
                fakeCameraMetadata,
                mockEncoderProfilesAdapter,
                NO_OP_FEATURE_COMBINATION_QUERY,
            )
        val featureSettings =
            SupportedSurfaceCombination.FeatureSettings(
                CameraMode.DEFAULT,
                DynamicRange.BIT_DEPTH_8_BIT,
                isHighSpeedOn = true,
            )

        // The expected SurfaceConfig is PRIV + RECORD because the max high speed size 1920x1080 is
        // between PREVIEW and RECORD size.
        val shouldSupportCombinations =
            listOf(
                SurfaceCombination().apply {
                    addSurfaceConfig(SurfaceConfig.create(ConfigType.PRIV, ConfigSize.RECORD))
                },
                SurfaceCombination().apply {
                    addSurfaceConfig(SurfaceConfig.create(ConfigType.PRIV, ConfigSize.PREVIEW))
                    addSurfaceConfig(SurfaceConfig.create(ConfigType.PRIV, ConfigSize.PREVIEW))
                },
            )
        shouldSupportCombinations.forEach {
            assertThat(
                    supportedSurfaceCombination.checkSupported(
                        featureSettings,
                        it.surfaceConfigList,
                    )
                )
                .isTrue()
        }

        val shouldNotSupportCombinations =
            listOf(
                SurfaceCombination().apply {
                    addSurfaceConfig(SurfaceConfig.create(ConfigType.PRIV, ConfigSize.MAXIMUM))
                },
                SurfaceCombination().apply {
                    addSurfaceConfig(SurfaceConfig.create(ConfigType.PRIV, ConfigSize.PREVIEW))
                    addSurfaceConfig(SurfaceConfig.create(ConfigType.JPEG, ConfigSize.MAXIMUM))
                },
                SurfaceCombination().apply {
                    addSurfaceConfig(SurfaceConfig.create(ConfigType.PRIV, ConfigSize.PREVIEW))
                    addSurfaceConfig(SurfaceConfig.create(ConfigType.YUV, ConfigSize.PREVIEW))
                },
            )
        shouldNotSupportCombinations.forEach {
            assertThat(
                    supportedSurfaceCombination.checkSupported(
                        featureSettings,
                        it.surfaceConfigList,
                    )
                )
                .isFalse()
        }
    }

    // //////////////////////////////////////////////////////////////////////////////////////////
    //
    // Surface config transformation tests
    //
    // //////////////////////////////////////////////////////////////////////////////////////////

    @Test
    fun transformSurfaceConfigWithYUVAnalysisSize() {
        setupCamera(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY)
        val supportedSurfaceCombination =
            SupportedSurfaceCombination(
                context,
                fakeCameraMetadata,
                mockEncoderProfilesAdapter,
                NO_OP_FEATURE_COMBINATION_QUERY,
            )
        val surfaceConfig =
            supportedSurfaceCombination.transformSurfaceConfig(
                CameraMode.DEFAULT,
                ImageFormat.YUV_420_888,
                vgaSize,
                DEFAULT_STREAM_USE_CASE,
            )
        val expectedSurfaceConfig = SurfaceConfig.create(ConfigType.YUV, ConfigSize.VGA)
        assertThat(surfaceConfig).isEqualTo(expectedSurfaceConfig)
    }

    @Test
    fun transformSurfaceConfigWithYUVPreviewSize() {
        setupCamera(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY)
        val supportedSurfaceCombination =
            SupportedSurfaceCombination(
                context,
                fakeCameraMetadata,
                mockEncoderProfilesAdapter,
                NO_OP_FEATURE_COMBINATION_QUERY,
            )
        val surfaceConfig =
            supportedSurfaceCombination.transformSurfaceConfig(
                CameraMode.DEFAULT,
                ImageFormat.YUV_420_888,
                previewSize,
                DEFAULT_STREAM_USE_CASE,
            )
        val expectedSurfaceConfig = SurfaceConfig.create(ConfigType.YUV, ConfigSize.PREVIEW)
        assertThat(surfaceConfig).isEqualTo(expectedSurfaceConfig)
    }

    @Test
    fun transformSurfaceConfigWithYUVRecordSize() {
        setupCamera(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY)
        val supportedSurfaceCombination =
            SupportedSurfaceCombination(
                context,
                fakeCameraMetadata,
                mockEncoderProfilesAdapter,
                NO_OP_FEATURE_COMBINATION_QUERY,
            )
        val surfaceConfig =
            supportedSurfaceCombination.transformSurfaceConfig(
                CameraMode.DEFAULT,
                ImageFormat.YUV_420_888,
                recordSize,
                DEFAULT_STREAM_USE_CASE,
            )
        val expectedSurfaceConfig = SurfaceConfig.create(ConfigType.YUV, ConfigSize.RECORD)
        assertThat(surfaceConfig).isEqualTo(expectedSurfaceConfig)
    }

    @Test
    fun transformSurfaceConfigWithYUVMaximumSize() {
        setupCamera(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY)
        val supportedSurfaceCombination =
            SupportedSurfaceCombination(
                context,
                fakeCameraMetadata,
                mockEncoderProfilesAdapter,
                NO_OP_FEATURE_COMBINATION_QUERY,
            )
        val surfaceConfig =
            supportedSurfaceCombination.transformSurfaceConfig(
                CameraMode.DEFAULT,
                ImageFormat.YUV_420_888,
                maximumSize,
                DEFAULT_STREAM_USE_CASE,
            )
        val expectedSurfaceConfig = SurfaceConfig.create(ConfigType.YUV, ConfigSize.MAXIMUM)
        assertThat(surfaceConfig).isEqualTo(expectedSurfaceConfig)
    }

    @Test
    fun transformSurfaceConfigWithJPEGAnalysisSize() {
        setupCamera(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY)
        val supportedSurfaceCombination =
            SupportedSurfaceCombination(
                context,
                fakeCameraMetadata,
                mockEncoderProfilesAdapter,
                NO_OP_FEATURE_COMBINATION_QUERY,
            )
        val surfaceConfig =
            supportedSurfaceCombination.transformSurfaceConfig(
                CameraMode.DEFAULT,
                JPEG,
                vgaSize,
                DEFAULT_STREAM_USE_CASE,
            )
        val expectedSurfaceConfig = SurfaceConfig.create(ConfigType.JPEG, ConfigSize.VGA)
        assertThat(surfaceConfig).isEqualTo(expectedSurfaceConfig)
    }

    @Test
    fun transformSurfaceConfigWithJPEGPreviewSize() {
        setupCamera(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY)
        val supportedSurfaceCombination =
            SupportedSurfaceCombination(
                context,
                fakeCameraMetadata,
                mockEncoderProfilesAdapter,
                NO_OP_FEATURE_COMBINATION_QUERY,
            )
        val surfaceConfig =
            supportedSurfaceCombination.transformSurfaceConfig(
                CameraMode.DEFAULT,
                JPEG,
                previewSize,
                DEFAULT_STREAM_USE_CASE,
            )
        val expectedSurfaceConfig = SurfaceConfig.create(ConfigType.JPEG, ConfigSize.PREVIEW)
        assertThat(surfaceConfig).isEqualTo(expectedSurfaceConfig)
    }

    @Test
    fun transformSurfaceConfigWithJPEGRecordSize() {
        setupCamera(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY)
        val supportedSurfaceCombination =
            SupportedSurfaceCombination(
                context,
                fakeCameraMetadata,
                mockEncoderProfilesAdapter,
                NO_OP_FEATURE_COMBINATION_QUERY,
            )
        val surfaceConfig =
            supportedSurfaceCombination.transformSurfaceConfig(
                CameraMode.DEFAULT,
                JPEG,
                recordSize,
                DEFAULT_STREAM_USE_CASE,
            )
        val expectedSurfaceConfig = SurfaceConfig.create(ConfigType.JPEG, ConfigSize.RECORD)
        assertThat(surfaceConfig).isEqualTo(expectedSurfaceConfig)
    }

    @Test
    fun transformSurfaceConfigWithJPEGMaximumSize() {
        setupCamera(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY)
        val supportedSurfaceCombination =
            SupportedSurfaceCombination(
                context,
                fakeCameraMetadata,
                mockEncoderProfilesAdapter,
                NO_OP_FEATURE_COMBINATION_QUERY,
            )
        val surfaceConfig =
            supportedSurfaceCombination.transformSurfaceConfig(
                CameraMode.DEFAULT,
                JPEG,
                maximumSize,
                DEFAULT_STREAM_USE_CASE,
            )
        val expectedSurfaceConfig = SurfaceConfig.create(ConfigType.JPEG, ConfigSize.MAXIMUM)
        assertThat(surfaceConfig).isEqualTo(expectedSurfaceConfig)
    }

    @Test
    fun transformSurfaceConfigWithPRIVS720PSizeInConcurrentMode() {
        Shadows.shadowOf(context.packageManager)
            .setSystemFeature(PackageManager.FEATURE_CAMERA_CONCURRENT, true)
        setupCamera(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY)
        val supportedSurfaceCombination =
            SupportedSurfaceCombination(
                context,
                fakeCameraMetadata,
                mockEncoderProfilesAdapter,
                NO_OP_FEATURE_COMBINATION_QUERY,
            )
        val surfaceConfig =
            supportedSurfaceCombination.transformSurfaceConfig(
                CameraMode.CONCURRENT_CAMERA,
                PRIVATE,
                RESOLUTION_720P,
                DEFAULT_STREAM_USE_CASE,
            )
        val expectedSurfaceConfig = SurfaceConfig.create(ConfigType.PRIV, S720P_16_9)
        assertThat(surfaceConfig).isEqualTo(expectedSurfaceConfig)
    }

    @Test
    fun transformSurfaceConfigWithYUVS720PSizeInConcurrentMode() {
        Shadows.shadowOf(context.packageManager)
            .setSystemFeature(PackageManager.FEATURE_CAMERA_CONCURRENT, true)
        setupCamera(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY)
        val supportedSurfaceCombination =
            SupportedSurfaceCombination(
                context,
                fakeCameraMetadata,
                mockEncoderProfilesAdapter,
                NO_OP_FEATURE_COMBINATION_QUERY,
            )
        val surfaceConfig =
            supportedSurfaceCombination.transformSurfaceConfig(
                CameraMode.CONCURRENT_CAMERA,
                ImageFormat.YUV_420_888,
                RESOLUTION_720P,
                DEFAULT_STREAM_USE_CASE,
            )
        val expectedSurfaceConfig = SurfaceConfig.create(ConfigType.YUV, S720P_16_9)
        assertThat(surfaceConfig).isEqualTo(expectedSurfaceConfig)
    }

    @Test
    fun transformSurfaceConfigWithJPEGS720PSizeInConcurrentMode() {
        Shadows.shadowOf(context.packageManager)
            .setSystemFeature(PackageManager.FEATURE_CAMERA_CONCURRENT, true)
        setupCamera(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY)
        val supportedSurfaceCombination =
            SupportedSurfaceCombination(
                context,
                fakeCameraMetadata,
                mockEncoderProfilesAdapter,
                NO_OP_FEATURE_COMBINATION_QUERY,
            )
        val surfaceConfig =
            supportedSurfaceCombination.transformSurfaceConfig(
                CameraMode.CONCURRENT_CAMERA,
                JPEG,
                RESOLUTION_720P,
                DEFAULT_STREAM_USE_CASE,
            )
        val expectedSurfaceConfig = SurfaceConfig.create(ConfigType.JPEG, S720P_16_9)
        assertThat(surfaceConfig).isEqualTo(expectedSurfaceConfig)
    }

    @Test
    fun transformSurfaceConfigWithPRIVS1440PSizeInConcurrentMode() {
        Shadows.shadowOf(context.packageManager)
            .setSystemFeature(PackageManager.FEATURE_CAMERA_CONCURRENT, true)
        setupCamera(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY)
        val supportedSurfaceCombination =
            SupportedSurfaceCombination(
                context,
                fakeCameraMetadata,
                mockEncoderProfilesAdapter,
                NO_OP_FEATURE_COMBINATION_QUERY,
            )
        val surfaceConfig =
            supportedSurfaceCombination.transformSurfaceConfig(
                CameraMode.CONCURRENT_CAMERA,
                PRIVATE,
                RESOLUTION_1440P,
                DEFAULT_STREAM_USE_CASE,
            )
        val expectedSurfaceConfig = SurfaceConfig.create(ConfigType.PRIV, S1440P_4_3)
        assertThat(surfaceConfig).isEqualTo(expectedSurfaceConfig)
    }

    @Test
    fun transformSurfaceConfigWithYUVS1440PSizeInConcurrentMode() {
        Shadows.shadowOf(context.packageManager)
            .setSystemFeature(PackageManager.FEATURE_CAMERA_CONCURRENT, true)
        setupCamera(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY)
        val supportedSurfaceCombination =
            SupportedSurfaceCombination(
                context,
                fakeCameraMetadata,
                mockEncoderProfilesAdapter,
                NO_OP_FEATURE_COMBINATION_QUERY,
            )
        val surfaceConfig =
            supportedSurfaceCombination.transformSurfaceConfig(
                CameraMode.CONCURRENT_CAMERA,
                ImageFormat.YUV_420_888,
                RESOLUTION_1440P,
                DEFAULT_STREAM_USE_CASE,
            )
        val expectedSurfaceConfig = SurfaceConfig.create(ConfigType.YUV, S1440P_4_3)
        assertThat(surfaceConfig).isEqualTo(expectedSurfaceConfig)
    }

    @Test
    fun transformSurfaceConfigWithJPEGS1440PSizeInConcurrentMode() {
        Shadows.shadowOf(context.packageManager)
            .setSystemFeature(PackageManager.FEATURE_CAMERA_CONCURRENT, true)
        setupCamera(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY)
        val supportedSurfaceCombination =
            SupportedSurfaceCombination(
                context,
                fakeCameraMetadata,
                mockEncoderProfilesAdapter,
                NO_OP_FEATURE_COMBINATION_QUERY,
            )
        val surfaceConfig =
            supportedSurfaceCombination.transformSurfaceConfig(
                CameraMode.CONCURRENT_CAMERA,
                JPEG,
                RESOLUTION_1440P,
                DEFAULT_STREAM_USE_CASE,
            )
        val expectedSurfaceConfig = SurfaceConfig.create(ConfigType.JPEG, S1440P_4_3)
        assertThat(surfaceConfig).isEqualTo(expectedSurfaceConfig)
    }

    @Test
    @Config(minSdk = 31)
    fun transformSurfaceConfigWithUltraHighResolution() {
        setupCamera(
            maximumResolutionSupportedSizes = maximumResolutionSupportedSizes,
            maximumResolutionHighResolutionSupportedSizes =
                maximumResolutionHighResolutionSupportedSizes,
            capabilities =
                intArrayOf(
                    CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_ULTRA_HIGH_RESOLUTION_SENSOR
                ),
        )
        val supportedSurfaceCombination =
            SupportedSurfaceCombination(
                context,
                fakeCameraMetadata,
                mockEncoderProfilesAdapter,
                NO_OP_FEATURE_COMBINATION_QUERY,
            )
        assertThat(
                supportedSurfaceCombination.transformSurfaceConfig(
                    CameraMode.ULTRA_HIGH_RESOLUTION_CAMERA,
                    PRIVATE,
                    ultraHighMaximumSize,
                    DEFAULT_STREAM_USE_CASE,
                    isUltraHighResolution = true,
                )
            )
            .isEqualTo(SurfaceConfig.create(ConfigType.PRIV, ConfigSize.ULTRA_MAXIMUM))
        assertThat(
                supportedSurfaceCombination.transformSurfaceConfig(
                    CameraMode.ULTRA_HIGH_RESOLUTION_CAMERA,
                    ImageFormat.YUV_420_888,
                    ultraHighMaximumSize,
                    DEFAULT_STREAM_USE_CASE,
                    isUltraHighResolution = true,
                )
            )
            .isEqualTo(SurfaceConfig.create(ConfigType.YUV, ConfigSize.ULTRA_MAXIMUM))
        assertThat(
                supportedSurfaceCombination.transformSurfaceConfig(
                    CameraMode.ULTRA_HIGH_RESOLUTION_CAMERA,
                    JPEG,
                    ultraHighMaximumSize,
                    DEFAULT_STREAM_USE_CASE,
                    isUltraHighResolution = true,
                )
            )
            .isEqualTo(SurfaceConfig.create(ConfigType.JPEG, ConfigSize.ULTRA_MAXIMUM))
        assertThat(
                supportedSurfaceCombination.transformSurfaceConfig(
                    CameraMode.DEFAULT,
                    JPEG,
                    ultraHighMaximumSize,
                    DEFAULT_STREAM_USE_CASE,
                    isUltraHighResolution = true,
                )
            )
            .isEqualTo(SurfaceConfig.create(ConfigType.JPEG, ConfigSize.NOT_SUPPORT))
        assertThat(
                supportedSurfaceCombination.transformSurfaceConfig(
                    CameraMode.ULTRA_HIGH_RESOLUTION_CAMERA,
                    JPEG,
                    ultraHighMaximumSize,
                    DEFAULT_STREAM_USE_CASE,
                    isUltraHighResolution = false,
                )
            )
            .isEqualTo(SurfaceConfig.create(ConfigType.JPEG, ConfigSize.NOT_SUPPORT))
    }

    @Test
    fun transformSurfaceConfigWithUnsupportedFormatRecordSize() {
        setupCamera(
            CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY,
            supportedFormats = intArrayOf(ImageFormat.YUV_420_888, JPEG, PRIVATE),
        )
        val supportedSurfaceCombination =
            SupportedSurfaceCombination(
                context,
                fakeCameraMetadata,
                mockEncoderProfilesAdapter,
                NO_OP_FEATURE_COMBINATION_QUERY,
            )
        val surfaceConfig =
            supportedSurfaceCombination.transformSurfaceConfig(
                CameraMode.DEFAULT,
                JPEG_R,
                recordSize,
                DEFAULT_STREAM_USE_CASE,
            )
        val expectedSurfaceConfig = SurfaceConfig.create(ConfigType.JPEG_R, ConfigSize.RECORD)
        assertThat(surfaceConfig).isEqualTo(expectedSurfaceConfig)
    }

    @Test
    fun transformSurfaceConfigWithUnsupportedFormatMaximumSize() {
        setupCamera(
            CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY,
            supportedFormats = intArrayOf(ImageFormat.YUV_420_888, JPEG, PRIVATE),
        )
        val supportedSurfaceCombination =
            SupportedSurfaceCombination(
                context,
                fakeCameraMetadata,
                mockEncoderProfilesAdapter,
                NO_OP_FEATURE_COMBINATION_QUERY,
            )
        val surfaceConfig =
            supportedSurfaceCombination.transformSurfaceConfig(
                CameraMode.DEFAULT,
                JPEG_R,
                maximumSize,
                DEFAULT_STREAM_USE_CASE,
            )
        val expectedSurfaceConfig = SurfaceConfig.create(ConfigType.JPEG_R, ConfigSize.MAXIMUM)
        assertThat(surfaceConfig).isEqualTo(expectedSurfaceConfig)
    }

    // //////////////////////////////////////////////////////////////////////////////////////////
    //
    // Resolution selection tests for LEGACY-level guaranteed configurations
    //
    // //////////////////////////////////////////////////////////////////////////////////////////

    /** PRIV/MAXIMUM */
    @Test
    fun canSelectCorrectSize_singlePrivStream_inLegacyDevice() {
        val privUseCase = createUseCase(CaptureType.VIDEO_CAPTURE)
        val useCaseExpectedResultMap =
            mutableMapOf<UseCase, Size>().apply { put(privUseCase, maximumSize) }
        getSuggestedSpecsAndVerify(useCaseExpectedResultMap)
    }

    /** JPEG/MAXIMUM */
    @Test
    fun canSelectCorrectSize_singleJpegStream_inLegacyDevice() {
        val jpegUseCase = createUseCase(CaptureType.IMAGE_CAPTURE)
        val useCaseExpectedResultMap =
            mutableMapOf<UseCase, Size>().apply { put(jpegUseCase, maximumSize) }
        getSuggestedSpecsAndVerify(useCaseExpectedResultMap)
    }

    /** YUV/MAXIMUM */
    @Test
    fun canSelectCorrectSize_singleYuvStream_inLegacyDevice() {
        val yuvUseCase = createUseCase(CaptureType.IMAGE_ANALYSIS)
        val useCaseExpectedResultMap =
            mutableMapOf<UseCase, Size>().apply { put(yuvUseCase, maximumSize) }
        getSuggestedSpecsAndVerify(useCaseExpectedResultMap)
    }

    /** PRIV/PREVIEW + JPEG/MAXIMUM */
    @Test
    fun canSelectCorrectSizes_privPlusJpeg_inLegacyDevice() {
        val privUseCase = createUseCase(CaptureType.PREVIEW)
        val jpegUseCase = createUseCase(CaptureType.IMAGE_CAPTURE)
        val useCaseExpectedResultMap =
            mutableMapOf<UseCase, Size>().apply {
                put(privUseCase, if (Build.VERSION.SDK_INT == 21) RESOLUTION_VGA else previewSize)
                put(jpegUseCase, maximumSize)
            }
        getSuggestedSpecsAndVerify(useCaseExpectedResultMap)
    }

    /** YUV/PREVIEW + JPEG/MAXIMUM */
    @Test
    fun canSelectCorrectSizes_yuvPlusJpeg_inLegacyDevice() {
        val yuvUseCase = createUseCase(CaptureType.IMAGE_ANALYSIS) // YUV
        val jpegUseCase = createUseCase(CaptureType.IMAGE_CAPTURE) // JPEG
        val useCaseExpectedResultMap =
            mutableMapOf<UseCase, Size>().apply {
                put(yuvUseCase, if (Build.VERSION.SDK_INT == 21) RESOLUTION_VGA else previewSize)
                put(jpegUseCase, maximumSize)
            }
        getSuggestedSpecsAndVerify(useCaseExpectedResultMap)
    }

    /** PRIV/PREVIEW + PRIV/PREVIEW */
    @Test
    fun canSelectCorrectSizes_privPlusPriv_inLegacyDevice() {
        val privUseCase1 = createUseCase(CaptureType.PREVIEW) // PRIV
        val privUseCase2 = createUseCase(CaptureType.VIDEO_CAPTURE) // PRIV
        val useCaseExpectedResultMap =
            mutableMapOf<UseCase, Size>().apply {
                put(privUseCase1, if (Build.VERSION.SDK_INT == 21) RESOLUTION_VGA else previewSize)
                put(privUseCase2, if (Build.VERSION.SDK_INT == 21) RESOLUTION_VGA else previewSize)
            }
        getSuggestedSpecsAndVerify(useCaseExpectedResultMap)
    }

    /** PRIV/PREVIEW + YUV/PREVIEW */
    @Test
    fun canSelectCorrectSizes_privPlusYuv_inLegacyDevice() {
        val privUseCase = createUseCase(CaptureType.PREVIEW) // PRIV
        val yuvUseCase = createUseCase(CaptureType.IMAGE_ANALYSIS) // YUV
        val useCaseExpectedResultMap =
            mutableMapOf<UseCase, Size>().apply {
                put(privUseCase, if (Build.VERSION.SDK_INT == 21) RESOLUTION_VGA else previewSize)
                put(yuvUseCase, if (Build.VERSION.SDK_INT == 21) RESOLUTION_VGA else previewSize)
            }
        getSuggestedSpecsAndVerify(useCaseExpectedResultMap)
    }

    /** PRIV/PREVIEW + YUV/PREVIEW + JPEG/MAXIMUM */
    @Test
    fun canSelectCorrectSizes_privPlusYuvPlusJpeg_inLegacyDevice() {
        val privUseCase = createUseCase(CaptureType.PREVIEW) // PRIV
        val yuvUseCase = createUseCase(CaptureType.IMAGE_ANALYSIS) // YUV
        val jpegUseCase = createUseCase(CaptureType.IMAGE_CAPTURE) // JPEG
        val useCaseExpectedResultMap =
            mutableMapOf<UseCase, Size>().apply {
                put(privUseCase, if (Build.VERSION.SDK_INT == 21) RESOLUTION_VGA else previewSize)
                put(yuvUseCase, if (Build.VERSION.SDK_INT == 21) RESOLUTION_VGA else previewSize)
                put(jpegUseCase, maximumSize)
            }
        getSuggestedSpecsAndVerify(useCaseExpectedResultMap)
    }

    /** Unsupported PRIV + JPEG + PRIV for legacy level devices */
    @Test
    fun throwsException_unsupportedConfiguration_inLegacyDevice() {
        val privUseCase1 = createUseCase(CaptureType.PREVIEW) // PRIV
        val jpegUseCase = createUseCase(CaptureType.IMAGE_CAPTURE) // JPEG
        val privUseCas2 = createUseCase(CaptureType.VIDEO_CAPTURE) // PRIV
        val useCaseExpectedResultMap =
            mutableMapOf<UseCase, Size>().apply {
                put(privUseCase1, RESOLUTION_VGA)
                put(jpegUseCase, RESOLUTION_VGA)
                put(privUseCas2, RESOLUTION_VGA)
            }
        Assert.assertThrows(IllegalArgumentException::class.java) {
            getSuggestedSpecsAndVerify(useCaseExpectedResultMap)
        }
    }

    // //////////////////////////////////////////////////////////////////////////////////////////
    //
    // Resolution selection tests for LIMITED-level guaranteed configurations
    //
    // //////////////////////////////////////////////////////////////////////////////////////////

    /** PRIV/PREVIEW + PRIV/RECORD */
    @Test
    fun canSelectCorrectSizes_privPlusPriv_inLimitedDevice() {
        val privUseCase1 = createUseCase(CaptureType.VIDEO_CAPTURE) // PRIV
        val privUseCas2 = createUseCase(CaptureType.PREVIEW) // PRIV
        val useCaseExpectedResultMap =
            mutableMapOf<UseCase, Size>().apply {
                put(privUseCase1, recordSize)
                put(privUseCas2, previewSize)
            }
        getSuggestedSpecsAndVerify(
            useCaseExpectedResultMap,
            hardwareLevel = INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED,
        )
    }

    /** PRIV/PREVIEW + YUV/RECORD */
    @Test
    fun canSelectCorrectSizes_privPlusYuv_inLimitedDevice() {
        val privUseCase = createUseCase(CaptureType.PREVIEW) // PRIV
        val yuvUseCase = createUseCase(CaptureType.IMAGE_ANALYSIS) // YUV
        val useCaseExpectedResultMap =
            mutableMapOf<UseCase, Size>().apply {
                put(privUseCase, previewSize)
                put(yuvUseCase, recordSize)
            }
        getSuggestedSpecsAndVerify(
            useCaseExpectedResultMap,
            hardwareLevel = INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED,
        )
    }

    /** YUV/PREVIEW + YUV/RECORD */
    @Test
    fun canSelectCorrectSizes_yuvPlusYuv_inLimitedDevice() {
        val yuvUseCase1 = createUseCase(CaptureType.IMAGE_ANALYSIS) // YUV
        val yuvUseCase2 = createUseCase(CaptureType.IMAGE_ANALYSIS) // YUV
        val useCaseExpectedResultMap =
            mutableMapOf<UseCase, Size>().apply {
                put(yuvUseCase1, recordSize)
                put(yuvUseCase2, previewSize)
            }
        getSuggestedSpecsAndVerify(
            useCaseExpectedResultMap,
            hardwareLevel = INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED,
        )
    }

    /** PRIV/PREVIEW + PRIV/RECORD + JPEG/RECORD */
    @Test
    fun canSelectCorrectSizes_privPlusPrivPlusJpeg_inLimitedDevice() {
        val privUseCase1 = createUseCase(CaptureType.VIDEO_CAPTURE) // PRIV
        val privUseCase2 = createUseCase(CaptureType.PREVIEW) // PRIV
        val jpegUseCase = createUseCase(CaptureType.IMAGE_CAPTURE) // JPEG
        val useCaseExpectedResultMap =
            mutableMapOf<UseCase, Size>().apply {
                put(privUseCase1, recordSize)
                put(privUseCase2, previewSize)
                put(jpegUseCase, recordSize)
            }
        getSuggestedSpecsAndVerify(
            useCaseExpectedResultMap,
            hardwareLevel = INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED,
        )
    }

    /** PRIV/PREVIEW + YUV/RECORD + JPEG/RECORD */
    @Test
    fun canSelectCorrectSizes_privPlusYuvPlusJpeg_inLimitedDevice() {
        val privUseCase = createUseCase(CaptureType.PREVIEW) // PRIV
        val yuvUseCase = createUseCase(CaptureType.IMAGE_ANALYSIS) // YUV
        val jpegUseCase = createUseCase(CaptureType.IMAGE_CAPTURE) // JPEG
        val useCaseExpectedResultMap =
            mutableMapOf<UseCase, Size>().apply {
                put(privUseCase, previewSize)
                put(yuvUseCase, recordSize)
                put(jpegUseCase, recordSize)
            }
        getSuggestedSpecsAndVerify(
            useCaseExpectedResultMap,
            hardwareLevel = INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED,
        )
    }

    /** YUV/PREVIEW + YUV/PREVIEW + JPEG/MAXIMUM */
    @Test
    fun canSelectCorrectSizes_yuvPlusYuvPlusJpeg_inLimitedDevice() {
        val yuvUseCase1 = createUseCase(CaptureType.IMAGE_ANALYSIS) // YUV
        val yuvUseCase2 = createUseCase(CaptureType.IMAGE_ANALYSIS) // YUV
        val jpegUseCase = createUseCase(CaptureType.IMAGE_CAPTURE) // JPEG
        val useCaseExpectedResultMap =
            mutableMapOf<UseCase, Size>().apply {
                put(yuvUseCase1, previewSize)
                put(yuvUseCase2, previewSize)
                put(jpegUseCase, maximumSize)
            }
        getSuggestedSpecsAndVerify(
            useCaseExpectedResultMap,
            hardwareLevel = INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED,
        )
    }

    /** Unsupported YUV + PRIV + YUV for limited level devices */
    @Test
    fun throwsException_unsupportedConfiguration_inLimitedDevice() {
        val yuvUseCase1 = createUseCase(CaptureType.IMAGE_ANALYSIS) // YUV
        val privUseCase = createUseCase(CaptureType.PREVIEW) // PRIV
        val yuvUseCase2 = createUseCase(CaptureType.IMAGE_ANALYSIS) // YUV
        val useCaseExpectedResultMap =
            mutableMapOf<UseCase, Size>().apply {
                put(yuvUseCase1, RESOLUTION_VGA)
                put(privUseCase, RESOLUTION_VGA)
                put(yuvUseCase2, RESOLUTION_VGA)
            }
        Assert.assertThrows(IllegalArgumentException::class.java) {
            getSuggestedSpecsAndVerify(
                useCaseExpectedResultMap,
                hardwareLevel = INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED,
            )
        }
    }

    // //////////////////////////////////////////////////////////////////////////////////////////
    //
    // Resolution selection tests for FULL-level guaranteed configurations
    //
    // //////////////////////////////////////////////////////////////////////////////////////////

    /** PRIV/PREVIEW + PRIV/MAXIMUM */
    @Test
    fun canSelectCorrectSizes_privPlusPriv_inFullDevice() {
        val privUseCase1 = createUseCase(CaptureType.VIDEO_CAPTURE) // PRIV
        val privUseCase2 = createUseCase(CaptureType.PREVIEW) // PRIV
        val useCaseExpectedResultMap =
            mutableMapOf<UseCase, Size>().apply {
                put(privUseCase1, maximumSize)
                put(privUseCase2, previewSize)
            }
        getSuggestedSpecsAndVerify(
            useCaseExpectedResultMap,
            hardwareLevel = CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL,
        )
    }

    /** PRIV/PREVIEW + YUV/MAXIMUM */
    @Test
    fun canSelectCorrectSizes_privPlusYuv_inFullDevice() {
        val privUseCase = createUseCase(CaptureType.PREVIEW) // PRIV
        val yuvUseCase = createUseCase(CaptureType.IMAGE_ANALYSIS) // YUV
        val useCaseExpectedResultMap =
            mutableMapOf<UseCase, Size>().apply {
                put(privUseCase, previewSize)
                put(yuvUseCase, maximumSize)
            }
        getSuggestedSpecsAndVerify(
            useCaseExpectedResultMap,
            hardwareLevel = CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL,
        )
    }

    /** YUV/PREVIEW + YUV/MAXIMUM */
    @Test
    fun canSelectCorrectSizes_yuvPlusYuv_inFullDevice() {
        val yuvUseCase1 = createUseCase(CaptureType.IMAGE_ANALYSIS) // YUV
        val yuvUseCase2 = createUseCase(CaptureType.IMAGE_ANALYSIS) // YUV
        val useCaseExpectedResultMap =
            mutableMapOf<UseCase, Size>().apply {
                put(yuvUseCase1, maximumSize)
                put(yuvUseCase2, previewSize)
            }
        getSuggestedSpecsAndVerify(
            useCaseExpectedResultMap,
            hardwareLevel = CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL,
        )
    }

    /** PRIV/PREVIEW + PRIV/PREVIEW + JPEG/MAXIMUM */
    @Test
    fun canSelectCorrectSizes_privPlusPrivPlusJpeg_inFullDevice() {
        val jpegUseCase = createUseCase(CaptureType.IMAGE_CAPTURE) // JPEG
        val privUseCase1 = createUseCase(CaptureType.VIDEO_CAPTURE) // PRIV
        val privUseCase2 = createUseCase(CaptureType.PREVIEW) // PRIV
        val useCaseExpectedResultMap =
            mutableMapOf<UseCase, Size>().apply {
                put(jpegUseCase, maximumSize)
                put(privUseCase1, previewSize)
                put(privUseCase2, previewSize)
            }
        getSuggestedSpecsAndVerify(
            useCaseExpectedResultMap,
            hardwareLevel = CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL,
        )
    }

    /** YUV/VGA + PRIV/PREVIEW + YUV/MAXIMUM */
    @Test
    fun canSelectCorrectSizes_yuvPlusPrivPlusYuv_inFullDevice() {
        val privUseCase = createUseCase(CaptureType.PREVIEW) // PRIV
        val yuvUseCase1 = createUseCase(CaptureType.IMAGE_ANALYSIS) // YUV
        val yuvUseCase2 = createUseCase(CaptureType.IMAGE_ANALYSIS) // YUV
        val useCaseExpectedResultMap =
            mutableMapOf<UseCase, Size>().apply {
                put(privUseCase, previewSize)
                put(yuvUseCase1, maximumSize)
                put(yuvUseCase2, RESOLUTION_VGA)
            }
        getSuggestedSpecsAndVerify(
            useCaseExpectedResultMap,
            hardwareLevel = CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL,
        )
    }

    /** YUV/VGA + YUV/PREVIEW + YUV/MAXIMUM */
    @Test
    fun canSelectCorrectSizes_yuvPlusYuvPlusYuv_inFullDevice() {
        val yuvUseCase1 = createUseCase(CaptureType.IMAGE_ANALYSIS) // YUV
        val yuvUseCase2 = createUseCase(CaptureType.IMAGE_ANALYSIS) // YUV
        val yuvUseCase3 = createUseCase(CaptureType.IMAGE_ANALYSIS) // YUV
        val useCaseExpectedResultMap =
            mutableMapOf<UseCase, Size>().apply {
                put(yuvUseCase1, maximumSize)
                put(yuvUseCase2, previewSize)
                put(yuvUseCase3, RESOLUTION_VGA)
            }
        getSuggestedSpecsAndVerify(
            useCaseExpectedResultMap,
            hardwareLevel = CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL,
        )
    }

    /** Unsupported PRIV + PRIV + YUV + RAW for full level devices */
    @Test
    fun throwsException_unsupportedConfiguration_inFullDevice() {
        val privUseCase1 = createUseCase(CaptureType.VIDEO_CAPTURE) // PRIV
        val privUseCase2 = createUseCase(CaptureType.PREVIEW) // PRIV
        val yuvUseCase = createUseCase(CaptureType.IMAGE_ANALYSIS) // YUV
        val rawUseCase = createRawUseCase() // RAW
        val useCaseExpectedResultMap =
            mutableMapOf<UseCase, Size>().apply {
                put(privUseCase1, RESOLUTION_VGA)
                put(privUseCase2, RESOLUTION_VGA)
                put(yuvUseCase, RESOLUTION_VGA)
                put(rawUseCase, RESOLUTION_VGA)
            }
        assertThrows(IllegalArgumentException::class.java) {
            getSuggestedSpecsAndVerify(
                useCaseExpectedResultMap,
                hardwareLevel = INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED,
            )
        }
    }

    // //////////////////////////////////////////////////////////////////////////////////////////
    //
    // Resolution selection tests for Level-3 guaranteed configurations
    //
    // //////////////////////////////////////////////////////////////////////////////////////////

    /** PRIV/PREVIEW + PRIV/VGA + YUV/MAXIMUM + RAW/MAXIMUM */
    @Test
    fun canSelectCorrectSizes_privPlusPrivPlusYuvPlusRaw_inLevel3Device() {
        val privUseCase1 = createUseCase(CaptureType.VIDEO_CAPTURE) // PRIV
        val privUseCase2 = createUseCase(CaptureType.PREVIEW) // PRIV
        val yuvUseCase = createUseCase(CaptureType.IMAGE_ANALYSIS) // YUV
        val rawUseCase = createRawUseCase() // RAW
        val useCaseExpectedResultMap =
            mutableMapOf<UseCase, Size>().apply {
                put(privUseCase1, previewSize)
                put(privUseCase2, RESOLUTION_VGA)
                put(yuvUseCase, maximumSize)
                put(rawUseCase, maximumSize)
            }
        getSuggestedSpecsAndVerify(
            useCaseExpectedResultMap,
            hardwareLevel = CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_3,
            capabilities = intArrayOf(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_RAW),
        )
    }

    /** PRIV/PREVIEW + PRIV/VGA + JPEG/MAXIMUM + RAW/MAXIMUM */
    @Test
    fun canSelectCorrectSizes_privPlusPrivPlusJpegPlusRaw_inLevel3Device() {
        val privUseCase1 = createUseCase(CaptureType.VIDEO_CAPTURE) // PRIV
        val privUseCase2 = createUseCase(CaptureType.PREVIEW) // PRIV
        val jpegUseCase = createUseCase(CaptureType.IMAGE_CAPTURE) // JPEG
        val rawUseCase = createRawUseCase() // RAW
        val useCaseExpectedResultMap =
            mutableMapOf<UseCase, Size>().apply {
                put(privUseCase1, previewSize)
                put(privUseCase2, RESOLUTION_VGA)
                put(jpegUseCase, maximumSize)
                put(rawUseCase, maximumSize)
            }
        getSuggestedSpecsAndVerify(
            useCaseExpectedResultMap,
            hardwareLevel = CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_3,
            capabilities = intArrayOf(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_RAW),
        )
    }

    /** Unsupported PRIV + YUV + YUV + RAW for level-3 devices */
    @Test
    fun throwsException_unsupportedConfiguration_inLevel3Device() {
        val privUseCase = createUseCase(CaptureType.PREVIEW) // PRIV
        val yuvUseCase1 = createUseCase(CaptureType.IMAGE_ANALYSIS) // YUV
        val yuvUseCase2 = createUseCase(CaptureType.IMAGE_ANALYSIS) // YUV
        val rawUseCase = createRawUseCase() // RAW
        val useCaseExpectedResultMap =
            mutableMapOf<UseCase, Size>().apply {
                put(privUseCase, RESOLUTION_VGA)
                put(yuvUseCase1, RESOLUTION_VGA)
                put(yuvUseCase2, RESOLUTION_VGA)
                put(rawUseCase, RESOLUTION_VGA)
            }
        Assert.assertThrows(IllegalArgumentException::class.java) {
            getSuggestedSpecsAndVerify(
                useCaseExpectedResultMap,
                hardwareLevel = CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_3,
            )
        }
    }

    // //////////////////////////////////////////////////////////////////////////////////////////
    //
    // Resolution selection tests for Burst-capability guaranteed configurations
    //
    // //////////////////////////////////////////////////////////////////////////////////////////

    /** PRIV/PREVIEW + PRIV/MAXIMUM */
    @Test
    fun canSelectCorrectSizes_privPlusPriv_inLimitedDevice_withBurstCapability() {
        val privUseCase1 = createUseCase(CaptureType.VIDEO_CAPTURE) // PRIV
        val privUseCase2 = createUseCase(CaptureType.PREVIEW) // PRIV
        val useCaseExpectedResultMap =
            mutableMapOf<UseCase, Size>().apply {
                put(privUseCase1, maximumSize)
                put(privUseCase2, previewSize)
            }
        getSuggestedSpecsAndVerify(
            useCaseExpectedResultMap,
            hardwareLevel = INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED,
            capabilities =
                intArrayOf(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_BURST_CAPTURE),
        )
    }

    /** PRIV/PREVIEW + YUV/MAXIMUM */
    @Test
    fun canSelectCorrectSizes_privPlusYuv_inLimitedDevice_withBurstCapability() {
        val privUseCase = createUseCase(CaptureType.PREVIEW) // PRIV
        val yuvUseCase = createUseCase(CaptureType.IMAGE_ANALYSIS) // YUV
        val useCaseExpectedResultMap =
            mutableMapOf<UseCase, Size>().apply {
                put(privUseCase, previewSize)
                put(yuvUseCase, maximumSize)
            }
        getSuggestedSpecsAndVerify(
            useCaseExpectedResultMap,
            hardwareLevel = INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED,
            capabilities =
                intArrayOf(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_BURST_CAPTURE),
        )
    }

    /** YUV/PREVIEW + YUV/MAXIMUM */
    @Test
    fun canSelectCorrectSizes_yuvPlusYuv_inLimitedDevice_withBurstCapability() {
        val yuvUseCase1 = createUseCase(CaptureType.IMAGE_ANALYSIS) // YUV
        val yuvUseCase2 = createUseCase(CaptureType.IMAGE_ANALYSIS) // YUV
        val useCaseExpectedResultMap =
            mutableMapOf<UseCase, Size>().apply {
                put(yuvUseCase1, maximumSize)
                put(yuvUseCase2, previewSize)
            }
        getSuggestedSpecsAndVerify(
            useCaseExpectedResultMap,
            hardwareLevel = INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED,
            capabilities =
                intArrayOf(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_BURST_CAPTURE),
        )
    }

    // //////////////////////////////////////////////////////////////////////////////////////////
    //
    // Resolution selection tests for RAW-capability guaranteed configurations
    //
    // //////////////////////////////////////////////////////////////////////////////////////////

    /** RAW/MAX */
    @Test
    fun canSelectCorrectSizes_singleRawStream_inLimitedDevice_withRawCapability() {
        val rawUseCase = createRawUseCase() // RAW
        val useCaseExpectedResultMap =
            mutableMapOf<UseCase, Size>().apply { put(rawUseCase, maximumSize) }
        getSuggestedSpecsAndVerify(
            useCaseExpectedResultMap,
            hardwareLevel = INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED,
            capabilities = intArrayOf(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_RAW),
        )
    }

    /** PRIV/PREVIEW + RAW/MAXIMUM */
    @Test
    fun canSelectCorrectSizes_privPlusRAW_inLimitedDevice_withRawCapability() {
        val privUseCase = createUseCase(CaptureType.PREVIEW) // PRIV
        val rawUseCase = createRawUseCase() // RAW
        val useCaseExpectedResultMap =
            mutableMapOf<UseCase, Size>().apply {
                put(privUseCase, previewSize)
                put(rawUseCase, maximumSize)
            }
        getSuggestedSpecsAndVerify(
            useCaseExpectedResultMap,
            hardwareLevel = INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED,
            capabilities = intArrayOf(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_RAW),
        )
    }

    /** PRIV/PREVIEW + PRIV/PREVIEW + RAW/MAXIMUM */
    @Test
    fun canSelectCorrectSizes_privPlusPrivPlusRAW_inLimitedDevice_withRawCapability() {
        val privUseCase1 = createUseCase(CaptureType.VIDEO_CAPTURE) // PRIV
        val privUseCase2 = createUseCase(CaptureType.PREVIEW) // PRIV
        val rawUseCase = createRawUseCase() // RAW
        val useCaseExpectedResultMap =
            mutableMapOf<UseCase, Size>().apply {
                put(privUseCase1, previewSize)
                put(privUseCase2, previewSize)
                put(rawUseCase, maximumSize)
            }
        getSuggestedSpecsAndVerify(
            useCaseExpectedResultMap,
            hardwareLevel = INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED,
            capabilities = intArrayOf(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_RAW),
        )
    }

    /** PRIV/PREVIEW + YUV/PREVIEW + RAW/MAXIMUM */
    @Test
    fun canSelectCorrectSizes_privPlusYuvPlusRAW_inLimitedDevice_withRawCapability() {
        val privUseCase = createUseCase(CaptureType.PREVIEW) // PRIV
        val yuvUseCase = createUseCase(CaptureType.IMAGE_ANALYSIS) // YUV
        val rawUseCase = createRawUseCase() // RAW
        val useCaseExpectedResultMap =
            mutableMapOf<UseCase, Size>().apply {
                put(privUseCase, previewSize)
                put(yuvUseCase, previewSize)
                put(rawUseCase, maximumSize)
            }
        getSuggestedSpecsAndVerify(
            useCaseExpectedResultMap,
            hardwareLevel = INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED,
            capabilities = intArrayOf(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_RAW),
        )
    }

    /** YUV/PREVIEW + YUV/PREVIEW + RAW/MAXIMUM */
    @Test
    fun canSelectCorrectSizes_yuvPlusYuvPlusRAW_inLimitedDevice_withRawCapability() {
        val yuvUseCase1 = createUseCase(CaptureType.IMAGE_ANALYSIS) // YUV
        val yuvUseCase2 = createUseCase(CaptureType.IMAGE_ANALYSIS) // YUV
        val rawUseCase = createRawUseCase() // RAW
        val useCaseExpectedResultMap =
            mutableMapOf<UseCase, Size>().apply {
                put(yuvUseCase1, previewSize)
                put(yuvUseCase2, previewSize)
                put(rawUseCase, maximumSize)
            }
        getSuggestedSpecsAndVerify(
            useCaseExpectedResultMap,
            hardwareLevel = INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED,
            capabilities = intArrayOf(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_RAW),
        )
    }

    /** PRIV/PREVIEW + JPEG/MAXIMUM + RAW/MAXIMUM */
    @Test
    fun canSelectCorrectSizes_privPlusJpegPlusRAW_inLimitedDevice_withRawCapability() {
        val privUseCase = createUseCase(CaptureType.PREVIEW) // PRIV
        val jpegUseCase = createUseCase(CaptureType.IMAGE_CAPTURE) // JPEG
        val rawUseCase = createRawUseCase() // RAW
        val useCaseExpectedResultMap =
            mutableMapOf<UseCase, Size>().apply {
                put(privUseCase, previewSize)
                put(jpegUseCase, maximumSize)
                put(rawUseCase, maximumSize)
            }
        getSuggestedSpecsAndVerify(
            useCaseExpectedResultMap,
            hardwareLevel = INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED,
            capabilities = intArrayOf(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_RAW),
        )
    }

    /** YUV/PREVIEW + JPEG/MAXIMUM + RAW/MAXIMUM */
    @Test
    fun canSelectCorrectSizes_yuvPlusJpegPlusRAW_inLimitedDevice_withRawCapability() {
        val yuvUseCase = createUseCase(CaptureType.IMAGE_ANALYSIS) // YUV
        val jpegUseCase = createUseCase(CaptureType.IMAGE_CAPTURE) // JPEG
        val rawUseCase = createRawUseCase() // RAW
        val useCaseExpectedResultMap =
            mutableMapOf<UseCase, Size>().apply {
                put(yuvUseCase, previewSize)
                put(jpegUseCase, maximumSize)
                put(rawUseCase, maximumSize)
            }
        getSuggestedSpecsAndVerify(
            useCaseExpectedResultMap,
            hardwareLevel = INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED,
            capabilities = intArrayOf(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_RAW),
        )
    }

    @Test
    fun hasVideoCapture_suggestedStreamSpecZslDisabled() {
        val useCase1 = createUseCase(CaptureType.VIDEO_CAPTURE) // VIDEO
        val useCase2 = createUseCase(CaptureType.PREVIEW) // PREVIEW
        val useCaseExpectedResultMap =
            mutableMapOf<UseCase, Size>().apply {
                put(useCase1, recordSize)
                put(useCase2, previewSize)
            }
        getSuggestedSpecsAndVerify(
            useCaseExpectedResultMap,
            hardwareLevel = INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED,
            hasVideoCapture = true,
        )
    }

    @Test
    fun hasNoVideoCapture_suggestedStreamSpecZslNotDisabled() {
        val privUseCase = createUseCase(CaptureType.PREVIEW) // PREVIEW
        val jpegUseCase = createUseCase(CaptureType.IMAGE_CAPTURE) // JPEG
        val useCaseExpectedResultMap =
            mutableMapOf<UseCase, Size>().apply {
                put(privUseCase, if (Build.VERSION.SDK_INT == 21) RESOLUTION_VGA else previewSize)
                put(jpegUseCase, maximumSize)
            }
        getSuggestedSpecsAndVerify(useCaseExpectedResultMap, hasVideoCapture = false)
    }

    private fun getSuggestedSpecsAndVerifyForHighSpeed(
        useCasesExpectedSizeMap: Map<UseCase, Size>,
        useCasesOutputSizesMap: Map<UseCase, List<Size>>? = null,
        supportedHighSpeedSizeAndFpsMap: Map<Size, List<Range<Int>>>? =
            commonHighSpeedSupportedSizeFpsMap,
        compareExpectedFps: Range<Int>? = null,
        findSupportedFrameRateRanges: Boolean = false,
    ): SurfaceStreamSpecQueryResult {
        return getSuggestedSpecsAndVerify(
            useCasesExpectedSizeMap,
            capabilities = intArrayOf(REQUEST_AVAILABLE_CAPABILITIES_CONSTRAINED_HIGH_SPEED_VIDEO),
            useCasesOutputSizesMap = useCasesOutputSizesMap,
            supportedHighSpeedSizeAndFpsMap = supportedHighSpeedSizeAndFpsMap,
            compareExpectedFps = compareExpectedFps,
            findSupportedFrameRateRanges = findSupportedFrameRateRanges,
            expectedSessionType = SESSION_TYPE_HIGH_SPEED,
        )
    }

    private fun getSuggestedSpecsAndVerify(
        useCasesExpectedResultMap: Map<UseCase, Size>,
        useCasesOutputSizesMap: Map<UseCase, List<Size>>? = null,
        attachedSurfaceInfoList: List<AttachedSurfaceInfo> = emptyList(),
        hardwareLevel: Int = CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY,
        capabilities: IntArray? = null,
        compareWithAtMost: Boolean = false,
        compareExpectedFps: Range<Int>? = null,
        cameraMode: Int = CameraMode.DEFAULT,
        useCasesExpectedDynamicRangeMap: Map<UseCase, DynamicRange> = emptyMap(),
        supportedOutputFormats: IntArray? = null,
        supportedHighSpeedSizeAndFpsMap: Map<Size, List<Range<Int>>>? = null,
        dynamicRangeProfiles: DynamicRangeProfiles? = null,
        default10BitProfile: Long? = null,
        videoStabilization: VideoStabilization = VideoStabilization.UNSPECIFIED,
        hasVideoCapture: Boolean = false,
        findSupportedFrameRateRanges: Boolean = false,
        expectedSessionType: Int = SESSION_TYPE_REGULAR,
        maxFpsBySizeMap: Map<Size, Int> = emptyMap(),
        minFrameDurationMap: Map<Size, Long> = emptyMap(),
        isFeatureComboInvocation: Boolean = false,
        featureCombinationQuery: FeatureCombinationQuery = NO_OP_FEATURE_COMBINATION_QUERY,
        deviceFPSRanges: Array<Range<Int>> = defaultFpsRanges,
        expectedStreamUseCaseMap: Map<UseCase, StreamUseCase?>? = null,
        sessionConfigQueryVersion: Int = Build.VERSION_CODES.VANILLA_ICE_CREAM,
        availableAeModes: IntArray? = null,
        maximumResolutionSupportedSizes: Array<Size>? = null,
        maximumResolutionMinFrameDurationMap: Map<Size, Long> = emptyMap(),
    ): SurfaceStreamSpecQueryResult {
        setupCamera(
            hardwareLevel = hardwareLevel,
            capabilities = capabilities,
            dynamicRangeProfiles = dynamicRangeProfiles,
            default10BitProfile = default10BitProfile,
            supportedFormats = supportedOutputFormats,
            supportedHighSpeedSizeAndFpsMap = supportedHighSpeedSizeAndFpsMap,
            maximumResolutionSupportedSizes = maximumResolutionSupportedSizes,
            maximumResolutionMinFrameDurationMap = maximumResolutionMinFrameDurationMap,
            maxFpsBySizeMap = maxFpsBySizeMap,
            minFrameDurationMap = minFrameDurationMap,
            deviceFPSRanges = deviceFPSRanges,
            sessionConfigQueryVersion = sessionConfigQueryVersion,
            availableAeModes = availableAeModes,
        )
        val supportedSurfaceCombination =
            SupportedSurfaceCombination(
                context,
                fakeCameraMetadata,
                mockEncoderProfilesAdapter,
                featureCombinationQuery,
            )

        val useCaseConfigMap = getUseCaseToConfigMap(useCasesExpectedResultMap.keys.toList())
        val useCaseConfigToOutputSizesMap =
            useCaseConfigMap.entries.associate { (useCase, config) ->
                config to (useCasesOutputSizesMap?.get(useCase) ?: supportedSizes.toList())
            }
        val result =
            supportedSurfaceCombination.getSuggestedStreamSpecifications(
                cameraMode,
                attachedSurfaceInfoList,
                useCaseConfigToOutputSizesMap,
                videoStabilization,
                hasVideoCapture,
                isFeatureComboInvocation,
                findSupportedFrameRateRanges,
            )
        val suggestedStreamSpecsForNewUseCases = result.useCaseStreamSpecs
        val suggestedStreamSpecsForOldSurfaces = result.attachedSurfaceStreamSpecs

        useCasesExpectedResultMap.keys.forEach {
            val resultSize = suggestedStreamSpecsForNewUseCases[useCaseConfigMap[it]]!!.resolution
            val expectedSize = useCasesExpectedResultMap[it]!!
            if (!compareWithAtMost) {
                assertThat(resultSize).isEqualTo(expectedSize)
            } else {
                assertThat(sizeIsAtMost(resultSize, expectedSize)).isTrue()
            }

            compareExpectedFps?.let { _ ->
                assertThat(
                        suggestedStreamSpecsForNewUseCases[useCaseConfigMap[it]]!!
                            .expectedFrameRateRange
                    )
                    .isEqualTo(compareExpectedFps)
            }
            val zslDisabled = suggestedStreamSpecsForNewUseCases[useCaseConfigMap[it]]!!.zslDisabled
            assertThat(zslDisabled)
                .isEqualTo(hasVideoCapture || cameraMode == CameraMode.ULTRA_HIGH_RESOLUTION_CAMERA)

            val sessionType = suggestedStreamSpecsForNewUseCases[useCaseConfigMap[it]]!!.sessionType
            assertThat(sessionType).isEqualTo(expectedSessionType)
        }

        useCasesExpectedDynamicRangeMap.keys.forEach {
            val resultDynamicRange =
                suggestedStreamSpecsForNewUseCases[useCaseConfigMap[it]]!!.dynamicRange
            val expectedDynamicRange = useCasesExpectedDynamicRangeMap[it]

            assertThat(resultDynamicRange).isEqualTo(expectedDynamicRange)
        }

        // Assert that if one stream specification has stream use case options, all other
        // stream specifications also have it.
        val allStreamSpecs =
            suggestedStreamSpecsForNewUseCases.values + suggestedStreamSpecsForOldSurfaces.values
        val hasAnyStreamUseCase = allStreamSpecs.any { it.hasStreamUseCase() }
        assertThat(allStreamSpecs.all { it.hasStreamUseCase() == hasAnyStreamUseCase }).isTrue()

        expectedStreamUseCaseMap?.let { map ->
            for ((useCase, streamUseCase) in map) {
                assertThat(
                        suggestedStreamSpecsForNewUseCases[useCase.currentConfig]!!
                            .getStreamUseCase()
                    )
                    .isEqualTo(streamUseCase?.value)
            }
        }
        return result
    }

    private fun getUseCaseToConfigMap(useCases: List<UseCase>): Map<UseCase, UseCaseConfig<*>> {
        val useCaseConfigMap =
            mutableMapOf<UseCase, UseCaseConfig<*>>().apply {
                useCases.forEach { put(it, it.currentConfig) }
            }
        return useCaseConfigMap
    }

    /** Helper function that returns whether size is <= maxSize */
    private fun sizeIsAtMost(size: Size, maxSize: Size): Boolean {
        return (size.height * size.width) <= (maxSize.height * maxSize.width)
    }

    // //////////////////////////////////////////////////////////////////////////////////////////
    //
    // Resolution selection tests for Ultra HDR
    //
    // //////////////////////////////////////////////////////////////////////////////////////////

    @Config(minSdk = Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    @Test
    fun checkUltraHdrCombinationsSupported() {
        setupCamera(
            supportedFormats = intArrayOf(JPEG_R),
            capabilities = intArrayOf(REQUEST_AVAILABLE_CAPABILITIES_DYNAMIC_RANGE_TEN_BIT),
        )
        val supportedSurfaceCombination =
            SupportedSurfaceCombination(
                context,
                fakeCameraMetadata,
                mockEncoderProfilesAdapter,
                NO_OP_FEATURE_COMBINATION_QUERY,
            )

        GuaranteedConfigurationsUtil.getUltraHdrSupportedCombinationList().forEach {
            assertThat(
                    supportedSurfaceCombination.checkSupported(
                        SupportedSurfaceCombination.FeatureSettings(
                            CameraMode.DEFAULT,
                            requiredMaxBitDepth = BIT_DEPTH_10_BIT,
                            isUltraHdrOn = true,
                        ),
                        it.surfaceConfigList,
                    )
                )
                .isTrue()
        }
    }

    @Config(minSdk = Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    @Test
    fun checkUltraHdrCombinationsSupported_when8bit() {
        // Device might support Ultra HDR but not 10-bit.
        setupCamera(supportedFormats = intArrayOf(JPEG_R))
        val supportedSurfaceCombination =
            SupportedSurfaceCombination(
                context,
                fakeCameraMetadata,
                mockEncoderProfilesAdapter,
                NO_OP_FEATURE_COMBINATION_QUERY,
            )

        GuaranteedConfigurationsUtil.getUltraHdrSupportedCombinationList().forEach {
            assertThat(
                    supportedSurfaceCombination.checkSupported(
                        SupportedSurfaceCombination.FeatureSettings(
                            CameraMode.DEFAULT,
                            requiredMaxBitDepth = DynamicRange.BIT_DEPTH_8_BIT,
                            isUltraHdrOn = true,
                        ),
                        it.surfaceConfigList,
                    )
                )
                .isTrue()
        }
    }

    /** JPEG_R/MAXIMUM when Ultra HDR is ON. */
    @Config(minSdk = Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    @Test
    fun canSelectCorrectSizes_onlyJpegr_whenUltraHdrIsOn() {
        val jpegUseCase = createUseCase(CaptureType.IMAGE_CAPTURE, imageFormat = JPEG_R) // JPEG
        val useCaseExpectedResultMap =
            mutableMapOf<UseCase, Size>().apply { put(jpegUseCase, maximumSize) }
        getSuggestedSpecsAndVerify(
            useCasesExpectedResultMap = useCaseExpectedResultMap,
            dynamicRangeProfiles = HLG10_CONSTRAINED,
            capabilities = intArrayOf(REQUEST_AVAILABLE_CAPABILITIES_DYNAMIC_RANGE_TEN_BIT),
            supportedOutputFormats = intArrayOf(JPEG_R),
        )
    }

    /** PRIV/PREVIEW + JPEG_R/MAXIMUM when Ultra HDR is ON. */
    @Config(minSdk = Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    @Test
    fun canSelectCorrectSizes_privPlusJpegr_whenUltraHdrIsOn() {
        val privUseCase = createUseCase(CaptureType.PREVIEW) // PRIV
        val jpegUseCase = createUseCase(CaptureType.IMAGE_CAPTURE, imageFormat = JPEG_R) // JPEG
        val useCaseExpectedResultMap =
            mutableMapOf<UseCase, Size>().apply {
                put(privUseCase, previewSize)
                put(jpegUseCase, maximumSize)
            }
        getSuggestedSpecsAndVerify(
            useCasesExpectedResultMap = useCaseExpectedResultMap,
            supportedOutputFormats = intArrayOf(JPEG_R),
        )
    }

    /** HLG10 PRIV/PREVIEW + JPEG_R/MAXIMUM when Ultra HDR is ON. */
    @Config(minSdk = Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    @Test
    fun canSelectCorrectSizes_hlg10PrivPlusJpegr_whenUltraHdrIsOn() {
        val privUseCase = createUseCase(CaptureType.PREVIEW, dynamicRange = HLG_10_BIT) // PRIV
        val jpegUseCase = createUseCase(CaptureType.IMAGE_CAPTURE, imageFormat = JPEG_R) // JPEG
        val useCaseExpectedResultMap =
            mutableMapOf<UseCase, Size>().apply {
                put(privUseCase, previewSize)
                put(jpegUseCase, maximumSize)
            }
        getSuggestedSpecsAndVerify(
            useCasesExpectedResultMap = useCaseExpectedResultMap,
            dynamicRangeProfiles = HLG10_CONSTRAINED,
            capabilities = intArrayOf(REQUEST_AVAILABLE_CAPABILITIES_DYNAMIC_RANGE_TEN_BIT),
            supportedOutputFormats = intArrayOf(JPEG_R),
        )
    }

    /**
     * PRIV/PREVIEW + JPEG_R/MAXIMUM when Ultra HDR is supported via Extensions only (JPEG_R absent
     * from normal-mode StreamConfigurationMap).
     */
    @Config(minSdk = Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    @Test
    fun canSelectCorrectSizes_privPlusJpegr_whenJpegrNotInStreamConfigurationMap() {
        val privUseCase = createUseCase(CaptureType.PREVIEW) // PRIV
        val jpegUseCase = createUseCase(CaptureType.IMAGE_CAPTURE, imageFormat = JPEG_R) // JPEG_R
        val useCaseExpectedResultMap =
            mutableMapOf<UseCase, Size>().apply {
                put(privUseCase, previewSize)
                put(jpegUseCase, maximumSize)
            }
        getSuggestedSpecsAndVerify(
            useCasesExpectedResultMap = useCaseExpectedResultMap,
            supportedOutputFormats = intArrayOf(PRIVATE, ImageFormat.YUV_420_888, JPEG),
        )
    }

    /**
     * PRIV/PREVIEW + JPEG_R/MAXIMUM with VideoStabilization.ON on Galaxy S26 (quirk enabled) when
     * JPEG_R is absent from normal-mode StreamConfigurationMap.
     */
    @Config(sdk = [Config.TARGET_SDK])
    @Test
    fun canSelectCorrectSizes_privPlusJpegrVideoStabOnS26_jpegrNotInScm() {
        setS26Device()
        val privUseCase = createUseCase(CaptureType.PREVIEW) // PRIV
        val jpegUseCase = createUseCase(CaptureType.IMAGE_CAPTURE, imageFormat = JPEG_R) // JPEG_R
        val useCaseExpectedResultMap =
            mutableMapOf<UseCase, Size>().apply {
                put(privUseCase, previewSize)
                put(jpegUseCase, maximumSize)
            }
        getSuggestedSpecsAndVerify(
            useCasesExpectedResultMap = useCaseExpectedResultMap,
            videoStabilization = VideoStabilization.ON,
            supportedOutputFormats = intArrayOf(PRIVATE, ImageFormat.YUV_420_888, JPEG),
        )
    }

    /** Unsupported PRIV + PRIV + JPEG when Ultra HDR is ON. */
    @Config(minSdk = Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    @Test
    fun throwsException_unsupportedConfiguration_whenUltraHdrIsOn() {
        val privUseCase1 = createUseCase(CaptureType.PREVIEW) // PRIV
        val privUseCase2 = createUseCase(CaptureType.VIDEO_CAPTURE) // PRIV
        val jpegUseCase = createUseCase(CaptureType.IMAGE_CAPTURE, imageFormat = JPEG_R) // JPEG
        val useCaseExpectedResultMap =
            mutableMapOf<UseCase, Size>().apply {
                put(privUseCase1, previewSize)
                put(privUseCase2, RESOLUTION_VGA)
                put(jpegUseCase, maximumSize)
            }
        assertThrows(IllegalArgumentException::class.java) {
            getSuggestedSpecsAndVerify(
                useCasesExpectedResultMap = useCaseExpectedResultMap,
                dynamicRangeProfiles = HLG10_CONSTRAINED,
                capabilities = intArrayOf(REQUEST_AVAILABLE_CAPABILITIES_DYNAMIC_RANGE_TEN_BIT),
                supportedOutputFormats = intArrayOf(JPEG_R),
            )
        }
    }

    @Config(minSdk = Build.VERSION_CODES.S)
    @Test
    fun getSuggestedStreamSpecs_ultraHighResolutionMode_setsSensorPixelModeMaximumResolution() {
        val ultraHighSize = ultraHighMaximumSize
        val privUseCase = createUseCase(CaptureType.PREVIEW)
        val jpegUseCase =
            createUseCase(CaptureType.IMAGE_CAPTURE, isUltraHighResolutionSensorEnabled = true)

        val result =
            getSuggestedSpecsAndVerify(
                useCasesExpectedResultMap =
                    mapOf(privUseCase to previewSize, jpegUseCase to ultraHighSize),
                useCasesOutputSizesMap =
                    mapOf(
                        privUseCase to listOf(previewSize),
                        jpegUseCase to listOf(ultraHighSize),
                    ),
                cameraMode = CameraMode.ULTRA_HIGH_RESOLUTION_CAMERA,
                capabilities =
                    intArrayOf(
                        CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_ULTRA_HIGH_RESOLUTION_SENSOR
                    ),
                maximumResolutionSupportedSizes = arrayOf(ultraHighSize),
            )

        val streamSpec = result.useCaseStreamSpecs[jpegUseCase.currentConfig]!!
        assertThat(streamSpec.zslDisabled).isTrue()
        val camera2Config = Camera2ImplConfig(streamSpec.implementationOptions!!)
        assertThat(camera2Config.getSensorPixelModesUsed(null))
            .containsExactly(
                android.hardware.camera2.CameraMetadata.SENSOR_PIXEL_MODE_MAXIMUM_RESOLUTION
            )
    }

    @Config(minSdk = Build.VERSION_CODES.S)
    @Test
    fun getSuggestedStreamSpecs_maxResSizeSmallerThanDefaultMaximum_setsMaxResPixelMode() {
        // Max-res cropped size whose area is smaller than default maximumSize (4032x3024).
        val smallerMaxResSize = Size(3200, 1800)
        val privUseCase = createUseCase(CaptureType.PREVIEW)
        val jpegUseCase =
            createUseCase(CaptureType.IMAGE_CAPTURE, isUltraHighResolutionSensorEnabled = true)

        val result =
            getSuggestedSpecsAndVerify(
                useCasesExpectedResultMap =
                    mapOf(privUseCase to previewSize, jpegUseCase to smallerMaxResSize),
                useCasesOutputSizesMap =
                    mapOf(
                        privUseCase to listOf(previewSize),
                        jpegUseCase to listOf(smallerMaxResSize),
                    ),
                cameraMode = CameraMode.ULTRA_HIGH_RESOLUTION_CAMERA,
                capabilities =
                    intArrayOf(
                        CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_ULTRA_HIGH_RESOLUTION_SENSOR
                    ),
                maximumResolutionSupportedSizes = arrayOf(smallerMaxResSize),
            )

        val streamSpec = result.useCaseStreamSpecs[jpegUseCase.currentConfig]!!
        val camera2Config = Camera2ImplConfig(streamSpec.implementationOptions!!)
        assertThat(camera2Config.getSensorPixelModesUsed(null))
            .containsExactly(
                android.hardware.camera2.CameraMetadata.SENSOR_PIXEL_MODE_MAXIMUM_RESOLUTION
            )
    }

    @Config(minSdk = Build.VERSION_CODES.S)
    @Test
    fun getSuggestedStreamSpecs_uhrMode_sizePresentInBothMaps_setsMaxResModeAndDoesNotLimitFps() {
        // maximumSize exists in BOTH defaultMap (60 FPS) and maxResMap (15 FPS).
        // When UHR is enabled on ImageCapture, it must be classified ULTRA_MAXIMUM, stamped with
        // SENSOR_PIXEL_MODE_MAXIMUM_RESOLUTION, and not cap repeating FPS to 15 FPS.
        val sharedSize = maximumSize
        val privUseCase = createUseCase(CaptureType.PREVIEW)
        val jpegUseCase =
            createUseCase(CaptureType.IMAGE_CAPTURE, isUltraHighResolutionSensorEnabled = true)

        val result =
            getSuggestedSpecsAndVerify(
                useCasesExpectedResultMap =
                    mapOf(privUseCase to previewSize, jpegUseCase to sharedSize),
                useCasesOutputSizesMap =
                    mapOf(privUseCase to listOf(previewSize), jpegUseCase to listOf(sharedSize)),
                cameraMode = CameraMode.ULTRA_HIGH_RESOLUTION_CAMERA,
                capabilities =
                    intArrayOf(
                        CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_ULTRA_HIGH_RESOLUTION_SENSOR,
                        CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR,
                    ),
                maximumResolutionSupportedSizes = arrayOf(sharedSize),
                // Default map reports 60 FPS, max-res map reports 15 FPS.
                maxFpsBySizeMap = mapOf(previewSize to 60, sharedSize to 60),
                maximumResolutionMinFrameDurationMap = mapOf(sharedSize to 66_666_667L),
                deviceFPSRanges = arrayOf(Range(15, 15), Range(30, 30)),
                findSupportedFrameRateRanges = true,
            )

        val streamSpec = result.useCaseStreamSpecs[jpegUseCase.currentConfig]!!
        val camera2Config = Camera2ImplConfig(streamSpec.implementationOptions!!)
        assertThat(camera2Config.getSensorPixelModesUsed(null))
            .containsExactly(
                android.hardware.camera2.CameraMetadata.SENSOR_PIXEL_MODE_MAXIMUM_RESOLUTION
            )
        assertThat(result.supportedFrameRateRanges).containsExactly(Range(15, 15), Range(30, 30))
    }

    @Config(minSdk = Build.VERSION_CODES.S)
    @Test
    fun getSuggestedStreamSpecs_ultraHighResolutionWithManualSensorAndTargetFps_doesNotLimitFps() {
        val ultraHighSize = ultraHighMaximumSize
        val targetFps = Range(30, 30)
        val privUseCase = createUseCase(CaptureType.PREVIEW, targetFrameRate = targetFps)
        val jpegUseCase =
            createUseCase(CaptureType.IMAGE_CAPTURE, isUltraHighResolutionSensorEnabled = true)

        getSuggestedSpecsAndVerify(
            useCasesExpectedResultMap =
                mapOf(privUseCase to previewSize, jpegUseCase to ultraHighSize),
            useCasesOutputSizesMap =
                mapOf(privUseCase to listOf(previewSize), jpegUseCase to listOf(ultraHighSize)),
            compareExpectedFps = targetFps,
            cameraMode = CameraMode.ULTRA_HIGH_RESOLUTION_CAMERA,
            capabilities =
                intArrayOf(
                    CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_ULTRA_HIGH_RESOLUTION_SENSOR,
                    CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR,
                ),
            maximumResolutionSupportedSizes = arrayOf(ultraHighSize),
            // Default map has no duration for ultraHighSize and max-res map reports 15 FPS;
            // one-shot UHR capture must neither yield 0 FPS nor clamp repeating 30 FPS.
            maximumResolutionMinFrameDurationMap = mapOf(ultraHighSize to 66_666_667L),
        )
    }

    @Config(minSdk = Build.VERSION_CODES.S)
    @Test
    fun getSuggestedStreamSpecs_ultraHighResolutionWithPreviewStabilization_throws() {
        val privUseCase = createUseCase(CaptureType.PREVIEW)
        val jpegUseCase =
            createUseCase(CaptureType.IMAGE_CAPTURE, isUltraHighResolutionSensorEnabled = true)

        assertThrows(IllegalArgumentException::class.java) {
            getSuggestedSpecsAndVerify(
                useCasesExpectedResultMap =
                    mapOf(privUseCase to previewSize, jpegUseCase to ultraHighMaximumSize),
                useCasesOutputSizesMap =
                    mapOf(
                        privUseCase to listOf(previewSize),
                        jpegUseCase to listOf(ultraHighMaximumSize),
                    ),
                cameraMode = CameraMode.ULTRA_HIGH_RESOLUTION_CAMERA,
                videoStabilization = VideoStabilization.PREVIEW,
                capabilities =
                    intArrayOf(
                        CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_ULTRA_HIGH_RESOLUTION_SENSOR
                    ),
                maximumResolutionSupportedSizes = arrayOf(ultraHighMaximumSize),
            )
        }
    }

    @Config(minSdk = Build.VERSION_CODES.S)
    @Test
    fun getSuggestedStreamSpecs_uhrMode_nonUhrImageCapture_doesNotMatchUhrSlot() {
        // FULL hardware level guarantees (PRIV, PREVIEW) + (PRIV, RECORD) + (JPEG, RECORD) in
        // default mode, NOT (JPEG, MAXIMUM). When a non-UHR ImageCapture is validated in UHR mode,
        // its default MAXIMUM JPEG must NOT match the ULTRA_MAXIMUM slot and must select RECORD.
        val previewUseCase = createUseCase(CaptureType.PREVIEW)
        val videoUseCase = createUseCase(CaptureType.VIDEO_CAPTURE)
        val jpegUseCase =
            createUseCase(CaptureType.IMAGE_CAPTURE, isUltraHighResolutionSensorEnabled = false)

        val result =
            getSuggestedSpecsAndVerify(
                useCasesExpectedResultMap =
                    mapOf(
                        previewUseCase to previewSize,
                        videoUseCase to recordSize,
                        jpegUseCase to recordSize,
                    ),
                useCasesOutputSizesMap =
                    mapOf(
                        previewUseCase to listOf(previewSize),
                        videoUseCase to listOf(recordSize),
                        jpegUseCase to listOf(maximumSize, recordSize),
                    ),
                hardwareLevel = CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL,
                cameraMode = CameraMode.ULTRA_HIGH_RESOLUTION_CAMERA,
                hasVideoCapture = true,
                capabilities =
                    intArrayOf(
                        CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_ULTRA_HIGH_RESOLUTION_SENSOR
                    ),
                maximumResolutionSupportedSizes = arrayOf(ultraHighMaximumSize),
            )

        val streamSpec = result.useCaseStreamSpecs[jpegUseCase.currentConfig]!!
        val camera2Config = Camera2ImplConfig(streamSpec.implementationOptions!!)
        assertThat(camera2Config.getSensorPixelModesUsed(null)).isNull()
    }

    @Config(minSdk = Build.VERSION_CODES.S)
    @Test
    fun getSuggestedStreamSpecs_uhrMode_previewVideoAndSmallerMaxResJpeg_passesQuickCheck() {
        // On LIMITED, (PRIV, PREVIEW) + (PRIV, RECORD) + (JPEG, MAXIMUM) is NOT guaranteed in the
        // default table, while (PRIV, PREVIEW) + (PRIV, RECORD) + (JPEG, ULTRA_MAXIMUM) IS
        // guaranteed in the UHR table. Even when the JPEG size also exists in the default map
        // (area <= defaultMaximumSize), isUltraHighResolutionSensorEnabled = true classifies it as
        // ULTRA_MAXIMUM so the quick-check and full check both pass.
        val sharedMaxResSize = maximumSize
        val previewUseCase = createUseCase(CaptureType.PREVIEW)
        val videoUseCase = createUseCase(CaptureType.VIDEO_CAPTURE)
        val jpegUseCase =
            createUseCase(CaptureType.IMAGE_CAPTURE, isUltraHighResolutionSensorEnabled = true)

        val result =
            getSuggestedSpecsAndVerify(
                useCasesExpectedResultMap =
                    mapOf(
                        previewUseCase to previewSize,
                        videoUseCase to recordSize,
                        jpegUseCase to sharedMaxResSize,
                    ),
                useCasesOutputSizesMap =
                    mapOf(
                        previewUseCase to listOf(previewSize),
                        videoUseCase to listOf(recordSize),
                        jpegUseCase to listOf(sharedMaxResSize),
                    ),
                hardwareLevel = CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED,
                cameraMode = CameraMode.ULTRA_HIGH_RESOLUTION_CAMERA,
                hasVideoCapture = true,
                capabilities =
                    intArrayOf(
                        CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_ULTRA_HIGH_RESOLUTION_SENSOR
                    ),
                maximumResolutionSupportedSizes = arrayOf(sharedMaxResSize),
            )

        val streamSpec = result.useCaseStreamSpecs[jpegUseCase.currentConfig]!!
        val camera2Config = Camera2ImplConfig(streamSpec.implementationOptions!!)
        assertThat(camera2Config.getSensorPixelModesUsed(null))
            .containsExactly(
                android.hardware.camera2.CameraMetadata.SENSOR_PIXEL_MODE_MAXIMUM_RESOLUTION
            )
    }

    @Config(minSdk = Build.VERSION_CODES.S)
    @Test
    fun getSuggestedStreamSpecs_uhrMode_attachedUhrSharedSize_doesNotLimitFps() {
        // Partial re-bind where an attached UHR ImageCapture uses a size present in BOTH maps:
        // default map reports 60 FPS while max-res map reports 15 FPS. The one-shot UHR surface
        // must not clamp the repeating FPS ceiling to 15 FPS.
        val sharedSize = maximumSize
        val attachedUhrSurface =
            AttachedSurfaceInfo.create(
                SurfaceConfig.create(ConfigType.JPEG, ConfigSize.ULTRA_MAXIMUM),
                JPEG,
                sharedSize,
                DynamicRange.SDR,
                listOf(CaptureType.IMAGE_CAPTURE),
                Camera2ImplConfig.Builder()
                    .addSensorPixelModeUsed(
                        android.hardware.camera2.CameraMetadata.SENSOR_PIXEL_MODE_MAXIMUM_RESOLUTION
                    )
                    .build(),
                SESSION_TYPE_REGULAR,
                FRAME_RATE_RANGE_UNSPECIFIED,
                /* isStrictFrameRateRequired= */ false,
                FRAME_RATE_UNLIMITED,
            )
        val privUseCase = createUseCase(CaptureType.PREVIEW)

        val result =
            getSuggestedSpecsAndVerify(
                useCasesExpectedResultMap = mapOf(privUseCase to previewSize),
                useCasesOutputSizesMap = mapOf(privUseCase to listOf(previewSize)),
                attachedSurfaceInfoList = listOf(attachedUhrSurface),
                cameraMode = CameraMode.ULTRA_HIGH_RESOLUTION_CAMERA,
                capabilities =
                    intArrayOf(
                        CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_ULTRA_HIGH_RESOLUTION_SENSOR,
                        CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR,
                    ),
                maximumResolutionSupportedSizes = arrayOf(sharedSize),
                maxFpsBySizeMap = mapOf(previewSize to 60, sharedSize to 60),
                maximumResolutionMinFrameDurationMap = mapOf(sharedSize to 66_666_667L),
                deviceFPSRanges = arrayOf(Range(15, 15), Range(30, 30)),
                findSupportedFrameRateRanges = true,
            )

        assertThat(result.supportedFrameRateRanges).containsExactly(Range(15, 15), Range(30, 30))
    }

    // //////////////////////////////////////////////////////////////////////////////////////////
    //
    // StreamSpec selection tests for preview stabilization
    //
    // //////////////////////////////////////////////////////////////////////////////////////////

    @Config(minSdk = Build.VERSION_CODES.TIRAMISU)
    @Test
    fun getSuggestedStreamSpecs_previewStabilizationOn_selectsS1440pPrivWithMaximumJpeg() {
        // Arrange: (PRIV, s1440p) + (JPEG, MAXIMUM) is guaranteed by the preview stabilization
        // table. 1920x1440 is larger than the PREVIEW size, but it should still be selectable.
        val privUseCase = createUseCase(CaptureType.PREVIEW)
        val jpegUseCase = createUseCase(CaptureType.IMAGE_CAPTURE)

        // Act & Assert
        getSuggestedSpecsAndVerify(
            useCasesExpectedResultMap =
                mapOf(privUseCase to RESOLUTION_1440P, jpegUseCase to maximumSize),
            useCasesOutputSizesMap =
                mapOf(
                    // 3840x2160 is larger than s1440p and is not guaranteed.
                    privUseCase to
                        listOf(recordSize, RESOLUTION_1440P, Size(1280, 960), previewSize)
                ),
            videoStabilization = VideoStabilization.PREVIEW,
        )
    }

    @Config(minSdk = Build.VERSION_CODES.TIRAMISU)
    @Test
    fun getSuggestedStreamSpecs_previewStabilizationOn_recordSmallerThanS1440p_selectsS1440pPriv() {
        // Arrange: RECORD is 1080p, so 1920x1440 is larger than RECORD. The preview stabilization
        // table still guarantees (PRIV, s1440p) + (JPEG, MAXIMUM).
        setRecordSize(RESOLUTION_1080P)
        val privUseCase = createUseCase(CaptureType.PREVIEW)
        val jpegUseCase = createUseCase(CaptureType.IMAGE_CAPTURE)

        // Act & Assert
        getSuggestedSpecsAndVerify(
            useCasesExpectedResultMap =
                mapOf(privUseCase to RESOLUTION_1440P, jpegUseCase to maximumSize),
            useCasesOutputSizesMap =
                mapOf(privUseCase to listOf(recordSize, RESOLUTION_1440P, previewSize)),
            videoStabilization = VideoStabilization.PREVIEW,
        )
    }

    @Config(minSdk = Build.VERSION_CODES.TIRAMISU)
    @Test
    fun getSuggestedStreamSpecs_previewStabilizationOff_doesNotSelectS1440pPrivWithMaximumJpeg() {
        // Arrange: (PRIV, RECORD) + (JPEG, MAXIMUM) is not guaranteed for a LEGACY device.
        val privUseCase = createUseCase(CaptureType.PREVIEW)
        val jpegUseCase = createUseCase(CaptureType.IMAGE_CAPTURE)

        // Act & Assert
        getSuggestedSpecsAndVerify(
            useCasesExpectedResultMap =
                mapOf(privUseCase to previewSize, jpegUseCase to maximumSize),
            useCasesOutputSizesMap =
                mapOf(
                    privUseCase to
                        listOf(recordSize, RESOLUTION_1440P, Size(1280, 960), previewSize)
                ),
        )
    }

    @Config(minSdk = Build.VERSION_CODES.TIRAMISU)
    @Test
    fun getSuggestedStreamSpecs_previewStabilizationOnWith10Bit_selectsRecordSizeVideo() {
        // Arrange: The 10-bit table is used instead of the preview stabilization table, so the
        // sizes should still be transformed for (PRIV, PREVIEW) + (PRIV, RECORD).
        val videoUseCase =
            createUseCase(CaptureType.VIDEO_CAPTURE, dynamicRange = DynamicRange.HDR10_10_BIT)
        val previewUseCase =
            createUseCase(CaptureType.PREVIEW, dynamicRange = DynamicRange.HDR10_PLUS_10_BIT)

        // Act & Assert
        getSuggestedSpecsAndVerify(
            mapOf(videoUseCase to recordSize, previewUseCase to previewSize),
            dynamicRangeProfiles = HDR10_HDR10_PLUS_UNCONSTRAINED,
            capabilities = intArrayOf(REQUEST_AVAILABLE_CAPABILITIES_DYNAMIC_RANGE_TEN_BIT),
            videoStabilization = VideoStabilization.PREVIEW,
        )
    }

    private fun setRecordSize(size: Size) {
        whenever(mockVideoProfileProxy.width).thenReturn(size.width)
        whenever(mockVideoProfileProxy.height).thenReturn(size.height)
        whenever(mockVideoProfileProxy.resolution).thenReturn(size)
    }

    // //////////////////////////////////////////////////////////////////////////////////////////
    //
    // StreamSpec selection tests for DynamicRange
    //
    // //////////////////////////////////////////////////////////////////////////////////////////

    @Config(minSdk = Build.VERSION_CODES.TIRAMISU)
    @Test
    fun check10BitDynamicRangeCombinationsSupported() {
        setupCamera(capabilities = intArrayOf(REQUEST_AVAILABLE_CAPABILITIES_DYNAMIC_RANGE_TEN_BIT))
        val supportedSurfaceCombination =
            SupportedSurfaceCombination(
                context,
                fakeCameraMetadata,
                mockEncoderProfilesAdapter,
                NO_OP_FEATURE_COMBINATION_QUERY,
            )

        GuaranteedConfigurationsUtil.get10BitSupportedCombinationList().forEach {
            assertThat(
                    supportedSurfaceCombination.checkSupported(
                        SupportedSurfaceCombination.FeatureSettings(
                            CameraMode.DEFAULT,
                            BIT_DEPTH_10_BIT,
                        ),
                        it.surfaceConfigList,
                    )
                )
                .isTrue()
        }
    }

    @Config(minSdk = Build.VERSION_CODES.TIRAMISU)
    @Test
    fun getSupportedStreamSpecThrows_whenUsingUnsupportedDynamicRange() {
        val useCase =
            createUseCase(CaptureType.PREVIEW, dynamicRange = DynamicRange.HDR_UNSPECIFIED_10_BIT)
        val useCaseExpectedResultMap =
            mapOf(
                useCase to Size(0, 0) // Should throw before verifying size
            )

        Assert.assertThrows(IllegalArgumentException::class.java) {
            getSuggestedSpecsAndVerify(
                useCaseExpectedResultMap,
                capabilities = intArrayOf(REQUEST_AVAILABLE_CAPABILITIES_DYNAMIC_RANGE_TEN_BIT),
            )
        }
    }

    @Config(minSdk = Build.VERSION_CODES.TIRAMISU)
    @Test
    fun getSupportedStreamSpecThrows_whenUsingConcurrentCameraAndSupported10BitRange() {
        Shadows.shadowOf(context.packageManager)
            .setSystemFeature(PackageManager.FEATURE_CAMERA_CONCURRENT, true)
        val useCase =
            createUseCase(CaptureType.PREVIEW, dynamicRange = DynamicRange.HDR_UNSPECIFIED_10_BIT)
        val useCaseExpectedSizeMap =
            mapOf(
                useCase to Size(0, 0) // Should throw before verifying size
            )

        Assert.assertThrows(IllegalArgumentException::class.java) {
            getSuggestedSpecsAndVerify(
                useCaseExpectedSizeMap,
                cameraMode = CameraMode.CONCURRENT_CAMERA,
                dynamicRangeProfiles = HLG10_CONSTRAINED,
                capabilities = intArrayOf(REQUEST_AVAILABLE_CAPABILITIES_DYNAMIC_RANGE_TEN_BIT),
            )
        }
    }

    @Config(minSdk = Build.VERSION_CODES.TIRAMISU)
    @Test
    fun getSupportedStreamSpecThrows_whenUsingUltraHighResolutionAndSupported10BitRange() {
        Shadows.shadowOf(context.packageManager)
            .setSystemFeature(PackageManager.FEATURE_CAMERA_CONCURRENT, true)
        val useCase =
            createUseCase(CaptureType.PREVIEW, dynamicRange = DynamicRange.HDR_UNSPECIFIED_10_BIT)
        val useCaseExpectedSizeMap =
            mapOf(
                useCase to Size(0, 0) // Should throw before verifying size
            )

        Assert.assertThrows(IllegalArgumentException::class.java) {
            getSuggestedSpecsAndVerify(
                useCaseExpectedSizeMap,
                cameraMode = ULTRA_HIGH_RESOLUTION_CAMERA,
                dynamicRangeProfiles = HLG10_CONSTRAINED,
                capabilities = intArrayOf(REQUEST_AVAILABLE_CAPABILITIES_DYNAMIC_RANGE_TEN_BIT),
            )
        }
    }

    @Config(minSdk = Build.VERSION_CODES.TIRAMISU)
    @Test
    fun dynamicRangeResolver_returnsHlg_dueToMandatory10Bit() {
        val useCase =
            createUseCase(CaptureType.PREVIEW, dynamicRange = DynamicRange.HDR_UNSPECIFIED_10_BIT)
        val useCaseExpectedSizeMap = mapOf(useCase to maximumSize)
        val useCaseExpectedDynamicRangeMap = mapOf(useCase to HLG_10_BIT)

        getSuggestedSpecsAndVerify(
            useCaseExpectedSizeMap,
            dynamicRangeProfiles = HLG10_CONSTRAINED,
            capabilities = intArrayOf(REQUEST_AVAILABLE_CAPABILITIES_DYNAMIC_RANGE_TEN_BIT),
            useCasesExpectedDynamicRangeMap = useCaseExpectedDynamicRangeMap,
        )
    }

    @Config(minSdk = Build.VERSION_CODES.TIRAMISU)
    @Test
    fun dynamicRangeResolver_returnsHdr10_dueToRecommended10BitDynamicRange() {
        val useCase =
            createUseCase(CaptureType.PREVIEW, dynamicRange = DynamicRange.HDR_UNSPECIFIED_10_BIT)
        val useCaseExpectedSizeMap = mapOf(useCase to maximumSize)
        val useCaseExpectedDynamicRangeMap = mapOf(useCase to DynamicRange.HDR10_10_BIT)

        getSuggestedSpecsAndVerify(
            useCaseExpectedSizeMap,
            dynamicRangeProfiles = HDR10_UNCONSTRAINED,
            capabilities = intArrayOf(REQUEST_AVAILABLE_CAPABILITIES_DYNAMIC_RANGE_TEN_BIT),
            useCasesExpectedDynamicRangeMap = useCaseExpectedDynamicRangeMap,
            default10BitProfile = DynamicRangeProfiles.HDR10,
        )
    }

    @Config(minSdk = Build.VERSION_CODES.TIRAMISU)
    @Test
    fun dynamicRangeResolver_resolvesWithinUseCaseSupportedDynamicRanges() {
        // Arrange: the use case only supports SDR and HLG10, while HDR10 is recommended.
        val useCase =
            createUseCase(
                CaptureType.PREVIEW,
                dynamicRange = DynamicRange.HDR_UNSPECIFIED_10_BIT,
                supportedDynamicRanges = setOf(SDR, DynamicRange.HLG_10_BIT),
            )
        val useCaseExpectedSizeMap = mapOf(useCase to maximumSize)
        val useCaseExpectedDynamicRangeMap = mapOf(useCase to DynamicRange.HLG_10_BIT)

        // Act & Assert.
        getSuggestedSpecsAndVerify(
            useCaseExpectedSizeMap,
            dynamicRangeProfiles = HDR10_UNCONSTRAINED,
            capabilities = intArrayOf(REQUEST_AVAILABLE_CAPABILITIES_DYNAMIC_RANGE_TEN_BIT),
            useCasesExpectedDynamicRangeMap = useCaseExpectedDynamicRangeMap,
            default10BitProfile = DynamicRangeProfiles.HDR10,
        )
    }

    @Config(minSdk = Build.VERSION_CODES.TIRAMISU)
    @Test
    fun dynamicRangeResolver_doesNotMatchOtherUseCase_outsideUseCaseSupportedDynamicRanges() {
        // Arrange: preview requests HDR10, while the video use case only supports SDR and HLG10.
        val previewUseCase =
            createUseCase(CaptureType.PREVIEW, dynamicRange = DynamicRange.HDR10_10_BIT)
        val videoUseCase =
            createUseCase(
                CaptureType.VIDEO_CAPTURE,
                dynamicRange = DynamicRange.HDR_UNSPECIFIED_10_BIT,
                supportedDynamicRanges = setOf(SDR, DynamicRange.HLG_10_BIT),
            )
        // Sizes are not the target of this test.
        val useCaseExpectedSizeMap = mapOf(previewUseCase to recordSize, videoUseCase to recordSize)
        val useCaseExpectedDynamicRangeMap =
            mapOf(
                previewUseCase to DynamicRange.HDR10_10_BIT,
                videoUseCase to DynamicRange.HLG_10_BIT,
            )

        // Act & Assert.
        getSuggestedSpecsAndVerify(
            useCaseExpectedSizeMap,
            dynamicRangeProfiles = HDR10_UNCONSTRAINED,
            capabilities = intArrayOf(REQUEST_AVAILABLE_CAPABILITIES_DYNAMIC_RANGE_TEN_BIT),
            useCasesExpectedDynamicRangeMap = useCaseExpectedDynamicRangeMap,
            compareWithAtMost = true,
        )
    }

    @Config(minSdk = Build.VERSION_CODES.TIRAMISU)
    @Test
    fun dynamicRangeResolver_doesNotMatchAttachedSurface_outsideUseCaseSupportedDynamicRanges() {
        // Arrange: an HDR10 preview surface is attached, while the video use case only supports
        // SDR and HLG10.
        val videoUseCase =
            createUseCase(
                CaptureType.VIDEO_CAPTURE,
                dynamicRange = DynamicRange.HDR_UNSPECIFIED_10_BIT,
                supportedDynamicRanges = setOf(SDR, DynamicRange.HLG_10_BIT),
            )
        val attachedPreview =
            AttachedSurfaceInfo.create(
                SurfaceConfig.create(ConfigType.PRIV, ConfigSize.PREVIEW),
                PRIVATE,
                previewSize,
                DynamicRange.HDR10_10_BIT,
                listOf(CaptureType.PREVIEW),
                videoUseCase.currentConfig,
                SESSION_TYPE_REGULAR,
                FRAME_RATE_RANGE_UNSPECIFIED,
                /*isStrictFrameRateRequired=*/ false,
                FRAME_RATE_UNLIMITED,
            )
        // Sizes are not the target of this test.
        val useCaseExpectedSizeMap = mapOf(videoUseCase to recordSize)
        val useCaseExpectedDynamicRangeMap = mapOf(videoUseCase to DynamicRange.HLG_10_BIT)

        // Act & Assert.
        getSuggestedSpecsAndVerify(
            useCaseExpectedSizeMap,
            attachedSurfaceInfoList = listOf(attachedPreview),
            dynamicRangeProfiles = HDR10_UNCONSTRAINED,
            capabilities = intArrayOf(REQUEST_AVAILABLE_CAPABILITIES_DYNAMIC_RANGE_TEN_BIT),
            useCasesExpectedDynamicRangeMap = useCaseExpectedDynamicRangeMap,
            compareWithAtMost = true,
        )
    }

    @Config(minSdk = Build.VERSION_CODES.TIRAMISU)
    @Test
    fun dynamicRangeResolver_useCaseSupportedDynamicRangesNotSupportedByCamera_throws() {
        // Arrange: the use case only supports Dolby Vision, which the camera doesn't support.
        val useCase =
            createUseCase(
                CaptureType.PREVIEW,
                dynamicRange = DynamicRange.HDR_UNSPECIFIED_10_BIT,
                supportedDynamicRanges = setOf(DynamicRange.DOLBY_VISION_10_BIT),
            )
        val useCaseExpectedSizeMap =
            mapOf(
                useCase to Size(0, 0) // Should throw before verifying size
            )

        // Act & Assert.
        Assert.assertThrows(IllegalArgumentException::class.java) {
            getSuggestedSpecsAndVerify(
                useCaseExpectedSizeMap,
                dynamicRangeProfiles = HDR10_UNCONSTRAINED,
                capabilities = intArrayOf(REQUEST_AVAILABLE_CAPABILITIES_DYNAMIC_RANGE_TEN_BIT),
            )
        }
    }

    // b/570642640: Profiles and the recommended 10-bit profile are listed without the
    // DYNAMIC_RANGE_TEN_BIT capability, so no 10-bit dynamic range can be resolved.
    @Config(minSdk = Build.VERSION_CODES.TIRAMISU)
    @Test
    fun getSupportedStreamSpecThrows_whenHdrProfilesListedWithoutTenBitCapability() {
        val useCase =
            createUseCase(CaptureType.PREVIEW, dynamicRange = DynamicRange.HDR_UNSPECIFIED_10_BIT)
        val useCaseExpectedSizeMap =
            mapOf(
                useCase to Size(0, 0) // Should throw before verifying size
            )

        Assert.assertThrows(IllegalArgumentException::class.java) {
            getSuggestedSpecsAndVerify(
                useCaseExpectedSizeMap,
                dynamicRangeProfiles = HDR10_UNCONSTRAINED,
                default10BitProfile = DynamicRangeProfiles.HDR10,
            )
        }
    }

    // b/570642640
    @Config(minSdk = Build.VERSION_CODES.TIRAMISU)
    @Test
    fun dynamicRangeResolver_resolvesUnspecifiedToSdr_whenTenBitCapabilityAbsent() {
        val useCase = createUseCase(CaptureType.PREVIEW, dynamicRange = DynamicRange.UNSPECIFIED)
        val useCaseExpectedSizeMap = mapOf(useCase to maximumSize)
        val useCaseExpectedDynamicRangeMap = mapOf(useCase to SDR)

        getSuggestedSpecsAndVerify(
            useCaseExpectedSizeMap,
            dynamicRangeProfiles = HLG10_UNCONSTRAINED,
            default10BitProfile = DynamicRangeProfiles.HLG10,
            useCasesExpectedDynamicRangeMap = useCaseExpectedDynamicRangeMap,
        )
    }

    @Config(minSdk = Build.VERSION_CODES.TIRAMISU)
    @Test
    fun dynamicRangeResolver_returnsDolbyVision8_dueToSupportedDynamicRanges() {
        val useCase =
            createUseCase(
                CaptureType.PREVIEW,
                dynamicRange =
                    DynamicRange(
                        DynamicRange.ENCODING_HDR_UNSPECIFIED,
                        DynamicRange.BIT_DEPTH_8_BIT,
                    ),
            )
        val useCaseExpectedSizeMap = mapOf(useCase to maximumSize)
        val useCaseExpectedDynamicRangeMap = mapOf(useCase to DynamicRange.DOLBY_VISION_8_BIT)

        getSuggestedSpecsAndVerify(
            useCaseExpectedSizeMap,
            dynamicRangeProfiles = DOLBY_VISION_8B_UNCONSTRAINED,
            capabilities = intArrayOf(REQUEST_AVAILABLE_CAPABILITIES_DYNAMIC_RANGE_TEN_BIT),
            useCasesExpectedDynamicRangeMap = useCaseExpectedDynamicRangeMap,
        )
    }

    @Config(minSdk = Build.VERSION_CODES.TIRAMISU)
    @Test
    fun dynamicRangeResolver_returnsDolbyVision8_fromUnspecifiedBitDepth() {
        val useCase =
            createUseCase(
                CaptureType.PREVIEW,
                dynamicRange =
                    DynamicRange(
                        DynamicRange.ENCODING_DOLBY_VISION,
                        DynamicRange.BIT_DEPTH_UNSPECIFIED,
                    ),
            )
        val useCaseExpectedSizeMap = mapOf(useCase to maximumSize)
        val useCaseExpectedDynamicRangeMap = mapOf(useCase to DynamicRange.DOLBY_VISION_8_BIT)

        getSuggestedSpecsAndVerify(
            useCaseExpectedSizeMap,
            dynamicRangeProfiles = DOLBY_VISION_8B_UNCONSTRAINED,
            capabilities = intArrayOf(REQUEST_AVAILABLE_CAPABILITIES_DYNAMIC_RANGE_TEN_BIT),
            useCasesExpectedDynamicRangeMap = useCaseExpectedDynamicRangeMap,
        )
    }

    @Config(minSdk = Build.VERSION_CODES.TIRAMISU)
    @Test
    fun dynamicRangeResolver_returnsDolbyVision10_fromUnspecifiedBitDepth() {
        val useCase =
            createUseCase(
                CaptureType.PREVIEW,
                dynamicRange =
                    DynamicRange(
                        DynamicRange.ENCODING_DOLBY_VISION,
                        DynamicRange.BIT_DEPTH_UNSPECIFIED,
                    ),
            )
        val useCaseExpectedSizeMap = mapOf(useCase to maximumSize)
        val useCaseExpectedDynamicRangeMap = mapOf(useCase to DynamicRange.DOLBY_VISION_10_BIT)

        getSuggestedSpecsAndVerify(
            useCaseExpectedSizeMap,
            dynamicRangeProfiles = DOLBY_VISION_10B_UNCONSTRAINED,
            capabilities = intArrayOf(REQUEST_AVAILABLE_CAPABILITIES_DYNAMIC_RANGE_TEN_BIT),
            useCasesExpectedDynamicRangeMap = useCaseExpectedDynamicRangeMap,
        )
    }

    @Config(minSdk = Build.VERSION_CODES.TIRAMISU)
    @Test
    fun dynamicRangeResolver_returnsDolbyVision8_fromUnspecifiedHdrWithUnspecifiedBitDepth() {
        val useCase =
            createUseCase(
                CaptureType.PREVIEW,
                dynamicRange =
                    DynamicRange(
                        DynamicRange.ENCODING_HDR_UNSPECIFIED,
                        DynamicRange.BIT_DEPTH_UNSPECIFIED,
                    ),
            )
        val useCaseExpectedSizeMap = mapOf(useCase to maximumSize)
        val useCaseExpectedDynamicRangeMap = mapOf(useCase to DynamicRange.DOLBY_VISION_8_BIT)

        getSuggestedSpecsAndVerify(
            useCaseExpectedSizeMap,
            dynamicRangeProfiles = DOLBY_VISION_8B_UNCONSTRAINED,
            capabilities = intArrayOf(REQUEST_AVAILABLE_CAPABILITIES_DYNAMIC_RANGE_TEN_BIT),
            useCasesExpectedDynamicRangeMap = useCaseExpectedDynamicRangeMap,
        )
    }

    @Config(minSdk = Build.VERSION_CODES.TIRAMISU)
    @Test
    fun dynamicRangeResolver_returnsDolbyVision10_fromUnspecifiedHdrWithUnspecifiedBitDepth() {
        val useCase =
            createUseCase(
                CaptureType.PREVIEW,
                dynamicRange =
                    DynamicRange(
                        DynamicRange.ENCODING_HDR_UNSPECIFIED,
                        DynamicRange.BIT_DEPTH_UNSPECIFIED,
                    ),
            )
        val useCaseExpectedSizeMap = mapOf(useCase to maximumSize)
        val useCaseExpectedDynamicRangeMap = mapOf(useCase to DynamicRange.DOLBY_VISION_10_BIT)

        getSuggestedSpecsAndVerify(
            useCaseExpectedSizeMap,
            dynamicRangeProfiles = DOLBY_VISION_CONSTRAINED,
            capabilities = intArrayOf(REQUEST_AVAILABLE_CAPABILITIES_DYNAMIC_RANGE_TEN_BIT),
            useCasesExpectedDynamicRangeMap = useCaseExpectedDynamicRangeMap,
            default10BitProfile = DynamicRangeProfiles.DOLBY_VISION_10B_HDR_OEM,
        )
    }

    @Config(minSdk = Build.VERSION_CODES.TIRAMISU)
    @Test
    fun dynamicRangeResolver_returnsDolbyVision8_withUndefinedBitDepth_andFullyDefinedHlg10() {
        val videoUseCase = createUseCase(CaptureType.VIDEO_CAPTURE, dynamicRange = HLG_10_BIT)
        val previewUseCase =
            createUseCase(
                CaptureType.PREVIEW,
                dynamicRange =
                    DynamicRange(
                        DynamicRange.ENCODING_DOLBY_VISION,
                        DynamicRange.BIT_DEPTH_UNSPECIFIED,
                    ),
            )
        val useCaseExpectedSizeMap =
            mutableMapOf(videoUseCase to recordSize, previewUseCase to previewSize)
        val useCaseExpectedDynamicRangeMap =
            mapOf(videoUseCase to HLG_10_BIT, previewUseCase to DynamicRange.DOLBY_VISION_8_BIT)

        getSuggestedSpecsAndVerify(
            useCaseExpectedSizeMap,
            dynamicRangeProfiles = DOLBY_VISION_8B_UNCONSTRAINED_HLG10_UNCONSTRAINED,
            capabilities = intArrayOf(REQUEST_AVAILABLE_CAPABILITIES_DYNAMIC_RANGE_TEN_BIT),
            useCasesExpectedDynamicRangeMap = useCaseExpectedDynamicRangeMap,
        )
    }

    @Config(minSdk = Build.VERSION_CODES.TIRAMISU)
    @Test
    fun dynamicRangeResolver_returnsDolbyVision10_dueToDynamicRangeConstraints() {
        // VideoCapture partially defined dynamic range
        val videoUseCase =
            createUseCase(
                CaptureType.VIDEO_CAPTURE,
                dynamicRange = DynamicRange.HDR_UNSPECIFIED_10_BIT,
            )
        // Preview fully defined dynamic range
        val previewUseCase =
            createUseCase(CaptureType.PREVIEW, dynamicRange = DynamicRange.DOLBY_VISION_8_BIT)
        val useCaseExpectedSizeMap =
            mutableMapOf(videoUseCase to recordSize, previewUseCase to previewSize)
        val useCaseExpectedDynamicRangeMap =
            mapOf(
                videoUseCase to DynamicRange.DOLBY_VISION_10_BIT,
                previewUseCase to DynamicRange.DOLBY_VISION_8_BIT,
            )

        getSuggestedSpecsAndVerify(
            useCaseExpectedSizeMap,
            dynamicRangeProfiles = DOLBY_VISION_CONSTRAINED,
            capabilities = intArrayOf(REQUEST_AVAILABLE_CAPABILITIES_DYNAMIC_RANGE_TEN_BIT),
            useCasesExpectedDynamicRangeMap = useCaseExpectedDynamicRangeMap,
        )
    }

    @Config(minSdk = Build.VERSION_CODES.TIRAMISU)
    @Test
    fun dynamicRangeResolver_resolvesUnspecifiedDynamicRange_afterPartiallySpecifiedDynamicRange() {
        // VideoCapture partially defined dynamic range
        val videoUseCase =
            createUseCase(
                CaptureType.VIDEO_CAPTURE,
                dynamicRange = DynamicRange.HDR_UNSPECIFIED_10_BIT,
            )
        // Preview unspecified dynamic range
        val previewUseCase = createUseCase(CaptureType.PREVIEW)

        val useCaseExpectedSizeMap =
            mutableMapOf(videoUseCase to recordSize, previewUseCase to previewSize)
        val useCaseExpectedDynamicRangeMap =
            mapOf(previewUseCase to HLG_10_BIT, videoUseCase to HLG_10_BIT)

        getSuggestedSpecsAndVerify(
            useCaseExpectedSizeMap,
            dynamicRangeProfiles = HLG10_UNCONSTRAINED,
            capabilities = intArrayOf(REQUEST_AVAILABLE_CAPABILITIES_DYNAMIC_RANGE_TEN_BIT),
            useCasesExpectedDynamicRangeMap = useCaseExpectedDynamicRangeMap,
        )
    }

    @Config(minSdk = Build.VERSION_CODES.TIRAMISU)
    @Test
    fun dynamicRangeResolver_resolvesUnspecifiedDynamicRangeToSdr() {
        // Preview unspecified dynamic range
        val useCase = createUseCase(CaptureType.PREVIEW)

        val useCaseExpectedSizeMap = mutableMapOf(useCase to maximumSize)
        val useCaseExpectedDynamicRangeMap = mapOf(useCase to SDR)

        getSuggestedSpecsAndVerify(
            useCaseExpectedSizeMap,
            dynamicRangeProfiles = HLG10_CONSTRAINED,
            capabilities = intArrayOf(REQUEST_AVAILABLE_CAPABILITIES_DYNAMIC_RANGE_TEN_BIT),
            useCasesExpectedDynamicRangeMap = useCaseExpectedDynamicRangeMap,
        )
    }

    @Test
    fun dynamicRangeResolver_resolvesToSdr_when10BitNotSupported() {
        // Preview unspecified dynamic range
        val useCase = createUseCase(CaptureType.PREVIEW)

        val useCaseExpectedSizeMap = mutableMapOf(useCase to maximumSize)
        val useCaseExpectedDynamicRangeMap = mapOf(useCase to SDR)

        getSuggestedSpecsAndVerify(
            useCaseExpectedSizeMap,
            useCasesExpectedDynamicRangeMap = useCaseExpectedDynamicRangeMap,
        )
    }

    @Test
    fun dynamicRangeResolver_resolvesToSdr8Bit_whenSdrWithUnspecifiedBitDepthProvided() {
        // Preview unspecified dynamic range
        val useCase =
            createUseCase(
                CaptureType.PREVIEW,
                dynamicRange =
                    DynamicRange(DynamicRange.ENCODING_SDR, DynamicRange.BIT_DEPTH_UNSPECIFIED),
            )

        val useCaseExpectedSizeMap = mutableMapOf(useCase to maximumSize)
        val useCaseExpectedDynamicRangeMap = mapOf(useCase to SDR)

        getSuggestedSpecsAndVerify(
            useCaseExpectedSizeMap,
            useCasesExpectedDynamicRangeMap = useCaseExpectedDynamicRangeMap,
        )
    }

    @Config(minSdk = Build.VERSION_CODES.TIRAMISU)
    @Test
    fun dynamicRangeResolver_resolvesUnspecified8Bit_usingConstraintsFrom10BitDynamicRange() {
        // VideoCapture has 10-bit HDR range with constraint for 8-bit non-SDR range
        val videoUseCase =
            createUseCase(
                CaptureType.VIDEO_CAPTURE,
                dynamicRange = DynamicRange.DOLBY_VISION_10_BIT,
            )
        // Preview unspecified encoding but 8-bit bit depth
        val previewUseCase =
            createUseCase(
                CaptureType.PREVIEW,
                dynamicRange =
                    DynamicRange(DynamicRange.ENCODING_UNSPECIFIED, DynamicRange.BIT_DEPTH_8_BIT),
            )

        val useCaseExpectedSizeMap =
            mutableMapOf(videoUseCase to recordSize, previewUseCase to previewSize)

        val useCaseExpectedDynamicRangeMap =
            mapOf(
                videoUseCase to DynamicRange.DOLBY_VISION_10_BIT,
                previewUseCase to DynamicRange.DOLBY_VISION_8_BIT,
            )

        getSuggestedSpecsAndVerify(
            useCaseExpectedSizeMap,
            useCasesExpectedDynamicRangeMap = useCaseExpectedDynamicRangeMap,
            capabilities = intArrayOf(REQUEST_AVAILABLE_CAPABILITIES_DYNAMIC_RANGE_TEN_BIT),
            dynamicRangeProfiles = DOLBY_VISION_CONSTRAINED,
        )
    }

    @Config(minSdk = Build.VERSION_CODES.TIRAMISU)
    @Test
    fun dynamicRangeResolver_resolvesToSdr_forUnspecified8Bit_whenNoOtherDynamicRangesPresent() {
        val useCase =
            createUseCase(
                CaptureType.PREVIEW,
                dynamicRange =
                    DynamicRange(DynamicRange.ENCODING_UNSPECIFIED, DynamicRange.BIT_DEPTH_8_BIT),
            )

        val useCaseExpectedSizeMap = mutableMapOf(useCase to maximumSize)

        val useCaseExpectedDynamicRangeMap = mapOf(useCase to SDR)

        getSuggestedSpecsAndVerify(
            useCaseExpectedSizeMap,
            useCasesExpectedDynamicRangeMap = useCaseExpectedDynamicRangeMap,
            dynamicRangeProfiles = DOLBY_VISION_8B_SDR_UNCONSTRAINED,
            capabilities = intArrayOf(REQUEST_AVAILABLE_CAPABILITIES_DYNAMIC_RANGE_TEN_BIT),
        )
    }

    @Config(minSdk = Build.VERSION_CODES.TIRAMISU)
    @Test
    fun dynamicRangeResolver_resolvesUnspecified8BitToDolbyVision8Bit_whenAlreadyPresent() {
        // VideoCapture fully resolved Dolby Vision 8-bit
        val videoUseCase =
            createUseCase(CaptureType.VIDEO_CAPTURE, dynamicRange = DynamicRange.DOLBY_VISION_8_BIT)
        // Preview unspecified encoding / 8-bit
        val previewUseCase =
            createUseCase(CaptureType.PREVIEW, dynamicRange = DynamicRange.UNSPECIFIED)

        // Since there are no 10-bit dynamic ranges, the 10-bit resolution table isn't used.
        // Instead, this will use the camera default LIMITED table which is limited to preview
        // size for 2 PRIV use cases.
        val useCaseExpectedSizeMap =
            mutableMapOf(videoUseCase to previewSize, previewUseCase to previewSize)

        val useCaseExpectedDynamicRangeMap =
            mapOf(
                videoUseCase to DynamicRange.DOLBY_VISION_8_BIT,
                previewUseCase to DynamicRange.DOLBY_VISION_8_BIT,
            )

        getSuggestedSpecsAndVerify(
            useCaseExpectedSizeMap,
            useCasesExpectedDynamicRangeMap = useCaseExpectedDynamicRangeMap,
            dynamicRangeProfiles = DOLBY_VISION_8B_SDR_UNCONSTRAINED,
            capabilities = intArrayOf(REQUEST_AVAILABLE_CAPABILITIES_DYNAMIC_RANGE_TEN_BIT),
        )
    }

    @Config(minSdk = Build.VERSION_CODES.TIRAMISU)
    @Test
    fun tenBitTable_isUsed_whenAttaching10BitUseCaseToAlreadyAttachedSdrUseCases() {
        // JPEG use case can't be attached with an existing PRIV + YUV in the 10-bit tables
        val useCase = createUseCase(CaptureType.IMAGE_CAPTURE, dynamicRange = HLG_10_BIT)
        val useCaseExpectedSizeMap =
            mapOf(
                // Size would be valid for LIMITED table
                useCase to recordSize
            )
        // existing surfaces (Preview + ImageAnalysis)
        val attachedPreview =
            AttachedSurfaceInfo.create(
                SurfaceConfig.create(ConfigType.PRIV, ConfigSize.PREVIEW),
                PRIVATE,
                previewSize,
                SDR,
                listOf(CaptureType.PREVIEW),
                useCase.currentConfig,
                SESSION_TYPE_REGULAR,
                FRAME_RATE_RANGE_UNSPECIFIED,
                /*isStrictFrameRateRequired=*/ false,
                FRAME_RATE_UNLIMITED,
            )
        val attachedAnalysis =
            AttachedSurfaceInfo.create(
                SurfaceConfig.create(ConfigType.YUV, ConfigSize.RECORD),
                ImageFormat.YUV_420_888,
                recordSize,
                SDR,
                listOf(CaptureType.IMAGE_ANALYSIS),
                useCase.currentConfig,
                SESSION_TYPE_REGULAR,
                FRAME_RATE_RANGE_UNSPECIFIED,
                /*isStrictFrameRateRequired=*/ false,
                FRAME_RATE_UNLIMITED,
            )

        Assert.assertThrows(IllegalArgumentException::class.java) {
            getSuggestedSpecsAndVerify(
                useCaseExpectedSizeMap,
                attachedSurfaceInfoList = listOf(attachedPreview, attachedAnalysis),
                // LIMITED allows this combination, but 10-bit table does not
                hardwareLevel = INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED,
                dynamicRangeProfiles = HLG10_SDR_CONSTRAINED,
                capabilities = intArrayOf(REQUEST_AVAILABLE_CAPABILITIES_DYNAMIC_RANGE_TEN_BIT),
            )
        }
    }

    @Config(minSdk = Build.VERSION_CODES.TIRAMISU)
    @Test
    fun dynamicRangeConstraints_causeAutoResolutionToThrow() {
        val useCase = createUseCase(CaptureType.IMAGE_CAPTURE, dynamicRange = HLG_10_BIT)
        val useCaseExpectedSizeMap =
            mapOf(
                // Size would be valid for 10-bit table within constraints
                useCase to recordSize
            )
        // existing surfaces (PRIV + PRIV)
        val attachedPriv1 =
            AttachedSurfaceInfo.create(
                SurfaceConfig.create(ConfigType.PRIV, ConfigSize.PREVIEW),
                PRIVATE,
                previewSize,
                DynamicRange.HDR10_10_BIT,
                listOf(CaptureType.PREVIEW),
                useCase.currentConfig,
                SESSION_TYPE_REGULAR,
                FRAME_RATE_RANGE_UNSPECIFIED,
                /*isStrictFrameRateRequired=*/ false,
                FRAME_RATE_UNLIMITED,
            )
        val attachedPriv2 =
            AttachedSurfaceInfo.create(
                SurfaceConfig.create(ConfigType.PRIV, ConfigSize.RECORD),
                ImageFormat.YUV_420_888,
                recordSize,
                DynamicRange.HDR10_PLUS_10_BIT,
                listOf(CaptureType.VIDEO_CAPTURE),
                useCase.currentConfig,
                SESSION_TYPE_REGULAR,
                FRAME_RATE_RANGE_UNSPECIFIED,
                /*isStrictFrameRateRequired=*/ false,
                FRAME_RATE_UNLIMITED,
            )

        // These constraints say HDR10 and HDR10_PLUS can be combined, but not HLG
        val constraintsTable =
            DynamicRangeProfiles(
                longArrayOf(
                    DynamicRangeProfiles.HLG10,
                    DynamicRangeProfiles.HLG10,
                    LATENCY_NONE,
                    DynamicRangeProfiles.HDR10,
                    DynamicRangeProfiles.HDR10 or DynamicRangeProfiles.HDR10_PLUS,
                    LATENCY_NONE,
                    DynamicRangeProfiles.HDR10_PLUS,
                    DynamicRangeProfiles.HDR10_PLUS or DynamicRangeProfiles.HDR10,
                    LATENCY_NONE,
                )
            )

        Assert.assertThrows(IllegalArgumentException::class.java) {
            getSuggestedSpecsAndVerify(
                useCaseExpectedSizeMap,
                attachedSurfaceInfoList = listOf(attachedPriv1, attachedPriv2),
                dynamicRangeProfiles = constraintsTable,
                capabilities = intArrayOf(REQUEST_AVAILABLE_CAPABILITIES_DYNAMIC_RANGE_TEN_BIT),
            )
        }
    }

    @Config(minSdk = Build.VERSION_CODES.TIRAMISU)
    @Test
    fun canAttachHlgDynamicRange_toExistingSdrStreams() {
        // JPEG use case can be attached with an existing PRIV + PRIV in the 10-bit tables
        val useCase = createUseCase(CaptureType.IMAGE_CAPTURE, dynamicRange = HLG_10_BIT)
        val useCaseExpectedSizeMap =
            mapOf(
                // Size is valid for 10-bit table within constraints
                useCase to recordSize
            )
        // existing surfaces (PRIV + PRIV)
        val attachedPriv1 =
            AttachedSurfaceInfo.create(
                SurfaceConfig.create(ConfigType.PRIV, ConfigSize.PREVIEW),
                PRIVATE,
                previewSize,
                SDR,
                listOf(CaptureType.PREVIEW),
                useCase.currentConfig,
                SESSION_TYPE_REGULAR,
                FRAME_RATE_RANGE_UNSPECIFIED,
                /*isStrictFrameRateRequired=*/ false,
                FRAME_RATE_UNLIMITED,
            )
        val attachedPriv2 =
            AttachedSurfaceInfo.create(
                SurfaceConfig.create(ConfigType.PRIV, ConfigSize.RECORD),
                ImageFormat.YUV_420_888,
                recordSize,
                SDR,
                listOf(CaptureType.IMAGE_ANALYSIS),
                useCase.currentConfig,
                SESSION_TYPE_REGULAR,
                FRAME_RATE_RANGE_UNSPECIFIED,
                /*isStrictFrameRateRequired=*/ false,
                FRAME_RATE_UNLIMITED,
            )

        getSuggestedSpecsAndVerify(
            useCaseExpectedSizeMap,
            attachedSurfaceInfoList = listOf(attachedPriv1, attachedPriv2),
            dynamicRangeProfiles = HLG10_SDR_CONSTRAINED,
            capabilities = intArrayOf(REQUEST_AVAILABLE_CAPABILITIES_DYNAMIC_RANGE_TEN_BIT),
        )
    }

    @Config(minSdk = Build.VERSION_CODES.TIRAMISU)
    @Test
    fun requiredSdrDynamicRangeThrows_whenCombinedWithConstrainedHlg() {
        // VideoCapture HLG dynamic range
        val videoUseCase = createUseCase(CaptureType.VIDEO_CAPTURE, dynamicRange = HLG_10_BIT)
        // Preview SDR dynamic range
        val previewUseCase = createUseCase(CaptureType.PREVIEW, dynamicRange = SDR)

        val useCaseExpectedSizeMap =
            mutableMapOf(videoUseCase to recordSize, previewUseCase to previewSize)

        // Fails because HLG10 is constrained to only HLG10
        Assert.assertThrows(IllegalArgumentException::class.java) {
            getSuggestedSpecsAndVerify(
                useCaseExpectedSizeMap,
                dynamicRangeProfiles = HLG10_CONSTRAINED,
                capabilities = intArrayOf(REQUEST_AVAILABLE_CAPABILITIES_DYNAMIC_RANGE_TEN_BIT),
            )
        }
    }

    @Config(minSdk = Build.VERSION_CODES.TIRAMISU)
    @Test
    fun requiredSdrDynamicRange_canBeCombinedWithUnconstrainedHlg() {
        // VideoCapture HLG dynamic range
        val videoUseCase = createUseCase(CaptureType.VIDEO_CAPTURE, dynamicRange = HLG_10_BIT)
        // Preview SDR dynamic range
        val previewUseCase = createUseCase(CaptureType.PREVIEW, dynamicRange = SDR)

        val useCaseExpectedSizeMap =
            mutableMapOf(videoUseCase to recordSize, previewUseCase to previewSize)

        // Should succeed due to HLG10 being unconstrained
        getSuggestedSpecsAndVerify(
            useCaseExpectedSizeMap,
            dynamicRangeProfiles = HLG10_UNCONSTRAINED,
            capabilities = intArrayOf(REQUEST_AVAILABLE_CAPABILITIES_DYNAMIC_RANGE_TEN_BIT),
        )
    }

    @Config(minSdk = Build.VERSION_CODES.TIRAMISU)
    @Test
    fun multiple10BitUnconstrainedDynamicRanges_canBeCombined() {
        // VideoCapture HDR10 dynamic range
        val videoUseCase =
            createUseCase(CaptureType.VIDEO_CAPTURE, dynamicRange = DynamicRange.HDR10_10_BIT)
        // Preview HDR10_PLUS dynamic range
        val previewUseCase =
            createUseCase(CaptureType.PREVIEW, dynamicRange = DynamicRange.HDR10_PLUS_10_BIT)

        val useCaseExpectedSizeMap =
            mutableMapOf(videoUseCase to recordSize, previewUseCase to previewSize)

        // Succeeds because both HDR10 and HDR10_PLUS are unconstrained
        getSuggestedSpecsAndVerify(
            useCaseExpectedSizeMap,
            dynamicRangeProfiles = HDR10_HDR10_PLUS_UNCONSTRAINED,
            capabilities = intArrayOf(REQUEST_AVAILABLE_CAPABILITIES_DYNAMIC_RANGE_TEN_BIT),
        )
    }

    // //////////////////////////////////////////////////////////////////////////////////////////
    //
    // Resolution selection tests for FPS settings
    //
    // //////////////////////////////////////////////////////////////////////////////////////////

    @Test
    fun getSupportedOutputSizes_single_valid_targetFPS() {
        // a valid target means the device is capable of that fps
        val useCase = createUseCase(CaptureType.PREVIEW, targetFrameRate = Range<Int>(25, 30))
        val useCaseExpectedResultMap =
            mutableMapOf<UseCase, Size>().apply { put(useCase, Size(1920, 1440)) }
        getSuggestedSpecsAndVerify(
            useCaseExpectedResultMap,
            hardwareLevel = INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED,
        )
    }

    @Test
    fun getSuggestedStreamSpec_roundingMaxFps() {
        // Device supports 60fps but min frame duration is 16666667ns (which is 59.99fps).
        // With rounding, it should be treated as 60fps.
        val useCase = createUseCase(CaptureType.PREVIEW, targetFrameRate = Range<Int>(60, 60))
        val useCaseExpectedResultMap =
            mutableMapOf<UseCase, Size>().apply { put(useCase, Size(1920, 1080)) }
        getSuggestedSpecsAndVerify(
            useCaseExpectedResultMap,
            hardwareLevel = INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED,
            minFrameDurationMap = mapOf(Size(1920, 1080) to 16666667L), // 59.99 fps
        )
    }

    @Test
    fun getSuggestedStreamSpec_single_invalid_targetFPS() {
        // an invalid target means the device would neve be able to reach that fps
        val useCase = createUseCase(CaptureType.PREVIEW, targetFrameRate = Range<Int>(65, 70))
        val useCaseExpectedResultMap =
            mutableMapOf<UseCase, Size>().apply { put(useCase, Size(800, 450)) }
        getSuggestedSpecsAndVerify(
            useCaseExpectedResultMap,
            hardwareLevel = INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED,
        )
    }

    @Test
    fun getSuggestedStreamSpec_multiple_targetFPS_first_is_larger() {
        // a valid target means the device is capable of that fps
        val useCase1 = createUseCase(CaptureType.PREVIEW, targetFrameRate = Range<Int>(30, 35))
        val useCase2 = createUseCase(CaptureType.PREVIEW, targetFrameRate = Range<Int>(15, 25))
        val useCaseExpectedResultMap =
            mutableMapOf<UseCase, Size>().apply {
                // both selected size should be no larger than 1920 x 1445
                put(useCase1, Size(1920, 1445))
                put(useCase2, Size(1920, 1445))
            }
        getSuggestedSpecsAndVerify(
            useCaseExpectedResultMap,
            hardwareLevel = CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL,
            compareWithAtMost = true,
        )
    }

    @Test
    fun getSuggestedStreamSpec_multiple_targetFPS_first_is_smaller() {
        // a valid target means the device is capable of that fps
        val useCase1 = createUseCase(CaptureType.PREVIEW, targetFrameRate = Range<Int>(30, 35))
        val useCase2 = createUseCase(CaptureType.PREVIEW, targetFrameRate = Range<Int>(45, 50))
        val useCaseExpectedResultMap =
            mutableMapOf<UseCase, Size>().apply {
                // both selected size should be no larger than 1920 x 1440
                put(useCase1, Size(1920, 1440))
                put(useCase2, Size(1920, 1440))
            }
        getSuggestedSpecsAndVerify(
            useCaseExpectedResultMap,
            hardwareLevel = INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED,
            compareWithAtMost = true,
        )
    }

    @Test
    fun getSuggestedStreamSpec_multiple_targetFPS_intersect() {
        // first and second new use cases have target fps that intersect each other
        val useCase1 = createUseCase(CaptureType.PREVIEW, targetFrameRate = Range<Int>(30, 40))
        val useCase2 = createUseCase(CaptureType.PREVIEW, targetFrameRate = Range<Int>(35, 45))
        val useCaseExpectedResultMap =
            mutableMapOf<UseCase, Size>().apply {
                // effective target fps becomes 35-40
                // both selected size should be no larger than 1920 x 1080
                put(useCase1, Size(1920, 1080))
                put(useCase2, Size(1920, 1080))
            }
        getSuggestedSpecsAndVerify(
            useCaseExpectedResultMap,
            hardwareLevel = INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED,
            compareWithAtMost = true,
        )
    }

    @Test
    fun getSuggestedStreamSpec_multiple_cases_first_has_targetFPS() {
        // first new use case has a target fps, second new use case does not
        val useCase1 = createUseCase(CaptureType.PREVIEW, targetFrameRate = Range<Int>(30, 35))
        val useCase2 = createUseCase(CaptureType.PREVIEW)
        val useCaseExpectedResultMap =
            mutableMapOf<UseCase, Size>().apply {
                // both selected size should be no larger than 1920 x 1440
                put(useCase1, Size(1920, 1440))
                put(useCase2, Size(1920, 1440))
            }
        getSuggestedSpecsAndVerify(
            useCaseExpectedResultMap,
            hardwareLevel = INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED,
            compareWithAtMost = true,
        )
    }

    @Test
    fun getSuggestedStreamSpec_multiple_cases_second_has_targetFPS() {
        // second new use case does not have a target fps, first new use case does not
        val useCase1 = createUseCase(CaptureType.PREVIEW)
        val useCase2 = createUseCase(CaptureType.PREVIEW, targetFrameRate = Range<Int>(30, 35))
        val useCaseExpectedResultMap =
            mutableMapOf<UseCase, Size>().apply {
                // both selected size should be no larger than 1920 x 1440
                put(useCase1, Size(1920, 1440))
                put(useCase2, Size(1920, 1440))
            }
        getSuggestedSpecsAndVerify(
            useCaseExpectedResultMap,
            hardwareLevel = INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED,
            compareWithAtMost = true,
        )
    }

    @Test
    fun getSuggestedStreamSpec_attached_with_targetFPS_no_new_targetFPS() {
        // existing surface with target fps + new use case without a target fps
        val useCase = createUseCase(CaptureType.PREVIEW)
        val useCaseExpectedResultMap =
            mutableMapOf<UseCase, Size>().apply {
                // size should be no larger than 1280 x 960
                put(useCase, Size(1280, 960))
            }
        // existing surface w/ target fps
        val attachedSurfaceInfo =
            AttachedSurfaceInfo.create(
                SurfaceConfig.create(ConfigType.JPEG, ConfigSize.PREVIEW),
                JPEG,
                Size(1280, 720),
                SDR,
                listOf(CaptureType.PREVIEW),
                useCase.currentConfig,
                SESSION_TYPE_REGULAR,
                Range(40, 50),
                /*isStrictFrameRateRequired=*/ false,
                FRAME_RATE_UNLIMITED,
            )
        getSuggestedSpecsAndVerify(
            useCaseExpectedResultMap,
            attachedSurfaceInfoList = listOf(attachedSurfaceInfo),
            hardwareLevel = INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED,
            compareWithAtMost = true,
        )
    }

    @Test
    fun getSuggestedStreamSpec_attached_with_targetFPS_and_new_targetFPS_no_intersect() {
        // existing surface with target fps + new use case with target fps that does not intersect
        val useCase = createUseCase(CaptureType.PREVIEW, targetFrameRate = Range<Int>(30, 35))
        val useCaseExpectedResultMap =
            mutableMapOf<UseCase, Size>().apply {
                // size of new surface should be no larger than 1280 x 960
                put(useCase, Size(1280, 960))
            }
        // existing surface w/ target fps
        val attachedSurfaceInfo =
            AttachedSurfaceInfo.create(
                SurfaceConfig.create(ConfigType.JPEG, ConfigSize.PREVIEW),
                JPEG,
                Size(1280, 720),
                SDR,
                listOf(CaptureType.PREVIEW),
                useCase.currentConfig,
                SESSION_TYPE_REGULAR,
                Range(40, 50),
                /*isStrictFrameRateRequired=*/ false,
                FRAME_RATE_UNLIMITED,
            )
        getSuggestedSpecsAndVerify(
            useCaseExpectedResultMap,
            attachedSurfaceInfoList = listOf(attachedSurfaceInfo),
            hardwareLevel = INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED,
            compareWithAtMost = true,
        )
    }

    @Test
    fun getSuggestedStreamSpec_attached_with_targetFPS_and_new_targetFPS_with_intersect() {
        // existing surface with target fps + new use case with target fps that intersect each other
        val useCase = createUseCase(CaptureType.PREVIEW, targetFrameRate = Range<Int>(45, 50))
        val useCaseExpectedResultMap =
            mutableMapOf<UseCase, Size>().apply {
                // size of new surface should be no larger than 1280 x 720
                put(useCase, Size(1280, 720))
            }
        // existing surface w/ target fps
        val attachedSurfaceInfo =
            AttachedSurfaceInfo.create(
                SurfaceConfig.create(ConfigType.JPEG, ConfigSize.PREVIEW),
                JPEG,
                Size(1280, 720),
                SDR,
                listOf(CaptureType.PREVIEW),
                useCase.currentConfig,
                SESSION_TYPE_REGULAR,
                Range(40, 50),
                /*isStrictFrameRateRequired=*/ false,
                FRAME_RATE_UNLIMITED,
            )
        getSuggestedSpecsAndVerify(
            useCaseExpectedResultMap,
            attachedSurfaceInfoList = listOf(attachedSurfaceInfo),
            hardwareLevel = INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED,
            compareWithAtMost = true,
        )
    }

    @Test
    fun getSuggestedStreamSpec_has_device_supported_expectedFrameRateRange() {
        // use case with target fps
        val useCase1 = createUseCase(CaptureType.PREVIEW, targetFrameRate = Range<Int>(15, 25))
        val useCaseExpectedResultMap =
            mutableMapOf<UseCase, Size>().apply { put(useCase1, Size(4032, 3024)) }
        getSuggestedSpecsAndVerify(
            useCaseExpectedResultMap,
            hardwareLevel = CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL,
            compareWithAtMost = true,
            compareExpectedFps = Range(10, 22),
        )
        // expected fps 10,22 because it has the largest intersection
    }

    @Test
    fun getSuggestedStreamSpec_isStrictFpsRequiredButFpsNotSupported_throwException() {
        val useCase1 =
            createUseCase(
                CaptureType.PREVIEW,
                targetFrameRate = Range<Int>(15, 25),
                isStrictFpsRequired = true,
            )
        val useCaseExpectedResultMap =
            mutableMapOf<UseCase, Size>().apply { put(useCase1, Size(4032, 3024)) }
        Assert.assertThrows(IllegalArgumentException::class.java) {
            getSuggestedSpecsAndVerify(
                useCaseExpectedResultMap,
                hardwareLevel = CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL,
            )
        }
    }

    @Test
    fun getSuggestedStreamSpec_differentIsStrictFpsRequired_throwException() {
        val useCase1 =
            createUseCase(
                CaptureType.VIDEO_CAPTURE,
                targetFrameRate = Range(22, 22),
                isStrictFpsRequired = true,
            )
        val useCase2 =
            createUseCase(
                CaptureType.PREVIEW,
                targetFrameRate = Range(22, 22),
                isStrictFpsRequired = false,
            )
        val useCaseExpectedResultMap =
            mapOf(useCase1 to Size(3840, 2160), useCase2 to Size(1280, 720))
        Assert.assertThrows(IllegalStateException::class.java) {
            getSuggestedSpecsAndVerify(
                useCaseExpectedResultMap,
                hardwareLevel = CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL,
            )
        }
    }

    @Test
    fun getSuggestedStreamSpec_isStrictFpsRequiredAndDifferentFrameRates_throwException() {
        val useCase1 =
            createUseCase(
                CaptureType.VIDEO_CAPTURE,
                targetFrameRate = Range(22, 22),
                isStrictFpsRequired = true,
            )
        val useCase2 =
            createUseCase(
                CaptureType.PREVIEW,
                targetFrameRate = Range(10, 22),
                isStrictFpsRequired = true,
            )
        val useCaseExpectedResultMap =
            mapOf(useCase1 to Size(3840, 2160), useCase2 to Size(1280, 720))
        Assert.assertThrows(IllegalStateException::class.java) {
            getSuggestedSpecsAndVerify(
                useCaseExpectedResultMap,
                hardwareLevel = CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL,
            )
        }
    }

    @Test
    fun getSuggestedStreamSpec_has_exact_device_supported_expectedFrameRateRange() {
        // use case with target fps
        val useCase1 = createUseCase(CaptureType.PREVIEW, targetFrameRate = Range<Int>(30, 30))
        val useCaseExpectedResultMap =
            mutableMapOf<UseCase, Size>().apply { put(useCase1, Size(1920, 1440)) }
        getSuggestedSpecsAndVerify(
            useCaseExpectedResultMap,
            hardwareLevel = CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL,
            compareWithAtMost = true,
            compareExpectedFps = Range(30, 30),
        )
        // expected fps 30,30 because it is an exact intersection
    }

    @Test
    fun getSuggestedStreamSpec_isStrictFpsRequiredAndFpsSupported_frameRateMatches() {
        // use case with target fps
        val useCase1 =
            createUseCase(
                CaptureType.PREVIEW,
                targetFrameRate = Range<Int>(30, 30),
                isStrictFpsRequired = true,
            )
        val useCaseExpectedResultMap =
            mutableMapOf<UseCase, Size>().apply { put(useCase1, Size(1920, 1440)) }
        getSuggestedSpecsAndVerify(
            useCaseExpectedResultMap,
            hardwareLevel = CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL,
            compareWithAtMost = true,
            compareExpectedFps = Range(30, 30),
        )
    }

    @Test
    fun getSuggestedStreamSpec_isStrictFpsRequiredButOverMaxFps_throwException() {
        // use case with target fps
        val useCase1 =
            createUseCase(
                CaptureType.PREVIEW,
                targetFrameRate = Range<Int>(30, 30),
                isStrictFpsRequired = true,
            )
        val useCasesOutputSizesMap = mapOf(useCase1 to listOf(Size(3840, 2160))) // MaxFps = 25
        val useCaseExpectedResultMap =
            mutableMapOf<UseCase, Size>().apply { put(useCase1, Size(3840, 2160)) }
        Assert.assertThrows(IllegalArgumentException::class.java) {
            getSuggestedSpecsAndVerify(
                useCaseExpectedResultMap,
                useCasesOutputSizesMap = useCasesOutputSizesMap,
                hardwareLevel = CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL,
            )
        }
    }

    @Test
    fun getSuggestedStreamSpec_has_no_device_supported_expectedFrameRateRange() {
        // use case with target fps
        val useCase1 = createUseCase(CaptureType.PREVIEW, targetFrameRate = Range<Int>(65, 65))

        val useCaseExpectedResultMap =
            mutableMapOf<UseCase, Size>().apply { put(useCase1, Size(800, 450)) }
        getSuggestedSpecsAndVerify(
            useCaseExpectedResultMap,
            hardwareLevel = CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL,
            compareWithAtMost = true,
            compareExpectedFps = Range(60, 60),
        )
        // expected fps 60,60 because it is the closest range available
    }

    @Test
    fun getSuggestedStreamSpec_has_multiple_device_supported_expectedFrameRateRange() {

        // use case with target fps
        val useCase1 = createUseCase(CaptureType.PREVIEW, targetFrameRate = Range<Int>(36, 45))

        val useCaseExpectedResultMap =
            mutableMapOf<UseCase, Size>().apply { put(useCase1, Size(1280, 960)) }
        getSuggestedSpecsAndVerify(
            useCaseExpectedResultMap,
            hardwareLevel = CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL,
            compareWithAtMost = true,
            compareExpectedFps = Range(30, 50),
        )
        // expected size will give a maximum of 40 fps
        // expected range 30,40. another range with the same intersection size was 30,50, but 30,40
        // was selected instead because its range has a larger ratio of intersecting value vs
        // non-intersecting
    }

    @Test
    fun getSuggestedStreamSpec_has_no_device_intersection_expectedFrameRateRange() {
        // target fps is between ranges, but within device capability (for some reason lol)

        // use case with target fps
        val useCase1 = createUseCase(CaptureType.PREVIEW, targetFrameRate = Range<Int>(26, 27))

        val useCaseExpectedResultMap =
            mutableMapOf<UseCase, Size>().apply { put(useCase1, Size(1920, 1440)) }
        getSuggestedSpecsAndVerify(
            useCaseExpectedResultMap,
            hardwareLevel = CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL,
            compareWithAtMost = true,
            compareExpectedFps = Range(30, 30),
        )
        // 30,30 was expected because it is the closest and shortest range to our target fps
    }

    @Test
    fun getSuggestedStreamSpec_has_no_device_intersection_equidistant_expectedFrameRateRange() {

        // use case with target fps
        val useCase1 = createUseCase(CaptureType.PREVIEW, targetFrameRate = Range<Int>(26, 26))

        val useCaseExpectedResultMap =
            mutableMapOf<UseCase, Size>().apply { put(useCase1, Size(1920, 1440)) }
        getSuggestedSpecsAndVerify(
            useCaseExpectedResultMap,
            hardwareLevel = CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL,
            compareWithAtMost = true,
            compareExpectedFps = Range(30, 30),
        )
        // 30,30 selected because although there are other ranges that  have the same distance to
        // the target, 30,30 is the shortest range that also happens to be on the upper side of the
        // target range
    }

    @Test
    fun getSuggestedStreamSpec_has_no_expectedFrameRateRange() {
        // a valid target means the device is capable of that fps

        // use case with no target fps
        val useCase1 = createUseCase(CaptureType.PREVIEW)

        val useCaseExpectedResultMap =
            mutableMapOf<UseCase, Size>().apply { put(useCase1, Size(4032, 3024)) }
        getSuggestedSpecsAndVerify(
            useCaseExpectedResultMap,
            hardwareLevel = CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL,
            compareExpectedFps = FRAME_RATE_RANGE_UNSPECIFIED,
        )
        // since no target fps present, no specific device fps will be selected, and is set to
        // unspecified: (0,0)
    }

    @Test
    fun getSuggestedStreamSpec_whenTargetFrameRateRangeIsUnspecified_unspecifiedRangeSuggested() {
        // a valid target means the device is capable of that fps

        // use case with no target fps
        val useCase1 =
            createUseCase(CaptureType.PREVIEW, targetFrameRate = FRAME_RATE_RANGE_UNSPECIFIED)

        val useCaseExpectedResultMap =
            mutableMapOf<UseCase, Size>().apply { put(useCase1, Size(4032, 3024)) }
        getSuggestedSpecsAndVerify(
            useCaseExpectedResultMap,
            hardwareLevel = CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL,
            compareExpectedFps = FRAME_RATE_RANGE_UNSPECIFIED,
        )
        // since target fps is unspecified, no specific device fps will be selected, and is set to
        // unspecified: (0,0)
    }

    @Test
    fun getSuggestedStreamSpec_isStrictFpsRequiredAndFpsUnspecified_noExpectedFrameRate() {
        val useCase1 = createUseCase(CaptureType.PREVIEW, isStrictFpsRequired = true)

        val useCaseExpectedResultMap =
            mutableMapOf<UseCase, Size>().apply { put(useCase1, Size(4032, 3024)) }
        getSuggestedSpecsAndVerify(
            useCaseExpectedResultMap,
            hardwareLevel = CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL,
            compareExpectedFps = FRAME_RATE_RANGE_UNSPECIFIED,
        )
    }

    @Test
    fun getSuggestedStreamSpec_withCustomMaxFrameRate_isRespected() {
        // Arrange.
        // Device supports 60fps for 1080p.
        val maxFpsBySizeMap = mapOf(RESOLUTION_1080P to 60)
        // Use case with custom max frame rate set to 30fps for 1080p.
        val useCase =
            createUseCase(
                CaptureType.PREVIEW,
                targetFrameRate = Range(30, 30),
                customMaxFpsMap = mapOf(RESOLUTION_1080P to 30),
            )
        val useCaseExpectedResultMap = mapOf(useCase to RESOLUTION_1080P)
        val useCasesOutputSizesMap = mapOf(useCase to listOf(RESOLUTION_1080P))

        // Act & Assert.
        // The final fps should be capped at 30fps.
        getSuggestedSpecsAndVerify(
            useCasesExpectedResultMap = useCaseExpectedResultMap,
            useCasesOutputSizesMap = useCasesOutputSizesMap,
            maxFpsBySizeMap = maxFpsBySizeMap,
            compareExpectedFps = Range(30, 30),
            deviceFPSRanges = arrayOf(Range(30, 30), Range(60, 60)),
        )
    }

    @Test
    fun getSuggestedStreamSpec_withCustomMaxFrameRateHigherThanDevice_deviceMaxIsUsed() {
        // Arrange.
        // Device supports 30fps for 1080p.
        val maxFpsBySizeMap = mapOf(RESOLUTION_1080P to 30)
        // Use case with custom max frame rate set to 60fps for 1080p.
        val useCase =
            createUseCase(
                CaptureType.PREVIEW,
                targetFrameRate = Range(30, 30),
                customMaxFpsMap = mapOf(RESOLUTION_1080P to 60),
            )
        val useCaseExpectedResultMap = mapOf(useCase to RESOLUTION_1080P)
        val useCasesOutputSizesMap = mapOf(useCase to listOf(RESOLUTION_1080P))

        // Act & Assert.
        // The final fps should be capped at 30fps by the device.
        getSuggestedSpecsAndVerify(
            useCasesExpectedResultMap = useCaseExpectedResultMap,
            useCasesOutputSizesMap = useCasesOutputSizesMap,
            maxFpsBySizeMap = maxFpsBySizeMap,
            compareExpectedFps = Range(30, 30),
            deviceFPSRanges = arrayOf(Range(30, 30), Range(60, 60)),
        )
    }

    @Test
    fun getSuggestedStreamSpec_targetFpsHigherThanCustomMax_customMaxIsUsed() {
        // Arrange.
        // Device supports 60fps for 1080p.
        val maxFpsBySizeMap = mapOf(RESOLUTION_1080P to 60)
        // Use case with custom max frame rate set to 30fps for 1080p, but target is 60fps.
        val useCase =
            createUseCase(
                CaptureType.PREVIEW,
                targetFrameRate = Range(60, 60),
                customMaxFpsMap = mapOf(RESOLUTION_1080P to 30),
            )
        val useCaseExpectedResultMap = mapOf(useCase to RESOLUTION_1080P)
        val useCasesOutputSizesMap = mapOf(useCase to listOf(RESOLUTION_1080P))

        // Act & Assert.
        // The final fps should drop to 30fps.
        getSuggestedSpecsAndVerify(
            useCasesExpectedResultMap = useCaseExpectedResultMap,
            useCasesOutputSizesMap = useCasesOutputSizesMap,
            maxFpsBySizeMap = maxFpsBySizeMap,
            compareExpectedFps = Range(30, 30),
            deviceFPSRanges = arrayOf(Range(30, 30), Range(60, 60)),
        )
    }

    @Test
    fun getSuggestedStreamSpec_multipleUseCasesOneWithCustomMax_isRespectedForBoth() {
        // Arrange.
        // Device supports 60fps for 720p.
        val maxFpsBySizeMap = mapOf(RESOLUTION_720P to 60)
        val useCase1 = createUseCase(CaptureType.PREVIEW, targetFrameRate = Range(60, 60))
        val useCase2 =
            createUseCase(
                CaptureType.VIDEO_CAPTURE,
                targetFrameRate = Range(60, 60),
                customMaxFpsMap = mapOf(RESOLUTION_720P to 30),
            )
        val useCaseExpectedResultMap =
            mapOf(useCase1 to RESOLUTION_720P, useCase2 to RESOLUTION_720P)
        val useCasesOutputSizesMap =
            mapOf(useCase1 to listOf(RESOLUTION_720P), useCase2 to listOf(RESOLUTION_720P))

        // Act & Assert.
        // The final fps should drop to 30fps.
        getSuggestedSpecsAndVerify(
            useCasesExpectedResultMap = useCaseExpectedResultMap,
            useCasesOutputSizesMap = useCasesOutputSizesMap,
            maxFpsBySizeMap = maxFpsBySizeMap,
            compareExpectedFps = Range(30, 30),
            deviceFPSRanges = arrayOf(Range(30, 30), Range(60, 60)),
        )
    }

    @Test
    fun getSuggestedStreamSpec_singleUseCase_returnSupportedFrameRateRanges() {
        // Arrange.
        val useCase = createUseCase(CaptureType.PREVIEW)

        val useCasesOutputSizesMap =
            mapOf(
                useCase to
                    listOf(
                        Size(3840, 2160), // MaxFps = 25
                        Size(1920, 1080), // MaxFps = 35
                    )
            )

        // 3840x2160 is the first acceptable combination.
        val useCaseExpectedResultMap = mapOf(useCase to Size(3840, 2160))

        // Act.
        val result =
            getSuggestedSpecsAndVerify(
                useCaseExpectedResultMap,
                hardwareLevel = CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL,
                useCasesOutputSizesMap = useCasesOutputSizesMap,
                findSupportedFrameRateRanges = true,
            )

        // Verify.
        assertThat(result.supportedFrameRateRanges)
            .containsExactly(Range(10, 22), Range(22, 22), Range(30, 30))
    }

    @Test
    fun getSuggestedStreamSpec_findSupportedFrameRateRangesIsFalse_supportedFrameRateRangesIsNull() {
        // Arrange.
        val useCase = createUseCase(CaptureType.PREVIEW)
        val useCasesOutputSizesMap =
            mapOf(
                useCase to
                    listOf(
                        Size(3840, 2160), // MaxFps = 25
                        Size(1920, 1080), // MaxFps = 35
                    )
            )
        val useCaseExpectedResultMap = mapOf(useCase to Size(3840, 2160))

        // Act.
        val result =
            getSuggestedSpecsAndVerify(
                useCaseExpectedResultMap,
                hardwareLevel = CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL,
                useCasesOutputSizesMap = useCasesOutputSizesMap,
                findSupportedFrameRateRanges = false,
            )

        // Verify.
        assertThat(result.supportedFrameRateRanges).isNull()
    }

    @Test
    fun getSuggestedStreamSpec_singleUseCaseWithTargetFpsSet_returnSupportedFrameRateRanges() {
        // Arrange.
        // If targetFrameRate were honored, 3840x2160 (maxFps 25) couldn't meet 30fps and 1920x1080
        // would be picked. Getting 3840x2160 proves findSupportedFrameRateRanges skips it.
        val useCase = createUseCase(CaptureType.PREVIEW, targetFrameRate = Range(30, 30))

        val useCasesOutputSizesMap =
            mapOf(
                useCase to
                    listOf(
                        Size(3840, 2160), // MaxFps = 25
                        Size(1920, 1080), // MaxFps = 35
                    )
            )

        // targetFps will be ignored, so the first combination will be adopted.
        val useCaseExpectedResultMap = mapOf(useCase to Size(3840, 2160))

        // Act.
        val result =
            getSuggestedSpecsAndVerify(
                useCaseExpectedResultMap,
                hardwareLevel = CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL,
                useCasesOutputSizesMap = useCasesOutputSizesMap,
                findSupportedFrameRateRanges = true,
            )

        // Verify.
        assertThat(result.supportedFrameRateRanges)
            .containsExactly(Range(10, 22), Range(22, 22), Range(30, 30))
    }

    @Test
    fun getSuggestedStreamSpec_singleUseCaseWithStrictFpsSet_returnSupportedFrameRateRanges() {
        // Arrange.
        // If targetFrameRate were honored, 3840x2160 (maxFps 25) couldn't meet 30fps and 1920x1080
        // would be picked. Getting 3840x2160 proves findSupportedFrameRateRanges skips it.
        val useCase =
            createUseCase(
                CaptureType.PREVIEW,
                targetFrameRate = Range(30, 30),
                isStrictFpsRequired = true,
            )

        val useCasesOutputSizesMap =
            mapOf(
                useCase to
                    listOf(
                        Size(3840, 2160), // MaxFps = 25
                        Size(1920, 1080), // MaxFps = 35
                    )
            )

        // targetFps will be ignored, so the first combination will be adopted.
        val useCaseExpectedResultMap = mapOf(useCase to Size(3840, 2160))

        // Act.
        val result =
            getSuggestedSpecsAndVerify(
                useCaseExpectedResultMap,
                hardwareLevel = CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL,
                useCasesOutputSizesMap = useCasesOutputSizesMap,
                findSupportedFrameRateRanges = true,
            )

        // Verify.
        assertThat(result.supportedFrameRateRanges)
            .containsExactly(Range(10, 22), Range(22, 22), Range(30, 30))
    }

    @Test
    fun getSuggestedStreamSpec_multipleUseCases_returnSupportedFrameRateRanges() {
        // Arrange.
        val useCase1 = createUseCase(CaptureType.PREVIEW)
        val useCase2 = createUseCase(CaptureType.VIDEO_CAPTURE)

        // Output size combinations:
        // * 3840x2160 + 1280x720 : MaxFps = 25
        // * 1920x1080 + 1280x720 : MaxFps = 35, the MaxFps of all combination.
        val useCasesOutputSizesMap =
            mapOf(
                useCase1 to
                    listOf(
                        Size(3840, 2160), // MaxFps = 25
                        Size(1920, 1080), // MaxFps = 35
                    ),
                useCase2 to
                    listOf(
                        Size(1280, 720) // MaxFps = 45
                    ),
            )

        // 3840x2160 + 1280x720 is the first acceptable combination.
        val useCaseExpectedResultMap =
            mapOf(useCase1 to Size(3840, 2160), useCase2 to Size(1280, 720))

        // Act.
        val result =
            getSuggestedSpecsAndVerify(
                useCaseExpectedResultMap,
                hardwareLevel = CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL,
                useCasesOutputSizesMap = useCasesOutputSizesMap,
                findSupportedFrameRateRanges = true,
            )

        // Verify.
        assertThat(result.supportedFrameRateRanges)
            .containsExactly(Range(10, 22), Range(22, 22), Range(30, 30))
    }

    @Test
    fun getSuggestedStreamSpec_multipleUseCasesWithTargetFpsSet_returnSupportedFrameRateRanges() {
        // Arrange.
        // If targetFrameRate were honored, 3840x2160 + 1280x720 (maxFps 25) couldn't meet 30fps and
        // 1920x1080 + 1280x720 would be picked. Getting the former proves
        // findSupportedFrameRateRanges skips it.
        val useCase1 = createUseCase(CaptureType.PREVIEW, targetFrameRate = Range(30, 30))
        val useCase2 = createUseCase(CaptureType.VIDEO_CAPTURE, targetFrameRate = Range(30, 30))

        // Output size combinations:
        // * 3840x2160 + 1280x720 : MaxFps = 25
        // * 1920x1080 + 1280x720 : MaxFps = 35, the MaxFps of all combination.
        val useCasesOutputSizesMap =
            mapOf(
                useCase1 to
                    listOf(
                        Size(3840, 2160), // MaxFps = 25
                        Size(1920, 1080), // MaxFps = 35
                    ),
                useCase2 to
                    listOf(
                        Size(1280, 720) // MaxFps = 45
                    ),
            )

        // targetFps will be ignored, so the first combination will be adopted.
        val useCaseExpectedResultMap =
            mapOf(useCase1 to Size(3840, 2160), useCase2 to Size(1280, 720))

        // Act.
        val result =
            getSuggestedSpecsAndVerify(
                useCaseExpectedResultMap,
                hardwareLevel = CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL,
                useCasesOutputSizesMap = useCasesOutputSizesMap,
                findSupportedFrameRateRanges = true,
            )

        // Verify.
        assertThat(result.supportedFrameRateRanges)
            .containsExactly(Range(10, 22), Range(22, 22), Range(30, 30))
    }

    // //////////////////////////////////////////////////////////////////////////////////////////
    //
    // Other tests
    //
    // //////////////////////////////////////////////////////////////////////////////////////////

    @Test
    fun generateCorrectSurfaceDefinition() {
        Shadows.shadowOf(context.packageManager)
            .setSystemFeature(PackageManager.FEATURE_CAMERA_CONCURRENT, true)
        setupCamera()
        val supportedSurfaceCombination =
            SupportedSurfaceCombination(
                context,
                fakeCameraMetadata,
                mockEncoderProfilesAdapter,
                NO_OP_FEATURE_COMBINATION_QUERY,
            )
        val imageFormat = JPEG
        val surfaceSizeDefinition =
            supportedSurfaceCombination.getUpdatedSurfaceSizeDefinitionByFormat(imageFormat)
        assertThat(surfaceSizeDefinition.s720pSizeMap[imageFormat]).isEqualTo(RESOLUTION_720P)
        assertThat(surfaceSizeDefinition.previewSize).isEqualTo(previewSize)
        assertThat(surfaceSizeDefinition.s1440pSizeMap[imageFormat]).isEqualTo(RESOLUTION_1440P)
        assertThat(surfaceSizeDefinition.recordSize).isEqualTo(recordSize)
        assertThat(surfaceSizeDefinition.maximumSizeMap[imageFormat]).isEqualTo(maximumSize)
        assertThat(surfaceSizeDefinition.ultraMaximumSizeMap).isEmpty()
    }

    @Test
    fun correctS720pSize_withSmallerOutputSizes() {
        Shadows.shadowOf(context.packageManager)
            .setSystemFeature(PackageManager.FEATURE_CAMERA_CONCURRENT, true)
        setupCamera(supportedSizes = arrayOf(RESOLUTION_VGA))
        val supportedSurfaceCombination =
            SupportedSurfaceCombination(
                context,
                fakeCameraMetadata,
                mockEncoderProfilesAdapter,
                NO_OP_FEATURE_COMBINATION_QUERY,
            )
        val imageFormat = JPEG
        val surfaceSizeDefinition =
            supportedSurfaceCombination.getUpdatedSurfaceSizeDefinitionByFormat(imageFormat)
        assertThat(surfaceSizeDefinition.s720pSizeMap[imageFormat]).isEqualTo(RESOLUTION_VGA)
    }

    @Test
    fun correctS1440pSize_withSmallerOutputSizes() {
        Shadows.shadowOf(context.packageManager)
            .setSystemFeature(PackageManager.FEATURE_CAMERA_CONCURRENT, true)
        setupCamera(supportedSizes = arrayOf(RESOLUTION_VGA))
        val supportedSurfaceCombination =
            SupportedSurfaceCombination(
                context,
                fakeCameraMetadata,
                mockEncoderProfilesAdapter,
                NO_OP_FEATURE_COMBINATION_QUERY,
            )
        val imageFormat = JPEG
        val surfaceSizeDefinition =
            supportedSurfaceCombination.getUpdatedSurfaceSizeDefinitionByFormat(imageFormat)
        assertThat(surfaceSizeDefinition.s1440pSizeMap[imageFormat]).isEqualTo(RESOLUTION_VGA)
    }

    @Test
    fun correctMaximumSize_withHighResolutionOutputSizes() {
        setupCamera(highResolutionSupportedSizes = highResolutionSupportedSizes)
        val supportedSurfaceCombination =
            SupportedSurfaceCombination(
                context,
                fakeCameraMetadata,
                mockEncoderProfilesAdapter,
                NO_OP_FEATURE_COMBINATION_QUERY,
            )
        val imageFormat = JPEG
        val surfaceSizeDefinition =
            supportedSurfaceCombination.getUpdatedSurfaceSizeDefinitionByFormat(imageFormat)
        assertThat(surfaceSizeDefinition.maximumSizeMap[imageFormat])
            .isEqualTo(highResolutionMaximumSize)
    }

    @Test
    @Config(minSdk = 32)
    fun correctUltraMaximumSize_withMaximumResolutionMap() {
        setupCamera(
            maximumResolutionSupportedSizes = maximumResolutionSupportedSizes,
            maximumResolutionHighResolutionSupportedSizes =
                maximumResolutionHighResolutionSupportedSizes,
            capabilities =
                intArrayOf(
                    CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_ULTRA_HIGH_RESOLUTION_SENSOR
                ),
        )
        val supportedSurfaceCombination =
            SupportedSurfaceCombination(
                context,
                fakeCameraMetadata,
                mockEncoderProfilesAdapter,
                NO_OP_FEATURE_COMBINATION_QUERY,
            )
        val imageFormat = JPEG
        val surfaceSizeDefinition =
            supportedSurfaceCombination.getUpdatedSurfaceSizeDefinitionByFormat(imageFormat)
        assertThat(surfaceSizeDefinition.ultraMaximumSizeMap[imageFormat])
            .isEqualTo(ultraHighMaximumSize)
    }

    @Test
    @Config(minSdk = 32)
    fun correctUltraMaximumSize_withOnlyHighResolutionMaximumResolutionSizes() {
        for ((index, normalSizes) in listOf(null, emptyArray<Size>()).withIndex()) {
            setupCamera(
                cameraId = CameraId(index.toString()),
                maximumResolutionSupportedSizes = normalSizes,
                maximumResolutionHighResolutionSupportedSizes =
                    maximumResolutionHighResolutionSupportedSizes,
                capabilities =
                    intArrayOf(
                        CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_ULTRA_HIGH_RESOLUTION_SENSOR
                    ),
            )
            val supportedSurfaceCombination =
                SupportedSurfaceCombination(
                    context,
                    fakeCameraMetadata,
                    mockEncoderProfilesAdapter,
                    NO_OP_FEATURE_COMBINATION_QUERY,
                )
            val surfaceSizeDefinition =
                supportedSurfaceCombination.getUpdatedSurfaceSizeDefinitionByFormat(JPEG)
            assertThat(surfaceSizeDefinition.ultraMaximumSizeMap[JPEG])
                .isEqualTo(ultraHighMaximumSize)
        }
    }

    @Test
    fun determineRecordSizeFromStreamConfigurationMap() {
        // Setup camera with non-integer camera Id
        setupCamera(
            CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY,
            cameraId = CameraId("externalCameraId"),
        )
        val supportedSurfaceCombination =
            SupportedSurfaceCombination(
                context,
                fakeCameraMetadata,
                mockEncoderProfilesAdapter,
                NO_OP_FEATURE_COMBINATION_QUERY,
            )

        // Checks the determined RECORD size
        assertThat(supportedSurfaceCombination.surfaceSizeDefinition.recordSize)
            .isEqualTo(legacyVideoMaximumSize)
    }

    @Test
    fun determineRecordSizeFromStreamConfigurationMap_intExternalCameraId() {
        // Setup camera with external integer camera Id
        setupCamera(cameraId = CameraId("101"))
        val supportedSurfaceCombination =
            SupportedSurfaceCombination(
                context,
                fakeCameraMetadata,
                mockEmptyEncoderProfilesAdapter,
                NO_OP_FEATURE_COMBINATION_QUERY,
            )

        // Checks the determined RECORD size
        assertThat(supportedSurfaceCombination.surfaceSizeDefinition.recordSize)
            .isEqualTo(legacyVideoMaximumSize)
    }

    @Test
    fun applyLegacyApi21QuirkCorrectly() {
        setupCamera()
        val supportedSurfaceCombination =
            SupportedSurfaceCombination(
                context,
                fakeCameraMetadata,
                mockEncoderProfilesAdapter,
                NO_OP_FEATURE_COMBINATION_QUERY,
            )
        val sortedSizeList =
            listOf(
                // 16:9 sizes are put in the front of the list
                Size(3840, 2160), // 16:9
                Size(1920, 1080), // 16:9
                Size(1280, 720), // 16:9
                Size(960, 544), // a mod16 version of resolution with 16:9 aspect ratio.
                Size(800, 450), // 16:9

                // 4:3 sizes are put in the end of the list
                Size(4032, 3024), // 4:3
                Size(1920, 1440), // 4:3
                Size(1280, 960), // 4:3
                Size(640, 480), // 4:3
            )
        val resultList =
            supportedSurfaceCombination.applyResolutionSelectionOrderRelatedWorkarounds(
                sortedSizeList,
                ImageFormat.YUV_420_888,
            )
        val expectedResultList =
            if (Build.VERSION.SDK_INT == 21) {
                listOf(
                    // 4:3 sizes are pulled to the front of the list
                    Size(4032, 3024), // 4:3
                    Size(1920, 1440), // 4:3
                    Size(1280, 960), // 4:3
                    Size(640, 480), // 4:3

                    // 16:9 sizes are put in the end of the list
                    Size(3840, 2160), // 16:9
                    Size(1920, 1080), // 16:9
                    Size(1280, 720), // 16:9
                    Size(960, 544), // a mod16 version of resolution with 16:9 aspect ratio.
                    Size(800, 450), // 16:9
                )
            } else {
                sortedSizeList
            }
        assertThat(resultList).containsExactlyElementsIn(expectedResultList).inOrder()
    }

    @Test
    fun applyResolutionCorrectorWorkaroundCorrectly() {
        ShadowBuild.setBrand("Samsung")
        ShadowBuild.setModel("SM-J710MN")
        setupCamera(hardwareLevel = INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED)
        val supportedSurfaceCombination =
            SupportedSurfaceCombination(
                context,
                fakeCameraMetadata,
                mockEncoderProfilesAdapter,
                NO_OP_FEATURE_COMBINATION_QUERY,
            )
        val resultList =
            supportedSurfaceCombination.applyResolutionSelectionOrderRelatedWorkarounds(
                supportedSizes.toList(),
                ImageFormat.YUV_420_888,
            )
        val expectedResultList =
            if (Build.VERSION.SDK_INT in 21..26) {
                listOf(
                    // 1280x720 is pulled to the first position for YUV format.
                    Size(1280, 720),

                    // The remaining sizes keep the original order
                    Size(4032, 3024),
                    Size(3840, 2160),
                    Size(1920, 1440),
                    Size(1920, 1080),
                    Size(1280, 960),
                    Size(960, 544),
                    Size(800, 450),
                    Size(640, 480),
                )
            } else {
                supportedSizes.toList()
            }
        assertThat(resultList).containsExactlyElementsIn(expectedResultList).inOrder()
    }

    // //////////////////////////////////////////////////////////////////////////////////////////
    //
    // STREAM_USE_CASE tests
    //
    // //////////////////////////////////////////////////////////////////////////////////////////

    @Config(minSdk = Build.VERSION_CODES.TIRAMISU)
    @Test
    fun canPopulateStreamUseCaseAsStillCaptureType_withSingleImageCapture() {
        populateStreamUseCaseTypesForUseCases(
            captureTypes = listOf(CaptureType.IMAGE_CAPTURE),
            expectedSizes = listOf(maximumSize),
            expectedStreamUseCases = listOf(StreamUseCase.STILL_CAPTURE),
        )
    }

    @Config(minSdk = Build.VERSION_CODES.TIRAMISU)
    @Test
    fun canPopulateStreamUseCaseAsMultiPurposeType_withSinglePreview() {
        populateStreamUseCaseTypesForUseCases(
            captureTypes = listOf(CaptureType.PREVIEW),
            expectedSizes = listOf(previewSize),
            expectedStreamUseCases = listOf(StreamUseCase.PREVIEW_VIDEO_STILL),
        )
    }

    @Config(minSdk = Build.VERSION_CODES.TIRAMISU)
    @Test
    fun canPopulateStreamUseCaseAsPreviewType_withSinglePreviewOnSamsungWithLowLightBoost() {
        ShadowBuild.setBrand("Samsung")
        ShadowBuild.setManufacturer("Samsung")
        populateStreamUseCaseTypesForUseCases(
            captureTypes = listOf(CaptureType.PREVIEW),
            expectedSizes = listOf(previewSize),
            expectedStreamUseCases = listOf(StreamUseCase.PREVIEW),
            availableAeModes =
                intArrayOf(
                    CameraMetadata.CONTROL_AE_MODE_ON,
                    CameraMetadata.CONTROL_AE_MODE_ON_LOW_LIGHT_BOOST_BRIGHTNESS_PRIORITY,
                ),
        )
    }

    @Config(minSdk = Build.VERSION_CODES.TIRAMISU)
    @Test
    fun canPopulateStreamUseCaseAsMultiPurposeType_withSingleImageAnalysis() {
        populateStreamUseCaseTypesForUseCases(
            captureTypes = listOf(CaptureType.IMAGE_ANALYSIS),
            expectedSizes = listOf(RESOLUTION_VGA),
            expectedStreamUseCases = listOf(StreamUseCase.PREVIEW_VIDEO_STILL),
        )
    }

    @Config(minSdk = Build.VERSION_CODES.TIRAMISU)
    @Test
    fun canPopulateStreamUseCaseTypes_withPreviewAndImageCapture() {
        populateStreamUseCaseTypesForUseCases(
            captureTypes = listOf(CaptureType.PREVIEW, CaptureType.IMAGE_CAPTURE),
            expectedSizes = listOf(previewSize, maximumSize),
            expectedStreamUseCases = listOf(StreamUseCase.PREVIEW, StreamUseCase.STILL_CAPTURE),
        )
    }

    @Config(minSdk = Build.VERSION_CODES.TIRAMISU)
    @Test
    fun canPopulateStreamUseCaseTypes_withPreviewAndVideoCapture() {
        populateStreamUseCaseTypesForUseCases(
            captureTypes = listOf(CaptureType.PREVIEW, CaptureType.VIDEO_CAPTURE),
            expectedSizes = listOf(previewSize, recordSize),
            expectedStreamUseCases = listOf(StreamUseCase.PREVIEW, StreamUseCase.VIDEO_RECORD),
        )
    }

    @Config(minSdk = Build.VERSION_CODES.TIRAMISU)
    @Test
    fun canPopulateStreamUseCaseTypes_withPreviewAndImageAnalysis() {
        populateStreamUseCaseTypesForUseCases(
            captureTypes = listOf(CaptureType.PREVIEW, CaptureType.IMAGE_ANALYSIS),
            expectedSizes = listOf(previewSize, RESOLUTION_VGA),
            expectedStreamUseCases = listOf(StreamUseCase.PREVIEW, StreamUseCase.PREVIEW),
        )
    }

    @Config(minSdk = Build.VERSION_CODES.TIRAMISU)
    @Test
    fun canPopulateStreamUseCaseTypes_withPreviewVideoCaptureAndImageCapture() {
        populateStreamUseCaseTypesForUseCases(
            captureTypes =
                listOf(CaptureType.PREVIEW, CaptureType.VIDEO_CAPTURE, CaptureType.IMAGE_CAPTURE),
            expectedSizes = listOf(previewSize, recordSize, recordSize),
            expectedStreamUseCases =
                listOf(
                    StreamUseCase.PREVIEW,
                    StreamUseCase.VIDEO_RECORD,
                    StreamUseCase.STILL_CAPTURE,
                ),
        )
    }

    @Config(minSdk = Build.VERSION_CODES.TIRAMISU)
    @Test
    fun canPopulateStreamUseCaseTypes_withPreviewImageAnalysisAndImageCapture() {
        populateStreamUseCaseTypesForUseCases(
            captureTypes =
                listOf(CaptureType.PREVIEW, CaptureType.IMAGE_ANALYSIS, CaptureType.IMAGE_CAPTURE),
            expectedSizes = listOf(previewSize, RESOLUTION_VGA, maximumSize),
            expectedStreamUseCases =
                listOf(StreamUseCase.PREVIEW, StreamUseCase.PREVIEW, StreamUseCase.STILL_CAPTURE),
        )
    }

    @Config(minSdk = Build.VERSION_CODES.TIRAMISU)
    @Test
    fun canPopulateStreamUseCaseStreamSpecOption_overrideImageCaptureAsVideoRecordType() {
        populateStreamUseCaseTypesForUseCases(
            captureTypes = listOf(CaptureType.IMAGE_CAPTURE),
            expectedSizes = listOf(maximumSize),
            expectedStreamUseCases = listOf(StreamUseCase.VIDEO_RECORD),
            useCaseConfigStreamUseCases = listOf(StreamUseCase.STILL_CAPTURE),
            streamUseCasesOverride = listOf(StreamUseCase.VIDEO_RECORD),
        )
    }

    @Config(minSdk = Build.VERSION_CODES.TIRAMISU)
    @Test
    fun throwException_PopulateStreamUseCaseStreamSpecOption_notFullyOverride() {
        assertThrows(IllegalArgumentException::class.java) {
            populateStreamUseCaseTypesForUseCases(
                captureTypes = listOf(CaptureType.IMAGE_CAPTURE, CaptureType.PREVIEW),
                expectedSizes = listOf(maximumSize, previewSize),
                expectedStreamUseCases = emptyList(), // unnecessary for the test
                useCaseConfigStreamUseCases =
                    listOf(StreamUseCase.STILL_CAPTURE, StreamUseCase.PREVIEW),
                streamUseCasesOverride = listOf(StreamUseCase.VIDEO_RECORD, NO_STREAM_USE_CASE),
            )
        }
    }

    @Config(minSdk = Build.VERSION_CODES.TIRAMISU)
    @Test
    fun skipPopulateStreamUseCaseStreamSpecOption_unsupportedPreviewMaxSizeCombination() {
        populateStreamUseCaseTypesForUseCases(
            captureTypes = listOf(CaptureType.PREVIEW),
            expectedSizes = listOf(maximumSize),
            expectedStreamUseCases = listOf(NO_STREAM_USE_CASE),
            useCaseConfigStreamUseCases = listOf(StreamUseCase.PREVIEW),
        )
    }

    @Config(minSdk = Build.VERSION_CODES.TIRAMISU)
    @Test
    fun skipPopulateStreamUseCaseStreamSpecOption_unsupportedPreviewAndPreviewCombination() {
        populateStreamUseCaseTypesForUseCases(
            captureTypes = listOf(CaptureType.PREVIEW, CaptureType.PREVIEW),
            expectedSizes = listOf(previewSize, previewSize),
            expectedStreamUseCases = listOf(NO_STREAM_USE_CASE, NO_STREAM_USE_CASE),
            useCaseConfigStreamUseCases = listOf(StreamUseCase.PREVIEW, StreamUseCase.PREVIEW),
            streamUseCasesOverride = listOf(StreamUseCase.VIDEO_RECORD, StreamUseCase.VIDEO_RECORD),
        )
    }

    @Config(maxSdk = 32)
    @Test
    fun skipPopulateStreamUseCaseStreamSpecOption_unsupportedOs() {
        populateStreamUseCaseTypesForUseCases(
            captureTypes = listOf(CaptureType.IMAGE_CAPTURE),
            expectedSizes = listOf(maximumSize),
            expectedStreamUseCases = listOf(NO_STREAM_USE_CASE),
            useCaseConfigStreamUseCases = listOf(StreamUseCase.STILL_CAPTURE),
        )
    }

    @Config(maxSdk = 32)
    @Test
    fun skipPopulateStreamUseCaseStreamSpecOption_unsupportedOsWithOverrideStreamUseCase() {
        populateStreamUseCaseTypesForUseCases(
            captureTypes = listOf(CaptureType.IMAGE_CAPTURE),
            expectedSizes = listOf(maximumSize),
            expectedStreamUseCases = listOf(NO_STREAM_USE_CASE),
            useCaseConfigStreamUseCases = listOf(StreamUseCase.STILL_CAPTURE),
            streamUseCasesOverride = listOf(StreamUseCase.VIDEO_RECORD),
        )
    }

    @Config(minSdk = Build.VERSION_CODES.TIRAMISU)
    @Test
    fun populateStreamUseCaseStreamSpecOptionWithSupportedSurfaceConfigs_wrongImageFormat() {
        populateStreamUseCaseTypesForUseCases(
            captureTypes = listOf(CaptureType.PREVIEW, CaptureType.IMAGE_ANALYSIS),
            expectedSizes = listOf(previewSize, RESOLUTION_VGA),
            useCaseConfigImageFormats = listOf(JPEG, null),
            expectedStreamUseCases = listOf(NO_STREAM_USE_CASE, NO_STREAM_USE_CASE),
            useCaseConfigStreamUseCases = listOf(StreamUseCase.PREVIEW, StreamUseCase.PREVIEW),
        )
    }

    @Config(minSdk = Build.VERSION_CODES.TIRAMISU)
    @Test
    fun populateStreamUseCaseStreamSpecOptionWithSupportedSurfaceConfigs_wrongCaptureType() {
        populateStreamUseCaseTypesForUseCases(
            captureTypes = listOf(CaptureType.PREVIEW, CaptureType.PREVIEW),
            expectedSizes = listOf(previewSize, recordSize),
            expectedStreamUseCases = listOf(NO_STREAM_USE_CASE, NO_STREAM_USE_CASE),
            useCaseConfigStreamUseCases = listOf(StreamUseCase.PREVIEW, StreamUseCase.PREVIEW),
        )
    }

    @Config(minSdk = Build.VERSION_CODES.TIRAMISU)
    @Test
    fun canPopulateStreamUseCaseStreamSpecOption_meteringRepeatingForImageCapture() {
        populateStreamUseCaseTypesForUseCases(
            captureTypes = listOf(CaptureType.METERING_REPEATING),
            expectedSizes = listOf(RESOLUTION_VGA),
            expectedStreamUseCases = listOf(StreamUseCase.PREVIEW),
            attachedSurfaceInfoList = listOf(createImageCaptureAttachedSurfaceInfo()),
        )
    }

    @Config(minSdk = Build.VERSION_CODES.TIRAMISU)
    @Test
    fun canPopulateStreamUseCaseStreamSpecOption_meteringRepeatingForVideoCapture() {
        populateStreamUseCaseTypesForUseCases(
            captureTypes = listOf(CaptureType.METERING_REPEATING),
            expectedSizes = listOf(RESOLUTION_VGA),
            expectedStreamUseCases = listOf(StreamUseCase.PREVIEW),
            attachedSurfaceInfoList = listOf(createVideoCaptureAttachedSurfaceInfo()),
        )
    }

    /**
     * Creates the UseCases to populate the stream use case and verify the result.
     *
     * @param captureTypes capture types info for the use cases.
     * @param expectedSizes expected sizes for the use cases.
     * @param expectedStreamUseCases expected stream use cases for the use cases.
     * @param useCaseConfigImageFormats image format setting in the use cases' configs.
     * @param useCaseConfigStreamUseCases default stream use cases setting in the use cases'
     *   configs.
     * @param streamUseCasesOverride the stream use cases override in the use cases' configs.
     * @param attachedSurfaceInfoList the attached surface info list.
     */
    private fun populateStreamUseCaseTypesForUseCases(
        captureTypes: List<CaptureType>,
        expectedSizes: List<Size>,
        expectedStreamUseCases: List<StreamUseCase?>,
        useCaseConfigImageFormats: List<Int?>? = null,
        useCaseConfigStreamUseCases: List<StreamUseCase?>? = null,
        streamUseCasesOverride: List<StreamUseCase?>? = null,
        attachedSurfaceInfoList: List<AttachedSurfaceInfo> = emptyList(),
        availableAeModes: IntArray? = null,
    ) {
        val useCasesOutputSizesMap = mutableMapOf<UseCase, List<Size>>()
        val useCaseExpectedSizeResultMap = mutableMapOf<UseCase, Size>()
        val useCaseExpectedStreamUseCaseResultMap = mutableMapOf<UseCase, StreamUseCase?>()

        captureTypes.onEachIndexed { index, captureType ->
            val useCase =
                createUseCase(
                    captureType = captureType,
                    imageFormat = useCaseConfigImageFormats?.get(index),
                    streamUseCaseOverride = streamUseCasesOverride?.get(index),
                    streamUseCase = useCaseConfigStreamUseCases?.get(index),
                )
            useCasesOutputSizesMap[useCase] = listOf(expectedSizes[index])
            useCaseExpectedSizeResultMap[useCase] = expectedSizes[index]
            useCaseExpectedStreamUseCaseResultMap[useCase] = expectedStreamUseCases.getOrNull(index)
        }

        val result =
            getSuggestedSpecsAndVerify(
                useCasesExpectedResultMap = useCaseExpectedSizeResultMap,
                attachedSurfaceInfoList = attachedSurfaceInfoList,
                hardwareLevel = INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED,
                useCasesOutputSizesMap = useCasesOutputSizesMap,
                availableAeModes = availableAeModes,
            )
        assertThat(result.useCaseStreamSpecs.size).isEqualTo(captureTypes.size)

        useCaseExpectedStreamUseCaseResultMap.keys.forEach { useCase ->
            assertThat(result.useCaseStreamSpecs[useCase.currentConfig]!!.getStreamUseCase())
                .isEqualTo(useCaseExpectedStreamUseCaseResultMap[useCase]?.value)
        }
    }

    private fun createImageCaptureAttachedSurfaceInfo() =
        AttachedSurfaceInfo.create(
            SurfaceConfig.create(ConfigType.JPEG, ConfigSize.MAXIMUM, StreamUseCase.STILL_CAPTURE),
            JPEG,
            maximumSize,
            SDR,
            listOf(CaptureType.IMAGE_CAPTURE),
            MutableOptionsBundle.emptyBundle(),
            SESSION_TYPE_REGULAR,
            FRAME_RATE_RANGE_UNSPECIFIED,
            false,
            FRAME_RATE_UNLIMITED,
        )

    private fun createVideoCaptureAttachedSurfaceInfo() =
        AttachedSurfaceInfo.create(
            SurfaceConfig.create(ConfigType.PRIV, ConfigSize.RECORD, StreamUseCase.VIDEO_RECORD),
            PRIVATE,
            recordSize,
            SDR,
            listOf(CaptureType.VIDEO_CAPTURE),
            MutableOptionsBundle.emptyBundle(),
            SESSION_TYPE_REGULAR,
            FRAME_RATE_RANGE_UNSPECIFIED,
            false,
            FRAME_RATE_UNLIMITED,
        )

    @Test
    fun getSuggestedStreamSpec_highSpeed_returnsCorrectSizeAndFpsRange() {
        val targetFrameRate = Range.create(240, 240)
        val previewUseCase =
            createUseCase(
                CaptureType.PREVIEW,
                surfaceOccupancyPriority = 2,
                sessionType = SESSION_TYPE_HIGH_SPEED,
                targetFrameRate = targetFrameRate,
            )
        val videoUseCase =
            createUseCase(
                CaptureType.VIDEO_CAPTURE,
                surfaceOccupancyPriority = 5,
                sessionType = SESSION_TYPE_HIGH_SPEED,
                targetFrameRate = targetFrameRate,
            )
        val useCasesOutputSizesMap =
            mapOf(
                previewUseCase to listOf(RESOLUTION_VGA, RESOLUTION_1080P, RESOLUTION_720P),
                videoUseCase to listOf(RESOLUTION_1440P, RESOLUTION_720P, RESOLUTION_1080P),
            )
        // videoUseCase has higher surface priority so the expected size should be the first
        // common size of videoUseCase. i.e. RESOLUTION_720P.
        val useCaseExpectedResultMap =
            mapOf(previewUseCase to RESOLUTION_720P, videoUseCase to RESOLUTION_720P)
        getSuggestedSpecsAndVerifyForHighSpeed(
            useCaseExpectedResultMap,
            useCasesOutputSizesMap = useCasesOutputSizesMap,
            compareExpectedFps = Range.create(240, 240),
        )
    }

    @Test
    fun getSuggestedStreamSpec_highSpeed_noTargetFps_useDefaultFps() {
        val sessionType = SESSION_TYPE_HIGH_SPEED
        val previewUseCase = createUseCase(CaptureType.PREVIEW, sessionType = sessionType)
        val videoUseCase = createUseCase(CaptureType.VIDEO_CAPTURE, sessionType = sessionType)
        val useCasesOutputSizesMap =
            mapOf(
                previewUseCase to listOf(RESOLUTION_720P),
                videoUseCase to listOf(RESOLUTION_720P),
            )
        val useCaseExpectedResultMap =
            mapOf(previewUseCase to RESOLUTION_720P, videoUseCase to RESOLUTION_720P)
        getSuggestedSpecsAndVerifyForHighSpeed(
            useCaseExpectedResultMap,
            useCasesOutputSizesMap = useCasesOutputSizesMap,
            compareExpectedFps = HighSpeedResolver.DEFAULT_FPS,
        )
    }

    @Test
    fun getSuggestedStreamSpec_highSpeed_singleSurface_returnsCorrectSizeAndClosestFps() {
        val previewUseCase =
            createUseCase(
                CaptureType.PREVIEW,
                sessionType = SESSION_TYPE_HIGH_SPEED,
                targetFrameRate = Range.create(30, 480),
            )
        val useCasesOutputSizesMap = mapOf(previewUseCase to listOf(RESOLUTION_1080P))
        val useCaseExpectedResultMap = mapOf(previewUseCase to RESOLUTION_1080P)
        getSuggestedSpecsAndVerifyForHighSpeed(
            useCaseExpectedResultMap,
            useCasesOutputSizesMap = useCasesOutputSizesMap,
            compareExpectedFps = Range.create(30, 240), // Find the closest supported fps.
        )
    }

    @Test
    fun getSuggestedStreamSpec_highSpeed_multipleSurfaces_returnsCorrectSizeAndClosetMaxFps() {
        val targetFrameRate = Range.create(30, 480)
        val previewUseCase =
            createUseCase(
                CaptureType.PREVIEW,
                sessionType = SESSION_TYPE_HIGH_SPEED,
                targetFrameRate = targetFrameRate,
            )
        val videoUseCase =
            createUseCase(
                CaptureType.VIDEO_CAPTURE,
                sessionType = SESSION_TYPE_HIGH_SPEED,
                targetFrameRate = targetFrameRate,
            )
        val useCasesOutputSizesMap =
            mapOf(
                previewUseCase to listOf(RESOLUTION_1080P),
                videoUseCase to listOf(RESOLUTION_1080P),
            )
        val useCaseExpectedResultMap =
            mapOf(previewUseCase to RESOLUTION_1080P, videoUseCase to RESOLUTION_1080P)
        getSuggestedSpecsAndVerifyForHighSpeed(
            useCaseExpectedResultMap,
            useCasesOutputSizesMap = useCasesOutputSizesMap,
            compareExpectedFps = Range.create(240, 240), // Find the closest max supported fps.
        )
    }

    @Test
    fun getSuggestedStreamSpec_highSpeed_noCommonSize_throwException() {
        val targetFrameRate = Range.create(240, 240)
        val previewUseCase =
            createUseCase(
                CaptureType.PREVIEW,
                sessionType = SESSION_TYPE_HIGH_SPEED,
                targetFrameRate = targetFrameRate,
            )
        val videoUseCase =
            createUseCase(
                CaptureType.VIDEO_CAPTURE,
                sessionType = SESSION_TYPE_HIGH_SPEED,
                targetFrameRate = targetFrameRate,
            )
        val useCasesOutputSizesMap =
            mapOf(
                previewUseCase to listOf(RESOLUTION_VGA, RESOLUTION_720P),
                videoUseCase to listOf(RESOLUTION_1440P, RESOLUTION_1080P),
            )
        val useCaseExpectedResultMap =
            mapOf(previewUseCase to RESOLUTION_VGA, videoUseCase to RESOLUTION_1440P)
        Assert.assertThrows(IllegalArgumentException::class.java) {
            getSuggestedSpecsAndVerifyForHighSpeed(
                useCaseExpectedResultMap,
                useCasesOutputSizesMap = useCasesOutputSizesMap,
            )
        }
    }

    @Test
    fun getSuggestedStreamSpec_highSpeed_tooManyUseCases_throwException() {
        val targetFrameRate = Range.create(240, 240)
        val previewUseCase1 =
            createUseCase(
                CaptureType.PREVIEW,
                sessionType = SESSION_TYPE_HIGH_SPEED,
                targetFrameRate = targetFrameRate,
            )
        val previewUseCase2 =
            createUseCase(
                CaptureType.PREVIEW,
                sessionType = SESSION_TYPE_HIGH_SPEED,
                targetFrameRate = targetFrameRate,
            )
        val videoUseCase =
            createUseCase(
                CaptureType.VIDEO_CAPTURE,
                sessionType = SESSION_TYPE_HIGH_SPEED,
                targetFrameRate = targetFrameRate,
            )
        val useCasesOutputSizesMap =
            mapOf(
                previewUseCase1 to listOf(RESOLUTION_1080P),
                previewUseCase2 to listOf(RESOLUTION_1080P),
                videoUseCase to listOf(RESOLUTION_1080P),
            )
        val useCaseExpectedResultMap =
            mapOf(
                previewUseCase1 to RESOLUTION_1080P,
                previewUseCase2 to RESOLUTION_1080P,
                videoUseCase to RESOLUTION_1080P,
            )
        Assert.assertThrows(IllegalArgumentException::class.java) {
            getSuggestedSpecsAndVerifyForHighSpeed(
                useCaseExpectedResultMap,
                useCasesOutputSizesMap = useCasesOutputSizesMap,
            )
        }
    }

    @Test
    fun getSuggestedStreamSpec_highSpeed_findSupportedFrameRateRanges_returnsSupportedFpsRanges() {
        val previewUseCase =
            createUseCase(CaptureType.PREVIEW, sessionType = SESSION_TYPE_HIGH_SPEED)
        val videoUseCase =
            createUseCase(
                CaptureType.VIDEO_CAPTURE,
                sessionType = SESSION_TYPE_HIGH_SPEED,
                customMaxFpsMap = mapOf(RESOLUTION_1080P to 240),
            )
        val useCasesOutputSizesMap =
            mapOf(
                previewUseCase to listOf(RESOLUTION_1080P),
                videoUseCase to listOf(RESOLUTION_1080P),
            )
        val useCaseExpectedResultMap =
            mapOf(previewUseCase to RESOLUTION_1080P, videoUseCase to RESOLUTION_1080P)
        val customHighSpeedSizeAndFpsMap =
            mapOf(
                RESOLUTION_1080P to listOf(Range.create(30, 240), Range.create(240, 240)),
                RESOLUTION_720P to
                    listOf(
                        Range.create(30, 120),
                        Range.create(120, 120),
                        Range.create(30, 240),
                        Range.create(240, 240),
                    ),
            )

        val result =
            getSuggestedSpecsAndVerifyForHighSpeed(
                useCaseExpectedResultMap,
                useCasesOutputSizesMap = useCasesOutputSizesMap,
                supportedHighSpeedSizeAndFpsMap = customHighSpeedSizeAndFpsMap,
                findSupportedFrameRateRanges = true,
            )

        assertThat(result.supportedFrameRateRanges).containsExactly(Range.create(240, 240))
    }

    @Test
    fun getSuggestedStreamSpec_highSpeedStrictFps_selectsSizeSupportingTargetFps() {
        val targetFrameRate = Range.create(120, 120)
        // High-speed frame rate is set via SessionConfig.frameRateRange, which requires strict fps.
        val previewUseCase =
            createUseCase(
                CaptureType.PREVIEW,
                sessionType = SESSION_TYPE_HIGH_SPEED,
                targetFrameRate = targetFrameRate,
                isStrictFpsRequired = true,
            )
        val videoUseCase =
            createUseCase(
                CaptureType.VIDEO_CAPTURE,
                sessionType = SESSION_TYPE_HIGH_SPEED,
                targetFrameRate = targetFrameRate,
                isStrictFpsRequired = true,
            )
        val useCasesOutputSizesMap =
            mapOf(
                previewUseCase to listOf(RESOLUTION_1080P, RESOLUTION_720P),
                videoUseCase to listOf(RESOLUTION_1080P, RESOLUTION_720P),
            )
        // 1080p only supports 240fps, while 720p supports 120fps and 240fps.
        // Requesting 120fps should select 720p.
        val customHighSpeedSizeAndFpsMap =
            mapOf(
                RESOLUTION_1080P to listOf(Range.create(30, 240), Range.create(240, 240)),
                RESOLUTION_720P to
                    listOf(
                        Range.create(30, 120),
                        Range.create(120, 120),
                        Range.create(30, 240),
                        Range.create(240, 240),
                    ),
            )
        val useCaseExpectedResultMap =
            mapOf(previewUseCase to RESOLUTION_720P, videoUseCase to RESOLUTION_720P)

        getSuggestedSpecsAndVerifyForHighSpeed(
            useCaseExpectedResultMap,
            useCasesOutputSizesMap = useCasesOutputSizesMap,
            supportedHighSpeedSizeAndFpsMap = customHighSpeedSizeAndFpsMap,
            compareExpectedFps = targetFrameRate,
        )
    }

    @Test
    fun filterSupportedSizes_notFeatureComboInvocation_withoutTargetFpsRange_filtersCorrectly() {
        // Arrange
        val useCaseConfig = createUseCase(CaptureType.IMAGE_CAPTURE).currentConfig
        val supportedSurfaceCombination = createSupportedSurfaceCombinationWithSetup()
        val useCaseConfigToSizesMap =
            mapOf(
                useCaseConfig to
                    listOf(
                        maximumSize, // maps to MAX size with max FPS of 20
                        recordSize, // maps to RECORD size with max FPS of 25
                        S1440P_16_9.relatedFixedSize!!, // maps to RECORD size with max FPS of 30
                        S1440P_4_3.relatedFixedSize!!, // maps to RECORD size with max FPS of 30
                        previewSize, // maps to PREVIEW size with max FPS of 45
                        S720P_16_9.relatedFixedSize!!, // maps to PREVIEW size with max FPS of 45
                    )
            )

        // Act
        val filteredSizes =
            supportedSurfaceCombination.filterSupportedSizes(
                useCaseConfigToSizesMap,
                createFeatureSettings(),
            )

        // Assert: Sizes mapping to same ConfigSize pairs are filtered out
        assertThat(filteredSizes.getValue(useCaseConfig))
            .containsExactly(maximumSize, recordSize, previewSize)
            .inOrder()
    }

    @Test
    fun filterSupportedSizes_notFeatureComboInvocation_withTargetFpsRange_filtersCorrectly() {
        // Arrange
        val useCaseConfig = createUseCase(CaptureType.IMAGE_CAPTURE).currentConfig
        val supportedSurfaceCombination = createSupportedSurfaceCombinationWithSetup()
        val useCaseConfigToSizesMap =
            mapOf(
                useCaseConfig to
                    listOf(
                        maximumSize, // maps to MAX size with max FPS of 20
                        recordSize, // maps to RECORD size with max FPS of 25
                        S1440P_16_9.relatedFixedSize!!, // maps to RECORD size with max FPS of 30
                        S1440P_4_3.relatedFixedSize!!, // maps to RECORD size with max FPS of 30
                        previewSize, // maps to PREVIEW size with max FPS of 45
                        S720P_16_9.relatedFixedSize!!, // maps to PREVIEW size with max FPS of 45
                    )
            )

        // Act
        val filteredSizes =
            supportedSurfaceCombination.filterSupportedSizes(
                useCaseConfigToSizesMap,
                createFeatureSettings(targetFpsRange = Range(30, 30)),
            )

        // Assert: Sizes mapping to same (ConfigSize, FPS) pairs are filtered out
        assertThat(filteredSizes.getValue(useCaseConfig))
            .containsExactly(maximumSize, recordSize, S1440P_16_9.relatedFixedSize, previewSize)
            .inOrder()
    }

    @Test
    fun filterSupportedSizes_featureComboInvocationButFcqNotRequired_filtersCorrectly() {
        // Arrange
        val useCaseConfig = createUseCase(CaptureType.IMAGE_CAPTURE).currentConfig
        val supportedSurfaceCombination = createSupportedSurfaceCombinationWithSetup()
        val useCaseConfigToSizesMap =
            mapOf(
                useCaseConfig to
                    listOf(
                        maximumSize, // maps to MAX size with max FPS of 20
                        recordSize, // maps to UHD size with max FPS of 25
                        S1440P_16_9.relatedFixedSize!!, // maps to 1440P_16_9 size with 30 max FPS
                        S1440P_4_3.relatedFixedSize!!, // ConfigSize.NOT_SUPPORT, not in src table
                        previewSize, // maps to 720P_16_9 size with max FPS of 45
                        S720P_16_9.relatedFixedSize!!, // maps to 720P_16_9 size with 45 max FPS
                    )
            )

        // Act
        val filteredSizes =
            supportedSurfaceCombination.filterSupportedSizes(
                useCaseConfigToSizesMap,
                createFeatureSettings(
                    isFeatureComboInvocation = true,
                    requiresFeatureComboQuery = false,
                ),
            )

        // Assert: Unsupported sizes are filtered out. Since the capture session tables are used in
        // this test, not FCQ table, S1440P_16_9 is transformed to ConfigSize#RECORD and thus
        // filtered out.
        assertThat(filteredSizes.getValue(useCaseConfig))
            .containsExactly(maximumSize, recordSize, previewSize)
            .inOrder()
    }

    @Test
    fun filterSupportedSizes_featureComboInvocationAndFcqRequired_filtersCorrectly() {
        // Arrange
        val useCaseConfig = createUseCase(CaptureType.IMAGE_CAPTURE).currentConfig
        val supportedSurfaceCombination = createSupportedSurfaceCombinationWithSetup()
        val useCaseConfigToSizesMap =
            mapOf(
                useCaseConfig to
                    listOf(
                        maximumSize, // maps to MAX size with max FPS of 20
                        recordSize, // maps to UHD size with max FPS of 25
                        S1440P_16_9.relatedFixedSize!!, // maps to 1440P_16_9 size with 30 max FPS
                        S1440P_4_3.relatedFixedSize!!, // ConfigSize.NOT_SUPPORT, not in src table
                        previewSize, // maps to 720P_16_9 size with max FPS of 45
                        S720P_16_9.relatedFixedSize!!, // maps to 720P_16_9 size with 45 max FPS
                    )
            )

        // Act
        val filteredSizes =
            supportedSurfaceCombination.filterSupportedSizes(
                useCaseConfigToSizesMap,
                createFeatureSettings(
                    isFeatureComboInvocation = true,
                    requiresFeatureComboQuery = true,
                ),
            )

        // Assert: Unsupported sizes are filtered out. Since the FCQ table is used in this test, not
        // the capture session tables, S1440P_16_9 is transformed to a distinct ConfigSize and thus
        // not filtered out.
        assertThat(filteredSizes.getValue(useCaseConfig))
            .containsExactly(maximumSize, recordSize, S1440P_16_9.relatedFixedSize, previewSize)
            .inOrder()
    }

    @Test
    fun filterSupportedSizes_featureComboQueryRequired_withTargetFpsRange_filtersCorrectly() {
        // Arrange
        val useCaseConfig = createUseCase(CaptureType.IMAGE_CAPTURE).currentConfig
        val supportedSurfaceCombination = createSupportedSurfaceCombinationWithSetup()
        val useCaseConfigToSizesMap =
            mapOf(
                useCaseConfig to
                    listOf(
                        maximumSize, // maps to MAX size with max FPS of 20
                        recordSize, // maps to UHD size with max FPS of 25
                        S1440P_16_9.relatedFixedSize!!, // maps to 1440P_16_9 size with 30 max FPS
                        S1440P_4_3.relatedFixedSize!!, // ConfigSize.NOT_SUPPORT, not in src table
                        previewSize, // maps to 720P_16_9 size with max FPS of 45
                        S720P_16_9.relatedFixedSize!!, // maps to 720P_16_9 size with 45 max FPS
                    )
            )

        // Act
        val filteredSizes =
            supportedSurfaceCombination.filterSupportedSizes(
                useCaseConfigToSizesMap,
                createFeatureSettings(
                    isFeatureComboInvocation = true,
                    requiresFeatureComboQuery = true,
                    targetFpsRange = Range(22, 30),
                ),
            )

        // Assert: Unsupported sizes are filtered out, e.g. recordSize is filtered out since it
        // doesn't have a high enough max FPS.
        assertThat(filteredSizes.getValue(useCaseConfig))
            .containsExactly(S1440P_16_9.relatedFixedSize, S720P_16_9.relatedFixedSize)
            .inOrder()
    }

    @Test
    fun filterSupportedSizes_withHighSpeed_retainAllSizes() {
        // Arrange: Initialize preview and video capture config
        val previewConfig = createUseCase(CaptureType.PREVIEW).currentConfig
        val videoConfig = createUseCase(CaptureType.VIDEO_CAPTURE).currentConfig
        val supportedSurfaceCombination = createSupportedSurfaceCombinationWithSetup()

        val size720p = Size(1280, 720) // PREVIEW category
        val size960x720 = Size(960, 720) // PREVIEW category

        // Preview gets a scrambled order (smaller first, simulating aspect ratio preference)
        val previewList = listOf(size960x720, size720p)
        // Video capture gets strict area descending order (larger first)
        val videoList = listOf(size720p, size960x720)

        val useCaseConfigToSizesMap = mapOf(previewConfig to previewList, videoConfig to videoList)

        // Act: Execute filtering in high speed mode
        val filteredSizesMap =
            supportedSurfaceCombination.filterSupportedSizes(
                useCaseConfigToSizesMap,
                SupportedSurfaceCombination.FeatureSettings(
                    CameraMode.DEFAULT,
                    DynamicRange.BIT_DEPTH_8_BIT,
                    isHighSpeedOn = true,
                ),
            )

        // Assert: In high speed mode, filtering is bypassed.
        val filteredPreview = filteredSizesMap.getValue(previewConfig)
        val filteredVideo = filteredSizesMap.getValue(videoConfig)

        assertThat(filteredPreview).containsExactlyElementsIn(previewList)
        assertThat(filteredVideo).containsExactlyElementsIn(videoList)
    }

    @Test
    fun checkSupported_featureComboQueryNotRequiredInSettings_featureCombinationQueryNotInvoked() {
        // Arrange: Setup resources with a FeatureCombinationQuery impl. tracking isSupported calls
        setupCamera()
        val latch = CountDownLatch(1)
        val supportedSurfaceCombination =
            SupportedSurfaceCombination(
                context,
                fakeCameraMetadata,
                mockEncoderProfilesAdapter,
                object : FeatureCombinationQuery {
                    override fun isSupported(sessionConfig: SessionConfig): Boolean {
                        latch.countDown()
                        return false
                    }
                },
            )
        val surfaceConfigList =
            GuaranteedConfigurationsUtil.QUERYABLE_VIC_FCQ_COMBINATIONS.first().surfaceConfigList

        // Act: Check for a FCQ SurfaceConfig combination
        supportedSurfaceCombination.checkSupported(
            createFeatureSettings(requiresFeatureComboQuery = false),
            surfaceConfigList,
        )

        // Assert: Waits a small time for latch update in isSupported call just in case any code
        // flow happens asynchronously in future
        assertThat(latch.await(100, TimeUnit.MILLISECONDS)).isFalse()
    }

    @Test
    fun checkSupported_featureComboQueryReportsUnsupported_fcqSurfaceCombinationUnsupported() {
        // Arrange: Setup resources with a FeatureCombinationQuery impl. that always returns false
        setupCamera()
        val supportedSurfaceCombination =
            SupportedSurfaceCombination(
                context,
                fakeCameraMetadata,
                mockEncoderProfilesAdapter,
                fakeFeatureCombinationQuery.apply { isSupported = false },
            )
        val surfaceConfigList =
            GuaranteedConfigurationsUtil.QUERYABLE_VIC_FCQ_COMBINATIONS.first().surfaceConfigList

        // Act & assert
        assertThat(
                supportedSurfaceCombination.checkSupported(
                    createFeatureSettings(requiresFeatureComboQuery = true),
                    surfaceConfigList,
                    surfaceConfigList.associateWith { DynamicRange.UNSPECIFIED },
                    surfaceConfigList.toUseCaseConfigs(),
                    (0 until surfaceConfigList.size).toList(),
                )
            )
            .isFalse()
    }

    @Config(minSdk = 35) // TODO: b/406372518 - Remove when supporting FCQ GMS queries
    @Test
    fun checkSupported_featureComboQueryReportsSupported_fcqSurfaceCombinationSupported() {
        // Arrange: Setup resources with a FeatureCombinationQuery impl. that always returns true
        setupCamera()
        val supportedSurfaceCombination =
            SupportedSurfaceCombination(
                context,
                fakeCameraMetadata,
                mockEncoderProfilesAdapter,
                fakeFeatureCombinationQuery.apply { isSupported = true },
            )
        val surfaceConfigList =
            GuaranteedConfigurationsUtil.QUERYABLE_VIC_FCQ_COMBINATIONS.first().surfaceConfigList

        // Act & assert
        assertThat(
                supportedSurfaceCombination.checkSupported(
                    createFeatureSettings(requiresFeatureComboQuery = true),
                    surfaceConfigList,
                    surfaceConfigList.associateWith { DynamicRange.UNSPECIFIED },
                    surfaceConfigList.toUseCaseConfigs(),
                    (0 until surfaceConfigList.size).toList(),
                )
            )
            .isTrue()
    }

    @Config(minSdk = 36)
    @Test
    fun checkSupported_hlg10UhdWithVideoStabilizationOnS26_unsupportedEvenIfFcqReportsSupported() {
        setS26Device()

        assertThat(checkHlg10WithVideoStabilizationSupported(ConfigSize.UHD)).isFalse()
    }

    @Config(minSdk = 36)
    @Test
    fun checkSupported_hlg10S1440pWithVideoStabilizationOnS26_supported() {
        setS26Device()

        assertThat(checkHlg10WithVideoStabilizationSupported(ConfigSize.S1440P_16_9)).isTrue()
    }

    @Config(minSdk = 36)
    @Test
    fun checkSupported_sdrUhdWithVideoStabilizationOnS26_supported() {
        setS26Device()

        assertThat(
                checkHlg10WithVideoStabilizationSupported(
                    ConfigSize.UHD,
                    dynamicRange = DynamicRange.SDR,
                )
            )
            .isTrue()
    }

    @Config(minSdk = 36)
    @Test
    fun checkSupported_hlg10UhdWithoutVideoStabilizationOnS26_supported() {
        setS26Device()

        assertThat(
                checkHlg10WithVideoStabilizationSupported(
                    ConfigSize.UHD,
                    videoStabilization = VideoStabilization.UNSPECIFIED,
                )
            )
            .isTrue()
    }

    @Config(minSdk = 36)
    @Test
    fun checkSupported_hlg10UhdWithVideoStabilizationOnUnaffectedDevice_supported() {
        // Galaxy Z Fold8, not affected.
        ShadowBuild.setBrand("samsung")
        ShadowBuild.setManufacturer("samsung")
        ShadowBuild.setDevice("h8q")

        assertThat(checkHlg10WithVideoStabilizationSupported(ConfigSize.UHD)).isTrue()
    }

    private fun setS26Device() {
        ShadowBuild.setBrand("samsung")
        ShadowBuild.setManufacturer("samsung")
        ShadowBuild.setDevice("m1q")
    }

    private fun checkHlg10WithVideoStabilizationSupported(
        videoConfigSize: ConfigSize,
        dynamicRange: DynamicRange = HLG_10_BIT,
        videoStabilization: VideoStabilization = VideoStabilization.ON,
    ): Boolean {
        setupCamera(sessionConfigQueryVersion = Build.VERSION_CODES.BAKLAVA)
        val supportedSurfaceCombination =
            SupportedSurfaceCombination(
                context,
                fakeCameraMetadata,
                mockEncoderProfilesAdapter,
                fakeFeatureCombinationQuery.apply { isSupported = true },
            )
        val surfaceConfigList =
            listOf(
                SurfaceConfig.create(ConfigType.PRIV, ConfigSize.S1080P_16_9),
                SurfaceConfig.create(ConfigType.PRIV, videoConfigSize),
            )

        return supportedSurfaceCombination.checkSupported(
            createFeatureSettings(
                requiresFeatureComboQuery = true,
                videoStabilization = videoStabilization,
            ),
            surfaceConfigList,
            surfaceConfigList.associateWith { dynamicRange },
            surfaceConfigList.toUseCaseConfigs(),
            (0 until surfaceConfigList.size).toList(),
        )
    }

    @Config(sdk = [Config.TARGET_SDK])
    @Test
    fun checkSupported_hlg10UhdWithUnmappedRawAndVideoStab_rejectedOnS26() {
        setupCamera(
            hardwareLevel = CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_3,
            capabilities =
                intArrayOf(
                    CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_RAW,
                    CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_ULTRA_HIGH_RESOLUTION_SENSOR,
                ),
            supportedFormats = intArrayOf(PRIVATE, ImageFormat.YUV_420_888, JPEG),
            maximumResolutionSupportedSizes = maximumResolutionSupportedSizes,
            maximumResolutionHighResolutionSupportedSizes =
                maximumResolutionHighResolutionSupportedSizes,
        )
        val rawUltraMaxConfig = SurfaceConfig.create(ConfigType.RAW, ConfigSize.ULTRA_MAXIMUM)
        val rawMaxConfig = SurfaceConfig.create(ConfigType.RAW, ConfigSize.MAXIMUM)
        val privPreviewConfig = SurfaceConfig.create(ConfigType.PRIV, ConfigSize.PREVIEW)
        val privVgaConfig = SurfaceConfig.create(ConfigType.PRIV, ConfigSize.VGA)
        val privUhdRecordConfig = SurfaceConfig.create(ConfigType.PRIV, ConfigSize.RECORD)
        val yuvUhdRecordConfig = SurfaceConfig.create(ConfigType.YUV, ConfigSize.RECORD)
        val privRecordConfigList = listOf(rawUltraMaxConfig, privPreviewConfig, privUhdRecordConfig)
        val privRecordDynamicRanges =
            mapOf(
                rawUltraMaxConfig to DynamicRange.SDR,
                privPreviewConfig to DynamicRange.SDR,
                privUhdRecordConfig to HLG_10_BIT,
            )
        val ultraHighResFeatureSettings =
            SupportedSurfaceCombination.FeatureSettings(
                ULTRA_HIGH_RESOLUTION_CAMERA,
                DynamicRange.BIT_DEPTH_8_BIT,
                videoStabilization = VideoStabilization.ON,
            )

        // Galaxy Z Fold8 (unaffected): ULTRA_HIGH_RESOLUTION table supports RAW + PRIV without
        // quirk rejection.
        ShadowBuild.setBrand("samsung")
        ShadowBuild.setManufacturer("samsung")
        ShadowBuild.setDevice("h8q")
        val unaffectedCombination =
            SupportedSurfaceCombination(
                context,
                fakeCameraMetadata,
                mockEncoderProfilesAdapter,
                NO_OP_FEATURE_COMBINATION_QUERY,
            )
        assertThat(
                unaffectedCombination.checkSupported(
                    ultraHighResFeatureSettings,
                    privRecordConfigList,
                    privRecordDynamicRanges,
                )
            )
            .isTrue()

        // Galaxy S26 (affected): unmapped RAW (SDR, resolution not queried) neither throws NPE nor
        // masks PRIV HLG10 UHD rejection when evaluating subsequent streams.
        setS26Device()
        val s26Combination =
            SupportedSurfaceCombination(
                context,
                fakeCameraMetadata,
                mockEncoderProfilesAdapter,
                NO_OP_FEATURE_COMBINATION_QUERY,
            )
        assertThat(
                s26Combination.checkSupported(
                    ultraHighResFeatureSettings,
                    privRecordConfigList,
                    privRecordDynamicRanges,
                )
            )
            .isFalse()

        // Conversely, ConfigType.YUV (YUV_420_888) normalizes to SDR at the HAL and is not falsely
        // rejected on Galaxy S26.
        val yuvSurfaceConfigList =
            listOf(rawMaxConfig, privPreviewConfig, privVgaConfig, yuvUhdRecordConfig)
        val yuvDynamicRanges =
            mapOf(
                rawMaxConfig to DynamicRange.SDR,
                privPreviewConfig to DynamicRange.SDR,
                privVgaConfig to DynamicRange.SDR,
                yuvUhdRecordConfig to HLG_10_BIT,
            )
        val defaultFeatureSettings =
            SupportedSurfaceCombination.FeatureSettings(
                CameraMode.DEFAULT,
                DynamicRange.BIT_DEPTH_8_BIT,
                videoStabilization = VideoStabilization.ON,
            )
        assertThat(
                s26Combination.checkSupported(
                    defaultFeatureSettings,
                    yuvSurfaceConfigList,
                    yuvDynamicRanges,
                )
            )
            .isTrue()
    }

    @Config(minSdk = 35)
    @Test
    fun checkSupported_hlg10FhdVideoStabWithJpegrMaximumOnS26_supported() {
        setupCamera(
            capabilities = intArrayOf(REQUEST_AVAILABLE_CAPABILITIES_DYNAMIC_RANGE_TEN_BIT),
            dynamicRangeProfiles = HLG10_CONSTRAINED,
            supportedFormats = intArrayOf(PRIVATE, JPEG, JPEG_R),
            sessionConfigQueryVersion = Build.VERSION_CODES.BAKLAVA,
        )
        setS26Device()
        val s26Combination =
            SupportedSurfaceCombination(
                context,
                fakeCameraMetadata,
                mockEncoderProfilesAdapter,
                NO_OP_FEATURE_COMBINATION_QUERY,
            )
        val previewFhd = SurfaceConfig.create(ConfigType.PRIV, ConfigSize.PREVIEW)
        val jpegrMax = SurfaceConfig.create(ConfigType.JPEG_R, ConfigSize.MAXIMUM)
        val supportedSurfaceConfigs = listOf(previewFhd, jpegrMax)
        val dynamicRanges =
            mapOf(
                previewFhd to HLG_10_BIT,
                jpegrMax to HLG_10_BIT,
            )

        assertThat(
                s26Combination.checkSupported(
                    SupportedSurfaceCombination.FeatureSettings(
                        CameraMode.DEFAULT,
                        DynamicRange.BIT_DEPTH_10_BIT,
                        isUltraHdrOn = true,
                        videoStabilization = VideoStabilization.ON,
                    ),
                    supportedSurfaceConfigs,
                    dynamicRanges,
                    supportedSurfaceConfigs.toUseCaseConfigs(),
                    (0 until supportedSurfaceConfigs.size).toList(),
                )
            )
            .isTrue()

        // Negative control: UHD HLG10 PRIV stream still rejected with VideoStabilization.ON on S26.
        val s26FcqCombination =
            SupportedSurfaceCombination(
                context,
                fakeCameraMetadata,
                mockEncoderProfilesAdapter,
                fakeFeatureCombinationQuery.apply { isSupported = true },
            )
        val previewUhd = SurfaceConfig.create(ConfigType.PRIV, ConfigSize.S1080P_16_9)
        val videoUhd = SurfaceConfig.create(ConfigType.PRIV, ConfigSize.UHD)
        val uhdSurfaceConfigs = listOf(previewUhd, videoUhd)
        assertThat(
                s26FcqCombination.checkSupported(
                    SupportedSurfaceCombination.FeatureSettings(
                        CameraMode.DEFAULT,
                        DynamicRange.BIT_DEPTH_10_BIT,
                        requiresFeatureComboQuery = true,
                        videoStabilization = VideoStabilization.ON,
                    ),
                    uhdSurfaceConfigs,
                    mapOf(
                        previewUhd to HLG_10_BIT,
                        videoUhd to HLG_10_BIT,
                    ),
                    uhdSurfaceConfigs.toUseCaseConfigs(),
                    (0 until uhdSurfaceConfigs.size).toList(),
                )
            )
            .isFalse()
    }

    @Test
    fun checkSupported_nonQueryableSurfaceConfig_featureCombinationQueryNotInvoked() {
        // Arrange: Setup resources with a FeatureCombinationQuery impl. tracking isSupported calls
        setupCamera()
        val latch = CountDownLatch(1)
        val supportedSurfaceCombination =
            SupportedSurfaceCombination(
                context,
                fakeCameraMetadata,
                mockEncoderProfilesAdapter,
                object : FeatureCombinationQuery {
                    override fun isSupported(sessionConfig: SessionConfig): Boolean {
                        latch.countDown()
                        return false
                    }
                },
            )

        val surfaceConfigList =
            listOf(
                SurfaceConfig.create(ConfigType.YUV, ConfigSize.UHD),
                SurfaceConfig.create(ConfigType.YUV, ConfigSize.UHD),
                SurfaceConfig.create(ConfigType.YUV, ConfigSize.UHD),
            )

        // Act: Check for a FCQ SurfaceConfig combination
        supportedSurfaceCombination.checkSupported(
            createFeatureSettings(requiresFeatureComboQuery = true),
            surfaceConfigList,
            surfaceConfigList.associateWith { DynamicRange.UNSPECIFIED },
            surfaceConfigList.toUseCaseConfigs(),
            (0 until surfaceConfigList.size).toList(),
        )

        // Assert: Waits a small time for latch update in isSupported call just in case any code
        // flow happens asynchronously in future
        assertThat(latch.await(100, TimeUnit.MILLISECONDS)).isFalse()
    }

    @Test
    fun checkSupported_returnsFalseForVicFcqStreamCombo_whenSessionConfigQueryVersionIsUdc() {
        // Arrange: Setup resources with a FeatureCombinationQuery impl. always returning true
        setupCamera(sessionConfigQueryVersion = Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
        val supportedSurfaceCombination =
            SupportedSurfaceCombination(
                context,
                fakeCameraMetadata,
                mockEncoderProfilesAdapter,
                fakeFeatureCombinationQuery.apply { isSupported = true },
            )
        val surfaceConfigList =
            GuaranteedConfigurationsUtil.QUERYABLE_VIC_FCQ_COMBINATIONS.first().surfaceConfigList

        // Act & assert
        assertThat(
                supportedSurfaceCombination.checkSupported(
                    createFeatureSettings(requiresFeatureComboQuery = true),
                    surfaceConfigList,
                    surfaceConfigList.associateWith { DynamicRange.UNSPECIFIED },
                    surfaceConfigList.toUseCaseConfigs(),
                    (0 until surfaceConfigList.size).toList(),
                )
            )
            .isFalse()
    }

    @Test
    fun checkSupported_returnsFalseForBaklavaFcqStreamCombo_whenSessionConfigQueryVersionIsVic() {
        // Arrange: Setup resources with a FeatureCombinationQuery impl. always returning true
        setupCamera(sessionConfigQueryVersion = Build.VERSION_CODES.VANILLA_ICE_CREAM)
        val supportedSurfaceCombination =
            SupportedSurfaceCombination(
                context,
                fakeCameraMetadata,
                mockEncoderProfilesAdapter,
                fakeFeatureCombinationQuery.apply { isSupported = true },
            )
        val surfaceConfigList =
            GuaranteedConfigurationsUtil.QUERYABLE_BAKLAVA_FCQ_COMBINATIONS.first()
                .surfaceConfigList

        // Act & assert: Baklava configs should not be supported
        assertThat(
                supportedSurfaceCombination.checkSupported(
                    createFeatureSettings(requiresFeatureComboQuery = true),
                    surfaceConfigList,
                    surfaceConfigList.associateWith { DynamicRange.UNSPECIFIED },
                    surfaceConfigList.toUseCaseConfigs(),
                    (0 until surfaceConfigList.size).toList(),
                )
            )
            .isFalse()
    }

    @Config(minSdk = 35) // TODO: b/406372518 - Remove when supporting FCQ GMS queries
    @Test
    fun checkSupported_returnsTrueForBaklavaFcqStreamCombo_whenQueryVersionIsBaklava() {
        // Arrange: Setup resources with a FeatureCombinationQuery impl. always returning true
        setupCamera(sessionConfigQueryVersion = Build.VERSION_CODES.BAKLAVA)
        val supportedSurfaceCombination =
            SupportedSurfaceCombination(
                context,
                fakeCameraMetadata,
                mockEncoderProfilesAdapter,
                fakeFeatureCombinationQuery.apply { isSupported = true },
            )
        val surfaceConfigList =
            GuaranteedConfigurationsUtil.QUERYABLE_BAKLAVA_FCQ_COMBINATIONS.first()
                .surfaceConfigList

        // Act & assert
        assertThat(
                supportedSurfaceCombination.checkSupported(
                    createFeatureSettings(requiresFeatureComboQuery = true),
                    surfaceConfigList,
                    surfaceConfigList.associateWith { DynamicRange.UNSPECIFIED },
                    surfaceConfigList.toUseCaseConfigs(),
                    (0 until surfaceConfigList.size).toList(),
                )
            )
            .isTrue()
    }

    @Test
    fun checkSupported_returnsFalseForBaklavaFcqStreamCombo_whenPreviewStabilizationIsOn() {
        // Arrange: Setup resources with a FeatureCombinationQuery impl. always returning true
        setupCamera(sessionConfigQueryVersion = Build.VERSION_CODES.BAKLAVA)
        val supportedSurfaceCombination =
            SupportedSurfaceCombination(
                context,
                fakeCameraMetadata,
                mockEncoderProfilesAdapter,
                fakeFeatureCombinationQuery.apply { isSupported = true },
            )
        val surfaceConfigList =
            GuaranteedConfigurationsUtil.QUERYABLE_BAKLAVA_FCQ_COMBINATIONS.first()
                .surfaceConfigList

        // Act & assert
        assertThat(
                supportedSurfaceCombination.checkSupported(
                    createFeatureSettings(
                        requiresFeatureComboQuery = true,
                        videoStabilization = VideoStabilization.PREVIEW,
                    ),
                    surfaceConfigList,
                    surfaceConfigList.associateWith { DynamicRange.UNSPECIFIED },
                    surfaceConfigList.toUseCaseConfigs(),
                    (0 until surfaceConfigList.size).toList(),
                )
            )
            .isFalse()
    }

    @Config(minSdk = 35) // TODO: b/406372518 - Remove when supporting FCQ GMS queries
    @Test
    fun getSuggestedStreamSpecs_fcqInvokedWithCorrectParameters_forPreviewStabilization() {
        val previewUseCase = createUseCase(CaptureType.PREVIEW)
        val imageCaptureUseCase = createUseCase(CaptureType.IMAGE_CAPTURE)

        verifySuggestedStreamSpecsFcqParameters(
            useCases = listOf(previewUseCase, imageCaptureUseCase),
            videoStabilization = VideoStabilization.PREVIEW,
        ) { sessionConfig ->
            assertThat(sessionConfig.repeatingCaptureConfig.previewStabilizationMode)
                .isEqualTo(StabilizationMode.ON)
        }
    }

    @Config(minSdk = 35) // TODO: b/406372518 - Remove when supporting FCQ GMS queries
    @Test
    fun getSuggestedStreamSpecs_fcqInvokedWithCorrectParameters_forVideoStabilization() {
        val previewUseCase = createUseCase(CaptureType.PREVIEW)
        val videoCaptureUseCase = createUseCase(CaptureType.VIDEO_CAPTURE)

        verifySuggestedStreamSpecsFcqParameters(
            useCases = listOf(previewUseCase, videoCaptureUseCase),
            videoStabilization = VideoStabilization.ON,
            sessionConfigQueryVersion = Build.VERSION_CODES.BAKLAVA,
        ) { sessionConfig ->
            assertThat(sessionConfig.repeatingCaptureConfig.videoStabilizationMode)
                .isEqualTo(StabilizationMode.ON)
        }
    }

    @Config(minSdk = 35) // TODO: b/406372518 - Remove when supporting FCQ GMS queries
    @Test
    fun getSuggestedStreamSpecs_fcqInvokedWithCorrectParameters_forUltraHdr() {
        val previewUseCase = createUseCase(CaptureType.PREVIEW)
        val imageCaptureUseCase = createUseCase(CaptureType.IMAGE_CAPTURE, imageFormat = JPEG_R)

        verifySuggestedStreamSpecsFcqParameters(
            useCases = listOf(previewUseCase, imageCaptureUseCase),
            imageCaptureFormat = JPEG_R,
        )
    }

    @Config(minSdk = 35) // TODO: b/406372518 - Remove when supporting FCQ GMS queries
    @Test
    fun getSuggestedStreamSpecs_fcqInvokedWithCorrectParameters_forHlg10() {
        val previewUseCase = createUseCase(CaptureType.PREVIEW, dynamicRange = HLG_10_BIT)
        val imageCaptureUseCase = createUseCase(CaptureType.IMAGE_CAPTURE)

        verifySuggestedStreamSpecsFcqParameters(
            useCases = listOf(previewUseCase, imageCaptureUseCase),
            dynamicRangeProfiles = HLG10_CONSTRAINED,
            capabilities = intArrayOf(REQUEST_AVAILABLE_CAPABILITIES_DYNAMIC_RANGE_TEN_BIT),
        )
    }

    @Config(minSdk = 35) // TODO: b/406372518 - Remove when supporting FCQ GMS queries
    @Test
    fun getSuggestedStreamSpecs_fcqInvokedWithSdrOnJpegr_forUltraHdrAndHlg10() {
        val previewUseCase = createUseCase(CaptureType.PREVIEW, dynamicRange = HLG_10_BIT)
        val imageCaptureUseCase = createUseCase(CaptureType.IMAGE_CAPTURE, imageFormat = JPEG_R)

        verifySuggestedStreamSpecsFcqParameters(
            useCases = listOf(previewUseCase, imageCaptureUseCase),
            dynamicRangeProfiles = HLG10_CONSTRAINED,
            capabilities = intArrayOf(REQUEST_AVAILABLE_CAPABILITIES_DYNAMIC_RANGE_TEN_BIT),
            imageCaptureFormat = JPEG_R,
        )
    }

    @Config(minSdk = 35) // TODO: b/406372518 - Remove when supporting FCQ GMS queries
    @Test
    fun getSuggestedStreamSpecs_fcqInvokedWithCorrectParameters_for60Fps() {
        val previewUseCase = createUseCase(CaptureType.PREVIEW, targetFrameRate = Range(60, 60))
        val imageCaptureUseCase = createUseCase(CaptureType.IMAGE_CAPTURE)

        verifySuggestedStreamSpecsFcqParameters(
            useCases = listOf(previewUseCase, imageCaptureUseCase),
            maxFpsBySizeMap =
                mapOf(RESOLUTION_1080P to 60, RESOLUTION_1440P_16_9 to 60, RESOLUTION_UHD to 60),
        ) { sessionConfig ->
            assertThat(sessionConfig.expectedFrameRateRange).isEqualTo(Range(60, 60))
        }
    }

    /**
     * Helper function to run a Feature Combination Query (FCQ) test scenario and verify the
     * parameters passed to the [FeatureCombinationQuery] implementation.
     *
     * This function sets up the necessary environment for an FCQ test, including creating default
     * output sizes for the provided use cases, invoking the
     * [SupportedSurfaceCombination.getSuggestedStreamSpecifications] method, and then asserting
     * that the [FeatureCombinationQuery] received the expected [SessionConfig] parameters.
     *
     * Specifically, it verifies the surface parameters (format, size, container class, and dynamic
     * range) of each output configuration. Additional custom assertions can be performed via the
     * [additionalVerification] lambda.
     *
     * @param useCases The list of [UseCase] objects to be used in the test.
     * @param videoStabilization The video stabilization mode.
     * @param dynamicRangeProfiles The [DynamicRangeProfiles] to be used for camera setup.
     * @param capabilities The camera capabilities to be used for camera setup.
     * @param maxFpsBySizeMap A map of [Size] to max FPS for camera setup.
     * @param sessionConfigQueryVersion The session configuration query version for camera setup.
     * @param imageCaptureFormat The expected image format for [ImageCapture] use cases.
     * @param additionalVerification An optional lambda function to perform additional assertions on
     *   the [SessionConfig] passed to the [FeatureCombinationQuery].
     */
    private fun verifySuggestedStreamSpecsFcqParameters(
        useCases: List<UseCase>,
        videoStabilization: VideoStabilization = VideoStabilization.UNSPECIFIED,
        dynamicRangeProfiles: DynamicRangeProfiles? = null,
        capabilities: IntArray? = null,
        maxFpsBySizeMap: Map<Size, Int> = emptyMap(),
        sessionConfigQueryVersion: Int = Build.VERSION_CODES.VANILLA_ICE_CREAM,
        imageCaptureFormat: Int = JPEG,
        additionalVerification: (SessionConfig) -> Unit = {},
    ) {
        val useCaseToSizesMap = mutableMapOf<UseCase, List<Size>>()
        val useCaseToExpectedSizeMap = mutableMapOf<UseCase, Size>()

        useCases.forEach {
            val defaultSize =
                when (it.currentConfig.captureType) {
                    CaptureType.PREVIEW -> RESOLUTION_1080P
                    CaptureType.IMAGE_CAPTURE -> RESOLUTION_1440P_16_9
                    CaptureType.VIDEO_CAPTURE -> RESOLUTION_1080P
                    else -> throw IllegalArgumentException("Unsupported CaptureType")
                }
            useCaseToSizesMap[it] = listOf(defaultSize)
            useCaseToExpectedSizeMap[it] = defaultSize
        }

        // Act
        getSuggestedSpecsAndVerify(
            useCaseToExpectedSizeMap,
            useCasesOutputSizesMap = useCaseToSizesMap,
            videoStabilization = videoStabilization,
            isFeatureComboInvocation = true,
            featureCombinationQuery = fakeFeatureCombinationQuery.apply { isSupported = true },
            dynamicRangeProfiles = dynamicRangeProfiles,
            capabilities = capabilities,
            maxFpsBySizeMap = maxFpsBySizeMap,
            sessionConfigQueryVersion = sessionConfigQueryVersion,
        )

        // Assert that correct params were passed to FeatureCombinationQuery
        fakeFeatureCombinationQuery.queriedConfigs.forEach { sessionConfig ->
            val expectedOutputConfigs = useCases.map {
                val dynamicRange =
                    if (
                        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                            dynamicRangeProfiles == HLG10_CONSTRAINED
                    ) {
                        HLG_10_BIT
                    } else {
                        SDR
                    }

                when (it.currentConfig.captureType) {
                    CaptureType.PREVIEW ->
                        listOf(
                            PRIVATE,
                            RESOLUTION_1080P,
                            UseCaseType.PREVIEW.surfaceClass,
                            dynamicRange,
                        )
                    CaptureType.IMAGE_CAPTURE ->
                        listOf(
                            imageCaptureFormat,
                            RESOLUTION_1440P_16_9,
                            UseCaseType.IMAGE_CAPTURE.surfaceClass,
                            SDR,
                        )
                    CaptureType.VIDEO_CAPTURE ->
                        listOf(
                            PRIVATE,
                            RESOLUTION_1080P,
                            UseCaseType.VIDEO_CAPTURE.surfaceClass,
                            dynamicRange,
                        )
                    else -> throw IllegalArgumentException("Unsupported CaptureType")
                }
            }
            assertThat(
                    sessionConfig.outputConfigs.map {
                        listOf(
                            it.surface.prescribedStreamFormat,
                            it.surface.prescribedSize,
                            it.surface.containerClass,
                            it.dynamicRange,
                        )
                    }
                )
                .containsExactlyElementsIn(expectedOutputConfigs)
            additionalVerification(sessionConfig)
        }
    }

    @Test
    fun getSuggestedStreamSpecs_hasManualSensor_skipsZeroMinFrameDurationStream() {
        val useCase = createUseCase(CaptureType.PREVIEW, targetFrameRate = Range<Int>(30, 30))
        val useCasesOutputSizesMap =
            mapOf(
                useCase to
                    listOf(
                        Size(1000, 1000), // MaxFps = 0
                        Size(1920, 1080), // MaxFps = 35
                    )
            )
        val useCaseExpectedResultMap = mutableMapOf(useCase to Size(1920, 1080))

        getSuggestedSpecsAndVerify(
            useCaseExpectedResultMap,
            useCasesOutputSizesMap = useCasesOutputSizesMap,
            capabilities = intArrayOf(REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR),
            hardwareLevel = CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL,
            compareExpectedFps = Range(30, 30),
        )
    }

    @Test
    fun getSuggestedStreamSpecs_noManualSensor_zeroMinFrameDurationIndicatesUnlimitedFps() {
        val useCase = createUseCase(CaptureType.PREVIEW, targetFrameRate = Range<Int>(30, 30))
        val useCasesOutputSizesMap =
            mapOf(
                useCase to
                    listOf(
                        Size(1000, 1000), // MaxFps = no limit
                        Size(1920, 1080), // MaxFps = 35
                    )
            )
        val useCaseExpectedResultMap = mutableMapOf(useCase to Size(1000, 1000))

        getSuggestedSpecsAndVerify(
            useCaseExpectedResultMap,
            useCasesOutputSizesMap = useCasesOutputSizesMap,
            hardwareLevel = CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL,
            compareExpectedFps = Range(30, 30),
        )
    }

    @Test
    fun getSuggestedStreamSpecs_canSelectMaxUpperBoundFps() {
        val useCase = createUseCase(CaptureType.PREVIEW, targetFrameRate = Range<Int>(15, 60))
        val useCaseExpectedResultMap = mutableMapOf(useCase to Size(800, 450))

        getSuggestedSpecsAndVerify(
            useCaseExpectedResultMap,
            hardwareLevel = CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL,
            compareExpectedFps = Range(15, 60),
            deviceFPSRanges =
                mutableListOf<Range<Int>>()
                    .apply {
                        addAll(defaultFpsRanges)
                        add(Range.create(15, 30))
                        add(Range.create(15, 60))
                    }
                    .toTypedArray(),
        )
    }

    @Test
    fun checkSupported_returnsFalseForVicFcqStreamCombo_whenVideoStabilizationIsOn() {
        // Arrange: Setup resources with a FeatureCombinationQuery impl. always returning true
        setupCamera(sessionConfigQueryVersion = Build.VERSION_CODES.VANILLA_ICE_CREAM)
        val supportedSurfaceCombination =
            SupportedSurfaceCombination(
                context,
                fakeCameraMetadata,
                mockEncoderProfilesAdapter,
                fakeFeatureCombinationQuery.apply { isSupported = true },
            )
        val surfaceConfigList =
            GuaranteedConfigurationsUtil.QUERYABLE_VIC_FCQ_COMBINATIONS.first().surfaceConfigList

        // Act & assert
        assertThat(
                supportedSurfaceCombination.checkSupported(
                    createFeatureSettings(
                        requiresFeatureComboQuery = true,
                        videoStabilization = VideoStabilization.ON,
                    ),
                    surfaceConfigList,
                    surfaceConfigList.associateWith { DynamicRange.UNSPECIFIED },
                    surfaceConfigList.toUseCaseConfigs(),
                    (0 until surfaceConfigList.size).toList(),
                )
            )
            .isFalse()
    }

    @Config(minSdk = 35) // TODO: b/406372518 - Remove when supporting FCQ GMS queries
    @Test
    fun checkSupported_returnsTrueForBaklavaFcqStreamCombo_whenVideoStabilizationIsOn() {
        // Arrange: Setup resources with a FeatureCombinationQuery impl. always returning true
        setupCamera(sessionConfigQueryVersion = Build.VERSION_CODES.BAKLAVA)
        val supportedSurfaceCombination =
            SupportedSurfaceCombination(
                context,
                fakeCameraMetadata,
                mockEncoderProfilesAdapter,
                fakeFeatureCombinationQuery.apply { isSupported = true },
            )
        val surfaceConfigList =
            GuaranteedConfigurationsUtil.QUERYABLE_BAKLAVA_FCQ_COMBINATIONS.first()
                .surfaceConfigList

        // Act & assert
        assertThat(
                supportedSurfaceCombination.checkSupported(
                    createFeatureSettings(
                        requiresFeatureComboQuery = true,
                        videoStabilization = VideoStabilization.ON,
                    ),
                    surfaceConfigList,
                    surfaceConfigList.associateWith { DynamicRange.UNSPECIFIED },
                    surfaceConfigList.toUseCaseConfigs(),
                    (0 until surfaceConfigList.size).toList(),
                )
            )
            .isTrue()
    }

    @Test
    @Config(minSdk = Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    fun getSuggestedStreamSpecifications_stampsSessionColorSpaceOnAllStreamSpecs() {
        val profiles =
            android.hardware.camera2.params.ColorSpaceProfiles(
                longArrayOf(
                    android.graphics.ColorSpace.Named.DISPLAY_P3.ordinal.toLong(),
                    PRIVATE.toLong(),
                    DynamicRangeProfiles.STANDARD,
                    android.graphics.ColorSpace.Named.DISPLAY_P3.ordinal.toLong(),
                    JPEG.toLong(),
                    DynamicRangeProfiles.STANDARD,
                )
            )
        setupCamera(
            hardwareLevel = CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL,
            capabilities =
                intArrayOf(CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_COLOR_SPACE_PROFILES),
            colorSpaceProfiles = profiles,
        )
        val supportedSurfaceCombination =
            SupportedSurfaceCombination(
                context,
                fakeCameraMetadata,
                mockEncoderProfilesAdapter,
                NO_OP_FEATURE_COMBINATION_QUERY,
            )

        val previewConfig =
            FakeUseCaseConfig.Builder(CaptureType.PREVIEW, PRIVATE)
                .apply {
                    mutableConfig.insertOption(
                        UseCaseConfig.OPTION_COLOR_SPACE,
                        androidx.camera.core.ColorSpace.DISPLAY_P3,
                    )
                }
                .useCaseConfig
        val imageCaptureConfig =
            FakeUseCaseConfig.Builder(CaptureType.IMAGE_CAPTURE, JPEG).useCaseConfig

        val result =
            supportedSurfaceCombination.getSuggestedStreamSpecifications(
                CameraMode.DEFAULT,
                emptyList(),
                mapOf(
                    previewConfig to listOf(previewSize),
                    imageCaptureConfig to listOf(maximumSize),
                ),
                isFeatureComboInvocation = false,
                findSupportedFrameRateRanges = false,
            )

        assertThat(result.useCaseStreamSpecs[previewConfig]?.colorSpace)
            .isEqualTo(androidx.camera.core.ColorSpace.DISPLAY_P3)
        assertThat(result.useCaseStreamSpecs[imageCaptureConfig]?.colorSpace)
            .isEqualTo(androidx.camera.core.ColorSpace.DISPLAY_P3)
    }

    @Test
    @Config(minSdk = Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    fun getSuggestedStreamSpecifications_unsupportedColorSpaceProfile_throws() {
        val profiles =
            android.hardware.camera2.params.ColorSpaceProfiles(
                longArrayOf(
                    android.graphics.ColorSpace.Named.DISPLAY_P3.ordinal.toLong(),
                    PRIVATE.toLong(),
                    DynamicRangeProfiles.STANDARD,
                )
            )
        setupCamera(
            hardwareLevel = CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL,
            capabilities =
                intArrayOf(CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_COLOR_SPACE_PROFILES),
            colorSpaceProfiles = profiles,
        )
        val supportedSurfaceCombination =
            SupportedSurfaceCombination(
                context,
                fakeCameraMetadata,
                mockEncoderProfilesAdapter,
                NO_OP_FEATURE_COMBINATION_QUERY,
            )

        val previewConfig =
            FakeUseCaseConfig.Builder(CaptureType.PREVIEW, PRIVATE)
                .apply {
                    mutableConfig.insertOption(
                        UseCaseConfig.OPTION_COLOR_SPACE,
                        androidx.camera.core.ColorSpace.DISPLAY_P3,
                    )
                }
                .useCaseConfig
        val analysisConfig =
            FakeUseCaseConfig.Builder(CaptureType.IMAGE_ANALYSIS, ImageFormat.YUV_420_888)
                .useCaseConfig

        assertThrows(IllegalArgumentException::class.java) {
            supportedSurfaceCombination.getSuggestedStreamSpecifications(
                CameraMode.DEFAULT,
                emptyList(),
                mapOf(previewConfig to listOf(previewSize), analysisConfig to listOf(previewSize)),
                isFeatureComboInvocation = false,
                findSupportedFrameRateRanges = false,
            )
        }
    }

    @Test
    @Config(minSdk = Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    fun getSuggestedStreamSpecifications_standaloneJpegDisplayP3_respectsIsRepeatingStreamForced() {
        val jpegOnlyProfiles =
            android.hardware.camera2.params.ColorSpaceProfiles(
                longArrayOf(
                    android.graphics.ColorSpace.Named.DISPLAY_P3.ordinal.toLong(),
                    JPEG.toLong(),
                    DynamicRangeProfiles.STANDARD,
                )
            )
        setupCamera(
            hardwareLevel = CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL,
            capabilities =
                intArrayOf(CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_COLOR_SPACE_PROFILES),
            colorSpaceProfiles = jpegOnlyProfiles,
        )

        val imageCaptureConfig =
            FakeUseCaseConfig.Builder(CaptureType.IMAGE_CAPTURE, JPEG)
                .apply {
                    mutableConfig.insertOption(
                        UseCaseConfig.OPTION_COLOR_SPACE,
                        androidx.camera.core.ColorSpace.DISPLAY_P3,
                    )
                }
                .useCaseConfig

        val forcedCombination =
            SupportedSurfaceCombination(
                context,
                fakeCameraMetadata,
                mockEncoderProfilesAdapter,
                NO_OP_FEATURE_COMBINATION_QUERY,
                isRepeatingStreamForced = true,
            )
        assertThrows(IllegalArgumentException::class.java) {
            forcedCombination.getSuggestedStreamSpecifications(
                CameraMode.DEFAULT,
                emptyList(),
                mapOf(imageCaptureConfig to listOf(maximumSize)),
                isFeatureComboInvocation = false,
                findSupportedFrameRateRanges = false,
            )
        }

        val nonForcedCombination =
            SupportedSurfaceCombination(
                context,
                fakeCameraMetadata,
                mockEncoderProfilesAdapter,
                NO_OP_FEATURE_COMBINATION_QUERY,
                isRepeatingStreamForced = false,
            )
        val result =
            nonForcedCombination.getSuggestedStreamSpecifications(
                CameraMode.DEFAULT,
                emptyList(),
                mapOf(imageCaptureConfig to listOf(maximumSize)),
                isFeatureComboInvocation = false,
                findSupportedFrameRateRanges = false,
            )
        assertThat(result.useCaseStreamSpecs[imageCaptureConfig]?.colorSpace)
            .isEqualTo(androidx.camera.core.ColorSpace.DISPLAY_P3)
    }

    @Test
    @Config(minSdk = Build.VERSION_CODES.VANILLA_ICE_CREAM)
    fun getSuggestedStreamSpecifications_featureComboQuery_propagatesColorSpaceToSessionConfig() {
        val colorSpaceProfiles =
            android.hardware.camera2.params.ColorSpaceProfiles(
                longArrayOf(
                    android.graphics.ColorSpace.Named.DISPLAY_P3.ordinal.toLong(),
                    PRIVATE.toLong(),
                    DynamicRangeProfiles.STANDARD,
                    android.graphics.ColorSpace.Named.DISPLAY_P3.ordinal.toLong(),
                    JPEG.toLong(),
                    DynamicRangeProfiles.STANDARD,
                )
            )
        setupCamera(
            capabilities =
                intArrayOf(CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_COLOR_SPACE_PROFILES),
            maxFpsBySizeMap = mapOf(RESOLUTION_1080P to 60, RESOLUTION_1440P_16_9 to 60),
            sessionConfigQueryVersion = Build.VERSION_CODES.VANILLA_ICE_CREAM,
            colorSpaceProfiles = colorSpaceProfiles,
        )

        val previewConfig =
            FakeUseCaseConfig.Builder(
                    FakeUseCaseConfigFactory()
                        .getConfig(CaptureType.PREVIEW, ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY),
                    CaptureType.PREVIEW,
                    PRIVATE,
                )
                .apply {
                    mutableConfig.insertOption(
                        ImageInputConfig.OPTION_INPUT_DYNAMIC_RANGE,
                        DynamicRange.UNSPECIFIED,
                    )
                    mutableConfig.insertOption(
                        UseCaseConfig.OPTION_TARGET_FRAME_RATE,
                        Range(60, 60),
                    )
                    mutableConfig.insertOption(
                        UseCaseConfig.OPTION_COLOR_SPACE,
                        androidx.camera.core.ColorSpace.DISPLAY_P3,
                    )
                }
                .useCaseConfig
        val imageCaptureConfig =
            FakeUseCaseConfig.Builder(
                    FakeUseCaseConfigFactory()
                        .getConfig(
                            CaptureType.IMAGE_CAPTURE,
                            ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY,
                        ),
                    CaptureType.IMAGE_CAPTURE,
                    JPEG,
                )
                .apply {
                    mutableConfig.insertOption(
                        ImageInputConfig.OPTION_INPUT_DYNAMIC_RANGE,
                        DynamicRange.UNSPECIFIED,
                    )
                    mutableConfig.insertOption(
                        UseCaseConfig.OPTION_COLOR_SPACE,
                        androidx.camera.core.ColorSpace.DISPLAY_P3,
                    )
                }
                .useCaseConfig

        val recordingQuery = fakeFeatureCombinationQuery.apply { isSupported = true }
        val supportedSurfaceCombination =
            SupportedSurfaceCombination(
                context,
                fakeCameraMetadata,
                mockEncoderProfilesAdapter,
                recordingQuery,
            )

        supportedSurfaceCombination.getSuggestedStreamSpecifications(
            CameraMode.DEFAULT,
            emptyList(),
            mapOf(
                previewConfig to listOf(RESOLUTION_1080P),
                imageCaptureConfig to listOf(RESOLUTION_1440P_16_9),
            ),
            videoStabilization = VideoStabilization.PREVIEW,
            isFeatureComboInvocation = true,
            findSupportedFrameRateRanges = false,
        )

        assertThat(recordingQuery.queriedConfigs).isNotEmpty()
        recordingQuery.queriedConfigs.forEach { sessionConfig ->
            assertThat(sessionConfig.colorSpace)
                .isEqualTo(androidx.camera.core.ColorSpace.DISPLAY_P3)
        }
    }

    @Test
    fun getSuggestedStreamSpecifications_legacyQhdStreamSharingWithImageCapture_respectsFallback() {
        // Reproduce sm-j260mu: LEGACY camera with 4:3 sensor (2576x1932), qHD display (540x960 ->
        // PREVIEW = 960x540), and PRIV sizes [1440x1080, 1280x720, 640x480] (no 16:9 <= PREVIEW).
        val legacySensorSize = Size(2576, 1932)
        val size1440x1080 = Size(1440, 1080)
        val legacyPrivSizes = listOf(size1440x1080, RESOLUTION_720P, RESOLUTION_VGA)
        val legacyAllSizes =
            arrayOf(legacySensorSize, size1440x1080, RESOLUTION_720P, RESOLUTION_VGA)

        DisplayInfoManager.releaseInstance()
        val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        Shadows.shadowOf(windowManager.defaultDisplay).setRealWidth(540)
        Shadows.shadowOf(windowManager.defaultDisplay).setRealHeight(960)
        setupCamera(
            hardwareLevel = CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY,
            pixelArraySize = legacySensorSize,
            supportedSizes = legacyAllSizes,
        )

        val supportedSurfaceCombination =
            SupportedSurfaceCombination(
                context,
                fakeCameraMetadata,
                mockEncoderProfilesAdapter,
                NO_OP_FEATURE_COMBINATION_QUERY,
            )
        val fakeCamera =
            FakeCamera(
                FakeCameraControl(),
                FakeCameraInfoInternal().apply {
                    setImplementationType(CameraInfo.IMPLEMENTATION_TYPE_CAMERA2_LEGACY)
                    setSupportedResolutions(PRIVATE, legacyPrivSizes)
                },
            )
        val configFactory = FakeUseCaseConfigFactory()
        val imageCaptureConfig =
            FakeUseCaseConfig.Builder(
                    configFactory.getConfig(
                        CaptureType.IMAGE_CAPTURE,
                        ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY,
                    ),
                    CaptureType.IMAGE_CAPTURE,
                    JPEG,
                )
                .apply {
                    mutableConfig.insertOption(
                        ImageInputConfig.OPTION_INPUT_DYNAMIC_RANGE,
                        SDR,
                    )
                }
                .useCaseConfig

        fun createMergedStreamSharingConfig(allowLowerFallback: Boolean): UseCaseConfig<*> {
            val preview = Preview.Builder().build()
            val videoChild =
                FakeUseCase(
                    FakeUseCaseConfig.Builder(CaptureType.VIDEO_CAPTURE, PRIVATE)
                        .apply {
                            setCustomOrderedResolutions(listOf(RESOLUTION_720P))
                            mutableConfig.insertOption(
                                UseCaseConfig.OPTION_ALLOW_LOWER_RESOLUTION_FALLBACK,
                                allowLowerFallback,
                            )
                        }
                        .useCaseConfig
                )
            val streamSharing =
                StreamSharing(
                    fakeCamera,
                    null,
                    CompositionSettings.DEFAULT,
                    CompositionSettings.DEFAULT,
                    setOf(preview, videoChild),
                    emptyList(),
                    configFactory,
                )
            return streamSharing.mergeConfigs(
                fakeCamera.cameraInfoInternal,
                null,
                streamSharing.getDefaultConfig(true, configFactory),
            )
        }

        // Subcase 1 (flexible QualitySelector): ResolutionsMerger keeps 1280x720 (exact HD) and
        // appends 640x480 fallback tail, enabling (PRIV, PREVIEW) + (JPEG, MAXIMUM) to succeed at
        // 640x480 + 2576x1932 on qHD LEGACY (maxPreview = 960x540).
        val flexibleConfig = createMergedStreamSharingConfig(allowLowerFallback = true)
        val flexibleSizes =
            (flexibleConfig as ImageOutputConfig).getCustomOrderedResolutions(emptyList())!!
        assertThat(flexibleSizes)
            .containsExactly(size1440x1080, RESOLUTION_720P, RESOLUTION_VGA)
            .inOrder()
        val queryResult =
            supportedSurfaceCombination.getSuggestedStreamSpecifications(
                CameraMode.DEFAULT,
                emptyList(),
                mapOf(
                    flexibleConfig to flexibleSizes,
                    imageCaptureConfig to listOf(legacySensorSize),
                ),
                videoStabilization = VideoStabilization.UNSPECIFIED,
                isFeatureComboInvocation = false,
                findSupportedFrameRateRanges = false,
            )
        assertThat(queryResult.useCaseStreamSpecs[flexibleConfig]?.resolution)
            .isEqualTo(RESOLUTION_VGA)
        assertThat(queryResult.useCaseStreamSpecs[imageCaptureConfig]?.resolution)
            .isEqualTo(legacySensorSize)

        // Subcase 2 (strict QualitySelector / RecordingQualityFeature): 640x480 is excluded (only
        // sizes >= 1280x720 remain), so SupportedSurfaceCombination rejects on qHD (960x540) rather
        // than silently downgrading to 640x360.
        val strictConfig = createMergedStreamSharingConfig(allowLowerFallback = false)
        val strictSizes =
            (strictConfig as ImageOutputConfig).getCustomOrderedResolutions(emptyList())!!
        assertThat(strictSizes).containsExactly(size1440x1080, RESOLUTION_720P).inOrder()
        assertThrows<IllegalArgumentException> {
            supportedSurfaceCombination.getSuggestedStreamSpecifications(
                CameraMode.DEFAULT,
                emptyList(),
                mapOf(
                    strictConfig to strictSizes,
                    imageCaptureConfig to listOf(legacySensorSize),
                ),
                videoStabilization = VideoStabilization.UNSPECIFIED,
                isFeatureComboInvocation = false,
                findSupportedFrameRateRanges = false,
            )
        }
    }

    private fun createSupportedSurfaceCombinationWithSetup(
        hardwareLevel: Int = CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY
    ): SupportedSurfaceCombination {
        setupCamera(hardwareLevel)
        return SupportedSurfaceCombination(
            context,
            fakeCameraMetadata,
            mockEncoderProfilesAdapter,
            NO_OP_FEATURE_COMBINATION_QUERY,
        )
    }

    private fun createFeatureSettings(
        isFeatureComboInvocation: Boolean = false,
        requiresFeatureComboQuery: Boolean = false,
        targetFpsRange: Range<Int> = FRAME_RATE_RANGE_UNSPECIFIED,
        isStrictFpsRequired: Boolean = false,
        videoStabilization: VideoStabilization = VideoStabilization.UNSPECIFIED,
    ) =
        SupportedSurfaceCombination.FeatureSettings(
            CameraMode.DEFAULT,
            DynamicRange.BIT_DEPTH_8_BIT,
            isFeatureComboInvocation = isFeatureComboInvocation,
            requiresFeatureComboQuery = requiresFeatureComboQuery,
            targetFpsRange = targetFpsRange,
            isStrictFpsRequired = isStrictFpsRequired,
            videoStabilization = videoStabilization,
        )

    private fun setupCamera(
        hardwareLevel: Int = CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY,
        sensorOrientation: Int = sensorOrientation90,
        pixelArraySize: Size = landscapePixelArraySize,
        supportedSizes: Array<Size> = this.supportedSizes,
        supportedFormats: IntArray? = null,
        highResolutionSupportedSizes: Array<Size>? = null,
        supportedHighSpeedSizeAndFpsMap: Map<Size, List<Range<Int>>>? = null,
        maximumResolutionSupportedSizes: Array<Size>? = null,
        maximumResolutionHighResolutionSupportedSizes: Array<Size>? = null,
        maximumResolutionMinFrameDurationMap: Map<Size, Long> = emptyMap(),
        dynamicRangeProfiles: DynamicRangeProfiles? = null,
        default10BitProfile: Long? = null,
        capabilities: IntArray? = null,
        cameraId: CameraId = CameraId.fromCamera1Id(0),
        maxFpsBySizeMap: Map<Size, Int> = emptyMap(),
        minFrameDurationMap: Map<Size, Long> = emptyMap(),
        deviceFPSRanges: Array<Range<Int>> = defaultFpsRanges,
        // VIC used as default as it's the first version supporting FCQ combinations
        sessionConfigQueryVersion: Int = Build.VERSION_CODES.VANILLA_ICE_CREAM,
        availableAeModes: IntArray? = null,
        colorSpaceProfiles: android.hardware.camera2.params.ColorSpaceProfiles? = null,
    ) {
        cameraFactory = FakeCameraFactory()
        val characteristics = ShadowCameraCharacteristics.newCameraCharacteristics()
        val shadowCharacteristics = Shadow.extract<ShadowCameraCharacteristics>(characteristics)
        shadowCharacteristics.set(
            CameraCharacteristics.LENS_FACING,
            CameraCharacteristics.LENS_FACING_BACK,
        )
        shadowCharacteristics.set(
            CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL,
            hardwareLevel,
        )
        shadowCharacteristics.set(CameraCharacteristics.SENSOR_ORIENTATION, sensorOrientation)
        shadowCharacteristics.set(
            CameraCharacteristics.SENSOR_INFO_PIXEL_ARRAY_SIZE,
            pixelArraySize,
        )
        if (capabilities != null) {
            shadowCharacteristics.set(
                CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES,
                capabilities,
            )
        }

        val mockMap: StreamConfigurationMap = mock()
        val mockMaximumResolutionMap: StreamConfigurationMap? =
            if (
                maximumResolutionSupportedSizes != null ||
                    maximumResolutionHighResolutionSupportedSizes != null
            ) {
                mock()
            } else {
                null
            }

        val characteristicsMap =
            mutableMapOf(
                    CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL to hardwareLevel,
                    CameraCharacteristics.SENSOR_ORIENTATION to sensorOrientation,
                    CameraCharacteristics.SENSOR_INFO_PIXEL_ARRAY_SIZE to pixelArraySize,
                    CameraCharacteristics.LENS_FACING to CameraCharacteristics.LENS_FACING_BACK,
                    CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES to capabilities,
                    CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP to mockMap,
                    CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES to deviceFPSRanges,
                )
                .also { characteristicsMap ->
                    if (availableAeModes != null) {
                        characteristicsMap[CameraCharacteristics.CONTROL_AE_AVAILABLE_MODES] =
                            availableAeModes
                    }
                    mockMaximumResolutionMap?.let {
                        if (Build.VERSION.SDK_INT >= 31) {
                            characteristicsMap[
                                CameraCharacteristics
                                    .SCALER_STREAM_CONFIGURATION_MAP_MAXIMUM_RESOLUTION] =
                                mockMaximumResolutionMap
                        }
                    }
                }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            dynamicRangeProfiles?.let {
                characteristicsMap[REQUEST_AVAILABLE_DYNAMIC_RANGE_PROFILES] = it
            }
            default10BitProfile?.let {
                characteristicsMap[REQUEST_RECOMMENDED_TEN_BIT_DYNAMIC_RANGE_PROFILE] = it
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val uc =
                longArrayOf(
                    CameraCharacteristics.SCALER_AVAILABLE_STREAM_USE_CASES_DEFAULT.toLong(),
                    CameraCharacteristics.SCALER_AVAILABLE_STREAM_USE_CASES_PREVIEW.toLong(),
                    CameraCharacteristics.SCALER_AVAILABLE_STREAM_USE_CASES_PREVIEW_VIDEO_STILL
                        .toLong(),
                    CameraCharacteristics.SCALER_AVAILABLE_STREAM_USE_CASES_STILL_CAPTURE.toLong(),
                    CameraCharacteristics.SCALER_AVAILABLE_STREAM_USE_CASES_VIDEO_CALL.toLong(),
                    CameraCharacteristics.SCALER_AVAILABLE_STREAM_USE_CASES_VIDEO_RECORD.toLong(),
                )
            characteristicsMap[CameraCharacteristics.SCALER_AVAILABLE_STREAM_USE_CASES] = uc
        }

        val vs: IntArray =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intArrayOf(
                    CameraCharacteristics.CONTROL_VIDEO_STABILIZATION_MODE_OFF,
                    CameraCharacteristics.CONTROL_VIDEO_STABILIZATION_MODE_ON,
                    CameraCharacteristics.CONTROL_VIDEO_STABILIZATION_MODE_PREVIEW_STABILIZATION,
                )
            } else {
                intArrayOf(
                    CameraCharacteristics.CONTROL_VIDEO_STABILIZATION_MODE_OFF,
                    CameraCharacteristics.CONTROL_VIDEO_STABILIZATION_MODE_ON,
                )
            }
        characteristicsMap[CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES] = vs

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            colorSpaceProfiles?.let {
                characteristicsMap[CameraCharacteristics.REQUEST_AVAILABLE_COLOR_SPACE_PROFILES] =
                    it
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            characteristicsMap[CameraCharacteristics.INFO_SESSION_CONFIGURATION_QUERY_VERSION] =
                sessionConfigQueryVersion
        }

        // set up FakeCafakeCameraMetadatameraMetadata
        fakeCameraMetadata =
            FakeCameraMetadata.fromTemplate(
                template = HighEndDeviceTemplate,
                cameraId = cameraId,
                characteristicsOverrides = characteristicsMap,
            )

        val cameraManager =
            ApplicationProvider.getApplicationContext<Context>()
                .getSystemService(Context.CAMERA_SERVICE) as CameraManager
        (Shadow.extract<Any>(cameraManager) as ShadowCameraManager).addCamera(
            fakeCameraMetadata.camera.value,
            characteristics,
        )

        whenever(
                mockMap.getOutputSizes(
                    ArgumentMatchers.intThat { format ->
                        supportedFormats?.contains(format) != false
                    }
                )
            )
            .thenReturn(supportedSizes)
        // PRIVATE was supported since API level 23. Before that, the supported
        // output sizes need to be retrieved via SurfaceTexture.class.
        whenever(mockMap.getOutputSizes(SurfaceTexture::class.java)).thenReturn(supportedSizes)
        // This is setup for the test to determine RECORD size from StreamConfigurationMap
        whenever(mockMap.getOutputSizes(MediaRecorder::class.java)).thenReturn(supportedSizes)
        // This is setup for the test to determine output formats from StreamConfigurationMap
        whenever(mockMap.outputFormats).thenReturn(supportedFormats)
        // This is setup for high resolution output sizes
        highResolutionSupportedSizes?.let {
            if (Build.VERSION.SDK_INT >= 23) {
                whenever(mockMap.getHighResolutionOutputSizes(anyInt())).thenReturn(it)
            }
        }

        if (
            supportedHighSpeedSizeAndFpsMap != null &&
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP
        ) {
            // Mock highSpeedVideoSizes
            whenever(mockMap.highSpeedVideoSizes)
                .thenReturn(supportedHighSpeedSizeAndFpsMap.keys.toTypedArray())

            // Mock highSpeedVideoFpsRanges
            val allFpsRanges = supportedHighSpeedSizeAndFpsMap.values.flatten().distinct()
            whenever(mockMap.highSpeedVideoFpsRanges).thenReturn(allFpsRanges.toTypedArray())

            // Mock getHighSpeedVideoSizesFor
            allFpsRanges.forEach { fpsRange ->
                val sizesForRange =
                    supportedHighSpeedSizeAndFpsMap.entries
                        .filter { (_, fpsRanges) -> fpsRanges.contains(fpsRange) }
                        .map { it.key }
                        .sortedWith(CompareSizesByArea(false)) // Descending order
                        .toTypedArray()
                whenever(mockMap.getHighSpeedVideoSizesFor(fpsRange)).thenReturn(sizesForRange)
            }

            // Mock getHighSpeedVideoFpsRangesFor
            supportedHighSpeedSizeAndFpsMap.forEach { (size, fpsRanges) ->
                whenever(mockMap.getHighSpeedVideoFpsRangesFor(size))
                    .thenReturn(fpsRanges.toTypedArray())
            }
        }

        // setup to return different minimum frame durations depending on resolution
        // minimum frame durations were designated only for the purpose of testing
        // 20fps, size maximum
        mockMap.mockOutputMinFrameDuration(Size(4032, 3024), 50000000L)

        // 25fps, size record
        mockMap.mockOutputMinFrameDuration(Size(3840, 2160), 40000000L)

        // 30fps
        mockMap.mockOutputMinFrameDuration(Size(1920, 1440), 33333333L)

        // 30fps
        mockMap.mockOutputMinFrameDuration(Size(2560, 1440), 33333333L)

        // 35fps
        mockMap.mockOutputMinFrameDuration(Size(1920, 1080), 28571428L)

        // 40fps
        mockMap.mockOutputMinFrameDuration(Size(1280, 960), 25000000L)

        // 45fps, size preview/display
        mockMap.mockOutputMinFrameDuration(Size(1280, 720), 22222222L)

        // 50fps
        mockMap.mockOutputMinFrameDuration(Size(960, 544), 20000000L)

        // 60fps
        mockMap.mockOutputMinFrameDuration(Size(800, 450), 16666666L)

        // 60fps
        mockMap.mockOutputMinFrameDuration(Size(640, 480), 16666666L)

        maxFpsBySizeMap.forEach { (size, maxFps) ->
            // x FPS means 1 second for x frames, so min frame duration is (1e9 / x) ns
            mockMap.mockOutputMinFrameDuration(size, floor(1e9 / maxFps.toDouble()).toLong())
        }

        minFrameDurationMap.forEach { (size, duration) ->
            mockMap.mockOutputMinFrameDuration(size, duration)
        }

        shadowCharacteristics.set(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP, mockMap)
        mockMaximumResolutionMap?.let {
            whenever(mockMaximumResolutionMap.getOutputSizes(anyInt()))
                .thenReturn(maximumResolutionSupportedSizes)
            whenever(mockMaximumResolutionMap.getOutputSizes(SurfaceTexture::class.java))
                .thenReturn(maximumResolutionSupportedSizes)
            if (Build.VERSION.SDK_INT >= 23) {
                whenever(mockMaximumResolutionMap.getHighResolutionOutputSizes(anyInt()))
                    .thenReturn(maximumResolutionHighResolutionSupportedSizes)
            }
            maximumResolutionMinFrameDurationMap.forEach { (size, duration) ->
                mockMaximumResolutionMap.mockOutputMinFrameDuration(size, duration)
            }
            if (Build.VERSION.SDK_INT >= 31) {
                shadowCharacteristics.set(
                    CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP_MAXIMUM_RESOLUTION,
                    mockMaximumResolutionMap,
                )
            }
        }
        @LensFacing
        val lensFacingEnum =
            CameraUtil.getLensFacingEnumFromInt(CameraCharacteristics.LENS_FACING_BACK)
        val cameraInfo = FakeCameraInfoInternal(fakeCameraMetadata.camera.value)
        cameraInfo.encoderProfilesProvider =
            FakeEncoderProfilesProvider.Builder()
                .add(QUALITY_2160P, profileUhd)
                .add(QUALITY_1080P, profileFhd)
                .add(QUALITY_720P, profileHd)
                .add(QUALITY_480P, profileSd)
                .build()
        cameraFactory!!.insertCamera(lensFacingEnum, fakeCameraMetadata.camera.value) {
            FakeCamera(fakeCameraMetadata.camera.value, null, cameraInfo)
        }

        initCameraX(fakeCameraMetadata.camera.value)
    }

    private fun initCameraX(cameraId: String) {
        val fakeCameraDevices =
            FakeCameraDevices(
                defaultCameraBackendId = FakeCameraBackend.FAKE_CAMERA_BACKEND_ID,
                concurrentCameraBackendIds =
                    setOf(
                        setOf(CameraBackendId("0"), CameraBackendId("1")),
                        setOf(CameraBackendId("0"), CameraBackendId("2")),
                    ),
                cameraMetadataMap =
                    mapOf(FakeCameraBackend.FAKE_CAMERA_BACKEND_ID to listOf(fakeCameraMetadata)),
            )
        whenever(mockCameraAppComponent.getCameraDevices()).thenReturn(fakeCameraDevices)
        whenever(mockCameraAppComponent.getCameraPipe())
            .thenReturn(CameraPipeSimulator.create(TestScope(), context))
        whenever(mockCameraAppComponent.getCameraXConfig())
            .thenReturn(CameraXConfig.Builder().build())
        cameraFactory!!.cameraManager = mockCameraAppComponent
        val cameraXConfig =
            CameraXConfig.Builder.fromConfig(Camera2Config.defaultConfig())
                .setDeviceSurfaceManagerProvider {
                    context: Context?,
                    _: Any?,
                    _: Set<String?>?,
                    _: String? ->
                    CameraSurfaceAdapter(context!!, mockCameraAppComponent, setOf(cameraId))
                }
                .setCameraFactoryProvider {
                    _: Context?,
                    _: CameraThreadConfig?,
                    _: CameraSelector?,
                    _: Long,
                    _: CameraXConfig?,
                    _: StreamSpecsCalculator ->
                    cameraFactory!!
                }
                .build()
        val cameraX: CameraX =
            try {
                CameraXUtil.getOrCreateInstance(context) { cameraXConfig }.get()
            } catch (_: ExecutionException) {
                throw IllegalStateException("Unable to initialize CameraX for test.")
            } catch (_: InterruptedException) {
                throw IllegalStateException("Unable to initialize CameraX for test.")
            }
        useCaseConfigFactory = cameraX.defaultConfigFactory
    }

    private fun createUseCase(
        captureType: CaptureType,
        sessionType: Int? = null,
        targetFrameRate: Range<Int>? = null,
        isStrictFpsRequired: Boolean = false,
        customMaxFpsMap: Map<Size, Int>? = null,
        dynamicRange: DynamicRange = DynamicRange.UNSPECIFIED,
        surfaceOccupancyPriority: Int? = null,
        streamUseCase: StreamUseCase? = null,
        supportedDynamicRanges: Set<DynamicRange>? = null,
        isUltraHighResolutionSensorEnabled: Boolean = false,
    ): UseCase {
        return createUseCase(
            captureType = captureType,
            sessionType = sessionType,
            targetFrameRate = targetFrameRate,
            isStrictFpsRequired = isStrictFpsRequired,
            customMaxFpsMap = customMaxFpsMap,
            dynamicRange = dynamicRange,
            surfaceOccupancyPriority = surfaceOccupancyPriority,
            streamUseCase = streamUseCase,
            streamUseCaseOverride = null,
            supportedDynamicRanges = supportedDynamicRanges,
            isUltraHighResolutionSensorEnabled = isUltraHighResolutionSensorEnabled,
        )
    }

    private fun StreamConfigurationMap.mockOutputMinFrameDuration(size: Size, duration: Long) {
        Mockito.`when`(getOutputMinFrameDuration(anyInt(), ArgumentMatchers.eq(size)))
            .thenReturn(duration)
        Mockito.`when`(getOutputMinFrameDuration(any<Class<*>>(), ArgumentMatchers.eq(size)))
            .thenReturn(duration)
    }

    private fun createUseCase(
        captureType: CaptureType,
        sessionType: Int? = null,
        targetFrameRate: Range<Int>? = null,
        isStrictFpsRequired: Boolean? = null,
        customMaxFpsMap: Map<Size, Int>? = null,
        dynamicRange: DynamicRange? = DynamicRange.UNSPECIFIED,
        imageFormat: Int? = null,
        surfaceOccupancyPriority: Int? = null,
        streamUseCase: StreamUseCase? = null,
        streamUseCaseOverride: StreamUseCase? = null,
        supportedDynamicRanges: Set<DynamicRange>? = null,
        isUltraHighResolutionSensorEnabled: Boolean = false,
    ): UseCase {
        val builder =
            FakeUseCaseConfig.Builder(
                FakeUseCaseConfigFactory()
                    .getConfig(captureType, ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY),
                captureType,
                imageFormat
                    ?: when (captureType) {
                        CaptureType.IMAGE_CAPTURE -> JPEG
                        CaptureType.IMAGE_ANALYSIS -> ImageFormat.YUV_420_888
                        else -> ImageFormatConstants.INTERNAL_DEFINED_IMAGE_FORMAT_PRIVATE
                    },
            )
        sessionType?.let {
            builder.mutableConfig.insertOption(UseCaseConfig.OPTION_SESSION_TYPE, it)
        }
        targetFrameRate?.let {
            builder.mutableConfig.insertOption(UseCaseConfig.OPTION_TARGET_FRAME_RATE, it)
        }
        isStrictFpsRequired?.let {
            builder.mutableConfig.insertOption(
                UseCaseConfig.OPTION_IS_STRICT_FRAME_RATE_REQUIRED,
                it,
            )
        }
        customMaxFpsMap?.let {
            builder.mutableConfig.insertOption(
                UseCaseConfig.OPTION_RESOLUTION_TO_MAX_FRAME_RATES,
                it,
            )
        }
        streamUseCase?.let { builder.setStreamUseCase(it) }
        builder.mutableConfig.insertOption(
            ImageInputConfig.OPTION_INPUT_DYNAMIC_RANGE,
            dynamicRange,
        )
        supportedDynamicRanges?.let {
            builder.mutableConfig.insertOption(
                ImageInputConfig.OPTION_INPUT_SUPPORTED_DYNAMIC_RANGES,
                it,
            )
        }
        streamUseCaseOverride?.let {
            builder.mutableConfig.insertOption(streamUseCaseOption, it.value)
        }

        surfaceOccupancyPriority?.let { builder.setSurfaceOccupancyPriority(it) }
        if (isUltraHighResolutionSensorEnabled) {
            builder.mutableConfig.insertOption(
                ImageCaptureConfig.OPTION_ULTRA_HIGH_RESOLUTION_SENSOR_ENABLED,
                true,
            )
        }

        return builder.build()
    }

    private fun createRawUseCase(): UseCase {
        val builder = FakeUseCaseConfig.Builder()
        builder.mutableConfig.insertOption(
            UseCaseConfig.OPTION_INPUT_FORMAT,
            ImageFormat.RAW_SENSOR,
        )
        return builder.build()
    }

    private fun List<SurfaceConfig>.toUseCaseConfigs(): List<UseCaseConfig<*>> {
        return map {
            createUseCase(
                    when (it.configType) {
                        ConfigType.PRIV -> CaptureType.PREVIEW
                        ConfigType.YUV -> CaptureType.IMAGE_ANALYSIS
                        ConfigType.JPEG -> CaptureType.IMAGE_CAPTURE
                        ConfigType.JPEG_R -> CaptureType.IMAGE_CAPTURE
                        ConfigType.RAW -> CaptureType.IMAGE_CAPTURE
                    }
                )
                .currentConfig
        }
    }

    private fun StreamSpec.hasStreamUseCase(): Boolean =
        implementationOptions?.containsOption(StreamUseCaseUtil.STREAM_USE_CASE_STREAM_SPEC_OPTION)
            ?: false

    private fun StreamSpec.getStreamUseCase(): Long? =
        implementationOptions?.retrieveOption(
            StreamUseCaseUtil.STREAM_USE_CASE_STREAM_SPEC_OPTION,
            null,
        )
}
