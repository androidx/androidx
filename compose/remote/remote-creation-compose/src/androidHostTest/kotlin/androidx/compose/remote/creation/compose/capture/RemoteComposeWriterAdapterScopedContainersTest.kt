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

package androidx.compose.remote.creation.compose.capture

import androidx.compose.remote.core.CoreDocument
import androidx.compose.remote.core.RcProfiles
import androidx.compose.remote.core.RemoteComposeBuffer
import androidx.compose.remote.core.SystemInfo
import androidx.compose.remote.core.operations.layout.RootLayoutComponent
import androidx.compose.remote.core.operations.layout.managers.BoxLayout
import androidx.compose.remote.core.operations.layout.managers.CanvasLayout
import androidx.compose.remote.core.operations.layout.managers.CollapsibleColumnLayout
import androidx.compose.remote.core.operations.layout.managers.CollapsibleRowLayout
import androidx.compose.remote.core.operations.layout.managers.ColumnLayout
import androidx.compose.remote.core.operations.layout.managers.Custom
import androidx.compose.remote.core.operations.layout.managers.FitBoxLayout
import androidx.compose.remote.core.operations.layout.managers.FlowLayout
import androidx.compose.remote.core.operations.layout.managers.RowLayout
import androidx.compose.remote.core.operations.layout.managers.StateLayout
import androidx.compose.remote.core.operations.layout.managers.TextInputLayout
import androidx.compose.remote.creation.RemoteComposeWriterAndroid
import androidx.compose.remote.creation.platform.AndroidxRcPlatformServices
import androidx.compose.remote.creation.profile.Profile
import androidx.compose.remote.document.RemoteDocumentWriter
import androidx.compose.remote.document.mvf
import com.google.common.truth.Truth.assertThat
import kotlin.test.assertFailsWith
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Config.TARGET_SDK])
class RemoteComposeWriterAdapterScopedContainersTest {

    private val experimentalMask = RcProfiles.PROFILE_ANDROIDX or RcProfiles.PROFILE_EXPERIMENTAL

    private fun createWriter(): RemoteDocumentWriter {
        val profile =
            Profile(
                CoreDocument.DOCUMENT_API_LEVEL,
                experimentalMask,
                AndroidxRcPlatformServices(),
            ) { info, prof, callback ->
                RemoteComposeWriterAndroid(info, null, prof, callback)
            }
        return RemoteComposeCaptureState(
                creationDisplayInfo = RemoteCreationDisplayInfo(450, 450, 320, 1f),
                contentDescription = null,
                profile = profile,
            )
            .document
    }

    private fun parseDocument(writer: RemoteDocumentWriter): CoreDocument {
        val bytes = writer.toByteArray()
        val readBuffer = RemoteComposeBuffer()
        readBuffer.buffer.setSystemInfo(
            SystemInfo(CoreDocument.DOCUMENT_API_LEVEL, experimentalMask)
        )
        readBuffer.buffer.reset(bytes.size)
        for (b in bytes) {
            readBuffer.buffer.writeByte(b.toInt())
        }
        readBuffer.buffer.setIndex(0)
        return CoreDocument().apply { initFromBuffer(readBuffer) }
    }

    @Test
    fun root_emitsBalancedRootComponent() {
        val writer = createWriter()
        writer.root()

        val roots = parseDocument(writer).operations.filterIsInstance<RootLayoutComponent>()
        assertThat(roots).hasSize(1)
    }

    @Test
    fun root_closesContainerWhenContentThrows() {
        val writer = createWriter()
        assertFailsWith<IllegalStateException> { writer.root { error("boom") } }

        val roots = parseDocument(writer).operations.filterIsInstance<RootLayoutComponent>()
        assertThat(roots).hasSize(1)
    }

    @Test
    fun box_nestedAndLeaf_emitsBalancedLayoutHierarchy() {
        val writer = createWriter()
        writer.root {
            writer.box(BoxLayout.START, BoxLayout.TOP, componentId = 10) {
                writer.box(BoxLayout.CENTER, BoxLayout.CENTER, componentId = 11)
            }
        }

        val root = parseDocument(writer).operations.filterIsInstance<RootLayoutComponent>().single()
        val outer = root.list.filterIsInstance<BoxLayout>().single()
        assertThat(outer.componentId).isEqualTo(10)
        val inner = outer.list.filterIsInstance<BoxLayout>().single()
        assertThat(inner.componentId).isEqualTo(11)
        assertThat(inner.list.filterIsInstance<BoxLayout>()).isEmpty()
    }

