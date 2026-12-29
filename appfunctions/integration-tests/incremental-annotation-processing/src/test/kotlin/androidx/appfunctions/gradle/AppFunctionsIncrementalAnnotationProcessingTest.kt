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

package androidx.appfunctions.gradle

import androidx.testutils.gradle.ProjectSetupRule
import com.google.common.truth.Expect
import com.google.common.truth.Truth.assertThat
import java.io.File
import org.gradle.testkit.runner.BuildResult
import org.gradle.testkit.runner.GradleRunner
import org.gradle.testkit.runner.TaskOutcome
import org.junit.Ignore
import org.junit.Rule
import org.junit.Test

class AppFunctionsIncrementalAnnotationProcessingTest {
    @get:Rule(order = 0) val projectSetup = ProjectSetupRule()

    @get:Rule(order = 1) val expect: Expect = Expect.create()

    private val appFunctionsVersion by lazy {
        projectSetup.getLibraryLatestVersionInLocalRepo(
            "androidx/appfunctions/appfunctions-compiler"
        )
    }

    @Test
    fun noChangeRebuild_tasksAreUpToDate() {
        setupProject()
        writeKotlinFile(
            module = "app",
            relativePath = "src/main/kotlin/appfunctions/testapp/MyInput.kt",
            content =
                """
                package appfunctions.testapp

                import androidx.appfunctions.AppFunctionSerializable

                @AppFunctionSerializable(isDescribedByKDoc = false)
                data class MyInput(val text: String)
                """
                    .trimIndent(),
        )
        writeKotlinFile(
            module = "app",
            relativePath = "src/main/kotlin/appfunctions/testapp/SimpleEntryPoint.kt",
            content =
                """
                package appfunctions.testapp

                import androidx.appfunctions.AppFunctionDeclaration
                import androidx.appfunctions.AppFunctionService
                import androidx.appfunctions.AppFunctionServiceEntryPoint

                @AppFunctionServiceEntryPoint("MySimpleService", "my_simple_service")
                abstract class SimpleEntryPoint : AppFunctionService() {
                    @AppFunctionDeclaration(isDescribedByKDoc = false)
                    internal fun simpleFunction(input: MyInput): String = input.text
                }
                """
                    .trimIndent(),
        )
        val initialBuild = runGradle(APP_COMPILE_TASK)
        assertThat(initialBuild.task(APP_COMPILE_TASK)?.outcome).isEqualTo(TaskOutcome.SUCCESS)
        assertThat(findGeneratedKotlinFiles("app") { it.name.endsWith("MyInputFactory.kt") })
            .hasSize(1)
        assertThat(findGeneratedKotlinFiles("app") { it.name == "MySimpleService.kt" }).hasSize(1)
        assertThat(
                findGeneratedKotlinFiles("app") {
                    it.name.endsWith("SimpleEntryPoint_AppFunctionInventory.kt")
                }
            )
            .hasSize(1)

        val rebuild = runGradle(APP_COMPILE_TASK)

        expect.that(rebuild.task(APP_KSP_TASK)?.outcome).isEqualTo(TaskOutcome.UP_TO_DATE)
        expect.that(rebuild.task(APP_COMPILE_TASK)?.outcome).isEqualTo(TaskOutcome.UP_TO_DATE)
    }

    @Test
    fun recoverFromFailedKspBuild_restoresIncrementalState() {
        setupProject()
        val entryPointFile =
            writeKotlinFile(
                module = "app",
                relativePath = "src/main/kotlin/appfunctions/testapp/SimpleEntryPoint.kt",
                content =
                    """
                    package appfunctions.testapp

                    import androidx.appfunctions.AppFunctionDeclaration
                    import androidx.appfunctions.AppFunctionService
                    import androidx.appfunctions.AppFunctionServiceEntryPoint

                    @AppFunctionServiceEntryPoint("MySimpleService", "my_simple_service")
                    abstract class SimpleEntryPoint : AppFunctionService() {
                        @AppFunctionDeclaration(isDescribedByKDoc = false)
                        internal fun simpleFunction(input: String): String = input
                    }
                    """
                        .trimIndent(),
            )

        val initialBuild = runGradle(APP_COMPILE_TASK)
        assertThat(initialBuild.task(APP_COMPILE_TASK)?.outcome).isEqualTo(TaskOutcome.SUCCESS)

        // Introduce a KSP error: java.io.File is not a supported AppFunction parameter type.
        entryPointFile.writeText(
            """
            package appfunctions.testapp

            import androidx.appfunctions.AppFunctionDeclaration
            import androidx.appfunctions.AppFunctionService
            import androidx.appfunctions.AppFunctionServiceEntryPoint
            import java.io.File

            @AppFunctionServiceEntryPoint("MySimpleService", "my_simple_service")
            abstract class SimpleEntryPoint : AppFunctionService() {
                @AppFunctionDeclaration(isDescribedByKDoc = false)
                internal fun simpleFunction(input: File): String = input.name
            }
            """
                .trimIndent()
        )
        val failedBuild = runGradleAndFail(APP_COMPILE_TASK)
        assertThat(failedBuild.task(APP_KSP_TASK)?.outcome).isEqualTo(TaskOutcome.FAILED)
        // Fix the entry point and rebuild incrementally.
        entryPointFile.writeText(
            """
            package appfunctions.testapp

            import androidx.appfunctions.AppFunctionDeclaration
            import androidx.appfunctions.AppFunctionService
            import androidx.appfunctions.AppFunctionServiceEntryPoint

            @AppFunctionServiceEntryPoint("MySimpleService", "my_simple_service")
            abstract class SimpleEntryPoint : AppFunctionService() {
                @AppFunctionDeclaration(isDescribedByKDoc = false)
                internal fun simpleFunction(recoveredInput: String): String = recoveredInput
            }
            """
                .trimIndent()
        )
        val recoveredBuild = runGradle(APP_COMPILE_TASK)

        expect.that(recoveredBuild.task(APP_KSP_TASK)?.outcome).isEqualTo(TaskOutcome.SUCCESS)
        expect.that(recoveredBuild.task(APP_COMPILE_TASK)?.outcome).isEqualTo(TaskOutcome.SUCCESS)
        expect
            .that(
                findGeneratedKotlinFiles("app") { it.name == "MySimpleService.kt" }
                    .single()
                    .readText()
            )
            .contains("recoveredInput")
        expect
            .that(
                findGeneratedKotlinFiles("app") {
                        it.name.endsWith("SimpleEntryPoint_AppFunctionInventory.kt")
                    }
                    .single()
                    .readText()
            )
            // Only check the diff is included in the generated output.
            .contains("recoveredInput")
    }

