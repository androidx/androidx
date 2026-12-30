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

package androidx.camera.camera2.pipe.internal

import android.content.Context
import android.util.Size
import androidx.camera.camera2.pipe.CameraGraph
import androidx.camera.camera2.pipe.CameraStream
import androidx.camera.camera2.pipe.FrameGraph
import androidx.camera.camera2.pipe.ImageSourceConfig
import androidx.camera.camera2.pipe.MemoryEstimator
import androidx.camera.camera2.pipe.OutputStream
import androidx.camera.camera2.pipe.StreamFormat
import androidx.camera.camera2.pipe.testing.CameraPipeSimulator
import androidx.camera.camera2.pipe.testing.FakeCameraMetadata
import androidx.camera.camera2.pipe.testing.FrameGraphSimulator
import androidx.camera.camera2.pipe.testing.RobolectricCameraPipeTestRunner
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricCameraPipeTestRunner::class)
@Config(sdk = [Config.NEWEST_SDK])
class StreamGraphCapacityEstimationTest {
    private val testScope = TestScope()
    private val context = ApplicationProvider.getApplicationContext() as Context
    private val metadata = FakeCameraMetadata()

    // 1280x720 YUV_420_888 = 1,382,400 bytes per image
    private val streamConfigLarge =
        CameraStream.Config.create(
            Size(1280, 720),
            StreamFormat.YUV_420_888,
            imageSourceConfig = ImageSourceConfig(capacity = 5),
        )
    val streamConfigSmall =
        CameraStream.Config.create(
            Size(640, 480),
            StreamFormat.YUV_420_888,
            imageSourceConfig = ImageSourceConfig(capacity = 5),
        )

    private val graphConfig =
        CameraGraph.Config(
            camera = metadata.camera,
            streams = listOf(streamConfigLarge, streamConfigSmall),
        )

    private val largeImageSize = StreamFormat.bytesPerImage(StreamFormat.YUV_420_888, 1280, 720)
    private val initialCapacity = largeImageSize * 10

    private lateinit var estimator: MemoryEstimator
    private lateinit var simulator: CameraPipeSimulator
    private lateinit var frameGraph: FrameGraphSimulator

    @Before
    fun setup() {
        estimator = MemoryEstimator.create(initialCapacity)
        simulator = createSimulator(estimator)
        frameGraph = createAndStartFrameGraph(simulator)
    }

    @After
    fun teardown() {
        frameGraph.close()
        simulator.checkImagesClosed()
        simulator.close()
    }

    @Test
    fun streamGraphCapacityDecreasesWhenFramesAcquiredExternally() = testScope.runTest {
        val streamId = frameGraph.streams[streamConfigLarge]!!.id
        val frameBuffer = frameGraph.captureWith(setOf(streamId), capacity = 5)

        // Initial availability should be 5, limited by ImageSourceConfig(capacity = 5)
        assertThat(frameGraph.streams.estimateAvailableFrames(setOf(streamId))).isEqualTo(5)

        val frame = frameGraph.simulateNextFrame()
        frame.simulateImage(streamId)
        advanceUntilIdle()

        // Frame is buffered internally, which means it is evictable.
        // Because it can be safely evicted if needed, availability remains 5.
        assertThat(frameGraph.streams.estimateAvailableFrames(setOf(streamId))).isEqualTo(5)

        // App acquires the frame (external usage)
        val acquiredFrame = frameBuffer.peekFirstReference()?.tryAcquire()
        advanceUntilIdle()

        // The frame is now held externally and is no longer evictable.
        // The availability must drop to 4.
        assertThat(frameGraph.streams.estimateAvailableFrames(setOf(streamId))).isEqualTo(4)

        acquiredFrame?.close()
        advanceUntilIdle()

        // Frame closed -> slot and memory restored -> availability 5
        assertThat(frameGraph.streams.estimateAvailableFrames(setOf(streamId))).isEqualTo(5)

        frameBuffer.close()
    }