    @Test
    fun layoutContainers_emitBalancedHierarchy() {
        val writer = createWriter()
        val stateVar = writer.addIntConstant(0)
        writer.root {
            writer.row(RowLayout.START, RowLayout.TOP, componentId = 20) {
                writer.column(ColumnLayout.START, ColumnLayout.TOP, componentId = 21) {
                    writer.fitBox(BoxLayout.CENTER, BoxLayout.CENTER, componentId = 22)
                }
                writer.collapsibleRow(RowLayout.START, RowLayout.TOP, componentId = 23)
                writer.collapsibleColumn(ColumnLayout.START, ColumnLayout.TOP, componentId = 24)
                writer.flow(RowLayout.START, ColumnLayout.TOP, componentId = 25)
                writer.stateLayout(indexId = stateVar.id, componentId = 26)
            }
        }

        val root = parseDocument(writer).operations.filterIsInstance<RootLayoutComponent>().single()
        val row = root.list.filter { it::class == RowLayout::class }.single() as RowLayout
        assertThat(row.componentId).isEqualTo(20)
        val column = row.list.filter { it::class == ColumnLayout::class }.single() as ColumnLayout
        assertThat(column.componentId).isEqualTo(21)
        assertThat(column.list.filterIsInstance<FitBoxLayout>().single().componentId).isEqualTo(22)
        assertThat(row.list.filterIsInstance<CollapsibleRowLayout>().single().componentId)
            .isEqualTo(23)
        assertThat(row.list.filterIsInstance<CollapsibleColumnLayout>().single().componentId)
            .isEqualTo(24)
        assertThat(row.list.filterIsInstance<FlowLayout>().single().componentId).isEqualTo(25)
        assertThat(row.list.filterIsInstance<StateLayout>().single().componentId).isEqualTo(26)
    }

    @Test
    fun canvas_passesActiveComponentIdToContent() {
        val writer = createWriter()
        var explicitSeenId = 0
        var generatedSeenId = 0
        writer.root {
            writer.canvas(componentId = 30) { id -> explicitSeenId = id }
            writer.canvas { id -> generatedSeenId = id }
        }

        val root = parseDocument(writer).operations.filterIsInstance<RootLayoutComponent>().single()
        val canvases = root.list.filterIsInstance<CanvasLayout>()
        assertThat(canvases).hasSize(2)
        assertThat(canvases[0].componentId).isEqualTo(30)
        assertThat(canvases[1].componentId).isLessThan(-1)
        assertThat(explicitSeenId).isEqualTo(30)
        assertThat(generatedSeenId).isEqualTo(canvases[1].componentId)
        assertThat(generatedSeenId).isNotEqualTo(explicitSeenId)
    }

    @Test
    fun box_closesContainerWhenContentThrows() {
        val writer = createWriter()
        writer.root {
            assertFailsWith<IllegalStateException> {
                writer.box(BoxLayout.START, BoxLayout.TOP, componentId = 40) { error("boom") }
            }
            writer.box(BoxLayout.START, BoxLayout.TOP, componentId = 41)
        }

        val root = parseDocument(writer).operations.filterIsInstance<RootLayoutComponent>().single()
        val boxes = root.list.filter { it::class == BoxLayout::class }.map { it as BoxLayout }
        assertThat(boxes.map { it.componentId }).containsExactly(40, 41).inOrder()
    }

    @Test
    fun canvas_closesContainerWhenContentThrows() {
        val writer = createWriter()
        writer.root {
            assertFailsWith<IllegalStateException> {
                writer.canvas(componentId = 50) { error("boom") }
            }
            writer.box(BoxLayout.START, BoxLayout.TOP, componentId = 51)
        }

        val root = parseDocument(writer).operations.filterIsInstance<RootLayoutComponent>().single()
        assertThat(root.list.filterIsInstance<CanvasLayout>().single().componentId).isEqualTo(50)
        val box = root.list.filter { it::class == BoxLayout::class }.single() as BoxLayout
        assertThat(box.componentId).isEqualTo(51)
    }

