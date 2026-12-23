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

import android.app.Activity
import androidx.glance.adaptive.core.action.GlanceAdaptiveAction
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4

@RunWith(JUnit4::class)
class SearchBarTest {

    @Test
    fun searchBar_storesFields() {
        val search = SearchBar(AdaptiveText("Search devices"), OPEN_SEARCH)

        assertThat(search.hint).isEqualTo(AdaptiveText("Search devices"))
        assertThat(search.action).isSameInstanceAs(OPEN_SEARCH)
        assertThat(search.toString())
            .startsWith(
                "SearchBar(hint=AdaptiveText(text=Search devices, redactedText=null), action="
            )
    }

    @Test
    fun searchBar_equalsAndHashCode_compareAllProperties() {
        val search = SearchBar(AdaptiveText("Search devices"), OPEN_SEARCH)

        assertThat(search).isEqualTo(SearchBar(AdaptiveText("Search devices"), OPEN_SEARCH))
        assertThat(search.hashCode())
            .isEqualTo(SearchBar(AdaptiveText("Search devices"), OPEN_SEARCH).hashCode())
        assertThat(search).isNotEqualTo(SearchBar(AdaptiveText("Search"), OPEN_SEARCH))
        assertThat(search)
            .isNotEqualTo(
                SearchBar(
                    AdaptiveText("Search devices"),
                    GlanceAdaptiveAction.LaunchAction<OtherActivity>(),
                )
            )
    }

    private class OtherActivity : Activity()

    private companion object {
        val OPEN_SEARCH = GlanceAdaptiveAction.LaunchAction<Activity>()
    }
}
