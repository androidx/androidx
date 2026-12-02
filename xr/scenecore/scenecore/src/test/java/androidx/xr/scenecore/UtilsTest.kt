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
package androidx.xr.scenecore

import androidx.xr.arcore.PlaneLabel
import androidx.xr.arcore.PlaneType
import androidx.xr.runtime.math.FloatSize3d
import androidx.xr.runtime.math.IntSize2d
import androidx.xr.runtime.math.Matrix4
import androidx.xr.runtime.math.Pose
import androidx.xr.runtime.math.Quaternion
import androidx.xr.runtime.math.Ray
import androidx.xr.runtime.math.Vector3
import androidx.xr.scenecore.ScenePose.HitTestFilter
import androidx.xr.scenecore.runtime.ActivitySpace as RtActivitySpace
import androidx.xr.scenecore.runtime.AnchorPlacement as RtAnchorPlacement
import androidx.xr.scenecore.runtime.Dimensions as RuntimeDimensions
import androidx.xr.scenecore.runtime.Entity as RuntimeEntity
import androidx.xr.scenecore.runtime.HitTestResult as RuntimeHitTestResult
import androidx.xr.scenecore.runtime.InputEvent as RuntimeInputEvent
import androidx.xr.scenecore.runtime.InputEvent.HitInfo as RuntimeHitInfo
import androidx.xr.scenecore.runtime.MoveEvent as RuntimeMoveEvent
import androidx.xr.scenecore.runtime.PanelEntity as RtPanelEntity
import androidx.xr.scenecore.runtime.PerceivedResolutionResult as RuntimePerceivedResolutionResult
import androidx.xr.scenecore.runtime.PixelDimensions as RuntimePixelDimensions
import androidx.xr.scenecore.runtime.PlaneSemantic as RtPlaneSemantic
import androidx.xr.scenecore.runtime.PlaneType as RtPlaneType
import androidx.xr.scenecore.runtime.ResizeEvent as RuntimeResizeEvent
import androidx.xr.scenecore.runtime.ScenePose.HitTestFilter as RtHitTestFilter
import androidx.xr.scenecore.runtime.SceneRuntime
import androidx.xr.scenecore.runtime.SpatialCapabilities as RuntimeSpatialCapabilities
import androidx.xr.scenecore.runtime.SpatialPointerIcon as RtSpatialPointerIcon
import androidx.xr.scenecore.runtime.SpatialVisibility as RuntimeSpatialVisibility
import androidx.xr.scenecore.runtime.TextureSampler as RuntimeTextureSampler
import com.google.common.truth.Truth.assertThat
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import org.junit.Test
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

class UtilsTest {
    @Test
    fun verifyDefaultPoseIsIdentity() {
        val rtPose = Pose.Identity

        assertThat(rtPose.translation.x).isZero()
        assertThat(rtPose.translation.y).isZero()
        assertThat(rtPose.translation.z).isZero()
        assertThat(rtPose.rotation.x).isZero()
        assertThat(rtPose.rotation.y).isZero()
        assertThat(rtPose.rotation.z).isZero()
        assertThat(rtPose.rotation.w).isEqualTo(1f)
    }

    @Test
    fun verifyPoseToRtPoseConversion() {
        val rtPose = Pose(Vector3(1f, 2f, 3f), Quaternion(1f, 2f, 3f, 4f))

        assertThat(rtPose.translation.x).isEqualTo(1f)
        assertThat(rtPose.translation.y).isEqualTo(2f)
        assertThat(rtPose.translation.z).isEqualTo(3f)

        // The quaternion is always normalized, so the retrieved values differ from the original
        // ones.
        assertThat(rtPose.rotation.x).isWithin(1e-5f).of(0.18257418f)
        assertThat(rtPose.rotation.y).isWithin(1e-5f).of(0.36514837f)
        assertThat(rtPose.rotation.z).isWithin(1e-5f).of(0.5477225f)
        assertThat(rtPose.rotation.w).isWithin(1e-5f).of(0.73029673f)
    }

    @Test
    fun verifyRtPoseToPoseConversion() {
        val pose = Pose(Vector3(1f, 2f, 3f), Quaternion(1f, 2f, 3f, 4f))

        assertThat(pose.translation.x).isEqualTo(1f)
        assertThat(pose.translation.y).isEqualTo(2f)
        assertThat(pose.translation.z).isEqualTo(3f)

        // The quaternion is always normalized, so the retrieved values differ from the original
        // ones.
        assertThat(pose.rotation.x).isWithin(1e-5f).of(0.18257418f)
        assertThat(pose.rotation.y).isWithin(1e-5f).of(0.36514837f)
        assertThat(pose.rotation.z).isWithin(1e-5f).of(0.5477225f)
        assertThat(pose.rotation.w).isWithin(1e-5f).of(0.73029673f)
    }

