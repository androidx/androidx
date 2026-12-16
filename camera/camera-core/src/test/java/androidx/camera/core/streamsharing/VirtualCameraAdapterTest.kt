/*
 * Copyright 2023 The Android Open Source Project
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

package androidx.camera.core.streamsharing

import android.graphics.ImageFormat
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.SurfaceTexture
import android.os.Looper.getMainLooper
import android.util.Size
import android.view.Surface
import androidx.camera.core.CameraEffect.IMAGE_CAPTURE
import androidx.camera.core.CameraEffect.PREVIEW
import androidx.camera.core.CameraEffect.VIDEO_CAPTURE
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY
import androidx.camera.core.ImageCapture.FLASH_MODE_AUTO
import androidx.camera.core.MirrorMode.MIRROR_MODE_OFF
import androidx.camera.core.MirrorMode.MIRROR_MODE_ON
import androidx.camera.core.Preview
import androidx.camera.core.UseCase
import androidx.camera.core.impl.CameraControlInternal
import androidx.camera.core.impl.CaptureConfig
import androidx.camera.core.impl.DeferrableSurface
import androidx.camera.core.impl.ImageFormatConstants.INTERNAL_DEFINED_IMAGE_FORMAT_PRIVATE
import androidx.camera.core.impl.ImageOutputConfig.OPTION_CUSTOM_ORDERED_RESOLUTIONS
import androidx.camera.core.impl.ImageOutputConfig.ROTATION_NOT_SPECIFIED
import androidx.camera.core.impl.MutableOptionsBundle
import androidx.camera.core.impl.SessionConfig
import androidx.camera.core.impl.SessionConfig.defaultEmptySessionConfig
import androidx.camera.core.impl.StreamSpec
import androidx.camera.core.impl.UseCaseConfig.OPTION_EFFECT_RESOLUTION_VALIDATOR
import androidx.camera.core.impl.utils.executor.CameraXExecutors.directExecutor
import androidx.camera.core.impl.utils.futures.Futures
import androidx.camera.core.processing.SurfaceEdge
import androidx.camera.testing.fakes.FakeCamera
import androidx.camera.testing.impl.FakeCameraCapturePipeline
import androidx.camera.testing.impl.FakeCameraCapturePipeline.InvocationType.POST_CAPTURE
import androidx.camera.testing.impl.FakeCameraCapturePipeline.InvocationType.PRE_CAPTURE
import androidx.camera.testing.impl.fakes.FakeDeferrableSurface
import androidx.camera.testing.impl.fakes.FakeUseCaseConfig
import androidx.camera.testing.impl.fakes.FakeUseCaseConfigFactory
import androidx.camera.video.Recorder
import androidx.camera.video.VideoCapture
import androidx.core.util.Predicate
import com.google.common.truth.Truth.assertThat
import com.google.common.util.concurrent.ListenableFuture
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.internal.DoNotInstrument

/** Unit tests for [VirtualCameraAdapter]. */
@RunWith(RobolectricTestRunner::class)
@DoNotInstrument
@Config(sdk = [Config.ALL_SDKS])
class VirtualCameraAdapterTest {

    companion object {
        private const val CLOSED = true
        private const val OPEN = false
        private const val HAS_PROVIDER = true
        private const val NO_PROVIDER = false
        private val INPUT_SIZE = Size(800, 600)
        private val CROP_RECT = Rect(0, 0, 800, 600)

        // Arbitrary transform to test that the transform is propagated.
        private val SENSOR_TO_BUFFER = Matrix().apply { setRotate(90F) }
    }

    private var receivedSessionConfigError: SessionConfig.SessionError? = null
    // Created for each test, since some tests close its Surface.
    private val sessionConfigWithSurface =
        SessionConfig.Builder()
            .addSurface(FakeDeferrableSurface(INPUT_SIZE, ImageFormat.PRIVATE))
            .setErrorListener { _, error -> receivedSessionConfigError = error }
            .build()

    private val surfaceEdgesToClose = mutableListOf<SurfaceEdge>()
    private val deferrableSurfacesToClose = mutableListOf<DeferrableSurface>()
    private val parentCamera = FakeCamera()
    private val child1 = FakeUseCaseConfig.Builder().setTargetRotation(Surface.ROTATION_0).build()
    private val child2 = FakeUseCaseConfig.Builder().setMirrorMode(MIRROR_MODE_ON).build()

