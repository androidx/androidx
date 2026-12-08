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

package androidx.compose.foundation.text.contextmenu.internal

import android.view.Menu
import androidx.compose.foundation.ComposeFoundationFlags
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.FocusedWindowTest
import androidx.compose.foundation.text.PlatformSelectionBehaviorsRule
import androidx.compose.foundation.text.contextmenu.test.SpyTextActionModeCallback
import androidx.compose.foundation.text.contextmenu.test.assertNotNull
import androidx.compose.foundation.text.contextmenu.test.assertShown
import androidx.compose.foundation.text.contextmenu.test.items
import androidx.compose.foundation.text.input.internal.selection.FakeClipboard
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.sp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.MediumTest
import com.google.common.truth.Truth.assertThat
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * End-to-end regression tests for b/569965605 verifying that dismissing the platform floating text
 * context menu toolbar in [SelectionContainer] and [BasicTextField] does not trigger extra menu or
 * bounds invalidations before the platform `ActionMode` finishes.
 */
@OptIn(ExperimentalFoundationApi::class)
@MediumTest
@RunWith(AndroidJUnit4::class)
class AndroidTextContextMenuToolbarDismissTest : FocusedWindowTest {

    @get:Rule val rule = createComposeRule()
    @get:Rule val platformSelectionBehaviorsRule = PlatformSelectionBehaviorsRule()

    @Test
    fun selectionContainer_copy_doesNotInvalidateToolbarBeforeFinish() {
        assumeTrue(ComposeFoundationFlags.isTextContextMenuToolbarDismissAnimationFixEnabled)
        assertDismissDoesNotInvalidate(
            content = {
                SelectionContainer {
                    BasicText(
                        text = SAMPLE_TEXT,
                        style = TextStyle(fontSize = 20.sp),
                        modifier = Modifier.testTag(TAG),
                    )
                }
            },
            dismiss = { spy -> clickCopy(spy) },
        )
    }

    @Test
    fun selectionContainer_tapToDeselect_doesNotInvalidateToolbarBeforeFinish() {
        assumeTrue(ComposeFoundationFlags.isTextContextMenuToolbarDismissAnimationFixEnabled)
        assertDismissDoesNotInvalidate(
            content = {
                SelectionContainer {
                    BasicText(
                        text = SAMPLE_TEXT,
                        style = TextStyle(fontSize = 20.sp),
                        modifier = Modifier.testTag(TAG),
                    )
                }
            },
            dismiss = { tapToDeselect() },
        )
    }

    @Test
    fun basicTextField_copy_doesNotInvalidateToolbarBeforeFinish() {
        assumeTrue(ComposeFoundationFlags.isTextContextMenuToolbarDismissAnimationFixEnabled)
        assertDismissDoesNotInvalidate(
            content = {
                BasicTextField(
                    state = rememberTextFieldState(SAMPLE_TEXT),
                    textStyle = TextStyle(fontSize = 20.sp),
                    modifier = Modifier.testTag(TAG),
                )
            },
            dismiss = { spy -> clickCopy(spy) },
        )
    }

    @Test
    fun basicTextField_tapToDeselect_doesNotInvalidateToolbarBeforeFinish() {
        assumeTrue(ComposeFoundationFlags.isTextContextMenuToolbarDismissAnimationFixEnabled)
        assertDismissDoesNotInvalidate(
            content = {
                BasicTextField(
                    state = rememberTextFieldState(SAMPLE_TEXT),
                    textStyle = TextStyle(fontSize = 20.sp),
                    modifier = Modifier.testTag(TAG),
                )
            },
            dismiss = { tapToDeselect() },
        )
    }

    private fun assertDismissDoesNotInvalidate(
        content: @Composable () -> Unit,
        dismiss: (SpyTextActionModeCallback) -> Unit,
    ) {
        val spy = SpyTextActionModeCallback()
        rule.setTextFieldTestContent {
            CompositionLocalProvider(LocalClipboard provides FakeClipboard()) {
                ProvidePlatformTextContextMenuToolbar(
                    callbackInjector = { spy.apply { delegate = it } }
                ) {
                    content()
                }
            }
        }

        rule.onNodeWithTag(TAG).performTouchInput { longClick() }
        rule.waitUntil(5_000) { spy.menu != null }
        rule.waitForIdle()
        spy.assertShown(shown = true)
        val initialRect = assertNotNull(spy.contentRect)
        assertThat(initialRect).isNotEqualTo(Rect.Zero)
        assertThat(initialRect.width).isGreaterThan(0f)

        val prepareCountBefore = spy.onPrepareActionModeCount
        val contentRectCountBefore = spy.onGetContentRectCount

        dismiss(spy)
        rule.waitForIdle()

        spy.assertShown(shown = false)
        assertThat(spy.onPrepareActionModeCount).isEqualTo(prepareCountBefore)
        assertThat(spy.onGetContentRectCount).isEqualTo(contentRectCountBefore)
        assertThat(spy.contentRect).isEqualTo(initialRect)
    }

    private fun clickCopy(spy: SpyTextActionModeCallback) {
        val menu = assertNotNull(spy.menu)
        val copyItem = menu.items().first { it.itemId == android.R.id.copy }
        rule.runOnUiThread {
            menu.performIdentifierAction(copyItem.itemId, Menu.FLAG_PERFORM_NO_CLOSE)
        }
    }

    private fun tapToDeselect() {
        rule.onNodeWithTag(TAG).performTouchInput { click(Offset(10f, centerY)) }
    }

    private companion object {
        const val TAG = "text"
        const val SAMPLE_TEXT = "alpha beta gamma"
    }
}
