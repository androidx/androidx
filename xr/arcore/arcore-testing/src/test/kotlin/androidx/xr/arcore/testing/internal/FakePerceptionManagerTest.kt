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

package androidx.xr.arcore.testing.internal

import androidx.kruth.assertThat
import androidx.xr.arcore.runtime.AnchorInvalidUuidException
import androidx.xr.arcore.runtime.SpatialAnnotationId
import androidx.xr.arcore.runtime.SpatialAnnotationImageFormat
import androidx.xr.arcore.runtime.SpatialAnnotationQuadAlignment
import androidx.xr.arcore.runtime.SpatialAnnotationTrackingFailure
import androidx.xr.arcore.runtime.SpatialAnnotationTrackingPartialFailure
import androidx.xr.arcore.runtime.SpatialAnnotationTrackingRuntimeFailure
import androidx.xr.arcore.runtime.SpatialAnnotationTrackingSuccess
import androidx.xr.arcore.runtime.TrackingState
import androidx.xr.runtime.math.IntSize2d
import androidx.xr.runtime.math.Pose
import androidx.xr.runtime.math.Quad
import androidx.xr.runtime.math.Vector2
import androidx.xr.runtime.math.Vector3
import java.nio.ByteBuffer
import java.util.UUID
import kotlin.test.assertFailsWith
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4

@RunWith(JUnit4::class)
class FakePerceptionManagerTest {

    private lateinit var underTest: FakePerceptionManager

    @Before
    fun setUp() {
        underTest = FakePerceptionManager()
        FakeRuntimeAnchor.anchorsCreatedCount = 0
    }

    @Test
    fun createAnchor_addsAnchorToAnchors() {
        val anchor = underTest.createAnchor(Pose())

        assertThat(underTest.anchors).containsExactly(anchor)
    }

    @Test
    fun detachAnchor_removesAnchorFromAnchors() {
        val anchor = underTest.createAnchor(Pose())
        check(underTest.anchors.contains(anchor))

        anchor.detach()

        assertThat(underTest.anchors).isEmpty()
    }

    @Test
    fun createAnchor_returnsAnchorWithTheGivenPose() {
        val pose = Pose(translation = Vector3(1f, 2f, 3f))

        val anchor = underTest.createAnchor(pose)

        assertThat(anchor.pose).isEqualTo(pose)
    }

    @Test
    fun createAnchor_returnsAnchorWithTrackingStateTracking() {
        val anchor = underTest.createAnchor(Pose())

        assertThat(anchor.trackingState).isEqualTo(TrackingState.TRACKING)
    }

    @Test
    fun detach_removesAnchorFromAnchors() {
        val anchor = underTest.createAnchor(Pose())
        check(underTest.anchors.contains(anchor))

        anchor.detach()

        assertThat(underTest.anchors).isEmpty()
    }

    @Test
    fun getPersistedAnchorUuids_returnsOneUuid() {
        val anchor = underTest.createAnchor(Pose())
        anchor.persist()

        assertThat(underTest.getPersistedAnchorUuids()).containsExactly(anchor.uuid!!)
    }

    @Test
    fun loadAnchor_returnsNewAnchor() {
        val persistedAnchor = underTest.createAnchor(Pose())
        persistedAnchor.persist()

        val loadedAnchor = underTest.loadAnchor(persistedAnchor.uuid!!)

        assertThat(loadedAnchor.pose).isEqualTo(Pose())
    }

    @Test
    fun loadAnchor_invalidUuid_throwsAnchorInvalidUuidException() {
        assertThrows(AnchorInvalidUuidException::class.java) {
            underTest.loadAnchor(UUID.randomUUID())
        }
        assertThrows(AnchorInvalidUuidException::class.java) { underTest.loadAnchor(UUID(0L, 0L)) }
    }

    @Test
    fun unpersistAnchor_removesAnchorFromAnchorUuids() {
        val anchor = underTest.createAnchor(Pose())
        anchor.persist()
        check(underTest.getPersistedAnchorUuids().contains(anchor.uuid!!))

        underTest.unpersistAnchor(anchor.uuid!!)

        assertThat(underTest.getPersistedAnchorUuids()).isEmpty()
    }

