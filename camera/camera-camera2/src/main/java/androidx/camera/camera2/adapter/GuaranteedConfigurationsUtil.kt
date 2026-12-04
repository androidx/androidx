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

import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice.CameraDeviceSetup
import android.os.Build
import android.util.Size
import androidx.annotation.RequiresApi
import androidx.camera.camera2.compat.quirk.LowLightBoostStreamUseCaseQuirk
import androidx.camera.camera2.pipe.CameraMetadata
import androidx.camera.core.impl.ImageFormatConstants
import androidx.camera.core.impl.Quirks
import androidx.camera.core.impl.StreamUseCase
import androidx.camera.core.impl.SurfaceCombination
import androidx.camera.core.impl.SurfaceConfig
import androidx.camera.core.impl.SurfaceConfig.ConfigSize
import androidx.camera.core.impl.SurfaceConfig.ConfigType
import androidx.camera.core.impl.SurfaceConfig.ConfigType.JPEG
import androidx.camera.core.impl.SurfaceConfig.ConfigType.JPEG_R
import androidx.camera.core.impl.SurfaceConfig.ConfigType.PRIV
import androidx.camera.core.impl.SurfaceSizeDefinition
import androidx.camera.core.impl.stabilization.VideoStabilization

public object GuaranteedConfigurationsUtil {
    /**
     * The list of [SurfaceCombination] that are guaranteed to be queryable with feature combination
     * query APIs.
     *
     * When using these streams with the Camera2 framework API for feature combination query (i.e.
     * [android.hardware.camera2.CameraDevice.CameraDeviceSetup.isSessionConfigurationSupported]),
     * the [CameraCharacteristics.INFO_SESSION_CONFIGURATION_QUERY_VERSION] value on the device must
     * be at least [android.os.Build.VERSION_CODES.VANILLA_ICE_CREAM].
     *
     * Note that these stream combinations are not guaranteed to be always supported, but rather
     * guaranteed to provide a valid result via feature combination query (i.e.
     * [CameraDeviceSetup.isSessionConfigurationSupported] API).
     *
     * Note that these streams are not queryable with video stabilization.
     *
     * These combinations are generated based on the documentation of
     * [CameraCharacteristics.INFO_SESSION_CONFIGURATION_QUERY_VERSION].
     */
    public val QUERYABLE_VIC_FCQ_COMBINATIONS: List<SurfaceCombination> by lazy {
        generateVicQueryableFcqCombinations()
    }

    /**
     * The list of [SurfaceCombination] that are guaranteed to be queryable with feature combination
     * query APIs on Baklava (Android 16) and above.
     *
     * When using these streams with the Camera2 framework API for feature combination query (i.e.
     * [android.hardware.camera2.CameraDevice.CameraDeviceSetup.isSessionConfigurationSupported]),
     * the [CameraCharacteristics.INFO_SESSION_CONFIGURATION_QUERY_VERSION] value on the device must
     * be at least [android.os.Build.VERSION_CODES.BAKLAVA].
     *
     * Note that these streams are not queryable with preview stabilization.
     *
     * @see QUERYABLE_VIC_FCQ_COMBINATIONS
     */
    public val QUERYABLE_BAKLAVA_FCQ_COMBINATIONS: List<SurfaceCombination> by lazy {
        generateBaklavaQueryableFcqCombinations()
    }

    @JvmStatic
    public fun getLegacySupportedCombinationList(): List<SurfaceCombination> {
        val combinationList: MutableList<SurfaceCombination> = ArrayList()

        // (PRIV, MAXIMUM)
        SurfaceCombination()
            .apply { addSurfaceConfig(SurfaceConfig.create(ConfigType.PRIV, ConfigSize.MAXIMUM)) }
            .also { combinationList.add(it) }
        // (JPEG, MAXIMUM)
        SurfaceCombination()
            .apply { addSurfaceConfig(SurfaceConfig.create(ConfigType.JPEG, ConfigSize.MAXIMUM)) }
            .also { combinationList.add(it) }
        // (YUV, MAXIMUM)
        SurfaceCombination()
            .apply { addSurfaceConfig(SurfaceConfig.create(ConfigType.YUV, ConfigSize.MAXIMUM)) }
            .also { combinationList.add(it) }
        // Below two combinations are all supported in the combination
        // (PRIV, PREVIEW) + (JPEG, MAXIMUM)
        SurfaceCombination()
            .apply {
                addSurfaceConfig(SurfaceConfig.create(ConfigType.PRIV, ConfigSize.PREVIEW))
                addSurfaceConfig(SurfaceConfig.create(ConfigType.JPEG, ConfigSize.MAXIMUM))
            }
            .also { combinationList.add(it) }
        // (YUV, PREVIEW) + (JPEG, MAXIMUM)
        SurfaceCombination()
            .apply {
                addSurfaceConfig(SurfaceConfig.create(ConfigType.YUV, ConfigSize.PREVIEW))
                addSurfaceConfig(SurfaceConfig.create(ConfigType.JPEG, ConfigSize.MAXIMUM))
            }
            .also { combinationList.add(it) }
        // (PRIV, PREVIEW) + (PRIV, PREVIEW)
        SurfaceCombination()
            .apply {
                addSurfaceConfig(SurfaceConfig.create(ConfigType.PRIV, ConfigSize.PREVIEW))
                addSurfaceConfig(SurfaceConfig.create(ConfigType.PRIV, ConfigSize.PREVIEW))
            }
            .also { combinationList.add(it) }
        // (PRIV, PREVIEW) + (YUV, PREVIEW)
        SurfaceCombination()
            .apply {
                addSurfaceConfig(SurfaceConfig.create(ConfigType.PRIV, ConfigSize.PREVIEW))
                addSurfaceConfig(SurfaceConfig.create(ConfigType.YUV, ConfigSize.PREVIEW))
            }
            .also { combinationList.add(it) }
        // (PRIV, PREVIEW) + (PRIV, PREVIEW) + (JPEG, MAXIMUM)
        SurfaceCombination()
            .apply {
                addSurfaceConfig(SurfaceConfig.create(ConfigType.PRIV, ConfigSize.PREVIEW))
                addSurfaceConfig(SurfaceConfig.create(ConfigType.YUV, ConfigSize.PREVIEW))

                addSurfaceConfig(SurfaceConfig.create(ConfigType.JPEG, ConfigSize.MAXIMUM))
            }
            .also { combinationList.add(it) }
        return combinationList
    }

