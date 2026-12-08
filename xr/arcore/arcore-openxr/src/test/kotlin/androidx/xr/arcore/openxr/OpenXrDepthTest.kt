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

package androidx.xr.arcore.openxr

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.xr.runtime.DepthEstimationMode
import androidx.xr.runtime.math.IntSize2d
import com.google.common.truth.Truth.assertThat
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements

@RunWith(AndroidJUnit4::class)
@Config(shadows = [OpenXrDepthTest.ShadowOpenXrDepth::class])
class OpenXrDepthTest {

    @Implements(OpenXrDepth::class)
    class ShadowOpenXrDepth {
        companion object {
            internal var mockedResolution: IntSize2d = DEFAULT_RESOLUTION

            @Implementation
            @JvmStatic
            @JvmName("nativeGetDepthImageWidthAndHeight")
            internal fun nativeGetDepthImageWidthAndHeight(): IntSize2d = mockedResolution
        }
    }

    private lateinit var underTest: OpenXrDepth

    @Before
    fun setUp() {
        ShadowOpenXrDepth.mockedResolution = DEFAULT_RESOLUTION
        underTest = OpenXrDepth(viewIndex = 0)
    }

    @Test
    fun update_rawOnly_copiesDirectBuffersWithoutMutatingSourceOrAliases() {
        underTest.depthEstimationMode = DepthEstimationMode.RAW_ONLY
        val leftDepthSource = directFloatBuffer(1.5f, 2.5f)
        val rightDepthSource = directFloatBuffer(3.5f, 4.5f)
        val leftConfidenceSource = directByteBuffer(10, 20)
        val rightConfidenceSource = directByteBuffer(30, 40)

        underTest.update(
            arrayOf(leftDepthSource, rightDepthSource, leftConfidenceSource, rightConfidenceSource)
        )
        zeroOut(leftDepthSource)
        zeroOut(leftConfidenceSource)

        val rawDepthMap = assertNotNull(underTest.rawDepthMap)
        val rawConfidenceMap = assertNotNull(underTest.rawConfidenceMap)
        assertThat(leftDepthSource.position()).isEqualTo(0)
        assertThat(leftConfidenceSource.position()).isEqualTo(0)
        assertThat(rawDepthMap.isDirect).isTrue()
        assertThat(rawDepthMap.isReadOnly).isTrue()
        assertThat(rawDepthMap.get(0)).isEqualTo(1.5f)
        assertThat(rawDepthMap.get(1)).isEqualTo(2.5f)
        assertThat(rawConfidenceMap.isDirect).isTrue()
        assertThat(rawConfidenceMap.isReadOnly).isTrue()
        assertThat(rawConfidenceMap.get(0)).isEqualTo(10.toByte())
        assertThat(rawConfidenceMap.get(1)).isEqualTo(20.toByte())
        assertThat(underTest.smoothDepthMap).isNull()
        assertThat(underTest.smoothConfidenceMap).isNull()
    }

    @Test
    fun update_rawOnly_clearsPreexistingSmoothBuffers() {
        underTest.depthEstimationMode = DepthEstimationMode.SMOOTH_AND_RAW
        underTest.update(smoothAndRawDepthBuffers())
        checkNotNull(underTest.smoothDepthMap)
        checkNotNull(underTest.smoothConfidenceMap)
        underTest.depthEstimationMode = DepthEstimationMode.RAW_ONLY

        underTest.update(singleModeDepthBuffers())

        assertThat(underTest.rawDepthMap).isNotNull()
        assertThat(underTest.rawConfidenceMap).isNotNull()
        assertThat(underTest.smoothDepthMap).isNull()
        assertThat(underTest.smoothConfidenceMap).isNull()
    }