    @Test
    fun verifyRtVector3toVector3() {
        val vector3: Vector3 = Vector3(1f, 2f, 3f)
        assertThat(vector3.x).isEqualTo(1f)
        assertThat(vector3.y).isEqualTo(2f)
        assertThat(vector3.z).isEqualTo(3f)
    }

    @Test
    fun verifyVector3toRtVector3() {
        val rtVector3: Vector3 = Vector3(1f, 2f, 3f)
        assertThat(rtVector3.x).isEqualTo(1f)
        assertThat(rtVector3.y).isEqualTo(2f)
        assertThat(rtVector3.z).isEqualTo(3f)
    }

    @Test
    fun verifyRtMoveEventToMoveEvent() {
        val vector0 = Vector3(0f, 0f, 0f)
        val vector1 = Vector3(1f, 1f, 1f)
        val vector2 = Vector3(2f, 2f, 2f)

        val initialInputRay = Ray(vector0, vector1)
        val currentInputRay = Ray(vector1, vector2)
        val entityRegistry = EntityRegistry()
        val activitySpace = mock<RtActivitySpace>()
        val mockEntity = mock<Entity>()
        entityRegistry.setEntityForRtEntity(activitySpace, mockEntity)
        val moveEvent =
            requireNotNull(
                RuntimeMoveEvent(
                        RuntimeMoveEvent.MOVE_STATE_ONGOING,
                        initialInputRay,
                        currentInputRay,
                        Pose(),
                        Pose(vector1, Quaternion.Identity),
                        vector1,
                        vector1,
                        activitySpace,
                        null,
                        null,
                    )
                    .toMoveEvent(entityRegistry)
            )

        assertThat(moveEvent.moveState).isEqualTo(MoveEvent.MOVE_STATE_ONGOING)

        assertThat(moveEvent.initialInputRay.origin.x).isEqualTo(0f)
        assertThat(moveEvent.initialInputRay.origin.y).isEqualTo(0f)
        assertThat(moveEvent.initialInputRay.origin.z).isEqualTo(0f)
        assertThat(moveEvent.initialInputRay.direction.x).isEqualTo(1f)
        assertThat(moveEvent.initialInputRay.direction.y).isEqualTo(1f)
        assertThat(moveEvent.initialInputRay.direction.z).isEqualTo(1f)

        assertThat(moveEvent.currentInputRay.origin.x).isEqualTo(1f)
        assertThat(moveEvent.currentInputRay.origin.y).isEqualTo(1f)
        assertThat(moveEvent.currentInputRay.origin.z).isEqualTo(1f)
        assertThat(moveEvent.currentInputRay.direction.x).isEqualTo(2f)
        assertThat(moveEvent.currentInputRay.direction.y).isEqualTo(2f)
        assertThat(moveEvent.currentInputRay.direction.z).isEqualTo(2f)

        assertThat(moveEvent.previousPose.translation.x).isEqualTo(0f)
        assertThat(moveEvent.previousPose.translation.y).isEqualTo(0f)
        assertThat(moveEvent.previousPose.translation.z).isEqualTo(0f)
        assertThat(moveEvent.previousPose.rotation.x).isEqualTo(0f)
        assertThat(moveEvent.previousPose.rotation.y).isEqualTo(0f)
        assertThat(moveEvent.previousPose.rotation.z).isEqualTo(0f)
        assertThat(moveEvent.previousPose.rotation.w).isEqualTo(1f)

        assertThat(moveEvent.currentPose.translation.x).isEqualTo(1f)
        assertThat(moveEvent.currentPose.translation.y).isEqualTo(1f)
        assertThat(moveEvent.currentPose.translation.z).isEqualTo(1f)
        assertThat(moveEvent.currentPose.rotation.x).isEqualTo(0f)
        assertThat(moveEvent.currentPose.rotation.y).isEqualTo(0f)
        assertThat(moveEvent.currentPose.rotation.z).isEqualTo(0f)
        assertThat(moveEvent.currentPose.rotation.w).isEqualTo(1f)

        assertThat(moveEvent.previousScale).isEqualTo(1f)

        assertThat(moveEvent.currentScale).isEqualTo(1f)
    }

