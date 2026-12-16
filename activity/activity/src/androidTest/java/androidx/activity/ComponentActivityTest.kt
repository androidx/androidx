/*
 * Copyright 2024 The Android Open Source Project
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

package androidx.activity

import android.app.PictureInPictureParams
import android.util.Rational
import androidx.core.app.PictureInPictureParamsCompat
import androidx.navigationevent.ExperimentalNavigationEventApi
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.testing.TestNavigationEventHandler
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import androidx.test.filters.SdkSuppress
import androidx.testutils.withActivity
import androidx.testutils.withUse
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

@LargeTest
@RunWith(AndroidJUnit4::class)
class ComponentActivityTest {

    @Test
    fun accessOnBackPressedDispatcher() {
        withUse(ActivityScenario.launch(ComponentActivity::class.java)) {
            val dispatcher = withActivity {
                // Access the OnBackPressedDispatcher directly
                onBackPressedDispatcher
            }
            assertThat(dispatcher).isNotNull()
        }
    }

    @Test
    fun accessOnBackPressedDispatcherBackgroundThread() {
        withUse(ActivityScenario.launch(ComponentActivity::class.java)) {
            val activity = withActivity { this }
            // Access the OnBackPressedDispatcher on the test thread
            val dispatcher = activity.onBackPressedDispatcher
            assertThat(dispatcher).isNotNull()
        }
    }

    @Test
    fun earlyAccessOnBackPressedDispatcher() {
        withUse(ActivityScenario.launch(EarlyDispatcherAccessComponentActivity::class.java)) {
            val dispatcher = withActivity {
                // Access the OnBackPressedDispatcher directly
                onBackPressedDispatcher
            }
            assertThat(dispatcher).isNotNull()
        }
    }

    @SdkSuppress(minSdkVersion = 24)
    @Test
    fun enterPictureInPictureMode_disabledParams_doesNotCallEnterPip() {
        withUse(ActivityScenario.launch(PictureInPictureActivity::class.java)) {
            val activity = withActivity { this }
            val disabledParams: PictureInPictureParamsCompat =
                PictureInPictureParamsCompat.Builder()
                    .setEnabled(false)
                    .setAspectRatio(Rational(16, 9))
                    .build()

            activity.enterPictureInPictureMode(disabledParams)

            assertThat(activity.isEnterPictureInPictureModeCalled).isFalse()
        }
    }

    @SdkSuppress(minSdkVersion = 25)
    @Test
    fun enterPictureInPictureMode_enabledParams_callEnterPip() {
        withUse(ActivityScenario.launch(PictureInPictureActivity::class.java)) {
            val activity = withActivity { this }
            val disabledParams: PictureInPictureParamsCompat =
                PictureInPictureParamsCompat.Builder()
                    .setEnabled(true)
                    .setAspectRatio(Rational(16, 9))
                    .build()

            activity.enterPictureInPictureMode(disabledParams)

            assertThat(activity.isEnterPictureInPictureModeCalled).isTrue()
        }
    }

    @SdkSuppress(minSdkVersion = 26)
    @Test
    fun setPictureInPictureParams() {
        withUse(ActivityScenario.launch(PictureInPictureActivity::class.java)) {
            val activity = withActivity { this }
            val enabledParams: PictureInPictureParamsCompat =
                PictureInPictureParamsCompat.Builder()
                    .setEnabled(true)
                    .setAspectRatio(Rational(16, 9))
                    .build()

            activity.setPictureInPictureParams(enabledParams)

            assertThat(activity.isSetPictureInPictureParamsCalled).isTrue()
        }
    }

    // TODO(b/597873461): Remove @OptIn once navigationevent 1.3.0 is released.
    @OptIn(ExperimentalNavigationEventApi::class)
    @Test
    fun navigationEventInfoTitle_updatesActivityTitle() {
        withUse(ActivityScenario.launch(ComponentActivity::class.java)) {
            val handler = TestNavigationEventHandler(currentInfo = TitleInfo("Home"))
            withActivity {
                navigationEventDispatcher.addHandler(handler)
                assertThat(title).isEqualTo("Home")

                handler.setInfo(currentInfo = TitleInfo("Details"))
                assertThat(title).isEqualTo("Details")

                handler.setInfo(currentInfo = TitleInfo(null))
                assertThat(title).isEqualTo("Details")
            }
        }
    }
}

// TODO(b/597873461): Remove @OptIn once navigationevent 1.3.0 is released.
@OptIn(ExperimentalNavigationEventApi::class)
private data class TitleInfo(override val title: String?) : NavigationEventInfo()

class PictureInPictureActivity : ComponentActivity() {
    var isEnterPictureInPictureModeCalled: Boolean = false
    var isSetPictureInPictureParamsCalled: Boolean = false

    // This Activity declares Picture-in-Picture in the AndroidManifest.
    @Deprecated("Deprecated in Java")
    override fun enterPictureInPictureMode() {
        @Suppress("deprecation") super.enterPictureInPictureMode()
        isEnterPictureInPictureModeCalled = true
    }

    override fun enterPictureInPictureMode(params: PictureInPictureParams): Boolean {
        isEnterPictureInPictureModeCalled = true
        return super.enterPictureInPictureMode(params)
    }

    override fun setPictureInPictureParams(params: PictureInPictureParams) {
        super.setPictureInPictureParams(params)
        isSetPictureInPictureParamsCalled = true
    }
}

class EarlyDispatcherAccessComponentActivity : ComponentActivity() {

    init {
        // Access the OnBackPressedDispatcher before the activity
        // has reached the CREATED state
        onBackPressedDispatcher
    }
}
