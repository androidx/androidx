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

package androidx.camera.camera2

import android.content.Context
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraCharacteristics.CONTROL_AE_AVAILABLE_MODES
import android.hardware.camera2.CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES
import android.hardware.camera2.CameraCharacteristics.CONTROL_MAX_REGIONS_AE
import android.hardware.camera2.CameraCharacteristics.CONTROL_MAX_REGIONS_AF
import android.hardware.camera2.CameraCharacteristics.CONTROL_MAX_REGIONS_AWB
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraMetadata.CONTROL_AE_MODE_OFF
import android.hardware.camera2.CameraMetadata.CONTROL_AE_MODE_ON
import android.hardware.camera2.CameraMetadata.CONTROL_AE_MODE_ON_ALWAYS_FLASH
import android.hardware.camera2.CameraMetadata.CONTROL_AE_MODE_ON_AUTO_FLASH
import android.hardware.camera2.CameraMetadata.CONTROL_AE_MODE_ON_LOW_LIGHT_BOOST_BRIGHTNESS_PRIORITY
import android.hardware.camera2.CameraMetadata.CONTROL_AF_MODE_AUTO
import android.hardware.camera2.CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_PICTURE
import android.hardware.camera2.CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_VIDEO
import android.hardware.camera2.CameraMetadata.CONTROL_AF_MODE_OFF
import android.hardware.camera2.CameraMetadata.FLASH_MODE_OFF
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION
import android.hardware.camera2.CaptureRequest.CONTROL_AE_MODE
import android.hardware.camera2.CaptureRequest.CONTROL_AE_REGIONS
import android.hardware.camera2.CaptureRequest.CONTROL_AF_MODE
import android.hardware.camera2.CaptureRequest.CONTROL_AF_REGIONS
import android.hardware.camera2.CaptureRequest.CONTROL_AWB_REGIONS
import android.hardware.camera2.CaptureRequest.CONTROL_EFFECT_MODE
import android.hardware.camera2.CaptureRequest.CONTROL_ZOOM_RATIO
import android.hardware.camera2.CaptureRequest.FLASH_MODE
import android.hardware.camera2.CaptureRequest.FLASH_MODE_TORCH
import android.hardware.camera2.CaptureRequest.SCALER_CROP_REGION
import android.hardware.camera2.params.MeteringRectangle
import android.os.Build
import android.util.Size
import android.view.Surface
import androidx.annotation.OptIn
import androidx.camera.camera2.adapter.CameraControlAdapter
import androidx.camera.camera2.compat.quirk.CrashWhenTakingPhotoWithAutoFlashAEModeQuirk
import androidx.camera.camera2.compat.quirk.DeviceQuirks
import androidx.camera.camera2.compat.quirk.ImageCaptureFailWithAutoFlashQuirk
import androidx.camera.camera2.compat.workaround.AutoFlashAEModeDisablerImpl
import androidx.camera.camera2.impl.ComboRequestListener
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.CaptureRequestOptions
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.camera2.pipe.CameraGraph
import androidx.camera.camera2.pipe.CameraTimestamp
import androidx.camera.camera2.pipe.FrameInfo
import androidx.camera.camera2.pipe.Request
import androidx.camera.camera2.pipe.RequestFailure
import androidx.camera.camera2.pipe.RequestMetadata
import androidx.camera.camera2.testing.VerifyResultListener
import androidx.camera.camera2.testing.toCameraControlAdapter
import androidx.camera.camera2.testing.toCameraInfoAdapter
import androidx.camera.common.CameraFrameNumber
import androidx.camera.core.Camera
import androidx.camera.core.CameraControl
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.Preview
import androidx.camera.core.SurfaceOrientedMeteringPointFactory
import androidx.camera.core.UseCase
import androidx.camera.core.impl.DeferrableSurface
import androidx.camera.core.impl.Quirks
import androidx.camera.core.impl.SessionConfig
import androidx.camera.core.impl.utils.executor.CameraXExecutors
import androidx.camera.core.impl.utils.futures.Futures
import androidx.camera.core.internal.CameraUseCaseAdapter
import androidx.camera.testing.impl.CameraUtil
import androidx.camera.testing.impl.CameraXUtil
import androidx.camera.testing.impl.SurfaceTextureProvider
import androidx.camera.testing.impl.fakes.FakeUseCase
import androidx.camera.testing.impl.fakes.FakeUseCaseConfig
import androidx.concurrent.futures.await
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import androidx.test.filters.SdkSuppress
import com.google.common.truth.Truth
import com.google.common.util.concurrent.ListenableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.hamcrest.CoreMatchers.equalTo
import org.hamcrest.CoreMatchers.notNullValue
import org.junit.After
import org.junit.Assert
import org.junit.Assume.assumeThat
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

private val TIMEOUT = TimeUnit.SECONDS.toMillis(10)

