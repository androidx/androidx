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

package androidx.xr.compose.spatial

import android.app.Activity
import android.view.View
import android.view.View.MeasureSpec
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onChild
import androidx.compose.ui.test.onChildren
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.xr.compose.R
import androidx.xr.compose.platform.LocalSession
import androidx.xr.compose.platform.LocalSpatialCapabilities
import androidx.xr.compose.platform.SpatialCapabilities
import androidx.xr.compose.spatial.OrbiterPosition.EdgeAlignment
import androidx.xr.compose.subspace.MAX_SAFE_PANEL_HEIGHT_PX
import androidx.xr.compose.subspace.MAX_SAFE_PANEL_WIDTH_PX
import androidx.xr.compose.subspace.SpatialComposeView
import androidx.xr.compose.subspace.SpatialMainPanel
import androidx.xr.compose.subspace.SpatialPanel
import androidx.xr.compose.subspace.layout.SpatialRoundedCornerShape
import androidx.xr.compose.subspace.layout.SubspaceModifier
import androidx.xr.compose.subspace.layout.height
import androidx.xr.compose.subspace.layout.size
import androidx.xr.compose.subspace.layout.width
import androidx.xr.compose.subspace.semantics.testTag
import androidx.xr.compose.testing.SubspaceTestingActivity
import androidx.xr.compose.testing.configureFakeSession
import androidx.xr.compose.testing.session
import androidx.xr.compose.unit.DpVolumeOffset
import androidx.xr.scenecore.PanelEntity
import androidx.xr.scenecore.runtime.PanelEntity as RtPanelEntity
import androidx.xr.scenecore.runtime.PixelDimensions
import androidx.xr.scenecore.runtime.SceneRuntime
import androidx.xr.scenecore.scene
import com.google.common.truth.Truth.assertThat
import kotlin.test.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
class OrbiterTest {

    // Migrate to `androidx.compose.ui.test.junit4.v2.createAndroidComposeRule`,
    // available starting with v1.11.0.
    // See API docs for details.
    @Suppress("DEPRECATION")
    @get:Rule
    val composeTestRule = createAndroidComposeRule<SubspaceTestingActivity>()

    private val parentTestTag = "parent"

    private fun Dp.toMeter(): Float = this.value / 2000f

    private fun Float.toM(): Float = this

    @Test
    fun orbiter_inFullSpace_isElevated() {
        composeTestRule.setContent {
            Box(Modifier.testTag(parentTestTag)) {
                Orbiter(OrbiterPosition.TopCenter()) { Text("Main Content") }
            }
        }

        composeTestRule.onNodeWithText("Main Content").assertExists()
        composeTestRule.onNodeWithTag(parentTestTag).onChild().assertDoesNotExist()
    }

    @Test
    fun orbiter_inNonXrMode_isInline() {
        composeTestRule.activity.disableXr()

        composeTestRule.setContent {
            Box(Modifier.testTag(parentTestTag)) {
                Orbiter(OrbiterPosition.TopCenter()) { Text("Main Content") }
            }
        }

        composeTestRule.onNodeWithTag(parentTestTag).onChild().assertTextContains("Main Content")
    }

    @Test
    fun orbiter_inHomeSpace_isInline() {
        composeTestRule.configureFakeSession().scene.requestHomeSpace()

        composeTestRule.setContent {
            Box(Modifier.testTag(parentTestTag)) {
                Orbiter(OrbiterPosition.TopCenter()) { Text("Main Content") }
            }
        }

        composeTestRule.onNodeWithTag(parentTestTag).onChild().assertTextContains("Main Content")
    }

    @Test
    fun orbiter_multipleInstances_inFullSpace_areElevated() {
        composeTestRule.setContent {
            Box(Modifier.testTag(parentTestTag)) {
                Orbiter(position = OrbiterPosition.TopCenter()) { Text("Top") }
                Orbiter(position = OrbiterPosition.CenterStart()) { Text("Start") }
                Orbiter(position = OrbiterPosition.CenterEnd()) { Text("End") }
                Orbiter(position = OrbiterPosition.BottomCenter()) { Text("Bottom") }
            }
        }

        composeTestRule.onNodeWithTag(parentTestTag).onChild().assertDoesNotExist()
    }

    @Test
    fun orbiter_afterSwitchToFullSpace_isSpatialized() {
        composeTestRule.configureFakeSession().scene.requestHomeSpace()

        composeTestRule.setContent {
            Box(Modifier.testTag(parentTestTag)) {
                Orbiter(position = OrbiterPosition.BottomCenter()) { Text("Bottom") }
            }
            checkNotNull(LocalSession.current).scene.requestFullSpace()
        }

        composeTestRule.onNodeWithTag(parentTestTag).onChild().assertDoesNotExist()
    }

    @Test
    fun orbiter_inHomeSpace_rendersContent() {
        composeTestRule.configureFakeSession().scene.requestHomeSpace()

        composeTestRule.setContent {
            Box {
                Text("Main Content")
                Orbiter(OrbiterPosition.CenterStart()) { Text("Orbiter Content") }
            }
        }

        composeTestRule.onNodeWithText("Main Content").assertExists()
        composeTestRule.onNodeWithText("Orbiter Content").assertExists()
    }

