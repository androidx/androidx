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

import androidx.compose.remote.generator.codegen.KotlinGenerator
import androidx.compose.remote.generator.codegen.KotlinValidatorTablesGenerator
import androidx.kruth.assertThat
import java.io.StringReader
import org.junit.Assert.assertThrows
import org.junit.Test

class KotlinValidatorTablesGeneratorTest {

    private fun loadBundledSchemaJson(): String {
        val stream =
            requireNotNull(javaClass.classLoader.getResourceAsStream("schema/operations.json")) {
                "Missing bundled schema/operations.json"
            }
        return stream.bufferedReader().use { it.readText() }
    }

    private fun loadBundledSchema(): OperationSchema =
        JsonSchemaParser.parse(StringReader(loadBundledSchemaJson()))

    private fun parseMutatedSchema(mutator: (MutableJsonObject) -> Unit): OperationSchema {
        val root = MutableJsonObject.parse(loadBundledSchemaJson())
        mutator(root)
        return JsonSchemaParser.parse(StringReader(root.toString()))
    }

    private fun findOpJson(root: MutableJsonObject, name: String): MutableJsonObject {
        val ops = root.getArray("operations")
        for (i in 0 until ops.length()) {
            val op = ops.getObject(i)
            if (op.getString("name") == name) return op
        }
        error("Operation '$name' not found in operations.json")
    }

    private fun mutateTagBits(
        mutator: (MutableJsonObject, MutableJsonObject) -> Unit
    ): OperationSchema = parseMutatedSchema { root ->
        val tagFields = root.getObject("structs").getObject("HeaderProperty").getArray("fields")
        val bits = tagFields.getObject(0).getArray("bits")
        mutator(bits.getObject(0), bits.getObject(1))
    }

    private fun mutateKeyEnum(mutator: (MutableJsonObject) -> Unit): OperationSchema =
        parseMutatedSchema { root ->
            val tagFields = root.getObject("structs").getObject("HeaderProperty").getArray("fields")
            val keyBit = tagFields.getObject(0).getArray("bits").getObject(0)
            mutator(keyBit.getObject("enum"))
        }

    @Test
    fun generateValidatorOpCodes_emitsAllDeclaredAndReservedOpcodesSortedAndInternal() {
        val schema = loadBundledSchema()
        val opCodes = KotlinGenerator(schema).generateValidatorOpCodes()

        assertThat(opCodes).contains("internal object OpCodes")
        assertThat(opCodes).doesNotContain("public object")
        assertThat(opCodes).contains("const val COUNT: Int = 256")
        assertThat(opCodes).contains("private val NAMES: Array<String?>")
        assertThat(opCodes).contains("val ALL: Set<Int>")
        assertThat(opCodes).contains("fun nameOf(opcode: Int): String")

        val expectedEntries =
            (schema.operations.map { it.id to it.resolvedOpCodeName } +
                    schema.reservedOpcodes.map { it.id to it.opCodeName })
                .sortedBy { it.first }
        val lines = opCodes.lines().map { it.trim() }
        var previousLine = -1
        for ((id, name) in expectedEntries) {
            val decl = "public const val $name: Int = $id"
            val lineIdx = lines.indexOf(decl)
            assertThat(lineIdx).isGreaterThan(previousLine)
            previousLine = lineIdx
            assertThat(lines).contains("names[$name] = \"$name\"")
        }
    }

    @Test
    fun generateValidatorOpCodes_rejectsOutOfRangeOpcodeId() {
        val outOfRange = parseMutatedSchema { root ->
            findOpJson(root, "Header").put("id", 256)
        }
        val ex =
            assertThrows(IllegalStateException::class.java) {
                KotlinValidatorTablesGenerator(outOfRange).generateOpCodes()
            }
        assertThat(ex.message).contains("out-of-range id 256")
    }

    @Test
    fun generateValidatorOpCodes_rejectsDuplicateOpcodeId() {
        val dupId = parseMutatedSchema { root ->
            root
                .getArray("reservedOpcodes")
                .put(
                    MutableJsonObject()
                        .put("id", 0)
                        .put("name", "DupHeader")
                        .put("opCodeName", "DUP_HEADER")
                        .put("description", "duplicate")
                )
        }
        val ex =
            assertThrows(IllegalStateException::class.java) {
                KotlinValidatorTablesGenerator(dupId).generateOpCodes()
            }
        assertThat(ex.message).contains("Duplicate opcode id 0")
    }