    @Test
    fun toMoveEvent_returnsNull_whenParentNotRegistered() {
        val vector0 = Vector3(0f, 0f, 0f)
        val vector1 = Vector3(1f, 1f, 1f)
        val vector2 = Vector3(2f, 2f, 2f)

        val initialInputRay = Ray(vector0, vector1)
        val currentInputRay = Ray(vector1, vector2)
        val entityRegistry = EntityRegistry()
        val activitySpace = mock<RtActivitySpace>()

        val moveEvent =
            RuntimeMoveEvent(
                    RuntimeMoveEvent.MOVE_STATE_ONGOING,
                    initialInputRay,
                    currentInputRay,
                    Pose(),
                    Pose(vector1, Quaternion.Identity),
                    vector1,
                    vector1,
                    activitySpace,
                    null,
                    null,
                )
                .toMoveEvent(entityRegistry)

        assertThat(moveEvent).isNull()
    }

    @Test
    fun verifyRtInputEventToInputEventConversion() {
        val entityRegistry = EntityRegistry()
        val activitySpace = mock<RtActivitySpace>()
        val mockEntity = mock<Entity>()
        entityRegistry.setEntityForRtEntity(activitySpace, mockEntity)
        val inputEvent =
            RuntimeInputEvent(
                    RuntimeInputEvent.Source.HANDS,
                    RuntimeInputEvent.Pointer.LEFT,
                    123456789,
                    Vector3(1f, 2f, 3f),
                    Vector3(4f, 5f, 6f),
                    RuntimeInputEvent.Action.DOWN,
                    emptyList(),
                )
                .toInputEvent(entityRegistry)
        assertThat(inputEvent.source).isEqualTo(InputEvent.Source.HANDS)
        assertThat(inputEvent.pointerType).isEqualTo(InputEvent.Pointer.LEFT)
        assertThat(inputEvent.timestamp).isEqualTo(123456789)
        assertThat(inputEvent.origin.x).isEqualTo(1f)
        assertThat(inputEvent.origin.y).isEqualTo(2f)
        assertThat(inputEvent.origin.z).isEqualTo(3f)
        assertThat(inputEvent.direction.x).isEqualTo(4f)
        assertThat(inputEvent.direction.y).isEqualTo(5f)
        assertThat(inputEvent.direction.z).isEqualTo(6f)
        assertThat(inputEvent.action).isEqualTo(InputEvent.Action.DOWN)
        assertThat(inputEvent.hitInfoList).isEmpty()
    }

    @Test
    fun verifyRtHitInfoToHitInfoConversion() {
        val entityRegistry = EntityRegistry()
        val rtMockEntity = mock<RuntimeEntity>()
        val mockEntity = mock<Entity>()
        entityRegistry.setEntityForRtEntity(rtMockEntity, mockEntity)
        val hitPosition = Vector3(1f, 2f, 3f)
        val transform = Matrix4.Identity
        val hitInfo = RuntimeHitInfo(rtMockEntity, hitPosition, transform).toHitInfo(entityRegistry)

        assertThat(hitInfo).isNotNull()
        assertThat(hitInfo!!.inputEntity).isEqualTo(mockEntity)
        assertThat(hitInfo.hitPosition).isEqualTo(hitPosition)
        assertThat(hitInfo.transform).isEqualTo(transform)
    }

    @Test
    fun verifyRtHitInfoToHitInfoConversionWhenEntityNotFound() {
        val entityRegistry = EntityRegistry()
        val rtMockEntity = mock<RuntimeEntity>()
        val hitPosition = Vector3(1f, 2f, 3f)
        val transform = Matrix4.Identity
        val hitInfo = RuntimeHitInfo(rtMockEntity, hitPosition, transform).toHitInfo(entityRegistry)

        // EntityRegistry does not have the entity for the given RuntimeEntity, so the hit info is
        // null.
        assertThat(hitInfo).isNull()
    }

    @Test
    fun verifyRtDimensionsToFloatSize3d() {
        val dimensions: FloatSize3d = RuntimeDimensions(2f, 4f, 6f).toFloatSize3d()

        assertThat(dimensions.width).isEqualTo(2f)
        assertThat(dimensions.height).isEqualTo(4f)
        assertThat(dimensions.depth).isEqualTo(6f)
    }

    @Test
    fun verifyRtPixelDimensionsToIntSize2d() {
        val pixelDimensions: IntSize2d = RuntimePixelDimensions(14, 15).toIntSize2d()

        assertThat(pixelDimensions.width).isEqualTo(14)
        assertThat(pixelDimensions.height).isEqualTo(15)
    }

    @Test
    fun verifyIntSize2dToRtPixelDimensions() {
        val pixelDimensions: IntSize2d = RuntimePixelDimensions(17, 18).toIntSize2d()

        assertThat(pixelDimensions.width).isEqualTo(17)
        assertThat(pixelDimensions.height).isEqualTo(18)
    }

