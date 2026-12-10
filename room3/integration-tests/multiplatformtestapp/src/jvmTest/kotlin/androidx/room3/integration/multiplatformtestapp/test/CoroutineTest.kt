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
import java.io.File
import kotlin.io.path.createTempFile
import kotlin.io.path.pathString

class CoroutineTest : BaseNonWebCoroutineTest() {

    private val tempFilePath = createTempFile("test.db").also { it.toFile().deleteOnExit() }

    override val databasePath: String
        get() = tempFilePath.pathString

    override fun getRoomDatabaseBuilder(): RoomDatabase.Builder<SampleDatabase> {
        return Room.databaseBuilder<SampleDatabase>(name = tempFilePath.pathString)
    }

    override fun getDriver(): SQLiteDriver = BundledSQLiteDriver()

    override fun fileExists(path: String): Boolean = File(path).exists()
}
