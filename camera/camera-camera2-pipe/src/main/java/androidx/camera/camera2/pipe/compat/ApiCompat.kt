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

package androidx.camera.camera2.pipe.compat

import android.graphics.ColorSpace
import android.hardware.HardwareBuffer
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraExtensionCharacteristics
import android.hardware.camera2.CameraExtensionSession
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_PREVIEW_STABILIZATION
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.MultiResolutionImageReader
import android.hardware.camera2.TotalCaptureResult
import android.hardware.camera2.params.ExtensionSessionConfiguration
import android.hardware.camera2.params.InputConfiguration
import android.hardware.camera2.params.MultiResolutionStreamConfigurationMap
import android.hardware.camera2.params.MultiResolutionStreamInfo
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.media.Image
import android.media.ImageReader
import android.media.ImageWriter
import android.os.Trace
import android.util.Range
import android.util.Size
import android.view.Surface
import androidx.annotation.RequiresApi
import androidx.annotation.RequiresPermission
import androidx.camera.camera2.pipe.CameraMetadata
import androidx.camera.camera2.pipe.CameraMetadata.Companion.availableVideoStabilizationModes
import java.util.concurrent.Executor

@RequiresApi(26)
internal object Api26Compat {
    @JvmStatic
    @Throws(CameraAccessException::class)
    fun finalizeOutputConfigurations(
        cameraCaptureSession: CameraCaptureSession,
        outputConfiguration: List<OutputConfiguration?>,
    ) {
        return cameraCaptureSession.finalizeOutputConfigurations(outputConfiguration)
    }

    @JvmStatic
    fun newOutputConfiguration(size: Size, klass: Class<*>): OutputConfiguration {
        return OutputConfiguration(size, klass)
    }

    @JvmStatic
    fun enableSurfaceSharing(outputConfig: OutputConfiguration) {
        outputConfig.enableSurfaceSharing()
    }

    @JvmStatic
    fun getSurfaces(outputConfig: OutputConfiguration): List<Surface> {
        return outputConfig.surfaces
    }

    @JvmStatic
    fun addSurfaces(outputConfig: OutputConfiguration, surface: Surface) {
        return outputConfig.addSurface(surface)
    }

    @JvmStatic
    fun onCaptureQueueEmpty(
        interopSessionStateCallback: CameraCaptureSession.StateCallback?,
        session: CameraCaptureSession,
    ) {
        interopSessionStateCallback?.onCaptureQueueEmpty(session)
    }
}

@RequiresApi(28)
@Suppress("DEPRECATION")
internal object Api28Compat {
    @JvmStatic
    @Throws(CameraAccessException::class)
    fun createCaptureRequest(
        cameraDevice: CameraDevice,
        templateType: Int,
        physicalCameraIdSet: Set<String>,
    ): CaptureRequest.Builder {
        return cameraDevice.createCaptureRequest(templateType, physicalCameraIdSet)
    }

    @JvmStatic
    fun <T> setPhysicalCameraKey(
        builder: CaptureRequest.Builder,
        key: CaptureRequest.Key<T>,
        value: T?,
        physicalCameraId: String,
    ) {
        builder.setPhysicalCameraKey(key, value, physicalCameraId)
    }

    @JvmStatic
    @Throws(CameraAccessException::class)
    fun createCaptureSession(cameraDevice: CameraDevice, sessionConfig: SessionConfiguration) {
        cameraDevice.createCaptureSession(sessionConfig)
    }

    @JvmStatic
    fun getAvailablePhysicalCameraRequestKeys(
        cameraCharacteristics: CameraCharacteristics
    ): List<CaptureRequest.Key<*>>? {
        return cameraCharacteristics.availablePhysicalCameraRequestKeys
    }

    @JvmStatic
    fun getAvailableSessionKeys(
        cameraCharacteristics: CameraCharacteristics
    ): List<CaptureRequest.Key<*>>? {
        return cameraCharacteristics.availableSessionKeys
    }

    @JvmStatic
    fun getPhysicalCameraIds(cameraCharacteristics: CameraCharacteristics): Set<String> {
        return cameraCharacteristics.physicalCameraIds
    }

    @JvmStatic
    fun getPhysicalCaptureResults(
        totalCaptureResult: TotalCaptureResult
    ): Map<String, CaptureResult>? {
        return totalCaptureResult.physicalCameraResults
    }

