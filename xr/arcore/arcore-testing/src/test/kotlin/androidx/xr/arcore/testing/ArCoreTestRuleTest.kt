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
package androidx.xr.arcore.testing

import androidx.activity.ComponentActivity
import androidx.kruth.assertThat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.xr.arcore.PlaneLabel
import androidx.xr.arcore.PlaneType
import androidx.xr.arcore.SpatialAnnotation
import androidx.xr.arcore.SpatialAnnotationId
import androidx.xr.arcore.SpatialAnnotationImageFormat
import androidx.xr.arcore.SpatialAnnotationQuadAlignment
import androidx.xr.arcore.SpatialAnnotationTrackingFailure
import androidx.xr.arcore.SpatialAnnotationTrackingOptions
import androidx.xr.arcore.SpatialAnnotationTrackingPartialFailure
import androidx.xr.arcore.SpatialAnnotationTrackingRuntimeFailure
import androidx.xr.arcore.SpatialAnnotationTrackingSuccess
import androidx.xr.arcore.testing.internal.FakePerceptionRuntimeFactory
import androidx.xr.runtime.Config
import androidx.xr.runtime.ExperimentalSpatialAnnotationsApi
import androidx.xr.runtime.Session
import androidx.xr.runtime.SessionCreateSuccess
import androidx.xr.runtime.SpatialAnnotationTrackingMode
import androidx.xr.runtime.math.IntSize2d
import androidx.xr.runtime.math.Pose
import androidx.xr.runtime.math.Quad
import androidx.xr.runtime.math.Vector2
import java.nio.ByteBuffer
import kotlin.test.assertFailsWith
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.android.controller.ActivityController

@RunWith(AndroidJUnit4::class)
class ArCoreTestRuleTest {
    @Rule @JvmField val underTest = ArCoreTestRule()

    private lateinit var activityController: ActivityController<ComponentActivity>
    private lateinit var activity: ComponentActivity
    private lateinit var testDispatcher: TestDispatcher
    private lateinit var session: Session

    @Before
    fun setUp() {
        testDispatcher = StandardTestDispatcher()
        activityController = Robolectric.buildActivity(ComponentActivity::class.java)
        activity = activityController.get()

        activityController.create().start().resume()

        session = runBlocking {
            (Session.create(context = activity, coroutineContext = testDispatcher)
                    as SessionCreateSuccess)
                .session
        }
    }

    @Test
    fun init_persistedAnchorPoses_isEmpty() {
        assertThat(underTest.persistedAnchorPoses).isEmpty()
    }

    @Test
    fun init_planes_isEmpty() {
        assertThat(underTest.planes).isEmpty()
    }

    @Test
    fun init_augmentableObjects_isEmpty() {
        assertThat(underTest.augmentedObjects.isEmpty())
    }

    @Test
    fun init_otherFaces_isEmpty() {
        assertThat(underTest.faces).isEmpty()
    }

    @Test
    fun init_qrCodes_isEmpty() {
        assertThat(underTest.qrCodes.isEmpty())
    }

    @Test
    fun persistAnchorPose_addsToMapWithUUID() {
        val pose = Pose()

        val uuid = underTest.persistAnchor(pose)

        assertThat(underTest.persistedAnchorPoses.size).isEqualTo(1)
        assertThat(underTest.persistedAnchorPoses).containsKey(uuid)
        assertThat(underTest.persistedAnchorPoses[uuid]).isEqualTo(pose)
    }

    @Test
    fun addTrackables_addsToPendingCollection() {
        val testPlane = TestPlane(PlaneType.VERTICAL, PlaneLabel.WALL)

        underTest.addTrackables(testPlane)

        assertThat(underTest.pendingTrackables).containsExactly(testPlane)
    }

    @OptIn(ExperimentalSpatialAnnotationsApi::class)
    @Test
    fun init_maxSpatialAnnotationCount_defaultsToTen() {
        assertThat(SpatialAnnotation.getMaxAnnotationCount(session)).isEqualTo(10)
    }

