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

package androidx.compose.ui.platform

import android.os.Build
import android.view.View
import android.view.ViewGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.FrameRateCategory
import androidx.compose.ui.Modifier
import androidx.compose.ui.node.Owner
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.MediumTest
import androidx.test.filters.SdkSuppress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@MediumTest
@RunWith(AndroidJUnit4::class)
class AndroidComposeViewTest {

    @get:Rule val rule = createComposeRule()

    // ViewGroup.setRequestedFrameRate is a no-op on Android 15 QPR2 (BP1A) while
    // toolkit_viewgroup_set_requested_frame_rate_api is disabled (enabled in API 36 / Baklava).
    // b/596208313
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.BAKLAVA)
    @Test
    fun testSetRequestedFrameRate_calledWhenVoted() {
        var view: View? = null
        rule.setContent {
            Box(Modifier.size(10.dp))
            view = LocalView.current
        }

        rule.runOnIdle {
            // Initial state should be NaN
            assertTrue(
                "Expected initial requestedFrameRate to be NaN",
                view!!.requestedFrameRate.isNaN(),
            )

            // Vote for 60fps
            (view as Owner).voteFrameRate(60f)
            // Trigger draw
            view!!.invalidate()
        }

        rule.runOnIdle {
            // After draw, it should be 60f
            assertEquals(60f, view!!.requestedFrameRate)
        }

        rule.runOnIdle {
            // Trigger another draw without voting. It should settle back to NaN.
            view!!.invalidate()
        }

        rule.runOnIdle {
            assertTrue(
                "Expected requestedFrameRate to settle back to NaN",
                view!!.requestedFrameRate.isNaN(),
            )
        }
    }

    // ViewGroup.setRequestedFrameRate is a no-op on API 35 BP1A (b/596208313).
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.BAKLAVA)
    @Test
    fun testSetRequestedFrameRate_notCalledUnnecessarily() {
        var view: View? = null
        rule.setContent {
            Box(Modifier.size(10.dp))
            view = LocalView.current
        }

        rule.runOnIdle {
            // Initial state should be NaN
            assertTrue(view!!.requestedFrameRate.isNaN())

            // MANUALLY set a different value on the view.
            // If AndroidComposeView calls setRequestedFrameRate(NaN) on every frame,
            // it will overwrite this value.
            view!!.requestedFrameRate = 120f
        }

        rule.runOnIdle {
            // Trigger a redraw
            view!!.invalidate()
        }

        rule.runOnIdle {
            // It should NOT have been overwritten because currentFrameRate is NaN
            // and lastSetFrameRate was also NaN (from initial draw).
            assertEquals(
                "Requested frame rate was unnecessarily overwritten!",
                120f,
                view!!.requestedFrameRate,
            )
        }
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.VANILLA_ICE_CREAM)
    @Test
    fun testSetRequestedFrameRateCategory_calledWhenVoted() {
        var view: ViewGroup? = null
        rule.setContent {
            Box(Modifier.size(10.dp))
            view = LocalView.current as ViewGroup
        }

        rule.runOnIdle {
            // Initial layout may vote FrameRateCategory.High; trigger a quiet draw to settle to
            // NaN.
            view!!.invalidate()
        }

        rule.runOnIdle {
            val categoryView = view!!.getChildAt(0)
            // Settled state should be NaN
            assertTrue(
                "Expected settled requestedFrameRate category to be NaN",
                categoryView.requestedFrameRate.isNaN(),
            )

            // Vote for High category
            (view as Owner).voteFrameRate(FrameRateCategory.High.value)
            // Trigger draw
            view!!.invalidate()
        }

        rule.runOnIdle {
            // After draw, it should be High
            assertEquals(FrameRateCategory.High.value, view!!.getChildAt(0).requestedFrameRate)
        }

        rule.runOnIdle {
            // Trigger another draw without voting. It should settle back to NaN.
            view!!.invalidate()
        }

        rule.runOnIdle {
            assertTrue(
                "Expected requestedFrameRate category to settle back to NaN",
                view!!.getChildAt(0).requestedFrameRate.isNaN(),
            )
        }
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.VANILLA_ICE_CREAM)
    @Test
    fun testSetRequestedFrameRateCategory_notCalledUnnecessarily() {
        var view: ViewGroup? = null
        rule.setContent {
            Box(Modifier.size(10.dp))
            view = LocalView.current as ViewGroup
        }

        rule.runOnIdle {
            // Initial layout may vote FrameRateCategory.High; trigger a quiet draw to settle to
            // NaN.
            view!!.invalidate()
        }

        rule.runOnIdle {
            val categoryView = view!!.getChildAt(0)
            // Settled state should be NaN
            assertTrue(categoryView.requestedFrameRate.isNaN())

            // MANUALLY set a different value on the category view.
            // If AndroidComposeView calls setRequestedFrameRate(NaN) on every frame,
            // it will overwrite this value.
            categoryView.requestedFrameRate = FrameRateCategory.Normal.value
        }

        rule.runOnIdle {
            // Trigger a redraw
            view!!.invalidate()
        }

        rule.runOnIdle {
            // It should NOT have been overwritten because currentFrameRateCategory is NaN
            // and lastSetFrameRateCategory was settled to NaN by the prior quiet draw.
            assertEquals(
                "Requested frame rate category was unnecessarily overwritten!",
                FrameRateCategory.Normal.value,
                view!!.getChildAt(0).requestedFrameRate,
            )
        }
    }
}
