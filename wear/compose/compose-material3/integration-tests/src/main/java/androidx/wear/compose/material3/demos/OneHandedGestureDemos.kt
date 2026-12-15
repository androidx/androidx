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

package androidx.wear.compose.material3.demos

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onVisibilityChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.wear.compose.foundation.LocalScreenIsActive
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.itemsIndexed
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.integration.demos.common.ActivityDemo
import androidx.wear.compose.integration.demos.common.ComposableDemo
import androidx.wear.compose.integration.demos.common.Material3DemoCategory
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.Card
import androidx.wear.compose.material3.CardDefaults
import androidx.wear.compose.material3.ChildButton
import androidx.wear.compose.material3.FilledTonalButton
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.ListSubHeader
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.OutlinedButton
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.SurfaceTransformation
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.lazy.rememberTransformationSpec
import androidx.wear.compose.material3.lazy.transformedHeight
import androidx.wear.compose.material3.onehandedgesture.LocalOneHandedGestureEnabled
import androidx.wear.compose.material3.onehandedgesture.OneHandedGestureAction
import androidx.wear.compose.material3.onehandedgesture.OneHandedGestureClickIndicator
import androidx.wear.compose.material3.onehandedgesture.OneHandedGestureClickIndicatorState
import androidx.wear.compose.material3.onehandedgesture.OneHandedGestureDefaults
import androidx.wear.compose.material3.onehandedgesture.OneHandedGesturePriority
import androidx.wear.compose.material3.onehandedgesture.OneHandedGestureScrollIndicator
import androidx.wear.compose.material3.onehandedgesture.OneHandedGestureScrollIndicatorState
import androidx.wear.compose.material3.onehandedgesture.oneHandedGesture
import androidx.wear.compose.material3.onehandedgesture.rememberOneHandedGestureConfiguration
import androidx.wear.compose.material3.samples.AlertDialogWithConfirmAndDismissGestureDisabledSample
import androidx.wear.compose.material3.samples.AlertDialogWithEdgeButtonOneHandedGestureSample
import androidx.wear.compose.material3.samples.AppCardContentWithOneHandedGestureSample
import androidx.wear.compose.material3.samples.ButtonContentWithOneHandedGestureSample
import androidx.wear.compose.material3.samples.CompactButtonContentWithOneHandedGestureSample
import androidx.wear.compose.material3.samples.OneHandedGestureButtonInAmbientSample
import androidx.wear.compose.material3.samples.OneHandedGestureButtonSample
import androidx.wear.compose.material3.samples.OneHandedGestureDisableButtonSample
import androidx.wear.compose.material3.samples.OneHandedGestureHorizontalPagerSample
import androidx.wear.compose.material3.samples.OneHandedGestureScalingLazyColumnSample
import androidx.wear.compose.material3.samples.OneHandedGestureScalingLazyColumnScrollToNextItemSample
import androidx.wear.compose.material3.samples.OneHandedGestureTransformingLazyColumnSample
import androidx.wear.compose.material3.samples.OneHandedGestureTransformingLazyColumnScrollFractionSample
import androidx.wear.compose.material3.samples.OneHandedGestureTransformingLazyColumnScrollToNextItemSample
import androidx.wear.compose.material3.samples.OneHandedGestureVerticalPagerSample
import androidx.wear.compose.material3.samples.OneHandedGestureVisibilitySample
import androidx.wear.compose.material3.samples.TitleCardContentWithOneHandedGestureSample
import androidx.wear.compose.material3.samples.icons.FavoriteIcon
import androidx.wear.compose.navigation.SwipeDismissableNavHost
import androidx.wear.compose.navigation.composable
import androidx.wear.compose.navigation.rememberSwipeDismissableNavController
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

