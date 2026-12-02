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
package androidx.xr.scenecore.spatial.core

import android.app.Activity
import android.extensions.xr.node.NodeRepository as NewNodeRepository
import android.extensions.xr.node.NodeTransaction as NewNodeTransaction
import android.hardware.display.DisplayManager
import android.os.Binder
import android.os.Build
import android.view.SurfaceControlViewHost
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import androidx.annotation.RequiresApi
import androidx.test.filters.SdkSuppress
import androidx.xr.runtime.SpatialApiVersions
import androidx.xr.runtime.math.FieldOfView
import androidx.xr.runtime.math.Pose
import androidx.xr.runtime.math.Quaternion
import androidx.xr.runtime.math.Vector2
import androidx.xr.runtime.math.Vector3
import androidx.xr.runtime.testing.XrDeviceTestRule
import androidx.xr.scenecore.runtime.Dimensions
import androidx.xr.scenecore.runtime.PanelEntity
import androidx.xr.scenecore.runtime.PerceivedResolutionResult
import androidx.xr.scenecore.runtime.PixelDimensions
import androidx.xr.scenecore.runtime.ScenePose
import androidx.xr.scenecore.runtime.Space
import androidx.xr.scenecore.testing.FakeScheduledExecutorService
import androidx.xr.scenecore.testing.MemoryUtils
import com.android.extensions.xr.ShadowConfig
import com.android.extensions.xr.ShadowXrExtensions
import com.android.extensions.xr.node.Node
import com.android.extensions.xr.node.NodeRepository
import com.google.common.truth.Truth
import java.lang.ref.WeakReference
import kotlin.math.atan
import kotlin.test.assertTrue
import org.junit.After
import org.junit.Assert
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Config.TARGET_SDK])
class PanelEntityImplTest : AndroidXrEntityImplTest() {
    override val xrExtensions = SpatialCoreXrExtensionsHolderProvider.extensionsLegacy
    private val activityController: ActivityController<Activity> =
        Robolectric.buildActivity(Activity::class.java)
    override val activity: Activity = activityController.create().start().get()
    override val fakeExecutor = FakeScheduledExecutorService()
    override val sceneNodeRegistry = SceneNodeRegistry()
    private val nodeRepository: NodeRepository = NodeRepository.getInstance()
    private val pixelDimensions = PixelDimensions(2000, 1000)
    private lateinit var sceneRuntime: SpatialSceneRuntime
    private val renderViewScenePose: ScenePose = mock(ScenePose::class.java)
    private lateinit var renderViewFov: FieldOfView

    @Rule @JvmField val xrDeviceTestRule = XrDeviceTestRule()

    /** The default pixels per meter. */
    private val pixelsPerMeter = 2000f

    override fun createEntity(node: Node): AndroidXrEntity {
        val display = activity.getSystemService(DisplayManager::class.java).displays[0]
        val displayContext = activity.createDisplayContext(display!!)
        val view = View(displayContext).apply { layoutParams = ViewGroup.LayoutParams(640, 480) }

        return PanelEntityImpl(
            displayContext,
            node,
            view,
            xrExtensions,
            sceneNodeRegistry,
            PixelDimensions(640, 480),
            "panel",
            fakeExecutor,
        )
    }

    @Before
    fun setUp() {
        ShadowConfig.extract(xrExtensions.config!!).setDefaultDpPerMeter(pixelsPerMeter)
        val widthAndHeightConfig =
            "+w" + pixelDimensions.width + "dp-h" + pixelDimensions.height + "dp"
        RuntimeEnvironment.setQualifiers(widthAndHeightConfig)
        sceneRuntime =
            SpatialSceneRuntime.create(activity, fakeExecutor, xrExtensions, sceneNodeRegistry)
        `when`(renderViewScenePose.activitySpacePose)
            .thenReturn(Pose(Vector3(0f, 0f, 0f), Quaternion.Identity))
        renderViewFov =
            FieldOfView(
                atan(1.0).toFloat(),
                atan(1.0).toFloat(),
                atan(1.0).toFloat(),
                atan(1.0).toFloat(),
            )
    }

    @After
    fun tearDown() {
        // Destroy the runtime between test cases to clean up lingering references.
        sceneRuntime.destroy()
        sceneNodeRegistry.clear()
        ShadowXrExtensions.extract(xrExtensions)
            .setApiVersion(SpatialApiVersions.LATEST_STABLE_API_LEVEL)
        xrDeviceTestRule.spatialApiVersion = SpatialApiVersions.LATEST_STABLE_API_LEVEL
    }

