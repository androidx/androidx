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

@file:OptIn(ExperimentalSpatialAnnotationsApi::class)

package androidx.xr.arcore

import androidx.activity.ComponentActivity
import androidx.kruth.assertThat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.xr.arcore.runtime.SpatialAnnotationId as RuntimeSpatialAnnotationId
import androidx.xr.arcore.runtime.SpatialAnnotationTrackingFailure as RuntimeSpatialAnnotationTrackingFailure
import androidx.xr.arcore.runtime.SpatialAnnotationTrackingRuntimeFailure as RuntimeSpatialAnnotationTrackingRuntimeFailure
import androidx.xr.arcore.runtime.SpatialAnnotationTrackingSuccess as RuntimeSpatialAnnotationTrackingSuccess
import androidx.xr.arcore.testing.ArCoreTestRule
import androidx.xr.arcore.testing.TestSpatialAnnotation
import androidx.xr.runtime.Config
import androidx.xr.runtime.ExperimentalSpatialAnnotationsApi
import androidx.xr.runtime.Session
import androidx.xr.runtime.SessionCreateSuccess
import androidx.xr.runtime.SpatialAnnotationTrackingMode
import androidx.xr.runtime.manifest.SCENE_UNDERSTANDING_FINE
import androidx.xr.runtime.math.IntSize2d
import androidx.xr.runtime.math.Pose
import androidx.xr.runtime.math.Quad
import androidx.xr.runtime.math.Quaternion
import androidx.xr.runtime.math.Vector2
import androidx.xr.runtime.math.Vector3
import java.nio.ByteBuffer
import kotlin.test.assertFailsWith
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController

@RunWith(AndroidJUnit4::class)
@OptIn(ExperimentalCoroutinesApi::class)
// TODO(b/554174620) - Gate methods like subscribe if startTracking has not been called.
class SpatialAnnotationTest {

    @Rule @JvmField val arCoreTestRule = ArCoreTestRule()

    private lateinit var activityController: ActivityController<ComponentActivity>
    private lateinit var activity: ComponentActivity
    private lateinit var testDispatcher: TestDispatcher
    private lateinit var testScope: TestScope
    private lateinit var session: Session

    private val TEST_ANNOTATION_ID = SpatialAnnotationId.fromString("test_annotation")

    @Before
    fun setUp(): Unit = runBlocking {
        testDispatcher = StandardTestDispatcher()
        testScope = TestScope(testDispatcher)
        activityController = Robolectric.buildActivity(ComponentActivity::class.java)
        activity = activityController.get()

        shadowOf(activity.application).grantPermissions(SCENE_UNDERSTANDING_FINE)

        activityController.create().start().resume()

        session =
            (Session.create(
                    context = activity,
                    coroutineContext = testDispatcher,
                    lifecycleOwner = activity,
                ) as SessionCreateSuccess)
                .session
        session.configure(
            Config.Builder()
                .setSpatialAnnotationTracking(SpatialAnnotationTrackingMode.QUAD)
                .build()
        )
    }

    @Test
    fun subscribe_collectReturnsSpatialAnnotation() =
        runTest(testDispatcher) {
            activityController.resume()
            val testAnnotation = TestSpatialAnnotation(TEST_ANNOTATION_ID)
            arCoreTestRule.addTrackables(testAnnotation)
            advanceUntilIdle()

            var underTest = emptyList<SpatialAnnotation>()
            testScope.launch() {
                SpatialAnnotation.subscribe(session).collect { underTest = it.toList() }
            }
            advanceUntilIdle()

            assertThat(underTest.size).isEqualTo(1)
            assertThat(underTest.single().id).isEqualTo(TEST_ANNOTATION_ID)
        }

    @Test
    fun subscribe_trackingDisabled_throwsIllegalStateException() {
        session.configure(
            Config.Builder()
                .setSpatialAnnotationTracking(SpatialAnnotationTrackingMode.DISABLED)
                .build()
        )
        assertFailsWith<IllegalStateException> { SpatialAnnotation.subscribe(session) }
    }

