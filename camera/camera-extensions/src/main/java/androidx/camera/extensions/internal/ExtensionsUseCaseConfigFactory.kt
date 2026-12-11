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

package androidx.camera.extensions.internal

import android.graphics.ImageFormat
import android.graphics.SurfaceTexture
import android.os.Build
import android.util.Log
import android.util.Pair
import android.util.Size
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCapture.CaptureMode
import androidx.camera.core.Preview
import androidx.camera.core.impl.CameraExtensionCapabilities
import androidx.camera.core.impl.Config
import androidx.camera.core.impl.MutableOptionsBundle
import androidx.camera.core.impl.OptionsBundle
import androidx.camera.core.impl.UseCaseConfig.OPTION_ZSL_DISABLED
import androidx.camera.core.impl.UseCaseConfigFactory
import androidx.camera.core.impl.UseCaseConfigFactory.CaptureType

private const val TAG = "ExtUseCaseConfigFactory"

/**
 * [UseCaseConfigFactory] that provides extensions configurations for use cases directly from a
 * camera's [CameraExtensionCapabilities].
 */
internal class ExtensionsUseCaseConfigFactory(
    private val capabilities: CameraExtensionCapabilities
) : UseCaseConfigFactory {

    @Suppress("DEPRECATION")
    override fun getConfig(captureType: CaptureType, @CaptureMode captureMode: Int): Config? {
        val mutableOptionsBundle =
            when (captureType) {
                CaptureType.IMAGE_CAPTURE -> {
                    val builder =
                        ImageCapture.Builder().apply {
                            setSupportedResolutions(
                                getExtensionSupportedSizes(getSupportedStillCaptureFormats())
                            )
                            setHighResolutionDisabled(true)
                        }
                    MutableOptionsBundle.from(builder.useCaseConfig)
                }
                CaptureType.PREVIEW -> {
                    val builder =
                        Preview.Builder().apply {
                            setSupportedResolutions(
                                getExtensionSupportedSizes(
                                    intArrayOf(ImageFormat.PRIVATE, ImageFormat.YUV_420_888)
                                )
                            )
                            setHighResolutionDisabled(true)
                        }
                    MutableOptionsBundle.from(builder.useCaseConfig)
                }
                CaptureType.IMAGE_ANALYSIS -> {
                    throw IllegalArgumentException(
                        "ImageAnalysis is not supported when Extension is enabled on " +
                            "this device. Check ExtensionsManager.isImageAnalysisSupported " +
                            "before binding the ImageAnalysis use case."
                    )
                }
                CaptureType.VIDEO_CAPTURE -> {
                    throw IllegalArgumentException(
                        "Should not go here. VideoCapture is supported by recording the " +
                            "preview stream when Extension is enabled."
                    )
                }
                else -> return null
            }

        // Disable ZSL when Extension is ON.
        mutableOptionsBundle.insertOption(OPTION_ZSL_DISABLED, true)
        return OptionsBundle.from(mutableOptionsBundle)
    }

    /**
     * [ImageFormat.JPEG_R] is only accepted by
     * `CameraExtensionCharacteristics#getExtensionSupportedSizes()` starting in Android 15 (API
     * 35). API 34 throws `IllegalArgumentException("Unsupported format: 4101")`.
     */
    private fun getSupportedStillCaptureFormats(): IntArray =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            intArrayOf(ImageFormat.JPEG, ImageFormat.YUV_420_888, ImageFormat.JPEG_R)
        } else {
            intArrayOf(ImageFormat.JPEG, ImageFormat.YUV_420_888)
        }

    private fun getExtensionSupportedSizes(formats: IntArray): List<Pair<Int, Array<Size>>> {
        val supportedSizesList = mutableListOf<Pair<Int, Array<Size>>>()
        for (format in formats) {
            try {
                val sizes =
                    if (format == ImageFormat.PRIVATE) {
                        capabilities.getOutputSizes(SurfaceTexture::class.java)
                    } else {
                        capabilities.getOutputSizes(format)
                    }
                if (sizes.isNotEmpty()) {
                    supportedSizesList.add(Pair.create(format, sizes.toTypedArray()))
                }
            } catch (e: IllegalArgumentException) {
                Log.e(TAG, "Failed to retrieve supported output sizes of format $format", e)
            }
        }
        return supportedSizesList
    }
}