    @Test
    fun modifyUpstreamSchemaSerializableKDoc_propagatesToDownstreamXml() {
        // :schema defines SharedInput with KDoc; :app entry point consumes it.
        setupProject(includeSchemaModule = true)
        val sharedInputFile =
            writeKotlinFile(
                module = "schema",
                relativePath = "src/main/kotlin/appfunctions/schema/SharedInput.kt",
                content =
                    """
                    package appfunctions.schema

                    import androidx.appfunctions.AppFunctionSerializable

                    /** Initial shared input description. */
                    @AppFunctionSerializable(isDescribedByKDoc = true)
                    data class SharedInput(
                        /** Initial shared label description. */
                        val label: String,
                    )
                    """
                        .trimIndent(),
            )
        writeKotlinFile(
            module = "app",
            relativePath = "src/main/kotlin/appfunctions/testapp/SimpleEntryPoint.kt",
            content =
                """
                package appfunctions.testapp

                import androidx.appfunctions.AppFunctionDeclaration
                import androidx.appfunctions.AppFunctionService
                import androidx.appfunctions.AppFunctionServiceEntryPoint
                import appfunctions.schema.SharedInput

                @AppFunctionServiceEntryPoint("MySimpleService", "my_simple_service")
                abstract class SimpleEntryPoint : AppFunctionService() {
                    /**
                     * Uses a cross-module serializable.
                     *
                     * @param shared Shared input.
                     * @return Result string.
                     */
                    @AppFunctionDeclaration(isDescribedByKDoc = true)
                    internal fun useShared(shared: SharedInput): String = shared.label
                }
                """
                    .trimIndent(),
        )
        val initialBuild = runGradle(APP_COMPILE_TASK)
        assertThat(initialBuild.task(APP_COMPILE_TASK)?.outcome).isEqualTo(TaskOutcome.SUCCESS)

        // KDoc-only edit on SharedInput in :schema without touching :app.
        sharedInputFile.writeText(
            """
            package appfunctions.schema

            import androidx.appfunctions.AppFunctionSerializable

            /** Updated shared input description. */
            @AppFunctionSerializable(isDescribedByKDoc = true)
            data class SharedInput(
                /** Updated shared label description. */
                val label: String,
            )
            """
                .trimIndent()
        )
        val incrementalBuild = runGradle(APP_COMPILE_TASK)

        expect.that(incrementalBuild.task(SCHEMA_KSP_TASK)?.outcome).isEqualTo(TaskOutcome.SUCCESS)
        expect.that(incrementalBuild.task(APP_KSP_TASK)?.outcome).isEqualTo(TaskOutcome.SUCCESS)
        expect.that(incrementalBuild.task(APP_COMPILE_TASK)?.outcome).isEqualTo(TaskOutcome.SUCCESS)

        val content =
            findGeneratedResourceFiles("app") { it.name == "my_simple_service.xml" }
                .single()
                .readText()
        // Verify that the updated KDoc from another module is propagated.
        expect.that(content).contains("Updated shared input description.")
        expect.that(content).contains("Updated shared label description.")
    }

    @Test
    fun modifyUpstreamSchema_updatesDownstreamSchemaInventory() {
        // :schema defines SampleSchema; :app aggregates schema metadata.
        setupProject(includeSchemaModule = true, generateMetadataFromSchema = true)
        val sampleSchemaFile =
            writeKotlinFile(
                module = "schema",
                relativePath = "src/main/kotlin/appfunctions/schema/SampleSchema.kt",
                content =
                    """
                    package appfunctions.schema

                    import androidx.appfunctions.AppFunctionSchemaDefinition

                    @AppFunctionSchemaDefinition(name = "sampleAction", version = 1, category = "sample")
                    interface SampleSchema {
                        suspend fun sampleAction(input: String): String
                    }
                    """
                        .trimIndent(),
            )
        writeKotlinFile(
            module = "app",
            relativePath = "src/main/kotlin/appfunctions/testapp/AppPlaceholder.kt",
            content =
                """
                package appfunctions.testapp

                class AppPlaceholder
                """
                    .trimIndent(),
        )

        val initialBuild = runGradle(APP_COMPILE_TASK)
        assertThat(initialBuild.task(APP_COMPILE_TASK)?.outcome).isEqualTo(TaskOutcome.SUCCESS)

        // Add a parameter to SampleSchema in :schema without touching :app.
        sampleSchemaFile.writeText(
            """
            package appfunctions.schema

            import androidx.appfunctions.AppFunctionSchemaDefinition

            @AppFunctionSchemaDefinition(name = "sampleAction", version = 1, category = "sample")
            interface SampleSchema {
                suspend fun sampleAction(input: String, extraParam: String? = null): String
            }
            """
                .trimIndent()
        )
        val incrementalBuild = runGradle(APP_COMPILE_TASK)

        expect.that(incrementalBuild.task(SCHEMA_KSP_TASK)?.outcome).isEqualTo(TaskOutcome.SUCCESS)
        expect.that(incrementalBuild.task(APP_KSP_TASK)?.outcome).isEqualTo(TaskOutcome.SUCCESS)
        expect.that(incrementalBuild.task(APP_COMPILE_TASK)?.outcome).isEqualTo(TaskOutcome.SUCCESS)
        expect
            .that(
                findGeneratedKotlinFiles("app") {
                        it.name.endsWith("SchemaAppFunctionInventory_Impl.kt")
                    }
                    .single()
                    .readText()
            )
            // Verify that the downstream schema inventory includes the new parameter.
            .contains("extraParam")
    }

