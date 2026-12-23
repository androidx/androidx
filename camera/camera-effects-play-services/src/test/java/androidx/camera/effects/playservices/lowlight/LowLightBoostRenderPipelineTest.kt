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

import android.graphics.BitmapFactory
import android.graphics.ImageFormat
import android.graphics.SurfaceTexture
import android.opengl.Matrix
import android.os.DeadObjectException
import android.os.Handler
import android.os.Looper
import android.os.Parcel
import android.util.Size
import android.view.Surface
import androidx.camera.core.CameraEffect
import androidx.camera.core.impl.utils.MatrixExt
import androidx.concurrent.futures.CallbackToFutureAdapter
import com.google.common.truth.Truth.assertThat
import com.google.common.util.concurrent.ListenableFuture
import java.util.concurrent.ExecutionException
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Config.TARGET_SDK])
class LowLightBoostRenderPipelineTest {

    private val handler = Handler(Looper.getMainLooper())
    private val renderers = mutableListOf<FakeGlRenderer>()
    private val surfaceTextures = mutableListOf<SurfaceTexture>()
    private val surfaces = mutableListOf<Surface>()
    private val bridgeTextures = mutableListOf<SurfaceTexture>()
    private var bridgeFrameCount = 0

    private val writtenJpegs = mutableListOf<Pair<Surface, ByteArray>>()
    private var jpegWriteSuccess = true

    private val pipeline =
        LowLightBoostRenderPipeline(
            glHandler = handler,
            rendererFactory = { FakeGlRenderer(renderers.size + 1).also { renderers.add(it) } },
            onInputFrameAvailable = { _, _ -> },
            onOutputFrameAvailable = { _, _ -> },
            jpegWriter = { surface, bytes ->
                writtenJpegs.add(surface to bytes)
                jpegWriteSuccess
            },
        )

    @After
    fun tearDown() {
        pipeline.releaseBridges()
        surfaces.forEach { it.release() }
        surfaceTextures.forEach { it.release() }
    }

    @Test
    fun bridge_reusesResourcesForSameResolution() {
        // Arrange.
        val bridge = createBridge()
        bridge.ensureInitialized(Size(1920, 1080))
        val surface = bridge.inputSurface

        // Act.
        val recreated = bridge.ensureInitialized(Size(1920, 1080))

        // Assert.
        assertThat(recreated).isFalse()
        assertThat(bridge.inputSurface).isSameInstanceAs(surface)
        assertThat(renderers).hasSize(1)
        bridge.release()
    }

    @Test
    fun bridge_recreatesResourcesWhenResolutionChanges() {
        // Arrange.
        val bridge = createBridge()
        bridge.ensureInitialized(Size(1920, 1080))
        val output = createSurface()
        bridge.registerOutputSurface(output)

        // Act.
        val recreated = bridge.ensureInitialized(Size(1600, 1200))

        // Assert: the old renderer is released and the output must be registered again.
        assertThat(recreated).isTrue()
        assertThat(renderers[0].isReleased).isTrue()
        assertThat(bridge.glRenderer).isSameInstanceAs(renderers[1])
        assertThat(bridge.isOutputRegistered(output)).isFalse()
        bridge.release()
        assertThat(renderers[1].isReleased).isTrue()
        assertThat(bridge.isValid()).isFalse()
    }

    @Test
    fun bridge_registersOutputOnce() {
        // Arrange.
        val bridge = createBridge()
        bridge.ensureInitialized(Size(1920, 1080))
        val output = createSurface()

        // Act.
        bridge.registerOutputSurface(output)
        bridge.registerOutputSurface(output)
        bridge.unregisterOutputSurface(output)

        // Assert.
        assertThat(renderers[0].registerCallCount).isEqualTo(1)
        assertThat(bridge.isOutputRegistered(output)).isFalse()
        assertThat(renderers[0].registeredSurfaces).isEmpty()
        bridge.release()
    }

    @Test
    fun bridge_recreation_canKeepDrainingOldSurface() {
        // Arrange.
        val bridge = createBridge()
        bridge.ensureInitialized(Size(1920, 1080))
        val oldSurface = requireNotNull(bridge.inputSurface)
        val oldTexture = bridgeTextures.last()
        val output = createSurface()
        bridge.registerOutputSurface(output)
        var detached: OpenGlBridge.DetachedResources? = null

        // Act: keep the old surface, e.g. while the camera may still produce frames into it.
        bridge.ensureInitialized(
            Size(1600, 1200),
            onResourcesDetached = {
                detached = it
                it.drainUntilReleased()
            },
        )
        deliverFrame(oldTexture)

        // Assert: the old renderer keeps draining frames without outputs, and doesn't deliver
        // them to the bridge, until the old resources are released.
        val oldResources = requireNotNull(detached)
        assertThat(renderers[0].isReleased).isFalse()
        assertThat(renderers[0].registeredSurfaces).isEmpty()
        assertThat(oldResources.drainedFrameCount).isEqualTo(1)
        assertThat(bridgeFrameCount).isEqualTo(0)
        assertThat(oldSurface.isValid).isTrue()
        assertThat(oldResources.surface).isSameInstanceAs(oldSurface)
        assertThat(bridge.inputSurface).isNotSameInstanceAs(oldSurface)
        oldResources.release()
        deliverFrame(oldTexture)
        assertThat(renderers[0].isReleased).isTrue()
        assertThat(oldResources.drainedFrameCount).isEqualTo(1)
        assertThat(oldSurface.isValid).isFalse()
        assertThat(oldResources.surface).isNull()
        bridge.release()
    }

