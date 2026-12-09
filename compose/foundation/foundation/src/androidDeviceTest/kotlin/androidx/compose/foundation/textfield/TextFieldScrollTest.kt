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

@file:Suppress("DEPRECATION") // b/552879150

package androidx.compose.foundation.textfield

import android.os.Build
import androidx.compose.foundation.ComposeFoundationFlags
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.OverscrollEffect
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.CoreTextField
import androidx.compose.foundation.text.DefaultMinLines
import androidx.compose.foundation.text.FocusedWindowTest
import androidx.compose.foundation.text.Handle
import androidx.compose.foundation.text.TextFieldScrollerPosition
import androidx.compose.foundation.text.TextLayoutResultProxy
import androidx.compose.foundation.text.input.internal.HeightForSingleLineFieldProvider
import androidx.compose.foundation.text.selection.isSelectionHandle
import androidx.compose.foundation.text.textFieldScroll
import androidx.compose.foundation.text.textFieldScrollable
import androidx.compose.foundation.text.textFieldSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.testutils.assertPixels
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.layout.IntrinsicMeasurable
import androidx.compose.ui.layout.IntrinsicMeasureScope
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.Ref
import androidx.compose.ui.platform.InspectableValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.isDebugInspectorInfoEnabled
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeOptions
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import androidx.test.filters.MediumTest
import androidx.test.filters.SdkSuppress
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * These tests are for testing the text field scrolling modifiers [Modifier.textFieldScroll] and
 * [Modifier.textFieldScrollable] working together. The tests are structured in a way that
 * - two modifiers are applied to the text which exposes its [TextLayoutResult]
 * - swipe gesture applied
 * - [TextFieldScrollerPosition] state is checked to see if scrolling happened Previously we were
 *   able to test using CoreTextField. But with the decoration box change these two modifiers are
 *   already applied to the CoreTextField internally. Therefore we have no access to the
 *   [TextFieldScrollerPosition] object anymore. As such, CoreTextField was replaced with
 *   [BasicText] which is equivalent for testing these modifiers
 */
@MediumTest
@RunWith(AndroidJUnit4::class)
class TextFieldScrollTest : FocusedWindowTest {

    private val TextfieldTag = "textField"

    private val longText =
        "Lorem ipsum dolor sit amet, consectetur adipiscing elit, sed do " +
            "eiusmod tempor incididunt ut labore et dolore magna aliqua. Ut enim ad minim veniam," +
            " quis nostrud exercitation ullamco laboris nisi ut aliquip ex ea commodo consequat. " +
            "Duis aute irure dolor in reprehenderit in voluptate velit esse cillum dolore eu " +
            "fugiat nulla pariatur."

    @get:Rule val rule = createComposeRule()

    @Before
    fun before() {
        isDebugInspectorInfoEnabled = true
    }

    @After
    fun after() {
        isDebugInspectorInfoEnabled = false
    }

    @Test
    fun textFieldScroll_horizontal_scrollable_withLongInput() {
        val scrollerPosition = TextFieldScrollerPosition(Orientation.Horizontal)

        rule.setupHorizontallyScrollableContent(
            scrollerPosition,
            longText,
            Modifier.size(width = 300.dp, height = 50.dp),
        )

        rule.runOnIdle {
            assertThat(scrollerPosition.maximum).isLessThan(Float.POSITIVE_INFINITY)
            assertThat(scrollerPosition.maximum).isGreaterThan(0f)
        }
    }

    @Test
    fun textFieldScroll_vertical_scrollable_withLongInput() {
        val scrollerPosition = TextFieldScrollerPosition()

        rule.setupVerticallyScrollableContent(
            scrollerPosition = scrollerPosition,
            text = longText,
            modifier = Modifier.size(width = 300.dp, height = 50.dp),
        )

        rule.runOnIdle {
            assertThat(scrollerPosition.maximum).isLessThan(Float.POSITIVE_INFINITY)
            assertThat(scrollerPosition.maximum).isGreaterThan(0f)
        }
    }