    private fun createPanelEntity(
        surfaceDimensionsPx: Dimensions,
        overriddenView: View? = null,
    ): PanelEntityImpl {
        val display = activity.getSystemService(DisplayManager::class.java).displays[0]
        val displayContext = activity.createDisplayContext(display!!)
        val view =
            overriddenView
                ?: View(displayContext).apply { layoutParams = ViewGroup.LayoutParams(640, 480) }
        val node = xrExtensions!!.createNode()

        val panelEntity =
            PanelEntityImpl(
                displayContext,
                node,
                view,
                xrExtensions,
                sceneNodeRegistry,
                PixelDimensions(
                    surfaceDimensionsPx.width.toInt(),
                    surfaceDimensionsPx.height.toInt(),
                ),
                "panel",
                fakeExecutor,
            )

        // TODO(b/352829122): introduce a TestRootEntity which can serve as a parent
        panelEntity.parent = sceneRuntime.activitySpace
        return panelEntity
    }

    @Test
    fun getSizeForPanelEntity_returnsSizeInMeters() {
        val panelEntity = createPanelEntity(K_VGA_RESOLUTION_PX)

        // The (FakeXrExtensions) test default pixel density is 2000 pixel per meter.
        Truth.assertThat(panelEntity.size.width).isEqualTo(640f / pixelsPerMeter)
        Truth.assertThat(panelEntity.size.height).isEqualTo(480f / pixelsPerMeter)
        Truth.assertThat(panelEntity.size.depth).isEqualTo(0f)
    }

    @Test
    fun setSizeForPanelEntity_setsSize() {
        val panelEntity = createPanelEntity(K_HD_RESOLUTION_PX)

        // The (FakeXrExtensions) test default pixel density is 2000 pixel per meter.
        Truth.assertThat(panelEntity.size.width).isEqualTo(1280f / pixelsPerMeter)
        Truth.assertThat(panelEntity.size.height).isEqualTo(720f / pixelsPerMeter)
        Truth.assertThat(panelEntity.size.depth).isEqualTo(0f)

        panelEntity.size = Dimensions(0.4f, 0.3f, 0f)

        Truth.assertThat(panelEntity.size.width).isEqualTo(0.4f)
        Truth.assertThat(panelEntity.size.height).isEqualTo(0.3f)
        Truth.assertThat(panelEntity.size.depth).isEqualTo(0f)
    }

    @Test
    fun setSizeForPanelEntity_updatesPixelDimensions() {
        val panelEntity = createPanelEntity(K_HD_RESOLUTION_PX)

        // The (FakeXrExtensions) test default pixel density is 2000 pixel per meter.
        Truth.assertThat(panelEntity.size.width).isEqualTo(1280f / pixelsPerMeter)
        Truth.assertThat(panelEntity.size.height).isEqualTo(720f / pixelsPerMeter)
        Truth.assertThat(panelEntity.size.depth).isEqualTo(0f)

        panelEntity.size = Dimensions(0.4f, 0.3f, 0f)

        Truth.assertThat(panelEntity.size.width).isEqualTo(0.4f)
        Truth.assertThat(panelEntity.size.height).isEqualTo(0.3f)
        Truth.assertThat(panelEntity.size.depth).isEqualTo(0f)
        Truth.assertThat(panelEntity.sizeInPixels.width).isEqualTo(800)
        Truth.assertThat(panelEntity.sizeInPixels.height).isEqualTo(600)
    }

    @Test
    fun createPanel_setsCornerRadius() {
        val panelEntity = createPanelEntity(K_VGA_RESOLUTION_PX)

        // The (FakeXrExtensions) test default pixel density is 2000 pixel per meter.
        // Validate that the corner radius is set to (32dp / 2000) = 0.016m.
        Truth.assertThat(panelEntity.cornerRadius).isEqualTo(32.0f / pixelsPerMeter)
        Truth.assertThat(nodeRepository.getCornerRadius(panelEntity.getNode()))
            .isEqualTo(32.0f / pixelsPerMeter)
    }

