/*
 * Copyright 2019 The Android Open Source Project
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
import androidx.work.Logger
import androidx.work.impl.utils.ProcessIsolationHelper
import java.io.File

private val TAG = Logger.tagWithPrefix("WrkDbPathHelper")

/** @return The name of the database. */
internal const val WORK_DATABASE_NAME = "androidx.work.workdb"

// Supporting files for a SQLite database
private val DATABASE_EXTRA_FILES = arrayOf("-journal", "-shm", "-wal")

/** Keeps track of {@link WorkDatabase} paths. */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public object WorkDatabasePathHelper {
    /**
     * Migrates the legacy, non-isolated [WorkDatabase] ([WORK_DATABASE_NAME]) to the no-backup
     * directory.
     *
     * @param context The application context.
     */
    @JvmStatic
    public fun migrateDatabase(context: Context) {
        val defaultDatabasePath = getDefaultDatabasePath(context)
        if (defaultDatabasePath.exists()) {
            Logger.get().debug(TAG, "Migrating WorkDatabase to the no-backup directory")
            migrationPaths(context).forEach { (source, destination) ->
                if (source.exists()) {
                    if (destination.exists()) {
                        Logger.get().warning(TAG, "Over-writing contents of $destination")
                    }
                    val renamed = source.renameTo(destination)
                    val message =
                        if (renamed) {
                            "Migrated ${source}to $destination"
                        } else {
                            "Renaming $source to $destination failed"
                        }
                    Logger.get().debug(TAG, message)
                }
            }
        }
    }

    /**
     * Returns a [Map] of all paths which need to be migrated to the no-backup directory.
     *
     * @param context The application [Context]
     * @return a [Map] of paths to be migrated from source -> destination
     */
    public fun migrationPaths(context: Context): Map<File, File> {
        val databasePath = getDefaultDatabasePath(context)
        val migratedPath = getDatabasePath(context)
        val map = DATABASE_EXTRA_FILES.associate { extra ->
            File(databasePath.path + extra) to File(migratedPath.path + extra)
        }
        return map + (databasePath to migratedPath)
    }

    /**
     * @param context The application [Context]
     * @return The path of the legacy, non-isolated database ([WORK_DATABASE_NAME]) before migration
     *   to the no-backup directory.
     */
    public fun getDefaultDatabasePath(context: Context): File {
        return context.getDatabasePath(WORK_DATABASE_NAME)
    }

    /**
     * @param context The application [Context]
     * @return The path of the legacy, non-isolated database ([WORK_DATABASE_NAME]) in the no-backup
     *   directory.
     */
    public fun getDatabasePath(context: Context): File {
        return getDatabasePath(context, isProcessIsolationEnabled = false)
    }

    /**
     * Returns the database [File] in the no-backup directory for the active process:
     * [WORK_DATABASE_NAME] when [isProcessIsolationEnabled] is `false`, or the per-process database
     * file resolved via [ProcessIsolationHelper.getDatabaseNameForProcess] when `true`.
     */
    @JvmSynthetic
    internal fun getDatabasePath(
        context: Context,
        isProcessIsolationEnabled: Boolean,
    ): File {
        return File(context.noBackupFilesDir, getDatabaseName(context, isProcessIsolationEnabled))
    }

    /**
     * Returns the database file name for the active process: [WORK_DATABASE_NAME] when
     * [isProcessIsolationEnabled] is `false`, or the per-process database name resolved via
     * [ProcessIsolationHelper.getDatabaseNameForProcess] when `true`. The per-process name is
     * derived from the active OS process name and ignores `Configuration.defaultProcessName`.
     */
    @JvmSynthetic
    internal fun getDatabaseName(
        context: Context,
        isProcessIsolationEnabled: Boolean,
    ): String {
        return if (isProcessIsolationEnabled) {
            ProcessIsolationHelper.getDatabaseNameForProcess(context)
        } else {
            WORK_DATABASE_NAME
        }
    }
}