    @Test
    fun verifyRuntimeResizeEventToResizeEvent() {
        val entity = mock<Entity>()

        val resizeEvent: ResizeEvent =
            RuntimeResizeEvent(RuntimeResizeEvent.RESIZE_STATE_START, RuntimeDimensions(1f, 3f, 5f))
                .toResizeEvent(entity)

        assertThat(resizeEvent.entity).isEqualTo(entity)
        assertThat(resizeEvent.resizeState).isEqualTo(ResizeEvent.ResizeState.START)
        assertThat(resizeEvent.newSize.width).isEqualTo(1f)
        assertThat(resizeEvent.newSize.height).isEqualTo(3f)
        assertThat(resizeEvent.newSize.depth).isEqualTo(5f)
    }

    @Test
    fun runtimeSpatialCapabilitiesToSpatialCapabilities_noCapabilities() {
        val caps = RuntimeSpatialCapabilities(0).toSpatialCapabilities()
        assertThat(caps.isEmpty()).isTrue()
    }

    @Test
    fun runtimeSpatialCapabilitiesToSpatialCapabilities_singleCapability() {
        var caps =
            RuntimeSpatialCapabilities(RuntimeSpatialCapabilities.SPATIAL_CAPABILITY_UI)
                .toSpatialCapabilities()
        assertThat(caps).isEqualTo(setOf(SpatialCapability.SPATIAL_UI))

        caps =
            RuntimeSpatialCapabilities(RuntimeSpatialCapabilities.SPATIAL_CAPABILITY_SPATIAL_AUDIO)
                .toSpatialCapabilities()
        assertThat(caps).isEqualTo(setOf(SpatialCapability.SPATIAL_AUDIO))
    }

    @Test
    fun runtimeSpatialCapabilitiesToSpatialCapabilities_allCapabilities() {
        val caps =
            RuntimeSpatialCapabilities(
                    RuntimeSpatialCapabilities.SPATIAL_CAPABILITY_UI or
                        RuntimeSpatialCapabilities.SPATIAL_CAPABILITY_3D_CONTENT or
                        RuntimeSpatialCapabilities.SPATIAL_CAPABILITY_PASSTHROUGH_CONTROL or
                        RuntimeSpatialCapabilities.SPATIAL_CAPABILITY_APP_ENVIRONMENT or
                        RuntimeSpatialCapabilities.SPATIAL_CAPABILITY_SPATIAL_AUDIO or
                        RuntimeSpatialCapabilities.SPATIAL_CAPABILITY_EMBED_ACTIVITY
                )
                .toSpatialCapabilities()

        val allCaps =
            setOf(
                SpatialCapability.APP_ENVIRONMENT,
                SpatialCapability.EMBED_ACTIVITY,
                SpatialCapability.PASSTHROUGH_CONTROL,
                SpatialCapability.SPATIAL_3D_CONTENT,
                SpatialCapability.SPATIAL_AUDIO,
                SpatialCapability.SPATIAL_UI,
            )

        assertThat(caps).isEqualTo(allCaps)
    }

    @Test
    fun runtimeSpatialCapabilitiesToSpatialCapabilities_mixedCapabilities() {
        var caps =
            RuntimeSpatialCapabilities(
                    RuntimeSpatialCapabilities.SPATIAL_CAPABILITY_3D_CONTENT or
                        RuntimeSpatialCapabilities.SPATIAL_CAPABILITY_SPATIAL_AUDIO
                )
                .toSpatialCapabilities()
        var expectedCaps =
            setOf(SpatialCapability.SPATIAL_3D_CONTENT, SpatialCapability.SPATIAL_AUDIO)
        assertThat(caps).isEqualTo(expectedCaps)

        caps =
            RuntimeSpatialCapabilities(
                    RuntimeSpatialCapabilities.SPATIAL_CAPABILITY_UI or
                        RuntimeSpatialCapabilities.SPATIAL_CAPABILITY_PASSTHROUGH_CONTROL or
                        RuntimeSpatialCapabilities.SPATIAL_CAPABILITY_APP_ENVIRONMENT or
                        RuntimeSpatialCapabilities.SPATIAL_CAPABILITY_EMBED_ACTIVITY
                )
                .toSpatialCapabilities()
        expectedCaps =
            setOf(
                SpatialCapability.SPATIAL_UI,
                SpatialCapability.PASSTHROUGH_CONTROL,
                SpatialCapability.APP_ENVIRONMENT,
                SpatialCapability.EMBED_ACTIVITY,
            )
        assertThat(caps).isEqualTo(expectedCaps)
    }