@LargeTest
@RunWith(AndroidJUnit4::class)
@OptIn(ExperimentalCamera2Interop::class)
class CameraControlAdapterDeviceTest {
    private lateinit var cameraSelector: CameraSelector
    private lateinit var context: Context
    private lateinit var camera: CameraUseCaseAdapter
    private lateinit var cameraControl: CameraControlAdapter
    private lateinit var comboListener: ComboRequestListener
    private lateinit var characteristics: CameraCharacteristics
    private var hasFlashUnit: Boolean = false
    private var testEffectMode: Int? = null

    private val imageCapture = ImageCapture.Builder().build()
    private val imageAnalysis =
        ImageAnalysis.Builder().build().apply {
            // set analyzer to make it active.
            setAnalyzer(Dispatchers.Default.asExecutor()) {
                // Fake analyzer, do nothing. Close the ImageProxy immediately to prevent the
                // closing
                // of the CameraDevice from being stuck.
                it.close()
            }
        }

    @get:Rule val useCamera = CameraUtil.grantCameraPermissionAndPreTestAndPostTest()

    @Before
    fun setUp() {
        assumeTrue(CameraUtil.hasCameraWithLensFacing(CameraSelector.LENS_FACING_BACK))

        context = ApplicationProvider.getApplicationContext()
        CameraXUtil.initialize(context, Camera2Config.defaultConfig())
        cameraSelector =
            CameraSelector.Builder().requireLensFacing(CameraSelector.LENS_FACING_BACK).build()
        camera = CameraUtil.createCameraUseCaseAdapter(context, cameraSelector)
        cameraControl = camera.cameraControl.toCameraControlAdapter()
        comboListener = cameraControl.camera2cameraControl.requestListener

        characteristics = CameraUtil.getCameraCharacteristics(CameraSelector.LENS_FACING_BACK)!!

        hasFlashUnit = camera.cameraInfo.hasFlashUnit()
        testEffectMode = camera.getTestEffectMode()
    }

    @After
    fun tearDown(): Unit = runBlocking {
        if (::camera.isInitialized) {
            withContext(Dispatchers.Main) { camera.removeUseCases(camera.useCases) }
        }

        CameraXUtil.shutdown()[10000, TimeUnit.MILLISECONDS]
    }

    // TODO: test all public API of the CameraControl to ensure the RequestOptions still exist
    //  after adding/removing the UseCase.
    @Test
    fun addUseCase_requestOptionsShouldSetToCamera(): Unit = runBlocking {
        // Arrange.
        bindUseCase(imageAnalysis)
        arrangeRequestOptions()

        // Act.
        withContext(Dispatchers.Main) { camera.addUseCases(listOf(imageCapture)) }

        // Assert. Attaching a new UseCase should not change the RequestOptions that we set the
        // UseCaseCamera, The CaptureRequest after the new UseCase is attached should have the
        // same RequestOptions as before. The verify block will verify the CaptureRequest has the
        // same RequestOptions as we arranged.
        verifyRequestOptions()
    }

    // TODO: test all public API of the CameraControl to ensure the RequestOptions still exist
    //  after adding/removing the UseCase.
    @Test
    fun removeUseCase_requestOptionsShouldSetToCamera(): Unit = runBlocking {
        // Arrange.
        bindUseCase(imageAnalysis, imageCapture)
        arrangeRequestOptions()

        // Act.
        withContext(Dispatchers.Main) { camera.removeUseCases(listOf(imageCapture)) }

        // Assert. Removing one of the UseCases (not all) should not change the
        // RequestOptions that we set the UseCaseCamera, the CaptureRequest after the UseCase
        // removal should have the same RequestOptions as before. The verify block will verify
        // the CaptureRequest has the same RequestOptions as we arranged.
        verifyRequestOptions()
    }

    @Test
    fun setFlashModeAuto_aeModeSetAndRequestUpdated(): Unit = runBlocking {
        assumeTrue(hasFlashUnit)
        bindUseCase(imageAnalysis)
        cameraControl.flashMode = ImageCapture.FLASH_MODE_AUTO

        waitForResult(captureCount = 60)
            .verify(
                { requestMeta: RequestMetadata, _ ->
                    requestMeta.isAeMode(CONTROL_AE_MODE_ON_AUTO_FLASH)
                },
                TIMEOUT,
            )
        Truth.assertThat(cameraControl.flashMode).isEqualTo(ImageCapture.FLASH_MODE_AUTO)
    }

    @Test
    fun setFlashModeOff_aeModeSetAndRequestUpdated(): Unit = runBlocking {
        assumeTrue(hasFlashUnit)
        bindUseCase(imageAnalysis)
        cameraControl.flashMode = ImageCapture.FLASH_MODE_OFF

        waitForResult(captureCount = 60)
            .verify(
                { requestMeta: RequestMetadata, _ -> requestMeta.isAeMode(CONTROL_AE_MODE_ON) },
                TIMEOUT,
            )
        Truth.assertThat(cameraControl.flashMode).isEqualTo(ImageCapture.FLASH_MODE_OFF)
    }

