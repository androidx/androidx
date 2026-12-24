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

import android.hardware.camera2.CameraDevice
import android.util.Range
import androidx.annotation.RestrictTo
import androidx.camera.core.impl.SessionConfig
import androidx.camera.core.impl.StreamSpec.FRAME_RATE_RANGE_UNSPECIFIED
import androidx.camera.core.impl.UseCaseConfig
import androidx.camera.core.impl.UseCaseConfigFactory.CaptureType
import androidx.camera.core.streamsharing.StreamSharingConfig
import kotlin.math.abs

/**
 * The AE target frame rate range CameraX requests for video recording when the app hasn't set a
 * target frame rate.
 *
 * Without an explicit range the HAL uses its template default, which may differ from the frame rate
 * `VideoCapture` configures the video encoder for (e.g. `[60, 60]` on some devices). Requesting
 * this default keeps the camera and the encoder in agreement.
 *
 * With [CameraDevice.TEMPLATE_RECORD] the default is a fixed range, [PREFERRED] or the supported
 * range closest to it. With [CameraDevice.TEMPLATE_PREVIEW] (e.g. chosen to work around
 * under-exposure) the default keeps the same upper bound but takes the lowest supported lower
 * bound, so the camera can still lower the frame rate for a longer exposure in low light, as the
 * template's own default range does. Other templates, only set through a session interop config,
 * get no default and keep the HAL's template default.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public object DefaultVideoFrameRateRange {

    /** The frame rate range video recording prefers when the app hasn't set one. */
    @JvmField public val PREFERRED: Range<Int> = Range(30, 30)

    /**
     * Sets the default AE target frame rate ranges of a stream created from [useCaseConfig] on
     * [sessionConfigBuilder], for a [CameraDevice.TEMPLATE_RECORD] session and for a
     * [CameraDevice.TEMPLATE_PREVIEW] session. Nothing is set unless the stream records video, i.e.
     * it is from a `VideoCapture` or a `StreamSharing` with a `VideoCapture` child.
     *
     * Both ranges are set because the template of the combined session is only known once the
     * session configs are combined, e.g. a session interop config can override it.
     *
     * Callers must apply app-requested ranges and `AeFpsRangeQuirk` ranges before this default. The
     * ranges are set as default ranges so that an explicit range of a sibling stream overrides them
     * instead of conflicting with them.
     *
     * @param supportedRanges provides the AE target frame rate ranges the camera supports. It is
     *   only invoked when the stream records video.
     */
    @JvmStatic
    public fun applyTo(
        sessionConfigBuilder: SessionConfig.Builder,
        useCaseConfig: UseCaseConfig<*>,
        supportedRanges: () -> Collection<Range<Int>>,
    ) {
        if (!useCaseConfig.recordsVideo()) {
            return
        }
        val ranges = supportedRanges()
        val recordRange = closestSupported(ranges)
        if (recordRange == FRAME_RATE_RANGE_UNSPECIFIED) {
            return
        }
        sessionConfigBuilder.setDefaultExpectedFrameRateRange(
            recordRange,
            withLowestLowerBound(recordRange, ranges),
        )
    }

    /**
     * Returns the default AE target frame rate range of a stream created from [useCaseConfig] in a
     * session using [templateType], or [FRAME_RATE_RANGE_UNSPECIFIED] if the stream doesn't record
     * video or no default applies to [templateType]. This is the range [applyTo] sets for
     * [templateType].
     *
     * @param supportedRanges provides the AE target frame rate ranges the camera supports. It is
     *   only invoked when the stream records video.
     */
    @JvmStatic
    public fun resolve(
        useCaseConfig: UseCaseConfig<*>,
        templateType: Int,
        supportedRanges: () -> Collection<Range<Int>>,
    ): Range<Int> {
        if (!useCaseConfig.recordsVideo()) {
            return FRAME_RATE_RANGE_UNSPECIFIED
        }
        val isRecord = templateType == CameraDevice.TEMPLATE_RECORD
        if (!isRecord && templateType != CameraDevice.TEMPLATE_PREVIEW) {
            return FRAME_RATE_RANGE_UNSPECIFIED
        }
        val ranges = supportedRanges()
        val recordRange = closestSupported(ranges)
        return if (isRecord || recordRange == FRAME_RATE_RANGE_UNSPECIFIED) {
            recordRange
        } else {
            withLowestLowerBound(recordRange, ranges)
        }
    }

    /**
     * Returns the supported range with the same upper bound as [range] and the lowest lower bound,
     * or [range] if no supported range has a lower lower bound.
     */
    @JvmStatic
    public fun withLowestLowerBound(
        range: Range<Int>,
        supportedRanges: Collection<Range<Int>>,
    ): Range<Int> =
        supportedRanges
            .filter { it.upper == range.upper && it.lower < range.lower }
            .minByOrNull { it.lower } ?: range

    /**
     * Returns [PREFERRED] if supported, otherwise the supported range closest to it, or
     * [FRAME_RATE_RANGE_UNSPECIFIED] if [supportedRanges] is empty.
     *
     * A fixed range (lower bound equal to upper bound) is preferred, since the camera then runs at
     * exactly the frame rate the encoder is configured for. Among fixed ranges, the one whose frame
     * rate is closest to [PREFERRED] wins, and the lower frame rate wins a tie. Camera2 guarantees
     * a fixed range at the maximum frame rate for most devices, so a variable range is only picked
     * when no fixed range is supported. Then the range whose upper bound is closest to [PREFERRED]
     * wins, then the one whose lower bound is closest.
     *
     * For example:
     * - `[15, 30], [30, 30], [60, 60]` -> `[30, 30]`, the preferred range.
     * - `[15, 15], [24, 24], [28, 38], [38, 38]` -> `[24, 24]`, the fixed range closest to 30 (6
     *   away, while `[38, 38]` is 8 away and `[15, 15]` is 15 away).
     * - `[15, 30], [24, 24]` -> `[24, 24]`, a fixed range wins over a variable range.
     * - `[24, 24], [36, 36]` -> `[24, 24]`, both are 6 away, so the lower frame rate wins.
     * - `[7, 30], [24, 30], [30, 60]` -> `[24, 30]`, no fixed range, so the closest upper bound
     *   (30), then the closest lower bound (24).
     */
    @JvmStatic
    public fun closestSupported(supportedRanges: Collection<Range<Int>>): Range<Int> {
        if (PREFERRED in supportedRanges) {
            return PREFERRED
        }
        return supportedRanges.minWithOrNull(
            compareBy<Range<Int>>(
                // Fixed ranges first.
                { it.lower != it.upper },
                { abs(it.upper - PREFERRED.upper) },
                { abs(it.lower - PREFERRED.lower) },
                // Deterministic tie-break, preferring the lower frame rate.
                { it.upper },
                { it.lower },
            )
        ) ?: FRAME_RATE_RANGE_UNSPECIFIED
    }

    private fun UseCaseConfig<*>.recordsVideo(): Boolean =
        captureType == CaptureType.VIDEO_CAPTURE ||
            (this is StreamSharingConfig &&
                childrenConfigs.any { it.captureType == CaptureType.VIDEO_CAPTURE })
}