val OneHandedGestureDemos =
    listOf(
        ComposableDemo("Button") { OneHandedGestureButtonSample() },
        ComposableDemo("Button in ambient") { OneHandedGestureButtonInAmbientSample() },
        ComposableDemo("Button with looping indicator") {
            OneHandedGestureButtonLoopingIndicatorDemo()
        },
        ComposableDemo("Enable/Disable Gestures") { OneHandedGestureDisableButtonSample() },
        ComposableDemo("TLC scrollDown with EdgeButton") {
            OneHandedGestureTransformingLazyColumnSample()
        },
        ComposableDemo("SLC scrollDown with EdgeButton") {
            OneHandedGestureScalingLazyColumnSample()
        },
        ComposableDemo("TLC scrollToNextItem with EdgeButton") {
            OneHandedGestureTransformingLazyColumnScrollToNextItemSample()
        },
        ComposableDemo("SLC scrollToNextItem with EdgeButton") {
            OneHandedGestureScalingLazyColumnScrollToNextItemSample()
        },
        ComposableDemo("TransformingLazyColumn with Button") {
            OneHandedGestureTransformingLazyColumnWithButtonDemo()
        },
        ComposableDemo("TLC with Button visibility threshold") {
            OneHandedGestureVisibilitySample()
        },
        ComposableDemo("TLC scrollDown by 80%") {
            OneHandedGestureTransformingLazyColumnScrollFractionSample()
        },
        ComposableDemo("Multi-gesture scrolling list") {
            OneHandedGestureMultiGestureListDemo()
        },
        ComposableDemo("Horizontal Pager") { OneHandedGestureHorizontalPagerSample() },
        ComposableDemo("Vertical Pager") { OneHandedGestureVerticalPagerSample() },
        ComposableDemo("Two Buttons with the same priority") {
            OneHandedGestureTwoButtonsSamePriorityDemo()
        },
        ComposableDemo("Primary/Dismiss Buttons") { OneHandedGesturePrimaryDismissButtons() },
        ActivityDemo(
            "SwipeDismissableNavHost",
            OneHandedGestureSwipeDismissableNavHostDemoActivity::class,
        ),
        Material3DemoCategory(
            "Alert Dialogs",
            listOf(
                ComposableDemo("Edge button with gesture") {
                    AlertDialogWithEdgeButtonOneHandedGestureSample()
                },
                ComposableDemo("Confirm gesture disabled") {
                    AlertDialogWithConfirmAndDismissGestureDisabledSample()
                },
            ),
        ),
        Material3DemoCategory(
            "Multi-slot Cards",
            listOf(
                ComposableDemo("App Card") { AppCardContentWithOneHandedGestureSample() },
                ComposableDemo("Title Card") { TitleCardContentWithOneHandedGestureSample() },
            ),
        ),
        Material3DemoCategory(
            "Multi-slot Buttons",
            listOf(
                ComposableDemo("Filled Button") { ButtonContentWithOneHandedGestureSample() },
                ComposableDemo("Filled Tonal Button") { OHGTonalButtonDemo() },
                ComposableDemo("Outlined Button") { OHGOutlinedButtonDemo() },
                ComposableDemo("Child Button") { OHGChildButtonDemo() },
                ComposableDemo("Compact Button") {
                    CompactButtonContentWithOneHandedGestureSample()
                },
            ),
        ),
    )

