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

package androidx.compose.foundation.text.contextmenu.internal

import android.app.PendingIntent
import android.app.RemoteAction
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.LocaleList as AndroidLocaleList
import android.view.ActionMode
import android.view.Menu
import android.view.textclassifier.TextClassification
import androidx.compose.foundation.AndroidComposeFoundationFlags
import androidx.compose.foundation.ComposeFoundationFlags
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.text.contextmenu.data.TextContextMenuData
import androidx.compose.foundation.text.contextmenu.data.TextContextMenuSelectionData
import androidx.compose.foundation.text.contextmenu.data.TextContextMenuTextClassificationItem
import androidx.compose.foundation.text.contextmenu.provider.LocalTextContextMenuToolbarProvider
import androidx.compose.foundation.text.contextmenu.provider.TextContextMenuDataProvider
import androidx.compose.foundation.text.contextmenu.provider.TextContextMenuProvider
import androidx.compose.foundation.text.contextmenu.test.SpyTextActionModeCallback
import androidx.compose.foundation.text.contextmenu.test.assertNotNull
import androidx.compose.foundation.text.contextmenu.test.items
import androidx.compose.foundation.text.contextmenu.test.numberForLabel
import androidx.compose.foundation.text.contextmenu.test.numbersToData
import androidx.compose.foundation.text.contextmenu.test.testDataProvider
import androidx.compose.foundation.text.contextmenu.test.testItem
import androidx.compose.foundation.text.test.assertThatJob
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush.Companion.verticalGradient
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.AndroidUiDispatcher
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

class AndroidTextContextMenuToolbarProviderTest {
    @get:Rule val rule = createComposeRule()

    @Test
    fun whenDefault_expectedItemsAppear() = runTest {
        showTextContextMenu(testDataProvider(1, 2, 3))
        assertContextMenuExistsWithNumbers(1, 2, 3)
    }

    @Test
    fun whenCoroutineCancelled_toolbarDisappears() = runTest {
        val contextMenuCoroutine = showTextContextMenu(testDataProvider(1))
        assertContextMenuExistsWithNumbers(1)
        assertThatJob(contextMenuCoroutine).isActive()

        rule.runOnUiThread { contextMenuCoroutine.cancel() }
        rule.waitForIdle()
        assertContextMenuDoesNotExist()
        assertThatJob(contextMenuCoroutine).run {
            isCompleted()
            isCancelled()
        }
    }

    @Test
    fun whenCallingTwice_toolbarIsReplaced() = runTest {
        val firstContextMenuCoroutine = showTextContextMenu(testDataProvider(1))
        assertContextMenuExistsWithNumbers(1)
        assertContextMenuItemsWithNumbersDoNotExist(2)
        assertThatJob(firstContextMenuCoroutine).isActive()

        val secondContextMenuCoroutine = showTextContextMenu(testDataProvider(2))
        assertContextMenuItemsWithNumbersDoNotExist(1)
        assertContextMenuExistsWithNumbers(2)
        assertThatJob(firstContextMenuCoroutine).isCompleted()
        assertThatJob(secondContextMenuCoroutine).isActive()
    }

    @Test
    fun whenClickItemThatClosesToolbar_toolbarDisappearsAndCoroutineEnds() = runTest {
        val dataProvider =
            testDataProvider(data = { TextContextMenuData(listOf(testItem(1) { close() })) })
        val contextMenuCoroutine = showTextContextMenu(dataProvider)
        assertContextMenuExistsWithNumbers(1)
        assertThatJob(contextMenuCoroutine).isActive()

        clickItem(1)
        rule.waitForIdle()

        assertContextMenuDoesNotExist()
        assertThatJob(contextMenuCoroutine).isCompleted()
    }

    @Test
    fun whenClickItemThatDoesNothing_toolbarRemains() = runTest {
        val contextMenuCoroutine = showTextContextMenu(testDataProvider(1))
        assertContextMenuExistsWithNumbers(1)
        assertThatJob(contextMenuCoroutine).isActive()

        clickItem(1)
        rule.waitForIdle()

        assertContextMenuExistsWithNumbers(1)
        assertThatJob(contextMenuCoroutine).isActive()
    }

    @Test
    fun whenOuterContentRemoved_toolbarDisappearsAndCoroutineEnds() {
        var showOuterContent by mutableStateOf(true)
        runTest(outerContent = { if (showOuterContent) it() }) {
            val contextMenuCoroutine = showTextContextMenu(testDataProvider(1))
            assertContextMenuExistsWithNumbers(1)
            assertThatJob(contextMenuCoroutine).isActive()

            showOuterContent = false
            rule.waitForIdle()

            assertContextMenuDoesNotExist()
            assertThatJob(contextMenuCoroutine).isCompleted()
        }
    }

