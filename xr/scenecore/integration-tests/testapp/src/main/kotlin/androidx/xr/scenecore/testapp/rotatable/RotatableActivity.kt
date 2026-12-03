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

package androidx.xr.scenecore.testapp.rotatable

import android.annotation.SuppressLint
import android.content.res.Configuration
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.view.View
import android.widget.Button
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.Toolbar
import androidx.core.app.ActivityCompat
import androidx.lifecycle.lifecycleScope
import androidx.xr.runtime.Session
import androidx.xr.runtime.math.IntSize2d
import androidx.xr.runtime.math.Pose
import androidx.xr.runtime.math.Vector3
import androidx.xr.scenecore.AlphaMode
import androidx.xr.scenecore.CustomMesh
import androidx.xr.scenecore.Entity
import androidx.xr.scenecore.ExperimentalRotatableComponentApi
import androidx.xr.scenecore.GltfModel
import androidx.xr.scenecore.GltfModelEntity
import androidx.xr.scenecore.KhronosPbrMaterial
import androidx.xr.scenecore.MeshEntity
import androidx.xr.scenecore.MeshSubsetTopology
import androidx.xr.scenecore.MovableComponent
import androidx.xr.scenecore.PanelEntity
import androidx.xr.scenecore.ResizableComponent
import androidx.xr.scenecore.RotatableComponent
import androidx.xr.scenecore.VertexAttribute
import androidx.xr.scenecore.VertexAttributeType
import androidx.xr.scenecore.VertexLayout
import androidx.xr.scenecore.scene
import androidx.xr.scenecore.testapp.R
import androidx.xr.scenecore.testapp.common.managers.SessionManager
import com.google.android.material.floatingactionbutton.FloatingActionButton
import com.google.android.material.materialswitch.MaterialSwitch
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Paths
import kotlinx.coroutines.launch

/**
 * A simple activity that creates a geometry entity (a glTF model, or a cube [MeshEntity]) and
 * attaches a [RotatableComponent] to it.
 *
 * <p>The control panel allows toggling the RotatableComponent on and off, switching between the
 * glTF model and the mesh, resetting the rotation through the component, and optionally attaching a
 * system [MovableComponent] and a [ResizableComponent] to the same entity to verify that the
 * gestures compose: grabbing the geometry rotates it, grabbing the footprint moves it and the
 * footprint handles scale it. A live readout shows the entity's current rotation.
 *
 * <p>The purpose of this app is to enable easy internal testing of the RotatableComponent.
 */
@OptIn(ExperimentalRotatableComponentApi::class)
@SuppressLint("SetTextI18n")
class RotatableActivity : AppCompatActivity() {
    private var session: Session? = null
    private var gltfModel: GltfModel? = null
    private var cubeMaterial: KhronosPbrMaterial? = null
    private var cubeMesh: CustomMesh? = null
    private var geometryEntity: Entity? = null

    private var rotatableComponent: RotatableComponent? = null
    private var movableComponent: MovableComponent? = null
    private var resizableComponent: ResizableComponent? = null

    private var rotatableSwitch: MaterialSwitch? = null
    private var movableSwitch: MaterialSwitch? = null
    private var resizableSwitch: MaterialSwitch? = null

    private val mainHandler = Handler(Looper.getMainLooper())
    private var rotationReadout: TextView? = null
    private val readoutUpdater =
        object : Runnable {
            override fun run() {
                updateRotationReadout()
                mainHandler.postDelayed(this, READOUT_PERIOD_MS)
            }
        }

    companion object {
        private const val TAG = "RotatableActivity"
        private const val READOUT_PERIOD_MS = 100L
        private val INITIAL_MODEL_POSE = Pose(Vector3(-1.0f, -0.6f, -1.2f))
        private const val INITIAL_MODEL_SCALE = 0.5f
        private const val CUBE_SIZE = 0.6f
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.common_test_panel)