    @OptIn(ExperimentalSpatialAnnotationsApi::class)
    @Test
    fun init_startSpatialAnnotationTrackingResult_defaultsToSuccess() =
        runTest(testDispatcher) {
            configureQuadTracking()
            val options = buildOptions(SpatialAnnotationId.fromString("quad-1"))

            val result = SpatialAnnotation.startTracking(session, options)

            assertThat(result).isInstanceOf<SpatialAnnotationTrackingSuccess>()
        }

    @OptIn(ExperimentalSpatialAnnotationsApi::class)
    @Test
    fun setMaxSpatialAnnotationCount_negative_throwsIllegalArgumentException() {
        assertFailsWith<IllegalArgumentException> { underTest.setMaxSpatialAnnotationCount(-1) }
    }

    @OptIn(ExperimentalSpatialAnnotationsApi::class)
    @Test
    fun setMaxSpatialAnnotationCount_zero_throwsIllegalArgumentException() {
        assertFailsWith<IllegalArgumentException> { underTest.setMaxSpatialAnnotationCount(0) }
    }

    @OptIn(ExperimentalSpatialAnnotationsApi::class)
    @Test
    fun setMaxSpatialAnnotationCount_positive_reportsUpdatedCount() {
        underTest.setMaxSpatialAnnotationCount(3)

        assertThat(SpatialAnnotation.getMaxAnnotationCount(session)).isEqualTo(3)
    }

    @OptIn(ExperimentalSpatialAnnotationsApi::class)
    @Test
    fun setMaxSpatialAnnotationCount_exceedsBatchCapacity_throwsIllegalArgumentException() =
        runTest(testDispatcher) {
            configureQuadTracking()
            val options =
                buildOptions(
                    SpatialAnnotationId.fromString("quad-1"),
                    SpatialAnnotationId.fromString("quad-2"),
                    SpatialAnnotationId.fromString("quad-3"),
                    SpatialAnnotationId.fromString("quad-4"),
                )
            underTest.setMaxSpatialAnnotationCount(3)

            assertFailsWith<IllegalArgumentException> {
                SpatialAnnotation.startTracking(session, options)
            }
        }

    @OptIn(ExperimentalSpatialAnnotationsApi::class)
    @Test
    fun setMaxSpatialAnnotationCount_atCapacity_throwsIllegalArgumentException() =
        runTest(testDispatcher) {
            configureQuadTracking()
            val id1 = SpatialAnnotationId.fromString("quad-1")
            val id2 = SpatialAnnotationId.fromString("quad-2")
            val extraOptions = buildOptions(SpatialAnnotationId.fromString("quad-3"))
            underTest.setMaxSpatialAnnotationCount(2)
            check(
                SpatialAnnotation.startTracking(session, buildOptions(id1, id2))
                    is SpatialAnnotationTrackingSuccess
            )

            assertFailsWith<IllegalArgumentException> {
                SpatialAnnotation.startTracking(session, extraOptions)
            }
        }

    @OptIn(ExperimentalSpatialAnnotationsApi::class)
    @Test
    fun setMaxSpatialAnnotationCount_afterStopTracking_freesCapacity() =
        runTest(testDispatcher) {
            configureQuadTracking()
            val id1 = SpatialAnnotationId.fromString("quad-1")
            val id2 = SpatialAnnotationId.fromString("quad-2")
            val extraOptions = buildOptions(SpatialAnnotationId.fromString("quad-3"))
            underTest.setMaxSpatialAnnotationCount(2)
            check(
                SpatialAnnotation.startTracking(session, buildOptions(id1, id2))
                    is SpatialAnnotationTrackingSuccess
            )
            SpatialAnnotation.stopTracking(session, listOf(id1))

            val result = SpatialAnnotation.startTracking(session, extraOptions)

            assertThat(result).isInstanceOf<SpatialAnnotationTrackingSuccess>()
        }

