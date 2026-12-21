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

package androidx.wear.compose.foundation

import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.MediumTest
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * On-device smoke test for [rememberAmbientModeManager]. Unlike the Robolectric unit tests,
 * `wear-sdk.jar` is not packaged into the `androidTest` APK, so this exercises real ART class
 * loading and verification when `wear-sdk` is absent (API levels below 33 and non-Wear devices).
 */
@MediumTest
@RunWith(AndroidJUnit4::class)
class LocalAmbientModeManagerDeviceTest {
    @get:Rule val rule = createComposeRule()

    @Test
    fun rememberAmbientModeManager_startsInteractiveAndDisposes() {
        var show by mutableStateOf(true)
        var manager: AmbientModeManager? = null

        rule.setContent {
            if (show) {
                manager = rememberAmbientModeManager()
            }
        }

        rule.runOnIdle {
            assertThat(manager).isNotNull()
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                assertThat(manager).isSameInstanceAs(NoOpAmbientModeManager)
            }
            assertThat(manager!!.currentAmbientMode).isEqualTo(AmbientMode.Interactive)
        }

        show = false
        rule.waitForIdle()
    }
}
