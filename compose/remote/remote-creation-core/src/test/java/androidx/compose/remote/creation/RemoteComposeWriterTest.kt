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

package androidx.compose.remote.creation

import androidx.compose.remote.core.CoreDocument
import androidx.compose.remote.core.RcPlatformServices
import androidx.compose.remote.core.RcProfiles
import androidx.compose.remote.core.RemoteComposeBuffer
import androidx.compose.remote.core.SystemInfo
import androidx.compose.remote.core.operations.Header
import androidx.compose.remote.core.operations.PathData
import androidx.compose.remote.core.operations.TextData
import androidx.compose.remote.core.operations.layout.RootLayoutComponent
import androidx.compose.remote.core.operations.layout.managers.BoxLayout
import androidx.compose.remote.core.operations.layout.managers.LayoutManager
import androidx.compose.remote.core.operations.layout.modifiers.EventHandlerModifierOperation
import androidx.compose.remote.core.operations.layout.modifiers.ValueFloatChangeActionOperation
import androidx.compose.remote.core.operations.utilities.IntMap
import androidx.compose.remote.creation.actions.Action
import androidx.compose.remote.creation.modifiers.RecordingModifier
import androidx.compose.remote.creation.profile.Profile
import com.google.common.truth.Correspondence
import com.google.common.truth.Truth.assertThat
import java.io.ByteArrayInputStream
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4

@RunWith(JUnit4::class)
class RemoteComposeWriterTest {
    private val rcPlatform = RcPlatformServices.None
    private val creationDisplayInfo = CreationDisplayInfo(450, 450, (2f * 160).toInt())

    @Test
    fun createTextFromFloat_deduplicates_calls() {
        val writer = createProfile().create(creationDisplayInfo, "test")
        val initialBufferSize = writer.bufferSize()
        val id1 = writer.createTextFromFloat(1.0f, 2, 2, 0)
        val sizeAfterFirstCall = writer.bufferSize()

        // Second call with same arguments, this should not write anything to the buffer.
        val id2 = writer.createTextFromFloat(1.0f, 2, 2, 0)
        val sizeAfterSecondCall = writer.bufferSize()

        assertThat(id1).isEqualTo(id2)
        assertThat(sizeAfterFirstCall).isEqualTo(sizeAfterSecondCall)
    }

    @Test
    fun addPathData_floatArray_writesExpectedOperationsWithoutCachingInState() {
        val writer = createProfile().create(creationDisplayInfo, "test")
        val pathDataDefault =
            floatArrayOf(
                PathData.MOVE_NAN,
                0f,
                0f,
                PathData.LINE_NAN,
                5f,
                15f,
                PathData.CLOSE_NAN,
            )
        val pathData0 =
            floatArrayOf(
                PathData.MOVE_NAN,
                10f,
                20f,
                PathData.LINE_NAN,
                30f,
                40f,
                PathData.CLOSE_NAN,
            )
        val pathData1 =
            floatArrayOf(
                PathData.MOVE_NAN,
                50f,
                60f,
                PathData.LINE_NAN,
                70f,
                80f,
                PathData.CLOSE_NAN,
            )

        // RcPlatformServices.None throws UnsupportedOperationException if pathToFloatArray
        // is called. This verifies that addPathData(float[]) and addPathData(float[], int)
        // directly process the float[] without attempting platform conversion or retaining
        // the float[] in RemoteComposeState.
        val idDefault = writer.addPathData(pathDataDefault)
        val id0 = writer.addPathData(pathData0, 0)
        val id1 = writer.addPathData(pathData1, 1)

        assertThat(setOf(idDefault, id0, id1)).hasSize(3)
        assertThat(writer.mState.dataGetId(pathDataDefault)).isEqualTo(-1)
        assertThat(writer.mState.getFromId(idDefault)).isNull()
        assertThat(writer.mState.dataGetId(pathData0)).isEqualTo(-1)
        assertThat(writer.mState.getFromId(id0)).isNull()
        assertThat(writer.mState.dataGetId(pathData1)).isEqualTo(-1)
        assertThat(writer.mState.getFromId(id1)).isNull()

        val doc = parseDocument(writer)
        val pathOps = doc.operations.filterIsInstance<PathData>()
        assertThat(pathOps).hasSize(3)

        val opDefault = pathOps.first { it.id == idDefault }
        val op0 = pathOps.first { it.id == id0 }
        val op1 = pathOps.first { it.id == id1 }

        val windingField =
            PathData::class.java.getDeclaredField("mWinding").apply { isAccessible = true }
        assertThat(windingField.getInt(opDefault)).isEqualTo(0)
        assertThat(windingField.getInt(op0)).isEqualTo(0)
        assertThat(windingField.getInt(op1)).isEqualTo(1)

        assertThat(opDefault.floatPath).isEqualTo(pathDataDefault)
        assertThat(op0.floatPath).isEqualTo(pathData0)
        assertThat(op1.floatPath).isEqualTo(pathData1)
    }