    @JvmStatic
    public fun getLimitedSupportedCombinationList(): List<SurfaceCombination> {
        val combinationList: MutableList<SurfaceCombination> = ArrayList()

        // (PRIV, PREVIEW) + (PRIV, RECORD)
        SurfaceCombination()
            .apply {
                addSurfaceConfig(SurfaceConfig.create(ConfigType.PRIV, ConfigSize.PREVIEW))
                addSurfaceConfig(SurfaceConfig.create(ConfigType.PRIV, ConfigSize.RECORD))
            }
            .also { combinationList.add(it) }
        // (PRIV, PREVIEW) + (YUV, RECORD)
        SurfaceCombination()
            .apply {
                addSurfaceConfig(SurfaceConfig.create(ConfigType.PRIV, ConfigSize.PREVIEW))
                addSurfaceConfig(SurfaceConfig.create(ConfigType.YUV, ConfigSize.RECORD))
            }
            .also { combinationList.add(it) }
        // (YUV, PREVIEW) + (YUV, RECORD)
        SurfaceCombination()
            .apply {
                addSurfaceConfig(SurfaceConfig.create(ConfigType.YUV, ConfigSize.PREVIEW))
                addSurfaceConfig(SurfaceConfig.create(ConfigType.YUV, ConfigSize.RECORD))
            }
            .also { combinationList.add(it) }
        // (PRIV, PREVIEW) + (PRIV, RECORD) + (JPEG, RECORD)
        SurfaceCombination()
            .apply {
                addSurfaceConfig(SurfaceConfig.create(ConfigType.PRIV, ConfigSize.PREVIEW))
                addSurfaceConfig(SurfaceConfig.create(ConfigType.PRIV, ConfigSize.RECORD))

                addSurfaceConfig(SurfaceConfig.create(ConfigType.JPEG, ConfigSize.RECORD))
            }
            .also { combinationList.add(it) }
        // (PRIV, PREVIEW) + (YUV, RECORD) + (JPEG, RECORD)
        SurfaceCombination()
            .apply {
                addSurfaceConfig(SurfaceConfig.create(ConfigType.PRIV, ConfigSize.PREVIEW))
                addSurfaceConfig(SurfaceConfig.create(ConfigType.YUV, ConfigSize.RECORD))

                addSurfaceConfig(SurfaceConfig.create(ConfigType.JPEG, ConfigSize.RECORD))
            }
            .also { combinationList.add(it) }
        // (YUV, PREVIEW) + (YUV, PREVIEW) + (JPEG, MAXIMUM)
        SurfaceCombination()
            .apply {
                addSurfaceConfig(SurfaceConfig.create(ConfigType.YUV, ConfigSize.PREVIEW))
                addSurfaceConfig(SurfaceConfig.create(ConfigType.YUV, ConfigSize.PREVIEW))

                addSurfaceConfig(SurfaceConfig.create(ConfigType.JPEG, ConfigSize.MAXIMUM))
            }
            .also { combinationList.add(it) }
        return combinationList
    }

    @JvmStatic
    public fun getFullSupportedCombinationList(): List<SurfaceCombination> {
        val combinationList: MutableList<SurfaceCombination> = ArrayList()

        // (PRIV, PREVIEW) + (PRIV, MAXIMUM)
        SurfaceCombination()
            .apply {
                addSurfaceConfig(SurfaceConfig.create(ConfigType.PRIV, ConfigSize.PREVIEW))
                addSurfaceConfig(SurfaceConfig.create(ConfigType.PRIV, ConfigSize.MAXIMUM))
            }
            .also { combinationList.add(it) }
        // (PRIV, PREVIEW) + (YUV, MAXIMUM)
        SurfaceCombination()
            .apply {
                addSurfaceConfig(SurfaceConfig.create(ConfigType.PRIV, ConfigSize.PREVIEW))
                addSurfaceConfig(SurfaceConfig.create(ConfigType.YUV, ConfigSize.MAXIMUM))
            }
            .also { combinationList.add(it) }
        // (YUV, PREVIEW) + (YUV, MAXIMUM)
        SurfaceCombination()
            .apply {
                addSurfaceConfig(SurfaceConfig.create(ConfigType.YUV, ConfigSize.PREVIEW))
                addSurfaceConfig(SurfaceConfig.create(ConfigType.YUV, ConfigSize.MAXIMUM))
            }
            .also { combinationList.add(it) }
        // (PRIV, PREVIEW) + (PRIV, PREVIEW) + (JPEG, MAXIMUM)
        SurfaceCombination()
            .apply {
                addSurfaceConfig(SurfaceConfig.create(ConfigType.PRIV, ConfigSize.PREVIEW))
                addSurfaceConfig(SurfaceConfig.create(ConfigType.PRIV, ConfigSize.PREVIEW))

                addSurfaceConfig(SurfaceConfig.create(ConfigType.JPEG, ConfigSize.MAXIMUM))
            }
            .also { combinationList.add(it) }
        // (YUV, VGA) + (PRIV, PREVIEW) + (YUV, MAXIMUM)
        SurfaceCombination()
            .apply {
                addSurfaceConfig(SurfaceConfig.create(ConfigType.YUV, ConfigSize.VGA))
                addSurfaceConfig(SurfaceConfig.create(ConfigType.PRIV, ConfigSize.PREVIEW))

                addSurfaceConfig(SurfaceConfig.create(ConfigType.YUV, ConfigSize.MAXIMUM))
            }
            .also { combinationList.add(it) }
        // (YUV, VGA) + (YUV, PREVIEW) + (YUV, MAXIMUM)
        SurfaceCombination()
            .apply {
                addSurfaceConfig(SurfaceConfig.create(ConfigType.YUV, ConfigSize.VGA))
                addSurfaceConfig(SurfaceConfig.create(ConfigType.YUV, ConfigSize.PREVIEW))

                addSurfaceConfig(SurfaceConfig.create(ConfigType.YUV, ConfigSize.MAXIMUM))
            }
            .also { combinationList.add(it) }
        return combinationList
    }

    @JvmStatic
    public fun getRAWSupportedCombinationList(): List<SurfaceCombination> {
        val combinationList: MutableList<SurfaceCombination> = ArrayList()

        // (RAW, MAXIMUM)
        SurfaceCombination()
            .apply { addSurfaceConfig(SurfaceConfig.create(ConfigType.RAW, ConfigSize.MAXIMUM)) }
            .also { combinationList.add(it) }
        // (PRIV, PREVIEW) + (RAW, MAXIMUM)
        SurfaceCombination()
            .apply {
                addSurfaceConfig(SurfaceConfig.create(ConfigType.PRIV, ConfigSize.PREVIEW))
                addSurfaceConfig(SurfaceConfig.create(ConfigType.RAW, ConfigSize.MAXIMUM))
            }
            .also { combinationList.add(it) }
        // (YUV, PREVIEW) + (RAW, MAXIMUM)
        SurfaceCombination()
            .apply {
                addSurfaceConfig(SurfaceConfig.create(ConfigType.YUV, ConfigSize.PREVIEW))
                addSurfaceConfig(SurfaceConfig.create(ConfigType.RAW, ConfigSize.MAXIMUM))
            }
            .also { combinationList.add(it) }
        // (PRIV, PREVIEW) + (PRIV, PREVIEW) + (RAW, MAXIMUM)
        SurfaceCombination()
            .apply {
                addSurfaceConfig(SurfaceConfig.create(ConfigType.PRIV, ConfigSize.PREVIEW))
                addSurfaceConfig(SurfaceConfig.create(ConfigType.PRIV, ConfigSize.PREVIEW))
                addSurfaceConfig(SurfaceConfig.create(ConfigType.RAW, ConfigSize.MAXIMUM))
            }
            .also { combinationList.add(it) }
        // (PRIV, PREVIEW) + (YUV, PREVIEW) + (RAW, MAXIMUM)
        SurfaceCombination()
            .apply {
                addSurfaceConfig(SurfaceConfig.create(ConfigType.PRIV, ConfigSize.PREVIEW))
                addSurfaceConfig(SurfaceConfig.create(ConfigType.YUV, ConfigSize.PREVIEW))
                addSurfaceConfig(SurfaceConfig.create(ConfigType.RAW, ConfigSize.MAXIMUM))
            }
            .also { combinationList.add(it) }
        // (YUV, PREVIEW) + (YUV, PREVIEW) + (RAW, MAXIMUM)
        SurfaceCombination()
            .apply {
                addSurfaceConfig(SurfaceConfig.create(ConfigType.YUV, ConfigSize.PREVIEW))
                addSurfaceConfig(SurfaceConfig.create(ConfigType.YUV, ConfigSize.PREVIEW))
                addSurfaceConfig(SurfaceConfig.create(ConfigType.RAW, ConfigSize.MAXIMUM))
            }
            .also { combinationList.add(it) }
        // (PRIV, PREVIEW) + (JPEG, MAXIMUM) + (RAW, MAXIMUM)
        SurfaceCombination()
            .apply {
                addSurfaceConfig(SurfaceConfig.create(ConfigType.PRIV, ConfigSize.PREVIEW))
                addSurfaceConfig(SurfaceConfig.create(ConfigType.JPEG, ConfigSize.MAXIMUM))
                addSurfaceConfig(SurfaceConfig.create(ConfigType.RAW, ConfigSize.MAXIMUM))
            }
            .also { combinationList.add(it) }
        // (YUV, PREVIEW) + (JPEG, MAXIMUM) + (RAW, MAXIMUM)
        SurfaceCombination()
            .apply {
                addSurfaceConfig(SurfaceConfig.create(ConfigType.YUV, ConfigSize.PREVIEW))
                addSurfaceConfig(SurfaceConfig.create(ConfigType.JPEG, ConfigSize.MAXIMUM))
                addSurfaceConfig(SurfaceConfig.create(ConfigType.RAW, ConfigSize.MAXIMUM))
            }
            .also { combinationList.add(it) }
        return combinationList
    }