    @Test
    fun bridge_framesQueuedBeforeDrainStarts_areConsumedAndDrainingContinues() {
        // Arrange: frames of the old texture are queued but not handled yet.
        val bridge = createBridge()
        bridge.ensureInitialized(Size(1920, 1080))
        val oldTexture = bridgeTextures.last()
        repeat(3) { postFrame(oldTexture) }
        var detached: OpenGlBridge.DetachedResources? = null
        bridge.ensureInitialized(
            Size(1600, 1200),
            onResourcesDetached = {
                detached = it
                it.drainUntilReleased()
            },
        )
        val oldResources = requireNotNull(detached)

        // Act: the queued frames are handled, then another frame arrives.
        shadowOf(Looper.getMainLooper()).idle()
        val countAfterQueuedFrames = oldResources.drainedFrameCount
        deliverFrame(oldTexture)

        // Assert: the queued frames are consumed by the draining resources, not delivered to the
        // bridge, and draining continues.
        assertThat(countAfterQueuedFrames).isEqualTo(3)
        assertThat(oldResources.drainedFrameCount).isEqualTo(4)
        assertThat(bridgeFrameCount).isEqualTo(0)
        oldResources.release()
        bridge.release()
    }

    @Test
    fun bridge_frameArrivingBetweenDetachAndDrain_isConsumed() {
        // Arrange.
        val bridge = createBridge()
        bridge.ensureInitialized(Size(1920, 1080))
        val oldTexture = bridgeTextures.last()
        val detached = bridge.detachResources()

        // Act: a frame arrives before draining starts, and is handled after it started.
        postFrame(oldTexture)
        detached.drainUntilReleased()
        shadowOf(Looper.getMainLooper()).idle()

        // Assert.
        assertThat(detached.drainedFrameCount).isEqualTo(1)
        assertThat(bridgeFrameCount).isEqualTo(0)
        detached.release()
        bridge.release()
    }

    @Test
    fun bridge_framesOfDetachedTexture_areNotDelivered() {
        // Arrange.
        val bridge = createBridge()
        bridge.ensureInitialized(Size(1920, 1080))
        val oldTexture = bridgeTextures.last()
        var detached: OpenGlBridge.DetachedResources? = null
        bridge.ensureInitialized(Size(1600, 1200), onResourcesDetached = { detached = it })
        val newTexture = bridgeTextures.last()

        // Act.
        deliverFrame(oldTexture)
        val countAfterOldFrame = bridgeFrameCount
        deliverFrame(newTexture)

        // Assert: only frames of the current texture are delivered, and detached resources that
        // aren't draining don't consume frames.
        assertThat(countAfterOldFrame).isEqualTo(0)
        assertThat(bridgeFrameCount).isEqualTo(1)
        assertThat(requireNotNull(detached).drainedFrameCount).isEqualTo(0)
        requireNotNull(detached).release()
        bridge.release()
    }

    @Test
    fun bridge_render_returnsFalseWhenRendererThrows() {
        // Arrange.
        val bridge = createBridge()
        bridge.ensureInitialized(Size(1920, 1080))
        val output = createSurface()
        val failingOutput = createSurface()
        renderers[0].failRenderSurfaces.add(failingOutput)

        try {
            // Act & Assert.
            assertThat(bridge.render(TIMESTAMP_NS, IDENTITY, output)).isTrue()
            assertThat(bridge.render(TIMESTAMP_NS, IDENTITY, failingOutput)).isFalse()
        } finally {
            bridge.release()
        }
    }

    @Test
    fun ensureInputGlInitialized_withForceNewInput_replacesSurfaceAndRebindsCameraSurface() {
        // Arrange.
        val resolution = Size(1920, 1080)
        pipeline.ensureInputGlInitialized(resolution)
        val oldRenderer = inputRenderer()
        val oldSurface = requireNotNull(pipeline.inputBridge.inputSurface)
        val camSurface = createSurface()
        pipeline.bindSessionCameraSurfaceToInputBridge(camSurface)
        var detached: OpenGlBridge.DetachedResources? = null

        // Act: same resolution, so only forceNewInput recreates the resources.
        pipeline.ensureInputGlInitialized(
            resolution,
            activeCamSurface = camSurface,
            forceNewInput = true,
            onOldResourcesDetached = {
                detached = it
                it.drainUntilReleased()
            },
        )

        // Assert: a new surface is created, the old one is handed over, and the camera surface
        // is registered on the new renderer only.
        val newSurface = requireNotNull(pipeline.inputBridge.inputSurface)
        assertThat(newSurface).isNotSameInstanceAs(oldSurface)
        assertThat(oldRenderer.isReleased).isFalse()
        assertThat(oldRenderer.registeredSurfaces).isEmpty()
        assertThat(detached?.surface).isSameInstanceAs(oldSurface)
        assertThat(oldSurface.isValid).isTrue()
        assertThat(inputRenderer()).isNotSameInstanceAs(oldRenderer)
        assertThat(inputRenderer().registeredSurfaces).containsExactly(camSurface)
        assertThat(pipeline.isSessionCameraSurfaceBound(camSurface)).isTrue()
        requireNotNull(detached).release()
        assertThat(oldRenderer.isReleased).isTrue()
        assertThat(oldSurface.isValid).isFalse()
    }