    @Test
    fun update_trackingStateMatchesTestAnnotationVisibility() =
        runTest(testDispatcher) {
            activityController.resume()
            val testAnnotation = TestSpatialAnnotation(TEST_ANNOTATION_ID)
            arCoreTestRule.addTrackables(testAnnotation)
            advanceUntilIdle()

            var underTest = emptyList<SpatialAnnotation>()
            testScope.launch() {
                SpatialAnnotation.subscribe(session).collect { underTest = it.toList() }
            }
            advanceUntilIdle()

            assertThat(underTest.single().state.value.trackingState)
                .isEqualTo(TrackingState.TRACKING)

            testAnnotation.isVisible = false
            advanceUntilIdle()

            assertThat(underTest.single().state.value.trackingState).isEqualTo(TrackingState.PAUSED)
        }

    @Test
    fun update_trackingDisabled_trackingStops() =
        runTest(testDispatcher) {
            val testAnnotation = TestSpatialAnnotation(TEST_ANNOTATION_ID)
            arCoreTestRule.addTrackables(testAnnotation)

            var underTest = emptyList<SpatialAnnotation>()
            testScope.launch() {
                SpatialAnnotation.subscribe(session).collect { underTest = it.toList() }
            }
            // Gather the spatial annotations.
            advanceUntilIdle()

            assertThat(underTest).isNotEmpty()

            session.configure(
                Config.Builder()
                    .setSpatialAnnotationTracking(SpatialAnnotationTrackingMode.DISABLED)
                    .build()
            )
            // Propagate the effects of configure().
            advanceUntilIdle()

            assertThat(underTest.single().state.value.trackingState)
                .isEqualTo(TrackingState.STOPPED)
        }

    @Test
    fun update_poseMatchesTestAnnotationPose() =
        runTest(testDispatcher) {
            activityController.resume()
            val testAnnotation = TestSpatialAnnotation(TEST_ANNOTATION_ID)
            arCoreTestRule.addTrackables(testAnnotation)
            advanceUntilIdle()

            var underTest = emptyList<SpatialAnnotation>()
            testScope.launch() {
                SpatialAnnotation.subscribe(session).collect { underTest = it.toList() }
            }
            advanceUntilIdle()

            assertThat(underTest.single().state.value.pose).isEqualTo(Pose())

            val newPose = Pose(Vector3(1.0f, 2.0f, 3.0f), Quaternion(1.0f, 2.0f, 3.0f, 4.0f))
            testAnnotation.pose = newPose
            advanceUntilIdle()

            assertThat(underTest.single().state.value.pose).isEqualTo(newPose)
        }

    @Test
    fun update_upperLeftMatchesTestAnnotationUpperLeft() =
        runTest(testDispatcher) {
            activityController.resume()
            val testAnnotation = TestSpatialAnnotation(TEST_ANNOTATION_ID)
            arCoreTestRule.addTrackables(testAnnotation)
            advanceUntilIdle()

            var underTest = emptyList<SpatialAnnotation>()
            testScope.launch() {
                SpatialAnnotation.subscribe(session).collect { underTest = it.toList() }
            }
            advanceUntilIdle()

            assertThat(underTest.single().state.value.quad!!.upperLeft)
                .isEqualTo(testAnnotation.quad!!.upperLeft)

            val newCorner = Vector2(-2.5f, 2.5f)
            testAnnotation.quad =
                Quad.fromCorners(
                    newCorner,
                    testAnnotation.quad!!.upperRight,
                    testAnnotation.quad!!.lowerRight,
                    testAnnotation.quad!!.lowerLeft,
                )
            advanceUntilIdle()
            assertThat(underTest.single().state.value.quad!!.upperLeft).isEqualTo(newCorner)
        }

