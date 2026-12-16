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

package androidx.xr.arcore.testapp.helloar

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.util.Size
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.lifecycleScope
import androidx.xr.arcore.SpatialAnnotation
import androidx.xr.arcore.SpatialAnnotationId
import androidx.xr.arcore.SpatialAnnotationImageFormat
import androidx.xr.arcore.SpatialAnnotationTrackingFailure
import androidx.xr.arcore.SpatialAnnotationTrackingOptions
import androidx.xr.arcore.SpatialAnnotationTrackingPartialFailure
import androidx.xr.arcore.SpatialAnnotationTrackingRuntimeFailure
import androidx.xr.arcore.SpatialAnnotationTrackingSuccess
import androidx.xr.arcore.testapp.common.BackToMainActivityButton
import androidx.xr.arcore.testapp.common.SessionLifecycleHelper
import androidx.xr.arcore.testapp.helloar.rendering.SpatialAnnotationRenderer
import androidx.xr.arcore.testapp.helloar.ui.CameraFrameAnalyzer
import androidx.xr.arcore.testapp.helloar.ui.CameraPreviewScreen
import androidx.xr.arcore.testapp.helloar.ui.FrameSnapshot
import androidx.xr.arcore.testapp.helloar.ui.ViewfinderTrackingConfig
import androidx.xr.arcore.testapp.ui.theme.GoogleYellow
import androidx.xr.compose.spatial.Subspace
import androidx.xr.compose.subspace.SpatialPanel
import androidx.xr.compose.subspace.layout.SubspaceModifier
import androidx.xr.compose.subspace.layout.movable
import androidx.xr.compose.subspace.layout.resizable
import androidx.xr.compose.subspace.layout.size
import androidx.xr.compose.unit.DpVolumeSize
import androidx.xr.runtime.Config
import androidx.xr.runtime.DeviceTrackingMode
import androidx.xr.runtime.ExperimentalSpatialAnnotationsApi
import androidx.xr.runtime.Session
import androidx.xr.runtime.SpatialAnnotationTrackingMode
import androidx.xr.runtime.math.IntSize2d
import androidx.xr.runtime.math.Quad
import androidx.xr.runtime.math.Vector2
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.Executors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.launch

@OptIn(ExperimentalSpatialAnnotationsApi::class)
class HelloArSpatialAnnotationActivity : ComponentActivity() {
    private var session: Session? = null
    private val cameraExecutor = Executors.newSingleThreadExecutor()
    private lateinit var cameraFrameAnalyzer: CameraFrameAnalyzer

    private var cameraProvider: ProcessCameraProvider? = null
    // False when the camera fails to bind, e.g. on the emulator, which has no camera. No camera
    // frame ever arrives in that case, so tracking can't start.
    private var isCameraAvailable = true
    private val resolutionSelector =
        ResolutionSelector.Builder()
            .setAspectRatioStrategy(AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY)
            .setResolutionStrategy(
                ResolutionStrategy(
                    Size(
                        CameraFrameAnalyzer.DEFAULT_FRAME_WIDTH,
                        CameraFrameAnalyzer.DEFAULT_FRAME_HEIGHT,
                    ),
                    ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER,
                )
            )
            .build()
    private val cameraPreviewUseCase =
        Preview.Builder().setResolutionSelector(resolutionSelector).build()
    private lateinit var sessionHelper: SessionLifecycleHelper
    private lateinit var spatialAnnotationRenderer: SpatialAnnotationRenderer

    private var lastSnapshot: FrameSnapshot? = null
    var isTrackingStarted by mutableStateOf(false)
    private var isStartingTracking by mutableStateOf(false)
    private var statusMessage by mutableStateOf<String?>(null)
    private var maxAnnotationCount by mutableIntStateOf(0)
    private var activeFrameWidth by
        mutableFloatStateOf(CameraFrameAnalyzer.DEFAULT_FRAME_WIDTH.toFloat())
    private var activeFrameHeight by
        mutableFloatStateOf(CameraFrameAnalyzer.DEFAULT_FRAME_HEIGHT.toFloat())

