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

package androidx.camera.core.featuregroup.impl

import android.graphics.ImageFormat
import android.os.Build
import android.util.Size
import androidx.camera.core.DynamicRange
import androidx.camera.core.ImageCapture
import androidx.camera.core.featuregroup.impl.FeatureCombinationQuery.Companion.createSessionConfigBuilder
import androidx.camera.core.impl.ImageFormatConstants
import androidx.camera.core.impl.UseCaseConfigFactory.CaptureType
import androidx.camera.testing.impl.fakes.FakeUseCaseConfig
import androidx.camera.testing.impl.fakes.FakeUseCaseConfigFactory
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.internal.DoNotInstrument

@RunWith(RobolectricTestRunner::class)
@DoNotInstrument
@Config(sdk = [Config.ALL_SDKS])
class FeatureCombinationQueryTest {

    @Test
    fun createSessionConfigBuilder_retainsDynamicRangeOnTenBitCompatibleFormatsOnly() {
        val resolution = Size(1920, 1080)
        val fakeFactory = FakeUseCaseConfigFactory()
        val previewConfig =
            FakeUseCaseConfig.Builder(
                    fakeFactory.getConfig(
                        CaptureType.PREVIEW,
                        ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY,
                    ),
                    CaptureType.PREVIEW,
                    ImageFormatConstants.INTERNAL_DEFINED_IMAGE_FORMAT_PRIVATE,
                )
                .useCaseConfig
        val jpegConfig =
            FakeUseCaseConfig.Builder(
                    fakeFactory.getConfig(
                        CaptureType.IMAGE_CAPTURE,
                        ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY,
                    ),
                    CaptureType.IMAGE_CAPTURE,
                    ImageFormat.JPEG,
                )
                .useCaseConfig
        val jpegrConfig =
            FakeUseCaseConfig.Builder(
                    fakeFactory.getConfig(
                        CaptureType.IMAGE_CAPTURE,
                        ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY,
                    ),
                    CaptureType.IMAGE_CAPTURE,
                    ImageFormat.JPEG_R,
                )
                .useCaseConfig
        val yuvConfig =
            FakeUseCaseConfig.Builder(
                    fakeFactory.getConfig(
                        CaptureType.IMAGE_ANALYSIS,
                        ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY,
                    ),
                    CaptureType.IMAGE_ANALYSIS,
                    ImageFormat.YUV_420_888,
                )
                .useCaseConfig
        val p010Config =
            FakeUseCaseConfig.Builder(
                    fakeFactory.getConfig(
                        CaptureType.VIDEO_CAPTURE,
                        ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY,
                    ),
                    CaptureType.VIDEO_CAPTURE,
                    ImageFormat.YCBCR_P010,
                )
                .useCaseConfig

        val previewSession =
            previewConfig.createSessionConfigBuilder(resolution, DynamicRange.HLG_10_BIT).build()
        val jpegSession =
            jpegConfig.createSessionConfigBuilder(resolution, DynamicRange.HLG_10_BIT).build()
        val jpegrSession =
            jpegrConfig.createSessionConfigBuilder(resolution, DynamicRange.HLG_10_BIT).build()
        val yuvSession =
            yuvConfig.createSessionConfigBuilder(resolution, DynamicRange.HLG_10_BIT).build()
        val p010Session =
            p010Config.createSessionConfigBuilder(resolution, DynamicRange.HLG_10_BIT).build()

        try {
            assertThat(previewSession.outputConfigs.single().dynamicRange)
                .isEqualTo(DynamicRange.HLG_10_BIT)
            assertThat(jpegSession.outputConfigs.single().dynamicRange).isEqualTo(DynamicRange.SDR)
            assertThat(jpegrSession.outputConfigs.single().dynamicRange).isEqualTo(DynamicRange.SDR)
            assertThat(yuvSession.outputConfigs.single().dynamicRange).isEqualTo(DynamicRange.SDR)
            assertThat(p010Session.outputConfigs.single().dynamicRange)
                .isEqualTo(
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        DynamicRange.HLG_10_BIT
                    } else {
                        DynamicRange.SDR
                    }
                )
        } finally {
            listOf(previewSession, jpegSession, jpegrSession, yuvSession, p010Session).forEach {
                sessionConfig ->
                sessionConfig.surfaces.forEach { it.close() }
            }
        }
    }
}
