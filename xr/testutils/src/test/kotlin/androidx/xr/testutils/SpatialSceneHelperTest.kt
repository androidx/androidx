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

package androidx.xr.testutils

import android.graphics.Rect
import androidx.xr.runtime.math.Pose
import androidx.xr.runtime.math.Quaternion
import androidx.xr.runtime.math.Vector2
import androidx.xr.runtime.math.Vector3
import androidx.xr.testutils.runtime.cpm.parseSpatialScene
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4

@RunWith(JUnit4::class)
class SpatialSceneHelperTest {
    @Test
    fun spatialNode_extractsAttributesCorrectly() {
        val node =
            SnapshotXrSpace(
                name = "TestNode",
                position = Vector3(1.0f, 2.0f, 3.0f),
                rotation = Quaternion(x = 0.0f, y = 0.0f, z = 0.0f, w = 1.0f),
                scale = Vector3(0.5f, 0.5f, 0.5f),
                surfaceBoundsInMeters = Vector2(0.4f, 0.3f),
            )

        assertEquals(Vector3(1.0f, 2.0f, 3.0f), node.position)
        // Hamilton [1, 0, 0, 0] -> Quaternion(x=0, y=0, z=0, w=1)
        assertEquals(Quaternion(0.0f, 0.0f, 0.0f, 1.0f), node.rotation)
        assertEquals(Vector3(0.5f, 0.5f, 0.5f), node.scale)
        assertEquals(Pose(Vector3(1.0f, 2.0f, 3.0f), Quaternion.Identity), node.pose)
        assertEquals(Vector2(0.4f, 0.3f), node.surfaceBoundsInMeters)
    }

    @Test
    fun spatialNode_defaultsWhenAttributesMissing() {
        val node = SnapshotXrSpace("EmptyNode")

        assertEquals(Vector3.Zero, node.position)
        assertEquals(Quaternion.Identity, node.rotation)
        assertEquals(Vector3.One, node.scale)
        assertEquals(Pose.Identity, node.pose)
        assertNull(node.surfaceBoundsInMeters)
    }

    @Test
    fun spatialNode_equalsHashCodeAndToString() {
        val node1 = SnapshotXrSpace(header = "Node Test id=1:", name = "Test", id = 1, depth = 2)
        val node2 = SnapshotXrSpace(header = "Node Test id=1:", name = "Test", id = 1, depth = 2)
        val node3 = SnapshotXrSpace(header = "Node Other id=2:", name = "Other", id = 2, depth = 2)

        assertEquals(node1, node2)
        assertEquals(node1.hashCode(), node2.hashCode())
        assertFalse(node1 == node3)
        assertFalse(node1.equals("NotASnapshotXrSpace"))

        val str = node1.toString()
        assertTrue(str.contains("Test"))
        assertTrue(str.contains("1"))
        assertTrue(str.contains("2"))
    }

    @Test
    fun spatialNode_equalsHashCode_whenIdUnassigned() {
        val unassigned1 = SnapshotXrSpace(header = "Node Test:", name = "Test", id = -1, depth = 2)
        val unassigned2 = SnapshotXrSpace(header = "Node Test:", name = "Test", id = -1, depth = 2)
        val unassignedDifferentHeader =
            SnapshotXrSpace(header = "Node Test (alt):", name = "Test", id = -1, depth = 2)
        val assigned10 = SnapshotXrSpace(header = "Node Test:", name = "Test", id = 10, depth = 2)
        val assigned20 = SnapshotXrSpace(header = "Node Test:", name = "Test", id = 20, depth = 2)

        assertEquals(unassigned1, unassigned2)
        assertEquals(unassigned1.hashCode(), unassigned2.hashCode())
        assertFalse(unassigned1 == unassignedDifferentHeader)
        assertFalse(unassigned1 == assigned10)
        assertFalse(assigned10 == unassigned1)
        assertFalse(assigned10 == assigned20)
    }

