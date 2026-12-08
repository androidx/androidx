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

package androidx.compose.remote.core.operations

import androidx.compose.remote.core.CoreDocument
import androidx.compose.remote.core.RemoteComposeBuffer
import androidx.compose.remote.core.RemoteContext
import androidx.compose.remote.core.testing.HeadlessRemoteContext
import androidx.compose.remote.core.testing.SoftwareRasterPaintContext
import com.google.common.truth.Truth.assertThat
import java.io.ByteArrayInputStream
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4

@RunWith(JUnit4::class)
class DrawTextAnchoredTest {

    private data class TextRun(val textId: Int, val x: Float, val y: Float)

    private class RecordingPaintContext(
        context: RemoteContext,
        private val textBounds: FloatArray = floatArrayOf(0f, -20f, 144f, 5f),
    ) : SoftwareRasterPaintContext(context, 400, 400) {
        val runs = ArrayList<TextRun>()

        override fun getTextBounds(
            textId: Int,
            start: Int,
            end: Int,
            flags: Int,
            bounds: FloatArray,
        ) {
            System.arraycopy(textBounds, 0, bounds, 0, 4)
        }

        override fun drawTextRun(
            textID: Int,
            start: Int,
            end: Int,
            contextStart: Int,
            contextEnd: Int,
            x: Float,
            y: Float,
            rtl: Boolean,
        ) {
            runs.add(TextRun(textID, x, y))
        }
    }

    @Test
    fun literalNanPanY_preservesBaselineYAfterUpdateVariables() {
        val context = HeadlessRemoteContext()
        val paintContext = RecordingPaintContext(context)
        context.setPaintContext(paintContext)
        context.loadText(42, "Anchor")

        val op = DrawTextAnchored(42, 200f, 200f, 0f, Float.NaN, 0)
        op.registerListening(context)
        op.updateVariables(context)
        op.paint(paintContext)

        assertThat(paintContext.runs).hasSize(1)
        assertThat(paintContext.runs[0].x).isWithin(0.01f).of(128f)
        assertThat(paintContext.runs[0].y).isWithin(0.01f).of(200f)
        assertThat(context.mRemoteComposeState.getListeners(0)).isNull()
    }

    @Test
    fun literalNanPanY_inCoreDocument_preservesBaselineYAcrossPanXSteps() {
        val buf = RemoteComposeBuffer(CoreDocument.DOCUMENT_API_LEVEL)
        buf.header(400, 400, 1f, 0L)
        TextData.apply(buf.buffer, 42, "Anchor")
        DrawTextAnchored.apply(buf.buffer, 42, 200f, 200f, -1f, Float.NaN, 0)
        DrawTextAnchored.apply(buf.buffer, 42, 200f, 200f, 0f, Float.NaN, 0)
        DrawTextAnchored.apply(buf.buffer, 42, 200f, 200f, 1f, Float.NaN, 0)

        val bytes = buf.buffer.cloneBytes()
        val parsed = RemoteComposeBuffer.fromInputStream(ByteArrayInputStream(bytes))
        val doc = CoreDocument()
        doc.initFromBuffer(parsed)

        val context = HeadlessRemoteContext()
        context.mWidth = 400f
        context.mHeight = 400f
        val paintContext = RecordingPaintContext(context)
        context.setPaintContext(paintContext)

        doc.initializeContext(context)
        doc.applyDataOperations(context)
        doc.paint(context, Theme.UNSPECIFIED)

        assertThat(paintContext.runs).hasSize(3)
        assertThat(paintContext.runs[0].x).isWithin(0.01f).of(200f)
        assertThat(paintContext.runs[1].x).isWithin(0.01f).of(128f)
        assertThat(paintContext.runs[2].x).isWithin(0.01f).of(56f)
        for (run in paintContext.runs) {
            assertThat(run.y).isWithin(0.01f).of(200f)
        }
    }

    @Test
    fun variablePanY_resolvesFromContextAndAppliesVerticalOffset() {
        val context = HeadlessRemoteContext()
        val paintContext = RecordingPaintContext(context)
        context.setPaintContext(paintContext)
        context.loadText(42, "Anchor")

        val panYVarId = 50
        val op = DrawTextAnchored(42, 100f, 300f, 0f, Utils.asNan(panYVarId), 0)
        op.registerListening(context)
        assertThat(context.mRemoteComposeState.getListeners(panYVarId)).contains(op)

        val expectedYs = listOf(-1f to 295f, 0f to 307.5f, 1f to 320f)
        for ((panY, expectedY) in expectedYs) {
            context.loadFloat(panYVarId, panY)
            op.updateVariables(context)
            op.paint(paintContext)
            assertThat(paintContext.runs.last().y).isWithin(0.01f).of(expectedY)
        }
    }

    @Test
    fun systemVariablePanY_resolvesFromContext() {
        val context = HeadlessRemoteContext()
        val paintContext = RecordingPaintContext(context)
        context.setPaintContext(paintContext)
        context.loadText(42, "Anchor")

        val systemVarId = RemoteContext.ID_ANIMATION_TIME
        context.loadFloat(systemVarId, 0f)
        val op = DrawTextAnchored(42, 100f, 300f, 0f, Utils.asNan(systemVarId), 0)
        op.registerListening(context)
        op.updateVariables(context)
        op.paint(paintContext)

        assertThat(context.mRemoteComposeState.getListeners(systemVarId)).contains(op)
        assertThat(paintContext.runs).hasSize(1)
        assertThat(paintContext.runs[0].y).isWithin(0.01f).of(307.5f)
    }
}
