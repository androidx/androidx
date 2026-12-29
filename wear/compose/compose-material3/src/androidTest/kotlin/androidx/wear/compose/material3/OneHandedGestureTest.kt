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

package androidx.wear.compose.material3

import android.annotation.SuppressLint
import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.os.Build
import android.view.View
import androidx.annotation.RequiresApi
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.testutils.assertContainsColor
import androidx.compose.testutils.assertDoesNotContainColor
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.center
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toOffset
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.ViewInteraction
import androidx.test.espresso.assertion.ViewAssertions.doesNotExist
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.ViewMatchers
import androidx.test.espresso.matcher.ViewMatchers.withContentDescription
import androidx.test.espresso.matcher.ViewMatchers.withEffectiveVisibility
import androidx.test.filters.MediumTest
import androidx.test.filters.SdkSuppress
import androidx.wear.compose.foundation.LocalScreenIsActive
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.ScalingLazyListAnchorType
import androidx.wear.compose.foundation.lazy.ScalingLazyListState
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnState
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.foundation.pager.HorizontalPager
import androidx.wear.compose.foundation.pager.PagerState
import androidx.wear.compose.foundation.pager.VerticalPager
import androidx.wear.compose.foundation.pager.rememberPagerState
import androidx.wear.compose.material3.internal.LocalWristOrientation
import androidx.wear.compose.material3.internal.WristOrientation
import androidx.wear.compose.material3.lazy.rememberTransformationSpec
import androidx.wear.compose.material3.lazy.transformedHeight
import androidx.wear.compose.material3.onehandedgesture.DISMISS_INDICATOR_ANIMATION_DURATION_MILLIS
import androidx.wear.compose.material3.onehandedgesture.DisplayMonitor
import androidx.wear.compose.material3.onehandedgesture.GestureHintDrawable
import androidx.wear.compose.material3.onehandedgesture.INDICATOR_ANIMATION_START_DELAY_MILLIS
import androidx.wear.compose.material3.onehandedgesture.LocalOneHandedGestureEnabled
import androidx.wear.compose.material3.onehandedgesture.LocalOneHandedGestureManager
import androidx.wear.compose.material3.onehandedgesture.MAX_CUSTOM_AVD_ANIMATION_DURATION_MILLIS
import androidx.wear.compose.material3.onehandedgesture.OneHandedGestureAction
import androidx.wear.compose.material3.onehandedgesture.OneHandedGestureClickIndicator
import androidx.wear.compose.material3.onehandedgesture.OneHandedGestureClickIndicatorState
import androidx.wear.compose.material3.onehandedgesture.OneHandedGestureConfiguration
import androidx.wear.compose.material3.onehandedgesture.OneHandedGestureDefaults
import androidx.wear.compose.material3.onehandedgesture.OneHandedGestureHorizontalPageIndicator
import androidx.wear.compose.material3.onehandedgesture.OneHandedGestureIndicatorSize
import androidx.wear.compose.material3.onehandedgesture.OneHandedGestureManager
import androidx.wear.compose.material3.onehandedgesture.OneHandedGestureManagerImpl
import androidx.wear.compose.material3.onehandedgesture.OneHandedGesturePageIndicatorState
import androidx.wear.compose.material3.onehandedgesture.OneHandedGesturePriority
import androidx.wear.compose.material3.onehandedgesture.OneHandedGestureScrollIndicator
import androidx.wear.compose.material3.onehandedgesture.OneHandedGestureScrollIndicatorState
import androidx.wear.compose.material3.onehandedgesture.OneHandedGestureVerticalPageIndicator
import androidx.wear.compose.material3.onehandedgesture.POST_INDICATOR_ANIMATION_DELAY_MILLIS
import androidx.wear.compose.material3.onehandedgesture.PRIMARY_INDICATOR_ANIMATION_DURATION_MILLIS
import androidx.wear.compose.material3.onehandedgesture.SdkGestureInputManager
import androidx.wear.compose.material3.onehandedgesture.oneHandedGesture
import androidx.wear.compose.material3.onehandedgesture.rememberOneHandedGestureConfiguration
import com.google.common.truth.Truth.assertThat
import com.google.testing.junit.testparameterinjector.TestParameter
import com.google.testing.junit.testparameterinjector.TestParameterInjector
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import org.hamcrest.Matchers.containsString
import org.hamcrest.Matchers.startsWith
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@MediumTest
@RunWith(TestParameterInjector::class)
class OneHandedGestureTest {
    @get:Rule val rule = createComposeRule()

    /** Verifies simple primary gesture */
    @Test
    fun simple_primary_gesture() {
        var gestured = false
        var indicatorShown = false
        var pressCoordinates: Offset = Offset.Zero
        var textSize: IntSize = IntSize.Zero
        val sdkGestureInputManager = SdkGestureInputManagerMock()
        val hapticResults = mutableMapOf<HapticFeedbackType, Int>()
        val gestureLabel = "click"
        rule.setContentWithTheme {
            val interactionSource = remember { MutableInteractionSource() }
            val gestureConfig =
                rememberOneHandedGestureConfiguration(action = OneHandedGestureAction.Primary)
            val indicatorState = remember { OneHandedGestureClickIndicatorState() }
            val coroutineScope = rememberCoroutineScope()

            MockSdkGestureInputManager(sdkGestureInputManager, hapticResults) {
                OneHandedGestureClickIndicator(
                    gestureConfiguration = gestureConfig,
                    state = indicatorState,
                ) {
                    Text(
                        "Gesturable",
                        modifier =
                            Modifier.onSizeChanged { textSize = it }
                                .oneHandedGesture(
                                    gestureConfiguration = gestureConfig,
                                    interactionSource = interactionSource,
                                    onGestureLabel = gestureLabel,
                                    onGestureAvailable = {
                                        coroutineScope.launch {
                                            indicatorState.showIndicator()
                                            indicatorShown = true
                                        }
                                    },
                                ) {
                                    gestured = true
                                },
                    )
                }
            }

            interactionSource.ListenForInteractions(onPressInteraction = { pressCoordinates = it })
        }

        // It takes at least a second for indicator to be shown. Fast-forward 3s to allow some delay
        rule.mainClock.advanceTimeBy(3000)
        sdkGestureInputManager.performGesture(SDK_ACTION_PRIMARY)

        rule.runOnIdle {
            assertEquals(true, gestured)
            assertEquals(true, indicatorShown)
            assertEquals(textSize.center.toOffset(), pressCoordinates)
            assertThat(hapticResults).hasSize(1)
            assertEquals(hapticResults[HapticFeedbackType.LongPress], 1)
        }
        // Verify that correct content description is set for a11y
        val context = ApplicationProvider.getApplicationContext<Context>()
        val expectedText =
            context.getString(
                R.string.one_handed_gesture_primary_action_accessibility_text,
                gestureLabel,
            )
        onView(withContentDescription(expectedText)).checkExists()
    }

    /** Verifies that gesture isn't triggered when LocalOneHandedGestureEnabled is false */
    @Test
    fun local_composition_disable_gesture() {
        var gestured = false
        val sdkGestureInputManager = SdkGestureInputManagerMock()
        val hapticResults = mutableMapOf<HapticFeedbackType, Int>()
        val gestureLabel = "click"
        rule.setContentWithTheme {
            MockSdkGestureInputManager(sdkGestureInputManager, hapticResults) {
                // Disable gestures with LocalOneHandedGestureEnabled
                CompositionLocalProvider(LocalOneHandedGestureEnabled provides false) {
                    val gestureConfig =
                        rememberOneHandedGestureConfiguration(
                            action = OneHandedGestureAction.Primary
                        )
                    Text(
                        "Gesturable",
                        modifier =
                            Modifier.oneHandedGesture(
                                gestureConfiguration = gestureConfig,
                                onGestureLabel = gestureLabel,
                            ) {
                                gestured = true
                            },
                    )
                }
            }
        }

        sdkGestureInputManager.performGesture(SDK_ACTION_PRIMARY)

        rule.runOnIdle {
            assertEquals(false, gestured)
            assertThat(hapticResults).hasSize(0)
        }
        // Verify that correct content description is not set for a11y if gestures are disabled
        val context = ApplicationProvider.getApplicationContext<Context>()
        val expectedText =
            context.getString(
                R.string.one_handed_gesture_primary_action_accessibility_text,
                gestureLabel,
            )
        onView(withContentDescription(expectedText)).checkDoesNotExist()
    }

    /** Verifies simple Dismiss gesture */
    @Test
    fun simple_dismiss_gesture() {
        var gestured = false
        var indicatorShown = false
        var pressCoordinates: Offset = Offset.Zero
        var textSize: IntSize = IntSize.Zero
        val sdkGestureInputManager = SdkGestureInputManagerMock()
        val hapticResults = mutableMapOf<HapticFeedbackType, Int>()
        val gestureLabel = "dismiss"
        rule.setContentWithTheme {
            val interactionSource = remember { MutableInteractionSource() }
            val gestureConfig =
                rememberOneHandedGestureConfiguration(action = OneHandedGestureAction.Dismiss)
            val indicatorState = remember { OneHandedGestureClickIndicatorState() }
            val coroutineScope = rememberCoroutineScope()

            MockSdkGestureInputManager(sdkGestureInputManager, hapticResults) {
                OneHandedGestureClickIndicator(
                    gestureConfiguration = gestureConfig,
                    state = indicatorState,
                ) {
                    Text(
                        "Gesturable",
                        modifier =
                            Modifier.onSizeChanged { textSize = it }
                                .oneHandedGesture(
                                    gestureConfiguration = gestureConfig,
                                    interactionSource = interactionSource,
                                    onGestureAvailable = {
                                        coroutineScope.launch {
                                            indicatorState.showIndicator()
                                            indicatorShown = true
                                        }
                                    },
                                    onGestureLabel = gestureLabel,
                                ) {
                                    gestured = true
                                },
                    )
                }
            }
            interactionSource.ListenForInteractions(onPressInteraction = { pressCoordinates = it })
        }

        // It takes at least a second for indicator to be shown. Fast-forward 3s to allow some delay
        rule.mainClock.advanceTimeBy(3000)
        sdkGestureInputManager.performGesture(SDK_ACTION_DISMISS)

        rule.runOnIdle {
            assertEquals(true, gestured)
            assertEquals(true, indicatorShown)
            assertEquals(textSize.center.toOffset(), pressCoordinates)
            assertThat(hapticResults).hasSize(1)
            assertEquals(hapticResults[HapticFeedbackType.LongPress], 1)
        }
        // Verify that correct content description is set
        val context = ApplicationProvider.getApplicationContext<Context>()
        val expectedText =
            context.getString(
                R.string.one_handed_gesture_dismiss_action_accessibility_text,
                gestureLabel,
            )
        onView(withContentDescription(expectedText)).checkExists()
    }

    /** Verifies that the system-provided gesture name is used for the primary gesture */
    @Test
    fun primary_gesture_uses_system_gesture_name() {
        val sdkGestureInputManager =
            SdkGestureInputManagerMock(
                gestureNames = mapOf(SDK_GESTURE_DOUBLE_PINCH to "Custom pinch")
            )

        setOneHandedGestureContent(sdkGestureInputManager, OneHandedGestureAction.Primary) {
            "click"
        }

        onView(withContentDescription(systemGestureText("Custom pinch", "click"))).checkExists()
        onView(
                withContentDescription(
                    gestureText(
                        R.string.one_handed_gesture_primary_action_accessibility_text,
                        "click",
                    )
                )
            )
            .checkDoesNotExist()
    }

    /** Verifies that the system-provided gesture name is used for the dismiss gesture */
    @Test
    fun dismiss_gesture_uses_system_gesture_name() {
        val sdkGestureInputManager =
            SdkGestureInputManagerMock(
                gestureNames = mapOf(SDK_GESTURE_WRIST_TURN to "Custom turn")
            )

        setOneHandedGestureContent(sdkGestureInputManager, OneHandedGestureAction.Dismiss) {
            "dismiss"
        }

        onView(withContentDescription(systemGestureText("Custom turn", "dismiss"))).checkExists()
        onView(
                withContentDescription(
                    gestureText(
                        R.string.one_handed_gesture_dismiss_action_accessibility_text,
                        "dismiss",
                    )
                )
            )
            .checkDoesNotExist()
    }

    /** Verifies that the system-provided name of the gesture bound to the action is used */
    @Test
    fun system_gesture_name_for_other_gesture() {
        val sdkGestureInputManager =
            SdkGestureInputManagerMock(
                gestureForAction = mapOf(SDK_ACTION_PRIMARY to SDK_GESTURE_OTHER),
                gestureNames =
                    mapOf(
                        SDK_GESTURE_OTHER to "Single pinch",
                        SDK_GESTURE_DOUBLE_PINCH to "Double pinch",
                    ),
            )

        setOneHandedGestureContent(sdkGestureInputManager, OneHandedGestureAction.Primary) {
            "click"
        }

        onView(withContentDescription(systemGestureText("Single pinch", "click"))).checkExists()
        onView(withContentDescription(systemGestureText("Double pinch", "click")))
            .checkDoesNotExist()
    }

    /**
     * Verifies that a gesture without a system name or library string is not announced, rather than
     * announcing the action's default gesture
     */
    @Test
    fun other_gesture_without_name_is_not_announced() {
        val sdkGestureInputManager =
            SdkGestureInputManagerMock(
                gestureForAction = mapOf(SDK_ACTION_DISMISS to SDK_GESTURE_OTHER)
            )

        setOneHandedGestureContent(sdkGestureInputManager, OneHandedGestureAction.Dismiss) {
            "dismiss"
        }

        onView(withContentDescription(containsString("dismiss"))).checkDoesNotExist()
    }

    /** Verifies the fallback to the library string when the system name is null, empty or blank */
    @Test
    fun missing_system_gesture_name_falls_back_to_library_string(
        @TestParameter missingName: MissingGestureName
    ) {
        val sdkGestureInputManager =
            SdkGestureInputManagerMock(
                gestureNames = mapOf(SDK_GESTURE_DOUBLE_PINCH to missingName.value)
            )

        setOneHandedGestureContent(sdkGestureInputManager, OneHandedGestureAction.Primary) {
            "click"
        }

        onView(
                withContentDescription(
                    gestureText(
                        R.string.one_handed_gesture_primary_action_accessibility_text,
                        "click",
                    )
                )
            )
            .checkExists()
    }

    /**
     * Verifies that the fallback library string describes the gesture bound to the action. Primary
     * action is bound to wrist turn gesture (instead of the default double pinch) so that the two
     * are distinguishable.
     */
    @Test
    fun fallback_uses_library_string_of_bound_gesture() {
        val sdkGestureInputManager =
            SdkGestureInputManagerMock(
                gestureForAction = mapOf(SDK_ACTION_PRIMARY to SDK_GESTURE_WRIST_TURN)
            )

        setOneHandedGestureContent(sdkGestureInputManager, OneHandedGestureAction.Primary) {
            "click"
        }

        onView(
                withContentDescription(
                    gestureText(
                        R.string.one_handed_gesture_dismiss_action_accessibility_text,
                        "click",
                    )
                )
            )
            .checkExists()
        onView(
                withContentDescription(
                    gestureText(
                        R.string.one_handed_gesture_primary_action_accessibility_text,
                        "click",
                    )
                )
            )
            .checkDoesNotExist()
    }

    /** Verifies that nothing is announced when the bound gesture is unknown */
    @Test
    fun unknown_bound_gesture_is_not_announced() {
        val sdkGestureInputManager =
            SdkGestureInputManagerMock(
                gestureForAction = mapOf(SDK_ACTION_PRIMARY to SDK_GESTURE_UNKNOWN),
                gestureNames = mapOf(SDK_GESTURE_DOUBLE_PINCH to "Custom pinch"),
            )

        setOneHandedGestureContent(sdkGestureInputManager, OneHandedGestureAction.Primary) {
            "click"
        }

        onView(withContentDescription(containsString("click"))).checkDoesNotExist()
    }

    /** Verifies that an existing announcement is cleared when the bound gesture becomes unknown */
    @Test
    fun announcement_is_cleared_when_bound_gesture_becomes_unknown() {
        val sdkGestureInputManager = SdkGestureInputManagerMock()
        var gestureLabel by mutableStateOf("click")
        setOneHandedGestureContent(sdkGestureInputManager, OneHandedGestureAction.Primary) {
            gestureLabel
        }
        onView(
                withContentDescription(
                    gestureText(
                        R.string.one_handed_gesture_primary_action_accessibility_text,
                        "click",
                    )
                )
            )
            .checkExists()

        // Gestures are re-evaluated when the modifier is updated, here through a label change.
        sdkGestureInputManager.gestureForAction = mapOf(SDK_ACTION_PRIMARY to SDK_GESTURE_UNKNOWN)
        gestureLabel = "share"
        rule.mainClock.advanceTimeBy(GESTURE_AVAILABLE_DELAY)
        rule.waitForIdle()

        onView(withContentDescription(containsString("click"))).checkDoesNotExist()
        onView(withContentDescription(containsString("share"))).checkDoesNotExist()
    }

    /** Verifies updating onGestureLabel when the system-provided gesture name is used */
    @Test
    fun updating_onGestureLabel_with_system_gesture_name() {
        val sdkGestureInputManager =
            SdkGestureInputManagerMock(
                gestureNames = mapOf(SDK_GESTURE_DOUBLE_PINCH to "Custom pinch")
            )
        var gestureLabel by mutableStateOf<String?>("click")
        setOneHandedGestureContent(sdkGestureInputManager, OneHandedGestureAction.Primary) {
            gestureLabel
        }

        // Verify initial accessibility announcement for "click"
        onView(withContentDescription(systemGestureText("Custom pinch", "click"))).checkExists()

        // Update onGestureLabel to "share" and verify updated announcement
        gestureLabel = "share"
        rule.mainClock.advanceTimeBy(GESTURE_AVAILABLE_DELAY)
        rule.waitForIdle()
        onView(withContentDescription(systemGestureText("Custom pinch", "share"))).checkExists()
        onView(withContentDescription(systemGestureText("Custom pinch", "click")))
            .checkDoesNotExist()

        // Passing onGestureLabel = null suppresses the announcement.
        gestureLabel = null
        rule.mainClock.advanceTimeBy(GESTURE_AVAILABLE_DELAY)
        rule.waitForIdle()
        onView(withContentDescription(systemGestureText("Custom pinch", "share")))
            .checkDoesNotExist()
    }

    /** Verifies that the AlertDialog default label is combined with the system gesture name */
    @Test
    fun alert_dialog_default_label_uses_system_gesture_name() {
        val sdkGestureInputManager =
            SdkGestureInputManagerMock(
                gestureNames = mapOf(SDK_GESTURE_DOUBLE_PINCH to "Custom pinch")
            )

        rule.setContentWithTheme {
            MockSdkGestureInputManager(sdkGestureInputManager) {
                AlertDialog(
                    visible = true,
                    onDismissRequest = {},
                    title = {},
                    confirmButton = { AlertDialogDefaults.ConfirmButton(onClick = {}) },
                )
            }
        }
        rule.mainClock.advanceTimeBy(GESTURE_AVAILABLE_DELAY)
        rule.waitForIdle()

        val context = ApplicationProvider.getApplicationContext<Context>()
        val defaultConfirmLabel =
            context.getString(
                R.string.one_handed_gesture_alert_dialog_primary_action_confirm_accessibility_text
            )
        onView(withContentDescription(systemGestureText("Custom pinch", defaultConfirmLabel)))
            .checkExists()
    }

    /** Verifies that Clickable priority is higher than Scrollable */
    @Test
    fun clickable_over_scrollable() {
        var scrollGestured = false
        var textGestured = false
        var scrollIndicatorShown = false
        var textIndicatorShown = false
        val sdkGestureInputManager = SdkGestureInputManagerMock()
        val buttonGestureLabel = "click"
        rule.setContentWithTheme {
            val scrollGestureConfig =
                rememberOneHandedGestureConfiguration(
                    action = OneHandedGestureAction.Primary,
                    priority = OneHandedGesturePriority.Scrollable,
                )
            val scrollIndicatorState =
                remember(scrollGestureConfig) { OneHandedGestureScrollIndicatorState() }

            val textGestureConfig =
                rememberOneHandedGestureConfiguration(
                    action = OneHandedGestureAction.Primary,
                    priority = OneHandedGesturePriority.Clickable,
                )
            val textIndicatorState = remember { OneHandedGestureClickIndicatorState() }
            val coroutineScope = rememberCoroutineScope()

            MockSdkGestureInputManager(sdkGestureInputManager) {
                val scrollState = rememberTransformingLazyColumnState()
                ScreenScaffold(
                    scrollIndicator = {
                        OneHandedGestureScrollIndicator(
                            gestureConfiguration = scrollGestureConfig,
                            indicatorState = scrollIndicatorState,
                            scrollState = scrollState,
                            modifier = Modifier.align(Alignment.CenterEnd),
                        )
                    }
                ) { paddings ->
                    TransformingLazyColumn(
                        state = scrollState,
                        modifier =
                            Modifier.oneHandedGesture(
                                gestureConfiguration = scrollGestureConfig,
                                onGestureLabel = "scroll",
                                onGestureAvailable = { scrollIndicatorShown = true },
                            ) {
                                scrollGestured = true
                            },
                        contentPadding = paddings,
                    ) {
                        item {
                            OneHandedGestureClickIndicator(
                                gestureConfiguration = textGestureConfig,
                                state = textIndicatorState,
                            ) {
                                Text(
                                    "Clickable",
                                    modifier =
                                        Modifier.oneHandedGesture(
                                            gestureConfiguration = textGestureConfig,
                                            onGestureLabel = buttonGestureLabel,
                                            onGestureAvailable = {
                                                coroutineScope.launch {
                                                    textIndicatorState.showIndicator()
                                                    textIndicatorShown = true
                                                }
                                            },
                                        ) {
                                            textGestured = true
                                        },
                                )
                            }
                        }
                    }
                }
            }
        }

        // It takes at least a second for indicator to be shown. Wait for 3s to allow some delay
        rule.mainClock.advanceTimeBy(3000)
        sdkGestureInputManager.performGesture(SDK_ACTION_PRIMARY)

        rule.runOnIdle {
            assertEquals(false, scrollIndicatorShown)
            assertEquals(false, scrollGestured)
            assertEquals(true, textIndicatorShown)
            assertEquals(true, textGestured)
        }
        // Verify that correct content description is set
        val context = ApplicationProvider.getApplicationContext<Context>()
        val expectedText =
            context.getString(
                R.string.one_handed_gesture_primary_action_accessibility_text,
                buttonGestureLabel,
            )
        onView(withContentDescription(expectedText)).checkExists()
    }

    /** Verifies that all gestures with the same priority are triggered */
    @Test
    fun two_gestures_same_priority() {
        var tlcGestured = false
        val textGestured = mutableListOf(false, false)
        val textIndicatorShown = mutableListOf(false, false)
        val sdkGestureInputManager = SdkGestureInputManagerMock()
        rule.setContentWithTheme {
            val coroutineScope = rememberCoroutineScope()

            MockSdkGestureInputManager(sdkGestureInputManager) {
                val scrollGestureConfig =
                    rememberOneHandedGestureConfiguration(
                        action = OneHandedGestureAction.Primary,
                        priority = OneHandedGesturePriority.Scrollable,
                    )
                val scrollIndicatorState = remember { OneHandedGestureClickIndicatorState() }
                TransformingLazyColumn(
                    modifier =
                        Modifier.oneHandedGesture(
                            gestureConfiguration = scrollGestureConfig,
                            onGestureLabel = "scroll",
                            onGestureAvailable = {
                                coroutineScope.launch {
                                    scrollIndicatorState.showIndicator()
                                }
                            },
                        ) {
                            tlcGestured = true
                        }
                ) {
                    items(2) { index ->
                        val textGestureConfig =
                            rememberOneHandedGestureConfiguration(
                                action = OneHandedGestureAction.Primary,
                                priority = OneHandedGesturePriority.Clickable,
                            )
                        val textIndicatorState = remember { OneHandedGestureClickIndicatorState() }
                        OneHandedGestureClickIndicator(
                            gestureConfiguration = textGestureConfig,
                            state = textIndicatorState,
                        ) {
                            Text(
                                "Clickable$index",
                                modifier =
                                    Modifier.oneHandedGesture(
                                        gestureConfiguration = textGestureConfig,
                                        onGestureLabel = "click text $index",
                                        onGestureAvailable = {
                                            coroutineScope.launch {
                                                textIndicatorState.showIndicator()
                                                textIndicatorShown[index] = true
                                            }
                                        },
                                    ) {
                                        textGestured[index] = true
                                    },
                            )
                        }
                    }
                }
            }
        }

        // It takes at least a second for indicator to be shown. Wait for 3s to allow some delay
        rule.mainClock.advanceTimeBy(3000)
        sdkGestureInputManager.performGesture(SDK_ACTION_PRIMARY)

        rule.runOnIdle {
            assertEquals(false, tlcGestured)
            // Since all Texts have the same priority, verify that all of them have been gestured
            assertEquals(true, textGestured.all { it })
            assertEquals(true, textIndicatorShown.all { it })
        }
    }

    /** Verifies that onGestureAvailable is invoked after the default delay */
    @Test
    fun show_indicator_default_delay() {
        verifyShowIndicatorDelay(
            showIndicatorDelayMillis = null,
            expectedDelayMillis = OneHandedGestureDefaults.ShowIndicatorDelayMillis,
        )
    }

    /** Verifies that onGestureAvailable is invoked after a custom delay */
    @Test
    fun show_indicator_custom_delay() {
        verifyShowIndicatorDelay(showIndicatorDelayMillis = 2500, expectedDelayMillis = 2500)
    }

    /** Verifies that onGestureAvailable is invoked immediately when the delay is zero */
    @Test
    fun show_indicator_zero_delay() {
        verifyShowIndicatorDelay(showIndicatorDelayMillis = 0, expectedDelayMillis = 0)
    }

    /** Verifies that gestures with different delays are each made available after their delay */
    @Test
    fun show_indicator_with_different_delays() {
        var primaryAvailable = false
        var dismissAvailable = false
        val sdkGestureInputManager = SdkGestureInputManagerMock()
        rule.mainClock.autoAdvance = false
        rule.setContentWithTheme {
            MockSdkGestureInputManager(sdkGestureInputManager) {
                val primaryConfig =
                    rememberOneHandedGestureConfiguration(action = OneHandedGestureAction.Primary)
                val dismissConfig =
                    rememberOneHandedGestureConfiguration(action = OneHandedGestureAction.Dismiss)
                Column {
                    Box(
                        Modifier.size(50.dp).oneHandedGesture(
                            gestureConfiguration = primaryConfig,
                            onGestureLabel = "primary",
                            showIndicatorDelayMillis = 500,
                            onGestureAvailable = { primaryAvailable = true },
                        ) {}
                    )
                    Box(
                        Modifier.size(50.dp).oneHandedGesture(
                            gestureConfiguration = dismissConfig,
                            onGestureLabel = "dismiss",
                            showIndicatorDelayMillis = 2000,
                            onGestureAvailable = { dismissAvailable = true },
                        ) {}
                    )
                }
            }
        }
        rule.waitForIdle()

        // Advance past primary delay (500ms) and verify only primary is available
        rule.mainClock.advanceTimeBy(1000)
        rule.runOnIdle {
            assertEquals(true, primaryAvailable)
            assertEquals(false, dismissAvailable)
        }

        // Advance past dismiss delay (2000ms) and verify both gestures are available
        rule.mainClock.advanceTimeBy(1500)
        rule.runOnIdle {
            assertEquals(true, primaryAvailable)
            assertEquals(true, dismissAvailable)
        }
    }