    @Test
    fun deleteSerializableAndNestedSerializable_removesGeneratedOutputs() {
        setupProject()
        val myInputFile =
            writeKotlinFile(
                module = "app",
                relativePath = "src/main/kotlin/appfunctions/testapp/MyInput.kt",
                content =
                    """
                    package appfunctions.testapp

                    import androidx.appfunctions.AppFunctionSerializable

                    @AppFunctionSerializable(isDescribedByKDoc = false)
                    data class MyInput(val text: String)
                    """
                        .trimIndent(),
            )
        val outerFile =
            writeKotlinFile(
                module = "app",
                relativePath = "src/main/kotlin/appfunctions/testapp/Outer.kt",
                content =
                    """
                    package appfunctions.testapp

                    import androidx.appfunctions.AppFunctionSerializable

                    @AppFunctionSerializable(isDescribedByKDoc = false)
                    data class Outer(val label: String) {
                        @AppFunctionSerializable(isDescribedByKDoc = false)
                        data class NestedInput(val tag: String)
                    }
                    """
                        .trimIndent(),
            )
        val entryPointFile =
            writeKotlinFile(
                module = "app",
                relativePath = "src/main/kotlin/appfunctions/testapp/SimpleEntryPoint.kt",
                content =
                    """
                    package appfunctions.testapp

                    import androidx.appfunctions.AppFunctionDeclaration
                    import androidx.appfunctions.AppFunctionService
                    import androidx.appfunctions.AppFunctionServiceEntryPoint

                    @AppFunctionServiceEntryPoint("MySimpleService", "my_simple_service")
                    abstract class SimpleEntryPoint : AppFunctionService() {
                        @AppFunctionDeclaration(isDescribedByKDoc = false)
                        internal fun simpleFunction(
                            input: MyInput,
                            outer: Outer,
                            nested: Outer.NestedInput,
                        ): String = input.text + outer.label + nested.tag
                    }
                    """
                        .trimIndent(),
            )
        val testWrapperFile =
            writeKotlinFile(
                module = "app",
                relativePath = "src/test/kotlin/appfunctions/testapp/TestWrapper.kt",
                content =
                    """
                    package appfunctions.testapp

                    import androidx.appfunctions.AppFunctionSerializable

                    @AppFunctionSerializable(isDescribedByKDoc = false)
                    data class TestWrapper(val input: MyInput, val nested: Outer.NestedInput)
                    """
                        .trimIndent(),
            )
        val initialBuild = runGradle(APP_COMPILE_UNIT_TEST_TASK)
        assertThat(initialBuild.task(APP_COMPILE_UNIT_TEST_TASK)?.outcome)
            .isEqualTo(TaskOutcome.SUCCESS)
        assertThat(findGeneratedKotlinFiles("app") { it.name.endsWith("MyInputFactory.kt") })
            .hasSize(1)
        assertThat(findGeneratedKotlinFiles("app") { it.name.endsWith("NestedInputFactory.kt") })
            .hasSize(1)

        // Delete MyInput and nested Outer.NestedInput, and update references.
        assertThat(myInputFile.delete()).isTrue()
        outerFile.writeText(
            """
            package appfunctions.testapp

            import androidx.appfunctions.AppFunctionSerializable

            @AppFunctionSerializable(isDescribedByKDoc = false)
            data class Outer(val label: String)
            """
                .trimIndent()
        )
        entryPointFile.writeText(
            """
            package appfunctions.testapp

            import androidx.appfunctions.AppFunctionDeclaration
            import androidx.appfunctions.AppFunctionService
            import androidx.appfunctions.AppFunctionServiceEntryPoint

            @AppFunctionServiceEntryPoint("MySimpleService", "my_simple_service")
            abstract class SimpleEntryPoint : AppFunctionService() {
                @AppFunctionDeclaration(isDescribedByKDoc = false)
                internal fun simpleFunction(outer: Outer): String = outer.label
            }
            """
                .trimIndent()
        )
        testWrapperFile.writeText(
            """
            package appfunctions.testapp

            import androidx.appfunctions.AppFunctionSerializable

            @AppFunctionSerializable(isDescribedByKDoc = false)
            data class TestWrapper(val text: String)
            """
                .trimIndent()
        )
        // Compile unit tests instead of main alone so Kotlin IC diffs :app's main classes on a
        // downstream classpath, which is what triggers KT-80412 on deleted '$' classes.
        val incrementalBuild = runGradle(APP_COMPILE_UNIT_TEST_TASK)

        expect.that(incrementalBuild.task(APP_KSP_TASK)?.outcome).isEqualTo(TaskOutcome.SUCCESS)
        expect.that(incrementalBuild.task(APP_COMPILE_TASK)?.outcome).isEqualTo(TaskOutcome.SUCCESS)
        expect
            .that(incrementalBuild.task(APP_KSP_UNIT_TEST_TASK)?.outcome)
            .isEqualTo(TaskOutcome.SUCCESS)
        expect
            .that(incrementalBuild.task(APP_COMPILE_UNIT_TEST_TASK)?.outcome)
            .isEqualTo(TaskOutcome.SUCCESS)

        expect
            .that(findGeneratedKotlinFiles("app") { it.name.endsWith("MyInputFactory.kt") })
            .isEmpty()
        expect
            .that(findGeneratedKotlinFiles("app") { it.name.endsWith("NestedInputFactory.kt") })
            .isEmpty()

        val content =
            findGeneratedKotlinFiles(module = "app", sourceSet = "debugUnitTest") {
                    it.name.endsWith("TestWrapperFactory.kt")
                }
                .single()
                .readText()
        expect.that(content).doesNotContain("MyInput")
        expect.that(content).doesNotContain("NestedInput")

        val registries =
            findGeneratedKotlinFiles("app") { it.name.contains("SerializableComponentRegistry") }
        expect.that(registries.single().readText()).doesNotContain("MyInput")
        expect.that(registries.single().readText()).doesNotContain("NestedInput")
    }

    @Test
    fun deleteUpstreamSchema_removesDeletedSchemaAndPreservesRemainingSchema() {
        // :schema defines two schemas; :app aggregates schema metadata and includes a
        // unit-test source so :app:compileDebugUnitTestKotlin runs incrementally with :app's main
        // classes (including SchemaAppFunctionInventory_Impl) on its classpath.
        setupProject(includeSchemaModule = true, generateMetadataFromSchema = true)
        val sampleSchemaFile =
            writeKotlinFile(
                module = "schema",
                relativePath = "src/main/kotlin/appfunctions/schema/SampleSchema.kt",
                content =
                    """
                    package appfunctions.schema

                    import androidx.appfunctions.AppFunctionSchemaDefinition

                    @AppFunctionSchemaDefinition(name = "sampleAction", version = 1, category = "sample")
                    interface SampleSchema {
                        suspend fun sampleAction(input: String): String
                    }
                    """
                        .trimIndent(),
            )
        writeKotlinFile(
            module = "schema",
            relativePath = "src/main/kotlin/appfunctions/schema/SecondSchema.kt",
            content =
                """
                package appfunctions.schema

                import androidx.appfunctions.AppFunctionSchemaDefinition

                @AppFunctionSchemaDefinition(name = "secondAction", version = 1, category = "sample")
                interface SecondSchema {
                    suspend fun secondAction(input: String): String
                }
                """
                    .trimIndent(),
        )
        writeKotlinFile(
            module = "app",
            relativePath = "src/main/kotlin/appfunctions/testapp/AppPlaceholder.kt",
            content =
                """
                package appfunctions.testapp

                class AppPlaceholder
                """
                    .trimIndent(),
        )
        writeKotlinFile(
            module = "app",
            relativePath = "src/test/kotlin/appfunctions/testapp/UnitTestSourceConsumer.kt",
            content =
                """
                package appfunctions.testapp

                class UnitTestSourceConsumer {
                    fun referenceAppClass() {
                        println(AppPlaceholder::class.simpleName)
                    }
                }
                """
                    .trimIndent(),
        )
        val initialBuild = runGradle(APP_COMPILE_UNIT_TEST_TASK)
        assertThat(initialBuild.task(APP_COMPILE_UNIT_TEST_TASK)?.outcome)
            .isEqualTo(TaskOutcome.SUCCESS)
        val initialInventoryContent =
            findGeneratedKotlinFiles("app") {
                    it.name.endsWith("SchemaAppFunctionInventory_Impl.kt")
                }
                .single()
                .readText()
        assertThat(initialInventoryContent).contains("sampleAction")
        assertThat(initialInventoryContent).contains("secondAction")

        assertThat(sampleSchemaFile.delete()).isTrue()
        // Compile unit tests instead of main alone so Kotlin IC diffs :app's main classes on a
        // downstream classpath, which is what triggers KT-80412 on deleted '$' classes.
        val incrementalBuild = runGradle(APP_COMPILE_UNIT_TEST_TASK)

        expect.that(incrementalBuild.task(SCHEMA_KSP_TASK)?.outcome).isEqualTo(TaskOutcome.SUCCESS)
        expect.that(incrementalBuild.task(APP_KSP_TASK)?.outcome).isEqualTo(TaskOutcome.SUCCESS)
        expect.that(incrementalBuild.task(APP_COMPILE_TASK)?.outcome).isEqualTo(TaskOutcome.SUCCESS)
        expect
            .that(incrementalBuild.task(APP_COMPILE_UNIT_TEST_TASK)?.outcome)
            .isEqualTo(TaskOutcome.SUCCESS)

        val content =
            findGeneratedKotlinFiles("app") {
                    it.name.endsWith("SchemaAppFunctionInventory_Impl.kt")
                }
                .single()
                .readText()
        expect.that(content).doesNotContain("sampleAction")
        expect.that(content).contains("secondAction")
    }

