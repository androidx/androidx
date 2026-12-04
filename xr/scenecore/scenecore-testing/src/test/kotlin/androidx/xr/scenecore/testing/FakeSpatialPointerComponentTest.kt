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

@file:Suppress("DEPRECATION")

package androidx.xr.scenecore.testing

import androidx.xr.scenecore.runtime.SpatialPointerIcon
import androidx.xr.scenecore.testing.internal.FakePanelEntity as InternalFakePanelEntity
import androidx.xr.scenecore.testing.internal.FakeSpatialPointerComponent as InternalFakeSpatialPointerComponent
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4

@RunWith(JUnit4::class)
class FakeSpatialPointerComponentTest {
    lateinit var underTest: FakeSpatialPointerComponent

    @Before
    fun setUp() {
        underTest = FakeSpatialPointerComponent()
    }

    @Test
    fun onAttach_PanelEntity_attachesSuccessfully() {
        val panelEntity = FakePanelEntity()

        assertThat(panelEntity.addComponent(underTest)).isTrue()
    }

    @Test
    fun onAttach_NonPanelEntity_failedToAttach() {
        val anchorEntity = FakeAnchorEntity()
        val gltfEntity = FakeGltfEntity()
        val surfaceEntity = FakeSurfaceEntity()
        val subspaceNodeEntity = FakeSubspaceNodeEntity()

        assertThat(anchorEntity.addComponent(underTest)).isFalse()
        assertThat(gltfEntity.addComponent(underTest)).isFalse()
        assertThat(surfaceEntity.addComponent(underTest)).isFalse()
        assertThat(subspaceNodeEntity.addComponent(underTest)).isFalse()
    }

    @Test
    fun setSpatialPointerIcon_getSpatialPointerIconReturnsSetIcon() {
        // Default value.
        check(underTest.spatialPointerIcon == SpatialPointerIcon.TYPE_DEFAULT)

        underTest.spatialPointerIcon = SpatialPointerIcon.TYPE_NONE
        assertThat(underTest.spatialPointerIcon).isEqualTo(SpatialPointerIcon.TYPE_NONE)

        underTest.spatialPointerIcon = SpatialPointerIcon.TYPE_CIRCLE
        assertThat(underTest.spatialPointerIcon).isEqualTo(SpatialPointerIcon.TYPE_CIRCLE)

        underTest.spatialPointerIcon = SpatialPointerIcon.TYPE_DEFAULT
        assertThat(underTest.spatialPointerIcon).isEqualTo(SpatialPointerIcon.TYPE_DEFAULT)
    }

    @Test
    fun onDetach_resetsSpatialPointerIconToDefault() {
        val panelEntity = FakePanelEntity()
        check(panelEntity.addComponent(underTest))
        underTest.spatialPointerIcon = SpatialPointerIcon.TYPE_CIRCLE

        panelEntity.removeComponent(underTest)

        assertThat(underTest.spatialPointerIcon).isEqualTo(SpatialPointerIcon.TYPE_DEFAULT)
    }

    @Test
    fun onAttach_whenAlreadyAttached_returnsFalseUntilDetached() {
        val panel1 = FakePanelEntity()
        val panel2 = FakePanelEntity()

        assertThat(panel1.addComponent(underTest)).isTrue()
        assertThat(panel2.addComponent(underTest)).isFalse()

        panel1.removeComponent(underTest)
        assertThat(panel2.addComponent(underTest)).isTrue()
    }

    @Test
    fun onDetach_beforeAttach_preservesSpatialPointerIcon() {
        val panelEntity = FakePanelEntity()
        underTest.spatialPointerIcon = SpatialPointerIcon.TYPE_CIRCLE

        underTest.onDetach(panelEntity)

        assertThat(underTest.spatialPointerIcon).isEqualTo(SpatialPointerIcon.TYPE_CIRCLE)
        assertThat(panelEntity.addComponent(underTest)).isTrue()
        assertThat(underTest.spatialPointerIcon).isEqualTo(SpatialPointerIcon.TYPE_CIRCLE)
    }

    @Test
    fun onDetach_withDifferentEntity_preservesSpatialPointerIconAndAttachment() {
        val panel1 = FakePanelEntity()
        val panel2 = FakePanelEntity()
        check(panel1.addComponent(underTest))
        underTest.spatialPointerIcon = SpatialPointerIcon.TYPE_CIRCLE

        underTest.onDetach(panel2)

        assertThat(underTest.spatialPointerIcon).isEqualTo(SpatialPointerIcon.TYPE_CIRCLE)
        assertThat(panel2.addComponent(underTest)).isFalse()

        panel1.removeComponent(underTest)
        assertThat(underTest.spatialPointerIcon).isEqualTo(SpatialPointerIcon.TYPE_DEFAULT)
        assertThat(panel2.addComponent(underTest)).isTrue()
    }

    @Test
    fun internalFakeSpatialPointerComponent_defaultsToDefaultAndResetsOnDetach() {
        val internalComponent = InternalFakeSpatialPointerComponent()
        val internalPanel = InternalFakePanelEntity()

        assertThat(internalComponent.spatialPointerIcon).isEqualTo(SpatialPointerIcon.TYPE_DEFAULT)

        internalComponent.spatialPointerIcon = SpatialPointerIcon.TYPE_CIRCLE
        assertThat(internalPanel.addComponent(internalComponent)).isTrue()
        assertThat(internalComponent.spatialPointerIcon).isEqualTo(SpatialPointerIcon.TYPE_CIRCLE)

        internalPanel.removeComponent(internalComponent)
        assertThat(internalComponent.spatialPointerIcon).isEqualTo(SpatialPointerIcon.TYPE_DEFAULT)
    }

    @Test
    fun internalFakeSpatialPointerComponent_rejectsDuplicateAttachAndIgnoresMismatchedDetach() {
        val internalComponent = InternalFakeSpatialPointerComponent()
        val panel1 = InternalFakePanelEntity()
        val panel2 = InternalFakePanelEntity()

        internalComponent.spatialPointerIcon = SpatialPointerIcon.TYPE_CIRCLE
        internalComponent.onDetach(panel1)
        assertThat(internalComponent.spatialPointerIcon).isEqualTo(SpatialPointerIcon.TYPE_CIRCLE)

        assertThat(panel1.addComponent(internalComponent)).isTrue()
        assertThat(panel2.addComponent(internalComponent)).isFalse()

        internalComponent.onDetach(panel2)
        assertThat(internalComponent.spatialPointerIcon).isEqualTo(SpatialPointerIcon.TYPE_CIRCLE)
        assertThat(panel2.addComponent(internalComponent)).isFalse()

        panel1.removeComponent(internalComponent)
        assertThat(internalComponent.spatialPointerIcon).isEqualTo(SpatialPointerIcon.TYPE_DEFAULT)
        assertThat(panel2.addComponent(internalComponent)).isTrue()
    }
}