    @Test
    fun whenInnerContentRemoved_toolbarRemains() {
        var showInnerContent by mutableStateOf(true)
        runTest(innerContent = { if (showInnerContent) Box(Modifier.fillMaxSize()) }) {
            val contextMenuCoroutine = showTextContextMenu(testDataProvider(1))
            assertContextMenuExistsWithNumbers(1)
            assertThatJob(contextMenuCoroutine).isActive()

            showInnerContent = false
            rule.waitForIdle()

            assertContextMenuExistsWithNumbers(1)
            assertThatJob(contextMenuCoroutine).isActive()
        }
    }

    @Test
    fun whenIncomingMinConstraints_contentReceivesMinConstraints() {
        val innerContentTestTag = "inner"
        val smallerSize = 50
        val largerSize = 100
        val expectedConstraints =
            Constraints(
                minWidth = smallerSize,
                minHeight = smallerSize,
                maxWidth = largerSize,
                maxHeight = largerSize,
            )

        var actualConstraints: Constraints? = null
        runTest(
            outerContent = {
                val density = LocalDensity.current
                val smallerSizeDp = with(density) { smallerSize.toDp() }
                val largerSizeDp = with(density) { largerSize.toDp() }

                Box(
                    propagateMinConstraints = true,
                    modifier =
                        Modifier.background(Color.LightGray)
                            .sizeIn(
                                minWidth = smallerSizeDp,
                                minHeight = smallerSizeDp,
                                maxWidth = largerSizeDp,
                                maxHeight = largerSizeDp,
                            ),
                ) {
                    it()
                }
            },
            innerContent = {
                Box(
                    Modifier.layout { measurable, constraints ->
                            actualConstraints = constraints
                            val placeable = measurable.measure(constraints)
                            layout(placeable.width, placeable.height) { placeable.place(0, 0) }
                        }
                        .testTag(innerContentTestTag)
                )
            },
        ) {
            assertThat(actualConstraints).isEqualTo(expectedConstraints)
            rule.onNodeWithTag(innerContentTestTag).assertIsDisplayed()
        }
    }

    @Test
    fun whenAnchorLayoutMoves_toolbarMoves() {
        var length by mutableIntStateOf(0)
        runTest(
            outerContent = {
                Box(Modifier.fillMaxSize()) {
                    Box(
                        Modifier.offset { IntOffset(length, length) }
                            .background(Color.LightGray)
                            .size(150.dp)
                    ) {
                        it()
                    }
                }
            }
        ) {
            val contextMenuCoroutine = showTextContextMenu(testDataProvider(1))
            assertContextMenuExistsWithNumbers(1)
            assertThatJob(contextMenuCoroutine).isActive()

            val initialPosition = getContentMenuContentBoundsOnScreen()

            val expectedLength = 50
            length = expectedLength
            rule.waitForIdle()

            assertContextMenuExistsWithNumbers(1)
            assertThatJob(contextMenuCoroutine).isActive()

            val finalPosition = getContentMenuContentBoundsOnScreen()
            val delta = finalPosition - initialPosition
            assertThat(delta).isEqualTo(IntOffset(expectedLength, expectedLength))
        }
    }

    @Test
    fun whenAnchorLayoutScrolled_toolbarMoves() {
        val scrollState = ScrollState(0)
        val baseLength = 100
        val baseLengthDp = with(rule.density) { baseLength.toDp() }
        runTest(
            outerContent = {
                Box(Modifier.fillMaxSize()) {
                    Box(
                        Modifier.background(Color.LightGray)
                            .size(baseLengthDp * 2, baseLengthDp * 2)
                            .verticalScroll(scrollState)
                            .background(verticalGradient(0f to Color.Red, 1f to Color.Blue))
                            .size(baseLengthDp * 2, baseLengthDp * 3)
                    ) {
                        it()
                    }
                }
            }
        ) {
            val contextMenuCoroutine = showTextContextMenu(testDataProvider(1))
            assertContextMenuExistsWithNumbers(1)
            assertThatJob(contextMenuCoroutine).isActive()

            val initialPosition = getContentMenuContentBoundsOnScreen()

            launch { scrollState.scrollTo(scrollState.maxValue) }
            rule.waitForIdle()

            assertContextMenuExistsWithNumbers(1)
            assertThatJob(contextMenuCoroutine).isActive()

            val finalPosition = getContentMenuContentBoundsOnScreen()
            val delta = finalPosition - initialPosition
            assertThat(delta).isEqualTo(IntOffset(0, -baseLength))
        }
    }

