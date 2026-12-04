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
 * Measures frame drops while the feed scrolls, as production apps count them: the vsyncs on which
 * the main thread started no frame, which the feed records in trace counters as it scrolls (see
 * `FeedScrollTracing`).
 * - `frameDropsPerMinute`: the skipped vsyncs per minute of scrolling.
 * - `largeFrameDropsPerMinute`: the frames that skipped a 15th of a second or more of vsyncs per
 *   minute of scrolling, counted in units of that length, so that a 100ms hang weighs more than a
 *   70ms one.
 * - `goodScrollPercent`: the scrolls without frame drops, out of all scrolls. This counts drops at
 *   60Hz whatever the refresh rate, as production apps compare scrolls across devices: a frame
 *   counts as a drop when it skipped a 60th of a second or more, so that at 120Hz a single skipped
 *   vsync doesn't count.
 *
 * A minute of scrolling is counted in vsyncs too: each frame and the vsyncs it skipped, without the
 * first frame of each scroll.
 */
@OptIn(ExperimentalMetricApi::class)
internal class FrameDropMetric : TraceMetric() {
    override fun getMeasurements(
        captureInfo: CaptureInfo,
        traceSession: TraceProcessor.Session,
    ): List<Measurement> {
        val process = processNameLikePkg(captureInfo.targetPackageName)
        val row =
            traceSession
                .query(
                    """
                    WITH samples AS (
                      SELECT c.ts, c.value, t.name FROM counter c
                      JOIN process_counter_track t ON c.track_id = t.id
                      JOIN process USING (upid)
                      WHERE $process AND t.name IN (
                        'FeedSkippedFrames', 'FeedFrameIntervalNanos', 'FeedLargeFrameDropFrames'
                      )
                    ),
                    -- Each frame, with the vsync period and large drop length of its scroll, which
                    -- are set as the scroll starts.
                    frames AS (
                      SELECT f.ts, f.value AS skipped,
                        (SELECT i.value FROM samples i
                         WHERE i.name = 'FeedFrameIntervalNanos' AND i.ts <= f.ts
                         ORDER BY i.ts DESC LIMIT 1) AS interval,
                        (SELECT l.value FROM samples l
                         WHERE l.name = 'FeedLargeFrameDropFrames' AND l.ts <= f.ts
                         ORDER BY l.ts DESC LIMIT 1) AS large_drop
                      FROM samples f WHERE f.name = 'FeedSkippedFrames'
                    ),
                    -- Each scroll's frames that skipped a 60th of a second or more. Rounded, so
                    -- that the vsync period, a whole number of nanoseconds, doesn't make a skipped
                    -- vsync at 60Hz fall just short of it.
                    scrolls AS (
                      SELECT
                        (SELECT COUNT(*) FROM frames f
                         WHERE f.ts BETWEEN s.ts AND s.ts + s.dur
                           AND ROUND(f.skipped * f.interval * 60 / 1e9, 2) >= 1) AS drops
                      FROM slice s
                      JOIN process_track pt ON s.track_id = pt.id
                      JOIN process USING (upid)
                      WHERE $process AND s.name = 'FeedScrolling' AND s.dur > 0
                    )
                    -- REAL results, as Row.double() doesn't read integers.
                    SELECT
                      IFNULL(SUM((skipped + 1) * interval), 0.0) AS scroll_ns,
                      IFNULL(SUM(skipped), 0.0) AS drops,
                      IFNULL(SUM(IIF(skipped >= large_drop, skipped / large_drop, 0.0)), 0.0)
                        AS large_drops,
                      (SELECT TOTAL(1) FROM scrolls) AS scrolls,
                      (SELECT TOTAL(IIF(drops = 0, 1, 0)) FROM scrolls) AS good_scrolls
                    FROM frames
                    """
                        .trimIndent()
                )
                .toList()
                .single()
        val scrollMinutes = row.double("scroll_ns") / NanosPerMinute
        val scrolls = row.double("scrolls")
        if (scrollMinutes <= 0 || scrolls <= 0) {
            return emptyList()
        }
        return listOf(
            Measurement("frameDropsPerMinute", row.double("drops") / scrollMinutes),
            Measurement("largeFrameDropsPerMinute", row.double("large_drops") / scrollMinutes),
            Measurement("goodScrollPercent", 100 * row.double("good_scrolls") / scrolls),
        )
    }

    private companion object {
        const val NanosPerMinute = 60_000_000_000.0
    }
}
