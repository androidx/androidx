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
import java.io.InputStream
import java.io.Reader
import kotlin.reflect.KProperty1
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.elementNames
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Parser for the RemoteCompose operations JSON schema. */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public object JsonSchemaParser {

    public fun parse(reader: Reader): OperationSchema = parseString(reader.readText())

    public fun parse(inputStream: InputStream): OperationSchema =
        parseString(inputStream.bufferedReader().readText())

    public fun parseString(jsonText: String): OperationSchema =
        decodeStrict(SchemaDto.serializer(), readStrictJson(jsonText)).toOperationSchema()

    /**
     * Validates the structural integrity and semantic consistency of an operations schema JSON
     * string. Returns a list of validation error messages, or an empty list if validation passes.
     */
    internal fun validate(jsonText: String): List<String> {
        val root =
            try {
                readStrictJson(jsonText)
            } catch (e: SerializationException) {
                return listOf("Invalid JSON: ${e.message}")
            }
        if (root !is JsonObject) return listOf("Schema root must be a JSON object")
        val missing = REQUIRED_TOP_LEVEL_KEYS.filter { it !in root }
        if (missing.isNotEmpty()) return missing.map { "Missing required top-level property: $it" }
        return SchemaValidator(root).validate()
    }

    /**
     * Checks whether [jsonText] declares an OEM extension schema.
     *
     * @param jsonText raw JSON schema text
     * @return `true` if [jsonText] is a JSON object declaring `vendorId`
     */
    public fun isExtensionSchema(jsonText: String): Boolean =
        try {
            val root = Json.parseToJsonElement(jsonText)
            root is JsonObject && "vendorId" in root
        } catch (_: SerializationException) {
            false
        }

    /**
     * Validates an OEM extension schema against [baseSchema].
     *
     * @param jsonText raw extension schema JSON
     * @param baseSchema core schema checked for collisions and container ends
     * @return list of validation error messages, empty when valid
     */
    public fun validateExtension(jsonText: String, baseSchema: OperationSchema): List<String> =
        parseAndValidateExtension(jsonText, baseSchema).second

    /**
     * Parses and validates an OEM extension schema against [baseSchema].
     *
     * @param jsonText raw extension schema JSON
     * @param baseSchema core schema checked for collisions and container ends
     * @return parsed [SchemaExtensionModule]
     */
    public fun parseExtension(
        jsonText: String,
        baseSchema: OperationSchema,
    ): SchemaExtensionModule {
        val (module, errors) = parseAndValidateExtension(jsonText, baseSchema)
        require(errors.isEmpty() && module != null) {
            "Invalid extension schema:\n${errors.joinToString("\n")}"
        }
        return module
    }
}

/**
 * Checks one schema document. Each top-level section, and each entry of the sections that list
 * types, structs, operations or commands, is decoded on its own through [SchemaDto], the same way
 * [JsonSchemaParser.parseString] decodes the whole document. A malformed entry is therefore
 * reported once, with the decoder's own message, and does not hide problems in other entries. The
 * cross-reference and range checks then run on the decoded DTOs.
 */
private class SchemaValidator(private val root: JsonObject) {
    private val errors = mutableListOf<String>()
    private val declaredTypes = mutableSetOf<String>()
    private var declaredOperationIds = emptySet<Int>()
    private val operationIds = mutableSetOf<Int>()
    private val operationNames = mutableSetOf<String>()
    private val operationOpCodeNames = mutableSetOf<String>()

    /**
     * Upper-cased wire type of each tag the Header operation supports, or null for a tag whose type
     * is not a valid one. The map itself stays null while no Header declares any tags.
     */
    private var headerTagTypes: Map<String, String?>? = null

    @OptIn(ExperimentalSerializationApi::class)
    fun validate(): List<String> {
        for (key in root.keys - SchemaDto.serializer().descriptor.elementNames.toSet()) {
            errors.add("Schema has unknown key '$key'")
        }
        section(SchemaDto::schemaVersion)
        section(SchemaDto::targetApiLevel)
        declaredTypes += entries(SchemaDto::types) { "Type $it" }.keys
        items(SchemaDto::categories, CategoryDto.serializer(), "Category")
        val structs = entries(SchemaDto::structs) { "Struct $it" }
        val operations = items(SchemaDto::operations, OperationDto.serializer(), "Operation")
        declaredTypes += structs.keys
        // Collected before any field is checked, because an idUse.initialValueOpcode may name an
        // operation that is declared further down.
        declaredOperationIds = operations.mapNotNull { it?.id }.filter { it in 0..255 }.toSet()
        for ((name, struct) in structs) {
            if (struct != null) checkFields("Struct $name", struct.fields)
        }
        checkOperations(operations)
        checkCommands(SchemaDto::paintCommands, "PaintCommand", "paint command")
        for (property in listOf(SchemaDto::rpnOperators, SchemaDto::intRpnOperators)) {
            val table = section(property) ?: continue
            checkUniqueIds("${property.name} operator", table.operators, { it.id }, { it.name })
        }
        checkCommands(SchemaDto::pathCommands, "PathCommand", "path command")
        section(SchemaDto::systemVariables)?.let { variables ->
            checkUniqueIds("system variable", variables, { it.id }, { it.name })
            val names = mutableSetOf<String>()
            for (variable in variables) {
                ensure(names.add(variable.name)) {
                    "Duplicate system variable name: ${variable.name}"
                }
            }
        }
        section(SchemaDto::headerConstants)
        section(SchemaDto::visibilityConstants)
        section(SchemaDto::graphicsLayerConstants)
        section(SchemaDto::idEncoding)
        section(SchemaDto::animationSpec)?.let { spec ->
            checkUniqueIds("animationSpec easing", spec.easings, { it.id }, { it.name })
            for (bit in spec.flagsBits) {
                ensure(bitRangeOrNull(bit.range) != null) {
                    "Invalid animationSpec.flagsBits range '${bit.range}'"
                }
            }
        }
        section(SchemaDto::pathEffects)?.let { effects ->
            checkUniqueIds("pathEffects type", effects.types, { it.id }, { it.name })
            // Path effects such as Compose and Sum embed child path effects, so their fields may
            // use this self-referencing type in addition to the declared ones.
            val types = declaredTypes + "path_effect"
            for (type in effects.types) checkFields("PathEffect ${type.name}", type.fields, types)
        }
        checkReservedOpcodes()
        checkHeaderTagSections()
        return errors
    }

