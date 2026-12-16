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

package androidx.pdf.viewer.document

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Point
import android.graphics.PointF
import android.graphics.Rect
import android.net.Uri
import android.util.Size
import android.util.SparseArray
import androidx.pdf.PdfDocument
import androidx.pdf.PdfFeature
import androidx.pdf.RenderParams
import androidx.pdf.annotation.content.KeyedPdfAnnotation
import androidx.pdf.annotation.content.KeyedPdfObject
import androidx.pdf.content.PageMatchBounds
import androidx.pdf.content.SelectionBoundary
import androidx.pdf.models.FormWidgetInfo
import java.util.concurrent.Executor

internal class FakePdfDocument(
    private val pages: List<Point> = listOf(Point(600, 800)),
    private val bitmapFailure: (() -> Exception)? = null,
) : PdfDocument {
    override val pageCount: Int = pages.size
    override val uri: Uri = Uri.parse("content://test.app/document.pdf")
    override val linearizationStatus: Int = PdfDocument.LINEARIZATION_STATUS_UNKNOWN
    override val formType: Int = PdfDocument.PDF_FORM_TYPE_NONE
    override val renderParams: RenderParams = RenderParams(RenderParams.RENDER_MODE_FOR_DISPLAY)

    /** Every page index a bitmap was requested for, in request order. */
    val requestedPages: MutableList<Int> = mutableListOf()

    /** Number of [PdfDocument.BitmapSource]s that were closed; should match [requestedPages]. */
    var closedBitmapSources: Int = 0
        private set

    override fun getPageBitmapSource(pageNumber: Int): PdfDocument.BitmapSource =
        FakeBitmapSource(pageNumber)

    override suspend fun getPageInfo(pageNumber: Int): PdfDocument.PageInfo {
        val size = pages[pageNumber]
        return PdfDocument.PageInfo(pageNumber, size.y, size.x)
    }

    override suspend fun getPageInfo(pageNumber: Int, pageInfoFlags: Long) = getPageInfo(pageNumber)

    override suspend fun getPageInfos(pageRange: IntRange) = pageRange.map { getPageInfo(it) }

    override suspend fun getPageInfos(pageRange: IntRange, pageInfoFlags: Long) =
        getPageInfos(pageRange)

    override suspend fun getPageContent(pageNumber: Int) = null

    override suspend fun getPageLinks(pageNumber: Int) =
        PdfDocument.PdfPageLinks(emptyList(), emptyList())

    override suspend fun getAnnotationsForPage(pageNum: Int) = emptyList<KeyedPdfAnnotation>()

    override suspend fun getPageObjects(pageNum: Int, types: Long) = emptyList<KeyedPdfObject>()

    override suspend fun searchDocument(query: String, pageRange: IntRange) =
        SparseArray<List<PageMatchBounds>>()

    override suspend fun getSelectionBounds(pageNumber: Int, start: PointF, stop: PointF) = null

    override suspend fun getSelectionBounds(
        pageNumber: Int,
        start: SelectionBoundary,
        stop: SelectionBoundary,
    ) = null

    override suspend fun getSelectAllSelectionBounds(pageNumber: Int) = null

    override suspend fun getFormWidgetInfos(pageNum: Int, types: Long) = emptyList<FormWidgetInfo>()

    override suspend fun getTopPageObjectAtPosition(pageNum: Int, point: PointF) = null

    override fun isFeatureSupported(feature: PdfFeature) = false

    override fun addOnPdfContentInvalidatedListener(
        executor: Executor,
        listener: PdfDocument.OnPdfContentInvalidatedListener,
    ) {}

    override fun removeOnPdfContentInvalidatedListener(
        listener: PdfDocument.OnPdfContentInvalidatedListener
    ) {}

    override fun close() {}

    private inner class FakeBitmapSource(override val pageNumber: Int) : PdfDocument.BitmapSource {
        override suspend fun getBitmap(scaledPageSizePx: Size, tileRegion: Rect?): Bitmap {
            requestedPages.add(pageNumber)
            bitmapFailure?.let { throw it() }
            val size = tileRegion?.let { Size(it.width(), it.height()) } ?: scaledPageSizePx
            return Bitmap.createBitmap(size.width, size.height, Bitmap.Config.ARGB_8888).apply {
                eraseColor(Color.LTGRAY)
            }
        }

        override fun close() {
            closedBitmapSources++
        }
    }
}
