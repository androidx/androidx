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

package androidx.camera.camera2.adapter

import android.graphics.Rect
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.params.MeteringRectangle
import android.os.Build
import androidx.annotation.OptIn
import androidx.annotation.RequiresApi
import androidx.camera.camera2.compat.workaround.TemplateParamsOverride
import androidx.camera.camera2.config.UseCaseCameraContext
import androidx.camera.camera2.config.UseCaseCameraScope
import androidx.camera.camera2.impl.CAMERAX_TAG_BUNDLE
import androidx.camera.camera2.impl.Camera2ImplConfig
import androidx.camera.camera2.impl.CameraCallbackMap
import androidx.camera.camera2.impl.CameraProperties
import androidx.camera.camera2.impl.UseCaseThreads
import androidx.camera.camera2.impl.createCaptureRequestOption
import androidx.camera.camera2.impl.toParameters
import androidx.camera.camera2.pipe.CameraMetadata.Companion.isHardwareLevelLegacy
import androidx.camera.camera2.pipe.FrameInfo
import androidx.camera.camera2.pipe.InputRequest
import androidx.camera.camera2.pipe.Request
import androidx.camera.camera2.pipe.RequestFailure
import androidx.camera.camera2.pipe.RequestMetadata
import androidx.camera.camera2.pipe.RequestTemplate
import androidx.camera.camera2.pipe.media.AndroidImage
import androidx.camera.common.CameraFrameNumber
import androidx.camera.common.unwrapAs
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageProxy
import androidx.camera.core.impl.CameraCaptureResults
import androidx.camera.core.impl.CaptureConfig
import androidx.camera.core.impl.Config
import java.util.concurrent.atomic.AtomicReference
import javax.inject.Inject
import kotlin.math.roundToInt

/**
 * Maps a [CaptureConfig] issued by CameraX (e.g. by the image capture use case) to a [Request] that
 * CameraPipe can submit to the camera.
 */