    @Test
    fun modifiersThrowing_closesContainerWithoutOverClosing() {
        val writer = createWriter()
        val stateVar = writer.addIntConstant(0)
        val textId = writer.addText("hello")
        writer.root {
            assertFailsWith<IllegalStateException> {
                writer.box(
                    BoxLayout.START,
                    BoxLayout.TOP,
                    componentId = 60,
                    modifiers = { error("box mod boom") },
                )
            }
            assertFailsWith<IllegalStateException> {
                writer.fitBox(
                    BoxLayout.CENTER,
                    BoxLayout.CENTER,
                    componentId = 61,
                    modifiers = { error("fitBox mod boom") },
                )
            }
            assertFailsWith<IllegalStateException> {
                writer.row(
                    RowLayout.START,
                    RowLayout.TOP,
                    componentId = 62,
                    modifiers = { error("row mod boom") },
                )
            }
            assertFailsWith<IllegalStateException> {
                writer.column(
                    ColumnLayout.START,
                    ColumnLayout.TOP,
                    componentId = 63,
                    modifiers = { error("column mod boom") },
                )
            }
            assertFailsWith<IllegalStateException> {
                writer.collapsibleRow(
                    RowLayout.START,
                    RowLayout.TOP,
                    componentId = 64,
                    modifiers = { error("collapsibleRow mod boom") },
                )
            }
            assertFailsWith<IllegalStateException> {
                writer.collapsibleColumn(
                    ColumnLayout.START,
                    ColumnLayout.TOP,
                    componentId = 65,
                    modifiers = { error("collapsibleColumn mod boom") },
                )
            }
            assertFailsWith<IllegalStateException> {
                writer.flow(
                    RowLayout.START,
                    ColumnLayout.TOP,
                    componentId = 66,
                    modifiers = { error("flow mod boom") },
                )
            }
            assertFailsWith<IllegalStateException> {
                writer.stateLayout(
                    indexId = stateVar.id,
                    componentId = 67,
                    modifiers = { error("state mod boom") },
                )
            }
            assertFailsWith<IllegalStateException> {
                writer.canvas(componentId = 68, modifiers = { error("canvas mod boom") })
            }
            assertFailsWith<IllegalStateException> {
                writer.custom(
                    config = "test_custom",
                    properties = emptyList(),
                    componentId = 69,
                    modifiers = { error("custom mod boom") },
                )
            }
            assertFailsWith<IllegalStateException> {
                writer.textInputLayout(
                    textId = textId,
                    keyboardType = 0,
                    imeAction = 0,
                    inputFlags = 0,
                    maxLength = 0,
                    filter = 0,
                    hintId = null,
                    contentType = 0,
                    componentId = 70,
                    modifiers = { error("textInput mod boom") },
                )
            }
            writer.box(BoxLayout.START, BoxLayout.TOP, componentId = 71)
        }

        val root = parseDocument(writer).operations.filterIsInstance<RootLayoutComponent>().single()
        val trailingBox =
            root.list
                .filter { it::class == BoxLayout::class }
                .map { it as BoxLayout }
                .single { it.componentId == 71 }
        assertThat(trailingBox.componentId).isEqualTo(71)
        assertThat(root.list.filterIsInstance<FitBoxLayout>().single().componentId).isEqualTo(61)
        assertThat(
                (root.list.filter { it::class == RowLayout::class }.single() as RowLayout)
                    .componentId
            )
            .isEqualTo(62)
        assertThat(
                (root.list.filter { it::class == ColumnLayout::class }.single() as ColumnLayout)
                    .componentId
            )
            .isEqualTo(63)
        assertThat(root.list.filterIsInstance<CollapsibleRowLayout>().single().componentId)
            .isEqualTo(64)
        assertThat(root.list.filterIsInstance<CollapsibleColumnLayout>().single().componentId)
            .isEqualTo(65)
        assertThat(root.list.filterIsInstance<FlowLayout>().single().componentId).isEqualTo(66)
        assertThat(root.list.filterIsInstance<StateLayout>().single().componentId).isEqualTo(67)
        assertThat(root.list.filterIsInstance<CanvasLayout>().single().componentId).isEqualTo(68)
        assertThat(root.list.filterIsInstance<Custom>().single().componentId).isEqualTo(69)
        assertThat(root.list.filterIsInstance<TextInputLayout>().single().componentId).isEqualTo(70)
    }

