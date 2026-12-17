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
import androidx.xr.arcore.runtime.Plane
import androidx.xr.arcore.runtime.SpatialAnnotationId
import androidx.xr.arcore.runtime.SpatialAnnotationImageFormat
import androidx.xr.arcore.runtime.SpatialAnnotationQuadAlignment
import androidx.xr.arcore.runtime.SpatialAnnotationTrackingFailure
import androidx.xr.arcore.runtime.SpatialAnnotationTrackingPartialFailure
import androidx.xr.arcore.runtime.SpatialAnnotationTrackingRuntimeFailure
import androidx.xr.arcore.runtime.SpatialAnnotationTrackingSuccess
import androidx.xr.arcore.runtime.TrackingState
import androidx.xr.runtime.DepthEstimationMode
import androidx.xr.runtime.ExperimentalSpatialAnnotationsApi
import androidx.xr.runtime.math.IntSize2d
import androidx.xr.runtime.math.Pose
import androidx.xr.runtime.math.Quad
import androidx.xr.runtime.math.Quaternion
import androidx.xr.runtime.math.Ray
import androidx.xr.runtime.math.Vector2
import androidx.xr.runtime.math.Vector3
import com.google.common.truth.Truth.assertThat
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements

@OptIn(ExperimentalSpatialAnnotationsApi::class, ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(
    shadows =
        [
            OpenXrPerceptionManagerTest.ShadowOpenXrPerceptionManager::class,
            OpenXrPerceptionManagerTest.ShadowOpenXrSpatialAnnotation::class,
        ]
)
// TODO(b/560290369): Failures yield clear assertion messages rather than IllegalStateException.
// TODO(b/593184093): Add non-shadow androidTest coverage exercising native stubs for
// startSpatialAnnotationTrackingWithResult, cancellation, and maxSpatialAnnotationCount once
// openxr_stub.cc implements spatial annotation support.
class OpenXrPerceptionManagerTest {

    @Implements(OpenXrSpatialAnnotation::class)
    class ShadowOpenXrSpatialAnnotation {
        companion object {
            internal val mockedStates = mutableMapOf<Long, SpatialAnnotationState?>()

            @Implementation
            @JvmStatic
            @JvmName("nativeGetSpatialAnnotationState")
            internal fun nativeGetSpatialAnnotationState(
                spatialAnnotationId: Long,
                timestampNs: Long,
            ): SpatialAnnotationState? = mockedStates[spatialAnnotationId]
        }
    }

    @Implements(OpenXrPerceptionManager::class)
    class ShadowOpenXrPerceptionManager {
        companion object {
            var mockedStartHandles: LongArray? = null
            var mockedMaxSpatialAnnotationCount: Int = 0
            var mockedStartWithResultsReturnValue: Long = 0L
            var mockedStartResultHandles: LongArray? = null
            var mockedStartResultCodes: IntArray? = null
            var invokeResultsCallbackImmediately: Boolean = true
            var pendingResultsCallback: ((LongArray?, IntArray?) -> Unit)? = null
            var invokeCallbackOnCancel: Boolean = true
            val cancelledRequestIds = mutableListOf<Long>()
            internal var mockedHitData: Array<HitData> = emptyArray()
            internal var mockedDepthBuffers: Array<ByteBuffer>? = null
            internal var depthBufferFetchCount: Int = 0
            val stoppedHandleBatches = mutableListOf<LongArray>()

            @Implementation
            @JvmStatic
            @JvmName("nativeHitTest")
            internal fun nativeHitTest(
                maxResults: Int,
                originX: Float,
                originY: Float,
                originZ: Float,
                directionX: Float,
                directionY: Float,
                directionZ: Float,
                timestampNs: Long,
            ): Array<HitData> = mockedHitData

            @Implementation
            @JvmStatic
            @JvmName("nativeStartSpatialAnnotationTracking")
            internal fun nativeStartSpatialAnnotationTracking(
                imageBuffer: ByteBuffer,
                width: Int,
                height: Int,
                rowStride: Int,
                format: Int,
                alignment: Int,
                quadsExtents: FloatArray,
                timestampNanos: Long,
                callback: (LongArray?) -> Unit,
            ) {
                callback(mockedStartHandles)
            }

            @Implementation
            @JvmStatic
            @JvmName("nativeStartSpatialAnnotationTrackingWithResults")
            internal fun nativeStartSpatialAnnotationTrackingWithResults(
                imageBuffer: ByteBuffer,
                width: Int,
                height: Int,
                rowStride: Int,
                format: Int,
                alignment: Int,
                quadsExtents: FloatArray,
                timestampNanos: Long,
                callback: (LongArray?, IntArray?) -> Unit,
            ): Long {
                if (mockedStartWithResultsReturnValue < 0L) {
                    return mockedStartWithResultsReturnValue
                }
                if (invokeResultsCallbackImmediately) {
                    callback(mockedStartResultHandles, mockedStartResultCodes)
                } else {
                    pendingResultsCallback = callback
                }
                return mockedStartWithResultsReturnValue
            }

            @Implementation
            @JvmStatic
            @JvmName("nativeCancelSpatialAnnotationTracking")
            internal fun nativeCancelSpatialAnnotationTracking(requestId: Long): Boolean {
                cancelledRequestIds.add(requestId)
                val callback = pendingResultsCallback
                if (invokeCallbackOnCancel && callback != null) {
                    pendingResultsCallback = null
                    callback(null, null)
                    return true
                }
                return false
            }

            @Implementation
            @JvmStatic
            @JvmName("nativeGetMaxSpatialAnnotationCount")
            internal fun nativeGetMaxSpatialAnnotationCount(): Int = mockedMaxSpatialAnnotationCount

            @Implementation
            @JvmStatic
            @JvmName("nativeStopSpatialAnnotationTracking")
            internal fun nativeStopSpatialAnnotationTracking(handles: LongArray) {
                stoppedHandleBatches.add(handles)
            }

            @Implementation
            @JvmStatic
            @JvmName("nativeGetViewCameras")
            internal fun nativeGetViewCameras(
                isHeadTrackingEnabled: Boolean,
                timestampNs: Long,
            ): Array<ViewCameraState>? = null

            @Implementation
            @JvmStatic
            @JvmName("nativeGetDepthImagesDataBuffers")
            internal fun nativeGetDepthImagesDataBuffers(timestampNs: Long): Array<ByteBuffer>? {
                depthBufferFetchCount++
                return mockedDepthBuffers
            }
        }
    }

    private lateinit var underTest: OpenXrPerceptionManager
    private lateinit var timeSource: OpenXrTimeSource

    @Before
    fun setUp() {
        ShadowOpenXrPerceptionManager.mockedStartHandles = null
        ShadowOpenXrPerceptionManager.mockedMaxSpatialAnnotationCount = 0
        ShadowOpenXrPerceptionManager.mockedStartWithResultsReturnValue = 0L
        ShadowOpenXrPerceptionManager.mockedStartResultHandles = null
        ShadowOpenXrPerceptionManager.mockedStartResultCodes = null
        ShadowOpenXrPerceptionManager.invokeResultsCallbackImmediately = true
        ShadowOpenXrPerceptionManager.pendingResultsCallback = null
        ShadowOpenXrPerceptionManager.invokeCallbackOnCancel = true
        ShadowOpenXrPerceptionManager.cancelledRequestIds.clear()
        ShadowOpenXrPerceptionManager.mockedHitData = emptyArray()
        ShadowOpenXrPerceptionManager.mockedDepthBuffers = null
        ShadowOpenXrPerceptionManager.depthBufferFetchCount = 0
        ShadowOpenXrPerceptionManager.stoppedHandleBatches.clear()
        ShadowOpenXrSpatialAnnotation.mockedStates.clear()
        timeSource = OpenXrTimeSource()
        underTest = OpenXrPerceptionManager(timeSource)
    }

    @Test
    fun updateSpatialAnnotations_noConfigs_doesNothing() {
        underTest.updateSpatialAnnotations(1000L)

        assertThat(underTest.trackables).isEmpty()
        assertThat(underTest.xrResources.trackablesMap).isEmpty()
        assertThat(underTest.xrResources.updatables).isEmpty()
    }

    @Test
    fun updateSpatialAnnotations_addsSpatialAnnotationToTrackablesAndUpdatables() {
        val id = SpatialAnnotationId.fromString("test_annotation")
        val handle = 42L
        underTest.xrResources.addAnnotationHandle(id, handle, SpatialAnnotationQuadAlignment.SCREEN)

        underTest.updateSpatialAnnotations(1000L)
        val trackable = underTest.xrResources.trackablesMap[handle] as? OpenXrSpatialAnnotation

        assertThat(trackable).isNotNull()
        assertThat(trackable?.id).isEqualTo(id)
        assertThat(trackable?.alignment).isEqualTo(SpatialAnnotationQuadAlignment.SCREEN)
        assertThat(underTest.xrResources.updatables).contains(trackable as Updatable)
    }

    @Test
    fun updateSpatialAnnotations_alreadyTracked_doesNotDuplicateTrackable() {
        val id = SpatialAnnotationId.fromString("test_annotation")
        val handle = 42L
        underTest.xrResources.addAnnotationHandle(id, handle, SpatialAnnotationQuadAlignment.SCREEN)

        underTest.updateSpatialAnnotations(1000L)
        val firstTrackable = underTest.xrResources.trackablesMap[handle]

        underTest.updateSpatialAnnotations(2000L)
        val secondTrackable = underTest.xrResources.trackablesMap[handle]

        assertThat(secondTrackable).isSameInstanceAs(firstTrackable)
        assertThat(underTest.xrResources.updatables.filter { it === firstTrackable }).hasSize(1)
    }

    @Test
    fun updateSpatialAnnotations_multipleAnnotations_addsAllTrackables() {
        val id1 = SpatialAnnotationId.fromString("annotation_1")
        val id2 = SpatialAnnotationId.fromString("annotation_2")
        underTest.xrResources.addAnnotationHandle(id1, 101L, SpatialAnnotationQuadAlignment.SCREEN)
        underTest.xrResources.addAnnotationHandle(id2, 102L, SpatialAnnotationQuadAlignment.OBJECT)

        underTest.updateSpatialAnnotations(1000L)

        assertThat(underTest.xrResources.trackablesMap).containsKey(101L)
        assertThat(underTest.xrResources.trackablesMap).containsKey(102L)

        val trackable1 = underTest.xrResources.trackablesMap[101L] as? OpenXrSpatialAnnotation
        val trackable2 = underTest.xrResources.trackablesMap[102L] as? OpenXrSpatialAnnotation

        assertThat(trackable1?.alignment).isEqualTo(SpatialAnnotationQuadAlignment.SCREEN)
        assertThat(trackable2?.alignment).isEqualTo(SpatialAnnotationQuadAlignment.OBJECT)
        assertThat(underTest.xrResources.updatables).contains(trackable1 as Updatable)
        assertThat(underTest.xrResources.updatables).contains(trackable2 as Updatable)
    }

    @Test
    fun updateSpatialAnnotations_nullAlignment_addsTrackableWithNullAlignment() {
        val id = SpatialAnnotationId.fromString("test_annotation")
        val handle = 42L
        underTest.xrResources.addAnnotationHandle(id, handle, alignment = null)

        underTest.updateSpatialAnnotations(1000L)

        val trackable = underTest.xrResources.trackablesMap[handle] as? OpenXrSpatialAnnotation
        assertThat(trackable).isNotNull()
        assertThat(trackable?.alignment).isNull()
    }

    @Test
    fun addAnnotationHandle_newId_returnsNull() {
        val id = SpatialAnnotationId.fromString("test_annotation")

        val replaced =
            underTest.xrResources.addAnnotationHandle(
                id,
                42L,
                SpatialAnnotationQuadAlignment.SCREEN,
            )

        assertThat(replaced).isNull()
    }

    @Test
    fun addAnnotationHandle_existingId_returnsReplacedHandle() {
        val id = SpatialAnnotationId.fromString("test_annotation")
        underTest.xrResources.addAnnotationHandle(id, 42L, SpatialAnnotationQuadAlignment.SCREEN)

        val replaced =
            underTest.xrResources.addAnnotationHandle(
                id,
                43L,
                SpatialAnnotationQuadAlignment.SCREEN,
            )

        assertThat(replaced).isEqualTo(42L)
        assertThat(underTest.xrResources.annotationConfigs[id]?.handle).isEqualTo(43L)
    }

    @Test
    fun stopSpatialAnnotationTracking_emptyListAndNoConfigs_doesNothing() {
        underTest.stopSpatialAnnotationTracking(emptyList())

        assertThat(underTest.xrResources.annotationConfigs).isEmpty()
        assertThat(underTest.xrResources.trackablesMap).isEmpty()
        assertThat(underTest.xrResources.updatables).isEmpty()
    }

    @Test
    fun stopSpatialAnnotationTracking_unknownId_doesNothing() {
        underTest.stopSpatialAnnotationTracking(listOf(SpatialAnnotationId.fromString("unknown")))

        assertThat(underTest.xrResources.annotationConfigs).isEmpty()
    }

    @Test
    fun stopSpatialAnnotationTracking_removesTrackableAndUpdatable() {
        val id = SpatialAnnotationId.fromString("test_annotation")
        val handle = 42L
        underTest.xrResources.addAnnotationHandle(id, handle, SpatialAnnotationQuadAlignment.SCREEN)
        underTest.updateSpatialAnnotations(1000L)
        val trackable = underTest.xrResources.trackablesMap[handle]
        checkNotNull(trackable)
        check(underTest.xrResources.updatables.contains(trackable as Updatable))

        try {
            underTest.stopSpatialAnnotationTracking(listOf(id))
        } catch (_: UnsatisfiedLinkError) {
            // Native method is not linked in JVM host unit tests.
        }

        assertThat(underTest.xrResources.annotationConfigs).doesNotContainKey(id)

        underTest.updateSpatialAnnotations(2000L)

        assertThat(underTest.xrResources.trackablesMap).doesNotContainKey(handle)
        assertThat(underTest.xrResources.updatables).doesNotContain(trackable as Updatable)
    }

    @Test
    fun stopSpatialAnnotationTracking_emptyList_stopsAllAnnotations() {
        val id1 = SpatialAnnotationId.fromString("annotation_1")
        val id2 = SpatialAnnotationId.fromString("annotation_2")
        underTest.xrResources.addAnnotationHandle(id1, 101L, SpatialAnnotationQuadAlignment.SCREEN)
        underTest.xrResources.addAnnotationHandle(id2, 102L, SpatialAnnotationQuadAlignment.OBJECT)
        underTest.updateSpatialAnnotations(1000L)
        check(underTest.xrResources.trackablesMap.size == 2)
        check(underTest.xrResources.updatables.size == 2)

        try {
            underTest.stopSpatialAnnotationTracking(emptyList())
        } catch (_: UnsatisfiedLinkError) {
            // Native method is not linked in JVM host unit tests.
        }

        assertThat(underTest.xrResources.annotationConfigs).isEmpty()

        underTest.updateSpatialAnnotations(2000L)

        assertThat(underTest.xrResources.trackablesMap).isEmpty()
        assertThat(underTest.xrResources.updatables).isEmpty()
    }

    @Test
    fun clear_clearsSpatialAnnotationsAndResources() {
        assertThat(underTest.isPerceptionManagerCleared).isFalse()

        val id = SpatialAnnotationId.fromString("test_annotation")
        underTest.xrResources.addAnnotationHandle(id, 42L, SpatialAnnotationQuadAlignment.SCREEN)
        underTest.updateSpatialAnnotations(1000L)

        try {
            underTest.clear()
        } catch (_: UnsatisfiedLinkError) {
            // Native method is not linked in JVM host unit tests.
        }

        assertThat(underTest.isPerceptionManagerCleared).isTrue()
        assertThat(underTest.xrResources.annotationConfigs).isEmpty()
        assertThat(underTest.xrResources.trackablesMap).isEmpty()
        assertThat(underTest.xrResources.updatables).isEmpty()
    }

    @Test
    fun stopSpatialAnnotationTracking_specificId_removesOnlyTargetAnnotation() {
        val id1 = SpatialAnnotationId.fromString("annotation_1")
        val id2 = SpatialAnnotationId.fromString("annotation_2")
        underTest.xrResources.addAnnotationHandle(id1, 101L, SpatialAnnotationQuadAlignment.SCREEN)
        underTest.xrResources.addAnnotationHandle(id2, 102L, SpatialAnnotationQuadAlignment.OBJECT)
        underTest.updateSpatialAnnotations(1000L)
        val trackable2 = underTest.xrResources.trackablesMap[102L] as Updatable

        try {
            underTest.stopSpatialAnnotationTracking(listOf(id1))
        } catch (_: UnsatisfiedLinkError) {
            // Native method is not linked in JVM host unit tests.
        }

        assertThat(underTest.xrResources.annotationConfigs).doesNotContainKey(id1)
        assertThat(underTest.xrResources.annotationConfigs).containsKey(id2)

        underTest.updateSpatialAnnotations(2000L)

        assertThat(underTest.xrResources.trackablesMap).doesNotContainKey(101L)
        assertThat(underTest.xrResources.trackablesMap).containsKey(102L)
        assertThat(underTest.xrResources.updatables).contains(trackable2)
    }

    @Test
    fun stopSpatialAnnotationTracking_partiallyKnownIds_removesOnlyKnownId() {
        val id1 = SpatialAnnotationId.fromString("annotation_1")
        val unknownId = SpatialAnnotationId.fromString("unknown")
        underTest.xrResources.addAnnotationHandle(id1, 101L, SpatialAnnotationQuadAlignment.SCREEN)
        underTest.updateSpatialAnnotations(1000L)

        try {
            underTest.stopSpatialAnnotationTracking(listOf(id1, unknownId))
        } catch (_: UnsatisfiedLinkError) {
            // Native method is not linked in JVM host unit tests.
        }

        assertThat(underTest.xrResources.annotationConfigs).doesNotContainKey(id1)

        underTest.updateSpatialAnnotations(2000L)

        assertThat(underTest.xrResources.trackablesMap).doesNotContainKey(101L)
    }

    @Test
    fun startSpatialAnnotationTracking_partialFailure_stopsSucceededHandlesAndFails() = runTest {
        val id1 = SpatialAnnotationId.fromString("annotation_1")
        val id2 = SpatialAnnotationId.fromString("annotation_2")
        val quad = Quad.fromMinMax(Vector2(-1f, -1f), Vector2(1f, 1f))
        ShadowOpenXrPerceptionManager.mockedStartHandles = longArrayOf(101L)

        val exception =
            assertFailsWith<IllegalStateException> {
                underTest.startSpatialAnnotationTracking(
                    imageBuffer = ByteBuffer.allocateDirect(100),
                    imageSize = IntSize2d(10, 10),
                    rowStride = 10,
                    format = SpatialAnnotationImageFormat.GRAYSCALE,
                    alignment = SpatialAnnotationQuadAlignment.SCREEN,
                    quads = mapOf(id1 to quad, id2 to quad),
                    timestampNanos = 1000L,
                )
            }

        assertThat(exception)
            .hasMessageThat()
            .isEqualTo("Failed to start spatial annotation tracking.")
        assertThat(underTest.xrResources.annotationConfigs).isEmpty()
        assertThat(ShadowOpenXrPerceptionManager.stoppedHandleBatches).hasSize(1)
        assertThat(ShadowOpenXrPerceptionManager.stoppedHandleBatches.single().toList())
            .containsExactly(101L)
    }

    @Test
    fun startSpatialAnnotationTracking_nullHandles_failsWithoutStoppingHandles() = runTest {
        val id1 = SpatialAnnotationId.fromString("annotation_1")
        val quad = Quad.fromMinMax(Vector2(-1f, -1f), Vector2(1f, 1f))
        ShadowOpenXrPerceptionManager.mockedStartHandles = null

        val exception =
            assertFailsWith<IllegalStateException> {
                underTest.startSpatialAnnotationTracking(
                    imageBuffer = ByteBuffer.allocateDirect(100),
                    imageSize = IntSize2d(10, 10),
                    rowStride = 10,
                    format = SpatialAnnotationImageFormat.GRAYSCALE,
                    alignment = SpatialAnnotationQuadAlignment.SCREEN,
                    quads = mapOf(id1 to quad),
                    timestampNanos = 1000L,
                )
            }

        assertThat(exception)
            .hasMessageThat()
            .isEqualTo("Failed to start spatial annotation tracking.")
        assertThat(underTest.xrResources.annotationConfigs).isEmpty()
        assertThat(ShadowOpenXrPerceptionManager.stoppedHandleBatches).isEmpty()
    }

    @Test
    fun startSpatialAnnotationTracking_emptyHandles_failsWithoutStoppingHandles() = runTest {
        val id1 = SpatialAnnotationId.fromString("annotation_1")
        val quad = Quad.fromMinMax(Vector2(-1f, -1f), Vector2(1f, 1f))
        ShadowOpenXrPerceptionManager.mockedStartHandles = longArrayOf()

        val exception =
            assertFailsWith<IllegalStateException> {
                underTest.startSpatialAnnotationTracking(
                    imageBuffer = ByteBuffer.allocateDirect(100),
                    imageSize = IntSize2d(10, 10),
                    rowStride = 10,
                    format = SpatialAnnotationImageFormat.GRAYSCALE,
                    alignment = SpatialAnnotationQuadAlignment.SCREEN,
                    quads = mapOf(id1 to quad),
                    timestampNanos = 1000L,
                )
            }

        assertThat(exception)
            .hasMessageThat()
            .isEqualTo("Failed to start spatial annotation tracking.")
        assertThat(underTest.xrResources.annotationConfigs).isEmpty()
        assertThat(ShadowOpenXrPerceptionManager.stoppedHandleBatches).isEmpty()
    }

    @Test
    fun hitTest_unsyncedNativeTrackables_skipsUnsyncedAndReturnsSyncedHitResult() {
        val syncedPlaneId = 101L
        val unsyncedTrackableId = 999L
        val syncedPlane =
            OpenXrPlane(syncedPlaneId, Plane.Type.VERTICAL, timeSource, underTest.xrResources)
        underTest.xrResources.addTrackable(syncedPlaneId, syncedPlane)
        val unsyncedPose = Pose(Vector3(0f, 0f, -1f), Quaternion.Identity)
        val syncedPose = Pose(Vector3(0f, 0f, -2f), Quaternion.Identity)
        ShadowOpenXrPerceptionManager.mockedHitData =
            arrayOf(HitData(unsyncedPose, unsyncedTrackableId), HitData(syncedPose, syncedPlaneId))

        val results = underTest.hitTest(Ray(Vector3.Zero, Vector3.Forward))

        val hitResult = results.single()
        assertThat(hitResult.distance).isEqualTo(2f)
        assertThat(hitResult.hitPose).isEqualTo(syncedPose)
        assertThat(hitResult.trackable).isEqualTo(syncedPlane)
    }

    @Test
    fun updateSpatialAnnotations_stoppedAnnotation_removesConfigAndStopsNativeHandle() {
        val id = SpatialAnnotationId.fromString("test_annotation")
        val handle = 42L
        underTest.xrResources.addAnnotationHandle(id, handle, SpatialAnnotationQuadAlignment.SCREEN)
        underTest.updateSpatialAnnotations(1000L)
        val trackable = underTest.xrResources.trackablesMap[handle] as OpenXrSpatialAnnotation

        ShadowOpenXrSpatialAnnotation.mockedStates[handle] =
            SpatialAnnotationState(trackingState = TrackingState.STOPPED)
        trackable.update(1000L)

        underTest.updateSpatialAnnotations(2000L)

        assertThat(underTest.xrResources.annotationConfigs).isEmpty()
        assertThat(underTest.xrResources.trackablesMap).isEmpty()
        assertThat(underTest.xrResources.updatables).isEmpty()
        assertThat(ShadowOpenXrPerceptionManager.stoppedHandleBatches).hasSize(1)
        assertThat(ShadowOpenXrPerceptionManager.stoppedHandleBatches.single().toList())
            .containsExactly(handle)

        // Subsequent updates must not recreate a zombie trackable from a stale config entry.
        underTest.updateSpatialAnnotations(3000L)

        assertThat(underTest.xrResources.trackablesMap).isEmpty()
        assertThat(underTest.xrResources.updatables).isEmpty()
    }

    @Test
    fun updateSpatialAnnotations_nullNativeState_keepsAnnotationPausedAndActive() {
        val id = SpatialAnnotationId.fromString("test_annotation")
        val handle = 42L
        underTest.xrResources.addAnnotationHandle(id, handle, SpatialAnnotationQuadAlignment.SCREEN)
        underTest.updateSpatialAnnotations(1000L)
        val trackable = underTest.xrResources.trackablesMap[handle] as OpenXrSpatialAnnotation

        ShadowOpenXrSpatialAnnotation.mockedStates[handle] = null
        trackable.update(1000L)

        underTest.updateSpatialAnnotations(2000L)

        assertThat(trackable.trackingState).isEqualTo(TrackingState.PAUSED)
        assertThat(underTest.xrResources.annotationConfigs[id]?.handle).isEqualTo(handle)
        assertThat(underTest.xrResources.trackablesMap).containsKey(handle)
        assertThat(ShadowOpenXrPerceptionManager.stoppedHandleBatches).isEmpty()
    }

    @Test
    fun updateSpatialAnnotations_stoppedOldHandleAfterRetrack_preservesNewConfig() {
        val id = SpatialAnnotationId.fromString("test_annotation")
        val oldHandle = 42L
        val newHandle = 43L
        underTest.xrResources.addAnnotationHandle(
            id,
            oldHandle,
            SpatialAnnotationQuadAlignment.SCREEN,
        )
        underTest.updateSpatialAnnotations(1000L)
        val oldTrackable = underTest.xrResources.trackablesMap[oldHandle] as OpenXrSpatialAnnotation

        ShadowOpenXrSpatialAnnotation.mockedStates[oldHandle] =
            SpatialAnnotationState(trackingState = TrackingState.STOPPED)
        oldTrackable.update(1000L)

        // Re-track the same ID with a new handle before updateSpatialAnnotations cleans up the old
        // stopped trackable.
        underTest.xrResources.addAnnotationHandle(
            id,
            newHandle,
            SpatialAnnotationQuadAlignment.OBJECT,
        )

        underTest.updateSpatialAnnotations(2000L)

        assertThat(underTest.xrResources.annotationConfigs[id]?.handle).isEqualTo(newHandle)
        assertThat(underTest.xrResources.trackablesMap).doesNotContainKey(oldHandle)
        assertThat(underTest.xrResources.trackablesMap).containsKey(newHandle)
        assertThat(underTest.xrResources.updatables).doesNotContain(oldTrackable as Updatable)
        assertThat(ShadowOpenXrPerceptionManager.stoppedHandleBatches).isEmpty()
    }

    @Test
    fun maxSpatialAnnotationCount_delegatesToNative() {
        ShadowOpenXrPerceptionManager.mockedMaxSpatialAnnotationCount = 10

        assertThat(underTest.maxSpatialAnnotationCount).isEqualTo(10)
    }

    @Test
    fun maxSpatialAnnotationCount_negativeNativeValue_clampsToZero() {
        ShadowOpenXrPerceptionManager.mockedMaxSpatialAnnotationCount = -2

        assertThat(underTest.maxSpatialAnnotationCount).isEqualTo(0)
    }

    @Test
    fun startSpatialAnnotationTrackingWithResult_allSucceeded_registersHandlesAndReturnsSuccess() =
        runTest {
            val id1 = SpatialAnnotationId.fromString("annotation_1")
            val id2 = SpatialAnnotationId.fromString("annotation_2")
            val quad = Quad.fromMinMax(Vector2(-1f, -1f), Vector2(1f, 1f))
            ShadowOpenXrPerceptionManager.mockedStartResultHandles = longArrayOf(101L, 102L)
            ShadowOpenXrPerceptionManager.mockedStartResultCodes = intArrayOf(0, 0)

            val result =
                startTrackingWithResult(
                    quads = linkedMapOf(id1 to quad, id2 to quad),
                    alignment = SpatialAnnotationQuadAlignment.SURFACE,
                )

            assertThat(result).isInstanceOf(SpatialAnnotationTrackingSuccess::class.java)
            assertThat(underTest.xrResources.annotationConfigs[id1]?.handle).isEqualTo(101L)
            assertThat(underTest.xrResources.annotationConfigs[id1]?.alignment)
                .isEqualTo(SpatialAnnotationQuadAlignment.SURFACE)
            assertThat(underTest.xrResources.annotationConfigs[id2]?.handle).isEqualTo(102L)
            assertThat(ShadowOpenXrPerceptionManager.stoppedHandleBatches).isEmpty()
        }

    @Test
    fun startSpatialAnnotationTrackingWithResult_partialFailure_registersSucceededAndPreservesOrder() =
        runTest {
            val id1 = SpatialAnnotationId.fromString("annotation_1")
            val id2 = SpatialAnnotationId.fromString("annotation_2")
            val id3 = SpatialAnnotationId.fromString("annotation_3")
            val quad = Quad.fromMinMax(Vector2(-1f, -1f), Vector2(1f, 1f))
            ShadowOpenXrPerceptionManager.mockedStartResultHandles = longArrayOf(0L, 202L, 0L)
            // Mix a negative XrResult (-2 = XR_ERROR_RUNTIME_FAILURE) and a positive non-success
            // code (1 = XR_TIMEOUT_EXPIRED) to verify both are treated as failures.
            ShadowOpenXrPerceptionManager.mockedStartResultCodes = intArrayOf(-2, 0, 1)

            val result =
                startTrackingWithResult(quads = linkedMapOf(id1 to quad, id2 to quad, id3 to quad))

            assertThat(result).isEqualTo(SpatialAnnotationTrackingPartialFailure(listOf(id1, id3)))
            assertThat(underTest.xrResources.annotationConfigs.keys).containsExactly(id2)
            assertThat(underTest.xrResources.annotationConfigs[id2]?.handle).isEqualTo(202L)
            assertThat(ShadowOpenXrPerceptionManager.stoppedHandleBatches).isEmpty()
        }

    @Test
    fun startSpatialAnnotationTrackingWithResult_allFailed_registersNothingAndReturnsFailure() =
        runTest {
            val id1 = SpatialAnnotationId.fromString("annotation_1")
            val id2 = SpatialAnnotationId.fromString("annotation_2")
            val quad = Quad.fromMinMax(Vector2(-1f, -1f), Vector2(1f, 1f))
            ShadowOpenXrPerceptionManager.mockedStartResultHandles = longArrayOf(0L, 0L)
            ShadowOpenXrPerceptionManager.mockedStartResultCodes = intArrayOf(-2, 1)

            val result = startTrackingWithResult(quads = linkedMapOf(id1 to quad, id2 to quad))

            assertThat(result).isInstanceOf(SpatialAnnotationTrackingFailure::class.java)
            assertThat(underTest.xrResources.annotationConfigs).isEmpty()
            assertThat(ShadowOpenXrPerceptionManager.stoppedHandleBatches).isEmpty()
        }

    @Test
    fun startSpatialAnnotationTrackingWithResult_nullArrays_returnsRuntimeFailure() = runTest {
        val id = SpatialAnnotationId.fromString("annotation_1")
        val quad = Quad.fromMinMax(Vector2(-1f, -1f), Vector2(1f, 1f))
        ShadowOpenXrPerceptionManager.mockedStartResultHandles = null
        ShadowOpenXrPerceptionManager.mockedStartResultCodes = null

        val result = startTrackingWithResult(quads = mapOf(id to quad))

        assertThat(result).isInstanceOf(SpatialAnnotationTrackingRuntimeFailure::class.java)
        assertThat(underTest.xrResources.annotationConfigs).isEmpty()
        assertThat(ShadowOpenXrPerceptionManager.stoppedHandleBatches).isEmpty()
    }

    @Test
    fun startSpatialAnnotationTrackingWithResult_synchronousRejection_returnsRuntimeFailure() =
        runTest {
            val id = SpatialAnnotationId.fromString("annotation_1")
            val quad = Quad.fromMinMax(Vector2(-1f, -1f), Vector2(1f, 1f))
            ShadowOpenXrPerceptionManager.mockedStartWithResultsReturnValue = -2L

            val result = startTrackingWithResult(quads = mapOf(id to quad))

            assertThat(result).isInstanceOf(SpatialAnnotationTrackingRuntimeFailure::class.java)
            assertThat(underTest.xrResources.annotationConfigs).isEmpty()
            assertThat(ShadowOpenXrPerceptionManager.cancelledRequestIds).isEmpty()
        }

    @Test
    fun startSpatialAnnotationTrackingWithResult_synchronousLimitReached_throwsIllegalArgumentException() =
        runTest {
            val id = SpatialAnnotationId.fromString("annotation_1")
            val quad = Quad.fromMinMax(Vector2(-1f, -1f), Vector2(1f, 1f))
            val quads = mapOf(id to quad)
            ShadowOpenXrPerceptionManager.mockedStartWithResultsReturnValue = -10L

            assertFailsWith<IllegalArgumentException> { startTrackingWithResult(quads = quads) }

            assertThat(underTest.xrResources.annotationConfigs).isEmpty()
            assertThat(ShadowOpenXrPerceptionManager.cancelledRequestIds).isEmpty()
        }

    @Test
    fun startSpatialAnnotationTrackingWithResult_mismatchedArraySizes_stopsHandlesAndReturnsRuntimeFailure() =
        runTest {
            val id1 = SpatialAnnotationId.fromString("annotation_1")
            val id2 = SpatialAnnotationId.fromString("annotation_2")
            val quad = Quad.fromMinMax(Vector2(-1f, -1f), Vector2(1f, 1f))
            ShadowOpenXrPerceptionManager.mockedStartResultHandles = longArrayOf(101L)
            ShadowOpenXrPerceptionManager.mockedStartResultCodes = intArrayOf(0)

            val result = startTrackingWithResult(quads = linkedMapOf(id1 to quad, id2 to quad))

            assertThat(result).isInstanceOf(SpatialAnnotationTrackingRuntimeFailure::class.java)
            assertThat(underTest.xrResources.annotationConfigs).isEmpty()
            assertThat(ShadowOpenXrPerceptionManager.stoppedHandleBatches).hasSize(1)
            assertThat(ShadowOpenXrPerceptionManager.stoppedHandleBatches.single().toList())
                .containsExactly(101L)
        }

    @Test
    fun startSpatialAnnotationTrackingWithResult_retrackExistingIdSucceeds_replacesAndStopsOldHandle() =
        runTest {
            val id = SpatialAnnotationId.fromString("annotation_1")
            val quad = Quad.fromMinMax(Vector2(-1f, -1f), Vector2(1f, 1f))
            underTest.xrResources.addAnnotationHandle(
                id,
                42L,
                SpatialAnnotationQuadAlignment.OBJECT,
            )
            ShadowOpenXrPerceptionManager.mockedStartResultHandles = longArrayOf(99L)
            ShadowOpenXrPerceptionManager.mockedStartResultCodes = intArrayOf(0)

            val result =
                startTrackingWithResult(
                    quads = mapOf(id to quad),
                    alignment = SpatialAnnotationQuadAlignment.SURFACE,
                )

            assertThat(result).isInstanceOf(SpatialAnnotationTrackingSuccess::class.java)
            assertThat(underTest.xrResources.annotationConfigs[id]?.handle).isEqualTo(99L)
            assertThat(underTest.xrResources.annotationConfigs[id]?.alignment)
                .isEqualTo(SpatialAnnotationQuadAlignment.SURFACE)
            assertThat(ShadowOpenXrPerceptionManager.stoppedHandleBatches).hasSize(1)
            assertThat(ShadowOpenXrPerceptionManager.stoppedHandleBatches.single().toList())
                .containsExactly(42L)
        }

    @Test
    fun startSpatialAnnotationTrackingWithResult_retrackExistingIdFails_keepsExistingHandle() =
        runTest {
            val id1 = SpatialAnnotationId.fromString("annotation_1")
            val id2 = SpatialAnnotationId.fromString("annotation_2")
            val quad = Quad.fromMinMax(Vector2(-1f, -1f), Vector2(1f, 1f))
            underTest.xrResources.addAnnotationHandle(
                id1,
                42L,
                SpatialAnnotationQuadAlignment.OBJECT,
            )
            ShadowOpenXrPerceptionManager.mockedStartResultHandles = longArrayOf(0L, 102L)
            ShadowOpenXrPerceptionManager.mockedStartResultCodes = intArrayOf(-2, 0)

            val result =
                startTrackingWithResult(
                    quads = linkedMapOf(id1 to quad, id2 to quad),
                    alignment = SpatialAnnotationQuadAlignment.SURFACE,
                )

            assertThat(result).isEqualTo(SpatialAnnotationTrackingPartialFailure(listOf(id1)))
            assertThat(underTest.xrResources.annotationConfigs[id1]?.handle).isEqualTo(42L)
            assertThat(underTest.xrResources.annotationConfigs[id1]?.alignment)
                .isEqualTo(SpatialAnnotationQuadAlignment.OBJECT)
            assertThat(underTest.xrResources.annotationConfigs[id2]?.handle).isEqualTo(102L)
            assertThat(ShadowOpenXrPerceptionManager.stoppedHandleBatches).isEmpty()
        }

    @Test
    fun startSpatialAnnotationTrackingWithResult_cancelledWhilePending_cancelsNativeRequest() =
        runTest {
            val id = SpatialAnnotationId.fromString("annotation_1")
            val quad = Quad.fromMinMax(Vector2(-1f, -1f), Vector2(1f, 1f))
            ShadowOpenXrPerceptionManager.mockedStartWithResultsReturnValue = 7L
            ShadowOpenXrPerceptionManager.invokeResultsCallbackImmediately = false

            val job =
                launch(start = CoroutineStart.UNDISPATCHED) {
                    startTrackingWithResult(quads = mapOf(id to quad))
                }

            job.cancel()

            assertThat(ShadowOpenXrPerceptionManager.cancelledRequestIds).containsExactly(7L)
            assertThat(underTest.xrResources.annotationConfigs).isEmpty()
            assertThat(ShadowOpenXrPerceptionManager.stoppedHandleBatches).isEmpty()
        }

    @Test
    fun startSpatialAnnotationTrackingWithResult_lateCallbackAfterCancel_stopsLeakedHandles() =
        runTest {
            val id1 = SpatialAnnotationId.fromString("annotation_1")
            val id2 = SpatialAnnotationId.fromString("annotation_2")
            val quad = Quad.fromMinMax(Vector2(-1f, -1f), Vector2(1f, 1f))
            ShadowOpenXrPerceptionManager.mockedStartWithResultsReturnValue = 8L
            ShadowOpenXrPerceptionManager.invokeResultsCallbackImmediately = false
            ShadowOpenXrPerceptionManager.invokeCallbackOnCancel = false

            val job =
                launch(start = CoroutineStart.UNDISPATCHED) {
                    startTrackingWithResult(quads = linkedMapOf(id1 to quad, id2 to quad))
                }

            job.cancel()
            ShadowOpenXrPerceptionManager.pendingResultsCallback?.invoke(
                longArrayOf(101L, 0L),
                intArrayOf(0, -2),
            )

            assertThat(ShadowOpenXrPerceptionManager.cancelledRequestIds).containsExactly(8L)
            assertThat(underTest.xrResources.annotationConfigs).isEmpty()
            assertThat(ShadowOpenXrPerceptionManager.stoppedHandleBatches).hasSize(1)
            assertThat(ShadowOpenXrPerceptionManager.stoppedHandleBatches.single().toList())
                .containsExactly(101L)
        }

    @Test
    fun startSpatialAnnotationTrackingWithResult_clearedBeforeCall_throwsIllegalStateException() =
        runTest {
            val id = SpatialAnnotationId.fromString("annotation_1")
            val quad = Quad.fromMinMax(Vector2(-1f, -1f), Vector2(1f, 1f))
            underTest.clear()

            assertFailsWith<IllegalStateException> {
                startTrackingWithResult(quads = mapOf(id to quad))
            }
        }

    @Test
    fun startSpatialAnnotationTrackingWithResult_clearedWhilePending_throwsIllegalStateExceptionWithoutStoppingHandles() =
        runTest {
            val id = SpatialAnnotationId.fromString("annotation_1")
            val quad = Quad.fromMinMax(Vector2(-1f, -1f), Vector2(1f, 1f))
            ShadowOpenXrPerceptionManager.mockedStartWithResultsReturnValue = 9L
            ShadowOpenXrPerceptionManager.invokeResultsCallbackImmediately = false

            val deferred =
                async(start = CoroutineStart.UNDISPATCHED) {
                    runCatching { startTrackingWithResult(quads = mapOf(id to quad)) }
                }

            underTest.clear()
            ShadowOpenXrPerceptionManager.pendingResultsCallback?.invoke(
                longArrayOf(101L),
                intArrayOf(0),
            )

            val error = deferred.await().exceptionOrNull()
            assertThat(error).isInstanceOf(IllegalStateException::class.java)
            assertThat(underTest.xrResources.annotationConfigs).isEmpty()
            assertThat(ShadowOpenXrPerceptionManager.stoppedHandleBatches).isEmpty()
        }

    @Test
    fun startSpatialAnnotationTrackingWithResult_clearedDuringResume_throwsIllegalStateExceptionWithoutStoppingHandles() =
        runTest {
            val id = SpatialAnnotationId.fromString("annotation_1")
            val quad = Quad.fromMinMax(Vector2(-1f, -1f), Vector2(1f, 1f))
            ShadowOpenXrPerceptionManager.mockedStartWithResultsReturnValue = 16L
            ShadowOpenXrPerceptionManager.invokeResultsCallbackImmediately = false
            val deferred =
                async(start = CoroutineStart.UNDISPATCHED) {
                    runCatching { startTrackingWithResult(quads = mapOf(id to quad)) }
                }

            ShadowOpenXrPerceptionManager.pendingResultsCallback?.invoke(
                longArrayOf(101L),
                intArrayOf(0),
            )
            underTest.clear()
            val error = deferred.await().exceptionOrNull()

            assertThat(error).isInstanceOf(IllegalStateException::class.java)
            assertThat(underTest.xrResources.annotationConfigs).isEmpty()
            assertThat(ShadowOpenXrPerceptionManager.stoppedHandleBatches).isEmpty()
        }

    @Test
    fun startSpatialAnnotationTrackingWithResult_failedEntryWithNonZeroHandle_stopsFailedHandle() =
        runTest {
            val id = SpatialAnnotationId.fromString("annotation_1")
            val quad = Quad.fromMinMax(Vector2(-1f, -1f), Vector2(1f, 1f))
            ShadowOpenXrPerceptionManager.mockedStartResultHandles = longArrayOf(101L)
            ShadowOpenXrPerceptionManager.mockedStartResultCodes = intArrayOf(-2)

            val result = startTrackingWithResult(quads = mapOf(id to quad))

            assertThat(result).isInstanceOf(SpatialAnnotationTrackingFailure::class.java)
            assertThat(underTest.xrResources.annotationConfigs).isEmpty()
            assertThat(ShadowOpenXrPerceptionManager.stoppedHandleBatches.single().toList())
                .containsExactly(101L)
        }

    @Test
    fun startSpatialAnnotationTrackingWithResult_cancelledDuringResume_stopsNewHandleWithoutRegistering() =
        runTest {
            val id = SpatialAnnotationId.fromString("annotation_1")
            val quad = Quad.fromMinMax(Vector2(-1f, -1f), Vector2(1f, 1f))
            ShadowOpenXrPerceptionManager.mockedStartWithResultsReturnValue = 13L
            ShadowOpenXrPerceptionManager.invokeResultsCallbackImmediately = false
            val job =
                launch(start = CoroutineStart.UNDISPATCHED) {
                    startTrackingWithResult(quads = mapOf(id to quad))
                }

            ShadowOpenXrPerceptionManager.pendingResultsCallback?.invoke(
                longArrayOf(101L),
                intArrayOf(0),
            )
            job.cancel()
            advanceUntilIdle()

            assertThat(underTest.xrResources.annotationConfigs).isEmpty()
            assertThat(ShadowOpenXrPerceptionManager.stoppedHandleBatches.single().toList())
                .containsExactly(101L)
        }

    @Test
    fun startSpatialAnnotationTrackingWithResult_retrackCancelledDuringResume_keepsPreviousAnnotation() =
        runTest {
            val id = SpatialAnnotationId.fromString("annotation_1")
            val quad = Quad.fromMinMax(Vector2(-1f, -1f), Vector2(1f, 1f))
            ShadowOpenXrPerceptionManager.mockedStartResultHandles = longArrayOf(101L)
            ShadowOpenXrPerceptionManager.mockedStartResultCodes = intArrayOf(0)
            check(
                startTrackingWithResult(
                    quads = mapOf(id to quad),
                    alignment = SpatialAnnotationQuadAlignment.SCREEN,
                )
                    is SpatialAnnotationTrackingSuccess
            )
            ShadowOpenXrPerceptionManager.mockedStartWithResultsReturnValue = 14L
            ShadowOpenXrPerceptionManager.invokeResultsCallbackImmediately = false
            val job =
                launch(start = CoroutineStart.UNDISPATCHED) {
                    startTrackingWithResult(
                        quads = mapOf(id to quad),
                        alignment = SpatialAnnotationQuadAlignment.SURFACE,
                    )
                }

            ShadowOpenXrPerceptionManager.pendingResultsCallback?.invoke(
                longArrayOf(202L),
                intArrayOf(0),
            )
            job.cancel()
            advanceUntilIdle()

            assertThat(underTest.xrResources.annotationConfigs[id]?.handle).isEqualTo(101L)
            assertThat(underTest.xrResources.annotationConfigs[id]?.alignment)
                .isEqualTo(SpatialAnnotationQuadAlignment.SCREEN)
            assertThat(ShadowOpenXrPerceptionManager.stoppedHandleBatches.single().toList())
                .containsExactly(202L)
        }

    @Test
    fun startSpatialAnnotationTrackingWithResult_retrackStoppedBeforeCancelDuringResume_stopsBothHandles() =
        runTest {
            val id = SpatialAnnotationId.fromString("annotation_1")
            val quad = Quad.fromMinMax(Vector2(-1f, -1f), Vector2(1f, 1f))
            ShadowOpenXrPerceptionManager.mockedStartResultHandles = longArrayOf(101L)
            ShadowOpenXrPerceptionManager.mockedStartResultCodes = intArrayOf(0)
            check(
                startTrackingWithResult(
                    quads = mapOf(id to quad),
                    alignment = SpatialAnnotationQuadAlignment.SCREEN,
                )
                    is SpatialAnnotationTrackingSuccess
            )
            ShadowOpenXrPerceptionManager.mockedStartWithResultsReturnValue = 15L
            ShadowOpenXrPerceptionManager.invokeResultsCallbackImmediately = false
            val job =
                launch(start = CoroutineStart.UNDISPATCHED) {
                    startTrackingWithResult(
                        quads = mapOf(id to quad),
                        alignment = SpatialAnnotationQuadAlignment.SURFACE,
                    )
                }

            ShadowOpenXrPerceptionManager.pendingResultsCallback?.invoke(
                longArrayOf(202L),
                intArrayOf(0),
            )
            underTest.stopSpatialAnnotationTracking(listOf(id))
            job.cancel()
            advanceUntilIdle()

            assertThat(underTest.xrResources.annotationConfigs).isEmpty()
            assertThat(ShadowOpenXrPerceptionManager.stoppedHandleBatches.flatMap { it.toList() })
                .containsExactly(101L, 202L)
        }

    @Test
    fun update_whenNativeDepthBuffersNull_skipsUpdateAndPreservesPreviousDepth() {
        underTest.depthEstimationMode = DepthEstimationMode.RAW_ONLY
        underTest.xrResources.leftDepth.depthEstimationMode = DepthEstimationMode.RAW_ONLY
        underTest.xrResources.rightDepth.depthEstimationMode = DepthEstimationMode.RAW_ONLY
        ShadowOpenXrPerceptionManager.mockedDepthBuffers =
            arrayOf(
                directFloatBuffer(1.5f),
                directFloatBuffer(2.5f),
                directByteBuffer(10),
                directByteBuffer(20),
            )
        underTest.update(1000L)
        checkNotNull(underTest.xrResources.leftDepth.rawDepthMap)
        checkNotNull(underTest.xrResources.rightDepth.rawDepthMap)
        ShadowOpenXrPerceptionManager.mockedDepthBuffers = null

        underTest.update(2000L)

        val leftDepth = assertNotNull(underTest.xrResources.leftDepth.rawDepthMap)
        val rightDepth = assertNotNull(underTest.xrResources.rightDepth.rawDepthMap)
        val leftConfidence = assertNotNull(underTest.xrResources.leftDepth.rawConfidenceMap)
        val rightConfidence = assertNotNull(underTest.xrResources.rightDepth.rawConfidenceMap)
        assertThat(ShadowOpenXrPerceptionManager.depthBufferFetchCount).isEqualTo(2)
        assertThat(leftDepth.get(0)).isEqualTo(1.5f)
        assertThat(rightDepth.get(0)).isEqualTo(2.5f)
        assertThat(leftConfidence.get(0)).isEqualTo(10.toByte())
        assertThat(rightConfidence.get(0)).isEqualTo(20.toByte())
    }

    @Test
    fun update_whenDepthDisabled_skipsDepthUpdate() {
        underTest.xrResources.leftDepth.depthEstimationMode = DepthEstimationMode.RAW_ONLY
        underTest.xrResources.rightDepth.depthEstimationMode = DepthEstimationMode.RAW_ONLY
        ShadowOpenXrPerceptionManager.mockedDepthBuffers =
            arrayOf(
                directFloatBuffer(1.5f),
                directFloatBuffer(2.5f),
                directByteBuffer(10),
                directByteBuffer(20),
            )

        underTest.update(1000L)

        assertThat(ShadowOpenXrPerceptionManager.depthBufferFetchCount).isEqualTo(0)
        assertThat(underTest.xrResources.leftDepth.rawDepthMap).isNull()
        assertThat(underTest.xrResources.rightDepth.rawDepthMap).isNull()
    }

    private suspend fun startTrackingWithResult(
        quads: Map<SpatialAnnotationId, Quad>,
        alignment: SpatialAnnotationQuadAlignment = SpatialAnnotationQuadAlignment.SCREEN,
    ) =
        underTest.startSpatialAnnotationTrackingWithResult(
            imageBuffer = ByteBuffer.allocateDirect(100),
            imageSize = IntSize2d(10, 10),
            rowStride = 10,
            format = SpatialAnnotationImageFormat.GRAYSCALE,
            alignment = alignment,
            quads = quads,
            timestampNanos = 1000L,
        )

    private fun directFloatBuffer(value: Float): ByteBuffer =
        ByteBuffer.allocateDirect(Float.SIZE_BYTES)
            .order(ByteOrder.nativeOrder())
            .apply {
                putFloat(value)
                flip()
            }
            .order(ByteOrder.BIG_ENDIAN)

    private fun directByteBuffer(value: Byte): ByteBuffer =
        ByteBuffer.allocateDirect(1).apply {
            put(value)
            flip()
        }
}
