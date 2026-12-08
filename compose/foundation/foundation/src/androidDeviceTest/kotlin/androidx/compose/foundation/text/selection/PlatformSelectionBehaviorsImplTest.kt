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

package androidx.compose.foundation.text.selection

import android.app.PendingIntent
import android.app.RemoteAction
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.view.textclassifier.TextClassification
import android.view.textclassifier.TextClassifier
import android.view.textclassifier.TextLinks
import android.view.textclassifier.TextSelection
import androidx.compose.foundation.AndroidComposeFoundationFlags
import androidx.compose.foundation.ComposeFoundationFlags
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.text.contextmenu.builder.TextContextMenuBuilderScope
import androidx.compose.foundation.text.contextmenu.internal.TextToolbarHelper
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.intl.LocaleList
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.filters.SmallTest
import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.truth.Truth.assertThat
import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = 28)
class PlatformSelectionBehaviorsImplTest {
    @Test
    fun createTextClassificationResult_iconsPreloaded() {
        val context = InstrumentationRegistry.getInstrumentation().context
        val behavior =
            PlatformSelectionBehaviorsImpl(
                coroutineContext = EmptyCoroutineContext,
                context = context,
                selectedTextType = SelectedTextType.EditableText,
                localeList = LocaleList.Empty,
            )

        val classification =
            createClassificationWithIcon(
                actions = listOf(createRemoteAction(context, shouldShowIcon = true))
            )
        val classifier = TestTextClassifier(classification)

        testWithClassifier(context, classifier) {
            runBlocking {
                behavior.onShowContextMenu(
                    text = "hello world",
                    selection = TextRange(0, 5),
                    secondaryClickLocation = null,
                )
            }

            // Verify that the icon is loaded.
            val result = behavior.textClassificationResult
            assertThat(result).isNotNull()
            assertThat(result!!.icons).hasSize(1)
            assertThat(result.icons[0]).isNotNull()
        }
    }

    @Test
    fun createTextClassificationResult_iconsPreloaded_respectsShouldShowIcon() {
        val context = InstrumentationRegistry.getInstrumentation().context
        val behavior =
            PlatformSelectionBehaviorsImpl(
                coroutineContext = EmptyCoroutineContext,
                context = context,
                selectedTextType = SelectedTextType.EditableText,
                localeList = LocaleList.Empty,
            )

        // The first action's icon is always loaded (index == 0 in createTextClassificationResult).
        // The second action has shouldShowIcon = false.
        // The third action has shouldShowIcon = true.
        val classification =
            createClassificationWithIcon(
                actions =
                    listOf(
                        createRemoteAction(context, shouldShowIcon = false),
                        createRemoteAction(context, shouldShowIcon = false),
                        createRemoteAction(context, shouldShowIcon = true),
                    )
            )
        val classifier = TestTextClassifier(classification)

        testWithClassifier(context, classifier) {
            runBlocking {
                behavior.onShowContextMenu(
                    text = "hello world",
                    selection = TextRange(0, 5),
                    secondaryClickLocation = null,
                )
            }

            // Verify that the icon is loaded based on shouldShowIcon.
            val result = behavior.textClassificationResult
            assertThat(result).isNotNull()
            assertThat(result!!.icons).hasSize(3)
            assertThat(result.icons[0]).isNotNull() // Always loaded because index == 0 is primary
            assertThat(result.icons[1]).isNull() // Not loaded because shouldShowIcon == false
            assertThat(result.icons[2]).isNotNull() // Loaded because shouldShowIcon == true
        }
    }

