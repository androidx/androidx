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

import androidx.kruth.assertThat
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.elementNames
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4

@RunWith(JUnit4::class)
class JsonSchemaParserTest {

    private fun parseJson(json: String): OperationSchema = JsonSchemaParser.parse(json.reader())

    private fun baseSchemaJson(
        extraTopLevel: String = "",
        operationsJson: String = "[]",
    ): String {
        val extra = if (extraTopLevel.isBlank()) "" else ",\n$extraTopLevel"
        return """
            {
              "schemaVersion": "1.0.0",
              "targetApiLevel": 8,
              "types": {
                "int": { "wire": "int32", "description": "32-bit int" },
                "float": { "wire": "float32", "description": "32-bit float" },
                "float_or_id": { "wire": "float32", "description": "float or NaN ID" }
              },
              "categories": [
                { "name": "drawing", "description": "Drawing ops" }
              ],
              "operations": $operationsJson$extra
            }
        """
            .trimIndent()
    }

    @Test
    fun validate_acceptsValidNestedSectionFieldsAndRecursivePathEffects() {
        val json =
            baseSchemaJson(
                extraTopLevel =
                    """
                    "paintCommands": {
                      "SetColor": {
                        "id": 1,
                        "fields": [
                          { "name": "color", "type": "int" }
                        ]
                      }
                    },
                    "pathCommands": {
                      "MoveTo": {
                        "id": 1,
                        "fields": [
                          { "name": "x", "type": "float" }
                        ]
                      }
                    },
                    "pathEffects": {
                      "maxDashIntervals": 16,
                      "maxNestingDepth": 4,
                      "types": [
                        {
                          "id": 0,
                          "name": "Compose",
                          "constName": "COMPOSE",
                          "fields": [
                            { "name": "outer", "type": "path_effect" },
                            { "name": "inner", "type": "path_effect" }
                          ]
                        }
                      ]
                    }
                    """
                        .trimIndent()
            )

        assertThat(JsonSchemaParser.validate(json)).isEmpty()
        assertThat(parseJson(json).pathEffects?.types?.single()?.fields?.map { it.name })
            .containsExactly("outer", "inner")
            .inOrder()
    }

    @Test
    fun validate_validatesFieldsInPaintCommandsPathCommandsAndPathEffects() {
        val badNestedFields =
            baseSchemaJson(
                extraTopLevel =
                    """
                    "paintCommands": {
                      "BadPaint": {
                        "id": 1,
                        "fields": [
                          { "name": "pf", "type": "path_effect" }
                        ]
                      }
                    },
                    "pathCommands": {
                      "BadPath": {
                        "id": 1,
                        "fields": [
                          { "name": "xf", "type": "unknown_type" }
                        ]
                      }
                    },
                    "pathEffects": {
                      "maxDashIntervals": 16,
                      "maxNestingDepth": 4,
                      "types": [
                        {
                          "id": 0,
                          "name": "BadEffect",
                          "constName": "BAD_EFFECT",
                          "fields": [
                            { "name": "ef", "type": "missing_type" }
                          ]
                        }
                      ]
                    }
                    """
                        .trimIndent()
            )

        val errors = JsonSchemaParser.validate(badNestedFields)
        assertThat(errors)
            .containsExactly(
                "PaintCommand BadPaint field pf has undeclared type 'path_effect'",
                "PathCommand BadPath field xf has undeclared type 'unknown_type'",
                "PathEffect BadEffect field ef has undeclared type 'missing_type'",
            )
    }

    @Test
    fun parseAndValidate_requireFieldsArrayOnPathEffectTypes() {
        for (fieldsJson in listOf("", ", \"fields\": \"not_an_array\"")) {
            val json =
                baseSchemaJson(
                    extraTopLevel =
                        """
                        "pathEffects": {
                          "maxDashIntervals": 16,
                          "maxNestingDepth": 4,
                          "types": [{ "id": 1, "name": "Bad", "constName": "BAD"$fieldsJson }]
                        }
                        """
                            .trimIndent()
                )
            val error = JsonSchemaParser.validate(json).single()
            assertThat(error).startsWith("pathEffects: ")
            assertThat(error).contains("fields")
            assertFailsWith<SerializationException> { parseJson(json) }
        }
    }