    @Test
    fun setFlashModeOn_aeModeSetAndRequestUpdated(): Unit = runBlocking {
        assumeTrue(hasFlashUnit)
        bindUseCase(imageAnalysis)
        cameraControl.flashMode = ImageCapture.FLASH_MODE_ON

        waitForResult(captureCount = 60)
            .verify(
                { requestMeta: RequestMetadata, _ ->
                    requestMeta.isAeMode(CONTROL_AE_MODE_ON_ALWAYS_FLASH)
                },
                TIMEOUT,
            )
        Truth.assertThat(cameraControl.flashMode).isEqualTo(ImageCapture.FLASH_MODE_ON)
    }

    @Test
    fun enableTorch_aeModeSetAndRequestUpdated(): Unit = runBlocking {
        assumeTrue(hasFlashUnit)
        bindUseCase(imageAnalysis)
        cameraControl.enableTorch(true).await()

        waitForResult(captureCount = 30)
            .verify(
                { requestMeta: RequestMetadata, frameInfo: FrameInfo ->
                    frameInfo.requestMetadata[FLASH_MODE] == FLASH_MODE_TORCH &&
                        requestMeta.isAeMode(CONTROL_AE_MODE_ON)
                },
                TIMEOUT,
            )
    }

    @Test
    fun disableTorchFlashModeAuto_aeModeSetAndRequestUpdated(): Unit = runBlocking {
        assumeTrue(hasFlashUnit)
        bindUseCase(imageAnalysis)
        cameraControl.flashMode = ImageCapture.FLASH_MODE_AUTO
        cameraControl.enableTorch(false).await()

        waitForResult(captureCount = 30)
            .verify(
                { requestMeta: RequestMetadata, frameInfo: FrameInfo ->
                    frameInfo.requestMetadata[FLASH_MODE] != FLASH_MODE_TORCH &&
                        requestMeta.isAeMode(CONTROL_AE_MODE_ON_AUTO_FLASH)
                },
                TIMEOUT,
            )
    }

    @Test
    @SdkSuppress(minSdkVersion = 35)
    fun enableLowLightBoost_aeModeSetAndRequestUpdated(): Unit = runBlocking {
        assumeTrue(camera.cameraInfo.isLowLightBoostSupported)
        bindUseCase(imageAnalysis)
        cameraControl.enableLowLightBoostAsync(true).await()

        waitForResult(captureCount = 30)
            .verify(
                { requestMeta: RequestMetadata, frameInfo: FrameInfo ->
                    requestMeta.isAeMode(CONTROL_AE_MODE_ON_LOW_LIGHT_BOOST_BRIGHTNESS_PRIORITY) &&
                        frameInfo.requestMetadata[FLASH_MODE] == FLASH_MODE_OFF
                },
                TIMEOUT,
            )
    }

    @Test
    @SdkSuppress(minSdkVersion = 35)
    fun disableLowLightBoostFlashModeAuto_aeModeSetAndRequestUpdated(): Unit = runBlocking {
        assumeTrue(camera.cameraInfo.isLowLightBoostSupported)
        bindUseCase(imageAnalysis)
        cameraControl.flashMode = ImageCapture.FLASH_MODE_AUTO
        cameraControl.enableLowLightBoostAsync(false).await()

        waitForResult(captureCount = 30)
            .verify(
                { requestMeta: RequestMetadata, _ ->
                    requestMeta.isAeMode(CONTROL_AE_MODE_ON_AUTO_FLASH)
                },
                TIMEOUT,
            )
    }

    @Test
    fun startFocusAndMetering_3ARegionsUpdated() = runBlocking {
        assumeTrue(
            characteristics.getMaxRegionCount(CONTROL_MAX_REGIONS_AF) > 0 ||
                characteristics.getMaxRegionCount(CONTROL_MAX_REGIONS_AE) > 0 ||
                characteristics.getMaxRegionCount(CONTROL_MAX_REGIONS_AWB) > 0
        )
        val factory = SurfaceOrientedMeteringPointFactory(1.0f, 1.0f)
        val action = FocusMeteringAction.Builder(factory.createPoint(0f, 0f)).build()
        bindUseCase(imageAnalysis)

        // Act.
        cameraControl.startFocusAndMetering(action).await()

        // Assert. Here we verify only 3A region count is correct.
        val expectedAfCount =
            characteristics.getMaxRegionCount(CONTROL_MAX_REGIONS_AF).coerceAtMost(1)
        val expectedAeCount =
            characteristics.getMaxRegionCount(CONTROL_MAX_REGIONS_AE).coerceAtMost(1)
        val expectedAwbCount =
            characteristics.getMaxRegionCount(CONTROL_MAX_REGIONS_AWB).coerceAtMost(1)
        waitForResult(captureCount = 60)
            .verify(
                { requestMeta: RequestMetadata, _ ->
                    // some devices may have a 0 weight region added by default, so
                    // weightedRegionCount

                    val afRegionMatched =
                        requestMeta
                            .getOrDefault(CONTROL_AF_REGIONS, emptyArray())
                            .weightedRegionCount == expectedAfCount

                    val aeRegionMatched =
                        requestMeta
                            .getOrDefault(CONTROL_AE_REGIONS, emptyArray())
                            .weightedRegionCount == expectedAeCount

                    val awbRegionMatched =
                        requestMeta
                            .getOrDefault(CONTROL_AWB_REGIONS, emptyArray())
                            .weightedRegionCount == expectedAwbCount

                    afRegionMatched && aeRegionMatched && awbRegionMatched
                },
                TIMEOUT,
            )
    }

