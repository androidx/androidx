/*
 * Copyright 2024 The Android Open Source Project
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

package androidx.compose.ui.contentcapture

import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.util.LongSparseArray
import android.view.ViewStructure
import android.view.contentcapture.ContentCaptureSession
import android.view.translation.TranslationRequestValue
import android.view.translation.TranslationResponseValue
import android.view.translation.ViewTranslationRequest
import android.view.translation.ViewTranslationRequest.ID_TEXT
import android.view.translation.ViewTranslationResponse
import androidx.annotation.RequiresApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.AndroidComposeUiFlags
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.createAndroidComposeView
import androidx.compose.ui.platform.AndroidComposeView
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearTextSubstitution
import androidx.compose.ui.semantics.isShowingTextSubstitution
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.semanticsId
import androidx.compose.ui.semantics.setTextSubstitution
import androidx.compose.ui.semantics.showTextSubstitution
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.semantics.text
import androidx.compose.ui.semantics.textSubstitution
import androidx.compose.ui.test.TestActivity
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.core.view.contentcapture.ContentCaptureSessionCompat
import androidx.core.view.doOnDetach
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.MediumTest
import androidx.test.filters.SdkSuppress
import com.google.common.truth.Truth.assertThat
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.function.Consumer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.kotlin.any
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.atLeast
import org.mockito.kotlin.clearInvocations
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.doReturnConsecutively
import org.mockito.kotlin.eq
import org.mockito.kotlin.isNull
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.spy
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.verifyNoMoreInteractions
import org.mockito.kotlin.whenever

// TODO(mnuzen): move this test file to a sub package androidx.compose.ui.contentcapture
@OptIn(ExperimentalComposeUiApi::class)
@MediumTest
@SdkSuppress(minSdkVersion = 31)
@RunWith(AndroidJUnit4::class)
class ContentCaptureTest {
    @get:Rule val rule = createAndroidComposeRule<TestActivity>()

    private val tag = "tag"
    private lateinit var androidComposeView: AndroidComposeView
    private lateinit var contentCaptureSessionWrapper: ContentCaptureSessionWrapper
    private lateinit var viewStructure: ViewStructure
    private var savedV2Flag: Boolean = false

    @Before
    fun setUp() {
        savedV2Flag = AndroidComposeUiFlags.isContentCaptureV2Enabled
        AndroidComposeUiFlags.isContentCaptureV2Enabled = false
    }

    @After
    fun tearDown() {
        AndroidComposeUiFlags.isContentCaptureV2Enabled = savedV2Flag
    }

    @Test
    @SdkSuppress(minSdkVersion = 29)
    fun testInitContentCaptureSemanticsStructureChangeEvents_onStart() {
        // Arrange.
        rule.setContentWithContentCaptureEnabled(retainInteractionsDuringInitialization = true) {}

        // Act - Wait for initialization that is triggered by onStart().

        // Assert = verify the root node appeared.
        rule.runOnIdle {
            verify(contentCaptureSessionWrapper).newVirtualViewStructure(any(), any())
            verify(contentCaptureSessionWrapper).notifyViewAppeared(any())
            verify(contentCaptureSessionWrapper).flush()
            verify(viewStructure).setDimens(any(), any(), any(), any(), any(), any())
            verify(viewStructure, times(1)).extras
            verifyNoMoreInteractions(contentCaptureSessionWrapper)
            verifyNoMoreInteractions(viewStructure)
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = 29)
    fun testInitContentCaptureSemanticsStructureChangeEvents_onStop() {
        // Arrange.
        rule.setContentWithContentCaptureEnabled {}

        // Act.
        rule.runOnIdle {
            androidComposeView.doOnDetach {

                // Assert.
                verify(contentCaptureSessionWrapper).newAutofillId(any())
                verify(contentCaptureSessionWrapper).notifyViewDisappeared(any())
                verify(contentCaptureSessionWrapper).flush()
                verifyNoMoreInteractions(contentCaptureSessionWrapper)
                verifyNoMoreInteractions(viewStructure)
            }
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = 29)
    fun testSendContentCaptureSemanticsStructureChangeEvents_appeared() {
        // Arrange.
        var appeared by mutableStateOf(false)
        rule.mainClock.autoAdvance = false

        rule.setContentWithContentCaptureEnabled {
            Row(Modifier.size(100.dp).semantics {}) {
                if (appeared) {
                    Box(
                        Modifier.size(10.dp).semantics {
                            text = AnnotatedString("foo")
                            testTag = "testTagFoo"
                        }
                    )
                    Box(Modifier.size(10.dp).semantics { text = AnnotatedString("bar") })
                }
            }
        }

        val bundle1 = Bundle()
        val bundle2 = Bundle()
        whenever(viewStructure.extras).doReturnConsecutively(listOf(bundle1, bundle2))

        // Act.
        rule.runOnIdle { appeared = true }
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()

        // Assert.
        rule.runOnIdle {
            with(argumentCaptor<CharSequence>()) {
                verify(viewStructure, times(2)).setText(capture())
                assertThat(firstValue).isEqualTo("foo")
                assertThat(secondValue).isEqualTo("bar")
            }
            verify(viewStructure, times(2)).extras
            assertAdditionalIndices(bundle1, 0)
            assertAdditionalIndices(bundle2, 1)
            with(argumentCaptor<String>()) {
                verify(viewStructure, times(1)).setId(anyInt(), isNull(), isNull(), capture())
                assertThat(firstValue).isEqualTo("testTagFoo")
            }
            verify(contentCaptureSessionWrapper, times(0)).notifyViewsDisappeared(any())
            verify(contentCaptureSessionWrapper, times(2)).notifyViewAppeared(any())
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = 29)
    fun testSendContentCaptureSemanticsStructureChangeEvents_disappeared() {
        // Arrange.
        var disappeared by mutableStateOf(false)

        rule.mainClock.autoAdvance = false
        rule.setContentWithContentCaptureEnabled {
            if (!disappeared) {
                Row(Modifier.size(100.dp).semantics {}) {
                    Box(Modifier.size(10.dp).semantics {})
                    Box(Modifier.size(10.dp).semantics {})
                }
            }
        }

        // Act.
        rule.runOnIdle { disappeared = true }
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()

        // Assert.
        rule.runOnIdle {
            verify(contentCaptureSessionWrapper, times(3)).notifyViewDisappeared(any())
            verify(contentCaptureSessionWrapper, times(0)).notifyViewsAppeared(any())
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = 29)
    fun testSendContentCaptureSemanticsStructureChangeEvents_appearedAndDisappeared() {
        // Arrange.
        var appeared by mutableStateOf(false)

        rule.mainClock.autoAdvance = false
        rule.setContentWithContentCaptureEnabled {
            if (appeared) {
                Row(Modifier.size(100.dp).semantics {}) {
                    Box(Modifier.size(10.dp).semantics {})
                    Box(Modifier.size(10.dp).semantics {})
                }
            }
        }

        // Act.
        rule.runOnIdle { appeared = true }
        // TODO(b/272068594): This test was written to ensure that if the items appeared and
        //  disappeared before the 100ms, it would still report the items that were added and the
        //  items that were removed The items were (As long as the items had different IDs). However
        //  it is not possible for a items with different IDs to disappear as they are not existing.
        //  The mocks also limit us to write this test since we can't mock AutofillIDs since
        //  AutofillId is a final class, and these tests just use the autofill id of the parent
        //  view.
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()
        rule.runOnIdle { appeared = false }

        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()

        // Assert.
        rule.runOnIdle {
            verify(contentCaptureSessionWrapper, times(3)).notifyViewDisappeared(any())
            verify(contentCaptureSessionWrapper, times(3)).notifyViewAppeared(any())
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = 29)
    fun testSendContentCaptureSemanticsStructureChangeEvents_sameNodeAppearedThenDisappeared() {
        // Arrange.
        var appeared by mutableStateOf(false)

        rule.mainClock.autoAdvance = false
        rule.setContentWithContentCaptureEnabled {
            Box(Modifier.size(10.dp).semantics {}) {
                if (appeared) {
                    Box(Modifier.size(10.dp).semantics {})
                }
            }
        }

        rule.runOnIdle { appeared = true }
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()

        rule.runOnIdle {
            verify(contentCaptureSessionWrapper, times(1)).newAutofillId(any())
            verify(contentCaptureSessionWrapper, times(1)).newVirtualViewStructure(any(), any())
            verify(contentCaptureSessionWrapper, times(1)).notifyViewAppeared(any())
            verify(contentCaptureSessionWrapper, times(1)).flush()
            verifyNoMoreInteractions(contentCaptureSessionWrapper)
            clearInvocations(contentCaptureSessionWrapper)
        }

        // Act.
        rule.runOnIdle { appeared = false }
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()

        // Assert.
        rule.runOnIdle {
            verify(contentCaptureSessionWrapper, times(1)).newAutofillId(any())
            verify(contentCaptureSessionWrapper, times(1)).notifyViewDisappeared(any())
            verify(contentCaptureSessionWrapper, times(1)).flush()
            verifyNoMoreInteractions(contentCaptureSessionWrapper)
        }
    }

    @Test
    fun testSendContentCaptureSemanticsStructureChangeEvents_lazyList_onStart() = runBlocking {
        // Arrange.
        rule.setContentWithContentCaptureEnabled(retainInteractionsDuringInitialization = true) {
            ContentCaptureTestLazyList(rememberLazyListState())
        }

        // Act.
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()

        // Assert
        rule.runOnIdle {
            // At least 5 times(List itself + 4 children)
            verify(contentCaptureSessionWrapper, atLeast(5)).notifyViewAppeared(any())
            with(argumentCaptor<String>()) {
                verify(viewStructure, times(5)).setClassName(capture())
                assertThat(firstValue).isEqualTo("android.widget.ViewGroup")
                assertThat(secondValue).isEqualTo("android.widget.TextView")
                assertThat(thirdValue).isEqualTo("android.widget.TextView")
            }
        }
    }

    @Test
    fun testSendContentCaptureSemanticsStructureChangeEvents_lazyList_scrollDown1Item() =
        runBlocking {
            // Arrange.
            var listState: LazyListState? = null
            var scope: CoroutineScope? = null

            rule.setContentWithContentCaptureEnabled {
                listState = rememberLazyListState()
                scope = rememberCoroutineScope()
                ContentCaptureTestLazyList(listState!!)
            }

            val bundle1 = Bundle()
            whenever(viewStructure.extras).thenReturn(bundle1)

            // Act.
            rule.runOnIdle {
                // Perform scroll down action: text_4 appeared, text_0 disappeared
                scope?.launch { listState?.scrollToItem(index = 1) }
            }
            rule.mainClock.advanceTimeByFrame()
            rule.waitForIdle()

            // Assert.
            rule.runOnIdle {
                val viewStructures = mutableListOf<ViewStructure>()
                with(argumentCaptor<ViewStructure>()) {
                    verify(contentCaptureSessionWrapper, times(1)).notifyViewAppeared(capture())
                    viewStructures.addAll(allValues)
                }
                assertThat(viewStructures.size).isEqualTo(1)
                assertAdditionalIndices(bundle1, 3)
                verify(contentCaptureSessionWrapper, times(1)).notifyViewDisappeared(any())
            }
        }

    @Test
    fun testSendContentCaptureSemanticsStructureChangeEvents_lazyList_scrollDown2Items() =
        runBlocking {
            // Arrange
            var listState: LazyListState? = null
            var scope: CoroutineScope? = null

            rule.setContentWithContentCaptureEnabled {
                listState = rememberLazyListState()
                scope = rememberCoroutineScope()
                ContentCaptureTestLazyList(listState!!)
            }

            val bundle1 = Bundle()
            val bundle2 = Bundle()
            whenever(viewStructure.extras).doReturnConsecutively(listOf(bundle1, bundle2))
            rule.runOnIdle {
                // text_[4,5] appeared, text_[0,1] disappeared
                scope?.launch { listState?.scrollToItem(index = 2) }
            }
            rule.mainClock.advanceTimeByFrame()
            rule.waitForIdle()

            // Assert
            rule.runOnIdle {
                val viewStructures = mutableListOf<ViewStructure>()
                with(argumentCaptor<ViewStructure>()) {
                    verify(contentCaptureSessionWrapper, times(2)).notifyViewAppeared(capture())
                    viewStructures.addAll(allValues)
                }
                assertThat(viewStructures.size).isEqualTo(2)
                assertAdditionalIndices(bundle1, 2)
                assertAdditionalIndices(bundle2, 3)
                verify(contentCaptureSessionWrapper, times(2)).notifyViewDisappeared(any())
            }
        }

    @Test
    fun testSendContentCaptureSemanticsStructureChangeEvents_lazyList_scrollUp1Item() =
        runBlocking {
            // Arrange.
            var listState: LazyListState? = null
            var scope: CoroutineScope? = null

            rule.setContentWithContentCaptureEnabled {
                listState = rememberLazyListState(initialFirstVisibleItemIndex = 3)
                scope = rememberCoroutineScope()
                ContentCaptureTestLazyList(listState!!)
            }

            val bundle1 = Bundle()
            whenever(viewStructure.extras).thenReturn(bundle1)

            // Act.
            rule.runOnIdle {
                // Perform scroll down action: text_2 appeared, text_6 disappeared
                scope?.launch { listState?.scrollToItem(index = 2) }
            }
            rule.mainClock.advanceTimeByFrame()
            rule.waitForIdle()

            // Assert.
            rule.runOnIdle {
                val viewStructures = mutableListOf<ViewStructure>()
                with(argumentCaptor<ViewStructure>()) {
                    verify(contentCaptureSessionWrapper, times(1)).notifyViewAppeared(capture())
                    viewStructures.addAll(allValues)
                }
                assertThat(viewStructures.size).isEqualTo(1)
                assertAdditionalIndices(bundle1, 0)
                verify(contentCaptureSessionWrapper, times(1)).notifyViewDisappeared(any())
            }
        }

    @Test
    fun testSendContentCaptureSemanticsStructureChangeEvents_lazyList_scrollUp2Items() =
        runBlocking {
            // Arrange
            var listState: LazyListState? = null
            var scope: CoroutineScope? = null

            rule.setContentWithContentCaptureEnabled {
                listState = rememberLazyListState(initialFirstVisibleItemIndex = 3)
                scope = rememberCoroutineScope()
                ContentCaptureTestLazyList(listState!!)
            }

            val bundle1 = Bundle()
            val bundle2 = Bundle()
            whenever(viewStructure.extras).doReturnConsecutively(listOf(bundle1, bundle2))
            rule.runOnIdle {
                // text_[1,2] appeared, text_[5,6] disappeared
                scope?.launch { listState?.scrollToItem(index = 1) }
            }
            rule.mainClock.advanceTimeByFrame()
            rule.waitForIdle()

            // Assert
            rule.runOnIdle {
                val viewStructures = mutableListOf<ViewStructure>()
                with(argumentCaptor<ViewStructure>()) {
                    verify(contentCaptureSessionWrapper, times(2)).notifyViewAppeared(capture())
                    viewStructures.addAll(allValues)
                }
                assertThat(viewStructures.size).isEqualTo(2)
                assertAdditionalIndices(bundle1, 0)
                assertAdditionalIndices(bundle2, 1)
                verify(contentCaptureSessionWrapper, times(2)).notifyViewDisappeared(any())
            }
        }

    @Test
    @SdkSuppress(minSdkVersion = 31)
    fun testUpdateTranslationOnAppeared_showOriginal() {
        // Arrange.
        var appeared by mutableStateOf(false)
        var result = true

        rule.mainClock.autoAdvance = false
        rule.setContentWithContentCaptureEnabled {
            Box(Modifier.size(10.dp).semantics {}) {
                if (appeared) {
                    Box(
                        Modifier.size(10.dp).semantics {
                            text = AnnotatedString("foo")
                            isShowingTextSubstitution = true
                            showTextSubstitution {
                                result = it
                                true
                            }
                        }
                    )
                }
            }
        }
        rule.runOnIdle { androidComposeView.contentCaptureManager.onHideTranslation() }

        // Act.
        rule.runOnIdle { appeared = true }
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()

        // Assert.
        rule.runOnIdle { assertThat(result).isFalse() }
    }

    @Test
    @SdkSuppress(minSdkVersion = 31)
    fun testUpdateTranslationOnAppeared_showTranslated() {
        // Arrange.
        var appeared by mutableStateOf(false)
        var result = false

        rule.mainClock.autoAdvance = false
        rule.setContentWithContentCaptureEnabled {
            Box(Modifier.size(10.dp).semantics {}) {
                if (appeared) {
                    Box(
                        Modifier.size(10.dp).semantics {
                            text = AnnotatedString("foo")
                            isShowingTextSubstitution = false
                            showTextSubstitution {
                                result = it
                                true
                            }
                        }
                    )
                }
            }
        }
        rule.runOnIdle { androidComposeView.contentCaptureManager.onShowTranslation() }

        // Act.
        rule.runOnIdle { appeared = true }
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()

        // Assert.
        rule.runOnIdle { assertThat(result).isTrue() }
    }

    @Test
    @SdkSuppress(minSdkVersion = 31)
    fun testOnCreateVirtualViewTranslationRequests() {
        // Arrange.
        rule.mainClock.autoAdvance = false
        rule.setContentWithContentCaptureEnabled {
            Box(Modifier.size(10.dp).semantics { text = AnnotatedString("bar") }) {
                Box(
                    Modifier.size(10.dp).semantics {
                        testTag = tag
                        text = AnnotatedString("foo")
                    }
                )
            }
        }
        val virtualViewId = rule.onNodeWithTag(tag).semanticsId()

        val ids = LongArray(1).apply { this[0] = virtualViewId.toLong() }
        val requestsCollector: Consumer<ViewTranslationRequest?> = mock()

        // Act.
        rule.runOnIdle {
            androidComposeView.onCreateVirtualViewTranslationRequests(
                ids,
                IntArray(0),
                requestsCollector,
            )
        }

        // Assert.
        rule.runOnIdle {
            with(argumentCaptor<ViewTranslationRequest>()) {
                verify(requestsCollector).accept(capture())
                assertThat(firstValue)
                    .isEqualTo(
                        ViewTranslationRequest.Builder(
                                androidComposeView.autofillId,
                                virtualViewId.toLong(),
                            )
                            .setValue(
                                ID_TEXT,
                                TranslationRequestValue.forText(AnnotatedString("foo")),
                            )
                            .build()
                    )
            }
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = 31)
    fun testOnVirtualViewTranslationResponses() {
        // Arrange.
        var result: AnnotatedString? = null
        rule.mainClock.autoAdvance = false
        rule.setContentWithContentCaptureEnabled {
            Box(Modifier.size(10.dp).semantics { text = AnnotatedString("bar") }) {
                Box(
                    Modifier.size(10.dp).semantics {
                        testTag = tag
                        text = AnnotatedString("foo")
                        setTextSubstitution {
                            result = it
                            true
                        }
                    }
                )
            }
        }
        val virtualViewId = rule.onNodeWithTag(tag).semanticsId()

        // Act.
        rule.runOnIdle {
            androidComposeView.onVirtualViewTranslationResponses(
                LongSparseArray<ViewTranslationResponse?>().apply {
                    append(
                        virtualViewId.toLong(),
                        ViewTranslationResponse.Builder(androidComposeView.autofillId)
                            .setValue(
                                ID_TEXT,
                                TranslationResponseValue.Builder(0).setText("bar").build(),
                            )
                            .build(),
                    )
                }
            )
        }

        // Assert.
        rule.runOnIdle { assertThat(result).isEqualTo(AnnotatedString("bar")) }
    }

    @Test
    @SdkSuppress(minSdkVersion = 31)
    fun testOnShowTranslation() {
        // Arrange.
        var result = false
        rule.mainClock.autoAdvance = false
        rule.setContentWithContentCaptureEnabled {
            Box(Modifier.size(10.dp).semantics { text = AnnotatedString("bar") }) {
                Box(
                    Modifier.size(10.dp).semantics {
                        textSubstitution = AnnotatedString("foo")
                        isShowingTextSubstitution = false
                        showTextSubstitution {
                            result = it
                            true
                        }
                    }
                )
            }
        }

        // Act.
        rule.runOnIdle { androidComposeView.contentCaptureManager.onShowTranslation() }

        // Assert.
        rule.runOnIdle { assertThat(result).isTrue() }
    }

    @Test
    fun handlerUsesViewHandler() {
        rule.setContentWithContentCaptureEnabled {
            assertThat(androidComposeView.contentCaptureManager.handler)
                .isSameInstanceAs(androidComposeView.handler)
        }
    }

    @Test
    // verify fix for b/486235925
    fun handlerReturnsNullWhenDetached_doesntCrash() {
        rule.setContentWithContentCaptureEnabled {
            val view = androidComposeView
            val manager = view.contentCaptureManager

            // 1. Initial state: Attached
            assertThat(manager.handler).isNotNull()

            // 2. Action: Detach the view from the window
            val parent = view.parent as android.view.ViewGroup
            parent.removeView(view)

            // 3. Verify: handler should now be null
            // ensure we're reading the _attached_ handler
            assertThat(manager.handler).isNull()

            // 4. Verify: should not crash even with null handler
            manager.onSemanticsChange()
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = 31)
    fun testOnHideTranslation() {
        // Arrange.
        var result = true
        rule.mainClock.autoAdvance = false
        rule.setContentWithContentCaptureEnabled {
            Box(Modifier.size(10.dp).semantics { text = AnnotatedString("bar") }) {
                Box(
                    Modifier.size(10.dp).semantics {
                        text = AnnotatedString("bar")
                        textSubstitution = AnnotatedString("foo")
                        isShowingTextSubstitution = true
                        showTextSubstitution {
                            result = it
                            true
                        }
                    }
                )
            }
        }

        // Act.
        rule.runOnIdle { androidComposeView.contentCaptureManager.onHideTranslation() }
        // Assert.
        rule.runOnIdle { assertThat(result).isFalse() }
    }

    @Test
    @SdkSuppress(minSdkVersion = 31)
    fun testOnClearTranslation() {
        // Arrange.
        var result = false
        rule.mainClock.autoAdvance = false
        rule.setContentWithContentCaptureEnabled {
            Box(Modifier.size(10.dp).semantics { text = AnnotatedString("bar") }) {
                Box(
                    Modifier.size(10.dp).semantics {
                        text = AnnotatedString("bar")
                        isShowingTextSubstitution = true
                        clearTextSubstitution {
                            result = true
                            true
                        }
                    }
                )
            }
        }

        // Act.
        rule.runOnIdle { androidComposeView.contentCaptureManager.onClearTranslation() }
        // Assert.
        rule.runOnIdle { assertThat(result).isTrue() }
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private fun ComposeContentTestRule.setContentWithContentCaptureEnabled(
        retainInteractionsDuringInitialization: Boolean = false,
        content: @Composable () -> Unit,
    ) {
        contentCaptureSessionWrapper = mock()
        viewStructure = mock()

        whenever(contentCaptureSessionWrapper.newVirtualViewStructure(any(), any()))
            .thenReturn(viewStructure)

        // TODO(mnuzen): provideContentCaptureManager as a compositionLocal so that instead of
        //  casting view and getting ContentCaptureManager, retrieve it via
        //  `LocalContentCaptureManager.current`
        setContent {
            androidComposeView = LocalView.current as AndroidComposeView
            androidComposeView.contentCaptureManager
                .SendRecurringContentCaptureEventsIntervalMillis = 0L
            // The initial composition runs before the manager starts observing the lifecycle, so
            // the session is injected before onStart reads it.
            androidComposeView.contentCaptureManager.onContentCaptureSession = {
                contentCaptureSessionWrapper
            }

            whenever(contentCaptureSessionWrapper.newAutofillId(any())).thenAnswer {
                androidComposeView.autofillId
            }

            content()
        }

        // Advance the clock past the first accessibility event loop, and clear the initial
        // as we are want the assertions to check the events that were generated later.
        mainClock.advanceTimeByFrame()
        waitForIdle()

        runOnIdle {
            if (!retainInteractionsDuringInitialization) {
                clearInvocations(contentCaptureSessionWrapper, viewStructure)
            }
        }
    }

    @Composable
    private fun ContentCaptureTestLazyList(listState: LazyListState) {
        val itemCount = 20
        LazyColumn(state = listState, modifier = Modifier.testTag("LazyColumn").height(36.dp)) {
            items(itemCount) { index ->
                Box(
                    Modifier.size(10.dp).testTag("Item_$index").semantics {
                        text = AnnotatedString("text_$index")
                    }
                )
            }
        }
    }

    private fun assertAdditionalIndices(bundle: Bundle, expected: Int) {
        assertThat(
                bundle.getInt(
                    AndroidContentCaptureManager.VIEW_STRUCTURE_BUNDLE_KEY_ADDITIONAL_INDEX
                )
            )
            .isEqualTo(expected)
    }

    @Test
    fun onViewDetachedFromWindow_nullHandler_doesNotCrash() {
        // A newly instantiated View is not attached to a window, so view.handler is null.
        rule.runOnUiThread {
            val view = rule.createAndroidComposeView(coroutineContext = Dispatchers.Main)
            val manager =
                AndroidContentCaptureManager(host = view, onContentCaptureSession = { null })
            manager.onViewDetachedFromWindow(view)
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = 29)
    fun onViewDetachedFromWindow_runnableExitsEarly_whenDetached() {
        rule.runOnUiThread {
            val rawView = rule.createAndroidComposeView(coroutineContext = Dispatchers.Main)
            val view = spy(rawView)

            // Stub isAttachedToWindow to return true initially
            doReturn(true).whenever(view).isAttachedToWindow

            val mockSession = mock<ContentCaptureSessionWrapper>()
            val manager =
                AndroidContentCaptureManager(host = view, onContentCaptureSession = { mockSession })

            // Trigger onStart to initialize the session so isEnabled is true
            manager.onStart(mock())

            // Trigger attach
            manager.onViewAttachedToWindow(view)

            // Trigger semantics change which posts the checker
            manager.onSemanticsChange()

            // Simulate detachment by stubbing isAttachedToWindow to false
            doReturn(false).whenever(view).isAttachedToWindow

            // Reset spy view invocations
            clearInvocations(view)

            // Run the manager runnable (simulating looper execution)
            manager.run()

            // Verify that view.measureAndLayout() was never called (exited early)
            verify(view, never()).measureAndLayout()
        }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun AndroidContentCaptureManager.hasPendingChangeChecker(): Boolean =
        checkNotNull(handler).hasCallbacks(this)

    @Test
    @SdkSuppress(minSdkVersion = 29)
    fun pendingChangeChecker_whenStoppedBeforeExecution_resetsFlagSoOnStartRecovers() {
        var textValue by mutableStateOf("initial")
        rule.mainClock.autoAdvance = false
        rule.setContentWithContentCaptureEnabled {
            Box(Modifier.size(20.dp).semantics { text = AnnotatedString(textValue) })
        }

        val manager = androidComposeView.contentCaptureManager
        rule.runOnUiThread {
            manager.onSemanticsChange()
            assertThat(manager.hasPendingChangeChecker()).isTrue()
            manager.onStop(mock())
        }
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()

        rule.runOnIdle {
            manager.onStart(mock())
            clearInvocations(contentCaptureSessionWrapper)
            textValue = "updated"
        }
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()

        rule.runOnIdle {
            verify(contentCaptureSessionWrapper).notifyViewTextChanged(any(), eq("updated"))
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = 29)
    fun onViewDetachedFromWindow_whileChangeCheckerPending_resetsFlagSoReattachRecovers() {
        var textValue by mutableStateOf("initial")
        rule.mainClock.autoAdvance = false
        rule.setContentWithContentCaptureEnabled {
            Box(Modifier.size(20.dp).semantics { text = AnnotatedString(textValue) })
        }

        val manager = androidComposeView.contentCaptureManager
        rule.runOnUiThread {
            manager.onSemanticsChange()
            assertThat(manager.hasPendingChangeChecker()).isTrue()
            manager.onViewDetachedFromWindow(androidComposeView)
        }
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()

        rule.runOnIdle {
            manager.onViewAttachedToWindow(androidComposeView)
            manager.onStart(mock())
            clearInvocations(contentCaptureSessionWrapper)
            textValue = "updated"
        }
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()

        rule.runOnIdle {
            verify(contentCaptureSessionWrapper).notifyViewTextChanged(any(), eq("updated"))
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = 29)
    fun onSemanticsChange_batchesRapidChangesWithinRecurringInterval() {
        var textValue by mutableStateOf("t0")
        rule.mainClock.autoAdvance = false
        rule.setContentWithContentCaptureEnabled {
            Box(Modifier.size(20.dp).semantics { text = AnnotatedString(textValue) })
        }

        val dispatchedTexts = CopyOnWriteArrayList<String>()
        whenever(contentCaptureSessionWrapper.notifyViewTextChanged(any(), any())).thenAnswer {
            dispatchedTexts.add(it.getArgument<CharSequence>(1).toString())
            Unit
        }

        rule.runOnUiThread { textValue = "t1" }
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()

        rule.runOnIdle {
            androidComposeView.contentCaptureManager
                .SendRecurringContentCaptureEventsIntervalMillis = 500L
        }

        for (i in 2..4) {
            rule.runOnUiThread { textValue = "t$i" }
            rule.mainClock.advanceTimeByFrame()
            rule.waitForIdle()
        }
        rule.waitUntil(timeoutMillis = 2_000) { "t4" in dispatchedTexts }

        rule.runOnIdle {
            verify(contentCaptureSessionWrapper).notifyViewTextChanged(any(), eq("t1"))
            verify(contentCaptureSessionWrapper, never()).notifyViewTextChanged(any(), eq("t2"))
            verify(contentCaptureSessionWrapper, never()).notifyViewTextChanged(any(), eq("t3"))
            verify(contentCaptureSessionWrapper).notifyViewTextChanged(any(), eq("t4"))
        }
    }

    @OptIn(ExperimentalComposeUiApi::class)
    @Test
    @SdkSuppress(minSdkVersion = 29)
    fun onSemanticsChange_whenBatchingFlagDisabled_dispatchesEveryChangeImmediately() {
        val saved = AndroidComposeUiFlags.isContentCaptureSemanticsBatchingEnabled
        AndroidComposeUiFlags.isContentCaptureSemanticsBatchingEnabled = false
        try {
            var textValue by mutableStateOf("t0")
            rule.mainClock.autoAdvance = false
            rule.setContentWithContentCaptureEnabled {
                Box(Modifier.size(20.dp).semantics { text = AnnotatedString(textValue) })
            }
            rule.runOnIdle {
                androidComposeView.contentCaptureManager
                    .SendRecurringContentCaptureEventsIntervalMillis = 500L
                clearInvocations(contentCaptureSessionWrapper, viewStructure)
            }

            for (i in 1..4) {
                rule.runOnUiThread { textValue = "t$i" }
                rule.mainClock.advanceTimeByFrame()
                rule.waitForIdle()
            }

            rule.runOnIdle {
                verify(contentCaptureSessionWrapper).notifyViewTextChanged(any(), eq("t1"))
                verify(contentCaptureSessionWrapper).notifyViewTextChanged(any(), eq("t2"))
                verify(contentCaptureSessionWrapper).notifyViewTextChanged(any(), eq("t3"))
                verify(contentCaptureSessionWrapper).notifyViewTextChanged(any(), eq("t4"))
            }
        } finally {
            AndroidComposeUiFlags.isContentCaptureSemanticsBatchingEnabled = saved
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = 29)
    fun lazyColumnScroll_batchesSemanticsChangeWithinRecurringInterval() = runBlocking {
        var listState: LazyListState? = null
        var scope: CoroutineScope? = null
        rule.mainClock.autoAdvance = false
        rule.setContentWithContentCaptureEnabled {
            listState = rememberLazyListState()
            scope = rememberCoroutineScope()
            ContentCaptureTestLazyList(listState!!)
        }
        whenever(viewStructure.extras).thenAnswer { Bundle() }

        rule.runOnIdle { scope?.launch { listState?.scrollToItem(index = 1) } }
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()

        rule.runOnIdle {
            androidComposeView.contentCaptureManager
                .SendRecurringContentCaptureEventsIntervalMillis = 300L
            clearInvocations(contentCaptureSessionWrapper, viewStructure)
        }

        val appearedCount = AtomicInteger(0)
        val disappearedCount = AtomicInteger(0)
        whenever(contentCaptureSessionWrapper.notifyViewAppeared(any())).thenAnswer {
            appearedCount.incrementAndGet()
            Unit
        }
        whenever(contentCaptureSessionWrapper.notifyViewDisappeared(any())).thenAnswer {
            disappearedCount.incrementAndGet()
            Unit
        }

        rule.runOnIdle { scope?.launch { listState?.scrollToItem(index = 2) } }
        rule.mainClock.advanceTimeBy(32)
        rule.waitForIdle()

        rule.runOnIdle {
            verify(contentCaptureSessionWrapper, never()).newVirtualViewStructure(any(), any())
        }

        rule.waitUntil(timeoutMillis = 3_000) {
            appearedCount.get() >= 1 && disappearedCount.get() >= 1
        }

        rule.runOnIdle {
            verify(contentCaptureSessionWrapper, times(1)).notifyViewAppeared(any())
            verify(contentCaptureSessionWrapper, times(1)).notifyViewDisappeared(any())
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = 29)
    fun boundsUpdatesEventLoop_whenStoppedWhilePending_doesNotPostCallback() {
        var textValue by mutableStateOf("initial")
        rule.mainClock.autoAdvance = false
        rule.setContentWithContentCaptureEnabled {
            Box(Modifier.size(20.dp).semantics { text = AnnotatedString(textValue) })
        }

        val manager = androidComposeView.contentCaptureManager
        rule.runOnIdle { manager.onLayoutChange() }

        rule.runOnUiThread {
            manager.onLayoutChange()
            manager.onStop(mock())
            manager.onLayoutChange()
            assertThat(manager.hasPendingChangeChecker()).isFalse()
        }
        rule.waitForIdle()

        rule.runOnIdle {
            manager.onStart(mock())
            clearInvocations(contentCaptureSessionWrapper)
            textValue = "afterRestart"
        }
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()

        rule.runOnIdle {
            verify(contentCaptureSessionWrapper).notifyViewTextChanged(any(), eq("afterRestart"))
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = 29)
    fun testSendContentCaptureEvents_respectsBatchIntervalDelay() {
        // Arrange.
        var appeared by mutableStateOf(false)
        rule.mainClock.autoAdvance = false
        rule.setContentWithContentCaptureEnabled {
            Box(Modifier.size(10.dp).semantics {}) {
                if (appeared) {
                    Box(Modifier.size(10.dp).semantics { text = AnnotatedString("foo") })
                }
            }
        }

        val batchIntervalMs = 200L
        rule.runOnIdle {
            androidComposeView.contentCaptureManager
                .SendRecurringContentCaptureEventsIntervalMillis = batchIntervalMs
        }

        val appearedCount = AtomicInteger(0)
        val disappearedCount = AtomicInteger(0)
        val appearedTime = AtomicLong(0L)
        val disappearedTime = AtomicLong(0L)
        whenever(contentCaptureSessionWrapper.notifyViewAppeared(any())).thenAnswer {
            appearedCount.incrementAndGet()
            appearedTime.set(SystemClock.uptimeMillis())
            Unit
        }
        whenever(contentCaptureSessionWrapper.notifyViewDisappeared(any())).thenAnswer {
            disappearedCount.incrementAndGet()
            disappearedTime.set(SystemClock.uptimeMillis())
            Unit
        }

        // Act - trigger appearance and wait for it to be dispatched.
        rule.runOnIdle { appeared = true }
        rule.mainClock.advanceTimeByFrame()
        rule.waitUntil(timeoutMillis = 2_000) { appearedCount.get() > 0 }

        // Trigger disappearance immediately after appearance is dispatched.
        rule.runOnIdle { appeared = false }
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()

        // Assert - follow-up ContentCapture pass was deferred by postDelayed, not dispatched
        // immediately.
        assertThat(disappearedCount.get()).isEqualTo(0)

        // Wait for the delayed pass to dispatch the disappearance.
        rule.waitUntil(timeoutMillis = 2_000) { disappearedCount.get() > 0 }
        assertThat(disappearedCount.get()).isEqualTo(1)
        assertThat(disappearedTime.get() - appearedTime.get()).isAtLeast(100L)
    }

    @Test
    @SdkSuppress(minSdkVersion = 29)
    fun createComposeContentCaptureSession_belowSdk37_2_returnsV1Session() {
        rule.runOnUiThread {
            val view = rule.createAndroidComposeView(coroutineContext = Dispatchers.Main)
            val platformSession = mock<ContentCaptureSession>()
            val sessionCompat =
                ContentCaptureSessionCompat.toContentCaptureSessionCompat(platformSession, view)

            val wrapper = createComposeContentCaptureSession(sessionCompat)

            if (
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN &&
                    Build.VERSION.SDK_INT_FULL >= Build.VERSION_CODES_FULL.CINNAMON_BUN_2
            ) {
                assertThat(wrapper.javaClass)
                    .isEqualTo(ComposeContentCaptureSessionApiV2::class.java)
            } else {
                assertThat(wrapper.javaClass).isEqualTo(ComposeContentCaptureSession::class.java)
                assertThat(wrapper.contentCaptureVersion)
                    .isEqualTo(ContentCaptureSessionWrapper.VERSION_1)
            }
        }
    }
}
