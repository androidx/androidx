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
import org.junit.Assert.assertThrows
import org.junit.Test

class ValidatorFieldSpecHelpersTest {

    private val compiler = ValidatorConditionCompiler()

    private fun helpers() = ValidatorFieldSpecHelpers(compiler)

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
