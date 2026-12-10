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
import androidx.people.Criterion
import androidx.people.DirectoryInfo
import androidx.people.Group
import androidx.people.GroupId
import androidx.people.GroupQuery
import androidx.people.MatchResult
import androidx.people.PeopleInteraction
import androidx.people.PeopleQueryDsl
import androidx.people.Person
import androidx.people.PersonId
import androidx.people.PersonQuery
import androidx.people.client.PeopleDirectoryClient
import androidx.people.testing.internal.FakePeopleState
import androidx.people.testing.internal.StoredPerson

/**
 * Receiver scope for configuring what a [FakePeopleDirectoryClient] serves, used by its constructor
 * and by [FakePeopleDirectoryClient.update].
 *
 * The People Directory data has two independent parts:
 * - The records: the directories, persons, and groups that queries can match.
 * - The unhandled state: the criteria that the People Directory applications did not evaluate, for
 *   example because their data is not cached yet. An unhandled criterion is reported as
 *   [MatchResult.Unhandled] whether or not a record matches it.
 *
 * Changes made in one block are applied together, so collectors of the client's flows see at most
 * one new result for them.
 */
@PeopleQueryDsl
public class FakePeopleDirectoryClientScope internal constructor(state: FakePeopleState) {

    /**
     * Whether the People Directory can be read, `true` by default.
     *
     * When `false`, the client behaves as on a device without a People Provider:
     * [PeopleDirectoryClient.isAvailable] returns `false`, no directory is registered, every
     * criterion of every query is unhandled, and interaction requests return `null`, regardless of
     * the rest of this configuration.
     */
    public var isAvailable: Boolean = state.isAvailable

    /**
     * The exception thrown by every read of the client, or `null`, the default, to answer reads
     * normally.
     *
     * Applies to the `query*` functions, and terminates the flows of the `observe*` functions, for
     * example to simulate a missing `READ_CONTACTS` grant with a [SecurityException]. Ignored while
     * [isAvailable] is `false`, since no People Provider is read then, and for empty queries, which
     * are answered without reading it. Does not affect
     * [PeopleDirectoryClient.createInteractionRequest]; to make that fail, throw from
     * [interactionHandler].
     */
    public var queryFailure: Exception? = state.queryFailure

    /**
     * Returns the [PendingIntent] that [PeopleDirectoryClient.createInteractionRequest] returns for
     * an interaction, or `null` to decline it. Declines every interaction by default.
     */
    public var interactionHandler: (PeopleInteraction) -> PendingIntent? = state.interactionHandler

    private val directories = LinkedHashMap(state.directories)
    private val persons = LinkedHashMap(state.persons)
    private val groups = LinkedHashMap(state.groups)
    private val unhandledDirectories = LinkedHashSet(state.unhandledDirectories)
    private val unhandledPersonCriteria = state.unhandledPersonCriteria.toMutableCopy()
    private val unhandledGroupCriteria = state.unhandledGroupCriteria.toMutableCopy()

    /**
     * Registers the People Directory application [packageName], replacing the provider authority of
     * a directory already registered for it.
     *
     * Directories are reported in the order they were first registered. [putPerson] and [putGroup]
     * register the directory of their record if needed, so call this only to register a directory
     * without records, or with a specific [providerAuthority].
     *
     * @param packageName the package name of the People Directory application.
     * @param providerAuthority the authority reported in [DirectoryInfo.providerAuthority],
     *   `<packageName>.people` by default.
     * @throws IllegalArgumentException if [packageName] or [providerAuthority] is empty.
     */
    public fun putDirectory(
        packageName: String,
        providerAuthority: String = "$packageName.people",
    ) {
        require(packageName.isNotEmpty()) { "A directory package must not be empty." }
        require(providerAuthority.isNotEmpty()) { "A provider authority must not be empty." }
        directories[packageName] = DirectoryInfo(packageName, providerAuthority)
    }

    /**
     * Unregisters the People Directory application [packageName], together with its persons,
     * groups, and unhandled state.
     *
     * @param packageName the package name of the People Directory application.
     */
    public fun removeDirectory(packageName: String) {
        directories.remove(packageName)
        persons.keys.removeAll { it.directoryPackage == packageName }
        groups.keys.removeAll { it.directoryPackage == packageName }
        clearUnhandled(packageName)
    }

    /**
     * Stores [person], replacing any person with the same [Person.id], and registers its People
     * Directory application if needed.
     *
     * The person always matches its own [Criterion.PersonLookupKey]. [criteria] adds the other
     * criteria that match it, such as its phone numbers, email addresses, and the
     * [Criterion.GroupLookupKey] of each group it belongs to. Criteria are matched by exact value,
     * as supplied.
     *
     * @param person the person to store.
     * @param criteria the criteria that match [person], besides its own lookup key.
     * @throws IllegalArgumentException if [criteria] contain a [Criterion.PersonLookupKey] other
     *   than the person's own, or if the directory package of [person] is empty.
     */
    public fun putPerson(person: Person, vararg criteria: Criterion) {
        putPerson(person, criteria.asList())
    }

    /**
     * Stores [person], replacing any person with the same [Person.id], and registers its People
     * Directory application if needed.
     *
     * The person always matches its own [Criterion.PersonLookupKey]. [criteria] adds the other
     * criteria that match it, such as its phone numbers, email addresses, and the
     * [Criterion.GroupLookupKey] of each group it belongs to. Criteria are matched by exact value,
     * as supplied.
     *
     * @param person the person to store.
     * @param criteria the criteria that match [person], besides its own lookup key.
     * @throws IllegalArgumentException if [criteria] contain a [Criterion.PersonLookupKey] other
     *   than the person's own, or if the directory package of [person] is empty.
     */
    public fun putPerson(person: Person, criteria: Iterable<Criterion>) {
        val ownKey = Criterion.PersonLookupKey(person.id.lookupKey)
        // Reads criteria once, so that single-pass iterables work.
        val storedCriteria = linkedSetOf<Criterion>(ownKey)
        for (criterion in criteria) {
            require(criterion !is Criterion.PersonLookupKey || criterion == ownKey) {
                "$criterion is not the lookup key of ${person.id}"
            }
            storedCriteria += criterion
        }
        registerDirectoryOf(person.id.directoryPackage)
        persons[person.id] = StoredPerson(person, storedCriteria)
    }

