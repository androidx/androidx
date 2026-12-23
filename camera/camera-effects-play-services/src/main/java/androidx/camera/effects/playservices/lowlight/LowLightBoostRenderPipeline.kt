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

package androidx.camera.effects.playservices.lowlight

import android.graphics.Bitmap
import android.graphics.ImageFormat
import android.os.Handler
import android.util.Size
import android.view.Surface
import androidx.annotation.IntRange
import androidx.annotation.WorkerThread
import androidx.camera.core.ImageProcessingUtil
import androidx.camera.core.Logger
import androidx.camera.core.SurfaceOutput
import androidx.camera.core.SurfaceRequest
import androidx.camera.core.impl.ImageFormatConstants.INTERNAL_DEFINED_IMAGE_FORMAT_PRIVATE
import androidx.camera.core.impl.utils.MatrixExt
import androidx.camera.core.impl.utils.TransformUtils
import androidx.camera.core.processing.OpenGlRenderer
import androidx.concurrent.futures.CallbackToFutureAdapter
import java.io.ByteArrayOutputStream
import java.io.IOException

/**
 * Manages the dual-bridge OpenGL rendering pipeline and downstream [SurfaceOutput]s of the Low
 * Light Boost surface processor.
 *
 * The pipeline consists of two [OpenGlBridge] stages sharing the GL thread of `glHandler`:
 * 1. [inputBridge] (`LlbInputBridge`): Receives raw camera frames from the upstream
 *    [SurfaceRequest]. When Low Light Boost is active and a valid Low Light Boost session exists,
 *    it renders camera frames into the session's camera surface. In passthrough mode, while the
 *    session warms up until its first boosted frame, or while boosted output temporarily stalls
 *    (see [LowLightBoostFrameRouter]), it also renders them directly to the downstream
 *    [SurfaceOutput]s.
 * 2. [outputBridge] (`LlbOutputBridge`): Provides a [SessionTargetSurface] that receives boosted
 *    frames from the Low Light Boost session and renders them to the downstream [SurfaceOutput]s.
 *
 * The effect outputs one [SurfaceOutput] for each target (see
 * [androidx.camera.core.CameraEffect.OUTPUT_OPTION_ONE_FOR_EACH_TARGET]):
 * - PRIVATE-format outputs (e.g. `Preview`, `VideoCapture`) are registered on whichever bridge
 *   rendered the latest frame.
 * - An optional JPEG-format output (for `ImageCapture` under StreamSharing) receives JPEG bytes
 *   encoded from OpenGL snapshots via [takePendingSnapshots] and is never registered as an OpenGL
 *   window surface.
 *
 * All methods must be called on the GL thread.
 */
