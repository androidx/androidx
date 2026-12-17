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

import androidx.compose.remote.generator.codegen.CanonicalTerm
import androidx.compose.remote.generator.codegen.CompiledCondition
import androidx.compose.remote.generator.codegen.ValidatorConditionCompiler
import androidx.kruth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test

class ValidatorConditionCompilerTest {

    private val compiler = ValidatorConditionCompiler()

    private fun field(
        name: String,
        type: String = "int",
        bits: List<SchemaBitField>? = null,
        validation: SchemaFieldValidation? = null,
    ): SchemaField =
        SchemaField(
            name = name,
            type = type,
            description = "",
            enumValues = null,
            bits = bits,
            validation = validation,
        )

    private fun flagsField(): SchemaField =
        field(
            name = "flags",
            bits =
                listOf(
                    SchemaBitField(name = "mode", range = "0..3", signed = false),
                    SchemaBitField(name = "signedOffset", range = "8..15", signed = true),
                    SchemaBitField(name = "version", range = "16..31", signed = true),
                ),
        )

    private fun wireWidthFields(): List<SchemaField> =
        listOf(
            field("smallByte", type = "byte"),
            field("flag", type = "boolean"),
            field("adjustment", type = "short"),
            field("overriddenShort", validation = SchemaFieldValidation(wireType = "short")),
            field(
                name = "capabilities",
                type = "long",
                bits =
                    listOf(
                        SchemaBitField(name = "capBit", range = "0..3", signed = false),
                        SchemaBitField(name = "capVersion", range = "16..31", signed = true),
                    ),
            ),
        )

    private fun compileResult(
        rawExpr: String,
        allFields: List<SchemaField>,
        forIdUse: Boolean = false,
    ): CompiledCondition {
        val scalarFields = allFields.filter(compiler::isEmittedScalarField)
        return compiler.compileCondition(
            rawExpr,
            scalarFields,
            compiler.buildBitIndex(scalarFields),
            forIdUse,
        )
    }

    private fun compile(
        rawExpr: String,
        allFields: List<SchemaField>,
        forIdUse: Boolean = false,
    ): String = compileResult(rawExpr, allFields, forIdUse).code

    @Test
    fun compileCondition_emitsSimpleEqualityAndIdUsePredicates() {
        val fields = listOf(field("kind"))
        assertThat(compile("kind == 2", fields)).isEqualTo("whenEquals(\"kind\", 2)")
        assertThat(compile("kind == 2", fields, forIdUse = true))
            .isEqualTo("idWhenOneOf(\"kind\", 2)")
    }

    @Test
    fun compileCondition_collapsesOrAndChainsOnRealFields() {
        val fields = listOf(field("kind"))
        assertThat(compile("kind == 1 || kind == 3", fields)).isEqualTo("whenOneOf(\"kind\", 1, 3)")
        assertThat(compile("kind != 0 && kind != 4", fields))
            .isEqualTo("!whenOneOf(\"kind\", 0, 4)")
        assertThat(compile("kind == canonicalNan || kind == 1", fields))
            .isEqualTo("whenOneOf(\"kind\", WireIds.CANONICAL_NAN, 1)")
        assertThat(compile("kind == 1 || kind == 1 || kind == 3", fields))
            .isEqualTo("whenOneOf(\"kind\", 1, 3)")
        assertThat(compile("kind != 0 && kind != 0 && kind != 4", fields))
            .isEqualTo("!whenOneOf(\"kind\", 0, 4)")
    }

    @Test
    fun compileCondition_doesNotCollapseBitfieldChainsToWhenOneOf() {
        val fields = listOf(flagsField())
        assertThat(compile("mode == 1 || mode == 2", fields))
            .isEqualTo("whenMasked(\"flags\", 15, 1) or whenMasked(\"flags\", 15, 2)")
        assertThat(compile("mode != 0 && mode != 1", fields))
            .isEqualTo("!(whenMasked(\"flags\", 15, 0) or whenMasked(\"flags\", 15, 1))")
    }

    @Test
    fun compileCondition_masksSignedNegativeBitfieldValues() {
        val fields = listOf(flagsField())
        assertThat(compile("signedOffset == -1", fields))
            .isEqualTo("whenMasked(\"flags\", 0xFF00, 0xFF00)")
        assertThat(compile("version == -1", fields))
            .isEqualTo("whenMasked(\"flags\", 0xFFFF0000.toInt(), 0xFFFF0000.toInt())")
    }

