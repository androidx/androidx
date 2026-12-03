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

package androidx.xr.testutils

/** Maps a normalized time progression in `[0.0, 1.0]` to an interpolated animation fraction. */
public fun interface XrEasing {
    /** Transforms the normalized progress [fraction] into an eased fraction. */
    public fun transform(fraction: Float): Float

    public companion object {
        /** Returns the input fraction unchanged. */
        @JvmField public val Linear: XrEasing = XrEasing { fraction -> fraction }

        /** Applies a standard fast-out, slow-in cubic Bezier curve (`(0.4, 0.0, 0.2, 1.0)`). */
        @JvmField public val FastOutSlowIn: XrEasing = cubicBezier(0.4f, 0.0f, 0.2f, 1.0f)

        internal fun cubicBezier(x1: Float, y1: Float, x2: Float, y2: Float): XrEasing =
            XrEasing { fraction ->
                when {
                    fraction <= 0f -> 0f
                    fraction >= 1f -> 1f
                    else -> {
                        var lo = 0f
                        var hi = 1f
                        repeat(24) {
                            val mid = (lo + hi) * 0.5f
                            if (evaluateCubic(mid, x1, x2) < fraction) {
                                lo = mid
                            } else {
                                hi = mid
                            }
                        }
                        evaluateCubic((lo + hi) * 0.5f, y1, y2)
                    }
                }
            }

        private fun evaluateCubic(t: Float, p1: Float, p2: Float): Float =
            (((1f - 3f * p2 + 3f * p1) * t + (3f * p2 - 6f * p1)) * t + 3f * p1) * t
    }
}