    @Test
    fun show_indicator_same_priority_different_delays() {
        val availableOrder = mutableListOf<String>()
        val sdkGestureInputManager = SdkGestureInputManagerMock()
        rule.mainClock.autoAdvance = false
        rule.setContentWithTheme {
            MockSdkGestureInputManager(sdkGestureInputManager) {
                Column {
                    listOf("slow" to 2000L, "fast" to 1000L).forEach { (name, delayMillis) ->
                        key(name) {
                            val gestureConfig =
                                rememberOneHandedGestureConfiguration(
                                    action = OneHandedGestureAction.Primary,
                                    priority = OneHandedGesturePriority.Clickable,
                                )
                            Box(
                                Modifier.size(50.dp).oneHandedGesture(
                                    gestureConfiguration = gestureConfig,
                                    onGestureLabel = name,
                                    showIndicatorDelayMillis = delayMillis,
                                    onGestureAvailable = { availableOrder.add(name) },
                                ) {}
                            )
                        }
                    }
                }
            }
        }
        rule.waitForIdle()

        // Advance 900ms (before both delays) and verify neither gesture is available
        rule.mainClock.advanceTimeBy(900)
        rule.runOnIdle { assertThat(availableOrder).isEmpty() }

        // Advance to 1100ms (past 1000ms delay) and verify fast is available first
        rule.mainClock.advanceTimeBy(200)
        rule.runOnIdle { assertThat(availableOrder).containsExactly("fast") }

        // Advance to 2100ms (past 2000ms delay) and verify slow becomes available next
        rule.mainClock.advanceTimeBy(1000)
        rule.runOnIdle { assertThat(availableOrder).containsExactly("fast", "slow").inOrder() }
    }

    /**
     * Verifies that registering multiple oneHandedGestures with the same experienceId doesn't throw
     * an exception
     */
    @Test
    fun register_same_experience_id() {
        val sdkGestureInputManager = SdkGestureInputManagerMock()

        rule.setContentWithTheme {
            MockSdkGestureInputManager(sdkGestureInputManager) {
                repeat(2) {
                    val gestureConfig =
                        rememberOneHandedGestureConfiguration(
                            action = OneHandedGestureAction.Primary
                        )
                    Text(
                        "Clickable$it",
                        modifier =
                            Modifier.oneHandedGesture(
                                gestureConfiguration = gestureConfig,
                                onGestureLabel = "click text $it",
                            ) {},
                    )
                }
            }
        }
        rule.waitForIdle()
    }

    /**
     * Verifies that recreating a composable via [key] with the same explicit `gestureId` keeps the
     * new instance registered and able to receive gestures and show its indicator (b/597277229).
     */
    @Test
    fun recreating_gesture_with_shared_id_keeps_gesture_active() {
        var sessionKey by mutableStateOf(1)
        val gesturedKeys = mutableListOf<Int>()
        val indicatorShownKeys = mutableListOf<Int>()
        val sdkGestureInputManager = SdkGestureInputManagerMock()
        rule.setContentWithTheme {
            MockSdkGestureInputManager(sdkGestureInputManager) {
                key(sessionKey) {
                    val currentKey = sessionKey
                    GestureButton(
                        label = "activate",
                        gestureId = "shared_id",
                        onIndicatorShown = { indicatorShownKeys.add(currentKey) },
                        onGesture = { gesturedKeys.add(currentKey) },
                    )
                }
            }
        }

        rule.mainClock.advanceTimeBy(GESTURE_AVAILABLE_DELAY)
        sdkGestureInputManager.performGesture(SDK_ACTION_PRIMARY)
        rule.waitForIdle()
        sessionKey++
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(GESTURE_AVAILABLE_DELAY)
        sdkGestureInputManager.performGesture(SDK_ACTION_PRIMARY)

        rule.runOnIdle {
            assertThat(gesturedKeys).containsExactly(1, 2).inOrder()
            assertThat(indicatorShownKeys).containsExactly(1, 2).inOrder()
            assertEquals(2, sdkGestureInputManager.notifyIndicatorShownCount)
            assertTrue(sdkGestureInputManager.isSubscribed(SDK_ACTION_PRIMARY))
        }
    }

    /**
     * Verifies that unregistering one of two gestures with equal [OneHandedGestureConfiguration]s
     * leaves the surviving gesture registered and able to receive gestures and show its indicator
     * (b/597277229).
     */
    @Test
    fun unregistering_gesture_keeps_sibling_with_equal_configuration() {
        var showSecond by mutableStateOf(true)
        val gestured = mutableListOf<String>()
        val indicatorsShown = mutableListOf<String>()
        val sdkGestureInputManager = SdkGestureInputManagerMock()
        rule.mainClock.autoAdvance = false
        rule.setContentWithTheme {
            MockSdkGestureInputManager(sdkGestureInputManager) {
                Column {
                    GestureButton(
                        label = "first",
                        gestureId = "shared_id",
                        onIndicatorShown = { indicatorsShown.add("first") },
                        onGesture = { gestured.add("first") },
                    )
                    if (showSecond) {
                        GestureButton(
                            label = "second",
                            gestureId = "shared_id",
                            onIndicatorShown = { indicatorsShown.add("second") },
                            onGesture = { gestured.add("second") },
                        )
                    }
                }
            }
        }
        rule.waitForIdle()

        sdkGestureInputManager.performGesture(SDK_ACTION_PRIMARY)
        rule.waitForIdle()
        // Remove the second sibling before the indicator delay elapses so only the first remains.
        showSecond = false
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(GESTURE_AVAILABLE_DELAY)
        sdkGestureInputManager.performGesture(SDK_ACTION_PRIMARY)

        val expectedFirstText =
            gestureText(R.string.one_handed_gesture_primary_action_accessibility_text, "first")
        val expectedSecondText =
            gestureText(R.string.one_handed_gesture_primary_action_accessibility_text, "second")
        rule.runOnIdle {
            assertThat(gestured).containsExactly("first", "second", "first")
            assertThat(indicatorsShown).containsExactly("first")
            assertEquals(1, sdkGestureInputManager.notifyIndicatorShownCount)
            assertTrue(sdkGestureInputManager.isSubscribed(SDK_ACTION_PRIMARY))
        }
        onView(withContentDescription(expectedFirstText)).checkExists()
        onView(withContentDescription(expectedSecondText)).checkDoesNotExist()
    }

    /**
     * Verifies that removing all gestures sharing an equal [OneHandedGestureConfiguration]
     * unsubscribes and removes the accessibility announcer view (b/597277229).
     */
    @Test
    fun unregistering_all_equal_gestures_removes_accessibility_announcer() {
        var showFirst by mutableStateOf(true)
        var showSecond by mutableStateOf(true)
        val sdkGestureInputManager = SdkGestureInputManagerMock()
        val expectedText =
            gestureText(R.string.one_handed_gesture_primary_action_accessibility_text, "activate")
        rule.setContentWithTheme {
            MockSdkGestureInputManager(sdkGestureInputManager) {
                Column {
                    if (showFirst) {
                        GestureButton(label = "activate", gestureId = "shared_id")
                    }
                    if (showSecond) {
                        GestureButton(label = "activate", gestureId = "shared_id")
                    }
                }
            }
        }

        // Verify initial accessibility announcer is attached
        rule.mainClock.advanceTimeBy(GESTURE_AVAILABLE_DELAY)
        rule.waitForIdle()
        onView(withContentDescription(expectedText)).checkExists()

        // Remove the second sibling and verify the announcer stays attached.
        showSecond = false
        rule.waitForIdle()
        onView(withContentDescription(expectedText)).checkExists()

        // Remove the remaining sibling and verify the announcer is removed.
        showFirst = false
        rule.waitForIdle()
        rule.runOnIdle { assertFalse(sdkGestureInputManager.isSubscribed(SDK_ACTION_PRIMARY)) }
        onView(withContentDescription(expectedText)).checkDoesNotExist()
    }

    /**
     * Verifies that updating a surviving gesture after a sibling with an equal
     * [OneHandedGestureConfiguration] unregisters does not crash while another gesture keeps the
     * view's registry alive, and applies the updated registration (b/597277229, b/596529613).
     */
    @Test
    fun updating_surviving_gesture_after_equal_sibling_unregistered() {
        var showSecond by mutableStateOf(true)
        var firstLabel by mutableStateOf("first")
        var firstGesturedCount = 0
        var dismissGesturedCount = 0
        val sdkGestureInputManager = SdkGestureInputManagerMock()
        rule.setContentWithTheme {
            MockSdkGestureInputManager(sdkGestureInputManager) {
                Column {
                    // Unrelated gesture keeps the per-View GestureRegistry alive after the sibling
                    // unregisters.
                    GestureButton(
                        label = "dismiss",
                        gestureId = "dismiss_id",
                        action = OneHandedGestureAction.Dismiss,
                        onGesture = { dismissGesturedCount++ },
                    )
                    GestureButton(
                        label = firstLabel,
                        gestureId = "shared_id",
                        onGesture = { firstGesturedCount++ },
                    )
                    if (showSecond) {
                        GestureButton(label = "second", gestureId = "shared_id")
                    }
                }
            }
        }
        rule.waitForIdle()

        showSecond = false
        rule.waitForIdle()
        firstLabel = "updated first"
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(GESTURE_AVAILABLE_DELAY)
        sdkGestureInputManager.performGesture(SDK_ACTION_PRIMARY)
        sdkGestureInputManager.performGesture(SDK_ACTION_DISMISS)

        val expectedUpdatedText =
            gestureText(
                R.string.one_handed_gesture_primary_action_accessibility_text,
                "updated first",
            )
        rule.runOnIdle {
            assertEquals(1, firstGesturedCount)
            assertEquals(1, dismissGesturedCount)
        }
        onView(withContentDescription(expectedUpdatedText)).checkExists()
    }

    /**
     * Verifies that updating a gesture does not leak its accessibility announcer view after the
     * gesture is removed (b/597277229).
     */
    @Test
    fun unregistering_updated_gesture_removes_accessibility_announcer() {
        var show by mutableStateOf(true)
        var label by mutableStateOf("first")
        val sdkGestureInputManager = SdkGestureInputManagerMock()
        val expectedText =
            gestureText(R.string.one_handed_gesture_primary_action_accessibility_text, "updated")
        rule.setContentWithTheme {
            MockSdkGestureInputManager(sdkGestureInputManager) {
                if (show) {
                    GestureButton(label = label, gestureId = "shared_id")
                }
            }
        }
        rule.waitForIdle()

        // Update gesture label and verify updated accessibility announcer exists
        label = "updated"
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(GESTURE_AVAILABLE_DELAY)
        rule.waitForIdle()
        onView(withContentDescription(expectedText)).checkExists()

        // Remove gesture and verify unsubscription and announcer removal
        show = false
        rule.waitForIdle()
        rule.runOnIdle { assertFalse(sdkGestureInputManager.isSubscribed(SDK_ACTION_PRIMARY)) }
        onView(withContentDescription(expectedText)).checkDoesNotExist()
    }

    /**
     * Verifies that changing a gesture's action replaces its accessibility announcer and removes
     * the new announcer when the gesture leaves composition (b/597277229).
     */
    @Test
    fun updating_gesture_action_replaces_accessibility_announcer() {
        var show by mutableStateOf(true)
        var action by mutableStateOf(OneHandedGestureAction.Primary)
        val sdkGestureInputManager = SdkGestureInputManagerMock()
        val expectedPrimaryText =
            gestureText(R.string.one_handed_gesture_primary_action_accessibility_text, "activate")
        val expectedDismissText =
            gestureText(R.string.one_handed_gesture_dismiss_action_accessibility_text, "activate")
        rule.setContentWithTheme {
            MockSdkGestureInputManager(sdkGestureInputManager) {
                if (show) {
                    GestureButton(label = "activate", gestureId = "shared_id", action = action)
                }
            }
        }

        // Verify initial Primary accessibility announcer is attached
        rule.mainClock.advanceTimeBy(GESTURE_AVAILABLE_DELAY)
        rule.waitForIdle()
        onView(withContentDescription(expectedPrimaryText)).checkExists()

        // Change action from Primary to Dismiss and verify the announcer is replaced.
        action = OneHandedGestureAction.Dismiss
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(GESTURE_AVAILABLE_DELAY)
        rule.waitForIdle()
        rule.runOnIdle {
            assertFalse(sdkGestureInputManager.isSubscribed(SDK_ACTION_PRIMARY))
            assertTrue(sdkGestureInputManager.isSubscribed(SDK_ACTION_DISMISS))
        }
        onView(withContentDescription(expectedPrimaryText)).checkDoesNotExist()
        onView(withContentDescription(expectedDismissText)).checkExists()

        // Remove the gesture and verify the Dismiss announcer is removed.
        show = false
        rule.waitForIdle()
        rule.runOnIdle { assertFalse(sdkGestureInputManager.isSubscribed(SDK_ACTION_DISMISS)) }
        onView(withContentDescription(expectedDismissText)).checkDoesNotExist()
    }

    /**
     * Verifies that when [LocalScreenIsActive] becomes false the gesture unsubscribes and clears
     * its accessibility announcement while reusing the same announcer view when the screen becomes
     * active again.
     */
    @Test
    fun inactive_screen_clears_and_restores_accessibility_announcer() {
        var isScreenActive by mutableStateOf(true)
        var gesturedCount = 0
        var initialAnnouncerView: View? = null
        val sdkGestureInputManager = SdkGestureInputManagerMock()
        val expectedText =
            gestureText(R.string.one_handed_gesture_primary_action_accessibility_text, "activate")
        rule.setContentWithTheme {
            MockSdkGestureInputManager(sdkGestureInputManager) {
                CompositionLocalProvider(LocalScreenIsActive provides isScreenActive) {
                    GestureButton(
                        label = "activate",
                        gestureId = "shared_id",
                        onGesture = { gesturedCount++ },
                    )
                }
            }
        }

        // Verify initial accessibility announcer is attached and record its view
        rule.mainClock.advanceTimeBy(GESTURE_AVAILABLE_DELAY)
        rule.waitForIdle()
        onView(withContentDescription(expectedText)).checkExists().check { view, _ ->
            initialAnnouncerView = view
        }

        // Deactivate the screen and verify the gesture and announcement are cleared.
        isScreenActive = false
        rule.waitForIdle()
        sdkGestureInputManager.performGesture(SDK_ACTION_PRIMARY)
        rule.runOnIdle {
            assertFalse(sdkGestureInputManager.isSubscribed(SDK_ACTION_PRIMARY))
            assertEquals(0, gesturedCount)
        }
        onView(withContentDescription(expectedText)).checkDoesNotExist()

        // Reactivate the screen and verify the gesture and announcement are restored.
        isScreenActive = true
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(GESTURE_AVAILABLE_DELAY)
        sdkGestureInputManager.performGesture(SDK_ACTION_PRIMARY)
        rule.runOnIdle {
            assertTrue(sdkGestureInputManager.isSubscribed(SDK_ACTION_PRIMARY))
            assertEquals(1, gesturedCount)
        }
        onView(withContentDescription(expectedText)).checkExists().check { view, _ ->
            assertThat(view).isSameInstanceAs(initialAnnouncerView)
        }
    }

    /**
     * Verifies that updating one of two gestures sharing an equal [OneHandedGestureConfiguration]
     * only updates that instance and does not overwrite its sibling (b/597277229).
     */
    @Test
    fun updating_gesture_does_not_replace_sibling_with_equal_configuration() {
        var secondAction by mutableStateOf(OneHandedGestureAction.Primary)
        val gestured = mutableListOf<String>()
        val sdkGestureInputManager = SdkGestureInputManagerMock()
        rule.setContentWithTheme {
            MockSdkGestureInputManager(sdkGestureInputManager) {
                Column {
                    GestureButton(
                        label = "first",
                        gestureId = "shared_id",
                        onGesture = { gestured.add("first") },
                    )
                    GestureButton(
                        label = "second",
                        gestureId = "shared_id",
                        action = secondAction,
                        onGesture = { gestured.add("second") },
                    )
                }
            }
        }
        rule.waitForIdle()

        secondAction = OneHandedGestureAction.Dismiss
        rule.waitForIdle()
        sdkGestureInputManager.performGesture(SDK_ACTION_PRIMARY)
        val afterPrimary = rule.runOnIdle { gestured.toList() }
        sdkGestureInputManager.performGesture(SDK_ACTION_DISMISS)

        rule.runOnIdle {
            assertThat(afterPrimary).containsExactly("first")
            assertThat(gestured).containsExactly("first", "second").inOrder()
        }
    }

    @Test(expected = IllegalArgumentException::class)
    fun register_indicators_with_different_floating_value_throws_error() {
        val gestureConfig =
            OneHandedGestureConfiguration(
                action = OneHandedGestureAction.Primary,
                gestureId = "key",
            )

        rule.setContentWithTheme {
            // Register initial gesture indicator
            LocalOneHandedGestureManager.current.registerGestureIndicator(
                gestureConfig,
                isFloating = true,
                duration = 500.milliseconds,
            )

            // Should throw
            LocalOneHandedGestureManager.current.registerGestureIndicator(
                gestureConfig,
                isFloating = false,
                duration = 500.milliseconds,
            )
        }
        rule.waitForIdle()
    }

    @Test(expected = IllegalArgumentException::class)
    fun register_indicators_with_different_duration_throws_error() {
        val gestureConfig =
            OneHandedGestureConfiguration(
                action = OneHandedGestureAction.Primary,
                gestureId = "key",
            )

        rule.setContentWithTheme {
            // Register initial gesture indicator
            LocalOneHandedGestureManager.current.registerGestureIndicator(
                gestureConfig,
                isFloating = true,
                duration = 500.milliseconds,
            )

            // Should throw
            LocalOneHandedGestureManager.current.registerGestureIndicator(
                gestureConfig,
                isFloating = true,
                duration = 250.milliseconds,
            )
        }
        rule.waitForIdle()
    }

    /** Verifies behavior of gesturable Composables in Pager */
    @Test
    fun pager_gesture_aware_content_per_page() {
        val numberOfPages = 10
        val textGestured = MutableList(numberOfPages) { false }
        val sdkGestureInputManager = SdkGestureInputManagerMock()
        rule.setContentWithTheme {
            val state = rememberPagerState { numberOfPages }

            MockSdkGestureInputManager(sdkGestureInputManager) {
                HorizontalPager(
                    state = state,
                    modifier = Modifier.fillMaxSize().testTag("Pager"),
                ) { page ->
                    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        val gestureConfig =
                            rememberOneHandedGestureConfiguration(
                                action = OneHandedGestureAction.Primary
                            )
                        Text(
                            "Clickable $page",
                            modifier =
                                Modifier.oneHandedGesture(
                                    gestureConfiguration = gestureConfig,
                                    onGestureLabel = "click text",
                                ) {
                                    textGestured[page] = true
                                },
                        )
                    }
                }
            }
        }

        repeat(numberOfPages) {
            sdkGestureInputManager.performGesture(SDK_ACTION_PRIMARY)
            rule.onNodeWithTag("Pager").performTouchInput { swipeLeft() }
        }

