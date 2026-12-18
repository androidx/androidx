/*
 * Copyright 2024 The Android Open Source Project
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

import android.hardware.camera2.CaptureRequest
import android.util.Size
import androidx.camera.camera2.pipe.CameraGraph
import androidx.camera.camera2.pipe.CameraGraphId
import androidx.camera.camera2.pipe.CameraStream
import androidx.camera.camera2.pipe.CameraTimestamp
import androidx.camera.camera2.pipe.FrameInfo
import androidx.camera.camera2.pipe.ParameterUpdateListener
import androidx.camera.camera2.pipe.Request
import androidx.camera.camera2.pipe.RequestFailure
import androidx.camera.camera2.pipe.RequestMetadata
import androidx.camera.camera2.pipe.StreamFormat
import androidx.camera.camera2.pipe.StreamId
import androidx.camera.camera2.pipe.StrictMode
import androidx.camera.camera2.pipe.compat.Camera2Quirks
import androidx.camera.camera2.pipe.graph.GraphProcessorImpl
import androidx.camera.camera2.pipe.graph.GraphRequestProcessor
import androidx.camera.camera2.pipe.graph.Listener3A
import androidx.camera.camera2.pipe.testing.FakeCamera2MetadataProvider
import androidx.camera.camera2.pipe.testing.FakeCameraMetadata
import androidx.camera.camera2.pipe.testing.FakeCaptureSequenceProcessor
import androidx.camera.camera2.pipe.testing.FakeCaptureSequenceProcessor.Companion.graphParameters
import androidx.camera.camera2.pipe.testing.FakeCaptureSequenceProcessor.Companion.graphPhysicalParameters
import androidx.camera.camera2.pipe.testing.FakeCaptureSequenceProcessor.Companion.isRepeating
import androidx.camera.camera2.pipe.testing.FakeFrameInfo
import androidx.camera.camera2.pipe.testing.FakeGraphConfigs
import androidx.camera.camera2.pipe.testing.FakeGraphProcessor
import androidx.camera.camera2.pipe.testing.FakeMetadata.Companion.TEST_KEY
import androidx.camera.camera2.pipe.testing.FakeRequestFailure
import androidx.camera.camera2.pipe.testing.FakeRequestListener
import androidx.camera.camera2.pipe.testing.FakeRequestMetadata
import androidx.camera.camera2.pipe.testing.FakeSurfaces
import androidx.camera.camera2.pipe.testing.FakeThreads
import androidx.camera.camera2.pipe.testing.HighEndDeviceTemplate
import androidx.camera.camera2.pipe.testing.ImageSimulator
import androidx.camera.camera2.pipe.testing.RobolectricCameraPipeTestRunner
import androidx.camera.common.CameraFrameNumber
import androidx.camera.common.CameraId
import androidx.testutils.assertThrows
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith

/** Tests for [CameraGraphParametersImpl] */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricCameraPipeTestRunner::class)
@org.robolectric.annotation.Config(sdk = [org.robolectric.annotation.Config.TARGET_SDK])
class CameraGraphParametersImplTest {
    private val testScope = TestScope()
    private val logicalCamera = CameraId("0")
    private val physicalCamera5 = CameraId("5")
    private val physicalCamera6 = CameraId("6")
    private val unconfiguredCamera = CameraId("9")
    private val multiCameraGraphConfig =
        CameraGraph.Config(
            camera = logicalCamera,
            streams =
                listOf(
                    CameraStream.Config.create(Size(640, 480), StreamFormat.YUV_420_888),
                    CameraStream.Config.create(
                        Size(640, 480),
                        StreamFormat.RAW_SENSOR,
                        camera = physicalCamera5,
                    ),
                    CameraStream.Config.create(
                        Size(640, 480),
                        StreamFormat.RAW_SENSOR,
                        camera = physicalCamera6,
                    ),
                ),
        )
    private var parameters =
        CameraGraphParametersImpl(
            GraphSessionLock(),
            FakeGraphProcessor(),
            testScope,
            multiCameraGraphConfig,
        )

    private val cameraMetadata =
        FakeCameraMetadata.fromTemplate(template = HighEndDeviceTemplate, cameraId = CameraId("0"))

