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

package androidx.compose.foundation.layout

import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.ReusableContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.LookaheadScope
import androidx.compose.ui.layout.approachLayout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.InspectableValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.MediumTest
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@MediumTest
class HoldSizeTest {
    @get:Rule val rule = createComposeRule()

    @Test
    fun holdSize_enabledAfterMeasuring_holdsSizeWhenContentRemoved() {
        var hasContent by mutableStateOf(true)
        rule.setContent {
            val density = LocalDensity.current
            Column(Modifier.size(with(density) { 300.toDp() })) {
                Box(Modifier.testTag("slot").holdSize(enabled = !hasContent)) {
                    if (hasContent) {
                        Box(
                            Modifier.size(with(density) { 120.toDp() }, with(density) { 80.toDp() })
                        )
                    }
                }
                Box(Modifier.size(with(density) { 100.toDp() }).testTag("sibling"))
            }
        }

        rule.runOnIdle { hasContent = false }

        val slotBounds = rule.onNodeWithTag("slot").fetchSemanticsNode().boundsInRoot
        val siblingTop = rule.onNodeWithTag("sibling").fetchSemanticsNode().boundsInRoot.top
        assertThat(slotBounds.width).isWithin(1f).of(120f)
        assertThat(slotBounds.height).isWithin(1f).of(80f)
        assertThat(siblingTop).isWithin(1f).of(80f)
    }

    @Test
    fun holdSize_disabledWhenContentRemoved_collapsesToZero() {
        var hasContent by mutableStateOf(true)
        rule.setContent {
            val density = LocalDensity.current
            Column(Modifier.size(with(density) { 300.toDp() })) {
                Box(Modifier.testTag("slot").holdSize(enabled = false)) {
                    if (hasContent) {
                        Box(
                            Modifier.size(with(density) { 120.toDp() }, with(density) { 80.toDp() })
                        )
                    }
                }
                Box(Modifier.size(with(density) { 100.toDp() }).testTag("sibling"))
            }
        }

        rule.runOnIdle { hasContent = false }

        val slotBounds = rule.onNodeWithTag("slot").fetchSemanticsNode().boundsInRoot
        val siblingTop = rule.onNodeWithTag("sibling").fetchSemanticsNode().boundsInRoot.top
        assertThat(slotBounds.width).isWithin(1f).of(0f)
        assertThat(slotBounds.height).isWithin(1f).of(0f)
        assertThat(siblingTop).isWithin(1f).of(0f)
    }

    @Test
    fun holdSize_enabledInitiallyWithoutPriorMeasurement_measuresNormally() {
        var enabled by mutableStateOf(true)
        var hasContent by mutableStateOf(true)
        rule.setContent {
            val density = LocalDensity.current
            Box(Modifier.size(with(density) { 300.toDp() })) {
                Box(Modifier.testTag("slot").holdSize(enabled = enabled)) {
                    if (hasContent) {
                        Box(
                            Modifier.size(with(density) { 120.toDp() }, with(density) { 80.toDp() })
                        )
                    }
                }
            }
        }
        val initialBounds = rule.onNodeWithTag("slot").fetchSemanticsNode().boundsInRoot

        rule.runOnIdle { hasContent = false }
        val emptyBounds = rule.onNodeWithTag("slot").fetchSemanticsNode().boundsInRoot

        rule.runOnIdle {
            hasContent = true
            enabled = false
        }
        rule.runOnIdle {
            enabled = true
            hasContent = false
        }
        val heldBounds = rule.onNodeWithTag("slot").fetchSemanticsNode().boundsInRoot

        assertThat(initialBounds.width).isWithin(1f).of(120f)
        assertThat(initialBounds.height).isWithin(1f).of(80f)
        assertThat(emptyBounds.width).isWithin(1f).of(0f)
        assertThat(emptyBounds.height).isWithin(1f).of(0f)
        assertThat(heldBounds.width).isWithin(1f).of(120f)
        assertThat(heldBounds.height).isWithin(1f).of(80f)
    }

