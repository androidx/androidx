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

package androidx.xr.scenecore.testapp.panelblendmode

import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.ActivityCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import androidx.xr.runtime.Session
import androidx.xr.runtime.SpatialApiVersionHelper
import androidx.xr.runtime.SpatialApiVersions
import androidx.xr.runtime.math.FloatSize2d
import androidx.xr.runtime.math.FloatSize3d
import androidx.xr.runtime.math.IntSize2d
import androidx.xr.runtime.math.Pose
import androidx.xr.runtime.math.Vector3
import androidx.xr.scenecore.GltfModel
import androidx.xr.scenecore.GltfModelEntity
import androidx.xr.scenecore.MovableComponent
import androidx.xr.scenecore.PanelEntity
import androidx.xr.scenecore.Space
import androidx.xr.scenecore.SurfaceEntity
import androidx.xr.scenecore.scene
import androidx.xr.scenecore.testapp.R
import androidx.xr.scenecore.testapp.common.managers.SessionManager
import androidx.xr.scenecore.testapp.ui.theme.IntegrationTestsAppTheme
import java.nio.file.Paths
import kotlinx.coroutines.launch

class PanelBlendModeTestActivity : AppCompatActivity() {
    private val activity = this
    private val sessionManager = SessionManager(this)
    private lateinit var surfaceEntity: SurfaceEntity

    /**
     * Checks if the runtime supports Spatial API [SpatialApiVersions.SPATIAL_API_V4]. There is a
     * preview version of Spatial API v4 on the Aura ADS emulator release, which enables opacity for
     * SurfaceEntities, but not for PanelEntities. See SurfaceEntityImageActivity for an example of
     * observing SplitEngine preview behavior on the emulator.
     */
    private fun isSpatialApiV4Supported(): Boolean {
        val apiVersion = SpatialApiVersionHelper.spatialApiVersion
        return apiVersion >= SpatialApiVersions.SPATIAL_API_V4
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.enableEdgeToEdge(window)

        val mainPanelText: String =
            if (isSpatialApiV4Supported()) "Main Panel: PanelBlendMode Test"
            else "Main Panel: PanelBlendMode Test (Panel Opacity not supported)"

        // The content must be installed before the Session is created. Creating a Session
        // registers this Activity's window as an XR "window leash", and the platform reads
        // Window.peekDecorView() without a null check when a compositor transform update
        // arrives, which crashes the process if no content view has been set yet.
        // See b/562983987.
        setContent {
            IntegrationTestsAppTheme {
                Scaffold(modifier = Modifier.fillMaxSize(), topBar = { TopBar() }) { innerPadding ->
                    Column(
                        modifier = Modifier.fillMaxSize().padding(innerPadding).padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = mainPanelText,
                            fontSize = 24.sp,
                            modifier = Modifier.padding(bottom = 16.dp),
                        )
                        Button(
                            onClick = { ActivityCompat.recreate(this@PanelBlendModeTestActivity) }
                        ) {
                            Text(
                                text = stringResource(R.string.recreate_activity),
                                fontSize = 18.sp,
                            )
                        }
                    }
                }
            }
        }

        lifecycleScope.launch {
            val createdSession = sessionManager.createSession()
            if (createdSession == null) {
                finish()
                return@launch
            }
            val session = createdSession
            // TODO: b/584907731 - Add an ActivityPanel to the scene for additional coverage.
            session.scene.mainPanelEntity.size = FloatSize2d(0.45f, 0.2f)

            val movableComponent = MovableComponent.createSystemMovable(session)
            session.scene.mainPanelEntity.addComponent(movableComponent)
            val contentViewRoot = findViewById<ViewGroup>(android.R.id.content).getChildAt(0)
            contentViewRoot.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
                movableComponent.size = session.scene.mainPanelEntity.size.to3d()
            }

            val testPanelDimensions = IntSize2d(640, 480)
            val controlPanelDimensions = IntSize2d(320, 128)
            val panelEntityOpaqueBg =
                makeTestPanel(session, "OpaqueBg", testPanelDimensions, movable = true) {
                    TestPanelContent("Opaque Background", true)
                }
            panelEntityOpaqueBg.setPose(
                Pose(translation = Vector3(0.5f, 0.0f, 0.05f)),
                Space.ACTIVITY,
            )
            val controlsOpaqueBg =
                makeTestPanel(session, "ControlsOpaqueBg", controlPanelDimensions) {
                    TestPanelControls(panelEntityOpaqueBg)
                }
            controlsOpaqueBg.setPose(
                Pose(translation = Vector3(0.0f, -0.15f, 0.0f)),
                Space.ACTIVITY,
            )
            panelEntityOpaqueBg.addChild(controlsOpaqueBg)

            val panelEntityTransparentBg =
                makeTestPanel(session, "TransparentBg", testPanelDimensions, movable = true) {
                    TestPanelContent("Transparent Background", false)
                }
            panelEntityTransparentBg.setPose(
                Pose(translation = Vector3(-0.5f, 0.0f, 0.05f)),
                Space.ACTIVITY,
            )
            val controlsTransparentBg =
                makeTestPanel(session, "ControlsTransparentBg", controlPanelDimensions) {
                    TestPanelControls(panelEntityTransparentBg)
                }
            controlsTransparentBg.setPose(
                Pose(translation = Vector3(0.0f, -0.15f, 0.0f)),
                Space.ACTIVITY,
            )
            panelEntityTransparentBg.addChild(controlsTransparentBg)

            val controlsMainPanel =
                makeTestPanel(session, "ControlsMainPanel", controlPanelDimensions) {
                    TestPanelControls(session.scene.mainPanelEntity)
                }
            controlsMainPanel.setPose(
                Pose(translation = Vector3(0.0f, -0.15f, 0.0f)),
                Space.ACTIVITY,
            )
            session.scene.mainPanelEntity.addChild(controlsMainPanel)

