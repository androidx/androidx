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

package androidx.people.testing.internal

import android.app.PendingIntent
import androidx.people.Criterion
import androidx.people.DirectoryInfo
import androidx.people.Group
import androidx.people.GroupId
import androidx.people.GroupMatch
import androidx.people.GroupQuery
import androidx.people.GroupQueryResult
import androidx.people.PeopleInteraction
import androidx.people.Person
import androidx.people.PersonId
import androidx.people.PersonMatch
import androidx.people.PersonQuery
import androidx.people.PersonQueryResult
import androidx.people.groupQueryOf
import androidx.people.internal.failedGroupQueryResultOf
import androidx.people.internal.failedPersonQueryResultOf
import androidx.people.internal.groupQueryResultOf
import androidx.people.internal.personQueryResultOf
import androidx.people.personQueryOf

/** A stored [person] and every criterion that matches it, including its own lookup key. */
internal class StoredPerson(val person: Person, val criteria: Set<Criterion>)

/**
 * An immutable snapshot of what `FakePeopleDirectoryClient` serves, and how it answers queries.
 *
 * Queries are answered the way a People Provider answers them: only the criteria of the query are
 * reported, each echoed as supplied, every person or group is reported at most once with every
 * criterion it matched, and a criterion is either unhandled or handled, never both.
 */
internal class FakePeopleState(
    val isAvailable: Boolean = true,
    val queryFailure: Exception? = null,
    val interactionHandler: (PeopleInteraction) -> PendingIntent? = { null },
    val directories: Map<String, DirectoryInfo> = emptyMap(),
    val persons: Map<PersonId, StoredPerson> = emptyMap(),
    val groups: Map<GroupId, Group> = emptyMap(),
    val unhandledDirectories: Set<String> = emptySet(),
    val unhandledPersonCriteria: Map<String, Set<Criterion>> = emptyMap(),
    val unhandledGroupCriteria: Map<String, Set<Criterion>> = emptyMap(),
) {
    fun queryDirectories(): List<DirectoryInfo> {
        if (!isAvailable) return emptyList()
        queryFailure?.let { throw it }
        return directories.values.toList()
    }

    fun queryPersons(query: PersonQuery): PersonQueryResult {
        // Nothing is read for an empty query, like the real backends, or without a provider.
        if (query.isEmpty() || !isAvailable) return failedPersonQueryResultOf(query)
        queryFailure?.let { throw it }
        val unhandled =
            unhandledIn(query.directoryPackages, query::criteriaFor, unhandledPersonCriteria)
        val handled = handledIn(query.directoryPackages, query::criteriaFor, unhandled)
        val matches =
            persons.values.mapNotNullTo(LinkedHashSet()) { stored ->
                val queried = handled[stored.person.id.directoryPackage].orEmpty()
                val matched = queried.filterTo(LinkedHashSet()) { it in stored.criteria }
                if (matched.isEmpty()) null else PersonMatch(stored.person, matched)
            }
        return personQueryResultOf(query, matches, personQueryOf(unhandled))
    }

    fun queryGroups(query: GroupQuery): GroupQueryResult {
        if (query.isEmpty() || !isAvailable) return failedGroupQueryResultOf(query)
        queryFailure?.let { throw it }
        val unhandled =
            unhandledIn(query.directoryPackages, query::criteriaFor, unhandledGroupCriteria)
        val handled = handledIn(query.directoryPackages, query::criteriaFor, unhandled)
        // A group matches only its own lookup key, so look each one up directly.
        val matches =
            handled.flatMapTo(LinkedHashSet()) { (directoryPackage, criteria) ->
                criteria.filterIsInstance<Criterion.GroupLookupKey>().mapNotNull { key ->
                    groups[GroupId(directoryPackage, key.key)]?.let { GroupMatch(it, setOf(key)) }
                }
            }
        return groupQueryResultOf(query, matches, groupQueryOf(unhandled))
    }

    fun createInteractionRequest(interaction: PeopleInteraction): PendingIntent? =
        if (isAvailable) interactionHandler(interaction) else null

    /**
     * Returns the unhandled criteria of a query, keyed by directory package: every criterion
     * addressed to an unhandled directory, and the criteria marked in [markedCriteria].
     */
    private fun unhandledIn(
        directoryPackages: Set<String>,
        criteriaFor: (String) -> Set<Criterion>,
        markedCriteria: Map<String, Set<Criterion>>,
    ): Map<String, Set<Criterion>> = directoryPackages.associateWith { directoryPackage ->
        val marked = markedCriteria[directoryPackage]
        when {
            directoryPackage in unhandledDirectories -> criteriaFor(directoryPackage)
            marked.isNullOrEmpty() -> emptySet()
            else -> criteriaFor(directoryPackage).filterTo(LinkedHashSet()) { it in marked }
        }
    }

    /**
     * Returns the criteria of a query that are not [unhandled], in query order, keyed by directory
     * package. Directories with no handled criterion are omitted.
     */
    private fun handledIn(
        directoryPackages: Set<String>,
        criteriaFor: (String) -> Set<Criterion>,
        unhandled: Map<String, Set<Criterion>>,
    ): Map<String, Set<Criterion>> =
        directoryPackages
            .associateWith { criteriaFor(it) - unhandled[it].orEmpty() }
            .filterValues { it.isNotEmpty() }
}
