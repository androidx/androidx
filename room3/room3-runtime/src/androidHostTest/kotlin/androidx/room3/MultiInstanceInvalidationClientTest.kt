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

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import androidx.kruth.assertThat
import androidx.room3.coroutines.DEFAULT_CONNECTION_POOL_TIMEOUT
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteDriver
import androidx.sqlite.SQLiteStatement
import kotlin.collections.removeFirst as removeFirstKt
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4
import org.mockito.kotlin.any
import org.mockito.kotlin.doAnswer
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock

@RunWith(JUnit4::class)
class MultiInstanceInvalidationClientTest {

    private val testCoroutineScope = TestScope()

    private lateinit var sqliteDriver: FakeSQLiteDriver
    private lateinit var roomDatabase: FakeRoomDatabase
    private lateinit var tracker: InvalidationTracker
    private lateinit var service: FakeInvalidationService
    private lateinit var serviceBinder: IBinder
    private lateinit var client: MultiInstanceInvalidationClient

    private var boundConnection: ServiceConnection? = null
    private var bindCount = 0
    private var unbindCount = 0

    @Before
    fun setUp() {
        sqliteDriver = FakeSQLiteDriver()
        roomDatabase = FakeRoomDatabase(arrayOf("a", "b"))
        val appContext =
            mock<Context> {
                on { bindService(any(), any(), any<Int>()) } doAnswer
                    { invocation ->
                        boundConnection = invocation.getArgument(1)
                        bindCount++
                        true
                    }
                on { unbindService(any()) } doAnswer
                    {
                        unbindCount++
                        Unit
                    }
            }
        val context = mock<Context> { on { applicationContext } doReturn appContext }
        roomDatabase.init(
            DatabaseConfiguration(
                    context = context,
                    name = null,
                    migrationContainer = RoomDatabase.MigrationContainer(),
                    callbacks = emptyList(),
                    allowMainThreadQueries = true,
                    journalMode = RoomDatabase.JournalMode.WRITE_AHEAD_LOGGING,
                    multiInstanceInvalidationServiceIntent = null,
                    isMigrationRequired = true,
                    allowDestructiveMigrationOnDowngrade = false,
                    migrationNotRequiredFrom = null,
                    prepackagedDatabaseCallback = null,
                    columnTypeConverters = emptyList(),
                    daoReturnTypeConverters = emptyList(),
                    autoMigrationSpecs = emptyList(),
                    allowDestructiveMigrationForAllTables = false,
                    sqliteDriver = sqliteDriver,
                    queryCoroutineContext = testCoroutineScope.coroutineContext,
                    connectionPoolConfiguration = SingleConnection,
                    connectionPoolTimeout = DEFAULT_CONNECTION_POOL_TIMEOUT,
                    allowDataLossOnRecovery = false,
                    openFailureHandler = null,
                )
                .apply { this.preparedStatementCacheSize = 0 }
        )
        tracker = roomDatabase.invalidationTracker
        service = FakeInvalidationService()
        serviceBinder = mock { on { queryLocalInterface(any()) } doReturn service }
        client = MultiInstanceInvalidationClient(context, "test.db", tracker)
    }

    @Test
    fun startRegistersObserversSynchronouslyBeforeReturning() = runTest {
        client.start(mock<Intent>())

        // Without advancing the TestScheduler, sync() should already see observers registered
        // for all tables and install their triggers.
        tracker.sync()

        assertThat(sqliteDriver.preparedQueries)
            .contains(
                "CREATE TEMP TRIGGER IF NOT EXISTS " +
                    "`room_table_modification_trigger_a_INSERT` " +
                    "AFTER INSERT ON `a` BEGIN UPDATE " +
                    "room_table_modification_log SET invalidated = 1 WHERE table_id = 0 " +
                    "AND invalidated = 0; END"
            )
        assertThat(sqliteDriver.preparedQueries)
            .contains(
                "CREATE TEMP TRIGGER IF NOT EXISTS " +
                    "`room_table_modification_trigger_b_INSERT` " +
                    "AFTER INSERT ON `b` BEGIN UPDATE " +
                    "room_table_modification_log SET invalidated = 1 WHERE table_id = 1 " +
                    "AND invalidated = 0; END"
            )
        client.stop()
    }