    private val childrenEdges =
        mapOf(
            Pair(child1 as UseCase, createSurfaceEdge()),
            Pair(child2 as UseCase, createSurfaceEdge()),
        )
    private val selectedChildSizes =
        mapOf<UseCase, Size>(child1 to INPUT_SIZE, child2 to INPUT_SIZE)
    private val useCaseConfigFactory = FakeUseCaseConfigFactory()
    private lateinit var adapter: VirtualCameraAdapter
    private var snapshotTriggered = false
    private var updateConfigAndOutputTriggered = false

    private enum class Event {
        PRE_CAPTURE,
        SNAPSHOT,
        POST_CAPTURE,
    }

    private val events = CopyOnWriteArrayList<Event>()

    @Before
    fun setUp() {
        deferrableSurfacesToClose.addAll(sessionConfigWithSurface.surfaces)
        adapter =
            VirtualCameraAdapter(
                parentCamera,
                null,
                setOf(child1, child2),
                useCaseConfigFactory,
                emptyMap(),
                object : StreamSharing.Control {
                    override fun jpegSnapshot(
                        jpegQuality: Int,
                        rotationDegrees: Int,
                    ): ListenableFuture<Void> {
                        snapshotTriggered = true
                        events.add(Event.SNAPSHOT)
                        return Futures.immediateFuture(null)
                    }

                    override fun updateConfigAndOutput() {
                        updateConfigAndOutputTriggered = true
                    }
                },
            )
    }

    @After
    fun tearDown() {
        for (surfaceEdge in surfaceEdgesToClose) {
            surfaceEdge.close()
        }
        for (surface in deferrableSurfacesToClose) {
            surface.close()
        }
    }

    @Test
    fun submitStillCaptureRequests_triggersSnapshot() {
        // Arrange.
        adapter.bindChildren()

        // Act: submit a still capture request from a child.
        val cameraControl = child1.camera!!.cameraControl as CameraControlInternal
        cameraControl.submitStillCaptureRequests(
            listOf(CaptureConfig.Builder().build()),
            CAPTURE_MODE_MINIMIZE_LATENCY,
            FLASH_MODE_AUTO,
        )
        shadowOf(getMainLooper()).idle()

        // The StreamSharing.Control is called to take a snapshot.
        assertThat(snapshotTriggered).isTrue()
    }

    @Test
    fun submitStillCaptureRequests_invokesPreAndPostCapturesInCorrectSequence() {
        // Arrange.
        adapter.bindChildren()

        val cameraControl = child1.camera!!.cameraControl as CameraControlInternal

        val fakeCameraCapturePipeline =
            cameraControl
                .getCameraCapturePipelineAsync(CAPTURE_MODE_MINIMIZE_LATENCY, FLASH_MODE_AUTO)
                .get(100, TimeUnit.MILLISECONDS) as FakeCameraCapturePipeline

        fakeCameraCapturePipeline.addInvocationListener(
            object : FakeCameraCapturePipeline.InvocationListener {
                override fun onInvoked(invocationType: FakeCameraCapturePipeline.InvocationType) {
                    when (invocationType) {
                        PRE_CAPTURE -> events.add(Event.PRE_CAPTURE)
                        POST_CAPTURE -> events.add(Event.POST_CAPTURE)
                    }
                }
            }
        )

        // Act: submit a still capture request from a child.

        cameraControl.submitStillCaptureRequests(
            listOf(CaptureConfig.Builder().build()),
            CAPTURE_MODE_MINIMIZE_LATENCY,
            FLASH_MODE_AUTO,
        )
        shadowOf(getMainLooper()).idle()

        assertThat(events).isEqualTo(listOf(Event.PRE_CAPTURE, Event.SNAPSHOT, Event.POST_CAPTURE))
    }

    @Test
    fun getImageCaptureSurface_returnsNonRepeatingSurface() {
        val imageCapture = ImageCapture.Builder().build()
        try {
            assertThat(getUseCaseSurface(imageCapture)).isNotNull()
        } finally {
            imageCapture.unbindFromCamera(parentCamera)
        }
    }

