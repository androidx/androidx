/*
 * Copyright 2020 The Android Open Source Project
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

package androidx.compose.ui

import android.content.Context
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Region
import android.os.Build
import android.os.Build.VERSION.SDK_INT
import android.os.Build.VERSION_CODES.P
import android.os.Build.VERSION_CODES.R
import android.os.Bundle
import android.text.SpannableString
import android.text.Spanned
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.view.View
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityEvent.CONTENT_CHANGE_TYPE_TEXT
import android.view.accessibility.AccessibilityEvent.CONTENT_CHANGE_TYPE_UNDEFINED
import android.view.accessibility.AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED
import android.view.accessibility.AccessibilityEvent.TYPE_VIEW_TEXT_SELECTION_CHANGED
import android.view.accessibility.AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityNodeInfo.EXTRA_DATA_RENDERING_INFO_KEY
import android.view.accessibility.AccessibilityNodeInfo.EXTRA_DATA_TEXT_CHARACTER_LOCATION_ARG_LENGTH
import android.view.accessibility.AccessibilityNodeInfo.EXTRA_DATA_TEXT_CHARACTER_LOCATION_ARG_START_INDEX
import android.view.accessibility.AccessibilityNodeInfo.EXTRA_DATA_TEXT_CHARACTER_LOCATION_KEY
import android.view.accessibility.AccessibilityRecord
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Switch
import androidx.compose.material.Text
import androidx.compose.material.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.autofill.ContentDataType
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.autofill.FillableData
import androidx.compose.ui.autofill.createFromText
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.toRect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.node.LayoutNode
import androidx.compose.ui.platform.AndroidComposeView
import androidx.compose.ui.platform.AndroidComposeViewAccessibilityDelegateCompat
import androidx.compose.ui.platform.AndroidComposeViewAccessibilityDelegateCompat.Companion.CONTENT_CHANGE_TYPE_CHECKED
import androidx.compose.ui.platform.AndroidComposeViewAccessibilityDelegateCompat.Companion.ExtraDataShapeRectCornersKey
import androidx.compose.ui.platform.AndroidComposeViewAccessibilityDelegateCompat.Companion.ExtraDataShapeRectKey
import androidx.compose.ui.platform.AndroidComposeViewAccessibilityDelegateCompat.Companion.ExtraDataShapeRegionKey
import androidx.compose.ui.platform.AndroidComposeViewAccessibilityDelegateCompat.Companion.ExtraDataShapeTypeKey
import androidx.compose.ui.platform.AndroidComposeViewAccessibilityDelegateCompat.Companion.InvalidId
import androidx.compose.ui.platform.ExperimentalComposeUiHostApi
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testClipEntry
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.InputTextSuggestionState
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.RoleFakeNodeIdOffset
import androidx.compose.ui.semantics.ScrollAxisRange
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.accessibilityClassName
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.contentDataType
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.copyText
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.cutText
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.dismiss
import androidx.compose.ui.semantics.editableText
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.fillableData
import androidx.compose.ui.semantics.focused
import androidx.compose.ui.semantics.getTextLayoutResult
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.hintText
import androidx.compose.ui.semantics.horizontalScrollAxisRange
import androidx.compose.ui.semantics.inputText
import androidx.compose.ui.semantics.inputTextSuggestionState
import androidx.compose.ui.semantics.isEditable
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.maxTextLength
import androidx.compose.ui.semantics.onAutofillText
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onFillData
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.password
import androidx.compose.ui.semantics.pasteText
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.semanticsId
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.setSelection
import androidx.compose.ui.semantics.setText
import androidx.compose.ui.semantics.shape
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.semantics.text
import androidx.compose.ui.semantics.textCompositionRange
import androidx.compose.ui.semantics.textSelectionRange
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.TestActivity
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityEventCompat.CONTENT_CHANGE_TYPE_CONTENT_DESCRIPTION
import androidx.core.view.accessibility.AccessibilityEventCompat.CONTENT_CHANGE_TYPE_CONTENT_INVALID
import androidx.core.view.accessibility.AccessibilityEventCompat.CONTENT_CHANGE_TYPE_ERROR
import androidx.core.view.accessibility.AccessibilityEventCompat.CONTENT_CHANGE_TYPE_STATE_DESCRIPTION
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.ACTION_CLICK
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.ACTION_COLLAPSE
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.ACTION_DISMISS
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.ACTION_EXPAND
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.ACTION_PASTE
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.RangeInfoCompat.RANGE_TYPE_FLOAT
import androidx.core.view.accessibility.AccessibilityNodeProviderCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.FlakyTest
import androidx.test.filters.MediumTest
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.truth.Correspondence
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@OptIn(ExperimentalComposeUiHostApi::class)
@MediumTest
@RunWith(AndroidJUnit4::class)
class AndroidComposeViewAccessibilityDelegateCompatTest {
    @get:Rule val rule = createAndroidComposeRule<TestActivity>()

    private val tag = "tag"
    private lateinit var androidComposeView: AndroidComposeView
    private val dispatchedAccessibilityEvents = mutableListOf<AccessibilityEvent>()
    private val accessibilityEventLoopIntervalMs = 100L

    @Test
    fun testPopulateAccessibilityNodeInfoProperties_general() {
        // Arrange.
        val clickActionLabel = "click"
        val dismissActionLabel = "dismiss"
        val expandActionLabel = "expand"
        val collapseActionLabel = "collapse"
        val state = "checked"
        rule.setContentWithAccessibilityEnabled {
            Box(
                Modifier.size(10.dp).semantics {
                    stateDescription = "checked"
                    testTag = tag
                    testTagsAsResourceId = true
                    heading()
                    onClick(clickActionLabel) { true }
                    dismiss(dismissActionLabel) { true }
                    expand(expandActionLabel) { true }
                    collapse(collapseActionLabel) { true }
                }
            )
        }
        val virtualViewId = rule.onNodeWithTag(tag).semanticsId()

        // Act.
        val info = rule.runOnIdle { androidComposeView.createAccessibilityNodeInfo(virtualViewId) }

        // Assert.
        rule.runOnIdle {
            assertThat(info.className).isEqualTo("android.view.View")
            assertThat(info.actionList)
                .comparingElementsUsing(IdAndLabel)
                .containsAtLeast(
                    AccessibilityActionCompat(ACTION_CLICK, clickActionLabel),
                    AccessibilityActionCompat(ACTION_DISMISS, dismissActionLabel),
                    AccessibilityActionCompat(ACTION_EXPAND, expandActionLabel),
                    AccessibilityActionCompat(ACTION_COLLAPSE, collapseActionLabel),
                )
            assertThat(info.stateDescription).isEqualTo(state)
            assertThat(info.viewIdResourceName).isEqualTo(tag)
            assertThat(info.isHeading).isTrue()
            assertThat(info.isClickable).isTrue()
            assertThat(info.isVisibleToUser).isTrue()
            assertThat(info.isImportantForAccessibility).isTrue()
        }
    }

    @Test
    fun testAccessibilityStateTransition_affectsNodeInfo() {
        // Trigger UiAutomation to enable system accessibility
        val uiAutomation = InstrumentationRegistry.getInstrumentation().uiAutomation
        assertThat(uiAutomation).isNotNull()

        lateinit var view: AndroidComposeView
        rule.setContent {
            view = LocalView.current as AndroidComposeView
            Box(
                Modifier.size(10.dp).semantics {
                    testTag = tag
                    contentDescription = "test"
                }
            )
        }
        val provider = view.accessibilityNodeProvider
        val callback = view.composeViewContext.callback

        // Verify that system accessibility is indeed enabled now
        val am =
            view.context.getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager
        assertThat(am.isEnabled).isTrue()

        // 1. Force disable accessibility in our cache
        rule.runOnIdle {
            callback.onAccessibilityStateChanged(false)
            callback.onTouchExplorationStateChanged(false)
        }

        // Requesting invalid ID should return non-null empty info (Assistant workaround)
        val emptyInfo = rule.runOnIdle { provider.createAccessibilityNodeInfo(InvalidId) }
        assertThat(emptyInfo).isNotNull()
        assertThat(emptyInfo!!.contentDescription).isNull()

        // 2. Enable accessibility in our cache
        rule.runOnIdle {
            callback.onAccessibilityStateChanged(true)
            callback.onTouchExplorationStateChanged(true)
        }

        // Requesting invalid ID should now return null (standard behavior when enabled)
        val nullInfo = rule.runOnIdle { provider.createAccessibilityNodeInfo(InvalidId) }
        assertThat(nullInfo).isNull()
    }

    @Test
    fun testTouchExplorationTriggersAccessibilityFocus() {
        // Trigger UiAutomation to enable system accessibility
        val uiAutomation = InstrumentationRegistry.getInstrumentation().uiAutomation
        assertThat(uiAutomation).isNotNull()

        lateinit var view: AndroidComposeView
        rule.setContent {
            view = LocalView.current as AndroidComposeView
            Box(Modifier.size(10.dp).semantics { testTag = tag })
        }
        val provider = view.accessibilityNodeProvider
        val callback = view.composeViewContext.callback

        val virtualViewId = rule.onNodeWithTag(tag).semanticsId()

        // Ensure system accessibility is enabled (via UiAutomation)
        val am =
            view.context.getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager
        assertThat(am.isEnabled).isTrue()

        // 1. Initially, disable touch exploration (but keep accessibility enabled)
        rule.runOnIdle {
            callback.onAccessibilityStateChanged(true)
            callback.onTouchExplorationStateChanged(false)
        }

        // Verify node is not focused initially
        val infoInitially = rule.runOnIdle { view.createAccessibilityNodeInfo(virtualViewId) }
        assertThat(infoInitially.isAccessibilityFocused).isFalse()

        // Requesting accessibility focus should FAIL
        val focusedInitially = rule.runOnIdle {
            provider.performAction(
                virtualViewId,
                AccessibilityNodeInfoCompat.ACTION_ACCESSIBILITY_FOCUS,
                null,
            )
        }
        assertThat(focusedInitially).isFalse()

        val infoAfterFailedFocus = rule.runOnIdle {
            view.createAccessibilityNodeInfo(virtualViewId)
        }
        assertThat(infoAfterFailedFocus.isAccessibilityFocused).isFalse()

        // 2. Enable touch exploration
        rule.runOnIdle { callback.onTouchExplorationStateChanged(true) }

        // Requesting accessibility focus should SUCCEED
        val focusedAfter = rule.runOnIdle {
            provider.performAction(
                virtualViewId,
                AccessibilityNodeInfoCompat.ACTION_ACCESSIBILITY_FOCUS,
                null,
            )
        }
        assertThat(focusedAfter).isTrue()

        // Verify node IS focused now
        val infoAfterSuccessFocus = rule.runOnIdle {
            view.createAccessibilityNodeInfo(virtualViewId)
        }
        assertThat(infoAfterSuccessFocus.isAccessibilityFocused).isTrue()
    }

    @Test
    fun testPopulateAccessibilityNodeInfoProperties_screenReaderFocusable_mergingDescendants() {
        // Arrange.
        rule.setContentWithAccessibilityEnabled {
            Box(Modifier.size(10.dp).semantics(mergeDescendants = true) { testTag = tag })
        }
        val virtualViewId = rule.onNodeWithTag(tag).semanticsId()

        // Act.
        val info = rule.runOnIdle { androidComposeView.createAccessibilityNodeInfo(virtualViewId) }

        // Assert.
        rule.runOnIdle { assertThat(info.isScreenReaderFocusable).isTrue() }
    }

    @Test
    fun testPopulateAccessibilityNodeInfoProperties_screenReaderFocusable_notMergingDescendants() {
        // Arrange.
        rule.setContentWithAccessibilityEnabled {
            Box(Modifier.size(10.dp).semantics(mergeDescendants = false) { testTag = tag })
        }
        val virtualViewId = rule.onNodeWithTag(tag).semanticsId()

        // Act.
        val info = rule.runOnIdle { androidComposeView.createAccessibilityNodeInfo(virtualViewId) }

        // Assert.
        rule.runOnIdle { assertThat(info.isScreenReaderFocusable).isFalse() }
    }

    @Test
    fun testPopulateAccessibilityNodeInfoProperties_screenReaderFocusable_speakable() {
        // Arrange.
        rule.setContentWithAccessibilityEnabled {
            Box(
                Modifier.size(10.dp).semantics(mergeDescendants = false) {
                    testTag = tag
                    text = AnnotatedString("Example text")
                }
            )
        }
        val virtualViewId = rule.onNodeWithTag(tag).semanticsId()

        // Act.
        val info = rule.runOnIdle { androidComposeView.createAccessibilityNodeInfo(virtualViewId) }

        // Assert.
        rule.runOnIdle { assertThat(info.isScreenReaderFocusable).isTrue() }
    }

    @Test
    fun testPopulateAccessibilityNodeInfoProperties_screenReaderFocusable_speakableTextWithLinks() {
        // Arrange.
        rule.setContentWithAccessibilityEnabled {
            BasicText(
                text =
                    buildAnnotatedString {
                        append("Text with")
                        val link = LinkAnnotation.Url("url")
                        withLink(link) { append("link") }
                    },
                modifier = Modifier.testTag(tag),
            )
        }
        val virtualViewId = rule.onNodeWithTag(tag).semanticsId()

        // Act.
        val info = rule.runOnIdle { androidComposeView.createAccessibilityNodeInfo(virtualViewId) }

        // Assert.
        rule.runOnIdle { assertThat(info.isScreenReaderFocusable).isTrue() }
    }

    @Test
    fun testPopulateAccessibilityNodeInfoProperties_disabled() {
        // Arrange.
        rule.setContentWithAccessibilityEnabled {
            val clipboard = LocalClipboard.current
            LaunchedEffect(clipboard) { clipboard.setClipEntry(testClipEntry("test")) }
            Box(
                Modifier.size(10.dp).semantics(mergeDescendants = true) {
                    testTag = tag
                    disabled()
                    editableText = AnnotatedString("text")
                    horizontalScrollAxisRange = ScrollAxisRange({ 0f }, { 5f })
                    onClick { true }
                    onLongClick { true }
                    copyText { true }
                    pasteText { true }
                    cutText { true }
                    setText { true }
                    setSelection { _, _, _ -> true }
                    dismiss { true }
                    expand { true }
                    collapse { true }
                }
            )
        }
        val virtualViewId = rule.onNodeWithTag(tag).semanticsId()

        // Act.
        val info = rule.runOnIdle { androidComposeView.createAccessibilityNodeInfo(virtualViewId) }

        // Assert.
        rule.runOnIdle {
            assertThat(info.isClickable).isTrue()
            assertThat(info.isLongClickable).isTrue()
            assertThat(info.actionList)
                .comparingElementsUsing(IdAndLabel)
                .containsNoneOf(
                    AccessibilityActionCompat.ACTION_CLICK,
                    AccessibilityActionCompat.ACTION_COLLAPSE,
                    AccessibilityActionCompat.ACTION_CUT,
                    AccessibilityActionCompat.ACTION_DISMISS,
                    AccessibilityActionCompat.ACTION_EXPAND,
                    AccessibilityActionCompat.ACTION_LONG_CLICK,
                    AccessibilityActionCompat.ACTION_PAGE_DOWN,
                    AccessibilityActionCompat.ACTION_PAGE_LEFT,
                    AccessibilityActionCompat.ACTION_PAGE_RIGHT,
                    AccessibilityActionCompat.ACTION_PAGE_UP,
                    AccessibilityActionCompat.ACTION_PASTE,
                    AccessibilityActionCompat.ACTION_SET_TEXT,
                    AccessibilityActionCompat.ACTION_SCROLL_FORWARD,
                    AccessibilityActionCompat.ACTION_SCROLL_RIGHT,
                )
            assertThat(info.actionList)
                .comparingElementsUsing(IdAndLabel)
                .containsAtLeast(
                    AccessibilityActionCompat.ACTION_COPY,
                    // This is the default ACTION_SET_SELECTION.
                    AccessibilityActionCompat.ACTION_SET_SELECTION,
                )
        }
    }

    @Test
    fun testPopulateAccessibilityNodeInfoProperties_buttonRole() {
        // Arrange.
        rule.setContentWithAccessibilityEnabled {
            Box(
                Modifier.size(10.dp).semantics(mergeDescendants = true) {
                    testTag = tag
                    role = Role.Button
                }
            )
        }
        val virtualViewId = rule.onNodeWithTag(tag).semanticsId()

        // Act.
        val info = rule.runOnIdle { androidComposeView.createAccessibilityNodeInfo(virtualViewId) }

        // Assert.
        rule.runOnIdle { assertThat(info.className).isEqualTo("android.widget.Button") }
    }

    @Test
    fun testPopulateAccessibilityNodeInfoProperties_switchRole() {
        // Arrange.
        rule.setContentWithAccessibilityEnabled {
            Box(
                Modifier.size(10.dp).semantics(mergeDescendants = true) {
                    testTag = tag
                    role = Role.Switch
                }
            )
        }
        val virtualViewId = rule.onNodeWithTag(tag).semanticsId()

        // Act.
        val info = rule.runOnIdle { androidComposeView.createAccessibilityNodeInfo(virtualViewId) }

        // Assert.
        rule.runOnIdle { assertThat(info.className).isEqualTo("android.view.View") }
    }

    @Test
    fun testPopulateAccessibilityNodeInfoProperties_switchRoleDescription() {
        // Arrange.
        rule.setContentWithAccessibilityEnabled {
            Box(
                Modifier.size(10.dp).semantics(mergeDescendants = true) {
                    testTag = tag
                    role = Role.Switch
                }
            )
        }
        val virtualViewId = rule.onNodeWithTag(tag).semanticsId()

        // Act.
        val info = rule.runOnIdle { androidComposeView.createAccessibilityNodeInfo(virtualViewId) }

        // Assert.
        rule.runOnIdle { assertThat(info.roleDescription).isEqualTo("Switch") }
    }

    @Test
    fun testPopulateAccessibilityNodeInfoProperties_checkBoxRole() {
        // Arrange.
        rule.setContentWithAccessibilityEnabled {
            Box(
                Modifier.size(10.dp).semantics(mergeDescendants = true) {
                    testTag = tag
                    role = Role.Checkbox
                }
            )
        }
        val virtualViewId = rule.onNodeWithTag(tag).semanticsId()

        // Act.
        val info = rule.runOnIdle { androidComposeView.createAccessibilityNodeInfo(virtualViewId) }

        // Assert.
        rule.runOnIdle { assertThat(info.className).isEqualTo("android.widget.CheckBox") }
    }

    @Test
    fun testPopulateAccessibilityNodeInfoProperties_radioButtonRole() {
        // Arrange.
        rule.setContentWithAccessibilityEnabled {
            Box(
                Modifier.size(10.dp).semantics(mergeDescendants = true) {
                    testTag = tag
                    role = Role.RadioButton
                }
            )
        }
        val virtualViewId = rule.onNodeWithTag(tag).semanticsId()

        // Act.
        val info = rule.runOnIdle { androidComposeView.createAccessibilityNodeInfo(virtualViewId) }

        // Assert.
        rule.runOnIdle { assertThat(info.className).isEqualTo("android.widget.RadioButton") }
    }

    @Test
    fun testPopulateAccessibilityNodeInfoProperties_tabRole() {
        // Arrange.
        rule.setContentWithAccessibilityEnabled {
            Box(
                Modifier.size(10.dp).semantics(mergeDescendants = true) {
                    testTag = tag
                    role = Role.Tab
                }
            )
        }
        val virtualViewId = rule.onNodeWithTag(tag).semanticsId()

        // Act.
        val info = rule.runOnIdle { androidComposeView.createAccessibilityNodeInfo(virtualViewId) }

        // Assert.
        rule.runOnIdle { assertThat(info.roleDescription).isEqualTo("Tab") }
    }

    @Test
    fun testPopulateAccessibilityNodeInfoProperties_imageRole() {
        // Arrange.
        rule.setContentWithAccessibilityEnabled {
            Box(
                Modifier.size(10.dp).semantics(mergeDescendants = true) {
                    testTag = tag
                    role = Role.Image
                }
            )
        }
        val virtualViewId = rule.onNodeWithTag(tag).semanticsId()

        // Act.
        val info = rule.runOnIdle { androidComposeView.createAccessibilityNodeInfo(virtualViewId) }

        // Assert.
        rule.runOnIdle { assertThat(info.className).isEqualTo("android.widget.ImageView") }
    }

    @Test
    @SdkSuppress(minSdkVersion = 24)
    fun testIsNotImportant_empty() {
        // Arrange.
        rule.setContentWithAccessibilityEnabled {
            Box(Modifier.size(10.dp).semantics(mergeDescendants = false) { testTag = tag })
        }
        val virtualViewId = rule.onNodeWithTag(tag).semanticsId()

        // Act.
        val info = rule.runOnIdle { androidComposeView.createAccessibilityNodeInfo(virtualViewId) }

        // Assert.
        rule.runOnIdle { assertThat(info.isImportantForAccessibility).isFalse() }
    }

    @Test
    @SdkSuppress(minSdkVersion = 24)
    fun testIsImportant_emptyMerging() {
        // Arrange.
        rule.setContentWithAccessibilityEnabled {
            Box(Modifier.size(10.dp).semantics(mergeDescendants = true) { testTag = tag })
        }
        val virtualViewId = rule.onNodeWithTag(tag).semanticsId()

        // Act.
        val info = rule.runOnIdle { androidComposeView.createAccessibilityNodeInfo(virtualViewId) }

        // Assert.
        rule.runOnIdle { assertThat(info.isImportantForAccessibility).isTrue() }
    }

    @OptIn(ExperimentalComposeUiApi::class)
    @Test
    @SdkSuppress(minSdkVersion = 24)
    fun testIsNotImportant_testOnlyProperties() {
        // Arrange.
        rule.setContentWithAccessibilityEnabled {
            Box(
                Modifier.size(10.dp).semantics(mergeDescendants = false) {
                    testTag = tag
                    testTagsAsResourceId = true
                    hideFromAccessibility()
                }
            )
        }
        val virtualViewId = rule.onNodeWithTag(tag).semanticsId()

        // Act.
        val info = rule.runOnIdle { androidComposeView.createAccessibilityNodeInfo(virtualViewId) }

        // Assert.
        rule.runOnIdle { assertThat(info.isImportantForAccessibility).isFalse() }
    }

    @Test
    @SdkSuppress(minSdkVersion = 24)
    fun testIsNotImportant_autofillAndInputTextProperties() {
        // Arrange.
        rule.setContentWithAccessibilityEnabled {
            Box(
                Modifier.size(10.dp).semantics(mergeDescendants = false) {
                    testTag = tag
                    inputText = AnnotatedString("raw")
                    onFillData { true }
                    @Suppress("DEPRECATION") onAutofillText { true }
                    contentType = ContentType.Username
                    contentDataType = ContentDataType.Text
                    if (SDK_INT >= Build.VERSION_CODES.O) {
                        fillableData = checkNotNull(FillableData.createFromText("raw"))
                    }
                }
            )
        }
        val virtualViewId = rule.onNodeWithTag(tag).semanticsId()

        // Act.
        val info = rule.runOnIdle { androidComposeView.createAccessibilityNodeInfo(virtualViewId) }

        // Assert.
        rule.runOnIdle { assertThat(info.isImportantForAccessibility).isFalse() }
    }

    @Test
    @SdkSuppress(minSdkVersion = 24)
    fun testIsImportant_accessibilitySpeakableProperties_stateDescription() {
        // Arrange.
        rule.setContentWithAccessibilityEnabled {
            Box(
                Modifier.size(10.dp).semantics(mergeDescendants = false) {
                    testTag = tag
                    stateDescription = "stateDescription"
                    heading()
                }
            )
        }
        val virtualViewId = rule.onNodeWithTag(tag).semanticsId()

        // Act.
        val info = rule.runOnIdle { androidComposeView.createAccessibilityNodeInfo(virtualViewId) }

        // Assert.
        rule.runOnIdle { assertThat(info.isImportantForAccessibility).isTrue() }
    }

    @Test
    @SdkSuppress(minSdkVersion = 24)
    fun testIsImportant_accessibilitySpeakableProperties_onClick() {
        // Arrange.
        rule.setContentWithAccessibilityEnabled {
            Box(
                Modifier.size(10.dp).semantics(mergeDescendants = false) {
                    testTag = tag
                    onClick("clickLabel") { true }
                }
            )
        }
        val virtualViewId = rule.onNodeWithTag(tag).semanticsId()

        // Act.
        val info = rule.runOnIdle { androidComposeView.createAccessibilityNodeInfo(virtualViewId) }

        // Assert.
        rule.runOnIdle { assertThat(info.isImportantForAccessibility).isTrue() }
    }

    private val PickedDateKey = SemanticsPropertyKey<Long>("PickedDate")
    private var SemanticsPropertyReceiver.pickedDate by PickedDateKey

    @Test
    @SdkSuppress(minSdkVersion = 24)
    fun testIsNotImportant_customSemanticsProperty() {
        // Arrange.
        rule.setContentWithAccessibilityEnabled {
            Box(
                Modifier.size(10.dp).semantics(mergeDescendants = false) {
                    testTag = tag
                    pickedDate = 1445378400 // 2015-10-21
                }
            )
        }
        val virtualViewId = rule.onNodeWithTag(tag).semanticsId()

        // Act.
        val info = rule.runOnIdle { androidComposeView.createAccessibilityNodeInfo(virtualViewId) }

        // Assert.
        rule.runOnIdle { assertThat(info.isImportantForAccessibility).isFalse() }
    }

    @Test
    @SdkSuppress(minSdkVersion = 24)
    fun testIsNotImportant_clearedWithTestTag() {
        // Arrange.
        rule.setContentWithAccessibilityEnabled {
            Box(
                Modifier.size(10.dp)
                    .clearAndSetSemantics { testTag = tag }
                    .semantics(mergeDescendants = true) { stateDescription = "stateDescription" }
            ) {
                Box(Modifier.semantics { text = AnnotatedString("foo") })
            }
        }
        val virtualViewId = rule.onNodeWithTag(tag).semanticsId()

        // Act.
        val info = rule.runOnIdle { androidComposeView.createAccessibilityNodeInfo(virtualViewId) }

        // Assert.
        rule.runOnIdle { assertThat(info.isImportantForAccessibility).isFalse() }
    }

    @Test
    fun textNode_withRoleButton_className_button() {
        // Arrange.
        rule.setContentWithAccessibilityEnabled {
            Box(
                Modifier.size(10.dp).semantics(mergeDescendants = true) {
                    testTag = tag
                    text = AnnotatedString("text") // makes it a text node
                    role = Role.Button
                }
            )
        }
        val virtualViewId = rule.onNodeWithTag(tag).semanticsId()

        // Act.
        val info = rule.runOnIdle { androidComposeView.createAccessibilityNodeInfo(virtualViewId) }

        // Assert.
        rule.runOnIdle { assertThat(info.className).isEqualTo("android.widget.Button") }
    }

    @Test
    fun textFieldNode_withRoleButton_className_button() {
        // Arrange.
        rule.setContentWithAccessibilityEnabled {
            Box(
                Modifier.size(10.dp).semantics(mergeDescendants = true) {
                    testTag = tag
                    editableText = AnnotatedString("")
                    setText { true } // makes it a text field node
                    role = Role.Button
                }
            )
        }
        val virtualViewId = rule.onNodeWithTag(tag).semanticsId()

        // Act.
        val info = rule.runOnIdle { androidComposeView.createAccessibilityNodeInfo(virtualViewId) }

        // Assert.
        rule.runOnIdle { assertThat(info.className).isEqualTo("android.widget.Button") }
    }

    @Test
    fun className_overwrittenBy_explicitaccessibilityClassNameProperty() {
        // Arrange.
        rule.setContentWithAccessibilityEnabled {
            Box(
                Modifier.size(10.dp).semantics(mergeDescendants = true) {
                    accessibilityClassName = "asdf"
                    testTag = tag
                    role = Role.Image
                }
            )
        }
        val virtualViewId = rule.onNodeWithTag(tag).semanticsId()

        // Act.
        val info = rule.runOnIdle { androidComposeView.createAccessibilityNodeInfo(virtualViewId) }

        // Assert.
        rule.runOnIdle { assertThat(info.className).isEqualTo("asdf") }
    }

    @Test
    fun explicitaccessibilityClassNameProperty_childrenNotMergeable() {
        // Arrange.
        rule.setContentWithAccessibilityEnabled {
            Box(Modifier.size(10.dp).semantics(mergeDescendants = true) { testTag = tag }) {
                Box(Modifier.size(10.dp).semantics { accessibilityClassName = "a" })
                Box(Modifier.size(10.dp).semantics { accessibilityClassName = "b" })
            }
        }
        val virtualViewId = rule.onNodeWithTag(tag).semanticsId()

        // Act.
        val info = rule.runOnIdle { androidComposeView.createAccessibilityNodeInfo(virtualViewId) }

        // Assert.
        rule.runOnIdle {
            assertThat(info.className)
                .isEqualTo(AndroidComposeViewAccessibilityDelegateCompat.ClassName)
        }
    }

    @Test
    fun nodeWithTextAndLayoutResult_className_textView() {
        // Arrange.
        rule.setContentWithAccessibilityEnabled {
            Box(
                Modifier.size(10.dp).semantics(mergeDescendants = true) {
                    testTag = tag
                    text = AnnotatedString("")
                }
            )
        }
        val virtualViewId = rule.onNodeWithTag(tag).semanticsId()

        // Act.
        val info = rule.runOnIdle { androidComposeView.createAccessibilityNodeInfo(virtualViewId) }

        // Assert.
        rule.runOnIdle { assertThat(info.className).isEqualTo("android.widget.TextView") }
    }

    @Test
    fun testPopulateAccessibilityNodeInfoProperties_liveRegion() {
        // Arrange.
        val testTag1 = "TestTag1"
        val testTag2 = "TestTag2"
        rule.setContentWithAccessibilityEnabled {
            Row {
                Box(
                    Modifier.size(10.dp).semantics(mergeDescendants = true) {
                        testTag = testTag1
                        liveRegion = LiveRegionMode.Polite
                    }
                )
                Box(
                    Modifier.size(10.dp).semantics(mergeDescendants = true) {
                        testTag = testTag2
                        liveRegion = LiveRegionMode.Assertive
                    }
                )
            }
        }
        val virtualViewId1 = rule.onNodeWithTag(testTag1).semanticsId()
        val virtualViewId2 = rule.onNodeWithTag(testTag2).semanticsId()

        // Act.
        lateinit var info1: AccessibilityNodeInfoCompat
        lateinit var info2: AccessibilityNodeInfoCompat
        rule.runOnIdle {
            info1 = androidComposeView.createAccessibilityNodeInfo(virtualViewId1)
            info2 = androidComposeView.createAccessibilityNodeInfo(virtualViewId2)
        }

        // Assert.
        rule.runOnIdle {
            assertThat(info1.liveRegion).isEqualTo(ViewCompat.ACCESSIBILITY_LIVE_REGION_POLITE)
            assertThat(info2.liveRegion).isEqualTo(ViewCompat.ACCESSIBILITY_LIVE_REGION_ASSERTIVE)
        }
    }

    @FlakyTest(bugId = 403310024)
    @Test
    fun testPopulateAccessibilityNodeInfoProperties_liveRegionUpdate() {
        // Arrange.
        var liveRegionMode by mutableStateOf(LiveRegionMode.Polite)
        rule.setContentWithAccessibilityEnabled {
            Box(
                Modifier.size(10.dp).semantics(mergeDescendants = true) {
                    testTag = tag
                    liveRegion = liveRegionMode
                }
            )
        }
        val virtualViewId = rule.onNodeWithTag(tag).semanticsId()
        val info1 = rule.runOnIdle { androidComposeView.createAccessibilityNodeInfo(virtualViewId) }
        dispatchedAccessibilityEvents.clear()

        // Act.
        rule.runOnIdle { liveRegionMode = LiveRegionMode.Assertive }
        val info2 = rule.runOnIdle { androidComposeView.createAccessibilityNodeInfo(virtualViewId) }

        // Assert.
        rule.runOnIdle {
            assertThat(info1.liveRegion).isEqualTo(ViewCompat.ACCESSIBILITY_LIVE_REGION_POLITE)
            assertThat(dispatchedAccessibilityEvents)
                .comparingElementsUsing(AccessibilityEventComparator)
                .containsExactly(
                    AccessibilityEvent().apply {
                        eventType = TYPE_WINDOW_CONTENT_CHANGED
                        contentChangeTypes = CONTENT_CHANGE_TYPE_UNDEFINED
                    }
                )
            assertThat(info2.liveRegion).isEqualTo(ViewCompat.ACCESSIBILITY_LIVE_REGION_ASSERTIVE)
        }
    }

    @Test
    fun sendContentChange_whenMergingNodeDeletesPropertyStillSetByChild() {
        // Arrange.
        var parentHasDescription by mutableStateOf(true)
        rule.setContentWithAccessibilityEnabled {
            Box(
                Modifier.size(10.dp).semantics(mergeDescendants = true) {
                    testTag = tag
                    if (parentHasDescription) contentDescription = "parent"
                }
            ) {
                Box(Modifier.size(5.dp).semantics { contentDescription = "child" })
            }
        }
        val virtualViewId = rule.onNodeWithTag(tag).semanticsId()
        rule.runOnIdle { androidComposeView.createAccessibilityNodeInfo(virtualViewId) }
        dispatchedAccessibilityEvents.clear()

        // Act: the merged configuration still has a content description (from the child), but the
        // node's own configuration no longer does.
        rule.runOnIdle { parentHasDescription = false }
        rule.runOnIdle { rule.mainClock.advanceTimeBy(accessibilityEventLoopIntervalMs) }

        // Assert.
        rule.runOnIdle {
            assertThat(
                    dispatchedAccessibilityEvents.any {
                        it.eventType == TYPE_WINDOW_CONTENT_CHANGED &&
                            it.contentChangeTypes == CONTENT_CHANGE_TYPE_UNDEFINED
                    }
                )
                .isTrue()
        }
    }

    @Test
    fun testPopulateAccessibilityNodeInfoProperties_SeekBar() {
        // Arrange.
        val setProgressActionLabel = "setProgress"
        rule.mainClock.autoAdvance = false
        rule.setContentWithAccessibilityEnabled {
            Box(
                Modifier.size(10.dp).semantics(mergeDescendants = true) {
                    testTag = tag
                    progressBarRangeInfo = ProgressBarRangeInfo(0.5f, 0f..1f, 6)
                    setProgress(setProgressActionLabel) { true }
                }
            )
        }
        val virtualViewId = rule.onNodeWithTag(tag).semanticsId()

        // Act.
        val info = rule.runOnIdle { androidComposeView.createAccessibilityNodeInfo(virtualViewId) }

        // Assert.
        rule.runOnIdle {
            assertThat(info.className).isEqualTo("android.widget.SeekBar")
            assertThat(info.rangeInfo.type).isEqualTo(RANGE_TYPE_FLOAT)
            assertThat(info.rangeInfo.current).isEqualTo(0.5f)
            assertThat(info.rangeInfo.min).isEqualTo(0f)
            assertThat(info.rangeInfo.max).isEqualTo(1f)
            if (SDK_INT >= Build.VERSION_CODES.N) {
                assertThat(info.actionList)
                    .comparingElementsUsing(IdAndLabel)
                    .contains(
                        AccessibilityActionCompat(
                            android.R.id.accessibilityActionSetProgress,
                            setProgressActionLabel,
                        )
                    )
            }
        }
    }

    @Test
    fun testPopulateAccessibilityNodeInfoProperties_textField() {
        // Arrange.
        val setSelectionActionLabel = "setSelection"
        val setTextActionLabel = "setText"
        val text = "hello"
        rule.setContentWithAccessibilityEnabled {
            Box(
                Modifier.size(10.dp).semantics(mergeDescendants = true) {
                    testTag = tag
                    editableText = AnnotatedString(text)
                    textSelectionRange = TextRange(1)
                    focused = true
                    maxTextLength = 100
                    isEditable = true
                    getTextLayoutResult { true }
                    setText(setTextActionLabel) { true }
                    setSelection(setSelectionActionLabel) { _, _, _ -> true }
                }
            )
        }
        val virtualViewId = rule.onNodeWithTag(tag).semanticsId()

        // Act.
        val info = rule.runOnIdle { androidComposeView.createAccessibilityNodeInfo(virtualViewId) }

        // Assert.
        rule.runOnIdle {
            assertThat(info.className).isEqualTo("android.widget.EditText")
            assertThat(info.text).isEqualTo(SpannableString(text))
            assertThat(info.isFocusable).isTrue()
            assertThat(info.isFocused).isTrue()
            assertThat(info.isEditable).isTrue()
            assertThat(info.maxTextLength).isEqualTo(100)
            assertThat(info.actionList)
                .comparingElementsUsing(IdAndLabel)
                .containsAtLeast(
                    AccessibilityActionCompat(
                        AccessibilityNodeInfoCompat.ACTION_SET_SELECTION,
                        setSelectionActionLabel,
                    ),
                    AccessibilityActionCompat(
                        AccessibilityNodeInfoCompat.ACTION_SET_TEXT,
                        setTextActionLabel,
                    ),
                    AccessibilityActionCompat.ACTION_NEXT_AT_MOVEMENT_GRANULARITY,
                    AccessibilityActionCompat.ACTION_PREVIOUS_AT_MOVEMENT_GRANULARITY,
                )

            if (SDK_INT >= 37) {
                assertThat(info.unwrap().availableExtraData)
                    .containsExactly(
                        "androidx.compose.ui.semantics.id",
                        "androidx.compose.ui.semantics.testTag",
                        EXTRA_DATA_TEXT_CHARACTER_LOCATION_KEY,
                        EXTRA_DATA_RENDERING_INFO_KEY,
                    )
            } else if (SDK_INT >= 26) {
                assertThat(info.unwrap().availableExtraData)
                    .containsExactly(
                        "androidx.compose.ui.semantics.id",
                        "androidx.compose.ui.semantics.testTag",
                        EXTRA_DATA_TEXT_CHARACTER_LOCATION_KEY,
                    )
            }
        }
    }

    @Test
    fun testPopulateAccessibilityNodeInfoProperties_textField_no_maxTextLength() {
        // Arrange.
        val setSelectionActionLabel = "setSelection"
        val setTextActionLabel = "setText"
        val text = "hello"
        rule.setContentWithAccessibilityEnabled {
            Box(
                Modifier.size(10.dp).semantics(mergeDescendants = true) {
                    testTag = tag
                    editableText = AnnotatedString(text)
                    textSelectionRange = TextRange(1)
                    focused = true
                    isEditable = true
                    getTextLayoutResult { true }
                    setText(setTextActionLabel) { true }
                    setSelection(setSelectionActionLabel) { _, _, _ -> true }
                }
            )
        }
        val virtualViewId = rule.onNodeWithTag(tag).semanticsId()

        // Act.
        val info = rule.runOnIdle { androidComposeView.createAccessibilityNodeInfo(virtualViewId) }

        // Assert.
        rule.runOnIdle { assertThat(info.maxTextLength).isEqualTo(-1) }
    }

    @Test
    fun testPopulateAccessibilityNodeInfoProperties_textField_isEditable_false() {
        // Arrange.
        val text = "hello"
        rule.setContentWithAccessibilityEnabled {
            Box(
                Modifier.size(10.dp).semantics(mergeDescendants = true) {
                    testTag = tag
                    editableText = AnnotatedString(text)
                    isEditable = false
                }
            )
        }
        val virtualViewId = rule.onNodeWithTag(tag).semanticsId()

        // Act.
        val info = rule.runOnIdle { androidComposeView.createAccessibilityNodeInfo(virtualViewId) }

        // Assert.
        rule.runOnIdle {
            assertThat(info.className).isEqualTo("android.widget.EditText")
            assertThat(info.isEditable).isFalse()
        }
    }

    @Test
    fun testPopulateAccessibilityNodeInfoProperties_textField_readOnly() {
        // Arrange.
        rule.setContentWithAccessibilityEnabled {
            BasicTextField(
                rememberTextFieldState(),
                readOnly = true,
                modifier = Modifier.testTag(tag),
            )
        }
        val virtualViewId = rule.onNodeWithTag(tag).semanticsId()

        // Act.
        val info = rule.runOnIdle { androidComposeView.createAccessibilityNodeInfo(virtualViewId) }

        // Assert.
        rule.runOnIdle {
            assertThat(info.className).isEqualTo("android.widget.EditText")
            assertThat(info.isEditable).isFalse()
            assertThat(info.actionList)
                .comparingElementsUsing(IdAndLabel)
                .doesNotContain(
                    AccessibilityActionCompat(
                        AccessibilityNodeInfoCompat.ACTION_SET_TEXT,
                        "setText",
                    )
                )
        }
    }

    @Test
    fun testMovementGranularities_textField_focused() {
        // Arrange.
        rule.setContentWithAccessibilityEnabled {
            Box(
                Modifier.size(10.dp).semantics(mergeDescendants = true) {
                    testTag = tag
                    editableText = AnnotatedString("text")
                    textSelectionRange = TextRange(1)
                    focused = true
                    getTextLayoutResult { true }
                    setText { true }
                    setSelection { _, _, _ -> true }
                }
            )
        }
        val virtualViewId = rule.onNodeWithTag(tag).semanticsId()

        // Act.
        val info = rule.runOnIdle { androidComposeView.createAccessibilityNodeInfo(virtualViewId) }

        // Assert.
        rule.runOnIdle {
            assertThat(info.movementGranularities)
                .isEqualTo(
                    AccessibilityNodeInfoCompat.MOVEMENT_GRANULARITY_CHARACTER or
                        AccessibilityNodeInfoCompat.MOVEMENT_GRANULARITY_WORD or
                        AccessibilityNodeInfoCompat.MOVEMENT_GRANULARITY_PARAGRAPH or
                        AccessibilityNodeInfoCompat.MOVEMENT_GRANULARITY_LINE or
                        AccessibilityNodeInfoCompat.MOVEMENT_GRANULARITY_PAGE
                )
        }
    }

    @Test
    fun testMovementGranularities_textField_notFocused() {
        // Arrange.
        rule.setContentWithAccessibilityEnabled {
            Box(
                Modifier.size(10.dp).semantics(mergeDescendants = true) {
                    testTag = tag
                    editableText = AnnotatedString("text")
                    textSelectionRange = TextRange(1)
                    getTextLayoutResult { true }
                    setText { true }
                    setSelection { _, _, _ -> true }
                }
            )
        }
        val virtualViewId = rule.onNodeWithTag(tag).semanticsId()

        // Act.
        val info = rule.runOnIdle { androidComposeView.createAccessibilityNodeInfo(virtualViewId) }

        // Assert.
        rule.runOnIdle {
            assertThat(info.movementGranularities)
                .isEqualTo(
                    AccessibilityNodeInfoCompat.MOVEMENT_GRANULARITY_CHARACTER or
                        AccessibilityNodeInfoCompat.MOVEMENT_GRANULARITY_WORD or
                        AccessibilityNodeInfoCompat.MOVEMENT_GRANULARITY_PARAGRAPH
                )
        }
    }

    @Test
    fun testPopulateAccessibilityNodeInfoProperties_setContentInvalid_customDescription() {
        // Arrange.
        val errorDescription = "Invalid format"
        rule.setContentWithAccessibilityEnabled {
            Box(
                Modifier.size(10.dp).semantics(mergeDescendants = true) {
                    testTag = tag
                    error(errorDescription)
                }
            )
        }
        val virtualViewId = rule.onNodeWithTag(tag).semanticsId()

        // Act.
        val info = rule.runOnIdle { androidComposeView.createAccessibilityNodeInfo(virtualViewId) }

        // Assert.
        rule.runOnIdle {
            assertThat(info.isContentInvalid).isTrue()
            assertThat(info.error).isEqualTo(errorDescription)
        }
    }

    @Test
    fun testPopulateAccessibilityNodeInfoProperties_setContentInvalid_emptyDescription() {
        // Arrange.
        rule.setContentWithAccessibilityEnabled {
            Box(
                Modifier.size(10.dp).semantics(mergeDescendants = true) {
                    testTag = tag
                    error("")
                }
            )
        }
        val virtualViewId = rule.onNodeWithTag(tag).semanticsId()

        // Act.
        val info = rule.runOnIdle { androidComposeView.createAccessibilityNodeInfo(virtualViewId) }

        // Assert.
        rule.runOnIdle {
            assertThat(info.isContentInvalid).isTrue()
            assertThat(info.error.isEmpty()).isTrue()
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = 26)
    fun testPopulateShapeExtras_shapeSet_setsAllAvailableShapeExtraKeys() {
        // Arrange.
        rule.setContentWithAccessibilityEnabled {
            Box(
                Modifier.size(10.dp).semantics {
                    testTag = tag
                    shape = RectangleShape
                }
            )
        }
        val virtualViewId = rule.onNodeWithTag(tag).semanticsId()

        // Act.
        val info = rule.runOnIdle { androidComposeView.createAccessibilityNodeInfo(virtualViewId) }

        // Assert.
        rule.runOnIdle {
            assertThat(info.availableExtraData)
                .containsAtLeast(
                    ExtraDataShapeTypeKey,
                    ExtraDataShapeRectKey,
                    ExtraDataShapeRectCornersKey,
                    ExtraDataShapeRegionKey,
                )
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = 26)
    fun testPopulateShapeExtras_shapeUnset_doesNotSetShapeExtraKeys() {
        // Arrange.
        rule.setContentWithAccessibilityEnabled {
            Box(Modifier.size(10.dp).semantics { testTag = tag })
        }
        val virtualViewId = rule.onNodeWithTag(tag).semanticsId()

        // Act.
        val info = rule.runOnIdle { androidComposeView.createAccessibilityNodeInfo(virtualViewId) }

        // Assert.
        rule.runOnIdle {
            assertThat(info.availableExtraData)
                .containsNoneOf(
                    ExtraDataShapeTypeKey,
                    ExtraDataShapeRectKey,
                    ExtraDataShapeRectCornersKey,
                    ExtraDataShapeRegionKey,
                )
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = 26)
    fun testPopulateShapeExtras_requestShapeTypeExtra_rectangle() {
        // Arrange.
        rule.setContentWithAccessibilityEnabled {
            Box(
                Modifier.size(10.dp).semantics {
                    testTag = tag
                    shape = RectangleShape
                }
            )
        }
        val virtualViewId = rule.onNodeWithTag(tag).semanticsId()
        val info = rule.runOnIdle { androidComposeView.createAccessibilityNodeInfo(virtualViewId) }

        // Act.
        androidComposeView.composeAccessibilityDelegate
            .getAccessibilityNodeProvider(androidComposeView)
            .addExtraDataToAccessibilityNodeInfo(
                virtualViewId,
                info,
                ExtraDataShapeTypeKey,
                Bundle(),
            )

        // Assert.
        rule.runOnIdle {
            assertThat(info.extras.containsKey(ExtraDataShapeTypeKey)).isTrue()
            assertThat(info.extras.getInt(ExtraDataShapeTypeKey)).isEqualTo(0)

            assertThat(info.extras.containsKey(ExtraDataShapeRectKey)).isTrue()
            with(rule.density) {
                @Suppress("DEPRECATION")
                assertThat(info.extras.getParcelable<Rect>(ExtraDataShapeRectKey))
                    .isEqualTo(
                        Rect(
                            /* left = */ 0,
                            /* top = */ 0,
                            /* right = */ 10.dp.roundToPx(),
                            /* bottom = */ 10.dp.roundToPx(),
                        )
                    )
            }

            assertThat(info.extras.containsKey(ExtraDataShapeRectCornersKey)).isFalse()
            assertThat(info.extras.containsKey(ExtraDataShapeRegionKey)).isFalse()
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = 26)
    fun testPopulateShapeExtras_requestShapeExtra_rectangle() {
        // Arrange.
        rule.setContentWithAccessibilityEnabled {
            Box(
                Modifier.size(10.dp).semantics {
                    testTag = tag
                    shape = RectangleShape
                }
            )
        }
        val virtualViewId = rule.onNodeWithTag(tag).semanticsId()
        val info = rule.runOnIdle { androidComposeView.createAccessibilityNodeInfo(virtualViewId) }

        // Act.
        androidComposeView.composeAccessibilityDelegate
            .getAccessibilityNodeProvider(androidComposeView)
            .addExtraDataToAccessibilityNodeInfo(
                virtualViewId,
                info,
                ExtraDataShapeRectKey,
                Bundle(),
            )

        // Assert.
        rule.runOnIdle {
            assertThat(info.extras.containsKey(ExtraDataShapeRectKey)).isTrue()
            with(rule.density) {
                @Suppress("DEPRECATION")
                assertThat(info.extras.getParcelable<Rect>(ExtraDataShapeRectKey))
                    .isEqualTo(
                        Rect(
                            /* left = */ 0,
                            /* top = */ 0,
                            /* right = */ 10.dp.roundToPx(),
                            /* bottom = */ 10.dp.roundToPx(),
                        )
                    )
            }

            assertThat(info.extras.containsKey(ExtraDataShapeTypeKey)).isFalse()
            assertThat(info.extras.containsKey(ExtraDataShapeRectCornersKey)).isFalse()
            assertThat(info.extras.containsKey(ExtraDataShapeRegionKey)).isFalse()
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = 26)
    fun testPopulateShapeExtras_unmatchedShapeOnPaddedNode_usesOuterBounds() {
        // Arrange. A new Shape instance on every applySemantics call can't be matched to the
        // semantics modifier that provides it, so the shape falls back to the layout's outer
        // bounds (including padding), relative to the node bounds.
        rule.setContentWithAccessibilityEnabled {
            Box(
                Modifier.size(30.toDp()).padding(5.toDp()).semantics {
                    testTag = tag
                    shape =
                        object : Shape {
                            override fun createOutline(
                                size: Size,
                                layoutDirection: LayoutDirection,
                                density: Density,
                            ): Outline = Outline.Rectangle(size.toRect())
                        }
                }
            )
        }
        val virtualViewId = rule.onNodeWithTag(tag).semanticsId()
        val info = rule.runOnIdle { androidComposeView.createAccessibilityNodeInfo(virtualViewId) }

        // Act.
        androidComposeView.composeAccessibilityDelegate
            .getAccessibilityNodeProvider(androidComposeView)
            .addExtraDataToAccessibilityNodeInfo(
                virtualViewId,
                info,
                ExtraDataShapeRectKey,
                Bundle(),
            )

        // Assert.
        rule.runOnIdle {
            @Suppress("DEPRECATION")
            assertThat(info.extras.getParcelable<Rect>(ExtraDataShapeRectKey))
                .isEqualTo(Rect(-5, -5, 25, 25))
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = 26)
    fun testPopulateShapeExtras_requestShapeTypeExtra_roundedCornerRectangle() {
        // Arrange.
        rule.setContentWithAccessibilityEnabled {
            Box(
                Modifier.size(10.dp).semantics {
                    testTag = tag
                    shape = RoundedCornerShape(1.dp, 2.dp, 3.dp, 4.dp)
                }
            )
        }
        val virtualViewId = rule.onNodeWithTag(tag).semanticsId()
        val info = rule.runOnIdle { androidComposeView.createAccessibilityNodeInfo(virtualViewId) }

        // Act.
        androidComposeView.composeAccessibilityDelegate
            .getAccessibilityNodeProvider(androidComposeView)
            .addExtraDataToAccessibilityNodeInfo(
                virtualViewId,
                info,
                ExtraDataShapeTypeKey,
                Bundle(),
            )

        // Assert.
        rule.runOnIdle {
            assertThat(info.extras.containsKey(ExtraDataShapeTypeKey)).isTrue()
            assertThat(info.extras.getInt(ExtraDataShapeTypeKey)).isEqualTo(1)

            assertThat(info.extras.containsKey(ExtraDataShapeRectKey)).isTrue()
            with(rule.density) {
                @Suppress("DEPRECATION")
                assertThat(info.extras.getParcelable<Rect>(ExtraDataShapeRectKey))
                    .isEqualTo(
                        Rect(
                            /* left = */ 0,
                            /* top = */ 0,
                            /* right = */ 10.dp.roundToPx(),
                            /* bottom = */ 10.dp.roundToPx(),
                        )
                    )
            }

            assertThat(info.extras.containsKey(ExtraDataShapeRectCornersKey)).isTrue()
            val corners = info.extras.getFloatArray(ExtraDataShapeRectCornersKey)!!
            with(rule.density) {
                assertThat(corners)
                    .isEqualTo(
                        floatArrayOf(
                            1.dp.toPx(),
                            1.dp.toPx(),
                            2.dp.toPx(),
                            2.dp.toPx(),
                            3.dp.toPx(),
                            3.dp.toPx(),
                            4.dp.toPx(),
                            4.dp.toPx(),
                        )
                    )
            }

            assertThat(info.extras.containsKey(ExtraDataShapeRegionKey)).isFalse()
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = 26)
    fun testPopulateShapeExtras_requestShapeExtras_roundedCornerRectangle() {
        // Arrange.
        rule.setContentWithAccessibilityEnabled {
            Box(
                Modifier.size(10.dp).semantics {
                    testTag = tag
                    shape = RoundedCornerShape(1.dp, 2.dp, 3.dp, 4.dp)
                }
            )
        }
        val virtualViewId = rule.onNodeWithTag(tag).semanticsId()
        val info = rule.runOnIdle { androidComposeView.createAccessibilityNodeInfo(virtualViewId) }

        // Act 1.
        androidComposeView.composeAccessibilityDelegate
            .getAccessibilityNodeProvider(androidComposeView)
            .addExtraDataToAccessibilityNodeInfo(
                virtualViewId,
                info,
                ExtraDataShapeRectKey,
                Bundle(),
            )

        // Assert 1.
        rule.runOnIdle {
            assertThat(info.extras.containsKey(ExtraDataShapeRectKey)).isTrue()
            with(rule.density) {
                @Suppress("DEPRECATION")
                assertThat(info.extras.getParcelable<Rect>(ExtraDataShapeRectKey))
                    .isEqualTo(
                        Rect(
                            /* left = */ 0,
                            /* top = */ 0,
                            /* right = */ 10.dp.roundToPx(),
                            /* bottom = */ 10.dp.roundToPx(),
                        )
                    )
            }

            assertThat(info.extras.containsKey(ExtraDataShapeTypeKey)).isFalse()
            assertThat(info.extras.containsKey(ExtraDataShapeRectCornersKey)).isFalse()
            assertThat(info.extras.containsKey(ExtraDataShapeRegionKey)).isFalse()
        }

        // Act 2.
        androidComposeView.composeAccessibilityDelegate
            .getAccessibilityNodeProvider(androidComposeView)
            .addExtraDataToAccessibilityNodeInfo(
                virtualViewId,
                info,
                ExtraDataShapeRectCornersKey,
                Bundle(),
            )

        // Assert 2.
        rule.runOnIdle {
            assertThat(info.extras.containsKey(ExtraDataShapeRectKey)).isTrue()
            assertThat(info.extras.containsKey(ExtraDataShapeRectCornersKey)).isTrue()
            val corners = info.extras.getFloatArray(ExtraDataShapeRectCornersKey)!!
            with(rule.density) {
                assertThat(corners)
                    .isEqualTo(
                        floatArrayOf(
                            1.dp.toPx(),
                            1.dp.toPx(),
                            2.dp.toPx(),
                            2.dp.toPx(),
                            3.dp.toPx(),
                            3.dp.toPx(),
                            4.dp.toPx(),
                            4.dp.toPx(),
                        )
                    )
            }

            assertThat(info.extras.containsKey(ExtraDataShapeTypeKey)).isFalse()
            assertThat(info.extras.containsKey(ExtraDataShapeRegionKey)).isFalse()
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = 26)
    fun testPopulateShapeExtras_requestShapeTypeExtra_genericShape() {
        // Arrange.
        rule.setContentWithAccessibilityEnabled {
            Box(
                Modifier.size(10.dp).semantics {
                    testTag = tag
                    shape = TriangleShape()
                }
            )
        }
        val virtualViewId = rule.onNodeWithTag(tag).semanticsId()
        val info = rule.runOnIdle { androidComposeView.createAccessibilityNodeInfo(virtualViewId) }

        // Act.
        androidComposeView.composeAccessibilityDelegate
            .getAccessibilityNodeProvider(androidComposeView)
            .addExtraDataToAccessibilityNodeInfo(
                virtualViewId,
                info,
                ExtraDataShapeTypeKey,
                Bundle(),
            )

        // Assert.
        rule.runOnIdle {
            assertThat(info.extras.containsKey(ExtraDataShapeTypeKey)).isTrue()
            assertThat(info.extras.getInt(ExtraDataShapeTypeKey)).isEqualTo(2)

            assertThat(info.extras.containsKey(ExtraDataShapeRegionKey)).isTrue()
            @Suppress("DEPRECATION")
            val region = info.extras.getParcelable<Region>(ExtraDataShapeRegionKey)!!
            assertThat(region.isEmpty).isFalse()
            assertThat(region.isRect).isFalse()
            assertThat(region.isComplex).isTrue()
            with(rule.density) {
                assertThat(region.bounds.left).isEqualTo(0)
                assertThat(region.bounds.top).isAtMost(1) // Region is an approximation
                assertThat(region.bounds.right).isEqualTo(10.dp.roundToPx())
                assertThat(region.bounds.bottom).isEqualTo(10.dp.roundToPx())

                assertThat(region.contains(5.dp.roundToPx(), 5.dp.roundToPx())).isTrue()
                assertThat(region.contains(3.dp.roundToPx(), 9.dp.roundToPx())).isTrue()
                assertThat(region.contains(7.dp.roundToPx(), 9.dp.roundToPx())).isTrue()
                assertThat(region.contains(3.dp.roundToPx(), 1.dp.roundToPx())).isFalse()
                assertThat(region.contains(7.dp.roundToPx(), 1.dp.roundToPx())).isFalse()
            }

            assertThat(info.extras.containsKey(ExtraDataShapeRectKey)).isFalse()
            assertThat(info.extras.containsKey(ExtraDataShapeRectCornersKey)).isFalse()
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = 26)
    fun testPopulateShapeExtras_requestShapeExtra_genericShape() {
        // Arrange.
        rule.setContentWithAccessibilityEnabled {
            Box(
                Modifier.size(10.dp).semantics {
                    testTag = tag
                    shape = TriangleShape()
                }
            )
        }
        val virtualViewId = rule.onNodeWithTag(tag).semanticsId()
        val info = rule.runOnIdle { androidComposeView.createAccessibilityNodeInfo(virtualViewId) }

        // Act.
        androidComposeView.composeAccessibilityDelegate
            .getAccessibilityNodeProvider(androidComposeView)
            .addExtraDataToAccessibilityNodeInfo(
                virtualViewId,
                info,
                ExtraDataShapeRegionKey,
                Bundle(),
            )

        // Assert.
        rule.runOnIdle {
            assertThat(info.extras.containsKey(ExtraDataShapeRegionKey)).isTrue()
            @Suppress("DEPRECATION")
            val region = info.extras.getParcelable<Region>(ExtraDataShapeRegionKey)!!
            assertThat(region.isEmpty).isFalse()
            assertThat(region.isRect).isFalse()
            assertThat(region.isComplex).isTrue()
            with(rule.density) {
                assertThat(region.bounds.left).isEqualTo(0)
                assertThat(region.bounds.top).isAtMost(1) // Region is an approximation
                assertThat(region.bounds.right).isEqualTo(10.dp.roundToPx())
                assertThat(region.bounds.bottom).isEqualTo(10.dp.roundToPx())

                assertThat(region.contains(5.dp.roundToPx(), 5.dp.roundToPx())).isTrue()
                assertThat(region.contains(3.dp.roundToPx(), 9.dp.roundToPx())).isTrue()
                assertThat(region.contains(7.dp.roundToPx(), 9.dp.roundToPx())).isTrue()
                assertThat(region.contains(3.dp.roundToPx(), 1.dp.roundToPx())).isFalse()
                assertThat(region.contains(7.dp.roundToPx(), 1.dp.roundToPx())).isFalse()
            }

            assertThat(info.extras.containsKey(ExtraDataShapeTypeKey)).isFalse()
            assertThat(info.extras.containsKey(ExtraDataShapeRectKey)).isFalse()
            assertThat(info.extras.containsKey(ExtraDataShapeRectCornersKey)).isFalse()
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = 26)
    fun testPopulateShapeExtras_requestWrongShapeExtra_rectangle_doesNotSetExtra() {
        // Arrange.
        rule.setContentWithAccessibilityEnabled {
            Box(
                Modifier.size(10.dp).semantics {
                    testTag = tag
                    shape = RectangleShape
                }
            )
        }
        val virtualViewId = rule.onNodeWithTag(tag).semanticsId()
        val info = rule.runOnIdle { androidComposeView.createAccessibilityNodeInfo(virtualViewId) }

        // Act 1.
        androidComposeView.composeAccessibilityDelegate
            .getAccessibilityNodeProvider(androidComposeView)
            .addExtraDataToAccessibilityNodeInfo(
                virtualViewId,
                info,
                ExtraDataShapeRectCornersKey,
                Bundle(),
            )

        // Assert 1.
        rule.runOnIdle {
            assertThat(info.extras.containsKey(ExtraDataShapeRectCornersKey)).isFalse()
        }

        // Act 2.
        androidComposeView.composeAccessibilityDelegate
            .getAccessibilityNodeProvider(androidComposeView)
            .addExtraDataToAccessibilityNodeInfo(
                virtualViewId,
                info,
                ExtraDataShapeRegionKey,
                Bundle(),
            )

        // Assert 2.
        rule.runOnIdle { assertThat(info.extras.containsKey(ExtraDataShapeRegionKey)).isFalse() }
    }

    @Test
    @SdkSuppress(minSdkVersion = 26)
    fun testPopulateShapeExtras_requestWrongShapeExtra_roundedCornerRectangle_doesNotSetExtra() {
        // Arrange.
        rule.setContentWithAccessibilityEnabled {
            Box(
                Modifier.size(10.dp).semantics {
                    testTag = tag
                    shape = RoundedCornerShape(1.dp, 2.dp, 3.dp, 4.dp)
                }
            )
        }
        val virtualViewId = rule.onNodeWithTag(tag).semanticsId()
        val info = rule.runOnIdle { androidComposeView.createAccessibilityNodeInfo(virtualViewId) }

        // Act.
        androidComposeView.composeAccessibilityDelegate
            .getAccessibilityNodeProvider(androidComposeView)
            .addExtraDataToAccessibilityNodeInfo(
                virtualViewId,
                info,
                ExtraDataShapeRegionKey,
                Bundle(),
            )

        // Assert.
        rule.runOnIdle { assertThat(info.extras.containsKey(ExtraDataShapeRegionKey)).isFalse() }
    }

    @Test
    @SdkSuppress(minSdkVersion = 26)
    fun testPopulateShapeExtras_requestWrongShapeExtra_genericShape_doesNotSetExtra() {
        // Arrange.
        rule.setContentWithAccessibilityEnabled {
            Box(
                Modifier.size(10.dp).semantics {
                    testTag = tag
                    shape = TriangleShape()
                }
            )
        }
        val virtualViewId = rule.onNodeWithTag(tag).semanticsId()
        val info = rule.runOnIdle { androidComposeView.createAccessibilityNodeInfo(virtualViewId) }

        // Act 1.
        androidComposeView.composeAccessibilityDelegate
            .getAccessibilityNodeProvider(androidComposeView)
            .addExtraDataToAccessibilityNodeInfo(
                virtualViewId,
                info,
                ExtraDataShapeRectKey,
                Bundle(),
            )

        // Assert 1.
        rule.runOnIdle { assertThat(info.extras.containsKey(ExtraDataShapeRectKey)).isFalse() }

        // Act 2.
        androidComposeView.composeAccessibilityDelegate
            .getAccessibilityNodeProvider(androidComposeView)
            .addExtraDataToAccessibilityNodeInfo(
                virtualViewId,
                info,
                ExtraDataShapeRectCornersKey,
                Bundle(),
            )

        // Assert 2.
        rule.runOnIdle {
            assertThat(info.extras.containsKey(ExtraDataShapeRectCornersKey)).isFalse()
        }
    }

    private class TriangleShape : Shape {
        override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density) =
            Outline.Generic(
                Path().apply {
                    moveTo(size.width / 2f, 0f)
                    lineTo(size.width, size.height)
                    lineTo(0f, size.height)
                    close()
                }
            )
    }

    @Test
    fun test_PasteAction_ifFocused() {
        // Arrange.
        rule.setContentWithAccessibilityEnabled {
            val clipboard = LocalClipboard.current
            LaunchedEffect(clipboard) { clipboard.setClipEntry(testClipEntry("test")) }
            Box(
                Modifier.size(10.dp).semantics(mergeDescendants = true) {
                    testTag = tag
                    focused = true
                    pasteText { true }
                }
            )
        }
        val virtualViewId = rule.onNodeWithTag(tag).semanticsId()

        // Act.
        val info = rule.runOnIdle { androidComposeView.createAccessibilityNodeInfo(virtualViewId) }

        // Assert.
        rule.runOnIdle {
            assertThat(info.isFocused).isTrue()
            assertThat(info.actionList)
                .comparingElementsUsing(IdAndLabel)
                .contains(AccessibilityActionCompat(ACTION_PASTE, null))
        }
    }

    @Test
    fun test_noPasteAction_ifUnfocused() {
        // Arrange.
        rule.setContentWithAccessibilityEnabled {
            val clipboard = LocalClipboard.current
            LaunchedEffect(clipboard) { clipboard.setClipEntry(testClipEntry("test")) }
            Box(
                Modifier.size(10.dp).semantics(mergeDescendants = true) {
                    testTag = tag
                    pasteText { true }
                }
            )
        }
        val virtualViewId = rule.onNodeWithTag(tag).semanticsId()

        // Act.
        val info = rule.runOnIdle { androidComposeView.createAccessibilityNodeInfo(virtualViewId) }

        // Assert.
        rule.runOnIdle {
            assertThat(info.isFocused).isFalse()
            assertThat(info.actionList)
                .comparingElementsUsing(IdAndLabel)
                .doesNotContain(AccessibilityActionCompat(ACTION_PASTE, null))
        }
    }

    @Test
    fun testActionCanBeNull() {
        // Arrange.
        val actionLabel = "send"
        rule.setContentWithAccessibilityEnabled {
            Box(
                Modifier.size(10.dp).semantics(mergeDescendants = true) {
                    testTag = tag
                    onClick(label = actionLabel, action = null)
                }
            )
        }
        val virtualViewId = rule.onNodeWithTag(tag).semanticsId()

        // Act.
        val info = rule.runOnIdle { androidComposeView.createAccessibilityNodeInfo(virtualViewId) }

        // Assert.
        // When action is null here, should we still think it is clickable? Should we add the action
        // to AccessibilityNodeInfo?
        rule.runOnIdle {
            assertThat(info.isClickable).isTrue()
            assertThat(info.actionList)
                .comparingElementsUsing(IdAndLabel)
                .contains(AccessibilityActionCompat(ACTION_CLICK, actionLabel))
        }
    }

    @OptIn(ExperimentalComposeUiApi::class)
    @Test
    fun showOnScreen_nestedScrollables() {
        val verticalScroll = ScrollState(initial = 0)
        val horizontalScroll = ScrollState(initial = 0)
        var density: Density? = null
        var scope: CoroutineScope? = null
        rule.setContentWithAccessibilityEnabled {
            scope = rememberCoroutineScope()
            density = LocalDensity.current
            NestedScroll(verticalScroll, horizontalScroll)
        }
        val virtualViewId = rule.onNodeWithTag(tag).semanticsId()
        val delegate = androidComposeView.composeAccessibilityDelegate
        val provider = delegate.getAccessibilityNodeProvider(androidComposeView)

        val boxsize = with(density!!) { 75.dp.roundToPx() }
        val withOffset = (boxsize * 1.5).toInt()

        // Act.
        rule.runOnIdle {
            scope!!.launch {
                verticalScroll.scrollTo(withOffset)
                horizontalScroll.scrollTo(withOffset)
            }
        }

        rule.runOnIdle {
            // Check that we scrolled
            assertThat(horizontalScroll.value).isEqualTo(withOffset)
            assertThat(verticalScroll.value).isEqualTo(withOffset)
        }
        rule.runOnIdle {
            provider.performAction(
                virtualViewId,
                android.R.id.accessibilityActionShowOnScreen,
                null,
            )
        }

        // Assert.
        rule.runOnIdle {
            // Check that we scrolled up to make the inner scroller fully visible.
            assertThat(horizontalScroll.value).isEqualTo(boxsize)
            // Check that we scrolled left to make the item fully visible.
            assertThat(verticalScroll.value).isEqualTo(boxsize)
        }
    }

    @Composable
    private fun NestedScroll(verticalScroll: ScrollState, horizontalScroll: ScrollState) {
        val testBoxSize = Modifier.size(75.dp)
        @Composable fun SpacerBox() = Box(testBoxSize)
        Column(Modifier.size(100.dp).background(Color.Magenta).verticalScroll(verticalScroll)) {
            SpacerBox()
            Row(
                Modifier.size(width = 100.dp, height = 75.dp)
                    .background(Color.Yellow)
                    .horizontalScroll(horizontalScroll)
            ) {
                SpacerBox()
                Box(Modifier.then(testBoxSize).background(Color.Green).semantics { testTag = tag })
                SpacerBox()
                SpacerBox()
            }
            SpacerBox()
            SpacerBox()
        }
    }

    @Test
    fun testUncoveredNodes_notPlacedNodes_notIncluded() {
        // Arrange.
        rule.setContentWithAccessibilityEnabled {
            Row(Modifier.size(10.toDp())) {
                Box(Modifier.size(10.toDp()).semantics {})
                Box(Modifier.size(10.toDp()).semantics {})
                Box(Modifier.size(10.toDp()).semantics {})
            }
        }

        // Act.
        val info = rule.runOnIdle { androidComposeView.createAccessibilityNodeInfo() }

        // Assert.
        rule.runOnIdle { assertThat(info.childCount).isEqualTo(1) }
    }

    @Test
    @OptIn(ExperimentalComposeUiApi::class)
    fun testOffScreenNode_insideMergingContainer_included() {
        assumeTrue(ComposeUiFlags.isAccessibilityShouldIncludeOffscreenChildrenEnabled)
        rule.setContentWithAccessibilityEnabled {
            Column(Modifier.size(10.toDp()).verticalScroll(rememberScrollState())) {
                Column(Modifier.semantics(true) {}.testTag(tag)) {
                    BasicText("one", Modifier.height(10.dp))
                    // off-screen node (BasicText) inside merging container (Column)
                    BasicText("two", Modifier.height(10.dp))
                }
            }
        }

        val bounds = Rect(0, 0, 0, 0)
        val secondTextId = rule.onNodeWithText("two", useUnmergedTree = true).semanticsId()
        rule.runOnIdle {
            val secondTextInfo = androidComposeView.createAccessibilityNodeInfo(secondTextId)
            secondTextInfo.getBoundsInScreen(bounds)
            assertThat(bounds.height()).isGreaterThan(0)
            assertThat(bounds.width()).isGreaterThan(0)
            assertThat(secondTextInfo.isVisibleToUser).isFalse()
        }
    }

    @Test
    @OptIn(ExperimentalComposeUiApi::class)
    fun testOffScreenNode_insideClickableMergingContainer_included() {
        assumeTrue(ComposeUiFlags.isAccessibilityShouldIncludeOffscreenChildrenEnabled)
        rule.setContentWithAccessibilityEnabled {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                Column(Modifier.size(100.dp).verticalScroll(rememberScrollState())) {
                    Box(Modifier.size(100.dp, 75.dp))
                    // Clickable merging parent (like a Button), only 75-100 is visible.
                    Box(Modifier.size(50.dp).clickable {}.testTag(tag)) {
                        // Text at 105-125 is fully offscreen.
                        BasicText(
                            "text",
                            Modifier.size(50.dp, 20.dp).align(Alignment.BottomCenter),
                        )
                    }
                }
            }
        }

        val buttonId = rule.onNodeWithTag(tag).semanticsId()
        val textId = rule.onNodeWithText("text", useUnmergedTree = true).semanticsId()
        val bounds = Rect(0, 0, 0, 0)
        rule.runOnIdle {
            val buttonInfo = androidComposeView.createAccessibilityNodeInfo(buttonId)
            assertThat(buttonInfo.childCount).isAtLeast(1)

            val textInfo = androidComposeView.createAccessibilityNodeInfo(textId)
            assertThat(textInfo.text.toString()).isEqualTo("text")
            assertThat(textInfo.isVisibleToUser).isFalse()
            textInfo.getBoundsInScreen(bounds)
            assertThat(bounds.height()).isGreaterThan(0)
            assertThat(bounds.width()).isGreaterThan(0)
        }
    }

    @Test
    @OptIn(ExperimentalComposeUiApi::class)
    fun testPartiallyVisibleNode_insideClickableMergingContainer_visibleToUser() {
        assumeTrue(ComposeUiFlags.isAccessibilityShouldIncludeOffscreenChildrenEnabled)
        rule.setContentWithAccessibilityEnabled {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                Column(Modifier.size(100.dp).verticalScroll(rememberScrollState())) {
                    Box(Modifier.size(100.dp, 75.dp))
                    // Clickable merging parent (like a Button), only 75-100 is visible.
                    Box(Modifier.size(50.dp).clickable {}.testTag(tag)) {
                        // Text at 90-110 is partially visible (90-100).
                        BasicText(
                            "text",
                            Modifier.size(50.dp, 20.dp).align(Alignment.Center),
                        )
                    }
                }
            }
        }

        val textId = rule.onNodeWithText("text", useUnmergedTree = true).semanticsId()
        val bounds = Rect(0, 0, 0, 0)
        rule.runOnIdle {
            val textInfo = androidComposeView.createAccessibilityNodeInfo(textId)
            assertThat(textInfo.text.toString()).isEqualTo("text")
            assertThat(textInfo.isVisibleToUser).isTrue()
            textInfo.getBoundsInScreen(bounds)
            assertThat(bounds.height()).isGreaterThan(0)
            assertThat(bounds.width()).isGreaterThan(0)
        }
    }

    @Test
    @OptIn(ExperimentalComposeUiApi::class)
    fun testOffScreenNode_insideClipToBoundsContainerAtScrollEdge_included() {
        assumeTrue(ComposeUiFlags.isAccessibilityShouldIncludeOffscreenChildrenEnabled)
        rule.setContentWithAccessibilityEnabled {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                Box(Modifier.height(200.dp)) {
                    Column(Modifier.size(100.dp).verticalScroll(rememberScrollState())) {
                        Box(Modifier.size(100.dp, 84.dp))
                        // Merging card at y 84-164. Only its top 16dp sliver (84-100) is visible.
                        Box(
                            Modifier.size(100.dp, 80.dp)
                                .semantics(mergeDescendants = true) {}
                                .testTag(tag)
                        ) {
                            // Intermediate clipToBounds() container (isImportantForBounds = false)
                            // with top padding matching the visible sliver, so its inner content
                            // starts right at the scroll edge (y = 100).
                            Column(
                                Modifier.size(100.dp, 80.dp).clipToBounds().padding(top = 16.dp)
                            ) {
                                BasicText("text", Modifier.size(100.dp, 20.dp))
                            }
                        }
                    }
                }
            }
        }

        val cardId = rule.onNodeWithTag(tag).semanticsId()
        val textId = rule.onNodeWithText("text", useUnmergedTree = true).semanticsId()
        val bounds = Rect(0, 0, 0, 0)
        rule.runOnIdle {
            val cardInfo = androidComposeView.createAccessibilityNodeInfo(cardId)
            assertThat(cardInfo.childCount).isAtLeast(1)

            val textInfo = androidComposeView.createAccessibilityNodeInfo(textId)
            assertThat(textInfo.text.toString()).isEqualTo("text")
            assertThat(textInfo.isVisibleToUser).isFalse()
            textInfo.getBoundsInScreen(bounds)
            assertThat(bounds.height()).isGreaterThan(0)
            assertThat(bounds.width()).isGreaterThan(0)
        }
    }

    @Test
    @OptIn(ExperimentalComposeUiApi::class)
    fun testOffScreenNestedNode_insideMergingContainer_included() {
        assumeTrue(ComposeUiFlags.isAccessibilityShouldIncludeOffscreenChildrenEnabled)
        rule.setContentWithAccessibilityEnabled {
            Column(Modifier.size(10.toDp()).verticalScroll(rememberScrollState())) {
                Column(Modifier.semantics(true) {}.testTag(tag)) {
                    Box(Modifier.semantics { text = AnnotatedString("box") }.height(30.dp)) {
                        // off-screen node (BasicText) inside merging container (Column) nested
                        // inside non-merging node (Box)
                        BasicText("text", Modifier.height(10.dp).align(Alignment.BottomCenter))
                    }
                }
            }
        }

        val textNode = rule.onNodeWithText("text", useUnmergedTree = true).fetchSemanticsNode()
        val bounds = Rect(0, 0, 0, 0)

        rule.runOnIdle {
            val textNodeInfo = androidComposeView.createAccessibilityNodeInfo(textNode.id)
            assertThat(textNodeInfo.isVisibleToUser).isFalse()
            assertThat(textNodeInfo.text.toString()).isEqualTo("text")
            textNodeInfo.getBoundsInScreen(bounds)
            assertThat(bounds.height()).isGreaterThan(0)
            assertThat(bounds.width()).isGreaterThan(0)
        }
    }

    @Test
    @OptIn(ExperimentalComposeUiApi::class)
    fun testFakeNode_usesParentsVisibility() {
        assumeTrue(ComposeUiFlags.isAccessibilityShouldIncludeOffscreenChildrenEnabled)
        val buttonTag = "button"
        rule.setContentWithAccessibilityEnabled {
            Column(Modifier.size(100.dp).verticalScroll(rememberScrollState())) {
                Box(Modifier.size(100.dp))
                Box(Modifier.testTag(buttonTag).size(100.dp).clickable(role = Role.Button) {}) {
                    Text("button", Modifier.height(50.dp).align(Alignment.BottomCenter))
                }
            }
        }

        val buttonNodeId = rule.onNodeWithTag(buttonTag).semanticsId()
        // In Compose's accessibility system, virtual/fake semantics nodes are generated for
        // specific
        // components (like selection controls or buttons) to prevent TalkBack speech clobbering and
        // manage role ordering. These virtual children are assigned a synthetic semantics ID based
        // on their parent's ID offset by [RoleFakeNodeIdOffset] (1,000,000,000).
        val fakeNodeId = buttonNodeId + RoleFakeNodeIdOffset

        rule.runOnIdle {
            // We use [createAccessibilityNodeInfoIfPossible] to safely query offscreen nodes.
            // Under active accessibility service environments (e.g. cloud/CI automated testing),
            // completely offscreen nodes are correctly pruned and skipped from the active tree.
            // Querying a pruned node's ID will return null, causing our custom test provider helper
            // to throw [IllegalStateException].
            // Under inactive environments (e.g. standard local test devices without a screen reader
            // active), the platform fallback returns a mock empty node with `isVisibleToUser =
            // false`.
            // Encapsulating this in `createAccessibilityNodeInfoIfPossible` ensures robust
            // assertions
            // across both active and inactive test automation environments.
            val fakeNodeInfo = androidComposeView.createAccessibilityNodeInfoIfPossible(fakeNodeId)
            val buttonNodeInfo =
                androidComposeView.createAccessibilityNodeInfoIfPossible(buttonNodeId)

            if (fakeNodeInfo != null) {
                assertThat(fakeNodeInfo.isVisibleToUser).isFalse()
            }
            if (buttonNodeInfo != null) {
                assertThat(buttonNodeInfo.isVisibleToUser).isFalse()
            }
        }

        rule.onNodeWithTag(buttonTag).performScrollTo()

        rule.runOnIdle {
            val fakeNodeInfo = androidComposeView.createAccessibilityNodeInfo(fakeNodeId)
            val buttonNodeInfo = androidComposeView.createAccessibilityNodeInfo(buttonNodeId)
            assertThat(fakeNodeInfo.isVisibleToUser).isTrue()
            assertThat(buttonNodeInfo.isVisibleToUser).isTrue()
        }
    }

    @SdkSuppress(maxSdkVersion = 33) // b/321824038-
    @Test
    fun testGetBoundsInScreen_translation() {
        rule.setContentWithAccessibilityEnabled { Box(Modifier.width(30.toDp()).height(70.toDp())) }
        rule.runOnUiThread {
            androidComposeView.translationX = 2f
            androidComposeView.translationY = 3f
        }

        val bounds = Rect(-1, -1, -1, -1)
        rule.runOnIdle {
            val info = androidComposeView.createAccessibilityNodeInfo()
            info.getBoundsInScreen(bounds)
        }

        rule.runOnIdle { assertThat(bounds).isEqualTo(Rect(2, 3, 30 + 2, 70 + 3)) }
    }

    @SdkSuppress(maxSdkVersion = 33) // b/321824038
    @Test
    fun testGetBoundsInScreen_scale() {
        rule.setContentWithAccessibilityEnabled { Box(Modifier.width(30.toDp()).height(70.toDp())) }
        rule.runOnUiThread {
            androidComposeView.scaleX = 2f
            androidComposeView.scaleY = 3f
            androidComposeView.pivotX = 0f
            androidComposeView.pivotY = 0f
        }

        val bounds = Rect(-1, -1, -1, -1)
        rule.runOnIdle {
            val info = androidComposeView.createAccessibilityNodeInfo()
            info.getBoundsInScreen(bounds)
        }

        rule.runOnIdle { assertThat(bounds).isEqualTo(Rect(0, 0, 30 * 2, 70 * 3)) }
    }

    @SdkSuppress(maxSdkVersion = 33) // b/321824038
    @Test
    fun testGetBoundsInScreen_rotation() {
        rule.setContentWithAccessibilityEnabled { Box(Modifier.width(30.toDp()).height(70.toDp())) }
        rule.runOnUiThread {
            androidComposeView.rotation = 90f
            androidComposeView.pivotX = 0f
            androidComposeView.pivotY = 0f
        }

        val bounds = Rect(-1, -1, -1, -1)
        rule.runOnIdle {
            val info = androidComposeView.createAccessibilityNodeInfo()
            info.getBoundsInScreen(bounds)
        }

        rule.runOnIdle { assertThat(bounds).isEqualTo(Rect(-70, 0, 0, 30)) }
    }

    @SdkSuppress(maxSdkVersion = 33) // b/321824038
    @Test
    fun testUncoveredNodes_zeroBoundsRoot_included() {
        // Arrange.
        val bounds = Rect(-1, -1, -1, -1)
        rule.setContentWithAccessibilityEnabled { Box {} }

        // Act.
        rule.runOnIdle {
            val info = androidComposeView.createAccessibilityNodeInfo()
            info.getBoundsInScreen(bounds)
        }

        // Assert.
        rule.runOnIdle { assertThat(bounds).isEqualTo(Rect(0, 0, 0, 0)) }
    }

    @Test
    fun testContentDescriptionCastSuccess() {
        // Arrange.
        var hasContentDescription by mutableStateOf(false)
        rule.mainClock.autoAdvance = false
        rule.setContentWithAccessibilityEnabled {
            Box(
                Modifier.size(10.dp).semantics(mergeDescendants = true) {
                    if (hasContentDescription) {
                        contentDescription = "Hello" // To trigger content description casting.
                    }
                }
            )
        }

        // Act.
        rule.runOnIdle { hasContentDescription = true }
        rule.mainClock.advanceTimeBy(accessibilityEventLoopIntervalMs)

        // Assert.
        rule.runOnIdle {
            assertThat(dispatchedAccessibilityEvents)
                .comparingElementsUsing(AccessibilityEventComparator)
                .containsExactly(
                    AccessibilityEvent().apply {
                        eventType = TYPE_WINDOW_CONTENT_CHANGED
                        contentChangeTypes = CONTENT_CHANGE_TYPE_CONTENT_DESCRIPTION
                        contentDescription = "Hello"
                    }
                )
        }
    }

    @Test
    fun testStateDescriptionCastSuccess() {
        // Arrange.
        var checked by mutableStateOf(false)
        rule.mainClock.autoAdvance = false
        rule.setContentWithAccessibilityEnabled {
            Box(
                Modifier.size(10.dp).semantics(mergeDescendants = true) {
                    stateDescription =
                        if (checked) {
                            "state on"
                        } else {
                            "state off"
                        }
                }
            )
        }

        // Act.
        rule.runOnIdle { checked = true }
        rule.mainClock.advanceTimeBy(accessibilityEventLoopIntervalMs)

        // Assert.
        rule.runOnIdle {
            assertThat(dispatchedAccessibilityEvents)
                .comparingElementsUsing(AccessibilityEventComparator)
                .contains(
                    AccessibilityEvent().apply {
                        eventType = TYPE_WINDOW_CONTENT_CHANGED
                        contentChangeTypes = CONTENT_CHANGE_TYPE_STATE_DESCRIPTION
                    }
                )
        }
    }

    @Test
    fun testCheckedCastSuccess() {
        // Arrange.
        rule.mainClock.autoAdvance = false
        rule.setContentWithAccessibilityEnabled {
            val (checked, onChecked) = remember { mutableStateOf(false) }
            Box {
                Switch(
                    modifier = Modifier.testTag(tag),
                    checked = checked,
                    onCheckedChange = onChecked,
                )
            }
        }

        // Act.
        rule.onNodeWithTag(tag).performClick()
        rule.mainClock.advanceTimeBy(accessibilityEventLoopIntervalMs)

        // Assert.
        rule.runOnIdle {
            assertThat(dispatchedAccessibilityEvents)
                .comparingElementsUsing(AccessibilityEventComparator)
                .contains(
                    AccessibilityEvent().apply {
                        eventType = TYPE_WINDOW_CONTENT_CHANGED
                        contentChangeTypes = CONTENT_CHANGE_TYPE_CHECKED
                    }
                )
        }
    }

    // TODO(b/272068594): Asserting that a list does not contain an element can be an incorrect test
    //  because this would pass even if the event was present, (For example when isEnabled = false).
    //  Keeping this here to show parity for code review. This can be removed because the test
    //  passwordVisibilityToggle_fromInvisibleToVisible_sendTwoSelectionEvents covers this case.
    @Test
    fun passwordVisibilityToggle_fromInvisibleToVisible_doNotSendTextChangeEvent() {
        // Arrange.
        var passwordVisible by mutableStateOf(false)
        rule.mainClock.autoAdvance = false
        rule.setContentWithAccessibilityEnabled {
            Box(
                Modifier.size(10.dp).semantics(mergeDescendants = true) {
                    setText { true }
                    if (passwordVisible) password()
                    textSelectionRange = TextRange(4)
                    editableText = AnnotatedString(if (passwordVisible) "1234" else "****")
                }
            )
        }

        // Act.
        rule.runOnIdle { passwordVisible = true }
        rule.mainClock.advanceTimeBy(accessibilityEventLoopIntervalMs)

        // Assert.
        rule.runOnIdle {
            assertThat(dispatchedAccessibilityEvents)
                .comparingElementsUsing(AccessibilityEventComparator)
                .doesNotContain(AccessibilityEvent().apply { eventType = TYPE_VIEW_TEXT_CHANGED })
        }
    }

    // TODO(b/272068594): Asserting that a list does not contain an element can be an incorrect test
    //  because this would pass even if the event was present, (For example when isEnabled = false).
    //  Keeping this here to show parity for code review. This can be removed because the test
    //  passwordVisibilityToggle_fromVisibleToInvisible_sendTwoSelectionEvents covers this case.
    @Test
    fun passwordVisibilityToggle_fromVisibleToInvisible_doNotSendTextChangeEvent() {
        // Arrange.
        var passwordVisible by mutableStateOf(true)
        rule.mainClock.autoAdvance = false
        rule.setContentWithAccessibilityEnabled {
            Box(
                Modifier.size(10.dp).semantics(mergeDescendants = true) {
                    setText { true }
                    if (passwordVisible) password()
                    textSelectionRange = TextRange(4)
                    editableText = AnnotatedString(if (passwordVisible) "1234" else "****")
                }
            )
        }

        // Act.
        rule.runOnIdle { passwordVisible = false }
        rule.mainClock.advanceTimeBy(accessibilityEventLoopIntervalMs)

        // Assert.
        rule.runOnIdle {
            assertThat(dispatchedAccessibilityEvents)
                .comparingElementsUsing(AccessibilityEventComparator)
                .doesNotContain(AccessibilityEvent().apply { eventType = TYPE_VIEW_TEXT_CHANGED })
        }
    }

    @Test
    fun passwordVisibilityToggle_fromInvisibleToVisible_sendTwoSelectionEvents() {
        // Arrange.
        var passwordVisible by mutableStateOf(false)
        rule.mainClock.autoAdvance = false
        rule.setContentWithAccessibilityEnabled {
            Box(
                Modifier.size(10.dp).semantics(mergeDescendants = true) {
                    setText { true }
                    if (passwordVisible) password()
                    textSelectionRange = TextRange(4)
                    editableText = AnnotatedString(if (passwordVisible) "1234" else "****")
                }
            )
        }

        // Act.
        rule.runOnIdle { passwordVisible = true }
        rule.mainClock.advanceTimeBy(accessibilityEventLoopIntervalMs)

        // Assert.
        rule.runOnIdle {
            assertThat(dispatchedAccessibilityEvents)
                .comparingElementsUsing(AccessibilityEventComparator)
                .containsExactly(
                    AccessibilityEvent().apply {
                        eventType = TYPE_VIEW_TEXT_SELECTION_CHANGED
                        className = "android.widget.EditText"
                        text.add("1234")
                        itemCount = 4
                        fromIndex = 4
                        toIndex = 4
                        isPassword = true
                    },
                    AccessibilityEvent().apply {
                        eventType = TYPE_VIEW_TEXT_SELECTION_CHANGED
                        className = "android.widget.EditText"
                        text.add("1234")
                        itemCount = 4
                        fromIndex = 4
                        toIndex = 4
                        isPassword = true
                    },
                    AccessibilityEvent().apply {
                        eventType = TYPE_WINDOW_CONTENT_CHANGED
                        isPassword = true
                    },
                )
        }
    }

    @Test
    fun passwordVisibilityToggle_fromVisibleToInvisible_sendTwoSelectionEvents() {
        // Arrange.
        var passwordVisible by mutableStateOf(true)
        rule.mainClock.autoAdvance = false
        rule.setContentWithAccessibilityEnabled {
            Box(
                Modifier.size(10.dp).semantics(mergeDescendants = true) {
                    setText { true }
                    if (passwordVisible) password()
                    textSelectionRange = TextRange(4)
                    editableText = AnnotatedString(if (passwordVisible) "1234" else "****")
                }
            )
        }

        // Act.
        rule.runOnIdle { passwordVisible = false }
        rule.mainClock.advanceTimeBy(accessibilityEventLoopIntervalMs)

        // Assert.
        rule.runOnIdle {
            assertThat(dispatchedAccessibilityEvents)
                .comparingElementsUsing(AccessibilityEventComparator)
                .containsExactly(
                    AccessibilityEvent().apply {
                        eventType = TYPE_VIEW_TEXT_SELECTION_CHANGED
                        className = "android.widget.EditText"
                        text.add("****")
                        itemCount = 4
                        fromIndex = 4
                        toIndex = 4
                    },
                    AccessibilityEvent().apply {
                        eventType = TYPE_VIEW_TEXT_SELECTION_CHANGED
                        className = "android.widget.EditText"
                        text.add("****")
                        itemCount = 4
                        fromIndex = 4
                        toIndex = 4
                    },
                    AccessibilityEvent().apply { eventType = TYPE_WINDOW_CONTENT_CHANGED },
                )
        }
    }

    @Test
    fun passwordVisibilityToggle_withBackwardSelection_preservesSelectionDirection() {
        // Arrange.
        var passwordEnabled by mutableStateOf(false)
        rule.mainClock.autoAdvance = false
        rule.setContentWithAccessibilityEnabled {
            Box(
                Modifier.size(10.dp).semantics(mergeDescendants = true) {
                    setText { true }
                    if (passwordEnabled) password()
                    textSelectionRange = TextRange(4, 1)
                    editableText = AnnotatedString(if (passwordEnabled) "****" else "1234")
                }
            )
        }

        // Act.
        rule.runOnIdle { passwordEnabled = true }
        rule.mainClock.advanceTimeBy(accessibilityEventLoopIntervalMs)

        // Assert.
        rule.runOnIdle {
            assertThat(dispatchedAccessibilityEvents)
                .comparingElementsUsing(AccessibilityEventComparator)
                .containsExactly(
                    AccessibilityEvent().apply {
                        eventType = TYPE_VIEW_TEXT_SELECTION_CHANGED
                        className = "android.widget.EditText"
                        text.add("****")
                        itemCount = 4
                        fromIndex = 4
                        toIndex = 1
                        isPassword = true
                    },
                    AccessibilityEvent().apply {
                        eventType = TYPE_VIEW_TEXT_SELECTION_CHANGED
                        className = "android.widget.EditText"
                        text.add("****")
                        itemCount = 4
                        fromIndex = 4
                        toIndex = 1
                        isPassword = true
                    },
                    AccessibilityEvent().apply {
                        eventType = TYPE_WINDOW_CONTENT_CHANGED
                        isPassword = true
                    },
                )
        }
    }

    @Test
    fun textSelectionRangeChanged_preservesSelectionDirectionInEventAndNodeInfo() {
        // Arrange.
        var selection by mutableStateOf(TextRange(11))
        rule.mainClock.autoAdvance = false
        rule.setContentWithAccessibilityEnabled {
            Box(
                Modifier.size(10.dp).semantics(mergeDescendants = true) {
                    testTag = tag
                    setText { true }
                    editableText = AnnotatedString("Hello world")
                    textSelectionRange = selection
                }
            )
        }
        val virtualViewId = rule.onNodeWithTag(tag).semanticsId()

        // Act & Assert 1: Backward selection (start > end).
        rule.runOnIdle { selection = TextRange(11, 6) }
        rule.mainClock.advanceTimeBy(accessibilityEventLoopIntervalMs)
        rule.runOnIdle {
            assertThat(dispatchedAccessibilityEvents)
                .comparingElementsUsing(AccessibilityEventComparator)
                .containsExactly(
                    AccessibilityEvent().apply {
                        eventType = TYPE_VIEW_TEXT_SELECTION_CHANGED
                        text.add("Hello world")
                        itemCount = 11
                        fromIndex = 11
                        toIndex = 6
                    }
                )
            val info = androidComposeView.createAccessibilityNodeInfo(virtualViewId)
            assertThat(info.textSelectionStart).isEqualTo(11)
            assertThat(info.textSelectionEnd).isEqualTo(6)
            dispatchedAccessibilityEvents.clear()
        }

        // Act & Assert 2: Extending backward selection keeps fromIndex pinned to the anchor.
        rule.runOnIdle { selection = TextRange(11, 0) }
        rule.mainClock.advanceTimeBy(accessibilityEventLoopIntervalMs)
        rule.runOnIdle {
            assertThat(dispatchedAccessibilityEvents)
                .comparingElementsUsing(AccessibilityEventComparator)
                .containsExactly(
                    AccessibilityEvent().apply {
                        eventType = TYPE_VIEW_TEXT_SELECTION_CHANGED
                        text.add("Hello world")
                        itemCount = 11
                        fromIndex = 11
                        toIndex = 0
                    }
                )
            val info = androidComposeView.createAccessibilityNodeInfo(virtualViewId)
            assertThat(info.textSelectionStart).isEqualTo(11)
            assertThat(info.textSelectionEnd).isEqualTo(0)
            dispatchedAccessibilityEvents.clear()
        }

        // Act & Assert 3: Forward selection (start < end).
        rule.runOnIdle { selection = TextRange(0, 5) }
        rule.mainClock.advanceTimeBy(accessibilityEventLoopIntervalMs)
        rule.runOnIdle {
            assertThat(dispatchedAccessibilityEvents)
                .comparingElementsUsing(AccessibilityEventComparator)
                .containsExactly(
                    AccessibilityEvent().apply {
                        eventType = TYPE_VIEW_TEXT_SELECTION_CHANGED
                        text.add("Hello world")
                        itemCount = 11
                        fromIndex = 0
                        toIndex = 5
                    }
                )
            val info = androidComposeView.createAccessibilityNodeInfo(virtualViewId)
            assertThat(info.textSelectionStart).isEqualTo(0)
            assertThat(info.textSelectionEnd).isEqualTo(5)
            dispatchedAccessibilityEvents.clear()
        }

        // Act & Assert 4: Collapsed cursor (start == end).
        rule.runOnIdle { selection = TextRange(5, 5) }
        rule.mainClock.advanceTimeBy(accessibilityEventLoopIntervalMs)
        rule.runOnIdle {
            assertThat(dispatchedAccessibilityEvents)
                .comparingElementsUsing(AccessibilityEventComparator)
                .containsExactly(
                    AccessibilityEvent().apply {
                        eventType = TYPE_VIEW_TEXT_SELECTION_CHANGED
                        text.add("Hello world")
                        itemCount = 11
                        fromIndex = 5
                        toIndex = 5
                    }
                )
            val info = androidComposeView.createAccessibilityNodeInfo(virtualViewId)
            assertThat(info.textSelectionStart).isEqualTo(5)
            assertThat(info.textSelectionEnd).isEqualTo(5)
        }
    }

    @Test
    fun traverseAtGranularity_backwardExtendSelection_preservesAnchorAndExtendsBackward() {
        // Arrange.
        var selection by mutableStateOf(TextRange(5))
        rule.mainClock.autoAdvance = false
        rule.setContentWithAccessibilityEnabled {
            Box(
                Modifier.size(10.dp).semantics(mergeDescendants = true) {
                    testTag = tag
                    editableText = AnnotatedString("Hello")
                    textSelectionRange = selection
                    setText { true }
                    setSelection { start, end, _ ->
                        selection = TextRange(start, end)
                        true
                    }
                }
            )
        }
        val virtualViewId = rule.onNodeWithTag(tag).semanticsId()
        val extendCharArgs =
            Bundle().apply {
                putInt(
                    AccessibilityNodeInfoCompat.ACTION_ARGUMENT_MOVEMENT_GRANULARITY_INT,
                    AccessibilityNodeInfoCompat.MOVEMENT_GRANULARITY_CHARACTER,
                )
                putBoolean(
                    AccessibilityNodeInfoCompat.ACTION_ARGUMENT_EXTEND_SELECTION_BOOLEAN,
                    true,
                )
            }

        // Act & Assert 1: First backward step selects from anchor 5 to 4.
        rule.runOnIdle {
            val handled =
                androidComposeView.composeAccessibilityDelegate
                    .getAccessibilityNodeProvider(androidComposeView)
                    .performAction(
                        virtualViewId,
                        AccessibilityNodeInfoCompat.ACTION_PREVIOUS_AT_MOVEMENT_GRANULARITY,
                        extendCharArgs,
                    )
            assertThat(handled).isTrue()
        }
        rule.mainClock.advanceTimeBy(accessibilityEventLoopIntervalMs)
        rule.runOnIdle { assertThat(selection).isEqualTo(TextRange(5, 4)) }

        // Act & Assert 2: Second backward step extends from anchor 5 to 3 instead of collapsing.
        rule.runOnIdle {
            val handled =
                androidComposeView.composeAccessibilityDelegate
                    .getAccessibilityNodeProvider(androidComposeView)
                    .performAction(
                        virtualViewId,
                        AccessibilityNodeInfoCompat.ACTION_PREVIOUS_AT_MOVEMENT_GRANULARITY,
                        extendCharArgs,
                    )
            assertThat(handled).isTrue()
        }
        rule.mainClock.advanceTimeBy(accessibilityEventLoopIntervalMs)
        rule.runOnIdle { assertThat(selection).isEqualTo(TextRange(5, 3)) }

        // Act & Assert 3: Forward step shrinks the reversed selection back to 5..4.
        rule.runOnIdle {
            val handled =
                androidComposeView.composeAccessibilityDelegate
                    .getAccessibilityNodeProvider(androidComposeView)
                    .performAction(
                        virtualViewId,
                        AccessibilityNodeInfoCompat.ACTION_NEXT_AT_MOVEMENT_GRANULARITY,
                        extendCharArgs,
                    )
            assertThat(handled).isTrue()
        }
        rule.mainClock.advanceTimeBy(accessibilityEventLoopIntervalMs)
        rule.runOnIdle { assertThat(selection).isEqualTo(TextRange(5, 4)) }
    }

    @Test
    fun textChanged_sendTextChangeEvent() {
        // Arrange.
        var textChanged by mutableStateOf(false)
        rule.mainClock.autoAdvance = false
        rule.setContentWithAccessibilityEnabled {
            Box(
                Modifier.size(10.dp).semantics(mergeDescendants = true) {
                    testTag = tag
                    setText { true }
                    textSelectionRange = TextRange(4)
                    editableText = AnnotatedString(if (!textChanged) "1234" else "1235")
                }
            )
        }
        val virtualId = rule.onNodeWithTag(tag).semanticsId()

        // Act.
        rule.runOnIdle { textChanged = true }
        rule.mainClock.advanceTimeBy(accessibilityEventLoopIntervalMs)

        // Assert.
        rule.runOnIdle {
            assertThat(dispatchedAccessibilityEvents)
                .comparingElementsUsing(AccessibilityEventComparator)
                .containsExactly(
                    AccessibilityEvent().apply {
                        eventType = TYPE_VIEW_TEXT_CHANGED
                        className = "android.widget.EditText"
                        text.add("1235")
                        beforeText = "1234"
                        fromIndex = 3
                        addedCount = 1
                        removedCount = 1
                        setSource(androidComposeView, virtualId)
                    }
                )
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = 37)
    fun textChanged_inputTextSuggestionState_sendTextChangeEvent() {
        // Arrange.
        var textChanged by mutableStateOf(false)
        rule.mainClock.autoAdvance = false
        rule.setContentWithAccessibilityEnabled {
            Box(
                Modifier.size(10.dp).semantics(mergeDescendants = true) {
                    setText { true }
                    textSelectionRange = TextRange(4)
                    editableText = AnnotatedString(if (!textChanged) "1234" else "1235")
                    inputTextSuggestionState =
                        InputTextSuggestionState(
                            isCommittedByInputMethodEditor = true,
                            isTransliterationSuggestionSelected = true,
                        )
                    textCompositionRange = TextRange(0, 4)
                }
            )
        }

        // Act.
        rule.runOnIdle { textChanged = true }
        rule.mainClock.advanceTimeBy(accessibilityEventLoopIntervalMs)

        // Assert.
        rule.runOnIdle {
            val event = dispatchedAccessibilityEvents.find {
                it.eventType == TYPE_VIEW_TEXT_CHANGED
            }
            assertThat(event).isNotNull()
            assertThat(event!!.className.toString()).isEqualTo("android.widget.EditText")
            assertThat(event.text.toString()).isEqualTo("[1235]")
            assertThat(event.beforeText.toString()).isEqualTo("1234")
            assertThat(event.fromIndex).isEqualTo(3)
            assertThat(event.addedCount).isEqualTo(1)
            assertThat(event.removedCount).isEqualTo(1)

            val expectedFlags =
                AccessibilityEvent.TEXT_CHANGE_TYPE_IN_COMPOSITION or
                    AccessibilityEvent.TEXT_CHANGE_TYPE_CONVERSION_SUGGESTION_SELECTED_BY_IME or
                    AccessibilityEvent.TEXT_CHANGE_TYPE_COMMITTED_BY_IME

            assertThat(event.textChangeTypes and expectedFlags).isEqualTo(expectedFlags)
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = 37)
    fun textChanged_basicTextField_inputTextSuggestionState_sendTextChangeEvent() {
        // Arrange.
        var textChanged by mutableStateOf(false)
        rule.mainClock.autoAdvance = false
        rule.setContentWithAccessibilityEnabled {
            BasicTextField(
                state = rememberTextFieldState(),
                modifier =
                    Modifier.size(10.dp).semantics(mergeDescendants = true) {
                        editableText = AnnotatedString(if (!textChanged) "1234" else "1235")
                        inputTextSuggestionState =
                            InputTextSuggestionState(
                                isCommittedByInputMethodEditor = true,
                                isTransliterationSuggestionSelected = true,
                            )
                        textCompositionRange = TextRange(0, 4)
                    },
            )
        }

        // Act.
        rule.runOnIdle { textChanged = true }
        rule.mainClock.advanceTimeBy(accessibilityEventLoopIntervalMs)

        // Assert.
        rule.runOnIdle {
            val event = dispatchedAccessibilityEvents.find {
                it.eventType == TYPE_VIEW_TEXT_CHANGED
            }
            assertThat(event).isNotNull()
            assertThat(event!!.className.toString()).isEqualTo("android.widget.EditText")
            assertThat(event.text.toString()).isEqualTo("[1235]")
            assertThat(event.fromIndex).isEqualTo(3)
            assertThat(event.addedCount).isEqualTo(1)
            assertThat(event.removedCount).isEqualTo(1)

            val expectedFlags =
                AccessibilityEvent.TEXT_CHANGE_TYPE_IN_COMPOSITION or
                    AccessibilityEvent.TEXT_CHANGE_TYPE_CONVERSION_SUGGESTION_SELECTED_BY_IME or
                    AccessibilityEvent.TEXT_CHANGE_TYPE_COMMITTED_BY_IME

            assertThat(event.textChangeTypes and expectedFlags).isEqualTo(expectedFlags)
        }
    }

    @Test
    fun textChanged_passwordNode_sendTextChangeEvent() {
        // Arrange.
        var textChanged by mutableStateOf(false)
        rule.mainClock.autoAdvance = false
        rule.setContentWithAccessibilityEnabled {
            Box(
                Modifier.size(10.dp).semantics(mergeDescendants = true) {
                    setText { true }
                    password()
                    textSelectionRange = TextRange(4)
                    editableText = AnnotatedString(if (!textChanged) "1234" else "1235")
                }
            )
        }

        // Act.
        rule.runOnIdle { textChanged = true }
        rule.mainClock.advanceTimeBy(accessibilityEventLoopIntervalMs)

        // Assert.
        rule.runOnIdle {
            assertThat(dispatchedAccessibilityEvents)
                .comparingElementsUsing(AccessibilityEventComparator)
                .containsExactly(
                    AccessibilityEvent().apply {
                        eventType = TYPE_VIEW_TEXT_CHANGED
                        className = "android.widget.EditText"
                        text.add("1235")
                        beforeText = "1234"
                        fromIndex = 3
                        addedCount = 1
                        removedCount = 1
                        isPassword = true
                    }
                )
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = 24)
    fun drawingOrder_defaultOrder() {
        // Arrange.
        rule.setContentWithAccessibilityEnabled {
            Column(
                Modifier.semantics {
                    testTag = "container"
                    text = AnnotatedString("container")
                }
            ) {
                Box(
                    Modifier.size(10.dp).semantics {
                        testTag = "item0"
                        text = AnnotatedString("item0")
                    }
                )
                Box(
                    Modifier.size(10.dp).semantics {
                        testTag = "item1"
                        text = AnnotatedString("item1")
                    }
                )
                Box(
                    Modifier.size(10.dp).semantics {
                        testTag = "item2"
                        text = AnnotatedString("item2")
                    }
                )
            }
        }
        val containerId = rule.onNodeWithTag("container").semanticsId()
        val item0Id = rule.onNodeWithTag("item0").semanticsId()
        val item1Id = rule.onNodeWithTag("item1").semanticsId()
        val item2Id = rule.onNodeWithTag("item2").semanticsId()

        // Act.
        rule.runOnIdle { androidComposeView.createAccessibilityNodeInfo(containerId) }
        val info0 = rule.runOnIdle { androidComposeView.createAccessibilityNodeInfo(item0Id) }
        val info1 = rule.runOnIdle { androidComposeView.createAccessibilityNodeInfo(item1Id) }
        val info2 = rule.runOnIdle { androidComposeView.createAccessibilityNodeInfo(item2Id) }

        // Assert.
        rule.runOnIdle {
            assertThat(info0.drawingOrder).isEqualTo(0)
            assertThat(info1.drawingOrder).isEqualTo(1)
            assertThat(info2.drawingOrder).isEqualTo(2)
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = 24)
    fun drawingOrder_customZIndex() {
        // Arrange.
        rule.setContentWithAccessibilityEnabled {
            Column(
                Modifier.semantics {
                    testTag = "container"
                    text = AnnotatedString("container")
                }
            ) {
                Box(
                    Modifier.zIndex(100f).size(10.dp).semantics {
                        testTag = "item0"
                        text = AnnotatedString("item0")
                    }
                )
                Box(
                    Modifier.size(10.dp).semantics {
                        testTag = "item1"
                        text = AnnotatedString("item1")
                    }
                )
                Box(
                    Modifier.size(10.dp).semantics {
                        testTag = "item2"
                        text = AnnotatedString("item2")
                    }
                )
            }
        }
        val containerId = rule.onNodeWithTag("container").semanticsId()
        val item0Id = rule.onNodeWithTag("item0").semanticsId()
        val item1Id = rule.onNodeWithTag("item1").semanticsId()
        val item2Id = rule.onNodeWithTag("item2").semanticsId()

        // Act.
        rule.runOnIdle { androidComposeView.createAccessibilityNodeInfo(containerId) }
        val info0 = rule.runOnIdle { androidComposeView.createAccessibilityNodeInfo(item0Id) }
        val info1 = rule.runOnIdle { androidComposeView.createAccessibilityNodeInfo(item1Id) }
        val info2 = rule.runOnIdle { androidComposeView.createAccessibilityNodeInfo(item2Id) }

        // Assert.
        rule.runOnIdle {
            assertThat(info0.drawingOrder).isEqualTo(2)
            assertThat(info1.drawingOrder).isEqualTo(0)
            assertThat(info2.drawingOrder).isEqualTo(1)
        }
    }

    @Test
    fun nodeAddition_sendsSubtreeChangedEvent() {
        // Arrange.
        var hasContentDescription by mutableStateOf(false)
        rule.mainClock.autoAdvance = false
        rule.setContentWithAccessibilityEnabled {
            Box(
                Modifier.size(10.dp).semantics {
                    if (hasContentDescription) {
                        contentDescription = "Test"
                    }
                }
            )
        }

        // Act.
        rule.runOnIdle { hasContentDescription = !hasContentDescription }
        rule.mainClock.advanceTimeBy(accessibilityEventLoopIntervalMs)

        // Assert.
        rule.runOnIdle {
            assertThat(dispatchedAccessibilityEvents)
                .comparingElementsUsing(AccessibilityEventComparator)
                .containsExactly(
                    AccessibilityEvent().apply {
                        eventType = TYPE_WINDOW_CONTENT_CHANGED
                        contentChangeTypes = CONTENT_CHANGE_TYPE_CONTENT_DESCRIPTION
                        contentDescription = "Test"
                    }
                )
        }
    }

    @Test
    fun nodeRemoval_sendsSubtreeChangedEvent() {
        // Arrange.
        var hasContentDescription by mutableStateOf(true)
        rule.mainClock.autoAdvance = false
        rule.setContentWithAccessibilityEnabled {
            Box(
                Modifier.size(10.dp).semantics {
                    if (hasContentDescription) {
                        contentDescription = "Test"
                    }
                }
            )
        }

        // Act.
        rule.runOnIdle { hasContentDescription = !hasContentDescription }
        rule.mainClock.advanceTimeBy(accessibilityEventLoopIntervalMs)

        // Assert.
        rule.runOnIdle {
            assertThat(dispatchedAccessibilityEvents)
                .comparingElementsUsing(AccessibilityEventComparator)
                .containsExactly(
                    AccessibilityEvent().apply {
                        eventType = TYPE_WINDOW_CONTENT_CHANGED
                        contentDescription = null
                    }
                )
        }
    }

    @Test
    fun nodeRemoval_prunesCustomActionsAndDrawingOrderMappings() {
        // Arrange.
        var showItem1 by mutableStateOf(true)
        val rootAction = CustomAccessibilityAction("RootAction") { true }
        val customAction1 = CustomAccessibilityAction("Action1") { true }
        val customAction2 = CustomAccessibilityAction("Action2") { true }

        rule.setContentWithAccessibilityEnabled {
            Column(Modifier.size(100.dp).semantics { this.customActions = listOf(rootAction) }) {
                if (showItem1) {
                    Box(
                        Modifier.size(10.dp).testTag("button1").semantics(mergeDescendants = true) {
                            this.role = Role.Button
                            this.customActions = listOf(customAction1)
                        }
                    ) {
                        Box(Modifier.size(5.dp).semantics { contentDescription = "Label1" })
                    }
                }
                Box(Modifier.size(10.dp).semantics { this.customActions = listOf(customAction2) })
            }
        }

        val delegate = androidComposeView.composeAccessibilityDelegate
        val hostId = AccessibilityNodeProviderCompat.HOST_VIEW_ID
        val id1 = rule.onNodeWithTag("button1").semanticsId()
        val fakeRoleNodeId1 = id1 + RoleFakeNodeIdOffset
        val id2 =
            rule
                .onNode(
                    SemanticsMatcher.expectValue(
                        androidx.compose.ui.semantics.SemanticsActions.CustomActions,
                        listOf(customAction2),
                    )
                )
                .semanticsId()

        // Populate root, parent, and child node infos to assign drawing orders (including fake
        // role node) and custom action IDs.
        rule.runOnIdle {
            val hostInfo = androidComposeView.createAccessibilityNodeInfo(hostId)
            val columnId =
                rule
                    .onNode(
                        SemanticsMatcher.expectValue(
                            androidx.compose.ui.semantics.SemanticsActions.CustomActions,
                            listOf(rootAction),
                        )
                    )
                    .semanticsId()
            if (columnId != androidComposeView.semanticsOwner.rootInfo.semanticsId) {
                androidComposeView.createAccessibilityNodeInfo(columnId)
            }
            assertThat(hostInfo).isNotNull()
            androidComposeView.createAccessibilityNodeInfo(id1)
            androidComposeView.createAccessibilityNodeInfo(id2)

            // Also populate HOST_VIEW_ID custom actions if root has semantics, or columnId
            assertThat(delegate.actionIdToLabel.containsKey(id1)).isTrue()
            assertThat(delegate.labelToActionId.containsKey(id1)).isTrue()
            assertThat(delegate.drawingOrder.containsKey(id1)).isTrue()
            assertThat(delegate.drawingOrder.containsKey(fakeRoleNodeId1)).isTrue()

            assertThat(delegate.actionIdToLabel.containsKey(id2)).isTrue()
            assertThat(delegate.labelToActionId.containsKey(id2)).isTrue()
            assertThat(delegate.drawingOrder.containsKey(id2)).isTrue()
        }

        // Act: Remove item 1 from the composition while retaining item 2.
        rule.runOnIdle { showItem1 = false }
        rule.mainClock.advanceTimeBy(accessibilityEventLoopIntervalMs)

        // Assert: Ensure all three maps pruned item 1 (and its fake role child) while retaining
        // item 2.
        rule.runOnIdle {
            assertThat(delegate.actionIdToLabel.containsKey(id1)).isFalse()
            assertThat(delegate.labelToActionId.containsKey(id1)).isFalse()
            assertThat(delegate.drawingOrder.containsKey(id1)).isFalse()
            assertThat(delegate.drawingOrder.containsKey(fakeRoleNodeId1)).isFalse()

            assertThat(delegate.actionIdToLabel.containsKey(id2)).isTrue()
            assertThat(delegate.labelToActionId.containsKey(id2)).isTrue()
            assertThat(delegate.drawingOrder.containsKey(id2)).isTrue()
        }

        // Act: Detaching the view clears remaining node mappings.
        rule.runOnIdle { delegate.onViewDetachedFromWindow(androidComposeView) }

        rule.runOnIdle {
            assertThat(delegate.actionIdToLabel.isEmpty()).isTrue()
            assertThat(delegate.labelToActionId.isEmpty()).isTrue()
            assertThat(delegate.drawingOrder.isEmpty()).isTrue()
        }
    }

    @Test
    fun sendErrorEvent_onErrorSet() {
        // Arrange.
        var isError by mutableStateOf(false)
        rule.setContentWithAccessibilityEnabled {
            BasicTextField(
                rememberTextFieldState("text"),
                Modifier.semantics { if (isError) this.error("error") },
            )
        }

        // Act.
        rule.runOnIdle { isError = true }
        rule.mainClock.advanceTimeBy(accessibilityEventLoopIntervalMs)

        // Assert.
        rule.runOnIdle {
            assertThat(dispatchedAccessibilityEvents)
                .comparingElementsUsing(AccessibilityEventComparator)
                .contains(
                    AccessibilityEvent().apply {
                        eventType = TYPE_WINDOW_CONTENT_CHANGED
                        contentChangeTypes =
                            CONTENT_CHANGE_TYPE_CONTENT_INVALID or CONTENT_CHANGE_TYPE_ERROR
                    }
                )
        }
    }

    @Test
    fun sendErrorEvent_onErrorMessageChange() {
        // Arrange.
        var errorMessage by mutableStateOf("old error")
        rule.setContentWithAccessibilityEnabled {
            BasicTextField(
                rememberTextFieldState("text"),
                Modifier.semantics { this.error(errorMessage) },
            )
        }

        // Act.
        rule.runOnIdle { errorMessage = "new error" }
        rule.mainClock.advanceTimeBy(accessibilityEventLoopIntervalMs)

        // Assert.
        // Assert.
        rule.runOnIdle {
            assertThat(dispatchedAccessibilityEvents)
                .comparingElementsUsing(AccessibilityEventComparator)
                .contains(
                    AccessibilityEvent().apply {
                        eventType = TYPE_WINDOW_CONTENT_CHANGED
                        contentChangeTypes =
                            CONTENT_CHANGE_TYPE_CONTENT_INVALID or CONTENT_CHANGE_TYPE_ERROR
                    }
                )
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = 24)
    fun testHideFromAccessibility_propagatesToMergedChildren() {
        // Arrange.
        val tagParent = "parent"
        val tagMergingChild = "mergingChild"
        val tagNonMergingChild = "nonMergingChild"
        rule.setContentWithAccessibilityEnabled {
            Column(
                Modifier.semantics(mergeDescendants = true) { hideFromAccessibility() }
                    .testTag(tagParent)
                    .size(100.toDp())
            ) {
                Box(
                    Modifier.semantics(mergeDescendants = true) { contentDescription = "child" }
                        .testTag(tagMergingChild)
                        .size(50.toDp())
                )
                Box(
                    Modifier.semantics { contentDescription = "child2" }
                        .testTag(tagNonMergingChild)
                        .size(50.toDp())
                )
            }
        }
        val parentId = rule.onNodeWithTag(tagParent).semanticsId()
        val mergingChildId =
            rule.onNodeWithTag(tagMergingChild, useUnmergedTree = true).semanticsId()
        val nonMergingChildId =
            rule.onNodeWithTag(tagNonMergingChild, useUnmergedTree = true).semanticsId()

        // Act.
        val parentInfo = rule.runOnIdle { androidComposeView.createAccessibilityNodeInfo(parentId) }
        val mergingChildInfo = rule.runOnIdle {
            androidComposeView.createAccessibilityNodeInfo(mergingChildId)
        }
        val nonMergingChildInfo = rule.runOnIdle {
            androidComposeView.createAccessibilityNodeInfo(nonMergingChildId)
        }

        // Assert.
        rule.runOnIdle {
            assertThat(parentInfo).isNotNull()
            assertThat(parentInfo.isVisibleToUser).isFalse()
            assertThat(parentInfo.isScreenReaderFocusable).isFalse()

            assertThat(mergingChildInfo).isNotNull()
            assertThat(mergingChildInfo.isVisibleToUser).isFalse()
            assertThat(mergingChildInfo.isScreenReaderFocusable).isFalse()

            assertThat(nonMergingChildInfo).isNotNull()
            assertThat(nonMergingChildInfo.isVisibleToUser).isFalse()
            assertThat(nonMergingChildInfo.isScreenReaderFocusable).isFalse()
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = 24)
    fun testHideFromAccessibility_propagatesToDeeplyNestedMergedChildren() {
        // Arrange.
        val tagParent = "parent"
        val tagChild = "child"
        val tagGrandchild = "grandchild"
        rule.setContentWithAccessibilityEnabled {
            Column(
                Modifier.semantics(mergeDescendants = true) { hideFromAccessibility() }
                    .testTag(tagParent)
                    .size(100.toDp())
            ) {
                Column(
                    Modifier.semantics(mergeDescendants = true) { contentDescription = "child" }
                        .testTag(tagChild)
                        .size(50.toDp())
                ) {
                    Box(
                        Modifier.semantics { contentDescription = "grandchild" }
                            .testTag(tagGrandchild)
                            .size(50.toDp())
                    )
                }
            }
        }
        val parentId = rule.onNodeWithTag(tagParent).semanticsId()
        val childId = rule.onNodeWithTag(tagChild, useUnmergedTree = true).semanticsId()
        val grandchildId = rule.onNodeWithTag(tagGrandchild, useUnmergedTree = true).semanticsId()

        // Act.
        val parentInfo = rule.runOnIdle { androidComposeView.createAccessibilityNodeInfo(parentId) }
        val childInfo = rule.runOnIdle { androidComposeView.createAccessibilityNodeInfo(childId) }
        val grandchildInfo = rule.runOnIdle {
            androidComposeView.createAccessibilityNodeInfo(grandchildId)
        }

        // Assert.
        rule.runOnIdle {
            assertThat(parentInfo).isNotNull()
            assertThat(parentInfo.isVisibleToUser).isFalse()
            assertThat(parentInfo.isScreenReaderFocusable).isFalse()

            assertThat(childInfo).isNotNull()
            assertThat(childInfo.isVisibleToUser).isFalse()
            assertThat(childInfo.isScreenReaderFocusable).isFalse()

            assertThat(grandchildInfo).isNotNull()
            assertThat(grandchildInfo.isVisibleToUser).isFalse()
            assertThat(grandchildInfo.isScreenReaderFocusable).isFalse()
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = 24)
    fun testHitTest_doesNotHitHiddenMergedChildren() {
        // Arrange.
        val tagParent = "parent"
        val tagChild = "child"
        rule.setContentWithAccessibilityEnabled {
            Box(
                Modifier.semantics(mergeDescendants = true) { hideFromAccessibility() }
                    .testTag(tagParent)
                    .size(100.toDp())
            ) {
                Box(
                    Modifier.semantics(mergeDescendants = true) { contentDescription = "child" }
                        .testTag(tagChild)
                        .size(50.toDp())
                )
            }
        }
        rule.waitForIdle()
        val delegate = androidComposeView.composeAccessibilityDelegate

        // Act.
        val density = rule.density
        val hitPx = with(density) { 25.toDp().toPx() }
        val hitId = rule.runOnIdle { delegate.hitTestSemanticsAt(hitPx, hitPx) }

        // Assert.
        rule.runOnIdle {
            // Should not hit the child because it is in a merging hidden subtree
            assertThat(hitId).isEqualTo(InvalidId)
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = 24)
    fun testHitTest_skipsInlineLinkMarker() {
        // Arrange. Inline text links are exposed as spans, so hover goes to the text node.
        rule.setContentWithAccessibilityEnabled {
            Box(
                Modifier.size(100.toDp()).semantics {
                    testTag = tag
                    contentDescription = "text"
                }
            ) {
                Box(
                    Modifier.size(100.toDp()).semantics {
                        this[SemanticsProperties.LinkTestMarker] = Unit
                        onClick { true }
                    }
                )
            }
        }
        val textId = rule.onNodeWithTag(tag).semanticsId()
        val delegate = androidComposeView.composeAccessibilityDelegate

        // Act.
        val hitPx = with(rule.density) { 50.toDp().toPx() }
        val hitId = rule.runOnIdle { delegate.hitTestSemanticsAt(hitPx, hitPx) }

        // Assert.
        rule.runOnIdle { assertThat(hitId).isEqualTo(textId) }
    }

    @Test
    @SdkSuppress(minSdkVersion = 24)
    fun testHideFromAccessibility_propagatesToFakeNodes() {
        // Arrange.
        val tagParent = "parent"
        rule.setContentWithAccessibilityEnabled {
            Box(
                Modifier.semantics(mergeDescendants = true) {
                        role = Role.Button
                        hideFromAccessibility()
                    }
                    .testTag(tagParent)
            ) {
                Text("button")
            }
        }
        val parentId = rule.onNodeWithTag(tagParent).semanticsId()
        val fakeNodeId = parentId + RoleFakeNodeIdOffset

        // Act.
        val parentInfo = rule.runOnIdle { androidComposeView.createAccessibilityNodeInfo(parentId) }
        val fakeNodeInfo = rule.runOnIdle {
            androidComposeView.createAccessibilityNodeInfo(fakeNodeId)
        }

        // Assert.
        rule.runOnIdle {
            assertThat(parentInfo).isNotNull()
            assertThat(parentInfo.isVisibleToUser).isFalse()

            assertThat(fakeNodeInfo).isNotNull()
            assertThat(fakeNodeInfo.isVisibleToUser).isFalse()
        }
    }

    @Test
    fun hintText_isReadFromSemanticsConfig() {
        rule.setContent {
            Box(
                modifier =
                    Modifier.semantics {
                        hintText = "text"
                        setText { true }
                    }
            )
        }

        rule
            .onNode(SemanticsMatcher.expectValue(SemanticsProperties.HintText, "text"))
            .assertExists()
    }

    @Test
    fun hintText_mapsToAccessibilityNodeInfo_showingHint() {
        val hint = "hintText"
        rule.setContentWithAccessibilityEnabled {
            BasicTextField(
                rememberTextFieldState(""),
                modifier =
                    Modifier.testTag(tag).semantics {
                        hintText = hint
                        isEditable = true
                    },
            )
        }
        val virtualViewId = rule.onNodeWithTag(tag).semanticsId()

        // Act.
        val info = rule.runOnIdle { androidComposeView.createAccessibilityNodeInfo(virtualViewId) }

        // Assert.
        rule.runOnIdle { assertThat(info.hintText).isEqualTo(hint) }
    }

    @Test
    fun hintText_mapsToAccessibilityNodeInfo_notShowingHint() {
        val hint = "hintText"
        rule.setContentWithAccessibilityEnabled {
            BasicTextField(
                rememberTextFieldState("text"),
                modifier =
                    Modifier.testTag(tag).semantics {
                        hintText = hint
                        isEditable = true
                    },
            )
        }
        val virtualViewId = rule.onNodeWithTag(tag).semanticsId()

        // Act.
        val info = rule.runOnIdle { androidComposeView.createAccessibilityNodeInfo(virtualViewId) }

        // Assert.
        rule.runOnIdle { assertThat(info.hintText).isEqualTo(hint) }
    }

    @Test
    fun hintText_emptyTextField_hasNoStateDescription_andIsScreenReaderFocusable() {
        val hint = "hintText"
        rule.setContentWithAccessibilityEnabled {
            BasicTextField(
                rememberTextFieldState(""),
                modifier =
                    Modifier.testTag(tag).semantics {
                        hintText = hint
                        isEditable = true
                    },
            )
        }
        val virtualViewId = rule.onNodeWithTag(tag).semanticsId()

        // Act.
        val info = rule.runOnIdle { androidComposeView.createAccessibilityNodeInfo(virtualViewId) }

        // Assert.
        rule.runOnIdle {
            assertThat(info.stateDescription).isNull()

            assertThat(info.isScreenReaderFocusable).isTrue()
        }
    }

    private fun Int.toDp(): Dp = with(rule.density) { this@toDp.toDp() }

    private fun ComposeContentTestRule.setContentWithAccessibilityEnabled(
        content: @Composable () -> Unit
    ) {
        setContent {
            androidComposeView = LocalView.current as AndroidComposeView
            with(androidComposeView.composeAccessibilityDelegate) {
                accessibilityForceEnabledForTesting = true
                SendRecurringAccessibilityEventsIntervalMillis = 0L
                onSendAccessibilityEvent = {
                    dispatchedAccessibilityEvents += it
                    false
                }
            }
            content()
        }

        // Advance the clock past the first accessibility event loop, and clear the initial
        // events as we are want the assertions to check the events that were generated later.
        runOnIdle { mainClock.advanceTimeBy(accessibilityEventLoopIntervalMs) }
        runOnIdle { dispatchedAccessibilityEvents.clear() }
    }

    // previousSemanticsRoot starts as a copy of the root without children, so the first semantics
    // check reports the initial content as a subtree change of the root, next to the subtree
    // changes of the nodes that were laid out.
    @Test
    fun firstSemanticsCheck_sendsSubtreeChangeForRoot() {
        rule.setContent {
            androidComposeView = LocalView.current as AndroidComposeView
            with(androidComposeView.composeAccessibilityDelegate) {
                accessibilityForceEnabledForTesting = true
                onSendAccessibilityEvent = {
                    dispatchedAccessibilityEvents += it
                    false
                }
            }
            Column {
                Box(Modifier.size(10.dp).testTag("first").semantics { contentDescription = "1" })
                Box(Modifier.size(10.dp).testTag("second").semantics { contentDescription = "2" })
            }
        }
        val firstId = rule.onNodeWithTag("first").semanticsId()
        val secondId = rule.onNodeWithTag("second").semanticsId()
        val getSourceNodeIdMethod =
            AccessibilityRecord::class.java.getDeclaredMethod("getSourceNodeId").apply {
                isAccessible = true
            }

        // The first pass runs the semantics check, the second sends the batched subtree change.
        repeat(2) {
            rule.mainClock.advanceTimeBy(accessibilityEventLoopIntervalMs)
            rule.waitForIdle()
        }

        rule.runOnIdle {
            val subtreeSourceIds =
                dispatchedAccessibilityEvents
                    .filter {
                        it.eventType == TYPE_WINDOW_CONTENT_CHANGED &&
                            (it.contentChangeTypes and
                                AccessibilityEvent.CONTENT_CHANGE_TYPE_SUBTREE) != 0
                    }
                    .map { ((getSourceNodeIdMethod.invoke(it) as Long) shr 32).toInt() }
            // On API < 26, AccessibilityRecord encodes HOST_VIEW_ID (-1) as UNDEFINED_ITEM_ID
            // (Int.MAX_VALUE) in the upper 32 bits of getSourceNodeId().
            val expectedHostVirtualId =
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    AccessibilityNodeProviderCompat.HOST_VIEW_ID
                } else {
                    Int.MAX_VALUE
                }
            assertThat(subtreeSourceIds).containsExactly(firstId, expectedHostVirtualId, secondId)
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = 37)
    fun testPopulateExtraRenderingInfo_textColorWithAlpha() {
        // Arrange.
        val textColor = Color(0x77ff3322)
        rule.setContentWithAccessibilityEnabled {
            BasicText(text = "Hello", style = TextStyle(color = textColor))
        }
        val virtualViewId = rule.onNodeWithText("Hello").semanticsId()
        val info = rule.runOnIdle { androidComposeView.createAccessibilityNodeInfo(virtualViewId) }

        // Act.
        androidComposeView.composeAccessibilityDelegate
            .getAccessibilityNodeProvider(androidComposeView)
            .addExtraDataToAccessibilityNodeInfo(
                virtualViewId,
                info,
                EXTRA_DATA_RENDERING_INFO_KEY,
                Bundle(),
            )

        // Assert.
        rule.runOnIdle {
            val extraRenderingInfo = info.unwrap().extraRenderingInfo
            assertThat(extraRenderingInfo).isNotNull()
            assertThat(extraRenderingInfo!!.textColor).isEqualTo(textColor.toArgb())
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = 37)
    fun testPopulateExtraRenderingInfo_textBackgroundColorTakesPrecedenceOverModifierBackground() {
        // Arrange.
        val textColor = Color(0x77ff3322)
        rule.setContentWithAccessibilityEnabled {
            BasicText(
                text = "Hello",
                style = TextStyle(color = textColor, background = Color.Yellow),
                modifier = Modifier.background(Color.Green),
            )
        }
        val virtualViewId = rule.onNodeWithText("Hello").semanticsId()
        val info = rule.runOnIdle { androidComposeView.createAccessibilityNodeInfo(virtualViewId) }

        // Act.
        androidComposeView.composeAccessibilityDelegate
            .getAccessibilityNodeProvider(androidComposeView)
            .addExtraDataToAccessibilityNodeInfo(
                virtualViewId,
                info,
                EXTRA_DATA_RENDERING_INFO_KEY,
                Bundle(),
            )

        // Assert.
        rule.runOnIdle {
            val extraRenderingInfo = info.unwrap().extraRenderingInfo
            assertThat(extraRenderingInfo).isNotNull()
            assertThat(extraRenderingInfo!!.textColor).isEqualTo(textColor.toArgb())
            assertThat(extraRenderingInfo!!.backgroundColor).isEqualTo(Color.Yellow.toArgb())
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = 37)
    fun testPopulateExtraRenderingInfo_textColor_usesGlobalStyleNotSpanStyle() {
        // Arrange.
        val globalColor = Color.Blue
        val spanColor = Color.Red
        val annotatedString = buildAnnotatedString {
            withStyle(SpanStyle(color = spanColor)) { append("Hello") }
        }
        rule.setContentWithAccessibilityEnabled {
            BasicText(text = annotatedString, style = TextStyle(color = globalColor))
        }
        val virtualViewId = rule.onNodeWithText("Hello").semanticsId()
        val info = rule.runOnIdle { androidComposeView.createAccessibilityNodeInfo(virtualViewId) }

        // Act.
        androidComposeView.composeAccessibilityDelegate
            .getAccessibilityNodeProvider(androidComposeView)
            .addExtraDataToAccessibilityNodeInfo(
                virtualViewId,
                info,
                EXTRA_DATA_RENDERING_INFO_KEY,
                Bundle(),
            )

        // Assert.
        rule.runOnIdle {
            val extraRenderingInfo = info.unwrap().extraRenderingInfo
            assertThat(extraRenderingInfo).isNotNull()
            assertThat(extraRenderingInfo!!.textColor).isEqualTo(globalColor.toArgb())
        }
    }

    @Test
    fun testPopulateAccessibilityNodeInfo_textColor_spanStyle() {
        // Arrange.
        val textColor1 = Color.Blue
        val textColor2 = Color.Red
        val annotatedString = buildAnnotatedString {
            withStyle(SpanStyle(color = textColor1)) { append("Hello ") }
            withStyle(SpanStyle(color = textColor2)) { append("World") }
        }
        rule.setContentWithAccessibilityEnabled { BasicText(text = annotatedString) }
        val virtualViewId = rule.onNodeWithText("Hello World").semanticsId()
        val info = rule.runOnIdle { androidComposeView.createAccessibilityNodeInfo(virtualViewId) }

        // Assert.
        rule.runOnIdle {
            val text = info.text as Spanned
            val spans = text.getSpans(0, text.length, ForegroundColorSpan::class.java)
            assertThat(spans.size).isEqualTo(2)
            assertThat(spans[0].foregroundColor).isEqualTo(textColor1.toArgb())
            assertThat(spans[1].foregroundColor).isEqualTo(textColor2.toArgb())
        }
    }

    @Test
    fun testPopulateAccessibilityNodeInfo_textBackgroundColor_spanStyle() {
        // Arrange.
        val textColor1 = Color.Blue
        val textColor2 = Color.Red
        val bgColor1 = Color.Yellow
        val annotatedString = buildAnnotatedString {
            withStyle(SpanStyle(color = textColor1, background = bgColor1)) { append("Hello ") }
            withStyle(SpanStyle(color = textColor2)) { append("World") }
        }
        rule.setContentWithAccessibilityEnabled { BasicText(text = annotatedString) }
        val virtualViewId = rule.onNodeWithText("Hello World").semanticsId()
        val info = rule.runOnIdle { androidComposeView.createAccessibilityNodeInfo(virtualViewId) }

        // Assert.
        rule.runOnIdle {
            val text = info.text as Spanned
            val spans = text.getSpans(0, text.length, ForegroundColorSpan::class.java)
            assertThat(spans.size).isEqualTo(2)
            assertThat(spans[0].foregroundColor).isEqualTo(textColor1.toArgb())
            assertThat(spans[1].foregroundColor).isEqualTo(textColor2.toArgb())

            val bgSpans = text.getSpans(0, text.length, BackgroundColorSpan::class.java)
            assertThat(bgSpans.size).isEqualTo(1)
            assertThat(bgSpans[0].backgroundColor).isEqualTo(bgColor1.toArgb())
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = 37)
    fun testPopulateExtraRenderingInfo_linkColor() {
        // Arrange.
        val linkColor = Color.Green
        val annotatedString = buildAnnotatedString {
            val link =
                LinkAnnotation.Url(
                    "https://example.com",
                    styles = TextLinkStyles(style = SpanStyle(color = linkColor)),
                )
            pushLink(link)
            append("Link")
            pop()
        }
        rule.setContentWithAccessibilityEnabled { BasicText(text = annotatedString) }
        val virtualViewId = rule.onNodeWithText("Link").semanticsId()
        val info = rule.runOnIdle { androidComposeView.createAccessibilityNodeInfo(virtualViewId) }

        // Act.
        androidComposeView.composeAccessibilityDelegate
            .getAccessibilityNodeProvider(androidComposeView)
            .addExtraDataToAccessibilityNodeInfo(
                virtualViewId,
                info,
                EXTRA_DATA_RENDERING_INFO_KEY,
                Bundle(),
            )

        // Assert.
        rule.runOnIdle {
            val extraRenderingInfo = info.unwrap().extraRenderingInfo
            assertThat(extraRenderingInfo).isNotNull()
            assertThat(extraRenderingInfo!!.linkTextColor).isEqualTo(linkColor.toArgb())
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = 37)
    fun testPopulateExtraRenderingInfo_placeholder_separateColor() {
        // Arrange.
        val placeholderColor = Color.Red
        val mainColor = Color.Blue
        val tag = "TextField"
        rule.setContentWithAccessibilityEnabled {
            TextField(
                state = rememberTextFieldState(),
                placeholder = { Text("Placeholder", color = placeholderColor) },
                textStyle = TextStyle(color = mainColor),
                modifier = Modifier.semantics { testTag = tag },
            )
        }
        val virtualViewId = rule.onNodeWithText("Placeholder", useUnmergedTree = true).semanticsId()
        val info = rule.runOnIdle { androidComposeView.createAccessibilityNodeInfo(virtualViewId) }

        // Act.
        androidComposeView.composeAccessibilityDelegate
            .getAccessibilityNodeProvider(androidComposeView)
            .addExtraDataToAccessibilityNodeInfo(
                virtualViewId,
                info,
                EXTRA_DATA_RENDERING_INFO_KEY,
                Bundle(),
            )

        // Assert.
        rule.runOnIdle {
            val extraRenderingInfo = info.unwrap().extraRenderingInfo
            assertThat(extraRenderingInfo).isNotNull()
            assertThat(extraRenderingInfo!!.textColor).isEqualTo(placeholderColor.toArgb())
            assertThat(extraRenderingInfo.textColor).isNotEqualTo(mainColor.toArgb())
            // Verify that there is no hint color specified (it should be 0 by default)
            assertThat(extraRenderingInfo.hintTextColor).isEqualTo(0)
        }

        val textFieldVirtualViewId = rule.onNodeWithTag(tag).semanticsId()
        val textFieldInfo = rule.runOnIdle {
            androidComposeView.createAccessibilityNodeInfo(textFieldVirtualViewId)
        }

        androidComposeView.composeAccessibilityDelegate
            .getAccessibilityNodeProvider(androidComposeView)
            .addExtraDataToAccessibilityNodeInfo(
                textFieldVirtualViewId,
                textFieldInfo,
                EXTRA_DATA_RENDERING_INFO_KEY,
                Bundle(),
            )

        rule.runOnIdle {
            val extraRenderingInfo = textFieldInfo.unwrap().extraRenderingInfo
            assertThat(extraRenderingInfo).isNotNull()
            assertThat(extraRenderingInfo!!.textColor).isEqualTo(mainColor.toArgb())
            // Verify that there is no hint color specified (it should be 0 by default)
            assertThat(extraRenderingInfo.hintTextColor).isEqualTo(0)
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = 37)
    fun testPopulateExtraRenderingInfo_backgroundColor() {
        // Arrange.
        val backgroundColor = Color.Yellow
        val tag = "BoxWithBackground"
        rule.setContentWithAccessibilityEnabled {
            Box(Modifier.size(10.dp).background(backgroundColor).semantics { testTag = tag })
        }
        val virtualViewId = rule.onNodeWithTag(tag).semanticsId()
        val info = rule.runOnIdle { androidComposeView.createAccessibilityNodeInfo(virtualViewId) }
        assertThat(info.availableExtraData).contains(EXTRA_DATA_RENDERING_INFO_KEY)

        // Act.
        androidComposeView.composeAccessibilityDelegate
            .getAccessibilityNodeProvider(androidComposeView)
            .addExtraDataToAccessibilityNodeInfo(
                virtualViewId,
                info,
                EXTRA_DATA_RENDERING_INFO_KEY,
                Bundle(),
            )

        // Assert.
        rule.runOnIdle {
            val extraRenderingInfo = info.unwrap().extraRenderingInfo
            assertThat(extraRenderingInfo).isNotNull()
            assertThat(extraRenderingInfo!!.backgroundColor).isEqualTo(backgroundColor.toArgb())
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = 37)
    fun testPopulateExtraRenderingInfo_gradient_noBackgroundColor() {
        // Arrange.
        val tag = "BoxWithBackground"
        rule.setContentWithAccessibilityEnabled {
            Box(
                Modifier.size(10.dp)
                    .background(
                        brush = Brush.linearGradient(colors = listOf(Color.Red, Color.Yellow))
                    )
                    .semantics { testTag = tag }
            )
        }
        val virtualViewId = rule.onNodeWithTag(tag).semanticsId()
        val info = rule.runOnIdle { androidComposeView.createAccessibilityNodeInfo(virtualViewId) }

        // Act.
        androidComposeView.composeAccessibilityDelegate
            .getAccessibilityNodeProvider(androidComposeView)
            .addExtraDataToAccessibilityNodeInfo(
                virtualViewId,
                info,
                EXTRA_DATA_RENDERING_INFO_KEY,
                Bundle(),
            )

        // Assert.
        rule.runOnIdle {
            val extraRenderingInfo = info.unwrap().extraRenderingInfo
            assertThat(extraRenderingInfo).isNotNull()
            assertThat(extraRenderingInfo!!.backgroundColor).isEqualTo(0)
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = 37)
    fun testPopulateExtraRenderingInfo_backgroundColor_alphaCombined() {
        // Arrange.
        val baseColor = Color.Red.copy(alpha = 0.5f)
        val brushAlpha = 0.6f
        val expectedColor = baseColor.copy(alpha = baseColor.alpha * brushAlpha)
        val tag = "BoxWithBackground"
        rule.setContentWithAccessibilityEnabled {
            Box(
                Modifier.size(10.dp)
                    .background(brush = SolidColor(baseColor), alpha = brushAlpha)
                    .semantics { testTag = tag }
            )
        }
        val virtualViewId = rule.onNodeWithTag(tag).semanticsId()
        val info = rule.runOnIdle { androidComposeView.createAccessibilityNodeInfo(virtualViewId) }
        assertThat(info.availableExtraData).contains(EXTRA_DATA_RENDERING_INFO_KEY)

        // Act.
        androidComposeView.composeAccessibilityDelegate
            .getAccessibilityNodeProvider(androidComposeView)
            .addExtraDataToAccessibilityNodeInfo(
                virtualViewId,
                info,
                EXTRA_DATA_RENDERING_INFO_KEY,
                Bundle(),
            )

        // Assert.
        rule.runOnIdle {
            val extraRenderingInfo = info.unwrap().extraRenderingInfo
            assertThat(extraRenderingInfo).isNotNull()
            assertThat(extraRenderingInfo!!.backgroundColor).isEqualTo(expectedColor.toArgb())
        }
    }

    private fun AndroidComposeView.createAccessibilityNodeInfo(
        semanticsId: Int
    ): AccessibilityNodeInfoCompat {
        val accNodeInfo = accessibilityNodeProvider.createAccessibilityNodeInfo(semanticsId)
        checkNotNull(accNodeInfo) { "Could not find semantics node with id = $semanticsId" }
        return AccessibilityNodeInfoCompat.wrap(accNodeInfo)
    }

    /**
     * Safely attempts to retrieve the [AccessibilityNodeInfoCompat] for a given [semanticsId].
     *
     * In environments where active accessibility services are running (e.g. CI/cloud automated
     * testing environments), querying a node that is completely offscreen (and thus skipped from
     * the active tree hierarchy) will return null, causing [createAccessibilityNodeInfo] to throw
     * [IllegalStateException].
     *
     * Under local inactive settings where no screen reader is present in settings, a mock empty
     * node is returned with `isVisibleToUser = false`.
     *
     * This helper intercepts the exception and returns null when offscreen nodes are not present in
     * the active tree, which successfully signifies that they are invisible to accessibility.
     */
    private fun AndroidComposeView.createAccessibilityNodeInfoIfPossible(
        semanticsId: Int
    ): AccessibilityNodeInfoCompat? {
        return try {
            createAccessibilityNodeInfo(semanticsId)
        } catch (e: IllegalStateException) {
            null
        }
    }

    companion object {
        internal val IdAndLabel =
            Correspondence.from<AccessibilityActionCompat, AccessibilityActionCompat>(
                { actual, expected ->
                    actual != null &&
                        expected != null &&
                        actual.id == expected.id &&
                        actual.label == expected.label
                },
                "has same id and label as",
            )

        internal val AccessibilityEventComparator =
            Correspondence.from<AccessibilityEvent, AccessibilityEvent>(
                { actual, expected ->
                    actual != null &&
                        expected != null &&
                        actual.eventType == expected.eventType &&
                        actual.eventTime == expected.eventTime &&
                        actual.packageName == expected.packageName &&
                        actual.movementGranularity == expected.movementGranularity &&
                        actual.action == expected.action &&
                        actual.contentChangeTypes == expected.contentChangeTypes &&
                        (SDK_INT < P || actual.windowChanges == expected.windowChanges) &&
                        actual.className.contentEquals(expected.className) &&
                        actual.text.toString() == expected.text.toString() &&
                        actual.contentDescription.contentEquals(expected.contentDescription) &&
                        actual.itemCount == expected.itemCount &&
                        actual.currentItemIndex == expected.currentItemIndex &&
                        actual.isEnabled == expected.isEnabled &&
                        actual.isPassword == expected.isPassword &&
                        actual.isChecked == expected.isChecked &&
                        actual.isFullScreen == expected.isFullScreen &&
                        actual.isScrollable == expected.isScrollable &&
                        actual.beforeText.contentEquals(expected.beforeText) &&
                        actual.fromIndex == expected.fromIndex &&
                        actual.toIndex == expected.toIndex &&
                        actual.scrollX == expected.scrollX &&
                        actual.scrollY == expected.scrollY &&
                        actual.maxScrollX == expected.maxScrollX &&
                        actual.maxScrollY == expected.maxScrollY &&
                        // Prior to API 30 (R), AccessibilityRecord.clear() does not reset
                        // mScrollDeltaX/Y when AccessibilityEvents are recycled into sPool.
                        (SDK_INT < R || actual.scrollDeltaX == expected.scrollDeltaX) &&
                        (SDK_INT < R || actual.scrollDeltaY == expected.scrollDeltaY) &&
                        actual.addedCount == expected.addedCount &&
                        actual.removedCount == expected.removedCount &&
                        actual.parcelableData == expected.parcelableData &&
                        actual.recordCount == expected.recordCount
                },
                "has same properties as",
            )
    }

    @Test
    fun onViewDetachedFromWindow_nullHandler_doesNotCrash() {
        // A newly instantiated View is not attached to a window, so view.handler is null.
        rule.runOnUiThread {
            val view = rule.createAndroidComposeView(coroutineContext = Dispatchers.Main)
            val delegate = AndroidComposeViewAccessibilityDelegateCompat(view)
            delegate.onViewDetachedFromWindow(view)
        }
    }

    @Test
    fun onViewDetachedFromWindow_runnableExitsEarly_whenDetached() {
        rule.runOnUiThread {
            // 1. Create a real view (naturally detached, so isAttachedToWindow is false)
            val view = rule.createAndroidComposeView(coroutineContext = Dispatchers.Main)
            val delegate = AndroidComposeViewAccessibilityDelegateCompat(view)

            // Set up event interception
            val dispatchedEvents = mutableListOf<AccessibilityEvent>()
            delegate.accessibilityForceEnabledForTesting = true
            delegate.onSendAccessibilityEvent = {
                dispatchedEvents.add(it)
                false
            }

            // 2. Populate the tree with a node containing semantics to force a change
            val childNode = LayoutNode()
            childNode.modifier = Modifier.semantics { text = AnnotatedString("Changed Text") }
            view.root.insertAt(0, childNode)

            // 3. Retrieve the private semanticsChangeChecker runnable via reflection
            val checkerField =
                AndroidComposeViewAccessibilityDelegateCompat::class
                    .java
                    .getDeclaredField("semanticsChangeChecker")
            checkerField.isAccessible = true
            val semanticsChangeChecker = checkerField.get(delegate) as Runnable

            // 4. Run the checker directly
            semanticsChangeChecker.run()

            // 5. Assert that no events were sent.
            assertThat(dispatchedEvents).isEmpty()
        }
    }

    @Test
    fun passwordSemantics_withIsPasswordObfuscated_mapsToAccessibilityNodeInfo() {
        var isPasswordObfuscated by mutableStateOf(true)
        val tag = "passwordField"
        rule.setContentWithAccessibilityEnabled {
            Box(
                Modifier.size(10.dp).testTag(tag).semantics {
                    password(isPasswordObfuscated = isPasswordObfuscated)
                }
            )
        }

        val virtualViewId = rule.onNodeWithTag(tag).semanticsId()
        val infoInitially = rule.runOnIdle {
            androidComposeView.createAccessibilityNodeInfo(virtualViewId)
        }
        assertThat(infoInitially?.isPassword).isTrue()

        rule.runOnIdle { isPasswordObfuscated = false }

        val infoVisible = rule.runOnIdle {
            val newVirtualViewId = rule.onNodeWithTag(tag).semanticsId()
            androidComposeView.createAccessibilityNodeInfo(newVirtualViewId)
        }
        assertThat(infoVisible?.isPassword).isFalse()
    }

    @Test
    fun nonPasswordSemantics_withIsPasswordObfuscated_mapsToAccessibilityNodeInfo() {
        var isPasswordObfuscated by mutableStateOf(true)
        val tag = "nonPasswordField"
        rule.setContentWithAccessibilityEnabled {
            Box(
                Modifier.size(10.dp).testTag(tag).semantics {
                    this[SemanticsProperties.IsPasswordObfuscated] = isPasswordObfuscated
                }
            )
        }

        val virtualViewId = rule.onNodeWithTag(tag).semanticsId()
        val infoInitially = rule.runOnIdle {
            androidComposeView.createAccessibilityNodeInfo(virtualViewId)
        }
        assertThat(infoInitially?.isPassword).isFalse()

        rule.runOnIdle { isPasswordObfuscated = false }

        val infoVisible = rule.runOnIdle {
            val newVirtualViewId = rule.onNodeWithTag(tag).semanticsId()
            androidComposeView.createAccessibilityNodeInfo(newVirtualViewId)
        }
        assertThat(infoVisible?.isPassword).isFalse()
    }

    @Test
    fun passwordVisibilityToggle_usingIsPasswordObfuscated_fromObfuscatedToRevealed_sendTwoSelectionEvents() {
        var isPasswordObfuscated by mutableStateOf(true)
        rule.mainClock.autoAdvance = false
        rule.setContentWithAccessibilityEnabled {
            Box(
                Modifier.size(10.dp).semantics(mergeDescendants = true) {
                    setText { true }
                    password(isPasswordObfuscated = isPasswordObfuscated)
                    textSelectionRange = TextRange(4)
                    editableText = AnnotatedString(if (isPasswordObfuscated) "****" else "1234")
                }
            )
        }

        rule.runOnIdle { isPasswordObfuscated = false }
        rule.mainClock.advanceTimeBy(accessibilityEventLoopIntervalMs)

        rule.runOnIdle {
            assertThat(dispatchedAccessibilityEvents)
                .comparingElementsUsing(AccessibilityEventComparator)
                .containsExactly(
                    AccessibilityEvent().apply {
                        eventType = TYPE_VIEW_TEXT_SELECTION_CHANGED
                        className = "android.widget.EditText"
                        text.add("1234")
                        itemCount = 4
                        fromIndex = 4
                        toIndex = 4
                        isPassword = false
                    },
                    AccessibilityEvent().apply {
                        eventType = TYPE_VIEW_TEXT_SELECTION_CHANGED
                        className = "android.widget.EditText"
                        text.add("1234")
                        itemCount = 4
                        fromIndex = 4
                        toIndex = 4
                        isPassword = false
                    },
                    AccessibilityEvent().apply {
                        eventType = TYPE_WINDOW_CONTENT_CHANGED
                        isPassword = false
                    },
                )
        }
    }

    @Test
    fun passwordVisibilityToggle_usingIsPasswordObfuscated_fromObfuscatedToRevealed_doNotSendTextChangeEvent() {
        var isPasswordObfuscated by mutableStateOf(true)
        rule.mainClock.autoAdvance = false
        rule.setContentWithAccessibilityEnabled {
            Box(
                Modifier.size(10.dp).semantics(mergeDescendants = true) {
                    setText { true }
                    password(isPasswordObfuscated = isPasswordObfuscated)
                    textSelectionRange = TextRange(4)
                    editableText = AnnotatedString(if (isPasswordObfuscated) "****" else "1234")
                }
            )
        }

        rule.runOnIdle { isPasswordObfuscated = false }
        rule.mainClock.advanceTimeBy(accessibilityEventLoopIntervalMs)

        rule.runOnIdle {
            assertThat(dispatchedAccessibilityEvents)
                .comparingElementsUsing(AccessibilityEventComparator)
                .doesNotContain(AccessibilityEvent().apply { eventType = TYPE_VIEW_TEXT_CHANGED })
        }
    }

    @Test
    fun focusChange_dispatchesOnlyTypeViewFocused() {
        var isFocused by mutableStateOf(false)
        rule.setContentWithAccessibilityEnabled {
            Box(Modifier.size(50.dp).testTag("focusableBox").semantics { focused = isFocused })
        }

        rule.runOnIdle { isFocused = true }
        rule.mainClock.advanceTimeBy(accessibilityEventLoopIntervalMs)

        rule.runOnIdle {
            val eventTypes = dispatchedAccessibilityEvents.map { it.eventType }
            assertThat(eventTypes).contains(AccessibilityEvent.TYPE_VIEW_FOCUSED)
            assertThat(eventTypes)
                .doesNotContain(AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUSED)
        }
    }

    @Test
    fun structureChange_addRemoveSwapAndNestedGrandchild_dispatchesSubtreeEvents() {
        var childKeys by mutableStateOf(listOf("A"))
        var showGrandchildInB by mutableStateOf(true)
        rule.mainClock.autoAdvance = false

        rule.setContentWithAccessibilityEnabled {
            Column(Modifier.size(100.dp).testTag("parent").semantics { contentDescription = "P" }) {
                for (itemKey in childKeys) {
                    key(itemKey) {
                        if (itemKey == "B") {
                            Column(
                                Modifier.size(20.dp).testTag("child_B").semantics {
                                    contentDescription = "Child B"
                                }
                            ) {
                                if (showGrandchildInB) {
                                    Box(
                                        Modifier.size(10.dp).semantics {
                                            contentDescription = "Grandchild D"
                                        }
                                    )
                                }
                            }
                        } else {
                            Box(
                                Modifier.size(10.dp).semantics {
                                    contentDescription = "Child $itemKey"
                                }
                            )
                        }
                    }
                }
            }
        }

        val parentId = rule.onNodeWithTag("parent").semanticsId()
        val getSourceNodeIdMethod =
            Class.forName("android.view.accessibility.AccessibilityRecord")
                .getDeclaredMethod("getSourceNodeId")
                .apply { isAccessible = true }
        fun subtreeSourceIds(): List<Int> =
            dispatchedAccessibilityEvents
                .filter {
                    it.eventType == TYPE_WINDOW_CONTENT_CHANGED &&
                        (it.contentChangeTypes and
                            AccessibilityEvent.CONTENT_CHANGE_TYPE_SUBTREE) != 0
                }
                .map { ((getSourceNodeIdMethod.invoke(it) as Long) shr 32).toInt() }

        // Structure changes require two boundsUpdatesEventLoop passes under manual clock
        // (b/272068594): pass 1 runs the frame and drains Handler's semanticsChangeChecker (which
        // enqueues the structural parent into boundsUpdateChannel), and pass 2 advances past
        // delay(100ms) so updateBounds() dispatches the parent's CONTENT_CHANGE_TYPE_SUBTREE event.
        fun flushStructureChangeEvents() {
            repeat(2) {
                rule.mainClock.advanceTimeBy(accessibilityEventLoopIntervalMs)
                rule.waitForIdle()
            }
        }

        // Seed initial previousSemanticsNodes ({A}) before testing structural deltas.
        flushStructureChangeEvents()
        rule.runOnIdle { dispatchedAccessibilityEvents.clear() }

        // 1. Child addition: {A} -> {A, B}
        rule.runOnIdle { childKeys = listOf("A", "B") }
        flushStructureChangeEvents()
        rule.runOnIdle {
            assertThat(subtreeSourceIds()).contains(parentId)
            dispatchedAccessibilityEvents.clear()
        }

        // 2. Same-count child replacement: {A, B} -> {C, B}
        rule.runOnIdle { childKeys = listOf("C", "B") }
        flushStructureChangeEvents()
        rule.runOnIdle {
            assertThat(subtreeSourceIds()).contains(parentId)
            dispatchedAccessibilityEvents.clear()
        }

        // 3. Unchanged parent children {C, B}, nested grandchild removed inside B
        val childBId = rule.onNodeWithTag("child_B").semanticsId()
        rule.runOnIdle { showGrandchildInB = false }
        flushStructureChangeEvents()
        rule.runOnIdle {
            assertThat(subtreeSourceIds()).contains(childBId)
            assertThat(subtreeSourceIds()).doesNotContain(parentId)
            dispatchedAccessibilityEvents.clear()
        }

        // 4. Child deletion: {C, B} -> {C}
        rule.runOnIdle { childKeys = listOf("C") }
        flushStructureChangeEvents()
        rule.runOnIdle { assertThat(subtreeSourceIds()).contains(parentId) }
    }

    @Test
    fun scroll_whenFocusedNodeStaysVisible_doesNotDispatchFocusEvents() {
        val scrollState = ScrollState(0)
        val focusRequester = FocusRequester()
        rule.setContentWithAccessibilityEnabled {
            Column(Modifier.size(100.dp).verticalScroll(scrollState)) {
                Box(Modifier.size(50.dp).focusRequester(focusRequester).focusable())
                Box(Modifier.size(200.dp))
            }
        }

        rule.runOnIdle { focusRequester.requestFocus() }
        rule.mainClock.advanceTimeBy(accessibilityEventLoopIntervalMs)
        rule.runOnIdle {
            assertThat(dispatchedAccessibilityEvents.map { it.eventType })
                .contains(AccessibilityEvent.TYPE_VIEW_FOCUSED)
            dispatchedAccessibilityEvents.clear()
        }

        // Scroll while the focused node remains (partially) visible.
        rule.runOnIdle { scrollState.dispatchRawDelta(50f) }
        rule.mainClock.advanceTimeBy(accessibilityEventLoopIntervalMs)

        rule.runOnIdle {
            val eventTypes = dispatchedAccessibilityEvents.map { it.eventType }
            assertThat(eventTypes).contains(AccessibilityEvent.TYPE_VIEW_SCROLLED)
            assertThat(eventTypes).doesNotContain(AccessibilityEvent.TYPE_VIEW_FOCUSED)
            assertThat(eventTypes)
                .doesNotContain(AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUSED)
        }
    }

    @Test
    fun scroll_whenAccessibilityFocusIsNotOnFocusedNode_doesNotDispatchFocusEvents() {
        // Regression test for b/575338844: input focus stays on a node outside the scrolling
        // container while TalkBack moves its own focus through the container's items. The bug
        // only reproduced in keyboard (non-touch) mode.
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.setInTouchMode(false)
        try {
            val scrollState = ScrollState(0)
            val focusRequester = FocusRequester()
            lateinit var inputModeManager: InputModeManager
            rule.setContentWithAccessibilityEnabled {
                inputModeManager = LocalInputModeManager.current
                Column {
                    Box(Modifier.size(50.dp).focusRequester(focusRequester).focusable())
                    Column(Modifier.size(100.dp).verticalScroll(scrollState)) {
                        Box(Modifier.size(50.dp).testTag("item1").semantics {})
                        Box(Modifier.size(200.dp))
                    }
                }
            }

            rule.runOnIdle { inputModeManager.requestInputMode(InputMode.Keyboard) }
            val isInTouchMode = rule.runOnIdle { androidComposeView.isInTouchMode }
            assumeTrue("Device must support non-touch mode", !isInTouchMode)

            rule.runOnIdle { focusRequester.requestFocus() }
            rule.mainClock.advanceTimeBy(accessibilityEventLoopIntervalMs)

            val item1Id = rule.onNodeWithTag("item1").semanticsId()
            rule.runOnIdle {
                androidComposeView.composeAccessibilityDelegate
                    .getAccessibilityNodeProvider(androidComposeView)
                    .performAction(
                        item1Id,
                        AccessibilityNodeInfoCompat.ACTION_ACCESSIBILITY_FOCUS,
                        null,
                    )
                dispatchedAccessibilityEvents.clear()
            }

            rule.runOnIdle { scrollState.dispatchRawDelta(50f) }
            rule.mainClock.advanceTimeBy(accessibilityEventLoopIntervalMs)

            rule.runOnIdle {
                val eventTypes = dispatchedAccessibilityEvents.map { it.eventType }
                assertThat(eventTypes).contains(AccessibilityEvent.TYPE_VIEW_SCROLLED)
                assertThat(eventTypes).doesNotContain(AccessibilityEvent.TYPE_VIEW_FOCUSED)
                assertThat(eventTypes)
                    .doesNotContain(AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUSED)
            }
        } finally {
            instrumentation.setInTouchMode(true)
        }
    }

    @Test
    fun focus_whenNodeIsOffScreen_dispatchesTypeViewFocusedOnceItScrollsIntoView() {
        // Regression test for b/447669491: the node is fully clipped by its scroll container when
        // it gains focus, so it is not part of the accessibility tree and no Focused property
        // change can be observed for it.
        val scrollState = ScrollState(0)
        val focusRequester = FocusRequester()
        rule.setContentWithAccessibilityEnabled {
            Column(Modifier.size(100.dp).verticalScroll(scrollState)) {
                Box(Modifier.size(150.dp))
                Box(Modifier.size(50.dp).testTag("item").focusRequester(focusRequester).focusable())
            }
        }
        val itemId = rule.onNodeWithTag("item").semanticsId()

        // Pause the clock so the bringIntoView scroll triggered by the focus gain does not run yet.
        rule.mainClock.autoAdvance = false
        rule.runOnIdle { focusRequester.requestFocus() }
        rule.runOnIdle {
            val nodeInfo = androidComposeView.createAccessibilityNodeInfoIfPossible(itemId)
            assertThat(nodeInfo?.isVisibleToUser ?: false).isFalse()
            assertThat(dispatchedAccessibilityEvents.map { it.eventType })
                .doesNotContain(AccessibilityEvent.TYPE_VIEW_FOCUSED)
        }

        // Let the scroll bring the node into the viewport.
        rule.mainClock.autoAdvance = true
        rule.runOnIdle { assertThat(scrollState.value).isGreaterThan(0) }
        rule.mainClock.advanceTimeBy(accessibilityEventLoopIntervalMs)

        rule.runOnIdle {
            assertThat(androidComposeView.createAccessibilityNodeInfo(itemId).isVisibleToUser)
                .isTrue()
            val eventTypes = dispatchedAccessibilityEvents.map { it.eventType }
            assertThat(eventTypes).contains(AccessibilityEvent.TYPE_VIEW_FOCUSED)
            assertThat(eventTypes)
                .doesNotContain(AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUSED)
        }
    }

    @OptIn(ExperimentalComposeUiApi::class)
    @Test
    fun focus_whenNodeIsOffScreenAndFlagDisabled_doesNotDispatchTypeViewFocused() {
        val originalFlag = AndroidComposeUiFlags.isScrollAccessibilityFocusEventEnabled
        AndroidComposeUiFlags.isScrollAccessibilityFocusEventEnabled = false
        try {
            val scrollState = ScrollState(0)
            val focusRequester = FocusRequester()
            rule.setContentWithAccessibilityEnabled {
                Column(Modifier.size(100.dp).verticalScroll(scrollState)) {
                    Box(Modifier.size(150.dp))
                    Box(Modifier.size(50.dp).focusRequester(focusRequester).focusable())
                }
            }

            rule.runOnIdle { focusRequester.requestFocus() }
            rule.runOnIdle { assertThat(scrollState.value).isGreaterThan(0) }
            rule.mainClock.advanceTimeBy(accessibilityEventLoopIntervalMs)

            rule.runOnIdle {
                assertThat(dispatchedAccessibilityEvents.map { it.eventType })
                    .doesNotContain(AccessibilityEvent.TYPE_VIEW_FOCUSED)
            }
        } finally {
            AndroidComposeUiFlags.isScrollAccessibilityFocusEventEnabled = originalFlag
        }
    }

    @Test
    fun scroll_whenFocusedNodeReentersViewport_doesNotDispatchTypeViewFocusedAgain() {
        val scrollState = ScrollState(0)
        val focusRequester = FocusRequester()
        rule.setContentWithAccessibilityEnabled {
            Column(Modifier.size(100.dp).verticalScroll(scrollState)) {
                Box(Modifier.size(50.dp).testTag("item").focusRequester(focusRequester).focusable())
                Box(Modifier.size(300.dp))
            }
        }
        val itemId = rule.onNodeWithTag("item").semanticsId()

        rule.runOnIdle { focusRequester.requestFocus() }
        rule.mainClock.advanceTimeBy(accessibilityEventLoopIntervalMs)
        rule.runOnIdle {
            assertThat(dispatchedAccessibilityEvents.map { it.eventType })
                .contains(AccessibilityEvent.TYPE_VIEW_FOCUSED)
        }

        // Scroll the focused node completely out of the viewport, so it leaves the tree...
        val scrollDeltaPx = with(rule.density) { 60.dp.toPx() }
        rule.runOnIdle { scrollState.dispatchRawDelta(scrollDeltaPx) }
        rule.mainClock.advanceTimeBy(accessibilityEventLoopIntervalMs)
        rule.runOnIdle {
            val nodeInfo = androidComposeView.createAccessibilityNodeInfoIfPossible(itemId)
            assertThat(nodeInfo?.isVisibleToUser ?: false).isFalse()
            dispatchedAccessibilityEvents.clear()
        }

        // ...and back into it while it still holds input focus.
        rule.runOnIdle { scrollState.dispatchRawDelta(-scrollDeltaPx) }
        rule.mainClock.advanceTimeBy(accessibilityEventLoopIntervalMs)

        rule.runOnIdle {
            assertThat(androidComposeView.createAccessibilityNodeInfo(itemId).isVisibleToUser)
                .isTrue()
            val eventTypes = dispatchedAccessibilityEvents.map { it.eventType }
            assertThat(eventTypes).contains(AccessibilityEvent.TYPE_VIEW_SCROLLED)
            assertThat(eventTypes).doesNotContain(AccessibilityEvent.TYPE_VIEW_FOCUSED)
            assertThat(eventTypes)
                .doesNotContain(AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUSED)
        }
    }

    @Test
    fun textSubstitution_whenShowing_updatesAccessibilityNodeInfoTextAndRestoresOnHideOrClear() {
        rule.setContentWithAccessibilityEnabled {
            BasicText(text = "Bonjour", modifier = Modifier.testTag(tag))
        }
        val virtualViewId = rule.onNodeWithTag(tag).semanticsId()

        val initialInfo = rule.runOnIdle {
            androidComposeView.createAccessibilityNodeInfo(virtualViewId)
        }
        assertThat(initialInfo.text.toString()).isEqualTo("Bonjour")

        // Set substitution without showing it yet: node text should remain original.
        val semanticsNode = rule.onNodeWithTag(tag).fetchSemanticsNode()
        rule.runOnIdle {
            semanticsNode.config[SemanticsActions.SetTextSubstitution]
                .action
                ?.invoke(AnnotatedString("Hello"))
        }
        val hiddenSubstitutionInfo = rule.runOnIdle {
            androidComposeView.createAccessibilityNodeInfo(virtualViewId)
        }
        assertThat(hiddenSubstitutionInfo.text.toString()).isEqualTo("Bonjour")

        // Show substitution: node text should reflect substituted text.
        rule.runOnIdle {
            semanticsNode.config[SemanticsActions.ShowTextSubstitution].action?.invoke(true)
        }
        val showingSubstitutionInfo = rule.runOnIdle {
            androidComposeView.createAccessibilityNodeInfo(virtualViewId)
        }
        assertThat(showingSubstitutionInfo.text.toString()).isEqualTo("Hello")

        // Hide substitution: node text should revert to original text.
        rule.runOnIdle {
            semanticsNode.config[SemanticsActions.ShowTextSubstitution].action?.invoke(false)
        }
        val afterHideInfo = rule.runOnIdle {
            androidComposeView.createAccessibilityNodeInfo(virtualViewId)
        }
        assertThat(afterHideInfo.text.toString()).isEqualTo("Bonjour")

        // Re-show and then clear substitution: node text should revert to original text.
        rule.runOnIdle {
            val _ = semanticsNode.config[SemanticsActions.ShowTextSubstitution].action?.invoke(true)
            semanticsNode.config[SemanticsActions.ClearTextSubstitution].action?.invoke()
        }
        val afterClearInfo = rule.runOnIdle {
            androidComposeView.createAccessibilityNodeInfo(virtualViewId)
        }
        assertThat(afterClearInfo.text.toString()).isEqualTo("Bonjour")
    }

    @Test
    fun textSubstitution_sendsContentChangeTypeTextEvent() {
        rule.mainClock.autoAdvance = false
        rule.setContentWithAccessibilityEnabled {
            BasicText(text = "Bonjour", modifier = Modifier.size(100.dp).testTag(tag))
        }
        val virtualViewId = rule.onNodeWithTag(tag).semanticsId()
        val semanticsNode = rule.onNodeWithTag(tag).fetchSemanticsNode()

        // Act 1: Set text substitution alone (before showing) should dispatch no event.
        rule.runOnIdle {
            semanticsNode.config[SemanticsActions.SetTextSubstitution]
                .action
                ?.invoke(AnnotatedString("Hello"))
        }
        rule.mainClock.advanceTimeBy(accessibilityEventLoopIntervalMs)

        // Assert 1: No event is dispatched while IsShowingTextSubstitution is false.
        rule.runOnIdle { assertThat(dispatchedAccessibilityEvents).isEmpty() }

        // Act 2: Show text substitution.
        rule.runOnIdle {
            semanticsNode.config[SemanticsActions.ShowTextSubstitution].action?.invoke(true)
        }
        rule.mainClock.advanceTimeBy(accessibilityEventLoopIntervalMs)

        // Assert 2: Only CONTENT_CHANGE_TYPE_TEXT is dispatched for this virtualViewId.
        rule.runOnIdle {
            assertThat(dispatchedAccessibilityEvents)
                .comparingElementsUsing(AccessibilityEventComparator)
                .containsExactly(
                    AccessibilityEvent().apply {
                        eventType = TYPE_WINDOW_CONTENT_CHANGED
                        contentChangeTypes = CONTENT_CHANGE_TYPE_TEXT
                        setSource(androidComposeView, virtualViewId)
                    }
                )
            dispatchedAccessibilityEvents.clear()
        }

        // Act 3: Hide text substitution.
        rule.runOnIdle {
            semanticsNode.config[SemanticsActions.ShowTextSubstitution].action?.invoke(false)
        }
        rule.mainClock.advanceTimeBy(accessibilityEventLoopIntervalMs)

        // Assert 3: Only CONTENT_CHANGE_TYPE_TEXT is dispatched when hiding substitution.
        rule.runOnIdle {
            assertThat(dispatchedAccessibilityEvents)
                .comparingElementsUsing(AccessibilityEventComparator)
                .containsExactly(
                    AccessibilityEvent().apply {
                        eventType = TYPE_WINDOW_CONTENT_CHANGED
                        contentChangeTypes = CONTENT_CHANGE_TYPE_TEXT
                        setSource(androidComposeView, virtualViewId)
                    }
                )
            dispatchedAccessibilityEvents.clear()
        }

        // Act 4: Re-show and then clear text substitution while showing.
        rule.runOnIdle {
            semanticsNode.config[SemanticsActions.ShowTextSubstitution].action?.invoke(true)
        }
        rule.mainClock.advanceTimeBy(accessibilityEventLoopIntervalMs)
        rule.runOnIdle { dispatchedAccessibilityEvents.clear() }

        rule.runOnIdle {
            semanticsNode.config[SemanticsActions.ClearTextSubstitution].action?.invoke()
        }
        rule.mainClock.advanceTimeBy(accessibilityEventLoopIntervalMs)

        // Assert 4: Only CONTENT_CHANGE_TYPE_TEXT is dispatched when clearing active substitution.
        rule.runOnIdle {
            assertThat(dispatchedAccessibilityEvents)
                .comparingElementsUsing(AccessibilityEventComparator)
                .containsExactly(
                    AccessibilityEvent().apply {
                        eventType = TYPE_WINDOW_CONTENT_CHANGED
                        contentChangeTypes = CONTENT_CHANGE_TYPE_TEXT
                        setSource(androidComposeView, virtualViewId)
                    }
                )
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = 26)
    fun textSubstitution_longerTranslatedText_characterLocationsUseSubstitutedLayout() {
        rule.setContentWithAccessibilityEnabled {
            BasicText(text = "Hi", modifier = Modifier.testTag(tag))
        }
        val virtualViewId = rule.onNodeWithTag(tag).semanticsId()
        val semanticsNode = rule.onNodeWithTag(tag).fetchSemanticsNode()
        val translatedText = "Bonjour"

        rule.runOnIdle {
            val _ =
                semanticsNode.config[SemanticsActions.SetTextSubstitution]
                    .action
                    ?.invoke(AnnotatedString(translatedText))
            semanticsNode.config[SemanticsActions.ShowTextSubstitution].action?.invoke(true)
        }

        val info = rule.runOnIdle { androidComposeView.createAccessibilityNodeInfo(virtualViewId) }
        val args =
            Bundle().apply {
                putInt(EXTRA_DATA_TEXT_CHARACTER_LOCATION_ARG_START_INDEX, 0)
                putInt(EXTRA_DATA_TEXT_CHARACTER_LOCATION_ARG_LENGTH, translatedText.length)
            }

        rule.runOnIdle {
            androidComposeView.composeAccessibilityDelegate
                .getAccessibilityNodeProvider(androidComposeView)
                .addExtraDataToAccessibilityNodeInfo(
                    virtualViewId,
                    info,
                    EXTRA_DATA_TEXT_CHARACTER_LOCATION_KEY,
                    args,
                )
        }

        rule.runOnIdle {
            @Suppress("DEPRECATION")
            val locations = info.extras.getParcelableArray(EXTRA_DATA_TEXT_CHARACTER_LOCATION_KEY)
            assertThat(locations).isNotNull()
            assertThat(locations!!.size).isEqualTo(translatedText.length)
            for (i in translatedText.indices) {
                assertThat(locations[i] as? RectF).isNotNull()
            }
        }
    }

    private val View.composeAccessibilityDelegate: AndroidComposeViewAccessibilityDelegateCompat
        get() =
            ViewCompat.getAccessibilityDelegate(this)
                as AndroidComposeViewAccessibilityDelegateCompat

    // TODO(b/304359126): Move this to AccessibilityEventCompat and use it wherever we use obtain().
    private fun AccessibilityEvent(): AccessibilityEvent =
        if (SDK_INT >= R) {
                android.view.accessibility.AccessibilityEvent()
            } else {
                @Suppress("DEPRECATION") AccessibilityEvent.obtain()
            }
            .apply {
                packageName = "androidx.compose.ui.tests"
                className = "android.view.View"
                isEnabled = true
            }
}
