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

package androidx.glance.adaptive.appwidget.components.graph

import androidx.compose.remote.creation.compose.layout.RemoteComposable
import androidx.compose.remote.creation.compose.modifier.RemoteModifier
import androidx.compose.remote.creation.compose.state.RemoteColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.glance.adaptive.appwidget.components.RemoteComposeFonts
import androidx.glance.adaptive.appwidget.components.RemoteComposePalette
import androidx.glance.adaptive.appwidget.components.SlotText
import androidx.glance.adaptive.core.slots.Graph

/** Color of the bar at [index]: the accent color when it reached its goal. */
@Composable
@ReadOnlyComposable
internal fun Graph.barColor(index: Int): RemoteColor =
    if (isEmphasizedAt(index)) RemoteComposePalette.tertiary else RemoteComposePalette.primary

/** Color of the value inside the bar at [index], paired with [barColor]. */
@Composable
@ReadOnlyComposable
internal fun Graph.barValueColor(index: Int): RemoteColor =
    if (isEmphasizedAt(index)) RemoteComposePalette.onTertiary else RemoteComposePalette.onPrimary

/** Draws the value in a bar. */
@RemoteComposable
@Composable
internal fun BarValue(
    value: String,
    color: RemoteColor,
    modifier: RemoteModifier = RemoteModifier,
) {
    SlotText(
        text = value,
        fontSize = GraphDefaults.LabelTextSize,
        fontWeight = RemoteComposeFonts.SemiBold,
        color = color,
        modifier = modifier,
    )
}
