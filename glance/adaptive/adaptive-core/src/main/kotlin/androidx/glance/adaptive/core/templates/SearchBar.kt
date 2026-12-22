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
 * A search field that opens the app's search when tapped, shown as a pill with a search glyph and
 * [hint].
 *
 * ```kotlin
 * val search = SearchBar(hint = AdaptiveText("Search devices"), action = openSearch)
 * ```
 *
 * @property hint text inside the pill before the user types (for example, `"Search devices"`)
 * @property action what tapping the search bar runs, such as opening the app's search screen
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class SearchBar(public val hint: AdaptiveText, public val action: GlanceAdaptiveAction) :
    AdaptiveBlock() {

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is SearchBar) return false
        return hint == other.hint && action == other.action
    }

    override fun hashCode(): Int = 31 * hint.hashCode() + action.hashCode()

    override fun toString(): String = "SearchBar(hint=$hint, action=$action)"
}