    @Test
    fun cancelFocusAndMetering_3ARegionsReset() = runBlocking {
        assumeTrue(
            characteristics.getMaxRegionCount(CONTROL_MAX_REGIONS_AF) > 0 ||
                characteristics.getMaxRegionCount(CONTROL_MAX_REGIONS_AE) > 0 ||
                characteristics.getMaxRegionCount(CONTROL_MAX_REGIONS_AWB) > 0
        )
        val factory = SurfaceOrientedMeteringPointFactory(1.0f, 1.0f)
        val action = FocusMeteringAction.Builder(factory.createPoint(0f, 0f)).build()
        bindUseCase(imageAnalysis)

        // Act.
        cameraControl.startFocusAndMetering(action).await()
        cameraControl.cancelFocusAndMetering().await()

        // Assert. Supported regions are reset to METERING_REGIONS_DEFAULT, while unsupported
        // regions remain untouched without any weighted metering rectangles.
        waitForResult(captureCount = 60)
            .verify(
                { requestMeta: RequestMetadata, _ ->
                    requestMeta.isDefaultRegion(CONTROL_AF_REGIONS, CONTROL_MAX_REGIONS_AF) &&
                        requestMeta.isDefaultRegion(CONTROL_AE_REGIONS, CONTROL_MAX_REGIONS_AE) &&
                        requestMeta.isDefaultRegion(CONTROL_AWB_REGIONS, CONTROL_MAX_REGIONS_AWB)
                },
                TIMEOUT,
            )
    }

    @Test
    fun setTemplatePreview_afModeToContinuousPicture() = runBlocking {
        assumeTrue(
            "Device does not support continuous picture AF mode, ignore the test",
            characteristics.isAfModeSupported(CONTROL_AF_MODE_CONTINUOUS_PICTURE),
        )

        bindUseCase(createPreview())

        // Assert. Verify the afMode.
        waitForResult(captureCount = 60)
            .verify(
                { requestMeta: RequestMetadata, _ ->
                    requestMeta.isAfMode(CONTROL_AF_MODE_CONTINUOUS_PICTURE)
                },
                TIMEOUT,
            )
    }

    @Test
    fun setTemplateRecord_afModeToContinuousVideo() = runBlocking {
        assumeTrue(
            "Device does not support continuous video AF mode, ignore the test",
            characteristics.isAfModeSupported(CONTROL_AF_MODE_CONTINUOUS_VIDEO),
        )

        bindUseCase(createFakeRecordingUseCase())

        // Assert. Verify the afMode.
        waitForResult(captureCount = 60)
            .verify(
                { requestMeta: RequestMetadata, _ ->
                    requestMeta.isAfMode(CONTROL_AF_MODE_CONTINUOUS_VIDEO)
                },
                TIMEOUT,
            )
    }

    @Test
    fun setZoomRatio_operationCanceledExceptionIfNoUseCase() {
        val ratio = camera.getMaxSupportedZoomRatio()
        assertFutureFailedWithOperationCancellation(cameraControl.setZoomRatio(ratio))
    }

    @Test
    fun enableAndDisableTorch_underFlashModesAndRapidToggles_neverSubmitsConflictingAeFlash():
        Unit = runBlocking {
        assumeTrue(hasFlashUnit)
        bindUseCase(imageAnalysis)
        withAeFlashConflictMonitor {
            val flashModes = listOf(ImageCapture.FLASH_MODE_ON, ImageCapture.FLASH_MODE_AUTO)
            for (flashMode in flashModes) {
                val expectedAeMode =
                    if (flashMode == ImageCapture.FLASH_MODE_ON) {
                        CONTROL_AE_MODE_ON_ALWAYS_FLASH
                    } else {
                        CONTROL_AE_MODE_ON_AUTO_FLASH
                    }
                cameraControl.flashMode = flashMode
                waitForResult(captureCount = 60)
                    .verify(
                        { requestMeta, _ ->
                            requestMeta.isAeMode(expectedAeMode) &&
                                requestMeta[FLASH_MODE] == FLASH_MODE_OFF
                        },
                        TIMEOUT,
                    )

                repeat(3) {
                    cameraControl.enableTorch(true).await()
                    waitForResult(captureCount = 30)
                        .verify(
                            { requestMeta, _ ->
                                requestMeta.isAeMode(CONTROL_AE_MODE_ON) &&
                                    requestMeta[FLASH_MODE] == FLASH_MODE_TORCH
                            },
                            TIMEOUT,
                        )

                    cameraControl.enableTorch(false).await()
                    waitForResult(captureCount = 30)
                        .verify(
                            { requestMeta, _ ->
                                requestMeta.isAeMode(expectedAeMode) &&
                                    requestMeta[FLASH_MODE] == FLASH_MODE_OFF
                            },
                            TIMEOUT,
                        )
                }

                // Rapid back-to-back unawaited toggles ending in OFF.
                cameraControl.enableTorch(true)
                cameraControl.enableTorch(false)
                cameraControl.enableTorch(true)
                cameraControl.enableTorch(false).await()
                waitForResult(captureCount = 60)
                    .verify(
                        { requestMeta, _ ->
                            requestMeta.isAeMode(expectedAeMode) &&
                                requestMeta[FLASH_MODE] == FLASH_MODE_OFF
                        },
                        TIMEOUT,
                    )
            }
        }
    }