    @Test
    fun createPanel_smallPanelWidth_setsCornerRadiusToPanelSize() {
        val panelEntity = createPanelEntity(Dimensions(40f, 1000f, 0f))

        // The (FakeXrExtensions) test default pixel density is 2000 pixel per meter.
        // Validate that the corner radius is set to 40 / 2 / 2000 = 0.01.
        Truth.assertThat(panelEntity.cornerRadius).isEqualTo(0.01f)
        Truth.assertThat(nodeRepository.getCornerRadius(panelEntity.getNode())).isEqualTo(0.01f)
    }

    @Test
    fun createPanel_smallPanelHeight_setsCornerRadiusToPanelSize() {
        val panelEntity = createPanelEntity(Dimensions(1000f, 40f, 0f))

        // The (FakeXrExtensions) test default pixel density is 2000 pixel per meter.
        // Validate that the corner radius is set to (40dp / 2 / 2000) = 0.01m.
        Truth.assertThat(panelEntity.cornerRadius).isEqualTo(0.01f)
        Truth.assertThat(nodeRepository.getCornerRadius(panelEntity.getNode())).isEqualTo(0.01f)
    }

    @Test
    fun getPerceivedResolution_validCameraAndPanelInFront_returnsSuccess() {
        // Panel created with PixelDimensions(2,1). With pixel density 2000.0, size is 2m x 1m.
        val panelEntity = createPanelEntity(Dimensions(2 * pixelsPerMeter, pixelsPerMeter, 0f))

        // Place panel 2m in front of camera. Camera is at (0,0,0). Panel at (0,0,-2).
        // Panel is parented to ActivitySpaceRoot (identity pose and scale by default).
        // Panel's local pose becomes its activity space pose.
        // Panel's local scale is (1,1,1) by default from FakeXrExtensions.
        // So, panelEntity.getScale(Space.ACTIVITY) should be (1,1,1).
        panelEntity.setPose(Pose(Vector3(0f, 0f, -2f), Quaternion.Identity))

        val result = panelEntity.getPerceivedResolution(renderViewScenePose, renderViewFov)

        Truth.assertThat(result).isInstanceOf(PerceivedResolutionResult.Success::class.java)

        val successResult = result as PerceivedResolutionResult.Success

        // Expected calculation:
        // Panel size: 2m width, 1m height (since pixel density is 2000.0)
        // Panel scale in activity space: (1,1,1)
        // Effective panel size in activity space: 2m x 1m
        // Panel distance: 2m
        // Camera FOV: 90deg H & V. Display: 1000x1000px.
        // View plane at 2m distance: width = 2 * (tan(45) + tan(45)) = 2 * (1+1) = 4m
        //                             height = 2 * (tan(45) + tan(45)) = 2 * (1+1) = 4m
        // Panel width ratio in view plane = 2m / 4m = 0.5
        // Panel height ratio in view plane = 1m / 4m = 0.25
        // Perceived pixel width = 0.5 * 1000px = 500
        // Perceived pixel height = 0.25 * 1000px = 250
        Truth.assertThat(successResult.perceivedResolution.width).isEqualTo(500)
        Truth.assertThat(successResult.perceivedResolution.height).isEqualTo(250)
    }

    @Test
    fun getPerceivedResolution_panelTooClose_returnsEntityTooClose() {
        val panelEntity = createPanelEntity(Dimensions(2f, 1f, 0f))

        // Place panel very close to the camera (distance < EPSILON)
        val veryCloseDistance = PERCEIVED_RESOLUTION_EPSILON / 2f
        panelEntity.setPose(Pose(Vector3(0f, 0f, -veryCloseDistance), Quaternion.Identity))

        val result = panelEntity.getPerceivedResolution(renderViewScenePose, renderViewFov)

        Truth.assertThat(result).isInstanceOf(PerceivedResolutionResult.EntityTooClose::class.java)
    }

    @Test
    fun getPerceivedResolution_panelAtEpsilonDistance_returnsEntityTooClose() {
        val panelEntity = createPanelEntity(Dimensions(2f, 1f, 0f))

        // Place panel exactly at EPSILON distance
        panelEntity.setPose(
            Pose(Vector3(0f, 0f, -PERCEIVED_RESOLUTION_EPSILON), Quaternion.Identity)
        )

        val result = panelEntity.getPerceivedResolution(renderViewScenePose, renderViewFov)

        Truth.assertThat(result).isInstanceOf(PerceivedResolutionResult.EntityTooClose::class.java)
    }

