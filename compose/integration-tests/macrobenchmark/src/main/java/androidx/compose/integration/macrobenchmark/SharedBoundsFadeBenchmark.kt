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

package androidx.compose.integration.macrobenchmark

import android.content.Intent
import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.ExperimentalMetricApi
import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.MemoryUsageMetric
import androidx.benchmark.macro.Metric
import androidx.benchmark.macro.TraceMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.benchmark.traceprocessor.ExperimentalTraceProcessorApi
import androidx.benchmark.traceprocessor.TraceProcessor
import androidx.benchmark.traceprocessor.processNameLikePkg
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until
import androidx.testutils.findObjectOrThrow
import androidx.testutils.waitForComposeIdleOrThrow
import androidx.testutils.waitOrThrow
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/**
 * Cost of the `sharedBounds` crossfade during a container transform.
 *
 * Drives `SharedBoundsFadeActivity` list -> detail -> list and reports frame timing, RenderThread
 * and GPU slices from the trace, and memory. `content` is `image` (one draw call) or `page` (a
 * detail page with text, shapes, images). `fadeOnScaleLayer` sets
 * `ComposeAnimationFlags.isSharedBoundsFadeOnScaleLayerEnabled` in the target. `resizeMode` is
 * `scaleToBounds` or `remeasureToBounds`. The flag only changes `scaleToBounds`, so
 * `remeasureToBounds` runs with the flag off only.
 *
 * Each iteration starts a new process. Timing metrics include the cold first transition.
 */
@OptIn(ExperimentalMetricApi::class)
@RunWith(Parameterized::class)
class SharedBoundsFadeBenchmark(
    private val content: String,
    private val fadeOnScaleLayer: Boolean,
    private val resizeMode: String,
) {

    @get:Rule val benchmarkRule = MacrobenchmarkRule()

    @Test
    fun containerTransform() {
        benchmarkRule.measureRepeated(
            packageName = PackageName,
            metrics = listOf(FrameTimingMetric(), RenderThreadMetric()) + memoryMetrics(),
            compilationMode = CompilationMode.Full(),
            iterations = 8,
            setupBlock = {
                // A new process per iteration, so memory from earlier iterations isn't measured.
                killProcess()
                val intent =
                    Intent().apply {
                        action = Action
                        putExtra(ContentExtra, content)
                        putExtra(FadeOnScaleLayerExtra, fadeOnScaleLayer)
                        putExtra(ResizeModeExtra, resizeMode)
                    }
                startActivityAndWait(intent)
                device.findObjectOrThrow(By.desc(ToggleDescription), 5000)
                // Keep startup work out of the measured trace.
                device.waitForComposeIdleOrThrow(5000)
            },
        ) {
            // Four transitions per iteration: list -> detail -> list -> detail -> list.
            repeat(4) {
                device.findObjectOrThrow(By.desc(ToggleDescription), 5000).click()
                device.waitOrThrow(Until.hasObject(By.desc(ComposeBusy)), 2000)
                device.waitForComposeIdleOrThrow(5000)
            }
        }
    }

    /**
     * Peak and end-of-iteration memory. On Tensor devices, GPU scratch surfaces show up in
     * `RssFile`.
     */
    private fun memoryMetrics(): List<Metric> {
        val subMetrics =
            listOf(
                MemoryUsageMetric.SubMetric.RssFile,
                MemoryUsageMetric.SubMetric.RssAnon,
                MemoryUsageMetric.SubMetric.Gpu,
            )
        return listOf(
            MemoryUsageMetric(mode = MemoryUsageMetric.Mode.Max, subMetrics = subMetrics),
            MemoryUsageMetric(mode = MemoryUsageMetric.Mode.Last, subMetrics = subMetrics),
        )
    }

    companion object {
        private const val PackageName = "androidx.compose.integration.macrobenchmark.target"
        private const val Action =
            "androidx.compose.integration.macrobenchmark.target.SHARED_BOUNDS_FADE_ACTIVITY"
        const val ToggleDescription = "toggle-shared-bounds"
        const val ComposeBusy = "COMPOSE-BUSY"
        private const val ContentExtra = "content"
        private const val FadeOnScaleLayerExtra = "fadeOnScaleLayer"
        private const val ResizeModeExtra = "resizeMode"
        private const val ContentImage = "image"
        private const val ContentPage = "page"
        private const val ResizeScale = "scaleToBounds"
        private const val ResizeRemeasure = "remeasureToBounds"

        @Parameterized.Parameters(name = "content={0},fadeOnScaleLayer={1},resizeMode={2}")
        @JvmStatic
        fun parameters(): List<Array<Any>> =
            listOf(ContentImage, ContentPage).flatMap { content ->
                listOf(
                    arrayOf<Any>(content, false, ResizeScale),
                    arrayOf<Any>(content, true, ResizeScale),
                    // The flag is a no-op for remeasureToBounds. One arm is enough.
                    arrayOf<Any>(content, false, ResizeRemeasure),
                )
            }
    }
}