        lifecycleScope.launch {
            if (!setupSession()) return@launch
            initializeUI()
            gltfModel =
                GltfModel.create(
                    checkNotNull(session) { "Session must be initialized" },
                    Paths.get("models", "Dragon_Evolved.gltf"),
                )
            cubeMaterial =
                KhronosPbrMaterial.create(
                        checkNotNull(session) { "Session must be initialized" },
                        AlphaMode.OPAQUE,
                    )
                    .also {
                        it.setMetallicFactor(0f)
                        it.setRoughnessFactor(1f)
                    }
            setupControlPanel()
            setGeometry(useMesh = false)
        }
    }

    override fun onResume() {
        super.onResume()
        mainHandler.post(readoutUpdater)
    }

    override fun onPause() {
        mainHandler.removeCallbacks(readoutUpdater)
        super.onPause()
    }

    private suspend fun setupSession(): Boolean {
        session = SessionManager(this@RotatableActivity).createSession()
        if (session == null) {
            Log.e(TAG, "Failed to create a session. Finishing activity.")
            finish()
            return false
        }
        session!!.scene.keyEntity = null
        return true
    }

    private fun initializeUI() {
        // Toolbar action
        findViewById<Toolbar>(R.id.top_app_bar_activity_panel).also {
            setSupportActionBar(it)
            it.setNavigationOnClickListener { this.finish() }
            it.setTitle(R.string.cuj_rotatable_component_test)
        }
        findViewById<Button>(R.id.spawn_activity_panel_button).visibility = View.GONE

        // Recreate activity
        findViewById<FloatingActionButton>(R.id.bottomCenterFab).also {
            it.tooltipText = getString(R.string.fab_recreate_activity_tooltip)
            it.setOnClickListener { ActivityCompat.recreate(this@RotatableActivity) }
        }
    }

    // reset() is restricted while its API shape is decided (b/593047215).
    @SuppressLint("RestrictedApiAndroidX")
    private fun setupControlPanel() {
        // Inflate the controls at a higher density so the text and switches are large enough.
        val densityDpi = (resources.configuration.densityDpi * 1.75f).toInt()
        val panelContext =
            ContextThemeWrapper(this, R.style.Theme_IntegrationTestsApp).apply {
                applyOverrideConfiguration(Configuration().also { it.densityDpi = densityDpi })
            }
        @SuppressLint("InflateParams")
        val panelContentView =
            LayoutInflater.from(panelContext).inflate(R.layout.panel_rotatable, null)
        PanelEntity.create(
            session!!,
            panelContentView,
            IntSize2d(1100, 1800),
            "rotatablePanel",
            Pose(Vector3(1.0f, 0f, 0f)),
            parent = session!!.scene.mainPanelEntity,
        )
        rotationReadout = panelContentView.findViewById(R.id.rotation_readout)

        panelContentView
            .findViewById<MaterialSwitch>(R.id.use_mesh_switch)
            .setOnCheckedChangeListener { _, isChecked -> setGeometry(useMesh = isChecked) }

        rotatableSwitch =
            panelContentView.findViewById<MaterialSwitch>(R.id.enable_rotatable_switch).also {
                it.setOnCheckedChangeListener { _, isChecked -> setRotatableEnabled(isChecked) }
            }
        movableSwitch =
            panelContentView.findViewById<MaterialSwitch>(R.id.enable_movable_switch).also {
                it.setOnCheckedChangeListener { _, isChecked -> setMovableEnabled(isChecked) }
            }
        resizableSwitch =
            panelContentView.findViewById<MaterialSwitch>(R.id.enable_resizable_switch).also {
                it.setOnCheckedChangeListener { _, isChecked -> setResizableEnabled(isChecked) }
            }

        panelContentView.findViewById<Button>(R.id.reset_rotation_button).setOnClickListener {
            rotatableComponent?.reset()
        }
        panelContentView.findViewById<Button>(R.id.reset_pose_button).setOnClickListener {
            geometryEntity?.setPose(INITIAL_MODEL_POSE)
            geometryEntity?.setScale(INITIAL_MODEL_SCALE)
        }
    }

    /** Replaces the current geometry entity with a glTF model or a cube mesh. */
    private fun setGeometry(useMesh: Boolean) {
        val currentSession = session ?: return
        detachAllComponents()
        geometryEntity?.parent = null
        geometryEntity =
            if (useMesh) {
                val mesh = cubeMesh ?: createCubeMesh(currentSession).also { cubeMesh = it }
                MeshEntity.create(
                    currentSession,
                    mesh,
                    listOf(checkNotNull(cubeMaterial) { "Cube material must be initialized" }),
                    pose = INITIAL_MODEL_POSE,
                    parent = currentSession.scene.activitySpace,
                )
            } else {
                GltfModelEntity.create(
                    currentSession,
                    checkNotNull(gltfModel) { "glTF model must be initialized" },
                    pose = INITIAL_MODEL_POSE,
                    parent = currentSession.scene.activitySpace,
                )
            }
        geometryEntity?.setScale(INITIAL_MODEL_SCALE)
        // Re-apply the component switches to the new entity.
        setRotatableEnabled(rotatableSwitch?.isChecked == true)
        setMovableEnabled(movableSwitch?.isChecked == true)
        setResizableEnabled(resizableSwitch?.isChecked == true)
    }

    private fun detachAllComponents() {
        setRotatableEnabled(false)
        setMovableEnabled(false)
        setResizableEnabled(false)
    }

    private fun setRotatableEnabled(enabled: Boolean) {
        val entity = geometryEntity ?: return
        if (enabled && rotatableComponent == null) {
            val component = RotatableComponent.create(session!!)
            val attached = entity.addComponent(component)
            Log.i(TAG, "RotatableComponent attached: $attached")
            if (attached) rotatableComponent = component
        } else if (!enabled) {
            rotatableComponent?.let { entity.removeComponent(it) }
            rotatableComponent = null
        }
    }

    private fun setMovableEnabled(enabled: Boolean) {
        val entity = geometryEntity ?: return
        if (enabled && movableComponent == null) {
            val component = MovableComponent.createSystemMovable(session!!, scaleInZ = false)
            val attached = entity.addComponent(component)
            Log.i(TAG, "MovableComponent attached: $attached")
            if (attached) movableComponent = component
        } else if (!enabled) {
            movableComponent?.let { entity.removeComponent(it) }
            movableComponent = null
        }
    }

    private fun setResizableEnabled(enabled: Boolean) {
        val entity = geometryEntity ?: return
        if (enabled && resizableComponent == null) {
            val component =
                ResizableComponent.create(session!!) { resizeEvent ->
                    resizeEvent.entity.setScale(resizeEvent.newSize.depth)
                }
            val attached = entity.addComponent(component)
            Log.i(TAG, "ResizableComponent attached: $attached")
            if (attached) resizableComponent = component
        } else if (!enabled) {
            resizableComponent?.let { entity.removeComponent(it) }
            resizableComponent = null
        }
    }

    private fun updateRotationReadout() {
        val entity = geometryEntity ?: return
        val pose = entity.getPose()
        val euler = pose.rotation.eulerAngles
        rotationReadout?.text =
            "Geometry ${if (entity is MeshEntity) "MeshEntity" else "GltfModelEntity"}\n" +
                "Rotation (deg)\n" +
                "  pitch %7.1f\n  yaw   %7.1f\n  roll  %7.1f\n".format(euler.x, euler.y, euler.z) +
                "Translation\n  (%.2f, %.2f, %.2f)\n"
                    .format(pose.translation.x, pose.translation.y, pose.translation.z) +
                "Scale %.2f".format(entity.getScale())
    }

    /**
     * Builds a cube of [CUBE_SIZE] meters centered on the origin with a different color per face,
     * so that its orientation is easy to read.
     */
    private fun createCubeMesh(currentSession: Session): CustomMesh {
        val vertexLayout =
            VertexLayout.Builder()
                .addAttribute(VertexAttribute.POSITION, VertexAttributeType.FLOAT3)
                .addAttribute(VertexAttribute.NORMAL, VertexAttributeType.FLOAT3)
                .addAttribute(VertexAttribute.COLOR, VertexAttributeType.UBYTE4_NORM)
                .build()
        val stride = 28
        val h = CUBE_SIZE / 2f
        // Per face: normal, 4 corners (counter-clockwise when seen from outside), color.
        data class Face(val normal: Vector3, val corners: List<Vector3>, val color: IntArray)
        val faces =
            listOf(
                Face( // Front (+Z): red
                    Vector3(0f, 0f, 1f),
                    listOf(
                        Vector3(-h, -h, h),
                        Vector3(h, -h, h),
                        Vector3(h, h, h),
                        Vector3(-h, h, h),
                    ),
                    intArrayOf(230, 60, 60),
                ),
                Face( // Back (-Z): green
                    Vector3(0f, 0f, -1f),
                    listOf(
                        Vector3(h, -h, -h),
                        Vector3(-h, -h, -h),
                        Vector3(-h, h, -h),
                        Vector3(h, h, -h),
                    ),
                    intArrayOf(60, 200, 90),
                ),
                Face( // Top (+Y): blue
                    Vector3(0f, 1f, 0f),
                    listOf(
                        Vector3(-h, h, h),
                        Vector3(h, h, h),
                        Vector3(h, h, -h),
                        Vector3(-h, h, -h),
                    ),
                    intArrayOf(70, 110, 240),
                ),
                Face( // Bottom (-Y): yellow
                    Vector3(0f, -1f, 0f),
                    listOf(
                        Vector3(-h, -h, -h),
                        Vector3(h, -h, -h),
                        Vector3(h, -h, h),
                        Vector3(-h, -h, h),
                    ),
                    intArrayOf(240, 220, 60),
                ),
                Face( // Right (+X): magenta
                    Vector3(1f, 0f, 0f),
                    listOf(
                        Vector3(h, -h, h),
                        Vector3(h, -h, -h),
                        Vector3(h, h, -h),
                        Vector3(h, h, h),
                    ),
                    intArrayOf(220, 70, 220),
                ),
                Face( // Left (-X): cyan
                    Vector3(-1f, 0f, 0f),
                    listOf(
                        Vector3(-h, -h, -h),
                        Vector3(-h, -h, h),
                        Vector3(-h, h, h),
                        Vector3(-h, h, -h),
                    ),
                    intArrayOf(70, 220, 220),
                ),
            )
        val vertexBuffer =
            ByteBuffer.allocateDirect(faces.size * 4 * stride).order(ByteOrder.nativeOrder())
        val indexBuffer =
            ByteBuffer.allocateDirect(faces.size * 6 * 4).order(ByteOrder.nativeOrder())
        faces.forEachIndexed { faceIndex, face ->
            for (corner in face.corners) {
                vertexBuffer.putFloat(corner.x).putFloat(corner.y).putFloat(corner.z)
                vertexBuffer.putFloat(face.normal.x).putFloat(face.normal.y).putFloat(face.normal.z)
                vertexBuffer
                    .put(face.color[0].toByte())
                    .put(face.color[1].toByte())
                    .put(face.color[2].toByte())
                    .put(255.toByte())
            }
            val base = faceIndex * 4
            for (i in intArrayOf(0, 1, 2, 0, 2, 3)) {
                indexBuffer.putInt(base + i)
            }
        }
        return CustomMesh.BuilderFromMeshData(currentSession, vertexLayout)
            .addVertexData(vertexBuffer)
            .setIndexData(indexBuffer)
            .setTopology(MeshSubsetTopology.TRIANGLES)
            .build()
    }
}