    @Test
    fun update_upperRightMatchesTestAnnotationUpperRight() =
        runTest(testDispatcher) {
            activityController.resume()
            val testAnnotation = TestSpatialAnnotation(TEST_ANNOTATION_ID)
            arCoreTestRule.addTrackables(testAnnotation)
            advanceUntilIdle()

            var underTest = emptyList<SpatialAnnotation>()
            testScope.launch() {
                SpatialAnnotation.subscribe(session).collect { underTest = it.toList() }
            }
            advanceUntilIdle()

            assertThat(underTest.single().state.value.quad!!.upperRight)
                .isEqualTo(testAnnotation.quad!!.upperRight)

            val newCorner = Vector2(2.5f, 2.5f)
            testAnnotation.quad =
                Quad.fromCorners(
                    testAnnotation.quad!!.upperLeft,
                    newCorner,
                    testAnnotation.quad!!.lowerRight,
                    testAnnotation.quad!!.lowerLeft,
                )
            advanceUntilIdle()
            assertThat(underTest.single().state.value.quad!!.upperRight).isEqualTo(newCorner)
        }

    @Test
    fun update_lowerRightMatchesTestAnnotationLowerRight() =
        runTest(testDispatcher) {
            activityController.resume()
            val testAnnotation = TestSpatialAnnotation(TEST_ANNOTATION_ID)
            arCoreTestRule.addTrackables(testAnnotation)
            advanceUntilIdle()

            var underTest = emptyList<SpatialAnnotation>()
            testScope.launch() {
                SpatialAnnotation.subscribe(session).collect { underTest = it.toList() }
            }
            advanceUntilIdle()

            assertThat(underTest.single().state.value.quad!!.lowerRight)
                .isEqualTo(testAnnotation.quad!!.lowerRight)

            val newCorner = Vector2(2.5f, -2.5f)
            testAnnotation.quad =
                Quad.fromCorners(
                    testAnnotation.quad!!.upperLeft,
                    testAnnotation.quad!!.upperRight,
                    newCorner,
                    testAnnotation.quad!!.lowerLeft,
                )
            advanceUntilIdle()
            assertThat(underTest.single().state.value.quad!!.lowerRight).isEqualTo(newCorner)
        }

    @Test
    fun update_lowerLeftMatchesTestAnnotationLowerLeft() =
        runTest(testDispatcher) {
            activityController.resume()
            val testAnnotation = TestSpatialAnnotation(TEST_ANNOTATION_ID)
            arCoreTestRule.addTrackables(testAnnotation)
            advanceUntilIdle()

            var underTest = emptyList<SpatialAnnotation>()
            testScope.launch() {
                SpatialAnnotation.subscribe(session).collect { underTest = it.toList() }
            }
            advanceUntilIdle()

            assertThat(underTest.single().state.value.quad!!.lowerLeft)
                .isEqualTo(testAnnotation.quad!!.lowerLeft)

            val newCorner = Vector2(-2.5f, -2.5f)
            testAnnotation.quad =
                Quad.fromCorners(
                    testAnnotation.quad!!.upperLeft,
                    testAnnotation.quad!!.upperRight,
                    testAnnotation.quad!!.lowerRight,
                    newCorner,
                )
            advanceUntilIdle()
            assertThat(underTest.single().state.value.quad!!.lowerLeft).isEqualTo(newCorner)
        }

    @Test
    fun builder_constructsValidOptionsCorrectly() =
        runTest(testDispatcher) {
            val fakeBuffer = ByteBuffer.allocateDirect(1226880)
            val quadMap =
                mapOf(
                    SpatialAnnotationId.fromString("teapot") to
                        Quad.fromCorners(
                            Vector2(0f, 0f),
                            Vector2(0f, 0f),
                            Vector2(0f, 0f),
                            Vector2(0f, 0f),
                        )
                )

            val options =
                SpatialAnnotationTrackingOptions.Builder(
                        fakeBuffer,
                        IntSize2d(640, 480),
                        123456789L,
                        SpatialAnnotationQuadAlignment.OBJECT,
                    )
                    .setRowStride(2560)
                    .setFormat(SpatialAnnotationImageFormat.GRAYSCALE)
                    .setQuads(quadMap)
                    .build()

            assertThat(options.imageBuffer).isEqualTo(fakeBuffer)
            assertThat(options.imageSize.width).isEqualTo(640)
            assertThat(options.format).isEqualTo(SpatialAnnotationImageFormat.GRAYSCALE)
            assertThat(options.alignment).isEqualTo(SpatialAnnotationQuadAlignment.OBJECT)
            assertThat(options.quads.keys.single())
                .isEqualTo(SpatialAnnotationId.fromString("teapot"))
        }