    private var cameraPermissionRequested = false
    // The permission dialog pauses this activity, so onResume() binds the camera once it is
    // granted.
    private val cameraPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (!granted) {
                Toast.makeText(
                        this,
                        "Camera permission is required for the viewfinder.",
                        Toast.LENGTH_LONG,
                    )
                    .show()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        cameraFrameAnalyzer = CameraFrameAnalyzer { width, height ->
            Log.d("HelloAr", "Camera resolution updated: ${width}x${height}")
            activeFrameWidth = width
            activeFrameHeight = height
        }

        spatialAnnotationRenderer =
            SpatialAnnotationRenderer(this, onTrackingStopped = ::onTrackingStopped)

        sessionHelper =
            SessionLifecycleHelper(
                activity = this,
                config =
                    Config.Builder()
                        .setDeviceTracking(DeviceTrackingMode.SPATIAL)
                        .setSpatialAnnotationTracking(SpatialAnnotationTrackingMode.QUAD)
                        .build(),
                onSessionAvailable = { s ->
                    session = s
                    maxAnnotationCount =
                        try {
                            SpatialAnnotation.getMaxAnnotationCount(s)
                        } catch (_: UnsupportedOperationException) {
                            0
                        }
                    spatialAnnotationRenderer.startRendering(s, lifecycleScope)
                    setContent {
                        Subspace {
                            if (!isTrackingStarted) {
                                SpatialPanel(
                                    modifier =
                                        SubspaceModifier.size(DpVolumeSize(1280.dp, 720.dp, 0.dp))
                                            .movable()
                                            .resizable()
                                ) {
                                    HelloSpatialAnnotations()
                                }
                            }
                        }
                    }
                },
            )
        sessionHelper.tryCreateSession()
    }

    override fun onResume() {
        super.onResume()
        if (!isTrackingStarted && !isStartingTracking) {
            bindCameraUseCasesIfPermitted()
        }
    }

    // The CameraX viewfinder is owned by this sample, not the ARCore library, so the library never
    // requests CAMERA on our behalf. Check and request it here before binding the camera.
    private fun bindCameraUseCasesIfPermitted() {
        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            lifecycleScope.launch { bindCameraUseCases() }
        } else if (!cameraPermissionRequested) {
            cameraPermissionRequested = true
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        val s = session
        if (isFinishing && s != null) {
            try {
                SpatialAnnotation.stopTrackingAllAnnotations(s)
            } catch (e: Exception) {}
        }
        unbindCameraUseCases()
        spatialAnnotationRenderer.stopRendering()
        cameraExecutor.shutdown()
        lastSnapshot = null
        if (::cameraFrameAnalyzer.isInitialized) {
            cameraFrameAnalyzer.clearBuffers()
        }
    }

