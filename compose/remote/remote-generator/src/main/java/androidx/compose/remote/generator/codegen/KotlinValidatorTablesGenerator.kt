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
import androidx.compose.remote.generator.SchemaValueDomain
import com.squareup.kotlinpoet.ARRAY
import com.squareup.kotlinpoet.AnnotationSpec
import com.squareup.kotlinpoet.ClassName
import com.squareup.kotlinpoet.FLOAT
import com.squareup.kotlinpoet.FileSpec
import com.squareup.kotlinpoet.FunSpec
import com.squareup.kotlinpoet.INT
import com.squareup.kotlinpoet.KModifier
import com.squareup.kotlinpoet.MAP
import com.squareup.kotlinpoet.ParameterSpec
import com.squareup.kotlinpoet.ParameterizedTypeName.Companion.parameterizedBy
import com.squareup.kotlinpoet.PropertySpec
import com.squareup.kotlinpoet.SET
import com.squareup.kotlinpoet.STRING
import com.squareup.kotlinpoet.TypeSpec
import com.squareup.kotlinpoet.buildCodeBlock

/**
 * Generates internal wire-format validator tables (`GeneratedOpCodes.kt` and
 * `GeneratedHeaderTags.kt`) directly from `operations.json` for `:compose:remote:remote-transform`.
 */
internal class KotlinValidatorTablesGenerator(private val schema: OperationSchema) {

    fun generateOpCodes(): String {
        val rawEntries = buildList {
            for (op in schema.operations) {
                add(op.id to op.resolvedOpCodeName)
            }
            for (res in schema.reservedOpcodes) {
                add(res.id to res.opCodeName)
            }
        }
        val seenIds = hashMapOf<Int, String>()
        val seenNames = hashMapOf<String, Int>()
        for ((id, name) in rawEntries) {
            check(id in 0 until OPCODE_COUNT) {
                "Opcode '$name' has out-of-range id $id (must be in 0 until $OPCODE_COUNT)"
            }
            val priorName = seenIds.put(id, name)
            check(priorName == null) {
                "Duplicate opcode id $id shared by '$priorName' and '$name'"
            }
            val priorId = seenNames.put(name, id)
            check(priorId == null) {
                "Duplicate opcode name '$name' shared by ids $priorId and $id"
            }
        }
        val entries = rawEntries.sortedBy { it.first }

        val opCodesObject =
            TypeSpec.objectBuilder("OpCodes")
                .addModifiers(KModifier.INTERNAL)
                .addKdoc(
                    "Every RemoteCompose operation opcode defined in `operations.json`, " +
                        "including\nreserved opcodes."
                )
                .addProperty(
                    PropertySpec.builder("COUNT", INT, KModifier.CONST)
                        .addKdoc("Number of possible one-byte opcodes (0..255).")
                        .initializer("%L", OPCODE_COUNT)
                        .build()
                )

        for ((id, name) in entries) {
            opCodesObject.addProperty(
                PropertySpec.builder(name, INT, KModifier.CONST).initializer("%L", id).build()
            )
        }

        val namesInit = buildCodeBlock {
            beginControlFlow("arrayOfNulls<%T>(COUNT).also { names ->", STRING)
            for ((_, name) in entries) {
                addStatement("names[%L] = %S", name, name)
            }
            endControlFlow()
        }
        opCodesObject.addProperty(
            PropertySpec.builder(
                    "NAMES",
                    ARRAY.parameterizedBy(STRING.copy(nullable = true)),
                    KModifier.PRIVATE,
                )
                .initializer(namesInit)
                .build()
        )

        val allInit = buildCodeBlock {
            beginControlFlow("buildSet")
            beginControlFlow("for (i in 0 until COUNT)")
            addStatement("if (NAMES[i] != null) add(i)")
            endControlFlow()
            endControlFlow()
        }
        opCodesObject.addProperty(
            PropertySpec.builder("ALL", SET.parameterizedBy(INT))
                .addKdoc("Every defined opcode constant in this table.")
                .initializer(allInit)
                .build()
        )

        opCodesObject.addFunction(
            FunSpec.builder("nameOf")
                .addKdoc("Returns the protocol constant name of [opcode], or `UNKNOWN(<n>)`.")
                .addParameter("opcode", INT)
                .returns(STRING)
                .addStatement(
                    "return if (opcode in 0 until COUNT) NAMES[opcode] ?: \"UNKNOWN(\$opcode)\" " +
                        "else \"UNKNOWN(\$opcode)\""
                )
                .build()
        )

        val fileSpec =
            newValidatorFileBuilder(INTERNAL_PACKAGE, "GeneratedOpCodes")
                .addType(opCodesObject.build())
                .build()
        return renderValidatorFile(fileSpec)
    }

