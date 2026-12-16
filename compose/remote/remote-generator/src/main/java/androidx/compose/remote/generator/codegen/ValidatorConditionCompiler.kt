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

package androidx.compose.remote.generator.codegen

import androidx.compose.remote.generator.SchemaBitField
import androidx.compose.remote.generator.SchemaField
import androidx.compose.remote.generator.codegen.KotlinValidatorTablesGenerator.Companion.CANONICAL_NAN_BITS
import androidx.compose.remote.generator.codegen.KotlinValidatorTablesGenerator.Companion.hexLiteral
import androidx.compose.remote.generator.codegen.KotlinValidatorTablesGenerator.Companion.hexOrDec

/** Associates a named [SchemaBitField] with the enclosing scalar [SchemaField] that carries it. */
internal data class BitOwner(val parentField: SchemaField, val bit: SchemaBitField) {
    val fieldName: String
        get() = parentField.name
}

/** Normalized `(fieldName, mask, value, isNegated)` term for condition implication checks. */
internal data class CanonicalTerm(
    val fieldName: String,
    val mask: Int,
    val value: Int,
    val isNegated: Boolean,
)

/** Result of compiling a schema `presentIf` / `onlyIf` expression into FieldListBuilder DSL. */
internal data class CompiledCondition(
    val code: String,
    val isNegated: Boolean,
    val terms: Set<CanonicalTerm>,
)

/**
 * Compiles schema `presentIf` and `onlyIf` expressions into `FieldListBuilder` `Condition` DSL
 * calls while validating field declarations, bitfield bounds, and wire-width limits.
 */
internal class ValidatorConditionCompiler {

    /** Indexes named bitfields to their owning scalar field, rejecting duplicate names. */
    fun buildBitIndex(fields: List<SchemaField>): Map<String, BitOwner> {
        val map = linkedMapOf<String, BitOwner>()
        for (f in fields) {
            for (b in f.bits.orEmpty()) {
                val prior = map.put(b.name, BitOwner(f, b))
                if (prior != null) {
                    error(
                        "Ambiguous duplicate bitfield name '${b.name}' declared on " +
                            "'${prior.fieldName}' and '${f.name}'"
                    )
                }
            }
        }
        return map
    }

    /** Returns whether [field] emits a scalar wire value usable in conditions or counts. */
    fun isEmittedScalarField(field: SchemaField): Boolean {
        val v = field.validation
        if (v?.expandedFields != null) return false
        if (v?.paintOperationIdKind != null) return true
        val effectiveType = v?.wireType ?: field.type
        return isScalarWireType(effectiveType)
    }

    private fun isScalarWireType(effectiveType: String): Boolean =
        effectiveType == "byte" ||
            effectiveType == "boolean" ||
            effectiveType == "short" ||
            effectiveType == "long" ||
            effectiveType == "float" ||
            effectiveType == "float_or_id" ||
            effectiveType == "int" ||
            effectiveType == "color" ||
            effectiveType == "int_id"

    /** Returns [field]'s effective wire type, accounting for paint IDs and validation overrides. */
    fun effectiveScalarWireType(field: SchemaField): String =
        if (field.validation?.paintOperationIdKind != null) {
            "int"
        } else {
            field.validation?.wireType ?: field.type
        }

    /** Returns whether [type] is an 8-, 16-, or 32-bit integer usable as an array/struct count. */
    fun isIntegerCountScalarType(type: String): Boolean =
        type == "byte" || type == "short" || isInt32ScalarType(type)