    @Test
    fun bridgeInitFailure_leavesNoInputSurface() {
        // Arrange: a renderer that fails to initialize, e.g. when EGL is unavailable.
        val failingRenderer = FakeGlRenderer(failInit = true)
        val bridge =
            OpenGlBridge(
                name = "TestBridge",
                glHandler = handler,
                recreateOnResolutionChange = true,
                surfaceFactory = { Surface(it) },
                rendererFactory = { failingRenderer },
                onFrameAvailable = { _, _ -> },
            )

        // Act.
        val recreated = bridge.ensureInitialized(Size(1920, 1080))

        // Assert: no input surface is created, so it is never connected to the camera.
        assertThat(recreated).isFalse()
        assertThat(bridge.inputSurface).isNull()
        assertThat(bridge.isValid()).isFalse()
        assertThat(bridge.glRenderer).isNull()
        assertThat(failingRenderer.isReleased).isTrue()
    }

    @Test
    fun passthroughFrame_rendersThroughInputBridge() {
        // Arrange.
        val output = registerOutput()

        // Act.
        pipeline.renderPassthroughFrameToOutputs(TIMESTAMP_NS, IDENTITY)

        // Assert.
        assertThat(inputRenderer().renderedSurfaces).containsExactly(output)
        assertThat(inputRenderer().registeredSurfaces).containsExactly(output)
        assertThat(outputRenderer().registeredSurfaces).isEmpty()
    }

    @Test
    fun boostedFrame_movesOutputToOutputBridge() {
        // Arrange.
        val output = registerOutput()
        pipeline.renderPassthroughFrameToOutputs(TIMESTAMP_NS, IDENTITY)

        // Act.
        pipeline.renderBoostedFrameToOutputs(TIMESTAMP_NS, IDENTITY)

        // Assert: the output is registered on exactly one renderer.
        assertThat(outputRenderer().renderedSurfaces).containsExactly(output)
        assertThat(outputRenderer().registeredSurfaces).containsExactly(output)
        assertThat(inputRenderer().registeredSurfaces).isEmpty()
    }

    @Test
    fun unregisterOutput_removesItFromBothBridges() {
        // Arrange.
        val surfaceOutput = FakeSurfaceOutput(createSurface())
        val output = registerOutput(surfaceOutput)
        pipeline.renderBoostedFrameToOutputs(TIMESTAMP_NS, IDENTITY)

        // Act.
        val removed = pipeline.unregisterOutputSurface(surfaceOutput)

        // Assert.
        assertThat(removed).isSameInstanceAs(output)
        assertThat(pipeline.isOutputSurfacesEmpty()).isTrue()
        assertThat(outputRenderer().registeredSurfaces).isEmpty()
        assertThat(inputRenderer().registeredSurfaces).isEmpty()
    }

    @Test
    fun sameOutputReRegistered_replacesPreviousSurface() {
        // Arrange.
        val sharedOutput = FakeSurfaceOutput(createSurface())
        registerOutput(sharedOutput)
        pipeline.renderPassthroughFrameToOutputs(TIMESTAMP_NS, IDENTITY)
        val replacementSurface = createSurface()

        // Act: re-registering the same SurfaceOutput instance with a new Surface replaces the old
        // Surface and resets routing so the replacement is registered on the next frame.
        assertThat(pipeline.registerOutputSurface(sharedOutput, replacementSurface)).isTrue()
        pipeline.renderPassthroughFrameToOutputs(TIMESTAMP_NS, IDENTITY)

        // Assert.
        assertThat(inputRenderer().registeredSurfaces).containsExactly(replacementSurface)
        assertThat(pipeline.isOutputSurfacesEmpty()).isFalse()
        assertThat(pipeline.unregisterOutputSurface(sharedOutput))
            .isSameInstanceAs(replacementSurface)
        assertThat(pipeline.isOutputSurfacesEmpty()).isTrue()
    }

    @Test
    fun twoPreviewsCoexist_andSharedSurfaceReplacesWithoutRemovingOnOldClose() {
        // Case A: two Preview outputs under StreamSharing share targets=PREVIEW with distinct
        // Surfaces; both stay registered and receive frames independently.
        val firstPreviewSurface = createSurface()
        val firstPreviewOutput =
            FakeSurfaceOutput(firstPreviewSurface, targets = CameraEffect.PREVIEW)
        registerOutput(firstPreviewOutput)
        val secondPreviewSurface = createSurface()
        val secondPreviewOutput =
            FakeSurfaceOutput(secondPreviewSurface, targets = CameraEffect.PREVIEW)
        assertThat(pipeline.registerOutputSurface(secondPreviewOutput, secondPreviewSurface))
            .isTrue()
        pipeline.renderPassthroughFrameToOutputs(TIMESTAMP_NS, IDENTITY)

        assertThat(inputRenderer().registeredSurfaces)
            .containsExactly(firstPreviewSurface, secondPreviewSurface)
        assertThat(inputRenderer().renderedSurfaces)
            .containsExactly(firstPreviewSurface, secondPreviewSurface)
            .inOrder()
        assertThat(pipeline.unregisterOutputSurface(firstPreviewOutput))
            .isSameInstanceAs(firstPreviewSurface)
        assertThat(inputRenderer().registeredSurfaces).containsExactly(secondPreviewSurface)

        // Case B: a new output shares the same Surface (e.g. Recorder reusing codec input Surface)
        // before the old output closes; the Surface stays registered and renders once per frame.
        val replacementSameSurfaceOutput =
            FakeSurfaceOutput(secondPreviewSurface, targets = CameraEffect.VIDEO_CAPTURE)
        assertThat(
                pipeline.registerOutputSurface(replacementSameSurfaceOutput, secondPreviewSurface)
            )
            .isTrue()
        inputRenderer().renderedSurfaces.clear()
        pipeline.renderPassthroughFrameToOutputs(TIMESTAMP_NS, IDENTITY)

        assertThat(inputRenderer().registeredSurfaces).containsExactly(secondPreviewSurface)
        assertThat(inputRenderer().renderedSurfaces).containsExactly(secondPreviewSurface)
        assertThat(pipeline.unregisterOutputSurface(secondPreviewOutput)).isNull()
        assertThat(pipeline.unregisterOutputSurface(replacementSameSurfaceOutput))
            .isSameInstanceAs(secondPreviewSurface)
        assertThat(pipeline.isOutputSurfacesEmpty()).isTrue()
    }

