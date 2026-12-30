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
package androidx.glance.adaptive.appwidget.templates.track

import androidx.glance.adaptive.core.templates.track.TrackTemplate

/**
 * Text the design shows in the Track template that [TrackTemplate] has no field for yet, so it is
 * the design's sample text for every app.
 */
// TODO: Delete this file once the template carries this text, so that apps can set and localize it.
internal object TrackHardcodedContent {

    /** Value in each of the last seven bars, or `null` for one too short to hold it. */
    private val BarValues: List<String?> = listOf(null, "7K", "9K", "12K", null, "10K", "14K")

    /** Label of the goal line. */
    const val GoalLabel: String = "10K GOAL"

    /** Height of the goal line, as a fraction of a full bar. */
    const val GoalFraction: Float = 0.83f

    /** Text at the bottom of the tallest cards. */
    const val Footer: String =
        "Averaging 1,240 more steps/day than last week. Keep up your momentum toward your 20K goal."

    /** Values in the last [barCount] bars. */
    fun barValues(barCount: Int): List<String?> = BarValues.takeLast(barCount)

    /** Caption of the average on a card that shows only the last [barCount] bars. */
    fun averageLabel(barCount: Int): String = "$barCount Day Avg"
}