    @Test
    fun spatialNode_hierarchyRelationships() {
        val parent = SnapshotXrSpace("Parent", id = 1, depth = 0)
        val child = SnapshotXrSpace("Child", id = 2, depth = 2)
        val grandChild = SnapshotXrSpace("GrandChild", id = 3, depth = 4)

        parent.addChild(child)
        child.addChild(grandChild)

        assertEquals(parent, child.parent)
        assertEquals(child, grandChild.parent)
        assertTrue(parent.children.contains(child))
        assertTrue(child.children.contains(grandChild))

        assertTrue(grandChild.isDescendantOf(parent))
        assertTrue(grandChild.isDescendantOf(child))
        assertTrue(child.isDescendantOf(parent))
        assertFalse(parent.isDescendantOf(child))
        assertFalse(parent.isDescendantOf(grandChild))

        val descendants = parent.getDescendants()
        assertEquals(listOf(child, grandChild), descendants)
    }

    @Test
    fun spatialNode_windowPropertiesAndReformOptions() {
        val windowNode =
            SnapshotXrSpace(
                header = "Node window-task-10 (stateIndex=0) id=10:",
                name = "window-task-10",
                id = 10,
                depth = 2,
                isMovable = true,
                isResizable = true,
                isAndroid2d = false,
                isEmbeddedWindowLeash = false,
                isSysUi = false,
            )
        assertTrue(windowNode.isMovable)
        assertTrue(windowNode.isResizable)
        assertFalse(windowNode.isAndroid2d)
        assertFalse(windowNode.isEmbeddedWindowLeash)
        assertFalse(windowNode.isSysUi)

        val movableOnlyNode =
            SnapshotXrSpace(
                header = "Node SpatialRow (stateIndex=0) id=20:",
                name = "SpatialRow",
                id = 20,
                depth = 2,
                isMovable = true,
                isResizable = false,
            )
        assertTrue(movableOnlyNode.isMovable)
        assertFalse(movableOnlyNode.isResizable)

        val surfaceNode =
            SnapshotXrSpace(
                header = "Node Surface (stateIndex=0) id=30:",
                name = "#30",
                id = 30,
                depth = 4,
                surfaceBoundsInPixels = Vector2(800f, 600f),
                touchableRegion = Rect(0, 0, 800, 600),
                bufferSize = Vector2(800f, 600f),
                isAndroid2d = true,
                inputId = 123,
                canReceiveInput = true,
            )
        assertTrue(surfaceNode.isAndroid2d)
        assertEquals(123, surfaceNode.inputId)
        assertEquals(Vector2(800f, 600f), surfaceNode.bufferSize)
        assertTrue(surfaceNode.hasSurfaceBounds)
        assertTrue(surfaceNode.isInputTarget)
    }

    @Test
    fun spatialNode_propertyQueries_evaluatedCorrectly() {
        val rootNode = SnapshotXrSpace(header = "Node Root id=1:", name = "Root", id = 1, depth = 0)
        val taskRoot =
            SnapshotXrSpace(
                header = "Node space-root-task-1 id=2:",
                name = "space-root-task-1",
                id = 2,
                depth = 1,
            )
        val windowTask =
            SnapshotXrSpace(
                header = "Node window-task-1 id=5:",
                name = "window-task-1",
                id = 5,
                depth = 2,
                isSysUi = false,
            )
        val windowOverlay =
            SnapshotXrSpace(
                header = "Node window-MIRROR id=6:",
                name = "window-MIRROR_SYSTEM_ALERT",
                id = 6,
                depth = 2,
                isSysUi = true,
            )
        val panel =
            SnapshotXrSpace(
                header = "Node Panel id=21:",
                name = "ViewPanel:1",
                id = 21,
                depth = 7,
                isEmbeddedWindowLeash = true,
            )

        assertTrue(taskRoot.isTaskRoot)
        assertEquals(1, taskRoot.taskId)
        assertFalse(rootNode.isTaskRoot)

        assertTrue(windowOverlay.isSysUi)
        assertFalse(windowTask.isSysUi)

        assertTrue(panel.isEmbeddedWindowLeash)
        assertFalse(windowTask.isEmbeddedWindowLeash)
    }