    /** Compiles a schema `presentIf`/`onlyIf` expression into FieldListBuilder predicate DSL. */
    fun compileCondition(
        rawExpr: String,
        availableFields: List<SchemaField>,
        availableBitIndex: Map<String, BitOwner>,
        forIdUse: Boolean,
    ): CompiledCondition {
        val expr = stripOuterParens(rawExpr.trim())

        // Negation: !(inner)
        if (expr.startsWith("!") && isSingleParenGroup(expr.substring(1).trim())) {
            val inner =
                compileCondition(
                    expr.substring(1).trim(),
                    availableFields,
                    availableBitIndex,
                    forIdUse,
                )
            return CompiledCondition(
                code = "!(${inner.code})",
                isNegated = !inner.isNegated,
                terms = inner.terms,
            )
        }

        // Top-level OR: a || b || ...
        val orParts = splitTopLevel(expr, "||")
        if (orParts.size > 1) {
            // Collapse same-field equality chains into whenOneOf / idWhenOneOf
            val eqPairs = orParts.mapNotNull {
                parseSimpleEq(stripOuterParens(it.trim()), availableFields, availableBitIndex)
            }
            if (eqPairs.size == orParts.size && eqPairs.map { it.first }.distinct().size == 1) {
                val fieldName = eqPairs.first().first
                val vals = eqPairs.map { it.second }.distinct().map { hexOrDec(it) }
                val fn = if (forIdUse) "idWhenOneOf" else "whenOneOf"
                return CompiledCondition(
                    code = "$fn(\"$fieldName\", ${vals.joinToString(", ")})",
                    isNegated = false,
                    terms =
                        eqPairs.mapTo(linkedSetOf()) {
                            CanonicalTerm(fieldName, -1, it.second, isNegated = false)
                        },
                )
            }
            val compiledParts = orParts.map {
                compileCondition(it, availableFields, availableBitIndex, forIdUse)
            }
            for (part in compiledParts) {
                check(!part.isNegated) {
                    "Cannot combine negated condition '${part.code}' with 'or' in '$rawExpr'"
                }
            }
            return CompiledCondition(
                code = compiledParts.joinToString(" or ") { it.code },
                isNegated = false,
                terms = compiledParts.flatMapTo(linkedSetOf()) { it.terms },
            )
        }

        // Top-level AND: a && b && ...  =>  De Morgan: !(!a or !b ...)
        val andParts = flattenTopLevelAnd(expr)
        if (andParts.size > 1) {
            // Collapse same-field != chains into !whenOneOf(field, v1, v2, ...)
            val neqPairs = andParts.mapNotNull {
                parseSimpleNeq(stripOuterParens(it.trim()), availableFields, availableBitIndex)
            }
            if (neqPairs.size == andParts.size && neqPairs.map { it.first }.distinct().size == 1) {
                val fieldName = neqPairs.first().first
                val vals = neqPairs.map { it.second }.distinct().map { hexOrDec(it) }
                val fn = if (forIdUse) "idWhenOneOf" else "whenOneOf"
                return CompiledCondition(
                    code = "!$fn(\"$fieldName\", ${vals.joinToString(", ")})",
                    isNegated = true,
                    terms =
                        neqPairs.mapTo(linkedSetOf()) {
                            CanonicalTerm(fieldName, -1, it.second, isNegated = false)
                        },
                )
            }
            // Collapse same-field bounded integer ranges (e.g. `type >= 0 && type <= 7`) into
            // `whenOneOf(field, lo, ..., hi)`.
            tryCompileBoundedIntRange(
                    andParts = andParts,
                    availableFields = availableFields,
                    availableBitIndex = availableBitIndex,
                    forIdUse = forIdUse,
                    rawExpr = rawExpr,
                )
                ?.let {
                    return it
                }
            val negatedParts = andParts.map {
                negateSimpleAtom(it.trim(), availableFields, availableBitIndex, forIdUse)
            }
            for (part in negatedParts) {
                check(!part.isNegated) {
                    "Cannot combine negated condition '${part.code}' with 'or' while compiling " +
                        "AND condition '$rawExpr'"
                }
            }
            return CompiledCondition(
                code = "!(${negatedParts.joinToString(" or ") { it.code }})",
                isNegated = true,
                terms = negatedParts.flatMapTo(linkedSetOf()) { it.terms },
            )
        }

        return compileAtom(expr, availableFields, availableBitIndex, forIdUse)
    }

    /** Parses an inclusive `"lo..hi"` bit range into a 32-bit mask for `mustBeZeroBits`. */
    fun parseBitRangeMask(range: String): Int {
        val parts = range.split("..")
        check(parts.size == 2) { "Invalid mustBeZeroBits range '$range'" }
        val lo = parts[0].trim().toInt()
        val hi = parts[1].trim().toInt()
        check(lo in 0..31 && hi in lo..31) { "Invalid mustBeZeroBits bit bounds '$range'" }
        val width = hi - lo + 1
        val rawMask = if (width == 32) -1 else ((1 shl width) - 1)
        return rawMask shl lo
    }

    private fun parseIntExpr(raw: String): Int =
        checkNotNull(parseIntExprOrNull(raw)) {
            "Invalid or out-of-range 32-bit integer expression '$raw'"
        }

    /** Returns true if [s] is one balanced `(...)` group so callers avoid redundant parens. */
    fun isSingleParenGroup(s: String): Boolean {
        if (!s.startsWith("(") || !s.endsWith(")")) return false
        var depth = 0
        for (i in s.indices) {
            when (s[i]) {
                '(' -> depth++
                ')' -> {
                    depth--
                    if (depth == 0 && i < s.lastIndex) return false
                }
            }
        }
        return depth == 0
    }

