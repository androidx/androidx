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

package androidx.xr.scenecore.spatial.core

import android.app.Activity
import androidx.xr.runtime.math.BoundingBox
import androidx.xr.runtime.math.Vector3
import androidx.xr.scenecore.runtime.Component
import androidx.xr.scenecore.runtime.Dimensions
import androidx.xr.scenecore.runtime.GltfFeature
import androidx.xr.scenecore.runtime.MeshFeature
import androidx.xr.scenecore.runtime.NodeHolder
import androidx.xr.scenecore.runtime.ResizableComponent
import androidx.xr.scenecore.testing.FakeScheduledExecutorService
import com.android.extensions.xr.node.Node
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.TruthJUnit
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Config.TARGET_SDK])
class GeometryColliderHelperTest {
    private val activityController: ActivityController<Activity> =
        Robolectric.buildActivity(Activity::class.java)
    private val activity: Activity = activityController.create().start().get()
    private val fakeExecutor = FakeScheduledExecutorService()
    private val xrExtensions = SpatialCoreXrExtensionsHolderProvider.extensionsLegacy
    private val sceneNodeRegistry = SceneNodeRegistry()
    private lateinit var activitySpaceImpl: ActivitySpaceImpl

    @Before
    fun setUp() {
        TruthJUnit.assume().that(xrExtensions).isNotNull()
        activitySpaceImpl =
            ActivitySpaceImpl(
                xrExtensions.createNode(),
                activity,
                xrExtensions,
                sceneNodeRegistry,
                { xrExtensions.getSpatialState(activity) },
                fakeExecutor,
            )
    }

    private fun createGltfEntity(feature: GltfFeature): GltfEntityImpl {
        whenever(feature.getGltfModelBoundingBox())
            .thenReturn(BoundingBox.fromMinMax(Vector3.Zero, Vector3.One))
        whenever(feature.getNodeHolder())
            .thenReturn(NodeHolder<Node>(xrExtensions.createNode(), Node::class.java))
        return GltfEntityImpl(
            activity,
            feature,
            activitySpaceImpl,
            xrExtensions,
            sceneNodeRegistry,
            fakeExecutor,
        )
    }

    private fun createMeshEntity(feature: MeshFeature): MeshEntityImpl {
        whenever(feature.meshBoundingBox)
            .thenReturn(BoundingBox.fromMinMax(Vector3.Zero, Vector3.One))
        whenever(feature.getNodeHolder())
            .thenReturn(NodeHolder<Node>(xrExtensions.createNode(), Node::class.java))
        return MeshEntityImpl(
            activity,
            feature,
            activitySpaceImpl,
            xrExtensions,
            sceneNodeRegistry,
            fakeExecutor,
        )
    }

    private fun createResizableComponent(): ResizableComponentImpl =
        ResizableComponentImpl(
            fakeExecutor,
            xrExtensions,
            Dimensions(0f, 0f, 0f),
            Dimensions(10f, 10f, 10f),
        )

    private fun indexPermutations(items: List<Int>): List<List<Int>> {
        if (items.size <= 1) return listOf(items)
        val result = mutableListOf<List<Int>>()
        for (i in items.indices) {
            val head = items[i]
            val rest = items.filterIndexed { index, _ -> index != i }
            for (tail in indexPermutations(rest)) {
                result.add(listOf(head) + tail)
            }
        }
        return result
    }

    private fun createColliderPermutationComponents(): Pair<MovableComponentImpl, List<Component>> {
        val movable =
            MovableComponentImpl(
                systemMovable = true,
                scaleInZ = false,
                userAnchorable = false,
                activitySpaceImpl = activitySpaceImpl,
                entityShadowRenderer = null,
                runtimeExecutor = fakeExecutor,
            )
        val resizable = createResizableComponent()
        val rotatable = RotatableComponentImpl(fakeExecutor)
        val interactable = InteractableComponentImpl(fakeExecutor, mock())
        return movable to listOf(movable, resizable, rotatable, interactable)
    }

