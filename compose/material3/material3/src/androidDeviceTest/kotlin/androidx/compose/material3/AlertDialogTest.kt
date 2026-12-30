/*
 * Copyright 2021 The Android Open Source Project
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

import android.hardware.input.InputManager
import android.os.Build
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material3.tokens.TextButtonTokens
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.testutils.assertContainsColor
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.IntrinsicMeasurable
import androidx.compose.ui.layout.IntrinsicMeasureScope
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.test.assertIsEqualTo
import androidx.compose.ui.test.assertLeftPositionInRootIsEqualTo
import androidx.compose.ui.test.assertTopPositionInRootIsEqualTo
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import androidx.core.content.ContextCompat.getSystemService
import androidx.test.filters.LargeTest
import androidx.test.filters.SdkSuppress
import com.google.common.base.Joiner.on
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock

@LargeTest
@RunWith(Parameterized::class)
@SdkSuppress(minSdkVersion = Build.VERSION_CODES.P)
class AlertDialogTest(private val isAlertDialogStylingFixEnabled: Boolean) {

    @get:Rule val rule = createComposeRule()
    @get:Rule val dialogStylingRule = alertDialogStylingFixRule(isAlertDialogStylingFixEnabled)

    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "isAlertDialogStylingFixEnabled-{0}")
        fun parameters(): Collection<Array<Any>> = listOf(arrayOf(true), arrayOf(false))
    }

    @Test
    fun customStyleProperties_shouldApply() {
        var buttonContentColor = Color.Unspecified
        var expectedButtonContentColor = Color.Unspecified
        var iconContentColor = Color.Unspecified
        var titleContentColor = Color.Unspecified
        var textContentColor = Color.Unspecified
        rule.setContent {
            AlertDialog(
                onDismissRequest = {},
                modifier = Modifier.border(10.dp, Color.Blue),
                icon = {
                    Icon(Icons.Filled.Favorite, contentDescription = null)
                    iconContentColor = LocalContentColor.current
                },
                title = {
                    Text(text = "Title")
                    titleContentColor = LocalContentColor.current
                },
                text = {
                    Text("Text")
                    textContentColor = LocalContentColor.current
                },
                confirmButton = {
                    TextButton(onClick = { /* doSomething() */ }) {
                        Text("Confirm")
                        buttonContentColor = LocalContentColor.current
                        expectedButtonContentColor = TextButtonTokens.LabelTextColor.value
                    }
                },
                containerColor = Color.Yellow,
                tonalElevation = 0.dp,
                iconContentColor = Color.Green,
                titleContentColor = Color.Magenta,
                textContentColor = Color.DarkGray,
            )
        }
        rule.waitForIdle()
        // Assert background
        rule
            .onNode(isDialog())
            .captureToImage()
            .assertContainsColor(Color.Yellow) // Background
            .assertContainsColor(Color.Blue) // Modifier border

        // Assert content colors
        rule.runOnIdle {
            assertThat(buttonContentColor).isEqualTo(expectedButtonContentColor)
            assertThat(iconContentColor).isEqualTo(Color.Green)
            assertThat(titleContentColor).isEqualTo(Color.Magenta)
            assertThat(textContentColor).isEqualTo(Color.DarkGray)
        }
    }

    /** Ensure that Dialogs don't press up against the edges of the screen. */
    @Test
    fun alertDialog_doesNotConsumeFullScreenWidth() {
        val dialogWidthCh = Channel<Int>(Channel.CONFLATED)
        var maxDialogWidth = 0
        var screenWidth = 0
        rule.setContent {
            val density = LocalDensity.current
            screenWidth = LocalWindowInfo.current.containerSize.width
            with(density) { maxDialogWidth = DialogMaxWidth.roundToPx() }

            AlertDialog(
                modifier =
                    Modifier.onSizeChanged { dialogWidthCh.trySend(it.width) }.fillMaxWidth(),
                onDismissRequest = {},
                title = { Text(text = "Title") },
                text = {
                    Text(
                        "This area typically contains the supportive text " +
                            "which presents the details regarding the Dialog's purpose."
                    )
                },
                confirmButton = {
                    TextButton(onClick = { /* doSomething() */ }) { Text("Confirm") }
                },
                dismissButton = {
                    TextButton(onClick = { /* doSomething() */ }) { Text("Dismiss") }
                },
            )
        }

        runBlocking {
            val dialogWidth = withTimeout(5_000) { dialogWidthCh.receive() }
            assertThat(dialogWidth).isLessThan(maxDialogWidth)
            assertThat(dialogWidth).isLessThan(screenWidth)
        }
    }

    /** Ensure that a dialog with custom content don't press up against the edges of the screen. */
    @OptIn(ExperimentalMaterial3Api::class)
    @Test
    fun basicAlertDialog_customContentDoesNotConsumeFullScreenWidth() {
        val dialogWidthCh = Channel<Int>(Channel.CONFLATED)
        var maxDialogWidth = 0
        var screenWidth = 0
        rule.setContent {
            val density = LocalDensity.current
            screenWidth = LocalWindowInfo.current.containerSize.width
            with(density) { maxDialogWidth = DialogMaxWidth.roundToPx() }

            BasicAlertDialog(onDismissRequest = {}) {
                Surface(
                    modifier =
                        Modifier.onSizeChanged { dialogWidthCh.trySend(it.width) }
                            .wrapContentHeight()
                            .fillMaxWidth()
                ) {
                    Text(
                        text =
                            "This area typically contains the supportive text " +
                                "which presents the details regarding the Dialog's purpose."
                    )
                }
            }
        }
        runBlocking {
            val dialogWidth = withTimeout(5_000) { dialogWidthCh.receive() }
            assertThat(dialogWidth).isLessThan(maxDialogWidth)
            assertThat(dialogWidth).isLessThan(screenWidth)
        }
    }

    /** Ensure the Dialog's min width. */
    @Test
    fun alertDialog_minWidth() {
        val dialogWidthCh = Channel<Int>(Channel.CONFLATED)
        var minDialogWidth = 0
        rule.setContent {
            with(LocalDensity.current) { minDialogWidth = DialogMinWidth.roundToPx() }
            AlertDialog(
                modifier = Modifier.onSizeChanged { dialogWidthCh.trySend(it.width) },
                onDismissRequest = {},
                title = { Text(text = "Title") },
                text = { Text("Short") },
                confirmButton = {
                    TextButton(onClick = { /* doSomething() */ }) { Text("Confirm") }
                },
            )
        }

        runBlocking {
            val dialogWidth = withTimeout(5_000) { dialogWidthCh.receive() }
            assertThat(dialogWidth).isEqualTo(minDialogWidth)
        }
    }

    /** Ensure a dialog with custom content has a min width. */
    @OptIn(ExperimentalMaterial3Api::class)
    @Test
    fun basicAlertDialog_customContentMinWidth() {
        val dialogWidthCh = Channel<Int>(Channel.CONFLATED)
        var minDialogWidth = 0
        rule.setContent {
            with(LocalDensity.current) { minDialogWidth = DialogMinWidth.roundToPx() }
            BasicAlertDialog(onDismissRequest = {}) {
                Surface(modifier = Modifier.onSizeChanged { dialogWidthCh.trySend(it.width) }) {
                    Text("Short")
                }
            }
        }

        runBlocking {
            val dialogWidth = withTimeout(5_000) { dialogWidthCh.receive() }
            assertThat(dialogWidth).isEqualTo(minDialogWidth)
        }
    }

    /** Ensure a dialog with custom content has a min width. */
    @OptIn(ExperimentalMaterial3Api::class)
    @Test
    fun basicAlertDialog_customContentModifiedMinWidth() {
        val dialogWidthCh = Channel<Int>(Channel.CONFLATED)
        var customMinDialogWidth = 0
        rule.setContent {
            with(LocalDensity.current) { customMinDialogWidth = 150.dp.roundToPx() }
            BasicAlertDialog(onDismissRequest = {}, Modifier.width(width = 150.dp)) {
                Surface(modifier = Modifier.onSizeChanged { dialogWidthCh.trySend(it.width) }) {
                    Text("Short")
                }
            }
        }

        runBlocking {
            val dialogWidth = withTimeout(5_000) { dialogWidthCh.receive() }
            assertThat(dialogWidth).isEqualTo(customMinDialogWidth)
        }
    }

    @Test
    fun alertDialog_withIcon_positioning() {
        rule.setMaterialContent(lightColorScheme()) {
            AlertDialog(
                onDismissRequest = {},
                icon = {
                    Icon(
                        Icons.Filled.Favorite,
                        contentDescription = null,
                        modifier = Modifier.size(AlertDialogDefaults.IconSize).testTag(IconTestTag),
                    )
                },
                title = { Text(text = "Title", modifier = Modifier.testTag(TitleTestTag)) },
                text = { Text("Text", modifier = Modifier.testTag(TextTestTag)) },
                confirmButton = {
                    TextButton(
                        onClick = { /* doSomething() */ },
                        Modifier.testTag(ConfirmButtonTestTag).semantics(
                            mergeDescendants = true
                        ) {},
                    ) {
                        Text("Confirm")
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = { /* doSomething() */ },
                        Modifier.testTag(DismissButtonTestTag).semantics(
                            mergeDescendants = true
                        ) {},
                    ) {
                        Text("Dismiss")
                    }
                },
            )
        }

        val dialogBounds = rule.onNode(isDialog()).getUnclippedBoundsInRoot()
        val iconBounds = rule.onNodeWithTag(IconTestTag).getUnclippedBoundsInRoot()
        val titleBounds = rule.onNodeWithTag(TitleTestTag).getUnclippedBoundsInRoot()
        val textBounds = rule.onNodeWithTag(TextTestTag).getUnclippedBoundsInRoot()
        val confirmBtBounds = rule.onNodeWithTag(ConfirmButtonTestTag).getUnclippedBoundsInRoot()
        val dismissBtBounds = rule.onNodeWithTag(DismissButtonTestTag).getUnclippedBoundsInRoot()

        // Title line height should be 32dp.
        titleBounds.height.assertIsEqualTo(32.dp, "title line height")
        // Text line height should be 20dp.
        textBounds.height.assertIsEqualTo(20.dp, "text line height")

        rule
            .onNodeWithTag(IconTestTag)
            // Dialog's icon should be centered (icon size is 24dp)
            .assertLeftPositionInRootIsEqualTo((dialogBounds.width - 24.dp) / 2)
            // Dialog's icon should be 24dp from the top
            .assertTopPositionInRootIsEqualTo(24.dp)

        rule
            .onNodeWithTag(TitleTestTag)
            // Title should be centered (default alignment when an icon presence)
            .assertLeftPositionInRootIsEqualTo((dialogBounds.width - titleBounds.width) / 2)
            // Title should be 16dp below the icon.
            .assertTopPositionInRootIsEqualTo(iconBounds.bottom + 16.dp)

        rule
            .onNodeWithTag(TextTestTag)
            // Text should be 24dp from the start.
            .assertLeftPositionInRootIsEqualTo(24.dp)
            // Text should be 16dp below the title.
            .assertTopPositionInRootIsEqualTo(titleBounds.bottom + 16.dp)

        val buttonVerticalPadding = if (isAlertDialogStylingFixEnabled) 20.dp else 24.dp
        rule
            .onNodeWithTag(ConfirmButtonTestTag)
            // Confirm button should be 24dp from the right.
            .assertLeftPositionInRootIsEqualTo(dialogBounds.right - 24.dp - confirmBtBounds.width)
            // With styling fix, 40dp buttons inside 48dp MICS (4dp top/bottom) have 20dp to the
            // 48dp bounds (24dp visual). Without the fix, 24dp is applied to the 48dp bounds.
            .assertTopPositionInRootIsEqualTo(dialogBounds.bottom - buttonVerticalPadding - 48.dp)

        // Check the measurements between the components.
        (confirmBtBounds.top - textBounds.bottom).assertIsEqualTo(
            buttonVerticalPadding,
            "padding between the text and the button",
        )
        (confirmBtBounds.top).assertIsEqualTo(dismissBtBounds.top, "dialog buttons top alignment")
        (confirmBtBounds.bottom).assertIsEqualTo(
            dismissBtBounds.bottom,
            "dialog buttons bottom alignment",
        )
        (confirmBtBounds.left - 8.dp).assertIsEqualTo(
            dismissBtBounds.right,
            "horizontal padding between the dialog buttons",
        )
    }

    @Test
    fun alertDialog_positioning() {
        rule.setMaterialContent(lightColorScheme()) {
            AlertDialog(
                onDismissRequest = {},
                title = { Text(text = "Title", modifier = Modifier.testTag(TitleTestTag)) },
                text = { Text("Text", modifier = Modifier.testTag(TextTestTag)) },
                confirmButton = {},
                dismissButton = {
                    TextButton(
                        onClick = { /* doSomething() */ },
                        Modifier.testTag(DismissButtonTestTag).semantics(
                            mergeDescendants = true
                        ) {},
                    ) {
                        Text("Dismiss")
                    }
                },
            )
        }

        val dialogBounds = rule.onNode(isDialog()).getUnclippedBoundsInRoot()
        val titleBounds = rule.onNodeWithTag(TitleTestTag).getUnclippedBoundsInRoot()
        val textBounds = rule.onNodeWithTag(TextTestTag).getUnclippedBoundsInRoot()
        val dismissBtBounds = rule.onNodeWithTag(DismissButtonTestTag).getUnclippedBoundsInRoot()

        // Title line height should be 32dp.
        titleBounds.height.assertIsEqualTo(32.dp, "title line height")
        // Text line height should be 20dp.
        textBounds.height.assertIsEqualTo(20.dp, "text line height")

        rule
            .onNodeWithTag(TitleTestTag)
            // Title should 24dp from the left.
            .assertLeftPositionInRootIsEqualTo(24.dp)
            // Title should be 24dp from the top.
            .assertTopPositionInRootIsEqualTo(24.dp)

        rule
            .onNodeWithTag(TextTestTag)
            // Text should be 24dp from the start.
            .assertLeftPositionInRootIsEqualTo(24.dp)
            // Text should be 16dp below the title.
            .assertTopPositionInRootIsEqualTo(titleBounds.bottom + 16.dp)

        val buttonVerticalPadding = if (isAlertDialogStylingFixEnabled) 20.dp else 24.dp
        rule
            .onNodeWithTag(DismissButtonTestTag)
            // Dismiss button should be 24dp from the right.
            .assertLeftPositionInRootIsEqualTo(dialogBounds.right - 24.dp - dismissBtBounds.width)
            // With styling fix, 40dp buttons inside 48dp MICS (4dp top/bottom) have 20dp to the
            // 48dp bounds (24dp visual). Without the fix, 24dp is applied to the 48dp bounds.
            .assertTopPositionInRootIsEqualTo(dialogBounds.bottom - buttonVerticalPadding - 48.dp)

        (dismissBtBounds.top - textBounds.bottom).assertIsEqualTo(
            buttonVerticalPadding,
            "padding between the text and the button",
        )
    }

    @Test
    fun alertDialog_positioningActionsWithLongText() {
        rule.setMaterialContent(lightColorScheme()) {
            AlertDialog(
                onDismissRequest = {},
                title = { Text(text = "Title") },
                text = { Text("Text") },
                confirmButton = {
                    TextButton(
                        onClick = { /* doSomething() */ },
                        Modifier.testTag(ConfirmButtonTestTag).semantics(
                            mergeDescendants = true
                        ) {},
                    ) {
                        Text("Confirm with a long text")
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = { /* doSomething() */ },
                        Modifier.testTag(DismissButtonTestTag).semantics(
                            mergeDescendants = true
                        ) {},
                    ) {
                        Text("Dismiss with a long text")
                    }
                },
            )
        }

        val confirmBtBounds = rule.onNodeWithTag(ConfirmButtonTestTag).getUnclippedBoundsInRoot()
        val dismissBtBounds = rule.onNodeWithTag(DismissButtonTestTag).getUnclippedBoundsInRoot()

        assertThat(dismissBtBounds.top).isAtLeast(confirmBtBounds.bottom)
    }

    @Test
    fun alertDialog_rtl_buttonsPositioning() {
        rule.setMaterialContent(lightColorScheme()) {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                AlertDialog(
                    onDismissRequest = {},
                    text = { Text("Text") },
                    confirmButton = {
                        TextButton(
                            onClick = {},
                            Modifier.testTag(ConfirmButtonTestTag).semantics(
                                mergeDescendants = true
                            ) {},
                        ) {
                            Text("Confirm")
                        }
                    },
                    dismissButton = {
                        TextButton(
                            onClick = {},
                            Modifier.testTag(DismissButtonTestTag).semantics(
                                mergeDescendants = true
                            ) {},
                        ) {
                            Text("Dismiss")
                        }
                    },
                )
            }
        }

        val dialogBounds = rule.onNode(isDialog()).getUnclippedBoundsInRoot()
        val confirmBtBounds = rule.onNodeWithTag(ConfirmButtonTestTag).getUnclippedBoundsInRoot()
        val dismissBtBounds = rule.onNodeWithTag(DismissButtonTestTag).getUnclippedBoundsInRoot()

        // In RTL, the confirm button is 24dp from the left, and the dismiss button is after it.
        (confirmBtBounds.left - dialogBounds.left).assertIsEqualTo(
            24.dp,
            "padding between the dialog left edge and the confirm button",
        )
        (dismissBtBounds.left - 8.dp).assertIsEqualTo(
            confirmBtBounds.right,
            "horizontal padding between the dialog buttons",
        )
    }

    @Test
    fun alertDialog_intrinsicMinWidth_stacksButtons() {
        rule.setMaterialContent(lightColorScheme()) {
            AlertDialog(
                onDismissRequest = {},
                modifier = Modifier.width(IntrinsicSize.Min),
                text = { Text("Text") },
                confirmButton = {
                    Box(Modifier.size(width = 200.dp, height = 40.dp).testTag(ConfirmButtonTestTag))
                },
                dismissButton = {
                    Box(Modifier.size(width = 200.dp, height = 40.dp).testTag(DismissButtonTestTag))
                },
            )
        }

        val dialogBounds = rule.onNode(isDialog()).getUnclippedBoundsInRoot()
        val confirmBtBounds = rule.onNodeWithTag(ConfirmButtonTestTag).getUnclippedBoundsInRoot()
        val dismissBtBounds = rule.onNodeWithTag(DismissButtonTestTag).getUnclippedBoundsInRoot()

        // With styling fix, the min intrinsic width of the buttons is the width of the widest
        // button (as they can be stacked), so the dialog keeps its min width.
        if (isAlertDialogStylingFixEnabled) {
            dialogBounds.width.assertIsEqualTo(DialogMinWidth, "dialog width")
        }
        (dismissBtBounds.top - confirmBtBounds.bottom).assertIsEqualTo(
            if (isAlertDialogStylingFixEnabled) 8.dp else 0.dp,
            "vertical spacing between the stacked buttons",
        )
    }

    @Test
    fun alertDialog_stacked44dpButtons_has8dpVisualSpacingAnd24dpPaddings() {
        rule.setMaterialContent(lightColorScheme()) {
            AlertDialog(
                onDismissRequest = {},
                modifier = Modifier.width(DialogMinWidth),
                title = { Text(text = "Title") },
                text = { Text("Text", modifier = Modifier.testTag(TextTestTag)) },
                confirmButton = {
                    TextButton(
                        onClick = {},
                        modifier =
                            Modifier.testTag(ConfirmButtonTestTag).semantics(
                                mergeDescendants = true
                            ) {},
                        contentPadding = PaddingValues(0.dp),
                    ) {
                        Text("Confirm with a long text", Modifier.height(44.dp))
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = {},
                        modifier =
                            Modifier.testTag(DismissButtonTestTag).semantics(
                                mergeDescendants = true
                            ) {},
                        contentPadding = PaddingValues(0.dp),
                    ) {
                        Text("Dismiss with a long text", Modifier.height(44.dp))
                    }
                },
            )
        }

        val dialogBounds = rule.onNode(isDialog()).getUnclippedBoundsInRoot()
        val textBounds = rule.onNodeWithTag(TextTestTag).getUnclippedBoundsInRoot()
        val confirmBtBounds = rule.onNodeWithTag(ConfirmButtonTestTag).getUnclippedBoundsInRoot()
        val dismissBtBounds = rule.onNodeWithTag(DismissButtonTestTag).getUnclippedBoundsInRoot()

        // 44dp visual height inside 48dp MICS gives 2dp top and 2dp bottom MICS padding per button.
        confirmBtBounds.height.assertIsEqualTo(48.dp, "confirm button touch target height")
        dismissBtBounds.height.assertIsEqualTo(48.dp, "dismiss button touch target height")

        // With styling fix: 2dp bottom MICS + 4dp layout spacing + 2dp top MICS = 8dp visual;
        // 22dp + 2dp MICS = 24dp outer visual padding. Without fix: 0dp spacing and 24dp paddings.
        (dismissBtBounds.top - confirmBtBounds.bottom).assertIsEqualTo(
            if (isAlertDialogStylingFixEnabled) 4.dp else 0.dp,
            "layout spacing between 48dp bounds of 44dp stacked buttons",
        )
        val expectedOuterPadding = if (isAlertDialogStylingFixEnabled) 22.dp else 24.dp
        (confirmBtBounds.top - textBounds.bottom).assertIsEqualTo(
            expectedOuterPadding,
            "padding between text and 48dp bounds of 44dp confirm button",
        )
        (dialogBounds.bottom - dismissBtBounds.bottom).assertIsEqualTo(
            expectedOuterPadding,
            "bottom padding below 48dp bounds of 44dp dismiss button",
        )
    }

    @Test
    fun alertDialog_stackedCustomButtonsWithoutMics_has8dpSpacingAnd24dpPaddings() {
        rule.setMaterialContent(lightColorScheme()) {
            AlertDialog(
                onDismissRequest = {},
                modifier = Modifier.width(DialogMinWidth),
                title = { Text(text = "Title") },
                text = { Text("Text", modifier = Modifier.testTag(TextTestTag)) },
                confirmButton = {
                    Box(Modifier.size(width = 200.dp, height = 44.dp).testTag(ConfirmButtonTestTag))
                },
                dismissButton = {
                    Box(Modifier.size(width = 200.dp, height = 44.dp).testTag(DismissButtonTestTag))
                },
            )
        }

        val dialogBounds = rule.onNode(isDialog()).getUnclippedBoundsInRoot()
        val textBounds = rule.onNodeWithTag(TextTestTag).getUnclippedBoundsInRoot()
        val confirmBtBounds = rule.onNodeWithTag(ConfirmButtonTestTag).getUnclippedBoundsInRoot()
        val dismissBtBounds = rule.onNodeWithTag(DismissButtonTestTag).getUnclippedBoundsInRoot()

        (dismissBtBounds.top - confirmBtBounds.bottom).assertIsEqualTo(
            if (isAlertDialogStylingFixEnabled) 8.dp else 0.dp,
            "vertical spacing between custom 44dp buttons without MICS",
        )
        (confirmBtBounds.top - textBounds.bottom).assertIsEqualTo(
            24.dp,
            "padding between text and custom 44dp confirm button",
        )
        (dialogBounds.bottom - dismissBtBounds.bottom).assertIsEqualTo(
            24.dp,
            "bottom padding below custom 44dp dismiss button",
        )
    }

    @Test
    fun datePickerDialog_stackedButtons_spacing() {
        rule.setMaterialContent(lightColorScheme()) {
            DatePickerDialog(
                onDismissRequest = {},
                confirmButton = {
                    TextButton(
                        onClick = {},
                        modifier =
                            Modifier.fillMaxWidth().testTag(ConfirmButtonTestTag).semantics(
                                mergeDescendants = true
                            ) {},
                        contentPadding = PaddingValues(0.dp),
                    ) {
                        Text("Confirm", Modifier.height(44.dp))
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = {},
                        modifier =
                            Modifier.fillMaxWidth().testTag(DismissButtonTestTag).semantics(
                                mergeDescendants = true
                            ) {},
                        contentPadding = PaddingValues(0.dp),
                    ) {
                        Text("Dismiss", Modifier.height(44.dp))
                    }
                },
            ) {}
        }

        val confirm = rule.onNodeWithTag(ConfirmButtonTestTag).getUnclippedBoundsInRoot()
        val dismiss = rule.onNodeWithTag(DismissButtonTestTag).getUnclippedBoundsInRoot()
        confirm.height.assertIsEqualTo(48.dp, "confirm button touch target height")
        dismiss.height.assertIsEqualTo(48.dp, "dismiss button touch target height")
        // 44dp visual height inside 48dp MICS gives 2dp top/bottom MICS padding per button.
        // DatePickerDialog wraps each button in a Box, so MinimumInteractiveTopAlignmentLine must
        // propagate through it: 4dp gap with the flag on (8dp visual), 0dp with the flag off.
        (dismiss.top - confirm.bottom).assertIsEqualTo(
            if (isAlertDialogStylingFixEnabled) 4.dp else 0.dp,
            "stacked button spacing",
        )
    }

    @Test
    fun alertDialog_emptyConfirmButton_alignsDismissButtonToEnd() {
        rule.setMaterialContent(lightColorScheme()) {
            AlertDialog(
                onDismissRequest = {},
                confirmButton = { Box {} },
                dismissButton = { Box(Modifier.size(40.dp).testTag(DismissButtonTestTag)) },
            )
        }

        val dialog = rule.onNode(isDialog()).getUnclippedBoundsInRoot()
        val dismiss = rule.onNodeWithTag(DismissButtonTestTag).getUnclippedBoundsInRoot()
        (dialog.right - dismiss.right).assertIsEqualTo(
            if (isAlertDialogStylingFixEnabled) 24.dp else 32.dp,
            "end padding",
        )
    }

    @Test
    fun alertDialogFlowRow_infiniteIntrinsicWidth_doesNotOverflow() {
        assumeTrue(isAlertDialogStylingFixEnabled)
        val button =
            object : MeasurePolicy {
                override fun MeasureScope.measure(
                    measurables: List<Measurable>,
                    constraints: Constraints,
                ) = layout(40, 40) {}

                override fun IntrinsicMeasureScope.maxIntrinsicWidth(
                    measurables: List<IntrinsicMeasurable>,
                    height: Int,
                ): Int = Constraints.Infinity
            }
        var width = 0
        var height = 0
        rule.setMaterialContent(lightColorScheme()) {
            Layout(
                content = {
                    AlertDialogFlowRow(mainAxisSpacing = 8.dp, crossAxisSpacing = 8.dp) {
                        Layout(measurePolicy = button)
                        Layout(measurePolicy = button)
                    }
                }
            ) { measurables, constraints ->
                val row = measurables.single()
                width = row.maxIntrinsicWidth(Constraints.Infinity)
                height = row.minIntrinsicHeight(Constraints.Infinity)
                val buttons = row.measure(constraints)
                layout(buttons.width, buttons.height) { buttons.place(0, 0) }
            }
        }
        rule.runOnIdle {
            assertThat(width).isEqualTo(Constraints.Infinity)
            assertThat(height).isEqualTo(40)
        }
    }

    @Test
    fun alertDialogFlowRow_stackedButtons_oddMicsPixelDifference_usesVisualBounds() {
        var height = 0
        var confirm = Rect.Zero
        var dismiss = Rect.Zero
        rule.setMaterialContent(lightColorScheme()) {
            // This tests the row directly because a dialog window provides its own LocalDensity.
            // At density 1.75, 48dp = 84px and 44dp = 77px, so MICS adds 4px above each button and
            // 3px below it.
            CompositionLocalProvider(LocalDensity provides Density(1.75f)) {
                Layout(
                    content = {
                        AlertDialogFlowRow(
                            mainAxisSpacing = 8.dp,
                            crossAxisSpacing = 8.dp,
                            excludeOuterMinimumInteractiveSpace = true,
                        ) {
                            // DatePickerDialog wraps its buttons in a Box, so the alignment lines
                            // must propagate through it.
                            Box {
                                TextButton(
                                    onClick = {},
                                    modifier = Modifier.fillMaxWidth(),
                                    contentPadding = PaddingValues(0.dp),
                                ) {
                                    Text(
                                        "Confirm",
                                        Modifier.onGloballyPositioned {
                                                confirm = it.boundsInRoot()
                                            }
                                            .height(44.dp),
                                    )
                                }
                            }
                            TextButton(
                                onClick = {},
                                modifier = Modifier.fillMaxWidth(),
                                contentPadding = PaddingValues(0.dp),
                            ) {
                                Text(
                                    "Dismiss",
                                    Modifier.onGloballyPositioned { dismiss = it.boundsInRoot() }
                                        .height(44.dp),
                                )
                            }
                        }
                    }
                ) { measurables, _ ->
                    val buttons = measurables.single().measure(Constraints(maxWidth = 350))
                    height = buttons.height
                    layout(buttons.width, buttons.height) { buttons.place(0, 0) }
                }
            }
        }

        rule.runOnIdle {
            if (isAlertDialogStylingFixEnabled) {
                // 8dp = 14px between the visual bounds, and no space outside of them.
                assertThat(confirm.top).isEqualTo(0f)
                assertThat(confirm.bottom).isEqualTo(77f)
                assertThat(dismiss.top).isEqualTo(91f)
                assertThat(dismiss.bottom).isEqualTo(168f)
            } else {
                // The 84px touch targets are stacked without extra spacing.
                assertThat(confirm.top).isEqualTo(4f)
                assertThat(confirm.bottom).isEqualTo(81f)
                assertThat(dismiss.top).isEqualTo(88f)
                assertThat(dismiss.bottom).isEqualTo(165f)
            }
            assertThat(height).isEqualTo(168)
        }
    }

    @Test
    fun alertDialogFlowRow_stackedButtons_respectsMaxHeight() {
        var measuredHeight = 0
        rule.setMaterialContent(lightColorScheme()) {
            Layout(
                content = {
                    AlertDialogFlowRow(mainAxisSpacing = 8.dp, crossAxisSpacing = 8.dp) {
                        Box(Modifier.size(40.dp))
                        Box(Modifier.size(40.dp))
                    }
                }
            ) { measurables, _ ->
                val buttonConstraints =
                    Constraints(maxWidth = 48.dp.roundToPx(), maxHeight = 60.dp.roundToPx())
                val buttons = measurables.single().measure(buttonConstraints)
                // The parent sees a coerced height even if the row reports a larger size.
                measuredHeight = buttons.measuredHeight
                layout(buttons.width, buttons.height) { buttons.place(0, 0) }
            }
        }

        rule.runOnIdle {
            if (isAlertDialogStylingFixEnabled) {
                assertThat(measuredHeight).isEqualTo(with(rule.density) { 60.dp.roundToPx() })
            } else {
                assertThat(measuredHeight).isAtMost(with(rule.density) { 60.dp.roundToPx() })
            }
        }
    }

    @Test
    fun alertDialog_wrappedEmptyDismissButton_noPhantomSpacingAnd24dpPaddings() {
        rule.setMaterialContent(lightColorScheme()) {
            AlertDialog(
                onDismissRequest = {},
                modifier = Modifier.width(DialogMinWidth),
                title = { Text(text = "Title") },
                text = { Text("Text", modifier = Modifier.testTag(TextTestTag)) },
                confirmButton = {
                    // Dialog content width is 280dp - 48dp = 232dp; 228dp + 8dp spacing > 232dp,
                    // forcing the 0x0 dismissButton Box onto a second row.
                    TextButton(
                        onClick = {},
                        modifier =
                            Modifier.width(228.dp).testTag(ConfirmButtonTestTag).semantics(
                                mergeDescendants = true
                            ) {},
                    ) {
                        Text("Confirm")
                    }
                },
                dismissButton = { Box {} },
            )
        }

        val dialogBounds = rule.onNode(isDialog()).getUnclippedBoundsInRoot()
        val textBounds = rule.onNodeWithTag(TextTestTag).getUnclippedBoundsInRoot()
        val confirmBtBounds = rule.onNodeWithTag(ConfirmButtonTestTag).getUnclippedBoundsInRoot()

        val buttonVerticalPadding = if (isAlertDialogStylingFixEnabled) 20.dp else 24.dp
        (confirmBtBounds.top - textBounds.bottom).assertIsEqualTo(
            buttonVerticalPadding,
            "padding between text and confirm button",
        )
        (dialogBounds.bottom - confirmBtBounds.bottom).assertIsEqualTo(
            buttonVerticalPadding,
            "bottom padding below confirm button",
        )
    }

    @Test
    fun alertDialog_stackedButtonsWithAsymmetricTopPadding_doesNotShiftOrShrink() {
        rule.setMaterialContent(lightColorScheme()) {
            AlertDialog(
                onDismissRequest = {},
                modifier = Modifier.width(DialogMinWidth),
                title = { Text(text = "Title") },
                text = { Text("Text", modifier = Modifier.testTag(TextTestTag)) },
                confirmButton = {
                    TextButton(
                        onClick = {},
                        modifier =
                            Modifier.padding(top = 12.dp).testTag(ConfirmButtonTestTag).semantics(
                                mergeDescendants = true
                            ) {},
                    ) {
                        Text("Confirm with a long text")
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = {},
                        modifier =
                            Modifier.padding(top = 12.dp).testTag(DismissButtonTestTag).semantics(
                                mergeDescendants = true
                            ) {},
                    ) {
                        Text("Dismiss with a long text")
                    }
                },
            )
        }

        val dialogBounds = rule.onNode(isDialog()).getUnclippedBoundsInRoot()
        val textBounds = rule.onNodeWithTag(TextTestTag).getUnclippedBoundsInRoot()
        val confirmBtBounds = rule.onNodeWithTag(ConfirmButtonTestTag).getUnclippedBoundsInRoot()
        val dismissBtBounds = rule.onNodeWithTag(DismissButtonTestTag).getUnclippedBoundsInRoot()

        confirmBtBounds.height.assertIsEqualTo(48.dp, "confirm button touch target height")
        dismissBtBounds.height.assertIsEqualTo(48.dp, "dismiss button touch target height")

        // 24dp dialog text padding + 12dp button top padding (not shifted upward).
        (confirmBtBounds.top - textBounds.bottom).assertIsEqualTo(
            36.dp,
            "padding between text and padded confirm button",
        )
        // With fix: 8dp cross-axis spacing + 12dp top padding. Without fix: 0dp + 12dp.
        (dismissBtBounds.top - confirmBtBounds.bottom).assertIsEqualTo(
            if (isAlertDialogStylingFixEnabled) 20.dp else 12.dp,
            "vertical spacing between stacked padded buttons",
        )
        // 24dp bottom padding preserved (layout height not shrunk past dismiss button).
        (dialogBounds.bottom - dismissBtBounds.bottom).assertIsEqualTo(
            24.dp,
            "bottom padding below padded dismiss button",
        )
    }

    @Test
    fun alertDialog_compositeButtonSlotWithContentAbove_doesNotShiftOrShrink() {
        val helperTag = "Helper"
        rule.setMaterialContent(lightColorScheme()) {
            AlertDialog(
                onDismissRequest = {},
                modifier = Modifier.width(DialogMinWidth),
                title = { Text(text = "Title") },
                text = { Text("Text", modifier = Modifier.testTag(TextTestTag)) },
                confirmButton = {
                    Column {
                        Box(Modifier.size(width = 100.dp, height = 20.dp).testTag(helperTag))
                        TextButton(
                            onClick = {},
                            modifier =
                                Modifier.testTag(ConfirmButtonTestTag).semantics(
                                    mergeDescendants = true
                                ) {},
                        ) {
                            Text("Confirm")
                        }
                    }
                },
            )
        }

        val dialogBounds = rule.onNode(isDialog()).getUnclippedBoundsInRoot()
        val textBounds = rule.onNodeWithTag(TextTestTag).getUnclippedBoundsInRoot()
        val helperBounds = rule.onNodeWithTag(helperTag).getUnclippedBoundsInRoot()
        val confirmBtBounds = rule.onNodeWithTag(ConfirmButtonTestTag).getUnclippedBoundsInRoot()

        (helperBounds.top - textBounds.bottom).assertIsEqualTo(
            24.dp,
            "padding between text and composite button slot",
        )
        (dialogBounds.bottom - confirmBtBounds.bottom).assertIsEqualTo(
            24.dp,
            "bottom padding below composite button slot",
        )
    }

    @Test
    fun alertDialog_titleOnlyWithoutText_positioning() {
        rule.setMaterialContent(lightColorScheme()) {
            AlertDialog(
                onDismissRequest = {},
                title = { Text(text = "Exit?", modifier = Modifier.testTag(TitleTestTag)) },
                confirmButton = {
                    TextButton(
                        onClick = {},
                        Modifier.testTag(ConfirmButtonTestTag).semantics(
                            mergeDescendants = true
                        ) {},
                    ) {
                        Text("OK")
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = {},
                        Modifier.testTag(DismissButtonTestTag).semantics(
                            mergeDescendants = true
                        ) {},
                    ) {
                        Text("Cancel")
                    }
                },
            )
        }

        val dialogBounds = rule.onNode(isDialog()).getUnclippedBoundsInRoot()
        val titleBounds = rule.onNodeWithTag(TitleTestTag).getUnclippedBoundsInRoot()
        val confirmBtBounds = rule.onNodeWithTag(ConfirmButtonTestTag).getUnclippedBoundsInRoot()

        (confirmBtBounds.top - titleBounds.bottom).assertIsEqualTo(
            if (isAlertDialogStylingFixEnabled) 12.dp else 16.dp,
            "padding between title and 48dp bounds of 40dp button",
        )
        (dialogBounds.bottom - confirmBtBounds.bottom).assertIsEqualTo(
            if (isAlertDialogStylingFixEnabled) 20.dp else 24.dp,
            "bottom padding below 48dp bounds of 40dp button",
        )
    }

    @Test
    fun alertDialog_positioningWithLazyColumnText() {
        rule.setMaterialContent(lightColorScheme()) {
            AlertDialog(
                onDismissRequest = {},
                title = { Text(text = "Title", modifier = Modifier.testTag(TitleTestTag)) },
                text = {
                    LazyColumn(modifier = Modifier.testTag(TextTestTag)) {
                        items(100) { Text(text = "Message!") }
                    }
                },
                confirmButton = {},
                dismissButton = {
                    TextButton(
                        onClick = { /* doSomething() */ },
                        Modifier.testTag(DismissButtonTestTag).semantics(
                            mergeDescendants = true
                        ) {},
                    ) {
                        Text("Dismiss")
                    }
                },
            )
        }

        val dialogBounds = rule.onNode(isDialog()).getUnclippedBoundsInRoot()
        val titleBounds = rule.onNodeWithTag(TitleTestTag).getUnclippedBoundsInRoot()
        val textBounds = rule.onNodeWithTag(TextTestTag).getUnclippedBoundsInRoot()
        val dismissBtBounds = rule.onNodeWithTag(DismissButtonTestTag).getUnclippedBoundsInRoot()

        rule
            .onNodeWithTag(TitleTestTag)
            // Title should 24dp from the left.
            .assertLeftPositionInRootIsEqualTo(24.dp)
            // Title should be 24dp from the top.
            .assertTopPositionInRootIsEqualTo(24.dp)

        rule
            .onNodeWithTag(TextTestTag)
            // Text should be 24dp from the start.
            .assertLeftPositionInRootIsEqualTo(24.dp)
            // Text should be 16dp below the title.
            .assertTopPositionInRootIsEqualTo(titleBounds.bottom + 16.dp)

        val buttonVerticalPadding = if (isAlertDialogStylingFixEnabled) 20.dp else 24.dp
        rule
            .onNodeWithTag(DismissButtonTestTag)
            // Dismiss button should be 24dp from the right.
            .assertLeftPositionInRootIsEqualTo(dialogBounds.right - 24.dp - dismissBtBounds.width)
            // With styling fix, 40dp buttons inside 48dp MICS (4dp top/bottom) have 20dp to the
            // 48dp bounds (24dp visual). Without the fix, 24dp is applied to the 48dp bounds.
            .assertTopPositionInRootIsEqualTo(dialogBounds.bottom - buttonVerticalPadding - 48.dp)

        (dismissBtBounds.top - textBounds.bottom).assertIsEqualTo(
            buttonVerticalPadding,
            "padding between the text and the button",
        )
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Test
    fun alertDialog_withIcon_precisionPointer_positioning() {
        ComposeMaterial3Flags.isPrecisionPointerComponentSizingEnabled = true
        val inputManager = FakeInputManager()
        inputManager.addDevice(MockDevices.physicalKeyboard)
        inputManager.addDevice(MockDevices.mouse)

        rule.setContent {
            CompositionLocalProvider(
                LocalContext provides
                    (mock {
                        on { getSystemService(InputManager::class.java) } doReturn
                            inputManager.inputManager
                    })
            ) {
                MaterialTheme {
                    AlertDialog(
                        onDismissRequest = {},
                        icon = {
                            Icon(
                                Icons.Filled.Favorite,
                                contentDescription = null,
                                modifier =
                                    Modifier.size(AlertDialogDefaults.IconSize)
                                        .testTag(IconTestTag),
                            )
                        },
                        title = { Text(text = "Title", modifier = Modifier.testTag(TitleTestTag)) },
                        text = { Text("Text", modifier = Modifier.testTag(TextTestTag)) },
                        confirmButton = {
                            TextButton(
                                onClick = { /* doSomething() */ },
                                Modifier.testTag(ConfirmButtonTestTag).semantics(
                                    mergeDescendants = true
                                ) {},
                            ) {
                                Text("Confirm")
                            }
                        },
                        dismissButton = {
                            TextButton(
                                onClick = { /* doSomething() */ },
                                Modifier.testTag(DismissButtonTestTag).semantics(
                                    mergeDescendants = true
                                ) {},
                            ) {
                                Text("Dismiss")
                            }
                        },
                    )
                }
            }
        }

        val dialogBounds = rule.onNode(isDialog()).getUnclippedBoundsInRoot()
        val iconBounds = rule.onNodeWithTag(IconTestTag).getUnclippedBoundsInRoot()
        val titleBounds = rule.onNodeWithTag(TitleTestTag).getUnclippedBoundsInRoot()
        val textBounds = rule.onNodeWithTag(TextTestTag).getUnclippedBoundsInRoot()
        val confirmBtBounds = rule.onNodeWithTag(ConfirmButtonTestTag).getUnclippedBoundsInRoot()
        val dismissBtBounds = rule.onNodeWithTag(DismissButtonTestTag).getUnclippedBoundsInRoot()

        // Title line height should be 26dp.
        titleBounds.height.assertIsEqualTo(26.dp, "title line height")
        // Text line height should be 20dp.
        textBounds.height.assertIsEqualTo(20.dp, "text line height")

        rule
            .onNodeWithTag(IconTestTag)
            // Dialog's icon should be centered (icon size is 24dp)
            .assertLeftPositionInRootIsEqualTo((dialogBounds.width - 24.dp) / 2)
            // Dialog's icon should be 20dp from the top
            .assertTopPositionInRootIsEqualTo(20.dp)

        rule
            .onNodeWithTag(TitleTestTag)
            // Title should be centered (default alignment when an icon presence)
            .assertLeftPositionInRootIsEqualTo((dialogBounds.width - titleBounds.width) / 2)
            // Title should be 16dp below the icon.
            .assertTopPositionInRootIsEqualTo(iconBounds.bottom + 16.dp)

        rule
            .onNodeWithTag(TextTestTag)
            // Text should be 20dp from the start.
            .assertLeftPositionInRootIsEqualTo(20.dp)
            // Text should be 16dp below the title.
            .assertTopPositionInRootIsEqualTo(titleBounds.bottom + 16.dp)

        val bottomPadding = if (isAlertDialogStylingFixEnabled) 14.dp else 20.dp
        val textToButtonPadding = if (isAlertDialogStylingFixEnabled) 10.dp else 16.dp
        rule
            .onNodeWithTag(ConfirmButtonTestTag)
            // Confirm button should be 20dp from the right.
            .assertLeftPositionInRootIsEqualTo(dialogBounds.right - 20.dp - confirmBtBounds.width)
            // In precision pointer mode, button visual height is 36dp expanded to 48dp (6dp
            // top/bottom MICS), so 48dp bounds are 14dp from the bottom with fix, 20dp without.
            .assertTopPositionInRootIsEqualTo(dialogBounds.bottom - bottomPadding - 48.dp)

        // Check the measurements between the components.
        (confirmBtBounds.top - textBounds.bottom).assertIsEqualTo(
            textToButtonPadding,
            "padding between the text and the button",
        )
        (confirmBtBounds.top).assertIsEqualTo(dismissBtBounds.top, "dialog buttons top alignment")
        (confirmBtBounds.bottom).assertIsEqualTo(
            dismissBtBounds.bottom,
            "dialog buttons bottom alignment",
        )
        (confirmBtBounds.left - 8.dp).assertIsEqualTo(
            dismissBtBounds.right,
            "horizontal padding between the dialog buttons",
        )
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Test
    fun alertDialog_precisionPointer_positioning() {
        ComposeMaterial3Flags.isPrecisionPointerComponentSizingEnabled = true
        val inputManager = FakeInputManager()
        inputManager.addDevice(MockDevices.physicalKeyboard)
        inputManager.addDevice(MockDevices.mouse)

        rule.setContent {
            CompositionLocalProvider(
                LocalContext provides
                    (mock {
                        on { getSystemService(InputManager::class.java) } doReturn
                            inputManager.inputManager
                    })
            ) {
                MaterialTheme {
                    AlertDialog(
                        onDismissRequest = {},
                        title = { Text(text = "Title", modifier = Modifier.testTag(TitleTestTag)) },
                        text = { Text("Text", modifier = Modifier.testTag(TextTestTag)) },
                        confirmButton = {
                            TextButton(
                                onClick = { /* doSomething() */ },
                                Modifier.testTag(ConfirmButtonTestTag).semantics(
                                    mergeDescendants = true
                                ) {},
                            ) {
                                Text("Confirm")
                            }
                        },
                        dismissButton = {
                            TextButton(
                                onClick = { /* doSomething() */ },
                                Modifier.testTag(DismissButtonTestTag).semantics(
                                    mergeDescendants = true
                                ) {},
                            ) {
                                Text("Dismiss")
                            }
                        },
                    )
                }
            }
        }

        val dialogBounds = rule.onNode(isDialog()).getUnclippedBoundsInRoot()
        val titleBounds = rule.onNodeWithTag(TitleTestTag).getUnclippedBoundsInRoot()
        val textBounds = rule.onNodeWithTag(TextTestTag).getUnclippedBoundsInRoot()
        val confirmBtBounds = rule.onNodeWithTag(ConfirmButtonTestTag).getUnclippedBoundsInRoot()
        val dismissBtBounds = rule.onNodeWithTag(DismissButtonTestTag).getUnclippedBoundsInRoot()

        // Title line height should be 26dp.
        titleBounds.height.assertIsEqualTo(26.dp, "title line height")
        // Text line height should be 20dp.
        textBounds.height.assertIsEqualTo(20.dp, "text line height")

        rule
            .onNodeWithTag(TitleTestTag)
            // Title should 20dp from the left.
            .assertLeftPositionInRootIsEqualTo(20.dp)
            // Title should be 20dp from the top.
            .assertTopPositionInRootIsEqualTo(20.dp)

        rule
            .onNodeWithTag(TextTestTag)
            // Text should be 20dp from the start.
            .assertLeftPositionInRootIsEqualTo(20.dp)
            // Text should be 16dp below the title.
            .assertTopPositionInRootIsEqualTo(titleBounds.bottom + 16.dp)

        val bottomPadding = if (isAlertDialogStylingFixEnabled) 14.dp else 20.dp
        val textToButtonPadding = if (isAlertDialogStylingFixEnabled) 10.dp else 16.dp
        rule
            .onNodeWithTag(ConfirmButtonTestTag)
            // Confirm button should be 20dp from the right.
            .assertLeftPositionInRootIsEqualTo(dialogBounds.right - 20.dp - confirmBtBounds.width)
            // In precision pointer mode, button visual height is 36dp expanded to 48dp (6dp
            // top/bottom MICS), so 48dp bounds are 14dp from the bottom with fix, 20dp without.
            .assertTopPositionInRootIsEqualTo(dialogBounds.bottom - bottomPadding - 48.dp)

        // Check the measurements between the components.
        (confirmBtBounds.top - textBounds.bottom).assertIsEqualTo(
            textToButtonPadding,
            "padding between the text and the button",
        )
        (confirmBtBounds.top).assertIsEqualTo(dismissBtBounds.top, "dialog buttons top alignment")
        (confirmBtBounds.bottom).assertIsEqualTo(
            dismissBtBounds.bottom,
            "dialog buttons bottom alignment",
        )
        (confirmBtBounds.left - 8.dp).assertIsEqualTo(
            dismissBtBounds.right,
            "horizontal padding between the dialog buttons",
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
internal fun alertDialogStylingFixRule(enabled: Boolean = true): ExternalResource =
    object : ExternalResource() {
        private var previousAlertDialogFix = false
        private var previousPrecisionPointer = false
        private var previousPrecisionPointerSizing = false

        override fun before() {
            previousAlertDialogFix = ComposeMaterial3Flags.isAlertDialogStylingFixEnabled
            previousPrecisionPointer =
                ComposeMaterial3Flags.isPrecisionPointerComponentSizingEnabled
            previousPrecisionPointerSizing = shouldUsePrecisionPointerComponentSizing.value
            ComposeMaterial3Flags.isAlertDialogStylingFixEnabled = enabled
        }

        override fun after() {
            ComposeMaterial3Flags.isAlertDialogStylingFixEnabled = previousAlertDialogFix
            ComposeMaterial3Flags.isPrecisionPointerComponentSizingEnabled =
                previousPrecisionPointer
            shouldUsePrecisionPointerComponentSizing.value = previousPrecisionPointerSizing
        }
    }

private const val IconTestTag = "icon"
private const val TitleTestTag = "title"
private const val TextTestTag = "text"
private const val ConfirmButtonTestTag = "confirmButton"
private const val DismissButtonTestTag = "dismissButton"