    /**
     * Removes the person identified by [id], if any.
     *
     * @param id the identifier of the person to remove.
     */
    public fun removePerson(id: PersonId) {
        persons.remove(id)
    }

    /**
     * Stores [group], replacing any group with the same [Group.id], and registers its People
     * Directory application if needed.
     *
     * The group matches its own [Criterion.GroupLookupKey]. To add a member, pass that key to
     * [putPerson].
     *
     * @param group the group to store.
     * @throws IllegalArgumentException if the directory package of [group] is empty.
     */
    public fun putGroup(group: Group) {
        registerDirectoryOf(group.id.directoryPackage)
        groups[group.id] = group
    }

    /**
     * Removes the group identified by [id], if any.
     *
     * @param id the identifier of the group to remove.
     */
    public fun removeGroup(id: GroupId) {
        groups.remove(id)
    }

    /**
     * Marks every criterion addressed to the People Directory application [directoryPackage] as
     * unhandled, for example to simulate a directory that has not synced yet or timed out.
     *
     * @param directoryPackage the package of the People Directory application.
     * @throws IllegalArgumentException if [directoryPackage] is empty.
     */
    public fun markUnhandled(directoryPackage: String) {
        require(directoryPackage.isNotEmpty()) { "A directory package must not be empty." }
        unhandledDirectories += directoryPackage
    }

    /**
     * Marks every person criterion of [query] as unhandled.
     *
     * @param query the criteria to mark, keyed by directory.
     */
    public fun markUnhandled(query: PersonQuery) {
        unhandledPersonCriteria.addAll(query.directoryPackages, query::criteriaFor)
    }

    /**
     * Marks every group criterion of [query] as unhandled.
     *
     * @param query the criteria to mark, keyed by directory.
     */
    public fun markUnhandled(query: GroupQuery) {
        unhandledGroupCriteria.addAll(query.directoryPackages, query::criteriaFor)
    }

    /**
     * Clears all unhandled state of the People Directory application [directoryPackage], so that
     * every criterion addressed to it is handled.
     *
     * @param directoryPackage the package of the People Directory application.
     */
    public fun clearUnhandled(directoryPackage: String) {
        unhandledDirectories -= directoryPackage
        unhandledPersonCriteria.remove(directoryPackage)
        unhandledGroupCriteria.remove(directoryPackage)
    }

    /**
     * Clears the unhandled marks of the person criteria of [query]. Criteria addressed to a
     * directory marked unhandled with [markUnhandled] remain unhandled.
     *
     * @param query the criteria to clear, keyed by directory.
     */
    public fun clearUnhandled(query: PersonQuery) {
        unhandledPersonCriteria.removeAll(query.directoryPackages, query::criteriaFor)
    }

    /**
     * Clears the unhandled marks of the group criteria of [query]. Criteria addressed to a
     * directory marked unhandled with [markUnhandled] remain unhandled.
     *
     * @param query the criteria to clear, keyed by directory.
     */
    public fun clearUnhandled(query: GroupQuery) {
        unhandledGroupCriteria.removeAll(query.directoryPackages, query::criteriaFor)
    }

    /** Clears all unhandled state, so that every criterion is handled. */
    public fun clearUnhandled() {
        unhandledDirectories.clear()
        unhandledPersonCriteria.clear()
        unhandledGroupCriteria.clear()
    }

    internal fun build(): FakePeopleState =
        FakePeopleState(
            isAvailable = isAvailable,
            queryFailure = queryFailure,
            interactionHandler = interactionHandler,
            directories = directories.toMap(),
            persons = persons.toMap(),
            groups = groups.toMap(),
            unhandledDirectories = unhandledDirectories.toSet(),
            unhandledPersonCriteria = unhandledPersonCriteria.toImmutableCopy(),
            unhandledGroupCriteria = unhandledGroupCriteria.toImmutableCopy(),
        )

    private fun registerDirectoryOf(directoryPackage: String) {
        if (directoryPackage !in directories) putDirectory(directoryPackage)
    }
}

private fun Map<String, Set<Criterion>>.toMutableCopy(): MutableMap<String, MutableSet<Criterion>> =
    mapValuesTo(LinkedHashMap()) { (_, criteria) -> LinkedHashSet(criteria) }

private fun Map<String, Set<Criterion>>.toImmutableCopy(): Map<String, Set<Criterion>> =
    entries
        .filter { (_, criteria) -> criteria.isNotEmpty() }
        .associate { (directoryPackage, criteria) -> directoryPackage to criteria.toSet() }

private fun MutableMap<String, MutableSet<Criterion>>.addAll(
    directoryPackages: Set<String>,
    criteriaFor: (String) -> Set<Criterion>,
) {
    for (directoryPackage in directoryPackages) {
        getOrPut(directoryPackage) { LinkedHashSet() } += criteriaFor(directoryPackage)
    }
}

private fun MutableMap<String, MutableSet<Criterion>>.removeAll(
    directoryPackages: Set<String>,
    criteriaFor: (String) -> Set<Criterion>,
) {
    for (directoryPackage in directoryPackages) {
        get(directoryPackage)?.removeAll(criteriaFor(directoryPackage))
    }
}