    @Test
    fun getPerceivedResolution_panelWithScale_calculatesCorrectly() {
        val panelEntity =
            createPanelEntity(Dimensions(pixelsPerMeter, pixelsPerMeter, 0f)) // 1m x 1m

        // local size
        panelEntity.setPose(Pose(Vector3(0f, 0f, -2f), Quaternion.Identity))
        panelEntity.setScale(Vector3(2f, 3f, 1f)) // Scale the panel

        val result = panelEntity.getPerceivedResolution(renderViewScenePose, renderViewFov)

        Truth.assertThat(result).isInstanceOf(PerceivedResolutionResult.Success::class.java)

        val successResult = result as PerceivedResolutionResult.Success

        // Expected calculation:
        // Local panel size: 1m width, 1m height
        // Panel scale in activity space: (2,3,1)
        // Effective panel size in activity space: 1m*2f = 2m width, 1m*3f = 3m height
        // Panel distance: 2m
        // View plane at 2m distance: 4m x 4m
        // Panel width ratio in view plane = 2m / 4m = 0.5
        // Panel height ratio in view plane = 3m / 4m = 0.75
        // Perceived pixel width = 0.5 * 1000px = 500
        // Perceived pixel height = 0.75 * 1000px = 750
        Truth.assertThat(successResult.perceivedResolution.width).isEqualTo(500)
        Truth.assertThat(successResult.perceivedResolution.height).isEqualTo(750)
    }

    @Test
    fun transformPixelCoordinatesToLocalPosition_center_returnsZeroVector() {
        val panelEntity = createPanelEntity(K_VGA_RESOLUTION_PX) // 640px x 480px
        val position = panelEntity.transformPixelCoordinatesToLocalPosition(Vector2(320f, 240f))
        Truth.assertThat(position).isEqualTo(Vector3.Zero)
    }

    @Test
    fun transformPixelCoordinatesToLocalPosition_topLeft_returnsCorrectPosition() {
        val panelEntity = createPanelEntity(K_VGA_RESOLUTION_PX) // 640px x 480px
        val position = panelEntity.transformPixelCoordinatesToLocalPosition(Vector2(0f, 0f))
        val expected = Vector3(panelEntity.size.width * -0.5f, panelEntity.size.height * 0.5f, 0.0f)
        Truth.assertThat(position).isEqualTo(expected)
    }

    @Test
    fun transformPixelCoordinatesToLocalPosition_bottomRight_returnsCorrectPosition() {
        val panelEntity = createPanelEntity(K_VGA_RESOLUTION_PX) // 640px x 480px
        val position = panelEntity.transformPixelCoordinatesToLocalPosition(Vector2(640f, 480f))
        val expected = Vector3(panelEntity.size.width * 0.5f, panelEntity.size.height * -0.5f, 0.0f)
        Truth.assertThat(position).isEqualTo(expected)
    }

    @Test
    fun transformNormalizedCoordinatesToLocalPosition_center_returnsZeroVector() {
        val panelEntity = createPanelEntity(K_VGA_RESOLUTION_PX)
        val position = panelEntity.transformNormalizedCoordinatesToLocalPosition(Vector2(0f, 0f))
        Truth.assertThat(position).isEqualTo(Vector3.Zero)
    }

    @Test
    fun transformNormalizedCoordinatesToLocalPosition_topLeft_returnsCorrectPosition() {
        val panelEntity = createPanelEntity(K_VGA_RESOLUTION_PX)
        val width = 10.0f
        val height = 20.0f
        panelEntity.size = Dimensions(width, height, 0.0f)
        val position = panelEntity.transformNormalizedCoordinatesToLocalPosition(Vector2(-1f, 1f))
        val expected = Vector3(-width / 2, height / 2, 0.0f)
        Truth.assertThat(position).isEqualTo(expected)
    }

    @Test
    fun transformNormalizedCoordinatesToLocalPosition_bottomRight_returnsCorrectPosition() {
        val panelEntity = createPanelEntity(K_VGA_RESOLUTION_PX)
        val width = 10.0f
        val height = 20.0f
        panelEntity.size = Dimensions(width, height, 0.0f)
        val position = panelEntity.transformNormalizedCoordinatesToLocalPosition(Vector2(1f, -1f))
        val expected = Vector3(width / 2, -height / 2, 0.0f)
        Truth.assertThat(position).isEqualTo(expected)
    }

    @Test
    fun getParent_nullParent_returnsNull() {
        val panelEntity = createPanelEntity(K_VGA_RESOLUTION_PX)
        panelEntity.parent = null
        Truth.assertThat(panelEntity.parent).isEqualTo(null)
    }