    @Test
    fun holdSize_freezesLiveChildWhileEnabled_andResumesWhenDisabled() {
        var enabled by mutableStateOf(false)
        var childHeightPx by mutableIntStateOf(80)
        rule.setContent {
            val density = LocalDensity.current
            Box(Modifier.size(with(density) { 300.toDp() })) {
                Box(Modifier.testTag("slot").holdSize(enabled = enabled)) {
                    Box(
                        Modifier.size(
                            with(density) { 120.toDp() },
                            with(density) { childHeightPx.toDp() },
                        )
                    )
                }
            }
        }

        rule.runOnIdle {
            enabled = true
            childHeightPx = 180
        }
        val frozenBounds = rule.onNodeWithTag("slot").fetchSemanticsNode().boundsInRoot

        rule.runOnIdle { enabled = false }
        val resumedBounds = rule.onNodeWithTag("slot").fetchSemanticsNode().boundsInRoot

        assertThat(frozenBounds.height).isWithin(1f).of(80f)
        assertThat(resumedBounds.height).isWithin(1f).of(180f)
    }

    @Test
    fun holdSize_clampsToTighterConstraints_andRestoresWhenRelaxed() {
        var maxWidthPx by mutableIntStateOf(300)
        var maxHeightPx by mutableIntStateOf(300)
        var hasContent by mutableStateOf(true)
        rule.setContent {
            val density = LocalDensity.current
            Box(
                Modifier.sizeIn(
                    maxWidth = with(density) { maxWidthPx.toDp() },
                    maxHeight = with(density) { maxHeightPx.toDp() },
                )
            ) {
                Box(Modifier.testTag("slot").holdSize(enabled = !hasContent)) {
                    if (hasContent) {
                        Box(
                            Modifier.size(with(density) { 160.toDp() }, with(density) { 80.toDp() })
                        )
                    }
                }
            }
        }

        rule.runOnIdle {
            hasContent = false
            maxWidthPx = 90
            maxHeightPx = 50
        }
        val clampedBounds = rule.onNodeWithTag("slot").fetchSemanticsNode().boundsInRoot

        rule.runOnIdle {
            maxWidthPx = 300
            maxHeightPx = 300
        }
        val restoredBounds = rule.onNodeWithTag("slot").fetchSemanticsNode().boundsInRoot

        assertThat(clampedBounds.width).isWithin(1f).of(90f)
        assertThat(clampedBounds.height).isWithin(1f).of(50f)
        assertThat(restoredBounds.width).isWithin(1f).of(160f)
        assertThat(restoredBounds.height).isWithin(1f).of(80f)
    }

    @Test
    fun holdSize_expandsToLargerMinWidth_whileHoldingHeight() {
        var containerWidthPx by mutableIntStateOf(160)
        var hasContent by mutableStateOf(true)
        rule.setContent {
            val density = LocalDensity.current
            Box(Modifier.width(with(density) { containerWidthPx.toDp() })) {
                Box(Modifier.fillMaxWidth().testTag("slot").holdSize(enabled = !hasContent)) {
                    if (hasContent) {
                        Box(
                            Modifier.size(with(density) { 160.toDp() }, with(density) { 80.toDp() })
                        )
                    }
                }
            }
        }

        rule.runOnIdle {
            hasContent = false
            containerWidthPx = 260
        }

        val expandedBounds = rule.onNodeWithTag("slot").fetchSemanticsNode().boundsInRoot
        assertThat(expandedBounds.width).isWithin(1f).of(260f)
        assertThat(expandedBounds.height).isWithin(1f).of(80f)
    }