    @JvmStatic
    fun newSessionConfiguration(
        sessionType: Int,
        outputs: List<OutputConfiguration?>,
        executor: Executor,
        stateCallback: CameraCaptureSession.StateCallback,
    ): SessionConfiguration {
        return SessionConfiguration(sessionType, outputs, executor, stateCallback)
    }

    @JvmStatic
    fun setInputConfiguration(
        sessionConfig: SessionConfiguration,
        inputConfig: InputConfiguration,
    ) {
        sessionConfig.inputConfiguration = inputConfig
    }

    @JvmStatic
    fun setSessionParameters(sessionConfig: SessionConfiguration, params: CaptureRequest) {
        sessionConfig.sessionParameters = params
    }

    @JvmStatic
    fun getMaxSharedSurfaceCount(outputConfig: OutputConfiguration): Int {
        return outputConfig.maxSharedSurfaceCount
    }

    @JvmStatic
    fun setPhysicalCameraId(outputConfig: OutputConfiguration, cameraId: String?) {
        outputConfig.setPhysicalCameraId(cameraId)
    }

    @JvmStatic
    fun removeSurface(outputConfig: OutputConfiguration, surface: Surface) {
        return outputConfig.removeSurface(surface)
    }

    @JvmStatic
    @Throws(CameraAccessException::class)
    @RequiresPermission(android.Manifest.permission.CAMERA)
    fun openCamera(
        cameraManager: CameraManager,
        cameraId: String,
        executor: Executor,
        callback: CameraDevice.StateCallback,
    ) {
        cameraManager.openCamera(cameraId, executor, callback)
    }

    @JvmStatic
    fun registerAvailabilityCallback(
        cameraManager: CameraManager,
        executor: Executor,
        callback: CameraManager.AvailabilityCallback,
    ) {
        cameraManager.registerAvailabilityCallback(executor, callback)
    }

    @JvmStatic
    fun discardFreeBuffers(imageReader: ImageReader) {
        imageReader.discardFreeBuffers()
    }

    @JvmStatic
    @Suppress("UNCHECKED_CAST")
    fun <T : Any> unwrapAsHardwareBuffer(image: Image, type: Class<T>): T? {
        if (type == HardwareBuffer::class.java) {
            return image.getHardwareBuffer() as T?
        }
        return null
    }

    @JvmStatic
    fun getHardwareBuffer(image: Image): HardwareBuffer? {
        return image.hardwareBuffer
    }

    @JvmStatic
    fun getKeys(captureRequest: CaptureRequest): List<CaptureRequest.Key<*>> {
        return captureRequest.keys
    }

    @JvmStatic
    fun getKeys(captureResult: CaptureResult): List<CaptureResult.Key<*>> {
        return captureResult.keys
    }
}

@RequiresApi(29)
internal object Api29Compat {
    @JvmStatic
    fun getKeysNeedingPermission(
        cameraCharacteristics: CameraCharacteristics
    ): List<CameraCharacteristics.Key<*>>? {
        return cameraCharacteristics.keysNeedingPermission
    }

    @JvmStatic
    fun imageReaderNewInstance(
        width: Int,
        height: Int,
        format: Int,
        capacity: Int,
        usage: Long,
    ): ImageReader {
        return ImageReader.newInstance(width, height, format, capacity, usage)
    }

    @JvmStatic
    fun imageWriterNewInstance(surface: Surface, maxImages: Int, format: Int): ImageWriter {
        return ImageWriter.newInstance(surface, maxImages, format)
    }

    @JvmStatic
    fun isTraceEnabled(): Boolean {
        return Trace.isEnabled()
    }
}

@RequiresApi(30)
internal object Api30Compat {
    @JvmStatic
    fun getConcurrentCameraIds(cameraManager: CameraManager): Set<Set<String>> {
        return cameraManager.concurrentCameraIds
    }

    @JvmStatic
    fun getCameraAudioRestriction(cameraDevice: CameraDevice): Int {
        return cameraDevice.cameraAudioRestriction
    }

    @JvmStatic
    fun setCameraAudioRestriction(cameraDevice: CameraDevice, mode: Int) {
        cameraDevice.cameraAudioRestriction = mode
    }
}

