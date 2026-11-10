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
 * Measures the main thread time spent showing the feed's items while it scrolls: creating,
 * composing and binding them, applying their changes and running their effects, measuring and
 * laying them out, by Compose and by RecyclerView, also in their prefetch, and the frames'
 * animation work, which scrolls a flinging feed and runs the items' animations and videos. The
 * simulated app work that binding an item does (`SimulatedAppWork`) isn't counted, as it isn't the
 * cost of showing it, and neither is requesting the next vsync, which the frame's first animation
 * callback does once per frame whatever the feed shows.
 * - `itemMainThreadMsPerSecond`: per second of scrolling.
 * - `itemFrameWorkMs`: the work in each frame of the scrolls, 0 for frames without any, as samples,
 *   so that the results report percentiles over the frames of every iteration. Showing new items
 *   dominates the slowest frames.
 *
 * Unlike frame metrics, it shows that cost also on devices fast enough to absorb it within their
 * frames, where it would make slower devices drop frames.
 */
@OptIn(ExperimentalMetricApi::class)
internal class ItemMainThreadWorkMetric : TraceMetric() {
    override fun getMeasurements(
        captureInfo: CaptureInfo,
        traceSession: TraceProcessor.Session,
    ): List<Measurement> {
        val process = processNameLikePkg(captureInfo.targetPackageName)
        val scrolls =
            traceSession
                .query(
                    """
                    SELECT s.ts AS ts, s.ts + s.dur AS end_ts FROM slice s
                    JOIN process_track pt ON s.track_id = pt.id
                    JOIN process USING (upid)
                    WHERE $process AND s.name = 'FeedScrolling' AND s.dur > 0
                    """
                        .trimIndent()
                )
                .map { it.long("ts") to it.long("end_ts") }
                .toList()
        val seconds = scrolls.sumOf { (start, end) -> end - start } / 1_000_000_000.0
        if (seconds <= 0) {
            return emptyList()
        }
        fun inScrolls(ts: Long) = scrolls.any { (start, end) -> ts in start..end }
        // The frames that overlap a scroll, as its first one already runs when it starts.
        val scrollFrames =
            traceSession
                .query(
                    """
                    SELECT s.id AS id, s.ts AS ts, s.ts + s.dur AS end_ts FROM slice s
                    JOIN thread_track tt ON s.track_id = tt.id
                    JOIN thread t USING (utid)
                    JOIN process USING (upid)
                    WHERE $process AND t.tid = process.pid AND s.depth = 0
                      AND s.name LIKE 'Choreographer#doFrame%'
                    """
                        .trimIndent()
                )
                .filter { frame ->
                    scrolls.any { (start, end) ->
                        frame.long("ts") < end && frame.long("end_ts") > start
                    }
                }
                .map { it.long("id") }
                .toSet()
        if (scrollFrames.isEmpty()) {
            return emptyList()
        }
        fun isItemWork(slice: String) =
            "($slice.name IN (${SectionNames.joinToString { "'$it'" }})" +
                SectionPrefixes.joinToString("") { " OR $slice.name LIKE '$it%'" } +
                ")"
        fun isExcluded(slice: String) = "$slice.name IN (${ExcludedNames.joinToString { "'$it'" }})"
        // Sections nested in another one are counted once, with the outer one, and assigned to the
        // frame they are in, if any. Excluded slices are subtracted once, also when nested.
        val sections =
            traceSession
                .query(
                    """
                    SELECT s.ts AS ts, s.dur - IFNULL((
                      SELECT SUM(d.dur) FROM descendant_slice(s.id) d
                      WHERE ${isExcluded("d")} AND NOT EXISTS (
                        SELECT 1 FROM ancestor_slice(d.id) a
                        WHERE a.depth > s.depth AND ${isExcluded("a")}
                      )
                    ), 0) AS dur, IFNULL((
                      SELECT a.id FROM ancestor_slice(s.id) a
                      WHERE a.depth = 0 AND a.name LIKE 'Choreographer#doFrame%'
                    ), -1) AS frame
                    FROM slice s
                    JOIN thread_track tt ON s.track_id = tt.id
                    JOIN thread t USING (utid)
                    JOIN process USING (upid)
                    WHERE $process
                      AND t.tid = process.pid
                      AND ${isItemWork("s")}
                      AND NOT EXISTS (SELECT 1 FROM ancestor_slice(s.id) a WHERE ${isItemWork("a")})
                    """
                        .trimIndent()
                )
                .map { Triple(it.long("frame"), it.long("ts"), it.long("dur")) }
                .filter { (frame, ts, _) ->
                    if (frame >= 0) frame in scrollFrames else inScrolls(ts)
                }
                .map { (frame, _, dur) -> frame to dur }
                .toList()
        val totalMs = sections.sumOf { it.second } / 1_000_000.0
        val perFrame =
            sections
                .filter { it.first >= 0 }
                .groupBy { it.first }
                .map { (_, work) -> work.sumOf { it.second } / 1_000_000.0 }
        // Frames without item work count as 0.
        val samples = perFrame + List((scrollFrames.size - perFrame.size).coerceAtLeast(0)) { 0.0 }
        return listOf(
            Measurement("itemMainThreadMsPerSecond", totalMs / seconds),
            Measurement("itemFrameWorkMs", samples),
        )
    }

    private companion object {
        val SectionNames =
            listOf(
                // The frame's animation callbacks, which run Compose's frame clock
                // (`Recomposer:animation`) and View animations, and scroll a flinging LazyColumn.
                "animation",
                // Compose.
                "Compose:recompose",
                "Compose:applyChanges",
                // Run after applying changes, not inside it.
                "Compose:onRemembered",
                "Compose:onForgotten",
                "Compose:sideeffects",
                "compose:lazy:prefetch:compose",
                "compose:lazy:prefetch:measure",
                "compose:lazy:prefetch:apply",
                "AndroidOwner:measureAndLayout",
                "AndroidOwner:onMeasure",
                "AndroidOwner:onLayout",
                // RecyclerView.
                "RV Scroll",
                "RV OnLayout",
                "RV FullInvalidate",
                "RV PartialInvalidate",
                "RV Prefetch",
                "RV CreateView",
            )

        // RecyclerView names these after the type of the item.
        val SectionPrefixes = listOf("RV onCreateViewHolder", "RV onBindViewHolder")

        // Not the cost of showing items, though they run inside the sections above.
        val ExcludedNames =
            listOf(
                "SimulatedAppWork",
                // Includes its binder call to the display, about 0.1ms per frame.
                "Choreographer#scheduleVsyncLocked",
            )
    }
}