    @Test
    fun RtSpatialVisibilityToSpatialVisibility_convertsCorrectly() {
        assertThat(
                listOf(
                        RuntimeSpatialVisibility(RuntimeSpatialVisibility.UNKNOWN),
                        RuntimeSpatialVisibility(RuntimeSpatialVisibility.OUTSIDE_FOV),
                        RuntimeSpatialVisibility(RuntimeSpatialVisibility.PARTIALLY_WITHIN_FOV),
                        RuntimeSpatialVisibility(RuntimeSpatialVisibility.WITHIN_FOV),
                    )
                    .map { it.toSpatialVisibility() }
            )
            .containsExactly(
                SpatialVisibility.UNKNOWN,
                SpatialVisibility.OUTSIDE_FIELD_OF_VIEW,
                SpatialVisibility.PARTIALLY_WITHIN_FIELD_OF_VIEW,
                SpatialVisibility.WITHIN_FIELD_OF_VIEW,
            )
            .inOrder()
    }

    @Test
    fun intToSpatialVisibility_convertsCorrectly() {
        assertThat(
                listOf(
                        RuntimeSpatialVisibility.UNKNOWN,
                        RuntimeSpatialVisibility.OUTSIDE_FOV,
                        RuntimeSpatialVisibility.PARTIALLY_WITHIN_FOV,
                        RuntimeSpatialVisibility.WITHIN_FOV,
                    )
                    .map { it.toSpatialVisibilityValue() }
            )
            .containsExactly(
                SpatialVisibility.UNKNOWN,
                SpatialVisibility.OUTSIDE_FIELD_OF_VIEW,
                SpatialVisibility.PARTIALLY_WITHIN_FIELD_OF_VIEW,
                SpatialVisibility.WITHIN_FIELD_OF_VIEW,
            )
            .inOrder()
    }

    @Test
    fun intToSpatialVisibility_invalidValue_throwsError() {
        assertFailsWith<IllegalStateException> { 100.toSpatialVisibilityValue() }
    }

    @Test
    fun intToMoveState_convertsCorrectly() {
        assertThat(
                listOf(
                        RuntimeMoveEvent.MOVE_STATE_START,
                        RuntimeMoveEvent.MOVE_STATE_ONGOING,
                        RuntimeMoveEvent.MOVE_STATE_END,
                    )
                    .map { it.toMoveState() }
            )
            .containsExactly(
                MoveEvent.MOVE_STATE_START,
                MoveEvent.MOVE_STATE_ONGOING,
                MoveEvent.MOVE_STATE_END,
            )
            .inOrder()
    }

    @Test
    fun intToMoveState_invalidValue_throwsError() {
        assertFailsWith<IllegalStateException> { 100.toMoveState() }
    }

    @Test
    fun intToResizeState_convertsCorrectly() {
        assertThat(
                listOf(
                        RuntimeResizeEvent.RESIZE_STATE_UNKNOWN,
                        RuntimeResizeEvent.RESIZE_STATE_START,
                        RuntimeResizeEvent.RESIZE_STATE_ONGOING,
                        RuntimeResizeEvent.RESIZE_STATE_END,
                    )
                    .map { it.toResizeState() }
            )
            .containsExactly(
                ResizeEvent.ResizeState.UNKNOWN,
                ResizeEvent.ResizeState.START,
                ResizeEvent.ResizeState.ONGOING,
                ResizeEvent.ResizeState.END,
            )
            .inOrder()
    }

    @Test
    fun intToResizeState_invalidValue_throwsError() {
        assertFailsWith<IllegalStateException> { 100.toResizeState() }
    }

    @Test
    fun intToInputEventSource_convertsCorrectly() {
        assertThat(
                listOf(
                        RuntimeInputEvent.Source.UNKNOWN,
                        RuntimeInputEvent.Source.HEAD,
                        RuntimeInputEvent.Source.CONTROLLER,
                        RuntimeInputEvent.Source.HANDS,
                        RuntimeInputEvent.Source.MOUSE,
                        RuntimeInputEvent.Source.GAZE_AND_GESTURE,
                    )
                    .map { it.toInputEventSource() }
            )
            .containsExactly(
                InputEvent.Source.UNKNOWN,
                InputEvent.Source.HEAD,
                InputEvent.Source.CONTROLLER,
                InputEvent.Source.HANDS,
                InputEvent.Source.MOUSE,
                InputEvent.Source.GAZE_AND_GESTURE,
            )
            .inOrder()
    }

    @Test
    fun intToInputEventSource_invalidValue_throwsError() {
        assertFailsWith<IllegalStateException> { 100.toInputEventSource() }
    }

