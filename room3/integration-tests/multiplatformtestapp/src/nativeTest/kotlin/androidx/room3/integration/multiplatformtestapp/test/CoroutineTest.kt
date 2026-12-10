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

import androidx.room3.Room
import androidx.room3.RoomDatabase
import androidx.sqlite.SQLiteDriver
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlinx.cinterop.ExperimentalForeignApi
import platform.posix.F_OK
import platform.posix.access
import platform.posix.remove

@OptIn(ExperimentalForeignApi::class)
class CoroutineTest : BaseNonWebCoroutineTest() {

    private val filename = "/tmp/test-${Random.nextInt()}.db"

    override val databasePath: String
        get() = filename

    override fun getRoomDatabaseBuilder(): RoomDatabase.Builder<SampleDatabase> {
        return Room.databaseBuilder<SampleDatabase>(name = filename)
    }

    override fun getDriver(): SQLiteDriver = BundledSQLiteDriver()

    override fun fileExists(path: String): Boolean = access(path, F_OK) == 0

    @BeforeTest
    override fun before() {
        deleteDatabaseFile()
        super.before()
    }

    @AfterTest
    override fun after() {
        super.after()
        deleteDatabaseFile()
    }

    private fun deleteDatabaseFile() {
        remove(filename)
        remove("$filename-wal")
        remove("$filename-shm")
    }
}