    @Test
    fun compileCondition_compilesBitmaskAndShiftComparisons() {
        val fields = listOf(flagsField(), field("tag", type = "short"), field("majorVersion"))
        assertThat(compile("(flags & ~0xFF) != 0", fields))
            .isEqualTo("whenMaskedNot(\"flags\", 0xFFFFFF00.toInt(), 0)")
        assertThat(compile("(tag >> 10) == 2", fields))
            .isEqualTo("whenMasked(\"tag\", 0xFC00, 0x800)")
        assertThat(compile("(majorVersion >> 16) == -1", fields))
            .isEqualTo("whenMasked(\"majorVersion\", 0xFFFF0000.toInt(), 0xFFFF0000.toInt())")
    }

    @Test
    fun compileCondition_compilesLessThanAndGreaterOrEqualThresholds() {
        val fields = listOf(flagsField(), field("majorVersion"))
        assertThat(compile("majorVersion < 65536", fields))
            .isEqualTo(
                "(whenMasked(\"majorVersion\", Int.MIN_VALUE, Int.MIN_VALUE) or " +
                    "whenMasked(\"majorVersion\", 0x7FFF0000, 0))"
            )
        assertThat(compile("(majorVersion) < 65536", fields))
            .isEqualTo(
                "(whenMasked(\"majorVersion\", Int.MIN_VALUE, Int.MIN_VALUE) or " +
                    "whenMasked(\"majorVersion\", 0x7FFF0000, 0))"
            )
        assertThat(compile("majorVersion >= 65536", fields))
            .isEqualTo(
                "!(whenMasked(\"majorVersion\", Int.MIN_VALUE, Int.MIN_VALUE) or " +
                    "whenMasked(\"majorVersion\", 0x7FFF0000, 0))"
            )
        assertThat(compile("version >= 1", fields))
            .isEqualTo(
                "!(whenMasked(\"flags\", 0xFFFF.inv(), 0) or " +
                    "whenMasked(\"flags\", Int.MIN_VALUE, Int.MIN_VALUE))"
            )
    }

    @Test
    fun compileCondition_compilesNegatedAndThresholdConjunctions() {
        val fields = listOf(flagsField(), field("majorVersion"), field("kind"), field("dataType"))
        assertThat(compile("!(kind == 1) && dataType == 2", fields))
            .isEqualTo("!(whenEquals(\"kind\", 1) or whenMaskedNot(\"dataType\", -1, 2))")
        assertThat(compile("majorVersion >= 65536 && kind == 1", fields))
            .isEqualTo(
                "!((whenMasked(\"majorVersion\", Int.MIN_VALUE, Int.MIN_VALUE) or " +
                    "whenMasked(\"majorVersion\", 0x7FFF0000, 0)) or " +
                    "whenMaskedNot(\"kind\", -1, 1))"
            )
        assertThat(compile("version >= 1 && kind == 1", fields))
            .isEqualTo(
                "!((whenMasked(\"flags\", 0xFFFF.inv(), 0) or " +
                    "whenMasked(\"flags\", Int.MIN_VALUE, Int.MIN_VALUE)) or " +
                    "whenMaskedNot(\"kind\", -1, 1))"
            )
    }

    @Test
    fun compileCondition_rejectsCompoundShiftAndMaskAtom() {
        val fields = listOf(field("tag", type = "short"))
        assertThrows(IllegalStateException::class.java) {
            compile("((tag >> 10) & 0x3F) == 5", fields)
        }
    }

    @Test
    fun compileCondition_rejectsLeftShiftOperator() {
        val fields = listOf(field("flags"))
        assertThrows(IllegalStateException::class.java) { compile("(flags << 1) == 4", fields) }
    }

    @Test
    fun compileCondition_rejectsOutOfRangeBitfieldAndShiftValues() {
        val fields =
            listOf(
                field("flags", bits = listOf(SchemaBitField(name = "mode", range = "0..3"))),
                field("tag", type = "short"),
            )
        assertThrows(IllegalStateException::class.java) { compile("mode == 16", fields) }
        assertThrows(IllegalStateException::class.java) { compile("mode == -1", fields) }
        assertThrows(IllegalStateException::class.java) { compile("(tag >> 10) == -1", fields) }
    }

