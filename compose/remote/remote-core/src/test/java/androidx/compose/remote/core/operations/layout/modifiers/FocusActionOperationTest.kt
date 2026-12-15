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

package androidx.compose.remote.core.operations.layout.modifiers

import androidx.compose.remote.core.CoreDocument
import androidx.compose.remote.core.Operation
import androidx.compose.remote.core.Operations
import androidx.compose.remote.core.RcPlatformServices
import androidx.compose.remote.core.RcProfiles
import androidx.compose.remote.core.RecordingRemoteComposeBuffer
import androidx.compose.remote.core.RemoteComposeBuffer
import androidx.compose.remote.core.WireBuffer
import androidx.compose.remote.core.focus.FocusManager
import androidx.compose.remote.core.operations.Header
import androidx.compose.remote.core.operations.Theme
import androidx.compose.remote.core.operations.layout.PropertyKeys
import androidx.compose.remote.core.operations.layout.managers.BoxLayout
import androidx.compose.remote.core.operations.layout.managers.ColumnLayout
import androidx.compose.remote.core.operations.layout.managers.RowLayout
import androidx.compose.remote.core.operations.layout.modifiers.FocusActionOperation.FocusDirection
import androidx.compose.remote.core.operations.utilities.StringSerializer
import androidx.compose.remote.core.testing.HeadlessRemoteContext
import androidx.compose.remote.core.testing.SoftwareRasterPaintContext
import androidx.compose.remote.creation.RemoteComposeWriter
import androidx.compose.remote.creation.actions.FocusAction
import androidx.compose.remote.creation.modifiers.RecordingModifier
import androidx.compose.remote.serialization.yaml.YAMLSerializer
import com.google.common.truth.Truth.assertThat
import java.io.ByteArrayInputStream
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertIs

class FocusActionOperationTest {

    @Test
    fun `type constants and direction mapping helpers match wire specification`() {
        assertThat(FocusActionOperation.REQUEST_NEXT).isEqualTo(0.toShort())
        assertThat(FocusActionOperation.REQUEST_PREVIOUS).isEqualTo(1.toShort())
        assertThat(FocusActionOperation.REQUEST_DOWN).isEqualTo(2.toShort())
        assertThat(FocusActionOperation.REQUEST_LEFT).isEqualTo(3.toShort())
        assertThat(FocusActionOperation.REQUEST_RIGHT).isEqualTo(4.toShort())
        assertThat(FocusActionOperation.REQUEST_UP).isEqualTo(5.toShort())
        assertThat(FocusActionOperation.REQUEST_ENTER).isEqualTo(6.toShort())
        assertThat(FocusActionOperation.REQUEST_EXIT).isEqualTo(7.toShort())

        assertThat(FocusActionOperation.MOVE_NEXT).isEqualTo(100.toShort())
        assertThat(FocusActionOperation.MOVE_PREVIOUS).isEqualTo(101.toShort())
        assertThat(FocusActionOperation.MOVE_DOWN).isEqualTo(102.toShort())
        assertThat(FocusActionOperation.MOVE_LEFT).isEqualTo(103.toShort())
        assertThat(FocusActionOperation.MOVE_RIGHT).isEqualTo(104.toShort())
        assertThat(FocusActionOperation.MOVE_UP).isEqualTo(105.toShort())
        assertThat(FocusActionOperation.MOVE_ENTER).isEqualTo(106.toShort())
        assertThat(FocusActionOperation.MOVE_EXIT).isEqualTo(107.toShort())

        assertThat(FocusActionOperation.CLEAR).isEqualTo(200.toShort())
        assertThat(FocusActionOperation.CLEAR_FORCE).isEqualTo(201.toShort())

        for (dir in FocusDirection.NEXT..FocusDirection.EXIT) {
            val reqType = FocusActionOperation.requestTypeForDirection(dir)
            val movType = FocusActionOperation.moveTypeForDirection(dir)
            assertThat(FocusActionOperation.isRequestType(reqType)).isTrue()
            assertThat(FocusActionOperation.isMoveType(movType)).isTrue()
            assertThat(reqType).isEqualTo((FocusActionOperation.REQUEST_NEXT + dir).toShort())
            assertThat(movType).isEqualTo((FocusActionOperation.MOVE_NEXT + dir).toShort())
        }
        assertThat(FocusActionOperation.isClearType(FocusActionOperation.CLEAR)).isTrue()
        assertThat(FocusActionOperation.isClearType(FocusActionOperation.CLEAR_FORCE)).isTrue()
        assertFailsWith<IllegalArgumentException> {
            FocusActionOperation.requestTypeForDirection(99)
        }
        assertFailsWith<IllegalArgumentException> { FocusActionOperation.moveTypeForDirection(-1) }
    }