    @Test
    fun streamGraphCapacityReflectsMemoryConstraints() = testScope.runTest {
        // The trimmer requires a baseline margin of 5 frames (3 for repeating margin, 2 for
        // pipeline depth).
        // To ensure the memory estimator is the constraint, we set the ImageSource capacity to 10
        // and the MemoryEstimator capacity to exactly 5 frames.
        val streamConfigTight =
            CameraStream.Config.create(
                Size(1280, 720),
                StreamFormat.YUV_420_888,
                imageSourceConfig = ImageSourceConfig(capacity = 10),
            )
        val customGraphConfig =
            CameraGraph.Config(
                camera = metadata.camera,
                streams = listOf(streamConfigTight),
            )

        val tightEstimator = MemoryEstimator.create(largeImageSize * 5)
        val tightSimulator = createSimulator(tightEstimator)
        val tightGraph = tightSimulator.createFrameGraph(FrameGraph.Config(customGraphConfig))
        tightGraph.start()
        tightGraph.initializeSurfaces()
        tightGraph.simulateCameraStarted()
        advanceUntilIdle()

        val streamId = tightGraph.streams[streamConfigTight]!!.id

        // Even though the ImageSource config requests a capacity of 10, the memory limits it to 5
        assertThat(tightGraph.streams.estimateAvailableFrames(setOf(streamId))).isEqualTo(5)

        val frameBuffer = tightGraph.captureWith(setOf(streamId), capacity = 10)

        val frame = tightGraph.simulateNextFrame()
        advanceUntilIdle()
        frame.simulateImage(streamId)
        advanceUntilIdle()

        // The frame is held internally in the buffer, meaning it is still evictable.
        // Availability remains 5.
        assertThat(tightGraph.streams.estimateAvailableFrames(setOf(streamId))).isEqualTo(5)

        // Acquire externally
        val acquiredFrame = frameBuffer.peekFirstReference()?.tryAcquire()
        advanceUntilIdle()
        assertThat(acquiredFrame).isNotNull() // Sanity check

        // Memory is no longer evictable, availability drops to 4
        assertThat(tightGraph.streams.estimateAvailableFrames(setOf(streamId))).isEqualTo(4)

        acquiredFrame?.close()
        frameBuffer.close()
        tightGraph.close()
        tightSimulator.close()
    }

    @Test
    fun streamGraphCapacityWithMultipleStreamsReturnsMinimum() = testScope.runTest {
        val streamLarge = frameGraph.streams[streamConfigLarge]!!.id
        val streamSmall = frameGraph.streams[streamConfigSmall]!!.id

        // Initial availability is 5 for both individually
        assertThat(frameGraph.streams.estimateAvailableFrames(setOf(streamLarge))).isEqualTo(5)
        assertThat(frameGraph.streams.estimateAvailableFrames(setOf(streamSmall))).isEqualTo(5)

        // When queried together, the capacity should reflect the constraining factor
        assertThat(frameGraph.streams.estimateAvailableFrames(setOf(streamLarge, streamSmall)))
            .isEqualTo(5)

        val bufferLarge = frameGraph.captureWith(setOf(streamLarge), capacity = 5)

        val frame = frameGraph.simulateNextFrame()
        frame.simulateImage(streamLarge)
        advanceUntilIdle()

        // Hide 1 large frame externally
        val acquired = bufferLarge.peekFirstReference()?.tryAcquire()
        advanceUntilIdle()

        // Large stream's isolated capacity is now 4, Small stream is 5.
        assertThat(frameGraph.streams.estimateAvailableFrames(setOf(streamLarge))).isEqualTo(4)
        assertThat(frameGraph.streams.estimateAvailableFrames(setOf(streamSmall))).isEqualTo(5)

        // The combined estimated availability must be bound by the most restricted stream (4)
        assertThat(frameGraph.streams.estimateAvailableFrames(setOf(streamLarge, streamSmall)))
            .isEqualTo(4)

        acquired?.close()
        bufferLarge.close()
    }

    @Test
    fun streamGraphCapacityWithUnboundedMemoryReliesOnImageSourceCapacity() = testScope.runTest {
        // 1. Create an unbounded memory estimator (Long.MAX_VALUE capacity)
        val unboundedEstimator = MemoryEstimator.create()
        val unboundedSimulator = createSimulator(unboundedEstimator)
        val unboundedGraph = createAndStartFrameGraph(unboundedSimulator)
        val streamId = unboundedGraph.streams[streamConfigLarge]!!.id

        // 2. Initial availability should be 5, limited ONLY by ImageSourceConfig(capacity = 5)
        // Even though memory is essentially infinite, the physical slots are capped.
        assertThat(unboundedGraph.streams.estimateAvailableFrames(setOf(streamId))).isEqualTo(5)

        val frameBuffer = unboundedGraph.captureWith(setOf(streamId), capacity = 5)

        val frame = unboundedGraph.simulateNextFrame()
        frame.simulateImage(streamId)
        advanceUntilIdle()

        // Frame is buffered internally (evictable).
        assertThat(unboundedGraph.streams.estimateAvailableFrames(setOf(streamId))).isEqualTo(5)

        // 3. Acquire externally to consume a physical ImageReader/ImageSource slot
        val acquiredFrame = frameBuffer.peekFirstReference()?.tryAcquire()
        advanceUntilIdle()

        // 4. The frame is now held externally, consuming 1 physical slot.
        // Availability must drop to 4, driven entirely by physical slots, not memory.
        assertThat(unboundedGraph.streams.estimateAvailableFrames(setOf(streamId))).isEqualTo(4)

        acquiredFrame?.close()
        frameBuffer.close()
        unboundedGraph.close()
        unboundedSimulator.close()
    }

