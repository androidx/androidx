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

import androidx.compose.remote.generator.codegen.ValidatorConditionCompiler
import androidx.compose.remote.generator.codegen.ValidatorFieldEmitter
import androidx.compose.remote.generator.codegen.ValidatorFieldSpecHelpers
import androidx.kruth.assertThat
import com.squareup.kotlinpoet.CodeBlock
import org.junit.Assert.assertThrows
import org.junit.Test

class ValidatorFieldEmitterTest {

    private val conditionCompiler = ValidatorConditionCompiler()

    private fun testSchema(
        structs: Map<String, SchemaStruct> = emptyMap(),
        idEncoding: SchemaIdEncoding? = defaultIdEncoding(),
    ): OperationSchema =
        OperationSchema(
            schemaVersion = "1",
            targetApiLevel = 7,
            types = emptyMap(),
            categories = emptyList(),
            operations = emptyList(),
            structs = structs,
            idEncoding = idEncoding,
        )

    private fun defaultIdEncoding(): SchemaIdEncoding =
        SchemaIdEncoding(
            nanPrefix = 0x7FC00000,
            payloadMask = 0x3FFFFF,
            startId = 42,
            regionMask = 0x300000,
            regionSubIdMask = 0xFFFFF,
            regionSystem = 0,
            regionVariable = 1,
            regionArray = 2,
            regionOperation = 3,
            longIdOffset = 0x100000000L,
            ptrDereference = 0x10000000,
            valueMask = 0xFFFFFFF,
            macroLocalStartId = 0x3F0000,
            macroLocalEndId = 0x3FFFFF,
        )

    private fun emitter(structs: Map<String, SchemaStruct> = emptyMap()): ValidatorFieldEmitter {
        val schema = testSchema(structs = structs)
        return ValidatorFieldEmitter(
            schema = schema,
            conditionCompiler = conditionCompiler,
            fieldHelpers = ValidatorFieldSpecHelpers(schema, conditionCompiler),
        )
    }

    private fun field(
        name: String,
        type: String = "int",
        role: String? = null,
        idKind: String? = null,
        presentIf: String? = null,
        lengthType: String? = null,
        countFrom: String? = null,
        minLength: Int? = null,
        encoding: String? = null,
        mustBeZeroBits: String? = null,
        bits: List<SchemaBitField>? = null,
        validation: SchemaFieldValidation? = null,
    ): SchemaField =
        SchemaField(
            name = name,
            type = type,
            description = "",
            enumValues = null,
            role = role,
            idKind = idKind,
            presentIf = presentIf,
            lengthType = lengthType,
            countFrom = countFrom,
            minLength = minLength,
            encoding = encoding,
            mustBeZeroBits = mustBeZeroBits,
            bits = bits,
            validation = validation,
        )

    private fun emitFields(
        fields: List<SchemaField>,
        structs: Map<String, SchemaStruct> = emptyMap(),
        skipLengthField: String? = null,
        skipPayloadField: String? = null,
    ): String {
        val e = emitter(structs)
        val allScalars = e.collectEmittedScalarFields(fields, skipLengthField)
        val allBitIndex = conditionCompiler.buildBitIndex(allScalars)
        val prior = mutableListOf<SchemaField>()
        val body = CodeBlock.builder()
        for (f in fields) {
            if (skipLengthField != null && f.name == skipLengthField) continue
            e.emitField(
                body = body,
                field = f,
                priorScalarFields = prior,
                allScalarFields = allScalars,
                allBitIndex = allBitIndex,
                skipLengthField = skipLengthField,
                skipPayloadField = skipPayloadField,
            )
            e.recordEmittedScalars(f, prior)
        }
        return body.build().toString()
    }

    private fun emitSingle(
        field: SchemaField,
        priorFields: List<SchemaField> = emptyList(),
        structs: Map<String, SchemaStruct> = emptyMap(),
        skipLengthField: String? = null,
        skipPayloadField: String? = null,
    ): String {
        val e = emitter(structs)
        val allScalars = e.collectEmittedScalarFields(priorFields + field, skipLengthField)
        val allBitIndex = conditionCompiler.buildBitIndex(allScalars)
        val body = CodeBlock.builder()
        e.emitField(
            body = body,
            field = field,
            priorScalarFields = priorFields,
            allScalarFields = allScalars,
            allBitIndex = allBitIndex,
            skipLengthField = skipLengthField,
            skipPayloadField = skipPayloadField,
        )
        return body.build().toString()
    }

