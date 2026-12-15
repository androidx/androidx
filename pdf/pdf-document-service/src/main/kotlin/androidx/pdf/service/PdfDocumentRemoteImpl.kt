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

package androidx.pdf.service

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.PointF
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.pdf.component.PdfPageImageObject
import android.graphics.pdf.content.PdfPageGotoLinkContent
import android.graphics.pdf.content.PdfPageImageContent
import android.graphics.pdf.content.PdfPageLinkContent
import android.graphics.pdf.content.PdfPageTextContent
import android.graphics.pdf.models.FormEditRecord
import android.graphics.pdf.models.FormWidgetInfo
import android.graphics.pdf.models.PageMatchBounds
import android.graphics.pdf.models.selection.PageSelection
import android.graphics.pdf.models.selection.SelectionBoundary
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.ext.SdkExtensions
import androidx.annotation.RequiresExtension
import androidx.pdf.DraftEditOperation
import androidx.pdf.DraftEditResult
import androidx.pdf.PdfDocumentRemote
import androidx.pdf.PdfLoadingStatus
import androidx.pdf.RenderParams
import androidx.pdf.adapter.PdfDocumentRenderer
import androidx.pdf.adapter.PdfDocumentRendererFactory
import androidx.pdf.adapter.PdfDocumentRendererFactoryImpl
import androidx.pdf.annotation.PageAnnotationsProviderImpl
import androidx.pdf.annotation.models.ImagePdfObject
import androidx.pdf.annotation.models.PaginatedAnnotations
import androidx.pdf.annotation.models.PdfObject
import androidx.pdf.annotation.processor.PageAnnotationsPaginator
import androidx.pdf.annotation.processor.PageObjectsPaginator
import androidx.pdf.annotation.processor.PdfRendererAnnotationsProcessor
import androidx.pdf.models.Dimensions
import androidx.pdf.models.PageObjectsProviderImpl
import androidx.pdf.models.PaginatedObjects
import androidx.pdf.utils.isAnnotationsFeatureAvailable
import androidx.pdf.utils.toBitmapConfig
import androidx.pdf.utils.toPdfObject

