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

package androidx.compose.integration.hero.socialfeed.macrobenchmark

import androidx.benchmark.macro.ExperimentalMetricApi
import androidx.benchmark.macro.TraceMetric
import androidx.benchmark.traceprocessor.TraceProcessor
import androidx.benchmark.traceprocessor.processNameLikePkg

/**
 * Measures how images load as items are shown, like the image metrics of production apps, from the
 * trace counter of the images that became visible (`FeedImagesShown`) and the trace sections they
 * emit while they then show a placeholder (`FeedImagePlaceholder`):
 * - `imageReadyPercent`: the share of images already loaded when they became visible.
 * - `imageWaitMs`: how long each image waited to be shown, 0 for the ones that were ready, as
 *   samples, so that the results report percentiles over the images of every iteration.
 * - `imagesOver1sPercent`: the share of images that waited for more than a second.
 *
 * Items composed ahead of the scroll start loading their images earlier, so more are ready.
 */
@OptIn(ExperimentalMetricApi::class)
internal class ImageLoadMetric : TraceMetric() {
    override fun getMeasurements(
        captureInfo: CaptureInfo,
        traceSession: TraceProcessor.Session,
    ): List<Measurement> {
        val process = processNameLikePkg(captureInfo.targetPackageName)
        // The counter counts from the start of the process, so it also counts the images shown
        // before the trace starts, while the feed is set up: only its increases in the trace count.
        val shown =
            traceSession
                .query(
                    """
                    SELECT CAST(IFNULL(MAX(c.value) - MIN(c.value) + 1, 0) AS REAL) AS count
                    FROM counter c
                    JOIN process_counter_track t ON c.track_id = t.id
                    JOIN process USING (upid)
                    WHERE $process AND t.name = 'FeedImagesShown'
                    """
                        .trimIndent()
                )
                .toList()
                .single()
                .double("count")
                .toLong()
        if (shown == 0L) {
            return emptyList()
        }
        // A placeholder still showing when the trace ends lasted until then.
        val waits =
            traceSession
                .query(
                    """
                    SELECT IIF(s.dur < 0, trace_end() - s.ts, s.dur) AS dur FROM slice s
                    JOIN process_track pt ON s.track_id = pt.id
                    JOIN process USING (upid)
                    WHERE $process AND s.name = 'FeedImagePlaceholder'
                    """
                        .trimIndent()
                )
                .map { it.long("dur") / 1_000_000.0 }
                .toList()
        val readyCount = (shown - waits.size).coerceAtLeast(0).toInt()
        val allWaits = waits + List(readyCount) { 0.0 }
        return listOf(
            Measurement("imageReadyPercent", 100.0 * readyCount / shown),
            Measurement("imageWaitMs", allWaits),
            Measurement("imagesOver1sPercent", 100.0 * waits.count { it > 1000 } / shown),
        )
    }
}
