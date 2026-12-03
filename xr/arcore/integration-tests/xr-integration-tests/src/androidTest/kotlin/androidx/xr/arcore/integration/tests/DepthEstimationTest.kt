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

package androidx.xr.arcore.integration.tests

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import androidx.test.rule.GrantPermissionRule
import androidx.xr.arcore.Depth
import androidx.xr.arcore.PerceptionState
import androidx.xr.arcore.perceptionState
import androidx.xr.runtime.Config
import androidx.xr.runtime.CoreState
import androidx.xr.runtime.DepthEstimationMode
import androidx.xr.runtime.RenderingMode
import androidx.xr.runtime.Session
import androidx.xr.runtime.SessionConfigureSuccess
import androidx.xr.runtime.XrDevice
import androidx.xr.testutils.XrDeviceTest
import androidx.xr.testutils.createXrSessionRule
import androidx.xr.testutils.filterSupportedPermissions
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import java.nio.Buffer
import java.nio.ByteBuffer
import java.nio.FloatBuffer
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import org.junit.Assume.assumeFalse
import org.junit.Assume.assumeTrue
import org.junit.AssumptionViolatedException
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Automated integration tests for JXR ARCore [Depth] estimation state, dimensions, and depth buffer
 * invariants across [DepthEstimationMode] configurations.
 */
@RunWith(AndroidJUnit4::class)
@LargeTest
@XrDeviceTest
class DepthEstimationTest {

    @get:Rule(order = 0)
    val permissionRule: GrantPermissionRule =
        GrantPermissionRule.grant(
            *filterSupportedPermissions("android.permission.SCENE_UNDERSTANDING_FINE")
        )

    @get:Rule(order = 1) val sessionRule = createXrSessionRule()

    private data class BufferMetadata(
        val position: Int,
        val capacity: Int,
        val limit: Int,
        val isReadOnly: Boolean,
    )

    private data class DepthMapSample(
        val depthMetadata: BufferMetadata,
        val confidenceMetadata: BufferMetadata,
        val contentFingerprint: Long,
        val confidentPixelCount: Int,
        val nanConfidentPixelCount: Int,
        val negativeConfidentPixelCount: Int,
        val inRangePositiveConfidentPixelCount: Int,
        val minInRangeDepth: Float,
        val maxInRangeDepth: Float,
        val zeroDepthConfidentPixelCount: Int,
        val overMaxRangeConfidentPixelCount: Int,
    )

    private class DepthBucketCounts {
        private var fingerprint: Long = FNV1A_64_OFFSET_BASIS
        private var confident: Int = 0
        private var nan: Int = 0
        private var negative: Int = 0
        private var inRangePositive: Int = 0
        private var minInRange: Float = Float.POSITIVE_INFINITY
        private var maxInRange: Float = Float.NEGATIVE_INFINITY
        private var zeroDepth: Int = 0
        private var overMaxRange: Int = 0

        private fun mixFingerprint(value: Long) {
            fingerprint = (fingerprint xor value) * FNV1A_64_PRIME
        }

        fun add(pixelIndex: Int, depth: Float, confidence: Int) {
            if (confidence == 0) return
            confident++
            mixFingerprint(pixelIndex.toLong())
            mixFingerprint(confidence.toLong())
            mixFingerprint(depth.toRawBits().toLong())
            when {
                depth.isNaN() -> nan++
                depth < 0f -> negative++ // also rejects Float.NEGATIVE_INFINITY
                // OpenXR XR_ANDROID_depth_texture (XrDepthSwapchainImageANDROID) defines 0.0f as
                // invalid/empty depth and +Inf as known infinitely far depth; bound both together
                // with > MAX_PLAUSIBLE_DEPTH_METERS under MAX_OUTLIER_FRACTION.
                depth == 0f -> zeroDepth++
                depth > MAX_PLAUSIBLE_DEPTH_METERS -> overMaxRange++
                else -> {
                    inRangePositive++
                    if (depth < minInRange) minInRange = depth
                    if (depth > maxInRange) maxInRange = depth
                }
            }
        }

