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
import java.lang.reflect.Modifier
import java.util.zip.ZipFile

/**
 * Discovers concrete [BackupDeviceAction] classes packaged in the test and target APKs by reading
 * DEX class-definition tables directly from the APK archives, without eagerly loading unrelated
 * classes.
 */
internal object ActionClassDiscovery {

    /** Maximum character length of the formatted action list appended to load errors. */
    internal const val MAX_AVAILABLE_ACTIONS_CHARS = 4 * 1024

    private const val ACTION_INTERFACE_DESCRIPTOR = "Landroidx/test/backup/BackupDeviceAction;"
    private const val STORAGE_BATCH_ACTION = "androidx.test.backup.actions.StorageBatchAction"

    private const val DEX_ENDIAN_CONSTANT = 0x12345678
    private const val DEX_HEADER_MIN_BYTES = 112
    private const val DEX_NO_INDEX = -1
    private const val ACC_INTERFACE = 0x0200
    private const val ACC_ABSTRACT = 0x0400
    private const val ACC_SYNTHETIC = 0x1000

    private val DEX_ENTRY_NAME = Regex("""classes\d*\.dex""")

    /**
     * Returns the sorted class names of concrete [BackupDeviceAction] classes visible to
     * [testContext] and [targetContext], or an empty list if discovery fails.
     */
    fun discover(testContext: Context, targetContext: Context): List<String> =
        try {
            val apkPaths = linkedSetOf<String>()
            for (ctx in listOf(testContext, targetContext)) {
                val info = ctx.applicationInfo ?: continue
                info.sourceDir?.let { apkPaths += it }
                info.splitSourceDirs?.forEach { if (it != null) apkPaths += it }
            }
            val classDefs = LinkedHashMap<String, DexClassDef>()
            for (apkPath in apkPaths) {
                readApkClassDefs(apkPath, classDefs)
            }
            val candidates = findActionDescriptors(classDefs)
            val loaders = listOfNotNull(testContext.classLoader, targetContext.classLoader)
            candidates
                .mapNotNull(::descriptorToClassName)
                .filter { it != STORAGE_BATCH_ACTION }
                .filter { name -> isConcreteBackupAction(name, loaders) }
                .distinct()
                .sorted()
        } catch (_: Throwable) {
            emptyList()
        }

    /**
     * Formats the `ClassNotFoundException` message for [actionClassName].
     *
     * Always begins with `"Could not load class <actionClassName>"` so hosts (including older
     * versions checking for missing batch actions) continue to match the prefix, then appends the
     * sorted [availableActions] capped to [maxListChars] characters.
     */
    fun formatMissingActionMessage(
        actionClassName: String,
        availableActions: List<String>,
        maxListChars: Int = MAX_AVAILABLE_ACTIONS_CHARS,
    ): String {
        val prefix = "Could not load class $actionClassName"
        if (availableActions.isEmpty()) return prefix
        val sorted = availableActions.distinct().sorted()
        val formattedList = formatCappedList(sorted, maxListChars)
        return "$prefix. Available BackupDeviceAction classes: $formattedList"
    }

    /**
     * Extracts concrete class names that directly or transitively implement [BackupDeviceAction]
     * from the raw DEX byte arrays in [dexFiles].
     */
    internal fun findActionClassNamesInDex(dexFiles: List<ByteArray>): List<String> {
        val classDefs = LinkedHashMap<String, DexClassDef>()
        for (dexBytes in dexFiles) {
            parseDexClassDefs(dexBytes, classDefs)
        }
        return findActionDescriptors(classDefs)
            .mapNotNull(::descriptorToClassName)
            .filter { it != STORAGE_BATCH_ACTION }
            .distinct()
            .sorted()
    }

    internal data class DexClassDef(
        val descriptor: String,
        val accessFlags: Int,
        val superclassDescriptor: String?,
        val interfaceDescriptors: List<String>,
    )