/**
 * RenderThread and GPU work of the target process, per iteration.
 * - `drawFrameCount`, `drawFrameSumMs`, `drawFrameAvgMs`: HWUI `DrawFrames*` slices on
 *   RenderThread. CPU time to record and submit GPU work.
 * - `gpuCompletionSumMs`, `gpuCompletionAvgMs`: `waiting for GPU completion*` slices on HWUI's `GPU
 *   completion` thread. A proxy for GPU time per frame.
 * - `saveLayerCount`: Skia `saveLayer` slices on RenderThread.
 * - `flushLayersCount`, `flushLayersSumMs`: HWUI `flush layers` slices. One per frame that rendered
 *   at least one offscreen layer.
 */
@OptIn(ExperimentalMetricApi::class, ExperimentalTraceProcessorApi::class)
class RenderThreadMetric : TraceMetric() {
    override fun getMeasurements(
        captureInfo: CaptureInfo,
        traceSession: TraceProcessor.Session,
    ): List<Measurement> {
        val pkg = captureInfo.targetPackageName

        fun agg(threadLike: String, nameLike: String): Triple<Long, Double, Double> {
            val row =
                traceSession
                    .query(
                        """
                        SELECT COUNT(*) AS cnt,
                            CAST(COALESCE(SUM(slice.dur), 0) AS REAL) AS sum
                        FROM slice
                            INNER JOIN thread_track ON slice.track_id = thread_track.id
                            INNER JOIN thread USING(utid)
                            INNER JOIN process USING(upid)
                        WHERE ${processNameLikePkg(pkg)}
                            AND thread.name LIKE '$threadLike'
                            AND slice.name LIKE '$nameLike'
                            AND slice.dur > 0
                        """
                            .trimIndent()
                    )
                    .first()
            val cnt = row.long("cnt")
            val sumMs = row.double("sum") / 1_000_000.0
            return Triple(cnt, sumMs, if (cnt > 0) sumMs / cnt else 0.0)
        }

        val draw = agg("RenderThread", "DrawFrame%")
        val gpu = agg("GPU completion", "waiting for GPU completion%")
        val saveLayer = agg("RenderThread", "%aveLayer%")
        val flushLayers = agg("RenderThread", "flush layers")

        return listOf(
            Measurement("drawFrameCount", draw.first.toDouble()),
            Measurement("drawFrameSumMs", draw.second),
            Measurement("drawFrameAvgMs", draw.third),
            Measurement("gpuCompletionSumMs", gpu.second),
            Measurement("gpuCompletionAvgMs", gpu.third),
            Measurement("saveLayerCount", saveLayer.first.toDouble()),
            Measurement("flushLayersCount", flushLayers.first.toDouble()),
            Measurement("flushLayersSumMs", flushLayers.second),
        )
    }
}
