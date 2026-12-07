/*
 * Copyright 2017 The Android Open Source Project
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
package androidx.work.impl

import android.content.Context
import androidx.annotation.RestrictTo
import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.work.Clock
import androidx.work.Data
import androidx.work.Logger
import androidx.work.impl.WorkDatabaseVersions.VERSION_10
import androidx.work.impl.WorkDatabaseVersions.VERSION_11
import androidx.work.impl.WorkDatabaseVersions.VERSION_2
import androidx.work.impl.WorkDatabaseVersions.VERSION_21
import androidx.work.impl.WorkDatabaseVersions.VERSION_22
import androidx.work.impl.WorkDatabaseVersions.VERSION_3
import androidx.work.impl.WorkDatabaseVersions.VERSION_5
import androidx.work.impl.WorkDatabaseVersions.VERSION_6
import androidx.work.impl.model.Dependency
import androidx.work.impl.model.DependencyDao
import androidx.work.impl.model.Preference
import androidx.work.impl.model.PreferenceDao
import androidx.work.impl.model.RawWorkInfoDao
import androidx.work.impl.model.SystemIdInfo
import androidx.work.impl.model.SystemIdInfoDao
import androidx.work.impl.model.WorkName
import androidx.work.impl.model.WorkNameDao
import androidx.work.impl.model.WorkProgress
import androidx.work.impl.model.WorkProgressDao
import androidx.work.impl.model.WorkSpec
import androidx.work.impl.model.WorkSpecDao
import androidx.work.impl.model.WorkTag
import androidx.work.impl.model.WorkTagDao
import androidx.work.impl.model.WorkTypeConverters
import androidx.work.impl.model.WorkTypeConverters.StateIds.COMPLETED_STATES
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit

private val TAG = Logger.tagWithPrefix("WorkDatabase")

/** A Room database for keeping track of work states. */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@Database(
    entities =
        [
            Dependency::class,
            WorkSpec::class,
            WorkTag::class,
            SystemIdInfo::class,
            WorkName::class,
            WorkProgress::class,
            Preference::class,
        ],
    autoMigrations =
        [
            AutoMigration(from = 13, to = 14),
            AutoMigration(from = 14, to = 15, spec = AutoMigration_14_15::class),
            AutoMigration(from = 16, to = 17),
            AutoMigration(from = 17, to = 18),
            AutoMigration(from = 18, to = 19),
            AutoMigration(from = 19, to = 20, spec = AutoMigration_19_20::class),
            AutoMigration(from = 20, to = 21),
            AutoMigration(from = 22, to = 23),
            AutoMigration(from = 23, to = 24),
        ],
    version = 24,
)
@TypeConverters(value = [Data::class, WorkTypeConverters::class])
public abstract class WorkDatabase : RoomDatabase() {
    /** @return The Data Access Object for [WorkSpec]s. */
    public abstract fun workSpecDao(): WorkSpecDao

    /** @return The Data Access Object for [Dependency]s. */
    public abstract fun dependencyDao(): DependencyDao

    /** @return The Data Access Object for [WorkTag]s. */
    public abstract fun workTagDao(): WorkTagDao

    /** @return The Data Access Object for [SystemIdInfo]s. */
    public abstract fun systemIdInfoDao(): SystemIdInfoDao

    /** @return The Data Access Object for [WorkName]s. */
    public abstract fun workNameDao(): WorkNameDao

    /** @return The Data Access Object for [WorkProgress]. */
    public abstract fun workProgressDao(): WorkProgressDao

    /** @return The Data Access Object for [Preference]. */
    public abstract fun preferenceDao(): PreferenceDao

    /** @return The Data Access Object which can be used to execute raw queries. */
    public abstract fun rawWorkInfoDao(): RawWorkInfoDao