    @Test
    fun holdSize_whileEnabled_measuresChildrenWithFixedHeldConstraints() {
        var hasContent by mutableStateOf(true)
        var heldChildConstraints: Constraints? = null
        rule.setContent {
            val density = LocalDensity.current
            Box(Modifier.size(with(density) { 300.toDp() })) {
                Box(
                    Modifier.testTag("slot").holdSize(enabled = !hasContent).layout {
                        measurable,
                        constraints ->
                        if (!hasContent) heldChildConstraints = constraints
                        val placeable = measurable.measure(constraints)
                        layout(placeable.width, placeable.height) { placeable.place(0, 0) }
                    }
                ) {
                    if (hasContent) {
                        Box(
                            Modifier.size(with(density) { 120.toDp() }, with(density) { 80.toDp() })
                        )
                    } else {
                        Box(Modifier.matchParentSize().testTag("overlay"))
                        Box(
                            Modifier.requiredSize(
                                with(density) { 200.toDp() },
                                with(density) { 150.toDp() },
                            )
                        )
                    }
                }
            }
        }

        rule.runOnIdle { hasContent = false }

        val slotBounds = rule.onNodeWithTag("slot").fetchSemanticsNode().boundsInRoot
        val overlayBounds = rule.onNodeWithTag("overlay").fetchSemanticsNode().boundsInRoot
        assertThat(heldChildConstraints).isEqualTo(Constraints.fixed(120, 80))
        assertThat(slotBounds.width).isWithin(1f).of(120f)
        assertThat(slotBounds.height).isWithin(1f).of(80f)
        assertThat(overlayBounds.width).isWithin(1f).of(120f)
        assertThat(overlayBounds.height).isWithin(1f).of(80f)
    }

    @Test
    fun holdSize_reportsHeldSizeForIntrinsics() {
        var hasContent by mutableStateOf(true)
        rule.setContent {
            val density = LocalDensity.current
            Box(Modifier.size(with(density) { 300.toDp() })) {
                Column(
                    Modifier.width(IntrinsicSize.Max)
                        .height(IntrinsicSize.Min)
                        .testTag("intrinsic-max-w-min-h")
                ) {
                    Box(Modifier.holdSize(enabled = !hasContent)) {
                        if (hasContent) {
                            Box(
                                Modifier.size(
                                    with(density) { 140.toDp() },
                                    with(density) { 70.toDp() },
                                )
                            )
                        }
                    }
                }
                Column(
                    Modifier.width(IntrinsicSize.Min)
                        .height(IntrinsicSize.Max)
                        .testTag("intrinsic-min-w-max-h")
                ) {
                    Box(Modifier.holdSize(enabled = !hasContent)) {
                        if (hasContent) {
                            Box(
                                Modifier.size(
                                    with(density) { 110.toDp() },
                                    with(density) { 90.toDp() },
                                )
                            )
                        }
                    }
                }
            }
        }

        rule.runOnIdle { hasContent = false }

        val maxWMinHBounds =
            rule.onNodeWithTag("intrinsic-max-w-min-h").fetchSemanticsNode().boundsInRoot
        val minWMaxHBounds =
            rule.onNodeWithTag("intrinsic-min-w-max-h").fetchSemanticsNode().boundsInRoot
        assertThat(maxWMinHBounds.width).isWithin(1f).of(140f)
        assertThat(maxWMinHBounds.height).isWithin(1f).of(70f)
        assertThat(minWMaxHBounds.width).isWithin(1f).of(110f)
        assertThat(minWMaxHBounds.height).isWithin(1f).of(90f)
    }

    @Test
    fun holdSize_reusableContentReset_clearsHeldSize() {
        var reuseKey by mutableIntStateOf(0)
        var hasContent by mutableStateOf(true)
        rule.setContent {
            val density = LocalDensity.current
            Box(Modifier.size(with(density) { 300.toDp() })) {
                ReusableContent(reuseKey) {
                    Box(Modifier.testTag("slot").holdSize(enabled = !hasContent)) {
                        if (hasContent) {
                            Box(
                                Modifier.size(
                                    with(density) { 120.toDp() },
                                    with(density) { 80.toDp() },
                                )
                            )
                        }
                    }
                }
            }
        }

        // Enter size holding first, then bump reuseKey alone so onReset()'s invalidateMeasurement()
        // is exercised while enabled and constraints remain unchanged.
        rule.runOnIdle { hasContent = false }
        rule.runOnIdle { reuseKey = 1 }

        val bounds = rule.onNodeWithTag("slot").fetchSemanticsNode().boundsInRoot
        assertThat(bounds.width).isWithin(1f).of(0f)
        assertThat(bounds.height).isWithin(1f).of(0f)

        // Resetting again while no size is recorded remains a clean no-op.
        rule.runOnIdle { reuseKey = 2 }
        val afterSecondReset = rule.onNodeWithTag("slot").fetchSemanticsNode().boundsInRoot
        assertThat(afterSecondReset.width).isWithin(1f).of(0f)
        assertThat(afterSecondReset.height).isWithin(1f).of(0f)
    }