    @Test
    fun emitField_emitsIntByteBooleanShortLongFloatAndFloatOrIdScalars() {
        val mode = field("mode", "int")
        val emitted =
            emitFields(
                listOf(
                    mode,
                    field(
                        name = "flags",
                        type = "int",
                        mustBeZeroBits = "24..31",
                        validation =
                            SchemaFieldValidation(
                                domain = SchemaValueDomain(rangeStart = 0, rangeEnd = 7),
                                requiredValues = SchemaValueDomain(values = listOf(1, 2)),
                                limit = "STRING_BYTES",
                                readerIdCall = "READ_ID",
                            ),
                    ),
                    field(
                        name = "b",
                        type = "byte",
                        presentIf = "mode == 1",
                        validation =
                            SchemaFieldValidation(
                                domain = SchemaValueDomain(rangeStart = 0, rangeEnd = 3)
                            ),
                    ),
                    field(name = "flag", type = "boolean", presentIf = "mode == 2"),
                    field(
                        name = "s",
                        type = "short",
                        bits = listOf(SchemaBitField("lo", "0..7")),
                        validation =
                            SchemaFieldValidation(
                                domain = SchemaValueDomain(rangeStart = 0, rangeEnd = 255)
                            ),
                    ),
                    field(name = "rawLong", type = "long", presentIf = "mode == 3"),
                    field(
                        name = "encLong",
                        type = "long",
                        encoding = "longEncodedId",
                        role = "idRef",
                        idKind = "float",
                    ),
                    field(
                        name = "f",
                        type = "float",
                        validation =
                            SchemaFieldValidation(
                                domain = SchemaValueDomain(floatBits = "NUMBERS")
                            ),
                    ),
                    field(
                        name = "foi",
                        type = "float_or_id",
                        validation =
                            SchemaFieldValidation(
                                limit = "STRING_BYTES",
                                idUses =
                                    listOf(
                                        SchemaIdUse(role = "REFERENCES", kind = "FLOAT"),
                                        SchemaIdUse(role = "REFERENCES", kind = "INTEGER"),
                                    ),
                            ),
                    ),
                )
            )
        assertThat(emitted).contains("int(\"mode\")")
        assertThat(emitted)
            .contains(
                "int(\"flags\", domain = ValueDomain.range(0..7), " +
                    "requiredValues = ValueDomain.of(1, 2), " +
                    "reservedMask = 0xFF000000.toInt(), limit = LimitKey.STRING_BYTES, " +
                    "reader = ReaderIdCall.READ_ID)"
            )
        assertThat(emitted)
            .contains(
                "byte(\"b\", domain = ValueDomain.range(0..3), presentIf = whenEquals(\"mode\", 1))"
            )
        assertThat(emitted).contains("boolean(\"flag\", presentIf = whenEquals(\"mode\", 2))")
        assertThat(emitted)
            .contains(
                "short(\"s\", domain = ValueDomain.range(0..255), " +
                    "bits = listOf(BitRange(\"lo\", lowBit = 0, bitCount = 8)))"
            )
        assertThat(emitted).contains("long(\"rawLong\", presentIf = whenEquals(\"mode\", 3))")
        assertThat(emitted).contains("longOrId(\"encLong\", id = references(kind = IdKind.FLOAT))")
        assertThat(emitted).contains("float(\"f\", domain = ValueDomain.everyNumber())")
        assertThat(emitted)
            .contains(
                "floatOrId(\"foi\", limit = LimitKey.STRING_BYTES, " +
                    "ids = listOf(references(kind = IdKind.FLOAT), references(kind = IdKind.INTEGER)))"
            )
    }