    /** Flips an atom so `&&` lowers via De Morgan without nesting `!` inside `or`. */
    private fun negateSimpleAtom(
        raw: String,
        availableFields: List<SchemaField>,
        availableBitIndex: Map<String, BitOwner>,
        forIdUse: Boolean,
    ): CompiledCondition {
        val expr = stripOuterParens(raw.trim())
        // !(inner) negated is inner
        if (expr.startsWith("!") && isSingleParenGroup(expr.substring(1).trim())) {
            return compileCondition(
                expr.substring(1).trim(),
                availableFields,
                availableBitIndex,
                forIdUse,
            )
        }
        if (splitTopLevel(expr, "||").size > 1 || splitTopLevel(expr, "&&").size > 1) {
            error("Cannot negate compound condition '$raw' inside AND condition")
        }
        // Flip == <-> != when possible so Condition doesn't nest negations inside `or`
        val eqIdx = findTopLevelOp(expr, "==")
        if (eqIdx >= 0) {
            val flipped = expr.substring(0, eqIdx) + "!=" + expr.substring(eqIdx + 2)
            return compileAtom(flipped, availableFields, availableBitIndex, forIdUse)
        }
        val neqIdx = findTopLevelOp(expr, "!=")
        if (neqIdx >= 0) {
            val flipped = expr.substring(0, neqIdx) + "==" + expr.substring(neqIdx + 2)
            return compileAtom(flipped, availableFields, availableBitIndex, forIdUse)
        }
        // Flip < <-> >= for supported signed threshold comparisons
        val ltIdx = findTopLevelOp(expr, "<")
        if (ltIdx >= 0) {
            val flipped = expr.substring(0, ltIdx) + ">=" + expr.substring(ltIdx + 1)
            return compileAtom(flipped, availableFields, availableBitIndex, forIdUse)
        }
        val geIdx = findTopLevelOp(expr, ">=")
        if (geIdx >= 0) {
            val lhs = stripOuterParens(expr.substring(0, geIdx).trim())
            val rhs = parseIntExpr(expr.substring(geIdx + 2).trim())
            if (rhs == 0x10000) {
                return compileAtom("$lhs < $rhs", availableFields, availableBitIndex, forIdUse)
            }
            val owner = availableBitIndex[lhs]
            if (
                owner != null &&
                    availableFields.none { it.name == lhs } &&
                    isEmittedScalarField(owner.parentField) &&
                    owner.bit.whenBitSet == null &&
                    isInt32ScalarType(effectiveScalarWireType(owner.parentField)) &&
                    owner.bit.signed &&
                    owner.bit.lowBit == 16 &&
                    owner.bit.bitWidth == 16 &&
                    rhs == 1
            ) {
                val maskedFn = if (forIdUse) "idWhenMasked" else "whenMasked"
                return CompiledCondition(
                    code =
                        "($maskedFn(\"${owner.fieldName}\", 0xFFFF.inv(), 0) or " +
                            "$maskedFn(\"${owner.fieldName}\", Int.MIN_VALUE, Int.MIN_VALUE))",
                    isNegated = false,
                    terms =
                        setOf(
                            CanonicalTerm(owner.fieldName, 0xFFFF.inv(), 0, isNegated = false),
                            CanonicalTerm(
                                owner.fieldName,
                                Int.MIN_VALUE,
                                Int.MIN_VALUE,
                                isNegated = false,
                            ),
                        ),
                )
            }
        }
        error("Cannot negate non-equality atom '$raw' inside AND condition")
    }