    @Test
    fun holdSize_reusableContentResetWhileDisabled_reRecordsSizeWithUnchangedConstraints() {
        var reuseKey by mutableIntStateOf(0)
        var hasContent by mutableStateOf(true)
        rule.setContent {
            val density = LocalDensity.current
            Box(Modifier.size(with(density) { 300.toDp() })) {
                ReusableContent(reuseKey) {
                    Box(Modifier.testTag("slot").holdSize(enabled = !hasContent)) {
                        if (hasContent) {
                            Box(
                                Modifier.size(
                                    with(density) { 120.toDp() },
                                    with(density) { 80.toDp() },
                                )
                            )
                        }
                    }
                }
            }
        }

        // Reset while disabled with unchanged child size and constraints so onReset() must
        // invalidate measurement to re-record 120x80 before size holding is enabled.
        rule.runOnIdle { reuseKey = 1 }
        rule.runOnIdle { hasContent = false }

        val bounds = rule.onNodeWithTag("slot").fetchSemanticsNode().boundsInRoot
        assertThat(bounds.width).isWithin(1f).of(120f)
        assertThat(bounds.height).isWithin(1f).of(80f)
    }

    @Test
    fun holdSize_inLookaheadScope_prefersLookaheadSizeOverTransientApproachSize() {
        var overrideApproachSize by mutableStateOf(true)
        var hasContent by mutableStateOf(true)
        var observedLookaheadSize = IntSize.Zero
        var observedApproachSize = IntSize.Zero
        rule.setContent {
            val density = LocalDensity.current
            LookaheadScope {
                Box(Modifier.size(with(density) { 300.toDp() })) {
                    Box(
                        Modifier.approachLayout(
                                isMeasurementApproachInProgress = { overrideApproachSize }
                            ) { measurable, constraints ->
                                val childConstraints =
                                    if (overrideApproachSize) Constraints.fixed(50, 30)
                                    else constraints
                                val placeable = measurable.measure(childConstraints)
                                layout(placeable.width, placeable.height) { placeable.place(0, 0) }
                            }
                            .layout { measurable, constraints ->
                                val placeable = measurable.measure(constraints)
                                if (isLookingAhead) {
                                    observedLookaheadSize =
                                        IntSize(placeable.width, placeable.height)
                                } else {
                                    observedApproachSize =
                                        IntSize(placeable.width, placeable.height)
                                }
                                layout(placeable.width, placeable.height) { placeable.place(0, 0) }
                            }
                            .holdSize(enabled = !hasContent)
                    ) {
                        if (hasContent) {
                            Box(
                                Modifier.size(
                                    with(density) { 120.toDp() },
                                    with(density) { 80.toDp() },
                                )
                            )
                        }
                    }
                }
            }
        }
        rule.waitForIdle()
        // While enabled == false, lookahead measured 120x80 while approach forced 50x30.
        assertThat(observedLookaheadSize).isEqualTo(IntSize(120, 80))
        assertThat(observedApproachSize).isEqualTo(IntSize(50, 30))

        // Now remove content and stop overriding approach constraints: both passes must hold
        // the true lookahead size (120x80), not the transient approach size (50x30).
        rule.runOnIdle {
            overrideApproachSize = false
            hasContent = false
        }
        rule.waitForIdle()

        assertThat(observedLookaheadSize).isEqualTo(IntSize(120, 80))
        assertThat(observedApproachSize).isEqualTo(IntSize(120, 80))
    }