    @JvmStatic
    public fun getBurstSupportedCombinationList(): List<SurfaceCombination> {
        val combinationList: MutableList<SurfaceCombination> = ArrayList()
        // (PRIV, PREVIEW) + (PRIV, MAXIMUM)
        SurfaceCombination()
            .apply {
                addSurfaceConfig(SurfaceConfig.create(ConfigType.PRIV, ConfigSize.PREVIEW))
                addSurfaceConfig(SurfaceConfig.create(ConfigType.PRIV, ConfigSize.MAXIMUM))
            }
            .also { combinationList.add(it) }
        // (PRIV, PREVIEW) + (YUV, MAXIMUM)
        SurfaceCombination()
            .apply {
                addSurfaceConfig(SurfaceConfig.create(ConfigType.PRIV, ConfigSize.PREVIEW))
                addSurfaceConfig(SurfaceConfig.create(ConfigType.YUV, ConfigSize.MAXIMUM))
            }
            .also { combinationList.add(it) }
        // (YUV, PREVIEW) + (YUV, MAXIMUM)
        SurfaceCombination()
            .apply {
                addSurfaceConfig(SurfaceConfig.create(ConfigType.YUV, ConfigSize.PREVIEW))
                addSurfaceConfig(SurfaceConfig.create(ConfigType.YUV, ConfigSize.MAXIMUM))
            }
            .also { combinationList.add(it) }
        return combinationList
    }

    @JvmStatic
    public fun getLevel3SupportedCombinationList(): List<SurfaceCombination> {
        val combinationList: MutableList<SurfaceCombination> = ArrayList()
        // (PRIV, PREVIEW) + (PRIV, VGA) + (YUV, MAXIMUM) + (RAW, MAXIMUM)
        SurfaceCombination()
            .apply {
                addSurfaceConfig(SurfaceConfig.create(ConfigType.PRIV, ConfigSize.PREVIEW))
                addSurfaceConfig(SurfaceConfig.create(ConfigType.PRIV, ConfigSize.VGA))
                addSurfaceConfig(SurfaceConfig.create(ConfigType.YUV, ConfigSize.MAXIMUM))
                addSurfaceConfig(SurfaceConfig.create(ConfigType.RAW, ConfigSize.MAXIMUM))
            }
            .also { combinationList.add(it) }
        // (PRIV, PREVIEW) + (PRIV, VGA) + (JPEG, MAXIMUM) + (RAW, MAXIMUM)
        SurfaceCombination()
            .apply {
                addSurfaceConfig(SurfaceConfig.create(ConfigType.PRIV, ConfigSize.PREVIEW))
                addSurfaceConfig(SurfaceConfig.create(ConfigType.PRIV, ConfigSize.VGA))
                addSurfaceConfig(SurfaceConfig.create(ConfigType.JPEG, ConfigSize.MAXIMUM))
                addSurfaceConfig(SurfaceConfig.create(ConfigType.RAW, ConfigSize.MAXIMUM))
            }
            .also { combinationList.add(it) }
        return combinationList
    }

