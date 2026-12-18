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

import androidx.annotation.RestrictTo
import java.lang.reflect.Modifier

/**
 * In-memory representation of the RemoteCompose schema parsed from `operations.json`.
 *
 * When a `Header` operation declares `extensions.supportedTags`, keys in [headerTagExpectedTypes]
 * and [headerTagDomains] must reference entries declared there: [headerTagExpectedTypes] records
 * the subset of header tags whose wire type is strictly checked during validation (agreeing with
 * [SchemaTag.type]), and [headerTagDomains] records signed 32-bit value domains for `int` header
 * tags.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class OperationSchema(
    public val schemaVersion: String,
    public val targetApiLevel: Int,
    public val types: Map<String, SchemaTypeDefinition>,
    public val categories: List<SchemaCategory>,
    public val operations: List<SchemaOperation>,
    public val structs: Map<String, SchemaStruct> = emptyMap(),
    public val paintCommands: Map<Int, SchemaPaintCommand> = emptyMap(),
    public val rpnOperators: SchemaRpnOperatorTable? = null,
    public val intRpnOperators: SchemaRpnOperatorTable? = null,
    public val pathCommands: Map<Int, SchemaPathCommand> = emptyMap(),
    public val systemVariables: List<SchemaSystemVariable> = emptyList(),
    public val headerConstants: Map<String, Map<String, Int>> = emptyMap(),
    public val visibilityConstants: Map<String, Int> = emptyMap(),
    public val idEncoding: SchemaIdEncoding? = null,
    public val animationSpec: SchemaAnimationSpec? = null,
    public val pathEffects: SchemaPathEffects? = null,
    public val reservedOpcodes: List<SchemaReservedOpcode> = emptyList(),
    public val graphicsLayerConstants: Map<String, Map<String, Int>> = emptyMap(),
    public val headerTagExpectedTypes: Map<String, String> = emptyMap(),
    public val headerTagDomains: Map<String, SchemaValueDomain> = emptyMap(),
) {
    public val operationsById: Map<Int, SchemaOperation> = operations.associateBy { it.id }
    public val operationsByName: Map<String, SchemaOperation> = operations.associateBy { it.name }
    public val systemVariablesById: Map<Int, SchemaSystemVariable> = systemVariables.associateBy {
        it.id
    }
    public val systemVariablesByName: Map<String, SchemaSystemVariable> =
        systemVariables.associateBy {
            it.name
        }
}

/**
 * Parsed, validated OEM extension module of vendor-scoped types.
 *
 * @property vendorId unique vendor identifier in `0x0001..0x7FFE`
 * @property namespace dot-separated package or namespace for generated code
 * @property prefix PascalCase prefix for generated module and base types
 * @property version positive extension module version number
 * @property structs topologically ordered local auxiliary structs by name
 * @property operations extension operations sorted by ascending local opcode
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class SchemaExtensionModule(
    public val vendorId: Int,
    public val namespace: String,
    public val prefix: String,
    public val version: Int = 1,
    public val structs: Map<String, SchemaStruct> = emptyMap(),
    public val operations: List<SchemaOperation>,
) {
    /**
     * Returns a copy of [baseSchema] scoped to this module's operations and merged structs.
     *
     * @param baseSchema core schema whose metadata and structs are preserved
     * @return an [OperationSchema] containing this module's operations and merged structs
     */
    public fun asScopedSchema(baseSchema: OperationSchema): OperationSchema =
        OperationSchema(
            schemaVersion = baseSchema.schemaVersion,
            targetApiLevel = baseSchema.targetApiLevel,
            types = baseSchema.types,
            categories = baseSchema.categories,
            operations = operations,
            structs = baseSchema.structs + structs,
            paintCommands = baseSchema.paintCommands,
            rpnOperators = baseSchema.rpnOperators,
            intRpnOperators = baseSchema.intRpnOperators,
            pathCommands = baseSchema.pathCommands,
            systemVariables = baseSchema.systemVariables,
            headerConstants = baseSchema.headerConstants,
            visibilityConstants = baseSchema.visibilityConstants,
            idEncoding = baseSchema.idEncoding,
            animationSpec = baseSchema.animationSpec,
            pathEffects = baseSchema.pathEffects,
            reservedOpcodes = baseSchema.reservedOpcodes,
            graphicsLayerConstants = baseSchema.graphicsLayerConstants,
            headerTagExpectedTypes = baseSchema.headerTagExpectedTypes,
            headerTagDomains = baseSchema.headerTagDomains,
        )

    public companion object {
        public const val MIN_VENDOR_ID: Int = 0x0001
        public const val MAX_VENDOR_ID: Int = 0x7FFE
    }
}

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class SchemaSystemVariable(
    public val id: Int,
    public val name: String,
    public val type: String,
    public val description: String = "",
    public val isTime: Boolean = false,
)

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class SchemaPaintCommand(
    public val id: Int,
    public val name: String,
    public val description: String = "",
    public val fields: List<SchemaField> = emptyList(),
    public val wireFormat: String? = null,
)

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class SchemaPathCommand(
    public val id: Int,
    public val name: String,
    public val description: String = "",
    public val fields: List<SchemaField> = emptyList(),
    public val leadingPaddingFloats: Int = 0,
)

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class SchemaReservedOpcode(
    public val id: Int,
    public val name: String,
    public val opCodeName: String,
    public val profiles: List<String> = emptyList(),
    public val description: String = "",
)

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class SchemaIdEncoding(
    public val nanPrefix: Int,
    public val payloadMask: Int,
    public val startId: Int,
    public val regionMask: Int,
    public val regionSubIdMask: Int,
    public val regionSystem: Int,
    public val regionVariable: Int,
    public val regionArray: Int,
    public val regionOperation: Int,
    public val longIdOffset: Long,
    public val ptrDereference: Int,
    public val valueMask: Int,
    public val macroLocalStartId: Int,
    public val macroLocalEndId: Int,
    public val nanExponent: Int = 0x7F800000,
    public val noId: Int = -1,
)

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class SchemaAnimationEasing(
    public val id: Int,
    public val name: String,
    public val aliases: List<String> = emptyList(),
    public val cubicControlPoints: FloatArray? = null,
)

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class SchemaAnimationSpec(
    public val easings: List<SchemaAnimationEasing>,
    public val flagsBits: List<SchemaBitField>,
)

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class SchemaPathEffectType(
    public val id: Int,
    public val name: String,
    public val constName: String,
    public val fields: List<SchemaField>,
)

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class SchemaPathEffects(
    public val maxDashIntervals: Int,
    public val maxNestingDepth: Int,
    public val types: List<SchemaPathEffectType>,
)

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class SchemaRpnOperatorTable(
    public val offset: Int,
    public val operators: List<SchemaRpnOperator>,
) {
    public val operatorsById: Map<Int, SchemaRpnOperator> = operators.associateBy { it.id }
    public val operatorsByName: Map<String, SchemaRpnOperator> = operators.associateBy { it.name }
}

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class SchemaRpnOperator(
    public val id: Int,
    public val name: String,
    public val symbol: String = "",
    public val arity: Int = 1,
    public val addedVersion: Int = 6,
    public val description: String = "",
)

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class SchemaStruct(
    public val name: String,
    public val description: String = "",
    public val fields: List<SchemaField> = emptyList(),
) {
    public val astProperties: List<AstProperty>
        get() = buildAstProperties(fields, null)

    public val computedBitProperties: List<Pair<String, SchemaBitField>>
        get() = buildComputedBitProperties(fields)
}

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class SchemaTypeDefinition(
    public val name: String,
    public val wire: String,
    public val base: String?,
    public val description: String,
)

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class SchemaCategory(
    public val name: String,
    public val description: String,
)

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class SchemaOperation(
    public val id: Int,
    public val name: String,
    public val category: String,
    public val description: String,
    public val addedVersion: Int,
    public val isContainer: Boolean,
    public val isContainerEnd: Boolean,
    public val closedBy: String?,
    public val fields: List<SchemaField>,
    public val extensions: SchemaExtension?,
    public val profiles: List<String> = listOf("baseline"),
    public val opCodeName: String? = null,
    public val restrictToLibraryGroup: Boolean = true,
    public val encoding: String? = null,
    public val sparseCountType: String? = null,
    public val sparseKeyType: String? = null,
    public val sparseParameters: List<SchemaSparseParam>? = null,
    public val allowedChildren: List<String>? = null,
    public val conditionalSkip: SchemaConditionalSkip? = null,
    public val javaClassName: String? = null,
    public val isDrawOperation: Boolean = false,
    public val isLazyDeclaration: Boolean = false,
    public val vendorId: Int = 0,
    public val localId: Int = id,
    public val extensionNamespace: String? = null,
) {
    public val isExtension: Boolean
        get() = vendorId != 0

    public val resolvedOpCodeName: String
        get() = opCodeName ?: ID_TO_OPCODE_NAME[id] ?: toScreamingSnakeCase(name)

    public val resolvedJavaClassName: String
        get() = javaClassName ?: name

    public val astProperties: List<AstProperty>
        get() = buildAstProperties(fields, sparseParameters)

    public val computedBitProperties: List<Pair<String, SchemaBitField>>
        get() = buildComputedBitProperties(fields)

    public companion object {
        public val ID_TO_OPCODE_NAME: Map<Int, String> by lazy {
            try {
                val clazz = Class.forName("androidx.compose.remote.core.Operations")
                clazz.fields
                    .filter {
                        it.type == Int::class.javaPrimitiveType && Modifier.isStatic(it.modifiers)
                    }
                    .associate { (it.getInt(null) as Int) to it.name }
            } catch (e: Throwable) {
                emptyMap()
            }
        }

        public fun toScreamingSnakeCase(name: String): String {
            val sb = StringBuilder()
            for (i in name.indices) {
                val c = name[i]
                if (c.isUpperCase() && i > 0 && !name[i - 1].isUpperCase()) {
                    sb.append('_')
                }
                sb.append(c.uppercaseChar())
            }
            return sb.toString()
        }
    }
}

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class SchemaField(
    public val name: String,
    public val type: String,
    public val description: String,
    public val enumValues: Map<String, Int>?,
    public val addedVersion: Int? = null,
    public val defaultValue: String? = null,
    public val bits: List<SchemaBitField>? = null,
    public val unpackBits: Boolean = true,
    public val lengthType: String? = null,
    public val countFrom: String? = null,
    public val derivedFrom: String? = null,
    public val presentIf: String? = null,
    public val omitIf: String? = null,
    public val role: String? = null,
    public val idKind: String? = null,
    public val encoding: String? = null,
    public val offset: String? = null,
    public val lookupBit: Int? = null,
    public val strictEnum: Boolean = false,
    public val minValue: Int? = null,
    public val minLength: Int? = null,
    public val maxLength: Int? = null,
    public val javaLimit: String? = null,
    public val payloadKind: String? = null,
    public val mustBeZeroBits: String? = null,
    public val conditionalTypes: List<SchemaConditionalType> = emptyList(),
    public val conditionalRoles: List<SchemaConditionalRole> = emptyList(),
    public val resolvedAfter: String? = null,
    public val isMutated: Boolean = false,
    public val validation: SchemaFieldValidation? = null,
) {
    init {
        require(validation?.bits == null || bits.orEmpty().none { it.validation != null }) {
            "Field '$name' must not specify both bits[].validation and validation.bits"
        }
    }

    public val effectiveLengthType: String
        get() = lengthType ?: "short"
}