    // Completeness guardrail for switching processors from aggregating=true to aggregating=false:
    // this KDoc-only edit (no ABI change on Inner) ensures transitive same-module KSFile
    // Dependencies (Inner.kt -> Outer.kt -> EntryPoint / Signature) are not dropped.
    @Test
    fun modifyTransitiveSerializableKDoc_updatesXmlAndRegistry() {
        setupProject()
        val innerFile =
            writeKotlinFile(
                module = "app",
                relativePath = "src/main/kotlin/appfunctions/testapp/Inner.kt",
                content =
                    """
                    package appfunctions.testapp

                    import androidx.appfunctions.AppFunctionSerializable

                    /** Initial inner description. */
                    @AppFunctionSerializable(isDescribedByKDoc = true)
                    data class Inner(
                        /** Initial inner value description. */
                        val value: String,
                    )
                    """
                        .trimIndent(),
            )
        writeKotlinFile(
            module = "app",
            relativePath = "src/main/kotlin/appfunctions/testapp/Outer.kt",
            content =
                """
                package appfunctions.testapp

                import androidx.appfunctions.AppFunctionSerializable

                /** Outer serializable wrapping Inner. */
                @AppFunctionSerializable(isDescribedByKDoc = true)
                data class Outer(
                    /** Nested inner property. */
                    val inner: Inner,
                )
                """
                    .trimIndent(),
        )
        writeKotlinFile(
            module = "app",
            relativePath = "src/main/kotlin/appfunctions/testapp/SimpleEntryPoint.kt",
            content =
                """
                package appfunctions.testapp

                import androidx.appfunctions.AppFunctionDeclaration
                import androidx.appfunctions.AppFunctionService
                import androidx.appfunctions.AppFunctionServiceEntryPoint

                @AppFunctionServiceEntryPoint("MySimpleService", "my_simple_service")
                abstract class SimpleEntryPoint : AppFunctionService() {
                    /**
                     * A simple function.
                     *
                     * @param outer Transitive serializable input.
                     * @return Result string.
                     */
                    // Reference only Outer (not outer.inner) so SimpleEntryPoint depends on Inner
                    // purely transitively through Outer.
                    @AppFunctionDeclaration(isDescribedByKDoc = true)
                    internal fun simpleFunction(outer: Outer): String = outer.toString()
                }
                """
                    .trimIndent(),
        )
        writeKotlinFile(
            module = "app",
            relativePath = "src/main/kotlin/appfunctions/testapp/SimpleSignature.kt",
            content =
                """
                @file:OptIn(ExperimentalAppFunctionsApi::class)

                package appfunctions.testapp

                import androidx.appfunctions.AppFunctionSignature
                import androidx.appfunctions.ExperimentalAppFunctionsApi
                import androidx.appfunctions.metadata.AppFunctionMetadata

                // Serializable KDoc in XML is controlled by Inner's isDescribedByKDoc=true.
                @AppFunctionSignature(
                    scope = AppFunctionMetadata.SCOPE_GLOBAL,
                    appFunctionXmlFileName = "app_level_app_functions",
                    isDescribedByKDoc = false,
                )
                fun interface SimpleSignature {
                    suspend fun processOuter(outer: Outer): String
                }
                """
                    .trimIndent(),
        )
        val initialBuild = runGradle(APP_COMPILE_TASK)
        assertThat(initialBuild.task(APP_COMPILE_TASK)?.outcome).isEqualTo(TaskOutcome.SUCCESS)

        innerFile.writeText(
            """
            package appfunctions.testapp

            import androidx.appfunctions.AppFunctionSerializable

            /** Updated inner description. */
            @AppFunctionSerializable(isDescribedByKDoc = true)
            data class Inner(
                /** Updated inner value description. */
                val value: String,
            )
            """
                .trimIndent()
        )
        val incrementalBuild = runGradle(APP_COMPILE_TASK)

        expect.that(incrementalBuild.task(APP_KSP_TASK)?.outcome).isEqualTo(TaskOutcome.SUCCESS)
        expect.that(incrementalBuild.task(APP_COMPILE_TASK)?.outcome).isEqualTo(TaskOutcome.SUCCESS)

        val serviceXmlContent =
            findGeneratedResourceFiles("app") { it.name == "my_simple_service.xml" }
                .single()
                .readText()
        expect.that(serviceXmlContent).doesNotContain("Initial inner description.")
        expect.that(serviceXmlContent).contains("Updated inner description.")

        val signatureXmlContent =
            findGeneratedResourceFiles("app") { it.name == "app_level_app_functions.xml" }
                .single()
                .readText()
        expect.that(signatureXmlContent).doesNotContain("Initial inner description.")
        expect.that(signatureXmlContent).contains("Updated inner description.")

        val registryContent =
            findGeneratedKotlinFiles("app") { it.name.contains("SerializableComponentRegistry") }
                .single()
                .readText()
        expect.that(registryContent).doesNotContain("Initial inner description.")
        expect.that(registryContent).contains("Updated inner description.")
        expect.that(registryContent).contains("Updated inner value description.")
    }

