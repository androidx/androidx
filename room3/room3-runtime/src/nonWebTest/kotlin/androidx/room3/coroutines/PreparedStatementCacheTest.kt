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

package androidx.room3.coroutines

import androidx.kruth.assertThat
import androidx.kruth.assertThrows
import androidx.sqlite.SQLITE_DATA_TEXT
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteException
import androidx.sqlite.SQLiteStatement
import kotlin.test.Test

class PreparedStatementCacheTest {

    @Test
    fun requiresPositiveMaxSize() {
        val connection = FakeConnection()
        assertThrows<IllegalArgumentException> { PreparedStatementCache(connection, maxSize = 0) }
        assertThrows<IllegalArgumentException> { PreparedStatementCache(connection, maxSize = -1) }
    }

    @Test
    fun reuseCachedStatement() {
        val connection = FakeConnection()
        val cache = PreparedStatementCache(connection, maxSize = 2)
        val sql = "SELECT * FROM Pet WHERE id = ?"

        cache.get(sql).use { stmt ->
            assertThat(cache.size()).isEqualTo(0)
            stmt.bindLong(1, 42L)
            stmt.step()
        }

        assertThat(connection.preparedStatements).hasSize(1)
        val preparedStatement = connection.preparedStatements.single()
        assertThat(cache.size()).isEqualTo(1)
        assertThat(preparedStatement.isClosed).isFalse()
        assertThat(preparedStatement.invocations)
            .containsExactly("bindLong", "step", "clearBindings", "reset")
            .inOrder()

        // Second get should check out and reuse the same prepared statement.
        cache.get(sql).use { stmt ->
            assertThat(cache.size()).isEqualTo(0)
            stmt.step()
        }

        assertThat(connection.preparedStatements).hasSize(1)
        assertThat(cache.size()).isEqualTo(1)
        assertThat(preparedStatement.isClosed).isFalse()

        cache.close()
        assertThat(cache.size()).isEqualTo(0)
        assertThat(preparedStatement.isClosed).isTrue()
    }

    @Test
    fun evictsLeastRecentlyUsedIdleStatement() {
        val connection = FakeConnection()
        val cache = PreparedStatementCache(connection, maxSize = 2)

        cache.get("Q1").use { it.step() }
        cache.get("Q2").use { it.step() }
        assertThat(cache.size()).isEqualTo(2)

        // Access Q1 so Q2 becomes the least recently used entry.
        cache.get("Q1").use { it.step() }

        // Adding Q3 should evict and close Q2, keeping Q1 and Q3 cached.
        cache.get("Q3").use { it.step() }

        val statementMap = connection.preparedStatementsBySql
        assertThat(cache.size()).isEqualTo(2)
        assertThat(statementMap.getValue("Q1").single().isClosed).isFalse()
        assertThat(statementMap.getValue("Q2").single().isClosed).isTrue()
        assertThat(statementMap.getValue("Q3").single().isClosed).isFalse()

        cache.close()
        assertThat(cache.size()).isEqualTo(0)
        assertThat(connection.preparedStatements.all { it.isClosed }).isTrue()
    }

    @Test
    fun cachedStatementNotClosedOnCapacity() {
        val connection = FakeConnection()
        val cache = PreparedStatementCache(connection, maxSize = 3)
        val outerSql = "OUTER"

        cache.get(outerSql).use { outer ->
            outer.step()

            // Prepare and close more than maxSize statements while outer query is checked out.
            repeat(5) { i -> cache.get("INNER_$i").use { it.step() } }

            // Outer query must still be open and usable, the oldest inner statements were evicted.
            val statementMap = connection.preparedStatementsBySql
            assertThat(statementMap.getValue(outerSql)).hasSize(1)
            assertThat(statementMap.getValue(outerSql).single().isClosed).isFalse()
            assertThat(statementMap.getValue("INNER_0").single().isClosed).isTrue()
            assertThat(statementMap.getValue("INNER_1").single().isClosed).isTrue()
            assertThat(statementMap.getValue("INNER_2").single().isClosed).isFalse()
            assertThat(statementMap.getValue("INNER_3").single().isClosed).isFalse()
            assertThat(statementMap.getValue("INNER_4").single().isClosed).isFalse()
            assertThat(cache.size()).isEqualTo(3)

            outer.step()
        }

        // Checking outer back in should cache it and evict the oldest inner statement (INNER_2).
        val statementMap = connection.preparedStatementsBySql
        assertThat(cache.size()).isEqualTo(3)
        assertThat(statementMap.getValue(outerSql).single().isClosed).isFalse()
        assertThat(statementMap.getValue("INNER_2").single().isClosed).isTrue()
        assertThat(statementMap.getValue("INNER_3").single().isClosed).isFalse()
        assertThat(statementMap.getValue("INNER_4").single().isClosed).isFalse()

        // Next get of the outer query should hit the cache.
        cache.get(outerSql).use { it.step() }
        assertThat(connection.preparedStatementsBySql.getValue(outerSql)).hasSize(1)

        cache.close()
        assertThat(connection.preparedStatements.all { it.isClosed }).isTrue()
    }

