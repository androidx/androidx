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

package androidx.camera.camera2.testing

import androidx.camera.camera2.adapter.RobolectricCameraPipeTestRunner
import androidx.camera.camera2.impl.UseCaseCameraControl
import androidx.camera.camera2.impl.UseCaseCameraRequestControl
import androidx.camera.camera2.testing.Camera3ASimulatorTestHarness.DrainMode
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.internal.DoNotInstrument

/** Unit tests for the session, clock, and drain semantics of [Camera3ASimulatorTestHarness]. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricCameraPipeTestRunner::class)
@DoNotInstrument
@Config(sdk = [Config.TARGET_SDK])
class Camera3ASimulatorTestHarnessTest {

    private val harness = Camera3ASimulatorTestHarness(drainMode = DrainMode.STEP_AFTER_CALL)

    @After
    fun tearDown() {
        harness.close()
    }

    @Test
    fun attachControl_activeSession_attachesImmediately() {
        val control = RecordingControl()

        harness.attachControl(control)

        assertThat(control.attachedRequestControls).containsExactly(harness.requestControl)
    }

    @Test
    fun attachControl_whileDetached_defersUntilNewSession() {
        val control = RecordingControl()
        harness.detachAndResetAllControls()

        harness.attachControl(control)
        assertThat(control.attachedRequestControls).isEmpty()

        harness.attachNewSession()
        assertThat(control.attachedRequestControls).containsExactly(harness.requestControl)
    }

    @Test
    fun attachNewSession_activeSession_reattachesVideoUsageControlAndKeepsUsage() {
        harness.videoUsageControl.incrementUsage()

        harness.attachNewSession()

        assertThat(harness.videoUsageControl.requestControl)
            .isSameInstanceAs(harness.requestControl)
        assertThat(harness.videoUsageControl.isInVideoUsage()).isTrue()
    }

    @Test
    fun detachAndResetAllControls_activeVideoUsage_detachesAndResetsVideoUsageControl() {
        harness.videoUsageControl.incrementUsage()

        harness.detachAndResetAllControls()

        assertThat(harness.videoUsageControl.requestControl).isNull()
        assertThat(harness.videoUsageControl.isInVideoUsage()).isFalse()
    }

    @Test
    fun advanceControlTimeBy_timersChainedAcrossScopes_fireWithoutClockSkew() {
        var chainCompleted = false
        harness.controlScope.launch {
            delay(100)
            harness.threads.sequentialScope.launch {
                delay(100)
                harness.controlScope.launch {
                    delay(100)
                    chainCompleted = true
                }
            }
        }
        harness.drainSchedulers()

        harness.advanceControlTimeBy(299)
        assertThat(chainCompleted).isFalse()

        harness.advanceControlTimeBy(1)
        assertThat(chainCompleted).isTrue()
    }

    @Test
    fun useSession_stepAfterCall_drainsGraphAfterSessionCloses() {
        val graph = harness.useCaseCameraContext.graph
        harness.submittedRequests.clear()

        val submittedCountOnReturn =
            harness.controlScope.async {
                graph.useSession {
                    // Queued behind the held session lock, so it only runs once the session closes.
                    graph.setTorchOn()
                    assertThat(harness.submittedRequests).isEmpty()
                }
                harness.submittedRequests.size
            }
        harness.controlScope.testScheduler.runCurrent()

        assertThat(submittedCountOnReturn.getCompleted()).isEqualTo(1)
    }

    @Test
    fun useSessionIn_stepAfterCall_drainsGraphAfterSessionCloses() {
        val graph = harness.useCaseCameraContext.graph
        harness.submittedRequests.clear()

        val result =
            graph.useSessionIn(harness.controlScope) {
                // Queued behind the held session lock, so it only runs once the session closes.
                graph.setTorchOn()
                assertThat(harness.submittedRequests).isEmpty()
            }
        val submittedCountOnAwait =
            harness.controlScope.async {
                result.await()
                harness.submittedRequests.size
            }
        harness.controlScope.testScheduler.runCurrent()

        assertThat(submittedCountOnAwait.getCompleted()).isEqualTo(1)
    }

    private class RecordingControl : UseCaseCameraControl {
        val attachedRequestControls = mutableListOf<UseCaseCameraRequestControl>()

        override var requestControl: UseCaseCameraRequestControl? = null
            set(value) {
                field = value
                value?.let { attachedRequestControls.add(it) }
            }

        override fun reset() {}
    }
}