    @Test
    fun startTracking_withSurfaceAlignment_exposesSurfaceQuadAlignment() =
        runTest(testDispatcher) {
            activityController.resume()
            val id = SpatialAnnotationId.fromString("surface_annotation")
            val options =
                SpatialAnnotationTrackingOptions.Builder(
                        ByteBuffer.allocateDirect(400),
                        IntSize2d(10, 10),
                        1000L,
                        SpatialAnnotationQuadAlignment.SURFACE,
                    )
                    .setQuads(
                        mapOf(
                            id to
                                Quad.fromCorners(
                                    Vector2(-1f, 1f),
                                    Vector2(1f, 1f),
                                    Vector2(1f, -1f),
                                    Vector2(-1f, -1f),
                                )
                        )
                    )
                    .build()
            var underTest = emptyList<SpatialAnnotation>()
            testScope.launch {
                SpatialAnnotation.subscribe(session).collect { underTest = it.toList() }
            }

            SpatialAnnotation.startTracking(session, options)
            advanceUntilIdle()

            assertThat(underTest.single().quadAlignment)
                .isEqualTo(SpatialAnnotationQuadAlignment.SURFACE)
        }

    @Test
    fun surfaceQuadAlignment_toString_returnsSurface() {
        val alignment = SpatialAnnotationQuadAlignment.SURFACE

        val result = alignment.toString()

        assertThat(result).isEqualTo("SURFACE")
    }

    @Test
    fun builder_nonDirectBuffer_throwsIllegalArgumentException() {
        val heapBuffer = ByteBuffer.allocate(100)
        val quadMap =
            mapOf(
                SpatialAnnotationId.fromString("teapot") to
                    Quad.fromCorners(
                        Vector2(0f, 0f),
                        Vector2(0f, 0f),
                        Vector2(0f, 0f),
                        Vector2(0f, 0f),
                    )
            )
        val builder =
            SpatialAnnotationTrackingOptions.Builder(
                    heapBuffer,
                    IntSize2d(10, 10),
                    1000L,
                    SpatialAnnotationQuadAlignment.SCREEN,
                )
                .setQuads(quadMap)

        val exception = assertFailsWith<IllegalArgumentException> { builder.build() }

        assertThat(exception).hasMessageThat().contains("imageBuffer must be a direct ByteBuffer")
    }

    @Test
    fun builder_bufferNonZeroPosition_throwsIllegalArgumentException() {
        val directBuffer = ByteBuffer.allocateDirect(400)
        directBuffer.position(10)
        val quadMap =
            mapOf(
                SpatialAnnotationId.fromString("teapot") to
                    Quad.fromCorners(
                        Vector2(0f, 0f),
                        Vector2(0f, 0f),
                        Vector2(0f, 0f),
                        Vector2(0f, 0f),
                    )
            )
        val builder =
            SpatialAnnotationTrackingOptions.Builder(
                    directBuffer,
                    IntSize2d(10, 10),
                    1000L,
                    SpatialAnnotationQuadAlignment.SCREEN,
                )
                .setQuads(quadMap)

        val exception = assertFailsWith<IllegalArgumentException> { builder.build() }

        assertThat(exception).hasMessageThat().contains("imageBuffer position must be 0")
    }

    @Test
    fun builder_emptyQuads_throwsIllegalArgumentException() {
        val directBuffer = ByteBuffer.allocateDirect(400)
        val builder =
            SpatialAnnotationTrackingOptions.Builder(
                directBuffer,
                IntSize2d(10, 10),
                1000L,
                SpatialAnnotationQuadAlignment.SCREEN,
            )

        assertFailsWith<IllegalArgumentException> { builder.build() }
    }