internal class PdfDocumentRemoteImpl(
    private val adapterFactory: PdfDocumentRendererFactory = PdfDocumentRendererFactoryImpl()
) : PdfDocumentRemote.Stub() {

    private lateinit var rendererAdapter: PdfDocumentRenderer
    private lateinit var rendererAnnotationsProcessor: PdfRendererAnnotationsProcessor
    private var pageAnnotationsPaginator: PageAnnotationsPaginator? = null
    private var pageObjectsPaginator: PageObjectsPaginator? = null

    override fun openPdfDocument(pfd: ParcelFileDescriptor, password: String?): Int {
        try {
            rendererAdapter = adapterFactory.create(pfd, password)
            if (isAnnotationsFeatureAvailable()) {
                rendererAnnotationsProcessor = PdfRendererAnnotationsProcessor(rendererAdapter)
            }
            return PdfLoadingStatus.SUCCESS.ordinal
        } catch (exception: SecurityException) {
            return PdfLoadingStatus.WRONG_PASSWORD.ordinal
        } catch (exception: IllegalArgumentException) {
            return PdfLoadingStatus.PDF_ERROR.ordinal
        } catch (exception: Exception) {
            return PdfLoadingStatus.UNKNOWN.ordinal
        }
    }

    override fun numPages(): Int {
        return rendererAdapter.pageCount
    }

    override fun getPageDimensions(pageNum: Int): Dimensions? {
        return try {
            rendererAdapter.withPage(pageNum) { page -> Dimensions(page.width, page.height) }
        } catch (_: IllegalStateException) {
            // Pre-S devices throw IllegalStateException for corrupted pages via
            // PdfRenderer.openPage().
            // Catching it here prevents crashes and lets getPageInfo() fall back to DEFAULT_PAGE.
            null
        }
    }

    override fun getPageBitmap(
        pageNum: Int,
        width: Int,
        height: Int,
        renderParams: RenderParams,
    ): Bitmap {
        val output = Bitmap.createBitmap(width, height, renderParams.toBitmapConfig())
        // Create a bitmap with a white background. PdfRenderer doesn't
        // guarantee a specific background color by default.
        output.eraseColor(Color.WHITE)
        // TODO (b/464133165): Update renderPage to use renderParams
        if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
                SdkExtensions.getExtensionVersion(Build.VERSION_CODES.S) >= 13
        ) {
            val page = rendererAdapter.openPage(pageNum, useCache = true)
            if (page.width > 0 && page.height > 0) {
                page.renderPage(output, renderParams)
            }
        } else {
            // Pre-S or devices with ext-13 or lower throw IllegalStateException "Current page not
            // closed" when keeping page open in cache using rendererAdapter.openPage
            rendererAdapter.withPage(pageNum) { page ->
                if (page.width > 0 && page.height > 0) {
                    page.renderPage(output, renderParams)
                }
            }
        }
        return output
    }

    override fun getTileBitmap(
        pageNum: Int,
        tileWidth: Int,
        tileHeight: Int,
        pageWidth: Int,
        pageHeight: Int,
        offsetX: Int,
        offsetY: Int,
        renderParams: RenderParams,
    ): Bitmap {
        val output = Bitmap.createBitmap(tileWidth, tileHeight, renderParams.toBitmapConfig())
        // Create a bitmap with a white background. PdfRenderer doesn't
        // guarantee a specific background color by default.
        output.eraseColor(Color.WHITE)

        // Latency optimization: Keep pages open to avoid re-initializing native objects
        // for subsequent rendering calls within the same user-visible portion.
        // TODO (b/464133165): Update renderTile to use renderParams
        if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
                SdkExtensions.getExtensionVersion(Build.VERSION_CODES.S) >= 13
        ) {
            val page = rendererAdapter.openPage(pageNum, useCache = true)
            if (page.width > 0 && page.height > 0) {
                page.renderTile(output, offsetX, offsetY, pageWidth, pageHeight, renderParams)
            }
        } else {
            // Pre-S or devices with ext-13 or lower throw IllegalStateException "Current page not
            // closed" when keeping page open in cache using rendererAdapter.openPage
            rendererAdapter.withPage(pageNum) { page ->
                if (page.width > 0 && page.height > 0) {
                    page.renderTile(output, offsetX, offsetY, pageWidth, pageHeight, renderParams)
                }
            }
        }
        return output
    }

    override fun getPageText(pageNum: Int): List<PdfPageTextContent>? {
        return rendererAdapter.withPage(pageNum) { page -> page.getPageTextContents() }
    }

    override fun searchPageText(pageNum: Int, query: String): List<PageMatchBounds>? {
        return rendererAdapter.withPage(pageNum) { page -> page.searchPageText(query) }
    }

    override fun selectPageText(
        pageNum: Int,
        start: SelectionBoundary,
        stop: SelectionBoundary,
    ): PageSelection? {
        return rendererAdapter.withPage(pageNum) { page -> page.selectPageText(start, stop) }
    }

    override fun getPageExternalLinks(pageNum: Int): List<PdfPageLinkContent>? {
        return rendererAdapter.withPage(pageNum) { page -> page.getPageLinks() }
    }

    override fun getPageGotoLinks(pageNum: Int): List<PdfPageGotoLinkContent>? {
        return rendererAdapter.withPage(pageNum) { page -> page.getPageGotoLinks() }
    }

    override fun getPageImageContent(pageNum: Int): List<PdfPageImageContent>? {
        return rendererAdapter.withPage(pageNum) { page -> page.getPageImageContents() }
    }

    override fun getFormWidgetInfos(pageNum: Int): List<FormWidgetInfo>? {
        return rendererAdapter.withPage(pageNum) { page -> page.getFormWidgetInfos() }
    }

    override fun getFormWidgetInfosOfType(pageNum: Int, types: IntArray): List<FormWidgetInfo>? {
        return rendererAdapter.withPage(pageNum) { page -> page.getFormWidgetInfos(types) }
    }

    @RequiresExtension(extension = Build.VERSION_CODES.S, version = 19)
    override fun getTopPageObjectAtPosition(
        pageNum: Int,
        point: PointF,
        types: IntArray,
    ): PdfObject? {
        return rendererAdapter.withPage(pageNum) { page ->
            val topObjectResult = page.getTopPageObjectAtPosition(point, types)
            topObjectResult?.let {
                val convertedObject: PdfObject? = topObjectResult.second.toPdfObject()
                return@withPage convertedObject
            }
        }
    }

    override fun applyEdit(pageNum: Int, editRecord: FormEditRecord): List<Rect> {
        return rendererAdapter.withPage(pageNum) { page -> page.applyEdit(editRecord) } ?: listOf()
    }

    override fun write(destination: ParcelFileDescriptor, removePasswordProtection: Boolean) {
        try {
            rendererAdapter.write(destination, removePasswordProtection)
        } catch (exception: Exception) {
            throw RuntimeException(exception)
        }
    }

    @RequiresExtension(extension = Build.VERSION_CODES.S, version = 18)
    override fun getPageAnnotations(pageNum: Int): PaginatedAnnotations? {
        if (pageAnnotationsPaginator == null || pageAnnotationsPaginator!!.pageNum != pageNum) {
            pageAnnotationsPaginator =
                PageAnnotationsPaginator(
                    pageNum,
                    annotationsProvider =
                        PageAnnotationsProviderImpl(documentRenderer = rendererAdapter),
                )
        }

        return pageAnnotationsPaginator!!.getPageAnnotations()
    }

    @RequiresExtension(extension = Build.VERSION_CODES.S, version = 18)
    override fun getBatchedPageAnnotations(pageNum: Int, batchIndex: Int): PaginatedAnnotations? {
        if (pageAnnotationsPaginator == null || pageAnnotationsPaginator!!.pageNum != pageNum) {
            pageAnnotationsPaginator =
                PageAnnotationsPaginator(
                    pageNum,
                    annotationsProvider =
                        PageAnnotationsProviderImpl(documentRenderer = rendererAdapter),
                )
        }

        return pageAnnotationsPaginator!!.getPageAnnotations(batchIndex)
    }

    @RequiresExtension(extension = Build.VERSION_CODES.S, version = 18)
    override fun applyDraftEdits(operations: List<DraftEditOperation>): DraftEditResult {
        return rendererAnnotationsProcessor.process(operations)
    }

    @RequiresExtension(extension = Build.VERSION_CODES.S, version = 18)
    override fun addPageObject(pageNum: Int, newObject: PdfObject): String {
        return rendererAdapter.withPage(pageNum) { page ->
            when (newObject) {
                is ImagePdfObject -> {
                    val nativeImageObject = PdfPageImageObject(newObject.bitmap)

                    // TODO(b/537744884): Create matrix in EditableDocumentViewModel
                    val matrix =
                        Matrix().apply {
                            val pdfUnitSquare = RectF(0f, 0f, 1f, 1f)
                            setRectToRect(pdfUnitSquare, newObject.bounds, Matrix.ScaleToFit.FILL)
                        }

                    nativeImageObject.setMatrix(matrix)

                    page.addPageObject(nativeImageObject).toString()
                }

                else ->
                    throw UnsupportedOperationException(
                        "PdfObject of type ${newObject::class.java.simpleName} is not currently supported"
                    )
            }
        } ?: throw IllegalStateException("Failed to load page $pageNum to embed the PdfObject")
    }

    @RequiresExtension(extension = Build.VERSION_CODES.S, version = 18)
    override fun getPageObjects(pageNum: Int, types: Long): PaginatedObjects? {
        return getOrCreatePageObjectsPaginator(pageNum, types).getPageObjects()
    }

    @RequiresExtension(extension = Build.VERSION_CODES.S, version = 18)
    override fun getBatchedPageObjects(
        pageNum: Int,
        batchIndex: Int,
        types: Long,
    ): PaginatedObjects? {
        return getOrCreatePageObjectsPaginator(pageNum, types).getPageObjects(batchIndex)
    }

    override fun getLinearizationStatus(): Int {
        return rendererAdapter.linearizationStatus
    }

    override fun getFormType(): Int {
        return rendererAdapter.formType
    }

    override fun releasePage(pageNum: Int) {
        rendererAdapter.releasePage(null, pageNum)
    }

    override fun closePdfDocument() {
        rendererAdapter.close()
    }

    override fun getInterfaceVersion(): Int = VERSION

    @RequiresExtension(extension = Build.VERSION_CODES.S, version = 18)
    private fun getOrCreatePageObjectsPaginator(pageNum: Int, types: Long): PageObjectsPaginator {
        return pageObjectsPaginator?.takeIf { it.pageNum == pageNum && it.types == types }
            ?: PageObjectsPaginator(
                    pageNum,
                    objectsProvider = PageObjectsProviderImpl(documentRenderer = rendererAdapter),
                    types = types,
                )
                .also { pageObjectsPaginator = it }
    }
}
