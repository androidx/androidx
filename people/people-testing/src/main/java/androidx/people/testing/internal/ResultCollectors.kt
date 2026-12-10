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

import androidx.people.Criterion

/**
 * Collects the matches reported for a query result, merging the criteria of records reported more
 * than once.
 *
 * A record is identified by its directory package and its own lookup key, such as the
 * [Criterion.PersonLookupKey] of a person.
 *
 * @param R the type of the record, such as [androidx.people.Person].
 * @param criteriaFor returns the criteria the query addresses to a directory package.
 * @param directoryPackageOf returns the package of the People Directory application of a record.
 * @param ownKeyOf returns the lookup key that identifies a record.
 */
internal class MatchCollector<R : Any>(
    private val criteriaFor: (String) -> Set<Criterion>,
    private val directoryPackageOf: (R) -> String,
    private val ownKeyOf: (R) -> Criterion,
) {
    private class Entry<R>(val record: R) {
        val criteria = linkedSetOf<Criterion>()
    }

    private val entries = LinkedHashMap<Pair<String, Criterion>, Entry<R>>()

    /**
     * Reports that [record] matched [criteria].
     *
     * @throws IllegalArgumentException if [criteria] is empty, not addressed to the directory of
     *   [record], or contains the lookup key of another record, or if a different record with the
     *   same identity was already reported.
     */
    fun add(record: R, criteria: Iterable<Criterion>) {
        val added = criteria.toList()
        val directoryPackage = directoryPackageOf(record)
        val ownKey = ownKeyOf(record)
        require(added.isNotEmpty()) { "A match needs at least one criterion." }
        requireAddressed(criteriaFor, directoryPackage, added)
        // A People Provider never reports a record as matching another record's lookup key.
        val otherKeys = added.filter { it::class == ownKey::class && it != ownKey }
        require(otherKeys.isEmpty()) { "$otherKeys identify a record other than $ownKey" }
        val entry = entries.getOrPut(directoryPackage to ownKey) { Entry(record) }
        require(entry.record == record) {
            "Two different records were reported for $ownKey in $directoryPackage: " +
                "${entry.record} and $record"
        }
        entry.criteria += added
    }

    /**
     * Returns the collected matches, built with [toMatch].
     *
     * @throws IllegalArgumentException if a matched criterion is also in [unhandled].
     */
    fun <M> build(
        unhandled: Map<String, Set<Criterion>>,
        toMatch: (record: R, criteria: Set<Criterion>) -> M,
    ): Set<M> =
        entries.values.mapTo(LinkedHashSet()) { entry ->
            val directoryPackage = directoryPackageOf(entry.record)
            val unhandledHere = unhandled[directoryPackage]
            if (unhandledHere != null) {
                val overlap = entry.criteria.filter { it in unhandledHere }
                require(overlap.isEmpty()) {
                    "$overlap were reported as both matched and unhandled in $directoryPackage"
                }
            }
            // A copy, so that the built result cannot change if the scope is used again.
            toMatch(entry.record, entry.criteria.toSet())
        }
}

/**
 * Collects the criteria reported as unhandled for a query result, keyed by directory package.
 *
 * @param criteriaFor returns the criteria the query addresses to a directory package.
 */
internal class UnhandledCollector(private val criteriaFor: (String) -> Set<Criterion>) {
    private val criteriaByPackage = LinkedHashMap<String, MutableSet<Criterion>>()

    /**
     * Reports that [directoryPackage] did not evaluate [criteria].
     *
     * @throws IllegalArgumentException if [criteria] are not addressed to [directoryPackage].
     */
    fun add(directoryPackage: String, criteria: Iterable<Criterion>) {
        val added = criteria.toList()
        requireAddressed(criteriaFor, directoryPackage, added)
        if (added.isNotEmpty()) {
            criteriaByPackage.getOrPut(directoryPackage) { linkedSetOf() } += added
        }
    }

    /** Returns the collected unhandled criteria, keyed by directory package. */
    fun build(): Map<String, Set<Criterion>> = criteriaByPackage
}

/**
 * Checks that the query addresses every criterion in [criteria] to [directoryPackage].
 *
 * @throws IllegalArgumentException naming the criteria that are not addressed.
 */
private fun requireAddressed(
    criteriaFor: (String) -> Set<Criterion>,
    directoryPackage: String,
    criteria: Collection<Criterion>,
) {
    val addressed = criteriaFor(directoryPackage)
    val notAddressed = criteria.filterNot { it in addressed }
    require(notAddressed.isEmpty()) {
        "The query does not address $notAddressed to $directoryPackage"
    }
}