    @Test
    fun `wire format for request focus encodes version, short type, and targetComponentId`() {
        val wire = WireBuffer()
        FocusActionOperation.apply(wire, FocusActionOperation.REQUEST_DOWN, 1234)

        wire.setIndex(0)
        assertThat(wire.readByte()).isEqualTo(Operations.FOCUS_ACTION)
        assertThat(wire.readInt()).isEqualTo(0) // version
        assertThat(wire.readShort().toShort()).isEqualTo(FocusActionOperation.REQUEST_DOWN)
        assertThat(wire.readInt()).isEqualTo(1234)
        assertThat(wire.available()).isFalse()

        wire.setIndex(1)
        val operations = ArrayList<Operation>()
        FocusActionOperation.read(wire, operations)
        assertThat(operations).hasSize(1)
        val op = assertIs<FocusActionOperation>(operations[0])
        assertThat(op.type).isEqualTo(FocusActionOperation.REQUEST_DOWN)
        assertThat(op.targetComponentId).isEqualTo(1234)
    }

    @Test
    fun `wire format for move focus encodes version and short type without targetComponentId`() {
        val wire = WireBuffer()
        FocusActionOperation.apply(wire, FocusActionOperation.MOVE_LEFT)

        wire.setIndex(0)
        assertThat(wire.readByte()).isEqualTo(Operations.FOCUS_ACTION)
        assertThat(wire.readInt()).isEqualTo(0) // version
        assertThat(wire.readShort().toShort()).isEqualTo(FocusActionOperation.MOVE_LEFT)
        assertThat(wire.available()).isFalse()

        wire.setIndex(1)
        val operations = ArrayList<Operation>()
        FocusActionOperation.read(wire, operations)
        assertThat(operations).hasSize(1)
        val op = assertIs<FocusActionOperation>(operations[0])
        assertThat(op.type).isEqualTo(FocusActionOperation.MOVE_LEFT)
        assertThat(op.targetComponentId).isEqualTo(FocusActionOperation.NO_TARGET_COMPONENT_ID)
    }

    @Test
    fun `wire format for clear focus encodes CLEAR and CLEAR_FORCE without targetComponentId`() {
        val wire = WireBuffer()
        FocusActionOperation.apply(wire, FocusActionOperation.CLEAR)
        FocusActionOperation.apply(wire, FocusActionOperation.CLEAR_FORCE)

        wire.setIndex(0)
        assertThat(wire.readByte()).isEqualTo(Operations.FOCUS_ACTION)
        assertThat(wire.readInt()).isEqualTo(0) // version
        assertThat(wire.readShort().toShort()).isEqualTo(200.toShort()) // CLEAR

        assertThat(wire.readByte()).isEqualTo(Operations.FOCUS_ACTION)
        assertThat(wire.readInt()).isEqualTo(0) // version
        assertThat(wire.readShort().toShort()).isEqualTo(201.toShort()) // CLEAR_FORCE
        assertThat(wire.available()).isFalse()

        wire.setIndex(1)
        val operations = ArrayList<Operation>()
        FocusActionOperation.read(wire, operations)
        assertThat(wire.readByte()).isEqualTo(Operations.FOCUS_ACTION)
        FocusActionOperation.read(wire, operations)

        assertThat(operations).hasSize(2)
        val unforced = assertIs<FocusActionOperation>(operations[0])
        assertThat(unforced.type).isEqualTo(FocusActionOperation.CLEAR)
        assertThat(unforced.targetComponentId)
            .isEqualTo(FocusActionOperation.NO_TARGET_COMPONENT_ID)

        val forced = assertIs<FocusActionOperation>(operations[1])
        assertThat(forced.type).isEqualTo(FocusActionOperation.CLEAR_FORCE)
        assertThat(forced.targetComponentId).isEqualTo(FocusActionOperation.NO_TARGET_COMPONENT_ID)
    }