    @Test
    fun testConstructorWithTagsSetsFields() {
        val profile = createProfile()
        val writer = profile.create(creationDisplayInfo, "test")

        assertThat(writer.mPlatform).isEqualTo(profile.platform)
        assertThat(writer.mApiLevel).isEqualTo(profile.apiLevel)
    }

    @Test
    fun testConstructorWithoutTagsSetsFields() {
        val profile = createProfile()
        val writer = RemoteComposeWriter(creationDisplayInfo, null, profile)

        assertThat(writer.mPlatform).isEqualTo(profile.platform)
        assertThat(writer.mApiLevel).isEqualTo(profile.apiLevel)
    }

    private fun parseDocument(
        writer: RemoteComposeWriter,
        profileMask: Int = CoreDocument.PROFILE,
    ): CoreDocument {
        val bytes = writer.encodeToByteArray()
        val readBuffer = RemoteComposeBuffer()
        readBuffer.buffer.setSystemInfo(SystemInfo(writer.apiLevel, profileMask))
        readBuffer.buffer.reset(bytes.size)
        for (b in bytes) {
            readBuffer.buffer.writeByte(b.toInt())
        }
        readBuffer.buffer.setIndex(0)
        val document = CoreDocument()
        document.initFromBuffer(readBuffer)
        return document
    }

    private fun getHeaderProperties(doc: CoreDocument): IntMap<Any>? {
        val headerField = CoreDocument::class.java.getDeclaredField("mHeader")
        headerField.isAccessible = true
        val header = headerField.get(doc) as Header? ?: return null

        val propertiesField = Header::class.java.getDeclaredField("mProperties")
        propertiesField.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        return propertiesField.get(header) as IntMap<Any>?
    }

    private fun createProfile(
        apiLevel: Int = CoreDocument.DOCUMENT_API_LEVEL,
        profileMask: Int = RcProfiles.PROFILE_ANDROIDX,
    ): Profile =
        Profile(apiLevel, profileMask, rcPlatform) { creationDisplayInfo, profile, _ ->
            RemoteComposeWriter(
                profile,
                RemoteComposeBuffer(),
                RemoteComposeWriter.hTag(Header.DOC_WIDTH, creationDisplayInfo.width),
                RemoteComposeWriter.hTag(Header.DOC_HEIGHT, creationDisplayInfo.height),
                RemoteComposeWriter.hTag(Header.DOC_PROFILES, profileMask),
            )
        }