    /** Compiles a single comparison atom (plain, bitfield, mask, shift, or signed threshold). */
    private fun compileAtom(
        raw: String,
        availableFields: List<SchemaField>,
        availableBitIndex: Map<String, BitOwner>,
        forIdUse: Boolean,
    ): CompiledCondition {
        val expr = stripOuterParens(raw.trim())
        val maskedFn = if (forIdUse) "idWhenMasked" else "whenMasked"
        val maskedNotFn = if (forIdUse) "idWhenMaskedNot" else "whenMaskedNot"
        val eqFn = if (forIdUse) "idWhenOneOf" else "whenEquals"

        // Special signed comparisons used in Header and BitmapFontData:
        //   majorVersion < 65536
        //   majorVersion >= 65536
        //   version >= 1   (signed bitfield 16..31 of versionAndNumGlyphs)
        val ltIdx = findTopLevelOp(expr, "<")
        if (ltIdx >= 0) {
            val lhs = stripOuterParens(expr.substring(0, ltIdx).trim())
            val field = requireDeclaredField(lhs, availableFields, expr)
            val rhs = parseIntExpr(expr.substring(ltIdx + 1).trim())
            if (rhs == 0x10000) {
                val effectiveType = effectiveScalarWireType(field)
                check(isInt32ScalarType(effectiveType)) {
                    "Signed 32-bit threshold comparison on $effectiveType field '$lhs' in " +
                        "'$expr' is unsupported"
                }
                return CompiledCondition(
                    code =
                        "($maskedFn(\"$lhs\", Int.MIN_VALUE, Int.MIN_VALUE) or " +
                            "$maskedFn(\"$lhs\", 0x7FFF0000, 0))",
                    isNegated = false,
                    terms =
                        setOf(
                            CanonicalTerm(lhs, Int.MIN_VALUE, Int.MIN_VALUE, isNegated = false),
                            CanonicalTerm(lhs, 0x7FFF0000, 0, isNegated = false),
                        ),
                )
            }
            error("Unsupported '<' condition '$expr'")
        }
        val geIdx = findTopLevelOp(expr, ">=")
        if (geIdx >= 0) {
            val lhs = stripOuterParens(expr.substring(0, geIdx).trim())
            val rhs = parseIntExpr(expr.substring(geIdx + 2).trim())
            if (rhs == 0x10000) {
                val field = requireDeclaredField(lhs, availableFields, expr)
                val effectiveType = effectiveScalarWireType(field)
                check(isInt32ScalarType(effectiveType)) {
                    "Signed 32-bit threshold comparison on $effectiveType field '$lhs' in " +
                        "'$expr' is unsupported"
                }
                return CompiledCondition(
                    code =
                        "!($maskedFn(\"$lhs\", Int.MIN_VALUE, Int.MIN_VALUE) or " +
                            "$maskedFn(\"$lhs\", 0x7FFF0000, 0))",
                    isNegated = true,
                    terms =
                        setOf(
                            CanonicalTerm(lhs, Int.MIN_VALUE, Int.MIN_VALUE, isNegated = false),
                            CanonicalTerm(lhs, 0x7FFF0000, 0, isNegated = false),
                        ),
                )
            }
            val owner = availableBitIndex[lhs]
            if (
                owner != null &&
                    availableFields.none { it.name == lhs } &&
                    isEmittedScalarField(owner.parentField) &&
                    owner.bit.whenBitSet == null &&
                    isInt32ScalarType(effectiveScalarWireType(owner.parentField)) &&
                    owner.bit.signed &&
                    owner.bit.lowBit == 16 &&
                    owner.bit.bitWidth == 16 &&
                    rhs == 1
            ) {
                return CompiledCondition(
                    code =
                        "!($maskedFn(\"${owner.fieldName}\", 0xFFFF.inv(), 0) or " +
                            "$maskedFn(\"${owner.fieldName}\", Int.MIN_VALUE, Int.MIN_VALUE))",
                    isNegated = true,
                    terms =
                        setOf(
                            CanonicalTerm(owner.fieldName, 0xFFFF.inv(), 0, isNegated = false),
                            CanonicalTerm(
                                owner.fieldName,
                                Int.MIN_VALUE,
                                Int.MIN_VALUE,
                                isNegated = false,
                            ),
                        ),
                )
            }
            error("Unsupported '>=' condition '$expr'")
        }

        val isNeq: Boolean
        val opIdx: Int
        val eqPos = findTopLevelOp(expr, "==")
        val neqPos = findTopLevelOp(expr, "!=")
        if (eqPos >= 0) {
            isNeq = false
            opIdx = eqPos
        } else if (neqPos >= 0) {
            isNeq = true
            opIdx = neqPos
        } else {
            error("Unsupported condition atom '$expr'")
        }

        val lhs = stripOuterParens(expr.substring(0, opIdx).trim())
        val rhsVal = parseIntExpr(expr.substring(opIdx + 2).trim())

        // Pattern 1: (field & mask) ==/!= val
        val ampIdx = findTopLevelOp(lhs, "&")
        if (ampIdx >= 0) {
            val fieldName = stripOuterParens(lhs.substring(0, ampIdx).trim())
            val field = requireDeclaredField(fieldName, availableFields, expr)
            val rawMask = parseIntExpr(lhs.substring(ampIdx + 1).trim())
            val mask = rawMask and wireWidthMask(field, expr)
            check(mask != 0) {
                "Vacuous zero bitmask in condition '$expr' (mask ${hexLiteral(rawMask)} has " +
                    "no bits within ${effectiveScalarWireType(field)} field '${field.name}')"
            }
            validatePlainFieldComparison(field, rhsVal, expr)
            check((rhsVal and mask.inv()) == 0) {
                "Unsatisfiable bitmask comparison in '$expr': value ${hexLiteral(rhsVal)} has " +
                    "bits outside mask ${hexLiteral(mask)}"
            }
            val fn = if (isNeq) maskedNotFn else maskedFn
            return CompiledCondition(
                code = "$fn(\"$fieldName\", ${hexOrDec(mask)}, ${hexOrDec(rhsVal)})",
                isNegated = false,
                terms = setOf(CanonicalTerm(fieldName, mask, rhsVal, isNegated = isNeq)),
            )
        }

        // Pattern 2: (field >> shift) ==/!= val
        val shrIdx = findTopLevelOp(lhs, ">>")
        if (shrIdx >= 0) {
            val fieldName = stripOuterParens(lhs.substring(0, shrIdx).trim())
            val field = requireDeclaredField(fieldName, availableFields, expr)
            val shift = parseIntExpr(lhs.substring(shrIdx + 2).trim())
            val effectiveType = effectiveScalarWireType(field)
            val totalBits: Int
            val isSigned: Boolean
            when (effectiveType) {
                "byte" -> {
                    totalBits = 8
                    isSigned = false
                }
                "short" -> {
                    totalBits = 16
                    isSigned = false
                }
                "int",
                "color",
                "int_id",
                "float",
                "float_or_id" -> {
                    totalBits = 32
                    isSigned = true
                }
                "boolean",
                "long" ->
                    error(
                        "Right-shift condition on $effectiveType field '$fieldName' in '$expr' " +
                            "is unsupported"
                    )
                else -> error("Unsupported field type '$effectiveType' in shift condition '$expr'")
            }
            check(shift in 0 until totalBits) {
                "Shift $shift out of range for $effectiveType field '$fieldName' in '$expr'"
            }
            val valueWidth = totalBits - shift
            validateBitValueRange(rhsVal, bitWidth = valueWidth, signed = isSigned, expr = expr)
            val mask =
                when (totalBits) {
                    8 -> 0xFF and (-1 shl shift)
                    16 -> 0xFFFF and (-1 shl shift)
                    else -> -1 shl shift
                }
            val shiftedVal = (rhsVal shl shift) and mask
            val fn = if (isNeq) maskedNotFn else maskedFn
            return CompiledCondition(
                code = "$fn(\"$fieldName\", ${hexOrDec(mask)}, ${hexOrDec(shiftedVal)})",
                isNegated = false,
                terms = setOf(CanonicalTerm(fieldName, mask, shiftedVal, isNegated = isNeq)),
            )
        }

        // Pattern 3: bitfieldName ==/!= val
        val owner = availableBitIndex[lhs]
        if (owner != null && availableFields.none { it.name == lhs }) {
            check(isEmittedScalarField(owner.parentField)) {
                "Bitfield '$lhs' parent field '${owner.fieldName}' in condition '$expr' " +
                    "is not a scalar field"
            }
            check(owner.bit.whenBitSet == null) {
                "Conditional bitfield '$lhs' with whenBitSet is unsupported in condition '$expr'"
            }
            val parentType = effectiveScalarWireType(owner.parentField)
            check(parentType != "long") {
                "Bitfield '$lhs' on 64-bit $parentType field '${owner.fieldName}' is " +
                    "unsupported in condition '$expr'"
            }
            val parentBits = wireBitWidth(owner.parentField, expr)
            check(owner.bit.lowBit >= 0 && owner.bit.highBit in owner.bit.lowBit until parentBits) {
                "Bitfield '$lhs' range ${owner.bit.range} exceeds $parentBits-bit $parentType " +
                    "field '${owner.fieldName}' in condition '$expr'"
            }
            validateBitValueRange(
                rhsVal,
                bitWidth = owner.bit.bitWidth,
                signed = owner.bit.signed,
                expr = expr,
            )
            val mask = (owner.bit.bitMask shl owner.bit.lowBit).toInt()
            val shiftedVal = (rhsVal shl owner.bit.lowBit) and mask
            val fn = if (isNeq) maskedNotFn else maskedFn
            return CompiledCondition(
                code = "$fn(\"${owner.fieldName}\", ${hexOrDec(mask)}, ${hexOrDec(shiftedVal)})",
                isNegated = false,
                terms = setOf(CanonicalTerm(owner.fieldName, mask, shiftedVal, isNegated = isNeq)),
            )
        }

        // Pattern 4: plain field ==/!= val
        val field = requireDeclaredField(lhs, availableFields, expr)
        validatePlainFieldComparison(field, rhsVal, expr)
        val code =
            if (isNeq) {
                "$maskedNotFn(\"$lhs\", -1, ${hexOrDec(rhsVal)})"
            } else {
                "$eqFn(\"$lhs\", ${hexOrDec(rhsVal)})"
            }
        return CompiledCondition(
            code = code,
            isNegated = false,
            terms = setOf(CanonicalTerm(lhs, -1, rhsVal, isNegated = isNeq)),
        )
    }