    /**
     * Returns the mandatory stream combinations for devices supporting
     * [android.hardware.camera2.CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_ULTRA_HIGH_RESOLUTION_SENSOR]
     * per [android.hardware.camera2.CameraDevice.createCaptureSession].
     *
     * Because [SurfaceCombination.getOrderedSupportedSurfaceConfigList] matches combinations with
     * an exact stream count rather than subsets, CameraX includes 1-stream subset rows alongside
     * the explicit 2-stream (`(YUV|JPEG|RAW, MAX_RES MAX) + (PRIV|YUV, DEFAULT PREVIEW)`) and
     * 3-stream rows from the Camera2 table.
     */
    @JvmStatic
    public fun getUltraHighResolutionSupportedCombinationList(): List<SurfaceCombination> {
        val combinationList: MutableList<SurfaceCombination> = ArrayList()

        // (YUV, ULTRA_MAXIMUM)
        SurfaceCombination()
            .apply {
                addSurfaceConfig(SurfaceConfig.create(ConfigType.YUV, ConfigSize.ULTRA_MAXIMUM))
            }
            .also { combinationList.add(it) }

        // (JPEG, ULTRA_MAXIMUM)
        SurfaceCombination()
            .apply {
                addSurfaceConfig(SurfaceConfig.create(ConfigType.JPEG, ConfigSize.ULTRA_MAXIMUM))
            }
            .also { combinationList.add(it) }

        // (RAW, ULTRA_MAXIMUM)
        SurfaceCombination()
            .apply {
                addSurfaceConfig(SurfaceConfig.create(ConfigType.RAW, ConfigSize.ULTRA_MAXIMUM))
            }
            .also { combinationList.add(it) }

        // (YUV, ULTRA_MAXIMUM) + (PRIV, PREVIEW)
        SurfaceCombination()
            .apply {
                addSurfaceConfig(SurfaceConfig.create(ConfigType.YUV, ConfigSize.ULTRA_MAXIMUM))
                addSurfaceConfig(SurfaceConfig.create(ConfigType.PRIV, ConfigSize.PREVIEW))
            }
            .also { combinationList.add(it) }

        // (YUV, ULTRA_MAXIMUM) + (YUV, PREVIEW)
        SurfaceCombination()
            .apply {
                addSurfaceConfig(SurfaceConfig.create(ConfigType.YUV, ConfigSize.ULTRA_MAXIMUM))
                addSurfaceConfig(SurfaceConfig.create(ConfigType.YUV, ConfigSize.PREVIEW))
            }
            .also { combinationList.add(it) }

        // (JPEG, ULTRA_MAXIMUM) + (PRIV, PREVIEW)
        SurfaceCombination()
            .apply {
                addSurfaceConfig(SurfaceConfig.create(ConfigType.JPEG, ConfigSize.ULTRA_MAXIMUM))
                addSurfaceConfig(SurfaceConfig.create(ConfigType.PRIV, ConfigSize.PREVIEW))
            }
            .also { combinationList.add(it) }

        // (JPEG, ULTRA_MAXIMUM) + (YUV, PREVIEW)
        SurfaceCombination()
            .apply {
                addSurfaceConfig(SurfaceConfig.create(ConfigType.JPEG, ConfigSize.ULTRA_MAXIMUM))
                addSurfaceConfig(SurfaceConfig.create(ConfigType.YUV, ConfigSize.PREVIEW))
            }
            .also { combinationList.add(it) }

        // (RAW, ULTRA_MAXIMUM) + (PRIV, PREVIEW)
        SurfaceCombination()
            .apply {
                addSurfaceConfig(SurfaceConfig.create(ConfigType.RAW, ConfigSize.ULTRA_MAXIMUM))
                addSurfaceConfig(SurfaceConfig.create(ConfigType.PRIV, ConfigSize.PREVIEW))
            }
            .also { combinationList.add(it) }

        // (RAW, ULTRA_MAXIMUM) + (YUV, PREVIEW)
        SurfaceCombination()
            .apply {
                addSurfaceConfig(SurfaceConfig.create(ConfigType.RAW, ConfigSize.ULTRA_MAXIMUM))
                addSurfaceConfig(SurfaceConfig.create(ConfigType.YUV, ConfigSize.PREVIEW))
            }
            .also { combinationList.add(it) }

        // (YUV, ULTRA_MAXIMUM) + (PRIV, PREVIEW) + (PRIV, RECORD)
        SurfaceCombination()
            .apply {
                addSurfaceConfig(SurfaceConfig.create(ConfigType.YUV, ConfigSize.ULTRA_MAXIMUM))
                addSurfaceConfig(SurfaceConfig.create(ConfigType.PRIV, ConfigSize.PREVIEW))
                addSurfaceConfig(SurfaceConfig.create(ConfigType.PRIV, ConfigSize.RECORD))
            }
            .also { combinationList.add(it) }

        // (JPEG, ULTRA_MAXIMUM) + (PRIV, PREVIEW) + (PRIV, RECORD)
        SurfaceCombination()
            .apply {
                addSurfaceConfig(SurfaceConfig.create(ConfigType.JPEG, ConfigSize.ULTRA_MAXIMUM))
                addSurfaceConfig(SurfaceConfig.create(ConfigType.PRIV, ConfigSize.PREVIEW))
                addSurfaceConfig(SurfaceConfig.create(ConfigType.PRIV, ConfigSize.RECORD))
            }
            .also { combinationList.add(it) }

        // (RAW, ULTRA_MAXIMUM) + (PRIV, PREVIEW) + (PRIV, RECORD)
        SurfaceCombination()
            .apply {
                addSurfaceConfig(SurfaceConfig.create(ConfigType.RAW, ConfigSize.ULTRA_MAXIMUM))
                addSurfaceConfig(SurfaceConfig.create(ConfigType.PRIV, ConfigSize.PREVIEW))
                addSurfaceConfig(SurfaceConfig.create(ConfigType.PRIV, ConfigSize.RECORD))
            }
            .also { combinationList.add(it) }

        // (YUV, ULTRA_MAXIMUM) + (PRIV, PREVIEW) + (JPEG, MAXIMUM)
        SurfaceCombination()
            .apply {
                addSurfaceConfig(SurfaceConfig.create(ConfigType.YUV, ConfigSize.ULTRA_MAXIMUM))
                addSurfaceConfig(SurfaceConfig.create(ConfigType.PRIV, ConfigSize.PREVIEW))
                addSurfaceConfig(SurfaceConfig.create(ConfigType.JPEG, ConfigSize.MAXIMUM))
            }
            .also { combinationList.add(it) }

        // (JPEG, ULTRA_MAXIMUM) + (PRIV, PREVIEW) + (JPEG, MAXIMUM)
        SurfaceCombination()
            .apply {
                addSurfaceConfig(SurfaceConfig.create(ConfigType.JPEG, ConfigSize.ULTRA_MAXIMUM))
                addSurfaceConfig(SurfaceConfig.create(ConfigType.PRIV, ConfigSize.PREVIEW))
                addSurfaceConfig(SurfaceConfig.create(ConfigType.JPEG, ConfigSize.MAXIMUM))
            }
            .also { combinationList.add(it) }

        // (RAW, ULTRA_MAXIMUM) + (PRIV, PREVIEW) + (JPEG, MAXIMUM)
        SurfaceCombination()
            .apply {
                addSurfaceConfig(SurfaceConfig.create(ConfigType.RAW, ConfigSize.ULTRA_MAXIMUM))
                addSurfaceConfig(SurfaceConfig.create(ConfigType.PRIV, ConfigSize.PREVIEW))
                addSurfaceConfig(SurfaceConfig.create(ConfigType.JPEG, ConfigSize.MAXIMUM))
            }
            .also { combinationList.add(it) }

        // (YUV, ULTRA_MAXIMUM) + (PRIV, PREVIEW) + (YUV, MAXIMUM)
        // Covers (YUV, ULTRA_MAXIMUM) + (PRIV, PREVIEW) + (YUV, RECORD) in the guaranteed table.
        SurfaceCombination()
            .apply {
                addSurfaceConfig(SurfaceConfig.create(ConfigType.YUV, ConfigSize.ULTRA_MAXIMUM))
                addSurfaceConfig(SurfaceConfig.create(ConfigType.PRIV, ConfigSize.PREVIEW))
                addSurfaceConfig(SurfaceConfig.create(ConfigType.YUV, ConfigSize.MAXIMUM))
            }
            .also { combinationList.add(it) }

        // (JPEG, ULTRA_MAXIMUM) + (PRIV, PREVIEW) + (YUV, MAXIMUM)
        // Covers (JPEG, ULTRA_MAXIMUM) + (PRIV, PREVIEW) + (YUV, RECORD) in the guaranteed table.
        SurfaceCombination()
            .apply {
                addSurfaceConfig(SurfaceConfig.create(ConfigType.JPEG, ConfigSize.ULTRA_MAXIMUM))
                addSurfaceConfig(SurfaceConfig.create(ConfigType.PRIV, ConfigSize.PREVIEW))
                addSurfaceConfig(SurfaceConfig.create(ConfigType.YUV, ConfigSize.MAXIMUM))
            }
            .also { combinationList.add(it) }

        // (RAW, ULTRA_MAXIMUM) + (PRIV, PREVIEW) + (YUV, MAXIMUM)
        // Covers (RAW, ULTRA_MAXIMUM) + (PRIV, PREVIEW) + (YUV, RECORD) in the guaranteed table.
        SurfaceCombination()
            .apply {
                addSurfaceConfig(SurfaceConfig.create(ConfigType.RAW, ConfigSize.ULTRA_MAXIMUM))
                addSurfaceConfig(SurfaceConfig.create(ConfigType.PRIV, ConfigSize.PREVIEW))
                addSurfaceConfig(SurfaceConfig.create(ConfigType.YUV, ConfigSize.MAXIMUM))
            }
            .also { combinationList.add(it) }

        // (YUV, ULTRA_MAXIMUM) + (PRIV, PREVIEW) + (RAW, MAXIMUM)
        SurfaceCombination()
            .apply {
                addSurfaceConfig(SurfaceConfig.create(ConfigType.YUV, ConfigSize.ULTRA_MAXIMUM))
                addSurfaceConfig(SurfaceConfig.create(ConfigType.PRIV, ConfigSize.PREVIEW))
                addSurfaceConfig(SurfaceConfig.create(ConfigType.RAW, ConfigSize.MAXIMUM))
            }
            .also { combinationList.add(it) }

        // (JPEG, ULTRA_MAXIMUM) + (PRIV, PREVIEW) + (RAW, MAXIMUM)
        SurfaceCombination()
            .apply {
                addSurfaceConfig(SurfaceConfig.create(ConfigType.JPEG, ConfigSize.ULTRA_MAXIMUM))
                addSurfaceConfig(SurfaceConfig.create(ConfigType.PRIV, ConfigSize.PREVIEW))
                addSurfaceConfig(SurfaceConfig.create(ConfigType.RAW, ConfigSize.MAXIMUM))
            }
            .also { combinationList.add(it) }

        // (RAW, ULTRA_MAXIMUM) + (PRIV, PREVIEW) + (RAW, MAXIMUM)
        SurfaceCombination()
            .apply {
                addSurfaceConfig(SurfaceConfig.create(ConfigType.RAW, ConfigSize.ULTRA_MAXIMUM))
                addSurfaceConfig(SurfaceConfig.create(ConfigType.PRIV, ConfigSize.PREVIEW))
                addSurfaceConfig(SurfaceConfig.create(ConfigType.RAW, ConfigSize.MAXIMUM))
            }
            .also { combinationList.add(it) }

        return combinationList
    }

