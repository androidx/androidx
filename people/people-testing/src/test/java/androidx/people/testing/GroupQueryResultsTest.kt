/*
 * Copyright (C) 2026 The Android Open Source Project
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

package androidx.people.testing

import androidx.people.Criterion
import androidx.people.GroupId
import androidx.people.GroupMatch
import androidx.people.MatchResult
import androidx.people.group
import androidx.people.groupQuery
import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test

class GroupQueryResultsTest {

    private val query = groupQuery(CHAT) { addLookupKeys(FAMILY, WORK) }

    private val family = group(GroupId(CHAT, FAMILY)) { displayName = "Family" }

    // groupQueryResult

    @Test
    fun groupQueryResult_withoutBlock_handlesEveryCriterionWithNoMatch() {
        val result = groupQueryResult(query)

        assertThat(result.matches).isEmpty()
        assertThat(result.handledQuery).isEqualTo(query)
        assertThat(result.unhandledQuery.isEmpty()).isTrue()
    }

    @Test
    fun groupQueryResult_criterionBothMatchedAndUnhandled_throws() {
        assertThrows(IllegalArgumentException::class.java) {
            groupQueryResult(query) {
                addMatch(family, familyKey)
                addUnhandled(CHAT, familyKey)
            }
        }
    }

    // addMatch

    @Test
    fun addMatch_reportsTheMatch() {
        val result = groupQueryResult(query) { addMatch(family, familyKey) }

        assertThat(result.matches).containsExactly(GroupMatch(family, setOf(familyKey)))
        assertThat(result.handledQuery).isEqualTo(query)
    }

    @Test
    fun addMatch_differentGroupsWithTheSameId_throws() {
        assertThrows(IllegalArgumentException::class.java) {
            groupQueryResult(query) {
                addMatch(family, familyKey)
                addMatch(family.copy { displayName = "Relatives" }, familyKey)
            }
        }
    }

    @Test
    fun addMatch_criterionNotInTheQuery_throws() {
        assertThrows(IllegalArgumentException::class.java) {
            groupQueryResult(query) { addMatch(family, Criterion.GroupLookupKey("other")) }
        }
    }

    // addMatches

    @Test
    fun addMatches_reportsEveryMatch() {
        val work = group(GroupId(CHAT, WORK))

        val result =
            groupQueryResult(query) {
                addMatches(GroupMatch(family, setOf(familyKey)), GroupMatch(work, setOf(workKey)))
            }

        assertThat(result.matches)
            .containsExactly(GroupMatch(family, setOf(familyKey)), GroupMatch(work, setOf(workKey)))
    }

    // addUnhandled

    @Test
    fun addUnhandledCriteria_reportsThemAsUnhandled() {
        val result = groupQueryResult(query) { addUnhandled(CHAT, workKey) }

        assertThat(result.unhandledQuery).isEqualTo(groupQuery(CHAT) { addLookupKeys(WORK) })
        assertThat(result.getResultFor(CHAT, workKey)).isEqualTo(MatchResult.Unhandled)
    }

    @Test
    fun addUnhandledCriteria_criterionAddressedToAnotherDirectory_throws() {
        assertThrows(IllegalArgumentException::class.java) {
            groupQueryResult(query) { addUnhandled(VOIP, familyKey) }
        }
    }

    @Test
    fun addUnhandledQuery_wholeQuery_handlesNothing() {
        val result = groupQueryResult(query) { addUnhandled(query) }

        assertThat(result.handledQuery.isEmpty()).isTrue()
        assertThat(result.unhandledQuery).isEqualTo(query)
    }

    @Test
    fun groupQueryResult_emptyQuery_isEmpty() {
        val emptyQuery = groupQueryResult(query).unhandledQuery

        val result = groupQueryResult(emptyQuery)

        assertThat(result.matches).isEmpty()
        assertThat(result.handledQuery.isEmpty()).isTrue()
    }

    @Test
    fun addMatch_sameGroupTwice_reportsItOnce() {
        val result =
            groupQueryResult(query) {
                addMatch(family, familyKey)
                addMatch(family, familyKey)
            }

        assertThat(result.matches).containsExactly(GroupMatch(family, setOf(familyKey)))
    }

    @Test
    fun addMatchIterable_reportsTheMatch() {
        val result = groupQueryResult(query) { addMatch(family, listOf(familyKey)) }

        assertThat(result.matches).containsExactly(GroupMatch(family, setOf(familyKey)))
    }

    @Test
    fun addMatch_anotherGroupsLookupKey_throws() {
        assertThrows(IllegalArgumentException::class.java) {
            groupQueryResult(query) { addMatch(family, workKey) }
        }
    }

    @Test
    fun addMatch_groupFromAnotherDirectory_throws() {
        val voipFamily = group(GroupId(VOIP, FAMILY))

        assertThrows(IllegalArgumentException::class.java) {
            groupQueryResult(query) { addMatch(voipFamily, familyKey) }
        }
    }

    @Test
    fun addMatchesIterable_reportsEveryMatch() {
        val work = group(GroupId(CHAT, WORK))
        val reported =
            listOf(GroupMatch(family, setOf(familyKey)), GroupMatch(work, setOf(workKey)))

        val result = groupQueryResult(query) { addMatches(reported) }

        assertThat(result.matches).containsExactlyElementsIn(reported)
    }

    @Test
    fun addUnhandledIterable_reportsThemAsUnhandled() {
        val result = groupQueryResult(query) { addUnhandled(CHAT, listOf(workKey)) }

        assertThat(result.unhandledQuery).isEqualTo(groupQuery(CHAT) { addLookupKeys(WORK) })
    }

    @Test
    fun addUnhandledQuery_criterionNotInTheQuery_throws() {
        assertThrows(IllegalArgumentException::class.java) {
            groupQueryResult(query) { addUnhandled(groupQuery(VOIP) { addLookupKeys(FAMILY) }) }
        }
    }

    @Test
    fun addUnhandledDirectory_reportsItsCriteriaAsUnhandled() {
        val result = groupQueryResult(query) { addUnhandled(CHAT) }

        assertThat(result.unhandledQuery).isEqualTo(query)
    }

    @Test
    fun addUnhandledDirectory_notInTheQuery_throws() {
        assertThrows(IllegalArgumentException::class.java) {
            groupQueryResult(query) { addUnhandled(VOIP) }
        }
    }

    private companion object {
        const val CHAT = "com.example.chat"
        const val VOIP = "com.example.voip"
        const val FAMILY = "family"
        const val WORK = "work"
        val familyKey = Criterion.GroupLookupKey(FAMILY)
        val workKey = Criterion.GroupLookupKey(WORK)
    }
}