    @Test
    fun builder_nonPositiveWidth_throwsIllegalArgumentException() {
        val directBuffer = ByteBuffer.allocateDirect(400)
        val quadMap =
            mapOf(
                SpatialAnnotationId.fromString("teapot") to
                    Quad.fromCorners(
                        Vector2(0f, 0f),
                        Vector2(0f, 0f),
                        Vector2(0f, 0f),
                        Vector2(0f, 0f),
                    )
            )
        val builder =
            SpatialAnnotationTrackingOptions.Builder(
                    directBuffer,
                    IntSize2d(0, 10),
                    1000L,
                    SpatialAnnotationQuadAlignment.SCREEN,
                )
                .setQuads(quadMap)

        assertFailsWith<IllegalArgumentException> { builder.build() }
    }

    @Test
    fun builder_nonPositiveHeight_throwsIllegalArgumentException() {
        val directBuffer = ByteBuffer.allocateDirect(400)
        val quadMap =
            mapOf(
                SpatialAnnotationId.fromString("teapot") to
                    Quad.fromCorners(
                        Vector2(0f, 0f),
                        Vector2(0f, 0f),
                        Vector2(0f, 0f),
                        Vector2(0f, 0f),
                    )
            )
        val builder =
            SpatialAnnotationTrackingOptions.Builder(
                    directBuffer,
                    IntSize2d(10, 0),
                    1000L,
                    SpatialAnnotationQuadAlignment.SCREEN,
                )
                .setQuads(quadMap)

        assertFailsWith<IllegalArgumentException> { builder.build() }
    }

    @Test
    fun builder_negativeTimestamp_throwsIllegalArgumentException() {
        val directBuffer = ByteBuffer.allocateDirect(400)
        val quadMap =
            mapOf(
                SpatialAnnotationId.fromString("teapot") to
                    Quad.fromCorners(
                        Vector2(0f, 0f),
                        Vector2(0f, 0f),
                        Vector2(0f, 0f),
                        Vector2(0f, 0f),
                    )
            )
        val builder =
            SpatialAnnotationTrackingOptions.Builder(
                    directBuffer,
                    IntSize2d(10, 10),
                    -1L,
                    SpatialAnnotationQuadAlignment.SCREEN,
                )
                .setQuads(quadMap)

        assertFailsWith<IllegalArgumentException> { builder.build() }
    }

    @Test
    fun builder_explicitRowStrideTooSmall_throwsIllegalArgumentException() {
        val directBuffer = ByteBuffer.allocateDirect(400)
        val quadMap =
            mapOf(
                SpatialAnnotationId.fromString("teapot") to
                    Quad.fromCorners(
                        Vector2(0f, 0f),
                        Vector2(0f, 0f),
                        Vector2(0f, 0f),
                        Vector2(0f, 0f),
                    )
            )
        val builder =
            SpatialAnnotationTrackingOptions.Builder(
                    directBuffer,
                    IntSize2d(10, 10),
                    1000L,
                    SpatialAnnotationQuadAlignment.SCREEN,
                )
                .setFormat(SpatialAnnotationImageFormat.RGBA)
                .setRowStride(39)
                .setQuads(quadMap)

        assertFailsWith<IllegalArgumentException> { builder.build() }
    }

    @Test
    fun builder_minBufferSizeIntOverflow_throwsIllegalArgumentException() {
        val smallBuffer = ByteBuffer.allocateDirect(16)
        val quadMap =
            mapOf(
                SpatialAnnotationId.fromString("teapot") to
                    Quad.fromCorners(
                        Vector2(0f, 0f),
                        Vector2(0f, 0f),
                        Vector2(0f, 0f),
                        Vector2(0f, 0f),
                    )
            )
        val builder =
            SpatialAnnotationTrackingOptions.Builder(
                    smallBuffer,
                    IntSize2d(65_536, 65_536),
                    1000L,
                    SpatialAnnotationQuadAlignment.SCREEN,
                )
                .setFormat(SpatialAnnotationImageFormat.GRAYSCALE)
                .setQuads(quadMap)

        assertFailsWith<IllegalArgumentException> { builder.build() }
    }