    /** Returns the minimally guaranteed stream combinations for Ultra HDR. */
    @JvmStatic
    public fun getUltraHdrSupportedCombinationList(): List<SurfaceCombination> {
        // Due to the unique characteristics of JPEG/R, some devices might configure an extra 8-bit
        // JPEG stream internally in addition to the 10-bit YUV stream. The 10-bit mandatory
        // stream combination table is actually not suitable for use. Adds only (PRIV, PREVIEW) +
        // (JPEG_R, MAXIMUM), which is guaranteed by CTS test, as the supported combination.

        val combinationList: MutableList<SurfaceCombination> = ArrayList()

        // (JPEG_R, MAXIMUM)
        SurfaceCombination()
            .apply { addSurfaceConfig(SurfaceConfig.create(ConfigType.JPEG_R, ConfigSize.MAXIMUM)) }
            .also { combinationList.add(it) }

        // (PRIV, PREVIEW) + (JPEG_R, MAXIMUM)
        SurfaceCombination()
            .apply {
                addSurfaceConfig(SurfaceConfig.create(ConfigType.PRIV, ConfigSize.PREVIEW))
                addSurfaceConfig(SurfaceConfig.create(ConfigType.JPEG_R, ConfigSize.MAXIMUM))
            }
            .also { combinationList.add(it) }

        return combinationList
    }

    @JvmStatic
    public fun getConcurrentSupportedCombinationList(): List<SurfaceCombination> {
        val combinationList: MutableList<SurfaceCombination> = ArrayList()
        // (YUV, s1440p)
        SurfaceCombination()
            .apply { addSurfaceConfig(SurfaceConfig.create(ConfigType.YUV, ConfigSize.S1440P_4_3)) }
            .also { combinationList.add(it) }
        // (PRIV, s1440p)
        SurfaceCombination()
            .apply {
                addSurfaceConfig(SurfaceConfig.create(ConfigType.PRIV, ConfigSize.S1440P_4_3))
            }
            .also { combinationList.add(it) }
        // (JPEG, s1440p)
        SurfaceCombination()
            .apply {
                addSurfaceConfig(SurfaceConfig.create(ConfigType.JPEG, ConfigSize.S1440P_4_3))
            }
            .also { combinationList.add(it) }
        // (YUV, s720p) + (JPEG, s1440p)
        SurfaceCombination()
            .apply {
                addSurfaceConfig(SurfaceConfig.create(ConfigType.YUV, ConfigSize.S720P_16_9))
                addSurfaceConfig(SurfaceConfig.create(ConfigType.JPEG, ConfigSize.S1440P_4_3))
            }
            .also { combinationList.add(it) }
        // (PRIV, s720p) + (JPEG, s1440p)
        SurfaceCombination()
            .apply {
                addSurfaceConfig(SurfaceConfig.create(ConfigType.PRIV, ConfigSize.S720P_16_9))
                addSurfaceConfig(SurfaceConfig.create(ConfigType.JPEG, ConfigSize.S1440P_4_3))
            }
            .also { combinationList.add(it) }
        // (YUV, s720p) + (YUV, s1440p)
        SurfaceCombination()
            .apply {
                addSurfaceConfig(SurfaceConfig.create(ConfigType.YUV, ConfigSize.S720P_16_9))
                addSurfaceConfig(SurfaceConfig.create(ConfigType.YUV, ConfigSize.S1440P_4_3))
            }
            .also { combinationList.add(it) }
        // (YUV, s720p) + (PRIV, s1440p)
        SurfaceCombination()
            .apply {
                addSurfaceConfig(SurfaceConfig.create(ConfigType.YUV, ConfigSize.S720P_16_9))
                addSurfaceConfig(SurfaceConfig.create(ConfigType.PRIV, ConfigSize.S1440P_4_3))
            }
            .also { combinationList.add(it) }
        // (PRIV, s720p) + (YUV, s1440p)
        SurfaceCombination()
            .apply {
                addSurfaceConfig(SurfaceConfig.create(ConfigType.PRIV, ConfigSize.S720P_16_9))
                addSurfaceConfig(SurfaceConfig.create(ConfigType.YUV, ConfigSize.S1440P_4_3))
            }
            .also { combinationList.add(it) }
        // (PRIV, s720p) + (PRIV, s1440p)
        SurfaceCombination()
            .apply {
                addSurfaceConfig(SurfaceConfig.create(ConfigType.PRIV, ConfigSize.S720P_16_9))
                addSurfaceConfig(SurfaceConfig.create(ConfigType.PRIV, ConfigSize.S1440P_4_3))
            }
            .also { combinationList.add(it) }
        return combinationList
    }

    @JvmStatic
    public fun generateSupportedCombinationList(
        hardwareLevel: Int,
        isRawSupported: Boolean,
        isBurstCaptureSupported: Boolean,
    ): List<SurfaceCombination> {
        val surfaceCombinations: MutableList<SurfaceCombination> = arrayListOf()
        surfaceCombinations.addAll(getLegacySupportedCombinationList())
        if (
            hardwareLevel == CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED ||
                hardwareLevel == CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_EXTERNAL ||
                hardwareLevel == CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL ||
                hardwareLevel == CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_3
        ) {
            surfaceCombinations.addAll(getLimitedSupportedCombinationList())
        }
        if (
            hardwareLevel == CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL ||
                hardwareLevel == CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_3
        ) {
            surfaceCombinations.addAll(getFullSupportedCombinationList())
        }

        if (isRawSupported) {
            surfaceCombinations.addAll(getRAWSupportedCombinationList())
        }
        if (
            isBurstCaptureSupported &&
                hardwareLevel == CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED
        ) {
            surfaceCombinations.addAll(getBurstSupportedCombinationList())
        }
        if (hardwareLevel == CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_3) {
            surfaceCombinations.addAll(getLevel3SupportedCombinationList())
        }
        return surfaceCombinations
    }