    @Test
    fun getPoseInParentSpace_nullParent_returnsIdentity() {
        val panelEntity = createPanelEntity(K_VGA_RESOLUTION_PX)
        panelEntity.parent = null
        panelEntity.setPose(Pose.Identity)
        Truth.assertThat(panelEntity.getPose(Space.PARENT)).isEqualTo(Pose.Identity)
    }

    @Test
    fun getPoseInActivitySpace_nullParent_throwsException() {
        val panelEntity = createPanelEntity(K_VGA_RESOLUTION_PX)
        panelEntity.parent = null
        Assert.assertThrows(IllegalStateException::class.java) {
            panelEntity.getPose(Space.ACTIVITY)
        }
    }

    @Test
    fun getPoseInRealWorldSpace_nullParent_throwsException() {
        val panelEntity = createPanelEntity(K_VGA_RESOLUTION_PX)
        panelEntity.parent = null
        Assert.assertThrows(IllegalStateException::class.java) {
            panelEntity.getPose(Space.REAL_WORLD)
        }
    }

    @Test
    fun setContentDescription_updatesRootView() {
        val display = activity.getSystemService(DisplayManager::class.java).displays[0]
        val testView = View(activity.createDisplayContext(display))
        val panelEntity =
            createPanelEntity(surfaceDimensionsPx = K_VGA_RESOLUTION_PX, overriddenView = testView)

        val label = "Panel Entity"
        panelEntity.contentDescription = label

        val rootView = testView.parent as? View ?: testView

        Truth.assertThat(panelEntity.contentDescription.toString()).isEqualTo(label)
        Truth.assertThat(rootView.contentDescription?.toString()).isEqualTo(label)
        assertTrue(rootView.isFocusable)
    }

