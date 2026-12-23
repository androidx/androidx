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

package androidx.glance.adaptive.core.templates

import androidx.annotation.RestrictTo
import androidx.collection.MutableFloatList
import androidx.glance.adaptive.core.slots.ActionComponent
import androidx.glance.adaptive.core.slots.Badge
import androidx.glance.adaptive.core.slots.ChartLabel as SlotChartLabel
import androidx.glance.adaptive.core.slots.Graph
import androidx.glance.adaptive.core.slots.HeroComponent
import androidx.glance.adaptive.core.slots.Icon
import androidx.glance.adaptive.core.slots.LeadingComponent
import androidx.glance.adaptive.core.slots.Ring
import androidx.glance.adaptive.core.slots.TemplateText

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public fun AdaptiveText.toSlotText(): TemplateText =
    TemplateText(value = text, sensitiveReplacement = redactedText)

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public fun AdaptiveStatusTag.toSlotBadge(): Badge =
    Badge(label = label, outlineColor = outlineColor, dotColors = dotColors)

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public fun AdaptiveIcon.toSlotIcon(): Icon = Icon(icon = resId)

/** Clamps progress above `1f`, which [ProgressRing] allows but [Ring] rejects. */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public fun ProgressRing.toSlotRing(): Ring =
    // TODO(b/584617288): Update clamping if UX defines an over-100% ring visual.
    Ring(progress = progress.coerceIn(0f, 1f), icon = icon?.resId)

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public fun ChartLabel.toSlotChartLabel(): SlotChartLabel =
    SlotChartLabel(text = text.text, icon = icon?.resId, sensitiveReplacement = text.redactedText)

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public fun BarChart.toSlotGraph(): Graph {
    val values = MutableFloatList(bars.size).apply { bars.forEach { add(it.value) } }
    val labels =
        if (bars.any { it.label != null }) {
            List(bars.size) { index -> bars[index].label.orEmpty() }
        } else {
            emptyList()
        }
    val emphasized = BooleanArray(bars.size) { index -> bars[index].isEmphasized }
    return Graph(
        values = values,
        labels = labels,
        // Without a goal, Graph scales bars to the tallest one instead of to 1f.
        goal = 1.0f,
        emphasized = emphasized,
        startLabel = startLabel?.toSlotChartLabel(),
        endLabel = endLabel?.toSlotChartLabel(),
    )
}

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public fun AdaptiveVisual.toSlotLeading(): LeadingComponent? =
    when (this) {
        is ProgressRing -> toSlotRing()
        is AdaptiveIcon -> toSlotIcon()
        else -> null
    }

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public fun AdaptiveChart.toSlotHero(): HeroComponent? =
    when (this) {
        is BarChart -> toSlotGraph()
        else -> null
    }

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public fun AdaptiveBlock.toSlotSupporting(): ActionComponent? =
    when (this) {
        is AdaptiveText -> toSlotText()
        is AdaptiveStatusTag -> toSlotBadge()
        else -> null
    }