    @Test
    fun orbiter_whenRemovedFromComposition_removesContent() {
        var showOrbiter by mutableStateOf(true)
        composeTestRule.configureFakeSession().scene.requestHomeSpace()

        composeTestRule.setContent {
            Box(modifier = Modifier.size(100.dp)) {
                Text("Main Content")
                if (showOrbiter) {
                    Orbiter(position = OrbiterPosition.TopCenter()) { Text("Top Orbiter Content") }
                }
            }
        }

        composeTestRule.onNodeWithText("Top Orbiter Content").assertExists()
        showOrbiter = false
        composeTestRule.onNodeWithText("Top Orbiter Content").assertDoesNotExist()
    }

    @Test
    fun orbiter_whenSwitchingModes_updatesHierarchy() {
        composeTestRule.setContent {
            Box(Modifier.testTag(parentTestTag)) {
                Box(modifier = Modifier.size(100.dp)) { Text("Main Content") }
                Orbiter(
                    position =
                        OrbiterPosition.TopCenter(
                            verticalEdgeAlignment = EdgeAlignment.Inside,
                            offset = DpVolumeOffset.Zero,
                        )
                ) {
                    Text("Top Orbiter Content")
                }
                Orbiter(position = OrbiterPosition.CenterStart()) { Text("Start Orbiter Content") }
                Orbiter(position = OrbiterPosition.BottomCenter()) {
                    Text("Bottom Orbiter Content")
                }
                Orbiter(position = OrbiterPosition.CenterEnd()) { Text("End Orbiter Content") }
            }
        }

        composeTestRule.onNodeWithTag(parentTestTag).onChild().assertTextContains("Main Content")
        composeTestRule.runOnIdle { checkNotNull(composeTestRule.session).scene.requestHomeSpace() }

        // All orbiters become children of the Parent node
        composeTestRule.onNodeWithTag(parentTestTag).onChildren().assertCountEquals(5)
        composeTestRule.runOnIdle { checkNotNull(composeTestRule.session).scene.requestFullSpace() }

        // Orbiters exist outside the compose hierarchy
        composeTestRule.onNodeWithTag(parentTestTag).onChildren().assertCountEquals(1)
    }

    @Test
    fun orbiter_withoutSubspace_usesMainWindowSize() {
        composeTestRule.setContent {
            Orbiter(OrbiterPosition.TopCenter()) {
                // The content of the Orbiter. We'll use its size, which is constrained
                // by the parent's panel size, to verify the change.
                Box(modifier = Modifier.fillMaxSize().testTag("orbiterContentBox")) {
                    Text("Some Orbiter content")
                }
            }
        }

        val session = composeTestRule.session
        assertNotNull(session)

        composeTestRule
            .onNodeWithTag("orbiterContentBox")
            .assertWidthIsEqualTo(
                with(composeTestRule.density) {
                    (session.context as Activity).window.decorView.width.toDp()
                }
            )
            .assertHeightIsEqualTo(
                with(composeTestRule.density) {
                    (session.context as Activity).window.decorView.height.toDp()
                }
            )
    }

    @Test
    fun orbiter_inSpatialPanel_usesSpatialPanelSize() {
        val testMainPanelEntity = mock<RtPanelEntity>()
        composeTestRule.configureFakeSession(
            sceneRuntime = { runtime ->
                object : SceneRuntime by runtime {
                    override var mainPanelEntity: RtPanelEntity = testMainPanelEntity
                }
            }
        )

        composeTestRule.setContent {
            Subspace {
                SpatialPanel(SubspaceModifier.width(200.dp).height(200.dp).testTag("panel")) {
                    Orbiter(OrbiterPosition.TopCenter()) {
                        // The content of the Orbiter. We'll use its size, which is constrained
                        // by the parent's panel size, to verify the change.
                        Box(modifier = Modifier.fillMaxSize().testTag("orbiterContentBox")) {
                            Text("Some Orbiter content")
                        }
                    }
                }
            }
        }

        composeTestRule
            .onNodeWithTag("orbiterContentBox")
            .assertWidthIsEqualTo(200.dp)
            .assertHeightIsEqualTo(200.dp)
        // Check `getMainWindowSize` is never called.
        verify(testMainPanelEntity, never()).sizeInPixels
    }

    @Test
    fun orbiter_inSpatialPanel_whenParentResizes_resizes() {
        var panelWidthDp by mutableStateOf(200.dp)
        var panelHeightDp by mutableStateOf(200.dp)

        composeTestRule.setContent {
            Subspace {
                SpatialPanel(
                    modifier =
                        SubspaceModifier.width(panelWidthDp)
                            .height(panelHeightDp)
                            .testTag("spatialPanelParent")
                ) {
                    Orbiter(OrbiterPosition.CenterStart()) {
                        // The content of the Orbiter. We'll use its size, which is constrained
                        // by the parent's panel size, to verify the change.
                        Box(modifier = Modifier.fillMaxSize().testTag("orbiterContentBox"))
                    }
                }
            }
        }

        composeTestRule
            .onNodeWithTag("orbiterContentBox")
            .assertWidthIsEqualTo(panelWidthDp)
            .assertHeightIsEqualTo(panelHeightDp)

        panelWidthDp = 300.dp
        panelHeightDp = 300.dp

        composeTestRule
            .onNodeWithTag("orbiterContentBox")
            .assertWidthIsEqualTo(panelWidthDp)
            .assertHeightIsEqualTo(panelHeightDp)
    }