    @Test
    fun onShowSelectionToolbar_whenTextSelectionSupported_skipsClassifyText() {
        val context = InstrumentationRegistry.getInstrumentation().context
        val behavior =
            PlatformSelectionBehaviorsImpl(
                coroutineContext = EmptyCoroutineContext,
                context = context,
                selectedTextType = SelectedTextType.EditableText,
                localeList = LocaleList.Empty,
            )

        val classification =
            createClassificationWithIcon(
                actions = listOf(createRemoteAction(context, shouldShowIcon = true))
            )
        val classifier = TestTextClassifier(classification)

        withTextSelectionSupported(true) {
            testWithClassifier(context, classifier) {
                runBlocking {
                    behavior.onShowSelectionToolbar(
                        text = "hello world",
                        selection = TextRange(0, 5),
                    )
                }
                assertThat(classifier.classifyTextCallCount).isEqualTo(0)
                assertThat(behavior.textClassificationResult).isNull()

                // Context menu (right-click dropdown) should still classify text even when
                // ActionMode text selection is supported.
                runBlocking {
                    behavior.onShowContextMenu(
                        text = "hello world",
                        selection = TextRange(0, 5),
                        secondaryClickLocation = null,
                    )
                }
                assertThat(classifier.classifyTextCallCount).isEqualTo(1)
                assertThat(behavior.textClassificationResult).isNotNull()
            }
        }
    }

    @Test
    fun suggestSelectionForLongPressOrDoubleClick_whenTextSelectionSupported_skipsClassification() {
        val context = InstrumentationRegistry.getInstrumentation().context
        val behavior =
            PlatformSelectionBehaviorsImpl(
                coroutineContext = EmptyCoroutineContext,
                context = context,
                selectedTextType = SelectedTextType.EditableText,
                localeList = LocaleList.Empty,
            )

        val classification =
            createClassificationWithIcon(
                actions = listOf(createRemoteAction(context, shouldShowIcon = true))
            )
        val classifier =
            TestTextClassifier(
                classification = classification,
                suggestedRange = TextRange(0, 11),
            )

        withTextSelectionSupported(true) {
            testWithClassifier(context, classifier) {
                val suggested = runBlocking {
                    behavior.suggestSelectionForLongPressOrDoubleClick(
                        text = "hello world",
                        selection = TextRange(0, 5),
                    )
                }

                assertThat(suggested).isEqualTo(TextRange(0, 11))
                assertThat(classifier.classifyTextCallCount).isEqualTo(0)
                assertThat(behavior.textClassificationResult).isNull()
                if (Build.VERSION.SDK_INT >= 31) {
                    assertThat(
                            classifier.lastSuggestSelectionRequest
                                ?.shouldIncludeTextClassification()
                        )
                        .isFalse()
                }
            }
        }
    }

    @OptIn(ExperimentalFoundationApi::class)
    @Test
    fun onShowSelectionToolbar_whenActionModeTextSelectionForwardingFlagDisabled_callsClassifyText() {
        val context = InstrumentationRegistry.getInstrumentation().context
        val behavior =
            PlatformSelectionBehaviorsImpl(
                coroutineContext = EmptyCoroutineContext,
                context = context,
                selectedTextType = SelectedTextType.EditableText,
                localeList = LocaleList("en"),
            )
        val classification =
            createClassificationWithIcon(
                actions = listOf(createRemoteAction(context, shouldShowIcon = true))
            )
        val classifier = TestTextClassifier(classification = classification)

        val oldFlag = AndroidComposeFoundationFlags.isActionModeTextSelectionForwardingEnabled
        AndroidComposeFoundationFlags.isActionModeTextSelectionForwardingEnabled = false
        try {
            withTextSelectionSupported(true) {
                testWithClassifier(context, classifier) {
                    runBlocking {
                        behavior.onShowSelectionToolbar(
                            text = "hello world",
                            selection = TextRange(0, 5),
                        )
                    }

                    assertThat(classifier.classifyTextCallCount).isEqualTo(1)
                    assertThat(behavior.textClassificationResult).isNotNull()
                }
            }
        } finally {
            AndroidComposeFoundationFlags.isActionModeTextSelectionForwardingEnabled = oldFlag
        }
    }

