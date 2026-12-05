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

package androidx.camera.camera2.pipe.internal

import androidx.camera.camera2.pipe.internal.CameraPipeLifetime.ShutdownType
import androidx.camera.camera2.pipe.testing.RobolectricCameraPipeTestRunner
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.Job
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(RobolectricCameraPipeTestRunner::class)
@Config(sdk = [Config.TARGET_SDK])
internal class CameraPipeLifetimeTest {

    @Test
    fun shutdown_executesActionsInOrderAndCancelsRootJob() {
        val cameraPipeJob = Job()
        val lifetime = CameraPipeLifetime(cameraPipeJob)
        val events = mutableListOf<String>()
        var jobCancelledBeforeThreadShutdown = false

        lifetime.addShutdownAction(ShutdownType.THREAD) {
            jobCancelledBeforeThreadShutdown = cameraPipeJob.isCancelled
            events.add("thread1")
        }
        lifetime.addShutdownAction(ShutdownType.SCOPE) { events.add("scope1") }
        lifetime.addShutdownAction(ShutdownType.CAMERA) { events.add("camera1") }
        lifetime.addShutdownAction(ShutdownType.CAMERA) { events.add("camera2") }
        lifetime.addShutdownAction(ShutdownType.SCOPE) { events.add("scope2") }
        lifetime.addShutdownAction(ShutdownType.THREAD) { events.add("thread2") }

        assertThat(events).isEmpty()
        assertThat(cameraPipeJob.isCancelled).isFalse()

        lifetime.shutdown()

        assertThat(events)
            .containsExactly("camera1", "camera2", "scope1", "scope2", "thread1", "thread2")
            .inOrder()
        assertThat(cameraPipeJob.isCancelled).isTrue()
        assertThat(jobCancelledBeforeThreadShutdown).isTrue()
    }

    @Test
    fun addShutdownAction_afterShutdown_executesCameraActionImmediately() {
        val lifetime = CameraPipeLifetime(Job())
        lifetime.shutdown()

        var executed = false
        lifetime.addShutdownAction(ShutdownType.CAMERA) { executed = true }

        assertThat(executed).isTrue()
    }

    @Test
    fun addShutdownAction_afterShutdown_executesScopeActionImmediately() {
        val lifetime = CameraPipeLifetime(Job())
        lifetime.shutdown()

        var executed = false
        lifetime.addShutdownAction(ShutdownType.SCOPE) { executed = true }

        assertThat(executed).isTrue()
    }

    @Test
    fun addShutdownAction_afterShutdown_executesThreadActionImmediately() {
        val lifetime = CameraPipeLifetime(Job())
        lifetime.shutdown()

        var executed = false
        lifetime.addShutdownAction(ShutdownType.THREAD) { executed = true }

        assertThat(executed).isTrue()
    }

    @Test
    fun addShutdownAction_duringCameraShutdown_handlesSameAndLaterPhases() {
        val lifetime = CameraPipeLifetime(Job())
        val events = mutableListOf<String>()

        lifetime.addShutdownAction(ShutdownType.CAMERA) {
            events.add("camera1")
            lifetime.addShutdownAction(ShutdownType.CAMERA) { events.add("cameraNested") }
            lifetime.addShutdownAction(ShutdownType.SCOPE) { events.add("scopeFromCamera") }
            lifetime.addShutdownAction(ShutdownType.THREAD) { events.add("threadFromCamera") }
        }
        lifetime.addShutdownAction(ShutdownType.CAMERA) { events.add("camera2") }

        lifetime.shutdown()

        assertThat(events)
            .containsExactly(
                "camera1",
                "cameraNested",
                "camera2",
                "scopeFromCamera",
                "threadFromCamera",
            )
            .inOrder()
    }

    @Test
    fun shutdown_calledMultipleTimes_executesActionsOnlyOnce() {
        val lifetime = CameraPipeLifetime(Job())
        val events = mutableListOf<String>()

        lifetime.addShutdownAction(ShutdownType.CAMERA) { events.add("camera") }
        lifetime.addShutdownAction(ShutdownType.SCOPE) { events.add("scope") }
        lifetime.addShutdownAction(ShutdownType.THREAD) { events.add("thread") }

        lifetime.shutdown()
        lifetime.shutdown()

        assertThat(events).containsExactly("camera", "scope", "thread").inOrder()
    }
}