    @Test
    fun testDensityBehavior_v8_supportsAnyBehavior() {
        val p = createProfile(8)

        // Legacy
        val infoLegacy = CreationDisplayInfo(100, 100, 160, CoreDocument.DENSITY_BEHAVIOR_LEGACY)
        val wLegacy = RemoteComposeWriter(infoLegacy, null, p)
        val docLegacy = parseDocument(wLegacy)
        assertThat(docLegacy.densityBehavior).isEqualTo(CoreDocument.DENSITY_BEHAVIOR_LEGACY)
        val propsLegacy = getHeaderProperties(docLegacy)
        assertThat(propsLegacy).isNotNull()
        assertThat(propsLegacy!!.get(Header.DOC_DENSITY_BEHAVIOR.toInt()))
            .isEqualTo(CoreDocument.DENSITY_BEHAVIOR_LEGACY)

        // Dp
        val infoDp = CreationDisplayInfo(100, 100, 160, CoreDocument.DENSITY_BEHAVIOR_DP)
        val wDp = RemoteComposeWriter(infoDp, null, p)
        val docDp = parseDocument(wDp)
        assertThat(docDp.densityBehavior).isEqualTo(CoreDocument.DENSITY_BEHAVIOR_DP)
        val propsDp = getHeaderProperties(docDp)
        assertThat(propsDp).isNotNull()
        assertThat(propsDp!!.get(Header.DOC_DENSITY_BEHAVIOR.toInt()))
            .isEqualTo(CoreDocument.DENSITY_BEHAVIOR_DP)

        // Pixels
        val infoPx = CreationDisplayInfo(100, 100, 160, CoreDocument.DENSITY_BEHAVIOR_PIXELS)
        val wPx = RemoteComposeWriter(infoPx, null, p)
        val docPx = parseDocument(wPx)
        assertThat(docPx.densityBehavior).isEqualTo(CoreDocument.DENSITY_BEHAVIOR_PIXELS)
        val propsPx = getHeaderProperties(docPx)
        assertThat(propsPx).isNotNull()
        assertThat(propsPx!!.get(Header.DOC_DENSITY_BEHAVIOR.toInt()))
            .isEqualTo(CoreDocument.DENSITY_BEHAVIOR_PIXELS)
    }

    @Test
    fun testDensityBehavior_v7_legacySucceedsAndNotWritten() {
        val p = createProfile(7)
        val info = CreationDisplayInfo(100, 100, 160, CoreDocument.DENSITY_BEHAVIOR_LEGACY)
        val w = RemoteComposeWriter(info, null, p)
        val doc = parseDocument(w)

        // Should default to legacy on player side
        assertThat(doc.densityBehavior).isEqualTo(CoreDocument.DENSITY_BEHAVIOR_LEGACY)

        // But the tag should NOT be in the header properties
        val props = getHeaderProperties(doc)
        if (props != null) {
            assertThat(props.get(Header.DOC_DENSITY_BEHAVIOR.toInt())).isNull()
        }
    }

    @Test(expected = IllegalArgumentException::class)
    fun testDensityBehavior_v7_dpFails() {
        val p = createProfile(7)
        val info = CreationDisplayInfo(100, 100, 160, CoreDocument.DENSITY_BEHAVIOR_DP)
        RemoteComposeWriter(info, null, p)
    }

    @Test(expected = IllegalArgumentException::class)
    fun testDensityBehavior_v7_pixelsFails() {
        val p = createProfile(7)
        val info = CreationDisplayInfo(100, 100, 160, CoreDocument.DENSITY_BEHAVIOR_PIXELS)
        RemoteComposeWriter(info, null, p)
    }

    @Test
    fun testDensityBehavior_v6_legacySucceedsAndNotWritten() {
        val p = createProfile(6)
        val info = CreationDisplayInfo(100, 100, 160, CoreDocument.DENSITY_BEHAVIOR_LEGACY)
        val w = RemoteComposeWriter(info, null, p)
        val doc = parseDocument(w)

        // Should default to legacy on player side
        assertThat(doc.densityBehavior).isEqualTo(CoreDocument.DENSITY_BEHAVIOR_LEGACY)

        // V6 doesn't write map at all, so properties should be null (or at least no density
        // behavior)
        val props = getHeaderProperties(doc)
        if (props != null) {
            assertThat(props.get(Header.DOC_DENSITY_BEHAVIOR.toInt())).isNull()
        }
    }

    @Test(expected = IllegalArgumentException::class)
    fun testDensityBehavior_v6_dpFails() {
        val p = createProfile(6)
        val info = CreationDisplayInfo(100, 100, 160, CoreDocument.DENSITY_BEHAVIOR_DP)
        RemoteComposeWriter(info, null, p)
    }