    @Test
    fun invalidationBeforeServiceConnectedIsBroadcastOnceConnected() = runTest {
        client.start(mock<Intent>())
        assertThat(bindCount).isEqualTo(1)

        // Emit an invalidation before onServiceConnected fires.
        sqliteDriver.setInvalidatedTables(0)
        tracker.refreshAsync()
        testScheduler.advanceUntilIdle()

        assertThat(service.broadcasts).isEmpty()

        // Connect the service; the pending invalidation should now be broadcast.
        checkNotNull(boundConnection).onServiceConnected(mock<ComponentName>(), serviceBinder)
        testScheduler.advanceUntilIdle()

        assertThat(service.broadcasts).containsExactly(1 to listOf("a"))
        client.stop()
    }

    @Test
    fun multipleInvalidationsBeforeServiceConnectedAllDelivered() = runTest {
        client.start(mock<Intent>())

        sqliteDriver.setInvalidatedTables(0)
        tracker.refreshAsync()
        testScheduler.advanceUntilIdle()

        sqliteDriver.setInvalidatedTables(1)
        tracker.refreshAsync()
        testScheduler.advanceUntilIdle()

        assertThat(service.broadcasts).isEmpty()

        checkNotNull(boundConnection).onServiceConnected(mock<ComponentName>(), serviceBinder)
        testScheduler.advanceUntilIdle()

        assertThat(service.broadcasts).containsExactly(1 to listOf("a"), 1 to listOf("b"))
        client.stop()
    }

    @Test
    fun stopBeforeServiceConnectedCancelsAndIgnoresLateConnect() = runTest {
        client.start(mock<Intent>())
        val connection = checkNotNull(boundConnection)

        sqliteDriver.setInvalidatedTables(0)
        tracker.refreshAsync()
        testScheduler.advanceUntilIdle()

        client.stop()
        testScheduler.advanceUntilIdle()

        assertThat(unbindCount).isEqualTo(1)
        assertThat(service.broadcasts).isEmpty()

        // Late onServiceConnected after stop() must not register or broadcast.
        connection.onServiceConnected(mock<ComponentName>(), serviceBinder)
        testScheduler.advanceUntilIdle()

        assertThat(service.registerCount).isEqualTo(0)
        assertThat(service.broadcasts).isEmpty()
    }

    @Test
    fun stopRacingDuringRegisterCallbackUnregistersCallback() = runTest {
        client.start(mock<Intent>())
        val connection = checkNotNull(boundConnection)

        // Simulate stop() executing concurrently while registerCallback() is in progress.
        service.onRegisterCallback = { client.stop() }

        connection.onServiceConnected(mock<ComponentName>(), serviceBinder)
        testScheduler.advanceUntilIdle()

        assertThat(service.registerCount).isEqualTo(1)
        assertThat(service.unregisteredClientIds).containsExactly(1)
        assertThat(service.broadcasts).isEmpty()
    }

    @Test
    fun serviceDisconnectAndReconnectResumesBroadcasting() = runTest {
        client.start(mock<Intent>())
        val connection = checkNotNull(boundConnection)
        connection.onServiceConnected(mock<ComponentName>(), serviceBinder)
        testScheduler.advanceUntilIdle()

        sqliteDriver.setInvalidatedTables(0)
        tracker.refreshAsync()
        testScheduler.advanceUntilIdle()
        assertThat(service.broadcasts).containsExactly(1 to listOf("a"))

        // Disconnect service, emit invalidation while disconnected, then reconnect.
        connection.onServiceDisconnected(mock<ComponentName>())
        sqliteDriver.setInvalidatedTables(1)
        tracker.refreshAsync()
        testScheduler.advanceUntilIdle()
        assertThat(service.broadcasts).containsExactly(1 to listOf("a"))

        connection.onServiceConnected(mock<ComponentName>(), serviceBinder)
        testScheduler.advanceUntilIdle()
        assertThat(service.broadcasts).containsExactly(1 to listOf("a"), 2 to listOf("b"))
        client.stop()
    }

    @Test
    fun restartAfterStopClearsPreviousServiceAndRebinds() = runTest {
        client.start(mock<Intent>())
        val firstConnection = checkNotNull(boundConnection)
        firstConnection.onServiceConnected(mock<ComponentName>(), serviceBinder)
        testScheduler.advanceUntilIdle()

        client.stop()
        testScheduler.advanceUntilIdle()
        assertThat(service.unregisteredClientIds).containsExactly(1)
        assertThat(unbindCount).isEqualTo(1)

        // Simulate auto-close reopen: start again and invalidate before the new connection is
        // ready.
        client.start(mock<Intent>())
        assertThat(bindCount).isEqualTo(2)

        sqliteDriver.setInvalidatedTables(0)
        tracker.refreshAsync()
        testScheduler.advanceUntilIdle()

        // Must NOT broadcast using the stale clientId = 1.
        assertThat(service.broadcasts).isEmpty()

        checkNotNull(boundConnection).onServiceConnected(mock<ComponentName>(), serviceBinder)
        testScheduler.advanceUntilIdle()

        assertThat(service.broadcasts).containsExactly(2 to listOf("a"))
        client.stop()
    }

