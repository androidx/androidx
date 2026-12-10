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
import androidx.people.MatchResult
import androidx.people.PersonId
import androidx.people.PersonMatch
import androidx.people.person
import androidx.people.personQuery
import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test

class PersonQueryResultsTest {

    private val query = personQuery {
        directory(VOIP) {
            addPhones(PHONE, OTHER_PHONE)
            addEmails(EMAIL)
        }
        directory(CHAT) { addPhones(PHONE) }
    }

    private val alice = person(PersonId(VOIP, "alice")) { displayName = "Alice" }

    // personQueryResult

    @Test
    fun personQueryResult_withoutBlock_handlesEveryCriterionWithNoMatch() {
        val result = personQueryResult(query)

        assertThat(result.matches).isEmpty()
        assertThat(result.handledQuery).isEqualTo(query)
        assertThat(result.unhandledQuery.isEmpty()).isTrue()
    }

    @Test
    fun personQueryResult_criterionBothMatchedAndUnhandled_throws() {
        assertThrows(IllegalArgumentException::class.java) {
            personQueryResult(query) {
                addMatch(alice, phone)
                addUnhandled(VOIP, phone)
            }
        }
    }

    // addMatch

    @Test
    fun addMatch_reportsTheMatch() {
        val result = personQueryResult(query) { addMatch(alice, phone, email) }

        assertThat(result.matches).containsExactly(PersonMatch(alice, setOf(phone, email)))
    }

    @Test
    fun addMatch_leavesTheOtherCriteriaHandledWithNoMatch() {
        val result = personQueryResult(query) { addMatch(alice, phone) }

        assertThat(result.getResultFor(VOIP, otherPhone))
            .isEqualTo(MatchResult.Handled(emptySet<PersonMatch>()))
    }

    @Test
    fun addMatch_samePersonTwice_mergesTheCriteria() {
        val result =
            personQueryResult(query) {
                addMatch(alice, phone)
                addMatch(alice, email)
            }

        assertThat(result.matches).containsExactly(PersonMatch(alice, setOf(phone, email)))
    }

    @Test
    fun addMatch_differentPersonsWithTheSameId_throws() {
        assertThrows(IllegalArgumentException::class.java) {
            personQueryResult(query) {
                addMatch(alice, phone)
                addMatch(alice.copy { displayName = "Not Alice" }, email)
            }
        }
    }

    @Test
    fun addMatch_criterionAddressedToAnotherDirectory_throws() {
        // The query addresses EMAIL to VOIP only.
        val chatAlice = person(PersonId(CHAT, "alice"))

        assertThrows(IllegalArgumentException::class.java) {
            personQueryResult(query) { addMatch(chatAlice, email) }
        }
    }

    @Test
    fun addMatch_criterionNotInTheQuery_throws() {
        assertThrows(IllegalArgumentException::class.java) {
            personQueryResult(query) { addMatch(alice, Criterion.Phone("+10000000000")) }
        }
    }

    @Test
    fun addMatch_withoutCriteria_throws() {
        assertThrows(IllegalArgumentException::class.java) {
            personQueryResult(query) { addMatch(alice, emptyList()) }
        }
    }

    // addMatches

    @Test
    fun addMatches_reportsEveryMatch() {
        val bob = person(PersonId(VOIP, "bob"))

        val result =
            personQueryResult(query) {
                addMatches(PersonMatch(alice, setOf(phone)), PersonMatch(bob, setOf(email)))
            }

        assertThat(result.matches)
            .containsExactly(PersonMatch(alice, setOf(phone)), PersonMatch(bob, setOf(email)))
    }

    // addUnhandled

    @Test
    fun addUnhandledCriteria_reportsThemAsUnhandled() {
        val result = personQueryResult(query) { addUnhandled(VOIP, phone, email) }

        assertThat(result.unhandledQuery)
            .isEqualTo(
                personQuery(VOIP) {
                    addPhones(PHONE)
                    addEmails(EMAIL)
                }
            )
    }

    @Test
    fun addUnhandledCriteria_isScopedToTheDirectory() {
        val result = personQueryResult(query) { addUnhandled(CHAT, phone) }

        assertThat(result.getResultFor(CHAT, phone)).isEqualTo(MatchResult.Unhandled)
        assertThat(result.getResultFor(VOIP, phone))
            .isEqualTo(MatchResult.Handled(emptySet<PersonMatch>()))
    }

    @Test
    fun addUnhandledCriteria_empty_changesNothing() {
        assertThat(personQueryResult(query) { addUnhandled(VOIP, emptyList()) })
            .isEqualTo(personQueryResult(query))
    }

    @Test
    fun addUnhandledCriteria_criterionAddressedToAnotherDirectory_throws() {
        assertThrows(IllegalArgumentException::class.java) {
            personQueryResult(query) { addUnhandled(CHAT, email) }
        }
    }

