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

import android.app.PendingIntent
import android.content.Intent
import androidx.people.Capability
import androidx.people.Criterion
import androidx.people.DirectoryInfo
import androidx.people.GroupId
import androidx.people.GroupMatch
import androidx.people.MatchResult
import androidx.people.PersonId
import androidx.people.PersonMatch
import androidx.people.group
import androidx.people.groupQuery
import androidx.people.peopleInteraction
import androidx.people.person
import androidx.people.personQuery
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class) // For UnconfinedTestDispatcher.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Config.TARGET_SDK])
class FakePeopleDirectoryClientTest {

    private val alice = person(PersonId(VOIP, "alice")) { displayName = "Alice" }
    private val bob = person(PersonId(VOIP, "bob")) { displayName = "Bob" }
    private val family = group(GroupId(CHAT, FAMILY)) { displayName = "Family" }

    // Defaults

    @Test
    fun constructor_byDefault_isAvailable() = runTest {
        assertThat(FakePeopleDirectoryClient().isAvailable()).isTrue()
    }

    @Test
    fun constructor_byDefault_hasNoDirectories() = runTest {
        assertThat(FakePeopleDirectoryClient().queryDirectories()).isEmpty()
    }

    @Test
    fun constructor_byDefault_handlesEveryCriterionWithNoMatch() = runTest {
        assertThat(FakePeopleDirectoryClient().queryPersons(PHONE_QUERY))
            .isEqualTo(personQueryResult(PHONE_QUERY))
    }

    @Test
    fun constructor_byDefault_declinesInteractions() = runTest {
        assertThat(FakePeopleDirectoryClient().createInteractionRequest(INTERACTION)).isNull()
    }

    // putDirectory

    @Test
    fun putDirectory_withoutAuthority_usesTheDefaultAuthority() = runTest {
        val client = FakePeopleDirectoryClient { putDirectory(VOIP) }

        assertThat(client.queryDirectories()).containsExactly(DirectoryInfo(VOIP, "$VOIP.people"))
    }

    @Test
    fun putDirectory_withAuthority_usesThatAuthority() = runTest {
        val client = FakePeopleDirectoryClient { putDirectory(VOIP, VOIP_AUTHORITY) }

        assertThat(client.queryDirectories()).containsExactly(DirectoryInfo(VOIP, VOIP_AUTHORITY))
    }

    @Test
    fun putDirectory_samePackageAgain_replacesTheAuthorityAndKeepsTheOrder() = runTest {
        val client = FakePeopleDirectoryClient {
            putDirectory(VOIP)
            putDirectory(CHAT)
            putDirectory(VOIP, VOIP_AUTHORITY)
        }

        assertThat(client.queryDirectories())
            .containsExactly(
                DirectoryInfo(VOIP, VOIP_AUTHORITY),
                DirectoryInfo(CHAT, "$CHAT.people"),
            )
            .inOrder()
    }

    @Test
    fun putDirectory_emptyPackage_throws() {
        assertThrows(IllegalArgumentException::class.java) {
            FakePeopleDirectoryClient { putDirectory("") }
        }
    }

    // removeDirectory

    @Test
    fun removeDirectory_unregistersTheDirectory() = runTest {
        val client = FakePeopleDirectoryClient {
            putDirectory(VOIP)
            putDirectory(CHAT)
        }

        client.update { removeDirectory(VOIP) }

        assertThat(client.queryDirectories().map { it.packageName }).containsExactly(CHAT)
    }

    @Test
    fun removeDirectory_removesItsPersons() = runTest {
        val client = FakePeopleDirectoryClient { putPerson(alice, phone) }

        client.update { removeDirectory(VOIP) }

        assertThat(client.queryPersons(PHONE_QUERY).matches).isEmpty()
    }

    @Test
    fun removeDirectory_removesItsGroups() = runTest {
        val client = FakePeopleDirectoryClient { putGroup(family) }

        client.update { removeDirectory(CHAT) }

        assertThat(client.queryGroups(FAMILY_QUERY).matches).isEmpty()
    }

