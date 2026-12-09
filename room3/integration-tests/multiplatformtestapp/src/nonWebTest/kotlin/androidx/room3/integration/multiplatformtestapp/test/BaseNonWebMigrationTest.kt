/*
 * Copyright 2025 The Android Open Source Project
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
import androidx.room3.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteDriver
import androidx.sqlite.async.executeSQL
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import kotlin.test.Test
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest

abstract class BaseNonWebMigrationTest : BaseMigrationTest() {
    abstract fun deleteDatabaseFile()

    // Validates that the type of connection created by the given driver are used in migrations.
    @Test
    fun customConnectionsOnMigrate() = runTest {
        val migrationTestHelper = getTestHelper()
        val connection = migrationTestHelper.createDatabase(1)
        connection.close()

        class MyConnection(private val delegate: SQLiteConnection) : SQLiteConnection by delegate

        val bundledDriver = BundledSQLiteDriver()
        val dbVersion2 =
            getDatabaseBuilder()
                .addMigrations(
                    object : Migration(1, 2) {
                        override suspend fun migrate(connection: SQLiteConnection) {
                            assertThat(connection).isInstanceOf<MyConnection>()
                            connection.executeSQL(
                                "ALTER TABLE MigrationEntity ADD COLUMN addedInV2 TEXT"
                            )
                        }
                    }
                )
                .setDriver(
                    object : SQLiteDriver by bundledDriver {
                        override fun open(fileName: String): SQLiteConnection {
                            return MyConnection(bundledDriver.open(fileName))
                        }
                    }
                )
                .build()
        dbVersion2.dao().getSingleItem(1)
        dbVersion2.close()
    }

    @Test
    fun missingMigration_dataLossOnRecoveryAllowed_doesNotDeleteDatabase() = runTest {
        val migrationTestHelper = getTestHelper()
        val connection = migrationTestHelper.createDatabase(1)
        connection.prepare("INSERT INTO MigrationEntity (pk) VALUES (?)").use {
            it.bindLong(1, 42)
            assertThat(it.step()).isFalse()
        }
        connection.close()

        val dbVersion2 = getDatabaseBuilder().allowDataLossOnRecovery(true).build()
        assertThrows<IllegalStateException> { dbVersion2.dao().getSingleItem(42) }
            .hasMessageThat()
            .contains("A migration from 1 to 2 was required but not found")
        dbVersion2.close()

        val checkConnection = migrationTestHelper.runMigrationsAndValidate(1, emptyList())
        checkConnection.prepare("SELECT pk FROM MigrationEntity WHERE pk = ?").use {
            it.bindLong(1, 42)
            assertThat(it.step()).isTrue()
            assertThat(it.getLong(0)).isEqualTo(42L)
        }
        checkConnection.close()
    }

    @Test
    fun openFailureHandler_missingMigration_deleteAndRecreate() = runTest {
        val migrationTestHelper = getTestHelper()
        val connection = migrationTestHelper.createDatabase(1)
        connection.prepare("INSERT INTO MigrationEntity (pk) VALUES (?)").use {
            it.bindLong(1, 42)
            assertThat(it.step()).isFalse()
        }
        connection.close()

        var handlerInvoked = 0
        var handledException: Exception? = null
        val dbVersion2 =
            getDatabaseBuilder()
                .setOpenFailureHandler { ex ->
                    handlerInvoked++
                    handledException = ex
                    deleteDatabaseFile()
                }
                .build()
        try {
            assertThat(dbVersion2.dao().getSingleItem(42)).isNull()
            dbVersion2.dao().insert(MigrationEntity(pk = 1, addedInV2 = "fresh"))
            val item = dbVersion2.dao().getSingleItem(1)
            assertThat(item).isEqualTo(MigrationEntity(pk = 1, addedInV2 = "fresh"))
            assertThat(handlerInvoked).isEqualTo(1)
            assertThat(handledException)
                .hasMessageThat()
                .contains("A migration from 1 to 2 was required but not found")
        } finally {
            dbVersion2.close()
        }
    }

    @Test
    fun openFailureHandler_invalidMigration_deleteAndRecreate() = runTest {
        val migrationTestHelper = getTestHelper()
        migrationTestHelper.createDatabase(1).close()

        var handlerInvoked = 0
        val dbVersion2 =
            getDatabaseBuilder()
                .addMigrations(
                    object : Migration(1, 2) {
                        override suspend fun migrate(connection: SQLiteConnection) {
                            // Intentionally missing addedInV2 column to trigger schema validation
                            // failure.
                        }
                    }
                )
                .setOpenFailureHandler {
                    handlerInvoked++
                    deleteDatabaseFile()
                }
                .build()
        try {
            dbVersion2.dao().insert(MigrationEntity(pk = 1, addedInV2 = "recovered"))
            assertThat(dbVersion2.dao().getSingleItem(1))
                .isEqualTo(MigrationEntity(pk = 1, addedInV2 = "recovered"))
            assertThat(handlerInvoked).isEqualTo(1)
        } finally {
            dbVersion2.close()
        }
    }

    @Test
    fun openFailureHandler_concurrentCallersWaitForRecovery() = runTest {
        val migrationTestHelper = getTestHelper()
        migrationTestHelper.createDatabase(1).close()

        var handlerInvoked = 0
        val handlerStarted = CompletableDeferred<Unit>()
        val handlerBlocker = CompletableDeferred<Unit>()
        val dbVersion2 =
            getDatabaseBuilder()
                .setOpenFailureHandler {
                    handlerInvoked++
                    handlerStarted.complete(Unit)
                    handlerBlocker.await()
                    deleteDatabaseFile()
                }
                .build()
        try {
            val launchBlockers = List(4) { CompletableDeferred<Unit>() }
            val jobs =
                List(4) { index ->
                    launch(backgroundDispatcher) {
                        launchBlockers[index].complete(Unit)
                        assertThat(dbVersion2.dao().getSingleItem(index.toLong())).isNull()
                    }
                }
            launchBlockers.awaitAll()
            handlerStarted.await()
            handlerBlocker.complete(Unit)
            jobs.joinAll()

            assertThat(handlerInvoked).isEqualTo(1)
        } finally {
            dbVersion2.close()
        }
    }

    @Test
    fun openFailureHandler_retryFails_doesNotInvokeHandlerAgain() = runTest {
        val migrationTestHelper = getTestHelper()
        migrationTestHelper.createDatabase(1).close()

        var handlerInvoked = 0
        val dbVersion2 =
            getDatabaseBuilder()
                .addCallback(
                    object : RoomDatabase.Callback() {
                        override suspend fun onCreate(connection: SQLiteConnection) {
                            throw IllegalStateException("create failed")
                        }
                    }
                )
                .setOpenFailureHandler {
                    handlerInvoked++
                    deleteDatabaseFile()
                }
                .build()
        try {
            assertThrows<IllegalStateException> { dbVersion2.dao().getSingleItem(1) }
                .hasMessageThat()
                .isEqualTo("create failed")
            assertThat(handlerInvoked).isEqualTo(1)
        } finally {
            dbVersion2.close()
        }
    }
}
