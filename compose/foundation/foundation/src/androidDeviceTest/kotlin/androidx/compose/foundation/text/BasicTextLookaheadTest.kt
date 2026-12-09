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

package androidx.compose.foundation.text

import android.os.Build
import android.os.Debug
import androidx.compose.foundation.ComposeFoundationFlags
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.text.selection.SelectionState
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReusableContent
import androidx.compose.runtime.ReusableContentHost
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.testutils.assertPixels
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LookaheadScope
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.layout.SubcomposeLayoutState
import androidx.compose.ui.layout.SubcomposeSlotReusePolicy
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.BackgroundAnnotation
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.roundToIntRect
import androidx.compose.ui.unit.sp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.MediumTest
import androidx.test.filters.SdkSuppress
import com.google.common.truth.Truth.assertThat
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@OptIn(ExperimentalComposeUiApi::class, ExperimentalFoundationApi::class)
@MediumTest
@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
class BasicTextLookaheadTest {

    @get:Rule val rule = createComposeRule()

    private var originalLookaheadFlag: Boolean = false

    @Before
    fun setUp() {
        originalLookaheadFlag = ComposeFoundationFlags.isTextLookaheadOptimizationEnabled
        ComposeFoundationFlags.isTextLookaheadOptimizationEnabled = true
    }

    @After
    fun tearDown() {
        ComposeFoundationFlags.isTextLookaheadOptimizationEnabled = originalLookaheadFlag
    }

