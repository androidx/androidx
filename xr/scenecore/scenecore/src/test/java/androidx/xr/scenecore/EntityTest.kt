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

@file:Suppress("DEPRECATION")
@file:kotlin.OptIn(androidx.xr.scenecore.ExperimentalGltfAnimationApi::class)

package androidx.xr.scenecore

import android.content.Intent
import android.os.Build
import android.os.Looper
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.annotation.RequiresApi
import androidx.test.filters.SdkSuppress
import androidx.xr.arcore.RenderViewpoint
import androidx.xr.runtime.Config
import androidx.xr.runtime.DeviceTrackingMode
import androidx.xr.runtime.PlaneTrackingMode
import androidx.xr.runtime.Session
import androidx.xr.runtime.SessionCreateSuccess
import androidx.xr.runtime.math.BoundingBox
import androidx.xr.runtime.math.FloatSize2d
import androidx.xr.runtime.math.FloatSize3d
import androidx.xr.runtime.math.IntSize2d
import androidx.xr.runtime.math.Pose
import androidx.xr.runtime.math.Vector2
import androidx.xr.runtime.math.Vector3
import androidx.xr.scenecore.runtime.Entity as RtEntity
import androidx.xr.scenecore.runtime.NodeHolder
import androidx.xr.scenecore.runtime.PanelEntity as RtPanelEntity
import androidx.xr.scenecore.runtime.PerceivedResolutionResult as RtPerceivedResolutionResult
import androidx.xr.scenecore.runtime.PixelDimensions as RtPixelDimensions
import androidx.xr.scenecore.runtime.RenderingRuntime
import androidx.xr.scenecore.runtime.SceneRuntime
import androidx.xr.scenecore.runtime.SurfaceEntity as RtSurfaceEntity
import androidx.xr.scenecore.testing.FakeActivityPanelEntity
import androidx.xr.scenecore.testing.FakeAnchorEntity
import androidx.xr.scenecore.testing.FakeGltfModelResource
import androidx.xr.scenecore.testing.FakePanelEntity
import androidx.xr.scenecore.testing.GltfModelEntityTester
import androidx.xr.scenecore.testing.MemoryUtils
import androidx.xr.scenecore.testing.SceneCoreTestRule
import androidx.xr.scenecore.testing.SurfaceEntityTester
import androidx.xr.scenecore.testing.TestGltfAnimation
import com.android.extensions.xr.XrExtensions
import com.google.common.truth.Truth.assertThat
import java.lang.ref.WeakReference
import java.nio.file.Paths
import kotlin.test.assertFailsWith
import kotlin.time.Duration.Companion.seconds
import kotlin.time.toJavaDuration
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowLooper

// TODO: b/329902726 - Add a fake runtime and verify CPM integration.
// TODO: b/369199417 - Update EntityTest once createGltfResourceAsync is default.
@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [org.robolectric.annotation.Config.TARGET_SDK])
class EntityTest {
    @Rule @JvmField val testRule = SceneCoreTestRule()

    private val activity =
        Robolectric.buildActivity(ComponentActivity::class.java).create().start().get()
    private lateinit var extensions: XrExtensions
    private lateinit var sceneRuntime: SceneRuntime
    private lateinit var renderingRuntime: RenderingRuntime
    private lateinit var entityRegistry: EntityRegistry
    private lateinit var session: Session
    private lateinit var renderViewpoint: RenderViewpoint
    private lateinit var activitySpace: ActivitySpace
    private lateinit var gltfModel: GltfModel
    private lateinit var gltfModelEntity: GltfModelEntity
    private lateinit var panelEntity: PanelEntity
    private lateinit var anchorSpace: AnchorSpace
    private lateinit var activityPanelEntity: ActivityPanelEntity
    private lateinit var entity: Entity
    private lateinit var surfaceEntity: SurfaceEntity
    private lateinit var surfaceEntityTester: SurfaceEntityTester

    private lateinit var gltfModelEntityTester: GltfModelEntityTester

    private class TestComponent(val canBeAttached: Boolean) : Component() {
        var onAttached: Int = 0
            private set

        var onDetached: Int = 0
            private set

        override fun onAttach(entity: Entity): Boolean {
            onAttached++
            return canBeAttached
        }

        override fun onDetach(entity: Entity) {
            onDetached++
        }
    }

    private open class FakeComponent(open val canBeAttached: Boolean) : Component() {
        var onAttached: Int = 0
            private set

        var onDetached: Int = 0
            private set

        override fun onAttach(entity: Entity): Boolean {
            onAttached++
            return canBeAttached
        }

        override fun onDetach(entity: Entity) {
            onDetached++
        }
    }

    private class SubtypeFakeComponent(override val canBeAttached: Boolean) :
        FakeComponent(canBeAttached)

    /** Records the surface options passed to [RenderingRuntime.createSurfaceEntity]. */
    private class SurfaceOptionsRecordingRuntime(private val delegate: RenderingRuntime) :
        RenderingRuntime by delegate {
        var surfaceProtection: Int? = null
            private set

        var superSampling: Int? = null
            private set

        override fun createSurfaceEntity(
            stereoMode: Int,
            mediaBlendingMode: Int,
            pose: Pose,
            shape: RtSurfaceEntity.Shape,
            surfaceProtection: Int,
            superSampling: Int,
            parentEntity: RtEntity?,
        ): RtSurfaceEntity {
            this.surfaceProtection = surfaceProtection
            this.superSampling = superSampling
            return delegate.createSurfaceEntity(
                stereoMode,
                mediaBlendingMode,
                pose,
                shape,
                surfaceProtection,
                superSampling,
                parentEntity,
            )
        }
    }

    @RequiresApi(Build.VERSION_CODES.O)
    @Before
    fun setUp(): Unit = runBlocking {
        val testDispatcher = StandardTestDispatcher()
        val result = Session.create(activity, testDispatcher)

        assertThat(result).isInstanceOf(SessionCreateSuccess::class.java)

        session = (result as SessionCreateSuccess).session
        extensions = XrExtensions()
        sceneRuntime = session.sceneRuntime
        renderingRuntime = session.renderingRuntime
        session.configure(
            Config.Builder()
                .setPlaneTracking(PlaneTrackingMode.HORIZONTAL_AND_VERTICAL)
                .setDeviceTracking(DeviceTrackingMode.SPATIAL)
                .build()
        )
        renderViewpoint = RenderViewpoint.left(session)
        entityRegistry = session.scene.entityRegistry
        activitySpace = session.scene.activitySpace
        gltfModel = GltfModel.create(session, Paths.get("test.glb"))
        gltfModelEntity =
            GltfModelEntity.create(
                sceneRuntime,
                renderingRuntime,
                entityRegistry,
                gltfModel,
                parent = session.scene.activitySpace,
            )
        gltfModelEntityTester = testRule.createTester<GltfModelEntityTester>(gltfModelEntity)
        panelEntity =
            PanelEntity.create(
                session,
                view = TextView(activity),
                pixelDimensions = IntSize2d(720, 480),
                name = "test",
                parent = session.scene.activitySpace,
            )
        anchorSpace =
            AnchorSpace.create(
                session,
                FloatSize2d(),
                PlaneOrientation.ALL,
                PlaneSemanticType.ALL,
                10.seconds.toJavaDuration(),
            )
        activityPanelEntity =
            ActivityPanelEntity.create(
                session,
                IntSize2d(640, 480),
                "test",
                parent = session.scene.activitySpace,
            )
        entity = Entity.create(session, "test")
        surfaceEntity =
            SurfaceEntity.create(
                session,
                Pose.Identity,
                SurfaceEntity.Shape.Quad(FloatSize2d(1.0f, 1.0f)),
                SurfaceEntity.StereoMode.SIDE_BY_SIDE,
                parent = session.scene.activitySpace,
            )
        surfaceEntityTester = testRule.createTester<SurfaceEntityTester>(surfaceEntity)
    }

    @Test
    fun allEntity_disposeAndCreateWithNullParent_callsRuntimeEntityImplSetParent() {
        activityPanelEntity.dispose()

        gltfModelEntity.dispose()

        entity.dispose()

        panelEntity.dispose()

        surfaceEntity.dispose()

        activityPanelEntity =
            ActivityPanelEntity.create(session, IntSize2d(640, 480), "test", parent = null)
        gltfModelEntity =
            GltfModelEntity.create(
                sceneRuntime,
                renderingRuntime,
                entityRegistry,
                gltfModel,
                parent = null,
            )
        entity = Entity.create(session, "test", parent = null)
        panelEntity =
            PanelEntity.create(
                session,
                view = TextView(activity),
                pixelDimensions = IntSize2d(720, 480),
                name = "test",
                parent = null,
            )
        surfaceEntity =
            SurfaceEntity.create(
                session,
                Pose.Identity,
                SurfaceEntity.Shape.Quad(FloatSize2d(1.0f, 1.0f)),
                SurfaceEntity.StereoMode.SIDE_BY_SIDE,
                parent = null,
            )

        assertThat(activityPanelEntity.rtEntity.parent).isNull()
        assertThat(gltfModelEntity.rtEntity.parent).isNull()
        assertThat(entity.rtEntity.parent).isNull()
        assertThat(panelEntity.rtEntity.parent).isNull()
        assertThat(surfaceEntity.rtEntity.parent).isNull()

        panelEntity.dispose()

        panelEntity =
            PanelEntity.create(
                session,
                view = TextView(activity),
                dimensions = FloatSize2d(1f, 1f),
                name = "test",
                parent = null,
            )
        assertThat(panelEntity.rtEntity.parent).isNull()
    }