    @Test
    fun multiplePrivateOutputs_coexistSwitchBridgesAndIsolateFailures() {
        // Arrange: Preview + VideoCapture PRIVATE outputs.
        val previewOutput = FakeSurfaceOutput(createSurface())
        val previewSurface = registerOutput(previewOutput)
        val videoOutput = FakeSurfaceOutput(createSurface(), targets = CameraEffect.VIDEO_CAPTURE)
        val videoSurface = registerOutput(videoOutput)
        val failingTransformSurface = createSurface()
        val failingTransformOutput =
            FakeSurfaceOutput(
                failingTransformSurface,
                targets = CameraEffect.PREVIEW or CameraEffect.VIDEO_CAPTURE,
                onUpdateTransformMatrix = { _, _ ->
                    throw IllegalStateException("updateTransformMatrix failed")
                },
            )

        // Act 1: passthrough frame renders to both outputs.
        pipeline.renderPassthroughFrameToOutputs(TIMESTAMP_NS, IDENTITY)
        assertThat(inputRenderer().registeredSurfaces).containsExactly(previewSurface, videoSurface)
        assertThat(inputRenderer().renderedSurfaces)
            .containsExactly(previewSurface, videoSurface)
            .inOrder()

        // Act 2: switch to boosted rendering; both move from inputBridge to outputBridge.
        pipeline.renderBoostedFrameToOutputs(TIMESTAMP_NS, IDENTITY)
        assertThat(inputRenderer().registeredSurfaces).isEmpty()
        assertThat(outputRenderer().registeredSurfaces)
            .containsExactly(previewSurface, videoSurface)
        assertThat(outputRenderer().renderedSurfaces)
            .containsExactly(previewSurface, videoSurface)
            .inOrder()

        // Act 3: one output fails in render() and another throws in updateTransformMatrix();
        // remaining outputs still receive frames.
        outputRenderer().failRenderSurfaces.add(previewSurface)
        registerOutput(failingTransformOutput)
        pipeline.renderBoostedFrameToOutputs(TIMESTAMP_NS, IDENTITY)
        assertThat(outputRenderer().renderedSurfaces)
            .containsExactly(previewSurface, videoSurface, videoSurface)
            .inOrder()
        outputRenderer().failRenderSurfaces.clear()
        pipeline.unregisterOutputSurface(failingTransformOutput)

        // Act 4: detaching boosted resources moves both outputs back to passthrough.
        val boostedRenderer = outputRenderer()
        val detached = pipeline.detachBoostedSessionResources(fallbackCamSurface = null)
        assertThat(pipeline.outputBridge.glRenderer).isNull()
        assertThat(boostedRenderer.isReleased).isFalse()
        assertThat(inputRenderer().registeredSurfaces).containsExactly(previewSurface, videoSurface)
        detached.release()
        assertThat(boostedRenderer.isReleased).isTrue()

        // Act 5: unregistering one output leaves the other active.
        assertThat(pipeline.unregisterOutputSurface(previewOutput)).isSameInstanceAs(previewSurface)
        assertThat(pipeline.isOutputSurfacesEmpty()).isFalse()
        assertThat(inputRenderer().registeredSurfaces).containsExactly(videoSurface)
    }

    @Test
    fun nonPrivateOutput_unsupportedFormatRejectedAndJpegRetainedOffGlRenderers() {
        // Arrange.
        pipeline.ensureInputGlInitialized(Size(1920, 1080))
        pipeline.ensureBoostedGlInitialized(Size(1920, 1080))
        val yuvOutput = FakeSurfaceOutput(createSurface(), format = ImageFormat.YUV_420_888)
        val jpegSurface = createSurface()
        val jpegOutput = FakeSurfaceOutput(jpegSurface, format = ImageFormat.JPEG)

        // Act & Assert: YUV is rejected, JPEG is accepted without registering on GL renderers.
        assertThat(pipeline.registerOutputSurface(yuvOutput, createSurface())).isFalse()
        assertThat(pipeline.isOutputSurfacesEmpty()).isTrue()

        assertThat(pipeline.registerOutputSurface(jpegOutput, jpegSurface)).isTrue()
        assertThat(pipeline.isOutputSurfacesEmpty()).isFalse()
        assertThat(inputRenderer().registeredSurfaces).isEmpty()
        assertThat(outputRenderer().registeredSurfaces).isEmpty()

        assertThat(pipeline.unregisterOutputSurface(jpegOutput)).isSameInstanceAs(jpegSurface)
        assertThat(pipeline.isOutputSurfacesEmpty()).isTrue()
    }

