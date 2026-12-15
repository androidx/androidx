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

package androidx.pdf.service

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.RectF
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.annotation.RequiresExtension
import androidx.pdf.DraftEditResult
import androidx.pdf.ExperimentalPdfApi
import androidx.pdf.InsertDraftEditOperation
import androidx.pdf.PdfLoadingStatus
import androidx.pdf.RenderParams
import androidx.pdf.RenderParams.Companion.RENDER_MODE_FOR_DISPLAY
import androidx.pdf.adapter.FakePdfDocumentRenderer
import androidx.pdf.adapter.FakePdfDocumentRendererFactory
import androidx.pdf.adapter.FakePdfPage
import androidx.pdf.annotation.createStampAnnotationWithPath
import androidx.pdf.annotation.models.ImagePdfObject
import androidx.pdf.annotation.models.PdfObject
import androidx.pdf.utils.isAnnotationsFeatureAvailable
import androidx.pdf.utils.isRgb565RenderingAvailable
import androidx.pdf.utils.isSignatureFeatureAvailable
import com.google.common.truth.Truth.assertThat
import java.io.File
import java.io.FileOutputStream
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RequiresExtension(extension = Build.VERSION_CODES.S, version = 18)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Config.TARGET_SDK])
class PdfDocumentRemoteImplTest {

    private lateinit var fakePfd: ParcelFileDescriptor
    private lateinit var tempFile: File