    @Test
    fun `read rejects unsupported version`() {
        val wire = WireBuffer()
        wire.start(Operations.FOCUS_ACTION)
        wire.writeInt(1) // unsupported version
        wire.writeShort(FocusActionOperation.MOVE_NEXT.toInt())

        wire.setIndex(1)
        val ex = assertFailsWith<RuntimeException> { FocusActionOperation.read(wire, ArrayList()) }
        assertThat(ex.message).contains("Unsupported FocusActionOperation version: 1")
    }

    @Test
    fun `read rejects unsupported type`() {
        for (invalidType in listOf<Short>(-1, 8, 99, 108, 199, 202)) {
            val wire = WireBuffer()
            wire.start(Operations.FOCUS_ACTION)
            wire.writeInt(0) // version
            wire.writeShort(invalidType.toInt())

            wire.setIndex(1)
            val ex =
                assertFailsWith<RuntimeException> { FocusActionOperation.read(wire, ArrayList()) }
            assertThat(ex.message).contains("Unsupported FocusActionOperation type: $invalidType")
        }
    }

    @Test
    fun `constructors and apply reject invalid type or missing targetComponentId`() {
        assertFailsWith<IllegalArgumentException> {
            FocusActionOperation(FocusActionOperation.REQUEST_ENTER)
        }
        assertFailsWith<IllegalArgumentException> { FocusActionOperation((-1).toShort()) }
        assertFailsWith<IllegalArgumentException> { FocusActionOperation(8.toShort(), 100) }
        assertFailsWith<IllegalArgumentException> { FocusActionOperation(99.toShort()) }
        assertFailsWith<IllegalArgumentException> { FocusActionOperation(108.toShort()) }
        assertFailsWith<IllegalArgumentException> { FocusActionOperation(202.toShort()) }
        assertFailsWith<IllegalArgumentException> {
            FocusActionOperation.apply(WireBuffer(), FocusActionOperation.REQUEST_ENTER)
        }
        assertFailsWith<IllegalArgumentException> {
            FocusActionOperation.apply(WireBuffer(), 99.toShort(), -1)
        }
        assertFailsWith<IllegalArgumentException> {
            FocusActionOperation.apply(WireBuffer(), 108.toShort())
        }
        assertFailsWith<IllegalArgumentException> {
            FocusActionOperation.apply(WireBuffer(), 202.toShort())
        }

        // Non-request types normalize targetComponentId to NO_TARGET_COMPONENT_ID.
        val move = FocusActionOperation(FocusActionOperation.MOVE_UP, 77)
        assertThat(move.targetComponentId).isEqualTo(FocusActionOperation.NO_TARGET_COMPONENT_ID)
    }

    @Test
    fun `runAction executes request, move, and clear focus through FocusManager`() {
        val context = HeadlessRemoteContext()
        val (doc, lookups) = createGridDocument(context, initialFocusedIndex = -1)

        // Request focus on box 102 (row 1, col 0).
        val requestOp = FocusActionOperation(FocusActionOperation.REQUEST_ENTER, 102)
        requestOp.runAction(context, doc)
        assertFocusedOnly(context, lookups, expectedIndex = 2)

        // Move focus right to box 103 (row 1, col 1).
        val moveRightOp = FocusActionOperation(FocusActionOperation.MOVE_RIGHT)
        moveRightOp.runAction(context, doc)
        assertFocusedOnly(context, lookups, expectedIndex = 3)

        // Move focus up to box 101 (row 0, col 1).
        val moveUpOp = FocusActionOperation(FocusActionOperation.MOVE_UP)
        moveUpOp.runAction(context, doc)
        assertFocusedOnly(context, lookups, expectedIndex = 1)

        // Clear focus with force = false (CLEAR).
        val clearUnforcedOp = FocusActionOperation(FocusActionOperation.CLEAR)
        clearUnforcedOp.runAction(context, doc)
        assertFocusedOnly(context, lookups, expectedIndex = -1)

        // Request focus again, then clear with force = true (CLEAR_FORCE).
        requestOp.runAction(context, doc)
        assertFocusedOnly(context, lookups, expectedIndex = 2)

        val clearForcedOp = FocusActionOperation(FocusActionOperation.CLEAR_FORCE)
        clearForcedOp.runAction(context, doc)
        assertFocusedOnly(context, lookups, expectedIndex = -1)
    }

