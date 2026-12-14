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

package androidx.compose.foundation.text

import androidx.compose.foundation.ComposeFoundationFlags
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.LookaheadScope
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import com.google.common.truth.Truth.assertThat
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify

@LargeTest
@RunWith(AndroidJUnit4::class)
class CoreTextInlineContentTest {

    @get:Rule val rule = createComposeRule()

    private var previousBasicTextInlineContentOptimizationEnabled = true
    private var previousTextLookaheadOptimizationEnabled = true

    @OptIn(ExperimentalFoundationApi::class)
    @Before
    fun setUp() {
        previousBasicTextInlineContentOptimizationEnabled =
            ComposeFoundationFlags.isBasicTextInlineContentOptimizationEnabled
        previousTextLookaheadOptimizationEnabled =
            ComposeFoundationFlags.isTextLookaheadOptimizationEnabled
    }

    @OptIn(ExperimentalFoundationApi::class)
    @After
    fun tearDown() {
        ComposeFoundationFlags.isBasicTextInlineContentOptimizationEnabled =
            previousBasicTextInlineContentOptimizationEnabled
        ComposeFoundationFlags.isTextLookaheadOptimizationEnabled =
            previousTextLookaheadOptimizationEnabled
    }

    private val fontSize = 10

    private val textStyle = TextStyle(fontSize = fontSize.sp, fontFamily = TEST_FONT_FAMILY)

    @Test
    fun placeholder_changeSize_updateInlineContentSize() {
        // Callback to monitor the size changes of a composable.
        val onSizeChanged: (IntSize) -> Unit = mock()
        var size by mutableStateOf(IntSize(50, 50))

        rule.setContent {
            val inlineTextContent =
                InlineTextContent(
                    placeholder =
                        Placeholder(
                            size.width.sp,
                            size.height.sp,
                            PlaceholderVerticalAlign.AboveBaseline,
                        )
                ) {
                    Box(modifier = Modifier.fillMaxSize().onSizeChanged(onSizeChanged))
                }

            CompositionLocalProvider(LocalDensity provides Density(density = 1f, fontScale = 1f)) {
                BasicText(
                    text =
                        buildAnnotatedString {
                            append("Hello")
                            appendInlineContent("box")
                            append("World")
                        },
                    style = TextStyle(fontSize = 100.sp),
                    inlineContent = mapOf("box" to inlineTextContent),
                    maxLines = Int.MAX_VALUE,
                    onTextLayout = {},
                    overflow = TextOverflow.Clip,
                    softWrap = true,
                )
            }
        }

        rule.runOnIdle {
            // Verify that the initial size is (50, 50).
            verify(onSizeChanged).invoke(IntSize(50, 50))
            size = IntSize(100, 100)
        }
        rule.waitForIdle()
        // Verify that the size has been updated to (100, 100).
        verify(onSizeChanged).invoke(IntSize(100, 100))
    }