    fun validateExtension(base: OperationSchema): Pair<SchemaExtensionModule?, List<String>> {
        fun scanFields(owner: String, el: JsonElement?) {
            val fields = (el as? JsonObject)?.get("fields") as? JsonArray ?: return
            fields.forEachIndexed { i, item ->
                val obj = item as? JsonObject ?: return@forEachIndexed
                val fieldName =
                    (obj["name"] as? JsonPrimitive)
                        ?.takeIf { it.isString && it.content.isNotBlank() }
                        ?.content ?: "fields[$i]"
                for (k in obj.keys) {
                    if (k !in EXT_FIELD_KEYS) {
                        errors.add(
                            "$owner field '$fieldName': '$k' is not supported in v1 " +
                                "extension schemas"
                        )
                    }
                }
            }
        }
        (root["operations"] as? JsonArray)?.forEachIndexed { i, e ->
            val name =
                ((e as? JsonObject)?.get("name") as? JsonPrimitive)
                    ?.takeIf { it.isString && it.content.isNotBlank() }
                    ?.content
            scanFields(name?.let { "Operation $it" } ?: "operations[$i]", e)
        }
        (root["structs"] as? JsonObject)?.forEach { (k, v) -> scanFields("Struct $k", v) }
        val dto = decode(ExtensionSchemaDto.serializer(), root, "Ext") ?: return null to errors
        val vid =
            (dto.vendorId as? JsonPrimitive)?.let { p ->
                if (p.isString) VENDOR_HEX.matchEntire(p.content)?.groupValues?.get(1)?.toInt(16)
                else readInteger(p, 32, false)?.toInt()
            }
        val vidRange = SchemaExtensionModule.MIN_VENDOR_ID..SchemaExtensionModule.MAX_VENDOR_ID
        ensure(vid != null && vid in vidRange) { "vendorId must be int or 1..4-digit hex 1..7FFE" }
        val ns = dto.namespace
        ensure(EXT_NS.matches(ns) && !ns.startsWith("androidx.compose.remote")) {
            "Invalid or reserved namespace '$ns'"
        }
        ensure(PASCAL_CASE.matches(dto.prefix) && dto.prefix !in RESERVED_PREFIXES) {
            "Invalid or reserved prefix '${dto.prefix}'"
        }
        ensure(dto.version >= 1) { "version must be >= 1 (got ${dto.version})" }
        dto.minApiLevel?.let {
            ensure(it in 1..base.targetApiLevel) {
                "minApiLevel must be in 1..${base.targetApiLevel} (got $it)"
            }
        }
        ensure(dto.operations.isNotEmpty()) { "Extension schema must declare >= 1 operation" }
        val localStructs = dto.structs.keys
        val core = base.operationsByName.keys + base.structs.keys
        val gen = listOf("Operation", "OperationNode", "ExtensionModule").map { "${dto.prefix}$it" }
        val opBlocked = core + base.reservedOpcodes.map { it.name } + localStructs + gen
        val structBlocked =
            core +
                base.reservedOpcodes.map { it.name } +
                dto.operations.map { it.name } +
                base.operations.map { "${it.name}Node" } +
                dto.operations.map { "${it.name}Node" } +
                gen
        fun checkExtFields(owner: String, fields: List<FieldDto>) {
            val seenTypes = mutableMapOf<String, String>()
            for (f in fields) {
                val fo = "$owner field '${f.name}'"
                val valid = IDENTIFIER.matches(f.name)
                ensure(valid) { "$fo has invalid identifier name" }
                ensure(f.name !in EXT_RESERVED_FIELDS) { "$fo uses reserved extension field name" }
                ensure(!valid || f.name !in seenTypes) { "$owner has duplicate field '${f.name}'" }
                val baseType = f.type.removeSuffix("[]")
                val okType =
                    if (f.type.endsWith("[]")) f.type in EXT_ARRAYS || baseType in localStructs
                    else f.type in EXT_SCALARS || f.type in localStructs
                ensure(okType) { "$fo has unsupported type '${f.type}'" }
                checkOneOf(fo, "role", f.role, EXT_ROLES)
                ensure(f.role == null || f.type in EXT_ROLE_TYPES) {
                    "$fo role '${f.role}' is only supported on int, int_id, or int[] " +
                        "(got '${f.type}')"
                }
                if (f.countFrom != null) {
                    ensure(f.type.endsWith("[]") || f.type == "bytes") {
                        "$fo countFrom is only supported on array or bytes fields"
                    }
                    val targetType = seenTypes[f.countFrom]
                    ensure(targetType != null) {
                        "$fo countFrom '${f.countFrom}' must reference an earlier field"
                    }
                    if (targetType != null) {
                        ensure(targetType in EXT_COUNT_TYPES) {
                            "$fo countFrom '${f.countFrom}' must reference an int or int_id " +
                                "field (got '$targetType')"
                        }
                    }
                }
                if (valid) seenTypes.putIfAbsent(f.name, f.type)
            }
            checkFields(owner, fields, EXT_SCALARS + localStructs + fields.map { it.type })
        }
        for ((name, struct) in dto.structs) {
            ensure(PASCAL_CASE.matches(name)) { "Struct '$name' must be PascalCase" }
            ensure(name !in structBlocked) { "Struct '$name' collides with existing op or struct" }
            checkExtFields("Struct $name", struct.fields)
        }
        val state = mutableMapOf<String, Int>()
        val structOrder = mutableListOf<String>()
        fun visit(name: String) {
            state[name] = 1
            for (f in dto.structs.getValue(name).fields) {
                val t = f.type.removeSuffix("[]").takeIf { it in localStructs } ?: continue
                if (state[t] == 1) errors.add("Cyclic struct reference: '$name' -> '$t'")
                else if (state[t] == null) visit(t)
            }
            state[name] = 2
            structOrder.add(name)
        }
        localStructs.forEach { if (state[it] == null) visit(it) }
        val ends =
            (base.operations
                    .filter { it.isContainerEnd || it.name == "ContainerEnd" }
                    .map { it.name } +
                    dto.operations.filter { it.isContainerEnd && !it.isContainer }.map { it.name })
                .toSet()
        val seenOps = mutableSetOf<String>()
        var prevId = 0
        for (op in dto.operations) {
            val owner = "Operation ${op.name}"
            if (op.localId in 1..0xFFFF) {
                ensure(op.localId > prevId) { "$owner localId ${op.localId} must be > $prevId" }
                prevId = op.localId
            } else errors.add("$owner localId ${op.localId} must be in 1..0xFFFF")
            ensure(PASCAL_CASE.matches(op.name)) { "$owner name must be PascalCase" }
            ensure(seenOps.add(op.name)) { "Duplicate operation name '${op.name}'" }
            ensure(op.name !in opBlocked) { "$owner collides with a reserved or existing name" }
            ensure(!(op.isContainer && op.isContainerEnd)) {
                "$owner cannot be both isContainer and isContainerEnd"
            }
            ensure(!op.isContainer || op.closedBy != null) {
                "Container operation ${op.name} must specify closedBy"
            }
            op.closedBy?.let {
                ensure(op.isContainer && it in ends) { "$owner bad closedBy '$it'" }
            }
            checkExtFields(owner, op.fields)
        }
        if (errors.isNotEmpty() || vid == null) return null to errors
        val added = dto.minApiLevel ?: base.targetApiLevel
        val ops =
            dto.operations.map { op ->
                SchemaOperation(
                    id = (vid shl 16) or op.localId,
                    name = op.name,
                    category = op.category,
                    description = op.description,
                    addedVersion = added,
                    isContainer = op.isContainer,
                    isContainerEnd = op.isContainerEnd,
                    closedBy = op.closedBy,
                    fields = op.fields.map { it.toSchemaField() },
                    extensions = null,
                    profiles = listOf("oem"),
                    isDrawOperation = op.isDrawOperation,
                    vendorId = vid,
                    localId = op.localId,
                    extensionNamespace = ns,
                )
            }
        val structs = structOrder.associateWith { dto.structs.getValue(it).toSchemaStruct(it) }
        val mod = SchemaExtensionModule(vid, ns, dto.prefix, dto.version, structs, ops)
        return mod to emptyList()
    }

    /** Records [message] as a validation error unless [condition] holds. */
    private inline fun ensure(condition: Boolean, message: () -> String) {
        if (!condition) errors.add(message())
    }

    /** Decodes [element]; returns null, after recording the failure, if it is malformed. */
    private fun <T> decode(
        deserializer: DeserializationStrategy<T>,
        element: JsonElement,
        label: String,
    ): T? =
        try {
            decodeStrict(deserializer, element, pathRoot = root)
        } catch (e: SerializationException) {
            errors.add("$label: ${e.message?.lineSequence()?.first()}")
            null
        }

    /**
     * Decodes the top-level section behind [property] from a document that holds nothing but
     * [value] under that key, so the section goes through the very serializer the parser uses.
     */
    private fun <T> section(
        property: KProperty1<SchemaDto, T>,
        value: JsonElement? = root[property.name],
        label: String = property.name,
    ): T? {
        if (value == null) return null
        val document = JsonObject(mapOf(property.name to value))
        return decode(SchemaDto.serializer(), document, label)?.let(property)
    }

    /** Decodes every entry of an object section on its own; malformed entries map to null. */
    private fun <T> entries(
        property: KProperty1<SchemaDto, Map<String, T>>,
        label: (String) -> String,
    ): Map<String, T?> {
        val section = root[property.name] as? JsonObject ?: return section(property).orEmpty()
        return section.mapValues { (name, entry) ->
            section(property, JsonObject(mapOf(name to entry)), label(name))?.get(name)
        }
    }

    /** Decodes every item of an array section on its own; malformed items become null. */
    private fun <T> items(
        property: KProperty1<SchemaDto, List<T>>,
        serializer: KSerializer<T>,
        label: String,
    ): List<T?> {
        val section = root[property.name] as? JsonArray ?: return section(property).orEmpty()
        return section.mapIndexed { index, item ->
            val name =
                ((item as? JsonObject)?.get("name") as? JsonPrimitive)
                    ?.takeIf { it.isString && it.content.isNotBlank() }
                    ?.content
            decode(serializer, item, name?.let { "$label $it" } ?: "${property.name}[$index]")
        }
    }

    private fun <T> checkUniqueIds(
        what: String,
        items: Iterable<T>,
        id: (T) -> Int,
        name: (T) -> String,
    ) {
        val seen = mutableSetOf<Int>()
        for (item in items) {
            ensure(seen.add(id(item))) { "Duplicate $what ID: ${id(item)} (${name(item)})" }
        }
    }

    /** Checks that [value], if present, belongs to the closed vocabulary [allowed]. */
    private fun checkOneOf(owner: String, key: String, value: String?, allowed: Set<String>) {
        ensure(value == null || value in allowed) { "$owner has invalid $key '$value'" }
    }

    private fun checkCommands(
        property: KProperty1<SchemaDto, Map<String, CommandDto>>,
        label: String,
        kind: String,
    ) {
        val commands =
            entries(property) { "$label $it" }.mapNotNull { (name, dto) -> dto?.let { name to it } }
        checkUniqueIds(kind, commands, { it.second.id }, { it.first })
        for ((name, command) in commands) checkFields("$label $name", command.fields)
    }

    private fun checkOperations(operations: List<OperationDto?>) {
        var previousId = -1
        for ((index, op) in operations.withIndex()) {
            if (op == null) continue
            val id = op.id
            val name = op.name
            val owner = "Operation $name"
            val opCodeName = op.opCodeName ?: SchemaOperation.toScreamingSnakeCase(name)
            if (op.opCodeName?.isBlank() == true) {
                errors.add("$owner has blank opCodeName")
            } else {
                ensure(operationOpCodeNames.add(opCodeName)) {
                    "Duplicate operation opCodeName: $opCodeName ($name)"
                }
            }
            ensure(op.javaClassName?.isBlank() != true) { "$owner has blank javaClass" }
            ensure(id in 0..255) { "$owner has invalid ID $id (must be 0..255)" }
            ensure(id > previousId) {
                "Operations not sorted: $name ($id) <= previous ID $previousId at index $index"
            }
            previousId = id
            ensure(operationIds.add(id)) { "Duplicate operation ID: $id ($name)" }
            ensure(operationNames.add(name)) { "Duplicate operation name: $name" }
            checkOneOf(owner, "sparseCountType", op.sparseCountType, VALID_LENGTH_TYPES)
            checkOneOf(owner, "sparseKeyType", op.sparseKeyType, VALID_LENGTH_TYPES)
            ensure(!op.isContainer || op.closedBy != null) {
                "Container operation $name must specify closedBy"
            }
            checkFields(owner, op.fields)
            if (name == "Header") op.extensions?.supportedTags?.let(::checkHeaderTags)
            for (param in op.sparseParameters.orEmpty()) checkSparseParam(name, param)
            op.conditionalSkip?.let { checkConditionalSkip(owner, it, op.fields) }
            val isSparse = op.encoding == "sparse"
            ensure(op.sparseParameters == null || isSparse) {
                "$owner declares sparseParameters without encoding == 'sparse'"
            }
            if (isSparse || op.sparseParameters != null) {
                ensure(op.sparseCountType != null) {
                    "Sparse operation $name must specify sparseCountType"
                }
                ensure(op.sparseKeyType != null) {
                    "Sparse operation $name must specify sparseKeyType"
                }
            }
        }
        for (op in operations.filterNotNull()) {
            ensure(op.closedBy == null || op.closedBy in operationNames) {
                "Operation ${op.name} references non-existent closedBy '${op.closedBy}'"
            }
        }
    }