    @Test
    fun getChildSurface_returnsRepeatingSurface() {
        // Arrange.
        val surfaceTexture = SurfaceTexture(0)
        val surface = Surface(surfaceTexture)
        val preview =
            Preview.Builder().build().apply {
                this.setSurfaceProvider {
                    it.provideSurface(surface, directExecutor()) {
                        surfaceTexture.release()
                        surface.release()
                    }
                }
            }
        // Act & Assert.
        assertThat(getUseCaseSurface(preview)).isNotNull()
        // Cleanup.
        preview.unbindFromCamera(parentCamera)
        surfaceTexture.release()
        surface.release()
    }

    private fun getUseCaseSurface(useCase: UseCase): DeferrableSurface? {
        useCase.bindToCamera(
            parentCamera,
            null,
            null,
            useCase.getDefaultConfig(true, useCaseConfigFactory),
        )
        useCase.updateSuggestedStreamSpec(StreamSpec.builder(INPUT_SIZE).build(), null)
        return VirtualCameraAdapter.getChildSurface(useCase)
    }

    @Test
    fun setUseCaseActiveAndInactive_surfaceConnectsAndDisconnects() {
        // Arrange.
        adapter.bindChildren()
        adapter.setChildrenEdges(childrenEdges, selectedChildSizes, emptySet())
        child1.updateSessionConfigForTesting(sessionConfigWithSurface)
        // Assert: edge open by default.
        verifyEdge(child1, OPEN, NO_PROVIDER)
        // Set UseCase to active, verify it has provider.
        child1.notifyActiveForTesting()
        verifyEdge(child1, OPEN, HAS_PROVIDER)
        // Set UseCase to inactive, verify it's closed.
        child1.notifyInactiveForTesting()
        verifyEdge(child1, CLOSED, NO_PROVIDER)
        // Set UseCase to active, verify it becomes open again.
        child1.notifyActiveForTesting()
        verifyEdge(child1, OPEN, HAS_PROVIDER)
    }

    @Test
    fun resetWithClosedChildSurface_invokesErrorListener() {
        // Arrange.
        adapter.bindChildren()
        adapter.setChildrenEdges(childrenEdges, selectedChildSizes, emptySet())
        child1.updateSessionConfigForTesting(sessionConfigWithSurface)
        child1.notifyActiveForTesting()

        // Act: close the child surface.
        sessionConfigWithSurface.surfaces[0].close()
        adapter.onUseCaseReset(child1)
        shadowOf(getMainLooper()).idle()

        // Assert: error listener is invoked.
        assertThat(receivedSessionConfigError)
            .isEqualTo(SessionConfig.SessionError.SESSION_ERROR_SURFACE_NEEDS_RESET)
    }

    @Test
    fun resetWithClosedChildSurfaceInUse_invokesErrorListener() {
        // Arrange.
        adapter.bindChildren()
        adapter.setChildrenEdges(childrenEdges, selectedChildSizes, emptySet())
        child1.updateSessionConfigForTesting(sessionConfigWithSurface)
        child1.notifyActiveForTesting()
        val childSurface = sessionConfigWithSurface.surfaces[0]

        // Act: close the child surface while it's still in use, e.g. by the sharing node's output
        // when the child's SurfaceProvider invalidates its SurfaceRequest.
        childSurface.incrementUseCount()
        try {
            childSurface.close()
            adapter.onUseCaseReset(child1)
            shadowOf(getMainLooper()).idle()

            // Assert: the closed surface is not connected, and the error listener is invoked so
            // the child recreates its pipeline.
            verifyEdge(child1, OPEN, NO_PROVIDER)
            assertThat(receivedSessionConfigError)
                .isEqualTo(SessionConfig.SessionError.SESSION_ERROR_SURFACE_NEEDS_RESET)
        } finally {
            childSurface.decrementUseCount()
        }
    }

    @Test
    fun resetWithClosedChildSurface_skipsErrorListenerIfSurfaceIsReplaced() {
        // Arrange.
        adapter.bindChildren()
        adapter.setChildrenEdges(childrenEdges, selectedChildSizes, emptySet())
        child1.updateSessionConfigForTesting(sessionConfigWithSurface)
        child1.notifyActiveForTesting()
        val childSurface = sessionConfigWithSurface.surfaces[0]
        childSurface.incrementUseCount()
        try {
            childSurface.close()

            // Act: reset with the closed surface, and the child replaces it before the posted
            // error listener call runs.
            adapter.onUseCaseReset(child1)
            assertThat(receivedSessionConfigError).isNull()
            val newSurface = FakeDeferrableSurface(INPUT_SIZE, ImageFormat.PRIVATE)
            deferrableSurfacesToClose.add(newSurface)
            child1.updateSessionConfigForTesting(
                SessionConfig.Builder()
                    .addSurface(newSurface)
                    .setErrorListener { _, error -> receivedSessionConfigError = error }
                    .build()
            )
            shadowOf(getMainLooper()).idle()

            // Assert: the error listener is not invoked, since the child already replaced the
            // closed surface.
            assertThat(receivedSessionConfigError).isNull()
        } finally {
            childSurface.decrementUseCount()
        }
    }