    @Test
    fun update_smoothOnly_rightEye_copiesIndependentSmoothBuffers() {
        val rightEyeUnderTest =
            OpenXrDepth(viewIndex = 1).apply {
                depthEstimationMode = DepthEstimationMode.SMOOTH_ONLY
            }
        val rightDepthSource = directFloatBuffer(7.25f)
        val rightConfidenceSource = directByteBuffer(99)

        rightEyeUnderTest.update(
            arrayOf(
                directFloatBuffer(1.0f),
                rightDepthSource,
                directByteBuffer(1),
                rightConfidenceSource,
            )
        )
        zeroOut(rightDepthSource)
        zeroOut(rightConfidenceSource)

        val smoothDepthMap = assertNotNull(rightEyeUnderTest.smoothDepthMap)
        val smoothConfidenceMap = assertNotNull(rightEyeUnderTest.smoothConfidenceMap)
        assertThat(smoothDepthMap.isDirect).isTrue()
        assertThat(smoothDepthMap.isReadOnly).isTrue()
        assertThat(smoothDepthMap.get(0)).isEqualTo(7.25f)
        assertThat(smoothConfidenceMap.isDirect).isTrue()
        assertThat(smoothConfidenceMap.isReadOnly).isTrue()
        assertThat(smoothConfidenceMap.get(0)).isEqualTo(99.toByte())
        assertThat(rightEyeUnderTest.rawDepthMap).isNull()
        assertThat(rightEyeUnderTest.rawConfidenceMap).isNull()
    }

    @Test
    fun update_smoothOnly_clearsPreexistingRawBuffers() {
        underTest.depthEstimationMode = DepthEstimationMode.SMOOTH_AND_RAW
        underTest.update(smoothAndRawDepthBuffers())
        checkNotNull(underTest.rawDepthMap)
        checkNotNull(underTest.rawConfidenceMap)
        underTest.depthEstimationMode = DepthEstimationMode.SMOOTH_ONLY

        underTest.update(singleModeDepthBuffers())

        assertThat(underTest.smoothDepthMap).isNotNull()
        assertThat(underTest.smoothConfidenceMap).isNotNull()
        assertThat(underTest.rawDepthMap).isNull()
        assertThat(underTest.rawConfidenceMap).isNull()
    }

    @Test
    fun update_smoothAndRaw_preservesEarlierFrameSnapshotsAcrossUpdates() {
        underTest.depthEstimationMode = DepthEstimationMode.SMOOTH_AND_RAW
        val buffers =
            arrayOf(
                directFloatBuffer(1.0f),
                directFloatBuffer(2.0f),
                directByteBuffer(11),
                directByteBuffer(12),
                directFloatBuffer(3.0f),
                directFloatBuffer(4.0f),
                directByteBuffer(13),
                directByteBuffer(14),
            )
        underTest.update(buffers)
        val firstRawDepth = checkNotNull(underTest.rawDepthMap)
        val firstRawConfidence = checkNotNull(underTest.rawConfidenceMap)
        val firstSmoothDepth = checkNotNull(underTest.smoothDepthMap)
        val firstSmoothConfidence = checkNotNull(underTest.smoothConfidenceMap)
        overwriteFloat(buffers[0], 5.0f)
        overwriteByte(buffers[2], 21)
        overwriteFloat(buffers[4], 6.0f)
        overwriteByte(buffers[6], 23)

        underTest.update(buffers)

        val updatedRawDepth = assertNotNull(underTest.rawDepthMap)
        val updatedRawConfidence = assertNotNull(underTest.rawConfidenceMap)
        val updatedSmoothDepth = assertNotNull(underTest.smoothDepthMap)
        val updatedSmoothConfidence = assertNotNull(underTest.smoothConfidenceMap)
        assertThat(firstRawDepth.get(0)).isEqualTo(1.0f)
        assertThat(firstRawConfidence.get(0)).isEqualTo(11.toByte())
        assertThat(firstSmoothDepth.get(0)).isEqualTo(3.0f)
        assertThat(firstSmoothConfidence.get(0)).isEqualTo(13.toByte())
        assertThat(updatedRawDepth.get(0)).isEqualTo(5.0f)
        assertThat(updatedRawConfidence.get(0)).isEqualTo(21.toByte())
        assertThat(updatedSmoothDepth.get(0)).isEqualTo(6.0f)
        assertThat(updatedSmoothConfidence.get(0)).isEqualTo(23.toByte())
        assertThat(updatedRawDepth).isNotSameInstanceAs(firstRawDepth)
    }