    @Test
    fun compileCondition_rejectsNegatedOperandInOr() {
        val fields = listOf(field("a"), field("b"), field("majorVersion"))
        for (expr in
            listOf(
                "!(a == 1) || b == 2",
                "(a != 1 && a != 2) || b == 3",
                "majorVersion >= 65536 || a == 1",
            )) {
            val ex = assertThrows(IllegalStateException::class.java) { compile(expr, fields) }
            assertThat(ex.message).contains("Cannot combine negated condition")
        }
    }

    @Test
    fun compileCondition_rejectsNegatedDeMorganOperandInAnd() {
        val fields = listOf(field("a"), field("b"), field("c"), field("majorVersion"))
        for (expr in listOf("majorVersion < 65536 && a == 1", "!(a == 1 && b == 2) && c == 3")) {
            val ex = assertThrows(IllegalStateException::class.java) { compile(expr, fields) }
            assertThat(ex.message).contains("Cannot combine negated condition")
        }
    }

    @Test
    fun compileCondition_flattensAssociativeParenthesizedAndChains() {
        val fields = listOf(field("a"), field("b"), field("c"))
        assertThat(compile("(a == 1 && b == 2) && c == 3", fields))
            .isEqualTo(
                "!(whenMaskedNot(\"a\", -1, 1) or whenMaskedNot(\"b\", -1, 2) or " +
                    "whenMaskedNot(\"c\", -1, 3))"
            )
        assertThat(compile("(a != 1 && a != 2) && (a != 3)", fields))
            .isEqualTo("!whenOneOf(\"a\", 1, 2, 3)")
    }

    @Test
    fun compileCondition_rejectsNegatedAndBranchInsideOr() {
        val fields = listOf(field("a"), field("b"))
        val ex =
            assertThrows(IllegalStateException::class.java) {
                compile("a == 1 && b == 2 || a == 3", fields)
            }
        assertThat(ex.message).contains("Cannot combine negated condition")
    }

    @Test
    fun compileCondition_rejectsOrNestedInsideAnd() {
        val fields = listOf(field("a"), field("b"), field("c"))
        val ex =
            assertThrows(IllegalStateException::class.java) {
                compile("(a == 1 || b == 2) && c == 3", fields)
            }
        assertThat(ex.message).contains("Cannot negate compound condition")
    }

    @Test
    fun compileCondition_parsesNegativeAndFull32BitHexLiterals() {
        val fields = listOf(field("value"))
        assertThat(compile("value == -0x10", fields)).isEqualTo("whenEquals(\"value\", -16)")
        assertThat(compile("value == -0x80000000", fields))
            .isEqualTo("whenEquals(\"value\", Int.MIN_VALUE)")
        assertThat(compile("value == 0xFFFFFFFF", fields)).isEqualTo("whenEquals(\"value\", -1)")
    }

    @Test
    fun compileCondition_rightShiftRespectsEffectiveWireType() {
        val fields =
            listOf(
                field("smallByte", type = "byte"),
                field("overriddenShort", validation = SchemaFieldValidation(wireType = "short")),
            )
        assertThat(compile("(overriddenShort >> 10) == 2", fields))
            .isEqualTo("whenMasked(\"overriddenShort\", 0xFC00, 0x800)")
        assertThat(compile("(smallByte >> 4) == 3", fields))
            .isEqualTo("whenMasked(\"smallByte\", 240, 48)")
        val ex =
            assertThrows(IllegalStateException::class.java) {
                compile("(smallByte >> 4) == 16", fields)
            }
        assertThat(ex.message).contains("out of range")
    }

    @Test
    fun compileCondition_rejectsOutOfRangeHexLiterals() {
        val fields = listOf(field("value"))
        for (badLiteral in listOf("0x1FFFFFFFF", "0x100000000", "-0x80000001", "0x-1")) {
            val ex =
                assertThrows(IllegalStateException::class.java) {
                    compile("value == $badLiteral", fields)
                }
            assertThat(ex.message).contains("Invalid or out-of-range 32-bit integer")
        }
    }

    @Test
    fun compileCondition_rejectsUnsatisfiableBitmaskComparisons() {
        val fields = listOf(field("flags"))
        for (expr in listOf("(flags & 0x0F) == 0x10", "(flags & 0x0F) != 0x10")) {
            val ex = assertThrows(IllegalStateException::class.java) { compile(expr, fields) }
            assertThat(ex.message).contains("Unsatisfiable bitmask comparison")
        }
    }