    @Test
    fun `runActionOperation blocks FocusActionOperation during paint`() {
        val context = HeadlessRemoteContext()
        val (doc, lookups) = createGridDocument(context, initialFocusedIndex = -1)

        var ownerFocusRequested = false
        doc.focusManager.ownerFocusCallback =
            object : FocusManager.OwnerFocusCallback {
                override fun onRequestOwnerFocus(): Boolean {
                    ownerFocusRequested = true
                    return true
                }

                override fun onClearOwnerFocus() {}
            }

        val runAction = RunActionOperation()
        runAction.list.add(FocusActionOperation(FocusActionOperation.REQUEST_ENTER, 101))
        runAction.list.add(FocusActionOperation(FocusActionOperation.MOVE_NEXT))
        runAction.list.add(FocusActionOperation(FocusActionOperation.CLEAR_FORCE))

        context.paintContext!!.clearNeedsRepaint()
        runAction.paint(context.paintContext!!)

        assertThat(ownerFocusRequested).isFalse()
        assertFocusedOnly(context, lookups, expectedIndex = -1)
        assertThat(context.paintContext!!.doesNeedsRepaint()).isFalse()
    }

    @Test
    fun `request focus on focus group honors direction from wire`() {
        val context = HeadlessRemoteContext()
        val profileMask = RcProfiles.PROFILE_ANDROIDX or RcProfiles.PROFILE_EXPERIMENTAL
        val writer =
            RemoteComposeWriter(
                RcPlatformServices.None,
                CoreDocument.DOCUMENT_API_LEVEL,
                RemoteComposeWriter.hTag(Header.DOC_WIDTH, 400),
                RemoteComposeWriter.hTag(Header.DOC_HEIGHT, 200),
                RemoteComposeWriter.hTag(Header.DOC_PROFILES, profileMask),
            )
        val lookups = IntArray(2)
        writer.root {
            writer.row(
                RecordingModifier()
                    .componentId(200)
                    .size(400, 120)
                    .propertyBundle(
                        1,
                        0,
                        intArrayOf(PropertyKeys.FOCUSED, PropertyKeys.CAN_FOCUS),
                        intArrayOf(FocusManager.FOCUSED_FALSE, FocusManager.CAN_FOCUS_FALSE),
                    ),
                RowLayout.START,
                RowLayout.TOP,
            ) {
                for (i in 0 until 2) {
                    writer.box(
                        RecordingModifier()
                            .componentId(201 + i)
                            .size(180, 100)
                            .propertyBundle(
                                i + 2,
                                0,
                                intArrayOf(PropertyKeys.FOCUSED),
                                intArrayOf(FocusManager.FOCUSED_FALSE),
                            ),
                        BoxLayout.START,
                        BoxLayout.TOP,
                    ) {
                        lookups[i] =
                            (writer.addPropertyBundleLookup(
                                    PropertyKeys.FOCUSED,
                                    FocusManager.FOCUSED_FALSE,
                                ) - 0x100000000L)
                                .toInt()
                    }
                }
            }
        }

        val doc = inflateAndPaint(context, writer.encodeToByteArray(), profileMask, 400, 200)

        // Entering from RIGHT selects the left-most child (201).
        FocusActionOperation(FocusActionOperation.REQUEST_RIGHT, 200).runAction(context, doc)
        assertFocusedOnly(context, lookups, expectedIndex = 0)

        // Entering from LEFT selects the right-most child (202).
        FocusActionOperation(FocusActionOperation.REQUEST_LEFT, 200).runAction(context, doc)
        assertFocusedOnly(context, lookups, expectedIndex = 1)
    }