    /**
     * Returns the minimally guaranteed stream combinations when one or more streams are configured
     * as a 10-bit input.
     */
    @JvmStatic
    public fun get10BitSupportedCombinationList(): List<SurfaceCombination> {
        return listOf(
            // (PRIV, MAXIMUM)
            SurfaceCombination().apply {
                addSurfaceConfig(SurfaceConfig.create(ConfigType.PRIV, ConfigSize.MAXIMUM))
            },
            // (YUV, MAXIMUM)
            SurfaceCombination().apply {
                addSurfaceConfig(SurfaceConfig.create(ConfigType.YUV, ConfigSize.MAXIMUM))
            },
            // (PRIV, PREVIEW) + (JPEG, MAXIMUM)
            SurfaceCombination().apply {
                addSurfaceConfig(SurfaceConfig.create(ConfigType.PRIV, ConfigSize.PREVIEW))
                addSurfaceConfig(SurfaceConfig.create(ConfigType.JPEG, ConfigSize.MAXIMUM))
            },
            // (PRIV, PREVIEW) + (YUV, MAXIMUM)
            SurfaceCombination().apply {
                addSurfaceConfig(SurfaceConfig.create(ConfigType.PRIV, ConfigSize.PREVIEW))
                addSurfaceConfig(SurfaceConfig.create(ConfigType.YUV, ConfigSize.MAXIMUM))
            },
            // (YUV, PREVIEW) + (YUV, MAXIMUM)
            SurfaceCombination().apply {
                addSurfaceConfig(SurfaceConfig.create(ConfigType.YUV, ConfigSize.PREVIEW))
                addSurfaceConfig(SurfaceConfig.create(ConfigType.YUV, ConfigSize.MAXIMUM))
            },
            // (PRIV, PREVIEW) + (PRIV, RECORD)
            SurfaceCombination().apply {
                addSurfaceConfig(SurfaceConfig.create(ConfigType.PRIV, ConfigSize.PREVIEW))
                addSurfaceConfig(SurfaceConfig.create(ConfigType.PRIV, ConfigSize.RECORD))
            },
            // (PRIV, PREVIEW) + (PRIV, RECORD) + (YUV, RECORD)
            SurfaceCombination().apply {
                addSurfaceConfig(SurfaceConfig.create(ConfigType.PRIV, ConfigSize.PREVIEW))
                addSurfaceConfig(SurfaceConfig.create(ConfigType.PRIV, ConfigSize.RECORD))
                addSurfaceConfig(SurfaceConfig.create(ConfigType.YUV, ConfigSize.RECORD))
            },
            // (PRIV, PREVIEW) + (PRIV, RECORD) + (JPEG, RECORD)
            SurfaceCombination().apply {
                addSurfaceConfig(SurfaceConfig.create(ConfigType.PRIV, ConfigSize.PREVIEW))
                addSurfaceConfig(SurfaceConfig.create(ConfigType.PRIV, ConfigSize.RECORD))
                addSurfaceConfig(SurfaceConfig.create(ConfigType.JPEG, ConfigSize.RECORD))
            },
        )
    }

    /**
     * Returns the entire supported stream combinations for devices with Stream Use Case capability
     */
    @RequiresApi(api = Build.VERSION_CODES.TIRAMISU)
    public fun getStreamUseCaseSupportedCombinationList(
        quirks: Quirks? = null
    ): List<SurfaceCombination> {
        if (quirks?.contains(LowLightBoostStreamUseCaseQuirk::class.java) == true) {
            return listOf(
                // (PRIV, PREVIEW, PREVIEW)
                SurfaceCombination().apply {
                    addSurfaceConfig(
                        SurfaceConfig.create(
                            ConfigType.PRIV,
                            ConfigSize.PREVIEW,
                            StreamUseCase.PREVIEW,
                        )
                    )
                }
            ) + getStreamUseCaseSupportedCombinationList(quirks = null)
        }
        return listOf<SurfaceCombination>(
            // (PRIV, s1440p, PREVIEW_VIDEO_STILL)
            SurfaceCombination().apply {
                addSurfaceConfig(
                    SurfaceConfig.create(
                        ConfigType.PRIV,
                        ConfigSize.S1440P_4_3,
                        StreamUseCase.PREVIEW_VIDEO_STILL,
                    )
                )
            },
            // (YUV, s1440p, PREVIEW_VIDEO_STILL)
            SurfaceCombination().apply {
                addSurfaceConfig(
                    SurfaceConfig.create(
                        ConfigType.YUV,
                        ConfigSize.S1440P_4_3,
                        StreamUseCase.PREVIEW_VIDEO_STILL,
                    )
                )
            },
            // (PRIV, RECORD, VIDEO_RECORD)
            SurfaceCombination().apply {
                addSurfaceConfig(
                    SurfaceConfig.create(
                        ConfigType.PRIV,
                        ConfigSize.RECORD,
                        StreamUseCase.VIDEO_RECORD,
                    )
                )
            },
            // (YUV, RECORD, VIDEO_RECORD)
            SurfaceCombination().apply {
                addSurfaceConfig(
                    SurfaceConfig.create(
                        ConfigType.YUV,
                        ConfigSize.RECORD,
                        StreamUseCase.VIDEO_RECORD,
                    )
                )
            },
            // (JPEG, MAXIMUM, STILL_CAPTURE)
            SurfaceCombination().apply {
                addSurfaceConfig(
                    SurfaceConfig.create(
                        ConfigType.JPEG,
                        ConfigSize.MAXIMUM,
                        StreamUseCase.STILL_CAPTURE,
                    )
                )
            },
            // (YUV, MAXIMUM, STILL_CAPTURE)
            SurfaceCombination().apply {
                addSurfaceConfig(
                    SurfaceConfig.create(
                        ConfigType.YUV,
                        ConfigSize.MAXIMUM,
                        StreamUseCase.STILL_CAPTURE,
                    )
                )
            },
            // (PRIV, PREVIEW, PREVIEW) + (JPEG, MAXIMUM, STILL_CAPTURE)
            SurfaceCombination().apply {
                addSurfaceConfig(
                    SurfaceConfig.create(ConfigType.PRIV, ConfigSize.PREVIEW, StreamUseCase.PREVIEW)
                )
                addSurfaceConfig(
                    SurfaceConfig.create(
                        ConfigType.JPEG,
                        ConfigSize.MAXIMUM,
                        StreamUseCase.STILL_CAPTURE,
                    )
                )
            },
            // (PRIV, PREVIEW, PREVIEW) + (YUV, MAXIMUM, STILL_CAPTURE)
            SurfaceCombination().apply {
                addSurfaceConfig(
                    SurfaceConfig.create(ConfigType.PRIV, ConfigSize.PREVIEW, StreamUseCase.PREVIEW)
                )
                addSurfaceConfig(
                    SurfaceConfig.create(
                        ConfigType.YUV,
                        ConfigSize.MAXIMUM,
                        StreamUseCase.STILL_CAPTURE,
                    )
                )
            },
            // (PRIV, PREVIEW, PREVIEW) + (PRIV, RECORD, VIDEO_RECORD)
            SurfaceCombination().apply {
                addSurfaceConfig(
                    SurfaceConfig.create(ConfigType.PRIV, ConfigSize.PREVIEW, StreamUseCase.PREVIEW)
                )
                addSurfaceConfig(
                    SurfaceConfig.create(
                        ConfigType.PRIV,
                        ConfigSize.RECORD,
                        StreamUseCase.VIDEO_RECORD,
                    )
                )
            },
            // (PRIV, PREVIEW, PREVIEW) + (YUV, RECORD, VIDEO_RECORD)
            SurfaceCombination().apply {
                addSurfaceConfig(
                    SurfaceConfig.create(ConfigType.PRIV, ConfigSize.PREVIEW, StreamUseCase.PREVIEW)
                )
                addSurfaceConfig(
                    SurfaceConfig.create(
                        ConfigType.YUV,
                        ConfigSize.RECORD,
                        StreamUseCase.VIDEO_RECORD,
                    )
                )
            },
            // (PRIV, PREVIEW, PREVIEW) + (YUV, PREVIEW, PREVIEW)
            SurfaceCombination().apply {
                addSurfaceConfig(
                    SurfaceConfig.create(ConfigType.PRIV, ConfigSize.PREVIEW, StreamUseCase.PREVIEW)
                )
                addSurfaceConfig(
                    SurfaceConfig.create(ConfigType.YUV, ConfigSize.PREVIEW, StreamUseCase.PREVIEW)
                )
            },
            // (PRIV, PREVIEW, PREVIEW) + (PRIV, RECORD, VIDEO_RECORD) +
            // (JPEG, RECORD, STILL_CAPTURE)
            SurfaceCombination().apply {
                addSurfaceConfig(
                    SurfaceConfig.create(ConfigType.PRIV, ConfigSize.PREVIEW, StreamUseCase.PREVIEW)
                )
                addSurfaceConfig(
                    SurfaceConfig.create(
                        ConfigType.PRIV,
                        ConfigSize.RECORD,
                        StreamUseCase.VIDEO_RECORD,
                    )
                )
                addSurfaceConfig(
                    SurfaceConfig.create(
                        ConfigType.JPEG,
                        ConfigSize.RECORD,
                        StreamUseCase.STILL_CAPTURE,
                    )
                )
            },
            // (PRIV, PREVIEW, PREVIEW) + (YUV, RECORD, VIDEO_RECORD) +
            // (JPEG, RECORD, STILL_CAPTURE)
            SurfaceCombination().apply {
                addSurfaceConfig(
                    SurfaceConfig.create(ConfigType.PRIV, ConfigSize.PREVIEW, StreamUseCase.PREVIEW)
                )
                addSurfaceConfig(
                    SurfaceConfig.create(
                        ConfigType.YUV,
                        ConfigSize.RECORD,
                        StreamUseCase.VIDEO_RECORD,
                    )
                )
                addSurfaceConfig(
                    SurfaceConfig.create(
                        ConfigType.JPEG,
                        ConfigSize.RECORD,
                        StreamUseCase.STILL_CAPTURE,
                    )
                )
            },
            // (PRIV, PREVIEW, PREVIEW) + (YUV, PREVIEW, PREVIEW) + (JPEG, MAXIMUM, STILL_CAPTURE)
            SurfaceCombination().apply {
                addSurfaceConfig(
                    SurfaceConfig.create(ConfigType.PRIV, ConfigSize.PREVIEW, StreamUseCase.PREVIEW)
                )
                addSurfaceConfig(
                    SurfaceConfig.create(ConfigType.YUV, ConfigSize.PREVIEW, StreamUseCase.PREVIEW)
                )
                addSurfaceConfig(
                    SurfaceConfig.create(
                        ConfigType.JPEG,
                        ConfigSize.MAXIMUM,
                        StreamUseCase.STILL_CAPTURE,
                    )
                )
            },
        )
    }

