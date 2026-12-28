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

package androidx.camera.core.internal

import android.hardware.camera2.CameraDevice.TEMPLATE_MANUAL
import android.hardware.camera2.CameraDevice.TEMPLATE_PREVIEW
import android.hardware.camera2.CameraDevice.TEMPLATE_RECORD
import android.hardware.camera2.CameraDevice.TEMPLATE_STILL_CAPTURE
import android.util.Range
import androidx.camera.core.impl.SessionConfig
import androidx.camera.core.impl.StreamSpec.FRAME_RATE_RANGE_UNSPECIFIED
import androidx.camera.core.impl.UseCaseConfigFactory.CaptureType
import androidx.camera.testing.impl.fakes.FakeUseCaseConfig
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.internal.DoNotInstrument

@RunWith(RobolectricTestRunner::class)
@DoNotInstrument
@Config(sdk = [Config.TARGET_SDK])
class DefaultVideoFrameRateRangeTest {

    private val videoConfig = FakeUseCaseConfig.Builder(CaptureType.VIDEO_CAPTURE).useCaseConfig
    private val previewConfig = FakeUseCaseConfig.Builder(CaptureType.PREVIEW).useCaseConfig

    @Test
    fun resolve_videoWithRecordTemplate_returnsPreferredRange() {
        assertThat(
                DefaultVideoFrameRateRange.resolve(videoConfig, TEMPLATE_RECORD) {
                    setOf(Range(15, 30), Range(30, 30))
                }
            )
            .isEqualTo(Range(30, 30))
    }

    @Test
    fun resolve_videoWithPreviewTemplate_returnsLowestLowerBoundWithSameUpperBound() {
        assertThat(
                DefaultVideoFrameRateRange.resolve(videoConfig, TEMPLATE_PREVIEW) {
                    setOf(Range(15, 30), Range(7, 30), Range(30, 30), Range(5, 60))
                }
            )
            .isEqualTo(Range(7, 30))
    }

    @Test
    fun resolve_videoWithPreviewTemplate_onlyFixedRange_returnsFixedRange() {
        assertThat(
                DefaultVideoFrameRateRange.resolve(videoConfig, TEMPLATE_PREVIEW) {
                    setOf(Range(30, 30))
                }
            )
            .isEqualTo(Range(30, 30))
    }

    @Test
    fun resolve_videoWithNoSupportedRanges_returnsUnspecified() {
        assertThat(DefaultVideoFrameRateRange.resolve(videoConfig, TEMPLATE_PREVIEW) { emptySet() })
            .isEqualTo(FRAME_RATE_RANGE_UNSPECIFIED)
    }

    @Test
    fun applyTo_video_setsRecordAndPreviewDefaults() {
        val supportedRanges = setOf(Range(15, 30), Range(7, 30), Range(30, 30))
        val builder = SessionConfig.Builder()
        DefaultVideoFrameRateRange.applyTo(builder, videoConfig) { supportedRanges }

        assertThat(builder.setTemplateType(TEMPLATE_RECORD).build().expectedFrameRateRange)
            .isEqualTo(Range(30, 30))
        assertThat(builder.setTemplateType(TEMPLATE_PREVIEW).build().expectedFrameRateRange)
            .isEqualTo(Range(7, 30))
        assertThat(builder.setTemplateType(TEMPLATE_STILL_CAPTURE).build().expectedFrameRateRange)
            .isEqualTo(FRAME_RATE_RANGE_UNSPECIFIED)
    }

    @Test
    fun resolve_videoWithOtherTemplate_returnsUnspecified() {
        assertThat(
                DefaultVideoFrameRateRange.resolve(videoConfig, TEMPLATE_MANUAL) {
                    setOf(Range(15, 30), Range(30, 30))
                }
            )
            .isEqualTo(FRAME_RATE_RANGE_UNSPECIFIED)
    }

    @Test
    fun applyTo_nonVideo_setsNoDefault() {
        val builder = SessionConfig.Builder().setTemplateType(TEMPLATE_RECORD)
        DefaultVideoFrameRateRange.applyTo(builder, previewConfig) { setOf(Range(30, 30)) }

        assertThat(builder.build().expectedFrameRateRange).isEqualTo(FRAME_RATE_RANGE_UNSPECIFIED)
    }

    @Test
    fun withLowestLowerBound_keepsUpperBound() {
        assertThat(
                DefaultVideoFrameRateRange.withLowestLowerBound(
                    Range(24, 24),
                    setOf(Range(24, 24), Range(10, 24), Range(5, 30)),
                )
            )
            .isEqualTo(Range(10, 24))
    }

    @Test
    fun resolve_nonVideoWithRecordTemplate_returnsUnspecified() {
        assertThat(
                DefaultVideoFrameRateRange.resolve(previewConfig, TEMPLATE_RECORD) {
                    setOf(Range(30, 30))
                }
            )
            .isEqualTo(FRAME_RATE_RANGE_UNSPECIFIED)
    }

    @Test
    fun closestSupported_preferredRangeUnsupported_returnsClosestFixedRange() {
        assertThat(
                DefaultVideoFrameRateRange.closestSupported(
                    setOf(Range(15, 15), Range(24, 24), Range(28, 38), Range(38, 38))
                )
            )
            .isEqualTo(Range(24, 24))
    }

    @Test
    fun closestSupported_fixedRange_winsOverVariableRangeWithPreferredUpperBound() {
        assertThat(
                DefaultVideoFrameRateRange.closestSupported(
                    setOf(Range(24, 24), Range(15, 30), Range(60, 60))
                )
            )
            .isEqualTo(Range(24, 24))
    }

    @Test
    fun closestSupported_equallyCloseFixedRanges_prefersLowerFrameRate() {
        assertThat(DefaultVideoFrameRateRange.closestSupported(setOf(Range(36, 36), Range(24, 24))))
            .isEqualTo(Range(24, 24))
    }

    @Test
    fun closestSupported_noFixedRange_prefersClosestUpperThenLowerBound() {
        assertThat(
                DefaultVideoFrameRateRange.closestSupported(
                    setOf(Range(7, 30), Range(24, 30), Range(30, 60))
                )
            )
            .isEqualTo(Range(24, 30))
    }

    @Test
    fun closestSupported_noRangeWithPreferredUpperBound_returnsClosestUpperBound() {
        assertThat(DefaultVideoFrameRateRange.closestSupported(setOf(Range(24, 24), Range(60, 60))))
            .isEqualTo(Range(24, 24))
    }

    @Test
    fun closestSupported_noSupportedRanges_returnsUnspecified() {
        assertThat(DefaultVideoFrameRateRange.closestSupported(emptySet()))
            .isEqualTo(FRAME_RATE_RANGE_UNSPECIFIED)
    }
}