    @Test
    fun allEntity_disposeAndCreateWithNullParent_getPoseInParentSpace() {
        activityPanelEntity.dispose()

        gltfModelEntity.dispose()

        entity.dispose()

        panelEntity.dispose()

        surfaceEntity.dispose()

        activityPanelEntity =
            ActivityPanelEntity.create(session, IntSize2d(640, 480), "test", parent = null)
        gltfModelEntity =
            GltfModelEntity.create(
                sceneRuntime,
                renderingRuntime,
                entityRegistry,
                gltfModel,
                parent = null,
            )
        entity = Entity.create(session, "test", parent = null)
        panelEntity =
            PanelEntity.create(
                session,
                view = TextView(activity),
                pixelDimensions = IntSize2d(720, 480),
                name = "test",
                parent = null,
            )
        surfaceEntity =
            SurfaceEntity.create(
                session,
                Pose.Identity,
                SurfaceEntity.Shape.Quad(FloatSize2d(1.0f, 1.0f)),
                SurfaceEntity.StereoMode.SIDE_BY_SIDE,
                parent = null,
            )

        activityPanelEntity.getPose(Space.PARENT)
        gltfModelEntity.getPose(Space.PARENT)
        entity.getPose(Space.PARENT)
        panelEntity.getPose(Space.PARENT)
        surfaceEntity.getPose(Space.PARENT)
    }

    @Test
    fun allEntity_disposeAndCreateWithNullParent_getPoseInActivitySpace() {
        activityPanelEntity.dispose()

        gltfModelEntity.dispose()

        entity.dispose()

        panelEntity.dispose()

        surfaceEntity.dispose()

        activityPanelEntity =
            ActivityPanelEntity.create(session, IntSize2d(640, 480), "test", parent = null)
        gltfModelEntity =
            GltfModelEntity.create(
                sceneRuntime,
                renderingRuntime,
                entityRegistry,
                gltfModel,
                parent = null,
            )
        entity = Entity.create(session, "test", parent = null)
        panelEntity =
            PanelEntity.create(
                session,
                view = TextView(activity),
                pixelDimensions = IntSize2d(720, 480),
                name = "test",
                parent = null,
            )
        surfaceEntity =
            SurfaceEntity.create(
                session,
                Pose.Identity,
                SurfaceEntity.Shape.Quad(FloatSize2d(1.0f, 1.0f)),
                SurfaceEntity.StereoMode.SIDE_BY_SIDE,
                parent = null,
            )

        assertFailsWith<IllegalStateException> { activityPanelEntity.getPose(Space.ACTIVITY) }
        assertFailsWith<IllegalStateException> { gltfModelEntity.getPose(Space.ACTIVITY) }
        assertFailsWith<IllegalStateException> { entity.getPose(Space.ACTIVITY) }
        assertFailsWith<IllegalStateException> { panelEntity.getPose(Space.ACTIVITY) }
        assertFailsWith<IllegalStateException> { surfaceEntity.getPose(Space.ACTIVITY) }
    }

    @Test
    fun anchorSpaceCreateWithNullTimeout_passesNullToImpl() {
        anchorSpace =
            AnchorSpace.create(session, FloatSize2d(), PlaneOrientation.ALL, PlaneSemanticType.ALL)

        assertThat(anchorSpace).isNotNull()
    }

    @Test
    fun anchorSpace_planeTrackingDisabled_throwsIllegalStateException() {
        session.configure(Config.Builder().setPlaneTracking(PlaneTrackingMode.DISABLED).build())

        assertFailsWith<IllegalStateException> {
            AnchorSpace.create(session, FloatSize2d(), PlaneOrientation.ALL, PlaneSemanticType.ALL)
        }
    }

    @Test
    fun allEntitySetParent_callsRuntimeEntityImplSetParent() {
        panelEntity.parent = activitySpace
        gltfModelEntity.parent = activitySpace
        activityPanelEntity.parent = activitySpace

        assertThat(panelEntity.parent).isEqualTo(activitySpace)
        assertThat(panelEntity.rtEntity.parent).isEqualTo(activitySpace.rtEntity)
        assertThat(gltfModelEntity.parent).isEqualTo(activitySpace)
        assertThat(gltfModelEntity.rtEntity.parent).isEqualTo(activitySpace.rtEntity)
        assertThat(activityPanelEntity.parent).isEqualTo(activitySpace)
        assertThat(activityPanelEntity.rtEntity.parent).isEqualTo(activitySpace.rtEntity)
    }

    @Test
    fun allEntityGetParent_callsRuntimeEntityImplGetParent() {
        panelEntity.parent = activityPanelEntity
        gltfModelEntity.parent = panelEntity
        entity.parent = gltfModelEntity

        assertThat(activityPanelEntity.parent).isEqualTo(activitySpace)
        assertThat(activityPanelEntity.rtEntity.parent).isEqualTo(activitySpace.rtEntity)
        assertThat(panelEntity.parent).isEqualTo(activityPanelEntity)
        assertThat(panelEntity.rtEntity.parent).isEqualTo(activityPanelEntity.rtEntity)
        assertThat(gltfModelEntity.parent).isEqualTo(panelEntity)
        assertThat(gltfModelEntity.rtEntity.parent).isEqualTo(panelEntity.rtEntity)
        assertThat(entity.parent).isEqualTo(gltfModelEntity)
        assertThat(entity.rtEntity.parent).isEqualTo(gltfModelEntity.rtEntity)
    }

    @Test
    fun allEntityGetParent_nullParent_callsRuntimeEntityImplGetParent() {
        activityPanelEntity.parent = null
        panelEntity.parent = null
        gltfModelEntity.parent = null
        entity.parent = null

        assertThat(activityPanelEntity.parent).isNull()
        assertThat(activityPanelEntity.rtEntity.parent).isNull()
        assertThat(panelEntity.parent).isNull()
        assertThat(panelEntity.rtEntity.parent).isNull()
        assertThat(gltfModelEntity.parent).isNull()
        assertThat(gltfModelEntity.rtEntity.parent).isNull()
        assertThat(entity.parent).isNull()
        assertThat(entity.rtEntity.parent).isNull()
    }

    @Test
    fun allEntityAddChild_callsRuntimeEntityImplAddChild() {
        anchorSpace.addChild(panelEntity)
        panelEntity.addChild(gltfModelEntity)
        gltfModelEntity.addChild(activityPanelEntity)

        assertThat(panelEntity.parent).isEqualTo(anchorSpace)
        assertThat(panelEntity.rtEntity.parent).isEqualTo(anchorSpace.rtEntity)
        assertThat(gltfModelEntity.parent).isEqualTo(panelEntity)
        assertThat(gltfModelEntity.rtEntity.parent).isEqualTo(panelEntity.rtEntity)
        assertThat(activityPanelEntity.parent).isEqualTo(gltfModelEntity)
        assertThat(activityPanelEntity.rtEntity.parent).isEqualTo(gltfModelEntity.rtEntity)
    }

    @Test
    @Suppress("DEPRECATION") // TODO - b/415320653: Space.REAL_WORLD
    fun allEntitySetPose_allEntityGetPose_poseSetCorrectly() {
        val pose = Pose.Identity

        panelEntity.setPose(pose)
        gltfModelEntity.setPose(pose, Space.PARENT)
        assertThrows(UnsupportedOperationException::class.java) {
            anchorSpace.setPose(pose, Space.ACTIVITY)
        }
        activityPanelEntity.setPose(pose, Space.REAL_WORLD)

        assertThat(panelEntity.getPose()).isEqualTo(pose)
        assertThat(gltfModelEntity.getPose(Space.PARENT)).isEqualTo(pose)
        assertThat(anchorSpace.getPose(Space.ACTIVITY)).isEqualTo(pose)
        assertThat(activityPanelEntity.getPose(Space.REAL_WORLD)).isEqualTo(pose)
    }

    @Test
    fun allEntityGetActivitySpacePose_callsRuntimeEntityImplGetActivitySpacePose() {
        check(panelEntity.rtEntity.activitySpacePose == Pose.Identity)
        check(gltfModelEntity.rtEntity.activitySpacePose == Pose.Identity)
        check(anchorSpace.rtEntity.activitySpacePose == Pose.Identity)
        check(activityPanelEntity.rtEntity.activitySpacePose == Pose.Identity)
    }

    @Test
    fun allEntitySetAlpha_allEntityGetAlpha_alphaSetCorrectly() {
        val alpha = 0.1f

        panelEntity.setAlpha(alpha)
        gltfModelEntity.setAlpha(alpha)
        anchorSpace.setAlpha(alpha)
        activityPanelEntity.setAlpha(alpha)
        entity.setAlpha(alpha)
        activitySpace.setAlpha(alpha)

        assertThat(panelEntity.getAlpha()).isEqualTo(alpha)
        assertThat(gltfModelEntity.getAlpha()).isEqualTo(alpha)
        assertThat(anchorSpace.getAlpha()).isEqualTo(alpha)
        assertThat(activityPanelEntity.getAlpha()).isEqualTo(alpha)
        assertThat(entity.getAlpha()).isEqualTo(alpha)
        assertThat(activitySpace.getAlpha()).isEqualTo(alpha)
    }

    @Test
    fun getAlpha_inActivitySpace_isProductOfParentAndChildAlphas() {
        val parentAlpha1 = 1.0f
        val childAlphaInParentSpace = 0.8f
        val parent = entity
        val child = panelEntity
        parent.setAlpha(parentAlpha1)
        child.setAlpha(childAlphaInParentSpace)

        assertThat(parent.getAlpha(Space.ACTIVITY)).isEqualTo(parentAlpha1)
        assertThat(child.getAlpha(Space.ACTIVITY)).isEqualTo(childAlphaInParentSpace)

        parent.addChild(child)

        // Child's alpha in ACTIVITY space changes after attached to parent.
        assertThat(child.getAlpha(Space.ACTIVITY)).isEqualTo(parentAlpha1 * childAlphaInParentSpace)

        val parentAlpha2 = 0.5f
        parent.setAlpha(parentAlpha2)

        // Child's alpha changes after parent's alpha changed.
        assertThat(child.getAlpha(Space.ACTIVITY)).isEqualTo(parentAlpha2 * childAlphaInParentSpace)
    }

