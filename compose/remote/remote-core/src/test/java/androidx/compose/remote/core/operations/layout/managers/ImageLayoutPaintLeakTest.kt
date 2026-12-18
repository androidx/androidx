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

package androidx.compose.remote.core.operations.layout.managers

import androidx.compose.remote.core.CoreDocument
import androidx.compose.remote.core.RcPlatformServices
import androidx.compose.remote.core.RcProfiles
import androidx.compose.remote.core.RemoteComposeBuffer
import androidx.compose.remote.core.RemoteContext
import androidx.compose.remote.core.operations.paint.PaintBundle
import androidx.compose.remote.core.operations.paint.PaintChangeAdapter
import androidx.compose.remote.core.operations.utilities.ImageScaling
import androidx.compose.remote.core.testing.HeadlessRemoteContext
import androidx.compose.remote.core.testing.SoftwareRasterPaintContext
import androidx.compose.remote.creation.RemoteComposeContext
import androidx.compose.remote.creation.drawWithContent
import androidx.compose.remote.creation.modifiers.RecordingModifier
import com.google.common.truth.Truth.assertWithMessage
import java.io.ByteArrayInputStream
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4

/**
 * Pure DSL (no Compose creation API) reproduction of b/578385644: paint state written inside
 * `drawWithContent` leaks into child and sibling [ImageLayout] components.
 */
@RunWith(JUnit4::class)
class ImageLayoutPaintLeakTest {

    private data class PaintState(
        val color: Int = 0xFF000000.toInt(),
        val colorFilterColor: Int? = null,
        val colorFilterMode: Int? = null,
    ) {
        val alpha: Int
            get() = (color ushr 24) and 0xFF
    }

    private data class DrawnBitmap(val imageId: Int, val paint: PaintState)

    /**
     * Tracks `mPaint` with [AndroidPaintContext] semantics: `save()`/`restore()` do not save paint;
     * `savePaint()`/`restorePaint()` push/pop paint; `replacePaint()` resets before applying;
     * `applyPaint()` mutates in place; `drawBitmap()` uses the current paint.
     */
    private class PaintTrackingContext(ctx: RemoteContext, w: Int, h: Int) :
        SoftwareRasterPaintContext(ctx, w, h) {

        private var state = PaintState()
        private val stack = ArrayDeque<PaintState>()
        val drawnBitmaps = mutableListOf<DrawnBitmap>()

        private val adapter =
            object : PaintChangeAdapter() {
                override fun setColor(color: Int) {
                    state = state.copy(color = color)
                }

                override fun setColorFilter(color: Int, mode: Int) {
                    state = state.copy(colorFilterColor = color, colorFilterMode = mode)
                }

                override fun clear(mask: Long) {
                    if ((mask and (1L shl PaintBundle.COLOR_FILTER)) != 0L) {
                        state = state.copy(colorFilterColor = null, colorFilterMode = null)
                    }
                }
            }

        override fun savePaint() {
            stack.addLast(state)
            super.savePaint()
        }

        override fun restorePaint() {
            state = stack.removeLast()
            super.restorePaint()
        }

        override fun applyPaint(paintBundle: PaintBundle) {
            paintBundle.applyPaintChange(this, adapter)
            super.applyPaint(paintBundle)
        }

        override fun replacePaint(paintBundle: PaintBundle) {
            state = PaintState()
            paintBundle.applyPaintChange(this, adapter)
            super.replacePaint(paintBundle)
        }

        override fun drawBitmap(
            imageId: Int,
            srcLeft: Int,
            srcTop: Int,
            srcRight: Int,
            srcBottom: Int,
            dstLeft: Int,
            dstTop: Int,
            dstRight: Int,
            dstBottom: Int,
            cdId: Int,
        ) {
            drawnBitmaps.add(DrawnBitmap(imageId, state))
        }
    }