    @Test
    fun whenDataProviderPositionUpdates_toolbarMoves() {
        var offset by mutableStateOf(Offset.Zero)
        runTest {
            val dataProvider =
                testDataProvider(positioner = { offset }, data = { numbersToData(1) })
            val contextMenuCoroutine = showTextContextMenu(dataProvider)
            assertContextMenuExistsWithNumbers(1)
            assertThatJob(contextMenuCoroutine).isActive()

            val initialPosition = getContentMenuContentBoundsOnScreen()

            offset = Offset(10f, 10f)
            rule.waitForIdle()

            assertContextMenuExistsWithNumbers(1)
            assertThatJob(contextMenuCoroutine).isActive()

            val finalPosition = getContentMenuContentBoundsOnScreen()
            val delta = finalPosition - initialPosition
            assertThat(delta).isEqualTo(offset.round())
        }
    }

    @Test
    fun whenDataProviderDataUpdates_positionDoesNotMove() {
        var itemNumber by mutableStateOf(1)
        runTest {
            val dataProvider = testDataProvider(data = { numbersToData(itemNumber) })
            val contextMenuCoroutine = showTextContextMenu(dataProvider)
            assertContextMenuExistsWithNumbers(1)
            assertContextMenuItemsWithNumbersDoNotExist(2, 3)
            assertThatJob(contextMenuCoroutine).isActive()

            val initialPosition = getContentMenuContentBoundsOnScreen()

            itemNumber = 2
            rule.waitForIdle()
            assertContextMenuItemsWithNumbersDoNotExist(1, 3)
            assertContextMenuExistsWithNumbers(2)
            assertThatJob(contextMenuCoroutine).isActive()
            assertThat(getContentMenuContentBoundsOnScreen()).isEqualTo(initialPosition)

            itemNumber = 3
            rule.waitForIdle()
            assertContextMenuItemsWithNumbersDoNotExist(1, 2)
            assertContextMenuExistsWithNumbers(3)
            assertThatJob(contextMenuCoroutine).isActive()
            assertThat(getContentMenuContentBoundsOnScreen()).isEqualTo(initialPosition)
        }
    }