        rule.runOnIdle {
            // Check that Texts on all Pager pages have been gestured
            assertEquals(true, textGestured.all { it })
        }
    }

    /** Verifies that updating Modifier.oneHandedGesture is correctly handled by the system */
    @Test
    fun updating_one_handed_gesture_modifier() {
        val buttonGestured = MutableList(2) { 0 }
        val sdkGestureInputManager = SdkGestureInputManagerMock()
        rule.setContentWithTheme {
            var invertPriorities by remember { mutableStateOf(false) }
            MockSdkGestureInputManager(sdkGestureInputManager) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    val button1Spec =
                        rememberOneHandedGestureConfiguration(
                            action = OneHandedGestureAction.Primary,
                            priority =
                                if (invertPriorities) OneHandedGesturePriority.Clickable
                                else OneHandedGesturePriority.Unspecified,
                        )

                    val button2Spec =
                        rememberOneHandedGestureConfiguration(
                            action = OneHandedGestureAction.Primary,
                            priority =
                                if (invertPriorities) OneHandedGesturePriority.Unspecified
                                else OneHandedGesturePriority.Clickable,
                        )

                    Button(
                        onClick = { invertPriorities = !invertPriorities },
                        modifier = Modifier.testTag("InvertPriorityButton"),
                    ) {
                        Text("Invert priority")
                    }

                    Button(
                        onClick = {},
                        modifier =
                            Modifier.oneHandedGesture(
                                gestureConfiguration = button1Spec,
                                onGestureLabel = "click first button",
                            ) {
                                buttonGestured[0]++
                            },
                    ) {
                        Text("Gesturable 1")
                    }
                    Button(
                        onClick = {},
                        modifier =
                            Modifier.oneHandedGesture(
                                gestureConfiguration = button2Spec,
                                onGestureLabel = "click second button",
                            ) {
                                buttonGestured[1]++
                            },
                    ) {
                        Text("Gesturable 2")
                    }
                }
            }
        }

        // Perform gesture with default priorities and verify second button triggers
        sdkGestureInputManager.performGesture(SDK_ACTION_PRIMARY)
        rule.runOnIdle {
            // By default, 2nd button has higher priority and should be gestured
            assertEquals(buttonGestured[0], 0)
            assertEquals(buttonGestured[1], 1)
        }

        // Invert priorities, perform gesture, and verify first button triggers
        rule.onNodeWithTag("InvertPriorityButton").performClick()
        rule.waitForIdle()
        sdkGestureInputManager.performGesture(SDK_ACTION_PRIMARY)
        rule.runOnIdle {
            // After inverting priority, first button should be gestured. Number of gestures
            // performed on the second button should not change
            assertEquals(buttonGestured[0], 1)
            assertEquals(buttonGestured[1], 1)
        }
    }

    /**
     * Verifies that recomposing the caller with unchanged gesture arguments doesn't show the
     * indicator again.
     */
    @Test
    fun recomposition_does_not_replay_indicator() {
        var recompositionTrigger by mutableStateOf(0)
        var compositionCount = 0
        var indicatorShownCount = 0
        var gesturedCount = 0
        var pressCount = 0
        val sdkGestureInputManager = SdkGestureInputManagerMock()
        rule.mainClock.autoAdvance = false
        rule.setContentWithTheme {
            val interactionSource = remember { MutableInteractionSource() }
            MockSdkGestureInputManager(sdkGestureInputManager) {
                val gestureConfig =
                    rememberOneHandedGestureConfiguration(action = OneHandedGestureAction.Primary)
                SideEffect { compositionCount++ }
                Column {
                    Text("Live count: $recompositionTrigger")
                    Box(
                        Modifier.size(50.dp).oneHandedGesture(
                            gestureConfiguration = gestureConfig,
                            interactionSource = interactionSource,
                            onGestureLabel = "click",
                            onGestureAvailable = { indicatorShownCount++ },
                        ) {
                            gesturedCount++
                        }
                    )
                }
            }
            interactionSource.ListenForInteractions(onPressInteraction = { pressCount++ })
        }
        rule.waitForIdle()

        // Advance past indicator delay and verify indicator is shown once
        rule.mainClock.advanceTimeBy(OneHandedGestureDefaults.ShowIndicatorDelayMillis + 100)
        rule.runOnIdle { assertEquals(1, indicatorShownCount) }

        // Trigger recompositions and verify indicator is not replayed
        repeat(3) { index ->
            recompositionTrigger++
            rule.mainClock.advanceTimeBy(OneHandedGestureDefaults.ShowIndicatorDelayMillis + 100)
            rule.runOnIdle {
                assertEquals(index + 2, compositionCount)
                assertEquals(1, indicatorShownCount)
            }
        }

        // Perform gesture and verify gesture callback and press interaction fire
        sdkGestureInputManager.performGesture(SDK_ACTION_PRIMARY)
        rule.runOnIdle {
            assertEquals(1, gesturedCount)
            assertEquals(1, pressCount)
        }
    }

    /**
     * Verifies that passing new onGesture/onGestureAvailable lambdas or a new interactionSource
     * doesn't call onGestureAvailable again, and that the latest values are used.
     */
    @Test
    fun updating_callbacks_does_not_replay_indicator() {
        var step by mutableStateOf(0)
        var gestureAvailableCount = 0
        var gestureCount = 0
        var firstSourcePressCount = 0
        var secondSourcePressCount = 0
        val firstSource = MutableInteractionSource()
        val secondSource = MutableInteractionSource()
        val sdkGestureInputManager = SdkGestureInputManagerMock()
        rule.mainClock.autoAdvance = false
        rule.setContentWithTheme {
            MockSdkGestureInputManager(sdkGestureInputManager) {
                val gestureConfig =
                    rememberOneHandedGestureConfiguration(action = OneHandedGestureAction.Primary)
                val currentStep = step
                Box(
                    Modifier.size(50.dp).oneHandedGesture(
                        gestureConfiguration = gestureConfig,
                        interactionSource = if (currentStep < 2) firstSource else secondSource,
                        onGestureLabel = "click",
                        onGestureAvailable = {
                            gestureAvailableCount++
                        },
                    ) {
                        gestureCount++
                    }
                )
            }
            firstSource.ListenForInteractions(onPressInteraction = { firstSourcePressCount++ })
            secondSource.ListenForInteractions(onPressInteraction = { secondSourcePressCount++ })
        }
        rule.waitForIdle()

        // Advance past indicator delay and verify onGestureAvailable fires once
        rule.mainClock.advanceTimeBy(OneHandedGestureDefaults.ShowIndicatorDelayMillis + 100)
        rule.runOnIdle {
            assertEquals(1, gestureAvailableCount)
        }

        // Update callbacks and interactionSource and verify indicator is not replayed
        repeat(3) {
            step++
            rule.mainClock.advanceTimeBy(OneHandedGestureDefaults.ShowIndicatorDelayMillis + 100)
            rule.runOnIdle { assertEquals(1, gestureAvailableCount) }
        }

        // Perform gesture and verify latest callbacks and interactionSource are used
        sdkGestureInputManager.performGesture(SDK_ACTION_PRIMARY)
        rule.runOnIdle {
            assertEquals(1, gestureCount)
            assertEquals(0, firstSourcePressCount)
            assertEquals(1, secondSourcePressCount)
        }
    }

    /** Verifies that changing the gesture configuration calls onGestureAvailable again. */
    @Test
    fun config_change_replays_indicator() {
        var priority by mutableStateOf(OneHandedGesturePriority.Clickable)
        var indicatorShownCount = 0
        val sdkGestureInputManager = SdkGestureInputManagerMock()
        rule.mainClock.autoAdvance = false
        rule.setContentWithTheme {
            MockSdkGestureInputManager(sdkGestureInputManager) {
                val gestureConfig =
                    rememberOneHandedGestureConfiguration(
                        action = OneHandedGestureAction.Primary,
                        priority = priority,
                    )
                Box(
                    Modifier.size(50.dp).oneHandedGesture(
                        gestureConfiguration = gestureConfig,
                        onGestureLabel = "click",
                        onGestureAvailable = { indicatorShownCount++ },
                    ) {}
                )
            }
        }
        rule.waitForIdle()

        // Advance past indicator delay and verify initial indicator is shown
        rule.mainClock.advanceTimeBy(OneHandedGestureDefaults.ShowIndicatorDelayMillis + 100)
        rule.runOnIdle { assertEquals(1, indicatorShownCount) }

        // Change gesture priority and verify indicator is replayed
        priority = OneHandedGesturePriority.Scrollable
        rule.mainClock.advanceTimeBy(OneHandedGestureDefaults.ShowIndicatorDelayMillis + 100)
        rule.runOnIdle { assertEquals(2, indicatorShownCount) }
    }

    /**
     * Verifies that if the device enters ambient mode before the indicator delay elapses, the
     * indicator is neither queried nor shown.
     */
    @Test
    fun ambient_mode_during_delay_skips_indicator() {
        var gestureAvailableCount = 0
        val sdkGestureInputManager = SdkGestureInputManagerMock()
        val displayMonitor = FakeDisplayMonitor()
        rule.mainClock.autoAdvance = false
        rule.setContentWithTheme {
            MockSdkGestureInputManager(
                sdkGestureInputManager,
                displayMonitor = displayMonitor,
            ) {
                val gestureConfig =
                    rememberOneHandedGestureConfiguration(action = OneHandedGestureAction.Primary)
                Box(
                    Modifier.size(50.dp).oneHandedGesture(
                        gestureConfiguration = gestureConfig,
                        onGestureLabel = "click",
                        onGestureAvailable = { gestureAvailableCount++ },
                    ) {}
                )
            }
        }
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(OneHandedGestureDefaults.ShowIndicatorDelayMillis / 2)

        // Enter ambient mode before delay elapses and verify indicator is skipped
        rule.runOnUiThread { displayMonitor.setDisplayOn(false) }
        rule.mainClock.advanceTimeBy(GESTURE_AVAILABLE_DELAY)
        rule.runOnIdle {
            assertEquals(0, gestureAvailableCount)
            assertEquals(0, sdkGestureInputManager.shouldShowIndicatorCount)
        }

        // Exit ambient mode and verify skipped indicator is still not shown
        rule.runOnUiThread { displayMonitor.setDisplayOn(true) }
        rule.mainClock.advanceTimeBy(GESTURE_AVAILABLE_DELAY)
        rule.runOnIdle {
            assertEquals(0, gestureAvailableCount)
            assertEquals(0, sdkGestureInputManager.shouldShowIndicatorCount)
        }
    }

    /**
     * Verifies that with several gestures with different indicator delays, only the indicators
     * whose delay elapses in ambient mode are skipped, and later ones are still shown once the
     * device exits ambient mode.
     */
    @Test
    fun ambient_mode_during_delay_only_skips_gestures_whose_delay_elapsed() {
        var primaryGestureAvailableCount = 0
        var dismissGestureAvailableCount = 0
        val sdkGestureInputManager = SdkGestureInputManagerMock()
        val displayMonitor = FakeDisplayMonitor()
        rule.mainClock.autoAdvance = false
        rule.setContentWithTheme {
            MockSdkGestureInputManager(
                sdkGestureInputManager,
                displayMonitor = displayMonitor,
            ) {
                val primaryGestureConfig =
                    rememberOneHandedGestureConfiguration(action = OneHandedGestureAction.Primary)
                val dismissGestureConfig =
                    rememberOneHandedGestureConfiguration(action = OneHandedGestureAction.Dismiss)
                Column {
                    Box(
                        Modifier.size(50.dp).oneHandedGesture(
                            gestureConfiguration = primaryGestureConfig,
                            onGestureLabel = "click",
                            showIndicatorDelayMillis = 1000L,
                            onGestureAvailable = { primaryGestureAvailableCount++ },
                        ) {}
                    )
                    Box(
                        Modifier.size(50.dp).oneHandedGesture(
                            gestureConfiguration = dismissGestureConfig,
                            onGestureLabel = "dismiss",
                            showIndicatorDelayMillis = 2000L,
                            onGestureAvailable = { dismissGestureAvailableCount++ },
                        ) {}
                    )
                }
            }
        }
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(500L)

        // Enter ambient mode while the first (primary) delay elapses at 1000ms and verify
        // it is skipped.
        rule.runOnUiThread { displayMonitor.setDisplayOn(false) }
        rule.mainClock.advanceTimeBy(1000L)
        rule.runOnIdle { assertEquals(0, primaryGestureAvailableCount) }

        // Exit ambient mode before the second (dismiss) delay elapses at 2000ms and verify
        // only dismiss becomes available.
        rule.runOnUiThread { displayMonitor.setDisplayOn(true) }
        rule.mainClock.advanceTimeBy(600L)
        rule.runOnIdle {
            assertEquals(0, primaryGestureAvailableCount)
            assertEquals(1, dismissGestureAvailableCount)
        }
    }

    /**
     * Verifies that if the device enters ambient mode while a click indicator is animating, the
     * animation is cancelled, the content is restored, and the indicator is not reported as shown.
     */
    @Test
    fun ambient_mode_mid_animation_cancels_click_indicator() {
        var gestureAvailableCount = 0
        val sdkGestureInputManager = SdkGestureInputManagerMock()
        val displayMonitor = FakeDisplayMonitor()
        val indicatorState = OneHandedGestureClickIndicatorState()
        rule.mainClock.autoAdvance = false
        rule.setContentWithTheme {
            val coroutineScope = rememberCoroutineScope()
            MockSdkGestureInputManager(
                sdkGestureInputManager,
                displayMonitor = displayMonitor,
            ) {
                val gestureConfig =
                    rememberOneHandedGestureConfiguration(action = OneHandedGestureAction.Primary)
                Box(
                    Modifier.size(50.dp).oneHandedGesture(
                        gestureConfiguration = gestureConfig,
                        onGestureLabel = "click",
                        onGestureAvailable = {
                            gestureAvailableCount++
                            coroutineScope.launch { indicatorState.showIndicator() }
                        },
                    ) {}
                ) {
                    OneHandedGestureClickIndicator(gestureConfig, indicatorState) { Text("Label") }
                }
            }
        }
        rule.waitForIdle()

        // Advance into click indicator animation and verify it is active
        rule.mainClock.advanceTimeBy(
            OneHandedGestureDefaults.ShowIndicatorDelayMillis +
                INDICATOR_ANIMATION_START_DELAY_MILLIS +
                100
        )
        rule.runOnIdle {
            assertEquals(true, indicatorState.active)
            assertTrue(displayMonitor.hasListeners)
        }

        // Enter ambient mode and verify animation is cancelled and state is reset
        rule.runOnUiThread { displayMonitor.setDisplayOn(false) }
        rule.runOnIdle {
            assertEquals(false, indicatorState.active)
            assertEquals(1f, indicatorState.contentAlpha.value)
            assertEquals(0f, indicatorState.scaleAnimatable.value)
            assertEquals(0, sdkGestureInputManager.notifyIndicatorShownCount)
            assertFalse(displayMonitor.hasListeners)
        }

        // Advance clock while in ambient mode and verify indicator does not restart
        rule.mainClock.advanceTimeBy(GESTURE_AVAILABLE_DELAY)
        rule.runOnIdle {
            assertEquals(false, indicatorState.active)
            assertEquals(0, sdkGestureInputManager.notifyIndicatorShownCount)
            assertEquals(1, gestureAvailableCount)
        }

        // Exit ambient mode and verify cancelled indicator is not replayed or reported
        rule.runOnUiThread { displayMonitor.setDisplayOn(true) }
        rule.mainClock.advanceTimeBy(GESTURE_AVAILABLE_DELAY)
        rule.runOnIdle {
            assertEquals(1, gestureAvailableCount)
            assertEquals(0, sdkGestureInputManager.notifyIndicatorShownCount)
        }
    }

    /**
     * Verifies that if the device enters ambient mode while a scroll indicator is animating, the
     * animation is cancelled, the indicator is reset, and it is not reported as shown.
     */
    @Test
    fun ambient_mode_mid_animation_cancels_scroll_indicator() {
        var gestureAvailableCount = 0
        val sdkGestureInputManager = SdkGestureInputManagerMock()
        val displayMonitor = FakeDisplayMonitor()
        lateinit var scrollIndicatorState: OneHandedGestureScrollIndicatorState
        rule.mainClock.autoAdvance = false
        rule.setContentWithTheme {
            val coroutineScope = rememberCoroutineScope()
            MockSdkGestureInputManager(
                sdkGestureInputManager,
                displayMonitor = displayMonitor,
            ) {
                val gestureConfig =
                    rememberOneHandedGestureConfiguration(
                        action = OneHandedGestureAction.Primary,
                        priority = OneHandedGesturePriority.Scrollable,
                    )
                scrollIndicatorState =
                    remember(gestureConfig) { OneHandedGestureScrollIndicatorState() }
                val scrollState = rememberTransformingLazyColumnState()
                Box(
                    Modifier.fillMaxSize().oneHandedGesture(
                        gestureConfiguration = gestureConfig,
                        onGestureLabel = "scroll",
                        onGestureAvailable = {
                            gestureAvailableCount++
                            coroutineScope.launch { scrollIndicatorState.showIndicator() }
                        },
                    ) {}
                ) {
                    TransformingLazyColumn(state = scrollState) {
                        items(20) { Text("Item $it") }
                    }
                    OneHandedGestureScrollIndicator(
                        gestureConfiguration = gestureConfig,
                        indicatorState = scrollIndicatorState,
                        scrollState = scrollState,
                    )
                }
            }
        }
        rule.waitForIdle()

        // Advance into scroll indicator animation and verify it is active
        rule.mainClock.advanceTimeBy(
            OneHandedGestureDefaults.ShowIndicatorDelayMillis +
                INDICATOR_ANIMATION_START_DELAY_MILLIS +
                100
        )
        rule.runOnIdle {
            assertEquals(true, scrollIndicatorState.active)
            assertTrue(displayMonitor.hasListeners)
        }

        // Enter ambient mode and verify animation is cancelled and state is reset
        rule.runOnUiThread { displayMonitor.setDisplayOn(false) }
        rule.runOnIdle {
            assertEquals(false, scrollIndicatorState.active)
            assertEquals(0f, scrollIndicatorState.scaleAnimatable.value)
            assertEquals(0f, scrollIndicatorState.colorProgress.value)
            assertEquals(0f, scrollIndicatorState.jiggleFractionAnimatable.value)
            assertEquals(0, sdkGestureInputManager.notifyIndicatorShownCount)
            assertFalse(displayMonitor.hasListeners)
        }

        // Advance clock while in ambient mode and verify indicator does not restart
        rule.mainClock.advanceTimeBy(GESTURE_AVAILABLE_DELAY)
        rule.runOnIdle {
            assertEquals(false, scrollIndicatorState.active)
            assertEquals(0, sdkGestureInputManager.notifyIndicatorShownCount)
            assertEquals(1, gestureAvailableCount)
        }

        // Exit ambient mode and verify cancelled indicator is not replayed or reported
        rule.runOnUiThread { displayMonitor.setDisplayOn(true) }
        rule.mainClock.advanceTimeBy(GESTURE_AVAILABLE_DELAY)
        rule.runOnIdle {
            assertEquals(1, gestureAvailableCount)
            assertEquals(0, sdkGestureInputManager.notifyIndicatorShownCount)
        }
    }

    /**
     * Verifies that if the device enters ambient mode while a page indicator is animating, the
     * animation is cancelled, the indicator is reset, and it is not reported as shown.
     */
    @Test
    fun ambient_mode_mid_animation_cancels_page_indicator() {
        var gestureAvailableCount = 0
        val sdkGestureInputManager = SdkGestureInputManagerMock()
        val displayMonitor = FakeDisplayMonitor()
        val pageIndicatorState = OneHandedGesturePageIndicatorState()
        rule.mainClock.autoAdvance = false
        rule.setContentWithTheme {
            val coroutineScope = rememberCoroutineScope()
            MockSdkGestureInputManager(
                sdkGestureInputManager,
                displayMonitor = displayMonitor,
            ) {
                val gestureConfig =
                    rememberOneHandedGestureConfiguration(action = OneHandedGestureAction.Primary)
                val pagerState = rememberPagerState(pageCount = { 3 })
                HorizontalPagerScaffold(
                    pagerState = pagerState,
                    pageIndicator = {
                        OneHandedGestureHorizontalPageIndicator(
                            gestureConfiguration = gestureConfig,
                            indicatorState = pageIndicatorState,
                            pagerState = pagerState,
                        )
                    },
                ) {
                    HorizontalPager(
                        state = pagerState,
                        modifier =
                            Modifier.oneHandedGesture(
                                gestureConfiguration = gestureConfig,
                                onGestureLabel = "Page",
                                onGestureAvailable = {
                                    gestureAvailableCount++
                                    coroutineScope.launch { pageIndicatorState.showIndicator() }
                                },
                                onGesture = {},
                            ),
                    ) { page ->
                        Text(text = "Page $page")
                    }
                }
            }
        }
        rule.waitForIdle()

        // Advance into page indicator animation and verify it is active
        rule.mainClock.advanceTimeBy(
            OneHandedGestureDefaults.ShowIndicatorDelayMillis +
                INDICATOR_ANIMATION_START_DELAY_MILLIS +
                100
        )
        rule.runOnIdle {
            assertEquals(true, pageIndicatorState.active)
            assertTrue(displayMonitor.hasListeners)
        }

        // Enter ambient mode and verify animation is cancelled and state is reset
        rule.runOnUiThread { displayMonitor.setDisplayOn(false) }
        rule.runOnIdle {
            assertEquals(false, pageIndicatorState.active)
            assertEquals(0f, pageIndicatorState.scaleAnimatable.value)
            assertEquals(0, sdkGestureInputManager.notifyIndicatorShownCount)
            assertFalse(displayMonitor.hasListeners)
        }

        // Advance clock while in ambient mode and verify indicator does not restart
        rule.mainClock.advanceTimeBy(GESTURE_AVAILABLE_DELAY)
        rule.runOnIdle {
            assertEquals(false, pageIndicatorState.active)
            assertEquals(0, sdkGestureInputManager.notifyIndicatorShownCount)
            assertEquals(1, gestureAvailableCount)
        }

        // Exit ambient mode and verify cancelled indicator is not replayed or reported
        rule.runOnUiThread { displayMonitor.setDisplayOn(true) }
        rule.mainClock.advanceTimeBy(GESTURE_AVAILABLE_DELAY)
        rule.runOnIdle {
            assertEquals(1, gestureAvailableCount)
            assertEquals(0, sdkGestureInputManager.notifyIndicatorShownCount)
        }
    }

    /**
     * Verifies that showIndicator doesn't animate the indicator while the device is in ambient
     * mode.
     */
    @Test
    fun show_indicator_in_ambient_mode_does_nothing() {
        val sdkGestureInputManager = SdkGestureInputManagerMock()
        val displayMonitor = FakeDisplayMonitor(initiallyOn = false)
        val indicatorState = OneHandedGestureClickIndicatorState()
        lateinit var coroutineScope: CoroutineScope
        rule.mainClock.autoAdvance = false
        rule.setContentWithTheme {
            coroutineScope = rememberCoroutineScope()
            MockSdkGestureInputManager(
                sdkGestureInputManager,
                displayMonitor = displayMonitor,
            ) {
                val gestureConfig =
                    rememberOneHandedGestureConfiguration(action = OneHandedGestureAction.Primary)
                OneHandedGestureClickIndicator(gestureConfig, indicatorState) { Text("Label") }
            }
        }
        rule.waitForIdle()

        var showIndicatorReturned = false
        rule.runOnIdle {
            coroutineScope.launch {
                indicatorState.showIndicator()
                showIndicatorReturned = true
            }
        }
        rule.mainClock.advanceTimeBy(INDICATOR_ANIMATION_START_DELAY_MILLIS + 100)

        rule.runOnIdle {
            assertEquals(true, showIndicatorReturned)
            assertEquals(false, indicatorState.active)
            assertEquals(1f, indicatorState.contentAlpha.value)
            assertEquals(0f, indicatorState.scaleAnimatable.value)
            assertEquals(0, sdkGestureInputManager.notifyIndicatorShownCount)
            assertFalse(displayMonitor.hasListeners)
        }
    }

    /**
     * Verifies that an indicator that finishes while the device is in ambient mode is not reported
     * as shown, e.g. if it finishes before the display listener cancels it.
     */
    @Test
    fun notify_indicator_shown_in_ambient_mode_is_not_reported() {
        val sdkGestureInputManager = SdkGestureInputManagerMock()
        val displayMonitor = FakeDisplayMonitor(initiallyOn = false)
        lateinit var gestureManager: OneHandedGestureManager
        lateinit var gestureConfig: OneHandedGestureConfiguration
        rule.setContentWithTheme {
            MockSdkGestureInputManager(
                sdkGestureInputManager,
                displayMonitor = displayMonitor,
            ) {
                gestureManager = LocalOneHandedGestureManager.current
                gestureConfig =
                    rememberOneHandedGestureConfiguration(action = OneHandedGestureAction.Primary)
            }
        }

        rule.runOnIdle { gestureManager.notifyIndicatorShown(gestureConfig) }

        rule.runOnIdle { assertEquals(0, sdkGestureInputManager.notifyIndicatorShownCount) }
    }

    /**
     * Verifies that if the display turns off while registering the display listener, runIndicator
     * does not run the animation block and unregisters its listener.
     */
    @Test
    fun run_indicator_cancels_and_unregisters_when_display_turns_off_during_registration() {
        var blockRan = false
        var unregistered = false
        var displayOn = true
        val displayMonitor =
            object : DisplayMonitor {
                override val isDisplayOn: Boolean
                    get() = displayOn

                override fun registerDisplayOffHandler(handler: () -> Unit): () -> Unit {
                    displayOn = false
                    return { unregistered = true }
                }
            }
        val sdkGestureInputManager = SdkGestureInputManagerMock()
        lateinit var gestureManager: OneHandedGestureManager
        lateinit var coroutineScope: CoroutineScope
        rule.setContentWithTheme {
            coroutineScope = rememberCoroutineScope()
            MockSdkGestureInputManager(
                sdkGestureInputManager,
                displayMonitor = displayMonitor,
            ) {
                gestureManager = LocalOneHandedGestureManager.current
            }
        }

        var returned = false
        rule.runOnIdle {
            coroutineScope.launch {
                gestureManager.runIndicator { blockRan = true }
                returned = true
            }
        }

        rule.runOnIdle {
            assertTrue(returned)
            assertFalse(blockRan)
            assertTrue(unregistered)
        }
    }

    /**
     * Verifies that runIndicator registers a display listener while the animation runs and
     * unregisters it once the animation completes normally.
     */
    @Test
    fun run_indicator_unregisters_listener_after_completion() {
        val displayMonitor = FakeDisplayMonitor()
        val sdkGestureInputManager = SdkGestureInputManagerMock()
        lateinit var gestureManager: OneHandedGestureManager
        lateinit var coroutineScope: CoroutineScope
        rule.setContentWithTheme {
            coroutineScope = rememberCoroutineScope()
            MockSdkGestureInputManager(
                sdkGestureInputManager,
                displayMonitor = displayMonitor,
            ) {
                gestureManager = LocalOneHandedGestureManager.current
            }
        }

        var hadListenersDuringBlock = false
        var completed = false
        rule.runOnIdle {
            coroutineScope.launch {
                gestureManager.runIndicator {
                    hadListenersDuringBlock = displayMonitor.hasListeners
                }
                completed = true
            }
        }

        rule.runOnIdle {
            assertTrue(completed)
            assertTrue(hadListenersDuringBlock)
            assertFalse(displayMonitor.hasListeners)
        }
    }

    /**
     * Verifies that if the coroutine running an indicator is cancelled externally, runIndicator
     * unregisters its display listener.
     */
    @Test
    fun run_indicator_unregisters_listener_when_cancelled() {
        val displayMonitor = FakeDisplayMonitor()
        val sdkGestureInputManager = SdkGestureInputManagerMock()
        lateinit var gestureManager: OneHandedGestureManager
        lateinit var coroutineScope: CoroutineScope
        rule.setContentWithTheme {
            coroutineScope = rememberCoroutineScope()
            MockSdkGestureInputManager(
                sdkGestureInputManager,
                displayMonitor = displayMonitor,
            ) {
                gestureManager = LocalOneHandedGestureManager.current
            }
        }

        // Start indicator coroutine and verify display listener is registered
        lateinit var indicatorJob: Job
        rule.runOnIdle {
            indicatorJob = coroutineScope.launch {
                gestureManager.runIndicator { awaitCancellation() }
            }
        }
        rule.runOnIdle { assertTrue(displayMonitor.hasListeners) }

        // Cancel indicator coroutine and verify display listener is unregistered
        rule.runOnIdle { indicatorJob.cancel() }
        rule.runOnIdle { assertFalse(displayMonitor.hasListeners) }
    }

    @SuppressLint("UnusedBoxWithConstraintsScope")
    @Test
    fun moving_gesture_modifier_with_movable_content_does_not_crash() {
        var gestured = false
        var moveContent by mutableStateOf(false)
        val sdkGestureInputManager = SdkGestureInputManagerMock()
        rule.setContentWithTheme {
            MockSdkGestureInputManager(sdkGestureInputManager) {
                val gesturableContent = remember {
                    movableContentOf {
                        // Subcomposition inside the moved content, so that the gesture node is
                        // updated before it is attached again in its new location.
                        BoxWithConstraints {
                            val gestureConfig =
                                rememberOneHandedGestureConfiguration(
                                    action = OneHandedGestureAction.Primary
                                )
                            Text(
                                "Gesturable",
                                modifier =
                                    Modifier.oneHandedGesture(
                                        gestureConfiguration = gestureConfig,
                                        onGestureLabel = moveContent.toString(),
                                    ) {
                                        gestured = true
                                    },
                            )
                        }
                    }
                }

                // Changing the key moves the content to a new location in the composition.
                key(moveContent) { gesturableContent() }
            }
        }

        // Perform gesture before moving content and verify it triggers
        sdkGestureInputManager.performGesture(SDK_ACTION_PRIMARY)
        rule.runOnIdle {
            assertEquals(true, gestured)
            gestured = false
        }

        // Move content (the gesture node is detached, updated, and attached again) and
        // verify that the gesture is still registered after the move.
        rule.runOnIdle { moveContent = true }
        rule.waitForIdle()
        sdkGestureInputManager.performGesture(SDK_ACTION_PRIMARY)
        rule.runOnIdle { assertEquals(true, gestured) }
    }

    @Test
    fun alert_dialog_confirm_and_dismiss() {
        val sdkGestureInputManager = SdkGestureInputManagerMock(false)
        var confirmButtonClicked = false
        rule.setContentWithTheme {
            val transformationSpec = rememberTransformationSpec()
            MockSdkGestureInputManager(sdkGestureInputManager) {
                AlertDialog(
                    visible = true,
                    onDismissRequest = {},
                    icon = {
                        Icon(
                            Icons.Rounded.AccountCircle,
                            modifier = Modifier.size(32.dp),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    },
                    title = { Text("Title") },
                    transformationSpec = transformationSpec,
                    confirmButton = {
                        AlertDialogDefaults.ConfirmButton(onClick = { confirmButtonClicked = true })
                    },
                ) {
                    item { Text(text = "This is a text which has to be scrolled through") }
                    item { Button(onClick = {}) { Text(text = "Random button") } }
                }
            }
        }

        // Scroll through alert dialog with one-handed gestures until confirm button is gestured
        for (i in 0..10) {
            sdkGestureInputManager.performGesture(SDK_ACTION_PRIMARY)
            rule.waitForIdle()
            if (confirmButtonClicked) {
                break
            }
        }

        assert(confirmButtonClicked)
    }

    @Test
    fun alert_dialog_confirm_button_gesture_disabled() {
        val sdkGestureInputManager = SdkGestureInputManagerMock(false)
        var confirmButtonClicked = false
        rule.setContentWithTheme {
            val transformationSpec = rememberTransformationSpec()
            MockSdkGestureInputManager(sdkGestureInputManager) {
                AlertDialog(
                    visible = true,
                    onDismissRequest = {},
                    icon = {
                        Icon(
                            Icons.Rounded.AccountCircle,
                            modifier = Modifier.size(32.dp),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    },
                    title = { Text("Title") },
                    transformationSpec = transformationSpec,
                    confirmButton = {
                        AlertDialogDefaults.ConfirmButton(
                            onClick = { confirmButtonClicked = true },
                            gestureEnabled = false,
                            gestureVisibilityThreshold = 0f,
                        )
                    },
                ) {
                    item { Text(text = "This is a text which has to be scrolled through") }
                    item { Button(onClick = {}) { Text(text = "Random button") } }
                }
            }
        }

        // Scroll through alert dialog with one-handed gestures; with gestureEnabled = false,
        // gestureVisibilityThreshold is ignored and the confirm button gesture should never
        // trigger.
        for (i in 0..10) {
            sdkGestureInputManager.performGesture(SDK_ACTION_PRIMARY)
            rule.waitForIdle()
        }

        rule.runOnIdle { assertEquals(false, confirmButtonClicked) }
    }

    @Test
    fun alert_dialog_confirm_button_gesture_visibility_threshold() {
        val sdkGestureInputManager = SdkGestureInputManagerMock(false)
        var confirmButtonClicked = false
        var offsetX by mutableStateOf(0.dp)
        var gestureEnabled by mutableStateOf(false)
        var gestureVisibilityThreshold by mutableFloatStateOf(0f)
        rule.setContentWithTheme {
            MockSdkGestureInputManager(sdkGestureInputManager) {
                Box(
                    modifier = Modifier.fillMaxSize().offset { IntOffset(offsetX.roundToPx(), 0) },
                    contentAlignment = Alignment.CenterStart,
                ) {
                    AlertDialogDefaults.ConfirmButton(
                        onClick = { confirmButtonClicked = true },
                        gestureEnabled = gestureEnabled,
                        gestureVisibilityThreshold = gestureVisibilityThreshold,
                    )
                }
            }
        }

        // When gestureEnabled = false, the gesture is disabled even when fully visible
        // with gestureVisibilityThreshold = 0f.
        sdkGestureInputManager.performGesture(SDK_ACTION_PRIMARY)
        rule.runOnIdle { assertEquals(false, confirmButtonClicked) }

        // With gestureEnabled = true and gestureVisibilityThreshold = 0f, the gesture
        // activates even when only a small fraction (~5%) of the button is visible.
        gestureEnabled = true
        offsetX = (-60).dp
        rule.waitForIdle()
        sdkGestureInputManager.performGesture(SDK_ACTION_PRIMARY)
        rule.runOnIdle {
            assertEquals(true, confirmButtonClicked)
            confirmButtonClicked = false
        }

        // Shifting the 63.dp-wide ConfirmButton completely offscreen (-64.dp, 0% visible)
        // deactivates the gesture even when gestureVisibilityThreshold = 0f.
        offsetX = (-64).dp
        rule.waitForIdle()
        sdkGestureInputManager.performGesture(SDK_ACTION_PRIMARY)
        rule.runOnIdle { assertEquals(false, confirmButtonClicked) }

        // Shift the 63.dp-wide ConfirmButton left by 21.dp across the left window edge
        // (x = 0) so two-thirds (~67%) of the button remains inside the window. With
        // threshold = 0.9f, the gesture is not active.
        offsetX = (-21).dp
        gestureVisibilityThreshold = 0.9f
        rule.waitForIdle()
        sdkGestureInputManager.performGesture(SDK_ACTION_PRIMARY)
        rule.runOnIdle { assertEquals(false, confirmButtonClicked) }

        // Lowering gestureVisibilityThreshold to 0.5f at the same -21.dp offset activates
        // the gesture.
        gestureVisibilityThreshold = 0.5f
        rule.waitForIdle()
        sdkGestureInputManager.performGesture(SDK_ACTION_PRIMARY)
        rule.runOnIdle {
            assertEquals(true, confirmButtonClicked)
            confirmButtonClicked = false
        }

        // Shifting the button further left to -42.dp (~33% visible) deactivates the
        // gesture for a 0.5f threshold.
        offsetX = (-42).dp
        rule.waitForIdle()
        sdkGestureInputManager.performGesture(SDK_ACTION_PRIMARY)
        rule.runOnIdle { assertEquals(false, confirmButtonClicked) }

        // Returning the button to full visibility (offsetX = 0.dp) with threshold = 0.9f
        // activates the gesture.
        offsetX = 0.dp
        gestureVisibilityThreshold = 0.9f
        rule.waitForIdle()
        sdkGestureInputManager.performGesture(SDK_ACTION_PRIMARY)
        rule.runOnIdle { assertEquals(true, confirmButtonClicked) }
    }

    @Test
    fun alert_dialog_edge_button_without_gesture_does_not_click() {
        val sdkGestureInputManager = SdkGestureInputManagerMock(false)
        var edgeButtonClicked = false
        rule.setContentWithTheme {
            MockSdkGestureInputManager(sdkGestureInputManager) {
                AlertDialog(
                    visible = true,
                    onDismissRequest = {},
                    title = {},
                    edgeButton = {
                        AlertDialogDefaults.EdgeButton(onClick = { edgeButtonClicked = true })
                    },
                )
            }
        }

        sdkGestureInputManager.performGesture(SDK_ACTION_PRIMARY)

        rule.runOnIdle { assertEquals(false, edgeButtonClicked) }
    }

    @Test
    fun alert_dialog_edge_button_with_gesture(@TestParameter useTransformingLazyColumn: Boolean) {
        val sdkGestureInputManager = SdkGestureInputManagerMock(false)
        var edgeButtonClicked = false
        rule.setContentWithTheme {
            MockSdkGestureInputManager(sdkGestureInputManager) {
                if (useTransformingLazyColumn) {
                    AlertDialog(
                        visible = true,
                        onDismissRequest = {},
                        title = {},
                        transformationSpec = rememberTransformationSpec(),
                        edgeButton = {
                            AlertDialogDefaults.EdgeButton(
                                onClick = { edgeButtonClicked = true },
                                gestureEnabled = true,
                                gestureVisibilityThreshold = 1f,
                            )
                        },
                    )
                } else {
                    AlertDialog(
                        visible = true,
                        onDismissRequest = {},
                        title = {},
                        edgeButton = {
                            AlertDialogDefaults.EdgeButton(
                                onClick = { edgeButtonClicked = true },
                                gestureEnabled = true,
                                gestureVisibilityThreshold = 1f,
                            )
                        },
                    )
                }
            }
        }

        sdkGestureInputManager.performGesture(SDK_ACTION_PRIMARY)

        rule.runOnIdle { assertEquals(true, edgeButtonClicked) }
    }

    @Test
    fun alert_dialog_content_groups_edge_button(
        @TestParameter enabled: Boolean,
        @TestParameter useTransformingLazyColumn: Boolean,
    ) {
        val sdkGestureInputManager = SdkGestureInputManagerMock(false)
        var edgeButtonClicked = false
        rule.setContentWithTheme {
            ScreenConfiguration(SCREEN_SIZE_SMALL) {
                CompositionLocalProvider(LocalOneHandedGestureEnabled provides enabled) {
                    MockSdkGestureInputManager(sdkGestureInputManager) {
                        if (useTransformingLazyColumn) {
                            val transformationSpec = rememberTransformationSpec()
                            AlertDialog(
                                visible = true,
                                onDismissRequest = {},
                                modifier = Modifier.size(SCREEN_SIZE_SMALL.dp),
                                title = { Text("Title") },
                                transformationSpec = transformationSpec,
                                edgeButton = {
                                    AlertDialogDefaults.EdgeButton(
                                        onClick = { edgeButtonClicked = true },
                                        gestureEnabled = true,
                                        gestureVisibilityThreshold = 0.9f,
                                        onGestureLabel = "share once",
                                    ) {
                                        Text("Share once")
                                    }
                                },
                            ) {
                                item {
                                    SwitchButton(
                                        modifier =
                                            Modifier.fillMaxWidth()
                                                .transformedHeight(this, transformationSpec),
                                        checked = true,
                                        onCheckedChange = {},
                                        label = { Text("Weather") },
                                        transformation = SurfaceTransformation(transformationSpec),
                                    )
                                }
                                item {
                                    SwitchButton(
                                        modifier =
                                            Modifier.fillMaxWidth()
                                                .transformedHeight(this, transformationSpec),
                                        checked = true,
                                        onCheckedChange = {},
                                        label = { Text("Calendar") },
                                        transformation = SurfaceTransformation(transformationSpec),
                                    )
                                }
                                item { AlertDialogDefaults.GroupSeparator() }
                                item {
                                    FilledTonalButton(
                                        modifier =
                                            Modifier.fillMaxWidth()
                                                .transformedHeight(this, transformationSpec),
                                        onClick = {},
                                        label = {
                                            Text(
                                                modifier = Modifier.fillMaxWidth(),
                                                text = "Never share",
                                            )
                                        },
                                        transformation = SurfaceTransformation(transformationSpec),
                                    )
                                }
                                item {
                                    FilledTonalButton(
                                        modifier =
                                            Modifier.fillMaxWidth()
                                                .transformedHeight(this, transformationSpec),
                                        onClick = {},
                                        label = {
                                            Text(
                                                modifier = Modifier.fillMaxWidth(),
                                                text = "Share always",
                                            )
                                        },
                                        transformation = SurfaceTransformation(transformationSpec),
                                    )
                                }
                            }
                        } else {
                            AlertDialog(
                                visible = true,
                                onDismissRequest = {},
                                modifier = Modifier.size(SCREEN_SIZE_SMALL.dp),
                                title = { Text("Title") },
                                edgeButton = {
                                    AlertDialogDefaults.EdgeButton(
                                        onClick = { edgeButtonClicked = true },
                                        gestureEnabled = true,
                                        gestureVisibilityThreshold = 0.9f,
                                        onGestureLabel = "share once",
                                    ) {
                                        Text("Share once")
                                    }
                                },
                            ) {
                                item {
                                    SwitchButton(
                                        modifier = Modifier.fillMaxWidth(),
                                        checked = true,
                                        onCheckedChange = {},
                                        label = { Text("Weather") },
                                    )
                                }
                                item {
                                    SwitchButton(
                                        modifier = Modifier.fillMaxWidth(),
                                        checked = true,
                                        onCheckedChange = {},
                                        label = { Text("Calendar") },
                                    )
                                }
                                item { AlertDialogDefaults.GroupSeparator() }
                                item {
                                    FilledTonalButton(
                                        modifier = Modifier.fillMaxWidth(),
                                        onClick = {},
                                        label = {
                                            Text(
                                                modifier = Modifier.fillMaxWidth(),
                                                text = "Never share",
                                            )
                                        },
                                    )
                                }
                                item {
                                    FilledTonalButton(
                                        modifier = Modifier.fillMaxWidth(),
                                        onClick = {},
                                        label = {
                                            Text(
                                                modifier = Modifier.fillMaxWidth(),
                                                text = "Share always",
                                            )
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // First gesture should scroll down while EdgeButton is hidden, not click
        // EdgeButton.
        sdkGestureInputManager.performGesture(SDK_ACTION_PRIMARY)
        rule.runOnIdle { assertEquals(false, edgeButtonClicked) }

        // Continue scrolling through alert dialog with one-handed gestures until edge
        // button is gestured.
        for (i in 1..10) {
            sdkGestureInputManager.performGesture(SDK_ACTION_PRIMARY)
            rule.waitForIdle()
            if (edgeButtonClicked) {
                break
            }
        }
        rule.runOnIdle { assertEquals(enabled, edgeButtonClicked) }
    }

    @Test
    fun alert_dialog_edge_button_gesture_visibility_threshold() {
        val sdkGestureInputManager = SdkGestureInputManagerMock(false)
        var edgeButtonClicked = false
        var buttonHeight by mutableStateOf(16.dp)
        var gestureEnabled by mutableStateOf(false)
        var gestureVisibilityThreshold by mutableFloatStateOf(0f)
        rule.setContentWithTheme {
            MockSdkGestureInputManager(sdkGestureInputManager) {
                Box(modifier = Modifier.height(buttonHeight)) {
                    AlertDialogDefaults.EdgeButton(
                        onClick = { edgeButtonClicked = true },
                        gestureEnabled = gestureEnabled,
                        gestureVisibilityThreshold = gestureVisibilityThreshold,
                    )
                }
            }
        }

        // gestureEnabled = false disables the gesture and ignores
        // gestureVisibilityThreshold even at non-zero height.
        sdkGestureInputManager.performGesture(SDK_ACTION_PRIMARY)
        rule.runOnIdle { assertEquals(false, edgeButtonClicked) }

        // With gestureEnabled = true and gestureVisibilityThreshold = 0f, zero inner
        // button height does not activate the gesture. Computed in px to match
        // AlertDialogDefaults.EdgeButton's onSizeChanged padding rounding on fractional densities.
        gestureEnabled = true
        buttonHeight = with(rule.density) { (EdgeButtonVerticalPadding.roundToPx() * 2).toDp() }
        rule.waitForIdle()
        sdkGestureInputManager.performGesture(SDK_ACTION_PRIMARY)
        rule.runOnIdle { assertEquals(false, edgeButtonClicked) }

        // With gestureEnabled = true and gestureVisibilityThreshold = 0f, any non-zero
        // inner button height activates the gesture.
        buttonHeight = 16.dp
        rule.waitForIdle()
        sdkGestureInputManager.performGesture(SDK_ACTION_PRIMARY)
        rule.runOnIdle {
            assertEquals(true, edgeButtonClicked)
            edgeButtonClicked = false
        }

        // At 16.dp total height (10.dp inner button height after 6.dp vertical padding,
        // ~14.3% of EdgeButtonSize.Medium's 70.dp maximumHeight),
        // gestureVisibilityThreshold = 0.1f activates the gesture.
        gestureVisibilityThreshold = 0.1f
        rule.waitForIdle()
        sdkGestureInputManager.performGesture(SDK_ACTION_PRIMARY)
        rule.runOnIdle {
            assertEquals(true, edgeButtonClicked)
            edgeButtonClicked = false
        }

        // At 50% of EdgeButtonSize.Medium's 70.dp maximumHeight (plus vertical padding),
        // gestureVisibilityThreshold = 0.5f does not activate the gesture (must exceed threshold).
        // Computed in px to match AlertDialogDefaults.EdgeButton's onSizeChanged check
        // (size.height - EdgeButtonVerticalPadding.roundToPx() * 2 vs maximumHeight.roundToPx()),
        // so rounding maximumHeight and padding separately can't push the inner height above 50%.
        // The integer division rounds down, so on odd-px densities this is just under 50%.
        buttonHeight =
            with(rule.density) {
                (EdgeButtonSize.Medium.maximumHeight.roundToPx() / 2 +
                        EdgeButtonVerticalPadding.roundToPx() * 2)
                    .toDp()
            }
        gestureVisibilityThreshold = 0.5f
        rule.waitForIdle()
        sdkGestureInputManager.performGesture(SDK_ACTION_PRIMARY)
        rule.runOnIdle { assertEquals(false, edgeButtonClicked) }

        // Lowering gestureVisibilityThreshold to 0.4f at the same 50% inner height
        // activates the gesture (exceeds threshold).
        gestureVisibilityThreshold = 0.4f
        rule.waitForIdle()
        sdkGestureInputManager.performGesture(SDK_ACTION_PRIMARY)
        rule.runOnIdle {
            assertEquals(true, edgeButtonClicked)
            edgeButtonClicked = false
        }

        // Raising gestureVisibilityThreshold to 1.0f at 50% inner height deactivates the
        // gesture.
        gestureVisibilityThreshold = 1.0f
        rule.waitForIdle()
        sdkGestureInputManager.performGesture(SDK_ACTION_PRIMARY)
        rule.runOnIdle { assertEquals(false, edgeButtonClicked) }

        // At full height, gestureVisibilityThreshold = 1.0f activates the gesture.
        // Computed in px so rounding maximumHeight and padding separately (e.g. at 1.5x density)
        // cannot leave visibleButtonHeight 1px short of fullButtonHeightPx.
        buttonHeight =
            with(rule.density) {
                (EdgeButtonSize.Medium.maximumHeight.roundToPx() +
                        EdgeButtonVerticalPadding.roundToPx() * 2)
                    .toDp()
            }
        rule.waitForIdle()
        sdkGestureInputManager.performGesture(SDK_ACTION_PRIMARY)
        rule.runOnIdle {
            assertEquals(true, edgeButtonClicked)
            edgeButtonClicked = false
        }

        // Even at full height with gestureVisibilityThreshold = 0f, setting
        // gestureEnabled = false disables the gesture.
        gestureVisibilityThreshold = 0f
        gestureEnabled = false
        rule.waitForIdle()
        sdkGestureInputManager.performGesture(SDK_ACTION_PRIMARY)
        rule.runOnIdle { assertEquals(false, edgeButtonClicked) }
    }

    @Test
    fun alert_dialog_defaults_confirm_gesture_label() {
        var label: String? = null

        rule.setContentWithTheme { label = AlertDialogDefaults.confirmGestureLabel }

        val context = ApplicationProvider.getApplicationContext<Context>()
        val expectedLabel =
            context.getString(
                R.string.one_handed_gesture_alert_dialog_primary_action_confirm_accessibility_text
            )
        rule.runOnIdle { assertEquals(expectedLabel, label) }
    }

    @Test(expected = IllegalArgumentException::class)
    fun alert_dialog_edge_button_invalid_gesture_visibility_threshold_throws() {
        rule.setContentWithTheme {
            AlertDialogDefaults.EdgeButton(
                onClick = {},
                gestureEnabled = true,
                gestureVisibilityThreshold = 1.5f,
            )
        }
    }

    @Test(expected = IllegalArgumentException::class)
    fun alert_dialog_confirm_button_invalid_gesture_visibility_threshold_throws() {
        rule.setContentWithTheme {
            AlertDialogDefaults.ConfirmButton(
                onClick = {},
                gestureEnabled = true,
                gestureVisibilityThreshold = -0.1f,
            )
        }
    }

    @Test
    fun alert_dialog_edge_button_accessibility_label() {
        val sdkGestureInputManager = SdkGestureInputManagerMock()
        var useDefaultLabel by mutableStateOf(true)
        var customLabel by mutableStateOf<String?>("share once")
        var gestureEnabled by mutableStateOf(true)
        rule.setContentWithTheme {
            MockSdkGestureInputManager(sdkGestureInputManager) {
                AlertDialog(
                    visible = true,
                    onDismissRequest = {},
                    title = {},
                    edgeButton = {
                        if (useDefaultLabel) {
                            AlertDialogDefaults.EdgeButton(
                                onClick = {},
                                gestureEnabled = gestureEnabled,
                                gestureVisibilityThreshold = 1f,
                            )
                        } else {
                            AlertDialogDefaults.EdgeButton(
                                onClick = {},
                                gestureEnabled = gestureEnabled,
                                gestureVisibilityThreshold = 1f,
                                onGestureLabel = customLabel,
                            )
                        }
                    },
                )
            }
        }

        // Verify default accessibility announcement exists.
        rule.mainClock.advanceTimeBy(GESTURE_AVAILABLE_DELAY)
        rule.waitForIdle()
        val context = ApplicationProvider.getApplicationContext<Context>()
        val defaultConfirmLabel =
            context.getString(
                R.string.one_handed_gesture_alert_dialog_primary_action_confirm_accessibility_text
            )
        val defaultExpectedText =
            context.getString(
                R.string.one_handed_gesture_primary_action_accessibility_text,
                defaultConfirmLabel,
            )
        onView(withContentDescription(defaultExpectedText)).checkExists()

        // Update to custom onGestureLabel and verify updated accessibility announcement.
        useDefaultLabel = false
        rule.mainClock.advanceTimeBy(GESTURE_AVAILABLE_DELAY)
        rule.waitForIdle()
        val customExpectedText =
            context.getString(
                R.string.one_handed_gesture_primary_action_accessibility_text,
                "share once",
            )
        onView(withContentDescription(customExpectedText)).checkExists()

        // Passing onGestureLabel = null suppresses the accessibility indicator view.
        customLabel = null
        rule.mainClock.advanceTimeBy(GESTURE_AVAILABLE_DELAY)
        rule.waitForIdle()
        onView(withContentDescription(customExpectedText)).checkDoesNotExist()
        onView(withContentDescription(defaultExpectedText)).checkDoesNotExist()

        // Disabling the gesture with gestureEnabled = false also suppresses the
        // accessibility indicator view even when using the default label.
        useDefaultLabel = true
        gestureEnabled = false
        rule.mainClock.advanceTimeBy(GESTURE_AVAILABLE_DELAY)
        rule.waitForIdle()
        onView(withContentDescription(defaultExpectedText)).checkDoesNotExist()
    }

    @Test
    fun alert_dialog_confirm_button_accessibility_label() {
        val sdkGestureInputManager = SdkGestureInputManagerMock()
        var useDefaultLabel by mutableStateOf(true)
        var customLabel by mutableStateOf<String?>("approve")
        var gestureEnabled by mutableStateOf(true)
        rule.setContentWithTheme {
            MockSdkGestureInputManager(sdkGestureInputManager) {
                AlertDialog(
                    visible = true,
                    onDismissRequest = {},
                    title = {},
                    confirmButton = {
                        if (useDefaultLabel) {
                            AlertDialogDefaults.ConfirmButton(
                                onClick = {},
                                gestureEnabled = gestureEnabled,
                                gestureVisibilityThreshold = 0.9f,
                            )
                        } else {
                            AlertDialogDefaults.ConfirmButton(
                                onClick = {},
                                gestureEnabled = gestureEnabled,
                                gestureVisibilityThreshold = 0.9f,
                                onGestureLabel = customLabel,
                            )
                        }
                    },
                )
            }
        }

        // Verify default accessibility announcement exists.
        rule.mainClock.advanceTimeBy(GESTURE_AVAILABLE_DELAY)
        rule.waitForIdle()
        val context = ApplicationProvider.getApplicationContext<Context>()
        val defaultConfirmLabel =
            context.getString(
                R.string.one_handed_gesture_alert_dialog_primary_action_confirm_accessibility_text
            )
        val defaultExpectedText =
            context.getString(
                R.string.one_handed_gesture_primary_action_accessibility_text,
                defaultConfirmLabel,
            )
        onView(withContentDescription(defaultExpectedText)).checkExists()

        // Update to custom onGestureLabel and verify updated accessibility announcement.
        useDefaultLabel = false
        rule.mainClock.advanceTimeBy(GESTURE_AVAILABLE_DELAY)
        rule.waitForIdle()
        val customExpectedText =
            context.getString(
                R.string.one_handed_gesture_primary_action_accessibility_text,
                "approve",
            )
        onView(withContentDescription(customExpectedText)).checkExists()

        // Passing onGestureLabel = null suppresses the accessibility indicator view.
        customLabel = null
        rule.mainClock.advanceTimeBy(GESTURE_AVAILABLE_DELAY)
        rule.waitForIdle()
        onView(withContentDescription(customExpectedText)).checkDoesNotExist()
        onView(withContentDescription(defaultExpectedText)).checkDoesNotExist()

        // Disabling the gesture with gestureEnabled = false also suppresses the
        // accessibility indicator view.
        useDefaultLabel = true
        gestureEnabled = false
        rule.mainClock.advanceTimeBy(GESTURE_AVAILABLE_DELAY)
        rule.waitForIdle()
        onView(withContentDescription(defaultExpectedText)).checkDoesNotExist()
    }

    @Test
    fun alert_dialog_edge_button_click_indicator_shown() {
        val sdkGestureInputManager = SdkGestureInputManagerMock(showIndicator = true)
        rule.setContentWithTheme {
            MockSdkGestureInputManager(sdkGestureInputManager) {
                AlertDialog(
                    visible = true,
                    onDismissRequest = {},
                    title = {},
                    edgeButton = {
                        AlertDialogDefaults.EdgeButton(
                            onClick = {},
                            gestureEnabled = true,
                            gestureVisibilityThreshold = 1f,
                        )
                    },
                )
            }
        }

        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(GESTURE_AVAILABLE_DELAY)
        rule.waitForIdle()

        rule.runOnIdle {
            assertEquals(SDK_ACTION_PRIMARY, sdkGestureInputManager.lastNotifiedSdkGestureAction)
            assertNotNull(sdkGestureInputManager.lastNotifiedGestureId)
        }
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun alert_dialog_edge_button_click_indicator_uses_content_color() {
        val sdkGestureInputManager = SdkGestureInputManagerMock(showIndicator = true)
        val expectedContentColor = Color.Yellow
        rule.mainClock.autoAdvance = false
        rule.setContentWithTheme {
            MockSdkGestureInputManager(sdkGestureInputManager) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
                    AlertDialogDefaults.EdgeButton(
                        onClick = {},
                        gestureEnabled = true,
                        gestureVisibilityThreshold = 1f,
                        modifier = Modifier.testTag(TEST_TAG),
                        colors = ButtonDefaults.buttonColors(contentColor = expectedContentColor),
                        content = {
                            Spacer(Modifier.size(OneHandedGestureIndicatorSize.Medium.size))
                        },
                    )
                }
            }
        }
        rule.waitForIdle()

        // Before ShowIndicatorDelayMillis elapses, expectedContentColor is not yet
        // rendered since the button content is an empty Spacer.
        rule
            .onNodeWithTag(TEST_TAG)
            .captureToImage()
            .assertDoesNotContainColor(expectedContentColor)

        // Advance past ShowIndicatorDelayMillis to trigger showIndicator(), then advance
        // past the fade-in delay so the gesture indicator renders using LocalContentColor.
        rule.mainClock.advanceTimeBy(OneHandedGestureDefaults.ShowIndicatorDelayMillis)
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(INDICATOR_ANIMATION_START_DELAY_MILLIS)
        rule.onNodeWithTag(TEST_TAG).captureToImage().assertContainsColor(expectedContentColor)
    }

    @Test
    fun test_slc_scroll_down(
        @TestParameter anchor: TestParamScalingLazyListAnchorType,
        @TestParameter wrap: Boolean,
    ) {
        val sdkGestureInputManager = SdkGestureInputManagerMock(false)
        val listState = ScalingLazyListState()
        val gestureConfig =
            OneHandedGestureConfiguration(
                action = OneHandedGestureAction.Primary,
                gestureId = "GestureId",
            )
        rule.setContentWithTheme {
            ScreenConfiguration(SCREEN_SIZE_SMALL) {
                MockSdkGestureInputManager(sdkGestureInputManager) {
                    ScalingLazyColumn(
                        state = listState,
                        modifier =
                            Modifier.background(Color.Black)
                                .fillMaxSize()
                                .oneHandedGesture(
                                    gestureConfiguration = gestureConfig,
                                    onGestureLabel = "scroll",
                                    onGesture = {
                                        OneHandedGestureDefaults.scrollDown(listState, wrap)
                                    },
                                ),
                        anchorType = anchor.type,
                    ) {
                        items(10) { Text("Item $it") }
                    }
                }
            }
        }

        // scrollDown() scrolls 50% of the screen, making centerItemIndex to move 1 -> 5 -> 9
        val expectedWrapIndex = listOf(1, 5, 9)
        val expectedNoWrapIndex = listOf(1, 5, 9, 9, 9, 9, 9, 9, 9, 9)
        val expectedIndex = if (wrap) expectedWrapIndex else expectedNoWrapIndex
        repeat(10) { iteration ->
            rule.runOnIdle {
                assertEquals(
                    expectedIndex[iteration % expectedIndex.size],
                    listState.centerItemIndex,
                )
                sdkGestureInputManager.performGesture(SDK_ACTION_PRIMARY)
            }
        }
    }

    @Test
    fun test_slc_scroll_next_item(
        @TestParameter anchor: TestParamScalingLazyListAnchorType,
        @TestParameter wrap: Boolean,
    ) {
        val sdkGestureInputManager = SdkGestureInputManagerMock(false)
        val listState = ScalingLazyListState()
        val numberOfItems = 10
        val gestureConfig =
            OneHandedGestureConfiguration(
                action = OneHandedGestureAction.Primary,
                gestureId = "GestureId",
            )
        rule.setContentWithTheme {
            ScreenConfiguration(SCREEN_SIZE_SMALL) {
                MockSdkGestureInputManager(sdkGestureInputManager) {
                    ScalingLazyColumn(
                        state = listState,
                        modifier =
                            Modifier.background(Color.Black)
                                .fillMaxSize()
                                .oneHandedGesture(
                                    gestureConfiguration = gestureConfig,
                                    onGestureLabel = "scroll",
                                    onGesture = {
                                        OneHandedGestureDefaults.scrollDownToNextItem(
                                            listState,
                                            wrap,
                                        )
                                    },
                                ),
                        anchorType = anchor.type,
                    ) {
                        items(numberOfItems) { Text("Item $it") }
                    }
                }
            }
        }

        var expectedIndex = 1
        repeat(numberOfItems * 2) {
            rule.runOnIdle {
                assertEquals(expectedIndex, listState.centerItemIndex)
                sdkGestureInputManager.performGesture(SDK_ACTION_PRIMARY)
                if (expectedIndex == numberOfItems - 1) {
                    if (wrap) expectedIndex = 1
                } else {
                    expectedIndex++
                }
            }
        }
    }

    @Test
    fun test_tlc_scroll_down(@TestParameter wrap: Boolean) {
        val sdkGestureInputManager = SdkGestureInputManagerMock(false)
        val listState = TransformingLazyColumnState()
        val gestureConfig =
            OneHandedGestureConfiguration(
                action = OneHandedGestureAction.Primary,
                gestureId = "GestureId",
            )
        rule.setContentWithTheme {
            ScreenConfiguration(SCREEN_SIZE_SMALL) {
                MockSdkGestureInputManager(sdkGestureInputManager) {
                    TransformingLazyColumn(
                        state = listState,
                        modifier =
                            Modifier.background(Color.Black)
                                .fillMaxSize()
                                .oneHandedGesture(
                                    gestureConfiguration = gestureConfig,
                                    onGestureLabel = "scroll",
                                    onGesture = {
                                        OneHandedGestureDefaults.scrollDown(listState, wrap)
                                    },
                                ),
                    ) {
                        items(20) { Text("Item $it") }
                    }
                }
            }
        }

        // scrollDown() scrolls 50% of the screen, making centerItemIndex to move 4 -> 8 -> 12 -> 15
        val expectedWrapIndex = listOf(4, 8, 12, 15)
        val expectedNoWrapIndex = listOf(4, 8, 12, 15, 15, 15, 15, 15, 15, 15)
        val expectedIndex = if (wrap) expectedWrapIndex else expectedNoWrapIndex
        repeat(10) { iteration ->
            rule.runOnIdle {
                assertEquals(
                    expectedIndex[iteration % expectedIndex.size],
                    listState.anchorItemIndex,
                )
                sdkGestureInputManager.performGesture(SDK_ACTION_PRIMARY)
            }
        }
    }

    @Test
    fun test_slc_scroll_down_with_scroll_fraction() {
        val sdkGestureInputManager = SdkGestureInputManagerMock(false)
        val listState = ScalingLazyListState()
        val gestureConfig =
            OneHandedGestureConfiguration(
                action = OneHandedGestureAction.Primary,
                gestureId = "GestureId",
            )
        val scrollFraction = 0.25f
        rule.setContentWithTheme {
            ScreenConfiguration(SCREEN_SIZE_SMALL) {
                MockSdkGestureInputManager(sdkGestureInputManager) {
                    ScalingLazyColumn(
                        state = listState,
                        modifier =
                            Modifier.background(Color.Black)
                                .fillMaxSize()
                                .oneHandedGesture(
                                    gestureConfiguration = gestureConfig,
                                    onGestureLabel = "scroll",
                                    onGesture = {
                                        OneHandedGestureDefaults.scrollDown(
                                            listState,
                                            scrollFraction = scrollFraction,
                                        )
                                    },
                                ),
                    ) {
                        items(20) { Text("Item $it") }
                    }
                }
            }
        }

        var trackedItemIndex = 0
        var offsetBefore = 0
        var expectedScroll = 0f
        rule.runOnIdle {
            val trackedItem =
                listState.layoutInfo.visibleItemsInfo.first { it.unadjustedOffset >= 0 }
            trackedItemIndex = trackedItem.index
            offsetBefore = trackedItem.unadjustedOffset
            expectedScroll = listState.layoutInfo.viewportSize.height * scrollFraction
            sdkGestureInputManager.performGesture(SDK_ACTION_PRIMARY)
        }

        rule.runOnIdle {
            val trackedItem =
                assertNotNull(
                    listState.layoutInfo.visibleItemsInfo.firstOrNull {
                        it.index == trackedItemIndex
                    },
                    "Item $trackedItemIndex is no longer visible after scrolling",
                )
            assertThat((offsetBefore - trackedItem.unadjustedOffset).toFloat())
                .isWithin(1f)
                .of(expectedScroll)
        }
    }

    @Test
    fun test_tlc_scroll_down_with_scroll_fraction() {
        val sdkGestureInputManager = SdkGestureInputManagerMock(false)
        val listState = TransformingLazyColumnState()
        val gestureConfig =
            OneHandedGestureConfiguration(
                action = OneHandedGestureAction.Primary,
                gestureId = "GestureId",
            )
        val scrollFraction = 0.25f
        rule.setContentWithTheme {
            ScreenConfiguration(SCREEN_SIZE_SMALL) {
                MockSdkGestureInputManager(sdkGestureInputManager) {
                    TransformingLazyColumn(
                        state = listState,
                        modifier =
                            Modifier.background(Color.Black)
                                .fillMaxSize()
                                .oneHandedGesture(
                                    gestureConfiguration = gestureConfig,
                                    onGestureLabel = "scroll",
                                    onGesture = {
                                        OneHandedGestureDefaults.scrollDown(
                                            listState,
                                            scrollFraction = scrollFraction,
                                        )
                                    },
                                ),
                    ) {
                        items(20) { Text("Item $it") }
                    }
                }
            }
        }

        var trackedItemIndex = 0
        var offsetBefore = 0
        var expectedScroll = 0f
        rule.runOnIdle {
            val viewportHeight = listState.layoutInfo.viewportSize.height
            val trackedItem =
                listState.layoutInfo.visibleItems.first { it.offset >= viewportHeight / 2 }
            trackedItemIndex = trackedItem.index
            offsetBefore = trackedItem.offset
            expectedScroll = viewportHeight * scrollFraction
            sdkGestureInputManager.performGesture(SDK_ACTION_PRIMARY)
        }

        rule.runOnIdle {
            val trackedItem =
                assertNotNull(
                    listState.layoutInfo.visibleItems.firstOrNull {
                        it.index == trackedItemIndex
                    },
                    "Item $trackedItemIndex is no longer visible after scrolling",
                )
            assertThat((offsetBefore - trackedItem.offset).toFloat())
                .isWithin(1f)
                .of(expectedScroll)
        }
    }

    @Test
    fun test_tlc_scroll_next_item(@TestParameter wrap: Boolean) {
        val sdkGestureInputManager = SdkGestureInputManagerMock(false)
        val listState = TransformingLazyColumnState()
        val numberOfItems = 15
        val gestureConfig =
            OneHandedGestureConfiguration(
                action = OneHandedGestureAction.Primary,
                gestureId = "GestureId",
            )
        rule.setContentWithTheme {
            ScreenConfiguration(SCREEN_SIZE_SMALL) {
                MockSdkGestureInputManager(sdkGestureInputManager) {
                    TransformingLazyColumn(
                        state = listState,
                        modifier =
                            Modifier.background(Color.Black)
                                .fillMaxSize()
                                .oneHandedGesture(
                                    gestureConfiguration = gestureConfig,
                                    onGestureLabel = "scroll",
                                    onGesture = {
                                        OneHandedGestureDefaults.scrollDownToNextItem(
                                            listState,
                                            wrap,
                                        )
                                    },
                                ),
                    ) {
                        items(numberOfItems) { Text("Item $it") }
                    }
                }
            }
        }

        // On screen load, item 4 is the anchor item. At the top of the list, the gesture always
        // moves to the next item, even if the anchor item is not aligned with the viewport center.
        val initialAnchorIndex = 4
        var expectedIndex = initialAnchorIndex
        repeat(numberOfItems * 2) {
            rule.waitForIdle()
            assertEquals(expectedIndex, listState.anchorItemIndex)
            sdkGestureInputManager.performGesture(SDK_ACTION_PRIMARY)
            if (expectedIndex == numberOfItems - 5 /* last 4 items can't be scrolled */) {
                if (wrap) {
                    expectedIndex = initialAnchorIndex

                    // TLC has 4 items remaining below the viewport center that cannot be scrolled
                    // into focus

                    // Step 1: Scroll a few pixels to ensure the list hits its physical end and the
                    // last item is fully visible
                    sdkGestureInputManager.performGesture(SDK_ACTION_PRIMARY)
                    rule.waitForIdle()

                    // Step 2: Scroll back up to the first (0th) item.
                    sdkGestureInputManager.performGesture(SDK_ACTION_PRIMARY)
                    rule.waitForIdle()
                }
            } else {
                expectedIndex++
            }
        }
    }

    @Test
    fun test_tlc_scroll_next_item_at_top_with_anchor_below_center_scrolls_to_next_item() {
        val sdkGestureInputManager = SdkGestureInputManagerMock(false)
        val listState = TransformingLazyColumnState()
        val gestureConfig =
            OneHandedGestureConfiguration(
                action = OneHandedGestureAction.Primary,
                gestureId = "GestureId",
            )
        rule.setContentWithTheme {
            ScreenConfiguration(SCREEN_SIZE_SMALL) {
                MockSdkGestureInputManager(sdkGestureInputManager) {
                    TransformingLazyColumn(
                        state = listState,
                        // Large top padding places the first item below the viewport center.
                        contentPadding = PaddingValues(top = 120.dp),
                        modifier =
                            Modifier.background(Color.Black)
                                .fillMaxSize()
                                .oneHandedGesture(
                                    gestureConfiguration = gestureConfig,
                                    onGestureLabel = "scroll",
                                    onGesture = {
                                        OneHandedGestureDefaults.scrollDownToNextItem(listState)
                                    },
                                ),
                    ) {
                        items(10) {
                            Box(Modifier.fillMaxWidth().height(40.dp)) { Text("Item $it") }
                        }
                    }
                }
            }
        }
        rule.runOnIdle {
            assertThat(listState.canScrollBackward).isFalse()
            assertEquals(0, listState.anchorItemIndex)
            assertThat(listState.anchorItemScrollOffset).isLessThan(0)
        }

        sdkGestureInputManager.performGesture(SDK_ACTION_PRIMARY)

        rule.runOnIdle { assertEquals(1, listState.anchorItemIndex) }
    }

    @Test
    fun test_pager_scroll_next_page(@TestParameter wrap: Boolean) {
        val sdkGestureInputManager = SdkGestureInputManagerMock(false)
        val numberOfPages = 5
        val pagerState = PagerState { numberOfPages }
        val gestureConfig =
            OneHandedGestureConfiguration(
                action = OneHandedGestureAction.Primary,
                gestureId = "GestureId",
            )
        rule.setContentWithTheme {
            ScreenConfiguration(SCREEN_SIZE_SMALL) {
                MockSdkGestureInputManager(sdkGestureInputManager) {
                    HorizontalPager(
                        state = pagerState,
                        modifier =
                            Modifier.background(Color.Black)
                                .fillMaxSize()
                                .oneHandedGesture(
                                    gestureConfiguration = gestureConfig,
                                    onGestureLabel = "scroll to next page",
                                    onGesture = {
                                        OneHandedGestureDefaults.scrollToNextPage(pagerState, wrap)
                                    },
                                ),
                    ) {
                        Text("Page $it")
                    }
                }
            }
        }

        var expectedIndex = 0
        repeat(numberOfPages * 2) {
            rule.runOnIdle {
                assertEquals(expectedIndex, pagerState.currentPage)
                sdkGestureInputManager.performGesture(SDK_ACTION_PRIMARY)
                if (expectedIndex == numberOfPages - 1) {
                    if (wrap) expectedIndex = 0
                } else {
                    expectedIndex++
                }
            }
        }
    }

    @Test
    fun gesture_id_uniqueness() {
        val sdkGestureInputManager = SdkGestureInputManagerMock()
        var clickableGestureConfig: OneHandedGestureConfiguration? = null
        var scrollableGestureConfig: OneHandedGestureConfiguration? = null

        rule.setContentWithTheme {
            MockSdkGestureInputManager(sdkGestureInputManager) {
                clickableGestureConfig =
                    rememberOneHandedGestureConfiguration(
                        action = OneHandedGestureAction.Primary,
                        priority = OneHandedGesturePriority.Clickable,
                    )
                scrollableGestureConfig =
                    rememberOneHandedGestureConfiguration(
                        action = OneHandedGestureAction.Primary,
                        priority = OneHandedGesturePriority.Scrollable,
                    )
            }
        }

        assertNotNull(clickableGestureConfig)
        assertNotNull(scrollableGestureConfig)
        assertNotEquals(clickableGestureConfig.gestureId, scrollableGestureConfig.gestureId)
    }

    fun local_composition_disable_enable_gesture() {
        var gestured = false
        val sdkGestureInputManager = SdkGestureInputManagerMock()
        var enabled by mutableStateOf(false)
        rule.setContentWithTheme {
            MockSdkGestureInputManager(sdkGestureInputManager) {
                CompositionLocalProvider(LocalOneHandedGestureEnabled provides enabled) {
                    val gestureConfig =
                        rememberOneHandedGestureConfiguration(
                            action = OneHandedGestureAction.Primary
                        )
                    Text(
                        "Clickable",
                        modifier =
                            Modifier.oneHandedGesture(
                                gestureConfiguration = gestureConfig,
                                onGestureLabel = "gesture",
                            ) {
                                gestured = true
                            },
                    )
                }
            }
        }

        // Perform gesture while disabled and verify it does not trigger
        sdkGestureInputManager.performGesture(SDK_ACTION_PRIMARY)
        rule.runOnIdle { assertEquals(false, gestured) }

        // Enable gesture, perform it again, and verify it triggers
        enabled = true
        rule.waitForIdle()
        sdkGestureInputManager.performGesture(SDK_ACTION_PRIMARY)
        rule.runOnIdle { assertEquals(true, gestured) }
    }

    @Test
    fun local_composition_enable_disable_gesture() {
        var gestured = false
        val sdkGestureInputManager = SdkGestureInputManagerMock()
        var enabled by mutableStateOf(true)
        rule.setContentWithTheme {
            MockSdkGestureInputManager(sdkGestureInputManager) {
                CompositionLocalProvider(LocalOneHandedGestureEnabled provides enabled) {
                    val gestureConfig =
                        rememberOneHandedGestureConfiguration(
                            action = OneHandedGestureAction.Primary
                        )
                    Text(
                        "Clickable",
                        modifier =
                            Modifier.oneHandedGesture(
                                gestureConfiguration = gestureConfig,
                                onGestureLabel = "gesture",
                            ) {
                                gestured = true
                            },
                    )
                }
            }
        }

        // Perform gesture while enabled and verify it triggers
        sdkGestureInputManager.performGesture(SDK_ACTION_PRIMARY)
        rule.runOnIdle { assertEquals(true, gestured) }

        // Disable gesture, perform it again, and verify it does not trigger
        gestured = false
        enabled = false
        rule.waitForIdle()
        sdkGestureInputManager.performGesture(SDK_ACTION_PRIMARY)
        rule.runOnIdle { assertEquals(false, gestured) }
    }

    @Test
    fun gesture_indicator_colors() {
        val tintColor = Color.Yellow
        val gestureConfig =
            OneHandedGestureConfiguration(
                action = OneHandedGestureAction.Primary,
                gestureId = "gestureId",
            )
        val indicatorState = OneHandedGestureClickIndicatorState()

        rule.verifyColors(
            activate = { launch { indicatorState.showIndicator() } },
            expectedContentColor = tintColor,
        ) {
            OneHandedGestureClickIndicator(
                gestureConfiguration = gestureConfig,
                state = indicatorState,
                gestureIndicatorTint = tintColor,
                modifier = Modifier.testTag(TEST_TAG),
            ) {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = "",
                    modifier = Modifier.size(OneHandedGestureIndicatorSize.Medium.size),
                )
            }
        }
    }

    @Test
    fun gesture_scroll_indicator_colors() {
        val tintColor = Color.Yellow
        val containerColor = Color.Blue
        val gestureConfig =
            OneHandedGestureConfiguration(
                action = OneHandedGestureAction.Primary,
                gestureId = "test",
            )
        lateinit var indicatorState: OneHandedGestureScrollIndicatorState

        rule.verifyColors(
            activate = { launch { indicatorState.showIndicator() } },
            expectedContentColor = tintColor,
            expectedContainerColor = containerColor,
        ) {
            indicatorState = remember(gestureConfig) { OneHandedGestureScrollIndicatorState() }

            Box(modifier = Modifier.testTag(TEST_TAG)) {
                OneHandedGestureScrollIndicator(
                    gestureConfiguration = gestureConfig,
                    indicatorState = indicatorState,
                    gestureIndicatorTint = tintColor,
                    gestureIndicatorBackgroundColor = containerColor,
                    scrollState = rememberTransformingLazyColumnState(),
                )
            }
        }
    }

    @Test
    fun gesture_horizontal_page_indicator_colors() {
        val tintColor = Color.Yellow
        val containerColor = Color.Blue
        lateinit var indicatorState: OneHandedGesturePageIndicatorState

        rule.verifyColors(
            activate = { launch { indicatorState.showIndicator() } },
            expectedContentColor = tintColor,
            expectedContainerColor = containerColor,
        ) {
            val gestureConfig =
                rememberOneHandedGestureConfiguration(action = OneHandedGestureAction.Primary)
            indicatorState = remember { OneHandedGesturePageIndicatorState() }
            Box(modifier = Modifier.testTag(TEST_TAG)) {
                OneHandedGestureHorizontalPageIndicator(
                    gestureConfiguration = gestureConfig,
                    indicatorState = indicatorState,
                    gestureIndicatorTint = tintColor,
                    gestureIndicatorBackgroundColor = containerColor,
                    pagerState = rememberPagerState { 0 },
                )
            }
        }
    }

    @Test
    fun gesture_vertical_page_indicator_colors() {
        val tintColor = Color.Yellow
        val containerColor = Color.Blue
        lateinit var indicatorState: OneHandedGesturePageIndicatorState

        rule.verifyColors(
            activate = { launch { indicatorState.showIndicator() } },
            expectedContentColor = tintColor,
            expectedContainerColor = containerColor,
        ) {
            val gestureConfig =
                rememberOneHandedGestureConfiguration(action = OneHandedGestureAction.Primary)
            indicatorState = remember { OneHandedGesturePageIndicatorState() }
            Box(modifier = Modifier.testTag(TEST_TAG)) {
                OneHandedGestureVerticalPageIndicator(
                    gestureConfiguration = gestureConfig,
                    indicatorState = indicatorState,
                    gestureIndicatorTint = tintColor,
                    gestureIndicatorBackgroundColor = containerColor,
                    pagerState = rememberPagerState { 0 },
                )
            }
        }
    }

    @Test
    fun test_accessibility_primary_dismiss() {
        val sdkGestureInputManager = SdkGestureInputManagerMock()
        val primaryLabel = "primary"
        val dismissLabel = "dismiss"
        rule.setContentWithTheme {
            MockSdkGestureInputManager(sdkGestureInputManager) {
                Text(
                    "Primary",
                    modifier =
                        Modifier.oneHandedGesture(
                            gestureConfiguration =
                                rememberOneHandedGestureConfiguration(
                                    OneHandedGestureAction.Primary
                                ),
                            onGestureLabel = primaryLabel,
                        ) {},
                )

                Text(
                    "Dismiss",
                    modifier =
                        Modifier.oneHandedGesture(
                            gestureConfiguration =
                                rememberOneHandedGestureConfiguration(
                                    OneHandedGestureAction.Dismiss
                                ),
                            onGestureLabel = dismissLabel,
                        ) {},
                )
            }
        }

        // It takes at least a second for indicator to be shown. Fast-forward 3s to allow some delay
        rule.mainClock.advanceTimeBy(3000)
        rule.waitForIdle()

        // Verify that correct content description is set for a11y
        val context = ApplicationProvider.getApplicationContext<Context>()
        val primaryExpectedText =
            context.getString(
                R.string.one_handed_gesture_primary_action_accessibility_text,
                primaryLabel,
            )
        val dismissExpectedText =
            context.getString(
                R.string.one_handed_gesture_dismiss_action_accessibility_text,
                dismissLabel,
            )
        onView(withContentDescription(primaryExpectedText)).checkExists()
        onView(withContentDescription(dismissExpectedText)).checkExists()
    }

    @Test
    fun test_accessibility_change_priority() {
        val sdkGestureInputManager = SdkGestureInputManagerMock()
        val primaryLabelScrollable = "primary scroll"
        val primaryLabelClickable = "primary button"
        var showClickable by mutableStateOf(true)
        rule.setContentWithTheme {
            MockSdkGestureInputManager(sdkGestureInputManager) {
                Text(
                    "Primary",
                    modifier =
                        Modifier.oneHandedGesture(
                            gestureConfiguration =
                                rememberOneHandedGestureConfiguration(
                                    action = OneHandedGestureAction.Primary,
                                    priority = OneHandedGesturePriority.Scrollable,
                                ),
                            onGestureLabel = primaryLabelScrollable,
                        ) {},
                )

                if (showClickable) {
                    Text(
                        "Dismiss",
                        modifier =
                            Modifier.oneHandedGesture(
                                gestureConfiguration =
                                    rememberOneHandedGestureConfiguration(
                                        action = OneHandedGestureAction.Primary,
                                        priority = OneHandedGesturePriority.Clickable,
                                    ),
                                onGestureLabel = primaryLabelClickable,
                            ) {},
                    )
                }
            }
        }

        // Fast-forward 3s (a11y takes at least 1s to trigger) and verify Clickable text
        // is active over Scrollable.
        rule.mainClock.advanceTimeBy(3000)
        val context = ApplicationProvider.getApplicationContext<Context>()
        val primaryExpectedClickableText =
            context.getString(
                R.string.one_handed_gesture_primary_action_accessibility_text,
                primaryLabelClickable,
            )
        val primaryExpectedScrollableText =
            context.getString(
                R.string.one_handed_gesture_primary_action_accessibility_text,
                primaryLabelScrollable,
            )
        onView(withContentDescription(primaryExpectedClickableText)).checkExists()
        onView(withContentDescription(primaryExpectedScrollableText)).checkDoesNotExist()

        // Hide Button with Clickable priority and verify a11y text updates to Scrollable
        showClickable = false
        rule.mainClock.advanceTimeBy(3000)
        onView(withContentDescription(primaryExpectedClickableText)).checkDoesNotExist()
        onView(withContentDescription(primaryExpectedScrollableText)).checkExists()

        // Show Button with Clickable priority and verify a11y text updates back to
        // Clickable
        showClickable = true
        rule.mainClock.advanceTimeBy(3000)
        onView(withContentDescription(primaryExpectedClickableText)).checkExists()
        onView(withContentDescription(primaryExpectedScrollableText)).checkDoesNotExist()
    }

    @Test
    fun test_accessibility_null() {
        val sdkGestureInputManager = SdkGestureInputManagerMock()
        rule.setContentWithTheme {
            MockSdkGestureInputManager(sdkGestureInputManager) {
                Text(
                    "Gesturable text",
                    modifier =
                        Modifier.oneHandedGesture(
                            gestureConfiguration =
                                rememberOneHandedGestureConfiguration(
                                    action = OneHandedGestureAction.Primary
                                ),
                            onGestureLabel = null,
                        ) {},
                )
            }
        }

        // It takes at least a second for accessibility to trigger. Fast-forward 3s to allow some
        // delay
        rule.mainClock.advanceTimeBy(3000)

        val context = ApplicationProvider.getApplicationContext<Context>()
        val unexpectedContentDescription =
            context.getString(R.string.one_handed_gesture_primary_action_accessibility_text, "")
        onView(withContentDescription(startsWith(unexpectedContentDescription))).checkDoesNotExist()
    }

    @Test
    fun test_gesture_indicator_registered_and_shown() =
        verifyIndicatorRegistration(expectShown = true) { gestureConfig, indicatorState, _, _ ->
            val coroutineScope = rememberCoroutineScope()

            Button(
                onClick = {},
                modifier =
                    Modifier.oneHandedGesture(
                        gestureConfiguration = gestureConfig,
                        onGestureLabel = "scroll",
                        onGestureAvailable = {
                            coroutineScope.launch { indicatorState.showIndicator() }
                        },
                        onGesture = {},
                    ),
            ) {
                OneHandedGestureClickIndicator(
                    gestureConfiguration = gestureConfig,
                    indicatorState,
                ) {
                    Text("Click")
                }
            }
        }

    @Test
    fun test_gesture_indicator_not_shown() =
        verifyIndicatorRegistration(expectShown = false) { gestureConfig, indicatorState, _, _ ->
            Button(
                onClick = {},
                modifier =
                    Modifier.oneHandedGesture(
                        gestureConfiguration = gestureConfig,
                        onGestureLabel = "scroll",
                        onGestureAvailable = {
                            // Indicator not shown
                        },
                        onGesture = {},
                    ),
            ) {
                OneHandedGestureClickIndicator(
                    gestureConfiguration = gestureConfig,
                    indicatorState,
                ) {
                    Text("Click")
                }
            }
        }

    @Test
    fun test_scroll_gesture_indicator_registered_and_shown() =
        verifyIndicatorRegistration(expectShown = true) { gestureConfig, _, scrollIndicatorState, _
            ->
            val coroutineScope = rememberCoroutineScope()
            val scrollState = rememberTransformingLazyColumnState()

            ScreenScaffold(
                scrollState = scrollState,
                scrollIndicator = {
                    OneHandedGestureScrollIndicator(
                        gestureConfiguration = gestureConfig,
                        scrollIndicatorState,
                        scrollState,
                        modifier = Modifier.align(Alignment.CenterEnd),
                    )
                },
            ) { contentPadding ->
                TransformingLazyColumn(
                    state = scrollState,
                    contentPadding = contentPadding,
                    modifier =
                        Modifier.oneHandedGesture(
                            gestureConfig,
                            onGestureLabel = "scroll",
                            onGestureAvailable = {
                                coroutineScope.launch { scrollIndicatorState.showIndicator() }
                            },
                            onGesture = {},
                        ),
                ) {
                    item { Button(onClick = {}) { Text("Click") } }
                }
            }
        }

    @Test
    fun test_scroll_gesture_indicator_not_shown() =
        verifyIndicatorRegistration(expectShown = false) { gestureConfig, _, scrollIndicatorState, _
            ->
            val scrollState = rememberTransformingLazyColumnState()
            ScreenScaffold(
                scrollState = scrollState,
                scrollIndicator = {
                    OneHandedGestureScrollIndicator(
                        gestureConfiguration = gestureConfig,
                        scrollIndicatorState,
                        scrollState,
                        modifier = Modifier.align(Alignment.CenterEnd),
                    )
                },
            ) { contentPadding ->
                TransformingLazyColumn(
                    state = scrollState,
                    contentPadding = contentPadding,
                    modifier =
                        Modifier.oneHandedGesture(
                            gestureConfig,
                            onGestureLabel = "scroll",
                            onGestureAvailable = { /* Indicator not shown */ },
                            onGesture = {},
                        ),
                ) {
                    item { Button(onClick = {}) { Text("Click") } }
                }
            }
        }

    @Test
    fun test_horizontal_page_gesture_indicator_registered_and_shown() =
        verifyIndicatorRegistration(expectShown = true) { gestureConfig, _, _, pageIndicatorState ->
            val coroutineScope = rememberCoroutineScope()
            val pagerState = rememberPagerState(pageCount = { 3 })

            HorizontalPagerScaffold(
                pagerState = pagerState,
                pageIndicator = {
                    OneHandedGestureHorizontalPageIndicator(
                        gestureConfiguration = gestureConfig,
                        indicatorState = pageIndicatorState,
                        pagerState = pagerState,
                    )
                },
            ) {
                HorizontalPager(
                    state = pagerState,
                    modifier =
                        Modifier.oneHandedGesture(
                            gestureConfiguration = gestureConfig,
                            onGestureLabel = "Page",
                            onGestureAvailable = {
                                coroutineScope.launch { pageIndicatorState.showIndicator() }
                            },
                            onGesture = {},
                        ),
                ) { page ->
                    Text(text = "Page $page")
                }
            }
        }

    @Test
    fun test_horizontal_page_gesture_indicator_not_shown() =
        verifyIndicatorRegistration(expectShown = false) { gestureConfig, _, _, pageIndicatorState
            ->
            val pagerState = rememberPagerState(pageCount = { 3 })

            HorizontalPagerScaffold(
                pagerState = pagerState,
                pageIndicator = {
                    OneHandedGestureHorizontalPageIndicator(
                        gestureConfiguration = gestureConfig,
                        indicatorState = pageIndicatorState,
                        pagerState = pagerState,
                    )
                },
            ) {
                HorizontalPager(
                    state = pagerState,
                    modifier =
                        Modifier.oneHandedGesture(
                            gestureConfiguration = gestureConfig,
                            onGestureLabel = "Page",
                            onGestureAvailable = {
                                // Indicator not shown
                            },
                            onGesture = {},
                        ),
                ) { page ->
                    Text(text = "Page $page")
                }
            }
        }

    @Test
    fun test_vertical_page_gesture_indicator_registered_and_shown() =
        verifyIndicatorRegistration(expectShown = true) { gestureConfig, _, _, pageIndicatorState ->
            val coroutineScope = rememberCoroutineScope()
            val pagerState = rememberPagerState(pageCount = { 3 })

            VerticalPagerScaffold(
                pagerState = pagerState,
                pageIndicator = {
                    OneHandedGestureVerticalPageIndicator(
                        gestureConfiguration = gestureConfig,
                        indicatorState = pageIndicatorState,
                        pagerState = pagerState,
                    )
                },
            ) {
                VerticalPager(
                    state = pagerState,
                    modifier =
                        Modifier.oneHandedGesture(
                            gestureConfiguration = gestureConfig,
                            onGestureLabel = "Page",
                            onGestureAvailable = {
                                coroutineScope.launch { pageIndicatorState.showIndicator() }
                            },
                            onGesture = {},
                        ),
                ) { page ->
                    Text(text = "Page $page")
                }
            }
        }

    @Test
    fun test_vertical_page_gesture_indicator_not_shown() =
        verifyIndicatorRegistration(expectShown = false) { gestureConfig, _, _, pageIndicatorState
            ->
            val pagerState = rememberPagerState(pageCount = { 3 })

            VerticalPagerScaffold(
                pagerState = pagerState,
                pageIndicator = {
                    OneHandedGestureVerticalPageIndicator(
                        gestureConfiguration = gestureConfig,
                        indicatorState = pageIndicatorState,
                        pagerState = pagerState,
                    )
                },
            ) {
                VerticalPager(
                    state = pagerState,
                    modifier =
                        Modifier.oneHandedGesture(
                            gestureConfiguration = gestureConfig,
                            onGestureLabel = "Page",
                            onGestureAvailable = {
                                // Indicator not shown
                            },
                            onGesture = {},
                        ),
                ) { page ->
                    Text(text = "Page $page")
                }
            }
        }

    @Test
    fun gesture_scroll_indicator_scroll_offset_not_changed() {
        lateinit var coroutineScope: CoroutineScope
        val scrollState = TransformingLazyColumnState()
        val indicatorState = OneHandedGestureScrollIndicatorState()
        rule.setContent {
            coroutineScope = rememberCoroutineScope()
            val gestureConfig =
                rememberOneHandedGestureConfiguration(
                    action = OneHandedGestureAction.Primary,
                    priority = OneHandedGesturePriority.Scrollable,
                )

            ScreenScaffold(
                scrollState = scrollState,
                scrollIndicator = {
                    OneHandedGestureScrollIndicator(
                        gestureConfiguration = gestureConfig,
                        indicatorState = indicatorState,
                        scrollState = scrollState,
                    )
                },
            ) {
                TransformingLazyColumn(state = scrollState, modifier = Modifier.fillMaxSize()) {
                    items(20) { index -> Text("Item $index") }
                }
            }
        }
        rule.waitForIdle()
        val initialIndex = scrollState.anchorItemIndex
        val initialOffset = scrollState.anchorItemScrollOffset

        // Start indicator, advance mid-animation, and verify offset is unchanged
        coroutineScope.launch { indicatorState.showIndicator() }
        rule.mainClock.advanceTimeBy(1000)
        assertThat(scrollState.anchorItemScrollOffset).isEqualTo(initialOffset)
        assertThat(scrollState.anchorItemIndex).isEqualTo(initialIndex)

        // Advance to completion and verify offset is still unchanged
        rule.mainClock.advanceTimeBy(3000)
        rule.waitForIdle()
        assertThat(scrollState.anchorItemScrollOffset).isEqualTo(initialOffset)
        assertThat(scrollState.anchorItemIndex).isEqualTo(initialIndex)
    }

    @Test
    fun gesture_scroll_indicator_keeps_visible_during_animation() {
        lateinit var coroutineScope: CoroutineScope
        val scrollState = TransformingLazyColumnState()
        val indicatorState = OneHandedGestureScrollIndicatorState()
        rule.setContent {
            coroutineScope = rememberCoroutineScope()
            val gestureConfig =
                rememberOneHandedGestureConfiguration(
                    action = OneHandedGestureAction.Primary,
                    priority = OneHandedGesturePriority.Scrollable,
                )

            ScreenScaffold(
                scrollState = scrollState,
                scrollIndicator = {
                    OneHandedGestureScrollIndicator(
                        gestureConfiguration = gestureConfig,
                        indicatorState = indicatorState,
                        scrollState = scrollState,
                    )
                },
            ) {
                TransformingLazyColumn(state = scrollState, modifier = Modifier.fillMaxSize()) {
                    items(20) { index -> Text("Item $index") }
                }
            }
        }
        rule.waitForIdle()

        // Verify keepIndicatorVisible is initially false
        assertThat(indicatorState.keepIndicatorVisible?.value).isFalse()

        // Start animation, advance mid-animation, and verify keepIndicatorVisible is true
        coroutineScope.launch { indicatorState.showIndicator() }
        rule.mainClock.advanceTimeBy(1000)
        assertThat(indicatorState.keepIndicatorVisible?.value).isTrue()

        // Advance to completion and verify keepIndicatorVisible is false
        rule.mainClock.advanceTimeBy(3000)
        rule.waitForIdle()
        assertThat(indicatorState.keepIndicatorVisible?.value).isFalse()
    }

    @Test
    fun gesture_scroll_indicator_cancelled_while_animating_resets_keep_visible() {
        lateinit var coroutineScope: CoroutineScope
        val scrollState = TransformingLazyColumnState()
        val indicatorState = OneHandedGestureScrollIndicatorState()
        rule.setContent {
            coroutineScope = rememberCoroutineScope()
            val gestureConfig =
                rememberOneHandedGestureConfiguration(
                    action = OneHandedGestureAction.Primary,
                    priority = OneHandedGesturePriority.Scrollable,
                )
            ScreenScaffold(
                scrollState = scrollState,
                scrollIndicator = {
                    OneHandedGestureScrollIndicator(
                        gestureConfiguration = gestureConfig,
                        indicatorState = indicatorState,
                        scrollState = scrollState,
                    )
                },
            ) {
                TransformingLazyColumn(state = scrollState, modifier = Modifier.fillMaxSize()) {
                    items(20) { index -> Text("Item $index") }
                }
            }
        }
        rule.waitForIdle()

        // Verify keepIndicatorVisible is initially false
        assertThat(indicatorState.keepIndicatorVisible?.value).isFalse()

        // Start animation, advance mid-animation, and verify keepIndicatorVisible is true
        val hintJob = coroutineScope.launch { indicatorState.showIndicator() }
        rule.mainClock.advanceTimeBy(1000)
        assertThat(indicatorState.keepIndicatorVisible?.value).isTrue()

        // Cancel hint animation and verify keepIndicatorVisible is false
        hintJob.cancel()
        rule.mainClock.advanceTimeBy(100)
        rule.waitForIdle()
        assertThat(indicatorState.keepIndicatorVisible?.value).isFalse()
    }

    @Test
    fun gesture_scroll_indicator_disposed_clears_keep_indicator_visible() {
        lateinit var coroutineScope: CoroutineScope
        val scrollState = TransformingLazyColumnState()
        val indicatorState = OneHandedGestureScrollIndicatorState()
        var showIndicatorComposable by mutableStateOf(true)
        lateinit var scaffoldState: ScaffoldState
        rule.setContent {
            coroutineScope = rememberCoroutineScope()
            AppScaffold {
                scaffoldState = LocalScaffoldState.current!!
                val gestureConfig =
                    rememberOneHandedGestureConfiguration(
                        action = OneHandedGestureAction.Primary,
                        priority = OneHandedGesturePriority.Scrollable,
                    )
                ScreenScaffold(
                    scrollState = scrollState,
                    scrollIndicator = {
                        if (showIndicatorComposable) {
                            OneHandedGestureScrollIndicator(
                                gestureConfiguration = gestureConfig,
                                indicatorState = indicatorState,
                                scrollState = scrollState,
                            )
                        }
                    },
                ) {
                    TransformingLazyColumn(state = scrollState, modifier = Modifier.fillMaxSize()) {
                        items(20) { index -> Text("Item $index") }
                    }
                }
            }
        }
        rule.waitForIdle()

        // Verify keepIndicatorVisible is initially false on indicator and scaffold
        assertThat(indicatorState.keepIndicatorVisible?.value).isFalse()
        assertThat(scaffoldState.keepIndicatorVisible.value).isFalse()

        // Advance to mid-animation and verify keepIndicatorVisible is true
        coroutineScope.launch { indicatorState.showIndicator() }
        rule.mainClock.advanceTimeBy(1000)
        assertThat(indicatorState.keepIndicatorVisible?.value).isTrue()
        assertThat(scaffoldState.keepIndicatorVisible.value).isTrue()

        // Dispose the indicator composable while animating and verify state is cleared
        rule.runOnIdle { showIndicatorComposable = false }
        rule.waitForIdle()
        // Verify keepIndicatorVisible reference is cleared and scaffold state is reset to false
        assertThat(indicatorState.keepIndicatorVisible).isNull()
        assertThat(scaffoldState.keepIndicatorVisible.value).isFalse()
    }

    @Test
    fun gesture_scroll_indicator_leavingScreenDispose_preservesActiveScreenHold() {
        lateinit var coroutineScope: CoroutineScope
        val leavingIndicatorState = OneHandedGestureScrollIndicatorState()
        val activeIndicatorState = OneHandedGestureScrollIndicatorState()
        var showLeavingScreen by mutableStateOf(true)
        lateinit var scaffoldState: ScaffoldState
        rule.setContent {
            coroutineScope = rememberCoroutineScope()
            AppScaffold {
                scaffoldState = LocalScaffoldState.current!!
                if (showLeavingScreen) {
                    GestureScrollIndicatorScreen(
                        action = OneHandedGestureAction.Primary,
                        indicatorState = leavingIndicatorState,
                        label = "Leaving",
                    )
                }
                GestureScrollIndicatorScreen(
                    action = OneHandedGestureAction.Dismiss,
                    indicatorState = activeIndicatorState,
                    label = "Active",
                )
            }
        }
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        val activeJob = coroutineScope.launch { activeIndicatorState.showIndicator() }
        rule.mainClock.advanceTimeBy(1000)

        rule.runOnIdle { showLeavingScreen = false }
        rule.mainClock.advanceTimeByFrame()

        rule.runOnIdle {
            assertThat(activeJob.isActive).isTrue()
            assertThat(leavingIndicatorState.keepIndicatorVisible).isNull()
            assertThat(scaffoldState.keepIndicatorVisible.value).isTrue()
            assertThat(activeIndicatorState.keepIndicatorVisible?.value).isTrue()
        }
    }

    @Test
    fun gesture_scroll_indicator_concurrentAnimations_cancellingFirst_preservesSecondHold() {
        lateinit var coroutineScope: CoroutineScope
        val firstIndicatorState = OneHandedGestureScrollIndicatorState()
        val secondIndicatorState = OneHandedGestureScrollIndicatorState()
        lateinit var scaffoldState: ScaffoldState
        rule.setContent {
            coroutineScope = rememberCoroutineScope()
            AppScaffold {
                scaffoldState = LocalScaffoldState.current!!
                GestureScrollIndicatorScreen(
                    action = OneHandedGestureAction.Primary,
                    indicatorState = firstIndicatorState,
                    label = "First",
                )
                GestureScrollIndicatorScreen(
                    action = OneHandedGestureAction.Dismiss,
                    indicatorState = secondIndicatorState,
                    label = "Second",
                )
            }
        }
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        val firstJob = coroutineScope.launch { firstIndicatorState.showIndicator() }
        val secondJob = coroutineScope.launch { secondIndicatorState.showIndicator() }
        rule.mainClock.advanceTimeBy(1000)

        rule.runOnIdle { firstJob.cancel() }
        rule.mainClock.advanceTimeByFrame()

        rule.runOnIdle {
            assertThat(firstJob.isCancelled).isTrue()
            assertThat(firstJob.isCompleted).isTrue()
            assertThat(secondJob.isActive).isTrue()
            assertThat(scaffoldState.keepIndicatorVisible.value).isTrue()
        }
    }

    @Test
    fun gesture_scroll_indicator_concurrentAnimations_completingSecondAfterCancel_releasesHold() {
        lateinit var coroutineScope: CoroutineScope
        val firstIndicatorState = OneHandedGestureScrollIndicatorState()
        val secondIndicatorState = OneHandedGestureScrollIndicatorState()
        lateinit var scaffoldState: ScaffoldState
        rule.setContent {
            coroutineScope = rememberCoroutineScope()
            AppScaffold {
                scaffoldState = LocalScaffoldState.current!!
                GestureScrollIndicatorScreen(
                    action = OneHandedGestureAction.Primary,
                    indicatorState = firstIndicatorState,
                    label = "First",
                )
                GestureScrollIndicatorScreen(
                    action = OneHandedGestureAction.Dismiss,
                    indicatorState = secondIndicatorState,
                    label = "Second",
                )
            }
        }
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        val firstJob = coroutineScope.launch { firstIndicatorState.showIndicator() }
        val secondJob = coroutineScope.launch { secondIndicatorState.showIndicator() }
        rule.mainClock.advanceTimeBy(1000)
        rule.runOnIdle { firstJob.cancel() }
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()

        rule.mainClock.autoAdvance = true
        rule.waitForIdle()

        rule.runOnIdle {
            assertThat(firstJob.isCancelled).isTrue()
            assertThat(firstJob.isCompleted).isTrue()
            assertThat(secondJob.isCompleted).isTrue()
            assertThat(scaffoldState.keepIndicatorVisible.value).isFalse()
        }
    }

    @Test
    fun gesture_scroll_indicator_scaffoldStateSwapWhileAnimating_transfersHold() {
        lateinit var coroutineScope: CoroutineScope
        val scrollState = TransformingLazyColumnState()
        val indicatorState = OneHandedGestureScrollIndicatorState()
        val firstScaffoldState = ScreenScaffoldState(mutableStateOf(null))
        val secondScaffoldState = ScreenScaffoldState(mutableStateOf(null))
        var useSecondScaffold by mutableStateOf(false)
        rule.setContent {
            coroutineScope = rememberCoroutineScope()
            val activeScaffoldState =
                if (useSecondScaffold) secondScaffoldState else firstScaffoldState
            val gestureConfig =
                rememberOneHandedGestureConfiguration(
                    action = OneHandedGestureAction.Primary,
                    priority = OneHandedGesturePriority.Scrollable,
                )
            CompositionLocalProvider(LocalScaffoldState provides activeScaffoldState) {
                OneHandedGestureScrollIndicator(
                    gestureConfiguration = gestureConfig,
                    indicatorState = indicatorState,
                    scrollState = scrollState,
                )
            }
        }
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        val animationJob = coroutineScope.launch { indicatorState.showIndicator() }
        rule.mainClock.advanceTimeBy(1000)

        rule.runOnIdle { useSecondScaffold = true }
        rule.mainClock.advanceTimeByFrame()

        rule.runOnIdle {
            assertThat(animationJob.isActive).isTrue()
            assertThat(firstScaffoldState.keepIndicatorVisible.value).isFalse()
            assertThat(secondScaffoldState.keepIndicatorVisible.value).isTrue()
        }
    }

    @Test
    fun gesture_scroll_indicator_scaffoldStateSwapWhileAnimating_completingReleasesHold() {
        lateinit var coroutineScope: CoroutineScope
        val scrollState = TransformingLazyColumnState()
        val indicatorState = OneHandedGestureScrollIndicatorState()
        val firstScaffoldState = ScreenScaffoldState(mutableStateOf(null))
        val secondScaffoldState = ScreenScaffoldState(mutableStateOf(null))
        var useSecondScaffold by mutableStateOf(false)
        rule.setContent {
            coroutineScope = rememberCoroutineScope()
            val activeScaffoldState =
                if (useSecondScaffold) secondScaffoldState else firstScaffoldState
            val gestureConfig =
                rememberOneHandedGestureConfiguration(
                    action = OneHandedGestureAction.Primary,
                    priority = OneHandedGesturePriority.Scrollable,
                )
            CompositionLocalProvider(LocalScaffoldState provides activeScaffoldState) {
                OneHandedGestureScrollIndicator(
                    gestureConfiguration = gestureConfig,
                    indicatorState = indicatorState,
                    scrollState = scrollState,
                )
            }
        }
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        val animationJob = coroutineScope.launch { indicatorState.showIndicator() }
        rule.mainClock.advanceTimeBy(1000)
        rule.runOnIdle { useSecondScaffold = true }
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()

        rule.mainClock.autoAdvance = true
        rule.waitForIdle()

        rule.runOnIdle {
            assertThat(animationJob.isCompleted).isTrue()
            assertThat(firstScaffoldState.keepIndicatorVisible.value).isFalse()
            assertThat(secondScaffoldState.keepIndicatorVisible.value).isFalse()
        }
    }

    @Test
    fun per_gesture_haptic_feedback_outer_dismiss_inner_primary() {
        var dismissGestured = false
        var primaryGestured = false
        val sdkGestureInputManager = SdkGestureInputManagerMock()
        val dismissHapticResults = mutableMapOf<HapticFeedbackType, Int>()
        val primaryHapticResults = mutableMapOf<HapticFeedbackType, Int>()
        val dismissHaptic = hapticFeedback(collectResultsFromHapticFeedback(dismissHapticResults))
        val primaryHaptic = hapticFeedback(collectResultsFromHapticFeedback(primaryHapticResults))
        rule.setContentWithTheme {
            val dismissConfig =
                rememberOneHandedGestureConfiguration(action = OneHandedGestureAction.Dismiss)
            val primaryConfig =
                rememberOneHandedGestureConfiguration(action = OneHandedGestureAction.Primary)

            MockSdkGestureInputManager(sdkGestureInputManager) {
                CompositionLocalProvider(LocalHapticFeedback provides dismissHaptic) {
                    Box(
                        modifier =
                            Modifier.fillMaxSize().oneHandedGesture(
                                gestureConfiguration = dismissConfig,
                                onGestureLabel = null,
                            ) {
                                dismissGestured = true
                            }
                    ) {
                        CompositionLocalProvider(LocalHapticFeedback provides primaryHaptic) {
                            Box(
                                modifier =
                                    Modifier.size(50.dp).oneHandedGesture(
                                        gestureConfiguration = primaryConfig,
                                        onGestureLabel = "click",
                                    ) {
                                        primaryGestured = true
                                    }
                            )
                        }
                    }
                }
            }
        }

        // Perform dismiss gesture and verify only outer dismiss haptic fires
        sdkGestureInputManager.performGesture(SDK_ACTION_DISMISS)
        rule.runOnIdle {
            assertEquals(true, dismissGestured)
            assertEquals(false, primaryGestured)
            assertEquals(1, dismissHapticResults[HapticFeedbackType.LongPress])
            assertThat(primaryHapticResults).isEmpty()
        }

        // Perform primary gesture and verify inner primary haptic fires
        sdkGestureInputManager.performGesture(SDK_ACTION_PRIMARY)
        rule.runOnIdle {
            assertEquals(true, primaryGestured)
            assertEquals(1, dismissHapticResults[HapticFeedbackType.LongPress])
            assertEquals(1, primaryHapticResults[HapticFeedbackType.LongPress])
        }
    }

    @Test
    fun per_gesture_haptic_feedback_outer_primary_inner_dismiss() {
        var primaryGestured = false
        var dismissGestured = false
        val sdkGestureInputManager = SdkGestureInputManagerMock()
        val primaryHapticResults = mutableMapOf<HapticFeedbackType, Int>()
        val dismissHapticResults = mutableMapOf<HapticFeedbackType, Int>()
        val primaryHaptic = hapticFeedback(collectResultsFromHapticFeedback(primaryHapticResults))
        val dismissHaptic = hapticFeedback(collectResultsFromHapticFeedback(dismissHapticResults))
        rule.setContentWithTheme {
            val primaryConfig =
                rememberOneHandedGestureConfiguration(action = OneHandedGestureAction.Primary)
            val dismissConfig =
                rememberOneHandedGestureConfiguration(action = OneHandedGestureAction.Dismiss)

            MockSdkGestureInputManager(sdkGestureInputManager) {
                CompositionLocalProvider(LocalHapticFeedback provides primaryHaptic) {
                    Box(
                        modifier =
                            Modifier.fillMaxSize().oneHandedGesture(
                                gestureConfiguration = primaryConfig,
                                onGestureLabel = "click",
                            ) {
                                primaryGestured = true
                            }
                    ) {
                        CompositionLocalProvider(LocalHapticFeedback provides dismissHaptic) {
                            Box(
                                modifier =
                                    Modifier.size(50.dp).oneHandedGesture(
                                        gestureConfiguration = dismissConfig,
                                        onGestureLabel = null,
                                    ) {
                                        dismissGestured = true
                                    }
                            )
                        }
                    }
                }
            }
        }

        // Perform primary gesture and verify only outer primary haptic fires
        sdkGestureInputManager.performGesture(SDK_ACTION_PRIMARY)
        rule.runOnIdle {
            assertEquals(true, primaryGestured)
            assertEquals(false, dismissGestured)
            assertEquals(1, primaryHapticResults[HapticFeedbackType.LongPress])
            assertThat(dismissHapticResults).isEmpty()
        }

        // Perform dismiss gesture and verify inner dismiss haptic fires
        sdkGestureInputManager.performGesture(SDK_ACTION_DISMISS)
        rule.runOnIdle {
            assertEquals(true, dismissGestured)
            assertEquals(1, primaryHapticResults[HapticFeedbackType.LongPress])
            assertEquals(1, dismissHapticResults[HapticFeedbackType.LongPress])
        }
    }

    @Test
    fun updating_local_haptic_feedback_updates_registered_gesture_haptic() {
        var useSecondHaptic by mutableStateOf(false)
        val sdkGestureInputManager = SdkGestureInputManagerMock()
        val firstHapticResults = mutableMapOf<HapticFeedbackType, Int>()
        val secondHapticResults = mutableMapOf<HapticFeedbackType, Int>()
        val firstHaptic = hapticFeedback(collectResultsFromHapticFeedback(firstHapticResults))
        val secondHaptic = hapticFeedback(collectResultsFromHapticFeedback(secondHapticResults))
        rule.setContentWithTheme {
            val gestureConfig =
                rememberOneHandedGestureConfiguration(action = OneHandedGestureAction.Primary)
            val onGesture: suspend () -> Unit = remember { {} }

            MockSdkGestureInputManager(sdkGestureInputManager) {
                CompositionLocalProvider(
                    LocalHapticFeedback provides if (useSecondHaptic) secondHaptic else firstHaptic
                ) {
                    Box(
                        modifier =
                            Modifier.size(50.dp)
                                .oneHandedGesture(
                                    gestureConfiguration = gestureConfig,
                                    onGestureLabel = "click",
                                    onGesture = onGesture,
                                )
                    )
                }
            }
        }

        // Perform gesture with first haptic, verify it fires, then switch to second
        sdkGestureInputManager.performGesture(SDK_ACTION_PRIMARY)
        rule.runOnIdle {
            assertEquals(1, firstHapticResults[HapticFeedbackType.LongPress])
            assertThat(secondHapticResults).isEmpty()
            useSecondHaptic = true
        }
        rule.waitForIdle()

        // Perform gesture again and verify second haptic fires
        sdkGestureInputManager.performGesture(SDK_ACTION_PRIMARY)
        rule.runOnIdle {
            assertEquals(1, firstHapticResults[HapticFeedbackType.LongPress])
            assertEquals(1, secondHapticResults[HapticFeedbackType.LongPress])
        }
    }

    @Test
    fun updating_gesture_label_preserves_registered_haptic_feedback() {
        var gestureLabel by mutableStateOf("first")
        val sdkGestureInputManager = SdkGestureInputManagerMock()
        val outerHapticResults = mutableMapOf<HapticFeedbackType, Int>()
        val customHapticResults = mutableMapOf<HapticFeedbackType, Int>()
        val customHaptic = hapticFeedback(collectResultsFromHapticFeedback(customHapticResults))
        rule.setContentWithTheme {
            val gestureConfig =
                rememberOneHandedGestureConfiguration(action = OneHandedGestureAction.Primary)

            MockSdkGestureInputManager(sdkGestureInputManager, outerHapticResults) {
                CompositionLocalProvider(LocalHapticFeedback provides customHaptic) {
                    Box(
                        modifier =
                            Modifier.size(50.dp).oneHandedGesture(
                                gestureConfiguration = gestureConfig,
                                onGestureLabel = gestureLabel,
                            ) {}
                    )
                }
            }
        }

        rule.runOnIdle { gestureLabel = "second" }
        rule.waitForIdle()
        sdkGestureInputManager.performGesture(SDK_ACTION_PRIMARY)

        rule.runOnIdle {
            assertThat(outerHapticResults).isEmpty()
            assertEquals(1, customHapticResults[HapticFeedbackType.LongPress])
        }
    }

    @SuppressLint("UnusedBoxWithConstraintsScope")
    @Test
    fun moving_gesture_modifier_with_movable_content_updates_haptic_feedback() {
        var moveContent by mutableStateOf(false)
        val sdkGestureInputManager = SdkGestureInputManagerMock()
        val firstHapticResults = mutableMapOf<HapticFeedbackType, Int>()
        val secondHapticResults = mutableMapOf<HapticFeedbackType, Int>()
        val firstHaptic = hapticFeedback(collectResultsFromHapticFeedback(firstHapticResults))
        val secondHaptic = hapticFeedback(collectResultsFromHapticFeedback(secondHapticResults))
        rule.setContentWithTheme {
            MockSdkGestureInputManager(sdkGestureInputManager) {
                val gesturableContent = remember {
                    movableContentOf {
                        // Subcomposition inside the moved content, so that the gesture node is
                        // reused across the move without invoking updateGesture.
                        BoxWithConstraints {
                            val gestureConfig =
                                rememberOneHandedGestureConfiguration(
                                    action = OneHandedGestureAction.Primary
                                )
                            val onGesture: suspend () -> Unit = remember { {} }
                            Text(
                                "Gesturable",
                                modifier =
                                    Modifier.oneHandedGesture(
                                        gestureConfiguration = gestureConfig,
                                        onGestureLabel = "Gesturable",
                                        onGesture = onGesture,
                                    ),
                            )
                        }
                    }
                }

                if (!moveContent) {
                    CompositionLocalProvider(LocalHapticFeedback provides firstHaptic) {
                        gesturableContent()
                    }
                } else {
                    CompositionLocalProvider(LocalHapticFeedback provides secondHaptic) {
                        gesturableContent()
                    }
                }
            }
        }

        // Perform gesture before move, verify first haptic fires, then move content
        sdkGestureInputManager.performGesture(SDK_ACTION_PRIMARY)
        rule.runOnIdle {
            assertEquals(1, firstHapticResults[HapticFeedbackType.LongPress])
            assertThat(secondHapticResults).isEmpty()
            moveContent = true
        }
        rule.waitForIdle()

        // Perform gesture after move and verify second haptic fires
        sdkGestureInputManager.performGesture(SDK_ACTION_PRIMARY)
        rule.runOnIdle {
            assertEquals(1, firstHapticResults[HapticFeedbackType.LongPress])
            assertEquals(1, secondHapticResults[HapticFeedbackType.LongPress])
        }
    }

    @Test
    fun multiple_same_priority_gestures_trigger_haptic_once() {
        var firstGestured = false
        var secondGestured = false
        val sdkGestureInputManager = SdkGestureInputManagerMock()
        val hapticResults = mutableMapOf<HapticFeedbackType, Int>()
        rule.setContentWithTheme {
            val firstConfig =
                rememberOneHandedGestureConfiguration(
                    action = OneHandedGestureAction.Primary,
                    priority = OneHandedGesturePriority.Clickable,
                )
            val secondConfig =
                rememberOneHandedGestureConfiguration(
                    action = OneHandedGestureAction.Primary,
                    priority = OneHandedGesturePriority.Clickable,
                )

            MockSdkGestureInputManager(sdkGestureInputManager, hapticResults) {
                Column {
                    Box(
                        modifier =
                            Modifier.size(50.dp).oneHandedGesture(
                                gestureConfiguration = firstConfig,
                                onGestureLabel = "first",
                            ) {
                                firstGestured = true
                            }
                    )
                    Box(
                        modifier =
                            Modifier.size(50.dp).oneHandedGesture(
                                gestureConfiguration = secondConfig,
                                onGestureLabel = "second",
                            ) {
                                secondGestured = true
                            }
                    )
                }
            }
        }

        sdkGestureInputManager.performGesture(SDK_ACTION_PRIMARY)

        rule.runOnIdle {
            assertEquals(true, firstGestured)
            assertEquals(true, secondGestured)
            assertThat(hapticResults).hasSize(1)
            assertEquals(1, hapticResults[HapticFeedbackType.LongPress])
        }
    }

    /**
     * VerifyIndicatorRegistration expects only one of OneHandedGestureIndicatorState,
     * OneHandedScrollGestureIndicatorState, OneHandedPageIndicatorState is used per test.
     */
    private fun verifyIndicatorRegistration(
        expectShown: Boolean,
        indicatorContent:
            @Composable
            CoroutineScope.(
                gestureConfig: OneHandedGestureConfiguration,
                indicatorState: OneHandedGestureClickIndicatorState,
                scrollIndicatorState: OneHandedGestureScrollIndicatorState,
                pageIndicatorState: OneHandedGesturePageIndicatorState,
            ) -> Unit,
    ) {
        val sdkGestureInputManager = SdkGestureInputManagerMock(showIndicator = true)
        var localGestureManager: OneHandedGestureManager? = null
        lateinit var gestureConfig: OneHandedGestureConfiguration
        rule.setContentWithTheme {
            val coroutineScope = rememberCoroutineScope()

            gestureConfig =
                rememberOneHandedGestureConfiguration(
                    action = OneHandedGestureAction.Primary,
                    priority = OneHandedGesturePriority.Clickable,
                )

            // We expect only one of these is used in the test (hence only one config definition).
            val indicatorState = remember { OneHandedGestureClickIndicatorState() }
            val scrollIndicatorState =
                remember(gestureConfig) { OneHandedGestureScrollIndicatorState() }
            val pageIndicatorState = remember { OneHandedGesturePageIndicatorState() }

            MockSdkGestureInputManager(sdkGestureInputManager) {
                localGestureManager = LocalOneHandedGestureManager.current

                coroutineScope.indicatorContent(
                    gestureConfig,
                    indicatorState,
                    scrollIndicatorState,
                    pageIndicatorState,
                )
            }
        }
        rule.waitForIdle()

        // Verify the gesture indicator registered itself
        val registeredIndicator = localGestureManager?.getRegisteredGestureIndicator(gestureConfig)
        assertNotNull(registeredIndicator)

        // Fast-forward so onGestureAvailable triggers showIndicator and verify state
        rule.mainClock.advanceTimeBy(GESTURE_AVAILABLE_DELAY)
        rule.waitForIdle()
        rule.runOnIdle {
            if (expectShown) {
                assertEquals(gestureConfig.gestureId, sdkGestureInputManager.lastNotifiedGestureId)
                assertEquals(
                    SDK_ACTION_PRIMARY,
                    sdkGestureInputManager.lastNotifiedSdkGestureAction,
                )
            } else {
                assertEquals(null, sdkGestureInputManager.lastNotifiedGestureId)
                assertEquals(null, sdkGestureInputManager.lastNotifiedSdkGestureAction)
            }
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    fun click_indicator_uses_custom_hint_avd(@TestParameter gestureAction: TestParamGestureAction) {
        val tintColor = Color.Yellow
        val backgroundColor = Color.White
        val sdkGesture =
            if (gestureAction.action == OneHandedGestureAction.Dismiss) {
                SDK_GESTURE_WRIST_TURN
            } else {
                SDK_GESTURE_DOUBLE_PINCH
            }
        val sdkGestureInputManager =
            SdkGestureInputManagerMock(hintDrawables = mapOf(sdkGesture to testHintAvdDrawable()))
        val gestureConfig =
            OneHandedGestureConfiguration(action = gestureAction.action, gestureId = "key")
        val indicatorState = OneHandedGestureClickIndicatorState()
        var localGestureManager: OneHandedGestureManager? = null
        lateinit var scope: CoroutineScope
        rule.mainClock.autoAdvance = false
        rule.setContentWithTheme {
            scope = rememberCoroutineScope()
            MockSdkGestureInputManager(sdkGestureInputManager) {
                localGestureManager = LocalOneHandedGestureManager.current
                Box(Modifier.fillMaxSize().background(backgroundColor)) {
                    OneHandedGestureClickIndicator(
                        gestureConfiguration = gestureConfig,
                        state = indicatorState,
                        gestureIndicatorTint = tintColor,
                        modifier = Modifier.testTag(TEST_TAG),
                    ) {
                        Box(Modifier.size(OneHandedGestureIndicatorSize.Medium.size))
                    }
                }
            }
        }
        rule.waitForIdle()

        // Verify click indicator registered as non-overlay custom AVD (null duration)
        assertEquals(false, sdkGestureInputManager.lastHintIsOverlay)
        val registeredIndicator = localGestureManager?.getRegisteredGestureIndicator(gestureConfig)
        assertNotNull(registeredIndicator)
        assertNull(registeredIndicator.duration)

        // Launch showIndicator and verify AVD start frame before active flips true
        scope.launch { indicatorState.showIndicator() }
        rule.waitForIdle()
        // Start of AVD (before active flips true): left half is solidly tinted, right half is
        // background.
        rule.mainClock.advanceTimeBy(INDICATOR_ANIMATION_START_DELAY_MILLIS - 50L)
        val startPixels = rule.onNodeWithTag(TEST_TAG).captureToImage().toPixelMap()
        assertThat(startPixels.leftHalfFraction(tintColor)).isGreaterThan(0.75f)
        assertThat(startPixels.rightHalfFraction(tintColor)).isLessThan(0.15f)
        assertEquals(null, sdkGestureInputManager.lastNotifiedGestureId)

        // Trigger active = true, await platform AnimatedVectorDrawable onAnimationEnd,
        // and verify end frame.
        rule.mainClock.advanceTimeBy(50L)
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()
        rule.waitUntil(timeoutMillis = 5_000L) {
            indicatorState.avdAnimationCompleted?.isCompleted == true
        }
        rule.mainClock.advanceTimeByFrame()
        val endPixels = rule.onNodeWithTag(TEST_TAG).captureToImage().toPixelMap()
        assertThat(endPixels.leftHalfFraction(tintColor)).isLessThan(0.15f)
        assertThat(endPixels.rightHalfFraction(tintColor)).isGreaterThan(0.75f)

        // Complete post-animation delay and exit animation, and verify notification.
        rule.mainClock.advanceTimeBy(POST_INDICATOR_ANIMATION_DELAY_MILLIS + 2000L)
        rule.waitForIdle()
        assertEquals(gestureConfig.gestureId, sdkGestureInputManager.lastNotifiedGestureId)
    }

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    fun scroll_indicator_tlc_uses_custom_hint_avd() {
        val gestureConfig =
            OneHandedGestureConfiguration(
                action = OneHandedGestureAction.Primary,
                gestureId = "scroll_tlc",
            )
        lateinit var indicatorState: OneHandedGestureScrollIndicatorState

        verifyFloatingIndicatorUsesCustomHintAvd(
            gestureConfig = gestureConfig,
            activate = { launch { indicatorState.showIndicator() } },
            isAvdCompleted = { indicatorState.avdAnimationCompleted?.isCompleted == true },
        ) { tintColor, containerColor ->
            indicatorState = remember(gestureConfig) { OneHandedGestureScrollIndicatorState() }
            Box(modifier = Modifier.testTag(TEST_TAG)) {
                OneHandedGestureScrollIndicator(
                    gestureConfiguration = gestureConfig,
                    indicatorState = indicatorState,
                    gestureIndicatorTint = tintColor,
                    gestureIndicatorBackgroundColor = containerColor,
                    scrollState = rememberTransformingLazyColumnState(),
                )
            }
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    fun scroll_indicator_slc_uses_custom_hint_avd() {
        val gestureConfig =
            OneHandedGestureConfiguration(
                action = OneHandedGestureAction.Primary,
                gestureId = "scroll_slc",
            )
        lateinit var indicatorState: OneHandedGestureScrollIndicatorState

        verifyFloatingIndicatorUsesCustomHintAvd(
            gestureConfig = gestureConfig,
            activate = { launch { indicatorState.showIndicator() } },
            isAvdCompleted = { indicatorState.avdAnimationCompleted?.isCompleted == true },
        ) { tintColor, containerColor ->
            indicatorState = remember(gestureConfig) { OneHandedGestureScrollIndicatorState() }
            Box(modifier = Modifier.testTag(TEST_TAG)) {
                OneHandedGestureScrollIndicator(
                    gestureConfiguration = gestureConfig,
                    indicatorState = indicatorState,
                    gestureIndicatorTint = tintColor,
                    gestureIndicatorBackgroundColor = containerColor,
                    scrollState = rememberScalingLazyListState(),
                )
            }
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    fun horizontal_page_indicator_uses_custom_hint_avd() {
        val gestureConfig =
            OneHandedGestureConfiguration(
                action = OneHandedGestureAction.Primary,
                gestureId = "h_pager",
            )
        lateinit var indicatorState: OneHandedGesturePageIndicatorState

        verifyFloatingIndicatorUsesCustomHintAvd(
            gestureConfig = gestureConfig,
            activate = { launch { indicatorState.showIndicator() } },
            isAvdCompleted = { indicatorState.avdAnimationCompleted?.isCompleted == true },
        ) { tintColor, containerColor ->
            indicatorState = remember(gestureConfig) { OneHandedGesturePageIndicatorState() }
            Box(modifier = Modifier.testTag(TEST_TAG)) {
                OneHandedGestureHorizontalPageIndicator(
                    gestureConfiguration = gestureConfig,
                    indicatorState = indicatorState,
                    gestureIndicatorTint = tintColor,
                    gestureIndicatorBackgroundColor = containerColor,
                    pagerState = rememberPagerState { 0 },
                )
            }
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    fun vertical_page_indicator_uses_custom_hint_avd() {
        val gestureConfig =
            OneHandedGestureConfiguration(
                action = OneHandedGestureAction.Primary,
                gestureId = "v_pager",
            )
        lateinit var indicatorState: OneHandedGesturePageIndicatorState

        verifyFloatingIndicatorUsesCustomHintAvd(
            gestureConfig = gestureConfig,
            activate = { launch { indicatorState.showIndicator() } },
            isAvdCompleted = { indicatorState.avdAnimationCompleted?.isCompleted == true },
        ) { tintColor, containerColor ->
            indicatorState = remember(gestureConfig) { OneHandedGesturePageIndicatorState() }
            Box(modifier = Modifier.testTag(TEST_TAG)) {
                OneHandedGestureVerticalPageIndicator(
                    gestureConfiguration = gestureConfig,
                    indicatorState = indicatorState,
                    gestureIndicatorTint = tintColor,
                    gestureIndicatorBackgroundColor = containerColor,
                    pagerState = rememberPagerState { 0 },
                )
            }
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    fun custom_hint_avd_for_other_bound_gesture() {
        val tintColor = Color.Yellow
        val sdkGestureInputManager =
            SdkGestureInputManagerMock(
                gestureForAction = mapOf(SDK_ACTION_PRIMARY to SDK_GESTURE_OTHER),
                hintDrawables = mapOf(SDK_GESTURE_OTHER to testHintAvdDrawable()),
            )
        val gestureConfig =
            OneHandedGestureConfiguration(
                action = OneHandedGestureAction.Primary,
                gestureId = "key",
            )
        val indicatorState = OneHandedGestureClickIndicatorState()
        var localGestureManager: OneHandedGestureManager? = null
        lateinit var scope: CoroutineScope
        rule.mainClock.autoAdvance = false
        rule.setContentWithTheme {
            scope = rememberCoroutineScope()
            MockSdkGestureInputManager(sdkGestureInputManager) {
                localGestureManager = LocalOneHandedGestureManager.current
                Box(Modifier.fillMaxSize().background(Color.White)) {
                    OneHandedGestureClickIndicator(
                        gestureConfiguration = gestureConfig,
                        state = indicatorState,
                        gestureIndicatorTint = tintColor,
                        modifier = Modifier.testTag(TEST_TAG),
                    ) {
                        Box(Modifier.size(OneHandedGestureIndicatorSize.Medium.size))
                    }
                }
            }
        }
        rule.waitForIdle()

        // Verify indicator registered with custom AVD (null duration)
        val registeredIndicator = localGestureManager?.getRegisteredGestureIndicator(gestureConfig)
        assertNotNull(registeredIndicator)
        assertNull(registeredIndicator.duration)

        // Show indicator and verify custom AVD start frame renders on the left half
        scope.launch { indicatorState.showIndicator() }
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(INDICATOR_ANIMATION_START_DELAY_MILLIS - 50L)
        val pixels = rule.onNodeWithTag(TEST_TAG).captureToImage().toPixelMap()
        assertThat(pixels.leftHalfFraction(tintColor)).isGreaterThan(0.75f)
        assertThat(pixels.rightHalfFraction(tintColor)).isLessThan(0.15f)
    }

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    fun custom_hint_avd_mirrors_for_wrist_orientation_not_layout_direction(
        @TestParameter wrist: TestParamWrist,
        @TestParameter layoutDirection: LayoutDirection,
    ) {
        val tintColor = Color.Yellow
        val sdkGestureInputManager =
            SdkGestureInputManagerMock(
                hintDrawables = mapOf(SDK_GESTURE_DOUBLE_PINCH to testHintAvdDrawable())
            )
        val gestureConfig =
            OneHandedGestureConfiguration(
                action = OneHandedGestureAction.Primary,
                gestureId = "key",
            )
        val indicatorState = OneHandedGestureClickIndicatorState()
        lateinit var scope: CoroutineScope
        rule.mainClock.autoAdvance = false
        rule.setContentWithTheme {
            scope = rememberCoroutineScope()
            CompositionLocalProvider(
                LocalWristOrientation provides wrist.orientation,
                LocalLayoutDirection provides layoutDirection,
            ) {
                MockSdkGestureInputManager(sdkGestureInputManager) {
                    Box(Modifier.fillMaxSize().background(Color.White)) {
                        OneHandedGestureClickIndicator(
                            gestureConfiguration = gestureConfig,
                            state = indicatorState,
                            gestureIndicatorTint = tintColor,
                            modifier = Modifier.testTag(TEST_TAG),
                        ) {
                            Box(Modifier.size(OneHandedGestureIndicatorSize.Medium.size))
                        }
                    }
                }
            }
        }
        rule.waitForIdle()

        scope.launch { indicatorState.showIndicator() }
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(INDICATOR_ANIMATION_START_DELAY_MILLIS - 50L)

        val pixels = rule.onNodeWithTag(TEST_TAG).captureToImage().toPixelMap()
        if (wrist == TestParamWrist.LEFT_WRIST) {
            assertThat(pixels.leftHalfFraction(tintColor)).isGreaterThan(0.75f)
            assertThat(pixels.rightHalfFraction(tintColor)).isLessThan(0.15f)
        } else {
            assertThat(pixels.leftHalfFraction(tintColor)).isLessThan(0.15f)
            assertThat(pixels.rightHalfFraction(tintColor)).isGreaterThan(0.75f)
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    fun invalid_hint_drawable_falls_back_to_builtin_animation(
        @TestParameter invalidHint: InvalidHintDrawable
    ) {
        val tintColor = Color.Yellow
        val context = ApplicationProvider.getApplicationContext<Context>()
        val sdkGestureInputManager =
            SdkGestureInputManagerMock(
                hintDrawables = mapOf(SDK_GESTURE_DOUBLE_PINCH to invalidHint.toDrawable(context))
            )
        val gestureConfig =
            OneHandedGestureConfiguration(
                action = OneHandedGestureAction.Primary,
                gestureId = "key",
            )
        val indicatorState = OneHandedGestureClickIndicatorState()
        var localGestureManager: OneHandedGestureManager? = null
        lateinit var scope: CoroutineScope
        rule.mainClock.autoAdvance = false
        rule.setContentWithTheme {
            scope = rememberCoroutineScope()
            MockSdkGestureInputManager(sdkGestureInputManager) {
                localGestureManager = LocalOneHandedGestureManager.current
                Box(Modifier.fillMaxSize().background(Color.White)) {
                    OneHandedGestureClickIndicator(
                        gestureConfiguration = gestureConfig,
                        state = indicatorState,
                        gestureIndicatorTint = tintColor,
                        modifier = Modifier.testTag(TEST_TAG),
                    ) {
                        Box(Modifier.size(OneHandedGestureIndicatorSize.Medium.size))
                    }
                }
            }
        }
        rule.waitForIdle()

        // Verify invalid hint registers built-in primary animation duration
        assertEquals(
            PRIMARY_INDICATOR_ANIMATION_DURATION_MILLIS.milliseconds,
            localGestureManager?.getRegisteredGestureIndicator(gestureConfig)?.duration,
        )

        // Show indicator and verify built-in stroke animation renders instead of AVD
        scope.launch { indicatorState.showIndicator() }
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(INDICATOR_ANIMATION_START_DELAY_MILLIS)
        val image = rule.onNodeWithTag(TEST_TAG).captureToImage()
        image.assertContainsColor(tintColor)
        // Built-in stroke icon leaves most of the left half untinted, unlike the solid test AVD.
        assertThat(image.toPixelMap().leftHalfFraction(tintColor)).isLessThan(0.5f)
    }

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    fun fallback_uses_builtin_animation_of_bound_gesture() {
        val tintColor = Color.Yellow
        val sdkGestureInputManager =
            SdkGestureInputManagerMock(
                gestureForAction = mapOf(SDK_ACTION_PRIMARY to SDK_GESTURE_WRIST_TURN)
            )
        val gestureConfig =
            OneHandedGestureConfiguration(
                action = OneHandedGestureAction.Primary,
                gestureId = "key",
            )
        val indicatorState = OneHandedGestureClickIndicatorState()
        var localGestureManager: OneHandedGestureManager? = null
        lateinit var scope: CoroutineScope
        rule.mainClock.autoAdvance = false
        rule.setContentWithTheme {
            scope = rememberCoroutineScope()
            MockSdkGestureInputManager(sdkGestureInputManager) {
                localGestureManager = LocalOneHandedGestureManager.current
                Box(Modifier.fillMaxSize().background(Color.White)) {
                    OneHandedGestureClickIndicator(
                        gestureConfiguration = gestureConfig,
                        state = indicatorState,
                        gestureIndicatorTint = tintColor,
                        modifier = Modifier.testTag(TEST_TAG),
                    ) {
                        Box(Modifier.size(OneHandedGestureIndicatorSize.Medium.size))
                    }
                }
            }
        }
        rule.waitForIdle()

        // Verify fallback registers built-in dismiss duration for bound wrist-turn gesture
        assertEquals(
            DISMISS_INDICATOR_ANIMATION_DURATION_MILLIS.milliseconds,
            localGestureManager?.getRegisteredGestureIndicator(gestureConfig)?.duration,
        )

        // Show indicator and verify built-in animation renders with tint color
        scope.launch { indicatorState.showIndicator() }
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(INDICATOR_ANIMATION_START_DELAY_MILLIS)
        rule.onNodeWithTag(TEST_TAG).captureToImage().assertContainsColor(tintColor)
    }

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    fun unknown_bound_gesture_falls_back_to_action_builtin_animation(
        @TestParameter gestureAction: TestParamGestureAction
    ) {
        val tintColor = Color.Yellow
        val sdkGestureInputManager =
            SdkGestureInputManagerMock(
                gestureForAction =
                    mapOf(
                        SDK_ACTION_PRIMARY to SDK_GESTURE_UNKNOWN,
                        SDK_ACTION_DISMISS to SDK_GESTURE_UNKNOWN,
                    ),
                hintDrawables =
                    mapOf(
                        SDK_GESTURE_DOUBLE_PINCH to testHintAvdDrawable(),
                        SDK_GESTURE_WRIST_TURN to testHintAvdDrawable(),
                    ),
            )
        val gestureConfig =
            OneHandedGestureConfiguration(action = gestureAction.action, gestureId = "key")
        val indicatorState = OneHandedGestureClickIndicatorState()
        var localGestureManager: OneHandedGestureManager? = null
        lateinit var scope: CoroutineScope
        rule.mainClock.autoAdvance = false
        rule.setContentWithTheme {
            scope = rememberCoroutineScope()
            MockSdkGestureInputManager(sdkGestureInputManager) {
                localGestureManager = LocalOneHandedGestureManager.current
                Box(Modifier.fillMaxSize().background(Color.White)) {
                    OneHandedGestureClickIndicator(
                        gestureConfiguration = gestureConfig,
                        state = indicatorState,
                        gestureIndicatorTint = tintColor,
                        modifier = Modifier.testTag(TEST_TAG),
                    ) {
                        Box(Modifier.size(OneHandedGestureIndicatorSize.Medium.size))
                    }
                }
            }
        }
        rule.waitForIdle()

        // Verify unknown bound gesture registers built-in duration for the action
        val expectedDuration =
            if (gestureAction.action == OneHandedGestureAction.Dismiss) {
                DISMISS_INDICATOR_ANIMATION_DURATION_MILLIS.milliseconds
            } else {
                PRIMARY_INDICATOR_ANIMATION_DURATION_MILLIS.milliseconds
            }
        assertEquals(
            expectedDuration,
            localGestureManager?.getRegisteredGestureIndicator(gestureConfig)?.duration,
        )

        // Show indicator and verify built-in animation renders with tint color
        scope.launch { indicatorState.showIndicator() }
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(INDICATOR_ANIMATION_START_DELAY_MILLIS)
        rule.onNodeWithTag(TEST_TAG).captureToImage().assertContainsColor(tintColor)
    }

    @Test
    fun reregistering_indicator_with_different_avd_duration_succeeds_after_dispose() {
        val sdkGestureInputManager = SdkGestureInputManagerMock()
        val gestureConfig =
            OneHandedGestureConfiguration(
                action = OneHandedGestureAction.Primary,
                gestureId = "reused_key",
            )
        var showIndicator by mutableStateOf(true)
        var showSecondIndicator by mutableStateOf(true)
        var localGestureManager: OneHandedGestureManager? = null
        rule.setContentWithTheme {
            MockSdkGestureInputManager(sdkGestureInputManager) {
                localGestureManager = LocalOneHandedGestureManager.current
                if (showIndicator) {
                    OneHandedGestureClickIndicator(
                        gestureConfiguration = gestureConfig,
                        state = remember { OneHandedGestureClickIndicatorState() },
                    ) {
                        Box(Modifier.size(OneHandedGestureIndicatorSize.Medium.size))
                    }
                }
                if (showSecondIndicator) {
                    OneHandedGestureClickIndicator(
                        gestureConfiguration = gestureConfig,
                        state = remember { OneHandedGestureClickIndicatorState() },
                    ) {
                        Box(Modifier.size(OneHandedGestureIndicatorSize.Medium.size))
                    }
                }
            }
        }
        rule.waitForIdle()

        // Verify initial registration uses built-in primary animation duration
        assertEquals(
            PRIMARY_INDICATOR_ANIMATION_DURATION_MILLIS.milliseconds,
            localGestureManager?.getRegisteredGestureIndicator(gestureConfig)?.duration,
        )

        // Disposing one of two indicators sharing the config keeps the registration
        // active.
        showSecondIndicator = false
        rule.waitForIdle()
        assertEquals(
            PRIMARY_INDICATOR_ANIMATION_DURATION_MILLIS.milliseconds,
            localGestureManager?.getRegisteredGestureIndicator(gestureConfig)?.duration,
        )

        // Disposing the last indicator removes the registration from the manager.
        showIndicator = false
        rule.waitForIdle()
        assertNull(localGestureManager?.getRegisteredGestureIndicator(gestureConfig))

        // Re-registering the same explicit configuration with a custom AVD (null duration)
        // succeeds without throwing IllegalArgumentException.
        sdkGestureInputManager.hintDrawables =
            mapOf(SDK_GESTURE_DOUBLE_PINCH to testHintAvdDrawable())
        showIndicator = true
        rule.waitForIdle()
        val reregisteredIndicator =
            localGestureManager?.getRegisteredGestureIndicator(gestureConfig)
        assertNotNull(reregisteredIndicator)
        assertNull(reregisteredIndicator.duration)
    }

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    fun custom_hint_avd_resets_to_start_frame_on_back_to_back_show_indicator() {
        val tintColor = Color.Yellow
        val sdkGestureInputManager =
            SdkGestureInputManagerMock(
                hintDrawables = mapOf(SDK_GESTURE_DOUBLE_PINCH to testHintAvdDrawable())
            )
        val gestureConfig =
            OneHandedGestureConfiguration(
                action = OneHandedGestureAction.Primary,
                gestureId = "key",
            )
        val indicatorState = OneHandedGestureClickIndicatorState()
        lateinit var scope: CoroutineScope
        rule.mainClock.autoAdvance = false
        rule.setContentWithTheme {
            scope = rememberCoroutineScope()
            MockSdkGestureInputManager(sdkGestureInputManager) {
                Box(Modifier.fillMaxSize().background(Color.White)) {
                    OneHandedGestureClickIndicator(
                        gestureConfiguration = gestureConfig,
                        state = indicatorState,
                        gestureIndicatorTint = tintColor,
                        modifier = Modifier.testTag(TEST_TAG),
                    ) {
                        Box(Modifier.size(OneHandedGestureIndicatorSize.Medium.size))
                    }
                }
            }
        }
        rule.waitForIdle()

        // First presentation: run to the end frame where the bar is on the right half.
        val firstJob = scope.launch { indicatorState.showIndicator() }
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(INDICATOR_ANIMATION_START_DELAY_MILLIS)
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()
        rule.waitUntil(timeoutMillis = 5_000L) {
            indicatorState.avdAnimationCompleted?.isCompleted == true
        }
        rule.mainClock.advanceTimeByFrame()
        val firstEndPixels = rule.onNodeWithTag(TEST_TAG).captureToImage().toPixelMap()
        assertThat(firstEndPixels.leftHalfFraction(tintColor)).isLessThan(0.15f)
        assertThat(firstEndPixels.rightHalfFraction(tintColor)).isGreaterThan(0.75f)

        // Cancel and immediately trigger showIndicator() again. Verify the AVD was reset
        // back to frame 0 (bar on the left half) rather than remaining on the end frame.
        firstJob.cancel()
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()
        scope.launch { indicatorState.showIndicator() }
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(INDICATOR_ANIMATION_START_DELAY_MILLIS - 50L)
        val secondStartPixels = rule.onNodeWithTag(TEST_TAG).captureToImage().toPixelMap()
        assertThat(secondStartPixels.leftHalfFraction(tintColor)).isGreaterThan(0.75f)
        assertThat(secondStartPixels.rightHalfFraction(tintColor)).isLessThan(0.15f)

        // Confirm it animates forward to the right half again.
        rule.mainClock.advanceTimeBy(50L)
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()
        rule.waitUntil(timeoutMillis = 5_000L) {
            indicatorState.avdAnimationCompleted?.isCompleted == true
        }
        rule.mainClock.advanceTimeByFrame()
        val secondEndPixels = rule.onNodeWithTag(TEST_TAG).captureToImage().toPixelMap()
        assertThat(secondEndPixels.leftHalfFraction(tintColor)).isLessThan(0.15f)
        assertThat(secondEndPixels.rightHalfFraction(tintColor)).isGreaterThan(0.75f)
    }

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    fun custom_hint_avd_reloads_when_configuration_changes() {
        val tintColor = Color.Yellow
        val sdkGestureInputManager =
            SdkGestureInputManagerMock(
                hintDrawables = mapOf(SDK_GESTURE_DOUBLE_PINCH to testHintAvdDrawable())
            )
        val gestureConfig =
            OneHandedGestureConfiguration(
                action = OneHandedGestureAction.Primary,
                gestureId = "key",
            )
        val indicatorState = OneHandedGestureClickIndicatorState()
        var packageContextCreations = 0
        var nightMode by mutableStateOf(false)
        lateinit var scope: CoroutineScope
        rule.mainClock.autoAdvance = false
        rule.setContentWithTheme {
            scope = rememberCoroutineScope()
            val baseContext = LocalContext.current
            val baseConfiguration = LocalConfiguration.current
            val countingContext =
                remember(baseContext) {
                    object : ContextWrapper(baseContext) {
                        override fun createPackageContext(
                            packageName: String,
                            flags: Int,
                        ): Context {
                            packageContextCreations++
                            return super.createPackageContext(packageName, flags)
                        }
                    }
                }
            val updatedConfiguration =
                remember(baseConfiguration, nightMode) {
                    Configuration(baseConfiguration).apply {
                        uiMode =
                            if (nightMode) {
                                (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
                                    Configuration.UI_MODE_NIGHT_YES
                            } else {
                                (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
                                    Configuration.UI_MODE_NIGHT_NO
                            }
                    }
                }
            CompositionLocalProvider(
                LocalContext provides countingContext,
                LocalConfiguration provides updatedConfiguration,
            ) {
                MockSdkGestureInputManager(sdkGestureInputManager) {
                    Box(Modifier.fillMaxSize().background(Color.White)) {
                        OneHandedGestureClickIndicator(
                            gestureConfiguration = gestureConfig,
                            state = indicatorState,
                            gestureIndicatorTint = tintColor,
                            modifier = Modifier.testTag(TEST_TAG),
                        ) {
                            Box(Modifier.size(OneHandedGestureIndicatorSize.Medium.size))
                        }
                    }
                }
            }
        }
        rule.waitForIdle()

        // Verify package context is created once on initial composition
        assertEquals(1, packageContextCreations)

        // Updating LocalConfiguration recreates wearResourcesContext and reloads the AVD.
        nightMode = true
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()
        assertEquals(2, packageContextCreations)

        // Show indicator and verify reloaded AVD start frame renders on the left half
        scope.launch { indicatorState.showIndicator() }
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(INDICATOR_ANIMATION_START_DELAY_MILLIS - 50L)
        val startPixels = rule.onNodeWithTag(TEST_TAG).captureToImage().toPixelMap()
        assertThat(startPixels.leftHalfFraction(tintColor)).isGreaterThan(0.75f)
        assertThat(startPixels.rightHalfFraction(tintColor)).isLessThan(0.15f)
    }

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    fun edge_case_hint_avd_plays_without_crashing_and_completes(
        @TestParameter edgeCase: EdgeCasePlaybackHintAvd
    ) {
        val tintColor = Color.Yellow
        val context = ApplicationProvider.getApplicationContext<Context>()
        val sdkGestureInputManager =
            SdkGestureInputManagerMock(
                hintDrawables = mapOf(SDK_GESTURE_DOUBLE_PINCH to edgeCase.toDrawable(context))
            )
        val gestureConfig =
            OneHandedGestureConfiguration(
                action = OneHandedGestureAction.Primary,
                gestureId = "edge_case_${edgeCase.name}",
            )
        val indicatorState = OneHandedGestureClickIndicatorState()
        var localGestureManager: OneHandedGestureManager? = null
        var completed = false
        lateinit var scope: CoroutineScope
        rule.mainClock.autoAdvance = false
        rule.setContentWithTheme {
            scope = rememberCoroutineScope()
            MockSdkGestureInputManager(sdkGestureInputManager) {
                localGestureManager = LocalOneHandedGestureManager.current
                Box(Modifier.fillMaxSize().background(Color.White)) {
                    OneHandedGestureClickIndicator(
                        gestureConfiguration = gestureConfig,
                        state = indicatorState,
                        gestureIndicatorTint = tintColor,
                        modifier = Modifier.testTag(TEST_TAG),
                    ) {
                        Box(Modifier.size(OneHandedGestureIndicatorSize.Medium.size))
                    }
                }
            }
        }
        rule.waitForIdle()

        // Verify indicator registered with expected duration for the edge-case AVD
        val registeredIndicator = localGestureManager?.getRegisteredGestureIndicator(gestureConfig)
        assertNotNull(registeredIndicator)
        if (edgeCase == EdgeCasePlaybackHintAvd.IntPvhMissingPropertyName) {
            // Platform VectorDrawable.VFullPath rejects null property names with NPE on API 35+
            // (triggering fallback to the built-in animation), while API <= 33 ignores the null
            // property name and plays the AVD without crashing.
            assertThat(registeredIndicator.duration)
                .isAnyOf(null, PRIMARY_INDICATOR_ANIMATION_DURATION_MILLIS.milliseconds)
        } else {
            assertNull(registeredIndicator.duration)
        }

        // Show indicator and verify start frame renders without crashing
        scope.launch {
            indicatorState.showIndicator()
            completed = true
        }
        rule.waitForIdle()
        // Verify start frame and playback do not crash, and that infinite/repeating AVDs complete
        // cleanly via MAX_CUSTOM_AVD_ANIMATION_DURATION_MILLIS timeout.
        rule.mainClock.advanceTimeBy(INDICATOR_ANIMATION_START_DELAY_MILLIS)
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()
        rule.onNodeWithTag(TEST_TAG).captureToImage().assertContainsColor(tintColor)

        // Advance past MAX_CUSTOM_AVD_ANIMATION_DURATION_MILLIS and verify completion
        rule.mainClock.advanceTimeBy(
            MAX_CUSTOM_AVD_ANIMATION_DURATION_MILLIS + POST_INDICATOR_ANIMATION_DELAY_MILLIS + 2000L
        )
        rule.runOnIdle {
            assertEquals(true, completed)
            assertEquals(gestureConfig.gestureId, sdkGestureInputManager.lastNotifiedGestureId)
        }
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private fun verifyFloatingIndicatorUsesCustomHintAvd(
        gestureConfig: OneHandedGestureConfiguration,
        activate: CoroutineScope.() -> Unit,
        isAvdCompleted: () -> Boolean,
        content: @Composable BoxScope.(tintColor: Color, containerColor: Color) -> Unit,
    ) {
        val tintColor = Color.Yellow
        val containerColor = Color.Blue
        val sdkGestureInputManager =
            SdkGestureInputManagerMock(
                hintDrawables = mapOf(SDK_GESTURE_DOUBLE_PINCH to testHintAvdDrawable())
            )
        var localGestureManager: OneHandedGestureManager? = null
        lateinit var scope: CoroutineScope
        rule.mainClock.autoAdvance = false
        rule.setContentWithTheme {
            scope = rememberCoroutineScope()
            MockSdkGestureInputManager(sdkGestureInputManager) {
                localGestureManager = LocalOneHandedGestureManager.current
                Box(Modifier.fillMaxSize().background(Color.White)) {
                    content(tintColor, containerColor)
                }
            }
        }
        rule.waitForIdle()

        // Verify floating indicator registered as overlay custom AVD (null duration)
        assertEquals(true, sdkGestureInputManager.lastHintIsOverlay)
        val registeredIndicator = localGestureManager?.getRegisteredGestureIndicator(gestureConfig)
        assertNotNull(registeredIndicator)
        assertNull(registeredIndicator.duration)

        // Activate indicator and verify AVD start frame (bar on left side of indicator)
        scope.activate()
        rule.waitForIdle()
        // Start of AVD (before active flips true): solid bar is on the left side of the indicator.
        rule.mainClock.advanceTimeBy(INDICATOR_ANIMATION_START_DELAY_MILLIS - 50L)
        val startImage = rule.onNodeWithTag(TEST_TAG).captureToImage()
        startImage.assertContainsColor(containerColor)
        startImage.assertContainsColor(tintColor)
        val startMeanX = startImage.toPixelMap().meanXOfColor(tintColor)

        // Start playback, wait for platform AnimatedVectorDrawable onAnimationEnd, and
        // verify bar moved right.
        rule.mainClock.advanceTimeBy(50L)
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()
        rule.waitUntil(timeoutMillis = 5_000L) { isAvdCompleted() }
        rule.mainClock.advanceTimeByFrame()
        val endImage = rule.onNodeWithTag(TEST_TAG).captureToImage()
        endImage.assertContainsColor(tintColor)
        val endMeanX = endImage.toPixelMap().meanXOfColor(tintColor)
        assertThat(endMeanX).isGreaterThan(startMeanX)
    }

    private fun testHintAvdDrawable(): GestureHintDrawable {
        val context = ApplicationProvider.getApplicationContext<Context>()
        return GestureHintDrawable(
            resourcesPackageName = context.packageName,
            drawableResId = androidx.wear.compose.material3.test.R.drawable.test_gesture_hint_avd,
        )
    }

    private fun PixelMap.leftHalfFraction(color: Color): Float =
        matchingColorFraction(xRange = 0 until width / 2, yRange = 0 until height, color = color)

    private fun PixelMap.rightHalfFraction(color: Color): Float =
        matchingColorFraction(
            xRange = (width / 2) until width,
            yRange = 0 until height,
            color = color,
        )

    private fun PixelMap.matchingColorFraction(
        xRange: IntRange,
        yRange: IntRange,
        color: Color,
    ): Float {
        var matched = 0
        var total = 0
        for (y in yRange) {
            for (x in xRange) {
                total++
                if (this[x, y] == color) {
                    matched++
                }
            }
        }
        return if (total == 0) 0f else matched.toFloat() / total
    }

    private fun PixelMap.meanXOfColor(color: Color): Float {
        var sumX = 0L
        var count = 0
        for (y in 0 until height) {
            for (x in 0 until width) {
                if (this[x, y] == color) {
                    sumX += x
                    count++
                }
            }
        }
        assertThat(count).isGreaterThan(0)
        return sumX.toFloat() / count
    }

    @RequiresApi(Build.VERSION_CODES.O)
    internal fun ComposeContentTestRule.verifyColors(
        activate: CoroutineScope.() -> Unit,
        expectedContentColor: Color,
        expectedContainerColor: Color? = null,
        content: @Composable BoxScope.() -> Unit,
    ) {
        val sdkGestureInputManager = SdkGestureInputManagerMock()
        val testBackgroundColor = Color.White
        lateinit var scope: CoroutineScope
        rule.mainClock.autoAdvance = false
        setContentWithTheme {
            scope = rememberCoroutineScope()
            MockSdkGestureInputManager(sdkGestureInputManager) {
                Box(Modifier.fillMaxSize().background(testBackgroundColor), content = content)
            }
        }

        scope.activate()
        rule.waitForIdle()
        // Advance alpha animation of gesture indicator. After this, gesture should be fully visible
        rule.mainClock.advanceTimeBy(INDICATOR_ANIMATION_START_DELAY_MILLIS)

        val image = onNodeWithTag(TEST_TAG).captureToImage()
        expectedContainerColor?.let { image.assertContainsColor(it) }
        image.assertContainsColor(expectedContentColor)
    }

    /**
     * Sets content with a single [oneHandedGesture] for [action] and waits until the gesture has
     * been announced for accessibility.
     */
    private fun setOneHandedGestureContent(
        sdkGestureInputManager: SdkGestureInputManager,
        action: OneHandedGestureAction,
        onGestureLabel: () -> String?,
    ) {
        rule.setContentWithTheme {
            MockSdkGestureInputManager(sdkGestureInputManager) {
                val gestureConfig = rememberOneHandedGestureConfiguration(action = action)
                Box(
                    Modifier.size(50.dp).oneHandedGesture(
                        gestureConfiguration = gestureConfig,
                        onGestureLabel = onGestureLabel(),
                    ) {}
                )
            }
        }
        rule.mainClock.advanceTimeBy(GESTURE_AVAILABLE_DELAY)
        rule.waitForIdle()
    }

    @Composable
    private fun GestureScrollIndicatorScreen(
        action: OneHandedGestureAction,
        indicatorState: OneHandedGestureScrollIndicatorState,
        label: String,
    ) {
        val scrollState = rememberTransformingLazyColumnState()
        val gestureConfig =
            rememberOneHandedGestureConfiguration(
                action = action,
                priority = OneHandedGesturePriority.Scrollable,
            )
        ScreenScaffold(
            scrollState = scrollState,
            scrollIndicator = {
                OneHandedGestureScrollIndicator(
                    gestureConfiguration = gestureConfig,
                    indicatorState = indicatorState,
                    scrollState = scrollState,
                )
            },
        ) {
            TransformingLazyColumn(state = scrollState, modifier = Modifier.fillMaxSize()) {
                items(20) { index -> Text("$label $index") }
            }
        }
    }

    @Composable
    private fun GestureButton(
        label: String,
        gestureId: String,
        action: OneHandedGestureAction = OneHandedGestureAction.Primary,
        onIndicatorShown: (() -> Unit)? = null,
        onGesture: () -> Unit = {},
    ) {
        val gestureConfig =
            rememberOneHandedGestureConfiguration(action = action, gestureId = gestureId)
        val indicatorState = remember { OneHandedGestureClickIndicatorState() }
        val coroutineScope = rememberCoroutineScope()
        Button(
            onClick = {},
            modifier =
                Modifier.oneHandedGesture(
                    gestureConfiguration = gestureConfig,
                    onGestureLabel = label,
                    onGestureAvailable = {
                        if (onIndicatorShown != null) {
                            coroutineScope.launch {
                                indicatorState.showIndicator()
                                onIndicatorShown()
                            }
                        }
                    },
                ) {
                    onGesture()
                },
        ) {
            if (onIndicatorShown != null) {
                OneHandedGestureClickIndicator(
                    gestureConfiguration = gestureConfig,
                    state = indicatorState,
                ) {
                    Text(label)
                }
            } else {
                Text(label)
            }
        }
    }

    /** Returns the expected accessibility text for a system-provided [gestureName]. */
    private fun systemGestureText(gestureName: String, onGestureLabel: String): String =
        ApplicationProvider.getApplicationContext<Context>()
            .getString(R.string.one_handed_gesture_accessibility_text, gestureName, onGestureLabel)

    /** Returns the expected accessibility text for a library fallback [stringId]. */
    private fun gestureText(stringId: Int, onGestureLabel: String): String =
        ApplicationProvider.getApplicationContext<Context>().getString(stringId, onGestureLabel)

    @Composable
    private fun MockSdkGestureInputManager(
        sdkGestureInputManager: SdkGestureInputManager,
        results: MutableMap<HapticFeedbackType, Int> = mutableMapOf(),
        displayMonitor: DisplayMonitor = remember { FakeDisplayMonitor() },
        content: @Composable () -> Unit,
    ) {
        val scope: CoroutineScope = rememberCoroutineScope()
        val haptic = hapticFeedback(collectResultsFromHapticFeedback(results))
        val gestureManager =
            remember(scope, sdkGestureInputManager, displayMonitor) {
                OneHandedGestureManagerImpl(
                    scope = scope,
                    gestureInputManager = sdkGestureInputManager,
                    displayMonitor = displayMonitor,
                )
            }

        CompositionLocalProvider(
            LocalOneHandedGestureManager provides gestureManager,
            LocalHapticFeedback provides haptic,
        ) {
            content()
        }
    }

    @Composable
    private fun InteractionSource.ListenForInteractions(onPressInteraction: (Offset) -> Unit = {}) {
        LaunchedEffect(this) {
            interactions.collect { interaction ->
                if (interaction is PressInteraction.Press) {
                    onPressInteraction(interaction.pressPosition)
                }
            }
        }
    }

    private class SdkGestureInputManagerMock(
        private val showIndicator: Boolean = true,
        /** Maps SDK gesture actions to the SDK gestures bound to them. */
        var gestureForAction: Map<Int, Int> =
            mapOf(
                SDK_ACTION_PRIMARY to SDK_GESTURE_DOUBLE_PINCH,
                SDK_ACTION_DISMISS to SDK_GESTURE_WRIST_TURN,
            ),
        /** Maps SDK gestures to their system-provided accessibility names. */
        private val gestureNames: Map<Int, CharSequence?> = emptyMap(),
        /** Maps SDK gestures to their system-provided hint drawable resources. */
        var hintDrawables: Map<Int, GestureHintDrawable?> = emptyMap(),
    ) : SdkGestureInputManager {
        override fun isAvailable(context: Context): Boolean = true

        override fun subscribeToSdkGestureAction(
            view: View,
            sdkGestureAction: Int,
            enabledInAmbient: Boolean,
            onGesture: (Int) -> Unit,
        ) {
            gestureConsumers[sdkGestureAction] = onGesture
        }

        override fun unsubscribeFromSdkGestureAction(view: View, sdkGestureAction: Int) {
            gestureConsumers.remove(sdkGestureAction)
        }

        override fun notifyGestureConsumed(gestureId: String, sdkGestureAction: Int) {}

        override fun shouldShowIndicator(
            gestureId: String,
            sdkGestureAction: Int,
            isOverlay: Boolean,
        ): Boolean {
            shouldShowIndicatorCount++
            return showIndicator
        }

        var shouldShowIndicatorCount = 0
        var notifyIndicatorShownCount = 0
        var lastNotifiedGestureId: String? = null
        var lastNotifiedSdkGestureAction: Int? = null
        var lastHintIsOverlay: Boolean? = null

        override fun notifyIndicatorShown(gestureId: String, sdkGestureAction: Int) {
            notifyIndicatorShownCount++
            lastNotifiedGestureId = gestureId
            lastNotifiedSdkGestureAction = sdkGestureAction
        }

        fun performGesture(sdkGestureAction: Int) {
            gestureConsumers[sdkGestureAction]?.invoke(sdkGestureAction)
        }

        fun isSubscribed(sdkGestureAction: Int): Boolean = sdkGestureAction in gestureConsumers

        override fun getGestureForAction(sdkGestureAction: Int, requireEnabled: Boolean): Int =
            gestureForAction[sdkGestureAction] ?: SDK_GESTURE_UNKNOWN

        override fun getGestureAccessibilityName(sdkGesture: Int): CharSequence? =
            gestureNames[sdkGesture]

        override fun getGestureHintDrawable(
            sdkGesture: Int,
            isOverlay: Boolean,
        ): GestureHintDrawable? {
            lastHintIsOverlay = isOverlay
            return hintDrawables[sdkGesture]
        }

        private val gestureConsumers = mutableMapOf<Int, (Int) -> Unit>()
    }

    /** [DisplayMonitor] whose display state is controlled by the test. */
    private class FakeDisplayMonitor(initiallyOn: Boolean = true) : DisplayMonitor {
        private val listeners = mutableListOf<() -> Unit>()

        val hasListeners: Boolean
            get() = listeners.isNotEmpty()

        override var isDisplayOn: Boolean = initiallyOn
            private set

        override fun registerDisplayOffHandler(handler: () -> Unit): () -> Unit {
            listeners.add(handler)
            return { listeners.remove(handler) }
        }

        fun setDisplayOn(isOn: Boolean) {
            isDisplayOn = isOn
            if (!isOn) {
                listeners.toList().forEach { it() }
            }
        }
    }

    private fun verifyShowIndicatorDelay(
        showIndicatorDelayMillis: Long?,
        expectedDelayMillis: Long,
    ) {
        var gestureAvailable = false
        val sdkGestureInputManager = SdkGestureInputManagerMock()
        rule.mainClock.autoAdvance = false
        rule.setContentWithTheme {
            MockSdkGestureInputManager(sdkGestureInputManager) {
                val gestureConfig =
                    rememberOneHandedGestureConfiguration(action = OneHandedGestureAction.Primary)
                val onGestureAvailable = { gestureAvailable = true }
                Box(
                    Modifier.size(50.dp)
                        .then(
                            if (showIndicatorDelayMillis == null) {
                                Modifier.oneHandedGesture(
                                    gestureConfiguration = gestureConfig,
                                    onGestureLabel = "click",
                                    onGestureAvailable = onGestureAvailable,
                                ) {}
                            } else {
                                Modifier.oneHandedGesture(
                                    gestureConfiguration = gestureConfig,
                                    onGestureLabel = "click",
                                    showIndicatorDelayMillis = showIndicatorDelayMillis,
                                    onGestureAvailable = onGestureAvailable,
                                ) {}
                            }
                        )
                )
            }
        }
        rule.waitForIdle()

        // Advance before delay elapses (when > 0) and verify gesture is not yet available
        if (expectedDelayMillis > 0) {
            rule.mainClock.advanceTimeBy(expectedDelayMillis - 100)
            rule.runOnIdle { assertEquals(false, gestureAvailable) }
        }

        // Advance past expected delay and verify gesture becomes available
        rule.mainClock.advanceTimeBy(200)
        rule.runOnIdle { assertEquals(true, gestureAvailable) }
    }

    private fun ViewInteraction.checkExists(): ViewInteraction =
        this.check(matches(withEffectiveVisibility(ViewMatchers.Visibility.VISIBLE)))

    private fun ViewInteraction.checkDoesNotExist(): ViewInteraction = this.check(doesNotExist())

    enum class TestParamScalingLazyListAnchorType(val type: ScalingLazyListAnchorType) {
        ItemStart(ScalingLazyListAnchorType.ItemStart),
        ItemCenter(ScalingLazyListAnchorType.ItemCenter),
    }

    /** System-provided gesture names that should be treated as missing. */
    enum class MissingGestureName(val value: String?) {
        Null(null),
        Empty(""),
        Whitespace(" "),
    }

    enum class TestParamGestureAction(val action: OneHandedGestureAction) {
        Primary(OneHandedGestureAction.Primary),
        Dismiss(OneHandedGestureAction.Dismiss),
    }

    enum class TestParamWrist(internal val orientation: WristOrientation) {
        LEFT_WRIST(WristOrientation.LEFT_WRIST_ROTATION_0),
        RIGHT_WRIST(WristOrientation.RIGHT_WRIST_ROTATION_0),
    }

    /** Missing or invalid system hint drawable configurations that must trigger fallback. */
    enum class InvalidHintDrawable {
        Null,
        NonExistentPackage,
        NonExistentResourceId,
        NonXmlDrawable,
        NonAvdVectorDrawable,
        NonVectorDrawableAvd,
        MissingDrawableAvd,
        InvalidAnimatorRefAvd,
        IncompatiblePathMorphAvd,
        SingleValueIncompatiblePathAvd,
        SingleValueCompatiblePathAvd,
        ColorWithFloatValueTypeAvd,
        FloatPvhMissingPropertyNameAvd;

        internal fun toDrawable(context: Context): GestureHintDrawable? =
            when (this) {
                Null -> null
                NonExistentPackage ->
                    GestureHintDrawable(
                        resourcesPackageName = "com.nonexistent.wear.sdk.resources",
                        drawableResId =
                            androidx.wear.compose.material3.test.R.drawable.test_gesture_hint_avd,
                    )
                NonExistentResourceId ->
                    GestureHintDrawable(
                        resourcesPackageName = context.packageName,
                        drawableResId = 0x7f999999,
                    )
                NonXmlDrawable ->
                    GestureHintDrawable(
                        resourcesPackageName = context.packageName,
                        drawableResId =
                            androidx.wear.compose.material3.test.R.drawable.backgroundimage1,
                    )
                NonAvdVectorDrawable ->
                    GestureHintDrawable(
                        resourcesPackageName = context.packageName,
                        drawableResId =
                            androidx.wear.compose.material3.test.R.drawable.test_non_avd_vector,
                    )
                NonVectorDrawableAvd ->
                    GestureHintDrawable(
                        resourcesPackageName = context.packageName,
                        drawableResId =
                            androidx.wear.compose.material3.test.R.drawable
                                .test_non_vector_drawable_hint_avd,
                    )
                MissingDrawableAvd ->
                    GestureHintDrawable(
                        resourcesPackageName = context.packageName,
                        drawableResId =
                            androidx.wear.compose.material3.test.R.drawable
                                .test_missing_drawable_hint_avd,
                    )
                InvalidAnimatorRefAvd ->
                    GestureHintDrawable(
                        resourcesPackageName = context.packageName,
                        drawableResId =
                            androidx.wear.compose.material3.test.R.drawable
                                .test_invalid_animator_ref_hint_avd,
                    )
                IncompatiblePathMorphAvd ->
                    GestureHintDrawable(
                        resourcesPackageName = context.packageName,
                        drawableResId =
                            androidx.wear.compose.material3.test.R.drawable
                                .test_incompatible_path_morph_hint_avd,
                    )
                SingleValueIncompatiblePathAvd ->
                    GestureHintDrawable(
                        resourcesPackageName = context.packageName,
                        drawableResId =
                            androidx.wear.compose.material3.test.R.drawable
                                .test_single_value_incompatible_path_hint_avd,
                    )
                SingleValueCompatiblePathAvd ->
                    GestureHintDrawable(
                        resourcesPackageName = context.packageName,
                        drawableResId =
                            androidx.wear.compose.material3.test.R.drawable
                                .test_single_value_compatible_path_hint_avd,
                    )
                ColorWithFloatValueTypeAvd ->
                    GestureHintDrawable(
                        resourcesPackageName = context.packageName,
                        drawableResId =
                            androidx.wear.compose.material3.test.R.drawable
                                .test_color_float_value_type_hint_avd,
                    )
                FloatPvhMissingPropertyNameAvd ->
                    GestureHintDrawable(
                        resourcesPackageName = context.packageName,
                        drawableResId =
                            androidx.wear.compose.material3.test.R.drawable
                                .test_pvh_missing_property_name_hint_avd,
                    )
            }
    }

    /** Edge-case AVDs that must play to completion without throwing or hanging during playback. */
    enum class EdgeCasePlaybackHintAvd {
        InfiniteDuration,
        ZeroDurationRepeating,
        IntPvhMissingPropertyName;

        internal fun toDrawable(context: Context): GestureHintDrawable =
            GestureHintDrawable(
                resourcesPackageName = context.packageName,
                drawableResId =
                    when (this) {
                        InfiniteDuration ->
                            androidx.wear.compose.material3.test.R.drawable.test_infinite_hint_avd
                        ZeroDurationRepeating ->
                            androidx.wear.compose.material3.test.R.drawable
                                .test_zero_duration_repeating_hint_avd
                        IntPvhMissingPropertyName ->
                            androidx.wear.compose.material3.test.R.drawable
                                .test_int_pvh_missing_property_name_hint_avd
                    },
            )
    }

    private companion object {
        const val GESTURE_AVAILABLE_DELAY = 3000L

        /* Copy from com.google.wear.input.GestureEvent class */
        const val SDK_ACTION_DISMISS = 2
        const val SDK_ACTION_PRIMARY = 1
        const val SDK_GESTURE_UNKNOWN = -1
        const val SDK_GESTURE_DOUBLE_PINCH = 1
        const val SDK_GESTURE_WRIST_TURN = 2
        // Any gesture without a library fallback string
        const val SDK_GESTURE_OTHER = 3
    }
}
