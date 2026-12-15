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

@file:Suppress("DEPRECATION")

package androidx.camera.integration.core.util

import android.graphics.Bitmap
import android.graphics.Color
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraCharacteristics.SENSOR_AVAILABLE_TEST_PATTERN_MODES
import android.hardware.camera2.CameraCharacteristics.TONEMAP_AVAILABLE_TONE_MAP_MODES
import android.hardware.camera2.CameraMetadata.COLOR_CORRECTION_ABERRATION_MODE_OFF
import android.hardware.camera2.CameraMetadata.COLOR_CORRECTION_MODE_TRANSFORM_MATRIX
import android.hardware.camera2.CameraMetadata.CONTROL_MODE_OFF
import android.hardware.camera2.CameraMetadata.DISTORTION_CORRECTION_MODE_OFF
import android.hardware.camera2.CameraMetadata.EDGE_MODE_OFF
import android.hardware.camera2.CameraMetadata.SENSOR_TEST_PATTERN_MODE_SOLID_COLOR
import android.hardware.camera2.CameraMetadata.SHADING_MODE_OFF
import android.hardware.camera2.CameraMetadata.TONEMAP_MODE_CONTRAST_CURVE
import android.hardware.camera2.CaptureFailure
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureRequest.COLOR_CORRECTION_ABERRATION_MODE
import android.hardware.camera2.CaptureRequest.COLOR_CORRECTION_GAINS
import android.hardware.camera2.CaptureRequest.COLOR_CORRECTION_MODE
import android.hardware.camera2.CaptureRequest.COLOR_CORRECTION_TRANSFORM
import android.hardware.camera2.CaptureRequest.CONTROL_CAPTURE_INTENT
import android.hardware.camera2.CaptureRequest.CONTROL_MODE
import android.hardware.camera2.CaptureRequest.DISTORTION_CORRECTION_MODE
import android.hardware.camera2.CaptureRequest.EDGE_MODE
import android.hardware.camera2.CaptureRequest.SENSOR_TEST_PATTERN_DATA
import android.hardware.camera2.CaptureRequest.SENSOR_TEST_PATTERN_MODE
import android.hardware.camera2.CaptureRequest.SHADING_MODE
import android.hardware.camera2.CaptureRequest.TONEMAP_CURVE
import android.hardware.camera2.CaptureRequest.TONEMAP_MODE
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.hardware.camera2.params.ColorSpaceTransform
import android.hardware.camera2.params.RggbChannelVector
import android.hardware.camera2.params.TonemapCurve
import android.os.Build
import android.util.Log
import androidx.camera.core.Camera
import androidx.camera.core.CameraInfo
import androidx.camera.core.CameraSelector
import androidx.camera.testing.impl.AndroidUtil
import androidx.camera.testing.impl.util.Camera2InteropUtil
import androidx.camera.testing.impl.util.Camera2InteropUtil.builder
import androidx.camera.testing.impl.util.Camera2InteropUtil.from
import androidx.palette.graphics.Palette
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.time.Duration
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assume.assumeFalse
import org.junit.AssumptionViolatedException

/** Utility functions for testing with the camera sensor's test pattern. */
object SensorPatternUtil {

    private const val TAG = "SensorPatternUtil"

    private val LIMITED = setOf(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED)
    private val FULL = setOf(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL)
    private val LEVEL_3 = setOf(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_3)
    private val IDENTITY_COLOR_SPACE_TRANSFORM =
        ColorSpaceTransform(intArrayOf(1, 1, 0, 1, 0, 1, 0, 1, 1, 1, 0, 1, 0, 1, 0, 1, 1, 1))

    // Buffer 5 consecutive SOLID_COLOR results so non-PER_FRAME_CONTROL HAL pipelines settle.
    private const val MIN_SOLID_COLOR_SETTLE_RESULTS = 5