    @Test
    fun setAlpha_withValueGreaterThanOne_isClampedToOne() {
        val entity = entity
        entity.setAlpha(5.0f)
        assertThat(entity.getAlpha()).isEqualTo(1.0f)
    }

    @Test
    fun setAlpha_withNegativeValue_isClampedToZero() {
        val entity = panelEntity
        entity.setAlpha(-2.0f)
        assertThat(entity.getAlpha()).isEqualTo(0.0f)
    }

    @Test
    fun allEntitySetEnabled_callsRuntimeEntityImplSetHidden() {
        panelEntity.setEnabled(false)
        gltfModelEntity.setEnabled(false)
        anchorSpace.setEnabled(false)
        activityPanelEntity.setEnabled(true)
        entity.setEnabled(true)
        activitySpace.setEnabled(true)

        assertThat(panelEntity.rtEntity.isHidden(false)).isTrue()
        assertThat(gltfModelEntity.rtEntity.isHidden(false)).isTrue()
        assertThat(anchorSpace.rtEntity.isHidden(false)).isTrue()
        assertThat(activityPanelEntity.rtEntity.isHidden(false)).isFalse()
        assertThat(entity.isEnabled()).isTrue()
        assertThat(activitySpace.rtEntity.isHidden(false)).isFalse()
    }

    @Test
    @Suppress("DEPRECATION") // TODO - b/415320653: Space.REAL_WORLD
    fun allEntitySetScale_float_allEntityGetScale_scaleSetCorrectly() {
        val scale = 0.1f

        panelEntity.setScale(scale)
        gltfModelEntity.setScale(scale, Space.PARENT)

        // We expect this to raise an exception
        assertThrows(UnsupportedOperationException::class.java) {
            anchorSpace.setScale(scale, Space.ACTIVITY)
        }
        activityPanelEntity.setScale(scale, Space.REAL_WORLD)
        entity.setScale(scale)
        assertThrows(UnsupportedOperationException::class.java) { activitySpace.setScale(scale) }

        assertThat(panelEntity.getScale()).isEqualTo(scale)
        assertThat(gltfModelEntity.getScale(Space.PARENT)).isEqualTo(scale)
        assertThat(anchorSpace.getScale(Space.ACTIVITY)).isEqualTo(1f)
        assertThat(activityPanelEntity.getScale(Space.REAL_WORLD)).isEqualTo(scale)
        assertThat(entity.getScale()).isEqualTo(scale)
        assertThrows(IllegalArgumentException::class.java) { activitySpace.getScale() }
    }

    @Test
    @Suppress("DEPRECATION") // TODO - b/415320653: Space.REAL_WORLD
    fun allEntitySetScale_vector_allEntityGetScale_scaleSetCorrectly() {
        val scale = Vector3(0.1f, 0.1f, 0.1f)
        val sdkScale = 0.1f

        panelEntity.setScale(scale)
        gltfModelEntity.setScale(scale, Space.PARENT)

        // We expect this to raise an exception
        assertThrows(UnsupportedOperationException::class.java) {
            anchorSpace.setScale(scale, Space.ACTIVITY)
        }
        activityPanelEntity.setScale(scale, Space.REAL_WORLD)
        entity.setScale(scale)
        assertThrows(UnsupportedOperationException::class.java) { activitySpace.setScale(scale) }

        assertThat(panelEntity.getScale()).isEqualTo(sdkScale)
        assertThat(gltfModelEntity.getScale(Space.PARENT)).isEqualTo(sdkScale)
        assertThat(anchorSpace.getScale(Space.ACTIVITY)).isEqualTo(1.0f)
        assertThat(activityPanelEntity.getScale(Space.REAL_WORLD)).isEqualTo(sdkScale)
        assertThat(entity.getScale()).isEqualTo(sdkScale)
        assertThrows(IllegalArgumentException::class.java) { activitySpace.getScale() }
    }

    @Test
    @Suppress("DEPRECATION") // TODO - b/415320653: Space.REAL_WORLD
    fun allEntitySetScale_float_allEntityGetNonUniformScale_scaleSetCorrectly() {
        val scale = Vector3(0.1f, 0.1f, 0.1f)

        panelEntity.setScale(scale)
        gltfModelEntity.setScale(scale, Space.PARENT)

        // We expect this to raise an exception
        assertThrows(UnsupportedOperationException::class.java) {
            anchorSpace.setScale(scale, Space.ACTIVITY)
        }
        activityPanelEntity.setScale(scale, Space.REAL_WORLD)
        entity.setScale(scale)
        assertThrows(UnsupportedOperationException::class.java) { activitySpace.setScale(scale) }

        assertThat(panelEntity.getNonUniformScale()).isEqualTo(scale)
        assertThat(gltfModelEntity.getNonUniformScale(Space.PARENT)).isEqualTo(scale)
        assertThat(anchorSpace.getNonUniformScale(Space.ACTIVITY)).isEqualTo(Vector3.One)
        assertThat(activityPanelEntity.getNonUniformScale(Space.REAL_WORLD)).isEqualTo(scale)
        assertThat(entity.getNonUniformScale()).isEqualTo(scale)

        assertThrows(IllegalArgumentException::class.java) { activitySpace.getNonUniformScale() }
    }

    @Test
    @Suppress("DEPRECATION") // TODO - b/415320653: Space.REAL_WORLD
    fun allEntitySetScale_vector_allEntityGetNonUniformScale_scaleSetCorrectly() {
        val scale = Vector3(0.1f, 0.1f, 0.1f)

        panelEntity.setScale(scale)
        gltfModelEntity.setScale(scale, Space.PARENT)

        // We expect this to raise an exception
        assertThrows(UnsupportedOperationException::class.java) {
            anchorSpace.setScale(scale, Space.ACTIVITY)
        }
        activityPanelEntity.setScale(scale, Space.REAL_WORLD)
        entity.setScale(scale)
        assertThrows(UnsupportedOperationException::class.java) { activitySpace.setScale(scale) }

        assertThat(panelEntity.getNonUniformScale()).isEqualTo(scale)
        assertThat(gltfModelEntity.getNonUniformScale(Space.PARENT)).isEqualTo(scale)
        assertThat(anchorSpace.getNonUniformScale(Space.ACTIVITY)).isEqualTo(Vector3.One)
        assertThat(activityPanelEntity.getNonUniformScale(Space.REAL_WORLD)).isEqualTo(scale)
        assertThat(entity.getNonUniformScale()).isEqualTo(scale)
        assertThrows(IllegalArgumentException::class.java) { activitySpace.getNonUniformScale() }
    }

    @Test
    fun allEntityTransformPoseTo_callsRuntimeEntityImplTransformPoseTo() {
        val pose = Pose.Identity

        assertThat(panelEntity.rtEntity.transformPoseTo(pose, panelEntity.rtScenePose))
            .isEqualTo(pose)
        assertThat(gltfModelEntity.rtEntity.transformPoseTo(pose, panelEntity.rtScenePose))
            .isEqualTo(pose)
        assertThat(anchorSpace.rtEntity.transformPoseTo(pose, panelEntity.rtScenePose))
            .isEqualTo(pose)
        assertThat(activityPanelEntity.rtEntity.transformPoseTo(pose, panelEntity.rtScenePose))
            .isEqualTo(pose)
        assertThat(entity.transformPoseTo(pose, panelEntity)).isEqualTo(pose)
    }

    @Test
    fun allPanelEntitySetSizeInPixels_allPanelEntityGetSizeInPixels_correctSize() {
        val dimensions = IntSize2d(320, 240)
        val pixelDimensions = RtPixelDimensions(320, 240)
        val expectedPixelDimensions = pixelDimensions.toIntSize2d()
        panelEntity.sizeInPixels = dimensions
        activityPanelEntity.sizeInPixels = dimensions

        assertThat(panelEntity.sizeInPixels).isEqualTo(expectedPixelDimensions)
        assertThat(activityPanelEntity.sizeInPixels).isEqualTo(expectedPixelDimensions)
    }

    @Test
    fun panelEntityGetPerceivedResolution_callsRuntimeAndConverts() {
        // Arrange
        val runtimePixelDimensions = RtPixelDimensions(100, 200)
        val runtimeResult = RtPerceivedResolutionResult.Success(runtimePixelDimensions)
        (panelEntity.rtEntity as FakePanelEntity).setPerceivedResolution(runtimeResult)

        val result = panelEntity.getPerceivedResolution(renderViewpoint)
        assertThat(result).isInstanceOf(PerceivedResolutionResult.Success::class.java)
        val successResult = result as PerceivedResolutionResult.Success
        assertThat(successResult.perceivedResolution.width).isEqualTo(100)
        assertThat(successResult.perceivedResolution.height).isEqualTo(200)

        val runtimeResult2 = RtPerceivedResolutionResult.InvalidRenderViewpoint()
        (panelEntity.rtEntity as FakePanelEntity).setPerceivedResolution(runtimeResult2)
        assertThat(panelEntity.getPerceivedResolution(renderViewpoint))
            .isInstanceOf(PerceivedResolutionResult.InvalidRenderViewpoint::class.java)

        val runtimeResult3 = RtPerceivedResolutionResult.EntityTooClose()
        (panelEntity.rtEntity as FakePanelEntity).setPerceivedResolution(runtimeResult3)
        assertThat(panelEntity.getPerceivedResolution(renderViewpoint))
            .isInstanceOf(PerceivedResolutionResult.EntityTooClose::class.java)
    }

    @Test
    fun activityPanelEntityGetPerceivedResolution_callsRuntimeAndConverts() {
        // Arrange
        val runtimePixelDimensions = RtPixelDimensions(100, 200)
        val runtimeResult = RtPerceivedResolutionResult.Success(runtimePixelDimensions)
        (activityPanelEntity.rtEntity as FakeActivityPanelEntity).setPerceivedResolution(
            runtimeResult
        )

        val result = activityPanelEntity.getPerceivedResolution(renderViewpoint)
        assertThat(result).isInstanceOf(PerceivedResolutionResult.Success::class.java)
        val successResult = result as PerceivedResolutionResult.Success
        assertThat(successResult.perceivedResolution.width).isEqualTo(100)
        assertThat(successResult.perceivedResolution.height).isEqualTo(200)
    }

