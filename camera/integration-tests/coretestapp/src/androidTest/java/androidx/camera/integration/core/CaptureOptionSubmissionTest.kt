/*
 * Copyright 2024 The Android Open Source Project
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

package androidx.camera.integration.core

import android.annotation.SuppressLint
import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES
import android.hardware.camera2.CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES
import android.hardware.camera2.CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL
import android.hardware.camera2.CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY
import android.hardware.camera2.CameraMetadata.CONTROL_AE_MODE_OFF
import android.hardware.camera2.CameraMetadata.CONTROL_AE_MODE_ON
import android.hardware.camera2.CameraMetadata.CONTROL_AE_MODE_ON_ALWAYS_FLASH
import android.hardware.camera2.CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_OFF
import android.hardware.camera2.CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_ON
import android.hardware.camera2.CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_PREVIEW_STABILIZATION
import android.hardware.camera2.CameraMetadata.FLASH_MODE_OFF
import android.hardware.camera2.CameraMetadata.FLASH_MODE_SINGLE
import android.hardware.camera2.CameraMetadata.FLASH_MODE_TORCH
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureRequest.CONTROL_AE_MODE
import android.hardware.camera2.CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE
import android.hardware.camera2.CaptureRequest.FLASH_MODE
import android.hardware.camera2.TotalCaptureResult
import android.util.Range
import androidx.camera.camera2.Camera2Config
import androidx.camera.camera2.adapter.awaitUntil
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.setCamera2CaptureRequestConfigurator
import androidx.camera.core.CameraSelector
import androidx.camera.core.CameraXConfig
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.Preview
import androidx.camera.core.UseCase
import androidx.camera.core.impl.CameraInfoInternal
import androidx.camera.core.impl.StreamSpec.FRAME_RATE_RANGE_UNSPECIFIED
import androidx.camera.core.impl.UseCaseConfig
import androidx.camera.core.impl.utils.executor.CameraXExecutors
import androidx.camera.core.internal.compat.quirk.AeFpsRangeQuirk
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.testing.impl.Camera2CaptureCallbackImpl
import androidx.camera.testing.impl.CameraUtil
import androidx.camera.testing.impl.SurfaceTextureProvider
import androidx.camera.testing.impl.WakelockEmptyActivityRule
import androidx.camera.testing.impl.fakes.FakeLifecycleOwner
import androidx.camera.testing.impl.util.Camera2InteropUtil
import androidx.camera.video.Recorder
import androidx.camera.video.VideoCapture
import androidx.test.core.app.ApplicationProvider
import androidx.test.filters.LargeTest
import androidx.test.filters.SdkSuppress
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assume
import org.junit.Assume.assumeFalse
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/**
 * Tests for checking if a capture option is submitted from end-to-end.
 *
 * Usually, these tests only check if the corresponding capture request is submitted properly by
 * checking the [CaptureRequest] with `Camera2Interop` capture callback. This does not mean the
 * framework will always honor these capture request options, so we don't usually care about the
 * result. If the [TotalCaptureResult] or response by camera also need to be verified for some
 * specific cases, we may need to have additional considerations and will probably vary in a
 * case-to-case basis.
 *
 * TODO: Will probably be better to use CameraController whenever possible to increase the scope.
 */
