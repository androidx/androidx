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

import android.annotation.SuppressLint
import android.os.Environment
import android.util.Log
import android.widget.Toast
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.xr.arcore.ArDevice
import androidx.xr.runtime.Session
import androidx.xr.runtime.math.FloatSize2d
import androidx.xr.runtime.math.Pose
import androidx.xr.runtime.math.Vector3
import androidx.xr.runtime.math.clamp
import androidx.xr.scenecore.ExperimentalSurfaceEntityCurvedRectApi
import androidx.xr.scenecore.InputEvent
import androidx.xr.scenecore.InteractableComponent
import androidx.xr.scenecore.MovableComponent
import androidx.xr.scenecore.ResizableComponent
import androidx.xr.scenecore.ResizeEvent
import androidx.xr.scenecore.Space
import androidx.xr.scenecore.SurfaceEntity
import androidx.xr.scenecore.scene
import androidx.xr.scenecore.testapp.surfacecurved.SurfaceEntityCurvedActivity.CustomMovableListener
import java.io.File
import java.util.concurrent.Executor
import kotlin.math.PI
import kotlin.math.min

@OptIn(ExperimentalSurfaceEntityCurvedRectApi::class)
@SuppressLint("RestrictedApiAndroidX")
class CurvedSurfaceManager(val session: Session, val executor: Executor, val exoPlayer: ExoPlayer) {
    companion object {
        private val DEFAULT_EXTENTS = FloatSize2d(2f, 1.125f)
        private const val DEFAULT_CORNER_RAD = 0.1f
        private const val DEFAULT_ARC_DEGREES = 60f
        private val VIDEO_URI: String =
            Environment.getExternalStorageDirectory().path +
                "/Download/single_view_rotated_270_half_width.mp4"

        private fun maxCornerRadius(extents: FloatSize2d): Float =
            min(extents.width, extents.height) / 2.0f
    }

    private val arDevice = ArDevice.getInstance(session)

    private var surfaceEntity: SurfaceEntity? = null

    private val validSurfaceEntity: SurfaceEntity?
        get() = surfaceEntity?.takeIf { !it.isDisposed }

    val isSurfaceValid: Boolean
        get() = surfaceEntity?.isDisposed == false

    private var shape =
        SurfaceEntity.Shape.CurvedRect(
            extents = DEFAULT_EXTENTS,
            cornerRadius = DEFAULT_CORNER_RAD,
            arcDegrees = DEFAULT_ARC_DEGREES,
        )
        set(value) {
            field = value
            validSurfaceEntity?.let { entity ->
                entity.shape = value
                onShapeChanged?.invoke()
            }
        }

    private fun setExtentsKeepCornerNormAndArcDegree(newExtents: FloatSize2d) {
        shape =
            SurfaceEntity.Shape.CurvedRect(
                extents = newExtents,
                cornerRadius = cornerRadiusNorm * maxCornerRadius(newExtents),
                arcDegrees = shape.arcDegrees,
            )
    }

    val cornerRadius: Float
        get() = shape.cornerRadius

    private val maxCornerRadius: Float
        get() = maxCornerRadius(shape.extents)

    var cornerRadiusNorm: Float
        get() {
            val size = shape.extents
            return if (size.width == 0f || size.height == 0f) 0f
            else shape.cornerRadius / maxCornerRadius
        }
        set(value) {
            val size = shape.extents
            shape =
                SurfaceEntity.Shape.CurvedRect(
                    extents = size,
                    cornerRadius = clamp(value, 0f, 1f) * maxCornerRadius,
                    arcDegrees = shape.arcDegrees,
                )
        }