    @Test
    fun orbiter_inMainPanel_usesMainPanelSize() {
        // Initial 2D window size.
        val testMainPanelEntity =
            mock<RtPanelEntity> { on { sizeInPixels }.thenReturn(PixelDimensions(1080, 2400)) }

        composeTestRule.configureFakeSession(
            sceneRuntime = { runtime ->
                object : SceneRuntime by runtime {
                    override val mainPanelEntity = testMainPanelEntity
                }
            }
        )

        composeTestRule.setContent {
            Subspace {
                SpatialMainPanel(SubspaceModifier.width(200.dp).height(200.dp).testTag("panel"))
                Orbiter(OrbiterPosition.TopCenter()) {
                    // The content of the Orbiter. We'll use its size, which is constrained
                    // by the parent's panel size, to verify the change.
                    Box(modifier = Modifier.fillMaxSize().testTag("orbiterContentBox")) {}
                }
            }
        }

        composeTestRule
            .onNodeWithTag("orbiterContentBox")
            .assertWidthIsEqualTo(200.dp)
            .assertHeightIsEqualTo(200.dp)
    }

    @Test
    fun orbiter_inMainPanel_whenParentResizes_resizes() {
        var panelWidthDp by mutableStateOf(200.dp)
        var panelHeightDp by mutableStateOf(200.dp)

        composeTestRule.setContent {
            Subspace {
                SpatialMainPanel(
                    modifier =
                        SubspaceModifier.width(panelWidthDp)
                            .height(panelHeightDp)
                            .testTag("mainPanelParent")
                )
                Orbiter(OrbiterPosition.TopCenter()) {
                    // The content of the Orbiter. We'll use its size, which is constrained
                    // by the parent's panel size, to verify the change.
                    Box(modifier = Modifier.fillMaxSize().testTag("orbiterContentBox"))
                }
            }
        }

        composeTestRule
            .onNodeWithTag("orbiterContentBox")
            .assertWidthIsEqualTo(panelWidthDp)
            .assertHeightIsEqualTo(panelHeightDp)

        panelWidthDp = 300.dp
        panelHeightDp = 300.dp

        composeTestRule
            .onNodeWithTag("orbiterContentBox")
            .assertWidthIsEqualTo(panelWidthDp)
            .assertHeightIsEqualTo(panelHeightDp)
    }

    @Test
    fun orbiter_whenContentLargerThanSpatialPanel_isConstrained() {
        composeTestRule.setContent {
            Subspace {
                // Parent panel with a fixed size
                SpatialPanel(SubspaceModifier.size(200.dp)) {
                    Orbiter(OrbiterPosition.TopCenter()) {
                        // Orbiter content that is larger than the parent panel
                        Box(modifier = Modifier.size(300.dp).testTag("orbiterContentBox"))
                    }
                }
            }
        }

        // The orbiter's content should be constrained by the parent's size (200.dp)
        composeTestRule
            .onNodeWithTag("orbiterContentBox")
            .assertWidthIsEqualTo(200.dp)
            .assertHeightIsEqualTo(200.dp)
    }

    @Test
    fun orbiter_whenParentSpatialPanelExceedsComposeConstraints_doesNotCrash() {
        composeTestRule.setContent {
            Subspace {
                SpatialPanel(
                    modifier =
                        SubspaceModifier.width(100_000.dp)
                            .height(100_000.dp)
                            .testTag("hugeSpatialPanelParent")
                ) {
                    Orbiter(OrbiterPosition.TopCenter()) {
                        Box(modifier = Modifier.size(50.dp).testTag("orbiterContentBox")) {
                            Text("Orbiter content")
                        }
                    }
                }
            }
        }

        composeTestRule.onNodeWithTag("orbiterContentBox").assertWidthIsEqualTo(50.dp)
        composeTestRule.onNodeWithTag("orbiterContentBox").assertHeightIsEqualTo(50.dp)
    }

    @Test
    fun orbiter_whenContentLargerThanMainPanel_isConstrained() {
        composeTestRule.setContent {
            Subspace {
                // Main panel with a fixed size
                SpatialMainPanel(SubspaceModifier.size(200.dp))
                Orbiter(OrbiterPosition.TopCenter()) {
                    // Orbiter content that is larger than the main panel
                    Box(modifier = Modifier.size(300.dp).testTag("orbiterContentBox"))
                }
            }
        }

        // The orbiter's content should be constrained by the main panel's size (200.dp)
        composeTestRule
            .onNodeWithTag("orbiterContentBox")
            .assertWidthIsEqualTo(200.dp)
            .assertHeightIsEqualTo(200.dp)
    }

    @Test
    fun orbiter_whenContentLargerThanMainWindow_isConstrained() {
        var windowWidthDp by mutableStateOf(0.dp)
        var windowHeightDp by mutableStateOf(0.dp)

        composeTestRule.setContent {
            val window = composeTestRule.activity.window
            windowWidthDp = with(composeTestRule.density) { window.decorView.width.toDp() }
            windowHeightDp = with(composeTestRule.density) { window.decorView.height.toDp() }

            Orbiter(OrbiterPosition.TopCenter()) {
                // Orbiter content that is larger than the main window
                Box(
                    modifier =
                        Modifier.size(windowWidthDp + 100.dp, windowHeightDp + 100.dp)
                            .testTag("orbiterContentBox")
                )
            }
        }

        // The orbiter's content should be constrained by the main window's size
        composeTestRule
            .onNodeWithTag("orbiterContentBox")
            .assertWidthIsEqualTo(windowWidthDp)
            .assertHeightIsEqualTo(windowHeightDp)
    }