    @Test
    fun generateValidatorOpCodes_rejectsDuplicateOpcodeName() {
        val bundled = loadBundledSchema()
        val usedIds =
            (bundled.operations.map { it.id } + bundled.reservedOpcodes.map { it.id }).toSet()
        val freeId = (0 until 256).first { it !in usedIds }
        val dupName = parseMutatedSchema { root ->
            root
                .getArray("reservedOpcodes")
                .put(
                    MutableJsonObject()
                        .put("id", freeId)
                        .put("name", "DupHeaderName")
                        .put("opCodeName", "HEADER")
                        .put("description", "duplicate name")
                )
        }
        val ex =
            assertThrows(IllegalStateException::class.java) {
                KotlinValidatorTablesGenerator(dupName).generateOpCodes()
            }
        assertThat(ex.message).contains("Duplicate opcode name 'HEADER'")
    }

    @Test
    fun generateValidatorHeaderTags_emitsHeaderDataTypesAndTagEntries() {
        val schema = loadBundledSchema()
        val headerTags = KotlinGenerator(schema).generateValidatorHeaderTags()

        assertThat(headerTags).contains("internal enum class HeaderDataType(public val code: Int)")
        assertThat(headerTags).contains("INT(0),")
        assertThat(headerTags).contains("FLOAT(1),")
        assertThat(headerTags).contains("LONG(2),")
        assertThat(headerTags).contains("STRING(3);")
        assertThat(headerTags).contains("internal enum class HeaderTag(")

        val headerStruct = schema.structs["HeaderProperty"]!!
        val tagKeyEnum =
            headerStruct.fields
                .first { it.name == "tag" }
                .bits!!
                .first { it.name == "key" }
                .enumValues!!
        assertThat(tagKeyEnum).isNotEmpty()
        for ((tagName, key) in tagKeyEnum) {
            val expectedType = schema.headerTagExpectedTypes[tagName]
            val typePattern =
                if (expectedType != null) """HeaderDataType\.${Regex.escape(expectedType)}"""
                else "null"
            val entryPattern =
                Regex("""(?m)^\s*${Regex.escape(tagName)}\(\s*$key,\s*$typePattern(?:\s*\)|\s*,)""")
            assertThat(entryPattern.containsMatchIn(headerTags)).isTrue()
        }

        assertThat(headerTags).contains("DEBUG(16, HeaderDataType.INT)")
        assertThat(headerTags).contains("COMPRESS(")
        assertThat(headerTags).contains("0 = COMPRESSION_NONE, 1 = COMPRESSION_DEFLATE")
        assertThat(headerTags)
            .contains(
                "FEATURE_UNIFIED_POINTER_INPUT(33, HeaderDataType.INT, ValueDomain.range(0..1))"
            )
    }

    @Test
    fun generateValidatorHeaderTags_emitsHeaderWireConstants() {
        val headerTags = KotlinGenerator(loadBundledSchema()).generateValidatorHeaderTags()

        assertThat(headerTags).contains("internal object HeaderWire")
        assertThat(headerTags).contains("const val MAGIC: Int = 0x48C0000")
        assertThat(headerTags).contains("const val TAG_KEY_MASK: Int = 0x3F")
        assertThat(headerTags).contains("const val COMPRESSED_STREAM_MARKER: Int = 119")
        assertThat(headerTags).contains("const val MEASURE_VERSION_LEGACY: Int = 0")
        assertThat(headerTags).contains("const val MEASURE_VERSION_ENFORCE_CONSTRAINTS: Int = 4")
        assertThat(headerTags).contains("const val MEASURE_VERSION_COMPOSITIONAL: Int = 5")
    }

    @Test
    fun generateValidatorHeaderTags_emitsNullExpectedTypeWhenUnmapped() {
        val unmappedExpectedSchema = parseMutatedSchema { root ->
            root.getObject("headerTagExpectedTypes").remove("DEBUG")
        }
        val headerTags = KotlinValidatorTablesGenerator(unmappedExpectedSchema).generateHeaderTags()
        assertThat(headerTags).contains("DEBUG(16, null),")
    }

    @Test
    fun generateValidatorHeaderTags_rejectsUnmappedExpectedType() {
        val badExpected = parseMutatedSchema { root ->
            root.getObject("headerTagExpectedTypes").put("NO_SUCH_TAG", "INT")
        }
        val ex =
            assertThrows(IllegalStateException::class.java) {
                KotlinValidatorTablesGenerator(badExpected).generateHeaderTags()
            }
        assertThat(ex.message).contains("NO_SUCH_TAG")
    }