    @Test
    fun resetWithClosedChildSurface_skipsErrorListenerIfUnbound() {
        // Arrange.
        adapter.bindChildren()
        adapter.setChildrenEdges(childrenEdges, selectedChildSizes, emptySet())
        child1.updateSessionConfigForTesting(sessionConfigWithSurface)
        child1.notifyActiveForTesting()
        val childSurface = sessionConfigWithSurface.surfaces[0]
        childSurface.incrementUseCount()
        try {
            childSurface.close()

            // Act: reset with the closed surface, then unbind before the posted callback runs.
            adapter.onUseCaseReset(child1)
            adapter.unbindChildren()
            shadowOf(getMainLooper()).idle()

            // Assert: the error listener is not invoked for an unbound child.
            assertThat(receivedSessionConfigError).isNull()
        } finally {
            childSurface.decrementUseCount()
        }
    }

    @Test
    fun resetWithOpenChildSurface_connectsWithoutError() {
        // Arrange.
        adapter.bindChildren()
        adapter.setChildrenEdges(childrenEdges, selectedChildSizes, emptySet())
        child1.updateSessionConfigForTesting(sessionConfigWithSurface)
        child1.notifyActiveForTesting()

        // Act.
        adapter.onUseCaseReset(child1)
        shadowOf(getMainLooper()).idle()

        // Assert.
        verifyEdge(child1, OPEN, HAS_PROVIDER)
        assertThat(receivedSessionConfigError).isNull()
    }

    @Test
    fun resetUseCase_edgeInvalidated() {
        // Arrange: setup and get the old DeferrableSurface.
        adapter.bindChildren()
        adapter.setChildrenEdges(childrenEdges, selectedChildSizes, emptySet())
        child1.updateSessionConfigForTesting(sessionConfigWithSurface)
        child1.notifyActiveForTesting()
        val oldSurface = childrenEdges[child1]!!.deferrableSurfaceForTesting
        // Act: notify reset.
        child1.notifyResetForTesting()
        // Assert: DeferrableSurface is recreated. The old one is closed.
        assertThat(oldSurface.isClosed).isTrue()
        assertThat(childrenEdges[child1]!!.deferrableSurfaceForTesting)
            .isNotSameInstanceAs(oldSurface)
        verifyEdge(child1, OPEN, HAS_PROVIDER)
    }

    @Test
    fun updateUseCaseWithAndWithoutSurface_surfaceConnectsAndDisconnects() {
        // Arrange
        adapter.bindChildren()
        adapter.setChildrenEdges(childrenEdges, selectedChildSizes, emptySet())
        child1.notifyActiveForTesting()
        verifyEdge(child1, OPEN, NO_PROVIDER)

        // Act: set Surface and update
        child1.updateSessionConfigForTesting(sessionConfigWithSurface)
        child1.notifyUpdatedForTesting()
        // Assert: edge is connected.
        verifyEdge(child1, OPEN, HAS_PROVIDER)
        // Act: remove Surface and update.
        child1.updateSessionConfigForTesting(defaultEmptySessionConfig())
        child1.notifyUpdatedForTesting()
        // Assert: edge is disconnected.
        verifyEdge(child1, CLOSED, NO_PROVIDER)
        // Act: set Surface and update.
        child1.updateSessionConfigForTesting(sessionConfigWithSurface)
        child1.notifyUpdatedForTesting()
        // Assert: edge is connected again.
        verifyEdge(child1, OPEN, HAS_PROVIDER)
    }

    @Test
    fun parentHasMirroring_clientDoNotApplyMirroring() {
        // Arrange: create an edge that has mirrored the input in the past.
        val inputEdge = createSurfaceEdge(matrix = Matrix().apply { setScale(-1f, 1f) })
        // Act: get the children's out configs.
        val outConfigs = adapter.getChildrenOutConfigs(inputEdge, Surface.ROTATION_90, true, false)
        // Assert: child1 needs additional mirroring because the parent mirrors the input while the
        // child doesn't mirror.
        assertThat(outConfigs[child1]!!.isMirroring).isTrue()
        // Assert: child2 does not need additional mirroring because both the parent and the child
        // mirrors the input.
        assertThat(outConfigs[child2]!!.isMirroring).isFalse()
    }