    private fun checkHeaderTags(tags: List<TagDto>) {
        val types = mutableMapOf<String, String?>()
        val namedTags = mutableListOf<TagDto>()
        for ((index, tag) in tags.withIndex()) {
            if (tag.name.isBlank()) {
                errors.add("Header.extensions.supportedTags[$index] must specify a non-blank name")
                continue
            }
            namedTags.add(tag)
            val type =
                tag.type.ifBlank { "int" }.uppercase().takeIf { it in VALID_HEADER_TAG_TYPES }
            ensure(type != null) {
                "Header supportedTag '${tag.name}' has invalid type '${tag.type}'"
            }
            if (tag.name in types) {
                errors.add("Duplicate Header.extensions.supportedTags name: '${tag.name}'")
            } else {
                types[tag.name] = type
            }
        }
        checkUniqueIds("Header.extensions.supportedTags", namedTags, { it.tag }, { it.name })
        headerTagTypes = types
    }

    /**
     * Returns the wire type the Header operation declares for tag [name]. Returns null when that
     * type is invalid, or when there are no Header tags to compare against. A tag that is missing
     * from the declared ones is reported against [owner].
     */
    private fun headerTagType(owner: String, name: String): String? {
        val types = headerTagTypes ?: return null
        ensure(name in types) { "$owner does not match any Header.extensions.supportedTags entry" }
        return types[name]
    }

    private fun checkHeaderTagSections() {
        section(SchemaDto::headerTagExpectedTypes)?.forEach { (tag, type) ->
            val owner = "headerTagExpectedTypes['$tag']"
            if (type !in VALID_HEADER_TAG_TYPES) {
                errors.add("$owner has invalid type '$type'")
            } else {
                val declared = headerTagType(owner, tag)
                ensure(declared == null || declared == type) {
                    "$owner ('$type') disagrees with " +
                        "Header.extensions.supportedTags type '$declared'"
                }
            }
        }
        val domains = entries(SchemaDto::headerTagDomains) { "headerTagDomains['$it']" }
        for ((tag, domain) in domains) {
            val owner = "headerTagDomains['$tag']"
            val declared = headerTagType(owner, tag)
            ensure(declared == null || declared == "INT") {
                "$owner targets non-INT header tag (type '$declared')"
            }
            checkDomain(owner, domain)
        }
    }

    private fun checkDomain(owner: String, domain: ValueDomainDto?) {
        if (domain == null) return
        val domainOwner = "$owner domain"
        checkOneOf(domainOwner, "floatBits", domain.floatBits, VALID_FLOAT_BITS)
        val hasRangeOrValues = domain.range != null || domain.values.isNotEmpty()
        ensure(domain.floatBits != null || hasRangeOrValues) {
            "$domainOwner must specify range, values, or floatBits"
        }
        ensure(domain.floatBits == null || !hasRangeOrValues) {
            "$domainOwner cannot combine floatBits with range or values"
        }
    }

    private fun checkSparseParam(opName: String, param: SparseParamDto) {
        val owner = "Operation $opName sparse parameter ${param.name}"
        ensure(isDeclared(param.type)) { "$owner has undeclared type '${param.type}'" }
        checkOneOf(owner, "lengthType", param.lengthType, VALID_LENGTH_TYPES)
        ensure(!param.type.endsWith("[]") || param.lengthType != null) {
            "Sparse operation $opName array parameter ${param.name} must specify lengthType"
        }
        val validation = param.validation ?: return
        val validationOwner = "$owner validation"
        checkNotBlank(validationOwner, "limit", validation.limit)
        validation.idUse?.let { checkIdUse(validationOwner, it) }
        checkOneOf(validationOwner, "readerIdCall", validation.readerIdCall, VALID_READER_ID_CALLS)
    }

    private fun checkConditionalSkip(
        owner: String,
        skip: ConditionalSkipDto,
        fields: List<FieldDto>,
    ) {
        val fieldNames = fields.map { it.name }
        val references =
            mapOf(
                "conditionField" to skip.conditionField,
                "valueField" to skip.valueField,
                "lengthField" to skip.lengthField,
                "payloadField" to skip.payloadField,
            )
        for ((key, field) in references) {
            ensure(field in fieldNames) {
                "$owner conditionalSkip.$key references missing field '$field'"
            }
        }
        for (branch in skip.conditions) {
            ensure(branch.target in VALID_SKIP_TARGETS) {
                "$owner conditionalSkip condition has invalid target '${branch.target}'"
            }
            ensure(branch.op in VALID_SKIP_OPS) {
                "$owner conditionalSkip condition has invalid op '${branch.op}'"
            }
        }
    }

    private fun checkReservedOpcodes() {
        val ids = mutableSetOf<Int>()
        val names = mutableSetOf<String>()
        val opCodeNames = mutableSetOf<String>()
        var previousId = -1
        val reserved =
            items(SchemaDto::reservedOpcodes, ReservedOpcodeDto.serializer(), "Reserved opcode")
        for ((index, opcode) in reserved.withIndex()) {
            if (opcode == null) continue
            val id = opcode.id
            val name = opcode.name
            val opCodeName = opcode.opCodeName
            val owner = "Reserved opcode $name"
            if (name.isBlank()) {
                errors.add("Reserved opcode ($id) at index $index must specify a non-blank name")
                continue
            }
            if (id !in 0..255) {
                errors.add("$owner has invalid ID $id (must be 0..255)")
            } else {
                ensure(id > previousId) {
                    "reservedOpcodes not sorted: $name ($id) <= " +
                        "previous ID $previousId at index $index"
                }
                previousId = id
            }
            ensure(ids.add(id)) { "Duplicate reserved opcode ID: $id ($name)" }
            ensure(id !in operationIds) { "$owner ($id) overlaps declared operation ID $id" }
            ensure(names.add(name) && name !in operationNames) {
                "Duplicate reserved opcode name: $name"
            }
            if (opCodeName.isBlank()) {
                errors.add("$owner ($id) must specify a non-blank opCodeName")
            } else {
                ensure(opCodeNames.add(opCodeName)) {
                    "Duplicate reserved opcode opCodeName: $opCodeName"
                }
                ensure(opCodeName !in operationOpCodeNames) {
                    "$owner opCodeName '$opCodeName' collides with declared operation"
                }
            }
            for (profile in opcode.profiles) {
                ensure(profile in VALID_PROFILES) { "$owner ($id) has unknown profile '$profile'" }
            }
        }
    }

    private fun isDeclared(type: String, types: Set<String> = declaredTypes): Boolean =
        type in types || type.removeSuffix("[]") in types || type == "int[]" || type == "bytes"

    private fun checkFields(
        owner: String,
        fields: List<FieldDto>,
        types: Set<String> = declaredTypes,
    ) {
        val indexByName = fields.withIndex().associate { (index, field) -> field.name to index }
        for ((index, field) in fields.withIndex()) {
            checkField("$owner field ${field.name}", field, index, indexByName, types)
        }
    }