    var curveRadius: Float
        get() {
            val degrees = shape.arcDegrees
            return if (degrees == 0f || shape.extents.width == 0f) Float.POSITIVE_INFINITY
            else shape.extents.width / Math.toRadians(degrees.toDouble()).toFloat()
        }
        set(value) {
            val degrees =
                if (value.isInfinite() || value == 0f) 0f
                else Math.toDegrees((shape.extents.width / value).toDouble()).toFloat()
            shape =
                SurfaceEntity.Shape.CurvedRect(
                    extents = shape.extents,
                    cornerRadius = shape.cornerRadius,
                    arcDegrees = clamp(degrees, -360f, 360f),
                )
        }

    var arcDegrees: Float
        get() {
            return shape.arcDegrees
        }
        set(value) {
            shape =
                SurfaceEntity.Shape.CurvedRect(
                    extents = shape.extents,
                    cornerRadius = shape.cornerRadius,
                    arcDegrees = value,
                )
        }

    // If enabled, curvature changed according to distance between surface and user's head
    var autoCurveEnabled: Boolean = false
        set(value) {
            field = value
            if (value) {
                setCurveRadiusByHead()
            }
        }

    fun setCurveRadiusByHead(newExtents: FloatSize2d? = null) {
        validSurfaceEntity?.let { entity ->
            val surfPose = entity.getPose(Space.ACTIVITY)
            val surfScale = entity.getScale(Space.ACTIVITY)
            val headPose =
                session.scene.perceptionSpace.transformPoseTo(
                    arDevice.state.value.devicePose,
                    session.scene.activitySpace,
                )
            val surfHeadVector = headPose.translation - surfPose.translation
            val surfHeadDistance =
                Vector3.projectOnPlane(surfHeadVector, surfPose.up).length / surfScale

            // Clamp curve radius to equivalent of 360 arc radius. Also keep cornerRadiusNorm value.
            val finalExtents = newExtents ?: shape.extents
            val minDist = finalExtents.width / (2.0 * PI).toFloat()
            val radiusSign = if (surfPose.backward.dot(surfHeadVector) >= 0f) 1f else -1f
            val degrees =
                radiusSign *
                    Math.toDegrees(
                            (finalExtents.width / maxOf(surfHeadDistance, minDist)).toDouble()
                        )
                        .toFloat()
            shape =
                SurfaceEntity.Shape.CurvedRect(
                    extents = finalExtents,
                    cornerRadius = cornerRadiusNorm * maxCornerRadius(finalExtents),
                    arcDegrees = clamp(degrees, -360f, 360f),
                )
        }
    }

    private var movableComp: MovableComponent? = null
    private var movableAttached = false
    var movable: Boolean = true
        set(value) {
            field = value
            updateMovable()
        }

    private fun updateMovable() {
        validSurfaceEntity?.let { entity ->
            if (movable) {
                if (!movableAttached) {
                    entity.addComponent(
                        movableComp
                            ?: MovableComponent.createCustomMovable(
                                    session = session,
                                    scaleInZ = false,
                                    executor = executor,
                                    entityMoveListener =
                                        CustomMovableListener(
                                            onUpdate = { _, _ ->
                                                if (autoCurveEnabled) {
                                                    setCurveRadiusByHead()
                                                }
                                            }
                                        ),
                                )
                                .apply {
                                    size = shape.extents.to3d(0f)
                                    movableComp = this
                                }
                    )
                    movableAttached = true
                }
            } else {
                if (movableAttached) {
                    movableComp?.let { comp -> entity.removeComponent(comp) }
                    movableAttached = false
                }
            }
        } ?: run { movableAttached = false }
    }

    private var resizableComp: ResizableComponent? = null
    private var resizableAttached = false
    var resizable: Boolean = true
        set(value) {
            field = value
            updateResizable()
        }