        fun toSample(
            depthMetadata: BufferMetadata,
            confidenceMetadata: BufferMetadata,
        ): DepthMapSample =
            DepthMapSample(
                depthMetadata = depthMetadata,
                confidenceMetadata = confidenceMetadata,
                contentFingerprint = fingerprint,
                confidentPixelCount = confident,
                nanConfidentPixelCount = nan,
                negativeConfidentPixelCount = negative,
                inRangePositiveConfidentPixelCount = inRangePositive,
                minInRangeDepth = if (inRangePositive > 0) minInRange else 0f,
                maxInRangeDepth = if (inRangePositive > 0) maxInRange else 0f,
                zeroDepthConfidentPixelCount = zeroDepth,
                overMaxRangeConfidentPixelCount = overMaxRange,
            )
    }

    private sealed interface BufferPairState {
        data object Absent : BufferPairState

        data class Incomplete(val hasDepthBuffer: Boolean, val hasConfidenceBuffer: Boolean) :
            BufferPairState

        data class Complete(val sample: DepthMapSample) : BufferPairState
    }

    private data class ModeBufferPairs(val active: BufferPairState, val inactive: BufferPairState)

    private data class EyeDepthSample(
        val owner: Depth,
        val width: Int,
        val height: Int,
        val rawPair: BufferPairState,
        val smoothPair: BufferPairState,
    )

    private data class StereoDepthSample(
        val configuredMode: DepthEstimationMode,
        val leftDepth: Depth,
        val rightDepth: Depth,
        val leftSample: EyeDepthSample?,
        val rightSample: EyeDepthSample?,
    )

    private data class StereoDepthTrace(
        val frames: List<StereoDepthSample>,
        val directLeftSample: EyeDepthSample,
        val directRightSample: EyeDepthSample,
    )

    private data class DisabledDepthSnapshot(
        val clearedLeftDepthState: Depth.State,
        val clearedRightDepthState: Depth.State,
        val clearedLeftPerceptionState: Depth.State?,
        val clearedRightPerceptionState: Depth.State?,
    )

