/*
 * Copyright (C) 2016 The Android Open Source Project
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

import androidx.room3.compiler.codegen.CodeLanguage
import androidx.room3.compiler.processing.XProcessingEnv
import androidx.room3.compiler.processing.util.Source
import androidx.room3.compiler.processing.util.XTestInvocation
import androidx.room3.compiler.processing.util.runKspTest
import androidx.room3.migration.bundle.EntityBundle
import androidx.room3.migration.bundle.FieldBundle
import androidx.room3.migration.bundle.ForeignKeyBundle
import androidx.room3.migration.bundle.IndexBundle
import androidx.room3.migration.bundle.PrimaryKeyBundle
import androidx.room3.migration.bundle.TABLE_NAME_PLACEHOLDER
import androidx.room3.util.SchemaDiffResult
import androidx.room3.vo.AutoMigration
import loadTestSource
import org.junit.Test
import org.junit.runners.Parameterized

class AutoMigrationWriterTest() {

    private val kotlinDatabaseSource =
        Source.kotlin(
            "MyDatabase.kt",
            """
            package foo.bar
            import androidx.room3.*
            @Database(entities = [], version = 1)
            abstract class MyDatabase : RoomDatabase() {
            }
            """
                .trimIndent(),
        )

    @Test
    fun validAutoMigrationWithDefaultValue() {
        val specSource =
            Source.kotlin(
                "ValidAutoMigrationWithDefault.kt",
                """
                package foo.bar
                import androidx.room3.migration.AutoMigrationSpec
                import androidx.sqlite.db.SupportSQLiteDatabase
                class ValidAutoMigrationWithDefault : AutoMigrationSpec {}
                """
                    .trimIndent(),
            )

        runKspTest(sources = listOf(specSource)) { invocation ->
            val autoMigrationResultWithNewAddedColumn =
                AutoMigration(
                    from = 1,
                    to = 2,
                    schemaDiff =
                        SchemaDiffResult(
                            addedColumns =
                                listOf(
                                    AutoMigration.AddedColumn(
                                        "Song",
                                        FieldBundle("artistId", "artistId", "INTEGER", true, "0"),
                                    )
                                ),
                            addedIndices = listOf(),
                            deletedColumns = listOf(),
                            addedTables = setOf(),
                            complexChangedTables = mapOf(),
                            renamedTables = mapOf(),
                            deletedTables = listOf(),
                            fromViews = emptyList(),
                            toViews = emptyList(),
                        ),
                    specElement =
                        invocation.processingEnv.requireTypeElement(
                            "foo.bar.ValidAutoMigrationWithDefault"
                        ),
                    isSpecProvided = false,
                )
            AutoMigrationWriter(
                    autoMigration = autoMigrationResultWithNewAddedColumn,
                    dbElement = invocation.processingEnv.requireTypeElement("foo.bar.MyDatabase"),
                    writerContext =
                        TypeWriter.WriterContext(
                            codeLanguage = CodeLanguage.KOTLIN,
                            targetPlatforms = setOf(XProcessingEnv.Platform.JVM),
                            javaLambdaSyntaxAvailable = false,
                            validateChunkSize = 300,
                        ),
                )
                .write(invocation.processingEnv)

            val expectedFile = "kotlin/ValidAutoMigrationWithDefault.kt"
            invocation.assertCompilationResult {
                generatedSource(
                    loadTestSource(
                        "autoMigrationWriter/output/$expectedFile",
                        "foo.bar.MyDatabase_AutoMigration_1_2_Impl",
                    )
                )
            }
        }
    }

    @Test
    fun validAutoMigrationWithoutDefaultValue() {
        val specSource =
            Source.kotlin(
                "ValidAutoMigrationWithoutDefault.kt",
                """
                package foo.bar
                import androidx.room3.migration.AutoMigrationSpec
                import androidx.sqlite.db.SupportSQLiteDatabase
                class ValidAutoMigrationWithoutDefault : AutoMigrationSpec {}
                """
                    .trimIndent(),
            )

        runKspTest(listOf(specSource)) { invocation ->
            val autoMigrationResultWithNewAddedColumn =
                AutoMigration(
                    from = 1,
                    to = 2,
                    schemaDiff =
                        SchemaDiffResult(
                            addedColumns =
                                listOf(
                                    AutoMigration.AddedColumn(
                                        "Song",
                                        FieldBundle("artistId", "artistId", "INTEGER", false, ""),
                                    )
                                ),
                            addedIndices = listOf(),
                            deletedColumns = listOf(),
                            addedTables = setOf(),
                            complexChangedTables = mapOf(),
                            renamedTables = mapOf(),
                            deletedTables = listOf(),
                            fromViews = emptyList(),
                            toViews = emptyList(),
                        ),
                    specElement =
                        invocation.processingEnv.requireTypeElement(
                            "foo.bar.ValidAutoMigrationWithoutDefault"
                        ),
                    isSpecProvided = false,
                )
            AutoMigrationWriter(
                    autoMigration = autoMigrationResultWithNewAddedColumn,
                    dbElement = invocation.processingEnv.requireTypeElement("foo.bar.MyDatabase"),
                    writerContext =
                        TypeWriter.WriterContext(
                            codeLanguage = CodeLanguage.KOTLIN,
                            targetPlatforms = setOf(XProcessingEnv.Platform.JVM),
                            javaLambdaSyntaxAvailable = false,
                            validateChunkSize = 300,
                        ),
                )
                .write(invocation.processingEnv)

            val expectedFile = "kotlin/ValidAutoMigrationWithoutDefault.kt"

            invocation.assertCompilationResult {
                generatedSource(
                    loadTestSource(
                        "autoMigrationWriter/output/$expectedFile",
                        "foo.bar.MyDatabase_AutoMigration_1_2_Impl",
                    )
                )
            }
        }
    }

    @Test
    fun validAutoMigrationWithProvidedSpec() {
        val specSource =
            Source.kotlin(
                "AutoMigrationWithProvidedSpec.kt",
                """
                package foo.bar
                import androidx.room3.ProvidedAutoMigrationSpec
                import androidx.room3.migration.AutoMigrationSpec
                import androidx.sqlite.db.SupportSQLiteDatabase

                @ProvidedAutoMigrationSpec
                class AutoMigrationWithProvidedSpec(val data: String) : AutoMigrationSpec {}
                """
                    .trimIndent(),
            )

        runKspTest(listOf(specSource)) { invocation ->
            val autoMigrationResultWithNewAddedColumn =
                AutoMigration(
                    from = 1,
                    to = 2,
                    schemaDiff =
                        SchemaDiffResult(
                            addedColumns =
                                listOf(
                                    AutoMigration.AddedColumn(
                                        "Song",
                                        FieldBundle("artistId", "artistId", "INTEGER", false, ""),
                                    )
                                ),
                            addedIndices = listOf(),
                            deletedColumns = listOf(),
                            addedTables = setOf(),
                            complexChangedTables = mapOf(),
                            renamedTables = mapOf(),
                            deletedTables = listOf(),
                            fromViews = emptyList(),
                            toViews = emptyList(),
                        ),
                    specElement =
                        invocation.processingEnv.requireTypeElement(
                            "foo.bar.AutoMigrationWithProvidedSpec"
                        ),
                    isSpecProvided = true,
                )
            AutoMigrationWriter(
                    autoMigration = autoMigrationResultWithNewAddedColumn,
                    dbElement = invocation.processingEnv.requireTypeElement("foo.bar.MyDatabase"),
                    writerContext =
                        TypeWriter.WriterContext(
                            codeLanguage = CodeLanguage.KOTLIN,
                            targetPlatforms = setOf(XProcessingEnv.Platform.JVM),
                            javaLambdaSyntaxAvailable = false,
                            validateChunkSize = 300,
                        ),
                )
                .write(invocation.processingEnv)

            val expectedFile = "kotlin/AutoMigrationWithProvidedSpec.kt"
            invocation.assertCompilationResult {
                generatedSource(
                    loadTestSource(
                        "autoMigrationWriter/output/$expectedFile",
                        "foo.bar.MyDatabase_AutoMigration_1_2_Impl",
                    )
                )
            }
        }
    }

    @Test
    fun validAutoMigrationWithKotlinObject() {
        val specSource =
            Source.kotlin(
                "ValidAutoMigrationWithKotlinObject.kt",
                """
                package foo.bar
                import androidx.room3.migration.AutoMigrationSpec
                object ValidAutoMigrationWithKotlinObject : AutoMigrationSpec
                """
                    .trimIndent(),
            )

        runKspTest(listOf(specSource)) { invocation ->
            val autoMigrationResultWithNewAddedColumn =
                AutoMigration(
                    from = 1,
                    to = 2,
                    schemaDiff =
                        SchemaDiffResult(
                            addedColumns =
                                listOf(
                                    AutoMigration.AddedColumn(
                                        "Song",
                                        FieldBundle("artistId", "artistId", "INTEGER", true, "0"),
                                    )
                                ),
                            addedIndices = listOf(),
                            deletedColumns = listOf(),
                            addedTables = setOf(),
                            complexChangedTables = mapOf(),
                            renamedTables = mapOf(),
                            deletedTables = listOf(),
                            fromViews = emptyList(),
                            toViews = emptyList(),
                        ),
                    specElement =
                        invocation.processingEnv.requireTypeElement(
                            "foo.bar.ValidAutoMigrationWithKotlinObject"
                        ),
                    isSpecProvided = false,
                )
            AutoMigrationWriter(
                    autoMigration = autoMigrationResultWithNewAddedColumn,
                    dbElement = invocation.processingEnv.requireTypeElement("foo.bar.MyDatabase"),
                    writerContext =
                        TypeWriter.WriterContext(
                            codeLanguage = CodeLanguage.KOTLIN,
                            targetPlatforms = setOf(XProcessingEnv.Platform.JVM),
                            javaLambdaSyntaxAvailable = false,
                            validateChunkSize = 300,
                        ),
                )
                .write(invocation.processingEnv)

            val expectedFile = "kotlin/ValidAutoMigrationWithKotlinObject.kt"
            invocation.assertCompilationResult {
                generatedSource(
                    loadTestSource(
                        "autoMigrationWriter/output/$expectedFile",
                        "foo.bar.MyDatabase_AutoMigration_1_2_Impl",
                    )
                )
            }
        }
    }

    @Test
    fun validAutoMigrationWithAddedIndex() {
        runKspTest(listOf()) { invocation ->
            val oldSong =
                EntityBundle(
                    tableName = "Song",
                    createSql =
                        "CREATE TABLE IF NOT EXISTS `$TABLE_NAME_PLACEHOLDER` (`id` INTEGER NOT NULL, " +
                            "`artistTitle` TEXT NOT NULL, PRIMARY KEY(`id`))",
                    fields =
                        listOf(
                            FieldBundle("id", "id", "INTEGER", true, null),
                            FieldBundle("artistTitle", "artistTitle", "TEXT", true, null),
                        ),
                    primaryKey = PrimaryKeyBundle(false, listOf("id")),
                    indices = emptyList(),
                    foreignKeys = emptyList(),
                )
            val newSong =
                EntityBundle(
                    tableName = "Song",
                    createSql =
                        "CREATE TABLE IF NOT EXISTS `$TABLE_NAME_PLACEHOLDER` (`id` INTEGER NOT NULL, " +
                            "`artistTitle` TEXT NOT NULL, PRIMARY KEY(`id`), FOREIGN KEY(`artistTitle`) " +
                            "REFERENCES `Artist`(`title`) ON UPDATE NO ACTION ON DELETE NO ACTION )",
                    fields =
                        listOf(
                            FieldBundle("id", "id", "INTEGER", true, null),
                            FieldBundle("artistTitle", "artistTitle", "TEXT", true, null),
                        ),
                    primaryKey = PrimaryKeyBundle(false, listOf("id")),
                    indices = emptyList(),
                    foreignKeys =
                        listOf(
                            ForeignKeyBundle(
                                table = "Artist",
                                onDelete = "NO ACTION",
                                onUpdate = "NO ACTION",
                                columns = listOf("artistTitle"),
                                referencedColumns = listOf("title"),
                            )
                        ),
                )
            val addedIndex =
                IndexBundle(
                    name = "index_Artist_title",
                    isUnique = true,
                    columnNames = listOf("title"),
                    orders = listOf("ASC"),
                    createSql =
                        "CREATE UNIQUE INDEX IF NOT EXISTS `index_Artist_title` ON " +
                            "`$TABLE_NAME_PLACEHOLDER` (`title`)",
                )
            val autoMigration =
                AutoMigration(
                    from = 1,
                    to = 2,
                    schemaDiff =
                        SchemaDiffResult(
                            addedColumns = listOf(),
                            addedIndices = listOf(AutoMigration.AddedIndex("Artist", addedIndex)),
                            deletedColumns = listOf(),
                            addedTables = setOf(),
                            complexChangedTables =
                                mapOf(
                                    "Song" to
                                        AutoMigration.ComplexChangedTable(
                                            tableName = "Song",
                                            tableNameWithNewPrefix = "_new_Song",
                                            oldVersionEntityBundle = oldSong,
                                            newVersionEntityBundle = newSong,
                                            renamedColumnsMap = mutableMapOf(),
                                        )
                                ),
                            renamedTables = mapOf(),
                            deletedTables = listOf(),
                            fromViews = emptyList(),
                            toViews = emptyList(),
                        ),
                    specElement = null,
                    isSpecProvided = false,
                )
            AutoMigrationWriter(
                    autoMigration = autoMigration,
                    dbElement = invocation.processingEnv.requireTypeElement("foo.bar.MyDatabase"),
                    writerContext =
                        TypeWriter.WriterContext(
                            codeLanguage = CodeLanguage.KOTLIN,
                            targetPlatforms = setOf(XProcessingEnv.Platform.JVM),
                            javaLambdaSyntaxAvailable = false,
                            validateChunkSize = 300,
                        ),
                )
                .write(invocation.processingEnv)

            invocation.assertCompilationResult {
                generatedSource(
                    Source.kotlin(
                        "foo/bar/MyDatabase_AutoMigration_1_2_Impl.kt",
                        """
                        package foo.bar

                        import androidx.room3.migration.Migration
                        import androidx.room3.util.foreignKeyCheck
                        import androidx.sqlite.SQLiteConnection
                        import androidx.sqlite.execSQL
                        import javax.`annotation`.processing.Generated
                        import kotlin.Suppress

                        @Generated(value = ["androidx.room3.RoomProcessor"])
                        @Suppress(names = ["UNCHECKED_CAST", "DEPRECATION", "REDUNDANT_PROJECTION", "REMOVAL", "OPT_IN_USAGE_ERROR", "OPT_IN_USAGE", "MemberExtensionConflict", "CAN_BE_VAL"])
                        internal class MyDatabase_AutoMigration_1_2_Impl : Migration {
                            public constructor() : super(1, 2)

                            public override suspend fun migrate(connection: SQLiteConnection) {
                                connection.execSQL("CREATE TABLE IF NOT EXISTS `_new_Song` (`id` INTEGER NOT NULL, `artistTitle` TEXT NOT NULL, PRIMARY KEY(`id`), FOREIGN KEY(`artistTitle`) REFERENCES `Artist`(`title`) ON UPDATE NO ACTION ON DELETE NO ACTION )")
                                connection.execSQL("INSERT INTO `_new_Song` (`id`,`artistTitle`) SELECT `id`,`artistTitle` FROM `Song`")
                                connection.execSQL("DROP TABLE `Song`")
                                connection.execSQL("ALTER TABLE `_new_Song` RENAME TO `Song`")
                                connection.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_Artist_title` ON `Artist` (`title`)")
                                foreignKeyCheck(connection, "Song")
                            }
                        }
                        """
                            .trimIndent(),
                    )
                )
            }
        }
    }

    private fun runKspTest(sources: List<Source>, handler: (XTestInvocation) -> Unit) {
        runKspTest(
            sources = sources + kotlinDatabaseSource,
            kotlincArguments = listOf("-jvm-target=11"),
            handler = handler,
        )
    }

    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "genLanguage={0}")
        fun params() = arrayOf(CodeLanguage.JAVA, CodeLanguage.KOTLIN)
    }
}