    @Test
    fun lookaheadText_centerAligned_translatesCanvasInApproachPass() {
        val containerTag = "container"
        val textWidthLookahead = 100
        val textWidthApproach = 300
        val textHeight = 50

        val text = buildAnnotatedString {
            withStyle(SpanStyle(background = Color.Red)) { append("XXXXXXXXXX") }
        }

        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                LookaheadScope {
                    Box(
                        modifier =
                            Modifier.testTag(containerTag).background(Color.Gray).layout {
                                measurable,
                                _ ->
                                val width =
                                    if (isLookingAhead) textWidthLookahead else textWidthApproach
                                val childConstraints = Constraints.fixed(width, textHeight)
                                val placeable = measurable.measure(childConstraints)
                                layout(placeable.width, placeable.height) { placeable.place(0, 0) }
                            }
                    ) {
                        BasicText(
                            text = text,
                            style =
                                TextStyle(
                                    fontSize = 20.sp,
                                    textAlign = TextAlign.Center,
                                    color = Color.Transparent,
                                ),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }

        rule.waitForIdle()

        val bitmap = rule.onNodeWithTag(containerTag).captureToImage()

        // Since it is Center-aligned, the 100px lookahead text should be translated
        // by (300 - 100) / 2 = 100px.
        // Red background is drawn in the center region (X = 100..199).
        // Side regions (X = 25..75 and X = 225..275) must be Gray.
        bitmap.assertPixels(expectedSize = IntSize(textWidthApproach, textHeight)) { position ->
            val x = position.x
            val y = position.y
            if (x in 25..75 && y in 20..30) {
                Color.Gray
            } else if (x in 225..275 && y in 20..30) {
                Color.Gray
            } else if (x in 140..160 && y in 20..30) {
                Color.Red
            } else {
                null
            }
        }
    }

    @Test
    fun lookaheadText_placeholder_stableTargetSlotsInApproachPass() {
        val containerTag = "container"
        val textWidthLookahead = 100
        val textWidthApproach = 300
        val textHeight = 50
        val placeholderWidth = 20
        val placeholderHeight = 20

        val inlineContentId = "inlineContent"
        var reportedPlaceholderRects: List<Rect?>? = null

        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                val density = LocalDensity.current
                val placeholderWidthSp = with(density) { placeholderWidth.toSp() }
                val placeholderHeightSp = with(density) { placeholderHeight.toSp() }

                val inlineContent =
                    remember(placeholderWidthSp, placeholderHeightSp) {
                        mapOf(
                            inlineContentId to
                                InlineTextContent(
                                    Placeholder(
                                        width = placeholderWidthSp,
                                        height = placeholderHeightSp,
                                        placeholderVerticalAlign = PlaceholderVerticalAlign.Center,
                                    )
                                ) {
                                    Box(modifier = Modifier.fillMaxSize().background(Color.Blue))
                                }
                        )
                    }

                val text = remember {
                    buildAnnotatedString { appendInlineContent(inlineContentId, "[alternate]") }
                }

                LookaheadScope {
                    Box(
                        modifier =
                            Modifier.testTag(containerTag).background(Color.Gray).layout {
                                measurable,
                                _ ->
                                val width =
                                    if (isLookingAhead) textWidthLookahead else textWidthApproach
                                val childConstraints = Constraints.fixed(width, textHeight)
                                val placeable = measurable.measure(childConstraints)
                                layout(placeable.width, placeable.height) { placeable.place(0, 0) }
                            }
                    ) {
                        BasicText(
                            text = text,
                            style = TextStyle(fontSize = 14.sp, textAlign = TextAlign.Center),
                            inlineContent = inlineContent,
                            onTextLayout = { layoutResult ->
                                reportedPlaceholderRects = layoutResult.placeholderRects
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }

        rule.waitForIdle()

        assertThat(reportedPlaceholderRects).isNotNull()
        assertThat(reportedPlaceholderRects).hasSize(1)
        val rect = reportedPlaceholderRects!![0]
        assertThat(rect).isNotNull()
        assertThat(rect!!.width).isEqualTo(placeholderWidth.toFloat())
        assertThat(rect.height).isEqualTo(placeholderHeight.toFloat())
    }

    @Test
    fun lookaheadText_centerAligned_rtl_translatesCanvasInApproachPass() {
        val containerTag = "container"
        val textWidthLookahead = 100
        val textWidthApproach = 300
        val textHeight = 50

        val text = buildAnnotatedString {
            withStyle(SpanStyle(background = Color.Red)) { append("XXXXXXXXXX") }
        }

        rule.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(1f),
                LocalLayoutDirection provides LayoutDirection.Rtl,
            ) {
                LookaheadScope {
                    Box(
                        modifier =
                            Modifier.testTag(containerTag).background(Color.Gray).layout {
                                measurable,
                                _ ->
                                val width =
                                    if (isLookingAhead) textWidthLookahead else textWidthApproach
                                val childConstraints = Constraints.fixed(width, textHeight)
                                val placeable = measurable.measure(childConstraints)
                                layout(placeable.width, placeable.height) { placeable.place(0, 0) }
                            }
                    ) {
                        BasicText(
                            text = text,
                            style =
                                TextStyle(
                                    fontSize = 20.sp,
                                    textAlign = TextAlign.Center,
                                    color = Color.Transparent,
                                ),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }

        rule.waitForIdle()

        val bitmap = rule.onNodeWithTag(containerTag).captureToImage()

        // In RTL Center alignment, text shifts by (300 - 100) / 2 = 100px.
        // Center region (X = 140..160) is Red, and side regions are Gray.
        bitmap.assertPixels(expectedSize = IntSize(textWidthApproach, textHeight)) { position ->
            val x = position.x
            val y = position.y
            if (x in 25..75 && y in 20..30) {
                Color.Gray
            } else if (x in 225..275 && y in 20..30) {
                Color.Gray
            } else if (x in 140..160 && y in 20..30) {
                Color.Red
            } else {
                null
            }
        }
    }

    @Test
    fun lookaheadText_placeholder_rtl_stableTargetSlotsInApproachPass() {
        val containerTag = "container"
        val textWidthLookahead = 100
        val textWidthApproach = 300
        val textHeight = 50
        val placeholderWidth = 20
        val placeholderHeight = 20

        val inlineContentId = "inlineContent"
        var reportedPlaceholderRects: List<Rect?>? = null

        rule.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(1f),
                LocalLayoutDirection provides LayoutDirection.Rtl,
            ) {
                val density = LocalDensity.current
                val placeholderWidthSp = with(density) { placeholderWidth.toSp() }
                val placeholderHeightSp = with(density) { placeholderHeight.toSp() }

                val inlineContent =
                    remember(placeholderWidthSp, placeholderHeightSp) {
                        mapOf(
                            inlineContentId to
                                InlineTextContent(
                                    Placeholder(
                                        width = placeholderWidthSp,
                                        height = placeholderHeightSp,
                                        placeholderVerticalAlign = PlaceholderVerticalAlign.Center,
                                    )
                                ) {
                                    Box(
                                        modifier =
                                            Modifier.fillMaxSize()
                                                .background(Color.Blue)
                                                .testTag(inlineContentId)
                                    )
                                }
                        )
                    }

                val text = remember {
                    buildAnnotatedString { appendInlineContent(inlineContentId, "[alternate]") }
                }

                LookaheadScope {
                    Box(
                        modifier =
                            Modifier.testTag(containerTag).background(Color.Gray).layout {
                                measurable,
                                _ ->
                                val width =
                                    if (isLookingAhead) textWidthLookahead else textWidthApproach
                                val childConstraints = Constraints.fixed(width, textHeight)
                                val placeable = measurable.measure(childConstraints)
                                layout(placeable.width, placeable.height) { placeable.place(0, 0) }
                            }
                    ) {
                        BasicText(
                            text = text,
                            style = TextStyle(fontSize = 14.sp, textAlign = TextAlign.Center),
                            inlineContent = inlineContent,
                            onTextLayout = { layoutResult ->
                                reportedPlaceholderRects = layoutResult.placeholderRects
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }

        rule.waitForIdle()

        assertThat(reportedPlaceholderRects).isNotNull()
        assertThat(reportedPlaceholderRects).hasSize(1)
        val rect = reportedPlaceholderRects!![0]
        assertThat(rect).isNotNull()
        assertThat(rect!!.width).isEqualTo(placeholderWidth.toFloat())
        assertThat(rect.height).isEqualTo(placeholderHeight.toFloat())

        val placedBounds = rule.onNodeWithTag(inlineContentId).fetchSemanticsNode().boundsInRoot
        val expectedOffsetX = (textWidthApproach - textWidthLookahead) / 2f
        assertThat(placedBounds.left).isWithin(1f).of(rect.left + expectedOffsetX)
        assertThat(placedBounds.width).isEqualTo(placeholderWidth.toFloat())
        assertThat(placedBounds.height).isEqualTo(placeholderHeight.toFloat())
    }

    @Test
    fun lookaheadText_selectionHighlight_clearsSelectionInApproachPass() {
        val containerTag = "container"
        val textTag = "text"
        val textWidthLookahead = 100
        val textWidthApproach = 300
        val textHeight = 50

        val customSelectionColors =
            TextSelectionColors(
                handleColor = Color.Transparent, // hide handles
                backgroundColor = Color.Blue, // Blue selection background highlight
            )

        var inAnimation by mutableStateOf(false)

        rule.setContent {
            CompositionLocalProvider(
                LocalTextSelectionColors provides customSelectionColors,
                LocalDensity provides Density(1f),
            ) {
                LookaheadScope {
                    Box(
                        modifier =
                            Modifier.testTag(containerTag).background(Color.Gray).layout {
                                measurable,
                                _ ->
                                val width =
                                    if (isLookingAhead || !inAnimation) {
                                        textWidthLookahead
                                    } else {
                                        textWidthApproach
                                    }
                                val childConstraints = Constraints.fixed(width, textHeight)
                                val placeable = measurable.measure(childConstraints)
                                layout(placeable.width, placeable.height) { placeable.place(0, 0) }
                            }
                    ) {
                        SelectionContainer {
                            BasicText(
                                text = "SELECTABLE",
                                style =
                                    TextStyle(
                                        fontSize = 20.sp,
                                        textAlign = TextAlign.Center,
                                        color = Color.Transparent,
                                    ),
                                modifier = Modifier.fillMaxWidth().testTag(textTag),
                            )
                        }
                    }
                }
            }
        }

        rule.waitForIdle()

        // 1. Select the text before animation while settled at lookahead size (100px)
        rule.onNodeWithTag(textTag).performTouchInput { longClick() }
        rule.waitForIdle()

        // 2. Trigger the approach animation / size change to 300px
        inAnimation = true
        rule.waitForIdle()

        val bitmap = rule.onNodeWithTag(containerTag).captureToImage()

        // Selection is cleared on transition start to prevent detached handles/highlight during
        // morphing.
        // Entire region (including center X = 140..160) must now be Gray (no Blue highlight).
        bitmap.assertPixels(expectedSize = IntSize(textWidthApproach, textHeight)) { position ->
            val x = position.x
            val y = position.y
            if (x in 50..70 && y in 11..15) {
                Color.Gray
            } else if (x in 230..250 && y in 11..15) {
                Color.Gray
            } else if (x in 140..160 && y in 11..15) {
                Color.Gray
            } else {
                null
            }
        }
    }

    @Test
    fun lookaheadText_featureFlagDisabled_reMeasuresAtApproachConstraints() {
        ComposeFoundationFlags.isTextLookaheadOptimizationEnabled = false
        val textWidthLookahead = 200
        val textWidthApproach = 60
        val textHeight = 50
        var measuredWidthDuringApproach = 0

        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                LookaheadScope {
                    Box(
                        modifier =
                            Modifier.layout { measurable, _ ->
                                val width =
                                    if (isLookingAhead) textWidthLookahead else textWidthApproach
                                val childConstraints = Constraints.fixed(width, textHeight)
                                val placeable = measurable.measure(childConstraints)
                                layout(placeable.width, placeable.height) { placeable.place(0, 0) }
                            }
                    ) {
                        BasicText(
                            text = "Hello World",
                            onTextLayout = { layoutResult ->
                                measuredWidthDuringApproach = layoutResult.size.width
                            },
                        )
                    }
                }
            }
        }

        rule.waitForIdle()
        assertThat(measuredWidthDuringApproach).isEqualTo(textWidthApproach)
    }

    @Test
    fun lookaheadText_simpleText_flagDisabled_remeasuresEveryFrame() {
        ComposeFoundationFlags.isTextLookaheadOptimizationEnabled = false
        val tag = "simpleText"
        val lookaheadWidth = 400
        val textHeight = 50
        var approachWidth by mutableStateOf(200)

        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                LookaheadScope {
                    Box(
                        modifier =
                            Modifier.layout { measurable, _ ->
                                val width = if (isLookingAhead) lookaheadWidth else approachWidth
                                val placeable =
                                    measurable.measure(Constraints.fixed(width, textHeight))
                                layout(placeable.width, placeable.height) { placeable.place(0, 0) }
                            }
                    ) {
                        BasicText(
                            text = "Hello World",
                            modifier = Modifier.fillMaxWidth().testTag(tag),
                            style =
                                TextStyle(
                                    fontSize = 20.sp,
                                    fontFamily = TEST_FONT_FAMILY,
                                    textAlign = TextAlign.Center,
                                ),
                        )
                    }
                }
            }
        }

        for (targetWidth in intArrayOf(200, 250, 300)) {
            approachWidth = targetWidth
            rule.waitForIdle()
            val semanticsNode = rule.onNodeWithTag(tag).fetchSemanticsNode()
            assertThat(semanticsNode.size.width).isEqualTo(targetWidth)
            val layoutResults = mutableListOf<TextLayoutResult>()
            val _ =
                semanticsNode.config[SemanticsActions.GetTextLayoutResult]
                    .action!!
                    .invoke(layoutResults)
            assertThat(layoutResults.single().size.width).isEqualTo(targetWidth)
        }
    }

    @Test
    fun lookaheadText_overflowClip_expandingApproach_translatesBeforeClip() {
        val containerTag = "container"
        val textWidthLookahead = 100
        val textWidthApproach = 300
        val textHeight = 50
        var didOverflow = false

        // 20 "X" characters at 20.sp exceed the 100px lookahead width, setting willClip = true.
        val text = buildAnnotatedString {
            withStyle(SpanStyle(background = Color.Red)) { append("XXXXXXXXXXXXXXXXXXXX") }
        }

        rule.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(1f),
                LocalLayoutDirection provides LayoutDirection.Rtl,
            ) {
                LookaheadScope {
                    Box(
                        modifier =
                            Modifier.testTag(containerTag).background(Color.Gray).layout {
                                measurable,
                                _ ->
                                val width =
                                    if (isLookingAhead) textWidthLookahead else textWidthApproach
                                val childConstraints = Constraints.fixed(width, textHeight)
                                val placeable = measurable.measure(childConstraints)
                                layout(placeable.width, placeable.height) { placeable.place(0, 0) }
                            }
                    ) {
                        BasicText(
                            text = text,
                            style =
                                TextStyle(
                                    fontSize = 20.sp,
                                    textAlign = TextAlign.Center,
                                    color = Color.Transparent,
                                ),
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Clip,
                            onTextLayout = { didOverflow = it.hasVisualOverflow },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }

        rule.waitForIdle()

        assertThat(didOverflow).isTrue()

        val bitmap = rule.onNodeWithTag(containerTag).captureToImage()

        // Canvas translates by +100px before clipping to [0, 100] in paragraph space.
        // Red text draws in [100, 200] instead of getting clipped away at [0, 100].
        bitmap.assertPixels(expectedSize = IntSize(textWidthApproach, textHeight)) { position ->
            val x = position.x
            val y = position.y
            if (x in 20..80 && y in 5..15) {
                Color.Gray
            } else if (x in 120..180 && y in 5..15) {
                Color.Red
            } else if (x in 220..280 && y in 5..15) {
                Color.Gray
            } else {
                null
            }
        }
    }

    @Test
    fun lookaheadText_overflowEllipsis_shrunkApproachPass_skipsEllipsisRelayout() {
        val containerTag = "container"
        val layoutResults = mutableListOf<TextLayoutResult>()
        var lookaheadWidth = 0
        var lookaheadHeight = 0

        val text = buildAnnotatedString {
            append("My Recip")
            withStyle(SpanStyle(background = Color.Red)) { append("es") }
        }

        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1.5f)) {
                LookaheadScope {
                    Box(
                        modifier =
                            Modifier.testTag(containerTag).background(Color.Gray).layout {
                                measurable,
                                _ ->
                                val childConstraints =
                                    if (isLookingAhead) {
                                        Constraints(
                                            minWidth = 0,
                                            maxWidth = 300,
                                            minHeight = 0,
                                            maxHeight = 50,
                                        )
                                    } else {
                                        Constraints(
                                            minWidth = 0,
                                            maxWidth = (lookaheadWidth - 3).coerceAtLeast(1),
                                            minHeight = 0,
                                            maxHeight = lookaheadHeight,
                                        )
                                    }
                                val placeable = measurable.measure(childConstraints)
                                if (isLookingAhead) {
                                    lookaheadWidth = placeable.width
                                    lookaheadHeight = placeable.height
                                }
                                layout(placeable.width, placeable.height) { placeable.place(0, 0) }
                            }
                    ) {
                        BasicText(
                            text = text,
                            style = TextStyle(fontSize = 12.sp, color = Color.Transparent),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            onTextLayout = { layoutResults.add(it) },
                        )
                    }
                }
            }
        }

        rule.waitForIdle()

        // Lookahead measures once at full width (~96px) without ellipsis.
        // Approach shrinks by 3px (~93px) and reuses that layout without truncating "es".
        assertThat(lookaheadWidth).isGreaterThan(10)
        assertThat(layoutResults).hasSize(1)
        assertThat(layoutResults.single().isLineEllipsized(0)).isFalse()

        val pixelMap = rule.onNodeWithTag(containerTag).captureToImage().toPixelMap()
        var hasRedEndGlyphPixels = false
        for (y in 0 until pixelMap.height) {
            for (x in 0 until pixelMap.width) {
                if (pixelMap[x, y] == Color.Red) {
                    hasRedEndGlyphPixels = true
                    break
                }
            }
            if (hasRedEndGlyphPixels) break
        }
        assertThat(hasRedEndGlyphPixels).isTrue()
    }

    @Test
    fun lookaheadText_linksOnly_zeroExtraPlaceholderAllocationsOnTranslatedApproachFrames() {
        val textWidthLookahead = 100
        val textHeight = 50
        var textAlign by mutableStateOf(TextAlign.Left)
        var approachWidth by mutableStateOf(200)
        var measureAllocations by mutableStateOf(false)
        var allocCountAtZeroOffset = -1
        var allocCountAtTranslatedOffset = -1

        val text = buildAnnotatedString {
            withLink(LinkAnnotation.Url("https://example.com")) { append("Link") }
        }

        @Suppress("DEPRECATION") Debug.startAllocCounting()
        try {
            rule.setContent {
                CompositionLocalProvider(LocalDensity provides Density(1f)) {
                    LookaheadScope {
                        Box(
                            modifier =
                                Modifier.layout { measurable, _ ->
                                    val width =
                                        if (isLookingAhead) textWidthLookahead else approachWidth
                                    val childConstraints = Constraints.fixed(width, textHeight)
                                    val placeable =
                                        if (!isLookingAhead && measureAllocations) {
                                            @Suppress("DEPRECATION")
                                            val before = Debug.getThreadAllocCount()
                                            val p = measurable.measure(childConstraints)
                                            @Suppress("DEPRECATION")
                                            val delta = Debug.getThreadAllocCount() - before
                                            if (textAlign == TextAlign.Left) {
                                                allocCountAtZeroOffset = delta
                                            } else {
                                                allocCountAtTranslatedOffset = delta
                                            }
                                            p
                                        } else {
                                            measurable.measure(childConstraints)
                                        }
                                    layout(placeable.width, placeable.height) {
                                        placeable.place(0, 0)
                                    }
                                }
                        ) {
                            BasicText(
                                text = text,
                                style = TextStyle(fontSize = 14.sp, textAlign = textAlign),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            }
            rule.waitForIdle()

            // Warm up both Left (localOffsetX == 0f) and Center (localOffsetX != 0f) approach
            // paths.
            textAlign = TextAlign.Center
            approachWidth = 220
            rule.waitForIdle()

            textAlign = TextAlign.Left
            approachWidth = 240
            rule.waitForIdle()

            measureAllocations = true
            approachWidth = 260
            rule.waitForIdle()

            measureAllocations = false
            textAlign = TextAlign.Center
            approachWidth = 280
            rule.waitForIdle()

            measureAllocations = true
            approachWidth = 300
            rule.waitForIdle()
        } finally {
            @Suppress("DEPRECATION") Debug.stopAllocCounting()
        }

        assertThat(allocCountAtZeroOffset).isGreaterThan(0)
        assertThat(allocCountAtTranslatedOffset).isEqualTo(allocCountAtZeroOffset)
    }

    @Test
    fun lookaheadText_linkAnnotation_translatesBoundsAndHitTargetInApproachPass() {
        val containerTag = "container"
        val textWidthLookahead = 100
        val textWidthApproach = 300
        val textHeight = 50
        var clickedCount = 0
        var reportedLayoutResult: TextLayoutResult? = null

        val text = buildAnnotatedString {
            withLink(LinkAnnotation.Clickable("link") { clickedCount++ }) {
                append("Link")
            }
        }

        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                LookaheadScope {
                    Box(
                        modifier =
                            Modifier.testTag(containerTag).layout { measurable, _ ->
                                val width =
                                    if (isLookingAhead) textWidthLookahead else textWidthApproach
                                val placeable =
                                    measurable.measure(Constraints.fixed(width, textHeight))
                                layout(placeable.width, placeable.height) { placeable.place(0, 0) }
                            }
                    ) {
                        BasicText(
                            text = text,
                            style = TextStyle(fontSize = 14.sp, textAlign = TextAlign.Center),
                            onTextLayout = { reportedLayoutResult = it },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }
        rule.waitForIdle()

        val unshiftedBounds =
            reportedLayoutResult!!.getPathForRange(0, 4).getBounds().roundToIntRect()
        val expectedOffsetX = (textWidthApproach - textWidthLookahead) / 2 // 100
        val containerBounds = rule.onNodeWithTag(containerTag).fetchSemanticsNode().boundsInRoot
        val linkBounds =
            rule
                .onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.LinkTestMarker))
                .fetchSemanticsNode()
                .boundsInRoot

        assertThat(linkBounds.left - containerBounds.left)
            .isEqualTo((unshiftedBounds.left + expectedOffsetX).toFloat())

        // Click at unshifted center:
        rule.onNodeWithTag(containerTag).performTouchInput {
            click(Offset(unshiftedBounds.center.x.toFloat(), unshiftedBounds.center.y.toFloat()))
        }
        rule.waitForIdle()
        assertThat(clickedCount).isEqualTo(0)

        // Click at shifted center:
        rule.onNodeWithTag(containerTag).performTouchInput {
            click(
                Offset(
                    (unshiftedBounds.center.x + expectedOffsetX).toFloat(),
                    unshiftedBounds.center.y.toFloat(),
                )
            )
        }
        rule.waitForIdle()
        assertThat(clickedCount).isEqualTo(1)
    }

    @Test
    fun lookaheadText_inlineContent_zeroPlaceholderListCopyAllocationsOnApproachFrames() {
        val textWidthLookahead = 100
        val textHeight = 50
        val inlineContentId = "inlineContent"
        var approachWidth by mutableStateOf(120)
        var measureAllocations by mutableStateOf(false)
        var allocsUpToInlineChildMeasure = -1

        @Suppress("DEPRECATION") Debug.startAllocCounting()
        try {
            rule.setContent {
                CompositionLocalProvider(LocalDensity provides Density(1f)) {
                    val text = remember {
                        buildAnnotatedString { appendInlineContent(inlineContentId, "[box]") }
                    }
                    var currentApproachAllocStart = 0

                    val inlineContent = remember {
                        mapOf(
                            inlineContentId to
                                InlineTextContent(
                                    Placeholder(
                                        width = 20.sp,
                                        height = 20.sp,
                                        placeholderVerticalAlign = PlaceholderVerticalAlign.Center,
                                    )
                                ) {
                                    Box(
                                        modifier =
                                            Modifier.fillMaxSize().layout { measurable, constraints
                                                ->
                                                if (!isLookingAhead && measureAllocations) {
                                                    @Suppress("DEPRECATION")
                                                    allocsUpToInlineChildMeasure =
                                                        Debug.getThreadAllocCount() -
                                                            currentApproachAllocStart
                                                }
                                                val p = measurable.measure(constraints)
                                                layout(p.width, p.height) { p.place(0, 0) }
                                            }
                                    )
                                }
                        )
                    }

                    LookaheadScope {
                        Box(
                            modifier =
                                Modifier.layout { measurable, _ ->
                                    val width =
                                        if (isLookingAhead) textWidthLookahead else approachWidth
                                    val placeable =
                                        measurable.measure(Constraints.fixed(width, textHeight))
                                    layout(placeable.width, placeable.height) {
                                        placeable.place(0, 0)
                                    }
                                }
                        ) {
                            BasicText(
                                text = text,
                                style = TextStyle(fontSize = 14.sp, textAlign = TextAlign.Left),
                                inlineContent = inlineContent,
                                modifier =
                                    Modifier.fillMaxWidth().layout { measurable, constraints ->
                                        if (!isLookingAhead && measureAllocations) {
                                            @Suppress("DEPRECATION")
                                            currentApproachAllocStart = Debug.getThreadAllocCount()
                                        }
                                        val p = measurable.measure(constraints)
                                        layout(p.width, p.height) { p.place(0, 0) }
                                    },
                            )
                        }
                    }
                }
            }
            rule.waitForIdle()

            // Warm up approach path.
            approachWidth = 140
            rule.waitForIdle()

            measureAllocations = true
            approachWidth = 160
            rule.waitForIdle()
        } finally {
            @Suppress("DEPRECATION") Debug.stopAllocCounting()
        }

        // Between TextAnnotatedStringNode.measure() entry and inlineChild's measure(),
        // TextAnnotatedStringNode + BasicText.onPlaceholderLayout allocate 0 objects;
        // TextMeasurePolicy allocates 2 (1 ArrayList + 1 Object[] in fastMapIndexed)
        // and LayoutNode measure pass allocates 3, totaling 5.
        // Before the Ref, hasLinks, and Pair fixes, this path allocated 9 objects.
        assertThat(allocsUpToInlineChildMeasure).isEqualTo(5)
    }

    @Test
    fun lookaheadText_inlineContentWithEllipsizedPlaceholder_placesVisibleAndSkipsEllipsizedInApproachPass() {
        val textWidthLookahead = 100
        val textWidthApproach = 300
        val textHeight = 50
        val firstId = "first"
        val secondId = "second"
        var basicTextLeft = -1f
        var firstChildLeft = -1f
        var secondChildPlaced = false

        val text = buildAnnotatedString {
            appendInlineContent(firstId, "[1]")
            append("X".repeat(30))
            appendInlineContent(secondId, "[2]")
        }

        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                val inlineContent = remember {
                    mapOf(
                        firstId to
                            InlineTextContent(
                                Placeholder(20.sp, 20.sp, PlaceholderVerticalAlign.Center)
                            ) {
                                Box(
                                    modifier =
                                        Modifier.fillMaxSize().onGloballyPositioned { coords ->
                                            firstChildLeft = coords.positionInRoot().x
                                        }
                                )
                            },
                        secondId to
                            InlineTextContent(
                                Placeholder(20.sp, 20.sp, PlaceholderVerticalAlign.Center)
                            ) {
                                Box(
                                    modifier =
                                        Modifier.fillMaxSize().onGloballyPositioned {
                                            secondChildPlaced = true
                                        }
                                )
                            },
                    )
                }

                LookaheadScope {
                    Box(
                        modifier =
                            Modifier.layout { measurable, _ ->
                                val width =
                                    if (isLookingAhead) textWidthLookahead else textWidthApproach
                                val placeable =
                                    measurable.measure(Constraints.fixed(width, textHeight))
                                layout(placeable.width, placeable.height) { placeable.place(0, 0) }
                            }
                    ) {
                        BasicText(
                            text = text,
                            style = TextStyle(fontSize = 20.sp, textAlign = TextAlign.Center),
                            inlineContent = inlineContent,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                            modifier =
                                Modifier.fillMaxWidth().onGloballyPositioned {
                                    basicTextLeft = it.positionInRoot().x
                                },
                        )
                    }
                }
            }
        }
        rule.waitForIdle()

        // First placeholder is visible and translated by +100px in the 300px center-aligned
        // approach box.
        assertThat(firstChildLeft - basicTextLeft).isAtLeast(100f)
        // Second placeholder is ellipsized (null Rect), so its composable is neither measured nor
        // placed.
        assertThat(secondChildPlaced).isFalse()
    }

    @Test
    fun lookaheadText_selectionTouchGesture_remainsClearedAcrossMidTransitionLookaheadPass() {
        val textTag = "selectableText"
        val textHeight = 50
        var lookaheadWidth by mutableStateOf(100)
        var approachWidth by mutableStateOf(100)
        val selectionState = SelectionState()

        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                LookaheadScope {
                    Box(
                        modifier =
                            Modifier.layout { measurable, _ ->
                                val width = if (isLookingAhead) lookaheadWidth else approachWidth
                                val placeable =
                                    measurable.measure(Constraints.fixed(width, textHeight))
                                layout(placeable.width, placeable.height) { placeable.place(0, 0) }
                            }
                    ) {
                        SelectionContainer(state = selectionState) {
                            BasicText(
                                text = "SELECTABLE TEXT",
                                style =
                                    TextStyle(
                                        fontSize = 20.sp,
                                        fontFamily = TEST_FONT_FAMILY,
                                        textAlign = TextAlign.Center,
                                    ),
                                modifier = Modifier.fillMaxWidth().testTag(textTag),
                            )
                        }
                    }
                }
            }
        }
        rule.waitForIdle()

        // 1. Select text before transition while settled at 100px
        rule.onNodeWithTag(textTag).performTouchInput { longClick() }
        rule.waitForIdle()
        assertThat(selectionState.selection).isNotNull()

        // 2. Start approach transition (approachWidth != lookaheadWidth) -> selection clears
        approachWidth = 300
        rule.waitForIdle()
        assertThat(selectionState.selection).isNull()

        // 3. Trigger mid-transition lookahead remeasure while approachWidth still differs
        lookaheadWidth = 400
        rule.waitForIdle()
        assertThat(selectionState.selection).isNull()

        // 4. Perform a touch drag gesture mid-transition and verify selection stays null
        rule.onNodeWithTag(textTag).performTouchInput {
            down(Offset(150f, 25f))
            moveBy(Offset(50f, 0f))
            up()
        }
        rule.waitForIdle()
        assertThat(selectionState.selection).isNull()
    }

    @Test
    fun lookaheadText_placeholder_ellipsizedFirstSlot_placesRemainingSlotsAtAlignedOffsets() {
        val textWidthLookahead = 100
        val textWidthApproach = 300
        val textHeight = 80
        val placeholderSize = 20
        var reportedPlaceholderRects: List<Rect?>? = null
        var p0Placed = false
        var p1Position: Offset? = null
        var p2Position: Offset? = null

        val inlineContent =
            mapOf(
                "p0" to
                    InlineTextContent(
                        Placeholder(
                            width = 20.sp,
                            height = 20.sp,
                            placeholderVerticalAlign = PlaceholderVerticalAlign.Center,
                        )
                    ) {
                        Box(
                            modifier =
                                Modifier.fillMaxSize().onGloballyPositioned { p0Placed = true }
                        )
                    },
                "p1" to
                    InlineTextContent(
                        Placeholder(
                            width = 20.sp,
                            height = 20.sp,
                            placeholderVerticalAlign = PlaceholderVerticalAlign.Center,
                        )
                    ) {
                        Box(
                            modifier =
                                Modifier.fillMaxSize().onGloballyPositioned {
                                    p1Position = it.positionInRoot()
                                }
                        )
                    },
                "p2" to
                    InlineTextContent(
                        Placeholder(
                            width = 20.sp,
                            height = 20.sp,
                            placeholderVerticalAlign = PlaceholderVerticalAlign.Center,
                        )
                    ) {
                        Box(
                            modifier =
                                Modifier.fillMaxSize().onGloballyPositioned {
                                    p2Position = it.positionInRoot()
                                }
                        )
                    },
            )

        // Slot 0 (`p0`) spans a newline so `placeholderRects[0]` is null.
        // Slots 1 and 2 (`p1` and `p2`) stay on line 2.
        val text = buildAnnotatedString {
            appendInlineContent("p0", "first\nline")
            appendInlineContent("p1", "x")
            appendInlineContent("p2", "y")
        }

        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                LookaheadScope {
                    Box(
                        modifier =
                            Modifier.layout { measurable, _ ->
                                val width =
                                    if (isLookingAhead) textWidthLookahead else textWidthApproach
                                val placeable =
                                    measurable.measure(Constraints.fixed(width, textHeight))
                                layout(placeable.width, placeable.height) { placeable.place(0, 0) }
                            }
                    ) {
                        BasicText(
                            text = text,
                            style = TextStyle(fontSize = 20.sp, textAlign = TextAlign.Center),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            inlineContent = inlineContent,
                            onTextLayout = { reportedPlaceholderRects = it.placeholderRects },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }

        rule.waitForIdle()

        assertThat(reportedPlaceholderRects).isNotNull()
        assertThat(reportedPlaceholderRects).hasSize(3)
        assertThat(reportedPlaceholderRects!![0]).isNull()
        val rect1 = reportedPlaceholderRects!![1]!!
        val rect2 = reportedPlaceholderRects!![2]!!

        // Slot 0 is not placed. Slots 1 and 2 shift by +100px for Center align and do not clash.
        assertThat(p0Placed).isFalse()
        assertThat(p1Position).isNotNull()
        assertThat(p2Position).isNotNull()
        assertThat(p1Position!!.x).isWithin(1f).of(rect1.left + 100f)
        assertThat(p2Position!!.x).isWithin(1f).of(rect2.left + 100f)
        assertThat(p2Position!!.x - p1Position!!.x).isAtLeast(placeholderSize.toFloat())
    }

    @Test
    fun textMeasurePolicy_nullPlacements_skipsMeasureAndLayoutCall() {
        var placementsCalls = 0
        var childMeasured = false
        var childPlaced = false
        val policy =
            TextMeasurePolicy(
                shouldMeasureLinks = { false },
                placements = {
                    placementsCalls++
                    null
                },
                hasLinks = false,
            )

        rule.setContent {
            Layout(
                content = {
                    Box(
                        modifier =
                            Modifier.layout { measurable, constraints ->
                                childMeasured = true
                                val placeable = measurable.measure(constraints)
                                layout(placeable.width, placeable.height) {
                                    childPlaced = true
                                    placeable.place(0, 0)
                                }
                            }
                    )
                },
                measurePolicy = policy,
            )
        }

        rule.waitForIdle()

        assertThat(childMeasured).isFalse()
        assertThat(childPlaced).isFalse()
        assertThat(placementsCalls).isEqualTo(1)
    }

    @Test
    fun textMeasurePolicy_nullLatestPlacements_fallsBackToCurrentPlacements() {
        var callCount = 0
        var placedPosition: Offset? = null
        val initialRects = listOf<Rect?>(Rect(12f, 34f, 32f, 54f))
        val policy =
            TextMeasurePolicy(
                shouldMeasureLinks = { false },
                placements = {
                    callCount++
                    if (callCount == 1) initialRects else null
                },
                hasLinks = false,
            )

        rule.setContent {
            Layout(
                content = {
                    Box(
                        modifier =
                            Modifier.fillMaxSize().onGloballyPositioned {
                                placedPosition = it.positionInRoot()
                            }
                    )
                },
                measurePolicy = policy,
            )
        }

        rule.waitForIdle()

        assertThat(callCount).isEqualTo(2)
        assertThat(placedPosition).isEqualTo(Offset(12f, 34f))
    }

    @Test
    fun textMeasurePolicy_slotEllipsizedInLatestPlacements_skipsPlacement() {
        var callCount = 0
        var slot0Measured = 0
        var slot0Placed = 0
        var slot1Position: Offset? = null
        val measureRects = listOf<Rect?>(Rect(12f, 34f, 32f, 54f), Rect(40f, 34f, 60f, 54f))
        val layoutRects = listOf<Rect?>(null, Rect(140f, 34f, 160f, 54f))
        val policy =
            TextMeasurePolicy(
                shouldMeasureLinks = { false },
                placements = {
                    callCount++
                    if (callCount == 1) measureRects else layoutRects
                },
                hasLinks = false,
            )

        rule.setContent {
            Layout(
                content = {
                    Box(
                        modifier =
                            Modifier.fillMaxSize().layout { measurable, constraints ->
                                slot0Measured++
                                val placeable = measurable.measure(constraints)
                                layout(placeable.width, placeable.height) {
                                    slot0Placed++
                                    placeable.place(0, 0)
                                }
                            }
                    )
                    Box(
                        modifier =
                            Modifier.fillMaxSize().onGloballyPositioned {
                                slot1Position = it.positionInRoot()
                            }
                    )
                },
                measurePolicy = policy,
            )
        }

        rule.waitForIdle()

        assertThat(slot0Measured).isEqualTo(1)
        assertThat(slot0Placed).isEqualTo(0)
        assertThat(slot1Position).isEqualTo(Offset(140f, 34f))
    }

    @Test
    fun lookaheadText_placeholder_ellipsizedInLookaheadVisibleInApproach_doesNotCrashWhenOptimizationDisabled() {
        val previousFlag = ComposeFoundationFlags.isTextLookaheadOptimizationEnabled
        try {
            ComposeFoundationFlags.isTextLookaheadOptimizationEnabled = false

            val textWidthLookahead = 80
            val textWidthApproach = 300
            val textHeight = 50
            val firstId = "first"
            val secondId = "second"
            var firstChildPlaced = false
            var secondChildPlaced = false

            val text = buildAnnotatedString {
                appendInlineContent(firstId, "[1]")
                append("   ")
                appendInlineContent(secondId, "[2]")
            }

            rule.setContent {
                CompositionLocalProvider(LocalDensity provides Density(1f)) {
                    val inlineContent = remember {
                        mapOf(
                            firstId to
                                InlineTextContent(
                                    Placeholder(20.sp, 20.sp, PlaceholderVerticalAlign.Center)
                                ) {
                                    Box(
                                        modifier =
                                            Modifier.fillMaxSize().onGloballyPositioned {
                                                firstChildPlaced = true
                                            }
                                    )
                                },
                            secondId to
                                InlineTextContent(
                                    Placeholder(20.sp, 20.sp, PlaceholderVerticalAlign.Center)
                                ) {
                                    Box(
                                        modifier =
                                            Modifier.fillMaxSize().onGloballyPositioned {
                                                secondChildPlaced = true
                                            }
                                    )
                                },
                        )
                    }

                    LookaheadScope {
                        Box(
                            modifier =
                                Modifier.layout { measurable, _ ->
                                    val width =
                                        if (isLookingAhead) textWidthLookahead
                                        else textWidthApproach
                                    val placeable =
                                        measurable.measure(Constraints.fixed(width, textHeight))
                                    layout(placeable.width, placeable.height) {
                                        placeable.place(0, 0)
                                    }
                                }
                        ) {
                            BasicText(
                                text = text,
                                style = TextStyle(fontSize = 20.sp, textAlign = TextAlign.Start),
                                inlineContent = inlineContent,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            }
            rule.waitForIdle()

            assertThat(firstChildPlaced).isTrue()
            assertThat(secondChildPlaced).isTrue()
        } finally {
            ComposeFoundationFlags.isTextLookaheadOptimizationEnabled = previousFlag
        }
    }

    @Test
    fun lookaheadText_inlineContent_oddWidthHalfPixelOffset_maintainsInterBadgeDistanceInApproachPass() {
        val textWidthLookahead = 100
        var approachWidth by mutableStateOf(300) // 300 - 100 = 200 -> 100f
        val textHeight = 50
        val firstId = "first"
        val secondId = "second"

        var firstPosition: Offset? = null
        var secondPosition: Offset? = null

        val text = buildAnnotatedString {
            appendInlineContent(firstId, "[1]")
            appendInlineContent(secondId, "[2]")
        }

        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                val inlineContent = remember {
                    mapOf(
                        firstId to
                            InlineTextContent(
                                Placeholder(20.5.sp, 20.sp, PlaceholderVerticalAlign.Center)
                            ) {
                                Box(
                                    modifier =
                                        Modifier.fillMaxSize().onGloballyPositioned {
                                            firstPosition = it.positionInRoot()
                                        }
                                )
                            },
                        secondId to
                            InlineTextContent(
                                Placeholder(20.sp, 20.sp, PlaceholderVerticalAlign.Center)
                            ) {
                                Box(
                                    modifier =
                                        Modifier.fillMaxSize().onGloballyPositioned {
                                            secondPosition = it.positionInRoot()
                                        }
                                )
                            },
                    )
                }

                LookaheadScope {
                    Box(
                        modifier =
                            Modifier.layout { measurable, _ ->
                                val width =
                                    if (isLookingAhead) textWidthLookahead else approachWidth
                                val placeable =
                                    measurable.measure(Constraints.fixed(width, textHeight))
                                layout(placeable.width, placeable.height) { placeable.place(0, 0) }
                            }
                    ) {
                        BasicText(
                            text = text,
                            style = TextStyle(fontSize = 20.sp, textAlign = TextAlign.Center),
                            inlineContent = inlineContent,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }
        rule.waitForIdle()

        assertThat(firstPosition).isNotNull()
        assertThat(secondPosition).isNotNull()
        val evenDelta = secondPosition!!.x - firstPosition!!.x

        // Change approachWidth to 301 (301 - 100 = 201 -> 100.5f)
        approachWidth = 301
        rule.waitForIdle()

        val oddDelta = secondPosition!!.x - firstPosition!!.x
        assertThat(oddDelta).isEqualTo(evenDelta)
    }

    @Test
    fun lookaheadText_linkAnnotation_rtl_translatesBoundsAndHitTargetInApproachPass() {
        val containerTag = "rtlLinkContainer"
        val textWidthLookahead = 200
        val textWidthApproach = 300
        val textHeight = 50
        var clickedCount = 0
        var reportedLayoutResult: TextLayoutResult? = null

        val text = buildAnnotatedString {
            withLink(LinkAnnotation.Clickable("rtlLink") { clickedCount++ }) {
                append("Link")
            }
        }

        rule.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(1f),
                LocalLayoutDirection provides LayoutDirection.Rtl,
            ) {
                LookaheadScope {
                    Box(
                        modifier =
                            Modifier.testTag(containerTag).layout { measurable, _ ->
                                val width =
                                    if (isLookingAhead) textWidthLookahead else textWidthApproach
                                val placeable =
                                    measurable.measure(Constraints.fixed(width, textHeight))
                                layout(placeable.width, placeable.height) { placeable.place(0, 0) }
                            }
                    ) {
                        BasicText(
                            text = text,
                            style = TextStyle(fontSize = 14.sp, textAlign = TextAlign.Start),
                            onTextLayout = { reportedLayoutResult = it },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }
        rule.waitForIdle()

        val unshiftedBounds =
            reportedLayoutResult!!.getPathForRange(0, 4).getBounds().roundToIntRect()
        // In RTL with TextAlign.Start, alignment offset is (nodeWidth - paragraphWidth) = 300 - 200
        // = 100
        val expectedOffsetX = textWidthApproach - textWidthLookahead
        val containerBounds = rule.onNodeWithTag(containerTag).fetchSemanticsNode().boundsInRoot
        val linkBounds =
            rule
                .onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.LinkTestMarker))
                .fetchSemanticsNode()
                .boundsInRoot

        assertThat(linkBounds.left - containerBounds.left)
            .isEqualTo((unshiftedBounds.left + expectedOffsetX).toFloat())

        // Click at unshifted center:
        rule.onNodeWithTag(containerTag).performTouchInput {
            click(Offset(unshiftedBounds.center.x.toFloat(), unshiftedBounds.center.y.toFloat()))
        }
        rule.waitForIdle()
        assertThat(clickedCount).isEqualTo(0)

        // Click at RTL-shifted center:
        rule.onNodeWithTag(containerTag).performTouchInput {
            click(
                Offset(
                    (unshiftedBounds.center.x + expectedOffsetX).toFloat(),
                    unshiftedBounds.center.y.toFloat(),
                )
            )
        }
        rule.waitForIdle()
        assertThat(clickedCount).isEqualTo(1)
    }

    @Test
    fun lookaheadText_placeholder_rtl_ellipsizedFirstSlot_placesRemainingSlotsAtAlignedOffsets() {
        val textWidthLookahead = 100
        val textWidthApproach = 300
        val textHeight = 80
        val placeholderSize = 20
        var reportedPlaceholderRects: List<Rect?>? = null
        var p0Placed = false
        var p1Position: Offset? = null
        var p2Position: Offset? = null

        val inlineContent =
            mapOf(
                "p0" to
                    InlineTextContent(
                        Placeholder(
                            width = 20.sp,
                            height = 20.sp,
                            placeholderVerticalAlign = PlaceholderVerticalAlign.Center,
                        )
                    ) {
                        Box(
                            modifier =
                                Modifier.fillMaxSize().onGloballyPositioned { p0Placed = true }
                        )
                    },
                "p1" to
                    InlineTextContent(
                        Placeholder(
                            width = 20.sp,
                            height = 20.sp,
                            placeholderVerticalAlign = PlaceholderVerticalAlign.Center,
                        )
                    ) {
                        Box(
                            modifier =
                                Modifier.fillMaxSize().onGloballyPositioned {
                                    p1Position = it.positionInRoot()
                                }
                        )
                    },
                "p2" to
                    InlineTextContent(
                        Placeholder(
                            width = 20.sp,
                            height = 20.sp,
                            placeholderVerticalAlign = PlaceholderVerticalAlign.Center,
                        )
                    ) {
                        Box(
                            modifier =
                                Modifier.fillMaxSize().onGloballyPositioned {
                                    p2Position = it.positionInRoot()
                                }
                        )
                    },
            )

        // Slot 0 (`p0`) spans a newline so `placeholderRects[0]` is null.
        // Slots 1 and 2 (`p1` and `p2`) stay on line 2 in RTL layout.
        val text = buildAnnotatedString {
            appendInlineContent("p0", "first\nline")
            appendInlineContent("p1", "x")
            appendInlineContent("p2", "y")
        }

        rule.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(1f),
                LocalLayoutDirection provides LayoutDirection.Rtl,
            ) {
                LookaheadScope {
                    Box(
                        modifier =
                            Modifier.layout { measurable, _ ->
                                val width =
                                    if (isLookingAhead) textWidthLookahead else textWidthApproach
                                val placeable =
                                    measurable.measure(Constraints.fixed(width, textHeight))
                                layout(placeable.width, placeable.height) { placeable.place(0, 0) }
                            }
                    ) {
                        BasicText(
                            text = text,
                            style = TextStyle(fontSize = 20.sp, textAlign = TextAlign.Center),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            inlineContent = inlineContent,
                            onTextLayout = { reportedPlaceholderRects = it.placeholderRects },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }

        rule.waitForIdle()

        assertThat(reportedPlaceholderRects).isNotNull()
        assertThat(reportedPlaceholderRects).hasSize(3)
        assertThat(reportedPlaceholderRects!![0]).isNull()
        val rect1 = reportedPlaceholderRects!![1]!!
        val rect2 = reportedPlaceholderRects!![2]!!

        // Slot 0 is not placed. Slots 1 and 2 shift by +100px for RTL Center align.
        assertThat(p0Placed).isFalse()
        assertThat(p1Position).isNotNull()
        assertThat(p2Position).isNotNull()
        assertThat(p1Position!!.x).isWithin(1f).of(rect1.left + 100f)
        assertThat(p2Position!!.x).isWithin(1f).of(rect2.left + 100f)
        assertThat(kotlin.math.abs(p2Position!!.x - p1Position!!.x))
            .isAtLeast(placeholderSize.toFloat())
    }

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    fun basicText_styleProvider_centerAligned_shiftsInLookaheadApproach() {
        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                Box(Modifier.fillMaxSize().background(Color.White)) {
                    LookaheadScope {
                        Box(
                            modifier =
                                Modifier.layout { measurable, _ ->
                                    val width = if (isLookingAhead) 100 else 300
                                    val placeable = measurable.measure(Constraints.fixed(width, 60))
                                    layout(width, 60) { placeable.place(0, 0) }
                                }
                        ) {
                            BasicText(
                                text = "I",
                                styleProvider = {
                                    setFontSize(20.sp)
                                    setTextAlign(TextAlign.Center)
                                    setColor(Color.Black)
                                },
                                modifier = Modifier.fillMaxWidth().testTag("styleProviderText"),
                            )
                        }
                    }
                }
            }
        }
        rule.waitForIdle()

        val pixelMap = rule.onNodeWithTag("styleProviderText").captureToImage().toPixelMap()
        var sumX = 0f
        var count = 0
        for (y in 0 until pixelMap.height) {
            for (x in 0 until pixelMap.width) {
                if (pixelMap[x, y] != Color.White) {
                    sumX += x
                    count++
                }
            }
        }
        assertThat(count).isGreaterThan(0)
        val avgX = sumX / count
        assertThat(avgX).isAtLeast(130f)
        assertThat(avgX).isAtMost(170f)
    }

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    fun basicText_backgroundDrawAnnotation_shiftsWithLookaheadOffset() {
        val text = buildAnnotatedString {
            append("A")
            addDrawAnnotation(BackgroundAnnotation(Color.Red), 0, 1)
        }
        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                Box(Modifier.fillMaxSize().background(Color.White)) {
                    LookaheadScope {
                        Box(
                            modifier =
                                Modifier.layout { measurable, _ ->
                                    val width = if (isLookingAhead) 100 else 300
                                    val placeable = measurable.measure(Constraints.fixed(width, 60))
                                    layout(width, 60) { placeable.place(0, 0) }
                                }
                        ) {
                            BasicText(
                                text = text,
                                style =
                                    TextStyle(
                                        fontSize = 20.sp,
                                        textAlign = TextAlign.Center,
                                        color = Color.Black,
                                    ),
                                modifier = Modifier.fillMaxWidth().testTag("drawAnnotationText"),
                            )
                        }
                    }
                }
            }
        }
        rule.waitForIdle()

        val pixelMap = rule.onNodeWithTag("drawAnnotationText").captureToImage().toPixelMap()
        var sumX = 0f
        var redCount = 0
        for (y in 0 until pixelMap.height) {
            for (x in 0 until pixelMap.width) {
                val c = pixelMap[x, y]
                if (c.red > 0.8f && c.green < 0.2f && c.blue < 0.2f) {
                    sumX += x
                    redCount++
                }
            }
        }
        assertThat(redCount).isGreaterThan(0)
        val avgRedX = sumX / redCount
        assertThat(avgRedX).isAtLeast(125f)
        assertThat(avgRedX).isAtMost(175f)
    }

    @Test
    fun basicText_linkPerfOptimizationEnabled_rtlLinkHitShiftsWithLookaheadOffset() {
        val prevLinkFlag = ComposeFoundationFlags.isLinkPerformanceOptimizationEnabled
        ComposeFoundationFlags.isLinkPerformanceOptimizationEnabled = true
        try {
            var clicked = false
            var layoutResult: TextLayoutResult? = null
            val text = buildAnnotatedString {
                withLink(LinkAnnotation.Clickable("link") { clicked = true }) { append("Click") }
            }
            rule.setContent {
                CompositionLocalProvider(
                    LocalDensity provides Density(1f),
                    LocalLayoutDirection provides LayoutDirection.Rtl,
                ) {
                    LookaheadScope {
                        Box(
                            modifier =
                                Modifier.layout { measurable, _ ->
                                    val width = if (isLookingAhead) 100 else 300
                                    val placeable = measurable.measure(Constraints.fixed(width, 60))
                                    layout(width, 60) { placeable.place(0, 0) }
                                }
                        ) {
                            BasicText(
                                text = text,
                                style = TextStyle(fontSize = 20.sp),
                                onTextLayout = { layoutResult = it },
                                modifier = Modifier.fillMaxWidth().testTag("rtlLinkPerfText"),
                            )
                        }
                    }
                }
            }
            rule.waitForIdle()

            // In RTL (default Start alignment), 100px paragraph shifts by +200px inside 300px box.
            val linkBounds = checkNotNull(layoutResult).getPathForRange(0, text.length).getBounds()
            val unshiftedCenter = linkBounds.center
            rule.onNodeWithTag("rtlLinkPerfText").performTouchInput { click(unshiftedCenter) }
            rule.waitForIdle()
            assertThat(clicked).isFalse()

            rule.onNodeWithTag("rtlLinkPerfText").performTouchInput {
                click(Offset(unshiftedCenter.x + 200f, unshiftedCenter.y))
            }
            rule.waitForIdle()
            assertThat(clicked).isTrue()
        } finally {
            ComposeFoundationFlags.isLinkPerformanceOptimizationEnabled = prevLinkFlag
        }
    }

    @Test
    fun lookaheadText_annotatedString_movedOutOfLookaheadScope_reWrapsToNewConstraints() {
        var inLookaheadScope by mutableStateOf(true)
        var layoutResult: TextLayoutResult? = null
        val text = buildAnnotatedString { append("aaaa bbbb") }

        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                val movableText = remember {
                    movableContentOf {
                        BasicText(
                            text = text,
                            style = TextStyle(fontSize = 20.sp, fontFamily = TEST_FONT_FAMILY),
                            onTextLayout = { layoutResult = it },
                        )
                    }
                }
                if (inLookaheadScope) {
                    LookaheadScope {
                        Box(
                            modifier =
                                Modifier.layout { measurable, _ ->
                                    val placeable = measurable.measure(Constraints(maxWidth = 200))
                                    layout(placeable.width, placeable.height) {
                                        placeable.place(0, 0)
                                    }
                                }
                        ) {
                            movableText()
                        }
                    }
                } else {
                    Box(
                        modifier =
                            Modifier.layout { measurable, _ ->
                                val placeable = measurable.measure(Constraints(maxWidth = 80))
                                layout(placeable.width, placeable.height) { placeable.place(0, 0) }
                            }
                    ) {
                        movableText()
                    }
                }
            }
        }
        rule.waitForIdle()

        val initialResult = checkNotNull(layoutResult)
        assertThat(initialResult.lineCount).isEqualTo(1)
        assertThat(initialResult.size.width).isGreaterThan(80)

        inLookaheadScope = false
        rule.waitForIdle()

        val movedResult = checkNotNull(layoutResult)
        assertThat(movedResult.lineCount).isGreaterThan(1)
        assertThat(movedResult.size.width).isAtMost(80)
    }

    @Test
    fun lookaheadText_simpleString_movedOutOfLookaheadScope_reWrapsToNewConstraints() {
        var inLookaheadScope by mutableStateOf(true)
        var measuredSize = IntSize.Zero

        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                val movableText = remember {
                    movableContentOf {
                        // Omit onTextLayout so BasicText uses TextStringSimpleNode.
                        BasicText(
                            text = "aaaa bbbb",
                            style = TextStyle(fontSize = 20.sp, fontFamily = TEST_FONT_FAMILY),
                            modifier =
                                Modifier.onGloballyPositioned { coordinates ->
                                    measuredSize = coordinates.size
                                },
                        )
                    }
                }
                if (inLookaheadScope) {
                    LookaheadScope {
                        Box(
                            modifier =
                                Modifier.layout { measurable, _ ->
                                    val placeable = measurable.measure(Constraints(maxWidth = 200))
                                    layout(placeable.width, placeable.height) {
                                        placeable.place(0, 0)
                                    }
                                }
                        ) {
                            movableText()
                        }
                    }
                } else {
                    Box(
                        modifier =
                            Modifier.layout { measurable, _ ->
                                val placeable = measurable.measure(Constraints(maxWidth = 80))
                                layout(placeable.width, placeable.height) { placeable.place(0, 0) }
                            }
                    ) {
                        movableText()
                    }
                }
            }
        }
        rule.waitForIdle()

        val singleLineSize = measuredSize
        assertThat(singleLineSize.width).isGreaterThan(80)
        assertThat(singleLineSize.height).isGreaterThan(0)

        inLookaheadScope = false
        rule.waitForIdle()

        assertThat(measuredSize.width).isAtMost(80)
        assertThat(measuredSize.height).isAtLeast(singleLineSize.height * 2)
    }

    @Test
    @Suppress("UnusedBoxWithConstraintsScope") // Subcomposition reproduces the detached update.
    fun lookaheadText_selectable_movedWithStyleChange_doesNotCrash() {
        var inFirstParent by mutableStateOf(true)
        var fontSize by mutableStateOf(20.sp)
        var layoutResult: TextLayoutResult? = null

        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                val movableText = remember {
                    movableContentOf {
                        // The subcomposition makes the move update the text's modifier before the
                        // text is reattached.
                        BoxWithConstraints {
                            SelectionContainer {
                                BasicText(
                                    text = "aaaa bbbb",
                                    modifier = Modifier.testTag("text"),
                                    style =
                                        TextStyle(
                                            fontSize = fontSize,
                                            fontFamily = TEST_FONT_FAMILY,
                                        ),
                                    onTextLayout = { layoutResult = it },
                                )
                            }
                        }
                    }
                }
                LookaheadScope {
                    if (inFirstParent) {
                        Box { movableText() }
                    } else {
                        Box(Modifier.fillMaxWidth()) { movableText() }
                    }
                }
            }
        }
        rule.waitForIdle()
        assertThat(checkNotNull(layoutResult).layoutInput.style.fontSize).isEqualTo(20.sp)

        // Change the style and move the text in the same frame.
        rule.runOnIdle {
            fontSize = 30.sp
            inFirstParent = false
        }
        rule.waitForIdle()

        assertThat(checkNotNull(layoutResult).layoutInput.style.fontSize).isEqualTo(30.sp)
        // If the text node's update() reads a composition local during the move, attach() fails
        // but the text is still visible. The failure surfaces when the composition is disposed.
        rule.onNodeWithTag("text").assertIsDisplayed()
    }

    @Test
    fun lookaheadText_annotatedString_deactivatedAndReusedWithSameConstraints_retainsLookaheadState() {
        var active by mutableStateOf(true)
        var reuseKey by mutableStateOf(0)
        var approachMaxWidth by mutableStateOf(200)
        var layoutCount = 0
        var layoutResult: TextLayoutResult? = null
        val text = buildAnnotatedString { append("aaaa bbbb") }
        val style = TextStyle(fontSize = 20.sp, fontFamily = TEST_FONT_FAMILY)
        val onTextLayout: (TextLayoutResult) -> Unit = {
            layoutCount++
            layoutResult = it
        }
        val boxModifier = Modifier.layout { measurable, _ ->
            val maxWidth = if (isLookingAhead) 200 else approachMaxWidth
            val placeable = measurable.measure(Constraints(maxWidth = maxWidth))
            layout(placeable.width, placeable.height) { placeable.place(0, 0) }
        }

        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                LookaheadScope {
                    ReusableContentHost(active = active) {
                        ReusableContent(reuseKey) {
                            Box(modifier = boxModifier) {
                                BasicText(
                                    text = text,
                                    style = style,
                                    onTextLayout = onTextLayout,
                                )
                            }
                        }
                    }
                }
            }
        }
        rule.waitForIdle()

        val initialResult = checkNotNull(layoutResult)
        assertThat(initialResult.lineCount).isEqualTo(1)
        assertThat(initialResult.size.width).isGreaterThan(80)
        assertThat(layoutCount).isEqualTo(1)

        // Deactivate the node (triggers onDetach), then reactivate/reuse with identical
        // text, style, and constraints.
        active = false
        rule.waitForIdle()

        active = true
        reuseKey = 1
        rule.waitForIdle()

        // Shrink approach constraints while lookahead constraints stay at 200.
        // Lookahead state must still be active so text does not re-wrap to approach constraints.
        approachMaxWidth = 80
        rule.waitForIdle()

        val approachResult = checkNotNull(layoutResult)
        assertThat(approachResult.lineCount).isEqualTo(1)
        assertThat(approachResult.size.width).isGreaterThan(80)
        assertThat(layoutCount).isEqualTo(1)
    }

    @Test
    fun lookaheadText_simpleString_deactivatedAndReusedWithSameConstraints_retainsLookaheadState() {
        var active by mutableStateOf(true)
        var reuseKey by mutableStateOf(0)
        var approachMaxWidth by mutableStateOf(200)
        var measuredSize = IntSize.Zero
        val style = TextStyle(fontSize = 20.sp, fontFamily = TEST_FONT_FAMILY)
        val boxModifier = Modifier.layout { measurable, _ ->
            val maxWidth = if (isLookingAhead) 200 else approachMaxWidth
            val placeable = measurable.measure(Constraints(maxWidth = maxWidth))
            layout(placeable.width, placeable.height) { placeable.place(0, 0) }
        }
        val textModifier = Modifier.onGloballyPositioned { coordinates ->
            measuredSize = coordinates.size
        }

        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                LookaheadScope {
                    ReusableContentHost(active = active) {
                        ReusableContent(reuseKey) {
                            Box(modifier = boxModifier) {
                                // Omit onTextLayout so BasicText uses TextStringSimpleNode.
                                BasicText(
                                    text = "aaaa bbbb",
                                    style = style,
                                    modifier = textModifier,
                                )
                            }
                        }
                    }
                }
            }
        }
        rule.waitForIdle()

        val singleLineSize = measuredSize
        assertThat(singleLineSize.width).isGreaterThan(80)
        assertThat(singleLineSize.height).isGreaterThan(0)

        active = false
        rule.waitForIdle()

        active = true
        reuseKey = 1
        rule.waitForIdle()

        approachMaxWidth = 80
        rule.waitForIdle()

        // Approach constraints constrain the box width to 80, while the text layout stays
        // single-line at lookahead width 200 (height must remain single-line).
        assertThat(measuredSize.width).isAtMost(80)
        assertThat(measuredSize.height).isEqualTo(singleLineSize.height)
    }

    @Test
    fun lookaheadText_deactivatedAndMovedOutBeforeReuse_reWrapsToNewConstraints() {
        var inLookaheadScope by mutableStateOf(true)
        var showSlot by mutableStateOf(true)
        var slotId by mutableStateOf(0)
        var layoutResult: TextLayoutResult? = null
        val text = buildAnnotatedString { append("aaaa bbbb") }

        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                val movableSubcompose = remember {
                    movableContentOf {
                        val subcomposeState = remember {
                            SubcomposeLayoutState(SubcomposeSlotReusePolicy(1))
                        }
                        SubcomposeLayout(subcomposeState) { constraints ->
                            val placeables =
                                if (showSlot) {
                                    subcompose(slotId) {
                                            BasicText(
                                                text = text,
                                                style =
                                                    TextStyle(
                                                        fontSize = 20.sp,
                                                        fontFamily = TEST_FONT_FAMILY,
                                                    ),
                                                onTextLayout = { layoutResult = it },
                                            )
                                        }
                                        .map { it.measure(constraints) }
                                } else {
                                    emptyList()
                                }
                            val width = placeables.maxOfOrNull { it.width } ?: 0
                            val height = placeables.maxOfOrNull { it.height } ?: 0
                            layout(width, height) { placeables.forEach { it.place(0, 0) } }
                        }
                    }
                }
                if (inLookaheadScope) {
                    LookaheadScope {
                        Box(
                            modifier =
                                Modifier.layout { measurable, _ ->
                                    val placeable = measurable.measure(Constraints(maxWidth = 200))
                                    layout(placeable.width, placeable.height) {
                                        placeable.place(0, 0)
                                    }
                                }
                        ) {
                            movableSubcompose()
                        }
                    }
                } else {
                    Box(
                        modifier =
                            Modifier.layout { measurable, _ ->
                                val placeable = measurable.measure(Constraints(maxWidth = 80))
                                layout(placeable.width, placeable.height) { placeable.place(0, 0) }
                            }
                    ) {
                        movableSubcompose()
                    }
                }
            }
        }
        rule.waitForIdle()

