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

package androidx.camera.testing.impl

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCharacteristics
import android.os.Build
import android.util.Pair
import android.util.Size
import androidx.camera.core.CameraFilter
import androidx.camera.core.CameraInfo
import androidx.camera.core.CameraProvider
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.Logger
import androidx.camera.core.impl.CameraConfig
import androidx.camera.core.impl.CameraConfig.REQUIRED_RULE_COEXISTING_PREVIEW_AND_IMAGE_CAPTURE
import androidx.camera.core.impl.CameraExtensionMode
import androidx.camera.core.impl.CameraInfoInternal
import androidx.camera.core.impl.Config
import androidx.camera.core.impl.ExtendedCameraConfigProviderStore
import androidx.camera.core.impl.Identifier
import androidx.camera.core.impl.MutableOptionsBundle
import androidx.camera.core.impl.SessionProcessor
import androidx.camera.core.impl.UseCaseConfigFactory
import org.junit.Assume.assumeTrue

/** Utilities for Extensions related tests. */
public object ExtensionsUtil {
    private const val TAG = "ExtensionsUtil"
    private const val PCS_PACKAGE_NAME = "com.google.android.apps.camera.services"

    // PCS 4.1+ resolves historical Night Sight HDR+ capture bugs.
    private val MIN_PCS_VERSION = listOf(4L, 1L)
    private val PIXEL_SERIES_REGEX = Regex("""^pixel\s+(\d+)""", RegexOption.IGNORE_CASE)
    private val PIXEL_FOLD_OR_TABLET_REGEX =
        Regex("""^pixel\s+(?:fold|tablet)\b""", RegexOption.IGNORE_CASE)
    private val PCS_VERSION_REGEX =
        Regex("""^v?(\d+(?:\.\d+)*)(?=$|[\s\-_+(/])""", RegexOption.IGNORE_CASE)