    @Test
    fun parseAndValidate_rejectUnknownTopLevelKey() {
        val json = baseSchemaJson(extraTopLevel = "\"unexpectedSection\": {}")
        assertFailsWith<SerializationException> { parseJson(json) }
        assertThat(JsonSchemaParser.validate(json))
            .containsExactly("Schema has unknown key 'unexpectedSection'")
    }

    @Test
    fun parseAndValidate_rejectUnknownFieldKey() {
        val json =
            operationJson("\"fields\": [{ \"name\": \"x\", \"type\": \"int\", \"bogusKey\": 1 }]")
        assertFailsWith<SerializationException> { parseJson(json) }
        val error = JsonSchemaParser.validate(json).single()
        assertThat(error).startsWith("Operation Sample: ")
        assertThat(error).contains("'bogusKey'")
    }

    @Test
    fun parseAndValidate_rejectStringForIntConstant() {
        val json = baseSchemaJson(extraTopLevel = "\"visibilityConstants\": { \"BAD\": \"42\" }")
        assertFailsWith<SerializationException> { parseJson(json) }
        assertThat(JsonSchemaParser.validate(json))
            .containsExactly(
                "visibilityConstants: Expected 32-bit integer or hex string, " +
                    "got \"42\" at $.visibilityConstants.BAD"
            )
    }

    @Test
    fun parseAndValidate_rejectStringForBoolean() {
        val json =
            baseSchemaJson(
                operationsJson =
                    """[{ "id": 1, "name": "BadBool", "isContainer": "true", "fields": [] }]"""
            )
        assertFailsWith<SerializationException> { parseJson(json) }
        assertThat(JsonSchemaParser.validate(json))
            .containsExactly(
                "Operation BadBool: Expected boolean, got \"true\" at $.operations[0].isContainer"
            )
    }

    @Test
    fun parseAndValidate_rejectStringForTargetApiLevel() {
        val json =
            """
            {
              "schemaVersion": "1.0.0",
              "targetApiLevel": "8",
              "types": {},
              "categories": [],
              "operations": []
            }
            """
                .trimIndent()
        assertFailsWith<SerializationException> { parseJson(json) }
        assertThat(JsonSchemaParser.validate(json))
            .containsExactly(
                "targetApiLevel: Expected 32-bit integer, got \"8\" at $.targetApiLevel"
            )
    }

    @Test
    fun parseAndValidate_rejectIntForStringField() {
        val json =
            baseSchemaJson(
                operationsJson =
                    """[{ "id": 1, "name": "BadString", "description": 123, "fields": [] }]"""
            )
        assertFailsWith<SerializationException> { parseJson(json) }
        val error = JsonSchemaParser.validate(json).single()
        assertThat(error).startsWith("Operation BadString: ")
        assertThat(error).contains("'description'")
    }

    @Test
    fun validate_rejectInvalidJsonAndNonObjectRoot() {
        assertThat(JsonSchemaParser.validate("{ not valid json").single())
            .startsWith("Invalid JSON: ")
        assertThat(JsonSchemaParser.validate("[]"))
            .containsExactly("Schema root must be a JSON object")
    }

    @Test
    fun validate_fallsBackToIndexedLabelWhenOperationNameIsNumeric() {
        val json = baseSchemaJson(operationsJson = """[{ "id": 1, "name": 123 }]""")
        val error = JsonSchemaParser.validate(json).single()
        assertThat(error).startsWith("operations[0]: ")
        assertFailsWith<SerializationException> { parseJson(json) }
    }

    @Test
    fun validate_fallsBackToIndexedLabelWhenOperationNameIsBlank() {
        val json = baseSchemaJson(operationsJson = """[{ "id": "bad", "name": "   " }]""")
        val error = JsonSchemaParser.validate(json).single()
        assertThat(error).startsWith("operations[0]: ")
        assertFailsWith<SerializationException> { parseJson(json) }
    }

    /** Asserts that both entry points reject [json] with exactly this [message]. */
    private fun assertInvalidJson(json: String, message: String) {
        assertThat(JsonSchemaParser.validate(json)).containsExactly("Invalid JSON: $message")
        val thrown = assertFailsWith<SerializationException> { parseJson(json) }
        assertThat(thrown).hasMessageThat().isEqualTo(message)
    }

