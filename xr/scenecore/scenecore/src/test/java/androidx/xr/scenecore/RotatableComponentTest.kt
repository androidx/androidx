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

@file:Suppress("DEPRECATION")

package androidx.xr.scenecore

import android.net.Uri
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.xr.runtime.Session
import androidx.xr.runtime.SessionCreateSuccess
import androidx.xr.runtime.math.IntSize2d
import androidx.xr.scenecore.testing.FakeRotatableComponent
import com.google.common.truth.Truth.assertThat
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config

@OptIn(ExperimentalRotatableComponentApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Config.TARGET_SDK])
class RotatableComponentTest {
    private val testDispatcher = StandardTestDispatcher()

    private lateinit var activityController: ActivityController<ComponentActivity>
    private lateinit var activity: ComponentActivity
    private lateinit var session: Session

    @Before
    fun setUp(): Unit = runBlocking {
        activityController = Robolectric.buildActivity(ComponentActivity::class.java)
        activity = activityController.create().start().get()
        val result = Session.create(context = activity, coroutineContext = testDispatcher)
        check(result is SessionCreateSuccess)
        session = result.session
    }

    @After
    fun tearDown() {
        if (::activityController.isInitialized) {
            activityController.destroy()
        }
    }

    private suspend fun createGltfModelEntity(): GltfModelEntity {
        val gltfModel = GltfModel.create(session, Uri.parse("test.glb"))
        return GltfModelEntity.create(session, gltfModel)
    }

    private suspend fun createMeshEntity(): MeshEntity {
        val vertexLayout =
            VertexLayout.Builder()
                .addAttribute(VertexAttribute.POSITION, VertexAttributeType.FLOAT3)
                .build()
        val vertexBuffer = ByteBuffer.allocateDirect(12).order(ByteOrder.nativeOrder())
        val indexBuffer = ByteBuffer.allocateDirect(12).order(ByteOrder.nativeOrder())
        val meshBuffer =
            MeshBuffer.create(
                session,
                vertexLayout,
                listOf(ByteBufferRegion(vertexBuffer, 0, 12)),
                ByteBufferRegion(indexBuffer, 0, 12),
            )
        val customMesh =
            CustomMesh.BuilderFromMeshBuffer(session, meshBuffer)
                .addSubset(MeshSubset(MeshSubsetTopology.TRIANGLES, 0, 3))
                .build()
        val material = KhronosPbrMaterial.create(session, AlphaMode.OPAQUE)
        return MeshEntity.create(session, customMesh, listOf(material))
    }

    @Test
    fun create_createsComponentBackedByFakeRotatableComponent() {
        val rotatableComponent = RotatableComponent.create(session)

        assertThat(rotatableComponent.rtRotatableComponent)
            .isInstanceOf(FakeRotatableComponent::class.java)
    }

    @Test
    fun addComponent_onGltfModelEntity_attachesRuntimeComponent() =
        runTest(testDispatcher) {
            val gltfEntity = createGltfModelEntity()
            val rotatableComponent = RotatableComponent.create(session)

            val attached = gltfEntity.addComponent(rotatableComponent)

            assertThat(attached).isTrue()
            assertThat(gltfEntity.getComponents()).containsExactly(rotatableComponent)
            assertThat(gltfEntity.rtEntity.getComponents())
                .containsExactly(rotatableComponent.rtRotatableComponent)
        }

    @Test
    fun addComponent_onMeshEntity_attachesRuntimeComponent() =
        runTest(testDispatcher) {
            val meshEntity = createMeshEntity()
            val rotatableComponent = RotatableComponent.create(session)

            val attached = meshEntity.addComponent(rotatableComponent)

            assertThat(attached).isTrue()
            assertThat(meshEntity.getComponents()).containsExactly(rotatableComponent)
            assertThat(meshEntity.rtEntity.getComponents())
                .containsExactly(rotatableComponent.rtRotatableComponent)
        }

    @Test
    fun removeComponent_fromGltfModelEntity_detachesRuntimeComponent() =
        runTest(testDispatcher) {
            val gltfEntity = createGltfModelEntity()
            val rotatableComponent = RotatableComponent.create(session)
            check(gltfEntity.addComponent(rotatableComponent))

            gltfEntity.removeComponent(rotatableComponent)

            assertThat(gltfEntity.getComponents()).isEmpty()
            assertThat(gltfEntity.rtEntity.getComponents()).isEmpty()
        }

    @Test
    fun removeComponent_fromMeshEntity_detachesRuntimeComponent() =
        runTest(testDispatcher) {
            val meshEntity = createMeshEntity()
            val rotatableComponent = RotatableComponent.create(session)
            check(meshEntity.addComponent(rotatableComponent))

            meshEntity.removeComponent(rotatableComponent)

            assertThat(meshEntity.getComponents()).isEmpty()
            assertThat(meshEntity.rtEntity.getComponents()).isEmpty()
        }