    @Test
    fun holdSize_movedOutOfLookaheadScope_updatesHeldSizeFromMainPass() {
        var inLookahead by mutableStateOf(true)
        var heightPx by mutableIntStateOf(80)
        var hasContent by mutableStateOf(true)
        rule.setContent {
            val density = LocalDensity.current
            val movableSlot = remember {
                movableContentOf {
                    Box(Modifier.testTag("slot").holdSize(enabled = !hasContent)) {
                        if (hasContent) {
                            Box(
                                Modifier.size(
                                    with(density) { 120.toDp() },
                                    with(density) { heightPx.toDp() },
                                )
                            )
                        }
                    }
                }
            }
            Box(Modifier.size(with(density) { 300.toDp() })) {
                if (inLookahead) {
                    LookaheadScope { movableSlot() }
                } else {
                    movableSlot()
                }
            }
        }

        // Move out of LookaheadScope, resize while enabled == false, then enable size holding.
        rule.runOnIdle { inLookahead = false }
        rule.runOnIdle { heightPx = 150 }
        rule.runOnIdle { hasContent = false }

        val bounds = rule.onNodeWithTag("slot").fetchSemanticsNode().boundsInRoot
        assertThat(bounds.width).isWithin(1f).of(120f)
        assertThat(bounds.height).isWithin(1f).of(150f)
    }

    @Test
    fun holdSize_zeroSizeAfterNonZero_holdsZeroSize() {
        var contentSizePx by mutableIntStateOf(120)
        var enabled by mutableStateOf(false)
        rule.setContent {
            val density = LocalDensity.current
            Box(Modifier.size(with(density) { 300.toDp() })) {
                Box(Modifier.testTag("slot").holdSize(enabled = enabled)) {
                    Box(Modifier.size(with(density) { contentSizePx.toDp() }))
                }
            }
        }

        // Shrink legitimately to 0x0 while disabled, then enable size holding and restore non-zero
        // content to verify IntSize.Zero was recorded (and not treated as InvalidIntSize).
        rule.runOnIdle { contentSizePx = 0 }
        rule.runOnIdle {
            enabled = true
            contentSizePx = 120
        }

        val bounds = rule.onNodeWithTag("slot").fetchSemanticsNode().boundsInRoot
        assertThat(bounds.width).isWithin(1f).of(0f)
        assertThat(bounds.height).isWithin(1f).of(0f)
    }

    @Test
    fun holdSize_enabledTrueToFalseWithoutContentChange_recordsAndHoldsSize() {
        var enabled by mutableStateOf(true)
        var hasContent by mutableStateOf(true)
        rule.setContent {
            val density = LocalDensity.current
            Box(Modifier.size(with(density) { 300.toDp() })) {
                Box(Modifier.testTag("slot").holdSize(enabled = enabled)) {
                    if (hasContent) {
                        Box(
                            Modifier.size(with(density) { 120.toDp() }, with(density) { 80.toDp() })
                        )
                    }
                }
            }
        }

        // Disable size holding without changing child content so auto-invalidation records 120x80.
        rule.runOnIdle { enabled = false }
        rule.runOnIdle {
            enabled = true
            hasContent = false
        }

        val bounds = rule.onNodeWithTag("slot").fetchSemanticsNode().boundsInRoot
        assertThat(bounds.width).isWithin(1f).of(120f)
        assertThat(bounds.height).isWithin(1f).of(80f)
    }