    @Test
    fun compileCondition_allowsUnsignedWireWidthBoundaries() {
        val fields = wireWidthFields()
        assertThat(compile("smallByte == 0", fields)).isEqualTo("whenEquals(\"smallByte\", 0)")
        assertThat(compile("smallByte == 255", fields)).isEqualTo("whenEquals(\"smallByte\", 255)")
        assertThat(compile("flag == 0", fields)).isEqualTo("whenEquals(\"flag\", 0)")
        assertThat(compile("flag == 1", fields)).isEqualTo("whenEquals(\"flag\", 1)")
        assertThat(compile("adjustment == 0", fields)).isEqualTo("whenEquals(\"adjustment\", 0)")
        assertThat(compile("adjustment == 0xFFFF", fields))
            .isEqualTo("whenEquals(\"adjustment\", 0xFFFF)")
        assertThat(compile("smallByte == 0 || smallByte == 255", fields))
            .isEqualTo("whenOneOf(\"smallByte\", 0, 255)")
        assertThat(compile("flag == 0 || flag == 1", fields)).isEqualTo("whenOneOf(\"flag\", 0, 1)")
        assertThat(compile("adjustment == 0 || adjustment == 0xFFFF", fields))
            .isEqualTo("whenOneOf(\"adjustment\", 0, 0xFFFF)")
    }

    @Test
    fun compileCondition_rejectsOutOfRangeShortComparisons() {
        val fields = wireWidthFields()
        for (badShort in
            listOf(
                "adjustment == -1",
                "adjustment != -1",
                "adjustment == 0x10000",
                "overriddenShort == -1",
                "(adjustment & ~0xFF) == -256",
            )) {
            val ex = assertThrows(IllegalStateException::class.java) { compile(badShort, fields) }
            assertThat(ex.message).contains("out of range [0..65535]")
        }
    }

    @Test
    fun compileCondition_rejectsOutOfRangeByteAndBooleanComparisons() {
        val fields = wireWidthFields()
        for (badByte in
            listOf("smallByte == 256", "smallByte == -1", "(smallByte & 0xFFFF) == 256")) {
            val ex = assertThrows(IllegalStateException::class.java) { compile(badByte, fields) }
            assertThat(ex.message).contains("out of range [0..255]")
        }
        for (badBool in listOf("flag == 2", "flag == -1", "(flag & 0xFF) == 2")) {
            val ex = assertThrows(IllegalStateException::class.java) { compile(badBool, fields) }
            assertThat(ex.message).contains("out of range [0..1]")
        }
    }

    @Test
    fun compileCondition_rejects64BitLongComparisons() {
        val fields = wireWidthFields()
        for (badLong in
            listOf(
                "capabilities == 2",
                "capabilities != 2",
                "capabilities == 1 || capabilities == 2",
                "capabilities != 1 && capabilities != 2",
                "(capabilities & 1) == 1",
                "capBit == 1",
            )) {
            val ex = assertThrows(IllegalStateException::class.java) { compile(badLong, fields) }
            assertThat(ex.message).contains("64-bit")
        }
    }

    @Test
    fun compileCondition_rejectsUnsupportedShiftAndThresholdTypes() {
        val fields = wireWidthFields()
        for (badShift in listOf("(capabilities >> 0) == 2", "(flag >> 0) == 1")) {
            val ex = assertThrows(IllegalStateException::class.java) { compile(badShift, fields) }
            assertThat(ex.message).contains("Right-shift condition")
        }
        for (badThreshold in
            listOf(
                "capabilities < 65536",
                "capabilities >= 65536",
                "adjustment < 65536",
                "adjustment >= 65536",
                "capVersion >= 1",
                "capVersion >= 1 && adjustment == 1",
            )) {
            assertThrows(IllegalStateException::class.java) { compile(badThreshold, fields) }
        }
    }

    @Test
    fun compileCondition_rejectsOutOfRangeValuesInCollapsedChains() {
        val fields = wireWidthFields()
        val orShortEx =
            assertThrows(IllegalStateException::class.java) {
                compile("adjustment == 0 || adjustment == -1", fields)
            }
        assertThat(orShortEx.message).contains("out of range [0..65535]")

        val orByteEx =
            assertThrows(IllegalStateException::class.java) {
                compile("smallByte == 1 || smallByte == 256", fields)
            }
        assertThat(orByteEx.message).contains("out of range [0..255]")

        val andByteEx =
            assertThrows(IllegalStateException::class.java) {
                compile("smallByte != 0 && smallByte != 256", fields)
            }
        assertThat(andByteEx.message).contains("out of range [0..255]")
    }