    @Test
    fun builder_computedRowStrideIntOverflow_throwsIllegalArgumentException() {
        val smallBuffer = ByteBuffer.allocateDirect(16)
        val quadMap =
            mapOf(
                SpatialAnnotationId.fromString("teapot") to
                    Quad.fromCorners(
                        Vector2(0f, 0f),
                        Vector2(0f, 0f),
                        Vector2(0f, 0f),
                        Vector2(0f, 0f),
                    )
            )
        val builder =
            SpatialAnnotationTrackingOptions.Builder(
                    smallBuffer,
                    IntSize2d(Int.MAX_VALUE / 2, 1),
                    1000L,
                    SpatialAnnotationQuadAlignment.SCREEN,
                )
                .setFormat(SpatialAnnotationImageFormat.RGBA)
                .setQuads(quadMap)

        assertFailsWith<IllegalArgumentException> { builder.build() }
    }

    @Test
    fun startTracking_addsSpatialAnnotationsToSession() =
        runTest(testDispatcher) {
            activityController.resume()
            val fakeBuffer = ByteBuffer.allocateDirect(400)
            val id = SpatialAnnotationId.fromString("test_annotation")
            val quad =
                Quad.fromCorners(
                    Vector2(-1f, 1f),
                    Vector2(1f, 1f),
                    Vector2(1f, -1f),
                    Vector2(-1f, -1f),
                )
            val options =
                SpatialAnnotationTrackingOptions.Builder(
                        fakeBuffer,
                        IntSize2d(10, 10),
                        1000L,
                        SpatialAnnotationQuadAlignment.OBJECT,
                    )
                    .setRowStride(40)
                    .setFormat(SpatialAnnotationImageFormat.RGBA)
                    .setQuads(mapOf(id to quad))
                    .build()

            SpatialAnnotation.startTracking(session, options)
            advanceUntilIdle()

            var underTest = emptyList<SpatialAnnotation>()
            testScope.launch() {
                SpatialAnnotation.subscribe(session).collect { underTest = it.toList() }
            }
            advanceUntilIdle()

            assertThat(underTest).hasSize(1)
            assertThat(underTest.single().id).isEqualTo(id)
        }

    @Test
    fun stopTracking_withEmptyList_throwsIllegalArgumentException() =
        runTest(testDispatcher) {
            assertFailsWith<IllegalArgumentException> {
                SpatialAnnotation.stopTracking(session, emptyList())
            }
        }

    @Test
    fun stopTrackingAllAnnotations_haltsAllTracking() =
        runTest(testDispatcher) {
            val testAnnotation1 = TestSpatialAnnotation(TEST_ANNOTATION_ID)
            val testAnnotation2 = TestSpatialAnnotation(SpatialAnnotationId.fromString("box-2"))
            arCoreTestRule.addTrackables(testAnnotation1)
            arCoreTestRule.addTrackables(testAnnotation2)
            advanceUntilIdle()

            var underTest = emptyList<SpatialAnnotation>()
            testScope.launch() {
                SpatialAnnotation.subscribe(session).collect { underTest = it.toList() }
            }
            advanceUntilIdle()

            SpatialAnnotation.stopTrackingAllAnnotations(session)
            advanceUntilIdle()

            assertThat(
                    underTest
                        .first { it.id == SpatialAnnotationId.fromString("box-2") }
                        .state
                        .value
                        .trackingState
                )
                .isEqualTo(TrackingState.STOPPED)
            assertThat(underTest.first { it.id == TEST_ANNOTATION_ID }.state.value.trackingState)
                .isEqualTo(TrackingState.STOPPED)
        }