    // Completeness guardrail verifying that adding a property to a transitive serializable updates
    // Inventory and XML metadata without touching Outer, SimpleEntryPoint, or SimpleSignature.
    @Test
    fun modifyTransitiveSerializableProperty_updatesInventoryAndXml() {
        setupProject()
        val innerFile =
            writeKotlinFile(
                module = "app",
                relativePath = "src/main/kotlin/appfunctions/testapp/Inner.kt",
                content =
                    """
                    package appfunctions.testapp

                    import androidx.appfunctions.AppFunctionSerializable

                    @AppFunctionSerializable(isDescribedByKDoc = false)
                    data class Inner(val value: String)
                    """
                        .trimIndent(),
            )
        writeKotlinFile(
            module = "app",
            relativePath = "src/main/kotlin/appfunctions/testapp/Outer.kt",
            content =
                """
                package appfunctions.testapp

                import androidx.appfunctions.AppFunctionSerializable

                @AppFunctionSerializable(isDescribedByKDoc = false)
                data class Outer(val inner: Inner)
                """
                    .trimIndent(),
        )
        writeKotlinFile(
            module = "app",
            relativePath = "src/main/kotlin/appfunctions/testapp/SimpleEntryPoint.kt",
            content =
                """
                package appfunctions.testapp

                import androidx.appfunctions.AppFunctionDeclaration
                import androidx.appfunctions.AppFunctionService
                import androidx.appfunctions.AppFunctionServiceEntryPoint

                @AppFunctionServiceEntryPoint("MySimpleService", "my_simple_service")
                abstract class SimpleEntryPoint : AppFunctionService() {
                    // Reference only Outer (not outer.inner) so SimpleEntryPoint depends on Inner
                    // purely transitively through Outer.
                    @AppFunctionDeclaration(isDescribedByKDoc = false)
                    internal fun simpleFunction(outer: Outer): String = outer.toString()
                }
                """
                    .trimIndent(),
        )
        writeKotlinFile(
            module = "app",
            relativePath = "src/main/kotlin/appfunctions/testapp/SimpleSignature.kt",
            content =
                """
                @file:OptIn(ExperimentalAppFunctionsApi::class)

                package appfunctions.testapp

                import androidx.appfunctions.AppFunctionSignature
                import androidx.appfunctions.ExperimentalAppFunctionsApi
                import androidx.appfunctions.metadata.AppFunctionMetadata

                @AppFunctionSignature(
                    scope = AppFunctionMetadata.SCOPE_GLOBAL,
                    appFunctionXmlFileName = "app_level_app_functions",
                    isDescribedByKDoc = false,
                )
                fun interface SimpleSignature {
                    suspend fun processOuter(outer: Outer): String
                }
                """
                    .trimIndent(),
        )
        val initialBuild = runGradle(APP_COMPILE_TASK)
        assertThat(initialBuild.task(APP_COMPILE_TASK)?.outcome).isEqualTo(TaskOutcome.SUCCESS)

        innerFile.writeText(
            """
            package appfunctions.testapp

            import androidx.appfunctions.AppFunctionSerializable

            @AppFunctionSerializable(isDescribedByKDoc = false)
            data class Inner(val value: String, val addedCount: Int = 0)
            """
                .trimIndent()
        )
        val incrementalBuild = runGradle(APP_COMPILE_TASK)

        expect.that(incrementalBuild.task(APP_KSP_TASK)?.outcome).isEqualTo(TaskOutcome.SUCCESS)
        expect.that(incrementalBuild.task(APP_COMPILE_TASK)?.outcome).isEqualTo(TaskOutcome.SUCCESS)
        expect
            .that(
                findGeneratedKotlinFiles("app") {
                        it.name.endsWith("SimpleEntryPoint_AppFunctionInventory.kt")
                    }
                    .single()
                    .readText()
            )
            .contains("addedCount")
        expect
            .that(
                findGeneratedResourceFiles("app") { it.name == "my_simple_service.xml" }
                    .single()
                    .readText()
            )
            .contains("addedCount")
        expect
            .that(
                findGeneratedResourceFiles("app") { it.name == "app_level_app_functions.xml" }
                    .single()
                    .readText()
            )
            .contains("addedCount")
    }

    @Ignore(
        "b/575390454: Inventory/XML/signature/serializable processors use aggregating=true, " +
            "dirtying unrelated SimpleEntryPoint.kt and regenerating MySimpleService.kt. " +
            "Fix by switching isolating outputs to aggregating=false with complete Dependencies."
    )
    @Test
    fun modifyEntryPoint_preservesUnrelatedServiceIsolation() {
        setupProject()
        writeKotlinFile(
            module = "app",
            relativePath = "src/main/kotlin/appfunctions/testapp/SimpleEntryPoint.kt",
            content =
                """
                package appfunctions.testapp

                import androidx.appfunctions.AppFunctionDeclaration
                import androidx.appfunctions.AppFunctionService
                import androidx.appfunctions.AppFunctionServiceEntryPoint

                @AppFunctionServiceEntryPoint("MySimpleService", "my_simple_service")
                abstract class SimpleEntryPoint : AppFunctionService() {
                    @AppFunctionDeclaration(isDescribedByKDoc = false)
                    internal fun simpleFunction(input: String): String = input
                }
                """
                    .trimIndent(),
        )
        val secondEntryPointFile =
            writeKotlinFile(
                module = "app",
                relativePath = "src/main/kotlin/appfunctions/testapp/SecondEntryPoint.kt",
                content =
                    """
                    package appfunctions.testapp

                    import androidx.appfunctions.AppFunctionDeclaration
                    import androidx.appfunctions.AppFunctionService
                    import androidx.appfunctions.AppFunctionServiceEntryPoint

                    @AppFunctionServiceEntryPoint("MySecondService", "my_second_service")
                    abstract class SecondEntryPoint : AppFunctionService() {
                        @AppFunctionDeclaration(isDescribedByKDoc = false)
                        internal fun secondFunction(message: String): String = message
                    }
                    """
                        .trimIndent(),
            )
        val initialBuild = runGradle(APP_COMPILE_TASK)
        assertThat(initialBuild.task(APP_COMPILE_TASK)?.outcome).isEqualTo(TaskOutcome.SUCCESS)

        val genSimpleService =
            findGeneratedKotlinFiles("app") { it.name == "MySimpleService.kt" }.single()
        val genSimpleInventory =
            findGeneratedKotlinFiles("app") {
                    it.name.endsWith("SimpleEntryPoint_AppFunctionInventory.kt")
                }
                .single()
        val genSimpleXml =
            findGeneratedResourceFiles("app") { it.name == "my_simple_service.xml" }.single()
        val initialSimpleServiceContent = genSimpleService.readText()
        val initialSimpleServiceTimestamp = genSimpleService.lastModified()
        val initialSimpleInventoryTimestamp = genSimpleInventory.lastModified()
        val initialSimpleXmlTimestamp = genSimpleXml.lastModified()

        // Modify SecondEntryPoint without touching SimpleEntryPoint.
        secondEntryPointFile.writeText(
            """
            package appfunctions.testapp

            import androidx.appfunctions.AppFunctionDeclaration
            import androidx.appfunctions.AppFunctionService
            import androidx.appfunctions.AppFunctionServiceEntryPoint

            @AppFunctionServiceEntryPoint("MySecondService", "my_second_service")
            abstract class SecondEntryPoint : AppFunctionService() {
                @AppFunctionDeclaration(isDescribedByKDoc = false)
                internal fun secondFunction(message: String): String = message

                @AppFunctionDeclaration(isDescribedByKDoc = false)
                internal fun secondCount(count: Int): Int = count
            }
            """
                .trimIndent()
        )
        val incrementalBuild = runGradle(APP_COMPILE_TASK)

        expect.that(incrementalBuild.task(APP_KSP_TASK)?.outcome).isEqualTo(TaskOutcome.SUCCESS)
        expect.that(incrementalBuild.task(APP_COMPILE_TASK)?.outcome).isEqualTo(TaskOutcome.SUCCESS)
        // Unrelated isolating outputs for SimpleEntryPoint should remain untouched.
        expect
            .withMessage(
                "Expected unrelated isolating output MySimpleService.kt not to be regenerated"
            )
            .that(genSimpleService.lastModified())
            .isEqualTo(initialSimpleServiceTimestamp)
        expect.that(genSimpleService.readText()).isEqualTo(initialSimpleServiceContent)
        expect
            .withMessage(
                "Expected unrelated isolating output SimpleEntryPoint_AppFunctionInventory.kt not to be regenerated"
            )
            .that(genSimpleInventory.lastModified())
            .isEqualTo(initialSimpleInventoryTimestamp)
        expect
            .withMessage(
                "Expected unrelated isolating output my_simple_service.xml not to be regenerated"
            )
            .that(genSimpleXml.lastModified())
            .isEqualTo(initialSimpleXmlTimestamp)
        // Checking second service entry point generated files.
        expect
            .that(
                findGeneratedKotlinFiles("app") {
                        it.name.endsWith("SecondEntryPoint_AppFunctionInventory.kt")
                    }
                    .single()
                    .readText()
            )
            .contains("secondCount")
        expect
            .that(
                findGeneratedResourceFiles("app") { it.name == "my_second_service.xml" }
                    .single()
                    .readText()
            )
            .contains("secondCount")
    }

