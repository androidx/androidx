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

package androidx.compose.material3.internal

import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.util.fastCoerceAtLeast
import androidx.compose.ui.util.fastCoerceIn

// TODO(b/594290829): Candidate for upstreaming to androidx.compose.ui.unit or
// androidx.compose.foundation.layout once stabilized.
/**
 * Resolves child measurement [Constraints] by applying optional [Dp] size bounds ([minWidth],
 * [maxWidth], [minHeight], [maxHeight]) inside incoming [constraints].
 *
 * Mirrors only the clamping of `Modifier.sizeIn(...)`, not its parameter order: parameters here are
 * grouped by axis, so prefer named arguments.
 * - Any bound set to [Dp.Unspecified] is ignored (no additional constraint is applied on that
 *   bound).
 * - Negative finite bounds are clamped to `0`.
 * - [maxWidth]/[maxHeight] take precedence over [minWidth]/[minHeight] when `min > max`.
 * - [Dp.Infinity] on [maxWidth]/[maxHeight] applies no additional upper bound.
 * - [Dp.Infinity] on [minWidth]/[minHeight] applies no additional lower bound when the
 *   corresponding max bound is [Dp.Unspecified] or [Dp.Infinity], and is coerced to that max when
 *   it is finite.
 * - All resulting bounds are coerced within the incoming [constraints].
 */
internal fun Density.constrain(
    constraints: Constraints,
    minWidth: Dp = Dp.Unspecified,
    maxWidth: Dp = Dp.Unspecified,
    minHeight: Dp = Dp.Unspecified,
    maxHeight: Dp = Dp.Unspecified,
): Constraints {
    if (
        !minWidth.isSpecified &&
            !maxWidth.isSpecified &&
            !minHeight.isSpecified &&
            !maxHeight.isSpecified
    ) {
        return constraints
    }

    val styleMaxWidth =
        if (maxWidth.isSpecified) {
            maxWidth.roundToPx().fastCoerceAtLeast(0)
        } else {
            Constraints.Infinity
        }
    val styleMaxHeight =
        if (maxHeight.isSpecified) {
            maxHeight.roundToPx().fastCoerceAtLeast(0)
        } else {
            Constraints.Infinity
        }
    val styleMinWidth =
        if (minWidth.isSpecified) {
            minWidth.roundToPx().fastCoerceIn(0, styleMaxWidth).let {
                if (it != Constraints.Infinity) it else 0
            }
        } else {
            0
        }
    val styleMinHeight =
        if (minHeight.isSpecified) {
            minHeight.roundToPx().fastCoerceIn(0, styleMaxHeight).let {
                if (it != Constraints.Infinity) it else 0
            }
        } else {
            0
        }

    val incomingMinWidth = constraints.minWidth
    val incomingMaxWidth = constraints.maxWidth
    val incomingMinHeight = constraints.minHeight
    val incomingMaxHeight = constraints.maxHeight
    return Constraints(
        minWidth = styleMinWidth.fastCoerceIn(incomingMinWidth, incomingMaxWidth),
        maxWidth = styleMaxWidth.fastCoerceIn(incomingMinWidth, incomingMaxWidth),
        minHeight = styleMinHeight.fastCoerceIn(incomingMinHeight, incomingMaxHeight),
        maxHeight = styleMaxHeight.fastCoerceIn(incomingMinHeight, incomingMaxHeight),
    )
}