    private val imageSimulator =
        ImageSimulator(listOf(FakeGraphConfigs.streamConfig1), cameraMetadata)
    private val frameCaptureQueue = FrameCaptureQueue()
    private val frameDistributor =
        FrameDistributor(imageSimulator.streamGraph, frameCaptureQueue, true, 0L, testScope)

    private val graphProcessor =
        GraphProcessorImpl(
            FakeThreads.fromTestScope(testScope),
            CameraGraphId.nextId(),
            FakeGraphConfigs.graphConfig,
            Listener3A(),
            arrayListOf(FakeRequestListener()),
            Camera2Quirks(
                metadataProvider =
                    FakeCamera2MetadataProvider(mapOf(cameraMetadata.camera to cameraMetadata)),
                strictMode = StrictMode(false),
            ),
            frameDistributor,
        )
    private val fakeSurfaces = FakeSurfaces()
    private val surfaceMap = mapOf(StreamId(0) to fakeSurfaces.createFakeSurface())
    private val csp1 = FakeCaptureSequenceProcessor().also { it.surfaceMap = surfaceMap }
    private val grp1 = GraphRequestProcessor.from(csp1)
    private val request1 = Request(listOf(StreamId(0)), listeners = listOf(FakeRequestListener()))
    private val requestMetadata = FakeRequestMetadata()
    private val frameNumber = CameraFrameNumber(1)
    private val timestamp = CameraTimestamp(100)
    private val frameInfo = FakeFrameInfo(requestMetadata = requestMetadata)
    private val failure = FakeRequestFailure(requestMetadata, frameNumber)
    private val listener1 = FakeParameterUpdateListener(CAPTURE_REQUEST_KEY)
    private val listener2 = FakeParameterUpdateListener(CAPTURE_REQUEST_KEY)

    @After
    fun tearDown() {
        frameDistributor.close()
        frameCaptureQueue.close()
        imageSimulator.close()
        fakeSurfaces.close()
    }

    @Test
    fun get_returnLatestValue() {
        parameters[TEST_KEY] = 42
        parameters[CAPTURE_REQUEST_KEY] = 2
        parameters[TEST_NULLABLE_KEY] = null

        assertThat(parameters[TEST_KEY]).isEqualTo(42)
        assertThat(parameters[CAPTURE_REQUEST_KEY]).isEqualTo(2)
        assertThat(parameters[TEST_NULLABLE_KEY]).isNull()
    }

    @Test
    fun setAll_multipleEntriesSet() {
        parameters.setAll(
            mapOf(TEST_KEY to 42, CAPTURE_REQUEST_KEY to 2, TEST_NULLABLE_KEY to null)
        )

        assertThat(parameters[TEST_KEY]).isEqualTo(42)
        assertThat(parameters[CAPTURE_REQUEST_KEY]).isEqualTo(2)
        assertThat(parameters[TEST_NULLABLE_KEY]).isNull()
    }

    @Test
    fun remove_parameterRemoved() {
        parameters[TEST_KEY] = 42

        parameters.remove(TEST_KEY)

        assertThat(parameters[TEST_KEY]).isNull()
    }

    @Test
    fun removeAll_valuesEmpty() {
        parameters[TEST_KEY] = 42
        parameters[CAPTURE_REQUEST_KEY] = 2

        parameters.clear()

        assertThat(parameters[TEST_KEY]).isNull()
        assertThat(parameters[CAPTURE_REQUEST_KEY]).isNull()
    }

    @Test
    fun set_invokesUpdate() = testScope.runTest {
        graphProcessor.onGraphStarted(grp1)
        graphProcessor.repeatingRequest = request1

        val parameters =
            CameraGraphParametersImpl(
                GraphSessionLock(),
                graphProcessor,
                testScope,
                multiCameraGraphConfig,
            )
        parameters[TEST_KEY] = 42
        advanceUntilIdle()

        // Check that the latest request with existing repeatingRequest has graphParameters
        assertThat(csp1.events.size).isEqualTo(2)
        assertThat(csp1.events[1].isRepeating).isTrue()
        assertThat(csp1.events[1].graphParameters).containsExactly(TEST_KEY, 42)
    }