    private fun checkField(
        owner: String,
        field: FieldDto,
        index: Int,
        indexByName: Map<String, Int>,
        types: Set<String>,
    ) {
        val minLength = field.minLength
        val maxLength = field.maxLength
        ensure(isDeclared(field.type, types)) { "$owner has undeclared type '${field.type}'" }
        checkOneOf(owner, "lengthType", field.lengthType, VALID_LENGTH_TYPES)
        ensure(!field.strictEnum || !field.enumValues.isNullOrEmpty()) {
            "$owner sets strictEnum without a non-empty enum"
        }
        ensure(maxLength == null || maxLength >= 0) { "$owner has negative maxLength" }
        ensure(minLength == null || minLength >= 0) { "$owner has negative minLength" }
        ensure(minLength == null || maxLength == null || minLength <= maxLength) {
            "$owner has minLength > maxLength"
        }
        val bits = field.bits.orEmpty()
        field.mustBeZeroBits?.let { zeroBits ->
            val zeroRange = bitRangeOrNull(zeroBits)?.takeIf { ".." in zeroBits }
            ensure(zeroRange != null) { "$owner has invalid mustBeZeroBits '$zeroBits'" }
            for (bit in bits) {
                val range = bitRangeOrNull(bit.range) ?: continue
                val overlaps =
                    zeroRange != null &&
                        range.first <= zeroRange.last &&
                        zeroRange.first <= range.last
                ensure(!overlaps) {
                    "$owner mustBeZeroBits '$zeroBits' overlaps bit '${bit.name}' ('${bit.range}')"
                }
            }
        }
        field.payloadKind?.let { payloadKind ->
            ensure(payloadKind == "operations") { "$owner has invalid payloadKind '$payloadKind'" }
            ensure(field.type == "bytes") {
                "$owner sets payloadKind on non-bytes type '${field.type}'"
            }
        }
        field.resolvedAfter?.let { target ->
            val targetIndex = indexByName[target]
            if (target.isBlank()) {
                errors.add("$owner has blank resolvedAfter")
            } else if (targetIndex == null) {
                errors.add("$owner resolvedAfter references missing field '$target'")
            } else {
                ensure(targetIndex > index) {
                    "$owner resolvedAfter '$target' must reference a later field"
                }
            }
        }
        ensure(field.conditionalTypes?.isEmpty() != true) { "$owner has empty conditionalTypes" }
        for ((i, conditional) in field.conditionalTypes.orEmpty().withIndex()) {
            val item = "$owner conditionalTypes[$i]"
            ensure(conditional.condition.isNotBlank()) { "$item has blank when" }
            ensure(isDeclared(conditional.type, types)) {
                "$item has undeclared type '${conditional.type}'"
            }
        }
        for (bit in bits) {
            val bitOwner = "$owner bit ${bit.name}"
            ensure(bitRangeOrNull(bit.range) != null) {
                "$bitOwner has invalid bit range '${bit.range}'"
            }
            ensure(!bit.strictEnum || !bit.enumValues.isNullOrEmpty()) {
                "$bitOwner sets strictEnum without a non-empty enum"
            }
            val whenBitSet = bit.whenBitSet ?: continue
            ensure(whenBitSet.bit in 0..31) {
                "$bitOwner has invalid whenBitSet.bit ${whenBitSet.bit} (must be 0..31)"
            }
            ensure(bitRangeOrNull(whenBitSet.range) != null) {
                "$bitOwner has invalid whenBitSet.range '${whenBitSet.range}'"
            }
        }
        for (bit in bits) {
            val validation = bit.validation ?: continue
            checkDomain("$owner bit ${bit.name} validation", validation.domain)
            validation.idUse?.let { checkIdUse("$owner bit ${bit.name} validation", it) }
        }
        ensure(field.validation?.bits == null || bits.none { it.validation != null }) {
            "$owner must not specify both bits[].validation and validation.bits"
        }
        field.validation?.let { checkFieldValidation("$owner validation", it, types) }
    }

    private fun checkNotBlank(owner: String, key: String, value: String?) {
        ensure(value?.isBlank() != true) { "$owner.$key must not be blank" }
    }

    private fun checkNonNegative(owner: String, key: String, value: Int?) {
        ensure(value == null || value >= 0) { "$owner.$key must be a non-negative integer" }
    }

    private fun checkFieldValidation(
        owner: String,
        validation: FieldValidationDto,
        types: Set<String>,
    ) {
        checkNotBlank(owner, "limit", validation.limit)
        checkNotBlank(owner, "tooShortNote", validation.tooShortNote)
        validation.wireType?.let {
            ensure(isDeclared(it, types)) { "$owner has undeclared wireType '$it'" }
        }
        checkOneOf(owner, "readerIdCall", validation.readerIdCall, VALID_READER_ID_CALLS)
        checkOneOf(owner, "nestedContent", validation.nestedContent, VALID_NESTED_CONTENTS)
        checkNonNegative(owner, "minimumCount", validation.minimumCount)
        checkNonNegative(owner, "minimumLength", validation.minimumLength)
        checkDomain("$owner.domain", validation.domain)
        checkDomain("$owner.requiredValues", validation.requiredValues)
        checkIdUses(owner, validation.idUse, validation.idUses)
        checkPaintOperationId(owner, validation)
        validation.bits?.forEachIndexed { index, bit ->
            val bitOwner = "$owner.bits[$index]"
            ensure(bit.name.isNotBlank()) { "$bitOwner must specify a non-blank name" }
            ensure(bit.lowBit in 0..31 && bit.bitCount in 1..32 - bit.lowBit) {
                "$bitOwner has invalid lowBit=${bit.lowBit} bitCount=${bit.bitCount}"
            }
            bit.idUse?.let { checkIdUse(bitOwner, it, requireRole = true) }
            checkDomain(bitOwner, bit.domain)
        }
        validation.expandedFields?.forEachIndexed { index, expanded ->
            val expandedOwner = "$owner.expandedFields[$index]"
            ensure(expanded.name.isNotBlank()) { "$expandedOwner must specify a non-blank name" }
            ensure(expanded.type.isNotBlank() && isDeclared(expanded.type, types)) {
                "$expandedOwner has undeclared type '${expanded.type}'"
            }
            checkNotBlank(expandedOwner, "presentIf", expanded.presentIf)
            checkNotBlank(expandedOwner, "limit", expanded.limit)
            checkOneOf(expandedOwner, "readerIdCall", expanded.readerIdCall, VALID_READER_ID_CALLS)
            checkIdUses(expandedOwner, expanded.idUse, expanded.idUses, requireRole = true)
            checkDomain(expandedOwner, expanded.domain)
        }
    }

    /** The paintOperationId* modifiers only mean something next to a paintOperationIdKind. */
    private fun checkPaintOperationId(owner: String, validation: FieldValidationDto) {
        val alsoDereferencedBy = validation.paintOperationIdAlsoDereferencedBy
        checkNotBlank(owner, "paintOperationIdAlsoDereferencedBy", alsoDereferencedBy)
        checkOneOf(owner, "paintOperationIdKind", validation.paintOperationIdKind, VALID_ID_KINDS)
        if (validation.paintOperationIdKind != null) return
        val modifiers =
            mapOf(
                "paintOperationIdDereferenced" to validation.paintOperationIdDereferenced,
                "paintOperationIdAlsoDereferencedBy" to alsoDereferencedBy,
                "paintOperationIdMutates" to validation.paintOperationIdMutates,
                "paintOperationIdAbsent" to validation.paintOperationIdAbsent,
            )
        for ((key, value) in modifiers) {
            ensure(value == null) { "$owner.$key requires paintOperationIdKind" }
        }
    }

    private fun checkIdUses(
        owner: String,
        idUse: IdUseDto?,
        idUses: List<IdUseDto>?,
        requireRole: Boolean = false,
    ) {
        ensure(idUse == null || idUses == null) { "$owner must not specify both idUse and idUses" }
        ensure(idUses?.isEmpty() != true) { "$owner.idUses must not be empty" }
        idUse?.let { checkIdUse(owner, it, requireRole) }
        idUses?.forEachIndexed { index, item ->
            checkIdUse("$owner.idUses[$index]", item, requireRole)
        }
    }

    /**
     * Checks one ID-use declaration. A field can take a missing role from its wire-codec role, but
     * bit ranges and expanded fields have nothing to inherit from, hence [requireRole].
     */
    private fun checkIdUse(owner: String, idUse: IdUseDto, requireRole: Boolean = false) {
        ensure(!requireRole || idUse.role != null) { "$owner idUse must specify role" }
        checkOneOf("$owner idUse", "role", idUse.role, VALID_ID_ROLES)
        checkOneOf("$owner idUse", "kind", idUse.kind, VALID_ID_USE_KINDS)
        checkOneOf("$owner idUse", "scope", idUse.scope, VALID_ID_SCOPES)
        checkOneOf("$owner idUse", "encoding", idUse.encoding, VALID_ID_ENCODINGS)
        checkNotBlank("$owner idUse", "onlyIf", idUse.onlyIf)
        checkNonNegative("$owner idUse", "firstApiLevel", idUse.firstApiLevel)
        val opcode = idUse.initialValueOpcode ?: return
        if (opcode !in 0..255) {
            errors.add(
                "$owner idUse.initialValueOpcode $opcode is out of valid opcode range 0..255"
            )
        } else {
            ensure(declaredOperationIds.isEmpty() || opcode in declaredOperationIds) {
                "$owner idUse.initialValueOpcode $opcode does not match any declared operation ID"
            }
        }
    }
}

internal val VALID_HEADER_TAG_TYPES: Set<String> = setOf("INT", "FLOAT", "LONG", "STRING")
internal val VALID_FLOAT_BITS: Set<String> = setOf("NUMBERS", "VARIABLES")
internal val VALID_ID_ROLES: Set<String> = setOf("DEFINES", "REFERENCES", "MUTATES", "NONE")
internal val VALID_ID_KINDS: Set<String> =
    setOf(
        "FLOAT",
        "INTEGER",
        "LONG",
        "BOOLEAN",
        "COLOR",
        "TEXT",
        "BITMAP",
        "PATH",
        "SHADER",
        "FONT",
        "BITMAP_FONT",
        "DATA_MAP",
        "ID_LIST",
        "FLOAT_LIST",
        "MATRIX",
        "FUNCTION",
        "PARTICLES",
        "PATTERN",
        "COMPONENT",
        "MESH",
        "SOUND",
        "TEXT_STYLE",
        "REFERENCED_OPERATIONS",
        "LIST",
    )
internal val VALID_ID_USE_KINDS: Set<String> = VALID_ID_KINDS + "ANY"
internal val VALID_ID_SCOPES: Set<String> = setOf("STREAM", "CONTAINER", "PATTERN")
internal val VALID_ID_ENCODINGS: Set<String> = setOf("INT", "NAN_FLOAT")
internal val VALID_READER_ID_CALLS: Set<String> = setOf("NONE", "DECLARE_ID", "READ_ID")
internal val VALID_NESTED_CONTENTS: Set<String> =
    setOf(
        "NONE",
        "PAINT_BUNDLE",
        "PATH",
        "FLOAT_EXPRESSION",
        "MATRIX_EXPRESSION",
        "INTEGER_EXPRESSION",
        "ANIMATION_SPEC",
        "PATTERN_BODY",
        "SKIPPED_OPERATIONS",
    )