    @Ignore(
        "b/575390454: Inventory/XML/signature/serializable processors use aggregating=true, " +
            "dirtying unrelated SimpleEntryPoint.kt and regenerating MySimpleService.kt. " +
            "Fix by switching isolating outputs to aggregating=false with complete Dependencies."
    )
    @Test
    fun deleteEntryPoint_removesGeneratedOutputsAndPreservesIsolation() {
        setupProject(generateV1Xml = true)
        writeKotlinFile(
            module = "app",
            relativePath = "src/main/kotlin/appfunctions/testapp/SimpleEntryPoint.kt",
            content =
                """
                package appfunctions.testapp

                import androidx.appfunctions.AppFunctionDeclaration
                import androidx.appfunctions.AppFunctionService
                import androidx.appfunctions.AppFunctionServiceEntryPoint

                @AppFunctionServiceEntryPoint("MySimpleService", "my_simple_service")
                abstract class SimpleEntryPoint : AppFunctionService() {
                    @AppFunctionDeclaration(isDescribedByKDoc = false)
                    internal fun simpleFunction(input: String): String = input
                }
                """
                    .trimIndent(),
        )
        val secondEntryPointFile =
            writeKotlinFile(
                module = "app",
                relativePath = "src/main/kotlin/appfunctions/testapp/SecondEntryPoint.kt",
                content =
                    """
                    package appfunctions.testapp

                    import androidx.appfunctions.AppFunctionDeclaration
                    import androidx.appfunctions.AppFunctionService
                    import androidx.appfunctions.AppFunctionServiceEntryPoint

                    @AppFunctionServiceEntryPoint("MySecondService", "my_second_service")
                    abstract class SecondEntryPoint : AppFunctionService() {
                        @AppFunctionDeclaration(isDescribedByKDoc = false)
                        internal fun secondFunction(message: String): String = message
                    }
                    """
                        .trimIndent(),
            )

        val initialBuild = runGradle(APP_COMPILE_TASK)
        assertThat(initialBuild.task(APP_COMPILE_TASK)?.outcome).isEqualTo(TaskOutcome.SUCCESS)

        val genSimpleService =
            findGeneratedKotlinFiles("app") { it.name == "MySimpleService.kt" }.single()
        val genSimpleInventory =
            findGeneratedKotlinFiles("app") {
                    it.name.endsWith("SimpleEntryPoint_AppFunctionInventory.kt")
                }
                .single()
        val genSimpleXml =
            findGeneratedResourceFiles("app") { it.name == "my_simple_service.xml" }.single()
        val genSimpleV1Xml =
            findGeneratedResourceFiles("app") { it.name == "my_simple_service-v1.xml" }.single()
        val initialSimpleServiceContent = genSimpleService.readText()
        val initialSimpleServiceTimestamp = genSimpleService.lastModified()
        val initialSimpleInventoryTimestamp = genSimpleInventory.lastModified()
        val initialSimpleXmlTimestamp = genSimpleXml.lastModified()
        val initialSimpleV1XmlTimestamp = genSimpleV1Xml.lastModified()

        assertThat(findGeneratedKotlinFiles("app") { it.name == "MySecondService.kt" }).hasSize(1)
        assertThat(findGeneratedResourceFiles("app") { it.name == "my_second_service.xml" })
            .hasSize(1)
        assertThat(findGeneratedResourceFiles("app") { it.name == "my_second_service-v1.xml" })
            .hasSize(1)

        // Delete SecondEntryPoint.
        assertThat(secondEntryPointFile.delete()).isTrue()
        val incrementalBuild = runGradle(APP_COMPILE_TASK)

        expect.that(incrementalBuild.task(APP_KSP_TASK)?.outcome).isEqualTo(TaskOutcome.SUCCESS)
        expect.that(incrementalBuild.task(APP_COMPILE_TASK)?.outcome).isEqualTo(TaskOutcome.SUCCESS)

        // Unrelated isolating outputs for SimpleEntryPoint should remain untouched.
        expect
            .withMessage(
                "Expected unrelated isolating output MySimpleService.kt not to be regenerated"
            )
            .that(genSimpleService.lastModified())
            .isEqualTo(initialSimpleServiceTimestamp)
        expect.that(genSimpleService.readText()).isEqualTo(initialSimpleServiceContent)
        expect
            .withMessage(
                "Expected unrelated isolating output SimpleEntryPoint_AppFunctionInventory.kt not to be regenerated"
            )
            .that(genSimpleInventory.lastModified())
            .isEqualTo(initialSimpleInventoryTimestamp)
        expect
            .withMessage(
                "Expected unrelated isolating output my_simple_service.xml not to be regenerated"
            )
            .that(genSimpleXml.lastModified())
            .isEqualTo(initialSimpleXmlTimestamp)
        expect
            .withMessage(
                "Expected unrelated isolating output my_simple_service-v1.xml not to be regenerated"
            )
            .that(genSimpleV1Xml.lastModified())
            .isEqualTo(initialSimpleV1XmlTimestamp)
        // All generated outputs for the deleted entry point should be removed.
        expect.that(findGeneratedKotlinFiles("app") { it.name == "MySecondService.kt" }).isEmpty()
        expect
            .that(
                findGeneratedKotlinFiles("app") {
                    it.name.endsWith("SecondEntryPoint_AppFunctionInventory.kt")
                }
            )
            .isEmpty()
        expect
            .that(findGeneratedResourceFiles("app") { it.name == "my_second_service.xml" })
            .isEmpty()
        expect
            .that(findGeneratedResourceFiles("app") { it.name == "my_second_service-v1.xml" })
            .isEmpty()
    }