@RequiresApi(31)
internal object Api31Compat {
    @JvmStatic
    fun newInputConfiguration(
        inputConfigData: List<InputConfigData>,
        cameraId: String,
    ): InputConfiguration {
        check(inputConfigData.isNotEmpty()) {
            "Call to create InputConfiguration but list of InputConfigData is empty."
        }

        if (inputConfigData.size == 1) {
            val inputData = inputConfigData.first()
            return InputConfiguration(inputData.width, inputData.height, inputData.format)
        }
        val multiResolutionInput = inputConfigData.map { input ->
            MultiResolutionStreamInfo(input.width, input.height, cameraId)
        }
        return InputConfiguration(multiResolutionInput, inputConfigData.first().format)
    }

    @JvmStatic
    fun newMultiResolutionStreamInfo(
        streamWidth: Int,
        streamHeight: Int,
        physicalCameraId: String,
    ): MultiResolutionStreamInfo {
        return MultiResolutionStreamInfo(streamWidth, streamHeight, physicalCameraId)
    }

    @JvmStatic
    fun getPhysicalCameraTotalResults(
        totalCaptureResult: TotalCaptureResult
    ): Map<String, CaptureResult>? {
        return totalCaptureResult.physicalCameraTotalResults
    }

    @JvmStatic
    fun addSensorPixelModeUsed(outputConfiguration: OutputConfiguration, sensorPixelMode: Int) {
        outputConfiguration.addSensorPixelModeUsed(sensorPixelMode)
    }

    @JvmStatic
    fun createExtensionCaptureSession(
        cameraDevice: CameraDevice,
        extensionConfiguration: ExtensionSessionConfiguration,
    ) {
        cameraDevice.createExtensionSession(extensionConfiguration)
    }

    @JvmStatic
    fun getCameraExtensionCharacteristics(
        cameraManager: CameraManager,
        cameraId: String,
    ): CameraExtensionCharacteristics = cameraManager.getCameraExtensionCharacteristics(cameraId)

    @JvmStatic
    fun newExtensionSessionConfiguration(
        extensionMode: Int,
        outputs: List<OutputConfiguration?>,
        executor: Executor,
        stateCallback: CameraExtensionSession.StateCallback,
    ): ExtensionSessionConfiguration {
        return ExtensionSessionConfiguration(extensionMode, outputs, executor, stateCallback)
    }

    @JvmStatic
    fun getSupportedExtensions(
        extensionCharacteristics: CameraExtensionCharacteristics
    ): List<Int> = extensionCharacteristics.supportedExtensions

    @JvmStatic
    fun getExtensionSupportedSizes(
        extensionCharacteristics: CameraExtensionCharacteristics,
        extension: Int,
        imageFormat: Int,
    ): List<Size> = extensionCharacteristics.getExtensionSupportedSizes(extension, imageFormat)

    @JvmStatic
    fun getExtensionSupportedSizes(
        extensionCharacteristics: CameraExtensionCharacteristics,
        extension: Int,
        klass: Class<*>,
    ): List<Size> = extensionCharacteristics.getExtensionSupportedSizes(extension, klass)

    @JvmStatic
    fun getEstimatedCaptureLatencyRangeMillis(
        extensionCharacteristics: CameraExtensionCharacteristics,
        extension: Int,
        captureSize: Size,
        imageFormat: Int,
    ): Range<Long>? =
        extensionCharacteristics.getEstimatedCaptureLatencyRangeMillis(
            extension,
            captureSize,
            imageFormat,
        )
}

@RequiresApi(33)
internal object Api33Compat {
    @JvmStatic
    fun setDynamicRangeProfile(outputConfig: OutputConfiguration, dynamicRangeProfile: Long) {
        outputConfig.dynamicRangeProfile = dynamicRangeProfile
    }

    @JvmStatic
    fun getDynamicRangeProfile(outputConfig: OutputConfiguration): Long {
        return outputConfig.dynamicRangeProfile
    }

    @JvmStatic
    fun setMirrorMode(outputConfig: OutputConfiguration, mirrorMode: Int) {
        outputConfig.mirrorMode = mirrorMode
    }

    @JvmStatic
    fun getMirrorMode(outputConfig: OutputConfiguration): Int {
        return outputConfig.mirrorMode
    }

    @JvmStatic
    fun setStreamUseCase(outputConfig: OutputConfiguration, streamUseCase: Long) {
        outputConfig.streamUseCase = streamUseCase
    }

    @JvmStatic
    fun getAvailableStreamUseCases(cameraMetadata: CameraMetadata): LongArray? {
        return cameraMetadata[CameraCharacteristics.SCALER_AVAILABLE_STREAM_USE_CASES]
    }