    @Test
    fun emitField_stringFallsBackToMinLengthAndSupportsZeroOverride() {
        val fallback =
            emitSingle(
                field(
                    name = "text",
                    type = "string",
                    minLength = 2,
                    validation = SchemaFieldValidation(tooShortNote = "needs 2 bytes"),
                )
            )
        assertThat(fallback)
            .isEqualTo("string(\"text\", minimumLength = 2, tooShortNote = \"needs 2 bytes\")\n")

        val overridden =
            emitSingle(
                field(
                    name = "text",
                    type = "string",
                    minLength = 2,
                    validation = SchemaFieldValidation(minimumLength = 0, limit = "FONT_BYTES"),
                )
            )
        assertThat(overridden).isEqualTo("string(\"text\", limit = LimitKey.FONT_BYTES)\n")
    }

    @Test
    fun emitField_stringRejectsInvalidLengthAndTooShortNote() {
        val noteEx =
            assertThrows(IllegalStateException::class.java) {
                emitSingle(
                    field(
                        name = "text",
                        type = "string",
                        validation = SchemaFieldValidation(tooShortNote = "unused"),
                    )
                )
            }
        assertThat(noteEx.message).contains("tooShortNote without minimumLength")

        val lenEx =
            assertThrows(IllegalStateException::class.java) {
                emitSingle(field(name = "text", type = "string", lengthType = "ushort"))
            }
        assertThat(lenEx.message).contains("lengthType='ushort'")

        val countEx =
            assertThrows(IllegalStateException::class.java) {
                emitSingle(
                    field(name = "text", type = "string", countFrom = "id"),
                    priorFields = listOf(field("id")),
                )
            }
        assertThat(countEx.message).contains("countFrom='id'")

        val missingNoteEx =
            assertThrows(IllegalStateException::class.java) {
                emitSingle(field(name = "text", type = "string", minLength = 2))
            }
        assertThat(missingNoteEx.message).contains("minimumLength requires tooShortNote")

        val negMinEx =
            assertThrows(IllegalStateException::class.java) {
                emitSingle(field(name = "text", type = "string", minLength = -1))
            }
        assertThat(negMinEx.message).contains("must be non-negative")
    }

    @Test
    fun emitField_bytesHandlesSkipPayloadAndRejectsInvalidMetadata() {
        val skipBytes =
            emitSingle(
                field(
                    name = "payload",
                    type = "bytes",
                    countFrom = "skipLen",
                    presentIf = "ignored == 1",
                    validation =
                        SchemaFieldValidation(
                            limit = "BINARY_DATA_BYTES",
                            nestedContent = "SKIPPED_OPERATIONS",
                        ),
                ),
                skipLengthField = "skipLen",
                skipPayloadField = "payload",
            )
        assertThat(skipBytes)
            .isEqualTo(
                "bytes(\"payload\", limit = LimitKey.BINARY_DATA_BYTES, " +
                    "content = NestedContent.SKIPPED_OPERATIONS)\n"
            )

        val conditionalBytes =
            emitSingle(
                field(
                    name = "body",
                    type = "bytes",
                    presentIf = "mode == 1",
                    validation =
                        SchemaFieldValidation(
                            limit = "BINARY_DATA_BYTES",
                            nestedContent = "PATTERN_BODY",
                        ),
                ),
                priorFields = listOf(field("mode")),
            )
        assertThat(conditionalBytes)
            .isEqualTo(
                "bytes(\"body\", limit = LimitKey.BINARY_DATA_BYTES, " +
                    "content = NestedContent.PATTERN_BODY, presentIf = whenEquals(\"mode\", 1))\n"
            )

        val wrongSkipCountEx =
            assertThrows(IllegalStateException::class.java) {
                emitSingle(
                    field(name = "payload", type = "bytes", countFrom = "otherLen"),
                    skipLengthField = "skipLen",
                    skipPayloadField = "payload",
                )
            }
        assertThat(wrongSkipCountEx.message).contains("must specify countFrom='skipLen'")

        val unpairedSkipEx =
            assertThrows(IllegalStateException::class.java) {
                emitSingle(
                    field(name = "payload", type = "bytes"),
                    skipLengthField = null,
                    skipPayloadField = "payload",
                )
            }
        assertThat(unpairedSkipEx.message)
            .contains("skipLengthField and skipPayloadField must both be null or both be non-null")

        assertThrows(IllegalStateException::class.java) {
            emitSingle(
                field(name = "data", type = "bytes", countFrom = "len"),
                priorFields = listOf(field("len")),
            )
        }
        assertThrows(IllegalStateException::class.java) {
            emitSingle(field(name = "data", type = "bytes", lengthType = "ushort"))
        }
        assertThrows(IllegalStateException::class.java) {
            emitSingle(
                field(
                    name = "data",
                    type = "bytes",
                    validation = SchemaFieldValidation(minimumLength = 4),
                )
            )
        }
        assertThrows(IllegalStateException::class.java) {
            emitSingle(field(name = "data", type = "bytes", minLength = 4))
        }
        assertThrows(IllegalStateException::class.java) {
            emitSingle(
                field(
                    name = "data",
                    type = "bytes",
                    validation = SchemaFieldValidation(tooShortNote = "bad"),
                )
            )
        }
    }