    @Test
    fun spatialScene_constructedDirectlyWithNodes_populatesHierarchyAndTasks() {
        val rootNode = SnapshotXrSpace(header = "Node Root id=1:", name = "Root", id = 1, depth = 0)
        val taskRoot =
            SnapshotXrSpace(
                header = "Node space-root-task-77 id=2:",
                name = "space-root-task-77",
                id = 2,
                depth = 1,
            )
        val windowNode =
            SnapshotXrSpace(
                header = "Node com.example.app/MainActivity#101 id=3:",
                name = "com.example.app/MainActivity#101",
                id = 3,
                depth = 2,
            )
        taskRoot.addChild(windowNode)
        rootNode.addChild(taskRoot)

        val directScene =
            SnapshotXrScene(
                rootNodes = listOf(rootNode),
                taskPackageMap = mapOf(77 to "com.example.app"),
            )
        assertEquals(listOf(rootNode), directScene.rootNodes)
        val task = assertNotNull(directScene.findTaskById(77))
        assertEquals("com.example.app", task.packageName)
        assertEquals(task, directScene.findTaskByPackageName("com.example.app"))
    }

    @Test
    fun spatialNode_childOfHiddenTaskRoot_inheritsHiddenVisibility() {
        val rootNode = SnapshotXrSpace(header = "Node Root id=1:", name = "Root", id = 1, depth = 0)
        val hiddenTaskRoot =
            SnapshotXrSpace(
                header = "Node space-root-task-77 id=2:",
                name = "space-root-task-77",
                id = 2,
                depth = 1,
                isVisible = false,
            )
        val childNode =
            SnapshotXrSpace(
                header = "Node com.example.app/MainActivity#101 id=3:",
                name = "com.example.app/MainActivity#101",
                id = 3,
                depth = 2,
                isVisible = true,
            )
        hiddenTaskRoot.addChild(childNode)
        rootNode.addChild(hiddenTaskRoot)

        assertFalse(hiddenTaskRoot.isVisible)
        assertFalse(childNode.isVisible)

        val visibleTaskRoot =
            SnapshotXrSpace(
                header = "Node space-root-task-88 id=4:",
                name = "space-root-task-88",
                id = 4,
                depth = 1,
                isVisible = true,
            )
        val visibleChildNode =
            SnapshotXrSpace(
                header = "Node com.example.app/SecondActivity#102 id=5:",
                name = "com.example.app/SecondActivity#102",
                id = 5,
                depth = 2,
                isVisible = true,
            )
        visibleTaskRoot.addChild(visibleChildNode)
        rootNode.addChild(visibleTaskRoot)

        assertTrue(visibleTaskRoot.isVisible)
        assertTrue(visibleChildNode.isVisible)
    }

    @Test
    fun spatialTask_nodeQueries_findsNodesByPredicateAndName() {
        val dump =
            """
            Node Root (stateIndex=0) id=1:
              Node space-root-task-1 (stateIndex=0) id=2:
                Node space-transform-spatial-1 (stateIndex=0) id=3:
                  Node PrimaryPanel (stateIndex=0) id=4:
                  isAppSpatialEmbeddedWindowLeash=true
                    Node ChildPanel (stateIndex=0) id=5:
                    isAppSpatialEmbeddedWindowLeash=true
                    Node #6 (stateIndex=0) id=6:
                    input-id=6 canReceiveInput=true
            """
                .trimIndent()

        val scene = parseSpatialScene(dump)
        val task = assertNotNull(scene.findTaskById(1))
        val panelNames = task.findNodes { it.isEmbeddedWindowLeash }.map { it.name }
        assertEquals(listOf("PrimaryPanel", "ChildPanel"), panelNames)

        val inputTarget = assertNotNull(task.findNode { it.isInputTarget })
        assertEquals("#6", inputTarget.name)

        val foundChild = assertNotNull(task.findNodeByName("Child"))
        assertEquals("ChildPanel", foundChild.name)
    }

    @Test
    fun spatialNode_nodeWithHashInName_propertiesParsedCorrectly() {
        val panel =
            SnapshotXrSpace(
                header = "Node Panel (stateIndex=0) id=10:",
                name = "Panel #1 - Main Selection",
                id = 10,
                depth = 2,
                isEmbeddedWindowLeash = true,
            )
        assertEquals("Panel #1 - Main Selection", panel.name)
        assertTrue(panel.isEmbeddedWindowLeash)
    }