    private fun isIdentifier(s: String): Boolean =
        s.isNotEmpty() &&
            (s[0].isLetter() || s[0] == '_') &&
            s.all { it.isLetterOrDigit() || it == '_' }

    private fun requireDeclaredField(
        name: String,
        availableFields: List<SchemaField>,
        expr: String,
    ): SchemaField {
        check(isIdentifier(name)) {
            "Expected simple field identifier in condition '$expr', found '$name'"
        }
        val field =
            checkNotNull(availableFields.firstOrNull { it.name == name }) {
                "Unknown or non-prior scalar field '$name' referenced in condition '$expr'"
            }
        check(isEmittedScalarField(field)) {
            "Field '$name' referenced in condition '$expr' is not a scalar field"
        }
        return field
    }

    /** Rejects literals outside the representable range of a [bitWidth]-bit value. */
    private fun validateBitValueRange(
        value: Int,
        bitWidth: Int,
        signed: Boolean,
        expr: String,
    ) {
        if (bitWidth >= 32) return
        val v = value.toLong()
        if (signed) {
            val min = -(1L shl (bitWidth - 1))
            val max = (1L shl (bitWidth - 1)) - 1L
            check(v in min..max) {
                "Signed $bitWidth-bit value $value out of range [$min..$max] in condition '$expr'"
            }
        } else {
            val max = (1L shl bitWidth) - 1L
            check(v in 0L..max) {
                "Unsigned $bitWidth-bit value $value out of range [0..$max] in condition '$expr'"
            }
        }
    }