/** The DTO behind the object that schema.json describes at each path; a test compares keys. */
internal val SCHEMA_JSON_DTOS: Map<String, SerialDescriptor> =
    mapOf(
        "" to SchemaDto.serializer().descriptor,
        "properties/operations/items" to OperationDto.serializer().descriptor,
        "definitions/field" to FieldDto.serializer().descriptor,
        "definitions/valueDomain" to ValueDomainDto.serializer().descriptor,
        "definitions/idUse" to IdUseDto.serializer().descriptor,
        "definitions/fieldValidation" to FieldValidationDto.serializer().descriptor,
        "definitions/validatorBitRange" to ValidatorBitRangeDto.serializer().descriptor,
        "definitions/expandedField" to ExpandedFieldDto.serializer().descriptor,
        "definitions/bitFieldValidation" to BitFieldValidationDto.serializer().descriptor,
        "definitions/sparseParamValidation" to SparseParamValidationDto.serializer().descriptor,
    )

private val REQUIRED_TOP_LEVEL_KEYS =
    listOf("schemaVersion", "targetApiLevel", "types", "categories", "operations")
private val VALID_LENGTH_TYPES = setOf("ubyte", "byte", "ushort", "short", "int")
private val VALID_PROFILES =
    setOf("baseline", "androidx", "widgets", "oem", "experimental", "deprecated", "reserved")
private val VALID_SKIP_TARGETS = setOf("apiLevel", "profiles")
private val VALID_SKIP_OPS = setOf("<", ">", "==", "!=", "mask_any", "mask_none")

private val JSON_INTEGER = Regex("-?(0|[1-9][0-9]*)")
private val JSON_NUMBER = Regex("-?(0|[1-9][0-9]*)(\\.[0-9]+)?([eE][+-]?[0-9]+)?")
private val HEX_INTEGER = Regex("([-~]?)0[xX]([0-9a-fA-F]+)")
private val BIT_RANGE = Regex("([0-9]{1,2})(?:\\.\\.([0-9]{1,2}))?")
private const val CANONICAL_NAN_BITS = 0x7FC00000

/** Parses "low..high" or a single bit index; returns null unless it lies within bits 0..31. */
private fun bitRangeOrNull(range: String): IntRange? {
    val (low, high) = BIT_RANGE.matchEntire(range)?.destructured ?: return null
    val bits = low.toInt()..high.ifEmpty { low }.toInt()
    return bits.takeIf { !it.isEmpty() && it.last <= 31 }
}

/**
 * Parses [text] into a JSON tree, rejecting input that kotlinx-serialization would quietly accept:
 * a repeated object key (the last value would win), an explicit null (it would read as an absent
 * property) and an unquoted token that is neither a JSON number nor a boolean.
 */
private fun readStrictJson(text: String): JsonElement {
    val root = Json.parseToJsonElement(text)
    findDuplicateKey(text)?.let { throw SerializationException("Duplicate key \"$it\"") }
    requireStrictValues(root, "$")
    return root
}

/**
 * Returns the first key that occurs twice in one object of [json], or null if there is none. [json]
 * must be well formed. Keys are compared after unescaping, as JSON parsers do.
 */
private fun findDuplicateKey(json: String): String? {
    // One key set per open object or array; the sets of arrays simply stay empty.
    val openScopes = ArrayDeque<MutableSet<String>>()
    var pos = 0
    while (pos < json.length) {
        when (json[pos]) {
            '{',
            '[' -> openScopes.addLast(mutableSetOf())
            '}',
            ']' -> openScopes.removeLast()
            '"' -> {
                val start = pos++
                while (json[pos] != '"') pos += if (json[pos] == '\\') 2 else 1
                var next = pos + 1
                while (next < json.length && json[next].isWhitespace()) next++
                // A string followed by a colon is an object key; any other string is a value.
                if (json.getOrNull(next) == ':') {
                    val key =
                        Json.decodeFromString(String.serializer(), json.substring(start, pos + 1))
                    if (!openScopes.last().add(key)) return key
                }
            }
        }
        pos++
    }
    return null
}

private fun requireStrictValues(element: JsonElement, path: String) {
    when (element) {
        is JsonObject ->
            element.forEach { (key, value) -> requireStrictValues(value, "$path.$key") }
        is JsonArray -> element.forEachIndexed { i, item -> requireStrictValues(item, "$path[$i]") }
        is JsonNull -> throw SerializationException("Unexpected null at $path")
        is JsonPrimitive -> {
            val token = element.content
            val isLiteral = token.toBooleanStrictOrNull() != null || JSON_NUMBER.matches(token)
            if (!element.isString && !isLiteral) {
                throw SerializationException("Unexpected token '$token' at $path")
            }
        }
    }
}

/**
 * Decodes [element] with [deserializer]. When a [TokenSerializer] rejects a value, the error is
 * extended with the JSON path of that value inside [pathRoot].
 */
private fun <T> decodeStrict(
    deserializer: DeserializationStrategy<T>,
    element: JsonElement,
    pathRoot: JsonElement = element,
): T =
    try {
        Json.decodeFromJsonElement(deserializer, element)
    } catch (e: RejectedTokenException) {
        val location = pathOf(pathRoot, e.token)?.let { " at $it" }.orEmpty()
        throw SerializationException("${e.message}$location", e)
    }

/**
 * Returns the JSON path from [root] to the element instance [target], if [root] contains it.
 *
 * Reference equality (`===`) uniquely identifies the token because `kotlinx-serialization-json`
 * allocates a fresh `JsonLiteral` per parsed token and [readStrictJson] rejects `JsonNull` (the
 * only singleton `JsonPrimitive`).
 */
private fun pathOf(root: JsonElement, target: JsonElement, path: String = "$"): String? =
    when {
        root === target -> path
        root is JsonObject ->
            root.firstNotNullOfOrNull { (key, child) -> pathOf(child, target, "$path.$key") }
        root is JsonArray ->
            root.withIndex().firstNotNullOfOrNull { (i, child) ->
                pathOf(child, target, "$path[$i]")
            }
        else -> null
    }

/**
 * Parses one integer token of [bits] width: a JSON decimal integer, or a hex literal written as
 * `0x..`, `-0x..` or `~0x..` (bitwise complement). Unsigned hex is read as a two's-complement bit
 * pattern, so `0xFFFFFFFF` is -1 for 32 bits. Returns null if the token is malformed or does not
 * fit.
 */
private fun parseInteger(token: String, bits: Int): Long? {
    val min = -1L shl (bits - 1)
    if (JSON_INTEGER.matches(token)) return token.toLongOrNull()?.takeIf { it in min..min.inv() }
    val (prefix, digits) = HEX_INTEGER.matchEntire(token)?.destructured ?: return null
    if (digits.length > bits / 4) return null
    val magnitude = digits.toULong(16)
    val pattern = magnitude.toLong() shl (64 - bits) shr (64 - bits)
    return when (prefix) {
        "-" -> (-magnitude.toLong()).takeIf { magnitude <= 1UL shl (bits - 1) }
        "~" -> pattern.inv()
        else -> pattern
    }
}

/**
 * Reads a [bits]-wide integer from a JSON value. Unquoted values must be decimal JSON integers;
 * quoted values are accepted only when [allowHex] is set and then must be hex literals.
 */
private fun readInteger(value: JsonPrimitive, bits: Int, allowHex: Boolean): Long? {
    val isDecimal = JSON_INTEGER.matches(value.content)
    val isAccepted = if (value.isString) allowHex && !isDecimal else isDecimal
    return if (isAccepted) parseInteger(value.content, bits) else null
}

/** Parses "start..end" where both bounds are integer tokens and start does not exceed end. */
private fun domainRangeOrNull(range: String): IntRange? {
    val bounds = range.split("..").map { parseInteger(it, 32)?.toInt() }
    val (start, end) = bounds.takeIf { it.size == 2 } ?: return null
    return if (start != null && end != null && start <= end) start..end else null
}

private typealias StrictInt = @Serializable(with = StrictIntSerializer::class) Int

private typealias StrictBoolean = @Serializable(with = StrictBooleanSerializer::class) Boolean

private typealias StrictFloat = @Serializable(with = StrictFloatSerializer::class) Float

private typealias IntOrHex = @Serializable(with = IntOrHexSerializer::class) Int

private typealias LongOrHex = @Serializable(with = LongOrHexSerializer::class) Long

private typealias IntOrHexOrNan = @Serializable(with = IntOrHexOrNanSerializer::class) Int

private typealias DomainRange = @Serializable(with = DomainRangeSerializer::class) IntRange

private typealias PrimitiveAsString =
    @Serializable(with = PrimitiveAsStringSerializer::class) String

private typealias StringOrIntAsString =
    @Serializable(with = StringOrIntAsStringSerializer::class) String

/** Raised by [TokenSerializer]; keeps the rejected value so that its path can be reported. */
private class RejectedTokenException(val token: JsonElement, message: String) :
    SerializationException(message)

/**
 * Decodes a single JSON primitive without the coercions kotlinx-serialization applies by default,
 * such as reading `"42"` as a number. [read] returns null for a value it does not accept.
 */
private abstract class TokenSerializer<T : Any>(
    private val expected: String,
    private val read: (JsonPrimitive) -> T?,
) : KSerializer<T> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor(javaClass.simpleName, PrimitiveKind.STRING)

    override fun deserialize(decoder: Decoder): T {
        val element = (decoder as JsonDecoder).decodeJsonElement()
        val primitive = (element as? JsonPrimitive)?.takeUnless { it is JsonNull }
        return primitive?.let(read)
            ?: throw RejectedTokenException(element, "Expected $expected, got $element")
    }

    override fun serialize(encoder: Encoder, value: T): Nothing =
        throw UnsupportedOperationException("$descriptor is read-only")
}