    @Test
    fun stopTracking_haltsSpecificAnnotationTracking() =
        runTest(testDispatcher) {
            val testAnnotation1 = TestSpatialAnnotation(TEST_ANNOTATION_ID)
            val testAnnotation2 = TestSpatialAnnotation(SpatialAnnotationId.fromString("box-2"))
            arCoreTestRule.addTrackables(testAnnotation1)
            arCoreTestRule.addTrackables(testAnnotation2)
            advanceUntilIdle()

            var underTest = emptyList<SpatialAnnotation>()
            testScope.launch() {
                SpatialAnnotation.subscribe(session).collect { underTest = it.toList() }
            }
            advanceUntilIdle()
            SpatialAnnotation.stopTracking(session, listOf(SpatialAnnotationId.fromString("box-2")))
            advanceUntilIdle()

            assertThat(
                    underTest
                        .first { it.id == SpatialAnnotationId.fromString("box-2") }
                        .state
                        .value
                        .trackingState
                )
                .isEqualTo(TrackingState.STOPPED)
            assertThat(underTest.first { it.id == TEST_ANNOTATION_ID }.state.value.trackingState)
                .isEqualTo(TrackingState.TRACKING)
        }

    @Test
    fun getMaxAnnotationCount_returnsRuntimeMaxCount() {
        assertThat(SpatialAnnotation.getMaxAnnotationCount(session)).isEqualTo(10)
    }

    @Test
    fun getMaxAnnotationCount_trackingDisabled_returnsRuntimeMaxCount() {
        session.configure(
            Config.Builder()
                .setSpatialAnnotationTracking(SpatialAnnotationTrackingMode.DISABLED)
                .build()
        )

        val maxCount = SpatialAnnotation.getMaxAnnotationCount(session)

        assertThat(maxCount).isEqualTo(10)
    }

    @Test
    fun getMaxAnnotationCount_destroyedSession_throwsIllegalStateException() {
        activityController.pause().stop().destroy()

        assertFailsWith<IllegalStateException> { SpatialAnnotation.getMaxAnnotationCount(session) }
    }

    @Test
    fun startTracking_returnsSuccess() =
        runTest(testDispatcher) {
            val id = SpatialAnnotationId.fromString("quad-1")

            val result = SpatialAnnotation.startTracking(session, buildOptions(id))

            assertThat(result).isInstanceOf<SpatialAnnotationTrackingSuccess>()
        }

    @Test
    fun startTracking_trackingDisabled_throwsIllegalStateException() =
        runTest(testDispatcher) {
            session.configure(
                Config.Builder()
                    .setSpatialAnnotationTracking(SpatialAnnotationTrackingMode.DISABLED)
                    .build()
            )
            val options = buildOptions(TEST_ANNOTATION_ID)

            assertFailsWith<IllegalStateException> {
                SpatialAnnotation.startTracking(session, options)
            }
        }

    @Test
    fun startTracking_destroyedSession_throwsIllegalStateException() =
        runTest(testDispatcher) {
            val options = buildOptions(TEST_ANNOTATION_ID)
            activityController.pause().stop().destroy()

            assertFailsWith<IllegalStateException> {
                SpatialAnnotation.startTracking(session, options)
            }
        }

    @Test
    fun startTracking_exceedsMaxAnnotationCount_throwsIllegalArgumentException() =
        runTest(testDispatcher) {
            val maxCount = SpatialAnnotation.getMaxAnnotationCount(session)
            val ids = (1..maxCount).map { SpatialAnnotationId.fromString("quad-$it") }
            val extraOptions = buildOptions(SpatialAnnotationId.fromString("quad-extra"))
            check(
                SpatialAnnotation.startTracking(session, buildOptions(*ids.toTypedArray()))
                    is SpatialAnnotationTrackingSuccess
            )

            assertFailsWith<IllegalArgumentException> {
                SpatialAnnotation.startTracking(session, extraOptions)
            }
        }

    @Test
    fun startTracking_afterStopTrackingAtCapacity_returnsSuccess() =
        runTest(testDispatcher) {
            val maxCount = SpatialAnnotation.getMaxAnnotationCount(session)
            val ids = (1..maxCount).map { SpatialAnnotationId.fromString("quad-$it") }
            val extraOptions = buildOptions(SpatialAnnotationId.fromString("quad-extra"))
            check(
                SpatialAnnotation.startTracking(session, buildOptions(*ids.toTypedArray()))
                    is SpatialAnnotationTrackingSuccess
            )
            SpatialAnnotation.stopTracking(session, listOf(ids.first()))

            val result = SpatialAnnotation.startTracking(session, extraOptions)

            assertThat(result).isInstanceOf<SpatialAnnotationTrackingSuccess>()
        }

