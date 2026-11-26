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

import android.content.Context
import android.graphics.ImageFormat
import android.graphics.SurfaceTexture
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.opengl.Matrix
import android.os.Build
import android.os.Handler
import android.os.Looper.getMainLooper
import android.util.Size
import android.view.Surface
import androidx.camera.core.DynamicRange
import androidx.camera.core.SurfaceOutput
import androidx.camera.core.SurfaceRequest
import androidx.camera.core.impl.CameraCaptureCallback
import androidx.camera.core.impl.CameraCaptureResult
import androidx.camera.core.impl.ForwardingCameraInfo
import androidx.camera.core.impl.utils.executor.CameraXExecutors
import androidx.camera.testing.fakes.FakeCamera
import androidx.camera.testing.fakes.FakeCameraCaptureResult
import androidx.camera.testing.fakes.FakeCameraInfoInternal
import androidx.test.filters.SdkSuppress
import com.google.android.gms.cameralowlight.LowLightBoostStatusCodes
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import com.google.android.gms.common.api.Status
import com.google.android.gms.tasks.Tasks
import com.google.common.truth.Truth.assertThat
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadow.api.Shadow

/** Verifies [LowLightBoostSessionManager] with a fake Google Play Services client. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Config.TARGET_SDK])
// Tells lint that the test needs API level 30 for LowLightBoostSession.
@SdkSuppress(minSdkVersion = Build.VERSION_CODES.R)
class LowLightBoostSessionManagerTest {

    private lateinit var context: Context
    private lateinit var client: FakeLowLightBoostClient
    private lateinit var sessionManager: LowLightBoostSessionManager
    private lateinit var processor: PlayServicesLowLightBoostSurfaceProcessor
    private val surfaceRequests = mutableListOf<SurfaceRequest>()
    private val createdSessions = mutableListOf<FakeLowLightBoostSession>()
    private val renderers = mutableListOf<FakeGlRenderer>()
    private val outputTexture = SurfaceTexture(OUTPUT_TEXTURE_NAME)
    private val outputSurface = Surface(outputTexture)

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        PlayServicesLowLightBoostAvailability.reset()
        client = FakeLowLightBoostClient()
        PlayServicesLowLightBoostAvailability.clientFactoryForTesting = { client }
        createSessionManager()
    }

    /**
     * Creates the session manager. The test thread is its GL thread. By default, GL work runs
     * synchronously. With [postingExecutor], it is posted like in production.
     */
    private fun createSessionManager(
        failGlInit: Boolean = false,
        failOutputGlInit: Boolean = false,
        postingExecutor: Boolean = false,
        jpegWriter: (Surface, ByteArray) -> Boolean = { _, _ -> true },
    ) {
        val handler = Handler(getMainLooper())
        sessionManager =
            LowLightBoostSessionManager(
                if (postingExecutor) {
                    CameraXExecutors.newHandlerExecutor(handler)
                } else {
                    CameraXExecutors.directExecutor()
                },
                handler,
                rendererFactory = {
                    // The input bridge creates the first renderer.
                    val failInit = failGlInit || (failOutputGlInit && renderers.isNotEmpty())
                    FakeGlRenderer(renderers.size + 1, failInit = failInit).also {
                        renderers.add(it)
                    }
                },
                jpegWriter = jpegWriter,
            )
        processor = PlayServicesLowLightBoostSurfaceProcessor(context, { client }, sessionManager)
    }

    @After
    fun tearDown() {
        shadowOf(getMainLooper()).idle()
        sessionManager.destroySessionInternal()
        // Run any delayed resource release scheduled for an aborted session creation.
        shadowOf(getMainLooper()).idleFor(11, TimeUnit.SECONDS)
        surfaceRequests.forEach { it.deferrableSurface.close() }
        shadowOf(getMainLooper()).idle()
        createdSessions.forEach {
            it.release()
            it.cameraSurfaceTexture.release()
        }
        outputSurface.release()
        outputTexture.release()
        PlayServicesLowLightBoostAvailability.reset()
    }

    @Test
    fun sessionCreated_reportsInactive() {
        // Act.
        startSession()
        completeSessionCreation(0)

        // Assert.
        assertThat(sessionManager.getCurrentSession()).isSameInstanceAs(createdSessions[0])
        assertThat(currentState()).isEqualTo(LowLightBoostStateSnapshot.INACTIVE)
    }

    @Test
    fun sessionTerminated_releasesSessionOnceAndRecovers() {
        // Arrange.
        startSession()
        completeSessionCreation(0)
        processor.onOutputSurface(FakeSurfaceOutput(outputSurface))

        // Act.
        client.callbacks[0].onSessionDisconnected(Status(CommonStatusCodes.NETWORK_ERROR))
        shadowOf(getMainLooper()).idle()

        // Assert: the session is released once, ERROR is reported while frames pass through, and a
        // new session is requested.
        assertThat(createdSessions[0].releaseCount).isEqualTo(1)
        assertThat(currentState().error?.errorCode)
            .isEqualTo(LowLightBoostException.ERROR_SESSION_FAILED)
        shadowOf(getMainLooper()).idleFor(1, TimeUnit.SECONDS)
        assertThat(client.createSessionCount).isEqualTo(2)
    }

    @Test
    fun sessionKeepsDyingRightAfterCreation_recoveryIsCapped() {
        // Arrange.
        startSession()
        processor.onOutputSurface(FakeSurfaceOutput(outputSurface))

        // Act: every new session dies right after it is created.
        repeat(10) {
            val index = client.createSessionCount - 1
            if (index >= createdSessions.size) {
                completeSessionCreation(index)
                client.callbacks[index].onSessionDestroyed()
            }
            shadowOf(getMainLooper()).idleFor(3, TimeUnit.SECONDS)
            sessionManager.triggerAutoRecoveryIfNeeded(processor)
            shadowOf(getMainLooper()).idleFor(1, TimeUnit.SECONDS)
        }

        // Assert: the initial session plus the capped recovery attempts.
        assertThat(client.createSessionCount).isEqualTo(1 + MAX_AUTO_RECOVERY_ATTEMPTS)
    }

    @Test
    fun sessionCallThrows_doesNotCrashAndReportsError() {
        // Arrange: a session that throws on every call, e.g. after it died in Play Services.
        startSession()
        completeSessionCreation(0)
        processor.onOutputSurface(FakeSurfaceOutput(outputSurface))
        createdSessions[0].throwOnCall = true

        // Act: a camera frame needs the session's camera surface.
        sessionManager.onInputBridgeFrameAvailable(nextTimestampNs(), IDENTITY)
        shadowOf(getMainLooper()).idle()

        // Assert: the session is treated as dead instead of crashing the GL thread.
        assertThat(createdSessions[0].releaseCount).isEqualTo(1)
        assertThat(sessionManager.getCurrentSession()).isNull()
        val error = currentState().error
        assertThat(error?.errorCode).isEqualTo(LowLightBoostException.ERROR_SESSION_FAILED)
        assertThat(error).hasMessageThat().contains("camera surface is invalid")
    }

    @Test
    fun sessionCallThrowsWhileDisabling_keepsOffState() {
        // Arrange.
        startSession()
        completeSessionCreation(0)
        createdSessions[0].throwOnCall = true

        // Act.
        processor.isLowLightBoostEnabled = false
        shadowOf(getMainLooper()).idle()

        // Assert: the dead session is released, and the state stays OFF while disabled.
        assertThat(createdSessions[0].releaseCount).isEqualTo(1)
        assertThat(currentState()).isEqualTo(LowLightBoostStateSnapshot.OFF)
    }

    @Test
    fun openGlInitFails_noSurfaceProvidedAndErrorKeptAfterToggle() {
        // Arrange: OpenGL can't be initialized.
        createSessionManager(failGlInit = true)

        // Act.
        startSession()
        val initialError = currentState().error
        assertThat(initialError?.errorCode).isEqualTo(LowLightBoostException.ERROR_UNKNOWN)
        processor.isLowLightBoostEnabled = false
        shadowOf(getMainLooper()).idle()
        assertThat(currentState()).isEqualTo(LowLightBoostStateSnapshot.OFF)
        processor.isLowLightBoostEnabled = true
        shadowOf(getMainLooper()).idle()

        // Assert: no broken Surface is connected to the camera, the same error instance is
        // re-reported, and no session is created.
        assertThat(sessionManager.renderPipeline.inputBridge.inputSurface).isNull()
        assertThat(currentState().error).isSameInstanceAs(initialError)
        assertThat(client.createSessionCount).isEqualTo(0)
    }

    @Test
    fun openGlInitFails_errorReturnsToOffAfterUnbind() {
        // Arrange: OpenGL can't be initialized while an output is registered.
        createSessionManager(failGlInit = true)
        startSession()
        val surfaceOutput = FakeSurfaceOutput(outputSurface)
        processor.onOutputSurface(surfaceOutput)
        shadowOf(getMainLooper()).idleFor(3, TimeUnit.SECONDS)
        val stateWhileBound = currentState()

        // Act: the effect is unbound, which removes the output.
        sessionManager.renderPipeline.unregisterOutputSurface(surfaceOutput)
        sessionManager.scheduleSessionReleaseIfIdle()
        shadowOf(getMainLooper()).idleFor(3, TimeUnit.SECONDS)

        // Assert: ERROR stays while bound, and returns to OFF after the idle delay.
        assertThat(stateWhileBound.error).isNotNull()
        assertThat(currentState()).isEqualTo(LowLightBoostStateSnapshot.OFF)
    }

    @Test
    fun outputAfterRequestCompleted_keepsIdleRelease() {
        // Arrange: the camera stream stops, which schedules the idle release.
        startSession()
        completeSessionCreation(0)
        surfaceRequests[0].deferrableSurface.close()
        shadowOf(getMainLooper()).idle()

        // Act: an output arrives before the release.
        processor.onOutputSurface(FakeSurfaceOutput(outputSurface))
        shadowOf(getMainLooper()).idleFor(3, TimeUnit.SECONDS)

        // Assert: the session is still released, since no camera stream feeds the output.
        assertThat(createdSessions[0].releaseCount).isEqualTo(1)
        assertThat(currentState()).isEqualTo(LowLightBoostStateSnapshot.OFF)
    }

    @Test
    fun nonPrivateOutputAfterRequestCompleted_keepsIdleRelease() {
        // Arrange: the camera stream stops, which schedules the idle release.
        startSession()
        completeSessionCreation(0)
        surfaceRequests[0].deferrableSurface.close()
        shadowOf(getMainLooper()).idle()

        // Act: an output that can't be used arrives before the release.
        processor.onOutputSurface(
            FakeSurfaceOutput(outputSurface, format = ImageFormat.YUV_420_888)
        )
        shadowOf(getMainLooper()).idleFor(3, TimeUnit.SECONDS)

        // Assert: the session is still released.
        assertThat(createdSessions[0].releaseCount).isEqualTo(1)
        assertThat(currentState()).isEqualTo(LowLightBoostStateSnapshot.OFF)
    }

    @Test
    fun toggleAfterUnrecoverableError_keepsErrorAndDoesNotCreateSession() {
        // Arrange: a resolution that Low Light Boost doesn't support.
        startSession(resolution = Size(3840, 2160))
        assertThat(currentState().error).isNotNull()

        // Act.
        processor.isLowLightBoostEnabled = false
        processor.isLowLightBoostEnabled = true
        shadowOf(getMainLooper()).idle()

        // Assert.
        assertThat(currentState().error).isNotNull()
        assertThat(client.createSessionCount).isEqualTo(0)
    }

    @Test
    fun sceneCallbackFromOldSession_isIgnored() {
        // Arrange: the first session is replaced by a recovered one.
        startSession()
        completeSessionCreation(0)
        processor.onOutputSurface(FakeSurfaceOutput(outputSurface))
        val oldSession = createdSessions[0]
        client.callbacks[0].onSessionDestroyed()
        shadowOf(getMainLooper()).idleFor(1, TimeUnit.SECONDS)
        completeSessionCreation(1)
        shadowOf(getMainLooper()).idle()

        // Act: a late scene callback from the old session reports a dark scene.
        requireNotNull(oldSession.sceneDetectorCallback).onSceneBrightnessChanged(oldSession, 0.9f)
        shadowOf(getMainLooper()).idle()

        // Assert.
        assertThat(currentState()).isEqualTo(LowLightBoostStateSnapshot.INACTIVE)
    }

    @Test
    fun sessionNeverProducesFrames_isTreatedAsDeadAndRecovered() {
        // Arrange.
        startSession()
        completeSessionCreation(0)
        processor.onOutputSurface(FakeSurfaceOutput(outputSurface))

        // Act: camera frames keep arriving for 7 seconds, but no boosted frame does.
        feedCameraFrames(durationMs = 7_000L)

        // Assert: the session is released, ERROR is reported, and a new session is requested.
        assertThat(createdSessions[0].releaseCount).isEqualTo(1)
        assertThat(currentState().error).isNotNull()
        shadowOf(getMainLooper()).idleFor(1, TimeUnit.SECONDS)
        assertThat(client.createSessionCount).isEqualTo(2)
    }

    @Test
    fun nonPrivateOutput_isClosed() {
        // Arrange.
        val surfaceOutput = FakeSurfaceOutput(outputSurface, format = ImageFormat.YUV_420_888)

        // Act.
        processor.onOutputSurface(surfaceOutput)

        // Assert.
        assertThat(surfaceOutput.isClosed).isTrue()
        assertThat(sessionManager.renderPipeline.isOutputSurfacesEmpty()).isTrue()
    }

    @Test
    fun moduleNotInstalled_reportsPendingInstallationUntilInstalled() {
        // Arrange.
        client.moduleInstalledTask = { Tasks.forResult(false) }

        // Act.
        startSession()

        // Assert.
        assertThat(currentState()).isEqualTo(LowLightBoostStateSnapshot.PENDING_INSTALLATION)
        assertThat(client.createSessionCount).isEqualTo(0)

        // Act.
        requireNotNull(client.installCallbacks.single()).onInstalled()
        shadowOf(getMainLooper()).idle()

        // Assert: PENDING_INSTALLATION ends when the module is installed, staying OFF while the
        // session is still initializing.
        assertThat(currentState()).isEqualTo(LowLightBoostStateSnapshot.OFF)

        // Act.
        completeSessionCreation(0)

        // Assert.
        assertThat(currentState()).isEqualTo(LowLightBoostStateSnapshot.INACTIVE)
    }

    @Test
    fun moduleNotInstalledOnUnsupportedDevice_reportsStickyErrorWithoutInstallation() {
        // Arrange: device support isn't cached yet, and the device is unsupported.
        client.moduleInstalledTask = { Tasks.forResult(false) }
        client.deviceSupportedTask = { Tasks.forResult(false) }
        val postedStates = mutableListOf<LowLightBoostStateSnapshot>()
        val observer = Runnable { postedStates.add(processor.committedSnapshot) }
        processor.addTransitionObserver(observer)

        // Act.
        startSession()
        processor.onOutputSurface(FakeSurfaceOutput(outputSurface))
        processor.isLowLightBoostEnabled = false
        processor.isLowLightBoostEnabled = true
        feedCameraFrames(durationMs = 3_000L)

        // Assert: the module isn't installed, and ERROR stays after enabling again.
        assertThat(postedStates.map { it.status })
            .doesNotContain(LowLightBoostEffect.STATUS_PENDING_INSTALLATION)
        assertThat(client.installCallbacks).isEmpty()
        assertThat(client.createSessionCount).isEqualTo(0)
        assertThat(currentState().error?.errorCode)
            .isEqualTo(LowLightBoostException.ERROR_NOT_SUPPORTED)
        assertThat(PlayServicesLowLightBoostAvailability.getCachedDeviceSupported()).isFalse()
        processor.removeTransitionObserver(observer)
    }

    @Test
    fun postingExecutor_disabledDuringCreation_sessionCreatedDisabled() {
        // Arrange: GL work is posted like in production.
        createSessionManager(postingExecutor = true)
        startSession()

        // Act: Low Light Boost is disabled while the session is being created.
        processor.isLowLightBoostEnabled = false
        completeSessionCreation(0)

        // Assert.
        assertThat(createdSessions[0].isLowLightBoostEnabled()).isFalse()
        assertThat(currentState()).isEqualTo(LowLightBoostStateSnapshot.OFF)
    }

    @Test
    fun postingExecutor_sessionDestroyedDuringCreation_isReleasedAndReportsError() {
        // Arrange: GL work is posted like in production.
        createSessionManager(postingExecutor = true)
        startSession()

        // Act: the session is destroyed before its creation success is handled.
        client.callbacks[0].onSessionDestroyed()
        completeSessionCreation(0)

        // Assert.
        assertThat(createdSessions[0].releaseCount).isEqualTo(1)
        assertThat(sessionManager.getCurrentSession()).isNull()
        assertThat(currentState().error).isNotNull()
    }

    @Test
    fun moduleInstallFails_reportsError() {
        // Arrange.
        client.moduleInstalledTask = { Tasks.forResult(false) }
        startSession()
        processor.onOutputSurface(FakeSurfaceOutput(outputSurface))

        // Act: the installation fails, then camera frames keep arriving.
        requireNotNull(client.installCallbacks.single()).onError("No network")
        feedCameraFrames(durationMs = 10_000L)

        // Assert: no background recovery requests the installation again.
        assertThat(currentState().error?.errorCode)
            .isEqualTo(LowLightBoostException.ERROR_MODULE_INSTALL_FAILED)
        assertThat(client.createSessionCount).isEqualTo(0)
        assertThat(client.installCallbacks).hasSize(1)
    }

    @Test
    fun creationFailsAfterAllRetries_noBackgroundRecoveryUntilReEnabled() {
        // Arrange: session creation keeps failing with a transient error.
        client.createSessionError = ApiException(Status(CommonStatusCodes.INTERNAL_ERROR))
        startSession()
        processor.onOutputSurface(FakeSurfaceOutput(outputSurface))
        shadowOf(getMainLooper()).idleFor(30, TimeUnit.SECONDS)
        assertThat(currentState().error).isNotNull()

        // Act: camera frames keep arriving after ERROR is reported.
        feedCameraFrames(durationMs = 10_000L)

        // Assert: ERROR stays, and no background recovery creates a session.
        assertThat(client.createSessionCount).isEqualTo(1 + MAX_RETRIES)
        assertThat(currentState().error).isNotNull()

        // Act: the app disables and enables Low Light Boost again.
        processor.isLowLightBoostEnabled = false
        processor.isLowLightBoostEnabled = true
        shadowOf(getMainLooper()).idle()

        // Assert: a new session creation is attempted.
        assertThat(client.createSessionCount).isEqualTo(2 + MAX_RETRIES)
    }

    @Test
    fun cameraStreamResumesAfterFailedCreation_createsSessionAgain() {
        // Arrange: session creation fails after all retries while camera frames arrive.
        client.createSessionError = ApiException(Status(CommonStatusCodes.INTERNAL_ERROR))
        startSession()
        processor.onOutputSurface(FakeSurfaceOutput(outputSurface))
        feedCameraFrames(durationMs = 10_000L)
        val countAfterFailure = client.createSessionCount
        assertThat(currentState().error).isNotNull()

        // Act: the camera stream pauses, e.g. while the app is in the background, then resumes,
        // and the session can be created now.
        client.createSessionError = null
        shadowOf(getMainLooper()).idleFor(5, TimeUnit.SECONDS)
        skipCameraTimestamps(durationMs = 5_000L)
        sessionManager.onInputBridgeFrameAvailable(nextTimestampNs(), IDENTITY)
        completeSessionCreation(client.createSessionCount - 1)

        // Assert: one new session creation is attempted, and it recovers Low Light Boost.
        assertThat(countAfterFailure).isEqualTo(1 + MAX_RETRIES)
        assertThat(client.createSessionCount).isEqualTo(countAfterFailure + 1)
        assertThat(currentState()).isEqualTo(LowLightBoostStateSnapshot.INACTIVE)
    }

    @Test
    fun idleSession_isReleasedAfterDelay() {
        // Arrange: no output is connected.
        startSession()
        completeSessionCreation(0)

        // Act.
        sessionManager.scheduleSessionReleaseIfIdle()
        shadowOf(getMainLooper()).idleFor(1, TimeUnit.SECONDS)
        val releaseCountBeforeDelay = createdSessions[0].releaseCount
        shadowOf(getMainLooper()).idleFor(2, TimeUnit.SECONDS)

        // Assert.
        assertThat(releaseCountBeforeDelay).isEqualTo(0)
        assertThat(createdSessions[0].releaseCount).isEqualTo(1)
        assertThat(currentState()).isEqualTo(LowLightBoostStateSnapshot.OFF)
    }

    @Test
    fun unboundDuringModuleInstallation_reportsOffAfterIdleDelay() {
        // Arrange.
        client.moduleInstalledTask = { Tasks.forResult(false) }
        startSession()
        assertThat(currentState()).isEqualTo(LowLightBoostStateSnapshot.PENDING_INSTALLATION)

        // Act: the effect is unbound, so the request completes without an output.
        surfaceRequests[0].deferrableSurface.close()
        shadowOf(getMainLooper()).idleFor(3, TimeUnit.SECONDS)

        // Assert.
        assertThat(currentState()).isEqualTo(LowLightBoostStateSnapshot.OFF)
    }

    @Test
    fun outputIdleDuringModuleInstallation_reportsOffAfterIdleDelay() {
        // Arrange: the module is being installed while the camera stream has no output.
        client.moduleInstalledTask = { Tasks.forResult(false) }
        startSession()
        assertThat(currentState()).isEqualTo(LowLightBoostStateSnapshot.PENDING_INSTALLATION)

        // Act: the idle release aborts the installation, while the request stays active.
        sessionManager.scheduleSessionReleaseIfIdle()
        shadowOf(getMainLooper()).idleFor(3, TimeUnit.SECONDS)

        // Assert: the aborted installation isn't reported as pending anymore.
        assertThat(currentState()).isEqualTo(LowLightBoostStateSnapshot.OFF)
    }

    @Test
    fun unboundAfterFailedCreation_reportsOffAfterIdleDelay() {
        // Arrange: session creation fails after all retries.
        client.createSessionError = ApiException(Status(CommonStatusCodes.INTERNAL_ERROR))
        startSession()
        shadowOf(getMainLooper()).idleFor(30, TimeUnit.SECONDS)
        assertThat(currentState().error).isNotNull()

        // Act: the effect is unbound, so the request completes without an output.
        surfaceRequests[0].deferrableSurface.close()
        shadowOf(getMainLooper()).idleFor(3, TimeUnit.SECONDS)

        // Assert.
        assertThat(currentState()).isEqualTo(LowLightBoostStateSnapshot.OFF)
    }

    @Test
    fun rebindWithinIdleDelay_reusesSession() {
        // Arrange: the camera stream stops, which schedules the idle release.
        startSession()
        completeSessionCreation(0)
        surfaceRequests[0].deferrableSurface.close()
        shadowOf(getMainLooper()).idle()

        // Act: the camera is bound again with the same resolution before the release.
        startSession()
        shadowOf(getMainLooper()).idleFor(3, TimeUnit.SECONDS)

        // Assert.
        assertThat(client.createSessionCount).isEqualTo(1)
        assertThat(createdSessions[0].releaseCount).isEqualTo(0)
        assertThat(sessionManager.getCurrentSession()).isSameInstanceAs(createdSessions[0])
    }

    @Test
    fun destroySessionInternal_releasesSessionAndRenderers() {
        // Arrange.
        startSession()
        completeSessionCreation(0)
        processor.onOutputSurface(FakeSurfaceOutput(outputSurface))
        val renderersBeforeDestroy = renderers.toList()

        // Act.
        sessionManager.destroySessionInternal()

        // Assert.
        assertThat(createdSessions[0].releaseCount).isEqualTo(1)
        assertThat(renderersBeforeDestroy).isNotEmpty()
        assertThat(sessionManager.renderPipeline.inputBridge.glRenderer).isNull()
        assertThat(sessionManager.renderPipeline.outputBridge.glRenderer).isNull()
        shadowOf(getMainLooper()).idleFor(400, TimeUnit.MILLISECONDS)
        assertThat(renderersBeforeDestroy.all { it.isReleased }).isTrue()
    }

    @Test
    fun cameraStreamResumesAfterPauseWithFailedRecovery_createsSessionAgain() {
        // Arrange: a session is active while camera frames arrive.
        startSession()
        completeSessionCreation(0)
        processor.onOutputSurface(FakeSurfaceOutput(outputSurface))
        feedCameraFrames(durationMs = 1_000L)

        // Act: while the camera stream is paused, the session dies, and its recovery fails after
        // all retries, which call Google Play Services on the GL thread.
        client.createSessionError = ApiException(Status(CommonStatusCodes.INTERNAL_ERROR))
        client.callbacks[0].onSessionDestroyed()
        shadowOf(getMainLooper()).idleFor(10, TimeUnit.SECONDS)
        val countAfterFailure = client.createSessionCount
        assertThat(currentState().error).isNotNull()
        client.createSessionError = null
        skipCameraTimestamps(durationMs = 10_000L)
        sessionManager.onInputBridgeFrameAvailable(nextTimestampNs(), IDENTITY)

        // Assert: the resumed camera stream allows a new creation round.
        assertThat(countAfterFailure).isEqualTo(2 + MAX_RETRIES)
        assertThat(client.createSessionCount).isEqualTo(countAfterFailure + 1)
    }

    @Test
    fun outputBridgeInitFails_reportsErrorAndStopsRecovery() {
        // Arrange: only the boosted output bridge can't be initialized.
        createSessionManager(failOutputGlInit = true)

        // Act.
        startSession()
        processor.onOutputSurface(FakeSurfaceOutput(outputSurface))
        feedCameraFrames(durationMs = 10_000L)

        // Assert: ERROR is reported once, the camera frames are passed through, and no session or
        // background recovery is attempted. Toggling false -> true clears and re-reports the same
        // error instance without creating a session.
        assertThat(sessionManager.renderPipeline.inputBridge.inputSurface).isNotNull()
        val initialError = currentState().error
        assertThat(initialError?.errorCode).isEqualTo(LowLightBoostException.ERROR_UNKNOWN)
        assertThat(client.createSessionCount).isEqualTo(0)
        assertThat(inputRenderer().renderedSurfaces).contains(outputSurface)

        processor.isLowLightBoostEnabled = false
        shadowOf(getMainLooper()).idle()
        assertThat(currentState()).isEqualTo(LowLightBoostStateSnapshot.OFF)

        processor.isLowLightBoostEnabled = true
        shadowOf(getMainLooper()).idle()
        assertThat(currentState().error).isSameInstanceAs(initialError)
        assertThat(client.createSessionCount).isEqualTo(0)
    }

    @Test
    fun redundantEnableAfterError_keepsErrorAndDoesNotRetry() {
        // Arrange: session creation fails after all retries.
        client.createSessionError = ApiException(Status(CommonStatusCodes.INTERNAL_ERROR))
        startSession()
        processor.onOutputSurface(FakeSurfaceOutput(outputSurface))
        shadowOf(getMainLooper()).idleFor(30, TimeUnit.SECONDS)
        val countAfterFailure = client.createSessionCount
        client.createSessionError = null

        // Act: the app enables Low Light Boost, which is already enabled.
        processor.isLowLightBoostEnabled = true
        feedCameraFrames(durationMs = 5_000L)

        // Assert.
        assertThat(currentState().error).isNotNull()
        assertThat(client.createSessionCount).isEqualTo(countAfterFailure)
    }

    @Test
    fun framesAfterIdleReleaseWithoutOutput_doNotCreateSession() {
        // Arrange: the output is removed while the SurfaceRequest stays alive.
        startSession()
        completeSessionCreation(0)
        val surfaceOutput = FakeSurfaceOutput(outputSurface)
        processor.onOutputSurface(surfaceOutput)
        sessionManager.renderPipeline.unregisterOutputSurface(surfaceOutput)
        sessionManager.scheduleSessionReleaseIfIdle()
        shadowOf(getMainLooper()).idleFor(3, TimeUnit.SECONDS)
        assertThat(createdSessions[0].releaseCount).isEqualTo(1)

        // Act: camera frames keep arriving.
        feedCameraFrames(durationMs = 5_000L)

        // Assert: no session is created for a stream that nothing shows.
        assertThat(client.createSessionCount).isEqualTo(1)
        assertThat(currentState()).isEqualTo(LowLightBoostStateSnapshot.OFF)
    }

    @Test
    fun moduleInstalledWhileDisabled_abortsCreationUntilReEnabled() {
        // Arrange.
        client.moduleInstalledTask = { Tasks.forResult(false) }
        startSession()
        processor.onOutputSurface(FakeSurfaceOutput(outputSurface))
        processor.isLowLightBoostEnabled = false
        shadowOf(getMainLooper()).idle()

        // Act: module installation completes while disabled.
        requireNotNull(client.installCallbacks.single()).onInstalled()
        shadowOf(getMainLooper()).idle()

        // Assert: session creation is deferred while disabled and starts once enabled.
        assertThat(currentState()).isEqualTo(LowLightBoostStateSnapshot.OFF)
        assertThat(client.createSessionCount).isEqualTo(0)

        client.moduleInstalledTask = { Tasks.forResult(true) }
        processor.isLowLightBoostEnabled = true
        shadowOf(getMainLooper()).idle()
        assertThat(client.createSessionCount).isEqualTo(1)
        completeSessionCreation(0)
        assertThat(currentState()).isEqualTo(LowLightBoostStateSnapshot.INACTIVE)
        assertThat(createdSessions[0].isLowLightBoostEnabled()).isTrue()
    }

    @Test
    fun cameraStreamResumesWhileDisabled_doesNotCreateSessionOrInstall() {
        // Arrange: the installation fails, then Low Light Boost is disabled.
        client.moduleInstalledTask = { Tasks.forResult(false) }
        startSession()
        processor.onOutputSurface(FakeSurfaceOutput(outputSurface))
        requireNotNull(client.installCallbacks.single()).onError("No network")
        processor.isLowLightBoostEnabled = false
        feedCameraFrames(durationMs = 1_000L)

        // Act: the camera stream pauses and resumes.
        shadowOf(getMainLooper()).idleFor(5, TimeUnit.SECONDS)
        skipCameraTimestamps(durationMs = 5_000L)
        feedCameraFrames(durationMs = 5_000L)

        // Assert.
        assertThat(currentState()).isEqualTo(LowLightBoostStateSnapshot.OFF)
        assertThat(client.installCallbacks).hasSize(1)
        assertThat(client.createSessionCount).isEqualTo(0)
    }

    @Test
    fun nonOwnerProcessorToggle_doesNotChangeOwnerSession() {
        // Arrange: the processor owns an active session.
        startSession()
        completeSessionCreation(0)
        val otherProcessor =
            PlayServicesLowLightBoostSurfaceProcessor(context, { client }, sessionManager)

        // Act.
        otherProcessor.isLowLightBoostEnabled = false
        shadowOf(getMainLooper()).idle()

        // Assert: only the other processor's own state changes.
        assertThat(createdSessions[0].isLowLightBoostEnabled()).isTrue()
        assertThat(otherProcessor.committedSnapshot).isEqualTo(LowLightBoostStateSnapshot.OFF)
        assertThat(currentState()).isEqualTo(LowLightBoostStateSnapshot.INACTIVE)

        // Act.
        otherProcessor.isLowLightBoostEnabled = true
        shadowOf(getMainLooper()).idle()

        // Assert.
        assertThat(createdSessions[0].isLowLightBoostEnabled()).isTrue()
        assertThat(otherProcessor.committedSnapshot).isEqualTo(LowLightBoostStateSnapshot.OFF)
        assertThat(client.createSessionCount).isEqualTo(1)
    }

    @Test
    fun nonOwnerProcessor_cannotTriggerRecovery() {
        // Arrange: the owner's session died while the owner had Low Light Boost disabled.
        startSession()
        completeSessionCreation(0)
        processor.onOutputSurface(FakeSurfaceOutput(outputSurface))
        processor.isLowLightBoostEnabled = false
        client.callbacks[0].onSessionDestroyed()
        shadowOf(getMainLooper()).idle()
        val otherProcessor =
            PlayServicesLowLightBoostSurfaceProcessor(context, { client }, sessionManager)

        // Act.
        sessionManager.triggerAutoRecoveryIfNeeded(otherProcessor)
        shadowOf(getMainLooper()).idleFor(1, TimeUnit.SECONDS)

        // Assert.
        assertThat(client.createSessionCount).isEqualTo(1)
    }

    @Test
    fun newOwnerDuringModuleInstallation_reportsPendingInstallation() {
        // Arrange: the module is being installed for the first processor's session.
        client.moduleInstalledTask = { Tasks.forResult(false) }
        startSession()
        val previousProcessor = processor
        assertThat(currentState()).isEqualTo(LowLightBoostStateSnapshot.PENDING_INSTALLATION)

        // Act: another processor binds the same camera stream.
        processor = PlayServicesLowLightBoostSurfaceProcessor(context, { client }, sessionManager)
        startSession()

        // Assert: the installation continues for the new owner.
        assertThat(previousProcessor.committedSnapshot).isEqualTo(LowLightBoostStateSnapshot.OFF)
        assertThat(currentState()).isEqualTo(LowLightBoostStateSnapshot.PENDING_INSTALLATION)
        assertThat(client.installCallbacks).hasSize(1)

        // Act.
        requireNotNull(client.installCallbacks.single()).onInstalled()
        shadowOf(getMainLooper()).idle()
        assertThat(currentState()).isEqualTo(LowLightBoostStateSnapshot.OFF)

        completeSessionCreation(0)

        // Assert.
        assertThat(currentState()).isEqualTo(LowLightBoostStateSnapshot.INACTIVE)
    }

    @Test
    fun newOwnerDuringRecoveryAfterError_reportsPreviousOwnerError() {
        // Arrange: the session dies, which reports an error, and a recovery creation is in flight.
        startSession()
        completeSessionCreation(0)
        processor.onOutputSurface(FakeSurfaceOutput(outputSurface))
        client.callbacks[0].onSessionDestroyed()
        shadowOf(getMainLooper()).idleFor(1, TimeUnit.SECONDS)
        assertThat(client.createSessionCount).isEqualTo(2)
        val previousProcessor = processor
        val previousError = requireNotNull(currentState().error)

        // Act: another processor binds the same camera stream.
        processor = PlayServicesLowLightBoostSurfaceProcessor(context, { client }, sessionManager)
        startSession()

        // Assert: the recovery continues for the new owner, which reports the error of the
        // previous owner, even though its status is STATUS_OFF.
        assertThat(previousProcessor.committedSnapshot).isEqualTo(LowLightBoostStateSnapshot.OFF)
        assertThat(currentState()).isEqualTo(LowLightBoostStateSnapshot.error(previousError))
        assertThat(client.createSessionCount).isEqualTo(2)
    }

    @Test
    fun newOwnerForAnotherTargetDuringModuleInstallation_doesNotReportStaleState() {
        // Arrange: the module is being installed for the first processor's session.
        client.moduleInstalledTask = { Tasks.forResult(false) }
        startSession()
        val previousProcessor = processor
        assertThat(currentState()).isEqualTo(LowLightBoostStateSnapshot.PENDING_INSTALLATION)

        // Act: another processor binds a camera stream with another resolution, and the module is
        // installed meanwhile.
        client.moduleInstalledTask = { Tasks.forResult(true) }
        processor = PlayServicesLowLightBoostSurfaceProcessor(context, { client }, sessionManager)
        startSession(resolution = Size(1280, 720))

        // Assert: the new creation reports its own state.
        assertThat(previousProcessor.committedSnapshot).isEqualTo(LowLightBoostStateSnapshot.OFF)
        assertThat(currentState()).isEqualTo(LowLightBoostStateSnapshot.OFF)
        // The session is created after the cooldown of the cancelled creation.
        shadowOf(getMainLooper()).idleFor(1, TimeUnit.SECONDS)
        assertThat(client.createSessionCount).isEqualTo(1)
    }

    @Test
    fun enabledWithoutRequestDuringModuleInstallation_keepsPendingInstallation() {
        // Arrange: the module is being installed, and the SurfaceRequest closes.
        client.moduleInstalledTask = { Tasks.forResult(false) }
        startSession()
        surfaceRequests[0].deferrableSurface.close()
        shadowOf(getMainLooper()).idle()

        // Act.
        sessionManager.onBoostEnabledChanged(processor, enabled = true)

        // Assert.
        assertThat(currentState()).isEqualTo(LowLightBoostStateSnapshot.PENDING_INSTALLATION)
    }

    @Test
    fun errorOfReleasedRequest_isNotReportedByUnboundProcessors() {
        // Arrange: the first processor gets an unrecoverable error, then its request closes and
        // everything is released after the idle delay.
        startSession(resolution = Size(3840, 2160))
        val firstProcessor = processor
        assertThat(currentState().error).isNotNull()
        surfaceRequests[0].deferrableSurface.close()
        shadowOf(getMainLooper()).idleFor(3, TimeUnit.SECONDS)
        val otherProcessor =
            PlayServicesLowLightBoostSurfaceProcessor(context, { client }, sessionManager)

        // Act: both unbound processors toggle Low Light Boost.
        firstProcessor.isLowLightBoostEnabled = false
        firstProcessor.isLowLightBoostEnabled = true
        otherProcessor.isLowLightBoostEnabled = false
        otherProcessor.isLowLightBoostEnabled = true
        shadowOf(getMainLooper()).idle()

        // Assert.
        assertThat(firstProcessor.committedSnapshot).isEqualTo(LowLightBoostStateSnapshot.OFF)
        assertThat(otherProcessor.committedSnapshot).isEqualTo(LowLightBoostStateSnapshot.OFF)
    }

    @Test
    fun clientCreationFails_reportsErrorOnlyOnceBound() {
        // Arrange: the LowLightBoostClient can't be created.
        val clientError = IllegalStateException("Google Play Services unavailable")
        processor =
            PlayServicesLowLightBoostSurfaceProcessor(
                context,
                { throw clientError },
                sessionManager,
            )

        // Assert: the initial state stays OFF.
        assertThat(currentState()).isEqualTo(LowLightBoostStateSnapshot.OFF)

        // Act.
        startSession()

        // Assert: the error clears when disabled and re-reports the same error when re-enabled.
        val initialError = currentState().error
        assertThat(initialError?.errorCode).isEqualTo(LowLightBoostException.ERROR_UNKNOWN)
        assertThat(initialError?.cause).isSameInstanceAs(clientError)

        processor.isLowLightBoostEnabled = false
        shadowOf(getMainLooper()).idle()
        assertThat(currentState()).isEqualTo(LowLightBoostStateSnapshot.OFF)

        processor.isLowLightBoostEnabled = true
        shadowOf(getMainLooper()).idle()
        assertThat(currentState().error).isSameInstanceAs(initialError)
        assertThat(client.createSessionCount).isEqualTo(0)
    }

    @Test
    fun newProcessorBinds_previousProcessorReportsOff() {
        // Arrange.
        startSession()
        completeSessionCreation(0)
        val previousProcessor = processor
        assertThat(currentState()).isEqualTo(LowLightBoostStateSnapshot.INACTIVE)

        // Act: another processor binds a new request.
        processor = PlayServicesLowLightBoostSurfaceProcessor(context, { client }, sessionManager)
        startSession()

        // Assert.
        assertThat(previousProcessor.committedSnapshot).isEqualTo(LowLightBoostStateSnapshot.OFF)
        assertThat(currentState()).isEqualTo(LowLightBoostStateSnapshot.INACTIVE)
    }

    @Test
    fun outputKeptAcrossSameStreamRequest_isRenderedByNewInputRendererOnly() {
        // Arrange: Low Light Boost is disabled, so frames are passed through to the output.
        processor.isLowLightBoostEnabled = false
        startSession()
        processor.onOutputSurface(FakeSurfaceOutput(outputSurface))
        feedCameraFrames(durationMs = 300L)
        val oldRenderer = inputRenderer()
        assertThat(oldRenderer.registeredSurfaces).contains(outputSurface)

        // Act: a new request for the same camera stream, while the output stays registered.
        startSession()
        feedCameraFrames(durationMs = 300L)

        // Assert: the output moved to the new input renderer, and the old renderer, still
        // draining the old Surface, doesn't hold it anymore.
        val newRenderer = inputRenderer()
        assertThat(newRenderer).isNotSameInstanceAs(oldRenderer)
        assertThat(newRenderer.registeredSurfaces).contains(outputSurface)
        assertThat(newRenderer.renderedSurfaces).contains(outputSurface)
        assertThat(oldRenderer.registeredSurfaces).doesNotContain(outputSurface)
        assertThat(oldRenderer.isReleased).isFalse()
    }

    @Test
    fun newRequestForSameStream_reusesSessionWithoutNotifyingObservers() {
        // Arrange: an active session renders to an output.
        startSession()
        completeSessionCreation(0)
        processor.onOutputSurface(FakeSurfaceOutput(outputSurface))
        feedCameraFrames(durationMs = 500L)
        val oldInputSurface = requireNotNull(sessionManager.renderPipeline.inputBridge.inputSurface)
        val postedStates = mutableListOf<LowLightBoostStateSnapshot>()
        val observer = Runnable { postedStates.add(processor.committedSnapshot) }
        processor.addTransitionObserver(observer)
        postedStates.clear()

        // Act: CameraX recreates the pipeline for the same camera stream, e.g. after a Preview
        // target rotation change. The new output replaces the old one, and then the old request
        // completes.
        startSession()
        processor.onOutputSurface(FakeSurfaceOutput(outputSurface))
        surfaceRequests[0].deferrableSurface.close()
        feedCameraFrames(durationMs = 3_000L)

        // Assert: the session is reused with a new input Surface, whose renderer sends camera
        // frames to the session, and no state is reported again.
        val newInputSurface = requireNotNull(sessionManager.renderPipeline.inputBridge.inputSurface)
        val cameraSurface = createdSessions[0].cameraSurfaceForTest
        assertThat(client.createSessionCount).isEqualTo(1)
        assertThat(createdSessions[0].releaseCount).isEqualTo(0)
        assertThat(sessionManager.getCurrentSession()).isSameInstanceAs(createdSessions[0])
        assertThat(newInputSurface).isNotSameInstanceAs(oldInputSurface)
        assertThat(oldInputSurface.isValid).isFalse()
        assertThat(sessionManager.renderPipeline.isSessionCameraSurfaceBound(cameraSurface))
            .isTrue()
        assertThat(inputRenderer().registeredSurfaces).contains(cameraSurface)
        assertThat(inputRenderer().renderedSurfaces).contains(cameraSurface)
        assertThat(postedStates).isEmpty()
        processor.removeTransitionObserver(observer)
    }

    @Test
    fun newRequestForSameStreamAfterFailedCreation_keepsErrorWithoutRetrying() {
        // Arrange: session creation fails after all retries.
        client.createSessionError = ApiException(Status(CommonStatusCodes.INTERNAL_ERROR))
        startSession()
        shadowOf(getMainLooper()).idleFor(30, TimeUnit.SECONDS)
        val errorState = currentState()
        assertThat(errorState.error).isNotNull()
        val postedStates = mutableListOf<LowLightBoostStateSnapshot>()
        val observer = Runnable { postedStates.add(processor.committedSnapshot) }
        processor.addTransitionObserver(observer)
        postedStates.clear()

        // Act: a new SurfaceRequest for the same camera stream.
        startSession()
        shadowOf(getMainLooper()).idleFor(30, TimeUnit.SECONDS)

        // Assert: the failed creation isn't repeated, and ERROR isn't reported again.
        assertThat(client.createSessionCount).isEqualTo(1 + MAX_RETRIES)
        assertThat(currentState()).isSameInstanceAs(errorState)
        assertThat(postedStates).isEmpty()
        processor.removeTransitionObserver(observer)
    }

    @Test
    fun newRequestForAnotherResolutionAfterFailedCreation_retries() {
        // Arrange: session creation fails after all retries.
        client.createSessionError = ApiException(Status(CommonStatusCodes.INTERNAL_ERROR))
        startSession()
        shadowOf(getMainLooper()).idleFor(30, TimeUnit.SECONDS)
        assertThat(currentState().error).isNotNull()

        // Act: a SurfaceRequest for another resolution.
        startSession(resolution = Size(1280, 720))

        // Assert: a new creation is attempted.
        assertThat(client.createSessionCount).isEqualTo(2 + MAX_RETRIES)
    }

    @Test
    fun inputFromVirtualCamera_createsSessionForRealCamera() {
        // Act: e.g. a Preview child of StreamSharing gets a SurfaceRequest from a virtual camera,
        // whose CameraInfoInternal forwards to the real camera.
        sendRequestFromVirtualCamera("virtual-0")

        // Assert.
        assertThat(client.createSessionOptions.single().cameraId).isEqualTo("0")
    }

    @Test
    fun newRequestFromAnotherVirtualCameraOfSameCamera_keepsError() {
        // Arrange: the camera is cached as unsupported, and a request from a virtual camera of it
        // reports ERROR.
        PlayServicesLowLightBoostAvailability.setCameraSupported("0", false)
        sendRequestFromVirtualCamera("virtual-0-a")
        val errorState = currentState()
        assertThat(errorState.error).isNotNull()
        val postedStates = mutableListOf<LowLightBoostStateSnapshot>()
        val observer = Runnable { postedStates.add(processor.committedSnapshot) }
        processor.addTransitionObserver(observer)
        postedStates.clear()

        // Act: StreamSharing is recreated, e.g. after a rebind, with a new virtual camera ID.
        sendRequestFromVirtualCamera("virtual-0-b")

        // Assert: it is the same camera stream, so ERROR isn't reported again.
        assertThat(currentState()).isSameInstanceAs(errorState)
        assertThat(postedStates).isEmpty()
        processor.removeTransitionObserver(observer)
    }

    private fun sendRequestFromVirtualCamera(virtualCameraId: String) {
        val virtualCameraInfo =
            object : ForwardingCameraInfo(FakeCameraInfoInternal("0")) {
                override fun getCameraId(): String = virtualCameraId
            }
        val surfaceRequest =
            SurfaceRequest(
                Size(1920, 1080),
                FakeCamera(virtualCameraInfo),
                DynamicRange.SDR,
                FPS,
            ) {}
        surfaceRequests.add(surfaceRequest)
        processor.onInputSurface(surfaceRequest)
        shadowOf(getMainLooper()).idle()
    }

    @Test
    fun destroySessionInternal_releasesDetachedInputSurface() {
        // Arrange: the old input Surface is kept for a request that hasn't completed.
        startSession()
        val oldRenderer = inputRenderer()
        val oldInputSurface = requireNotNull(sessionManager.renderPipeline.inputBridge.inputSurface)
        startSession(resolution = Size(1280, 720))
        assertThat(oldInputSurface.isValid).isTrue()
        assertThat(oldRenderer.isReleased).isFalse()

        // Act.
        sessionManager.destroySessionInternal()

        // Assert.
        assertThat(oldInputSurface.isValid).isFalse()
        assertThat(oldRenderer.isReleased).isTrue()
    }

    @Test
    fun backToBackDisableEnableWithPostingExecutor_clearsErrorAndStartsNewAttempt() {
        createSessionManager(postingExecutor = true)
        client.createSessionError = ApiException(Status(CommonStatusCodes.INTERNAL_ERROR))
        startSession()
        processor.onOutputSurface(FakeSurfaceOutput(outputSurface))
        shadowOf(getMainLooper()).idleFor(30, TimeUnit.SECONDS)
        val countAfterFailure = client.createSessionCount
        val events = mutableListOf<String>()
        processor.addListener(
            executor = null,
            object : LowLightBoostEffect.Listener {
                override fun onLowLightBoostEnabledChanged(enabled: Boolean) {
                    events.add("enabled:$enabled")
                }

                override fun onStatusChanged(status: Int) {
                    events.add("status:$status")
                }

                override fun onErrorChanged(error: LowLightBoostException?) {
                    events.add("error:${error?.errorCode}")
                }
            },
        )

        // Toggle false -> true synchronously in the same frame after transient failures.
        client.createSessionError = null
        processor.isLowLightBoostEnabled = false
        processor.isLowLightBoostEnabled = true
        shadowOf(getMainLooper()).idle()

        assertThat(client.createSessionCount).isEqualTo(countAfterFailure + 1)
        // Enabled transitions fire in order, error clears to null, and INACTIVE is not emitted
        // prematurely before the new session is created.
        assertThat(events).containsExactly("enabled:false", "enabled:true", "error:null").inOrder()

        completeSessionCreation(countAfterFailure)
        assertThat(currentState()).isEqualTo(LowLightBoostStateSnapshot.INACTIVE)
        assertThat(events)
            .containsExactly(
                "enabled:false",
                "enabled:true",
                "error:null",
                "status:${LowLightBoostEffect.STATUS_INACTIVE}",
            )
            .inOrder()
    }

    @Test
    fun reEnablingDuringActiveSessionCallFailure_doesNotFlashInactive() {
        startSession()
        completeSessionCreation(0)
        processor.onOutputSurface(FakeSurfaceOutput(outputSurface))
        val observedStatuses = mutableListOf<Int>()
        val observer = Runnable { observedStatuses.add(processor.committedSnapshot.status) }
        processor.addTransitionObserver(observer)

        processor.isLowLightBoostEnabled = false
        shadowOf(getMainLooper()).idle()
        observedStatuses.clear()

        createdSessions[0].throwOnCall = true
        processor.isLowLightBoostEnabled = true
        shadowOf(getMainLooper()).idle()

        assertThat(observedStatuses).doesNotContain(LowLightBoostEffect.STATUS_INACTIVE)
        val error = currentState().error
        assertThat(error?.errorCode).isEqualTo(LowLightBoostException.ERROR_SESSION_FAILED)
        assertThat(error?.cause).isInstanceOf(IllegalStateException::class.java)
        processor.removeTransitionObserver(observer)
    }

    @Test
    fun toggleFalseThenTrueDuringModuleInstallation_restoresPendingInstallation() {
        client.moduleInstalledTask = { Tasks.forResult(false) }
        startSession()
        assertThat(currentState()).isEqualTo(LowLightBoostStateSnapshot.PENDING_INSTALLATION)

        processor.isLowLightBoostEnabled = false
        shadowOf(getMainLooper()).idle()
        assertThat(currentState()).isEqualTo(LowLightBoostStateSnapshot.OFF)

        processor.isLowLightBoostEnabled = true
        shadowOf(getMainLooper()).idle()
        assertThat(currentState()).isEqualTo(LowLightBoostStateSnapshot.PENDING_INSTALLATION)

        requireNotNull(client.installCallbacks.single()).onInstalled()
        shadowOf(getMainLooper()).idle()
        assertThat(currentState()).isEqualTo(LowLightBoostStateSnapshot.OFF)

        completeSessionCreation(0)
        assertThat(currentState()).isEqualTo(LowLightBoostStateSnapshot.INACTIVE)
    }

    @Test
    fun boundWhileDisabled_defersSessionUntilEnabled() {
        // Arrange: bind before enabling and feed camera frames while disabled.
        processor.isLowLightBoostEnabled = false
        startSession()
        processor.onOutputSurface(FakeSurfaceOutput(outputSurface))
        feedCameraFrames(durationMs = 500L)

        // Assert: zero Play Services client initialization/IPC while disabled, passthrough renders.
        assertThat(currentState()).isEqualTo(LowLightBoostStateSnapshot.OFF)
        assertThat(client.isModuleInstalledCount).isEqualTo(0)
        assertThat(client.createSessionCount).isEqualTo(0)
        assertThat(inputRenderer().renderedSurfaces).contains(outputSurface)

        // Act: enable Low Light Boost.
        processor.isLowLightBoostEnabled = true
        shadowOf(getMainLooper()).idle()
        assertThat(client.isModuleInstalledCount).isEqualTo(1)
        assertThat(client.createSessionCount).isEqualTo(1)
        completeSessionCreation(0)

        // Assert: session becomes active cleanly.
        assertThat(currentState()).isEqualTo(LowLightBoostStateSnapshot.INACTIVE)
        assertThat(createdSessions[0].isLowLightBoostEnabled()).isTrue()
    }

    @Test
    fun boundWhileDisabledWithFailingClient_keepsNullErrorUntilEnabled() {
        // Arrange: client factory would throw, but Low Light Boost starts disabled so client
        // initialization is deferred.
        val clientError = IllegalStateException("Play Services unavailable")
        var factoryCalls = 0
        processor =
            PlayServicesLowLightBoostSurfaceProcessor(
                context,
                {
                    factoryCalls++
                    throw clientError
                },
                sessionManager,
            )
        processor.isLowLightBoostEnabled = false
        startSession()
        processor.onOutputSurface(FakeSurfaceOutput(outputSurface))

        // Assert: Play Services client creation was skipped and no error is posted while disabled.
        assertThat(factoryCalls).isEqualTo(0)
        assertThat(currentState()).isEqualTo(LowLightBoostStateSnapshot.OFF)

        // Act: enable Low Light Boost now that a downstream output surface is registered.
        processor.isLowLightBoostEnabled = true
        shadowOf(getMainLooper()).idle()

        // Assert: client initialization runs now and its failure is reported.
        assertThat(factoryCalls).isEqualTo(1)
        assertThat(currentState().error?.errorCode).isEqualTo(LowLightBoostException.ERROR_UNKNOWN)
        assertThat(currentState().error?.cause).isSameInstanceAs(clientError)
    }

    @Test
    fun reEnableAfterOutputRemovedIdleRelease_defersCreationUntilOutputRegistered() {
        // Arrange: active session whose output closes and releases on the 2s idle timer.
        startSession()
        completeSessionCreation(0)
        val surfaceOutput = FakeSurfaceOutput(outputSurface)
        processor.onOutputSurface(surfaceOutput)
        surfaceOutput.listener?.accept(
            SurfaceOutput.Event.of(SurfaceOutput.Event.EVENT_REQUEST_CLOSE, surfaceOutput)
        )
        shadowOf(getMainLooper()).idleFor(2, TimeUnit.SECONDS)
        assertThat(createdSessions[0].releaseCount).isEqualTo(1)
        assertThat(sessionManager.getCurrentSession()).isNull()
        assertThat(client.createSessionCount).isEqualTo(1)

        // Act 1: toggle disabled -> enabled while still without a downstream output surface.
        processor.isLowLightBoostEnabled = false
        shadowOf(getMainLooper()).idle()
        processor.isLowLightBoostEnabled = true
        shadowOf(getMainLooper()).idleFor(1, TimeUnit.SECONDS)

        // Assert 1: no session creation or IPC runs while no output surface is registered.
        assertThat(client.createSessionCount).isEqualTo(1)
        assertThat(sessionManager.getCurrentSession()).isNull()
        assertThat(currentState()).isEqualTo(LowLightBoostStateSnapshot.OFF)

        // Act 2: registering a new output surface triggers validated creation.
        processor.onOutputSurface(FakeSurfaceOutput(outputSurface))
        shadowOf(getMainLooper()).idleFor(350, TimeUnit.MILLISECONDS)
        assertThat(client.createSessionCount).isEqualTo(2)
        completeSessionCreation(1)
        assertThat(sessionManager.getCurrentSession()).isSameInstanceAs(createdSessions[1])
    }

    @Test
    fun captureResultsSkippedWhileDisabled_andResumedWhenReEnabled() {
        // Arrange: bind with a camera info wrapper capturing sessionCaptureCallback.
        var registeredCallback: CameraCaptureCallback? = null
        val cameraInfo =
            object : ForwardingCameraInfo(FakeCameraInfoInternal("0")) {
                override fun addSessionCaptureCallback(
                    executor: Executor,
                    callback: CameraCaptureCallback,
                ) {
                    registeredCallback = callback
                }

                override fun removeSessionCaptureCallback(callback: CameraCaptureCallback) {
                    if (registeredCallback === callback) {
                        registeredCallback = null
                    }
                }
            }
        val surfaceRequest =
            SurfaceRequest(Size(1920, 1080), FakeCamera(cameraInfo), DynamicRange.SDR, FPS) {}
        surfaceRequests.add(surfaceRequest)
        sessionManager.bindInputSurfaceRequest(processor, surfaceRequest, cameraInfo, "0")
        sessionManager.provideInputSurfaceAndPrepareSession(
            processor = processor,
            surfaceRequest = surfaceRequest,
            resolution = Size(1920, 1080),
            cameraId = "0",
        )
        completeSessionCreation(0)
        val callback = requireNotNull(registeredCallback)
        val captureResult1 = Shadow.newInstanceOf(TotalCaptureResult::class.java)
        val captureResult2 = Shadow.newInstanceOf(TotalCaptureResult::class.java)
        val captureResult3 = Shadow.newInstanceOf(TotalCaptureResult::class.java)

        // Act 1: capture result while enabled forwards to GMS session.
        callback.onCaptureCompleted(0, fakeCameraCaptureResult(captureResult1))
        assertThat(createdSessions[0].processedCaptureResults).containsExactly(captureResult1)

        // Act 2: disable and deliver capture result -> skipped (zero Binder IPC).
        processor.isLowLightBoostEnabled = false
        shadowOf(getMainLooper()).idle()
        callback.onCaptureCompleted(0, fakeCameraCaptureResult(captureResult2))
        assertThat(createdSessions[0].processedCaptureResults).containsExactly(captureResult1)

        // Act 3: re-enable and deliver capture result -> resumes forwarding immediately.
        processor.isLowLightBoostEnabled = true
        shadowOf(getMainLooper()).idle()
        callback.onCaptureCompleted(0, fakeCameraCaptureResult(captureResult3))
        assertThat(createdSessions[0].processedCaptureResults)
            .containsExactly(captureResult1, captureResult3)
            .inOrder()
    }

    @Test
    fun sustainedBrightScene_enters5HzBypassThroughSessionManagerAndExitsOnDimScene() {
        // Arrange: bind with sessionCaptureCallback capture and create an active session.
        var registeredCallback: CameraCaptureCallback? = null
        val cameraInfo =
            object : ForwardingCameraInfo(FakeCameraInfoInternal("0")) {
                override fun addSessionCaptureCallback(
                    executor: Executor,
                    callback: CameraCaptureCallback,
                ) {
                    registeredCallback = callback
                }

                override fun removeSessionCaptureCallback(callback: CameraCaptureCallback) {
                    if (registeredCallback === callback) {
                        registeredCallback = null
                    }
                }
            }
        val surfaceRequest =
            SurfaceRequest(Size(1920, 1080), FakeCamera(cameraInfo), DynamicRange.SDR, FPS) {}
        surfaceRequests.add(surfaceRequest)
        sessionManager.bindInputSurfaceRequest(processor, surfaceRequest, cameraInfo, "0")
        sessionManager.provideInputSurfaceAndPrepareSession(
            processor = processor,
            surfaceRequest = surfaceRequest,
            resolution = Size(1920, 1080),
            cameraId = "0",
        )
        completeSessionCreation(0)
        processor.onOutputSurface(FakeSurfaceOutput(outputSurface))

        val callback = requireNotNull(registeredCallback)
        val session = createdSessions[0]
        val sceneCallback = requireNotNull(session.sceneDetectorCallback)
        val warmTs = nextTimestampNs()
        callback.onCaptureCompleted(
            0,
            fakeCameraCaptureResult(Shadow.newInstanceOf(TotalCaptureResult::class.java), warmTs),
        )
        sessionManager.onInputBridgeFrameAvailable(warmTs, IDENTITY)
        sessionManager.onOutputBridgeFrameAvailable(warmTs, IDENTITY)
        sceneCallback.onSceneBrightnessChanged(session, 0.0f)
        shadowOf(getMainLooper()).idle()
        assertThat(currentState()).isEqualTo(LowLightBoostStateSnapshot.INACTIVE)

        // Act: sustain bright scene past 1000 ms with continuous frames to enter bypass, then
        // advance to the next 200 ms probe boundary and feed 3 frames at 100 ms intervals.
        repeat(11) {
            shadowOf(getMainLooper()).idleFor(FRAME_INTERVAL_MS, TimeUnit.MILLISECONDS)
            val ts = nextTimestampNs()
            callback.onCaptureCompleted(
                0,
                fakeCameraCaptureResult(Shadow.newInstanceOf(TotalCaptureResult::class.java), ts),
            )
            sessionManager.onInputBridgeFrameAvailable(ts, IDENTITY)
            sessionManager.onOutputBridgeFrameAvailable(ts, IDENTITY)
        }
        shadowOf(getMainLooper()).idleFor(200, TimeUnit.MILLISECONDS)
        session.processedCaptureResults.clear()
        inputRenderer().renderedSurfaces.clear()
        outputRenderer().renderedSurfaces.clear()

        repeat(3) { index ->
            val ts = nextTimestampNs()
            callback.onCaptureCompleted(
                0,
                fakeCameraCaptureResult(Shadow.newInstanceOf(TotalCaptureResult::class.java), ts),
            )
            sessionManager.onInputBridgeFrameAvailable(ts, IDENTITY)
            if (index % 2 == 0) {
                sessionManager.onOutputBridgeFrameAvailable(ts, IDENTITY)
            }
            shadowOf(getMainLooper()).idleFor(FRAME_INTERVAL_MS, TimeUnit.MILLISECONDS)
        }

        // Assert: 5 Hz probing (2 of 3 frames/capture results forwarded), passthrough renders all
        // 3 frames, outputBridge renders 0 frames, and status remains INACTIVE.
        assertThat(session.processedCaptureResults).hasSize(2)
        assertThat(inputRenderer().renderedSurfaces.count { it === outputSurface }).isEqualTo(3)
        assertThat(outputRenderer().renderedSurfaces).isEmpty()
        assertThat(currentState()).isEqualTo(LowLightBoostStateSnapshot.INACTIVE)

        // Act: scene transitions to dark -> exits bright bypass, drops older probe output, and
        // renders the subsequent dark boosted frame.
        sceneCallback.onSceneBrightnessChanged(session, 0.8f)
        shadowOf(getMainLooper()).idle()
        assertThat(currentState()).isEqualTo(LowLightBoostStateSnapshot.ACTIVE)
        val staleProbeTs = nextTimestampNs()
        sessionManager.onInputBridgeFrameAvailable(staleProbeTs, IDENTITY)
        // Simulate an in-flight older probe completing after passthrough at staleProbeTs.
        sessionManager.onOutputBridgeFrameAvailable(staleProbeTs - 1L, IDENTITY)
        assertThat(outputRenderer().renderedSurfaces).isEmpty()

        shadowOf(getMainLooper()).idleFor(FRAME_INTERVAL_MS, TimeUnit.MILLISECONDS)
        val darkTs = nextTimestampNs()
        callback.onCaptureCompleted(
            0,
            fakeCameraCaptureResult(Shadow.newInstanceOf(TotalCaptureResult::class.java), darkTs),
        )
        sessionManager.onInputBridgeFrameAvailable(darkTs, IDENTITY)
        sessionManager.onOutputBridgeFrameAvailable(darkTs, IDENTITY)
        assertThat(outputRenderer().renderedSurfaces).containsExactly(outputSurface)
    }

    private fun fakeCameraCaptureResult(
        totalCaptureResult: TotalCaptureResult,
        timestampNs: Long = -1L,
    ): CameraCaptureResult =
        object : CameraCaptureResult by FakeCameraCaptureResult() {
            override fun getTimestamp(): Long = timestampNs

            override fun getCaptureResult(): CaptureResult = totalCaptureResult
        }

    @Test
    fun boundWhileDisabled_suppressesPendingInstallationAndErrorUntilEnabled() {
        // Case 1: unrecoverable resolution error while disabled stays (OFF, null) until enabled.
        processor.isLowLightBoostEnabled = false
        startSession(resolution = Size(3840, 2160))
        processor.onOutputSurface(FakeSurfaceOutput(outputSurface))
        assertThat(currentState()).isEqualTo(LowLightBoostStateSnapshot.OFF)

        processor.isLowLightBoostEnabled = true
        shadowOf(getMainLooper()).idle()
        assertThat(currentState().error?.errorCode)
            .isEqualTo(LowLightBoostException.ERROR_UNSUPPORTED_STREAM)

        // Reset stream for Case 2: disabled bind defers install IPC; once enabled, install runs and
        // disabling mid-install suppresses subsequent install errors as (OFF, null).
        surfaceRequests[0].deferrableSurface.close()
        shadowOf(getMainLooper()).idleFor(3, TimeUnit.SECONDS)
        client.moduleInstalledTask = { Tasks.forResult(false) }
        processor.isLowLightBoostEnabled = false
        startSession()
        processor.onOutputSurface(FakeSurfaceOutput(outputSurface))
        assertThat(currentState()).isEqualTo(LowLightBoostStateSnapshot.OFF)
        assertThat(client.isModuleInstalledCount).isEqualTo(0)
        assertThat(client.installCallbacks).isEmpty()
        assertThat(client.createSessionCount).isEqualTo(0)

        processor.isLowLightBoostEnabled = true
        shadowOf(getMainLooper()).idle()
        assertThat(currentState()).isEqualTo(LowLightBoostStateSnapshot.PENDING_INSTALLATION)

        processor.isLowLightBoostEnabled = false
        shadowOf(getMainLooper()).idle()
        requireNotNull(client.installCallbacks.single()).onError("Network down")
        shadowOf(getMainLooper()).idle()
        assertThat(currentState()).isEqualTo(LowLightBoostStateSnapshot.OFF)
    }

    @Test
    fun createSessionFailsWithApiException_normalizesAndPreservesUnrecoverableIdentity() {
        // UNSUPPORTED_DATASPACE -> ERROR_UNSUPPORTED_STREAM preserving original cause and identity.
        val dataspaceException =
            ApiException(Status(LowLightBoostStatusCodes.UNSUPPORTED_DATASPACE))
        client.createSessionError = dataspaceException
        startSession()
        val firstError = currentState().error
        assertThat(firstError?.errorCode).isEqualTo(LowLightBoostException.ERROR_UNSUPPORTED_STREAM)
        assertThat(firstError?.cause).isSameInstanceAs(dataspaceException)

        processor.isLowLightBoostEnabled = false
        shadowOf(getMainLooper()).idle()
        assertThat(currentState()).isEqualTo(LowLightBoostStateSnapshot.OFF)

        processor.isLowLightBoostEnabled = true
        shadowOf(getMainLooper()).idle()
        assertThat(currentState().error).isSameInstanceAs(firstError)

        // CAMERA_NOT_SUPPORTED -> ERROR_NOT_SUPPORTED with cause.
        surfaceRequests[0].deferrableSurface.close()
        shadowOf(getMainLooper()).idleFor(3, TimeUnit.SECONDS)
        val cameraNotSupported = ApiException(Status(LowLightBoostStatusCodes.CAMERA_NOT_SUPPORTED))
        client.createSessionError = cameraNotSupported
        startSession()
        val cameraError = currentState().error
        assertThat(cameraError?.errorCode).isEqualTo(LowLightBoostException.ERROR_NOT_SUPPORTED)
        assertThat(cameraError?.cause).isSameInstanceAs(cameraNotSupported)
    }

    @Test
    fun unrecoverableSessionError_toggleClearsAndReReportsSameErrorWithoutRetry() {
        val developerError = ApiException(Status(CommonStatusCodes.DEVELOPER_ERROR))
        client.createSessionError = developerError
        startSession()
        val initialError = currentState().error
        assertThat(initialError?.errorCode).isEqualTo(LowLightBoostException.ERROR_SESSION_FAILED)
        assertThat(initialError?.cause).isSameInstanceAs(developerError)
        assertThat(client.createSessionCount).isEqualTo(1)

        processor.isLowLightBoostEnabled = false
        shadowOf(getMainLooper()).idle()
        assertThat(currentState()).isEqualTo(LowLightBoostStateSnapshot.OFF)

        processor.isLowLightBoostEnabled = true
        shadowOf(getMainLooper()).idle()
        assertThat(currentState().error).isSameInstanceAs(initialError)
        assertThat(client.createSessionCount).isEqualTo(1)
    }

    @Test
    fun sessionCameraSurfaceRenderFailure_releasesDeadSessionReportsErrorAndRecovers() {
        // Arrange: a session is active and rendering frames.
        startSession()
        completeSessionCreation(0)
        processor.onOutputSurface(FakeSurfaceOutput(outputSurface))
        val cameraSurface = createdSessions[0].cameraSurfaceForTest
        inputRenderer().failRenderSurfaces.add(cameraSurface)

        // Act: feed a frame so inputBridge fails rendering to the session camera surface.
        sessionManager.onInputBridgeFrameAvailable(nextTimestampNs(), IDENTITY)
        shadowOf(getMainLooper()).idle()

        // Assert: dead session is released once, passthrough renders immediately,
        // ERROR_SESSION_FAILED is reported, and recovery creates a new session.
        assertThat(createdSessions[0].releaseCount).isEqualTo(1)
        assertThat(sessionManager.getCurrentSession()).isNull()
        assertThat(inputRenderer().renderedSurfaces).containsExactly(outputSurface)
        assertThat(currentState().error?.errorCode)
            .isEqualTo(LowLightBoostException.ERROR_SESSION_FAILED)
        shadowOf(getMainLooper()).idleFor(1, TimeUnit.SECONDS)
        assertThat(client.createSessionCount).isEqualTo(2)
    }

    @Test
    fun synchronousInternalIllegalArgumentFromCreateSession_isWrappedAsUnknown() {
        val internalArgError = IllegalArgumentException("Unexpected GMS internal argument")
        client.createSessionThrowable = internalArgError
        startSession()
        val error = currentState().error
        assertThat(error?.errorCode).isEqualTo(LowLightBoostException.ERROR_UNKNOWN)
        assertThat(error?.cause).isSameInstanceAs(internalArgError)
        assertThat(client.createSessionCount).isEqualTo(1)
    }

    @Test
    fun releasedActiveSession_drainsAndDelaysTargetSurfaceReleaseUntilCleanupDelay() {
        // Arrange: an active session renders to a downstream output.
        startSession()
        completeSessionCreation(0)
        processor.onOutputSurface(FakeSurfaceOutput(outputSurface))
        val oldOutputRenderer = outputRenderer()
        val oldTargetSurface = client.createSessionOptions[0].target

        // Act: switching to a different resolution releases the active session.
        startSession(resolution = Size(1280, 720))

        // Assert: the session is released, while the detached target surface stays valid and
        // drains any in-flight flush across the 350 ms cleanup cooldown before release.
        assertThat(createdSessions[0].releaseCount).isEqualTo(1)
        assertThat(oldTargetSurface.isValid).isTrue()
        assertThat(oldOutputRenderer.isReleased).isFalse()

        shadowOf(getMainLooper()).idleFor(200, TimeUnit.MILLISECONDS)
        oldTargetSurface.unlockCanvasAndPost(oldTargetSurface.lockCanvas(null))
        shadowOf(getMainLooper()).idle()
        assertThat(oldTargetSurface.isValid).isTrue()
        assertThat(oldOutputRenderer.isReleased).isFalse()
        assertThat(client.createSessionCount).isEqualTo(1)

        // Act: advance past SESSION_CLEANUP_DELAY_MS (350 ms).
        shadowOf(getMainLooper()).idleFor(200, TimeUnit.MILLISECONDS)

        // Assert: old resources are now released and the new session uses a fresh target surface.
        assertThat(oldTargetSurface.isValid).isFalse()
        assertThat(oldOutputRenderer.isReleased).isTrue()
        assertThat(client.createSessionCount).isEqualTo(2)
        assertThat(client.createSessionOptions[1].target).isNotSameInstanceAs(oldTargetSurface)
    }

    @Test
    fun abortedCreationCompletesAfterCleanupDelay_parksTargetSurfaceUntilReleased() {
        // Arrange: start session creation for one resolution, then supersede it.
        startSession()
        val oldOutputRenderer = outputRenderer()
        val oldTargetSurface = client.createSessionOptions[0].target
        startSession(resolution = Size(1280, 720))

        // Act: advance well past the 350 ms cleanup delay while aborted createSession is still in
        // flight, then complete the aborted session at t = 1000 ms.
        shadowOf(getMainLooper()).idleFor(1000, TimeUnit.MILLISECONDS)
        assertThat(oldTargetSurface.isValid).isTrue()
        assertThat(oldOutputRenderer.isReleased).isFalse()
        completeSessionCreation(0)

        // Advance 200 ms (< 350 ms post-release delay; total t = 1200 ms).
        shadowOf(getMainLooper()).idleFor(200, TimeUnit.MILLISECONDS)

        // Assert: target surface remained draining while in-flight and stays valid for 350 ms after
        // session.release(), while the replacement session uses its own target surface.
        assertThat(createdSessions[0].releaseCount).isEqualTo(1)
        assertThat(oldTargetSurface.isValid).isTrue()
        assertThat(oldOutputRenderer.isReleased).isFalse()
        assertThat(client.createSessionCount).isEqualTo(2)
        assertThat(client.createSessionOptions[1].target).isNotSameInstanceAs(oldTargetSurface)

        // Act: advance past the 350 ms post-release delay (t = 1400 ms).
        shadowOf(getMainLooper()).idleFor(200, TimeUnit.MILLISECONDS)

        // Assert: old resources are now released.
        assertThat(oldTargetSurface.isValid).isFalse()
        assertThat(oldOutputRenderer.isReleased).isTrue()
    }

    @Test
    fun sessionTerminatedDuringCreation_detachesAndDelaysTargetSurfaceReleaseAcrossDestroy() {
        // Arrange: session dies during creation before completeSessionCreation() runs.
        startSession()
        val targetRenderer = outputRenderer()
        val targetSurface = client.createSessionOptions[0].target
        client.callbacks[0].onSessionDestroyed()

        // Act: creation finishes with terminated targetSurface, then immediate teardown runs.
        completeSessionCreation(0)
        sessionManager.destroySessionInternal()

        // Assert: targetSurface was detached and parked for 350 ms despite
        // destroySessionInternal().
        assertThat(createdSessions[0].releaseCount).isEqualTo(1)
        assertThat(targetSurface.isValid).isTrue()
        assertThat(targetRenderer.isReleased).isFalse()

        // Act: advance past SESSION_CLEANUP_DELAY_MS (350 ms).
        shadowOf(getMainLooper()).idleFor(400, TimeUnit.MILLISECONDS)

        // Assert: detached target resources are now released.
        assertThat(targetSurface.isValid).isFalse()
        assertThat(targetRenderer.isReleased).isTrue()
    }

    @Test
    fun idleTeardownWithoutInputOrOutput_delaysTargetSurfaceReleaseUntilCleanupDelay() {
        // Arrange: active session with no registered output.
        startSession()
        completeSessionCreation(0)
        val oldOutputRenderer = outputRenderer()
        val oldTargetSurface = client.createSessionOptions[0].target

        // Act: close the upstream SurfaceRequest and let the 2s idle release trigger full
        // teardown (outputsEmpty && noRequest -> destroySessionInternal()).
        surfaceRequests[0].deferrableSurface.close()
        shadowOf(getMainLooper()).idleFor(2, TimeUnit.SECONDS)

        // Assert: session is released and state is OFF, while detached targetSurface stays valid
        // and drains during the 350 ms cleanup cooldown before release.
        assertThat(createdSessions[0].releaseCount).isEqualTo(1)
        assertThat(currentState()).isEqualTo(LowLightBoostStateSnapshot.OFF)
        assertThat(oldTargetSurface.isValid).isTrue()
        assertThat(oldOutputRenderer.isReleased).isFalse()

        // Act: advance past SESSION_CLEANUP_DELAY_MS (350 ms).
        shadowOf(getMainLooper()).idleFor(400, TimeUnit.MILLISECONDS)

        // Assert: detached target resources are released.
        assertThat(oldTargetSurface.isValid).isFalse()
        assertThat(oldOutputRenderer.isReleased).isTrue()
    }

    @Test
    fun disabledBindThenEnable_immediateSessionDeathRecoversWithFullBudget() {
        // Arrange: bind disabled with registered output, enable to start creation.
        processor.isLowLightBoostEnabled = false
        startSession()
        processor.onOutputSurface(FakeSurfaceOutput(outputSurface))
        processor.isLowLightBoostEnabled = true
        shadowOf(getMainLooper()).idle()
        assertThat(client.createSessionCount).isEqualTo(1)
        val initialAttemptCount = client.createSessionCount

        // Act: initial session 0 terminates immediately upon creation -> should recover after the
        // 350ms release cleanup delay without hitting a 2s cooldown, and allow all
        // MAX_AUTO_RECOVERY_ATTEMPTS (3) recoveries.
        completeSessionCreation(0)
        client.callbacks[0].onSessionDestroyed()
        shadowOf(getMainLooper()).idleFor(400, TimeUnit.MILLISECONDS)
        assertThat(client.createSessionCount).isEqualTo(initialAttemptCount + 1)

        // Subsequent deaths trigger remaining recovery attempts across intervals up to the cap.
        for (attempt in 1 until MAX_AUTO_RECOVERY_ATTEMPTS) {
            shadowOf(getMainLooper()).idleFor(2, TimeUnit.SECONDS)
            completeSessionCreation(attempt)
            client.callbacks[attempt].onSessionDestroyed()
            shadowOf(getMainLooper()).idleFor(400, TimeUnit.MILLISECONDS)
        }
        assertThat(client.createSessionCount)
            .isEqualTo(initialAttemptCount + MAX_AUTO_RECOVERY_ATTEMPTS)

        shadowOf(getMainLooper()).idleFor(2, TimeUnit.SECONDS)
        sessionManager.triggerAutoRecoveryIfNeeded(processor)
        shadowOf(getMainLooper()).idleFor(400, TimeUnit.MILLISECONDS)
        assertThat(client.createSessionCount)
            .isEqualTo(initialAttemptCount + MAX_AUTO_RECOVERY_ATTEMPTS)
    }

    @Test
    fun synchronousCreationSettlementDuringRecovery_respectsRecoveryCapAndInterval() {
        // Arrange: release initial session cleanly and wait past cooldown so recovery #1 starts
        // with no prior release delay, then settle createSession synchronously with an immediately
        // dying session. recoveryPolicy must be updated before creation so re-entry stays
        // throttled.
        startSession()
        completeSessionCreation(0)
        val initialOutput = FakeSurfaceOutput(outputSurface)
        processor.onOutputSurface(initialOutput)
        initialOutput.listener?.accept(
            SurfaceOutput.Event.of(SurfaceOutput.Event.EVENT_REQUEST_CLOSE, initialOutput)
        )
        shadowOf(getMainLooper()).idleFor(2, TimeUnit.SECONDS)
        assertThat(createdSessions[0].releaseCount).isEqualTo(1)
        assertThat(client.createSessionCount).isEqualTo(1)

        client.createSessionTask = {
            val failingSession = FakeLowLightBoostSession().apply { throwOnCall = true }
            createdSessions.add(failingSession)
            Tasks.forResult(failingSession)
        }

        // Act 1: registering output starts recovery #1; synchronous death must NOT queue a second
        // creation inside the 2s interval even after the 350ms release cleanup delay passes.
        processor.onOutputSurface(FakeSurfaceOutput(outputSurface))
        shadowOf(getMainLooper()).idleFor(1, TimeUnit.SECONDS)
        assertThat(client.createSessionCount).isEqualTo(2)

        // Act 2: advancing past interval repeats up to MAX_AUTO_RECOVERY_ATTEMPTS (3) and caps.
        repeat(MAX_AUTO_RECOVERY_ATTEMPTS + 2) {
            shadowOf(getMainLooper()).idleFor(2, TimeUnit.SECONDS)
            sessionManager.triggerAutoRecoveryIfNeeded(processor)
            shadowOf(getMainLooper()).idleFor(400, TimeUnit.MILLISECONDS)
        }
        assertThat(client.createSessionCount).isEqualTo(1 + MAX_AUTO_RECOVERY_ATTEMPTS)
    }

    @Test
    fun disableIgnoresLateSceneCallbackAndDisabledReuseClearsBoostStrength() {
        // Arrange: session reaches ACTIVE via SceneDetectorCallback.
        startSession()
        completeSessionCreation(0)
        processor.onOutputSurface(FakeSurfaceOutput(outputSurface))
        val sceneCallback = requireNotNull(createdSessions[0].sceneDetectorCallback)
        sceneCallback.onSceneBrightnessChanged(createdSessions[0], 1.0f)
        shadowOf(getMainLooper()).idle()
        assertThat(currentState()).isEqualTo(LowLightBoostStateSnapshot.ACTIVE)

        // Act 1: disable, then deliver late SceneDetectorCallback carrying high boostStrength.
        processor.isLowLightBoostEnabled = false
        shadowOf(getMainLooper()).idle()
        sceneCallback.onSceneBrightnessChanged(createdSessions[0], 1.0f)
        shadowOf(getMainLooper()).idle()
        assertThat(currentState()).isEqualTo(LowLightBoostStateSnapshot.OFF)

        // Act 2: re-enable -> must start INACTIVE rather than flashing stale ACTIVE.
        processor.isLowLightBoostEnabled = true
        shadowOf(getMainLooper()).idle()
        assertThat(currentState()).isEqualTo(LowLightBoostStateSnapshot.INACTIVE)

        // Act 3: drive ACTIVE again, then swap to a second disabled processor reusing same stream.
        sceneCallback.onSceneBrightnessChanged(createdSessions[0], 1.0f)
        shadowOf(getMainLooper()).idle()
        assertThat(currentState()).isEqualTo(LowLightBoostStateSnapshot.ACTIVE)

        val secondProcessor =
            PlayServicesLowLightBoostSurfaceProcessor(context, { client }, sessionManager)
        secondProcessor.isLowLightBoostEnabled = false
        val newRequest = SurfaceRequest(Size(1920, 1080), FakeCamera("0"), DynamicRange.SDR, FPS) {}
        surfaceRequests.add(newRequest)
        sessionManager.bindInputSurfaceRequest(
            secondProcessor,
            newRequest,
            newRequest.camera.cameraInfoInternal,
            "0",
        )
        sessionManager.provideInputSurfaceAndPrepareSession(
            secondProcessor,
            newRequest,
            Size(1920, 1080),
            "0",
        )
        shadowOf(getMainLooper()).idle()
        assertThat(secondProcessor.committedSnapshot).isEqualTo(LowLightBoostStateSnapshot.OFF)

        secondProcessor.isLowLightBoostEnabled = true
        shadowOf(getMainLooper()).idle()
        assertThat(secondProcessor.committedSnapshot).isEqualTo(LowLightBoostStateSnapshot.INACTIVE)
    }

    @Test
    fun snapshot_nonOwnerProcessor_failsImmediately() {
        // Arrange: processor owns the active session and stream.
        startSession()
        processor.onOutputSurface(FakeSurfaceOutput(outputSurface))
        val otherProcessor =
            PlayServicesLowLightBoostSurfaceProcessor(context, { client }, sessionManager)

        // Act.
        val future = otherProcessor.snapshot(90, 0)

        // Assert.
        val error = assertThrows(ExecutionException::class.java) { future.get() }
        assertThat(error.cause).hasMessageThat().contains("pipeline is not ready")
    }

    @Test
    fun snapshot_boostedMode_capturesFromOutputBridge() {
        // Arrange: capture JPEG writes in boosted mode.
        val writtenJpegs = mutableListOf<Pair<Surface, ByteArray>>()
        createSessionManager(
            jpegWriter = { surface, bytes ->
                writtenJpegs.add(surface to bytes)
                true
            }
        )
        startSession()
        completeSessionCreation(0)
        val jpegTexture = SurfaceTexture(OUTPUT_TEXTURE_NAME + 1)
        val jpegSurface = Surface(jpegTexture)
        try {
            processor.onOutputSurface(FakeSurfaceOutput(outputSurface))
            processor.onOutputSurface(FakeSurfaceOutput(jpegSurface, format = ImageFormat.JPEG))
            // Deliver one frame pair first so the router exits warm-up passthrough and enters
            // boosted mode before taking the snapshot.
            sessionManager.onInputBridgeFrameAvailable(nextTimestampNs(), IDENTITY)
            sessionManager.onOutputBridgeFrameAvailable(lastTimestampNs, IDENTITY)

            // Act: request snapshot while in boosted mode and deliver the next boosted frame.
            val future = processor.snapshot(90, 90)
            sessionManager.onInputBridgeFrameAvailable(nextTimestampNs(), IDENTITY)
            sessionManager.onOutputBridgeFrameAvailable(lastTimestampNs, IDENTITY)
            shadowOf(getMainLooper()).idle()

            // Assert: snapshot captured from outputBridge (boosted), not inputBridge.
            future.get()
            assertThat(outputRenderer().snapshotCalls).hasSize(1)
            assertThat(outputRenderer().snapshotCalls[0].first).isEqualTo(Size(1080, 1920))
            assertThat(outputRenderer().snapshotBitmaps.all { it.isRecycled }).isTrue()
            assertThat(inputRenderer().snapshotCalls).isEmpty()
            assertThat(writtenJpegs).hasSize(1)
            assertThat(writtenJpegs[0].first).isSameInstanceAs(jpegSurface)
        } finally {
            jpegSurface.release()
            jpegTexture.release()
        }
    }

    @Test
    fun unregisterPrivateWhileJpegRegistered_keepsSessionWarmUntilJpegUnregistered() {
        // Arrange: both PRIVATE and JPEG outputs registered.
        startSession()
        completeSessionCreation(0)
        val jpegTexture = SurfaceTexture(OUTPUT_TEXTURE_NAME + 1)
        val jpegSurface = Surface(jpegTexture)
        try {
            val privateOutput = FakeSurfaceOutput(outputSurface)
            val jpegOutput = FakeSurfaceOutput(jpegSurface, format = ImageFormat.JPEG)
            processor.onOutputSurface(privateOutput)
            processor.onOutputSurface(jpegOutput)

            // Act 1: unregister PRIVATE output while JPEG stays registered.
            sessionManager.renderPipeline.unregisterOutputSurface(privateOutput)
            sessionManager.scheduleSessionReleaseIfIdle()
            shadowOf(getMainLooper()).idleFor(3, TimeUnit.SECONDS)

            // Assert 1: session remains active while JPEG output is registered.
            assertThat(sessionManager.renderPipeline.isOutputSurfacesEmpty()).isFalse()
            assertThat(createdSessions[0].releaseCount).isEqualTo(0)

            // Act 2: unregister JPEG output -> idle timeout releases the session.
            sessionManager.renderPipeline.unregisterOutputSurface(jpegOutput)
            sessionManager.scheduleSessionReleaseIfIdle()
            shadowOf(getMainLooper()).idleFor(3, TimeUnit.SECONDS)

            // Assert 2.
            assertThat(sessionManager.renderPipeline.isOutputSurfacesEmpty()).isTrue()
            assertThat(createdSessions[0].releaseCount).isEqualTo(1)
        } finally {
            jpegSurface.release()
            jpegTexture.release()
        }
    }

    @Test
    fun pendingSnapshot_streamClosedGlInitFailedAndOwnerReplaced_failsImmediately() {
        // Case A: closing upstream SurfaceRequest fails pending snapshot immediately even while
        // both PRIVATE and JPEG outputs remain registered.
        startSession()
        val jpegTexture = SurfaceTexture(OUTPUT_TEXTURE_NAME + 1)
        val jpegSurface = Surface(jpegTexture)
        try {
            processor.onOutputSurface(FakeSurfaceOutput(outputSurface))
            processor.onOutputSurface(FakeSurfaceOutput(jpegSurface, format = ImageFormat.JPEG))
            val streamClosedFuture = processor.snapshot(90, 0)
            surfaceRequests[0].deferrableSurface.close()
            shadowOf(getMainLooper()).idle()

            assertThat(streamClosedFuture.isDone).isTrue()
            val closedError =
                assertThrows(ExecutionException::class.java) { streamClosedFuture.get() }
            assertThat(closedError.cause).hasMessageThat().contains("camera stream closed")

            // Case B: processor ownership transfer fails pending snapshots from the prior owner.
            startSession()
            val ownerReplacedFuture = processor.snapshot(90, 0)
            val secondProcessor =
                PlayServicesLowLightBoostSurfaceProcessor(context, { client }, sessionManager)
            val newRequest =
                SurfaceRequest(Size(1920, 1080), FakeCamera("0"), DynamicRange.SDR, FPS) {}
            surfaceRequests.add(newRequest)
            sessionManager.bindInputSurfaceRequest(
                secondProcessor,
                newRequest,
                newRequest.camera.cameraInfoInternal,
                "0",
            )
            assertThat(ownerReplacedFuture.isDone).isTrue()
            val replacedError =
                assertThrows(ExecutionException::class.java) { ownerReplacedFuture.get() }
            assertThat(replacedError.cause).hasMessageThat().contains("processor replaced")

            // Case B2: rebinding a new stream to the same processor fails pending snapshots.
            secondProcessor.onOutputSurface(
                FakeSurfaceOutput(jpegSurface, format = ImageFormat.JPEG)
            )
            val streamReplacedFuture = secondProcessor.snapshot(90, 0)
            val replacementRequest =
                SurfaceRequest(Size(1920, 1080), FakeCamera("0"), DynamicRange.SDR, FPS) {}
            surfaceRequests.add(replacementRequest)
            sessionManager.bindInputSurfaceRequest(
                secondProcessor,
                replacementRequest,
                replacementRequest.camera.cameraInfoInternal,
                "0",
            )
            assertThat(streamReplacedFuture.isDone).isTrue()
            val streamReplacedError =
                assertThrows(ExecutionException::class.java) { streamReplacedFuture.get() }
            assertThat(streamReplacedError.cause)
                .hasMessageThat()
                .contains("camera stream replaced")

            // Case C: failed OpenGL initialization on input bridge rejects snapshots immediately.
            sessionManager.destroySessionInternal()
            createSessionManager(failGlInit = true)
            startSession()
            processor.onOutputSurface(FakeSurfaceOutput(jpegSurface, format = ImageFormat.JPEG))
            val glFailFuture = processor.snapshot(90, 0)
            val glFailError = assertThrows(ExecutionException::class.java) { glFailFuture.get() }
            assertThat(glFailError.cause).hasMessageThat().contains("pipeline is not ready")
        } finally {
            jpegSurface.release()
            jpegTexture.release()
        }
    }

    @Test
    fun snapshot_duringBrightSceneBypass_capturesFromInputBridgeAndIgnoresProbeDrains() {
        // Arrange: enter bright-scene bypass (boostStrength < 0.05 for >= 1000 ms with matched
        // timestamps) with Preview + JPEG outputs.
        val writtenJpegs = mutableListOf<Pair<Surface, ByteArray>>()
        createSessionManager(
            jpegWriter = { surface, bytes ->
                writtenJpegs.add(surface to bytes)
                true
            }
        )
        var registeredCallback: CameraCaptureCallback? = null
        val cameraInfo =
            object : ForwardingCameraInfo(FakeCameraInfoInternal("0")) {
                override fun addSessionCaptureCallback(
                    executor: Executor,
                    callback: CameraCaptureCallback,
                ) {
                    registeredCallback = callback
                }

                override fun removeSessionCaptureCallback(callback: CameraCaptureCallback) {
                    if (registeredCallback === callback) {
                        registeredCallback = null
                    }
                }
            }
        val surfaceRequest =
            SurfaceRequest(Size(1920, 1080), FakeCamera(cameraInfo), DynamicRange.SDR, FPS) {}
        surfaceRequests.add(surfaceRequest)
        sessionManager.bindInputSurfaceRequest(processor, surfaceRequest, cameraInfo, "0")
        sessionManager.provideInputSurfaceAndPrepareSession(
            processor = processor,
            surfaceRequest = surfaceRequest,
            resolution = Size(1920, 1080),
            cameraId = "0",
        )
        completeSessionCreation(0)

        val jpegTexture = SurfaceTexture(OUTPUT_TEXTURE_NAME + 1)
        val jpegSurface = Surface(jpegTexture)
        try {
            processor.onOutputSurface(FakeSurfaceOutput(outputSurface))
            processor.onOutputSurface(FakeSurfaceOutput(jpegSurface, format = ImageFormat.JPEG))

            val callback = requireNotNull(registeredCallback)
            val session = createdSessions[0]
            val sceneCallback = requireNotNull(session.sceneDetectorCallback)
            val warmTs = nextTimestampNs()
            callback.onCaptureCompleted(
                0,
                fakeCameraCaptureResult(
                    Shadow.newInstanceOf(TotalCaptureResult::class.java),
                    warmTs,
                ),
            )
            sessionManager.onInputBridgeFrameAvailable(warmTs, IDENTITY)
            sessionManager.onOutputBridgeFrameAvailable(warmTs, IDENTITY)
            sceneCallback.onSceneBrightnessChanged(session, 0.0f)
            shadowOf(getMainLooper()).idle()

            repeat(11) {
                shadowOf(getMainLooper()).idleFor(FRAME_INTERVAL_MS, TimeUnit.MILLISECONDS)
                val ts = nextTimestampNs()
                callback.onCaptureCompleted(
                    0,
                    fakeCameraCaptureResult(
                        Shadow.newInstanceOf(TotalCaptureResult::class.java),
                        ts,
                    ),
                )
                sessionManager.onInputBridgeFrameAvailable(ts, IDENTITY)
                sessionManager.onOutputBridgeFrameAvailable(ts, IDENTITY)
            }
            shadowOf(getMainLooper()).idleFor(200, TimeUnit.MILLISECONDS)
            inputRenderer().snapshotCalls.clear()
            outputRenderer().snapshotCalls.clear()

            // Act 1: while in bright bypass, a silent probe output drain does NOT consume a pending
            // snapshot; the next bypassed input frame captures via inputBridge.
            val snapshotFuture = processor.snapshot(90, 90)
            val probeTs = nextTimestampNs()
            callback.onCaptureCompleted(
                0,
                fakeCameraCaptureResult(
                    Shadow.newInstanceOf(TotalCaptureResult::class.java),
                    probeTs,
                ),
            )
            sessionManager.onOutputBridgeFrameAvailable(probeTs, IDENTITY)
            assertThat(snapshotFuture.isDone).isFalse()

            sessionManager.onInputBridgeFrameAvailable(probeTs, IDENTITY)
            shadowOf(getMainLooper()).idle()

            // Assert.
            snapshotFuture.get()
            assertThat(inputRenderer().snapshotCalls).hasSize(1)
            assertThat(inputRenderer().snapshotCalls[0].first).isEqualTo(Size(1080, 1920))
            assertThat(inputRenderer().snapshotBitmaps.all { it.isRecycled }).isTrue()
            assertThat(outputRenderer().snapshotCalls).isEmpty()
            assertThat(writtenJpegs).hasSize(1)
            assertThat(writtenJpegs[0].first).isSameInstanceAs(jpegSurface)
        } finally {
            jpegSurface.release()
            jpegTexture.release()
        }
    }

    private var lastTimestampNs = 0L

    private fun nextTimestampNs(): Long {
        lastTimestampNs += FRAME_INTERVAL_MS * 1_000_000L
        return lastTimestampNs
    }

    /** Advances the camera timestamps by [durationMs], like a pause of the camera stream. */
    private fun skipCameraTimestamps(durationMs: Long) {
        lastTimestampNs += durationMs * 1_000_000L
    }

    /** Sends a camera frame every [FRAME_INTERVAL_MS] for [durationMs]. */
    private fun feedCameraFrames(durationMs: Long) {
        repeat((durationMs / FRAME_INTERVAL_MS).toInt()) {
            shadowOf(getMainLooper()).idleFor(FRAME_INTERVAL_MS, TimeUnit.MILLISECONDS)
            sessionManager.onInputBridgeFrameAvailable(nextTimestampNs(), IDENTITY)
        }
    }

    private fun inputRenderer(): FakeGlRenderer =
        sessionManager.renderPipeline.inputBridge.glRenderer as FakeGlRenderer

    private fun outputRenderer(): FakeGlRenderer =
        sessionManager.renderPipeline.outputBridge.glRenderer as FakeGlRenderer

    private fun startSession(resolution: Size = Size(1920, 1080)) {
        val surfaceRequest = SurfaceRequest(resolution, FakeCamera("0"), DynamicRange.SDR, FPS) {}
        surfaceRequests.add(surfaceRequest)
        sessionManager.bindInputSurfaceRequest(
            processor,
            surfaceRequest,
            surfaceRequest.camera.cameraInfoInternal,
            "0",
        )
        sessionManager.provideInputSurfaceAndPrepareSession(
            processor = processor,
            surfaceRequest = surfaceRequest,
            resolution = resolution,
            cameraId = "0",
        )
        shadowOf(getMainLooper()).idle()
    }

    private fun completeSessionCreation(index: Int) {
        val session = FakeLowLightBoostSession()
        createdSessions.add(session)
        client.createSessionResults[index].setResult(session)
        shadowOf(getMainLooper()).idle()
    }

    private fun currentState(): LowLightBoostStateSnapshot {
        shadowOf(getMainLooper()).idle()
        return processor.committedSnapshot
    }

    private companion object {
        private const val OUTPUT_TEXTURE_NAME = 3
        private val IDENTITY = FloatArray(16).apply { Matrix.setIdentityM(this, 0) }
        private const val MAX_AUTO_RECOVERY_ATTEMPTS = 3
        private const val MAX_RETRIES = 3
        private const val FRAME_INTERVAL_MS = 100L
        private val FPS = SurfaceRequest.FRAME_RATE_RANGE_UNSPECIFIED
    }
}