    private fun operationJson(body: String): String =
        baseSchemaJson(operationsJson = """[{ "id": 1, "name": "Sample", $body }]""")

    @Test
    fun parseAndValidate_rejectDuplicateKeysAtAnyDepth() {
        assertInvalidJson(operationJson("\"id\": 2"), "Duplicate key \"id\"")
        assertInvalidJson(
            baseSchemaJson().replace("\"float\": {", "\"int\": {"),
            "Duplicate key \"int\"",
        )
        assertInvalidJson(
            baseSchemaJson(extraTopLevel = "\"operations\": []"),
            "Duplicate key \"operations\"",
        )
        assertInvalidJson(
            operationJson(
                "\"fields\": [{ \"name\": \"x\", \"type\": \"int\", \"type\": \"float\" }]"
            ),
            "Duplicate key \"type\"",
        )
        // Keys are compared after unescaping, and an escaped quote does not end a key.
        assertInvalidJson(operationJson("\"\\u0069d\": 2"), "Duplicate key \"id\"")
        assertInvalidJson(
            baseSchemaJson(extraTopLevel = "\"structs\": { \"a\\\"b\": {}, \"a\\\"b\": {} }"),
            "Duplicate key \"a\"b\"",
        )

        // The same key in sibling objects, and key-like text inside string values, are fine.
        val lookalike =
            operationJson(
                "\"description\": \"{ \\\"id\\\": 1, \\\"id\\\": 2 } \\\\\", \"category\": \"id\""
            )
        assertThat(JsonSchemaParser.validate(lookalike)).isEmpty()
        assertThat(parseJson(lookalike).operations.single().description)
            .isEqualTo("{ \"id\": 1, \"id\": 2 } \\")
    }

    @Test
    fun parseAndValidate_rejectExplicitNulls() {
        assertInvalidJson(
            operationJson("\"closedBy\": null"),
            "Unexpected null at $.operations[0].closedBy",
        )
        assertInvalidJson(
            operationJson("\"encoding\": \"sparse\", \"sparseCountType\": null"),
            "Unexpected null at $.operations[0].sparseCountType",
        )
        assertInvalidJson(
            operationJson("\"fields\": [{ \"name\": \"x\", \"type\": \"int\", \"bits\": [null] }]"),
            "Unexpected null at $.operations[0].fields[0].bits[0]",
        )
        assertInvalidJson(
            baseSchemaJson(extraTopLevel = "\"idEncoding\": null"),
            "Unexpected null at $.idEncoding",
        )
    }

    @Test
    fun parseAndValidate_rejectTokensThatAreNotJsonNumbers() {
        for (token in listOf("+5", "007", "٤٢", "1.0f", "0x10", ".5", "5.", "1e", "-", "True")) {
            assertInvalidJson(
                operationJson("\"addedVersion\": $token"),
                "Unexpected token '$token' at $.operations[0].addedVersion",
            )
        }
    }

    private fun visibilityConstantJson(value: String): String =
        baseSchemaJson(extraTopLevel = "\"visibilityConstants\": { \"V\": $value }")

    private fun longIdOffsetJson(value: String): String =
        baseSchemaJson(
            extraTopLevel =
                """
                "idEncoding": {
                  "nanPrefix": 0, "payloadMask": 0, "startId": 0, "regionMask": 0,
                  "regionSubIdMask": 0, "regionSystem": 0, "regionVariable": 0, "regionArray": 0,
                  "regionOperation": 0, "longIdOffset": $value, "ptrDereference": 0,
                  "valueMask": 0, "macroLocalStartId": 0, "macroLocalEndId": 0
                }
                """
                    .trimIndent()
        )

    @Test
    fun parseAndValidate_acceptDecimalAndHex32BitIntegers() {
        val ints =
            mapOf(
                "0" to 0,
                "-7" to -7,
                "2147483647" to Int.MAX_VALUE,
                "-2147483648" to Int.MIN_VALUE,
                "\"0x7F\"" to 0x7F,
                "\"0X7f\"" to 0x7F,
                "\"0xFFFFFFFF\"" to -1,
                "\"-0x1\"" to -1,
                "\"-0x80000000\"" to Int.MIN_VALUE,
                "\"~0xFFFF\"" to 0xFFFF.inv(),
                "\"~0x0\"" to -1,
            )
        for ((token, expected) in ints) {
            val json = visibilityConstantJson(token)
            assertThat(JsonSchemaParser.validate(json)).isEmpty()
            assertThat(parseJson(json).visibilityConstants).isEqualTo(mapOf("V" to expected))
        }
    }

