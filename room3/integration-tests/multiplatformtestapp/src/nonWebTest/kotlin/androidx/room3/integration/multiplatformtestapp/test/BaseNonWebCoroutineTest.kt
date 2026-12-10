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

package androidx.room3.integration.multiplatformtestapp.test

import androidx.kruth.assertThat
import androidx.room3.RoomDatabase
import androidx.room3.concurrent.AtomicBoolean
import androidx.room3.concurrent.AtomicInt
import androidx.room3.integration.multiplatformtestapp.backgroundDispatcher
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteDriver
import kotlin.concurrent.Volatile
import kotlin.test.Test
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest

abstract class BaseNonWebCoroutineTest : BaseCoroutineTest() {

    abstract val databasePath: String

    abstract fun getRoomDatabaseBuilder(): RoomDatabase.Builder<SampleDatabase>

    abstract fun getDriver(): SQLiteDriver

    abstract fun fileExists(path: String): Boolean

    override fun getRoomDatabase(): SampleDatabase {
        return getRoomDatabaseBuilder()
            .setDriver(getDriver())
            .setQueryCoroutineContext(backgroundDispatcher)
            .build()
    }

    @Test
    fun connectionOpenedForCancelledReaderQueryIsClosed() = runTest {
        val delegate = getDriver()
        if (delegate.hasConnectionPool) {
            // Drivers with their own connection pool use PassthroughConnectionPool and do not
            // open a separate reader connection.
            return@runTest
        }
        val driver = OpenBlockingDriver(delegate)
        val db =
            getRoomDatabaseBuilder()
                .setDriver(driver)
                .setQueryCoroutineContext(backgroundDispatcher)
                .build()
        try {
            // Opens the writer, so the read below needs a new reader connection.
            db.dao().insertItem(1)
            assertThat(driver.openConnections.get()).isEqualTo(1)

            driver.shouldBlockOpen = true
            val query = launch(backgroundDispatcher) { db.dao().getItemList() }
            driver.openStartedLatch.await()
            query.cancel()
            driver.openContinueLatch.complete(Unit)
            query.join()

            assertThat(driver.openConnections.get()).isEqualTo(1)

            // Subsequent reads still work cleanly.
            driver.shouldBlockOpen = false
            assertThat(db.dao().getItemList()).hasSize(1)
        } finally {
            db.close()
        }

        assertThat(driver.openConnections.get()).isEqualTo(0)
        assertThat(fileExists("$databasePath-wal")).isFalse()
        assertThat(fileExists("$databasePath-shm")).isFalse()
    }

    @Test
    fun connectionOpenedForCancelledInitialQueryIsClosed() = runTest {
        val driver = OpenBlockingDriver(getDriver()).apply { shouldBlockOpen = true }
        val db =
            getRoomDatabaseBuilder()
                .setDriver(driver)
                .setQueryCoroutineContext(backgroundDispatcher)
                .build()
        try {
            val query = launch(backgroundDispatcher) { db.dao().getItemList() }
            driver.openStartedLatch.await()
            query.cancel()
            driver.openContinueLatch.complete(Unit)
            query.join()

            assertThat(driver.openConnections.get()).isEqualTo(0)

            // Subsequent operations still work cleanly.
            driver.shouldBlockOpen = false
            db.dao().insertItem(1)
            assertThat(db.dao().getItemList()).hasSize(1)
        } finally {
            db.close()
        }

        assertThat(driver.openConnections.get()).isEqualTo(0)
        assertThat(fileExists("$databasePath-wal")).isFalse()
        assertThat(fileExists("$databasePath-shm")).isFalse()
    }

    private class OpenBlockingDriver(private val delegate: SQLiteDriver) :
        SQLiteDriver by delegate {
        val openConnections = AtomicInt(0)
        @Volatile var shouldBlockOpen = false
        val openStartedLatch = CompletableDeferred<Unit>()
        val openContinueLatch = CompletableDeferred<Unit>()

        override fun open(fileName: String): SQLiteConnection {
            if (shouldBlockOpen) {
                openStartedLatch.complete(Unit)
                runBlocking { openContinueLatch.await() }
            }
            val connection = delegate.open(fileName)
            val isClosed = AtomicBoolean(false)
            openConnections.incrementAndGet()
            return object : SQLiteConnection by connection {
                override fun close() {
                    if (isClosed.compareAndSet(false, true)) {
                        openConnections.decrementAndGet()
                    }
                    connection.close()
                }
            }
        }
    }
}