    @Test
    fun enableTorchInterleavedWithFocusAndMetering_underFlashOn_neverSubmitsConflictingAeFlash():
        Unit = runBlocking {
        assumeTrue(hasFlashUnit)
        assumeTrue(
            characteristics.getMaxRegionCount(CONTROL_MAX_REGIONS_AF) > 0 ||
                characteristics.getMaxRegionCount(CONTROL_MAX_REGIONS_AE) > 0 ||
                characteristics.getMaxRegionCount(CONTROL_MAX_REGIONS_AWB) > 0
        )
        bindUseCase(imageAnalysis)
        withAeFlashConflictMonitor {
            cameraControl.flashMode = ImageCapture.FLASH_MODE_ON
            val factory = SurfaceOrientedMeteringPointFactory(1.0f, 1.0f)
            val action = FocusMeteringAction.Builder(factory.createPoint(0.5f, 0.5f)).build()

            val focusFuture = cameraControl.startFocusAndMetering(action)
            cameraControl.enableTorch(true).await()
            runCatching { focusFuture[TIMEOUT, TimeUnit.MILLISECONDS] }
            cameraControl.cancelFocusAndMetering().await()
            cameraControl.enableTorch(false).await()

            waitForResult(captureCount = 60)
                .verify(
                    { requestMeta, _ ->
                        requestMeta.isAeMode(CONTROL_AE_MODE_ON_ALWAYS_FLASH) &&
                            requestMeta[FLASH_MODE] == FLASH_MODE_OFF
                    },
                    TIMEOUT,
                )
        }
    }

    @Test
    fun partialRebindAndFullUnbind_withTorchAndFlashOn_neverSubmitsConflictingAeFlash(): Unit =
        runBlocking {
            assumeTrue(hasFlashUnit)
            bindUseCase(createPreview(), imageAnalysis)
            withAeFlashConflictMonitor {
                cameraControl.flashMode = ImageCapture.FLASH_MODE_ON
                cameraControl.enableTorch(true).await()
                waitForResult(captureCount = 30)
                    .verify(
                        { requestMeta, _ ->
                            requestMeta.isAeMode(CONTROL_AE_MODE_ON) &&
                                requestMeta[FLASH_MODE] == FLASH_MODE_TORCH
                        },
                        TIMEOUT,
                    )

                // Partial re-bind: add ImageCapture (FLASH_MODE_ON) while torch ON + FLASH_MODE_ON.
                val flashOnImageCapture =
                    ImageCapture.Builder().setFlashMode(ImageCapture.FLASH_MODE_ON).build()
                withContext(Dispatchers.Main) { camera.addUseCases(listOf(flashOnImageCapture)) }
                waitForResult(captureCount = 60)
                    .verify(
                        { requestMeta, _ ->
                            requestMeta.isAeMode(CONTROL_AE_MODE_ON) &&
                                requestMeta[FLASH_MODE] == FLASH_MODE_TORCH
                        },
                        TIMEOUT,
                    )

                // Partial re-bind: remove ImageCapture, then disable torch.
                withContext(Dispatchers.Main) { camera.removeUseCases(listOf(flashOnImageCapture)) }
                cameraControl.enableTorch(false).await()
                waitForResult(captureCount = 60)
                    .verify(
                        { requestMeta, _ ->
                            requestMeta.isAeMode(CONTROL_AE_MODE_ON_ALWAYS_FLASH) &&
                                requestMeta[FLASH_MODE] == FLASH_MODE_OFF
                        },
                        TIMEOUT,
                    )

                // Full unbind and fresh re-bind.
                withContext(Dispatchers.Main) { camera.removeUseCases(camera.useCases) }
                withContext(Dispatchers.Main) {
                    camera.addUseCases(listOf(createPreview(), imageAnalysis))
                }
                cameraControl.flashMode = ImageCapture.FLASH_MODE_ON
                cameraControl.enableTorch(true).await()
                cameraControl.enableTorch(false).await()
                waitForResult(captureCount = 60)
                    .verify(
                        { requestMeta, _ ->
                            requestMeta.isAeMode(CONTROL_AE_MODE_ON_ALWAYS_FLASH) &&
                                requestMeta[FLASH_MODE] == FLASH_MODE_OFF
                        },
                        TIMEOUT,
                    )
            }
        }