    @Test
    fun whenDataProviderDataUpdates_itemsUpdate() {
        var itemNumber by mutableStateOf(1)
        runTest {
            val dataProvider = testDataProvider(data = { numbersToData(itemNumber) })
            val contextMenuCoroutine = showTextContextMenu(dataProvider)
            assertContextMenuExistsWithNumbers(1)
            assertContextMenuItemsWithNumbersDoNotExist(2, 3)
            assertThatJob(contextMenuCoroutine).isActive()

            itemNumber = 2
            rule.waitForIdle()
            assertContextMenuItemsWithNumbersDoNotExist(1, 3)
            assertContextMenuExistsWithNumbers(2)
            assertThatJob(contextMenuCoroutine).isActive()

            itemNumber = 3
            rule.waitForIdle()
            assertContextMenuItemsWithNumbersDoNotExist(1, 2)
            assertContextMenuExistsWithNumbers(3)
            assertThatJob(contextMenuCoroutine).isActive()
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = 24)
    fun whenTextSelectionSupported_setsAndClearsTextSelection() {
        var selectionData by
            mutableStateOf<TextContextMenuSelectionData?>(
                TextContextMenuSelectionData(
                    text = "Hello world",
                    selection = TextRange(0, 5),
                    localeList = LocaleList("en-US"),
                )
            )
        val setCalls = mutableListOf<SetTextSelectionCall>()
        val clearCalls = mutableListOf<ActionMode>()

        withTextSelectionOverride(
            isSupported = true,
            onSetTextSelection = { mode, text, start, end, locales ->
                setCalls += SetTextSelectionCall(mode, text.toString(), start, end, locales)
            },
            onClearTextSelection = { mode -> clearCalls += mode },
        ) {
            runTest {
                val dataProvider =
                    testDataProvider(
                        data = { numbersToData(1).also { it.textSelectionData = selectionData } }
                    )
                val contextMenuCoroutine = showTextContextMenu(dataProvider)
                assertContextMenuExistsWithNumbers(1)
                assertThat(setCalls).hasSize(1)
                assertThat(setCalls.last().text).isEqualTo("Hello world")
                assertThat(setCalls.last().start).isEqualTo(0)
                assertThat(setCalls.last().end).isEqualTo(5)
                assertThat(setCalls.last().locales.toLanguageTags()).isEqualTo("en-US")
                assertThat(clearCalls).isEmpty()

                // Update selection range (including reversed TextRange to verify min/max ordering).
                selectionData =
                    TextContextMenuSelectionData(
                        text = "Hello world",
                        selection = TextRange(11, 6),
                        localeList = LocaleList("en-US"),
                    )
                rule.waitForIdle()
                assertThat(setCalls).hasSize(2)
                assertThat(setCalls.last().start).isEqualTo(6)
                assertThat(setCalls.last().end).isEqualTo(11)
                assertThat(clearCalls).isEmpty()

                // Collapse selection while toolbar is still open -> clearTextSelection is called.
                selectionData =
                    TextContextMenuSelectionData(
                        text = "Hello world",
                        selection = TextRange(6, 6),
                        localeList = LocaleList("en-US"),
                    )
                rule.waitForIdle()
                assertThat(setCalls).hasSize(2)
                assertThat(clearCalls).hasSize(1)

                // Re-select text while toolbar is open -> setTextSelection is called again.
                selectionData =
                    TextContextMenuSelectionData(
                        text = "Hello world",
                        selection = TextRange(0, 11),
                        localeList = LocaleList("en-US"),
                    )
                rule.waitForIdle()
                assertThat(setCalls).hasSize(3)
                assertThat(setCalls.last().start).isEqualTo(0)
                assertThat(setCalls.last().end).isEqualTo(11)
                assertThat(clearCalls).hasSize(1)

                // Destroy action mode -> clearTextSelection is called.
                rule.runOnUiThread { contextMenuCoroutine.cancel() }
                rule.waitForIdle()
                assertThat(clearCalls).hasSize(2)
            }
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = 24)
    fun whenTextSelectionSupported_andNoSelection_doesNotCallSetOrClearTextSelection() {
        val setCalls = mutableListOf<SetTextSelectionCall>()
        val clearCalls = mutableListOf<ActionMode>()

        withTextSelectionOverride(
            isSupported = true,
            onSetTextSelection = { mode, text, start, end, locales ->
                setCalls += SetTextSelectionCall(mode, text.toString(), start, end, locales)
            },
            onClearTextSelection = { mode -> clearCalls += mode },
        ) {
            runTest {
                val contextMenuCoroutine = showTextContextMenu(testDataProvider(1))
                assertContextMenuExistsWithNumbers(1)
                assertThat(setCalls).isEmpty()
                assertThat(clearCalls).isEmpty()

                rule.runOnUiThread { contextMenuCoroutine.cancel() }
                rule.waitForIdle()
                assertThat(setCalls).isEmpty()
                assertThat(clearCalls).isEmpty()
            }
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = 28)
    fun whenTextSelectionSupported_skipsTextClassificationItems() {
        val context = InstrumentationRegistry.getInstrumentation().context
        val pendingIntent =
            PendingIntent.getActivity(context, 0, Intent(), PendingIntent.FLAG_IMMUTABLE)
        val icon = Icon.createWithResource(context, android.R.drawable.ic_delete)
        val remoteAction = RemoteAction(icon, "Assist", "Assist Description", pendingIntent)
        val classification =
            TextClassification.Builder().setText("Hello").addAction(remoteAction).build()
        val classificationComponent =
            TextContextMenuTextClassificationItem(
                key = Any(),
                textClassification = classification,
                index = 0,
                icon = null,
            )

        withTextSelectionOverride(isSupported = true) {
            runTest {
                val dataProvider =
                    testDataProvider(
                        data = {
                            TextContextMenuData(listOf(classificationComponent, testItem(1))).also {
                                it.textSelectionData =
                                    TextContextMenuSelectionData(
                                        text = "Hello world",
                                        selection = TextRange(0, 5),
                                        localeList = LocaleList.Empty,
                                    )
                            }
                        }
                    )
                showTextContextMenu(dataProvider)
                assertContextMenuExistsWithNumbers(1)
            }
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = 28)
    fun whenTextSelectionSupported_andSelectionDataInvalid_keepsTextClassificationItems() {
        val context = InstrumentationRegistry.getInstrumentation().context
        val pendingIntent =
            PendingIntent.getActivity(context, 0, Intent(), PendingIntent.FLAG_IMMUTABLE)
        val icon = Icon.createWithResource(context, android.R.drawable.ic_delete)
        val remoteAction = RemoteAction(icon, "Assist", "Assist Description", pendingIntent)
        val classification =
            TextClassification.Builder().setText("Hello").addAction(remoteAction).build()
        val classificationComponent =
            TextContextMenuTextClassificationItem(
                key = Any(),
                textClassification = classification,
                index = 0,
                icon = null,
            )
        val setCalls = mutableListOf<SetTextSelectionCall>()

        withTextSelectionOverride(
            isSupported = true,
            onSetTextSelection = { mode, text, start, end, locales ->
                setCalls += SetTextSelectionCall(mode, text.toString(), start, end, locales)
            },
        ) {
            runTest {
                val dataProvider =
                    testDataProvider(
                        data = {
                            TextContextMenuData(listOf(classificationComponent, testItem(1))).also {
                                it.textSelectionData =
                                    TextContextMenuSelectionData(
                                        text = "Hello",
                                        selection = TextRange(0, 99),
                                        localeList = LocaleList.Empty,
                                    )
                            }
                        }
                    )
                showTextContextMenu(dataProvider)
                assertThat(setCalls).isEmpty()
                assertContextMenuContainsTitles("Assist", "Item 1")
            }
        }
    }

    @OptIn(ExperimentalFoundationApi::class)
    @Test
    fun whenClickItemMutatesDataAndCloses_doesNotInvalidateBeforeFinish() {
        assumeTrue(ComposeFoundationFlags.isTextContextMenuToolbarDismissAnimationFixEnabled)
        var hasSelection by mutableStateOf(true)
        var offset by mutableStateOf(Offset.Zero)
        runTest {
            val dataProvider =
                testDataProvider(
                    positioner = { offset },
                    data = {
                        TextContextMenuData(
                            buildList {
                                if (hasSelection) {
                                    add(
                                        testItem(1) {
                                            hasSelection = false
                                            offset = Offset(10f, 10f)
                                            close()
                                        }
                                    )
                                }
                                add(testItem(2))
                            }
                        )
                    },
                )
            val contextMenuCoroutine = showTextContextMenu(dataProvider)
            assertContextMenuExistsWithNumbers(1, 2)
            assertThatJob(contextMenuCoroutine).isActive()

            val prepareCountBeforeClick = spyTextActionModeCallback.onPrepareActionModeCount
            val contentRectCountBeforeClick = spyTextActionModeCallback.onGetContentRectCount

            clickItem(1)
            rule.waitForIdle()

            assertContextMenuDoesNotExist()
            assertThatJob(contextMenuCoroutine).isCompleted()
            assertThat(spyTextActionModeCallback.onPrepareActionModeCount)
                .isEqualTo(prepareCountBeforeClick)
            assertThat(spyTextActionModeCallback.onGetContentRectCount)
                .isEqualTo(contentRectCountBeforeClick)
        }
    }

    @OptIn(ExperimentalFoundationApi::class)
    @Test
    fun whenDataAndPositionMutateAndCoroutineCancelled_doesNotInvalidateBeforeFinish() {
        assumeTrue(ComposeFoundationFlags.isTextContextMenuToolbarDismissAnimationFixEnabled)
        var hasSelection by mutableStateOf(true)
        var offset by mutableStateOf(Offset.Zero)
        runTest {
            val dataProvider =
                testDataProvider(
                    positioner = { offset },
                    data = { if (hasSelection) numbersToData(1, 2) else numbersToData(2) },
                )
            val contextMenuCoroutine = showTextContextMenu(dataProvider)
            assertContextMenuExistsWithNumbers(1, 2)
            assertThatJob(contextMenuCoroutine).isActive()

            val prepareCountBeforeDismiss = spyTextActionModeCallback.onPrepareActionModeCount
            val contentRectCountBeforeDismiss = spyTextActionModeCallback.onGetContentRectCount

            rule.runOnUiThread {
                hasSelection = false
                offset = Offset(10f, 10f)
                contextMenuCoroutine.cancel()
            }
            rule.waitForIdle()

            assertContextMenuDoesNotExist()
            assertThatJob(contextMenuCoroutine).run {
                isCompleted()
                isCancelled()
            }
            assertThat(spyTextActionModeCallback.onPrepareActionModeCount)
                .isEqualTo(prepareCountBeforeDismiss)
            assertThat(spyTextActionModeCallback.onGetContentRectCount)
                .isEqualTo(contentRectCountBeforeDismiss)
        }
    }

    @OptIn(ExperimentalFoundationApi::class)
    @Test
    fun whenStateMutatesAndDismissedViaSnapshotFlow_doesNotInvalidateBeforeFinish() {
        assumeTrue(ComposeFoundationFlags.isTextContextMenuToolbarDismissAnimationFixEnabled)
        var hasSelection by mutableStateOf(true)
        var offset by mutableStateOf(Offset.Zero)
        runTest {
            val dataProvider =
                testDataProvider(
                    positioner = { offset },
                    data = { if (hasSelection) numbersToData(1, 2) else numbersToData(2) },
                )
            val uiScope = CoroutineScope(AndroidUiDispatcher.Main)
            val contextMenuCoroutine =
                rule
                    .runOnUiThread {
                        uiScope.launch(start = CoroutineStart.UNDISPATCHED) {
                            provider.showTextContextMenu(dataProvider)
                        }
                    }
                    .also { rule.waitForIdle() }

            val observerJob =
                rule
                    .runOnUiThread {
                        uiScope.launch(start = CoroutineStart.UNDISPATCHED) {
                            snapshotFlow { hasSelection }
                                .collect { selected ->
                                    if (!selected) contextMenuCoroutine.cancel()
                                }
                        }
                    }
                    .also { rule.waitForIdle() }

            try {
                assertContextMenuExistsWithNumbers(1, 2)
                assertThatJob(contextMenuCoroutine).isActive()

                val prepareCountBeforeDismiss = spyTextActionModeCallback.onPrepareActionModeCount
                val contentRectCountBeforeDismiss = spyTextActionModeCallback.onGetContentRectCount

                rule.runOnUiThread {
                    hasSelection = false
                    offset = Offset(10f, 10f)
                }
                rule.waitForIdle()

                assertContextMenuDoesNotExist()
                assertThatJob(contextMenuCoroutine).run {
                    isCompleted()
                    isCancelled()
                }
                assertThat(spyTextActionModeCallback.onPrepareActionModeCount)
                    .isEqualTo(prepareCountBeforeDismiss)
                assertThat(spyTextActionModeCallback.onGetContentRectCount)
                    .isEqualTo(contentRectCountBeforeDismiss)
            } finally {
                observerJob.cancel()
            }
        }
    }

    @OptIn(ExperimentalFoundationApi::class)
    @Test
    @SdkSuppress(minSdkVersion = 24)
    fun whenActionModeTextSelectionForwardingFlagDisabled_doesNotCallSetTextSelection() {
        val setCalls = mutableListOf<SetTextSelectionCall>()
        val clearCalls = mutableListOf<ActionMode>()
        val oldFlag = AndroidComposeFoundationFlags.isActionModeTextSelectionForwardingEnabled
        AndroidComposeFoundationFlags.isActionModeTextSelectionForwardingEnabled = false
        try {
            withTextSelectionOverride(
                isSupported = true,
                onSetTextSelection = { mode, text, start, end, locales ->
                    setCalls += SetTextSelectionCall(mode, text.toString(), start, end, locales)
                },
                onClearTextSelection = { mode -> clearCalls += mode },
            ) {
                runTest {
                    val dataProvider =
                        testDataProvider(
                            data = {
                                numbersToData(1).also {
                                    it.textSelectionData =
                                        TextContextMenuSelectionData(
                                            text = "Hello world",
                                            selection = TextRange(0, 5),
                                            localeList = LocaleList("en-US"),
                                        )
                                }
                            }
                        )
                    val contextMenuCoroutine = showTextContextMenu(dataProvider)
                    assertContextMenuExistsWithNumbers(1)
                    assertThat(setCalls).isEmpty()
                    assertThat(clearCalls).isEmpty()

                    rule.runOnUiThread { contextMenuCoroutine.cancel() }
                    rule.waitForIdle()
                    assertThat(setCalls).isEmpty()
                    assertThat(clearCalls).isEmpty()
                }
            }
        } finally {
            AndroidComposeFoundationFlags.isActionModeTextSelectionForwardingEnabled = oldFlag
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = 24)
    fun whenCoroutineCancelledBeforeApplyNotifications_doesNotUpdateTextSelection() {
        var selectionData by
            mutableStateOf<TextContextMenuSelectionData?>(
                TextContextMenuSelectionData(
                    text = "Hello world",
                    selection = TextRange(0, 5),
                    localeList = LocaleList("en-US"),
                )
            )
        val setCalls = mutableListOf<SetTextSelectionCall>()
        val clearCalls = mutableListOf<ActionMode>()

        withTextSelectionOverride(
            isSupported = true,
            onSetTextSelection = { mode, text, start, end, locales ->
                setCalls += SetTextSelectionCall(mode, text.toString(), start, end, locales)
            },
            onClearTextSelection = { mode -> clearCalls += mode },
        ) {
            runTest {
                val dataProvider =
                    testDataProvider(
                        data = { numbersToData(1).also { it.textSelectionData = selectionData } }
                    )
                val contextMenuCoroutine = showTextContextMenu(dataProvider)
                assertContextMenuExistsWithNumbers(1)
                assertThat(setCalls).hasSize(1)
                assertThat(clearCalls).isEmpty()

                // Simulate a new selection starting on the UI thread that mutates state and
                // cancels the toolbar job before Snapshot.sendApplyNotifications() runs.
                rule.runOnUiThread {
                    selectionData =
                        TextContextMenuSelectionData(
                            text = "Goodbye world",
                            selection = TextRange(0, 7),
                            localeList = LocaleList("en-US"),
                        )
                    contextMenuCoroutine.cancel()
                    Snapshot.sendApplyNotifications()
                }
                rule.waitForIdle()

                assertContextMenuDoesNotExist()
                assertThat(setCalls).hasSize(1)
                assertThat(clearCalls).hasSize(1)
            }
        }
    }

    private data class SetTextSelectionCall(
        val mode: ActionMode,
        val text: String,
        val start: Int,
        val end: Int,
        val locales: AndroidLocaleList,
    )

    private fun withTextSelectionOverride(
        isSupported: Boolean,
        onSetTextSelection: (ActionMode, CharSequence, Int, Int, AndroidLocaleList) -> Unit =
            { _, _, _, _, _ ->
            },
        onClearTextSelection: (ActionMode) -> Unit = {},
        block: () -> Unit,
    ) {
        val oldIsSupported = TextToolbarHelper.isPlatformTextSelectionSupported
        val oldSet = TextToolbarHelper.setTextSelection
        val oldClear = TextToolbarHelper.clearTextSelection
        TextToolbarHelper.isPlatformTextSelectionSupported = { isSupported }
        TextToolbarHelper.setTextSelection = onSetTextSelection
        TextToolbarHelper.clearTextSelection = onClearTextSelection
        try {
            block()
        } finally {
            TextToolbarHelper.isPlatformTextSelectionSupported = oldIsSupported
            TextToolbarHelper.setTextSelection = oldSet
            TextToolbarHelper.clearTextSelection = oldClear
        }
    }

    @OptIn(ExperimentalFoundationApi::class)
    @Test
    fun whenDismissAnimationFixDisabled_showUpdateAndCloseStillWork() {
        val originalFlag = ComposeFoundationFlags.isTextContextMenuToolbarDismissAnimationFixEnabled
        ComposeFoundationFlags.isTextContextMenuToolbarDismissAnimationFixEnabled = false
        try {
            var itemNumber by mutableStateOf(1)
            var offset by mutableStateOf(Offset.Zero)
            runTest {
                val dataProvider =
                    testDataProvider(
                        positioner = { offset },
                        data = { numbersToData(itemNumber) },
                    )
                val contextMenuCoroutine = showTextContextMenu(dataProvider)
                assertContextMenuExistsWithNumbers(1)
                val initialPosition = getContentMenuContentBoundsOnScreen()

                itemNumber = 2
                offset = Offset(10f, 10f)
                rule.waitForIdle()
                assertContextMenuExistsWithNumbers(2)
                assertContextMenuItemsWithNumbersDoNotExist(1)
                assertThat(getContentMenuContentBoundsOnScreen() - initialPosition)
                    .isEqualTo(offset.round())

                rule.runOnUiThread { contextMenuCoroutine.cancel() }
                rule.waitForIdle()
                assertContextMenuDoesNotExist()
                assertThatJob(contextMenuCoroutine).isCompleted()
            }
        } finally {
            ComposeFoundationFlags.isTextContextMenuToolbarDismissAnimationFixEnabled = originalFlag
        }
    }

    @OptIn(ExperimentalFoundationApi::class)
    @Test
    fun whenDataUnchanged_onPrepareActionModeReturnsFalse() {
        assumeTrue(ComposeFoundationFlags.isTextContextMenuToolbarDismissAnimationFixEnabled)
        val initialData = numbersToData(1, 2)
        val updatedData = numbersToData(3)
        var currentData by mutableStateOf(initialData)
        runTest {
            val dataProvider = testDataProvider(data = { currentData })
            showTextContextMenu(dataProvider)
            assertContextMenuExistsWithNumbers(1, 2)

            // startActionMode() calls onCreateActionMode() then immediately onPrepareActionMode()
            // with the same TextContextMenuData; onPrepareActionMode must return false.
            assertThat(spyTextActionModeCallback.onPrepareActionModeReturnValues)
                .containsExactly(false)

            // Manually invalidating while data is still identical must also return false.
            rule.runOnUiThread { spyTextActionModeCallback.actionMode!!.invalidate() }
            rule.waitForIdle()
            assertThat(spyTextActionModeCallback.onPrepareActionModeReturnValues)
                .containsExactly(false, false)
                .inOrder()

            // Updating to a new TextContextMenuData instance must rebuild and return true.
            currentData = updatedData
            rule.waitForIdle()
            assertContextMenuExistsWithNumbers(3)
            assertThat(spyTextActionModeCallback.onPrepareActionModeReturnValues)
                .containsExactly(false, false, true)
                .inOrder()
        }
    }

    @OptIn(ExperimentalFoundationApi::class)
    @Test
    fun whenShownFromBackgroundThread_finishesActionModeAndSecondShowUsesNewData() {
        assumeTrue(ComposeFoundationFlags.isTextContextMenuToolbarDismissAnimationFixEnabled)
        runTest {
            val bgScope = CoroutineScope(Dispatchers.Default)

            val firstJob = bgScope.launch { provider.showTextContextMenu(testDataProvider(1)) }
            rule.waitUntil(5_000) { spyTextActionModeCallback.menu != null }
            assertContextMenuExistsWithNumbers(1)

            firstJob.cancel()
            rule.waitUntil(5_000) { firstJob.isCompleted && spyTextActionModeCallback.menu == null }
            assertContextMenuDoesNotExist()

            val secondJob = bgScope.launch { provider.showTextContextMenu(testDataProvider(2)) }
            rule.waitUntil(5_000) { spyTextActionModeCallback.menu != null }
            assertContextMenuExistsWithNumbers(2)
            assertContextMenuItemsWithNumbersDoNotExist(1)

            secondJob.cancel()
            rule.waitUntil(5_000) {
                secondJob.isCompleted && spyTextActionModeCallback.menu == null
            }
            assertContextMenuDoesNotExist()
        }
    }

    @OptIn(ExperimentalFoundationApi::class)
    @Test
    fun whenShownFromBackgroundThread_andDisposed_completesWithoutHanging() {
        assumeTrue(ComposeFoundationFlags.isTextContextMenuToolbarDismissAnimationFixEnabled)
        var showOuterContent by mutableStateOf(true)
        runTest(outerContent = { if (showOuterContent) it() }) {
            val bgScope = CoroutineScope(Dispatchers.Default)
            val job = bgScope.launch { provider.showTextContextMenu(testDataProvider(1)) }
            rule.waitUntil(5_000) { spyTextActionModeCallback.menu != null }

            showOuterContent = false
            rule.waitForIdle()

            rule.waitUntil(5_000) { job.isCompleted }
            assertContextMenuDoesNotExist()
            assertThatJob(job).isCompleted()
        }
    }

    private fun runTest(
        outerContent: @Composable (content: @Composable () -> Unit) -> Unit = { it() },
        innerContent: @Composable () -> Unit = { Box(Modifier.fillMaxSize()) },
        testBlock: TestScope.() -> Unit,
    ) {
        val spyTextActionModeCallback = SpyTextActionModeCallback()

        lateinit var provider: TextContextMenuProvider
        lateinit var coroutineScope: CoroutineScope

        rule.setContent {
            coroutineScope = rememberCoroutineScope()
            outerContent {
                ProvidePlatformTextContextMenuToolbar(
                    callbackInjector = { spyTextActionModeCallback.apply { delegate = it } }
                ) {
                    val localProvider = LocalTextContextMenuToolbarProvider.current
                    assertThat(localProvider).isNotNull()
                    provider = localProvider!!

                    innerContent()
                }
            }
        }

        TestScope(provider, spyTextActionModeCallback, coroutineScope).testBlock()
    }

    private inner class TestScope(
        val provider: TextContextMenuProvider,
        val spyTextActionModeCallback: SpyTextActionModeCallback,
        coroutineScope: CoroutineScope,
    ) : CoroutineScope by coroutineScope {
        fun showTextContextMenu(
            dataProvider: TextContextMenuDataProvider = testDataProvider()
        ): Job =
            rule
                .runOnUiThread {
                    launch(start = CoroutineStart.UNDISPATCHED) {
                        provider.showTextContextMenu(dataProvider)
                    }
                }
                .also { rule.waitForIdle() }

        fun assertContextMenuDoesNotExist() {
            assertWithMessage("The toolbar context menu should not exist (menu should be null).")
                .that(spyTextActionModeCallback.menu)
                .isNull()
        }

        fun assertContextMenuExistsWithNumbers(vararg expectedItemNumbers: Int) {
            assertThat(getActualItemNumbers())
                .containsAtLeastElementsIn(expectedItemNumbers.toList())
        }

        fun assertContextMenuItemsWithNumbersDoNotExist(vararg expectedItemNumbers: Int) {
            assertThat(getActualItemNumbers()).containsNoneIn(expectedItemNumbers.toList())
        }

        fun assertContextMenuContainsTitles(vararg expectedTitles: String) {
            val actualTitles = getExistingContextMenu().items().map { it.title?.toString() }
            assertThat(actualTitles).containsAtLeastElementsIn(expectedTitles.toList())
        }

        fun getContentMenuContentBoundsOnScreen(): IntOffset =
            assertNotNull(spyTextActionModeCallback.contentRect).topLeft.round()

        fun clickItem(i: Int) {
            val menu = getExistingContextMenu()
            val item = menu.items().first { it.title?.let(::numberForLabel) == i }
            rule.runOnUiThread {
                menu.performIdentifierAction(item.itemId, Menu.FLAG_PERFORM_NO_CLOSE)
            }
        }

        private fun getActualItemNumbers(): List<Int> {
            val menu = getExistingContextMenu()
            val actualNumbers = menu.items().map { it.title?.let(::numberForLabel) }
            assertThat(actualNumbers).doesNotContain(null)
            return actualNumbers.filterNotNull()
        }

        private fun getExistingContextMenu(): Menu {
            val menu = spyTextActionModeCallback.menu
            assertWithMessage("The toolbar context menu should exist (menu should be non-null).")
                .that(menu)
                .isNotNull()

            return menu!!
        }
    }
}
