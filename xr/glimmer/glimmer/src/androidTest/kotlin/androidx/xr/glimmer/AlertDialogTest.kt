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

package androidx.xr.glimmer

import android.os.Build
import android.view.KeyEvent
import android.view.View
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTestConfig
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEqualTo
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.MediumTest
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import androidx.xr.glimmer.testutils.createGlimmerRule
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@MediumTest
@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = Build.VERSION_CODES.TIRAMISU)
class AlertDialogTest {

    @get:Rule(order = 0)
    val rule = createComposeRule(config = ComposeUiTestConfig(inputMode = InputMode.Keyboard))

    @get:Rule(order = 1) val glimmerRule = createGlimmerRule()

    @Test
    fun semantics() {
        rule.setGlimmerThemeContent {
            AlertDialog(
                onDismissRequest = {},
                confirmButton = { Button(onClick = {}) { Text("OK") } },
                text = { Text("Dialog body text") },
            )
        }

        rule.onNode(isDialog()).assertExists()
    }

    @Test
    fun elementsDisplayed_withAllSlots() {
        rule.setGlimmerThemeContent {
            AlertDialog(
                onDismissRequest = {},
                confirmButton = { Button(onClick = {}) { Text("Confirm") } },
                dismissButton = { Button(onClick = {}) { Text("Dismiss") } },
                icon = { Icon(FavoriteIcon, contentDescription = "Favorite") },
                title = { Text("Alert Title") },
                text = { Text("Alert message body") },
            )
        }

        rule.onNodeWithText("Alert Title").assertIsDisplayed()
        rule.onNodeWithText("Alert message body").assertIsDisplayed()
        rule.onNodeWithText("Confirm").assertIsDisplayed()
        rule.onNodeWithText("Dismiss").assertIsDisplayed()
        rule.onNodeWithContentDescription("Favorite").assertIsDisplayed()
    }

    @Test
    fun elementsDisplayed_minimalSlots() {
        rule.setGlimmerThemeContent {
            AlertDialog(
                onDismissRequest = {},
                confirmButton = { Button(onClick = {}) { Text("OK") } },
                text = { Text("Minimal message body") },
            )
        }

        rule.onNodeWithText("Minimal message body").assertIsDisplayed()
        rule.onNodeWithText("OK").assertIsDisplayed()
    }

    @Test
    fun initialFocus_focusesConfirmButton() {
        rule.setGlimmerThemeContent {
            AlertDialog(
                onDismissRequest = {},
                confirmButton = {
                    Button(modifier = Modifier.testTag("confirm"), onClick = {}) { Text("Confirm") }
                },
                dismissButton = {
                    Button(modifier = Modifier.testTag("dismiss"), onClick = {}) { Text("Dismiss") }
                },
                text = { Text("Dialog body text") },
            )
        }

        rule.onNodeWithTag("confirm").assertIsFocused()
    }

    @Test
    fun initialFocus_singleButton_focusesConfirmButton() {
        rule.setGlimmerThemeContent {
            AlertDialog(
                onDismissRequest = {},
                confirmButton = {
                    Button(modifier = Modifier.testTag("confirm"), onClick = {}) { Text("OK") }
                },
                text = { Text("Dialog body text") },
            )
        }

        rule.onNodeWithTag("confirm").assertIsFocused()
    }

    @Test
    fun onDismissRequest_calledOnBackPress() {
        var dismissed = false
        rule.setGlimmerThemeContent {
            AlertDialog(
                onDismissRequest = {
                    assertThat(dismissed).isFalse()
                    dismissed = true
                },
                confirmButton = { Button(onClick = {}) { Text("OK") } },
                text = { Text("Dialog body text") },
            )
        }

        rule.waitForIdle()
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)