    @Test
    fun enableTorch_withCamera2InteropAeModeOff_preservesAeOffAndTorch(): Unit = runBlocking {
        assumeTrue(hasFlashUnit)
        assumeTrue(characteristics.isAeModeSupported(CONTROL_AE_MODE_OFF))
        bindUseCase(imageAnalysis)
        withAeFlashConflictMonitor {
            cameraControl.camera2cameraControl
                .setCaptureRequestOptions(
                    CaptureRequestOptions.Builder()
                        .setCaptureRequestOption(CONTROL_AE_MODE, CONTROL_AE_MODE_OFF)
                        .build()
                )
                .await()
            cameraControl.enableTorch(true).await()
            waitForResult(captureCount = 60)
                .verify(
                    { requestMeta, _ ->
                        requestMeta[CONTROL_AE_MODE] == CONTROL_AE_MODE_OFF &&
                            requestMeta[FLASH_MODE] == FLASH_MODE_TORCH
                    },
                    TIMEOUT,
                )
            cameraControl.enableTorch(false).await()
            cameraControl.camera2cameraControl.clearCaptureRequestOptions().await()
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = 35)
    fun setTorchStrengthLevel_underFlashOn_appliesStrengthWithoutConflictingAeFlash(): Unit =
        runBlocking {
            assumeTrue(hasFlashUnit)
            bindUseCase(imageAnalysis)
            assumeTrue(
                camera.cameraInfo.isTorchStrengthSupported &&
                    camera.cameraInfo.maxTorchStrengthLevel > 1
            )
            val targetStrength = camera.cameraInfo.maxTorchStrengthLevel
            val wrongStrengths = ConcurrentHashMap.newKeySet<String>()
            val sawTargetStrength = AtomicBoolean(false)
            withAeFlashConflictMonitor(
                onRequest = { requestMetadata, frameNumber ->
                    if (requestMetadata[FLASH_MODE] == FLASH_MODE_TORCH) {
                        val strength = requestMetadata[CaptureRequest.FLASH_STRENGTH_LEVEL]
                        if (strength == targetStrength) {
                            sawTargetStrength.set(true)
                        } else {
                            wrongStrengths.add("frame=$frameNumber strength=$strength")
                        }
                    }
                }
            ) {
                cameraControl.flashMode = ImageCapture.FLASH_MODE_ON
                // Call setTorchStrengthLevel on main thread so LiveData updates synchronously
                // before enableTorch(true) reads torchStrengthLiveData.value.
                withContext(Dispatchers.Main) {
                        cameraControl.setTorchStrengthLevel(targetStrength)
                    }
                    .await()
                cameraControl.enableTorch(true).await()
                waitForResult(captureCount = 60)
                    .verify(
                        { requestMeta, _ ->
                            requestMeta.isAeMode(CONTROL_AE_MODE_ON) &&
                                requestMeta[FLASH_MODE] == FLASH_MODE_TORCH &&
                                requestMeta[CaptureRequest.FLASH_STRENGTH_LEVEL] == targetStrength
                        },
                        TIMEOUT,
                    )
                cameraControl.enableTorch(false).await()
                waitForResult(captureCount = 60)
                    .verify(
                        { requestMeta, _ ->
                            requestMeta.isAeMode(CONTROL_AE_MODE_ON_ALWAYS_FLASH) &&
                                requestMeta[FLASH_MODE] == FLASH_MODE_OFF
                        },
                        TIMEOUT,
                    )
            }

            Truth.assertWithMessage("Torch frames with unexpected strength: $wrongStrengths")
                .that(wrongStrengths)
                .isEmpty()
            Truth.assertThat(sawTargetStrength.get()).isTrue()
        }

    private suspend fun withAeFlashConflictMonitor(
        onRequest: ((RequestMetadata, Long) -> Unit)? = null,
        block: suspend () -> Unit,
    ) {
        val conflicts = ConcurrentHashMap.newKeySet<String>()
        val listener =
            object : Request.Listener {
                private fun inspect(requestMetadata: RequestMetadata, frameNumber: Long) {
                    val aeMode = requestMetadata[CONTROL_AE_MODE]
                    val flashMode = requestMetadata[FLASH_MODE]
                    if (
                        flashMode == FLASH_MODE_TORCH &&
                            aeMode != null &&
                            aeMode != CONTROL_AE_MODE_ON &&
                            aeMode != CONTROL_AE_MODE_OFF
                    ) {
                        conflicts.add(
                            "frame=$frameNumber repeating=${requestMetadata.repeating} " +
                                "ae=$aeMode flash=$flashMode"
                        )
                    }
                    onRequest?.invoke(requestMetadata, frameNumber)
                }

                override fun onStarted(
                    requestMetadata: RequestMetadata,
                    frameNumber: CameraFrameNumber,
                    timestamp: CameraTimestamp,
                ) {
                    inspect(requestMetadata, frameNumber.value)
                }

                override fun onFailed(
                    requestMetadata: RequestMetadata,
                    frameNumber: CameraFrameNumber,
                    requestFailure: RequestFailure,
                ) {
                    inspect(requestMetadata, frameNumber.value)
                }

                override fun onRequestSequenceAborted(requestMetadata: RequestMetadata) {
                    inspect(requestMetadata, -1L)
                }

                override fun onTotalCaptureResult(
                    requestMetadata: RequestMetadata,
                    frameNumber: CameraFrameNumber,
                    totalCaptureResult: FrameInfo,
                ) {
                    inspect(requestMetadata, frameNumber.value)
                }
            }
        comboListener.addListener(listener, CameraXExecutors.directExecutor())
        try {
            block()
        } finally {
            comboListener.removeListener(listener)
        }
        Truth.assertWithMessage("Conflicting (AE, FLASH) requests: $conflicts")
            .that(conflicts)
            .isEmpty()
    }

    private fun <T> assertFutureFailedWithOperationCancellation(future: ListenableFuture<T>) {
        Assert.assertThrows(ExecutionException::class.java) { future[3, TimeUnit.SECONDS] }
            .apply {
                Truth.assertThat(cause)
                    .isInstanceOf(CameraControl.OperationCanceledException::class.java)
            }
    }

    private fun CameraCharacteristics.getMaxRegionCount(
        optionMaxRegions: CameraCharacteristics.Key<Int>
    ) = get(optionMaxRegions) ?: 0

    private suspend fun arrangeRequestOptions() {
        cameraControl.setExposureCompensationIndex(1)
        cameraControl.setZoomRatio(camera.getMaxSupportedZoomRatio())
        testEffectMode?.let { effectMode ->
            cameraControl.camera2cameraControl
                .setCaptureRequestOptions(
                    CaptureRequestOptions.Builder()
                        .setCaptureRequestOption(CONTROL_EFFECT_MODE, effectMode)
                        .build()
                )
                .await()
        }

        // Ensure the requests are already set to the CaptureRequest.
        waitForResult()
            .verify(
                { captureRequest: RequestMetadata, _ ->
                    // Ensure the EV working before testing
                    assumeThat(
                        "EV Request doesn't set to CaptureRequest, ignore the test",
                        captureRequest.request[CONTROL_AE_EXPOSURE_COMPENSATION],
                        equalTo(1),
                    )

                    // Ensure the Camera2Interop working before testing
                    if (testEffectMode != null) {
                        assumeThat(
                            "Camera2Interop Request doesn't set to CaptureRequest, ignore the test",
                            captureRequest.request[CONTROL_EFFECT_MODE],
                            equalTo(testEffectMode),
                        )
                    }

                    // Ensure the Zoom working before testing
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        assumeThat(
                            "Zoom Request doesn't set to CaptureRequest, ignore the test",
                            captureRequest.request[CONTROL_ZOOM_RATIO],
                            notNullValue(),
                        )
                    } else {
                        assumeThat(
                            "Zoom Request doesn't set to CaptureRequest, ignore the test",
                            captureRequest.request[SCALER_CROP_REGION],
                            notNullValue(),
                        )
                    }
                    return@verify true
                },
                TIMEOUT,
            )
    }