@Composable
fun OneHandedGestureButtonLoopingIndicatorDemo() {
    var isAlarmRinging by remember { mutableStateOf(true) }
    var statusText by remember { mutableStateOf("Alarm ringing") }

    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(statusText, textAlign = TextAlign.Center)
        if (isAlarmRinging) {
            val gesturesEnabled = LocalOneHandedGestureEnabled.current
            val screenIsActive = LocalScreenIsActive.current
            var gestureAvailable by
                remember(gesturesEnabled, screenIsActive) { mutableStateOf(false) }
            val interactionSource = remember { MutableInteractionSource() }
            val gestureConfig =
                rememberOneHandedGestureConfiguration(action = OneHandedGestureAction.Primary)
            val indicatorState = remember { OneHandedGestureClickIndicatorState() }
            val onAnswer = {
                isAlarmRinging = false
                statusText = "Alarm answered"
            }

            // Stop the simulated alarm after 14 seconds (enough for 3 full hint animations with
            // 3-second pauses) if it is not answered.
            LaunchedEffect(Unit) {
                delay(14_000L)
                isAlarmRinging = false
                statusText = "Alarm timed out"
            }

            // Repeat the gesture indicator with a 3-second pause between animations until the
            // alarm stops, pausing while the lifecycle is below STARTED.
            if (gestureAvailable) {
                val lifecycleOwner = LocalLifecycleOwner.current
                LaunchedEffect(indicatorState, lifecycleOwner) {
                    lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                        while (isActive) {
                            indicatorState.showIndicator()
                            delay(3_000L)
                        }
                    }
                }
            }

            Button(
                onClick = onAnswer,
                interactionSource = interactionSource,
                modifier =
                    Modifier.fillMaxWidth()
                        .oneHandedGesture(
                            gestureConfiguration = gestureConfig,
                            interactionSource = interactionSource,
                            onGestureLabel = "answer the alarm",
                            onGestureAvailable = { gestureAvailable = true },
                            onGesture = onAnswer,
                        ),
            ) {
                OneHandedGestureClickIndicator(gestureConfig, indicatorState) {
                    Text(
                        "Answer",
                        modifier = Modifier.fillMaxWidth(),
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

@Composable
fun OneHandedGestureTwoButtonsSamePriorityDemo() {
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        repeat(2) { idx ->
            var label by remember { mutableStateOf("Gesturable Button $idx") }

            OneHandedGestureButton(
                gestureLabel = "activate the button",
                onClick = { label = "Clicked/Gestured $idx" },
            ) {
                Text(label)
            }
        }
    }
}

@Composable
fun OneHandedGesturePrimaryDismissButtons() {
    var primaryLabel by remember { mutableStateOf("Confirm") }
    val primaryOnClick = { primaryLabel = "Confirmed" }
    val primaryInteractionSource = remember { MutableInteractionSource() }

    var dismissLabel by remember { mutableStateOf("Dismiss") }
    val dismissOnClick = { dismissLabel = "Dismissed" }
    val dismissInteractionSource = remember { MutableInteractionSource() }

    val coroutineScope = rememberCoroutineScope()

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("Both gestures")
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val primaryGestureConfig =
                    rememberOneHandedGestureConfiguration(action = OneHandedGestureAction.Primary)
                val primaryIndicatorState = remember { OneHandedGestureClickIndicatorState() }
                val dismissGestureConfig =
                    rememberOneHandedGestureConfiguration(action = OneHandedGestureAction.Dismiss)
                val dismissIndicatorState = remember { OneHandedGestureClickIndicatorState() }
                Button(
                    onClick = dismissOnClick,
                    interactionSource = dismissInteractionSource,
                    modifier =
                        Modifier.oneHandedGesture(
                            gestureConfiguration = dismissGestureConfig,
                            interactionSource = dismissInteractionSource,
                            onGestureLabel = "dismiss",
                            onGestureAvailable = {
                                coroutineScope.launch { dismissIndicatorState.showIndicator() }
                            },
                            onGesture = dismissOnClick,
                        ),
                ) {
                    OneHandedGestureClickIndicator(dismissGestureConfig, dismissIndicatorState) {
                        Text(dismissLabel)
                    }
                }
                Spacer(modifier = Modifier.width(8.dp))
                Button(
                    onClick = primaryOnClick,
                    interactionSource = primaryInteractionSource,
                    modifier =
                        Modifier.oneHandedGesture(
                            gestureConfiguration = primaryGestureConfig,
                            interactionSource = primaryInteractionSource,
                            onGestureLabel = "confirm",
                            onGestureAvailable = {
                                coroutineScope.launch { primaryIndicatorState.showIndicator() }
                            },
                            onGesture = primaryOnClick,
                        ),
                ) {
                    OneHandedGestureClickIndicator(primaryGestureConfig, primaryIndicatorState) {
                        Text(primaryLabel)
                    }
                }
            }
        }
    }
}

@Composable
fun OneHandedGestureSwipeDismissableNavHostDemo() {
    val navController = rememberSwipeDismissableNavController()
    SwipeDismissableNavHost(navController = navController, startDestination = "first") {
        composable("first") {
            Column(
                modifier = Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text("First screen")
                Spacer(Modifier.height(4.dp))
                OneHandedGestureButton(
                    gestureLabel = "move to the second screen",
                    onClick = { navController.navigate("second") },
                ) {
                    Text("Go to Second screen")
                }
            }
        }
        composable("second") {
            Column(
                modifier = Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text("Second screen")
                Spacer(Modifier.height(4.dp))
                OneHandedGestureButton(
                    gestureLabel = "move to the first screen",
                    onClick = { navController.popBackStack() },
                ) {
                    Text("Go to Previous screen")
                }
            }
        }
    }
}