    fun generateHeaderTags(): String {
        val headerStruct =
            checkNotNull(schema.structs["HeaderProperty"]) {
                "Missing HeaderProperty struct in operations.json"
            }
        val tagField =
            checkNotNull(headerStruct.fields.firstOrNull { it.name == "tag" }) {
                "Missing HeaderProperty.tag field in operations.json"
            }
        val keyBit =
            checkNotNull(tagField.bits?.firstOrNull { it.name == "key" }) {
                "Missing HeaderProperty.tag.key bitfield in operations.json"
            }
        val dataTypeBit =
            checkNotNull(tagField.bits?.firstOrNull { it.name == "dataType" }) {
                "Missing HeaderProperty.tag.dataType bitfield in operations.json"
            }
        check(tagField.type == "short") {
            "Expected HeaderProperty.tag to have type 'short', found '${tagField.type}'"
        }
        check(keyBit.lowBit == 0 && keyBit.highBit in 0..15) {
            "HeaderProperty.tag.key bitfield must start at bit 0 and fit in 0..15, " +
                "found ${keyBit.range}"
        }
        check(dataTypeBit.lowBit in 0..15 && dataTypeBit.highBit in dataTypeBit.lowBit..15) {
            "HeaderProperty.tag.dataType bitfield must fit in 0..15, found ${dataTypeBit.range}"
        }
        val tagKeyMask = (keyBit.bitMask shl keyBit.lowBit).toInt()
        val tagTypeShift = dataTypeBit.lowBit
        val tagTypeMask = (dataTypeBit.bitMask shl dataTypeBit.lowBit).toInt()
        check((tagKeyMask and tagTypeMask) == 0) {
            "HeaderProperty.tag.key (${keyBit.range}) and dataType (${dataTypeBit.range}) " +
                "bitfields must not overlap"
        }
        val tagReservedMask = HEADER_TAG_WORD_MASK and tagKeyMask.inv() and tagTypeMask.inv()

        val keyEnum = checkNotNull(keyBit.enumValues) { "Missing enum on HeaderProperty.tag.key" }
        val keyEntries = keyEnum.entries.sortedBy { it.value }
        check(keyEntries.isNotEmpty()) { "HeaderProperty.tag.key enum must not be empty" }
        val maxKey = keyBit.bitMask.toInt()
        val seenKeys = hashMapOf<Int, String>()
        for ((name, key) in keyEntries) {
            check(key in 0..maxKey) {
                "HeaderProperty.tag.key '$name' has out-of-range key $key (must be in 0..$maxKey)"
            }
            val priorName = seenKeys.put(key, name)
            check(priorName == null) {
                "Duplicate HeaderProperty.tag.key value $key shared by '$priorName' and '$name'"
            }
        }
        val unknownExpected = schema.headerTagExpectedTypes.keys - keyEnum.keys
        check(unknownExpected.isEmpty()) {
            "headerTagExpectedTypes contains keys missing from HeaderProperty.tag.key: " +
                "${unknownExpected.sorted()}"
        }
        val unknownDomains = schema.headerTagDomains.keys - keyEnum.keys
        check(unknownDomains.isEmpty()) {
            "headerTagDomains contains keys missing from HeaderProperty.tag.key: " +
                "${unknownDomains.sorted()}"
        }

        val dataTypes = schema.headerConstants["dataTypes"].orEmpty()
        val version = schema.headerConstants["version"].orEmpty()
        val compression = schema.headerConstants["compression"].orEmpty()
        val measureVersion = schema.headerConstants["measureVersion"].orEmpty()

        val headerDataTypeEnum =
            TypeSpec.enumBuilder("HeaderDataType")
                .addModifiers(KModifier.INTERNAL)
                .addKdoc(
                    "The wire type of a header property's value, taken from the top bits of its " +
                        "tag\n(`tag >> %L`).",
                    tagTypeShift,
                )
                .primaryConstructor(FunSpec.constructorBuilder().addParameter("code", INT).build())
                .addProperty(PropertySpec.builder("code", INT).initializer("code").build())
                .addEnumConstant(
                    "INT",
                    TypeSpec.anonymousClassBuilder()
                        .addSuperclassConstructorParameter("%L", dataTypes["DATA_TYPE_INT"] ?: 0)
                        .build(),
                )
                .addEnumConstant(
                    "FLOAT",
                    TypeSpec.anonymousClassBuilder()
                        .addSuperclassConstructorParameter("%L", dataTypes["DATA_TYPE_FLOAT"] ?: 1)
                        .build(),
                )
                .addEnumConstant(
                    "LONG",
                    TypeSpec.anonymousClassBuilder()
                        .addSuperclassConstructorParameter("%L", dataTypes["DATA_TYPE_LONG"] ?: 2)
                        .build(),
                )
                .addEnumConstant(
                    "STRING",
                    TypeSpec.anonymousClassBuilder()
                        .addSuperclassConstructorParameter("%L", dataTypes["DATA_TYPE_STRING"] ?: 3)
                        .build(),
                )
                .addType(
                    TypeSpec.companionObjectBuilder()
                        .addFunction(
                            FunSpec.builder("fromCode")
                                .addKdoc(
                                    "Returns the type with the given tag [code], or null if " +
                                        "undefined."
                                )
                                .addParameter("code", INT)
                                .returns(HEADER_DATA_TYPE_CLASS.copy(nullable = true))
                                .addStatement("return entries.firstOrNull { it.code == code }")
                                .build()
                        )
                        .build()
                )
                .build()

        val headerTagBuilder =
            TypeSpec.enumBuilder("HeaderTag")
                .addModifiers(KModifier.INTERNAL)
                .addKdoc(
                    "Header property keys defined by `Header`, with expected wire types and " +
                        "value domains."
                )
                .primaryConstructor(
                    FunSpec.constructorBuilder()
                        .addParameter("key", INT)
                        .addParameter("expectedType", HEADER_DATA_TYPE_CLASS.copy(nullable = true))
                        .addParameter(
                            ParameterSpec.builder(
                                    "valueDomain",
                                    VALUE_DOMAIN_CLASS.copy(nullable = true),
                                )
                                .defaultValue("null")
                                .build()
                        )
                        .build()
                )
                .addProperty(PropertySpec.builder("key", INT).initializer("key").build())
                .addProperty(
                    PropertySpec.builder(
                            "expectedType",
                            HEADER_DATA_TYPE_CLASS.copy(nullable = true),
                        )
                        .initializer("expectedType")
                        .build()
                )
                .addProperty(
                    PropertySpec.builder("valueDomain", VALUE_DOMAIN_CLASS.copy(nullable = true))
                        .initializer("valueDomain")
                        .build()
                )

        for (entry in keyEntries) {
            val constant =
                TypeSpec.anonymousClassBuilder()
                    .addSuperclassConstructorParameter("%L", entry.value)
            val expected = schema.headerTagExpectedTypes[entry.key]
            if (expected != null) {
                constant.addSuperclassConstructorParameter(
                    "%T.%L",
                    HEADER_DATA_TYPE_CLASS,
                    expected,
                )
            } else {
                constant.addSuperclassConstructorParameter("null")
            }
            val domain = schema.headerTagDomains[entry.key]
            if (domain != null) {
                constant.addSuperclassConstructorParameter("%L", formatValueDomain(domain))
            }
            headerTagBuilder.addEnumConstant(entry.key, constant.build())
        }

        headerTagBuilder.addType(
            TypeSpec.companionObjectBuilder()
                .addProperty(
                    PropertySpec.builder(
                            "BY_KEY",
                            MAP.parameterizedBy(INT, HEADER_TAG_CLASS),
                            KModifier.PRIVATE,
                        )
                        .initializer("entries.associateBy { it.key }")
                        .build()
                )
                .addFunction(
                    FunSpec.builder("fromKey")
                        .addKdoc("Returns the tag with the given [key], or null if undefined.")
                        .addParameter("key", INT)
                        .returns(HEADER_TAG_CLASS.copy(nullable = true))
                        .addStatement("return BY_KEY[key]")
                        .build()
                )
                .build()
        )

        val magic = version["MAGIC_NUMBER"] ?: 0x048C0000
        val compNone = compression["COMPRESSION_NONE"] ?: 0
        val compDeflate = compression["COMPRESSION_DEFLATE"] ?: 1
        val compMarker =
            version["COMPRESSED_STREAM_MARKER"] ?: compression["COMPRESSED_STREAM_MARKER"] ?: 0x77
        val defaultDimension = version["DEFAULT_DIMENSION"] ?: 256

        val headerWireObject =
            TypeSpec.objectBuilder("HeaderWire")
                .addModifiers(KModifier.INTERNAL)
                .addKdoc("Constants of the header operation's wire layout.")
                .addProperty(
                    PropertySpec.builder("OPERATION_NAME", STRING, KModifier.CONST)
                        .initializer("%S", "Header")
                        .build()
                )
                .addIntConst("FIRST_PROPERTIES_MAJOR", hexLiteral(HEADER_FIRST_PROPERTIES_MAJOR))
                .addIntConst("MAGIC", hexLiteral(magic))
                .addIntConst("MAGIC_MASK", hexLiteral(HEADER_MAGIC_MASK))
                .addIntConst("MAJOR_VERSION_MASK", hexLiteral(HEADER_MAJOR_VERSION_MASK))
                .addIntConst("TAG_KEY_MASK", hexLiteral(tagKeyMask))
                .addIntConst("TAG_TYPE_SHIFT", tagTypeShift.toString())
                .addIntConst("TAG_RESERVED_MASK", hexLiteral(tagReservedMask))
                .addIntConst("COMPRESSION_NONE", compNone.toString())
                .addIntConst("COMPRESSION_DEFLATE", compDeflate.toString())
                .addIntConst("COMPRESSED_STREAM_MARKER", compMarker.toString())
                .addIntConst("DEFAULT_DIMENSION", defaultDimension.toString())
                .addProperty(
                    PropertySpec.builder("DEFAULT_DENSITY", FLOAT, KModifier.CONST)
                        .initializer("1f")
                        .build()
                )
                .addIntConst(
                    "FIRST_API_LEVEL_WITH_PROPERTIES",
                    HEADER_FIRST_API_LEVEL_WITH_PROPERTIES.toString(),
                )
        for ((k, v) in measureVersion.entries.sortedBy { it.value }) {
            headerWireObject.addIntConst(k, v.toString())
        }

        val fileSpec =
            newValidatorFileBuilder(WIRE_PACKAGE, "GeneratedHeaderTags")
                .addType(headerDataTypeEnum)
                .addType(headerTagBuilder.build())
                .addType(headerWireObject.build())
                .build()
        return renderValidatorFile(fileSpec)
    }

