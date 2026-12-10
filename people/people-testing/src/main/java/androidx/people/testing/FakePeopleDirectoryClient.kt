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
import androidx.people.DirectoryInfo
import androidx.people.GroupQuery
import androidx.people.GroupQueryResult
import androidx.people.PeopleInteraction
import androidx.people.PersonQuery
import androidx.people.PersonQueryResult
import androidx.people.client.PeopleDirectoryClient
import androidx.people.testing.internal.FakePeopleState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart

/**
 * A [PeopleDirectoryClient] that serves People Directory data configured by the test, for unit
 * testing code that reads people and groups without a People Provider on the device.
 *
 * Inject it wherever the code under test expects a [PeopleDirectoryClient]. Configure what it
 * serves in the constructor, and change it during the test with [update]:
 * ```kotlin
 * val alicePhone = Criterion.Phone("+16505550100")
 * val alice = person(PersonId("com.example.voip", "alice")) { displayName = "Alice" }
 * val client = FakePeopleDirectoryClient {
 *     putDirectory("com.example.voip")
 *     markUnhandled("com.example.voip") // Not synced yet.
 * }
 * val viewModel = CallerIdViewModel(client)
 * // viewModel shows a pending state.
 *
 * client.update {
 *     putPerson(alice, alicePhone)
 *     clearUnhandled()
 * }
 * // viewModel shows Alice.
 * ```
 *
 * Queries are answered the way a People Provider answers them: each person or group is reported at
 * most once with every criterion of the query that it matches, criteria are echoed exactly as
 * supplied, and every criterion of the query is either handled or unhandled, never both. A
 * criterion that no record matches and that is not marked unhandled is handled with no match,
 * including criteria addressed to a directory that is not registered.
 *
 * The `observe*` flows emit the current result when collected, and again whenever an [update]
 * changes it. Like the flows of a real client, they skip intermediate results when updates come
 * faster than the collector, and do not repeat an unchanged result.
 *
 * This class is safe to use from multiple threads.
 *
 * @param block configures what the client serves. By default the People Directory is available and
 *   has no directories.
 */
public class FakePeopleDirectoryClient(block: FakePeopleDirectoryClientScope.() -> Unit = {}) :
    PeopleDirectoryClient {

    private val updateLock = Any()
    private val historyLock = Any()
    private val state =
        MutableStateFlow(FakePeopleDirectoryClientScope(FakePeopleState()).apply(block).build())
    private var isUpdating = false

    private val recordedPersonQueries = mutableListOf<PersonQuery>()
    private val recordedGroupQueries = mutableListOf<GroupQuery>()
    private val recordedInteractionRequests = mutableListOf<PeopleInteraction>()

    /**
     * Every person query this client received, in order, from both [queryPersons] and
     * [observePersons]. A flow counts once each time it is collected. Queries are recorded even
     * when [FakePeopleDirectoryClientScope.isAvailable] is `false` or
     * [FakePeopleDirectoryClientScope.queryFailure] makes them throw.
     */
    public val personQueries: List<PersonQuery>
        get() = synchronized(historyLock) { recordedPersonQueries.toList() }

    /**
     * Every group query this client received, in order, from both [queryGroups] and
     * [observeGroups], recorded like [personQueries].
     */
    public val groupQueries: List<GroupQuery>
        get() = synchronized(historyLock) { recordedGroupQueries.toList() }

    /**
     * Every interaction passed to [createInteractionRequest], in order, including the ones it
     * declines.
     */
    public val interactionRequests: List<PeopleInteraction>
        get() = synchronized(historyLock) { recordedInteractionRequests.toList() }

    /**
     * Changes what this client serves.
     *
     * The changes made in [block] are applied together once it returns, so collectors of the
     * `observe*` flows see at most one new result. If [block] throws, nothing is changed.
     *
     * @param block changes what this client serves.
     * @throws IllegalStateException if called from within the block of another [update].
     */
    public fun update(block: FakePeopleDirectoryClientScope.() -> Unit) {
        synchronized(updateLock) {
            check(!isUpdating) { "update must not be called from within an update block" }
            isUpdating = true
            val newState =
                try {
                    FakePeopleDirectoryClientScope(state.value).apply(block).build()
                } finally {
                    isUpdating = false
                }
            // Published after the block has finished, so that a collector resumed by this
            // assignment may itself call update.
            state.value = newState
        }
    }

    /** Clears [personQueries], [groupQueries], and [interactionRequests]. */
    public fun clearHistory() {
        synchronized(historyLock) {
            recordedPersonQueries.clear()
            recordedGroupQueries.clear()
            recordedInteractionRequests.clear()
        }
    }

    override suspend fun isAvailable(): Boolean = state.value.isAvailable

    override fun observeDirectories(): Flow<List<DirectoryInfo>> =
        state.map { it.queryDirectories() }.distinctUntilChanged()

    override suspend fun queryDirectories(): List<DirectoryInfo> = state.value.queryDirectories()

    override fun observePersons(query: PersonQuery): Flow<PersonQueryResult> =
        state
            .map { it.queryPersons(query) }
            .distinctUntilChanged()
            .onStart { record(recordedPersonQueries, query) }

    override suspend fun queryPersons(query: PersonQuery): PersonQueryResult {
        record(recordedPersonQueries, query)
        return state.value.queryPersons(query)
    }

    override fun observeGroups(query: GroupQuery): Flow<GroupQueryResult> =
        state
            .map { it.queryGroups(query) }
            .distinctUntilChanged()
            .onStart { record(recordedGroupQueries, query) }

    override suspend fun queryGroups(query: GroupQuery): GroupQueryResult {
        record(recordedGroupQueries, query)
        return state.value.queryGroups(query)
    }

    override suspend fun createInteractionRequest(interaction: PeopleInteraction): PendingIntent? {
        record(recordedInteractionRequests, interaction)
        return state.value.createInteractionRequest(interaction)
    }

    private fun <T> record(history: MutableList<T>, value: T) {
        synchronized(historyLock) { history += value }
    }
}