    @Test
    fun update_reusesDirectBufferRingAfterRingCapacity() {
        underTest.depthEstimationMode = DepthEstimationMode.RAW_ONLY
        val buffers =
            arrayOf(
                directFloatBuffer(1.0f),
                directFloatBuffer(0.0f),
                directByteBuffer(11),
                directByteBuffer(0),
            )

        underTest.update(buffers)
        val frame1Depth = checkNotNull(underTest.rawDepthMap)
        val frame1Confidence = checkNotNull(underTest.rawConfidenceMap)

        overwriteFloat(buffers[0], 2.0f)
        overwriteByte(buffers[2], 12)
        underTest.update(buffers)
        val frame2Depth = checkNotNull(underTest.rawDepthMap)
        val frame2Confidence = checkNotNull(underTest.rawConfidenceMap)

        overwriteFloat(buffers[0], 3.0f)
        overwriteByte(buffers[2], 13)
        underTest.update(buffers)
        val frame3Depth = checkNotNull(underTest.rawDepthMap)
        val frame3Confidence = checkNotNull(underTest.rawConfidenceMap)

        // All 3 ring slots hold distinct frames before wraparound.
        assertThat(frame1Depth.get(0)).isEqualTo(1.0f)
        assertThat(frame1Confidence.get(0)).isEqualTo(11.toByte())
        assertThat(frame2Depth.get(0)).isEqualTo(2.0f)
        assertThat(frame2Confidence.get(0)).isEqualTo(12.toByte())
        assertThat(frame3Depth.get(0)).isEqualTo(3.0f)
        assertThat(frame3Confidence.get(0)).isEqualTo(13.toByte())

        // The 4th update reuses slot 0 while keeping frames 2 and 3 intact.
        overwriteFloat(buffers[0], 4.0f)
        overwriteByte(buffers[2], 14)
        underTest.update(buffers)
        val frame4Depth = assertNotNull(underTest.rawDepthMap)
        val frame4Confidence = assertNotNull(underTest.rawConfidenceMap)

        assertThat(frame4Depth.get(0)).isEqualTo(4.0f)
        assertThat(frame4Confidence.get(0)).isEqualTo(14.toByte())
        assertThat(frame2Depth.get(0)).isEqualTo(2.0f)
        assertThat(frame2Confidence.get(0)).isEqualTo(12.toByte())
        assertThat(frame3Depth.get(0)).isEqualTo(3.0f)
        assertThat(frame3Confidence.get(0)).isEqualTo(13.toByte())
        assertThat(frame1Depth.get(0)).isEqualTo(4.0f)
        assertThat(frame1Confidence.get(0)).isEqualTo(14.toByte())
    }

    @Test
    fun update_bufferSizeChanged_reallocatesRingSlotWithoutMutatingPriorSnapshot() {
        underTest.depthEstimationMode = DepthEstimationMode.RAW_ONLY
        val smallBuffers =
            arrayOf(
                directFloatBuffer(1.5f),
                directFloatBuffer(0.0f),
                directByteBuffer(10),
                directByteBuffer(0),
            )
        underTest.update(smallBuffers)
        val frame1Depth = checkNotNull(underTest.rawDepthMap)
        val frame1Confidence = checkNotNull(underTest.rawConfidenceMap)
        // Advance through the remaining 2 ring slots so the next update targets slot 0.
        underTest.update(smallBuffers)
        underTest.update(smallBuffers)

        underTest.update(
            arrayOf(
                directFloatBuffer(5.0f, 6.0f),
                directFloatBuffer(0.0f, 0.0f),
                directByteBuffer(50, 60),
                directByteBuffer(0, 0),
            )
        )

        val resizedDepth = assertNotNull(underTest.rawDepthMap)
        val resizedConfidence = assertNotNull(underTest.rawConfidenceMap)
        assertThat(resizedDepth.remaining()).isEqualTo(2)
        assertThat(resizedDepth.get(0)).isEqualTo(5.0f)
        assertThat(resizedDepth.get(1)).isEqualTo(6.0f)
        assertThat(resizedConfidence.remaining()).isEqualTo(2)
        assertThat(resizedConfidence.get(0)).isEqualTo(50.toByte())
        assertThat(resizedConfidence.get(1)).isEqualTo(60.toByte())
        assertThat(frame1Depth.remaining()).isEqualTo(1)
        assertThat(frame1Depth.get(0)).isEqualTo(1.5f)
        assertThat(frame1Confidence.remaining()).isEqualTo(1)
        assertThat(frame1Confidence.get(0)).isEqualTo(10.toByte())
    }