    @Test // b/590820329
    fun nestedSameCachedStatement() {
        val connection = FakeConnection()
        val cache = PreparedStatementCache(connection, maxSize = 2)
        val sql = "SELECT id FROM Node WHERE parentId = ?"

        cache.get(sql).use { outer ->
            outer.step()

            // Inner calls prepare a second statement on the first iteration and reuse it after.
            repeat(5) { cache.get(sql).use { inner -> inner.step() } }

            // Add another entry so the cached inner statement for `sql` becomes the LRU entry.
            cache.get("OTHER").use { it.step() }
            assertThat(cache.size()).isEqualTo(2)
        }

        // Only 2 statements should have been prepared for `sql`: outer (closed since a statement
        // with same SQL was already cached) and inner (cached and refreshed to mostly recently
        // used).
        val sqlStatements = connection.preparedStatementsBySql.getValue(sql)
        assertThat(sqlStatements).hasSize(2)
        assertThat(sqlStatements[0].isClosed).isTrue()
        assertThat(sqlStatements[0].invocations).containsExactly("step", "close").inOrder()
        assertThat(sqlStatements[1].isClosed).isFalse()

        // Adding a third distinct query should evict "OTHER" rather than `sql`, confirming LRU
        // position was refreshed when `sql` checked in.
        cache.get("THIRD").use { it.step() }
        assertThat(connection.preparedStatementsBySql.getValue("OTHER").single().isClosed).isTrue()
        assertThat(sqlStatements[1].isClosed).isFalse()

        cache.close()
        assertThat(connection.preparedStatements.all { it.isClosed }).isTrue()
    }

    @Test
    fun closeCachedStatement() {
        val connection = FakeConnection()
        val cache = PreparedStatementCache(connection, maxSize = 2)
        val sql = "SELECT 1"

        val stmt1 = cache.get(sql)
        stmt1.step()
        stmt1.close()

        val preparedStatement = connection.preparedStatements.single()
        val callsAfterFirstClose = preparedStatement.invocations.toList()

        // Gets the same cached statement
        val stmt2 = cache.get(sql)
        try {
            // Closing stmt1 a second time must be a no-op and must not affect stmt2
            stmt1.close()
            assertThat(preparedStatement.invocations).isEqualTo(callsAfterFirstClose)
            assertThat(preparedStatement.isClosed).isFalse()
            assertThat(cache.size()).isEqualTo(0)

            // Using stmt1 after close must throw
            assertThrowsClosed { stmt1.step() }
            assertThrowsClosed { stmt1.getLong(0) }
            assertThrowsClosed { stmt1.bindLong(1, 1L) }
            assertThrowsClosed { stmt1.reset() }
            assertThrowsClosed { stmt1.clearBindings() }

            // stmt2 remains fully usable
            stmt2.step()
        } finally {
            stmt2.close()
        }

        assertThat(cache.size()).isEqualTo(1)
        cache.close()
        assertThat(preparedStatement.isClosed).isTrue()
    }