    @JvmStatic
    public fun getPreviewStabilizationSupportedCombinationList(): List<SurfaceCombination> {
        val combinationList: MutableList<SurfaceCombination> = ArrayList()
        // (PRIV, s1440p)
        SurfaceCombination()
            .apply {
                addSurfaceConfig(SurfaceConfig.create(ConfigType.PRIV, ConfigSize.S1440P_4_3))
            }
            .also { combinationList.add(it) }
        // (YUV, s1440p)
        SurfaceCombination()
            .apply { addSurfaceConfig(SurfaceConfig.create(ConfigType.YUV, ConfigSize.S1440P_4_3)) }
            .also { combinationList.add(it) }
        // (PRIV, s1440p) + (JPEG, MAXIMUM)
        SurfaceCombination()
            .apply {
                addSurfaceConfig(SurfaceConfig.create(ConfigType.PRIV, ConfigSize.S1440P_4_3))
                addSurfaceConfig(SurfaceConfig.create(ConfigType.JPEG, ConfigSize.MAXIMUM))
            }
            .also { combinationList.add(it) }
        // (YUV, s1440p) + (JPEG, MAXIMUM)
        SurfaceCombination()
            .apply {
                addSurfaceConfig(SurfaceConfig.create(ConfigType.YUV, ConfigSize.S1440P_4_3))
                addSurfaceConfig(SurfaceConfig.create(ConfigType.JPEG, ConfigSize.MAXIMUM))
            }
            .also { combinationList.add(it) }
        // (PRIV, s1440p) + (YUV, MAXIMUM)
        SurfaceCombination()
            .apply {
                addSurfaceConfig(SurfaceConfig.create(ConfigType.PRIV, ConfigSize.S1440P_4_3))
                addSurfaceConfig(SurfaceConfig.create(ConfigType.YUV, ConfigSize.MAXIMUM))
            }
            .also { combinationList.add(it) }
        // (YUV, s1440p) + (YUV, MAXIMUM)
        SurfaceCombination()
            .apply {
                addSurfaceConfig(SurfaceConfig.create(ConfigType.YUV, ConfigSize.S1440P_4_3))
                addSurfaceConfig(SurfaceConfig.create(ConfigType.YUV, ConfigSize.MAXIMUM))
            }
            .also { combinationList.add(it) }
        // (PRIV, PREVIEW) + (PRIV, s1440)
        SurfaceCombination()
            .apply {
                addSurfaceConfig(SurfaceConfig.create(ConfigType.PRIV, ConfigSize.PREVIEW))
                addSurfaceConfig(SurfaceConfig.create(ConfigType.PRIV, ConfigSize.S1440P_4_3))
            }
            .also { combinationList.add(it) }
        // (YUV, PREVIEW) + (PRIV, s1440)
        SurfaceCombination()
            .apply {
                addSurfaceConfig(SurfaceConfig.create(ConfigType.YUV, ConfigSize.PREVIEW))
                addSurfaceConfig(SurfaceConfig.create(ConfigType.PRIV, ConfigSize.S1440P_4_3))
            }
            .also { combinationList.add(it) }
        // (PRIV, PREVIEW) + (YUV, s1440)
        SurfaceCombination()
            .apply {
                addSurfaceConfig(SurfaceConfig.create(ConfigType.PRIV, ConfigSize.PREVIEW))
                addSurfaceConfig(SurfaceConfig.create(ConfigType.YUV, ConfigSize.S1440P_4_3))
            }
            .also { combinationList.add(it) }
        // (YUV, PREVIEW) + (YUV, s1440)
        SurfaceCombination()
            .apply {
                addSurfaceConfig(SurfaceConfig.create(ConfigType.YUV, ConfigSize.PREVIEW))
                addSurfaceConfig(SurfaceConfig.create(ConfigType.YUV, ConfigSize.S1440P_4_3))
            }
            .also { combinationList.add(it) }
        return combinationList
    }