private object StrictIntSerializer :
    TokenSerializer<Int>("32-bit integer", { readInteger(it, 32, false)?.toInt() })

private object IntOrHexSerializer :
    TokenSerializer<Int>("32-bit integer or hex string", { readInteger(it, 32, true)?.toInt() })

private object LongOrHexSerializer :
    TokenSerializer<Long>("64-bit integer or hex string", { readInteger(it, 64, true) })

private object StrictBooleanSerializer :
    TokenSerializer<Boolean>(
        "boolean",
        { if (it.isString) null else it.content.toBooleanStrictOrNull() },
    )

private object StrictFloatSerializer :
    TokenSerializer<Float>(
        "finite number",
        { value ->
            val isNumber = !value.isString && JSON_NUMBER.matches(value.content)
            if (isNumber) value.content.toFloat().takeIf { it.isFinite() } else null
        },
    )

private object IntOrHexOrNanSerializer :
    TokenSerializer<Int>(
        "32-bit integer, hex string or \"canonicalNan\"",
        { value ->
            val isNan = value.isString && value.content == "canonicalNan"
            if (isNan) CANONICAL_NAN_BITS else readInteger(value, 32, true)?.toInt()
        },
    )

private object DomainRangeSerializer :
    TokenSerializer<IntRange>(
        "\"start..end\" range of 32-bit integers",
        { if (it.isString) domainRangeOrNull(it.content) else null },
    )

private object PrimitiveAsStringSerializer :
    TokenSerializer<String>("string, number or boolean", { it.content })

private object StringOrIntAsStringSerializer :
    TokenSerializer<String>(
        "string or integer",
        { value -> value.content.takeIf { value.isString || JSON_INTEGER.matches(it) } },
    )

/** The parts that paint commands and path commands have in common. */
private interface CommandDto {
    val id: Int
    val fields: List<FieldDto>
}

@Serializable
private data class SchemaDto(
    val schemaVersion: String = "1.0.0",
    val targetApiLevel: StrictInt = 8,
    val types: Map<String, TypeDefDto> = emptyMap(),
    val categories: List<CategoryDto> = emptyList(),
    val structs: Map<String, StructDto> = emptyMap(),
    val paintCommands: Map<String, PaintCommandDto> = emptyMap(),
    val rpnOperators: RpnTableDto? = null,
    val intRpnOperators: RpnTableDto? = null,
    val pathCommands: Map<String, PathCommandDto> = emptyMap(),
    val systemVariables: List<SystemVarDto> = emptyList(),
    val headerConstants: Map<String, Map<String, IntOrHex>> = emptyMap(),
    val headerTagExpectedTypes: Map<String, String> = emptyMap(),
    val headerTagDomains: Map<String, ValueDomainDto> = emptyMap(),
    val visibilityConstants: Map<String, IntOrHex> = emptyMap(),
    val graphicsLayerConstants: Map<String, Map<String, StrictInt>> = emptyMap(),
    val idEncoding: IdEncodingDto? = null,
    val animationSpec: AnimationSpecDto? = null,
    val pathEffects: PathEffectsDto? = null,
    val operations: List<OperationDto> = emptyList(),
    val reservedOpcodes: List<ReservedOpcodeDto> = emptyList(),
) {
    fun toOperationSchema(): OperationSchema =
        OperationSchema(
            schemaVersion = schemaVersion,
            targetApiLevel = targetApiLevel,
            types = types.mapValues { (name, dto) -> dto.toSchemaTypeDefinition(name) },
            categories = categories.map { it.toSchemaCategory() },
            operations = operations.map { it.toSchemaOperation() },
            structs = structs.mapValues { (name, dto) -> dto.toSchemaStruct(name) },
            paintCommands =
                paintCommands.entries.associate { (name, dto) ->
                    dto.id to dto.toSchemaPaintCommand(name)
                },
            rpnOperators = rpnOperators?.toSchemaRpnOperatorTable(),
            intRpnOperators = intRpnOperators?.toSchemaRpnOperatorTable(),
            pathCommands =
                pathCommands.entries.associate { (name, dto) ->
                    dto.id to dto.toSchemaPathCommand(name)
                },
            systemVariables = systemVariables.map { it.toSchemaSystemVariable() },
            headerConstants = headerConstants,
            visibilityConstants = visibilityConstants,
            idEncoding = idEncoding?.toSchemaIdEncoding(),
            animationSpec = animationSpec?.toSchemaAnimationSpec(),
            pathEffects = pathEffects?.toSchemaPathEffects(),
            reservedOpcodes = reservedOpcodes.map { it.toSchemaReservedOpcode() },
            graphicsLayerConstants = graphicsLayerConstants,
            headerTagExpectedTypes = headerTagExpectedTypes,
            headerTagDomains = headerTagDomains.mapValues { it.value.toSchemaValueDomain() },
        )
}

@Serializable
private data class TypeDefDto(
    val wire: String = "",
    val base: String? = null,
    val description: String = "",
) {
    fun toSchemaTypeDefinition(name: String): SchemaTypeDefinition =
        SchemaTypeDefinition(name = name, wire = wire, base = base, description = description)
}

@Serializable
private data class CategoryDto(val name: String = "", val description: String = "") {
    fun toSchemaCategory(): SchemaCategory = SchemaCategory(name = name, description = description)
}

@Serializable
private data class StructDto(
    val description: String = "",
    val fields: List<FieldDto> = emptyList(),
) {
    fun toSchemaStruct(name: String): SchemaStruct =
        SchemaStruct(
            name = name,
            description = description,
            fields = fields.map { it.toSchemaField() },
        )
}

@Serializable
private data class PaintCommandDto(
    override val id: StrictInt,
    val description: String = "",
    override val fields: List<FieldDto> = emptyList(),
    val wireFormat: String? = null,
) : CommandDto {
    fun toSchemaPaintCommand(name: String): SchemaPaintCommand =
        SchemaPaintCommand(
            id = id,
            name = name,
            description = description,
            fields = fields.map { it.toSchemaField() },
            wireFormat = wireFormat,
        )
}

@Serializable
private data class PathCommandDto(
    override val id: StrictInt,
    val description: String = "",
    override val fields: List<FieldDto> = emptyList(),
    val leadingPaddingFloats: StrictInt = 0,
) : CommandDto {
    fun toSchemaPathCommand(name: String): SchemaPathCommand =
        SchemaPathCommand(
            id = id,
            name = name,
            description = description,
            fields = fields.map { it.toSchemaField() },
            leadingPaddingFloats = leadingPaddingFloats,
        )
}

@Serializable
private data class RpnTableDto(val offset: IntOrHex, val operators: List<RpnOpDto>) {
    fun toSchemaRpnOperatorTable(): SchemaRpnOperatorTable =
        SchemaRpnOperatorTable(
            offset = offset,
            operators = operators.map { it.toSchemaRpnOperator() },
        )
}

@Serializable
private data class RpnOpDto(
    val id: StrictInt,
    val name: String,
    val symbol: String = "",
    val arity: StrictInt = 1,
    val addedVersion: StrictInt = 6,
    val description: String = "",
) {
    fun toSchemaRpnOperator(): SchemaRpnOperator =
        SchemaRpnOperator(
            id = id,
            name = name,
            symbol = symbol,
            arity = arity,
            addedVersion = addedVersion,
            description = description,
        )
}

@Serializable
private data class SystemVarDto(
    val id: StrictInt,
    val name: String,
    val type: String,
    val description: String = "",
    val isTime: StrictBoolean = false,
) {
    fun toSchemaSystemVariable(): SchemaSystemVariable =
        SchemaSystemVariable(
            id = id,
            name = name,
            type = type,
            description = description,
            isTime = isTime,
        )
}

@Serializable
private data class IdEncodingDto(
    val nanPrefix: IntOrHex,
    val payloadMask: IntOrHex,
    val startId: IntOrHex,
    val regionMask: IntOrHex,
    val regionSubIdMask: IntOrHex,
    val regionSystem: IntOrHex,
    val regionVariable: IntOrHex,
    val regionArray: IntOrHex,
    val regionOperation: IntOrHex,
    val longIdOffset: LongOrHex,
    val ptrDereference: IntOrHex,
    val valueMask: IntOrHex,
    val macroLocalStartId: IntOrHex,
    val macroLocalEndId: IntOrHex,
    val nanExponent: IntOrHex = 0x7F800000,
    val noId: IntOrHex = -1,
) {
    fun toSchemaIdEncoding(): SchemaIdEncoding =
        SchemaIdEncoding(
            nanPrefix = nanPrefix,
            payloadMask = payloadMask,
            startId = startId,
            regionMask = regionMask,
            regionSubIdMask = regionSubIdMask,
            regionSystem = regionSystem,
            regionVariable = regionVariable,
            regionArray = regionArray,
            regionOperation = regionOperation,
            longIdOffset = longIdOffset,
            ptrDereference = ptrDereference,
            valueMask = valueMask,
            macroLocalStartId = macroLocalStartId,
            macroLocalEndId = macroLocalEndId,
            nanExponent = nanExponent,
            noId = noId,
        )
}

@Serializable
private data class AnimationEasingDto(
    val id: StrictInt,
    val name: String,
    val aliases: List<String> = emptyList(),
    val cubicControlPoints: List<StrictFloat>? = null,
) {
    fun toSchemaAnimationEasing(): SchemaAnimationEasing =
        SchemaAnimationEasing(
            id = id,
            name = name,
            aliases = aliases,
            cubicControlPoints = cubicControlPoints?.toFloatArray(),
        )
}

