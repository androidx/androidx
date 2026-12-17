/*
 * Copyright (C) 2026 The Android Open Source Project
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

package androidx.ink.authoring.internal

import androidx.ink.brush.ExperimentalInkBarrelTwistApi
import androidx.ink.strokes.StrokeInput
import com.google.common.truth.Correspondence

/** A [Correspondence] for fuzzy matching of a [StrokeInput]. */
@OptIn(ExperimentalInkBarrelTwistApi::class)
fun strokeInputNearEqual(tolerance: Double = 0.001): Correspondence<StrokeInput, StrokeInput> =
    Correspondence.from(
        { actual: StrokeInput?, expected: StrokeInput? ->
            if (expected == null || actual == null) return@from actual == expected
            val floatTolerance = Correspondence.tolerance(tolerance)
            floatTolerance.compare(actual.x, expected.x) &&
                floatTolerance.compare(actual.y, expected.y) &&
                actual.elapsedTimeMillis == expected.elapsedTimeMillis &&
                actual.toolType == expected.toolType &&
                floatTolerance.compare(actual.pressure, expected.pressure) &&
                floatTolerance.compare(actual.tiltRadians, expected.tiltRadians) &&
                floatTolerance.compare(actual.orientationRadians, expected.orientationRadians) &&
                floatTolerance.compare(
                    actual.getBarrelTwistRadians(),
                    expected.getBarrelTwistRadians(),
                )
        },
        "is approximately equal to",
    )

/** Like [MutableMap.computeIfAbsent], but available on all API levels. */
fun <K, V> MutableMap<K, V>.calculateIfAbsent(key: K, mappingFunction: (K) -> V): V {
    return get(key) ?: mappingFunction(key).also { put(key, it) }
}