    @Test
    fun spatialNode_surfaceContainer_returnsActualSurfaceBounds() {
        val windowContainer =
            SnapshotXrSpace(
                header = "Node window-task-42 (stateIndex=0) id=1:",
                name = "window-task-42",
                id = 1,
                depth = 2,
            )
        val captionBar =
            SnapshotXrSpace(
                header = "Node TaskBar#0 (stateIndex=0) id=2:",
                name = "TaskBar#0",
                id = 2,
                depth = 3,
                isSysUi = true,
                isAndroid2d = true,
                surfaceBoundsInMeters = Vector2(0.384f, 0.128f),
                surfaceBoundsInPixels = Vector2(384f, 128f),
                touchableRegion = Rect(0, 0, 384, 128),
            )
        val surface =
            SnapshotXrSpace(
                header = "Node com.example.app/MainActivity#0 (stateIndex=0) id=3:",
                name = "com.example.app/MainActivity#0",
                id = 3,
                depth = 3,
                isSysUi = false,
                isAndroid2d = true,
                surfaceBoundsInMeters = Vector2(2.240f, 1.400f),
                surfaceBoundsInPixels = Vector2(2048f, 1280f),
                touchableRegion = Rect(0, 0, 2048, 1280),
            )

        // Attach decoration / SysUI caption bar and the application window surface to the container
        windowContainer.addChild(captionBar)
        windowContainer.addChild(surface)

        // Querying the surface container returns the actual surface bounds of the contained surface
        assertEquals(surface.surfaceBoundsInMeters, windowContainer.surfaceBoundsInMeters)
        assertEquals(surface.surfaceBoundsInPixels, windowContainer.surfaceBoundsInPixels)
        assertEquals(Vector2(2.240f, 1.400f), windowContainer.surfaceBoundsInMeters)
        assertEquals(Vector2(2048f, 1280f), windowContainer.surfaceBoundsInPixels)

        val containerTouch = assertNotNull(windowContainer.touchableRegion)
        val surfaceTouch = assertNotNull(surface.touchableRegion)
        assertEquals(surfaceTouch.left, containerTouch.left)
        assertEquals(surfaceTouch.top, containerTouch.top)
        assertEquals(surfaceTouch.right, containerTouch.right)
        assertEquals(surfaceTouch.bottom, containerTouch.bottom)

        assertEquals(surface.worldExtents, windowContainer.worldExtents)
        assertEquals(surface, windowContainer.primarySurfaceNode)

        val zeroSurface =
            SnapshotXrSpace(
                header = "Node ZeroSurface id=4:",
                name = "ZeroSurface",
                id = 4,
                depth = 3,
                isSysUi = false,
                isAndroid2d = true,
                surfaceBoundsInMeters = Vector2(0f, 0f),
                surfaceBoundsInPixels = Vector2(0f, 0f),
                bufferSize = Vector2(0f, 0f),
            )
        assertFalse(zeroSurface.hasSurfaceBounds)
        assertFalse(zeroSurface.isAndroid2dSurface)
    }

    @Test
    fun spatialNode_transformPointToWorld_andFromWorld_withScale() {
        val node =
            SnapshotXrSpace(
                name = "test-node",
                position = Vector3(1.0f, 2.0f, 3.0f),
                rotation = Quaternion(x = 0.0f, y = 0.7071068f, z = 0.0f, w = 0.7071068f),
                scale = Vector3(0.5f, 2.0f, 4.0f),
            )

        val localPoint = Vector3(1.0f, 1.0f, 1.0f)
        // Scaled local point: (0.5, 2.0, 4.0)
        // 90-degree Y rotation rotates (x, y, z) to (z, y, -x):
        // (4.0, 2.0, -0.5)
        // Add world position (1.0, 2.0, 3.0):
        // (5.0, 4.0, 2.5)
        val worldPoint = node.transformPointToWorld(localPoint)
        assertEquals(5.0f, worldPoint.x, 1e-4f)
        assertEquals(4.0f, worldPoint.y, 1e-4f)
        assertEquals(2.5f, worldPoint.z, 1e-4f)

        // Transform back from world to local
        val backToLocal = node.transformPointFromWorld(worldPoint)
        assertEquals(localPoint.x, backToLocal.x, 1e-4f)
        assertEquals(localPoint.y, backToLocal.y, 1e-4f)
        assertEquals(localPoint.z, backToLocal.z, 1e-4f)
    }