    @Test
    fun intToInputEventPointerType_convertsCorrectly() {
        assertThat(
                listOf(
                        RuntimeInputEvent.Pointer.DEFAULT,
                        RuntimeInputEvent.Pointer.LEFT,
                        RuntimeInputEvent.Pointer.RIGHT,
                    )
                    .map { it.toInputEventPointer() }
            )
            .containsExactly(
                InputEvent.Pointer.DEFAULT,
                InputEvent.Pointer.LEFT,
                InputEvent.Pointer.RIGHT,
            )
            .inOrder()
    }

    @Test
    fun intToInputEventPointerType_invalidValue_throwsError() {
        assertFailsWith<IllegalStateException> { 100.toInputEventPointer() }
    }

    @Test
    fun intToInputEventAction_convertsCorrectly() {
        assertThat(
                listOf(
                        RuntimeInputEvent.Action.DOWN,
                        RuntimeInputEvent.Action.UP,
                        RuntimeInputEvent.Action.MOVE,
                        RuntimeInputEvent.Action.CANCEL,
                        RuntimeInputEvent.Action.HOVER_MOVE,
                        RuntimeInputEvent.Action.HOVER_ENTER,
                        RuntimeInputEvent.Action.HOVER_EXIT,
                    )
                    .map { it.toInputEventAction() }
            )
            .containsExactly(
                InputEvent.Action.DOWN,
                InputEvent.Action.UP,
                InputEvent.Action.MOVE,
                InputEvent.Action.CANCEL,
                InputEvent.Action.HOVER_MOVE,
                InputEvent.Action.HOVER_ENTER,
                InputEvent.Action.HOVER_EXIT,
            )
            .inOrder()
    }

    @Test
    fun intToInputEventAction_invalidValue_throwsError() {
        assertFailsWith<IllegalStateException> { 100.toInputEventAction() }
    }

    @Test
    fun anchorPlacementToRuntimeAnchorPlacement_setsCorrectly() {
        val mockRuntime = mock<SceneRuntime>()
        val mockAnchorPlacement1 = mock<RtAnchorPlacement>()
        val mockAnchorPlacement2 = mock<RtAnchorPlacement>()
        whenever(
                mockRuntime.createAnchorPlacementForPlanes(
                    setOf(RtPlaneType.HORIZONTAL),
                    RtPlaneSemantic.entries.toSet(),
                )
            )
            .thenReturn(mockAnchorPlacement1)
        whenever(
                mockRuntime.createAnchorPlacementForPlanes(
                    RtPlaneType.entries.toSet(),
                    setOf(RtPlaneSemantic.WALL, RtPlaneSemantic.FLOOR),
                )
            )
            .thenReturn(mockAnchorPlacement2)

        val anchorPlacement1 =
            AnchorPlacement.createForPlanes(
                anchorablePlaneOrientations = setOf(PlaneOrientation.HORIZONTAL)
            )
        val anchorPlacement2 =
            AnchorPlacement.createForPlanes(
                anchorablePlaneSemanticTypes =
                    setOf(PlaneSemanticType.WALL, PlaneSemanticType.FLOOR)
            )

        val rtPlacementSet =
            setOf(anchorPlacement1, anchorPlacement2).toRtAnchorPlacement(mockRuntime)

        assertThat(rtPlacementSet.size).isEqualTo(2)
        assertThat(rtPlacementSet).containsExactly(mockAnchorPlacement1, mockAnchorPlacement2)
    }

    @Test
    fun anchorPlacementToRuntimeAnchotPlacementEmptySet_returnsEmptySet() {
        val mockRuntime = mock<SceneRuntime>()

        val rtPlacementSet = emptySet<AnchorPlacement>().toRtAnchorPlacement(mockRuntime)

        assertThat(rtPlacementSet).isEmpty()
    }

    @Test
    fun planeTypeToSceneCoreOrientation_convertsCorrectly() {
        assertThat(
                listOf(
                        PlaneType.HORIZONTAL_UPWARD_FACING,
                        PlaneType.HORIZONTAL_DOWNWARD_FACING,
                        PlaneType.VERTICAL,
                    )
                    .map { it.toSceneCoreOrientation() }
            )
            .containsExactly(
                PlaneOrientation.HORIZONTAL,
                PlaneOrientation.HORIZONTAL,
                PlaneOrientation.VERTICAL,
            )
            .inOrder()
    }