    private fun readApkClassDefs(apkPath: String, out: MutableMap<String, DexClassDef>) {
        try {
            ZipFile(apkPath).use { zip ->
                val entries = zip.entries()
                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    if (!entry.isDirectory && DEX_ENTRY_NAME.matches(entry.name)) {
                        val bytes = zip.getInputStream(entry).use { it.readBytes() }
                        parseDexClassDefs(bytes, out)
                    }
                }
            }
        } catch (_: Throwable) {
            // Skip unreadable APKs; other APKs may still yield valid actions.
        }
    }

    private fun parseDexClassDefs(dex: ByteArray, out: MutableMap<String, DexClassDef>) {
        if (dex.size < DEX_HEADER_MIN_BYTES) return
        if (
            dex[0] != 'd'.code.toByte() ||
                dex[1] != 'e'.code.toByte() ||
                dex[2] != 'x'.code.toByte() ||
                dex[3] != '\n'.code.toByte()
        ) {
            return
        }
        if (readIntLE(dex, 0x28) != DEX_ENDIAN_CONSTANT) return

        val stringIdsSize = readIntLE(dex, 0x38)
        val stringIdsOff = readIntLE(dex, 0x3C)
        val typeIdsSize = readIntLE(dex, 0x40)
        val typeIdsOff = readIntLE(dex, 0x44)
        val classDefsSize = readIntLE(dex, 0x60)
        val classDefsOff = readIntLE(dex, 0x64)

        if (
            stringIdsSize <= 0 ||
                typeIdsSize <= 0 ||
                classDefsSize <= 0 ||
                !hasRange(dex, stringIdsOff, stringIdsSize.toLong() * 4L) ||
                !hasRange(dex, typeIdsOff, typeIdsSize.toLong() * 4L) ||
                !hasRange(dex, classDefsOff, classDefsSize.toLong() * 32L)
        ) {
            return
        }

        val typeCache = arrayOfNulls<String>(typeIdsSize)

        fun typeDescriptor(typeIdx: Int): String? {
            if (typeIdx < 0 || typeIdx >= typeIdsSize) return null
            typeCache[typeIdx]?.let {
                return it
            }
            val stringIdx = readIntLE(dex, typeIdsOff + typeIdx * 4)
            if (stringIdx < 0 || stringIdx >= stringIdsSize) return null
            val stringDataOff = readIntLE(dex, stringIdsOff + stringIdx * 4)
            val decoded = readMutf8String(dex, stringDataOff) ?: return null
            typeCache[typeIdx] = decoded
            return decoded
        }

        for (i in 0 until classDefsSize) {
            val base = classDefsOff + i * 32
            val classIdx = readIntLE(dex, base)
            val accessFlags = readIntLE(dex, base + 4)
            val superclassIdx = readIntLE(dex, base + 8)
            val interfacesOff = readIntLE(dex, base + 12)

            val descriptor = typeDescriptor(classIdx) ?: continue
            val superclass =
                if (superclassIdx == DEX_NO_INDEX) null else typeDescriptor(superclassIdx)
            val interfaces =
                if (interfacesOff == 0) {
                    emptyList()
                } else {
                    readTypeList(dex, interfacesOff, ::typeDescriptor)
                }

            out.putIfAbsent(
                descriptor,
                DexClassDef(descriptor, accessFlags, superclass, interfaces),
            )
        }
    }

    private fun readTypeList(
        dex: ByteArray,
        offset: Int,
        resolveType: (Int) -> String?,
    ): List<String> {
        if (!hasRange(dex, offset, 4L)) return emptyList()
        val size = readIntLE(dex, offset)
        if (size <= 0 || !hasRange(dex, offset + 4, size.toLong() * 2L)) return emptyList()
        val result = ArrayList<String>(size)
        for (i in 0 until size) {
            val typeIdx = readUShortLE(dex, offset + 4 + i * 2)
            resolveType(typeIdx)?.let { result += it }
        }
        return result
    }

    private fun findActionDescriptors(classDefs: Map<String, DexClassDef>): List<String> {
        val memo = HashMap<String, Boolean>()
        val visiting = HashSet<String>()

        fun implementsAction(descriptor: String): Boolean {
            if (descriptor == ACTION_INTERFACE_DESCRIPTOR) return true
            memo[descriptor]?.let {
                return it
            }
            if (!visiting.add(descriptor)) return false
            val def = classDefs[descriptor]
            val matches =
                def != null &&
                    ((def.superclassDescriptor != null &&
                        implementsAction(def.superclassDescriptor)) ||
                        def.interfaceDescriptors.any { implementsAction(it) })
            visiting.remove(descriptor)
            memo[descriptor] = matches
            return matches
        }

        val matches = mutableListOf<String>()
        for ((descriptor, def) in classDefs) {
            val nonConcrete =
                (def.accessFlags and (ACC_INTERFACE or ACC_ABSTRACT or ACC_SYNTHETIC)) != 0
            if (!nonConcrete && implementsAction(descriptor)) {
                matches += descriptor
            }
        }
        return matches
    }

    internal fun isConcreteBackupAction(className: String, loaders: List<ClassLoader>): Boolean {
        for (loader in loaders) {
            val isConcrete =
                try {
                    val cls = Class.forName(className, false, loader)
                    BackupDeviceAction::class.java.isAssignableFrom(cls) &&
                        !cls.isInterface &&
                        !Modifier.isAbstract(cls.modifiers) &&
                        !cls.isAnonymousClass &&
                        !cls.isLocalClass &&
                        !cls.isSynthetic &&
                        (!cls.isMemberClass || Modifier.isStatic(cls.modifiers)) &&
                        hasNoArgConstructor(cls)
                } catch (_: Throwable) {
                    false
                }
            if (isConcrete) return true
        }
        return false
    }

    private fun hasNoArgConstructor(cls: Class<*>): Boolean =
        try {
            cls.getDeclaredConstructor()
            true
        } catch (_: NoSuchMethodException) {
            false
        }

    private fun descriptorToClassName(descriptor: String): String? {
        if (descriptor.length < 3 || !descriptor.startsWith('L') || !descriptor.endsWith(';')) {
            return null
        }
        return descriptor.substring(1, descriptor.length - 1).replace('/', '.')
    }

    private fun formatCappedList(sorted: List<String>, maxChars: Int): String {
        val sb = StringBuilder()
        for ((index, name) in sorted.withIndex()) {
            val remainingAfterThis = sorted.size - index - 1
            val separator = if (index == 0) "" else ", "
            val reserveForSuffix =
                if (remainingAfterThis > 0) ", ... ($remainingAfterThis more)".length else 0
            if (sb.length + separator.length + name.length + reserveForSuffix > maxChars) {
                val omitted = sorted.size - index
                if (sb.isEmpty()) {
                    return truncated(name, maxChars)
                }
                sb.append(", ... (").append(omitted).append(" more)")
                return sb.toString()
            }
            sb.append(separator).append(name)
        }
        return sb.toString()
    }

    private fun hasRange(bytes: ByteArray, offset: Int, length: Long): Boolean =
        offset >= 0 && length >= 0 && offset.toLong() + length <= bytes.size.toLong()

    private fun readIntLE(bytes: ByteArray, offset: Int): Int =
        (bytes[offset].toInt() and 0xFF) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 8) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 3].toInt() and 0xFF) shl 24)

    private fun readUShortLE(bytes: ByteArray, offset: Int): Int =
        (bytes[offset].toInt() and 0xFF) or ((bytes[offset + 1].toInt() and 0xFF) shl 8)

    private fun readMutf8String(bytes: ByteArray, offset: Int): String? {
        if (offset < 0 || offset >= bytes.size) return null
        var pos = offset
        // Skip ULEB128 utf16_size (up to 5 bytes).
        var ulebBytes = 0
        while (pos < bytes.size && ulebBytes < 5) {
            val b = bytes[pos++].toInt() and 0xFF
            ulebBytes++
            if ((b and 0x80) == 0) break
        }
        val start = pos
        while (pos < bytes.size && bytes[pos] != 0.toByte()) {
            pos++
        }
        if (pos >= bytes.size) return null
        return String(bytes, start, pos - start, Charsets.UTF_8)
    }
}