    @Test
    fun setMultipleTimes_invokesUpdate() = testScope.runTest {
        graphProcessor.onGraphStarted(grp1)
        graphProcessor.repeatingRequest = request1

        val parameters =
            CameraGraphParametersImpl(
                GraphSessionLock(),
                graphProcessor,
                testScope,
                multiCameraGraphConfig,
            )

        parameters[TEST_KEY] = 1
        parameters[TEST_KEY] = 2
        parameters[TEST_KEY] = 3

        advanceUntilIdle()

        // Verify that the final applied parameter is 3
        val lastEvent = csp1.events.last()
        assertThat(lastEvent.graphParameters[TEST_KEY]).isEqualTo(3)
    }

    @Test
    fun flush_applyUpdates() = testScope.runTest {
        graphProcessor.onGraphStarted(grp1)
        graphProcessor.repeatingRequest = request1

        val parameters =
            CameraGraphParametersImpl(
                GraphSessionLock(),
                graphProcessor,
                testScope,
                multiCameraGraphConfig,
            )
        parameters[TEST_KEY] = 42

        parameters.flush()

        advanceUntilIdle()

        assertThat(csp1.events.last().graphParameters[TEST_KEY]).isEqualTo(42)
    }

    @Test
    fun flush_updatesWithoutSessionLockToken() = testScope.runTest {
        graphProcessor.onGraphStarted(grp1)
        graphProcessor.repeatingRequest = request1
        advanceUntilIdle()

        val lock = GraphSessionLock()
        val token = lock.tryAcquireToken()!!
        val parameters =
            CameraGraphParametersImpl(lock, graphProcessor, testScope, multiCameraGraphConfig)

        val eventsBeforeFlush = csp1.events.size

        parameters[TEST_KEY] = 42

        parameters.flush()

        advanceUntilIdle()

        assertThat(csp1.events.size).isGreaterThan(eventsBeforeFlush)
        assertThat(csp1.events.last().graphParameters[TEST_KEY]).isEqualTo(42)

        token.release()
    }

    @Test
    fun applyRequestComplete_invokesCallback() = testScope.runTest {
        graphProcessor.onGraphStarted(grp1)
        graphProcessor.repeatingRequest = request1
        advanceUntilIdle()
        val parameters =
            CameraGraphParametersImpl(
                GraphSessionLock(),
                graphProcessor,
                testScope,
                multiCameraGraphConfig,
            )

        parameters.apply(CAPTURE_REQUEST_KEY, 42, listener1)
        advanceUntilIdle()

        val submitEvent = csp1.events.filterIsInstance<FakeCaptureSequenceProcessor.Submit>().last()
        val requestListener =
            submitEvent.captureSequence.listeners
                .filterIsInstance<ParameterUpdateRequestListener>()
                .last()
        requestListener.onStarted(requestMetadata, frameNumber, timestamp)
        assertThat(listener1.updateStarted).isTrue()

        requestListener.onComplete(requestMetadata, frameNumber, frameInfo)
        assertThat(listener1.updateCompleted).isTrue()
    }

    @Test
    fun applyRequestFailedBeforeStarted_invokesSkippedCallback() = testScope.runTest {
        graphProcessor.onGraphStarted(grp1)
        graphProcessor.repeatingRequest = request1
        advanceUntilIdle()
        val parameters =
            CameraGraphParametersImpl(
                GraphSessionLock(),
                graphProcessor,
                testScope,
                multiCameraGraphConfig,
            )

        parameters.apply(CAPTURE_REQUEST_KEY, 42, listener1)
        advanceUntilIdle()

        val submitEvent = csp1.events.filterIsInstance<FakeCaptureSequenceProcessor.Submit>().last()
        val requestListener =
            submitEvent.captureSequence.listeners
                .filterIsInstance<ParameterUpdateRequestListener>()
                .last()

        requestListener.onFailed(requestMetadata, frameNumber, failure)
        assertThat(listener1.updateSkipped).isTrue()
    }

