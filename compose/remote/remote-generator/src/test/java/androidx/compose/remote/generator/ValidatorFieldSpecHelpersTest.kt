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

import androidx.compose.remote.generator.codegen.KotlinValidatorTablesGenerator
import androidx.compose.remote.generator.codegen.ValidatorConditionCompiler
import androidx.compose.remote.generator.codegen.ValidatorFieldSpecHelpers
import androidx.kruth.assertThat
import com.squareup.kotlinpoet.CodeBlock
import org.junit.Assert.assertThrows
import org.junit.Test

class ValidatorFieldSpecHelpersTest {

    private val compiler = ValidatorConditionCompiler()

    private fun testSchema(idEncoding: SchemaIdEncoding? = defaultIdEncoding()): OperationSchema =
        OperationSchema(
            schemaVersion = "1",
            targetApiLevel = 7,
            types = emptyMap(),
            categories = emptyList(),
            operations = emptyList(),
            idEncoding = idEncoding,
        )

    private fun defaultIdEncoding(
        ptrDereference: Int = 0x10000000,
        valueMask: Int = 0xFFFFFFF,
    ): SchemaIdEncoding =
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
            ptrDereference = ptrDereference,
            valueMask = valueMask,
            macroLocalStartId = 0x3F0000,
            macroLocalEndId = 0x3FFFFF,
        )

    private fun helpers(idEncoding: SchemaIdEncoding? = defaultIdEncoding()) =
        ValidatorFieldSpecHelpers(testSchema(idEncoding), compiler)

    private fun field(
        name: String,
        type: String = "int",
        role: String? = null,
        idKind: String? = null,
        bits: List<SchemaBitField>? = null,
        lengthType: String? = null,
        countFrom: String? = null,
        javaLimit: String? = null,
        encoding: String? = null,
        validation: SchemaFieldValidation? = null,
    ): SchemaField =
        SchemaField(
            name = name,
            type = type,
            description = "",
            enumValues = null,
            role = role,
            idKind = idKind,
            bits = bits,
            lengthType = lengthType,
            countFrom = countFrom,
            javaLimit = javaLimit,
            encoding = encoding,
            validation = validation,
        )

    private fun sparseOp(
        name: String = "SyntheticSparse",
        sparseCountType: String? = null,
        sparseKeyType: String? = null,
    ): SchemaOperation =
        SchemaOperation(
            id = 200,
            name = name,
            category = "Data",
            description = "",
            addedVersion = 7,
            isContainer = false,
            isContainerEnd = false,
            closedBy = null,
            fields = emptyList(),
            extensions = null,
            sparseCountType = sparseCountType,
            sparseKeyType = sparseKeyType,
        )

    private fun priorCountFields(): List<SchemaField> =
        listOf(
            field(
                name = "header",
                type = "int",
                bits =
                    listOf(
                        SchemaBitField(name = "glyphCount", range = "0..15", signed = false),
                        SchemaBitField(name = "version", range = "16..31", signed = true),
                    ),
            ),
            field("count", "short"),
            field(
                name = "longCount",
                type = "long",
                bits = listOf(SchemaBitField(name = "longBits", range = "0..7", signed = false)),
            ),
        )

    private fun emitExpanded(
        ef: SchemaExpandedField,
        parentPresentIf: String? = null,
        allFields: List<SchemaField> =
            listOf(field("tag", "short"), field("hasPayload"), field("mode")),
    ): String {
        val parentCompiled = parentPresentIf?.let {
            compiler.compileCondition(it, allFields, emptyMap(), forIdUse = false)
        }
        val body = CodeBlock.builder()
        helpers()
            .emitExpandedField(
                body = body,
                ef = ef,
                parentPresentIf = parentPresentIf,
                parentCompiled = parentCompiled,
                priorScalarFields = allFields,
                priorBitIndex = emptyMap(),
                allScalarFields = allFields,
                allBitIndex = emptyMap(),
            )
        return body.build().toString()
    }

    private fun emitPaintId(
        v: SchemaFieldValidation,
        presentIfExpr: String? = null,
        idEncoding: SchemaIdEncoding? = defaultIdEncoding(),
        allFields: List<SchemaField> = listOf(field("imageId"), field("scaleType")),
    ): String {
        val body = CodeBlock.builder()
        helpers(idEncoding)
            .emitPaintOperationId(
                body = body,
                field = allFields.first(),
                v = v,
                presentIfExpr = presentIfExpr,
                allScalarFields = allFields,
                allBitIndex = emptyMap(),
            )
        return body.build().toString()
    }

    private fun emitSparse(
        params: List<SchemaSparseParam>,
        op: SchemaOperation = sparseOp(),
    ): String {
        val body = CodeBlock.builder()
        helpers().emitSparseParameters(body = body, op = op, params = params)
        return body.build().toString()
    }

    @Test
    fun resolveFieldIdUses_infersRoleAndMapsSchemaIdKinds() {
        val h = helpers()
        assertThat(
                h.resolveFieldIdUses(
                    field("id", role = "idDef", idKind = "float"),
                    null,
                    emptyList(),
                    emptyMap(),
                )
            )
            .containsExactly("defines(kind = IdKind.FLOAT)")
        assertThat(
                h.resolveFieldIdUses(
                    field("ref", role = "idRef", idKind = "integerVariable"),
                    null,
                    emptyList(),
                    emptyMap(),
                )
            )
            .containsExactly("references(kind = IdKind.INTEGER)")
        assertThat(
                h.resolveFieldIdUses(
                    field("mut", role = "idMutate", idKind = "clickArea"),
                    null,
                    emptyList(),
                    emptyMap(),
                )
            )
            .containsExactly("mutates(kind = IdKind.COMPONENT)")
        assertThat(
                h.resolveFieldIdUses(
                    field("anyVar", role = "idRef", idKind = "variable"),
                    null,
                    emptyList(),
                    emptyMap(),
                )
            )
            .containsExactly("references()")
    }

    @Test
    fun resolveFieldIdUses_suppressesInheritedRoleWhenNone() {
        assertThat(
                helpers()
                    .resolveFieldIdUses(
                        field("suppressed", role = "idRef", idKind = "text"),
                        SchemaFieldValidation(idUse = SchemaIdUse(role = "NONE")),
                        emptyList(),
                        emptyMap(),
                    )
            )
            .isEmpty()
    }

    @Test
    fun resolveFieldIdUses_formatsFullDefinesOptions() {
        val allFields = listOf(field("mode"))
        assertThat(
                helpers()
                    .resolveFieldIdUses(
                        field("defId"),
                        SchemaFieldValidation(
                            idUse =
                                SchemaIdUse(
                                    role = "DEFINES",
                                    kind = "TEXT",
                                    absentValues = listOf(-1),
                                    scope = "CONTAINER",
                                    onlyIf = "mode == 1",
                                    initialValueOpcode = 42,
                                )
                        ),
                        allFields,
                        emptyMap(),
                    )
            )
            .containsExactly(
                "defines(kind = IdKind.TEXT, absent = -1, scope = IdScope.CONTAINER, " +
                    "onlyIf = idWhenOneOf(\"mode\", 1), overInitialValueOf = 42)"
            )
    }

    @Test
    fun resolveFieldIdUses_formatsFullReferencesOptions() {
        val allFields = listOf(field("mode"))
        assertThat(
                helpers()
                    .resolveFieldIdUses(
                        field("refId"),
                        SchemaFieldValidation(
                            idUse =
                                SchemaIdUse(
                                    role = "REFERENCES",
                                    kind = "ANY",
                                    absentValues =
                                        listOf(
                                            0,
                                            KotlinValidatorTablesGenerator.CANONICAL_NAN_BITS,
                                        ),
                                    isDereferenced = true,
                                    encoding = "NAN_FLOAT",
                                    onlyIf = "mode == 2",
                                    firstApiLevel = 7,
                                )
                        ),
                        allFields,
                        emptyMap(),
                    )
            )
            .containsExactly(
                "references(absent = 0, alsoAbsent = WireIds.CANONICAL_NAN, " +
                    "isDereferenced = true, encoding = IdEncoding.NAN_FLOAT, " +
                    "onlyIf = idWhenOneOf(\"mode\", 2), fromApiLevel = 7)"
            )
    }

    @Test
    fun resolveFieldIdUses_formatsMultiEntryIdUses() {
        val allFields = listOf(field("mode"))
        assertThat(
                helpers()
                    .resolveFieldIdUses(
                        field("dualId"),
                        SchemaFieldValidation(
                            idUses =
                                listOf(
                                    SchemaIdUse(
                                        role = "MUTATES",
                                        kind = "PATH",
                                        isDereferenced = true,
                                        onlyIf = "mode == 1",
                                    ),
                                    SchemaIdUse(
                                        role = "MUTATES",
                                        kind = "COMPONENT",
                                        createsIfAbsent = true,
                                    ),
                                    SchemaIdUse(role = "REFERENCES", kind = "BITMAP"),
                                )
                        ),
                        allFields,
                        emptyMap(),
                    )
            )
            .containsExactly(
                "mutates(kind = IdKind.PATH, isDereferenced = true, " +
                    "onlyIf = idWhenOneOf(\"mode\", 1))",
                "mutates(kind = IdKind.COMPONENT, createsIfAbsent = true)",
                "references(kind = IdKind.BITMAP)",
            )
    }

    @Test
    fun resolveFieldIdUses_rejectsMoreThanOneAbsentValueOnDefines() {
        val ex =
            assertThrows(IllegalStateException::class.java) {
                helpers()
                    .resolveFieldIdUses(
                        field("badDef"),
                        SchemaFieldValidation(
                            idUse = SchemaIdUse(role = "DEFINES", absentValues = listOf(0, -1))
                        ),
                        emptyList(),
                        emptyMap(),
                    )
            }
        assertThat(ex.message).contains("DEFINES supports at most 1 absent value")
    }

    @Test
    fun resolveFieldIdUses_rejectsMoreThanTwoAbsentValuesOnReferences() {
        val ex =
            assertThrows(IllegalStateException::class.java) {
                helpers()
                    .resolveFieldIdUses(
                        field("badRef"),
                        SchemaFieldValidation(
                            idUse =
                                SchemaIdUse(role = "REFERENCES", absentValues = listOf(0, -1, 1))
                        ),
                        emptyList(),
                        emptyMap(),
                    )
            }
        assertThat(ex.message).contains("supports at most 2 absentValues")
    }

    @Test
    fun resolveFieldIdUses_rejectsUnknownSchemaIdKind() {
        val ex =
            assertThrows(IllegalStateException::class.java) {
                helpers()
                    .resolveFieldIdUses(
                        field("badKind", role = "idRef", idKind = "mysteryKind"),
                        null,
                        emptyList(),
                        emptyMap(),
                    )
            }
        assertThat(ex.message).contains("Unknown schema idKind 'mysteryKind'")
    }

    @Test
    fun resolveBitsExpr_suppressesSchemaBitsWhenExplicitlyEmpty() {
        val suppressedField =
            field(name = "packed", bits = listOf(SchemaBitField(name = "low", range = "0..7")))
        assertThat(
                helpers()
                    .resolveBitsExpr(
                        suppressedField,
                        SchemaFieldValidation(bits = emptyList()),
                        emptyList(),
                        emptyMap(),
                    )
            )
            .isNull()
    }

    @Test
    fun resolveBitsExpr_formatsExplicitValidationBitRanges() {
        val explicitValidation =
            SchemaFieldValidation(
                bits =
                    listOf(
                        SchemaValidatorBitRange(
                            name = "offset",
                            lowBit = 0,
                            bitCount = 16,
                            isSigned = true,
                            domain = SchemaValueDomain(rangeStart = -10, rangeEnd = 10),
                        ),
                        SchemaValidatorBitRange(
                            name = "target",
                            lowBit = 16,
                            bitCount = 16,
                            idUse = SchemaIdUse(role = "REFERENCES", kind = "TEXT"),
                        ),
                        SchemaValidatorBitRange(
                            name = "ignored",
                            lowBit = 0,
                            bitCount = 1,
                            idUse = SchemaIdUse(role = "NONE"),
                        ),
                    )
            )
        assertThat(
                helpers()
                    .resolveBitsExpr(field("packed"), explicitValidation, emptyList(), emptyMap())
            )
            .isEqualTo(
                "listOf(" +
                    "BitRange(\"offset\", lowBit = 0, bitCount = 16, isSigned = true, " +
                    "domain = ValueDomain.range(-10..10)), " +
                    "BitRange(\"target\", lowBit = 16, bitCount = 16, " +
                    "id = references(kind = IdKind.TEXT)), " +
                    "BitRange(\"ignored\", lowBit = 0, bitCount = 1))"
            )
    }

    @Test
    fun resolveBitsExpr_formatsSchemaBitsHonoringSkipAndSuppression() {
        val schemaBitsField =
            field(
                name = "packed",
                bits =
                    listOf(
                        SchemaBitField(
                            name = "skipped",
                            range = "0..3",
                            validation = SchemaBitFieldValidation(skip = true),
                        ),
                        SchemaBitField(
                            name = "version",
                            range = "4..11",
                            signed = true,
                            validation =
                                SchemaBitFieldValidation(
                                    domain = SchemaValueDomain(values = listOf(1, 2))
                                ),
                        ),
                        SchemaBitField(
                            name = "refBit",
                            range = "12..23",
                            role = "idRef",
                            idKind = "color",
                        ),
                        SchemaBitField(
                            name = "suppressedRole",
                            range = "24..31",
                            role = "idRef",
                            idKind = "color",
                            validation =
                                SchemaBitFieldValidation(idUse = SchemaIdUse(role = "NONE")),
                        ),
                    ),
            )
        assertThat(helpers().resolveBitsExpr(schemaBitsField, null, emptyList(), emptyMap()))
            .isEqualTo(
                "listOf(" +
                    "BitRange(\"version\", lowBit = 4, bitCount = 8, isSigned = true, " +
                    "domain = ValueDomain.of(1, 2)), " +
                    "BitRange(\"refBit\", lowBit = 12, bitCount = 12, " +
                    "id = references(kind = IdKind.COLOR)), " +
                    "BitRange(\"suppressedRole\", lowBit = 24, bitCount = 8))"
            )
    }

    @Test
    fun resolveLimitExpr_resolvesOverridesJavaLimitsAndDefaults() {
        val h = helpers()
        assertThat(
                h.resolveLimitExpr(
                    field("f", javaLimit = "Limits.MAX_STRING_SIZE"),
                    SchemaFieldValidation(limit = "FONT_AXES"),
                    defaultLimit = "LimitKey.STRING_BYTES",
                )
            )
            .isEqualTo("LimitKey.FONT_AXES")
        assertThat(
                h.resolveLimitExpr(
                    field("f", javaLimit = "Limits.MAX_STRING_SIZE"),
                    SchemaFieldValidation(limit = "NONE"),
                    defaultLimit = "LimitKey.STRING_BYTES",
                )
            )
            .isEqualTo("null")
        assertThat(h.resolveLimitExpr(field("f", javaLimit = "Limits.MAX_BINARY_DATA"), null, null))
            .isEqualTo("LimitKey.BINARY_DATA_BYTES")
        assertThat(
                h.resolveLimitExpr(
                    field("f", javaLimit = "Limits.MAX_PROPERTY_BUNDLE_ENTRIES"),
                    null,
                    defaultLimit = null,
                )
            )
            .isEqualTo("null")
        assertThat(
                h.resolveLimitExpr(
                    field("f", javaLimit = "Limits.MAX_PROPERTY_BUNDLE_ENTRIES"),
                    null,
                    defaultLimit = "LimitKey.STRING_BYTES",
                )
            )
            .isEqualTo("LimitKey.STRING_BYTES")
        assertThat(h.resolveLimitExpr(field("f"), null, defaultLimit = "LimitKey.STRING_BYTES"))
            .isEqualTo("LimitKey.STRING_BYTES")
        assertThat(h.resolveLimitExpr(field("f"), null, defaultLimit = null)).isEqualTo("null")
    }

    @Test
    fun resolveLimitExpr_rejectsUnmappedJavaLimit() {
        val ex =
            assertThrows(IllegalStateException::class.java) {
                helpers()
                    .resolveLimitExpr(field("f", javaLimit = "Limits.DOES_NOT_EXIST"), null, null)
            }
        assertThat(ex.message).contains("Unmapped javaLimit 'Limits.DOES_NOT_EXIST'")
    }

    @Test
    fun resolveCountExpr_resolvesLengthPrefixesAndSignedLength() {
        val h = helpers()
        assertThat(h.resolveCountExpr(field("a", "int[]"), null, emptyList(), emptyMap()))
            .isEqualTo("SIGNED_SHORT_COUNT")
        assertThat(
                h.resolveCountExpr(
                    field("a", "int[]", lengthType = "int"),
                    null,
                    emptyList(),
                    emptyMap(),
                )
            )
            .isNull()
        assertThat(
                h.resolveCountExpr(
                    field("a", "int[]", lengthType = "ushort"),
                    null,
                    emptyList(),
                    emptyMap(),
                )
            )
            .isEqualTo("SHORT_COUNT")
        assertThat(
                h.resolveCountExpr(
                    field("a", "int[]", lengthType = "ubyte"),
                    null,
                    emptyList(),
                    emptyMap(),
                )
            )
            .isEqualTo("CountSource.Prefix(WireType.BYTE)")
        assertThat(
                h.resolveCountExpr(
                    field("a", "int[]", lengthType = "short"),
                    SchemaFieldValidation(signedLength = true),
                    emptyList(),
                    emptyMap(),
                )
            )
            .isEqualTo("SIGNED_SHORT_COUNT")
    }

    @Test
    fun resolveCountExpr_rejectsInvalidLengthPrefixCombinations() {
        val h = helpers()
        assertThrows(IllegalStateException::class.java) {
            h.resolveCountExpr(
                field("a", "int[]", lengthType = "byte"),
                null,
                emptyList(),
                emptyMap(),
            )
        }
        assertThrows(IllegalStateException::class.java) {
            h.resolveCountExpr(
                field("a", "int[]", lengthType = "ushort"),
                SchemaFieldValidation(signedLength = true),
                emptyList(),
                emptyMap(),
            )
        }
    }

    @Test
    fun resolveCountExpr_resolvesCountFromPriorScalarAndBitfield() {
        val h = helpers()
        val priorFields = priorCountFields()
        val priorBits = compiler.buildBitIndex(priorFields)
        assertThat(
                h.resolveCountExpr(
                    field("items", "int[]", countFrom = "count"),
                    null,
                    priorFields,
                    priorBits,
                )
            )
            .isEqualTo("countFrom(\"count\")")
        assertThat(
                h.resolveCountExpr(
                    field("glyphs", "int[]", countFrom = "glyphCount"),
                    null,
                    priorFields,
                    priorBits,
                )
            )
            .isEqualTo("countFrom(\"header\", lowBit = 0, bitCount = 16)")
    }

    @Test
    fun resolveCountExpr_rejectsInvalidCountFromTargets() {
        val h = helpers()
        val priorFields = priorCountFields()
        val priorBits = compiler.buildBitIndex(priorFields)

        assertThrows(IllegalStateException::class.java) {
            h.resolveCountExpr(
                field("items", "int[]", countFrom = "count"),
                SchemaFieldValidation(signedLength = true),
                priorFields,
                priorBits,
            )
        }
        for (badTarget in listOf("longCount", "version", "missing")) {
            assertThrows(IllegalStateException::class.java) {
                h.resolveCountExpr(
                    field("items", "int[]", countFrom = badTarget),
                    null,
                    priorFields,
                    priorBits,
                )
            }
        }
        val longBitCountEx =
            assertThrows(IllegalStateException::class.java) {
                h.resolveCountExpr(
                    field("items", "int[]", countFrom = "longBits"),
                    null,
                    priorFields,
                    priorBits,
                )
            }
        assertThat(longBitCountEx.message).contains("Bitfield 'longBits' on long field 'longCount'")
    }

    @Test
    fun resolveNestedContentExpr_resolvesEncodingAndOverrides() {
        val h = helpers()
        assertThat(h.resolveNestedContentExpr(field("b", encoding = "paint_bundle"), null))
            .isEqualTo("NestedContent.PAINT_BUNDLE")
        assertThat(h.resolveNestedContentExpr(field("b", encoding = "path_commands"), null))
            .isEqualTo("NestedContent.PATH")
        assertThat(
                h.resolveNestedContentExpr(
                    field("b", encoding = "paint_bundle"),
                    SchemaFieldValidation(nestedContent = "NONE"),
                )
            )
            .isNull()
        assertThat(
                h.resolveNestedContentExpr(
                    field("b"),
                    SchemaFieldValidation(nestedContent = "PATTERN_BODY"),
                )
            )
            .isEqualTo("NestedContent.PATTERN_BODY")
    }

    @Test
    fun isPrimitiveArrayType_distinguishesPrimitiveFromStructArrays() {
        val h = helpers()
        assertThat(h.isPrimitiveArrayType("float_or_id[]")).isTrue()
        assertThat(h.isPrimitiveArrayType("HeaderProperty[]")).isFalse()
    }

    @Test
    fun emitExpandedField_simplifiesImpliedPositiveDisjunction() {
        val emitted =
            emitExpanded(
                ef =
                    SchemaExpandedField(
                        name = "floatVal",
                        type = "float_or_id",
                        presentIf = "(tag >> 10) == 1",
                        idUse = SchemaIdUse(role = "REFERENCES", kind = "FLOAT"),
                        domain = SchemaValueDomain(floatBits = "NUMBERS"),
                        limit = "STRING_BYTES",
                    ),
                parentPresentIf = "(tag >> 10) == 0 || (tag >> 10) == 1",
            )
        assertThat(emitted)
            .isEqualTo(
                "floatOrId(\"floatVal\", limit = LimitKey.STRING_BYTES, " +
                    "presentIf = whenMasked(\"tag\", 0xFC00, 1024), " +
                    "id = references(kind = IdKind.FLOAT), " +
                    "domain = ValueDomain.everyNumber())\n"
            )

        val crossSyntax =
            emitExpanded(
                ef =
                    SchemaExpandedField(
                        name = "maskedIntVal",
                        type = "int",
                        presentIf = "(tag & ~0x3FF) == 1024",
                    ),
                parentPresentIf = "(tag >> 10) == 0 || (tag >> 10) == 1",
            )
        assertThat(crossSyntax)
            .isEqualTo("int(\"maskedIntVal\", presentIf = whenMasked(\"tag\", 0xFC00, 1024))\n")
    }

    @Test
    fun emitExpandedField_simplifiesImpliedNegatedCondition() {
        val emitted =
            emitExpanded(
                ef =
                    SchemaExpandedField(
                        name = "intVal",
                        type = "int",
                        presentIf = "!(hasPayload == 0) && mode == 4",
                        readerIdCall = "READ_ID",
                    ),
                parentPresentIf = "!(hasPayload == 0)",
            )
        assertThat(emitted)
            .isEqualTo(
                "int(\"intVal\", presentIf = !(whenEquals(\"hasPayload\", 0) or " +
                    "whenMaskedNot(\"mode\", -1, 4)), reader = ReaderIdCall.READ_ID)\n"
            )
    }

    @Test
    fun emitExpandedField_inheritsAndCombinesParentPresentIf() {
        val inherited =
            emitExpanded(
                ef = SchemaExpandedField(name = "inherited", type = "int"),
                parentPresentIf = "hasPayload == 1",
            )
        val combined =
            emitExpanded(
                ef = SchemaExpandedField(name = "combined", type = "int", presentIf = "mode == 2"),
                parentPresentIf = "hasPayload == 1",
            )
        assertThat(inherited)
            .isEqualTo("int(\"inherited\", presentIf = whenEquals(\"hasPayload\", 1))\n")
        assertThat(combined)
            .isEqualTo(
                "int(\"combined\", presentIf = !(whenMaskedNot(\"hasPayload\", -1, 1) or " +
                    "whenMaskedNot(\"mode\", -1, 2)))\n"
            )
    }

    @Test
    fun emitExpandedField_emitsMultiEntryIdUsesWithoutParentPresentIf() {
        val multiFloat =
            emitExpanded(
                ef =
                    SchemaExpandedField(
                        name = "multiFloat",
                        type = "float_or_id",
                        presentIf = "mode == 1",
                        idUses =
                            listOf(
                                SchemaIdUse(role = "REFERENCES", kind = "FLOAT"),
                                SchemaIdUse(role = "REFERENCES", kind = "INTEGER"),
                            ),
                    )
            )
        val multiInt =
            emitExpanded(
                ef =
                    SchemaExpandedField(
                        name = "multiInt",
                        type = "int",
                        presentIf = "mode == 2",
                        idUses =
                            listOf(
                                SchemaIdUse(role = "REFERENCES", kind = "TEXT"),
                                SchemaIdUse(role = "REFERENCES", kind = "COLOR"),
                            ),
                    )
            )
        assertThat(multiFloat)
            .isEqualTo(
                "floatOrId(\"multiFloat\", presentIf = whenEquals(\"mode\", 1), " +
                    "ids = listOf(references(kind = IdKind.FLOAT), " +
                    "references(kind = IdKind.INTEGER)))\n"
            )
        assertThat(multiInt)
            .isEqualTo(
                "int(\"multiInt\", ids = listOf(references(kind = IdKind.TEXT), " +
                    "references(kind = IdKind.COLOR)), presentIf = whenEquals(\"mode\", 2))\n"
            )
    }

    @Test
    fun emitExpandedField_rejectsUnsupportedFieldType() {
        assertThrows(IllegalStateException::class.java) {
            emitExpanded(ef = SchemaExpandedField(name = "bad", type = "string"))
        }
    }

    @Test
    fun emitExpandedField_rejectsReaderIdCallOnFloatOrIdAndMismatchedParent() {
        val readerEx =
            assertThrows(IllegalStateException::class.java) {
                emitExpanded(
                    ef =
                        SchemaExpandedField(
                            name = "badFloat",
                            type = "float_or_id",
                            readerIdCall = "READ_ID",
                        )
                )
            }
        assertThat(readerEx.message).contains("does not support readerIdCall")

        val mismatchEx =
            assertThrows(IllegalStateException::class.java) {
                helpers()
                    .emitExpandedField(
                        body = CodeBlock.builder(),
                        ef = SchemaExpandedField(name = "val1", type = "int"),
                        parentPresentIf = "mode == 1",
                        parentCompiled = null,
                        priorScalarFields = listOf(field("mode")),
                        priorBitIndex = emptyMap(),
                        allScalarFields = listOf(field("mode")),
                        allBitIndex = emptyMap(),
                    )
            }
        assertThat(mismatchEx.message).contains("must both be null or both be non-null")
    }

    @Test
    fun emitPaintOperationId_emitsCustomEncodingAndAlsoDereferencedBy() {
        val emitted =
            emitPaintId(
                v =
                    SchemaFieldValidation(
                        paintOperationIdKind = "BITMAP",
                        paintOperationIdAbsent = -1,
                        paintOperationIdDereferenced = true,
                        paintOperationIdAlsoDereferencedBy = "scaleType == 1",
                        paintOperationIdMutates = true,
                    ),
                presentIfExpr = "whenEquals(\"scaleType\", 1)",
                idEncoding = defaultIdEncoding(ptrDereference = 0x20000000, valueMask = 0xFFF),
            )
        assertThat(emitted).contains("reader = ReaderIdCall.READ_ID,")
        assertThat(emitted).contains("presentIf = whenEquals(\"scaleType\", 1),")
        assertThat(emitted)
            .contains(
                "BitRange(\"imageId\", lowBit = 0, bitCount = 12, " +
                    "id = mutates(kind = IdKind.BITMAP, absent = -1, isDereferenced = true, " +
                    "onlyIf = !(idWhenMasked(\"imageId\", 0x20000000, 0x20000000) or " +
                    "idWhenOneOf(\"scaleType\", 1))))"
            )
        assertThat(emitted)
            .contains(
                "BitRange(\"imageIdVariable\", lowBit = 0, bitCount = 12, " +
                    "id = references(kind = IdKind.INTEGER, " +
                    "onlyIf = (idWhenMasked(\"imageId\", 0x20000000, 0x20000000) or " +
                    "idWhenOneOf(\"scaleType\", 1))))"
            )
        assertThat(emitted).contains("BitRange(\"dereference\", lowBit = 29, bitCount = 1)")
        assertThat(emitted).doesNotContain("!((")
    }

    @Test
    fun emitPaintOperationId_emitsDefaultReferencesPath() {
        val emitted = emitPaintId(v = SchemaFieldValidation(paintOperationIdKind = "BITMAP"))
        assertThat(emitted).doesNotContain("presentIf =")
        assertThat(emitted).doesNotContain("absent =")
        assertThat(emitted).doesNotContain("isDereferenced =")
        assertThat(emitted)
            .contains(
                "BitRange(\"imageId\", lowBit = 0, bitCount = 28, " +
                    "id = references(kind = IdKind.BITMAP, " +
                    "onlyIf = !(idWhenMasked(\"imageId\", 0x10000000, 0x10000000))))"
            )
        assertThat(emitted)
            .contains(
                "BitRange(\"imageIdVariable\", lowBit = 0, bitCount = 28, " +
                    "id = references(kind = IdKind.INTEGER, " +
                    "onlyIf = idWhenMasked(\"imageId\", 0x10000000, 0x10000000)))"
            )
        assertThat(emitted).contains("BitRange(\"dereference\", lowBit = 28, bitCount = 1)")
    }

    @Test
    fun emitPaintOperationId_rejectsNegatedAlsoDereferencedBy() {
        val ex =
            assertThrows(IllegalStateException::class.java) {
                emitPaintId(
                    v =
                        SchemaFieldValidation(
                            paintOperationIdKind = "BITMAP",
                            paintOperationIdAlsoDereferencedBy = "!(scaleType == 1)",
                        )
                )
            }
        assertThat(ex.message).contains("Cannot combine negated")
    }

    @Test
    fun emitPaintOperationId_rejectsMissingOrMalformedIdEncoding() {
        val v = SchemaFieldValidation(paintOperationIdKind = "BITMAP")
        assertThrows(IllegalStateException::class.java) { emitPaintId(v = v, idEncoding = null) }
        assertThrows(IllegalStateException::class.java) {
            emitPaintId(v = v, idEncoding = defaultIdEncoding(ptrDereference = 0))
        }
        assertThrows(IllegalStateException::class.java) {
            emitPaintId(v = v, idEncoding = defaultIdEncoding(ptrDereference = 0x3))
        }
        assertThrows(IllegalStateException::class.java) {
            emitPaintId(v = v, idEncoding = defaultIdEncoding(valueMask = 0))
        }
        assertThrows(IllegalStateException::class.java) {
            emitPaintId(v = v, idEncoding = defaultIdEncoding(valueMask = 0x101))
        }
    }

    @Test
    fun emitPaintOperationId_rejectsIncompatibleValidationAndBitMetadata() {
        val badValidations =
            listOf(
                SchemaFieldValidation(
                    paintOperationIdKind = "BITMAP",
                    wireType = "short",
                ) to "wireType",
                SchemaFieldValidation(
                    paintOperationIdKind = "BITMAP",
                    domain = SchemaValueDomain(rangeStart = 0, rangeEnd = 1),
                ) to "domain",
                SchemaFieldValidation(
                    paintOperationIdKind = "BITMAP",
                    readerIdCall = "READ_ID",
                ) to "readerIdCall",
                SchemaFieldValidation(
                    paintOperationIdKind = "BITMAP",
                    idUse = SchemaIdUse(role = "REFERENCES", kind = "BITMAP"),
                ) to "idUse",
            )
        for ((badVal, expectedToken) in badValidations) {
            val ex = assertThrows(IllegalStateException::class.java) { emitPaintId(v = badVal) }
            assertThat(ex.message).contains(expectedToken)
        }

        val withBitsField =
            field(
                name = "imageId",
                bits = listOf(SchemaBitField(name = "lo", range = "0..7")),
            )
        val bitsEx =
            assertThrows(IllegalStateException::class.java) {
                emitPaintId(
                    v = SchemaFieldValidation(paintOperationIdKind = "BITMAP"),
                    allFields = listOf(withBitsField),
                )
            }
        assertThat(bitsEx.message).contains("field.bits")
    }

    @Test
    fun emitPaintOperationId_rejectsOverlappingPtrDereferenceAndValueMask() {
        val v = SchemaFieldValidation(paintOperationIdKind = "BITMAP")
        for (badMask in listOf(-1, 0x1FFFFFFF)) {
            val ex =
                assertThrows(IllegalStateException::class.java) {
                    emitPaintId(
                        v = v,
                        idEncoding =
                            defaultIdEncoding(ptrDereference = 0x10000000, valueMask = badMask),
                    )
                }
            assertThat(ex.message).contains("must not overlap")
        }
    }

    @Test
    fun emitSparseParameters_emitsNonContiguousIdsAndIntCountKey() {
        val emitted =
            emitSparse(
                op = sparseOp(sparseCountType = "int", sparseKeyType = "int"),
                params =
                    listOf(
                        SchemaSparseParam(id = 1, name = "plainFloat", type = "float"),
                        SchemaSparseParam(id = 3, name = "dynFloat", type = "float_or_id"),
                        SchemaSparseParam(id = 4, name = "flag", type = "boolean"),
                        SchemaSparseParam(
                            id = 5,
                            name = "id",
                            type = "int",
                            role = "idRef",
                            idKind = "text",
                        ),
                        SchemaSparseParam(
                            id = 7,
                            name = "ignoredRole",
                            type = "int",
                            role = "idRef",
                            idKind = "text",
                            validation =
                                SchemaSparseParamValidation(idUse = SchemaIdUse(role = "NONE")),
                        ),
                        SchemaSparseParam(
                            id = 9,
                            name = "axes",
                            type = "int[]",
                            lengthType = "ubyte",
                            validation = SchemaSparseParamValidation(limit = "NONE"),
                        ),
                    ),
            )
        assertThat(emitted).contains("structs(\"parameters\", limit = null, count = INT_COUNT) {")
        assertThat(emitted)
            .contains("int(\"id\", requiredValues = ValueDomain.of(1, 3, 4, 5, 7, 9))")
        assertThat(emitted)
            .contains(
                "int(name = \"ownId\", id = references(kind = IdKind.TEXT), " +
                    "presentIf = whenEquals(\"id\", 5), reader = ReaderIdCall.NONE)"
            )
        assertThat(emitted).contains("int(\"intValue\", presentIf = whenEquals(\"id\", 7))")
        assertThat(emitted).contains("floatOrId(\"floatValue\", presentIf = whenEquals(\"id\", 3))")
        assertThat(emitted).contains("float(\"rawFloatValue\", presentIf = whenEquals(\"id\", 1))")
        assertThat(emitted).contains("boolean(\"booleanValue\", presentIf = whenEquals(\"id\", 4))")
        assertThat(emitted)
            .contains(
                "array(name = \"axes\", element = WireType.INT, limit = null, " +
                    "count = CountSource.Prefix(WireType.BYTE), presentIf = whenEquals(\"id\", 9))"
            )
    }

    @Test
    fun emitSparseParameters_emitsContiguousRangeAndArrayLimits() {
        val emitted =
            emitSparse(
                params =
                    listOf(
                        SchemaSparseParam(id = 0, name = "a", type = "int"),
                        SchemaSparseParam(
                            id = 1,
                            name = "ignoredId",
                            type = "int",
                            role = "idRef",
                            idKind = "text",
                            ignored = true,
                        ),
                        SchemaSparseParam(id = 2, name = "onlyFloat", type = "float"),
                        SchemaSparseParam(
                            id = 3,
                            name = "fontAxis",
                            type = "float_or_id[]",
                            validation = SchemaSparseParamValidation(limit = "FONT_AXES"),
                        ),
                        SchemaSparseParam(id = 4, name = "shortVals", type = "short[]"),
                    )
            )
        assertThat(emitted).contains("byte(\"id\", requiredValues = ValueDomain.range(0..4))")
        assertThat(emitted).contains("int(\"intValue\", presentIf = whenOneOf(\"id\", 0, 1))")
        assertThat(emitted).contains("float(\"floatValue\", presentIf = whenEquals(\"id\", 2))")
        assertThat(emitted)
            .contains(
                "array(name = \"fontAxis\", element = WireType.FLOAT_OR_ID, " +
                    "limit = LimitKey.FONT_AXES, count = SHORT_COUNT, " +
                    "presentIf = whenEquals(\"id\", 3))"
            )
        assertThat(emitted)
            .contains(
                "array(name = \"shortVals\", element = WireType.SHORT, limit = null, " +
                    "count = SHORT_COUNT, presentIf = whenEquals(\"id\", 4))"
            )
    }

    @Test
    fun emitSparseParameters_rejectsInvalidKeyTypeAndDuplicateIds() {
        assertThrows(IllegalStateException::class.java) {
            emitSparse(
                op = sparseOp(sparseKeyType = "short"),
                params = listOf(SchemaSparseParam(id = 0, name = "a", type = "int")),
            )
        }
        assertThrows(IllegalStateException::class.java) {
            emitSparse(
                params =
                    listOf(
                        SchemaSparseParam(id = 0, name = "a", type = "int"),
                        SchemaSparseParam(id = 0, name = "b", type = "int"),
                    )
            )
        }
    }

    @Test
    fun emitSparseParameters_rejectsInvalidSparseParamTypesAndIdRole() {
        assertThrows(IllegalStateException::class.java) {
            emitSparse(
                params =
                    listOf(
                        SchemaSparseParam(
                            id = 0,
                            name = "badRef",
                            type = "float",
                            role = "idRef",
                            idKind = "float",
                        )
                    )
            )
        }
        assertThrows(IllegalStateException::class.java) {
            emitSparse(
                params = listOf(SchemaSparseParam(id = 0, name = "badScalar", type = "string"))
            )
        }
        assertThrows(IllegalStateException::class.java) {
            emitSparse(
                params = listOf(SchemaSparseParam(id = 0, name = "badArray", type = "float[]"))
            )
        }
    }

    @Test
    fun emitSparseParameters_renamesArrayNamedIdWhenRoleSuppressed() {
        val emitted =
            emitSparse(
                params =
                    listOf(
                        SchemaSparseParam(
                            id = 1,
                            name = "id",
                            type = "int[]",
                            role = "idRef",
                            idKind = "text",
                            validation =
                                SchemaSparseParamValidation(idUse = SchemaIdUse(role = "NONE")),
                        )
                    )
            )
        assertThat(emitted)
            .contains(
                "array(name = \"ownId\", element = WireType.INT, limit = null, " +
                    "count = SHORT_COUNT, presentIf = whenEquals(\"id\", 1))"
            )
    }

    @Test
    fun emitSparseParameters_rejectsArrayWithIdOrReaderMetadata() {
        val badParams =
            listOf(
                SchemaSparseParam(
                    id = 1,
                    name = "refs",
                    type = "int[]",
                    role = "idRef",
                    idKind = "int",
                ),
                SchemaSparseParam(
                    id = 1,
                    name = "refs",
                    type = "int[]",
                    validation =
                        SchemaSparseParamValidation(
                            idUse = SchemaIdUse(role = "REFERENCES", kind = "TEXT")
                        ),
                ),
                SchemaSparseParam(
                    id = 1,
                    name = "refs",
                    type = "int[]",
                    validation = SchemaSparseParamValidation(readerIdCall = "READ_ID"),
                ),
            )
        for (badParam in badParams) {
            val ex =
                assertThrows(IllegalStateException::class.java) {
                    emitSparse(params = listOf(badParam))
                }
            assertThat(ex.message).contains("does not support ID role, idUse, or readerIdCall")
        }
    }

    @Test
    fun emitSparseParameters_routesIgnoredFloatOrIdAsPlainFloat() {
        val emitted =
            emitSparse(
                params =
                    listOf(
                        SchemaSparseParam(id = 1, name = "active", type = "float_or_id"),
                        SchemaSparseParam(
                            id = 2,
                            name = "legacy",
                            type = "float_or_id",
                            ignored = true,
                        ),
                        SchemaSparseParam(
                            id = 3,
                            name = "legacyArr",
                            type = "float_or_id[]",
                            ignored = true,
                        ),
                    )
            )
        assertThat(emitted).contains("floatOrId(\"floatValue\", presentIf = whenEquals(\"id\", 1))")
        assertThat(emitted).contains("float(\"rawFloatValue\", presentIf = whenEquals(\"id\", 2))")
        assertThat(emitted)
            .contains(
                "array(name = \"legacyArr\", element = WireType.FLOAT, limit = null, " +
                    "count = SHORT_COUNT, presentIf = whenEquals(\"id\", 3))"
            )
    }

    @Test
    fun emitSparseParameters_rejectsExplicitIdUseOnIgnoredParams() {
        val ignoredArray =
            SchemaSparseParam(
                id = 1,
                name = "refs",
                type = "int[]",
                ignored = true,
                validation =
                    SchemaSparseParamValidation(
                        idUse = SchemaIdUse(role = "REFERENCES", kind = "TEXT")
                    ),
            )
        val arrayEx =
            assertThrows(IllegalStateException::class.java) {
                emitSparse(params = listOf(ignoredArray))
            }
        assertThat(arrayEx.message).contains("does not support ID role, idUse, or readerIdCall")

        val ignoredScalar =
            SchemaSparseParam(
                id = 2,
                name = "legacyRef",
                type = "int",
                ignored = true,
                validation =
                    SchemaSparseParamValidation(
                        idUse = SchemaIdUse(role = "REFERENCES", kind = "TEXT")
                    ),
            )
        val scalarEx =
            assertThrows(IllegalStateException::class.java) {
                emitSparse(params = listOf(ignoredScalar))
            }
        assertThat(scalarEx.message).contains("cannot specify non-NONE validation.idUse")
    }

    @Test
    fun emitSparseParameters_rejectsCollidingGeneratedFieldNames() {
        val ownIdCollision =
            assertThrows(IllegalStateException::class.java) {
                emitSparse(
                    params =
                        listOf(
                            SchemaSparseParam(id = 1, name = "id", type = "int", role = "idDef"),
                            SchemaSparseParam(id = 2, name = "ownId", type = "int", role = "idRef"),
                        )
                )
            }
        assertThat(ownIdCollision.message)
            .contains("Duplicate generated sparse parameter field name 'ownId'")

        val groupCollision =
            assertThrows(IllegalStateException::class.java) {
                emitSparse(
                    params =
                        listOf(
                            SchemaSparseParam(
                                id = 1,
                                name = "intValue",
                                type = "int",
                                role = "idRef",
                            ),
                            SchemaSparseParam(id = 2, name = "plain", type = "int"),
                        )
                )
            }
        assertThat(groupCollision.message)
            .contains("Duplicate generated sparse parameter field name 'intValue'")

        val dupArrayCollision =
            assertThrows(IllegalStateException::class.java) {
                emitSparse(
                    params =
                        listOf(
                            SchemaSparseParam(id = 1, name = "items", type = "int[]"),
                            SchemaSparseParam(id = 2, name = "items", type = "short[]"),
                        )
                )
            }
        assertThat(dupArrayCollision.message)
            .contains("Duplicate generated sparse parameter field name 'items'")
    }

    @Test
    fun emitSparseParameters_rejectsEmptySignedByteAndOutOfRangeByteKeys() {
        val emptyEx =
            assertThrows(IllegalStateException::class.java) { emitSparse(params = emptyList()) }
        assertThat(emptyEx.message).contains("must not be empty")

        val signedByteEx =
            assertThrows(IllegalStateException::class.java) {
                emitSparse(
                    params = listOf(SchemaSparseParam(id = 1, name = "a", type = "int")),
                    op = sparseOp(sparseKeyType = "byte"),
                )
            }
        assertThat(signedByteEx.message).contains("Unsupported sparseKeyType 'byte'")

        for (badId in listOf(-1, 256)) {
            val boundsEx =
                assertThrows(IllegalStateException::class.java) {
                    emitSparse(
                        params = listOf(SchemaSparseParam(id = badId, name = "a", type = "int"))
                    )
                }
            assertThat(boundsEx.message).contains("must be in 0..255")
        }
    }

    @Test
    fun emitSparseParameters_usesValueDomainOfForSingleElementAndWideIntKeys() {
        val single =
            emitSparse(params = listOf(SchemaSparseParam(id = 5, name = "a", type = "int")))
        assertThat(single).contains("byte(\"id\", requiredValues = ValueDomain.of(5))")

        val wideInt =
            emitSparse(
                params =
                    listOf(
                        SchemaSparseParam(id = Int.MIN_VALUE, name = "lo", type = "int"),
                        SchemaSparseParam(id = Int.MAX_VALUE, name = "hi", type = "int"),
                    ),
                op = sparseOp(sparseKeyType = "int"),
            )
        assertThat(wideInt)
            .contains(
                "int(\"id\", requiredValues = ValueDomain.of(${Int.MIN_VALUE}, ${Int.MAX_VALUE}))"
            )
    }

    @Test
    fun emitSparseParameters_rejectsUnsupportedLimitAndReaderIdCallOnScalars() {
        val idWithLimit =
            SchemaSparseParam(
                id = 1,
                name = "ref",
                type = "int",
                role = "idRef",
                idKind = "text",
                validation = SchemaSparseParamValidation(limit = "STRING_BYTES"),
            )
        val idLimitEx =
            assertThrows(IllegalStateException::class.java) {
                emitSparse(params = listOf(idWithLimit))
            }
        assertThat(idLimitEx.message).contains("does not support limit")

        val plainWithLimit =
            SchemaSparseParam(
                id = 2,
                name = "count",
                type = "int",
                validation = SchemaSparseParamValidation(limit = "STRING_BYTES"),
            )
        val plainLimitEx =
            assertThrows(IllegalStateException::class.java) {
                emitSparse(params = listOf(plainWithLimit))
            }
        assertThat(plainLimitEx.message).contains("does not support limit")

        val plainWithReader =
            SchemaSparseParam(
                id = 3,
                name = "count",
                type = "int",
                validation = SchemaSparseParamValidation(readerIdCall = "READ_ID"),
            )
        val plainReaderEx =
            assertThrows(IllegalStateException::class.java) {
                emitSparse(params = listOf(plainWithReader))
            }
        assertThat(plainReaderEx.message).contains("does not support readerIdCall")
    }

    @Test
    fun resolveFieldIdUses_skipsNoneEntriesInIdUsesList() {
        val h = helpers()
        assertThat(
                h.resolveFieldIdUses(
                    field("mixed"),
                    SchemaFieldValidation(
                        idUses =
                            listOf(
                                SchemaIdUse(role = "NONE"),
                                SchemaIdUse(role = "REFERENCES", kind = "COLOR"),
                            )
                    ),
                    emptyList(),
                    emptyMap(),
                )
            )
            .containsExactly("references(kind = IdKind.COLOR)")
        assertThat(
                h.resolveFieldIdUses(
                    field("allNone"),
                    SchemaFieldValidation(idUses = listOf(SchemaIdUse(role = "NONE"))),
                    emptyList(),
                    emptyMap(),
                )
            )
            .isEmpty()
    }

    @Test
    fun resolveFieldIdUses_rejectsIncompatibleDefinesAttributes() {
        val incompatible =
            listOf(
                SchemaIdUse(role = "DEFINES", kind = "LIST") to "LIST",
                SchemaIdUse(role = "DEFINES", isDereferenced = true) to "isDereferenced",
                SchemaIdUse(role = "DEFINES", createsIfAbsent = true) to "createsIfAbsent",
                SchemaIdUse(role = "DEFINES", encoding = "NAN_FLOAT") to "encoding",
                SchemaIdUse(role = "DEFINES", firstApiLevel = 7) to "firstApiLevel",
            )
        for ((badUse, expectedToken) in incompatible) {
            val ex =
                assertThrows(IllegalStateException::class.java) {
                    helpers()
                        .resolveFieldIdUses(
                            field("x"),
                            SchemaFieldValidation(idUse = badUse),
                            emptyList(),
                            emptyMap(),
                        )
                }
            assertThat(ex.message).contains(expectedToken)
        }
        val inferredListEx =
            assertThrows(IllegalStateException::class.java) {
                helpers()
                    .resolveFieldIdUses(
                        field("listDef", role = "idDef", idKind = "list"),
                        null,
                        emptyList(),
                        emptyMap(),
                    )
            }
        assertThat(inferredListEx.message).contains("LIST")
    }

    @Test
    fun resolveFieldIdUses_rejectsIncompatibleReferencesAttributes() {
        val incompatible =
            listOf(
                SchemaIdUse(role = "REFERENCES", scope = "CONTAINER") to "scope",
                SchemaIdUse(role = "REFERENCES", createsIfAbsent = true) to "createsIfAbsent",
                SchemaIdUse(role = "REFERENCES", initialValueOpcode = 10) to "initialValueOpcode",
            )
        for ((badUse, expectedToken) in incompatible) {
            val ex =
                assertThrows(IllegalStateException::class.java) {
                    helpers()
                        .resolveFieldIdUses(
                            field("x"),
                            SchemaFieldValidation(idUse = badUse),
                            emptyList(),
                            emptyMap(),
                        )
                }
            assertThat(ex.message).contains(expectedToken)
        }
    }

    @Test
    fun resolveFieldIdUses_rejectsIncompatibleMutatesAttributes() {
        val incompatible =
            listOf(
                SchemaIdUse(
                    role = "MUTATES",
                    isDereferenced = true,
                    createsIfAbsent = true,
                ) to "cannot combine isDereferenced and createsIfAbsent",
                SchemaIdUse(role = "MUTATES", scope = "CONTAINER") to "scope",
                SchemaIdUse(role = "MUTATES", encoding = "NAN_FLOAT") to "encoding",
                SchemaIdUse(role = "MUTATES", firstApiLevel = 7) to "firstApiLevel",
                SchemaIdUse(role = "MUTATES", initialValueOpcode = 10) to "initialValueOpcode",
            )
        for ((badUse, expectedToken) in incompatible) {
            val ex =
                assertThrows(IllegalStateException::class.java) {
                    helpers()
                        .resolveFieldIdUses(
                            field("x"),
                            SchemaFieldValidation(idUse = badUse),
                            emptyList(),
                            emptyMap(),
                        )
                }
            assertThat(ex.message).contains(expectedToken)
        }
    }

    @Test
    fun resolveFieldIdUses_andNestedContent_rejectUnknownEnumValues() {
        val badIdUses =
            listOf(
                SchemaIdUse(role = "REFERENCES", kind = "BOGUS") to "Unknown IdKind",
                SchemaIdUse(role = "DEFINES", scope = "LOCAL") to "Unknown IdScope",
                SchemaIdUse(role = "REFERENCES", encoding = "FLOAT_NAN") to "Unknown IdEncoding",
            )
        for ((badUse, expectedToken) in badIdUses) {
            val ex =
                assertThrows(IllegalStateException::class.java) {
                    helpers()
                        .resolveFieldIdUses(
                            field("x"),
                            SchemaFieldValidation(idUse = badUse),
                            emptyList(),
                            emptyMap(),
                        )
                }
            assertThat(ex.message).contains(expectedToken)
        }

        val badNestedEx =
            assertThrows(IllegalStateException::class.java) {
                helpers()
                    .resolveNestedContentExpr(
                        field("data", "bytes"),
                        SchemaFieldValidation(nestedContent = "BOGUS"),
                    )
            }
        assertThat(badNestedEx.message).contains("Unknown nestedContent")
    }
}
