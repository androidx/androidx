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

package androidx.room3.autoclose

import androidx.kruth.assertThat
import androidx.kruth.assertThrows
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteDriver
import androidx.sqlite.SQLiteStatement
import java.util.Collections
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.fail
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.plus
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.yield
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(JUnit4::class)
class AutoCloserConcurrencyTest {

    @Test
    fun onAutoCloseCallbackCalled_afterConnectionsClosed() = runTest {
        val fakeDriver = FakeSQLiteDriver()
        val autoCloser =
            AutoCloser(
                    config = AutoCloserConfig(1L, TimeUnit.MILLISECONDS),
                    watch = AutoCloser.Watch { testScheduler.currentTime },
                )
                .apply {
                    initCoroutineScope(this@runTest)
                    setAutoOpenCallback {}
                }
        val driver = AutoClosingSQLiteDriver(autoCloser, fakeDriver)

        var callbackCount = 0
        var isOpenInCallback: Boolean? = null
        var allClosedInCallback: Boolean? = null
        autoCloser.setAutoCloseCallback {
            callbackCount++
            isOpenInCallback = autoCloser.isOpen()
            allClosedInCallback = fakeDriver.openedConnections.all { it.isClosed }
        }

        autoCloser.incrementCount()
        val connection = driver.open(":memory:")
        autoCloser.decrementCount()
        advanceUntilIdle()

        assertThat(callbackCount).isEqualTo(1)
        assertThat(isOpenInCallback).isFalse()
        assertThat(allClosedInCallback).isTrue()

        connection.close()
    }

    @Test
    fun onAutoCloseCallbackCalled_afterExplicitClose() = runTest {
        val fakeDriver = FakeSQLiteDriver()
        var closeCallbackCount = 0

        val autoCloser =
            AutoCloser(
                    config = AutoCloserConfig(50L, TimeUnit.MILLISECONDS),
                    watch = AutoCloser.Watch { testScheduler.currentTime },
                )
                .apply {
                    initCoroutineScope(this@runTest)
                    setAutoCloseCallback { closeCallbackCount++ }
                    setAutoOpenCallback {}
                }
        val driver = AutoClosingSQLiteDriver(autoCloser, fakeDriver)

        autoCloser.incrementCount()
        driver.open(":memory:")
        autoCloser.decrementCount()
        autoCloser.close()

        advanceTimeBy(100L)
        runCurrent()
        assertThat(closeCallbackCount).isEqualTo(0)
        assertThat(autoCloser.isOpen()).isFalse()
        assertThat(fakeDriver.openedConnections.all { it.isClosed }).isTrue()
    }

    @Test
    fun decrementAfterExplicitCloseWithActiveReferences() = runTest {
        val fakeDriver = FakeSQLiteDriver()
        var closeCallbackCount = 0

        val autoCloser =
            AutoCloser(
                    config = AutoCloserConfig(1L, TimeUnit.MILLISECONDS),
                    watch = AutoCloser.Watch { testScheduler.currentTime },
                )
                .apply {
                    initCoroutineScope(this@runTest)
                    setAutoCloseCallback { closeCallbackCount++ }
                    setAutoOpenCallback {}
                }
        val driver = AutoClosingSQLiteDriver(autoCloser, fakeDriver)

        autoCloser.incrementCount()
        autoCloser.incrementCount()
        driver.open(":memory:")

        autoCloser.close()

        assertThrows<IllegalStateException> { autoCloser.incrementCount() }
            .hasMessageThat()
            .isEqualTo("Attempting to use an already closed database.")

        // In-flight references can still decrement without throwing or scheduling auto-close.
        autoCloser.decrementCount()
        autoCloser.decrementCount()

        advanceTimeBy(100L)
        runCurrent()
        assertThat(closeCallbackCount).isEqualTo(0)
        assertThat(autoCloser.isOpen()).isFalse()
    }

    @Test
    fun referenceCountingStressTest() = runTest {
        val fakeDriver = FakeSQLiteDriver()
        val inAutoCloseCallback = AtomicBoolean(false)
        val closeCallbacks = AtomicInteger(0)

        val autoCloser =
            AutoCloser(
                    config = AutoCloserConfig(1L, TimeUnit.NANOSECONDS),
                    watch = AutoCloser.Watch { System.nanoTime() / 1_000_000L },
                )
                .apply { initCoroutineScope(backgroundScope + Dispatchers.Default) }
        autoCloser.setAutoCloseCallback {
            if (!inAutoCloseCallback.compareAndSet(false, true)) {
                fail("Overlapping onAutoCloseCallback")
            }
            try {
                if (autoCloser.isOpen()) {
                    fail("Database still open in auto-close callback")
                }
                closeCallbacks.incrementAndGet()
            } finally {
                inAutoCloseCallback.set(false)
            }
        }
        autoCloser.setAutoOpenCallback {
            if (inAutoCloseCallback.get()) {
                fail("onAutoOpenCallback ran during auto-close")
            }
        }
        val driver = AutoClosingSQLiteDriver(autoCloser, fakeDriver)
        autoCloser.incrementCount()
        val connection = driver.open(":memory:")
        autoCloser.decrementCount()

        val startSignal = CompletableDeferred<Unit>()
        val workers =
            List(8) {
                launch(Dispatchers.Default) {
                    startSignal.await()
                    repeat(2_000) { i ->
                        autoCloser.incrementCount()
                        try {
                            connection.prepare("SELECT 1").close()
                        } finally {
                            autoCloser.decrementCount()
                        }
                        if (i % 50 == 0) {
                            yield()
                        }
                    }
                }
            }
        assertThat(startSignal.complete(Unit)).isTrue()
        workers.joinAll()

        withContext(Dispatchers.Default) {
            withTimeoutOrNull(5.seconds) {
                while (autoCloser.isOpen()) {
                    delay(5L)
                }
            } ?: fail("Timed out waiting for database to auto-close")
        }
        assertThat(autoCloser.isOpen()).isFalse()
        assertThat(closeCallbacks.get()).isGreaterThan(0)

        autoCloser.close()
    }

    private class FakeSQLiteDriver : SQLiteDriver {
        val openedConnections = Collections.synchronizedList(mutableListOf<FakeSQLiteConnection>())

        override fun open(fileName: String): SQLiteConnection {
            return FakeSQLiteConnection().also { openedConnections += it }
        }
    }

    private class FakeSQLiteConnection : SQLiteConnection {
        @Volatile var isClosed = false

        override fun inTransaction() = false

        override fun prepare(sql: String): SQLiteStatement = FakeSQLiteStatement()

        override fun close() {
            isClosed = true
        }
    }

    private class FakeSQLiteStatement : SQLiteStatement {
        override fun bindBlob(index: Int, value: ByteArray) {}

        override fun bindDouble(index: Int, value: Double) {}

        override fun bindLong(index: Int, value: Long) {}

        override fun bindText(index: Int, value: String) {}

        override fun bindNull(index: Int) {}

        override fun getBlob(index: Int): ByteArray = ByteArray(0)

        override fun getDouble(index: Int): Double = 0.0

        override fun getLong(index: Int): Long = 0L

        override fun getText(index: Int): String = ""

        override fun isNull(index: Int): Boolean = false

        override fun getColumnCount(): Int = 0

        override fun getColumnName(index: Int): String = ""

        override fun getColumnType(index: Int): Int = 0

        override fun step(): Boolean = false

        override fun reset() {}

        override fun clearBindings() {}

        override fun close() {}
    }
}
