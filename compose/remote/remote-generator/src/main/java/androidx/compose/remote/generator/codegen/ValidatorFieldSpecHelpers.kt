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

import androidx.compose.remote.generator.OperationSchema
import androidx.compose.remote.generator.SchemaBitField
import androidx.compose.remote.generator.SchemaExpandedField
import androidx.compose.remote.generator.SchemaField
import androidx.compose.remote.generator.SchemaFieldValidation
import androidx.compose.remote.generator.SchemaIdUse
import androidx.compose.remote.generator.SchemaOperation
import androidx.compose.remote.generator.SchemaSparseParam
import androidx.compose.remote.generator.SchemaValidatorBitRange
import androidx.compose.remote.generator.VALID_ID_ENCODINGS
import androidx.compose.remote.generator.VALID_ID_KINDS
import androidx.compose.remote.generator.VALID_ID_SCOPES
import androidx.compose.remote.generator.VALID_ID_USE_KINDS
import androidx.compose.remote.generator.VALID_NESTED_CONTENTS
import androidx.compose.remote.generator.VALID_READER_ID_CALLS
import androidx.compose.remote.generator.codegen.KotlinValidatorTablesGenerator.Companion.CANONICAL_NAN_BITS
import androidx.compose.remote.generator.codegen.KotlinValidatorTablesGenerator.Companion.formatValueDomain
import androidx.compose.remote.generator.codegen.KotlinValidatorTablesGenerator.Companion.hexLiteral
import com.squareup.kotlinpoet.CodeBlock

/**
 * Formats field-level validator specification fragments (bit ranges, ID uses, limits, counts,
 * nested content, expanded conditional fields, paint-operation IDs, and sparse parameter blocks)
 * for [KotlinValidatorTablesGenerator].
 */