    @JvmStatic
    fun getStreamUseCase(outputConfig: OutputConfiguration): Long {
        return outputConfig.streamUseCase
    }

    @JvmStatic
    fun setTimestampBase(outputConfig: OutputConfiguration, timestampBase: Int) {
        outputConfig.timestampBase = timestampBase
    }

    @JvmStatic
    fun getTimestampBase(outputConfig: OutputConfiguration): Int {
        return outputConfig.timestampBase
    }

    @JvmStatic
    fun getAvailableCaptureRequestKeys(
        extensionCharacteristics: CameraExtensionCharacteristics,
        extension: Int,
    ): Set<CaptureRequest.Key<Any>> =
        extensionCharacteristics.getAvailableCaptureRequestKeys(extension)

    @JvmStatic
    fun getAvailableCaptureResultKeys(
        extensionCharacteristics: CameraExtensionCharacteristics,
        extension: Int,
    ): Set<CaptureResult.Key<Any>> =
        extensionCharacteristics.getAvailableCaptureResultKeys(extension)

    fun supportsPreviewStabilization(cameraMetadata: CameraMetadata): Boolean {
        return cameraMetadata.availableVideoStabilizationModes.contains(
            CONTROL_VIDEO_STABILIZATION_MODE_PREVIEW_STABILIZATION
        )
    }

    @JvmStatic
    fun newImageReaderFromImageReaderBuilder(
        width: Int,
        height: Int,
        imageFormat: Int? = null,
        maxImages: Int? = null,
        usage: Long? = null,
        defaultDataSpace: Int? = null,
        defaultHardwareBufferFormat: Int? = null,
    ): ImageReader {
        return ImageReader.Builder(width, height)
            .apply {
                if (imageFormat != null) setImageFormat(imageFormat)
                if (maxImages != null) setMaxImages(maxImages)
                if (usage != null) setUsage(usage)
                if (defaultDataSpace != null) setDefaultDataSpace(defaultDataSpace)
                if (defaultHardwareBufferFormat != null)
                    setDefaultHardwareBufferFormat(defaultHardwareBufferFormat)
            }
            .build()
    }

    @JvmStatic fun getDataSpace(image: Image) = image.dataSpace

    @JvmStatic
    fun setDataSpace(image: Image, value: Int) {
        image.dataSpace = value
    }
}

@RequiresApi(34)
internal object Api34Compat {
    @JvmStatic
    fun setReadoutTimestampEnabled(outputConfiguration: OutputConfiguration, enabled: Boolean) {
        outputConfiguration.setReadoutTimestampEnabled(enabled)
    }

    @JvmStatic
    fun isReadoutTimestampEnabled(outputConfiguration: OutputConfiguration): Boolean =
        outputConfiguration.isReadoutTimestampEnabled

    @JvmStatic
    fun isPostviewAvailable(
        extensionCharacteristics: CameraExtensionCharacteristics,
        extension: Int,
    ): Boolean = extensionCharacteristics.isPostviewAvailable(extension)

    @JvmStatic
    fun isCaptureProcessProgressAvailable(
        extensionCharacteristics: CameraExtensionCharacteristics,
        extension: Int,
    ): Boolean = extensionCharacteristics.isCaptureProcessProgressAvailable(extension)

    @JvmStatic
    fun getPostviewSupportedSizes(
        extensionCharacteristics: CameraExtensionCharacteristics,
        extension: Int,
        captureSize: Size,
        format: Int,
    ): List<Size> =
        extensionCharacteristics.getPostviewSupportedSizes(extension, captureSize, format)

    @JvmStatic
    fun setPostviewOutputConfiguration(
        extensionSessionConfiguration: ExtensionSessionConfiguration,
        postviewOutputConfiguration: OutputConfiguration,
    ) {
        extensionSessionConfiguration.postviewOutputConfiguration = postviewOutputConfiguration
    }

    @JvmStatic
    fun isZoomOverrideSupported(cameraMetadata: CameraMetadata): Boolean =
        cameraMetadata[CameraCharacteristics.CONTROL_AVAILABLE_SETTINGS_OVERRIDES]?.contains(
            android.hardware.camera2.CameraMetadata.CONTROL_SETTINGS_OVERRIDE_ZOOM
        ) == true

