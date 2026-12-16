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

    private fun findFieldJson(op: MutableJsonObject, name: String): MutableJsonObject {
        val fields = op.getArray("fields")
        for (i in 0 until fields.length()) {
            val f = fields.getObject(i)
            if (f.getString("name") == name) return f
        }
        error("Field '$name' not found on '${op.getString("name")}'")
    }

    private fun nextFreeOpId(): Int {
        val bundled = loadBundledSchema()
        val usedIds =
            (bundled.operations.map { it.id } + bundled.reservedOpcodes.map { it.id }).toSet()
        return (0 until 256).first { it !in usedIds }
    }

    private fun fieldJson(
        name: String,
        type: String,
        lengthType: String? = null,
        presentIf: String? = null,
        validation: MutableJsonObject? = null,
    ): MutableJsonObject =
        MutableJsonObject().put("name", name).put("type", type).put("description", "").apply {
            if (lengthType != null) put("lengthType", lengthType)
            if (presentIf != null) put("presentIf", presentIf)
            if (validation != null) put("validation", validation)
        }

    private fun syntheticOpJson(
        name: String,
        opCodeName: String,
        fields: MutableJsonArray = MutableJsonArray(),
        category: String = "Data Operations",
    ): MutableJsonObject =
        MutableJsonObject()
            .put("id", nextFreeOpId())
            .put("name", name)
            .put("opCodeName", opCodeName)
            .put("category", category)
            .put("description", "synthetic test op")
            .put("fields", fields)

    private fun assertOperationTableFailure(
        vararg expectedMessages: String,
        mutator: (MutableJsonObject) -> Unit,
    ) {
        val mutated = parseMutatedSchema(mutator)
        val ex =
            assertThrows(IllegalStateException::class.java) {
                KotlinValidatorTablesGenerator(mutated).generateOperationTable()
            }
        for (expected in expectedMessages) {
            assertThat(ex.message).contains(expected)
        }
    }

    private fun extractOperationBlock(opTable: String, opCodeName: String): String {
        val pattern =
            """(?:operation|container)\(\s*OpCodes\.${Regex.escape(opCodeName)},""" +
                """\s*"[^"]*"\s*\)\s*\{"""
        val match = Regex(pattern).find(opTable)
        assertThat(match).isNotNull()
        val startIdx = match!!.range.first
        val openBrace = match.range.last
        var depth = 0
        var inString = false
        var escaped = false
        for (i in openBrace until opTable.length) {
            val ch = opTable[i]
            if (inString) {
                if (escaped) {
                    escaped = false
                } else if (ch == '\\') {
                    escaped = true
                } else if (ch == '"') {
                    inString = false
                }
                continue
            }
            when (ch) {
                '"' -> inString = true
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) {
                        return opTable.substring(startIdx, i + 1)
                    }
                }
            }
        }
        error("Unterminated operation block for OpCodes.$opCodeName")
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

    @Test
    fun generateValidatorOperationTable_emitsAllDeclaredOperationsAndKeyPatterns() {
        val schema = loadBundledSchema()
        val opTable = KotlinGenerator(schema).generateValidatorOperationTable()

        assertThat(opTable).contains("internal val GENERATED_OPERATIONS: List<OperationSpec>")
        for (op in schema.operations) {
            assertThat(opTable).contains("OpCodes.${op.resolvedOpCodeName},")
        }
        assertThat(opTable)
            .contains("operation(OpCodes.CONTAINER_END, \"ContainerEnd\", ContainerRole.END)")
        assertThat(opTable).contains("NestedContent.PAINT_BUNDLE")
        assertThat(opTable).contains("NestedContent.SKIPPED_OPERATIONS")
        assertThat(opTable).contains("NestedContent.PATTERN_BODY")
        assertThat(opTable).contains("NestedContent.MATRIX_EXPRESSION")
        assertThat(opTable).contains("LimitKey.BINARY_DATA_BYTES")
        assertThat(opTable).contains("LimitKey.FONT_AXES")
        assertThat(opTable).contains("ValueDomain.range(1..5)")
        assertThat(opTable).contains("minimumLength = ")
        assertThat(opTable).contains("tooShortNote =")
        assertThat(opTable).contains("longOrId(")
        assertThat(opTable).contains("ownId")
        assertThat(opTable).contains("SIGNED_SHORT_COUNT")
        assertThat(opTable).doesNotContain("!((")
    }

    @Test
    fun generateValidatorOperationTable_skipConsumesSkipLengthPrefix() {
        val opTable = KotlinGenerator(loadBundledSchema()).generateValidatorOperationTable()
        val skipSection = extractOperationBlock(opTable, "SKIP")
        assertThat(skipSection).doesNotContain("\"skipLength\"")
        assertThat(skipSection).contains("bytes(\"skippedBytes\"")
    }

    @Test
    fun generateOperationTable_rejectsUnmappedJavaLimit() {
        assertOperationTableFailure("Unmapped javaLimit 'Limits.MAX_NONEXISTENT_LIMIT'") { root ->
            val dataField = findFieldJson(findOpJson(root, "BinaryData"), "data")
            dataField.put("javaLimit", "Limits.MAX_NONEXISTENT_LIMIT")
            dataField.remove("validation")
        }
    }

    @Test
    fun generateOperationTable_usesMustBeZeroBitsFallbackAndFloatBitsDomains() {
        val schema = parseMutatedSchema { root ->
            val op = findOpJson(root, "AnimationSpec")
            val easingField = findFieldJson(op, "motionEasingType")
            easingField.put("mustBeZeroBits", "8..15")
            easingField.optObject("validation")?.remove("reservedMask")
            findFieldJson(op, "motionDuration")
                .put(
                    "validation",
                    MutableJsonObject()
                        .put("domain", MutableJsonObject().put("floatBits", "NUMBERS")),
                )
            findFieldJson(op, "visibilityDuration")
                .put(
                    "validation",
                    MutableJsonObject()
                        .put("domain", MutableJsonObject().put("floatBits", "VARIABLES")),
                )
        }
        val opTable = KotlinValidatorTablesGenerator(schema).generateOperationTable()
        assertThat(opTable).contains("reservedMask = 0xFF00")
        assertThat(opTable).contains("ValueDomain.everyNumber()")
        assertThat(opTable).contains("ValueDomain.everyVariable()")
    }

    @Test
    fun generateOperationTable_emitsSyntheticSparseParametersWithIntCountAndKey() {
        val schema = parseMutatedSchema { root ->
            val sparseOp =
                syntheticOpJson(
                        name = "SyntheticSparseOp",
                        opCodeName = "SYNTHETIC_SPARSE_OP",
                        category = "Miscellaneous Operations",
                    )
                    .put("sparseCountType", "int")
                    .put("sparseKeyType", "int")
                    .put(
                        "sparseParameters",
                        MutableJsonArray()
                            .put(
                                MutableJsonObject()
                                    .put("id", 1)
                                    .put("name", "plainFloat")
                                    .put("type", "float")
                            )
                            .put(
                                MutableJsonObject()
                                    .put("id", 3)
                                    .put("name", "dynFloat")
                                    .put("type", "float_or_id")
                            )
                            .put(
                                MutableJsonObject()
                                    .put("id", 5)
                                    .put("name", "id")
                                    .put("type", "int")
                                    .put("role", "idRef")
                                    .put("idKind", "text")
                            )
                            .put(
                                MutableJsonObject()
                                    .put("id", 7)
                                    .put("name", "ignoredRole")
                                    .put("type", "int")
                                    .put("role", "idRef")
                                    .put("idKind", "text")
                                    .put(
                                        "validation",
                                        MutableJsonObject()
                                            .put("idUse", MutableJsonObject().put("role", "NONE")),
                                    )
                            )
                            .put(
                                MutableJsonObject()
                                    .put("id", 9)
                                    .put("name", "unboundedInts")
                                    .put("type", "int[]")
                                    .put("validation", MutableJsonObject().put("limit", "NONE"))
                            ),
                    )
            root.getArray("operations").put(sparseOp)
        }
        val sparseSection =
            extractOperationBlock(
                KotlinValidatorTablesGenerator(schema).generateOperationTable(),
                "SYNTHETIC_SPARSE_OP",
            )
        assertThat(sparseSection).contains("count = INT_COUNT")
        assertThat(sparseSection)
            .contains("int(\"id\", requiredValues = ValueDomain.of(1, 3, 5, 7, 9))")
        assertThat(sparseSection).contains("name = \"ownId\"")
        assertThat(sparseSection)
            .contains("float(\"rawFloatValue\", presentIf = whenEquals(\"id\", 1))")
        assertThat(sparseSection)
            .contains("floatOrId(\"floatValue\", presentIf = whenEquals(\"id\", 3))")
        assertThat(sparseSection).contains("int(\"intValue\", presentIf = whenEquals(\"id\", 7))")
        assertThat(sparseSection).contains("name = \"unboundedInts\"")
        assertThat(sparseSection).contains("limit = null")
        assertThat(sparseSection).contains("count = SHORT_COUNT")
        assertThat(sparseSection).doesNotContain("LimitKey.NONE")
    }

    @Test
    fun generateOperationTable_rejectsUnsupportedSparseKeyTypes() {
        for (badKeyType in listOf("short", "ushort")) {
            assertOperationTableFailure("Unsupported sparseKeyType '$badKeyType'") { root ->
                findOpJson(root, "CoreText").put("sparseKeyType", badKeyType)
            }
        }
    }

    @Test
    fun generateOperationTable_rejectsDefinesWithMultipleAbsentValues() {
        assertOperationTableFailure("DEFINES supports at most 1 absent value") { root ->
            findFieldJson(findOpJson(root, "FloatConstant"), "id")
                .put(
                    "validation",
                    MutableJsonObject()
                        .put(
                            "idUse",
                            MutableJsonObject()
                                .put("role", "DEFINES")
                                .put("kind", "FLOAT")
                                .put("absentValues", MutableJsonArray().put(0).put(-1)),
                        ),
                )
        }
    }

    @Test
    fun generateOperationTable_rejectsUnknownFieldInPresentIfChains() {
        for (expr in
            listOf(
                "noSuchField == 1 || noSuchField == 2",
                "noSuchField != 1 && noSuchField != 2",
            )) {
            assertOperationTableFailure("noSuchField") { root ->
                findFieldJson(findOpJson(root, "FloatConstant"), "value").put("presentIf", expr)
            }
        }
    }

    @Test
    fun generateOperationTable_rejectsNonScalarFieldInPresentIf() {
        assertOperationTableFailure("ids") { root ->
            findOpJson(root, "IdListData")
                .getArray("fields")
                .put(fieldJson("trailing", "int", presentIf = "ids == 1"))
        }
    }

    @Test
    fun generateOperationTable_rejectsForwardReferenceInPresentIf() {
        assertOperationTableFailure("value") { root ->
            findFieldJson(findOpJson(root, "FloatConstant"), "id").put("presentIf", "value == 1")
        }
    }

    @Test
    fun generateOperationTable_rejectsUnknownFieldInIdUseOnlyIf() {
        assertOperationTableFailure("noSuchField") { root ->
            findFieldJson(findOpJson(root, "FloatConstant"), "id")
                .put(
                    "validation",
                    MutableJsonObject()
                        .put(
                            "idUse",
                            MutableJsonObject()
                                .put("role", "DEFINES")
                                .put("kind", "FLOAT")
                                .put("onlyIf", "noSuchField == 1"),
                        ),
                )
        }
    }

    @Test
    fun generateOperationTable_rejectsUnknownCountFromField() {
        assertOperationTableFailure("missingLen") { root ->
            val idsField = findFieldJson(findOpJson(root, "IdListData"), "ids")
            idsField.remove("lengthType")
            idsField.put("countFrom", "missingLen")
        }
    }

    @Test
    fun generateOperationTable_rejectsForwardCountFromField() {
        assertOperationTableFailure("lateLen") { root ->
            val op = findOpJson(root, "IdListData")
            op.getArray("fields").put(fieldJson("lateLen", "int"))
            val idsField = findFieldJson(op, "ids")
            idsField.remove("lengthType")
            idsField.put("countFrom", "lateLen")
        }
    }

    @Test
    fun generateOperationTable_rejectsDuplicateSparseParameterIds() {
        assertOperationTableFailure("Duplicate sparse parameter IDs") { root ->
            val params = findOpJson(root, "CoreText").getArray("sparseParameters")
            params.put(
                MutableJsonObject()
                    .put("id", params.getObject(0).getInt("id"))
                    .put("name", "dupParam")
                    .put("type", "int")
            )
        }
    }

    @Test
    fun generateOperationTable_mapsArrayLengthPrefixDefaultsAndTypes() {
        val schema = parseMutatedSchema { root ->
            root
                .getArray("operations")
                .put(
                    syntheticOpJson(
                        name = "SyntheticLengthsOp",
                        opCodeName = "SYNTHETIC_LENGTHS_OP",
                        fields =
                            MutableJsonArray()
                                .put(fieldJson("defaultArr", "int[]"))
                                .put(fieldJson("shortArr", "int[]", lengthType = "short"))
                                .put(fieldJson("ushortArr", "int[]", lengthType = "ushort"))
                                .put(fieldJson("ubyteArr", "int[]", lengthType = "ubyte")),
                    )
                )
        }
        val lengthSection =
            extractOperationBlock(
                KotlinValidatorTablesGenerator(schema).generateOperationTable(),
                "SYNTHETIC_LENGTHS_OP",
            )
        assertThat(lengthSection)
            .containsMatch(
                Regex(
                    """name = "defaultArr",\s*element = WireType\.INT,""" +
                        """\s*limit = null,\s*count = SIGNED_SHORT_COUNT"""
                )
            )
        assertThat(lengthSection)
            .containsMatch(
                Regex(
                    """name = "shortArr",\s*element = WireType\.INT,""" +
                        """\s*limit = null,\s*count = SIGNED_SHORT_COUNT"""
                )
            )
        assertThat(lengthSection)
            .containsMatch(
                Regex(
                    """name = "ushortArr",\s*element = WireType\.INT,""" +
                        """\s*limit = null,\s*count = SHORT_COUNT"""
                )
            )
        assertThat(lengthSection)
            .containsMatch(
                Regex(
                    """name = "ubyteArr",\s*element = WireType\.INT,""" +
                        """\s*limit = null,\s*count = CountSource\.Prefix\(WireType\.BYTE\)"""
                )
            )
    }

    @Test
    fun generateOperationTable_rejectsSignedByteArrayLengthType() {
        assertOperationTableFailure("Unsupported lengthType 'byte'") { root ->
            findFieldJson(findOpJson(root, "IdListData"), "ids").put("lengthType", "byte")
        }
    }

    @Test
    fun generateOperationTable_rejectsSignedLengthOnNonShortArrays() {
        for (badLenType in listOf("int", "ushort")) {
            assertOperationTableFailure("requires lengthType 'short'") { root ->
                val idsField = findFieldJson(findOpJson(root, "IdListData"), "ids")
                idsField.put("lengthType", badLenType)
                val validation = idsField.optObject("validation") ?: MutableJsonObject()
                validation.put("signedLength", true)
                idsField.put("validation", validation)
            }
        }
    }

    @Test
    fun generateOperationTable_rejectsBytesCountFromOutsideConditionalSkip() {
        assertOperationTableFailure("countFrom='id'", "unsupported outside conditionalSkip") { root
            ->
            findFieldJson(findOpJson(root, "BinaryData"), "data").put("countFrom", "id")
        }
    }

    @Test
    fun generateOperationTable_rejectsBytesNonIntLengthType() {
        assertOperationTableFailure("lengthType='ushort'") { root ->
            findFieldJson(findOpJson(root, "BinaryData"), "data").put("lengthType", "ushort")
        }
    }

    @Test
    fun generateOperationTable_rejectsSkipBytesWithWrongOrMissingCountFrom() {
        assertOperationTableFailure("countFrom='skipLength'") { root ->
            findFieldJson(findOpJson(root, "Skip"), "skippedBytes").put("countFrom", "value")
        }
        assertOperationTableFailure("countFrom='skipLength'") { root ->
            findFieldJson(findOpJson(root, "Skip"), "skippedBytes").remove("countFrom")
        }
    }

    @Test
    fun generateOperationTable_rejectsSkipWithReorderedSkipLength() {
        assertOperationTableFailure("must immediately precede") { root ->
            val fields = findOpJson(root, "Skip").getArray("fields")
            val valueField = fields.getObject(1)
            val skipLengthField = fields.getObject(2)
            fields.put(1, skipLengthField)
            fields.put(2, valueField)
        }
    }

    @Test
    fun generateOperationTable_rejectsSkipWithNonIntSkipLength() {
        assertOperationTableFailure("unconditional 4-byte int") { root ->
            findFieldJson(findOpJson(root, "Skip"), "skipLength").put("type", "short")
        }
    }

    @Test
    fun generateOperationTable_rejectsLongCountFromField() {
        assertOperationTableFailure("Unsupported long field 'longLen'") { root ->
            val op = findOpJson(root, "IdListData")
            val fields = op.getArray("fields")
            val newFields = MutableJsonArray().put(fieldJson("longLen", "long"))
            for (i in 0 until fields.length()) {
                val f = fields.getObject(i)
                if (f.getString("name") == "ids") {
                    f.remove("lengthType")
                    f.put("countFrom", "longLen")
                }
                newFields.put(f)
            }
            op.put("fields", newFields)
        }
    }

    @Test
    fun generateOperationTable_rejectsSignedBitfieldCountFrom() {
        assertOperationTableFailure("Signed bitfield 'version'") { root ->
            findFieldJson(findOpJson(root, "BitmapFontData"), "glyphs").put("countFrom", "version")
        }
    }

    @Test
    fun generateOperationTable_rejectsCountFromCombinedWithSignedLength() {
        assertOperationTableFailure("cannot combine countFrom") { root ->
            val glyphs = findFieldJson(findOpJson(root, "BitmapFontData"), "glyphs")
            val validation = glyphs.optObject("validation") ?: MutableJsonObject()
            validation.put("signedLength", true)
            glyphs.put("validation", validation)
        }
    }

    @Test
    fun generateOperationTable_supportsUbyteAndRejectsSignedByteSparseArrayLength() {
        fun mutateFontAxisLengthType(lengthType: String): (MutableJsonObject) -> Unit = { root ->
            val params = findOpJson(root, "CoreText").getArray("sparseParameters")
            for (i in 0 until params.length()) {
                val sp = params.getObject(i)
                if (sp.getString("name") == "fontAxis") {
                    sp.put("lengthType", lengthType)
                }
            }
        }

        val ubyteSchema = parseMutatedSchema(mutateFontAxisLengthType("ubyte"))
        assertThat(KotlinValidatorTablesGenerator(ubyteSchema).generateOperationTable())
            .contains("count = CountSource.Prefix(WireType.BYTE)")

        assertOperationTableFailure(
            "Unsupported lengthType 'byte'",
            mutator = mutateFontAxisLengthType("byte"),
        )
    }

    @Test
    fun generateOperationTable_inheritsAndCombinesExpandedFieldPresentIf() {
        val payloadExpanded =
            MutableJsonArray()
                .put(MutableJsonObject().put("name", "inheritedField").put("type", "int"))
                .put(
                    MutableJsonObject()
                        .put("name", "combinedField")
                        .put("type", "int")
                        .put("presentIf", "subMode == 3")
                )
        val negPayloadExpanded =
            MutableJsonArray()
                .put(
                    MutableJsonObject()
                        .put("name", "stricterNegField")
                        .put("type", "int")
                        .put("presentIf", "!(hasPayload == 0) && mode == 4")
                )
        val schema = parseMutatedSchema { root ->
            root
                .getArray("operations")
                .put(
                    syntheticOpJson(
                        name = "SyntheticExpandedOp",
                        opCodeName = "SYNTHETIC_EXPANDED_OP",
                        fields =
                            MutableJsonArray()
                                .put(fieldJson("hasPayload", "int"))
                                .put(fieldJson("mode", "int"))
                                .put(fieldJson("subMode", "int"))
                                .put(
                                    fieldJson(
                                        name = "payload",
                                        type = "int",
                                        presentIf = "hasPayload == 1 && mode == 2",
                                        validation =
                                            MutableJsonObject()
                                                .put("expandedFields", payloadExpanded),
                                    )
                                )
                                .put(
                                    fieldJson(
                                        name = "negParentPayload",
                                        type = "int",
                                        presentIf = "!(hasPayload == 0)",
                                        validation =
                                            MutableJsonObject()
                                                .put("expandedFields", negPayloadExpanded),
                                    )
                                ),
                    )
                )
        }
        val expandedSection =
            extractOperationBlock(
                KotlinValidatorTablesGenerator(schema).generateOperationTable(),
                "SYNTHETIC_EXPANDED_OP",
            )
        assertThat(expandedSection)
            .containsMatch(
                Regex(
                    """int\(\s*"inheritedField",\s*presentIf = """ +
                        """!\(whenMaskedNot\("hasPayload", -1, 1\) or """ +
                        """whenMaskedNot\("mode", -1, 2\)\),?\s*\)"""
                )
            )
        assertThat(expandedSection)
            .containsMatch(
                Regex(
                    """int\(\s*"combinedField",\s*presentIf =\s*!\(\s*""" +
                        """whenMaskedNot\("hasPayload", -1, 1\) or\s*""" +
                        """whenMaskedNot\("mode", -1, 2\) or\s*""" +
                        """whenMaskedNot\("subMode", -1, 3\),?\s*\),?\s*\)"""
                )
            )
        assertThat(expandedSection)
            .containsMatch(
                Regex(
                    """int\(\s*"stricterNegField",\s*presentIf = """ +
                        """!\(whenEquals\("hasPayload", 0\) or """ +
                        """whenMaskedNot\("mode", -1, 4\)\),?\s*\)"""
                )
            )
    }

    @Test
    fun generateOperationTable_rejectsNegatedPaintOperationIdAlsoDereferencedBy() {
        assertOperationTableFailure("Cannot combine negated") { root ->
            findFieldJson(findOpJson(root, "DrawBitmapScaled"), "imageId")
                .getObject("validation")
                .put("paintOperationIdAlsoDereferencedBy", "!(scaleType == 1)")
        }
    }

    @Test
    fun generateOperationTable_rejectsMissingOrMalformedIdEncoding() {
        assertOperationTableFailure("Missing idEncoding") { root -> root.remove("idEncoding") }
        assertOperationTableFailure("ptrDereference must be a single-bit mask") { root ->
            root.getObject("idEncoding").put("ptrDereference", 0x3)
        }
        assertOperationTableFailure("valueMask must be a contiguous low-bit mask") { root ->
            root.getObject("idEncoding").put("valueMask", 0x101)
        }
    }

    @Test
    fun generateOperationTable_derivesPaintOperationIdRangesFromCustomIdEncoding() {
        val schema = parseMutatedSchema { root ->
            val enc = root.getObject("idEncoding")
            enc.put("ptrDereference", 0x20000000)
            enc.put("valueMask", 0xFFF)
        }
        val opTable = KotlinValidatorTablesGenerator(schema).generateOperationTable()
        assertThat(opTable).contains("0x20000000")
        assertThat(opTable).contains("bitCount = 12")
        assertThat(opTable).contains("BitRange(\"dereference\", lowBit = 29, bitCount = 1)")
    }

    @Test
    fun generateOperationTable_rejectsInvalidContainerEndAndDuplicateOrOutOfRangeOpcodes() {
        assertOperationTableFailure("cannot set both isContainer and isContainerEnd") { root ->
            findOpJson(root, "ContainerEnd").put("isContainer", true)
        }
        assertOperationTableFailure("must not have fields or sparse parameters") { root ->
            findOpJson(root, "ContainerEnd")
                .put("fields", MutableJsonArray().put(fieldJson("extra", "int")))
        }
        assertOperationTableFailure("out-of-range id 256") { root ->
            findOpJson(root, "Header").put("id", 256)
        }
        assertOperationTableFailure("Duplicate opcode id 0") { root ->
            root.getArray("operations").put(syntheticOpJson("DupZero", "DUP_ZERO").put("id", 0))
        }
    }

    @Test
    fun generateOperationTable_rejectsMalformedConditionalSkipFieldsAndMetadata() {
        assertOperationTableFailure("lengthField 'missingLen' not found") { root ->
            findOpJson(root, "Skip").getObject("conditionalSkip").put("lengthField", "missingLen")
        }
        assertOperationTableFailure("payloadField 'missingPayload' not found") { root ->
            findOpJson(root, "Skip")
                .getObject("conditionalSkip")
                .put("payloadField", "missingPayload")
        }
        assertOperationTableFailure("unconditional 4-byte int field") { root ->
            findFieldJson(findOpJson(root, "Skip"), "skipLength").put("presentIf", "skipType == 1")
        }
        assertOperationTableFailure("unconditional 4-byte int field") { root ->
            findFieldJson(findOpJson(root, "Skip"), "skipLength")
                .put("validation", MutableJsonObject().put("paintOperationIdKind", "BITMAP"))
        }
        assertOperationTableFailure("cannot carry metadata that would be skipped") { root ->
            findFieldJson(findOpJson(root, "Skip"), "skipLength")
                .put(
                    "validation",
                    MutableJsonObject().put("domain", MutableJsonObject().put("range", "0..10")),
                )
        }
        assertOperationTableFailure("must be a bytes field") { root ->
            findFieldJson(findOpJson(root, "Skip"), "skippedBytes").put("type", "int[]")
        }
        assertOperationTableFailure("must be a bytes field") { root ->
            findFieldJson(findOpJson(root, "Skip"), "skippedBytes")
                .getObject("validation")
                .put("paintOperationIdKind", "BITMAP")
        }
    }
}