    @Test
    fun removeDirectory_clearsItsUnhandledState() = runTest {
        val client = FakePeopleDirectoryClient { markUnhandled(VOIP) }

        client.update { removeDirectory(VOIP) }

        assertThat(client.queryPersons(PHONE_QUERY).unhandledQuery.isEmpty()).isTrue()
    }

    // putPerson

    @Test
    fun putPerson_registersItsDirectory() = runTest {
        val client = FakePeopleDirectoryClient { putPerson(alice) }

        assertThat(client.queryDirectories()).containsExactly(DirectoryInfo(VOIP, "$VOIP.people"))
    }

    @Test
    fun putPerson_matchesItsOwnLookupKey() = runTest {
        val client = FakePeopleDirectoryClient { putPerson(alice) }
        val query = personQuery(VOIP) { addLookupKeys("alice") }

        assertThat(client.queryPersons(query).matches)
            .containsExactly(PersonMatch(alice, setOf(Criterion.PersonLookupKey("alice"))))
    }

    @Test
    fun putPerson_matchesOnceWithEveryQueriedCriterion() = runTest {
        val client = FakePeopleDirectoryClient { putPerson(alice, phone, otherPhone, email) }
        val query =
            personQuery(VOIP) {
                addPhones(PHONE)
                addEmails(EMAIL)
            }

        assertThat(client.queryPersons(query).matches)
            .containsExactly(PersonMatch(alice, setOf(phone, email)))
    }

    @Test
    fun putPerson_matchesOnlyWithinItsDirectory() = runTest {
        val client = FakePeopleDirectoryClient { putPerson(alice, phone) }
        val query = personQuery(listOf(VOIP, CHAT)) { addPhones(PHONE) }

        assertThat(client.queryPersons(query).getResultFor(CHAT, phone))
            .isEqualTo(MatchResult.Handled(emptySet<PersonMatch>()))
    }

    @Test
    fun putPerson_withGroupLookupKey_matchesAsAGroupMember() = runTest {
        val chatAlice = person(PersonId(CHAT, "alice"))
        val client = FakePeopleDirectoryClient { putPerson(chatAlice, familyKey) }
        val query = personQuery(CHAT) { addGroupLookupKeys(FAMILY) }

        assertThat(client.queryPersons(query).matches)
            .containsExactly(PersonMatch(chatAlice, setOf(familyKey)))
    }

    @Test
    fun putPerson_samePersonAgain_replacesThePersonAndItsCriteria() = runTest {
        val renamed = alice.copy { displayName = "Alice B." }
        val client = FakePeopleDirectoryClient {
            putPerson(alice, phone)
            putPerson(renamed, email)
        }
        val query =
            personQuery(VOIP) {
                addPhones(PHONE)
                addEmails(EMAIL)
            }

        assertThat(client.queryPersons(query).matches)
            .containsExactly(PersonMatch(renamed, setOf(email)))
    }

    @Test
    fun putPerson_withAnotherPersonsLookupKey_throws() {
        assertThrows(IllegalArgumentException::class.java) {
            FakePeopleDirectoryClient { putPerson(alice, Criterion.PersonLookupKey("bob")) }
        }
    }

    // removePerson

    @Test
    fun removePerson_removesOnlyThatPerson() = runTest {
        val client = FakePeopleDirectoryClient {
            putPerson(alice, phone)
            putPerson(bob, phone)
        }

        client.update { removePerson(bob.id) }

        assertThat(client.queryPersons(PHONE_QUERY).matches)
            .containsExactly(PersonMatch(alice, setOf(phone)))
    }

    // putGroup

    @Test
    fun putGroup_registersItsDirectory() = runTest {
        val client = FakePeopleDirectoryClient { putGroup(family) }

        assertThat(client.queryDirectories()).containsExactly(DirectoryInfo(CHAT, "$CHAT.people"))
    }

    @Test
    fun putGroup_matchesItsOwnLookupKey() = runTest {
        val client = FakePeopleDirectoryClient { putGroup(family) }
        val query = groupQuery(CHAT) { addLookupKeys(FAMILY, "work") }

        assertThat(client.queryGroups(query))
            .isEqualTo(groupQueryResult(query) { addMatch(family, familyKey) })
    }

    // removeGroup

