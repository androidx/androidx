/*
 * Copyright 2023 The Android Open Source Project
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

package androidx.compose.material3

import android.content.res.Resources
import androidx.compose.material3.internal.Strings
import androidx.compose.material3.internal.getString
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.SoftwareKeyboardController
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.SemanticsProperties.SelectableGroup
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.Locales
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsMatcher.Companion.expectValue
import androidx.compose.ui.test.SemanticsMatcher.Companion.keyIsDefined
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertAll
import androidx.compose.ui.test.assertContentDescriptionContains
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelectable
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.filter
import androidx.compose.ui.test.filterToOne
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasImeAction
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocusable
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.isNotSelected
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onChildren
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onParent
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.onSiblings
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.then
import androidx.compose.ui.test.withKeyDown
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.MediumTest
import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.truth.Truth.assertThat
import java.util.Locale
import kotlin.math.PI
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@OptIn(ExperimentalMaterial3Api::class)
@MediumTest
@RunWith(AndroidJUnit4::class)
class TimePickerTest {

    @get:Rule val rule = createComposeRule()

    @Test
    fun timePicker_vertical_layout() {
        rule.setMaterialContent(lightColorScheme()) {
            val windowInfo = LocalWindowInfo.current
            val portraitWindowInfo =
                remember(windowInfo) {
                    object : WindowInfo by windowInfo {
                        override val containerSize = IntSize(500, 800)
                    }
                }
            CompositionLocalProvider(LocalWindowInfo provides portraitWindowInfo) {
                assertThat(defaultTimePickerLayoutType).isEqualTo(TimePickerLayoutType.Vertical)
            }
        }
    }

    @Test
    fun timePicker_horizontal_layout() {
        rule.setMaterialContent(lightColorScheme()) {
            val windowInfo = LocalWindowInfo.current
            val landscapeWindowInfo =
                remember(windowInfo) {
                    object : WindowInfo by windowInfo {
                        override val containerSize = IntSize(800, 500)
                    }
                }
            CompositionLocalProvider(LocalWindowInfo provides landscapeWindowInfo) {
                assertThat(defaultTimePickerLayoutType).isEqualTo(TimePickerLayoutType.Horizontal)
            }
        }
    }

    @Test
    fun timePicker_initialState() {
        val state = TimePickerState(initialHour = 14, initialMinute = 23, is24Hour = false)
        rule.setMaterialContent(lightColorScheme()) { TimePicker(state) }

        rule
            .onNodeWithTimeValue(number = 2, selection = TimePickerSelectionMode.Hour)
            .assertIsSelected()

        rule
            .onNodeWithTimeValue(number = 23, selection = TimePickerSelectionMode.Minute)
            .assertExists()

        rule.onNodeWithText("AM").assertExists()

        rule.onNodeWithText("PM").assertExists().assertIsSelected()
    }

    @Test
    fun timePicker_switchToMinutes() {
        val state = TimePickerState(initialHour = 14, initialMinute = 23, is24Hour = false)
        rule.setMaterialContent(lightColorScheme()) { TimePicker(state) }

        rule
            .onNodeWithTimeValue(number = 23, selection = TimePickerSelectionMode.Minute)
            .performClick()

        rule.runOnIdle { assertThat(state.selection).isEqualTo(TimePickerSelectionMode.Minute) }
    }

    @Test
    fun timePicker_selectHour() {
        val state = TimePickerState(initialHour = 14, initialMinute = 23, is24Hour = false)
        rule.setMaterialContent(lightColorScheme()) { TimePicker(state) }

        rule
            .onNodeWithTimeValue(number = 6, selection = TimePickerSelectionMode.Hour)
            .performClick()

        rule.waitForIdle()

        assertThat(state.hour).isEqualTo(18)
        // shows 06 in display
        rule.onNodeWithText("06").assertExists()

        if (state.selection == TimePickerSelectionMode.Hour) {
            rule.onNodeWithText("23").performClick()
            rule.waitForIdle()
        }

        rule.onNodeWithText("23").assertIsSelected()
    }

    @Test
    fun timePicker_selectHour_a11y() {
        rule.mainClock.autoAdvance = false
        val state = TimePickerState(initialHour = 14, initialMinute = 23, is24Hour = false)

        rule.setMaterialContent(lightColorScheme()) {
            // Force keyboard input mode to disable the auto-switch to minutes behavior
            val fakeKeyboardModeManager =
                object : InputModeManager {
                    override val inputMode: InputMode = InputMode.Keyboard

                    override fun requestInputMode(inputMode: InputMode) = true
                }

            CompositionLocalProvider(LocalInputModeManager provides fakeKeyboardModeManager) {
                TimePicker(state)
            }
        }

        rule
            .onNodeWithTimeValue(number = 9, selection = TimePickerSelectionMode.Hour)
            .assertHasClickAction()
            .performSemanticsAction(SemanticsActions.OnClick)

        rule.mainClock.advanceTimeBy(1000)

        // state updated (14 = 2 PM, click on 9 PM = 21)
        assertThat(state.hour).isEqualTo(21)

        // Does not switch to minutes automatically in a11y/keyboard mode.
        rule.onNodeWithText("09").assertIsSelected()
    }

    @Test
    fun timeInput_invalidHour_showsErrorAndTriggersLiveRegion() {
        val state = TimePickerState(initialHour = 10, initialMinute = 30, is24Hour = true)

        lateinit var expectedErrorText: String
        lateinit var hourTextFieldDescription: String

        rule.setMaterialContent(lightColorScheme()) {
            expectedErrorText = getString(Strings.TimePicker24HourError)
            hourTextFieldDescription = getString(Strings.TimePickerHourTextField)
            TimeInput(state = state)
        }

        rule.onNodeWithContentDescription(hourTextFieldDescription).performTextReplacement("25")

        rule.waitForIdle()

        rule
            .onNodeWithText(expectedErrorText)
            .assertExists()
            .assert(expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
    }

    @Test
    fun timePicker_switchToAM() {
        val state = TimePickerState(initialHour = 14, initialMinute = 23, is24Hour = false)
        rule.setMaterialContent(lightColorScheme()) { TimePicker(state) }

        assertThat(state.hour).isEqualTo(14)

        rule.onNodeWithText("AM").performClick()

        assertThat(state.hour).isEqualTo(2)
    }

    @Test
    fun timePicker_dragging() {
        val state = TimePickerState(initialHour = 0, initialMinute = 23, is24Hour = false)
        rule.setMaterialContent(lightColorScheme()) { TimePicker(state) }

        rule
            .onAllNodes(keyIsDefined(SelectableGroup), useUnmergedTree = true)
            .onLast()
            .performTouchInput {
                down(topCenter)
                // 3 O'Clock
                moveTo(centerRight)
                up()
            }

        rule.runOnIdle { assertThat(state.hour).isEqualTo(3) }
    }

    @Test
    fun timePickerState_format_12h_fromConfig() {
        lateinit var state: TimePickerState

        rule.setMaterialContent(lightColorScheme()) {
            val context = LocalContext.current
            val config = LocalConfiguration.current
            config.setLocale(Locale.US) // 12 hour clock
            val newContext = context.createConfigurationContext(config)

            CompositionLocalProvider(
                LocalContext provides newContext,
                LocalConfiguration provides config,
            ) {
                state = rememberTimePickerState()
            }
        }

        assertThat(state.is24hour).isFalse()
    }

    @Test
    fun timePickerState_format_24h_fromConfig() {
        lateinit var state: TimePickerState

        rule.setMaterialContent(lightColorScheme()) {
            val context = LocalContext.current
            val config = LocalConfiguration.current
            config.setLocale(Locale.FRANCE) // 24 hour clock
            val newContext = context.createConfigurationContext(config)

            CompositionLocalProvider(
                LocalContext provides newContext,
                LocalConfiguration provides config,
            ) {
                state = rememberTimePickerState()
            }
        }

        assertThat(state.is24hour).isTrue()
    }

    @Test
    fun timePicker_toggle_semantics() {
        val state = TimePickerState(initialHour = 14, initialMinute = 23, is24Hour = false)
        lateinit var contentDescription: String
        rule.setMaterialContent(lightColorScheme()) {
            contentDescription = getString(Strings.TimePickerPeriodToggle)
            TimePicker(state)
        }

        rule
            .onNodeWithContentDescription(contentDescription)
            .onChildren()
            .filter(expectValue(SemanticsProperties.Role, Role.Button))
            .assertAll(isSelectable())
    }

    @Test
    fun timePicker_display_semantics() {
        val state = TimePickerState(initialHour = 14, initialMinute = 23, is24Hour = false)
        lateinit var minuteDescription: String
        lateinit var hourDescription: String
        rule.setMaterialContent(lightColorScheme()) {
            minuteDescription = getString(Strings.TimePickerMinuteSelection)
            hourDescription = getString(Strings.TimePickerHourSelection)
            TimePicker(state)
        }

        rule
            .onNodeWithContentDescription(minuteDescription)
            .assertIsSelectable()
            .assertIsNotSelected()
            .assert(expectValue(SemanticsProperties.Role, Role.RadioButton))
            .assertHasClickAction()

        rule
            .onNodeWithContentDescription(hourDescription)
            .assertIsSelectable()
            .assertIsSelected()
            .assert(expectValue(SemanticsProperties.Role, Role.RadioButton))
            .assertHasClickAction()
    }

    @Test
    fun timePicker_display_selectableGroup_semantics() {
        val state = TimePickerState(initialHour = 14, initialMinute = 23, is24Hour = false)
        lateinit var minuteDescription: String
        lateinit var hourDescription: String
        rule.setMaterialContent(lightColorScheme()) {
            minuteDescription = getString(Strings.TimePickerMinuteSelection)
            hourDescription = getString(Strings.TimePickerHourSelection)
            TimePicker(state)
        }

        val hourSelector = rule.onNodeWithContentDescription(hourDescription)
        val minuteSelector = rule.onNodeWithContentDescription(minuteDescription)

        assertThat(hourSelector.fetchSemanticsNode().parent?.id)
            .isEqualTo(minuteSelector.fetchSemanticsNode().parent?.id)

        hourSelector
            .onParent()
            .assert(keyIsDefined(SelectableGroup))
            .assert(expectValue(SemanticsProperties.IsTraversalGroup, true))
            .onChildren()
            .filter(isSelectable())
            .assertCountEquals(2)
    }

    @Test
    fun timePicker_clockFace_hour_semantics() {
        val state = TimePickerState(initialHour = 14, initialMinute = 23, is24Hour = false)
        lateinit var hourDescription: String

        rule.setMaterialContent(lightColorScheme()) {
            hourDescription = getString(Strings.TimePickerHourSuffix, 2)
            TimePicker(state)
        }

        rule
            .onAllNodesWithContentDescription(hourDescription)
            .onLast()
            .onSiblings()
            .assertCountEquals(11)
            .assertAll(
                hasContentDescription(value = "o'clock", substring = true, ignoreCase = true)
            )
    }

    @Test
    fun timePicker_clockFace_selected_semantics() {
        val state = TimePickerState(initialHour = 14, initialMinute = 23, is24Hour = true)

        rule.setMaterialContent(lightColorScheme()) { TimePicker(state) }

        rule.onAllNodesWithText("14").filter(isFocusable()).assertAll(isSelected())
    }

    @Test
    fun timePicker_clockFace_minutes_semantics() {
        val state = TimePickerState(initialHour = 14, initialMinute = 23, is24Hour = false)
        lateinit var minuteDescription: String

        rule.setMaterialContent(lightColorScheme()) {
            minuteDescription = getString(Strings.TimePickerMinuteSuffix, 55)
            TimePicker(state)
        }

        // Switch to minutes
        rule.onNodeWithText("23").performClick()

        rule.waitForIdle()

        rule
            .onNodeWithContentDescription(minuteDescription)
            .assertExists()
            .onSiblings()
            .assertCountEquals(11)
            .assertAll(
                hasContentDescription(value = "minutes", substring = true, ignoreCase = true)
            )
    }

    @Test
    fun timeInput_semantics() {
        val state = TimePickerState(initialHour = 14, initialMinute = 23, is24Hour = true)

        rule.setMaterialContent(lightColorScheme()) { TimeInput(state) }

        rule
            .onNodeWithText("14")
            .assert(isFocusable())
            .assertContentDescriptionContains("for hour")
            .assert(hasImeAction(ImeAction.Next))
            .assert(isFocused())

        rule
            .onAllNodesWithText("23")
            .filterToOne(isSelectable())
            .assert(isNotSelected())
            .performClick()

        rule.onNodeWithText("23").assertContentDescriptionContains("for minutes")
    }

    @Test
    fun timeInput_userOverride_updates() {
        val state = TimePickerState(initialHour = 14, initialMinute = 0, is24Hour = true)

        rule.setMaterialContent(lightColorScheme()) { TimeInput(state) }

        rule.onNodeWithText("14").assert(isFocusable()).assertContentDescriptionContains("for hour")

        rule.runOnIdle {
            state.hour = 20
            state.minute = 12
        }

        rule.waitForIdle()

        rule.onNodeWithText("20").assertContentDescriptionContains("for hour")

        rule.onAllNodesWithText("12").assertCountEquals(2)
    }

    @Test
    fun timeInput_revertedInput_userOverride_stillUpdates() {
        val state = TimePickerState(initialHour = 14, initialMinute = 0, is24Hour = true)

        rule.setMaterialContent(lightColorScheme()) { TimeInput(state) }

        // Attempt invalid input which gets reverted
        rule.onNodeWithText("14").performKeyInput { pressKey(Key.A) }
        rule.waitForIdle()

        // Programmatic update should still update the text field
        rule.runOnIdle {
            state.hour = 20
            state.minute = 12
        }

        rule.waitForIdle()

        rule.onNodeWithText("20").assertContentDescriptionContains("for hour")
        rule.onAllNodesWithText("12").assertCountEquals(2)
    }

    @Test
    fun timePicker_userOverride_updates() {
        val state = TimePickerState(initialHour = 14, initialMinute = 0, is24Hour = true)

        rule.setMaterialContent(lightColorScheme()) { TimePicker(state) }

        rule.onNodeWithText("14").assertIsSelected()

        rule.runOnIdle { state.hour = 20 }

        rule.waitForIdle()

        rule.onNodeWithText("20").assertIsSelected()
        // Old hour on the clock face should no longer be selected
        rule
            .onNodeWithTimeValue(
                number = 14,
                selection = TimePickerSelectionMode.Hour,
                is24Hour = true,
            )
            .assertIsNotSelected()
    }

    @Test
    fun timePicker_selectHour_toggleAmPm_selectMinute_updatesClockFace() {
        val state = TimePickerState(initialHour = 10, initialMinute = 0, is24Hour = false)

        rule.setMaterialContent(lightColorScheme()) { TimePicker(state) }

        // 1. Toggle AM to PM while in Hour mode, then select hour 6 on the clock face
        rule.onNodeWithText("PM").performClick()
        rule.waitForIdle()
        assertThat(state.hour).isEqualTo(22)

        rule
            .onNodeWithTimeValue(number = 6, selection = TimePickerSelectionMode.Hour)
            .performClick()
        rule.waitForIdle()
        assertThat(state.hour).isEqualTo(18)
        if (state.selection == TimePickerSelectionMode.Hour) {
            rule.onNodeWithText("00").performClick()
            rule.waitForIdle()
        }
        assertThat(state.selection).isEqualTo(TimePickerSelectionMode.Minute)

        // 2. Toggle PM back to AM while in Minute mode
        rule.onNodeWithText("AM").performClick()
        rule.waitForIdle()
        assertThat(state.hour).isEqualTo(6)

        // 3. Select minute 30 on the clock face and verify the clock face selector moved off 00
        rule
            .onNodeWithTimeValue(number = 30, selection = TimePickerSelectionMode.Minute)
            .performClick()
        rule.waitForIdle()

        assertThat(state.minute).isEqualTo(30)
        rule
            .onNodeWithTimeValue(number = 0, selection = TimePickerSelectionMode.Minute)
            .assertIsNotSelected()
    }

    @Test
    fun timeInput_keyboardInput_valid() {
        val state = TimePickerState(initialHour = 10, initialMinute = 23, is24Hour = false)

        rule.setMaterialContent(lightColorScheme()) { TimeInput(state) }

        rule.onNodeWithText("10").performKeyInput {
            pressKey(Key.Zero)
            pressKey(Key.Four)
        }

        rule.waitForIdle()

        // Switched to minutes text field
        rule.onNodeWithText("23").performKeyInput {
            pressKey(Key.Five)
            pressKey(Key.Two)
        }

        assertThat(state.minute).isEqualTo(52)
        assertThat(state.hour).isEqualTo(4)
    }

    @Test
    fun timeInput_keyboardInput_outOfRange() {
        val state = TimePickerState(initialHour = 10, initialMinute = 23, is24Hour = false)

        rule.setMaterialContent(lightColorScheme()) { TimeInput(state) }

        rule.onNodeWithText("10").performKeyInput {
            pressKey(Key.Four)
            pressKey(Key.Four)
        }

        // only the first 4 is accepted
        rule.runOnIdle { assertThat(state.hour).isEqualTo(4) }
    }

    @Test
    fun timeInput_keyboardInput_Nan() {
        val state = TimePickerState(initialHour = 10, initialMinute = 23, is24Hour = false)

        rule.setMaterialContent(lightColorScheme()) { TimeInput(state) }

        rule.onNodeWithText("10").performKeyInput {
            pressKey(Key.A)
            pressKey(Key.B)
            pressKey(Key.C)
            pressKey(Key.NumPadDot)
            pressKey(Key.Comma)
            pressKey(Key.NumPadComma)
        }

        // Value didn't change
        assertThat(state.hour).isEqualTo(10)
    }

    @Test
    fun timeInput_keyboardInput_switchAmPm() {
        val state = TimePickerState(initialHour = 10, initialMinute = 23, is24Hour = false)

        rule.setMaterialContent(lightColorScheme()) { TimeInput(state) }

        rule.onNodeWithText("PM").performClick()

        // Value didn't change
        assertThat(state.hour).isEqualTo(22)
    }

    @Test
    fun timeInput_keyboardInput_maintainsPm() {
        val state = TimePickerState(initialHour = 23, initialMinute = 23, is24Hour = false)

        rule.setMaterialContent(lightColorScheme()) { TimeInput(state) }

        assertThat(state.isPm).isTrue()

        rule.onNodeWithText("11").performKeyInput { pressKey(Key.Four) }

        rule.runOnIdle { assertThat(state.isPm).isTrue() }
    }

    @Test
    fun timeInput_input12_maintainsAm() {
        val state = TimePickerState(initialHour = 10, initialMinute = 0, is24Hour = false)

        rule.setMaterialContent(lightColorScheme()) { TimeInput(state) }

        rule.onNodeWithText("10").performKeyInput {
            pressKey(Key.One)
            pressKey(Key.Two)
        }

        rule.runOnIdle {
            assertThat(state.isPm).isFalse()
            assertThat(state.hour).isEqualTo(0)
        }
    }

    @Test
    fun timeInput_input12_resultsIn12() {
        val state = TimePickerState(initialHour = 14, initialMinute = 0, is24Hour = false)

        rule.setMaterialContent(lightColorScheme()) { TimeInput(state) }

        rule.onNodeWithText("02").performKeyInput {
            pressKey(Key.One)
            pressKey(Key.Two)
        }

        rule.runOnIdle {
            assertThat(state.isPm).isTrue()
            assertThat(state.hour).isEqualTo(12)
        }
    }

    @Test
    fun timeInput_deleting_maintainsPm() {
        val state = TimePickerState(initialHour = 23, initialMinute = 23, is24Hour = false)

        rule.setMaterialContent(lightColorScheme()) { TimeInput(state) }

        assertThat(state.isPm).isTrue()

        rule.onNodeWithText("11").performKeyInput {
            pressKey(Key.Delete)
            pressKey(Key.Delete)
        }

        assertThat(state.isPm).isTrue()
    }

    @Test
    fun timeInput_24Hour_noAmPm_Toggle() {
        val state = TimePickerState(initialHour = 22, initialMinute = 23, is24Hour = true)

        rule.setMaterialContent(lightColorScheme()) { TimeInput(state) }

        rule.onNodeWithText("PM").assertDoesNotExist()

        rule.onNodeWithText("AM").assertDoesNotExist()
    }

    @Test
    fun timeInput_24Hour_writePmHour() {
        val state = TimePickerState(initialHour = 10, initialMinute = 23, is24Hour = true)

        rule.setMaterialContent(lightColorScheme()) { TimeInput(state) }

        rule.onNodeWithText("10").performKeyInput {
            pressKey(Key.Two)
            pressKey(Key.Two)
        }

        assertThat(state.hour).isEqualTo(22)
    }

    @Test
    fun timeInput_24HourStartingPm_writePmHour() {
        val state = TimePickerState(initialHour = 20, initialMinute = 23, is24Hour = true)

        rule.setMaterialContent(lightColorScheme()) { TimeInput(state) }

        rule.onNodeWithText("20").performKeyInput {
            pressKey(Key.Two)
            pressKey(Key.Two)
        }

        assertThat(state.hour).isEqualTo(22)
    }

    @Test
    fun timeInput_24Hour_writeNoon() {
        val state = TimePickerState(initialHour = 10, initialMinute = 23, is24Hour = true)

        rule.setMaterialContent(lightColorScheme()) { TimeInput(state) }

        rule.onNodeWithText("10").performKeyInput {
            pressKey(Key.One)
            pressKey(Key.Two)
        }

        assertThat(state.hour).isEqualTo(12)
    }

    @Test
    fun timeInput_writeMinute_updatesCurrentAngle() {
        val state =
            AnalogTimePickerState(
                TimePickerState(initialHour = 10, initialMinute = 0, is24Hour = true)
            )

        rule.setMaterialContent(lightColorScheme()) { TimeInput(state) }

        rule.onNodeWithText("10").performKeyInput {
            pressKey(Key.One)
            pressKey(Key.Two)
        }

        rule.onNodeWithText("00").performKeyInput {
            pressKey(Key.Four)
            pressKey(Key.Five)
        }

        assertThat(state.currentAngle).isWithin(0.0001f).of(PI.toFloat())
    }

    @Test
    fun timeInput_24Hour_writeMidnight() {
        val state = TimePickerState(initialHour = 10, initialMinute = 23, is24Hour = true)

        rule.setMaterialContent(lightColorScheme()) { TimeInput(state) }

        rule.onNodeWithText("10").performKeyInput {
            pressKey(Key.Zero)
            pressKey(Key.Zero)
        }

        assertThat(state.hour).isEqualTo(0)
    }

    @Test
    fun state_restoresTimePickerState() {
        val restorationTester = StateRestorationTester(rule)
        var state: TimePickerState? = null
        restorationTester.setContent {
            state = rememberTimePickerState(initialHour = 14, initialMinute = 54, is24Hour = true)
        }

        rule.runOnIdle { state?.selection = TimePickerSelectionMode.Minute }

        state = null

        restorationTester.emulateSavedInstanceStateRestore()

        rule.runOnIdle {
            assertThat(state?.hour).isEqualTo(14)
            assertThat(state?.minute).isEqualTo(54)
            assertThat(state?.is24hour).isTrue()
            assertThat(state?.selection).isEqualTo(TimePickerSelectionMode.Minute)
        }
    }

    @Test
    fun state_setHour_updatesIsPm() {
        val state = TimePickerState(initialHour = 8, initialMinute = 0, is24Hour = false)
        state.hour = 20

        assertThat(state.isPm).isTrue()
    }

    @Test
    fun analogState_setHour_updatesIsPm() {
        val state =
            AnalogTimePickerState(
                TimePickerState(initialHour = 8, initialMinute = 0, is24Hour = false)
            )
        state.hour = 20

        assertThat(state.isPm).isTrue()
    }

    @Test
    fun state_12h_hourInitializationMatches() {
        repeat(24) {
            val state = TimePickerState(initialHour = it, initialMinute = 0, is24Hour = false)

            assertThat(state.hour).isEqualTo(it)
        }
    }

    @Test
    fun state_24h_hourInitializationMatches() {
        repeat(24) {
            val state = TimePickerState(initialHour = it, initialMinute = 0, is24Hour = true)

            assertThat(state.hour).isEqualTo(it)
        }
    }

    @Test
    fun clockFace_24Hour_everyValue() {
        val state =
            AnalogTimePickerState(
                TimePickerState(initialHour = 10, initialMinute = 23, is24Hour = true)
            )

        rule.setMaterialContent(lightColorScheme()) {
            ClockFace(
                modifier = Modifier,
                state = state,
                colors = TimePickerDefaults.colors(),
                autoSwitchToMinute = true,
            )
        }

        repeat(24) { number ->
            rule
                .onNodeWithTimeValue(number, TimePickerSelectionMode.Hour, is24Hour = true)
                .performClick()

            rule.runOnIdle {
                state.selection = TimePickerSelectionMode.Hour
                assertThat(state.hour).isEqualTo(number)
            }

            rule
                .onNodeWithTimeValue(number, TimePickerSelectionMode.Hour, is24Hour = true)
                .assertIsSelected()
        }
    }

    @Test
    fun clockFace_24Hour_everyValue_byKeyboard() {
        val state =
            AnalogTimePickerState(
                    TimePickerState(initialHour = 0, initialMinute = 23, is24Hour = true)
                )
                .apply {
                    // Allow the dial to receive focus in an isolated test environment
                    isDialFocusable = true
                }

        rule.setMaterialContent(lightColorScheme()) {
            LocalInputModeManager.current.requestInputMode(InputMode.Keyboard)
            ClockFace(
                modifier = Modifier,
                state = state,
                colors = TimePickerDefaults.colors(),
                autoSwitchToMinute = false,
            )
        }

        rule.waitForIdle()
        rule.onRoot().performKeyInput { pressKey(Key.Tab) }
        rule.waitForIdle()

        repeat(24) { number ->
            rule
                .onNodeWithTimeValue(number, TimePickerSelectionMode.Hour, is24Hour = true)
                .assertIsFocused()

            rule
                .onNodeWithTimeValue(number, TimePickerSelectionMode.Hour, is24Hour = true)
                .performKeyInput { pressKey(Key.Enter) }

            rule.waitForIdle()

            rule.runOnIdle {
                // Manually revert the component back to Hour selection mode
                state.selection = TimePickerSelectionMode.Hour
                state.isDialFocusable = true
                assertThat(state.hour).isEqualTo(number)
            }

            rule.waitForIdle()

            rule
                .onNodeWithTimeValue(number, TimePickerSelectionMode.Hour, is24Hour = true)
                .assertIsSelected()

            rule
                .onNodeWithTimeValue(number, TimePickerSelectionMode.Hour, is24Hour = true)
                .requestFocus()
            rule.waitForIdle()

            rule
                .onNodeWithTimeValue(number, TimePickerSelectionMode.Hour, is24Hour = true)
                .performKeyInput { pressKey(Key.DirectionRight) }
            rule.waitForIdle()
        }
    }

    @Test
    fun clockFace_12Hour_everyValue() {
        val state =
            AnalogTimePickerState(
                TimePickerState(initialHour = 0, initialMinute = 0, is24Hour = false)
            )

        rule.setMaterialContent(lightColorScheme()) {
            ClockFace(
                modifier = Modifier,
                state = state,
                colors = TimePickerDefaults.colors(),
                autoSwitchToMinute = true,
            )
        }

        repeat(12) { number ->
            val hour =
                when {
                    number == 0 -> 12
                    else -> number
                }

            rule.onNodeWithTimeValue(hour, TimePickerSelectionMode.Hour).performClick()
            rule.runOnIdle {
                state.selection = TimePickerSelectionMode.Hour
                assertThat(state.hour).isEqualTo(number)
            }

            rule
                .onNodeWithTimeValue(hour, TimePickerSelectionMode.Hour, is24Hour = false)
                .assertIsSelected()
        }
    }

    @Test
    fun clockFace_12Hour_everyValue_byKeyboard() {
        val state =
            AnalogTimePickerState(
                    TimePickerState(initialHour = 0, initialMinute = 0, is24Hour = false)
                )
                .apply {
                    // Allow the dial to receive focus in an isolated test environment
                    isDialFocusable = true
                }

        rule.setMaterialContent(lightColorScheme()) {
            LocalInputModeManager.current.requestInputMode(InputMode.Keyboard)
            ClockFace(
                modifier = Modifier,
                state = state,
                colors = TimePickerDefaults.colors(),
                autoSwitchToMinute = false,
            )
        }

        rule.waitForIdle()
        rule.onRoot().performKeyInput { pressKey(Key.Tab) }
        rule.waitForIdle()

        repeat(12) { number ->
            val hour =
                when {
                    number == 0 -> 12
                    else -> number
                }

            rule.onNodeWithTimeValue(hour, TimePickerSelectionMode.Hour).assertIsFocused()

            rule.onNodeWithTimeValue(hour, TimePickerSelectionMode.Hour).performKeyInput {
                pressKey(Key.Enter)
            }

            rule.waitForIdle()

            rule.runOnIdle {
                // Manually revert the component back to Hour selection mode
                state.selection = TimePickerSelectionMode.Hour
                state.isDialFocusable = true
                assertThat(state.hour).isEqualTo(number)
            }

            rule.waitForIdle()

            rule
                .onNodeWithTimeValue(hour, TimePickerSelectionMode.Hour, is24Hour = false)
                .assertIsSelected()

            rule.onNodeWithTimeValue(hour, TimePickerSelectionMode.Hour).requestFocus()
            rule.waitForIdle()

            rule.onNodeWithTimeValue(hour, TimePickerSelectionMode.Hour).performKeyInput {
                pressKey(Key.DirectionRight)
            }
            rule.waitForIdle()
        }
    }

    @Test
    fun clockFace_12Hour_traversalIndex() {
        val state =
            AnalogTimePickerState(
                TimePickerState(initialHour = 0, initialMinute = 0, is24Hour = false)
            )

        rule.setMaterialContent(lightColorScheme()) {
            ClockFace(
                modifier = Modifier,
                state = state,
                colors = TimePickerDefaults.colors(),
                autoSwitchToMinute = true,
            )
        }

        repeat(12) { number ->
            val hour =
                when {
                    number == 0 -> 12
                    else -> number
                }

            rule
                .onNodeWithTimeValue(hour, TimePickerSelectionMode.Hour)
                .assert(
                    SemanticsMatcher("Index of nodes in timepicker") {
                        it.config.getOrNull(SemanticsProperties.TraversalIndex) == number + 1f
                    }
                )
                .performClick()
            rule.runOnIdle {
                state.selection = TimePickerSelectionMode.Hour
                assertThat(state.hour).isEqualTo(number)
            }
        }
    }

    @Test
    fun clockFace_12Hour_initAtNoon() {
        val state = TimePickerState(initialHour = 12, initialMinute = 0, is24Hour = false)

        assertThat(state.isPm).isTrue()

        assertThat(state.hour).isEqualTo(12)
    }

    @Test
    fun clockFace_24HourMinutes_everyValue() {
        val state =
            AnalogTimePickerState(
                TimePickerState(initialHour = 10, initialMinute = 23, is24Hour = true)
            )
        state.selection = TimePickerSelectionMode.Minute
        rule.setMaterialContent(lightColorScheme()) {
            ClockFace(
                modifier = Modifier,
                state = state,
                colors = TimePickerDefaults.colors(),
                autoSwitchToMinute = true,
            )
        }

        repeat(11) { number ->
            rule
                .onNodeWithTimeValue(number * 5, TimePickerSelectionMode.Minute, is24Hour = true)
                .performClick()
            rule.runOnIdle { assertThat(state.minute).isEqualTo(number * 5) }
        }
    }

    @Test
    fun timeInput_showsError_forInvalidHour() {
        val state = TimePickerState(initialHour = 10, initialMinute = 0, is24Hour = true)
        rule.setMaterialContent(lightColorScheme()) { TimeInput(state = state) }

        // Enter invalid hour
        rule.onNodeWithText("10").performKeyInput {
            pressKey(Key.Two)
            pressKey(Key.Seven)
        }

        // Check that error is shown
        rule.runOnIdle {
            assertThat(state.isHourInputValid).isFalse()
            state.selection = TimePickerSelectionMode.Hour
        }

        // Enter valid hour
        rule.onAllNodesWithText("27").onFirst().performKeyInput {
            pressKey(Key.Backspace)
            pressKey(Key.Backspace)
            pressKey(Key.One)
            pressKey(Key.Two)
        }

        rule.runOnIdle { assertThat(state.isHourInputValid).isTrue() }
    }

    @Test
    fun timeInput_showsError_forInvalidMinute() {
        val state = TimePickerState(initialHour = 10, initialMinute = 0, is24Hour = true)
        state.selection = TimePickerSelectionMode.Minute
        rule.setMaterialContent(lightColorScheme()) { TimeInput(state = state) }

        rule.onNodeWithText("00").performKeyInput {
            pressKey(Key.Nine)
            pressKey(Key.Nine)
        }

        rule.waitForIdle()
        rule.runOnIdle { assertThat(state.isMinuteInputValid).isFalse() }

        // Enter valid minute
        rule.onNodeWithText("99").performKeyInput {
            pressKey(Key.Backspace)
            pressKey(Key.Backspace)
            pressKey(Key.One)
            pressKey(Key.Two)
        }

        rule.runOnIdle { assertThat(state.isMinuteInputValid).isTrue() }
    }

    @Test
    fun timeInput_updateFocus_validInput() {
        val state = TimePickerState(initialHour = 10, initialMinute = 0, is24Hour = true)
        rule.setMaterialContent(lightColorScheme()) { TimeInput(state = state) }

        // Replace with new valid hour
        rule.onNodeWithText("10").performTextReplacement("12")
        rule.waitForIdle()

        // Verify focus behavior
        assertThat(state.selection).isEqualTo(TimePickerSelectionMode.Minute)
    }

    @Test
    fun timeInput_maintainFocus_invalidInput() {
        val state = TimePickerState(initialHour = 10, initialMinute = 0, is24Hour = true)
        rule.setMaterialContent(lightColorScheme()) { TimeInput(state = state) }

        // Replace with invalid hour
        rule.onNodeWithText("10").performTextReplacement("27")
        rule.waitForIdle()

        // Verify focus behavior
        assertThat(state.selection).isEqualTo(TimePickerSelectionMode.Hour)
    }

    @Test
    fun vibrantTimeInput_24Hour_invalidHour_showsErrorText() {
        val state = TimePickerState(initialHour = 10, initialMinute = 0, is24Hour = true)
        lateinit var expectedErrorText: String

        rule.setMaterialContent(lightColorScheme()) {
            expectedErrorText = getString(Strings.TimePicker24HourError)
            TimeInput(state = state, shapes = TimePickerDefaults.shapes())
        }

        // Enter invalid hour boundary
        rule.onNodeWithText("10").performKeyInput {
            pressKey(Key.Two)
            pressKey(Key.Four)
        }

        rule.waitForIdle()

        // Check that error is shown
        rule.runOnIdle {
            assertThat(state.isHourInputValid).isFalse()
            assertThat(state.selection).isEqualTo(TimePickerSelectionMode.Hour)
        }

        rule.onNodeWithText(expectedErrorText).assertExists()
    }

    @Test
    fun vibrantTimeInput_24Hour_invalidMinute_showsErrorText() {
        val state = TimePickerState(initialHour = 10, initialMinute = 0, is24Hour = true)
        state.selection = TimePickerSelectionMode.Minute
        lateinit var expectedErrorText: String

        rule.setMaterialContent(lightColorScheme()) {
            expectedErrorText = getString(Strings.TimePickerMinuteError)
            TimeInput(state = state, shapes = TimePickerDefaults.shapes())
        }

        // Enter invalid minute boundary
        rule.onNodeWithText("00").performKeyInput {
            pressKey(Key.Six)
            pressKey(Key.Zero)
        }

        rule.waitForIdle()

        rule.runOnIdle {
            assertThat(state.isMinuteInputValid).isFalse()
            assertThat(state.selection).isEqualTo(TimePickerSelectionMode.Minute)
        }

        rule.onNodeWithText(expectedErrorText).assertExists()
    }

    @Test
    fun vibrantTimeInput_12Hour_invalidHour_am_showsErrorText() {
        val state = TimePickerState(initialHour = 10, initialMinute = 0, is24Hour = false)
        lateinit var expectedErrorText: String

        rule.setMaterialContent(lightColorScheme()) {
            expectedErrorText = getString(Strings.TimePickerHourError)
            TimeInput(state = state, shapes = TimePickerDefaults.shapes())
        }

        // Enter invalid hour boundary 13 for 12h AM mode (initial hour < 12)
        rule.onNodeWithText("10").performKeyInput {
            pressKey(Key.One)
            pressKey(Key.Three)
        }

        rule.waitForIdle()

        rule.runOnIdle {
            assertThat(state.isHourInputValid).isFalse()
            assertThat(state.isPm).isFalse()
            assertThat(state.selection).isEqualTo(TimePickerSelectionMode.Hour)
        }

        rule.onNodeWithText(expectedErrorText).assertExists()
    }

    @Test
    fun vibrantTimeInput_12Hour_invalidHour_pm_showsErrorText() {
        val state = TimePickerState(initialHour = 22, initialMinute = 0, is24Hour = false)
        lateinit var expectedErrorText: String

        rule.setMaterialContent(lightColorScheme()) {
            expectedErrorText = getString(Strings.TimePickerHourError)
            TimeInput(state = state, shapes = TimePickerDefaults.shapes())
        }

        // Enter invalid hour boundary 13 for 12h PM mode
        rule.onNodeWithText("10").performKeyInput {
            pressKey(Key.One)
            pressKey(Key.Three)
        }

        rule.waitForIdle()

        rule.runOnIdle {
            assertThat(state.isHourInputValid).isFalse()
            assertThat(state.isPm).isTrue()
            assertThat(state.selection).isEqualTo(TimePickerSelectionMode.Hour)
        }

        rule.onNodeWithText(expectedErrorText).assertExists()
    }

    @Test
    fun timeInput_12Hour_validHour_autoAdvancesFocus() {
        val state = TimePickerState(initialHour = 8, initialMinute = 0, is24Hour = false)

        rule.setMaterialContent(lightColorScheme()) { TimeInput(state = state) }

        // Type 0 then 1 then 3 in 12h mode: 01 stays in Hour, 3 auto-advances to Minute
        rule.onNodeWithText("08").performKeyInput {
            pressKey(Key.Zero)
            pressKey(Key.One)
            pressKey(Key.Three)
        }

        rule.waitForIdle()

        rule.runOnIdle {
            assertThat(state.isHourInputValid).isTrue()
            assertThat(state.selection).isEqualTo(TimePickerSelectionMode.Minute)
            assertThat(state.minute).isEqualTo(3)
        }
    }

    @Test
    fun timeInput_12Hour_delete_doesNotAdvanceFocus() {
        val state = TimePickerState(initialHour = 8, initialMinute = 0, is24Hour = false)

        rule.setMaterialContent(lightColorScheme()) { TimeInput(state = state) }

        // Delete '0' from "08" in 12h mode
        rule.onNodeWithText("08").performKeyInput { pressKey(Key.Delete) }

        rule.waitForIdle()

        rule.runOnIdle { assertThat(state.selection).isEqualTo(TimePickerSelectionMode.Hour) }
    }

    @Test
    fun timeInput_12Hour_singleDigit2To9_autoAdvancesFocus() {
        val state = TimePickerState(initialHour = 10, initialMinute = 0, is24Hour = false)

        rule.setMaterialContent(lightColorScheme()) { TimeInput(state = state) }

        // Typing a single digit 2..9 into a 12-hour two-digit field auto-advances to the field
        rule.onNodeWithText("10").performKeyInput { pressKey(Key.Four) }

        rule.waitForIdle()

        rule.runOnIdle {
            assertThat(state.hour).isEqualTo(4)
            assertThat(state.isHourInputValid).isTrue()
            assertThat(state.selection).isEqualTo(TimePickerSelectionMode.Minute)
        }
    }

    @Test
    fun timeInput_12Hour_singleDigitOne_doesNotAutoAdvanceFocus() {
        val state = TimePickerState(initialHour = 10, initialMinute = 0, is24Hour = false)

        rule.setMaterialContent(lightColorScheme()) { TimeInput(state = state) }

        // Typing '1' could be the prefix of 10, 11, or 12, so it should not auto-advance
        rule.onNodeWithText("10").performKeyInput { pressKey(Key.One) }

        rule.waitForIdle()

        rule.runOnIdle {
            assertThat(state.hour).isEqualTo(1)
            assertThat(state.isHourInputValid).isTrue()
            assertThat(state.selection).isEqualTo(TimePickerSelectionMode.Hour)
        }
    }

    @Test
    fun timeInput_24Hour_singleDigit_doesNotAutoAdvanceFocus() {
        val state = TimePickerState(initialHour = 10, initialMinute = 0, is24Hour = true)

        rule.setMaterialContent(lightColorScheme()) { TimeInput(state = state) }

        // In 24-hour mode, single digits should not auto-advance
        rule.onNodeWithText("10").performKeyInput { pressKey(Key.Four) }

        rule.waitForIdle()

        rule.runOnIdle {
            assertThat(state.hour).isEqualTo(4)
            assertThat(state.isHourInputValid).isTrue()
            assertThat(state.selection).isEqualTo(TimePickerSelectionMode.Hour)
        }
    }

    @Test
    fun timeInput_cursorMove_doesNotAutoAdvanceFocus() {
        val state = TimePickerState(initialHour = 10, initialMinute = 23, is24Hour = false)

        rule.setMaterialContent(lightColorScheme()) { TimeInput(state = state) }

        // Tapping an already-focused 2-digit hour repositions the cursor without modifying text
        rule.onNodeWithText("10").performClick()
        rule.waitForIdle()
        rule.runOnIdle { assertThat(state.selection).isEqualTo(TimePickerSelectionMode.Hour) }

        rule.onNodeWithText("10").performKeyInput {
            pressKey(Key.MoveHome)
            pressKey(Key.DirectionRight)
            // Select [0, 1) and collapse selection without modifying text
            pressKey(Key.MoveHome)
            withKeyDown(Key.ShiftLeft) { pressKey(Key.DirectionRight) }
            pressKey(Key.DirectionRight)
        }

        rule.waitForIdle()

        rule.runOnIdle { assertThat(state.selection).isEqualTo(TimePickerSelectionMode.Hour) }
        rule
            .onNodeWithText("10")
            .assert(isFocused())
            .assert(expectValue(SemanticsProperties.TextSelectionRange, TextRange(1)))
    }

    @Test
    fun timeInput_minute_imeDone_invokesDefaultAction() {
        var keyboardDismissed = false
        val keyboardController =
            object : SoftwareKeyboardController {
                override fun show() {}

                override fun hide() {
                    keyboardDismissed = true
                }
            }

        val state = TimePickerState(initialHour = 10, initialMinute = 23, is24Hour = false)
        state.selection = TimePickerSelectionMode.Minute

        rule.setMaterialContent(lightColorScheme()) {
            CompositionLocalProvider(LocalSoftwareKeyboardController provides keyboardController) {
                TimeInput(state = state)
            }
        }

        rule.onNodeWithText("23").performImeAction()

        rule.runOnIdle { assertThat(keyboardDismissed).isTrue() }
    }

    @Test
    fun clockFace_12HourMinutes_everyValue() {
        val state =
            AnalogTimePickerState(
                TimePickerState(initialHour = 10, initialMinute = 23, is24Hour = false)
            )
        state.selection = TimePickerSelectionMode.Minute
        rule.setMaterialContent(lightColorScheme()) {
            ClockFace(
                modifier = Modifier,
                state = state,
                colors = TimePickerDefaults.colors(),
                autoSwitchToMinute = true,
            )
        }

        repeat(11) { number ->
            rule.onNodeWithTimeValue(number * 5, TimePickerSelectionMode.Minute).performClick()
            rule.runOnIdle { assertThat(state.minute).isEqualTo(number * 5) }
        }
    }

    @Test
    fun vibrantTimeInput_keyboardInput_valid() {
        val state = TimePickerState(initialHour = 10, initialMinute = 23, is24Hour = false)

        rule.setMaterialContent(lightColorScheme()) {
            TimeInput(state, shapes = TimePickerDefaults.shapes())
        }

        rule.onNodeWithText("10").performKeyInput {
            pressKey(Key.Zero)
            pressKey(Key.Four)
        }

        rule.waitForIdle()

        // Switched to minutes text field
        rule.onNodeWithText("23").performKeyInput {
            pressKey(Key.Five)
            pressKey(Key.Two)
        }

        assertThat(state.minute).isEqualTo(52)
        assertThat(state.hour).isEqualTo(4)
    }

    @Test
    fun vibrantTimeInput_keyboardInput_switchAmPm() {
        val state = TimePickerState(initialHour = 10, initialMinute = 23, is24Hour = false)

        rule.setMaterialContent(lightColorScheme()) {
            TimeInput(state, shapes = TimePickerDefaults.shapes())
        }

        rule.onNodeWithText("PM").performClick()

        // Value didn't change
        assertThat(state.hour).isEqualTo(22)
    }

    @Test
    fun vibrantTimeInput_keyboardInput_maintainsPm() {
        val state = TimePickerState(initialHour = 23, initialMinute = 23, is24Hour = false)

        rule.setMaterialContent(lightColorScheme()) {
            TimeInput(state, shapes = TimePickerDefaults.shapes())
        }

        assertThat(state.isPm).isTrue()

        rule.onNodeWithText("11").performKeyInput { pressKey(Key.Four) }

        rule.runOnIdle { assertThat(state.isPm).isTrue() }
    }

    @Test
    fun timeScroll_userOverride_updates() {
        val state = TimePickerState(initialHour = 11, initialMinute = 30, is24Hour = false)

        rule.setMaterialContent(lightColorScheme()) {
            TimeScroll(state, shapes = TimePickerDefaults.shapes())
        }

        rule
            .onNode(hasText("11") and hasAnyAncestor(isSelected()), useUnmergedTree = true)
            .assertExists()

        rule.runOnIdle {
            state.hour = 6
            state.minute = 21
        }

        rule.waitForIdle()

        rule
            .onNode(hasText("06") and hasAnyAncestor(isSelected()), useUnmergedTree = true)
            .assertExists()
        rule
            .onNode(hasText("21") and hasAnyAncestor(isSelected()), useUnmergedTree = true)
            .assertExists()
    }

    @Test
    fun timeScroll_12hour_semanticsStateDescription() {
        val state = TimePickerState(initialHour = 12, initialMinute = 30, is24Hour = false)

        rule.setMaterialContent(lightColorScheme()) {
            TimeScroll(state, shapes = TimePickerDefaults.shapes())
        }

        val expectedHourDescription = rule.runOnIdle {
            val res = InstrumentationRegistry.getInstrumentation().context.resources
            res.getString(R.string.m3c_time_picker_hour_suffix, 12)
        }
        val expectedMinuteDescription = rule.runOnIdle {
            val res = InstrumentationRegistry.getInstrumentation().context.resources
            res.getString(R.string.m3c_time_picker_minute_suffix, 30)
        }

        rule
            .onNode(hasStateDescription(expectedHourDescription), useUnmergedTree = true)
            .assertExists()
        rule
            .onNode(hasStateDescription(expectedMinuteDescription), useUnmergedTree = true)
            .assertExists()
    }

    @Test
    fun timeScroll_24hour_semanticsStateDescription() {
        val state = TimePickerState(initialHour = 0, initialMinute = 5, is24Hour = true)

        rule.setMaterialContent(lightColorScheme()) {
            TimeScroll(state, shapes = TimePickerDefaults.shapes())
        }

        val expectedHourDescription = rule.runOnIdle {
            val res = InstrumentationRegistry.getInstrumentation().context.resources
            res.getString(R.string.m3c_time_picker_hour_24h_suffix, 0)
        }
        val expectedMinuteDescription = rule.runOnIdle {
            val res = InstrumentationRegistry.getInstrumentation().context.resources
            res.getString(R.string.m3c_time_picker_minute_suffix, 5)
        }

        rule
            .onNode(hasStateDescription(expectedHourDescription), useUnmergedTree = true)
            .assertExists()
        rule
            .onNode(hasStateDescription(expectedMinuteDescription), useUnmergedTree = true)
            .assertExists()
    }

    @Test
    fun timePicker_displayModeToggle_contentDescription() {
        var displayMode by mutableStateOf(TimePickerDisplayMode.Picker)
        lateinit var keyboardToggleDescription: String
        lateinit var touchToggleDescription: String

        rule.setMaterialContent(lightColorScheme()) {
            keyboardToggleDescription = getString(Strings.TimePickerToggleKeyboard)
            touchToggleDescription = getString(Strings.TimePickerToggleTouch)
            TimePickerDialogDefaults.DisplayModeToggle(
                onDisplayModeChange = {},
                displayMode = displayMode,
            )
        }

        rule.onNodeWithContentDescription(keyboardToggleDescription).assertExists()

        displayMode = TimePickerDisplayMode.Input
        rule.onNodeWithContentDescription(touchToggleDescription).assertExists()
    }

    @Test
    fun timePicker_scrollDisplayModeToggle_contentDescription() {
        var displayMode by mutableStateOf(TimePickerDisplayMode.Scroll)
        lateinit var keyboardToggleDescription: String
        lateinit var scrollToggleDescription: String

        rule.setMaterialContent(lightColorScheme()) {
            keyboardToggleDescription = getString(Strings.TimePickerToggleKeyboard)
            scrollToggleDescription = getString(Strings.TimePickerToggleScroll)
            TimePickerDialogDefaults.ScrollDisplayModeToggle(
                onDisplayModeChange = {},
                displayMode = displayMode,
            )
        }

        rule.onNodeWithContentDescription(keyboardToggleDescription).assertExists()

        displayMode = TimePickerDisplayMode.Input
        rule.onNodeWithContentDescription(scrollToggleDescription).assertExists()
    }

    @Test
    fun timeScroll_withToggle_largeFont() {
        val state = TimePickerState(initialHour = 10, initialMinute = 30, is24Hour = false)

        rule.setMaterialContent(lightColorScheme()) {
            CompositionLocalProvider(
                LocalDensity provides
                    Density(density = LocalDensity.current.density, fontScale = 2f)
            ) {
                TimeScroll(
                    state = state,
                    shapes = TimePickerDefaults.shapes(),
                    toggle = { Text("Toggle") },
                )
            }
        }

        rule.onNodeWithText("AM").assertIsDisplayed().assertIsSelected()
        rule.onNodeWithText("AM").onParent().assertWidthIsAtLeast(48.dp)
        rule.onNodeWithText("PM").assertIsDisplayed().assertIsNotSelected()
        rule.onNodeWithText("PM").onParent().assertWidthIsAtLeast(48.dp)
        rule.onNodeWithText("PM").performClick()
        rule.onNodeWithText("PM").assertIsSelected()
        rule.onNodeWithText("AM").assertIsNotSelected()
    }

    @Test
    fun timeInput_withToggle_largeFont() {
        val state = TimePickerState(initialHour = 10, initialMinute = 30, is24Hour = false)

        rule.setMaterialContent(lightColorScheme()) {
            CompositionLocalProvider(
                LocalDensity provides
                    Density(density = LocalDensity.current.density, fontScale = 2f)
            ) {
                TimeInput(
                    state = state,
                    shapes = TimePickerDefaults.shapes(),
                    toggle = { Text("Toggle") },
                )
            }
        }

        rule.onNodeWithText("AM").assertIsDisplayed().assertIsSelected()
        rule.onNodeWithText("AM").onParent().assertWidthIsAtLeast(48.dp)
        rule.onNodeWithText("PM").assertIsDisplayed().assertIsNotSelected()
        rule.onNodeWithText("PM").onParent().assertWidthIsAtLeast(48.dp)
        rule.onNodeWithText("PM").performClick()
        rule.onNodeWithText("PM").assertIsSelected()
        rule.onNodeWithText("AM").assertIsNotSelected()
    }

    @Test
    fun timeInput_periodToggle_largeFont_noTextOverflow() {
        val state = TimePickerState(initialHour = 10, initialMinute = 30, is24Hour = false)

        rule.setMaterialContent(lightColorScheme()) {
            DeviceConfigurationOverride(
                DeviceConfigurationOverride.Locales(LocaleList("en-GB"))
                    .then(DeviceConfigurationOverride.FontScale(2f))
            ) {
                TimeInput(state = state)
            }
        }

        val amResults = mutableListOf<TextLayoutResult>()
        rule
            .onNodeWithText("a.m.")
            .assertIsDisplayed()
            .assertIsSelected()
            .assertWidthIsEqualTo(52.dp)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) {
                val _ = it(amResults)
            }

        assertThat(amResults).hasSize(1)
        assertThat(amResults[0].lineCount).isEqualTo(1)
        assertThat(amResults[0].didOverflowWidth).isFalse()
        assertThat(amResults[0].didOverflowHeight).isFalse()

        val pmResults = mutableListOf<TextLayoutResult>()
        rule
            .onNodeWithText("p.m.")
            .assertIsDisplayed()
            .assertIsNotSelected()
            .assertWidthIsEqualTo(52.dp)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) {
                val _ = it(pmResults)
            }

        assertThat(pmResults).hasSize(1)
        assertThat(pmResults[0].lineCount).isEqualTo(1)
        assertThat(pmResults[0].didOverflowWidth).isFalse()
        assertThat(pmResults[0].didOverflowHeight).isFalse()
    }

    @Test
    fun timePicker_periodToggle_largeFont_noTextOverflow() {
        val state = TimePickerState(initialHour = 10, initialMinute = 30, is24Hour = false)

        rule.setMaterialContent(lightColorScheme()) {
            DeviceConfigurationOverride(
                DeviceConfigurationOverride.Locales(LocaleList("en-GB"))
                    .then(DeviceConfigurationOverride.FontScale(2f))
            ) {
                TimePicker(state = state, layoutType = TimePickerLayoutType.Vertical)
            }
        }

        val amResults = mutableListOf<TextLayoutResult>()
        rule
            .onNodeWithText("a.m.")
            .assertIsDisplayed()
            .assertIsSelected()
            .assertWidthIsEqualTo(52.dp)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) {
                val _ = it(amResults)
            }

        assertThat(amResults).hasSize(1)
        assertThat(amResults[0].lineCount).isEqualTo(1)
        assertThat(amResults[0].didOverflowWidth).isFalse()
        assertThat(amResults[0].didOverflowHeight).isFalse()

        val pmResults = mutableListOf<TextLayoutResult>()
        rule
            .onNodeWithText("p.m.")
            .assertIsDisplayed()
            .assertIsNotSelected()
            .assertWidthIsEqualTo(52.dp)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) {
                val _ = it(pmResults)
            }

        assertThat(pmResults).hasSize(1)
        assertThat(pmResults[0].lineCount).isEqualTo(1)
        assertThat(pmResults[0].didOverflowWidth).isFalse()
        assertThat(pmResults[0].didOverflowHeight).isFalse()
    }

    @Test
    fun timePicker_periodToggle_themeWithoutTitleMediumSizes_usesDefaults() {
        val state = TimePickerState(initialHour = 10, initialMinute = 30, is24Hour = false)

        rule.setMaterialContent(lightColorScheme()) {
            MaterialTheme(typography = Typography(titleMedium = TextStyle())) {
                TimePicker(state = state, layoutType = TimePickerLayoutType.Vertical)
            }
        }

        rule.onNodeWithText("AM").assertIsDisplayed().assertIsSelected()
        rule.onNodeWithText("PM").assertIsDisplayed().assertIsNotSelected()

        val amResults = mutableListOf<TextLayoutResult>()
        rule.onNodeWithText("AM").performSemanticsAction(SemanticsActions.GetTextLayoutResult) {
            val _ = it(amResults)
        }
        assertThat(amResults).hasSize(1)
        assertThat(amResults[0].layoutInput.style.fontSize).isEqualTo(16.sp)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
internal fun SemanticsNodeInteractionsProvider.onNodeWithTimeValue(
    number: Int,
    selection: TimePickerSelectionMode,
    is24Hour: Boolean = false,
): SemanticsNodeInteraction =
    onAllNodesWithContentDescription(
            contentDescriptionForValue(
                InstrumentationRegistry.getInstrumentation().context.resources,
                selection,
                is24Hour,
                number,
            )
        )
        .onFirst()

@OptIn(ExperimentalMaterial3Api::class)
internal fun contentDescriptionForValue(
    resources: Resources,
    selection: TimePickerSelectionMode,
    is24Hour: Boolean,
    number: Int,
): String {

    val id =
        if (selection == TimePickerSelectionMode.Minute) {
            R.string.m3c_time_picker_minute_suffix
        } else if (is24Hour) {
            R.string.m3c_time_picker_hour_24h_suffix
        } else {
            R.string.m3c_time_picker_hour_suffix
        }

    return resources.getString(id, number)
}