    @Test
    fun rtlLayout_inlineContent_placement() {
        rule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                // LTR character, supported by sample_font
                TestContent(
                    predicate = "\u0061\u0061\u0061\u0061\u0061",
                    suffix = "\u0061\u0061\u0061",
                )
            }
        }

        // Expected text layout; "a" is LTR, "b" is RTL"
        // Text[aaaaa[inline-content]aaa]
        expectInlineContentPosition(left = fontSize * 5, right = fontSize * 3)
    }

    @Test
    fun rtlTextContent_inlineContent_placement() {
        rule.setContent {
            // RTL character, supported by sample_font
            TestContent(predicate = "\u05D1\u05D1\u05D1\u05D1\u05D1", suffix = "\u05D1\u05D1\u05D1")
        }

        // Expected text layout; "a" is LTR, "b" is RTL"
        // Text[bbb[inline-content]bbbbb]
        expectInlineContentPosition(left = fontSize * 3, right = fontSize * 5)
    }

    @Test
    fun rtlTextDirection_inlineContent_placement() {
        rule.setContent {
            // LTR character, supported by sample_font
            TestContent(
                predicate = "\u0061\u0061\u0061\u0061\u0061",
                suffix = "\u0061\u0061\u0061",
                textStyle = textStyle.copy(textDirection = TextDirection.Rtl),
            )
        }

        // Expected text layout; "a" is LTR, "b" is RTL"
        // Text[aaaaa[inline-content]aaa]
        expectInlineContentPosition(left = fontSize * 5, right = fontSize * 3)
    }

    @Test
    fun bidiText_inlineContent_placement() {
        rule.setContent {
            // RTL and LTR characters, supported by sample_font
            TestContent(predicate = "\u05D1\u05D1\u05D1\u0061\u0061", suffix = "\u0061\u0061\u0061")
        }

        // Expected text layout; "a" is LTR, "b" is RTL"
        // Text[bbbaa[inline-content]aaa]
        expectInlineContentPosition(left = fontSize * 5, right = fontSize * 3)
    }

    @Test
    fun bidiText_2_inlineContent_placement() {
        rule.setContent {
            // RTL and LTR characters, supported by sample_font
            TestContent(predicate = "\u0061\u0061\u0061\u05D1\u05D1", suffix = "\u05D1\u05D1\u05D1")
        }

        // Expected text layout; "a" is LTR, "b" is RTL"
        // Text[aaabbb[inline-content]bb]
        expectInlineContentPosition(left = fontSize * 6, right = fontSize * 2)
    }

    @Test
    fun inlineContent_toggleFromEmptyToNonEmpty_rendersInlineContent() {
        val inlineTextContent =
            InlineTextContent(
                placeholder =
                    Placeholder(fontSize.sp, fontSize.sp, PlaceholderVerticalAlign.AboveBaseline)
            ) {
                Box(modifier = Modifier.fillMaxSize().testTag("box"))
            }
        var inlineContent by mutableStateOf<Map<String, InlineTextContent>>(emptyMap())

        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(density = 1f, fontScale = 1f)) {
                BasicText(
                    text =
                        buildAnnotatedString {
                            append("aaa")
                            appendInlineContent("box")
                            append("bbb")
                        },
                    modifier = Modifier.testTag("text"),
                    style = textStyle,
                    inlineContent = inlineContent,
                    maxLines = 1,
                )
            }
        }

        rule.onNodeWithTag("box", useUnmergedTree = true).assertDoesNotExist()

        inlineContent = mapOf("box" to inlineTextContent)
        rule.waitForIdle()

        expectInlineContentPosition(left = fontSize * 3, right = fontSize * 3)

        inlineContent = emptyMap()
        rule.waitForIdle()

        rule.onNodeWithTag("box", useUnmergedTree = true).assertDoesNotExist()
    }

    @OptIn(ExperimentalFoundationApi::class)
    @Test
    fun inlineContent_withFlagDisabled_placesCorrectly() {
        ComposeFoundationFlags.isBasicTextInlineContentOptimizationEnabled = false
        ComposeFoundationFlags.isTextLookaheadOptimizationEnabled = false
        rule.setContent { TestContent(predicate = "aaa", suffix = "bbb") }

        expectInlineContentPosition(left = fontSize * 3, right = fontSize * 3)
    }

    @Test
    fun inlineContent_withLinks_placesCorrectly() {
        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(density = 1f, fontScale = 1f)) {
                val inlineTextContent =
                    InlineTextContent(
                        placeholder =
                            Placeholder(
                                fontSize.sp,
                                fontSize.sp,
                                PlaceholderVerticalAlign.AboveBaseline,
                            )
                    ) {
                        Box(modifier = Modifier.fillMaxSize().testTag("box"))
                    }

                BasicText(
                    text =
                        buildAnnotatedString {
                            withLink(LinkAnnotation.Url("https://example.com")) { append("aaa") }
                            appendInlineContent("box")
                            append("bbb")
                        },
                    modifier = Modifier.testTag("text"),
                    style = textStyle,
                    inlineContent = mapOf("box" to inlineTextContent),
                    maxLines = 1,
                )
            }
        }

        expectInlineContentPosition(left = fontSize * 3, right = fontSize * 3)
    }

    @OptIn(ExperimentalFoundationApi::class)
    @Test
    fun inlineContent_ellipsizedInLookaheadThenVisibleInApproach_placesWithoutCrash() {
        // Approach only re-lays out text wider than lookahead when lookahead text optimization is
        // disabled; when enabled, TextAnnotatedStringNode reuses lookahead constraints.
        ComposeFoundationFlags.isTextLookaheadOptimizationEnabled = false
        var approachWidth by mutableStateOf(fontSize * 3)
        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(density = 1f, fontScale = 1f)) {
                val inlineTextContent =
                    InlineTextContent(
                        placeholder =
                            Placeholder(
                                fontSize.sp,
                                fontSize.sp,
                                PlaceholderVerticalAlign.AboveBaseline,
                            )
                    ) {
                        Box(modifier = Modifier.fillMaxSize().testTag("box"))
                    }

                LookaheadScope {
                    Box(
                        modifier =
                            Modifier.layout { measurable, _ ->
                                val width = if (isLookingAhead) fontSize * 3 else approachWidth
                                val placeable =
                                    measurable.measure(
                                        Constraints(maxWidth = width, maxHeight = 100)
                                    )
                                layout(placeable.width, placeable.height) { placeable.place(0, 0) }
                            }
                    ) {
                        BasicText(
                            text =
                                buildAnnotatedString {
                                    append("aaaa")
                                    appendInlineContent("box")
                                    append("bb")
                                },
                            modifier = Modifier.testTag("text"),
                            style = textStyle,
                            inlineContent = mapOf("box" to inlineTextContent),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }

        rule.waitForIdle()
        approachWidth = fontSize * 10
        rule.waitForIdle()

        expectInlineContentPosition(left = fontSize * 4, right = fontSize * 2)
    }

    @OptIn(ExperimentalFoundationApi::class)
    @Test
    fun inlineContent_ellipsizedInLookahead_staysUnplacedInApproachAndPlacesWhenLookaheadWidens() {
        ComposeFoundationFlags.isTextLookaheadOptimizationEnabled = true
        var lookaheadWidth by mutableStateOf(fontSize * 3)
        var approachWidth by mutableStateOf(fontSize * 3)
        var boxPlaced = false
        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(density = 1f, fontScale = 1f)) {
                val inlineTextContent =
                    InlineTextContent(
                        placeholder =
                            Placeholder(
                                fontSize.sp,
                                fontSize.sp,
                                PlaceholderVerticalAlign.AboveBaseline,
                            )
                    ) {
                        Box(
                            modifier =
                                Modifier.fillMaxSize().testTag("box").onGloballyPositioned {
                                    boxPlaced = true
                                }
                        )
                    }

                LookaheadScope {
                    Box(
                        modifier =
                            Modifier.layout { measurable, _ ->
                                val width = if (isLookingAhead) lookaheadWidth else approachWidth
                                val placeable =
                                    measurable.measure(
                                        Constraints(maxWidth = width, maxHeight = 100)
                                    )
                                layout(placeable.width, placeable.height) { placeable.place(0, 0) }
                            }
                    ) {
                        BasicText(
                            text =
                                buildAnnotatedString {
                                    append("aaaa")
                                    appendInlineContent("box")
                                    append("bb")
                                },
                            modifier = Modifier.testTag("text"),
                            style = textStyle,
                            inlineContent = mapOf("box" to inlineTextContent),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }

        rule.waitForIdle()
        assertThat(boxPlaced).isFalse()

        approachWidth = fontSize * 10
        rule.waitForIdle()
        assertThat(boxPlaced).isFalse()

        lookaheadWidth = fontSize * 10
        rule.waitForIdle()
        assertThat(boxPlaced).isTrue()

        expectInlineContentPosition(left = fontSize * 4, right = fontSize * 2)
    }

    @Composable
    private fun TestContent(
        predicate: String,
        suffix: String,
        textStyle: TextStyle = this.textStyle,
    ) {
        CompositionLocalProvider(LocalDensity provides Density(density = 1f, fontScale = 1f)) {
            val inlineTextContent =
                InlineTextContent(
                    placeholder =
                        Placeholder(
                            fontSize.sp,
                            fontSize.sp,
                            PlaceholderVerticalAlign.AboveBaseline,
                        )
                ) {
                    Box(modifier = Modifier.fillMaxSize().testTag("box"))
                }

            BasicText(
                text =
                    buildAnnotatedString {
                        append(predicate)
                        appendInlineContent("box")
                        append(suffix)
                    },
                modifier = Modifier.testTag("text"),
                style = textStyle,
                inlineContent = mapOf("box" to inlineTextContent),
                maxLines = 1,
            )
        }
    }

    private fun expectInlineContentPosition(left: Int, right: Int) {
        val (boxLeft, boxRight) =
            with(rule.onNodeWithTag("box", useUnmergedTree = true).fetchSemanticsNode()) {
                Pair(positionInRoot.x, positionInRoot.x + size.width)
            }
        val (textLeft, textRight) =
            with(rule.onNodeWithTag("text").fetchSemanticsNode()) {
                Pair(positionInRoot.x, positionInRoot.x + size.width)
            }

        rule.waitForIdle()

        assertThat(boxLeft - textLeft).isEqualTo(left)
        assertThat(textRight - boxRight).isEqualTo(right)
    }
}
