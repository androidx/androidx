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

package androidx.xr.scenecore.testapp.surfacecurved

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.lifecycleScope
import androidx.media3.exoplayer.ExoPlayer
import androidx.xr.runtime.Config
import androidx.xr.runtime.DeviceTrackingMode
import androidx.xr.runtime.Session
import androidx.xr.runtime.SessionCreateSuccess
import androidx.xr.runtime.math.Pose
import androidx.xr.runtime.math.Quaternion
import androidx.xr.runtime.math.Ray
import androidx.xr.runtime.math.Vector3
import androidx.xr.scenecore.Entity
import androidx.xr.scenecore.EntityMoveListener
import androidx.xr.scenecore.InputEvent
import androidx.xr.scenecore.InputEvent.Action
import androidx.xr.scenecore.InputEvent.Pointer
import androidx.xr.scenecore.MovableComponent
import androidx.xr.scenecore.scene
import kotlinx.coroutines.launch

const val TAG = "JXR-SurfaceEntity-SurfaceEntityCurvedActivity"

class SurfaceEntityCurvedActivity : AppCompatActivity() {
    private val activity: SurfaceEntityCurvedActivity = this
    private lateinit var exoPlayer: ExoPlayer
    private lateinit var curvedSurfaceMgr: CurvedSurfaceManager

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        lifecycleScope.launch {
            val sessionResult = Session.create(context = this@SurfaceEntityCurvedActivity)
            if (sessionResult !is SessionCreateSuccess) {
                finish()
                return@launch
            }

            val session = sessionResult.session
            session.configure(
                Config.Builder().setDeviceTracking(DeviceTrackingMode.SPATIAL).build()
            )
            session.scene.spatialEnvironment.preferredPassthroughOpacity = 0.0f

            checkExternalStoragePermission()

            exoPlayer = ExoPlayer.Builder(activity).build()
            curvedSurfaceMgr = CurvedSurfaceManager(session, mainExecutor, exoPlayer)

            setContent {
                SurfaceEntityCurvedActivityUI()
            }

            MovableComponent.createCustomMovable(
                    session = session,
                    scaleInZ = false,
                    executor = mainExecutor,
                    entityMoveListener = CustomMovableListener(),
                )
                .apply {
                    session.scene.mainPanelEntity.addComponent(this)
                    size = session.scene.mainPanelEntity.size.to3d(0f)
                }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        if (::curvedSurfaceMgr.isInitialized) {
            curvedSurfaceMgr.destroyAll()
        }
        if (::exoPlayer.isInitialized) {
            exoPlayer.release()
        }
    }

    // Request the external storage permission so that we can read large files from the SDCard
    private fun checkExternalStoragePermission() {
        if (
            checkSelfPermission(Manifest.permission.READ_MEDIA_VIDEO) !=
                PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(
                arrayOf(
                    Manifest.permission.READ_MEDIA_VIDEO,
                    Manifest.permission.READ_MEDIA_IMAGES,
                ),
                1, // REQUEST_READ_MEDIA
            )
        }
    }

    class CustomMovableListener(
        var onStart: ((pose: Pose, scale: Float) -> Unit)? = null,
        var onUpdate: ((pose: Pose, scale: Float) -> Unit)? = null,
        var onEnd: ((pose: Pose, scale: Float) -> Unit)? = null,
    ) : EntityMoveListener {
        override fun onMoveStart(
            entity: Entity,
            initialInputRay: Ray,
            initialPose: Pose,
            initialScale: Float,
            initialParent: Entity,
        ) {
            entity.setPose(initialPose)
            entity.setScale(initialScale)
            onStart?.invoke(initialPose, initialScale)
        }

        override fun onMoveUpdate(
            entity: Entity,
            currentInputRay: Ray,
            currentPose: Pose,
            currentScale: Float,
        ) {
            entity.setPose(currentPose)
            entity.setScale(currentScale)
            onUpdate?.invoke(currentPose, currentScale)
        }

        override fun onMoveEnd(
            entity: Entity,
            finalInputRay: Ray,
            finalPose: Pose,
            finalScale: Float,
            updatedParent: Entity?,
        ) {
            entity.setPose(finalPose)
            entity.setScale(finalScale)
            onEnd?.invoke(finalPose, finalScale)
        }
    }

