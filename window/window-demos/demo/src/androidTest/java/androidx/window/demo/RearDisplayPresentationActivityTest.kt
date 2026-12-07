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

package androidx.window.demo

import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.ViewMatchers.isEnabled
import androidx.test.espresso.matcher.ViewMatchers.isNotEnabled
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.espresso.matcher.ViewMatchers.withText
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.MediumTest
import androidx.window.area.WindowAreaCapability.Operation.Companion.OPERATION_PRESENT_ON_AREA
import androidx.window.area.WindowAreaCapability.Status.Companion.WINDOW_AREA_STATUS_AVAILABLE
import androidx.window.area.WindowAreaCapability.Status.Companion.WINDOW_AREA_STATUS_UNAVAILABLE
import androidx.window.area.WindowAreaController
import androidx.window.demo.area.RearDisplayPresentationActivity
import androidx.window.testing.area.WindowArea
import androidx.window.testing.area.WindowAreaControllerRule
import org.hamcrest.Matchers.allOf
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runner.RunWith

/**
 * Example of testing [RearDisplayPresentationActivity] with [WindowAreaControllerRule].
 *
 * The rule must wrap the [ActivityScenarioRule] so the activity receives the test controller from
 * [WindowAreaController.getOrCreate] in `onCreate`. The activity listens for window area updates on
 * a direct executor and updates its UI, so the rule is updated from the main thread inside
 * [androidx.test.core.app.ActivityScenario.onActivity].
 */
@MediumTest
@RunWith(AndroidJUnit4::class)
class RearDisplayPresentationActivityTest {
    private val activityRule = ActivityScenarioRule(RearDisplayPresentationActivity::class.java)
    private val windowAreaRule = WindowAreaControllerRule()

    @get:Rule val testRule: TestRule

    init {
        testRule = RuleChain.outerRule(windowAreaRule).around(activityRule)
    }

    @Test
    fun testPresentationUnsupported() {
        // A rear window area that does not support OPERATION_PRESENT_ON_AREA
        activityRule.scenario.onActivity { windowAreaRule.setWindowAreas(listOf(WindowArea())) }

        onView(withId(R.id.rear_display_presentation_button))
            .check(
                matches(
                    allOf(
                        withText("Rear display presentation mode is not supported on this device"),
                        isNotEnabled(),
                    )
                )
            )
    }

    @Test
    fun testPresentationUnavailable() {
        activityRule.scenario.onActivity {
            windowAreaRule.setWindowAreas(
                listOf(
                    WindowArea(
                        capabilities =
                            mapOf(OPERATION_PRESENT_ON_AREA to WINDOW_AREA_STATUS_UNAVAILABLE)
                    )
                )
            )
        }

        onView(withId(R.id.rear_display_presentation_button))
            .check(
                matches(
                    allOf(
                        withText("Rear display presentation is not currently available"),
                        isNotEnabled(),
                    )
                )
            )
    }

    @Test
    fun testStartAndStopPresentation() {
        val rearArea =
            WindowArea(
                capabilities = mapOf(OPERATION_PRESENT_ON_AREA to WINDOW_AREA_STATUS_AVAILABLE)
            )
        activityRule.scenario.onActivity { windowAreaRule.setWindowAreas(listOf(rearArea)) }
        onView(withId(R.id.rear_display_presentation_button))
            .check(matches(allOf(withText("Enable rear display presentation mode"), isEnabled())))

        // Starting the session shows the activity's concurrent presentation content
        onView(withId(R.id.rear_display_presentation_button)).perform(click())
        onView(withId(R.id.rear_display_presentation_button))
            .check(matches(withText("Disable rear display presentation")))
        assertNotNull(
            WindowAreaController.getOrCreate().getActivePresentationSession(rearArea.token)
        )
        assertNotNull(windowAreaRule.getPresentedContentView(rearArea.token))

        // Closing the session returns the button to its available state
        onView(withId(R.id.rear_display_presentation_button)).perform(click())
        onView(withId(R.id.rear_display_presentation_button))
            .check(matches(allOf(withText("Enable rear display presentation mode"), isEnabled())))
        assertNull(WindowAreaController.getOrCreate().getActivePresentationSession(rearArea.token))
    }

    @Test
    fun testPresentationEndsWhenWindowAreaBecomesUnavailable() {
        val rearArea =
            WindowArea(
                capabilities = mapOf(OPERATION_PRESENT_ON_AREA to WINDOW_AREA_STATUS_AVAILABLE)
            )
        activityRule.scenario.onActivity { windowAreaRule.setWindowAreas(listOf(rearArea)) }
        onView(withId(R.id.rear_display_presentation_button)).perform(click())
        assertNotNull(
            WindowAreaController.getOrCreate().getActivePresentationSession(rearArea.token)
        )

        // Simulate the device making the rear display unavailable, e.g. the device was folded
        activityRule.scenario.onActivity {
            windowAreaRule.updateWindowAreaCapabilityStatus(
                rearArea.token,
                OPERATION_PRESENT_ON_AREA,
                WINDOW_AREA_STATUS_UNAVAILABLE,
            )
        }

        assertNull(WindowAreaController.getOrCreate().getActivePresentationSession(rearArea.token))
        onView(withId(R.id.rear_display_presentation_button))
            .check(
                matches(
                    allOf(
                        withText("Rear display presentation is not currently available"),
                        isNotEnabled(),
                    )
                )
            )
    }
}