    private fun updateResizable() {
        validSurfaceEntity?.let { entity ->
            if (resizable) {
                if (!resizableAttached) {
                    val comp =
                        resizableComp
                            ?: ResizableComponent.create(session = session, executor = executor) {
                                    resizeEvent ->
                                    if (resizeEvent.resizeState == ResizeEvent.ResizeState.END) {
                                        val newSize = resizeEvent.newSize.to2d()
                                        if (autoCurveEnabled) {
                                            setCurveRadiusByHead(newSize)
                                        } else {
                                            setExtentsKeepCornerNormAndArcDegree(newSize)
                                        }
                                        movableComp?.size = newSize.to3d(0f)
                                    }
                                }
                                .also { resizableComp = it }
                    entity.addComponent(comp)
                    // ResizableComponentImpl.onAttach overwrites size and recomputes
                    // fixedAspectRatio from the entity's shape, so configure these after
                    // addComponent.
                    comp.affordanceSize = shape.extents.to3d(0f)
                    comp.isAutoHideContentWhileResizingEnabled = true
                    comp.isFixedAspectRatioEnabled = true
                    resizableAttached = true
                }
            } else {
                if (resizableAttached) {
                    resizableComp?.let { comp -> entity.removeComponent(comp) }
                    resizableAttached = false
                }
            }
        } ?: run { resizableAttached = false }
    }

    private var interactableComp: InteractableComponent? = null
    private var interactableAttached = false
    var interactable: Boolean = false
        set(value) {
            field = value
            updateInteractable()
        }

    private fun updateInteractable() {
        validSurfaceEntity?.let { entity ->
            if (interactable) {
                if (!interactableAttached) {
                    entity.addComponent(
                        interactableComp
                            ?: InteractableComponent.create(
                                    session = session,
                                    executor = executor,
                                ) { inputEvent ->
                                    onInputEvent?.invoke(inputEvent)
                                }
                                .apply { interactableComp = this }
                    )
                    interactableAttached = true
                }
            } else {
                if (interactableAttached) {
                    interactableComp?.let { comp -> entity.removeComponent(comp) }
                    interactableAttached = false
                }
            }
        } ?: run { interactableAttached = false }
    }

    private var onShapeChanged: (() -> Unit)? = null
    private var onInputEvent: ((InputEvent) -> Unit)? = null

    fun createSurfaceAndStart(
        spawnPose: Pose,
        onShapeChanged: () -> Unit,
        onInputEvent: (InputEvent) -> Unit,
    ) {
        this.onShapeChanged = onShapeChanged
        this.onInputEvent = onInputEvent
        if (surfaceEntity != null) {
            Log.w(TAG, "Surface entity already created")
            return
        }

        val entity =
            SurfaceEntity.create(
                session = session,
                pose = spawnPose,
                shape = shape,
                stereoMode = SurfaceEntity.StereoMode.MONO,
                surfaceProtection = SurfaceEntity.SurfaceProtection.NONE,
                parent = session.scene.mainPanelEntity,
            )
        surfaceEntity = entity

        updateMovable()
        updateResizable()
        updateInteractable()

        if (exoPlayer.isPlaying) {
            exoPlayer.stop()
        }
        val file = File(VIDEO_URI)
        if (!file.exists()) {
            Toast.makeText(
                    session.activity,
                    "File ($VIDEO_URI) does not exist. Did you download all the assets?",
                    Toast.LENGTH_LONG,
                )
                .show()
            return
        }
        exoPlayer.setVideoSurface(entity.getSurface())
        exoPlayer.clearMediaItems()
        exoPlayer.setMediaItem(MediaItem.fromUri(VIDEO_URI))
        exoPlayer.repeatMode = ExoPlayer.REPEAT_MODE_ALL
        exoPlayer.playWhenReady = true
        exoPlayer.prepare()
    }

    fun destroySurfaceAndStop() {
        exoPlayer.stop()
        exoPlayer.clearVideoSurface()

        surfaceEntity?.let {
            if (!it.isDisposed) {
                it.removeAllComponents()
                it.parent = null
            }
            surfaceEntity = null
        }

        updateMovable()
        updateResizable()
        updateInteractable()

        onShapeChanged = null
        onInputEvent = null
    }

    fun destroyAll() {
        destroySurfaceAndStop()
        movableComp = null
        resizableComp = null
        interactableComp = null
    }
}
