/*
 * Copyright 2025 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package androidx.xr.scenecore.spatial.core

import android.app.Activity
import android.os.SystemClock
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.testing.TestLifecycleOwner
import androidx.test.rule.GrantPermissionRule
import androidx.xr.arcore.Anchor
import androidx.xr.arcore.AnchorCreateSuccess
import androidx.xr.arcore.testing.ArCoreTestRule
import androidx.xr.runtime.Session
import androidx.xr.runtime.SessionCreateSuccess
import androidx.xr.runtime.math.Matrix4
import androidx.xr.runtime.math.Pose
import androidx.xr.runtime.math.Quaternion
import androidx.xr.runtime.math.Vector3
import androidx.xr.runtime.testing.math.assertPose
import androidx.xr.runtime.testing.math.assertRotation
import androidx.xr.runtime.testing.math.assertVector3
import androidx.xr.scenecore.runtime.AnchorEntity
import androidx.xr.scenecore.runtime.GltfFeature
import androidx.xr.scenecore.runtime.NodeHolder
import androidx.xr.scenecore.runtime.Space
import androidx.xr.scenecore.runtime.impl.PerceptionSpaceScenePoseImpl
import androidx.xr.scenecore.testing.FakeScheduledExecutorService
import com.android.extensions.xr.ShadowXrExtensions
import com.android.extensions.xr.node.FakeCloseable
import com.android.extensions.xr.node.Node
import com.android.extensions.xr.node.NodeRepository
import com.google.common.truth.Truth
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.Assert
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Config.TARGET_SDK])
class AnchorEntityImplTest : SystemSpaceEntityImplTest() {
    override val xrExtensions = SpatialCoreXrExtensionsHolderProvider.extensionsLegacy
    private val anchorStateListener = mock<AnchorEntity.OnStateChangedListener>()
    override val activity: Activity =
        Robolectric.buildActivity(Activity::class.java).create().start().get()
    override val fakeExecutor = FakeScheduledExecutorService()
    override val sceneNodeRegistry = SceneNodeRegistry()

    @get:Rule
    val grantPermissionRule: GrantPermissionRule =
        GrantPermissionRule.grant("android.permission.SCENE_UNDERSTANDING")

    @get:Rule val arCoreTestRule = ArCoreTestRule()

    private lateinit var activitySpace: ActivitySpaceImpl

    override fun createEntity(node: Node): AndroidXrEntity {
        return AnchorEntityImpl.create(
            activity,
            node,
            activitySpace,
            xrExtensions,
            sceneNodeRegistry,
            fakeExecutor,
        )
    }

    private lateinit var session: Session

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun doBeforeEachTest() {
        val activityController = Robolectric.buildActivity(Activity::class.java)
        val activity = activityController.create().start().get()
        session =
            (runBlocking {
                    Session.create(
                        activity,
                        testDispatcher,
                        TestLifecycleOwner(Lifecycle.State.RESUMED),
                    )
                }
                    as SessionCreateSuccess)
                .session
        val taskNode = xrExtensions.createNode()
        activitySpace =
            ActivitySpaceImpl(
                taskNode,
                activity,
                xrExtensions,
                sceneNodeRegistry,
                { xrExtensions.getSpatialState(activity) },
                fakeExecutor,
            )
        val currentTimeMillis = 1000000000L
        SystemClock.setCurrentTimeMillis(currentTimeMillis)
        sceneNodeRegistry.addSystemSpaceScenePose(PerceptionSpaceScenePoseImpl(activitySpace))
    }

    /**
     * Returns the anchor entity impl. Used in the base SystemSpaceEntityImplTest to ensure that the
     * anchor entity complies with all the expected behaviors of a system space entity.
     */
    override val systemSpaceEntityImpl: SystemSpaceEntityImpl
        get() = createAnchorEntityWithArCoreAnchor()

    override val defaultFakeExecutor: FakeScheduledExecutorService
        get() = fakeExecutor

    override fun createChildAndroidXrEntity(): AndroidXrEntity {
        return createGltfEntity()
    }

    override val activitySpaceEntity: ActivitySpaceImpl
        get() = activitySpace

    private fun createGltfEntity(): GltfEntityImpl {
        val mockGltfFeature = mock<GltfFeature>()
        val activityController = Robolectric.buildActivity(Activity::class.java)
        val activity = activityController.create().start().get()

        val nodeHolder = NodeHolder<Node>(xrExtensions.createNode(), Node::class.java)
        whenever(mockGltfFeature.getNodeHolder()).thenReturn(nodeHolder)

        return GltfEntityImpl(
            activity,
            mockGltfFeature,
            activitySpace,
            xrExtensions,
            sceneNodeRegistry,
            fakeExecutor,
        )
    }

    private fun createAnchorEntityWithArCoreAnchor(): AnchorEntityImpl {
        return createAnchorEntityWithArCoreAnchorAndReturnBoth().first
    }

    private fun createAnchorEntityWithArCoreAnchorAndReturnBoth(): Pair<AnchorEntityImpl, Anchor> {
        val node = xrExtensions.createNode()
        val anchorEntity =
            AnchorEntityImpl.create(
                activity,
                node,
                activitySpace,
                xrExtensions,
                sceneNodeRegistry,
                fakeExecutor,
            )
        val anchor = (Anchor.create(session, Pose.Identity) as AnchorCreateSuccess).anchor
        anchorEntity.setAnchor(anchor)
        return Pair(anchorEntity, anchor)
    }

    private fun createUnanchoredAnchorEntity(): AnchorEntityImpl {
        val node = (xrExtensions).createNode()
        return AnchorEntityImpl.create(
            activity,
            node,
            activitySpace,
            xrExtensions,
            sceneNodeRegistry,
            fakeExecutor,
        )
    }

    @Test
    fun anchorEntityAddChildren_addsChildren() {
        val childEntity1 = createGltfEntity()
        val childEntity2 = createGltfEntity()
        val parentEntity = createAnchorEntityWithArCoreAnchor()

        parentEntity.addChild(childEntity1)

        Truth.assertThat(parentEntity.children).containsExactly(childEntity1)

        parentEntity.addChildren(listOf(childEntity2))

        Truth.assertThat(childEntity1.parent).isEqualTo(parentEntity)
        Truth.assertThat(childEntity2.parent).isEqualTo(parentEntity)
        Truth.assertThat(parentEntity.children).containsExactly(childEntity1, childEntity2)
    }

    @Test
    fun anchorEntitySetPose_throwsException() {
        val anchorEntity = createAnchorEntityWithArCoreAnchor()
        val pose = Pose()
        Assert.assertThrows(UnsupportedOperationException::class.java) {
            anchorEntity.setPose(pose)
        }
    }

    @Test
    fun anchorEntityGetPoseRelativeToParentSpace_throwsException() {
        val anchorEntity = createAnchorEntityWithArCoreAnchor()

        Assert.assertThrows(UnsupportedOperationException::class.java) {
            anchorEntity.getPose(Space.PARENT)
        }
    }

    @Test
    fun anchorEntityGetPoseRelativeToActivitySpace_returnsActivitySpacePose() {
        val anchorEntity = createAnchorEntityWithArCoreAnchor()

        assertPose(anchorEntity.getPose(Space.ACTIVITY), anchorEntity.activitySpacePose)
    }

    @Test
    fun anchorEntityGetPoseRelativeToRealWorldSpace_returnsPerceptionSpacePose() {
        val anchorEntity = createAnchorEntityWithArCoreAnchor()

        assertPose(anchorEntity.getPose(Space.REAL_WORLD), anchorEntity.getPoseInPerceptionSpace())
    }

    @Test
    fun anchorEntitySetScale_throwsException() {
        val anchorEntity = createAnchorEntityWithArCoreAnchor()
        val scale = Vector3(1f, 1f, 1f)
        Assert.assertThrows(UnsupportedOperationException::class.java) {
            anchorEntity.setScale(scale)
        }
    }

    @Test
    fun anchorEntityGetScale_throwsException() {
        val anchorEntity = createAnchorEntityWithArCoreAnchor()
        Assert.assertThrows(UnsupportedOperationException::class.java) { anchorEntity.getScale() }
    }

    @Test
    fun anchorEntityGetWorldSpaceScale_returnsIdentityScale() {
        val anchorEntity = createAnchorEntityWithArCoreAnchor()
        assertVector3(anchorEntity.worldSpaceScale, Vector3(1f, 1f, 1f))
    }

    @Test
    fun anchorEntityGetActivitySpaceScale_returnsInverseOfActivitySpace() {
        val activitySpaceScale = 5f
        activitySpace =
            ActivitySpaceImpl(
                xrExtensions.createNode(),
                activity,
                xrExtensions,
                sceneNodeRegistry,
                { xrExtensions.getSpatialState(activity) },
                fakeExecutor,
                unscaledGravityAlignedActivitySpace = false,
            )
        activitySpace.setPlatformReferenceSpaceTransform(Matrix4.fromScale(activitySpaceScale))
        val anchorEntity = createAnchorEntityWithArCoreAnchor()
        assertVector3(
            anchorEntity.activitySpaceScale,
            Vector3(1f / activitySpaceScale, 1f / activitySpaceScale, 1f / activitySpaceScale),
        )
    }

    @Test
    fun getActivitySpacePose_unanchored_returnsIdentityPose() {
        val anchorEntity = createUnanchoredAnchorEntity()
        val pose = Pose(Vector3(1f, 1f, 1f), Quaternion(0f, 1f, 0f, 1f))
        activitySpace.setPlatformReferenceSpaceTransform(Matrix4.Identity)
        anchorEntity.setPlatformReferenceSpaceTransform(Matrix4.fromPose(pose))

        assertPose(anchorEntity.activitySpacePose, Pose())
    }

    @Test
    fun getActivitySpacePose_noActivitySpacePlatformReferenceSpacePose_returnsIdentityPose() {
        val anchorEntity = createAnchorEntityWithArCoreAnchor()
        val pose = Pose(Vector3(1f, 1f, 1f), Quaternion(0f, 1f, 0f, 1f))
        anchorEntity.setPlatformReferenceSpaceTransform(Matrix4.fromPose(pose))
        assertPose(anchorEntity.activitySpacePose, Pose())
    }

    @Test
    fun getActivitySpacePose_noAnchorPlatformReferenceSpacePose_returnsIdentityPose() {
        val anchorEntity = createAnchorEntityWithArCoreAnchor()
        val pose = Pose(Vector3(1f, 1f, 1f), Quaternion(0f, 1f, 0f, 1f))
        activitySpace.setPlatformReferenceSpaceTransform(Matrix4.fromPose(pose))

        // anchorEntity.setPlatformReferenceSpacePose(..) is not called to set the underlying pose.
        assertPose(anchorEntity.activitySpacePose, Pose())
    }

    @Test
    fun getActivitySpacePose_whenAtSamePose_returnsIdentityPose() {
        val anchorEntity = createAnchorEntityWithArCoreAnchor()
        val pose = Pose(Vector3(1f, 1f, 1f), Quaternion(0f, 1f, 0f, 1f))
        activitySpace.setPlatformReferenceSpaceTransform(
            Matrix4.fromTrs(pose.translation, pose.rotation, Vector3(2f, 2f, 2f))
        )
        anchorEntity.setPlatformReferenceSpaceTransform(Matrix4.fromPose(pose))

        assertPose(anchorEntity.activitySpacePose, Pose())
    }

    @Test
    fun getActivitySpacePose_returnsDifferencePose() {
        val anchorEntity = createAnchorEntityWithArCoreAnchor()
        val pose = Pose(Vector3(1f, 1f, 1f), Quaternion(0f, 1f, 0f, 1f))
        activitySpace.setPlatformReferenceSpaceTransform(Matrix4.Identity)
        anchorEntity.setPlatformReferenceSpaceTransform(Matrix4.fromPose(pose))

        assertPose(anchorEntity.activitySpacePose, pose)
    }

    @Test
    fun getActivitySpacePose_withScaledAndRotatedActivitySpace_returnsDifferencePose() {
        val anchorEntity = createAnchorEntityWithArCoreAnchor()
        val activitySpaceQuaternion = Quaternion.fromEulerAngles(Vector3(0f, 0f, 90f))
        val pose = Pose(Vector3(1f, 1f, 1f), Quaternion.Identity)
        anchorEntity.setPlatformReferenceSpaceTransform(Matrix4.fromPose(pose))
        activitySpace.setPlatformReferenceSpaceTransform(
            Matrix4.fromTrs(
                Vector3(2f, 3f, 4f),
                activitySpaceQuaternion,
                /* scale= */ Vector3(2f, 2f, 2f),
            )
        )
        // A 90-degree rotation around the z axis is a clockwise rotation of the XY plane.
        // ActivitySpace ignores scale, so we calculate difference pose assuming scale 1.
        val expectedPose =
            Pose(Vector3(-2.0f, 1.0f, -3.0f), Quaternion.fromEulerAngles(Vector3(0f, 0f, -90f)))

        assertPose(anchorEntity.activitySpacePose, expectedPose)
    }

    @Test
    fun transformPoseTo_withActivitySpace_returnsTransformedPose() {
        val anchorEntity = createAnchorEntityWithArCoreAnchor()
        val pose = Pose(Vector3(1f, 2f, 3f), Quaternion.Identity)
        activitySpace.setPlatformReferenceSpaceTransform(Matrix4.Identity)
        anchorEntity.setPlatformReferenceSpaceTransform(Matrix4.fromPose(pose))

        val anchorOffset =
            Pose(Vector3(10f, 0f, 0f), Quaternion.fromEulerAngles(Vector3(0f, 0f, 90f)))
        val transformedPose = anchorEntity.transformPoseTo(anchorOffset, activitySpace)

        assertPose(
            transformedPose,
            Pose(Vector3(11f, 2f, 3f), Quaternion.fromEulerAngles(Vector3(0f, 0f, 90f))),
        )
    }

    @Test
    fun transformPoseTo_fromActivitySpaceChild_returnsAnchorSpacePose() {
        val anchorEntity = createAnchorEntityWithArCoreAnchor()
        val childEntity1 = createGltfEntity()
        val pose = Pose(Vector3(1f, 2f, 3f), Quaternion.Identity)
        val childPose = Pose(Vector3(-1f, -2f, -3f), Quaternion.Identity)

        activitySpace.setPlatformReferenceSpaceTransform(Matrix4.Identity)
        activitySpace.addChild(childEntity1)
        childEntity1.setPose(childPose)
        anchorEntity.setPlatformReferenceSpaceTransform(Matrix4.fromPose(pose))

        assertPose(
            activitySpace.transformPoseTo(Pose(), anchorEntity),
            Pose(Vector3(-1f, -2f, -3f), Quaternion.Identity),
        )

        val transformedPose = childEntity1.transformPoseTo(Pose(), anchorEntity)
        assertPose(transformedPose, Pose(Vector3(-2f, -4f, -6f), Quaternion.Identity))
    }

    @Test
    fun disposeAnchor_detachesAnchor() {
        val anchorEntityInfo = createAnchorEntityWithArCoreAnchorAndReturnBoth()
        val anchorEntity = anchorEntityInfo.first
        val anchor = anchorEntityInfo.second
        anchorEntity.setOnStateChangedListener(anchorStateListener)
        verify(anchorStateListener, never()).onStateChanged(AnchorEntity.State.ERROR)
        Truth.assertThat(anchorEntity.state).isEqualTo(AnchorEntity.State.ANCHORED)

        // Verify the parent of the anchor is the root node (ActivitySpace) before disposing it.
        val anchorNode = anchorEntity.getNode()
        val rootNode = activitySpace.getNode()
        Truth.assertThat(NodeRepository.getInstance().getParent(anchorNode)).isEqualTo(rootNode)
        Truth.assertThat(NodeRepository.getInstance().getAnchorId(anchorNode))
            .isEqualTo(anchor.anchorToken)

        // Dispose the entity and verify that the state was updated.
        anchorEntity.dispose()

        verify(anchorStateListener).onStateChanged(AnchorEntity.State.ERROR)
        Truth.assertThat(anchorEntity.state).isEqualTo(AnchorEntity.State.ERROR)
        Truth.assertThat(NodeRepository.getInstance().getParent(anchorNode)).isNull()
        Truth.assertThat(NodeRepository.getInstance().getAnchorId(anchorNode)).isNull()
    }

    @Test
    fun disposeAnchorTwice_callsCallbackOnce() {
        val anchorEntity = createAnchorEntityWithArCoreAnchor()
        anchorEntity.setOnStateChangedListener(anchorStateListener)
        verify(anchorStateListener, never()).onStateChanged(AnchorEntity.State.ERROR)

        // Dispose the entity and verify that the state was updated.
        anchorEntity.dispose()

        verify(anchorStateListener).onStateChanged(AnchorEntity.State.ERROR)

        // Dispose anchor again and verify onStateChanged was called only once.
        anchorEntity.dispose()

        verify(anchorStateListener).onStateChanged(AnchorEntity.State.ERROR)
    }

    @Test
    fun getScaleRelativeToParentSpace_throwsException() {
        val anchorEntity = createAnchorEntityWithArCoreAnchor()

        Assert.assertThrows(UnsupportedOperationException::class.java) {
            anchorEntity.getScale(Space.PARENT)
        }
    }

    @Test
    fun getScaleRelativeToActivitySpace_returnsActivitySpaceScale() {
        val anchorEntity = createAnchorEntityWithArCoreAnchor()

        assertVector3(anchorEntity.getScale(Space.ACTIVITY), anchorEntity.activitySpaceScale)
    }

    @Test
    fun getScaleRelativeToRealWorldSpace_returnsVector3One() {
        val anchorEntity = createAnchorEntityWithArCoreAnchor()

        assertVector3(anchorEntity.getScale(Space.REAL_WORLD), Vector3(1f, 1f, 1f))
    }

    @Test
    fun setAnchor_unanchoredAnchorEntity_updatesState() {
        val anchorEntity = createUnanchoredAnchorEntity()
        Truth.assertThat(anchorEntity).isNotNull()
        Truth.assertThat(anchorEntity.state).isEqualTo(AnchorEntity.State.UNANCHORED)
        Truth.assertThat(NodeRepository.getInstance().getName(anchorEntity.getNode()))
            .isEqualTo(AnchorEntityImpl.ANCHOR_NODE_NAME)
        Truth.assertThat(NodeRepository.getInstance().getAnchorId(anchorEntity.getNode())).isNull()
        Truth.assertThat(NodeRepository.getInstance().getParent(anchorEntity.getNode())).isNull()

        val anchor = (Anchor.create(session, Pose.Identity) as AnchorCreateSuccess).anchor
        anchorEntity.setAnchor(anchor)

        Truth.assertThat(anchorEntity.state).isEqualTo(AnchorEntity.State.ANCHORED)
        Truth.assertThat(NodeRepository.getInstance().getAnchorId(anchorEntity.getNode()))
            .isEqualTo(anchor.anchorToken)
        Truth.assertThat(NodeRepository.getInstance().getParent(anchorEntity.getNode()))
            .isEqualTo(activitySpace.getNode())
    }

    private fun createAnchorWithNullToken(): Anchor {
        val anchor = (Anchor.create(session, Pose.Identity) as AnchorCreateSuccess).anchor
        // Anchor.anchorToken reads the token from the runtime anchor, so clear it there.
        val runtimeAnchorField = Anchor::class.java.getDeclaredField("runtimeAnchor")
        runtimeAnchorField.isAccessible = true
        val runtimeAnchor = checkNotNull(runtimeAnchorField.get(anchor))
        val tokenField =
            generateSequence<Class<*>>(runtimeAnchor.javaClass) { it.superclass }
                .flatMap { it.declaredFields.asSequence() }
                .first { it.name == "anchorToken" }
        tokenField.isAccessible = true
        tokenField.set(runtimeAnchor, null)
        return anchor
    }

    @Test
    fun setAnchor_nullAnchorToken_updatesStateToErrorAndReturnsFalse() {
        val anchorEntity = createUnanchoredAnchorEntity()
        anchorEntity.setOnStateChangedListener(anchorStateListener)
        verify(anchorStateListener, never()).onStateChanged(AnchorEntity.State.ERROR)

        val anchor = createAnchorWithNullToken()
        Truth.assertThat(anchor.anchorToken).isNull()

        val result = anchorEntity.setAnchor(anchor)

        Truth.assertThat(result).isFalse()
        Truth.assertThat(anchorEntity.state).isEqualTo(AnchorEntity.State.ERROR)
        verify(anchorStateListener).onStateChanged(AnchorEntity.State.ERROR)
        Truth.assertThat(NodeRepository.getInstance().getAnchorId(anchorEntity.getNode())).isNull()
        Truth.assertThat(NodeRepository.getInstance().getParent(anchorEntity.getNode())).isNull()
    }

    @Test
    fun setAnchor_withKeyEntityChild_subscribesOnAnchoredAndUnsubscribesOnDispose() {
        val runtimeSceneNodeRegistry = SceneNodeRegistry()
        ShadowXrExtensions.extract(xrExtensions).setApiVersion(2)
        val runtime =
            SpatialSceneRuntime.create(
                activity,
                fakeExecutor,
                xrExtensions,
                runtimeSceneNodeRegistry,
            )
        try {
            val anchorEntity = runtime.createAnchorEntity()
            val childEntity = runtime.createEntity(Pose(), "child", anchorEntity)
            runtime.keyEntity = childEntity

            Truth.assertThat(anchorEntity.state).isEqualTo(AnchorEntity.State.UNANCHORED)
            Truth.assertThat(runtime.keyEntityTransformCloseable).isNull()

            val anchor = (Anchor.create(session, Pose.Identity) as AnchorCreateSuccess).anchor
            Truth.assertThat(anchorEntity.setAnchor(anchor)).isTrue()

            Truth.assertThat(anchorEntity.state).isEqualTo(AnchorEntity.State.ANCHORED)
            val closeable = runtime.keyEntityTransformCloseable as FakeCloseable
            Truth.assertThat(closeable.isClosed).isFalse()

            anchorEntity.dispose()

            Truth.assertThat(anchorEntity.state).isEqualTo(AnchorEntity.State.ERROR)
            Truth.assertThat(closeable.isClosed).isTrue()
            Truth.assertThat(runtime.keyEntityTransformCloseable).isNull()
        } finally {
            runtime.destroy()
            ShadowXrExtensions.extract(xrExtensions).setApiVersion(1)
        }
    }

    @Test
    fun setAnchor_withKeyEntityChild_skipsUnresolvedAnchorPoseAndSetsHintWhenResolved() {
        val runtimeSceneNodeRegistry = SceneNodeRegistry()
        ShadowXrExtensions.extract(xrExtensions).setApiVersion(2)
        val runtime =
            SpatialSceneRuntime.create(
                activity,
                fakeExecutor,
                xrExtensions,
                runtimeSceneNodeRegistry,
            )
        try {
            var setCount = 0
            var capturedPosition: android.extensions.xr.node.Vec3? = null
            var capturedRotation: android.extensions.xr.node.Quatf? = null
            runtime.setSpatialContinuityHintCallback = { _, position, rotation ->
                capturedPosition = position
                capturedRotation = rotation
                setCount++
            }

            // Resolve activitySpace's platform reference pose while leaving anchorEntity's
            // platform reference pose unresolved.
            (runtime.activitySpace as ActivitySpaceImpl).setPlatformReferenceSpaceTransform(
                Matrix4.fromPose(Pose(Vector3(1f, 2f, -1.75f), Quaternion.Identity))
            )

            val anchorEntity = runtime.createAnchorEntity() as AnchorEntityImpl
            val childEntity =
                runtime.createEntity(
                    Pose(Vector3(0.4f, -0.2f, 0.5f), Quaternion.Identity),
                    "child",
                    anchorEntity,
                )
            runtime.keyEntity = childEntity

            val anchor = (Anchor.create(session, Pose.Identity) as AnchorCreateSuccess).anchor
            Truth.assertThat(anchorEntity.setAnchor(anchor)).isTrue()

            // Synchronously inside setAnchor, anchorEntity.poseInPlatformReferenceSpace is still
            // null so no bogus identity-origin hint should be published.
            Truth.assertThat(anchorEntity.state).isEqualTo(AnchorEntity.State.ANCHORED)
            Truth.assertThat(anchorEntity.poseInPlatformReferenceSpace).isNull()
            Truth.assertThat(runtime.keyEntityTransformCloseable).isNotNull()
            Truth.assertThat(setCount).isEqualTo(0)

            // Once anchorEntity's platform reference pose resolves, assigning another child under
            // the anchor synchronously publishes its resolved real-world pose.
            anchorEntity.setPlatformReferenceSpaceTransform(
                Matrix4.fromPose(Pose(Vector3(3f, 4f, -2f), Quaternion.Identity))
            )
            val secondChild =
                runtime.createEntity(
                    Pose(Vector3(0.25f, 0.5f, -0.75f), Quaternion.Identity),
                    "second_child",
                    anchorEntity,
                )
            val expectedWorldPose = secondChild.getPose(Space.REAL_WORLD)

            runtime.keyEntity = secondChild

            Truth.assertThat(setCount).isEqualTo(1)
            val position = checkNotNull(capturedPosition)
            val rotation = checkNotNull(capturedRotation)
            assertVector3(
                Vector3(position.x, position.y, position.z),
                expectedWorldPose.translation,
            )
            assertRotation(
                Quaternion(rotation.x, rotation.y, rotation.z, rotation.w),
                expectedWorldPose.rotation,
            )
        } finally {
            runtime.destroy()
            ShadowXrExtensions.extract(xrExtensions).setApiVersion(1)
        }
    }

    @Test
    fun setPlatformReferenceSpaceTransform_ignoresScale() {
        val anchorEntity = createAnchorEntityWithArCoreAnchor()
        anchorEntity.setPlatformReferenceSpaceTransform(Matrix4.fromScale(3.3f))

        assertVector3(anchorEntity.activitySpaceScale, Vector3.One)
        assertVector3(anchorEntity.worldSpaceScale, Vector3.One)
        assertVector3(anchorEntity.getScale(Space.ACTIVITY), Vector3.One)
        assertVector3(anchorEntity.getScale(Space.REAL_WORLD), Vector3.One)
    }

    @Test
    fun childEntitySetScale_withIntermediateAnchorTransformScale_preservesScale() {
        val anchorEntity = createAnchorEntityWithArCoreAnchor()
        val childEntity = createGltfEntity()
        anchorEntity.addChild(childEntity)

        // Simulate an intermediate NodeTransform update where AnchorNode temporarily inherits
        // activitySpace.node's inverse scale before SpaceFlinger resolves the anchor token.
        anchorEntity.setPlatformReferenceSpaceTransform(Matrix4.fromScale(0.326f))

        val targetScale = Vector3(0.3f, 0.3f, 0.3f)
        childEntity.setScale(targetScale, Space.REAL_WORLD)

        assertVector3(childEntity.getScale(Space.PARENT), targetScale)
        assertVector3(childEntity.getScale(Space.ACTIVITY), targetScale)
        assertVector3(childEntity.getScale(Space.REAL_WORLD), targetScale)
    }

    @Test
    fun childEntitySetScale_withScaledActivitySpace_dividesActivityScaleByActivitySpaceScale() {
        activitySpace =
            ActivitySpaceImpl(
                xrExtensions.createNode(),
                activity,
                xrExtensions,
                sceneNodeRegistry,
                { xrExtensions.getSpatialState(activity) },
                fakeExecutor,
                unscaledGravityAlignedActivitySpace = false,
            )
        activitySpace.setPlatformReferenceSpaceTransform(Matrix4.fromScale(2f))
        val anchorEntity = createAnchorEntityWithArCoreAnchor()
        val childEntity = createGltfEntity()
        anchorEntity.addChild(childEntity)

        anchorEntity.setPlatformReferenceSpaceTransform(Matrix4.fromScale(0.326f))

        val childScale = Vector3(0.5f, 0.5f, 0.5f)
        childEntity.setScale(childScale, Space.REAL_WORLD)

        assertVector3(childEntity.getScale(Space.PARENT), childScale)
        assertVector3(childEntity.getScale(Space.REAL_WORLD), childScale)
        assertVector3(childEntity.getScale(Space.ACTIVITY), Vector3(0.25f, 0.25f, 0.25f))
    }
}