    @Composable
    private fun HelloSpatialAnnotations() {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            topBar = {
                Row(
                    modifier = Modifier.fillMaxWidth().background(color = GoogleYellow),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BackToMainActivityButton()
                    Text(
                        modifier = Modifier.fillMaxWidth(),
                        textAlign = TextAlign.Center,
                        text = "Spatial Annotations test case",
                        color = Color.Black,
                        fontWeight = FontWeight.Bold,
                        fontSize = 24.sp,
                    )
                }
            },
        ) { innerPadding ->
            CameraPreviewScreen(
                cameraPreviewUseCase = cameraPreviewUseCase,
                activeFrameWidth = activeFrameWidth,
                activeFrameHeight = activeFrameHeight,
                onStartTrackingClick = ::onStartTrackingClicked,
                isStartingTracking = isStartingTracking,
                statusMessage = statusMessage,
                maxAnnotationCount = maxAnnotationCount,
                modifier = Modifier.padding(innerPadding),
            )
        }
    }

    private suspend fun bindCameraUseCases() {
        try {
            val provider = ProcessCameraProvider.getInstance(this).await()
            cameraProvider = provider

            if (provider.isBound(cameraPreviewUseCase)) {
                return
            }

            val imageAnalysis =
                ImageAnalysis.Builder()
                    .setResolutionSelector(resolutionSelector)
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_YUV_420_888)
                    .build()

            imageAnalysis.setAnalyzer(cameraExecutor, cameraFrameAnalyzer)

            provider.unbindAll()
            provider.bindToLifecycle(
                this,
                CameraSelector.DEFAULT_BACK_CAMERA,
                cameraPreviewUseCase,
                imageAnalysis,
            )
            isCameraAvailable = true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // CameraX fails to initialize or bind when the device has no camera.
            Log.e("HelloAr", "Failed to bind camera", e)
            isCameraAvailable = false
        }
    }

    private fun unbindCameraUseCases() {
        try {
            cameraProvider?.unbindAll()
        } catch (e: Exception) {
            Log.e("HelloAr", "Failed to unbind camera", e)
        }
    }

    private fun onStartTrackingClicked(config: ViewfinderTrackingConfig) {
        val currentSession = session ?: return
        if (isStartingTracking) return

        lifecycleScope.launch {
            isStartingTracking = true
            statusMessage = null
            try {
                try {
                    SpatialAnnotation.stopTrackingAllAnnotations(currentSession)
                } catch (e: Exception) {
                    Log.w("HelloAr", "Error stopping previous tracking before starting new", e)
                }
                isTrackingStarted = false

                spatialAnnotationRenderer.isDotCenter = config.isDotCenter
                spatialAnnotationRenderer.isDotTop = config.isDotTop

                val snapshot = cameraFrameAnalyzer.copyLatestFrame()
                if (snapshot == null) {
                    val message =
                        if (isCameraAvailable) {
                            "Waiting for camera frame..."
                        } else {
                            "Tracking not supported: no camera is available."
                        }
                    Toast.makeText(
                            this@HelloArSpatialAnnotationActivity,
                            message,
                            Toast.LENGTH_SHORT,
                        )
                        .show()
                    return@launch
                }

                lastSnapshot =
                    snapshot // Prevent GC of native memory while C++ processes asynchronously!
                val maxScreenWidth =
                    if (snapshot.isRotated) snapshot.height.toFloat() else snapshot.width.toFloat()
                val maxScreenHeight =
                    if (snapshot.isRotated) snapshot.width.toFloat() else snapshot.height.toFloat()
                val coercedScreenWidth = config.boxWidth.toFloat().coerceIn(50f, maxScreenWidth)
                val coercedScreenHeight = config.boxHeight.toFloat().coerceIn(50f, maxScreenHeight)
                val hw = coercedScreenWidth / 2f
                val hh = coercedScreenHeight / 2f
                val centerX = snapshot.width.toFloat() / 2f
                val centerY = snapshot.height.toFloat() / 2f

                fun mapScreenOffsetToBuffer(xs: Float, ys: Float): Vector2 =
                    when ((snapshot.rotationDegrees % 360 + 360) % 360) {
                        90 -> Vector2(centerX + ys, centerY - xs)
                        180 -> Vector2(centerX - xs, centerY - ys)
                        270 -> Vector2(centerX - ys, centerY + xs)
                        else -> Vector2(centerX + xs, centerY + ys)
                    }

                val quad =
                    Quad.fromCorners(
                        upperLeft = mapScreenOffsetToBuffer(-hw, -hh),
                        upperRight = mapScreenOffsetToBuffer(hw, -hh),
                        lowerRight = mapScreenOffsetToBuffer(hw, hh),
                        lowerLeft = mapScreenOffsetToBuffer(-hw, hh),
                    )

                if (isSnapshotSaveEnabled()) {
                    launch(Dispatchers.IO) { saveSnapshotWithQuad(snapshot, quad) }
                }

                Log.d(
                    "XR_TESTAPP",
                    "TimestampNs: ${snapshot.timestampNs}\nNanoTime: ${System.nanoTime()}\nElapsed: ${SystemClock.elapsedRealtimeNanos()}",
                )
                val trackingOptions =
                    SpatialAnnotationTrackingOptions.Builder(
                            snapshot.buffer,
                            IntSize2d(snapshot.width, snapshot.height),
                            snapshot.timestampNs,
                            config.alignment,
                        )
                        .setFormat(SpatialAnnotationImageFormat.GRAYSCALE)
                        .setQuads(mapOf(SpatialAnnotationId.fromString("target-1") to quad))
                        .build()

                unbindCameraUseCases()

                when (
                    val result = SpatialAnnotation.startTracking(currentSession, trackingOptions)
                ) {
                    is SpatialAnnotationTrackingSuccess -> {
                        statusMessage = null
                        isTrackingStarted = true
                        Toast.makeText(
                                this@HelloArSpatialAnnotationActivity,
                                "Tracking started!",
                                Toast.LENGTH_SHORT,
                            )
                            .show()
                    }
                    is SpatialAnnotationTrackingPartialFailure -> {
                        val failedIds = result.failedIds.joinToString(", ")
                        statusMessage = null
                        isTrackingStarted = true
                        Toast.makeText(
                                this@HelloArSpatialAnnotationActivity,
                                "Failed to initialize: $failedIds. Capture a new frame to retry.",
                                Toast.LENGTH_LONG,
                            )
                            .show()
                    }
                    is SpatialAnnotationTrackingFailure -> {
                        statusMessage =
                            "Initialization failed for all annotations. Tap viewfinder to retry with a fresh frame."
                        onTrackingStopped()
                    }
                    is SpatialAnnotationTrackingRuntimeFailure -> {
                        statusMessage =
                            "Runtime rejected or cancelled tracking. Tap to retry later."
                        onTrackingStopped()
                    }
                    else -> {
                        statusMessage = "Unexpected tracking result. Tap to retry."
                        onTrackingStopped()
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: IllegalArgumentException) {
                statusMessage = "Invalid tracking options or capacity limit reached: ${e.message}"
                onTrackingStopped()
                Log.e("XR_TESTAPP", "Invalid arguments for startTracking", e)
            } catch (e: IllegalStateException) {
                statusMessage = "Tracking unavailable in current session state: ${e.message}"
                onTrackingStopped()
                Log.e("XR_TESTAPP", "Invalid state for startTracking", e)
            } catch (e: Exception) {
                statusMessage = "Failed to start tracking: ${e.message}"
                onTrackingStopped()
                Log.e("XR_TESTAPP", "Exception: ", e)
            } finally {
                isStartingTracking = false
            }
        }
    }

    fun onTrackingStopped(message: String? = null) {
        lifecycleScope.launch(Dispatchers.Main) {
            if (message != null) {
                Toast.makeText(this@HelloArSpatialAnnotationActivity, message, Toast.LENGTH_SHORT)
                    .show()
            }
            if (!isTrackingStarted && lastSnapshot == null) return@launch
            val s = session
            if (s != null && isTrackingStarted) {
                try {
                    SpatialAnnotation.stopTrackingAllAnnotations(s)
                } catch (e: Exception) {
                    Log.w("HelloAr", "Error stopping tracking", e)
                }
            }
            isTrackingStarted = false
            lastSnapshot = null
            if (::cameraFrameAnalyzer.isInitialized) {
                cameraFrameAnalyzer.clearBuffers()
            }
            bindCameraUseCases()
        }
    }

    private fun isSnapshotSaveEnabled(): Boolean {
        return intent.getBooleanExtra("save_snapshot", false)
    }

    private fun saveSnapshotWithQuad(snapshot: FrameSnapshot, quad: Quad) {
        try {
            val bitmap =
                Bitmap.createBitmap(
                    snapshot.width,
                    snapshot.height,
                    Bitmap.Config.ARGB_8888,
                )
            val pixels = IntArray(snapshot.width * snapshot.height)
            val buf = snapshot.buffer.asReadOnlyBuffer()
            buf.rewind()
            val total = minOf(pixels.size, buf.remaining())
            for (i in 0 until total) {
                val y = buf.get().toInt() and 0xFF
                pixels[i] = (0xFF shl 24) or (y shl 16) or (y shl 8) or y
            }
            bitmap.setPixels(pixels, 0, snapshot.width, 0, 0, snapshot.width, snapshot.height)
            val canvas = Canvas(bitmap)
            val paint =
                Paint().apply {
                    color = Color.Green.toArgb()
                    style = Paint.Style.STROKE
                    strokeWidth = 4f
                }
            canvas.drawLine(
                quad.upperLeft.x,
                quad.upperLeft.y,
                quad.upperRight.x,
                quad.upperRight.y,
                paint,
            )
            canvas.drawLine(
                quad.upperRight.x,
                quad.upperRight.y,
                quad.lowerRight.x,
                quad.lowerRight.y,
                paint,
            )
            canvas.drawLine(
                quad.lowerRight.x,
                quad.lowerRight.y,
                quad.lowerLeft.x,
                quad.lowerLeft.y,
                paint,
            )
            canvas.drawLine(
                quad.lowerLeft.x,
                quad.lowerLeft.y,
                quad.upperLeft.x,
                quad.upperLeft.y,
                paint,
            )

            val dir = getExternalFilesDir(null) ?: filesDir
            val file = File(dir, "captured_target.png")
            FileOutputStream(file).use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
            Log.i("HelloAr", "Saved captured target to ${file.absolutePath}")
        } catch (e: Exception) {
            Log.e("HelloAr", "Failed to save snapshot with quad", e)
        }
    }
}
