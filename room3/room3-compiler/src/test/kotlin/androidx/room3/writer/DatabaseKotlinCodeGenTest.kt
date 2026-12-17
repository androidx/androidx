/*
 * Copyright 2022 The Android Open Source Project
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

package androidx.room3.writer

import androidx.room3.DatabaseProcessingStep
import androidx.room3.compiler.processing.util.Source
import androidx.room3.compiler.processing.util.XTestInvocation
import androidx.room3.compiler.processing.util.runKspTest
import loadTestSource
import org.junit.Ignore
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestName
import writeTestSource

class DatabaseKotlinCodeGenTest {

    @get:Rule val testName = TestName()

    @Test
    fun database_simple() {
        val src =
            Source.kotlin(
                "MyDatabase.kt",
                """
                import androidx.room3.*

                @Database(entities = [MyEntity::class], version = 1, exportSchema = false)
                abstract class MyDatabase : RoomDatabase() {
                  abstract fun getDao(): MyDao
                }

                @Dao
                interface MyDao {
                  @Query("SELECT * FROM MyEntity")
                  fun getEntity(): MyEntity
                }

                @Entity
                data class MyEntity(
                    @PrimaryKey
                    var pk: Int
                )
                """
                    .trimIndent(),
            )
        runTest(sources = listOf(src), expectedFilePath = getTestGoldenPath(testName.methodName))
    }

    @Test
    fun database_withFtsAndView() {
        val src =
            Source.kotlin(
                "MyDatabase.kt",
                """
                import androidx.room3.*

                @Database(
                    entities = [
                        MyParentEntity::class,
                        MyEntity::class,
                        MyFtsEntity::class,
                    ],
                    views = [ MyView::class ],
                    version = 1,
                    exportSchema = false
                )
                abstract class MyDatabase : RoomDatabase() {
                  abstract fun getDao(): MyDao
                }

                @Dao
                interface MyDao {
                  @Query("SELECT * FROM MyEntity")
                  fun getEntity(): MyEntity
                }

                @Entity
                data class MyParentEntity(@PrimaryKey val parentKey: Long)

                @Entity(
                    foreignKeys = [
                        ForeignKey(
                            entity = MyParentEntity::class,
                            parentColumns = ["parentKey"],
                            childColumns = ["indexedCol"],
                            onDelete = ForeignKey.CASCADE
                        )
                    ],
                    indices = [Index("indexedCol")]
                )
                data class MyEntity(
                    @PrimaryKey
                    val pk: Int,
                    val indexedCol: String
                )

                @Fts4
                @Entity
                data class MyFtsEntity(
                    @PrimaryKey
                    @ColumnInfo(name = "rowid")
                    val pk: Int,
                    val text: String
                )

                @DatabaseView("SELECT text FROM MyFtsEntity")
                data class MyView(val text: String)
                """
                    .trimIndent(),
            )
        runTest(sources = listOf(src), expectedFilePath = getTestGoldenPath(testName.methodName))
    }

    @Test
    fun database_internalVisibility() {
        val src =
            Source.kotlin(
                "MyDatabase.kt",
                """
                import androidx.room3.*

                @Database(entities = [MyEntity::class], version = 1, exportSchema = false)
                internal abstract class MyDatabase : RoomDatabase() {
                  internal abstract fun getDao(): MyDao
                }

                @Dao
                internal abstract class MyDao {
                  @Query("SELECT * FROM MyEntity")
                  internal abstract fun getEntity(): MyEntity
                }

                @Entity
                @ConsistentCopyVisibility
                internal data class MyEntity internal constructor(
                    @PrimaryKey
                    var pk: Int
                )
                """
                    .trimIndent(),
            )
        runTest(sources = listOf(src), expectedFilePath = getTestGoldenPath(testName.methodName))
    }

    @Test
    fun database_java() {
        val dbSrc =
            Source.java(
                "MyDatabase",
                """
                import androidx.room3.*;

                @Database(entities = { MyEntity.class }, version = 1, exportSchema = false)
                public abstract class MyDatabase extends RoomDatabase {
                  abstract MyDao getDao();
                }
                """
                    .trimIndent(),
            )
        val daoSrc =
            Source.java(
                "MyDao",
                """
                import androidx.annotation.NonNull;
                import androidx.room3.*;

                @Dao
                public interface MyDao {
                  @Query("SELECT * FROM MyEntity")
                  @NonNull MyEntity getEntity();
                }
                """
                    .trimIndent(),
            )
        val entitySrc =
            Source.java(
                "MyEntity",
                """
                import androidx.room3.*;

                @Entity
                public class MyEntity {
                    @PrimaryKey
                    public int pk;
                }
                """
                    .trimIndent(),
            )
        runTest(
            sources = listOf(dbSrc, daoSrc, entitySrc),
            expectedFilePath = getTestGoldenPath(testName.methodName),
        )
    }

    // disabled after KGP 2.2.20 update due to https://youtrack.jetbrains.com/issue/KTLC-271
    @Ignore
    @Test
    fun database_packagePrivateVisibility_java() {
        val dbSrc =
            Source.java(
                "MyDatabase",
                """
                import androidx.room3.*;

                @Database(entities = { MyEntity.class }, version = 1, exportSchema = false)
                abstract class MyDatabase extends RoomDatabase {
                  abstract MyDao getDao();
                }
                """
                    .trimIndent(),
            )
        val daoSrc =
            Source.java(
                "MyDao",
                """
                import androidx.annotation.NonNull;
                import androidx.room3.*;

                @Dao
                interface MyDao {
                  @Query("SELECT * FROM MyEntity")
                  @NonNull MyEntity getEntity();
                }
                """
                    .trimIndent(),
            )
        val entitySrc =
            Source.java(
                "MyEntity",
                """
                import androidx.room3.*;

                @Entity
                class MyEntity {
                    @PrimaryKey
                    public int pk;
                }
                """
                    .trimIndent(),
            )
        runTest(
            sources = listOf(dbSrc, daoSrc, entitySrc),
            expectedFilePath = getTestGoldenPath(testName.methodName),
        )
    }

    @Test
    fun database_daoProperty() {
        val src =
            Source.kotlin(
                "MyDatabase.kt",
                """
                import androidx.room3.*

                @Database(entities = [MyEntity::class], version = 1, exportSchema = false)
                abstract class MyDatabase : RoomDatabase() {
                  abstract val dao: MyDao
                }

                @Dao
                abstract class MyDao {
                  @Query("SELECT * FROM MyEntity")
                  abstract fun getEntity(): MyEntity
                }

                @Entity
                data class MyEntity(
                    @PrimaryKey
                    val pk: Int
                )
                """
                    .trimIndent(),
            )
        runTest(sources = listOf(src), expectedFilePath = getTestGoldenPath(testName.methodName))
    }

    @Test
    fun database_providedConverters() {
        val src =
            Source.kotlin(
                "MyDatabase.kt",
                """
                import androidx.room3.*

                @Database(entities = [MyEntity::class], version = 1, exportSchema = false)
                @ColumnTypeConverters(FooConverter::class)
                @DaoReturnTypeConverters(FooReturnTypeConverter::class)
                abstract class MyDatabase : RoomDatabase() {
                  abstract fun getDao(): MyDao
                  abstract fun getSimpleDao(): SimpleDao
                }

                @Dao
                interface MyDao {
                  @Query("SELECT * FROM MyEntity")
                  suspend fun getEntity(): FooResult<MyEntity>
                }

                @Dao
                interface SimpleDao {
                  @Query("SELECT pk FROM MyEntity")
                  fun getIds(): List<Int>
                }

                @Entity
                data class MyEntity(
                    @PrimaryKey
                    val pk: Int,
                    val foo: Foo,
                )

                data class Foo(val data: String)

                class FooResult<T>(val data: T)

                @ProvidedColumnTypeConverter
                class FooConverter(val default: String) {
                  @ColumnTypeConverter
                  fun fromString(data: String?): Foo = Foo(data ?: default)

                  @ColumnTypeConverter
                  fun toString(foo: Foo): String = foo.data
                }

                @ProvidedDaoReturnTypeConverter
                class FooReturnTypeConverter(val default: String) {
                  @DaoReturnTypeConverter([OperationType.READ])
                  suspend fun <T> convert(executeAndConvert: suspend () -> T): FooResult<T> {
                    return FooResult(executeAndConvert.invoke())
                  }
                }
                """
                    .trimIndent(),
            )
        runTest(sources = listOf(src), expectedFilePath = getTestGoldenPath(testName.methodName))
    }

    private fun getTestGoldenPath(testName: String): String {
        return "kotlinCodeGen/$testName.kt"
    }

    private fun runTest(
        sources: List<Source>,
        expectedFilePath: String,
        handler: (XTestInvocation) -> Unit = {},
    ) {
        runKspTest(sources = sources, kotlincArguments = listOf("-jvm-target=11")) {
            val databaseFqn = "androidx.room3.Database"
            DatabaseProcessingStep()
                .process(
                    it.processingEnv,
                    mapOf(databaseFqn to it.roundEnv.getElementsAnnotatedWith(databaseFqn)),
                    it.roundEnv.isProcessingOver,
                )
            it.assertCompilationResult {
                val expectedSrc = loadTestSource(expectedFilePath, "MyDatabase_Impl")
                // Set ROOM_TEST_WRITE_SRCS env variable to make tests write expected sources,
                // handy for big sweeping code gen changes. ;)
                if (System.getenv("ROOM_TEST_WRITE_SRCS") != null) {
                    this.findGeneratedSource(expectedSrc.relativePath)?.let { expectedSrc ->
                        writeTestSource(source = expectedSrc, fileName = expectedFilePath)
                    }
                }
                this.generatedSource(expectedSrc)
                this.hasNoWarnings()
            }
            handler.invoke(it)
        }
    }
}