    @Test
    fun textFieldScroll_vertical_scrollable_withLongInput_whenMaxLinesProvided() {
        val scrollerPosition = TextFieldScrollerPosition()

        rule.setupVerticallyScrollableContent(
            modifier = Modifier.width(100.dp),
            scrollerPosition = scrollerPosition,
            text = longText,
            maxLines = 3,
        )

        rule.runOnIdle {
            assertThat(scrollerPosition.maximum).isLessThan(Float.POSITIVE_INFINITY)
            assertThat(scrollerPosition.maximum).isGreaterThan(0f)
        }
    }

    @Test
    fun textFieldScroll_horizontal_notScrollable_withShortInput() {
        val scrollerPosition = TextFieldScrollerPosition(Orientation.Horizontal)

        rule.setupHorizontallyScrollableContent(
            scrollerPosition = scrollerPosition,
            text = "text",
            modifier = Modifier.size(width = 300.dp, height = 50.dp),
        )

        rule.runOnIdle { assertThat(scrollerPosition.maximum).isEqualTo(0f) }
    }

    @Test
    fun textFieldScroll_vertical_notScrollable_withShortInput() {
        val scrollerPosition = TextFieldScrollerPosition()

        rule.setupVerticallyScrollableContent(
            scrollerPosition = scrollerPosition,
            text = "text",
            modifier = Modifier.size(width = 300.dp, height = 100.dp),
        )

        rule.runOnIdle { assertThat(scrollerPosition.maximum).isEqualTo(0f) }
    }

    @Test
    @LargeTest
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    fun textField_singleLine_scrolledAndClipped() {
        val parentSize = 200
        val textFieldSize = 50
        val tag = "OuterBox"

        with(rule.density) {
            rule.setTextFieldTestContent {
                Box(Modifier.size(parentSize.toDp()).background(color = Color.White).testTag(tag)) {
                    ScrollableContent(
                        modifier = Modifier.size(textFieldSize.toDp()),
                        scrollerPosition = TextFieldScrollerPosition(Orientation.Horizontal),
                        text = longText,
                        isVertical = false,
                    )
                }
            }
        }

        rule.waitForIdle()

        rule.onNodeWithTag(tag).captureToImage().assertPixels(
            expectedSize = IntSize(parentSize, parentSize)
        ) { position ->
            if (position.x > textFieldSize || position.y > textFieldSize) Color.White else null
        }
    }

    @Test
    @LargeTest
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    fun textField_multiline_scrolledAndClipped() {
        val parentSize = 200
        val textFieldSize = 50
        val tag = "OuterBox"

        with(rule.density) {
            rule.setTextFieldTestContent {
                Box(Modifier.size(parentSize.toDp()).background(color = Color.White).testTag(tag)) {
                    ScrollableContent(
                        modifier = Modifier.size(textFieldSize.toDp()),
                        scrollerPosition = TextFieldScrollerPosition(),
                        text = longText,
                        isVertical = true,
                    )
                }
            }
        }

        rule.waitForIdle()

        rule.onNodeWithTag(tag).captureToImage().assertPixels(
            expectedSize = IntSize(parentSize, parentSize)
        ) { position ->
            if (position.x > textFieldSize || position.y > textFieldSize) Color.White else null
        }
    }

    @Test
    fun textFieldScroll_horizontal_swipe_whenLongInput() {
        val scrollerPosition = TextFieldScrollerPosition(Orientation.Horizontal)

        rule.setupHorizontallyScrollableContent(
            scrollerPosition = scrollerPosition,
            text = longText,
            modifier = Modifier.size(width = 300.dp, height = 50.dp),
        )

        rule.runOnIdle { assertThat(scrollerPosition.offset).isEqualTo(0f) }

        rule.onNodeWithTag(TextfieldTag).performTouchInput { swipeLeft() }

        val firstSwipePosition = rule.runOnIdle { scrollerPosition.offset }
        assertThat(firstSwipePosition).isGreaterThan(0f)

        rule.onNodeWithTag(TextfieldTag).performTouchInput { swipeRight() }
        rule.runOnIdle { assertThat(scrollerPosition.offset).isLessThan(firstSwipePosition) }
    }