    @Test
    fun enqueueSnapshot_passthroughAndBoosted_rotatesFlipsCachesAndWritesJpeg() {
        // Arrange: register Preview + JPEG ImageCapture output with a non-identity transform.
        val previewSurface = registerOutput()
        val jpegSurface = createSurface()
        val baseJpegTransform =
            FloatArray(16).apply {
                Matrix.setIdentityM(this, 0)
                Matrix.translateM(this, 0, 0.25f, 0f, 0f)
            }
        val jpegOutput =
            FakeSurfaceOutput(
                jpegSurface,
                format = ImageFormat.JPEG,
                size = Size(1920, 1080),
                onUpdateTransformMatrix = { output, _ ->
                    System.arraycopy(baseJpegTransform, 0, output, 0, baseJpegTransform.size)
                },
            )
        assertThat(pipeline.registerOutputSurface(jpegOutput, jpegSurface)).isTrue()

        // Act 1: 90 deg @ q90 (twice, cached bitmap + jpegBytes), 90 deg @ q75 (reuses bitmap,
        // re-compresses JPEG), and 180 deg @ q80 (captures fresh 1920x1080 bitmap).
        val passthroughFuture1 = enqueueSnapshotFuture(jpegQuality = 90, rotationDegrees = 90)
        val passthroughFuture2 = enqueueSnapshotFuture(jpegQuality = 90, rotationDegrees = 90)
        val passthroughFuture3 = enqueueSnapshotFuture(jpegQuality = 75, rotationDegrees = 90)
        val passthroughFuture4 = enqueueSnapshotFuture(jpegQuality = 80, rotationDegrees = 180)
        pipeline.renderPassthroughFrameToOutputs(TIMESTAMP_NS, IDENTITY)

        // Assert 1: 2 GL snapshots captured, 4 JPEGs written, exact 90 and 180 transforms verified.
        passthroughFuture1.get()
        passthroughFuture2.get()
        passthroughFuture3.get()
        passthroughFuture4.get()
        assertThat(inputRenderer().renderedSurfaces).containsExactly(previewSurface)
        assertThat(inputRenderer().snapshotCalls).hasSize(2)
        assertThat(inputRenderer().snapshotCalls[0].first).isEqualTo(Size(1080, 1920))
        assertThat(inputRenderer().snapshotCalls[1].first).isEqualTo(Size(1920, 1080))
        val expected90Transform =
            baseJpegTransform.clone().apply {
                MatrixExt.preRotate(this, 90f, 0.5f, 0.5f)
                MatrixExt.preVerticalFlip(this, 0.5f)
            }
        val expected180Transform =
            baseJpegTransform.clone().apply {
                MatrixExt.preRotate(this, 180f, 0.5f, 0.5f)
                MatrixExt.preVerticalFlip(this, 0.5f)
            }
        assertThat(inputRenderer().snapshotCalls[0].second).isEqualTo(expected90Transform)
        assertThat(inputRenderer().snapshotCalls[1].second).isEqualTo(expected180Transform)
        assertThat(inputRenderer().snapshotBitmaps.all { it.isRecycled }).isTrue()
        assertThat(writtenJpegs).hasSize(4)
        assertThat(writtenJpegs[0].first).isSameInstanceAs(jpegSurface)
        val decoded90 =
            BitmapFactory.decodeByteArray(writtenJpegs[0].second, 0, writtenJpegs[0].second.size)
        assertThat(decoded90.width).isEqualTo(1080)
        assertThat(decoded90.height).isEqualTo(1920)
        decoded90.recycle()

        // Act 2: snapshot on boosted frame uses outputRenderer.
        val boostedFuture = enqueueSnapshotFuture(jpegQuality = 95, rotationDegrees = 0)
        pipeline.renderBoostedFrameToOutputs(TIMESTAMP_NS, IDENTITY)
        boostedFuture.get()
        assertThat(outputRenderer().snapshotCalls).hasSize(1)
        assertThat(outputRenderer().snapshotCalls[0].first).isEqualTo(Size(1920, 1080))
        assertThat(outputRenderer().snapshotBitmaps.all { it.isRecycled }).isTrue()
        assertThat(writtenJpegs).hasSize(5)
    }

    @Test
    fun enqueueSnapshot_jpegOnlyWithoutPrivateOutputs_completesOnFrame() {
        // Arrange: JPEG output only.
        pipeline.ensureInputGlInitialized(Size(1920, 1080))
        val jpegSurface = createSurface()
        val jpegOutput = FakeSurfaceOutput(jpegSurface, format = ImageFormat.JPEG)
        assertThat(pipeline.registerOutputSurface(jpegOutput, jpegSurface)).isTrue()

        // Act.
        val future = enqueueSnapshotFuture(jpegQuality = 85, rotationDegrees = 270)
        pipeline.renderPassthroughFrameToOutputs(TIMESTAMP_NS, IDENTITY)
        future.get()

        // Assert.
        assertThat(inputRenderer().renderedSurfaces).isEmpty()
        assertThat(inputRenderer().snapshotCalls).hasSize(1)
        assertThat(inputRenderer().snapshotCalls[0].first).isEqualTo(Size(1080, 1920))
        assertThat(writtenJpegs).hasSize(1)
    }