    @Ignore(
        "b/575390454: AppFunctionSignatureProcessor uses aggregating=true for adapter outputs, " +
            "dirtying unrelated SimpleSignature.kt and regenerating " +
            "SimpleSignature_HandleAppFunctionRequestAdapter.kt. " +
            "Fix by switching isolating outputs to aggregating=false with complete Dependencies."
    )
    @Test
    fun addSignature_preservesUnrelatedSignatureIsolation() {
        setupProject()
        writeKotlinFile(
            module = "app",
            relativePath = "src/main/kotlin/appfunctions/testapp/SimpleSignature.kt",
            content =
                """
                @file:OptIn(ExperimentalAppFunctionsApi::class)

                package appfunctions.testapp

                import androidx.appfunctions.AppFunctionSignature
                import androidx.appfunctions.ExperimentalAppFunctionsApi
                import androidx.appfunctions.metadata.AppFunctionMetadata

                @AppFunctionSignature(
                    scope = AppFunctionMetadata.SCOPE_GLOBAL,
                    appFunctionXmlFileName = "app_level_app_functions",
                    isDescribedByKDoc = false,
                )
                fun interface SimpleSignature {
                    suspend fun ping(input: String): String
                }
                """
                    .trimIndent(),
        )
        val initialBuild = runGradle(APP_COMPILE_TASK)
        assertThat(initialBuild.task(APP_COMPILE_TASK)?.outcome).isEqualTo(TaskOutcome.SUCCESS)

        val genSimpleAdapter =
            findGeneratedKotlinFiles("app") {
                    it.name.endsWith("SimpleSignature_HandleAppFunctionRequestAdapter.kt")
                }
                .single()
        val initialSimpleAdapterContent = genSimpleAdapter.readText()
        val initialSimpleAdapterTimestamp = genSimpleAdapter.lastModified()

        // Add a new serializable + signature without touching SimpleSignature.
        writeKotlinFile(
            module = "app",
            relativePath = "src/main/kotlin/appfunctions/testapp/AddedInput.kt",
            content =
                """
                package appfunctions.testapp

                import androidx.appfunctions.AppFunctionSerializable

                @AppFunctionSerializable(isDescribedByKDoc = false)
                data class AddedInput(val flag: Boolean)
                """
                    .trimIndent(),
        )
        writeKotlinFile(
            module = "app",
            relativePath = "src/main/kotlin/appfunctions/testapp/AddedSignature.kt",
            content =
                """
                @file:OptIn(ExperimentalAppFunctionsApi::class)

                package appfunctions.testapp

                import androidx.appfunctions.AppFunctionSignature
                import androidx.appfunctions.ExperimentalAppFunctionsApi
                import androidx.appfunctions.metadata.AppFunctionMetadata

                @AppFunctionSignature(
                    scope = AppFunctionMetadata.SCOPE_GLOBAL,
                    appFunctionXmlFileName = "app_level_app_functions",
                    isDescribedByKDoc = false,
                )
                fun interface AddedSignature {
                    suspend fun runAdded(input: AddedInput): Boolean
                }
                """
                    .trimIndent(),
        )
        val incrementalBuild = runGradle(APP_COMPILE_TASK)

        expect.that(incrementalBuild.task(APP_KSP_TASK)?.outcome).isEqualTo(TaskOutcome.SUCCESS)
        expect.that(incrementalBuild.task(APP_COMPILE_TASK)?.outcome).isEqualTo(TaskOutcome.SUCCESS)
        // Unrelated isolating adapter output for SimpleSignature should remain untouched.
        expect
            .withMessage(
                "Expected unrelated isolating output SimpleSignature_HandleAppFunctionRequestAdapter.kt not to be regenerated"
            )
            .that(genSimpleAdapter.lastModified())
            .isEqualTo(initialSimpleAdapterTimestamp)
        expect.that(genSimpleAdapter.readText()).isEqualTo(initialSimpleAdapterContent)
        // Checking newly added signature generated files.
        expect
            .that(findGeneratedKotlinFiles("app") { it.name.endsWith("AddedInputFactory.kt") })
            .hasSize(1)
        expect
            .that(
                findGeneratedKotlinFiles("app") {
                    it.name.endsWith("AddedSignature_HandleAppFunctionRequestAdapter.kt")
                }
            )
            .hasSize(1)
        // Shared signature XML should contain both the existing and newly added signatures.
        val xmlContent =
            findGeneratedResourceFiles("app") { it.name == "app_level_app_functions.xml" }
                .single()
                .readText()
        expect.that(xmlContent).contains("ping")
        expect.that(xmlContent).contains("runAdded")
    }

    @Ignore(
        "b/575390454: AppFunctionSignatureProcessor uses aggregating=true for adapter outputs, " +
            "dirtying unrelated SimpleSignature.kt and regenerating " +
            "SimpleSignature_HandleAppFunctionRequestAdapter.kt. " +
            "Fix by switching isolating outputs to aggregating=false with complete Dependencies."
    )
    @Test
    fun deleteSignature_removesGeneratedOutputsAndPreservesIsolation() {
        setupProject()
        writeKotlinFile(
            module = "app",
            relativePath = "src/main/kotlin/appfunctions/testapp/SimpleSignature.kt",
            content =
                """
                @file:OptIn(ExperimentalAppFunctionsApi::class)

                package appfunctions.testapp

                import androidx.appfunctions.AppFunctionSignature
                import androidx.appfunctions.ExperimentalAppFunctionsApi
                import androidx.appfunctions.metadata.AppFunctionMetadata

                @AppFunctionSignature(
                    scope = AppFunctionMetadata.SCOPE_GLOBAL,
                    appFunctionXmlFileName = "app_level_app_functions",
                    isDescribedByKDoc = false,
                )
                fun interface SimpleSignature {
                    suspend fun ping(input: String): String
                }
                """
                    .trimIndent(),
        )
        val secondSignatureFile =
            writeKotlinFile(
                module = "app",
                relativePath = "src/main/kotlin/appfunctions/testapp/SecondSignature.kt",
                content =
                    """
                    @file:OptIn(ExperimentalAppFunctionsApi::class)

                    package appfunctions.testapp

                    import androidx.appfunctions.AppFunctionSignature
                    import androidx.appfunctions.ExperimentalAppFunctionsApi
                    import androidx.appfunctions.metadata.AppFunctionMetadata

                    @AppFunctionSignature(
                        scope = AppFunctionMetadata.SCOPE_GLOBAL,
                        appFunctionXmlFileName = "second_app_functions",
                        isDescribedByKDoc = false,
                    )
                    fun interface SecondSignature {
                        suspend fun pong(input: String): String
                    }
                    """
                        .trimIndent(),
            )

        val initialBuild = runGradle(APP_COMPILE_TASK)
        assertThat(initialBuild.task(APP_COMPILE_TASK)?.outcome).isEqualTo(TaskOutcome.SUCCESS)

        val genSimpleAdapter =
            findGeneratedKotlinFiles("app") {
                    it.name.endsWith("SimpleSignature_HandleAppFunctionRequestAdapter.kt")
                }
                .single()
        val initialSimpleAdapterContent = genSimpleAdapter.readText()
        val initialSimpleAdapterTimestamp = genSimpleAdapter.lastModified()

        assertThat(
                findGeneratedKotlinFiles("app") {
                    it.name.endsWith("SecondSignature_HandleAppFunctionRequestAdapter.kt")
                }
            )
            .hasSize(1)
        assertThat(findGeneratedResourceFiles("app") { it.name == "second_app_functions.xml" })
            .hasSize(1)

        // Delete SecondSignature.
        assertThat(secondSignatureFile.delete()).isTrue()
        val incrementalBuild = runGradle(APP_COMPILE_TASK)

        expect.that(incrementalBuild.task(APP_KSP_TASK)?.outcome).isEqualTo(TaskOutcome.SUCCESS)
        expect.that(incrementalBuild.task(APP_COMPILE_TASK)?.outcome).isEqualTo(TaskOutcome.SUCCESS)

        // Unrelated isolating adapter output for SimpleSignature should remain untouched.
        expect
            .withMessage(
                "Expected unrelated isolating output SimpleSignature_HandleAppFunctionRequestAdapter.kt not to be regenerated"
            )
            .that(genSimpleAdapter.lastModified())
            .isEqualTo(initialSimpleAdapterTimestamp)
        expect.that(genSimpleAdapter.readText()).isEqualTo(initialSimpleAdapterContent)
        expect
            .that(
                findGeneratedResourceFiles("app") { it.name == "app_level_app_functions.xml" }
                    .single()
                    .readText()
            )
            .contains("ping")
        // All generated outputs for the deleted signature should be removed.
        expect
            .that(
                findGeneratedKotlinFiles("app") {
                    it.name.endsWith("SecondSignature_HandleAppFunctionRequestAdapter.kt")
                }
            )
            .isEmpty()
        expect
            .that(findGeneratedResourceFiles("app") { it.name == "second_app_functions.xml" })
            .isEmpty()
    }