    @OptIn(ExperimentalSpatialAnnotationsApi::class)
    @Test
    fun setMaxSpatialAnnotationCount_beforeSessionCreate_propagatesToSession() =
        runTest(testDispatcher) {
            val ruleBeforeSession = ArCoreTestRule()
            ruleBeforeSession.setMaxSpatialAnnotationCount(4)
            FakePerceptionRuntimeFactory.arCoreTestRule = ruleBeforeSession
            val newActivity =
                Robolectric.buildActivity(ComponentActivity::class.java)
                    .create()
                    .start()
                    .resume()
                    .get()

            val newSession =
                (Session.create(context = newActivity, coroutineContext = testDispatcher)
                        as SessionCreateSuccess)
                    .session

            assertThat(SpatialAnnotation.getMaxAnnotationCount(newSession)).isEqualTo(4)
        }

    @OptIn(ExperimentalSpatialAnnotationsApi::class, ExperimentalCoroutinesApi::class)
    @Test
    fun setStartSpatialAnnotationTrackingResult_partialFailure_tracksSucceededAndReportsFailedIds() =
        runTest(testDispatcher) {
            configureQuadTracking()
            val id1 = SpatialAnnotationId.fromString("quad-1")
            val id2 = SpatialAnnotationId.fromString("quad-2")
            val configuredFailure = SpatialAnnotationTrackingPartialFailure(listOf(id2))
            val options = buildOptions(id1, id2)
            underTest.setStartSpatialAnnotationTrackingResult(configuredFailure)
            var trackedIds = emptyList<SpatialAnnotationId>()
            val collectJob = launch {
                SpatialAnnotation.subscribe(session).collect { list ->
                    trackedIds = list.map { it.id }
                }
            }

            val result = SpatialAnnotation.startTracking(session, options)
            advanceUntilIdle()
            collectJob.cancel()

            assertThat(result).isEqualTo(configuredFailure)
            assertThat(trackedIds).containsExactly(id1)
        }

    @OptIn(ExperimentalSpatialAnnotationsApi::class, ExperimentalCoroutinesApi::class)
    @Test
    fun setStartSpatialAnnotationTrackingResult_fullFailure_tracksNothingAndReturnsFailure() =
        runTest(testDispatcher) {
            configureQuadTracking()
            val id1 = SpatialAnnotationId.fromString("quad-1")
            val id2 = SpatialAnnotationId.fromString("quad-2")
            val options = buildOptions(id1, id2)
            underTest.setStartSpatialAnnotationTrackingResult(SpatialAnnotationTrackingFailure())
            var trackedIds = emptyList<SpatialAnnotationId>()
            val collectJob = launch {
                SpatialAnnotation.subscribe(session).collect { list ->
                    trackedIds = list.map { it.id }
                }
            }

            val result = SpatialAnnotation.startTracking(session, options)
            advanceUntilIdle()
            collectJob.cancel()

            assertThat(result).isInstanceOf<SpatialAnnotationTrackingFailure>()
            assertThat(trackedIds).isEmpty()
        }

    @OptIn(ExperimentalSpatialAnnotationsApi::class)
    @Test
    fun setStartSpatialAnnotationTrackingResult_runtimeFailure_returnsRuntimeFailure() =
        runTest(testDispatcher) {
            configureQuadTracking()
            val options = buildOptions(SpatialAnnotationId.fromString("quad-1"))
            underTest.setStartSpatialAnnotationTrackingResult(
                SpatialAnnotationTrackingRuntimeFailure()
            )

            val result = SpatialAnnotation.startTracking(session, options)

            assertThat(result).isInstanceOf<SpatialAnnotationTrackingRuntimeFailure>()
        }