    @Test
    fun parseAndValidate_acceptDecimalAndHex64BitIntegers() {
        val longs =
            mapOf(
                "9223372036854775807" to Long.MAX_VALUE,
                "-9223372036854775808" to Long.MIN_VALUE,
                "\"0x100000000\"" to 0x100000000L,
                "\"0xFFFFFFFFFFFFFFFF\"" to -1L,
                "\"-0x8000000000000000\"" to Long.MIN_VALUE,
                "\"~0xFF\"" to 0xFFL.inv(),
            )
        for ((token, expected) in longs) {
            val json = longIdOffsetJson(token)
            assertThat(JsonSchemaParser.validate(json)).isEmpty()
            assertThat(parseJson(json).idEncoding?.longIdOffset).isEqualTo(expected)
        }
    }

    @Test
    fun parseAndValidate_rejectMalformedAndOutOfRange32BitIntegers() {
        val badInts =
            listOf(
                "\"42\"",
                "\"+3\"",
                "\" 7 \"",
                "\" 0x7 \"",
                "\"~~5\"",
                "\"~5\"",
                "\"0x\"",
                "\"0x1G\"",
                "\"0x1FFFFFFFF\"",
                "\"-0x80000001\"",
                "\"--0x1\"",
                "\"\"",
                "2147483648",
                "-2147483649",
                "1.0",
                "1e2",
                "true",
            )
        for (token in badInts) {
            val json = visibilityConstantJson(token)
            assertThat(JsonSchemaParser.validate(json))
                .containsExactly(
                    "visibilityConstants: Expected 32-bit integer or hex string, " +
                        "got $token at $.visibilityConstants.V"
                )
            assertFailsWith<SerializationException> { parseJson(json) }
        }
    }

    @Test
    fun parseAndValidate_rejectMalformedAndOutOfRange64BitIntegers() {
        val badLongs =
            listOf(
                "\"42\"",
                "\"0x1FFFFFFFFFFFFFFFF\"",
                "\"-0x8000000000000001\"",
                "9223372036854775808",
                "1.0",
            )
        for (token in badLongs) {
            val json = longIdOffsetJson(token)
            assertThat(JsonSchemaParser.validate(json))
                .containsExactly(
                    "idEncoding: Expected 64-bit integer or hex string, " +
                        "got $token at $.idEncoding.longIdOffset"
                )
            assertFailsWith<SerializationException> { parseJson(json) }
        }
    }

    @Test
    fun parseAndValidate_rejectStringsAndOutOfRangePlainIntegers() {
        for (token in listOf("\"1\"", "\"0x1\"", "1.5", "2147483648")) {
            val json = operationJson("\"addedVersion\": $token")
            assertThat(JsonSchemaParser.validate(json))
                .containsExactly(
                    "Operation Sample: Expected 32-bit integer, " +
                        "got $token at $.operations[0].addedVersion"
                )
            assertFailsWith<SerializationException> { parseJson(json) }
        }
    }

    @Test
    fun parseAndValidate_rejectNonFiniteAndCoercedFloats() {
        for (token in listOf("\"0.5\"", "1e999", "true")) {
            val json =
                baseSchemaJson(
                    extraTopLevel =
                        """
                        "animationSpec": {
                          "easings": [{ "id": 1, "name": "E", "cubicControlPoints": [$token] }],
                          "flagsBits": []
                        }
                        """
                            .trimIndent()
                )
            assertThat(JsonSchemaParser.validate(json))
                .containsExactly(
                    "animationSpec: Expected finite number, got $token " +
                        "at $.animationSpec.easings[0].cubicControlPoints[0]"
                )
            assertFailsWith<SerializationException> { parseJson(json) }
        }
    }