    @Test
    fun holdSize_intrinsicsDelegateWhileDisabledOrUnmeasured_withoutCorruptingHeldSize() {
        var enabled by mutableStateOf(true)
        var widthPx by mutableIntStateOf(110)
        var heightPx by mutableIntStateOf(60)
        var hasContent by mutableStateOf(true)
        rule.setContent {
            val density = LocalDensity.current
            Box(Modifier.size(with(density) { 300.toDp() })) {
                Column(
                    Modifier.width(IntrinsicSize.Max)
                        .height(IntrinsicSize.Min)
                        .testTag("intrinsic-max-w-min-h")
                ) {
                    Box(Modifier.holdSize(enabled = enabled)) {
                        if (hasContent) {
                            Box(
                                Modifier.size(
                                    with(density) { widthPx.toDp() },
                                    with(density) { heightPx.toDp() },
                                )
                            )
                        }
                    }
                }
                Column(
                    Modifier.width(IntrinsicSize.Min)
                        .height(IntrinsicSize.Max)
                        .testTag("intrinsic-min-w-max-h")
                ) {
                    Box(Modifier.holdSize(enabled = enabled)) {
                        if (hasContent) {
                            Box(
                                Modifier.size(
                                    with(density) { widthPx.toDp() },
                                    with(density) { heightPx.toDp() },
                                )
                            )
                        }
                    }
                }
            }
        }

        // Unmeasured with enabled = true: delegates to live child intrinsics on all 4 queries.
        for (tag in listOf("intrinsic-max-w-min-h", "intrinsic-min-w-max-h")) {
            val unmeasuredBounds = rule.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot
            assertThat(unmeasuredBounds.width).isWithin(1f).of(110f)
            assertThat(unmeasuredBounds.height).isWithin(1f).of(60f)
        }

        // Disabled and resized: delegates to updated live child intrinsics and records new size.
        rule.runOnIdle {
            enabled = false
            widthPx = 150
            heightPx = 90
        }
        for (tag in listOf("intrinsic-max-w-min-h", "intrinsic-min-w-max-h")) {
            val disabledBounds = rule.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot
            assertThat(disabledBounds.width).isWithin(1f).of(150f)
            assertThat(disabledBounds.height).isWithin(1f).of(90f)
        }

        // Enabling size holding after removing content uses the recorded 150x90 (not 110x60).
        rule.runOnIdle {
            enabled = true
            hasContent = false
        }
        for (tag in listOf("intrinsic-max-w-min-h", "intrinsic-min-w-max-h")) {
            val heldBounds = rule.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot
            assertThat(heldBounds.width).isWithin(1f).of(150f)
            assertThat(heldBounds.height).isWithin(1f).of(90f)
        }
    }

    @Test
    fun holdSize_multipleToggleCyclesWithResize_holdsUpdatedSize() {
        var widthPx by mutableIntStateOf(100)
        var heightPx by mutableIntStateOf(80)
        var hasContent by mutableStateOf(true)
        rule.setContent {
            val density = LocalDensity.current
            Box(Modifier.size(with(density) { 300.toDp() })) {
                Box(Modifier.testTag("slot").holdSize(enabled = !hasContent)) {
                    if (hasContent) {
                        Box(
                            Modifier.size(
                                with(density) { widthPx.toDp() },
                                with(density) { heightPx.toDp() },
                            )
                        )
                    }
                }
            }
        }

        rule.runOnIdle { hasContent = false }
        val firstHeld = rule.onNodeWithTag("slot").fetchSemanticsNode().boundsInRoot
        assertThat(firstHeld.width).isWithin(1f).of(100f)
        assertThat(firstHeld.height).isWithin(1f).of(80f)

        rule.runOnIdle {
            widthPx = 160
            heightPx = 50
            hasContent = true
        }
        rule.runOnIdle { hasContent = false }
        val secondHeld = rule.onNodeWithTag("slot").fetchSemanticsNode().boundsInRoot
        assertThat(secondHeld.width).isWithin(1f).of(160f)
        assertThat(secondHeld.height).isWithin(1f).of(50f)
    }