    @Test
    fun allEntityDispose_callsRuntimeEntityImplDispose() {
        gltfModelEntity.dispose()

        panelEntity.dispose()

        anchorSpace.dispose()

        activityPanelEntity.dispose()

        assertThat(gltfModelEntity.isDisposed).isTrue()
        assertThat(panelEntity.isDisposed).isTrue()
        assertThat(anchorSpace.isDisposed).isTrue()
        assertThat(activityPanelEntity.isDisposed).isTrue()
    }

    @Test
    fun activityPanelEntityLaunchActivity_callsImplLaunchActivity() {
        val launchIntent = Intent(activity.applicationContext, ComponentActivity::class.java)
        val rtEntity = activityPanelEntity.rtEntity as FakeActivityPanelEntity
        activityPanelEntity.startActivity(launchIntent)

        assertThat(rtEntity.launchIntent).isEqualTo(launchIntent)
    }

    @Test
    fun activityPanelEntityTransferActivity_callsImplMoveActivity() {
        activityPanelEntity.transferActivity(activity)

        assertThat((activityPanelEntity.rtEntity as FakeActivityPanelEntity).movedActivity)
            .isEqualTo(activity)
    }

    @Test
    fun mainPanelEntity_isMainPanelEntity() {
        val mainPanelEntity = session.scene.mainPanelEntity
        assertThat(mainPanelEntity.isMainPanelEntity).isTrue()
    }

    @Test
    fun mainPanelEntity_isSingleton() {
        val mainPanelEntity = session.scene.mainPanelEntity
        val mainPanelEntity2 = session.scene.mainPanelEntity

        assertThat(mainPanelEntity2).isSameInstanceAs(mainPanelEntity)
    }

    @Test
    fun entity_isCreated() {
        val entity = Entity.create(session, "test")
        assertThat(entity).isNotNull()
    }

    @Test
    fun entity_canSetPose_canGetPose() {
        val entity = Entity.create(session, "test")
        val setPose = Pose(Vector3(1f, 2f, 3f))
        entity.setPose(setPose)
        val pose = entity.getPose()

        assertThat(pose.translation.x).isEqualTo(setPose.translation.x)
        assertThat(pose.translation.y).isEqualTo(setPose.translation.y)
        assertThat(pose.translation.z).isEqualTo(setPose.translation.z)
    }

    @Test
    fun entity_canGetPoseInActivitySpace() {
        val entity = Entity.create(session, "test")
        val pose = Pose.Identity

        assertThat(entity.poseInActivitySpace).isEqualTo(pose)
    }

    @Test
    fun allEntity_addComponentInvokesOnAttach() {
        val component = TestComponent(true)

        assertThat(panelEntity.addComponent(component)).isTrue()
        assertThat(gltfModelEntity.addComponent(component)).isTrue()
        assertThat(anchorSpace.addComponent(component)).isTrue()
        assertThat(activityPanelEntity.addComponent(component)).isTrue()
    }

    @Test
    fun allEntity_addComponentFailsIfOnAttachFails() {
        val component = TestComponent(false)

        assertThat(panelEntity.addComponent(component)).isFalse()
        assertThat(gltfModelEntity.addComponent(component)).isFalse()
        assertThat(anchorSpace.addComponent(component)).isFalse()
        assertThat(activityPanelEntity.addComponent(component)).isFalse()
    }

    @Test
    fun allEntity_removeComponentInvokesOnDetach() {
        val component = TestComponent(true)

        assertThat(panelEntity.addComponent(component)).isTrue()

        panelEntity.removeComponent(component)

        assertThat(component.onDetached).isEqualTo(1)

        assertThat(gltfModelEntity.addComponent(component)).isTrue()

        gltfModelEntity.removeComponent(component)

        assertThat(component.onDetached).isEqualTo(2)

        assertThat(anchorSpace.addComponent(component)).isTrue()

        anchorSpace.removeComponent(component)

        assertThat(component.onDetached).isEqualTo(3)

        assertThat(activityPanelEntity.addComponent(component)).isTrue()

        activityPanelEntity.removeComponent(component)

        assertThat(component.onDetached).isEqualTo(4)
    }

    @Test
    fun allEntity_addingSameComponentTypeAgainSucceeds() {
        val component1 = TestComponent(true)
        val component2 = TestComponent(true)

        assertThat(panelEntity.addComponent(component1)).isTrue()
        assertThat(panelEntity.addComponent(component2)).isTrue()

        assertThat(gltfModelEntity.addComponent(component1)).isTrue()
        assertThat(gltfModelEntity.addComponent(component2)).isTrue()

        assertThat(anchorSpace.addComponent(component1)).isTrue()
        assertThat(anchorSpace.addComponent(component2)).isTrue()

        assertThat(activityPanelEntity.addComponent(component1)).isTrue()
        assertThat(activityPanelEntity.addComponent(component2)).isTrue()
    }

    @Test
    fun allEntity_addDifferentComponentTypesInvokesOnAttachOnAll() {
        val component1 = TestComponent(true)
        val component2 = FakeComponent(true)

        assertThat(panelEntity.addComponent(component1)).isTrue()
        assertThat(panelEntity.addComponent(component2)).isTrue()

        assertThat(gltfModelEntity.addComponent(component1)).isTrue()
        assertThat(gltfModelEntity.addComponent(component2)).isTrue()

        assertThat(anchorSpace.addComponent(component1)).isTrue()
        assertThat(anchorSpace.addComponent(component2)).isTrue()

        assertThat(activityPanelEntity.addComponent(component1)).isTrue()
        assertThat(activityPanelEntity.addComponent(component2)).isTrue()
    }

    @Test
    fun allEntity_removeAllComponentsInvokesOnDetachOnAll() {
        val component1 = TestComponent(true)
        val component2 = FakeComponent(true)

        assertThat(panelEntity.addComponent(component1)).isTrue()
        assertThat(panelEntity.addComponent(component2)).isTrue()

        panelEntity.removeAllComponents()

        assertThat(component1.onDetached).isEqualTo(1)
        assertThat(component2.onDetached).isEqualTo(1)

        assertThat(gltfModelEntity.addComponent(component1)).isTrue()
        assertThat(gltfModelEntity.addComponent(component2)).isTrue()

        gltfModelEntity.removeAllComponents()

        assertThat(component1.onDetached).isEqualTo(2)
        assertThat(component2.onDetached).isEqualTo(2)

        assertThat(anchorSpace.addComponent(component1)).isTrue()
        assertThat(anchorSpace.addComponent(component2)).isTrue()

        anchorSpace.removeAllComponents()

        assertThat(component1.onDetached).isEqualTo(3)
        assertThat(component2.onDetached).isEqualTo(3)

        assertThat(activityPanelEntity.addComponent(component1)).isTrue()
        assertThat(activityPanelEntity.addComponent(component2)).isTrue()

        activityPanelEntity.removeAllComponents()

        assertThat(component1.onDetached).isEqualTo(4)
        assertThat(component2.onDetached).isEqualTo(4)
    }

    @Test
    fun allEntity_addSameComponentMultipleTimesInvokesOnAttachMultipleTimes() {
        val component = TestComponent(true)

        assertThat(panelEntity.addComponent(component)).isTrue()
        assertThat(panelEntity.addComponent(component)).isTrue()
        assertThat(component.onAttached).isEqualTo(2)

        assertThat(gltfModelEntity.addComponent(component)).isTrue()
        assertThat(gltfModelEntity.addComponent(component)).isTrue()
        assertThat(component.onAttached).isEqualTo(4)

        assertThat(anchorSpace.addComponent(component)).isTrue()
        assertThat(anchorSpace.addComponent(component)).isTrue()
        assertThat(component.onAttached).isEqualTo(6)

        assertThat(activityPanelEntity.addComponent(component)).isTrue()
        assertThat(activityPanelEntity.addComponent(component)).isTrue()
        assertThat(component.onAttached).isEqualTo(8)
    }

    @Test
    fun allEntity_removeSameComponentMultipleTimesInvokesOnDetachOnce() {
        val component = TestComponent(true)

        assertThat(panelEntity.addComponent(component)).isTrue()

        panelEntity.removeComponent(component)
        panelEntity.removeComponent(component)
        assertThat(component.onDetached).isEqualTo(1)

        assertThat(gltfModelEntity.addComponent(component)).isTrue()

        gltfModelEntity.removeComponent(component)
        gltfModelEntity.removeComponent(component)

        assertThat(component.onDetached).isEqualTo(2)

        assertThat(anchorSpace.addComponent(component)).isTrue()

        anchorSpace.removeComponent(component)
        anchorSpace.removeComponent(component)

        assertThat(component.onDetached).isEqualTo(3)

        assertThat(activityPanelEntity.addComponent(component)).isTrue()

        activityPanelEntity.removeComponent(component)
        activityPanelEntity.removeComponent(component)

        assertThat(component.onDetached).isEqualTo(4)
    }

    @Test
    fun allEntity_disposeRemovesAllComponents() {
        val component = TestComponent(true)

        assertThat(panelEntity.addComponent(component)).isTrue()

        panelEntity.dispose()

        assertThat(component.onDetached).isEqualTo(1)

        assertThat(gltfModelEntity.addComponent(component)).isTrue()

        gltfModelEntity.dispose()

        assertThat(component.onDetached).isEqualTo(2)

        assertThat(anchorSpace.addComponent(component)).isTrue()

        anchorSpace.dispose()

        assertThat(component.onDetached).isEqualTo(3)

        assertThat(activityPanelEntity.addComponent(component)).isTrue()

        activityPanelEntity.dispose()

        assertThat(component.onDetached).isEqualTo(4)
    }

