/*
 * Copyright 2026 The Android Open Source Project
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

/**
 * Handles failures while opening or configuring a [RoomDatabase] for the first time.
 *
 * Provides custom recovery when built-in recovery ([RoomDatabase.Builder.allowDataLossOnRecovery]
 * for file corruption and IO errors, and [RoomDatabase.Builder.fallbackToDestructiveMigration] for
 * missing migrations) did not resolve the failure during the database opening procedure.
 * * Any opened connection is rolled back and closed before [onOpenFailure] runs.
 * * All other database operations wait while [onOpenFailure] runs.
 * * Do not access or close the [RoomDatabase] from inside [onOpenFailure]. To inspect or repair the
 *   database file manually, open and close a connection directly through the
 *   [androidx.sqlite.SQLiteDriver].
 * * An [onOpenFailure] that takes longer than [RoomDatabase.Builder.setConnectionPoolTimeout] may
 *   be cancelled and restarted, consider raising the timeout for slow recovery work.
 *
 * @see RoomDatabase.Builder.setOpenFailureHandler
 */
public fun interface OpenFailureHandler {

    /**
     * Called when Room fails to open or configure the database for the first time and built-in
     * recovery did not resolve [exception].
     *
     * A handler can attempt custom recovery (for example, deleting or replacing the database file).
     * When this function returns normally (without throwing), Room retries opening and configuring
     * the database once. To fail without retrying (e.g. after logging), rethrow [exception].
     *
     * If the database did not open, the next database operation starts over and calls
     * [onOpenFailure] on failure.
     *
     * @param exception failure that prevented opening or configuring the database
     */
    public suspend fun onOpenFailure(exception: Exception)
}
