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

package androidx.compose.integration.hero.socialfeed.implementation

/**
 * Values at given percentiles, interpolated linearly in between, and kept at the first and last
 * values below and above them.
 */
internal class Percentiles(vararg valueAtPercentile: Pair<Double, Double>) {
    private val points = valueAtPercentile.toList()

    fun at(percentile: Double): Double {
        val above = points.indexOfFirst { it.first >= percentile }
        if (above == -1) {
            return points.last().second
        }
        if (above == 0) {
            return points.first().second
        }
        val (lowPercentile, low) = points[above - 1]
        val (highPercentile, high) = points[above]
        return low + (percentile - lowPercentile) / (highPercentile - lowPercentile) * (high - low)
    }
}