    /**
     * A repeating-request capture callback that waits until [MIN_SOLID_COLOR_SETTLE_RESULTS]
     * consecutive capture results have reported `SENSOR_TEST_PATTERN_MODE_SOLID_COLOR` for requests
     * carrying the expected pattern options.
     *
     * A `SOLID_COLOR` request whose `SENSOR_TEST_PATTERN_DATA` does not match
     * [expectedColorChannel] is recorded in [requestMismatch] and, before settling, fails
     * [awaitSettled]. Once a request has carried the expected pattern options, any later request
     * that drops them is recorded in [requestMismatch], so callers can fail instead of treating a
     * CameraX regression as a HAL limitation.
     */
    class SolidColorPatternTracker(private val expectedColorChannel: ColorChannel) :
        CameraCaptureSession.CaptureCallback() {
        private val expectedSensorData = sensorDataFor(expectedColorChannel)
        private val solidColorResultCount = AtomicInteger(0)
        private val settled = CompletableDeferred<Unit>()
        private val firstRequestMismatch = AtomicReference<String?>(null)
        private val expectedRequestSeen = AtomicBoolean(false)
        private val lastResultMode = AtomicReference<Int?>(null)
        private val completedCount = AtomicInteger(0)
        private val failedCount = AtomicInteger(0)

        /** The first repeating request that dropped the expected pattern options, if any. */
        val requestMismatch: String?
            get() = firstRequestMismatch.get()

        override fun onCaptureCompleted(
            session: CameraCaptureSession,
            request: CaptureRequest,
            result: TotalCaptureResult,
        ) {
            completedCount.incrementAndGet()
            val requestMode = request.get(SENSOR_TEST_PATTERN_MODE)
            if (requestMode != SENSOR_TEST_PATTERN_MODE_SOLID_COLOR) {
                if (expectedRequestSeen.get()) {
                    recordMismatch(
                        "CaptureRequest dropped SOLID_COLOR after it was applied (frame " +
                            "${result.frameNumber}, intent ${request.get(CONTROL_CAPTURE_INTENT)})"
                    )
                } else {
                    // CaptureRequestOptions have not taken effect on the repeating request yet.
                    solidColorResultCount.set(0)
                }
                return
            }
            if (!request.hasSolidColorPatternData(expectedSensorData)) {
                val message =
                    "CaptureRequest with SOLID_COLOR lacks expected SENSOR_TEST_PATTERN_DATA " +
                        "for $expectedColorChannel"
                recordMismatch(message)
                settled.completeExceptionally(AssertionError(message))
                return
            }
            expectedRequestSeen.set(true)
            val resultMode = result.get(CaptureResult.SENSOR_TEST_PATTERN_MODE)
            lastResultMode.set(resultMode)
            if (resultMode == SENSOR_TEST_PATTERN_MODE_SOLID_COLOR) {
                if (solidColorResultCount.incrementAndGet() >= MIN_SOLID_COLOR_SETTLE_RESULTS) {
                    settled.complete(Unit)
                }
            } else {
                solidColorResultCount.set(0)
            }
        }

        override fun onCaptureFailed(
            session: CameraCaptureSession,
            request: CaptureRequest,
            failure: CaptureFailure,
        ) {
            failedCount.incrementAndGet()
        }

        /**
         * Waits up to [timeout] for the pattern to settle.
         *
         * Some HALs output the pattern without reporting `SOLID_COLOR` in capture results. If the
         * repeating requests carried the expected pattern options but the pattern did not settle,
         * this returns after [timeout] so callers rely on the output color and raw control checks.
         *
         * @throws AssertionError if no repeating request carried the expected pattern options, or a
         *   `SOLID_COLOR` request lacked the expected test pattern data.
         */
        suspend fun awaitSettled(timeout: Duration) {
            if (withTimeoutOrNull(timeout) { settled.await() } != null) {
                return
            }
            if (!expectedRequestSeen.get()) {
                throw AssertionError(
                    "No repeating CaptureRequest carried SOLID_COLOR pattern options for " +
                        "$expectedColorChannel within $timeout (completed captures: " +
                        "${completedCount.get()}, failed captures: ${failedCount.get()})"
                )
            }
            Log.w(
                TAG,
                "SOLID_COLOR not confirmed by capture results within $timeout (last result " +
                    "mode: ${lastResultMode.get()}); relying on output color checks",
            )
        }

        private fun recordMismatch(message: String) {
            firstRequestMismatch.compareAndSet(null, message)
        }
    }

    /**
     * A still-capture callback that records whether the submitted still [CaptureRequest] carried
     * `SENSOR_TEST_PATTERN_MODE_SOLID_COLOR` and the `SENSOR_TEST_PATTERN_DATA` of
     * [expectedColorChannel].
     *
     * Register it as the `ImageCapture` Camera2 interop `stillCaptureCallback` so a CameraX
     * regression that drops interop options on still captures is not mistaken for a HAL that
     * ignores `SENSOR_TEST_PATTERN_DATA`.
     */
    class StillCapturePatternTracker(expectedColorChannel: ColorChannel) :
        CameraCaptureSession.CaptureCallback() {
        private val expectedSensorData = sensorDataFor(expectedColorChannel)
        private val stillRequestMatched = CompletableDeferred<Boolean>()

        override fun onCaptureCompleted(
            session: CameraCaptureSession,
            request: CaptureRequest,
            result: TotalCaptureResult,
        ) {
            stillRequestMatched.complete(request.hasSolidColorPatternData(expectedSensorData))
        }

        /**
         * Returns whether the first still request carried the expected pattern options, or `null`
         * if no still capture result arrives within [timeout].
         */
        suspend fun awaitStillRequestMatched(timeout: Duration): Boolean? =
            withTimeoutOrNull(timeout) { stillRequestMatched.await() }
    }

