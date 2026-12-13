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

package androidx.pdf.view

import android.graphics.Point
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.view.Display
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.ComponentActivity
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.pdf.FakePdfDocument
import androidx.pdf.models.FormWidgetInfo
import androidx.pdf.view.PdfViewAccessibilityManager.Companion.FORM_WIDGET_VIRTUAL_VIEW_ID_OFFSET
import androidx.pdf.view.layout.PageLayoutManager
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.setMain
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Config.TARGET_SDK])
class PdfViewAccessibilityManagerUnitTest {

    private val testDispatcher = UnconfinedTestDispatcher()
    private val testScope = TestScope(testDispatcher)
    private val errorFlow = MutableSharedFlow<Throwable>()

    private lateinit var pdfDocument: FakePdfDocument
    private lateinit var pdfView: PdfView
    private lateinit var pageLayoutManager: PageLayoutManager
    private lateinit var pageManager: PageManager
    private lateinit var accessibilityManager: PdfViewAccessibilityManager

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        val display =
            activity
                .getSystemService(DisplayManager::class.java)
                .getDisplay(Display.DEFAULT_DISPLAY)
        val displayContext = activity.createDisplayContext(display)

        pdfDocument =
            FakePdfDocument(pages = listOf(Point(100, 200), Point(100, 200), Point(100, 200)))

        pdfView =
            PdfView(displayContext).apply {
                isFormFillingEnabled = true
                this.pdfDocument = this@PdfViewAccessibilityManagerUnitTest.pdfDocument
            }
        activity.findViewById<ViewGroup>(android.R.id.content).addView(pdfView)
        pdfView.measure(
            View.MeasureSpec.makeMeasureSpec(100, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(1000, View.MeasureSpec.EXACTLY),
        )
        pdfView.layout(0, 0, 100, 1000)

        pageLayoutManager =
            PageLayoutManager(
                pdfDocument = pdfDocument,
                backgroundScope = testScope,
                errorFlow = errorFlow,
                isFormFillingEnabled = { true },
            )
        pageLayoutManager.paginationModel.addPage(0, Point(100, 200))

        pageManager =
            PageManager(
                pdfDocument = pdfDocument,
                backgroundScope = testScope,
                maxBitmapSizePx = Point(1000, 1000),
                errorFlow = errorFlow,
                isAccessibilityEnabled = true,
            )

        val formWidgetInteractionHandler = FormWidgetInteractionHandler(activity, testScope) {}

        accessibilityManager =
            PdfViewAccessibilityManager(
                pdfView = pdfView,
                pageLayoutManager = pageLayoutManager,
                pageManager = pageManager,
                formWidgetInteractionHandler = formWidgetInteractionHandler,
                getFastScroller = { null },
            )
    }

    @Test
    fun createAccessibilityNodeInfo_staleVirtualViewId_doesNotCrashAndSetsFallbackBounds() {
        val provider = requireNotNull(accessibilityManager.getAccessibilityNodeProvider(pdfView))

        val node = provider.createAccessibilityNodeInfo(100)

        assertFallbackNode(node)
    }

    @Test
    fun createAccessibilityNodeInfo_negativeInvalidVirtualViewId_doesNotCrashAndSetsFallbackBounds() {
        val provider = requireNotNull(accessibilityManager.getAccessibilityNodeProvider(pdfView))

        val node = provider.createAccessibilityNodeInfo(-2)

        assertFallbackNode(node)
    }

    @Test
    fun createAccessibilityNodeInfo_evictedPageFormWidget_doesNotCrashAndSetsFallbackBounds() {
        val widget =
            FormWidgetInfo.createCheckbox(
                widgetIndex = 0,
                widgetRect = Rect(10, 10, 40, 40),
                textValue = "false",
                accessibilityLabel = "Agree",
                isReadOnly = false,
            )
        pageManager.pages.put(0, createPage(pageNum = 0, formWidgetInfos = listOf(widget)))
        accessibilityManager.loadFormWidgetInfos()

        // Simulate page 0 eviction after formWidgetInfos were loaded.
        pageManager.pages.remove(0)

        val provider = requireNotNull(accessibilityManager.getAccessibilityNodeProvider(pdfView))
        val node = provider.createAccessibilityNodeInfo(FORM_WIDGET_VIRTUAL_VIEW_ID_OFFSET)

        assertFallbackNode(node)
    }