    /** Returns the supported stream combinations for high-speed sessions. */
    @JvmStatic
    public fun generateHighSpeedSupportedCombinationList(
        maxSupportedSize: Size,
        surfaceSizeDefinition: SurfaceSizeDefinition,
    ): List<SurfaceCombination> {
        val surfaceCombinations = mutableListOf<SurfaceCombination>()

        // Find the closest SurfaceConfig that can contain the max supported size. Ultimately,
        // the target resolution still needs to be verified by the StreamConfigurationMap API for
        // high-speed.
        val surfaceConfig =
            SurfaceConfig.transformSurfaceConfig(
                ImageFormatConstants.INTERNAL_DEFINED_IMAGE_FORMAT_PRIVATE,
                maxSupportedSize,
                surfaceSizeDefinition,
            )

        // Create high-speed supported combinations based on the constraints:
        // - Only support preview and/or video surface.
        // - Maximum 2 surfaces.
        // - All surfaces must have the same size.

        // PRIV
        SurfaceCombination()
            .apply { addSurfaceConfig(surfaceConfig) }
            .also { surfaceCombinations.add(it) }

        // PRIV + PRIV
        SurfaceCombination()
            .apply {
                addSurfaceConfig(surfaceConfig)
                addSurfaceConfig(surfaceConfig)
            }
            .also { surfaceCombinations.add(it) }

        return surfaceCombinations
    }

    /**
     * Generates queryable FCQ combinations based on the documentation of
     * [CameraCharacteristics.INFO_SESSION_CONFIGURATION_QUERY_VERSION].
     *
     * @see QUERYABLE_VIC_FCQ_COMBINATIONS
     */
    private fun generateVicQueryableFcqCombinations(): List<SurfaceCombination> {
        val combinations = mutableListOf<SurfaceCombination>()

        // (PRIV, S1080P)
        combinations.add(
            SurfaceCombination().apply {
                addSurfaceConfig(SurfaceConfig.create(PRIV, ConfigSize.S1080P_16_9))
            }
        )

        // (PRIV, S720P)
        combinations.add(
            SurfaceCombination().apply {
                addSurfaceConfig(SurfaceConfig.create(PRIV, ConfigSize.S720P_16_9))
            }
        )

        // (PRIV, S1080P) + (JPEG/JPEG_R, MAX_16_9)
        combinations.addAll(
            createPrivJpegXCombinations(ConfigSize.S1080P_16_9, ConfigSize.MAXIMUM_16_9)
        )

        // (PRIV, S1080P) + (JPEG/JPEG_R, UHD)
        combinations.addAll(createPrivJpegXCombinations(ConfigSize.S1080P_16_9, ConfigSize.UHD))

        // (PRIV, S1080P) + (JPEG/JPEG_R, S1440P)
        combinations.addAll(
            createPrivJpegXCombinations(ConfigSize.S1080P_16_9, ConfigSize.S1440P_16_9)
        )

        // (PRIV, S1080P) + (JPEG/JPEG_R, S1080P)
        combinations.addAll(
            createPrivJpegXCombinations(ConfigSize.S1080P_16_9, ConfigSize.S1080P_16_9)
        )

        // (PRIV, S720P) + (JPEG/JPEG_R, MAX_16_9)
        combinations.addAll(
            createPrivJpegXCombinations(ConfigSize.S720P_16_9, ConfigSize.MAXIMUM_16_9)
        )

        // (PRIV, S720P) + (JPEG/JPEG_R, UHD)
        combinations.addAll(createPrivJpegXCombinations(ConfigSize.S720P_16_9, ConfigSize.UHD))

        // (PRIV, S720P) + (JPEG/JPEG_R, S1080P)
        combinations.addAll(
            createPrivJpegXCombinations(ConfigSize.S720P_16_9, ConfigSize.S1080P_16_9)
        )

        // (PRIV, XVGA) + (JPEG/JPEG_R, MAX_4_3)
        combinations.addAll(createPrivJpegXCombinations(ConfigSize.X_VGA, ConfigSize.MAXIMUM_4_3))

        // (PRIV, S1080P_4_3) + (JPEG/JPEG_R, MAX_4_3)
        combinations.addAll(
            createPrivJpegXCombinations(ConfigSize.S1080P_4_3, ConfigSize.MAXIMUM_4_3)
        )

        return combinations
    }

    /** Returns the minimally guaranteed stream combinations for Android 16 (Baklava). */
    private fun generateBaklavaQueryableFcqCombinations(): List<SurfaceCombination> {
        val combinations = mutableListOf<SurfaceCombination>()

        // (PRIV, S1080P) + (PRIV, S1080P)
        combinations.add(
            SurfaceCombination().apply {
                addSurfaceConfig(SurfaceConfig.create(PRIV, ConfigSize.S1080P_16_9))
                addSurfaceConfig(SurfaceConfig.create(PRIV, ConfigSize.S1080P_16_9))
            }
        )

        // (PRIV, S1080P) + (PRIV, S1440P)
        combinations.add(
            SurfaceCombination().apply {
                addSurfaceConfig(SurfaceConfig.create(PRIV, ConfigSize.S1080P_16_9))
                addSurfaceConfig(SurfaceConfig.create(PRIV, ConfigSize.S1440P_16_9))
            }
        )

        // (PRIV, S1080P) + (PRIV, UHD)
        combinations.add(
            SurfaceCombination().apply {
                addSurfaceConfig(SurfaceConfig.create(PRIV, ConfigSize.S1080P_16_9))
                addSurfaceConfig(SurfaceConfig.create(PRIV, ConfigSize.UHD))
            }
        )

        // (PRIV, S1080P) + (YUV, S1080P) + (PRIV, S1080P)
        combinations.add(
            SurfaceCombination().apply {
                addSurfaceConfig(SurfaceConfig.create(PRIV, ConfigSize.S1080P_16_9))
                addSurfaceConfig(SurfaceConfig.create(ConfigType.YUV, ConfigSize.S1080P_16_9))
                addSurfaceConfig(SurfaceConfig.create(PRIV, ConfigSize.S1080P_16_9))
            }
        )

        return combinations
    }

    /**
     * Creates a list of [SurfaceCombination] based on the input PRIV size and JPEG_X (i.e. JPEG and
     * JPEG_R) size.
     */
    private fun createPrivJpegXCombinations(
        privSize: ConfigSize,
        jpegXSize: ConfigSize,
    ): List<SurfaceCombination> {
        val combinationList = mutableListOf<SurfaceCombination>()

        combinationList.add(
            SurfaceCombination().apply {
                addSurfaceConfig(SurfaceConfig.create(PRIV, privSize))
                addSurfaceConfig(SurfaceConfig.create(JPEG, jpegXSize))
            }
        )
        combinationList.add(
            SurfaceCombination().apply {
                addSurfaceConfig(SurfaceConfig.create(PRIV, privSize))
                addSurfaceConfig(SurfaceConfig.create(JPEG_R, jpegXSize))
            }
        )

        return combinationList
    }

    internal fun getQueryableFcqCombinations(
        cameraMetadata: CameraMetadata,
        videoStabilization: VideoStabilization,
    ): List<SurfaceCombination> {
        val combinations = mutableListOf<SurfaceCombination>()

        // TODO: b/406372518 - Remove the version checks here when supporting FCQ GMS queries
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            val sessionConfigQueryVersion =
                requireNotNull(
                    cameraMetadata[CameraCharacteristics.INFO_SESSION_CONFIGURATION_QUERY_VERSION]
                )

            if (
                sessionConfigQueryVersion >= Build.VERSION_CODES.VANILLA_ICE_CREAM &&
                    videoStabilization != VideoStabilization.ON
            ) {
                combinations.addAll(QUERYABLE_VIC_FCQ_COMBINATIONS)
            }

            if (
                sessionConfigQueryVersion >= Build.VERSION_CODES.BAKLAVA &&
                    videoStabilization != VideoStabilization.PREVIEW
            ) {
                combinations.addAll(QUERYABLE_BAKLAVA_FCQ_COMBINATIONS)
            }
        }

        return combinations
    }
}