    @Test
    fun allEntity_getComponentsReturnsAttachedComponents() {
        val component1 = TestComponent(true)
        val component2 = FakeComponent(true)

        assertThat(panelEntity.addComponent(component1)).isTrue()
        assertThat(panelEntity.addComponent(component2)).isTrue()
        assertThat(panelEntity.getComponents()).containsExactly(component1, component2)

        assertThat(gltfModelEntity.addComponent(component1)).isTrue()
        assertThat(gltfModelEntity.addComponent(component2)).isTrue()
        assertThat(gltfModelEntity.getComponents()).containsExactly(component1, component2)

        assertThat(anchorSpace.addComponent(component1)).isTrue()
        assertThat(anchorSpace.addComponent(component2)).isTrue()
        assertThat(anchorSpace.getComponents()).containsExactly(component1, component2)

        assertThat(activityPanelEntity.addComponent(component1)).isTrue()
        assertThat(activityPanelEntity.addComponent(component2)).isTrue()
        assertThat(activityPanelEntity.getComponents()).containsExactly(component1, component2)
    }

    @Test
    fun getComponentsOfType_returnsAttachedComponents() {
        val component1 = TestComponent(true)
        val component2 = FakeComponent(true)
        val component3 = SubtypeFakeComponent(true)

        assertThat(panelEntity.addComponent(component1)).isTrue()
        assertThat(panelEntity.addComponent(component2)).isTrue()
        assertThat(panelEntity.addComponent(component3)).isTrue()
        assertThat(panelEntity.getComponentsOfType(FakeComponent::class.java))
            .containsExactly(component2, component3)
    }

    @Test
    fun surfaceEntity_setShapeWithSphereRadius() {
        surfaceEntity.stereoMode = SurfaceEntity.StereoMode.TOP_BOTTOM

        assertThat(surfaceEntity.stereoMode).isEqualTo(SurfaceEntity.StereoMode.TOP_BOTTOM)

        surfaceEntity.shape = SurfaceEntity.Shape.Sphere(1.0f)

        assertThat(surfaceEntity.shape).isInstanceOf(SurfaceEntity.Shape.Sphere::class.java)

        val shape = surfaceEntity.shape as SurfaceEntity.Shape.Sphere
        assertThat(shape.radius).isEqualTo(1.0f)
    }

    @Test
    fun surfaceEntity_getPerceivedResolution_callsRuntimeAndConverts() {
        // Arrange
        surfaceEntityTester.perceivedResolutionResult =
            PerceivedResolutionResult.Success(IntSize2d(100, 200))

        val scenecoreResult = surfaceEntity.getPerceivedResolution(renderViewpoint)
        assertThat(scenecoreResult).isInstanceOf(PerceivedResolutionResult.Success::class.java)
        val successResult = scenecoreResult as PerceivedResolutionResult.Success
        assertThat(successResult.perceivedResolution.width).isEqualTo(100)
        assertThat(successResult.perceivedResolution.height).isEqualTo(200)
    }

    @Test
    fun surfaceEntity_setShapeWithCornerRadius() {
        val quad = SurfaceEntity.Shape.Quad(FloatSize2d(1.0f, 1.0f), 0.5f)
        surfaceEntity.shape = quad

        assertThat(surfaceEntity.shape).isInstanceOf(SurfaceEntity.Shape.Quad::class.java)

        val shape = surfaceEntity.shape as SurfaceEntity.Shape.Quad
        assertThat(shape.cornerRadius).isEqualTo(0.5f)
    }

    @OptIn(ExperimentalSurfaceEntityCurvedRectApi::class)
    @Test
    fun surfaceEntity_setShapeWithCurvedRect() {
        val curvedRect =
            SurfaceEntity.Shape.CurvedRect(
                FloatSize2d(2.0f, 1.0f),
                arcDegrees = 180.0f,
                cornerRadius = 0.2f,
            )
        surfaceEntity.shape = curvedRect

        assertThat(surfaceEntity.shape).isEqualTo(curvedRect)
        assertThat(surfaceEntity.dimensions.width).isWithin(1e-5f).of((4.0 / Math.PI).toFloat())
        assertThat(surfaceEntity.dimensions.height).isWithin(1e-5f).of(1.0f)
        assertThat(surfaceEntity.dimensions.depth).isWithin(1e-5f).of((2.0 / Math.PI).toFloat())
    }

    @Test
    fun surfaceEntity_setBlendingMode_roundTrips() {
        assertThat(surfaceEntity.blendingMode).isEqualTo(SurfaceEntity.BlendingMode.TRANSPARENT)

        surfaceEntity.blendingMode = SurfaceEntity.BlendingMode.OPAQUE

        assertThat(surfaceEntity.blendingMode).isEqualTo(SurfaceEntity.BlendingMode.OPAQUE)
        assertThat((surfaceEntity.rtEntity as RtSurfaceEntity).mediaBlendingMode)
            .isEqualTo(RtSurfaceEntity.MediaBlendingMode.OPAQUE)
    }

    @Test
    fun surfaceEntityBuilder_build_usesDefaultValues() {
        val defaultEntity = SurfaceEntity.Builder(session).build()

        assertThat(defaultEntity.getPose()).isEqualTo(Pose.Identity)
        assertThat(defaultEntity.shape).isInstanceOf(SurfaceEntity.Shape.Quad::class.java)
        assertThat(defaultEntity.dimensions).isEqualTo(FloatSize3d(1.0f, 1.0f, 0.0f))
        assertThat(defaultEntity.stereoMode).isEqualTo(SurfaceEntity.StereoMode.MONO)
        assertThat(defaultEntity.blendingMode).isEqualTo(SurfaceEntity.BlendingMode.TRANSPARENT)
        assertThat(defaultEntity.parent).isNull()
    }

    @Test
    fun surfaceEntityBuilder_build_appliesSetValues() {
        val pose = Pose(Vector3(1.0f, 2.0f, 3.0f))
        val shape = SurfaceEntity.Shape.Quad(FloatSize2d(2.0f, 3.0f))

        val builtEntity =
            SurfaceEntity.Builder(session)
                .setPose(pose)
                .setShape(shape)
                .setStereoMode(SurfaceEntity.StereoMode.TOP_BOTTOM)
                .setSuperSampling(SurfaceEntity.SuperSampling.NONE)
                .setSurfaceProtection(SurfaceEntity.SurfaceProtection.PROTECTED)
                .setBlendingMode(SurfaceEntity.BlendingMode.OPAQUE)
                .setParent(activitySpace)
                .build()

        assertThat(builtEntity.getPose()).isEqualTo(pose)
        assertThat(builtEntity.shape).isSameInstanceAs(shape)
        assertThat(builtEntity.dimensions).isEqualTo(FloatSize3d(2.0f, 3.0f, 0.0f))
        assertThat(builtEntity.stereoMode).isEqualTo(SurfaceEntity.StereoMode.TOP_BOTTOM)
        assertThat(builtEntity.blendingMode).isEqualTo(SurfaceEntity.BlendingMode.OPAQUE)
        assertThat((builtEntity.rtEntity as RtSurfaceEntity).mediaBlendingMode)
            .isEqualTo(RtSurfaceEntity.MediaBlendingMode.OPAQUE)
        assertThat(builtEntity.parent).isEqualTo(activitySpace)
        assertThat(builtEntity.rtEntity.parent).isEqualTo(activitySpace.rtEntity)
    }

    @Test
    fun surfaceEntityBuilder_build_passesSurfaceOptionsToRuntime() {
        val recordingRuntime = SurfaceOptionsRecordingRuntime(renderingRuntime)

        SurfaceEntity.Builder(session).build(recordingRuntime)

        assertThat(recordingRuntime.surfaceProtection)
            .isEqualTo(RtSurfaceEntity.SurfaceProtection.NONE)
        assertThat(recordingRuntime.superSampling).isEqualTo(RtSurfaceEntity.SuperSampling.DEFAULT)

        SurfaceEntity.Builder(session)
            .setSurfaceProtection(SurfaceEntity.SurfaceProtection.PROTECTED)
            .setSuperSampling(SurfaceEntity.SuperSampling.NONE)
            .build(recordingRuntime)

        assertThat(recordingRuntime.surfaceProtection)
            .isEqualTo(RtSurfaceEntity.SurfaceProtection.PROTECTED)
        assertThat(recordingRuntime.superSampling).isEqualTo(RtSurfaceEntity.SuperSampling.NONE)
    }

    @Test
    fun surfaceEntityBuilder_changesAfterBuild_doNotAffectBuiltEntity() {
        val builder =
            SurfaceEntity.Builder(session).setStereoMode(SurfaceEntity.StereoMode.TOP_BOTTOM)
        val firstEntity = builder.build()

        val secondEntity = builder.setStereoMode(SurfaceEntity.StereoMode.SIDE_BY_SIDE).build()

        assertThat(secondEntity).isNotSameInstanceAs(firstEntity)
        assertThat(firstEntity.stereoMode).isEqualTo(SurfaceEntity.StereoMode.TOP_BOTTOM)
        assertThat(secondEntity.stereoMode).isEqualTo(SurfaceEntity.StereoMode.SIDE_BY_SIDE)
    }

    @Test
    fun surfaceEntityBuilder_buildWithUnsupportedShape_throwsException() {
        val unsupportedShape = object : SurfaceEntity.Shape {}

        assertFailsWith<IllegalArgumentException> {
            SurfaceEntity.Builder(session).setShape(unsupportedShape).build()
        }
    }

    @Test
    fun quadShape_cornerRadiusTooLarge_throwsException() {
        val exception =
            assertThrows(IllegalArgumentException::class.java) {
                SurfaceEntity.Shape.Quad(FloatSize2d(2.0f, 4.0f), 1.5f)
            }
        assertThat(exception)
            .hasMessageThat()
            .contains(
                "cornerRadius (1.5) must not be greater than half of the smaller dimension (width or height): 1.0"
            )
    }