    @Test
    fun orbiter_inSubspace_withoutMainPanel_isSizeZero() {
        composeTestRule.setContent {
            Subspace {
                Orbiter(OrbiterPosition.TopCenter()) {
                    // The content of the Orbiter. We'll use its size, which is constrained
                    // by the parent's panel size, to verify the change.
                    Box(modifier = Modifier.fillMaxSize().testTag("orbiterContentBox")) {}
                }
            }
        }

        composeTestRule
            .onNodeWithTag("orbiterContentBox")
            .assertWidthIsEqualTo(0.dp)
            .assertHeightIsEqualTo(0.dp)
    }

    @Test
    fun orbiter_withoutSpatialCapabilities_doesNotThrow() {
        composeTestRule.setContent {
            Subspace {
                CompositionLocalProvider(
                    LocalSpatialCapabilities provides SpatialCapabilities.NoCapabilities
                ) {
                    Orbiter(position = OrbiterPosition.TopCenter()) {
                        Box(modifier = Modifier.fillMaxSize().testTag("orbiterContentBox")) {}
                    }
                }
            }
        }

        composeTestRule.onNodeWithTag("orbiterContentBox").assertExists()
    }

    @Test
    fun orbiter_unparented_whenMainWindowResizes_resizes() {
        var triggerResize by mutableStateOf(false)

        var initialWidth = 0
        var initialHeight = 0
        var targetResizeWidth = 0
        var targetResizeHeight = 0

        composeTestRule.setContent {
            val session = checkNotNull(LocalSession.current)

            initialWidth = (session.context as Activity).window.decorView.width
            initialHeight = (session.context as Activity).window.decorView.height
            targetResizeWidth = initialWidth + 100
            targetResizeHeight = initialHeight + 100

            // This LaunchedEffect will simulate the window resize when triggerResize becomes
            // true.
            LaunchedEffect(triggerResize) {
                if (triggerResize) {
                    (session.context as Activity)
                        .window
                        .decorView
                        .layout(0, 0, targetResizeWidth, targetResizeHeight)
                }
            }

            Orbiter(OrbiterPosition.TopCenter()) {
                Box(modifier = Modifier.fillMaxSize().testTag("orbiterContentBox")) {
                    Text("Some Orbiter content")
                }
            }
        }

        composeTestRule
            .onNodeWithTag("orbiterContentBox")
            .assertWidthIsEqualTo(with(composeTestRule.density) { initialWidth.toDp() })
            .assertHeightIsEqualTo(with(composeTestRule.density) { initialHeight.toDp() })

        triggerResize = true

        composeTestRule
            .onNodeWithTag("orbiterContentBox")
            .assertWidthIsEqualTo(with(composeTestRule.density) { targetResizeWidth.toDp() })
            .assertHeightIsEqualTo(with(composeTestRule.density) { targetResizeHeight.toDp() })
    }

    @Test
    fun orbiter_inSpatialPanel_isParentedToPanel() {
        composeTestRule.setContent {
            Subspace {
                SpatialPanel(SubspaceModifier.size(100.dp)) {
                    Orbiter(OrbiterPosition.TopCenter()) {
                        Box(modifier = Modifier.size(10.dp).testTag("orbiterContentBox")) {
                            Text("Some Orbiter content")
                        }
                    }
                }
            }
        }

        composeTestRule.onNodeWithTag("orbiterContentBox").assertWidthIsEqualTo(10.dp)

        val session = checkNotNull(composeTestRule.session)
        val entity =
            session.scene.getEntitiesOfType(PanelEntity::class.java).first {
                it.sizeInPixels.width == 10
            }
        val parentPanel =
            session.scene.getEntitiesOfType(PanelEntity::class.java).first {
                it.sizeInPixels.width == 100
            }
        assertThat(entity.parent).isNotEqualTo(session.scene.mainPanelEntity)
        assertThat(entity.parent).isEqualTo(parentPanel)
    }

    @Test
    fun orbiter_unparented_isParentedToMainPanel() {
        composeTestRule.setContent {
            Orbiter(OrbiterPosition.TopCenter()) {
                Box(modifier = Modifier.size(10.dp).testTag("orbiterContentBox")) {
                    Text("Some Orbiter content")
                }
            }
        }

        composeTestRule.onNodeWithTag("orbiterContentBox").assertExists()

        val session = checkNotNull(composeTestRule.session)
        val entity =
            session.scene.getEntitiesOfType(PanelEntity::class.java).first {
                it.sizeInPixels.width == 10
            }
        assertThat(entity.parent).isEqualTo(session.scene.mainPanelEntity)
    }

    @Test
    fun orbiter_withOffset_positionsCorrectly() {
        composeTestRule.setContent {
            Subspace {
                SpatialPanel(SubspaceModifier.size(100.dp)) {
                    Orbiter(
                        position =
                            OrbiterPosition.TopCenter(offset = DpVolumeOffset(10.dp, 10.dp, 10.dp))
                    ) {
                        Box(modifier = Modifier.size(10.dp))
                    }
                }
            }
        }

        val density = composeTestRule.density
        val orbiterEntity = getOrbiterEntity(10.dp, density)

        // Base Top position: 0, 55.dp, 0
        // Offset: 10.dp, 10.dp, 10.dp
        // Result: 10.dp, 65.dp, 10.dp
        assertThat(orbiterEntity.getPose().translation.x).isWithin(0.001f).of(10.dp.toMeter().toM())
        assertThat(orbiterEntity.getPose().translation.y).isWithin(0.001f).of(65.dp.toMeter().toM())
        assertThat(orbiterEntity.getPose().translation.z).isWithin(0.001f).of(10.dp.toMeter().toM())
    }

