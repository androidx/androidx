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

package androidx.xr.arcore.openxr

import androidx.xr.arcore.runtime.Depth
import androidx.xr.runtime.DepthEstimationMode
import androidx.xr.runtime.math.IntSize2d
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/**
 * Wraps a native `XrDepthSwapchainImageANDROID` with the [Depth] interface.
 *
 * @property width the width of the depth maps
 * @property height the height of the depth maps
 * @property rawDepthMap the raw depth map
 * @property rawConfidenceMap the raw confidence map
 * @property smoothDepthMap the smooth depth map
 * @property smoothConfidenceMap the smooth confidence map
 */
internal class OpenXrDepth internal constructor(private val viewIndex: Int) : Depth {

    override val width: Int
        get() = resolution.width

    override val height: Int
        get() = resolution.height

    override var rawDepthMap: FloatBuffer? = null
        private set

    override var rawConfidenceMap: ByteBuffer? = null
        private set

    override var smoothDepthMap: FloatBuffer? = null
        private set

    override var smoothConfidenceMap: ByteBuffer? = null
        private set

    private var resolution: IntSize2d = IntSize2d()

    private val rawDepthRing = DirectByteBufferRing()
    private val rawConfidenceRing = DirectByteBufferRing()
    private val smoothDepthRing = DirectByteBufferRing()
    private val smoothConfidenceRing = DirectByteBufferRing()

    internal var depthEstimationMode: DepthEstimationMode = DepthEstimationMode.DISABLED

    internal fun updateDepthEstimationMode(depthEstimationMode: DepthEstimationMode) {
        if (depthEstimationMode == DepthEstimationMode.DISABLED) {
            resolution = IntSize2d()
            clearRawBuffers()
            clearSmoothBuffers()
            this.depthEstimationMode = depthEstimationMode
            return
        }

        val newResolution = nativeGetDepthImageWidthAndHeight()
        when {
            newResolution != resolution -> {
                clearRawBuffers()
                clearSmoothBuffers()
            }
            depthEstimationMode == DepthEstimationMode.RAW_ONLY -> clearSmoothBuffers()
            depthEstimationMode == DepthEstimationMode.SMOOTH_ONLY -> clearRawBuffers()
            else -> {
                // SMOOTH_AND_RAW retains existing buffers until the next frame update when
                // resolution is unchanged.
            }
        }
        resolution = newResolution
        this.depthEstimationMode = depthEstimationMode
    }

    internal fun update(depthMapBuffers: Array<ByteBuffer>) {
        when (depthEstimationMode) {
            DepthEstimationMode.RAW_ONLY -> {
                check(depthMapBuffers.size == EXPECTED_RAW_BUFFER_COUNT) {
                    "Unexpected number of depth map buffers for ${depthEstimationMode.toString()} config: expected=${EXPECTED_RAW_BUFFER_COUNT}, actual=${depthMapBuffers.size}"
                }
                updateRawBuffers(depthMapBuffers)
                clearSmoothBuffers()
            }
            DepthEstimationMode.SMOOTH_ONLY -> {
                check(depthMapBuffers.size == EXPECTED_SMOOTH_BUFFER_COUNT) {
                    "Unexpected number of depth map buffers for ${depthEstimationMode.toString()} config: expected=${EXPECTED_SMOOTH_BUFFER_COUNT}, actual=${depthMapBuffers.size}"
                }
                updateSmoothBuffers(depthMapBuffers)
                clearRawBuffers()
            }
            DepthEstimationMode.SMOOTH_AND_RAW -> {
                check(
                    depthMapBuffers.size == EXPECTED_RAW_BUFFER_COUNT + EXPECTED_SMOOTH_BUFFER_COUNT
                ) {
                    "Unexpected number of depth map buffers for ${depthEstimationMode.toString()} config: expected=${EXPECTED_RAW_BUFFER_COUNT + EXPECTED_SMOOTH_BUFFER_COUNT}, actual=${depthMapBuffers.size}"
                }
                updateRawBuffers(depthMapBuffers, /* startIndex= */ 0)
                updateSmoothBuffers(depthMapBuffers, /* startIndex= */ EXPECTED_RAW_BUFFER_COUNT)
            }
        }
    }

    private fun updateRawBuffers(depthMapBuffers: Array<ByteBuffer>, startIndex: Int = 0) {
        rawDepthMap =
            rawDepthRing
                .copyFrom(depthMapBuffers[startIndex + DEPTH_INDEX + viewIndex])
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer()
                .asReadOnlyBuffer()
        rawConfidenceMap =
            rawConfidenceRing
                .copyFrom(depthMapBuffers[startIndex + CONFIDENCE_INDEX + viewIndex])
                .asReadOnlyBuffer()
    }

    private fun updateSmoothBuffers(depthMapBuffers: Array<ByteBuffer>, startIndex: Int = 0) {
        smoothDepthMap =
            smoothDepthRing
                .copyFrom(depthMapBuffers[startIndex + DEPTH_INDEX + viewIndex])
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer()
                .asReadOnlyBuffer()
        smoothConfidenceMap =
            smoothConfidenceRing
                .copyFrom(depthMapBuffers[startIndex + CONFIDENCE_INDEX + viewIndex])
                .asReadOnlyBuffer()
    }

    private fun clearRawBuffers() {
        rawDepthMap = null
        rawConfidenceMap = null
        rawDepthRing.clear()
        rawConfidenceRing.clear()
    }

    private fun clearSmoothBuffers() {
        smoothDepthMap = null
        smoothConfidenceMap = null
        smoothDepthRing.clear()
        smoothConfidenceRing.clear()
    }

    private class DirectByteBufferRing(private val slotCount: Int = BUFFER_RING_SIZE) {
        private val slots = arrayOfNulls<ByteBuffer>(slotCount)
        private var nextSlot = 0

        fun copyFrom(source: ByteBuffer): ByteBuffer {
            val snapshot = source.duplicate()
            val byteCount = snapshot.remaining()
            val slot =
                slots[nextSlot]?.takeIf { it.capacity() == byteCount }
                    ?: ByteBuffer.allocateDirect(byteCount).also { slots[nextSlot] = it }
            nextSlot = (nextSlot + 1) % slotCount
            slot.clear()
            slot.put(snapshot)
            slot.flip()
            return slot.duplicate()
        }

        fun clear() {
            slots.fill(null)
            nextSlot = 0
        }
    }

    private companion object {
        const val BUFFER_RING_SIZE = 3
        const val DEPTH_INDEX = 0
        const val CONFIDENCE_INDEX = 2
        const val EXPECTED_RAW_BUFFER_COUNT = 4
        const val EXPECTED_SMOOTH_BUFFER_COUNT = 4
    }

    private external fun nativeGetDepthImageWidthAndHeight(): IntSize2d
}