    @Test
    fun streamGraphCapacityAccountsForExpectedOutputInMultiOutputStream() = testScope.runTest {
        // 1. Setup a multi-output stream config
        val outputLarge = OutputStream.Config.create(Size(1280, 720), StreamFormat.YUV_420_888)
        val outputSmall = OutputStream.Config.create(Size(640, 480), StreamFormat.YUV_420_888)
        val streamConfigMulti =
            CameraStream.Config.create(
                outputs = listOf(outputLarge, outputSmall),
                imageSourceConfig =
                    ImageSourceConfig(capacity = 5).apply { enableConcurrentOutputs = true },
            )

        val customGraphConfig =
            CameraGraph.Config(camera = metadata.camera, streams = listOf(streamConfigMulti))

        // 2. Set memory budget to exactly 2 large images
        // largeImageSize (1280x720) = 1,382,400 bytes
        // smallImageSize (640x480) = 460,800 bytes
        val tightEstimator = MemoryEstimator.create(largeImageSize * 2)
        val tightSimulator =
            CameraPipeSimulator.create(
                testScope = testScope,
                testContext = context,
                fakeCameras = listOf(metadata),
                memoryEstimator = tightEstimator,
            )
        val tightGraph = tightSimulator.createFrameGraph(FrameGraph.Config(customGraphConfig))
        tightGraph.start()
        tightGraph.initializeSurfaces()
        tightGraph.simulateCameraStarted()
        advanceUntilIdle()

        val streamId = tightGraph.streams[streamConfigMulti]!!.id
        val outputIdSmall = tightGraph.streams[streamConfigMulti]!!.outputs[1].id

        // 3. Initial availability should fall back to the first output (outputLarge)
        // Since the budget is exactly 2 large images, availability should be 2.
        assertThat(tightGraph.streams.estimateAvailableFrames(setOf(streamId))).isEqualTo(2)

        // 4. Simulate an expected output event targeting the small output
        // Use the simulator API to properly trigger the internal ImageReaderImageSource
        // listener
        tightGraph.simulateExpectedOutputs(
            streamId,
            123456789L, // simulated timestamp
            setOf(outputIdSmall),
        )
        advanceUntilIdle()

        // 5. Availability should now be based on outputSmall's memory footprint
        // Budget allows: (1382400 * 2) / 460800 = 6 small images
        // However, ImageSourceConfig capacity is strictly capped at 5.
        assertThat(tightGraph.streams.estimateAvailableFrames(setOf(streamId))).isEqualTo(5)

        tightGraph.close()
        tightSimulator.close()
    }

    @Test
    fun streamGraphCapacityAvoidsIntegerOverflowWithHugeMemory() = testScope.runTest {
        // Calculate a memory size that intentionally causes a 32-bit integer overflow
        // when available slots are computed.
        // Int.MAX_VALUE + 100 = 2147483747L
        // Multiplied by the image size (1,382,400), this fits safely inside a 64-bit Long
        // (approx. 2.9 quadrillion, well below Long.MAX_VALUE).
        val slotsToForceOverflow = Int.MAX_VALUE.toLong() + 100L
        val overflowMemorySize = slotsToForceOverflow * largeImageSize

        val overflowEstimator = MemoryEstimator.create(overflowMemorySize)
        val overflowSimulator = createSimulator(overflowEstimator)
        val overflowGraph = createAndStartFrameGraph(overflowSimulator)
        val streamId = overflowGraph.streams[streamConfigLarge]!!.id

        // In case of no overflow the final estimate should be 5 instead of 0.
        assertThat(overflowGraph.streams.estimateAvailableFrames(setOf(streamId))).isEqualTo(5)

        overflowGraph.close()
        overflowSimulator.close()
    }

