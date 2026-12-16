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

@file:Suppress("DEPRECATION", "KotlinRunTestResultUnused")

package androidx.xr.scenecore

import android.net.Uri
import android.os.SystemClock
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.xr.arcore.runtime.Plane
import androidx.xr.arcore.runtime.TrackingState
import androidx.xr.runtime.Config
import androidx.xr.runtime.PlaneTrackingMode
import androidx.xr.runtime.Session
import androidx.xr.runtime.SessionCreateSuccess
import androidx.xr.runtime.manifest.SCENE_UNDERSTANDING_COARSE
import androidx.xr.runtime.math.FloatSize2d
import androidx.xr.runtime.math.FloatSize3d
import androidx.xr.runtime.math.IntSize2d
import androidx.xr.runtime.math.Pose
import androidx.xr.runtime.math.Quaternion
import androidx.xr.runtime.math.Ray
import androidx.xr.runtime.math.Vector3
import androidx.xr.runtime.testing.math.assertPose
import androidx.xr.scenecore.runtime.ActivitySpace as RtActivitySpace
import androidx.xr.scenecore.runtime.MoveEvent as RtMoveEvent
import androidx.xr.scenecore.runtime.SceneRuntime
import androidx.xr.scenecore.testing.FakeActivitySpace
import androidx.xr.scenecore.testing.FakeMovableComponent
import androidx.xr.scenecore.testing.FakeScenePose
import com.google.common.truth.Truth.assertThat
import com.google.common.util.concurrent.MoreExecutors.directExecutor
import java.util.concurrent.Executor
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.time.TestTimeSource
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.shadows.ShadowLooper

internal class FakeEntityMoveListener : EntityMoveListener {
    var onMoveStartedCount: Int = 0
        private set

    var onMoveUpdatedCount: Int = 0
        private set

    var onMoveEndedCount: Int = 0
        private set

    private var entity: Entity? = null
    private var initialInputRay: Ray? = null
    private var initialPose: Pose? = null
    private var initialScale: Float? = null
    private var initialParent: Entity? = null
    private var currentInputRay: Ray? = null
    private var currentPose: Pose? = null
    internal var currentScale: Float? = null
        private set

    private var finalInputRay: Ray? = null
    private var finalPose: Pose? = null
    internal var finalScale: Float? = null
        private set

    internal var updatedParent: Entity? = null
        private set

    fun stateMatchesEvent(entity: Entity, event: MoveEvent): Boolean {
        when (event.moveState) {
            MoveEvent.MOVE_STATE_START ->
                return this.entity == entity &&
                    initialInputRay == event.initialInputRay &&
                    initialPose == event.previousPose &&
                    initialScale == event.previousScale &&
                    initialParent == event.initialParent
            MoveEvent.MOVE_STATE_ONGOING ->
                return this.entity == entity &&
                    currentInputRay == event.currentInputRay &&
                    currentPose == event.currentPose &&
                    currentScale == event.currentScale
            MoveEvent.MOVE_STATE_END ->
                return this.entity == entity &&
                    finalInputRay == event.currentInputRay &&
                    finalPose == event.currentPose &&
                    finalScale == event.currentScale &&
                    updatedParent == event.updatedParent
        }
        return false
    }

    override fun onMoveStart(
        entity: Entity,
        initialInputRay: Ray,
        initialPose: Pose,
        initialScale: Float,
        initialParent: Entity,
    ) {
        onMoveStartedCount++

        this.entity = entity
        this.initialInputRay = initialInputRay
        this.initialPose = initialPose
        this.initialScale = initialScale
        this.initialParent = initialParent
    }

    override fun onMoveUpdate(
        entity: Entity,
        currentInputRay: Ray,
        currentPose: Pose,
        currentScale: Float,
    ) {
        onMoveUpdatedCount++

        this.currentInputRay = currentInputRay
        this.currentPose = currentPose
        this.currentScale = currentScale
    }

    override fun onMoveEnd(
        entity: Entity,
        finalInputRay: Ray,
        finalPose: Pose,
        finalScale: Float,
        updatedParent: Entity?,
    ) {
        onMoveEndedCount++

        this.finalInputRay = finalInputRay
        this.finalPose = finalPose
        this.finalScale = finalScale
        this.updatedParent = updatedParent
    }
}

@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [org.robolectric.annotation.Config.TARGET_SDK])
class MovableComponentTest {
    private lateinit var activityController: ActivityController<ComponentActivity>
    private lateinit var activity: ComponentActivity
    private lateinit var sceneRuntime: SceneRuntime
    private lateinit var session: Session
    // TODO: b/494308962 Remove references to arcore-testing Fakes
    @Suppress("DEPRECATION")
    private lateinit var mFakeRuntime: androidx.xr.arcore.testing.FakePerceptionRuntime
    @Suppress("DEPRECATION")
    private lateinit var mFakePerceptionManager: androidx.xr.arcore.testing.FakePerceptionManager
    private lateinit var fakeActivitySpace: RtActivitySpace
    private lateinit var testDispatcher: TestDispatcher
    private lateinit var timeSource: TestTimeSource
    private var mCurrentTimeMillis: Long = 1000000000L
    private var anchorSpaceToDispose: AnchorSpace? = null

    @Suppress("DEPRECATION")
    // TODO: b/494308962 Remove references to arcore-testing Fakes
    private fun createSession() {
        testDispatcher = StandardTestDispatcher()
        activityController = Robolectric.buildActivity(ComponentActivity::class.java)
        activity = activityController.get()

        val result = runBlocking { Session.create(activity, testDispatcher) }
        assertThat(result).isInstanceOf(SessionCreateSuccess::class.java)
        session = (result as SessionCreateSuccess).session
        shadowOf(activity.application).grantPermissions(SCENE_UNDERSTANDING_COARSE)
        session.configure(
            Config.Builder().setPlaneTracking(PlaneTrackingMode.HORIZONTAL_AND_VERTICAL).build()
        )
        mFakeRuntime =
            session.runtimes
                .filterIsInstance<androidx.xr.arcore.testing.FakePerceptionRuntime>()
                .first()
        mFakePerceptionManager = mFakeRuntime.perceptionManager
        sceneRuntime = session.sceneRuntime
        timeSource = mFakeRuntime.timeSource
        SystemClock.setCurrentTimeMillis(mCurrentTimeMillis)
    }

    @Suppress("DEPRECATION")
    // TODO: b/494308962 Remove references to arcore-testing Fakes
    private fun createCustomSession() {
        testDispatcher = StandardTestDispatcher()
        activityController = Robolectric.buildActivity(ComponentActivity::class.java)
        activity = activityController.get()

        val result = runBlocking { Session.create(activity, testDispatcher) }
        assertThat(result).isInstanceOf(SessionCreateSuccess::class.java)
        session = (result as SessionCreateSuccess).session
        shadowOf(activity.application).grantPermissions(SCENE_UNDERSTANDING_COARSE)
        session.configure(
            Config.Builder().setPlaneTracking(PlaneTrackingMode.HORIZONTAL_AND_VERTICAL).build()
        )
        sceneRuntime = session.sceneRuntime
        fakeActivitySpace = sceneRuntime.activitySpace
        mFakeRuntime =
            session.runtimes
                .filterIsInstance<androidx.xr.arcore.testing.FakePerceptionRuntime>()
                .first()
        mFakePerceptionManager = mFakeRuntime.perceptionManager
        timeSource = mFakeRuntime.timeSource
        SystemClock.setCurrentTimeMillis(mCurrentTimeMillis)
    }

    @Before
    fun setup() {
        // TODO: b/537470420 Remove once Anchors are properly detached in unit tests.
        androidx.xr.arcore.testing.FakeRuntimeAnchor.anchorsCreatedCount = 0
    }

    @After
    fun tearDown() {
        anchorSpaceToDispose?.disposeInternal()
        anchorSpaceToDispose = null
    }

    @Test
    fun addMovableComponent_addsRuntimeMovableComponent() {
        createCustomSession()
        val entity = Entity.create(session, "test")
        assertThat(entity).isNotNull()

        val moveListener = FakeEntityMoveListener()
        val movableComponent =
            MovableComponent.createCustomMovable(
                session = session,
                scaleInZ = false,
                directExecutor(),
                moveListener,
            )

        assertThat(entity.addComponent(movableComponent)).isTrue()
        assertThat(movableComponent.rtMovableComponent)
            .isInstanceOf(FakeMovableComponent::class.java)

        val rtMovableComponent = movableComponent.rtMovableComponent as FakeMovableComponent
        assertThat(rtMovableComponent.systemMovable).isFalse()
        assertThat(rtMovableComponent.scaleInZ).isFalse()
        assertThat(rtMovableComponent.userAnchorable).isFalse()
    }

    @Test
    fun addAutoMovableComponent_addsRuntimeMovableComponent() {
        createCustomSession()
        val entity = Entity.create(session, "test")
        assertThat(entity).isNotNull()

        val movableComponent =
            MovableComponent.createSystemMovable(session = session, scaleInZ = false)

        assertThat(entity.addComponent(movableComponent)).isTrue()
        assertThat(movableComponent.rtMovableComponent)
            .isInstanceOf(FakeMovableComponent::class.java)

        val rtMovableComponent = movableComponent.rtMovableComponent as FakeMovableComponent
        assertThat(rtMovableComponent.systemMovable).isTrue()
        assertThat(rtMovableComponent.scaleInZ).isFalse()
        assertThat(rtMovableComponent.userAnchorable).isFalse()
    }

    @Test
    fun addMovableAnchorableComponent_addsRuntimeMovableComponent() {
        createCustomSession()
        val entity = Entity.create(session, "test")
        assertThat(entity).isNotNull()

        val anchorPlacement =
            AnchorPlacement.createForPlanes(
                setOf(PlaneOrientation.HORIZONTAL),
                setOf(PlaneSemanticType.WALL),
            )

        val movableComponent =
            MovableComponent.createAnchorable(
                session = session,
                anchorPlacement = setOf(anchorPlacement),
                disposeParentOnReAnchor = false,
            )

        assertThat(entity.addComponent(movableComponent)).isTrue()
        assertThat(movableComponent.rtMovableComponent)
            .isInstanceOf(FakeMovableComponent::class.java)

        val rtMovableComponent = movableComponent.rtMovableComponent as FakeMovableComponent
        assertThat(rtMovableComponent.systemMovable).isTrue()
        assertThat(rtMovableComponent.scaleInZ).isFalse()
        assertThat(rtMovableComponent.userAnchorable).isTrue()
    }

    @Test
    fun createAnchorable_permissionDenied_disablesAnchoringAndAllowsMoving() {
        createCustomSession()
        shadowOf(activity.application).denyPermissions(SCENE_UNDERSTANDING_COARSE)

        val entity = Entity.create(session, "test", parent = session.scene.activitySpace)
        val customScale = 1.5f
        entity.setScale(customScale)
        val anchorPlacement =
            AnchorPlacement.createForPlanes(
                setOf(PlaneOrientation.HORIZONTAL),
                setOf(PlaneSemanticType.WALL),
            )

        val movableComponent =
            MovableComponent.createAnchorable(
                session = session,
                anchorPlacement = setOf(anchorPlacement),
            )

        assertThat(entity.addComponent(movableComponent)).isTrue()

        val rtMovableComponent = movableComponent.rtMovableComponent as FakeMovableComponent
        assertThat(rtMovableComponent.systemMovable).isTrue()
        assertThat(rtMovableComponent.scaleInZ).isFalse()
        assertThat(rtMovableComponent.userAnchorable).isTrue()

        val moveListener = FakeEntityMoveListener()
        movableComponent.addMoveListener(directExecutor(), moveListener)

        val ongoingPose = Pose(Vector3(1f, 2f, 3f), Quaternion.Identity)
        val finalPose = Pose(Vector3(2f, 2f, 3f), Quaternion.Identity)
        val rtMoveStartEvent =
            RtMoveEvent(
                MoveEvent.MOVE_STATE_START,
                Ray(Vector3(0f, 0f, 0f), Vector3(1f, 1f, 1f)),
                Ray(Vector3(1f, 1f, 1f), Vector3(2f, 2f, 2f)),
                entity.getPose(),
                ongoingPose,
                Vector3.One,
                Vector3.One,
                session.scene.activitySpace.rtEntity,
                updatedParent = null,
                disposedEntity = null,
            )
        val rtMoveOngoingEvent =
            RtMoveEvent(
                MoveEvent.MOVE_STATE_ONGOING,
                Ray(Vector3(0f, 0f, 0f), Vector3(1f, 1f, 1f)),
                Ray(Vector3(1f, 1f, 1f), Vector3(2f, 2f, 2f)),
                entity.getPose(),
                ongoingPose,
                Vector3.One,
                Vector3.One,
                session.scene.activitySpace.rtEntity,
                updatedParent = null,
                disposedEntity = null,
            )
        val rtMoveEndEvent =
            RtMoveEvent(
                MoveEvent.MOVE_STATE_END,
                Ray(Vector3(0f, 0f, 0f), Vector3(1f, 1f, 1f)),
                Ray(Vector3(1f, 1f, 1f), Vector3(2f, 2f, 2f)),
                ongoingPose,
                finalPose,
                Vector3.One,
                Vector3.One,
                session.scene.activitySpace.rtEntity,
                updatedParent = null,
                disposedEntity = null,
            )

        rtMovableComponent.onMoveEvent(rtMoveStartEvent)
        rtMovableComponent.onMoveEvent(rtMoveOngoingEvent)
        assertThat(entity.getPose()).isEqualTo(ongoingPose)
        assertThat(entity.getScale()).isEqualTo(customScale)
        assertThat(moveListener.currentScale).isEqualTo(customScale)

        rtMovableComponent.onMoveEvent(rtMoveEndEvent)
        assertThat(entity.getPose()).isEqualTo(finalPose)
        assertThat(entity.getScale()).isEqualTo(customScale)
        assertThat(entity.parent).isEqualTo(session.scene.activitySpace)
        assertThat(moveListener.onMoveStartedCount).isEqualTo(1)
        assertThat(moveListener.onMoveUpdatedCount).isEqualTo(1)
        assertThat(moveListener.onMoveEndedCount).isEqualTo(1)
        assertThat(moveListener.finalScale).isEqualTo(customScale)
        assertThat(rtMovableComponent.lastPlanePose).isNull()
    }