    @Test
    fun skipMirroring_clientDoNotApplyMirroring() {
        // Arrange: create an edge that has mirrored the input in the past.
        val inputEdge = createSurfaceEdge(matrix = Matrix().apply { setScale(-1f, 1f) })
        // Act: get the children's out configs.
        val outConfigs =
            adapter.getChildrenOutConfigs(
                inputEdge,
                Surface.ROTATION_90,
                true,
                /* skipMirroring*/ true,
            )
        // Assert:  no mirror due to skipMirroring = true
        assertThat(outConfigs[child1]!!.isMirroring).isFalse()
        // Assert:  no mirror due to skipMirroring = true
        assertThat(outConfigs[child2]!!.isMirroring).isFalse()
    }

    @Test
    fun mergeChildrenConfigs_removesEffectResolutionValidatorAfterMergingResolutions() {
        // Arrange: the parent config carries the StreamSharing effect's resolution validator.
        val preview = Preview.Builder().build()
        val videoCapture = VideoCapture.Builder(Recorder.Builder().build()).build()
        adapter =
            VirtualCameraAdapter(
                parentCamera,
                null,
                setOf(preview, videoCapture),
                useCaseConfigFactory,
                emptyMap(),
            ) { _, _ ->
                Futures.immediateFuture(null)
            }
        val mergedConfig = MutableOptionsBundle.create()
        mergedConfig.insertOption(OPTION_EFFECT_RESOLUTION_VALIDATOR, Predicate<Size> { true })

        // Act.
        adapter.mergeChildrenConfigs(mergedConfig)

        // Assert: the merged resolutions are set, and the validator they already reflect is
        // removed so that the size sorter keeps their order.
        assertThat(mergedConfig.containsOption(OPTION_CUSTOM_ORDERED_RESOLUTIONS)).isTrue()
        assertThat(mergedConfig.containsOption(OPTION_EFFECT_RESOLUTION_VALIDATOR)).isFalse()
    }

    @Test
    fun getChildrenOutConfigs() {
        // Arrange.
        val cropRect = Rect(10, 10, 410, 310)
        val preview = Preview.Builder().setTargetRotation(Surface.ROTATION_90).build()
        val imageCapture = ImageCapture.Builder().setTargetRotation(Surface.ROTATION_0).build()
        adapter =
            VirtualCameraAdapter(
                parentCamera,
                null,
                setOf(preview, child2, imageCapture),
                useCaseConfigFactory,
                emptyMap(),
            ) { _, _ ->
                Futures.immediateFuture(null)
            }

        // Act.
        val outConfigs =
            adapter.getChildrenOutConfigs(
                createSurfaceEdge(cropRect = cropRect, rotationDegrees = 90),
                Surface.ROTATION_90,
                true,
                false,
            )

        // Assert: preview config
        val previewOutConfig = outConfigs[preview]!!
        assertThat(previewOutConfig.format).isEqualTo(INTERNAL_DEFINED_IMAGE_FORMAT_PRIVATE)
        assertThat(previewOutConfig.targets).isEqualTo(PREVIEW)
        assertThat(previewOutConfig.cropRect).isEqualTo(cropRect)
        // Preview's target rotation matches the parent's, so it only applies the 90° rotation.
        assertThat(previewOutConfig.size).isEqualTo(Size(300, 400))
        assertThat(previewOutConfig.rotationDegrees).isEqualTo(90)
        assertThat(previewOutConfig.isMirroring).isFalse()
        // Assert: ImageCapture config
        val imageOutConfig = outConfigs[imageCapture]!!
        assertThat(imageOutConfig.format).isEqualTo(ImageFormat.JPEG)
        assertThat(imageOutConfig.targets).isEqualTo(IMAGE_CAPTURE)
        // ImageCapture's target rotation does not match the parent's, so it applies the delta on
        // top of the 90° rotation.
        assertThat(imageOutConfig.size).isEqualTo(Size(400, 300))
        assertThat(imageOutConfig.rotationDegrees).isEqualTo(180)
        // Assert: child2
        val outConfig2 = outConfigs[child2]!!
        assertThat(outConfig2.format).isEqualTo(INTERNAL_DEFINED_IMAGE_FORMAT_PRIVATE)
        assertThat(outConfig2.targets).isEqualTo(VIDEO_CAPTURE)
        assertThat(outConfig2.cropRect).isEqualTo(cropRect)
        assertThat(outConfig2.isMirroring).isTrue()
    }