    @Test
    fun holdSize_unkeyedLazyColumnInsertBefore_remapsNodeByPosition() {
        var listItems by mutableStateOf(listOf("A" to 60, "B" to 120, "C" to 40))
        var heldId by mutableStateOf<String?>(null)
        rule.setContent {
            val density = LocalDensity.current
            LazyColumn(Modifier.size(with(density) { 100.toDp() }, with(density) { 400.toDp() })) {
                items(listItems) { (id, heightPx) ->
                    val isHolding = id == heldId
                    Box(Modifier.testTag("slot-$id").holdSize(enabled = isHolding)) {
                        if (!isHolding) {
                            Box(
                                Modifier.size(
                                    with(density) { 100.toDp() },
                                    with(density) { heightPx.toDp() },
                                )
                            )
                        }
                    }
                }
            }
        }

        rule.runOnIdle { heldId = "B" }
        val beforeInsert = rule.onNodeWithTag("slot-B").fetchSemanticsNode().boundsInRoot
        assertThat(beforeInsert.height).isWithin(1f).of(120f)

        // Without explicit keys, inserting ahead of B remaps nodes by index: B shifts onto
        // index 2 (formerly C's node), so it displays C's recorded 40px height instead of 120px.
        rule.runOnIdle { listItems = listOf("X" to 30, "A" to 60, "B" to 120, "C" to 40) }
        val afterInsert = rule.onNodeWithTag("slot-B").fetchSemanticsNode().boundsInRoot
        assertThat(afterInsert.height).isWithin(1f).of(40f)
    }

    @Test
    fun holdSize_keyedLazyColumnItemScrolledOffAndBack_losesHeldSize() {
        var holdFirst by mutableStateOf(false)
        lateinit var listState: LazyListState
        rule.setContent {
            val density = LocalDensity.current
            listState = rememberLazyListState()
            LazyColumn(
                state = listState,
                modifier =
                    Modifier.size(with(density) { 100.toDp() }, with(density) { 200.toDp() }),
            ) {
                items(count = 30, key = { it }) { index ->
                    if (index == 0) {
                        Box(Modifier.testTag("slot-0").holdSize(enabled = holdFirst)) {
                            if (!holdFirst) {
                                Box(
                                    Modifier.size(
                                        with(density) { 100.toDp() },
                                        with(density) { 80.toDp() },
                                    )
                                )
                            }
                        }
                    } else {
                        Box(
                            Modifier.size(
                                with(density) { 100.toDp() },
                                with(density) { 100.toDp() },
                            )
                        )
                    }
                }
            }
        }

        rule.runOnIdle { holdFirst = true }
        val beforeScroll = rule.onNodeWithTag("slot-0").fetchSemanticsNode().boundsInRoot
        assertThat(beforeScroll.height).isWithin(1f).of(80f)

        // Scroll far off-screen so item 0's node is deactivated/reused, then scroll back.
        rule.runOnIdle { listState.requestScrollToItem(25) }
        rule.onNodeWithTag("slot-0").assertDoesNotExist()
        rule.runOnIdle { listState.requestScrollToItem(0) }

        val afterScrollBack = rule.onNodeWithTag("slot-0").fetchSemanticsNode().boundsInRoot
        assertThat(afterScrollBack.width).isWithin(1f).of(0f)
        assertThat(afterScrollBack.height).isWithin(1f).of(0f)
    }

    @Test
    fun holdSize_inspectorValueAndEquality() {
        val enabledA = Modifier.holdSize(enabled = true)
        val enabledB = Modifier.holdSize(enabled = true)
        val disabled = Modifier.holdSize(enabled = false)

        assertThat(enabledA).isEqualTo(enabledB)
        assertThat(enabledA.hashCode()).isEqualTo(enabledB.hashCode())
        assertThat(enabledA).isNotEqualTo(disabled)
        assertThat(enabledA).isNotEqualTo(Modifier)

        val enabledInspectable = enabledA as InspectableValue
        assertThat(enabledInspectable.nameFallback).isEqualTo("holdSize")
        assertThat(enabledInspectable.inspectableElements.map { it.name to it.value }.toList())
            .containsExactly("enabled" to true)

        val disabledInspectable = disabled as InspectableValue
        assertThat(disabledInspectable.nameFallback).isEqualTo("holdSize")
        assertThat(disabledInspectable.inspectableElements.map { it.name to it.value }.toList())
            .containsExactly("enabled" to false)
    }
}