    @Test
    fun addPlatformTextContextMenuItems_longText_slicesContextWindowAndRebasesSelection() {
        val context = InstrumentationRegistry.getInstrumentation().context
        val prefix = "a".repeat(MAX_SELECTION_CONTEXT_CHARS + 200)
        val selected = "hello@example.com"
        val suffix = "b".repeat(MAX_SELECTION_CONTEXT_CHARS + 200)
        val fullText = prefix + selected + suffix
        val selectionStart = prefix.length
        val selectionEnd = selectionStart + selected.length

        val forwardData =
            TextContextMenuBuilderScope()
                .apply {
                    addPlatformTextContextMenuItems(
                        context = context,
                        editable = false,
                        text = fullText,
                        selection = TextRange(selectionStart, selectionEnd),
                        platformSelectionBehaviors = null,
                    ) {}
                }
                .build()

        val expectedText =
            "a".repeat(MAX_SELECTION_CONTEXT_CHARS) +
                selected +
                "b".repeat(MAX_SELECTION_CONTEXT_CHARS)
        val expectedSelection =
            TextRange(MAX_SELECTION_CONTEXT_CHARS, MAX_SELECTION_CONTEXT_CHARS + selected.length)

        assertThat(forwardData.textSelectionData).isNotNull()
        assertThat(forwardData.textSelectionData!!.text).isEqualTo(expectedText)
        assertThat(forwardData.textSelectionData!!.selection).isEqualTo(expectedSelection)

        val reversedData =
            TextContextMenuBuilderScope()
                .apply {
                    addPlatformTextContextMenuItems(
                        context = context,
                        editable = false,
                        text = fullText,
                        selection = TextRange(selectionEnd, selectionStart),
                        platformSelectionBehaviors = null,
                    ) {}
                }
                .build()

        assertThat(reversedData.textSelectionData).isEqualTo(forwardData.textSelectionData)
    }

    @Test
    fun addPlatformTextContextMenuItems_surrogatePairsAtWindowBoundary_doesNotSplitSurrogates() {
        val context = InstrumentationRegistry.getInstrumentation().context
        val emoji = "\uD83D\uDE00"
        // Place an emoji so its low surrogate lands exactly on selectionStart -
        // MAX_SELECTION_CONTEXT_CHARS
        // and another emoji so its high surrogate lands exactly on selectionEnd +
        // MAX_SELECTION_CONTEXT_CHARS - 1.
        val prefix = "a".repeat(10) + emoji + "a".repeat(MAX_SELECTION_CONTEXT_CHARS - 1)
        val selected = "target"
        val suffix = "b".repeat(MAX_SELECTION_CONTEXT_CHARS - 1) + emoji + "b".repeat(10)
        val fullText = prefix + selected + suffix
        val selectionStart = prefix.length
        val selectionEnd = selectionStart + selected.length

        val data =
            TextContextMenuBuilderScope()
                .apply {
                    addPlatformTextContextMenuItems(
                        context = context,
                        editable = false,
                        text = fullText,
                        selection = TextRange(selectionStart, selectionEnd),
                        platformSelectionBehaviors = null,
                    ) {}
                }
                .build()

        val selectionData = data.textSelectionData
        assertThat(selectionData).isNotNull()
        val sliced = selectionData!!.text.toString()
        assertThat(sliced.first().isLowSurrogate()).isFalse()
        assertThat(sliced.last().isHighSurrogate()).isFalse()
        assertThat(sliced.substring(selectionData.selection.min, selectionData.selection.max))
            .isEqualTo(selected)
    }