    private fun buildAndPaint(content: RemoteComposeContext.(Int) -> Unit): List<DrawnBitmap> {
        val bytes =
            RemoteComposeContext(
                    100,
                    200,
                    "b578385644",
                    8,
                    RcProfiles.PROFILE_ANDROIDX or RcProfiles.PROFILE_EXPERIMENTAL,
                    RcPlatformServices.None,
                ) {
                    // 1x1 opaque blue RGBA bitmap
                    val bitmapId = writer.addBitmap(1, 1, byteArrayOf(0, 0, -1, -1))
                    root { content(bitmapId) }
                }
                .writer
                .encodeToByteArray()

        val doc = CoreDocument()
        doc.initFromBuffer(RemoteComposeBuffer.fromInputStream(ByteArrayInputStream(bytes)))
        val ctx = HeadlessRemoteContext()
        val paintCtx = PaintTrackingContext(ctx, 100, 200)
        ctx.setDocument(doc)
        ctx.setAnimationEnabled(false)
        ctx.setDensity(1f)
        ctx.paintContext = paintCtx
        ctx.mWidth = 100f
        ctx.mHeight = 200f
        doc.initializeContext(ctx)
        ctx.loadFloat(RemoteContext.ID_WINDOW_WIDTH, 100f)
        ctx.loadFloat(RemoteContext.ID_WINDOW_HEIGHT, 200f)
        doc.measure(ctx, 0f, 100f, 0f, 200f)
        ctx.mode = RemoteContext.ContextMode.PAINT
        doc.paint(ctx, 0)
        return paintCtx.drawnBitmaps
    }

    @Test
    fun drawWithContent_transparentPaint_doesNotLeakAlphaIntoChildImage() {
        val drawn = buildAndPaint { bitmapId ->
            box(RecordingModifier().size(64).drawWithContent()) {
                startCanvasOperations()
                val paint = PaintBundle().apply { setColor(0x00000000) }
                writer.buffer.addPaint(paint)
                drawRect(0f, 0f, 64f, 64f)
                drawComponentContent()
                endCanvasOperations()
                image(RecordingModifier().size(64), bitmapId, ImageScaling.SCALE_FIT, 1f)
            }
        }

        assertWithMessage("Expected child image to be drawn").that(drawn).hasSize(1)
        assertWithMessage("Child ImageLayout(alpha=1f) inherited alpha from drawWithContent")
            .that(drawn[0].paint.alpha)
            .isEqualTo(255)
    }

    @Test
    fun drawWithContent_colorFilter_doesNotLeakIntoSiblingImages() {
        val magenta = 0xFFFF00FF.toInt()
        val drawn = buildAndPaint { bitmapId ->
            column(RecordingModifier().size(100, 200)) {
                box(
                    RecordingModifier().size(64).drawWithContent {
                        val paint =
                            PaintBundle().apply {
                                setColorFilter(magenta, PaintBundle.BLEND_MODE_SRC_IN)
                            }
                        writer.buffer.addPaint(paint)
                        drawRect(0f, 0f, 64f, 64f)
                    }
                )
                image(RecordingModifier().size(64), bitmapId, ImageScaling.SCALE_FIT, 1f)
                image(RecordingModifier().size(64), bitmapId, ImageScaling.SCALE_FIT, 0.5f)
            }
        }

        assertWithMessage("Expected both sibling images to be drawn").that(drawn).hasSize(2)
        assertWithMessage("Sibling ImageLayout(alpha=1f) inherited ColorFilter")
            .that(drawn[0].paint.colorFilterColor)
            .isNull()
        assertWithMessage("Sibling ImageLayout(alpha=0.5f) inherited ColorFilter")
            .that(drawn[1].paint.colorFilterColor)
            .isNull()
        assertWithMessage("Sibling ImageLayout(alpha=0.5f) should preserve its own alpha")
            .that(drawn[1].paint.alpha)
            .isIn(127..128)
    }
}