    @Test
    fun global_closesScopeWhenContentThrows() {
        val writer = createWriter()
        assertFailsWith<IllegalStateException> { writer.global { error("boom") } }
        // If endGlobal() was not called in finally, a second global() throws RuntimeException.
        var hoistedId = 0
        writer.global { hoistedId = writer.addIntConstant(7).id }
        assertThat(hoistedId).isGreaterThan(0)
        writer.root { writer.box(BoxLayout.START, BoxLayout.TOP, componentId = 60) }
        val root = parseDocument(writer).operations.filterIsInstance<RootLayoutComponent>().single()
        assertThat(root.list.filterIsInstance<BoxLayout>().single().componentId).isEqualTo(60)
    }

    @Test
    fun canvasOperations_closesBlockWhenContentThrows() {
        val writer = createWriter()
        writer.root {
            writer.box(BoxLayout.START, BoxLayout.TOP, componentId = 70) {
                assertFailsWith<IllegalStateException> { writer.canvasOperations { error("boom") } }
                writer.canvasOperations { writer.drawCircle(10f.mvf, 10f.mvf, 5f.mvf) }
            }
            writer.box(BoxLayout.START, BoxLayout.TOP, componentId = 71)
        }

        val root = parseDocument(writer).operations.filterIsInstance<RootLayoutComponent>().single()
        val boxes = root.list.filter { it::class == BoxLayout::class }.map { it as BoxLayout }
        assertThat(boxes.map { it.componentId }).containsExactly(70, 71).inOrder()
    }

    @Test
    fun loop_closesContainerWhenContentThrows() {
        val writer = createWriter()
        val idx = writer.addFloatConstant(0f)
        writer.root {
            writer.canvas(componentId = 80) {
                assertFailsWith<IllegalStateException> {
                    writer.loop(idx.id, 0f.mvf, 1f.mvf, 3f.mvf) { error("boom") }
                }
                writer.loop(idx.id, 0f.mvf, 1f.mvf, 3f.mvf) {
                    writer.drawCircle(10f.mvf, 10f.mvf, 2f.mvf)
                }
            }
            writer.box(BoxLayout.START, BoxLayout.TOP, componentId = 81)
        }

        val root = parseDocument(writer).operations.filterIsInstance<RootLayoutComponent>().single()
        assertThat(root.list.filterIsInstance<CanvasLayout>().single().componentId).isEqualTo(80)
        val box = root.list.filter { it::class == BoxLayout::class }.single() as BoxLayout
        assertThat(box.componentId).isEqualTo(81)
    }

    @Test
    fun patternBlocks_closeContainersWhenContentThrows() {
        val writer = createWriter()
        val patternId = writer.allocateId()
        val listId = writer.addIdList(intArrayOf(writer.addIntConstant(1).id)).id
        val itemId = writer.allocateId()
        writer.root {
            writer.canvas(componentId = 90) {
                assertFailsWith<IllegalStateException> {
                    writer.definePattern(patternId, intArrayOf()) { error("boom") }
                }
                writer.definePattern(patternId, intArrayOf()) {
                    writer.drawCircle(4f.mvf, 4f.mvf, 2f.mvf)
                }
                assertFailsWith<IllegalStateException> {
                    writer.inflatePattern(patternId, intArrayOf()) { error("boom") }
                }
                writer.inflatePattern(patternId, intArrayOf())
                assertFailsWith<IllegalStateException> {
                    writer.patternForEach(listId, itemId) { error("boom") }
                }
                writer.patternForEach(listId, itemId) {
                    writer.inflatePattern(patternId, intArrayOf())
                }
            }
            writer.box(BoxLayout.START, BoxLayout.TOP, componentId = 91)
        }

        val root = parseDocument(writer).operations.filterIsInstance<RootLayoutComponent>().single()
        assertThat(root.list.filterIsInstance<CanvasLayout>().single().componentId).isEqualTo(90)
        val box = root.list.filter { it::class == BoxLayout::class }.single() as BoxLayout
        assertThat(box.componentId).isEqualTo(91)
    }
}