internal class ValidatorFieldSpecHelpers(
    private val schema: OperationSchema,
    private val conditionCompiler: ValidatorConditionCompiler,
) {

    /**
     * Emits one branch of an expanded union field, inheriting and simplifying parent `presentIf`.
     */
    fun emitExpandedField(
        body: CodeBlock.Builder,
        ef: SchemaExpandedField,
        parentPresentIf: String?,
        parentCompiled: CompiledCondition?,
        priorScalarFields: List<SchemaField>,
        priorBitIndex: Map<String, BitOwner>,
        allScalarFields: List<SchemaField>,
        allBitIndex: Map<String, BitOwner>,
    ) {
        val presentIfExpr =
            resolveExpandedPresentIf(
                parentPresentIf = parentPresentIf,
                parentCompiled = parentCompiled,
                childPresentIf = ef.presentIf,
                priorScalarFields = priorScalarFields,
                priorBitIndex = priorBitIndex,
            )
        val idUses = buildList {
            if (ef.idUse != null && ef.idUse.role != "NONE") {
                add(formatSchemaIdUse(ef.idUse, null, null, allScalarFields, allBitIndex))
            }
            for (u in ef.idUses) {
                if (u.role != "NONE") {
                    add(formatSchemaIdUse(u, null, null, allScalarFields, allBitIndex))
                }
            }
        }
        val domainExpr = ef.domain?.let { formatValueDomain(it) }
        val limitExpr = ef.limit?.takeIf { it != "NONE" }?.let { "LimitKey.$it" }
        val namedArgs = mutableListOf<String>()
        when (ef.type) {
            "float_or_id" -> {
                check(ef.readerIdCall == null) {
                    "Expanded float_or_id field '${ef.name}' does not support readerIdCall"
                }
                if (limitExpr != null) namedArgs.add("limit = $limitExpr")
                if (presentIfExpr != null) namedArgs.add("presentIf = $presentIfExpr")
                if (idUses.size == 1) namedArgs.add("id = ${idUses.first()}")
                else if (idUses.size > 1)
                    namedArgs.add("ids = listOf(${idUses.joinToString(", ")})")
                if (domainExpr != null) namedArgs.add("domain = $domainExpr")
                body.addFieldCall("floatOrId", ef.name, namedArgs)
            }
            "int" -> {
                if (idUses.size == 1) namedArgs.add("id = ${idUses.first()}")
                else if (idUses.size > 1)
                    namedArgs.add("ids = listOf(${idUses.joinToString(", ")})")
                if (domainExpr != null) namedArgs.add("domain = $domainExpr")
                if (limitExpr != null) namedArgs.add("limit = $limitExpr")
                if (presentIfExpr != null) namedArgs.add("presentIf = $presentIfExpr")
                if (ef.readerIdCall != null) {
                    check(ef.readerIdCall in VALID_READER_ID_CALLS) {
                        "Unknown ReaderIdCall '${ef.readerIdCall}' on expanded field '${ef.name}'"
                    }
                    namedArgs.add("reader = ReaderIdCall.${ef.readerIdCall}")
                }
                body.addFieldCall("int", ef.name, namedArgs)
            }
            else -> error("Unsupported expanded field type '${ef.type}' on '${ef.name}'")
        }
    }

    /** Emits a packed paint-operation ID using `idEncoding` masks to split ID vs variable deref. */
    fun emitPaintOperationId(
        body: CodeBlock.Builder,
        field: SchemaField,
        v: SchemaFieldValidation,
        presentIfExpr: String?,
        allScalarFields: List<SchemaField>,
        allBitIndex: Map<String, BitOwner>,
    ) {
        val kind = checkNotNull(v.paintOperationIdKind)
        check(kind in VALID_ID_KINDS) {
            "Unknown paintOperationIdKind '$kind' on '${field.name}'"
        }
        val unsupported = buildList {
            if (v.wireType != null && v.wireType != "int") add("wireType")
            if (v.domain != null) add("domain")
            if (v.requiredValues != null) add("requiredValues")
            if (v.bits != null) add("bits")
            if (v.reservedMask != null) add("reservedMask")
            if (v.limit != null) add("limit")
            if (v.readerIdCall != null) add("readerIdCall")
            if (v.idUse != null) add("idUse")
            if (v.idUses.isNotEmpty()) add("idUses")
            if (v.nestedContent != null) add("nestedContent")
            if (v.minimumCount != null) add("minimumCount")
            if (v.minimumLength != null) add("minimumLength")
            if (v.tooShortNote != null) add("tooShortNote")
            if (v.signedLength) add("signedLength")
            if (field.bits != null) add("field.bits")
            if (field.mustBeZeroBits != null) add("mustBeZeroBits")
        }
        check(unsupported.isEmpty()) {
            "paintOperationId field '${field.name}' does not support " +
                unsupported.joinToString(", ")
        }
        val idEncoding =
            checkNotNull(schema.idEncoding) {
                "Missing idEncoding in operations.json (required for paintOperationId on '${field.name}')"
            }
        val ptrDereference = idEncoding.ptrDereference
        check(ptrDereference != 0 && ptrDereference.countOneBits() == 1) {
            "idEncoding.ptrDereference must be a single-bit mask, found ${hexLiteral(ptrDereference)}"
        }
        val derefLowBit = ptrDereference.countTrailingZeroBits()
        val valueMask = idEncoding.valueMask
        val valueBitCount = valueMask.countOneBits()
        val expectedValueMask = if (valueBitCount == 32) -1 else (1 shl valueBitCount) - 1
        check(valueMask != 0 && valueMask == expectedValueMask) {
            "idEncoding.valueMask must be a contiguous low-bit mask, found ${hexLiteral(valueMask)}"
        }
        check((ptrDereference and valueMask) == 0) {
            "idEncoding.ptrDereference (${hexLiteral(ptrDereference)}) and valueMask " +
                "(${hexLiteral(valueMask)}) must not overlap"
        }
        val derefHex = hexLiteral(ptrDereference)
        val hasDerefBit = "idWhenMasked(\"${field.name}\", $derefHex, $derefHex)"
        val isVarExpr =
            if (v.paintOperationIdAlsoDereferencedBy != null) {
                val extra =
                    conditionCompiler.compileCondition(
                        v.paintOperationIdAlsoDereferencedBy,
                        allScalarFields,
                        allBitIndex,
                        forIdUse = true,
                    )
                check(!extra.isNegated) {
                    "Cannot combine negated paintOperationIdAlsoDereferencedBy condition " +
                        "'${v.paintOperationIdAlsoDereferencedBy}' with 'or' on '${field.name}'"
                }
                "($hasDerefBit or ${extra.code})"
            } else {
                hasDerefBit
            }
        val negatedVarExpr =
            if (conditionCompiler.isSingleParenGroup(isVarExpr)) "!$isVarExpr" else "!($isVarExpr)"
        val mainUseArgs = mutableListOf("kind = IdKind.$kind")
        if (v.paintOperationIdAbsent != null) {
            mainUseArgs.add("absent = ${formatAbsentValue(v.paintOperationIdAbsent)}")
        }
        if (v.paintOperationIdDereferenced) {
            mainUseArgs.add("isDereferenced = true")
        }
        mainUseArgs.add("onlyIf = $negatedVarExpr")
        val mainFn = if (v.paintOperationIdMutates) "mutates" else "references"
        val mainUse = "$mainFn(${mainUseArgs.joinToString(", ")})"
        val varUse = "references(kind = IdKind.INTEGER, onlyIf = $isVarExpr)"

        body.add("int(\n")
        body.indent()
        body.addStatement("name = %S,", field.name)
        body.addStatement("reader = ReaderIdCall.READ_ID,")
        if (presentIfExpr != null) {
            body.addStatement("presentIf = %L,", presentIfExpr)
        }
        body.add("bits = listOf(\n")
        body.indent()
        body.addStatement(
            "BitRange(%S, lowBit = 0, bitCount = %L, id = %L),",
            field.name,
            valueBitCount,
            mainUse,
        )
        body.addStatement(
            "BitRange(%S, lowBit = 0, bitCount = %L, id = %L),",
            "${field.name}Variable",
            valueBitCount,
            varUse,
        )
        body.addStatement("BitRange(%S, lowBit = %L, bitCount = 1),", "dereference", derefLowBit)
        body.unindent()
        body.addStatement("),")
        body.unindent()
        body.addStatement(")")
    }

    /**
     * Emits `structs("parameters")` grouping sparse tagged params by key, ID, scalar, and array.
     */
    fun emitSparseParameters(
        body: CodeBlock.Builder,
        op: SchemaOperation,
        params: List<SchemaSparseParam>,
    ) {
        val countExpr =
            resolvePrefixCountExpr(
                lengthType = op.sparseCountType ?: "ushort",
                context = "sparseCountType on operation '${op.name}'",
            )
        check(params.isNotEmpty()) {
            "Sparse parameters on operation '${op.name}' must not be empty"
        }
        val keyFn =
            when (op.sparseKeyType) {
                null,
                "ubyte" -> "byte"
                "int" -> "int"
                else ->
                    error(
                        "Unsupported sparseKeyType '${op.sparseKeyType}' on operation '${op.name}': " +
                            "FieldListBuilder only supports requiredValues on unsigned byte (ubyte) and int keys"
                    )
            }
        val ids = params.map { it.id }.sorted()
        check(ids.distinct().size == ids.size) {
            "Duplicate sparse parameter IDs on operation '${op.name}': $ids"
        }
        if (keyFn == "byte") {
            check(ids.first() in 0..0xFF && ids.last() in 0..0xFF) {
                "Unsigned byte sparse parameter IDs on operation '${op.name}' must be in 0..255, " +
                    "found $ids"
            }
        }
        val domainExpr =
            if (
                ids.size > 1 && ids.last().toLong() - ids.first().toLong() + 1L == ids.size.toLong()
            ) {
                "ValueDomain.range(${ids.first()}..${ids.last()})"
            } else {
                "ValueDomain.of(${ids.joinToString(", ")})"
            }

        body.beginControlFlow("structs(%S, limit = null, count = %L)", "parameters", countExpr)
        body.addStatement("%L(%S, requiredValues = %L)", keyFn, "id", domainExpr)

        val plainIntIds = mutableListOf<Int>()
        val plainFloatOrIdIds = mutableListOf<Int>()
        val plainFloatIds = mutableListOf<Int>()
        val plainBoolIds = mutableListOf<Int>()
        val idParams = mutableListOf<SchemaSparseParam>()
        val arrayParams = mutableListOf<SchemaSparseParam>()

        for (sp in params.sortedBy { it.id }) {
            val spVal = sp.validation
            val explicitNone = spVal?.idUse?.role == "NONE"
            val hasExplicitIdUse = spVal?.idUse != null && !explicitNone
            val hasId = !explicitNone && !sp.ignored && (spVal?.idUse != null || sp.role != null)
            when {
                sp.type.endsWith("[]") -> {
                    check(!hasExplicitIdUse && !hasId && spVal?.readerIdCall == null) {
                        "Sparse array param '${sp.name}' on '${op.name}' does not support " +
                            "ID role, idUse, or readerIdCall"
                    }
                    arrayParams.add(sp)
                }
                sp.ignored && hasExplicitIdUse ->
                    error(
                        "Ignored sparse param '${sp.name}' on '${op.name}' cannot specify " +
                            "non-NONE validation.idUse"
                    )
                hasId -> {
                    check(sp.type == "int" || sp.type == "color" || sp.type == "int_id") {
                        "Sparse ID param '${sp.name}' on '${op.name}' has unsupported wire type " +
                            "'${sp.type}' (expected int/color/int_id)"
                    }
                    check(spVal?.limit == null || spVal.limit == "NONE") {
                        "Sparse scalar param '${sp.name}' on '${op.name}' does not support " +
                            "limit '${spVal?.limit}'"
                    }
                    idParams.add(sp)
                }
                sp.type == "int" ||
                    sp.type == "color" ||
                    sp.type == "int_id" ||
                    sp.type == "float_or_id" ||
                    sp.type == "float" ||
                    sp.type == "boolean" -> {
                    check(spVal?.limit == null || spVal.limit == "NONE") {
                        "Sparse scalar param '${sp.name}' on '${op.name}' does not support " +
                            "limit '${spVal?.limit}'"
                    }
                    check(spVal?.readerIdCall == null || spVal.readerIdCall == "NONE") {
                        "Plain sparse scalar param '${sp.name}' on '${op.name}' does not support " +
                            "readerIdCall '${spVal?.readerIdCall}'"
                    }
                    when (sp.type) {
                        "int",
                        "color",
                        "int_id" -> plainIntIds.add(sp.id)
                        "float_or_id" ->
                            if (sp.ignored) plainFloatIds.add(sp.id)
                            else plainFloatOrIdIds.add(sp.id)
                        "float" -> plainFloatIds.add(sp.id)
                        "boolean" -> plainBoolIds.add(sp.id)
                    }
                }
                else ->
                    error(
                        "Unsupported sparse param type '${sp.type}' on '${sp.name}' in " +
                            "operation '${op.name}'"
                    )
            }
        }

        val seenFieldNames = hashSetOf("id")
        fun recordFieldName(fieldName: String) {
            check(seenFieldNames.add(fieldName)) {
                "Duplicate generated sparse parameter field name '$fieldName' on operation " +
                    "'${op.name}'"
            }
        }

        for (sp in idParams) {
            val spVal = sp.validation
            val idUse =
                formatSchemaIdUse(
                    override = spVal?.idUse,
                    defaultRole = sp.role,
                    defaultKind = sp.idKind,
                    allFields = emptyList(),
                    bitIndex = emptyMap(),
                )
            val reader = spVal?.readerIdCall ?: "NONE"
            check(reader in VALID_READER_ID_CALLS) {
                "Unknown ReaderIdCall '$reader' on sparse param '${sp.name}' in " +
                    "operation '${op.name}'"
            }
            val fieldName = if (sp.name == "id") "ownId" else sp.name
            recordFieldName(fieldName)
            body.addStatement(
                "int(name = %S, id = %L, presentIf = whenEquals(%S, %L), reader = ReaderIdCall.%L)",
                fieldName,
                idUse,
                "id",
                sp.id,
                reader,
            )
        }
        if (plainIntIds.isNotEmpty()) {
            recordFieldName("intValue")
            val cond = formatIdMatch("id", plainIntIds)
            body.addStatement("int(%S, presentIf = %L)", "intValue", cond)
        }
        if (plainFloatOrIdIds.isNotEmpty()) {
            recordFieldName("floatValue")
            val cond = formatIdMatch("id", plainFloatOrIdIds)
            body.addStatement("floatOrId(%S, presentIf = %L)", "floatValue", cond)
        }
        if (plainFloatIds.isNotEmpty()) {
            val cond = formatIdMatch("id", plainFloatIds)
            val floatFieldName =
                if (plainFloatOrIdIds.isNotEmpty()) "rawFloatValue" else "floatValue"
            recordFieldName(floatFieldName)
            body.addStatement("float(%S, presentIf = %L)", floatFieldName, cond)
        }
        if (plainBoolIds.isNotEmpty()) {
            recordFieldName("booleanValue")
            val cond = formatIdMatch("id", plainBoolIds)
            body.addStatement("boolean(%S, presentIf = %L)", "booleanValue", cond)
        }
        for (sp in arrayParams) {
            val elemType =
                when (sp.type) {
                    "int[]" -> "WireType.INT"
                    "float_or_id[]" -> if (sp.ignored) "WireType.FLOAT" else "WireType.FLOAT_OR_ID"
                    "short[]" -> "WireType.SHORT"
                    else ->
                        error(
                            "Unsupported sparse array param type '${sp.type}' on '${sp.name}' " +
                                "in operation '${op.name}'"
                        )
                }
            val limit =
                when (val rawLimit = sp.validation?.limit) {
                    null,
                    "NONE" -> "null"
                    else -> "LimitKey.$rawLimit"
                }
            val count =
                resolvePrefixCountExpr(
                    lengthType = sp.lengthType ?: "ushort",
                    context = "sparse parameter '${sp.name}' on operation '${op.name}'",
                )
            val fieldName = if (sp.name == "id") "ownId" else sp.name
            recordFieldName(fieldName)
            body.addStatement(
                "array(name = %S, element = %L, limit = %L, count = %L, " +
                    "presentIf = whenEquals(%S, %L))",
                fieldName,
                elemType,
                limit,
                count,
                "id",
                sp.id,
            )
        }
        body.endControlFlow()
    }

    private fun CodeBlock.Builder.addFieldCall(
        fnName: String,
        fieldName: String,
        namedArgs: List<String>,
    ) {
        if (namedArgs.isEmpty()) {
            addStatement("%L(%S)", fnName, fieldName)
        } else {
            addStatement("%L(%S, %L)", fnName, fieldName, namedArgs.joinToString(", "))
        }
    }

    /** Builds `listOf(BitRange(...))` from validation overrides or unskipped schema bitfields. */
    fun resolveBitsExpr(
        field: SchemaField,
        v: SchemaFieldValidation?,
        allFields: List<SchemaField>,
        bitIndex: Map<String, BitOwner>,
    ): String? {
        if (v?.bits != null) {
            if (v.bits.isEmpty()) return null
            return "listOf(" +
                v.bits.joinToString(", ") { formatValidatorBitRange(it, allFields, bitIndex) } +
                ")"
        }
        val schemaBits = field.bits ?: return null
        val kept = schemaBits.filter { it.validation?.skip != true }
        if (kept.isEmpty()) return null
        return "listOf(" +
            kept.joinToString(", ") { formatSchemaBitField(it, allFields, bitIndex) } +
            ")"
    }

    /**
     * Resolves `defines`/`references`/`mutates` calls from validation overrides or field `role`.
     */
    fun resolveFieldIdUses(
        field: SchemaField,
        v: SchemaFieldValidation?,
        allFields: List<SchemaField>,
        bitIndex: Map<String, BitOwner>,
    ): List<String> {
        if (v != null && v.idUses.isNotEmpty()) {
            return v.idUses
                .filter { it.role != "NONE" }
                .map { formatSchemaIdUse(it, field.role, field.idKind, allFields, bitIndex) }
        }
        if (v?.idUse != null) {
            if (v.idUse.role == "NONE") return emptyList()
            return listOf(formatSchemaIdUse(v.idUse, field.role, field.idKind, allFields, bitIndex))
        }
        // Only infer ID use if the field itself has a role (not just bits)
        if (field.role != null) {
            return listOf(formatSchemaIdUse(null, field.role, field.idKind, allFields, bitIndex))
        }
        return emptyList()
    }

    /** Resolves `LimitKey.*` or `null` from override, `JAVA_LIMIT_TO_KEY`, or [defaultLimit]. */
    fun resolveLimitExpr(
        field: SchemaField,
        v: SchemaFieldValidation?,
        defaultLimit: String?,
    ): String {
        val explicit = v?.limit
        if (explicit != null) {
            return if (explicit == "NONE") "null" else "LimitKey.$explicit"
        }
        val jLimit = field.javaLimit
        if (jLimit != null) {
            check(jLimit in JAVA_LIMIT_TO_KEY) {
                "Unmapped javaLimit '$jLimit' on field '${field.name}'; add it to " +
                    "JAVA_LIMIT_TO_KEY or specify validation.limit explicitly"
            }
            val mapped = JAVA_LIMIT_TO_KEY[jLimit]
            return if (mapped != null) "LimitKey.$mapped" else (defaultLimit ?: "null")
        }
        return defaultLimit ?: "null"
    }

    /**
     * Resolves a `CountSource` expression (`countFrom` or prefix); `null` means default
     * `INT_COUNT`.
     */
    fun resolveCountExpr(
        field: SchemaField,
        v: SchemaFieldValidation?,
        priorScalarFields: List<SchemaField>,
        priorBitIndex: Map<String, BitOwner>,
    ): String? {
        val cf = field.countFrom
        if (cf != null) {
            check(v?.signedLength != true) {
                "Field '${field.name}' cannot combine countFrom='$cf' with signedLength = true"
            }
            val scalarTarget = priorScalarFields.firstOrNull { it.name == cf }
            if (scalarTarget != null) {
                val targetType = conditionCompiler.effectiveScalarWireType(scalarTarget)
                check(conditionCompiler.isIntegerCountScalarType(targetType)) {
                    "Unsupported $targetType field '$cf' in countFrom on '${field.name}' " +
                        "(expected an 8-, 16-, or 32-bit integer field)"
                }
                return "countFrom(\"$cf\")"
            }
            val owner = priorBitIndex[cf]
            if (owner != null) {
                val parentType = conditionCompiler.effectiveScalarWireType(owner.parentField)
                check(conditionCompiler.isIntegerCountScalarType(parentType)) {
                    "Bitfield '$cf' on $parentType field '${owner.fieldName}' is unsupported " +
                        "in countFrom on '${field.name}' (expected an 8-, 16-, or 32-bit " +
                        "integer field)"
                }
                check(!owner.bit.signed) {
                    "Signed bitfield '$cf' on '${owner.fieldName}' is unsupported in countFrom " +
                        "on '${field.name}' (CountSource.Field extracts unsigned bits)"
                }
                return "countFrom(\"${owner.fieldName}\", lowBit = ${owner.bit.lowBit}, bitCount = ${owner.bit.bitWidth})"
            }
            error("Unknown or non-prior scalar field '$cf' in countFrom on '${field.name}'")
        }
        if (v?.signedLength == true) {
            check(field.effectiveLengthType == "short") {
                "signedLength = true on field '${field.name}' requires lengthType 'short', " +
                    "found '${field.effectiveLengthType}'"
            }
            return "SIGNED_SHORT_COUNT"
        }
        val resolved =
            resolvePrefixCountExpr(
                lengthType = field.effectiveLengthType,
                context = "field '${field.name}'",
            )
        return if (resolved == "INT_COUNT") null else resolved
    }

    /** Resolves `NestedContent.*` from validation override or `encoding` for nested validation. */
    fun resolveNestedContentExpr(field: SchemaField, v: SchemaFieldValidation?): String? {
        val explicit = v?.nestedContent
        if (explicit != null) {
            check(explicit in VALID_NESTED_CONTENTS) {
                "Unknown nestedContent '$explicit' on field '${field.name}'"
            }
            return if (explicit == "NONE") null else "NestedContent.$explicit"
        }
        return when (field.encoding) {
            "paint_bundle" -> "NestedContent.PAINT_BUNDLE"
            "path_commands" -> "NestedContent.PATH"
            "rpn_float_expression" -> "NestedContent.FLOAT_EXPRESSION"
            "rpn_matrix_expression" -> "NestedContent.MATRIX_EXPRESSION"
            "rpn_integer_expression" -> "NestedContent.INTEGER_EXPRESSION"
            "float_animation_spec" -> "NestedContent.ANIMATION_SPEC"
            else -> null
        }
    }

    /**
     * Returns true for primitive wire array types (`int[]`, `short[]`, `float[]`, `float_or_id[]`).
     */
    fun isPrimitiveArrayType(type: String): Boolean =
        type == "int[]" || type == "short[]" || type == "float[]" || type == "float_or_id[]"

    /** Combines parent and child `presentIf`, dropping parent when child already implies it. */
    private fun resolveExpandedPresentIf(
        parentPresentIf: String?,
        parentCompiled: CompiledCondition?,
        childPresentIf: String?,
        priorScalarFields: List<SchemaField>,
        priorBitIndex: Map<String, BitOwner>,
    ): String? {
        check((parentPresentIf == null) == (parentCompiled == null)) {
            "parentPresentIf and parentCompiled must both be null or both be non-null"
        }
        if (parentPresentIf == null || parentCompiled == null) {
            return childPresentIf?.let {
                conditionCompiler
                    .compileCondition(it, priorScalarFields, priorBitIndex, forIdUse = false)
                    .code
            }
        }
        if (childPresentIf == null) {
            return parentCompiled.code
        }
        val childCompiled =
            conditionCompiler.compileCondition(
                childPresentIf,
                priorScalarFields,
                priorBitIndex,
                forIdUse = false,
            )
        // If childPresentIf already implies parentPresentIf (e.g., parent is a disjunction
        // "(tag >> 10) == 0 || (tag >> 10) == 1" and child is one branch "(tag & ~0x3FF) == 1024"),
        // parent && child simplifies directly to child.
        if (
            !parentCompiled.isNegated &&
                !childCompiled.isNegated &&
                childCompiled.terms.isNotEmpty() &&
                childCompiled.terms.all { it in parentCompiled.terms }
        ) {
            return childCompiled.code
        }
        // For negated conditions !(P) and !(P || Q), child strictly implies parent.
        if (
            parentCompiled.isNegated &&
                childCompiled.isNegated &&
                parentCompiled.terms.isNotEmpty() &&
                parentCompiled.terms.all { it in childCompiled.terms }
        ) {
            return childCompiled.code
        }
        val combined = "($parentPresentIf) && ($childPresentIf)"
        return conditionCompiler
            .compileCondition(combined, priorScalarFields, priorBitIndex, forIdUse = false)
            .code
    }

    private fun formatIdMatch(fieldName: String, ids: List<Int>): String =
        if (ids.size == 1) "whenEquals(\"$fieldName\", ${ids.first()})"
        else "whenOneOf(\"$fieldName\", ${ids.joinToString(", ")})"

    private fun formatValidatorBitRange(
        br: SchemaValidatorBitRange,
        allFields: List<SchemaField>,
        bitIndex: Map<String, BitOwner>,
    ): String {
        val args =
            mutableListOf("\"${br.name}\"", "lowBit = ${br.lowBit}", "bitCount = ${br.bitCount}")
        if (br.isSigned) args.add("isSigned = true")
        if (br.idUse != null && br.idUse.role != "NONE") {
            args.add("id = ${formatSchemaIdUse(br.idUse, null, null, allFields, bitIndex)}")
        }
        if (br.domain != null) {
            args.add("domain = ${formatValueDomain(br.domain)}")
        }
        return "BitRange(${args.joinToString(", ")})"
    }

    private fun formatSchemaBitField(
        bf: SchemaBitField,
        allFields: List<SchemaField>,
        bitIndex: Map<String, BitOwner>,
    ): String {
        val bv = bf.validation
        val args =
            mutableListOf("\"${bf.name}\"", "lowBit = ${bf.lowBit}", "bitCount = ${bf.bitWidth}")
        if (bf.signed) args.add("isSigned = true")
        val hasId = bv?.idUse?.role != "NONE" && (bv?.idUse != null || bf.role != null)
        if (hasId) {
            args.add(
                "id = ${formatSchemaIdUse(bv?.idUse, bf.role, bf.idKind, allFields, bitIndex)}"
            )
        }
        if (bv?.domain != null) {
            args.add("domain = ${formatValueDomain(bv.domain)}")
        }
        return "BitRange(${args.joinToString(", ")})"
    }

    /**
     * Formats one `defines`/`references`/`mutates` call while rejecting incompatible role options.
     */
    private fun formatSchemaIdUse(
        override: SchemaIdUse?,
        defaultRole: String?,
        defaultKind: String?,
        allFields: List<SchemaField>,
        bitIndex: Map<String, BitOwner>,
    ): String {
        val role =
            override?.role
                ?: when (defaultRole) {
                    "idDef" -> "DEFINES"
                    "idRef" -> "REFERENCES"
                    "idMutate" -> "MUTATES"
                    else -> error("Cannot determine IdRole (defaultRole=$defaultRole)")
                }
        val kindExpr =
            when (val k = override?.kind) {
                "ANY" -> null
                null -> defaultKind?.let { mapSchemaIdKind(it) }
                else -> {
                    check(k in VALID_ID_USE_KINDS) { "Unknown IdKind '$k'" }
                    "IdKind.$k"
                }
            }
        val absent = override?.absentValues.orEmpty()
        val maxAbsent = if (role == "DEFINES") 1 else 2
        check(absent.size <= maxAbsent) {
            if (role == "DEFINES") {
                "IdRole.DEFINES supports at most 1 absent value (absent), found ${absent.size}"
            } else {
                "IdUse supports at most 2 absentValues (absent + alsoAbsent), found ${absent.size}"
            }
        }
        val scope = override?.scope
        if (scope != null) {
            check(scope in VALID_ID_SCOPES) { "Unknown IdScope '$scope'" }
        }
        val isDereferenced = override?.isDereferenced ?: false
        val createsIfAbsent = override?.createsIfAbsent ?: false
        val encoding = override?.encoding
        if (encoding != null) {
            check(encoding in VALID_ID_ENCODINGS) { "Unknown IdEncoding '$encoding'" }
        }
        val onlyIf =
            override?.onlyIf?.let {
                conditionCompiler.compileCondition(it, allFields, bitIndex, forIdUse = true).code
            }
        val firstApiLevel = override?.firstApiLevel ?: 0
        val initialValueOpcode = override?.initialValueOpcode

        val args = mutableListOf<String>()
        if (kindExpr != null) args.add("kind = $kindExpr")
        if (absent.isNotEmpty()) {
            args.add("absent = ${formatAbsentValue(absent[0])}")
            if (absent.size > 1) {
                args.add("alsoAbsent = ${formatAbsentValue(absent[1])}")
            }
        }
        when (role) {
            "DEFINES" -> {
                check(kindExpr != "IdKind.LIST") { "IdRole.DEFINES does not support kind LIST" }
                check(!isDereferenced) { "IdRole.DEFINES does not support isDereferenced" }
                check(!createsIfAbsent) { "IdRole.DEFINES does not support createsIfAbsent" }
                check(encoding == null || encoding == "INT") {
                    "IdRole.DEFINES does not support encoding '$encoding'"
                }
                check(firstApiLevel == 0) {
                    "IdRole.DEFINES does not support firstApiLevel ($firstApiLevel)"
                }
                if (scope != null && scope != "STREAM") args.add("scope = IdScope.$scope")
                if (onlyIf != null) args.add("onlyIf = $onlyIf")
                if (initialValueOpcode != null) {
                    args.add("overInitialValueOf = $initialValueOpcode")
                }
                return "defines(${args.joinToString(", ")})"
            }
            "REFERENCES" -> {
                check(scope == null || scope == "STREAM") {
                    "IdRole.REFERENCES does not support scope '$scope'"
                }
                check(!createsIfAbsent) { "IdRole.REFERENCES does not support createsIfAbsent" }
                check(initialValueOpcode == null) {
                    "IdRole.REFERENCES does not support initialValueOpcode ($initialValueOpcode)"
                }
                if (isDereferenced) args.add("isDereferenced = true")
                if (encoding != null && encoding != "INT")
                    args.add("encoding = IdEncoding.$encoding")
                if (onlyIf != null) args.add("onlyIf = $onlyIf")
                if (firstApiLevel > 0) args.add("fromApiLevel = $firstApiLevel")
                return "references(${args.joinToString(", ")})"
            }
            "MUTATES" -> {
                check(!(isDereferenced && createsIfAbsent)) {
                    "IdRole.MUTATES cannot combine isDereferenced and createsIfAbsent"
                }
                check(scope == null || scope == "STREAM") {
                    "IdRole.MUTATES does not support scope '$scope'"
                }
                check(encoding == null || encoding == "INT") {
                    "IdRole.MUTATES does not support encoding '$encoding'"
                }
                check(firstApiLevel == 0) {
                    "IdRole.MUTATES does not support firstApiLevel ($firstApiLevel)"
                }
                check(initialValueOpcode == null) {
                    "IdRole.MUTATES does not support initialValueOpcode ($initialValueOpcode)"
                }
                if (isDereferenced) args.add("isDereferenced = true")
                if (createsIfAbsent) args.add("createsIfAbsent = true")
                if (onlyIf != null) args.add("onlyIf = $onlyIf")
                return "mutates(${args.joinToString(", ")})"
            }
            else -> error("Unsupported IdRole '$role'")
        }
    }

    private fun formatAbsentValue(value: Int): String =
        if (value == CANONICAL_NAN_BITS) "WireIds.CANONICAL_NAN" else value.toString()

    /** Maps schema `idKind` names to `IdKind.*`, returning `null` for untyped/polymorphic kinds. */
    private fun mapSchemaIdKind(raw: String): String? =
        when (raw) {
            "float" -> "IdKind.FLOAT"
            "int",
            "integerVariable",
            "integerExpression" -> "IdKind.INTEGER"
            "long" -> "IdKind.LONG"
            "boolean" -> "IdKind.BOOLEAN"
            "color" -> "IdKind.COLOR"
            "text" -> "IdKind.TEXT"
            "bitmap" -> "IdKind.BITMAP"
            "path" -> "IdKind.PATH"
            "shader" -> "IdKind.SHADER"
            "font" -> "IdKind.FONT"
            "bitmapFont" -> "IdKind.BITMAP_FONT"
            "dataMap" -> "IdKind.DATA_MAP"
            "idList" -> "IdKind.ID_LIST"
            "floatList" -> "IdKind.FLOAT_LIST"
            "matrix" -> "IdKind.MATRIX"
            "function" -> "IdKind.FUNCTION"
            "particles" -> "IdKind.PARTICLES"
            "pattern" -> "IdKind.PATTERN"
            "component",
            "animation",
            "clickArea" -> "IdKind.COMPONENT"
            "mesh" -> "IdKind.MESH"
            "sound" -> "IdKind.SOUND"
            "textStyle" -> "IdKind.TEXT_STYLE"
            "referencedOperations" -> "IdKind.REFERENCED_OPERATIONS"
            "list" -> "IdKind.LIST"
            "variable",
            "binary",
            "action" -> null
            else -> error("Unknown schema idKind '$raw'")
        }

    /** Maps a schema `lengthType` (`int`/`ushort`/`short`/`ubyte`) to its `CountSource.Prefix`. */
    private fun resolvePrefixCountExpr(lengthType: String, context: String): String =
        when (lengthType) {
            "int" -> "INT_COUNT"
            "ushort" -> "SHORT_COUNT"
            "short" -> "SIGNED_SHORT_COUNT"
            "ubyte" -> "CountSource.Prefix(WireType.BYTE)"
            else ->
                error(
                    "Unsupported lengthType '$lengthType' on $context " +
                        "(CountSource.Prefix supports 'int', 'ushort', 'short', and 'ubyte')"
                )
        }

    companion object {
        private val JAVA_LIMIT_TO_KEY: Map<String, String?> =
            mapOf(
                "Limits.MAX_TABLE_SIZE" to "HEADER_PROPERTIES",
                "Limits.MAX_BINARY_DATA" to "BINARY_DATA_BYTES",
                "Limits.MAX_EXPRESSION_SIZE" to "FLOAT_EXPRESSION_LENGTH",
                "Limits.MAX_FUNCTION_ARGUMENTS" to "FUNCTION_DEFINE_ARGUMENTS",
                "Limits.MAX_STRING_SIZE" to "STRING_BYTES",
                "Limits.MAX_MESH_2D_INDICES" to "MESH_INDICES",
                "Limits.MAX_MESH_2D_VERTICES * 2" to "MESH_COORDINATES",
                "Limits.MAX_MESH_2D_VERTICES" to "MESH_VERTICES",
                "Limits.MAX_MESH_2D_WIDTH_SAMPLES" to "MESH_WIDTH_SAMPLES",
                "PathData.MAX_PATH_LENGTH" to "PATH_DATA_FLOATS",
                "IntegerExpression.MAX_SIZE" to "INTEGER_EXPRESSION_LENGTH",
                "Limits.MAX_DATA_MAP_SIZE" to "DATA_MAP_ENTRIES",
                "DataListIds.MAX_LIST" to "ID_LIST_ENTRIES",
                "DataListFloat.MAX_FLOAT_ARRAY" to "FLOAT_LIST_ENTRIES",
                "Limits.MAX_TOUCH_STOPS" to "TOUCH_STOPS",
                "Limits.MAX_EASING_LEN" to "TOUCH_EASING_LENGTH",
                "PathAppend.MAX_PATH_BUFFER" to "PATH_APPEND_FLOATS",
                "ParticlesCreate.MAX_FLOAT_ARRAY" to "PARTICLE_VARIABLES",
                "ParticlesCreate.MAX_EQU_LENGTH" to "FLOAT_EXPRESSION_LENGTH",
                "Limits.MAX_PARTICLE_FLOAT_ARRAY_SIZE" to "PARTICLE_LOOP_EXPRESSIONS",
                "FloatFunctionCall.MAX_FLOAT_ARRAY_SIZE" to "FUNCTION_CALL_ARGUMENTS",
                "SoundData.MAX_SOUND_DATA_SIZE" to "SOUND_BYTES",
                "TimeAttribute.MAX_ARG_LEN" to "TIME_ATTRIBUTE_ARGUMENTS",
                "Limits.MAX_FONT_DATA" to "FONT_BYTES",
                "ParticlesCompare.MAX_EQU_LENGTH" to "PARTICLE_COMPARE_EXPRESSION_LENGTH",
                "ParticlesCompare.MAX_FLOAT_ARRAY" to "PARTICLE_VARIABLES",
                "SoundExpression.MAX_PARAMS" to "SOUND_EXPRESSION_PARAMETERS",
                "Limits.MAX_SHADER_FLOAT_COUNT" to "SHADER_UNIFORM_FLOATS",
                // Experimental PropertyBundle operations have no LimitKey yet (tracked by
                // JavaLimitsStalenessTest).
                "Limits.MAX_PROPERTY_BUNDLE_ENTRIES" to null,
                "Limits.MAX_PROPERTY_BUNDLE_ENTRIES + 1" to null,
            )
    }
}
