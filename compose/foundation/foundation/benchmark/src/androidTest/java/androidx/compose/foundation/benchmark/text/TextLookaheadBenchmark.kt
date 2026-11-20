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

package androidx.compose.foundation.benchmark.text

import androidx.collection.longObjectMapOf
import androidx.compose.foundation.ComposeFoundationFlags
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.foundation.text.selection.LocalSelectionRegistrar
import androidx.compose.foundation.text.selection.SelectionRegistrarImpl
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.testutils.ComposeTestCase
import androidx.compose.testutils.benchmark.ComposeBenchmarkRule
import androidx.compose.testutils.doFramesUntilNoChangesPending
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.LookaheadScope
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.sp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assume
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Microbenchmark measuring Lookahead text approach layout passes with
 * [ComposeFoundationFlags.isTextLookaheadOptimizationEnabled] off (false) vs on (true).
 *
 * This benchmark measures the cost of text layout during size changes within [LookaheadScope]. When
 * the optimization flag is enabled, intermediate approach frames reuse lookahead paragraph layout
 * measurements, avoiding full text paragraph construction, minikin shaping, and heap allocations.
 *
 * Manual-only benchmark: Disabled on CI via [DoFullBenchmark] check. To run locally on a connected
 * physical device:
 * ```
 * ./gradlew :compose:foundation:foundation-benchmark:assembleAndroidTest
 * adb install -r -t out/androidx/compose/foundation/foundation-benchmark/build/outputs/apk/androidTest/release/foundation-benchmark-release-androidTest.apk
 * adb shell cmd package compile -m speed -f androidx.compose.foundation.benchmark.test
 * adb shell am instrument -w -r \
 *   -e class androidx.compose.foundation.benchmark.text.TextLookaheadBenchmark \
 *   -e runManualBenchmark true \
 *   -e additionalTestOutputDir /sdcard/Download \
 *   androidx.compose.foundation.benchmark.test/androidx.benchmark.junit4.AndroidBenchmarkRunner
 * ```
 *
 * Bug: 546240090
 */
@OptIn(ExperimentalFoundationApi::class)
@LargeTest
@RunWith(AndroidJUnit4::class)
class TextLookaheadBenchmark {

    @get:Rule val benchmarkRule = ComposeBenchmarkRule()

    private var originalFlag = false

    @Before
    fun setUp() {
        originalFlag = ComposeFoundationFlags.isTextLookaheadOptimizationEnabled
        Assume.assumeTrue(
            "Manual-only: run locally on a physical device. Pass -e runManualBenchmark true to execute. b/546240090",
            DoFullBenchmark ||
                InstrumentationRegistry.getArguments().getString("runManualBenchmark") == "true",
        )
    }

    @After
    fun tearDown() {
        ComposeFoundationFlags.isTextLookaheadOptimizationEnabled = originalFlag
    }