@Serializable
private data class AnimationFlagBitDto(
    val name: String,
    val range: String,
    val description: String = "",
) {
    fun toSchemaBitField(): SchemaBitField =
        SchemaBitField(name = name, range = range, description = description)
}

@Serializable
private data class AnimationSpecDto(
    val easings: List<AnimationEasingDto>,
    val flagsBits: List<AnimationFlagBitDto>,
) {
    fun toSchemaAnimationSpec(): SchemaAnimationSpec =
        SchemaAnimationSpec(
            easings = easings.map { it.toSchemaAnimationEasing() },
            flagsBits = flagsBits.map { it.toSchemaBitField() },
        )
}

@Serializable
private data class PathEffectTypeDto(
    val id: StrictInt,
    val name: String,
    val constName: String,
    val fields: List<FieldDto>,
) {
    fun toSchemaPathEffectType(): SchemaPathEffectType =
        SchemaPathEffectType(
            id = id,
            name = name,
            constName = constName,
            fields = fields.map { it.toSchemaField() },
        )
}

@Serializable
private data class PathEffectsDto(
    val maxDashIntervals: StrictInt,
    val maxNestingDepth: StrictInt,
    val types: List<PathEffectTypeDto>,
) {
    fun toSchemaPathEffects(): SchemaPathEffects =
        SchemaPathEffects(
            maxDashIntervals = maxDashIntervals,
            maxNestingDepth = maxNestingDepth,
            types = types.map { it.toSchemaPathEffectType() },
        )
}

@Serializable
private data class ReservedOpcodeDto(
    val id: StrictInt,
    val name: String,
    val opCodeName: String,
    val profiles: List<String> = emptyList(),
    val description: String = "",
) {
    fun toSchemaReservedOpcode(): SchemaReservedOpcode =
        SchemaReservedOpcode(
            id = id,
            name = name,
            opCodeName = opCodeName,
            profiles = profiles,
            description = description,
        )
}

@Serializable
private data class OperationDto(
    val id: StrictInt,
    val name: String,
    val category: String = "",
    val description: String = "",
    val addedVersion: StrictInt = 6,
    val isContainer: StrictBoolean = false,
    val isContainerEnd: StrictBoolean = false,
    val closedBy: String? = null,
    val allowedChildren: List<String>? = null,
    val fields: List<FieldDto> = emptyList(),
    val extensions: ExtensionDto? = null,
    val profiles: List<String> = listOf("baseline"),
    val opCodeName: String? = null,
    @SerialName("javaClass") val javaClassName: String? = null,
    val restrictToLibraryGroup: StrictBoolean = true,
    val encoding: String? = null,
    val sparseCountType: String? = null,
    val sparseKeyType: String? = null,
    val sparseParameters: List<SparseParamDto>? = null,
    val conditionalSkip: ConditionalSkipDto? = null,
    val isDrawOperation: StrictBoolean = false,
    val isLazyDeclaration: StrictBoolean = false,
) {
    fun toSchemaOperation(): SchemaOperation =
        SchemaOperation(
            id = id,
            name = name,
            category = category,
            description = description,
            addedVersion = addedVersion,
            isContainer = isContainer,
            isContainerEnd = isContainerEnd,
            closedBy = closedBy,
            fields = fields.map { it.toSchemaField() },
            extensions = extensions?.toSchemaExtension(),
            profiles = profiles,
            opCodeName = opCodeName,
            restrictToLibraryGroup = restrictToLibraryGroup,
            encoding = encoding,
            sparseCountType = sparseCountType,
            sparseKeyType = sparseKeyType,
            sparseParameters = sparseParameters?.map { it.toSchemaSparseParam() },
            allowedChildren = allowedChildren,
            conditionalSkip = conditionalSkip?.toSchemaConditionalSkip(),
            javaClassName = javaClassName,
            isDrawOperation = isDrawOperation,
            isLazyDeclaration = isLazyDeclaration,
        )
}

@Serializable
private data class ExtensionDto(
    val type: String = "",
    val tagType: String = "short",
    val supportedTags: List<TagDto>? = null,
) {
    fun toSchemaExtension(): SchemaExtension =
        SchemaExtension(
            type = type,
            tagType = tagType,
            supportedTags = supportedTags.orEmpty().map { it.toSchemaTag() },
        )
}

@Serializable
private data class TagDto(
    val name: String,
    val tag: StrictInt,
    val type: String = "int",
    val description: String = "",
) {
    fun toSchemaTag(): SchemaTag =
        SchemaTag(name = name, tag = tag, type = type.ifBlank { "int" }, description = description)
}

@Serializable
private data class ValueDomainDto(
    val range: DomainRange? = null,
    val values: List<IntOrHexOrNan> = emptyList(),
    val floatBits: String? = null,
    val note: String? = null,
) {
    fun toSchemaValueDomain(): SchemaValueDomain =
        SchemaValueDomain(
            rangeStart = range?.first,
            rangeEnd = range?.last,
            values = values,
            floatBits = floatBits,
            note = note,
        )
}

@Serializable
private data class IdUseDto(
    val role: String? = null,
    val kind: String? = null,
    val absentValues: List<IntOrHexOrNan> = emptyList(),
    val scope: String? = null,
    val isDereferenced: StrictBoolean = false,
    val createsIfAbsent: StrictBoolean = false,
    val encoding: String? = null,
    val onlyIf: String? = null,
    val firstApiLevel: StrictInt = 0,
    val initialValueOpcode: IntOrHex? = null,
) {
    fun toSchemaIdUse(): SchemaIdUse =
        SchemaIdUse(
            role = role,
            kind = kind,
            absentValues = absentValues,
            scope = scope,
            isDereferenced = isDereferenced,
            createsIfAbsent = createsIfAbsent,
            encoding = encoding,
            onlyIf = onlyIf,
            firstApiLevel = firstApiLevel,
            initialValueOpcode = initialValueOpcode,
        )
}

@Serializable
private data class SparseParamValidationDto(
    val idUse: IdUseDto? = null,
    val limit: String? = null,
    val readerIdCall: String? = null,
) {
    fun toSchemaSparseParamValidation(): SchemaSparseParamValidation =
        SchemaSparseParamValidation(
            idUse = idUse?.toSchemaIdUse(),
            limit = limit,
            readerIdCall = readerIdCall,
        )
}

@Serializable
private data class SparseParamDto(
    val id: StrictInt,
    val name: String,
    val type: String,
    val defaultValue: String? = null,
    val description: String = "",
    val lengthType: String? = null,
    val role: String? = null,
    val idKind: String? = null,
    val ignored: StrictBoolean = false,
    val validation: SparseParamValidationDto? = null,
) {
    fun toSchemaSparseParam(): SchemaSparseParam =
        SchemaSparseParam(
            id = id,
            name = name,
            type = type,
            defaultValue = defaultValue,
            description = description,
            lengthType = lengthType,
            role = role,
            idKind = idKind,
            ignored = ignored,
            validation = validation?.toSchemaSparseParamValidation(),
        )
}

@Serializable
private data class SkipConditionBranchDto(
    @SerialName("when") val whenValue: StrictInt,
    val name: String,
    val target: String,
    val op: String,
) {
    fun toSchemaSkipConditionBranch(): SchemaSkipConditionBranch =
        SchemaSkipConditionBranch(whenValue = whenValue, name = name, target = target, op = op)
}

@Serializable
private data class ConditionalSkipDto(
    val conditionField: String,
    val conditionBits: String,
    val conditionSigned: StrictBoolean = true,
    val valueField: String,
    val lengthField: String,
    val payloadField: String,
    val unknownConditionSkips: StrictBoolean = false,
    val conditions: List<SkipConditionBranchDto>,
) {
    fun toSchemaConditionalSkip(): SchemaConditionalSkip =
        SchemaConditionalSkip(
            conditionField = conditionField,
            conditionBits = conditionBits,
            conditionSigned = conditionSigned,
            valueField = valueField,
            lengthField = lengthField,
            payloadField = payloadField,
            unknownConditionSkips = unknownConditionSkips,
            conditions = conditions.map { it.toSchemaSkipConditionBranch() },
        )
}

@Serializable
private data class ConditionalBitRangeDto(val bit: StrictInt, val range: String) {
    fun toSchemaConditionalBitRange(): SchemaConditionalBitRange =
        SchemaConditionalBitRange(bit = bit, range = range)
}

@Serializable
private data class ConditionalTypeDto(
    @SerialName("when") val condition: String,
    val type: String,
) {
    fun toSchemaConditionalType(): SchemaConditionalType =
        SchemaConditionalType(condition = condition, type = type)
}

@Serializable
private data class ConditionalRoleDto(
    @SerialName("when") val condition: String,
    val role: String,
    val idKind: String? = null,
) {
    fun toSchemaConditionalRole(): SchemaConditionalRole =
        SchemaConditionalRole(condition = condition, role = role, idKind = idKind)
}

@Serializable
private data class BitFieldValidationDto(
    val domain: ValueDomainDto? = null,
    val idUse: IdUseDto? = null,
    val skip: StrictBoolean = false,
) {
    fun toSchemaBitFieldValidation(): SchemaBitFieldValidation =
        SchemaBitFieldValidation(
            domain = domain?.toSchemaValueDomain(),
            idUse = idUse?.toSchemaIdUse(),
            skip = skip,
        )
}