    @Test
    fun applyRequestFailedAfterStarted_doesNotInvokeSkippedCallback() = testScope.runTest {
        graphProcessor.onGraphStarted(grp1)
        graphProcessor.repeatingRequest = request1
        advanceUntilIdle()
        val parameters =
            CameraGraphParametersImpl(
                GraphSessionLock(),
                graphProcessor,
                testScope,
                multiCameraGraphConfig,
            )

        parameters.apply(CAPTURE_REQUEST_KEY, 42, listener1)
        advanceUntilIdle()

        val submitEvent = csp1.events.filterIsInstance<FakeCaptureSequenceProcessor.Submit>().last()
        val requestListener =
            submitEvent.captureSequence.listeners
                .filterIsInstance<ParameterUpdateRequestListener>()
                .last()
        requestListener.onStarted(requestMetadata, frameNumber, timestamp)
        assertThat(listener1.updateStarted).isTrue()

        requestListener.onFailed(requestMetadata, frameNumber, failure)
        assertThat(listener1.updateSkipped).isFalse()
    }

    @Test
    fun apply_multipleListenersOnSameKeyDifferentValue_purgesPriorBeforeLastRequestComplete() =
        testScope.runTest {
            graphProcessor.onGraphStarted(grp1)
            graphProcessor.repeatingRequest = request1
            advanceUntilIdle()
            val parameters =
                CameraGraphParametersImpl(
                    GraphSessionLock(),
                    graphProcessor,
                    testScope,
                    multiCameraGraphConfig,
                )

            parameters.apply(CAPTURE_REQUEST_KEY, 42, listener1)
            parameters.apply(CAPTURE_REQUEST_KEY, 43, listener2)
            advanceUntilIdle()

            val submitEvent =
                csp1.events.filterIsInstance<FakeCaptureSequenceProcessor.Submit>().last()
            val updateListeners =
                submitEvent.captureSequence.listeners.filterIsInstance<
                    ParameterUpdateRequestListener
                >()
            assertThat(updateListeners).hasSize(1)

            val requestListener = updateListeners[0]
            assertThat(requestListener.clientListener).isEqualTo(listener2)

            requestListener.onComplete(requestMetadata, frameNumber, frameInfo)

            assertThat(listener1.updateSkipped).isTrue()
            assertThat(listener2.updateCompleted).isTrue()
        }

    @Test
    fun apply_lateCallback_doesNotPurgeNewerListener() = testScope.runTest {
        graphProcessor.onGraphStarted(grp1)
        graphProcessor.repeatingRequest = request1
        advanceUntilIdle()
        val parameters =
            CameraGraphParametersImpl(
                GraphSessionLock(),
                graphProcessor,
                testScope,
                multiCameraGraphConfig,
            )

        parameters.apply(CAPTURE_REQUEST_KEY, 42, listener1)
        advanceUntilIdle()

        val submitEvent = csp1.events.filterIsInstance<FakeCaptureSequenceProcessor.Submit>().last()
        val requestListener =
            submitEvent.captureSequence.listeners
                .filterIsInstance<ParameterUpdateRequestListener>()
                .last()

        parameters.apply(CAPTURE_REQUEST_KEY, 43, listener2)
        advanceUntilIdle()

        val submitEventsBeforeComplete =
            csp1.events.filterIsInstance<FakeCaptureSequenceProcessor.Submit>().size
        requestListener.onComplete(requestMetadata, frameNumber, frameInfo)
        advanceUntilIdle()
        val submitEventsAfterComplete =
            csp1.events.filterIsInstance<FakeCaptureSequenceProcessor.Submit>().size

        assertThat(listener2.updateSkipped).isFalse()
        assertThat(submitEventsAfterComplete).isEqualTo(submitEventsBeforeComplete)
        assertThat(listener1.updateCompleted).isTrue()
    }