    @Test
    fun removeGroup_removesTheGroup() = runTest {
        val client = FakePeopleDirectoryClient { putGroup(family) }

        client.update { removeGroup(family.id) }

        assertThat(client.queryGroups(FAMILY_QUERY).matches).isEmpty()
    }

    // markUnhandled

    @Test
    fun markUnhandledDirectory_reportsItsPersonCriteriaAsUnhandled() = runTest {
        val client = FakePeopleDirectoryClient {
            putPerson(alice, phone)
            markUnhandled(VOIP)
        }

        assertThat(client.queryPersons(PHONE_QUERY))
            .isEqualTo(personQueryResult(PHONE_QUERY) { addUnhandled(PHONE_QUERY) })
    }

    @Test
    fun markUnhandledDirectory_reportsItsGroupCriteriaAsUnhandled() = runTest {
        val client = FakePeopleDirectoryClient {
            putGroup(family)
            markUnhandled(CHAT)
        }

        assertThat(client.queryGroups(FAMILY_QUERY))
            .isEqualTo(groupQueryResult(FAMILY_QUERY) { addUnhandled(FAMILY_QUERY) })
    }

    @Test
    fun markUnhandledDirectory_leavesOtherDirectoriesHandled() = runTest {
        val client = FakePeopleDirectoryClient { markUnhandled(VOIP) }
        val query = personQuery(listOf(VOIP, CHAT)) { addPhones(PHONE) }

        assertThat(client.queryPersons(query))
            .isEqualTo(personQueryResult(query) { addUnhandled(VOIP, phone) })
    }

    @Test
    fun markUnhandledPersonQuery_reportsOnlyThoseCriteriaAsUnhandled() = runTest {
        val query = personQuery(VOIP) { addPhones(PHONE, OTHER_PHONE) }
        val client = FakePeopleDirectoryClient { markUnhandled(PHONE_QUERY) }

        assertThat(client.queryPersons(query))
            .isEqualTo(personQueryResult(query) { addUnhandled(VOIP, phone) })
    }

    @Test
    fun markUnhandledPersonQuery_beforeOrAfterPutPerson_reportsTheCriteriaAsUnhandled() = runTest {
        val markFirst = FakePeopleDirectoryClient {
            markUnhandled(PHONE_QUERY)
            putPerson(alice, phone)
        }
        val putFirst = FakePeopleDirectoryClient {
            putPerson(alice, phone)
            markUnhandled(PHONE_QUERY)
        }
        val unhandled = personQueryResult(PHONE_QUERY) { addUnhandled(PHONE_QUERY) }

        assertThat(markFirst.queryPersons(PHONE_QUERY)).isEqualTo(unhandled)
        assertThat(putFirst.queryPersons(PHONE_QUERY)).isEqualTo(unhandled)
    }

    @Test
    fun markUnhandledGroupQuery_reportsThoseCriteriaAsUnhandled() = runTest {
        val client = FakePeopleDirectoryClient {
            putGroup(family)
            markUnhandled(FAMILY_QUERY)
        }

        assertThat(client.queryGroups(FAMILY_QUERY))
            .isEqualTo(groupQueryResult(FAMILY_QUERY) { addUnhandled(FAMILY_QUERY) })
    }

    // clearUnhandled

    @Test
    fun clearUnhandledDirectory_handlesItsCriteria() = runTest {
        val client = FakePeopleDirectoryClient {
            putPerson(alice, phone)
            markUnhandled(VOIP)
            markUnhandled(PHONE_QUERY)
        }

        client.update { clearUnhandled(VOIP) }

        assertThat(client.queryPersons(PHONE_QUERY))
            .isEqualTo(personQueryResult(PHONE_QUERY) { addMatch(alice, phone) })
    }

    @Test
    fun clearUnhandledPersonQuery_handlesOnlyThoseCriteria() = runTest {
        val query = personQuery(VOIP) { addPhones(PHONE, OTHER_PHONE) }
        val client = FakePeopleDirectoryClient {
            putPerson(alice, phone)
            markUnhandled(query)
        }

        client.update { clearUnhandled(PHONE_QUERY) }

        assertThat(client.queryPersons(query))
            .isEqualTo(
                personQueryResult(query) {
                    addMatch(alice, phone)
                    addUnhandled(VOIP, otherPhone)
                }
            )
    }