    private fun isInt32ScalarType(type: String): Boolean =
        type == "int" || type == "color" || type == "int_id"

    private fun wireBitWidth(field: SchemaField, expr: String): Int =
        when (val effectiveType = effectiveScalarWireType(field)) {
            "boolean" -> 1
            "byte" -> 8
            "short" -> 16
            "int",
            "color",
            "int_id",
            "float",
            "float_or_id" -> 32
            "long" ->
                error(
                    "64-bit $effectiveType field '${field.name}' is unsupported " +
                        "in condition '$expr'"
                )
            else -> error("Unsupported field type '$effectiveType' in condition '$expr'")
        }

    private fun wireWidthMask(field: SchemaField, expr: String): Int =
        when (val bits = wireBitWidth(field, expr)) {
            32 -> -1
            else -> (1 shl bits) - 1
        }

    /** Rejects plain comparisons whose literal exceeds wire width (or targets a 64-bit long). */
    private fun validatePlainFieldComparison(field: SchemaField, rhsVal: Int, expr: String) {
        val effectiveType = effectiveScalarWireType(field)
        when (effectiveType) {
            "byte" ->
                check(rhsVal in 0..0xFF) {
                    "Unsigned 8-bit $effectiveType field '${field.name}' comparison value " +
                        "$rhsVal out of range [0..255] in condition '$expr'"
                }
            "boolean" ->
                check(rhsVal in 0..1) {
                    "Boolean field '${field.name}' comparison value $rhsVal out of range " +
                        "[0..1] in condition '$expr'"
                }
            "short" ->
                check(rhsVal in 0..0xFFFF) {
                    "Unsigned 16-bit $effectiveType field '${field.name}' comparison value " +
                        "$rhsVal out of range [0..65535] in condition '$expr'"
                }
            "long" ->
                error(
                    "Plain comparison on 64-bit $effectiveType field '${field.name}' in '$expr' " +
                        "is unsupported because plain comparisons only check the low 32 bits"
                )
        }
    }

    /** Matches a plain `field == literal` atom so `||` chains can collapse into `whenOneOf`. */
    private fun parseSimpleEq(
        expr: String,
        availableFields: List<SchemaField>,
        availableBitIndex: Map<String, BitOwner>,
    ): Pair<String, Int>? =
        parseSimpleFieldComparison(expr, "==", availableFields, availableBitIndex)

    /** Matches a plain `field != literal` atom so `&&` chains can collapse into `!whenOneOf`. */
    private fun parseSimpleNeq(
        expr: String,
        availableFields: List<SchemaField>,
        availableBitIndex: Map<String, BitOwner>,
    ): Pair<String, Int>? =
        parseSimpleFieldComparison(expr, "!=", availableFields, availableBitIndex)