    @Test
    fun enqueueSnapshot_failureCases_failFuturesCleanly() {
        // Case 1: no JPEG Surface registered when frame arrives.
        registerOutput()
        val noJpegFuture = enqueueSnapshotFuture(jpegQuality = 90, rotationDegrees = 0)
        pipeline.renderPassthroughFrameToOutputs(TIMESTAMP_NS, IDENTITY)
        assertThrows(ExecutionException::class.java) { noJpegFuture.get() }

        // Case 2: JPEG Surface unregistered before frame arrives.
        val jpegSurface = createSurface()
        val jpegOutput = FakeSurfaceOutput(jpegSurface, format = ImageFormat.JPEG)
        assertThat(pipeline.registerOutputSurface(jpegOutput, jpegSurface)).isTrue()
        val unregisteredJpegFuture = enqueueSnapshotFuture(jpegQuality = 90, rotationDegrees = 0)
        pipeline.unregisterOutputSurface(jpegOutput)
        assertThrows(ExecutionException::class.java) { unregisteredJpegFuture.get() }

        // Case 3: renderer snapshot throws.
        assertThat(pipeline.registerOutputSurface(jpegOutput, jpegSurface)).isTrue()
        inputRenderer().failSnapshot = true
        val rendererFailFuture = enqueueSnapshotFuture(jpegQuality = 90, rotationDegrees = 0)
        pipeline.renderPassthroughFrameToOutputs(TIMESTAMP_NS, IDENTITY)
        assertThrows(ExecutionException::class.java) { rendererFailFuture.get() }
        inputRenderer().failSnapshot = false

        // Case 4: jpegWriter returns false, and the captured bitmap is still recycled.
        jpegWriteSuccess = false
        val writerFailFuture = enqueueSnapshotFuture(jpegQuality = 90, rotationDegrees = 0)
        pipeline.renderPassthroughFrameToOutputs(TIMESTAMP_NS, IDENTITY)
        assertThrows(ExecutionException::class.java) { writerFailFuture.get() }
        assertThat(inputRenderer().snapshotBitmaps.last().isRecycled).isTrue()
        jpegWriteSuccess = true

        // Case 5: registering a different JPEG SurfaceOutput fails pending snapshots.
        val replacedFuture = enqueueSnapshotFuture(jpegQuality = 90, rotationDegrees = 0)
        val otherJpegSurface = createSurface()
        val otherJpegOutput = FakeSurfaceOutput(otherJpegSurface, format = ImageFormat.JPEG)
        assertThat(pipeline.registerOutputSurface(otherJpegOutput, otherJpegSurface)).isTrue()
        val replacedError = assertThrows(ExecutionException::class.java) { replacedFuture.get() }
        assertThat(replacedError.cause).hasMessageThat().contains("JPEG Surface replaced")

        // Case 6: releaseBridges fails pending snapshot.
        val releaseFailFuture = enqueueSnapshotFuture(jpegQuality = 90, rotationDegrees = 0)
        pipeline.releaseBridges()
        assertThrows(ExecutionException::class.java) { releaseFailFuture.get() }
    }

    @Test
    fun enqueueSnapshot_reentrantCompletionListener_handlesUnregisterAndNewSnapshot() {
        // Case A: a synchronous completion listener unregisters the JPEG output while a second
        // snapshot was already in the detached batch; both detached requests complete after
        // encoding, and any new request queued inside the listener fails without the JPEG surface.
        registerOutput()
        val jpegSurface = createSurface()
        val jpegOutput = FakeSurfaceOutput(jpegSurface, format = ImageFormat.JPEG)
        assertThat(pipeline.registerOutputSurface(jpegOutput, jpegSurface)).isTrue()

        val first = enqueueSnapshotFuture(jpegQuality = 90, rotationDegrees = 0)
        val second = enqueueSnapshotFuture(jpegQuality = 90, rotationDegrees = 0)
        lateinit var followUpAfterUnregister: ListenableFuture<Void>
        first.addListener(
            {
                assertThat(writtenJpegs).hasSize(2)
                pipeline.unregisterOutputSurface(jpegOutput)
                followUpAfterUnregister =
                    enqueueSnapshotFuture(jpegQuality = 90, rotationDegrees = 0)
            },
            Runnable::run,
        )

        pipeline.renderPassthroughFrameToOutputs(TIMESTAMP_NS, IDENTITY)
        first.get()
        second.get()
        pipeline.renderPassthroughFrameToOutputs(TIMESTAMP_NS, IDENTITY)
        assertThrows(ExecutionException::class.java) { followUpAfterUnregister.get() }

        // Case B: a synchronous completion listener enqueues a new snapshot; it is deferred until
        // the next rendered frame rather than running in the current frame's loop.
        assertThat(pipeline.registerOutputSurface(jpegOutput, jpegSurface)).isTrue()
        val batchFirst = enqueueSnapshotFuture(jpegQuality = 90, rotationDegrees = 0)
        val batchSecond = enqueueSnapshotFuture(jpegQuality = 90, rotationDegrees = 0)
        lateinit var deferredThird: ListenableFuture<Void>
        batchFirst.addListener(
            { deferredThird = enqueueSnapshotFuture(jpegQuality = 80, rotationDegrees = 0) },
            Runnable::run,
        )

        val snapshotsBefore = inputRenderer().snapshotCalls.size
        pipeline.renderPassthroughFrameToOutputs(TIMESTAMP_NS, IDENTITY)
        batchFirst.get()
        batchSecond.get()
        assertThat(inputRenderer().snapshotCalls.size).isEqualTo(snapshotsBefore + 1)
        assertThat(deferredThird.isDone).isFalse()

        pipeline.renderPassthroughFrameToOutputs(TIMESTAMP_NS, IDENTITY)
        deferredThird.get()
        assertThat(inputRenderer().snapshotCalls.size).isEqualTo(snapshotsBefore + 2)
    }

