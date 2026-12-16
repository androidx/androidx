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

package androidx.camera.integration.extensions.util

import android.content.Context
import android.graphics.ImageFormat
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraExtensionCharacteristics
import android.hardware.camera2.CameraExtensionSession
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.TotalCaptureResult
import android.hardware.camera2.params.ExtensionSessionConfiguration
import android.hardware.camera2.params.OutputConfiguration
import android.media.Image
import android.media.ImageReader
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Surface
import androidx.annotation.RequiresApi
import androidx.camera.integration.extensions.utils.Camera2ExtensionsUtil
import androidx.camera.integration.extensions.utils.Camera2ExtensionsUtil.AVAILABLE_CAMERA2_EXTENSION_MODES
import androidx.camera.integration.extensions.utils.CameraIdExtensionModePair
import androidx.camera.testing.impl.CameraUtil
import androidx.camera.testing.impl.LabTestRule
import androidx.camera.testing.impl.SurfaceTextureProvider
import androidx.concurrent.futures.await
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assume.assumeTrue

@RequiresApi(31)
object Camera2ExtensionsTestUtil {
    private const val TAG = "Camera2ExtTestUtil"
    private const val LAB_STRESS_TEST_OPERATION_REPEAT_COUNT = 10
    private const val STRESS_TEST_OPERATION_REPEAT_COUNT = 3
    private const val CAMERA_CLOSE_TIMEOUT_MS = 5_000L
    private const val CAPTURE_TIMEOUT_MS = 15_000L
    const val EXTENSION_NOT_FOUND = -1