    @Test
    fun alignment_offsetTypeOuterEdge_positionsCorrectly() {
        composeTestRule.setContent {
            Subspace {
                SpatialPanel(SubspaceModifier.size(100.dp)) {
                    Orbiter(
                        position =
                            OrbiterPosition.TopCenter(
                                EdgeAlignment.Outside,
                                offset = DpVolumeOffset.Zero,
                            )
                    ) {
                        Box(modifier = Modifier.size(10.dp))
                    }
                }
            }
        }
        val density = composeTestRule.density
        val orbiterEntity = getOrbiterEntity(10.dp, density)
        assertThat(orbiterEntity.getPose().translation.x).isWithin(0.001f).of(0f)
        assertThat(orbiterEntity.getPose().translation.y).isWithin(0.001f).of(55.dp.toMeter().toM())
    }

    @Test
    fun alignment_offsetTypeInnerEdge_positionsCorrectly() {
        composeTestRule.setContent {
            Subspace {
                SpatialPanel(SubspaceModifier.size(100.dp)) {
                    Orbiter(
                        position =
                            OrbiterPosition.TopCenter(
                                EdgeAlignment.Inside,
                                offset = DpVolumeOffset.Zero,
                            )
                    ) {
                        Box(modifier = Modifier.size(10.dp))
                    }
                }
            }
        }
        val density = composeTestRule.density
        val orbiterEntity = getOrbiterEntity(10.dp, density)
        assertThat(orbiterEntity.getPose().translation.x).isWithin(0.001f).of(0f)
        assertThat(orbiterEntity.getPose().translation.y).isWithin(0.001f).of(45.dp.toMeter().toM())
    }

    @Test
    fun alignment_offsetTypeOverlap_positionsCorrectly() {
        composeTestRule.setContent {
            Subspace {
                SpatialPanel(SubspaceModifier.size(100.dp)) {
                    Orbiter(
                        position =
                            OrbiterPosition.TopCenter(
                                EdgeAlignment.Center,
                                offset = DpVolumeOffset.Zero,
                            )
                    ) {
                        Box(modifier = Modifier.size(10.dp))
                    }
                }
            }
        }
        val density = composeTestRule.density
        val orbiterEntity = getOrbiterEntity(10.dp, density)
        assertThat(orbiterEntity.getPose().translation.x).isWithin(0.001f).of(0f)
        assertThat(orbiterEntity.getPose().translation.y).isWithin(0.001f).of(50.dp.toMeter().toM())
    }

    @Test
    fun alignment_cornerAlignment_offsetTypeOuterEdge_positionsCorrectly() {
        composeTestRule.setContent {
            Subspace {
                SpatialPanel(SubspaceModifier.size(100.dp)) {
                    Orbiter(
                        position =
                            OrbiterPosition.TopStart(
                                offset = DpVolumeOffset.Zero,
                                horizontalEdgeAlignment = EdgeAlignment.Outside,
                                verticalEdgeAlignment = EdgeAlignment.Outside,
                            )
                    ) {
                        Box(modifier = Modifier.size(10.dp))
                    }
                }
            }
        }
        val density = composeTestRule.density
        val orbiterEntity = getOrbiterEntity(10.dp, density)
        assertThat(orbiterEntity.getPose().translation.x)
            .isWithin(0.001f)
            .of(-55.dp.toMeter().toM())
        assertThat(orbiterEntity.getPose().translation.y).isWithin(0.001f).of(55.dp.toMeter().toM())
    }

    @Test
    fun alignment_cornerAlignment_offsetTypeInnerEdge_positionsCorrectly() {
        composeTestRule.setContent {
            Subspace {
                SpatialPanel(SubspaceModifier.size(100.dp)) {
                    Orbiter(
                        position =
                            OrbiterPosition.TopStart(
                                offset = DpVolumeOffset.Zero,
                                horizontalEdgeAlignment = EdgeAlignment.Inside,
                                verticalEdgeAlignment = EdgeAlignment.Inside,
                            )
                    ) {
                        Box(modifier = Modifier.size(10.dp))
                    }
                }
            }
        }
        val density = composeTestRule.density
        val orbiterEntity = getOrbiterEntity(10.dp, density)
        assertThat(orbiterEntity.getPose().translation.x)
            .isWithin(0.001f)
            .of(-45.dp.toMeter().toM())
        assertThat(orbiterEntity.getPose().translation.y).isWithin(0.001f).of(45.dp.toMeter().toM())
    }

    @Test
    fun alignment_cornerAlignment_offsetTypeOverlap_positionsCorrectly() {
        composeTestRule.setContent {
            Subspace {
                SpatialPanel(SubspaceModifier.size(100.dp)) {
                    Orbiter(
                        position =
                            OrbiterPosition.TopStart(
                                offset = DpVolumeOffset.Zero,
                                horizontalEdgeAlignment = EdgeAlignment.Center,
                                verticalEdgeAlignment = EdgeAlignment.Center,
                            )
                    ) {
                        Box(modifier = Modifier.size(10.dp))
                    }
                }
            }
        }
        val density = composeTestRule.density
        val orbiterEntity = getOrbiterEntity(10.dp, density)
        assertThat(orbiterEntity.getPose().translation.x)
            .isWithin(0.001f)
            .of(-50.dp.toMeter().toM())
        assertThat(orbiterEntity.getPose().translation.y).isWithin(0.001f).of(50.dp.toMeter().toM())
    }