    @Test
    fun setContentDescription_whenViewIsNull_updatesFieldWithoutCrashing() {
        val panelEntity = createPanelEntity(K_VGA_RESOLUTION_PX)
        panelEntity.dispose()
        val label = "Label after dispose"

        // This call should NOT crash even though the view is null
        try {
            panelEntity.contentDescription = label
        } catch (e: Exception) {
            Assert.fail("Setting contentDescription threw an exception after dispose: ${e.message}")
        }

        Truth.assertThat(panelEntity.contentDescription.toString()).isEqualTo(label)
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private class FakeOnBackInvokedDispatcher : OnBackInvokedDispatcher {
        val registeredCallbacks = mutableListOf<OnBackInvokedCallback>()
        val unregisteredCallbacks = mutableListOf<OnBackInvokedCallback>()

        override fun registerOnBackInvokedCallback(priority: Int, callback: OnBackInvokedCallback) {
            registeredCallbacks.add(callback)
        }

        override fun unregisterOnBackInvokedCallback(callback: OnBackInvokedCallback) {
            unregisteredCallbacks.add(callback)
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.TIRAMISU)
    fun cleanupAction_unregistersOnBackInvokedCallback() {
        val dispatcher = FakeOnBackInvokedDispatcher()
        val callback = OnBackInvokedCallback {}
        val display = activity.getSystemService(DisplayManager::class.java).displays[0]
        val surfaceControlViewHost = SurfaceControlViewHost(activity, display!!, Binder())

        val cleanupAction =
            PanelEntityImpl.PanelEntityCleanupAction(
                surfaceControlViewHost = surfaceControlViewHost,
                backDispatcher = dispatcher,
                onBackInvokedCallback = callback,
            )

        cleanupAction.run()

        Truth.assertThat(dispatcher.unregisteredCallbacks).containsExactly(callback)
    }

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.R)
    fun cleanupAction_detachesChildViewOnMainThread() {
        val display = activity.getSystemService(DisplayManager::class.java).displays[0]
        val displayContext = activity.createDisplayContext(display!!)
        val parent = FrameLayout(displayContext)
        val child = View(displayContext)
        parent.addView(child)
        val surfaceControlViewHost = SurfaceControlViewHost(activity, display, Binder())

        val cleanupAction =
            PanelEntityImpl.PanelEntityCleanupAction(
                surfaceControlViewHost = surfaceControlViewHost,
                backDispatcher = null,
                onBackInvokedCallback = null,
                wrapperViewGroupRef = WeakReference(parent),
                childViewRef = WeakReference(child),
            )

        cleanupAction.run()
        Truth.assertThat(child.parent).isNull()
    }

    @Test
    fun dispose_executesSuccessfullyWithoutThrowing() {
        val display = activity.getSystemService(DisplayManager::class.java).displays[0]
        val displayContext = activity.createDisplayContext(display!!)
        val view = View(displayContext)

        val panelEntity =
            PanelEntityImpl(
                displayContext,
                xrExtensions.createNode(),
                view,
                xrExtensions,
                sceneNodeRegistry,
                K_VGA_RESOLUTION_PX,
                "test",
                fakeExecutor,
            )

        panelEntity.dispose()
        fakeExecutor.runAll()
        ShadowLooper.idleMainLooper()
    }

    @Test
    fun dispose_detachesReparentedView() {
        val childView = View(activity)
        Truth.assertThat(childView.parent).isNull()

        val panelEntity = createPanelEntity(K_VGA_RESOLUTION_PX, childView)

        val wrapper = childView.parent
        Truth.assertThat(wrapper).isNotNull()
        Truth.assertThat(wrapper).isInstanceOf(ViewGroup::class.java)

        panelEntity.dispose()
        fakeExecutor.runAll()
        ShadowLooper.idleMainLooper()

        Truth.assertThat(childView.parent).isNull()
    }

    @Test
    fun garbageCollection_detachesReparentedView() {
        val display = activity.getSystemService(DisplayManager::class.java).displays[0]
        val displayContext = activity.createDisplayContext(display!!)
        val childView = View(displayContext)
        Truth.assertThat(childView.parent).isNull()

        fun createAndDropPanelEntity(): java.lang.ref.WeakReference<PanelEntityImpl> {
            val entity =
                PanelEntityImpl(
                    displayContext,
                    xrExtensions.createNode(),
                    childView,
                    xrExtensions,
                    sceneNodeRegistry,
                    PixelDimensions(
                        K_VGA_RESOLUTION_PX.width.toInt(),
                        K_VGA_RESOLUTION_PX.height.toInt(),
                    ),
                    "panel",
                    fakeExecutor,
                )
            return java.lang.ref.WeakReference(entity)
        }

        val weakRef = createAndDropPanelEntity()
        val wrapper = childView.parent
        Truth.assertThat(wrapper).isNotNull()
        Truth.assertThat(wrapper).isInstanceOf(ViewGroup::class.java)

        MemoryUtils.assertGarbageCollected(
            weakRef = weakRef,
            onAttempt = {
                fakeExecutor.runAll()
                ShadowLooper.idleMainLooper()
            },
            afterGcCondition = {
                ShadowLooper.idleMainLooper()
                childView.parent == null
            },
        )
        ShadowLooper.idleMainLooper()
        Truth.assertThat(childView.parent).isNull()
    }

    @Test
    fun setSize_notifiesSetSizeCompleteListener() {
        val panelEntity = createPanelEntity(K_VGA_RESOLUTION_PX)
        var observedSize: Dimensions? = null
        val listener = Runnable { observedSize = panelEntity.size }
        panelEntity.addOnSetSizeCompleteListener(fakeExecutor, listener)

        panelEntity.size = Dimensions(0.4f, 0.3f, 0f)
        Truth.assertThat(panelEntity.isWaitingForSetSize).isTrue()

        fakeExecutor.runAll()

        Truth.assertThat(observedSize).isEqualTo(Dimensions(0.4f, 0.3f, 0f))
        Truth.assertThat(panelEntity.isWaitingForSetSize).isFalse()
    }

    @Test
    fun dispose_clearsSetSizeCompleteListeners() {
        val panelEntity = createPanelEntity(K_VGA_RESOLUTION_PX)
        var listenerInvoked = false
        val listener = Runnable { listenerInvoked = true }
        panelEntity.addOnSetSizeCompleteListener(fakeExecutor, listener)

        panelEntity.size = Dimensions(0.4f, 0.3f, 0f)
        Truth.assertThat(panelEntity.isWaitingForSetSize).isTrue()

        panelEntity.dispose()
        Truth.assertThat(panelEntity.isWaitingForSetSize).isFalse()

        fakeExecutor.runAll()

        Truth.assertThat(listenerInvoked).isFalse()
    }

    @Test
    fun getBlendingMode_defaultIsTransparent() {
        val panelEntity = createPanelEntity(K_VGA_RESOLUTION_PX)

        Truth.assertThat(panelEntity.blendingMode).isEqualTo(PanelEntity.BlendingMode.TRANSPARENT)
        Truth.assertThat(
                NewNodeRepository.getInstance()
                    .getPanelBlendMode(panelEntity.getNode().underlyingObject)
            )
            .isEqualTo(NewNodeTransaction.PANEL_BLEND_MODE_TRANSPARENT)
    }

    @Test
    fun setBlendingMode_onApiV4_SupportsSettingOpaqueBlendMode() {
        xrDeviceTestRule.spatialApiVersion = SpatialApiVersions.SPATIAL_API_V4
        ShadowXrExtensions.extract(xrExtensions).setApiVersion(SpatialApiVersions.SPATIAL_API_V4)
        val panelEntity = createPanelEntity(K_VGA_RESOLUTION_PX)

        panelEntity.blendingMode = PanelEntity.BlendingMode.OPAQUE

        Truth.assertThat(panelEntity.blendingMode).isEqualTo(PanelEntity.BlendingMode.OPAQUE)
        Truth.assertThat(
                NewNodeRepository.getInstance()
                    .getPanelBlendMode(panelEntity.getNode().underlyingObject)
            )
            .isEqualTo(NewNodeTransaction.PANEL_BLEND_MODE_OPAQUE)
    }

    @Test
    fun setBlendingMode_onApiV4_SupportsResettingBlendMode() {
        xrDeviceTestRule.spatialApiVersion = SpatialApiVersions.SPATIAL_API_V4
        ShadowXrExtensions.extract(xrExtensions).setApiVersion(SpatialApiVersions.SPATIAL_API_V4)
        val panelEntity = createPanelEntity(K_VGA_RESOLUTION_PX)

        panelEntity.blendingMode = PanelEntity.BlendingMode.OPAQUE
        panelEntity.blendingMode = PanelEntity.BlendingMode.TRANSPARENT

        Truth.assertThat(panelEntity.blendingMode).isEqualTo(PanelEntity.BlendingMode.TRANSPARENT)
        Truth.assertThat(
                NewNodeRepository.getInstance()
                    .getPanelBlendMode(panelEntity.getNode().underlyingObject)
            )
            .isEqualTo(NewNodeTransaction.PANEL_BLEND_MODE_TRANSPARENT)
    }

    @Test
    fun setBlendingMode_onApiBelowV4_ThrowsForSettingOpaque() {
        xrDeviceTestRule.spatialApiVersion = SpatialApiVersions.SPATIAL_API_V3
        ShadowXrExtensions.extract(xrExtensions).setApiVersion(SpatialApiVersions.SPATIAL_API_V3)
        val panelEntity = createPanelEntity(K_VGA_RESOLUTION_PX)

        Assert.assertThrows(UnsupportedOperationException::class.java) {
            panelEntity.blendingMode = PanelEntity.BlendingMode.OPAQUE
        }
    }

    @Test
    fun setBlendingMode_onApiBelowV4_SupportsGetter() {
        xrDeviceTestRule.spatialApiVersion = SpatialApiVersions.SPATIAL_API_V3
        ShadowXrExtensions.extract(xrExtensions).setApiVersion(SpatialApiVersions.SPATIAL_API_V3)
        val panelEntity = createPanelEntity(K_VGA_RESOLUTION_PX)

        Truth.assertThat(panelEntity.blendingMode).isEqualTo(PanelEntity.BlendingMode.TRANSPARENT)
    }

    @Test
    fun setBlendingMode_onApiBelowV4_SupportsSetTransparent() {
        xrDeviceTestRule.spatialApiVersion = SpatialApiVersions.SPATIAL_API_V3
        ShadowXrExtensions.extract(xrExtensions).setApiVersion(SpatialApiVersions.SPATIAL_API_V3)
        val panelEntity = createPanelEntity(K_VGA_RESOLUTION_PX)

        // Note this doesn't throw; it's a no-op.
        panelEntity.blendingMode = PanelEntity.BlendingMode.TRANSPARENT

        Truth.assertThat(panelEntity.blendingMode).isEqualTo(PanelEntity.BlendingMode.TRANSPARENT)
    }

    companion object {
        private val K_VGA_RESOLUTION_PX = Dimensions(640f, 480f, 0f)
        private val K_HD_RESOLUTION_PX = Dimensions(1280f, 720f, 0f)
    }
}