    private class TextLookaheadTestCase(
        val targetWidth: Int = 300,
        initialApproachWidth: Int = 100,
    ) : ComposeTestCase {
        val approachWidth = mutableIntStateOf(initialApproachWidth)

        @Composable
        override fun Content() {
            LookaheadScope {
                Box(
                    modifier =
                        Modifier.layout { measurable, _ ->
                            val width = if (isLookingAhead) targetWidth else approachWidth.intValue
                            val childConstraints = Constraints.fixed(width, 50)
                            val placeable = measurable.measure(childConstraints)
                            layout(placeable.width, placeable.height) { placeable.place(0, 0) }
                        }
                ) {
                    BasicText(
                        text = "My Recipes",
                        style = TextStyle(fontSize = 16.sp, textAlign = TextAlign.Center),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }

    private class RichTextLookaheadTestCase(
        val targetWidth: Int = 300,
        initialApproachWidth: Int = 100,
    ) : ComposeTestCase {
        val approachWidth = mutableIntStateOf(initialApproachWidth)
        val selectionRegistrar = SelectionRegistrarImpl()
        private val slotTag = "inlineSlot"

        private val contentA =
            mapOf(
                slotTag to
                    InlineTextContent(
                        Placeholder(
                            width = 20.sp,
                            height = 20.sp,
                            placeholderVerticalAlign = PlaceholderVerticalAlign.Center,
                        )
                    ) {
                        Box(modifier = Modifier.fillMaxSize().background(Color.Red))
                    }
            )

        private val contentB =
            mapOf(
                slotTag to
                    InlineTextContent(
                        Placeholder(
                            width = 28.sp,
                            height = 20.sp,
                            placeholderVerticalAlign = PlaceholderVerticalAlign.Center,
                        )
                    ) {
                        Box(modifier = Modifier.fillMaxSize().background(Color.Blue))
                    }
            )

        val inlineContentState = mutableStateOf(contentA)

        val text = buildAnnotatedString {
            append("Item ")
            appendInlineContent(slotTag, "[icon]")
            append(" with ")
            withLink(LinkAnnotation.Url("https://example.com")) { append("clickable link") }
        }

        fun togglePlaceholder() {
            inlineContentState.value =
                if (inlineContentState.value === contentA) contentB else contentA
        }

        fun ensureSelection() {
            val selectable = selectionRegistrar.selectables.firstOrNull() ?: return
            val sel = selectable.getSelectAllSelection() ?: return
            selectionRegistrar.subselections = longObjectMapOf(selectable.selectableId, sel)
        }

        @Composable
        override fun Content() {
            LookaheadScope {
                Box(
                    modifier =
                        Modifier.layout { measurable, _ ->
                            val width = if (isLookingAhead) targetWidth else approachWidth.intValue
                            val childConstraints = Constraints.fixed(width, 50)
                            val placeable = measurable.measure(childConstraints)
                            layout(placeable.width, placeable.height) { placeable.place(0, 0) }
                        }
                ) {
                    CompositionLocalProvider(LocalSelectionRegistrar provides selectionRegistrar) {
                        BasicText(
                            text = text,
                            style = TextStyle(fontSize = 16.sp, textAlign = TextAlign.Center),
                            inlineContent = inlineContentState.value,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }
    }

    @Test
    fun approachLayout_singleFrame_flagOff() {
        runSingleFrameBenchmark(enableFlag = false)
    }

    @Test
    fun approachLayout_singleFrame_flagOn() {
        runSingleFrameBenchmark(enableFlag = true)
    }

    @Test
    fun approachLayout_10Frames_flagOff() {
        run10FramesBenchmark(enableFlag = false)
    }

    @Test
    fun approachLayout_10Frames_flagOn() {
        run10FramesBenchmark(enableFlag = true)
    }

    @Test
    fun approachLayout_selectionLinksPlaceholders_replacePlaceholders_flagOff() {
        runRichTextBenchmark(enableFlag = false)
    }

    @Test
    fun approachLayout_selectionLinksPlaceholders_replacePlaceholders_flagOn() {
        runRichTextBenchmark(enableFlag = true)
    }

    private fun runSingleFrameBenchmark(enableFlag: Boolean) {
        ComposeFoundationFlags.isTextLookaheadOptimizationEnabled = enableFlag
        val testCase = TextLookaheadTestCase(targetWidth = 300, initialApproachWidth = 100)
        benchmarkRule.runBenchmarkFor({ testCase }) {
            benchmarkRule.runOnUiThread { doFramesUntilNoChangesPending() }

            val widths = intArrayOf(100, 200)
            var toggle = 0

            benchmarkRule.measureRepeatedOnUiThread {
                runWithMeasurementDisabled {
                    toggle = 1 - toggle
                    testCase.approachWidth.intValue = widths[toggle]
                    Snapshot.sendApplyNotifications()
                }
                measure()
                layout()
            }
        }
    }

    private fun run10FramesBenchmark(enableFlag: Boolean) {
        ComposeFoundationFlags.isTextLookaheadOptimizationEnabled = enableFlag
        val testCase = TextLookaheadTestCase(targetWidth = 300, initialApproachWidth = 100)
        benchmarkRule.runBenchmarkFor({ testCase }) {
            benchmarkRule.runOnUiThread { doFramesUntilNoChangesPending() }

            val exitWidths = intArrayOf(96, 95, 94, 93, 92, 91, 90, 89, 88, 87)

            benchmarkRule.measureRepeatedOnUiThread {
                for (i in 0 until 10) {
                    runWithMeasurementDisabled {
                        testCase.approachWidth.intValue = exitWidths[i]
                        Snapshot.sendApplyNotifications()
                    }
                    measure()
                    layout()
                }
            }
        }
    }

    private fun runRichTextBenchmark(enableFlag: Boolean) {
        ComposeFoundationFlags.isTextLookaheadOptimizationEnabled = enableFlag
        val testCase = RichTextLookaheadTestCase(targetWidth = 300, initialApproachWidth = 100)
        benchmarkRule.runBenchmarkFor({ testCase }) {
            benchmarkRule.runOnUiThread {
                doFramesUntilNoChangesPending()
                testCase.ensureSelection()
                doFramesUntilNoChangesPending()
            }

            val widths = intArrayOf(100, 200)
            var toggle = 0

            benchmarkRule.measureRepeatedOnUiThread {
                runWithMeasurementDisabled {
                    toggle = 1 - toggle
                    testCase.approachWidth.intValue = widths[toggle]
                    testCase.togglePlaceholder()
                    Snapshot.sendApplyNotifications()
                    // Re-establish active selection if cleared by transition/change so selection
                    // update paths run during approach frames.
                    testCase.ensureSelection()
                }
                measure()
                layout()
            }
        }
    }
}