    @Test
    fun alignment_layoutDirectionRtl_positionsCorrectly() {
        composeTestRule.setContent {
            Subspace {
                SpatialPanel(SubspaceModifier.size(100.dp)) {
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                        Orbiter(
                            position =
                                OrbiterPosition.TopStart(
                                    offset = DpVolumeOffset.Zero,
                                    horizontalEdgeAlignment = EdgeAlignment.Outside,
                                    verticalEdgeAlignment = EdgeAlignment.Outside,
                                )
                        ) {
                            Box(modifier = Modifier.size(10.dp))
                        }
                    }
                }
            }
        }

        val density = composeTestRule.density
        val orbiterEntity = getOrbiterEntity(10.dp, density)
        assertThat(orbiterEntity.getPose().translation.x).isWithin(0.001f).of(55.dp.toMeter().toM())
        assertThat(orbiterEntity.getPose().translation.y).isWithin(0.001f).of(55.dp.toMeter().toM())
    }

    @Test
    fun alignment_absoluteAlignment_layoutDirectionRtl_positionsCorrectly() {
        composeTestRule.setContent {
            Subspace {
                SpatialPanel(SubspaceModifier.size(100.dp)) {
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                        Orbiter(
                            position =
                                OrbiterPosition.TopLeft(
                                    offset = DpVolumeOffset.Zero,
                                    horizontalEdgeAlignment = EdgeAlignment.Outside,
                                    verticalEdgeAlignment = EdgeAlignment.Outside,
                                )
                        ) {
                            Box(modifier = Modifier.size(10.dp))
                        }
                    }
                }
            }
        }
        val density = composeTestRule.density
        val orbiterEntity = getOrbiterEntity(10.dp, density)
        // Absolute TopLeft should remain Left (-X) even in RTL
        assertThat(orbiterEntity.getPose().translation.x)
            .isWithin(0.001f)
            .of(-55.dp.toMeter().toM())
        assertThat(orbiterEntity.getPose().translation.y).isWithin(0.001f).of(55.dp.toMeter().toM())
    }

    @Test
    fun alignment_absoluteAlignmentTopRight_layoutDirectionRtl_positionsCorrectly() {
        composeTestRule.setContent {
            Subspace {
                SpatialPanel(SubspaceModifier.size(100.dp)) {
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                        Orbiter(
                            position =
                                OrbiterPosition.TopRight(
                                    offset = DpVolumeOffset.Zero,
                                    horizontalEdgeAlignment = EdgeAlignment.Outside,
                                    verticalEdgeAlignment = EdgeAlignment.Outside,
                                )
                        ) {
                            Box(modifier = Modifier.size(10.dp))
                        }
                    }
                }
            }
        }
        val density = composeTestRule.density
        val orbiterEntity = getOrbiterEntity(10.dp, density)

        assertThat(orbiterEntity.getPose().translation.x).isWithin(0.001f).of(55.dp.toMeter().toM())
        assertThat(orbiterEntity.getPose().translation.y).isWithin(0.001f).of(55.dp.toMeter().toM())
    }

    @Test
    fun alignment_absoluteAlignmentCenterLeft_layoutDirectionRtl_positionsCorrectly() {
        composeTestRule.setContent {
            Subspace {
                SpatialPanel(SubspaceModifier.size(100.dp)) {
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                        Orbiter(
                            position =
                                OrbiterPosition.CenterLeft(
                                    EdgeAlignment.Outside,
                                    offset = DpVolumeOffset.Zero,
                                )
                        ) {
                            Box(modifier = Modifier.size(10.dp))
                        }
                    }
                }
            }
        }
        val density = composeTestRule.density
        val orbiterEntity = getOrbiterEntity(10.dp, density)

        assertThat(orbiterEntity.getPose().translation.x)
            .isWithin(0.001f)
            .of(-55.dp.toMeter().toM())
        assertThat(orbiterEntity.getPose().translation.y).isWithin(0.001f).of(0f)
    }

    @Test
    fun alignment_absoluteAlignmentCenterRight_layoutDirectionRtl_positionsCorrectly() {
        composeTestRule.setContent {
            Subspace {
                SpatialPanel(SubspaceModifier.size(100.dp)) {
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                        Orbiter(
                            position =
                                OrbiterPosition.CenterRight(
                                    EdgeAlignment.Outside,
                                    offset = DpVolumeOffset.Zero,
                                )
                        ) {
                            Box(modifier = Modifier.size(10.dp))
                        }
                    }
                }
            }
        }
        val density = composeTestRule.density
        val orbiterEntity = getOrbiterEntity(10.dp, density)

        assertThat(orbiterEntity.getPose().translation.x).isWithin(0.001f).of(55.dp.toMeter().toM())
        assertThat(orbiterEntity.getPose().translation.y).isWithin(0.001f).of(0f)
    }

    @Test
    fun alignment_absoluteAlignmentBottomLeft_layoutDirectionRtl_positionsCorrectly() {
        composeTestRule.setContent {
            Subspace {
                SpatialPanel(SubspaceModifier.size(100.dp)) {
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                        Orbiter(
                            position =
                                OrbiterPosition.BottomLeft(
                                    offset = DpVolumeOffset.Zero,
                                    horizontalEdgeAlignment = EdgeAlignment.Outside,
                                    verticalEdgeAlignment = EdgeAlignment.Outside,
                                )
                        ) {
                            Box(modifier = Modifier.size(10.dp))
                        }
                    }
                }
            }
        }
        val density = composeTestRule.density
        val orbiterEntity = getOrbiterEntity(10.dp, density)

        assertThat(orbiterEntity.getPose().translation.x)
            .isWithin(0.001f)
            .of(-55.dp.toMeter().toM())
        assertThat(orbiterEntity.getPose().translation.y)
            .isWithin(0.001f)
            .of(-55.dp.toMeter().toM())
    }

    @Test
    fun alignment_absoluteAlignmentBottomRight_layoutDirectionRtl_positionsCorrectly() {
        composeTestRule.setContent {
            Subspace {
                SpatialPanel(SubspaceModifier.size(100.dp)) {
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                        Orbiter(
                            position =
                                OrbiterPosition.BottomRight(
                                    offset = DpVolumeOffset.Zero,
                                    horizontalEdgeAlignment = EdgeAlignment.Outside,
                                    verticalEdgeAlignment = EdgeAlignment.Outside,
                                )
                        ) {
                            Box(modifier = Modifier.size(10.dp))
                        }
                    }
                }
            }
        }
        val density = composeTestRule.density
        val orbiterEntity = getOrbiterEntity(10.dp, density)

        assertThat(orbiterEntity.getPose().translation.x).isWithin(0.001f).of(55.dp.toMeter().toM())
        assertThat(orbiterEntity.getPose().translation.y)
            .isWithin(0.001f)
            .of(-55.dp.toMeter().toM())
    }

    @Test
    fun alignment_layoutDirectionRtl_withOffset_positionsCorrectly() {
        composeTestRule.setContent {
            Subspace {
                SpatialPanel(SubspaceModifier.size(100.dp)) {
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                        Orbiter(
                            position =
                                OrbiterPosition.TopStart(
                                    offset = DpVolumeOffset((-20).dp, 10.dp, 5.dp),
                                    horizontalEdgeAlignment = EdgeAlignment.Outside,
                                    verticalEdgeAlignment = EdgeAlignment.Outside,
                                )
                        ) {
                            Box(modifier = Modifier.size(10.dp))
                        }
                    }
                }
            }
        }
        val density = composeTestRule.density
        val orbiterEntity = getOrbiterEntity(10.dp, density)

        assertThat(orbiterEntity.getPose().translation.x).isWithin(0.001f).of(75.dp.toMeter().toM())
        assertThat(orbiterEntity.getPose().translation.y).isWithin(0.001f).of(65.dp.toMeter().toM())
        assertThat(orbiterEntity.getPose().translation.z).isWithin(0.001f).of(5.dp.toMeter().toM())
    }

    @Test
    fun alignment_cornerAlignment_mixedEdgeOffsets_positionsCorrectly() {
        composeTestRule.setContent {
            Subspace {
                SpatialPanel(SubspaceModifier.size(100.dp)) {
                    Orbiter(
                        position =
                            OrbiterPosition.TopStart(
                                offset = DpVolumeOffset.Zero,
                                horizontalEdgeAlignment = EdgeAlignment.Inside,
                                verticalEdgeAlignment = EdgeAlignment.Outside,
                            )
                    ) {
                        Box(modifier = Modifier.size(10.dp))
                    }
                }
            }
        }
        val density = composeTestRule.density
        val orbiterEntity = getOrbiterEntity(10.dp, density)
        // Inside horizontal alignment: panel_width/2 - orbiter_width/2 = 50.dp - 5.dp = 45.dp ->
        // -45.dp
        // Outside vertical alignment: panel_height/2 + orbiter_height/2 = 50.dp + 5.dp = 55.dp ->
        // 55.dp
        assertThat(orbiterEntity.getPose().translation.x)
            .isWithin(0.001f)
            .of(-45.dp.toMeter().toM())
        assertThat(orbiterEntity.getPose().translation.y).isWithin(0.001f).of(55.dp.toMeter().toM())
    }

    @Test
    @Config(qualifiers = "w10000dp-h10000dp")
    fun orbiter_exceedingMaxSafeSize_clampsSize() {
        composeTestRule.setContent {
            Orbiter(OrbiterPosition.TopCenter()) {
                Box(modifier = Modifier.size(9000.dp).testTag("orbiterContentBox"))
            }
        }

        val expectedMaxWidthDp = with(composeTestRule.density) { MAX_SAFE_PANEL_WIDTH_PX.toDp() }
        val expectedMaxHeightDp = with(composeTestRule.density) { MAX_SAFE_PANEL_HEIGHT_PX.toDp() }
        composeTestRule
            .onNodeWithTag("orbiterContentBox")
            .assertWidthIsEqualTo(expectedMaxWidthDp)
            .assertHeightIsEqualTo(expectedMaxHeightDp)

        val orbiterEntity =
            checkNotNull(composeTestRule.session)
                .scene
                .getEntitiesOfType(PanelEntity::class.java)
                .single { !it.isMainPanelEntity }
        assertThat(orbiterEntity.sizeInPixels.width).isEqualTo(MAX_SAFE_PANEL_WIDTH_PX)
        assertThat(orbiterEntity.sizeInPixels.height).isEqualTo(MAX_SAFE_PANEL_HEIGHT_PX)
    }

    private fun getOrbiterEntity(size: Dp, density: Density): PanelEntity {
        val sizePx = with(density) { size.roundToPx() }
        val session = checkNotNull(composeTestRule.session)
        return session.scene.getEntitiesOfType(PanelEntity::class.java).first {
            it.sizeInPixels.width == sizePx
        }
    }

    @Test
    fun orbiterPosition_equalsAndHashCode() {
        val pos1 =
            OrbiterPosition.TopStart(
                horizontalEdgeAlignment = EdgeAlignment.Inside,
                verticalEdgeAlignment = EdgeAlignment.Outside,
                offset = DpVolumeOffset(10.dp, 20.dp, 30.dp),
            )
        val pos2 =
            OrbiterPosition.TopStart(
                horizontalEdgeAlignment = EdgeAlignment.Inside,
                verticalEdgeAlignment = EdgeAlignment.Outside,
                offset = DpVolumeOffset(10.dp, 20.dp, 30.dp),
            )
        val posDiffOffset =
            OrbiterPosition.TopStart(
                horizontalEdgeAlignment = EdgeAlignment.Inside,
                verticalEdgeAlignment = EdgeAlignment.Outside,
                offset = DpVolumeOffset(15.dp, 20.dp, 30.dp),
            )
        val posDiffClass =
            OrbiterPosition.TopLeft(
                horizontalEdgeAlignment = EdgeAlignment.Inside,
                verticalEdgeAlignment = EdgeAlignment.Outside,
                offset = DpVolumeOffset(10.dp, 20.dp, 30.dp),
            )

        assertThat(pos1).isEqualTo(pos2)
        assertThat(pos1.hashCode()).isEqualTo(pos2.hashCode())
        assertThat(pos1).isNotEqualTo(posDiffOffset)
        assertThat(pos1).isNotEqualTo(posDiffClass)
    }

    @Test
    fun orbiter_whenParentRecomposesWithEqualPosition_doesNotRelayout() {
        var parentCount by mutableStateOf(0)
        var placementCount = 0
        val trackingShape =
            SpatialRoundedCornerShape(
                object : CornerSize {
                    override fun toPx(shapeSize: Size, density: Density): Float {
                        placementCount++
                        return 0f
                    }
                }
            )

        composeTestRule.setContent {
            Subspace {
                SpatialPanel(SubspaceModifier.size(100.dp)) {
                    Text("Count: $parentCount")
                    Orbiter(
                        position = OrbiterPosition.TopCenter(),
                        shape = trackingShape,
                    ) {
                        Box(modifier = Modifier.size(10.dp))
                    }
                }
            }
        }

        composeTestRule.waitForIdle()
        placementCount = 0

        parentCount++
        composeTestRule.waitForIdle()

        assertThat(placementCount).isEqualTo(0)
    }

    @Test
    fun orbiter_inFullSpace_whenRemovedFromComposition_disposesInnerContentAndDoesNotRecomposeOnMeasure() {
        var showOrbiter by mutableStateOf(true)
        var innerEnterCount = 0
        var innerDisposeCount = 0
        var popupEnterCount = 0
        var popupDisposeCount = 0
        var orbiterComposeView: SpatialComposeView? = null

        composeTestRule.setContent {
            if (showOrbiter) {
                Orbiter(position = OrbiterPosition.TopCenter()) {
                    val internalView = LocalView.current
                    orbiterComposeView = internalView.parent as? SpatialComposeView
                    DisposableEffect(Unit) {
                        innerEnterCount++
                        onDispose { innerDisposeCount++ }
                    }
                    Box(modifier = Modifier.size(48.dp).testTag("orbiterContent")) {
                        SpatialPopup {
                            DisposableEffect(Unit) {
                                popupEnterCount++
                                onDispose { popupDisposeCount++ }
                            }
                            Text("Tooltip", modifier = Modifier.testTag("orbiterPopup"))
                        }
                    }
                }
            }
        }

        composeTestRule.waitForIdle()
        val hostedView = assertNotNull(orbiterComposeView)
        assertThat(innerEnterCount).isEqualTo(1)
        assertThat(innerDisposeCount).isEqualTo(0)
        assertThat(popupEnterCount).isEqualTo(1)
        assertThat(popupDisposeCount).isEqualTo(0)
        composeTestRule.onNodeWithTag("orbiterContent").assertExists()
        composeTestRule.onNodeWithTag("orbiterPopup").assertExists()

        showOrbiter = false
        composeTestRule.waitForIdle()

        assertThat(innerDisposeCount).isEqualTo(1)
        assertThat(popupDisposeCount).isEqualTo(1)
        assertThat(hostedView.visibility).isEqualTo(View.GONE)
        assertThat(hostedView.getTag(R.id.compose_xr_local_view_entity)).isNull()
        composeTestRule.onNodeWithTag("orbiterContent").assertDoesNotExist()
        composeTestRule.onNodeWithTag("orbiterPopup").assertDoesNotExist()

        // Simulate a pre-GC layout pass on the still-attached SurfaceControlViewHost;
        // onMeasure() calls ensureCompositionCreated(), recomposing unless content is cleared.
        composeTestRule.runOnUiThread {
            val spec = MeasureSpec.makeMeasureSpec(200, MeasureSpec.AT_MOST)
            hostedView.measure(spec, spec)
            hostedView.layout(0, 0, hostedView.measuredWidth, hostedView.measuredHeight)
        }
        composeTestRule.waitForIdle()

        assertThat(innerEnterCount).isEqualTo(1)
        assertThat(innerDisposeCount).isEqualTo(1)
        assertThat(popupEnterCount).isEqualTo(1)
        assertThat(popupDisposeCount).isEqualTo(1)
        composeTestRule.onNodeWithTag("orbiterContent").assertDoesNotExist()
        composeTestRule.onNodeWithTag("orbiterPopup").assertDoesNotExist()
    }
}