    @Test
    fun surfaceEntity_setShapeWithInvalidCornerRadius_throwsException() {
        assertThrows(IllegalArgumentException::class.java) {
            SurfaceEntity.Shape.Quad(FloatSize2d(1.0f, 1.0f), -0.5f)
        }
    }

    @Test
    fun surfaceEntity_createQuadWithInvalidExtents_throwsException() {
        assertThrows(IllegalArgumentException::class.java) {
            SurfaceEntity.Shape.Quad(FloatSize2d(-1.0f, 1.0f))
        }
        assertThrows(IllegalArgumentException::class.java) {
            SurfaceEntity.Shape.Quad(FloatSize2d(1.0f, -1.0f))
        }
    }

    @Test
    fun surfaceEntity_createSphereWithInvalidRadius_throwsException() {
        assertThrows(IllegalArgumentException::class.java) { SurfaceEntity.Shape.Sphere(-1.0f) }
    }

    @Test
    fun surfaceEntity_createHemisphereWithInvalidRadius_throwsException() {
        assertThrows(IllegalArgumentException::class.java) { SurfaceEntity.Shape.Hemisphere(-1.0f) }
    }

    @Test
    fun setCornerRadius() {
        val radius = 2.0f
        panelEntity.cornerRadius = radius

        assertThat((panelEntity.rtEntity as FakePanelEntity).cornerRadius).isEqualTo(radius)
    }

    @Test
    fun getBlendingMode_returnsDefaultTransparent() {
        assertThat(panelEntity.blendingMode).isEqualTo(PanelEntity.BlendingMode.TRANSPARENT)
    }

    @Test
    fun setBlendingMode_updatesRuntime() {
        panelEntity.blendingMode = PanelEntity.BlendingMode.OPAQUE

        assertThat(panelEntity.blendingMode).isEqualTo(PanelEntity.BlendingMode.OPAQUE)
        assertThat((panelEntity.rtEntity as FakePanelEntity).blendingMode)
            .isEqualTo(RtPanelEntity.BlendingMode.OPAQUE)
    }

    @Test
    fun panelBlendingMode_toString() {
        assertThat(PanelEntity.BlendingMode.TRANSPARENT.toString()).isEqualTo("TRANSPARENT")
        assertThat(PanelEntity.BlendingMode.OPAQUE.toString()).isEqualTo("OPAQUE")
    }

    @Test
    fun transformPixelCoordinatesToLocalPosition_callsRuntime() {
        val input = Vector2(100f, 100f)

        var sizeInPixels = (panelEntity.rtEntity as FakePanelEntity).sizeInPixels
        var size = (panelEntity.rtEntity as FakePanelEntity).size
        var u = input.x / sizeInPixels.width
        var v = input.y / sizeInPixels.height
        var coordinates = Vector2(u * 2 - 1, (1 - v) * 2 - 1)
        var xInLocal3DSpace = coordinates.x * size.width / 2f
        var yInLocal3DSpace = coordinates.y * size.height / 2f
        val expectedPosition = Vector3(xInLocal3DSpace, yInLocal3DSpace, 0f)
        val position = panelEntity.transformPixelCoordinatesToLocalPosition(input)

        assertThat(position).isEqualTo(expectedPosition)

        val input2 = Vector2(200f, 200f)

        sizeInPixels = (activityPanelEntity.rtEntity as FakeActivityPanelEntity).sizeInPixels
        size = (activityPanelEntity.rtEntity as FakeActivityPanelEntity).size
        u = input2.x / sizeInPixels.width
        v = input2.y / sizeInPixels.height
        coordinates = Vector2(u * 2 - 1, (1 - v) * 2 - 1)
        xInLocal3DSpace = coordinates.x * size.width / 2f
        yInLocal3DSpace = coordinates.y * size.height / 2f
        val expectedPosition2 = Vector3(xInLocal3DSpace, yInLocal3DSpace, 0f)
        val position2 = activityPanelEntity.transformPixelCoordinatesToLocalPosition(input2)

        assertThat(position2).isEqualTo(expectedPosition2)
    }

    @Test
    fun transformNormalizedCoordinatesToLocalPosition_callsRuntime() {
        val input = Vector2(1f, 1f)

        var size = (panelEntity.rtEntity as FakePanelEntity).size
        var xInLocal3DSpace = input.x * size.width / 2f
        var yInLocal3DSpace = input.y * size.height / 2f
        val expectedPosition = Vector3(xInLocal3DSpace, yInLocal3DSpace, 0f)
        val position = panelEntity.transformNormalizedCoordinatesToLocalPosition(input)

        assertThat(position).isEqualTo(expectedPosition)

        val input2 = Vector2(2f, 2f)

        size = (activityPanelEntity.rtEntity as FakeActivityPanelEntity).size
        xInLocal3DSpace = input2.x * size.width / 2f
        yInLocal3DSpace = input2.y * size.height / 2f
        val expectedPosition2 = Vector3(xInLocal3DSpace, yInLocal3DSpace, 0f)
        val position2 = activityPanelEntity.transformNormalizedCoordinatesToLocalPosition(input2)

        assertThat(position2).isEqualTo(expectedPosition2)
    }

    @Test
    fun createGltfResourceAsync_callsRuntimeLoadGltf() {
        runBlocking {
            @Suppress("NewApi") val gltfModel = GltfModel.create(session, Paths.get("intest.glb"))

            assertThat((gltfModel.model as FakeGltfModelResource).assetName).isEqualTo("intest.glb")
        }
    }

    @Test
    fun createGltfEntity_callsRuntimeCreateGltfEntity() {
        runBlocking {
            @Suppress("NewApi") val gltfModel = GltfModel.create(session, Paths.get("intest.glb"))
            val gltfEntity =
                GltfModelEntity.create(session, gltfModel, parent = session.scene.activitySpace)
            val testData = testRule.createTester<GltfModelEntityTester>(gltfEntity)

            assertThat(testData.gltfModelBoundingBox)
                .isEqualTo(BoundingBox.fromMinMax(Vector3.Zero, Vector3.One))
        }
    }

    @Test
    fun createPanelEntity_callsRuntimeCreatePanelEntity() {
        val view = TextView(activity)
        @Suppress("UNUSED_VARIABLE")
        val panelEntity =
            PanelEntity.create(
                session,
                view,
                IntSize2d(640, 480),
                "test",
                parent = session.scene.activitySpace,
            )

        assertThat((panelEntity.rtEntity as FakePanelEntity).sizeInPixels)
            .isEqualTo(IntSize2d(640, 480).toRtPixelDimensions())
    }

    @Test
    fun createAnchorEntity_callsRuntimeCreateAnchorEntity() {
        val anchorEntity = sceneRuntime.createAnchorEntity()

        assertThat(anchorEntity).isInstanceOf(FakeAnchorEntity::class.java)
    }

    @Test
    fun createActivityPanelEntity_callsRuntimeCreateActivityPanelEntity() {
        @Suppress("UNUSED_VARIABLE")
        val activityPanelEntity =
            ActivityPanelEntity.create(
                session,
                IntSize2d(320, 240),
                "test",
                parent = session.scene.activitySpace,
            )

        assertThat((activityPanelEntity.rtEntity as FakeActivityPanelEntity).sizeInPixels)
            .isEqualTo(IntSize2d(320, 240).toRtPixelDimensions())
    }

    @Test
    fun anyEntity_useAfterDisposeRaisesDisposedException() {
        panelEntity.dispose()

        surfaceEntity.dispose()

        anchorSpace.dispose()

        entity.dispose()

        activityPanelEntity.dispose()

        gltfModelEntity.dispose()

        activitySpace.dispose()

        assertFailsWith<Entity.DisposedException> { surfaceEntity.stereoMode }
        assertFailsWith<Entity.DisposedException> { panelEntity.sizeInPixels }
        assertFailsWith<Entity.DisposedException> { entity.getScale() }
        assertFailsWith<Entity.DisposedException> {
            activityPanelEntity.getPerceivedResolution(renderViewpoint)
        }

        assertFailsWith<Entity.DisposedException> { gltfModelEntity.getScale() }
        assertFailsWith<Entity.DisposedException> { gltfModelEntity.setPose(Pose.Identity) }
        assertFailsWith<Entity.DisposedException> { gltfModelEntity.nodes }
        assertFailsWith<Entity.DisposedException> { gltfModelEntity.getAnimations() }
        assertFailsWith<Entity.DisposedException> { gltfModelEntity.stopAllAnimations() }
        assertFailsWith<Entity.DisposedException> { activitySpace.getAlpha() }

        val component = TestComponent(true)

        assertFailsWith<Entity.DisposedException> { panelEntity.addComponent(component) }
        assertFailsWith<Entity.DisposedException> { panelEntity.removeComponent(component) }
    }

    @Test
    fun allEntity_disposeTwiceDoesNotCrash() {
        panelEntity.dispose()

        panelEntity.dispose()

        surfaceEntity.dispose()

        surfaceEntity.dispose()

        anchorSpace.dispose()

        anchorSpace.dispose()

        entity.dispose()

        entity.dispose()

        activityPanelEntity.dispose()

        activityPanelEntity.dispose()

        gltfModelEntity.dispose()

        gltfModelEntity.dispose()

        activitySpace.dispose()

        activitySpace.dispose()
    }

    @Test
    fun allEntity_dispose_disposesChildrenRecursively() {
        val parent = Entity.create(session)
        val child1 = Entity.create(session, parent = parent)
        val child2 = Entity.create(session, parent = parent)
        val grandchild = Entity.create(session, parent = child1)

        parent.dispose()

        assertThat(parent.isDisposed).isTrue()
        assertThat(child1.isDisposed).isTrue()
        assertThat(child2.isDisposed).isTrue()
        assertThat(grandchild.isDisposed).isTrue()
    }

    @Test
    fun getChildren_noChildren_returnsEmptyList() {
        // Call the getChildren method on the wrapper entity.
        val children = entity.children

        // Verify the returned list is empty and the underlying property was accessed.
        assertThat(children).isEmpty()
    }

