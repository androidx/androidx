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

package androidx.pdf.view

import android.graphics.Bitmap
import android.graphics.Point
import android.graphics.RectF
import android.view.ViewGroup
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.pdf.ExperimentalPdfApi
import androidx.pdf.R
import androidx.pdf.annotation.content.ImagePdfObject
import androidx.pdf.annotation.content.KeyedPdfObject
import androidx.pdf.content.PdfPageTextContent
import androidx.pdf.ocr.FakeOcrProvider
import androidx.pdf.ocr.FakeOcrResult
import androidx.pdf.ocr.OcrText
import androidx.pdf.view.PdfViewAccessibilityManager.Companion.FORM_WIDGET_VIRTUAL_VIEW_ID_OFFSET
import androidx.pdf.view.fastscroll.getDimensions
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@LargeTest
class PdfViewAccessibilityManagerTest {
    private lateinit var pdfView: PdfView
    private lateinit var activityScenario: ActivityScenario<PdfViewTestActivity>

    private val pdfDocument = FakePdfDocument.newInstance()

    @Before
    fun setupPdfView() {
        // Setup the test activity to host the PdfView
        PdfViewTestActivity.onCreateCallback = { activity ->
            with(activity) {
                container.addView(
                    PdfView(activity).apply {
                        isFormFillingEnabled = true
                        this.pdfDocument = pdfDocument
                        id = PDF_VIEW_ID
                    },
                    ViewGroup.LayoutParams(100, 1000),
                )
            }
        }

        activityScenario =
            ActivityScenario.launch(PdfViewTestActivity::class.java).onActivity { activity ->
                pdfView = activity.findViewById<PdfView>(PDF_VIEW_ID)
                requireNotNull(pdfView) { "PdfView must not be null." }
                pdfView.isAccessibilityEnabled = true
                pdfView.pdfDocument = pdfDocument
                pdfView.fastScrollVisibility = PdfView.FastScrollVisibility.ALWAYS_HIDE
            }
    }

    @After
    fun closeActivityScenario() {
        activityScenario.close()

        // Reset the fast scroller visibility
        pdfView.fastScrollVisibility = PdfView.FastScrollVisibility.ALWAYS_SHOW
        pdfView.lastFastScrollerVisibility = false
    }

    @OptIn(ExperimentalPdfApi::class)
    @Test
    fun onPopulateNodeForVirtualView_withOcrText_combinesText() = runTest {
        val ocrTextString = "OCR detected text"
        val fakeOcrResult = FakeOcrResult(words = listOf(OcrText(ocrTextString, emptyList())))
        val fakeOcrProvider = FakeOcrProvider(fakeResult = fakeOcrResult)

        val imageBounds = RectF(0f, 0f, 100f, 100f)
        val imageObject =
            ImagePdfObject(Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888), imageBounds)
        val keyedObject = KeyedPdfObject("image1", imageObject)

        val docWithImage =
            FakePdfDocument(
                pages = listOf(Point(100, 200)),
                textContents =
                    listOf(PdfPageTextContent(listOf(RectF(0f, 0f, 100f, 10f)), "Native text")),
                pageObjectsPerPage = mapOf(0 to listOf(keyedObject)),
            )

        activityScenario.onActivity {
            pdfView.pdfDocument = docWithImage
            pdfView.setOcrProvider(fakeOcrProvider)
        }

        docWithImage.waitForLayout(untilPage = 0)

        val pdfViewAccessibilityManager =
            requireNotNull(pdfView.pdfViewAccessibilityManager) {
                "PdfViewAccessibilityManager must not be null."
            }

        val node = AccessibilityNodeInfoCompat.obtain()
        activityScenario.onActivity {
            pdfViewAccessibilityManager.onPopulateNodeForVirtualView(0, node)
        }