    @Test
    fun addComponent_whenRuntimeRejectsAttach_returnsFalse() =
        runTest(testDispatcher) {
            val gltfEntity = createGltfModelEntity()
            val rotatableComponent = RotatableComponent.create(session)
            val rtRotatable = rotatableComponent.rtRotatableComponent as FakeRotatableComponent
            rtRotatable.canBeAttached = false

            val attached = gltfEntity.addComponent(rotatableComponent)

            assertThat(attached).isFalse()
            assertThat(gltfEntity.getComponents()).isEmpty()
        }

    @Test
    fun reset_afterRejectedAttach_doesNotResetRuntimeComponent() =
        runTest(testDispatcher) {
            val gltfEntity = createGltfModelEntity()
            val rotatableComponent = RotatableComponent.create(session)
            val rtRotatable = rotatableComponent.rtRotatableComponent as FakeRotatableComponent
            rtRotatable.canBeAttached = false
            check(!gltfEntity.addComponent(rotatableComponent))

            rotatableComponent.reset()

            assertThat(rtRotatable.resetCount).isEqualTo(0)
        }

    @Test
    fun addComponent_afterRejectedAttach_succeedsOnceRuntimeAccepts() =
        runTest(testDispatcher) {
            val gltfEntity = createGltfModelEntity()
            val rotatableComponent = RotatableComponent.create(session)
            val rtRotatable = rotatableComponent.rtRotatableComponent as FakeRotatableComponent
            rtRotatable.canBeAttached = false
            check(!gltfEntity.addComponent(rotatableComponent))
            rtRotatable.canBeAttached = true

            val attached = gltfEntity.addComponent(rotatableComponent)

            assertThat(attached).isTrue()
        }

    @Test
    fun addComponent_secondInstanceOnSameEntity_returnsFalse() =
        runTest(testDispatcher) {
            val gltfEntity = createGltfModelEntity()
            check(gltfEntity.addComponent(RotatableComponent.create(session)))
            val secondComponent = RotatableComponent.create(session)

            val attached = gltfEntity.addComponent(secondComponent)

            assertThat(attached).isFalse()
        }

    @Test
    fun addComponent_returnsFalseOnUnsupportedEntities() {
        val rotatableComponent = RotatableComponent.create(session)
        val panelEntity =
            PanelEntity.create(
                session,
                TextView(activity),
                IntSize2d(720, 480),
                "panel",
                parent = session.scene.activitySpace,
            )
        val groupEntity = Entity.create(session, "group")
        val activitySpace = session.scene.activitySpace

        assertThat(panelEntity.addComponent(rotatableComponent)).isFalse()
        assertThat(groupEntity.addComponent(rotatableComponent)).isFalse()
        assertThat(activitySpace.addComponent(rotatableComponent)).isFalse()
    }

    @Test
    fun addComponent_whileAttachedToAnotherEntity_returnsFalse() =
        runTest(testDispatcher) {
            val firstGltfEntity = createGltfModelEntity()
            val secondGltfEntity = createGltfModelEntity()
            val rotatableComponent = RotatableComponent.create(session)
            check(firstGltfEntity.addComponent(rotatableComponent))

            val attached = secondGltfEntity.addComponent(rotatableComponent)

            assertThat(attached).isFalse()
        }

    @Test
    fun addComponent_afterDetachingFromAnotherEntity_succeeds() =
        runTest(testDispatcher) {
            val firstGltfEntity = createGltfModelEntity()
            val secondGltfEntity = createGltfModelEntity()
            val rotatableComponent = RotatableComponent.create(session)
            check(firstGltfEntity.addComponent(rotatableComponent))
            firstGltfEntity.removeComponent(rotatableComponent)

            val attached = secondGltfEntity.addComponent(rotatableComponent)

            assertThat(attached).isTrue()
        }

    @Test
    fun reset_whenNotAttached_doesNotResetRuntimeComponent() {
        val rotatableComponent = RotatableComponent.create(session)
        val rtRotatable = rotatableComponent.rtRotatableComponent as FakeRotatableComponent

        rotatableComponent.reset()

        assertThat(rtRotatable.resetCount).isEqualTo(0)
    }

    @Test
    fun reset_whileAttached_resetsRuntimeComponent() =
        runTest(testDispatcher) {
            val gltfEntity = createGltfModelEntity()
            val rotatableComponent = RotatableComponent.create(session)
            val rtRotatable = rotatableComponent.rtRotatableComponent as FakeRotatableComponent
            check(gltfEntity.addComponent(rotatableComponent))

            rotatableComponent.reset()

            assertThat(rtRotatable.resetCount).isEqualTo(1)
        }

    @Test
    fun reset_afterDetach_doesNotResetRuntimeComponent() =
        runTest(testDispatcher) {
            val gltfEntity = createGltfModelEntity()
            val rotatableComponent = RotatableComponent.create(session)
            val rtRotatable = rotatableComponent.rtRotatableComponent as FakeRotatableComponent
            check(gltfEntity.addComponent(rotatableComponent))
            gltfEntity.removeComponent(rotatableComponent)

            rotatableComponent.reset()

            assertThat(rtRotatable.resetCount).isEqualTo(0)
        }
}