    private fun setupProject(
        includeSchemaModule: Boolean = false,
        generateMetadataFromSchema: Boolean = false,
        generateV1Xml: Boolean = false,
    ) {
        val projectRoot = projectSetup.rootDir
        val repositoriesBlock = buildString {
            appendLine("repositories {")
            projectSetup.allRepositoryPaths.forEach { repoPath ->
                val repoUri =
                    if (repoPath.contains("://")) repoPath else File(repoPath).toURI().toString()
                appendLine("    maven {")
                appendLine("        url '$repoUri'")
                appendLine("    }")
            }
            append("}")
        }

        val includedModules = if (includeSchemaModule) "':schema', ':app'" else "':app'"
        File(projectRoot, "settings.gradle")
            .writeText(
                """
                rootProject.name = "simple-project"
                include $includedModules
                """
                    .trimIndent() + "\n"
            )

        File(projectRoot, "build.gradle")
            .writeText(
                buildString {
                    appendLine("buildscript {")
                    appendLine(repositoriesBlock.prependIndent("    "))
                    appendLine()
                    appendLine("    dependencies {")
                    appendLine("        classpath \"${projectSetup.props.agpDependency}\"")
                    // AGP 9's built-in Kotlin compiles Kotlin without applying 'kotlin-android'.
                    // Pin kgpDependency here to match AndroidX's tip-of-tree KGP instead of AGP's
                    // older transitive default.
                    appendLine("        classpath \"${projectSetup.props.kgpDependency}\"")
                    appendLine(
                        "        classpath \"com.google.devtools.ksp:symbol-processing-gradle-plugin:${projectSetup.props.kspVersion}\""
                    )
                    appendLine("    }")
                    appendLine("}")
                    appendLine()
                    appendLine("allprojects {")
                    appendLine(repositoriesBlock.prependIndent("    "))
                    appendLine("}")
                }
            )

        if (includeSchemaModule) {
            writeManifest("schema")
            File(projectRoot, "schema/build.gradle")
                .writeText(
                    buildString {
                        appendLine("apply plugin: 'com.android.library'")
                        appendLine("apply plugin: 'com.google.devtools.ksp'")
                        appendLine()
                        appendLine(androidConfigBlock(namespace = "appfunctions.schema"))
                        appendLine()
                        appendLine("dependencies {")
                        appendLine(
                            "    implementation \"androidx.appfunctions:appfunctions:$appFunctionsVersion\""
                        )
                        appendLine(
                            "    ksp \"androidx.appfunctions:appfunctions-compiler:$appFunctionsVersion\""
                        )
                        appendLine("}")
                    }
                )
        }

        writeManifest("app")
        File(projectRoot, "app/build.gradle")
            .writeText(
                buildString {
                    appendLine("apply plugin: 'com.android.application'")
                    appendLine("apply plugin: 'com.google.devtools.ksp'")
                    appendLine()
                    appendLine(androidConfigBlock(namespace = "appfunctions.testapp"))
                    if (generateMetadataFromSchema || generateV1Xml) {
                        appendLine()
                        appendLine("ksp {")
                        if (generateMetadataFromSchema) {
                            appendLine(
                                "    arg(\"appfunctions:generateMetadataFromSchema\", \"true\")"
                            )
                        }
                        if (generateV1Xml) {
                            appendLine("    arg(\"appfunctions:generateV1Xml\", \"true\")")
                        }
                        appendLine("}")
                    }
                    appendLine()
                    appendLine("dependencies {")
                    if (includeSchemaModule) {
                        appendLine("    implementation project(':schema')")
                    }
                    appendLine(
                        "    implementation \"androidx.appfunctions:appfunctions:$appFunctionsVersion\""
                    )
                    appendLine("    implementation libs.kotlinCoroutinesAndroid")
                    appendLine(
                        "    ksp \"androidx.appfunctions:appfunctions-compiler:$appFunctionsVersion\""
                    )
                    appendLine(
                        "    kspTest \"androidx.appfunctions:appfunctions-compiler:$appFunctionsVersion\""
                    )
                    appendLine("}")
                }
            )

        // Append with a leading newline so we don't overwrite or join onto ProjectSetupRule's
        // defaults. ksp.incremental.intermodule defaults to true.
        projectSetup.gradlePropertiesFile.appendText("\nksp.incremental=true\n")
    }

    private fun androidConfigBlock(namespace: String): String =
        """
        android {
            namespace = "$namespace"
            buildToolsVersion = "${projectSetup.props.buildToolsVersion}"
            compileSdk { version = release(37) { minorApiLevel = 2 } }
            defaultConfig {
                minSdk = 33
            }
            compileOptions {
                sourceCompatibility = JavaVersion.VERSION_11
                targetCompatibility = JavaVersion.VERSION_11
            }
        }
        """
            .trimIndent()

    private fun writeManifest(module: String) {
        val manifest = File(projectSetup.rootDir, "$module/src/main/AndroidManifest.xml")
        manifest.parentFile.mkdirs()
        manifest.writeText("<manifest />\n")
    }

    private fun writeKotlinFile(module: String, relativePath: String, content: String): File {
        val file = File(projectSetup.rootDir, "$module/$relativePath")
        file.parentFile.mkdirs()
        file.writeText(content)
        return file
    }

    private fun runGradle(vararg args: String): BuildResult = createGradleRunner(*args).build()

    private fun runGradleAndFail(vararg args: String): BuildResult =
        createGradleRunner(*args).buildAndFail()

    private fun createGradleRunner(vararg args: String): GradleRunner =
        GradleRunner.create()
            .withProjectDir(projectSetup.rootDir)
            // workaround for b/231154556
            .withArguments("-Dorg.gradle.jvmargs=-Xmx1g -XX:MaxMetaspaceSize=512m", *args)

    private fun findGeneratedKotlinFiles(
        module: String,
        sourceSet: String = "debug",
        predicate: (File) -> Boolean,
    ): List<File> {
        val dir = File(projectSetup.rootDir, "$module/build/generated/ksp/$sourceSet/kotlin")
        if (!dir.exists()) return emptyList()
        return dir.walkTopDown().filter { it.isFile && predicate(it) }.toList()
    }

    private fun findGeneratedResourceFiles(
        module: String,
        sourceSet: String = "debug",
        predicate: (File) -> Boolean,
    ): List<File> {
        val dir = File(projectSetup.rootDir, "$module/build/generated/ksp/$sourceSet/resources")
        if (!dir.exists()) return emptyList()
        return dir.walkTopDown().filter { it.isFile && predicate(it) }.toList()
    }

    companion object {
        private const val SCHEMA_KSP_TASK = ":schema:kspDebugKotlin"
        private const val APP_KSP_TASK = ":app:kspDebugKotlin"
        private const val APP_COMPILE_TASK = ":app:compileDebugKotlin"
        private const val APP_KSP_UNIT_TEST_TASK = ":app:kspDebugUnitTestKotlin"
        private const val APP_COMPILE_UNIT_TEST_TASK = ":app:compileDebugUnitTestKotlin"
    }
}