    @Test
    fun unpersistAnchor_invalidUuid_throwsAnchorInvalidUuidException() {
        assertThrows(AnchorInvalidUuidException::class.java) {
            underTest.unpersistAnchor(UUID.randomUUID())
        }
        assertThrows(AnchorInvalidUuidException::class.java) {
            underTest.unpersistAnchor(UUID(0L, 0L))
        }
    }

    @Test
    fun maxSpatialAnnotationCount_defaultsToTen() {
        assertThat(underTest.maxSpatialAnnotationCount).isEqualTo(10)
    }

    @Test
    fun maxSpatialAnnotationCount_negative_throwsIllegalArgumentException() {
        assertFailsWith<IllegalArgumentException> { underTest.maxSpatialAnnotationCount = -1 }
    }

    @Test
    fun startSpatialAnnotationTrackingWithResult_defaultSuccess_tracksAllQuads() = runTest {
        val id1 = SpatialAnnotationId.fromString("quad-1")
        val id2 = SpatialAnnotationId.fromString("quad-2")
        val quad1 = testQuad(0f)
        val quad2 = testQuad(1f)

        val result =
            startTracking(
                quads = mapOf(id1 to quad1, id2 to quad2),
                alignment = SpatialAnnotationQuadAlignment.SURFACE,
            )

        assertThat(result).isInstanceOf<SpatialAnnotationTrackingSuccess>()
        val annotations = underTest.trackables.filterIsInstance<FakeRuntimeSpatialAnnotation>()
        assertThat(annotations.map { it.id }).containsExactly(id1, id2).inOrder()
        assertThat(annotations.map { it.trackingState })
            .containsExactly(TrackingState.TRACKING, TrackingState.TRACKING)
        assertThat(annotations.map { it.alignment })
            .containsExactly(
                SpatialAnnotationQuadAlignment.SURFACE,
                SpatialAnnotationQuadAlignment.SURFACE,
            )
        assertThat(annotations.map { it.quad }).containsExactly(quad1, quad2).inOrder()
    }

    @Test
    fun startSpatialAnnotationTrackingWithResult_partialFailure_tracksOnlySucceededQuads() =
        runTest {
            val id1 = SpatialAnnotationId.fromString("quad-1")
            val id2 = SpatialAnnotationId.fromString("quad-2")
            val id3 = SpatialAnnotationId.fromString("quad-3")
            underTest.startSpatialAnnotationTrackingResult =
                SpatialAnnotationTrackingPartialFailure(listOf(id2))

            val result =
                startTracking(
                    quads = mapOf(id1 to testQuad(0f), id2 to testQuad(1f), id3 to testQuad(2f))
                )

            assertThat(result).isEqualTo(SpatialAnnotationTrackingPartialFailure(listOf(id2)))
            val annotations = underTest.trackables.filterIsInstance<FakeRuntimeSpatialAnnotation>()
            assertThat(annotations.map { it.id }).containsExactly(id1, id3).inOrder()
        }

    @Test
    fun startSpatialAnnotationTrackingWithResult_allFailedFromPartialFailure_tracksNothingAndReturnsFailure() =
        runTest {
            val id1 = SpatialAnnotationId.fromString("quad-1")
            val id2 = SpatialAnnotationId.fromString("quad-2")
            underTest.startSpatialAnnotationTrackingResult =
                SpatialAnnotationTrackingPartialFailure(listOf(id1, id2))

            val result = startTracking(quads = mapOf(id1 to testQuad(0f), id2 to testQuad(1f)))

            assertThat(result).isInstanceOf<SpatialAnnotationTrackingFailure>()
            assertThat(underTest.trackables.filterIsInstance<FakeRuntimeSpatialAnnotation>())
                .isEmpty()
        }