    @Test
    fun compileCondition_rejectsUndeclaredFields() {
        val fields = listOf(field("id"))
        for (badExpr in
            listOf(
                "noSuchField == 1",
                "noSuchField == 1 || noSuchField == 2",
                "noSuchField != 1 && noSuchField != 2",
            )) {
            assertThrows(IllegalStateException::class.java) { compile(badExpr, fields) }
        }
    }

    @Test
    fun compileCondition_rejectsNonScalarFields() {
        val fields = listOf(field("id"), field("ids", type = "int[]"))
        assertThrows(IllegalStateException::class.java) { compile("ids == 1", fields) }

        val ex =
            assertThrows(IllegalStateException::class.java) {
                compiler.compileCondition(
                    rawExpr = "ids == 1",
                    availableFields = fields,
                    availableBitIndex = emptyMap(),
                    forIdUse = false,
                )
            }
        assertThat(ex.message).contains("not a scalar field")
    }

    @Test
    fun compileCondition_tracksCanonicalTermsForEqualityAndInequality() {
        val fields = listOf(field("kind"))
        val eqResult = compileResult("kind == 2", fields)
        assertThat(eqResult.isNegated).isFalse()
        assertThat(eqResult.terms).containsExactly(CanonicalTerm("kind", -1, 2, isNegated = false))

        val neqResult = compileResult("kind != 2", fields)
        assertThat(neqResult.isNegated).isFalse()
        assertThat(neqResult.terms).containsExactly(CanonicalTerm("kind", -1, 2, isNegated = true))
    }

    @Test
    fun compileCondition_tracksNegationForSingleAndDoubleNegation() {
        val fields = listOf(field("kind"))
        val standaloneNeg = compileResult("!(kind == 1)", fields)
        assertThat(standaloneNeg.code).isEqualTo("!(whenEquals(\"kind\", 1))")
        assertThat(standaloneNeg.isNegated).isTrue()
        assertThat(standaloneNeg.terms)
            .containsExactly(CanonicalTerm("kind", -1, 1, isNegated = false))

        val doubleNeg = compileResult("!(!(kind == 1))", fields)
        assertThat(doubleNeg.code).isEqualTo("!(!(whenEquals(\"kind\", 1)))")
        assertThat(doubleNeg.isNegated).isFalse()
        assertThat(doubleNeg.terms).containsExactly(CanonicalTerm("kind", -1, 1, isNegated = false))
    }

    @Test
    fun compileCondition_tracksCanonicalTermsForDeMorganConjunctions() {
        val fields =
            listOf(
                field("kind"),
                field(
                    name = "flags",
                    bits = listOf(SchemaBitField(name = "mode", range = "4..7", signed = false)),
                ),
            )
        val andNeq = compileResult("kind != 1 && kind != 3", fields)
        assertThat(andNeq.isNegated).isTrue()
        assertThat(andNeq.terms)
            .containsExactly(
                CanonicalTerm("kind", -1, 1, isNegated = false),
                CanonicalTerm("kind", -1, 3, isNegated = false),
            )

        val deMorganAnd = compileResult("!(kind == 0) && mode == 2", fields)
        assertThat(deMorganAnd.isNegated).isTrue()
        assertThat(deMorganAnd.terms)
            .containsExactly(
                CanonicalTerm("kind", -1, 0, isNegated = false),
                CanonicalTerm("flags", 0xF0, 0x20, isNegated = true),
            )
    }

    @Test
    fun compileCondition_tracksCanonicalTermsForShiftedDisjunctions() {
        val fields = listOf(field("tag", type = "short"))
        val shiftOr = compileResult("(tag >> 10) == 0 || (tag >> 10) == 1", fields)
        assertThat(shiftOr.isNegated).isFalse()
        assertThat(shiftOr.terms)
            .containsExactly(
                CanonicalTerm("tag", 0xFC00, 0, isNegated = false),
                CanonicalTerm("tag", 0xFC00, 0x400, isNegated = false),
            )
    }