    private fun parseSimpleFieldComparison(
        expr: String,
        op: String,
        availableFields: List<SchemaField>,
        availableBitIndex: Map<String, BitOwner>,
    ): Pair<String, Int>? {
        if (splitTopLevel(expr, "&&").size > 1 || splitTopLevel(expr, "||").size > 1) return null
        val idx = findTopLevelOp(expr, op)
        if (idx < 0) return null
        val lhs = expr.substring(0, idx).trim()
        if (!isIdentifier(lhs)) return null
        if (lhs in availableBitIndex && availableFields.none { it.name == lhs }) return null
        val field = availableFields.firstOrNull { it.name == lhs } ?: return null
        if (!isEmittedScalarField(field)) return null
        val rhs = expr.substring(idx + op.length).trim()
        val rhsVal = parseIntExprOrNull(rhs) ?: return null
        validatePlainFieldComparison(field, rhsVal, expr)
        return lhs to rhsVal
    }

    private data class SimpleIntBound(
        val field: SchemaField,
        val isLower: Boolean,
        val inclusiveBound: Long,
    )

    /** Parses a single-field integer inequality (`>=`, `>`, `<=`, `<`) into an inclusive bound. */
    private fun parseSimpleIntBound(
        expr: String,
        availableFields: List<SchemaField>,
        availableBitIndex: Map<String, BitOwner>,
    ): SimpleIntBound? {
        if (splitTopLevel(expr, "&&").size > 1 || splitTopLevel(expr, "||").size > 1) return null
        val ops = listOf(">=", "<=", ">", "<")
        var matchedOp: String? = null
        var idx = -1
        for (op in ops) {
            val found = findTopLevelOp(expr, op)
            if (found >= 0) {
                matchedOp = op
                idx = found
                break
            }
        }
        val op = matchedOp ?: return null
        val lhs = expr.substring(0, idx).trim()
        if (!isIdentifier(lhs)) return null
        if (lhs in availableBitIndex && availableFields.none { it.name == lhs }) return null
        val field = availableFields.firstOrNull { it.name == lhs } ?: return null
        if (!isEmittedScalarField(field)) return null
        if (effectiveScalarWireType(field) !in BOUNDED_INT_RANGE_SCALAR_TYPES) return null
        val rhs = expr.substring(idx + op.length).trim()
        val rhsVal = parseIntExprOrNull(rhs) ?: return null
        return when (op) {
            ">=" -> SimpleIntBound(field, isLower = true, inclusiveBound = rhsVal.toLong())
            ">" -> SimpleIntBound(field, isLower = true, inclusiveBound = rhsVal.toLong() + 1L)
            "<=" -> SimpleIntBound(field, isLower = false, inclusiveBound = rhsVal.toLong())
            "<" -> SimpleIntBound(field, isLower = false, inclusiveBound = rhsVal.toLong() - 1L)
            else -> null
        }
    }

    /** Compiles bounded same-field ranges (e.g. `type >= 0 && type <= 7`) into `whenOneOf`. */
    private fun tryCompileBoundedIntRange(
        andParts: List<String>,
        availableFields: List<SchemaField>,
        availableBitIndex: Map<String, BitOwner>,
        forIdUse: Boolean,
        rawExpr: String,
    ): CompiledCondition? {
        val bounds = andParts.mapNotNull {
            parseSimpleIntBound(stripOuterParens(it.trim()), availableFields, availableBitIndex)
        }
        if (bounds.size != andParts.size) return null
        val field = bounds.first().field
        if (bounds.any { it.field.name != field.name }) return null

        var minBound: Long? = null
        var maxBound: Long? = null
        for (b in bounds) {
            if (b.isLower) {
                minBound =
                    if (minBound == null) b.inclusiveBound else maxOf(minBound, b.inclusiveBound)
            } else {
                maxBound =
                    if (maxBound == null) b.inclusiveBound else minOf(maxBound, b.inclusiveBound)
            }
        }
        if (minBound == null || maxBound == null) return null

        check(minBound <= maxBound) {
            "Empty integer range [$minBound..$maxBound] for field '${field.name}' " +
                "in condition '$rawExpr'"
        }
        val count = maxBound - minBound + 1L
        check(count <= MAX_RANGE_ENUMERATION_VALUES) {
            "Integer range [$minBound..$maxBound] for field '${field.name}' exceeds maximum " +
                "enumerated size $MAX_RANGE_ENUMERATION_VALUES in condition '$rawExpr'"
        }

        val lo = minBound.toInt()
        val hi = maxBound.toInt()
        validatePlainFieldComparison(field, lo, rawExpr)
        validatePlainFieldComparison(field, hi, rawExpr)

        val values = (lo..hi).toList()
        val code =
            if (values.size == 1) {
                val fn = if (forIdUse) "idWhenOneOf" else "whenEquals"
                "$fn(\"${field.name}\", ${hexOrDec(values.single())})"
            } else {
                val fn = if (forIdUse) "idWhenOneOf" else "whenOneOf"
                "$fn(\"${field.name}\", ${values.joinToString(", ") { hexOrDec(it) }})"
            }
        return CompiledCondition(
            code = code,
            isNegated = false,
            terms =
                values.mapTo(linkedSetOf()) {
                    CanonicalTerm(field.name, -1, it, isNegated = false)
                },
        )
    }