    @Test
    fun addUnhandledQuery_reportsItsCriteriaAsUnhandled() {
        val unhandled = personQuery(CHAT) { addPhones(PHONE) }

        val result = personQueryResult(query) { addUnhandled(unhandled) }

        assertThat(result.unhandledQuery).isEqualTo(unhandled)
    }

    @Test
    fun addUnhandledQuery_wholeQuery_handlesNothing() {
        val result = personQueryResult(query) { addUnhandled(query) }

        assertThat(result.handledQuery.isEmpty()).isTrue()
        assertThat(result.unhandledQuery).isEqualTo(query)
    }

    @Test
    fun addUnhandledQuery_criterionNotInTheQuery_throws() {
        assertThrows(IllegalArgumentException::class.java) {
            personQueryResult(query) { addUnhandled(personQuery(SMS) { addPhones(PHONE) }) }
        }
    }

    @Test
    fun personQueryResult_emptyQuery_isEmpty() {
        val emptyQuery = personQueryResult(query).unhandledQuery

        val result = personQueryResult(emptyQuery)

        assertThat(result.matches).isEmpty()
        assertThat(result.handledQuery.isEmpty()).isTrue()
        assertThat(result.unhandledQuery.isEmpty()).isTrue()
    }

    @Test
    fun personQueryResult_scopeUsedAfterBuilding_doesNotChangeTheResult() {
        lateinit var escapedScope: PersonQueryResultScope
        val result =
            personQueryResult(query) {
                escapedScope = this
                addMatch(alice, phone)
            }

        escapedScope.addMatch(alice, email)

        assertThat(result.matches).containsExactly(PersonMatch(alice, setOf(phone)))
    }

    @Test
    fun addMatchIterable_reportsTheMatch() {
        val result = personQueryResult(query) { addMatch(alice, listOf(phone, email)) }

        assertThat(result.matches).containsExactly(PersonMatch(alice, setOf(phone, email)))
    }

    @Test
    fun addMatch_anotherPersonsLookupKey_throws() {
        val withLookupKeys = personQuery(VOIP) { addLookupKeys("alice", "bob") }

        assertThrows(IllegalArgumentException::class.java) {
            personQueryResult(withLookupKeys) { addMatch(alice, Criterion.PersonLookupKey("bob")) }
        }
    }

    @Test
    fun addMatch_itsOwnLookupKey_reportsTheMatch() {
        val ownKey = Criterion.PersonLookupKey("alice")
        val withLookupKey = personQuery(VOIP) { addLookupKeys("alice") }

        val result = personQueryResult(withLookupKey) { addMatch(alice, ownKey) }

        assertThat(result.matches).containsExactly(PersonMatch(alice, setOf(ownKey)))
    }

    @Test
    fun addMatchesIterable_reportsEveryMatch() {
        val bob = person(PersonId(VOIP, "bob"))
        val reported = listOf(PersonMatch(alice, setOf(phone)), PersonMatch(bob, setOf(email)))

        val result = personQueryResult(query) { addMatches(reported) }

        assertThat(result.matches).containsExactlyElementsIn(reported)
    }

    @Test
    fun addMatches_samePersonTwice_mergesTheCriteria() {
        val result =
            personQueryResult(query) {
                addMatches(PersonMatch(alice, setOf(phone)), PersonMatch(alice, setOf(email)))
            }

        assertThat(result.matches).containsExactly(PersonMatch(alice, setOf(phone, email)))
    }

    @Test
    fun addUnhandledIterable_reportsThemAsUnhandled() {
        val result = personQueryResult(query) { addUnhandled(CHAT, listOf(phone)) }

        assertThat(result.unhandledQuery).isEqualTo(personQuery(CHAT) { addPhones(PHONE) })
    }

    @Test
    fun addUnhandledDirectory_reportsItsCriteriaAsUnhandled() {
        val result = personQueryResult(query) { addUnhandled(VOIP) }

        assertThat(result.unhandledQuery)
            .isEqualTo(
                personQuery(VOIP) {
                    addPhones(PHONE, OTHER_PHONE)
                    addEmails(EMAIL)
                }
            )
    }

    @Test
    fun addUnhandledDirectory_notInTheQuery_throws() {
        assertThrows(IllegalArgumentException::class.java) {
            personQueryResult(query) { addUnhandled(SMS) }
        }
    }

    private companion object {
        const val VOIP = "com.example.voip"
        const val CHAT = "com.example.chat"
        const val SMS = "com.example.sms"
        const val PHONE = "+16505550100"
        const val OTHER_PHONE = "+16505550101"
        const val EMAIL = "alice@example.com"
        val phone = Criterion.Phone(PHONE)
        val otherPhone = Criterion.Phone(OTHER_PHONE)
        val email = Criterion.Email(EMAIL)
    }
}
