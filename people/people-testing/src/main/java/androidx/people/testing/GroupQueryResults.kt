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

@file:JvmName("GroupQueryResults")

package androidx.people.testing

import androidx.annotation.RestrictTo
import androidx.people.Criterion
import androidx.people.Group
import androidx.people.GroupId
import androidx.people.GroupMatch
import androidx.people.GroupQuery
import androidx.people.GroupQueryResult
import androidx.people.MatchResult
import androidx.people.PeopleQueryDsl
import androidx.people.groupQueryOf
import androidx.people.internal.groupQueryResultOf
import androidx.people.testing.internal.MatchCollector
import androidx.people.testing.internal.UnhandledCollector

// TODO(b/562550480): Unhide the androidx.people.testing API once it has been reviewed.

/**
 * Builds the [GroupQueryResult] that a People Directory client would return for [query].
 *
 * Every criterion of [query] is [MatchResult.Handled] unless [block] reports it as unhandled, so
 * the result has an empty [GroupQueryResult.unhandledQuery] by default:
 * ```
 * val query = groupQuery("com.example.chat") { addLookupKeys("family", "work") }
 * val result = groupQueryResult(query) { addMatch(family, Criterion.GroupLookupKey("family")) }
 * // "work" is handled with no match.
 * ```
 *
 * @param query the query that the result answers.
 * @param block reports the matches and the unhandled criteria of the result.
 * @throws IllegalArgumentException if [block] reports a criterion that [query] does not address to
 *   the directory in question, reports the same criterion as both matched and unhandled, or reports
 *   two different groups with the same [Group.id].
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public fun groupQueryResult(
    query: GroupQuery,
    block: GroupQueryResultScope.() -> Unit = {},
): GroupQueryResult = GroupQueryResultScope(query).apply(block).build()

/** Receiver scope for building a [GroupQueryResult] with [groupQueryResult]. */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@PeopleQueryDsl
public class GroupQueryResultScope internal constructor(private val originalQuery: GroupQuery) {
    private val matches =
        MatchCollector<Group>(
            originalQuery::criteriaFor,
            idOf = { it.id },
            directoryPackageOf = { it.id.directoryPackage },
        )
    private val unhandled = UnhandledCollector(originalQuery::criteriaFor)

    /**
     * Reports that [group] matched [criterion] and every criterion in [moreCriteria], in the People
     * Directory application [GroupId.directoryPackage] of [group].
     *
     * Reporting the same group again adds to the criteria it matched.
     */
    public fun addMatch(group: Group, criterion: Criterion, vararg moreCriteria: Criterion) {
        addMatch(group, listOf(criterion) + moreCriteria)
    }

    /**
     * Reports that [group] matched every criterion in [criteria], in the People Directory
     * application [GroupId.directoryPackage] of [group].
     *
     * Reporting the same group again adds to the criteria it matched.
     *
     * @throws IllegalArgumentException if [criteria] is empty.
     */
    public fun addMatch(group: Group, criteria: Iterable<Criterion>) {
        matches.add(group, criteria)
    }

    /** Reports every match in [matches]. */
    public fun addMatches(vararg matches: GroupMatch) {
        addMatches(matches.asList())
    }

    /** Reports every match in [matches]. */
    public fun addMatches(matches: Iterable<GroupMatch>) {
        for (match in matches) addMatch(match.group, match.criteria)
    }

    /**
     * Reports that the People Directory application [directoryPackage] did not evaluate [criterion]
     * and every criterion in [moreCriteria].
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
     */
    public fun addUnhandled(directoryPackage: String, criteria: Iterable<Criterion>) {
        unhandled.add(directoryPackage, criteria)
    }

    /** Reports that no criterion of [query] was evaluated. */
    public fun addUnhandled(query: GroupQuery) {
        for (directoryPackage in query.directoryPackages) {
            addUnhandled(directoryPackage, query.criteriaFor(directoryPackage))
        }
    }

    internal fun build(): GroupQueryResult {
        val unhandledCriteria = unhandled.build()
        val matched =
            matches.build(unhandledCriteria) { group, criteria ->
                GroupMatch(group, criteria)
            }
        return groupQueryResultOf(originalQuery, matched, groupQueryOf(unhandledCriteria))
    }
}
