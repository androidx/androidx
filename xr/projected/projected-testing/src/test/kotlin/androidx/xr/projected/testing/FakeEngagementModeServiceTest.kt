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

package androidx.xr.projected.testing

import android.os.Build
import androidx.xr.projected.platform.IEngagementModeCallback
import androidx.xr.projected.platform.IEngagementModeService
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.UPSIDE_DOWN_CAKE])
class FakeEngagementModeServiceTest {

    private val fakeService = FakeEngagementModeService()

    @Test
    fun registerCallback_notifiesRegisteredCallback() {
        val received = mutableListOf<Int>()
        val callback =
            object : IEngagementModeCallback.Stub() {
                override fun onEngagementModeChanged(engagementModeFlags: Int) {
                    received.add(engagementModeFlags)
                }

                override fun getInterfaceVersion(): Int = VERSION
            }
        fakeService.registerCallback(callback)

        fakeService.notifyEngagementModeChanged(
            IEngagementModeService.ENGAGEMENT_STATE_FLAG_AUDIO_ON
        )

        assertThat(received).containsExactly(IEngagementModeService.ENGAGEMENT_STATE_FLAG_AUDIO_ON)
    }

    @Test
    fun registerCallback_withNull_isIgnored() {
        val received = mutableListOf<Int>()
        val callback =
            object : IEngagementModeCallback.Stub() {
                override fun onEngagementModeChanged(engagementModeFlags: Int) {
                    received.add(engagementModeFlags)
                }

                override fun getInterfaceVersion(): Int = VERSION
            }
        fakeService.registerCallback(callback)

        fakeService.registerCallback(null)
        fakeService.notifyEngagementModeChanged(
            IEngagementModeService.ENGAGEMENT_STATE_FLAG_AUDIO_ON
        )

        assertThat(received).containsExactly(IEngagementModeService.ENGAGEMENT_STATE_FLAG_AUDIO_ON)
    }

    @Test
    fun unregisterCallback_stopsReceivingNotifications() {
        val received = mutableListOf<Int>()
        val callback =
            object : IEngagementModeCallback.Stub() {
                override fun onEngagementModeChanged(engagementModeFlags: Int) {
                    received.add(engagementModeFlags)
                }

                override fun getInterfaceVersion(): Int = VERSION
            }
        fakeService.registerCallback(callback)
        fakeService.notifyEngagementModeChanged(
            IEngagementModeService.ENGAGEMENT_STATE_FLAG_AUDIO_ON
        )
        check(received == listOf(IEngagementModeService.ENGAGEMENT_STATE_FLAG_AUDIO_ON))

        fakeService.unregisterCallback(callback)
        fakeService.notifyEngagementModeChanged(
            IEngagementModeService.ENGAGEMENT_STATE_FLAG_VISUALS_ON
        )

        assertThat(received).containsExactly(IEngagementModeService.ENGAGEMENT_STATE_FLAG_AUDIO_ON)
    }

    @Test
    fun unregisterCallback_withNull_isIgnored() {
        val received = mutableListOf<Int>()
        val callback =
            object : IEngagementModeCallback.Stub() {
                override fun onEngagementModeChanged(engagementModeFlags: Int) {
                    received.add(engagementModeFlags)
                }

                override fun getInterfaceVersion(): Int = VERSION
            }
        fakeService.registerCallback(callback)

        fakeService.unregisterCallback(null)
        fakeService.notifyEngagementModeChanged(
            IEngagementModeService.ENGAGEMENT_STATE_FLAG_AUDIO_ON
        )

        assertThat(received).containsExactly(IEngagementModeService.ENGAGEMENT_STATE_FLAG_AUDIO_ON)
    }

    @Test
    fun notify_allowsCallbackToUnregisterItselfDuringNotification() {
        var callCount = 0
        val selfUnregisteringCallback =
            object : IEngagementModeCallback.Stub() {
                override fun onEngagementModeChanged(engagementModeFlags: Int) {
                    callCount++
                    fakeService.unregisterCallback(this)
                }

                override fun getInterfaceVersion(): Int = VERSION
            }
        fakeService.registerCallback(selfUnregisteringCallback)

        fakeService.notifyEngagementModeChanged(
            IEngagementModeService.ENGAGEMENT_STATE_FLAG_AUDIO_ON
        )
        fakeService.notifyEngagementModeChanged(
            IEngagementModeService.ENGAGEMENT_STATE_FLAG_VISUALS_ON
        )

        assertThat(callCount).isEqualTo(1)
    }

    @Test
    fun registerCallback_afterNotify_deliversLastEngagementModeFlags() {
        val received = mutableListOf<Int>()
        val callback =
            object : IEngagementModeCallback.Stub() {
                override fun onEngagementModeChanged(engagementModeFlags: Int) {
                    received.add(engagementModeFlags)
                }

                override fun getInterfaceVersion(): Int = VERSION
            }
        fakeService.notifyEngagementModeChanged(
            IEngagementModeService.ENGAGEMENT_STATE_FLAG_VISUALS_ON
        )

        fakeService.registerCallback(callback)

        assertThat(received)
            .containsExactly(IEngagementModeService.ENGAGEMENT_STATE_FLAG_VISUALS_ON)
    }
}
