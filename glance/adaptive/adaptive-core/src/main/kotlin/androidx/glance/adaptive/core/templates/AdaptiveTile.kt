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
import androidx.glance.adaptive.core.action.GlanceAdaptiveAction

/**
 * Groups the tile blocks of a template's tile grid, such as [ActionTile].
 *
 * Only this library defines subclasses so host renderers support a finite tile catalog.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public abstract class AdaptiveTile internal constructor() : AdaptiveBlock()

/**
 * A tile that runs an action: a glyph with its label, and an optional caption beneath it.
 *
 * ```kotlin
 * val garage =
 *     ActionTile(
 *         icon = AdaptiveIcon.fromResource(R.drawable.ic_garage),
 *         label = AdaptiveText("Garage Door"),
 *         caption = AdaptiveText("Open"),
 *         isActive = true,
 *         action = toggleGarage,
 *     )
 * ```
 *
 * @property icon glyph at the tile's top start
 * @property label name of the action, drawn where there is room and always announced by
 *   accessibility services (for example, `"Garage Door"`)
 * @property caption optional caption drawn beneath [label] (for example, `"Open"`, `"Off"`, or `"24
 *   min"`)
 * @property isActive whether the tile is drawn in its active colors, such as for a device that is
 *   on; an inactive tile is drawn in neutral colors
 * @property action what tapping the tile runs, or `null` for a tile that cannot be tapped
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class ActionTile(
    public val icon: AdaptiveIcon,
    public val label: AdaptiveText,
    public val caption: AdaptiveText? = null,
    public val isActive: Boolean = false,
    public val action: GlanceAdaptiveAction? = null,
) : AdaptiveTile() {

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ActionTile) return false
        return icon == other.icon &&
            label == other.label &&
            caption == other.caption &&
            isActive == other.isActive &&
            action == other.action
    }

    override fun hashCode(): Int {
        var result = icon.hashCode()
        result = 31 * result + label.hashCode()
        result = 31 * result + (caption?.hashCode() ?: 0)
        result = 31 * result + isActive.hashCode()
        result = 31 * result + (action?.hashCode() ?: 0)
        return result
    }

    override fun toString(): String =
        "ActionTile(icon=$icon, label=$label, caption=$caption, isActive=$isActive, action=$action)"
}