    private companion object {
        private const val MAX_RANGE_ENUMERATION_VALUES: Long = 64L
        private val BOUNDED_INT_RANGE_SCALAR_TYPES: Set<String> =
            setOf("boolean", "byte", "short", "int", "color", "int_id")
    }

    private fun parseIntExprOrNull(raw: String): Int? {
        val s = stripOuterParens(raw.trim())
        if (s.isEmpty()) return null
        if (s == "canonicalNan") return CANONICAL_NAN_BITS
        if (s.startsWith("~")) {
            val inner = parseIntExprOrNull(s.substring(1)) ?: return null
            return inner.inv()
        }
        if (s.startsWith("-0x") || s.startsWith("-0X")) {
            val digits = s.substring(3)
            if (digits.isEmpty() || digits[0] == '-' || digits[0] == '+') return null
            val magnitude = digits.toLongOrNull(16) ?: return null
            if (magnitude !in 0L..0x80000000L) return null
            return (-magnitude).toInt()
        }
        if (s.startsWith("0x") || s.startsWith("0X")) {
            val digits = s.substring(2)
            if (digits.isEmpty() || digits[0] == '-' || digits[0] == '+') return null
            val parsed = digits.toLongOrNull(16) ?: return null
            if (parsed !in 0L..0xFFFFFFFFL) return null
            return parsed.toInt()
        }
        return s.toIntOrNull()
    }

    private fun stripOuterParens(s: String): String {
        var cur = s.trim()
        while (cur.startsWith("(") && cur.endsWith(")") && isSingleParenGroup(cur)) {
            cur = cur.substring(1, cur.length - 1).trim()
        }
        return cur
    }

    /** Flattens associative `(a && b) && c` groups so De Morgan and ranges see all conjuncts. */
    private fun flattenTopLevelAnd(rawExpr: String): List<String> {
        val expr = stripOuterParens(rawExpr.trim())
        val parts = splitTopLevel(expr, "&&")
        if (parts.size == 1) return listOf(expr)
        return parts.flatMap { part ->
            val stripped = stripOuterParens(part.trim())
            if (splitTopLevel(stripped, "||").size > 1) {
                listOf(stripped)
            } else {
                flattenTopLevelAnd(stripped)
            }
        }
    }

    private fun splitTopLevel(s: String, delim: String): List<String> {
        val parts = mutableListOf<String>()
        var depth = 0
        var start = 0
        var i = 0
        while (i <= s.length - delim.length) {
            when (s[i]) {
                '(' -> depth++
                ')' -> depth--
            }
            if (depth == 0 && s.startsWith(delim, i)) {
                parts.add(s.substring(start, i))
                i += delim.length
                start = i
                continue
            }
            i++
        }
        parts.add(s.substring(start))
        return parts
    }

    private fun findTopLevelOp(s: String, op: String): Int {
        var depth = 0
        var i = 0
        while (i <= s.length - op.length) {
            when (s[i]) {
                '(' -> depth++
                ')' -> depth--
            }
            if (depth == 0 && s.startsWith(op, i)) {
                // Avoid matching sub-operators inside compound tokens (&&, <=, >=, <<, >>).
                val prev = if (i > 0) s[i - 1] else ' '
                val next = if (i + op.length < s.length) s[i + op.length] else ' '
                val isDoubleAmbiguous =
                    (op == "&" && (prev == '&' || next == '&')) ||
                        (op == "<" && (prev == '<' || next == '<' || next == '=')) ||
                        (op == ">" && (prev == '>' || next == '>' || next == '=')) ||
                        (op == ">>" && (prev == '>' || next == '>'))
                if (!isDoubleAmbiguous) return i
            }
            i++
        }
        return -1
    }
}
