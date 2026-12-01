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

import android.graphics.SurfaceTexture
import android.hardware.camera2.TotalCaptureResult
import android.opengl.Matrix
import android.os.Build
import android.os.Handler
import android.os.Looper.getMainLooper
import android.util.Size
import android.view.Surface
import androidx.test.filters.SdkSuppress
import com.google.android.gms.cameralowlight.LowLightBoostSession
import com.google.common.truth.Truth.assertThat
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowSystemClock

/** Verifies [LowLightBoostFrameRouter] with a fake session and fake OpenGL renderers. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Config.TARGET_SDK])
// Tells lint that the test needs API level 30 for LowLightBoostSession.
@SdkSuppress(minSdkVersion = Build.VERSION_CODES.R)
class LowLightBoostFrameRouterTest {

    private val renderPipeline =
        LowLightBoostRenderPipeline(
            glHandler = Handler(getMainLooper()),
            rendererFactory = { FakeGlRenderer() },
            onInputFrameAvailable = { _, _ -> },
            onOutputFrameAvailable = { _, _ -> },
        )
    private val blockingCalls = BlockingCallTracker()
    private val host = FakeHost()
    private val router = LowLightBoostFrameRouter(renderPipeline, blockingCalls, host)
    private val session = FakeLowLightBoostSession()
    private val outputTexture = SurfaceTexture(OUTPUT_TEXTURE_NAME)
    private val outputSurface = Surface(outputTexture)
    private var lastTimestampNs = 0L

    @Before
    fun setUp() {
        renderPipeline.ensureInputGlInitialized(Size(1920, 1080))
        renderPipeline.ensureBoostedGlInitialized(Size(1920, 1080))
        renderPipeline.registerOutputSurface(FakeSurfaceOutput(outputSurface), outputSurface)
    }

    @After
    fun tearDown() {
        renderPipeline.releaseBridges()
        session.release()
        session.cameraSurfaceTexture.release()
        outputSurface.release()
        outputTexture.release()
    }

    @Test
    fun boostDisabled_rendersPassthroughFrames() {
        // Act.
        feedCameraFrames(count = 3)

        // Assert.
        assertThat(inputRenderer().renderedSurfaces)
            .containsExactly(outputSurface, outputSurface, outputSurface)
        assertThat(host.sessionNeededCount).isEqualTo(0)
    }

    @Test
    fun boostEnabledWithoutSession_reportsSessionNeeded() {
        // Arrange.
        host.isEnabled = true

        // Act.
        feedCameraFrames(count = 3)

        // Assert: frames are still passed through.
        assertThat(host.sessionNeededCount).isEqualTo(3)
        assertThat(inputRenderer().renderedSurfaces).contains(outputSurface)
    }

    @Test
    fun outputShowsPassthroughFramesUntilFirstBoostedFrame() {
        // Arrange.
        startBoosting()

        // Act: a camera frame arrives before any boosted frame.
        router.onInputFrameAvailable(1_000L, IDENTITY)

        // Assert: the frame is sent to the session and also shown as a passthrough frame.
        assertThat(inputRenderer().renderedSurfaces)
            .containsExactly(session.cameraSurfaceForTest, outputSurface)
            .inOrder()

        // Act: the first boosted frame arrives, then another camera frame.
        router.onOutputFrameAvailable(1_000L + 1, IDENTITY)
        inputRenderer().renderedSurfaces.clear()
        router.onInputFrameAvailable(2_000L, IDENTITY)

        // Assert: the output shows boosted frames, and camera frames only go to the session.
        assertThat(outputRenderer().renderedSurfaces).containsExactly(outputSurface)
        assertThat(inputRenderer().renderedSurfaces).containsExactly(session.cameraSurfaceForTest)
        assertThat(inputRenderer().registeredSurfaces).doesNotContain(outputSurface)
    }

    @Test
    fun boostedFrameOfShownPassthroughFrame_isDropped() {
        // Arrange.
        startBoosting()
        router.onInputFrameAvailable(2_000L, IDENTITY)

        // Act: the boosted frame of the camera frame already shown arrives, then a new one.
        router.onOutputFrameAvailable(2_000L, IDENTITY)
        val renderedAfterShownFrame = outputRenderer().renderedSurfaces.toList()
        inputRenderer().renderedSurfaces.clear()
        router.onInputFrameAvailable(3_000L, IDENTITY)
        router.onOutputFrameAvailable(3_000L, IDENTITY)

        // Assert: the frame already shown is dropped, so the output timestamps always increase,
        // and no more passthrough frames are shown.
        assertThat(renderedAfterShownFrame).isEmpty()
        assertThat(inputRenderer().renderedSurfaces).containsExactly(session.cameraSurfaceForTest)
        assertThat(outputRenderer().renderedSurfaces).containsExactly(outputSurface)
    }

    @Test
    fun sessionWithoutBoostedFrames_isReportedUnusableAfterFirstFrameTimeout() {
        // Arrange.
        startBoosting()

        // Act: camera frames keep arriving for 6 seconds (3 seconds plus 3 extra seconds for
        // the first boosted frame), then for a little longer.
        feedCameraFrames(count = 60)
        val unusableAfterSixSeconds = host.unusableSessions.toList()
        feedCameraFrames(count = 2)

        // Assert.
        assertThat(unusableAfterSixSeconds).isEmpty()
        assertThat(host.unusableSessions).contains(session)
    }

    @Test
    fun sessionThatStopsProducingFrames_isReportedUnusableAfterThreeSeconds() {
        // Arrange: the session produces a boosted frame.
        startBoosting()
        feedCameraFrames(count = 1)
        router.onOutputFrameAvailable(lastTimestampNs, IDENTITY)

        // Act: camera frames keep arriving for 3 seconds without boosted frames, then for a
        // little longer.
        feedCameraFrames(count = 30)
        val unusableAfterThreeSeconds = host.unusableSessions.toList()
        feedCameraFrames(count = 2)

        // Assert.
        assertThat(unusableAfterThreeSeconds).isEmpty()
        assertThat(host.unusableSessions).contains(session)
    }

    @Test
    fun cameraFramesResumeAfterPause_restartBoostedFrameTracking() {
        // Arrange: the session produces boosted frames.
        startBoosting()
        feedCameraFrames(count = 1)
        router.onOutputFrameAvailable(lastTimestampNs, IDENTITY)

        // Act: the camera stream pauses, e.g. while the app is in the background, then resumes.
        shadowOf(getMainLooper()).idleFor(10, TimeUnit.SECONDS)
        lastTimestampNs += TimeUnit.SECONDS.toNanos(10)
        inputRenderer().renderedSurfaces.clear()
        feedCameraFrames(count = 1)

        // Assert: the session isn't reported unusable, and passthrough frames are shown until a
        // boosted frame arrives.
        assertThat(host.resumedCount).isEqualTo(1)
        assertThat(host.unusableSessions).isEmpty()
        assertThat(inputRenderer().renderedSurfaces).contains(outputSurface)
    }

    @Test
    fun boostDisabled_sessionIsNotReportedUnusableWithoutBoostedFrames() {
        // Arrange.
        host.activeSession = session

        // Act.
        feedCameraFrames(count = 70)

        // Assert.
        assertThat(host.unusableSessions).isEmpty()
        assertThat(inputRenderer().renderedSurfaces).doesNotContain(session.cameraSurfaceForTest)
    }

    @Test
    fun boostedOutputStall_fallsBackToPassthroughAndDropsLaggedResumedFrames() {
        // Arrange: boosted output runs past the initial 1000 ms catch-up window.
        startBoosting()
        repeat(12) {
            feedCameraFrames(count = 1)
            router.onOutputFrameAvailable(nextTimestampNs(), IDENTITY)
        }
        assertThat(outputRenderer().renderedSurfaces).contains(outputSurface)
        outputRenderer().renderedSurfaces.clear()
        inputRenderer().renderedSurfaces.clear()

        // Act: session silently stops producing boosted frames across >=3 frames / >=350 ms.
        feedCameraFrames(count = 4) // 400 ms without boosted output

        // Assert: preview falls back to passthrough without destroying the session yet.
        assertThat(host.unusableSessions).isEmpty()
        assertThat(inputRenderer().renderedSurfaces).contains(outputSurface)
        val passthroughTs = lastTimestampNs

        // Act: session resumes after soft fallback with a lagged frame (<= passthroughTs), then a
        // newer frame (> passthroughTs). Even though >1000 ms elapsed since the first boosted
        // frame, the catch-up window anchored to the resume switch drops the lagged frame.
        router.onOutputFrameAvailable(passthroughTs - 1, IDENTITY)
        assertThat(outputRenderer().renderedSurfaces).isEmpty()
        val newerTs = nextTimestampNs()
        router.onOutputFrameAvailable(newerTs, IDENTITY)
        assertThat(outputRenderer().renderedSurfaces).containsExactly(outputSurface)
    }

    @Test
    fun sessionCameraSurfaceRenderFailure_immediatelyFallsBackAndReportsSessionUnusable() {
        // Arrange: start boosting with boosted output active, then fail rendering to camSurface.
        startBoosting()
        router.onInputFrameAvailable(nextTimestampNs(), IDENTITY)
        router.onOutputFrameAvailable(lastTimestampNs, IDENTITY)
        inputRenderer().renderedSurfaces.clear()
        outputRenderer().renderedSurfaces.clear()
        inputRenderer().failRenderSurfaces.add(session.cameraSurfaceForTest)

        // Act.
        router.onInputFrameAvailable(nextTimestampNs(), IDENTITY)

        // Assert: passthrough renders immediately and the session is reported unusable.
        assertThat(inputRenderer().renderedSurfaces).containsExactly(outputSurface)
        assertThat(host.unusableSessions).containsExactly(session)
    }

    @Test
    fun cameraStreamPause_isReportedAsResumed() {
        // Arrange.
        feedCameraFrames(count = 3)

        // Act: the camera stream pauses, then resumes.
        shadowOf(getMainLooper()).idleFor(5, TimeUnit.SECONDS)
        lastTimestampNs += TimeUnit.SECONDS.toNanos(5)
        feedCameraFrames(count = 1)

        // Assert.
        assertThat(host.resumedCount).isEqualTo(1)
    }

    @Test
    fun gapCausedByBlockingCall_isNotReportedAsResumed() {
        // Arrange.
        feedCameraFrames(count = 3)

        // Act: a synchronous Google Play Services call blocks the GL thread, so the camera
        // timestamps jump.
        blockingCalls.call { ShadowSystemClock.advanceBy(5, TimeUnit.SECONDS) }
        lastTimestampNs += TimeUnit.SECONDS.toNanos(5)
        feedCameraFrames(count = 1)

        // Assert.
        assertThat(host.resumedCount).isEqualTo(0)
    }

    @Test
    fun framesDrainedAfterBlockingCall_areNotReportedAsResumed() {
        // Arrange: a synchronous Google Play Services call blocks the GL thread for 5 seconds.
        feedCameraFrames(count = 3)
        blockingCalls.call { ShadowSystemClock.advanceBy(5, TimeUnit.SECONDS) }

        // Act: the frames queued during the call are handled right away, followed by a frame
        // after the ones the camera dropped meanwhile.
        repeat(3) { router.onInputFrameAvailable(nextTimestampNs(), IDENTITY) }
        lastTimestampNs += TimeUnit.SECONDS.toNanos(5)
        router.onInputFrameAvailable(nextTimestampNs(), IDENTITY)
        feedCameraFrames(count = 3)

        // Assert.
        assertThat(host.resumedCount).isEqualTo(0)
    }

    @Test
    fun newCameraStream_isNotReportedAsResumed() {
        // Arrange.
        feedCameraFrames(count = 3)
        shadowOf(getMainLooper()).idleFor(5, TimeUnit.SECONDS)

        // Act: a new camera stream starts, whose timestamps don't follow the previous ones.
        router.resetCameraStreamTimestamps()
        lastTimestampNs += TimeUnit.SECONDS.toNanos(5)
        feedCameraFrames(count = 1)

        // Assert.
        assertThat(host.resumedCount).isEqualTo(0)
    }

    @Test
    fun brightBypass_sustainedBrightWithTimestampMatch_usesPassthroughAnd5HzMatchedProbes() {
        // Arrange: start boosting, confirm timestamp domain match, and establish boosted output.
        startBoosting()
        val warmTsNs = nextTimestampNs()
        router.onCaptureResult(session, newCaptureResult(), warmTsNs)
        router.onInputFrameAvailable(warmTsNs, IDENTITY)
        router.onOutputFrameAvailable(warmTsNs, IDENTITY)
        host.boostStrength = 0.0f

        // First frame after boosted output arms the bright timer (elapsed 0 ms < 1000 ms) -> full.
        val armTsNs = nextTimestampNs()
        router.onCaptureResult(session, newCaptureResult(), armTsNs)
        router.onInputFrameAvailable(armTsNs, IDENTITY)
        router.onOutputFrameAvailable(armTsNs, IDENTITY)

        // Still before 1000 ms sustained bright threshold -> full rate.
        shadowOf(getMainLooper()).idleFor(500, TimeUnit.MILLISECONDS)
        val preBypassTsNs = nextTimestampNs()
        host.forwardedCaptureResults.clear()
        router.onCaptureResult(session, newCaptureResult(), preBypassTsNs)
        router.onInputFrameAvailable(preBypassTsNs, IDENTITY)
        router.onOutputFrameAvailable(preBypassTsNs, IDENTITY)
        assertThat(host.forwardedCaptureResults).hasSize(1)

        // Act 1: sustain bright scene past 1000 ms with continuous frames (no stream pause) and
        // enter bright bypass on the first frame past 1000 ms, then advance 200 ms to the next
        // probe boundary and test both capture-before-frame and frame-before-capture orders.
        shadowOf(getMainLooper()).idleFor(600, TimeUnit.MILLISECONDS)
        val enterTs = nextTimestampNs()
        router.onCaptureResult(session, newCaptureResult(), enterTs)
        router.onInputFrameAvailable(enterTs, IDENTITY)
        router.onOutputFrameAvailable(enterTs, IDENTITY)

        shadowOf(getMainLooper()).idleFor(200, TimeUnit.MILLISECONDS)
        inputRenderer().renderedSurfaces.clear()
        outputRenderer().renderedSurfaces.clear()
        host.forwardedCaptureResults.clear()

        // t=0 of bypass: capture arrives BEFORE frame -> probe fires immediately & forwards match.
        val ts0 = nextTimestampNs()
        val cr0 = newCaptureResult()
        router.onCaptureResult(session, cr0, ts0)
        assertThat(host.forwardedCaptureResults).isEmpty()
        router.onInputFrameAvailable(ts0, IDENTITY)
        assertThat(host.forwardedCaptureResults).containsExactly(cr0)
        // Output bridge drains silently without rendering bright frames to downstream display.
        router.onOutputFrameAvailable(ts0, IDENTITY)
        assertThat(outputRenderer().renderedSurfaces).isEmpty()

        // t=100 ms: non-probe frame -> passthrough only, buffered metadata NOT forwarded.
        shadowOf(getMainLooper()).idleFor(100, TimeUnit.MILLISECONDS)
        val ts1 = nextTimestampNs()
        router.onCaptureResult(session, newCaptureResult(), ts1)
        router.onInputFrameAvailable(ts1, IDENTITY)

        // t=200 ms: frame arrives BEFORE capture -> probe fires, capture arrives late & matches.
        shadowOf(getMainLooper()).idleFor(100, TimeUnit.MILLISECONDS)
        val ts2 = nextTimestampNs()
        val cr2 = newCaptureResult()
        router.onInputFrameAvailable(ts2, IDENTITY)
        assertThat(host.forwardedCaptureResults).containsExactly(cr0)
        router.onCaptureResult(session, cr2, ts2)
        assertThat(host.forwardedCaptureResults).containsExactly(cr0, cr2).inOrder()

        // Passthrough rendered all 3 frames, while GMS camSurface received only the 2 probes.
        val passthroughCount = inputRenderer().renderedSurfaces.count { it === outputSurface }
        val gmsFeedCount =
            inputRenderer().renderedSurfaces.count { it === session.cameraSurfaceForTest }
        assertThat(passthroughCount).isEqualTo(3)
        assertThat(gmsFeedCount).isEqualTo(2)

        // Act 2: scene becomes dim (>= 0.05f) -> exits bright bypass on next frame, drops the
        // older in-flight probe output via the catch-up filter, and renders the next dark frame.
        host.boostStrength = 0.06f
        inputRenderer().renderedSurfaces.clear()
        host.forwardedCaptureResults.clear()
        val darkTs1 = nextTimestampNs()
        val darkCr1 = newCaptureResult()
        router.onCaptureResult(session, darkCr1, darkTs1)
        router.onInputFrameAvailable(darkTs1, IDENTITY)
        // Older probe output from ts2 arrives while catch-up window is open -> dropped.
        router.onOutputFrameAvailable(ts2, IDENTITY)
        assertThat(outputRenderer().renderedSurfaces).isEmpty()

        // Next dark frame's boosted output arrives with timestamp > lastPassthroughTimestampNs.
        shadowOf(getMainLooper()).idleFor(FRAME_INTERVAL_MS, TimeUnit.MILLISECONDS)
        val darkTs2 = nextTimestampNs()
        val darkCr2 = newCaptureResult()
        router.onCaptureResult(session, darkCr2, darkTs2)
        router.onInputFrameAvailable(darkTs2, IDENTITY)
        router.onOutputFrameAvailable(darkTs2, IDENTITY)

        assertThat(host.forwardedCaptureResults).containsExactly(darkCr1, darkCr2).inOrder()
        assertThat(inputRenderer().renderedSurfaces)
            .containsExactly(
                session.cameraSurfaceForTest,
                outputSurface,
                session.cameraSurfaceForTest,
            )
            .inOrder()
        assertThat(outputRenderer().renderedSurfaces).containsExactly(outputSurface)
    }

    @Test
    fun brightBypass_boostStrengthAboveThreshold_neverEntersBypass() {
        startBoosting()
        val warmTsNs = nextTimestampNs()
        router.onCaptureResult(session, newCaptureResult(), warmTsNs)
        router.onInputFrameAvailable(warmTsNs, IDENTITY)
        router.onOutputFrameAvailable(warmTsNs, IDENTITY)
        host.boostStrength = 0.25f // < 0.5f INACTIVE, but >= 0.05f bypass threshold

        // Feed continuous frames at 100 ms intervals past 1000 ms (no stream pause).
        repeat(15) {
            feedCameraFrames(count = 1)
            router.onOutputFrameAvailable(lastTimestampNs, IDENTITY)
        }
        inputRenderer().renderedSurfaces.clear()
        feedCameraFrames(count = 3)

        // Full-rate feeding continues: all 3 frames sent to camSurface.
        val gmsFeedCount =
            inputRenderer().renderedSurfaces.count { it === session.cameraSurfaceForTest }
        assertThat(gmsFeedCount).isEqualTo(3)
    }

    @Test
    fun brightBypass_withoutTimestampDomainMatch_staysFullRate() {
        startBoosting()
        // Capture results and frames have mismatched clocks (MONOTONIC vs BOOTTIME).
        host.boostStrength = 0.0f

        // Feed continuous frames at 100 ms intervals past 1000 ms with mismatched metadata clocks.
        repeat(15) {
            val ts = nextTimestampNs()
            router.onCaptureResult(session, newCaptureResult(), ts + 999_000_000L)
            shadowOf(getMainLooper()).idleFor(FRAME_INTERVAL_MS, TimeUnit.MILLISECONDS)
            router.onInputFrameAvailable(ts, IDENTITY)
            router.onOutputFrameAvailable(ts, IDENTITY)
        }
        inputRenderer().renderedSurfaces.clear()
        feedCameraFrames(count = 3)

        val gmsFeedCount =
            inputRenderer().renderedSurfaces.count { it === session.cameraSurfaceForTest }
        assertThat(gmsFeedCount).isEqualTo(3)
    }

    @Test
    fun brightBypass_watchdogDetectsDeadSessionWhenProbesGoUnanswered() {
        enterBrightBypass()

        // Feed 6 frames starting immediately after the entry probe -> exact 3 probes on frames
        // 2,4,6.
        inputRenderer().renderedSurfaces.clear()
        repeat(6) {
            feedCameraFrames(count = 1)
            router.onOutputFrameAvailable(lastTimestampNs, IDENTITY)
        }
        val bypassedGmsFeeds =
            inputRenderer().renderedSurfaces.count { it === session.cameraSurfaceForTest }
        assertThat(bypassedGmsFeeds).isEqualTo(3)

        // Feed frames past 3000 ms timeout without answering: even after bypass suspends back to
        // full-rate feeding at ~1200 ms, a dead session never produces frames and triggers
        // recovery.
        feedCameraFrames(count = 32)
        assertThat(host.unusableSessions).contains(session)
    }

    @Test
    fun brightBypass_unansweredProbesSuspendBypassWithoutKillingHealthySession() {
        enterBrightBypass()

        // Metadata matches every probe, so only unanswered probes can trigger suspension. Send 6
        // unanswered probes (+200..+1200 ms) and let Probe 6's 200 ms window close at +1300 ms.
        inputRenderer().renderedSurfaces.clear()
        repeat(13) {
            shadowOf(getMainLooper()).idleFor(FRAME_INTERVAL_MS, TimeUnit.MILLISECONDS)
            val ts = nextTimestampNs()
            router.onCaptureResult(session, newCaptureResult(), ts)
            router.onInputFrameAvailable(ts, IDENTITY)
        }
        assertThat(inputRenderer().renderedSurfaces.count { it === session.cameraSurfaceForTest })
            .isEqualTo(6)
        assertThat(host.unusableSessions).isEmpty()

        // At +1400 ms (next probe due with 6 unanswered), bypass suspends for this session and
        // resumes full-rate feeding while headroom remains before the 3000 ms watchdog.
        inputRenderer().renderedSurfaces.clear()
        repeat(3) {
            shadowOf(getMainLooper()).idleFor(FRAME_INTERVAL_MS, TimeUnit.MILLISECONDS)
            val ts = nextTimestampNs()
            router.onCaptureResult(session, newCaptureResult(), ts)
            router.onInputFrameAvailable(ts, IDENTITY)
        }
        assertThat(inputRenderer().renderedSurfaces.count { it === session.cameraSurfaceForTest })
            .isEqualTo(3)
        assertThat(host.unusableSessions).isEmpty()

        // Healthy session responds at full rate -> recovers cleanly and keeps running full-rate.
        router.onOutputFrameAvailable(lastTimestampNs, IDENTITY)
        inputRenderer().renderedSurfaces.clear()
        repeat(15) {
            shadowOf(getMainLooper()).idleFor(FRAME_INTERVAL_MS, TimeUnit.MILLISECONDS)
            val ts = nextTimestampNs()
            router.onCaptureResult(session, newCaptureResult(), ts)
            router.onInputFrameAvailable(ts, IDENTITY)
            router.onOutputFrameAvailable(ts, IDENTITY)
        }
        assertThat(inputRenderer().renderedSurfaces.count { it === session.cameraSurfaceForTest })
            .isEqualTo(15)
        assertThat(host.unusableSessions).isEmpty()
    }

    @Test
    fun brightBypass_metadataDivergenceSuspendsBypassWithoutStarvingSession() {
        enterBrightBypass()

        // Capture timestamps diverge (e.g. clock drift) while GMS keeps answering probe outputs.
        // Probes stay in bypass for all 6 unmatched probes (+200..+1200 ms), then suspend at the
        // +1400 ms probe boundary and resume full-rate frame + metadata forwarding.
        inputRenderer().renderedSurfaces.clear()
        repeat(13) {
            shadowOf(getMainLooper()).idleFor(FRAME_INTERVAL_MS, TimeUnit.MILLISECONDS)
            val frameTs = nextTimestampNs()
            router.onCaptureResult(session, newCaptureResult(), frameTs + 999_000_000L)
            router.onInputFrameAvailable(frameTs, IDENTITY)
            router.onOutputFrameAvailable(frameTs, IDENTITY)
        }
        assertThat(inputRenderer().renderedSurfaces.count { it === session.cameraSurfaceForTest })
            .isEqualTo(6)
        assertThat(host.unusableSessions).isEmpty()

        // Frame at +1400 ms triggers suspension on the 7th probe boundary and feeds full-rate.
        shadowOf(getMainLooper()).idleFor(FRAME_INTERVAL_MS, TimeUnit.MILLISECONDS)
        val suspendTs = nextTimestampNs()
        router.onCaptureResult(session, newCaptureResult(), suspendTs + 999_000_000L)
        router.onInputFrameAvailable(suspendTs, IDENTITY)
        router.onOutputFrameAvailable(suspendTs, IDENTITY)
        assertThat(inputRenderer().renderedSurfaces.count { it === session.cameraSurfaceForTest })
            .isEqualTo(7)

        inputRenderer().renderedSurfaces.clear()
        host.forwardedCaptureResults.clear()
        repeat(3) {
            shadowOf(getMainLooper()).idleFor(FRAME_INTERVAL_MS, TimeUnit.MILLISECONDS)
            val frameTs = nextTimestampNs()
            val driftedResult = newCaptureResult()
            router.onCaptureResult(session, driftedResult, frameTs + 999_000_000L)
            router.onInputFrameAvailable(frameTs, IDENTITY)
            router.onOutputFrameAvailable(frameTs, IDENTITY)
        }
        assertThat(inputRenderer().renderedSurfaces.count { it === session.cameraSurfaceForTest })
            .isEqualTo(3)
        assertThat(host.forwardedCaptureResults).hasSize(3)
        assertThat(host.unusableSessions).isEmpty()
    }

    @Test
    fun brightBypass_resetCameraStreamTimestampsPreservesSuspensionUntilSessionReleased() {
        enterBrightBypass()

        // Trigger 6-probe fallback to suspend bypass on the current session.
        repeat(13) { feedCameraFrames(count = 1) }
        feedCameraFrames(count = 3)
        router.onOutputFrameAvailable(lastTimestampNs, IDENTITY)

        // Same-session rotation/rebind resets stream timestamps -> must NOT clear suspension.
        router.resetCameraStreamTimestamps()
        val warmTs = nextTimestampNs()
        router.onCaptureResult(session, newCaptureResult(), warmTs)
        router.onInputFrameAvailable(warmTs, IDENTITY)
        router.onOutputFrameAvailable(warmTs, IDENTITY)
        inputRenderer().renderedSurfaces.clear()
        repeat(15) {
            shadowOf(getMainLooper()).idleFor(FRAME_INTERVAL_MS, TimeUnit.MILLISECONDS)
            val ts = nextTimestampNs()
            router.onCaptureResult(session, newCaptureResult(), ts)
            router.onInputFrameAvailable(ts, IDENTITY)
            router.onOutputFrameAvailable(ts, IDENTITY)
        }
        assertThat(inputRenderer().renderedSurfaces.count { it === session.cameraSurfaceForTest })
            .isEqualTo(15)

        // Real session release clears per-session suspension so the next session can bypass again.
        router.onSessionReleased()
        enterBrightBypass()
        inputRenderer().renderedSurfaces.clear()
        repeat(6) {
            shadowOf(getMainLooper()).idleFor(FRAME_INTERVAL_MS, TimeUnit.MILLISECONDS)
            val ts = nextTimestampNs()
            router.onCaptureResult(session, newCaptureResult(), ts)
            router.onInputFrameAvailable(ts, IDENTITY)
            router.onOutputFrameAvailable(ts, IDENTITY)
        }
        assertThat(inputRenderer().renderedSurfaces.count { it === session.cameraSurfaceForTest })
            .isEqualTo(3)
    }

    @Test
    fun brightBypass_zeroTimestampsDoNotConfirmMatch() {
        startBoosting()
        router.onCaptureResult(session, newCaptureResult(), 0L)
        router.onInputFrameAvailable(0L, IDENTITY)
        router.onOutputFrameAvailable(0L, IDENTITY)
        host.boostStrength = 0.0f

        repeat(15) {
            feedCameraFrames(count = 1)
            router.onOutputFrameAvailable(lastTimestampNs, IDENTITY)
        }
        inputRenderer().renderedSurfaces.clear()
        feedCameraFrames(count = 3)
        assertThat(inputRenderer().renderedSurfaces.count { it === session.cameraSurfaceForTest })
            .isEqualTo(3)
    }

    @Test
    fun brightBypass_probeCameraSurfaceFailure_rendersPassthroughOnlyOnce() {
        enterBrightBypass()

        // Advance to next 200 ms probe boundary and fail camSurface render.
        shadowOf(getMainLooper()).idleFor(200, TimeUnit.MILLISECONDS)
        inputRenderer().renderedSurfaces.clear()
        inputRenderer().failRenderSurfaces.add(session.cameraSurfaceForTest)
        router.onInputFrameAvailable(nextTimestampNs(), IDENTITY)

        assertThat(inputRenderer().renderedSurfaces.count { it === outputSurface }).isEqualTo(1)
        assertThat(host.unusableSessions).containsExactly(session)
    }

    @Test
    fun brightBypass_exitsOnDisable() {
        enterBrightBypass()

        host.isEnabled = false
        feedCameraFrames(count = 1)
        host.isEnabled = true

        inputRenderer().renderedSurfaces.clear()
        feedCameraFrames(count = 3)
        assertThat(inputRenderer().renderedSurfaces.count { it === session.cameraSurfaceForTest })
            .isEqualTo(3)
    }

    @Test
    fun brightBypass_exitsOnSessionReleased() {
        enterBrightBypass()

        router.onSessionReleased()
        inputRenderer().renderedSurfaces.clear()
        feedCameraFrames(count = 3)
        assertThat(inputRenderer().renderedSurfaces.count { it === session.cameraSurfaceForTest })
            .isEqualTo(3)
    }

    @Test
    fun brightBypass_exitsOnNonPositiveOrNullCaptureTimestamp() {
        enterBrightBypass()

        host.forwardedCaptureResults.clear()
        val untimedCr = newCaptureResult()
        router.onCaptureResult(session, untimedCr, null)
        assertThat(host.forwardedCaptureResults).containsExactly(untimedCr)

        inputRenderer().renderedSurfaces.clear()
        feedCameraFrames(count = 3)
        assertThat(inputRenderer().renderedSurfaces.count { it === session.cameraSurfaceForTest })
            .isEqualTo(3)

        // Sustained untimed capture results keep clock matching cleared and never flap bypass.
        inputRenderer().renderedSurfaces.clear()
        repeat(15) {
            shadowOf(getMainLooper()).idleFor(FRAME_INTERVAL_MS, TimeUnit.MILLISECONDS)
            val frameTs = nextTimestampNs()
            router.onCaptureResult(session, newCaptureResult(), null)
            router.onInputFrameAvailable(frameTs, IDENTITY)
            router.onOutputFrameAvailable(frameTs, IDENTITY)
        }
        assertThat(inputRenderer().renderedSurfaces.count { it === session.cameraSurfaceForTest })
            .isEqualTo(15)
    }

    @Test
    fun brightBypass_thresholdBoundaryAt005ExitsAnd00499StaysEligible() {
        startBoosting()
        val warmTsNs = nextTimestampNs()
        router.onCaptureResult(session, newCaptureResult(), warmTsNs)
        router.onInputFrameAvailable(warmTsNs, IDENTITY)
        router.onOutputFrameAvailable(warmTsNs, IDENTITY)

        // 0.0499f (< 0.05f) qualifies and enters bright-scene bypass after 1000 ms.
        host.boostStrength = 0.0499f
        repeat(11) {
            shadowOf(getMainLooper()).idleFor(FRAME_INTERVAL_MS, TimeUnit.MILLISECONDS)
            val ts = nextTimestampNs()
            router.onCaptureResult(session, newCaptureResult(), ts)
            router.onInputFrameAvailable(ts, IDENTITY)
            router.onOutputFrameAvailable(ts, IDENTITY)
        }
        inputRenderer().renderedSurfaces.clear()
        repeat(2) {
            shadowOf(getMainLooper()).idleFor(FRAME_INTERVAL_MS, TimeUnit.MILLISECONDS)
            val ts = nextTimestampNs()
            router.onCaptureResult(session, newCaptureResult(), ts)
            router.onInputFrameAvailable(ts, IDENTITY)
            router.onOutputFrameAvailable(ts, IDENTITY)
        }
        assertThat(inputRenderer().renderedSurfaces.count { it === session.cameraSurfaceForTest })
            .isEqualTo(1)

        // Exact 0.05f threshold exits immediately and never re-enters over 1200 ms.
        host.boostStrength = 0.05f
        inputRenderer().renderedSurfaces.clear()
        repeat(12) {
            shadowOf(getMainLooper()).idleFor(FRAME_INTERVAL_MS, TimeUnit.MILLISECONDS)
            val ts = nextTimestampNs()
            router.onCaptureResult(session, newCaptureResult(), ts)
            router.onInputFrameAvailable(ts, IDENTITY)
            router.onOutputFrameAvailable(ts, IDENTITY)
        }
        assertThat(inputRenderer().renderedSurfaces.count { it === session.cameraSurfaceForTest })
            .isEqualTo(12)
    }

    @Test
    fun brightBypass_prunesStaleBufferedCaptureResults() {
        enterBrightBypass()
        host.forwardedCaptureResults.clear()

        // t=100 ms: non-probe capture result buffered for potential future match.
        shadowOf(getMainLooper()).idleFor(100, TimeUnit.MILLISECONDS)
        val staleTs = nextTimestampNs()
        router.onCaptureResult(session, newCaptureResult(), staleTs)
        router.onInputFrameAvailable(staleTs, IDENTITY)
        assertThat(host.forwardedCaptureResults).isEmpty()

        // t=200 ms: probe frame arrives with its newer capture result buffered before it -> older
        // non-probe result is pruned and only the matching probe metadata forwards.
        shadowOf(getMainLooper()).idleFor(100, TimeUnit.MILLISECONDS)
        val probeTs = nextTimestampNs()
        val probeCr = newCaptureResult()
        router.onCaptureResult(session, probeCr, probeTs)
        router.onInputFrameAvailable(probeTs, IDENTITY)
        assertThat(host.forwardedCaptureResults).containsExactly(probeCr)
    }

    @Test
    fun brightBypass_reArmsAutomaticallyAfterStreamPauseAndBlocksNaNAndWarmupTimer() {
        startBoosting()
        val warmTsNs = nextTimestampNs()
        router.onCaptureResult(session, newCaptureResult(), warmTsNs)
        router.onInputFrameAvailable(warmTsNs, IDENTITY)
        // Warmup before first boosted frame does not arm bright timer even if boostStrength == 0.0.
        host.boostStrength = 0.0f
        feedCameraFrames(count = 11)
        val firstBoostedTs = nextTimestampNs()
        router.onInputFrameAvailable(firstBoostedTs, IDENTITY)
        router.onOutputFrameAvailable(firstBoostedTs, IDENTITY)
        inputRenderer().renderedSurfaces.clear()
        feedCameraFrames(count = 3)
        assertThat(inputRenderer().renderedSurfaces.count { it === session.cameraSurfaceForTest })
            .isEqualTo(3)

        // NaN exits/blocks bypass.
        host.boostStrength = Float.NaN
        inputRenderer().renderedSurfaces.clear()
        repeat(15) {
            feedCameraFrames(count = 1)
            router.onOutputFrameAvailable(lastTimestampNs, IDENTITY)
        }
        assertThat(inputRenderer().renderedSurfaces.count { it === session.cameraSurfaceForTest })
            .isEqualTo(15)

        // Enter bypass, then pause stream for 2 s -> must exit bypass immediately on resume.
        host.boostStrength = 0.0f
        repeat(11) {
            shadowOf(getMainLooper()).idleFor(FRAME_INTERVAL_MS, TimeUnit.MILLISECONDS)
            val ts = nextTimestampNs()
            router.onCaptureResult(session, newCaptureResult(), ts)
            router.onInputFrameAvailable(ts, IDENTITY)
            router.onOutputFrameAvailable(ts, IDENTITY)
        }
        inputRenderer().renderedSurfaces.clear()
        repeat(2) {
            shadowOf(getMainLooper()).idleFor(FRAME_INTERVAL_MS, TimeUnit.MILLISECONDS)
            val ts = nextTimestampNs()
            router.onCaptureResult(session, newCaptureResult(), ts)
            router.onInputFrameAvailable(ts, IDENTITY)
            router.onOutputFrameAvailable(ts, IDENTITY)
        }
        assertThat(inputRenderer().renderedSurfaces.count { it === session.cameraSurfaceForTest })
            .isEqualTo(1)

        shadowOf(getMainLooper()).idleFor(2, TimeUnit.SECONDS)
        lastTimestampNs += TimeUnit.SECONDS.toNanos(2)
        inputRenderer().renderedSurfaces.clear()
        feedCameraFrames(count = 3)
        assertThat(inputRenderer().renderedSurfaces.count { it === session.cameraSurfaceForTest })
            .isEqualTo(3)

        // First resumed output restores boosted streaming; 11 frames arm and re-enter bypass.
        router.onOutputFrameAvailable(lastTimestampNs, IDENTITY)
        repeat(11) {
            shadowOf(getMainLooper()).idleFor(FRAME_INTERVAL_MS, TimeUnit.MILLISECONDS)
            val ts = nextTimestampNs()
            router.onCaptureResult(session, newCaptureResult(), ts)
            router.onInputFrameAvailable(ts, IDENTITY)
            router.onOutputFrameAvailable(ts, IDENTITY)
        }
        inputRenderer().renderedSurfaces.clear()
        repeat(6) {
            shadowOf(getMainLooper()).idleFor(FRAME_INTERVAL_MS, TimeUnit.MILLISECONDS)
            val ts = nextTimestampNs()
            router.onCaptureResult(session, newCaptureResult(), ts)
            router.onInputFrameAvailable(ts, IDENTITY)
            router.onOutputFrameAvailable(ts, IDENTITY)
        }
        assertThat(inputRenderer().renderedSurfaces.count { it === session.cameraSurfaceForTest })
            .isEqualTo(3)
    }

    private fun enterBrightBypass() {
        startBoosting()
        val warmTsNs = nextTimestampNs()
        router.onCaptureResult(session, newCaptureResult(), warmTsNs)
        router.onInputFrameAvailable(warmTsNs, IDENTITY)
        router.onOutputFrameAvailable(warmTsNs, IDENTITY)
        host.boostStrength = 0.0f
        // Frame 1 arms bright timer at t; frames 2..11 advance 10 * 100 ms = 1000 ms to enter and
        // immediately fire the initial entry probe.
        repeat(11) {
            shadowOf(getMainLooper()).idleFor(FRAME_INTERVAL_MS, TimeUnit.MILLISECONDS)
            val ts = nextTimestampNs()
            router.onCaptureResult(session, newCaptureResult(), ts)
            router.onInputFrameAvailable(ts, IDENTITY)
            router.onOutputFrameAvailable(ts, IDENTITY)
        }
    }

    private fun newCaptureResult(): TotalCaptureResult =
        Shadow.newInstanceOf(TotalCaptureResult::class.java)

    /** Makes [session] the active session while Low Light Boost is enabled. */
    private fun startBoosting() {
        host.isEnabled = true
        host.activeSession = session
    }

    private fun nextTimestampNs(): Long {
        lastTimestampNs += TimeUnit.MILLISECONDS.toNanos(FRAME_INTERVAL_MS)
        return lastTimestampNs
    }

    /** Sends a camera frame every [FRAME_INTERVAL_MS], [count] times. */
    private fun feedCameraFrames(count: Int) {
        repeat(count) {
            shadowOf(getMainLooper()).idleFor(FRAME_INTERVAL_MS, TimeUnit.MILLISECONDS)
            router.onInputFrameAvailable(nextTimestampNs(), IDENTITY)
        }
    }

    private fun inputRenderer(): FakeGlRenderer =
        renderPipeline.inputBridge.glRenderer as FakeGlRenderer

    private fun outputRenderer(): FakeGlRenderer =
        renderPipeline.outputBridge.glRenderer as FakeGlRenderer

    private class FakeHost : LowLightBoostFrameRouter.Host {
        var isEnabled = false
        var resumedCount = 0
        var sessionNeededCount = 0
        val unusableSessions = mutableListOf<LowLightBoostSession>()
        val forwardedCaptureResults = mutableListOf<TotalCaptureResult>()

        override var activeSession: LowLightBoostSession? = null

        override var boostStrength: Float? = null

        override fun isBoostEnabled(): Boolean = isEnabled

        override fun onCameraStreamResumed() {
            resumedCount++
        }

        override fun onSessionUnusable(session: LowLightBoostSession, errorMessage: String) {
            unusableSessions.add(session)
        }

        override fun onSessionNeeded() {
            sessionNeededCount++
        }

        override fun forwardCaptureResult(
            session: LowLightBoostSession,
            result: TotalCaptureResult,
        ) {
            forwardedCaptureResults.add(result)
        }
    }

    private companion object {
        private const val OUTPUT_TEXTURE_NAME = 3
        private const val FRAME_INTERVAL_MS = 100L
        private val IDENTITY = FloatArray(16).apply { Matrix.setIdentityM(this, 0) }
    }
}
