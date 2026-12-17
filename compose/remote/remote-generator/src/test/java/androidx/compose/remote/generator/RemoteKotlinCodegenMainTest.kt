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

package androidx.compose.remote.generator

import androidx.kruth.assertThat
import java.nio.file.Files
import java.nio.file.Path
import org.junit.Assert.assertThrows
import org.junit.Test

class RemoteKotlinCodegenMainTest {

    private fun withTempOutputDir(prefix: String, block: (Path) -> Unit) {
        val outputDir = Files.createTempDirectory(prefix)
        try {
            block(outputDir)
        } finally {
            outputDir.toFile().deleteRecursively()
        }
    }

    @Test
    fun validatorTablesTarget_generatesAllThreeTableFilesWithExpectedPackages() {
        withTempOutputDir("remote-kotlin-codegen-validator-tables") { outputDir ->
            RemoteKotlinCodegenMain.main(
                arrayOf("--target=validator-tables", "--output-dir=$outputDir")
            )

            val internalDir =
                outputDir.resolve("androidx/compose/remote/transform/validation/internal")
            val wireDir = internalDir.resolve("validator/wire")

            val opCodesFile = internalDir.resolve("GeneratedOpCodes.kt")
            val headerTagsFile = wireDir.resolve("GeneratedHeaderTags.kt")
            val operationTableFile = wireDir.resolve("GeneratedOperationTable.kt")

            assertThat(Files.isRegularFile(opCodesFile)).isTrue()
            assertThat(Files.isRegularFile(headerTagsFile)).isTrue()
            assertThat(Files.isRegularFile(operationTableFile)).isTrue()

            val opCodesText = Files.readString(opCodesFile)
            assertThat(opCodesText)
                .contains("package androidx.compose.remote.transform.validation.internal")
            assertThat(opCodesText).contains("internal object OpCodes")

            val headerTagsText = Files.readString(headerTagsFile)
            assertThat(headerTagsText)
                .contains(
                    "package androidx.compose.remote.transform.validation.internal.validator.wire"
                )
            assertThat(headerTagsText).contains("internal object HeaderWire")

            val operationTableText = Files.readString(operationTableFile)
            assertThat(operationTableText)
                .contains(
                    "package androidx.compose.remote.transform.validation.internal.validator.wire"
                )
            assertThat(operationTableText)
                .contains("internal val GENERATED_OPERATIONS: List<OperationSpec>")
        }
    }

    @Test
    fun validatorTablesTarget_doesNotCreateDocumentDirectory() {
        withTempOutputDir("remote-kotlin-codegen-no-doc-dir") { outputDir ->
            RemoteKotlinCodegenMain.main(
                arrayOf("--target=validator-tables", "--output-dir=$outputDir")
            )
            assertThat(Files.exists(outputDir.resolve("androidx/compose/remote/document")))
                .isFalse()
        }
    }

    @Test
    fun invalidTargetThrowsIllegalArgumentException() {
        withTempOutputDir("remote-kotlin-codegen-invalid-target") { outputDir ->
            val error =
                assertThrows(IllegalArgumentException::class.java) {
                    RemoteKotlinCodegenMain.main(
                        arrayOf("--target=unknown", "--output-dir=$outputDir")
                    )
                }
            assertThat(error.message).contains("Unsupported --target=unknown")
            assertThat(error.message).contains("validator-tables")
        }
    }

    @Test
    fun missingTargetThrowsIllegalArgumentException() {
        withTempOutputDir("remote-kotlin-codegen-missing-target") { outputDir ->
            val error =
                assertThrows(IllegalArgumentException::class.java) {
                    RemoteKotlinCodegenMain.main(arrayOf("--output-dir=$outputDir"))
                }
            assertThat(error.message).contains("Missing --target=")
            assertThat(error.message).contains("validator-tables")
        }
    }
}