    @Test
    fun startSpatialAnnotationTrackingWithResult_runtimeFailure_tracksNothing() = runTest {
        val id1 = SpatialAnnotationId.fromString("quad-1")
        underTest.startSpatialAnnotationTrackingResult = SpatialAnnotationTrackingRuntimeFailure()

        val result = startTracking(quads = mapOf(id1 to testQuad(0f)))

        assertThat(result).isInstanceOf<SpatialAnnotationTrackingRuntimeFailure>()
        assertThat(underTest.trackables.filterIsInstance<FakeRuntimeSpatialAnnotation>()).isEmpty()
    }

    @Test
    fun startSpatialAnnotationTrackingWithResult_retrackExistingIdSucceeds_replacesAnnotation() =
        runTest {
            val id = SpatialAnnotationId.fromString("quad-1")
            val oldQuad = testQuad(0f)
            val newQuad = testQuad(5f)

            startTracking(
                quads = mapOf(id to oldQuad),
                alignment = SpatialAnnotationQuadAlignment.OBJECT,
            )
            val original =
                underTest.trackables.filterIsInstance<FakeRuntimeSpatialAnnotation>().single()

            val result =
                startTracking(
                    quads = mapOf(id to newQuad),
                    alignment = SpatialAnnotationQuadAlignment.SURFACE,
                )

            assertThat(result).isInstanceOf<SpatialAnnotationTrackingSuccess>()
            assertThat(original.trackingState).isEqualTo(TrackingState.STOPPED)
            val replacement =
                underTest.trackables.filterIsInstance<FakeRuntimeSpatialAnnotation>().single()
            assertThat(replacement).isNotSameInstanceAs(original)
            assertThat(replacement.id).isEqualTo(id)
            assertThat(replacement.quad).isEqualTo(newQuad)
            assertThat(replacement.alignment).isEqualTo(SpatialAnnotationQuadAlignment.SURFACE)
            assertThat(replacement.trackingState).isEqualTo(TrackingState.TRACKING)
        }

    @Test
    fun startSpatialAnnotationTrackingWithResult_retrackExistingIdFails_keepsExistingAnnotation() =
        runTest {
            val id1 = SpatialAnnotationId.fromString("quad-1")
            val id2 = SpatialAnnotationId.fromString("quad-2")
            val oldQuad = testQuad(0f)

            startTracking(
                quads = mapOf(id1 to oldQuad),
                alignment = SpatialAnnotationQuadAlignment.OBJECT,
            )
            val original =
                underTest.trackables.filterIsInstance<FakeRuntimeSpatialAnnotation>().single()

            underTest.startSpatialAnnotationTrackingResult =
                SpatialAnnotationTrackingPartialFailure(listOf(id1))
            val result =
                startTracking(
                    quads = mapOf(id1 to testQuad(5f), id2 to testQuad(6f)),
                    alignment = SpatialAnnotationQuadAlignment.SURFACE,
                )

            assertThat(result).isEqualTo(SpatialAnnotationTrackingPartialFailure(listOf(id1)))
            val annotations = underTest.trackables.filterIsInstance<FakeRuntimeSpatialAnnotation>()
            assertThat(annotations.map { it.id }).containsExactly(id1, id2)
            val kept = annotations.single { it.id == id1 }
            assertThat(kept).isSameInstanceAs(original)
            assertThat(kept.quad).isEqualTo(oldQuad)
            assertThat(kept.alignment).isEqualTo(SpatialAnnotationQuadAlignment.OBJECT)
            assertThat(kept.trackingState).isEqualTo(TrackingState.TRACKING)
        }

    @Test
    fun startSpatialAnnotationTrackingWithResult_retrackRuntimeFailure_keepsExistingAnnotation() =
        runTest {
            val id = SpatialAnnotationId.fromString("quad-1")
            val oldQuad = testQuad(0f)

            startTracking(quads = mapOf(id to oldQuad))
            val original =
                underTest.trackables.filterIsInstance<FakeRuntimeSpatialAnnotation>().single()

            underTest.startSpatialAnnotationTrackingResult =
                SpatialAnnotationTrackingRuntimeFailure()
            val result = startTracking(quads = mapOf(id to testQuad(5f)))

            assertThat(result).isInstanceOf<SpatialAnnotationTrackingRuntimeFailure>()
            val kept =
                underTest.trackables.filterIsInstance<FakeRuntimeSpatialAnnotation>().single()
            assertThat(kept).isSameInstanceAs(original)
            assertThat(kept.quad).isEqualTo(oldQuad)
            assertThat(kept.trackingState).isEqualTo(TrackingState.TRACKING)
        }

