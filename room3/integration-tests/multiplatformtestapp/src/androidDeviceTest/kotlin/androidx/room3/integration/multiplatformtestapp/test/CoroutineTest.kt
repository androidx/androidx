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
import androidx.room3.Room
import androidx.room3.RoomDatabase
import androidx.room3.integration.multiplatformtestapp.test.util.UseDriver
import androidx.sqlite.SQLiteDriver
import androidx.sqlite.driver.AndroidSQLiteDriver
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import org.junit.runners.Parameterized.Parameters

@RunWith(Parameterized::class)
class CoroutineTest(private val driver: UseDriver) : BaseNonWebCoroutineTest() {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val file = instrumentation.targetContext.getDatabasePath("test.db")

    override val databasePath: String
        get() = file.path

    override fun getRoomDatabaseBuilder(): RoomDatabase.Builder<SampleDatabase> {
        return Room.databaseBuilder<SampleDatabase>(
            context = instrumentation.targetContext,
            name = file.path,
        )
    }

    override fun getDriver(): SQLiteDriver =
        when (driver) {
            UseDriver.BUNDLED -> BundledSQLiteDriver()
            UseDriver.ANDROID -> AndroidSQLiteDriver()
        }

    override fun fileExists(path: String): Boolean = File(path).exists()

    @BeforeTest
    override fun before() {
        assertThat(file).isNotNull()
        file.parentFile?.mkdirs()
        deleteDatabaseFile()
        super.before()
    }

    @AfterTest
    override fun after() {
        super.after()
        deleteDatabaseFile()
    }

    private fun deleteDatabaseFile() {
        instrumentation.targetContext.deleteDatabase(file.name)
    }

    companion object {
        @JvmStatic @Parameters(name = "driver={0}") fun drivers() = UseDriver.entries.toTypedArray()
    }
}