    @Test
    fun updateChildrenSpec_updateAndNotifyChildren() {
        // Act: update children with the map.
        val selectedChildSizes =
            mapOf<UseCase, Size>(child1 to Size(400, 300), child2 to Size(720, 480))
        adapter.setChildrenEdges(childrenEdges, selectedChildSizes, emptySet())
        // Assert: surface size, original selected size, crop rect and transformation propagated
        // to children
        assertThat(child1.attachedStreamSpec!!.resolution).isEqualTo(INPUT_SIZE)
        assertThat(child1.attachedStreamSpec!!.originalConfiguredResolution)
            .isEqualTo(Size(400, 300))
        assertThat(child2.attachedStreamSpec!!.resolution).isEqualTo(INPUT_SIZE)
        assertThat(child2.attachedStreamSpec!!.originalConfiguredResolution)
            .isEqualTo(Size(720, 480))
        assertThat(child1.viewPortCropRect).isEqualTo(CROP_RECT)
        assertThat(child2.viewPortCropRect).isEqualTo(CROP_RECT)
        assertThat(child1.sensorToBufferTransformMatrix).isEqualTo(SENSOR_TO_BUFFER)
        assertThat(child2.sensorToBufferTransformMatrix).isEqualTo(SENSOR_TO_BUFFER)
    }

    @Test
    fun activeChildConfigChanged_triggersUpdateConfigAndOutputOnUpdated() {
        // Arrange.
        adapter.bindChildren()
        adapter.setChildrenEdges(childrenEdges, selectedChildSizes, emptySet())

        // Make child2 active.
        child2.notifyActiveForTesting()
        assertThat(updateConfigAndOutputTriggered).isFalse()

        // Act: Change config of active child2 and notify update.
        child2.mirrorMode = MIRROR_MODE_OFF
        child2.notifyUpdatedForTesting()

        // Assert: It should have triggered updateConfigAndOutput!
        shadowOf(getMainLooper()).idle()
        assertThat(updateConfigAndOutputTriggered).isTrue()
    }

    @Test
    fun activeChildConfigChanged_triggersUpdateConfigAndOutputOnReset() {
        // Arrange.
        adapter.bindChildren()
        adapter.setChildrenEdges(childrenEdges, selectedChildSizes, emptySet())

        // Make child2 active.
        child2.notifyActiveForTesting()
        assertThat(updateConfigAndOutputTriggered).isFalse()

        // Act: Change config of active child2 and notify reset.
        child2.mirrorMode = MIRROR_MODE_OFF
        child2.notifyResetForTesting()

        // Assert: It should have triggered updateConfigAndOutput!
        shadowOf(getMainLooper()).idle()
        assertThat(updateConfigAndOutputTriggered).isTrue()
    }

    @Test
    fun inactiveChildConfigChanged_triggersUpdateConfigAndOutputOnActive() {
        // Arrange.
        adapter.bindChildren()
        adapter.setChildrenEdges(childrenEdges, selectedChildSizes, emptySet())

        // Act 1: Change config of inactive child2.
        child2.mirrorMode = MIRROR_MODE_OFF
        child2.notifyUpdatedForTesting()
        // Since child2 is inactive, this should be a no-op and NOT trigger updateConfigAndOutput
        // yet.
        assertThat(updateConfigAndOutputTriggered).isFalse()

        // Act 2: Make child2 active.
        child2.notifyActiveForTesting()

        // Assert: It should have triggered updateConfigAndOutput now because the config changed
        // while
        // inactive!
        shadowOf(getMainLooper()).idle()
        assertThat(updateConfigAndOutputTriggered).isTrue()
    }