    @Test
    fun textFieldScroll_vertical_swipe_whenLongInput() {
        val scrollerPosition = TextFieldScrollerPosition()

        rule.setupVerticallyScrollableContent(
            scrollerPosition = scrollerPosition,
            text = longText,
            modifier = Modifier.size(width = 300.dp, height = 50.dp),
        )

        rule.runOnIdle { assertThat(scrollerPosition.offset).isEqualTo(0f) }

        rule.onNodeWithTag(TextfieldTag).performTouchInput { swipeUp() }

        val firstSwipePosition = rule.runOnIdle { scrollerPosition.offset }
        assertThat(firstSwipePosition).isGreaterThan(0f)

        rule.onNodeWithTag(TextfieldTag).performTouchInput { swipeDown() }
        rule.runOnIdle { assertThat(scrollerPosition.offset).isLessThan(firstSwipePosition) }
    }

    @Test
    fun textFieldScroll_restoresScrollerPosition() {
        val restorationTester = StateRestorationTester(rule)
        var scrollerPosition: TextFieldScrollerPosition? = null

        restorationTester.setContent {
            scrollerPosition =
                rememberSaveable(saver = TextFieldScrollerPosition.Saver) {
                    TextFieldScrollerPosition(Orientation.Horizontal)
                }
            ScrollableContent(
                modifier = Modifier.size(width = 300.dp, height = 50.dp),
                scrollerPosition = scrollerPosition!!,
                text = longText,
                isVertical = false,
            )
        }

        rule.onNodeWithTag(TextfieldTag).performTouchInput { swipeLeft() }

        val swipePosition = rule.runOnIdle { scrollerPosition!!.offset }
        assertThat(swipePosition).isGreaterThan(0f)

        rule.runOnIdle {
            scrollerPosition = TextFieldScrollerPosition()
            assertThat(scrollerPosition!!.offset).isEqualTo(0f)
        }

        restorationTester.emulateSavedInstanceStateRestore()

        rule.runOnIdle { assertThat(scrollerPosition!!.offset).isEqualTo(swipePosition) }
    }

    @Test
    fun textFieldScroll_restoresWithDifferentOrientation_verticalToHorizontal_doesNotCrash() {
        val restorationTester = StateRestorationTester(rule)
        var singleLine = false

        restorationTester.setContent {
            BasicTextField(
                value = longText,
                onValueChange = {},
                singleLine = singleLine,
                modifier = Modifier.size(width = 300.dp, height = 50.dp).testTag(TextfieldTag),
            )
        }

        rule.onNodeWithTag(TextfieldTag).performTouchInput { swipeUp() }
        rule.waitForIdle()

        singleLine = true
        restorationTester.emulateSavedInstanceStateRestore()

        rule.onNodeWithTag(TextfieldTag).assertIsDisplayed()
        rule.onNodeWithTag(TextfieldTag).performTouchInput { swipeLeft() }
        rule.waitForIdle()

        // Restoring again with matching orientation should continue working cleanly.
        restorationTester.emulateSavedInstanceStateRestore()
        rule.onNodeWithTag(TextfieldTag).assertIsDisplayed()
    }

    @Test
    fun textFieldScroll_restoresWithDifferentOrientation_horizontalToVertical_doesNotCrash() {
        val restorationTester = StateRestorationTester(rule)
        var singleLine = true

        restorationTester.setContent {
            BasicTextField(
                value = longText,
                onValueChange = {},
                singleLine = singleLine,
                modifier = Modifier.size(width = 300.dp, height = 50.dp).testTag(TextfieldTag),
            )
        }

        rule.onNodeWithTag(TextfieldTag).performTouchInput { swipeLeft() }
        rule.waitForIdle()

        singleLine = false
        restorationTester.emulateSavedInstanceStateRestore()

        rule.onNodeWithTag(TextfieldTag).assertIsDisplayed()
        rule.onNodeWithTag(TextfieldTag).performTouchInput { swipeUp() }
        rule.waitForIdle()

        // Restoring again with matching orientation should continue working cleanly.
        restorationTester.emulateSavedInstanceStateRestore()
        rule.onNodeWithTag(TextfieldTag).assertIsDisplayed()
    }

