/*
 * Copyright (C) 2016 The Android Open Source Project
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
package androidx.room3

import android.content.Context
import android.content.Intent
import androidx.annotation.RestrictTo
import androidx.room3.autoclose.AutoCloserConfig
import androidx.room3.coroutines.DEFAULT_CONNECTION_POOL_TIMEOUT
import androidx.room3.migration.AutoMigrationSpec
import androidx.room3.prepackage.PrePackagedCopyConfig
import androidx.sqlite.SQLiteDriver
import kotlin.coroutines.CoroutineContext
import kotlin.time.Duration

/** Configuration class for a [RoomDatabase]. */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public actual class DatabaseConfiguration
@Suppress("ExecutorRegistration") // not a registration method
constructor(
    /* The context to use while connecting to the database. */
    public val context: Context?,

    /* The name of the database file or null if it is an in-memory database. */
    public actual val name: String?,

    /* Collection of available migrations. */
    public actual val migrationContainer: RoomDatabase.MigrationContainer,

    /* Database callbacks. */
    public actual val callbacks: List<RoomDatabase.Callback>,

    /* Whether Room should throw an exception for queries run on the main thread. */
    @get:Suppress("GetterSetterNames") // Existing name pattern
    public val allowMainThreadQueries: Boolean,

    /* The journal mode for this database. */
    public actual val journalMode: RoomDatabase.JournalMode,

    /**
     * The [Intent] not null table invalidation in an instance of [RoomDatabase] is broadcast and
     * synchronized with other instances of the same [RoomDatabase] file, including those in a
     * separate process.
     *
     * This [Intent] should be used to bound to acquire the invalidation service.
     */
    internal val multiInstanceInvalidationServiceIntent: Intent?,

    /* Whether Room should throw an exception for missing migrations. */
    public actual val isMigrationRequired: Boolean,

    /* Whether Room will fallback to destructive migrations on downgrades only .*/
    @get:Suppress("GetterSetterNames") // Existing name pattern
    public actual val allowDestructiveMigrationOnDowngrade: Boolean,
    internal actual val migrationNotRequiredFrom: Set<Int>?,

    /* Callback when Room uses a pre-packaged database. */
    public val prepackagedDatabaseCallback: RoomDatabase.PrepackagedDatabaseCallback?,

    /* List of provided column type converters. */
    @param:Suppress("ListenerLast") public actual val columnTypeConverters: List<Any>,

    /* List of provided DAO return type converters. */
    @param:Suppress("ListenerLast") public actual val daoReturnTypeConverters: List<Any>,

    /* List of provided auto migration specs. */
    @param:Suppress("ListenerLast") public actual val autoMigrationSpecs: List<AutoMigrationSpec>,

    /* Whether Room will delete all tables or only known tables during destructive migrations. */
    @get:Suppress("GetterSetterNames") // Existing name pattern
    public actual val allowDestructiveMigrationForAllTables: Boolean,

    /* The SQLite Driver for the database. */
    public actual val sqliteDriver: SQLiteDriver,

    /* The Coroutine context for the database. */
    public actual val queryCoroutineContext: CoroutineContext,

    /* The connection pool configuration. */
    public actual val connectionPoolConfiguration: ConnectionPoolConfiguration,

    /* The connection pool timeout, or null to use the default. */
    connectionPoolTimeout: Duration?,

    /* Whether Room is allowed to delete and recreate the database file during corruption recovery. */
    public actual val allowDataLossOnRecovery: Boolean,

    /*
     * Handler called when initial database opening or configuration fails after
     * allowDataLossOnRecovery and destructive migration fallbacks did not resolve the error.
     */
    public actual val openFailureHandler: OpenFailureHandler?,
) {
    private val providedConnectionPoolTimeout: Duration? = connectionPoolTimeout

    /* The connection pool timeout. */
    public actual val connectionPoolTimeout: Duration
        get() = providedConnectionPoolTimeout ?: DEFAULT_CONNECTION_POOL_TIMEOUT

    /* Whether the invalidation tracker will use temp or real tables for invalidation tracking. */
    internal var useTempTrackingTable = true

    /* Config for pre-package database or null if not used. */
    internal var copyFromConfig: PrePackagedCopyConfig? = null

    /* Config for auto-close or null if not used. */
    internal var autoCloseConfig: AutoCloserConfig? = null

    /**
     * Size of the prepared statement cache. Defaults to 25 to match Android Framework cache size.
     * If 0 then cache is to be unused.
     */
    internal var preparedStatementCacheSize = 25

    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public fun copy(
        context: Context? = this.context,
        name: String? = this.name,
        migrationContainer: RoomDatabase.MigrationContainer = this.migrationContainer,
        callbacks: List<RoomDatabase.Callback> = this.callbacks,
        allowMainThreadQueries: Boolean = this.allowMainThreadQueries,
        journalMode: RoomDatabase.JournalMode = this.journalMode,
        multiInstanceInvalidationServiceIntent: Intent? =
            this.multiInstanceInvalidationServiceIntent,
        requireMigration: Boolean = this.isMigrationRequired,
        allowDestructiveMigrationOnDowngrade: Boolean = this.allowDestructiveMigrationOnDowngrade,
        migrationNotRequiredFrom: Set<Int>? = this.migrationNotRequiredFrom,
        prepackagedDatabaseCallback: RoomDatabase.PrepackagedDatabaseCallback? =
            this.prepackagedDatabaseCallback,
        columnTypeConverters: List<Any> = this.columnTypeConverters,
        daoReturnTypeConverters: List<Any> = this.daoReturnTypeConverters,
        autoMigrationSpecs: List<AutoMigrationSpec> = this.autoMigrationSpecs,
        allowDestructiveMigrationForAllTables: Boolean = this.allowDestructiveMigrationForAllTables,
        sqliteDriver: SQLiteDriver = this.sqliteDriver,
        queryCoroutineContext: CoroutineContext = this.queryCoroutineContext,
        connectionPoolConfiguration: ConnectionPoolConfiguration = this.connectionPoolConfiguration,
        connectionPoolTimeout: Duration? = this.providedConnectionPoolTimeout,
        allowDataLossOnRecovery: Boolean = this.allowDataLossOnRecovery,
        openFailureHandler: OpenFailureHandler? = this.openFailureHandler,
    ): DatabaseConfiguration =
        DatabaseConfiguration(
                context,
                name,
                migrationContainer,
                callbacks,
                allowMainThreadQueries,
                journalMode,
                multiInstanceInvalidationServiceIntent,
                requireMigration,
                allowDestructiveMigrationOnDowngrade,
                migrationNotRequiredFrom,
                prepackagedDatabaseCallback,
                columnTypeConverters,
                daoReturnTypeConverters,
                autoMigrationSpecs,
                allowDestructiveMigrationForAllTables,
                sqliteDriver,
                queryCoroutineContext,
                connectionPoolConfiguration,
                connectionPoolTimeout,
                allowDataLossOnRecovery,
                openFailureHandler,
            )
            .also {
                it.useTempTrackingTable = this.useTempTrackingTable
                it.copyFromConfig = this.copyFromConfig
                it.autoCloseConfig = this.autoCloseConfig
                it.preparedStatementCacheSize = this.preparedStatementCacheSize
            }
}
