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

package androidx.xr.runtime

import android.app.Application
import android.os.Build
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.xr.projected.ProjectedContext
import androidx.xr.projected.experimental.ExperimentalProjectedApi
import androidx.xr.projected.testing.ProjectedTestRule
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowBuild

/**
 * Tests of [DeviceTracker] with a Projected device. They use [ProjectedTestRule], which connects a
 * Projected device and provides the Projected service before each test. The rule requires API 34,
 * so these tests can't be in [DeviceTrackerTest], which also runs on earlier API levels.
 */
@OptIn(ExperimentalProjectedApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [Build.VERSION_CODES.BAKLAVA])
@SdkSuppress(minSdkVersion = Build.VERSION_CODES.BAKLAVA)
class DeviceTrackerProjectedDeviceTest {
    @get:Rule val projectedTestRule = ProjectedTestRule()

    private val application: Application = ApplicationProvider.getApplicationContext()
    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        // Robolectric devices report no features unless their fingerprint looks real.
        ShadowBuild.setFingerprint("a_real_device")
    }

    @Test
    fun getDevice_projectedDevice_usesRuntimeProjectedProvider() =
        runTest(testDispatcher) {
            val deviceId = ProjectedContext.createProjectedDeviceContext(application).deviceId
            val tracker = DeviceTracker(application)

            val device = tracker.getDevice(deviceId, testDispatcher)

            // The lifecycle of an XrDevice comes from its capability provider.
            assertThat(device.getLifecycle().javaClass.name)
                .isEqualTo("androidx.xr.runtime.projected.ProjectedDeviceLifecycle")
        }
}
