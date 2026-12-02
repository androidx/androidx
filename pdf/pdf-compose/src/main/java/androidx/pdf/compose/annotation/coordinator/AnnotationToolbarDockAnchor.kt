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

package androidx.pdf.compose.annotation.coordinator

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.dimensionResource
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import androidx.pdf.R
import androidx.pdf.compose.annotation.toolbar.AnnotationToolbar

/**
 * Dashed drop-zone indicator shown along a dock edge while the [AnnotationToolbar] is being dragged
 * inside an [AnnotationToolbarCoordinator].
 *
 * Visual tokens (corner radius, stroke widths, dash pattern, alphas, and colors) are read from
 * `pdf-viewer` resources so the View and Compose coordinators share a single source of truth.
 *
 * @param isActive Lambda returning whether this anchor is the closest drop target to the dragged
 *   toolbar. Read during the draw phase to avoid recomposition when the active anchor changes.
 * @param modifier The [Modifier] providing the anchor's size and placement.
 * @param colorContext Context whose theme is used to resolve the anchor color resources.
 */
@Composable
internal fun AnnotationToolbarDockAnchor(
    isActive: () -> Boolean,
    modifier: Modifier = Modifier,
    colorContext: Context = LocalContext.current,
) {
    val cornerRadius = dimensionResource(R.dimen.toolbar_anchor_corner_radius)
    val strokeWidth = dimensionResource(R.dimen.toolbar_anchor_stroke_width)
    val dashWidth = dimensionResource(R.dimen.toolbar_anchor_stroke_dash_width)
    val dashGap = dimensionResource(R.dimen.toolbar_anchor_stroke_dash_gap)
    val resources = LocalResources.current
    val activeAlpha =
        remember(resources) {
            ResourcesCompat.getFloat(resources, R.dimen.toolbar_anchor_alpha_active)
        }
    val inactiveAlpha =
        remember(resources) {
            ResourcesCompat.getFloat(resources, R.dimen.toolbar_anchor_alpha_inactive)
        }
    val configuration = LocalConfiguration.current
    val fillColor =
        remember(colorContext, configuration) {
            Color(ContextCompat.getColor(colorContext, R.color.toolbar_anchor_fill_color))
        }
    val strokeColor =
        remember(colorContext, configuration) {
            Color(ContextCompat.getColor(colorContext, R.color.toolbar_anchor_stroke_color))
        }

    Box(
        modifier.drawWithCache {
            val radius = CornerRadius(cornerRadius.toPx())
            val strokePx = strokeWidth.toPx()
            val strokeTopLeft = Offset(strokePx / 2f, strokePx / 2f)
            val strokeSize = Size(size.width - strokePx, size.height - strokePx)
            val stroke =
                Stroke(
                    width = strokePx,
                    pathEffect =
                        PathEffect.dashPathEffect(floatArrayOf(dashWidth.toPx(), dashGap.toPx())),
                )
            onDrawBehind {
                val alpha = if (isActive()) activeAlpha else inactiveAlpha
                drawRoundRect(color = fillColor, cornerRadius = radius, alpha = alpha)
                drawRoundRect(
                    color = strokeColor,
                    topLeft = strokeTopLeft,
                    size = strokeSize,
                    cornerRadius = radius,
                    alpha = alpha,
                    style = stroke,
                )
            }
        }
    )
}