@LargeTest
@RunWith(Parameterized::class)
class CaptureOptionSubmissionTest(
    private val testName: String,
    private val cameraSelector: CameraSelector,
    private val implName: String,
    private val cameraConfig: CameraXConfig,
) {
    @get:Rule
    val cameraRule =
        CameraUtil.grantCameraPermissionAndPreTestAndPostTest(
            CameraUtil.PreTestCameraIdList(cameraConfig)
        )

    @get:Rule val wakelockEmptyActivityRule = WakelockEmptyActivityRule()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var cameraProvider: ProcessCameraProvider
    private lateinit var fakeLifecycleOwner: FakeLifecycleOwner

    // Capture callback added to session, so only a repeating capture callback, not non-repeating
    private lateinit var sessionCaptureCallback: Camera2CaptureCallbackImpl
    private val capturedConfiguratorParams = CopyOnWriteArrayList<Map<CaptureRequest.Key<*>, Any>>()

    @SuppressLint("RestrictedApiAndroidX")
    @Before
    fun setUp(): Unit = runBlocking {
        assumeTrue(CameraUtil.hasCameraWithLensFacing(cameraSelector.lensFacing!!))
        capturedConfiguratorParams.clear()

        val observedConfig =
            CameraXConfig.Builder.fromConfig(cameraConfig)
                .setCamera2CaptureRequestConfigurator { params ->
                    capturedConfiguratorParams.add(params.toMap())
                }
                .build()
        ProcessCameraProvider.configureInstance(observedConfig)
        cameraProvider = ProcessCameraProvider.getInstance(context)[10, TimeUnit.SECONDS]
        sessionCaptureCallback = Camera2CaptureCallbackImpl()

        withContext(Dispatchers.Main) {
            fakeLifecycleOwner = FakeLifecycleOwner()
            fakeLifecycleOwner.startAndResume()
        }
    }

    @After
    fun tearDown(): Unit = runBlocking {
        if (::cameraProvider.isInitialized) {
            withContext(Dispatchers.Main) { cameraProvider.shutdownAsync()[10, TimeUnit.SECONDS] }
        }
    }

    /*
     * Only testing if a supported FPS range is submitted to camera in [CaptureRequest] without
     * caring about the result. This test basically checks if [Preview.Builder.setTargetFrameRate]
     * works properly.
     */

    @Test
    fun canSubmitSupportedAeTargetFpsRanges_whenTargetFrameRateSetToPreviewOnly() = runBlocking {
        // At least 2 FPS ranges should be checked as the submitted range may just be from template
        getSupportedFpsRanges().forEach { targetFpsRange ->
            if (targetFpsRange.upper > 30) {
                // TODO: b/332464740 - High FPS may not be supported as per stream config map
                return@forEach
            }

            var lastSubmittedFpsRange: Range<Int>? = null
            val result = sessionCaptureCallback.verify { captureRequest, _ ->
                captureRequest[CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE]?.let {
                    lastSubmittedFpsRange = it
                }
                captureRequest[CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE] == targetFpsRange
            }

            bindUseCases(listOf(Preview.Builder().setTargetFrameRate(targetFpsRange)))

            val isCompleted = result.awaitUntil(timeoutMillis = 10000)
            assertWithMessage(
                    "Test failed for targetFpsRange = $targetFpsRange" +
                        ", lastSubmittedFpsRange = $lastSubmittedFpsRange"
                )
                .that(isCompleted)
                .isTrue()

            unbindAllUseCases()
        }
    }

    @Test
    fun canSubmitSupportedAeTargetFpsRanges_whenTargetFrameRateSetToVideoCaptureOnly() =
        runBlocking {
            // At least 2 FPS ranges should be checked as the submitted range may be from template
            getSupportedFpsRanges().forEach { targetFpsRange ->
                if (targetFpsRange.upper > 30) {
                    // TODO: b/332464740 - High FPS may not be supported as per stream config map
                    return@forEach
                }

                var lastSubmittedFpsRange: Range<Int>? = null
                val result = sessionCaptureCallback.verify { captureRequest, _ ->
                    captureRequest[CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE]?.let {
                        lastSubmittedFpsRange = it
                    }
                    captureRequest[CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE] == targetFpsRange
                }

                bindUseCases(
                    listOf(
                        // Binds Preview together to ensure that a repeating will be started
                        Preview.Builder(),
                        VideoCapture.Builder(Recorder.Builder().build())
                            .setTargetFrameRate(targetFpsRange),
                    )
                )

                val isCompleted = result.awaitUntil(timeoutMillis = 10000)
                assertWithMessage(
                        "Test failed for targetFpsRange = $targetFpsRange" +
                            ", lastSubmittedFpsRange = $lastSubmittedFpsRange"
                    )
                    .that(isCompleted)
                    .isTrue()

                unbindAllUseCases()
            }
        }

    @Test
    fun canApplyAeFpsRangeWorkaround() = runBlocking {
        val targetFpsRange = getAeFpsRangeFromQuirks()
        assumeFalse(
            "AeFpsRange workaround is applied only on LEGACY level devices.",
            targetFpsRange == null || FRAME_RATE_RANGE_UNSPECIFIED.equals(targetFpsRange),
        )

        var lastSubmittedFpsRange: Range<Int>? = null
        val result = sessionCaptureCallback.verify { captureRequest, _ ->
            captureRequest[CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE]?.let {
                lastSubmittedFpsRange = it
            }
            captureRequest[CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE] == targetFpsRange
        }

        bindUseCases(listOf(Preview.Builder()))

        val isCompleted = result.awaitUntil(timeoutMillis = 10000)
        assertWithMessage(
                "Test failed for targetFpsRange = $targetFpsRange" +
                    ", lastSubmittedFpsRange = $lastSubmittedFpsRange"
            )
            .that(isCompleted)
            .isTrue()
    }

    private fun getAeFpsRangeFromQuirks(): Range<Int>? = runBlocking {
        val camera =
            withContext(Dispatchers.Main) {
                cameraProvider.bindToLifecycle(fakeLifecycleOwner, cameraSelector)
            }

        val quirks = (camera.cameraInfo as CameraInfoInternal).cameraQuirks
        quirks.getAll(AeFpsRangeQuirk::class.java).firstOrNull()?.targetAeFpsRange
    }

    // TODO: b/332464991 - Add a FPS test adding different FPS ranges to Preview & VideoCapture

    @Test
    fun canSetAeTargetFpsRangeWithCamera2Interop() = runBlocking {
        // At least 2 FPS ranges should be checked as the submitted range may just be from template
        getSupportedFpsRanges().forEach { targetFpsRange ->
            if (targetFpsRange.upper > 30) {
                // TODO: b/332464740 - High FPS may not be supported as per stream config map
                return@forEach
            }

            testCaptureRequestParameterSettingWithCamera2Interop(
                key = CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE,
                targetValue = targetFpsRange,
            )

            // Checking for first supported & testable FPS range only
            return@forEach
        }
    }

    @Test
    fun canOverwriteFpsRangeWithCamera2Interop_whenAnotherSetViaSetTargetFrameRate(): Unit =
        runBlocking {
            val targetFpsRange = getSupportedFpsRanges().firstOrNull { it.upper <= 30 }
            val interopFpsRange = getSupportedFpsRanges().lastOrNull { it.upper <= 30 }
            assumeTrue(
                "Run the test only when two different supported FPS ranges can be found.",
                targetFpsRange != null &&
                    interopFpsRange != null &&
                    targetFpsRange != interopFpsRange,
            )

            var lastSubmittedFpsRange: Range<Int>? = null
            val result = sessionCaptureCallback.verify { captureRequest, _ ->
                captureRequest[CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE]?.let {
                    lastSubmittedFpsRange = it
                }
                captureRequest[CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE] == interopFpsRange
            }

            bindUseCases(
                listOf(
                    Preview.Builder().setTargetFrameRate(targetFpsRange!!),
                    // since Preview & VideoCapture already has FPS APIs, Camera2Interop isn't
                    // needed
                    // when they are bound.
                    ImageCapture.Builder().also {
                        Camera2Interop.Extender(it)
                            .setCaptureRequestOption(
                                CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE,
                                interopFpsRange!!,
                            )
                    },
                )
            )

            val isCompleted = result.awaitUntil(timeoutMillis = 10000)
            assertWithMessage(
                    "Test failed for FPS range = $interopFpsRange" +
                        ", lastSubmittedFpsRange = $lastSubmittedFpsRange"
                )
                .that(isCompleted)
                .isTrue()
            val configuredFpsRanges = capturedConfiguratorParams.mapNotNull {
                it[CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE]
            }
            assertThat(configuredFpsRanges).isNotEmpty()
            assertThat(configuredFpsRanges.toSet()).containsExactly(interopFpsRange)
        }

    @Test
    @SdkSuppress(minSdkVersion = 33)
    fun canEnablePreviewStabilization() = runBlocking {
        val targetStabilizationMode = CONTROL_VIDEO_STABILIZATION_MODE_PREVIEW_STABILIZATION

        assumeTrue(
            "Preview stabilization not supported",
            getSupportedStabilizationModes().contains(targetStabilizationMode),
        )

        var lastSubmittedMode: Int? = null
        val result = sessionCaptureCallback.verify { captureRequest, _ ->
            captureRequest[CONTROL_VIDEO_STABILIZATION_MODE]?.let { lastSubmittedMode = it }
            captureRequest[CONTROL_VIDEO_STABILIZATION_MODE] == targetStabilizationMode
        }

        bindUseCases(
            listOf(
                Preview.Builder().setPreviewStabilizationEnabled(true),
                VideoCapture.Builder(Recorder.Builder().build()),
            )
        )

        val isCompleted = result.awaitUntil(timeoutMillis = 10000)
        assertWithMessage(
                "Test failed for stabilization mode = $targetStabilizationMode" +
                    ", lastSubmittedMode = $lastSubmittedMode"
            )
            .that(isCompleted)
            .isTrue()
    }

    @Test
    fun canEnableVideoStabilization() = runBlocking {
        val targetStabilizationMode = CONTROL_VIDEO_STABILIZATION_MODE_ON

        assumeTrue(
            "Video stabilization not supported",
            getSupportedStabilizationModes().contains(targetStabilizationMode),
        )

        var lastSubmittedMode: Int? = null
        val result = sessionCaptureCallback.verify { captureRequest, _ ->
            captureRequest[CONTROL_VIDEO_STABILIZATION_MODE]?.let { lastSubmittedMode = it }
            captureRequest[CONTROL_VIDEO_STABILIZATION_MODE] == targetStabilizationMode
        }

        bindUseCases(
            listOf(
                Preview.Builder(),
                VideoCapture.Builder(Recorder.Builder().build()).setVideoStabilizationEnabled(true),
            )
        )

        val isCompleted = result.awaitUntil(timeoutMillis = 10000)
        assertWithMessage(
                "Test failed for stabilization mode = $targetStabilizationMode" +
                    ", lastSubmittedMode = $lastSubmittedMode"
            )
            .that(isCompleted)
            .isTrue()
    }

    @Test
    @SdkSuppress(minSdkVersion = 33)
    fun canEnablePreviewStabilization_whenBothPreviewAndVideoStabilizationEnabled() = runBlocking {
        val targetStabilizationMode = CONTROL_VIDEO_STABILIZATION_MODE_PREVIEW_STABILIZATION

        assumeTrue(
            "Preview stabilization not supported",
            getSupportedStabilizationModes().contains(targetStabilizationMode),
        )

        assumeTrue(
            "Video stabilization not supported",
            getSupportedStabilizationModes().contains(CONTROL_VIDEO_STABILIZATION_MODE_ON),
        )

        var lastSubmittedMode: Int? = null
        val result = sessionCaptureCallback.verify { captureRequest, _ ->
            captureRequest[CONTROL_VIDEO_STABILIZATION_MODE]?.let { lastSubmittedMode = it }
            captureRequest[CONTROL_VIDEO_STABILIZATION_MODE] == targetStabilizationMode
        }

        bindUseCases(
            listOf(
                Preview.Builder().setPreviewStabilizationEnabled(true),
                VideoCapture.Builder(Recorder.Builder().build()).setVideoStabilizationEnabled(true),
            )
        )

        val isCompleted = result.awaitUntil(timeoutMillis = 10000)
        assertWithMessage(
                "Test failed for stabilization mode = $targetStabilizationMode" +
                    ", lastSubmittedMode = $lastSubmittedMode"
            )
            .that(isCompleted)
            .isTrue()
    }

    @Test
    fun canSetStabilizationModeWithCamera2Interop() = runBlocking {
        val targetStabilizationMode = CONTROL_VIDEO_STABILIZATION_MODE_ON

        assumeTrue(
            "Video stabilization not supported",
            getSupportedStabilizationModes().contains(targetStabilizationMode),
        )

        var lastSubmittedMode: Int? = null
        val result = sessionCaptureCallback.verify { captureRequest, _ ->
            captureRequest[CONTROL_VIDEO_STABILIZATION_MODE]?.let { lastSubmittedMode = it }
            captureRequest[CONTROL_VIDEO_STABILIZATION_MODE] == targetStabilizationMode
        }

        bindUseCases(
            listOf(
                // since Preview & VideoCapture already has stabilization APIs, Camera2Interop isn't
                // needed when they are bound. Also, ImageCapture-only is more complex due to
                // MeteringRepeating and may pick up further issues.
                ImageCapture.Builder().also {
                    Camera2Interop.Extender(it)
                        .setCaptureRequestOption(
                            CONTROL_VIDEO_STABILIZATION_MODE,
                            targetStabilizationMode,
                        )
                }
            )
        )

        val isCompleted = result.awaitUntil(timeoutMillis = 10000)
        assertWithMessage(
                "Test failed for stabilization mode = $targetStabilizationMode" +
                    ", lastSubmittedMode = $lastSubmittedMode"
            )
            .that(isCompleted)
            .isTrue()
    }

    @Test
    fun canOverwriteStabilizationWithCamera2Interop_whenEnabledAtVideoCapture(): Unit =
        runBlocking {
            val targetStabilizationMode = CONTROL_VIDEO_STABILIZATION_MODE_OFF

            assumeTrue(
                "Video stabilization not supported",
                getSupportedStabilizationModes().contains(CONTROL_VIDEO_STABILIZATION_MODE_ON),
            )

            var lastSubmittedMode: Int? = null
            val result = sessionCaptureCallback.verify { captureRequest, _ ->
                captureRequest[CONTROL_VIDEO_STABILIZATION_MODE]?.let { lastSubmittedMode = it }
                captureRequest[CONTROL_VIDEO_STABILIZATION_MODE] == targetStabilizationMode
            }

            bindUseCases(
                listOf(
                    // since Preview & VideoCapture already has stabilization APIs, Camera2Interop
                    // isn't
                    // needed when they are bound. Also, ImageCapture-only is more complex due to
                    // MeteringRepeating and may pick up further issues.
                    ImageAnalysis.Builder().also {
                        Camera2Interop.Extender(it)
                            .setCaptureRequestOption(
                                CONTROL_VIDEO_STABILIZATION_MODE,
                                targetStabilizationMode,
                            )
                    },
                    VideoCapture.Builder(Recorder.Builder().build())
                        .setVideoStabilizationEnabled(true),
                )
            )

            val isCompleted = result.awaitUntil(timeoutMillis = 10000)
            assertWithMessage(
                    "Test failed for stabilization mode = $targetStabilizationMode" +
                        ", lastSubmittedMode = $lastSubmittedMode"
                )
                .that(isCompleted)
                .isTrue()
            val configuredModes = capturedConfiguratorParams.mapNotNull {
                it[CONTROL_VIDEO_STABILIZATION_MODE]
            }
            assertThat(configuredModes).isNotEmpty()
            assertThat(configuredModes.toSet()).containsExactly(targetStabilizationMode)
        }

    @Test
    @SdkSuppress(minSdkVersion = 33)
    fun canOverwritePreviewStabilizationWithCamera2Interop_whenEnabledAtPreview(): Unit =
        runBlocking {
            val targetStabilizationMode = CONTROL_VIDEO_STABILIZATION_MODE_OFF

            assumeTrue(
                "Preview stabilization not supported",
                getSupportedStabilizationModes()
                    .contains(CONTROL_VIDEO_STABILIZATION_MODE_PREVIEW_STABILIZATION),
            )

            var lastSubmittedMode: Int? = null
            val result = sessionCaptureCallback.verify { captureRequest, _ ->
                captureRequest[CONTROL_VIDEO_STABILIZATION_MODE]?.let { lastSubmittedMode = it }
                captureRequest[CONTROL_VIDEO_STABILIZATION_MODE] == targetStabilizationMode
            }

            bindUseCases(
                listOf(
                    Preview.Builder().setPreviewStabilizationEnabled(true),
                    ImageCapture.Builder().also {
                        Camera2Interop.Extender(it)
                            .setCaptureRequestOption(
                                CONTROL_VIDEO_STABILIZATION_MODE,
                                targetStabilizationMode,
                            )
                    },
                )
            )

            val isCompleted = result.awaitUntil(timeoutMillis = 10000)
            assertWithMessage(
                    "Test failed for stabilization mode = $targetStabilizationMode" +
                        ", lastSubmittedMode = $lastSubmittedMode"
                )
                .that(isCompleted)
                .isTrue()
            val configuredModes = capturedConfiguratorParams.mapNotNull {
                it[CONTROL_VIDEO_STABILIZATION_MODE]
            }
            assertThat(configuredModes).isNotEmpty()
            assertThat(configuredModes.toSet()).containsExactly(targetStabilizationMode)
        }

    @Test
    fun canSetFlashModeToTorchWithCamera2Interop() = runBlocking {
        assumeTrue(hasFlashUnit())

        testCaptureRequestParameterSettingWithCamera2Interop(
            key = FLASH_MODE,
            targetValue = FLASH_MODE_TORCH,
        )
    }

    @Test
    fun canSetFlashModeToSingleWithCamera2Interop() = runBlocking {
        assumeTrue(hasFlashUnit())

        testCaptureRequestParameterSettingWithCamera2Interop(
            key = FLASH_MODE,
            targetValue = FLASH_MODE_SINGLE,
        )
    }

    @Test
    fun canSetFlashModeToOffWithCamera2Interop() = runBlocking {
        testCaptureRequestParameterSettingWithCamera2Interop(
            key = FLASH_MODE,
            targetValue = FLASH_MODE_OFF,
        )
    }

    @Test
    fun canSetAeModeToOnWithCamera2Interop() = runBlocking {
        assumeTrue(getSupportedAeModes().contains(CONTROL_AE_MODE_ON))

        testCaptureRequestParameterSettingWithCamera2Interop(
            key = CONTROL_AE_MODE,
            targetValue = CONTROL_AE_MODE_ON,
        )
    }

    @Test
    fun canSetAeModeToOnAlwaysFlashWithCamera2Interop() = runBlocking {
        assumeTrue(getSupportedAeModes().contains(CONTROL_AE_MODE_ON_ALWAYS_FLASH))

        testCaptureRequestParameterSettingWithCamera2Interop(
            key = CONTROL_AE_MODE,
            targetValue = CONTROL_AE_MODE_ON_ALWAYS_FLASH,
        )
    }

    @Test
    fun canSetAeModeToOffWithCamera2Interop() = runBlocking {
        assumeTrue(getSupportedAeModes().contains(CONTROL_AE_MODE_OFF))

        testCaptureRequestParameterSettingWithCamera2Interop(
            key = CONTROL_AE_MODE,
            targetValue = CONTROL_AE_MODE_OFF,
        )
    }

    private suspend fun <ValueT> testCaptureRequestParameterSettingWithCamera2Interop(
        key: CaptureRequest.Key<ValueT>,
        targetValue: ValueT,
    ) {
        var lastSubmittedValue: ValueT? = null
        val result = sessionCaptureCallback.verify { captureRequest, _ ->
            captureRequest[key]?.let { lastSubmittedValue = it }
            captureRequest[key] == targetValue
        }

        bindUseCases(
            listOf(
                ImageCapture.Builder().also {
                    Camera2Interop.Extender(it).setCaptureRequestOption(key, targetValue)
                }
            )
        )

        val isCompleted = result.awaitUntil(timeoutMillis = 10000)
        assertWithMessage(
                "Test failed for $key = $targetValue" + ", lastSubmittedValue = $lastSubmittedValue"
            )
            .that(isCompleted)
            .isTrue()

        unbindAllUseCases()
    }

    // TODO - Adds tests to check capture option is consistent for both non-repeating and repeating
    //  captures. E.g., FPS range is not submitted for non-repeating capture right now. But this
    //  will probably require us to add Camera2Interop callback for non-repeating captures as well,
    //  something that comes up every now and then, although low priority.

    private fun getSupportedFpsRanges(): Array<Range<Int>> {
        return getCameraCharacteristicsValues(CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)
    }

    private fun getSupportedStabilizationModes(): IntArray {
        return getCameraCharacteristicsValues(CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES)
    }

    private fun getSupportedAeModes(): IntArray {
        return getCameraCharacteristicsValues(CameraCharacteristics.CONTROL_AE_AVAILABLE_MODES)
    }

    private fun hasFlashUnit(): Boolean {
        return getCameraCharacteristicsValues(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
    }

    private fun <T> getCameraCharacteristicsValues(key: CameraCharacteristics.Key<T>): T {
        val cameraCharacteristics = CameraUtil.getCameraCharacteristics(cameraSelector.lensFacing!!)
        Assume.assumeNotNull(cameraCharacteristics)

        val values = cameraCharacteristics!!.get(key)
        Assume.assumeNotNull(values)

        return values!!
    }

    private fun isHwLevelLegacy(): Boolean {
        val cameraCharacteristics = CameraUtil.getCameraCharacteristics(cameraSelector.lensFacing!!)
        Assume.assumeNotNull(cameraCharacteristics)

        val hwLevel = cameraCharacteristics!!.get(INFO_SUPPORTED_HARDWARE_LEVEL)
        Assume.assumeNotNull(hwLevel)

        return hwLevel == INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY
    }

    private suspend fun bindUseCases(
        useCaseBuilders: List<UseCaseConfig.Builder<*, *, *>> = listOf(Preview.Builder())
    ) {
        if (useCaseBuilders.isEmpty()) {
            return
        }
        capturedConfiguratorParams.clear()

        withContext(Dispatchers.Main) {
            val useCases = mutableListOf<UseCase>()

            useCaseBuilders.forEachIndexed { index, builder ->
                useCases.add(
                    builder
                        .also {
                            if (index == 0) { // adding to just one use case is enough
                                Camera2InteropUtil.setCameraCaptureSessionCallback(
                                    implName,
                                    it,
                                    sessionCaptureCallback,
                                )
                            }
                        }
                        .build()
                        .apply {
                            if (this is Preview) {
                                setSurfaceProvider(
                                    SurfaceTextureProvider.createSurfaceTextureProvider()
                                )
                            }
                            if (this is ImageAnalysis) {
                                setAnalyzer(CameraXExecutors.directExecutor()) { imageProxy ->
                                    imageProxy.close()
                                }
                            }
                        }
                )
            }

            cameraProvider.bindToLifecycle(
                fakeLifecycleOwner,
                cameraSelector,
                *useCases.toTypedArray(),
            )
        }
    }

    private suspend fun unbindAllUseCases() {
        withContext(Dispatchers.Main) { cameraProvider.unbindAll() }
    }

    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun data() =
            mutableListOf<Array<Any?>>().apply {
                CameraUtil.getAvailableCameraSelectors()
                    .getOrElse(0, { CameraSelector.DEFAULT_BACK_CAMERA })
                    .let { selector ->
                        val lens = selector.lensFacing
                        add(
                            arrayOf(
                                "config=${Camera2Config::class.simpleName} lensFacing={$lens}",
                                selector,
                                Camera2Config::class.simpleName,
                                Camera2Config.defaultConfig(),
                            )
                        )
                    }
            }
        // Test on multiple cameras is not important with the current test, but may be required in
        // future
    }
}
