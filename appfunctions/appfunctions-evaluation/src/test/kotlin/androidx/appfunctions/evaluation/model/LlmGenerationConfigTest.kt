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

package androidx.appfunctions.evaluation.model

import androidx.appfunctions.AppFunctionName
import androidx.appfunctions.metadata.AppFunctionComponentsMetadata
import androidx.appfunctions.metadata.AppFunctionMetadata
import androidx.appfunctions.metadata.AppFunctionPackageMetadata
import androidx.appfunctions.metadata.AppFunctionResponseMetadata
import androidx.appfunctions.metadata.AppFunctionUnitTypeMetadata
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class LlmGenerationConfigTest {

    private val createNote = appFunction("createNote")
    private val deleteNote = appFunction("deleteNote")

    @Test
    fun constructor_givenValues_areExposedAsProperties() {
        val config =
            LlmGenerationConfig(
                availableAppFunctions = listOf(createNote, deleteNote),
                systemInstruction = "Be brief.",
            )

        assertThat(config.availableAppFunctions).containsExactly(createNote, deleteNote).inOrder()
        assertThat(config.systemInstruction).isEqualTo("Be brief.")
    }

    @Test
    fun constructor_withoutArguments_hasNoAppFunctionAndNoSystemInstruction() {
        val config = LlmGenerationConfig()

        assertThat(config.availableAppFunctions).isEmpty()
        assertThat(config.systemInstruction).isNull()
    }

    @Test
    fun equals_sameValues_isEqualWithSameHashCode() {
        val config = LlmGenerationConfig(listOf(createNote), systemInstruction = "Be brief.")
        val same = LlmGenerationConfig(listOf(appFunction("createNote")), "Be brief.")

        assertThat(config).isEqualTo(same)
        assertThat(config.hashCode()).isEqualTo(same.hashCode())
    }

    @Test
    fun equals_differentAppFunctions_isNotEqual() {
        val config = LlmGenerationConfig(listOf(createNote), systemInstruction = "Be brief.")
        val other = LlmGenerationConfig(listOf(deleteNote), systemInstruction = "Be brief.")

        assertThat(config).isNotEqualTo(other)
    }

    @Test
    fun equals_differentSystemInstruction_isNotEqual() {
        val config = LlmGenerationConfig(listOf(createNote), systemInstruction = "Be brief.")
        val other = LlmGenerationConfig(listOf(createNote), systemInstruction = null)

        assertThat(config).isNotEqualTo(other)
    }

    @Test
    fun toString_withoutArguments_showsTheDefaults() {
        val config = LlmGenerationConfig()

        assertThat(config.toString())
            .isEqualTo("LlmGenerationConfig(availableAppFunctions=[], systemInstruction=null)")
    }

    @Test
    fun toString_allValues_listsEveryProperty() {
        val config = LlmGenerationConfig(listOf(createNote), systemInstruction = "Be brief.")

        assertThat(config.toString())
            .isEqualTo(
                "LlmGenerationConfig(availableAppFunctions=[$createNote], " +
                    "systemInstruction=Be brief.)"
            )
    }

    /** Metadata of the AppFunction [id], which takes no parameter and returns nothing. */
    private fun appFunction(id: String): AppFunctionMetadata =
        AppFunctionMetadata(
            name = AppFunctionName(packageName = "com.example.notes", functionIdentifier = id),
            schema = null,
            parameters = emptyList(),
            response = AppFunctionResponseMetadata(valueType = AppFunctionUnitTypeMetadata()),
            packageMetadata =
                AppFunctionPackageMetadata(
                    packageName = "com.example.notes",
                    components = AppFunctionComponentsMetadata(emptyMap()),
                ),
            description = "",
        )
}