    @Test
    fun emitField_emitsPrimitiveArrayAndRejectsMultipleIdUses() {
        val emitted =
            emitSingle(
                field(
                    name = "values",
                    type = "float_or_id[]",
                    lengthType = "ushort",
                    encoding = "path_commands",
                    validation =
                        SchemaFieldValidation(
                            limit = "PATH_DATA_FLOATS",
                            minimumCount = 2,
                            idUse = SchemaIdUse(role = "REFERENCES", kind = "FLOAT"),
                            readerIdCall = "READ_ID",
                        ),
                )
            )
        assertThat(emitted).contains("name = \"values\",")
        assertThat(emitted).contains("element = WireType.FLOAT_OR_ID,")
        assertThat(emitted).contains("limit = LimitKey.PATH_DATA_FLOATS,")
        assertThat(emitted).contains("count = SHORT_COUNT,")
        assertThat(emitted).contains("content = NestedContent.PATH,")
        assertThat(emitted).contains("id = references(kind = IdKind.FLOAT),")
        assertThat(emitted).contains("minimumCount = 2,")
        assertThat(emitted).contains("reader = ReaderIdCall.READ_ID,")

        val multiIdEx =
            assertThrows(IllegalStateException::class.java) {
                emitSingle(
                    field(
                        name = "ids",
                        type = "int[]",
                        validation =
                            SchemaFieldValidation(
                                idUses =
                                    listOf(
                                        SchemaIdUse(role = "REFERENCES", kind = "FLOAT"),
                                        SchemaIdUse(role = "REFERENCES", kind = "INTEGER"),
                                    )
                            ),
                    )
                )
            }
        assertThat(multiIdEx.message).contains("at most 1 IdUse")
    }