    @Test
    fun update_nonZeroSourcePosition_copiesOnlyRemainingBytes() {
        underTest.depthEstimationMode = DepthEstimationMode.RAW_ONLY
        val depthSource = directFloatBuffer(9.0f, 4.25f)
        depthSource.position(Float.SIZE_BYTES)
        val confidenceSource = directByteBuffer(9, 42)
        confidenceSource.position(1)

        underTest.update(
            arrayOf(
                depthSource,
                directFloatBuffer(0f),
                confidenceSource,
                directByteBuffer(0),
            )
        )

        val rawDepthMap = assertNotNull(underTest.rawDepthMap)
        val rawConfidenceMap = assertNotNull(underTest.rawConfidenceMap)
        assertThat(depthSource.position()).isEqualTo(Float.SIZE_BYTES)
        assertThat(rawDepthMap.remaining()).isEqualTo(1)
        assertThat(rawDepthMap.get(0)).isEqualTo(4.25f)
        assertThat(rawConfidenceMap.remaining()).isEqualTo(1)
        assertThat(rawConfidenceMap.get(0)).isEqualTo(42.toByte())
    }

    @Test
    fun update_disabled_leavesDepthMapsNull() {
        underTest.update(emptyArray())

        assertThat(underTest.rawDepthMap).isNull()
        assertThat(underTest.rawConfidenceMap).isNull()
        assertThat(underTest.smoothDepthMap).isNull()
        assertThat(underTest.smoothConfidenceMap).isNull()
    }

    @Test
    fun update_rawOnly_unexpectedBufferCount_throwsIllegalStateException() {
        underTest.depthEstimationMode = DepthEstimationMode.RAW_ONLY

        val exception = assertFailsWith<IllegalStateException> { underTest.update(emptyArray()) }

        assertThat(exception).hasMessageThat().contains("RAW_ONLY")
    }

    @Test
    fun update_smoothOnly_unexpectedBufferCount_throwsIllegalStateException() {
        underTest.depthEstimationMode = DepthEstimationMode.SMOOTH_ONLY

        val exception = assertFailsWith<IllegalStateException> { underTest.update(emptyArray()) }

        assertThat(exception).hasMessageThat().contains("SMOOTH_ONLY")
    }

    @Test
    fun update_smoothAndRaw_unexpectedBufferCount_throwsIllegalStateException() {
        underTest.depthEstimationMode = DepthEstimationMode.SMOOTH_AND_RAW

        val exception =
            assertFailsWith<IllegalStateException> { underTest.update(singleModeDepthBuffers()) }

        assertThat(exception).hasMessageThat().contains("SMOOTH_AND_RAW")
    }

    @Test
    fun updateDepthEstimationMode_rawToSmooth_clearsRawBuffers() {
        underTest.updateDepthEstimationMode(DepthEstimationMode.RAW_ONLY)
        underTest.update(singleModeDepthBuffers())
        checkNotNull(underTest.rawDepthMap)
        checkNotNull(underTest.rawConfidenceMap)

        underTest.updateDepthEstimationMode(DepthEstimationMode.SMOOTH_ONLY)

        assertThat(underTest.depthEstimationMode).isEqualTo(DepthEstimationMode.SMOOTH_ONLY)
        assertThat(underTest.width).isEqualTo(DEFAULT_RESOLUTION.width)
        assertThat(underTest.height).isEqualTo(DEFAULT_RESOLUTION.height)
        assertThat(underTest.rawDepthMap).isNull()
        assertThat(underTest.rawConfidenceMap).isNull()
    }

    @Test
    fun updateDepthEstimationMode_smoothToRaw_clearsSmoothBuffers() {
        underTest.updateDepthEstimationMode(DepthEstimationMode.SMOOTH_ONLY)
        underTest.update(singleModeDepthBuffers())
        checkNotNull(underTest.smoothDepthMap)
        checkNotNull(underTest.smoothConfidenceMap)

        underTest.updateDepthEstimationMode(DepthEstimationMode.RAW_ONLY)

        assertThat(underTest.depthEstimationMode).isEqualTo(DepthEstimationMode.RAW_ONLY)
        assertThat(underTest.width).isEqualTo(DEFAULT_RESOLUTION.width)
        assertThat(underTest.height).isEqualTo(DEFAULT_RESOLUTION.height)
        assertThat(underTest.smoothDepthMap).isNull()
        assertThat(underTest.smoothConfidenceMap).isNull()
    }

