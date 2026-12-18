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

package androidx.xr.runtime.testing.internal

import androidx.activity.ComponentActivity
import androidx.kruth.assertThat
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.xr.runtime.interfaces.DisplayBlendMode
import kotlin.test.Test
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import org.junit.Before
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.android.controller.ActivityController

@RunWith(AndroidJUnit4::class)
class FakeXrDeviceCapabilityProviderTest {

    private lateinit var activityController: ActivityController<ComponentActivity>
    private lateinit var activity: ComponentActivity
    private lateinit var testDispatcher: TestDispatcher

    @Before
    fun setUp() {
        testDispatcher = StandardTestDispatcher()
        activityController = Robolectric.buildActivity(ComponentActivity::class.java)
        activity = activityController.get()
    }

    @Test
    fun getPreferredDisplayBlendMode_returns_preferredDisplayBlendMode() {
        val underTest = FakeXrDeviceCapabilityProvider(activity)
        underTest.preferredDisplayBlendMode = DisplayBlendMode.NO_DISPLAY

        assertThat(underTest.getPreferredDisplayBlendMode())
            .isEqualTo(underTest.preferredDisplayBlendMode)

        underTest.preferredDisplayBlendMode = DisplayBlendMode.ALPHA_BLEND

        assertThat(underTest.getPreferredDisplayBlendMode())
            .isEqualTo(underTest.preferredDisplayBlendMode)
    }

    @Test
    fun lifecycleState_stateInitializedByDefault() {
        val underTest = FakeXrDeviceCapabilityProvider(activity)
        assertThat(underTest.lifecycleState).isEqualTo(Lifecycle.State.INITIALIZED)
    }

    @Test
    fun lifecycleState_controlsReturnValue() {
        val testLifecycleState = Lifecycle.State.STARTED
        val underTest = FakeXrDeviceCapabilityProvider(activity)

        underTest.lifecycleState = testLifecycleState

        assertThat(underTest.lifecycle.currentState).isEqualTo(testLifecycleState)
    }

    @Test
    fun close_fromInitialized_setsLifecycleStateToDestroyed() {
        val underTest = FakeXrDeviceCapabilityProvider(activity)

        underTest.close()

        assertThat(underTest.lifecycle.currentState).isEqualTo(Lifecycle.State.DESTROYED)
    }

    @Test
    fun close_fromStarted_setsLifecycleStateToDestroyed() {
        val underTest = FakeXrDeviceCapabilityProvider(activity)
        underTest.lifecycleState = Lifecycle.State.STARTED

        underTest.close()

        assertThat(underTest.lifecycle.currentState).isEqualTo(Lifecycle.State.DESTROYED)
    }

    @Test
    fun close_calledMultipleTimes_hasNoEffect() {
        val underTest = FakeXrDeviceCapabilityProvider(activity)

        underTest.close()
        underTest.close()

        assertThat(underTest.lifecycle.currentState).isEqualTo(Lifecycle.State.DESTROYED)
    }
}