    @Test
    fun clearUnhandledPersonQuery_keepsDirectoryMarks() = runTest {
        val client = FakePeopleDirectoryClient {
            markUnhandled(VOIP)
            markUnhandled(PHONE_QUERY)
        }

        client.update { clearUnhandled(PHONE_QUERY) }

        assertThat(client.queryPersons(PHONE_QUERY).getResultFor(VOIP, phone))
            .isEqualTo(MatchResult.Unhandled)
    }

    @Test
    fun clearUnhandledGroupQuery_handlesThoseCriteria() = runTest {
        val client = FakePeopleDirectoryClient {
            putGroup(family)
            markUnhandled(FAMILY_QUERY)
        }

        client.update { clearUnhandled(FAMILY_QUERY) }

        assertThat(client.queryGroups(FAMILY_QUERY))
            .isEqualTo(groupQueryResult(FAMILY_QUERY) { addMatch(family, familyKey) })
    }

    @Test
    fun clearUnhandled_handlesEveryCriterion() = runTest {
        val query = personQuery(listOf(VOIP, CHAT)) { addPhones(PHONE) }
        val client = FakePeopleDirectoryClient {
            markUnhandled(CHAT)
            markUnhandled(PHONE_QUERY)
        }

        client.update { clearUnhandled() }

        assertThat(client.queryPersons(query).unhandledQuery.isEmpty()).isTrue()
    }

    // isAvailable

    @Test
    fun isAvailableFalse_makesIsAvailableReturnFalse() = runTest {
        val client = FakePeopleDirectoryClient { isAvailable = false }

        assertThat(client.isAvailable()).isFalse()
    }

    @Test
    fun isAvailableFalse_reportsNoDirectories() = runTest {
        val client = FakePeopleDirectoryClient {
            putDirectory(VOIP)
            isAvailable = false
        }

        assertThat(client.queryDirectories()).isEmpty()
    }

    @Test
    fun isAvailableFalse_reportsEveryPersonCriterionAsUnhandled() = runTest {
        val client = FakePeopleDirectoryClient {
            putPerson(alice, phone)
            isAvailable = false
        }

        assertThat(client.queryPersons(PHONE_QUERY))
            .isEqualTo(personQueryResult(PHONE_QUERY) { addUnhandled(PHONE_QUERY) })
    }

    @Test
    fun isAvailableFalse_reportsEveryGroupCriterionAsUnhandled() = runTest {
        val client = FakePeopleDirectoryClient {
            putGroup(family)
            isAvailable = false
        }

        assertThat(client.queryGroups(FAMILY_QUERY))
            .isEqualTo(groupQueryResult(FAMILY_QUERY) { addUnhandled(FAMILY_QUERY) })
    }

    @Test
    fun isAvailableFalse_declinesInteractionsWithoutCallingTheHandler() = runTest {
        var handled = false
        val client = FakePeopleDirectoryClient {
            isAvailable = false
            interactionHandler = {
                handled = true
                null
            }
        }

        assertThat(client.createInteractionRequest(INTERACTION)).isNull()
        assertThat(handled).isFalse()
    }

    @Test
    fun isAvailableFalse_ignoresQueryFailure() = runTest {
        val client = FakePeopleDirectoryClient {
            isAvailable = false
            queryFailure = SecurityException()
        }

        assertThat(client.queryPersons(PHONE_QUERY).unhandledQuery).isEqualTo(PHONE_QUERY)
    }

    // queryFailure

    @Test
    fun queryFailure_isThrownByQueryDirectories() = runTest {
        val client = FakePeopleDirectoryClient { queryFailure = FAILURE }

        assertThat(runCatching { client.queryDirectories() }.exceptionOrNull())
            .isSameInstanceAs(FAILURE)
    }

    @Test
    fun queryFailure_isThrownByObserveDirectories() = runTest {
        val client = FakePeopleDirectoryClient { queryFailure = FAILURE }

        assertThat(runCatching { client.observeDirectories().first() }.exceptionOrNull())
            .isSameInstanceAs(FAILURE)
    }