    @Test
    fun startSpatialAnnotationTrackingWithResult_partialFailureWithUnrequestedIds_scopesToRequestOrder() =
        runTest {
            val id1 = SpatialAnnotationId.fromString("quad-1")
            val id2 = SpatialAnnotationId.fromString("quad-2")
            val id3 = SpatialAnnotationId.fromString("quad-3")
            val unrequestedId = SpatialAnnotationId.fromString("quad-other")
            underTest.startSpatialAnnotationTrackingResult =
                SpatialAnnotationTrackingPartialFailure(listOf(id3, unrequestedId, id1))

            val result =
                startTracking(
                    quads = mapOf(id1 to testQuad(0f), id2 to testQuad(1f), id3 to testQuad(2f))
                )

            assertThat(result).isEqualTo(SpatialAnnotationTrackingPartialFailure(listOf(id1, id3)))
            val annotations = underTest.trackables.filterIsInstance<FakeRuntimeSpatialAnnotation>()
            assertThat(annotations.map { it.id }).containsExactly(id2)
        }

    @Test
    fun startSpatialAnnotationTrackingWithResult_partialFailureDisjointFromRequest_returnsSuccess() =
        runTest {
            val id1 = SpatialAnnotationId.fromString("quad-1")
            val id2 = SpatialAnnotationId.fromString("quad-2")
            underTest.startSpatialAnnotationTrackingResult =
                SpatialAnnotationTrackingPartialFailure(listOf(id2))

            val result = startTracking(quads = mapOf(id1 to testQuad(0f)))

            assertThat(result).isInstanceOf<SpatialAnnotationTrackingSuccess>()
            val annotations = underTest.trackables.filterIsInstance<FakeRuntimeSpatialAnnotation>()
            assertThat(annotations.map { it.id }).containsExactly(id1)
        }

    @Test
    fun startSpatialAnnotationTrackingWithResult_exceedsMaxCount_throwsIllegalArgumentException() =
        runTest {
            val id1 = SpatialAnnotationId.fromString("quad-1")
            val id2 = SpatialAnnotationId.fromString("quad-2")
            val id3 = SpatialAnnotationId.fromString("quad-3")
            underTest.maxSpatialAnnotationCount = 2
            check(
                startTracking(quads = mapOf(id1 to testQuad(0f), id2 to testQuad(1f)))
                    is SpatialAnnotationTrackingSuccess
            )
            val extraQuads = mapOf(id3 to testQuad(2f))

            assertFailsWith<IllegalArgumentException> { startTracking(quads = extraQuads) }
        }

    @Test
    fun startSpatialAnnotationTrackingWithResult_retrackingExistingIdAtCapacity_throwsIllegalArgumentException() =
        runTest {
            val id1 = SpatialAnnotationId.fromString("quad-1")
            val id2 = SpatialAnnotationId.fromString("quad-2")
            underTest.maxSpatialAnnotationCount = 2
            check(
                startTracking(quads = mapOf(id1 to testQuad(0f), id2 to testQuad(1f)))
                    is SpatialAnnotationTrackingSuccess
            )
            val retrackQuads = mapOf(id1 to testQuad(2f))

            assertFailsWith<IllegalArgumentException> { startTracking(quads = retrackQuads) }
        }