    @Test
    fun apply_lateAbortAfterPurge_doesNotInvokeSkippedCallbackTwice() = testScope.runTest {
        graphProcessor.onGraphStarted(grp1)
        graphProcessor.repeatingRequest = request1
        advanceUntilIdle()
        val parameters =
            CameraGraphParametersImpl(
                GraphSessionLock(),
                graphProcessor,
                testScope,
                multiCameraGraphConfig,
            )

        parameters.apply(CAPTURE_REQUEST_KEY, 42, listener1)
        advanceUntilIdle()

        val firstSubmitEvent =
            csp1.events.filterIsInstance<FakeCaptureSequenceProcessor.Submit>().last()
        val firstRequestListener =
            firstSubmitEvent.captureSequence.listeners
                .filterIsInstance<ParameterUpdateRequestListener>()
                .last()

        // Apply a new value for the same key.
        parameters.apply(CAPTURE_REQUEST_KEY, 43, listener2)
        advanceUntilIdle()

        val secondSubmitEvent =
            csp1.events.filterIsInstance<FakeCaptureSequenceProcessor.Submit>().last()
        val secondRequestListener =
            secondSubmitEvent.captureSequence.listeners
                .filterIsInstance<ParameterUpdateRequestListener>()
                .last()

        // Completing the second request triggers removeAndPurgePriors, which purges the first
        // listener.
        secondRequestListener.onComplete(requestMetadata, frameNumber, frameInfo)

        assertThat(listener1.updateSkipped).isTrue()
        assertThat(listener1.updateSkippedCount).isEqualTo(1)

        // Simulate a late onAborted callback from the framework for the first request.
        firstRequestListener.onAborted(request1)

        // Verify that onUpdateSkipped was NOT called a second time.
        assertThat(listener1.updateSkippedCount).isEqualTo(1)
    }

    @Test
    fun apply_thenSet_doesNotPurgePriorListener() = testScope.runTest {
        val parameters =
            CameraGraphParametersImpl(
                GraphSessionLock(),
                graphProcessor,
                testScope,
                multiCameraGraphConfig,
            )

        parameters.apply(CAPTURE_REQUEST_KEY, 42, listener1)
        advanceUntilIdle()
        parameters.set(CAPTURE_REQUEST_KEY, 43)
        advanceUntilIdle()

        assertThat(listener1.updateSkipped).isFalse()
    }

    @Test
    fun apply_thenRemove_doesNotPurgePriorListener() = testScope.runTest {
        val parameters =
            CameraGraphParametersImpl(
                GraphSessionLock(),
                graphProcessor,
                testScope,
                multiCameraGraphConfig,
            )

        parameters.apply(CAPTURE_REQUEST_KEY, 42, listener1)
        advanceUntilIdle()
        parameters.remove(CAPTURE_REQUEST_KEY)
        advanceUntilIdle()

        assertThat(listener1.updateSkipped).isFalse()
    }

    @Test
    fun apply_thenClear_doesNotPurgePriorListener() = testScope.runTest {
        val parameters =
            CameraGraphParametersImpl(
                GraphSessionLock(),
                graphProcessor,
                testScope,
                multiCameraGraphConfig,
            )

        parameters.apply(CAPTURE_REQUEST_KEY, 42, listener1)
        advanceUntilIdle()
        parameters.clear()
        advanceUntilIdle()

        assertThat(listener1.updateSkipped).isFalse()
    }

    @Test
    fun applyRequestAbortedBeforeStarted_invokesSkippedCallback() = testScope.runTest {
        graphProcessor.onGraphStarted(grp1)
        graphProcessor.repeatingRequest = request1
        advanceUntilIdle()
        val parameters =
            CameraGraphParametersImpl(
                GraphSessionLock(),
                graphProcessor,
                testScope,
                multiCameraGraphConfig,
            )

        parameters.apply(CAPTURE_REQUEST_KEY, 42, listener1)
        advanceUntilIdle()

        val submitEvent = csp1.events.filterIsInstance<FakeCaptureSequenceProcessor.Submit>().last()
        val requestListener =
            submitEvent.captureSequence.listeners
                .filterIsInstance<ParameterUpdateRequestListener>()
                .last()

        requestListener.onAborted(request1)
        assertThat(listener1.updateSkipped).isTrue()
    }

    @Test
    fun applyRequestAbortedAfterStarted_doesNotInvokeSkippedCallback() = testScope.runTest {
        graphProcessor.onGraphStarted(grp1)
        graphProcessor.repeatingRequest = request1
        advanceUntilIdle()
        val parameters =
            CameraGraphParametersImpl(
                GraphSessionLock(),
                graphProcessor,
                testScope,
                multiCameraGraphConfig,
            )

        parameters.apply(CAPTURE_REQUEST_KEY, 42, listener1)
        advanceUntilIdle()

        val submitEvent = csp1.events.filterIsInstance<FakeCaptureSequenceProcessor.Submit>().last()
        val requestListener =
            submitEvent.captureSequence.listeners
                .filterIsInstance<ParameterUpdateRequestListener>()
                .last()

        requestListener.onStarted(requestMetadata, frameNumber, timestamp)
        assertThat(listener1.updateStarted).isTrue()

        requestListener.onAborted(request1)
        assertThat(listener1.updateSkipped).isFalse()
    }