            // The SurfaceEntity counts as "transparent" SplitEngine content, and we set some
            // feathering on the edges so we can see partial transparency effects.
            surfaceEntity = makeTestSurfaceEntity(session)

            val opaqueModel = GltfModel.create(session, Paths.get("models", "Cube.glb"))
            val transparentModel =
                GltfModel.create(session, Paths.get("models", "CubeTransparent.glb"))

            // Create an opaque and a partially transparent GLTF model so the user can drag panels
            // through and behind them.
            GltfModelEntity.create(
                session,
                opaqueModel,
                Pose(translation = Vector3(2.0f, 0.0f, 0.0f)),
                parent = session.scene.activitySpace,
            )

            GltfModelEntity.create(
                session,
                transparentModel,
                Pose(translation = Vector3(-2.0f, 0.0f, 0.0f)),
                parent = session.scene.activitySpace,
            )
        }
    }

    private fun makeTestPanel(
        session: Session,
        name: String,
        panelDimensions: IntSize2d,
        movable: Boolean = false,
        content: @Composable () -> Unit,
    ): PanelEntity {
        val panelContentView =
            ComposeView(this).apply {
                setViewCompositionStrategy(
                    ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed
                )
                setContent(content)
            }
        val panelEntity =
            PanelEntity.create(
                session,
                panelContentView,
                panelDimensions,
                "testPanel_$name", // name
                Pose.Identity,
                parent = session.scene.activitySpace,
            )
        if (movable) {
            panelEntity.addComponent(MovableComponent.createSystemMovable(session))
        }

        // TODO: b/413478924 - Use panelEntity.view when the api is available.
        val parentView: View =
            if (panelContentView.parent != null && panelContentView.parent is View)
                panelContentView.parent as View
            else panelContentView

        parentView.setViewTreeLifecycleOwner(activity as LifecycleOwner)
        parentView.setViewTreeViewModelStoreOwner(activity as ViewModelStoreOwner)
        parentView.setViewTreeSavedStateRegistryOwner(activity as SavedStateRegistryOwner)

        return panelEntity
    }

    // Makes an "empty" surfaceEntity with a bright pink color and a movable component
    private fun makeTestSurfaceEntity(session: Session): SurfaceEntity {
        val entity: SurfaceEntity =
            SurfaceEntity.create(
                session = session,
                pose = Pose.Identity,
                shape = SurfaceEntity.Shape.Quad(FloatSize2d(0.5f, 0.5f)),
                stereoMode = SurfaceEntity.StereoMode.MONO,
                parent = session.scene.activitySpace,
            )

        // Enable edge feathering so we can see partial transparency effects
        entity.edgeFeatheringParams =
            SurfaceEntity.EdgeFeatheringParams.RectangleFeather(0.10f, 0.10f)

        // Draw a bright pink color on the surface entity
        val canvas = entity.getSurface().lockHardwareCanvas()
        canvas.drawColor(android.graphics.Color.argb(255, 255, 192, 192))
        entity.getSurface().unlockCanvasAndPost(canvas)

        // Make the video player movable (to make it easier to look at it from
        // different angles and distances)
        val movableComponent = MovableComponent.createSystemMovable(session)
        // The quad has a radius of 0.5 meters
        movableComponent.size = FloatSize3d(0.5f, 0.5f, 0.0f)
        entity.addComponent(movableComponent)
        return entity
    }

    // A simple test panel with a button and some text with an opaque or transparent background.
    @Composable
    private fun TestPanelContent(contentText: String, background: Boolean) {
        // We explicitly use a semi-transparent white color instead of a transparent color to
        // limit confusion when rendering on an OST device where black Opaque panels look like
        // they're "punching a hole" in the scene.
        val backgroundColor = if (background) Color.White else Color(0x40FFFFFF)

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.fillMaxSize().background(backgroundColor),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = {}) { Text(text = contentText, fontSize = 20.sp) }
            }
        }
    }

    // A control panel to swap the blend mode of the panel.
    @Composable
    private fun TestPanelControls(panelEntity: PanelEntity) {
        var currentBlendingMode by remember { mutableStateOf(panelEntity.blendingMode) }
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Button(
                onClick = {
                    panelEntity.blendingMode = PanelEntity.BlendingMode.OPAQUE
                    currentBlendingMode = PanelEntity.BlendingMode.OPAQUE
                },
                enabled =
                    currentBlendingMode != PanelEntity.BlendingMode.OPAQUE &&
                        isSpatialApiV4Supported(),
            ) {
                Text(text = "Set Opaque Material", fontSize = 20.sp)
            }
            Button(
                onClick = {
                    panelEntity.blendingMode = PanelEntity.BlendingMode.TRANSPARENT
                    currentBlendingMode = PanelEntity.BlendingMode.TRANSPARENT
                },
                enabled = currentBlendingMode != PanelEntity.BlendingMode.TRANSPARENT,
            ) {
                Text(text = "Set Transparent Material", fontSize = 20.sp)
            }
        }
    }

    @Composable
    private fun TopBar() {
        Surface(
            color = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Box(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp).height(64.dp),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier.fillMaxHeight().align(Alignment.CenterStart),
                    contentAlignment = Alignment.Center,
                ) {
                    IconButton(onClick = { this@PanelBlendModeTestActivity.finish() }) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close the activity",
                            modifier = Modifier.size(36.dp),
                            tint = MaterialTheme.colorScheme.onPrimary,
                        )
                    }
                }

                Text(
                    text = stringResource(R.string.cuj_panel_blend_mode_test),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    fontSize = 28.sp,
                    color = MaterialTheme.colorScheme.onPrimary,
                )
            }
        }
    }
}
