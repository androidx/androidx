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

package androidx.compose.remote.core.operations.layout

import androidx.compose.remote.core.CoreDocument
import androidx.compose.remote.core.RcPlatformServices
import androidx.compose.remote.core.RcProfiles
import androidx.compose.remote.core.RemoteComposeBuffer
import androidx.compose.remote.core.RemoteContext
import androidx.compose.remote.core.operations.Theme
import androidx.compose.remote.core.operations.Utils
import androidx.compose.remote.core.operations.layout.managers.BoxLayout
import androidx.compose.remote.core.operations.layout.managers.ColumnLayout
import androidx.compose.remote.core.operations.layout.managers.LayoutManager
import androidx.compose.remote.core.operations.layout.managers.RowLayout
import androidx.compose.remote.core.operations.utilities.AnimatedFloatExpression
import androidx.compose.remote.core.testing.HeadlessRemoteContext
import androidx.compose.remote.core.testing.SoftwareRasterPaintContext
import androidx.compose.remote.creation.RemoteComposeContext
import androidx.compose.remote.creation.modifiers.RecordingModifier
import com.google.common.truth.Truth.assertWithMessage
import java.io.ByteArrayInputStream
import org.junit.Test

/**
 * Plays documents shaped like the two that regressed when [LayoutManager.COMPOSITIONAL_MEASURE]
 * became the default, under the previous default policy (v4) and under v5, and requires identical
 * layout hierarchies on every frame — including the first one and the frame after a host-driven
 * variable change. Runs headless with [SoftwareRasterPaintContext], whose text metrics scale with
 * the font size.
 *
 * - [weatherPanel_v4AndV5LayoutIdentically] (b/594293995): a fixed-width column of exact rows whose
 *   texts sit in exact boxes (nested tight relayout boundaries). The texts' colour is an expression
 *   of a host variable; when the host changes it, every text invalidates itself
 *   ([androidx.compose.remote.core.operations.layout.managers.CoreText] re-measures on colour
 *   change), queuing the column (title text) before the exact boxes. Without aosp/4505173 the
 *   column's layout cleared the boxes' `mNeedsMeasure`, they were skipped, and the rows kept a
 *   stale layout for good.
 * - [progressCard_v4AndV5LayoutIdentically] (b/594295306): a two-level expression chain — the
 *   padded column owns `contentWidth = cardWidth - padding` and each track owns `fill =
 *   contentWidth * fraction` — drives the fill boxes' width, and the card is played wider than
 *   declared so the published width changes at the first measure. Without aosp/4503514 a
 *   container's expressions ran after its children were measured, so the fills were stale on the
 *   first frame.
 */
class MeasurePolicyParityTest {

    /**
     * [SoftwareRasterPaintContext] text metrics without its text rasterisation: the layouts are
     * compared, not the pixels, and drawing glyphs would need AWT fonts, which CI hosts lack.
     */
    private class LayoutOnlyPaintContext(ctx: RemoteContext, width: Int, height: Int) :
        SoftwareRasterPaintContext(ctx, width, height) {
        override fun drawTextRun(
            textID: Int,
            start: Int,
            end: Int,
            contextStart: Int,
            contextEnd: Int,
            x: Float,
            y: Float,
            rtl: Boolean,
        ) {}
    }

    private class Played(val ctx: HeadlessRemoteContext, val doc: CoreDocument) {
        val frames = ArrayList<List<String>>()

        fun frame() {
            doc.paint(ctx, Theme.UNSPECIFIED)
            frames.add(doc.displayHierarchy().lines().filter { it.isNotBlank() })
        }
    }

    private fun document(
        width: Int,
        height: Int,
        content: RemoteComposeContext.() -> Unit,
    ): ByteArray {
        val writer =
            RemoteComposeContext(
                    width,
                    height,
                    "parity",
                    API_LEVEL,
                    RcProfiles.PROFILE_ANDROIDX or RcProfiles.PROFILE_EXPERIMENTAL,
                    RcPlatformServices.None,
                ) {
                    root { content() }
                }
                .writer
        return writer.encodeToByteArray()
    }

    private fun play(bytes: ByteArray, measureVersion: Int, width: Int, height: Int): Played {
        val doc = CoreDocument()
        doc.initFromBuffer(RemoteComposeBuffer.fromInputStream(ByteArrayInputStream(bytes)))
        doc.setMeasureVersion(measureVersion)
        val ctx = HeadlessRemoteContext()
        ctx.setDocument(doc)
        ctx.setAnimationEnabled(false)
        ctx.setDensity(1f)
        ctx.paintContext = LayoutOnlyPaintContext(ctx, width, height)
        ctx.mWidth = width.toFloat()
        ctx.mHeight = height.toFloat()
        doc.initializeContext(ctx)
        ctx.loadFloat(RemoteContext.ID_WINDOW_WIDTH, width.toFloat())
        ctx.loadFloat(RemoteContext.ID_WINDOW_HEIGHT, height.toFloat())
        doc.measure(ctx, 0f, width.toFloat(), 0f, height.toFloat())
        val played = Played(ctx, doc)
        played.frame()
        return played
    }