    @Test
    fun applyRequestSequenceLifecycle_invokesCallbacks() = testScope.runTest {
        graphProcessor.onGraphStarted(grp1)
        graphProcessor.repeatingRequest = request1
        advanceUntilIdle()
        val parameters =
            CameraGraphParametersImpl(
                GraphSessionLock(),
                graphProcessor,
                testScope,
                multiCameraGraphConfig,
            )

        parameters.apply(CAPTURE_REQUEST_KEY, 42, listener1)
        advanceUntilIdle()

        val submitEvent = csp1.events.filterIsInstance<FakeCaptureSequenceProcessor.Submit>().last()
        val requestListener =
            submitEvent.captureSequence.listeners
                .filterIsInstance<ParameterUpdateRequestListener>()
                .last()

        requestListener.onRequestSequenceCreated(requestMetadata)
        assertThat(listener1.updateRequestCreated).isTrue()

        requestListener.onRequestSequenceSubmitted(requestMetadata)
        assertThat(listener1.updateRequestSubmitted).isTrue()
    }

    @Test
    fun physicalGetSetRemoveAndClear_operatesPerCameraIndependently() {
        parameters[CAPTURE_REQUEST_KEY] = 1
        parameters[physicalCamera5, CAPTURE_REQUEST_KEY] = 2
        parameters[physicalCamera5, TEST_KEY] = 42
        parameters[physicalCamera6, CAPTURE_REQUEST_KEY] = 3

        assertThat(parameters[CAPTURE_REQUEST_KEY]).isEqualTo(1)
        assertThat(parameters[physicalCamera5, CAPTURE_REQUEST_KEY]).isEqualTo(2)
        assertThat(parameters[physicalCamera5, TEST_KEY]).isEqualTo(42)
        assertThat(parameters[physicalCamera6, CAPTURE_REQUEST_KEY]).isEqualTo(3)
        assertThat(parameters.fetchPhysicalParameters())
            .containsExactly(
                physicalCamera5,
                mapOf(CAPTURE_REQUEST_KEY to 2, TEST_KEY to 42),
                physicalCamera6,
                mapOf(CAPTURE_REQUEST_KEY to 3),
            )

        assertThat(parameters.remove(physicalCamera5, CAPTURE_REQUEST_KEY)).isTrue()
        assertThat(parameters.remove(physicalCamera5, CAPTURE_REQUEST_KEY)).isFalse()
        assertThat(parameters[physicalCamera5, CAPTURE_REQUEST_KEY]).isNull()
        assertThat(parameters[physicalCamera5, TEST_KEY]).isEqualTo(42)
        assertThat(parameters[CAPTURE_REQUEST_KEY]).isEqualTo(1)

        assertThat(parameters.remove(physicalCamera5, TEST_KEY)).isTrue()
        assertThat(parameters.fetchPhysicalParameters()).doesNotContainKey(physicalCamera5)

        parameters.clear(physicalCamera6)
        assertThat(parameters[physicalCamera6, CAPTURE_REQUEST_KEY]).isNull()
        assertThat(parameters.fetchPhysicalParameters()).isEmpty()
        assertThat(parameters[CAPTURE_REQUEST_KEY]).isEqualTo(1)
    }

    @Test
    fun clear_clearsBothLogicalAndPhysicalParameters() = testScope.runTest {
        val fakeGraphProcessor = FakeGraphProcessor()
        val params =
            CameraGraphParametersImpl(
                GraphSessionLock(),
                fakeGraphProcessor,
                testScope,
                multiCameraGraphConfig,
            )
        params[CAPTURE_REQUEST_KEY] = 1
        params[physicalCamera5, CAPTURE_REQUEST_KEY] = 2
        advanceUntilIdle()
        assertThat(fakeGraphProcessor.graphPhysicalParameters)
            .containsExactly(physicalCamera5, mapOf(CAPTURE_REQUEST_KEY to 2))

        params.clear()
        advanceUntilIdle()

        assertThat(params[CAPTURE_REQUEST_KEY]).isNull()
        assertThat(params[physicalCamera5, CAPTURE_REQUEST_KEY]).isNull()
        assertThat(params.fetchPhysicalParameters()).isEmpty()
        assertThat(fakeGraphProcessor.graphPhysicalParameters).isEmpty()
    }