/**
 * Allowed signed 32-bit integer or float-bit value domain declared in `operations.json` for header
 * tags, fields, and bit ranges.
 *
 * All [rangeStart], [rangeEnd], and [values] entries are signed 32-bit [Int] values; ranges are
 * ordered as signed 32-bit integers (`rangeStart <= rangeEnd`), so unsigned ranges such as
 * `"0..0xFFFFFFFF"` and 64-bit `LONG` header domains are not representable here.
 *
 * [rangeStart] and [rangeEnd] must either both be `null` or both be non-null with `rangeStart <=
 * rangeEnd`.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class SchemaValueDomain(
    public val rangeStart: Int? = null,
    public val rangeEnd: Int? = null,
    public val values: List<Int> = emptyList(),
    public val floatBits: String? = null,
    public val note: String? = null,
) {
    init {
        require((rangeStart == null) == (rangeEnd == null)) {
            "rangeStart ($rangeStart) and rangeEnd ($rangeEnd) must both be set or both be null"
        }
        if (rangeStart != null && rangeEnd != null) {
            require(rangeStart <= rangeEnd) {
                "Invalid inverted value domain range: $rangeStart..$rangeEnd"
            }
        }
    }
}

/**
 * Validator ID-use metadata describing how a field, bit range, or sparse parameter defines,
 * references, or mutates a RemoteCompose ID.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class SchemaIdUse(
    public val role: String? = null,
    public val kind: String? = null,
    public val absentValues: List<Int> = emptyList(),
    public val scope: String? = null,
    public val isDereferenced: Boolean = false,
    public val createsIfAbsent: Boolean = false,
    public val encoding: String? = null,
    public val onlyIf: String? = null,
    public val firstApiLevel: Int = 0,
    public val initialValueOpcode: Int? = null,
) {
    init {
        require(onlyIf == null || onlyIf.isNotBlank()) { "onlyIf must not be blank" }
        require(firstApiLevel >= 0) { "firstApiLevel must be non-negative: $firstApiLevel" }
        require(initialValueOpcode == null || initialValueOpcode in 0..255) {
            "initialValueOpcode must be in 0..255: $initialValueOpcode"
        }
    }
}

/**
 * Describes a validator bit range extracted from a packed integer field.
 *
 * Requires a non-blank [name], [lowBit] in `0..31`, [bitCount] in `1..32`, and `lowBit + bitCount
 * <= 32`.
 *
 * @property name non-blank identifier for the extracted bit range
 * @property lowBit zero-based index of the least significant bit in `0..31`
 * @property bitCount width of the bit range in bits, within `1..32`
 * @property isSigned whether the extracted bit range is sign-extended as a signed integer
 * @property idUse optional validator ID-use rule applied to the extracted bit value
 * @property domain optional allowed signed 32-bit value domain for the extracted bit value
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class SchemaValidatorBitRange(
    public val name: String,
    public val lowBit: Int,
    public val bitCount: Int,
    public val isSigned: Boolean = false,
    public val idUse: SchemaIdUse? = null,
    public val domain: SchemaValueDomain? = null,
) {
    init {
        require(name.isNotBlank()) { "Validator bit range name must not be blank" }
        require(lowBit in 0..31 && bitCount in 1..32 - lowBit) {
            "Invalid bit range '$name': lowBit=$lowBit, bitCount=$bitCount"
        }
    }
}

/**
 * Describes an expanded sub-field decoded from a composite wire field.
 *
 * Requires non-blank [name] and [type]; [idUse] and [idUses] are mutually exclusive.
 *
 * @property name non-blank identifier for the expanded sub-field
 * @property type non-blank declared schema wire type of the expanded sub-field
 * @property presentIf optional condition expression gating whether the sub-field is present
 * @property readerIdCall optional `ReaderIdCall` mode (`NONE`, `DECLARE_ID`, or `READ_ID`) used
 *   when decoding the sub-field
 * @property idUse optional single validator ID-use rule for the sub-field
 * @property idUses optional list of validator ID-use rules for the sub-field
 * @property domain optional allowed signed 32-bit value domain for the sub-field
 * @property limit optional named limit constant bounding the sub-field length or count
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class SchemaExpandedField(
    public val name: String,
    public val type: String,
    public val presentIf: String? = null,
    public val readerIdCall: String? = null,
    public val idUse: SchemaIdUse? = null,
    public val idUses: List<SchemaIdUse> = emptyList(),
    public val domain: SchemaValueDomain? = null,
    public val limit: String? = null,
) {
    init {
        require(name.isNotBlank()) { "Expanded field name must not be blank" }
        require(type.isNotBlank()) { "Expanded field type must not be blank" }
        require(idUse == null || idUses.isEmpty()) {
            "Expanded field '$name' must not specify both idUse and idUses"
        }
    }
}

/**
 * Overrides and refines wire-validation rules attached to a [SchemaField].
 *
 * When a property here overlaps a wire-codec attribute on [SchemaField], the
 * `SchemaFieldValidation` value takes precedence for validator code generation. [SchemaField.role]
 * and [SchemaField.idKind] use wire-codec vocabulary (`idDef`/`idRef`, camelCase kinds such as
 * `int`, `integerVariable`, `integerExpression`, `colorFilter`), whereas [SchemaIdUse] uses
 * validator vocabulary (`DEFINES`/`REFERENCES`/`MUTATES`/`NONE`, `SCREAMING_SNAKE_CASE` kinds);
 * translating and inheriting defaults between the two vocabularies belongs to downstream validator
 * codegen (`KotlinValidatorTablesGenerator`). [idUse] and [idUses] are mutually exclusive.
 *
 * @property wireType schema type overriding [SchemaField.type] for validator wire decoding
 * @property readerIdCall `ReaderIdCall` mode (`NONE`, `DECLARE_ID`, or `READ_ID`) used by the
 *   validator when decoding the field
 * @property limit named limit constant overriding [SchemaField.javaLimit] (use `"NONE"` to suppress
 *   an inherited limit)
 * @property nestedContent nested payload format overriding inference from [SchemaField.payloadKind]
 *   and [SchemaField.encoding] (use `"NONE"` to suppress inference)
 * @property domain allowed value domain checked as a semantic domain constraint on decoded values
 * @property requiredValues required value domain enforced as a wire-framing/header match constraint
 *   (distinct from [domain], which validates semantic field values)
 * @property reservedMask arbitrary 32-bit reserved bitmask taking precedence over the contiguous
 *   range in [SchemaField.mustBeZeroBits]
 * @property signedLength whether the length prefix is decoded as signed rather than unsigned
 * @property minimumCount minimum element count (`null` means unset; `0` explicitly sets zero)
 * @property minimumLength minimum byte or string length taking precedence over
 *   [SchemaField.minLength] (`null` falls back to [SchemaField.minLength]; `0` overrides it)
 * @property tooShortNote diagnostic note reported when a payload is shorter than [minimumLength]
 * @property idUse single validator ID-use override for [SchemaField.role] and [SchemaField.idKind]
 *   (use `role = "NONE"` to suppress inherited ID-use inference)
 * @property idUses multiple validator ID-use overrides when a field participates in several roles
 * @property bits validator bit ranges replacing [SchemaField.bits] (`null` falls back to
 *   [SchemaField.bits]; an empty list suppresses bit extraction; must not be combined with per-bit
 *   [SchemaBitField.validation])
 * @property expandedFields sub-fields replacing validator decoding of the parent field (`null`
 *   means no expansion)
 * @property paintOperationIdKind validator `IdKind` for a paint-operation ID field that may carry a
 *   pointer-dereference bit
 * @property paintOperationIdDereferenced whether the paint-operation ID is dereferenced during
 *   paint
 * @property paintOperationIdAlsoDereferencedBy optional condition expression under which the
 *   paint-operation ID is also dereferenced
 * @property paintOperationIdMutates whether the paint-operation ID mutates rather than merely
 *   references its target
 * @property paintOperationIdAbsent sentinel integer or bit-pattern value representing an absent
 *   paint-operation ID
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class SchemaFieldValidation(
    public val wireType: String? = null,
    public val readerIdCall: String? = null,
    public val limit: String? = null,
    public val nestedContent: String? = null,
    public val domain: SchemaValueDomain? = null,
    public val requiredValues: SchemaValueDomain? = null,
    public val reservedMask: Int? = null,
    public val signedLength: Boolean = false,
    public val minimumCount: Int? = null,
    public val minimumLength: Int? = null,
    public val tooShortNote: String? = null,
    public val idUse: SchemaIdUse? = null,
    public val idUses: List<SchemaIdUse> = emptyList(),
    public val bits: List<SchemaValidatorBitRange>? = null,
    public val expandedFields: List<SchemaExpandedField>? = null,
    public val paintOperationIdKind: String? = null,
    public val paintOperationIdDereferenced: Boolean = false,
    public val paintOperationIdAlsoDereferencedBy: String? = null,
    public val paintOperationIdMutates: Boolean = false,
    public val paintOperationIdAbsent: Int? = null,
) {
    init {
        require(minimumCount == null || minimumCount >= 0) {
            "minimumCount must be non-negative: $minimumCount"
        }
        require(minimumLength == null || minimumLength >= 0) {
            "minimumLength must be non-negative: $minimumLength"
        }
        require(idUse == null || idUses.isEmpty()) {
            "Field validation must not specify both idUse and idUses"
        }
    }
}

/**
 * Validator metadata attached to an individual [SchemaBitField] inside a packed field.
 *
 * Overrides [SchemaBitField.role] and [SchemaBitField.idKind] when [idUse] is set (use `role =
 * "NONE"` to suppress inherited ID-use inference), and excludes the bit range from validator checks
 * when [skip] is `true`. Mutually exclusive with [SchemaFieldValidation.bits] on the enclosing
 * [SchemaField].
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class SchemaBitFieldValidation(
    public val domain: SchemaValueDomain? = null,
    public val idUse: SchemaIdUse? = null,
    public val skip: Boolean = false,
)

/**
 * Validator metadata attached to a [SchemaSparseParam] in a sparse-encoded operation, overriding
 * [SchemaSparseParam.role] and [SchemaSparseParam.idKind] when [idUse] is set.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class SchemaSparseParamValidation(
    public val idUse: SchemaIdUse? = null,
    public val limit: String? = null,
    public val readerIdCall: String? = null,
)

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class SchemaSkipConditionBranch(
    public val whenValue: Int,
    public val name: String,
    public val target: String,
    public val op: String,
)

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class SchemaConditionalSkip(
    public val conditionField: String,
    public val conditionBits: String,
    public val conditionSigned: Boolean,
    public val valueField: String,
    public val lengthField: String,
    public val payloadField: String,
    public val unknownConditionSkips: Boolean,
    public val conditions: List<SchemaSkipConditionBranch>,
)

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class SchemaConditionalBitRange(public val bit: Int, public val range: String) {
    public val lowBit: Int
        get() = range.substringBefore("..").toInt()

    public val highBit: Int
        get() = range.substringAfter("..", range).toInt()

    public val bitWidth: Int
        get() = highBit - lowBit + 1

    public val bitMask: Long
        get() = if (bitWidth >= 32) 0xFFFFFFFFL else (1L shl bitWidth) - 1L
}

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class SchemaConditionalType(public val condition: String, public val type: String)

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class SchemaConditionalRole(
    public val condition: String,
    public val role: String,
    public val idKind: String? = null,
)

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class SchemaBitField(
    public val name: String,
    public val range: String,
    public val role: String? = null,
    public val idKind: String? = null,
    public val derivedFrom: String? = null,
    public val signed: Boolean = false,
    public val description: String = "",
    public val enumValues: Map<String, Int>? = null,
    public val strictEnum: Boolean = false,
    public val whenBitSet: SchemaConditionalBitRange? = null,
    public val validation: SchemaBitFieldValidation? = null,
) {
    public val lowBit: Int
        get() = range.substringBefore("..").toInt()

    public val highBit: Int
        get() = range.substringAfter("..", range).toInt()

    public val bitWidth: Int
        get() = highBit - lowBit + 1

    public val bitMask: Long
        get() = if (bitWidth >= 32) 0xFFFFFFFFL else (1L shl bitWidth) - 1L
}

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class SchemaSparseParam(
    public val id: Int,
    public val name: String,
    public val type: String,
    public val defaultValue: String? = null,
    public val description: String = "",
    public val lengthType: String? = null,
    public val role: String? = null,
    public val idKind: String? = null,
    public val ignored: Boolean = false,
    public val validation: SchemaSparseParamValidation? = null,
)

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class SchemaExtension(
    public val type: String,
    public val tagType: String,
    public val supportedTags: List<SchemaTag>,
)

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class SchemaTag(
    public val name: String,
    public val tag: Int,
    public val type: String,
    public val description: String,
)

/** Projected AST property exposed by generated operation/struct classes across languages. */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class AstProperty(
    public val name: String,
    public val type: String,
    public val description: String,
    public val isNullable: Boolean = false,
    public val defaultValue: String? = null,
    public val isSparse: Boolean = false,
    public val sparseId: Int? = null,
)