    @Test
    fun startSpatialAnnotationTrackingWithResult_afterStopTracking_freesCapacity() = runTest {
        val id1 = SpatialAnnotationId.fromString("quad-1")
        val id2 = SpatialAnnotationId.fromString("quad-2")
        val id3 = SpatialAnnotationId.fromString("quad-3")
        underTest.maxSpatialAnnotationCount = 2
        check(
            startTracking(quads = mapOf(id1 to testQuad(0f), id2 to testQuad(1f)))
                is SpatialAnnotationTrackingSuccess
        )
        underTest.stopSpatialAnnotationTracking(listOf(id1))

        val result = startTracking(quads = mapOf(id3 to testQuad(2f)))

        assertThat(result).isInstanceOf<SpatialAnnotationTrackingSuccess>()
    }

    @Test
    fun startSpatialAnnotationTrackingWithResult_maxCountZero_skipsCapacityCheck() = runTest {
        val id1 = SpatialAnnotationId.fromString("quad-1")
        underTest.maxSpatialAnnotationCount = 0

        val result = startTracking(quads = mapOf(id1 to testQuad(0f)))

        assertThat(result).isInstanceOf<SpatialAnnotationTrackingSuccess>()
    }

    @Test
    fun startSpatialAnnotationTrackingWithResult_fullFailure_tracksNothingAndReturnsFailure() =
        runTest {
            val id1 = SpatialAnnotationId.fromString("quad-1")
            val id2 = SpatialAnnotationId.fromString("quad-2")
            underTest.startSpatialAnnotationTrackingResult = SpatialAnnotationTrackingFailure()

            val result = startTracking(quads = mapOf(id1 to testQuad(0f), id2 to testQuad(1f)))

            assertThat(result).isInstanceOf<SpatialAnnotationTrackingFailure>()
            assertThat(underTest.trackables.filterIsInstance<FakeRuntimeSpatialAnnotation>())
                .isEmpty()
        }

    @Test
    fun startSpatialAnnotationTrackingWithResult_fullFailureRetrackExistingId_keepsExistingAnnotation() =
        runTest {
            val id = SpatialAnnotationId.fromString("quad-1")
            val oldQuad = testQuad(0f)
            check(startTracking(quads = mapOf(id to oldQuad)) is SpatialAnnotationTrackingSuccess)
            val original =
                underTest.trackables.filterIsInstance<FakeRuntimeSpatialAnnotation>().single()
            underTest.startSpatialAnnotationTrackingResult = SpatialAnnotationTrackingFailure()

            val result = startTracking(quads = mapOf(id to testQuad(5f)))

            assertThat(result).isInstanceOf<SpatialAnnotationTrackingFailure>()
            val kept =
                underTest.trackables.filterIsInstance<FakeRuntimeSpatialAnnotation>().single()
            assertThat(kept).isSameInstanceAs(original)
            assertThat(kept.quad).isEqualTo(oldQuad)
            assertThat(kept.trackingState).isEqualTo(TrackingState.TRACKING)
        }

    @Test
    fun startSpatialAnnotationTrackingWithResult_fullFailureEmptyQuads_returnsSuccess() = runTest {
        underTest.startSpatialAnnotationTrackingResult = SpatialAnnotationTrackingFailure()

        val result = startTracking(quads = emptyMap())

        assertThat(result).isInstanceOf<SpatialAnnotationTrackingSuccess>()
    }

    private suspend fun startTracking(
        quads: Map<SpatialAnnotationId, Quad>,
        alignment: SpatialAnnotationQuadAlignment = SpatialAnnotationQuadAlignment.OBJECT,
    ) =
        underTest.startSpatialAnnotationTrackingWithResult(
            imageBuffer = ByteBuffer.allocateDirect(400),
            imageSize = IntSize2d(10, 10),
            rowStride = 40,
            format = SpatialAnnotationImageFormat.RGBA,
            alignment = alignment,
            quads = quads,
            timestampNanos = 1000L,
        )

    private fun testQuad(offset: Float): Quad =
        Quad.fromCorners(
            upperLeft = Vector2(offset, offset + 1f),
            upperRight = Vector2(offset + 1f, offset + 1f),
            lowerRight = Vector2(offset + 1f, offset),
            lowerLeft = Vector2(offset, offset),
        )
}