    @Test
    fun enqueueSnapshot_recyclesBitmapEarlyBeforeWritingJpeg() {
        val localRenderers = mutableListOf<FakeGlRenderer>()
        val recycledAtWrite = mutableListOf<Boolean>()
        val writtenBytes = mutableListOf<ByteArray>()
        var localWriteSuccess = true
        val localPipeline =
            LowLightBoostRenderPipeline(
                glHandler = handler,
                rendererFactory = {
                    FakeGlRenderer(localRenderers.size + 1).also { localRenderers.add(it) }
                },
                onInputFrameAvailable = { _, _ -> },
                onOutputFrameAvailable = { _, _ -> },
                jpegWriter = { _, bytes ->
                    recycledAtWrite.add(localRenderers.single().snapshotBitmaps.last().isRecycled)
                    writtenBytes.add(bytes)
                    localWriteSuccess
                },
            )
        try {
            localPipeline.ensureInputGlInitialized(Size(1920, 1080))
            val jpegSurface = createSurface()
            val jpegOutput = FakeSurfaceOutput(jpegSurface, format = ImageFormat.JPEG)
            assertThat(localPipeline.registerOutputSurface(jpegOutput, jpegSurface)).isTrue()
            val renderer = localRenderers.single()

            fun runBatch(specs: List<Pair<Int, Int>>): List<ListenableFuture<Void>> {
                val futures = specs.map { (quality, rotation) ->
                    CallbackToFutureAdapter.getFuture { completer ->
                        localPipeline.enqueueSnapshot(quality, rotation, completer)
                        "test-early-recycle"
                    }
                }
                localPipeline.renderPassthroughFrameToOutputs(TIMESTAMP_NS, IDENTITY)
                return futures
            }

            // 1) Single snapshot: bitmap is recycled before jpegWriter runs.
            runBatch(listOf(95 to 0)).forEach { it.get() }
            assertThat(renderer.snapshotCalls).hasSize(1)
            assertThat(recycledAtWrite).containsExactly(true)

            // 2) Identical-quality pair: bitmap is recycled before the first write and cached JPEG
            //    bytes are reused for the second write without capturing a second bitmap.
            recycledAtWrite.clear()
            writtenBytes.clear()
            runBatch(listOf(95 to 0, 95 to 0)).forEach { it.get() }
            assertThat(renderer.snapshotCalls).hasSize(2)
            assertThat(recycledAtWrite).containsExactly(true, true).inOrder()
            assertThat(writtenBytes[1]).isSameInstanceAs(writtenBytes[0])

            // 3) Quality change followed by identical trailing quality: bitmap is retained for the
            //    quality change, then recycled before the second write and cached JPEG reused.
            recycledAtWrite.clear()
            writtenBytes.clear()
            runBatch(listOf(95 to 0, 80 to 0, 80 to 0)).forEach { it.get() }
            assertThat(renderer.snapshotCalls).hasSize(3)
            assertThat(recycledAtWrite).containsExactly(false, true, true).inOrder()
            assertThat(writtenBytes[2]).isSameInstanceAs(writtenBytes[1])

            // 4) Mixed burst across same-quality, non-adjacent quality flip-back, and rotation
            //    boundaries: each rotation run retains its bitmap until its final distinct-quality
            //    encode, then recycles before writing.
            recycledAtWrite.clear()
            writtenBytes.clear()
            runBatch(listOf(95 to 0, 95 to 0, 80 to 0, 95 to 0, 95 to 90, 95 to 0, 95 to 0))
                .forEach { it.get() }
            assertThat(renderer.snapshotCalls).hasSize(6)
            assertThat(recycledAtWrite)
                .containsExactly(false, false, false, true, true, true, true)
                .inOrder()
            assertThat(writtenBytes[1]).isSameInstanceAs(writtenBytes[0])
            assertThat(writtenBytes[6]).isSameInstanceAs(writtenBytes[5])

            // 5) Write failure mid-run while bitmap is retained for a later quality change:
            //    finally still recycles the retained bitmap cleanly and fails remaining futures.
            recycledAtWrite.clear()
            localWriteSuccess = false
            val failFutures = runBatch(listOf(95 to 0, 80 to 0))
            failFutures.forEach { future ->
                assertThrows(ExecutionException::class.java) { future.get() }
            }
            assertThat(recycledAtWrite).containsExactly(false)
            assertThat(renderer.snapshotBitmaps.all { it.isRecycled }).isTrue()
        } finally {
            localPipeline.releaseBridges()
        }
    }

    private fun enqueueSnapshotFuture(
        jpegQuality: Int,
        rotationDegrees: Int,
    ): ListenableFuture<Void> = CallbackToFutureAdapter.getFuture { completer ->
        pipeline.enqueueSnapshot(jpegQuality, rotationDegrees, completer)
        "test-snapshot"
    }

    @Test
    fun detachBoostedSessionResources_movesOutputToPassthroughBeforeDetaching() {
        // Arrange.
        val output = registerOutput()
        pipeline.renderBoostedFrameToOutputs(TIMESTAMP_NS, IDENTITY)
        val boostedRenderer = outputRenderer()
        val targetSurface = requireNotNull(pipeline.outputBridge.inputSurface)

        // Act.
        val detached = pipeline.detachBoostedSessionResources(fallbackCamSurface = null)

        // Assert: the output leaves the boosted renderer before the renderer is released.
        assertThat(boostedRenderer.registeredSurfaces).isEmpty()
        assertThat(boostedRenderer.isReleased).isFalse()
        assertThat(inputRenderer().registeredSurfaces).containsExactly(output)
        assertThat(targetSurface.isTerminated).isTrue()
        detached.release()
        assertThat(boostedRenderer.isReleased).isTrue()
    }

