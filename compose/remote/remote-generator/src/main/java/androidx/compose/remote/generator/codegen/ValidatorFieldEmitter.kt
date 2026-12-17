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
import androidx.compose.remote.generator.SchemaField
import androidx.compose.remote.generator.SchemaFieldValidation
import androidx.compose.remote.generator.VALID_READER_ID_CALLS
import androidx.compose.remote.generator.codegen.KotlinValidatorTablesGenerator.Companion.formatValueDomain
import androidx.compose.remote.generator.codegen.KotlinValidatorTablesGenerator.Companion.hexLiteral
import androidx.compose.remote.generator.codegen.KotlinValidatorTablesGenerator.Companion.kotlinStringLiteral
import com.squareup.kotlinpoet.CodeBlock

/**
 * Emits `FieldListBuilder` DSL statements for schema fields (scalars, strings, bytes, primitive
 * arrays, struct arrays, expanded conditional fields, and packed paint-operation IDs).
 */
internal class ValidatorFieldEmitter(
    private val schema: OperationSchema,
    private val conditionCompiler: ValidatorConditionCompiler,
    private val fieldHelpers: ValidatorFieldSpecHelpers,
) {

    /** Collects emitted scalar fields (excluding skipped length prefixes) for `onlyIf` lookups. */
    fun collectEmittedScalarFields(
        fields: List<SchemaField>,
        skipLengthField: String?,
    ): List<SchemaField> {
        val result = mutableListOf<SchemaField>()
        for (field in fields) {
            if (skipLengthField != null && field.name == skipLengthField) continue
            recordEmittedScalars(field, result)
        }
        return result
    }

    /** Appends [field] (or its expanded union branches) to [out] if it emits scalar wire values. */
    fun recordEmittedScalars(field: SchemaField, out: MutableList<SchemaField>) {
        val expanded = field.validation?.expandedFields
        if (expanded != null) {
            for (ef in expanded) {
                out.add(
                    SchemaField(name = ef.name, type = ef.type, description = "", enumValues = null)
                )
            }
            return
        }
        if (conditionCompiler.isEmittedScalarField(field)) {
            out.add(field)
        }
    }

    /**
     * Emits `FieldListBuilder` DSL for [field] across unions, paint IDs, arrays, strings, bytes,
     * and scalars.
     */
    fun emitField(
        body: CodeBlock.Builder,
        field: SchemaField,
        priorScalarFields: List<SchemaField>,
        allScalarFields: List<SchemaField>,
        allBitIndex: Map<String, BitOwner>,
        skipLengthField: String?,
        skipPayloadField: String?,
        activeStructs: Set<String> = emptySet(),
    ) {
        check((skipLengthField == null) == (skipPayloadField == null)) {
            "skipLengthField and skipPayloadField must both be null or both be non-null"
        }
        check(skipLengthField == null || field.name != skipLengthField) {
            "Field '${field.name}' is the conditionalSkip length field '$skipLengthField', which " +
                "is consumed by skipPayloadField '$skipPayloadField' and must not be emitted " +
                "separately"
        }
        val v = field.validation
        val priorBitIndex = conditionCompiler.buildBitIndex(priorScalarFields)

        // 1. Expanded conditional union fields (e.g., GraphicsLayerAttribute.value,
        // CustomProperty.rawValue)
        if (v?.expandedFields != null) {
            check(v.expandedFields.isNotEmpty()) {
                "Field '${field.name}' expandedFields must not be empty"
            }
            val parentPresentIf =
                if (skipPayloadField != null && field.name == skipPayloadField) null
                else field.presentIf
            val parentCompiled = parentPresentIf?.let {
                conditionCompiler.compileCondition(
                    it,
                    priorScalarFields,
                    priorBitIndex,
                    forIdUse = false,
                )
            }
            val runningPrior = priorScalarFields.toMutableList()
            for (ef in v.expandedFields) {
                fieldHelpers.emitExpandedField(
                    body,
                    ef,
                    parentPresentIf,
                    parentCompiled,
                    runningPrior,
                    priorBitIndex,
                    allScalarFields,
                    allBitIndex,
                )
                runningPrior.add(
                    SchemaField(name = ef.name, type = ef.type, description = "", enumValues = null)
                )
            }
            return
        }

        val presentIfExpr =
            if (skipPayloadField != null && field.name == skipPayloadField) {
                null
            } else {
                field.presentIf?.let {
                    conditionCompiler
                        .compileCondition(it, priorScalarFields, priorBitIndex, forIdUse = false)
                        .code
                }
            }

        // 2. PaintOperation.getId packed bitfield shorthand
        if (v?.paintOperationIdKind != null) {
            fieldHelpers.emitPaintOperationId(
                body,
                field,
                v,
                presentIfExpr,
                allScalarFields,
                allBitIndex,
            )
            return
        }

        val effectiveType = v?.wireType ?: field.type

        // 3. Struct array
        if (effectiveType.endsWith("[]") && !fieldHelpers.isPrimitiveArrayType(effectiveType)) {
            val structName = effectiveType.removeSuffix("[]")
            check(structName !in activeStructs) {
                "Cyclic struct array reference '$structName' via field '${field.name}'"
            }
            val struct =
                checkNotNull(schema.structs[structName]) {
                    "Unknown struct '$structName' referenced by field '${field.name}'"
                }
            val minimumCount = v?.minimumCount ?: 0
            check(minimumCount == 0) {
                "Struct array field '${field.name}' does not support minimumCount ($minimumCount)"
            }
            check(v?.minimumLength == null && field.minLength == null && v?.tooShortNote == null) {
                "Struct array field '${field.name}' does not support minimumLength, minLength, " +
                    "or tooShortNote"
            }
            val structIdUses =
                fieldHelpers.resolveFieldIdUses(field, v, allScalarFields, allBitIndex)
            val structBitsExpr =
                fieldHelpers.resolveBitsExpr(field, v, allScalarFields, allBitIndex)
            val structReservedMask =
                v?.reservedMask
                    ?: field.mustBeZeroBits?.let { conditionCompiler.parseBitRangeMask(it) }
                    ?: 0
            check(fieldHelpers.resolveNestedContentExpr(field, v) == null) {
                "Struct array field '${field.name}' does not support nestedContent"
            }
            requireNoUnsupportedScalarMetadata(
                fieldName = field.name,
                wireTypeName = "Struct array",
                idUses = structIdUses,
                domainExpr = v?.domain?.let { formatValueDomain(it) },
                reqExpr = v?.requiredValues?.let { formatValueDomain(it) },
                bitsExpr = structBitsExpr,
                reservedMask = structReservedMask,
                readerExpr = v?.readerIdCall?.let { "ReaderIdCall.$it" },
            )
            val limitExpr = fieldHelpers.resolveLimitExpr(field, v, defaultLimit = null)
            val countExpr =
                fieldHelpers.resolveCountExpr(field, v, priorScalarFields, priorBitIndex)
            body.add("structs(\n")
            body.indent()
            body.addStatement("name = %S,", field.name)
            body.addStatement("limit = %L,", limitExpr)
            if (countExpr != null) {
                body.addStatement("count = %L,", countExpr)
            }
            if (presentIfExpr != null) {
                body.addStatement("presentIf = %L,", presentIfExpr)
            }
            body.unindent()
            body.beginControlFlow(")")
            val sAllScalarFields = collectEmittedScalarFields(struct.fields, skipLengthField = null)
            val sAllBitIndex = conditionCompiler.buildBitIndex(sAllScalarFields)
            val sPriorScalarFields = mutableListOf<SchemaField>()
            val nextActiveStructs = activeStructs + structName
            for (sf in struct.fields) {
                emitField(
                    body,
                    sf,
                    sPriorScalarFields,
                    sAllScalarFields,
                    sAllBitIndex,
                    skipLengthField = null,
                    skipPayloadField = null,
                    activeStructs = nextActiveStructs,
                )
                recordEmittedScalars(sf, sPriorScalarFields)
            }
            body.endControlFlow()
            return
        }

        // 4. Primitive array
        if (fieldHelpers.isPrimitiveArrayType(effectiveType)) {
            val elemWireType =
                when (effectiveType) {
                    "int[]" -> "WireType.INT"
                    "short[]" -> "WireType.SHORT"
                    "float[]" -> "WireType.FLOAT"
                    "float_or_id[]" -> "WireType.FLOAT_OR_ID"
                    else -> error("Unsupported array type '$effectiveType'")
                }
            val arrayBitsExpr = fieldHelpers.resolveBitsExpr(field, v, allScalarFields, allBitIndex)
            val arrayReservedMask =
                v?.reservedMask
                    ?: field.mustBeZeroBits?.let { conditionCompiler.parseBitRangeMask(it) }
                    ?: 0
            requireNoUnsupportedScalarMetadata(
                fieldName = field.name,
                wireTypeName = "Primitive array",
                domainExpr = v?.domain?.let { formatValueDomain(it) },
                reqExpr = v?.requiredValues?.let { formatValueDomain(it) },
                bitsExpr = arrayBitsExpr,
                reservedMask = arrayReservedMask,
            )
            check(v?.minimumLength == null && v?.tooShortNote == null) {
                "Primitive array field '${field.name}' does not support minimumLength or " +
                    "tooShortNote"
            }
            val limitExpr = fieldHelpers.resolveLimitExpr(field, v, defaultLimit = null)
            val countExpr =
                fieldHelpers.resolveCountExpr(field, v, priorScalarFields, priorBitIndex)
            val contentExpr = fieldHelpers.resolveNestedContentExpr(field, v)
            val arrayIdUses =
                fieldHelpers.resolveFieldIdUses(field, v, allScalarFields, allBitIndex)
            check(arrayIdUses.size <= 1) {
                "Primitive array field '${field.name}' supports at most 1 IdUse, found " +
                    "${arrayIdUses.size}"
            }
            val idUse = arrayIdUses.firstOrNull()
            val readerExpr = v?.readerIdCall?.let { validateReaderIdCall(it, field.name) }

            body.add("array(\n")
            body.indent()
            body.addStatement("name = %S,", field.name)
            body.addStatement("element = %L,", elemWireType)
            body.addStatement("limit = %L,", limitExpr)
            if (countExpr != null) {
                body.addStatement("count = %L,", countExpr)
            }
            if (contentExpr != null) {
                body.addStatement("content = %L,", contentExpr)
            }
            if (idUse != null) {
                body.addStatement("id = %L,", idUse)
            }
            if (presentIfExpr != null) {
                body.addStatement("presentIf = %L,", presentIfExpr)
            }
            val minimumCount = v?.minimumCount ?: 0
            if (minimumCount > 0) {
                body.addStatement("minimumCount = %L,", minimumCount)
            }
            if (readerExpr != null) {
                body.addStatement("reader = %L,", readerExpr)
            }
            body.unindent()
            body.addStatement(")")
            return
        }

        // 5. String
        if (effectiveType == "string") {
            check(field.lengthType == null || field.lengthType == "int") {
                "string field '${field.name}' only supports a 4-byte 'int' length prefix, " +
                    "found lengthType='${field.lengthType}'"
            }
            check(field.countFrom == null) {
                "string field '${field.name}' with countFrom='${field.countFrom}' is " +
                    "unsupported (string() only supports an inline 4-byte length prefix)"
            }
            val stringIdUses =
                fieldHelpers.resolveFieldIdUses(field, v, allScalarFields, allBitIndex)
            val stringBitsExpr =
                fieldHelpers.resolveBitsExpr(field, v, allScalarFields, allBitIndex)
            val stringReservedMask =
                v?.reservedMask
                    ?: field.mustBeZeroBits?.let { conditionCompiler.parseBitRangeMask(it) }
                    ?: 0
            requireNoUnsupportedScalarMetadata(
                fieldName = field.name,
                wireTypeName = "string",
                idUses = stringIdUses,
                domainExpr = v?.domain?.let { formatValueDomain(it) },
                reqExpr = v?.requiredValues?.let { formatValueDomain(it) },
                bitsExpr = stringBitsExpr,
                reservedMask = stringReservedMask,
                readerExpr = v?.readerIdCall?.let { "ReaderIdCall.$it" },
            )
            check(fieldHelpers.resolveNestedContentExpr(field, v) == null) {
                "string field '${field.name}' does not support nestedContent"
            }
            check(v?.signedLength != true) {
                "string field '${field.name}' does not support signedLength"
            }
            check((v?.minimumCount ?: 0) == 0) {
                "string field '${field.name}' does not support minimumCount (${v?.minimumCount})"
            }
            val limitExpr =
                fieldHelpers.resolveLimitExpr(field, v, defaultLimit = "LimitKey.STRING_BYTES")
            val args = mutableListOf<String>()
            if (limitExpr != "LimitKey.STRING_BYTES") {
                args.add("limit = $limitExpr")
            }
            if (presentIfExpr != null) {
                args.add("presentIf = $presentIfExpr")
            }
            val minimumLength = v?.minimumLength ?: field.minLength ?: 0
            check(minimumLength >= 0) {
                "string field '${field.name}' minimumLength ($minimumLength) must be non-negative"
            }
            if (minimumLength > 0) {
                args.add("minimumLength = $minimumLength")
                val note = checkNotNull(v?.tooShortNote) { "minimumLength requires tooShortNote" }
                args.add("tooShortNote = ${kotlinStringLiteral(note)}")
            } else {
                check(v?.tooShortNote == null) {
                    "string field '${field.name}' specifies tooShortNote without minimumLength"
                }
            }
            body.addFieldCall("string", field.name, args)
            return
        }

        // 6. Bytes
        if (effectiveType == "bytes") {
            check(field.lengthType == null || field.lengthType == "int") {
                "bytes field '${field.name}' only supports a 4-byte 'int' length prefix, " +
                    "found lengthType='${field.lengthType}'"
            }
            val isSkipPayload = skipPayloadField != null && field.name == skipPayloadField
            if (isSkipPayload) {
                check(skipLengthField != null && field.countFrom == skipLengthField) {
                    "conditionalSkip bytes payload '${field.name}' must specify " +
                        "countFrom='$skipLengthField', found '${field.countFrom}'"
                }
            } else {
                check(field.countFrom == null) {
                    "bytes field '${field.name}' with countFrom='${field.countFrom}' is " +
                        "unsupported outside conditionalSkip (bytes() only supports an inline " +
                        "4-byte length prefix)"
                }
            }
            val bytesIdUses =
                fieldHelpers.resolveFieldIdUses(field, v, allScalarFields, allBitIndex)
            val bytesBitsExpr = fieldHelpers.resolveBitsExpr(field, v, allScalarFields, allBitIndex)
            val bytesReservedMask =
                v?.reservedMask
                    ?: field.mustBeZeroBits?.let { conditionCompiler.parseBitRangeMask(it) }
                    ?: 0
            requireNoUnsupportedScalarMetadata(
                fieldName = field.name,
                wireTypeName = "bytes",
                idUses = bytesIdUses,
                domainExpr = v?.domain?.let { formatValueDomain(it) },
                reqExpr = v?.requiredValues?.let { formatValueDomain(it) },
                bitsExpr = bytesBitsExpr,
                reservedMask = bytesReservedMask,
                readerExpr = v?.readerIdCall?.let { "ReaderIdCall.$it" },
            )
            check(v?.signedLength != true) {
                "bytes field '${field.name}' does not support signedLength"
            }
            check((v?.minimumCount ?: 0) == 0) {
                "bytes field '${field.name}' does not support minimumCount (${v?.minimumCount})"
            }
            val minimumLength = v?.minimumLength ?: field.minLength ?: 0
            check(minimumLength == 0) {
                "bytes field '${field.name}' does not support minimumLength ($minimumLength)"
            }
            check(v?.tooShortNote == null) {
                "bytes field '${field.name}' does not support tooShortNote"
            }
            val limitExpr = fieldHelpers.resolveLimitExpr(field, v, defaultLimit = null)
            val contentExpr = fieldHelpers.resolveNestedContentExpr(field, v)
            val args = mutableListOf("limit = $limitExpr")
            if (contentExpr != null) {
                args.add("content = $contentExpr")
            }
            if (presentIfExpr != null) {
                args.add("presentIf = $presentIfExpr")
            }
            body.addFieldCall("bytes", field.name, args)
            return
        }

        // 7. Scalars
        val scalarWireTypeName =
            when (effectiveType) {
                "byte",
                "boolean",
                "short",
                "float",
                "float_or_id",
                "int",
                "color",
                "int_id" -> effectiveType
                "long" -> if (field.encoding == "longEncodedId") "longEncodedId" else "long"
                else -> error("Unsupported scalar field type '$effectiveType' on '${field.name}'")
            }
        requireNoUnsupportedNonScalarMetadata(field, v, scalarWireTypeName)
        val idUses = fieldHelpers.resolveFieldIdUses(field, v, allScalarFields, allBitIndex)
        val domainExpr = v?.domain?.let { formatValueDomain(it) }
        val reqExpr = v?.requiredValues?.let { formatValueDomain(it) }
        val limitExpr = fieldHelpers.resolveLimitExpr(field, v, defaultLimit = null)
        val readerExpr = v?.readerIdCall?.let { validateReaderIdCall(it, field.name) }
        val bitsExpr = fieldHelpers.resolveBitsExpr(field, v, allScalarFields, allBitIndex)
        val reservedMask =
            v?.reservedMask
                ?: field.mustBeZeroBits?.let { conditionCompiler.parseBitRangeMask(it) }
                ?: 0

        when (effectiveType) {
            "byte" -> {
                requireNoUnsupportedScalarMetadata(
                    fieldName = field.name,
                    wireTypeName = "byte",
                    idUses = idUses,
                    bitsExpr = bitsExpr,
                    reservedMask = reservedMask,
                    limitExpr = limitExpr,
                    readerExpr = readerExpr,
                )
                val args = mutableListOf<String>()
                if (domainExpr != null) args.add("domain = $domainExpr")
                if (reqExpr != null) args.add("requiredValues = $reqExpr")
                if (presentIfExpr != null) args.add("presentIf = $presentIfExpr")
                body.addFieldCall("byte", field.name, args)
            }
            "boolean" -> {
                requireNoUnsupportedScalarMetadata(
                    fieldName = field.name,
                    wireTypeName = "boolean",
                    idUses = idUses,
                    domainExpr = domainExpr,
                    reqExpr = reqExpr,
                    bitsExpr = bitsExpr,
                    reservedMask = reservedMask,
                    limitExpr = limitExpr,
                    readerExpr = readerExpr,
                )
                val args = mutableListOf<String>()
                if (presentIfExpr != null) args.add("presentIf = $presentIfExpr")
                body.addFieldCall("boolean", field.name, args)
            }
            "short" -> {
                requireNoUnsupportedScalarMetadata(
                    fieldName = field.name,
                    wireTypeName = "short",
                    idUses = idUses,
                    reqExpr = reqExpr,
                    reservedMask = reservedMask,
                    limitExpr = limitExpr,
                    readerExpr = readerExpr,
                )
                val args = mutableListOf<String>()
                if (domainExpr != null) args.add("domain = $domainExpr")
                if (bitsExpr != null) args.add("bits = $bitsExpr")
                if (presentIfExpr != null) args.add("presentIf = $presentIfExpr")
                body.addFieldCall("short", field.name, args)
            }
            "long" -> {
                if (field.encoding == "longEncodedId") {
                    check(idUses.size <= 1) {
                        "longEncodedId field '${field.name}' supports at most 1 IdUse, found " +
                            "${idUses.size}"
                    }
                    requireNoUnsupportedScalarMetadata(
                        fieldName = field.name,
                        wireTypeName = "longEncodedId",
                        domainExpr = domainExpr,
                        reqExpr = reqExpr,
                        bitsExpr = bitsExpr,
                        reservedMask = reservedMask,
                        limitExpr = limitExpr,
                        readerExpr = readerExpr,
                        presentIfExpr = presentIfExpr,
                    )
                    val args = mutableListOf<String>()
                    if (idUses.isNotEmpty()) args.add("id = ${idUses.first()}")
                    body.addFieldCall("longOrId", field.name, args)
                } else {
                    requireNoUnsupportedScalarMetadata(
                        fieldName = field.name,
                        wireTypeName = "long",
                        idUses = idUses,
                        domainExpr = domainExpr,
                        reqExpr = reqExpr,
                        bitsExpr = bitsExpr,
                        reservedMask = reservedMask,
                        limitExpr = limitExpr,
                        readerExpr = readerExpr,
                    )
                    val args = mutableListOf<String>()
                    if (presentIfExpr != null) args.add("presentIf = $presentIfExpr")
                    body.addFieldCall("long", field.name, args)
                }
            }
            "float" -> {
                requireNoUnsupportedScalarMetadata(
                    fieldName = field.name,
                    wireTypeName = "float",
                    idUses = idUses,
                    reqExpr = reqExpr,
                    bitsExpr = bitsExpr,
                    reservedMask = reservedMask,
                    limitExpr = limitExpr,
                    readerExpr = readerExpr,
                )
                val args = mutableListOf<String>()
                if (presentIfExpr != null) args.add("presentIf = $presentIfExpr")
                if (domainExpr != null) args.add("domain = $domainExpr")
                body.addFieldCall("float", field.name, args)
            }
            "float_or_id" -> {
                requireNoUnsupportedScalarMetadata(
                    fieldName = field.name,
                    wireTypeName = "float_or_id",
                    reqExpr = reqExpr,
                    bitsExpr = bitsExpr,
                    reservedMask = reservedMask,
                    readerExpr = readerExpr,
                )
                val args = mutableListOf<String>()
                if (limitExpr != "null") args.add("limit = $limitExpr")
                if (presentIfExpr != null) args.add("presentIf = $presentIfExpr")
                if (idUses.size == 1) {
                    args.add("id = ${idUses.first()}")
                } else if (idUses.size > 1) {
                    args.add("ids = listOf(${idUses.joinToString(", ")})")
                }
                if (domainExpr != null) args.add("domain = $domainExpr")
                body.addFieldCall("floatOrId", field.name, args)
            }
            "int",
            "color",
            "int_id" -> {
                val args = mutableListOf<String>()
                if (idUses.size == 1) {
                    args.add("id = ${idUses.first()}")
                } else if (idUses.size > 1) {
                    args.add("ids = listOf(${idUses.joinToString(", ")})")
                }
                if (domainExpr != null) args.add("domain = $domainExpr")
                if (reqExpr != null) args.add("requiredValues = $reqExpr")
                if (bitsExpr != null) args.add("bits = $bitsExpr")
                if (reservedMask != 0) args.add("reservedMask = ${hexLiteral(reservedMask)}")
                if (limitExpr != "null") args.add("limit = $limitExpr")
                if (presentIfExpr != null) args.add("presentIf = $presentIfExpr")
                if (readerExpr != null) args.add("reader = $readerExpr")
                body.addFieldCall("int", field.name, args)
            }
            else -> error("Unsupported scalar field type '$effectiveType' on '${field.name}'")
        }
    }

    private fun validateReaderIdCall(raw: String, fieldName: String): String {
        check(raw in VALID_READER_ID_CALLS) {
            "Unknown ReaderIdCall '$raw' on field '$fieldName'"
        }
        return "ReaderIdCall.$raw"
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

    /**
     * Fails generation when a scalar field carries array/string/bytes-only length/count metadata.
     */
    private fun requireNoUnsupportedNonScalarMetadata(
        field: SchemaField,
        v: SchemaFieldValidation?,
        wireTypeName: String,
    ) {
        val unsupported = buildList {
            if (
                v?.nestedContent != null || fieldHelpers.resolveNestedContentExpr(field, v) != null
            ) {
                add("nestedContent")
            }
            if (v?.signedLength == true) add("signedLength")
            if (v?.minimumCount != null) add("minimumCount")
            if (v?.minimumLength != null) add("minimumLength")
            if (field.minLength != null) add("minLength")
            if (v?.tooShortNote != null) add("tooShortNote")
            if (field.lengthType != null) add("lengthType")
            if (field.countFrom != null) add("countFrom")
        }
        check(unsupported.isEmpty()) {
            "$wireTypeName field '${field.name}' does not support ${unsupported.joinToString(", ")}"
        }
    }

    /** Fails generation when a wire type carries validation metadata its DSL overload ignores. */
    private fun requireNoUnsupportedScalarMetadata(
        fieldName: String,
        wireTypeName: String,
        idUses: List<String> = emptyList(),
        domainExpr: String? = null,
        reqExpr: String? = null,
        bitsExpr: String? = null,
        reservedMask: Int = 0,
        limitExpr: String = "null",
        readerExpr: String? = null,
        presentIfExpr: String? = null,
    ) {
        val unsupported = buildList {
            if (idUses.isNotEmpty()) add("idUse")
            if (domainExpr != null) add("domain")
            if (reqExpr != null) add("requiredValues")
            if (bitsExpr != null) add("bits")
            if (reservedMask != 0) add("reservedMask")
            if (limitExpr != "null") add("limit")
            if (readerExpr != null) add("readerIdCall")
            if (presentIfExpr != null) add("presentIf")
        }
        check(unsupported.isEmpty()) {
            "$wireTypeName field '$fieldName' does not support ${unsupported.joinToString(", ")}"
        }
    }
}
