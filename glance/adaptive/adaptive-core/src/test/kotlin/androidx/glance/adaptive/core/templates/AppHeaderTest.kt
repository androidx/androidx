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

import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4

@RunWith(JUnit4::class)
class AppHeaderTest {

    @Test
    fun default_hasNullTitleAndNoActions() {
        assertThat(AppHeader.Default.title).isNull()
        assertThat(AppHeader.Default.actions).isEmpty()
        assertThat(AppHeader.Default).isEqualTo(AppHeader())
        assertThat(AppHeader.Default.toString()).isEqualTo("AppHeader(title=null, actions=[])")
    }

    @Test
    fun constructor_storesTitleAndActions() {
        val header = AppHeader(title = TITLE, actions = listOf(REFRESH))

        assertThat(header.title).isEqualTo(TITLE)
        assertThat(header.actions).containsExactly(REFRESH)
        assertThat(header.toString()).isEqualTo("AppHeader(title=$TITLE, actions=[$REFRESH])")
    }

    @Test
    fun actions_areDefensivelyCopied() {
        val actions = mutableListOf(REFRESH)
        val header = AppHeader(actions = actions)

        actions += SYNC

        assertThat(header.actions).containsExactly(REFRESH)
    }

    @Test
    fun equalsAndHashCode_compareAllProperties() {
        val header = AppHeader(title = TITLE, actions = listOf(REFRESH))

        assertThat(header).isEqualTo(AppHeader(title = TITLE, actions = listOf(REFRESH)))
        assertThat(header.hashCode())
            .isEqualTo(AppHeader(title = TITLE, actions = listOf(REFRESH)).hashCode())
        assertThat(header)
            .isNotEqualTo(AppHeader(title = AdaptiveText("Oct 7, WED"), actions = listOf(REFRESH)))
        assertThat(header).isNotEqualTo(AppHeader(title = null, actions = listOf(REFRESH)))
        assertThat(header).isNotEqualTo(AppHeader(title = TITLE, actions = listOf(SYNC)))
        assertThat(header).isNotEqualTo(AppHeader(title = TITLE))
        assertThat(header).isNotEqualTo(AppHeader.Default)
    }

    @Test
    fun moreThanOneAction_throws() {
        val error =
            assertThrows(IllegalArgumentException::class.java) {
                AppHeader(actions = listOf(REFRESH, SYNC))
            }

        assertThat(error).hasMessageThat().isEqualTo("AppHeader needs at most 1 action, had 2.")
    }

    private companion object {
        val TITLE = AdaptiveText("Oct 6, TUE", redactedText = "Calendar")
        val REFRESH = AppHeaderButton(AdaptiveIcon.fromResource(1), AdaptiveText("Refresh"))
        val SYNC = AppHeaderButton(AdaptiveIcon.fromResource(2), AdaptiveText("Sync"))
    }
}