    @Test
    fun updateDepthEstimationMode_smoothAndRawToRawOnly_preservesRawAndClearsSmooth() {
        underTest.updateDepthEstimationMode(DepthEstimationMode.SMOOTH_AND_RAW)
        underTest.update(smoothAndRawDepthBuffers())
        val expectedRawDepth = checkNotNull(underTest.rawDepthMap)
        val expectedRawConfidence = checkNotNull(underTest.rawConfidenceMap)
        checkNotNull(underTest.smoothDepthMap)
        checkNotNull(underTest.smoothConfidenceMap)

        underTest.updateDepthEstimationMode(DepthEstimationMode.RAW_ONLY)

        assertThat(underTest.rawDepthMap).isSameInstanceAs(expectedRawDepth)
        assertThat(underTest.rawConfidenceMap).isSameInstanceAs(expectedRawConfidence)
        assertThat(underTest.smoothDepthMap).isNull()
        assertThat(underTest.smoothConfidenceMap).isNull()
    }

    @Test
    fun updateDepthEstimationMode_smoothAndRawToSmoothOnly_preservesSmoothAndClearsRaw() {
        underTest.updateDepthEstimationMode(DepthEstimationMode.SMOOTH_AND_RAW)
        underTest.update(smoothAndRawDepthBuffers())
        checkNotNull(underTest.rawDepthMap)
        checkNotNull(underTest.rawConfidenceMap)
        val expectedSmoothDepth = checkNotNull(underTest.smoothDepthMap)
        val expectedSmoothConfidence = checkNotNull(underTest.smoothConfidenceMap)

        underTest.updateDepthEstimationMode(DepthEstimationMode.SMOOTH_ONLY)

        assertThat(underTest.rawDepthMap).isNull()
        assertThat(underTest.rawConfidenceMap).isNull()
        assertThat(underTest.smoothDepthMap).isSameInstanceAs(expectedSmoothDepth)
        assertThat(underTest.smoothConfidenceMap).isSameInstanceAs(expectedSmoothConfidence)
    }

    @Test
    fun updateDepthEstimationMode_sameResolutionToSmoothAndRaw_preservesExistingBuffers() {
        underTest.updateDepthEstimationMode(DepthEstimationMode.SMOOTH_AND_RAW)
        underTest.update(smoothAndRawDepthBuffers())
        val expectedRawDepth = checkNotNull(underTest.rawDepthMap)
        val expectedRawConfidence = checkNotNull(underTest.rawConfidenceMap)
        val expectedSmoothDepth = checkNotNull(underTest.smoothDepthMap)
        val expectedSmoothConfidence = checkNotNull(underTest.smoothConfidenceMap)

        underTest.updateDepthEstimationMode(DepthEstimationMode.SMOOTH_AND_RAW)

        assertThat(underTest.width).isEqualTo(DEFAULT_RESOLUTION.width)
        assertThat(underTest.height).isEqualTo(DEFAULT_RESOLUTION.height)
        assertThat(underTest.rawDepthMap).isSameInstanceAs(expectedRawDepth)
        assertThat(underTest.rawConfidenceMap).isSameInstanceAs(expectedRawConfidence)
        assertThat(underTest.smoothDepthMap).isSameInstanceAs(expectedSmoothDepth)
        assertThat(underTest.smoothConfidenceMap).isSameInstanceAs(expectedSmoothConfidence)
    }

    @Test
    fun updateDepthEstimationMode_resolutionChanged_clearsAllBuffersAndUpdatesDimensions() {
        underTest.updateDepthEstimationMode(DepthEstimationMode.SMOOTH_AND_RAW)
        underTest.update(smoothAndRawDepthBuffers())
        checkNotNull(underTest.rawDepthMap)
        checkNotNull(underTest.smoothDepthMap)
        val updatedResolution =
            IntSize2d(DEFAULT_RESOLUTION.width + 2, DEFAULT_RESOLUTION.height + 4)
        ShadowOpenXrDepth.mockedResolution = updatedResolution

        underTest.updateDepthEstimationMode(DepthEstimationMode.SMOOTH_AND_RAW)

        assertThat(underTest.width).isEqualTo(updatedResolution.width)
        assertThat(underTest.height).isEqualTo(updatedResolution.height)
        assertThat(underTest.rawDepthMap).isNull()
        assertThat(underTest.rawConfidenceMap).isNull()
        assertThat(underTest.smoothDepthMap).isNull()
        assertThat(underTest.smoothConfidenceMap).isNull()
    }