    @Test
    fun testConstructorWithProfileSerializesDocProfiles() {
        // Create a profile with a non-baseline operations profile (PROFILE_ANDROIDX)
        val testProfile =
            Profile(CoreDocument.DOCUMENT_API_LEVEL, RcProfiles.PROFILE_ANDROIDX, rcPlatform) {
                _,
                profile,
                _ ->
                RemoteComposeWriter(profile)
            }

        // Construct the writer using the constructor under test, without passing DOC_PROFILES
        val testWriter =
            RemoteComposeWriter(
                testProfile,
                RemoteComposeWriter.hTag(Header.DOC_WIDTH, 400),
                RemoteComposeWriter.hTag(Header.DOC_HEIGHT, 400),
            )

        // Encode to byte array
        val bytes = testWriter.encodeToByteArray()

        // Decode (round-trip) into a CoreDocument
        val inputStream = java.io.ByteArrayInputStream(bytes)
        val decodedBuffer = RemoteComposeBuffer.fromInputStream(inputStream)
        val decodedDoc = CoreDocument()
        decodedDoc.initFromBuffer(decodedBuffer)

        // Assert that the profile is correctly restored (not defaulted to 0)
        assertThat(decodedDoc.profileMask).isEqualTo(RcProfiles.PROFILE_ANDROIDX)
    }

    @Test
    fun onEvent_modifierSerializesEventHandlerModifierAndNestedActionChildren() {
        // Arrange.
        val expWriter =
            createProfile(
                    profileMask = RcProfiles.PROFILE_ANDROIDX or RcProfiles.PROFILE_EXPERIMENTAL
                )
                .create(creationDisplayInfo, "test")
        val action1 = Action { w -> w.addValueFloatChangeActionOperation(5001, 15.5f) }
        val action2 = Action { w -> w.addValueFloatChangeActionOperation(5002, 20.0f) }
        val stringValueMatcher =
            Correspondence.from<ValueFloatChangeActionOperation, ValueFloatChangeActionOperation>(
                { actual, expected -> actual.toString() == expected.toString() },
                "matches serialization of",
            )
        val dataIds = intArrayOf(7001, 7002)
        val condition = floatArrayOf(1f)
        expWriter.root {
            expWriter.startBox(
                RecordingModifier().onEvent(10, 20, 30, dataIds, condition, action1, action2)
            )
            expWriter.endBox()
        }

        // Act.
        val doc =
            parseDocument(
                expWriter,
                profileMask = RcProfiles.PROFILE_ANDROIDX or RcProfiles.PROFILE_EXPERIMENTAL,
            )
        val root = doc.operations.filterIsInstance<RootLayoutComponent>().single()
        val box = root.list.filterIsInstance<BoxLayout>().single()
        val eventHandler =
            box.componentModifiers.modifiersList
                .filterIsInstance<EventHandlerModifierOperation>()
                .single()

        // Assert - The modifier is attached to the box and nests the written child actions.
        assertThat(box.list.filterIsInstance<EventHandlerModifierOperation>()).isEmpty()
        assertThat(eventHandler.toString())
            .isEqualTo("EventHandlerModifier(type=10, filter=20, flags=30)")
        assertThat(eventHandler.list)
            .comparingElementsUsing(stringValueMatcher)
            .containsExactly(
                ValueFloatChangeActionOperation(5001, 15.5f),
                ValueFloatChangeActionOperation(5002, 20.0f),
            )
            .inOrder()
    }

    @Test
    fun encodeToByteArray_withCompressTag_compressesEverythingAfterHeader() {
        val writer = createCompressingWriter(createProfile())
        repeat(50) { writer.addText("text $it") }

        val bytes = writer.encodeToByteArray()
        val raw = writer.buffer().copyOf(writer.bufferSize())

        // The writer's own buffer stays uncompressed, without the flag...
        assertThat(Header.readDirect(ByteArrayInputStream(raw)).get(Header.COMPRESS)).isNull()
        // ...which encodeToByteArray() adds when compressing.
        assertThat(
                Header.readDirect(ByteArrayInputStream(bytes)).getInt(Header.COMPRESS.toInt(), 0)
            )
            .isEqualTo(Header.COMPRESSION_DEFLATE)
        assertThat(bytes.size).isLessThan(raw.size)
        assertThat(Header.decompressDocument(bytes, bytes.size)).isEqualTo(raw)
        assertThat(parseDocument(writer).operations.filterIsInstance<TextData>()).hasSize(50)
    }