    private inner class StereoDepthPollState(
        private val session: Session,
        private val mode: DepthEstimationMode,
    ) {
        private val leftDepth = Depth.left(session)
        private val rightDepth = Depth.right(session)
        private val sampledFrames = mutableListOf<StereoDepthSample>()
        private var lastPolledTimeMark = session.state.value.timeMark
        private var perceptionUpdates: Int = 0
        private var duplicateFrames: Int = 0
        private var zeroConfidenceFrames: Int = 0
        private var warmupFrame: StereoDepthSample? = null
        private var lastObservedFrame: StereoDepthSample? = null

        fun pollIfAdvanced(): StereoDepthTrace? {
            val coreState = session.state.value
            if (coreState.timeMark == lastPolledTimeMark) return null
            // Read direct states immediately after session.state.value to minimize tick skew.
            val directLeftState = leftDepth.state.value
            val directRightState = rightDepth.state.value
            lastPolledTimeMark = coreState.timeMark
            return recordFrame(coreState, directLeftState, directRightState)
        }

        fun timeoutMessage(): String =
            "Timed out after $DEPTH_FRAME_TIMEOUT waiting for $TOTAL_SAMPLED_DEPTH_FRAMES " +
                "populated $mode depth frames (warmedUp=${warmupFrame != null}, " +
                "sampled=${sampledFrames.size}, perceptionUpdates=$perceptionUpdates, " +
                "duplicateFrames=$duplicateFrames, zeroConfidenceFrames=$zeroConfidenceFrames, " +
                "lastFrame=$lastObservedFrame)"

        private fun recordFrame(
            coreState: CoreState,
            directLeftState: Depth.State,
            directRightState: Depth.State,
        ): StereoDepthTrace? {
            val perceptionState = coreState.perceptionState
            if (perceptionState != null) {
                perceptionUpdates++
            } else if (warmupFrame == null) {
                return null
            }
            // Sample immediately because OpenXR depth maps alias round-robin swapchain slots.
            val frame = sampleFrame(perceptionState)
            lastObservedFrame = frame
            val readyFrame = warmupFrame
            if (readyFrame == null) {
                // Discard initial warmup frame: cold SMOOTH_ONLY startup can expose partial ramps.
                if (isWarmupComplete(frame, mode)) warmupFrame = frame
                return null
            }
            if (!shouldSamplePostWarmupFrame(frame, readyFrame)) return null
            sampledFrames.add(frame)
            if (sampledFrames.size < TOTAL_SAMPLED_DEPTH_FRAMES) return null
            return buildTrace(directLeftState, directRightState, perceptionState, frame)
        }

        private fun sampleFrame(perceptionState: PerceptionState?): StereoDepthSample =
            StereoDepthSample(
                configuredMode = session.config.depthEstimation,
                leftDepth = leftDepth,
                rightDepth = rightDepth,
                leftSample = perceptionState?.leftDepthState?.let(::sampleEyeDepthState),
                rightSample = perceptionState?.rightDepthState?.let(::sampleEyeDepthState),
            )

        private fun shouldSamplePostWarmupFrame(
            frame: StereoDepthSample,
            readyFrame: StereoDepthSample,
        ): Boolean {
            if (isMalformedPostWarmupFrame(frame, mode)) return true
            val leftActive = frame.leftSample?.activeSampleOrNull(mode) ?: return true
            val rightActive = frame.rightSample?.activeSampleOrNull(mode) ?: return true
            // Unsmoothed RAW_ONLY frames in featureless scenes can briefly have 0 confidence; wait
            // for updated maps while permanent producer stalls still hit DEPTH_FRAME_TIMEOUT.
            if (leftActive.confidentPixelCount == 0 || rightActive.confidentPixelCount == 0) {
                zeroConfidenceFrames++
                return false
            }
            val prior = sampledFrames + readyFrame
            if (!hasDistinctEyeFingerprints(leftActive, rightActive, prior, mode)) {
                duplicateFrames++
                return false
            }
            return true
        }

        private fun buildTrace(
            directLeftState: Depth.State,
            directRightState: Depth.State,
            perceptionState: PerceptionState?,
            finalFrame: StereoDepthSample,
        ): StereoDepthTrace =
            StereoDepthTrace(
                frames = sampledFrames.toList(),
                directLeftSample =
                    resolveDirectSample(
                        directLeftState,
                        perceptionState?.leftDepthState,
                        finalFrame.leftSample,
                    ),
                directRightSample =
                    resolveDirectSample(
                        directRightState,
                        perceptionState?.rightDepthState,
                        finalFrame.rightSample,
                    ),
            )
    }

    private fun Buffer.toMetadata(): BufferMetadata =
        BufferMetadata(
            position = position(),
            capacity = capacity(),
            limit = limit(),
            isReadOnly = isReadOnly,
        )

    private fun assumeStereoDepthSupported(vararg modes: DepthEstimationMode) {
        val xrDevice = XrDevice.getCurrentDevice(sessionRule.session.context)
        for (mode in modes) {
            assumeTrue(
                "Skipping depth test: Device does not support DepthEstimationMode.$mode",
                xrDevice.isDepthEstimationModeSupported(mode),
            )
        }
        assumeTrue(
            "Skipping stereo depth test: Device does not support STEREO rendering",
            xrDevice.isRenderingModeSupported(RenderingMode.STEREO),
        )
    }

    private fun EyeDepthSample.pairsFor(mode: DepthEstimationMode): ModeBufferPairs =
        when (mode) {
            DepthEstimationMode.RAW_ONLY -> ModeBufferPairs(active = rawPair, inactive = smoothPair)
            DepthEstimationMode.SMOOTH_ONLY ->
                ModeBufferPairs(active = smoothPair, inactive = rawPair)
            else -> error("Unsupported stereo depth mode: $mode")
        }

    private fun EyeDepthSample.activeSampleOrNull(mode: DepthEstimationMode): DepthMapSample? =
        (pairsFor(mode).active as? BufferPairState.Complete)?.sample

    private fun isEyeWarmupComplete(sample: EyeDepthSample, mode: DepthEstimationMode): Boolean {
        if (sample.width <= 0 || sample.height <= 0) return false
        val map = sample.activeSampleOrNull(mode) ?: return false
        // Wait for at least one non-zero confident depth pixel; on physical hardware, the first
        // acquired SMOOTH_ONLY buffer can expose non-zero confidence before metric depths arrive.
        return map.confidentPixelCount > map.zeroDepthConfidentPixelCount
    }

