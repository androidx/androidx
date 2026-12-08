/*
 * Copyright 2025 The Android Open Source Project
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

package androidx.compose.animation

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.testutils.assertPixels
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.layout.LookaheadScope
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import kotlin.math.roundToInt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@SdkSuppress(minSdkVersion = 26)
@RunWith(AndroidJUnit4::class)
class LookaheadAnimationVisualDebugHelperTest {

    @get:Rule val rule = createComposeRule()

    @Test
    fun testIsNotEnabled() {
        var transitionScope: SharedTransitionScope? = null
        var visible by mutableStateOf(false)
        val testTag = "is_not_enabled_test"
        val overallColor = Color.Gray

        rule.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(1f),
                LocalLookaheadAnimationVisualDebugConfig provides null,
            ) {
                SharedTransitionLayout(
                    Modifier.requiredSize(20.dp).background(overallColor).testTag(testTag)
                ) {
                    transitionScope = this
                    AnimatedContent(
                        targetState = visible,
                        modifier = Modifier.fillMaxSize(),
                        transitionSpec = {
                            (EnterTransition.None togetherWith ExitTransition.None).using(
                                SizeTransform(clip = false)
                            )
                        },
                    ) { isScreenA ->
                        Box(modifier = Modifier.fillMaxSize()) {
                            if (!isScreenA) {
                                Box(
                                    modifier =
                                        Modifier.sharedElement(
                                                rememberSharedContentState(key = "key"),
                                                this@AnimatedContent,
                                                boundsTransform = { _, _ -> tween(50) },
                                            )
                                            .size(10.dp)
                                            .background(overallColor)
                                            .align(Alignment.CenterEnd)
                                )
                            } else {
                                Box(
                                    modifier =
                                        Modifier.sharedElement(
                                                rememberSharedContentState(key = "key"),
                                                this@AnimatedContent,
                                                boundsTransform = { _, _ -> tween(50) },
                                            )
                                            .size(20.dp)
                                            .background(overallColor)
                                            .align(Alignment.CenterStart)
                                )
                            }
                        }
                    }
                }
            }
        }

        rule.mainClock.autoAdvance = false

        rule.runOnIdle { visible = true }

        while (transitionScope?.isTransitionActive != true) {
            rule.waitForIdle()
            rule.mainClock.advanceTimeByFrame()
        }

        while (transitionScope?.isTransitionActive != false) {
            rule.onNodeWithTag(testTag).captureToImage().run { assertPixels { overallColor } }
            rule.waitForIdle()
            rule.mainClock.advanceTimeByFrame()
        }
    }

    @Test
    fun testPartiallyEnabled() {
        var transitionScopeEnabled: SharedTransitionScope? = null
        var transitionScopeDisabled: SharedTransitionScope? = null
        var currentCenter: Offset? = null
        var visible by mutableStateOf(false)
        val enabledTestTag = "enabled_layout"
        val disabledTestTag = "disabled_layout"
        val enabledLayoutColor = Color.Gray
        val debugColor = Color.Red
        val disabledLayoutColor = Color.Black

        rule.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(1f),
                LocalLookaheadAnimationVisualDebugConfig provides
                    createLookaheadAnimationVisualDebugConfig(
                        showKeyLabels = false,
                        activeElementColor = debugColor,
                        overlayColor = Color.Transparent,
                        multipleMatchesColor = Color.Transparent,
                        unmatchedElementColor = Color.Transparent,
                        inactiveElementColor = Color.Transparent,
                    ),
            ) {
                Column {
                    SharedTransitionLayout(
                        Modifier.size(50.dp).background(enabledLayoutColor).testTag(enabledTestTag)
                    ) {
                        transitionScopeEnabled = this
                        AnimatedContent(
                            targetState = visible,
                            modifier = Modifier.fillMaxSize(),
                            transitionSpec = {
                                (EnterTransition.None togetherWith ExitTransition.None).using(
                                    SizeTransform(clip = false)
                                )
                            },
                        ) { isScreenB ->
                            Box(modifier = Modifier.fillMaxSize()) {
                                if (!isScreenB) {
                                    Box(
                                        modifier =
                                            Modifier.onGloballyPositioned {
                                                    currentCenter = it.boundsInRoot().center
                                                }
                                                .sharedElement(
                                                    rememberSharedContentState(key = "key1"),
                                                    this@AnimatedContent,
                                                    boundsTransform = { _, _ -> tween(50) },
                                                )
                                                .size(30.dp)
                                                .background(enabledLayoutColor) // Match layout bg
                                                .align(Alignment.CenterStart)
                                    )
                                } else {
                                    Box(
                                        modifier =
                                            Modifier.onGloballyPositioned {
                                                    currentCenter = it.boundsInRoot().center
                                                }
                                                .sharedElement(
                                                    rememberSharedContentState(key = "key1"),
                                                    this@AnimatedContent,
                                                    boundsTransform = { _, _ -> tween(50) },
                                                )
                                                .size(40.dp)
                                                .background(enabledLayoutColor) // Match layout bg
                                                .align(Alignment.CenterEnd)
                                    )
                                }
                            }
                        }
                    }

                    // Disabled
                    CompositionLocalProvider(
                        LocalLookaheadAnimationVisualDebugConfig provides null
                    ) {
                        SharedTransitionLayout(
                            Modifier.size(50.dp)
                                .background(disabledLayoutColor)
                                .testTag(disabledTestTag)
                        ) {
                            transitionScopeDisabled = this
                            AnimatedContent(
                                targetState = visible,
                                modifier = Modifier.fillMaxSize(),
                                transitionSpec = {
                                    (EnterTransition.None togetherWith ExitTransition.None).using(
                                        SizeTransform(clip = false)
                                    )
                                },
                            ) { isScreenB ->
                                Box(modifier = Modifier.fillMaxSize()) {
                                    if (!isScreenB) {
                                        Box(
                                            modifier =
                                                Modifier.sharedElement(
                                                        rememberSharedContentState(key = "key2"),
                                                        this@AnimatedContent,
                                                        boundsTransform = { _, _ -> tween(50) },
                                                    )
                                                    .size(30.dp)
                                                    .background(
                                                        disabledLayoutColor
                                                    ) // Match layout bg
                                                    .align(Alignment.CenterStart)
                                        )
                                    } else {
                                        Box(
                                            modifier =
                                                Modifier.sharedElement(
                                                        rememberSharedContentState(key = "key2"),
                                                        this@AnimatedContent,
                                                        boundsTransform = { _, _ -> tween(50) },
                                                    )
                                                    .size(40.dp)
                                                    .background(
                                                        disabledLayoutColor
                                                    ) // Match layout bg
                                                    .align(Alignment.CenterEnd)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        rule.mainClock.autoAdvance = false

        rule.runOnIdle { visible = true }

        while (
            !(transitionScopeEnabled?.isTransitionActive == true &&
                transitionScopeDisabled?.isTransitionActive == true)
        ) {
            rule.waitForIdle()
            rule.mainClock.advanceTimeByFrame()
        }

        val center = currentCenter!!

        rule.onNodeWithTag(disabledTestTag).captureToImage().assertPixels { disabledLayoutColor }

        rule.onNodeWithTag(enabledTestTag).captureToImage().assertPixels {
            // Check if the pixel is on the center
            if (it.x == center.x.roundToInt() - 1 && it.y == center.y.roundToInt() - 1) {
                debugColor
            } else null
        }
    }

    @Test
    fun testCurrentBorderSharedElement() {
        var transitionScope: SharedTransitionScope? = null
        var visible by mutableStateOf(false)
        var currentBounds: Rect? by mutableStateOf(null)
        val testTag = "current_border_test"
        val borderColor = Color.Red
        val backgroundColor = Color.Gray
        val contentColor = Color.Blue

        rule.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(1f),
                LocalLookaheadAnimationVisualDebugConfig provides
                    createLookaheadAnimationVisualDebugConfig(
                        showKeyLabels = false,
                        activeElementColor = borderColor,
                        overlayColor = Color.Transparent,
                        multipleMatchesColor = Color.Transparent,
                        unmatchedElementColor = Color.Transparent,
                        inactiveElementColor = Color.Transparent,
                    ),
            ) {
                SharedTransitionLayout(
                    Modifier.requiredSize(50.dp).background(backgroundColor).testTag(testTag)
                ) {
                    transitionScope = this
                    AnimatedContent(
                        targetState = visible,
                        modifier = Modifier.fillMaxSize(),
                        transitionSpec = {
                            (EnterTransition.None togetherWith ExitTransition.None).using(
                                SizeTransform(clip = false)
                            )
                        },
                    ) { isScreenA ->
                        Box(modifier = Modifier.fillMaxSize()) {
                            if (!isScreenA) {
                                Box(
                                    modifier =
                                        Modifier.onGloballyPositioned {
                                                currentBounds = it.boundsInRoot()
                                            }
                                            .sharedElement(
                                                rememberSharedContentState(key = "key"),
                                                this@AnimatedContent,
                                                boundsTransform = { _, _ ->
                                                    spring(Spring.DampingRatioNoBouncy)
                                                },
                                            )
                                            .size(30.dp)
                                            .background(contentColor)
                                            .align(Alignment.CenterEnd)
                                )
                            } else {
                                Box(
                                    modifier =
                                        Modifier.onGloballyPositioned {
                                                currentBounds = it.boundsInRoot()
                                            }
                                            .sharedElement(
                                                rememberSharedContentState(key = "key"),
                                                this@AnimatedContent,
                                                boundsTransform = { _, _ ->
                                                    spring(Spring.DampingRatioNoBouncy)
                                                },
                                            )
                                            .size(40.dp)
                                            .background(contentColor)
                                            .align(Alignment.CenterStart)
                                )
                            }
                        }
                    }
                }
            }
        }

        rule.mainClock.autoAdvance = false

        rule.runOnIdle { visible = true }

        while (transitionScope?.isTransitionActive != true) {
            rule.waitForIdle()
            rule.mainClock.advanceTimeByFrame()
        }

        rule.onNodeWithTag(testTag).captureToImage().run {
            val pixelMap = toPixelMap()

            val bounds = currentBounds!!

            for (x in 0 until width) {
                for (y in 0 until height) {
                    val leftEdge =
                        x == bounds.left.roundToInt() &&
                            y >= bounds.top.roundToInt() &&
                            y <= bounds.bottom.roundToInt()
                    val rightEdge =
                        x == bounds.right.roundToInt() &&
                            y >= bounds.top.roundToInt() &&
                            y <= bounds.bottom.roundToInt()
                    val topEdge =
                        y == bounds.top.roundToInt() &&
                            x >= bounds.left.roundToInt() &&
                            x <= bounds.right.roundToInt()
                    val bottomEdge =
                        y == bounds.bottom.roundToInt() &&
                            x >= bounds.left.roundToInt() &&
                            x <= bounds.right.roundToInt()

                    val currentBorderPixel = leftEdge || rightEdge || topEdge || bottomEdge

                    if (currentBorderPixel) {
                        val pixelColor = pixelMap[x, y]
                        if (pixelColor == backgroundColor || pixelColor == contentColor) {
                            throw AssertionError(
                                "Expected a bounds color on the border at ($x, $y), " +
                                    "but found background or content color."
                            )
                        }
                    }
                }
            }
        }
    }

    @Test
    fun testCurrentBorderSharedElementNotInOverlay() {
        var transitionScope: SharedTransitionScope? = null
        var visible by mutableStateOf(false)
        var currentBounds: Rect? by mutableStateOf(null)
        val testTag = "no_overlay_border_test"
        val borderColor = Color.Red
        val backgroundColor = Color.Gray
        val contentColor = Color.Blue

        rule.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(1f),
                LocalLookaheadAnimationVisualDebugConfig provides
                    createLookaheadAnimationVisualDebugConfig(
                        showKeyLabels = false,
                        activeElementColor = borderColor,
                        overlayColor = Color.Transparent,
                        multipleMatchesColor = Color.Transparent,
                        unmatchedElementColor = Color.Transparent,
                        inactiveElementColor = Color.Transparent,
                    ),
            ) {
                SharedTransitionLayout(
                    Modifier.requiredSize(50.dp).background(backgroundColor).testTag(testTag)
                ) {
                    transitionScope = this
                    AnimatedContent(
                        targetState = visible,
                        modifier = Modifier.fillMaxSize(),
                        transitionSpec = {
                            (EnterTransition.None togetherWith ExitTransition.None).using(
                                SizeTransform(clip = false)
                            )
                        },
                    ) { isScreenA ->
                        Box(modifier = Modifier.fillMaxSize()) {
                            if (!isScreenA) {
                                Box(
                                    modifier =
                                        Modifier.onGloballyPositioned {
                                                currentBounds = it.boundsInRoot()
                                            }
                                            .sharedElement(
                                                rememberSharedContentState(key = "key"),
                                                this@AnimatedContent,
                                                boundsTransform = { _, _ ->
                                                    spring(Spring.DampingRatioNoBouncy)
                                                },
                                                renderInOverlayDuringTransition = false,
                                            )
                                            .size(30.dp)
                                            .background(contentColor)
                                            .align(Alignment.CenterEnd)
                                )
                            } else {
                                Box(
                                    modifier =
                                        Modifier.onGloballyPositioned {
                                                currentBounds = it.boundsInRoot()
                                            }
                                            .sharedElement(
                                                rememberSharedContentState(key = "key"),
                                                this@AnimatedContent,
                                                boundsTransform = { _, _ ->
                                                    spring(Spring.DampingRatioNoBouncy)
                                                },
                                                renderInOverlayDuringTransition = false,
                                            )
                                            .size(40.dp)
                                            .background(contentColor)
                                            .align(Alignment.CenterStart)
                                )
                            }
                        }
                    }
                }
            }
        }

        rule.mainClock.autoAdvance = false

        rule.runOnIdle { visible = true }

        while (transitionScope?.isTransitionActive != true) {
            rule.waitForIdle()
            rule.mainClock.advanceTimeByFrame()
        }

        rule.onNodeWithTag(testTag).captureToImage().run {
            val pixelMap = toPixelMap()
            val bounds = currentBounds!!

            for (x in 0 until width) {
                for (y in 0 until height) {
                    val leftEdge =
                        x == bounds.left.roundToInt() &&
                            y >= bounds.top.roundToInt() &&
                            y <= bounds.bottom.roundToInt()
                    val rightEdge =
                        x == bounds.right.roundToInt() &&
                            y >= bounds.top.roundToInt() &&
                            y <= bounds.bottom.roundToInt()
                    val topEdge =
                        y == bounds.top.roundToInt() &&
                            x >= bounds.left.roundToInt() &&
                            x <= bounds.right.roundToInt()
                    val bottomEdge =
                        y == bounds.bottom.roundToInt() &&
                            x >= bounds.left.roundToInt() &&
                            x <= bounds.right.roundToInt()

                    val onBorder = leftEdge || rightEdge || topEdge || bottomEdge

                    if (onBorder) {
                        val pixelColor = pixelMap[x, y]
                        if (pixelColor == backgroundColor || pixelColor == contentColor) {
                            throw AssertionError(
                                "Expected a debug border color at ($x, $y), " +
                                    "but found background or content color. " +
                                    "Visual debugging is not drawing in the in-place (no-overlay) path."
                            )
                        }
                    }
                }
            }
        }
    }

    @Test
    fun testCurrentBorderAnimateBounds() {
        var visible by mutableStateOf(false)
        var currentBounds: Rect? by mutableStateOf(null)
        val testTag = "current_border_test"
        val borderColor = Color.Red
        val backgroundColor = Color.Gray
        val contentColor = Color.Blue

        rule.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(1f),
                LocalLookaheadAnimationVisualDebugConfig provides
                    createLookaheadAnimationVisualDebugConfig(
                        showKeyLabels = false,
                        activeElementColor = borderColor,
                        overlayColor = Color.Transparent,
                        multipleMatchesColor = Color.Transparent,
                        unmatchedElementColor = Color.Transparent,
                        inactiveElementColor = Color.Transparent,
                    ),
            ) {
                Box(Modifier.requiredSize(50.dp).background(backgroundColor).testTag(testTag)) {
                    LookaheadScope {
                        Box(
                            Modifier.then(
                                    if (visible) {
                                        Modifier.align(Alignment.BottomEnd).size(40.dp)
                                    } else {
                                        Modifier.align(Alignment.TopStart).size(20.dp)
                                    }
                                )
                                .animateBounds(
                                    lookaheadScope = this,
                                    boundsTransform = { _, _ ->
                                        spring(Spring.DampingRatioNoBouncy)
                                    },
                                )
                                .drawBehind { drawRect(Color.Yellow) }
                                .onGloballyPositioned { currentBounds = it.boundsInParent() }
                                .background(contentColor)
                        )
                    }
                }
            }
        }

        rule.mainClock.autoAdvance = false

        rule.runOnIdle { visible = true }

        for (i in 1..(100 / 16.67).roundToInt()) {
            rule.waitForIdle()
            rule.mainClock.advanceTimeByFrame()

            rule.onNodeWithTag(testTag).captureToImage().run {
                val pixelMap = toPixelMap()

                val bounds = currentBounds!!

                for (x in 0 until width) {
                    for (y in 0 until height) {
                        val leftEdge =
                            x == bounds.left.roundToInt() &&
                                y >= bounds.top.roundToInt() &&
                                y <= bounds.bottom.roundToInt()
                        val rightEdge =
                            x == bounds.right.roundToInt() &&
                                y >= bounds.top.roundToInt() &&
                                y <= bounds.bottom.roundToInt()
                        val topEdge =
                            y == bounds.top.roundToInt() &&
                                x >= bounds.left.roundToInt() &&
                                x <= bounds.right.roundToInt()
                        val bottomEdge =
                            y == bounds.bottom.roundToInt() &&
                                x >= bounds.left.roundToInt() &&
                                x <= bounds.right.roundToInt()

                        val currentBorderPixel = leftEdge || rightEdge || topEdge || bottomEdge

                        if (currentBorderPixel) {
                            val pixelColor = pixelMap[x, y]
                            if (pixelColor == backgroundColor || pixelColor == contentColor) {
                                throw AssertionError(
                                    "Expected a bounds color on the border at ($x, $y), " +
                                        "but found background or content color."
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    @Test
    fun testTargetBorderSharedElement() {
        var transitionScope: SharedTransitionScope? = null
        var visible by mutableStateOf(false)
        var target: Rect? = null
        val testTag = "target_border_test"
        val borderColor = Color.Red
        val backgroundColor = Color.Gray
        val contentColor = Color.Blue

        rule.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(1f),
                LocalLookaheadAnimationVisualDebugConfig provides
                    createLookaheadAnimationVisualDebugConfig(
                        showKeyLabels = false,
                        activeElementColor = borderColor,
                        overlayColor = Color.Transparent,
                        multipleMatchesColor = Color.Transparent,
                        unmatchedElementColor = Color.Transparent,
                        inactiveElementColor = Color.Transparent,
                    ),
            ) {
                SharedTransitionLayout(
                    Modifier.requiredSize(50.dp).background(backgroundColor).testTag(testTag)
                ) {
                    transitionScope = this
                    AnimatedContent(
                        targetState = visible,
                        modifier = Modifier.fillMaxSize(),
                        transitionSpec = {
                            (EnterTransition.None togetherWith ExitTransition.None).using(
                                SizeTransform(clip = false)
                            )
                        },
                    ) { isScreenA ->
                        Box(modifier = Modifier.fillMaxSize()) {
                            if (!isScreenA) {
                                Box(
                                    modifier =
                                        Modifier.sharedElement(
                                                rememberSharedContentState(key = "key"),
                                                this@AnimatedContent,
                                                boundsTransform = { _, targetBounds ->
                                                    target = targetBounds
                                                    tween(50)
                                                },
                                            )
                                            .size(30.dp)
                                            .background(contentColor)
                                            .align(Alignment.CenterEnd)
                                )
                            } else {
                                Box(
                                    modifier =
                                        Modifier.sharedElement(
                                                rememberSharedContentState(key = "key"),
                                                this@AnimatedContent,
                                                boundsTransform = { _, targetBounds ->
                                                    target = targetBounds
                                                    tween(50)
                                                },
                                            )
                                            .size(40.dp)
                                            .padding(10.dp)
                                            .background(contentColor)
                                            .align(Alignment.CenterStart)
                                )
                            }
                        }
                    }
                }
            }
        }

        rule.mainClock.autoAdvance = false

        rule.runOnIdle { visible = true }

        while (transitionScope?.isTransitionActive != true) {
            rule.waitForIdle()
            rule.mainClock.advanceTimeByFrame()
        }

        val bounds = target!!

        while (transitionScope?.isTransitionActive != false) {
            rule.onNodeWithTag(testTag).captureToImage().run {
                val pixelMap = toPixelMap()

                for (x in 0 until width) {
                    for (y in 0 until height) {
                        val leftEdge =
                            x == bounds.left.roundToInt() &&
                                y >= bounds.top.roundToInt() &&
                                y <= bounds.bottom.roundToInt()
                        val rightEdge =
                            x == bounds.right.roundToInt() &&
                                y >= bounds.top.roundToInt() &&
                                y <= bounds.bottom.roundToInt()
                        val topEdge =
                            y == bounds.top.roundToInt() &&
                                x >= bounds.left.roundToInt() &&
                                x <= bounds.right.roundToInt()
                        val bottomEdge =
                            y == bounds.bottom.roundToInt() &&
                                x >= bounds.left.roundToInt() &&
                                x <= bounds.right.roundToInt()

                        val targetBorderPixel = leftEdge || rightEdge || topEdge || bottomEdge

                        if (targetBorderPixel) {
                            val pixelColor = pixelMap[x, y]
                            if (pixelColor == backgroundColor || pixelColor == contentColor) {
                                throw AssertionError(
                                    "Expected a bounds color on the border at ($x, $y), " +
                                        "but found background or content color."
                                )
                            }
                        }
                    }
                }
            }
            rule.waitForIdle()
            rule.mainClock.advanceTimeByFrame()
        }
    }

    @Test
    fun testTargetBorderAnimateBounds() {
        var visible by mutableStateOf(false)
        var target: Rect? = null
        val testTag = "target_border_test"
        val borderColor = Color.Red
        val backgroundColor = Color.Gray
        val contentColor = Color.Blue

        rule.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(1f),
                LocalLookaheadAnimationVisualDebugConfig provides
                    createLookaheadAnimationVisualDebugConfig(
                        showKeyLabels = false,
                        activeElementColor = borderColor,
                        overlayColor = Color.Transparent,
                        multipleMatchesColor = Color.Transparent,
                        unmatchedElementColor = Color.Transparent,
                        inactiveElementColor = Color.Transparent,
                    ),
            ) {
                Box(Modifier.requiredSize(50.dp).background(backgroundColor).testTag(testTag)) {
                    LookaheadScope {
                        Box(
                            Modifier.then(
                                    if (visible) {
                                        Modifier.align(Alignment.BottomEnd).size(40.dp)
                                    } else {
                                        Modifier.align(Alignment.TopStart).size(20.dp)
                                    }
                                )
                                .animateBounds(
                                    lookaheadScope = this,
                                    boundsTransform = { initialBounds, targetBounds ->
                                        target = targetBounds
                                        tween(50)
                                    },
                                )
                                .drawBehind { drawRect(Color.Yellow) }
                                .background(contentColor)
                        )
                    }
                }
            }
        }

        rule.mainClock.autoAdvance = false

        rule.runOnIdle { visible = true }
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(50)

        val bounds = target!!

        rule.onNodeWithTag(testTag).captureToImage().run {
            val pixelMap = toPixelMap()

            for (x in 0 until width) {
                for (y in 0 until height) {
                    val leftEdge =
                        x == bounds.left.roundToInt() &&
                            y >= bounds.top.roundToInt() &&
                            y <= bounds.bottom.roundToInt()
                    val rightEdge =
                        x == bounds.right.roundToInt() &&
                            y >= bounds.top.roundToInt() &&
                            y <= bounds.bottom.roundToInt()
                    val topEdge =
                        y == bounds.top.roundToInt() &&
                            x >= bounds.left.roundToInt() &&
                            x <= bounds.right.roundToInt()
                    val bottomEdge =
                        y == bounds.bottom.roundToInt() &&
                            x >= bounds.left.roundToInt() &&
                            x <= bounds.right.roundToInt()

                    val targetBorderPixel = leftEdge || rightEdge || topEdge || bottomEdge

                    if (targetBorderPixel) {
                        val pixelColor = pixelMap[x, y]
                        if (pixelColor == backgroundColor || pixelColor == contentColor) {
                            throw AssertionError(
                                "Expected a bounds color on the border at ($x, $y), " +
                                    "but found background or content color."
                            )
                        }
                    }
                }
            }
        }
    }

    @Test
    fun testPathSharedElement() {
        var transitionScope: SharedTransitionScope? = null
        var visible by mutableStateOf(false)
        var bounds: Rect? by mutableStateOf(null)
        val testTag = "path_test"
        val borderColor = Color.Red
        val backgroundColor = Color.Gray
        val contentColor = Color.Blue

        rule.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(1f),
                LocalLookaheadAnimationVisualDebugConfig provides
                    createLookaheadAnimationVisualDebugConfig(
                        showKeyLabels = false,
                        activeElementColor = borderColor,
                        overlayColor = Color.Transparent,
                        multipleMatchesColor = Color.Transparent,
                        unmatchedElementColor = Color.Transparent,
                        inactiveElementColor = Color.Transparent,
                    ),
            ) {
                SharedTransitionLayout(
                    Modifier.requiredSize(50.dp).background(backgroundColor).testTag(testTag)
                ) {
                    transitionScope = this
                    AnimatedContent(
                        targetState = visible,
                        modifier = Modifier.fillMaxSize(),
                        transitionSpec = {
                            (EnterTransition.None togetherWith ExitTransition.None).using(
                                SizeTransform(clip = false)
                            )
                        },
                    ) { isScreenA ->
                        Box(modifier = Modifier.fillMaxSize()) {
                            if (!isScreenA) {
                                Box(
                                    modifier =
                                        Modifier.onGloballyPositioned {
                                                bounds = it.boundsInRoot()
                                            }
                                            .sharedElement(
                                                rememberSharedContentState(key = "key"),
                                                this@AnimatedContent,
                                                boundsTransform = { _, _ -> tween(50) },
                                            )
                                            .size(30.dp)
                                            .background(contentColor)
                                            .align(Alignment.CenterEnd)
                                )
                            } else {
                                Box(
                                    modifier =
                                        Modifier.onGloballyPositioned {
                                                bounds = it.boundsInRoot()
                                            }
                                            .sharedElement(
                                                rememberSharedContentState(key = "key"),
                                                this@AnimatedContent,
                                                boundsTransform = { _, _ -> tween(50) },
                                            )
                                            .size(40.dp)
                                            .background(contentColor)
                                            .align(Alignment.CenterStart)
                                )
                            }
                        }
                    }
                }
            }
        }

        rule.mainClock.autoAdvance = false

        rule.runOnIdle { visible = true }

        val initialBounds = bounds!!

        while (transitionScope?.isTransitionActive != true) {
            rule.waitForIdle()
            rule.mainClock.advanceTimeByFrame()
        }

        val targetBounds = bounds!!
        rule.onNodeWithTag(testTag).captureToImage().run {
            val pixelMap = toPixelMap()

            for (x in 0 until width) {
                for (y in 0 until height) {
                    // Check if the pixel is on the center of the target position
                    val targetPixel =
                        x == targetBounds.center.x.roundToInt() &&
                            y == targetBounds.center.y.roundToInt()

                    // Check if the pixel is on the initial position
                    val initialPixel =
                        x == initialBounds.center.x.roundToInt() &&
                            y == initialBounds.center.y.roundToInt()

                    if (targetPixel || initialPixel) {
                        val pixelColor = pixelMap[x, y]
                        if (pixelColor == backgroundColor || pixelColor == contentColor) {
                            throw AssertionError(
                                "Expected a path color on the path at ($x, $y), " +
                                    "but found background or content color."
                            )
                        }
                    }
                }
            }
        }
    }

    @Test
    fun testPathAnimateBounds() {
        var visible by mutableStateOf(false)
        var bounds: Rect? by mutableStateOf(null)
        val testTag = "path_test"
        val borderColor = Color.Red
        val backgroundColor = Color.Gray
        val contentColor = Color.Blue

        rule.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(1f),
                LocalLookaheadAnimationVisualDebugConfig provides
                    createLookaheadAnimationVisualDebugConfig(
                        showKeyLabels = false,
                        activeElementColor = borderColor,
                        overlayColor = Color.Transparent,
                        multipleMatchesColor = Color.Transparent,
                        unmatchedElementColor = Color.Transparent,
                        inactiveElementColor = Color.Transparent,
                    ),
            ) {
                Box(Modifier.requiredSize(50.dp).background(backgroundColor).testTag(testTag)) {
                    LookaheadScope {
                        Box(
                            Modifier.then(
                                    if (visible) {
                                        Modifier.align(Alignment.BottomEnd).size(40.dp)
                                    } else {
                                        Modifier.align(Alignment.TopStart).size(20.dp)
                                    }
                                )
                                .animateBounds(
                                    lookaheadScope = this,
                                    boundsTransform = { _, _ -> tween(50) },
                                )
                                .drawBehind { drawRect(Color.Yellow) }
                                .onGloballyPositioned { bounds = it.boundsInParent() }
                                .background(contentColor)
                        )
                    }
                }
            }
        }

        rule.mainClock.autoAdvance = false

        rule.runOnIdle { visible = true }

        val initialBounds = bounds!!

        rule.waitForIdle()
        rule.mainClock.advanceTimeByFrame()
        rule.onNodeWithTag(testTag).captureToImage().run {
            val pixelMap = toPixelMap()
            val targetBounds = bounds!!

            for (x in 0 until width) {
                for (y in 0 until height) {
                    // Check if the pixel is on the center of the target position
                    val targetPixel =
                        x == targetBounds.center.x.roundToInt() &&
                            y == targetBounds.center.y.roundToInt()

                    // Check if the pixel is on the initial position
                    val initialPixel =
                        x == initialBounds.center.x.roundToInt() &&
                            y == initialBounds.center.y.roundToInt()

                    if (targetPixel || initialPixel) {
                        val pixelColor = pixelMap[x, y]
                        if (pixelColor == backgroundColor || pixelColor == contentColor) {
                            throw AssertionError(
                                "Expected a path color on the path at ($x, $y), " +
                                    "but found background or content color."
                            )
                        }
                    }
                }
            }
        }
    }

    @Test
    fun testOverlay() {
        var transitionScope: SharedTransitionScope? = null
        var visible by mutableStateOf(false)
        var currentBounds: Rect? = null
        val testTag = "overlay_test"
        val overlayColor = Color(0x8034A853)
        val backgroundColor = Color.Gray
        val contentColor = Color.Blue

        rule.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(1f),
                LocalLookaheadAnimationVisualDebugConfig provides
                    createLookaheadAnimationVisualDebugConfig(
                        showKeyLabels = false,
                        overlayColor = overlayColor,
                        multipleMatchesColor = Color.Transparent,
                        unmatchedElementColor = Color.Transparent,
                        inactiveElementColor = Color.Transparent,
                        showActiveElementVisualizations = false,
                    ),
            ) {
                SharedTransitionLayout(
                    Modifier.requiredSize(50.dp).background(backgroundColor).testTag(testTag)
                ) {
                    transitionScope = this
                    AnimatedContent(
                        targetState = visible,
                        modifier = Modifier.fillMaxSize(),
                        transitionSpec = {
                            (EnterTransition.None togetherWith ExitTransition.None).using(
                                SizeTransform(clip = false)
                            )
                        },
                    ) { isScreenA ->
                        Box(modifier = Modifier.fillMaxSize()) {
                            if (!isScreenA) {
                                Box(
                                    modifier =
                                        Modifier.onGloballyPositioned {
                                                currentBounds = it.boundsInRoot()
                                            }
                                            .sharedElement(
                                                rememberSharedContentState(key = "key"),
                                                this@AnimatedContent,
                                                boundsTransform = { _, _ -> tween(50) },
                                            )
                                            .size(20.dp)
                                            .background(contentColor)
                                            .align(Alignment.CenterEnd)
                                )
                            } else {
                                Box(
                                    modifier =
                                        Modifier.onGloballyPositioned {
                                                currentBounds = it.boundsInRoot()
                                            }
                                            .sharedElement(
                                                rememberSharedContentState(key = "key"),
                                                this@AnimatedContent,
                                                boundsTransform = { _, _ -> tween(50) },
                                            )
                                            .size(40.dp)
                                            .background(contentColor)
                                            .align(Alignment.CenterStart)
                                )
                            }
                        }
                    }
                }
            }
        }

        rule.mainClock.autoAdvance = false

        rule.runOnIdle { visible = true }

        val bounds = currentBounds!!

        while (transitionScope?.isTransitionActive != true) {
            rule.waitForIdle()
            rule.mainClock.advanceTimeByFrame()
        }

        rule.onNodeWithTag(testTag).captureToImage().run {
            val pixelMap = toPixelMap()

            for (x in 0 until width) {
                for (y in 0 until height) {
                    // Check if the pixel is inside the element's bounds
                    val isInBounds =
                        x > bounds.left && x < bounds.right && y > bounds.top && y < bounds.bottom

                    // Check if the pixel is outside of the element's bounds
                    val isOutBounds =
                        (x < bounds.left || x > bounds.right) &&
                            (y < bounds.top || y > bounds.bottom)

                    // Check if the pixel is on the border
                    val border =
                        (x in 0..6) ||
                            (x in width - 6..<width) ||
                            (y in 0..6) ||
                            (y in height - 6..<height)

                    val pixelColor = pixelMap[x, y]

                    if (isInBounds && !border) {
                        if (pixelColor != contentColor) {
                            throw AssertionError(
                                "Expected content color on the element at ($x, $y), " +
                                    "but found background, debug, or overlay color."
                            )
                        }
                    } else if (isOutBounds && !border) {
                        if (pixelColor == contentColor || pixelColor == backgroundColor) {
                            throw AssertionError(
                                "Expected overlay color at ($x, $y), " +
                                    "but found content or background color."
                            )
                        }
                    }
                }
            }
        }
    }

    @Test
    fun testProgressIndicatorSharedElement() {
        var transitionScope: SharedTransitionScope? = null
        var visible by mutableStateOf(false)
        val testTag = "progress_indicator_test"
        val backgroundColor = Color.Gray
        val contentColor = Color.Blue

        rule.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(1f),
                LocalLookaheadAnimationVisualDebugConfig provides
                    createLookaheadAnimationVisualDebugConfig(
                        showKeyLabels = false,
                        overlayColor = Color.Transparent,
                        multipleMatchesColor = Color.Transparent,
                        unmatchedElementColor = Color.Transparent,
                        inactiveElementColor = Color.Transparent,
                        showActiveElementVisualizations = false,
                    ),
            ) {
                SharedTransitionLayout(
                    Modifier.requiredSize(100.dp).background(backgroundColor).testTag(testTag)
                ) {
                    transitionScope = this
                    AnimatedContent(
                        targetState = visible,
                        modifier = Modifier.fillMaxSize(),
                        transitionSpec = {
                            (EnterTransition.None togetherWith ExitTransition.None).using(
                                SizeTransform(clip = false)
                            )
                        },
                    ) { isScreenA ->
                        Box(modifier = Modifier.fillMaxSize()) {
                            if (!isScreenA) {
                                Box(
                                    modifier =
                                        Modifier.sharedElement(
                                                rememberSharedContentState(key = "key"),
                                                this@AnimatedContent,
                                                boundsTransform = { _, _ -> tween(400) },
                                            )
                                            .size(50.dp)
                                            .background(contentColor)
                                            .align(Alignment.CenterEnd)
                                )
                            } else {
                                Box(
                                    modifier =
                                        Modifier.sharedElement(
                                                rememberSharedContentState(key = "key"),
                                                this@AnimatedContent,
                                                boundsTransform = { _, _ -> tween(400) },
                                            )
                                            .size(80.dp)
                                            .background(contentColor)
                                            .align(Alignment.CenterStart)
                                )
                            }
                        }
                    }
                }
            }
        }

        rule.mainClock.autoAdvance = false

        rule.runOnIdle { visible = true }

        while (transitionScope?.isTransitionActive != true) {
            rule.waitForIdle()
            rule.mainClock.advanceTimeByFrame()
        }

        // At reverseProgress == 0f, strokeWidth is 4dp (2px inward), so y = 4 at x = width / 2
        // starts as backgroundColor. Once the progress animation runs during the active transition,
        // strokeWidth grows past 8dp (4px inward) and paints (width / 2, 4).
        var sawAnimatedInnerBorderPixel = false

        while (transitionScope?.isTransitionActive != false) {
            rule.onNodeWithTag(testTag).captureToImage().run {
                val pixelMap = toPixelMap()

                for (x in 0 until width) {
                    for (y in 0 until height) {
                        val isBorderPixel = x == 0 || x == width - 1 || y == 0 || y == height - 1
                        if (isBorderPixel) {
                            val pixelColor = pixelMap[x, y]
                            if (pixelColor == backgroundColor || pixelColor == contentColor) {
                                throw AssertionError(
                                    "Expected a progress indicator color on the border at ($x, $y), " +
                                        "but found background or content color."
                                )
                            }
                        }
                    }
                }

                if (pixelMap[width / 2, 4] != backgroundColor) {
                    sawAnimatedInnerBorderPixel = true
                }
            }
            rule.waitForIdle()
            rule.mainClock.advanceTimeByFrame()
        }

        assertTrue(
            "Expected progress indicator border width to animate during active transition",
            sawAnimatedInnerBorderPixel,
        )

        // Verify progress animations detach and stop cleanly once the transition is idle.
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
    }

    @Test
    fun testInactiveAndActiveSharedElements() {
        var transitionScope: SharedTransitionScope? = null
        var visible by mutableStateOf(false)
        var currentBounds: Rect? by mutableStateOf(null)
        val testTag = "inactive_active_test"

        val backgroundColor = Color.Gray
        val contentColor = Color.Blue

        val activeColor = Color.Red
        val inactiveColor = Color.Green
        val unmatchedColor = Color.Yellow

        rule.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(1f),
                LocalLookaheadAnimationVisualDebugConfig provides
                    createLookaheadAnimationVisualDebugConfig(
                        showKeyLabels = false,
                        activeElementColor = activeColor,
                        overlayColor = Color.Transparent,
                        multipleMatchesColor = Color.Transparent,
                        unmatchedElementColor = unmatchedColor,
                        inactiveElementColor = inactiveColor,
                    ),
            ) {
                SharedTransitionLayout(
                    Modifier.requiredSize(200.dp).background(backgroundColor).testTag(testTag)
                ) {
                    transitionScope = this
                    AnimatedContent(
                        targetState = visible,
                        modifier = Modifier.fillMaxSize(),
                        transitionSpec = {
                            (EnterTransition.None togetherWith ExitTransition.None).using(
                                SizeTransform(clip = false)
                            )
                        },
                    ) { isScreenB ->
                        Box(modifier = Modifier.fillMaxSize()) {
                            Box(
                                modifier =
                                    Modifier.onGloballyPositioned {
                                            currentBounds = it.boundsInRoot()
                                        }
                                        .sharedElement(
                                            rememberSharedContentState(key = "inactive_key"),
                                            this@AnimatedContent,
                                            boundsTransform = { _, _ -> tween(10) },
                                        )
                                        .size(50.dp)
                                        .background(contentColor)
                                        .align(Alignment.CenterEnd)
                            )

                            Box(
                                modifier =
                                    Modifier.sharedElement(
                                            rememberSharedContentState(key = "active_key"),
                                            this@AnimatedContent,
                                            boundsTransform = { _, _ -> tween(200) },
                                        )
                                        .size(if (isScreenB) 80.dp else 50.dp)
                                        .background(contentColor)
                                        .align(Alignment.CenterStart)
                            )
                        }
                    }
                }
            }
        }

        rule.mainClock.autoAdvance = false

        rule.runOnIdle { visible = true }

        while (transitionScope?.isTransitionActive != true) {
            rule.waitForIdle()
            rule.mainClock.advanceTimeByFrame()
        }

        while (transitionScope?.isTransitionActive != false) {
            rule.onNodeWithTag(testTag).captureToImage().run {
                val pixelMap = toPixelMap()

                for (x in 0 until width) {
                    for (y in 0 until height) {
                        val isBorderPixel = x == 0 || x == width - 1 || y == 0 || y == height - 1
                        if (isBorderPixel) {
                            val pixelColor = pixelMap[x, y]
                            if (pixelColor == backgroundColor || pixelColor == contentColor) {
                                throw AssertionError(
                                    "Expected a progress indicator color on the border at ($x, $y), " +
                                        "but found background or content color."
                                )
                            }
                        }
                    }
                }
                if (rule.mainClock.currentTime > 20) {
                    val bounds = currentBounds!!

                    for (x in 0 until width) {
                        for (y in 0 until height) {
                            val leftEdge =
                                x == bounds.left.roundToInt() &&
                                    y >= bounds.top.roundToInt() &&
                                    y <= bounds.bottom.roundToInt()
                            val topEdge =
                                y == bounds.top.roundToInt() &&
                                    x >= bounds.left.roundToInt() &&
                                    x <= (bounds.right.roundToInt() - 6)
                            val bottomEdge =
                                y == bounds.bottom.roundToInt() &&
                                    x >= bounds.left.roundToInt() &&
                                    x <= (bounds.right.roundToInt() - 6)

                            // Omit last 6 pixels of rightEdge from check for animated progress
                            // indicator
                            val currentBorderPixel = leftEdge || topEdge || bottomEdge

                            if (currentBorderPixel) {
                                val pixelColor = pixelMap[x, y]
                                if (pixelColor != inactiveColor) {
                                    throw AssertionError(
                                        "Expected inactive color ($inactiveColor) at ($x, $y), " +
                                            "but found ($pixelColor)."
                                    )
                                }
                            }
                        }
                    }
                }
            }
            rule.waitForIdle()
            rule.mainClock.advanceTimeByFrame()
        }
    }

    @Test
    fun testUnmatched() {
        var transitionScope: SharedTransitionScope? = null
        var visible by mutableStateOf(false)
        var targetBounds: Rect? = null
        val testTag = "unmatched_test"
        val unmatchedColor = Color.Red
        val matchedColor = Color.Green
        val backgroundColor = Color.Gray
        val contentColor = Color.Blue

        rule.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(1f),
                LocalLookaheadAnimationVisualDebugConfig provides
                    createLookaheadAnimationVisualDebugConfig(
                        showKeyLabels = true,
                        activeElementColor = matchedColor,
                        overlayColor = Color.Transparent,
                        multipleMatchesColor = Color.Transparent,
                        unmatchedElementColor = unmatchedColor,
                        inactiveElementColor = Color.Transparent,
                    ),
            ) {
                SharedTransitionLayout(
                    Modifier.requiredSize(100.dp).background(backgroundColor).testTag(testTag)
                ) {
                    transitionScope = this
                    AnimatedContent(
                        targetState = visible,
                        modifier = Modifier.fillMaxSize(),
                        transitionSpec = {
                            (EnterTransition.None togetherWith ExitTransition.None).using(
                                SizeTransform(clip = false)
                            )
                        },
                    ) { isScreenA ->
                        Box(modifier = Modifier.fillMaxSize()) {
                            if (!isScreenA) {
                                Box(
                                    modifier =
                                        Modifier.onGloballyPositioned {
                                                targetBounds = it.boundsInRoot()
                                            }
                                            .sharedElement(
                                                rememberSharedContentState(key = "unmatch1"),
                                                this@AnimatedContent,
                                                boundsTransform = { _, _ -> tween(50) },
                                            )
                                            .size(70.dp)
                                            .background(contentColor)
                                            .align(Alignment.CenterEnd)
                                )
                                Box(
                                    modifier =
                                        Modifier.sharedElement(
                                                rememberSharedContentState(key = "match"),
                                                this@AnimatedContent,
                                                boundsTransform = { _, _ -> tween(50) },
                                            )
                                            .size(10.dp)
                                            .background(contentColor)
                                            .align(Alignment.TopStart)
                                )
                            } else {
                                Box(
                                    modifier =
                                        Modifier.onGloballyPositioned {
                                                targetBounds = it.boundsInRoot()
                                            }
                                            .sharedElement(
                                                rememberSharedContentState(key = "unmatch2"),
                                                this@AnimatedContent,
                                                boundsTransform = { _, _ -> tween(50) },
                                            )
                                            .size(90.dp)
                                            .background(contentColor)
                                            .align(Alignment.CenterStart)
                                )
                                Box(
                                    modifier =
                                        Modifier.sharedElement(
                                                rememberSharedContentState(key = "match"),
                                                this@AnimatedContent,
                                                boundsTransform = { _, _ -> tween(50) },
                                            )
                                            .size(20.dp)
                                            .background(contentColor)
                                            .align(Alignment.TopStart)
                                )
                            }
                        }
                    }
                }
            }
        }

        rule.mainClock.autoAdvance = false

        rule.runOnIdle { visible = true }

        while (transitionScope?.isTransitionActive != true) {
            rule.waitForIdle()
            rule.mainClock.advanceTimeByFrame()
        }

        val bounds = targetBounds!!

        while (transitionScope?.isTransitionActive != false) {
            rule.onNodeWithTag(testTag).captureToImage().run {
                val pixelMap = toPixelMap()
                val rightX = bounds.right.roundToInt().coerceIn(0, width - 1)
                var checkedPixels = 0
                for (y in (bounds.top.roundToInt() + 6)..(bounds.bottom.roundToInt() - 6)) {
                    if (y in 0 until height) {
                        checkedPixels++
                        val pixelColor = pixelMap[rightX, y]
                        if (pixelColor == backgroundColor || pixelColor == contentColor) {
                            throw AssertionError(
                                "Expected unmatched border color at ($rightX, $y), " +
                                    "but found $pixelColor."
                            )
                        }
                    }
                }
                assertTrue("Expected non-empty border range to check", checkedPixels > 0)
            }
            rule.waitForIdle()
            rule.mainClock.advanceTimeByFrame()
        }
    }

    @Test
    fun testMultipleMatches() {
        var transitionScope: SharedTransitionScope? = null
        var visible by mutableStateOf(false)
        val testTag = "multiple_matches_test"
        val multipleMatchesColor = Color.Red
        val matchedColor = Color.Green
        val backgroundColor = Color.Gray
        val contentColor = Color.Blue

        rule.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(1f),
                LocalLookaheadAnimationVisualDebugConfig provides
                    createLookaheadAnimationVisualDebugConfig(
                        showKeyLabels = true,
                        activeElementColor = matchedColor,
                        overlayColor = Color.Transparent,
                        multipleMatchesColor = multipleMatchesColor,
                        unmatchedElementColor = Color.Transparent,
                        inactiveElementColor = Color.Transparent,
                    ),
            ) {
                SharedTransitionLayout(
                    Modifier.requiredSize(100.dp).background(backgroundColor).testTag(testTag)
                ) {
                    transitionScope = this
                    AnimatedContent(
                        targetState = visible,
                        modifier = Modifier.fillMaxSize(),
                        transitionSpec = {
                            (EnterTransition.None togetherWith ExitTransition.None).using(
                                SizeTransform(clip = false)
                            )
                        },
                    ) { isScreenA ->
                        Box(modifier = Modifier.fillMaxSize()) {
                            if (!isScreenA) {
                                Box(
                                    modifier =
                                        Modifier.sharedElement(
                                                rememberSharedContentState(key = "duplicate"),
                                                this@AnimatedContent,
                                                boundsTransform = { _, _ -> tween(50) },
                                            )
                                            .size(70.dp)
                                            .background(contentColor)
                                            .align(Alignment.CenterEnd)
                                )
                            } else {
                                Box(
                                    modifier =
                                        Modifier.sharedElement(
                                                rememberSharedContentState(key = "duplicate"),
                                                this@AnimatedContent,
                                                boundsTransform = { _, _ -> tween(50) },
                                            )
                                            .size(90.dp)
                                            .background(contentColor)
                                            .align(Alignment.CenterStart)
                                )
                                Box(
                                    modifier =
                                        Modifier.sharedElement(
                                                rememberSharedContentState(key = "duplicate"),
                                                this@AnimatedContent,
                                                boundsTransform = { _, _ -> tween(50) },
                                            )
                                            .size(90.dp)
                                            .background(contentColor)
                                            .align(Alignment.CenterStart)
                                )
                            }
                        }
                    }
                }
            }
        }

        rule.mainClock.autoAdvance = false

        rule.runOnIdle { visible = true }

        while (transitionScope?.isTransitionActive != true) {
            rule.waitForIdle()
            rule.mainClock.advanceTimeByFrame()
        }

        var framesWithMultipleMatchesColor = 0
        while (transitionScope?.isTransitionActive != false) {
            val pixelMap = rule.onNodeWithTag(testTag).captureToImage().toPixelMap()
            if (pixelMap.containsColor(multipleMatchesColor)) {
                framesWithMultipleMatchesColor++
            }
            rule.waitForIdle()
            rule.mainClock.advanceTimeByFrame()
        }
        assertTrue(
            "Expected multiple-matches color to be drawn during the transition",
            framesWithMultipleMatchesColor > 0,
        )
    }

    @Test
    fun testInactiveElementSharedElement() {
        var transitionScope: SharedTransitionScope? = null
        var visible by mutableStateOf(false)
        var currentBounds: Rect? by mutableStateOf(null)
        val testTag = "inactive_element_test"
        val borderColor = Color.Red
        val inactiveColor = Color.Black
        val backgroundColor = Color.Gray
        val contentColor = Color.Blue

        rule.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(1f),
                LocalLookaheadAnimationVisualDebugConfig provides
                    createLookaheadAnimationVisualDebugConfig(
                        showKeyLabels = true,
                        activeElementColor = borderColor,
                        overlayColor = Color.Transparent,
                        multipleMatchesColor = Color.Transparent,
                        unmatchedElementColor = Color.Transparent,
                        inactiveElementColor = inactiveColor,
                    ),
            ) {
                SharedTransitionLayout(
                    Modifier.requiredSize(50.dp).background(backgroundColor).testTag(testTag)
                ) {
                    transitionScope = this
                    AnimatedContent(
                        targetState = visible,
                        modifier = Modifier.fillMaxSize(),
                        transitionSpec = {
                            (EnterTransition.None togetherWith ExitTransition.None).using(
                                SizeTransform(clip = false)
                            )
                        },
                    ) { isScreenA ->
                        Box(modifier = Modifier.fillMaxSize()) {
                            val sharedState = rememberSharedContentState(key = "key")

                            Box(
                                modifier =
                                    Modifier.onGloballyPositioned {
                                            currentBounds = it.boundsInRoot()
                                        }
                                        .sharedElement(sharedState, this@AnimatedContent)
                                        .size(if (isScreenA) 40.dp else 30.dp)
                                        .background(contentColor)
                                        .align(
                                            if (isScreenA) Alignment.CenterStart
                                            else Alignment.CenterEnd
                                        )
                            )
                        }
                    }
                }
            }
        }

        rule.mainClock.autoAdvance = false

        rule.waitForIdle()

        assert(transitionScope?.isTransitionActive == false)

        rule.onNodeWithTag(testTag).captureToImage().run {
            val pixelMap = toPixelMap()

            val bounds = currentBounds!!

            for (x in 0 until width) {
                for (y in 0 until height) {
                    val leftEdge =
                        x == bounds.left.roundToInt() &&
                            y >= bounds.top.roundToInt() &&
                            y <= bounds.bottom.roundToInt()
                    val rightEdge =
                        x == bounds.right.roundToInt() &&
                            y >= bounds.top.roundToInt() &&
                            y <= bounds.bottom.roundToInt()
                    val topEdge =
                        y == bounds.top.roundToInt() &&
                            x >= bounds.left.roundToInt() &&
                            x <= bounds.right.roundToInt()
                    val bottomEdge =
                        y == bounds.bottom.roundToInt() &&
                            x >= bounds.left.roundToInt() &&
                            x <= bounds.right.roundToInt()

                    val currentBorderPixel = leftEdge || rightEdge || topEdge || bottomEdge

                    if (currentBorderPixel) {
                        val pixelColor = pixelMap[x, y]
                        if (pixelColor == backgroundColor || pixelColor == contentColor) {
                            throw AssertionError(
                                "Expected a bounds color on the border at ($x, $y), " +
                                    "but found background or content color."
                            )
                        }
                    }
                }
            }
        }
    }

    @Test
    fun testShowKeyLabels() {
        var transitionScope: SharedTransitionScope? = null
        var visible by mutableStateOf(false)
        var showKeyLabels by mutableStateOf(false)
        val testTag = "show_keys_test"
        val animationColor = Color.Red
        val backgroundColor = Color.Gray
        val contentColor = Color.Blue

        rule.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(1f),
                LocalLookaheadAnimationVisualDebugConfig provides
                    LookaheadAnimationVisualDebugConfig(
                        showKeyLabels = showKeyLabels,
                        activeElementColor = animationColor,
                    ),
            ) {
                SharedTransitionLayout(
                    Modifier.requiredSize(120.dp).background(backgroundColor).testTag(testTag)
                ) {
                    transitionScope = this
                    AnimatedContent(
                        targetState = visible,
                        modifier = Modifier.fillMaxSize(),
                        transitionSpec = {
                            (EnterTransition.None togetherWith ExitTransition.None).using(
                                SizeTransform(clip = false)
                            )
                        },
                    ) { isScreenA ->
                        Box(modifier = Modifier.fillMaxSize()) {
                            if (!isScreenA) {
                                Box(
                                    modifier =
                                        Modifier.sharedElement(
                                                rememberSharedContentState(key = "key"),
                                                this@AnimatedContent,
                                                boundsTransform = { _, _ -> tween(200) },
                                            )
                                            .size(60.dp)
                                            .background(contentColor)
                                            .align(Alignment.CenterEnd)
                                )
                            } else {
                                Box(
                                    modifier =
                                        Modifier.sharedElement(
                                                rememberSharedContentState(key = "key"),
                                                this@AnimatedContent,
                                                boundsTransform = { _, _ -> tween(200) },
                                            )
                                            .size(80.dp)
                                            .background(contentColor)
                                            .align(Alignment.CenterStart)
                                )
                            }
                        }
                    }
                }
            }
        }

        rule.mainClock.autoAdvance = false

        rule.runOnIdle { visible = true }

        while (transitionScope?.isTransitionActive != true) {
            rule.waitForIdle()
            rule.mainClock.advanceTimeByFrame()
        }

        val withoutLabels = rule.onNodeWithTag(testTag).captureToImage().toPixelMap()

        // autoAdvance is off, so advance a frame for the config change to be drawn.
        rule.runOnIdle { showKeyLabels = true }
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()
        val withLabels = rule.onNodeWithTag(testTag).captureToImage().toPixelMap()

        // Key labels are drawn on a translucent white background, which produces light pixels
        // that are otherwise absent when an explicit activeElementColor is used.
        val lightPixelsWithout = withoutLabels.countLightPixels()
        val lightPixelsWith = withLabels.countLightPixels()
        assertTrue(
            "Expected key label pixels to be drawn when showKeyLabels = true " +
                "(light pixels before=$lightPixelsWithout, after=$lightPixelsWith)",
            lightPixelsWith > lightPixelsWithout + 20,
        )

        // Turning showKeyLabels back off removes the key label pixels.
        rule.runOnIdle { showKeyLabels = false }
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()
        val lightPixelsAfterHiding =
            rule.onNodeWithTag(testTag).captureToImage().toPixelMap().countLightPixels()
        assertTrue(
            "Expected key label pixels to be removed when showKeyLabels = false " +
                "(light pixels with=$lightPixelsWith, after hiding=$lightPixelsAfterHiding)",
            lightPixelsAfterHiding < lightPixelsWith - 20,
        )
    }

    @Test
    fun testPublicDefaultConfig() {
        var transitionScope: SharedTransitionScope? = null
        var visible by mutableStateOf(false)
        var currentBounds: Rect? by mutableStateOf(null)
        val testTag = "public_default_config_test"
        val backgroundColor = Color.Gray
        val contentColor = Color.Blue

        rule.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(1f),
                LocalLookaheadAnimationVisualDebugConfig provides
                    LookaheadAnimationVisualDebugConfig(),
            ) {
                SharedTransitionLayout(
                    Modifier.requiredSize(100.dp).background(backgroundColor).testTag(testTag)
                ) {
                    transitionScope = this
                    AnimatedContent(
                        targetState = visible,
                        modifier = Modifier.fillMaxSize(),
                        transitionSpec = {
                            (EnterTransition.None togetherWith ExitTransition.None).using(
                                SizeTransform(clip = false)
                            )
                        },
                    ) { isScreenA ->
                        Box(modifier = Modifier.fillMaxSize()) {
                            Box(
                                modifier =
                                    Modifier.onGloballyPositioned {
                                            currentBounds = it.boundsInRoot()
                                        }
                                        .sharedElement(
                                            rememberSharedContentState(key = "public_default_key"),
                                            this@AnimatedContent,
                                            boundsTransform = { _, _ -> tween(100) },
                                        )
                                        .size(if (isScreenA) 50.dp else 30.dp)
                                        .background(contentColor)
                                        .align(
                                            if (isScreenA) Alignment.CenterStart
                                            else Alignment.CenterEnd
                                        )
                            )
                        }
                    }
                }
            }
        }

        rule.mainClock.autoAdvance = false
        rule.waitForIdle()

        // Idle: inactive element border should be drawn using the default config.
        val idleBounds = currentBounds!!
        val idleMap = rule.onNodeWithTag(testTag).captureToImage().toPixelMap()
        val idleBorderPixel =
            idleMap[idleBounds.left.roundToInt(), idleBounds.center.y.roundToInt()]
        assertNotEquals(backgroundColor, idleBorderPixel)
        assertNotEquals(contentColor, idleBorderPixel)

        // Active transition: overlay and active element center visualization should be drawn.
        rule.runOnIdle { visible = true }
        while (transitionScope?.isTransitionActive != true) {
            rule.waitForIdle()
            rule.mainClock.advanceTimeByFrame()
        }

        val activeBounds = currentBounds!!
        val activeMap = rule.onNodeWithTag(testTag).captureToImage().toPixelMap()
        val activeCenterPixel =
            activeMap[activeBounds.center.x.roundToInt(), activeBounds.center.y.roundToInt()]
        assertNotEquals(backgroundColor, activeCenterPixel)
        assertNotEquals(contentColor, activeCenterPixel)

        // Outside the centered element and away from outer progress border: overlay should tint bg.
        val overlayPixel = activeMap[10, 10]
        assertNotEquals(backgroundColor, overlayPixel)
        assertNotEquals(contentColor, overlayPixel)
    }

    @Test
    fun testSubtreeColorOverrideWithCopy() {
        var overrideScope: SharedTransitionScope? = null
        var resetScope: SharedTransitionScope? = null
        var observedOverrideConfig: LookaheadAnimationVisualDebugConfig? = null
        var visible by mutableStateOf(false)
        val overrideTag = "subtree_override_color"
        val resetTag = "subtree_reset_color"
        val outerColor = Color.Red
        val overrideColor = Color.Green
        val backgroundColor = Color.Gray
        val contentColor = Color.Blue

        rule.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(1f),
                LocalLookaheadAnimationVisualDebugConfig provides
                    LookaheadAnimationVisualDebugConfig(
                        showKeyLabels = true,
                        activeElementColor = outerColor,
                    ),
            ) {
                Column {
                    // Override activeElementColor while preserving showKeyLabels = true.
                    CompositionLocalProvider(
                        LocalLookaheadAnimationVisualDebugConfig provides
                            LocalLookaheadAnimationVisualDebugConfig.current?.copy(
                                activeElementColor = overrideColor
                            )
                    ) {
                        observedOverrideConfig = LocalLookaheadAnimationVisualDebugConfig.current
                        SharedTransitionLayout(
                            Modifier.size(100.dp).background(backgroundColor).testTag(overrideTag)
                        ) {
                            overrideScope = this
                            AnimatedContent(
                                targetState = visible,
                                modifier = Modifier.fillMaxSize(),
                                transitionSpec = {
                                    (EnterTransition.None togetherWith ExitTransition.None).using(
                                        SizeTransform(clip = false)
                                    )
                                },
                            ) { isScreenA ->
                                Box(modifier = Modifier.fillMaxSize()) {
                                    Box(
                                        modifier =
                                            Modifier.sharedElement(
                                                    rememberSharedContentState(
                                                        key = "override_key"
                                                    ),
                                                    this@AnimatedContent,
                                                    boundsTransform = { _, _ -> tween(100) },
                                                )
                                                .size(if (isScreenA) 70.dp else 50.dp)
                                                .background(contentColor)
                                                .align(
                                                    if (isScreenA) Alignment.CenterStart
                                                    else Alignment.CenterEnd
                                                )
                                    )
                                }
                            }
                        }

                        // Reset activeElementColor back to Color.Unspecified for default colors.
                        CompositionLocalProvider(
                            LocalLookaheadAnimationVisualDebugConfig provides
                                LocalLookaheadAnimationVisualDebugConfig.current?.copy(
                                    activeElementColor = Color.Unspecified
                                )
                        ) {
                            SharedTransitionLayout(
                                Modifier.size(100.dp).background(backgroundColor).testTag(resetTag)
                            ) {
                                resetScope = this
                                AnimatedContent(
                                    targetState = visible,
                                    modifier = Modifier.fillMaxSize(),
                                    transitionSpec = {
                                        (EnterTransition.None togetherWith ExitTransition.None)
                                            .using(SizeTransform(clip = false))
                                    },
                                ) { isScreenA ->
                                    Box(modifier = Modifier.fillMaxSize()) {
                                        Box(
                                            modifier =
                                                Modifier.sharedElement(
                                                        rememberSharedContentState(
                                                            key = "reset_default_color_key"
                                                        ),
                                                        this@AnimatedContent,
                                                        boundsTransform = { _, _ -> tween(100) },
                                                    )
                                                    .size(if (isScreenA) 70.dp else 50.dp)
                                                    .background(contentColor)
                                                    .align(
                                                        if (isScreenA) Alignment.CenterStart
                                                        else Alignment.CenterEnd
                                                    )
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        rule.mainClock.autoAdvance = false
        rule.runOnIdle { visible = true }

        while (
            overrideScope?.isTransitionActive != true || resetScope?.isTransitionActive != true
        ) {
            rule.waitForIdle()
            rule.mainClock.advanceTimeByFrame()
        }

        assertEquals(true, observedOverrideConfig?.showKeyLabels)
        assertEquals(overrideColor, observedOverrideConfig?.activeElementColor)

        // First layout draws the overridden color and never the outer color.
        val overrideMap = rule.onNodeWithTag(overrideTag).captureToImage().toPixelMap()
        assertTrue(
            "Expected overridden activeElementColor to be drawn",
            overrideMap.containsColor(overrideColor),
        )
        assertFalse(
            "Expected outer activeElementColor not to be drawn in overridden subtree",
            overrideMap.containsColor(outerColor),
        )

        // Second layout resets to Color.Unspecified -> uses default helper colors, not red/green.
        val resetMap = rule.onNodeWithTag(resetTag).captureToImage().toPixelMap()
        assertFalse(
            "Expected outer activeElementColor not to be drawn after reset",
            resetMap.containsColor(outerColor),
        )
        assertFalse(
            "Expected overridden activeElementColor not to be drawn after reset",
            resetMap.containsColor(overrideColor),
        )
        assertTrue(
            "Expected a default per-element color to be drawn after reset",
            LookaheadAnimationVisualDebugHelper().colors.any { resetMap.containsColor(it) },
        )
    }

    @Test
    fun testSubtreeOverrideWhenDisabledIsNoOp() {
        var transitionScope: SharedTransitionScope? = null
        var visible by mutableStateOf(false)
        val testTag = "disabled_subtree_override_test"
        val overallColor = Color.Gray

        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                // No outer config provided (default is null); copy() evaluates to null -> no-op.
                CompositionLocalProvider(
                    LocalLookaheadAnimationVisualDebugConfig provides
                        LocalLookaheadAnimationVisualDebugConfig.current?.copy(
                            activeElementColor = Color.Green
                        )
                ) {
                    SharedTransitionLayout(
                        Modifier.requiredSize(50.dp).background(overallColor).testTag(testTag)
                    ) {
                        transitionScope = this
                        AnimatedContent(
                            targetState = visible,
                            modifier = Modifier.fillMaxSize(),
                            transitionSpec = {
                                (EnterTransition.None togetherWith ExitTransition.None).using(
                                    SizeTransform(clip = false)
                                )
                            },
                        ) { isScreenA ->
                            Box(modifier = Modifier.fillMaxSize()) {
                                Box(
                                    modifier =
                                        Modifier.sharedElement(
                                                rememberSharedContentState(key = "noop_key"),
                                                this@AnimatedContent,
                                                boundsTransform = { _, _ -> tween(50) },
                                            )
                                            .size(if (isScreenA) 30.dp else 20.dp)
                                            .background(overallColor)
                                            .align(
                                                if (isScreenA) Alignment.CenterStart
                                                else Alignment.CenterEnd
                                            )
                                )
                            }
                        }
                    }
                }
            }
        }

        rule.mainClock.autoAdvance = false
        rule.runOnIdle { visible = true }

        while (transitionScope?.isTransitionActive != true) {
            rule.waitForIdle()
            rule.mainClock.advanceTimeByFrame()
        }

        while (transitionScope?.isTransitionActive != false) {
            rule.onNodeWithTag(testTag).captureToImage().assertPixels { overallColor }
            rule.waitForIdle()
            rule.mainClock.advanceTimeByFrame()
        }
    }

    @Test
    fun testDynamicConfigUpdateDoesNotRecomposeSubtree() {
        var debugConfig by mutableStateOf<LookaheadAnimationVisualDebugConfig?>(null)
        val state = DynamicConfigTestState()
        val testTag = "dynamic_config_test"
        val contentColor = Color.Blue

        rule.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(1f),
                LocalLookaheadAnimationVisualDebugConfig provides debugConfig,
            ) {
                DynamicConfigTestSubtree(
                    state = state,
                    testTag = testTag,
                    backgroundColor = Color.Gray,
                    contentColor = contentColor,
                )
            }
        }

        rule.mainClock.autoAdvance = false
        rule.runOnIdle { state.visible = true }

        while (state.transitionScope?.isTransitionActive != true) {
            rule.waitForIdle()
            rule.mainClock.advanceTimeByFrame()
        }

        val compositionCountBeforeConfigUpdates = state.compositionCount

        // Initially null -> no debug colors drawn.
        rule.onNodeWithTag(testTag).captureToImage().toPixelMap().let {
            assertFalse(it.containsColor(Color.Red))
            assertFalse(it.containsColor(Color.Green))
        }

        // Enable dynamically with Red -> draws Red without recomposing subtree. autoAdvance is
        // off, so advance a frame for each config change to be drawn.
        rule.runOnIdle {
            debugConfig = LookaheadAnimationVisualDebugConfig(activeElementColor = Color.Red)
        }
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()
        rule.onNodeWithTag(testTag).captureToImage().toPixelMap().let {
            assertTrue("Expected Red to be drawn", it.containsColor(Color.Red))
            assertFalse(it.containsColor(Color.Green))
        }
        assertEquals(compositionCountBeforeConfigUpdates, state.compositionCount)

        // Change dynamically to Green -> draws Green without recomposing subtree.
        rule.runOnIdle {
            debugConfig = LookaheadAnimationVisualDebugConfig(activeElementColor = Color.Green)
        }
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()
        rule.onNodeWithTag(testTag).captureToImage().toPixelMap().let {
            assertTrue("Expected Green to be drawn", it.containsColor(Color.Green))
            assertFalse(it.containsColor(Color.Red))
        }
        assertEquals(compositionCountBeforeConfigUpdates, state.compositionCount)

        // Disable dynamically back to null -> clears visualization without recomposing subtree.
        rule.runOnIdle { debugConfig = null }
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()
        rule.onNodeWithTag(testTag).captureToImage().toPixelMap().let {
            assertFalse(it.containsColor(Color.Red))
            assertFalse(it.containsColor(Color.Green))
        }
        assertEquals(compositionCountBeforeConfigUpdates, state.compositionCount)
    }

    private fun PixelMap.containsColor(color: Color): Boolean {
        for (x in 0 until width) {
            for (y in 0 until height) {
                if (this[x, y] == color) return true
            }
        }
        return false
    }

    /** Counts pixels whose red, green, and blue channels are all light (>= 0.55). */
    private fun PixelMap.countLightPixels(): Int {
        var count = 0
        for (x in 0 until width) {
            for (y in 0 until height) {
                val c = this[x, y]
                if (c.red >= 0.55f && c.green >= 0.55f && c.blue >= 0.55f) count++
            }
        }
        return count
    }

    @androidx.compose.runtime.Stable
    private class DynamicConfigTestState {
        var visible by mutableStateOf(false)
        var transitionScope: SharedTransitionScope? = null
        var currentCenter: Offset? = null
        var compositionCount = 0
    }

    @Composable
    private fun DynamicConfigTestSubtree(
        state: DynamicConfigTestState,
        testTag: String,
        backgroundColor: Color,
        contentColor: Color,
    ) {
        state.compositionCount++
        SharedTransitionLayout(
            Modifier.requiredSize(80.dp).background(backgroundColor).testTag(testTag)
        ) {
            state.transitionScope = this
            DynamicConfigAnimatedBox(state, contentColor)
        }
    }

    @Composable
    private fun SharedTransitionScope.DynamicConfigAnimatedBox(
        state: DynamicConfigTestState,
        contentColor: Color,
    ) {
        AnimatedContent(
            targetState = state.visible,
            modifier = Modifier.fillMaxSize(),
            transitionSpec = {
                (EnterTransition.None togetherWith ExitTransition.None).using(
                    SizeTransform(clip = false)
                )
            },
        ) { isScreenA ->
            Box(modifier = Modifier.fillMaxSize()) {
                Box(
                    modifier =
                        Modifier.onGloballyPositioned {
                                state.currentCenter = it.boundsInRoot().center
                            }
                            .sharedElement(
                                rememberSharedContentState(key = "dynamic_key"),
                                this@AnimatedContent,
                                boundsTransform = { _, _ -> tween(200) },
                            )
                            .size(if (isScreenA) 50.dp else 30.dp)
                            .background(contentColor)
                            .align(if (isScreenA) Alignment.CenterStart else Alignment.CenterEnd)
                )
            }
        }
    }
}