    @Test
    fun generateValidatorHeaderTags_rejectsUnmappedDomainKey() {
        val badDomain = parseMutatedSchema { root ->
            root
                .getObject("headerTagDomains")
                .put("BOGUS_DOMAIN_TAG", MutableJsonObject().put("range", "0..1"))
        }
        val ex =
            assertThrows(IllegalStateException::class.java) {
                KotlinValidatorTablesGenerator(badDomain).generateHeaderTags()
            }
        assertThat(ex.message).contains("BOGUS_DOMAIN_TAG")
    }

    @Test
    fun generateValidatorHeaderTags_escapesControlCharsInDomainNotes() {
        val escapedNoteSchema = parseMutatedSchema { root ->
            root
                .getObject("headerTagDomains")
                .getObject("DOC_SCROLL")
                .put("note", "line1\nline2\t\"quoted\"\r\$var")
        }
        val escapedHeaderTags =
            KotlinValidatorTablesGenerator(escapedNoteSchema).generateHeaderTags()
        assertThat(escapedHeaderTags).contains("line1\\nline2\\t\\\"quoted\\\"\\r\\\$var")
    }

    @Test
    fun generateValidatorHeaderTags_derivesTagBitMasksFromSchema() {
        val customHeaderTagSchema = mutateTagBits { keyBit, dataTypeBit ->
            keyBit.put("range", "0..7")
            dataTypeBit.put("range", "12..15")
        }
        val customHeaderTags =
            KotlinValidatorTablesGenerator(customHeaderTagSchema).generateHeaderTags()
        assertThat(customHeaderTags).contains("const val TAG_KEY_MASK: Int = 0xFF")
        assertThat(customHeaderTags).contains("const val TAG_TYPE_SHIFT: Int = 12")
        assertThat(customHeaderTags).contains("const val TAG_RESERVED_MASK: Int = 0xF00")
    }

    @Test
    fun generateValidatorHeaderTags_rejectsMissingDataTypeBitfield() {
        val missingDataTypeBitSchema = parseMutatedSchema { root ->
            val tagFields = root.getObject("structs").getObject("HeaderProperty").getArray("fields")
            tagFields.getObject(0).getArray("bits").remove(1)
        }
        val ex =
            assertThrows(IllegalStateException::class.java) {
                KotlinValidatorTablesGenerator(missingDataTypeBitSchema).generateHeaderTags()
            }
        assertThat(ex.message).contains("HeaderProperty.tag.dataType")
    }

    @Test
    fun formatValueDomain_formatsFloatBitsDomains() {
        assertThat(
                KotlinValidatorTablesGenerator.formatValueDomain(
                    SchemaValueDomain(floatBits = "NUMBERS")
                )
            )
            .isEqualTo("ValueDomain.everyNumber()")
        assertThat(
                KotlinValidatorTablesGenerator.formatValueDomain(
                    SchemaValueDomain(floatBits = "VARIABLES", note = "vars only")
                )
            )
            .isEqualTo("ValueDomain.everyVariable().because(\"vars only\")")
    }

    @Test
    fun formatValueDomain_formatsRangeWithAdditionalValues() {
        assertThat(
                KotlinValidatorTablesGenerator.formatValueDomain(
                    SchemaValueDomain(rangeStart = 0, rangeEnd = 3, values = listOf(2048, -1))
                )
            )
            .isEqualTo("ValueDomain.range(0..3).and(0x800, -1)")
    }

    @Test
    fun formatValueDomain_formatsSpecialIntegerLiterals() {
        assertThat(
                KotlinValidatorTablesGenerator.formatValueDomain(
                    SchemaValueDomain(
                        values =
                            listOf(
                                KotlinValidatorTablesGenerator.CANONICAL_NAN_BITS,
                                Int.MIN_VALUE,
                                -0x100,
                                5,
                            )
                    )
                )
            )
            .isEqualTo(
                "ValueDomain.of(WireIds.CANONICAL_NAN, Int.MIN_VALUE, 0xFFFFFF00.toInt(), 5)"
            )
    }

    @Test
    fun kotlinStringLiteral_escapesBackslashAndControlChars() {
        assertThat(KotlinValidatorTablesGenerator.kotlinStringLiteral("a\\b\u0007c"))
            .isEqualTo("\"a\\\\b\\u0007c\"")
    }

    @Test
    fun generateValidatorHeaderTags_rejectsNonZeroBasedKeyBitfield() {
        val shiftedKey = mutateTagBits { keyBit, _ -> keyBit.put("range", "1..6") }
        val ex =
            assertThrows(IllegalStateException::class.java) {
                KotlinValidatorTablesGenerator(shiftedKey).generateHeaderTags()
            }
        assertThat(ex.message).contains("HeaderProperty.tag.key")
    }