    @Test
    fun `click action executes FocusActionOperation in document`() {
        val context = HeadlessRemoteContext()
        val profileMask = RcProfiles.PROFILE_ANDROIDX or RcProfiles.PROFILE_EXPERIMENTAL
        val writer =
            RemoteComposeWriter(
                RcPlatformServices.None,
                CoreDocument.DOCUMENT_API_LEVEL,
                RemoteComposeWriter.hTag(Header.DOC_WIDTH, 400),
                RemoteComposeWriter.hTag(Header.DOC_HEIGHT, 400),
                RemoteComposeWriter.hTag(Header.DOC_PROFILES, profileMask),
            )
        val lookups = IntArray(2)
        writer.root {
            writer.column(
                RecordingModifier().fillMaxSize(),
                ColumnLayout.START,
                ColumnLayout.TOP,
            ) {
                // Clickable trigger box that requests focus on box 302.
                writer.box(
                    RecordingModifier()
                        .componentId(300)
                        .size(200, 100)
                        .onClick(FocusAction.requestFocus(302)),
                    BoxLayout.START,
                    BoxLayout.TOP,
                ) {}
                for (i in 0 until 2) {
                    writer.box(
                        RecordingModifier()
                            .componentId(301 + i)
                            .size(200, 100)
                            .propertyBundle(
                                i + 1,
                                0,
                                intArrayOf(PropertyKeys.FOCUSED),
                                intArrayOf(FocusManager.FOCUSED_FALSE),
                            ),
                        BoxLayout.START,
                        BoxLayout.TOP,
                    ) {
                        lookups[i] =
                            (writer.addPropertyBundleLookup(
                                    PropertyKeys.FOCUSED,
                                    FocusManager.FOCUSED_FALSE,
                                ) - 0x100000000L)
                                .toInt()
                    }
                }
            }
        }

        val doc = inflateAndPaint(context, writer.encodeToByteArray(), profileMask, 400, 400)
        assertThat(doc.focusManager.requestFocus(context, 301)).isTrue()
        assertFocusedOnly(context, lookups, expectedIndex = 0)

        doc.onClick(context, 50f, 50f)
        assertFocusedOnly(context, lookups, expectedIndex = 1)
    }

    @Test
    fun `recording buffer records FocusActionOperation`() {
        val buffer = RecordingRemoteComposeBuffer(CoreDocument.DOCUMENT_API_LEVEL)
        buffer.addFocusActionOperation(FocusActionOperation.REQUEST_ENTER, 55)
        buffer.addFocusActionOperation(FocusActionOperation.MOVE_DOWN)
        buffer.addFocusActionOperation(FocusActionOperation.CLEAR_FORCE)

        buffer.writeToBuffer()
        val wire = buffer.buffer
        val outOps = ArrayList<Operation>()
        wire.setIndex(0)
        while (wire.available()) {
            val opcode = wire.readByte()
            assertThat(opcode).isEqualTo(Operations.FOCUS_ACTION)
            FocusActionOperation.read(wire, outOps)
        }

        assertThat(outOps).hasSize(3)
        val req = assertIs<FocusActionOperation>(outOps[0])
        assertThat(req.type).isEqualTo(FocusActionOperation.REQUEST_ENTER)
        assertThat(req.targetComponentId).isEqualTo(55)

        val mov = assertIs<FocusActionOperation>(outOps[1])
        assertThat(mov.type).isEqualTo(FocusActionOperation.MOVE_DOWN)

        val clr = assertIs<FocusActionOperation>(outOps[2])
        assertThat(clr.type).isEqualTo(FocusActionOperation.CLEAR_FORCE)
    }