    @OptIn(ExperimentalSpatialAnnotationsApi::class)
    @Test
    fun setStartSpatialAnnotationTrackingResult_resetToSuccessAfterFailure_returnsSuccess() =
        runTest(testDispatcher) {
            configureQuadTracking()
            val options = buildOptions(SpatialAnnotationId.fromString("quad-1"))
            underTest.setStartSpatialAnnotationTrackingResult(
                SpatialAnnotationTrackingRuntimeFailure()
            )
            check(
                SpatialAnnotation.startTracking(session, options)
                    is SpatialAnnotationTrackingRuntimeFailure
            )

            underTest.setStartSpatialAnnotationTrackingResult(SpatialAnnotationTrackingSuccess())
            val result = SpatialAnnotation.startTracking(session, options)

            assertThat(result).isInstanceOf<SpatialAnnotationTrackingSuccess>()
        }

    @OptIn(ExperimentalSpatialAnnotationsApi::class)
    @Test
    fun setStartSpatialAnnotationTrackingResult_resetToSuccessAfterFullFailure_returnsSuccess() =
        runTest(testDispatcher) {
            configureQuadTracking()
            val options = buildOptions(SpatialAnnotationId.fromString("quad-1"))
            underTest.setStartSpatialAnnotationTrackingResult(SpatialAnnotationTrackingFailure())
            check(
                SpatialAnnotation.startTracking(session, options)
                    is SpatialAnnotationTrackingFailure
            )

            underTest.setStartSpatialAnnotationTrackingResult(SpatialAnnotationTrackingSuccess())
            val result = SpatialAnnotation.startTracking(session, options)

            assertThat(result).isInstanceOf<SpatialAnnotationTrackingSuccess>()
        }

    @OptIn(ExperimentalSpatialAnnotationsApi::class)
    @Test
    fun setStartSpatialAnnotationTrackingResult_beforeSessionCreate_propagatesToSession() =
        runTest(testDispatcher) {
            val options = buildOptions(SpatialAnnotationId.fromString("quad-1"))
            val ruleBeforeSession = ArCoreTestRule()
            ruleBeforeSession.setStartSpatialAnnotationTrackingResult(
                SpatialAnnotationTrackingRuntimeFailure()
            )
            FakePerceptionRuntimeFactory.arCoreTestRule = ruleBeforeSession
            val newActivity =
                Robolectric.buildActivity(ComponentActivity::class.java)
                    .create()
                    .start()
                    .resume()
                    .get()
            val newSession =
                (Session.create(context = newActivity, coroutineContext = testDispatcher)
                        as SessionCreateSuccess)
                    .session
            newSession.configure(
                Config.Builder()
                    .setSpatialAnnotationTracking(SpatialAnnotationTrackingMode.QUAD)
                    .build()
            )

            val result = SpatialAnnotation.startTracking(newSession, options)

            assertThat(result).isInstanceOf<SpatialAnnotationTrackingRuntimeFailure>()
        }

    @OptIn(ExperimentalSpatialAnnotationsApi::class)
    private fun configureQuadTracking() {
        session.configure(
            Config.Builder()
                .setSpatialAnnotationTracking(SpatialAnnotationTrackingMode.QUAD)
                .build()
        )
    }

    @OptIn(ExperimentalSpatialAnnotationsApi::class)
    private fun buildOptions(vararg ids: SpatialAnnotationId): SpatialAnnotationTrackingOptions {
        val quad =
            Quad.fromCorners(
                Vector2(-1f, 1f),
                Vector2(1f, 1f),
                Vector2(1f, -1f),
                Vector2(-1f, -1f),
            )
        return SpatialAnnotationTrackingOptions.Builder(
                ByteBuffer.allocateDirect(400),
                IntSize2d(10, 10),
                1000L,
                SpatialAnnotationQuadAlignment.OBJECT,
            )
            .setRowStride(40)
            .setFormat(SpatialAnnotationImageFormat.RGBA)
            .setQuads(ids.associateWith { quad })
            .build()
    }
}