    @Test
    fun emitField_emitsStructArrayRecursivelyAndRejectsInvalidMetadata() {
        val entryStruct =
            SchemaStruct(
                name = "Entry",
                description = "",
                fields =
                    listOf(
                        field("tag", "short"),
                        field("payload", "int", presentIf = "tag == 1"),
                    ),
            )
        val emitted =
            emitSingle(
                field(
                    name = "entries",
                    type = "Entry[]",
                    lengthType = "ushort",
                    validation = SchemaFieldValidation(limit = "HEADER_PROPERTIES"),
                ),
                structs = mapOf("Entry" to entryStruct),
            )
        assertThat(emitted).contains("structs(")
        assertThat(emitted).contains("name = \"entries\",")
        assertThat(emitted).contains("limit = LimitKey.HEADER_PROPERTIES,")
        assertThat(emitted).contains("count = SHORT_COUNT,")
        assertThat(emitted).contains("short(\"tag\")")
        assertThat(emitted).contains("int(\"payload\", presentIf = whenEquals(\"tag\", 1))")

        val minCountEx =
            assertThrows(IllegalStateException::class.java) {
                emitSingle(
                    field(
                        name = "entries",
                        type = "Entry[]",
                        validation = SchemaFieldValidation(minimumCount = 1),
                    ),
                    structs = mapOf("Entry" to entryStruct),
                )
            }
        assertThat(minCountEx.message).contains("does not support minimumCount")

        val domainEx =
            assertThrows(IllegalStateException::class.java) {
                emitSingle(
                    field(
                        name = "entries",
                        type = "Entry[]",
                        validation =
                            SchemaFieldValidation(
                                domain = SchemaValueDomain(rangeStart = 0, rangeEnd = 1)
                            ),
                    ),
                    structs = mapOf("Entry" to entryStruct),
                )
            }
        assertThat(domainEx.message)
            .contains("Struct array field 'entries' does not support domain")

        val unknownStructEx =
            assertThrows(IllegalStateException::class.java) {
                emitSingle(field(name = "entries", type = "MissingStruct[]"))
            }
        assertThat(unknownStructEx.message).contains("Unknown struct 'MissingStruct'")

        val nestedContentEx =
            assertThrows(IllegalStateException::class.java) {
                emitSingle(
                    field(
                        name = "entries",
                        type = "Entry[]",
                        validation = SchemaFieldValidation(nestedContent = "PATH"),
                    ),
                    structs = mapOf("Entry" to entryStruct),
                )
            }
        assertThat(nestedContentEx.message).contains("does not support nestedContent")

        val cyclicA = SchemaStruct("NodeA", "", listOf(field("children", "NodeB[]")))
        val cyclicB = SchemaStruct("NodeB", "", listOf(field("back", "NodeA[]")))
        val cycleEx =
            assertThrows(IllegalStateException::class.java) {
                emitSingle(
                    field(name = "roots", type = "NodeA[]"),
                    structs = mapOf("NodeA" to cyclicA, "NodeB" to cyclicB),
                )
            }
        assertThat(cycleEx.message).contains("Cyclic struct array reference 'NodeA'")
    }

    @Test
    fun emitField_delegatesExpandedFieldsAndPaintOperationId() {
        val expanded =
            emitFields(
                listOf(
                    field("tag", "short"),
                    field(
                        name = "value",
                        type = "int",
                        presentIf = "tag == 1 || tag == 2",
                        validation =
                            SchemaFieldValidation(
                                expandedFields =
                                    listOf(
                                        SchemaExpandedField(
                                            name = "intVal",
                                            type = "int",
                                            presentIf = "tag == 1",
                                        ),
                                        SchemaExpandedField(
                                            name = "floatVal",
                                            type = "float_or_id",
                                            presentIf = "tag == 2",
                                        ),
                                    )
                            ),
                    ),
                )
            )
        assertThat(expanded).contains("int(\"intVal\", presentIf = whenEquals(\"tag\", 1))")
        assertThat(expanded).contains("floatOrId(\"floatVal\", presentIf = whenEquals(\"tag\", 2))")

        val paintId =
            emitSingle(
                field(
                    name = "imageId",
                    type = "int",
                    validation = SchemaFieldValidation(paintOperationIdKind = "BITMAP"),
                )
            )
        assertThat(paintId).contains("reader = ReaderIdCall.READ_ID,")
        assertThat(paintId).contains("BitRange(\"dereference\", lowBit = 28, bitCount = 1)")
    }