    @Test
    fun parseBitRangeMask_parsesValidRangesAndRejectsInvalidRanges() {
        assertThat(compiler.parseBitRangeMask("8..15")).isEqualTo(0xFF00)
        assertThat(compiler.parseBitRangeMask("0..31")).isEqualTo(-1)
        assertThrows(IllegalStateException::class.java) { compiler.parseBitRangeMask("8") }
        assertThrows(IllegalStateException::class.java) { compiler.parseBitRangeMask("16..8") }
        assertThrows(IllegalStateException::class.java) { compiler.parseBitRangeMask("0..32") }
    }

    @Test
    fun compileCondition_parsesParenthesizedIntExpressions() {
        val intField = listOf(field("value"))
        assertThat(compile("value == (canonicalNan)", intField))
            .isEqualTo("whenEquals(\"value\", WireIds.CANONICAL_NAN)")
        assertThat(compile("value == (~0xFF)", intField))
            .isEqualTo("whenEquals(\"value\", 0xFFFFFF00.toInt())")
        assertThat(compile("value == (-0x10)", intField)).isEqualTo("whenEquals(\"value\", -16)")
        assertThrows(IllegalStateException::class.java) { compile("value == ", intField) }
    }

    @Test
    fun isSingleParenGroup_detectsEnclosingParentheses() {
        assertThat(compiler.isSingleParenGroup("(a or b)")).isTrue()
        assertThat(compiler.isSingleParenGroup("(a) or (b)")).isFalse()
        assertThat(compiler.isSingleParenGroup("a")).isFalse()
    }

    @Test
    fun scalarClassification_classifiesEmittedScalarsAndCountTypes() {
        val paintField =
            field(
                name = "imageId",
                validation = SchemaFieldValidation(paintOperationIdKind = "BITMAP"),
            )
        val expandedField =
            field(
                name = "payload",
                validation =
                    SchemaFieldValidation(
                        expandedFields = listOf(SchemaExpandedField(name = "raw", type = "int"))
                    ),
            )
        val floatOrIdField = field("amount", type = "float_or_id")
        val bytesField = field("blob", type = "bytes")

        assertThat(compiler.effectiveScalarWireType(paintField)).isEqualTo("int")
        assertThat(compiler.isEmittedScalarField(paintField)).isTrue()
        assertThat(compiler.isEmittedScalarField(expandedField)).isFalse()
        assertThat(compiler.isEmittedScalarField(floatOrIdField)).isTrue()
        assertThat(compiler.isEmittedScalarField(bytesField)).isFalse()
        assertThat(compiler.isIntegerCountScalarType("short")).isTrue()
        assertThat(compiler.isIntegerCountScalarType("int_id")).isTrue()
        assertThat(compiler.isIntegerCountScalarType("long")).isFalse()
        assertThat(compiler.isIntegerCountScalarType("float")).isFalse()
    }

    @Test
    fun buildBitIndex_mapsBitfieldNameToOwningField() {
        val bitOwnerMap =
            compiler.buildBitIndex(
                listOf(field("header", bits = listOf(SchemaBitField(name = "low", range = "0..7"))))
            )
        assertThat(bitOwnerMap["low"]?.fieldName).isEqualTo("header")
    }

    @Test
    fun buildBitIndex_rejectsDuplicateBitfieldAcrossFields() {
        val dupAcrossFields =
            listOf(
                field("first", bits = listOf(SchemaBitField(name = "mode", range = "0..3"))),
                field("second", bits = listOf(SchemaBitField(name = "mode", range = "4..7"))),
            )
        val ex =
            assertThrows(IllegalStateException::class.java) {
                compiler.buildBitIndex(dupAcrossFields)
            }
        assertThat(ex.message).contains("mode")
        assertThat(ex.message).contains("first")
        assertThat(ex.message).contains("second")
    }

    @Test
    fun buildBitIndex_rejectsDuplicateBitfieldWithinSameField() {
        val dupSameField =
            listOf(
                field(
                    name = "packed",
                    bits =
                        listOf(
                            SchemaBitField(name = "flag", range = "0..0"),
                            SchemaBitField(name = "flag", range = "1..1"),
                        ),
                )
            )
        val ex =
            assertThrows(IllegalStateException::class.java) {
                compiler.buildBitIndex(dupSameField)
            }
        assertThat(ex.message).contains("flag")
    }

