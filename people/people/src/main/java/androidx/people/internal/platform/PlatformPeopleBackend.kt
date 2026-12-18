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

package androidx.people.internal.platform

import android.app.PendingIntent
import android.content.Context
import android.content.pm.ApplicationInfo
import android.database.ContentObserver
import android.database.Cursor
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.core.net.toUri
import androidx.core.os.BundleCompat
import androidx.people.DirectoryInfo
import androidx.people.GroupQuery
import androidx.people.GroupQueryResult
import androidx.people.PeopleDirectoryContentProvider.DirectoryGroupQuery
import androidx.people.PeopleDirectoryContentProvider.DirectoryPersonQuery
import androidx.people.PeopleInteraction
import androidx.people.PersonQuery
import androidx.people.PersonQueryResult
import androidx.people.internal.PeopleBackend
import androidx.people.internal.failedGroupQueryResultOf
import androidx.people.internal.failedPersonQueryResultOf
import androidx.people.internal.groupQueryResultOf
import androidx.people.internal.personQueryResultOf
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Backend for the platform People Provider, the `com.android.people` provider available on Android
 * 37.2 and above. The only code in this library that talks to it.
 *
 * A query failure — a `null` cursor or [IllegalArgumentException] from `ContentResolver` — is
 * thrown as [IllegalStateException], matching `PlayServicesPeopleBackend`. [SecurityException]
 * propagates directly. [createInteractionRequest] returns `null` and [notifyChange] and
 * [requestRefresh] return `false` on provider absence, as their public contracts document.
 *
 * @param coroutineDispatcher the dispatcher that blocking provider calls run on.
 *
 * TODO(b/562550480): Once compiling against the Android 37.2 SDK, annotate with
 *   `@RequiresApi(Build.VERSION_CODES_FULL.<37.2>)` and replace each call that speaks the platform
 *   People Provider's wire protocol with the corresponding `android.provider.PeopleContract` call.
 */