    private fun loadSchemaJson(): JsonObject {
        val stream = javaClass.getResourceAsStream("/schema/schema.json")
        assertNotNull(stream, "Failed to locate /schema/schema.json in classpath")
        return Json.parseToJsonElement(stream.use { it.bufferedReader().readText() }).jsonObject
    }

    @OptIn(ExperimentalSerializationApi::class)
    @Test
    fun schemaJson_objectKeysMatchParser() {
        val schemaJson = loadSchemaJson()
        assertThat(SCHEMA_JSON_DTOS).isNotEmpty()
        for ((path, dto) in SCHEMA_JSON_DTOS) {
            val definition =
                path
                    .split("/")
                    .filter { it.isNotEmpty() }
                    .fold(schemaJson) { node, key ->
                        node.getValue(key).jsonObject
                    }
            assertThat(definition.getValue("properties").jsonObject.keys)
                .isEqualTo(dto.elementNames.toSet())
            assertThat(definition.getValue("additionalProperties").jsonPrimitive.boolean).isFalse()
        }
    }

    @Test
    fun schemaJson_intOrHexPatternAcceptsWhatTheParserAccepts() {
        val intOrHex = loadSchemaJson().getValue("definitions").jsonObject.getValue("intOrHex")
        val pattern = Regex(intOrHex.jsonObject.getValue("pattern").jsonPrimitive.content)
        val tokens =
            listOf("0x7F", "0X7f", "-0x1", "~0xFF", "42", "+3", " 7 ", " 0x7 ", "~~5", "~5", "0x")
        for (token in tokens + listOf("0x1G", "--0x1", "x", "")) {
            val isAccepted =
                JsonSchemaParser.validate(visibilityConstantJson("\"$token\"")).isEmpty()
            assertThat(pattern.matches(token)).isEqualTo(isAccepted)
        }
    }

    @Test
    fun mutableJsonTestHelper_editsParsedTreesInPlace() {
        val root = MutableJsonObject.parse(baseSchemaJson())
        root.put("targetApiLevel", 9).put("schemaVersion", null)
        root.getObject("types").remove("float")
        val categories = root.getArray("categories")
        categories.put(1, MutableJsonObject().put("name", "added"))
        categories.put(0, MutableJsonObject().put("name", "replaced"))
        assertFailsWith<IndexOutOfBoundsException> { categories.put(3, "too far") }

        assertThat(root.get("schemaVersion")).isNull()
        assertThat(root.getInt("targetApiLevel")).isEqualTo(9)
        assertThat(root.getObject("types").optObject("float")).isNull()
        assertThat(categories.length()).isEqualTo(2)
        assertThat(categories.getObject(0).getString("name")).isEqualTo("replaced")
        assertThat(categories.getObject(1).getString("name")).isEqualTo("added")
        assertThat(JsonSchemaParser.validate(root.toString()))
            .containsExactly("Missing required top-level property: schemaVersion")
    }

    @Test
    fun parseAndValidate_supportsHexIntegersInHeaderConstantsAndIdEncoding() {
        val json =
            baseSchemaJson(
                extraTopLevel =
                    """
                    "headerConstants": {
                      "masks": { "HEX_POS": "0x7FC00000", "HEX_NEG": "-0x1", "DEC": 42 }
                    },
                    "idEncoding": {
                      "nanPrefix": "0x7FC00000",
                      "payloadMask": "0x003FFFFF",
                      "startId": 42,
                      "regionMask": "0x00300000",
                      "regionSubIdMask": "0x000FFFFF",
                      "regionSystem": 0,
                      "regionVariable": "0x00100000",
                      "regionArray": "0x00200000",
                      "regionOperation": "0x00300000",
                      "longIdOffset": "0x100000000",
                      "ptrDereference": "0x00400000",
                      "valueMask": "0x000FFFFF",
                      "macroLocalStartId": 100,
                      "macroLocalEndId": 200
                    }
                    """
                        .trimIndent()
            )
        assertThat(JsonSchemaParser.validate(json)).isEmpty()
        val schema = parseJson(json)
        assertThat(schema.headerConstants["masks"])
            .isEqualTo(mapOf("HEX_POS" to 0x7FC00000, "HEX_NEG" to -1, "DEC" to 42))
        assertThat(schema.idEncoding?.nanPrefix).isEqualTo(0x7FC00000)
        assertThat(schema.idEncoding?.longIdOffset).isEqualTo(0x100000000L)
    }