    @Test
    fun setChildrenEdgesBeforeSessionStart_connectsSurfaceCreatedOnSessionStart() {
        // Arrange: child1 is still active with a closed surface from a previous binding.
        val staleSurface = createFakeDeferrableSurface().apply { close() }
        child1.notifyActiveForTesting()
        child1.updateSessionConfigForTesting(createSessionConfig(staleSurface))
        adapter.bindChildren()
        adapter.setChildrenEdges(childrenEdges, selectedChildSizes, emptySet())

        // Act: child1 creates a new surface when the session starts, like VideoCapture does.
        val newSurface = createFakeDeferrableSurface()
        child1.updateSessionConfigForTesting(createSessionConfig(newSurface))
        adapter.notifySessionStart()

        // Assert: the edge is connected to the new surface.
        verifyEdgeConnectedTo(child1, newSurface)
    }

    @Test
    fun sessionStopAndStart_reconnectsActiveChild() {
        // Arrange: child1 is active and connected in a session.
        val oldSurface = createFakeDeferrableSurface()
        adapter.bindChildren()
        adapter.setChildrenEdges(childrenEdges, selectedChildSizes, emptySet())
        adapter.notifySessionStart()
        child1.updateSessionConfigForTesting(createSessionConfig(oldSurface))
        child1.notifyActiveForTesting()

        // Act: stop the session and close the child surface, then start a new session with a new
        // child surface.
        adapter.notifySessionStop()
        oldSurface.close()
        val newSurface = createFakeDeferrableSurface()
        child1.updateSessionConfigForTesting(createSessionConfig(newSurface))
        adapter.notifySessionStart()

        // Assert: the edge is connected to the new surface.
        verifyEdgeConnectedTo(child1, newSurface)
    }

    @Test
    fun setChildrenEdges_updatesHasUpstreamEffectPerChild() {
        adapter.bindChildren()

        adapter.setChildrenEdges(childrenEdges, selectedChildSizes, setOf(child1))
        assertThat(child1.hasUpstreamEffect).isTrue()
        assertThat(child2.hasUpstreamEffect).isFalse()

        adapter.setChildrenEdges(childrenEdges, selectedChildSizes, emptySet())
        assertThat(child1.hasUpstreamEffect).isFalse()
        assertThat(child2.hasUpstreamEffect).isFalse()

        adapter.setChildrenEdges(childrenEdges, selectedChildSizes, setOf(child1))
        assertThat(child1.hasUpstreamEffect).isTrue()
        adapter.unbindChildren()
        assertThat(child1.hasUpstreamEffect).isFalse()
    }

    private fun createFakeDeferrableSurface(): FakeDeferrableSurface =
        FakeDeferrableSurface(INPUT_SIZE, ImageFormat.PRIVATE).also {
            deferrableSurfacesToClose.add(it)
        }

    private fun createSessionConfig(surface: DeferrableSurface): SessionConfig =
        SessionConfig.Builder().addSurface(surface).build()

    private fun verifyEdgeConnectedTo(child: UseCase, childSurface: FakeDeferrableSurface) {
        val surfaceTexture = SurfaceTexture(0)
        val surface = Surface(surfaceTexture)
        try {
            childSurface.setSurface(surface)
            shadowOf(getMainLooper()).idle()
            val edgeSurface = childrenEdges[child]!!.deferrableSurfaceForTesting.surface
            assertThat(edgeSurface.isDone).isTrue()
            assertThat(edgeSurface.get()).isSameInstanceAs(surface)
        } finally {
            surface.release()
            surfaceTexture.release()
        }
    }

    private fun createSurfaceEdge(
        target: Int = PREVIEW,
        format: Int = INTERNAL_DEFINED_IMAGE_FORMAT_PRIVATE,
        streamSpec: StreamSpec = StreamSpec.builder(INPUT_SIZE).build(),
        matrix: Matrix = SENSOR_TO_BUFFER,
        hasCameraTransform: Boolean = true,
        cropRect: Rect = CROP_RECT,
        rotationDegrees: Int = 0,
        mirroring: Boolean = false,
    ): SurfaceEdge {
        return SurfaceEdge(
                target,
                format,
                streamSpec,
                matrix,
                hasCameraTransform,
                cropRect,
                rotationDegrees,
                ROTATION_NOT_SPECIFIED,
                mirroring,
            )
            .also { surfaceEdgesToClose.add(it) }
    }

    private fun verifyEdge(child: UseCase, isClosed: Boolean, hasProvider: Boolean) {
        assertThat(childrenEdges[child]!!.deferrableSurfaceForTesting.isClosed).isEqualTo(isClosed)
        assertThat(childrenEdges[child]!!.hasProvider()).isEqualTo(hasProvider)
    }
}