    /** Formats an ARGB [color] integer as `#AARRGGBB` (or `"null"`) for failure diagnostics. */
    fun formatColor(color: Int?): String =
        color?.let { String.format(Locale.US, "#%08X", it) } ?: "null"

    /** The color channel to be used for the solid color test pattern. */
    enum class ColorChannel {
        RED,
        GREEN,
        BLUE;

        /**
         * Converts the [ColorChannel] enum to an [android.graphics.Color] int value.
         *
         * @return The [android.graphics.Color] int value corresponding to the color channel.
         */
        fun toColor(): Int {
            return when (this) {
                RED -> Color.RED
                GREEN -> Color.GREEN
                BLUE -> Color.BLUE
            }
        }
    }

    /**
     * Assumes that the camera supports the solid color test pattern mode.
     *
     * This function checks if the camera specified by [cameraInfo] and [implName] supports the
     * `SENSOR_TEST_PATTERN_MODE_SOLID_COLOR` test pattern. If the camera does not support this test
     * pattern, an [AssumptionViolatedException] is thrown, causing the test to be skipped.
     *
     * @param cameraInfo The [CameraInfo] of the camera to check.
     * @param implName The implementation name of the camera.
     * @throws AssumptionViolatedException if the camera does not support the solid color test
     *   pattern mode.
     */
    fun assumeSolidColorPatternSupported(cameraInfo: CameraInfo, implName: String) {
        // Skip for b/342016557
        assumeFalse(
            "Emulator API 30 reports incorrect supported available test pattern modes",
            Build.VERSION.SDK_INT == 30 && AndroidUtil.isEmulator(),
        )
        // Skip for b/412262667
        assumeFalse(
            "Emulator API 33-37 can not correctly apply solid color pattern",
            (Build.VERSION.SDK_INT in 33..37) && AndroidUtil.isEmulator(),
        )
        // Skip for b/558616203: Redmi 8 / 8A front camera does not output test patterns correctly.
        assumeFalse(
            "Redmi 8 front camera does not support reliable solid color test patterns",
            isRedmi8FrontCamera(cameraInfo),
        )
        // Skip for b/596144374: Samsung Galaxy A01 front camera hits an mm-camera SOF freeze and
        // camera daemon crash on RED/BLUE solid color test patterns.
        assumeFalse(
            "Samsung Galaxy A01 front camera does not support reliable solid color test patterns",
            isSamsungGalaxyA01FrontCamera(cameraInfo),
        )

        with(Camera2InteropUtil.Camera2CameraInfoWrapper.from(implName, cameraInfo)) {
            val availableTestPatterns = getCameraCharacteristic(SENSOR_AVAILABLE_TEST_PATTERN_MODES)
            if (availableTestPatterns?.contains(SENSOR_TEST_PATTERN_MODE_SOLID_COLOR) != true) {
                throw AssumptionViolatedException(
                    "Camera does not support solid color test pattern."
                )
            }
            val hardwareLevel =
                getCameraCharacteristic(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL)
            if (hardwareLevel == CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY) {
                throw AssumptionViolatedException(
                    "Legacy camera devices do not support reliable solid color test patterns."
                )
            }
        }
    }

    /**
     * Sets the camera sensor to output a solid color pattern.
     *
     * @param camera The [Camera] instance to apply the solid color pattern to.
     * @param colorChannel The [ColorChannel] representing the desired solid color.
     * @param implName The implementation name of the camera.
     */
    fun setSolidColorPatternToCamera(camera: Camera, colorChannel: ColorChannel, implName: String) {
        Camera2InteropUtil.Camera2CameraControlWrapper.from(implName, camera.cameraControl).apply {
            setCaptureRequestOptions(
                createMinimalProcessedSolidColorCaptureRequestOptions(
                    colorChannel,
                    camera.cameraInfo,
                    implName,
                )
            )
        }
    }

