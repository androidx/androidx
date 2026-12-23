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
 * A button in a template's universal [AppHeader], such as a refresh button: a tappable icon after
 * the app's name.
 *
 * It is a parameter of the header, not a block that goes into a slot on its own.
 *
 * ```kotlin
 * val refresh =
 *     AppHeaderButton(
 *         icon = AdaptiveIcon.fromResource(R.drawable.ic_refresh),
 *         label = AdaptiveText("Refresh"),
 *         action = refreshAction,
 *     )
 * ```
 *
 * @property icon glyph the button draws
 * @property label what the button does, never drawn: screen readers such as TalkBack announce it
 *   (for example, `"Refresh"`), and announce its [AdaptiveText.redactedText] instead, if any, on
 *   locked or privacy-restricted surfaces
 * @property action what tapping the button runs, or `null` for a button that cannot be tapped
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class AppHeaderButton(
    public val icon: AdaptiveIcon,
    public val label: AdaptiveText,
    public val action: GlanceAdaptiveAction? = null,
) {

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is AppHeaderButton) return false
        return icon == other.icon && label == other.label && action == other.action
    }

    override fun hashCode(): Int {
        var result = icon.hashCode()
        result = 31 * result + label.hashCode()
        result = 31 * result + (action?.hashCode() ?: 0)
        return result
    }

    override fun toString(): String = "AppHeaderButton(icon=$icon, label=$label, action=$action)"
}