    @Test
    fun getChildren_withChildren_returnsAllChildren() {
        // Configure the parent to have two children.
        // The corresponding wrapper entities (panelEntity, gltfModelEntity) were created in setUp.
        panelEntity.parent = entity
        gltfModelEntity.parent = entity

        // Call getChildren on the parent entity.
        val children = entity.children

        // Verify the returned list contains the correct wrapper entities in order.
        assertThat(children).containsExactly(panelEntity, gltfModelEntity).inOrder()
    }

    @Test
    fun isDisposed_falseForNewEntity() {
        assertThat(panelEntity.isDisposed).isFalse()
        assertThat(surfaceEntity.isDisposed).isFalse()
        assertThat(anchorSpace.isDisposed).isFalse()
        assertThat(entity.isDisposed).isFalse()
        assertThat(activityPanelEntity.isDisposed).isFalse()
        assertThat(gltfModelEntity.isDisposed).isFalse()
        assertThat(activitySpace.isDisposed).isFalse()
    }

    @Test
    fun isDisposed_trueAfterDispose() {
        panelEntity.dispose()

        surfaceEntity.dispose()

        anchorSpace.dispose()

        entity.dispose()

        activityPanelEntity.dispose()

        gltfModelEntity.dispose()

        activitySpace.dispose()

        assertThat(panelEntity.isDisposed).isTrue()
        assertThat(surfaceEntity.isDisposed).isTrue()
        assertThat(anchorSpace.isDisposed).isTrue()
        assertThat(entity.isDisposed).isTrue()
        assertThat(activityPanelEntity.isDisposed).isTrue()
        assertThat(gltfModelEntity.isDisposed).isTrue()
        assertThat(activitySpace.isDisposed).isTrue()
    }

    @Test
    fun gltfModelEntity_getAnimations_returnsAnimations() {
        val animation1 = TestGltfAnimation.Builder().setAnimationName("anim1").build()
        val animation2 = TestGltfAnimation.Builder().setAnimationName("anim2").build()
        gltfModelEntityTester.addAnimation(animation1)
        gltfModelEntityTester.addAnimation(animation2)

        val animations = gltfModelEntity.getAnimations()

        assertThat(animations).hasSize(2)
        assertThat(animations[0].name).isEqualTo("anim1")
        assertThat(animations[1].name).isEqualTo("anim2")
    }

    @Test
    fun gltfModelEntity_startAnimation_startsAnimation() {
        val animation = TestGltfAnimation.Builder().setAnimationName("anim1").build()
        gltfModelEntityTester.addAnimation(animation)
        val animations = gltfModelEntity.getAnimations()
        val gltfAnimation = animations[0]

        gltfAnimation.start()

        assertThat(gltfAnimation.animationState).isEqualTo(GltfAnimation.AnimationState.PLAYING)
    }