    private fun isWarmupComplete(frame: StereoDepthSample, mode: DepthEstimationMode): Boolean {
        val left = frame.leftSample ?: return false
        val right = frame.rightSample ?: return false
        return isEyeWarmupComplete(left, mode) && isEyeWarmupComplete(right, mode)
    }

    private fun isEyeFrameShapeValid(sample: EyeDepthSample?, mode: DepthEstimationMode): Boolean =
        sample != null &&
            sample.width > 0 &&
            sample.height > 0 &&
            sample.pairsFor(mode).inactive == BufferPairState.Absent

    private fun hasDistinctEyeFingerprints(
        leftActive: DepthMapSample,
        rightActive: DepthMapSample,
        priorFrames: List<StereoDepthSample>,
        mode: DepthEstimationMode,
    ): Boolean = priorFrames.none { prev ->
        prev.leftSample?.activeSampleOrNull(mode)?.contentFingerprint ==
            leftActive.contentFingerprint ||
            prev.rightSample?.activeSampleOrNull(mode)?.contentFingerprint ==
                rightActive.contentFingerprint
    }

    // Admit missing, incomplete, or inactive-populated frames rather than polling until timeout.
    private fun isMalformedPostWarmupFrame(
        frame: StereoDepthSample,
        mode: DepthEstimationMode,
    ): Boolean =
        !isEyeFrameShapeValid(frame.leftSample, mode) ||
            !isEyeFrameShapeValid(frame.rightSample, mode)

    private fun resolveDirectSample(
        directState: Depth.State,
        perceptionEyeState: Depth.State?,
        sampledEye: EyeDepthSample?,
    ): EyeDepthSample =
        if (directState === perceptionEyeState && sampledEye != null) {
            sampledEye
        } else {
            sampleEyeDepthState(directState)
        }

    private fun scanDepthMapSample(
        depthBuffer: FloatBuffer,
        confidenceBuffer: ByteBuffer,
    ): DepthMapSample {
        val pixelCount = minOf(depthBuffer.limit(), confidenceBuffer.limit())
        val counts = DepthBucketCounts()
        for (i in 0 until pixelCount) {
            // Depth confidence values are unsigned uint8 (0..255); ByteBuffer.get returns a
            // signed Byte where values >= 128 appear negative without an 0xFF bitmask.
            counts.add(i, depthBuffer.get(i), confidenceBuffer.get(i).toInt() and 0xFF)
        }
        return counts.toSample(
            depthMetadata = depthBuffer.toMetadata(),
            confidenceMetadata = confidenceBuffer.toMetadata(),
        )
    }

    private fun captureBufferPair(
        depthBuffer: FloatBuffer?,
        confidenceBuffer: ByteBuffer?,
    ): BufferPairState =
        when {
            depthBuffer == null && confidenceBuffer == null -> BufferPairState.Absent
            depthBuffer == null || confidenceBuffer == null ->
                BufferPairState.Incomplete(
                    hasDepthBuffer = depthBuffer != null,
                    hasConfidenceBuffer = confidenceBuffer != null,
                )
            else -> BufferPairState.Complete(scanDepthMapSample(depthBuffer, confidenceBuffer))
        }

    private fun sampleEyeDepthState(state: Depth.State): EyeDepthSample =
        EyeDepthSample(
            owner = state.owner,
            width = state.width,
            height = state.height,
            rawPair = captureBufferPair(state.rawDepthMap, state.rawConfidenceMap),
            smoothPair = captureBufferPair(state.smoothDepthMap, state.smoothConfidenceMap),
        )

    private fun awaitStereoDepthTrace(mode: DepthEstimationMode): StereoDepthTrace {
        val pollState = StereoDepthPollState(sessionRule.session, mode)
        val trace =
            waitUntilFoundOrNull(
                timeout = DEPTH_FRAME_TIMEOUT,
                pollInterval = DEPTH_POLL_INTERVAL,
            ) {
                pollState.pollIfAdvanced()
            }
        return checkNotNull(trace) { pollState.timeoutMessage() }
    }