    private fun runTest(testBody: suspend TestScope.() -> Unit) = testCoroutineScope.runTest {
        testBody.invoke(this)
        testScheduler.advanceUntilIdle()
        roomDatabase.close()
    }

    private class FakeInvalidationService : IMultiInstanceInvalidationService.Stub() {
        var registerCount = 0
        var onRegisterCallback: (() -> Unit)? = null
        val unregisteredClientIds = mutableListOf<Int>()
        val broadcasts = mutableListOf<Pair<Int, List<String>>>()

        override fun registerCallback(
            callback: IMultiInstanceInvalidationCallback?,
            name: String?,
        ): Int {
            val id = ++registerCount
            onRegisterCallback?.invoke()
            return id
        }

        override fun unregisterCallback(
            callback: IMultiInstanceInvalidationCallback?,
            clientId: Int,
        ) {
            unregisteredClientIds.add(clientId)
        }

        override fun broadcastInvalidation(clientId: Int, tables: Array<out String>) {
            broadcasts.add(clientId to tables.toList())
        }

        override fun getInterfaceVersion(): Int = VERSION
    }

    private class FakeRoomDatabase(private val tableNames: Array<String>) : RoomDatabase() {
        override fun createInvalidationTracker(): InvalidationTracker {
            return InvalidationTracker(this, emptyMap(), emptyMap(), *tableNames)
        }

        override fun createOpenDelegate(): RoomOpenDelegateMarker {
            return object : RoomOpenDelegate(0, "", "") {
                override suspend fun onCreate(connection: SQLiteConnection) {}

                override suspend fun onPreMigrate(connection: SQLiteConnection) {}

                override suspend fun onValidateSchema(connection: SQLiteConnection) =
                    ValidationResult(true, null)

                override suspend fun onPostMigrate(connection: SQLiteConnection) {}

                override suspend fun onOpen(connection: SQLiteConnection) {}

                override suspend fun createAllTables(connection: SQLiteConnection) {}

                override suspend fun dropAllTables(connection: SQLiteConnection) {}
            }
        }

        override suspend fun clearAllTables() {}
    }

    private class FakeSQLiteDriver : SQLiteDriver {
        private val invalidateTablesQueue = mutableListOf<IntArray>()
        val preparedQueries = mutableListOf<String>()

        override fun open(fileName: String): SQLiteConnection = FakeSQLiteConnection()

        fun setInvalidatedTables(vararg tableIds: Int) {
            invalidateTablesQueue.add(tableIds)
        }

        private inner class FakeSQLiteConnection : SQLiteConnection {
            override fun inTransaction() = false

            override fun prepare(sql: String): SQLiteStatement {
                preparedQueries.add(sql)
                val invalidatedTables =
                    if (sql == SELECT_INVALIDATED_QUERY && invalidateTablesQueue.isNotEmpty()) {
                        invalidateTablesQueue.removeFirstKt()
                    } else {
                        null
                    }
                return FakeSQLiteStatement(invalidatedTables)
            }

            override fun close() {}
        }

        private class FakeSQLiteStatement(private val invalidateTables: IntArray?) :
            SQLiteStatement {
            private var position = -1

            override fun bindBlob(index: Int, value: ByteArray) {}

            override fun bindDouble(index: Int, value: Double) {}

            override fun bindLong(index: Int, value: Long) {}

            override fun bindText(index: Int, value: String) {}

            override fun bindNull(index: Int) {}

            override fun getBlob(index: Int): ByteArray = error("Should not be called")

            override fun getDouble(index: Int): Double = error("Should not be called")

            override fun getLong(index: Int): Long =
                if (invalidateTables != null) invalidateTables[position].toLong() else 0L

            override fun getText(index: Int): String = error("Should not be called")

            override fun isNull(index: Int): Boolean = false

            override fun getColumnCount(): Int = 0

            override fun getColumnName(index: Int): String = error("Should not be called")

            override fun getColumnType(index: Int): Int = error("Should not be called")

            override fun step(): Boolean =
                if (invalidateTables != null) ++position < invalidateTables.size else false

            override fun reset() {}

            override fun clearBindings() {}

            override fun close() {}
        }
    }

    companion object {
        private const val SELECT_INVALIDATED_QUERY =
            "SELECT * FROM room_table_modification_log WHERE invalidated = 1"
    }
}