@UseCaseCameraScope
public class CaptureConfigAdapter
@Inject
constructor(
    private val cameraProperties: CameraProperties,
    private val useCaseCameraContext: UseCaseCameraContext,
    private val zslControl: ZslControl,
    private val threads: UseCaseThreads,
    private val templateParamsOverride: TemplateParamsOverride,
) {
    private val isLegacyDevice = cameraProperties.metadata.isHardwareLevelLegacy

    /**
     * Maps [CaptureConfig] to [Request].
     *
     * @throws IllegalStateException When CaptureConfig does not have any surface or a CaptureConfig
     *   surface is not recognized in [UseCaseCameraContext.surfaceToStreamMap]
     */
    @OptIn(ExperimentalGetImage::class)
    public fun mapToRequest(
        captureConfig: CaptureConfig,
        requestTemplate: RequestTemplate,
        sessionConfigOptions: Config,
        additionalListeners: List<Request.Listener> = emptyList(),
    ): Request {
        val surfaces = captureConfig.surfaces
        check(surfaces.isNotEmpty()) {
            "Attempted to issue a capture without surfaces using $captureConfig"
        }

        val streamIdList = surfaces.map {
            checkNotNull(useCaseCameraContext.surfaceToStreamMap[it]) {
                "Attempted to issue a capture with an unrecognized surface: $it"
            }
        }

        val configOptions = captureConfig.implementationOptions
        val optionBuilder = Camera2ImplConfig.Builder()

        // The override priority for implementation options
        // P1 Single capture options
        // P2 SessionConfig options
        optionBuilder.insertAllOptions(sessionConfigOptions)
        optionBuilder.insertAllOptions(configOptions)

        val mergedConfig = optionBuilder.build()
        val stillCaptureCallback =
            mergedConfig.retrieveOption(Camera2ImplConfig.STILL_CAPTURE_CALLBACK_OPTION, null)

        val callbacks =
            CameraCallbackMap().apply {
                captureConfig.cameraCaptureCallbacks.forEach { callback ->
                    addCaptureCallback(callback, threads.sequentialExecutor)
                }
                stillCaptureCallback?.let {
                    addCaptureCallback(
                        CameraUseCaseAdapter.CaptureCallbackContainer.create(it),
                        threads.sequentialExecutor,
                    )
                }
            }

        // Add capture options defined in CaptureConfig
        if (configOptions.containsOption(CaptureConfig.OPTION_ROTATION)) {
            optionBuilder.setCaptureRequestOption(
                CaptureRequest.JPEG_ORIENTATION,
                configOptions.retrieveOption(CaptureConfig.OPTION_ROTATION)!!,
            )
        }
        if (configOptions.containsOption(CaptureConfig.OPTION_JPEG_QUALITY)) {
            optionBuilder.setCaptureRequestOption(
                CaptureRequest.JPEG_QUALITY,
                configOptions.retrieveOption(CaptureConfig.OPTION_JPEG_QUALITY)!!.toByte(),
            )
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val hasExplicitCapturePixelMode =
                configOptions.containsOption(
                    CaptureRequest.SENSOR_PIXEL_MODE.createCaptureRequestOption()
                )
            if (!hasExplicitCapturePixelMode) {
                val maxResSurfaces = useCaseCameraContext.maximumResolutionSurfaces
                val usesMaximumResolution = surfaces.any { it in maxResSurfaces }
                if (usesMaximumResolution) {
                    check(surfaces.all { it in maxResSurfaces }) {
                        "Capture request cannot target both maximum-resolution-only and default " +
                            "surfaces: $surfaces"
                    }
                    optionBuilder.setCaptureRequestOption(
                        CaptureRequest.SENSOR_PIXEL_MODE,
                        CameraMetadata.SENSOR_PIXEL_MODE_MAXIMUM_RESOLUTION,
                    )
                    rescaleRegionsForMaximumResolution(mergedConfig, optionBuilder)
                }
            }
        }

        var inputRequest: InputRequest? = null
        var captureCallback: Request.Listener? = null
        var requestTemplateToSubmit = RequestTemplate(captureConfig.templateType)
        if (
            captureConfig.templateType == CameraDevice.TEMPLATE_ZERO_SHUTTER_LAG &&
                !zslControl.isZslDisabledByUserCaseConfig() &&
                !zslControl.isZslDisabledByFlashMode()
        ) {
            zslControl.dequeueImageFromBuffer()?.let { imageProxy ->
                try {
                    CameraCaptureResults.retrieveCameraCaptureResult(imageProxy.imageInfo)?.let {
                        cameraCaptureResult ->
                        check(cameraCaptureResult is CaptureResultAdapter) {
                            "Unexpected capture result type: ${cameraCaptureResult.javaClass}"
                        }
                        val imageWrapper = AndroidImage(checkNotNull(imageProxy.image))
                        val frameInfo = checkNotNull(cameraCaptureResult.unwrapAs<FrameInfo>())
                        inputRequest = InputRequest(imageWrapper, frameInfo)

                        // It's essential to call ImageProxy#close().
                        // To ensure the ImageProxy is closed after the image is written to the
                        // output surface. This is crucial to prevent resource leaks, where images
                        // might not be closed properly if CameraX fails to propagate close events
                        // to its internal components.
                        captureCallback = buildImageClosingRequestListener(imageProxy)
                    }
                } finally {
                    if (captureCallback == null) {
                        imageProxy.close()
                    }
                }
            }
        }

        // Apply still capture template type for regular still capture case
        if (inputRequest == null) {
            requestTemplateToSubmit =
                captureConfig.getStillCaptureTemplate(requestTemplate, isLegacyDevice)
        }

        val parameters =
            templateParamsOverride.getOverrideParams(requestTemplateToSubmit) +
                optionBuilder.build().toParameters()
        val requestListeners = buildList {
            add(callbacks)
            captureCallback?.let { add(it) }
            addAll(additionalListeners)
        }

        return Request(
            streams = streamIdList,
            listeners = requestListeners,
            parameters = parameters,
            extras = mapOf(CAMERAX_TAG_BUNDLE to captureConfig.tagBundle),
            template = requestTemplateToSubmit,
            inputRequest = inputRequest,
        )
    }

    private fun buildImageClosingRequestListener(imageProxy: ImageProxy): Request.Listener {
        val imageProxyToClose = AtomicReference(imageProxy)

        fun closeImageProxy() {
            imageProxyToClose.getAndSet(null)?.close()
        }

        return object : Request.Listener {
            override fun onComplete(
                requestMetadata: RequestMetadata,
                frameNumber: CameraFrameNumber,
                result: FrameInfo,
            ) {
                closeImageProxy()
            }

            override fun onFailed(
                requestMetadata: RequestMetadata,
                frameNumber: CameraFrameNumber,
                requestFailure: RequestFailure,
            ) {
                closeImageProxy()
            }

            override fun onAborted(request: Request) {
                closeImageProxy()
            }

            override fun onRequestSequenceAborted(requestMetadata: RequestMetadata) {
                closeImageProxy()
            }

            override fun onTotalCaptureResult(
                requestMetadata: RequestMetadata,
                frameNumber: CameraFrameNumber,
                totalCaptureResult: FrameInfo,
            ) {
                closeImageProxy()
            }
        }
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private fun rescaleRegionsForMaximumResolution(
        mergedConfig: Camera2ImplConfig,
        optionBuilder: Camera2ImplConfig.Builder,
    ) {
        val defaultActiveArray =
            cameraProperties.metadata[CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE] ?: return
        val maxResActiveArray =
            cameraProperties.metadata[
                    CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE_MAXIMUM_RESOLUTION]
                ?: return
        if (
            defaultActiveArray.width() <= 0 ||
                defaultActiveArray.height() <= 0 ||
                maxResActiveArray.width() <= 0 ||
                maxResActiveArray.height() <= 0 ||
                (defaultActiveArray.width() == maxResActiveArray.width() &&
                    defaultActiveArray.height() == maxResActiveArray.height())
        ) {
            return
        }
        (mergedConfig.retrieveOption(
                CaptureRequest.SCALER_CROP_REGION.createCaptureRequestOption(),
                null,
            ) as? Rect)
            ?.let { cropRect ->
                optionBuilder.setCaptureRequestOption(
                    CaptureRequest.SCALER_CROP_REGION,
                    cropRect.scaleToActiveArray(defaultActiveArray, maxResActiveArray),
                )
            }
        rescaleMeteringRegions(
            CaptureRequest.CONTROL_AE_REGIONS,
            mergedConfig,
            optionBuilder,
            defaultActiveArray,
            maxResActiveArray,
        )
        rescaleMeteringRegions(
            CaptureRequest.CONTROL_AF_REGIONS,
            mergedConfig,
            optionBuilder,
            defaultActiveArray,
            maxResActiveArray,
        )
        rescaleMeteringRegions(
            CaptureRequest.CONTROL_AWB_REGIONS,
            mergedConfig,
            optionBuilder,
            defaultActiveArray,
            maxResActiveArray,
        )
    }

    private fun rescaleMeteringRegions(
        key: CaptureRequest.Key<Array<MeteringRectangle>>,
        mergedConfig: Camera2ImplConfig,
        optionBuilder: Camera2ImplConfig.Builder,
        from: Rect,
        to: Rect,
    ) {
        val mergedRegions =
            mergedConfig.retrieveOption(key.createCaptureRequestOption(), null) as? Array<*>
        val regions: List<MeteringRectangle> =
            if (mergedRegions != null) {
                if (mergedRegions.any { it !is MeteringRectangle }) {
                    return
                }
                mergedRegions.map { it as MeteringRectangle }
            } else {
                useCaseCameraContext.getActive3aRegions(key) ?: return
            }
        val scaled =
            Array(regions.size) { index ->
                val region = regions[index]
                MeteringRectangle(region.rect.scaleToActiveArray(from, to), region.meteringWeight)
            }
        optionBuilder.setCaptureRequestOption(key, scaled)
    }

    private fun Rect.scaleToActiveArray(from: Rect, to: Rect): Rect {
        val fromWidth = from.width()
        val fromHeight = from.height()
        val toWidth = to.width()
        val toHeight = to.height()
        val scaleX = toWidth.toDouble() / fromWidth.toDouble()
        val scaleY = toHeight.toDouble() / fromHeight.toDouble()
        val scaledLeft = (left * scaleX).roundToInt().coerceIn(0, toWidth)
        val scaledTop = (top * scaleY).roundToInt().coerceIn(0, toHeight)
        val scaledRight = (right * scaleX).roundToInt().coerceIn(scaledLeft, toWidth)
        val scaledBottom = (bottom * scaleY).roundToInt().coerceIn(scaledTop, toHeight)
        return Rect(scaledLeft, scaledTop, scaledRight, scaledBottom)
    }

    public companion object {
        internal fun CaptureConfig.getStillCaptureTemplate(
            sessionTemplate: RequestTemplate,
            isLegacyDevice: Boolean,
        ): RequestTemplate {
            var templateToModify = CaptureConfig.TEMPLATE_TYPE_NONE
            if (
                sessionTemplate == RequestTemplate(CameraDevice.TEMPLATE_RECORD) && !isLegacyDevice
            ) {
                // Always override template by TEMPLATE_VIDEO_SNAPSHOT when
                // repeating template is TEMPLATE_RECORD. Note:
                // TEMPLATE_VIDEO_SNAPSHOT is not supported on legacy device.
                templateToModify = CameraDevice.TEMPLATE_VIDEO_SNAPSHOT
            } else if (
                templateType == CaptureConfig.TEMPLATE_TYPE_NONE ||
                    templateType == CameraDevice.TEMPLATE_ZERO_SHUTTER_LAG
            ) {
                templateToModify = CameraDevice.TEMPLATE_STILL_CAPTURE
            }

            return if (templateToModify != CaptureConfig.TEMPLATE_TYPE_NONE) {
                RequestTemplate(templateToModify)
            } else {
                RequestTemplate(templateType)
            }
        }
    }
}