@Composable
fun OneHandedGestureTransformingLazyColumnWithButtonDemo() {
    var buttonText by remember { mutableStateOf("Gesture me") }
    val onClick = { buttonText = "Gestured" }
    val scrollState = rememberTransformingLazyColumnState()
    val scrollGestureConfig =
        rememberOneHandedGestureConfiguration(
            action = OneHandedGestureAction.Primary,
            priority = OneHandedGesturePriority.Scrollable,
        )
    val scrollIndicatorState =
        remember(scrollGestureConfig) { OneHandedGestureScrollIndicatorState() }
    val coroutineScope = rememberCoroutineScope()

    ScreenScaffold(
        scrollState = scrollState,
        scrollIndicator = {
            OneHandedGestureScrollIndicator(
                gestureConfiguration = scrollGestureConfig,
                indicatorState = scrollIndicatorState,
                scrollState = scrollState,
                modifier = Modifier.align(Alignment.CenterEnd),
            )
        },
    ) { contentPadding ->
        TransformingLazyColumn(
            state = scrollState,
            contentPadding = contentPadding,
            modifier =
                Modifier.fillMaxSize()
                    .oneHandedGesture(
                        gestureConfiguration = scrollGestureConfig,
                        onGestureLabel = "scroll",
                        onGestureAvailable = {
                            coroutineScope.launch { scrollIndicatorState.showIndicator() }
                        },
                        onGesture = { OneHandedGestureDefaults.scrollDown(scrollState) },
                    ),
        ) {
            items(10) { Text("Item $it") }
            item {
                var buttonVisible by remember { mutableStateOf(false) }
                val buttonInteractionSource = remember { MutableInteractionSource() }
                val buttonGestureConfig =
                    rememberOneHandedGestureConfiguration(
                        action = OneHandedGestureAction.Primary,
                        priority = OneHandedGesturePriority.Clickable,
                    )
                val buttonIndicatorState = remember { OneHandedGestureClickIndicatorState() }
                Button(
                    onClick = onClick,
                    interactionSource = buttonInteractionSource,
                    modifier =
                        Modifier.onVisibilityChanged { buttonVisible = it } then
                            if (buttonVisible) {
                                // Apply the one-handed gesture modifier only when the button is
                                // visible
                                Modifier.oneHandedGesture(
                                    gestureConfiguration = buttonGestureConfig,
                                    interactionSource = buttonInteractionSource,
                                    onGestureLabel = "click",
                                    onGestureAvailable = {
                                        coroutineScope.launch {
                                            buttonIndicatorState.showIndicator()
                                        }
                                    },
                                    onGesture = onClick,
                                )
                            } else {
                                Modifier
                            },
                ) {
                    OneHandedGestureClickIndicator(buttonGestureConfig, buttonIndicatorState) {
                        Text(buttonText)
                    }
                }
            }
        }
    }
}