    @Before
    fun setUp() {
        tempFile = File.createTempFile("test_pdf", ".pdf")

        // Write some dummy data so it's not empty (optional, but good practice)
        FileOutputStream(tempFile).use { it.write("fake pdf content".toByteArray()) }

        fakePfd = ParcelFileDescriptor.open(tempFile, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    @After
    fun tearDown() {
        // Clean up resources
        fakePfd.close()
        tempFile.delete()
    }

    @Test
    fun openPdfDocument_success_returnsSuccessStatus() {
        // Arrange
        val fakeRenderer = FakePdfDocumentRenderer()
        val factory = FakePdfDocumentRendererFactory(rendererToReturn = fakeRenderer)
        val remote = PdfDocumentRemoteImpl(factory)

        // Act
        val result = remote.openPdfDocument(fakePfd, "password")

        // Assert
        assertThat(result).isEqualTo(PdfLoadingStatus.SUCCESS.ordinal)
    }

    @Test
    fun openPdfDocument_securityException_returnsWrongPasswordStatus() {
        // Arrange
        val factory = FakePdfDocumentRendererFactory(exceptionToThrow = SecurityException("Locked"))
        val remote = PdfDocumentRemoteImpl(factory)

        // Act
        val result = remote.openPdfDocument(fakePfd, "wrong_pass")

        // Assert
        assertThat(result).isEqualTo(PdfLoadingStatus.WRONG_PASSWORD.ordinal)
    }

    @Test
    fun openPdfDocument_illegalArgument_returnsPdfErrorStatus() {
        // Arrange
        val factory =
            FakePdfDocumentRendererFactory(exceptionToThrow = IllegalArgumentException("Bad PDF"))
        val remote = PdfDocumentRemoteImpl(factory)

        // Act
        val result = remote.openPdfDocument(fakePfd, null)

        // Assert
        assertThat(result).isEqualTo(PdfLoadingStatus.PDF_ERROR.ordinal)
    }

    @Test
    fun numPages_returnsValueFromRenderer() {
        // Arrange
        val fakeRenderer = FakePdfDocumentRenderer(pageCount = 42)
        val remote = createRemoteWithRenderer(fakeRenderer)

        // Act
        val pages = remote.numPages()

        // Assert
        assertThat(pages).isEqualTo(42)
    }

    @Test
    fun getPageDimensions_returnsDimensionsFromPage() {
        // Arrange
        val fakeRenderer = FakePdfDocumentRenderer()
        val remote = createRemoteWithRenderer(fakeRenderer)

        // Act
        val dims = remote.getPageDimensions(0)

        // Assert
        assertThat(dims).isNotNull()
        assertThat(dims!!.width).isEqualTo(100)
        assertThat(dims.height).isEqualTo(100)
    }

    @Test
    fun getPageBitmap_rendersPage() {
        // Arrange
        val fakeRenderer = FakePdfDocumentRenderer()
        val remote = createRemoteWithRenderer(fakeRenderer)

        // Act
        // Request a bitmap
        val bitmap = remote.getPageBitmap(0, 100, 200, RenderParams(RENDER_MODE_FOR_DISPLAY))

        // Assert
        assertThat(bitmap).isNotNull()
        assertThat(bitmap.width).isEqualTo(100)
        assertThat(bitmap.height).isEqualTo(200)

        // Verify the fake page was actually rendered
        val page = fakeRenderer.fakePagesMap[0]!!
        assertThat(page.renderBitmapCalled).isTrue()
    }

    @Test
    fun getPageBitmap_defaultRenderParams_usesArgb8888() {
        val remote = createRemoteWithRenderer(FakePdfDocumentRenderer())
        val bitmap = remote.getPageBitmap(0, 100, 200, RenderParams(RENDER_MODE_FOR_DISPLAY))
        assertThat(bitmap.config).isEqualTo(Bitmap.Config.ARGB_8888)
    }

    @Test
    fun getPageBitmap_rgb565RenderParams_usesRgb565IfSupported() {
        val remote = createRemoteWithRenderer(FakePdfDocumentRenderer())
        val bitmap = remote.getPageBitmap(0, 100, 200, rgb565RenderParams())
        assertThat(bitmap.config).isEqualTo(expectedRgb565ConfigWithDefaultIfNotAvailable())
    }

    @Test
    fun getTileBitmap_rgb565RenderParams_usesRgb565IfSupported() {
        val remote = createRemoteWithRenderer(FakePdfDocumentRenderer())
        val bitmap =
            remote.getTileBitmap(
                /* pageNum= */ 0,
                /* tileWidth= */ 50,
                /* tileHeight= */ 50,
                /* pageWidth= */ 100,
                /* pageHeight= */ 200,
                /* offsetX= */ 0,
                /* offsetY= */ 0,
                rgb565RenderParams(),
            )
        assertThat(bitmap.config).isEqualTo(expectedRgb565ConfigWithDefaultIfNotAvailable())
    }

    @Test
    fun getTileBitmap_validPageDimensions_rendersTile() {
        val fakeRenderer = FakePdfDocumentRenderer()
        val remote = createRemoteWithRenderer(fakeRenderer)

        val bitmap =
            remote.getTileBitmap(
                /* pageNum= */ 0,
                /* tileWidth= */ 50,
                /* tileHeight= */ 60,
                /* pageWidth= */ 100,
                /* pageHeight= */ 200,
                /* offsetX= */ 0,
                /* offsetY= */ 0,
                RenderParams(RENDER_MODE_FOR_DISPLAY),
            )

        assertThat(bitmap.width).isEqualTo(50)
        assertThat(bitmap.height).isEqualTo(60)
        assertThat(fakeRenderer.fakePagesMap[0]!!.renderTileCalled).isTrue()
    }

    @Test
    fun getTileBitmap_zeroPageWidth_returnsWhiteBitmapWithoutRendering() {
        val fakeRenderer = FakePdfDocumentRenderer()
        val zeroWidthPage = FakePdfPage(pageNum = 0, height = 100, width = 0)
        fakeRenderer.fakePagesMap[0] = zeroWidthPage
        val remote = createRemoteWithRenderer(fakeRenderer)

        val bitmap =
            remote.getTileBitmap(
                /* pageNum= */ 0,
                /* tileWidth= */ 50,
                /* tileHeight= */ 60,
                /* pageWidth= */ 400,
                /* pageHeight= */ 400,
                /* offsetX= */ 0,
                /* offsetY= */ 0,
                RenderParams(RENDER_MODE_FOR_DISPLAY),
            )

        assertThat(bitmap.width).isEqualTo(50)
        assertThat(bitmap.height).isEqualTo(60)
        assertThat(bitmap.getPixel(0, 0)).isEqualTo(Color.WHITE)
        assertThat(zeroWidthPage.renderTileCalled).isFalse()
    }

    @Test
    fun getTileBitmap_zeroPageHeight_returnsWhiteBitmapWithoutRendering() {
        val fakeRenderer = FakePdfDocumentRenderer()
        val zeroHeightPage = FakePdfPage(pageNum = 0, height = 0, width = 100)
        fakeRenderer.fakePagesMap[0] = zeroHeightPage
        val remote = createRemoteWithRenderer(fakeRenderer)

        val bitmap =
            remote.getTileBitmap(
                /* pageNum= */ 0,
                /* tileWidth= */ 50,
                /* tileHeight= */ 60,
                /* pageWidth= */ 400,
                /* pageHeight= */ 400,
                /* offsetX= */ 0,
                /* offsetY= */ 0,
                RenderParams(RENDER_MODE_FOR_DISPLAY),
            )

        assertThat(bitmap.width).isEqualTo(50)
        assertThat(bitmap.height).isEqualTo(60)
        assertThat(bitmap.getPixel(0, 0)).isEqualTo(Color.WHITE)
        assertThat(zeroHeightPage.renderTileCalled).isFalse()
    }

    @Test
    fun getPageBitmap_zeroPageDimensions_returnsWhiteBitmapWithoutRendering() {
        val fakeRenderer = FakePdfDocumentRenderer()
        val zeroSizePage = FakePdfPage(pageNum = 0, height = 0, width = 0)
        fakeRenderer.fakePagesMap[0] = zeroSizePage
        val remote = createRemoteWithRenderer(fakeRenderer)

        val bitmap = remote.getPageBitmap(0, 100, 200, RenderParams(RENDER_MODE_FOR_DISPLAY))

        assertThat(bitmap.width).isEqualTo(100)
        assertThat(bitmap.height).isEqualTo(200)
        assertThat(bitmap.getPixel(0, 0)).isEqualTo(Color.WHITE)
        assertThat(zeroSizePage.renderBitmapCalled).isFalse()
    }

    @Test
    fun applyDraftEdits_delegatesToProcessor_returnsSuccess() {
        if (!isAnnotationsFeatureAvailable()) return
        // Arrange
        val fakeRenderer = FakePdfDocumentRenderer()
        val remote = createRemoteWithRenderer(fakeRenderer)

        val annotation = createStampAnnotationWithPath(pageNum = 0, pathSize = 10)
        val op = InsertDraftEditOperation(annotation)

        // Act
        val result = remote.applyDraftEdits(listOf(op))

        // Assert
        assertThat(result).isInstanceOf(DraftEditResult.Success::class.java)
        val success = result as DraftEditResult.Success
        assertThat(success.ids).containsExactly("1000")
    }

    @Test
    fun addPageObject_withImagePdfObject_addsObjectAndReturnsSignatureId() {

        if (!isSignatureFeatureAvailable()) return
        // Arrange
        val fakeRenderer = FakePdfDocumentRenderer()
        val remote = createRemoteWithRenderer(fakeRenderer)

        val pageNum = 0
        val dummyBitmap = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888)
        val bounds = RectF(0f, 0f, 50f, 50f)
        val imagePdfObject = ImagePdfObject(dummyBitmap, bounds)

        // Act
        val resultId = remote.addPageObject(pageNum, imagePdfObject)

        // Assert
        assertThat(resultId).isNotNull()
        assertThat(resultId).startsWith("embedded_signature_")
    }

    @Test
    fun addPageObject_withUnsupportedObject_throwsUnsupportedOperationException() {
        if (!isSignatureFeatureAvailable()) return
        // Arrange
        val fakeRenderer = FakePdfDocumentRenderer()
        val remote = createRemoteWithRenderer(fakeRenderer)

        val pageNum = 0
        val unsupportedPdfObject = org.mockito.Mockito.mock(PdfObject::class.java)

        // Act & Assert
        val exception =
            assertThrows(UnsupportedOperationException::class.java) {
                remote.addPageObject(pageNum, unsupportedPdfObject)
            }

        assertThat(exception).hasMessageThat().contains("is not currently supported")
    }

    @Test
    fun closePdfDocument_closesRenderer() {
        // Arrange
        val fakeRenderer = FakePdfDocumentRenderer()
        val remote = createRemoteWithRenderer(fakeRenderer)

        // Act
        remote.closePdfDocument()

        // Assert
        assertThat(fakeRenderer.isClosed).isTrue()
    }

    @Test
    fun releasePage_afterClosePdfDocument_isNoOp() {
        val fakeRenderer = FakePdfDocumentRenderer()
        val remote = createRemoteWithRenderer(fakeRenderer)

        remote.closePdfDocument()
        // Should not throw or invoke releasePage on closed renderer
        remote.releasePage(0)
    }

    @Test
    fun getPageDimensions_afterClosePdfDocument_returnsNull() {
        val fakeRenderer = FakePdfDocumentRenderer()
        val remote = createRemoteWithRenderer(fakeRenderer)

        remote.closePdfDocument()
        val dims = remote.getPageDimensions(0)
        assertThat(dims).isNull()
    }

    @Test
    fun getPageText_afterClosePdfDocument_returnsNull() {
        val fakeRenderer = FakePdfDocumentRenderer()
        val remote = createRemoteWithRenderer(fakeRenderer)

        remote.closePdfDocument()
        val text = remote.getPageText(0)
        assertThat(text).isNull()
    }

    @Test
    fun closePdfDocument_calledMultipleTimes_isIdempotent() {
        val fakeRenderer = FakePdfDocumentRenderer()
        val remote = createRemoteWithRenderer(fakeRenderer)

        remote.closePdfDocument()
        remote.closePdfDocument()
        assertThat(fakeRenderer.isClosed).isTrue()
    }

    // --- Helper to setup initialized remote ---
    private fun createRemoteWithRenderer(renderer: FakePdfDocumentRenderer): PdfDocumentRemoteImpl {
        val factory = FakePdfDocumentRendererFactory(rendererToReturn = renderer)
        val remote = PdfDocumentRemoteImpl(factory)
        remote.openPdfDocument(fakePfd, null) // Initialize internal state
        return remote
    }

    @OptIn(ExperimentalPdfApi::class)
    private fun rgb565RenderParams() =
        RenderParams(
            renderMode = RENDER_MODE_FOR_DISPLAY,
            renderFlags = RenderParams.FLAG_RENDER_NONE,
            renderFormContentMode = RenderParams.RENDER_FORM_CONTENT_ENABLED,
            bitmapConfig = RenderParams.BITMAP_CONFIG_RGB_565,
        )

    private fun expectedRgb565ConfigWithDefaultIfNotAvailable() =
        if (isRgb565RenderingAvailable()) Bitmap.Config.RGB_565 else Bitmap.Config.ARGB_8888
}