    @Test
    fun createAccessibilityNodeInfo_missingFormWidgetEntry_doesNotCrashAndSetsFallbackBounds() {
        val widget =
            FormWidgetInfo.createCheckbox(
                widgetIndex = 0,
                widgetRect = Rect(10, 10, 40, 40),
                textValue = "false",
                accessibilityLabel = "Agree",
                isReadOnly = false,
            )
        pageManager.pages.put(0, createPage(pageNum = 0, formWidgetInfos = listOf(widget)))
        accessibilityManager.loadFormWidgetInfos()

        // Replace page 0 with a page that has no form widgets for that index.
        pageManager.pages.put(0, createPage(pageNum = 0, formWidgetInfos = emptyList()))

        val provider = requireNotNull(accessibilityManager.getAccessibilityNodeProvider(pdfView))
        val node = provider.createAccessibilityNodeInfo(FORM_WIDGET_VIRTUAL_VIEW_ID_OFFSET)

        assertFallbackNode(node)
    }

    @Test
    fun evictedPageFormWidget_getVirtualViewAtAndPerformAction_doNotCrash() {
        val widget =
            FormWidgetInfo.createCheckbox(
                widgetIndex = 0,
                widgetRect = Rect(10, 10, 40, 40),
                textValue = "false",
                accessibilityLabel = "Agree",
                isReadOnly = false,
            )
        pageManager.pages.put(0, createPage(pageNum = 0, formWidgetInfos = listOf(widget)))
        accessibilityManager.loadFormWidgetInfos()

        // Simulate page 0 eviction while formWidgetInfos still holds a mapping to page 0.
        pageManager.pages.remove(0)

        val virtualViewId = accessibilityManager.getVirtualViewAt(25f, 25f)
        assertThat(virtualViewId).isEqualTo(0)

        val handled =
            accessibilityManager.onPerformActionForVirtualView(
                FORM_WIDGET_VIRTUAL_VIEW_ID_OFFSET,
                AccessibilityNodeInfo.ACTION_CLICK,
                null,
            )
        assertThat(handled).isFalse()
    }

    @Test
    fun createAccessibilityNodeInfo_validPageAndFormWidget_populatesBoundsAndDescription() {
        val widget =
            FormWidgetInfo.createCheckbox(
                widgetIndex = 0,
                widgetRect = Rect(10, 10, 40, 40),
                textValue = "false",
                accessibilityLabel = "Agree",
                isReadOnly = false,
            )
        pageManager.pages.put(0, createPage(pageNum = 0, formWidgetInfos = listOf(widget)))
        accessibilityManager.loadFormWidgetInfos()

        val provider = requireNotNull(accessibilityManager.getAccessibilityNodeProvider(pdfView))

        val pageNode = requireNotNull(provider.createAccessibilityNodeInfo(0))
        val pageScreenBounds = Rect()
        pageNode.getBoundsInScreen(pageScreenBounds)
        assertThat(pageNode.contentDescription.toString()).isNotEmpty()
        assertThat(pageScreenBounds.isEmpty).isFalse()
        assertThat(pageNode.isFocusable).isTrue()

        val widgetNode =
            requireNotNull(provider.createAccessibilityNodeInfo(FORM_WIDGET_VIRTUAL_VIEW_ID_OFFSET))
        val widgetScreenBounds = Rect()
        widgetNode.getBoundsInScreen(widgetScreenBounds)
        assertThat(widgetNode.contentDescription.toString()).contains("Agree")
        assertThat(widgetScreenBounds.isEmpty).isFalse()
        assertThat(widgetNode.isFocusable).isTrue()
    }

    private fun createPage(pageNum: Int, formWidgetInfos: List<FormWidgetInfo>): Page {
        return Page(
            pageNum = pageNum,
            pageSize = Point(100, 200),
            pdfDocument = pdfDocument,
            backgroundScope = testScope,
            maxBitmapSizePx = Point(1000, 1000),
            onBitmapReady = {},
            onFormWidgetReady = {},
            onPageTextReady = {},
            errorFlow = errorFlow,
            isAccessibilityEnabled = true,
            formWidgetInfos = formWidgetInfos,
            pdfFormFillingConfig = PdfFormFillingConfig({ true }, 0),
            onBitmapCleared = {},
        )
    }

    private fun assertFallbackNode(node: AccessibilityNodeInfoCompat?) {
        val nonNullNode = requireNotNull(node)
        assertThat(nonNullNode.contentDescription).isEqualTo("")
        assertThat(nonNullNode.isFocusable).isFalse()
        assertThat(nonNullNode.isVisibleToUser).isFalse()
        val screenBounds = Rect()
        nonNullNode.getBoundsInScreen(screenBounds)
        assertThat(screenBounds.isEmpty).isTrue()
    }
}