    @JvmStatic
    fun setColorSpace(sessionConfiguration: SessionConfiguration, colorSpace: ColorSpace.Named) {
        sessionConfiguration.setColorSpace(colorSpace)
    }
}

@RequiresApi(35)
internal object Api35Compat {
    @JvmStatic
    fun isTorchStrengthSupported(cameraMetadata: CameraMetadata): Boolean {
        val maxLevel = cameraMetadata[CameraCharacteristics.FLASH_TORCH_STRENGTH_MAX_LEVEL]
        return maxLevel != null && maxLevel > 1
    }

    @JvmStatic
    fun getDefaultTorchStrengthLevel(cameraMetadata: CameraMetadata): Int {
        val defaultLevel = cameraMetadata[CameraCharacteristics.FLASH_TORCH_STRENGTH_DEFAULT_LEVEL]
        return defaultLevel ?: 1
    }

    @JvmStatic
    fun getMaxTorchStrengthLevel(cameraMetadata: CameraMetadata): Int {
        val maxLevel = cameraMetadata[CameraCharacteristics.FLASH_TORCH_STRENGTH_MAX_LEVEL]
        return maxLevel ?: 1
    }

    /**
     * Creates a new [OutputConfiguration] for ImageReader with the specified format and surface
     * size.
     *
     * @param format The image format for the output.
     * @param surfaceSize The size of the surface for the output.
     */
    @JvmStatic
    fun newImageReaderOutputConfiguration(format: Int, surfaceSize: Size): OutputConfiguration {
        return OutputConfiguration(format, surfaceSize)
    }

    @JvmStatic
    fun newSessionConfiguration(
        sessionType: Int,
        outputs: List<OutputConfiguration>,
    ): SessionConfiguration {
        return SessionConfiguration(sessionType, outputs)
    }

    @JvmStatic
    fun createCaptureRequest(
        cameraDeviceSetup: CameraDevice.CameraDeviceSetup,
        templateType: Int,
    ): CaptureRequest.Builder {
        return cameraDeviceSetup.createCaptureRequest(templateType)
    }

    @JvmStatic
    fun getAvailableSessionCharacteristicsKeys(
        cameraCharacteristics: CameraCharacteristics
    ): List<CameraCharacteristics.Key<*>>? {
        return cameraCharacteristics.availableSessionCharacteristicsKeys
    }

    @JvmStatic
    fun getExtensionKeys(
        extensionCharacteristics: CameraExtensionCharacteristics,
        extension: Int,
    ): Set<CameraCharacteristics.Key<*>> {
        return extensionCharacteristics.getKeys(extension)
    }

    @JvmStatic
    fun <T> getExtensionCharacteristic(
        extensionCharacteristics: CameraExtensionCharacteristics,
        extension: Int,
        key: CameraCharacteristics.Key<T>,
    ): T? {
        return extensionCharacteristics.get(extension, key)
    }
}

@RequiresApi(37)
internal object Api37Compat {
    @JvmStatic
    fun isExtensionSupported(
        extensionCharacteristics: CameraExtensionCharacteristics,
        extension: Int,
    ): Boolean {
        return extensionCharacteristics.isExtensionSupported(extension)
    }

    @JvmStatic
    fun isConcurrentReadersSupported(
        multiResolutionStreamConfigurationMap: MultiResolutionStreamConfigurationMap,
        format: Int,
    ): Boolean {
        return multiResolutionStreamConfigurationMap.isConcurrentReadersSupported(format)
    }

    @JvmStatic
    fun buildMultiResolutionImageReader(
        streams: Collection<MultiResolutionStreamInfo>,
        format: Int,
        maxImages: Int,
        usage: Long? = null,
        concurrentOutputsEnabled: Boolean? = null,
    ): MultiResolutionImageReader {
        return MultiResolutionImageReader.Builder(streams, format, maxImages)
            .apply {
                if (usage != null) setUsage(usage)
                if (concurrentOutputsEnabled != null) {
                    setConcurrentOutputsEnabled(concurrentOutputsEnabled)
                }
            }
            .build()
    }

    @JvmStatic
    fun setOnActiveOutputSurfacesListener(
        multiResolutionImageReader: MultiResolutionImageReader,
        executor: Executor,
        listener: MultiResolutionImageReader.OnActiveOutputSurfacesListener,
    ) {
        multiResolutionImageReader.setOnActiveOutputSurfacesListener(executor, listener)
    }
}