    @Test
    fun scalarWireTypeLists_matchEmittedScalarTypesAndRejectNonSchemaTypes() {
        for (unsupported in listOf("ubyte", "ushort", "long_or_id")) {
            val f = field("x", type = unsupported)
            assertThat(compiler.isEmittedScalarField(f)).isFalse()
            assertThat(compiler.isIntegerCountScalarType(unsupported)).isFalse()
            assertThrows(IllegalStateException::class.java) { compile("x == 1", listOf(f)) }
        }
        for (validCount in listOf("byte", "short", "int", "color", "int_id")) {
            val f = field("x", type = validCount)
            assertThat(compiler.isEmittedScalarField(f)).isTrue()
            assertThat(compiler.isIntegerCountScalarType(validCount)).isTrue()
        }
    }

    @Test
    fun compileCondition_scalarFieldShadowsSameNamedBitfieldInEquality() {
        val fields =
            listOf(
                field(
                    name = "flags",
                    bits =
                        listOf(SchemaBitField(name = "version", range = "16..31", signed = true)),
                ),
                field("version"),
            )
        assertThat(compile("version == 2", fields)).isEqualTo("whenEquals(\"version\", 2)")
    }

    @Test
    fun compileCondition_scalarFieldShadowsSameNamedBitfieldInThreshold() {
        val fields =
            listOf(
                field(
                    name = "flags",
                    bits =
                        listOf(SchemaBitField(name = "version", range = "16..31", signed = true)),
                ),
                field("version"),
                field("kind"),
            )
        val geEx =
            assertThrows(IllegalStateException::class.java) { compile("version >= 1", fields) }
        assertThat(geEx.message).contains("Unsupported '>=' condition")

        val andGeEx =
            assertThrows(IllegalStateException::class.java) {
                compile("version >= 1 && kind == 1", fields)
            }
        assertThat(andGeEx.message).contains("Cannot negate non-equality atom")
    }

    @Test
    fun compileCondition_narrowsBitmaskToWireWidthForImplicationMatching() {
        val fields =
            listOf(
                field("tag", type = "short"),
                field("smallByte", type = "byte"),
                field("flag", type = "boolean"),
            )

        val maskedShort = compileResult("(tag & ~0x3FF) == 1024", fields)
        val shiftedShort = compileResult("(tag >> 10) == 1", fields)
        val parentOr = compileResult("(tag >> 10) == 0 || (tag >> 10) == 1", fields)
        assertThat(maskedShort.code).isEqualTo("whenMasked(\"tag\", 0xFC00, 1024)")
        assertThat(maskedShort.code).isEqualTo(shiftedShort.code)
        assertThat(maskedShort.terms).isEqualTo(shiftedShort.terms)
        assertThat(maskedShort.terms.all { it in parentOr.terms }).isTrue()

        val maskedByte = compileResult("(smallByte & ~0x0F) == 0x20", fields)
        val shiftedByte = compileResult("(smallByte >> 4) == 2", fields)
        assertThat(maskedByte.code).isEqualTo("whenMasked(\"smallByte\", 240, 32)")
        assertThat(maskedByte.terms).isEqualTo(shiftedByte.terms)

        val maskedBool = compileResult("(flag & ~0) == 1", fields)
        assertThat(maskedBool.code).isEqualTo("whenMasked(\"flag\", 1, 1)")
        assertThat(maskedBool.terms).containsExactly(CanonicalTerm("flag", 1, 1, isNegated = false))
    }

    @Test
    fun compileCondition_rejectsBitfieldExceedingParentWireWidth() {
        val fields =
            listOf(
                field(
                    name = "tag",
                    type = "short",
                    bits = listOf(SchemaBitField(name = "highShort", range = "16..31")),
                ),
                field(
                    name = "word",
                    bits =
                        listOf(
                            SchemaBitField(name = "pastInt", range = "32..35"),
                            SchemaBitField(name = "inverted", range = "8..4"),
                        ),
                ),
                field(
                    name = "b",
                    type = "byte",
                    bits = listOf(SchemaBitField(name = "pastByte", range = "4..8")),
                ),
                field(
                    name = "flag",
                    type = "boolean",
                    bits = listOf(SchemaBitField(name = "pastBool", range = "0..1")),
                ),
            )
        for (bad in
            listOf(
                "highShort == 1",
                "pastInt == 1",
                "inverted == 1",
                "pastByte == 1",
                "pastBool == 1",
            )) {
            val ex = assertThrows(IllegalStateException::class.java) { compile(bad, fields) }
            assertThat(ex.message).contains("exceeds")
        }
    }

