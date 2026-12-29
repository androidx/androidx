/*
 * Copyright 2025 The Android Open Source Project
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

package androidx.camera.camera2.pipe.testing

import android.hardware.camera2.params.MultiResolutionStreamInfo
import androidx.camera.camera2.pipe.CameraMultiResolutionStreamConfigurationMap
import androidx.camera.camera2.pipe.StreamFormat
import java.lang.Class

public class FakeCameraMultiResolutionStreamConfigurationMap(
    private val outputFormats: List<StreamFormat> = emptyList(),
    private val inputFormats: List<StreamFormat> = emptyList(),
    private val outputMultiResStreamFormatsByFormat:
        Map<StreamFormat, List<MultiResolutionStreamInfo>> =
        emptyMap(),
    private val inputMultiResStreamFormatsByFormat:
        Map<StreamFormat, List<MultiResolutionStreamInfo>> =
        emptyMap(),
    private val mixedRawOutputInfo: List<MultiResolutionStreamInfo> = emptyList(),
    private val mixedRawConcurrencySupported: Boolean = false,
    private val streamInfoFormats: Map<MultiResolutionStreamInfo, StreamFormat> = emptyMap(),
    private val concurrentReaderFormats: Set<StreamFormat> = emptySet(),
) : CameraMultiResolutionStreamConfigurationMap {
    override fun getOutputFormats(): List<StreamFormat> = outputFormats.distinct()

    override fun getInputFormats(): List<StreamFormat> = inputFormats.distinct()

    override fun getOutputInfo(format: StreamFormat): List<MultiResolutionStreamInfo> =
        outputMultiResStreamFormatsByFormat[format] ?: emptyList()

    override fun getInputInfo(format: StreamFormat): List<MultiResolutionStreamInfo> =
        inputMultiResStreamFormatsByFormat[format] ?: emptyList()

    override fun isConcurrentReadersSupported(format: StreamFormat): Boolean =
        format in concurrentReaderFormats

    override fun getMixedRawOutputInfo(): List<MultiResolutionStreamInfo> = mixedRawOutputInfo

    override fun isMixedRawConcurrencySupported(): Boolean = mixedRawConcurrencySupported

    override fun getFormat(streamInfo: MultiResolutionStreamInfo): StreamFormat =
        streamInfoFormats[streamInfo] ?: StreamFormat.UNKNOWN

    @Suppress("UNCHECKED_CAST")
    override fun <T : Any> unwrapAs(type: Class<T>): T? =
        when (type) {
            FakeCameraMultiResolutionStreamConfigurationMap::class.java -> this as T
            else -> null
        }
}