    @Test
    fun gltfModelEntity_loopAndSpeed_startsAnimationWithLoopAndSpeed() {
        val animation = TestGltfAnimation.Builder().setAnimationName("anim1").build()
        gltfModelEntityTester.addAnimation(animation)
        val animations = gltfModelEntity.getAnimations()
        val gltfAnimation = animations[0]

        gltfAnimation.loop = true
        gltfAnimation.speed = 2.0f
        assertThat(gltfAnimation.loop).isTrue()
        assertThat(gltfAnimation.speed).isEqualTo(2.0f)
        gltfAnimation.start()

        assertThat(animation.shouldLoop).isTrue()
        assertThat(animation.speed).isEqualTo(2.0f)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Suppress("DEPRECATION")
    @Test
    fun gltfAnimation_startWithOptions_startsAnimationWithLoopAndSpeed() {
        val animation = TestGltfAnimation.Builder().setAnimationName("anim1").build()
        gltfModelEntityTester.addAnimation(animation)
        val gltfAnimation = gltfModelEntity.getAnimations()[0]

        gltfAnimation.start(GltfAnimationStartOptions(shouldLoop = true, speed = 2.0f))

        assertThat(gltfAnimation.loop).isTrue()
        assertThat(gltfAnimation.speed).isEqualTo(2.0f)
        assertThat(animation.shouldLoop).isTrue()
        assertThat(animation.speed).isEqualTo(2.0f)
        assertThat(gltfAnimation.animationState).isEqualTo(GltfAnimation.AnimationState.PLAYING)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Suppress("DEPRECATION")
    @Test
    fun gltfAnimation_seekTo_seeksAnimation() {
        val animation = TestGltfAnimation.Builder().setAnimationName("anim1").build()
        gltfModelEntityTester.addAnimation(animation)
        val gltfAnimation = gltfModelEntity.getAnimations()[0]

        gltfAnimation.start()
        gltfAnimation.seekTo(0.5.seconds.toJavaDuration())

        assertThat(animation.seekStartTime).isEqualTo(0.5f)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Suppress("DEPRECATION")
    @Test
    fun gltfAnimation_seekTo_negativeTime_throwsException() {
        val animation = TestGltfAnimation.Builder().setAnimationName("anim1").build()
        gltfModelEntityTester.addAnimation(animation)
        val gltfAnimation = gltfModelEntity.getAnimations()[0]

        gltfAnimation.start()
        assertThrows(IllegalArgumentException::class.java) {
            gltfAnimation.seekTo((-0.5).seconds.toJavaDuration())
        }
    }

    @Test
    fun gltfModelEntity_stopAnimation_stopsAnimation() {
        val animation = TestGltfAnimation.Builder().setAnimationName("anim1").build()
        gltfModelEntityTester.addAnimation(animation)
        val animations = gltfModelEntity.getAnimations()
        val gltfAnimation = animations[0]

        gltfAnimation.start()
        gltfAnimation.stop()

        assertThat(gltfAnimation.animationState).isEqualTo(GltfAnimation.AnimationState.STOPPED)
    }

    @Test
    fun gltfModelEntity_stopAllAnimations_stopsAllAnimations() {
        val animation1 = TestGltfAnimation.Builder().setAnimationName("anim1").build()
        val animation2 = TestGltfAnimation.Builder().setAnimationName("anim2").build()
        gltfModelEntityTester.addAnimation(animation1)
        gltfModelEntityTester.addAnimation(animation2)
        val animations = gltfModelEntity.getAnimations()

        animations[0].start()
        animations[1].start()

        assertThat(animations[0].animationState).isEqualTo(GltfAnimation.AnimationState.PLAYING)
        assertThat(animations[1].animationState).isEqualTo(GltfAnimation.AnimationState.PLAYING)

        gltfModelEntity.stopAllAnimations()

        assertThat(animations[0].animationState).isEqualTo(GltfAnimation.AnimationState.STOPPED)
        assertThat(animations[1].animationState).isEqualTo(GltfAnimation.AnimationState.STOPPED)
    }

    @Test
    fun gltfModelEntity_pauseAnimation_pausesAnimation() {
        val animation = TestGltfAnimation.Builder().setAnimationName("anim1").build()
        gltfModelEntityTester.addAnimation(animation)
        val animations = gltfModelEntity.getAnimations()
        val gltfAnimation = animations[0]

        gltfAnimation.start()
        gltfAnimation.pause()

        assertThat(gltfAnimation.animationState).isEqualTo(GltfAnimation.AnimationState.PAUSED)
    }

    @Test
    fun gltfModelEntity_resumeAnimation_resumesAnimation() {
        val animation = TestGltfAnimation.Builder().setAnimationName("anim1").build()
        gltfModelEntityTester.addAnimation(animation)
        val animations = gltfModelEntity.getAnimations()
        val gltfAnimation = animations[0]

        gltfAnimation.start()
        gltfAnimation.pause()
        gltfAnimation.resume()

        assertThat(gltfAnimation.animationState).isEqualTo(GltfAnimation.AnimationState.PLAYING)
    }

    @Test
    fun gltfModelEntity_speed_setsAnimationSpeed() {
        val animation = TestGltfAnimation.Builder().setAnimationName("anim1").build()
        gltfModelEntityTester.addAnimation(animation)
        val animations = gltfModelEntity.getAnimations()
        val gltfAnimation = animations[0]

        gltfAnimation.start()
        gltfAnimation.speed = 2.0f

        assertThat(gltfAnimation.speed).isEqualTo(2.0f)
        assertThat(animation.speed).isEqualTo(2.0f)
    }

    @Test
    fun gltfAnimation_loop_setsAnimationLoopWhilePlaying() {
        val animation = TestGltfAnimation.Builder().setAnimationName("anim1").build()
        gltfModelEntityTester.addAnimation(animation)
        val animations = gltfModelEntity.getAnimations()
        val gltfAnimation = animations[0]

        gltfAnimation.start()
        gltfAnimation.loop = true

        assertThat(gltfAnimation.loop).isTrue()
        assertThat(animation.shouldLoop).isTrue()
    }

    @Test
    fun gltfAnimation_loop_setsAnimationLoopWhilePaused() {
        val animation = TestGltfAnimation.Builder().setAnimationName("anim1").build()
        gltfModelEntityTester.addAnimation(animation)
        val animations = gltfModelEntity.getAnimations()
        val gltfAnimation = animations[0]

        gltfAnimation.start()
        gltfAnimation.pause()
        gltfAnimation.loop = true

        assertThat(gltfAnimation.loop).isTrue()
        assertThat(animation.shouldLoop).isTrue()
    }

    @Test
    fun gltfAnimation_animationStateListener_receivesUpdates() {
        val animation = TestGltfAnimation.Builder().setAnimationName("anim1").build()
        gltfModelEntityTester.addAnimation(animation)
        val gltfAnimation = gltfModelEntity.getAnimations()[0]

        var state: GltfAnimation.AnimationState? = null
        gltfAnimation.addAnimationStateListener { state = it }

        gltfAnimation.start()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        assertThat(state).isEqualTo(GltfAnimation.AnimationState.PLAYING)

        gltfAnimation.pause()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        assertThat(state).isEqualTo(GltfAnimation.AnimationState.PAUSED)

        gltfAnimation.stop()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        assertThat(state).isEqualTo(GltfAnimation.AnimationState.STOPPED)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun gltfAnimation_removeAnimationStateListener_stopsUpdates() {
        val animation = TestGltfAnimation.Builder().setAnimationName("anim1").build()
        gltfModelEntityTester.addAnimation(animation)
        val gltfAnimation = gltfModelEntity.getAnimations()[0]

        var state: GltfAnimation.AnimationState? = null
        val listener = java.util.function.Consumer<GltfAnimation.AnimationState> { state = it }
        gltfAnimation.addAnimationStateListener(listener)

        gltfAnimation.start()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        assertThat(state).isEqualTo(GltfAnimation.AnimationState.PLAYING)

        gltfAnimation.removeAnimationStateListener(listener)
        gltfAnimation.pause()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        // The listener should NOT have received the PAUSED update, so it remains PLAYING
        assertThat(state).isEqualTo(GltfAnimation.AnimationState.PLAYING)
        // Verify the actual state is indeed PAUSED
        assertThat(gltfAnimation.animationState).isEqualTo(GltfAnimation.AnimationState.PAUSED)
    }

    @Test
    fun panelEntity_garbageCollection_disposesEntity() {
        fun createPanelEntity(): WeakReference<PanelEntity> {
            val entity =
                PanelEntity.create(
                    session,
                    view = TextView(activity),
                    pixelDimensions = IntSize2d(720, 480),
                    name = "test",
                    parent = null,
                )
            return WeakReference(entity)
        }

        val entityRef = createPanelEntity()
        assertThat(entityRef.get()).isNotNull()

        MemoryUtils.assertGarbageCollected(entityRef)
    }

    @Test
    fun surfaceEntity_garbageCollection_disposesEntity() {
        fun createSurfaceEntity(): WeakReference<SurfaceEntity> {
            val entity =
                SurfaceEntity.create(
                    session,
                    Pose.Identity,
                    SurfaceEntity.Shape.Quad(FloatSize2d(1.0f, 1.0f)),
                    SurfaceEntity.StereoMode.SIDE_BY_SIDE,
                    parent = null,
                )
            return WeakReference(entity)
        }

        val entityRef = createSurfaceEntity()
        assertThat(entityRef.get()).isNotNull()

        MemoryUtils.assertGarbageCollected(entityRef)
    }

    @Test
    fun entity_garbageCollection_disposesEntity() {
        fun createEntity(): WeakReference<Entity> {
            val entity = Entity.create(session, "test", parent = null)
            return WeakReference(entity)
        }

        val entityRef = createEntity()
        assertThat(entityRef.get()).isNotNull()

        MemoryUtils.assertGarbageCollected(entityRef)
    }

    @Test
    fun gltfModelEntity_garbageCollection_disposesEntity() {
        fun createGltfModelEntity(): WeakReference<GltfModelEntity> {
            val entity =
                GltfModelEntity.create(
                    sceneRuntime,
                    renderingRuntime,
                    entityRegistry,
                    gltfModel,
                    parent = null,
                )
            return WeakReference(entity)
        }

        val entityRef = createGltfModelEntity()
        assertThat(entityRef.get()).isNotNull()

        MemoryUtils.assertGarbageCollected(entityRef)
    }

    @Test
    fun activityPanelEntity_garbageCollection_disposesEntity() {
        fun createActivityPanelEntity(): WeakReference<ActivityPanelEntity> {
            val entity =
                ActivityPanelEntity.create(session, IntSize2d(320, 240), "test", parent = null)
            return WeakReference(entity)
        }

        val entityRef = createActivityPanelEntity()
        assertThat(entityRef.get()).isNotNull()

        MemoryUtils.assertGarbageCollected(entityRef)
    }

    @Test
    fun subspaceNodeEntity_garbageCollection_disposesEntity() {
        fun createSubspaceNodeEntity(): WeakReference<SubspaceNodeEntity> {
            val nodeHolder =
                NodeHolder(extensions.createNode(), com.android.extensions.xr.node.Node::class.java)
            val entity = SubspaceNodeEntity.create(session, nodeHolder, FloatSize3d(1f, 1f, 1f))
            return WeakReference(entity)
        }

        val entityRef = createSubspaceNodeEntity()
        assertThat(entityRef.get()).isNotNull()

        MemoryUtils.assertGarbageCollected(entityRef)
    }

    @Test
    fun entityIsNotCleanedWhenStrongReferenceHeld() {
        val entity: Entity = Entity.create(session, "test")
        val weakRef = WeakReference(entity)

        // Force GC
        System.gc()
        System.runFinalization()

        assertThat(weakRef.get()).isNotNull()
        assertThat(entity).isNotNull()
    }

    @Test
    fun entityIsNotCleanedWhenPartOfScenegraph() {
        val parent = session.scene.activitySpace
        var child: Entity? = Entity.create(session, "child", parent = parent)
        val weakRef = WeakReference(child)

        // Nullify the local strong reference
        @Suppress("ASSIGNED_VALUE_IS_NEVER_READ")
        child = null

        // Force GC. The parent should still hold a strong reference to the child via its internal
        // children list.
        System.gc()
        System.runFinalization()

        assertThat(weakRef.get()).isNotNull()
    }

    @Test
    fun entityIsCleanedWhenUnreachable() {
        // We need a way to know if the RT entity was disposed.
        // Since we are using Robolectric and FakeRuntime, we can check the registry.
        var entity: Entity? = Entity.create(session, "test", parent = null)
        val rtEntity = entity!!.rtEntity
        val weakRef = WeakReference(entity)

        // Nullify the strong reference and ensure it's not in the scenegraph
        @Suppress("ASSIGNED_VALUE_IS_NEVER_READ")
        entity = null

        MemoryUtils.assertGarbageCollected(
            weakRef,
            onAttempt = { ShadowLooper.runUiThreadTasksIncludingDelayedTasks() },
            afterGcCondition = { !entityRegistry.containsRtEntity(rtEntity) },
        )
    }

    @Test
    fun entityIsRemovedFromRegistryWhenGc() {
        fun createEntity(): Pair<WeakReference<Entity>, RtEntity> {
            val entity = Entity.create(session, "test", parent = null)
            return Pair(WeakReference(entity), entity.rtEntity)
        }

        val (weakRef, rtEntity) = createEntity()
        assertThat(weakRef.get()).isNotNull()
        assertThat(entityRegistry.containsRtEntity(rtEntity)).isTrue()

        MemoryUtils.assertGarbageCollected(
            weakRef,
            onAttempt = { shadowOf(Looper.getMainLooper()).idle() },
            afterGcCondition = { !entityRegistry.containsRtEntity(rtEntity) },
        )
    }

    @Test
    fun componentsAreGarbageCollectedWithEntity() {
        fun createEntityWithComponent(): Pair<WeakReference<Entity>, WeakReference<Component>> {
            val entity = Entity.create(session, "test", parent = null)
            val component = TestComponent(true)
            entity.addComponent(component)
            return Pair(WeakReference(entity), WeakReference(component))
        }

        val (entityRef, componentRef) = createEntityWithComponent()
        assertThat(entityRef.get()).isNotNull()
        assertThat(componentRef.get()).isNotNull()

        // Nullify and GC
        MemoryUtils.assertGarbageCollected(entityRef)
        MemoryUtils.assertGarbageCollected(componentRef)
    }

    @Test
    fun sceneCloseDisposesRemainingEntities() {
        val entity1 = Entity.create(session, "entity1")
        val entity2 = Entity.create(session, "entity2")

        val rtEntity1 = entity1.rtEntity
        val rtEntity2 = entity2.rtEntity

        assertThat(entityRegistry.getEntityForRtEntity(rtEntity1)).isNotNull()
        assertThat(entityRegistry.getEntityForRtEntity(rtEntity2)).isNotNull()

        session.scene.close()

        assertThat(entity1.isDisposed).isTrue()
        assertThat(entity2.isDisposed).isTrue()
        assertThat(entityRegistry.getEntityForRtEntity(rtEntity1)).isNull()
        assertThat(entityRegistry.getEntityForRtEntity(rtEntity2)).isNull()
    }

    @Test
    fun disposeInternalIsIdempotent() {
        val entity = Entity.create(session, "test")

        assertThat(entity.isDisposed).isFalse()

        entity.dispose()
        assertThat(entity.isDisposed).isTrue()

        // Calling again should not throw
        entity.dispose()
        assertThat(entity.isDisposed).isTrue()
    }

    @Test
    fun sdkEntityIsGarbageCollectedAndDisposesRtEntity() {
        val mockRtEntity = mock<RtEntity>()

        var sdkEntity: Entity? = Entity(mockRtEntity, entityRegistry)
        val weakRef = WeakReference(sdkEntity)

        assertThat(entityRegistry.getEntityForRtEntity(mockRtEntity)).isEqualTo(sdkEntity)

        // Nullify and GC
        @Suppress("UNUSED_VALUE", "ASSIGNED_VALUE_IS_NEVER_READ")
        sdkEntity = null
        MemoryUtils.assertGarbageCollected(
            weakRef,
            onAttempt = { shadowOf(Looper.getMainLooper()).idle() },
            afterGcCondition = { entityRegistry.getEntityForRtEntity(mockRtEntity) == null },
        )

        // Verify cleanup: rtEntity.dispose() should have been called
        verify(mockRtEntity).dispose()
    }

    @Test
    fun dispose_removesFromParentAndDisposes() {
        val parentEntity = Entity.create(session, "parent")
        val childEntity = Entity.create(session, "child", parent = parentEntity)

        assertThat(childEntity.parent).isEqualTo(parentEntity)
        assertThat(parentEntity.children).contains(childEntity)

        childEntity.dispose()

        assertThat(childEntity.isDisposed).isTrue()
        assertThat(parentEntity.children).doesNotContain(childEntity)
    }
}