    @Test
    fun spatialNode_transformVectorToWorld_andFromWorld_withScale() {
        val node =
            SnapshotXrSpace(
                name = "test-node",
                position = Vector3(10.0f, 20.0f, 30.0f),
                rotation = Quaternion(x = 0.0f, y = 0.7071068f, z = 0.0f, w = 0.7071068f),
                scale = Vector3(0.5f, 2.0f, 4.0f),
            )

        val localVector = Vector3(1.0f, 1.0f, 1.0f)
        // Vectors ignore position offset; only scale and rotation apply:
        // (4.0, 2.0, -0.5)
        val worldVector = node.transformVectorToWorld(localVector)
        assertEquals(4.0f, worldVector.x, 1e-4f)
        assertEquals(2.0f, worldVector.y, 1e-4f)
        assertEquals(-0.5f, worldVector.z, 1e-4f)

        // Transform back from world to local
        val backToLocal = node.transformVectorFromWorld(worldVector)
        assertEquals(localVector.x, backToLocal.x, 1e-4f)
        assertEquals(localVector.y, backToLocal.y, 1e-4f)
        assertEquals(localVector.z, backToLocal.z, 1e-4f)
    }

    @Test
    fun spatialScene_toString_includesTaskAndRootNodeSummary() {
        val taskRoot = SnapshotXrSpace(name = "space-root-task-42", id = 42)
        val scene =
            SnapshotXrScene(listOf(taskRoot), taskPackageMap = mapOf(42 to "com.example.xr"))

        val summary = scene.toString()
        assertTrue(
            summary.contains(
                "SnapshotXrSpace(name='space-root-task-42', id=42, depth=0, taskId=42, packageName=com.example.xr"
            )
        )
        assertTrue(summary.contains("rootNodes=1"))
    }

    @Test
    fun spatialNode_isRendered_whenVisibleWithBounds_returnsTrue() {
        val renderedPanel =
            SnapshotXrSpace(
                name = "panel-visible",
                id = 1,
                depth = 1,
                isVisible = true,
                surfaceBoundsInMeters = Vector2(1.0f, 0.8f),
            )

        val rendered = renderedPanel.isRendered

        assertTrue(rendered)
    }

    @Test
    fun spatialNode_isRendered_whenHidden_returnsFalse() {
        val hiddenPanel =
            SnapshotXrSpace(
                name = "panel-hidden",
                id = 2,
                depth = 1,
                isVisible = false,
                surfaceBoundsInMeters = Vector2(1.0f, 0.8f),
            )

        val rendered = hiddenPanel.isRendered

        assertFalse(rendered)
    }

    @Test
    fun spatialNode_isRendered_withoutWorldExtents_returnsFalse() {
        val noBoundsNode = SnapshotXrSpace(name = "empty-node", id = 3, depth = 1, isVisible = true)

        val rendered = noBoundsNode.isRendered

        assertFalse(rendered)
    }

    @Test
    fun spatialNode_mainWindowLeash_prefersTaskWindowOverEmbeddedLeashes() {
        val taskRoot = SnapshotXrSpace(name = "space-root-task-7", id = 1, depth = 0)
        val embeddedLeash =
            SnapshotXrSpace(
                name = "embedded-panel",
                id = 2,
                depth = 1,
                isEmbeddedWindowLeash = true,
                isVisible = true,
                surfaceBoundsInMeters = Vector2(1.0f, 0.8f),
            )
        val taskLeash = SnapshotXrSpace(name = "task-window-container", id = 3, depth = 1)
        val taskWindowChild = SnapshotXrSpace(name = "window-task-7", id = 4, depth = 2)
        taskLeash.addChild(taskWindowChild)
        taskRoot.addChild(embeddedLeash)
        taskRoot.addChild(taskLeash)

        val selected = taskRoot.mainWindowLeash

        assertEquals(taskLeash, selected)
    }

