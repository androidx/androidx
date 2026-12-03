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

package androidx.people.playservices

import android.net.Uri
import androidx.people.Capability
import androidx.people.Criterion
import androidx.people.DirectoryInfo
import androidx.people.GroupId
import androidx.people.GroupMatch
import androidx.people.PersonId
import androidx.people.PersonMatch
import androidx.people.group
import androidx.people.groupQuery
import androidx.people.person
import androidx.people.personQuery
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.MediumTest
import com.google.android.gms.people.peopleprovider.PeopleContractCompat.Capability.TEXT_REACHABILITY
import com.google.android.gms.people.peopleprovider.PeopleContractCompat.Capability.VIDEO_REACHABILITY
import com.google.android.gms.people.peopleprovider.PeopleContractCompat.Groups
import com.google.android.gms.people.peopleprovider.PeopleContractCompat.Persons
import com.google.android.gms.people.peopleprovider.PeopleProviderDirectory
import com.google.android.gms.people.peopleprovider.PeopleProviderGroup
import com.google.android.gms.people.peopleprovider.PeopleProviderPerson
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Reads real Google Play services `DataHolder`-backed buffers on ART, which Robolectric cannot do,
 * through [PlayServicesPeopleBackend] and in-memory Google Play services clients.
 */
@RunWith(AndroidJUnit4::class)
@MediumTest
class PlayServicesPeopleBackendDeviceTest {

    private val providerClient = FakeGmsPeopleProviderCompatClient()
    private val directoryClient = FakeGmsPeopleDirectoryCompatClient()
    private val backend = PlayServicesPeopleBackend(providerClient, directoryClient, VOIP)

    @Test
    fun queryDirectories_readsDirectoriesFromGooglePlayServices() = runTest {
        providerClient.directories =
            listOf(
                PeopleProviderDirectory.builder()
                    .setPackageName(VOIP)
                    .setAuthority("$VOIP.people")
                    .build()
            )

        assertThat(backend.queryDirectories()).containsExactly(DirectoryInfo(VOIP, "$VOIP.people"))
    }

    @Test
    fun queryPersons_readsBufferAndMergesTheCriteriaOfOnePerson() = runTest {
        providerClient.persons =
            listOf(
                gmsPerson("p1", "Alice", Persons.Query.SELECTION_TYPE_PHONE, PHONE_1),
                gmsPerson("p1", "Alice", Persons.Query.SELECTION_TYPE_EMAIL, EMAIL_1),
            )

        val result =
            backend.queryPersons(
                personQuery(VOIP) {
                    addPhones(PHONE_1)
                    addEmails(EMAIL_1)
                }
            )

        assertThat(result.matches)
            .containsExactly(
                PersonMatch(
                    person(PersonId(VOIP, "p1")) {
                        displayName = "Alice"
                        photoUri = PHOTO_URI
                        capabilities = setOf(Capability.VIDEO, Capability.MESSAGE)
                        isKnown = true
                    },
                    setOf(Criterion.Phone(PHONE_1), Criterion.Email(EMAIL_1)),
                )
            )
    }

    @Test
    fun queryGroups_readsBuffer() = runTest {
        providerClient.groups =
            listOf(
                PeopleProviderGroup.builder()
                    .setLookupKey("g1")
                    .setDisplayName("Family")
                    .setPackageName(VOIP)
                    .setMatchedSelectionType(Groups.Query.SELECTION_TYPE_LOOKUP_KEY)
                    .setMatchedSelectionValue("g1")
                    .build()
            )

        val result = backend.queryGroups(groupQuery(VOIP) { addLookupKeys("g1") })

        assertThat(result.matches)
            .containsExactly(
                GroupMatch(
                    group(GroupId(VOIP, "g1")) { displayName = "Family" },
                    setOf(Criterion.GroupLookupKey("g1")),
                )
            )
    }

    @Test
    fun observePersons_reReadsBufferOnEachChangeAndStopsObservingWhenDone() = runTest {
        providerClient.persons =
            listOf(gmsPerson("p1", "Alice", Persons.Query.SELECTION_TYPE_PHONE, PHONE_1))
        val listenerRegistered = CompletableDeferred<Unit>()
        providerClient.onListenerAdded = { listenerRegistered.complete(Unit) }

        val emissions = async {
            backend.observePersons(personQuery(VOIP) { addPhones(PHONE_1) }).take(2).toList()
        }
        listenerRegistered.await()
        providerClient.persons =
            listOf(gmsPerson("p2", "Bob", Persons.Query.SELECTION_TYPE_PHONE, PHONE_1))
        providerClient.fireDataChanged()

        assertThat(
                emissions.await().map { result -> result.matches.map { it.person.id.lookupKey } }
            )
            .containsExactly(listOf("p1"), listOf("p2"))
            .inOrder()
        assertThat(providerClient.stoppedListeners).hasSize(1)
    }

    private companion object {
        const val VOIP = "com.example.voip"
        const val PHONE_1 = "+16505550100"
        const val EMAIL_1 = "alice@example.com"
        val PHOTO_URI: Uri = Uri.parse("https://example.com/alice.png")

        fun gmsPerson(
            lookupKey: String,
            displayName: String,
            matchedType: String,
            matchedValue: String,
        ): PeopleProviderPerson =
            PeopleProviderPerson.builder()
                .setLookupKey(lookupKey)
                .setDisplayName(displayName)
                .setPhotoUri(PHOTO_URI)
                .setPackageName(VOIP)
                .setCapabilities(VIDEO_REACHABILITY or TEXT_REACHABILITY)
                .setIsKnown(true)
                .setMatchedSelectionType(matchedType)
                .setMatchedSelectionValue(matchedValue)
                .build()
    }
}