    @Test
    fun addPlatformTextContextMenuItems_invalidOrOversizedSelection_leavesSelectionDataNull() {
        val context = InstrumentationRegistry.getInstrumentation().context

        val outOfBoundsData =
            TextContextMenuBuilderScope()
                .apply {
                    addPlatformTextContextMenuItems(
                        context = context,
                        editable = false,
                        text = "hello",
                        selection = TextRange(0, 10),
                        platformSelectionBehaviors = null,
                    ) {}
                }
                .build()
        assertThat(outOfBoundsData.textSelectionData).isNull()

        val oversizedText = "x".repeat(MAX_SELECTION_TEXT_CHARS + 1)
        val oversizedData =
            TextContextMenuBuilderScope()
                .apply {
                    addPlatformTextContextMenuItems(
                        context = context,
                        editable = false,
                        text = oversizedText,
                        selection = TextRange(0, oversizedText.length),
                        platformSelectionBehaviors = null,
                    ) {}
                }
                .build()
        assertThat(oversizedData.textSelectionData).isNull()
    }

    @OptIn(ExperimentalFoundationApi::class)
    @Test
    fun addPlatformTextContextMenuItems_whenSmartSelectionDisabled_leavesSelectionDataNull() {
        val context = InstrumentationRegistry.getInstrumentation().context
        val oldFlag = ComposeFoundationFlags.isSmartSelectionEnabled
        ComposeFoundationFlags.isSmartSelectionEnabled = false
        try {
            val data =
                TextContextMenuBuilderScope()
                    .apply {
                        addPlatformTextContextMenuItems(
                            context = context,
                            editable = false,
                            text = "hello@example.com",
                            selection = TextRange(0, 17),
                            platformSelectionBehaviors = null,
                        ) {}
                    }
                    .build()
            assertThat(data.textSelectionData).isNull()
        } finally {
            ComposeFoundationFlags.isSmartSelectionEnabled = oldFlag
        }
    }

    private fun withTextSelectionSupported(isSupported: Boolean, block: () -> Unit) {
        val oldIsSupported = TextToolbarHelper.isPlatformTextSelectionSupported
        TextToolbarHelper.isPlatformTextSelectionSupported = { isSupported }
        try {
            block()
        } finally {
            TextToolbarHelper.isPlatformTextSelectionSupported = oldIsSupported
        }
    }

    private fun testWithClassifier(
        context: Context,
        classifier: TextClassifier,
        block: () -> Unit,
    ) {
        val textClassificationManager =
            context.getSystemService(
                android.view.textclassifier.TextClassificationManager::class.java
            )!!
        val originalClassifier = textClassificationManager.textClassifier

        try {
            textClassificationManager.setTextClassifier(classifier)
            block()
        } finally {
            textClassificationManager.setTextClassifier(originalClassifier)
        }
    }

    private fun createClassificationWithIcon(actions: List<RemoteAction>): TextClassification {
        val builder = TextClassification.Builder().setText("hello")
        actions.forEach { builder.addAction(it) }
        return builder.build()
    }

    private fun createRemoteAction(context: Context, shouldShowIcon: Boolean): RemoteAction {
        val intent = Intent()
        val pendingIntent =
            PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_IMMUTABLE)
        // Create an icon using a res ID that definitely exists, like android.R.drawable.ic_delete
        val icon = Icon.createWithResource(context, android.R.drawable.ic_delete)

        val remoteAction = RemoteAction(icon, "Title", "Description", pendingIntent)
        remoteAction.setShouldShowIcon(shouldShowIcon)
        return remoteAction
    }

    private class TestTextClassifier(
        private val classification: TextClassification,
        private val suggestedRange: TextRange? = null,
    ) : TextClassifier {
        var classifyTextCallCount = 0
        var lastSuggestSelectionRequest: TextSelection.Request? = null

        override fun classifyText(request: TextClassification.Request): TextClassification {
            classifyTextCallCount++
            return classification
        }

        // Provide dummy implementations for the rest to satisfy the interface
        override fun suggestSelection(request: TextSelection.Request): TextSelection {
            lastSuggestSelectionRequest = request
            val start = suggestedRange?.min ?: request.startIndex
            val end = suggestedRange?.max ?: request.endIndex
            return TextSelection.Builder(start, end).build()
        }

        override fun generateLinks(request: TextLinks.Request): TextLinks {
            return TextLinks.Builder("").build()
        }
    }
}