    private fun assertColliderLifetimeAcrossOrders(
        entity: AndroidXrEntity,
        attachOrder: List<Int>,
        detachOrder: List<Int>,
        verifyNeverTouched: () -> Unit,
        verifyColliderCounts: (trueCalls: Int, falseCalls: Int) -> Unit,
    ) {
        val (movable, components) = createColliderPermutationComponents()
        fun usesModelCollider(component: Component): Boolean = component !== movable

        val attached = mutableSetOf<Component>()
        var expectedEnableCalls = 0
        for (index in attachOrder) {
            val component = components[index]
            assertThat(entity.addComponent(component)).isTrue()
            attached.add(component)
            if (usesModelCollider(component)) {
                expectedEnableCalls++
            }
            if (attached.any(::usesModelCollider)) {
                verifyColliderCounts(expectedEnableCalls, 0)
            } else {
                // MovableComponentImpl uses the footprint collider rather than setColliderEnabled.
                verifyNeverTouched()
            }
        }

        for (index in detachOrder) {
            val component = components[index]
            entity.removeComponent(component)
            attached.remove(component)
            if (attached.any(::usesModelCollider)) {
                verifyColliderCounts(expectedEnableCalls, 0)
            } else {
                verifyColliderCounts(expectedEnableCalls, 1)
            }
        }
        entity.dispose()
    }

    @Test
    fun gltfEntityCollider_staysEnabledAcrossAllFourComponentPermutations() {
        for (order in indexPermutations(listOf(0, 1, 2, 3))) {
            for (detachOrder in listOf(order, order.reversed())) {
                val feature = mock<GltfFeature>()
                assertColliderLifetimeAcrossOrders(
                    entity = createGltfEntity(feature),
                    attachOrder = order,
                    detachOrder = detachOrder,
                    verifyNeverTouched = { verify(feature, never()).setColliderEnabled(any()) },
                    verifyColliderCounts = { trueCalls, falseCalls ->
                        verify(feature, times(trueCalls)).setColliderEnabled(true)
                        verify(feature, times(falseCalls)).setColliderEnabled(false)
                    },
                )
            }
        }
    }

    @Test
    fun meshEntityCollider_staysEnabledAcrossAllFourComponentPermutations() {
        for (order in indexPermutations(listOf(0, 1, 2, 3))) {
            for (detachOrder in listOf(order, order.reversed())) {
                val feature = mock<MeshFeature>()
                assertColliderLifetimeAcrossOrders(
                    entity = createMeshEntity(feature),
                    attachOrder = order,
                    detachOrder = detachOrder,
                    verifyNeverTouched = { verify(feature, never()).setColliderEnabled(any()) },
                    verifyColliderCounts = { trueCalls, falseCalls ->
                        verify(feature, times(trueCalls)).setColliderEnabled(true)
                        verify(feature, times(falseCalls)).setColliderEnabled(false)
                    },
                )
            }
        }
    }

    @Test
    fun removeAllComponents_onGltfAndMeshWithAllFourComponents_disablesColliderOnce() {
        val gltfFeature = mock<GltfFeature>()
        val gltfEntity = createGltfEntity(gltfFeature)
        val (_, gltfComponents) = createColliderPermutationComponents()
        gltfComponents.forEach { assertThat(gltfEntity.addComponent(it)).isTrue() }

        gltfEntity.removeAllComponents()

        verify(gltfFeature, times(1)).setColliderEnabled(false)

        val meshFeature = mock<MeshFeature>()
        val meshEntity = createMeshEntity(meshFeature)
        val (_, meshComponents) = createColliderPermutationComponents()
        meshComponents.forEach { assertThat(meshEntity.addComponent(it)).isTrue() }

        meshEntity.removeAllComponents()

        verify(meshFeature, times(1)).setColliderEnabled(false)
    }

    @Test
    fun resizableGestureTypeNone_withRotatableAttached_keepsColliderUntilRotatableDetached() {
        val feature = mock<GltfFeature>()
        val entity = createGltfEntity(feature)
        val rotatable = RotatableComponentImpl(fakeExecutor)
        val resizable = createResizableComponent()
        assertThat(entity.addComponent(rotatable)).isTrue()
        assertThat(entity.addComponent(resizable)).isTrue()

        resizable.geometryGestureType = ResizableComponent.GeometryGestureType.NONE
        verify(feature, never()).setColliderEnabled(false)

        entity.removeComponent(rotatable)
        verify(feature, times(1)).setColliderEnabled(false)
    }
}