    private fun getOutputSizes(
        cameraProvider: CameraProvider,
        cameraSelector: CameraSelector,
        format: Int,
    ): Array<Size> {
        val cameraCharacteristics =
            (cameraProvider.getCameraInfo(cameraSelector) as CameraInfoInternal)
                .cameraCharacteristics as CameraCharacteristics
        return cameraCharacteristics
            .get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)!!
            .getOutputSizes(format)
    }

    /** Returns a {@link CameraSelector} with the given {@link SessionProcessor}. */
    @JvmStatic
    public fun getCameraSelectorWithSessionProcessor(
        cameraProvider: CameraProvider,
        cameraSelector: CameraSelector,
        sessionProcessor: SessionProcessor,
        outputYuvformatInCapture: Boolean = false,
    ): CameraSelector {
        val identifier = Identifier.create("idStr")
        ExtendedCameraConfigProviderStore.addConfig(identifier) { _, _ ->
            object : CameraConfig {
                override fun getConfig(): Config {
                    return MutableOptionsBundle.create()
                }

                override fun getCompatibilityId(): Identifier {
                    return Identifier.create(0)
                }

                override fun getExtensionMode(): Int {
                    return CameraExtensionMode.BOKEH
                }

                override fun getSessionProcessor(
                    valueIfMissing: SessionProcessor?
                ): SessionProcessor {
                    return sessionProcessor
                }

                override fun getSessionProcessor(): SessionProcessor {
                    return sessionProcessor
                }

                override fun getUseCaseCombinationRequiredRule(): Int {
                    return REQUIRED_RULE_COEXISTING_PREVIEW_AND_IMAGE_CAPTURE
                }

                override fun getUseCaseConfigFactory(): UseCaseConfigFactory =
                    object : UseCaseConfigFactory {
                        override fun getConfig(
                            captureType: UseCaseConfigFactory.CaptureType,
                            captureMode: Int,
                        ): Config? {
                            if (captureType == UseCaseConfigFactory.CaptureType.IMAGE_CAPTURE) {
                                val builder = ImageCapture.Builder()
                                builder.setHighResolutionDisabled(true)
                                val supportedResolutions =
                                    mutableListOf<android.util.Pair<Int, Array<Size>>>()
                                if (outputYuvformatInCapture) {
                                    supportedResolutions.add(
                                        Pair(
                                            ImageFormat.YUV_420_888,
                                            getOutputSizes(
                                                cameraProvider,
                                                cameraSelector,
                                                ImageFormat.YUV_420_888,
                                            ),
                                        )
                                    )
                                } else {
                                    supportedResolutions.add(
                                        Pair(
                                            ImageFormat.JPEG,
                                            getOutputSizes(
                                                cameraProvider,
                                                cameraSelector,
                                                ImageFormat.JPEG,
                                            ),
                                        )
                                    )
                                }
                                builder.setSupportedResolutions(supportedResolutions)
                                return builder.useCaseConfig
                            }
                            return null
                        }
                    }
            }
        }

        val builder = CameraSelector.Builder.fromSelector(cameraSelector)
        builder.addCameraFilter(
            object : CameraFilter {
                override fun filter(cameraInfos: MutableList<CameraInfo>): MutableList<CameraInfo> {
                    val newCameraInfos = mutableListOf<CameraInfo>()
                    newCameraInfos.addAll(cameraInfos)
                    return newCameraInfos
                }

                override fun getIdentifier(): Identifier {
                    return identifier
                }
            }
        )

        return builder.build()
    }

    /**
     * Checks whether the device is a Pixel 7 or later, Pixel Fold, or Pixel Tablet and skips the
     * test via JUnit `Assume` if the installed PCS numeric version is below 4.1.
     */
    @JvmStatic
    public fun assumePcsSupportedForImageCapture(appContext: Context) {
        // Non-Google brands and Pixel 6 or earlier do not have this PCS ImageCapture dependency.
        if (
            !"google".equals(Build.BRAND, ignoreCase = true) || !isTargetPcsPixelModel(Build.MODEL)
        ) {
            return
        }

        try {
            val packageInfo: PackageInfo =
                appContext.packageManager.getPackageInfo(PCS_PACKAGE_NAME, 0)
            val versionName = packageInfo.versionName
            if (versionName == null) {
                Logger.w(TAG, "PCS package $PCS_PACKAGE_NAME has null versionName; skipping check.")
                return
            }
            val parsedVersion = parseNumericVersion(versionName)
            if (parsedVersion == null) {
                Logger.w(
                    TAG,
                    "Unable to parse PCS versionName '$versionName'; skipping version check.",
                )
                return
            }
            assumeTrue(
                "PCS_VERSION_UNSUITABLE_FOR_TEST, current version is $versionName",
                isAtLeastVersion(parsedVersion, MIN_PCS_VERSION),
            )
        } catch (e: PackageManager.NameNotFoundException) {
            Logger.w(TAG, "PCS package $PCS_PACKAGE_NAME not found; skipping version check.", e)
        }
    }

    private fun isTargetPcsPixelModel(model: String?): Boolean {
        val trimmedModel = model?.trim() ?: return false
        if (PIXEL_FOLD_OR_TABLET_REGEX.containsMatchIn(trimmedModel)) {
            return true
        }
        val seriesNumber =
            PIXEL_SERIES_REGEX.find(trimmedModel)?.groupValues?.get(1)?.toIntOrNull()
                ?: return false
        return seriesNumber >= 7
    }

    private fun parseNumericVersion(versionName: String): List<Long>? {
        val match = PCS_VERSION_REGEX.find(versionName.trim()) ?: return null
        val parts = match.groupValues[1].split('.')
        val parsed = ArrayList<Long>(parts.size)
        for (part in parts) {
            parsed.add(part.toLongOrNull() ?: return null)
        }
        return parsed
    }

    private fun isAtLeastVersion(actual: List<Long>, min: List<Long>): Boolean {
        val maxSize = maxOf(actual.size, min.size)
        for (i in 0 until maxSize) {
            val actualPart = actual.getOrElse(i) { 0L }
            val minPart = min.getOrElse(i) { 0L }
            if (actualPart != minPart) {
                return actualPart > minPart
            }
        }
        return true
    }
}