    private fun Camera.getTestEffectMode(): Int? {
        return Camera2CameraInfo.from(cameraInfo)
            .getCameraCharacteristic(CameraCharacteristics.CONTROL_AVAILABLE_EFFECTS)
            ?.getOrNull(0)
    }

    private fun Camera.getMaxSupportedZoomRatio(): Float {
        return cameraInfo.toCameraInfoAdapter().zoomState.value!!.maxZoomRatio
    }

    private suspend fun verifyRequestOptions() {
        waitForResult(captureCount = 30)
            .verify(
                { metadata: RequestMetadata, _ ->
                    val checkEV = metadata.request[CONTROL_AE_EXPOSURE_COMPENSATION] == 1
                    val checkEffectMode =
                        testEffectMode?.let { metadata.request[CONTROL_EFFECT_MODE] == it } != false
                    val checkZoom =
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                            metadata.request[CONTROL_ZOOM_RATIO] != null
                        } else {
                            metadata.request[SCALER_CROP_REGION] != null
                        }

                    checkEV && checkEffectMode && checkZoom
                },
                TIMEOUT,
            )
    }

    private fun waitForResult(captureCount: Int = 1): VerifyResultListener =
        VerifyResultListener(captureCount).also {
            comboListener.addListener(it, Dispatchers.Default.asExecutor())
        }

    private fun bindUseCase(vararg useCases: UseCase) {
        camera = CameraUtil.createCameraAndAttachUseCase(context, cameraSelector, *useCases)
        cameraControl = camera.cameraControl.toCameraControlAdapter()
        comboListener = cameraControl.camera2cameraControl.requestListener
    }

    private fun createFakeRecordingUseCase(): FakeUseCase {
        return FakeTestUseCase(
                FakeUseCaseConfig.Builder().setTargetName("FakeRecordingUseCase").useCaseConfig
            )
            .apply { initAndActive() }
    }

    private class FakeTestUseCase(config: FakeUseCaseConfig) : FakeUseCase(config) {

        val deferrableSurface =
            object : DeferrableSurface() {
                init {
                    terminationFuture.addListener({ cleanUp() }, Dispatchers.IO.asExecutor())
                }

                private val surfaceTexture =
                    SurfaceTexture(0).also { it.setDefaultBufferSize(640, 480) }
                val testSurface = Surface(surfaceTexture)

                override fun provideSurface(): ListenableFuture<Surface> {
                    return Futures.immediateFuture(testSurface)
                }

                fun cleanUp() {
                    testSurface.release()
                    surfaceTexture.release()
                }
            }

        fun initAndActive() {
            val sessionConfigBuilder =
                SessionConfig.Builder().apply {
                    setTemplateType(CameraDevice.TEMPLATE_RECORD)
                    addSurface(deferrableSurface)
                }

            updateSessionConfig(listOf(sessionConfigBuilder.build()))
            notifyActive()
        }

        override fun onUnbind() {
            super.onUnbind()
            deferrableSurface.close()
        }
    }

    private suspend fun createPreview(): Preview =
        Preview.Builder().build().also { preview ->
            withContext(Dispatchers.Main) { preview.surfaceProvider = getSurfaceProvider() }
        }

    private fun getSurfaceProvider(): Preview.SurfaceProvider {
        return SurfaceTextureProvider.createSurfaceTextureProvider(
            object : SurfaceTextureProvider.SurfaceTextureCallback {
                override fun onSurfaceTextureReady(
                    surfaceTexture: SurfaceTexture,
                    resolution: Size,
                ) {
                    // No-op
                }

                override fun onSafeToRelease(surfaceTexture: SurfaceTexture) {
                    surfaceTexture.release()
                }
            }
        )
    }

    private fun RequestMetadata.isAfMode(afMode: Int): Boolean {
        return if (characteristics.isAfModeSupported(afMode)) {
            get(CONTROL_AF_MODE) == afMode
        } else {
            val fallbackMode =
                if (characteristics.isAfModeSupported(CONTROL_AF_MODE_CONTINUOUS_PICTURE)) {
                    CONTROL_AF_MODE_CONTINUOUS_PICTURE
                } else if (characteristics.isAfModeSupported(CONTROL_AF_MODE_AUTO)) {
                    CONTROL_AF_MODE_AUTO
                } else {
                    CONTROL_AF_MODE_OFF
                }
            get(CONTROL_AF_MODE) == fallbackMode
        }
    }

    private fun RequestMetadata.isAeMode(aeMode: Int): Boolean {
        val aeQuirkEnabled =
            camera.getCameraQuirks().contains(ImageCaptureFailWithAutoFlashQuirk::class.java) ||
                DeviceQuirks[CrashWhenTakingPhotoWithAutoFlashAEModeQuirk::class.java] != null
        val aeModeCorrected =
            if (aeQuirkEnabled) AutoFlashAEModeDisablerImpl.getCorrectedAeMode(aeMode) else aeMode

        return if (characteristics.isAeModeSupported(aeModeCorrected)) {
            get(CONTROL_AE_MODE) == aeModeCorrected
        } else {
            val fallbackMode =
                if (characteristics.isAeModeSupported(CONTROL_AE_MODE_ON)) {
                    CONTROL_AE_MODE_ON
                } else {
                    CONTROL_AE_MODE_OFF
                }
            get(CONTROL_AE_MODE) == fallbackMode
        }
    }

    private fun Camera.getCameraQuirks(): Quirks {
        return cameraInfo.toCameraInfoAdapter().cameraQuirks
    }

    private fun CameraCharacteristics.isAfModeSupported(afMode: Int) =
        (get(CONTROL_AF_AVAILABLE_MODES) ?: intArrayOf(-1)).contains(afMode)

    private fun CameraCharacteristics.isAeModeSupported(aeMode: Int) =
        (get(CONTROL_AE_AVAILABLE_MODES) ?: intArrayOf(-1)).contains(aeMode)

    private fun RequestMetadata.isDefaultRegion(
        regionKey: CaptureRequest.Key<Array<MeteringRectangle>>,
        maxRegionsKey: CameraCharacteristics.Key<Int>,
    ): Boolean {
        val regions = getOrDefault(regionKey, emptyArray())
        return if (characteristics.getMaxRegionCount(maxRegionsKey) > 0) {
            regions.contentEquals(CameraGraph.Constants3A.METERING_REGIONS_DEFAULT)
        } else {
            // Unsupported 3A regions are not overwritten on cancel (b/579150337); some devices
            // populate a 0-weight region in TEMPLATE_PREVIEW by default.
            regions.weightedRegionCount == 0
        }
    }

    /** Returns the number of metering regions whose weight is greater than 0. */
    private val Array<MeteringRectangle>.weightedRegionCount: Int
        get() {
            var count = 0
            forEach { count += if (it.meteringWeight != 0) 1 else 0 }
            return count
        }
}
