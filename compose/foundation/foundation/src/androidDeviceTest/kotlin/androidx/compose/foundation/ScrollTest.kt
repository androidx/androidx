/*
 * Copyright 2019 The Android Open Source Project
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
package androidx.compose.foundation

import android.os.Handler
import android.os.Looper
import androidx.annotation.RequiresApi
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.Orientation.Horizontal
import androidx.compose.foundation.gestures.Orientation.Vertical
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.contextmenu.test.assertNotNull
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.testutils.assertPixels
import androidx.compose.testutils.assertShape
import androidx.compose.testutils.first
import androidx.compose.testutils.toList
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.layout.IntrinsicMeasurable
import androidx.compose.ui.layout.IntrinsicMeasureScope
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutModifier
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.OnRemeasuredModifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.platform.InspectableValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.isDebugInspectorInfoEnabled
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.LayoutDirection.Ltr
import androidx.compose.ui.unit.LayoutDirection.Rtl
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.test.filters.LargeTest
import androidx.test.filters.MediumTest
import androidx.test.filters.SdkSuppress
import androidx.testutils.AnimationDurationScaleRule
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

@MediumTest
@RunWith(Parameterized::class)
class ScrollTest(private val config: Config) {

    data class Config(val orientation: Orientation, val layoutDirection: LayoutDirection)

    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun data(): List<Config> =
            listOf(
                // Don't need to check both directions for vertical scrolling.
                Config(Vertical, Ltr),
                Config(Horizontal, Ltr),
                Config(Horizontal, Rtl),
            )
    }

    @get:Rule val rule = createComposeRule()

    private val scrollerTag = "ScrollerTest"

    private val defaultCrossAxisSize = 45
    private val defaultMainAxisSize = 40
    private val defaultCellSize = 5
    private val colors =
        listOf(
            Color(red = 0xFF, green = 0, blue = 0, alpha = 0xFF),
            Color(red = 0xFF, green = 0xA5, blue = 0, alpha = 0xFF),
            Color(red = 0xFF, green = 0xFF, blue = 0, alpha = 0xFF),
            Color(red = 0xA5, green = 0xFF, blue = 0, alpha = 0xFF),
            Color(red = 0, green = 0xFF, blue = 0, alpha = 0xFF),
            Color(red = 0, green = 0xFF, blue = 0xA5, alpha = 0xFF),
            Color(red = 0, green = 0, blue = 0xFF, alpha = 0xFF),
            Color(red = 0xA5, green = 0, blue = 0xFF, alpha = 0xFF),
        )

    @get:Rule
    val animationScaleRule: AnimationDurationScaleRule =
        AnimationDurationScaleRule.createForAllTests(1f)

    private lateinit var scope: CoroutineScope

    @Composable
    private fun ExtractCoroutineScope() {
        val actualScope = rememberCoroutineScope()
        SideEffect { scope = actualScope }
    }

    @Before
    fun before() {
        isDebugInspectorInfoEnabled = true
    }

    @After
    fun after() {
        isDebugInspectorInfoEnabled = false
    }

    @SdkSuppress(minSdkVersion = 26)
    @Test
    fun smallContent() {
        val size = 40

        composeScroller(mainAxisSize = size)

        validateScroller(mainAxis = size)
    }

    @Test
    fun smallContent_Unscrollable() {
        val scrollState = ScrollState(initial = 0)

        composeScroller(scrollState)

        rule.runOnIdle { assertTrue(scrollState.maxValue == 0) }
    }

    @SdkSuppress(minSdkVersion = 26)
    @Test
    fun largeContent_NoScroll() {
        val size = 30

        composeScroller(mainAxisSize = size)

        validateScroller(mainAxis = size)
    }

    @SdkSuppress(minSdkVersion = 26)
    @Test
    fun largeContent_ScrollToEnd() {
        val scrollState = ScrollState(initial = 0)
        val size = 30
        val scrollDistance = 10

        composeScroller(scrollState, mainAxisSize = size)

        validateScroller(mainAxis = size)

        rule.waitForIdle()
        assertEquals(scrollDistance, scrollState.maxValue)
        scope.launch { scrollState.scrollTo(scrollDistance) }

        validateScroller(offset = scrollDistance, mainAxis = size)
    }

    @SdkSuppress(minSdkVersion = 26)
    @Test
    fun reversed() {
        val scrollState = ScrollState(initial = 0)
        val size = 30
        val expectedOffset = defaultCellSize * colors.size - size

        composeScroller(scrollState, mainAxisSize = size, isReversed = true)

        validateScroller(offset = expectedOffset, mainAxis = size)
    }

    @SdkSuppress(minSdkVersion = 26)
    @Test
    fun largeContent_Reversed_ScrollToEnd() {
        val scrollState = ScrollState(initial = 0)
        val size = 20
        val scrollDistance = 10
        val expectedOffset = defaultCellSize * colors.size - size - scrollDistance

        composeScroller(scrollState, mainAxisSize = size, isReversed = true)

        scope.launch { scrollState.scrollTo(scrollDistance) }

        validateScroller(offset = expectedOffset, mainAxis = size)
    }

    @Test
    fun scrollTo_scrollForward() {
        createScrollableContent()

        rule.onNodeWithText("50").assertIsNotDisplayed().performScrollTo().assertIsDisplayed()
    }

    @Test
    fun reversed_scrollTo_scrollForward() {
        createScrollableContent(isReversed = true)

        rule.onNodeWithText("50").assertIsNotDisplayed().performScrollTo().assertIsDisplayed()
    }

    @Test
    fun scrollTo_scrollBack() {
        createScrollableContent()

        rule.onNodeWithText("50").assertIsNotDisplayed().performScrollTo().assertIsDisplayed()

        rule.onNodeWithText("20").assertIsNotDisplayed().performScrollTo().assertIsDisplayed()
    }

    @Test
    @LargeTest
    fun swipeForward_swipeBackward() {
        swipeScrollerAndBack(
            isVertical = config.orientation == Vertical,
            isRtl = config.layoutDirection == Rtl,
            firstSwipe = { configAwareSwipe(forward = true) },
            secondSwipe = { configAwareSwipe(forward = false) },
        )
    }

    @Test
    fun scroller_coerce_whenScrollTo() {
        val scrollState = ScrollState(initial = 0)

        fun scrollBy(delta: Float) {
            scope.launch { scrollState.scrollBy(delta) }
            rule.waitForIdle()
        }

        fun scrollTo(position: Int) {
            scope.launch { scrollState.scrollTo(position) }
            rule.waitForIdle()
        }

        createScrollableContent(
            isVertical = config.orientation == Vertical,
            scrollState = scrollState,
        )

        rule.waitForIdle()
        assertThat(scrollState.value).isEqualTo(0)
        assertThat(scrollState.maxValue).isGreaterThan(0)

        scrollBy(-100f)
        assertThat(scrollState.value).isEqualTo(0)

        scrollBy(-100f)
        assertThat(scrollState.value).isEqualTo(0)

        scrollTo(scrollState.maxValue)
        assertThat(scrollState.value).isEqualTo(scrollState.maxValue)

        scrollTo(scrollState.maxValue + 1000)
        assertThat(scrollState.value).isEqualTo(scrollState.maxValue)

        scrollBy(100f)
        assertThat(scrollState.value).isEqualTo(scrollState.maxValue)
    }

    @Test
    fun largeContent_coerceWhenMaxChanges() {
        val scrollState = ScrollState(initial = 0)
        val itemCount = mutableStateOf(100)

        createScrollableContent(scrollState = scrollState, itemCount = { itemCount.value })

        rule.waitForIdle()
        assertThat(scrollState.value).isEqualTo(0)
        assertThat(scrollState.maxValue).isGreaterThan(0)
        val max = scrollState.maxValue

        scope.launch { scrollState.scrollTo(max) }
        rule.waitForIdle()
        itemCount.value -= 2

        rule.waitForIdle()
        val newMax = scrollState.maxValue
        assertThat(newMax).isLessThan(max)
        assertThat(scrollState.value).isEqualTo(newMax)
    }

    @Test
    fun scroller_coerce_whenScrollSmoothTo() {
        val scrollState = ScrollState(initial = 0)

        fun animateScrollTo(delta: Int) {
            scope.launch { scrollState.animateScrollTo(delta) }
            rule.waitForIdle()
        }

        fun animateScrollBy(delta: Float) {
            scope.launch { scrollState.animateScrollBy(delta) }
            rule.waitForIdle()
        }

        createScrollableContent(scrollState = scrollState)

        rule.waitForIdle()
        assertThat(scrollState.value).isEqualTo(0)
        assertThat(scrollState.maxValue).isGreaterThan(0)
        val max = scrollState.maxValue

        animateScrollTo(-100)
        assertThat(scrollState.value).isEqualTo(0)

        animateScrollBy(-100f)
        assertThat(scrollState.value).isEqualTo(0)

        animateScrollTo(scrollState.maxValue)
        assertThat(scrollState.value).isEqualTo(max)

        animateScrollTo(scrollState.maxValue + 1000)
        assertThat(scrollState.value).isEqualTo(max)

        animateScrollBy(100f)
        assertThat(scrollState.value).isEqualTo(max)
    }

    @Test
    fun scroller_whenFling_stopsByTouchDown() {
        rule.mainClock.autoAdvance = false
        val scrollState = ScrollState(initial = 0)

        createScrollableContent(scrollState = scrollState)

        assertThat(scrollState.value).isEqualTo(0)
        assertThat(scrollState.isScrollInProgress).isEqualTo(false)

        rule.onNodeWithTag(scrollerTag).performTouchInput { configAwareSwipe() }

        assertThat(scrollState.isScrollInProgress).isEqualTo(true)
        val scrollAtFlingStart = scrollState.value

        // Let the fling run for a bit
        rule.mainClock.advanceTimeBy(100)

        // Interrupt the fling
        val scrollWhenInterruptFling = scrollState.value
        assertThat(scrollWhenInterruptFling).isGreaterThan(scrollAtFlingStart)
        rule.onNodeWithTag(scrollerTag).performTouchInput { down(center) }

        // The fling has been stopped:
        rule.mainClock.advanceTimeBy(100)
        assertThat(scrollState.value).isEqualTo(scrollWhenInterruptFling)
    }

    @Test
    fun scroller_restoresScrollerPosition() {
        val restorationTester = StateRestorationTester(rule)
        var scrollState: ScrollState? = null

        restorationTester.setContent {
            ExtractCoroutineScope()
            val actualState = rememberScrollState()
            SideEffect { scrollState = actualState }
            val content = @Composable { repeat(50) { Box(Modifier.size(100.dp)) } }
            when (config.orientation) {
                Vertical -> {
                    Column(Modifier.verticalScroll(actualState)) { content() }
                }
                Horizontal -> {
                    CompositionLocalProvider(LocalLayoutDirection provides config.layoutDirection) {
                        Row(Modifier.horizontalScroll(actualState)) { content() }
                    }
                }
            }
        }

        rule.waitForIdle()
        scope.launch { scrollState!!.scrollTo(70) }
        rule.waitForIdle()
        scrollState = null

        restorationTester.emulateSavedInstanceStateRestore()

        rule.runOnIdle { assertThat(scrollState!!.value).isEqualTo(70) }
    }

    @Test
    fun scroller_semanticsScroll_isAnimated() {
        rule.mainClock.autoAdvance = false
        val scrollState = ScrollState(initial = 0)

        createScrollableContent(scrollState = scrollState)

        rule.waitForIdle()
        assertThat(scrollState.value).isEqualTo(0)
        assertThat(scrollState.maxValue).isGreaterThan(100) // If this fails, just add more items

        rule.onNodeWithTag(scrollerTag).performSemanticsAction(SemanticsActions.ScrollBy) {
            when (config.orientation) {
                Vertical -> {
                    val _ = it(0f, 100f)
                }
                Horizontal -> {
                    val _ = it(100f, 0f)
                }
            }
        }

        // We haven't advanced time yet, make sure it's still zero
        assertThat(scrollState.value).isEqualTo(0)

        // Advance and make sure we're partway through
        // Note that we need two frames for the animation to actually happen
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeByFrame()
        assertThat(scrollState.value).isGreaterThan(0)
        assertThat(scrollState.value).isLessThan(100)

        // Finish the scroll, make sure we're at the target
        rule.mainClock.advanceTimeBy(5000)
        assertThat(scrollState.value).isEqualTo(100)
    }

    @Test
    fun scroller_semanticsScrollByOffset_isAnimated() {
        rule.mainClock.autoAdvance = false
        val scrollState = ScrollState(initial = 0)

        createScrollableContent(scrollState = scrollState)

        rule.waitForIdle()
        assertThat(scrollState.value).isEqualTo(0)
        assertThat(scrollState.maxValue).isGreaterThan(100) // If this fails, just add more items

        val action =
            rule
                .onNodeWithTag(scrollerTag)
                .fetchSemanticsNode()
                .config[SemanticsActions.ScrollByOffset]
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            when (config.orientation) {
                Vertical -> {
                    val _ = action(Offset(0f, 100f))
                }
                Horizontal -> {
                    val _ = action(Offset(100f, 0f))
                }
            }
        }

        // We haven't advanced time yet, make sure it's still zero
        assertThat(scrollState.value).isEqualTo(0)

        // Advance and make sure we're partway through
        // Note that we need two frames for the animation to actually happen
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeByFrame()
        assertThat(scrollState.value).isGreaterThan(0)
        assertThat(scrollState.value).isLessThan(100)

        // Finish the scroll, make sure we're at the target
        rule.mainClock.advanceTimeBy(5000)
        assertThat(scrollState.value).isEqualTo(100)
    }

    @Test
    fun scroller_semanticsScrollByOffset_returnsConsumedScroll() {
        val scrollState = ScrollState(initial = 0)
        var consumedScroll = Offset.Unspecified

        createScrollableContent(scrollState = scrollState)

        rule.waitForIdle()
        assertThat(scrollState.value).isEqualTo(0)
        assertThat(scrollState.maxValue).isGreaterThan(100) // If this fails, just add more items

        val action =
            rule
                .onNodeWithTag(scrollerTag)
                .fetchSemanticsNode()
                .config[SemanticsActions.ScrollByOffset]

        scope.launch {
            consumedScroll =
                when (config.orientation) {
                    Vertical -> action(Offset(0f, 100f))
                    Horizontal -> action(Offset(100f, 0f))
                }
        }
        rule.runOnIdle {
            assertThat(consumedScroll)
                .isEqualTo(
                    when (config.orientation) {
                        Vertical -> Offset(0f, 100f)
                        Horizontal -> Offset(100f, 0f)
                    }
                )
        }

        // Try to scroll again, only consume part.
        val expectedConsumed = scrollState.maxValue - scrollState.value
        val impossibleScrollRequest = scrollState.maxValue + 10f
        // b/330698760
        scope.launch(DisableAnimationMotionDurationScale) {
            consumedScroll =
                when (config.orientation) {
                    Vertical -> action(Offset(0f, impossibleScrollRequest))
                    Horizontal -> action(Offset(impossibleScrollRequest, 0f))
                }
        }
        rule.runOnIdle {
            assertThat(consumedScroll)
                .isEqualTo(
                    when (config.orientation) {
                        Vertical -> Offset(0f, expectedConsumed.toFloat())
                        Horizontal -> Offset(expectedConsumed.toFloat(), 0f)
                    }
                )
        }
    }

    @Test
    fun scroller_touchInputEnabled_shouldHaveSemanticsInfo() {
        val scrollState = ScrollState(initial = 0)
        val scrollNode = rule.onNodeWithTag(scrollerTag)
        createScrollableContent(scrollState = scrollState)
        val yScrollState =
            scrollNode
                .fetchSemanticsNode()
                .config
                .getOrNull(
                    when (config.orientation) {
                        Vertical -> SemanticsProperties.VerticalScrollAxisRange
                        Horizontal -> SemanticsProperties.HorizontalScrollAxisRange
                    }
                )

        scrollNode.performTouchInput { configAwareSwipe() }

        assertThat(yScrollState?.value?.invoke()).isEqualTo(scrollState.value)
    }

    @Test
    fun scroller_touchInputDisabled_shouldHaveSemanticsInfo() {
        val scrollState = ScrollState(initial = 0)
        val scrollNode = rule.onNodeWithTag(scrollerTag)
        createScrollableContent(scrollState = scrollState, touchInputEnabled = false)
        val scrollSemantics =
            scrollNode
                .fetchSemanticsNode()
                .config
                .getOrNull(
                    when (config.orientation) {
                        Vertical -> SemanticsProperties.VerticalScrollAxisRange
                        Horizontal -> SemanticsProperties.HorizontalScrollAxisRange
                    }
                )

        scrollNode.performTouchInput { configAwareSwipe() }

        assertThat(scrollSemantics?.value?.invoke()).isEqualTo(scrollState.value)
    }

    @Test
    fun overscrollWithOverscrollEnabled() {
        animationScaleRule.setAnimationDurationScale(1f)

        val containerSize = with(rule.density) { 100.toDp() }
        val contentSize = with(rule.density) { 110.toDp() }
        val scrollState = ScrollState(initial = 0)
        rule.setContent {
            Box {
                Box(Modifier.size(containerSize, containerSize)) {
                    when (config.orientation) {
                        Vertical -> {
                            Column(
                                Modifier.testTag(scrollerTag).verticalScroll(state = scrollState)
                            ) {
                                Box(Modifier.height(contentSize).fillMaxWidth())
                            }
                        }
                        Horizontal -> {
                            CompositionLocalProvider(
                                LocalLayoutDirection provides config.layoutDirection
                            ) {
                                Row(
                                    Modifier.testTag(scrollerTag)
                                        .horizontalScroll(state = scrollState)
                                ) {
                                    Box(Modifier.width(contentSize).fillMaxHeight())
                                }
                            }
                        }
                    }
                }
            }
        }

        rule.onNodeWithTag(scrollerTag).performTouchInput { configAwareSwipe() }

        rule.runOnIdle { assertThat(scrollState.value).isEqualTo(10) }
    }

    @Test
    fun testInspectorValue_withoutOverscrollParameter() {
        val state = ScrollState(initial = 0)
        rule.setContent {
            val modifiers =
                when (config.orientation) {
                    Vertical -> Modifier.verticalScroll(state)
                    Horizontal -> Modifier.horizontalScroll(state)
                }.toList()

            val clip = modifiers[0] as InspectableValue
            val scrollableArea = modifiers[1] as InspectableValue
            val scroll = modifiers[2] as InspectableValue

            assertThat(clip.nameFallback).isEqualTo("graphicsLayer")

            assertThat(scrollableArea.nameFallback).isEqualTo("scrollableArea")
            assertThat(scrollableArea.valueOverride).isNull()
            assertThat(scrollableArea.inspectableElements.map { it.name }.asIterable())
                .containsExactly(
                    "state",
                    "orientation",
                    "enabled",
                    "reverseScrolling",
                    "flingBehavior",
                    "interactionSource",
                    "bringIntoViewSpec",
                )
                .inOrder()

            assertThat(scroll.nameFallback).isEqualTo("scroll")
            assertThat(scroll.valueOverride).isNull()
            assertThat(scroll.inspectableElements.map { it.name }.asIterable())
                .containsExactly("state", "reverseScrolling", "isVertical")
        }
    }

    @Test
    fun testInspectorValue_withOverscrollParameter() {
        val state = ScrollState(initial = 0)
        rule.setContent {
            val modifiers =
                when (config.orientation) {
                    Vertical -> Modifier.verticalScroll(state, overscrollEffect = null)
                    Horizontal -> Modifier.horizontalScroll(state, overscrollEffect = null)
                }.toList()

            val clip = modifiers[0] as InspectableValue
            val scrollableArea = modifiers[1] as InspectableValue
            val scroll = modifiers[2] as InspectableValue

            assertThat(clip.nameFallback).isEqualTo("graphicsLayer")

            assertThat(scrollableArea.nameFallback).isEqualTo("scrollableArea")
            assertThat(scrollableArea.valueOverride).isNull()
            assertThat(scrollableArea.inspectableElements.map { it.name }.asIterable())
                .containsExactly(
                    "state",
                    "orientation",
                    "overscrollEffect",
                    "enabled",
                    "reverseScrolling",
                    "flingBehavior",
                    "interactionSource",
                    "bringIntoViewSpec",
                )
                .inOrder()

            assertThat(scroll.nameFallback).isEqualTo("scroll")
            assertThat(scroll.valueOverride).isNull()
            assertThat(scroll.inspectableElements.map { it.name }.asIterable())
                .containsExactly("state", "reverseScrolling", "isVertical")
        }
    }

    @SdkSuppress(minSdkVersion = 26)
    @Test
    fun doesNotClipOverdraw() {
        rule.setContent {
            val scrollState = rememberScrollState(20)
            Box(Modifier.size(60.dp).testTag("container").background(Color.Gray)) {
                val content =
                    @Composable { repeat(4) { Box(Modifier.size(20.dp).drawOutsideOfBounds()) } }
                when (config.orientation) {
                    Vertical -> {
                        Column(Modifier.padding(20.dp).fillMaxSize().verticalScroll(scrollState)) {
                            content()
                        }
                    }
                    Horizontal -> {
                        CompositionLocalProvider(
                            LocalLayoutDirection provides config.layoutDirection
                        ) {
                            Row(
                                Modifier.padding(20.dp).fillMaxSize().horizontalScroll(scrollState)
                            ) {
                                content()
                            }
                        }
                    }
                }
            }
        }

        val (horizontalPadding, verticalPadding) =
            when (config.orientation) {
                Vertical -> Pair(0.dp, 20.dp)
                Horizontal -> Pair(20.dp, 0.dp)
            }

        rule
            .onNodeWithTag("container")
            .captureToImage()
            .assertShape(
                density = rule.density,
                shape = RectangleShape,
                shapeColor = Color.Red,
                backgroundColor = Color.Gray,
                horizontalPadding = horizontalPadding,
                verticalPadding = verticalPadding,
            )
    }

    @Test
    fun intrinsicMeasurements() =
        with(rule.density) {
            rule.setContent {
                Layout(
                    content = {
                        CompositionLocalProvider(
                            LocalLayoutDirection provides config.layoutDirection
                        ) {
                            Layout(
                                content = {},
                                modifier =
                                    when (config.orientation) {
                                        Vertical -> Modifier.verticalScroll(rememberScrollState())
                                        Horizontal ->
                                            Modifier.horizontalScroll(rememberScrollState())
                                    },
                                object : MeasurePolicy {
                                    override fun MeasureScope.measure(
                                        measurables: List<Measurable>,
                                        constraints: Constraints,
                                    ) = layout(0, 0) {}

                                    override fun IntrinsicMeasureScope.minIntrinsicWidth(
                                        measurables: List<IntrinsicMeasurable>,
                                        height: Int,
                                    ) = 10.dp.roundToPx()

                                    override fun IntrinsicMeasureScope.minIntrinsicHeight(
                                        measurables: List<IntrinsicMeasurable>,
                                        width: Int,
                                    ) = 20.dp.roundToPx()

                                    override fun IntrinsicMeasureScope.maxIntrinsicWidth(
                                        measurables: List<IntrinsicMeasurable>,
                                        height: Int,
                                    ) = 30.dp.roundToPx()

                                    override fun IntrinsicMeasureScope.maxIntrinsicHeight(
                                        measurables: List<IntrinsicMeasurable>,
                                        width: Int,
                                    ) = 40.dp.roundToPx()
                                },
                            )
                        }
                    }
                ) { measurables, _ ->
                    val measurable = measurables.first()
                    assertEquals(
                        10.dp.roundToPx(),
                        measurable.minIntrinsicWidth(Constraints.Infinity),
                    )
                    assertEquals(
                        20.dp.roundToPx(),
                        measurable.minIntrinsicHeight(Constraints.Infinity),
                    )
                    assertEquals(
                        30.dp.roundToPx(),
                        measurable.maxIntrinsicWidth(Constraints.Infinity),
                    )
                    assertEquals(
                        40.dp.roundToPx(),
                        measurable.maxIntrinsicHeight(Constraints.Infinity),
                    )
                    layout(0, 0) {}
                }
            }
            rule.waitForIdle()
        }

    @Test
    fun scrollStateMaxValue_changesOnResize_beforePlacement() {
        val maxScrollValues = mutableListOf<Int>()

        rule.setContent {
            val scrollState = rememberScrollState()

            DisposableEffect(scrollState) {
                maxScrollValues += scrollState.maxValue
                onDispose {}
            }

            with(LocalDensity.current) {
                CompositionLocalProvider(LocalLayoutDirection provides config.layoutDirection) {
                    Box(
                        Modifier.size(100.toDp())
                            // This callback is invoked after the measure pass but before the
                            // placement pass. The initial max value should have been set by
                            // this time.
                            .onSizeChanged { maxScrollValues += scrollState.maxValue }
                            .then(
                                when (config.orientation) {
                                    Vertical -> Modifier.verticalScroll(scrollState)
                                    Horizontal -> Modifier.horizontalScroll(scrollState)
                                }
                            )
                    ) {
                        Spacer(Modifier.size(100.toDp()))
                    }
                }
            }
        }

        rule.runOnIdle { assertThat(maxScrollValues).containsExactly(Int.MAX_VALUE, 0).inOrder() }
    }

    @Test
    fun minIntrinsic_mainAxis() {
        var sizeParam by mutableStateOf(0)

        val layoutModifier =
            object : LayoutModifier {
                override fun MeasureScope.measure(
                    measurable: Measurable,
                    constraints: Constraints,
                ): MeasureResult {
                    val p = measurable.measure(constraints)
                    return layout(p.width, p.height) { p.place(0, 0) }
                }

                override fun IntrinsicMeasureScope.minIntrinsicWidth(
                    measurable: IntrinsicMeasurable,
                    height: Int,
                ): Int {
                    sizeParam = height
                    return measurable.minIntrinsicWidth(height)
                }

                override fun IntrinsicMeasureScope.minIntrinsicHeight(
                    measurable: IntrinsicMeasurable,
                    width: Int,
                ): Int {
                    sizeParam = width
                    return measurable.minIntrinsicHeight(width)
                }
            }
        rule.setContent {
            Box(
                Modifier.intrinsicMainAxisSize(IntrinsicSize.Min)
                    .scrollerWithOrientation()
                    .then(layoutModifier)
            )
        }
        rule.waitForIdle()
        assertThat(sizeParam).isNotEqualTo(Constraints.Infinity)
    }

    @Test
    fun minIntrinsic_crossAxis() {
        var sizeParam by mutableStateOf(0)

        val layoutModifier =
            object : LayoutModifier {
                override fun MeasureScope.measure(
                    measurable: Measurable,
                    constraints: Constraints,
                ): MeasureResult {
                    val p = measurable.measure(constraints)
                    return layout(p.width, p.height) { p.place(0, 0) }
                }

                override fun IntrinsicMeasureScope.minIntrinsicWidth(
                    measurable: IntrinsicMeasurable,
                    height: Int,
                ): Int {
                    sizeParam = height
                    return measurable.minIntrinsicWidth(height)
                }

                override fun IntrinsicMeasureScope.minIntrinsicHeight(
                    measurable: IntrinsicMeasurable,
                    width: Int,
                ): Int {
                    sizeParam = width
                    return measurable.minIntrinsicHeight(width)
                }
            }
        rule.setContent {
            Box(
                Modifier.intrinsicCrossAxisSize(IntrinsicSize.Min)
                    .scrollerWithOrientation()
                    .then(layoutModifier)
            )
        }
        rule.waitForIdle()
        assertThat(sizeParam).isEqualTo(Constraints.Infinity)
    }

    @Test
    fun maxIntrinsic_mainAxis() {
        var sizeParam by mutableStateOf(0)

        val layoutModifier =
            object : LayoutModifier {
                override fun MeasureScope.measure(
                    measurable: Measurable,
                    constraints: Constraints,
                ): MeasureResult {
                    val p = measurable.measure(constraints)
                    return layout(p.width, p.height) { p.place(0, 0) }
                }

                override fun IntrinsicMeasureScope.maxIntrinsicWidth(
                    measurable: IntrinsicMeasurable,
                    height: Int,
                ): Int {
                    sizeParam = height
                    return measurable.minIntrinsicWidth(height)
                }

                override fun IntrinsicMeasureScope.maxIntrinsicHeight(
                    measurable: IntrinsicMeasurable,
                    width: Int,
                ): Int {
                    sizeParam = width
                    return measurable.minIntrinsicHeight(width)
                }
            }
        rule.setContent {
            Box(
                Modifier.intrinsicMainAxisSize(IntrinsicSize.Max)
                    .scrollerWithOrientation()
                    .then(layoutModifier)
            )
        }
        rule.waitForIdle()
        assertThat(sizeParam).isNotEqualTo(Constraints.Infinity)
    }

    @Test
    fun maxIntrinsic_crossAxis() {
        var sizeParam by mutableStateOf(0)

        val layoutModifier =
            object : LayoutModifier {
                override fun MeasureScope.measure(
                    measurable: Measurable,
                    constraints: Constraints,
                ): MeasureResult {
                    val p = measurable.measure(constraints)
                    return layout(p.width, p.height) { p.place(0, 0) }
                }

                override fun IntrinsicMeasureScope.maxIntrinsicWidth(
                    measurable: IntrinsicMeasurable,
                    height: Int,
                ): Int {
                    sizeParam = height
                    return measurable.minIntrinsicWidth(height)
                }

                override fun IntrinsicMeasureScope.maxIntrinsicHeight(
                    measurable: IntrinsicMeasurable,
                    width: Int,
                ): Int {
                    sizeParam = width
                    return measurable.minIntrinsicHeight(width)
                }
            }
        rule.setContent {
            Box(
                Modifier.intrinsicCrossAxisSize(IntrinsicSize.Max)
                    .scrollerWithOrientation()
                    .then(layoutModifier)
            )
        }
        rule.waitForIdle()
        assertThat(sizeParam).isEqualTo(Constraints.Infinity)
    }

    @Test
    fun canNotScrollForwardOrBackward() {
        val scrollState = ScrollState(initial = 0)

        composeScroller(scrollState)

        rule.runOnIdle {
            assertTrue(scrollState.maxValue == 0)
            assertFalse(scrollState.canScrollForward)
            assertFalse(scrollState.canScrollBackward)
        }
    }

    @SdkSuppress(minSdkVersion = 26)
    @Test
    fun canScrollForward() {
        val scrollState = ScrollState(initial = 0)
        val size = 30

        composeScroller(scrollState, mainAxisSize = size)

        validateScroller(mainAxis = size)

        rule.runOnIdle {
            assertTrue(scrollState.value == 0)
            assertTrue(scrollState.maxValue > 0)
            assertTrue(scrollState.canScrollForward)
            assertFalse(scrollState.canScrollBackward)
        }
    }

    @SdkSuppress(minSdkVersion = 26)
    @Test
    fun canScrollBackward() {
        val scrollState = ScrollState(initial = 0)
        val scrollDistance = 10
        val size = 30

        composeScroller(scrollState, mainAxisSize = size)

        validateScroller(mainAxis = size)

        rule.waitForIdle()
        assertEquals(scrollDistance, scrollState.maxValue)
        scope.launch { scrollState.scrollTo(scrollDistance) }

        rule.runOnIdle {
            assertTrue(scrollState.value == scrollDistance)
            assertTrue(scrollState.maxValue == scrollDistance)
            assertFalse(scrollState.canScrollForward)
            assertTrue(scrollState.canScrollBackward)
        }
    }

    @SdkSuppress(minSdkVersion = 26)
    @Test
    fun canScrollForwardAndBackward() {
        val scrollState = ScrollState(initial = 0)
        val scrollDistance = 5
        val size = 30

        composeScroller(scrollState, mainAxisSize = size)

        validateScroller(mainAxis = size)

        rule.waitForIdle()
        assertEquals(scrollDistance, scrollState.maxValue / 2)
        scope.launch { scrollState.scrollTo(scrollDistance) }

        rule.runOnIdle {
            assertTrue(scrollState.value == scrollDistance)
            assertTrue(scrollState.maxValue == scrollDistance * 2)
            assertTrue(scrollState.canScrollForward)
            assertTrue(scrollState.canScrollBackward)
        }
    }

    @Test
    fun viewPortSize_shouldRepresentScrollableLayoutSize_contentFits() {
        val state = ScrollState(0)
        val scrollerSize = colors.size * defaultCellSize
        composeScroller(scrollState = state, mainAxisSize = scrollerSize)
        assertThat(state.viewportSize).isEqualTo(scrollerSize)
    }

    @Test
    fun viewPortSize_shouldRepresentScrollableLayoutSize_contentDoesNotFit() {
        val state = ScrollState(0)
        val scrollerSize = 30
        composeScroller(scrollState = state, mainAxisSize = scrollerSize)
        assertThat(state.viewportSize).isEqualTo(scrollerSize)
    }

    @Test
    fun onMaxValueUpdate_shouldNotGenerateExtraMeasurements() {
        var measurements = 0
        lateinit var scrollState: ScrollState

        val sizeModifiers =
            if (config.orientation == Horizontal) {
                Modifier.fillMaxWidth().height(100.dp)
            } else {
                Modifier.width(100.dp).fillMaxHeight()
            }

        val wrapperModifiers =
            Modifier.testTag(scrollerTag)
                .then(sizeModifiers)
                .then(CountMeasureModifier { measurements++ })

        val content: @Composable () -> Unit = {
            repeat(25) { Box(modifier = Modifier.size(100.dp).padding(2.dp).background(Color.Red)) }
        }

        rule.setContent {
            scrollState = rememberScrollState()

            CompositionLocalProvider(LocalLayoutDirection provides config.layoutDirection) {
                if (config.orientation == Horizontal) {
                    Row(
                        Modifier.horizontalScroll(scrollState).then(wrapperModifiers),
                        content = { content() },
                    )
                } else {
                    Column(
                        Modifier.verticalScroll(scrollState).then(wrapperModifiers),
                        content = { content() },
                    )
                }
            }
        }

        val previousMeasurement = measurements

        rule.onNodeWithTag(scrollerTag).performTouchInput { configAwareSwipe() }

        rule.runOnIdle {
            assertThat(scrollState.value).isNotEqualTo(0) // check we scrolled
            assertThat(measurements).isEqualTo(previousMeasurement) // no extra measurements
        }
    }

    @Test
    fun customOverscroll() {
        val containerSize = with(rule.density) { 100.toDp() }
        val contentSize = with(rule.density) { 110.toDp() }
        val scrollState = ScrollState(initial = 0)
        val overscroll = TestOverscrollEffect()
        rule.setContent {
            Box {
                Box(Modifier.size(containerSize, containerSize)) {
                    when (config.orientation) {
                        Vertical -> {
                            Column(
                                Modifier.testTag(scrollerTag)
                                    .verticalScroll(
                                        state = scrollState,
                                        overscrollEffect = overscroll,
                                    )
                            ) {
                                Box(Modifier.height(contentSize).fillMaxWidth())
                            }
                        }
                        Horizontal -> {
                            CompositionLocalProvider(
                                LocalLayoutDirection provides config.layoutDirection
                            ) {
                                Row(
                                    Modifier.testTag(scrollerTag)
                                        .horizontalScroll(
                                            state = scrollState,
                                            overscrollEffect = overscroll,
                                        )
                                ) {
                                    Box(Modifier.width(contentSize).fillMaxHeight())
                                }
                            }
                        }
                    }
                }
            }
        }

        // The overscroll modifier should be added / drawn
        rule.runOnIdle { assertThat(overscroll.drawCalled).isTrue() }

        // Swipe past the end
        rule.onNodeWithTag(scrollerTag).performTouchInput { configAwareSwipe() }

        rule.runOnIdle {
            assertThat(scrollState.value).isEqualTo(10)
            // The swipe will result in multiple scroll deltas
            assertThat(overscroll.applyToScrollCalledCount).isGreaterThan(1)
            assertThat(overscroll.applyToFlingCalledCount).isEqualTo(1)
            when (config.orientation) {
                Vertical -> {
                    assertThat(overscroll.scrollOverscrollDelta.y).isLessThan(0)
                    assertThat(overscroll.flingOverscrollVelocity.y).isLessThan(0)
                }
                Horizontal -> {
                    when (config.layoutDirection) {
                        Ltr -> {
                            assertThat(overscroll.scrollOverscrollDelta.x).isLessThan(0)
                            assertThat(overscroll.flingOverscrollVelocity.x).isLessThan(0)
                        }
                        Rtl -> {
                            assertThat(overscroll.scrollOverscrollDelta.x).isGreaterThan(0)
                            assertThat(overscroll.flingOverscrollVelocity.x).isGreaterThan(0)
                        }
                    }
                }
            }
        }
    }

    @Test
    fun scrollIndicatorState_whenContentFits() {
        val initialScroll = 0
        val state = ScrollState(initialScroll)
        val contentSize = defaultCellSize * colors.size
        val scrollerSize = contentSize + 10

        composeScroller(scrollState = state, mainAxisSize = scrollerSize)

        rule.runOnIdle {
            assertNotNull(state.scrollIndicatorState)
            assertThat(state.scrollIndicatorState?.scrollOffset).isEqualTo(initialScroll)
            // The scroll modifier's current behavior propagates min. constraints that prevents the
            // content from shrinking, causing it to fill the viewport.
            // For more details, check aosp/3744270.
            assertThat(state.scrollIndicatorState?.contentSize).isEqualTo(scrollerSize)
            assertThat(state.scrollIndicatorState?.viewportSize).isEqualTo(scrollerSize)
        }
    }

    @Test
    fun scrollIndicatorState_whenContentFits_doesNotChangeOnScroll() {
        val initialScroll = 0
        val state = ScrollState(initialScroll)
        val contentSize = defaultCellSize * colors.size
        val scrollerSize = contentSize + 10
        val scrollAmount = 5

        composeScroller(scrollState = state, mainAxisSize = scrollerSize)

        scope.launch { state.scrollTo(scrollAmount) }

        rule.runOnIdle {
            assertNotNull(state.scrollIndicatorState)
            assertThat(state.scrollIndicatorState?.scrollOffset).isEqualTo(initialScroll)
            assertThat(state.scrollIndicatorState?.contentSize).isEqualTo(scrollerSize)
            assertThat(state.scrollIndicatorState?.viewportSize).isEqualTo(scrollerSize)
        }
    }

    @Test
    fun scrollIndicatorState_whenContentDoesNotFit_initialAndScrolled() {
        val initialScroll = 0
        val state = ScrollState(initialScroll)
        val contentSize = defaultCellSize * colors.size
        val scrollerSize = contentSize - 10

        composeScroller(scrollState = state, mainAxisSize = scrollerSize)

        rule.runOnIdle {
            assertNotNull(state.scrollIndicatorState)
            assertThat(state.scrollIndicatorState?.scrollOffset).isEqualTo(initialScroll)
            assertThat(state.scrollIndicatorState?.contentSize).isEqualTo(contentSize)
            assertThat(state.scrollIndicatorState?.viewportSize).isEqualTo(scrollerSize)
        }

        val scrollAmount = 5
        scope.launch { state.scrollTo(scrollAmount) }

        rule.runOnIdle {
            assertNotNull(state.scrollIndicatorState)
            assertThat(state.scrollIndicatorState?.scrollOffset)
                .isEqualTo(initialScroll + scrollAmount)
            assertThat(state.scrollIndicatorState?.contentSize).isEqualTo(contentSize)
            assertThat(state.scrollIndicatorState?.viewportSize).isEqualTo(scrollerSize)
        }
    }

    @Test
    fun scrollIndicatorState_reverseLayout() {
        val initialScroll = 0
        val state = ScrollState(initialScroll)
        val contentSize = defaultCellSize * colors.size
        val scrollerSize = contentSize - 10

        composeScroller(scrollState = state, mainAxisSize = scrollerSize, isReversed = true)

        rule.runOnIdle {
            assertNotNull(state.scrollIndicatorState)
            assertThat(state.scrollIndicatorState?.scrollOffset).isEqualTo(10)
            assertThat(state.scrollIndicatorState?.contentSize).isEqualTo(contentSize)
            assertThat(state.scrollIndicatorState?.viewportSize).isEqualTo(scrollerSize)
        }
    }

    private fun Modifier.intrinsicMainAxisSize(size: IntrinsicSize): Modifier =
        if (config.orientation == Horizontal) {
            width(size)
        } else {
            height(size)
        }

    private fun Modifier.intrinsicCrossAxisSize(size: IntrinsicSize): Modifier =
        if (config.orientation == Vertical) {
            width(size)
        } else {
            height(size)
        }

    @Composable
    private fun Modifier.scrollerWithOrientation(): Modifier =
        if (config.orientation == Vertical) {
            verticalScroll(rememberScrollState())
        } else {
            horizontalScroll(rememberScrollState())
        }

    /**
     * Swipes forward (up/left) or backward given the current orientation and layout direction of
     * the test config.
     */
    private fun TouchInjectionScope.configAwareSwipe(forward: Boolean = true) =
        when (config.orientation) {
            Vertical -> if (forward) swipeUp() else swipeDown()
            Horizontal ->
                when (config.layoutDirection) {
                    Ltr -> if (forward) swipeLeft() else swipeRight()
                    Rtl -> if (forward) swipeRight() else swipeLeft()
                }
        }

    private fun composeScroller(
        scrollState: ScrollState? = null,
        isReversed: Boolean = false,
        mainAxisSize: Int = defaultMainAxisSize,
        crossAxisSize: Int = defaultCrossAxisSize,
        cellSize: Int = defaultCellSize,
    ) {
        when (config.orientation) {
            Vertical ->
                composeVerticalScroller(
                    scrollState = scrollState,
                    isReversed = isReversed,
                    width = crossAxisSize,
                    height = mainAxisSize,
                    rowHeight = cellSize,
                )
            Horizontal ->
                composeHorizontalScroller(
                    scrollState = scrollState,
                    isReversed = isReversed,
                    width = mainAxisSize,
                    height = crossAxisSize,
                    isRtl = config.layoutDirection == Rtl,
                )
        }
    }

    private fun composeVerticalScroller(
        scrollState: ScrollState? = null,
        isReversed: Boolean = false,
        width: Int = defaultCrossAxisSize,
        height: Int = defaultMainAxisSize,
        rowHeight: Int = defaultCellSize,
    ) {
        val resolvedState = scrollState ?: ScrollState(initial = 0)
        // We assume that the height of the device is more than 45 px
        with(rule.density) {
            rule.setContent {
                ExtractCoroutineScope()
                Box {
                    Column(
                        modifier =
                            Modifier.size(width.toDp(), height.toDp())
                                .testTag(scrollerTag)
                                .verticalScroll(resolvedState, reverseScrolling = isReversed)
                    ) {
                        colors.forEach { color ->
                            Box(Modifier.size(width.toDp(), rowHeight.toDp()).background(color))
                        }
                    }
                }
            }
        }
    }

    private fun composeHorizontalScroller(
        scrollState: ScrollState? = null,
        isReversed: Boolean = false,
        width: Int = defaultMainAxisSize,
        height: Int = defaultCrossAxisSize,
        isRtl: Boolean = false,
    ) {
        val resolvedState = scrollState ?: ScrollState(initial = 0)
        // We assume that the height of the device is more than 45 px
        with(rule.density) {
            rule.setContent {
                ExtractCoroutineScope()
                val direction = if (isRtl) Rtl else Ltr
                CompositionLocalProvider(LocalLayoutDirection provides direction) {
                    Box {
                        Row(
                            modifier =
                                Modifier.size(width.toDp(), height.toDp())
                                    .testTag(scrollerTag)
                                    .horizontalScroll(resolvedState, reverseScrolling = isReversed)
                        ) {
                            colors.forEach { color ->
                                Box(
                                    Modifier.size(defaultCellSize.toDp(), height.toDp())
                                        .background(color)
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    @RequiresApi(api = 26)
    private fun validateScroller(
        offset: Int = 0,
        mainAxis: Int = 40,
        crossAxis: Int = 45,
        cellSize: Int = 5,
    ) {
        when (config.orientation) {
            Vertical ->
                validateVerticalScroller(
                    offset = offset,
                    width = crossAxis,
                    height = mainAxis,
                    rowHeight = cellSize,
                )
            Horizontal ->
                validateHorizontalScroller(
                    offset = offset,
                    width = mainAxis,
                    height = crossAxis,
                    checkInRtl = config.layoutDirection == Rtl,
                )
        }
    }

    @RequiresApi(api = 26)
    private fun validateVerticalScroller(
        offset: Int = 0,
        width: Int = 45,
        height: Int = 40,
        rowHeight: Int = 5,
    ) {
        rule.onNodeWithTag(scrollerTag).captureToImage().assertPixels(
            expectedSize = IntSize(width, height)
        ) { pos ->
            val colorIndex = (offset + pos.y) / rowHeight
            colors[colorIndex]
        }
    }

    @RequiresApi(api = 26)
    private fun validateHorizontalScroller(
        offset: Int = 0,
        width: Int = 40,
        height: Int = 45,
        checkInRtl: Boolean = false,
    ) {
        val scrollerWidth = colors.size * defaultCellSize
        val absoluteOffset = if (checkInRtl) scrollerWidth - width - offset else offset
        rule.onNodeWithTag(scrollerTag).captureToImage().assertPixels(
            expectedSize = IntSize(width, height)
        ) { pos ->
            val colorIndex = (absoluteOffset + pos.x) / defaultCellSize
            if (checkInRtl) colors[colors.size - 1 - colorIndex] else colors[colorIndex]
        }
    }

    private fun createScrollableContent(
        isVertical: Boolean = config.orientation == Vertical,
        itemCount: () -> Int = { 100 },
        width: Dp = 100.dp,
        height: Dp = 100.dp,
        isReversed: Boolean = false,
        scrollState: ScrollState? = null,
        isRtl: Boolean = config.layoutDirection == Rtl,
        touchInputEnabled: Boolean = true,
    ) {
        val resolvedState = scrollState ?: ScrollState(initial = 0)
        rule.setContent {
            ExtractCoroutineScope()
            val content = @Composable { repeat(itemCount()) { BasicText(text = "$it") } }
            Box {
                Box(Modifier.size(width, height).background(Color.White)) {
                    if (isVertical) {
                        Column(
                            Modifier.testTag(scrollerTag)
                                .verticalScroll(
                                    resolvedState,
                                    enabled = touchInputEnabled,
                                    reverseScrolling = isReversed,
                                )
                        ) {
                            content()
                        }
                    } else {
                        val direction = if (isRtl) Rtl else Ltr
                        CompositionLocalProvider(LocalLayoutDirection provides direction) {
                            Row(
                                Modifier.testTag(scrollerTag)
                                    .horizontalScroll(
                                        resolvedState,
                                        enabled = touchInputEnabled,
                                        reverseScrolling = isReversed,
                                    )
                            ) {
                                content()
                            }
                        }
                    }
                }
            }
        }
    }

    // TODO(b/147291885): This should not be needed in the future.
    private fun SemanticsNodeInteraction.awaitScrollAnimation(
        scroller: ScrollState
    ): SemanticsNodeInteraction {
        val latch = CountDownLatch(1)
        val handler = Handler(Looper.getMainLooper())
        handler.post(
            object : Runnable {
                override fun run() {
                    if (scroller.isScrollInProgress) {
                        handler.post(this)
                    } else {
                        latch.countDown()
                    }
                }
            }
        )
        assertWithMessage("Scroll didn't finish after 20 seconds")
            .that(latch.await(20, TimeUnit.SECONDS))
            .isTrue()
        return this
    }

    private fun swipeScrollerAndBack(
        isVertical: Boolean = config.orientation == Vertical,
        firstSwipe: TouchInjectionScope.() -> Unit,
        secondSwipe: TouchInjectionScope.() -> Unit,
        isRtl: Boolean = config.layoutDirection == Rtl,
    ) {
        rule.mainClock.autoAdvance = false
        val scrollState = ScrollState(initial = 0)

        createScrollableContent(isVertical, scrollState = scrollState, isRtl = isRtl)

        assertThat(scrollState.value).isEqualTo(0)

        rule.onNodeWithTag(scrollerTag).performTouchInput { firstSwipe() }

        rule.mainClock.advanceTimeBy(5000)

        rule.onNodeWithTag(scrollerTag).awaitScrollAnimation(scrollState)

        val scrolledValue = scrollState.value
        assertThat(scrolledValue).isGreaterThan(0)

        rule.onNodeWithTag(scrollerTag).performTouchInput { secondSwipe() }

        rule.mainClock.advanceTimeBy(5000)

        rule.onNodeWithTag(scrollerTag).awaitScrollAnimation(scrollState)

        assertThat(scrollState.value).isLessThan(scrolledValue)
    }

    private fun Modifier.drawOutsideOfBounds() = drawBehind {
        val inflate = 20.dp.roundToPx().toFloat()
        drawRect(
            Color.Red,
            Offset(-inflate, -inflate),
            Size(size.width + inflate * 2, size.height + inflate * 2),
        )
    }

    private class CountMeasureModifier(val onRemeasure: () -> Unit) : OnRemeasuredModifier {
        override fun onRemeasured(size: IntSize) {
            onRemeasure.invoke()
        }
    }

    private object DisableAnimationMotionDurationScale : MotionDurationScale {
        override val scaleFactor: Float
            get() = 0f
    }

    private class TestOverscrollEffect : OverscrollEffect {
        var applyToScrollCalledCount: Int = 0
            private set

        var applyToFlingCalledCount: Int = 0
            private set

        var scrollOverscrollDelta: Offset = Offset.Zero
            private set

        var flingOverscrollVelocity: Velocity = Velocity.Zero
            private set

        var drawCalled: Boolean = false

        override fun applyToScroll(
            delta: Offset,
            source: NestedScrollSource,
            performScroll: (Offset) -> Offset,
        ): Offset {
            applyToScrollCalledCount++
            val consumed = performScroll(delta)
            scrollOverscrollDelta = delta - consumed
            return consumed
        }

        override suspend fun applyToFling(
            velocity: Velocity,
            performFling: suspend (Velocity) -> Velocity,
        ) {
            applyToFlingCalledCount++
            val consumed = performFling(velocity)
            flingOverscrollVelocity = velocity - consumed
        }

        override val isInProgress: Boolean = false
        override val node: DelegatableNode =
            object : Modifier.Node(), DrawModifierNode {
                override fun ContentDrawScope.draw() {
                    drawContent()
                    drawCalled = true
                }
            }
    }
}