    private fun assertSameFrames(name: String, v4: Played, v5: Played) {
        assertWithMessage("$name frame count").that(v5.frames.size).isEqualTo(v4.frames.size)
        for (f in v4.frames.indices) {
            val a = v4.frames[f]
            val b = v5.frames[f]
            val firstDiff = a.indices.firstOrNull { a[it] != b.getOrNull(it) }
            assertWithMessage(
                    "$name frame $f: v4 and v5 layouts differ, first at line $firstDiff:\n" +
                        "  v4: ${firstDiff?.let { a[it] }}\n  v5: ${firstDiff?.let { b.getOrNull(it) }}"
                )
                .that(b)
                .isEqualTo(a)
        }
    }

    // ---------------------------------------------------------------- weather panel

    private var weatherToneId = -1
    private var weatherScaleId = -1
    private var weatherTitleId = -1

    private fun weatherPanel(): ByteArray =
        document(WEATHER_WIDTH, WEATHER_HEIGHT) {
            // Text colour tweens between two greys on a host variable (the real document's
            // theme-dependent colours): changing it makes every text re-measure. The row texts'
            // font size additionally follows a host scale, so their size really changes.
            weatherToneId = addFloat(0f)
            weatherScaleId = addFloat(36f)
            weatherTitleId = textCreateId("Daily forecast")
            val fontSize = Utils.asNan(weatherScaleId)
            val textColor =
                addColorExpression(
                        0xFF202124.toInt(),
                        0xFF5F6368.toInt(),
                        Utils.asNan(weatherToneId),
                    )
                    .toInt()
            // Exact in both dimensions: the panel is a tight relayout boundary, as is each of
            // the exact boxes holding the row texts, with the (clean) exact rows in between.
            column(
                RecordingModifier().width(824f).height(440f).padding(28, 28, 28, 28),
                ColumnLayout.START,
                ColumnLayout.TOP,
            ) {
                // Constant font size; the host later swaps the title for one of the same length,
                // so it re-measures to the same size and the column hands its rows the same
                // constraints as before.
                text(
                    weatherTitleId,
                    RecordingModifier().width(704f),
                    colorId = textColor,
                    fontSize = 30f,
                )
                spacer(1f, 16f)
                forecastRow(textColor, fontSize, "Thu", "Sunny", "54\u00b0", "68\u00b0", 0.2f, 0.7f)
                spacer(1f, 8f)
                forecastRow(
                    textColor,
                    fontSize,
                    "Fri",
                    "Rain \u00b7 70%",
                    "50\u00b0",
                    "61\u00b0",
                    0.0f,
                    0.5f,
                )
                spacer(1f, 8f)
                forecastRow(
                    textColor,
                    fontSize,
                    "Sat",
                    "Cloudy \u00b7 25%",
                    "52\u00b0",
                    "64\u00b0",
                    0.1f,
                    0.6f,
                )
                spacer(1f, 8f)
                forecastRow(
                    textColor,
                    fontSize,
                    "Sun",
                    "Partly cloudy",
                    "56\u00b0",
                    "72\u00b0",
                    0.3f,
                    1.0f,
                )
            }
        }

    private fun RemoteComposeContext.spacer(w: Float, h: Float) {
        box(RecordingModifier().width(w).height(h)) {}
    }

    private fun RemoteComposeContext.forecastRow(
        textColor: Int,
        fontSize: Float,
        day: String,
        condition: String,
        low: String,
        high: String,
        barStart: Float,
        barEnd: Float,
    ) {
        row(RecordingModifier().width(704f).height(72f), RowLayout.START, RowLayout.CENTER) {
            box(RecordingModifier().width(104f).height(72f), BoxLayout.START, BoxLayout.CENTER) {
                text(
                    textCreateId(day),
                    RecordingModifier().width(104f),
                    colorId = textColor,
                    fontSize = fontSize,
                )
            }
            spacer(12f, 1f)
            box(RecordingModifier().width(36f).height(36f).background(0xFF444444.toInt())) {}
            spacer(16f, 1f)
            box(RecordingModifier().height(72f), BoxLayout.START, BoxLayout.CENTER) {
                text(textCreateId(condition), colorId = textColor, fontSize = fontSize)
            }
            spacer(16f, 1f)
            box(RecordingModifier().width(76f).height(72f), BoxLayout.END, BoxLayout.CENTER) {
                text(
                    textCreateId(low),
                    RecordingModifier().width(76f),
                    colorId = textColor,
                    fontSize = fontSize,
                )
            }
            spacer(12f, 1f)
            box(RecordingModifier().width(128f).height(8f).background(0xFFE0E3EC.toInt())) {
                box(
                    RecordingModifier()
                        .padding((128f * barStart).toInt(), 0, 0, 0)
                        .width(128f * (barEnd - barStart))
                        .height(8f)
                        .background(0xFF4A5FA8.toInt())
                ) {}
            }
            spacer(12f, 1f)
            box(RecordingModifier().width(76f).height(72f), BoxLayout.END, BoxLayout.CENTER) {
                text(
                    textCreateId(high),
                    RecordingModifier().width(76f),
                    colorId = textColor,
                    fontSize = fontSize,
                )
            }
        }
    }