    private fun newValidatorFileBuilder(packageName: String, fileName: String): FileSpec.Builder =
        FileSpec.builder(packageName, fileName)
            .indent("    ")
            .addKotlinDefaultImports(includeJvm = true, includeJs = false)
            .addAnnotation(
                AnnotationSpec.builder(Suppress::class)
                    .useSiteTarget(AnnotationSpec.UseSiteTarget.FILE)
                    .addMember("%S, %S", "MaxLineLength", "MagicNumber")
                    .build()
            )

    private fun renderValidatorFile(fileSpec: FileSpec): String {
        val body = fileSpec.toString().replace("validation.`internal`", "validation.internal")
        val fullSource =
            GeneratedSourceFormat.APACHE_2_HEADER +
                "\n// Generated by RemoteCompose Schema Codegen. DO NOT EDIT.\n\n" +
                body
        return GeneratedSourceFormat.formatKotlin(fullSource)
    }

    private fun TypeSpec.Builder.addIntConst(name: String, literal: String): TypeSpec.Builder =
        addProperty(
            PropertySpec.builder(name, INT, KModifier.CONST).initializer("%L", literal).build()
        )

    companion object {
        private const val OPCODE_COUNT = 256
        internal const val CANONICAL_NAN_BITS = 0x7FC00000
        // Protocol framing constants defined by Header's wire layout (not entries in
        // headerConstants.version).
        private const val HEADER_MAGIC_MASK = 0xFFFF0000.toInt()
        private const val HEADER_MAJOR_VERSION_MASK = 0xFFFF
        private const val HEADER_FIRST_PROPERTIES_MAJOR = 0x00010000
        private const val HEADER_FIRST_API_LEVEL_WITH_PROPERTIES = 7
        private const val HEADER_TAG_WORD_MASK = 0xFFFF
        private const val INTERNAL_PACKAGE = "androidx.compose.remote.transform.validation.internal"
        private const val WIRE_PACKAGE = "$INTERNAL_PACKAGE.validator.wire"

        private val HEADER_DATA_TYPE_CLASS = ClassName(WIRE_PACKAGE, "HeaderDataType")
        private val HEADER_TAG_CLASS = ClassName(WIRE_PACKAGE, "HeaderTag")
        private val VALUE_DOMAIN_CLASS = ClassName(WIRE_PACKAGE, "ValueDomain")

        internal fun formatValueDomain(d: SchemaValueDomain): String {
            var expr =
                if (d.floatBits != null) {
                    check(d.rangeStart == null && d.rangeEnd == null && d.values.isEmpty()) {
                        "ValueDomain with floatBits '${d.floatBits}' cannot also specify " +
                            "range or values"
                    }
                    when (d.floatBits) {
                        "NUMBERS" -> "ValueDomain.everyNumber()"
                        "VARIABLES" -> "ValueDomain.everyVariable()"
                        else -> error("Unsupported ValueDomain floatBits '${d.floatBits}'")
                    }
                } else if (d.rangeStart != null || d.rangeEnd != null) {
                    val start =
                        checkNotNull(d.rangeStart) { "ValueDomain rangeStart must not be null" }
                    val end = checkNotNull(d.rangeEnd) { "ValueDomain rangeEnd must not be null" }
                    check(start <= end) { "ValueDomain rangeStart ($start) > rangeEnd ($end)" }
                    val base = "ValueDomain.range($start..$end)"
                    if (d.values.isNotEmpty()) {
                        "$base.and(${d.values.joinToString(", ") { hexOrDec(it) }})"
                    } else {
                        base
                    }
                } else {
                    check(d.values.isNotEmpty()) {
                        "ValueDomain must specify floatBits, a range, or at least one value"
                    }
                    "ValueDomain.of(${d.values.joinToString(", ") { hexOrDec(it) }})"
                }
            if (d.note != null) {
                expr = "$expr.because(${kotlinStringLiteral(d.note)})"
            }
            return expr
        }

        internal fun hexOrDec(v: Int): String =
            when {
                v == CANONICAL_NAN_BITS -> "WireIds.CANONICAL_NAN"
                v == Int.MIN_VALUE -> "Int.MIN_VALUE"
                v in -16..1024 -> v.toString()
                else -> hexLiteral(v)
            }

        internal fun hexLiteral(v: Int): String {
            val unsigned = v.toLong() and 0xFFFFFFFFL
            return if (v < 0) {
                "0x${unsigned.toString(16).uppercase()}.toInt()"
            } else {
                "0x${unsigned.toString(16).uppercase()}"
            }
        }

        internal fun kotlinStringLiteral(s: String): String {
            val sb = StringBuilder(s.length + 2)
            sb.append('"')
            for (ch in s) {
                when (ch) {
                    '\\' -> sb.append("\\\\")
                    '"' -> sb.append("\\\"")
                    '$' -> sb.append("\\$")
                    '\n' -> sb.append("\\n")
                    '\r' -> sb.append("\\r")
                    '\t' -> sb.append("\\t")
                    else ->
                        if (ch.code < 0x20) {
                            sb.append("\\u").append(ch.code.toString(16).padStart(4, '0'))
                        } else {
                            sb.append(ch)
                        }
                }
            }
            sb.append('"')
            return sb.toString()
        }
    }
}