        val initialResult = checkNotNull(layoutResult)
        assertThat(initialResult.lineCount).isEqualTo(1)
        assertThat(initialResult.size.width).isGreaterThan(80)

        // Deactivate the slot into SubcomposeLayout's reuse pool inside LookaheadScope.
        showSlot = false
        rule.waitForIdle()

        // Move the SubcomposeLayout (with the deactivated text node in its pool) out of
        // LookaheadScope, then reuse that slot with a new slotId outside LookaheadScope.
        inLookaheadScope = false
        rule.waitForIdle()

        slotId = 1
        showSlot = true
        rule.waitForIdle()

        val movedResult = checkNotNull(layoutResult)
        assertThat(movedResult.lineCount).isGreaterThan(1)
        assertThat(movedResult.size.width).isAtMost(80)
    }

    @Test
    fun nonLookaheadText_deactivatedAndReusedWithSameConstraints_doesNotRemeasure() {
        var active by mutableStateOf(true)
        var reuseKey by mutableStateOf(0)
        var annotatedMeasureCount = 0
        var simpleMeasureCount = 0
        val text = buildAnnotatedString { append("aaaa bbbb") }
        val style = TextStyle(fontSize = 20.sp, fontFamily = TEST_FONT_FAMILY)
        val onTextLayout: (TextLayoutResult) -> Unit = {}
        val annotatedModifier = Modifier.layout { measurable, constraints ->
            annotatedMeasureCount++
            val placeable = measurable.measure(constraints)
            layout(placeable.width, placeable.height) { placeable.place(0, 0) }
        }
        val simpleModifier = Modifier.layout { measurable, constraints ->
            simpleMeasureCount++
            val placeable = measurable.measure(constraints)
            layout(placeable.width, placeable.height) { placeable.place(0, 0) }
        }

        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                ReusableContentHost(active = active) {
                    ReusableContent(reuseKey) {
                        Box {
                            BasicText(
                                text = text,
                                style = style,
                                onTextLayout = onTextLayout,
                                modifier = annotatedModifier,
                            )
                            BasicText(
                                text = "aaaa bbbb",
                                style = style,
                                modifier = simpleModifier,
                            )
                        }
                    }
                }
            }
        }
        rule.waitForIdle()

        assertThat(annotatedMeasureCount).isEqualTo(1)
        assertThat(simpleMeasureCount).isEqualTo(1)

        active = false
        rule.waitForIdle()

        active = true
        reuseKey = 1
        rule.waitForIdle()

        assertThat(annotatedMeasureCount).isEqualTo(1)
        assertThat(simpleMeasureCount).isEqualTo(1)
    }
}