    @Test
    fun emitField_rejectsUnsupportedScalarMetadata() {
        val sampleIdUse = SchemaIdUse(role = "REFERENCES", kind = "FLOAT")
        val sampleDomain = SchemaValueDomain(rangeStart = 0, rangeEnd = 1)
        val sampleBit = listOf(SchemaValidatorBitRange(name = "lo", lowBit = 0, bitCount = 1))

        val cases =
            listOf(
                Triple(
                    field("f", "byte", validation = SchemaFieldValidation(reservedMask = 0x80)),
                    "byte field 'f'",
                    "reservedMask",
                ),
                Triple(
                    field("f", "byte", validation = SchemaFieldValidation(idUse = sampleIdUse)),
                    "byte field 'f'",
                    "idUse",
                ),
                Triple(
                    field(
                        "f",
                        "boolean",
                        validation = SchemaFieldValidation(domain = sampleDomain),
                    ),
                    "boolean field 'f'",
                    "domain",
                ),
                Triple(
                    field(
                        "f",
                        "short",
                        validation = SchemaFieldValidation(requiredValues = sampleDomain),
                    ),
                    "short field 'f'",
                    "requiredValues",
                ),
                Triple(
                    field(
                        "f",
                        "short",
                        validation = SchemaFieldValidation(readerIdCall = "READ_ID"),
                    ),
                    "short field 'f'",
                    "readerIdCall",
                ),
                Triple(
                    field("f", "long", validation = SchemaFieldValidation(idUse = sampleIdUse)),
                    "long field 'f'",
                    "idUse",
                ),
                Triple(
                    field(
                        "f",
                        "long",
                        encoding = "longEncodedId",
                        validation = SchemaFieldValidation(domain = sampleDomain),
                    ),
                    "longEncodedId field 'f'",
                    "domain",
                ),
                Triple(
                    field("f", "float", validation = SchemaFieldValidation(limit = "STRING_BYTES")),
                    "float field 'f'",
                    "limit",
                ),
                Triple(
                    field("f", "float_or_id", validation = SchemaFieldValidation(bits = sampleBit)),
                    "float_or_id field 'f'",
                    "bits",
                ),
                Triple(
                    field(
                        "f",
                        "float_or_id",
                        validation = SchemaFieldValidation(readerIdCall = "READ_ID"),
                    ),
                    "float_or_id field 'f'",
                    "readerIdCall",
                ),
            )
        for ((badField, expectedType, expectedMeta) in cases) {
            val ex = assertThrows(IllegalStateException::class.java) { emitSingle(badField) }
            assertThat(ex.message).contains(expectedType)
            assertThat(ex.message).contains(expectedMeta)
        }

        val longPresentIfEx =
            assertThrows(IllegalStateException::class.java) {
                emitSingle(
                    field(
                        name = "f",
                        type = "long",
                        encoding = "longEncodedId",
                        presentIf = "mode == 1",
                    ),
                    priorFields = listOf(field("mode")),
                )
            }
        assertThat(longPresentIfEx.message).contains("presentIf")

        val longMultiIdEx =
            assertThrows(IllegalStateException::class.java) {
                emitSingle(
                    field(
                        name = "f",
                        type = "long",
                        encoding = "longEncodedId",
                        validation =
                            SchemaFieldValidation(
                                idUses =
                                    listOf(
                                        SchemaIdUse(role = "REFERENCES", kind = "FLOAT"),
                                        SchemaIdUse(role = "REFERENCES", kind = "INTEGER"),
                                    )
                            ),
                    )
                )
            }
        assertThat(longMultiIdEx.message).contains("at most 1 IdUse")
    }

    @Test
    fun emitField_rejectsUnsupportedArrayStringBytesAndEmptyExpandedMetadata() {
        val sampleDomain = SchemaValueDomain(rangeStart = 0, rangeEnd = 1)
        val sampleIdUse = SchemaIdUse(role = "REFERENCES", kind = "FLOAT")
        val sampleBits = listOf(SchemaBitField(name = "lo", range = "0..3"))

        val rejections =
            listOf(
                field("arr", "int[]", validation = SchemaFieldValidation(domain = sampleDomain)) to
                    "domain",
                field("arr", "int[]", bits = sampleBits) to "bits",
                field("arr", "int[]", mustBeZeroBits = "24..31") to "reservedMask",
                field("arr", "int[]", validation = SchemaFieldValidation(minimumLength = 2)) to
                    "minimumLength",
                field("arr", "int[]", validation = SchemaFieldValidation(readerIdCall = "BOGUS")) to
                    "Unknown ReaderIdCall",
                field("s", "string", validation = SchemaFieldValidation(idUse = sampleIdUse)) to
                    "idUse",
                field("s", "string", validation = SchemaFieldValidation(nestedContent = "PATH")) to
                    "nestedContent",
                field("s", "string", validation = SchemaFieldValidation(signedLength = true)) to
                    "signedLength",
                field("s", "string", validation = SchemaFieldValidation(minimumCount = 1)) to
                    "minimumCount",
                field("b", "bytes", validation = SchemaFieldValidation(domain = sampleDomain)) to
                    "domain",
                field("b", "bytes", validation = SchemaFieldValidation(signedLength = true)) to
                    "signedLength",
                field("b", "bytes", validation = SchemaFieldValidation(minimumCount = 1)) to
                    "minimumCount",
                field(
                    "u",
                    "int",
                    validation = SchemaFieldValidation(expandedFields = emptyList()),
                ) to "expandedFields must not be empty",
            )
        for ((badField, expectedToken) in rejections) {
            val ex = assertThrows(IllegalStateException::class.java) { emitSingle(badField) }
            assertThat(ex.message).contains(expectedToken)
        }
    }