internal class PlatformPeopleBackend(
    private val context: Context,
    private val coroutineDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : PeopleBackend {

    override val isAvailable: Boolean = true

    override suspend fun queryDirectories(): List<DirectoryInfo> =
        withContext(coroutineDispatcher) { readDirectories() }

    override fun observeDirectories(): Flow<List<DirectoryInfo>> =
        observe(
            uri = { PeopleContractCompat.CONTENT_NOTIFICATION_URI },
            read = { QueryResult(readDirectories(), null) },
        )

    override suspend fun queryPersons(query: PersonQuery): PersonQueryResult {
        return withContext(coroutineDispatcher) { readPersons(query).value }
    }

    override fun observePersons(query: PersonQuery): Flow<PersonQueryResult> {
        return observe(read = { readPersons(query) })
    }

    override suspend fun queryGroups(query: GroupQuery): GroupQueryResult {
        return withContext(coroutineDispatcher) { readGroups(query).value }
    }

    override fun observeGroups(query: GroupQuery): Flow<GroupQueryResult> {
        return observe(read = { readGroups(query) })
    }

    override suspend fun createInteractionRequest(interaction: PeopleInteraction): PendingIntent? {
        val extras =
            Bundle().apply {
                putString(
                    PeopleContractCompat.Intents.EXTRA_PEOPLE_INTERACTION_TYPE,
                    interaction.capability.toInteractionType(),
                )
                putParcelable(
                    PeopleContractCompat.Intents.EXTRA_PEOPLE_QUERY_ARGS,
                    interaction.toInteractionQueryArgs(),
                )
            }
        val result =
            withContext(coroutineDispatcher) {
                try {
                    context.contentResolver.call(
                        PeopleContractCompat.AUTHORITY_URI,
                        PeopleContractCompat.Intents.METHOD_CREATE_INTERACTION_INTENT,
                        null,
                        extras,
                    )
                } catch (e: IllegalArgumentException) {
                    null
                }
            }
        return result?.let {
            BundleCompat.getParcelable(
                it,
                PeopleContractCompat.Intents.EXTRA_PEOPLE_INTERACTION_PENDING_INTENT,
                PendingIntent::class.java,
            )
        }
    }

    override suspend fun notifyChange(query: DirectoryPersonQuery): Boolean =
        notifyChange(
            PeopleContractCompat.Persons.CONTENT_URI,
            personQueryArgsOf(mapOf(context.packageName to query.criteria)),
        )

    override suspend fun notifyChange(query: DirectoryGroupQuery): Boolean =
        notifyChange(
            PeopleContractCompat.Groups.CONTENT_URI,
            groupQueryArgsOf(mapOf(context.packageName to query.criteria)),
        )

    override suspend fun requestRefresh(): Boolean = refresh(extras = null)

    /** Asks the platform People Provider to refresh the records that depend on [dependencyUri]. */
    private suspend fun notifyChange(dependencyUri: Uri, queryArgs: Bundle): Boolean =
        refresh(
            Bundle().apply {
                // Caller-supplied arguments are applied first so that the dependency URI always
                // wins.
                putAll(queryArgs)
                putParcelable(PeopleContractCompat.QUERY_ARG_DEPENDENCY_URI, dependencyUri)
            }
        )

    private suspend fun refresh(extras: Bundle?): Boolean =
        withContext(coroutineDispatcher) {
            try {
                context.contentResolver.refresh(PeopleContractCompat.AUTHORITY_URI, extras, null)
            } catch (e: IllegalArgumentException) {
                false
            }
        }

    /**
     * Emits [read] now and again on every change to the URI the first read advertised, falling back
     * to [uri] when it advertises none.
     */
    private fun <T> observe(
        uri: () -> Uri = { PeopleContractCompat.CONTENT_NOTIFICATION_URI },
        read: () -> QueryResult<T>,
    ): Flow<T> = callbackFlow {
        val resolver = context.contentResolver

        val initial = read()
        trySend(initial.value)

        val signals = Channel<Unit>(Channel.CONFLATED)
        launch {
            for (signal in signals) {
                trySend(read().value)
            }
        }

        // A null handler dispatches onChange on a binder thread, so the event is signaled onto
        // this flow's own context instead of blocking the binder thread.
        val observer =
            object : ContentObserver(null) {
                override fun onChange(selfChange: Boolean) {
                    signals.trySend(Unit)
                }
            }

        resolver.registerContentObserver(initial.notificationUri ?: uri(), true, observer)
        awaitClose { resolver.unregisterContentObserver(observer) }
    }
        .flowOn(coroutineDispatcher)
        .conflate()
        .distinctUntilChanged()

    private fun readDirectories(): List<DirectoryInfo> =
        queryProvider(PeopleContractCompat.Directory.CONTENT_URI, null).use { it.toDirectories() }

    /** Reads [query] from the platform People Provider. */
    private fun readPersons(query: PersonQuery): QueryResult<PersonQueryResult> {
        // Nothing to ask: for an empty query, every part of the result is empty.
        if (query.isEmpty()) return QueryResult(failedPersonQueryResultOf(query), null)
        return queryProvider(
                PeopleContractCompat.Persons.CONTENT_URI,
                query.directoryQueries.toPersonQueryArgs(),
            )
            .use {
                QueryResult(
                    personQueryResultOf(query, it.toPersonMatches(), it.unhandledPersonQuery()),
                    it.notificationUri(),
                )
            }
    }

    /** Reads [query] from the platform People Provider. */
    private fun readGroups(query: GroupQuery): QueryResult<GroupQueryResult> {
        // Nothing to ask: for an empty query, every part of the result is empty.
        if (query.isEmpty()) return QueryResult(failedGroupQueryResultOf(query), null)
        return queryProvider(
                PeopleContractCompat.Groups.CONTENT_URI,
                query.directoryQueries.toGroupQueryArgs(),
            )
            .use {
                QueryResult(
                    groupQueryResultOf(query, it.toGroupMatches(), it.unhandledGroupQuery()),
                    it.notificationUri(),
                )
            }
    }

    /**
     * Queries the platform People Provider at [uri] with [queryArgs], throwing
     * [IllegalStateException] if the provider returns a `null` cursor or `ContentResolver` rejects
     * the authority with [IllegalArgumentException].
     *
     * Any other failure, including [SecurityException] for a missing `READ_CONTACTS` grant,
     * propagates to the caller directly.
     */
    private fun queryProvider(uri: Uri, queryArgs: Bundle?): Cursor =
        try {
            context.contentResolver.query(uri, null, queryArgs, null)
                ?: throw IllegalStateException(
                    "Platform People Provider returned a null cursor for $uri"
                )
        } catch (e: IllegalArgumentException) {
            throw IllegalStateException("Platform People Provider query failed for $uri", e)
        }

    private fun Cursor.notificationUri(): Uri? =
        extras?.getString(PeopleContractCompat.EXTRA_NOTIFICATION_URI)?.toUri()

    /** A value parsed from a cursor, plus the query-specific notification URI it advertised. */
    private class QueryResult<T>(val value: T, val notificationUri: Uri?)

    companion object {
        /**
         * Returns the platform backend if the platform People Provider serves this device: Android
         * 37.2 or higher with `com.android.people` installed as a system application. Returns
         * `null` otherwise, including on devices on Android 37.2 or higher without the platform
         * People Provider.
         *
         * Main-safe. The version is checked first so that the package manager is only queried on
         * devices that can have the platform People Provider at all.
         */
        suspend fun createIfSupported(
            context: Context,
            coroutineDispatcher: CoroutineDispatcher = Dispatchers.IO,
            isSupportedApiLevel: () -> Boolean = ::isAtLeastPeopleContract,
        ): PlatformPeopleBackend? {
            if (!isSupportedApiLevel()) return null
            val installed =
                withContext(coroutineDispatcher) {
                    val providerInfo =
                        context.packageManager.resolveContentProvider(
                            PeopleContractCompat.AUTHORITY,
                            0,
                        )
                    // Checking that the provider is a system app to prevent
                    // spoofing com.android.people by a third-party app
                    val appInfo = providerInfo?.applicationInfo
                    appInfo != null &&
                        (appInfo.flags and
                            (ApplicationInfo.FLAG_SYSTEM or
                                ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0
                }
            return if (installed) PlatformPeopleBackend(context, coroutineDispatcher) else null
        }

        /**
         * Whether the platform `PeopleContract` APIs are available, mirroring
         * `androidx.core.os.BuildCompat.isAtLeastB_1`.
         *
         * TODO(b/562550480): Replace with `Build.VERSION.SDK_INT_FULL >=
         *   Build.VERSION_CODES_FULL.<37.2>` once compiling against the Android 37.2 SDK.
         */
        private fun isAtLeastPeopleContract(): Boolean =
            Build.VERSION.SDK_INT >= SDK_INT_CINNAMON_BUN &&
                Build.VERSION.SDK_INT_FULL >= SDK_INT_FULL_CINNAMON_BUN_2

        // TODO(b/562550480): Replace with Build.VERSION_CODES.CINNAMON_BUN and
        //   Build.VERSION_CODES_FULL.CINNAMON_BUN_2 once compiling against the Android 37.2 SDK.
        /** `Build.VERSION_CODES.CINNAMON_BUN` (Android 37), which the compile SDK predates. */
        private const val SDK_INT_CINNAMON_BUN = 37

        /** `Build.VERSION.SDK_INT_FULL` of Android 37.2: `major * 100_000 + minor`. */
        private const val SDK_INT_FULL_CINNAMON_BUN_2 = SDK_INT_CINNAMON_BUN * 100_000 + 2
    }
}
