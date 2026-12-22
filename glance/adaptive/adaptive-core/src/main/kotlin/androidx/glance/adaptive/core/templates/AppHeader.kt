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
import androidx.annotation.Size

private const val MAX_HEADER_ACTIONS = 1

/**
 * The universal header the system draws above a template: the app's icon (filled by the system), a
 * title (the app's name when [title] is `null`), and optional [actions].
 *
 * Templates that have the header accept an [AppHeader] in their scope:
 * ```kotlin
 * header(
 *     AppHeader(
 *         title = AdaptiveText("Oct 6, TUE"),
 *         actions =
 *             listOf(
 *                 AppHeaderButton(
 *                     AdaptiveIcon.fromResource(R.drawable.ic_refresh),
 *                     AdaptiveText("Refresh"),
 *                     refreshAction,
 *                 )
 *             ),
 *     )
 * )
 * ```
 *
 * @property title optional [AdaptiveText] shown next to the app's icon, or `null` to show the app's
 *   name
 * @param actions optional buttons after the title, in priority order (at most 1)
 * @throws IllegalArgumentException if [actions] has more than 1 button
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class AppHeader(
    public val title: AdaptiveText? = null,
    @Size(max = MAX_HEADER_ACTIONS.toLong()) actions: List<AppHeaderButton> = emptyList(),
) {

    /**
     * Buttons after the title, in priority order (at most 1), defensively copied. Surfaces with
     * less room keep earlier buttons first.
     */
    @get:Size(max = MAX_HEADER_ACTIONS.toLong())
    public val actions: List<AppHeaderButton> = actions.toList()

    init {
        require(this.actions.size <= MAX_HEADER_ACTIONS) {
            "AppHeader needs at most $MAX_HEADER_ACTIONS action, had ${this.actions.size}."
        }
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is AppHeader) return false
        return title == other.title && actions == other.actions
    }

    override fun hashCode(): Int = 31 * (title?.hashCode() ?: 0) + actions.hashCode()

    override fun toString(): String = "AppHeader(title=$title, actions=$actions)"

    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public companion object {
        /** The default header: app name as title and no actions. */
        public val Default: AppHeader = AppHeader()
    }
}