internal fun buildAstProperties(
    fields: List<SchemaField>,
    sparseParameters: List<SchemaSparseParam>?,
): List<AstProperty> {
    val result = mutableListOf<AstProperty>()
    for (f in fields) {
        if (f.derivedFrom != null) continue
        val bits = f.bits
        if (bits != null && f.unpackBits) {
            for (b in bits) {
                if (b.derivedFrom != null) continue
                result.add(
                    AstProperty(
                        name = b.name,
                        type = "int",
                        description = b.description.ifEmpty { f.description },
                        isNullable = false,
                        defaultValue = "0",
                    )
                )
            }
        } else {
            val isNullable = f.presentIf != null && !f.type.endsWith("[]") && f.defaultValue == null
            result.add(
                AstProperty(
                    name = f.name,
                    type = f.type,
                    description = f.description,
                    isNullable = isNullable,
                    defaultValue = f.defaultValue,
                )
            )
        }
    }
    if (sparseParameters != null) {
        for (sp in sparseParameters) {
            result.add(
                AstProperty(
                    name = sp.name,
                    type = sp.type,
                    description = sp.description,
                    isNullable = true,
                    defaultValue = sp.defaultValue,
                    isSparse = true,
                    sparseId = sp.id,
                )
            )
        }
    }
    return result
}