    @Suppress("DEPRECATION")
    @Composable
    fun SurfaceEntityCurvedActivityUI() {
        val purple40 = Color(0xFF6650a4)
        val space = 16.dp
        val spaceThin = 8.dp
        val scrollBodyState = rememberScrollState()
        val surfaceCreated = remember { mutableStateOf(curvedSurfaceMgr.isSurfaceValid) }
        var cornerRadiusSliderValue by remember {
            mutableFloatStateOf(curvedSurfaceMgr.cornerRadiusNorm)
        }
        var cornerRadiusTextValue by remember { mutableFloatStateOf(curvedSurfaceMgr.cornerRadius) }
        var arcDegreesSliderValue by remember { mutableFloatStateOf(curvedSurfaceMgr.arcDegrees) }
        var curveRadiusTextValue by remember { mutableFloatStateOf(curvedSurfaceMgr.curveRadius) }
        var autoCurveRadiusChecked by remember { mutableStateOf(curvedSurfaceMgr.autoCurveEnabled) }
        var interactEnabledChecked by remember { mutableStateOf(curvedSurfaceMgr.interactable) }
        var inputEventDefault by remember { mutableStateOf<InputEvent?>(null) }
        var inputEventRight by remember { mutableStateOf<InputEvent?>(null) }
        var inputEventLeft by remember { mutableStateOf<InputEvent?>(null) }

        Column(modifier = Modifier.fillMaxSize().background(Color.White)) {
            // Title
            Box(
                modifier = Modifier.fillMaxWidth().background(purple40).padding(space),
                contentAlignment = Alignment.Center,
            ) {
                Button(
                    modifier = Modifier.align(Alignment.CenterStart),
                    onClick = { activity.finish() },
                ) {
                    Text(color = Color.White, text = "<Back", fontSize = 20.sp)
                }
                Text(
                    modifier = Modifier.fillMaxWidth(),
                    textAlign = TextAlign.Center,
                    color = Color.White,
                    text = "Surface Entity Curved Test",
                    fontSize = 24.sp,
                )
            }
            // Body
            Box(
                modifier = Modifier.fillMaxWidth().weight(1f).background(Color.White).padding(space)
            ) {
                Column(
                    modifier = Modifier.verticalScroll(scrollBodyState),
                    verticalArrangement = Arrangement.spacedBy(space),
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(space)) {
                        Button(
                            modifier = Modifier.background(Color.White).weight(1f),
                            enabled = !surfaceCreated.value,
                            onClick = {
                                surfaceCreated.value = true
                                curvedSurfaceMgr.createSurfaceAndStart(
                                    spawnPose =
                                        Pose(
                                            Vector3(-1.45f, 0f, 0.45f),
                                            Quaternion(0f, 0.4f, 0f, 0.91f),
                                        ),
                                    onShapeChanged = {
                                        cornerRadiusSliderValue = curvedSurfaceMgr.cornerRadiusNorm
                                        cornerRadiusTextValue = curvedSurfaceMgr.cornerRadius
                                        arcDegreesSliderValue = curvedSurfaceMgr.arcDegrees
                                        curveRadiusTextValue = curvedSurfaceMgr.curveRadius
                                    },
                                    onInputEvent = { inputEvent ->
                                        when (inputEvent.pointerType) {
                                            Pointer.DEFAULT -> inputEventDefault = inputEvent
                                            Pointer.RIGHT -> inputEventRight = inputEvent
                                            Pointer.LEFT -> inputEventLeft = inputEvent
                                        }
                                    },
                                )
                            },
                        ) {
                            Text(
                                text = "Create surface",
                                fontWeight = FontWeight.Bold,
                                fontSize = 24.sp,
                            )
                        }
                        Button(
                            modifier = Modifier.background(Color.White).weight(1f),
                            enabled = surfaceCreated.value,
                            onClick = {
                                surfaceCreated.value = false
                                curvedSurfaceMgr.destroySurfaceAndStop()
                            },
                        ) {
                            Text(text = "Destroy surface", fontSize = 24.sp)
                        }
                    }

                    if (surfaceCreated.value) {
                        // Curve Radius
                        Box(
                            modifier =
                                Modifier.border(
                                    width = 1.dp,
                                    color = Color.Gray,
                                    shape = RoundedCornerShape(16.dp),
                                )
                        ) {
                            Column(
                                modifier = Modifier.padding(spaceThin),
                                horizontalAlignment = Alignment.Start,
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "Curve Radius",
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 24.sp,
                                    )
                                    Text(
                                        text =
                                            " = %.2f°".format(arcDegreesSliderValue) +
                                                if (curveRadiusTextValue.isInfinite()) " ( ∞ m)"
                                                else " (%.2f m)".format(curveRadiusTextValue),
                                        fontWeight = FontWeight.Light,
                                        fontSize = 16.sp,
                                        fontFamily = FontFamily.Monospace,
                                    )
                                    Spacer(modifier = Modifier.weight(1f))
                                    Text(text = "Auto", fontSize = 18.sp)
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Switch(
                                        checked = autoCurveRadiusChecked,
                                        onCheckedChange = { isChecked ->
                                            autoCurveRadiusChecked = isChecked
                                            curvedSurfaceMgr.autoCurveEnabled = isChecked
                                        },
                                    )
                                }

                                Spacer(modifier = Modifier.height(spaceThin))

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.Bottom,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    val onCurveButtonClick = { value: Float ->
                                        curvedSurfaceMgr.arcDegrees = value
                                    }

                                    CurveValueButton(
                                        text = "-360",
                                        value = -360f,
                                        enabled = !autoCurveRadiusChecked,
                                        onClick = onCurveButtonClick,
                                    )

                                    CurveValueButton(
                                        text = "-180",
                                        value = -180f,
                                        enabled = !autoCurveRadiusChecked,
                                        onClick = onCurveButtonClick,
                                    )

                                    CurveValueButton(
                                        text = "0",
                                        value = 0f,
                                        enabled = !autoCurveRadiusChecked,
                                        onClick = onCurveButtonClick,
                                    )

                                    CurveValueButton(
                                        text = " 180",
                                        value = 180f,
                                        enabled = !autoCurveRadiusChecked,
                                        onClick = onCurveButtonClick,
                                    )

                                    CurveValueButton(
                                        text = " 360",
                                        value = 360f,
                                        enabled = !autoCurveRadiusChecked,
                                        onClick = onCurveButtonClick,
                                    )
                                }

                                Slider(
                                    modifier = Modifier.padding(horizontal = 16.dp),
                                    value = arcDegreesSliderValue,
                                    onValueChange = { newValue ->
                                        curvedSurfaceMgr.arcDegrees = newValue
                                    },
                                    enabled = !autoCurveRadiusChecked,
                                    valueRange = -360f..360f,
                                )

                                Button(
                                    modifier = Modifier.align(Alignment.CenterHorizontally),
                                    onClick = {
                                        if (autoCurveRadiusChecked) {
                                            curvedSurfaceMgr.setCurveRadiusByHead()
                                        } else {
                                            curvedSurfaceMgr.arcDegrees = 0f
                                        }
                                    },
                                ) {
                                    Text(text = "Reset", fontSize = 18.sp)
                                }
                            }
                        }
                        // Corner Radius
                        Box(
                            modifier =
                                Modifier.border(
                                    width = 1.dp,
                                    color = Color.Gray,
                                    shape = RoundedCornerShape(16.dp),
                                )
                        ) {
                            Column(
                                modifier = Modifier.padding(spaceThin),
                                horizontalAlignment = Alignment.Start,
                                verticalArrangement = Arrangement.spacedBy(spaceThin),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "Corner Radius",
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 24.sp,
                                    )
                                    Text(
                                        text =
                                            " = %.0f%%".format(cornerRadiusSliderValue * 100f) +
                                                " (%.2f m)".format(cornerRadiusTextValue),
                                        fontWeight = FontWeight.Light,
                                        fontSize = 16.sp,
                                        fontFamily = FontFamily.Monospace,
                                    )
                                }

                                Slider(
                                    modifier = Modifier.padding(horizontal = 16.dp),
                                    value = cornerRadiusSliderValue,
                                    onValueChange = { newValue ->
                                        curvedSurfaceMgr.cornerRadiusNorm = newValue
                                    },
                                    valueRange = 0f..1f,
                                )
                            }
                        }
                        // Interactable
                        Box(
                            modifier =
                                Modifier.border(
                                    width = 1.dp,
                                    color = Color.Gray,
                                    shape = RoundedCornerShape(16.dp),
                                )
                        ) {
                            Column(
                                modifier = Modifier.padding(spaceThin),
                                horizontalAlignment = Alignment.Start,
                                verticalArrangement = Arrangement.spacedBy(spaceThin),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "Interactable",
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 24.sp,
                                    )
                                    Spacer(modifier = Modifier.weight(1f))
                                    Text(text = "Enabled", fontSize = 18.sp)
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Switch(
                                        checked = interactEnabledChecked,
                                        onCheckedChange = { isChecked ->
                                            interactEnabledChecked = isChecked
                                            curvedSurfaceMgr.interactable = isChecked
                                        },
                                    )
                                }

                                inputEventDefault?.let { TextInputEvent(it) }

                                inputEventRight?.let { TextInputEvent(it) }

                                inputEventLeft?.let { TextInputEvent(it) }
                            }
                        }
                    }
                }
            }
            // Footer
            Box(modifier = Modifier.fillMaxWidth().background(purple40).padding(space)) {
                Text(
                    modifier = Modifier.fillMaxWidth(),
                    textAlign = TextAlign.Center,
                    color = Color.White,
                    text = "     ",
                    fontSize = 24.sp,
                )
            }
        }
    }

    @Composable
    private fun CurveValueButton(
        text: String,
        value: Float,
        enabled: Boolean,
        onClick: (Float) -> Unit,
    ) {
        Button(
            onClick = { onClick(value) },
            enabled = enabled,
            shape = RectangleShape,
            colors =
                ButtonDefaults.buttonColors(
                    containerColor = Color.White,
                    contentColor = Color.Black,
                ),
            contentPadding = PaddingValues(0.dp),
            elevation = null,
        ) {
            Text(
                text = text,
                fontWeight = FontWeight.Light,
                fontSize = 16.sp,
                fontFamily = FontFamily.Monospace,
            )
        }
    }

    @Composable
    private fun TextInputEvent(inputEvent: InputEvent) {
        val pointerTypeStr =
            when (inputEvent.pointerType) {
                Pointer.DEFAULT -> "DEFAULT"
                Pointer.RIGHT -> "RIGHT"
                Pointer.LEFT -> "LEFT"
                else -> "UNKNOWN"
            }

        val bgColor =
            when (inputEvent.action) {
                Action.DOWN,
                Action.MOVE -> Color.Green
                else -> Color.White
            }

        val hitInfo = inputEvent.hitInfoList.firstOrNull()
        val hitPosStr = hitInfo?.hitPosition?.toShortString() ?: "null"

        Text(
            text = "[$pointerTypeStr] $hitPosStr",
            fontSize = 16.sp,
            fontFamily = FontFamily.Monospace,
            modifier = Modifier.background(bgColor),
        )
    }

    private fun Vector3.toShortString(): String {
        return String.format("[%.2f, %.2f, %.2f]", x, y, z)
    }
}