    @Test
    fun spatialNode_mainWindowLeash_returnsStandaloneMainPanelLeashNode() {
        val taskRoot = SnapshotXrSpace(name = "space-root-task-7", id = 1, depth = 0)
        val embeddedLeash =
            SnapshotXrSpace(
                name = "embedded-panel",
                id = 2,
                depth = 1,
                isEmbeddedWindowLeash = true,
                isVisible = true,
                surfaceBoundsInMeters = Vector2(1.0f, 0.8f),
            )
        val mainPanelLeash =
            SnapshotXrSpace(
                name = "MainPanelAndTaskWindowLeashNode",
                id = 3,
                depth = 1,
                isVisible = true,
                surfaceBoundsInMeters = Vector2(1.2f, 0.9f),
            )
        taskRoot.addChild(embeddedLeash)
        taskRoot.addChild(mainPanelLeash)

        val selected = taskRoot.mainWindowLeash

        assertEquals(mainPanelLeash, selected)
    }

    @Test
    fun spatialNode_mainWindowLeash_prefersRenderedOverVisibleWithoutBoundsTaskWindowLeash() {
        val taskRoot = SnapshotXrSpace(name = "space-root-task-7", id = 1, depth = 0)
        val visibleOnlyTaskLeash =
            SnapshotXrSpace(name = "visible-task-leash", id = 2, depth = 1, isVisible = true)
        visibleOnlyTaskLeash.addChild(
            SnapshotXrSpace(name = "window-task-7-old", id = 3, depth = 2)
        )
        val renderedTaskLeash =
            SnapshotXrSpace(
                name = "rendered-task-leash",
                id = 4,
                depth = 1,
                isVisible = true,
                surfaceBoundsInMeters = Vector2(1.2f, 0.9f),
            )
        renderedTaskLeash.addChild(SnapshotXrSpace(name = "window-task-7-new", id = 5, depth = 2))
        taskRoot.addChild(visibleOnlyTaskLeash)
        taskRoot.addChild(renderedTaskLeash)

        val selected = taskRoot.mainWindowLeash

        assertEquals(renderedTaskLeash, selected)
    }

    @Test
    fun spatialNode_mainWindowLeash_prefersVisibleOverHiddenTaskWindowLeash() {
        val taskRoot = SnapshotXrSpace(name = "space-root-task-7", id = 1, depth = 0)
        val hiddenTaskLeash =
            SnapshotXrSpace(name = "hidden-task-leash", id = 2, depth = 1, isVisible = false)
        hiddenTaskLeash.addChild(SnapshotXrSpace(name = "window-task-7-old", id = 3, depth = 2))
        val visibleOnlyTaskLeash =
            SnapshotXrSpace(name = "visible-task-leash", id = 4, depth = 1, isVisible = true)
        visibleOnlyTaskLeash.addChild(
            SnapshotXrSpace(name = "window-task-7-new", id = 5, depth = 2)
        )
        taskRoot.addChild(hiddenTaskLeash)
        taskRoot.addChild(visibleOnlyTaskLeash)

        val selected = taskRoot.mainWindowLeash

        assertEquals(visibleOnlyTaskLeash, selected)
    }

    @Test
    fun spatialNode_mainWindowLeash_whenOnlyEmbeddedLeashesExist_returnsNull() {
        val taskRoot = SnapshotXrSpace(name = "space-root-task-8", id = 10, depth = 0)
        val embeddedPanel =
            SnapshotXrSpace(
                name = "embedded-panel",
                id = 11,
                depth = 1,
                isEmbeddedWindowLeash = true,
                isVisible = true,
                surfaceBoundsInMeters = Vector2(1.0f, 0.8f),
            )
        taskRoot.addChild(embeddedPanel)

        val selected = taskRoot.mainWindowLeash

        assertNull(selected)
    }