    @Test
    fun atomicSetAllAndRemoveAll_updatesLogicalAndPhysicalTogether() = testScope.runTest {
        graphProcessor.onGraphStarted(grp1)
        graphProcessor.repeatingRequest = request1
        advanceUntilIdle()

        val params =
            CameraGraphParametersImpl(
                GraphSessionLock(),
                graphProcessor,
                testScope,
                multiCameraGraphConfig,
            )
        val eventsBefore = csp1.events.size

        params.setAll(
            newParameters = mapOf(CAPTURE_REQUEST_KEY to 1),
            newPhysicalParameters =
                mapOf(
                    physicalCamera5 to mapOf(CAPTURE_REQUEST_KEY to 2, TEST_KEY to 10),
                    physicalCamera6 to mapOf(TEST_KEY to 20),
                ),
        )
        advanceUntilIdle()

        assertThat(csp1.events.size).isEqualTo(eventsBefore + 1)
        val setEvent = csp1.events.last()
        assertThat(setEvent.graphParameters).containsExactly(CAPTURE_REQUEST_KEY, 1)
        assertThat(setEvent.graphPhysicalParameters)
            .containsExactly(
                physicalCamera5,
                mapOf(CAPTURE_REQUEST_KEY to 2, TEST_KEY to 10),
                physicalCamera6,
                mapOf(TEST_KEY to 20),
            )

        val removed =
            params.removeAll(
                keys = setOf(CAPTURE_REQUEST_KEY),
                physicalKeys =
                    mapOf(
                        physicalCamera5 to setOf(CAPTURE_REQUEST_KEY, TEST_KEY),
                        physicalCamera6 to setOf(TEST_KEY),
                    ),
            )
        advanceUntilIdle()

        assertThat(removed).isTrue()
        assertThat(params[CAPTURE_REQUEST_KEY]).isNull()
        assertThat(params.fetchPhysicalParameters()).isEmpty()
        assertThat(csp1.events.last().graphPhysicalParameters).isEmpty()
    }

    @Test
    fun physicalMethods_rejectLogicalAndUnconfiguredCameras() {
        for (invalidCamera in listOf(logicalCamera, unconfiguredCamera)) {
            assertThrows<IllegalArgumentException> {
                parameters[invalidCamera, CAPTURE_REQUEST_KEY]
            }
            assertThrows<IllegalArgumentException> { parameters[invalidCamera, TEST_KEY] }
            assertThrows<IllegalArgumentException> {
                parameters[invalidCamera, CAPTURE_REQUEST_KEY] = 1
            }
            assertThrows<IllegalArgumentException> { parameters[invalidCamera, TEST_KEY] = 1 }
            assertThrows<IllegalArgumentException> {
                parameters.setAll(invalidCamera, mapOf(CAPTURE_REQUEST_KEY to 1))
            }
            assertThrows<IllegalArgumentException> {
                parameters.setAll(
                    mapOf(CAPTURE_REQUEST_KEY to 99),
                    mapOf(invalidCamera to mapOf(CAPTURE_REQUEST_KEY to 1)),
                )
            }
            assertThrows<IllegalArgumentException> {
                parameters.apply(invalidCamera, CAPTURE_REQUEST_KEY, 1, listener1)
            }
            assertThrows<IllegalArgumentException> {
                parameters.remove(invalidCamera, CAPTURE_REQUEST_KEY)
            }
            assertThrows<IllegalArgumentException> { parameters.remove(invalidCamera, TEST_KEY) }
            assertThrows<IllegalArgumentException> {
                parameters.removeAll(invalidCamera, setOf(CAPTURE_REQUEST_KEY))
            }
            assertThrows<IllegalArgumentException> {
                parameters.removeAll(
                    setOf(CAPTURE_REQUEST_KEY),
                    mapOf(invalidCamera to setOf(CAPTURE_REQUEST_KEY)),
                )
            }
            assertThrows<IllegalArgumentException> { parameters.clear(invalidCamera) }
        }
        // Atomic setAll rejection must not leave partial logical mutation.
        assertThat(parameters[CAPTURE_REQUEST_KEY]).isNull()
    }