        val description = node.contentDescription.toString()
        assertThat(description).contains("Native text")
        assertThat(description).contains(ocrTextString)
        // Verify native text comes before OCR text
        assertThat(description.indexOf("Native text"))
            .isLessThan(description.indexOf(ocrTextString))
    }

    @Test
    fun getVirtualViewAt_returnsCorrectPageLinkAndFormWidgets() = runTest {
        val pdfViewAccessibilityManager =
            requireNotNull(pdfView.pdfViewAccessibilityManager) {
                "PdfViewAccessibilityManager must not be null."
            }

        // Wait until layout completes for the required pages
        pdfDocument.waitForLayout(untilPage = 2)

        // Test cases with content coordinates and expected page indices
        val testCases =
            listOf(
                Triple(25f, 25f, 0), // Maps to page 0
                Triple(25f, 250f, 1), // Maps to page 1
                Triple(0f, 0f, 0), // Maps to the very start of the first page
                Triple(0f, 100f, 0), // Edge of the first page
                Triple(110f, 25f, -1), // Outside valid page bounds
                Triple(-10f, -10f, -1), // Outside viewport
                Triple(50f, 40f, 10), // Goto Link
                Triple(50f, 70f, 11), // External Link
                Triple(75f, 550f, FORM_WIDGET_VIRTUAL_VIEW_ID_OFFSET),
                Triple(75f, 475f, FORM_WIDGET_VIRTUAL_VIEW_ID_OFFSET + 1),
            )

        testCases.forEach { (x, y, expectedVirtualViewId) ->
            val adjustedX = PdfView.toViewCoord(x, pdfView.zoom, pdfView.scrollX)
            val adjustedY = PdfView.toViewCoord(y, pdfView.zoom, pdfView.scrollY)

            assertThat(pdfViewAccessibilityManager.getVirtualViewAt(adjustedX, adjustedY))
                .isEqualTo(expectedVirtualViewId)
        }
    }

    @SdkSuppress(maxSdkVersion = 35)
    @Test
    fun getVisibleVirtualViews_returnsCorrectPagesLinksAndFormWidgets() = runTest {
        val pdfViewAccessibilityManager =
            requireNotNull(pdfView.pdfViewAccessibilityManager) {
                "PdfViewAccessibilityManager must not be null."
            }

        // Wait until layout completes for the required pages
        pdfDocument.waitForLayout(untilPage = 4)
        Espresso.onView(withId(PDF_VIEW_ID))
            .checkPagesAreVisible(firstVisiblePage = 0, visiblePages = 5)

        // Enabling Fast Scroller Visibility
        pdfView.fastScrollVisibility = PdfView.FastScrollVisibility.ALWAYS_SHOW
        pdfView.lastFastScrollerVisibility = true

        val visiblePagesAndLinks = mutableListOf<Int>()
        pdfViewAccessibilityManager.getVisibleVirtualViews(visiblePagesAndLinks)
        assertThat(visiblePagesAndLinks)
            .isEqualTo(
                listOf(
                    0,
                    1,
                    2,
                    3,
                    4,
                    10,
                    11,
                    FORM_WIDGET_VIRTUAL_VIEW_ID_OFFSET,
                    FORM_WIDGET_VIRTUAL_VIEW_ID_OFFSET + 1,
                    1000002,
                    1000003,
                )
            )
    }

    @Test
    fun onPopulateNodeForVirtualView_setsCorrectContentDescriptionAndFocusability() = runTest {
        val pdfViewAccessibilityManager =
            requireNotNull(pdfView.pdfViewAccessibilityManager) {
                "PdfViewAccessibilityManager must not be null."
            }

        // Wait until layout completes for the required pages
        pdfDocument.waitForLayout(untilPage = 4)
        Espresso.onView(withId(PDF_VIEW_ID))
            .checkPagesAreVisible(firstVisiblePage = 0, visiblePages = 5)

        val testCases =
            listOf(
                1 to "Page 2: Sample text for page 2",
                10 to "Go to page 5",
                11 to "Link: www.example.com",
                FORM_WIDGET_VIRTUAL_VIEW_ID_OFFSET to
                    "Form widget Type: Radio button. Title: Radio. Current value: false. Click will toggle value.",
                FORM_WIDGET_VIRTUAL_VIEW_ID_OFFSET + 1 to
                    "Form widget Type: Multi-select List box. Title: ListBox. Value: Banana. Widget is read only and cannot be changed.",
            )
        testCases.forEach { (virtualViewId, expectedDescription) ->
            val node = AccessibilityNodeInfoCompat.obtain()
            pdfViewAccessibilityManager.onPopulateNodeForVirtualView(virtualViewId, node)

            assertThat(node.contentDescription).isEqualTo(expectedDescription)
            assertThat(node.isFocusable).isTrue()
        }
    }

    @Test
    fun onPopulateNodeForVirtualView_setsCorrectBounds() = runTest {
        val pdfViewAccessibilityManager =
            requireNotNull(pdfView.pdfViewAccessibilityManager) {
                "PdfViewAccessibilityManager must not be null."
            }

        val pageSpacing = pdfView.context.getDimensions(R.dimen.pdf_vertical_page_spacing)

        // Wait until layout completes for the required pages
        pdfDocument.waitForLayout(untilPage = 5)

        // Hide the fast scroller to prevent it from overlapping with the bounds of other views.
        pdfView.fastScrollVisibility = PdfView.FastScrollVisibility.ALWAYS_HIDE

        val testCases =
            listOf(
                0 to RectF(0f, 0f, 100f, 200f),
                10 to RectF(25f, 30f, 75f, 50f),
                11 to RectF(25f, 60f, 75f, 80f),
                FORM_WIDGET_VIRTUAL_VIEW_ID_OFFSET to RectF(50f, 500f, 100f, 600f),
                FORM_WIDGET_VIRTUAL_VIEW_ID_OFFSET + 1 to
                    RectF(
                        50f,
                        400f + (pdfDocument.pages[0]?.y ?: 0) + pageSpacing,
                        100f,
                        550f + (pdfDocument.pages[0]?.y ?: 0) + pageSpacing,
                    ),
            )

        testCases.forEach { (virtualViewId, boundsInParent) ->
            val node = AccessibilityNodeInfoCompat.obtain()
            val expectedBounds =
                pdfViewAccessibilityManager.scalePageBounds(boundsInParent, pdfView.zoom)

            pdfViewAccessibilityManager.onPopulateNodeForVirtualView(virtualViewId, node)

            val actualRect = android.graphics.Rect()
            node.getBoundsInScreen(actualRect)

            val expectedNode = AccessibilityNodeInfoCompat.obtain()
            pdfViewAccessibilityManager.setBoundsInScreenFromBoundsInParent(
                expectedNode,
                expectedBounds,
            )

            val expectedRect = android.graphics.Rect()
            expectedNode.getBoundsInScreen(expectedRect)

            assertThat(actualRect).isEqualTo(expectedRect)
        }
    }

    @Test
    fun onPageTextReady_updatesAccessibilityNode() = runTest {
        val pdfViewAccessibilityManager =
            requireNotNull(pdfView.pdfViewAccessibilityManager) {
                "PdfViewAccessibilityManager must not be null."
            }

        // Wait until layout completes for the required pages
        pdfDocument.waitForLayout(untilPage = 1)

        val node = AccessibilityNodeInfoCompat.obtain()
        var virtualViewId = 0 // Page 1

        InstrumentationRegistry.getInstrumentation().waitForIdleSync()

        // Verify content description is set as expected for Page 1
        pdfViewAccessibilityManager.onPopulateNodeForVirtualView(virtualViewId, node)
        assertThat(node.contentDescription).isEqualTo("Page 1: Sample text for page 1")

        // Verify default content description for non-visible page
        virtualViewId = 7 // Page 8
        pdfViewAccessibilityManager.onPopulateNodeForVirtualView(virtualViewId, node)
        assertThat(node.contentDescription).isEqualTo("Page 8") // Default value
    }

    @Test
    fun onPopulateNodeForVirtualView_fastScrollerThumb() = runTest {
        val pdfViewAccessibilityManager =
            requireNotNull(pdfView.pdfViewAccessibilityManager) {
                "PdfViewAccessibilityManager must not be null."
            }

        // Wait until layout completes for the required pages
        pdfDocument.waitForLayout(untilPage = 0)

        // Enabling Fast Scroller Visibility
        pdfView.fastScrollVisibility = PdfView.FastScrollVisibility.ALWAYS_SHOW
        pdfView.lastFastScrollerVisibility = true

        val node = AccessibilityNodeInfoCompat.obtain()
        val thumbVirtualId = PdfViewAccessibilityManager.FAST_SCROLLER_OFFSET + 1
        pdfViewAccessibilityManager.onPopulateNodeForVirtualView(thumbVirtualId, node)
        assertThat(node.contentDescription).isEqualTo("Scroll bar")
        assertThat(node.isFocusable).isTrue()
    }

    @Test
    fun onPopulateNodeForVirtualView_fastScrollerPageIndicator() = runTest {
        val pdfViewAccessibilityManager =
            requireNotNull(pdfView.pdfViewAccessibilityManager) {
                "PdfViewAccessibilityManager must not be null."
            }

        // Wait until layout completes for the required pages
        pdfDocument.waitForLayout(untilPage = 0)

        // Enabling Fast Scroller Visibility
        pdfView.fastScrollVisibility = PdfView.FastScrollVisibility.ALWAYS_SHOW
        pdfView.lastFastScrollerVisibility = true

        val node = AccessibilityNodeInfoCompat.obtain()
        val pageIndicatorVirtualId = PdfViewAccessibilityManager.FAST_SCROLLER_OFFSET + 2
        pdfViewAccessibilityManager.onPopulateNodeForVirtualView(pageIndicatorVirtualId, node)
        assertThat(node.isFocusable).isTrue()
    }

    @Test
    fun getVisibleVirtualViews_fastScrollerElements() = runTest {
        val pdfViewAccessibilityManager =
            requireNotNull(pdfView.pdfViewAccessibilityManager) {
                "PdfViewAccessibilityManager must not be null."
            }

        // Wait until layout completes for the required pages
        pdfDocument.waitForLayout(untilPage = 4)
        Espresso.onView(withId(PDF_VIEW_ID))
            .checkPagesAreVisible(firstVisiblePage = 0, visiblePages = 5)

        // Enabling Fast Scroller Visibility
        pdfView.fastScrollVisibility = PdfView.FastScrollVisibility.ALWAYS_SHOW
        pdfView.lastFastScrollerVisibility = true

        val visibleViews = mutableListOf<Int>()
        pdfViewAccessibilityManager.getVisibleVirtualViews(visibleViews)

        assertThat(visibleViews).contains(PdfViewAccessibilityManager.FAST_SCROLLER_OFFSET + 1)
        assertThat(visibleViews).contains(PdfViewAccessibilityManager.FAST_SCROLLER_OFFSET + 2)
    }

    @Test
    fun onPerformActionForVirtualView_clickGotoLink_triggersScroll() = runTest {
        val pdfViewAccessibilityManager =
            requireNotNull(pdfView.pdfViewAccessibilityManager) {
                "PdfViewAccessibilityManager must not be null."
            }

        pdfDocument.waitForLayout(untilPage = 4)

        // (50f, 40f) corresponds to a GoTo link in the FakePdfDocument setup
        val adjustedX = PdfView.toViewCoord(50f, pdfView.zoom, pdfView.scrollX)
        val adjustedY = PdfView.toViewCoord(40f, pdfView.zoom, pdfView.scrollY)

        val virtualViewId = pdfViewAccessibilityManager.getVirtualViewAt(adjustedX, adjustedY)
        assertThat(virtualViewId).isEqualTo(10)

        // Use onActivity to perform the action on the Main Thread
        activityScenario.onActivity {
            val result =
                pdfViewAccessibilityManager.onPerformActionForVirtualView(
                    virtualViewId,
                    AccessibilityNodeInfoCompat.ACTION_CLICK,
                    null,
                )
            assertThat(result).isTrue()
            assert(pdfView.firstVisiblePage <= 4)
            assert(pdfView.firstVisiblePage + pdfView.visiblePagesCount >= 4)
        }
    }

    @Test
    fun onPerformActionForVirtualView_clickUrlLink_triggersOpenLink() = runTest {
        val pdfViewAccessibilityManager =
            requireNotNull(pdfView.pdfViewAccessibilityManager) {
                "PdfViewAccessibilityManager must not be null."
            }

        // Wait for layout to ensure links are populated
        pdfDocument.waitForLayout(untilPage = 4)

        // (50f, 70f) corresponds to an external URL link in the FakePdfDocument setup
        val adjustedX = PdfView.toViewCoord(50f, pdfView.zoom, pdfView.scrollX)
        val adjustedY = PdfView.toViewCoord(70f, pdfView.zoom, pdfView.scrollY)

        val virtualViewId = pdfViewAccessibilityManager.getVirtualViewAt(adjustedX, adjustedY)
        assertThat(virtualViewId).isEqualTo(11)

        // Use onActivity to perform the click action on the Main Thread
        activityScenario.onActivity {
            val result =
                pdfViewAccessibilityManager.onPerformActionForVirtualView(
                    virtualViewId,
                    AccessibilityNodeInfoCompat.ACTION_CLICK,
                    null,
                )
            assertThat(result).isTrue()
        }
    }

    @Test
    fun isAccessibilityEnabled_updatesFastScrollVisibility() {
        activityScenario.onActivity {
            pdfView.isAccessibilityEnabled = false
            assertThat(pdfView.fastScrollVisibility)
                .isEqualTo(PdfView.FastScrollVisibility.AUTO_HIDE)

            pdfView.isAccessibilityEnabled = true
            assertThat(pdfView.fastScrollVisibility)
                .isEqualTo(PdfView.FastScrollVisibility.ALWAYS_SHOW)
            assertThat(pdfView.lastFastScrollerVisibility).isTrue()
        }
    }

    @Test
    fun createAccessibilityNodeInfo_staleVirtualViewId_doesNotCrashAndSetsFallbackBounds() =
        runTest {
            val pdfViewAccessibilityManager =
                requireNotNull(pdfView.pdfViewAccessibilityManager) {
                    "PdfViewAccessibilityManager must not be null."
                }
            pdfDocument.waitForLayout(untilPage = 0)

            val provider =
                requireNotNull(pdfViewAccessibilityManager.getAccessibilityNodeProvider(pdfView))
            val node = requireNotNull(provider.createAccessibilityNodeInfo(100))

            assertThat(node.contentDescription).isEqualTo("")
            assertThat(node.isFocusable).isFalse()
            assertThat(node.isVisibleToUser).isFalse()
            val screenBounds = android.graphics.Rect()
            node.getBoundsInScreen(screenBounds)
            assertThat(screenBounds.isEmpty).isTrue()
        }
}

/** Arbitrary fixed ID for PdfView */
private const val PDF_VIEW_ID = 123456789