    @Test(expected = IllegalArgumentException::class)
    fun compressTag_v7_fails() {
        createCompressingWriter(createProfile(7))
    }

    @Test(expected = IllegalArgumentException::class)
    fun compressTag_unsupportedValue_fails() {
        RemoteComposeWriter(
            createProfile(),
            RemoteComposeBuffer(),
            RemoteComposeWriter.hTag(Header.COMPRESS, 2),
        )
    }

    @Test
    fun reset_dropsCompression() {
        val writer = createCompressingWriter(createProfile())

        // reset() writes a legacy header, which has no properties to carry the flag.
        writer.reset()

        assertThat(writer.encodeToByteArray())
            .isEqualTo(writer.buffer().copyOf(writer.bufferSize()))
    }

    @Test
    fun compressTag_nonIntegerValue_fails() {
        val e =
            assertThrows(IllegalArgumentException::class.java) {
                RemoteComposeWriter(
                    createProfile(),
                    RemoteComposeBuffer(),
                    RemoteComposeWriter.hTag(Header.COMPRESS, "deflate"),
                )
            }
        assertThat(e).hasMessageThat().contains("Unsupported compression")
    }

    @Test
    fun platformWriter_withCompressTag_compresses() {
        val writer =
            RemoteComposeWriter(
                rcPlatform,
                CoreDocument.DOCUMENT_API_LEVEL,
                RemoteComposeWriter.hTag(Header.DOC_WIDTH, 100),
                RemoteComposeWriter.hTag(Header.DOC_HEIGHT, 100),
                RemoteComposeWriter.hTag(Header.COMPRESS, Header.COMPRESSION_DEFLATE),
            )
        repeat(20) { writer.addText("text $it") }

        val bytes = writer.encodeToByteArray()

        assertThat(writer.compression).isEqualTo(Header.COMPRESSION_DEFLATE)
        assertThat(Header.readDirect(ByteArrayInputStream(bytes)).get(Header.COMPRESS))
            .isEqualTo(Header.COMPRESSION_DEFLATE)
        assertThat(parseDocument(writer).operations.filterIsInstance<TextData>()).hasSize(20)
    }

    @Test
    fun encodeToByteArray_compressing_leavesWriterUsable() {
        val writer = createCompressingWriter(createProfile())
        writer.addText("first")
        writer.encodeToByteArray()

        // Compressing works on a copy, so the document can keep growing after being encoded.
        writer.addText("second")
        val bytes = writer.encodeToByteArray()

        assertThat(Header.decompressDocument(bytes, bytes.size))
            .isEqualTo(writer.buffer().copyOf(writer.bufferSize()))
        assertThat(parseDocument(writer).operations.filterIsInstance<TextData>().map { it.mText })
            .containsExactly("first", "second")
            .inOrder()
    }

    @Test
    fun docScrollTag_isWrittenToHeader() {
        val both = Header.SCROLL_HORIZONTAL or Header.SCROLL_VERTICAL
        val writers =
            listOf(
                RemoteComposeWriter(
                    createProfile(),
                    RemoteComposeWriter.hTag(Header.DOC_SCROLL, both),
                ),
                // API level 7 introduced header properties.
                RemoteComposeWriter(
                    rcPlatform,
                    7,
                    RemoteComposeWriter.hTag(Header.DOC_SCROLL, both),
                ),
            )

        for (writer in writers) {
            val header = Header.readDirect(ByteArrayInputStream(writer.encodeToByteArray()))
            assertThat(header.get(Header.DOC_SCROLL)).isEqualTo(both)
            val document = parseDocument(writer)
            assertThat(document.hasHorizontalScroll()).isTrue()
            assertThat(document.hasVerticalScroll()).isTrue()
        }
    }