    @Test
    fun compileCondition_boundedIntRangeInclusiveAndExclusive() {
        val fields = listOf(field(name = "type", type = "short"))

        val inclusive = compileResult("type >= 0 && type <= 7", fields)
        assertThat(inclusive.code).isEqualTo("whenOneOf(\"type\", 0, 1, 2, 3, 4, 5, 6, 7)")
        assertThat(inclusive.isNegated).isFalse()
        assertThat(inclusive.terms)
            .containsExactlyElementsIn(
                (0..7).map { CanonicalTerm("type", -1, it, isNegated = false) }
            )

        assertThat(compile("type <= 7 && type >= 0", fields))
            .isEqualTo("whenOneOf(\"type\", 0, 1, 2, 3, 4, 5, 6, 7)")
        assertThat(compile("type > 0 && type < 4", fields))
            .isEqualTo("whenOneOf(\"type\", 1, 2, 3)")
        assertThat(compile("type >= 3 && type <= 3", fields)).isEqualTo("whenEquals(\"type\", 3)")
        assertThat(compile("type >= 0 && type <= 2", fields, forIdUse = true))
            .isEqualTo("idWhenOneOf(\"type\", 0, 1, 2)")
    }

    @Test
    fun compileCondition_boundedIntRangeWithOrAndNegation() {
        val fields = listOf(field(name = "type", type = "short"))

        val withOr = compileResult("(type >= 0 && type <= 2) || type == 200", fields)
        assertThat(withOr.code)
            .isEqualTo("whenOneOf(\"type\", 0, 1, 2) or whenEquals(\"type\", 200)")
        assertThat(withOr.isNegated).isFalse()

        val negated = compileResult("!(type >= 0 && type <= 2)", fields)
        assertThat(negated.code).isEqualTo("!(whenOneOf(\"type\", 0, 1, 2))")
        assertThat(negated.isNegated).isTrue()
    }

    @Test
    fun compileCondition_boundedIntRangeValidationErrors() {
        val fields =
            listOf(
                field(name = "type", type = "short"),
                field(name = "f", type = "float"),
            )

        val emptyEx =
            assertThrows(IllegalStateException::class.java) {
                compile("type >= 5 && type <= 3", fields)
            }
        assertThat(emptyEx.message).contains("Empty integer range")

        val tooLargeEx =
            assertThrows(IllegalStateException::class.java) {
                compile("type >= 0 && type <= 100", fields)
            }
        assertThat(tooLargeEx.message).contains("exceeds maximum enumerated size")

        val outOfRangeEx =
            assertThrows(IllegalStateException::class.java) {
                compile("type >= -1 && type <= 2", fields)
            }
        assertThat(outOfRangeEx.message).contains("out of range")

        val floatEx =
            assertThrows(IllegalStateException::class.java) {
                compile("f >= 0 && f <= 2", fields)
            }
        assertThat(floatEx.message).contains("Cannot negate non-equality atom")
    }

    @Test
    fun compileCondition_rejectsVacuousZeroBitmaskComparisons() {
        val fields = listOf(field("flags")) + wireWidthFields()
        for (badMask in
            listOf(
                "(smallByte & 0x100) != 0",
                "(adjustment & ~0xFFFF) != 0",
                "(flag & 2) != 0",
                "(flags & 0) == 0",
            )) {
            val ex = assertThrows(IllegalStateException::class.java) { compile(badMask, fields) }
            assertThat(ex.message).contains("Vacuous zero bitmask")
        }
    }

    @Test
    fun compileCondition_rejectsConditionalWhenBitSetBitfields() {
        val fields =
            listOf(
                field(
                    name = "packed",
                    bits =
                        listOf(
                            SchemaBitField(
                                name = "condBit",
                                range = "0..7",
                                whenBitSet = SchemaConditionalBitRange(bit = 15, range = "0..14"),
                            ),
                            SchemaBitField(
                                name = "condVersion",
                                range = "16..31",
                                signed = true,
                                whenBitSet = SchemaConditionalBitRange(bit = 0, range = "16..31"),
                            ),
                        ),
                )
            )
        val eqEx =
            assertThrows(IllegalStateException::class.java) { compile("condBit == 1", fields) }
        assertThat(eqEx.message).contains("whenBitSet")

        val geEx =
            assertThrows(IllegalStateException::class.java) { compile("condVersion >= 1", fields) }
        assertThat(geEx.message).contains("Unsupported '>=' condition")
    }
}