    private fun configureAndSampleStereoDepthTrace(mode: DepthEstimationMode): StereoDepthTrace {
        // TODO: b/581124636 - Keep depth configurations isolated until native AbortConfigureSession
        // rollback regression is resolved.
        val config = Config.Builder().setDepthEstimation(mode).build()
        val configResult = sessionRule.session.configure(config)
        check(configResult is SessionConfigureSuccess) {
            "Failed to configure $mode: $configResult"
        }
        return awaitStereoDepthTrace(mode)
    }

    private fun captureDisabledDepthSnapshot(
        session: Session,
        leftDepth: Depth,
        rightDepth: Depth,
    ): DisabledDepthSnapshot {
        waitForPerceptionStateUpdate(session, "perception state update after disabling depth")
        val perceptionState = session.state.value.perceptionState
        return DisabledDepthSnapshot(
            clearedLeftDepthState = leftDepth.state.value,
            clearedRightDepthState = rightDepth.state.value,
            clearedLeftPerceptionState = perceptionState?.leftDepthState,
            clearedRightPerceptionState = perceptionState?.rightDepthState,
        )
    }

    private fun assertBufferMetadata(
        label: String,
        metadata: BufferMetadata,
        expectedCapacity: Int,
    ) {
        assertWithMessage("Expected $label buffer position to be 0")
            .that(metadata.position)
            .isEqualTo(0)
        assertWithMessage("Expected $label buffer capacity to equal width * height")
            .that(metadata.capacity)
            .isEqualTo(expectedCapacity)
        assertWithMessage("Expected $label buffer limit to equal width * height")
            .that(metadata.limit)
            .isEqualTo(expectedCapacity)
        assertWithMessage("Expected $label buffer to be read-only")
            .that(metadata.isReadOnly)
            .isTrue()
    }

    private fun assertDepthMapSample(
        sample: DepthMapSample,
        expectedCapacity: Int,
        expectedMode: DepthEstimationMode,
    ) {
        assertBufferMetadata("depth", sample.depthMetadata, expectedCapacity)
        assertBufferMetadata("confidence", sample.confidenceMetadata, expectedCapacity)
        assertWithMessage("Expected $expectedMode confident pixel count > 0")
            .that(sample.confidentPixelCount)
            .isGreaterThan(0)
        assertWithMessage("Confident pixels contained NaN depths")
            .that(sample.nanConfidentPixelCount)
            .isEqualTo(0)
        assertWithMessage("Confident pixels contained negative depths")
            .that(sample.negativeConfidentPixelCount)
            .isEqualTo(0)
        val outlierCount =
            sample.zeroDepthConfidentPixelCount + sample.overMaxRangeConfidentPixelCount
        val outlierFraction = outlierCount.toFloat() / sample.confidentPixelCount
        assertWithMessage(
                "Expected outlier fraction <= $MAX_OUTLIER_FRACTION across confident pixels: " +
                    "inRange=${sample.inRangePositiveConfidentPixelCount}, " +
                    "zero=${sample.zeroDepthConfidentPixelCount}, " +
                    "overMax=${sample.overMaxRangeConfidentPixelCount}"
            )
            .that(outlierFraction)
            .isAtMost(MAX_OUTLIER_FRACTION)
    }

    private fun assertStereoCoverageAndSpan(
        leftSample: DepthMapSample,
        rightSample: DepthMapSample,
        totalCapacity: Int,
        expectedMode: DepthEstimationMode,
    ) {
        val totalConfident = leftSample.confidentPixelCount + rightSample.confidentPixelCount
        val stereoConfidentFraction = totalConfident.toFloat() / totalCapacity
        assertWithMessage(
                "Expected $expectedMode stereo confident pixel coverage >= " +
                    "$MIN_STEREO_CONFIDENT_FRACTION ($totalConfident/$totalCapacity)"
            )
            .that(stereoConfidentFraction)
            .isAtLeast(MIN_STEREO_CONFIDENT_FRACTION)
        val minInRange = minOf(leftSample.minInRangeDepth, rightSample.minInRangeDepth)
        val maxInRange = maxOf(leftSample.maxInRangeDepth, rightSample.maxInRangeDepth)
        assertWithMessage(
                "Expected non-zero stereo in-range depth span across " +
                    "(0f, $MAX_PLAUSIBLE_DEPTH_METERS] m: min=$minInRange, max=$maxInRange"
            )
            .that(maxInRange - minInRange)
            .isGreaterThan(0f)
    }

