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

import androidx.room3.concurrent.AtomicBoolean
import androidx.room3.concurrent.ReentrantLock
import androidx.room3.concurrent.withLock
import androidx.room3.util.SQLiteResultCode.SQLITE_MISUSE
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteStatement
import androidx.sqlite.throwSQLiteException
import kotlin.concurrent.Volatile

/**
 * An LRU statement cache that store prepared but not in use statements.
 *
 * When a statement from the connection is requested, if in the cache, it is checked-out and once
 * done using it is checked-in back. A map + queue is used so insertion order maintains LRU order.
 */
internal abstract class BasePreparedStatementCache(
    protected val connection: SQLiteConnection,
    private val maxSize: Int,
) {
    init {
        require(maxSize > 0) { "maxSize must be > 0" }
    }

    private val lock = ReentrantLock()
    private val cache = LinkedHashMap<String, SQLiteStatement>()
    @Volatile private var isClosed = false

    /**
     * Adds a prepared statement into the cache, evicting the least used one if the cache is at
     * capacity.
     */
    protected fun checkIn(sql: String, statement: SQLiteStatement) {
        check(statement !is BaseCachedStatement)
        if (isClosed) {
            statement.close()
            return
        }

        lock.withLock {
            if (cache.containsKey(sql)) {
                // A statement with the same SQL is already cached, refresh it's LRU position and
                // close the statement trying to check in since it won't be used anymore.
                cache[sql] = cache.remove(sql)!!
                statement.close()
                return
            }
        }

        // Reset the statement so that it can be reused once checked-out.
        try {
            statement.clearBindings()
            statement.reset()
        } catch (t: Throwable) {
            statement.close()
            throw t
        }

        val statementToClose: SQLiteStatement? = lock.withLock {
            if (isClosed || cache.containsKey(sql)) {
                // Cache was closed or another statement raced into the cache first, close the
                // statement trying to check in.
                statement
            } else {
                val evicted =
                    if (cache.size >= maxSize) {
                        val iterator = cache.entries.iterator()
                        val oldest = iterator.next().value
                        iterator.remove()
                        oldest
                    } else {
                        null
                    }
                cache[sql] = statement
                evicted
            }
        }
        statementToClose?.close()
    }

    /** Gets a prepared statement out of the cache, returning null for a cache miss. */
    protected fun checkOut(sql: String): SQLiteStatement? = lock.withLock {
        if (isClosed) {
            return null
        }
        cache.remove(sql)
    }

    fun size(): Int = lock.withLock { cache.size }

    /** Close the cache evicting all prepared statements. */
    fun close() {
        val statementsToClose = lock.withLock {
            isClosed = true
            val values = cache.values.toList()
            cache.clear()
            values
        }
        statementsToClose.forEach { it.close() }
    }

    protected abstract inner class BaseCachedStatement(
        private val sql: String,
        protected val delegate: SQLiteStatement,
    ) : SQLiteStatement {
        private val isClosed = AtomicBoolean(false)

        override fun bindBlob(index: Int, value: ByteArray) {
            throwIfClosed()
            delegate.bindBlob(index, value)
        }

        override fun bindDouble(index: Int, value: Double) {
            throwIfClosed()
            delegate.bindDouble(index, value)
        }

        override fun bindFloat(index: Int, value: Float) {
            throwIfClosed()
            delegate.bindFloat(index, value)
        }

        override fun bindLong(index: Int, value: Long) {
            throwIfClosed()
            delegate.bindLong(index, value)
        }

        override fun bindInt(index: Int, value: Int) {
            throwIfClosed()
            delegate.bindInt(index, value)
        }

        override fun bindBoolean(index: Int, value: Boolean) {
            throwIfClosed()
            delegate.bindBoolean(index, value)
        }

        override fun bindText(index: Int, value: String) {
            throwIfClosed()
            delegate.bindText(index, value)
        }

        override fun bindNull(index: Int) {
            throwIfClosed()
            delegate.bindNull(index)
        }

        override fun getBlob(index: Int): ByteArray {
            throwIfClosed()
            return delegate.getBlob(index)
        }

        override fun getDouble(index: Int): Double {
            throwIfClosed()
            return delegate.getDouble(index)
        }

        override fun getFloat(index: Int): Float {
            throwIfClosed()
            return delegate.getFloat(index)
        }

        override fun getLong(index: Int): Long {
            throwIfClosed()
            return delegate.getLong(index)
        }

        override fun getInt(index: Int): Int {
            throwIfClosed()
            return delegate.getInt(index)
        }

        override fun getBoolean(index: Int): Boolean {
            throwIfClosed()
            return delegate.getBoolean(index)
        }

        override fun getText(index: Int): String {
            throwIfClosed()
            return delegate.getText(index)
        }

        override fun isNull(index: Int): Boolean {
            throwIfClosed()
            return delegate.isNull(index)
        }

        override fun getColumnCount(): Int {
            throwIfClosed()
            return delegate.getColumnCount()
        }

        override fun getColumnName(index: Int): String {
            throwIfClosed()
            return delegate.getColumnName(index)
        }

        override fun getColumnNames(): List<String> {
            throwIfClosed()
            return delegate.getColumnNames()
        }

        override fun getColumnType(index: Int): Int {
            throwIfClosed()
            return delegate.getColumnType(index)
        }

        override fun reset() {
            throwIfClosed()
            delegate.reset()
        }

        override fun clearBindings() {
            throwIfClosed()
            delegate.clearBindings()
        }

        override fun close() {
            if (isClosed.compareAndSet(expect = false, update = true)) {
                checkIn(sql, delegate)
            }
        }

        protected fun throwIfClosed() {
            if (isClosed.get()) {
                throwSQLiteException(SQLITE_MISUSE, "statement is closed")
            }
        }
    }
}