@Composable
fun OneHandedGestureMultiGestureListDemo() {
    val notifications = remember { NotificationItem.all.take(10) }
    val scrollState = rememberTransformingLazyColumnState()
    val transformationSpec = rememberTransformationSpec()
    val coroutineScope = rememberCoroutineScope()

    val scrollGestureConfig =
        rememberOneHandedGestureConfiguration(
            action = OneHandedGestureAction.Dismiss,
            priority = OneHandedGesturePriority.Scrollable,
        )
    val scrollIndicatorState =
        remember(scrollGestureConfig) { OneHandedGestureScrollIndicatorState() }

    // Account for the ListHeader and ListSubHeader at indices 0 and 1.
    val selectedCardIndex by remember {
        derivedStateOf { (scrollState.anchorItemIndex - 2).coerceIn(0, notifications.lastIndex) }
    }
    var showClickIndicator by remember { mutableStateOf(true) }
    var scrollIndicatorJob by remember { mutableStateOf<Job?>(null) }

    val defaultCardColors = CardDefaults.cardColors()
    val flashingCardColors =
        CardDefaults.cardColors(
            containerColor = defaultCardColors.titleColor,
            contentColor = defaultCardColors.containerColor,
            titleColor = defaultCardColors.containerColor,
            subtitleColor = defaultCardColors.containerColor,
        )

    ScreenScaffold(
        scrollState = scrollState,
        scrollIndicator = {
            OneHandedGestureScrollIndicator(
                gestureConfiguration = scrollGestureConfig,
                indicatorState = scrollIndicatorState,
                scrollState = scrollState,
                modifier = Modifier.align(Alignment.CenterEnd),
            )
        },
    ) { contentPadding ->
        TransformingLazyColumn(
            state = scrollState,
            contentPadding = contentPadding,
            modifier =
                Modifier.fillMaxSize()
                    .oneHandedGesture(
                        gestureConfiguration = scrollGestureConfig,
                        onGestureLabel = "scroll to next item",
                        onGestureAvailable = {
                            if (scrollIndicatorJob?.isActive != true) {
                                scrollIndicatorJob = coroutineScope.launch {
                                    try {
                                        scrollIndicatorState.showIndicator()
                                    } finally {
                                        scrollIndicatorJob = null
                                    }
                                }
                            }
                        },
                        onGesture = {
                            OneHandedGestureDefaults.scrollDownToNextItem(scrollState)
                        },
                    ),
        ) {
            item {
                ListHeader(
                    transformation = SurfaceTransformation(transformationSpec),
                    modifier = Modifier.transformedHeight(this, transformationSpec).animateItem(),
                ) {
                    Text("Notifications")
                }
            }
            item {
                ListSubHeader(
                    transformation = SurfaceTransformation(transformationSpec),
                    modifier = Modifier.transformedHeight(this, transformationSpec).animateItem(),
                ) {
                    Text("wrist-turn to scroll, double-pinch to select")
                }
            }
            itemsIndexed(notifications) { index, notification ->
                val isSelected = index == selectedCardIndex
                var flashTrigger by remember { mutableIntStateOf(0) }
                var isFlashing by remember { mutableStateOf(false) }

                if (flashTrigger > 0) {
                    LaunchedEffect(flashTrigger) {
                        isFlashing = true
                        delay(500)
                        isFlashing = false
                    }
                }

                val onClick: () -> Unit = remember { { flashTrigger++ } }
                val cardInteractionSource = remember { MutableInteractionSource() }
                val cardGestureConfig =
                    rememberOneHandedGestureConfiguration(
                        action = OneHandedGestureAction.Primary,
                        gestureId = "multi_gesture_card_$index",
                        priority = OneHandedGesturePriority.Clickable,
                    )
                val cardIndicatorState = remember { OneHandedGestureClickIndicatorState() }
                val cardColors = if (isFlashing) flashingCardColors else defaultCardColors

                Card(
                    onClick = onClick,
                    colors = cardColors,
                    border = if (isSelected) BorderStroke(2.dp, Color.Yellow) else null,
                    interactionSource = cardInteractionSource,
                    transformation = SurfaceTransformation(transformationSpec),
                    modifier =
                        Modifier.minimumVerticalContentPadding(
                                CardDefaults.minimumVerticalListContentPadding
                            )
                            .transformedHeight(this, transformationSpec)
                            .animateItem()
                            .then(
                                if (isSelected && !scrollState.isScrollInProgress) {
                                    Modifier.oneHandedGesture(
                                        gestureConfiguration = cardGestureConfig,
                                        onGestureLabel = "activate ${notification.title}",
                                        showIndicatorDelayMillis =
                                            OneHandedGestureDefaults.ShowIndicatorDelayMillis +
                                                100L,
                                        interactionSource = cardInteractionSource,
                                        onGestureAvailable = {
                                            if (showClickIndicator) {
                                                coroutineScope.launch {
                                                    scrollIndicatorJob?.let { job ->
                                                        job.join()
                                                        delay(1000)
                                                    }
                                                    if (
                                                        showClickIndicator &&
                                                            selectedCardIndex == index &&
                                                            !scrollState.isScrollInProgress
                                                    ) {
                                                        showClickIndicator = false
                                                        cardIndicatorState.showIndicator()
                                                    }
                                                }
                                            }
                                        },
                                        onGesture = onClick,
                                    )
                                } else {
                                    Modifier
                                }
                            ),
                ) {
                    OneHandedGestureClickIndicator(
                        gestureConfiguration = cardGestureConfig,
                        state = cardIndicatorState,
                        gestureIndicatorTint = cardColors.titleColor,
                    ) {
                        CardDefaults.TitleCardContent(
                            title = {
                                Text(
                                    notification.title,
                                    fontWeight = FontWeight.Bold,
                                    style = MaterialTheme.typography.labelLarge,
                                    maxLines = 1,
                                )
                            },
                            subtitle = { Text(notification.body) },
                            colors = cardColors,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun OneHandedGestureButton(
    gestureLabel: String,
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val gestureConfig =
        rememberOneHandedGestureConfiguration(action = OneHandedGestureAction.Primary)
    val indicatorState = remember { OneHandedGestureClickIndicatorState() }
    val coroutineScope = rememberCoroutineScope()

    Button(
        onClick = onClick,
        interactionSource = interactionSource,
        modifier =
            Modifier.oneHandedGesture(
                gestureConfiguration = gestureConfig,
                interactionSource = interactionSource,
                onGestureLabel = gestureLabel,
                onGestureAvailable = { coroutineScope.launch { indicatorState.showIndicator() } },
                onGesture = onClick,
            ),
    ) {
        OneHandedGestureClickIndicator(
            gestureConfiguration = gestureConfig,
            state = indicatorState,
            content = content,
        )
    }
}

@Composable
fun OHGTonalButtonDemo() {
    var label by remember { mutableStateOf("Tonal Button") }
    val onClick = { label = "Gestured" }
    val interactionSource = remember { MutableInteractionSource() }
    val gestureConfig =
        rememberOneHandedGestureConfiguration(action = OneHandedGestureAction.Primary)
    val indicatorState = remember { OneHandedGestureClickIndicatorState() }
    val coroutineScope = rememberCoroutineScope()

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        FilledTonalButton(
            onClick = onClick,
            interactionSource = interactionSource,
            modifier =
                Modifier.oneHandedGesture(
                    gestureConfiguration = gestureConfig,
                    onGestureLabel = "click",
                    interactionSource = interactionSource,
                    onGestureAvailable = {
                        coroutineScope.launch { indicatorState.showIndicator() }
                    },
                    onGesture = onClick,
                ),
        ) {
            OneHandedGestureClickIndicator(
                gestureConfiguration = gestureConfig,
                state = indicatorState,
                gestureIndicatorTint = MaterialTheme.colorScheme.onSurfaceVariant,
            ) {
                ButtonDefaults.Content(
                    secondaryLabel = { Text("Secondary Label") },
                    icon = { FavoriteIcon(ButtonDefaults.IconSize) },
                    colors = ButtonDefaults.filledTonalButtonColors(),
                    label = { Text(label) },
                )
            }
        }
    }
}

@Composable
fun OHGOutlinedButtonDemo() {
    var label by remember { mutableStateOf("Outlined Button") }
    val onClick = { label = "Gestured" }
    val interactionSource = remember { MutableInteractionSource() }
    val gestureConfig =
        rememberOneHandedGestureConfiguration(action = OneHandedGestureAction.Primary)
    val indicatorState = remember { OneHandedGestureClickIndicatorState() }
    val coroutineScope = rememberCoroutineScope()

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        OutlinedButton(
            onClick = onClick,
            interactionSource = interactionSource,
            modifier =
                Modifier.oneHandedGesture(
                    gestureConfiguration = gestureConfig,
                    onGestureLabel = "click",
                    interactionSource = interactionSource,
                    onGestureAvailable = {
                        coroutineScope.launch { indicatorState.showIndicator() }
                    },
                    onGesture = onClick,
                ),
        ) {
            OneHandedGestureClickIndicator(
                gestureConfiguration = gestureConfig,
                state = indicatorState,
                gestureIndicatorTint = MaterialTheme.colorScheme.primary,
            ) {
                ButtonDefaults.Content(
                    secondaryLabel = { Text("Secondary Label") },
                    icon = { FavoriteIcon(ButtonDefaults.IconSize) },
                    colors = ButtonDefaults.outlinedButtonColors(),
                    label = { Text(label) },
                )
            }
        }
    }
}

@Composable
fun OHGChildButtonDemo() {
    var label by remember { mutableStateOf("Child Button") }
    val onClick = { label = "Gestured" }
    val interactionSource = remember { MutableInteractionSource() }
    val gestureConfig =
        rememberOneHandedGestureConfiguration(action = OneHandedGestureAction.Primary)
    val indicatorState = remember { OneHandedGestureClickIndicatorState() }
    val coroutineScope = rememberCoroutineScope()

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        ChildButton(
            onClick = onClick,
            interactionSource = interactionSource,
            modifier =
                Modifier.oneHandedGesture(
                    gestureConfiguration = gestureConfig,
                    onGestureLabel = "click",
                    interactionSource = interactionSource,
                    onGestureAvailable = {
                        coroutineScope.launch { indicatorState.showIndicator() }
                    },
                    onGesture = onClick,
                ),
        ) {
            OneHandedGestureClickIndicator(
                gestureConfiguration = gestureConfig,
                state = indicatorState,
                gestureIndicatorTint = MaterialTheme.colorScheme.onSurface,
            ) {
                ButtonDefaults.Content(
                    secondaryLabel = { Text("Secondary Label") },
                    icon = { FavoriteIcon(ButtonDefaults.IconSize) },
                    colors = ButtonDefaults.childButtonColors(),
                    label = { Text(label) },
                )
            }
        }
    }
}