    private fun assertClearedDepthState(state: Depth.State) {
        assertThat(state.width).isEqualTo(0)
        assertThat(state.height).isEqualTo(0)
        assertThat(state.rawDepthMap).isNull()
        assertThat(state.rawConfidenceMap).isNull()
        assertThat(state.smoothDepthMap).isNull()
        assertThat(state.smoothConfidenceMap).isNull()
    }

    private fun assertEyeDepthSample(
        expectedOwner: Depth,
        eyeSample: EyeDepthSample,
        expectedMode: DepthEstimationMode,
    ): DepthMapSample {
        assertThat(eyeSample.owner).isEqualTo(expectedOwner)
        assertThat(eyeSample.width).isGreaterThan(0)
        assertThat(eyeSample.height).isGreaterThan(0)
        val pairs = eyeSample.pairsFor(expectedMode)
        val activePair =
            assertIs<BufferPairState.Complete>(
                pairs.active,
                "Expected $expectedMode active depth and confidence buffers, got ${pairs.active}",
            )
        assertDepthMapSample(
            sample = activePair.sample,
            expectedCapacity = eyeSample.width * eyeSample.height,
            expectedMode = expectedMode,
        )
        assertWithMessage("Expected $expectedMode inactive depth buffers to be absent")
            .that(pairs.inactive)
            .isEqualTo(BufferPairState.Absent)
        return activePair.sample
    }

    private fun assertStereoEyePair(
        leftOwner: Depth,
        rightOwner: Depth,
        leftEye: EyeDepthSample,
        rightEye: EyeDepthSample,
        expectedMode: DepthEstimationMode,
    ) {
        val leftMap = assertEyeDepthSample(leftOwner, leftEye, expectedMode)
        val rightMap = assertEyeDepthSample(rightOwner, rightEye, expectedMode)
        val totalCapacity = leftEye.width * leftEye.height + rightEye.width * rightEye.height
        assertStereoCoverageAndSpan(leftMap, rightMap, totalCapacity, expectedMode)
    }

    private fun assertStereoDepthSample(
        sample: StereoDepthSample,
        expectedMode: DepthEstimationMode,
    ) {
        assertThat(sample.configuredMode).isEqualTo(expectedMode)
        val leftSample =
            assertNotNull(sample.leftSample, "Expected non-null perception left depth state")
        val rightSample =
            assertNotNull(sample.rightSample, "Expected non-null perception right depth state")
        assertStereoEyePair(
            leftOwner = sample.leftDepth,
            rightOwner = sample.rightDepth,
            leftEye = leftSample,
            rightEye = rightSample,
            expectedMode = expectedMode,
        )
    }

    private fun assertDisabledDepthAccessThrows(session: Session) {
        val leftException = assertFailsWith<IllegalStateException> { Depth.left(session) }
        assertThat(leftException).hasMessageThat().contains("DISABLED")
        val rightException = assertFailsWith<IllegalStateException> { Depth.right(session) }
        assertThat(rightException).hasMessageThat().contains("DISABLED")
        val monoException = assertFailsWith<IllegalStateException> { Depth.mono(session) }
        assertThat(monoException).hasMessageThat().contains("DISABLED")
    }

    private fun assertStereoDepthTrace(
        trace: StereoDepthTrace,
        expectedMode: DepthEstimationMode,
    ) {
        for (frame in trace.frames) {
            assertStereoDepthSample(frame, expectedMode)
        }
        val referenceFrame = trace.frames.last()
        assertThat(referenceFrame.leftDepth).isNotSameInstanceAs(referenceFrame.rightDepth)
        assertStereoEyePair(
            leftOwner = referenceFrame.leftDepth,
            rightOwner = referenceFrame.rightDepth,
            leftEye = trace.directLeftSample,
            rightEye = trace.directRightSample,
            expectedMode = expectedMode,
        )
    }