    @Test
    fun weatherPanel_v4AndV5LayoutIdentically() {
        val bytes = weatherPanel()
        val runs =
            listOf(LayoutManager.ENFORCE_CONSTRAINTS, LayoutManager.COMPOSITIONAL_MEASURE).map {
                version ->
                val played = play(bytes, version, WEATHER_WIDTH, WEATHER_HEIGHT)
                // The host updates the title (same length) and the rows' text scale: every
                // text re-measures on the next frame, the title to the same size and the row
                // texts to a bigger one.
                played.ctx.loadText(weatherTitleId, "Daily outlook!")
                played.ctx.loadFloat(weatherScaleId, 40f)
                repeat(4) { played.frame() }
                played
            }
        assertSameFrames("weather panel", runs[0], runs[1])
    }

    // ---------------------------------------------------------------- progress card

    private fun progressCard(): ByteArray =
        // Declared narrower than it is played: the card's published width changes at the first
        // measure (as on a device whose width differs from the document's intrinsic size), which
        // is what makes the expressions depending on it stale.
        document(PROGRESS_DECLARED_WIDTH, PROGRESS_HEIGHT) {
            column(RecordingModifier().fillMaxWidth(), ColumnLayout.START, ColumnLayout.TOP) {
                val columnWidth = addComponentWidthValue()
                column(
                    RecordingModifier().padding(40, 40, 40, 40),
                    ColumnLayout.START,
                    ColumnLayout.TOP,
                ) {
                    // Owned by this intermediate column (which has no ComponentValue of its own):
                    // the content width the tracks derive their fill from.
                    val contentWidth =
                        floatExpression(columnWidth, 80f, AnimatedFloatExpression.SUB)
                    for ((label, fraction, color) in
                        listOf(
                            Triple("65 / 94 achieved", 0.69f, 0xFFFBBC04.toInt()),
                            Triple("12 / 40 achieved", 0.30f, 0xFF34A853.toInt()),
                            Triple("88 / 100 achieved", 0.88f, 0xFF4285F4.toInt()),
                        )) {
                        progressTrack(contentWidth, label, fraction, color)
                        spacer(1f, 24f)
                    }
                }
            }
        }

    private fun RemoteComposeContext.progressTrack(
        contentWidth: Float,
        label: String,
        fraction: Float,
        color: Int,
    ) {
        column(RecordingModifier(), ColumnLayout.START, ColumnLayout.TOP) {
            box(
                RecordingModifier().height(20f).fillMaxWidth().background(0xFFE8EAED.toInt()),
                BoxLayout.START,
                BoxLayout.TOP,
            ) {
                // Owned by the track box: fill = contentWidth * fraction
                val fill = floatExpression(contentWidth, fraction, AnimatedFloatExpression.MUL)
                box(RecordingModifier().width(fill).height(20f).background(color)) {}
            }
            spacer(1f, 8f)
            text(textCreateId(label), fontSize = 28f)
        }
    }

    @Test
    fun progressCard_v4AndV5LayoutIdentically() {
        val bytes = progressCard()
        val runs =
            listOf(LayoutManager.ENFORCE_CONSTRAINTS, LayoutManager.COMPOSITIONAL_MEASURE).map {
                version ->
                val played = play(bytes, version, PROGRESS_WIDTH, PROGRESS_HEIGHT)
                repeat(2) { played.frame() }
                played
            }
        assertSameFrames("progress card", runs[0], runs[1])
    }

    private companion object {
        const val API_LEVEL = 7
        const val WEATHER_WIDTH = 1000
        const val WEATHER_HEIGHT = 900
        const val PROGRESS_DECLARED_WIDTH = 600
        const val PROGRESS_WIDTH = 1080
        const val PROGRESS_HEIGHT = 600
    }
}