    public companion object {
        /**
         * Creates an instance of the WorkDatabase using the legacy, non-isolated database file name
         * ([WORK_DATABASE_NAME]). See the `isProcessIsolationEnabled` overload for per-process
         * database naming.
         *
         * @param context The application [Context] used to open the database and run migrations
         * @param queryExecutor An [Executor] that will be used to execute all async Room queries.
         * @param clock The [Clock] to use for pruning operations
         * @param useTestDatabase `true` to generate an in-memory database that allows main thread
         *   access
         * @return The created WorkDatabase
         */
        @JvmStatic
        public fun create(
            context: Context,
            queryExecutor: Executor,
            clock: Clock,
            useTestDatabase: Boolean,
        ): WorkDatabase =
            create(
                context = context,
                queryExecutor = queryExecutor,
                clock = clock,
                useTestDatabase = useTestDatabase,
                isProcessIsolationEnabled = false,
            )

        /**
         * Creates an instance of the [WorkDatabase]. When [useTestDatabase] is `false`, resolves
         * the database filename via [WorkDatabasePathHelper.getDatabaseName], which yields the
         * per-process name when [isProcessIsolationEnabled] is `true` and [WORK_DATABASE_NAME] when
         * `false`.
         *
         * @param context The application [Context] used to open the database and run migrations.
         * @param queryExecutor An [Executor] that will be used to execute all async Room queries.
         * @param clock The [Clock] to use for pruning operations.
         * @param useTestDatabase `true` to generate an in-memory database that allows main thread
         *   access.
         * @param isProcessIsolationEnabled `true` to open a per-process database file when
         *   [useTestDatabase] is `false`.
         * @return The created [WorkDatabase].
         */
        @JvmSynthetic
        internal fun create(
            context: Context,
            queryExecutor: Executor,
            clock: Clock,
            useTestDatabase: Boolean,
            isProcessIsolationEnabled: Boolean,
        ): WorkDatabase {
            val builder =
                if (useTestDatabase) {
                    Room.inMemoryDatabaseBuilder(context, WorkDatabase::class.java)
                        .allowMainThreadQueries()
                } else {
                    val databaseName =
                        WorkDatabasePathHelper.getDatabaseName(context, isProcessIsolationEnabled)
                    if (isProcessIsolationEnabled) {
                        Logger.get()
                            .debug(
                                TAG,
                                "Process isolation enabled; using WorkDatabase $databaseName",
                            )
                    }
                    Room.databaseBuilder(context, WorkDatabase::class.java, databaseName)
                        .openHelperFactory { configuration ->
                            val configBuilder =
                                SupportSQLiteOpenHelper.Configuration.builder(context)
                            configBuilder
                                .name(configuration.name)
                                .callback(configuration.callback)
                                .noBackupDirectory(true)
                                .allowDataLossOnRecovery(true)
                            FrameworkSQLiteOpenHelperFactory().create(configBuilder.build())
                        }
                }
            return builder
                .setQueryExecutor(queryExecutor)
                .addCallback(CleanupCallback(clock))
                .addMigrations(Migration_1_2)
                .addMigrations(RescheduleMigration(context, VERSION_2, VERSION_3))
                .addMigrations(Migration_3_4)
                .addMigrations(Migration_4_5)
                .addMigrations(RescheduleMigration(context, VERSION_5, VERSION_6))
                .addMigrations(Migration_6_7)
                .addMigrations(Migration_7_8)
                .addMigrations(Migration_8_9)
                .addMigrations(WorkMigration9To10(context))
                .addMigrations(RescheduleMigration(context, VERSION_10, VERSION_11))
                .addMigrations(Migration_11_12)
                .addMigrations(Migration_12_13)
                .addMigrations(Migration_15_16)
                .addMigrations(Migration_16_17)
                .addMigrations(RescheduleMigration(context, VERSION_21, VERSION_22))
                .fallbackToDestructiveMigration(dropAllTables = true)
                .build()
        }
    }
}

// Delete rows in the workspec table that...
private const val PRUNE_SQL_FORMAT_PREFIX =
    // are completed...
    "DELETE FROM workspec WHERE state IN $COMPLETED_STATES AND " +
        // and the minimum retention time has expired...
        "(last_enqueue_time + minimum_retention_duration) < "

// and all dependents are completed.
private const val PRUNE_SQL_FORMAT_SUFFIX =
    " AND " +
        "(SELECT COUNT(*)=0 FROM dependency WHERE " +
        "    prerequisite_id=id AND " +
        "    work_spec_id NOT IN " +
        "        (SELECT id FROM workspec WHERE state IN $COMPLETED_STATES))"

@JvmField public val PRUNE_THRESHOLD_MILLIS: Long = TimeUnit.DAYS.toMillis(1)

internal class CleanupCallback(val clock: Clock) : RoomDatabase.Callback() {

    private val pruneSQL: String
        get() = "$PRUNE_SQL_FORMAT_PREFIX$pruneDate$PRUNE_SQL_FORMAT_SUFFIX"

    private val pruneDate: Long
        get() = clock.currentTimeMillis() - PRUNE_THRESHOLD_MILLIS

    override fun onOpen(db: SupportSQLiteDatabase) {
        super.onOpen(db)
        db.beginTransaction()
        try {
            // Prune everything that is completed, has an expired retention time, and has no
            // active dependents:
            db.execSQL(pruneSQL)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }
}
