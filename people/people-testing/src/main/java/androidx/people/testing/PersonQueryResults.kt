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

@file:JvmName("PersonQueryResults")

package androidx.people.testing

import androidx.people.Criterion
import androidx.people.MatchResult
import androidx.people.PeopleQueryDsl
import androidx.people.Person
import androidx.people.PersonId
import androidx.people.PersonMatch
import androidx.people.PersonQuery
import androidx.people.PersonQueryResult
import androidx.people.internal.personQueryResultOf
import androidx.people.personQueryOf
import androidx.people.testing.internal.MatchCollector
import androidx.people.testing.internal.UnhandledCollector

/**
 * Builds the [PersonQueryResult] that a People Directory client would return for [query].
 *
 * Every criterion of [query] is [MatchResult.Handled] unless [block] reports it as unhandled, so
 * the result has an empty [PersonQueryResult.unhandledQuery] by default:
 * ```kotlin
 * val query = personQuery("com.example.voip") { addPhones(alicePhone, unknownPhone) }
 * val result = personQueryResult(query) { addMatch(alice, Criterion.Phone(alicePhone)) }
 * // unknownPhone is handled with no match.
 * ```
 *
 * To build a result in which nothing was evaluated, report the whole query as unhandled:
 * ```kotlin
 * val pending = personQueryResult(query) { addUnhandled(query) }
 * ```
 *
 * @param query the query that the result answers.
 * @param block reports the matches and the unhandled criteria of the result.
 * @return the result of [query].
 * @throws IllegalArgumentException if [block] reports a criterion that [query] does not address to
 *   the directory in question, reports the same criterion as both matched and unhandled, or makes
 *   an invalid report described by the functions of [PersonQueryResultScope].
 */
public fun personQueryResult(
    query: PersonQuery,
    block: PersonQueryResultScope.() -> Unit = {},
): PersonQueryResult = PersonQueryResultScope(query).apply(block).build()

/** Receiver scope for building a [PersonQueryResult] with [personQueryResult]. */
@PeopleQueryDsl
public class PersonQueryResultScope internal constructor(private val originalQuery: PersonQuery) {
    private val matches =
        MatchCollector<Person>(
            originalQuery::criteriaFor,
            directoryPackageOf = { it.id.directoryPackage },
            ownKeyOf = { Criterion.PersonLookupKey(it.id.lookupKey) },
        )
    private val unhandled = UnhandledCollector(originalQuery::criteriaFor)

    /**
     * Reports that [person] matched [criterion] and every criterion in [moreCriteria], in the
     * People Directory application [PersonId.directoryPackage] of [person].
     *
     * Reporting the same person again adds to the criteria it matched.
     *
     * @param person the matched person.
     * @param criterion a criterion of the query that [person] matched.
     * @param moreCriteria other criteria of the query that [person] matched.
     * @throws IllegalArgumentException if the query does not address a criterion to the directory
     *   of [person], a criterion is the [Criterion.PersonLookupKey] of another person, or a
     *   different person with the same [Person.id] was already reported.
     */
    public fun addMatch(person: Person, criterion: Criterion, vararg moreCriteria: Criterion) {
        addMatch(person, listOf(criterion) + moreCriteria)
    }

    /**
     * Reports that [person] matched every criterion in [criteria], in the People Directory
     * application [PersonId.directoryPackage] of [person].
     *
     * Reporting the same person again adds to the criteria it matched.
     *
     * @param person the matched person.
     * @param criteria the criteria of the query that [person] matched.
     * @throws IllegalArgumentException if [criteria] is empty, the query does not address a
     *   criterion to the directory of [person], a criterion is the [Criterion.PersonLookupKey] of
     *   another person, or a different person with the same [Person.id] was already reported.
     */
    public fun addMatch(person: Person, criteria: Iterable<Criterion>) {
        matches.add(person, criteria)
    }

    /**
     * Reports every match in [matches].
     *
     * @param matches the matches to report.
     * @throws IllegalArgumentException if a match is invalid, as described by [addMatch].
     */
    public fun addMatches(vararg matches: PersonMatch) {
        addMatches(matches.asList())
    }

    /**
     * Reports every match in [matches].
     *
     * @param matches the matches to report.
     * @throws IllegalArgumentException if a match is invalid, as described by [addMatch].
     */
    public fun addMatches(matches: Iterable<PersonMatch>) {
        for (match in matches) addMatch(match.person, match.criteria)
    }

    /**
     * Reports that the People Directory application [directoryPackage] did not evaluate any of the
     * criteria that the query addresses to it, for example because it has not synced yet.
     *
     * @param directoryPackage the package of the People Directory application.
     * @throws IllegalArgumentException if the query addresses no criteria to [directoryPackage].
     */
    public fun addUnhandled(directoryPackage: String) {
        require(directoryPackage in originalQuery.directoryPackages) {
            "The query addresses no criteria to $directoryPackage"
        }
        addUnhandled(directoryPackage, originalQuery.criteriaFor(directoryPackage))
    }

    /**
     * Reports that the People Directory application [directoryPackage] did not evaluate [criterion]
     * and every criterion in [moreCriteria].
     *
     * @param directoryPackage the package of the People Directory application.
     * @param criterion a criterion of the query that was not evaluated.
     * @param moreCriteria other criteria of the query that were not evaluated.
     * @throws IllegalArgumentException if the query does not address a criterion to
     *   [directoryPackage].
     */
    public fun addUnhandled(
        directoryPackage: String,
        criterion: Criterion,
        vararg moreCriteria: Criterion,
    ) {
        addUnhandled(directoryPackage, listOf(criterion) + moreCriteria)
    }

    /**
     * Reports that the People Directory application [directoryPackage] did not evaluate any
     * criterion in [criteria].
     *
     * @param directoryPackage the package of the People Directory application.
     * @param criteria the criteria of the query that were not evaluated.
     * @throws IllegalArgumentException if the query does not address a criterion to
     *   [directoryPackage].
     */
    public fun addUnhandled(directoryPackage: String, criteria: Iterable<Criterion>) {
        unhandled.add(directoryPackage, criteria)
    }

    /**
     * Reports that no criterion of [query] was evaluated.
     *
     * @param query the criteria that were not evaluated, keyed by directory.
     * @throws IllegalArgumentException if [query] contains a criterion that the original query does
     *   not address to the same directory.
     */
    public fun addUnhandled(query: PersonQuery) {
        for (directoryPackage in query.directoryPackages) {
            addUnhandled(directoryPackage, query.criteriaFor(directoryPackage))
        }
    }

    internal fun build(): PersonQueryResult {
        val unhandledCriteria = unhandled.build()
        val matched =
            matches.build(unhandledCriteria) { person, criteria -> PersonMatch(person, criteria) }
        return personQueryResultOf(originalQuery, matched, personQueryOf(unhandledCriteria))
    }
}