    @Test
    fun createAnchorable_planeTrackingDisabled_disablesAnchoringAndAllowsMoving() {
        createCustomSession()
        session.configure(Config(planeTracking = PlaneTrackingMode.DISABLED))

        val view = TextView(activity)
        val panelEntity =
            PanelEntity.create(
                session,
                view,
                IntSize2d(720, 480),
                "test",
                parent = session.scene.activitySpace,
            )
        val customScale = 1.5f
        panelEntity.setScale(customScale)

        val anchorPlacement =
            AnchorPlacement.createForPlanes(
                setOf(PlaneOrientation.HORIZONTAL),
                setOf(PlaneSemanticType.WALL),
            )
        val movableComponent =
            MovableComponent.createAnchorable(
                session = session,
                anchorPlacement = setOf(anchorPlacement),
            )

        assertThat(panelEntity.addComponent(movableComponent)).isTrue()

        val rtMovableComponent = movableComponent.rtMovableComponent as FakeMovableComponent
        assertThat(rtMovableComponent.systemMovable).isTrue()
        assertThat(rtMovableComponent.scaleInZ).isFalse()
        assertThat(rtMovableComponent.userAnchorable).isTrue()

        val moveListener = FakeEntityMoveListener()
        movableComponent.addMoveListener(directExecutor(), moveListener)

        val ongoingPose = Pose(Vector3(1f, 2f, 3f), Quaternion.Identity)
        val finalPose = Pose(Vector3(2f, 2f, 3f), Quaternion.Identity)
        val rtMoveStartEvent =
            RtMoveEvent(
                MoveEvent.MOVE_STATE_START,
                Ray(Vector3(0f, 0f, 0f), Vector3(1f, 1f, 1f)),
                Ray(Vector3(1f, 1f, 1f), Vector3(2f, 2f, 2f)),
                panelEntity.getPose(),
                ongoingPose,
                Vector3.One,
                Vector3.One,
                session.scene.activitySpace.rtEntity,
                updatedParent = null,
                disposedEntity = null,
            )
        val rtMoveOngoingEvent =
            RtMoveEvent(
                MoveEvent.MOVE_STATE_ONGOING,
                Ray(Vector3(0f, 0f, 0f), Vector3(1f, 1f, 1f)),
                Ray(Vector3(1f, 1f, 1f), Vector3(2f, 2f, 2f)),
                panelEntity.getPose(),
                ongoingPose,
                Vector3.One,
                Vector3.One,
                session.scene.activitySpace.rtEntity,
                updatedParent = null,
                disposedEntity = null,
            )
        val rtMoveEndEvent =
            RtMoveEvent(
                MoveEvent.MOVE_STATE_END,
                Ray(Vector3(0f, 0f, 0f), Vector3(1f, 1f, 1f)),
                Ray(Vector3(1f, 1f, 1f), Vector3(2f, 2f, 2f)),
                ongoingPose,
                finalPose,
                Vector3.One,
                Vector3.One,
                session.scene.activitySpace.rtEntity,
                updatedParent = null,
                disposedEntity = null,
            )

        rtMovableComponent.onMoveEvent(rtMoveStartEvent)
        rtMovableComponent.onMoveEvent(rtMoveOngoingEvent)
        assertThat(panelEntity.getPose()).isEqualTo(ongoingPose)
        assertThat(panelEntity.getScale()).isEqualTo(customScale)
        assertThat(moveListener.currentScale).isEqualTo(customScale)

        rtMovableComponent.onMoveEvent(rtMoveEndEvent)
        assertThat(panelEntity.getPose()).isEqualTo(finalPose)
        assertThat(panelEntity.getScale()).isEqualTo(customScale)
        assertThat(panelEntity.parent).isEqualTo(session.scene.activitySpace)
        assertThat(moveListener.onMoveStartedCount).isEqualTo(1)
        assertThat(moveListener.onMoveUpdatedCount).isEqualTo(1)
        assertThat(moveListener.onMoveEndedCount).isEqualTo(1)
        assertThat(moveListener.finalScale).isEqualTo(customScale)
        assertThat(rtMovableComponent.lastPlanePose).isNull()
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    @Suppress("DEPRECATION")
    // TODO: b/494308962 Remove references to arcore-testing Fakes
    fun createAnchorable_permissionGrantedAtRuntime_enablesAnchoring() {
        createCustomSession()
        shadowOf(activity.application).denyPermissions(SCENE_UNDERSTANDING_COARSE)
        return runTest(testDispatcher) {
            activityController.create().start().resume()

            val activitySpacePose = Pose(Vector3(-1f, -1f, 0f), Quaternion.Identity)
            session.scene.activitySpace.rtEntity.setPose(activitySpacePose)
            (session.scene.perceptionSpace.rtScenePose as FakeScenePose).activitySpacePose =
                activitySpacePose.inverse

            val planeCenterPose = Pose(Vector3(0f, 2f, 0f), Quaternion.Identity)
            val plane =
                androidx.xr.arcore.testing.FakeRuntimePlane(
                    trackingState = TrackingState.TRACKING,
                    type = Plane.Type.HORIZONTAL_UPWARD_FACING,
                    label = Plane.Label.FLOOR,
                    extents = FloatSize2d(5.0f, 5.0f),
                    centerPose = planeCenterPose,
                )
            mFakePerceptionManager.addTrackable(plane)
            advanceUntilIdle()

            val view = TextView(activity)
            val panelEntity =
                PanelEntity.create(
                    session,
                    view,
                    IntSize2d(720, 480),
                    "test",
                    parent = session.scene.activitySpace,
                )

            val movableComponent = MovableComponent.createAnchorable(session)
            assertThat(panelEntity.addComponent(movableComponent)).isTrue()

            // Grant permission at runtime after attaching the component.
            shadowOf(activity.application).grantPermissions(SCENE_UNDERSTANDING_COARSE)

            val proposedPose = Pose(Vector3(1f, 1f, 1f), Quaternion.Identity)
            val entityScale = Vector3.One * panelEntity.getScale()
            val rtMoveStartEvent =
                RtMoveEvent(
                    MoveEvent.MOVE_STATE_START,
                    Ray(Vector3(0f, 0f, 0f), Vector3(1f, 1f, 1f)),
                    Ray(Vector3(1f, 1f, 1f), Vector3(2f, 2f, 2f)),
                    proposedPose,
                    proposedPose,
                    entityScale,
                    entityScale,
                    session.scene.activitySpace.rtEntity,
                    updatedParent = null,
                    disposedEntity = null,
                )
            val rtMoveEndEvent =
                RtMoveEvent(
                    MoveEvent.MOVE_STATE_END,
                    Ray(Vector3(0f, 0f, 0f), Vector3(1f, 1f, 1f)),
                    Ray(Vector3(1f, 1f, 1f), Vector3(2f, 2f, 2f)),
                    proposedPose,
                    proposedPose,
                    entityScale,
                    entityScale,
                    session.scene.activitySpace.rtEntity,
                    updatedParent = null,
                    disposedEntity = null,
                )

            val rtMovableComponent = movableComponent.rtMovableComponent as FakeMovableComponent
            rtMovableComponent.onMoveEvent(rtMoveStartEvent)
            assertThat(rtMovableComponent.lastPlanePose).isEqualTo(planeCenterPose)
            rtMovableComponent.onMoveEvent(rtMoveEndEvent)

            val expectedPose = Pose(Vector3(0f, 0f, 1f), Quaternion(-0.707f, 0f, 0f, 0.707f))
            assertPose(panelEntity.getPose(), expectedPose)
            assertThat(panelEntity.parent).isInstanceOf(AnchorSpace::class.java)
            anchorSpaceToDispose = panelEntity.parent as AnchorSpace
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    @Suppress("DEPRECATION")
    // TODO: b/494308962 Remove references to arcore-testing Fakes
    fun createAnchorable_permissionDenied_panelEntity_doesNotAnchorNearPlane() {
        createCustomSession()
        shadowOf(activity.application).denyPermissions(SCENE_UNDERSTANDING_COARSE)
        return runTest(testDispatcher) {
            activityController.create().start().resume()

            val activitySpacePose = Pose(Vector3(-1f, -1f, 0f), Quaternion.Identity)
            session.scene.activitySpace.rtEntity.setPose(activitySpacePose)
            (session.scene.perceptionSpace.rtScenePose as FakeScenePose).activitySpacePose =
                activitySpacePose.inverse

            val planeCenterPose = Pose(Vector3(0f, 2f, 0f), Quaternion.Identity)
            val plane =
                androidx.xr.arcore.testing.FakeRuntimePlane(
                    trackingState = TrackingState.TRACKING,
                    type = Plane.Type.HORIZONTAL_UPWARD_FACING,
                    label = Plane.Label.FLOOR,
                    extents = FloatSize2d(5.0f, 5.0f),
                    centerPose = planeCenterPose,
                )
            mFakePerceptionManager.addTrackable(plane)
            advanceUntilIdle()

            val view = TextView(activity)
            val panelEntity =
                PanelEntity.create(
                    session,
                    view,
                    IntSize2d(720, 480),
                    "test",
                    parent = session.scene.activitySpace,
                )
            val customScale = 1.4f
            panelEntity.setScale(customScale)

            val movableComponent = MovableComponent.createAnchorable(session)
            assertThat(panelEntity.addComponent(movableComponent)).isTrue()

            // Verify userAnchorable remains true on runtime movable component to reflect
            // configuration.
            val rtMovableComponent = movableComponent.rtMovableComponent as FakeMovableComponent
            assertThat(rtMovableComponent.userAnchorable).isTrue()

            val moveListener = FakeEntityMoveListener()
            movableComponent.addMoveListener(directExecutor(), moveListener)

            // Propose poses within anchoring distance of the tracked plane (anchors when
            // permitted).
            val ongoingPose = Pose(Vector3(1f, 1f, 1f), Quaternion.Identity)
            val finalPose = Pose(Vector3(1.2f, 1f, 1f), Quaternion.Identity)
            val rtMoveStartEvent =
                RtMoveEvent(
                    MoveEvent.MOVE_STATE_START,
                    Ray(Vector3(0f, 0f, 0f), Vector3(1f, 1f, 1f)),
                    Ray(Vector3(1f, 1f, 1f), Vector3(2f, 2f, 2f)),
                    panelEntity.getPose(),
                    ongoingPose,
                    Vector3.One,
                    Vector3.One,
                    session.scene.activitySpace.rtEntity,
                    updatedParent = null,
                    disposedEntity = null,
                )
            val rtMoveOngoingEvent =
                RtMoveEvent(
                    MoveEvent.MOVE_STATE_ONGOING,
                    Ray(Vector3(0f, 0f, 0f), Vector3(1f, 1f, 1f)),
                    Ray(Vector3(1f, 1f, 1f), Vector3(2f, 2f, 2f)),
                    panelEntity.getPose(),
                    ongoingPose,
                    Vector3.One,
                    Vector3.One,
                    session.scene.activitySpace.rtEntity,
                    updatedParent = null,
                    disposedEntity = null,
                )
            val rtMoveEndEvent =
                RtMoveEvent(
                    MoveEvent.MOVE_STATE_END,
                    Ray(Vector3(0f, 0f, 0f), Vector3(1f, 1f, 1f)),
                    Ray(Vector3(1f, 1f, 1f), Vector3(2f, 2f, 2f)),
                    ongoingPose,
                    finalPose,
                    Vector3.One,
                    Vector3.One,
                    session.scene.activitySpace.rtEntity,
                    updatedParent = null,
                    disposedEntity = null,
                )

            rtMovableComponent.onMoveEvent(rtMoveStartEvent)
            rtMovableComponent.onMoveEvent(rtMoveOngoingEvent)
            assertThat(panelEntity.getPose()).isEqualTo(ongoingPose)
            assertThat(panelEntity.getScale()).isEqualTo(customScale)
            assertThat(moveListener.currentScale).isEqualTo(customScale)

            rtMovableComponent.onMoveEvent(rtMoveEndEvent)

            // Panel should move freely without snapping or anchoring, preserving its scale.
            assertThat(panelEntity.getPose()).isEqualTo(finalPose)
            assertThat(panelEntity.getScale()).isEqualTo(customScale)
            assertThat(panelEntity.parent).isEqualTo(session.scene.activitySpace)
            assertThat(moveListener.onMoveStartedCount).isEqualTo(1)
            assertThat(moveListener.onMoveUpdatedCount).isEqualTo(1)
            assertThat(moveListener.onMoveEndedCount).isEqualTo(1)
            assertThat(moveListener.finalScale).isEqualTo(customScale)
            assertThat(rtMovableComponent.lastPlanePose).isNull()
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    @Suppress("DEPRECATION")
    // TODO: b/494308962 Remove references to arcore-testing Fakes
    fun createAnchorable_permissionDenied_gltfModelEntity_movesWithoutAnchoring() {
        createCustomSession()
        shadowOf(activity.application).denyPermissions(SCENE_UNDERSTANDING_COARSE)
        return runTest(testDispatcher) {
            activityController.create().start().resume()

            val activitySpacePose = Pose(Vector3(-1f, -1f, 0f), Quaternion.Identity)
            session.scene.activitySpace.rtEntity.setPose(activitySpacePose)
            (session.scene.perceptionSpace.rtScenePose as FakeScenePose).activitySpacePose =
                activitySpacePose.inverse

            val planeCenterPose = Pose(Vector3(0f, 2f, 0f), Quaternion.Identity)
            val plane =
                androidx.xr.arcore.testing.FakeRuntimePlane(
                    trackingState = TrackingState.TRACKING,
                    type = Plane.Type.HORIZONTAL_UPWARD_FACING,
                    label = Plane.Label.FLOOR,
                    extents = FloatSize2d(5.0f, 5.0f),
                    centerPose = planeCenterPose,
                )
            mFakePerceptionManager.addTrackable(plane)
            advanceUntilIdle()

            val gltfModel = GltfModel.create(session, byteArrayOf(1, 2, 3), "test.glb")
            val gltfEntity =
                GltfModelEntity.create(session, gltfModel, parent = session.scene.activitySpace)
            val customScale = 1.3f
            gltfEntity.setScale(customScale)

            val movableComponent = MovableComponent.createAnchorable(session)
            assertThat(gltfEntity.addComponent(movableComponent)).isTrue()

            val rtMovableComponent = movableComponent.rtMovableComponent as FakeMovableComponent
            assertThat(rtMovableComponent.userAnchorable).isTrue()

            val moveListener = FakeEntityMoveListener()
            movableComponent.addMoveListener(directExecutor(), moveListener)

            val ongoingPose = Pose(Vector3(1f, 1f, 1f), Quaternion.Identity)
            val finalPose = Pose(Vector3(1.5f, 1f, 1f), Quaternion.Identity)
            val entityScale = Vector3.One * customScale
            val rtMoveStartEvent =
                RtMoveEvent(
                    MoveEvent.MOVE_STATE_START,
                    Ray(Vector3(0f, 0f, 0f), Vector3(1f, 1f, 1f)),
                    Ray(Vector3(1f, 1f, 1f), Vector3(2f, 2f, 2f)),
                    gltfEntity.getPose(),
                    ongoingPose,
                    entityScale,
                    entityScale,
                    session.scene.activitySpace.rtEntity,
                    updatedParent = null,
                    disposedEntity = null,
                )
            val rtMoveOngoingEvent =
                RtMoveEvent(
                    MoveEvent.MOVE_STATE_ONGOING,
                    Ray(Vector3(0f, 0f, 0f), Vector3(1f, 1f, 1f)),
                    Ray(Vector3(1f, 1f, 1f), Vector3(2f, 2f, 2f)),
                    gltfEntity.getPose(),
                    ongoingPose,
                    entityScale,
                    entityScale,
                    session.scene.activitySpace.rtEntity,
                    updatedParent = null,
                    disposedEntity = null,
                )
            val rtMoveEndEvent =
                RtMoveEvent(
                    MoveEvent.MOVE_STATE_END,
                    Ray(Vector3(0f, 0f, 0f), Vector3(1f, 1f, 1f)),
                    Ray(Vector3(1f, 1f, 1f), Vector3(2f, 2f, 2f)),
                    ongoingPose,
                    finalPose,
                    entityScale,
                    entityScale,
                    session.scene.activitySpace.rtEntity,
                    updatedParent = null,
                    disposedEntity = null,
                )

            rtMovableComponent.onMoveEvent(rtMoveStartEvent)
            rtMovableComponent.onMoveEvent(rtMoveOngoingEvent)
            assertThat(gltfEntity.getPose()).isEqualTo(ongoingPose)
            assertThat(gltfEntity.getScale()).isEqualTo(customScale)
            assertThat(moveListener.currentScale).isEqualTo(customScale)

            rtMovableComponent.onMoveEvent(rtMoveEndEvent)
            assertThat(gltfEntity.getPose()).isEqualTo(finalPose)
            assertThat(gltfEntity.getScale()).isEqualTo(customScale)
            assertThat(gltfEntity.parent).isEqualTo(session.scene.activitySpace)
            assertThat(moveListener.onMoveStartedCount).isEqualTo(1)
            assertThat(moveListener.onMoveUpdatedCount).isEqualTo(1)
            assertThat(moveListener.onMoveEndedCount).isEqualTo(1)
            assertThat(moveListener.finalScale).isEqualTo(customScale)
            assertThat(rtMovableComponent.lastPlanePose).isNull()
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    @Suppress("DEPRECATION")
    // TODO: b/494308962 Remove references to arcore-testing Fakes
    fun createAnchorable_disabledMidDrag_clearsPlaneShadowAndPreservesScale() {
        createCustomSession()
        return runTest(testDispatcher) {
            activityController.create().start().resume()

            val activitySpacePose = Pose(Vector3(-1f, -1f, 0f), Quaternion.Identity)
            session.scene.activitySpace.rtEntity.setPose(activitySpacePose)
            (session.scene.perceptionSpace.rtScenePose as FakeScenePose).activitySpacePose =
                activitySpacePose.inverse

            val planeCenterPose = Pose(Vector3(0f, 2f, 0f), Quaternion.Identity)
            val plane =
                androidx.xr.arcore.testing.FakeRuntimePlane(
                    trackingState = TrackingState.TRACKING,
                    type = Plane.Type.HORIZONTAL_UPWARD_FACING,
                    label = Plane.Label.FLOOR,
                    extents = FloatSize2d(5.0f, 5.0f),
                    centerPose = planeCenterPose,
                )
            mFakePerceptionManager.addTrackable(plane)
            advanceUntilIdle()

            val view = TextView(activity)
            val panelEntity =
                PanelEntity.create(
                    session,
                    view,
                    IntSize2d(720, 480),
                    "test",
                    parent = session.scene.activitySpace,
                )
            val customScale = 1.25f
            panelEntity.setScale(customScale)

            val movableComponent = MovableComponent.createAnchorable(session)
            assertThat(panelEntity.addComponent(movableComponent)).isTrue()
            val moveListener = FakeEntityMoveListener()
            movableComponent.addMoveListener(directExecutor(), moveListener)

            val rtMovableComponent = movableComponent.rtMovableComponent as FakeMovableComponent
            val nearPlanePose = Pose(Vector3(1f, 1f, 1f), Quaternion.Identity)
            rtMovableComponent.onMoveEvent(
                RtMoveEvent(
                    MoveEvent.MOVE_STATE_START,
                    Ray(Vector3(0f, 0f, 0f), Vector3(1f, 1f, 1f)),
                    Ray(Vector3(1f, 1f, 1f), Vector3(2f, 2f, 2f)),
                    nearPlanePose,
                    nearPlanePose,
                    Vector3.One,
                    Vector3.One,
                    session.scene.activitySpace.rtEntity,
                    updatedParent = null,
                    disposedEntity = null,
                )
            )
            assertThat(rtMovableComponent.lastPlanePose).isEqualTo(planeCenterPose)

            // Disable plane tracking mid-drag; shadow should clear and movement should continue.
            // Pause first so FakePerceptionRuntime.update() releases Session's configurationMutex.
            activityController.pause()
            advanceUntilIdle()
            ShadowLooper.idleMainLooper()
            session.configure(Config(planeTracking = PlaneTrackingMode.DISABLED))

            val nextPose = Pose(Vector3(1.5f, 1.5f, 1f), Quaternion.Identity)
            rtMovableComponent.onMoveEvent(
                RtMoveEvent(
                    MoveEvent.MOVE_STATE_ONGOING,
                    Ray(Vector3(0f, 0f, 0f), Vector3(1f, 1f, 1f)),
                    Ray(Vector3(1f, 1f, 1f), Vector3(2f, 2f, 2f)),
                    nearPlanePose,
                    nextPose,
                    Vector3.One,
                    Vector3.One,
                    session.scene.activitySpace.rtEntity,
                    updatedParent = null,
                    disposedEntity = null,
                )
            )
            assertThat(rtMovableComponent.lastPlanePose).isNull()
            assertThat(panelEntity.getPose()).isEqualTo(nextPose)
            assertThat(panelEntity.getScale()).isEqualTo(customScale)
            assertThat(moveListener.currentScale).isEqualTo(customScale)
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    @Suppress("DEPRECATION")
    // TODO: b/494308962 Remove references to arcore-testing Fakes
    fun createAnchorable_disabledAfterAnchoring_reparentsToActivitySpaceAndDisposesAnchor() {
        createCustomSession()
        return runTest(testDispatcher) {
            activityController.create().start().resume()

            val activitySpacePose = Pose(Vector3(-1f, -1f, 0f), Quaternion.Identity)
            session.scene.activitySpace.rtEntity.setPose(activitySpacePose)
            (session.scene.perceptionSpace.rtScenePose as FakeScenePose).activitySpacePose =
                activitySpacePose.inverse

            val planeCenterPose = Pose(Vector3(0f, 2f, 0f), Quaternion.Identity)
            val plane =
                androidx.xr.arcore.testing.FakeRuntimePlane(
                    trackingState = TrackingState.TRACKING,
                    type = Plane.Type.HORIZONTAL_UPWARD_FACING,
                    label = Plane.Label.FLOOR,
                    extents = FloatSize2d(5.0f, 5.0f),
                    centerPose = planeCenterPose,
                )
            mFakePerceptionManager.addTrackable(plane)
            advanceUntilIdle()

            val view = TextView(activity)
            val panelEntity =
                PanelEntity.create(
                    session,
                    view,
                    IntSize2d(720, 480),
                    "test",
                    parent = session.scene.activitySpace,
                )
            val movableComponent = MovableComponent.createAnchorable(session)
            assertThat(panelEntity.addComponent(movableComponent)).isTrue()

            val rtMovableComponent = movableComponent.rtMovableComponent as FakeMovableComponent
            val proposedPose = Pose(Vector3(1f, 1f, 1f), Quaternion.Identity)
            rtMovableComponent.onMoveEvent(
                RtMoveEvent(
                    MoveEvent.MOVE_STATE_END,
                    Ray(Vector3(0f, 0f, 0f), Vector3(1f, 1f, 1f)),
                    Ray(Vector3(1f, 1f, 1f), Vector3(2f, 2f, 2f)),
                    proposedPose,
                    proposedPose,
                    Vector3.One,
                    Vector3.One,
                    session.scene.activitySpace.rtEntity,
                    updatedParent = null,
                    disposedEntity = null,
                )
            )
            assertThat(panelEntity.parent).isInstanceOf(AnchorSpace::class.java)
            val anchoredParent = panelEntity.parent as AnchorSpace

            // Disable plane tracking while anchored, then complete a drag.
            // Pause first so FakePerceptionRuntime.update() releases Session's configurationMutex.
            activityController.pause()
            advanceUntilIdle()
            ShadowLooper.idleMainLooper()
            session.configure(Config(planeTracking = PlaneTrackingMode.DISABLED))
            val moveListener = FakeEntityMoveListener()
            movableComponent.addMoveListener(directExecutor(), moveListener)

            val dragPose = Pose(Vector3(0.5f, 0.5f, 0.5f), Quaternion.Identity)
            rtMovableComponent.onMoveEvent(
                RtMoveEvent(
                    MoveEvent.MOVE_STATE_END,
                    Ray(Vector3(0f, 0f, 0f), Vector3(1f, 1f, 1f)),
                    Ray(Vector3(1f, 1f, 1f), Vector3(2f, 2f, 2f)),
                    dragPose,
                    dragPose,
                    Vector3.One,
                    Vector3.One,
                    anchoredParent.rtEntity,
                    updatedParent = null,
                    disposedEntity = null,
                )
            )

            assertThat(panelEntity.parent).isEqualTo(session.scene.activitySpace)
            assertThat(moveListener.updatedParent).isEqualTo(session.scene.activitySpace)
            assertThat(anchoredParent.isDisposed).isTrue()
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    @Suppress("DEPRECATION")
    // TODO: b/494308962 Remove references to arcore-testing Fakes
    fun createAnchorable_concurrentPlaneTrackingDisable_fallsBackWithoutThrowing() {
        createCustomSession()
        return runTest(testDispatcher) {
            activityController.create().start().resume()

            val activitySpacePose = Pose(Vector3(-1f, -1f, 0f), Quaternion.Identity)
            session.scene.activitySpace.rtEntity.setPose(activitySpacePose)
            (session.scene.perceptionSpace.rtScenePose as FakeScenePose).activitySpacePose =
                activitySpacePose.inverse

            val planeCenterPose = Pose(Vector3(0f, 2f, 0f), Quaternion.Identity)
            val plane =
                androidx.xr.arcore.testing.FakeRuntimePlane(
                    trackingState = TrackingState.TRACKING,
                    type = Plane.Type.HORIZONTAL_UPWARD_FACING,
                    label = Plane.Label.FLOOR,
                    extents = FloatSize2d(5.0f, 5.0f),
                    centerPose = planeCenterPose,
                )
            mFakePerceptionManager.addTrackable(plane)
            advanceUntilIdle()

            val view = TextView(activity)
            val panelEntity =
                PanelEntity.create(
                    session,
                    view,
                    IntSize2d(720, 480),
                    "test",
                    parent = session.scene.activitySpace,
                )
            val movableComponent = MovableComponent.createAnchorable(session)
            assertThat(panelEntity.addComponent(movableComponent)).isTrue()

            // Simulate the Session.configure() window where perceptionRuntime.config is already
            // DISABLED while session.config has not yet been updated.
            mFakeRuntime.configure(Config(planeTracking = PlaneTrackingMode.DISABLED))

            val rtMovableComponent = movableComponent.rtMovableComponent as FakeMovableComponent
            val proposedPose = Pose(Vector3(1f, 1f, 1f), Quaternion.Identity)
            rtMovableComponent.onMoveEvent(
                RtMoveEvent(
                    MoveEvent.MOVE_STATE_END,
                    Ray(Vector3(0f, 0f, 0f), Vector3(1f, 1f, 1f)),
                    Ray(Vector3(1f, 1f, 1f), Vector3(2f, 2f, 2f)),
                    proposedPose,
                    proposedPose,
                    Vector3.One,
                    Vector3.One,
                    session.scene.activitySpace.rtEntity,
                    updatedParent = null,
                    disposedEntity = null,
                )
            )

            assertThat(panelEntity.getPose()).isEqualTo(proposedPose)
            assertThat(panelEntity.parent).isEqualTo(session.scene.activitySpace)
            assertThat(rtMovableComponent.lastPlanePose).isNull()
        }
    }

    @Test
    fun createAnchorable_lazySubscribeConcurrentDisable_fallsBackWithoutThrowing() {
        createCustomSession()
        shadowOf(activity.application).denyPermissions(SCENE_UNDERSTANDING_COARSE)

        val view = TextView(activity)
        val panelEntity =
            PanelEntity.create(
                session,
                view,
                IntSize2d(720, 480),
                "test",
                parent = session.scene.activitySpace,
            )
        val customScale = 1.6f
        panelEntity.setScale(customScale)
        val movableComponent = MovableComponent.createAnchorable(session)
        assertThat(panelEntity.addComponent(movableComponent)).isTrue()

        // Grant permission while simulating Session.configure(DISABLED) having updated
        // perceptionRuntime.config before session.config.
        shadowOf(activity.application).grantPermissions(SCENE_UNDERSTANDING_COARSE)
        mFakeRuntime.configure(Config(planeTracking = PlaneTrackingMode.DISABLED))

        val rtMovableComponent = movableComponent.rtMovableComponent as FakeMovableComponent
        val proposedPose = Pose(Vector3(1f, 2f, 3f), Quaternion.Identity)
        rtMovableComponent.onMoveEvent(
            RtMoveEvent(
                MoveEvent.MOVE_STATE_ONGOING,
                Ray(Vector3(0f, 0f, 0f), Vector3(1f, 1f, 1f)),
                Ray(Vector3(1f, 1f, 1f), Vector3(2f, 2f, 2f)),
                proposedPose,
                proposedPose,
                Vector3.One,
                Vector3.One,
                session.scene.activitySpace.rtEntity,
                updatedParent = null,
                disposedEntity = null,
            )
        )

        assertThat(panelEntity.getPose()).isEqualTo(proposedPose)
        assertThat(panelEntity.getScale()).isEqualTo(customScale)
        assertThat(panelEntity.parent).isEqualTo(session.scene.activitySpace)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    @Suppress("DEPRECATION")
    // TODO: b/494308962 Remove references to arcore-testing Fakes
    fun createAnchorable_reattach_reusesPlaneSubscriptionAndAnchors() {
        createCustomSession()
        return runTest(testDispatcher) {
            activityController.create().start().resume()

            val activitySpacePose = Pose(Vector3(-1f, -1f, 0f), Quaternion.Identity)
            session.scene.activitySpace.rtEntity.setPose(activitySpacePose)
            (session.scene.perceptionSpace.rtScenePose as FakeScenePose).activitySpacePose =
                activitySpacePose.inverse

            val planeCenterPose = Pose(Vector3(0f, 2f, 0f), Quaternion.Identity)
            val plane =
                androidx.xr.arcore.testing.FakeRuntimePlane(
                    trackingState = TrackingState.TRACKING,
                    type = Plane.Type.HORIZONTAL_UPWARD_FACING,
                    label = Plane.Label.FLOOR,
                    extents = FloatSize2d(5.0f, 5.0f),
                    centerPose = planeCenterPose,
                )
            mFakePerceptionManager.addTrackable(plane)
            advanceUntilIdle()

            val view = TextView(activity)
            val panelEntity =
                PanelEntity.create(
                    session,
                    view,
                    IntSize2d(720, 480),
                    "test",
                    parent = session.scene.activitySpace,
                )
            val movableComponent = MovableComponent.createAnchorable(session)
            assertThat(panelEntity.addComponent(movableComponent)).isTrue()
            panelEntity.removeComponent(movableComponent)
            assertThat(panelEntity.addComponent(movableComponent)).isTrue()

            val rtMovableComponent = movableComponent.rtMovableComponent as FakeMovableComponent
            val proposedPose = Pose(Vector3(1f, 1f, 1f), Quaternion.Identity)
            rtMovableComponent.onMoveEvent(
                RtMoveEvent(
                    MoveEvent.MOVE_STATE_END,
                    Ray(Vector3(0f, 0f, 0f), Vector3(1f, 1f, 1f)),
                    Ray(Vector3(1f, 1f, 1f), Vector3(2f, 2f, 2f)),
                    proposedPose,
                    proposedPose,
                    Vector3.One,
                    Vector3.One,
                    session.scene.activitySpace.rtEntity,
                    updatedParent = null,
                    disposedEntity = null,
                )
            )
            assertThat(panelEntity.parent).isInstanceOf(AnchorSpace::class.java)
            anchorSpaceToDispose = panelEntity.parent as AnchorSpace
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    @Suppress("DEPRECATION")
    // TODO: b/494308962 Remove references to arcore-testing Fakes
    fun createAnchorable_reAnchorToAnotherPlane_disposesPreviousAnchor() {
        createCustomSession()
        return runTest(testDispatcher) {
            activityController.create().start().resume()

            session.scene.activitySpace.rtEntity.setPose(Pose.Identity)
            (session.scene.perceptionSpace.rtScenePose as FakeScenePose).activitySpacePose =
                Pose.Identity

            val firstPlane =
                androidx.xr.arcore.testing.FakeRuntimePlane(
                    trackingState = TrackingState.TRACKING,
                    type = Plane.Type.HORIZONTAL_UPWARD_FACING,
                    label = Plane.Label.FLOOR,
                    extents = FloatSize2d(2.0f, 2.0f),
                    centerPose = Pose(Vector3(0f, 0f, 0f), Quaternion.Identity),
                )
            val secondPlane =
                androidx.xr.arcore.testing.FakeRuntimePlane(
                    trackingState = TrackingState.TRACKING,
                    type = Plane.Type.HORIZONTAL_UPWARD_FACING,
                    label = Plane.Label.FLOOR,
                    extents = FloatSize2d(2.0f, 2.0f),
                    centerPose = Pose(Vector3(10f, 0f, 0f), Quaternion.Identity),
                )
            mFakePerceptionManager.addTrackable(firstPlane)
            mFakePerceptionManager.addTrackable(secondPlane)
            advanceUntilIdle()

            val panelEntity =
                PanelEntity.create(
                    session,
                    TextView(activity),
                    IntSize2d(720, 480),
                    "test",
                    parent = session.scene.activitySpace,
                )
            val movableComponent = MovableComponent.createAnchorable(session)
            assertThat(panelEntity.addComponent(movableComponent)).isTrue()

            val rtMovableComponent = movableComponent.rtMovableComponent as FakeMovableComponent
            val firstPlanePose = Pose(Vector3(0f, 0.1f, 0f), Quaternion.Identity)
            rtMovableComponent.onMoveEvent(
                RtMoveEvent(
                    MoveEvent.MOVE_STATE_END,
                    Ray(Vector3(0f, 0f, 0f), Vector3(1f, 1f, 1f)),
                    Ray(Vector3(1f, 1f, 1f), Vector3(2f, 2f, 2f)),
                    firstPlanePose,
                    firstPlanePose,
                    Vector3.One,
                    Vector3.One,
                    session.scene.activitySpace.rtEntity,
                    updatedParent = null,
                    disposedEntity = null,
                )
            )
            assertThat(panelEntity.parent).isInstanceOf(AnchorSpace::class.java)
            val firstAnchor = panelEntity.parent as AnchorSpace

            // Drag directly onto the second plane while parented to the first anchor.
            val secondPlanePose = Pose(Vector3(10f, 0.1f, 0f), Quaternion.Identity)
            rtMovableComponent.onMoveEvent(
                RtMoveEvent(
                    MoveEvent.MOVE_STATE_END,
                    Ray(Vector3(0f, 0f, 0f), Vector3(1f, 1f, 1f)),
                    Ray(Vector3(1f, 1f, 1f), Vector3(2f, 2f, 2f)),
                    secondPlanePose,
                    secondPlanePose,
                    Vector3.One,
                    Vector3.One,
                    firstAnchor.rtEntity,
                    updatedParent = null,
                    disposedEntity = null,
                )
            )
            assertThat(panelEntity.parent).isInstanceOf(AnchorSpace::class.java)
            val secondAnchor = panelEntity.parent as AnchorSpace
            assertThat(secondAnchor).isNotEqualTo(firstAnchor)
            assertThat(firstAnchor.isDisposed).isTrue()
            assertThat(secondAnchor.isDisposed).isFalse()
            assertThat(session.scene.entityRegistry.getEntitiesOfType(AnchorSpace::class.java))
                .containsExactly(secondAnchor)
            anchorSpaceToDispose = secondAnchor
        }
    }

    @Test
    fun moveListener_detachedOrReattachedBeforeCallbackRuns_skipsQueuedCallbacks() {
        createCustomSession()
        val entity1 = Entity.create(session, "entity1", parent = session.scene.activitySpace)
        val entity2 = Entity.create(session, "entity2", parent = session.scene.activitySpace)
        val movableComponent = MovableComponent.createAnchorable(session)
        assertThat(entity1.addComponent(movableComponent)).isTrue()

        val queuedCallbacks = mutableListOf<Runnable>()
        val deferredExecutor = Executor { queuedCallbacks.add(it) }
        val moveListener = FakeEntityMoveListener()
        movableComponent.addMoveListener(deferredExecutor, moveListener)

        val rtMovableComponent = movableComponent.rtMovableComponent as FakeMovableComponent
        val initialPose = entity1.getPose()
        val ongoingPose = Pose(Vector3(1f, 2f, 3f), Quaternion.Identity)
        val finalPose = Pose(Vector3(2f, 2f, 3f), Quaternion.Identity)
        val ray = Ray(Vector3(0f, 0f, 0f), Vector3(1f, 1f, 1f))

        rtMovableComponent.onMoveEvent(
            RtMoveEvent(
                MoveEvent.MOVE_STATE_START,
                ray,
                ray,
                initialPose,
                ongoingPose,
                Vector3.One,
                Vector3.One,
                session.scene.activitySpace.rtEntity,
                updatedParent = null,
                disposedEntity = null,
            )
        )
        rtMovableComponent.onMoveEvent(
            RtMoveEvent(
                MoveEvent.MOVE_STATE_ONGOING,
                ray,
                ray,
                initialPose,
                ongoingPose,
                Vector3.One,
                Vector3.One,
                session.scene.activitySpace.rtEntity,
                updatedParent = null,
                disposedEntity = null,
            )
        )
        rtMovableComponent.onMoveEvent(
            RtMoveEvent(
                MoveEvent.MOVE_STATE_END,
                ray,
                ray,
                ongoingPose,
                finalPose,
                Vector3.One,
                Vector3.One,
                session.scene.activitySpace.rtEntity,
                updatedParent = null,
                disposedEntity = null,
            )
        )
        assertThat(queuedCallbacks).hasSize(3)

        entity1.removeComponent(movableComponent)
        queuedCallbacks[0].run()
        assertThat(moveListener.onMoveStartedCount).isEqualTo(0)

        assertThat(entity2.addComponent(movableComponent)).isTrue()
        queuedCallbacks[1].run()
        queuedCallbacks[2].run()
        assertThat(moveListener.onMoveStartedCount).isEqualTo(0)
        assertThat(moveListener.onMoveUpdatedCount).isEqualTo(0)
        assertThat(moveListener.onMoveEndedCount).isEqualTo(0)
    }

    @Test
    fun moveListener_sceneClosedBeforeCallbackRuns_skipsQueuedCallbacks() {
        createCustomSession()
        val entity = Entity.create(session, "entity", parent = session.scene.activitySpace)
        val movableComponent = MovableComponent.createAnchorable(session)
        assertThat(entity.addComponent(movableComponent)).isTrue()

        val queuedCallbacks = mutableListOf<Runnable>()
        val deferredExecutor = Executor { queuedCallbacks.add(it) }
        val moveListener = FakeEntityMoveListener()
        movableComponent.addMoveListener(deferredExecutor, moveListener)

        val rtMovableComponent = movableComponent.rtMovableComponent as FakeMovableComponent
        val initialPose = entity.getPose()
        val ongoingPose = Pose(Vector3(1f, 2f, 3f), Quaternion.Identity)
        val finalPose = Pose(Vector3(2f, 2f, 3f), Quaternion.Identity)
        val ray = Ray(Vector3(0f, 0f, 0f), Vector3(1f, 1f, 1f))

        rtMovableComponent.onMoveEvent(
            RtMoveEvent(
                MoveEvent.MOVE_STATE_START,
                ray,
                ray,
                initialPose,
                ongoingPose,
                Vector3.One,
                Vector3.One,
                session.scene.activitySpace.rtEntity,
                updatedParent = null,
                disposedEntity = null,
            )
        )
        rtMovableComponent.onMoveEvent(
            RtMoveEvent(
                MoveEvent.MOVE_STATE_ONGOING,
                ray,
                ray,
                initialPose,
                ongoingPose,
                Vector3.One,
                Vector3.One,
                session.scene.activitySpace.rtEntity,
                updatedParent = null,
                disposedEntity = null,
            )
        )
        rtMovableComponent.onMoveEvent(
            RtMoveEvent(
                MoveEvent.MOVE_STATE_END,
                ray,
                ray,
                ongoingPose,
                finalPose,
                Vector3.One,
                Vector3.One,
                session.scene.activitySpace.rtEntity,
                updatedParent = null,
                disposedEntity = null,
            )
        )
        assertThat(queuedCallbacks).hasSize(3)

        session.scene.close()
        assertThat(entity.isDisposed).isTrue()

        queuedCallbacks.forEach { it.run() }
        assertThat(moveListener.onMoveStartedCount).isEqualTo(0)
        assertThat(moveListener.onMoveUpdatedCount).isEqualTo(0)
        assertThat(moveListener.onMoveEndedCount).isEqualTo(0)
    }

    @Test
    fun createAnchorableWithEmptySet_throwsException() {
        createCustomSession()
        assertFailsWith<IllegalArgumentException> {
            MovableComponent.createAnchorable(
                session = session,
                anchorPlacement = emptySet(),
                disposeParentOnReAnchor = false,
            )
        }
    }

    @Test
    fun addMovableComponentToAnchorSpace_returnsFalse() {
        createCustomSession()
        val anchorSpace =
            AnchorSpace.create(session, FloatSize2d(), PlaneOrientation.ALL, PlaneSemanticType.ALL)
        assertThat(anchorSpace).isNotNull()
        val movableComponent = MovableComponent.createSystemMovable(session)

        assertThat(anchorSpace.addComponent(movableComponent)).isFalse()
    }

    @Test
    fun addMovableComponentToActivitySpace_returnsFalse() {
        createCustomSession()
        val activitySpace = session.scene.activitySpace
        assertThat(activitySpace).isNotNull()
        val movableComponent = MovableComponent.createSystemMovable(session)

        assertThat(activitySpace.addComponent(movableComponent)).isFalse()
    }

    @Test
    fun addMovableComponentDefaultArguments_addsRuntimeMovableComponentWithDefaults() {
        createCustomSession()
        val entity = Entity.create(session, "test")
        assertThat(entity).isNotNull()

        val movableComponent = MovableComponent.createSystemMovable(session)

        assertThat(entity.addComponent(movableComponent)).isTrue()
        assertThat(movableComponent.rtMovableComponent)
            .isInstanceOf(FakeMovableComponent::class.java)

        val rtMovableComponent = movableComponent.rtMovableComponent as FakeMovableComponent
        assertThat(rtMovableComponent.systemMovable).isTrue()
        assertThat(rtMovableComponent.scaleInZ).isTrue()
        assertThat(rtMovableComponent.userAnchorable).isFalse()
    }

    @Test
    fun removeMovableComponent_removesRuntimeMovableComponent() {
        createCustomSession()
        val entity = Entity.create(session, "test")
        assertThat(entity).isNotNull()
        val rtEntity = entity.rtEntity

        val movableComponent = MovableComponent.createSystemMovable(session)
        assertThat(entity.addComponent(movableComponent)).isTrue()
        assertThat(rtEntity.getComponents()).hasSize(1)

        entity.removeComponent(movableComponent)
        assertThat(rtEntity.getComponents()).hasSize(0)
    }

    @Test
    fun movableComponent_canAttachOnlyOnce() {
        createCustomSession()
        val entity = Entity.create(session, "test")
        val entity2 = Entity.create(session, "test")
        assertThat(entity).isNotNull()
        val movableComponent = MovableComponent.createSystemMovable(session)

        assertThat(entity.addComponent(movableComponent)).isTrue()
        assertThat(entity2.addComponent(movableComponent)).isFalse()
    }

    @Test
    fun movableComponent_setSizeInvokesRuntimeMovableComponentSetSize() {
        createCustomSession()
        val entity = Entity.create(session, "test")
        assertThat(entity).isNotNull()

        val movableComponent = MovableComponent.createSystemMovable(session)
        assertThat(entity.addComponent(movableComponent)).isTrue()

        val testSize = FloatSize3d(2f, 2f, 0f)
        movableComponent.size = testSize

        assertThat(movableComponent.size).isEqualTo(testSize)
        assertThat(movableComponent.rtMovableComponent)
            .isInstanceOf(FakeMovableComponent::class.java)

        val rtMovableComponent = movableComponent.rtMovableComponent as FakeMovableComponent
        assertThat(rtMovableComponent.size).isEqualTo(testSize.toRtDimensions())
    }

    @Test
    fun movableComponent_addMoveListenerInvokesRuntimeMovableComponentAddMoveEventListener() {
        createCustomSession()
        val entity = Entity.create(session, "test")

        assertThat(entity).isNotNull()

        val movableComponent = MovableComponent.createSystemMovable(session)

        assertThat(entity.addComponent(movableComponent)).isTrue()

        val moveListener = FakeEntityMoveListener()
        movableComponent.addMoveListener(directExecutor(), moveListener)

        var rtMoveEvent =
            RtMoveEvent(
                MoveEvent.MOVE_STATE_START,
                Ray(Vector3(0f, 0f, 0f), Vector3(1f, 1f, 1f)),
                Ray(Vector3(1f, 1f, 1f), Vector3(2f, 2f, 2f)),
                Pose(),
                Pose(),
                Vector3(1f, 1f, 1f),
                Vector3(1f, 1f, 1f),
                fakeActivitySpace,
                updatedParent = null,
                disposedEntity = null,
            )

        val rtMovableComponent = movableComponent.rtMovableComponent as FakeMovableComponent
        // Simulates a move start event from runtime.
        rtMovableComponent.onMoveEvent(rtMoveEvent)
        // Expects to receive a scenecore event.
        var expectedEvent = requireNotNull(rtMoveEvent.toMoveEvent(session.scene.entityRegistry))

        assertThat(moveListener.onMoveStartedCount).isEqualTo(1)
        assertThat(moveListener.stateMatchesEvent(entity, expectedEvent)).isTrue()

        rtMoveEvent =
            RtMoveEvent(
                MoveEvent.MOVE_STATE_ONGOING,
                Ray(Vector3(0f, 0f, 0f), Vector3(1f, 1f, 1f)),
                Ray(Vector3(1f, 1f, 1f), Vector3(2f, 2f, 2f)),
                Pose(),
                Pose(),
                Vector3(1f, 1f, 1f),
                Vector3(1f, 1f, 1f),
                fakeActivitySpace,
                updatedParent = null,
                disposedEntity = null,
            )

        // Simulates a move ongoing event from runtime.
        rtMovableComponent.onMoveEvent(rtMoveEvent)
        // Expects to receive a scenecore event.
        expectedEvent = requireNotNull(rtMoveEvent.toMoveEvent(session.scene.entityRegistry))

        assertThat(moveListener.onMoveUpdatedCount).isEqualTo(1)
        assertThat(moveListener.stateMatchesEvent(entity, expectedEvent)).isTrue()

        val fakeAnchorEntity = sceneRuntime.createAnchorEntity()
        rtMoveEvent =
            RtMoveEvent(
                MoveEvent.MOVE_STATE_END,
                Ray(Vector3(0f, 0f, 0f), Vector3(1f, 1f, 1f)),
                Ray(Vector3(1f, 1f, 1f), Vector3(2f, 2f, 2f)),
                Pose(),
                Pose(),
                Vector3(1f, 1f, 1f),
                Vector3(1f, 1f, 1f),
                fakeActivitySpace,
                fakeAnchorEntity,
                disposedEntity = null,
            )

        // Simulates a move end event from runtime.
        rtMovableComponent.onMoveEvent(rtMoveEvent)
        // Expects to receive a scenecore event.
        expectedEvent = requireNotNull(rtMoveEvent.toMoveEvent(session.scene.entityRegistry))

        assertThat(moveListener.onMoveEndedCount).isEqualTo(1)
        assertThat(moveListener.stateMatchesEvent(entity, expectedEvent)).isTrue()
    }

    @Test
    fun movableComponent_ignoresMoveEvent_whenParentNotRegistered() {
        createCustomSession()
        val entity = Entity.create(session, "test")

        assertThat(entity).isNotNull()

        val movableComponent = MovableComponent.createSystemMovable(session)

        assertThat(entity.addComponent(movableComponent)).isTrue()

        val moveListener = FakeEntityMoveListener()
        movableComponent.addMoveListener(directExecutor(), moveListener)

        val rtMoveEvent =
            RtMoveEvent(
                MoveEvent.MOVE_STATE_START,
                Ray(Vector3(0f, 0f, 0f), Vector3(1f, 1f, 1f)),
                Ray(Vector3(1f, 1f, 1f), Vector3(2f, 2f, 2f)),
                Pose(),
                Pose(),
                Vector3(1f, 1f, 1f),
                Vector3(1f, 1f, 1f),
                fakeActivitySpace,
                updatedParent = null,
                disposedEntity = null,
            )
        // We remove fakeActivitySpace from registry to simulate it being GC'd
        session.scene.entityRegistry.removeEntity(fakeActivitySpace)

        val rtMovableComponent = movableComponent.rtMovableComponent as FakeMovableComponent
        // Simulates a move start event from runtime.
        rtMovableComponent.onMoveEvent(rtMoveEvent)

        // Expects the listener NOT to be called
        assertThat(moveListener.onMoveStartedCount).isEqualTo(0)
        assertThat(moveListener.onMoveUpdatedCount).isEqualTo(0)
        assertThat(moveListener.onMoveEndedCount).isEqualTo(0)
    }

    @Test
    fun movableComponent_addMultipleMoveEventListenersInvokesAllListeners() {
        createCustomSession()
        val entity = Entity.create(session, "test")

        assertThat(entity).isNotNull()

        val movableComponent = MovableComponent.createSystemMovable(session)

        assertThat(entity.addComponent(movableComponent)).isTrue()

        val moveListener1 = FakeEntityMoveListener()
        movableComponent.addMoveListener(directExecutor(), moveListener1)
        val moveListener2 = FakeEntityMoveListener()
        movableComponent.addMoveListener(directExecutor(), moveListener2)

        val rtMoveEvent =
            RtMoveEvent(
                MoveEvent.MOVE_STATE_START,
                Ray(Vector3(0f, 0f, 0f), Vector3(1f, 1f, 1f)),
                Ray(Vector3(1f, 1f, 1f), Vector3(2f, 2f, 2f)),
                Pose(),
                Pose(),
                Vector3(1f, 1f, 1f),
                Vector3(1f, 1f, 1f),
                fakeActivitySpace,
                updatedParent = null,
                disposedEntity = null,
            )

        val rtMovableComponent = movableComponent.rtMovableComponent as FakeMovableComponent
        // Simulates a move start event from runtime.
        rtMovableComponent.onMoveEvent(rtMoveEvent)
        // Expects to receive a scenecore event.
        val expectedEvent = requireNotNull(rtMoveEvent.toMoveEvent(session.scene.entityRegistry))

        assertThat(moveListener1.onMoveStartedCount).isEqualTo(1)
        assertThat(moveListener1.stateMatchesEvent(entity, expectedEvent)).isTrue()
        assertThat(moveListener2.onMoveStartedCount).isEqualTo(1)
        assertThat(moveListener2.stateMatchesEvent(entity, expectedEvent)).isTrue()
    }

    @Test
    fun movableComponent_removeMoveEventListenerInvokesRuntimeRemoveMoveEventListener() {
        createCustomSession()
        val entity = Entity.create(session, "test")

        assertThat(entity).isNotNull()

        val movableComponent = MovableComponent.createSystemMovable(session)

        assertThat(entity.addComponent(movableComponent)).isTrue()

        val moveListener1 = FakeEntityMoveListener()
        movableComponent.addMoveListener(directExecutor(), moveListener1)
        val moveListener2 = FakeEntityMoveListener()
        movableComponent.addMoveListener(directExecutor(), moveListener2)

        val rtMoveEvent =
            RtMoveEvent(
                MoveEvent.MOVE_STATE_START,
                Ray(Vector3(0f, 0f, 0f), Vector3(1f, 1f, 1f)),
                Ray(Vector3(1f, 1f, 1f), Vector3(2f, 2f, 2f)),
                Pose(),
                Pose(),
                Vector3(1f, 1f, 1f),
                Vector3(1f, 1f, 1f),
                fakeActivitySpace,
                updatedParent = null,
                disposedEntity = null,
            )

        val rtMovableComponent = movableComponent.rtMovableComponent as FakeMovableComponent
        // Simulates a move start event from runtime.
        rtMovableComponent.onMoveEvent(rtMoveEvent)
        // Expects to receive a scenecore event.
        val expectedEvent = requireNotNull(rtMoveEvent.toMoveEvent(session.scene.entityRegistry))

        assertThat(moveListener1.onMoveStartedCount).isEqualTo(1)
        assertThat(moveListener1.stateMatchesEvent(entity, expectedEvent)).isTrue()
        assertThat(moveListener2.onMoveStartedCount).isEqualTo(1)
        assertThat(moveListener2.stateMatchesEvent(entity, expectedEvent)).isTrue()

        movableComponent.removeMoveListener(moveListener1)
        // Simulates a move start event from runtime.
        rtMovableComponent.onMoveEvent(rtMoveEvent)

        // The first listener, which we removed, should not be called again.
        assertThat(moveListener1.onMoveStartedCount).isEqualTo(1)
        assertThat(moveListener2.onMoveStartedCount).isEqualTo(2)
        assertThat(moveListener2.stateMatchesEvent(entity, expectedEvent)).isTrue()

        movableComponent.removeMoveListener(moveListener2)
        // Simulates a move start event from runtime.
        rtMovableComponent.onMoveEvent(rtMoveEvent)

        // The listeners, now both removed, should have the same invocation counts.
        assertThat(moveListener1.onMoveStartedCount).isEqualTo(1)
        assertThat(moveListener2.onMoveStartedCount).isEqualTo(2)
    }

    @Test
    fun movableComponent_canAttachAgainAfterDetach() {
        createCustomSession()
        val entity = Entity.create(session, "test")
        assertThat(entity).isNotNull()
        val movableComponent = MovableComponent.createSystemMovable(session)

        assertThat(entity.addComponent(movableComponent)).isTrue()
        entity.removeComponent(movableComponent)
        assertThat(entity.addComponent(movableComponent)).isTrue()
    }

    @Test
    fun createMovableComponent_callsRuntimeCreateMovableComponent() {
        createCustomSession()

        val movableComponent = MovableComponent.createSystemMovable(session)
        val view = TextView(activity)
        val panelEntity =
            PanelEntity.create(
                session,
                view,
                IntSize2d(720, 480),
                "test",
                parent = session.scene.activitySpace,
            )
        assertThat(panelEntity.addComponent(movableComponent)).isTrue()

        assertThat(movableComponent.rtMovableComponent)
            .isInstanceOf(FakeMovableComponent::class.java)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun customMovableComponent_invokesInitialListener() {
        createCustomSession()
        return runTest(testDispatcher) {
            val entity = Entity.create(session, "test")
            assertThat(entity).isNotNull()
            val moveListener = FakeEntityMoveListener()
            val movableComponent =
                MovableComponent.createCustomMovable(
                    session,
                    true,
                    testDispatcher.asExecutor(),
                    moveListener,
                )
            assertThat(entity.addComponent(movableComponent)).isTrue()

            val rtMoveEvent =
                RtMoveEvent(
                    MoveEvent.MOVE_STATE_START,
                    Ray(Vector3(0f, 0f, 0f), Vector3(1f, 1f, 1f)),
                    Ray(Vector3(1f, 1f, 1f), Vector3(2f, 2f, 2f)),
                    Pose(),
                    Pose(),
                    Vector3(1f, 1f, 1f),
                    Vector3(1f, 1f, 1f),
                    fakeActivitySpace,
                    updatedParent = null,
                    disposedEntity = null,
                )

            val rtMovableComponent = movableComponent.rtMovableComponent as FakeMovableComponent
            // Simulates a move start event from runtime.
            rtMovableComponent.onMoveEvent(rtMoveEvent)
            // Expects to receive a scenecore event.
            val moveEvent = requireNotNull(rtMoveEvent.toMoveEvent(session.scene.entityRegistry))
            advanceUntilIdle()

            assertThat(moveListener.onMoveStartedCount).isEqualTo(1)
            assertThat(moveListener.stateMatchesEvent(entity, moveEvent)).isTrue()
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    @Suppress("DEPRECATION")
    // TODO: b/494308962 Remove references to arcore-testing Fakes
    fun createAnchorable_updatesThePoseBasedOnPlanes() {
        createSession()
        return runTest(testDispatcher) {
            activityController.create().start().resume()

            val activitySpacePose = Pose(Vector3(-1f, -1f, 0f), Quaternion.Identity)
            session.scene.activitySpace.rtEntity.setPose(activitySpacePose)
            (session.scene.perceptionSpace.rtScenePose as FakeScenePose).activitySpacePose =
                activitySpacePose.inverse

            val planeCenterPose = Pose(Vector3(0f, 2f, 0f), Quaternion.Identity)
            val plane =
                androidx.xr.arcore.testing.FakeRuntimePlane(
                    trackingState = TrackingState.TRACKING,
                    type = Plane.Type.HORIZONTAL_UPWARD_FACING,
                    label = Plane.Label.FLOOR,
                    extents = FloatSize2d(5.0f, 5.0f),
                    centerPose = planeCenterPose,
                )
            mFakePerceptionManager.addTrackable(plane)
            advanceUntilIdle()

            val movableComponent = MovableComponent.createAnchorable(session)
            val view = TextView(activity)

            val panelEntity =
                PanelEntity.create(
                    session,
                    view,
                    IntSize2d(720, 480),
                    "test",
                    parent = session.scene.activitySpace,
                )
            assertThat(panelEntity.addComponent(movableComponent)).isTrue()

            val proposedPose = Pose(Vector3(1f, 1f, 1f), Quaternion.Identity)
            val entityScale = Vector3.One * panelEntity.getScale()
            val rtMoveStartEvent =
                RtMoveEvent(
                    MoveEvent.MOVE_STATE_START,
                    Ray(Vector3(0f, 0f, 0f), Vector3(1f, 1f, 1f)),
                    Ray(Vector3(1f, 1f, 1f), Vector3(2f, 2f, 2f)),
                    proposedPose,
                    proposedPose,
                    entityScale,
                    entityScale,
                    session.scene.activitySpace.rtEntity,
                    updatedParent = null,
                    disposedEntity = null,
                )

            val rtMovableComponent = movableComponent.rtMovableComponent as FakeMovableComponent
            // Simulates a move start event from runtime.
            rtMovableComponent.onMoveEvent(rtMoveStartEvent)

            // The expected position should be 3 unit above the activity in order to rest on the
            // plane. It is 3 units because the activity space is 1 unit below of the origin and the
            // plane is 2 units above it.
            val expectedPose = Pose(Vector3(1f, 3f, 1f), Quaternion.Identity)
            assertThat(panelEntity.getPose()).isEqualTo(expectedPose)
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    @Suppress("DEPRECATION")
    // TODO: b/494308962 Remove references to arcore-testing Fakes
    fun createAnchorable_nullParent_updatesThePoseBasedOnPlanes() {
        createSession()
        return runTest(testDispatcher) {
            activityController.create().start().resume()

            val activitySpacePose = Pose(Vector3(-1f, -1f, 0f), Quaternion.Identity)
            session.scene.activitySpace.rtEntity.setPose(activitySpacePose)
            (session.scene.perceptionSpace.rtScenePose as FakeScenePose).activitySpacePose =
                activitySpacePose.inverse

            val planeCenterPose = Pose(Vector3(0f, 2f, 0f), Quaternion.Identity)
            val plane =
                androidx.xr.arcore.testing.FakeRuntimePlane(
                    trackingState = TrackingState.TRACKING,
                    type = Plane.Type.HORIZONTAL_UPWARD_FACING,
                    label = Plane.Label.FLOOR,
                    extents = FloatSize2d(5.0f, 5.0f),
                    centerPose = planeCenterPose,
                )
            mFakePerceptionManager.addTrackable(plane)
            advanceUntilIdle()

            val movableComponent = MovableComponent.createAnchorable(session)
            val view = TextView(activity)

            val panelEntity =
                PanelEntity.create(
                    session,
                    view,
                    IntSize2d(720, 480),
                    "test",
                    parent = session.scene.activitySpace,
                )
            panelEntity.parent = null
            assertThat(panelEntity.addComponent(movableComponent)).isTrue()

            val proposedPose = Pose(Vector3(1f, 1f, 1f), Quaternion.Identity)
            val entityScale = Vector3.One * panelEntity.getScale()
            val rtMoveStartEvent =
                RtMoveEvent(
                    MoveEvent.MOVE_STATE_START,
                    Ray(Vector3(0f, 0f, 0f), Vector3(1f, 1f, 1f)),
                    Ray(Vector3(1f, 1f, 1f), Vector3(2f, 2f, 2f)),
                    proposedPose,
                    proposedPose,
                    entityScale,
                    entityScale,
                    session.scene.activitySpace.rtEntity,
                    updatedParent = null,
                    disposedEntity = null,
                )

            val rtMovableComponent = movableComponent.rtMovableComponent as FakeMovableComponent
            // Simulates a move start event from runtime.
            rtMovableComponent.onMoveEvent(rtMoveStartEvent)

            // The expected position should be 3 unit above the activity in order to rest on the
            // plane. It is 3 units because the activity space is 1 unit below of the origin and the
            // plane is 2 units above it.
            val expectedPose = Pose(Vector3(1f, 3f, 1f), Quaternion.Identity)
            assertThat(panelEntity.getPose()).isEqualTo(expectedPose)
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    @Suppress("DEPRECATION")
    // TODO: b/494308962 Remove references to arcore-testing Fakes
    fun createAnchorable_withNonActivityParent_updatesPoseBasedOnPlanesAndParent() {
        createSession()
        return runTest(testDispatcher) {
            activityController.create().start().resume()

            val activitySpacePose = Pose(Vector3(-1f, -1f, 0f), Quaternion.Identity)
            session.scene.activitySpace.rtEntity.setPose(activitySpacePose)
            (session.scene.perceptionSpace.rtScenePose as FakeScenePose).activitySpacePose =
                activitySpacePose.inverse

            val planeCenterPose = Pose(Vector3(0f, 2f, 0f), Quaternion.Identity)
            val plane =
                androidx.xr.arcore.testing.FakeRuntimePlane(
                    trackingState = TrackingState.TRACKING,
                    type = Plane.Type.HORIZONTAL_UPWARD_FACING,
                    label = Plane.Label.FLOOR,
                    extents = FloatSize2d(5.0f, 5.0f),
                    centerPose = planeCenterPose,
                )
            mFakePerceptionManager.addTrackable(plane)
            advanceUntilIdle()

            val movableComponent = MovableComponent.createAnchorable(session)
            val view = TextView(activity)

            val entityPose = Pose(Vector3(0f, -1f, 0f), Quaternion.Identity)
            val entity = Entity.create(session, "test", entityPose)
            (entity.rtScenePose as FakeScenePose).activitySpacePose = entityPose
            val panelEntity =
                PanelEntity.create(
                    session,
                    view,
                    IntSize2d(720, 480),
                    "test",
                    parent = session.scene.activitySpace,
                )
            panelEntity.parent = entity
            assertThat(panelEntity.addComponent(movableComponent)).isTrue()

            val proposedPose = Pose(Vector3(1f, 1f, 1f), Quaternion.Identity)
            val entityScale = Vector3.One * panelEntity.getScale()
            val rtMoveStartEvent =
                RtMoveEvent(
                    MoveEvent.MOVE_STATE_START,
                    Ray(Vector3(0f, 0f, 0f), Vector3(1f, 1f, 1f)),
                    Ray(Vector3(1f, 1f, 1f), Vector3(2f, 2f, 2f)),
                    proposedPose,
                    proposedPose,
                    entityScale,
                    entityScale,
                    entity.rtEntity,
                    updatedParent = null,
                    disposedEntity = null,
                )

            val rtMovableComponent = movableComponent.rtMovableComponent as FakeMovableComponent
            // Simulates a move start event from runtime.
            rtMovableComponent.onMoveEvent(rtMoveStartEvent)

            // The expected position should be 3 unit above the activity in order to rest on the
            // plane. It is 3 units because the activity space is 1 unit below of the origin and the
            // plane is 2 units above it. Since the parent is 1 unit below the activity space, the
            // expected position should be 4 units above the parent.
            val expectedPose = Pose(Vector3(1f, 4f, 1f), Quaternion.Identity)
            assertThat(panelEntity.getPose()).isEqualTo(expectedPose)
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    @Suppress("DEPRECATION")
    // TODO: b/494308962 Remove references to arcore-testing Fakes
    fun createAnchorable_scaledParent_updatesThePoseBasedOnPlanes() {
        createSession()
        return runTest(testDispatcher) {
            activityController.create().start().resume()

            val activitySpaceScale = Vector3(2f, 2f, 2f)
            val activitySpacePose = Pose(Vector3(-1f, -1f, 0f), Quaternion.Identity)
            session.scene.activitySpace.rtEntity.setPose(activitySpacePose)
            (session.scene.activitySpace.rtScenePose as FakeScenePose).activitySpaceScale =
                activitySpaceScale
            (session.scene.activitySpace.rtEntity as FakeActivitySpace).setScale(activitySpaceScale)
            (session.scene.perceptionSpace.rtScenePose as FakeScenePose).activitySpacePose =
                activitySpacePose.inverse

            val planeCenterPose = Pose(Vector3(0f, 2f, 0f), Quaternion.Identity)
            val plane =
                androidx.xr.arcore.testing.FakeRuntimePlane(
                    trackingState = TrackingState.TRACKING,
                    type = Plane.Type.HORIZONTAL_UPWARD_FACING,
                    label = Plane.Label.FLOOR,
                    extents = FloatSize2d(5.0f, 5.0f),
                    centerPose = planeCenterPose,
                )
            mFakePerceptionManager.addTrackable(plane)
            advanceUntilIdle()

            val movableComponent = MovableComponent.createAnchorable(session)
            val view = TextView(activity)

            val panelEntity =
                PanelEntity.create(
                    session,
                    view,
                    IntSize2d(720, 480),
                    "test",
                    parent = session.scene.activitySpace,
                )
            assertThat(panelEntity.addComponent(movableComponent)).isTrue()

            val proposedPose = Pose(Vector3(.5f, .5f, .5f), Quaternion.Identity)
            val entityScale = Vector3.One * panelEntity.getScale()
            val rtMoveStartEvent =
                RtMoveEvent(
                    MoveEvent.MOVE_STATE_START,
                    Ray(Vector3(0f, 0f, 0f), Vector3(1f, 1f, 1f)),
                    Ray(Vector3(1f, 1f, 1f), Vector3(2f, 2f, 2f)),
                    proposedPose,
                    proposedPose,
                    entityScale,
                    entityScale,
                    session.scene.activitySpace.rtEntity,
                    updatedParent = null,
                    disposedEntity = null,
                )

            val rtMovableComponent = movableComponent.rtMovableComponent as FakeMovableComponent
            // Simulates a move start event from runtime.
            rtMovableComponent.onMoveEvent(rtMoveStartEvent)

            // The expected position should be 3 unit above the activity in order to rest on the
            // plane. It is 1.5 units because the activity space is 1 unit below of the origin and
            // the plane is 2 units above it and the activity space is scaled by 2.
            val expectedPose = Pose(Vector3(.5f, 1.5f, .5f), Quaternion.Identity)
            assertThat(panelEntity.getPose()).isEqualTo(expectedPose)
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    @Suppress("DEPRECATION")
    // TODO: b/494308962 Remove references to arcore-testing Fakes
    fun createAnchorable_withinAnchorDistance_setsAnchorSpace() {
        createSession()
        return runTest(testDispatcher) {
            activityController.create().start().resume()

            val activitySpacePose = Pose(Vector3(-1f, -1f, 0f), Quaternion.Identity)
            session.scene.activitySpace.rtEntity.setPose(activitySpacePose)
            (session.scene.perceptionSpace.rtScenePose as FakeScenePose).activitySpacePose =
                activitySpacePose.inverse

            val planeCenterPose = Pose(Vector3(0f, 2f, 0f), Quaternion.Identity)
            val plane =
                androidx.xr.arcore.testing.FakeRuntimePlane(
                    trackingState = TrackingState.TRACKING,
                    type = Plane.Type.HORIZONTAL_UPWARD_FACING,
                    label = Plane.Label.FLOOR,
                    extents = FloatSize2d(5.0f, 5.0f),
                    centerPose = planeCenterPose,
                )
            mFakePerceptionManager.addTrackable(plane)
            advanceUntilIdle()

            val movableComponent = MovableComponent.createAnchorable(session)
            val view = TextView(activity)

            val panelEntity =
                PanelEntity.create(
                    session,
                    view,
                    IntSize2d(720, 480),
                    "test",
                    parent = session.scene.activitySpace,
                )
            assertThat(panelEntity.addComponent(movableComponent)).isTrue()

            val proposedPose = Pose(Vector3(1f, 1f, 1f), Quaternion.Identity)
            val entityScale = Vector3.One * panelEntity.getScale()
            val rtMoveStartEvent =
                RtMoveEvent(
                    MoveEvent.MOVE_STATE_START,
                    Ray(Vector3(0f, 0f, 0f), Vector3(1f, 1f, 1f)),
                    Ray(Vector3(1f, 1f, 1f), Vector3(2f, 2f, 2f)),
                    proposedPose,
                    proposedPose,
                    entityScale,
                    entityScale,
                    session.scene.activitySpace.rtEntity,
                    updatedParent = null,
                    disposedEntity = null,
                )

            val rtMoveEndEvent =
                RtMoveEvent(
                    MoveEvent.MOVE_STATE_END,
                    Ray(Vector3(0f, 0f, 0f), Vector3(1f, 1f, 1f)),
                    Ray(Vector3(1f, 1f, 1f), Vector3(2f, 2f, 2f)),
                    proposedPose,
                    proposedPose,
                    entityScale,
                    entityScale,
                    session.scene.activitySpace.rtEntity,
                    updatedParent = null,
                    disposedEntity = null,
                )

            val rtMovableComponent = movableComponent.rtMovableComponent as FakeMovableComponent
            // Simulates a move start event from runtime.
            rtMovableComponent.onMoveEvent(rtMoveStartEvent)
            // Simulates a move end event from runtime.
            rtMovableComponent.onMoveEvent(rtMoveEndEvent)

            // Moving from (1, 3, 1) relative to the activity space to be relative to the anchor
            // which is (1, 3, 0) relative to the activity space. which results in an updated pose
            // of (0, 0, 1) relative to the anchor.The (-0.707f, 0f, 0f, 0.707f) Quaternion
            // represents a 90 rotation around the x-axis Which is expected when the panel is
            // rotated into the plane's reference space.
            val expectedPose = Pose(Vector3(0f, 0f, 1f), Quaternion(-0.707f, 0f, 0f, 0.707f))
            assertPose(panelEntity.getPose(), expectedPose)
            assertThat(panelEntity.parent).isInstanceOf(AnchorSpace::class.java)
            anchorSpaceToDispose = panelEntity.parent as AnchorSpace
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    @Suppress("DEPRECATION")
    // TODO: b/494308962 Remove references to arcore-testing Fakes
    fun createAnchorable_withinAnchorDistanceAboveAnchor_resetsPose() {
        createSession()
        return runTest(testDispatcher) {
            activityController.create().start().resume()

            val activitySpacePose = Pose(Vector3(-1f, -1f, 0f), Quaternion.Identity)
            session.scene.activitySpace.rtEntity.setPose(activitySpacePose)
            (session.scene.perceptionSpace.rtScenePose as FakeScenePose).activitySpacePose =
                activitySpacePose.inverse

            val planeCenterPose = Pose(Vector3(0f, 2f, 0f), Quaternion.Identity)
            val plane =
                androidx.xr.arcore.testing.FakeRuntimePlane(
                    trackingState = TrackingState.TRACKING,
                    type = Plane.Type.HORIZONTAL_UPWARD_FACING,
                    label = Plane.Label.FLOOR,
                    extents = FloatSize2d(5.0f, 5.0f),
                    centerPose = planeCenterPose,
                )
            mFakePerceptionManager.addTrackable(plane)
            advanceUntilIdle()

            val movableComponent = MovableComponent.createAnchorable(session)
            val view = TextView(activity)

            val panelEntity =
                PanelEntity.create(
                    session,
                    view,
                    IntSize2d(720, 480),
                    "test",
                    parent = session.scene.activitySpace,
                )
            assertThat(panelEntity.addComponent(movableComponent)).isTrue()

            // Put the proposed position at 2 + half the MIN_PLANE_ANCHOR_DISTANCE above the origin.
            // So it would be right above the plane.
            val proposedPose =
                Pose(
                    Vector3(1f, 3f + MovableComponent.MAX_PLANE_ANCHOR_DISTANCE / 2f, 1f),
                    Quaternion.Identity,
                )
            val entityScale = Vector3.One * panelEntity.getScale()
            val rtMoveStartEvent =
                RtMoveEvent(
                    MoveEvent.MOVE_STATE_START,
                    Ray(Vector3(0f, 0f, 0f), Vector3(1f, 1f, 1f)),
                    Ray(Vector3(1f, 1f, 1f), Vector3(2f, 2f, 2f)),
                    proposedPose,
                    proposedPose,
                    entityScale,
                    entityScale,
                    session.scene.activitySpace.rtEntity,
                    updatedParent = null,
                    disposedEntity = null,
                )

            val rtMoveEndEvent =
                RtMoveEvent(
                    MoveEvent.MOVE_STATE_END,
                    Ray(Vector3(0f, 0f, 0f), Vector3(1f, 1f, 1f)),
                    Ray(Vector3(1f, 1f, 1f), Vector3(2f, 2f, 2f)),
                    proposedPose,
                    proposedPose,
                    entityScale,
                    entityScale,
                    session.scene.activitySpace.rtEntity,
                    updatedParent = null,
                    disposedEntity = null,
                )

            val rtMovableComponent = movableComponent.rtMovableComponent as FakeMovableComponent
            // Simulates a move start event from runtime.
            rtMovableComponent.onMoveEvent(rtMoveStartEvent)
            // Simulates a move end event from runtime.
            rtMovableComponent.onMoveEvent(rtMoveEndEvent)

            // Moving from (1, 3, 1) relative to the activity space to be relative to the anchor
            // which is (1, 3, 0) relative to the activity space. which results in an updated pose
            // of (0, 0, 1) relative to the anchor.The (-0.707f, 0f, 0f, 0.707f) Quaternion
            // represents a 90 rotation around the x-axis Which is expected when the panel is
            // rotated into the plane's reference space.
            val expectedPose = Pose(Vector3(0f, 0f, 1f), Quaternion(-0.707f, 0f, 0f, 0.707f))
            assertPose(panelEntity.getPose(), expectedPose)
            assertThat(panelEntity.parent).isInstanceOf(AnchorSpace::class.java)
            anchorSpaceToDispose = panelEntity.parent as AnchorSpace
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    @Suppress("DEPRECATION")
    // TODO: b/494308962 Remove references to arcore-testing Fakes
    fun createAnchorable_withIncorrectPlaneType_doesNotCreateAnchor() {
        createSession()
        return runTest(testDispatcher) {
            activityController.create().start().resume()

            val activitySpacePose = Pose(Vector3(-1f, -1f, 0f), Quaternion.Identity)
            session.scene.activitySpace.rtEntity.setPose(activitySpacePose)
            (session.scene.perceptionSpace.rtScenePose as FakeScenePose).activitySpacePose =
                activitySpacePose.inverse

            val planeCenterPose = Pose(Vector3(0f, 2f, 0f), Quaternion.Identity)
            val plane =
                androidx.xr.arcore.testing.FakeRuntimePlane(
                    trackingState = TrackingState.TRACKING,
                    type = Plane.Type.HORIZONTAL_UPWARD_FACING,
                    label = Plane.Label.FLOOR,
                    extents = FloatSize2d(5.0f, 5.0f),
                    centerPose = planeCenterPose,
                )
            mFakePerceptionManager.addTrackable(plane)
            advanceUntilIdle()

            val anchorPlacement =
                AnchorPlacement.createForPlanes(
                    setOf(PlaneOrientation.VERTICAL),
                    setOf(PlaneSemanticType.WALL),
                )
            val movableComponent =
                MovableComponent.createAnchorable(session, setOf(anchorPlacement))
            val view = TextView(activity)

            val panelEntity =
                PanelEntity.create(
                    session,
                    view,
                    IntSize2d(720, 480),
                    "test",
                    parent = session.scene.activitySpace,
                )
            assertThat(panelEntity.addComponent(movableComponent)).isTrue()

            val proposedPose = Pose(Vector3(1f, 1f, 1f), Quaternion.Identity)
            val entityScale = Vector3.One * panelEntity.getScale()
            val rtMoveStartEvent =
                RtMoveEvent(
                    MoveEvent.MOVE_STATE_START,
                    Ray(Vector3(0f, 0f, 0f), Vector3(1f, 1f, 1f)),
                    Ray(Vector3(1f, 1f, 1f), Vector3(2f, 2f, 2f)),
                    proposedPose,
                    proposedPose,
                    entityScale,
                    entityScale,
                    session.scene.activitySpace.rtEntity,
                    updatedParent = null,
                    disposedEntity = null,
                )

            val rtMoveEndEvent =
                RtMoveEvent(
                    MoveEvent.MOVE_STATE_END,
                    Ray(Vector3(0f, 0f, 0f), Vector3(1f, 1f, 1f)),
                    Ray(Vector3(1f, 1f, 1f), Vector3(2f, 2f, 2f)),
                    proposedPose,
                    proposedPose,
                    entityScale,
                    entityScale,
                    session.scene.activitySpace.rtEntity,
                    updatedParent = null,
                    disposedEntity = null,
                )

            val rtMovableComponent = movableComponent.rtMovableComponent as FakeMovableComponent
            // Simulates a move start event from runtime.
            rtMovableComponent.onMoveEvent(rtMoveStartEvent)
            // Simulates a move end event from runtime.
            rtMovableComponent.onMoveEvent(rtMoveEndEvent)

            // The expected position should be the proposed position from the reform event because
            // no suitable planes can be found.
            val expectedPose = Pose(Vector3(1f, 1f, 1f), Quaternion.Identity)
            assertThat(panelEntity.getPose()).isEqualTo(expectedPose)
            assertThat(panelEntity.parent).isInstanceOf(ActivitySpace::class.java)
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    @Suppress("DEPRECATION")
    // TODO: b/494308962 Remove references to arcore-testing Fakes
    fun createAnchorable_withinAnchorDistanceAndScale_setsAnchorEntityAndScales() {
        createSession()
        return runTest(testDispatcher) {
            activityController.create().start().resume()

            val activitySpaceScale = Vector3(2f, 2f, 2f)
            val activitySpacePose = Pose(Vector3(-1f, -1f, 0f), Quaternion.Identity)
            session.scene.activitySpace.rtEntity.setPose(activitySpacePose)
            (session.scene.activitySpace.rtScenePose as FakeScenePose).activitySpaceScale =
                activitySpaceScale
            (session.scene.activitySpace.rtEntity as FakeActivitySpace).setScale(activitySpaceScale)
            (session.scene.perceptionSpace.rtScenePose as FakeScenePose).activitySpacePose =
                activitySpacePose.inverse

            val planeCenterPose = Pose(Vector3(0f, 2f, 0f), Quaternion.Identity)
            val plane =
                androidx.xr.arcore.testing.FakeRuntimePlane(
                    trackingState = TrackingState.TRACKING,
                    type = Plane.Type.HORIZONTAL_UPWARD_FACING,
                    label = Plane.Label.FLOOR,
                    extents = FloatSize2d(5.0f, 5.0f),
                    centerPose = planeCenterPose,
                )
            mFakePerceptionManager.addTrackable(plane)
            advanceUntilIdle()

            val movableComponent = MovableComponent.createAnchorable(session)
            val view = TextView(activity)

            val panelEntity =
                PanelEntity.create(
                    session,
                    view,
                    IntSize2d(720, 480),
                    "test",
                    parent = session.scene.activitySpace,
                )
            val entityScale = Vector3.One * 5f
            panelEntity.setScale(entityScale)
            assertThat(panelEntity.addComponent(movableComponent)).isTrue()

            val proposedPose = Pose(Vector3(.5f, .5f, .5f), Quaternion.Identity)
            val rtMoveStartEvent =
                RtMoveEvent(
                    MoveEvent.MOVE_STATE_START,
                    Ray(Vector3(0f, 0f, 0f), Vector3(1f, 1f, 1f)),
                    Ray(Vector3(1f, 1f, 1f), Vector3(2f, 2f, 2f)),
                    proposedPose,
                    proposedPose,
                    entityScale,
                    entityScale,
                    session.scene.activitySpace.rtEntity,
                    updatedParent = null,
                    disposedEntity = null,
                )

            val rtMoveEndEvent =
                RtMoveEvent(
                    MoveEvent.MOVE_STATE_END,
                    Ray(Vector3(0f, 0f, 0f), Vector3(1f, 1f, 1f)),
                    Ray(Vector3(1f, 1f, 1f), Vector3(2f, 2f, 2f)),
                    proposedPose,
                    proposedPose,
                    entityScale,
                    entityScale,
                    session.scene.activitySpace.rtEntity,
                    updatedParent = null,
                    disposedEntity = null,
                )

            val rtMovableComponent = movableComponent.rtMovableComponent as FakeMovableComponent
            // Simulates a move start event from runtime.
            rtMovableComponent.onMoveEvent(rtMoveStartEvent)
            // Simulates a move end event from runtime.
            rtMovableComponent.onMoveEvent(rtMoveEndEvent)

            // Moving from (1, 3, 1) relative to the activity space to be relative to the anchor
            // which is (1, 3, 0) relative to the activity space. which results in an updated pose
            // of (0, 0, 1) relative to the anchor. The (-0.707f, 0f, 0f, 0.707f) Quaternion
            // represents a 90 degree rotation around the x-axis. Which is expected when the panel
            // is rotated into the plane's reference space.
            val expectedPose = Pose(Vector3(0f, 0f, 1f), Quaternion(-0.707f, 0f, 0f, 0.707f))
            assertPose(panelEntity.getPose(), expectedPose)
            assertThat(panelEntity.getScale()).isEqualTo(activitySpaceScale.x * entityScale.x)
            assertThat(panelEntity.parent).isInstanceOf(AnchorSpace::class.java)
            anchorSpaceToDispose = panelEntity.parent as AnchorSpace
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun createAnchorable_noPlanes_keepsProposedPose() {
        createSession()
        return runTest(testDispatcher) {
            activityController.create().start().resume()

            val activitySpacePose = Pose(Vector3(-1f, -1f, 0f), Quaternion.Identity)
            session.scene.activitySpace.rtEntity.setPose(activitySpacePose)
            (session.scene.perceptionSpace.rtScenePose as FakeScenePose).activitySpacePose =
                activitySpacePose.inverse

            val movableComponent = MovableComponent.createAnchorable(session)
            val view = TextView(activity)

            val panelEntity =
                PanelEntity.create(
                    session,
                    view,
                    IntSize2d(720, 480),
                    "test",
                    parent = session.scene.activitySpace,
                )
            assertThat(panelEntity.addComponent(movableComponent)).isTrue()

            val proposedPose = Pose(Vector3(1f, 1f, 1f), Quaternion.Identity)
            val entityScale = Vector3.One * panelEntity.getScale()
            val rtMoveStartEvent =
                RtMoveEvent(
                    MoveEvent.MOVE_STATE_START,
                    Ray(Vector3(0f, 0f, 0f), Vector3(1f, 1f, 1f)),
                    Ray(Vector3(1f, 1f, 1f), Vector3(2f, 2f, 2f)),
                    proposedPose,
                    proposedPose,
                    entityScale,
                    entityScale,
                    session.scene.activitySpace.rtEntity,
                    updatedParent = null,
                    disposedEntity = null,
                )

            val rtMovableComponent = movableComponent.rtMovableComponent as FakeMovableComponent
            // Simulates a move start event from runtime.
            rtMovableComponent.onMoveEvent(rtMoveStartEvent)

            // The expected position should be unchanged from the proposed event
            val expectedPose = Pose(Vector3(1f, 1f, 1f), Quaternion.Identity)
            assertThat(panelEntity.getPose()).isEqualTo(expectedPose)
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    @Suppress("DEPRECATION")
    // TODO: b/494308962 Remove references to arcore-testing Fakes
    fun createAnchorable_validPlaneButNotTracking_keepsProposedPose() {
        createSession()
        return runTest(testDispatcher) {
            activityController.create().start().resume()

            val activitySpacePose = Pose(Vector3(-1f, -1f, 0f), Quaternion.Identity)
            session.scene.activitySpace.rtEntity.setPose(activitySpacePose)
            (session.scene.perceptionSpace.rtScenePose as FakeScenePose).activitySpacePose =
                activitySpacePose.inverse

            val planeCenterPose = Pose(Vector3(0f, 2f, 0f), Quaternion.Identity)
            val plane =
                androidx.xr.arcore.testing.FakeRuntimePlane(
                    trackingState = TrackingState.PAUSED,
                    type = Plane.Type.HORIZONTAL_UPWARD_FACING,
                    label = Plane.Label.FLOOR,
                    extents = FloatSize2d(5.0f, 5.0f),
                    centerPose = planeCenterPose,
                )
            mFakePerceptionManager.addTrackable(plane)
            advanceUntilIdle()

            val movableComponent = MovableComponent.createAnchorable(session)
            val view = TextView(activity)

            val panelEntity =
                PanelEntity.create(
                    session,
                    view,
                    IntSize2d(720, 480),
                    "test",
                    parent = session.scene.activitySpace,
                )
            assertThat(panelEntity.addComponent(movableComponent)).isTrue()

            val proposedPose = Pose(Vector3(1f, 1f, 1f), Quaternion.Identity)
            val entityScale = Vector3.One * panelEntity.getScale()
            val rtMoveStartEvent =
                RtMoveEvent(
                    MoveEvent.MOVE_STATE_START,
                    Ray(Vector3(0f, 0f, 0f), Vector3(1f, 1f, 1f)),
                    Ray(Vector3(1f, 1f, 1f), Vector3(2f, 2f, 2f)),
                    proposedPose,
                    proposedPose,
                    entityScale,
                    entityScale,
                    session.scene.activitySpace.rtEntity,
                    updatedParent = null,
                    disposedEntity = null,
                )

            val rtMovableComponent = movableComponent.rtMovableComponent as FakeMovableComponent
            // Simulates a move start event from runtime.
            rtMovableComponent.onMoveEvent(rtMoveStartEvent)

            // The expected position should be unchanged from the proposed event
            val expectedPose = Pose(Vector3(1f, 1f, 1f), Quaternion.Identity)
            assertThat(panelEntity.getPose()).isEqualTo(expectedPose)
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    @Suppress("DEPRECATION")
    // TODO: b/494308962 Remove references to arcore-testing Fakes
    fun createAnchorable_outsideExtents_keepsProposedPose() {
        createSession()
        return runTest(testDispatcher) {
            activityController.create().start().resume()

            val activitySpacePose = Pose(Vector3(-1f, -1f, 0f), Quaternion.Identity)
            session.scene.activitySpace.rtEntity.setPose(activitySpacePose)
            (session.scene.perceptionSpace.rtScenePose as FakeScenePose).activitySpacePose =
                activitySpacePose.inverse

            val planeCenterPose = Pose(Vector3(5f, 2f, 0f), Quaternion.Identity)
            val plane =
                androidx.xr.arcore.testing.FakeRuntimePlane(
                    trackingState = TrackingState.TRACKING,
                    type = Plane.Type.HORIZONTAL_UPWARD_FACING,
                    label = Plane.Label.FLOOR,
                    extents = FloatSize2d(5.0f, 5.0f),
                    centerPose = planeCenterPose,
                )
            mFakePerceptionManager.addTrackable(plane)
            advanceUntilIdle()

            val movableComponent = MovableComponent.createAnchorable(session)
            val view = TextView(activity)

            val panelEntity =
                PanelEntity.create(
                    session,
                    view,
                    IntSize2d(720, 480),
                    "test",
                    parent = session.scene.activitySpace,
                )
            assertThat(panelEntity.addComponent(movableComponent)).isTrue()

            val proposedPose = Pose(Vector3(1f, 1f, 1f), Quaternion.Identity)
            val entityScale = Vector3.One * panelEntity.getScale()
            val rtMoveStartEvent =
                RtMoveEvent(
                    MoveEvent.MOVE_STATE_START,
                    Ray(Vector3(0f, 0f, 0f), Vector3(1f, 1f, 1f)),
                    Ray(Vector3(1f, 1f, 1f), Vector3(2f, 2f, 2f)),
                    proposedPose,
                    proposedPose,
                    entityScale,
                    entityScale,
                    session.scene.activitySpace.rtEntity,
                    updatedParent = null,
                    disposedEntity = null,
                )

            val rtMovableComponent = movableComponent.rtMovableComponent as FakeMovableComponent
            // Simulates a move start event from runtime.
            rtMovableComponent.onMoveEvent(rtMoveStartEvent)

            // The expected position should be unchanged from the proposed event
            val expectedPose = Pose(Vector3(1f, 1f, 1f), Quaternion.Identity)
            assertThat(panelEntity.getPose()).isEqualTo(expectedPose)
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    @Suppress("DEPRECATION")
    // TODO: b/494308962 Remove references to arcore-testing Fakes
    fun createAnchorable_resetsToScenePoseAfterAnchoring() {
        createSession()
        return runTest(testDispatcher) {
            activityController.create().start().resume()

            val activitySpacePose = Pose(Vector3(-1f, -1f, 0f), Quaternion.Identity)
            session.scene.activitySpace.rtEntity.setPose(activitySpacePose)
            (session.scene.perceptionSpace.rtScenePose as FakeScenePose).activitySpacePose =
                activitySpacePose.inverse

            val planeCenterPose = Pose(Vector3(0f, 2f, 0f), Quaternion.Identity)
            val plane =
                androidx.xr.arcore.testing.FakeRuntimePlane(
                    trackingState = TrackingState.TRACKING,
                    type = Plane.Type.HORIZONTAL_UPWARD_FACING,
                    label = Plane.Label.FLOOR,
                    extents = FloatSize2d(5.0f, 5.0f),
                    centerPose = planeCenterPose,
                )
            mFakePerceptionManager.addTrackable(plane)
            advanceUntilIdle()

            val movableComponent = MovableComponent.createAnchorable(session)
            val view = TextView(activity)

            val panelEntity =
                PanelEntity.create(
                    session,
                    view,
                    IntSize2d(720, 480),
                    "test",
                    parent = session.scene.activitySpace,
                )
            assertThat(panelEntity.addComponent(movableComponent)).isTrue()

            var proposedPose = Pose(Vector3(1f, 1f, 1f), Quaternion.Identity)
            val entityScale = Vector3.One * panelEntity.getScale()
            val rtMoveStartEvent =
                RtMoveEvent(
                    MoveEvent.MOVE_STATE_START,
                    Ray(Vector3(0f, 0f, 0f), Vector3(1f, 1f, 1f)),
                    Ray(Vector3(1f, 1f, 1f), Vector3(2f, 2f, 2f)),
                    proposedPose,
                    proposedPose,
                    entityScale,
                    entityScale,
                    session.scene.activitySpace.rtEntity,
                    updatedParent = null,
                    disposedEntity = null,
                )

            var rtMoveEndEvent =
                RtMoveEvent(
                    MoveEvent.MOVE_STATE_END,
                    Ray(Vector3(0f, 0f, 0f), Vector3(1f, 1f, 1f)),
                    Ray(Vector3(1f, 1f, 1f), Vector3(2f, 2f, 2f)),
                    proposedPose,
                    proposedPose,
                    entityScale,
                    entityScale,
                    session.scene.activitySpace.rtEntity,
                    updatedParent = null,
                    disposedEntity = null,
                )

            val rtMovableComponent = movableComponent.rtMovableComponent as FakeMovableComponent
            // Simulates a move start event from runtime.
            rtMovableComponent.onMoveEvent(rtMoveStartEvent)
            // Simulates a move end event from runtime.
            rtMovableComponent.onMoveEvent(rtMoveEndEvent)

            // Moving from (1, 3, 1) relative to the activity space to be relative to the anchor
            // which is (1, 3, 0) relative to the activity space. which results in an updated pose
            // of (0, 0, 1) relative to the anchor.The (-0.707f, 0f, 0f, 0.707f) Quaternion
            // represents a 90 rotation around the x-axis Which is expected when the panel is
            // rotated into the plane's reference space.
            var expectedPose = Pose(Vector3(0f, 0f, 1f), Quaternion(-0.707f, 0f, 0f, 0.707f))
            assertPose(panelEntity.getPose(), expectedPose)
            assertThat(panelEntity.parent).isInstanceOf(AnchorSpace::class.java)

            proposedPose = Pose(Vector3(1f, 4f, 1f), Quaternion.Identity)
            rtMoveEndEvent =
                RtMoveEvent(
                    MoveEvent.MOVE_STATE_END,
                    Ray(Vector3(0f, 0f, 0f), Vector3(1f, 1f, 1f)),
                    Ray(Vector3(1f, 1f, 1f), Vector3(2f, 2f, 2f)),
                    proposedPose,
                    proposedPose,
                    entityScale,
                    entityScale,
                    session.scene.activitySpace.rtEntity,
                    updatedParent = null,
                    disposedEntity = null,
                )

            // Simulates a move end event from runtime.
            rtMovableComponent.onMoveEvent(rtMoveEndEvent)

            // Moving to (1, 4, 1) relative to the activity space. This should pull the entity away
            // from the anchor and it should be reparented to the activity space.
            expectedPose = Pose(Vector3(1f, 4f, 1f), Quaternion.Identity)
            assertThat(panelEntity.getPose()).isEqualTo(expectedPose)
            assertThat(panelEntity.parent).isEqualTo(session.scene.activitySpace)
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    @Suppress("DEPRECATION")
    // TODO: b/494308962 Remove references to arcore-testing Fakes
    fun createAnchorable_resetsAndScaleToScenePoseAfterAnchoring() {
        createSession()
        return runTest(testDispatcher) {
            activityController.create().start().resume()

            val activitySpaceScale = Vector3(2f, 2f, 2f)
            val activitySpacePose = Pose(Vector3(-1f, -1f, 0f), Quaternion.Identity)
            session.scene.activitySpace.rtEntity.setPose(activitySpacePose)
            (session.scene.activitySpace.rtScenePose as FakeScenePose).activitySpaceScale =
                activitySpaceScale
            (session.scene.activitySpace.rtEntity as FakeActivitySpace).setScale(activitySpaceScale)
            (session.scene.perceptionSpace.rtScenePose as FakeScenePose).activitySpacePose =
                activitySpacePose.inverse

            val planeCenterPose = Pose(Vector3(0f, 2f, 0f), Quaternion.Identity)
            val plane =
                androidx.xr.arcore.testing.FakeRuntimePlane(
                    trackingState = TrackingState.TRACKING,
                    type = Plane.Type.HORIZONTAL_UPWARD_FACING,
                    label = Plane.Label.FLOOR,
                    extents = FloatSize2d(5.0f, 5.0f),
                    centerPose = planeCenterPose,
                )
            mFakePerceptionManager.addTrackable(plane)
            advanceUntilIdle()

            val movableComponent = MovableComponent.createAnchorable(session)
            val view = TextView(activity)

            val panelEntity =
                PanelEntity.create(
                    session,
                    view,
                    IntSize2d(720, 480),
                    "test",
                    parent = session.scene.activitySpace,
                )
            val entityScale = Vector3.One * 5f
            panelEntity.setScale(entityScale)
            assertThat(panelEntity.addComponent(movableComponent)).isTrue()

            var proposedPose = Pose(Vector3(.5f, .5f, .5f), Quaternion.Identity)
            val rtMoveStartEvent =
                RtMoveEvent(
                    MoveEvent.MOVE_STATE_START,
                    Ray(Vector3(0f, 0f, 0f), Vector3(1f, 1f, 1f)),
                    Ray(Vector3(1f, 1f, 1f), Vector3(2f, 2f, 2f)),
                    proposedPose,
                    proposedPose,
                    entityScale,
                    entityScale,
                    session.scene.activitySpace.rtEntity,
                    updatedParent = null,
                    disposedEntity = null,
                )

            var rtMoveEndEvent =
                RtMoveEvent(
                    MoveEvent.MOVE_STATE_END,
                    Ray(Vector3(0f, 0f, 0f), Vector3(1f, 1f, 1f)),
                    Ray(Vector3(1f, 1f, 1f), Vector3(2f, 2f, 2f)),
                    proposedPose,
                    proposedPose,
                    entityScale,
                    entityScale,
                    session.scene.activitySpace.rtEntity,
                    updatedParent = null,
                    disposedEntity = null,
                )

            val rtMovableComponent = movableComponent.rtMovableComponent as FakeMovableComponent
            // Simulates a move start event from runtime.
            rtMovableComponent.onMoveEvent(rtMoveStartEvent)
            // Simulates a move end event from runtime.
            rtMovableComponent.onMoveEvent(rtMoveEndEvent)

            // Moving from (1, 3, 1) relative to the activity space to be relative to the anchor
            // which is (1, 3, 0) relative to the activity space. which results in an updated
            // pose(0, 0, 1) relative to the anchor.The (-0.707f, 0f, 0f, 0.707f) Quaternion
            // represents a 90 rotation around the x-axis Which is expected when the panel is
            // rotated into the plane's reference space.
            var expectedPose = Pose(Vector3(0f, 0f, 1f), Quaternion(-0.707f, 0f, 0f, 0.707f))
            assertPose(panelEntity.getPose(), expectedPose)
            assertThat(panelEntity.parent).isInstanceOf(AnchorSpace::class.java)
            assertThat(panelEntity.getScale()).isEqualTo(activitySpaceScale.x * entityScale.x)

            proposedPose = Pose(Vector3(2f, 8f, 2f), Quaternion.Identity)
            rtMoveEndEvent =
                RtMoveEvent(
                    MoveEvent.MOVE_STATE_END,
                    Ray(Vector3(0f, 0f, 0f), Vector3(1f, 1f, 1f)),
                    Ray(Vector3(1f, 1f, 1f), Vector3(2f, 2f, 2f)),
                    proposedPose,
                    proposedPose,
                    entityScale,
                    entityScale,
                    panelEntity.rtEntity.parent!!,
                    updatedParent = null,
                    disposedEntity = null,
                )

            // Simulates a move end event from runtime.
            rtMovableComponent.onMoveEvent(rtMoveEndEvent)

            // Moving to (2, 8, 2) relative to the anchor entity. This translates to (1, 4, 1)
            // relative to the activity space.This should pull the entity away from the anchor and
            // it should be reparented to the activity space.
            expectedPose = Pose(Vector3(1f, 4f, 1f), Quaternion.Identity)
            assertThat(panelEntity.getPose()).isEqualTo(expectedPose)
            assertThat(panelEntity.parent).isEqualTo(session.scene.activitySpace)
            assertThat(panelEntity.getScale()).isEqualTo(entityScale.x)
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    @Suppress("DEPRECATION")
    // TODO: b/494308962 Remove references to arcore-testing Fakes
    fun createAnchorable_childOfEntity_resetsToActivityPoseAfterAnchoring() {
        createSession()
        return runTest(testDispatcher) {
            activityController.create().start().resume()

            val activitySpacePose = Pose(Vector3(-1f, -1f, 0f), Quaternion.Identity)
            session.scene.activitySpace.rtEntity.setPose(activitySpacePose)
            (session.scene.perceptionSpace.rtScenePose as FakeScenePose).activitySpacePose =
                activitySpacePose.inverse

            val planeCenterPose = Pose(Vector3(0f, 2f, 0f), Quaternion.Identity)
            val plane =
                androidx.xr.arcore.testing.FakeRuntimePlane(
                    trackingState = TrackingState.TRACKING,
                    type = Plane.Type.HORIZONTAL_UPWARD_FACING,
                    label = Plane.Label.FLOOR,
                    extents = FloatSize2d(5.0f, 5.0f),
                    centerPose = planeCenterPose,
                )
            mFakePerceptionManager.addTrackable(plane)
            advanceUntilIdle()

            val movableComponent = MovableComponent.createAnchorable(session)
            val view = TextView(activity)

            val panelEntity =
                PanelEntity.create(
                    session,
                    view,
                    IntSize2d(720, 480),
                    "test",
                    parent = session.scene.activitySpace,
                )
            assertThat(panelEntity.addComponent(movableComponent)).isTrue()

            // Create a parent entity whose pose is below the activity space pose.
            val parentPose = Pose(Vector3(0f, -1f, 0f), Quaternion.Identity)
            val parentEntity: Entity = Entity.create(session, "test", parentPose)
            panelEntity.parent = parentEntity

            var proposedPose = Pose(Vector3(1f, 1f, 1f), Quaternion.Identity)
            val entityScale = Vector3.One * panelEntity.getScale()
            val rtMoveStartEvent =
                RtMoveEvent(
                    MoveEvent.MOVE_STATE_START,
                    Ray(Vector3(0f, 0f, 0f), Vector3(1f, 1f, 1f)),
                    Ray(Vector3(1f, 1f, 1f), Vector3(2f, 2f, 2f)),
                    proposedPose,
                    proposedPose,
                    entityScale,
                    entityScale,
                    session.scene.activitySpace.rtEntity,
                    updatedParent = null,
                    disposedEntity = null,
                )

            var rtMoveEndEvent =
                RtMoveEvent(
                    MoveEvent.MOVE_STATE_END,
                    Ray(Vector3(0f, 0f, 0f), Vector3(1f, 1f, 1f)),
                    Ray(Vector3(1f, 1f, 1f), Vector3(2f, 2f, 2f)),
                    proposedPose,
                    proposedPose,
                    entityScale,
                    entityScale,
                    session.scene.activitySpace.rtEntity,
                    updatedParent = null,
                    disposedEntity = null,
                )

            val rtMovableComponent = movableComponent.rtMovableComponent as FakeMovableComponent
            // Simulates a move start event from runtime.
            rtMovableComponent.onMoveEvent(rtMoveStartEvent)
            // Simulates a move end event from runtime.
            rtMovableComponent.onMoveEvent(rtMoveEndEvent)

            // Moving from (1, 3, 1) relative to the activity space to be relative to the anchor
            // which is (1, 3, 0) relative to the activity space. which results in an updated pose
            // of (0, 0, 1) relative to the anchor.The (-0.707f, 0f, 0f, 0.707f) Quaternion
            // represents a 90 rotation around the x-axis Which is expected when the panel is
            // rotated into the plane's reference space.
            var expectedPose = Pose(Vector3(0f, 0f, 1f), Quaternion(-0.707f, 0f, 0f, 0.707f))
            assertPose(panelEntity.getPose(), expectedPose)
            assertThat(panelEntity.parent).isInstanceOf(AnchorSpace::class.java)

            proposedPose = Pose(Vector3(1f, 4f, 1f), Quaternion.Identity)
            rtMoveEndEvent =
                RtMoveEvent(
                    MoveEvent.MOVE_STATE_END,
                    Ray(Vector3(0f, 0f, 0f), Vector3(1f, 1f, 1f)),
                    Ray(Vector3(1f, 1f, 1f), Vector3(2f, 2f, 2f)),
                    proposedPose,
                    proposedPose,
                    entityScale,
                    entityScale,
                    session.scene.activitySpace.rtEntity,
                    updatedParent = null,
                    disposedEntity = null,
                )

            // Simulates a move end event from runtime.
            rtMovableComponent.onMoveEvent(rtMoveEndEvent)

            // Moving to (1, 4, 1) relative to the activity space. This should pull the entity away
            // from the anchor and it should be reparented to the activity space not the original
            // parent..
            expectedPose = Pose(Vector3(1f, 4f, 1f), Quaternion.Identity)
            assertThat(panelEntity.getPose()).isEqualTo(expectedPose)
            assertThat(panelEntity.parent).isEqualTo(session.scene.activitySpace)
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    @Suppress("DEPRECATION")
    // TODO: b/494308962 Remove references to arcore-testing Fakes
    fun createAnchorable_shouldDispose_disposesAnchorAfterUnparenting() {
        createSession()
        return runTest(testDispatcher) {
            activityController.create().start().resume()

            val activitySpacePose = Pose(Vector3(-1f, -1f, 0f), Quaternion.Identity)
            session.scene.activitySpace.rtEntity.setPose(activitySpacePose)
            (session.scene.perceptionSpace.rtScenePose as FakeScenePose).activitySpacePose =
                activitySpacePose.inverse

            val planeCenterPose = Pose(Vector3(0f, 2f, 0f), Quaternion.Identity)
            val plane =
                androidx.xr.arcore.testing.FakeRuntimePlane(
                    trackingState = TrackingState.TRACKING,
                    type = Plane.Type.HORIZONTAL_UPWARD_FACING,
                    label = Plane.Label.FLOOR,
                    extents = FloatSize2d(5.0f, 5.0f),
                    centerPose = planeCenterPose,
                )
            mFakePerceptionManager.addTrackable(plane)
            advanceUntilIdle()

            val movableComponent = MovableComponent.createAnchorable(session)
            val view = TextView(activity)

            val panelEntity =
                PanelEntity.create(
                    session,
                    view,
                    IntSize2d(720, 480),
                    "test",
                    parent = session.scene.activitySpace,
                )
            assertThat(panelEntity.addComponent(movableComponent)).isTrue()

            var proposedPose = Pose(Vector3(1f, 1f, 1f), Quaternion.Identity)
            val entityScale = Vector3.One * panelEntity.getScale()
            val rtMoveStartEvent =
                RtMoveEvent(
                    MoveEvent.MOVE_STATE_START,
                    Ray(Vector3(0f, 0f, 0f), Vector3(1f, 1f, 1f)),
                    Ray(Vector3(1f, 1f, 1f), Vector3(2f, 2f, 2f)),
                    proposedPose,
                    proposedPose,
                    entityScale,
                    entityScale,
                    session.scene.activitySpace.rtEntity,
                    updatedParent = null,
                    disposedEntity = null,
                )

            var rtMoveEndEvent =
                RtMoveEvent(
                    MoveEvent.MOVE_STATE_END,
                    Ray(Vector3(0f, 0f, 0f), Vector3(1f, 1f, 1f)),
                    Ray(Vector3(1f, 1f, 1f), Vector3(2f, 2f, 2f)),
                    proposedPose,
                    proposedPose,
                    entityScale,
                    entityScale,
                    session.scene.activitySpace.rtEntity,
                    updatedParent = null,
                    disposedEntity = null,
                )

            val rtMovableComponent = movableComponent.rtMovableComponent as FakeMovableComponent
            // Simulates a move start event from runtime.
            rtMovableComponent.onMoveEvent(rtMoveStartEvent)
            // Simulates a move end event from runtime.
            rtMovableComponent.onMoveEvent(rtMoveEndEvent)

            // Moving from (1, 3, 1) relative to the activity space to be relative to the anchor
            // which is (1, 3, 0) relative to the activity space. which results in an updated pose
            // of (0, 0, 1) relative to the anchor.The (-0.707f, 0f, 0f, 0.707f) Quaternion
            // represents a 90 rotation around the x-axis Which is expected when the panel is
            // rotated into the plane's reference space.
            var expectedPose = Pose(Vector3(0f, 0f, 1f), Quaternion(-0.707f, 0f, 0f, 0.707f))
            assertPose(panelEntity.getPose(), expectedPose)
            assertThat(panelEntity.parent).isInstanceOf(AnchorSpace::class.java)

            proposedPose = Pose(Vector3(1f, 4f, 1f), Quaternion.Identity)
            rtMoveEndEvent =
                RtMoveEvent(
                    MoveEvent.MOVE_STATE_END,
                    Ray(Vector3(0f, 0f, 0f), Vector3(1f, 1f, 1f)),
                    Ray(Vector3(1f, 1f, 1f), Vector3(2f, 2f, 2f)),
                    proposedPose,
                    proposedPose,
                    entityScale,
                    entityScale,
                    session.scene.activitySpace.rtEntity,
                    updatedParent = null,
                    disposedEntity = null,
                )

            // Simulates a move end event from runtime.
            rtMovableComponent.onMoveEvent(rtMoveEndEvent)

            // Moving to (1, 4, 1) relative to the activity space. This should pull the entity away
            // from the anchor and it should be reparented to the activity space.
            expectedPose = Pose(Vector3(1f, 4f, 1f), Quaternion.Identity)
            assertThat(panelEntity.getPose()).isEqualTo(expectedPose)
            assertThat(panelEntity.parent).isEqualTo(session.scene.activitySpace)

            // Verify that the anchor entity was disposed by checking that it is no longer in the
            // entity manager.
            assertThat(session.scene.entityRegistry.getEntitiesOfType(AnchorSpace::class.java).size)
                .isEqualTo(0)
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    @Suppress("DEPRECATION")
    // TODO: b/494308962 Remove references to arcore-testing Fakes
    fun createAnchorable_shouldDispose_doeNotDisposeIfAnchorHasChildren() {
        createSession()
        return runTest(testDispatcher) {
            activityController.create().start().resume()

            val activitySpacePose = Pose(Vector3(-1f, -1f, 0f), Quaternion.Identity)
            session.scene.activitySpace.rtEntity.setPose(activitySpacePose)
            (session.scene.perceptionSpace.rtScenePose as FakeScenePose).activitySpacePose =
                activitySpacePose.inverse

            val planeCenterPose = Pose(Vector3(0f, 2f, 0f), Quaternion.Identity)
            val plane =
                androidx.xr.arcore.testing.FakeRuntimePlane(
                    trackingState = TrackingState.TRACKING,
                    type = Plane.Type.HORIZONTAL_UPWARD_FACING,
                    label = Plane.Label.FLOOR,
                    extents = FloatSize2d(5.0f, 5.0f),
                    centerPose = planeCenterPose,
                )
            mFakePerceptionManager.addTrackable(plane)
            advanceUntilIdle()

            val movableComponent = MovableComponent.createAnchorable(session)
            val view = TextView(activity)

            val panelEntity =
                PanelEntity.create(
                    session,
                    view,
                    IntSize2d(720, 480),
                    "test",
                    parent = session.scene.activitySpace,
                )
            assertThat(panelEntity.addComponent(movableComponent)).isTrue()

            var proposedPose = Pose(Vector3(1f, 1f, 1f), Quaternion.Identity)
            val entityScale = Vector3.One * panelEntity.getScale()
            val rtMoveStartEvent =
                RtMoveEvent(
                    MoveEvent.MOVE_STATE_START,
                    Ray(Vector3(0f, 0f, 0f), Vector3(1f, 1f, 1f)),
                    Ray(Vector3(1f, 1f, 1f), Vector3(2f, 2f, 2f)),
                    proposedPose,
                    proposedPose,
                    entityScale,
                    entityScale,
                    session.scene.activitySpace.rtEntity,
                    updatedParent = null,
                    disposedEntity = null,
                )

            var rtMoveEndEvent =
                RtMoveEvent(
                    MoveEvent.MOVE_STATE_END,
                    Ray(Vector3(0f, 0f, 0f), Vector3(1f, 1f, 1f)),
                    Ray(Vector3(1f, 1f, 1f), Vector3(2f, 2f, 2f)),
                    proposedPose,
                    proposedPose,
                    entityScale,
                    entityScale,
                    session.scene.activitySpace.rtEntity,
                    updatedParent = null,
                    disposedEntity = null,
                )

            val rtMovableComponent = movableComponent.rtMovableComponent as FakeMovableComponent
            // Simulates a move start event from runtime.
            rtMovableComponent.onMoveEvent(rtMoveStartEvent)
            // Simulates a move end event from runtime.
            rtMovableComponent.onMoveEvent(rtMoveEndEvent)

            // Moving from (1, 3, 1) relative to the activity space to be relative to the anchor
            // which is (1, 3, 0) relative to the activity space. which results in an updated pose
            // of (0, 0, 1) relative to the anchor.The (-0.707f, 0f, 0f, 0.707f) Quaternion
            // represents a 90 rotation around the x-axis Which is expected when the panel is
            // rotated into the plane's reference space.
            var expectedPose = Pose(Vector3(0f, 0f, 1f), Quaternion(-0.707f, 0f, 0f, 0.707f))
            assertPose(panelEntity.getPose(), expectedPose)
            assertThat(panelEntity.parent).isInstanceOf(AnchorSpace::class.java)

            // Cache anchor entity and give it a child
            val anchorEntity = panelEntity.parent
            val childEntity = Entity.create(session, "test", Pose.Identity)
            childEntity.parent = anchorEntity

            proposedPose = Pose(Vector3(1f, 4f, 1f), Quaternion.Identity)
            rtMoveEndEvent =
                RtMoveEvent(
                    MoveEvent.MOVE_STATE_END,
                    Ray(Vector3(0f, 0f, 0f), Vector3(1f, 1f, 1f)),
                    Ray(Vector3(1f, 1f, 1f), Vector3(2f, 2f, 2f)),
                    proposedPose,
                    proposedPose,
                    entityScale,
                    entityScale,
                    session.scene.activitySpace.rtEntity,
                    updatedParent = null,
                    disposedEntity = null,
                )

            // Simulates a move end event from runtime.
            rtMovableComponent.onMoveEvent(rtMoveEndEvent)

            // Moving to (1, 4, 1) relative to the activity space. This should pull the entity away
            // from the anchor and it should be reparented to the activity space.
            expectedPose = Pose(Vector3(1f, 4f, 1f), Quaternion.Identity)
            assertThat(panelEntity.getPose()).isEqualTo(expectedPose)
            assertThat(panelEntity.parent).isEqualTo(session.scene.activitySpace)

            // Verify that the anchor entity has not been disposed by checking that it is still in
            // the entity manager.
            assertThat(session.scene.entityRegistry.getEntitiesOfType(AnchorSpace::class.java).size)
                .isEqualTo(1)
            anchorSpaceToDispose =
                session.scene.entityRegistry.getEntitiesOfType(AnchorSpace::class.java).first()
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    @Suppress("DEPRECATION")
    // TODO: b/494308962 Remove references to arcore-testing Fakes
    fun createAnchorable_nearPlane_callsSetPlanePoseWithNonNullPose() {
        createSession()
        return runTest(testDispatcher) {
            activityController.create().start().resume()

            val activitySpacePose = Pose(Vector3(-1f, -1f, 0f), Quaternion.Identity)
            session.scene.activitySpace.rtEntity.setPose(activitySpacePose)
            (session.scene.perceptionSpace.rtScenePose as FakeScenePose).activitySpacePose =
                activitySpacePose.inverse

            val planeCenterPose = Pose(Vector3(0f, 2f, 0f), Quaternion.Identity)
            val plane =
                androidx.xr.arcore.testing.FakeRuntimePlane(
                    trackingState = TrackingState.TRACKING,
                    type = Plane.Type.HORIZONTAL_UPWARD_FACING,
                    label = Plane.Label.FLOOR,
                    extents = FloatSize2d(5.0f, 5.0f),
                    centerPose = planeCenterPose,
                )
            mFakePerceptionManager.addTrackable(plane)
            advanceUntilIdle()

            val movableComponent = MovableComponent.createAnchorable(session)
            val view = TextView(activity)

            val panelEntity =
                PanelEntity.create(
                    session,
                    view,
                    IntSize2d(720, 480),
                    "test",
                    parent = session.scene.activitySpace,
                )
            assertThat(panelEntity.addComponent(movableComponent)).isTrue()

            val proposedPose = Pose(Vector3(1f, 1f, 1f), Quaternion.Identity)
            val entityScale = Vector3.One * panelEntity.getScale()
            val rtMoveStartEvent =
                RtMoveEvent(
                    MoveEvent.MOVE_STATE_START,
                    Ray(Vector3(0f, 0f, 0f), Vector3(1f, 1f, 1f)),
                    Ray(Vector3(1f, 1f, 1f), Vector3(2f, 2f, 2f)),
                    proposedPose,
                    proposedPose,
                    entityScale,
                    entityScale,
                    session.scene.activitySpace.rtEntity,
                    updatedParent = null,
                    disposedEntity = null,
                )

            val rtMovableComponent = movableComponent.rtMovableComponent as FakeMovableComponent
            // Simulates a move start event from runtime.
            rtMovableComponent.onMoveEvent(rtMoveStartEvent)

            // Verify that runtime movable component has had plane pose set with non-null pose
            assertThat(rtMovableComponent.setPlanePoseForMoveUpdatePoseCallCount).isEqualTo(1)
            assertThat(rtMovableComponent.lastPlanePose).isNotNull()
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    @Suppress("DEPRECATION")
    // TODO: b/494308962 Remove references to arcore-testing Fakes
    fun createAnchorable_awayFromPlane_callsSetPlanePoseWithNonNullPose() {
        createSession()
        return runTest(testDispatcher) {
            activityController.create().start().resume()

            val activitySpacePose = Pose(Vector3(-1f, -1f, 0f), Quaternion.Identity)
            session.scene.activitySpace.rtEntity.setPose(activitySpacePose)
            (session.scene.perceptionSpace.rtScenePose as FakeScenePose).activitySpacePose =
                activitySpacePose.inverse

            val planeCenterPose = Pose(Vector3(0f, 2f, 0f), Quaternion.Identity)
            val plane =
                androidx.xr.arcore.testing.FakeRuntimePlane(
                    trackingState = TrackingState.TRACKING,
                    type = Plane.Type.HORIZONTAL_UPWARD_FACING,
                    label = Plane.Label.FLOOR,
                    extents = FloatSize2d(5.0f, 5.0f),
                    centerPose = planeCenterPose,
                )
            mFakePerceptionManager.addTrackable(plane)
            advanceUntilIdle()

            val movableComponent = MovableComponent.createAnchorable(session)
            val view = TextView(activity)

            val panelEntity =
                PanelEntity.create(
                    session,
                    view,
                    IntSize2d(720, 480),
                    "test",
                    parent = session.scene.activitySpace,
                )
            assertThat(panelEntity.addComponent(movableComponent)).isTrue()

            // Put the proposed position at 5 above the origin. so it is far away from the plane.
            val proposedPose = Pose(Vector3(1f, 5f, 1f), Quaternion.Identity)
            val entityScale = Vector3.One * panelEntity.getScale()
            val rtMoveStartEvent =
                RtMoveEvent(
                    MoveEvent.MOVE_STATE_START,
                    Ray(Vector3(0f, 0f, 0f), Vector3(1f, 1f, 1f)),
                    Ray(Vector3(1f, 1f, 1f), Vector3(2f, 2f, 2f)),
                    proposedPose,
                    proposedPose,
                    entityScale,
                    entityScale,
                    session.scene.activitySpace.rtEntity,
                    updatedParent = null,
                    disposedEntity = null,
                )

            val rtMovableComponent = movableComponent.rtMovableComponent as FakeMovableComponent
            // Simulates a move start event from runtime.
            rtMovableComponent.onMoveEvent(rtMoveStartEvent)

            // Verify that runtime movable component has had plane pose set with null pose
            assertThat(rtMovableComponent.setPlanePoseForMoveUpdatePoseCallCount).isEqualTo(1)
            assertThat(rtMovableComponent.lastPlanePose).isNull()
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    @Suppress("DEPRECATION")
    // TODO: b/494308962 Remove references to arcore-testing Fakes
    fun createAnchorable_unsupportedEntityType_throwsIllegalArgumentException() {
        createSession()
        return runTest(testDispatcher) {
            activityController.create().start().resume()

            val activitySpacePose = Pose(Vector3(-1f, -1f, 0f), Quaternion.Identity)
            assertNotNull(session.scene.activitySpace.rtEntity).setPose(activitySpacePose)
            (session.scene.perceptionSpace.rtScenePose as FakeScenePose).activitySpacePose =
                activitySpacePose.inverse

            val planeCenterPose = Pose(Vector3(0f, 2f, 0f), Quaternion.Identity)
            val plane =
                androidx.xr.arcore.testing.FakeRuntimePlane(
                    trackingState = TrackingState.TRACKING,
                    type = Plane.Type.HORIZONTAL_UPWARD_FACING,
                    label = Plane.Label.FLOOR,
                    extents = FloatSize2d(5.0f, 5.0f),
                    centerPose = planeCenterPose,
                )
            mFakePerceptionManager.addTrackable(plane)
            advanceUntilIdle()

            val movableComponent = MovableComponent.createAnchorable(session)

            // Create a mock Entity that is not PanelEntity or GltfModelEntity
            val mockEntity = Entity.create(session, "test")
            assertTrue(mockEntity.addComponent(movableComponent))

            val proposedPose = Pose(Vector3(1f, 1f, 1f), Quaternion.Identity)
            val entityScale = Vector3.One * mockEntity.getScale()

            val rtMoveEndEvent =
                RtMoveEvent(
                    MoveEvent.MOVE_STATE_END,
                    Ray(Vector3(0f, 0f, 0f), Vector3(1f, 1f, 1f)),
                    Ray(Vector3(1f, 1f, 1f), Vector3(2f, 2f, 2f)),
                    proposedPose,
                    proposedPose,
                    entityScale,
                    entityScale,
                    checkNotNull(session.scene.activitySpace.rtEntity),
                    updatedParent = null,
                    disposedEntity = null,
                )

            val rtMovableComponent = movableComponent.rtMovableComponent as FakeMovableComponent

            // Expect an IllegalArgumentException because mockEntity is not a supported type.
            val exception =
                assertFailsWith<IllegalArgumentException> {
                    rtMovableComponent.onMoveEvent(rtMoveEndEvent)
                }

            assertThat(exception.message)
                .isEqualTo(
                    "Movable component can be applied to either a PanelEntity, GltfModelEntity, or MeshEntity"
                )
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun systemMovableGltfEntity_appliesMoveScaleOnlyWhenScaleInZ() {
        createSession()
        return runTest(testDispatcher) {
            activityController.create().start().resume()
            val gltfModel = GltfModel.create(session, Uri.parse("test.glb"))
            val gltfEntity = GltfModelEntity.create(session, gltfModel)
            gltfEntity.setScale(2.5f)

            val movableNoScaleInZ = MovableComponent.createSystemMovable(session, scaleInZ = false)
            assertThat(gltfEntity.addComponent(movableNoScaleInZ)).isTrue()

            val rtMovable = movableNoScaleInZ.rtMovableComponent as FakeMovableComponent
            val movedPose = Pose(Vector3(1f, 2f, -3f), Quaternion.Identity)
            rtMovable.onMoveEvent(
                RtMoveEvent(
                    MoveEvent.MOVE_STATE_ONGOING,
                    Ray(Vector3.Zero, Vector3.Forward),
                    Ray(Vector3.Zero, Vector3.Forward),
                    Pose.Identity,
                    movedPose,
                    Vector3.One,
                    Vector3.One,
                    checkNotNull(session.scene.activitySpace.rtEntity),
                    updatedParent = null,
                    disposedEntity = null,
                )
            )
            // Pose updates, while scaleInZ=false does NOT overwrite the entity's 2.5f resize scale!
            assertPose(gltfEntity.getPose(), movedPose)
            assertThat(gltfEntity.getScale()).isWithin(1e-5f).of(2.5f)

            // When scaleInZ=true, currentScale IS applied to the GltfModelEntity.
            gltfEntity.removeComponent(movableNoScaleInZ)
            val movableWithScaleInZ = MovableComponent.createSystemMovable(session, scaleInZ = true)
            assertThat(gltfEntity.addComponent(movableWithScaleInZ)).isTrue()
            val rtMovableScale = movableWithScaleInZ.rtMovableComponent as FakeMovableComponent
            rtMovableScale.onMoveEvent(
                RtMoveEvent(
                    MoveEvent.MOVE_STATE_ONGOING,
                    Ray(Vector3.Zero, Vector3.Forward),
                    Ray(Vector3.Zero, Vector3.Forward),
                    movedPose,
                    movedPose,
                    Vector3(2.5f, 2.5f, 2.5f),
                    Vector3(1.25f, 1.25f, 1.25f),
                    checkNotNull(session.scene.activitySpace.rtEntity),
                    updatedParent = null,
                    disposedEntity = null,
                )
            )
            assertThat(gltfEntity.getScale()).isWithin(1e-5f).of(1.25f)
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun systemMovableGltfEntity_moveEndWithUnchangedPose_doesNotSetPose() {
        createSession()
        return runTest(testDispatcher) {
            activityController.create().start().resume()
            val gltfModel = GltfModel.create(session, Uri.parse("test.glb"))
            val gltfEntity = GltfModelEntity.create(session, gltfModel)
            val movable = MovableComponent.createSystemMovable(session, scaleInZ = false)
            assertThat(gltfEntity.addComponent(movable)).isTrue()
            val entityPose = Pose(Vector3(4f, 5f, -6f), Quaternion.Identity)
            gltfEntity.setPose(entityPose)
            val lastMovePose = Pose(Vector3(1f, 2f, -3f), Quaternion.Identity)

            (movable.rtMovableComponent as FakeMovableComponent).onMoveEvent(
                systemMoveEvent(MoveEvent.MOVE_STATE_END, lastMovePose, lastMovePose)
            )

            assertPose(gltfEntity.getPose(), entityPose)
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun systemMovableGltfEntity_moveEndWithChangedPose_setsPose() {
        createSession()
        return runTest(testDispatcher) {
            activityController.create().start().resume()
            val gltfModel = GltfModel.create(session, Uri.parse("test.glb"))
            val gltfEntity = GltfModelEntity.create(session, gltfModel)
            val movable = MovableComponent.createSystemMovable(session, scaleInZ = false)
            assertThat(gltfEntity.addComponent(movable)).isTrue()
            val endPose = Pose(Vector3(1f, 2f, -3f), Quaternion.Identity)

            (movable.rtMovableComponent as FakeMovableComponent).onMoveEvent(
                systemMoveEvent(MoveEvent.MOVE_STATE_END, Pose.Identity, endPose)
            )

            assertPose(gltfEntity.getPose(), endPose)
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    @Suppress("DEPRECATION")
    // TODO: b/494308962 Remove references to arcore-testing Fakes
    fun createAnchorable_gltfEntityOverPlane_anchorsOnlyOnMoveEnd() {
        createSession()
        return runTest(testDispatcher) {
            activityController.create().start().resume()

            val activitySpacePose = Pose(Vector3(-1f, -1f, 0f), Quaternion.Identity)
            session.scene.activitySpace.rtEntity.setPose(activitySpacePose)
            (session.scene.perceptionSpace.rtScenePose as FakeScenePose).activitySpacePose =
                activitySpacePose.inverse
            val plane =
                androidx.xr.arcore.testing.FakeRuntimePlane(
                    trackingState = TrackingState.TRACKING,
                    type = Plane.Type.HORIZONTAL_UPWARD_FACING,
                    label = Plane.Label.FLOOR,
                    extents = FloatSize2d(5.0f, 5.0f),
                    centerPose = Pose(Vector3(0f, 2f, 0f), Quaternion.Identity),
                )
            mFakePerceptionManager.addTrackable(plane)
            advanceUntilIdle()

            val gltfModel = GltfModel.create(session, Uri.parse("test.glb"))
            val gltfEntity = GltfModelEntity.create(session, gltfModel)
            val initialParent = gltfEntity.parent
            val movableComponent = MovableComponent.createAnchorable(session)
            assertThat(gltfEntity.addComponent(movableComponent)).isTrue()
            val rtMovableComponent = movableComponent.rtMovableComponent as FakeMovableComponent
            val proposedPose = Pose(Vector3(1f, 1f, 1f), Quaternion.Identity)

            // The runtime pauses a glTF move rather than ending it while a hand is still down,
            // e.g. during a two-handed scale, so the START and ONGOING events it emits until the
            // final release must not anchor the entity, even over a plane.
            rtMovableComponent.onMoveEvent(
                systemMoveEvent(MoveEvent.MOVE_STATE_START, proposedPose, proposedPose)
            )
            rtMovableComponent.onMoveEvent(
                systemMoveEvent(MoveEvent.MOVE_STATE_ONGOING, proposedPose, proposedPose)
            )
            assertThat(gltfEntity.parent).isEqualTo(initialParent)

            rtMovableComponent.onMoveEvent(
                systemMoveEvent(MoveEvent.MOVE_STATE_END, proposedPose, proposedPose)
            )
            assertThat(gltfEntity.parent).isInstanceOf(AnchorSpace::class.java)
            anchorSpaceToDispose = gltfEntity.parent as AnchorSpace
        }
    }

    private fun systemMoveEvent(moveState: Int, previousPose: Pose, currentPose: Pose) =
        RtMoveEvent(
            moveState,
            Ray(Vector3.Zero, Vector3.Forward),
            Ray(Vector3.Zero, Vector3.Forward),
            previousPose,
            currentPose,
            Vector3.One,
            Vector3.One,
            checkNotNull(session.scene.activitySpace.rtEntity),
            updatedParent = null,
            disposedEntity = null,
        )
}