internal class LowLightBoostRenderPipeline(
    glHandler: Handler,
    rendererFactory: () -> OpenGlRenderer,
    onInputFrameAvailable: (timestampNs: Long, textureTransform: FloatArray) -> Unit,
    onOutputFrameAvailable: (timestampNs: Long, textureTransform: FloatArray) -> Unit,
    private val jpegWriter: (Surface, ByteArray) -> Boolean = DEFAULT_JPEG_WRITER,
) {
    internal val inputBridge =
        OpenGlBridge<Surface>(
            name = "LlbInputBridge",
            glHandler = glHandler,
            recreateOnResolutionChange = true,
            surfaceFactory = { Surface(it) },
            rendererFactory = rendererFactory,
            onFrameAvailable = onInputFrameAvailable,
        )

    internal val outputBridge =
        OpenGlBridge(
            name = "LlbOutputBridge",
            glHandler = glHandler,
            recreateOnResolutionChange = false,
            surfaceFactory = { SessionTargetSurface(it) },
            rendererFactory = rendererFactory,
            onFrameAvailable = onOutputFrameAvailable,
            isUsable = { !it.isTerminated },
            onDetached = { it.markTerminated() },
        )

    // Pre-allocated 4x4 transformation matrix scratch buffers (GL thread only).
    private val outputMatrix = FloatArray(16)
    private val snapshotMatrix = FloatArray(16)

    private val privateOutputs = LinkedHashMap<SurfaceOutput, Surface>()
    private var jpegOutput: Pair<SurfaceOutput, Surface>? = null
    private val pendingSnapshots = ArrayDeque<PendingSnapshot>()
    private var registeredCamSurface: Surface? = null

    /** Which bridge the PRIVATE outputs are currently registered on. */
    private enum class OutputRoutingTarget {
        NONE,
        PASSTHROUGH,
        BOOSTED,
    }

    private var currentOutputRouting = OutputRoutingTarget.NONE

    /**
     * Returns true if no downstream [SurfaceOutput] (PRIVATE or JPEG) is registered. Keeping the
     * pipeline non-empty while a JPEG output stays registered allows `ImageCapture` snapshots to
     * continue receiving boosted frames even if display outputs temporarily detach.
     */
    internal fun isOutputSurfacesEmpty(): Boolean = privateOutputs.isEmpty() && jpegOutput == null

    /**
     * Registers the downstream [SurfaceOutput] and its [Surface].
     *
     * PRIVATE-format outputs are rendered with OpenGL on whichever bridge produces the current
     * frames. A JPEG-format output is retained only for [enqueueSnapshot] requests. Registering a
     * PRIVATE [SurfaceOutput] replaces any prior entry for the same [SurfaceOutput] or [Surface]
     * (e.g. when a new output reuses a [Surface] before the old one closes), while distinct
     * [Surface]s with the same target (such as two `Preview` targets under StreamSharing) coexist;
     * when switching processors, prior-processor outputs stay registered transiently until
     * `SurfaceProcessorNode.release()` closes them. Registering a different JPEG [SurfaceOutput]
     * fails any snapshots queued for the previous JPEG output.
     *
     * @return false if [surfaceOutput] has an unsupported format.
     */
    @WorkerThread
    internal fun registerOutputSurface(surfaceOutput: SurfaceOutput, surface: Surface): Boolean {
        return when (surfaceOutput.format) {
            INTERNAL_DEFINED_IMAGE_FORMAT_PRIVATE -> {
                val iterator = privateOutputs.entries.iterator()
                while (iterator.hasNext()) {
                    val (existingOutput, existingSurface) = iterator.next()
                    if (existingOutput === surfaceOutput || existingSurface === surface) {
                        iterator.remove()
                        if (existingSurface !== surface) {
                            unregisterFromBridges(existingSurface)
                        }
                    }
                }
                privateOutputs[surfaceOutput] = surface
                currentOutputRouting = OutputRoutingTarget.NONE
                true
            }
            ImageFormat.JPEG -> {
                val previousJpegOutput = jpegOutput
                jpegOutput = surfaceOutput to surface
                if (previousJpegOutput != null && previousJpegOutput.first !== surfaceOutput) {
                    failAllPendingSnapshots(Exception("Failed to snapshot: JPEG Surface replaced."))
                }
                true
            }
            else -> {
                Logger.w(TAG, "Ignoring unsupported SurfaceOutput format (${surfaceOutput.format})")
                false
            }
        }
    }

    /**
     * Unregisters [surfaceOutput] and removes its [Surface] from both bridges (if no other
     * registered output uses it). For a JPEG output, also fails any pending snapshot requests.
     *
     * @return The removed [Surface], or null if [surfaceOutput] was not registered.
     */
    @WorkerThread
    internal fun unregisterOutputSurface(surfaceOutput: SurfaceOutput): Surface? {
        val removed = privateOutputs.remove(surfaceOutput)
        if (removed != null) {
            if (privateOutputs.isEmpty()) {
                currentOutputRouting = OutputRoutingTarget.NONE
            }
            unregisterFromBridges(removed)
            return removed
        }
        val currentJpeg = jpegOutput
        if (currentJpeg != null && currentJpeg.first === surfaceOutput) {
            jpegOutput = null
            failAllPendingSnapshots(Exception("Failed to snapshot: no JPEG Surface."))
            return currentJpeg.second
        }
        return null
    }

    /** Queues a JPEG snapshot request to be fulfilled on the next rendered frame. */
    @WorkerThread
    internal fun enqueueSnapshot(
        @IntRange(from = 0, to = 100) jpegQuality: Int,
        @IntRange(from = 0, to = 359) rotationDegrees: Int,
        completer: CallbackToFutureAdapter.Completer<Void>,
    ) {
        pendingSnapshots.addLast(PendingSnapshot(jpegQuality, rotationDegrees, completer))
    }

    private fun unregisterFromBridges(surface: Surface) {
        outputBridge.unregisterOutputSurface(surface)
        inputBridge.unregisterOutputSurface(surface)
    }

    /**
     * Returns true if [camSurface] is already bound as the output of [inputBridge] and registered
     * on its renderer.
     */
    @WorkerThread
    internal fun isSessionCameraSurfaceBound(camSurface: Surface): Boolean =
        registeredCamSurface === camSurface && inputBridge.isOutputRegistered(camSurface)

    /**
     * Registers the Low Light Boost session's camera surface as an output of [inputBridge],
     * unregistering the previous camera surface if it changed.
     */
    @WorkerThread
    internal fun bindSessionCameraSurfaceToInputBridge(camSurface: Surface) {
        val oldCamSurface = registeredCamSurface
        registeredCamSurface = camSurface
        if (oldCamSurface !== camSurface && oldCamSurface != null) {
            inputBridge.unregisterOutputSurface(oldCamSurface)
        }
        inputBridge.registerOutputSurface(camSurface)
    }

    /** Moves all PRIVATE outputs from [from] to [to] and records [targetRouting]. */
    @WorkerThread
    private fun routeOutputs(
        from: OpenGlBridge<*>,
        to: OpenGlBridge<*>,
        targetRouting: OutputRoutingTarget,
    ) {
        for (surface in privateOutputs.values) {
            from.unregisterOutputSurface(surface)
            to.registerOutputSurface(surface)
        }
        currentOutputRouting = targetRouting
    }

    /**
     * Ensures [outputBridge] is initialized, creating new resources if [forceNewIntermediate] is
     * true or the existing ones are no longer usable. A [resolution] change alone doesn't recreate
     * them; it only updates the default buffer size of the bridge's input
     * [android.graphics.SurfaceTexture].
     *
     * @param onResourcesDetached Receives the detached resources of [outputBridge] when they are
     *   replaced. Releases them by default.
     * @return true if [outputBridge] has a usable input surface.
     */
    @WorkerThread
    internal fun ensureBoostedGlInitialized(
        resolution: Size,
        forceNewIntermediate: Boolean = false,
        onResourcesDetached: (OpenGlBridge.DetachedResources) -> Unit = { it.release() },
    ): Boolean {
        outputBridge.ensureInitialized(
            resolution,
            forceRecreate = forceNewIntermediate,
            onResourcesDetached = { detached ->
                // The outputs were registered on the released renderer, if any, even if creating
                // the new resources fails. The next boosted frame registers them on the new one.
                if (currentOutputRouting == OutputRoutingTarget.BOOSTED) {
                    currentOutputRouting = OutputRoutingTarget.NONE
                }
                onResourcesDetached(detached)
            },
        )
        return outputBridge.isValid()
    }

    /**
     * Ensures [inputBridge] is initialized for [resolution], creating new resources if
     * [forceNewInput] is true. If a new [OpenGlRenderer] was created, re-binds [activeCamSurface]
     * if it is valid.
     *
     * @param onOldResourcesDetached Receives the previous resources of [inputBridge] when they are
     *   replaced. Releases them by default. See [OpenGlBridge.ensureInitialized].
     */
    @WorkerThread
    internal fun ensureInputGlInitialized(
        resolution: Size,
        activeCamSurface: Surface? = null,
        forceNewInput: Boolean = false,
        onOldResourcesDetached: (OpenGlBridge.DetachedResources) -> Unit = { it.release() },
    ) {
        val recreated =
            inputBridge.ensureInitialized(
                resolution,
                forceRecreate = forceNewInput,
                onResourcesDetached = { detached ->
                    // Nothing is registered on the input renderer anymore, even if creating the
                    // new resources fails.
                    registeredCamSurface = null
                    if (currentOutputRouting == OutputRoutingTarget.PASSTHROUGH) {
                        currentOutputRouting = OutputRoutingTarget.NONE
                    }
                    onOldResourcesDetached(detached)
                },
            )
        if (recreated && activeCamSurface != null && activeCamSurface.isValid) {
            bindSessionCameraSurfaceToInputBridge(activeCamSurface)
        }
    }

    /**
     * Unregisters the session camera surface from [inputBridge], moves the PRIVATE outputs back to
     * passthrough rendering, and detaches the [outputBridge] resources. Called when tearing down
     * the Low Light Boost session while keeping [inputBridge] alive.
     */
    @WorkerThread
    internal fun detachBoostedSessionResources(
        fallbackCamSurface: Surface?
    ): OpenGlBridge.DetachedResources {
        val camSurfaceToUnregister = registeredCamSurface ?: fallbackCamSurface
        registeredCamSurface = null
        if (camSurfaceToUnregister != null) {
            inputBridge.unregisterOutputSurface(camSurfaceToUnregister)
        }
        // Move the outputs to the passthrough renderer before detaching the boosted renderer, so
        // their EGL surfaces are released from the boosted renderer first. Otherwise, they can't be
        // connected to the passthrough renderer until the boosted renderer is released.
        if (privateOutputs.isNotEmpty()) {
            routeOutputs(
                from = outputBridge,
                to = inputBridge,
                targetRouting = OutputRoutingTarget.PASSTHROUGH,
            )
        } else {
            currentOutputRouting = OutputRoutingTarget.NONE
        }
        return outputBridge.detachResources()
    }

    /** Renders a boosted frame from [outputBridge] to the downstream [SurfaceOutput]s. */
    @WorkerThread
    internal fun renderBoostedFrameToOutputs(timestampNs: Long, textureTransform: FloatArray) {
        renderFrameToOutputs(
            timestampNs = timestampNs,
            textureTransform = textureTransform,
            bridge = outputBridge,
            inactiveBridge = inputBridge,
            targetRouting = OutputRoutingTarget.BOOSTED,
            frameType = "boosted",
        )
    }

    /** Renders a passthrough frame from [inputBridge] to the downstream [SurfaceOutput]s. */
    @WorkerThread
    internal fun renderPassthroughFrameToOutputs(timestampNs: Long, textureTransform: FloatArray) {
        renderFrameToOutputs(
            timestampNs = timestampNs,
            textureTransform = textureTransform,
            bridge = inputBridge,
            inactiveBridge = outputBridge,
            targetRouting = OutputRoutingTarget.PASSTHROUGH,
            frameType = "passthrough",
        )
    }

    @WorkerThread
    private fun renderFrameToOutputs(
        timestampNs: Long,
        textureTransform: FloatArray,
        bridge: OpenGlBridge<*>,
        inactiveBridge: OpenGlBridge<*>,
        targetRouting: OutputRoutingTarget,
        frameType: String,
    ) {
        if (privateOutputs.isEmpty() && pendingSnapshots.isEmpty()) {
            return
        }
        if (privateOutputs.isNotEmpty()) {
            if (currentOutputRouting != targetRouting) {
                routeOutputs(from = inactiveBridge, to = bridge, targetRouting = targetRouting)
            }
            for ((surfaceOutput, surface) in privateOutputs) {
                try {
                    surfaceOutput.updateTransformMatrix(outputMatrix, textureTransform)
                    bridge.render(timestampNs, outputMatrix, surface)
                } catch (e: RuntimeException) {
                    Logger.w(TAG, "Failed to render $frameType frame to the output surface", e)
                }
            }
        }
        takePendingSnapshots(bridge, textureTransform)
    }

    @WorkerThread
    private fun takePendingSnapshots(bridge: OpenGlBridge<*>, textureTransform: FloatArray) {
        if (pendingSnapshots.isEmpty()) {
            return
        }
        val (jpegSurfaceOutput, jpegSurface) =
            jpegOutput
                ?: run {
                    failAllPendingSnapshots(Exception("Failed to snapshot: no JPEG Surface."))
                    return
                }
        // Detach the batch and complete it only after encoding, so completion listeners (e.g.
        // CameraCapturePipeline.invokePostCapture on a direct executor) never run mid-iteration.
        // Requests enqueued meanwhile are served on the next frame.
        val batch = pendingSnapshots.toList()
        pendingSnapshots.clear()
        var written = 0
        var error: Throwable? = null
        var bitmap: Bitmap? = null
        try {
            jpegSurfaceOutput.updateTransformMatrix(outputMatrix, textureTransform)
            ByteArrayOutputStream().use { outputStream ->
                var jpegBytes: ByteArray? = null
                var lastJpegQuality = -1
                var lastRotationDegrees = -1
                for ((index, snapshot) in batch.withIndex()) {
                    if (lastRotationDegrees != snapshot.rotationDegrees) {
                        bitmap?.recycle()
                        // Clear before re-capturing so finally won't recycle an already-recycled
                        // bitmap on failure.
                        bitmap = null
                        lastRotationDegrees = snapshot.rotationDegrees
                        lastJpegQuality = -1
                        jpegBytes = null
                    }
                    if (lastJpegQuality != snapshot.jpegQuality) {
                        val activeBitmap =
                            bitmap
                                ?: captureSnapshotBitmap(
                                        bridge = bridge,
                                        size = jpegSurfaceOutput.size,
                                        baseTransform = outputMatrix,
                                        rotationDegrees = lastRotationDegrees,
                                    )
                                    .also { bitmap = it }
                        outputStream.reset()
                        lastJpegQuality = snapshot.jpegQuality
                        if (
                            !activeBitmap.compress(
                                Bitmap.CompressFormat.JPEG,
                                lastJpegQuality,
                                outputStream,
                            )
                        ) {
                            throw IOException("Failed to compress snapshot bitmap to JPEG.")
                        }
                        if (
                            !needsBitmapForLaterSnapshot(
                                batch,
                                index,
                                lastRotationDegrees,
                                lastJpegQuality,
                            )
                        ) {
                            // Recycle immediately when no remaining snapshot in this rotation run
                            // needs re-encoding, freeing it before copying JPEG bytes and writing
                            // to the surface.
                            activeBitmap.recycle()
                            bitmap = null
                        }
                        jpegBytes = outputStream.toByteArray()
                    }
                    if (!jpegWriter(jpegSurface, checkNotNull(jpegBytes))) {
                        throw IOException("Failed to write JPEG bytes to output surface.")
                    }
                    written++
                }
            }
        } catch (e: IOException) {
            error = e
        } catch (e: RuntimeException) {
            error = e
        } finally {
            bitmap?.recycle()
        }
        batch.forEachIndexed { index, snapshot ->
            if (index < written) {
                snapshot.completer.set(null)
            } else {
                snapshot.completer.setException(checkNotNull(error))
            }
        }
    }

    @WorkerThread
    private fun captureSnapshotBitmap(
        bridge: OpenGlBridge<*>,
        size: Size,
        baseTransform: FloatArray,
        rotationDegrees: Int,
    ): Bitmap {
        System.arraycopy(baseTransform, 0, snapshotMatrix, 0, snapshotMatrix.size)
        MatrixExt.preRotate(snapshotMatrix, rotationDegrees.toFloat(), 0.5f, 0.5f)
        // Revert the GL vertical flip added in SurfaceOutputImpl so the encoded JPEG is upright.
        MatrixExt.preVerticalFlip(snapshotMatrix, 0.5f)
        val rotatedSize = TransformUtils.rotateSize(size, rotationDegrees)
        return bridge.snapshot(rotatedSize, snapshotMatrix)
    }

    /**
     * Returns true if a later snapshot in the same contiguous [rotationDegrees] run requires
     * re-encoding from the current bitmap at a different JPEG quality.
     */
    private fun needsBitmapForLaterSnapshot(
        batch: List<PendingSnapshot>,
        currentIndex: Int,
        rotationDegrees: Int,
        jpegQuality: Int,
    ): Boolean {
        for (nextIndex in currentIndex + 1 until batch.size) {
            val next = batch[nextIndex]
            if (next.rotationDegrees != rotationDegrees) {
                return false
            }
            if (next.jpegQuality != jpegQuality) {
                return true
            }
        }
        return false
    }

    /** Fails and clears all queued snapshot requests with [error]. */
    @WorkerThread
    internal fun failAllPendingSnapshots(error: Throwable) {
        val failed = pendingSnapshots.toList()
        pendingSnapshots.clear()
        failed.forEach { it.completer.setException(error) }
    }

    /**
     * Fails any pending snapshot requests and releases [inputBridge] and [outputBridge]. The
     * downstream outputs stay registered.
     */
    @WorkerThread
    internal fun releaseBridges() {
        failAllPendingSnapshots(Exception("Failed to snapshot: OpenGLRenderer is released."))
        registeredCamSurface = null
        currentOutputRouting = OutputRoutingTarget.NONE
        outputBridge.release()
        inputBridge.release()
    }

    private class PendingSnapshot(
        @IntRange(from = 0, to = 100) val jpegQuality: Int,
        @IntRange(from = 0, to = 359) val rotationDegrees: Int,
        val completer: CallbackToFutureAdapter.Completer<Void>,
    )

    internal companion object {
        private const val TAG = "LlbRenderPipeline"
        internal val DEFAULT_JPEG_WRITER: (Surface, ByteArray) -> Boolean =
            ImageProcessingUtil::writeJpegBytesToSurface
    }
}