    @Test
    fun emitField_rejectsNonScalarMetadataOnAllScalarWireTypes() {
        val scalarTypes =
            listOf(
                "byte" to null,
                "boolean" to null,
                "short" to null,
                "long" to null,
                "long" to "longEncodedId",
                "float" to null,
                "float_or_id" to null,
                "int" to null,
                "color" to null,
                "int_id" to null,
            )

        for ((wireType, encoding) in scalarTypes) {
            val expectedType = encoding ?: wireType
            val badFields =
                listOf(
                    field(
                        "f",
                        wireType,
                        encoding = encoding,
                        validation = SchemaFieldValidation(nestedContent = "PATH"),
                    ) to "nestedContent",
                    field(
                        "f",
                        wireType,
                        encoding = encoding,
                        validation = SchemaFieldValidation(signedLength = true),
                    ) to "signedLength",
                    field(
                        "f",
                        wireType,
                        encoding = encoding,
                        validation = SchemaFieldValidation(minimumCount = 0),
                    ) to "minimumCount",
                    field(
                        "f",
                        wireType,
                        encoding = encoding,
                        validation = SchemaFieldValidation(minimumLength = 0),
                    ) to "minimumLength",
                    field("f", wireType, encoding = encoding, minLength = 1) to "minLength",
                    field(
                        "f",
                        wireType,
                        encoding = encoding,
                        validation = SchemaFieldValidation(tooShortNote = "short"),
                    ) to "tooShortNote",
                    field("f", wireType, encoding = encoding, lengthType = "ushort") to
                        "lengthType",
                    field("f", wireType, encoding = encoding, countFrom = "len") to "countFrom",
                )
            for ((badField, expectedMeta) in badFields) {
                val ex =
                    assertThrows(IllegalStateException::class.java) {
                        emitSingle(badField, priorFields = listOf(field("len")))
                    }
                assertThat(ex.message).contains("$expectedType field 'f'")
                assertThat(ex.message).contains(expectedMeta)
            }
        }
    }

    @Test
    fun emitField_structArrayRejectsMinimumLengthMinLengthAndTooShortNote() {
        val entryStruct =
            SchemaStruct(name = "Entry", description = "", fields = listOf(field("id", "int")))
        val cases =
            listOf(
                field(
                    name = "entries",
                    type = "Entry[]",
                    validation = SchemaFieldValidation(minimumLength = 2),
                ),
                field(name = "entries", type = "Entry[]", minLength = 2),
                field(
                    name = "entries",
                    type = "Entry[]",
                    validation = SchemaFieldValidation(tooShortNote = "short"),
                ),
            )
        for (badField in cases) {
            val ex =
                assertThrows(IllegalStateException::class.java) {
                    emitSingle(badField, structs = mapOf("Entry" to entryStruct))
                }
            assertThat(ex.message).contains("Struct array field 'entries'")
            assertThat(ex.message).contains("minimumLength, minLength, or tooShortNote")
        }
    }

    @Test
    fun emitField_rejectsPassingSkipLengthFieldDirectly() {
        val ex =
            assertThrows(IllegalStateException::class.java) {
                emitSingle(
                    field(name = "skipLen", type = "int"),
                    skipLengthField = "skipLen",
                    skipPayloadField = "payload",
                )
            }
        assertThat(ex.message).contains("skipLen")
        assertThat(ex.message).contains("payload")
        assertThat(ex.message).contains("must not be emitted separately")
    }
}