    @Test
    fun queryFailure_isThrownByQueryPersons() = runTest {
        val client = FakePeopleDirectoryClient { queryFailure = FAILURE }

        assertThat(runCatching { client.queryPersons(PHONE_QUERY) }.exceptionOrNull())
            .isSameInstanceAs(FAILURE)
    }

    @Test
    fun queryFailure_isThrownByObservePersons() = runTest {
        val client = FakePeopleDirectoryClient { queryFailure = FAILURE }

        assertThat(runCatching { client.observePersons(PHONE_QUERY).first() }.exceptionOrNull())
            .isSameInstanceAs(FAILURE)
    }

    @Test
    fun queryFailure_isThrownByQueryGroups() = runTest {
        val client = FakePeopleDirectoryClient { queryFailure = FAILURE }

        assertThat(runCatching { client.queryGroups(FAMILY_QUERY) }.exceptionOrNull())
            .isSameInstanceAs(FAILURE)
    }

    @Test
    fun queryFailure_isThrownByObserveGroups() = runTest {
        val client = FakePeopleDirectoryClient { queryFailure = FAILURE }

        assertThat(runCatching { client.observeGroups(FAMILY_QUERY).first() }.exceptionOrNull())
            .isSameInstanceAs(FAILURE)
    }

    @Test
    fun queryFailure_doesNotAffectIsAvailable() = runTest {
        val client = FakePeopleDirectoryClient { queryFailure = FAILURE }

        assertThat(client.isAvailable()).isTrue()
    }

    @Test
    fun queryFailure_setWhileCollecting_terminatesTheFlow() = runTest {
        val client = FakePeopleDirectoryClient()
        var thrown: Throwable? = null
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            runCatching { client.observePersons(PHONE_QUERY).collect {} }.onFailure { thrown = it }
        }

        client.update { queryFailure = FAILURE }