    @Test
    fun textFieldScroll_restoresInLoopWithChangedItems_doesNotCrash() {
        val restorationTester = StateRestorationTester(rule)
        var singleLineFlags = listOf(false, true)

        restorationTester.setContent {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                singleLineFlags.forEachIndexed { index, isSingleLine ->
                    BasicTextField(
                        value = longText,
                        onValueChange = {},
                        singleLine = isSingleLine,
                        modifier =
                            Modifier.size(width = 300.dp, height = 50.dp)
                                .testTag("$TextfieldTag-$index"),
                    )
                }
            }
        }

        rule.waitForIdle()

        // Remove the multiline field before restore so the single-line field consumes the first
        // saved entry (which was saved with Orientation.Vertical).
        singleLineFlags = listOf(true)
        restorationTester.emulateSavedInstanceStateRestore()

        rule.onNodeWithTag("$TextfieldTag-0").assertIsDisplayed()
    }

    @Test
    fun coreTextField_explicitTextScrollerPositionWithMismatchingOrientation_throws() {
        var thrown: IllegalArgumentException? = null
        try {
            rule.setTextFieldTestContent {
                CoreTextField(
                    value = TextFieldValue(longText),
                    onValueChange = {},
                    softWrap = false,
                    maxLines = 1,
                    imeOptions = ImeOptions(singleLine = true),
                    textScrollerPosition = TextFieldScrollerPosition(Orientation.Vertical),
                )
            }
        } catch (e: IllegalArgumentException) {
            thrown = e
        }
        assertThat(thrown).isNotNull()
        assertThat(thrown)
            .hasMessageThat()
            .contains("Mismatching scroller orientation; single-line, non-wrap text fields")
    }

    @OptIn(ExperimentalFoundationApi::class)
    @Test
    fun textFieldScroll_restoresWithDifferentOrientation_flagDisabled_throws() {
        val originalFlag = ComposeFoundationFlags.isTextFieldScrollerOrientationRestoreFixEnabled
        ComposeFoundationFlags.isTextFieldScrollerOrientationRestoreFixEnabled = false
        try {
            val restorationTester = StateRestorationTester(rule)
            var singleLine = false

            restorationTester.setContent {
                BasicTextField(
                    value = longText,
                    onValueChange = {},
                    singleLine = singleLine,
                    modifier = Modifier.size(width = 300.dp, height = 50.dp).testTag(TextfieldTag),
                )
            }

            rule.waitForIdle()

            singleLine = true
            var thrown: IllegalArgumentException? = null
            try {
                restorationTester.emulateSavedInstanceStateRestore()
            } catch (e: IllegalArgumentException) {
                thrown = e
            }
            assertThat(thrown).isNotNull()
            assertThat(thrown)
                .hasMessageThat()
                .contains("Mismatching scroller orientation; single-line, non-wrap text fields")
        } finally {
            ComposeFoundationFlags.isTextFieldScrollerOrientationRestoreFixEnabled = originalFlag
        }
    }

    @Test
    fun textFieldScrollable_testInspectorValue() {
        val position = TextFieldScrollerPosition(Orientation.Vertical, 10f)
        val interactionSource = MutableInteractionSource()
        rule.setTextFieldTestContent {
            val modifier =
                Modifier.textFieldScrollable(
                    scrollerPosition = position,
                    interactionSource = interactionSource,
                    overscrollEffect = null,
                ) as InspectableValue
            assertThat(modifier.nameFallback).isEqualTo("textFieldScrollable")
            assertThat(modifier.valueOverride).isNull()
            assertThat(modifier.inspectableElements.map { it.name }.asIterable())
                .containsExactly("scrollerPosition", "interactionSource", "enabled")
        }
    }

    @Test
    fun textFieldScroll_testNestedScrolling() = runBlocking {
        val size = 300.dp
        val text =
            """
            First Line
            Second Line
            Third Line
            Fourth Line
            """
                .trimIndent()

        val textFieldScrollPosition = TextFieldScrollerPosition()
        val scrollerPosition = ScrollState(0)
        var touchSlop = 0f
        val height = 60.dp

        rule.setTextFieldTestContent {
            touchSlop = LocalViewConfiguration.current.touchSlop
            Column(Modifier.size(size).verticalScroll(scrollerPosition)) {
                ScrollableContent(
                    modifier = Modifier.size(size, height),
                    scrollerPosition = textFieldScrollPosition,
                    text = text,
                    isVertical = true,
                )
                Box(Modifier.size(size))
                Box(Modifier.size(size))
            }
        }

        assertThat(textFieldScrollPosition.offset).isEqualTo(0f)
        assertThat(textFieldScrollPosition.maximum).isGreaterThan(0f)
        assertThat(scrollerPosition.value).isEqualTo(0)

        with(rule.density) {
            val x = 10.dp.toPx()
            val desiredY = textFieldScrollPosition.maximum + 10.dp.roundToPx()
            val nearEdge = (height - 1.dp)
            // not to exceed size
            val slopStartY = minOf(desiredY + touchSlop, nearEdge.toPx())
            val slopStart = Offset(x, slopStartY)
            val end = Offset(x, 0f)
            rule.onNodeWithTag(TextfieldTag).performTouchInput { swipe(slopStart, end) }
        }

        assertThat(textFieldScrollPosition.offset).isGreaterThan(0f)
        assertThat(textFieldScrollPosition.offset)
            .isWithin(0.5f)
            .of(textFieldScrollPosition.maximum)
        assertThat(scrollerPosition.value).isGreaterThan(0)
    }

    @Test
    fun textFieldScroll_horizontal_withNarrowerChild_measureWithOriginalConstraints() {
        val scrollerPosition = TextFieldScrollerPosition(Orientation.Horizontal)
        val text = "text"
        var measuredConstraints: Constraints? = null
        val width = 500
        val height = 100

        rule.setTextFieldTestContent {
            val textLayoutResultRef: Ref<TextLayoutResultProxy?> = remember { Ref() }
            val density = LocalDensity.current

            val widthDp = with(density) { width.toDp() }
            val heightDp = with(density) { height.toDp() }

            Layout(
                content = {},
                modifier =
                    Modifier.size(widthDp, heightDp).textFieldScroll(
                        remember { scrollerPosition },
                        TextFieldValue(text),
                        VisualTransformation.None,
                        null,
                    ) {
                        textLayoutResultRef.value
                    },
                measurePolicy =
                    object : MeasurePolicy {
                        override fun MeasureScope.measure(
                            measurables: List<Measurable>,
                            constraints: Constraints,
                        ): MeasureResult {
                            measuredConstraints = constraints
                            return layout(width / 2, height) {}
                        }

                        override fun IntrinsicMeasureScope.maxIntrinsicWidth(
                            measurables: List<IntrinsicMeasurable>,
                            height: Int,
                        ): Int {
                            return width / 2
                        }
                    },
            )
        }

        rule.runOnIdle {
            assertThat(measuredConstraints).isEqualTo(Constraints.fixed(width, height))
        }
    }

    @Test
    fun textFieldScroll_horizontal_withWiderChild_measureWithInfinityWidthConstraints() {
        val scrollerPosition = TextFieldScrollerPosition(Orientation.Horizontal)
        val text = "text"
        var measuredConstraints: Constraints? = null
        val width = 500
        val height = 100

        rule.setTextFieldTestContent {
            val textLayoutResultRef: Ref<TextLayoutResultProxy?> = remember { Ref() }
            val density = LocalDensity.current

            val widthDp = with(density) { width.toDp() }
            val heightDp = with(density) { height.toDp() }

            Layout(
                content = {},
                modifier =
                    Modifier.size(widthDp, heightDp).textFieldScroll(
                        remember { scrollerPosition },
                        TextFieldValue(text),
                        VisualTransformation.None,
                        null,
                    ) {
                        textLayoutResultRef.value
                    },
                measurePolicy =
                    object : MeasurePolicy {
                        override fun MeasureScope.measure(
                            measurables: List<Measurable>,
                            constraints: Constraints,
                        ): MeasureResult {
                            measuredConstraints = constraints
                            return layout(width * 2, height) {}
                        }

                        override fun IntrinsicMeasureScope.maxIntrinsicWidth(
                            measurables: List<IntrinsicMeasurable>,
                            height: Int,
                        ): Int {
                            return width * 2
                        }
                    },
            )
        }

        rule.runOnIdle {
            assertThat(measuredConstraints)
                .isEqualTo(
                    Constraints(
                        minWidth = width,
                        maxWidth = Constraints.Infinity,
                        minHeight = height,
                        maxHeight = height,
                    )
                )
        }
    }

    @Test
    fun textField_cursorHandle_hidden_whenScrolledOutOfView() {
        val size = 200
        val tag = "Text"

        with(rule.density) {
            rule.setTextFieldTestContent {
                BasicTextField(
                    value = longText,
                    onValueChange = {},
                    modifier = Modifier.padding(size.toDp()).size(size.toDp()).testTag(tag),
                )
            }
        }

        // Click to focus and show handle.
        rule.onNodeWithTag(tag).performClick()

        rule.onNode(isSelectionHandle(Handle.Cursor)).assertIsDisplayed()

        // prevent double click behavior
        rule.mainClock.advanceTimeBy(1000)

        // Scroll up by twice the height to move the cursor out of the visible area.
        rule.onNodeWithTag(tag).performTouchInput {
            down(center)
            moveBy(Offset(x = 0f, y = -size * 2f))
        }

        // Check that cursor is hidden.
        rule.onAllNodes(isSelectionHandle()).assertCountEquals(0)

        // Scroll back and make sure the handles are shown again.
        rule.onNodeWithTag(tag).performTouchInput { moveBy(Offset(x = 0f, y = size * 2f)) }

        rule.onNode(isSelectionHandle(Handle.Cursor)).assertIsDisplayed()
    }

    @Test
    fun textField_selectionHandles_hidden_whenScrolledOutOfView() {
        val size = 200
        val tag = "Text"

        with(rule.density) {
            rule.setTextFieldTestContent {
                BasicTextField(
                    value = longText,
                    onValueChange = {},
                    modifier =
                        Modifier.border(0.dp, Color.Gray)
                            .padding(size.toDp())
                            .border(0.dp, Color.Black)
                            .size(size.toDp())
                            .testTag(tag),
                )
            }
        }

        // Select something to ensure both handles are visible.
        rule
            .onNodeWithTag(tag)
            // TODO(b/209698586) Use performTextInputSelection once that method actually updates
            //  the text handles.
            // .performTextInputSelection(TextRange(0, 1))
            .performTouchInput { longClick() }

        // Check that both handles are displayed (if not, we can't check that they get hidden).
        rule.onNode(isSelectionHandle(Handle.SelectionStart)).assertIsDisplayed()
        rule.onNode(isSelectionHandle(Handle.SelectionEnd)).assertIsDisplayed()

        // Scroll up by twice the height to move the cursor out of the visible area.
        rule.onNodeWithTag(tag).performTouchInput {
            down(center)
            moveBy(Offset(x = 0f, y = -size * 2f))
        }

        // Check that cursor is hidden.
        rule.onAllNodes(isPopup()).assertCountEquals(0)

        // Scroll back and make sure the handles are shown again.
        rule.onNodeWithTag(tag).performTouchInput { moveBy(Offset(x = 0f, y = size * 2f)) }

        rule.onNode(isSelectionHandle(Handle.SelectionStart)).assertIsDisplayed()
        rule.onNode(isSelectionHandle(Handle.SelectionEnd)).assertIsDisplayed()
    }

    @Test
    fun textFieldScroll_horizontal_overscroll() {
        val scrollerPosition = TextFieldScrollerPosition(Orientation.Horizontal)
        val overscrollEffect = CustomEffect()

        rule.setupHorizontallyScrollableContent(
            scrollerPosition = scrollerPosition,
            text = longText,
            modifier = Modifier.size(width = 300.dp, height = 50.dp),
            overscrollEffect = overscrollEffect,
        )

        rule.onNodeWithTag(TextfieldTag).performTouchInput { swipeRight() }
        rule.runOnIdle {
            assertThat(overscrollEffect.drawCallsCount).isGreaterThan(0)
            assertThat(overscrollEffect.applyToScrollCallCount).isGreaterThan(0)
            assertThat(overscrollEffect.applyToFlingCallCount).isGreaterThan(0)
        }
    }

    @Test
    fun textFieldScroll_vertical_overscroll() {
        val scrollerPosition = TextFieldScrollerPosition()
        val overscrollEffect = CustomEffect()

        rule.setupVerticallyScrollableContent(
            scrollerPosition = scrollerPosition,
            text = longText,
            modifier = Modifier.size(width = 300.dp, height = 50.dp),
            overscrollEffect = overscrollEffect,
        )

        rule.onNodeWithTag(TextfieldTag).performTouchInput { swipeDown() }
        rule.runOnIdle {
            assertThat(overscrollEffect.drawCallsCount).isGreaterThan(0)
            assertThat(overscrollEffect.applyToScrollCallCount).isGreaterThan(0)
            assertThat(overscrollEffect.applyToFlingCallCount).isGreaterThan(0)
        }
    }

    private fun ComposeContentTestRule.setupHorizontallyScrollableContent(
        scrollerPosition: TextFieldScrollerPosition,
        text: String,
        modifier: Modifier = Modifier,
        overscrollEffect: OverscrollEffect? = null,
    ) {
        setContent {
            ScrollableContent(
                scrollerPosition = scrollerPosition,
                overscrollEffect = overscrollEffect,
                text = text,
                isVertical = false,
                modifier = modifier,
                maxLines = 1,
            )
        }
    }

    private fun ComposeContentTestRule.setupVerticallyScrollableContent(
        scrollerPosition: TextFieldScrollerPosition,
        overscrollEffect: OverscrollEffect? = null,
        text: String,
        modifier: Modifier = Modifier,
        maxLines: Int = Int.MAX_VALUE,
    ) {
        setContent {
            ScrollableContent(
                scrollerPosition = scrollerPosition,
                overscrollEffect = overscrollEffect,
                text = text,
                isVertical = true,
                modifier = modifier,
                maxLines = maxLines,
            )
        }
    }

    @Composable
    private fun ScrollableContent(
        modifier: Modifier,
        scrollerPosition: TextFieldScrollerPosition,
        overscrollEffect: OverscrollEffect? = null,
        text: String,
        isVertical: Boolean,
        maxLines: Int = Int.MAX_VALUE,
    ) {
        val textLayoutResultRef: Ref<TextLayoutResultProxy?> = remember { Ref() }
        val resolvedMaxLines = if (isVertical) maxLines else 1

        BasicText(
            text = text,
            onTextLayout = { textLayoutResultRef.value = TextLayoutResultProxy(it) },
            softWrap = isVertical,
            modifier =
                modifier
                    .testTag(TextfieldTag)
                    .textFieldSize(
                        textStyle = TextStyle.Default,
                        singleLineHeightProvider =
                            object : HeightForSingleLineFieldProvider {
                                override val heightForSingleLineField = 0.dp
                            },
                        minLines = DefaultMinLines,
                        maxLines = resolvedMaxLines,
                        useSingleLineHeightProvider = !isVertical,
                        unboundedWidth = false,
                    )
                    .textFieldScrollable(
                        scrollerPosition = scrollerPosition,
                        overscrollEffect = overscrollEffect,
                    )
                    .textFieldScroll(
                        remember { scrollerPosition },
                        TextFieldValue(text),
                        VisualTransformation.None,
                        overscrollEffect,
                        { textLayoutResultRef.value },
                    ),
        )
    }
}

private class CustomEffect : OverscrollEffect {
    inner class OverscrollNode : Modifier.Node(), DrawModifierNode {
        override fun ContentDrawScope.draw() {
            drawCallsCount++
            drawContent()
        }
    }

    override val isInProgress = false
    override val node = OverscrollNode()
    var drawCallsCount = 0
    var applyToScrollCallCount = 0
    var applyToFlingCallCount = 0

    override fun applyToScroll(
        delta: Offset,
        source: NestedScrollSource,
        performScroll: (Offset) -> Offset,
    ): Offset {
        applyToScrollCallCount++
        return performScroll(delta)
    }

    override suspend fun applyToFling(
        velocity: Velocity,
        performFling: suspend (Velocity) -> Velocity,
    ) {
        applyToFlingCallCount++
        val _ = performFling(velocity)
    }
}