    @Test
    fun parseAndValidate_supportsPrimitiveOmitIfAndIntegerOffset() {
        val json =
            operationJson(
                "\"fields\": [{ \"name\": \"x\", \"type\": \"float\", " +
                    "\"omitIf\": 0.0, \"offset\": 16 }]"
            )
        assertThat(JsonSchemaParser.validate(json)).isEmpty()
        val field = parseJson(json).operations.single().fields.single()
        assertThat(field.omitIf).isEqualTo("0.0")
        assertThat(field.offset).isEqualTo("16")
    }

    @Test
    fun parseAndValidate_graphicsLayerConstants() {
        val withConstants =
            baseSchemaJson(
                extraTopLevel =
                    """
                    "graphicsLayerConstants": {
                      "shape": { "RECTANGLE": 0, "CIRCLE": 1 },
                      "tileMode": { "CLAMP": 0 }
                    }
                    """
                        .trimIndent()
            )
        assertThat(JsonSchemaParser.validate(withConstants)).isEmpty()

        val schema = parseJson(withConstants)
        assertThat(schema.graphicsLayerConstants["shape"])
            .isEqualTo(mapOf("RECTANGLE" to 0, "CIRCLE" to 1))
        assertThat(schema.graphicsLayerConstants["tileMode"]).isEqualTo(mapOf("CLAMP" to 0))

        assertThat(parseJson(baseSchemaJson()).graphicsLayerConstants).isEmpty()
    }

    @Test
    fun parseAndValidate_rejectMalformedGraphicsLayerConstants() {
        val malformed =
            mapOf(
                "[1, 2]" to null,
                "{ \"notAnObject\": 42 }" to null,
                "{ \"shape\": { \"FRACTIONAL\": 1.5 } }" to
                    "1.5 at $.graphicsLayerConstants.shape.FRACTIONAL",
                "{ \"shape\": { \"STRING\": \"42\" } }" to
                    "\"42\" at $.graphicsLayerConstants.shape.STRING",
                "{ \"shape\": { \"HEX\": \"0x2A\" } }" to
                    "\"0x2A\" at $.graphicsLayerConstants.shape.HEX",
                "{ \"shape\": { \"BOOL\": true } }" to
                    "true at $.graphicsLayerConstants.shape.BOOL",
                "{ \"shape\": { \"OVERFLOW\": 3000000000 } }" to
                    "3000000000 at $.graphicsLayerConstants.shape.OVERFLOW",
            )
        for ((constants, rejected) in malformed) {
            val json = baseSchemaJson(extraTopLevel = "\"graphicsLayerConstants\": $constants")
            val error = JsonSchemaParser.validate(json).single()
            assertThat(error).startsWith("graphicsLayerConstants: ")
            if (rejected != null)
                assertThat(error).endsWith("Expected 32-bit integer, got $rejected")
            assertFailsWith<SerializationException> { parseJson(json) }
        }
    }

    @Test
    fun parseAndValidate_operationAndFieldMetadataFlags() {
        val json =
            baseSchemaJson(
                extraTopLevel =
                    """
                    "paintCommands": {
                      "SetColor": {
                        "id": 1,
                        "fields": [
                          { "name": "color", "type": "int", "mutated": true }
                        ]
                      }
                    }
                    """
                        .trimIndent(),
                operationsJson =
                    """
                    [
                      {
                        "id": 10,
                        "name": "DrawSample",
                        "category": "drawing",
                        "description": "Sample draw op",
                        "addedVersion": 6,
                        "isDrawOperation": true,
                        "isLazyDeclaration": true,
                        "fields": [
                          { "name": "flags", "type": "int", "mutated": true },
                          { "name": "plain", "type": "int" }
                        ]
                      },
                      {
                        "id": 11,
                        "name": "DefaultFlagsOp",
                        "category": "drawing",
                        "description": "Defaults",
                        "addedVersion": 6,
                        "fields": [
                          { "name": "value", "type": "int" }
                        ]
                      }
                    ]
                    """
                        .trimIndent(),
            )

        assertThat(JsonSchemaParser.validate(json)).isEmpty()

        val schema = parseJson(json)
        val drawOp = assertNotNull(schema.operationsByName["DrawSample"])
        assertThat(drawOp.isDrawOperation).isTrue()
        assertThat(drawOp.isLazyDeclaration).isTrue()
        assertThat(drawOp.fields[0].isMutated).isTrue()
        assertThat(drawOp.fields[1].isMutated).isFalse()

        val defaultOp = assertNotNull(schema.operationsByName["DefaultFlagsOp"])
        assertThat(defaultOp.isDrawOperation).isFalse()
        assertThat(defaultOp.isLazyDeclaration).isFalse()
        assertThat(defaultOp.fields[0].isMutated).isFalse()

        val paintCmd = assertNotNull(schema.paintCommands[1])
        assertThat(paintCmd.fields.single().isMutated).isTrue()
    }

