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

package androidx.compose.remote.core.operations

import androidx.compose.remote.core.CoreDocument
import androidx.compose.remote.core.Operation
import androidx.compose.remote.core.RemoteComposeBuffer
import androidx.compose.remote.core.operations.layout.ContainerEnd
import androidx.compose.remote.core.operations.layout.LayoutComponentContent
import androidx.compose.remote.core.operations.layout.RootLayoutComponent
import androidx.compose.remote.core.operations.layout.managers.BoxLayout
import androidx.compose.remote.core.operations.layout.managers.ColumnLayout
import androidx.compose.remote.core.operations.layout.managers.RowLayout
import androidx.compose.remote.core.testing.HeadlessRemoteContext
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class NamedVariableTest {

    private data class LoadedVar(val name: String, val id: Int, val type: Int)

    private class RecordingRemoteContext : HeadlessRemoteContext() {
        val loadedVariables = mutableListOf<LoadedVar>()

        override fun loadVariableName(varName: String, varId: Int, varType: Int) {
            loadedVariables.add(LoadedVar(varName, varId, varType))
        }
    }

    private fun inflateDocument(vararg ops: Operation): CoreDocument {
        val doc = CoreDocument()
        val nested = CoreDocument.nestContainers(ArrayList(ops.toList()), false, doc)
        doc.operations.addAll(nested)
        return doc
    }

    @Test
    fun namedVariable_insideLayoutComponentContentWithChild_preservedAndLoaded() {
        val doc =
            inflateDocument(
                RootLayoutComponent(1),
                BoxLayout(null, 2, -1, 0f, 0f, 0f, 0f, BoxLayout.START, BoxLayout.TOP),
                LayoutComponentContent(3),
                FloatConstant(42, 10f),
                NamedVariable(42, NamedVariable.FLOAT_TYPE, "USER:testFloat"),
                ColorConstant(43, 0xFFFF0000.toInt()),
                NamedVariable(43, NamedVariable.COLOR_TYPE, "USER:testColor"),
                TextData(44, "hello"),
                NamedVariable(44, NamedVariable.STRING_TYPE, "USER:testString"),
                // Child component ensures LayoutComponent takes the getComponentsData path
                // rather than the empty-children CanvasContent fallback.
                BoxLayout(null, 4, -1, 0f, 0f, 0f, 0f, BoxLayout.START, BoxLayout.TOP),
                ContainerEnd(),
                ContainerEnd(), // LayoutComponentContent
                ContainerEnd(), // outer BoxLayout
                ContainerEnd(), // RootLayoutComponent
            )

        assertThat(doc.getNamedVariables(NamedVariable.FLOAT_TYPE))
            .asList()
            .containsExactly("USER:testFloat")
        assertThat(doc.getNamedVariables(NamedVariable.COLOR_TYPE))
            .asList()
            .containsExactly("USER:testColor")
        assertThat(doc.getNamedVariables(NamedVariable.STRING_TYPE))
            .asList()
            .containsExactly("USER:testString")

        val context = RecordingRemoteContext()
        doc.initializeContext(context)
        assertThat(context.loadedVariables)
            .containsExactly(
                LoadedVar("USER:testFloat", 42, NamedVariable.FLOAT_TYPE),
                LoadedVar("USER:testColor", 43, NamedVariable.COLOR_TYPE),
                LoadedVar("USER:testString", 44, NamedVariable.STRING_TYPE),
            )
    }

    @Test
    fun namedVariable_directChildOfLayoutComponent_preservedAndLoaded() {
        val doc =
            inflateDocument(
                RootLayoutComponent(1),
                ColumnLayout(null, 2, -1, 0f, 0f, 0f, 0f, ColumnLayout.START, ColumnLayout.TOP, 0f),
                FloatConstant(50, 25f),
                NamedVariable(50, NamedVariable.FLOAT_TYPE, "USER:directFloat"),
                RowLayout(null, 3, -1, 0f, 0f, 0f, 0f, RowLayout.START, RowLayout.TOP, 0f),
                NamedVariable(51, NamedVariable.INT_TYPE, "USER:nestedInt"),
                ContainerEnd(), // RowLayout
                ContainerEnd(), // ColumnLayout
                ContainerEnd(), // RootLayoutComponent
            )

        assertThat(doc.getNamedVariables(NamedVariable.FLOAT_TYPE))
            .asList()
            .containsExactly("USER:directFloat")
        assertThat(doc.getNamedVariables(NamedVariable.INT_TYPE))
            .asList()
            .containsExactly("USER:nestedInt")

        val context = RecordingRemoteContext()
        doc.initializeContext(context)
        assertThat(context.loadedVariables)
            .containsExactly(
                LoadedVar("USER:directFloat", 50, NamedVariable.FLOAT_TYPE),
                LoadedVar("USER:nestedInt", 51, NamedVariable.INT_TYPE),
            )
    }

    @Test
    fun namedVariable_insideCanvasOperationsOfLayoutComponent_preservedAndLoaded() {
        val buffer = RemoteComposeBuffer()
        buffer.header(100, 100, 1f, 0L)
        buffer.addRootStart()
        buffer.addBoxStart(2, -1, BoxLayout.START, BoxLayout.TOP)
        buffer.addCanvasOperationsStart()
        buffer.setNamedVariable(60, "USER:canvasBitmap", NamedVariable.IMAGE_TYPE)
        buffer.addContainerEnd() // CanvasOperations
        buffer.addContainerEnd() // BoxLayout
        buffer.addContainerEnd() // RootLayoutComponent

        val doc = CoreDocument()
        doc.initFromBuffer(buffer)

        assertThat(doc.getNamedVariables(NamedVariable.IMAGE_TYPE))
            .asList()
            .containsExactly("USER:canvasBitmap")

        val context = RecordingRemoteContext()
        doc.initializeContext(context)
        assertThat(context.loadedVariables)
            .containsExactly(LoadedVar("USER:canvasBitmap", 60, NamedVariable.IMAGE_TYPE))
    }
}