    // Serialize Camera2 extension callbacks onto one thread so CameraCaptureSessionImpl state
    // callbacks do not race on a multi-threaded executor and trigger TaskDrainer collisions
    // (b/588423193, b/425453656).
    private val camera2CallbackExecutor: Executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "Camera2ExtensionsTestCallbackThread")
    }

    /** Returns whether the target device is excluded for extensions test */
    @JvmStatic
    fun isTargetDeviceExcludedForExtensionsTest(): Boolean {
        // Skips Cuttlefish device since actually it is not a real marketing device which supports
        // extensions and it will cause pre-submit failures.
        return !Build.MODEL.contains("Cuttlefish", true)
    }

    @JvmStatic
    fun getStressTestRepeatingCount() =
        if (LabTestRule.isInLabTest()) {
            LAB_STRESS_TEST_OPERATION_REPEAT_COUNT
        } else {
            STRESS_TEST_OPERATION_REPEAT_COUNT
        }

    /** Gets a list of all camera id and extension mode combinations. */
    @JvmStatic
    fun getAllCameraIdExtensionModeCombinations(
        context: Context = ApplicationProvider.getApplicationContext()
    ): List<CameraIdExtensionModePair> =
        CameraUtil.getBackwardCompatibleCameraIdListOrThrow()
            .flatMap { cameraId ->
                AVAILABLE_CAMERA2_EXTENSION_MODES.map { extensionMode ->
                    CameraIdExtensionModePair(cameraId, extensionMode)
                }
            }
            .filter {
                Camera2ExtensionsUtil.isCamera2ExtensionModeSupported(
                    context,
                    it.cameraId,
                    it.extensionMode,
                )
            }

    suspend fun assertCanOpenExtensionsSession(
        cameraManager: CameraManager,
        cameraId: String,
        extensionMode: Int,
        verifyOutput: Boolean = false,
    ) {
        val extensionsCharacteristics = cameraManager.getCameraExtensionCharacteristics(cameraId)
        assumeCameraExtensionSupported(cameraManager, cameraId, extensionMode)

        // Preview surface
        val previewSize =
            extensionsCharacteristics
                .getExtensionSupportedSizes(extensionMode, SurfaceTexture::class.java)
                .maxBy { it.width * it.height }
        val deferredPreviewFrame = CompletableDeferred<SurfaceTexture>()

        var surfaceTextureHolder: SurfaceTextureProvider.SurfaceTextureHolder? = null
        var previewSurface: Surface? = null
        var imageReader: ImageReader? = null
        var captureSurface: Surface? = null
        var cameraDevice: CameraDevice? = null
        val cameraClosed = CompletableDeferred<Unit>()
        var extensionSession: CameraExtensionSession? = null

        try {
            // Some OEM requires frames drain (updateTexImage being invoked) in SurfaceTexture,
            // otherwise it might cause still capture to fail.
            surfaceTextureHolder =
                SurfaceTextureProvider.createAutoDrainingSurfaceTextureAsync(
                        previewSize.width,
                        previewSize.height,
                        {
                            if (!deferredPreviewFrame.isCompleted) {
                                deferredPreviewFrame.complete(it)
                            }
                        },
                    )
                    .await()
            previewSurface = Surface(surfaceTextureHolder.surfaceTexture)

            // Still capture surface
            imageReader = createCaptureImageReader(extensionsCharacteristics, extensionMode)
            captureSurface = imageReader.surface

            cameraDevice = openCameraDevice(cameraManager, cameraId, cameraClosed)
            val outputConfigurationPreview = OutputConfiguration(previewSurface!!)
            val outputConfigurationCapture = OutputConfiguration(captureSurface!!)
            extensionSession =
                openExtensionSession(
                    cameraDevice,
                    extensionMode,
                    listOf(outputConfigurationPreview, outputConfigurationCapture),
                )
            assertThat(extensionSession).isNotNull()

            val builder = cameraDevice.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW)
            builder.addTarget(previewSurface)

            extensionSession.setRepeatingRequest(
                builder.build(),
                camera2CallbackExecutor,
                object : CameraExtensionSession.ExtensionCaptureCallback() {
                    override fun onCaptureSequenceCompleted(
                        session: CameraExtensionSession,
                        sequenceId: Int,
                    ) {}

                    override fun onCaptureStarted(
                        session: CameraExtensionSession,
                        request: CaptureRequest,
                        timestamp: Long,
                    ) {}

                    override fun onCaptureProcessStarted(
                        session: CameraExtensionSession,
                        request: CaptureRequest,
                    ) {}

                    override fun onCaptureFailed(
                        session: CameraExtensionSession,
                        request: CaptureRequest,
                    ) {}

                    override fun onCaptureSequenceAborted(
                        session: CameraExtensionSession,
                        sequenceId: Int,
                    ) {}

                    override fun onCaptureResultAvailable(
                        session: CameraExtensionSession,
                        request: CaptureRequest,
                        result: TotalCaptureResult,
                    ) {}
                },
            )

            if (verifyOutput) {
                withTimeout(CAPTURE_TIMEOUT_MS) { deferredPreviewFrame.await() }
                takePicture(cameraDevice, extensionSession, imageReader).use { image ->
                    assertThat(image).isNotNull()
                }
            }
        } finally {
            runCatching { extensionSession?.close() }
            cameraDevice?.let { closeCameraDeviceAndAwait(it, cameraClosed) }
            imageReader?.close()
            previewSurface?.release()
            captureSurface?.release()
            surfaceTextureHolder?.close()
        }
    }

    /**
     * Check if the device supports the [extensionMode] and other extension specific characteristics
     * required for testing. Halt the test if any criteria is not satisfied.
     */
    fun assumeCameraExtensionSupported(
        cameraManager: CameraManager,
        cameraId: String,
        extensionMode: Int,
    ) {
        val extensionsCharacteristics = cameraManager.getCameraExtensionCharacteristics(cameraId)
        assumeTrue(
            Camera2ExtensionsUtil.getSupportedExtensions(cameraManager, cameraId)
                .contains(extensionMode)
        )
        assumeTrue(
            extensionsCharacteristics
                .getExtensionSupportedSizes(extensionMode, SurfaceTexture::class.java)
                .isNotEmpty()
        )
        assumeTrue(
            extensionsCharacteristics
                .getExtensionSupportedSizes(extensionMode, ImageFormat.JPEG)
                .isNotEmpty()
        )
    }

    fun createCaptureImageReader(
        extensionsCharacteristics: CameraExtensionCharacteristics,
        extensionMode: Int,
    ): ImageReader {
        val captureSize =
            extensionsCharacteristics
                .getExtensionSupportedSizes(extensionMode, ImageFormat.JPEG)
                .maxBy { it.width * it.height }
        return ImageReader.newInstance(captureSize.width, captureSize.height, ImageFormat.JPEG, 2)
    }

    /**
     * Opens the camera device and returns the [CameraDevice] instance.
     *
     * @param closedDeferred if non-null, completed on [CameraDevice.StateCallback.onClosed] (or if
     *   opening fails before `onOpened`) so callers can await device close after
     *   [CameraDevice.close].
     */
    suspend fun openCameraDevice(
        cameraManager: CameraManager,
        cameraId: String,
        closedDeferred: CompletableDeferred<Unit>? = null,
    ): CameraDevice {
        val deferred = CompletableDeferred<CameraDevice>()
        cameraManager.openCamera(
            cameraId,
            camera2CallbackExecutor,
            object : CameraDevice.StateCallback() {
                override fun onOpened(cameraDevice: CameraDevice) {
                    deferred.complete(cameraDevice)
                }

                override fun onClosed(camera: CameraDevice) {
                    closedDeferred?.complete(Unit)
                }

                override fun onDisconnected(cameraDevice: CameraDevice) {
                    if (deferred.completeExceptionally(RuntimeException("Camera Disconnected"))) {
                        closedDeferred?.complete(Unit)
                    }
                }

                override fun onError(cameraDevice: CameraDevice, error: Int) {
                    if (
                        deferred.completeExceptionally(
                            RuntimeException("Camera onError(error=$error)")
                        )
                    ) {
                        closedDeferred?.complete(Unit)
                    }
                }
            },
        )
        return deferred.await()
    }

    /**
     * Closes [device] and awaits [closed] (bounded by [CAMERA_CLOSE_TIMEOUT_MS]) so caller-owned
     * `ImageReader` and `Surface` instances are not released while the camera is still closing.
     */
    suspend fun closeCameraDeviceAndAwait(
        device: CameraDevice,
        closed: CompletableDeferred<Unit>,
    ) {
        withContext(NonCancellable) {
            runCatching { device.close() }
            if (withTimeoutOrNull(CAMERA_CLOSE_TIMEOUT_MS) { closed.await() } == null) {
                Log.w(TAG, "Timed out waiting for CameraDevice.onClosed(${device.id})")
            }
        }
    }

    /** Open the [CameraExtensionSession] and return the instance. */
    suspend fun openExtensionSession(
        cameraDevice: CameraDevice,
        extensionMode: Int,
        outputConfigs: List<OutputConfiguration>,
    ): CameraExtensionSession {
        val deferred = CompletableDeferred<CameraExtensionSession>()

        val extensionSessionConfiguration =
            ExtensionSessionConfiguration(
                extensionMode,
                outputConfigs,
                camera2CallbackExecutor,
                object : CameraExtensionSession.StateCallback() {
                    override fun onConfigured(cameraExtensionSession: CameraExtensionSession) {
                        deferred.complete(cameraExtensionSession)
                    }

                    override fun onConfigureFailed(session: CameraExtensionSession) {
                        deferred.completeExceptionally(RuntimeException("onConfigureFailed"))
                    }

                    override fun onClosed(session: CameraExtensionSession) {}
                },
            )
        cameraDevice.createExtensionSession(extensionSessionConfiguration)
        return deferred.await()
    }

    /**
     * Take a picture with the provided [session] and output the contents to the [imageReader]. The
     * latest image written to the [imageReader] is returned.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    suspend fun takePicture(
        cameraDevice: CameraDevice,
        session: CameraExtensionSession,
        imageReader: ImageReader,
    ): Image? {
        val builder = cameraDevice.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE)
        builder.addTarget(imageReader.surface)
        val deferredImage = CompletableDeferred<Image>()
        // Register before capture() so fast vendor frames are never missed.
        imageReader.setOnImageAvailableListener(
            { reader ->
                val image =
                    try {
                        reader.acquireNextImage()
                    } catch (e: IllegalStateException) {
                        // No-op if deferredImage was already settled/cancelled in finally.
                        deferredImage.completeExceptionally(e)
                        null
                    } ?: return@setOnImageAvailableListener
                // complete() races atomically with cancel() in finally: exactly one side owns
                // image.
                if (!deferredImage.complete(image)) {
                    image.close()
                }
            },
            Handler(Looper.getMainLooper()),
        )
        val deferredCapture = CompletableDeferred<Int>()
        var returned = false
        try {
            session.capture(
                builder.build(),
                camera2CallbackExecutor,
                object : CameraExtensionSession.ExtensionCaptureCallback() {
                    override fun onCaptureSequenceCompleted(
                        session: CameraExtensionSession,
                        sequenceId: Int,
                    ) {
                        deferredCapture.complete(sequenceId)
                    }

                    override fun onCaptureStarted(
                        session: CameraExtensionSession,
                        request: CaptureRequest,
                        timestamp: Long,
                    ) {}

                    override fun onCaptureProcessStarted(
                        session: CameraExtensionSession,
                        request: CaptureRequest,
                    ) {}

                    override fun onCaptureFailed(
                        session: CameraExtensionSession,
                        request: CaptureRequest,
                    ) {
                        deferredCapture.completeExceptionally(RuntimeException("onCaptureFailed"))
                    }

                    override fun onCaptureSequenceAborted(
                        session: CameraExtensionSession,
                        sequenceId: Int,
                    ) {
                        deferredCapture.completeExceptionally(
                            RuntimeException("onCaptureSequenceAborted")
                        )
                    }
                },
            )
            withTimeout(CAPTURE_TIMEOUT_MS) { deferredCapture.await() }
            return withTimeout(CAPTURE_TIMEOUT_MS) { deferredImage.await() }
                .also { returned = true }
        } finally {
            imageReader.setOnImageAvailableListener(null, null)
            deferredImage.cancel()
            if (!returned && deferredImage.isCompleted && !deferredImage.isCancelled) {
                runCatching { deferredImage.getCompleted().close() }
            }
        }
    }

    fun findNextSupportedCameraId(
        context: Context,
        currentCameraId: String,
        extensionsMode: Int,
    ): String? {
        val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        try {
            val supportedCameraIdList =
                cameraManager.cameraIdList.filter {
                    val characteristics = cameraManager.getCameraCharacteristics(it)
                    val backwardCompatible =
                        characteristics
                            .get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)!!
                            .toList()
                            .contains(
                                CameraCharacteristics
                                    .REQUEST_AVAILABLE_CAPABILITIES_BACKWARD_COMPATIBLE
                            )
                    if (!backwardCompatible) {
                        return@filter false
                    }
                    return@filter Camera2ExtensionsUtil.isCamera2ExtensionModeSupported(
                        context,
                        it,
                        extensionsMode,
                    )
                }

            if (supportedCameraIdList.size <= 1) {
                return null
            }
            val currentIndex = supportedCameraIdList.indexOf(currentCameraId)
            return supportedCameraIdList[(currentIndex + 1) % supportedCameraIdList.size]
        } catch (e: CameraAccessException) {}
        return null
    }

    fun findNextEffectMode(context: Context, cameraId: String, extensionsMode: Int): Int {
        val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        try {
            val supportedExtensions =
                ArrayList(Camera2ExtensionsUtil.getSupportedExtensions(cameraManager, cameraId))
                    .apply { sort() }
            val currentIndex = supportedExtensions.indexOf(extensionsMode)
            if (currentIndex >= 0 && supportedExtensions.size > 1) {
                return supportedExtensions[(currentIndex + 1) % supportedExtensions.size]
            }
        } catch (e: CameraAccessException) {}
        return EXTENSION_NOT_FOUND
    }
}