    @Test
    fun ensureBoostedGlInitialized_withForceNewIntermediate_replacesTargetSurface() {
        // Arrange.
        pipeline.ensureBoostedGlInitialized(Size(1600, 1200))
        val oldRenderer = outputRenderer()
        val oldTargetSurface = requireNotNull(pipeline.outputBridge.inputSurface)

        // Act.
        pipeline.ensureBoostedGlInitialized(Size(1600, 1200), forceNewIntermediate = true)

        // Assert.
        val newTargetSurface = requireNotNull(pipeline.outputBridge.inputSurface)
        assertThat(oldRenderer.isReleased).isTrue()
        assertThat(oldTargetSurface.isTerminated).isTrue()
        assertThat(newTargetSurface).isNotSameInstanceAs(oldTargetSurface)
        assertThat(newTargetSurface.isTerminated).isFalse()
        assertThat(newTargetSurface.isUnusedForSession).isTrue()
    }

    @Test
    fun ensureBoostedGlInitialized_returnsWhetherTargetSurfaceIsUsable() {
        // Arrange.
        val failingPipeline =
            LowLightBoostRenderPipeline(
                glHandler = handler,
                rendererFactory = { FakeGlRenderer(failInit = true) },
                onInputFrameAvailable = { _, _ -> },
                onOutputFrameAvailable = { _, _ -> },
            )

        // Act & Assert.
        assertThat(pipeline.ensureBoostedGlInitialized(Size(1920, 1080))).isTrue()
        assertThat(failingPipeline.ensureBoostedGlInitialized(Size(1920, 1080))).isFalse()
        assertThat(failingPipeline.outputBridge.inputSurface).isNull()
    }

    @Test
    fun sessionTargetSurface_canBeParceledOnlyOnce() {
        // Arrange.
        val targetSurface = SessionTargetSurface(createSurfaceTexture())
        val parcel = Parcel.obtain()
        try {
            // Act & Assert.
            targetSurface.writeToParcel(parcel, 0)
            assertThat(targetSurface.isUnusedForSession).isFalse()
            assertThrows(DeadObjectException::class.java) {
                targetSurface.writeToParcel(parcel, 0)
            }
        } finally {
            parcel.recycle()
            targetSurface.release()
        }
    }

    @Test
    fun terminatedSessionTargetSurface_cannotBeParceled() {
        // Arrange.
        val targetSurface = SessionTargetSurface(createSurfaceTexture())
        targetSurface.markTerminated()
        val parcel = Parcel.obtain()
        try {
            // Act & Assert.
            assertThrows(DeadObjectException::class.java) {
                targetSurface.writeToParcel(parcel, 0)
            }
        } finally {
            parcel.recycle()
            targetSurface.release()
        }
    }

    @Test
    fun releasedSessionTargetSurface_cannotBeParceled() {
        // Arrange: a released surface that isn't marked as terminated.
        val targetSurface = SessionTargetSurface(createSurfaceTexture())
        targetSurface.release()
        val parcel = Parcel.obtain()
        try {
            // Act & Assert.
            assertThat(targetSurface.isTerminated).isFalse()
            assertThrows(DeadObjectException::class.java) {
                targetSurface.writeToParcel(parcel, 0)
            }
        } finally {
            parcel.recycle()
        }
    }

    private fun createBridge(): OpenGlBridge<Surface> =
        OpenGlBridge(
            name = "TestBridge",
            glHandler = handler,
            recreateOnResolutionChange = true,
            surfaceFactory = { texture ->
                bridgeTextures.add(texture)
                Surface(texture)
            },
            rendererFactory = { FakeGlRenderer(renderers.size + 1).also { renderers.add(it) } },
            onFrameAvailable = { _, _ -> bridgeFrameCount++ },
        )

    /**
     * Queues a frame of [texture] like a producer does. In Robolectric's legacy graphics mode,
     * posting a canvas of a [Surface] reports a new frame of its [SurfaceTexture].
     */
    private fun postFrame(texture: SurfaceTexture) {
        val producer = Surface(texture)
        try {
            producer.unlockCanvasAndPost(producer.lockCanvas(null))
        } finally {
            producer.release()
        }
    }

    /** Queues a frame of [texture] and handles it. */
    private fun deliverFrame(texture: SurfaceTexture) {
        postFrame(texture)
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** Initializes both bridges and registers an output. */
    private fun registerOutput(
        surfaceOutput: FakeSurfaceOutput = FakeSurfaceOutput(createSurface())
    ): Surface {
        pipeline.ensureInputGlInitialized(Size(1920, 1080))
        pipeline.ensureBoostedGlInitialized(Size(1920, 1080))
        val surface = surfaceOutput.getSurface(Runnable::run) {}
        assertThat(pipeline.registerOutputSurface(surfaceOutput, surface)).isTrue()
        return surface
    }

    private fun inputRenderer(): FakeGlRenderer = pipeline.inputBridge.glRenderer as FakeGlRenderer

    private fun outputRenderer(): FakeGlRenderer =
        pipeline.outputBridge.glRenderer as FakeGlRenderer

    private fun createSurfaceTexture(): SurfaceTexture =
        SurfaceTexture(surfaceTextures.size + 100).also { surfaceTextures.add(it) }

    private fun createSurface(): Surface = Surface(createSurfaceTexture()).also { surfaces.add(it) }

    private companion object {
        private const val TIMESTAMP_NS = 1_000L
        private val IDENTITY = FloatArray(16).apply { Matrix.setIdentityM(this, 0) }
    }
}