    @Test
    fun docScrollTag_unsupportedValue_fails() {
        for (value in listOf<Any>(4, -1, Header.SCROLL_VERTICAL or 8, "vertical")) {
            val e =
                assertThrows(IllegalArgumentException::class.java) {
                    RemoteComposeWriter(
                        createProfile(),
                        RemoteComposeWriter.hTag(Header.DOC_SCROLL, value),
                    )
                }
            assertThat(e).hasMessageThat().contains("Unsupported scroll directions")
        }
    }

    @Test
    fun docScrollTag_v6_fails() {
        // API level 6 headers have no properties, so they would silently drop the tag.
        val e =
            assertThrows(IllegalArgumentException::class.java) {
                RemoteComposeWriter(
                    rcPlatform,
                    6,
                    RemoteComposeWriter.hTag(Header.DOC_SCROLL, Header.SCROLL_VERTICAL),
                )
            }
        assertThat(e).hasMessageThat().contains("API level 7")
    }

    @Test
    fun measureVersionTag_omittedByDefault_andRespectsExplicitOverride() {
        val defaultApi8 = RemoteComposeWriter(createProfile(CoreDocument.DOCUMENT_API_LEVEL))
        val defaultHeader = Header.readDirect(ByteArrayInputStream(defaultApi8.encodeToByteArray()))
        assertThat(defaultHeader.get(Header.FEATURE_MEASURE_VERSION)).isNull()
        assertThat(parseDocument(defaultApi8).measureVersion)
            .isEqualTo(LayoutManager.COMPOSITIONAL_MEASURE)

        val explicitLegacy =
            RemoteComposeWriter(
                createProfile(CoreDocument.DOCUMENT_API_LEVEL),
                RemoteComposeWriter.hTag(
                    Header.FEATURE_MEASURE_VERSION,
                    LayoutManager.ENFORCE_CONSTRAINTS,
                ),
            )
        val explicitHeader =
            Header.readDirect(ByteArrayInputStream(explicitLegacy.encodeToByteArray()))
        assertThat(explicitHeader.get(Header.FEATURE_MEASURE_VERSION))
            .isEqualTo(LayoutManager.ENFORCE_CONSTRAINTS)
        assertThat(parseDocument(explicitLegacy).measureVersion)
            .isEqualTo(LayoutManager.ENFORCE_CONSTRAINTS)

        val api7 = RemoteComposeWriter(createProfile(7))
        val api7Header = Header.readDirect(ByteArrayInputStream(api7.encodeToByteArray()))
        assertThat(api7Header.get(Header.FEATURE_MEASURE_VERSION)).isNull()
        assertThat(parseDocument(api7).measureVersion)
            .isEqualTo(LayoutManager.COMPOSITIONAL_MEASURE)

        val api7Legacy =
            RemoteComposeWriter(
                createProfile(7),
                RemoteComposeWriter.hTag(
                    Header.FEATURE_MEASURE_VERSION,
                    LayoutManager.ENFORCE_CONSTRAINTS,
                ),
            )
        val api7LegacyHeader =
            Header.readDirect(ByteArrayInputStream(api7Legacy.encodeToByteArray()))
        assertThat(api7LegacyHeader.get(Header.FEATURE_MEASURE_VERSION))
            .isEqualTo(LayoutManager.ENFORCE_CONSTRAINTS)
        assertThat(parseDocument(api7Legacy).measureVersion)
            .isEqualTo(LayoutManager.ENFORCE_CONSTRAINTS)
    }

    private fun createCompressingWriter(profile: Profile): RemoteComposeWriter =
        RemoteComposeWriter(
            profile,
            RemoteComposeBuffer(),
            RemoteComposeWriter.hTag(Header.DOC_WIDTH, 100),
            RemoteComposeWriter.hTag(Header.DOC_HEIGHT, 100),
            RemoteComposeWriter.hTag(Header.DOC_PROFILES, profile.operationsProfiles),
            RemoteComposeWriter.hTag(Header.COMPRESS, Header.COMPRESSION_DEFLATE),
        )
}
