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

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.people.Capability
import androidx.people.PeopleDirectoryContentProvider
import androidx.people.PersonId
import androidx.people.client.PeopleDirectoryClient
import androidx.people.internal.PeopleBackendResolver
import androidx.people.peopleInteraction
import androidx.people.personQuery
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.MediumTest
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.people.peopleprovider.PeopleContractCompat.Persons
import com.google.android.gms.people.peopleprovider.PeopleProviderPerson
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Exercises this artifact through the public [PeopleDirectoryClient] and
 * [PeopleDirectoryContentProvider] APIs, with [PlayServicesPeopleBackendFactory] backed by
 * in-memory Google Play services clients.
 */
@RunWith(AndroidJUnit4::class)
@MediumTest
class PlayServicesPeopleDirectoryClientDeviceTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val client = PeopleDirectoryClient.create(context)
    private val providerClient = FakeGmsPeopleProviderCompatClient()
    private val directoryClient = FakeGmsPeopleDirectoryCompatClient()

    @Before
    fun useInMemoryGooglePlayServices() {
        PeopleBackendResolver.setPlayServicesFactoryForTesting(
            PlayServicesPeopleBackendFactory(
                checkGooglePlayServicesAvailability = { ConnectionResult.SUCCESS },
                createProviderClient = { providerClient },
                createDirectoryClient = { directoryClient },
            )
        )
    }

    @After
    fun restoreGooglePlayServices() {
        PeopleBackendResolver.setPlayServicesFactoryForTesting(null)
    }

    @Test
    fun create_resolvesThePlayServicesBackend() = runDeviceTest {
        assertThat(PeopleBackendResolver.resolve(context))
            .isInstanceOf(PlayServicesPeopleBackend::class.java)
    }

    @Test
    fun queryPersons_returnsMatchesFromGooglePlayServices() = runDeviceTest {
        providerClient.persons = listOf(gmsPerson("p1", "Alice"))

        val result = client.queryPersons(personQuery(VOIP) { addPhones(PHONE_1) })

        assertThat(result.matches.map { it.person.id }).containsExactly(PersonId(VOIP, "p1"))
        assertThat(result.matches.single().person.displayName).isEqualTo("Alice")
    }

    @Test
    fun observePersons_stopsObservingGooglePlayServicesWhenCollectionStops() = runDeviceTest {
        val listenerRemoved = CompletableDeferred<Unit>()
        providerClient.onListenerRemoved = { listenerRemoved.complete(Unit) }

        client.observePersons(personQuery(VOIP) { addPhones(PHONE_1) }).first()

        listenerRemoved.await()
        assertThat(providerClient.listeners).isEmpty()
    }

    @Test
    fun createInteractionRequest_returnsThePendingIntentFromGooglePlayServices() = runDeviceTest {
        val pendingIntent =
            PendingIntent.getActivity(context, 0, Intent(), PendingIntent.FLAG_IMMUTABLE)
        providerClient.interactionPendingIntent = pendingIntent

        val result =
            client.createInteractionRequest(
                peopleInteraction(PersonId(VOIP, "p1"), Capability.VIDEO)
            )

        assertThat(result).isEqualTo(pendingIntent)
        assertThat(providerClient.interactionRequests).hasSize(1)
    }

    @Test
    fun notifyAndRefresh_fromAPeopleDirectory_reachGooglePlayServices() = runDeviceTest {
        assertThat(
                PeopleDirectoryContentProvider.notifyPersonsChanged(context) {
                    addPhones(PHONE_1)
                }
            )
            .isTrue()
        assertThat(PeopleDirectoryContentProvider.requestRefresh(context)).isTrue()

        assertThat(directoryClient.notifyRequests).hasSize(1)
        assertThat(directoryClient.refreshRequestCount).isEqualTo(1)
    }

    @Test
    fun queryPersons_whenGooglePlayServicesRejectsTheClient_throwsSecurityException() =
        runDeviceTest {
            // How Google Play services rejects a client application that is not allowed to read.
            providerClient.failure = SecurityException("Caller is not allowed")

            val failure = runCatching {
                client.queryPersons(personQuery(VOIP) { addPhones(PHONE_1) })
            }
                .exceptionOrNull()

            assertThat(failure).isInstanceOf(SecurityException::class.java)
        }

    @Test
    fun notify_whenGooglePlayServicesRejectsTheDirectory_returnsFalse() = runDeviceTest {
        // How Google Play services rejects a People Directory application that is not allowed.
        directoryClient.failure = SecurityException("Caller is not an allowed directory")

        assertThat(
                PeopleDirectoryContentProvider.notifyPersonsChanged(context) {
                    addPhones(PHONE_1)
                }
            )
            .isFalse()
        assertThat(PeopleDirectoryContentProvider.requestRefresh(context)).isFalse()
    }

    private companion object {
        const val VOIP = "com.example.voip"
        const val PHONE_1 = "+16505550100"

        // Bounds each test, since the in-memory clients answer at once and nothing should block.
        const val TIMEOUT_MS = 10_000L

        fun runDeviceTest(block: suspend CoroutineScope.() -> Unit) = runBlocking {
            withTimeout(TIMEOUT_MS, block)
        }

        fun gmsPerson(lookupKey: String, displayName: String): PeopleProviderPerson =
            PeopleProviderPerson.builder()
                .setLookupKey(lookupKey)
                .setDisplayName(displayName)
                .setPackageName(VOIP)
                .setMatchedSelectionType(Persons.Query.SELECTION_TYPE_PHONE)
                .setMatchedSelectionValue(PHONE_1)
                .build()
    }
}