    // TODO: b/500464864 - Cleanup when PlaneSemanticType.ANY is removed.
    @Suppress("DEPRECATION")
    @Test
    fun planeLabelToSceneCoreSemanticType_convertsCorrectly() {
        assertThat(
                listOf(
                        PlaneLabel.FLOOR,
                        PlaneLabel.TABLE,
                        PlaneLabel.WALL,
                        PlaneLabel.CEILING,
                        PlaneLabel.UNKNOWN,
                    )
                    .map { it.toSceneCoreSemanticType() }
            )
            .containsExactly(
                PlaneSemanticType.FLOOR,
                PlaneSemanticType.TABLE,
                PlaneSemanticType.WALL,
                PlaneSemanticType.CEILING,
                PlaneSemanticType.ANY,
            )
            .inOrder()
    }

    @Test
    fun intToTextureSampler_convertsCorrectly() {
        val sampler =
            TextureSampler(
                minificationFilter = TextureSampler.MinificationFilter.NEAREST,
                magnificationFilter = TextureSampler.MagnificationFilter.LINEAR,
                wrapModeHorizontal = TextureSampler.WrapMode.CLAMP_TO_EDGE,
                wrapModeVertical = TextureSampler.WrapMode.REPEAT,
                wrapModeDepth = TextureSampler.WrapMode.MIRRORED_REPEAT,
                compareMode = TextureSampler.CompareMode.NONE,
                compareFunction = TextureSampler.CompareFunction.LESSER_OR_EQUAL,
                anisotropyLog2 = 2,
            )

        val rtSampler: RuntimeTextureSampler = sampler.toRtTextureSampler()

        assertThat(rtSampler.wrapModeS).isEqualTo(RuntimeTextureSampler.CLAMP_TO_EDGE)
        assertThat(rtSampler.wrapModeT).isEqualTo(RuntimeTextureSampler.REPEAT)
        assertThat(rtSampler.wrapModeR).isEqualTo(RuntimeTextureSampler.MIRRORED_REPEAT)
        assertThat(rtSampler.minFilter).isEqualTo(RuntimeTextureSampler.NEAREST)
        assertThat(rtSampler.magFilter).isEqualTo(RuntimeTextureSampler.MAG_LINEAR)
        assertThat(rtSampler.compareMode).isEqualTo(RuntimeTextureSampler.NONE)
        assertThat(rtSampler.compareFunc).isEqualTo(RuntimeTextureSampler.LE)
        assertThat(rtSampler.anisotropyLog2).isEqualTo(2)
    }

    @Test
    fun runtimeHitTestResultToHitTestResult_convertsCorrectly() {
        val hitPosition = Vector3(1f, 2f, 3f)
        val surfaceNormal = Vector3(4f, 5f, 6f)
        val surfaceType = RuntimeHitTestResult.HitTestSurfaceType.HIT_TEST_RESULT_SURFACE_TYPE_PLANE
        val distance = 7f
        val rtHitTestResult =
            RuntimeHitTestResult(hitPosition, surfaceNormal, surfaceType, distance)
        val hitTestResult = rtHitTestResult.toHitTestResult()
        assertThat(hitTestResult!!.hitPosition).isEqualTo(hitPosition)
        assertThat(hitTestResult.surfaceNormal).isEqualTo(surfaceNormal)
        assertThat(hitTestResult.surfaceType).isEqualTo(HitTestResult.SurfaceType.PLANE)
        assertThat(hitTestResult.distance).isEqualTo(distance)
    }

    @Test
    fun runtimeHitTestResultWithNullToHitTestResult_convertsCorrectly() {
        val hitPosition = null
        val surfaceNormal = null
        val surfaceType =
            RuntimeHitTestResult.HitTestSurfaceType.HIT_TEST_RESULT_SURFACE_TYPE_UNKNOWN
        val distance = Float.POSITIVE_INFINITY
        val rtHitTestResult =
            RuntimeHitTestResult(hitPosition, surfaceNormal, surfaceType, distance)

        val hitTestResult = rtHitTestResult.toHitTestResult()

        assertNull(hitTestResult)
    }

    @Test
    fun hitTestFilterToRuntimeHitTestFilter_convertsCorrectly() {
        assertThat(
                listOf(
                        0,
                        HitTestFilter.SELF_SCENE,
                        HitTestFilter.OTHER_SCENES,
                        (HitTestFilter.SELF_SCENE or HitTestFilter.OTHER_SCENES),
                    )
                    .map { it.toRtHitTestFilter() }
            )
            .containsExactly(
                0,
                RtHitTestFilter.SELF_SCENE,
                RtHitTestFilter.OTHER_SCENES,
                RtHitTestFilter.SELF_SCENE or RtHitTestFilter.OTHER_SCENES,
            )
    }