    @Test
    fun setAllPhysical_ignoresInvalidKeyTypeWithoutLeavingEmptyCameraMap() {
        parameters.setAll(physicalCamera5, mapOf("not-a-key" to 123))
        assertThat(parameters.fetchPhysicalParameters()).isEmpty()
    }

    @Test
    fun applyPhysical_isolatesListenersFromLogicalAndOtherPhysicalCameras() = testScope.runTest {
        graphProcessor.onGraphStarted(grp1)
        graphProcessor.repeatingRequest = request1
        advanceUntilIdle()

        val params =
            CameraGraphParametersImpl(
                GraphSessionLock(),
                graphProcessor,
                testScope,
                multiCameraGraphConfig,
            )
        val logicalListener = FakeParameterUpdateListener(CAPTURE_REQUEST_KEY, camera = null)
        val cam5Listener1 =
            FakeParameterUpdateListener(CAPTURE_REQUEST_KEY, camera = physicalCamera5)
        val cam5Listener2 =
            FakeParameterUpdateListener(CAPTURE_REQUEST_KEY, camera = physicalCamera5)
        val cam6Listener =
            FakeParameterUpdateListener(CAPTURE_REQUEST_KEY, camera = physicalCamera6)

        params.apply(CAPTURE_REQUEST_KEY, 1, logicalListener)
        params.apply(physicalCamera5, CAPTURE_REQUEST_KEY, 2, cam5Listener1)
        params.apply(physicalCamera5, CAPTURE_REQUEST_KEY, 3, cam5Listener2)
        params.apply(physicalCamera6, CAPTURE_REQUEST_KEY, 4, cam6Listener)
        advanceUntilIdle()

        val submitEvent = csp1.events.filterIsInstance<FakeCaptureSequenceProcessor.Submit>().last()
        val updateListeners =
            submitEvent.captureSequence.listeners.filterIsInstance<ParameterUpdateRequestListener>()
        // Expect 3 active listeners: logical, cam5Listener2 (superseding cam5Listener1), cam6.
        assertThat(updateListeners.map { it.clientListener })
            .containsExactly(logicalListener, cam5Listener2, cam6Listener)

        val cam5RequestListener = updateListeners.single { it.clientListener === cam5Listener2 }
        cam5RequestListener.onComplete(requestMetadata, frameNumber, frameInfo)

        // Only cam5Listener1 is purged; logicalListener and cam6Listener remain untouched.
        assertThat(cam5Listener1.updateSkipped).isTrue()
        assertThat(cam5Listener2.updateCompleted).isTrue()
        assertThat(logicalListener.updateSkipped).isFalse()
        assertThat(cam6Listener.updateSkipped).isFalse()
    }

    private class FakeParameterUpdateListener(
        override val key: CaptureRequest.Key<*>,
        override val camera: CameraId? = null,
    ) : ParameterUpdateListener {
        var updateStarted = false
        var updateCompleted = false
        var updateSkipped = false
        var updateSkippedCount = 0
        var updateRequestCreated = false
        var updateRequestSubmitted = false

        override fun onUpdateStarted(
            requestMetadata: RequestMetadata,
            frameNumber: CameraFrameNumber,
            timestamp: CameraTimestamp,
        ) {
            updateStarted = true
        }

        override fun onUpdateCompleted(
            requestMetadata: RequestMetadata,
            frameNumber: CameraFrameNumber,
            result: FrameInfo,
        ) {
            updateCompleted = true
        }

        override fun onUpdateRequestSubmitted(requestMetadata: RequestMetadata) {
            updateRequestSubmitted = true
        }

        override fun onUpdateRequestCreated(requestMetadata: RequestMetadata) {
            updateRequestCreated = true
        }

        override fun onUpdateSkipped(failure: RequestFailure?) {
            updateSkipped = true
            updateSkippedCount++
        }
    }

    companion object {
        private val CAPTURE_REQUEST_KEY = CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION
        private val TEST_NULLABLE_KEY = CaptureRequest.BLACK_LEVEL_LOCK
    }
}