    @Test
    fun closeCachedStatementDeferred() {
        val connection = FakeConnection()
        val cache = PreparedStatementCache(connection, maxSize = 5)

        cache.get("IDLE_1").use { it.step() }
        cache.get("IDLE_2").use { it.step() }
        assertThat(cache.size()).isEqualTo(2)

        val active = cache.get("ACTIVE")
        active.step()

        // Closing the cache also closes prepared statements immediately but leaves checked-out
        // ones open.
        cache.close()
        val statementMap = connection.preparedStatementsBySql
        assertThat(cache.size()).isEqualTo(0)
        assertThat(statementMap.getValue("IDLE_1").single().isClosed).isTrue()
        assertThat(statementMap.getValue("IDLE_2").single().isClosed).isTrue()
        assertThat(statementMap.getValue("ACTIVE").single().isClosed).isFalse()

        // Checked-out statement can still be stepped and is finalized directly when closed.
        active.step()
        active.close()
        assertThat(statementMap.getValue("ACTIVE").single().isClosed).isTrue()
        assertThat(statementMap.getValue("ACTIVE").single().invocations)
            .containsExactly("step", "step", "close")
            .inOrder()
        assertThat(cache.size()).isEqualTo(0)

        // Statements prepared after cache close are never added into the cache
        cache.get("AFTER_CLOSE").use { it.step() }
        assertThat(connection.preparedStatementsBySql.getValue("AFTER_CLOSE").single().isClosed)
            .isTrue()
        assertThat(cache.size()).isEqualTo(0)
    }

    @Test
    fun cachedStatementFailureDuringReset() {
        val connection = FakeConnection()
        val cache = PreparedStatementCache(connection, maxSize = 2)
        val sql = "INSERT INTO Pet VALUES (?)"

        val cachedStmt = cache.get(sql)
        val preparedStatement = connection.preparedStatements.single()
        val failure = SQLiteException("constraint failed")
        preparedStatement.throwOnReset = failure

        assertThrows<SQLiteException> { cachedStmt.close() }.isSameInstanceAs(failure)
        assertThat(preparedStatement.isClosed).isTrue()
        assertThat(cache.size()).isEqualTo(0)

        cache.get(sql).use { it.step() }
        assertThat(connection.preparedStatements).hasSize(2)
        assertThat(connection.preparedStatements[1].isClosed).isFalse()
        assertThat(cache.size()).isEqualTo(1)

        cache.close()
        assertThat(connection.preparedStatements.all { it.isClosed }).isTrue()
    }

    private fun assertThrowsClosed(block: () -> Unit) {
        val subject = assertThrows<SQLiteException> { block() }
        // On Android host tests, android.database.SQLException is stubbed with returnDefaultValues,
        // so getMessage() returns null.
        val isSQLiteExceptionStub = SQLiteException("probe").message == null
        if (!isSQLiteExceptionStub) {
            subject.hasMessageThat().isEqualTo("Error code: 21, message: statement is closed")
        }
    }

    private class FakeStatement(val sql: String) : SQLiteStatement {
        var isClosed = false
        val invocations = mutableListOf<String>()
        var throwOnReset: Throwable? = null
        var throwOnClearBindings: Throwable? = null

        override fun bindBlob(index: Int, value: ByteArray) {
            invocations.add("bindBlob")
        }

        override fun bindDouble(index: Int, value: Double) {
            invocations.add("bindDouble")
        }

        override fun bindLong(index: Int, value: Long) {
            invocations.add("bindLong")
        }

        override fun bindText(index: Int, value: String) {
            invocations.add("bindText")
        }

        override fun bindNull(index: Int) {
            invocations.add("bindNull")
        }

        override fun getBlob(index: Int): ByteArray = byteArrayOf()

        override fun getDouble(index: Int): Double = 0.0

        override fun getLong(index: Int): Long = 0L

        override fun getText(index: Int): String = ""

        override fun isNull(index: Int): Boolean = false

        override fun getColumnCount(): Int = 0

        override fun getColumnName(index: Int): String = ""

        override fun getColumnType(index: Int): Int = SQLITE_DATA_TEXT

        override fun step(): Boolean {
            invocations.add("step")
            return false
        }

        override fun reset() {
            invocations.add("reset")
            throwOnReset?.let { throw it }
        }

        override fun clearBindings() {
            invocations.add("clearBindings")
            throwOnClearBindings?.let { throw it }
        }

        override fun close() {
            invocations.add("close")
            isClosed = true
        }
    }

    private class FakeConnection : SQLiteConnection {
        val preparedStatements = mutableListOf<FakeStatement>()

        val preparedStatementsBySql: Map<String, List<FakeStatement>>
            get() = preparedStatements.groupBy { it.sql }

        override fun inTransaction(): Boolean = false

        override fun prepare(sql: String): SQLiteStatement {
            return FakeStatement(sql).also { preparedStatements.add(it) }
        }

        override fun close() {}
    }
}