    /**
     * Verifies if the primary color of the bitmap matches the expected color channel.
     *
     * @param bitmap The bitmap to analyze for dominant color.
     * @param colorChannel The expected dominant color channel.
     * @return True if the dominant color of the bitmap matches the expected color channel, false
     *   otherwise.
     */
    fun verifyColor(bitmap: Bitmap, colorChannel: ColorChannel): Boolean {
        return verifyColor(bitmap.getPrimaryColor(), colorChannel)
    }

    /**
     * Verifies if the color to be verified matches the expected color channel.
     *
     * @param colorToBeVerified The color to be verified.
     * @param expectedColorChannel The expected dominant color channel.
     * @return True if the normalized value of the expected color channel is greater than or equal
     *   to certain threshold, false otherwise.
     */
    fun verifyColor(colorToBeVerified: Int?, expectedColorChannel: ColorChannel): Boolean {
        if (colorToBeVerified == null) {
            return false
        }

        val redValue = Color.red(colorToBeVerified).toFloat()
        val greenValue = Color.green(colorToBeVerified).toFloat()
        val blueValue = Color.blue(colorToBeVerified).toFloat()
        val normalizedDenominator = redValue + greenValue + blueValue

        // Check denominator is not zero
        if (normalizedDenominator == 0f) {
            return false
        }
        val expectedDominantColor =
            when (expectedColorChannel) {
                ColorChannel.RED -> redValue / normalizedDenominator
                ColorChannel.GREEN -> greenValue / normalizedDenominator
                ColorChannel.BLUE -> blueValue / normalizedDenominator
            }

        return expectedDominantColor >= 2f / 3
    }

    /**
     * Retrieves the primary color from a bitmap.
     *
     * @return The primary color as an ARGB integer. Returns 0x00000000 (transparent black) if no
     *   color is found.
     */
    fun Bitmap.getPrimaryColor(): Int {
        val colorPalette = Palette.Builder(this).generate()
        return colorPalette.getDominantColor(0x00000000)
    }

    private fun CaptureRequest.hasSolidColorPatternData(expectedSensorData: IntArray): Boolean =
        get(SENSOR_TEST_PATTERN_MODE) == SENSOR_TEST_PATTERN_MODE_SOLID_COLOR &&
            get(SENSOR_TEST_PATTERN_DATA)?.contentEquals(expectedSensorData) == true

    private fun sensorDataFor(colorChannel: ColorChannel): IntArray =
        when (colorChannel) {
            // R: 100%, G: 0%, B: 0%
            ColorChannel.RED ->
                intArrayOf(/* r= */ 0xFFFFFFFF.toInt(), /* g_even= */ 0, /* g_odd= */ 0, /* b= */ 0)
            // R: 0%, G: 100%, B: 0%
            ColorChannel.GREEN ->
                intArrayOf(
                    /* r= */ 0,
                    /* g_even= */ 0xFFFFFFFF.toInt(),
                    /* g_odd= */ 0xFFFFFFFF.toInt(),
                    /* b= */ 0,
                )
            // R: 0%, G: 0%, B: 100%
            ColorChannel.BLUE ->
                intArrayOf(/* r= */ 0, /* g_even= */ 0, /* g_odd= */ 0, /* b= */ 0xFFFFFFFF.toInt())
        }

