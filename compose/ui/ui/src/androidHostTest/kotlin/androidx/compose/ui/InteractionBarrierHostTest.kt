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

package androidx.compose.ui

import android.os.Build
import android.util.LongSparseArray
import android.util.SparseArray
import android.view.View
import android.view.autofill.AutofillValue
import android.view.translation.TranslationRequestValue
import android.view.translation.TranslationResponseValue
import android.view.translation.ViewTranslationRequest
import android.view.translation.ViewTranslationRequest.ID_TEXT
import android.view.translation.ViewTranslationResponse
import androidx.collection.IntObjectMap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.autofill.ContentDataType
import androidx.compose.ui.autofill.RecordingViewStructure
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusTarget
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.changedToDown
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.AndroidComposeView
import androidx.compose.ui.platform.ExperimentalComposeUiHostApi
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.AdjustedSemanticsNode
import androidx.compose.ui.semantics.SemanticsOwner
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.clearTextSubstitution
import androidx.compose.ui.semantics.contentDataType
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.getAllUncoveredSemanticsNodesToIntObjectMap
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.semantics.isShowingTextSubstitution
import androidx.compose.ui.semantics.onAutofillText
import androidx.compose.ui.semantics.onFillData
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setTextSubstitution
import androidx.compose.ui.semantics.showTextSubstitution
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.semantics.text
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, minSdk = 29)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class InteractionBarrierHostTest {
    @get:Rule val rule = createComposeRule()

    @OptIn(ExperimentalComposeUiHostApi::class)
    @Test
    fun contentCapture_reportsVisibleNodesBehindInteractionBarrier_whileAccessibilityPrunesThem() {
        lateinit var semanticsOwner: SemanticsOwner
        lateinit var androidComposeView: AndroidComposeView

        rule.setContent {
            androidComposeView = LocalView.current as AndroidComposeView
            semanticsOwner = (androidComposeView as RootForTest).semanticsOwner
            CompositionLocalProvider(LocalDensity provides Density(1f, 1f)) {
                SimpleBox(sizePx = 200) {
                    // Visible in the empty gap of the floating barrier (0, 0, 50, 50).
                    SimpleBox(
                        sizePx = 50,
                        modifier =
                            Modifier.semantics {
                                testTag = "behindBarrierGap"
                                contentDescription = "behindBarrierGap"
                            },
                    )
                    // Covered by an opaque semantics child inside the barrier (80, 80, 120, 120).
                    SimpleBox(
                        sizePx = 40,
                        modifier =
                            Modifier.pxOffset(80, 80).semantics {
                                testTag = "behindBarrierChild"
                                contentDescription = "behindBarrierChild"
                            },
                    )
                    // Outside the barrier completely (160, 0, 190, 30).
                    SimpleBox(
                        sizePx = 30,
                        modifier =
                            Modifier.pxOffset(160, 0).semantics {
                                testTag = "outsideBarrier"
                                contentDescription = "outsideBarrier"
                            },
                    )
                    // Floating bar covering (0, 0, 150, 150) with an action child at (70..140).
                    SimpleBox(sizePx = 150, modifier = Modifier.interactionBarrier()) {
                        SimpleBox(
                            sizePx = 70,
                            modifier =
                                Modifier.pxOffset(70, 70).semantics {
                                    testTag = "barrierButton"
                                    contentDescription = "barrierButton"
                                },
                        )
                    }
                }
            }
        }

        rule.runOnIdle {
            val a11yNodes = semanticsOwner.getAllUncoveredSemanticsNodesToIntObjectMap(0) { false }
            assertThat(a11yNodes.findByTag("outsideBarrier")).isNotNull()
            assertThat(a11yNodes.findByTag("barrierButton")).isNotNull()
            assertThat(a11yNodes.findByTag("behindBarrierGap")).isNull()
            assertThat(a11yNodes.findByTag("behindBarrierChild")).isNull()

            val ccNodes = androidComposeView.contentCaptureManager.currentSemanticsNodes
            assertThat(ccNodes.findByTag("outsideBarrier")).isNotNull()
            assertThat(ccNodes.findByTag("barrierButton")).isNotNull()
            assertThat(ccNodes.findByTag("behindBarrierGap")).isNotNull()
            assertThat(ccNodes.findByTag("behindBarrierChild")).isNull()
        }
    }

    @Test
    @Config(minSdk = Build.VERSION_CODES.S)
    fun contentCaptureTranslation_suppressesSemanticsActionsBehindInteractionBarrier() {
        lateinit var androidComposeView: AndroidComposeView
        var showBarrier by mutableStateOf(true)

        var uncoveredTranslated: AnnotatedString? = null
        var uncoveredShowing by mutableStateOf(false)
        var uncoveredShowCalls = 0
        var uncoveredClearCalls = 0

        var insideTranslated: AnnotatedString? = null
        var insideShowing by mutableStateOf(false)
        var insideShowCalls = 0
        var insideClearCalls = 0

        var occludedTranslated: AnnotatedString? = null
        var occludedShowing by mutableStateOf(false)
        var occludedShowCalls = 0
        var occludedClearCalls = 0

        rule.setContent {
            androidComposeView = LocalView.current as AndroidComposeView
            CompositionLocalProvider(LocalDensity provides Density(1f, 1f)) {
                SimpleBox(sizePx = 200) {
                    SimpleBox(
                        sizePx = 40,
                        modifier =
                            Modifier.semantics {
                                testTag = "uncoveredText"
                                text = AnnotatedString("Hello")
                                isShowingTextSubstitution = uncoveredShowing
                                setTextSubstitution {
                                    uncoveredTranslated = it
                                    true
                                }
                                showTextSubstitution {
                                    uncoveredShowing = it
                                    uncoveredShowCalls++
                                    true
                                }
                                clearTextSubstitution {
                                    uncoveredShowing = false
                                    uncoveredClearCalls++
                                    true
                                }
                            },
                    )
                    SimpleBox(
                        sizePx = 40,
                        modifier =
                            Modifier.pxOffset(0, 60).semantics {
                                testTag = "occludedText"
                                text = AnnotatedString("Secret")
                                isShowingTextSubstitution = occludedShowing
                                setTextSubstitution {
                                    occludedTranslated = it
                                    true
                                }
                                showTextSubstitution {
                                    occludedShowing = it
                                    occludedShowCalls++
                                    true
                                }
                                clearTextSubstitution {
                                    occludedShowing = false
                                    occludedClearCalls++
                                    true
                                }
                            },
                    )
                    if (showBarrier) {
                        SimpleBox(
                            sizePx = 100,
                            modifier = Modifier.pxOffset(0, 50).interactionBarrier(),
                        ) {
                            SimpleBox(
                                sizePx = 30,
                                modifier =
                                    Modifier.pxOffset(50, 10).semantics {
                                        testTag = "insideText"
                                        text = AnnotatedString("Menu")
                                        isShowingTextSubstitution = insideShowing
                                        setTextSubstitution {
                                            insideTranslated = it
                                            true
                                        }
                                        showTextSubstitution {
                                            insideShowing = it
                                            insideShowCalls++
                                            true
                                        }
                                        clearTextSubstitution {
                                            insideShowing = false
                                            insideClearCalls++
                                            true
                                        }
                                    },
                            )
                        }
                    }
                }
            }
        }

        val uncoveredId = rule.onNodeWithTag("uncoveredText").fetchSemanticsNode().id
        val insideId = rule.onNodeWithTag("insideText").fetchSemanticsNode().id
        val occludedId = rule.onNodeWithTag("occludedText").fetchSemanticsNode().id

        rule.runOnIdle {
            val requests = mutableListOf<ViewTranslationRequest?>()
            androidComposeView.onCreateVirtualViewTranslationRequests(
                longArrayOf(uncoveredId.toLong(), insideId.toLong(), occludedId.toLong()),
                intArrayOf(),
                requests::add,
            )
            assertThat(requests.filterNotNull())
                .containsExactly(
                    ViewTranslationRequest.Builder(
                            androidComposeView.autofillId,
                            uncoveredId.toLong(),
                        )
                        .setValue(
                            ID_TEXT,
                            TranslationRequestValue.forText(AnnotatedString("Hello")),
                        )
                        .build(),
                    ViewTranslationRequest.Builder(androidComposeView.autofillId, insideId.toLong())
                        .setValue(ID_TEXT, TranslationRequestValue.forText(AnnotatedString("Menu")))
                        .build(),
                )

            val responses =
                LongSparseArray<ViewTranslationResponse?>().apply {
                    append(
                        uncoveredId.toLong(),
                        ViewTranslationResponse.Builder(androidComposeView.autofillId)
                            .setValue(
                                ID_TEXT,
                                TranslationResponseValue.Builder(0).setText("Bonjour").build(),
                            )
                            .build(),
                    )
                    append(
                        insideId.toLong(),
                        ViewTranslationResponse.Builder(androidComposeView.autofillId)
                            .setValue(
                                ID_TEXT,
                                TranslationResponseValue.Builder(0).setText("Carte").build(),
                            )
                            .build(),
                    )
                    append(
                        occludedId.toLong(),
                        ViewTranslationResponse.Builder(androidComposeView.autofillId)
                            .setValue(
                                ID_TEXT,
                                TranslationResponseValue.Builder(0).setText("Cache").build(),
                            )
                            .build(),
                    )
                }
            androidComposeView.onVirtualViewTranslationResponses(responses)
        }

        rule.runOnIdle {
            assertThat(uncoveredTranslated).isEqualTo(AnnotatedString("Bonjour"))
            assertThat(insideTranslated).isEqualTo(AnnotatedString("Carte"))
            assertThat(occludedTranslated).isNull()

            androidComposeView.contentCaptureManager.onShowTranslation()
        }

        rule.runOnIdle {
            assertThat(uncoveredShowCalls).isEqualTo(1)
            assertThat(insideShowCalls).isEqualTo(1)
            assertThat(occludedShowCalls).isEqualTo(0)

            // Even if occludedText previously held a substitution, hide/clear must skip it.
            occludedShowing = true
        }

        rule.runOnIdle { androidComposeView.contentCaptureManager.onHideTranslation() }
        rule.runOnIdle {
            assertThat(uncoveredShowCalls).isEqualTo(2)
            assertThat(insideShowCalls).isEqualTo(2)
            assertThat(occludedShowCalls).isEqualTo(0)
            assertThat(occludedShowing).isTrue()

            androidComposeView.contentCaptureManager.onClearTranslation()
        }

        rule.runOnIdle {
            assertThat(uncoveredClearCalls).isEqualTo(1)
            assertThat(insideClearCalls).isEqualTo(1)
            assertThat(occludedClearCalls).isEqualTo(0)

            // Dismiss barrier and verify translation requests and actions resume on occludedText.
            showBarrier = false
            occludedShowing = false
        }

        rule.runOnIdle {
            val requests = mutableListOf<ViewTranslationRequest?>()
            androidComposeView.onCreateVirtualViewTranslationRequests(
                longArrayOf(occludedId.toLong()),
                intArrayOf(),
                requests::add,
            )
            assertThat(requests.filterNotNull())
                .containsExactly(
                    ViewTranslationRequest.Builder(
                            androidComposeView.autofillId,
                            occludedId.toLong(),
                        )
                        .setValue(
                            ID_TEXT,
                            TranslationRequestValue.forText(AnnotatedString("Secret")),
                        )
                        .build()
                )

            androidComposeView.contentCaptureManager.onShowTranslation()
            assertThat(occludedShowCalls).isEqualTo(1)
            assertThat(occludedShowing).isTrue()
        }
    }

    @Suppress("DEPRECATION")
    @Test
    fun autofill_marksBarrierOccludedFieldDisabled_allowsInsideAndPartial_andSkipsPerformAutofill() {
        lateinit var hostView: View
        var showBarrier by mutableStateOf(true)
        var uncoveredFilled: String? = null
        var insideFilled: String? = null
        var partialFilled: String? = null
        var occludedFilled: String? = null
        var occludedLegacyFilled: String? = null

        rule.setContent {
            hostView = LocalView.current
            CompositionLocalProvider(LocalDensity provides Density(1f, 1f)) {
                SimpleBox(sizePx = 250) {
                    SimpleBox(
                        sizePx = 40,
                        modifier =
                            Modifier.semantics {
                                testTag = "uncoveredField"
                                contentDataType = ContentDataType.Text
                                onFillData {
                                    uncoveredFilled = it.textValue?.toString()
                                    true
                                }
                            },
                    )
                    // Partially visible (y = 80..130, barrier covers y = 100..220).
                    SimpleBox(
                        sizePx = 50,
                        modifier =
                            Modifier.pxOffset(0, 80).semantics {
                                testTag = "partialField"
                                contentDataType = ContentDataType.Text
                                onFillData {
                                    partialFilled = it.textValue?.toString()
                                    true
                                }
                            },
                    )
                    // Fully occluded behind barrier (y = 140..180 inside y = 100..220).
                    SimpleBox(
                        sizePx = 40,
                        modifier =
                            Modifier.pxOffset(0, 140).semantics {
                                testTag = "occludedField"
                                contentDataType = ContentDataType.Text
                                onFillData {
                                    occludedFilled = it.textValue?.toString()
                                    true
                                }
                                onAutofillText {
                                    occludedLegacyFilled = it.text
                                    true
                                }
                            },
                    )
                    if (showBarrier) {
                        SimpleBox(
                            sizePx = 120,
                            modifier = Modifier.pxOffset(0, 100).interactionBarrier(),
                        ) {
                            SimpleBox(
                                sizePx = 30,
                                modifier =
                                    Modifier.pxOffset(60, 10).semantics {
                                        testTag = "insideField"
                                        contentDataType = ContentDataType.Text
                                        onFillData {
                                            insideFilled = it.textValue?.toString()
                                            true
                                        }
                                    },
                            )
                        }
                    }
                }
            }
        }

        val uncoveredId = rule.onNodeWithTag("uncoveredField").fetchSemanticsNode().id
        val partialId = rule.onNodeWithTag("partialField").fetchSemanticsNode().id
        val occludedId = rule.onNodeWithTag("occludedField").fetchSemanticsNode().id
        val insideId = rule.onNodeWithTag("insideField").fetchSemanticsNode().id

        rule.runOnIdle {
            val structure = RecordingViewStructure()
            hostView.onProvideAutofillVirtualStructure(structure, 0)
            assertThat(structure.findChildByVirtualId(uncoveredId)?.isEnabled).isTrue()
            assertThat(structure.findChildByVirtualId(partialId)?.isEnabled).isTrue()
            assertThat(structure.findChildByVirtualId(insideId)?.isEnabled).isTrue()
            assertThat(structure.findChildByVirtualId(occludedId)?.isEnabled).isFalse()

            val values =
                SparseArray<AutofillValue>().apply {
                    put(uncoveredId, AutofillValue.forText("alice"))
                    put(partialId, AutofillValue.forText("bob"))
                    put(insideId, AutofillValue.forText("search"))
                    put(occludedId, AutofillValue.forText("secret"))
                }
            hostView.autofill(values)

            assertThat(uncoveredFilled).isEqualTo("alice")
            assertThat(partialFilled).isEqualTo("bob")
            assertThat(insideFilled).isEqualTo("search")
            assertThat(occludedFilled).isNull()
            assertThat(occludedLegacyFilled).isNull()
        }

        rule.runOnIdle { showBarrier = false }
        rule.runOnIdle {
            val structure = RecordingViewStructure()
            hostView.onProvideAutofillVirtualStructure(structure, 0)
            assertThat(structure.findChildByVirtualId(occludedId)?.isEnabled).isTrue()

            val values =
                SparseArray<AutofillValue>().apply {
                    put(occludedId, AutofillValue.forText("secret"))
                }
            hostView.autofill(values)
            assertThat(occludedFilled).isEqualTo("secret")
            assertThat(occludedLegacyFilled).isEqualTo("secret")
        }
    }

    @Test
    @Config(minSdk = Build.VERSION_CODES.S)
    fun interactionBarrier_insideDisabledUserInteractionSubtree_ignoredUntilReEnabled() {
        lateinit var hostView: View
        lateinit var androidComposeView: AndroidComposeView
        var barrierSubtreeEnabled by mutableStateOf(false)
        val requester = FocusRequester()
        var behindFocused = false
        var filledValue: String? = null

        rule.setContent {
            hostView = LocalView.current
            androidComposeView = hostView as AndroidComposeView
            CompositionLocalProvider(LocalDensity provides Density(1f, 1f)) {
                SimpleBox(sizePx = 200) {
                    // Initial focus sink outside test area.
                    SimpleBox(sizePx = 10, modifier = Modifier.pxOffset(180, 180).focusTarget())

                    SimpleBox(
                        sizePx = 50,
                        modifier =
                            Modifier.focusRequester(requester)
                                .onFocusChanged { behindFocused = it.isFocused }
                                .focusTarget()
                                .semantics {
                                    testTag = "activeBehind"
                                    text = AnnotatedString("Active")
                                    contentDataType = ContentDataType.Text
                                    onFillData {
                                        filledValue = it.textValue?.toString()
                                        true
                                    }
                                },
                    )
                    // Disabled foreground subtree containing an interactionBarrier.
                    SimpleBox(
                        sizePx = 100,
                        modifier =
                            Modifier.enableUserInteraction(barrierSubtreeEnabled)
                                .interactionBarrier(),
                    )
                }
            }
        }

        val behindId = rule.onNodeWithTag("activeBehind").fetchSemanticsNode().id

        rule.runOnIdle {
            assertThat(requester.requestFocus()).isTrue()
            assertThat(behindFocused).isTrue()

            val structure = RecordingViewStructure()
            hostView.onProvideAutofillVirtualStructure(structure, 0)
            assertThat(structure.findChildByVirtualId(behindId)?.isEnabled).isTrue()

            val requests = mutableListOf<ViewTranslationRequest?>()
            androidComposeView.onCreateVirtualViewTranslationRequests(
                longArrayOf(behindId.toLong()),
                intArrayOf(),
                requests::add,
            )
            assertThat(requests.filterNotNull()).hasSize(1)
        }

        // Re-enabling the foreground barrier subtree immediately evicts focus and blocks actions.
        rule.runOnIdle { barrierSubtreeEnabled = true }
        rule.runOnIdle {
            assertThat(behindFocused).isFalse()
            assertThat(requester.requestFocus()).isFalse()

            val structure = RecordingViewStructure()
            hostView.onProvideAutofillVirtualStructure(structure, 0)
            assertThat(structure.findChildByVirtualId(behindId)?.isEnabled).isFalse()

            val values =
                SparseArray<AutofillValue>().apply {
                    put(behindId, AutofillValue.forText("blocked"))
                }
            hostView.autofill(values)
            assertThat(filledValue).isNull()

            val requests = mutableListOf<ViewTranslationRequest?>()
            androidComposeView.onCreateVirtualViewTranslationRequests(
                longArrayOf(behindId.toLong()),
                intArrayOf(),
                requests::add,
            )
            assertThat(requests.filterNotNull()).isEmpty()
        }
    }

    @Test
    fun unplacedTarget_withBarrierAtOrigin_notReportedOccludedBeforePlacement() {
        var showTarget by mutableStateOf(false)
        val requester = FocusRequester()
        var sideEffectRequestResult: Boolean? = null

        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, 1f)) {
                SimpleBox(sizePx = 200) {
                    if (showTarget) {
                        // Target will be placed outside the barrier at (120, 120), but SideEffect
                        // runs before first layout when unplaced bounds would otherwise be (0, 0).
                        SimpleBox(
                            sizePx = 40,
                            modifier =
                                Modifier.pxOffset(120, 120).focusRequester(requester).focusTarget(),
                        )
                        SideEffect {
                            if (sideEffectRequestResult == null) {
                                sideEffectRequestResult = requester.requestFocus()
                            }
                        }
                    }
                    // Barrier covers the origin (0, 0, 100, 100), not (120, 120).
                    SimpleBox(sizePx = 100, modifier = Modifier.interactionBarrier())
                }
            }
        }

        rule.runOnIdle { showTarget = true }
        rule.runOnIdle { assertThat(sideEffectRequestResult).isTrue() }
    }

    @Test
    fun disabledOverlayWrappingBarrier_removedFromComposition_preservesBehindFocus() {
        var showDisabledOverlay by mutableStateOf(true)
        val requester = FocusRequester()
        var behindFocused = false

        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, 1f)) {
                SimpleBox(sizePx = 200) {
                    // Focus sink outside the barrier bounds.
                    SimpleBox(sizePx = 10, modifier = Modifier.pxOffset(180, 180).focusTarget())

                    SimpleBox(
                        sizePx = 50,
                        modifier =
                            Modifier.focusRequester(requester)
                                .onFocusChanged { behindFocused = it.isFocused }
                                .focusTarget(),
                    )

                    if (showDisabledOverlay) {
                        SimpleBox(sizePx = 100, modifier = Modifier.enableUserInteraction(false)) {
                            SimpleBox(sizePx = 100, modifier = Modifier.interactionBarrier())
                        }
                    }
                }
            }
        }

        rule.runOnIdle {
            assertThat(requester.requestFocus()).isTrue()
            assertThat(behindFocused).isTrue()
        }

        // Removing the disabled overlay detaches the parent UserInteractionNode before the child
        // barrier; focus behind the removed overlay must not be falsely evicted.
        rule.runOnIdle { showDisabledOverlay = false }
        rule.runOnIdle { assertThat(behindFocused).isTrue() }
    }

    @Test
    fun disabledModifierRemovedFromLiveBarrier_withOtherDisabledSubtree_evictsBehindFocus() {
        var disableBarrier by mutableStateOf(true)
        val requester = FocusRequester()
        var behindFocused = false

        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, 1f)) {
                SimpleBox(sizePx = 200) {
                    // Unrelated disabled subtree keeps owner.disabledUserInteractionCount > 0.
                    SimpleBox(
                        sizePx = 10,
                        modifier = Modifier.pxOffset(150, 150).enableUserInteraction(false),
                    )
                    // Focus sink outside the barrier bounds.
                    SimpleBox(sizePx = 10, modifier = Modifier.pxOffset(180, 180).focusTarget())

                    SimpleBox(
                        sizePx = 50,
                        modifier =
                            Modifier.focusRequester(requester)
                                .onFocusChanged { behindFocused = it.isFocused }
                                .focusTarget(),
                    )

                    SimpleBox(
                        sizePx = 100,
                        modifier =
                            (if (disableBarrier) Modifier.enableUserInteraction(false)
                                else Modifier)
                                .interactionBarrier(),
                    )
                }
            }
        }

        rule.runOnIdle {
            assertThat(requester.requestFocus()).isTrue()
            assertThat(behindFocused).isTrue()
        }

        // Removing the disabled modifier detaches UserInteractionNode while another disabled
        // subtree remains active; focus behind the live barrier must still be evicted.
        rule.runOnIdle { disableBarrier = false }
        rule.runOnIdle {
            assertThat(behindFocused).isFalse()
            assertThat(requester.requestFocus()).isFalse()
        }
    }

    @Test
    fun autofill_outerUnmergedSemanticsBeforePadding_usesMergingBoundsForBarrierOcclusion() {
        lateinit var hostView: View
        var filledValue: String? = null

        rule.setContent {
            hostView = LocalView.current
            CompositionLocalProvider(LocalDensity provides Density(1f, 1f)) {
                SimpleBox(sizePx = 200) {
                    // Outer unmerged semantics spans (0, 0, 90, 90), while inner merging semantics
                    // after padding spans (20, 20, 70, 70).
                    SimpleBox(
                        sizePx = 50,
                        modifier =
                            Modifier.semantics { testTag = "paddedField" }
                                .layout { measurable, constraints ->
                                    val placeable = measurable.measure(constraints)
                                    layout(placeable.width + 40, placeable.height + 40) {
                                        placeable.place(20, 20)
                                    }
                                }
                                .semantics(mergeDescendants = true) {
                                    contentDataType = ContentDataType.Text
                                    onFillData {
                                        filledValue = it.textValue?.toString()
                                        true
                                    }
                                },
                    )

                    // Barrier at (15, 15, 75, 75) covers the inner merging bounds (20, 20, 70, 70)
                    // but not the outer unmerged bounds (0, 0, 90, 90).
                    SimpleBox(
                        sizePx = 60,
                        modifier = Modifier.pxOffset(15, 15).interactionBarrier(),
                    )
                }
            }
        }

        val fieldId = rule.onNodeWithTag("paddedField").fetchSemanticsNode().id
        rule.runOnIdle {
            val structure = RecordingViewStructure()
            hostView.onProvideAutofillVirtualStructure(structure, 0)
            val fieldNode = structure.findChildByVirtualId(fieldId)
            assertThat(fieldNode).isNotNull()
            assertThat(fieldNode!!.isEnabled).isFalse()

            val values =
                SparseArray<AutofillValue>().apply {
                    put(fieldId, AutofillValue.forText("blocked"))
                }
            hostView.autofill(values)
            assertThat(filledValue).isNull()
        }
    }

    @Test
    fun interactionBarrier_enabledFalse_isNoOpModifier() {
        assertThat(Modifier.interactionBarrier(enabled = false)).isSameInstanceAs(Modifier)
        assertThat(Modifier.interactionBarrier())
            .isEqualTo(Modifier.interactionBarrier(enabled = true))
    }

    @OptIn(ExperimentalComposeUiHostApi::class)
    @Test
    @Config(minSdk = Build.VERSION_CODES.S)
    fun interactionBarrier_enabledToggle_controlsPointerFocusA11yAutofillAndTranslation() {
        lateinit var hostView: View
        lateinit var androidComposeView: AndroidComposeView
        lateinit var semanticsOwner: SemanticsOwner
        var barrierEnabled by mutableStateOf(false)
        val requester = FocusRequester()
        var behindFocused = false
        var pointerDownCount = 0
        var filledValue: String? = null

        rule.setContent {
            hostView = LocalView.current
            androidComposeView = hostView as AndroidComposeView
            semanticsOwner = (androidComposeView as RootForTest).semanticsOwner
            CompositionLocalProvider(LocalDensity provides Density(1f, 1f)) {
                SimpleBox(sizePx = 200, modifier = Modifier.semantics { testTag = "root" }) {
                    // Focus sink outside the barrier bounds.
                    SimpleBox(sizePx = 10, modifier = Modifier.pxOffset(180, 180).focusTarget())

                    SimpleBox(
                        sizePx = 50,
                        modifier =
                            Modifier.pointerInput(Unit) {
                                    awaitPointerEventScope {
                                        while (true) {
                                            val event = awaitPointerEvent()
                                            if (event.changes.any { it.changedToDown() }) {
                                                pointerDownCount++
                                            }
                                        }
                                    }
                                }
                                .focusRequester(requester)
                                .onFocusChanged { behindFocused = it.isFocused }
                                .focusTarget()
                                .semantics {
                                    testTag = "behindTarget"
                                    contentDescription = "behindTarget"
                                    text = AnnotatedString("Behind")
                                    contentDataType = ContentDataType.Text
                                    onFillData {
                                        filledValue = it.textValue?.toString()
                                        true
                                    }
                                },
                    )

                    SimpleBox(
                        sizePx = 100,
                        modifier = Modifier.interactionBarrier(enabled = barrierEnabled),
                    )
                }
            }
        }

        val targetId = rule.onNodeWithTag("behindTarget").fetchSemanticsNode().id

        // 1. Barrier disabled (enabled = false): all interactions pass through to behindTarget.
        rule.onNodeWithTag("root").performTouchInput { click(Offset(25f, 25f)) }
        rule.runOnIdle {
            assertThat(pointerDownCount).isEqualTo(1)
            assertThat(requester.requestFocus()).isTrue()
            assertThat(behindFocused).isTrue()

            val a11yNodes = semanticsOwner.getAllUncoveredSemanticsNodesToIntObjectMap(0) { false }
            assertThat(a11yNodes.findByTag("behindTarget")).isNotNull()

            val structure = RecordingViewStructure()
            hostView.onProvideAutofillVirtualStructure(structure, 0)
            assertThat(structure.findChildByVirtualId(targetId)?.isEnabled).isTrue()

            val values =
                SparseArray<AutofillValue>().apply {
                    put(targetId, AutofillValue.forText("initial"))
                }
            hostView.autofill(values)
            assertThat(filledValue).isEqualTo("initial")

            val requests = mutableListOf<ViewTranslationRequest?>()
            androidComposeView.onCreateVirtualViewTranslationRequests(
                longArrayOf(targetId.toLong()),
                intArrayOf(),
                requests::add,
            )
            assertThat(requests.filterNotNull()).hasSize(1)
        }

        // 2. Enable barrier on the already-placed box: evicts focus and blocks behindTarget.
        rule.runOnIdle { barrierEnabled = true }
        rule.runOnIdle {
            assertThat(behindFocused).isFalse()
            assertThat(requester.requestFocus()).isFalse()
        }
        rule.onNodeWithTag("root").performTouchInput { click(Offset(25f, 25f)) }
        rule.runOnIdle {
            assertThat(pointerDownCount).isEqualTo(1)

            val a11yNodes = semanticsOwner.getAllUncoveredSemanticsNodesToIntObjectMap(0) { false }
            assertThat(a11yNodes.findByTag("behindTarget")).isNull()
            assertThat(
                    androidComposeView.contentCaptureManager.currentSemanticsNodes.findByTag(
                        "behindTarget"
                    )
                )
                .isNotNull()

            val structure = RecordingViewStructure()
            hostView.onProvideAutofillVirtualStructure(structure, 0)
            assertThat(structure.findChildByVirtualId(targetId)?.isEnabled).isFalse()

            val values =
                SparseArray<AutofillValue>().apply {
                    put(targetId, AutofillValue.forText("blocked"))
                }
            hostView.autofill(values)
            assertThat(filledValue).isEqualTo("initial")

            val requests = mutableListOf<ViewTranslationRequest?>()
            androidComposeView.onCreateVirtualViewTranslationRequests(
                longArrayOf(targetId.toLong()),
                intArrayOf(),
                requests::add,
            )
            assertThat(requests.filterNotNull()).isEmpty()
        }

        // 3. Disable barrier again: behindTarget becomes interactive again.
        rule.runOnIdle { barrierEnabled = false }
        rule.onNodeWithTag("root").performTouchInput { click(Offset(25f, 25f)) }
        rule.runOnIdle {
            assertThat(pointerDownCount).isEqualTo(2)
            assertThat(requester.requestFocus()).isTrue()
            assertThat(behindFocused).isTrue()

            val a11yNodes = semanticsOwner.getAllUncoveredSemanticsNodesToIntObjectMap(0) { false }
            assertThat(a11yNodes.findByTag("behindTarget")).isNotNull()

            val structure = RecordingViewStructure()
            hostView.onProvideAutofillVirtualStructure(structure, 0)
            assertThat(structure.findChildByVirtualId(targetId)?.isEnabled).isTrue()

            val values =
                SparseArray<AutofillValue>().apply {
                    put(targetId, AutofillValue.forText("restored"))
                }
            hostView.autofill(values)
            assertThat(filledValue).isEqualTo("restored")

            val requests = mutableListOf<ViewTranslationRequest?>()
            androidComposeView.onCreateVirtualViewTranslationRequests(
                longArrayOf(targetId.toLong()),
                intArrayOf(),
                requests::add,
            )
            assertThat(requests.filterNotNull()).hasSize(1)
        }
    }

    @Test
    fun interactionBarrier_enabledAndMovedAwaySimultaneously_preservesBehindFocus() {
        var barrierEnabled by mutableStateOf(false)
        var barrierOffsetPx by mutableStateOf(0)
        val requester = FocusRequester()
        var behindFocused = false

        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, 1f)) {
                SimpleBox(sizePx = 200) {
                    // Focus sink outside the barrier bounds.
                    SimpleBox(sizePx = 10, modifier = Modifier.pxOffset(180, 180).focusTarget())

                    SimpleBox(
                        sizePx = 50,
                        modifier =
                            Modifier.focusRequester(requester)
                                .onFocusChanged { behindFocused = it.isFocused }
                                .focusTarget(),
                    )

                    SimpleBox(
                        sizePx = 100,
                        modifier =
                            Modifier.pxOffset(barrierOffsetPx, barrierOffsetPx)
                                .interactionBarrier(enabled = barrierEnabled),
                    )
                }
            }
        }

        rule.runOnIdle {
            assertThat(requester.requestFocus()).isTrue()
            assertThat(behindFocused).isTrue()
        }

        // Enable the barrier and move it off behindTarget in the same recomposition:
        // focus check must run post-layout and not falsely evict focus using stale bounds.
        rule.runOnIdle {
            barrierEnabled = true
            barrierOffsetPx = 100
        }
        rule.runOnIdle { assertThat(behindFocused).isTrue() }

        // Moving the now-active barrier back over behindTarget evicts focus.
        rule.runOnIdle { barrierOffsetPx = 0 }
        rule.runOnIdle { assertThat(behindFocused).isFalse() }
    }

    @OptIn(ExperimentalComposeUiHostApi::class)
    private fun IntObjectMap<AdjustedSemanticsNode>.findByTag(tag: String): AdjustedSemanticsNode? {
        var found: AdjustedSemanticsNode? = null
        forEachValue { node ->
            if (node.semanticsNode.unmergedConfig.getOrNull(SemanticsProperties.TestTag) == tag) {
                found = node
            }
        }
        return found
    }
}

@Composable
private fun SimpleBox(
    sizePx: Int,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit = {},
) {
    Layout(content = content, modifier = modifier) { measurables, _ ->
        val childConstraints = Constraints()
        val placeables = measurables.map { it.measure(childConstraints) }
        layout(sizePx, sizePx) { placeables.forEach { it.place(0, 0) } }
    }
}

private fun Modifier.pxOffset(x: Int, y: Int): Modifier =
    this.layout { measurable, constraints ->
        val placeable = measurable.measure(constraints)
        layout(placeable.width, placeable.height) { placeable.place(x, y) }
    }
