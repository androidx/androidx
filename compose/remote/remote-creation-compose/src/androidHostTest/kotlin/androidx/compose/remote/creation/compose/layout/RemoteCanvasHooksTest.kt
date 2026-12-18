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

package androidx.compose.remote.creation.compose.layout

import androidx.compose.remote.core.RcPlatformServices
import androidx.compose.remote.creation.RemoteComposeWriterAndroid
import androidx.compose.remote.creation.compose.capture.RemoteComposeCaptureState
import androidx.compose.remote.creation.compose.capture.RemoteComposeWriterAdapter
import androidx.compose.remote.creation.compose.capture.RemoteCreationDisplayInfo
import androidx.compose.remote.creation.compose.state.MutableRemoteFloat
import androidx.compose.remote.creation.compose.state.RemoteColor
import androidx.compose.remote.creation.compose.state.RemotePaint
import androidx.compose.remote.creation.compose.state.cacheKey
import androidx.compose.remote.creation.compose.state.rf
import androidx.compose.remote.creation.profile.RcPlatformProfiles
import androidx.compose.remote.document.MaybeVariableFloat
import androidx.compose.remote.document.RemoteDocumentWriter
import androidx.compose.remote.document.RemotePaintWriter
import androidx.compose.remote.document.mvf
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RemoteCanvasHooksTest {

    private class RecordingPaintWriter(
        private val delegate: RemotePaintWriter,
        private val properties: MutableList<String>,
    ) : RemotePaintWriter by delegate {
        override fun setColor(color: Int) {
            properties.add("color")
            delegate.setColor(color)
        }

        override fun setStrokeWidth(width: MaybeVariableFloat) {
            properties.add("strokeWidth")
            delegate.setStrokeWidth(width)
        }
    }

    private class RecordingDocumentWriter(
        private val delegate: RemoteDocumentWriter =
            RemoteComposeWriterAdapter(
                RemoteComposeWriterAndroid(100, 100, "", RcPlatformServices.None)
            )
    ) : RemoteDocumentWriter by delegate {
        val events = mutableListOf<String>()

        override fun save() {
            events.add("save")
            delegate.save()
        }

        override fun restore() {
            events.add("restore")
            delegate.restore()
        }

        override fun translate(dx: MaybeVariableFloat, dy: MaybeVariableFloat) {
            events.add("translate(${dx.floatValue},${dy.floatValue})")
            delegate.translate(dx, dy)
        }

        override fun clipRect(
            left: MaybeVariableFloat,
            top: MaybeVariableFloat,
            right: MaybeVariableFloat,
            bottom: MaybeVariableFloat,
        ) {
            events.add("clipRect")
            delegate.clipRect(left, top, right, bottom)
        }

        override fun drawRect(
            left: MaybeVariableFloat,
            top: MaybeVariableFloat,
            right: MaybeVariableFloat,
            bottom: MaybeVariableFloat,
        ) {
            events.add("drawRect")
            delegate.drawRect(left, top, right, bottom)
        }

        override fun writePaint(block: (RemotePaintWriter) -> Unit) {
            val properties = mutableListOf<String>()
            delegate.writePaint { paintWriter ->
                block(RecordingPaintWriter(paintWriter, properties))
            }
            if (properties.isNotEmpty()) {
                events.add("paint(${properties.joinToString(",")})")
            }
        }
    }

    private fun createCaptureState(writer: RecordingDocumentWriter): RemoteComposeCaptureState =
        RemoteComposeCaptureState(
            creationDisplayInfo = RemoteCreationDisplayInfo(100, 100, 160, 1.0f),
            profile = RcPlatformProfiles.ANDROIDX,
            writer = writer,
        )

    private fun createCanvas(
        writer: RecordingDocumentWriter,
        enableOptimizations: Boolean = true,
    ): Pair<RemoteCanvas, RemoteComposeCaptureState> {
        val state = createCaptureState(writer)
        return RemoteCanvas(state, enableOptimizations = enableOptimizations) to state
    }

    @Test
    fun flush_preserveTrailingSaveRestoreTrue_preservesOpenSaveWithoutClosingRestore() {
        val writer = RecordingDocumentWriter()
        val (canvas, _) = createCanvas(writer, enableOptimizations = true)

        canvas.save()
        canvas.translate(10f.rf, 0f.rf)
        canvas.drawRect(0f.rf, 0f.rf, 10f.rf, 10f.rf, null)

        canvas.flush(preserveTrailingSaveRestore = true)

        assertThat(canvas.saveCount).isEqualTo(1)
        assertThat(writer.events)
            .containsExactly("save", "translate(10.0,0.0)", "drawRect")
            .inOrder()

        writer.events.clear()
        canvas.restoreOrEmit()
        assertThat(canvas.saveCount).isEqualTo(0)

        canvas.flush(preserveTrailingSaveRestore = true)
        assertThat(writer.events).containsExactly("restore").inOrder()
    }

    @Test
    fun flush_preserveTrailingSaveRestoreFalse_elidesOpenSaveWithOptimizations() {
        val writer = RecordingDocumentWriter()
        val (canvas, _) = createCanvas(writer, enableOptimizations = true)

        canvas.save()
        canvas.translate(10f.rf, 0f.rf)
        canvas.drawRect(0f.rf, 0f.rf, 10f.rf, 10f.rf, null)

        canvas.flush(preserveTrailingSaveRestore = false)

        assertThat(writer.events).containsExactly("translate(10.0,0.0)", "drawRect").inOrder()
    }

    @Test
    fun flush_preserveTrailingSaveRestoreFalse_closesOpenSaveWithoutOptimizations() {
        val writer = RecordingDocumentWriter()
        val (canvas, _) = createCanvas(writer, enableOptimizations = false)

        canvas.save()
        canvas.translate(10f.rf, 0f.rf)
        canvas.drawRect(0f.rf, 0f.rf, 10f.rf, 10f.rf, null)

        canvas.flush(preserveTrailingSaveRestore = false)

        assertThat(writer.events)
            .containsExactly("save", "translate(10.0,0.0)", "drawRect", "restore")
            .inOrder()
    }

    @Test
    fun flush_preserveTrailingSaveRestore_controlsClosedTrailingSaveElision() {
        val preservedWriter = RecordingDocumentWriter()
        val (preservedCanvas, _) = createCanvas(preservedWriter, enableOptimizations = true)
        preservedCanvas.save()
        preservedCanvas.translate(10f.rf, 0f.rf)
        preservedCanvas.drawRect(0f.rf, 0f.rf, 10f.rf, 10f.rf, null)
        preservedCanvas.restore()
        preservedCanvas.flush(preserveTrailingSaveRestore = true)

        assertThat(preservedWriter.events)
            .containsExactly("save", "translate(10.0,0.0)", "drawRect", "restore")
            .inOrder()

        val elidedWriter = RecordingDocumentWriter()
        val (elidedCanvas, _) = createCanvas(elidedWriter, enableOptimizations = true)
        elidedCanvas.save()
        elidedCanvas.translate(10f.rf, 0f.rf)
        elidedCanvas.drawRect(0f.rf, 0f.rf, 10f.rf, 10f.rf, null)
        elidedCanvas.restore()
        elidedCanvas.flush(preserveTrailingSaveRestore = false)

        assertThat(elidedWriter.events).containsExactly("translate(10.0,0.0)", "drawRect").inOrder()
    }

    @Test
    fun invalidatePaint_forcesFullPaintReemissionOnNextDraw() {
        val writer = RecordingDocumentWriter()
        val (canvas, _) = createCanvas(writer, enableOptimizations = true)
        val paint = RemotePaint {
            color = RemoteColor.Red
            strokeWidth = 4f.rf
        }

        canvas.drawRect(0f.rf, 0f.rf, 10f.rf, 10f.rf, paint)
        canvas.flush()
        assertThat(writer.events).containsExactly("paint(color,strokeWidth)", "drawRect").inOrder()

        writer.events.clear()
        canvas.drawRect(1f.rf, 1f.rf, 10f.rf, 10f.rf, paint)
        canvas.flush()
        assertThat(writer.events).containsExactly("drawRect").inOrder()

        writer.events.clear()
        canvas.invalidatePaint()
        canvas.drawRect(2f.rf, 2f.rf, 10f.rf, 10f.rf, paint)
        canvas.flush()
        assertThat(writer.events).containsExactly("paint(color,strokeWidth)", "drawRect").inOrder()
    }

    @Test
    fun recordPaintReset_invalidatesPaintInStreamOrderAtFlushTime() {
        val writer = RecordingDocumentWriter()
        val (canvas, _) = createCanvas(writer, enableOptimizations = true)
        val paint = RemotePaint {
            color = RemoteColor.Red
            strokeWidth = 4f.rf
        }

        // Prime tracked paint state.
        canvas.drawRect(0f.rf, 0f.rf, 10f.rf, 10f.rf, paint)
        canvas.flush()
        writer.events.clear()

        // Buffer a draw using the unchanged paint, then a paint reset, then another draw.
        canvas.drawRect(1f.rf, 1f.rf, 10f.rf, 10f.rf, paint)
        canvas.recordPaintReset()
        canvas.drawRect(2f.rf, 2f.rf, 10f.rf, 10f.rf, paint)
        canvas.flush()

        assertThat(writer.events)
            .containsExactly("drawRect", "paint(color,strokeWidth)", "drawRect")
            .inOrder()
    }

    @Test
    fun recordPaintReset_insideEmptySaveRestore_doesNotPreventElision() {
        val writer = RecordingDocumentWriter()
        val (canvas, _) = createCanvas(writer, enableOptimizations = true)

        canvas.save()
        canvas.translate(10f.rf, 0f.rf)
        canvas.recordPaintReset()
        canvas.restore()
        canvas.drawRect(0f.rf, 0f.rf, 10f.rf, 10f.rf, null)
        canvas.flush()

        assertThat(writer.events).containsExactly("drawRect").inOrder()
    }

    @Test
    fun recordDrawOp_emitsCustomOpAndRegistersRootsForCse() {
        val writer = RecordingDocumentWriter()
        val (canvas, creationState) = createCanvas(writer, enableOptimizations = true)

        val x = MutableRemoteFloat(1f)
        val y = MutableRemoteFloat(2f)
        val shared = x + y

        canvas.recordDrawOp(shared) { docWriter ->
            docWriter.drawRect(0f.mvf, 0f.mvf, 10f.mvf, 10f.mvf)
        }
        canvas.recordDrawOp(shared) { docWriter ->
            docWriter.drawRect(5f.mvf, 5f.mvf, 15f.mvf, 15f.mvf)
        }
        canvas.flush()

        assertThat(writer.events).containsExactly("drawRect", "drawRect").inOrder()
        assertThat(creationState.remoteVariableToId.getOrDefault(shared.cacheKey, -1))
            .isNotEqualTo(-1)
    }

    @Test
    fun recordDrawOp_switchesCanvasTrue_preservesEnclosingSaveRestore() {
        val writer = RecordingDocumentWriter()
        val (canvas, _) = createCanvas(writer, enableOptimizations = true)

        canvas.save()
        canvas.translate(10f.rf, 0f.rf)
        canvas.recordDrawOp(switchesCanvas = true) { docWriter ->
            docWriter.drawRect(0f.mvf, 0f.mvf, 10f.mvf, 10f.mvf)
        }
        canvas.restore()
        canvas.flush(preserveTrailingSaveRestore = false)

        assertThat(writer.events)
            .containsExactly("save", "translate(10.0,0.0)", "drawRect", "restore")
            .inOrder()
    }

    @Test
    fun recordClipOp_preservesSaveRestoreAroundClipAndDraw() {
        val writer = RecordingDocumentWriter()
        val (canvas, _) = createCanvas(writer, enableOptimizations = true)

        canvas.save()
        canvas.recordClipOp { docWriter -> docWriter.clipRect(0f.mvf, 0f.mvf, 50f.mvf, 50f.mvf) }
        canvas.drawRect(0f.rf, 0f.rf, 10f.rf, 10f.rf, null)
        canvas.restore()
        canvas.drawRect(20f.rf, 20f.rf, 30f.rf, 30f.rf, null)
        canvas.flush()

        assertThat(writer.events)
            .containsExactly("save", "clipRect", "drawRect", "restore", "drawRect")
            .inOrder()
    }

    @Test
    fun recordClipOp_aloneInsideSaveRestore_isDiscardedByOptimizer() {
        val writer = RecordingDocumentWriter()
        val (canvas, _) = createCanvas(writer, enableOptimizations = true)

        canvas.save()
        canvas.recordClipOp { docWriter -> docWriter.clipRect(0f.mvf, 0f.mvf, 50f.mvf, 50f.mvf) }
        canvas.restore()
        canvas.flush()

        assertThat(writer.events).isEmpty()
    }

    @Test
    fun recordClipOp_registersRootsForCse() {
        val writer = RecordingDocumentWriter()
        val (canvas, creationState) = createCanvas(writer, enableOptimizations = true)

        val x = MutableRemoteFloat(1f)
        val y = MutableRemoteFloat(2f)
        val shared = x + y

        canvas.recordClipOp(shared) { docWriter ->
            docWriter.clipRect(0f.mvf, 0f.mvf, 50f.mvf, 50f.mvf)
        }
        canvas.recordClipOp(shared) { docWriter ->
            docWriter.clipRect(5f.mvf, 5f.mvf, 45f.mvf, 45f.mvf)
        }
        canvas.drawRect(0f.rf, 0f.rf, 10f.rf, 10f.rf, null)
        canvas.flush()

        assertThat(writer.events).containsExactly("clipRect", "clipRect", "drawRect").inOrder()
        assertThat(creationState.remoteVariableToId.getOrDefault(shared.cacheKey, -1))
            .isNotEqualTo(-1)
    }

    @Test
    fun restoreOrEmit_decrementsSaveCountWhenPositive_andEmitsRawRestoreAtZero() {
        val writer = RecordingDocumentWriter()
        val (canvas, _) = createCanvas(writer, enableOptimizations = true)

        assertThat(canvas.saveCount).isEqualTo(0)
        canvas.save()
        assertThat(canvas.saveCount).isEqualTo(1)

        canvas.restoreOrEmit()
        assertThat(canvas.saveCount).isEqualTo(0)

        // Calling restoreOrEmit at saveCount == 0 emits a raw restore without underflow.
        canvas.restoreOrEmit()
        assertThat(canvas.saveCount).isEqualTo(0)

        canvas.flush()
        assertThat(writer.events).containsExactly("restore").inOrder()
    }
}