        rule.runOnIdle { assertThat(dismissed).isTrue() }
    }

    @Test
    fun layoutDirection_rtl_inheritedByDialogWindow() {
        var textLayoutDirection: LayoutDirection? = null
        var buttonLayoutDirection: LayoutDirection? = null
        lateinit var dialogView: View
        rule.setGlimmerThemeContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                AlertDialog(
                    onDismissRequest = {},
                    confirmButton = {
                        buttonLayoutDirection = LocalLayoutDirection.current
                        Button(onClick = {}) { Text("OK") }
                    },
                    text = {
                        textLayoutDirection = LocalLayoutDirection.current
                        dialogView = LocalView.current
                        Text("Dialog body text")
                    },
                )
            }
        }

        rule.runOnIdle {
            assertThat(textLayoutDirection).isEqualTo(LayoutDirection.Rtl)
            assertThat(buttonLayoutDirection).isEqualTo(LayoutDirection.Rtl)
            assertThat(dialogView.layoutDirection).isEqualTo(View.LAYOUT_DIRECTION_RTL)
        }
    }

    @Test
    fun contentAlignment_rtl_alignsBodyTextRightAndCentersTitleAndIcon() {
        var titleTextAlign: TextAlign? = null
        var bodyTextAlign: TextAlign? = null
        var titleLayout: TextLayoutResult? = null
        var bodyLayout: TextLayoutResult? = null
        rule.setGlimmerThemeContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                AlertDialog(
                    onDismissRequest = {},
                    modifier = Modifier.width(256.dp).testTag("dialog"),
                    confirmButton = { Button(onClick = {}) { Text("OK") } },
                    icon = { Box(Modifier.size(16.dp).testTag("icon")) },
                    title = {
                        titleTextAlign = LocalTextStyle.current.textAlign
                        Text(
                            text = "Hi",
                            modifier = Modifier.fillMaxWidth(),
                            onTextLayout = { titleLayout = it },
                        )
                    },
                    text = {
                        bodyTextAlign = LocalTextStyle.current.textAlign
                        Text(
                            text = "Hi",
                            modifier = Modifier.fillMaxWidth(),
                            onTextLayout = { bodyLayout = it },
                        )
                    },
                )
            }
        }

        rule.runOnIdle {
            assertThat(titleTextAlign).isEqualTo(TextAlign.Center)
            assertThat(bodyTextAlign).isEqualTo(TextAlign.Start)
            val resolvedTitleLayout = requireNotNull(titleLayout)
            val titleCenterX =
                (resolvedTitleLayout.getLineLeft(0) + resolvedTitleLayout.getLineRight(0)) / 2f
            assertThat(titleCenterX).isWithin(1f).of(resolvedTitleLayout.size.width / 2f)
            val resolvedBodyLayout = requireNotNull(bodyLayout)
            assertThat(resolvedBodyLayout.getLineRight(0))
                .isWithin(1f)
                .of(resolvedBodyLayout.size.width.toFloat())
            assertThat(resolvedBodyLayout.getLineLeft(0)).isGreaterThan(0f)
        }
        val dialogBounds = rule.onNodeWithTag("dialog").getBoundsInRoot()
        val iconBounds = rule.onNodeWithTag("icon").getBoundsInRoot()
        ((iconBounds.left + iconBounds.right) / 2).assertIsEqualTo(
            (dialogBounds.left + dialogBounds.right) / 2,
            "icon center x",
        )
    }

    @Test
    fun layoutDirectionChange_ltrToRtl_updatesDialogAndMirrorsLayout() {
        var layoutDirection by mutableStateOf(LayoutDirection.Ltr)
        var observedLayoutDirection: LayoutDirection? = null
        rule.setGlimmerThemeContent {
            CompositionLocalProvider(LocalLayoutDirection provides layoutDirection) {
                AlertDialog(
                    onDismissRequest = {},
                    modifier = Modifier.testTag("dialog"),
                    containerContentPadding = PaddingValues(start = 40.dp, end = 8.dp),
                    confirmButton = {
                        Button(modifier = Modifier.testTag("confirm"), onClick = {}) {
                            Text("Confirm")
                        }
                    },
                    dismissButton = {
                        Button(modifier = Modifier.testTag("dismiss"), onClick = {}) {
                            Text("Dismiss")
                        }
                    },
                    text = {
                        observedLayoutDirection = LocalLayoutDirection.current
                        Box(Modifier.fillMaxWidth().height(16.dp).testTag("body"))
                    },
                )
            }
        }

        rule.runOnIdle { assertThat(observedLayoutDirection).isEqualTo(LayoutDirection.Ltr) }
        val ltrDialogBounds = rule.onNodeWithTag("dialog").getBoundsInRoot()
        val ltrBodyBounds = rule.onNodeWithTag("body").getBoundsInRoot()
        val ltrConfirmBounds = rule.onNodeWithTag("confirm").getBoundsInRoot()
        val ltrDismissBounds = rule.onNodeWithTag("dismiss").getBoundsInRoot()
        val ltrLeftInset = ltrBodyBounds.left - ltrDialogBounds.left
        val ltrRightInset = ltrDialogBounds.right - ltrBodyBounds.right
        assertThat(ltrConfirmBounds.right).isLessThan(ltrDismissBounds.left)
        assertThat(ltrLeftInset).isGreaterThan(ltrRightInset)
        rule.onNodeWithTag("confirm").assertIsFocused()

        rule.runOnIdle { layoutDirection = LayoutDirection.Rtl }
        rule.waitForIdle()

        rule.runOnIdle { assertThat(observedLayoutDirection).isEqualTo(LayoutDirection.Rtl) }
        val rtlDialogBounds = rule.onNodeWithTag("dialog").getBoundsInRoot()
        val rtlBodyBounds = rule.onNodeWithTag("body").getBoundsInRoot()
        val rtlConfirmBounds = rule.onNodeWithTag("confirm").getBoundsInRoot()
        val rtlDismissBounds = rule.onNodeWithTag("dismiss").getBoundsInRoot()
        assertThat(rtlDismissBounds.right).isLessThan(rtlConfirmBounds.left)
        (rtlBodyBounds.left - rtlDialogBounds.left).assertIsEqualTo(ltrRightInset, "rtl left inset")
        (rtlDialogBounds.right - rtlBodyBounds.right).assertIsEqualTo(
            ltrLeftInset,
            "rtl right inset",
        )
        rule.onNodeWithTag("confirm").assertIsFocused()
    }
}