        assertThat(thrown).isSameInstanceAs(FAILURE)
    }

    // interactionHandler

    @Test
    fun interactionHandler_returnsItsPendingIntent() = runTest {
        val pendingIntent =
            PendingIntent.getActivity(
                ApplicationProvider.getApplicationContext(),
                0,
                Intent(),
                PendingIntent.FLAG_IMMUTABLE,
            )
        val client = FakePeopleDirectoryClient { interactionHandler = { pendingIntent } }

        assertThat(client.createInteractionRequest(INTERACTION)).isSameInstanceAs(pendingIntent)
    }

    @Test
    fun interactionHandler_receivesTheInteraction() = runTest {
        var received: Any? = null
        val client = FakePeopleDirectoryClient {
            interactionHandler = {
                received = it
                null
            }
        }

        client.createInteractionRequest(INTERACTION)

        assertThat(received).isEqualTo(INTERACTION)
    }

    // update

    @Test
    fun update_appliesItsChangesTogether() = runTest {
        val client = FakePeopleDirectoryClient { markUnhandled(VOIP) }
        val results = collectAll(client.observePersons(PHONE_QUERY))

        client.update {
            putPerson(alice, phone)
            clearUnhandled()
        }

        assertThat(results)
            .containsExactly(
                personQueryResult(PHONE_QUERY) { addUnhandled(PHONE_QUERY) },
                personQueryResult(PHONE_QUERY) { addMatch(alice, phone) },
            )
            .inOrder()
    }

    @Test
    fun update_thatThrows_changesNothing() = runTest {
        val client = FakePeopleDirectoryClient { putPerson(alice, phone) }

        assertThrows(IllegalStateException::class.java) {
            client.update {
                removePerson(alice.id)
                error("Boom")
            }
        }

        assertThat(client.queryPersons(PHONE_QUERY).matches).hasSize(1)
    }

    @Test
    fun update_fromWithinAnUpdate_throws() {
        val client = FakePeopleDirectoryClient()

        assertThrows(IllegalStateException::class.java) {
            client.update { client.update { putPerson(alice) } }
        }
    }

    // observe*

    @Test
    fun observePersons_emitsTheCurrentResultWhenCollected() = runTest {
        val client = FakePeopleDirectoryClient { putPerson(alice, phone) }

        val results = collectAll(client.observePersons(PHONE_QUERY))

        assertThat(results)
            .containsExactly(personQueryResult(PHONE_QUERY) { addMatch(alice, phone) })
    }

    @Test
    fun observePersons_doesNotRepeatAnUnchangedResult() = runTest {
        val client = FakePeopleDirectoryClient { putPerson(alice, phone) }
        val results = collectAll(client.observePersons(PHONE_QUERY))

        client.update { putPerson(bob, otherPhone) }

        assertThat(results).hasSize(1)
    }

    @Test
    fun observeGroups_emitsEachChangedResult() = runTest {
        val client = FakePeopleDirectoryClient()
        val results = collectAll(client.observeGroups(FAMILY_QUERY))

        client.update { putGroup(family) }

        assertThat(results.map { it.matches })
            .containsExactly(emptySet<GroupMatch>(), setOf(GroupMatch(family, setOf(familyKey))))
            .inOrder()
    }

    @Test
    fun observeDirectories_emitsEachChangedList() = runTest {
        val client = FakePeopleDirectoryClient()
        val results = collectAll(client.observeDirectories())

        client.update { putDirectory(VOIP) }

        assertThat(results)
            .containsExactly(
                emptyList<DirectoryInfo>(),
                listOf(DirectoryInfo(VOIP, "$VOIP.people")),
            )
            .inOrder()
    }

    // History

    @Test
    fun personQueries_recordsQueryPersonsCallsInOrder() = runTest {
        val client = FakePeopleDirectoryClient()
        val otherQuery = personQuery(CHAT) { addEmails(EMAIL) }

        client.queryPersons(PHONE_QUERY)
        client.queryPersons(otherQuery)

        assertThat(client.personQueries).containsExactly(PHONE_QUERY, otherQuery).inOrder()
    }

    @Test
    fun personQueries_recordsObservePersonsOnlyWhenCollected() = runTest {
        val client = FakePeopleDirectoryClient()

        val flow = client.observePersons(PHONE_QUERY)
        val beforeCollection = client.personQueries
        flow.first()

        assertThat(beforeCollection).isEmpty()
        assertThat(client.personQueries).containsExactly(PHONE_QUERY)
    }

    @Test
    fun groupQueries_recordsQueryAndObserveGroupsCalls() = runTest {
        val client = FakePeopleDirectoryClient()

        client.queryGroups(FAMILY_QUERY)
        client.observeGroups(FAMILY_QUERY).first()

        assertThat(client.groupQueries).containsExactly(FAMILY_QUERY, FAMILY_QUERY)
    }

    @Test
    fun interactionRequests_recordsEveryInteraction() = runTest {
        val client = FakePeopleDirectoryClient { isAvailable = false }

        client.createInteractionRequest(INTERACTION)

        assertThat(client.interactionRequests).containsExactly(INTERACTION)
    }

    @Test
    fun clearHistory_clearsEveryHistory() = runTest {
        val client = FakePeopleDirectoryClient()
        client.queryPersons(PHONE_QUERY)
        client.queryGroups(FAMILY_QUERY)
        client.createInteractionRequest(INTERACTION)

        client.clearHistory()

        assertThat(client.personQueries).isEmpty()
        assertThat(client.groupQueries).isEmpty()
        assertThat(client.interactionRequests).isEmpty()
    }

    // Validation and additional coverage

    @Test
    fun putDirectory_emptyAuthority_throws() {
        assertThrows(IllegalArgumentException::class.java) {
            FakePeopleDirectoryClient { putDirectory(VOIP, "") }
        }
    }

    @Test
    fun putPerson_keepsTheAuthorityOfItsRegisteredDirectory() = runTest {
        val client = FakePeopleDirectoryClient {
            putDirectory(VOIP, VOIP_AUTHORITY)
            putPerson(alice)
        }

        assertThat(client.queryDirectories()).containsExactly(DirectoryInfo(VOIP, VOIP_AUTHORITY))
    }

    @Test
    fun putPerson_iterable_matchesTheCriteria() = runTest {
        val client = FakePeopleDirectoryClient { putPerson(alice, listOf(phone)) }

        assertThat(client.queryPersons(PHONE_QUERY).matches)
            .containsExactly(PersonMatch(alice, setOf(phone)))
    }

    @Test
    fun putPerson_iterable_readsTheCriteriaOnce() = runTest {
        val singlePass = sequenceOf(phone).constrainOnce().asIterable()
        val client = FakePeopleDirectoryClient { putPerson(alice, singlePass) }

        assertThat(client.queryPersons(PHONE_QUERY).matches)
            .containsExactly(PersonMatch(alice, setOf(phone)))
    }

    @Test
    fun putPerson_withItsOwnLookupKey_isAccepted() = runTest {
        val ownKey = Criterion.PersonLookupKey("alice")
        val client = FakePeopleDirectoryClient { putPerson(alice, ownKey) }

        assertThat(client.queryPersons(personQuery(VOIP) { addLookupKeys("alice") }).matches)
            .containsExactly(PersonMatch(alice, setOf(ownKey)))
    }

    @Test
    fun putPerson_emptyDirectoryPackage_throws() {
        assertThrows(IllegalArgumentException::class.java) {
            FakePeopleDirectoryClient { putPerson(person(PersonId("", "alice"))) }
        }
    }

    @Test
    fun putPerson_severalPersonsWithTheSameCriterion_matchesEach() = runTest {
        val client = FakePeopleDirectoryClient {
            putPerson(alice, phone)
            putPerson(bob, phone)
        }

        assertThat(client.queryPersons(PHONE_QUERY).matches)
            .containsExactly(PersonMatch(alice, setOf(phone)), PersonMatch(bob, setOf(phone)))
    }

    @Test
    fun putPerson_inSeveralDirectories_matchesInEach() = runTest {
        val chatAlice = person(PersonId(CHAT, "alice"))
        val client = FakePeopleDirectoryClient {
            putPerson(alice, phone)
            putPerson(chatAlice, phone)
        }
        val query = personQuery(listOf(VOIP, CHAT)) { addPhones(PHONE) }

        assertThat(client.queryPersons(query).matches)
            .containsExactly(PersonMatch(alice, setOf(phone)), PersonMatch(chatAlice, setOf(phone)))
    }

    @Test
    fun putGroup_sameGroupAgain_replacesTheGroup() = runTest {
        val renamed = family.copy { displayName = "Relatives" }
        val client = FakePeopleDirectoryClient {
            putGroup(family)
            putGroup(renamed)
        }

        assertThat(client.queryGroups(FAMILY_QUERY).matches)
            .containsExactly(GroupMatch(renamed, setOf(familyKey)))
    }

    @Test
    fun removeDirectory_keepsOtherDirectories() = runTest {
        val chatAlice = person(PersonId(CHAT, "alice"))
        val query = personQuery(listOf(VOIP, CHAT)) { addPhones(PHONE) }
        val client = FakePeopleDirectoryClient {
            putPerson(alice, phone)
            putPerson(chatAlice, phone)
            markUnhandled(VOIP)
        }

        client.update { removeDirectory(CHAT) }

        assertThat(client.queryPersons(query))
            .isEqualTo(personQueryResult(query) { addUnhandled(VOIP) })
    }

    @Test
    fun removeDirectory_clearsItsUnhandledQueryMarks() = runTest {
        val client = FakePeopleDirectoryClient { markUnhandled(PHONE_QUERY) }

        client.update { removeDirectory(VOIP) }

        assertThat(client.queryPersons(PHONE_QUERY).unhandledQuery.isEmpty()).isTrue()
    }

    @Test
    fun markUnhandledDirectory_emptyPackage_throws() {
        assertThrows(IllegalArgumentException::class.java) {
            FakePeopleDirectoryClient { markUnhandled("") }
        }
    }

    @Test
    fun isAvailable_setBackToTrue_servesTheRecordsAgain() = runTest {
        val client = FakePeopleDirectoryClient {
            putPerson(alice, phone)
            isAvailable = false
        }

        client.update { isAvailable = true }

        assertThat(client.queryPersons(PHONE_QUERY).matches)
            .containsExactly(PersonMatch(alice, setOf(phone)))
    }

    @Test
    fun queryFailure_cleared_answersReadsAgain() = runTest {
        val client = FakePeopleDirectoryClient { queryFailure = FAILURE }

        client.update { queryFailure = null }

        assertThat(client.queryPersons(PHONE_QUERY)).isEqualTo(personQueryResult(PHONE_QUERY))
    }

    @Test
    fun queryFailure_doesNotAffectCreateInteractionRequest() = runTest {
        var handled = false
        val client = FakePeopleDirectoryClient {
            queryFailure = FAILURE
            interactionHandler = {
                handled = true
                null
            }
        }

        client.createInteractionRequest(INTERACTION)

        assertThat(handled).isTrue()
    }

    @Test
    fun queryPersons_emptyQuery_isAnsweredDespiteQueryFailure() = runTest {
        val emptyQuery = personQueryResult(PHONE_QUERY).unhandledQuery
        val client = FakePeopleDirectoryClient { queryFailure = FAILURE }

        val result = client.queryPersons(emptyQuery)

        assertThat(result.matches).isEmpty()
        assertThat(result.handledQuery.isEmpty()).isTrue()
    }

    @Test
    fun queryGroups_emptyQuery_isAnsweredDespiteQueryFailure() = runTest {
        val emptyQuery = groupQueryResult(FAMILY_QUERY).unhandledQuery
        val client = FakePeopleDirectoryClient { queryFailure = FAILURE }

        assertThat(client.queryGroups(emptyQuery).matches).isEmpty()
    }

    @Test
    fun update_fromACollectorOfAnEarlierUpdate_appliesTheChange() = runTest {
        val client = FakePeopleDirectoryClient()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            client.observeDirectories().collect { directories ->
                // Runs inside the next update's state assignment.
                if (directories.isNotEmpty()) client.update { putPerson(alice, phone) }
            }
        }

        client.update { putDirectory(VOIP) }

        assertThat(client.queryPersons(PHONE_QUERY).matches)
            .containsExactly(PersonMatch(alice, setOf(phone)))
    }

    @Test
    fun personQueries_recordsEachCollectionOfAFlow() = runTest {
        val client = FakePeopleDirectoryClient()
        val flow = client.observePersons(PHONE_QUERY)

        flow.first()
        flow.first()

        assertThat(client.personQueries).containsExactly(PHONE_QUERY, PHONE_QUERY)
    }

    @Test
    fun personQueries_recordsQueriesThatThrow() = runTest {
        val client = FakePeopleDirectoryClient { queryFailure = FAILURE }

        runCatching { client.queryPersons(PHONE_QUERY) }

        assertThat(client.personQueries).containsExactly(PHONE_QUERY)
    }

    @Test
    fun personQueries_returnsASnapshot() = runTest {
        val client = FakePeopleDirectoryClient()
        client.queryPersons(PHONE_QUERY)
        val snapshot = client.personQueries

        client.clearHistory()
        client.queryPersons(PHONE_QUERY)
        client.queryPersons(PHONE_QUERY)

        assertThat(snapshot).containsExactly(PHONE_QUERY)
    }

    /** Collects [flow] in the background and returns the live list of the values it emitted. */
    private fun <T> TestScope.collectAll(flow: Flow<T>): List<T> {
        val values = mutableListOf<T>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { flow.toList(values) }
        return values
    }

    private companion object {
        const val VOIP = "com.example.voip"
        const val CHAT = "com.example.chat"
        const val VOIP_AUTHORITY = "com.example.voip.directory"
        const val PHONE = "+16505550100"
        const val OTHER_PHONE = "+16505550101"
        const val EMAIL = "alice@example.com"
        const val FAMILY = "family"
        val phone = Criterion.Phone(PHONE)
        val otherPhone = Criterion.Phone(OTHER_PHONE)
        val email = Criterion.Email(EMAIL)
        val familyKey = Criterion.GroupLookupKey(FAMILY)
        val PHONE_QUERY = personQuery(VOIP) { addPhones(PHONE) }
        val FAMILY_QUERY = groupQuery(CHAT) { addLookupKeys(FAMILY) }
        val INTERACTION = peopleInteraction(PersonId(VOIP, "alice"), Capability.VIDEO)
        val FAILURE = SecurityException("READ_CONTACTS not granted")
    }
}