    @Test
    fun generateValidatorHeaderTags_rejectsKeyBitfieldExceedingShortWidth() {
        val wideKey = mutateTagBits { keyBit, _ -> keyBit.put("range", "0..16") }
        val ex =
            assertThrows(IllegalStateException::class.java) {
                KotlinValidatorTablesGenerator(wideKey).generateHeaderTags()
            }
        assertThat(ex.message).contains("HeaderProperty.tag.key")
    }

    @Test
    fun generateValidatorHeaderTags_rejectsDataTypeBitfieldExceedingShortWidth() {
        val wideDataType = mutateTagBits { _, dataTypeBit -> dataTypeBit.put("range", "12..16") }
        val ex =
            assertThrows(IllegalStateException::class.java) {
                KotlinValidatorTablesGenerator(wideDataType).generateHeaderTags()
            }
        assertThat(ex.message).contains("HeaderProperty.tag.dataType")
    }

    @Test
    fun generateValidatorHeaderTags_rejectsInvertedDataTypeBitfield() {
        val invertedDataType = mutateTagBits { _, dataTypeBit ->
            dataTypeBit.put("range", "15..12")
        }
        val ex =
            assertThrows(IllegalStateException::class.java) {
                KotlinValidatorTablesGenerator(invertedDataType).generateHeaderTags()
            }
        assertThat(ex.message).contains("HeaderProperty.tag.dataType")
    }

    @Test
    fun generateValidatorHeaderTags_rejectsOverlappingTagBitfields() {
        val overlapping = mutateTagBits { keyBit, dataTypeBit ->
            keyBit.put("range", "0..7")
            dataTypeBit.put("range", "7..10")
        }
        val ex =
            assertThrows(IllegalStateException::class.java) {
                KotlinValidatorTablesGenerator(overlapping).generateHeaderTags()
            }
        assertThat(ex.message).contains("must not overlap")
    }

    @Test
    fun generateValidatorHeaderTags_rejectsDuplicateTagKey() {
        val duplicateKey = mutateKeyEnum { keyEnum -> keyEnum.put("DUP_DEBUG", 16) }
        val ex =
            assertThrows(IllegalStateException::class.java) {
                KotlinValidatorTablesGenerator(duplicateKey).generateHeaderTags()
            }
        assertThat(ex.message).contains("Duplicate HeaderProperty.tag.key value 16")
    }

    @Test
    fun generateValidatorHeaderTags_rejectsTagKeyExceedingMask() {
        val tooLargeKey = mutateKeyEnum { keyEnum -> keyEnum.put("TOO_LARGE", 64) }
        val ex =
            assertThrows(IllegalStateException::class.java) {
                KotlinValidatorTablesGenerator(tooLargeKey).generateHeaderTags()
            }
        assertThat(ex.message).contains("out-of-range key 64")
    }

    @Test
    fun generateValidatorHeaderTags_rejectsNegativeTagKey() {
        val negativeKey = mutateKeyEnum { keyEnum -> keyEnum.put("NEG_KEY", -1) }
        val ex =
            assertThrows(IllegalStateException::class.java) {
                KotlinValidatorTablesGenerator(negativeKey).generateHeaderTags()
            }
        assertThat(ex.message).contains("out-of-range key -1")
    }

    @Test
    fun formatValueDomain_rejectsUnknownFloatBits() {
        val ex =
            assertThrows(IllegalStateException::class.java) {
                KotlinValidatorTablesGenerator.formatValueDomain(
                    SchemaValueDomain(floatBits = "BOTH")
                )
            }
        assertThat(ex.message).contains("Unsupported ValueDomain floatBits 'BOTH'")
    }

    @Test
    fun formatValueDomain_rejectsFloatBitsCombinedWithRange() {
        val ex =
            assertThrows(IllegalStateException::class.java) {
                KotlinValidatorTablesGenerator.formatValueDomain(
                    SchemaValueDomain(floatBits = "NUMBERS", rangeStart = 0, rangeEnd = 1)
                )
            }
        assertThat(ex.message).contains("cannot also specify range or values")
    }

    @Test
    fun formatValueDomain_rejectsFloatBitsCombinedWithValues() {
        val ex =
            assertThrows(IllegalStateException::class.java) {
                KotlinValidatorTablesGenerator.formatValueDomain(
                    SchemaValueDomain(floatBits = "VARIABLES", values = listOf(1))
                )
            }
        assertThat(ex.message).contains("cannot also specify range or values")
    }

    @Test
    fun formatValueDomain_rejectsEmptyDomain() {
        val ex =
            assertThrows(IllegalStateException::class.java) {
                KotlinValidatorTablesGenerator.formatValueDomain(SchemaValueDomain())
            }
        assertThat(ex.message).contains("must specify floatBits, a range")
    }
}