@Serializable
private data class BitFieldDto(
    val name: String,
    val range: String,
    val role: String? = null,
    val idKind: String? = null,
    val derivedFrom: String? = null,
    val signed: StrictBoolean = false,
    val description: String = "",
    @SerialName("enum") val enumValues: Map<String, IntOrHex>? = null,
    val strictEnum: StrictBoolean = false,
    val whenBitSet: ConditionalBitRangeDto? = null,
    val validation: BitFieldValidationDto? = null,
) {
    fun toSchemaBitField(): SchemaBitField =
        SchemaBitField(
            name = name,
            range = range,
            role = role,
            idKind = idKind,
            derivedFrom = derivedFrom,
            signed = signed,
            description = description,
            enumValues = enumValues,
            strictEnum = strictEnum,
            whenBitSet = whenBitSet?.toSchemaConditionalBitRange(),
            validation = validation?.toSchemaBitFieldValidation(),
        )
}

@Serializable
private data class ValidatorBitRangeDto(
    val name: String,
    val lowBit: StrictInt,
    val bitCount: StrictInt,
    val isSigned: StrictBoolean = false,
    val idUse: IdUseDto? = null,
    val domain: ValueDomainDto? = null,
) {
    fun toSchemaValidatorBitRange(): SchemaValidatorBitRange =
        SchemaValidatorBitRange(
            name = name,
            lowBit = lowBit,
            bitCount = bitCount,
            isSigned = isSigned,
            idUse = idUse?.toSchemaIdUse(),
            domain = domain?.toSchemaValueDomain(),
        )
}

@Serializable
private data class ExpandedFieldDto(
    val name: String,
    val type: String,
    val presentIf: String? = null,
    val readerIdCall: String? = null,
    val idUse: IdUseDto? = null,
    val idUses: List<IdUseDto>? = null,
    val domain: ValueDomainDto? = null,
    val limit: String? = null,
) {
    fun toSchemaExpandedField(): SchemaExpandedField {
        require(idUses == null || idUses.isNotEmpty()) {
            "expandedField '$name'.idUses must not be empty"
        }
        return SchemaExpandedField(
            name = name,
            type = type,
            presentIf = presentIf,
            readerIdCall = readerIdCall,
            idUse = idUse?.toSchemaIdUse(),
            idUses = idUses?.map { it.toSchemaIdUse() }.orEmpty(),
            domain = domain?.toSchemaValueDomain(),
            limit = limit,
        )
    }
}

@Serializable
private data class FieldValidationDto(
    val wireType: String? = null,
    val readerIdCall: String? = null,
    val limit: String? = null,
    val nestedContent: String? = null,
    val domain: ValueDomainDto? = null,
    val requiredValues: ValueDomainDto? = null,
    val reservedMask: IntOrHex? = null,
    val signedLength: StrictBoolean = false,
    val minimumCount: StrictInt? = null,
    val minimumLength: StrictInt? = null,
    val tooShortNote: String? = null,
    val idUse: IdUseDto? = null,
    val idUses: List<IdUseDto>? = null,
    val bits: List<ValidatorBitRangeDto>? = null,
    val expandedFields: List<ExpandedFieldDto>? = null,
    val paintOperationIdKind: String? = null,
    val paintOperationIdDereferenced: StrictBoolean? = null,
    val paintOperationIdAlsoDereferencedBy: String? = null,
    val paintOperationIdMutates: StrictBoolean? = null,
    val paintOperationIdAbsent: IntOrHexOrNan? = null,
) {
    fun toSchemaFieldValidation(): SchemaFieldValidation {
        require(idUses == null || idUses.isNotEmpty()) { "validation.idUses must not be empty" }
        return SchemaFieldValidation(
            wireType = wireType,
            readerIdCall = readerIdCall,
            limit = limit,
            nestedContent = nestedContent,
            domain = domain?.toSchemaValueDomain(),
            requiredValues = requiredValues?.toSchemaValueDomain(),
            reservedMask = reservedMask,
            signedLength = signedLength,
            minimumCount = minimumCount,
            minimumLength = minimumLength,
            tooShortNote = tooShortNote,
            idUse = idUse?.toSchemaIdUse(),
            idUses = idUses?.map { it.toSchemaIdUse() }.orEmpty(),
            bits = bits?.map { it.toSchemaValidatorBitRange() },
            expandedFields = expandedFields?.map { it.toSchemaExpandedField() },
            paintOperationIdKind = paintOperationIdKind,
            paintOperationIdDereferenced = paintOperationIdDereferenced ?: false,
            paintOperationIdAlsoDereferencedBy = paintOperationIdAlsoDereferencedBy,
            paintOperationIdMutates = paintOperationIdMutates ?: false,
            paintOperationIdAbsent = paintOperationIdAbsent,
        )
    }
}

@Serializable
private data class FieldDto(
    val name: String,
    val type: String,
    val description: String = "",
    @SerialName("enum") val enumValues: Map<String, IntOrHex>? = null,
    val addedVersion: StrictInt? = null,
    val defaultValue: String? = null,
    val bits: List<BitFieldDto>? = null,
    val unpackBits: StrictBoolean = true,
    val lengthType: String? = null,
    val countFrom: String? = null,
    val derivedFrom: String? = null,
    val presentIf: String? = null,
    val omitIf: PrimitiveAsString? = null,
    val role: String? = null,
    val idKind: String? = null,
    val encoding: String? = null,
    val offset: StringOrIntAsString? = null,
    val lookupBit: StrictInt? = null,
    val strictEnum: StrictBoolean = false,
    val minValue: StrictInt? = null,
    val minLength: StrictInt? = null,
    val maxLength: StrictInt? = null,
    val javaLimit: String? = null,
    val payloadKind: String? = null,
    val mustBeZeroBits: String? = null,
    val conditionalTypes: List<ConditionalTypeDto>? = null,
    val conditionalRoles: List<ConditionalRoleDto> = emptyList(),
    val resolvedAfter: String? = null,
    @SerialName("mutated") val isMutated: StrictBoolean = false,
    val validation: FieldValidationDto? = null,
) {
    fun toSchemaField(): SchemaField =
        SchemaField(
            name = name,
            type = type,
            description = description,
            enumValues = enumValues,
            addedVersion = addedVersion,
            defaultValue = defaultValue,
            bits = bits?.map { it.toSchemaBitField() },
            unpackBits = unpackBits,
            lengthType = lengthType,
            countFrom = countFrom,
            derivedFrom = derivedFrom,
            presentIf = presentIf,
            omitIf = omitIf,
            role = role,
            idKind = idKind,
            encoding = encoding,
            offset = offset,
            lookupBit = lookupBit,
            strictEnum = strictEnum,
            minValue = minValue,
            minLength = minLength,
            maxLength = maxLength,
            javaLimit = javaLimit,
            payloadKind = payloadKind,
            mustBeZeroBits = mustBeZeroBits,
            conditionalTypes = conditionalTypes?.map { it.toSchemaConditionalType() }.orEmpty(),
            conditionalRoles = conditionalRoles.map { it.toSchemaConditionalRole() },
            resolvedAfter = resolvedAfter,
            isMutated = isMutated,
            validation = validation?.toSchemaFieldValidation(),
        )
}

private val VENDOR_HEX = Regex("0[xX]([0-9a-fA-F]{1,4})")
private val EXT_NS = Regex("[a-z][a-z0-9_]*(\\.[a-z][a-z0-9_]*)+")
private val PASCAL_CASE = Regex("[A-Z][A-Za-z0-9]*")
private val IDENTIFIER = Regex("[a-zA-Z_][a-zA-Z0-9_]*")
private val RESERVED_PREFIXES =
    setOf("RemoteCompose", "Remote", "Generated", "Extension", "Core", "Wire")
private val EXT_SCALARS =
    "int short byte long float boolean string bytes float_or_id int_id color".split(' ').toSet()
private val EXT_ARRAYS = setOf("int[]", "short[]", "float[]", "float_or_id[]")
private val EXT_ROLES = setOf("idDef", "idRef")
private val EXT_ROLE_TYPES = setOf("int", "int_id", "int[]")
private val EXT_COUNT_TYPES = setOf("int", "int_id")
private val EXT_RESERVED_FIELDS =
    setOf(
        "opCode",
        "opcode",
        "vendorId",
        "localId",
        "extensionNamespace",
        "opName",
        "operationName",
        "op_code",
    )
private val EXT_FIELD_KEYS =
    setOf(
        "name",
        "type",
        "description",
        "defaultValue",
        "countFrom",
        "role",
        "idKind",
        "mutated",
        "minValue",
        "minLength",
        "maxLength",
    )

@Serializable
private data class ExtensionSchemaDto(
    val vendorId: JsonElement,
    val namespace: String,
    val prefix: String,
    val version: StrictInt = 1,
    val minApiLevel: StrictInt? = null,
    val structs: Map<String, StructDto> = emptyMap(),
    val operations: List<ExtensionOperationDto>,
)

@Serializable
private data class ExtensionOperationDto(
    val localId: StrictInt,
    val name: String,
    val category: String = "",
    val description: String = "",
    val isDrawOperation: StrictBoolean = false,
    val isContainer: StrictBoolean = false,
    val isContainerEnd: StrictBoolean = false,
    val closedBy: String? = null,
    val fields: List<FieldDto> = emptyList(),
)

private fun parseAndValidateExtension(
    jsonText: String,
    baseSchema: OperationSchema,
): Pair<SchemaExtensionModule?, List<String>> {
    val root =
        try {
            readStrictJson(jsonText)
        } catch (e: SerializationException) {
            return null to listOf("Invalid JSON: ${e.message}")
        }
    if (root !is JsonObject) return null to listOf("Extension schema root must be a JSON object")
    return SchemaValidator(root).validateExtension(baseSchema)
}