    @Test
    fun rawDepth_whenRawOnlyAndStereoSupported_emitsRawDepthBuffersWithMatchingCapacity() {
        assumeStereoDepthSupported(DepthEstimationMode.RAW_ONLY)

        val trace = configureAndSampleStereoDepthTrace(DepthEstimationMode.RAW_ONLY)

        assertStereoDepthTrace(trace, DepthEstimationMode.RAW_ONLY)
    }

    @Test
    fun smoothDepth_whenSmoothOnlyAndStereoSupported_emitsSmoothDepthBuffersWithMatchingCapacity() {
        assumeStereoDepthSupported(DepthEstimationMode.SMOOTH_ONLY)

        val trace = configureAndSampleStereoDepthTrace(DepthEstimationMode.SMOOTH_ONLY)

        assertStereoDepthTrace(trace, DepthEstimationMode.SMOOTH_ONLY)
    }

    @Test
    fun depthEstimation_whenTogglingModes_updatesBuffersAndThrowsWhenDisabled() {
        val session = sessionRule.session
        assumeStereoDepthSupported(
            DepthEstimationMode.RAW_ONLY,
            DepthEstimationMode.SMOOTH_ONLY,
        )

        val rawInitial = configureAndSampleStereoDepthTrace(DepthEstimationMode.RAW_ONLY)
        val smoothToggled = configureAndSampleStereoDepthTrace(DepthEstimationMode.SMOOTH_ONLY)
        val rawRestored = configureAndSampleStereoDepthTrace(DepthEstimationMode.RAW_ONLY)
        val disableResult =
            session.configure(
                Config.Builder().setDepthEstimation(DepthEstimationMode.DISABLED).build()
            )
        val disabledMode = session.config.depthEstimation
        val disabledSnapshot =
            captureDisabledDepthSnapshot(
                session = session,
                leftDepth = rawRestored.frames.last().leftDepth,
                rightDepth = rawRestored.frames.last().rightDepth,
            )

        assertStereoDepthTrace(rawInitial, DepthEstimationMode.RAW_ONLY)
        assertStereoDepthTrace(smoothToggled, DepthEstimationMode.SMOOTH_ONLY)
        assertStereoDepthTrace(rawRestored, DepthEstimationMode.RAW_ONLY)
        assertWithMessage("Failed to configure DISABLED: $disableResult")
            .that(disableResult)
            .isInstanceOf(SessionConfigureSuccess::class.java)
        assertThat(disabledMode).isEqualTo(DepthEstimationMode.DISABLED)
        assertClearedDepthState(disabledSnapshot.clearedLeftDepthState)
        assertClearedDepthState(disabledSnapshot.clearedRightDepthState)
        assertClearedDepthState(
            assertNotNull(
                disabledSnapshot.clearedLeftPerceptionState,
                "Expected non-null cleared left perception depth state",
            )
        )
        assertClearedDepthState(
            assertNotNull(
                disabledSnapshot.clearedRightPerceptionState,
                "Expected non-null cleared right perception depth state",
            )
        )
        assertDisabledDepthAccessThrows(session)
    }

    @Test
    fun depthEstimation_configureSmoothAndRawWhenUnsupported_throwsUnsupportedOperationException() {
        val session = sessionRule.session
        val xrDevice = XrDevice.getCurrentDevice(session.context)
        assumeFalse(
            "Skipping test: Device supports DepthEstimationMode.SMOOTH_AND_RAW",
            xrDevice.isDepthEstimationModeSupported(DepthEstimationMode.SMOOTH_AND_RAW),
        )
        val config = Config.Builder().setDepthEstimation(DepthEstimationMode.SMOOTH_AND_RAW).build()

        assertFailsWith<UnsupportedOperationException> { session.configure(config) }
        assertThat(session.config.depthEstimation).isEqualTo(DepthEstimationMode.DISABLED)
    }