    @Test
    fun runtimeHitTestSurfaceTypeToHitTestSurfaceType_convertsCorrectly() {
        assertThat(
                listOf(
                        RuntimeHitTestResult.HitTestSurfaceType
                            .HIT_TEST_RESULT_SURFACE_TYPE_UNKNOWN,
                        RuntimeHitTestResult.HitTestSurfaceType.HIT_TEST_RESULT_SURFACE_TYPE_PLANE,
                        RuntimeHitTestResult.HitTestSurfaceType.HIT_TEST_RESULT_SURFACE_TYPE_OBJECT,
                    )
                    .map { it.toHitTestSurfaceType() }
            )
            .containsExactly(
                HitTestResult.SurfaceType.UNKNOWN,
                HitTestResult.SurfaceType.PLANE,
                HitTestResult.SurfaceType.OBJECT,
            )
    }

    @Test
    fun spatialPointerIconToRtSpatialPointerIcon_convertsCorrectly() {
        assertThat(
                listOf(
                        SpatialPointerIcon.DEFAULT,
                        SpatialPointerIcon.NONE,
                        SpatialPointerIcon.CIRCLE,
                    )
                    .map { it.toRtSpatialPointerIcon() }
            )
            .containsExactly(
                RtSpatialPointerIcon.TYPE_DEFAULT,
                RtSpatialPointerIcon.TYPE_NONE,
                RtSpatialPointerIcon.TYPE_CIRCLE,
            )
            .inOrder()
    }

    @Test
    fun rtSpatialPointerIconToInt_convertsCorrectly() {
        assertThat(
                listOf(
                        RtSpatialPointerIcon.TYPE_DEFAULT,
                        RtSpatialPointerIcon.TYPE_NONE,
                        RtSpatialPointerIcon.TYPE_CIRCLE,
                    )
                    .map { it.toSpatialPointerIcon() }
            )
            .containsExactly(
                SpatialPointerIcon.DEFAULT,
                SpatialPointerIcon.NONE,
                SpatialPointerIcon.CIRCLE,
            )
            .inOrder()
    }

    @Test
    fun panelBlendingModeToRtPanelBlendingMode_convertsCorrectly() {
        assertThat(
                listOf(
                        PanelEntity.BlendingMode.TRANSPARENT,
                        PanelEntity.BlendingMode.OPAQUE,
                    )
                    .map { it.toRtBlendingMode() }
            )
            .containsExactly(
                RtPanelEntity.BlendingMode.TRANSPARENT,
                RtPanelEntity.BlendingMode.OPAQUE,
            )
            .inOrder()
    }

    @Test
    fun rtPanelBlendingModeToPanelBlendingMode_convertsCorrectly() {
        assertThat(
                listOf(
                        RtPanelEntity.BlendingMode.TRANSPARENT,
                        RtPanelEntity.BlendingMode.OPAQUE,
                    )
                    .map { it.toPanelEntityBlendingMode() }
            )
            .containsExactly(
                PanelEntity.BlendingMode.TRANSPARENT,
                PanelEntity.BlendingMode.OPAQUE,
            )
            .inOrder()
    }

    @Test
    fun rtPanelBlendingModeToPanelBlendingMode_invalidValue_throwsError() {
        assertFailsWith<IllegalStateException> { 100.toPanelEntityBlendingMode() }
    }

    @Test
    fun rtPerceivedResolutionResultSuccess_convertsCorrectly() {
        val runtimeSuccess =
            RuntimePerceivedResolutionResult.Success(RuntimePixelDimensions(100, 200))
        val result = runtimeSuccess.toPerceivedResolutionResult()

        assertThat(result).isInstanceOf(PerceivedResolutionResult.Success::class.java)
        val success = result as PerceivedResolutionResult.Success
        assertThat(success.perceivedResolution.width).isEqualTo(100)
        assertThat(success.perceivedResolution.height).isEqualTo(200)
    }

    @Test
    fun rtPerceivedResolutionResultEntityTooClose_convertsCorrectly() {
        val runtimeEntityTooClose = RuntimePerceivedResolutionResult.EntityTooClose()
        val result = runtimeEntityTooClose.toPerceivedResolutionResult()

        assertThat(result).isInstanceOf(PerceivedResolutionResult.EntityTooClose::class.java)
    }

    @Test
    fun rtPerceivedResolutionResultInvalidCameraView_convertsCorrectly() {
        val runtimeInvalidCamera = RuntimePerceivedResolutionResult.InvalidRenderViewpoint()
        val result = runtimeInvalidCamera.toPerceivedResolutionResult()

        assertThat(result)
            .isInstanceOf(PerceivedResolutionResult.InvalidRenderViewpoint::class.java)
    }
}
