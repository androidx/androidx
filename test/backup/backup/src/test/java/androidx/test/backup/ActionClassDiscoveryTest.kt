/*
 * Copyright (C) 2026 The Android Open Source Project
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

package androidx.test.backup

import android.content.Context
import java.io.ByteArrayOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ActionClassDiscoveryTest {

    @Test
    fun formatMissingActionMessageKeepsExactPrefixWhenNoActionsFound() {
        assertEquals(
            "Could not load class com.example.MissingAction",
            ActionClassDiscovery.formatMissingActionMessage(
                "com.example.MissingAction",
                emptyList(),
            ),
        )
    }

    @Test
    fun formatMissingActionMessageSortsDeduplicatesAndPreservesHostDetectionPrefix() {
        val message =
            ActionClassDiscovery.formatMissingActionMessage(
                "androidx.test.backup.actions.StorageBatchAction",
                listOf("com.example.ZAction", "com.example.AAction", "com.example.AAction"),
            )

        assertTrue(
            message.startsWith(
                "Could not load class androidx.test.backup.actions.StorageBatchAction"
            )
        )
        assertEquals(
            "Could not load class androidx.test.backup.actions.StorageBatchAction. " +
                "Available BackupDeviceAction classes: com.example.AAction, com.example.ZAction",
            message,
        )
    }

    @Test
    fun formatMissingActionMessageCapsLongActionListCleanly() {
        val manyActions =
            (1..200).map { i -> "com.example.very.long.package.name.Action%03d".format(i) }

        val message =
            ActionClassDiscovery.formatMissingActionMessage(
                "com.example.MissingAction",
                manyActions,
                maxListChars = 256,
            )

        assertTrue(message.startsWith("Could not load class com.example.MissingAction. "))
        val listPart = message.substringAfter("Available BackupDeviceAction classes: ")
        assertTrue("List exceeded cap: ${listPart.length}", listPart.length <= 256)
        assertTrue(listPart.contains("com.example.very.long.package.name.Action001"))
        assertTrue(listPart.endsWith(" more)"))
    }

    @Test
    fun findActionClassNamesInDexFindsDirectAndTransitiveConcreteImplementors() {
        val dex =
            buildMinimalDex(
                listOf(
                    DexClassSpec(
                        descriptor = "Lcom/example/DirectAction;",
                        accessFlags = 0x0001,
                        superclass = "Ljava/lang/Object;",
                        interfaces = listOf("Landroidx/test/backup/BackupDeviceAction;"),
                    ),
                    DexClassSpec(
                        descriptor = "Lcom/example/BaseAction;",
                        accessFlags = 0x0401, // public abstract
                        superclass = "Ljava/lang/Object;",
                        interfaces = listOf("Landroidx/test/backup/BackupDeviceAction;"),
                    ),
                    DexClassSpec(
                        descriptor = "Lcom/example/SubAction;",
                        accessFlags = 0x0001,
                        superclass = "Lcom/example/BaseAction;",
                        interfaces = emptyList(),
                    ),
                    DexClassSpec(
                        descriptor = "Lcom/example/CustomActionInterface;",
                        accessFlags = 0x0601, // public abstract interface
                        superclass = "Ljava/lang/Object;",
                        interfaces = listOf("Landroidx/test/backup/BackupDeviceAction;"),
                    ),
                    DexClassSpec(
                        descriptor = "Lcom/example/ViaInterfaceAction;",
                        accessFlags = 0x0001,
                        superclass = "Ljava/lang/Object;",
                        interfaces = listOf("Lcom/example/CustomActionInterface;"),
                    ),
                    DexClassSpec(
                        descriptor = "Lcom/example/NotAnAction;",
                        accessFlags = 0x0001,
                        superclass = "Ljava/lang/Object;",
                        interfaces = emptyList(),
                    ),
                    DexClassSpec(
                        descriptor = "Landroidx/test/backup/actions/StorageBatchAction;",
                        accessFlags = 0x0001,
                        superclass = "Ljava/lang/Object;",
                        interfaces = listOf("Landroidx/test/backup/BackupDeviceAction;"),
                    ),
                )
            )

        assertEquals(
            listOf(
                "com.example.DirectAction",
                "com.example.SubAction",
                "com.example.ViaInterfaceAction",
            ),
            ActionClassDiscovery.findActionClassNamesInDex(listOf(dex)),
        )
    }

    @Test
    fun findActionClassNamesInDexIgnoresMalformedDexBytes() {
        assertEquals(
            emptyList<String>(),
            ActionClassDiscovery.findActionClassNamesInDex(
                listOf(ByteArray(0), "not a dex".toByteArray(), ByteArray(112))
            ),
        )
    }

    @Test
    fun isConcreteBackupActionRejectsNonStaticInnerAndMissingNoArgConstructorClasses() {
        val loader = checkNotNull(ActionClassDiscoveryTest::class.java.classLoader)

        assertTrue(
            ActionClassDiscovery.isConcreteBackupAction(
                ValidStaticAction::class.java.name,
                listOf(loader),
            )
        )
        assertFalse(
            ActionClassDiscovery.isConcreteBackupAction(
                NonStaticInnerAction::class.java.name,
                listOf(loader),
            )
        )
        assertFalse(
            ActionClassDiscovery.isConcreteBackupAction(
                MissingNoArgConstructorAction::class.java.name,
                listOf(loader),
            )
        )
        assertFalse(
            ActionClassDiscovery.isConcreteBackupAction(
                AbstractAction::class.java.name,
                listOf(loader),
            )
        )
    }

    @Test
    fun isConcreteBackupActionContinuesCheckingRemainingLoadersAfterIncompatibleFirstLoader() {
        val realLoader = checkNotNull(ActionClassDiscoveryTest::class.java.classLoader)
        val targetName = ValidStaticAction::class.java.name
        val shadowingNonActionLoader =
            object : ClassLoader(null) {
                override fun loadClass(name: String, resolve: Boolean): Class<*> =
                    if (name == targetName) String::class.java
                    else throw ClassNotFoundException(name)
            }

        assertTrue(
            ActionClassDiscovery.isConcreteBackupAction(
                targetName,
                listOf(shadowingNonActionLoader, realLoader),
            )
        )
    }

    class ValidStaticAction : BackupDeviceAction {
        override fun execute(
            context: Context,
            args: BackupDeviceActionArgs,
        ): BackupDeviceActionResult = BackupDeviceActionResult.success()
    }

    inner class NonStaticInnerAction : BackupDeviceAction {
        override fun execute(
            context: Context,
            args: BackupDeviceActionArgs,
        ): BackupDeviceActionResult = BackupDeviceActionResult.success()
    }

    class MissingNoArgConstructorAction(@Suppress("UNUSED_PARAMETER") tag: String) :
        BackupDeviceAction {
        override fun execute(
            context: Context,
            args: BackupDeviceActionArgs,
        ): BackupDeviceActionResult = BackupDeviceActionResult.success()
    }

    abstract class AbstractAction : BackupDeviceAction

    private data class DexClassSpec(
        val descriptor: String,
        val accessFlags: Int,
        val superclass: String?,
        val interfaces: List<String>,
    )

    /** Builds a valid minimal little-endian DEX binary containing the given [classes]. */
    private fun buildMinimalDex(classes: List<DexClassSpec>): ByteArray {
        val descriptors =
            linkedSetOf<String>().apply {
                for (cls in classes) {
                    add(cls.descriptor)
                    cls.superclass?.let { add(it) }
                    addAll(cls.interfaces)
                }
            }
        val strings = descriptors.sorted()
        val stringIndex = strings.withIndex().associate { (i, s) -> s to i }

        val headerSize = 112
        val stringIdsOff = headerSize
        val typeIdsOff = stringIdsOff + strings.size * 4
        val classDefsOff = typeIdsOff + strings.size * 4
        val dataStartOff = classDefsOff + classes.size * 32

        val dataSection = ByteArrayOutputStream()
        val stringDataOffsets = IntArray(strings.size)
        for ((i, s) in strings.withIndex()) {
            stringDataOffsets[i] = dataStartOff + dataSection.size()
            val utf8 = s.toByteArray(Charsets.UTF_8)
            writeUleb128(dataSection, s.length)
            dataSection.write(utf8)
            dataSection.write(0)
        }
        // Align to 4 bytes before type_lists.
        while ((dataStartOff + dataSection.size()) % 4 != 0) dataSection.write(0)

        val interfaceListOffsets = IntArray(classes.size)
        for ((i, cls) in classes.withIndex()) {
            if (cls.interfaces.isEmpty()) {
                interfaceListOffsets[i] = 0
            } else {
                while ((dataStartOff + dataSection.size()) % 4 != 0) dataSection.write(0)
                interfaceListOffsets[i] = dataStartOff + dataSection.size()
                writeIntLE(dataSection, cls.interfaces.size)
                for (iface in cls.interfaces) {
                    writeUShortLE(dataSection, stringIndex.getValue(iface))
                }
            }
        }

        val out = ByteArrayOutputStream()
        // DEX header (112 bytes).
        out.write("dex\n035\u0000".toByteArray(Charsets.US_ASCII))
        repeat(32) { out.write(0) } // checksum + signature + file_size + header_size placeholder
        writeIntLE(out, 0x12345678) // endian_tag at 0x28
        repeat(12) { out.write(0) } // link_size, link_off, map_off (0x2C..0x37)
        writeIntLE(out, strings.size) // string_ids_size at 0x38
        writeIntLE(out, stringIdsOff) // string_ids_off at 0x3C
        writeIntLE(out, strings.size) // type_ids_size at 0x40
        writeIntLE(out, typeIdsOff) // type_ids_off at 0x44
        repeat(24) { out.write(0) } // proto_ids, field_ids, method_ids (0x48..0x5F)
        writeIntLE(out, classes.size) // class_defs_size at 0x60
        writeIntLE(out, classDefsOff) // class_defs_off at 0x64
        writeIntLE(out, dataSection.size()) // data_size at 0x68
        writeIntLE(out, dataStartOff) // data_off at 0x6C

        // string_ids table.
        for (off in stringDataOffsets) writeIntLE(out, off)
        // type_ids table (1:1 with strings).
        for (i in strings.indices) writeIntLE(out, i)
        // class_defs table (32 bytes per entry).
        for ((i, cls) in classes.withIndex()) {
            writeIntLE(out, stringIndex.getValue(cls.descriptor)) // class_idx
            writeIntLE(out, cls.accessFlags) // access_flags
            writeIntLE(out, cls.superclass?.let(stringIndex::getValue) ?: -1) // superclass_idx
            writeIntLE(out, interfaceListOffsets[i]) // interfaces_off
            repeat(16) { out.write(0) } // source_file_idx..static_values_off
        }
        out.write(dataSection.toByteArray())
        return out.toByteArray()
    }

    private fun writeIntLE(out: ByteArrayOutputStream, value: Int) {
        out.write(value and 0xFF)
        out.write((value ushr 8) and 0xFF)
        out.write((value ushr 16) and 0xFF)
        out.write((value ushr 24) and 0xFF)
    }

    private fun writeUShortLE(out: ByteArrayOutputStream, value: Int) {
        out.write(value and 0xFF)
        out.write((value ushr 8) and 0xFF)
    }

    private fun writeUleb128(out: ByteArrayOutputStream, value: Int) {
        var remaining = value
        do {
            var b = remaining and 0x7F
            remaining = remaining ushr 7
            if (remaining != 0) b = b or 0x80
            out.write(b)
        } while (remaining != 0)
    }
}