    @Test
    fun depthEstimation_configureSmoothAndRawWhenRawOnlyActive_keepsRawOnlyConfigAndBuffers() {
        val session = sessionRule.session
        assumeStereoDepthSupported(DepthEstimationMode.RAW_ONLY)
        val xrDevice = XrDevice.getCurrentDevice(session.context)
        assumeFalse(
            "Skipping test: Device supports DepthEstimationMode.SMOOTH_AND_RAW",
            xrDevice.isDepthEstimationModeSupported(DepthEstimationMode.SMOOTH_AND_RAW),
        )
        val rawBefore = configureAndSampleStereoDepthTrace(DepthEstimationMode.RAW_ONLY)
        val rejectedConfig =
            Config.Builder().setDepthEstimation(DepthEstimationMode.SMOOTH_AND_RAW).build()

        val rejectedFailure = runCatching { session.configure(rejectedConfig) }.exceptionOrNull()
        val modeAfterRejection = session.config.depthEstimation
        val rawAfter = awaitStereoDepthTrace(DepthEstimationMode.RAW_ONLY)

        assertThat(rejectedFailure).isInstanceOf(UnsupportedOperationException::class.java)
        assertThat(modeAfterRejection).isEqualTo(DepthEstimationMode.RAW_ONLY)
        assertStereoDepthTrace(rawBefore, DepthEstimationMode.RAW_ONLY)
        assertStereoDepthTrace(rawAfter, DepthEstimationMode.RAW_ONLY)
        assertThat(rawAfter.frames.last().leftDepth)
            .isSameInstanceAs(rawBefore.frames.last().leftDepth)
        assertThat(rawAfter.frames.last().rightDepth)
            .isSameInstanceAs(rawBefore.frames.last().rightDepth)
    }

    @Test
    fun depthMap_whenDepthEstimationDisabled_throwsIllegalStateException() {
        val session = sessionRule.session
        val config = Config.Builder().setDepthEstimation(DepthEstimationMode.DISABLED).build()

        val configResult = session.configure(config)

        assertThat(configResult).isInstanceOf(SessionConfigureSuccess::class.java)
        assertDisabledDepthAccessThrows(session)
    }

    @Test
    fun depthMap_monoWhenMonoRenderingUnsupported_throwsIllegalStateException() {
        val session = sessionRule.session
        val xrDevice = XrDevice.getCurrentDevice(session.context)
        assumeFalse(
            "Skipping test: Device supports MONO rendering",
            xrDevice.isRenderingModeSupported(RenderingMode.MONO),
        )
        val supportedMode =
            listOf(DepthEstimationMode.RAW_ONLY, DepthEstimationMode.SMOOTH_ONLY).firstOrNull {
                xrDevice.isDepthEstimationModeSupported(it)
            }
                ?: throw AssumptionViolatedException(
                    "Skipping test: Device does not support RAW_ONLY or SMOOTH_ONLY depth " +
                        "estimation"
                )
        configureSessionAndWaitForPerception(
            session,
            Config.Builder().setDepthEstimation(supportedMode).build(),
        )

        val exception = assertFailsWith<IllegalStateException> { Depth.mono(session) }

        assertThat(exception).hasMessageThat().contains("Mono depth")
    }

    companion object {
        private val DEPTH_FRAME_TIMEOUT = 15.seconds
        private val DEPTH_POLL_INTERVAL = 20.milliseconds
        private const val MIN_SUBSEQUENT_DEPTH_FRAMES = 2
        private const val TOTAL_SAMPLED_DEPTH_FRAMES = 1 + MIN_SUBSEQUENT_DEPTH_FRAMES

        private const val FNV1A_64_OFFSET_BASIS = -0x340d631b7bdddcdbL
        private const val FNV1A_64_PRIME = 0x100000001b3L

        // Conservative indoor upper bound exceeding observed <5 m dataset and room ranges; sparse
        // outliers beyond this bound remain bounded by MAX_OUTLIER_FRACTION.
        private const val MAX_PLAUSIBLE_DEPTH_METERS = 20f

        // Room-scale playback scenes exceed 95% confident pixels per eye; on live headsets in dark,
        // close-range (~0.06-0.15 m) enclosures, stereo baseline reprojection can disocclude most
        // of the secondary eye while the primary ToF eye stays well-populated (~50% stereo).
        private const val MIN_STEREO_CONFIDENT_FRACTION = 0.05f

        // Post-warmup room and playback frames stay under ~1% confident 0.0f/far outliers; bound
        // outliers at 5% to tolerate sparse invalid/sky pixels while rejecting corrupted buffers.
        private const val MAX_OUTLIER_FRACTION = 0.05f
    }
}