    @Test
    fun updateDepthEstimationMode_disabled_clearsAllBuffersAndResetsDimensions() {
        underTest.updateDepthEstimationMode(DepthEstimationMode.SMOOTH_AND_RAW)
        underTest.update(smoothAndRawDepthBuffers())
        val previousRawDepth = checkNotNull(underTest.rawDepthMap)
        val previousSmoothDepth = checkNotNull(underTest.smoothDepthMap)

        underTest.updateDepthEstimationMode(DepthEstimationMode.DISABLED)

        assertThat(underTest.depthEstimationMode).isEqualTo(DepthEstimationMode.DISABLED)
        assertThat(underTest.width).isEqualTo(0)
        assertThat(underTest.height).isEqualTo(0)
        assertThat(underTest.rawDepthMap).isNull()
        assertThat(underTest.rawConfidenceMap).isNull()
        assertThat(underTest.smoothDepthMap).isNull()
        assertThat(underTest.smoothConfidenceMap).isNull()

        // Re-enabling allocates fresh ring slots instead of overwriting pre-disable snapshots.
        underTest.updateDepthEstimationMode(DepthEstimationMode.SMOOTH_AND_RAW)
        underTest.update(
            arrayOf(
                directFloatBuffer(9.0f, 9.0f, 9.0f, 9.0f),
                directFloatBuffer(9.0f, 9.0f, 9.0f, 9.0f),
                directByteBuffer(9, 9, 9, 9),
                directByteBuffer(9, 9, 9, 9),
                directFloatBuffer(10.0f, 10.0f, 10.0f, 10.0f),
                directFloatBuffer(10.0f, 10.0f, 10.0f, 10.0f),
                directByteBuffer(10, 10, 10, 10),
                directByteBuffer(10, 10, 10, 10),
            )
        )
        assertThat(previousRawDepth.get(0)).isEqualTo(1.0f)
        assertThat(previousSmoothDepth.get(0)).isEqualTo(5.0f)
    }

    private fun singleModeDepthBuffers(): Array<ByteBuffer> =
        arrayOf(
            directFloatBuffer(1.0f, 2.0f, 3.0f, 4.0f),
            directFloatBuffer(1.0f, 2.0f, 3.0f, 4.0f),
            directByteBuffer(1, 2, 3, 4),
            directByteBuffer(1, 2, 3, 4),
        )

    private fun smoothAndRawDepthBuffers(): Array<ByteBuffer> =
        arrayOf(
            directFloatBuffer(1.0f, 2.0f, 3.0f, 4.0f),
            directFloatBuffer(1.0f, 2.0f, 3.0f, 4.0f),
            directByteBuffer(1, 2, 3, 4),
            directByteBuffer(1, 2, 3, 4),
            directFloatBuffer(5.0f, 6.0f, 7.0f, 8.0f),
            directFloatBuffer(5.0f, 6.0f, 7.0f, 8.0f),
            directByteBuffer(5, 6, 7, 8),
            directByteBuffer(5, 6, 7, 8),
        )

    private fun directFloatBuffer(vararg values: Float): ByteBuffer =
        ByteBuffer.allocateDirect(values.size * Float.SIZE_BYTES)
            .order(ByteOrder.nativeOrder())
            .apply {
                values.forEach(::putFloat)
                flip()
            }
            .order(ByteOrder.BIG_ENDIAN)

    private fun directByteBuffer(vararg values: Byte): ByteBuffer =
        ByteBuffer.allocateDirect(values.size).apply {
            put(values)
            flip()
        }

    private fun overwriteFloat(buffer: ByteBuffer, value: Float) {
        buffer.clear()
        buffer.order(ByteOrder.nativeOrder()).putFloat(value)
        buffer.flip()
    }

    private fun overwriteByte(buffer: ByteBuffer, value: Byte) {
        buffer.clear()
        buffer.put(value)
        buffer.flip()
    }

    private fun zeroOut(buffer: ByteBuffer) {
        val copy = buffer.duplicate()
        copy.clear()
        while (copy.hasRemaining()) {
            copy.put(0)
        }
    }

    private companion object {
        val DEFAULT_RESOLUTION = IntSize2d(2, 2)
    }
}
