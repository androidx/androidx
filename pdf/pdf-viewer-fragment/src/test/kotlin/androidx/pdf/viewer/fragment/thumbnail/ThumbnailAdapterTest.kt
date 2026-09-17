/*
 * Copyright 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package androidx.pdf.viewer.fragment.thumbnail

import android.content.Context
import android.graphics.Point
import android.graphics.drawable.BitmapDrawable
import android.os.DeadObjectException
import android.os.RemoteException
import android.util.Size
import android.view.ContextThemeWrapper
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.pdf.viewer.document.FakePdfDocument
import androidx.pdf.viewer.fragment.R
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Config.TARGET_SDK])
class ThumbnailAdapterTest {

    private val thumbnailSize = Size(100, 150)
    private lateinit var context: Context
    private var clickedPageIndex: Int = NO_CLICK

    @Before
    fun setUp() {
        context =
            ContextThemeWrapper(
                ApplicationProvider.getApplicationContext(),
                com.google.android.material.R.style.Theme_Material3_DayNight_NoActionBar,
            )
        clickedPageIndex = NO_CLICK
    }

    private fun createAdapter(
        scope: TestScope,
        dispatcher: CoroutineDispatcher,
    ): ThumbnailAdapter =
        ThumbnailAdapter(thumbnailSize, scope, dispatcher) { pageIndex ->
            clickedPageIndex = pageIndex
        }

    private fun ThumbnailAdapter.createViewHolder(): ThumbnailAdapter.ThumbnailViewHolder =
        onCreateViewHolder(LinearLayout(context), 0)

    @Test
    fun getItemCount_returnsPageCount() = runTest {
        val adapter = createAdapter(this, UnconfinedTestDispatcher(testScheduler))
        adapter.pdfDocument = FakePdfDocument(pages = List(5) { Point(600, 800) })

        assertThat(adapter.itemCount).isEqualTo(5)
    }

    @Test
    fun getItemCount_nullDocument_returnsZero() = runTest {
        val adapter = createAdapter(this, UnconfinedTestDispatcher(testScheduler))

        assertThat(adapter.itemCount).isEqualTo(0)
    }

    @Test
    fun setPdfDocument_sameInstance_keepsSelection() = runTest {
        val adapter = createAdapter(this, UnconfinedTestDispatcher(testScheduler))
        val document = FakePdfDocument(pages = List(5) { Point(600, 800) })
        adapter.pdfDocument = document
        adapter.updateSelectedPage(3)

        // Setting the identical document again must not reset the user's position.
        adapter.pdfDocument = document

        assertThat(adapter.selectedPageIndex).isEqualTo(3)
    }

    @Test
    fun setPdfDocument_newInstance_resetsSelection() = runTest {
        val adapter = createAdapter(this, UnconfinedTestDispatcher(testScheduler))
        adapter.pdfDocument = FakePdfDocument(pages = List(5) { Point(600, 800) })
        adapter.updateSelectedPage(3)

        adapter.pdfDocument = FakePdfDocument(pages = List(5) { Point(600, 800) })

        assertThat(adapter.selectedPageIndex).isEqualTo(0)
    }

    @Test
    fun updateSelectedPage_outOfBounds_isIgnored() = runTest {
        val adapter = createAdapter(this, UnconfinedTestDispatcher(testScheduler))
        adapter.pdfDocument = FakePdfDocument(pages = List(5) { Point(600, 800) })
        adapter.updateSelectedPage(4)

        // out of range selection
        adapter.updateSelectedPage(99)
        adapter.updateSelectedPage(-1)

        assertThat(adapter.selectedPageIndex).isEqualTo(4)
    }

    @Test
    fun onBindViewHolder_setsPageLabelAndContentDescription() = runTest {
        val adapter = createAdapter(this, UnconfinedTestDispatcher(testScheduler))
        adapter.pdfDocument = FakePdfDocument(pages = List(5) { Point(600, 800) })
        val viewHolder = adapter.createViewHolder()

        adapter.onBindViewHolder(viewHolder, 0)

        val pageNumberView = viewHolder.itemView.findViewById<TextView>(R.id.thumbnail_page_number)
        val container = viewHolder.itemView.findViewById<View>(R.id.thumbnail_container)
        assertThat(pageNumberView.text.toString()).isEqualTo("1")
        assertThat(container.contentDescription.toString()).isEqualTo("Page 1")
    }

    @Test
    fun onThumbnailClicked_invokesCallbackAndSelectsPage() = runTest {
        val adapter = createAdapter(this, UnconfinedTestDispatcher(testScheduler))
        adapter.pdfDocument = FakePdfDocument(pages = List(5) { Point(600, 800) })
        val viewHolder = adapter.createViewHolder()
        adapter.onBindViewHolder(viewHolder, 2)

        viewHolder.itemView.findViewById<View>(R.id.thumbnail_container).performClick()

        assertThat(clickedPageIndex).isEqualTo(2)
        assertThat(adapter.selectedPageIndex).isEqualTo(2)
    }

    @Test
    fun onThumbnailClicked_afterRecycle_doesNotNavigate() = runTest {
        val adapter = createAdapter(this, UnconfinedTestDispatcher(testScheduler))
        adapter.pdfDocument = FakePdfDocument(pages = List(5) { Point(600, 800) })
        val viewHolder = adapter.createViewHolder()
        adapter.onBindViewHolder(viewHolder, 2)
        adapter.onViewRecycled(viewHolder)

        viewHolder.itemView.findViewById<View>(R.id.thumbnail_container).performClick()

        assertThat(clickedPageIndex).isEqualTo(NO_CLICK)
    }

    @Test
    fun selectionState_reflectsSelectedPage() = runTest {
        val adapter = createAdapter(this, UnconfinedTestDispatcher(testScheduler))
        adapter.pdfDocument = FakePdfDocument(pages = List(5) { Point(600, 800) })

        val holderPage0 = adapter.createViewHolder()
        adapter.onBindViewHolder(holderPage0, 0)
        val holderPage1 = adapter.createViewHolder()
        adapter.onBindViewHolder(holderPage1, 1)

        val border0 = holderPage0.itemView.findViewById<View>(R.id.thumbnail_image_border)
        val border1 = holderPage1.itemView.findViewById<View>(R.id.thumbnail_image_border)
        val container0 = holderPage0.itemView.findViewById<View>(R.id.thumbnail_container)
        val container1 = holderPage1.itemView.findViewById<View>(R.id.thumbnail_container)

        assertThat(border0.visibility).isEqualTo(View.VISIBLE)
        assertThat(border1.visibility).isEqualTo(View.GONE)
        // The border is invisible to TalkBack, so selection is mirrored onto the item itself.
        assertThat(container0.isSelected).isTrue()
        assertThat(container1.isSelected).isFalse()

        adapter.updateSelectedPage(1)
        adapter.onBindViewHolder(holderPage0, 0)
        adapter.onBindViewHolder(holderPage1, 1)

        assertThat(border0.visibility).isEqualTo(View.GONE)
        assertThat(border1.visibility).isEqualTo(View.VISIBLE)
        assertThat(container0.isSelected).isFalse()
        assertThat(container1.isSelected).isTrue()
    }

    @Test
    fun loadThumbnailBitmap_setsBitmapAndClosesSource() = runTest {
        val document = FakePdfDocument(pages = List(5) { Point(600, 800) })
        val adapter = createAdapter(this, UnconfinedTestDispatcher(testScheduler))
        adapter.pdfDocument = document
        val viewHolder = adapter.createViewHolder()

        adapter.onBindViewHolder(viewHolder, 0)
        advanceUntilIdle()

        val imageView = viewHolder.itemView.findViewById<ImageView>(R.id.thumbnail_image)
        assertThat(imageView.drawable).isNotNull()
        // The BitmapSource holds a handle in the PDF sandbox; it must always be closed.
        assertThat(document.closedBitmapSources).isEqualTo(1)
    }

    @Test
    fun loadThumbnailBitmap_renderFailure_leavesItemBlankWithoutCrashing() = runTest {
        val document =
            FakePdfDocument(
                pages = List(5) { Point(600, 800) },
                bitmapFailure = { IllegalStateException("render failed") },
            )
        val adapter = createAdapter(this, UnconfinedTestDispatcher(testScheduler))
        adapter.pdfDocument = document
        val viewHolder = adapter.createViewHolder()

        adapter.onBindViewHolder(viewHolder, 0)
        advanceUntilIdle()

        // Thumbnail is set to null but doesn't crash.
        val imageView = viewHolder.itemView.findViewById<ImageView>(R.id.thumbnail_image)
        assertThat(imageView.drawable).isNull()

        assertThat(document.closedBitmapSources).isEqualTo(1)
    }

    @Test
    fun loadThumbnailBitmap_deadObjectException_leavesItemBlankWithoutCrashing() = runTest {
        val document =
            FakePdfDocument(
                pages = List(5) { Point(600, 800) },
                bitmapFailure = { DeadObjectException() },
            )
        val adapter = createAdapter(this, UnconfinedTestDispatcher(testScheduler))
        adapter.pdfDocument = document
        val viewHolder = adapter.createViewHolder()

        adapter.onBindViewHolder(viewHolder, 0)
        advanceUntilIdle()

        val imageView = viewHolder.itemView.findViewById<ImageView>(R.id.thumbnail_image)
        assertThat(imageView.drawable).isNull()
        assertThat(document.closedBitmapSources).isEqualTo(1)
    }

    @Test
    fun loadThumbnailBitmap_unhandledRemoteException_isNotSwallowed() = runTest {
        var uncaught: Throwable? = null
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val scope =
            CoroutineScope(
                SupervisorJob() + dispatcher + CoroutineExceptionHandler { _, t -> uncaught = t }
            )
        val document =
            FakePdfDocument(
                pages = List(5) { Point(600, 800) },
                bitmapFailure = { RemoteException("unexpected") },
            )
        val adapter = ThumbnailAdapter(thumbnailSize, scope, dispatcher) {}
        adapter.pdfDocument = document
        val viewHolder = adapter.createViewHolder()

        adapter.onBindViewHolder(viewHolder, 0)
        advanceUntilIdle()

        assertThat(uncaught).isInstanceOf(RemoteException::class.java)
        assertThat(document.closedBitmapSources).isEqualTo(1)
    }

    @Test
    fun rebindBeforeRenderStarts_cancelsTheStaleRender() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val document = FakePdfDocument(pages = List(50) { Point(600, 800) })
        val adapter = createAdapter(this, dispatcher)
        adapter.pdfDocument = document
        val viewHolder = adapter.createViewHolder()

        adapter.onBindViewHolder(viewHolder, 0)
        adapter.onBindViewHolder(viewHolder, 42)
        advanceUntilIdle()

        // Page 0's render was cancelled before it ever reached the document.
        assertThat(document.requestedPages).containsExactly(42)
    }

    @Test
    fun onViewRecycled_cancelsRenderAndClearsBitmap() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val document = FakePdfDocument(pages = List(5) { Point(600, 800) })
        val adapter = createAdapter(this, dispatcher)
        adapter.pdfDocument = document
        val viewHolder = adapter.createViewHolder()

        adapter.onBindViewHolder(viewHolder, 0)
        adapter.onViewRecycled(viewHolder)
        advanceUntilIdle()

        val imageView = viewHolder.itemView.findViewById<ImageView>(R.id.thumbnail_image)
        assertThat(imageView.drawable).isNull()
        assertThat(document.requestedPages).isEmpty()
    }

    @Test
    fun updateSelectedPage_updatesBorderWithoutRerenderingBitmap() = runTest {
        val document = FakePdfDocument(pages = List(5) { Point(600, 800) })
        val adapter = createAdapter(this, UnconfinedTestDispatcher(testScheduler))
        adapter.pdfDocument = document
        val page0Holder = adapter.createViewHolder()
        adapter.onBindViewHolder(page0Holder, 0)
        advanceUntilIdle()

        val payloadsByPage = mutableMapOf<Int, Any?>()
        adapter.registerAdapterDataObserver(
            object : RecyclerView.AdapterDataObserver() {
                override fun onItemRangeChanged(positionStart: Int, itemCount: Int, payload: Any?) {
                    payloadsByPage[positionStart] = payload
                }
            }
        )

        adapter.updateSelectedPage(1)

        assertThat(payloadsByPage.keys).containsExactly(0, 1)
        val page0Payload = payloadsByPage[0]
        assertThat(page0Payload).isNotNull()

        adapter.onBindViewHolder(page0Holder, 0, mutableListOf(page0Payload!!))
        advanceUntilIdle()

        val border = page0Holder.itemView.findViewById<View>(R.id.thumbnail_image_border)
        val imageView = page0Holder.itemView.findViewById<ImageView>(R.id.thumbnail_image)
        assertThat(border.visibility).isEqualTo(View.GONE)
        assertThat(imageView.drawable).isNotNull()
        assertThat(document.requestedPages).containsExactly(0)
    }

    @Test
    fun loadThumbnailBitmap_preservesPageAspectRatio() = runTest {
        val document = FakePdfDocument(pages = listOf(Point(800, 400)))
        val adapter = createAdapter(this, UnconfinedTestDispatcher(testScheduler))
        adapter.pdfDocument = document
        val holder = adapter.createViewHolder()

        adapter.onBindViewHolder(holder, 0)
        advanceUntilIdle()

        val imageView = holder.itemView.findViewById<ImageView>(R.id.thumbnail_image)
        val bitmap = (imageView.drawable as BitmapDrawable).bitmap
        assertThat(bitmap.width).isEqualTo(100)
        assertThat(bitmap.height).isEqualTo(50)
    }

    @Test
    fun loadThumbnailBitmap_documentReplacedDuringRender_dropsStaleBitmap() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val firstDoc = FakePdfDocument(pages = List(5) { Point(600, 800) })
        val secondDoc = FakePdfDocument(pages = List(5) { Point(600, 800) })
        val adapter = createAdapter(this, dispatcher)
        adapter.pdfDocument = firstDoc
        val holder = adapter.createViewHolder()

        adapter.onBindViewHolder(holder, 0)
        adapter.pdfDocument = secondDoc
        advanceUntilIdle()

        val imageView = holder.itemView.findViewById<ImageView>(R.id.thumbnail_image)
        assertThat(imageView.drawable).isNull()
    }

    private companion object {
        const val NO_CLICK = -1
    }
}