internal fun buildComputedBitProperties(
    fields: List<SchemaField>
): List<Pair<String, SchemaBitField>> {
    val result = mutableListOf<Pair<String, SchemaBitField>>()
    for (f in fields) {
        val bits = f.bits
        if (bits != null && !f.unpackBits) {
            for (b in bits) {
                if (b.derivedFrom == null && b.name != f.name) {
                    result.add(f.name to b)
                }
            }
        }
    }
    return result
}

/** Parsed declarative `derivedFrom` expression (`len(x)`, `present(x)`, `nonEmpty(x)`). */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public sealed class DerivedExpr(public val targetName: String) {
    public class LengthOf(targetName: String) : DerivedExpr(targetName)

    public class PresentOf(targetName: String) : DerivedExpr(targetName)

    public class NonEmptyOf(targetName: String) : DerivedExpr(targetName)

    public companion object {
        public fun parse(expr: String): DerivedExpr =
            when {
                expr.startsWith("len(") && expr.endsWith(")") ->
                    LengthOf(expr.substring(4, expr.length - 1))
                expr.startsWith("present(") && expr.endsWith(")") ->
                    PresentOf(expr.substring(8, expr.length - 1))
                expr.startsWith("nonEmpty(") && expr.endsWith(")") ->
                    NonEmptyOf(expr.substring(9, expr.length - 1))
                else -> throw IllegalArgumentException("Unsupported derivedFrom expression: $expr")
            }
    }
}