    @Test
    fun parseAndValidate_rejectNonBooleanOperationAndFieldMetadataFlags() {
        val badFlags =
            baseSchemaJson(
                extraTopLevel =
                    """
                    "paintCommands": {
                      "BadPaint": {
                        "id": 1,
                        "fields": [
                          { "name": "pf", "type": "int", "mutated": "yes" }
                        ]
                      }
                    },
                    "pathEffects": {
                      "maxDashIntervals": 16,
                      "maxNestingDepth": 4,
                      "types": [
                        {
                          "id": 0,
                          "name": "BadEffect",
                          "constName": "BAD_EFFECT",
                          "fields": [
                            { "name": "ef", "type": "int", "mutated": 0 }
                          ]
                        }
                      ]
                    }
                    """
                        .trimIndent(),
                operationsJson =
                    """
                    [
                      { "id": 1, "name": "BadDrawOp", "isDrawOperation": "yes" },
                      { "id": 2, "name": "BadLazyOp", "isLazyDeclaration": 1 },
                      {
                        "id": 3,
                        "name": "BadMutatedOp",
                        "fields": [
                          { "name": "ok", "type": "int", "mutated": false },
                          { "name": "f", "type": "int", "mutated": 1 }
                        ]
                      }
                    ]
                    """
                        .trimIndent(),
            )

        assertThat(JsonSchemaParser.validate(badFlags))
            .containsExactly(
                "Operation BadDrawOp: Expected boolean, got \"yes\" " +
                    "at $.operations[0].isDrawOperation",
                "Operation BadLazyOp: Expected boolean, got 1 at $.operations[1].isLazyDeclaration",
                "Operation BadMutatedOp: Expected boolean, got 1 " +
                    "at $.operations[2].fields[1].mutated",
                "PaintCommand BadPaint: Expected boolean, got \"yes\" " +
                    "at $.paintCommands.BadPaint.fields[0].mutated",
                "pathEffects: Expected boolean, got 0 at $.pathEffects.types[0].fields[0].mutated",
            )
        assertFailsWith<SerializationException> { parseJson(badFlags) }
    }

    @Test
    fun parseAndValidate_errorPathDistinguishesDuplicateCommonLiterals() {
        val json =
            baseSchemaJson(
                operationsJson =
                    """
                    [
                      {
                        "id": 0,
                        "name": "DupTrue",
                        "isDrawOperation": true,
                        "addedVersion": true
                      },
                      {
                        "id": 1,
                        "name": "DupFalse",
                        "isDrawOperation": false,
                        "addedVersion": false
                      },
                      {
                        "id": 2,
                        "name": "DupZero",
                        "addedVersion": 0,
                        "isDrawOperation": 0
                      },
                      {
                        "id": 3,
                        "name": "DupEmpty",
                        "description": "",
                        "addedVersion": ""
                      }
                    ]
                    """
                        .trimIndent()
            )
        assertThat(JsonSchemaParser.validate(json))
            .containsExactly(
                "Operation DupTrue: Expected 32-bit integer, got true " +
                    "at $.operations[0].addedVersion",
                "Operation DupFalse: Expected 32-bit integer, got false " +
                    "at $.operations[1].addedVersion",
                "Operation DupZero: Expected boolean, got 0 at $.operations[2].isDrawOperation",
                "Operation DupEmpty: Expected 32-bit integer, got \"\" " +
                    "at $.operations[3].addedVersion",
            )
    }
}