    @Test
    fun spatialNode_mainWindowLeash_whenOnlyActivityWindowLeashesExist_returnsNull() {
        val taskRoot = SnapshotXrSpace(name = "space-root-task-8", id = 10, depth = 0)
        val activityLeash =
            SnapshotXrSpace(
                name = "activity-window-container",
                id = 11,
                depth = 1,
                isVisible = true,
                surfaceBoundsInMeters = Vector2(1.0f, 0.8f),
            )
        activityLeash.addChild(SnapshotXrSpace(name = "task-8-window", id = 12, depth = 2))
        taskRoot.addChild(activityLeash)

        val selected = taskRoot.mainWindowLeash

        assertNull(selected)
    }

    @Test
    fun spatialNode_mainWindowLeash_prefersHiddenMainPanelOverRenderedActivityWindowLeash() {
        val taskRoot = SnapshotXrSpace(name = "space-root-task-8", id = 10, depth = 0)
        val hiddenMainPanelLeash =
            SnapshotXrSpace(
                name = "MainPanelAndTaskWindowLeashNode",
                id = 11,
                depth = 1,
                isVisible = false,
            )
        val activityLeash =
            SnapshotXrSpace(
                name = "activity-window-container",
                id = 12,
                depth = 1,
                isVisible = true,
                surfaceBoundsInMeters = Vector2(1.0f, 0.8f),
            )
        activityLeash.addChild(SnapshotXrSpace(name = "task-8-window", id = 13, depth = 2))
        taskRoot.addChild(hiddenMainPanelLeash)
        taskRoot.addChild(activityLeash)

        val selected = taskRoot.mainWindowLeash

        assertEquals(hiddenMainPanelLeash, selected)
    }

    @Test
    fun spatialNode_mainWindowLeash_ignoresEmbeddedActivityPanelWithOtherTaskId() {
        val taskRoot = SnapshotXrSpace(name = "space-root-task-8", id = 10, depth = 0)
        val activityPanelLeash =
            SnapshotXrSpace(
                name = "ActivityPanel-591da36e-4b21-4e7c-9213-bda54618d1e4",
                id = 11,
                depth = 1,
                isVisible = true,
                surfaceBoundsInMeters = Vector2(1.0f, 0.8f),
            )
        activityPanelLeash.addChild(SnapshotXrSpace(name = "window-task-999", id = 12, depth = 2))
        taskRoot.addChild(activityPanelLeash)

        assertNull(taskRoot.mainWindowLeash)

        val hiddenMainPanelLeash =
            SnapshotXrSpace(
                name = "MainPanelAndTaskWindowLeashNode",
                id = 13,
                depth = 1,
                isVisible = false,
            )
        taskRoot.addChild(hiddenMainPanelLeash)

        assertEquals(hiddenMainPanelLeash, taskRoot.mainWindowLeash)
    }

    @Test
    fun spatialNode_isSettled_usesMainWindowLeashVisibilityInsteadOfEmbeddedActivityPanel() {
        val taskRoot =
            SnapshotXrSpace(
                name = "space-root-task-8",
                id = 10,
                depth = 0,
                isVisible = true,
                isActive = true,
            )
        val spatialTransform =
            SnapshotXrSpace(
                name = "space-transform-spatial-8",
                id = 11,
                depth = 1,
                isVisible = true,
                isActive = true,
            )
        val activityPanelLeash =
            SnapshotXrSpace(
                name = "ActivityPanel-591da36e-4b21-4e7c-9213-bda54618d1e4",
                id = 12,
                depth = 2,
                isVisible = true,
                surfaceBoundsInMeters = Vector2(1.0f, 0.8f),
            )
        activityPanelLeash.addChild(
            SnapshotXrSpace(name = "window-task-999", id = 13, depth = 3, isVisible = true)
        )
        val hiddenMainPanel =
            SnapshotXrSpace(
                name = "MainPanelAndTaskWindowLeashNode",
                id = 14,
                depth = 2,
                isVisible = false,
            )
        spatialTransform.addChild(activityPanelLeash)
        spatialTransform.addChild(hiddenMainPanel)
        taskRoot.addChild(spatialTransform)

        assertFalse(taskRoot.isSettled(expectedMainPanelVisible = true))
        assertTrue(taskRoot.isSettled(expectedMainPanelVisible = false))
    }
}