    @Test
    fun `serialization outputs expected fields and strings`() {
        val req = FocusActionOperation(FocusActionOperation.REQUEST_ENTER, 42)
        val strSerializer = StringSerializer()
        req.serializeToString(0, strSerializer)
        assertThat(strSerializer.toString()).contains("FOCUS_ACTION = type:6 targetComponentId:42")

        val mov = FocusActionOperation(FocusActionOperation.MOVE_NEXT)
        val movSerializer = StringSerializer()
        mov.serializeToString(0, movSerializer)
        assertThat(movSerializer.toString()).contains("FOCUS_ACTION = type:100")
        assertThat(movSerializer.toString()).doesNotContain("targetComponentId")

        val yamlSerializer = YAMLSerializer()
        req.serialize(yamlSerializer.serializeMap())
        val yaml = yamlSerializer.toString()
        assertThat(yaml).contains("type: FocusActionOperation")
        assertThat(yaml).contains("actionType: 6")
        assertThat(yaml).contains("targetComponentId: 42")

        val movYaml = YAMLSerializer()
        mov.serialize(movYaml.serializeMap())
        assertThat(movYaml.toString()).contains("type: FocusActionOperation")
        assertThat(movYaml.toString()).contains("actionType: 100")
        assertThat(movYaml.toString()).doesNotContain("targetComponentId")
    }

    private fun createGridDocument(
        context: HeadlessRemoteContext,
        initialFocusedIndex: Int,
    ): Pair<CoreDocument, IntArray> {
        val profileMask = RcProfiles.PROFILE_ANDROIDX or RcProfiles.PROFILE_EXPERIMENTAL
        val writer =
            RemoteComposeWriter(
                RcPlatformServices.None,
                CoreDocument.DOCUMENT_API_LEVEL,
                RemoteComposeWriter.hTag(Header.DOC_WIDTH, 400),
                RemoteComposeWriter.hTag(Header.DOC_HEIGHT, 400),
                RemoteComposeWriter.hTag(Header.DOC_PROFILES, profileMask),
            )
        val lookups = IntArray(4)
        var itemIndex = 0
        writer.root {
            writer.column(
                RecordingModifier().fillMaxSize().padding(20).spacedBy(16f),
                ColumnLayout.START,
                ColumnLayout.TOP,
            ) {
                for (r in 0 until 2) {
                    writer.row(
                        RecordingModifier().fillMaxWidth().spacedBy(16f),
                        RowLayout.START,
                        RowLayout.TOP,
                    ) {
                        for (c in 0 until 2) {
                            val index = itemIndex++
                            writer.box(
                                RecordingModifier()
                                    .componentId(100 + index)
                                    .horizontalWeight(1f)
                                    .height(100)
                                    .propertyBundle(
                                        index + 1,
                                        0,
                                        intArrayOf(PropertyKeys.FOCUSED),
                                        intArrayOf(FocusManager.FOCUSED_FALSE),
                                    ),
                                BoxLayout.START,
                                BoxLayout.TOP,
                            ) {
                                lookups[index] =
                                    (writer.addPropertyBundleLookup(
                                            PropertyKeys.FOCUSED,
                                            FocusManager.FOCUSED_FALSE,
                                        ) - 0x100000000L)
                                        .toInt()
                            }
                        }
                    }
                }
            }
        }
        val doc = inflateAndPaint(context, writer.encodeToByteArray(), profileMask, 400, 400)
        if (initialFocusedIndex >= 0) {
            assertThat(doc.focusManager.requestFocus(context, 100 + initialFocusedIndex)).isTrue()
            doc.paint(context, Theme.UNSPECIFIED)
        }
        return doc to lookups
    }

    private fun inflateAndPaint(
        context: HeadlessRemoteContext,
        bytes: ByteArray,
        profileMask: Int,
        width: Int,
        height: Int,
    ): CoreDocument {
        val doc =
            CoreDocument().apply {
                mProfileMask = profileMask
                initFromBuffer(RemoteComposeBuffer.fromInputStream(ByteArrayInputStream(bytes)))
            }
        context.setDocument(doc)
        context.setAnimationEnabled(true)
        context.paintContext = SoftwareRasterPaintContext(context, width, height)
        context.mWidth = width.toFloat()
        context.mHeight = height.toFloat()
        doc.initializeContext(context)
        doc.paint(context, Theme.UNSPECIFIED)
        return doc
    }

    private fun assertFocusedOnly(
        context: HeadlessRemoteContext,
        lookups: IntArray,
        expectedIndex: Int,
    ) {
        for (i in lookups.indices) {
            val expected = if (i == expectedIndex) 1 else 0
            assertThat(context.getInteger(lookups[i])).isEqualTo(expected)
        }
    }
}
