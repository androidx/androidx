/*
 * Copyright 2024 The Android Open Source Project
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

package androidx.room3.integration.multiplatformtestapp.test

import androidx.kruth.assertThat
import androidx.kruth.assertThrows
import androidx.room3.RoomDatabase
import androidx.room3.integration.multiplatformtestapp.backgroundDispatcher
import androidx.room3.useReaderConnection
import androidx.room3.useWriterConnection
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.async.step
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.test.Test
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest

abstract class BaseBuilderTest {
    abstract fun getRoomDatabaseBuilder(): RoomDatabase.Builder<SampleDatabase>

    @Test
    fun createOpenCallback() = runTest {
        var onCreateInvoked = 0
        var onOpenInvoked = 0
        val testCallback =
            object : RoomDatabase.Callback() {
                override suspend fun onCreate(connection: SQLiteConnection) {
                    onCreateInvoked++
                }

                override suspend fun onOpen(connection: SQLiteConnection) {
                    onOpenInvoked++
                }
            }

        val builder = getRoomDatabaseBuilder().addCallback(testCallback)

        val db1 = builder.build()

        // No callback invoked, Room opens the database lazily
        assertThat(onCreateInvoked).isEqualTo(0)
        assertThat(onOpenInvoked).isEqualTo(0)

        db1.dao().insertItem(1)

        // Database is created and opened
        assertThat(onCreateInvoked).isEqualTo(1)
        assertThat(onOpenInvoked).isEqualTo(1)

        db1.close()

        val db2 = builder.build()

        db2.dao().insertItem(2)

        // Database was already created, it is now only opened
        assertThat(onCreateInvoked).isEqualTo(1)
        assertThat(onOpenInvoked).isEqualTo(2)

        db2.close()
    }

    @Test
    fun onOpenExactlyOnce() = runTest {
        var onOpenInvoked = 0

        val onOpenBlocker = CompletableDeferred<Unit>()
        val database =
            getRoomDatabaseBuilder()
                .addCallback(
                    object : RoomDatabase.Callback() {
                        // This onOpen callback will block database initialization until the
                        // onOpenLatch is released.
                        override suspend fun onOpen(connection: SQLiteConnection) {
                            onOpenInvoked++
                            onOpenBlocker.await()
                        }
                    }
                )
                .build()

        // Start 4 concurrent coroutines that try to open the database and use its connections,
        // initialization should be done exactly once
        val launchBlockers = List(4) { CompletableDeferred<Unit>() }
        val jobs =
            List(4) { index ->
                launch(backgroundDispatcher) {
                    launchBlockers[index].complete(Unit)
                    database.useReaderConnection {}
                }
            }

        // Wait all launch coroutines to start then release the latch
        launchBlockers.awaitAll()
        delay(100) // A bit more waiting so useReaderConnection reaches the exclusive lock
        onOpenBlocker.complete(Unit)

        jobs.joinAll()
        database.close()

        // Initialization should be done exactly once
        assertThat(onOpenInvoked).isEqualTo(1)
    }

    @Test
    fun onOpenRecursive() = runTest {
        var database: SampleDatabase? = null
        database =
            getRoomDatabaseBuilder()
                .setQueryCoroutineContext(Dispatchers.Unconfined)
                .addCallback(
                    object : RoomDatabase.Callback() {
                        // Use a bad open callback that will recursively try to open the database
                        // again, this is a user error.
                        override suspend fun onOpen(connection: SQLiteConnection) {
                            checkNotNull(database).dao().getItemList()
                        }
                    }
                )
                .build()
        assertThrows<IllegalStateException> { database.dao().getItemList() }
            .hasMessageThat()
            .contains("Recursive database initialization detected.")
        database.close()
    }

    @Test
    fun onConfigureConnections() = runTest {
        val database = getRoomDatabaseBuilder().build()
        // Validate that all connections are configured to be use by Room, in this case that they
        // all have foreign keys enables as that is a per-connection PRAGMA.
        val jobs =
            List(4) {
                launch(backgroundDispatcher) {
                    database.useReaderConnection { connection ->
                        connection.usePrepared("PRAGMA foreign_keys") {
                            assertThat(it.step()).isTrue() // SQLITE_ROW
                            assertThat(it.getBoolean(0)).isTrue()
                        }
                    }
                }
            } +
                launch(backgroundDispatcher) {
                    database.useWriterConnection { connection ->
                        connection.usePrepared("PRAGMA foreign_keys") {
                            assertThat(it.step()).isTrue() // SQLITE_ROW
                            assertThat(it.getBoolean(0)).isTrue()
                        }
                    }
                }
        jobs.joinAll()
        database.close()
    }

    @Test
    fun setCoroutineContextWithoutDispatcher() {
        assertThrows<IllegalArgumentException> {
                getRoomDatabaseBuilder().setQueryCoroutineContext(EmptyCoroutineContext)
            }
            .hasMessageThat()
            .contains("It is required that the coroutine context contain a dispatcher.")
    }

    @Test
    fun setJournalModeWal() = runTest {
        val database =
            getRoomDatabaseBuilder()
                .setJournalMode(RoomDatabase.JournalMode.WRITE_AHEAD_LOGGING)
                .build()

        val journalMode = database.useReaderConnection { connection ->
            connection.usePrepared("PRAGMA journal_mode") {
                it.step()
                it.getText(0)
            }
        }
        assertThat(journalMode).isEqualTo("wal")

        val syncMode = database.useReaderConnection { connection ->
            connection.usePrepared("PRAGMA synchronous") {
                it.step()
                it.getInt(0)
            }
        }
        assertThat(syncMode).isEqualTo(1) // NORMAL mode

        database.close()
    }

    @Test
    fun setJournalModeTruncate() = runTest {
        val database =
            getRoomDatabaseBuilder().setJournalMode(RoomDatabase.JournalMode.TRUNCATE).build()

        val journalMode = database.useReaderConnection { connection ->
            connection.usePrepared("PRAGMA journal_mode") {
                it.step()
                it.getText(0)
            }
        }
        assertThat(journalMode).isEqualTo("truncate")

        val syncMode = database.useReaderConnection { connection ->
            connection.usePrepared("PRAGMA synchronous") {
                it.step()
                it.getInt(0)
            }
        }
        assertThat(syncMode).isEqualTo(2) // FULL mode

        database.close()
    }

    @Test
    fun openFailureHandler_notCalledOnSuccess() = runTest {
        var handlerInvoked = 0
        val database = getRoomDatabaseBuilder().setOpenFailureHandler { handlerInvoked++ }.build()

        database.dao().insertItem(1)
        assertThat(handlerInvoked).isEqualTo(0)
        database.close()
    }

    @Test
    fun openFailureHandler_rethrow() = runTest {
        var handlerInvoked = 0
        var handledException: Exception? = null
        val failure = IllegalStateException("open failed")
        val database =
            getRoomDatabaseBuilder()
                .addCallback(
                    object : RoomDatabase.Callback() {
                        override suspend fun onOpen(connection: SQLiteConnection) {
                            throw failure
                        }
                    }
                )
                .setOpenFailureHandler { ex ->
                    handlerInvoked++
                    handledException = ex
                    throw ex
                }
                .build()

        assertThrows<IllegalStateException> { database.dao().getItemList() }
            .hasMessageThat()
            .isEqualTo("open failed")
        assertThat(handledException).isSameInstanceAs(failure)
        assertThat(handlerInvoked).isEqualTo(1)

        assertThrows<IllegalStateException> { database.dao().getItemList() }
        assertThat(handlerInvoked).isEqualTo(2)
        database.close()
    }

    @Test
    fun openFailureHandler_customRecovery_retriesOnce() = runTest {
        var shouldFail = true
        var onOpenInvoked = 0
        var handlerInvoked = 0
        val database =
            getRoomDatabaseBuilder()
                .addCallback(
                    object : RoomDatabase.Callback() {
                        override suspend fun onOpen(connection: SQLiteConnection) {
                            onOpenInvoked++
                            if (shouldFail) {
                                throw IllegalStateException("transient failure")
                            }
                        }
                    }
                )
                .setOpenFailureHandler {
                    handlerInvoked++
                    shouldFail = false
                }
                .build()

        database.dao().insertItem(1)
        assertThat(database.dao().getItemList()).hasSize(1)
        assertThat(handlerInvoked).isEqualTo(1)
        assertThat(onOpenInvoked).isEqualTo(2)
        database.close()
    }

    @Test
    fun openFailureHandler_recursiveAccess_throws() = runTest {
        var handlerInvoked = 0
        var database: SampleDatabase? = null
        database =
            getRoomDatabaseBuilder()
                .setQueryCoroutineContext(Dispatchers.Unconfined)
                .addCallback(
                    object : RoomDatabase.Callback() {
                        override suspend fun onOpen(connection: SQLiteConnection) {
                            throw IllegalStateException("open failed")
                        }
                    }
                )
                .setOpenFailureHandler {
                    handlerInvoked++
                    checkNotNull(database).dao().getItemList()
                }
                .build()

        assertThrows<IllegalStateException> { database.dao().getItemList() }
            .hasMessageThat()
            .contains("Recursive database initialization detected.")
        assertThat(handlerInvoked).isEqualTo(1)
        database.close()
    }

    @Test
    fun openFailureHandler_notCalledOnCancellation() = runTest {
        var handlerInvoked = 0
        val onOpenStarted = CompletableDeferred<Unit>()
        val onOpenBlocker = CompletableDeferred<Unit>()
        val database =
            getRoomDatabaseBuilder()
                .addCallback(
                    object : RoomDatabase.Callback() {
                        override suspend fun onOpen(connection: SQLiteConnection) {
                            onOpenStarted.complete(Unit)
                            onOpenBlocker.await()
                        }
                    }
                )
                .setOpenFailureHandler { handlerInvoked++ }
                .build()

        val job = launch(backgroundDispatcher) { database.dao().getItemList() }
        onOpenStarted.await()
        job.cancelAndJoin()
        database.close()

        assertThat(handlerInvoked).isEqualTo(0)
    }

    @Test
    fun openFailureHandler_notCalledOnFatalError() = runTest {
        var handlerInvoked = 0
        val database =
            getRoomDatabaseBuilder()
                .addCallback(
                    object : RoomDatabase.Callback() {
                        override suspend fun onOpen(connection: SQLiteConnection) {
                            throw AssertionError("fatal error")
                        }
                    }
                )
                .setOpenFailureHandler { handlerInvoked++ }
                .build()

        assertThrows<AssertionError> { database.dao().getItemList() }
            .hasMessageThat()
            .isEqualTo("fatal error")
        assertThat(handlerInvoked).isEqualTo(0)
        database.close()
    }
}