    @Test
    fun estimateAvailableFramesFlow_doesNotEmitOnEvictableFrameChurn() = testScope.runTest {
        val streamId = frameGraph.streams[streamConfigLarge]!!.id
        val frameBuffer = frameGraph.captureWith(setOf(streamId), capacity = 2)
        val observedCapacities = mutableListOf<Int>()
        val observedAvailableMemory = mutableListOf<Long>()

        val capacityJob =
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                frameGraph.streams.estimateAvailableFramesFlow(setOf(streamId)).collect {
                    observedCapacities.add(it)
                }
            }
        val memoryJob =
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                estimator.availableMemoryFlow.collect { observedAvailableMemory.add(it) }
            }
        advanceUntilIdle()
        assertThat(observedCapacities).containsExactly(5)
        assertThat(observedAvailableMemory).containsExactly(initialCapacity)

        // Fill and churn the ring buffer with evictable frames (causing evictions).
        repeat(4) {
            val frame = frameGraph.simulateNextFrame()
            frame.simulateImage(streamId)
            advanceUntilIdle()
        }
        assertThat(observedCapacities).containsExactly(5)
        assertThat(observedAvailableMemory).containsExactly(initialCapacity)

        // Acquiring externally reduces capacity; closing restores it.
        val acquiredFrame = frameBuffer.peekFirstReference()?.tryAcquire()
        advanceUntilIdle()
        assertThat(acquiredFrame).isNotNull()

        acquiredFrame?.close()
        advanceUntilIdle()

        assertThat(observedCapacities).containsExactly(5, 4, 5).inOrder()
        assertThat(observedAvailableMemory)
            .containsExactly(initialCapacity, initialCapacity - largeImageSize, initialCapacity)
            .inOrder()

        capacityJob.cancel()
        memoryJob.cancel()
        frameBuffer.close()
    }

    @Test
    fun estimateAvailableFramesFlow_boundedMemoryEmitsWhenOtherStreamUsesMemory() =
        testScope.runTest {
            val tightEstimator = MemoryEstimator.create(largeImageSize * 4)
            val tightSimulator = createSimulator(tightEstimator)
            val tightGraph = createAndStartFrameGraph(tightSimulator)
            val streamLarge = tightGraph.streams[streamConfigLarge]!!.id
            val observedCapacities = mutableListOf<Int>()

            val capacityJob =
                backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                    tightGraph.streams.estimateAvailableFramesFlow(setOf(streamLarge)).collect {
                        observedCapacities.add(it)
                    }
                }
            advanceUntilIdle()
            assertThat(observedCapacities).containsExactly(4)

            // Non-evictable memory consumed elsewhere reduces available slots for streamLarge.
            tightEstimator.incrementUsage(largeImageSize)
            advanceUntilIdle()
            assertThat(observedCapacities).containsExactly(4, 3).inOrder()

            // Evictable memory churn does not affect streamLarge.
            tightEstimator.incrementUsage(largeImageSize, evictable = true)
            tightEstimator.decrementUsage(largeImageSize, evictable = true)
            advanceUntilIdle()
            assertThat(observedCapacities).containsExactly(4, 3).inOrder()

            tightEstimator.decrementUsage(largeImageSize)
            advanceUntilIdle()
            assertThat(observedCapacities).containsExactly(4, 3, 4).inOrder()

            capacityJob.cancel()
            tightGraph.close()
            tightSimulator.close()
        }

    @Test
    fun estimateAvailableFramesFlow_unboundedMemoryIgnoresUnrelatedStreamChanges() =
        testScope.runTest {
            val unboundedEstimator = MemoryEstimator.create()
            val unboundedSimulator = createSimulator(unboundedEstimator)
            val unboundedGraph = createAndStartFrameGraph(unboundedSimulator)
            val streamLarge = unboundedGraph.streams[streamConfigLarge]!!.id
            val streamSmall = unboundedGraph.streams[streamConfigSmall]!!.id
            val observedCapacities = mutableListOf<Int>()

            val capacityJob =
                backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                    unboundedGraph.streams.estimateAvailableFramesFlow(setOf(streamLarge)).collect {
                        observedCapacities.add(it)
                    }
                }
            advanceUntilIdle()
            assertThat(observedCapacities).containsExactly(5)

            val smallBuffer = unboundedGraph.captureWith(setOf(streamSmall), capacity = 5)
            val smallFrame = unboundedGraph.simulateNextFrame()
            smallFrame.simulateImage(streamSmall)
            advanceUntilIdle()
            val acquiredSmall = smallBuffer.peekFirstReference()?.tryAcquire()
            advanceUntilIdle()

            // Acquiring on streamSmall must not affect streamLarge when memory is unbounded.
            assertThat(observedCapacities).containsExactly(5)

            val largeBuffer = unboundedGraph.captureWith(setOf(streamLarge), capacity = 5)
            val largeFrame = unboundedGraph.simulateNextFrame()
            largeFrame.simulateImage(streamLarge)
            advanceUntilIdle()
            val acquiredLarge = largeBuffer.peekFirstReference()?.tryAcquire()
            advanceUntilIdle()
            assertThat(observedCapacities).containsExactly(5, 4).inOrder()

            acquiredLarge?.close()
            acquiredSmall?.close()
            advanceUntilIdle()
            assertThat(observedCapacities).containsExactly(5, 4, 5).inOrder()

            capacityJob.cancel()
            largeBuffer.close()
            smallBuffer.close()
            unboundedGraph.close()
            unboundedSimulator.close()
        }

    @Test
    fun estimateAvailableFramesFlow_multiOutputStreamUpdatesOnExpectedOutputChange() =
        testScope.runTest {
            val outputLarge = OutputStream.Config.create(Size(1280, 720), StreamFormat.YUV_420_888)
            val outputSmall = OutputStream.Config.create(Size(640, 480), StreamFormat.YUV_420_888)
            val streamConfigMulti =
                CameraStream.Config.create(
                    outputs = listOf(outputLarge, outputSmall),
                    imageSourceConfig =
                        ImageSourceConfig(capacity = 5).apply { enableConcurrentOutputs = true },
                )
            val customGraphConfig =
                CameraGraph.Config(camera = metadata.camera, streams = listOf(streamConfigMulti))
            val tightEstimator = MemoryEstimator.create(largeImageSize * 2)
            val tightSimulator = createSimulator(tightEstimator)
            val tightGraph = tightSimulator.createFrameGraph(FrameGraph.Config(customGraphConfig))
            tightGraph.start()
            tightGraph.initializeSurfaces()
            tightGraph.simulateCameraStarted()
            advanceUntilIdle()

            val streamId = tightGraph.streams[streamConfigMulti]!!.id
            val outputIdSmall = tightGraph.streams[streamConfigMulti]!!.outputs[1].id
            val observedCapacities = mutableListOf<Int>()

            val capacityJob =
                backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                    tightGraph.streams.estimateAvailableFramesFlow(setOf(streamId)).collect {
                        observedCapacities.add(it)
                    }
                }
            advanceUntilIdle()
            assertThat(observedCapacities).containsExactly(2)

            tightGraph.simulateExpectedOutputs(streamId, 123456789L, setOf(outputIdSmall))
            advanceUntilIdle()
            assertThat(observedCapacities).containsExactly(2, 5).inOrder()

            capacityJob.cancel()
            tightGraph.close()
            tightSimulator.close()
        }

    @Test
    fun streamGraphCapacityIgnoresMemoryLimitsWhenEnforcementDisabled() = testScope.runTest {
        val unlimitedStreamConfig =
            CameraStream.Config.create(
                Size(1280, 720),
                StreamFormat.YUV_420_888,
                imageSourceConfig =
                    ImageSourceConfig(capacity = 5).apply { enforceMemoryLimits = false },
            )
        val customGraphConfig =
            CameraGraph.Config(
                camera = metadata.camera,
                streams = listOf(unlimitedStreamConfig),
            )

        // Memory budget is completely exhausted (0 bytes).
        val exhaustedEstimator = MemoryEstimator.create(0L)
        val customSimulator = createSimulator(exhaustedEstimator)
        val customGraph = customSimulator.createFrameGraph(FrameGraph.Config(customGraphConfig))
        customGraph.start()
        customGraph.initializeSurfaces()
        customGraph.simulateCameraStarted()
        advanceUntilIdle()

        val streamId = customGraph.streams[unlimitedStreamConfig]!!.id

        // Even with 0 available memory, capacity is bounded only by ImageReader maxImages (5).
        assertThat(customGraph.streams.estimateAvailableFrames(setOf(streamId))).isEqualTo(5)
        assertThat(customGraph.streams.estimateAvailableFramesFlow(setOf(streamId)).first())
            .isEqualTo(5)

        val frameBuffer = customGraph.captureWith(setOf(streamId), capacity = 5)
        val frame = customGraph.simulateNextFrame()
        frame.simulateImage(streamId)
        advanceUntilIdle()

        // Internally buffered image is still evictable at the ImageReader slot level.
        assertThat(customGraph.streams.estimateAvailableFrames(setOf(streamId))).isEqualTo(5)
        assertThat(exhaustedEstimator.memoryUsage.value).isEqualTo(largeImageSize)
        assertThat(exhaustedEstimator.evictableMemory.value).isEqualTo(0L)

        // External acquisition consumes 1 physical ImageReader slot.
        val acquiredFrame = frameBuffer.peekFirstReference()?.tryAcquire()
        advanceUntilIdle()
        assertThat(acquiredFrame).isNotNull()
        assertThat(customGraph.streams.estimateAvailableFrames(setOf(streamId))).isEqualTo(4)
        assertThat(customGraph.streams.estimateAvailableFramesFlow(setOf(streamId)).first())
            .isEqualTo(4)

        acquiredFrame!!.close()
        advanceUntilIdle()
        assertThat(customGraph.streams.estimateAvailableFrames(setOf(streamId))).isEqualTo(5)

        frameBuffer.close()
        customGraph.close()
        customSimulator.checkImagesClosed()
        customSimulator.close()
    }

    @Test
    fun streamGraphCapacityMixedMemoryLimitedAndUnlimitedStreams() = testScope.runTest {
        val unlimitedStreamConfig =
            CameraStream.Config.create(
                Size(1280, 720),
                StreamFormat.YUV_420_888,
                imageSourceConfig =
                    ImageSourceConfig(capacity = 5).apply { enforceMemoryLimits = false },
            )
        val customGraphConfig =
            CameraGraph.Config(
                camera = metadata.camera,
                streams = listOf(streamConfigLarge, unlimitedStreamConfig),
            )

        // Memory budget fits exactly 2 large images.
        val tightEstimator = MemoryEstimator.create(largeImageSize * 2)
        val customSimulator = createSimulator(tightEstimator)
        val customGraph = customSimulator.createFrameGraph(FrameGraph.Config(customGraphConfig))
        customGraph.start()
        customGraph.initializeSurfaces()
        customGraph.simulateCameraStarted()
        advanceUntilIdle()

        val normalStreamId = customGraph.streams[streamConfigLarge]!!.id
        val unlimitedStreamId = customGraph.streams[unlimitedStreamConfig]!!.id

        // Stream with enforceMemoryLimits = false is bounded only by ImageReader slots (5);
        // normal stream is bounded by memory (2).
        // Combined query requires only normalStreamId's bytes per frame, so budget still allows 2.
        assertThat(customGraph.streams.estimateAvailableFrames(setOf(unlimitedStreamId)))
            .isEqualTo(5)
        assertThat(customGraph.streams.estimateAvailableFrames(setOf(normalStreamId))).isEqualTo(2)
        assertThat(
                customGraph.streams.estimateAvailableFrames(
                    setOf(normalStreamId, unlimitedStreamId)
                )
            )
            .isEqualTo(2)

        // Holding 1 image on unlimitedStreamId charges memoryUsage without adding evictableMemory,
        // leaving 1 large image of available memory for normalStreamId while unlimitedStreamId
        // stays 5.
        val unlimitedBuffer = customGraph.captureWith(setOf(unlimitedStreamId), capacity = 5)
        val frame = customGraph.simulateNextFrame()
        frame.simulateImage(unlimitedStreamId)
        advanceUntilIdle()

        assertThat(customGraph.streams.estimateAvailableFrames(setOf(unlimitedStreamId)))
            .isEqualTo(5)
        assertThat(customGraph.streams.estimateAvailableFrames(setOf(normalStreamId))).isEqualTo(1)
        assertThat(
                customGraph.streams.estimateAvailableFrames(
                    setOf(normalStreamId, unlimitedStreamId)
                )
            )
            .isEqualTo(1)

        unlimitedBuffer.close()
        customGraph.close()
        customSimulator.checkImagesClosed()
        customSimulator.close()
    }

    private fun createSimulator(memoryEstimator: MemoryEstimator): CameraPipeSimulator {
        return CameraPipeSimulator.create(
            testScope = testScope,
            testContext = context,
            fakeCameras = listOf(metadata),
            memoryEstimator = memoryEstimator,
        )
    }

    private fun createAndStartFrameGraph(simulator: CameraPipeSimulator): FrameGraphSimulator {
        val frameGraph = simulator.createFrameGraph(FrameGraph.Config(graphConfig))
        frameGraph.start()
        frameGraph.initializeSurfaces()
        frameGraph.simulateCameraStarted()
        testScope.advanceUntilIdle()
        return frameGraph
    }
}