    @JvmStatic
    private fun createMinimalProcessedSolidColorCaptureRequestOptions(
        colorChannel: ColorChannel,
        cameraInfo: CameraInfo,
        implName: String,
    ): Camera2InteropUtil.CaptureRequestOptionsWrapper {
        val sensorData = sensorDataFor(colorChannel)

        return Camera2InteropUtil.CaptureRequestOptionsWrapper.builder(implName)
            .apply {
                setCaptureRequestOption(SENSOR_TEST_PATTERN_DATA, sensorData)

                setCaptureRequestOption(
                    SENSOR_TEST_PATTERN_MODE,
                    SENSOR_TEST_PATTERN_MODE_SOLID_COLOR,
                )

                with(Camera2InteropUtil.Camera2CameraInfoWrapper.from(implName, cameraInfo)) {
                    val availableAberrationModes =
                        getCameraCharacteristic(
                            CameraCharacteristics.COLOR_CORRECTION_AVAILABLE_ABERRATION_MODES
                        )
                    if (COLOR_CORRECTION_ABERRATION_MODE_OFF isOneOf availableAberrationModes) {
                        setCaptureRequestOption(
                            COLOR_CORRECTION_ABERRATION_MODE,
                            COLOR_CORRECTION_ABERRATION_MODE_OFF,
                        )
                    }

                    val availableEdgeModes =
                        getCameraCharacteristic(CameraCharacteristics.EDGE_AVAILABLE_EDGE_MODES)
                    if (EDGE_MODE_OFF isOneOf availableEdgeModes) {
                        setCaptureRequestOption(EDGE_MODE, EDGE_MODE_OFF)
                    }

                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        val availableDistortionCorrectionModes =
                            getCameraCharacteristic(
                                CameraCharacteristics.DISTORTION_CORRECTION_AVAILABLE_MODES
                            )
                        if (
                            DISTORTION_CORRECTION_MODE_OFF isOneOf
                                availableDistortionCorrectionModes
                        ) {
                            setCaptureRequestOption(
                                DISTORTION_CORRECTION_MODE,
                                DISTORTION_CORRECTION_MODE_OFF,
                            )
                        }
                    }

                    val hardwareLevel =
                        getCameraCharacteristic(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL)
                    if (
                        hardwareLevel isOneOf (LIMITED + FULL + LEVEL_3) ||
                            Build.VERSION.SDK_INT >= Build.VERSION_CODES.M &&
                                CONTROL_MODE_OFF isOneOf
                                    getCameraCharacteristic(
                                        CameraCharacteristics.CONTROL_AVAILABLE_MODES
                                    )
                    ) {
                        setCaptureRequestOption(CONTROL_MODE, CONTROL_MODE_OFF)
                    }

                    if (
                        hardwareLevel isOneOf (FULL + LEVEL_3) ||
                            Build.VERSION.SDK_INT >= Build.VERSION_CODES.M &&
                                SHADING_MODE_OFF isOneOf
                                    getCameraCharacteristic(
                                        CameraCharacteristics.SHADING_AVAILABLE_MODES
                                    )
                    ) {
                        setCaptureRequestOption(SHADING_MODE, SHADING_MODE_OFF)
                    }

                    if (hardwareLevel isOneOf (FULL + LEVEL_3)) {
                        setCaptureRequestOption(
                            COLOR_CORRECTION_MODE,
                            COLOR_CORRECTION_MODE_TRANSFORM_MATRIX,
                        )

                        setCaptureRequestOption(
                            COLOR_CORRECTION_GAINS,
                            RggbChannelVector(1f, 1f, 1f, 1f),
                        )

                        setCaptureRequestOption(
                            COLOR_CORRECTION_TRANSFORM,
                            IDENTITY_COLOR_SPACE_TRANSFORM,
                        )
                    }

                    val availableTonemapModes =
                        getCameraCharacteristic(TONEMAP_AVAILABLE_TONE_MAP_MODES)
                    if (TONEMAP_MODE_CONTRAST_CURVE isOneOf availableTonemapModes) {
                        setCaptureRequestOption(TONEMAP_MODE, TONEMAP_MODE_CONTRAST_CURVE)

                        setCaptureRequestOption(
                            TONEMAP_CURVE,
                            TonemapCurve(
                                floatArrayOf(0f, 0f, 1f, 1f),
                                floatArrayOf(0f, 0f, 1f, 1f),
                                floatArrayOf(0f, 0f, 1f, 1f),
                            ),
                        )
                    }
                }
            }
            .build()
    }

    private fun isRedmi8FrontCamera(cameraInfo: CameraInfo): Boolean {
        val isRedmi8 =
            Build.DEVICE.equals("olive", ignoreCase = true) ||
                Build.DEVICE.equals("olivelite", ignoreCase = true) ||
                Build.MODEL.equals("Redmi 8", ignoreCase = true) ||
                Build.MODEL.equals("Redmi 8A", ignoreCase = true)
        return isRedmi8 && cameraInfo.lensFacing == CameraSelector.LENS_FACING_FRONT
    }

    private fun isSamsungGalaxyA01FrontCamera(cameraInfo: CameraInfo): Boolean {
        val isSamsung =
            Build.BRAND.equals("samsung", ignoreCase = true) ||
                Build.MANUFACTURER.equals("samsung", ignoreCase = true)
        val isGalaxyA01 =
            Build.DEVICE.equals("a01q", ignoreCase = true) ||
                Build.MODEL.equals("SM-A015M", ignoreCase = true)
        return isSamsung && isGalaxyA01 && cameraInfo.lensFacing == CameraSelector.LENS_FACING_FRONT
    }
}

private infix fun <T> T.isOneOf(set: Set<T>?) = set?.contains(this) ?: false

private infix fun Int.isOneOf(array: IntArray?) = array?.contains(this) ?: false