    @Test
    fun trackingPartialFailure_emptyFailedIds_throwsIllegalArgumentException() {
        assertFailsWith<IllegalArgumentException> {
            SpatialAnnotationTrackingPartialFailure(emptyList())
        }
    }

    @Test
    fun trackingPartialFailure_defensivelyCopiesFailedIds() {
        val id1 = SpatialAnnotationId.fromString("quad-1")
        val id2 = SpatialAnnotationId.fromString("quad-2")
        val mutableIds = mutableListOf(id1, id2)

        val failure = SpatialAnnotationTrackingPartialFailure(mutableIds)
        mutableIds.clear()

        assertThat(failure.failedIds).containsExactly(id1, id2).inOrder()
    }

    @Test
    fun trackingPartialFailure_equalsAndHashCode_dependOnFailedIds() {
        val id1 = SpatialAnnotationId.fromString("quad-1")
        val id2 = SpatialAnnotationId.fromString("quad-2")
        val first = SpatialAnnotationTrackingPartialFailure(listOf(id1, id2))
        val equal = SpatialAnnotationTrackingPartialFailure(listOf(id1, id2))
        val different = SpatialAnnotationTrackingPartialFailure(listOf(id1))

        assertThat(first).isEqualTo(equal)
        assertThat(first.hashCode()).isEqualTo(equal.hashCode())
        assertThat(first).isNotEqualTo(different)
    }

    @Test
    fun trackingPartialFailure_toString_containsClassNameAndFailedIds() {
        val id1 = SpatialAnnotationId.fromString("quad-1")
        val failure = SpatialAnnotationTrackingPartialFailure(listOf(id1))

        val result = failure.toString()

        assertThat(result).contains("SpatialAnnotationTrackingPartialFailure")
        assertThat(result).contains("quad-1")
    }

    @Test
    fun toSpatialAnnotationTrackingResult_success_returnsSuccess() {
        val runtimeResult = RuntimeSpatialAnnotationTrackingSuccess()

        val result = runtimeResult.toSpatialAnnotationTrackingResult(requestedCount = 2)

        assertThat(result).isInstanceOf<SpatialAnnotationTrackingSuccess>()
    }

    @Test
    fun toSpatialAnnotationTrackingResult_partialFailure_mapsFailedIds() {
        val runtimeResult =
            RuntimeSpatialAnnotationTrackingFailure(
                listOf(RuntimeSpatialAnnotationId.fromString("quad-2"))
            )

        val result = runtimeResult.toSpatialAnnotationTrackingResult(requestedCount = 2)

        assertThat(result)
            .isEqualTo(
                SpatialAnnotationTrackingPartialFailure(
                    listOf(SpatialAnnotationId.fromString("quad-2"))
                )
            )
    }

    @Test
    fun toSpatialAnnotationTrackingResult_allFailed_returnsFailure() {
        val runtimeResult =
            RuntimeSpatialAnnotationTrackingFailure(
                listOf(
                    RuntimeSpatialAnnotationId.fromString("quad-1"),
                    RuntimeSpatialAnnotationId.fromString("quad-2"),
                )
            )

        val result = runtimeResult.toSpatialAnnotationTrackingResult(requestedCount = 2)

        assertThat(result).isInstanceOf<SpatialAnnotationTrackingFailure>()
    }

    @Test
    fun toSpatialAnnotationTrackingResult_runtimeFailure_returnsRuntimeFailure() {
        val runtimeResult = RuntimeSpatialAnnotationTrackingRuntimeFailure()

        val result = runtimeResult.toSpatialAnnotationTrackingResult(requestedCount = 2)

        assertThat(result).isInstanceOf<SpatialAnnotationTrackingRuntimeFailure>()
    }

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
