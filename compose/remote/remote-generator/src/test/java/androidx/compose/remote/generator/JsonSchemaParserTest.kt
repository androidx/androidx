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
import kotlinx.serialization.json.jsonArray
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

    @Test
    fun parseAndValidate_headerTagExpectedTypes() {
        val json =
            headerSchemaJson(
                """
                [
                  { "name": "DOC_WIDTH", "tag": 5, "type": "int", "description": "w" },
                  { "name": "DOC_DENSITY", "tag": 7, "type": "float", "description": "d" },
                  { "name": "DOC_TIME", "tag": 19, "type": "long", "description": "t" },
                  { "name": "DOC_DESC", "tag": 9, "type": "string", "description": "s" }
                ]
                """
                    .trimIndent(),
                """
                "headerTagExpectedTypes": {
                  "DOC_WIDTH": "INT",
                  "DOC_DENSITY": "FLOAT",
                  "DOC_TIME": "LONG",
                  "DOC_DESC": "STRING"
                }
                """
                    .trimIndent(),
            )

        assertThat(JsonSchemaParser.validate(json)).isEmpty()
        assertThat(parseJson(json).headerTagExpectedTypes)
            .isEqualTo(
                mapOf(
                    "DOC_WIDTH" to "INT",
                    "DOC_DENSITY" to "FLOAT",
                    "DOC_TIME" to "LONG",
                    "DOC_DESC" to "STRING",
                )
            )
    }

    @Test
    fun parseAndValidate_headerTagDomainsRangeAndValues() {
        val json =
            headerSchemaJson(
                """
                [
                  {
                    "name": "FEATURE_MEASURE_VERSION", "tag": 17,
                    "type": "int", "description": "m"
                  },
                  { "name": "DOC_FLAGS", "tag": 32, "type": "int", "description": "f" },
                  { "name": "DOC_FLOAT_BITS", "tag": 33, "type": "int", "description": "fb" }
                ]
                """
                    .trimIndent(),
                """
                "headerTagDomains": {
                  "FEATURE_MEASURE_VERSION": {
                    "range": "0..5",
                    "note": "policy index"
                  },
                  "DOC_FLAGS": {
                    "values": [
                      0, "0x10", "0X20", "0x80000000",
                      "-0x2", "-0x80000000", "~0xFF", "canonicalNan"
                    ]
                  },
                  "DOC_FLOAT_BITS": {
                    "floatBits": "NUMBERS"
                  }
                }
                """
                    .trimIndent(),
            )

        assertThat(JsonSchemaParser.validate(json)).isEmpty()
        val schema = parseJson(json)
        val measureDomain = assertNotNull(schema.headerTagDomains["FEATURE_MEASURE_VERSION"])
        assertThat(measureDomain.rangeStart).isEqualTo(0)
        assertThat(measureDomain.rangeEnd).isEqualTo(5)
        assertThat(measureDomain.note).isEqualTo("policy index")

        val flagsDomain = assertNotNull(schema.headerTagDomains["DOC_FLAGS"])
        assertThat(flagsDomain.values)
            .containsExactly(
                0,
                0x10,
                0x20,
                Int.MIN_VALUE,
                -2,
                Int.MIN_VALUE,
                0xFF.inv(),
                0x7FC00000,
            )
            .inOrder()
        assertThat(flagsDomain.floatBits).isNull()

        val floatBitsDomain = assertNotNull(schema.headerTagDomains["DOC_FLOAT_BITS"])
        assertThat(floatBitsDomain.floatBits).isEqualTo("NUMBERS")
    }

    private fun headerTagDomainJson(domain: String): String =
        baseSchemaJson(extraTopLevel = "\"headerTagDomains\": { \"T\": $domain }")

    @Test
    fun parseAndValidate_rejectMalformedDomainValues() {
        val badValues =
            listOf(
                "\"0x100000000\"",
                "\"0x-1\"",
                "\"0x+1\"",
                "\"-0x80000001\"",
                "\"~\"",
                "\"~canonicalNan\"",
                "\"CanonicalNan\"",
                "\"   \"",
                "\"42\"",
                "\"+3\"",
                "\" 7 \"",
                "\"~~5\"",
                "\"4294967295\"",
                "4294967295",
                "1.5",
                "true",
            )
        for (value in badValues) {
            val json = headerTagDomainJson("{ \"values\": [0, $value] }")
            assertThat(JsonSchemaParser.validate(json))
                .containsExactly(
                    "headerTagDomains['T']: Expected 32-bit integer, hex string or " +
                        "\"canonicalNan\", got $value at $.headerTagDomains.T.values[1]"
                )
            assertFailsWith<SerializationException> { parseJson(json) }
        }
    }

    @Test
    fun parseAndValidate_rejectMalformedDomainRanges() {
        val badRanges =
            listOf(
                "\"10..5\"",
                "\"0..0xFFFFFFFF\"",
                "\"0..canonicalNan\"",
                "\"0..5..10\"",
                "\"0...5\"",
                "\"..5\"",
                "\"notarange\"",
                "\"5\"",
                "\"0 .. 5\"",
                "5",
            )
        for (range in badRanges) {
            val json = headerTagDomainJson("{ \"range\": $range }")
            assertThat(JsonSchemaParser.validate(json))
                .containsExactly(
                    "headerTagDomains['T']: Expected \"start..end\" range of 32-bit integers, " +
                        "got $range at $.headerTagDomains.T.range"
                )
            assertFailsWith<SerializationException> { parseJson(json) }
        }
    }

    @Test
    fun parseAndValidate_acceptValidDomainRanges() {
        val goodRanges =
            mapOf(
                "0..0" to 0..0,
                "-3..0" to -3..0,
                "-0x80000000..0x7FFFFFFF" to Int.MIN_VALUE..Int.MAX_VALUE,
                "~0xFF..0X10" to 0xFF.inv()..0x10,
            )
        for ((range, expected) in goodRanges) {
            val json = headerTagDomainJson("{ \"range\": \"$range\" }")
            assertThat(JsonSchemaParser.validate(json)).isEmpty()
            val domain = assertNotNull(parseJson(json).headerTagDomains["T"])
            assertThat(domain.rangeStart).isEqualTo(expected.first)
            assertThat(domain.rangeEnd).isEqualTo(expected.last)
        }
    }

    @Test
    fun parseAndValidate_rejectCanonicalNanOutsideValueDomains() {
        val nanConstant =
            baseSchemaJson(extraTopLevel = "\"visibilityConstants\": { \"V\": \"canonicalNan\" }")
        assertThat(JsonSchemaParser.validate(nanConstant)).hasSize(1)
        assertFailsWith<SerializationException> { parseJson(nanConstant) }
    }

    @Test
    fun schemaValueDomain_enforcesRangeInvariants() {
        assertFailsWith<IllegalArgumentException> {
            SchemaValueDomain(rangeStart = 10, rangeEnd = 5)
        }
        assertFailsWith<IllegalArgumentException> { SchemaValueDomain(rangeStart = 1) }
        assertFailsWith<IllegalArgumentException> { SchemaValueDomain(rangeEnd = 5) }
    }

    @Test
    fun schemaIdUse_enforcesConstructorInvariants() {
        assertFailsWith<IllegalArgumentException> { SchemaIdUse(onlyIf = "") }
        assertFailsWith<IllegalArgumentException> { SchemaIdUse(onlyIf = "   ") }
        assertFailsWith<IllegalArgumentException> { SchemaIdUse(firstApiLevel = -1) }
        assertFailsWith<IllegalArgumentException> { SchemaIdUse(initialValueOpcode = -1) }
        assertFailsWith<IllegalArgumentException> { SchemaIdUse(initialValueOpcode = 256) }
        assertThat(SchemaIdUse(onlyIf = "x != 0").onlyIf).isEqualTo("x != 0")
        assertThat(SchemaIdUse(firstApiLevel = 0).firstApiLevel).isEqualTo(0)
        assertThat(SchemaIdUse(initialValueOpcode = 0).initialValueOpcode).isEqualTo(0)
        assertThat(SchemaIdUse(initialValueOpcode = 255).initialValueOpcode).isEqualTo(255)
    }

    @Test
    fun schemaFieldValidation_enforcesConstructorInvariants() {
        assertFailsWith<IllegalArgumentException> {
            SchemaFieldValidation(
                idUse = SchemaIdUse(role = "REFERENCES"),
                idUses = listOf(SchemaIdUse(role = "DEFINES")),
            )
        }
        assertFailsWith<IllegalArgumentException> { SchemaFieldValidation(minimumCount = -1) }
        assertFailsWith<IllegalArgumentException> { SchemaFieldValidation(minimumLength = -1) }
        assertThat(SchemaFieldValidation().minimumCount).isNull()
        assertThat(SchemaFieldValidation().minimumLength).isNull()
        val zero = SchemaFieldValidation(minimumCount = 0, minimumLength = 0)
        assertThat(zero.minimumCount).isEqualTo(0)
        assertThat(zero.minimumLength).isEqualTo(0)
    }

    @Test
    fun schemaValidatorBitRange_enforcesConstructorInvariants() {
        val badBitRanges =
            listOf(
                28 to 8,
                32 to 1,
                -1 to 1,
                0 to 0,
                0 to 33,
                Int.MAX_VALUE to 2,
                1 to Int.MAX_VALUE,
            )
        for ((lowBit, bitCount) in badBitRanges) {
            assertFailsWith<IllegalArgumentException>("lowBit=$lowBit bitCount=$bitCount") {
                SchemaValidatorBitRange(name = "a", lowBit = lowBit, bitCount = bitCount)
            }
        }
        assertFailsWith<IllegalArgumentException> {
            SchemaValidatorBitRange(name = " ", lowBit = 0, bitCount = 1)
        }
        val fullWordBit = SchemaValidatorBitRange(name = "all", lowBit = 0, bitCount = 32)
        assertThat(fullWordBit.lowBit).isEqualTo(0)
        assertThat(fullWordBit.bitCount).isEqualTo(32)
        val topBit = SchemaValidatorBitRange(name = "msb", lowBit = 31, bitCount = 1)
        assertThat(topBit.lowBit).isEqualTo(31)
        assertThat(topBit.bitCount).isEqualTo(1)
    }

    @Test
    fun schemaExpandedField_enforcesConstructorInvariants() {
        assertFailsWith<IllegalArgumentException> {
            SchemaExpandedField(name = "", type = "int")
        }
        assertFailsWith<IllegalArgumentException> {
            SchemaExpandedField(name = "a", type = " ")
        }
        assertFailsWith<IllegalArgumentException> {
            SchemaExpandedField(
                name = "a",
                type = "int",
                idUse = SchemaIdUse(role = "REFERENCES"),
                idUses = listOf(SchemaIdUse(role = "DEFINES")),
            )
        }
        // Mutual exclusivity between bits[].validation and validation.bits in SchemaField.init
        assertFailsWith<IllegalArgumentException> {
            SchemaField(
                name = "packed",
                type = "int",
                description = "",
                enumValues = null,
                bits =
                    listOf(
                        SchemaBitField(
                            name = "b0",
                            range = "0..3",
                            validation = SchemaBitFieldValidation(skip = true),
                        )
                    ),
                validation = SchemaFieldValidation(bits = emptyList()),
            )
        }
        assertFailsWith<IllegalArgumentException> {
            SchemaField(
                name = "packed",
                type = "int",
                description = "",
                enumValues = null,
                bits =
                    listOf(
                        SchemaBitField(
                            name = "b0",
                            range = "0..3",
                            validation = SchemaBitFieldValidation(skip = true),
                        )
                    ),
                validation =
                    SchemaFieldValidation(
                        bits =
                            listOf(SchemaValidatorBitRange(name = "b0", lowBit = 0, bitCount = 4))
                    ),
            )
        }
        // Coexistence is allowed when validation.bits is null
        val allowedCoexistence =
            SchemaField(
                name = "packed",
                type = "int",
                description = "",
                enumValues = null,
                bits =
                    listOf(
                        SchemaBitField(
                            name = "b0",
                            range = "0..3",
                            validation = SchemaBitFieldValidation(skip = true),
                        )
                    ),
                validation = SchemaFieldValidation(limit = "MAX_ITEMS"),
            )
        assertThat(allowedCoexistence.bits?.single()?.validation?.skip).isTrue()
        assertThat(allowedCoexistence.validation?.limit).isEqualTo("MAX_ITEMS")
        // Coexistence is also allowed when wire bits have no per-bit validation and
        // validation.bits replaces validator bit extraction
        val allowedWireBitsWithValidationBits =
            SchemaField(
                name = "packedOverride",
                type = "int",
                description = "",
                enumValues = null,
                bits = listOf(SchemaBitField(name = "b0", range = "0..3")),
                validation = SchemaFieldValidation(bits = emptyList()),
            )
        assertThat(allowedWireBitsWithValidationBits.bits?.single()?.validation).isNull()
        assertThat(allowedWireBitsWithValidationBits.validation?.bits).isEmpty()
    }

    /** A schema whose Header operation declares [tagsJson] as its supported tags. */
    private fun headerSchemaJson(tagsJson: String, extraTopLevel: String = ""): String =
        baseSchemaJson(
            operationsJson =
                """
                [
                  {
                    "id": 0,
                    "name": "Header",
                    "extensions": {
                      "type": "tagged",
                      "tagType": "short",
                      "supportedTags": $tagsJson
                    }
                  }
                ]
                """
                    .trimIndent(),
            extraTopLevel = extraTopLevel,
        )

    @Test
    fun validate_crossChecksHeaderTagExpectedTypesAndDomains() {
        val tags =
            """
            [
              { "name": "DOC_WIDTH", "tag": 5, "type": "int" },
              { "name": "DOC_DENSITY", "tag": 7, "type": "float" }
            ]
            """
                .trimIndent()
        val badHeaderSchema =
            headerSchemaJson(
                tags,
                """
                "headerTagExpectedTypes": {
                  "DOC_X": "BOOLEAN",
                  "UNKNOWN_TAG": "INT",
                  "DOC_WIDTH": "FLOAT",
                  "DOC_DENSITY": "FLOAT"
                },
                "headerTagDomains": {
                  "UNKNOWN_TAG": { "floatBits": "bogus" },
                  "DOC_DENSITY": { "range": "0..5" },
                  "DOC_WIDTH": { "floatBits": "VARIABLES" }
                }
                """
                    .trimIndent(),
            )
        assertThat(JsonSchemaParser.validate(badHeaderSchema))
            .containsExactly(
                "headerTagExpectedTypes['DOC_X'] has invalid type 'BOOLEAN'",
                "headerTagExpectedTypes['UNKNOWN_TAG'] does not match any " +
                    "Header.extensions.supportedTags entry",
                "headerTagExpectedTypes['DOC_WIDTH'] ('FLOAT') disagrees with " +
                    "Header.extensions.supportedTags type 'INT'",
                "headerTagDomains['UNKNOWN_TAG'] does not match any " +
                    "Header.extensions.supportedTags entry",
                "headerTagDomains['UNKNOWN_TAG'] domain has invalid floatBits 'bogus'",
                "headerTagDomains['DOC_DENSITY'] targets non-INT header tag (type 'FLOAT')",
            )
            .inOrder()
    }

    @Test
    fun validate_rejectsHeaderTagReferencesWhenSupportedTagsEmpty() {
        val references =
            """
            "headerTagExpectedTypes": { "GHOST": "INT" },
            "headerTagDomains": { "GHOST": { "range": "0..1" } }
            """
                .trimIndent()
        assertThat(JsonSchemaParser.validate(headerSchemaJson("[]", references)))
            .containsExactly(
                "headerTagExpectedTypes['GHOST'] does not match any " +
                    "Header.extensions.supportedTags entry",
                "headerTagDomains['GHOST'] does not match any " +
                    "Header.extensions.supportedTags entry",
            )
    }

    @Test
    fun validate_skipsHeaderTagCrossCheckWhenHeaderOrSupportedTagsAbsent() {
        val references =
            """
            "headerTagExpectedTypes": { "GHOST": "INT" },
            "headerTagDomains": { "GHOST": { "range": "0..1" } }
            """
                .trimIndent()
        assertThat(JsonSchemaParser.validate(baseSchemaJson(extraTopLevel = references))).isEmpty()
        val headerWithoutTags =
            baseSchemaJson(
                operationsJson = """[{ "id": 0, "name": "Header", "extensions": {} }]""",
                extraTopLevel = references,
            )
        assertThat(JsonSchemaParser.validate(headerWithoutTags)).isEmpty()
    }

    @Test
    fun parseAndValidate_rejectMalformedHeaderTagSections() {
        val malformed =
            mapOf(
                "\"headerTagExpectedTypes\": []" to "headerTagExpectedTypes: ",
                "\"headerTagExpectedTypes\": { \"T\": 123 }" to "headerTagExpectedTypes: ",
                "\"headerTagExpectedTypes\": { \"T\": [\"INT\"] }" to "headerTagExpectedTypes: ",
                "\"headerTagDomains\": []" to "headerTagDomains: ",
                "\"headerTagDomains\": { \"T\": \"not_an_object\" }" to "headerTagDomains['T']: ",
                "\"headerTagDomains\": { \"T\": { \"typo\": 1 } }" to "headerTagDomains['T']: ",
                "\"headerTagDomains\": { \"T\": { \"values\": 1 } }" to "headerTagDomains['T']: ",
                "\"headerTagDomains\": { \"T\": { \"floatBits\": 4 } }" to
                    "headerTagDomains['T']: ",
                "\"headerTagDomains\": { \"T\": { \"note\": 123 } }" to "headerTagDomains['T']: ",
            )
        for ((section, errorPrefix) in malformed) {
            val json = baseSchemaJson(extraTopLevel = section)
            assertThat(JsonSchemaParser.validate(json).single()).startsWith(errorPrefix)
            assertFailsWith<SerializationException> { parseJson(json) }
        }
    }

    @Test
    fun validate_malformedHeaderTagDomainDoesNotHideNeighborChecks() {
        val mixed =
            baseSchemaJson(
                extraTopLevel =
                    """
                    "headerTagDomains": {
                      "BAD": { "typo": 1 },
                      "ALSO_BAD": { "floatBits": "bogus" }
                    }
                    """
                        .trimIndent()
            )
        val mixedErrors = JsonSchemaParser.validate(mixed)
        assertThat(mixedErrors).hasSize(2)
        assertThat(mixedErrors[0]).startsWith("headerTagDomains['BAD']: ")
        assertThat(mixedErrors[1])
            .isEqualTo("headerTagDomains['ALSO_BAD'] domain has invalid floatBits 'bogus'")
    }

    @Test
    fun parseAndValidate_headerTagWithoutTypeDefaultsToInt() {
        val json =
            headerSchemaJson(
                """
                [
                  { "name": "IMPLICIT_INT_TAG", "tag": 1 },
                  { "name": "BLANK_TYPE_TAG", "tag": 2, "type": "   " },
                  { "name": "FLOAT_TAG", "tag": 3, "type": "Float" }
                ]
                """
                    .trimIndent(),
                """
                "headerTagExpectedTypes": {
                  "IMPLICIT_INT_TAG": "INT",
                  "BLANK_TYPE_TAG": "INT",
                  "FLOAT_TAG": "FLOAT"
                },
                "headerTagDomains": {
                  "IMPLICIT_INT_TAG": { "range": "0..1" },
                  "BLANK_TYPE_TAG": { "range": "0..1" }
                }
                """
                    .trimIndent(),
            )
        assertThat(JsonSchemaParser.validate(json)).isEmpty()
        val tags = assertNotNull(parseJson(json).operationsByName["Header"]?.extensions)
        assertThat(tags.supportedTags.map { it.type })
            .containsExactly("int", "int", "Float")
            .inOrder()
    }

    @Test
    fun validate_implicitIntHeaderTagDisagreeingWithExpectedType() {
        val disagreeing =
            headerSchemaJson(
                """[{ "name": "IMPLICIT_INT_TAG", "tag": 1 }]""",
                """
                "headerTagExpectedTypes": { "IMPLICIT_INT_TAG": "FLOAT" }
                """
                    .trimIndent(),
            )
        assertThat(JsonSchemaParser.validate(disagreeing))
            .containsExactly(
                "headerTagExpectedTypes['IMPLICIT_INT_TAG'] ('FLOAT') disagrees with " +
                    "Header.extensions.supportedTags type 'INT'"
            )
    }

    @Test
    fun parseAndValidate_rejectMalformedHeaderExtensions() {
        val malformedExtensions =
            listOf(
                "\"not_an_object\"",
                "{ \"supportedTags\": \"not_an_array\" }",
                "{ \"supportedTags\": [\"not_an_object\"] }",
                "{ \"supportedTags\": [{ \"name\": \"T\" }] }",
                "{ \"supportedTags\": [{ \"tag\": 1 }] }",
                "{ \"supportedTags\": [{ \"name\": \"T\", \"tag\": \"x\" }] }",
                "{ \"supportedTags\": [{ \"name\": 42, \"tag\": 1 }] }",
                "{ \"supportedTags\": [{ \"name\": \"T\", \"tag\": 1, \"type\": 7 }] }",
                "{ \"supportedTags\": [{ \"name\": \"T\", \"tag\": 1, \"description\": 7 }] }",
                "{ \"supportedTags\": [{ \"name\": \"T\", \"tag\": 1, \"bogus\": true }] }",
                "{ \"tagType\": 5 }",
                "{ \"type\": 5 }",
                "{ \"bogus\": true }",
            )
        // The Header operation gets no special treatment: the same input fails on any operation,
        // and it fails in the parser as well as in the validator.
        for (opName in listOf("Header", "Other")) {
            for (extensions in malformedExtensions) {
                val json =
                    baseSchemaJson(
                        operationsJson =
                            """[{ "id": 0, "name": "$opName", "extensions": $extensions }]"""
                    )
                assertThat(JsonSchemaParser.validate(json).single())
                    .startsWith("Operation $opName: ")
                assertFailsWith<SerializationException> { parseJson(json) }
            }
        }
    }

    @Test
    fun validate_checksHeaderSupportedTagNamesTypesAndIds() {
        val json =
            headerSchemaJson(
                """
                [
                  { "name": "   ", "tag": 2, "type": "int" },
                  { "name": "UNSUPPORTED", "tag": 4, "type": "boolean" },
                  { "name": "DOC_WIDTH", "tag": 5, "type": "int" },
                  { "name": "DOC_WIDTH", "tag": 6, "type": "float" },
                  { "name": "DOC_DUP_ID", "tag": 5, "type": "int" }
                ]
                """
                    .trimIndent(),
                """
                "headerTagExpectedTypes": { "DOC_WIDTH": "INT", "UNSUPPORTED": "INT" },
                "headerTagDomains": { "UNSUPPORTED": { "range": "0..1" } }
                """
                    .trimIndent(),
            )
        assertThat(JsonSchemaParser.validate(json))
            .containsExactly(
                "Header.extensions.supportedTags[0] must specify a non-blank name",
                "Header supportedTag 'UNSUPPORTED' has invalid type 'boolean'",
                "Duplicate Header.extensions.supportedTags name: 'DOC_WIDTH'",
                "Duplicate Header.extensions.supportedTags ID: 5 (DOC_DUP_ID)",
            )
            .inOrder()
    }

    @Test
    fun validate_rejectsEmptyAndConflictingValueDomains() {
        val json =
            headerSchemaJson(
                """
                [
                  { "name": "EMPTY", "tag": 1, "type": "int" },
                  { "name": "NOTE_ONLY", "tag": 2, "type": "int" },
                  { "name": "RANGE_AND_BITS", "tag": 3, "type": "int" },
                  { "name": "VALUES_AND_BITS", "tag": 4, "type": "int" }
                ]
                """
                    .trimIndent(),
                """
                "headerTagDomains": {
                  "EMPTY": {},
                  "NOTE_ONLY": { "note": "only a note" },
                  "RANGE_AND_BITS": { "range": "0..5", "floatBits": "NUMBERS" },
                  "VALUES_AND_BITS": { "values": [1, 2], "floatBits": "VARIABLES" }
                }
                """
                    .trimIndent(),
            )
        assertThat(JsonSchemaParser.validate(json))
            .containsExactly(
                "headerTagDomains['EMPTY'] domain must specify range, values, or floatBits",
                "headerTagDomains['NOTE_ONLY'] domain must specify range, values, or floatBits",
                "headerTagDomains['RANGE_AND_BITS'] domain cannot combine floatBits " +
                    "with range or values",
                "headerTagDomains['VALUES_AND_BITS'] domain cannot combine floatBits " +
                    "with range or values",
            )
            .inOrder()
    }

    /** A schema with one operation `Op` whose single field `f` carries [validation]. */
    private fun fieldValidationJson(validation: String, extraOperations: String = ""): String =
        baseSchemaJson(
            operationsJson =
                """
                [
                  {
                    "id": 1,
                    "name": "Op",
                    "fields": [{ "name": "f", "type": "int", "validation": $validation }]
                  }$extraOperations
                ]
                """
                    .trimIndent()
        )

    private fun parseFieldValidation(validation: String): SchemaFieldValidation =
        assertNotNull(
            parseJson(fieldValidationJson(validation)).operations.first().fields.single().validation
        )

    @Test
    fun parseAndValidate_fieldIdUseFullProperties() {
        val full =
            """
            {
              "idUse": {
                "role": "REFERENCES",
                "kind": "FLOAT",
                "absentValues": [-1, "0xFFFFFFFF", "-0x2", "canonicalNan"],
                "scope": "CONTAINER",
                "isDereferenced": true,
                "createsIfAbsent": true,
                "encoding": "NAN_FLOAT",
                "onlyIf": "mode != 0",
                "firstApiLevel": 7,
                "initialValueOpcode": "0x2A"
              }
            }
            """
                .trimIndent()
        // The opcode refers to an operation that is declared after the one using it.
        val laterOperation = """, { "id": 42, "name": "Later" }"""
        assertThat(JsonSchemaParser.validate(fieldValidationJson(full, laterOperation))).isEmpty()
        val idUse = assertNotNull(parseFieldValidation(full).idUse)
        assertThat(idUse.role).isEqualTo("REFERENCES")
        assertThat(idUse.kind).isEqualTo("FLOAT")
        assertThat(idUse.absentValues).containsExactly(-1, -1, -2, 0x7FC00000).inOrder()
        assertThat(idUse.scope).isEqualTo("CONTAINER")
        assertThat(idUse.isDereferenced).isTrue()
        assertThat(idUse.createsIfAbsent).isTrue()
        assertThat(idUse.encoding).isEqualTo("NAN_FLOAT")
        assertThat(idUse.onlyIf).isEqualTo("mode != 0")
        assertThat(idUse.firstApiLevel).isEqualTo(7)
        assertThat(idUse.initialValueOpcode).isEqualTo(0x2A)
    }

    @Test
    fun parseAndValidate_fieldIdUseDefaults() {
        val defaults = assertNotNull(parseFieldValidation("""{ "idUse": {} }""").idUse)
        assertThat(defaults.role).isNull()
        assertThat(defaults.kind).isNull()
        assertThat(defaults.absentValues).isEmpty()
        assertThat(defaults.scope).isNull()
        assertThat(defaults.isDereferenced).isFalse()
        assertThat(defaults.createsIfAbsent).isFalse()
        assertThat(defaults.encoding).isNull()
        assertThat(defaults.onlyIf).isNull()
        assertThat(defaults.firstApiLevel).isEqualTo(0)
        assertThat(defaults.initialValueOpcode).isNull()
    }

    @Test
    fun parseAndValidate_fieldIdUsesList() {
        val list =
            """
            {
              "idUses": [
                { "role": "REFERENCES", "kind": "FLOAT" },
                { "role": "MUTATES", "kind": "ANY" }
              ]
            }
            """
                .trimIndent()
        assertThat(JsonSchemaParser.validate(fieldValidationJson(list))).isEmpty()
        val listed = parseFieldValidation(list)
        assertThat(listed.idUse).isNull()
        assertThat(listed.idUses.map { it.role }).containsExactly("REFERENCES", "MUTATES").inOrder()
    }

    @Test
    fun parseAndValidate_emptyAndAbsentFieldValidation() {
        val empty = parseFieldValidation("{}")
        assertThat(empty.idUse).isNull()
        assertThat(empty.idUses).isEmpty()
        val plainField =
            """[{ "id": 1, "name": "Op", "fields": [{ "name": "f", "type": "int" }] }]"""
        val plainSchema = parseJson(baseSchemaJson(operationsJson = plainField))
        assertThat(plainSchema.operations.single().fields.single().validation).isNull()
    }

    @Test
    fun validate_rejectsInvalidIdUseVocabulariesInStructsAndOperations() {
        val json =
            baseSchemaJson(
                extraTopLevel =
                    """
                    "structs": {
                      "S": {
                        "fields": [
                          {
                            "name": "s",
                            "type": "int",
                            "validation": { "idUse": { "role": "OWNS", "initialValueOpcode": 2 } }
                          }
                        ]
                      }
                    }
                    """
                        .trimIndent(),
                operationsJson =
                    """
                    [
                      {
                        "id": 1,
                        "name": "Op",
                        "fields": [
                          {
                            "name": "vocabulary",
                            "type": "int",
                            "validation": {
                              "idUse": {
                                "role": "defines",
                                "kind": "NUMBER",
                                "scope": "GLOBAL",
                                "encoding": "FLOAT"
                              }
                            }
                          }
                        ]
                      },
                      { "id": 2, "name": "Later" }
                    ]
                    """
                        .trimIndent(),
            )
        assertThat(JsonSchemaParser.validate(json))
            .containsExactly(
                "Struct S field s validation idUse has invalid role 'OWNS'",
                "Operation Op field vocabulary validation idUse has invalid role 'defines'",
                "Operation Op field vocabulary validation idUse has invalid kind 'NUMBER'",
                "Operation Op field vocabulary validation idUse has invalid scope 'GLOBAL'",
                "Operation Op field vocabulary validation idUse has invalid encoding 'FLOAT'",
            )
            .inOrder()
    }

    @Test
    fun validate_rejectsInvalidIdUseOnlyIfFirstApiLevelAndOpcodes() {
        val validation =
            """
            {
              "idUses": [
                { "onlyIf": " ", "firstApiLevel": -1, "initialValueOpcode": -1 },
                { "initialValueOpcode": 256 },
                { "initialValueOpcode": 99 },
                { "initialValueOpcode": 2 }
              ]
            }
            """
                .trimIndent()
        val laterOp = """, { "id": 2, "name": "Later" }"""
        assertThat(JsonSchemaParser.validate(fieldValidationJson(validation, laterOp)))
            .containsExactly(
                "Operation Op field f validation.idUses[0] idUse.onlyIf must not be blank",
                "Operation Op field f validation.idUses[0] idUse.firstApiLevel " +
                    "must be a non-negative integer",
                "Operation Op field f validation.idUses[0] idUse.initialValueOpcode -1 " +
                    "is out of valid opcode range 0..255",
                "Operation Op field f validation.idUses[1] idUse.initialValueOpcode 256 " +
                    "is out of valid opcode range 0..255",
                "Operation Op field f validation.idUses[2] idUse.initialValueOpcode 99 " +
                    "does not match any declared operation ID",
            )
            .inOrder()
    }

    @Test
    fun validate_rejectsSimultaneousIdUseAndIdUsesOrEmptyIdUses() {
        val json =
            baseSchemaJson(
                operationsJson =
                    """
                    [
                      {
                        "id": 1,
                        "name": "Op",
                        "fields": [
                          {
                            "name": "both",
                            "type": "int",
                            "validation": { "idUse": {}, "idUses": [{ "role": "NOPE" }] }
                          },
                          { "name": "empty", "type": "int", "validation": { "idUses": [] } }
                        ]
                      }
                    ]
                    """
                        .trimIndent()
            )
        assertThat(JsonSchemaParser.validate(json))
            .containsExactly(
                "Operation Op field both validation must not specify both idUse and idUses",
                "Operation Op field both validation.idUses[0] idUse has invalid role 'NOPE'",
                "Operation Op field empty validation.idUses must not be empty",
            )
            .inOrder()
    }

    @Test
    fun parseAndValidate_rejectModelInvalidIdUseCombinations() {
        val rejectedByParser =
            listOf(
                """{ "idUse": { "onlyIf": " " } }""",
                """{ "idUse": { "firstApiLevel": -1 } }""",
                """{ "idUse": { "initialValueOpcode": -1 } }""",
                """{ "idUse": { "initialValueOpcode": 256 } }""",
                """{ "idUse": {}, "idUses": [{}] }""",
                """{ "idUses": [] }""",
            )
        for (validation in rejectedByParser) {
            assertThat(JsonSchemaParser.validate(fieldValidationJson(validation))).isNotEmpty()
            assertFailsWith<IllegalArgumentException>("Expected failure for $validation") {
                parseJson(fieldValidationJson(validation))
            }
        }
    }

    @Test
    fun parseAndValidate_rejectMalformedIdUse() {
        val malformed =
            listOf(
                """{ "idUse": "not_an_object" }""",
                """{ "idUses": "not_an_array" }""",
                """{ "idUses": [123] }""",
                """{ "idUse": { "typo": 1 } }""",
                """{ "idUse": { "role": 1 } }""",
                """{ "idUse": { "kind": 2 } }""",
                """{ "idUse": { "scope": 3 } }""",
                """{ "idUse": { "encoding": 4 } }""",
                """{ "idUse": { "onlyIf": 123 } }""",
                """{ "idUse": { "isDereferenced": "yes" } }""",
                """{ "idUse": { "createsIfAbsent": 0 } }""",
                """{ "idUse": { "absentValues": "not_an_array" } }""",
                """{ "idUse": { "absentValues": ["0x100000000"] } }""",
                """{ "idUse": { "firstApiLevel": 1.5 } }""",
                """{ "idUse": { "initialValueOpcode": "canonicalNan" } }""",
                """{ "idUse": { "initialValueOpcode": "0x100000000" } }""",
                """{ "typo": {} }""",
                """"not_an_object"""",
            )
        for (validation in malformed) {
            val json = fieldValidationJson(validation)
            assertThat(JsonSchemaParser.validate(json).single()).startsWith("Operation Op: ")
            assertFailsWith<SerializationException>("Expected failure for $validation") {
                parseJson(json)
            }
        }
    }

    @Test
    fun parseAndValidate_fieldValidationScalarOverridesAndDomains() {
        val validation =
            """
            {
              "wireType": "float_or_id",
              "readerIdCall": "READ_ID",
              "limit": "MAX_ITEMS",
              "nestedContent": "PAINT_BUNDLE",
              "domain": { "range": "-10..10" },
              "requiredValues": { "values": [1, 2] },
              "reservedMask": "~0xFF",
              "signedLength": true,
              "minimumCount": 2,
              "minimumLength": 4,
              "tooShortNote": "needs header"
            }
            """
                .trimIndent()
        assertThat(JsonSchemaParser.validate(fieldValidationJson(validation))).isEmpty()

        val fVal = parseFieldValidation(validation)
        assertThat(fVal.wireType).isEqualTo("float_or_id")
        assertThat(fVal.readerIdCall).isEqualTo("READ_ID")
        assertThat(fVal.limit).isEqualTo("MAX_ITEMS")
        assertThat(fVal.nestedContent).isEqualTo("PAINT_BUNDLE")
        assertThat(fVal.domain?.rangeStart).isEqualTo(-10)
        assertThat(fVal.domain?.rangeEnd).isEqualTo(10)
        assertThat(fVal.requiredValues?.values).containsExactly(1, 2).inOrder()
        assertThat(fVal.reservedMask).isEqualTo(0xFF.inv())
        assertThat(fVal.signedLength).isTrue()
        assertThat(fVal.minimumCount).isEqualTo(2)
        assertThat(fVal.minimumLength).isEqualTo(4)
        assertThat(fVal.tooShortNote).isEqualTo("needs header")
    }

    @Test
    fun parseAndValidate_fieldValidationPaintOperationIdMetadata() {
        val validation =
            """
            {
              "paintOperationIdKind": "SHADER",
              "paintOperationIdDereferenced": true,
              "paintOperationIdAlsoDereferencedBy": "PaintData",
              "paintOperationIdMutates": true,
              "paintOperationIdAbsent": "canonicalNan"
            }
            """
                .trimIndent()
        assertThat(JsonSchemaParser.validate(fieldValidationJson(validation))).isEmpty()

        val fVal = parseFieldValidation(validation)
        assertThat(fVal.paintOperationIdKind).isEqualTo("SHADER")
        assertThat(fVal.paintOperationIdDereferenced).isTrue()
        assertThat(fVal.paintOperationIdAlsoDereferencedBy).isEqualTo("PaintData")
        assertThat(fVal.paintOperationIdMutates).isTrue()
        assertThat(fVal.paintOperationIdAbsent).isEqualTo(0x7FC00000)
    }

    @Test
    fun parseAndValidate_fieldValidationBitRanges() {
        val validation =
            """
            {
              "bits": [
                {
                  "name": "hi",
                  "lowBit": 16,
                  "bitCount": 16,
                  "isSigned": true,
                  "idUse": { "role": "REFERENCES", "kind": "ANY" },
                  "domain": { "range": "-32768..32767" }
                }
              ]
            }
            """
                .trimIndent()
        assertThat(JsonSchemaParser.validate(fieldValidationJson(validation))).isEmpty()

        val bitRange = assertNotNull(parseFieldValidation(validation).bits?.single())
        assertThat(bitRange.name).isEqualTo("hi")
        assertThat(bitRange.lowBit).isEqualTo(16)
        assertThat(bitRange.bitCount).isEqualTo(16)
        assertThat(bitRange.isSigned).isTrue()
        assertThat(bitRange.idUse?.role).isEqualTo("REFERENCES")
        assertThat(bitRange.idUse?.kind).isEqualTo("ANY")
        assertThat(bitRange.domain?.rangeStart).isEqualTo(-32768)
        assertThat(bitRange.domain?.rangeEnd).isEqualTo(32767)
    }

    @Test
    fun parseAndValidate_fieldValidationExpandedFields() {
        val validation =
            """
            {
              "expandedFields": [
                {
                  "name": "subVal",
                  "type": "float",
                  "presentIf": "flags != 0",
                  "readerIdCall": "NONE",
                  "idUse": { "role": "REFERENCES", "kind": "FLOAT" },
                  "domain": { "values": [0, 1] },
                  "limit": "MAX_SUB"
                },
                {
                  "name": "subMulti",
                  "type": "int",
                  "idUses": [
                    { "role": "DEFINES", "kind": "INTEGER" },
                    { "role": "MUTATES", "kind": "FLOAT" }
                  ]
                }
              ]
            }
            """
                .trimIndent()
        assertThat(JsonSchemaParser.validate(fieldValidationJson(validation))).isEmpty()

        val expandedList = assertNotNull(parseFieldValidation(validation).expandedFields)
        assertThat(expandedList).hasSize(2)
        val expanded = expandedList[0]
        assertThat(expanded.name).isEqualTo("subVal")
        assertThat(expanded.type).isEqualTo("float")
        assertThat(expanded.presentIf).isEqualTo("flags != 0")
        assertThat(expanded.readerIdCall).isEqualTo("NONE")
        assertThat(expanded.idUse?.kind).isEqualTo("FLOAT")
        assertThat(expanded.idUses).isEmpty()
        assertThat(expanded.domain?.values).containsExactly(0, 1).inOrder()
        assertThat(expanded.limit).isEqualTo("MAX_SUB")

        val expandedMulti = expandedList[1]
        assertThat(expandedMulti.name).isEqualTo("subMulti")
        assertThat(expandedMulti.idUse).isNull()
        assertThat(expandedMulti.idUses.map { it.role to it.kind })
            .containsExactly("DEFINES" to "INTEGER", "MUTATES" to "FLOAT")
            .inOrder()
    }

    @Test
    fun parseAndValidate_fieldValidationExplicitZeroVsOmittedMinimums() {
        val explicitZero =
            """
            {
              "minimumCount": 0,
              "minimumLength": 0,
              "bits": [],
              "expandedFields": []
            }
            """
                .trimIndent()
        assertThat(JsonSchemaParser.validate(fieldValidationJson(explicitZero))).isEmpty()
        val explicitZeroVal = parseFieldValidation(explicitZero)
        assertThat(explicitZeroVal.minimumCount).isEqualTo(0)
        assertThat(explicitZeroVal.minimumLength).isEqualTo(0)
        assertThat(explicitZeroVal.bits).isEmpty()
        assertThat(explicitZeroVal.expandedFields).isEmpty()

        val omittedVal = parseFieldValidation("{}")
        assertThat(omittedVal.minimumCount).isNull()
        assertThat(omittedVal.minimumLength).isNull()
        assertThat(omittedVal.bits).isNull()
        assertThat(omittedVal.expandedFields).isNull()
    }

    @Test
    fun validate_checksFieldValidationScalarVocabulariesAndBounds() {
        val validation =
            """
            {
              "limit": " ",
              "tooShortNote": "",
              "wireType": "nope",
              "readerIdCall": "PEEK_ID",
              "nestedContent": "BLOB",
              "minimumCount": -1,
              "minimumLength": -2,
              "domain": { "floatBits": "ALL" },
              "requiredValues": { "floatBits": "SOME" },
              "paintOperationIdKind": "CANVAS",
              "paintOperationIdAlsoDereferencedBy": " "
            }
            """
                .trimIndent()
        val prefix = "Operation Op field f validation"
        assertThat(JsonSchemaParser.validate(fieldValidationJson(validation)))
            .containsExactly(
                "$prefix.limit must not be blank",
                "$prefix.tooShortNote must not be blank",
                "$prefix has undeclared wireType 'nope'",
                "$prefix has invalid readerIdCall 'PEEK_ID'",
                "$prefix has invalid nestedContent 'BLOB'",
                "$prefix.minimumCount must be a non-negative integer",
                "$prefix.minimumLength must be a non-negative integer",
                "$prefix.domain domain has invalid floatBits 'ALL'",
                "$prefix.requiredValues domain has invalid floatBits 'SOME'",
                "$prefix.paintOperationIdAlsoDereferencedBy must not be blank",
                "$prefix has invalid paintOperationIdKind 'CANVAS'",
            )
            .inOrder()
    }

    @Test
    fun validate_rejectsOrphanPaintOperationIdAttributes() {
        val validation =
            """
            {
              "paintOperationIdDereferenced": false,
              "paintOperationIdAlsoDereferencedBy": "PaintData",
              "paintOperationIdMutates": true,
              "paintOperationIdAbsent": 0
            }
            """
                .trimIndent()
        val prefix = "Operation Op field f validation"
        assertThat(JsonSchemaParser.validate(fieldValidationJson(validation)))
            .containsExactly(
                "$prefix.paintOperationIdDereferenced requires paintOperationIdKind",
                "$prefix.paintOperationIdAlsoDereferencedBy requires paintOperationIdKind",
                "$prefix.paintOperationIdMutates requires paintOperationIdKind",
                "$prefix.paintOperationIdAbsent requires paintOperationIdKind",
            )
            .inOrder()
    }

    @Test
    fun validate_checksFieldValidationBitRangeBoundsAndSemantics() {
        val validation =
            """
            {
              "bits": [
                { "name": " ", "lowBit": 0, "bitCount": 32 },
                { "name": "a", "lowBit": -1, "bitCount": 1 },
                { "name": "b", "lowBit": 28, "bitCount": 8 },
                { "name": "c", "lowBit": 32, "bitCount": 1 },
                { "name": "d", "lowBit": 0, "bitCount": 0 },
                { "name": "e", "lowBit": 2147483647, "bitCount": 2 },
                { "name": "f", "lowBit": 31, "bitCount": 1, "idUse": {} },
                {
                  "name": "g",
                  "lowBit": 0,
                  "bitCount": 1,
                  "idUse": { "role": "NONE", "kind": "NOPE" },
                  "domain": { "floatBits": "ALL" }
                }
              ]
            }
            """
                .trimIndent()
        val bits = "Operation Op field f validation.bits"
        assertThat(JsonSchemaParser.validate(fieldValidationJson(validation)))
            .containsExactly(
                "$bits[0] must specify a non-blank name",
                "$bits[1] has invalid lowBit=-1 bitCount=1",
                "$bits[2] has invalid lowBit=28 bitCount=8",
                "$bits[3] has invalid lowBit=32 bitCount=1",
                "$bits[4] has invalid lowBit=0 bitCount=0",
                "$bits[5] has invalid lowBit=2147483647 bitCount=2",
                "$bits[6] idUse must specify role",
                "$bits[7] idUse has invalid kind 'NOPE'",
                "$bits[7] domain has invalid floatBits 'ALL'",
            )
            .inOrder()
    }

    @Test
    fun validate_checksFieldValidationExpandedFieldSemantics() {
        val validation =
            """
            {
              "expandedFields": [
                { "name": " ", "type": "int" },
                { "name": "a", "type": "nope" },
                { "name": "b", "type": " " },
                {
                  "name": "c",
                  "type": "int",
                  "presentIf": " ",
                  "limit": "",
                  "readerIdCall": "PEEK_ID",
                  "idUse": { "kind": "FLOAT" },
                  "domain": { "floatBits": "ALL" }
                },
                {
                  "name": "d",
                  "type": "int",
                  "idUse": { "role": "DEFINES" },
                  "idUses": [{}]
                },
                { "name": "e", "type": "int", "idUses": [] }
              ]
            }
            """
                .trimIndent()
        val expanded = "Operation Op field f validation.expandedFields"
        assertThat(JsonSchemaParser.validate(fieldValidationJson(validation)))
            .containsExactly(
                "$expanded[0] must specify a non-blank name",
                "$expanded[1] has undeclared type 'nope'",
                "$expanded[2] has undeclared type ' '",
                "$expanded[3].presentIf must not be blank",
                "$expanded[3].limit must not be blank",
                "$expanded[3] has invalid readerIdCall 'PEEK_ID'",
                "$expanded[3] idUse must specify role",
                "$expanded[3] domain has invalid floatBits 'ALL'",
                "$expanded[4] must not specify both idUse and idUses",
                "$expanded[4].idUses[0] idUse must specify role",
                "$expanded[5].idUses must not be empty",
            )
            .inOrder()
    }

    @Test
    fun parse_rejectsFieldValidationTheModelRefuses() {
        val rejected =
            listOf(
                """{ "minimumCount": -1 }""",
                """{ "minimumLength": -1 }""",
                """{ "bits": [{ "name": " ", "lowBit": 0, "bitCount": 1 }] }""",
                """{ "bits": [{ "name": "a", "lowBit": 28, "bitCount": 8 }] }""",
                """{ "bits": [{ "name": "a", "lowBit": 2147483647, "bitCount": 2 }] }""",
                """{ "bits": [{ "name": "a", "lowBit": 0, "bitCount": 0 }] }""",
                """{ "expandedFields": [{ "name": " ", "type": "int" }] }""",
                """{ "expandedFields": [{ "name": "a", "type": " " }] }""",
                """{ "expandedFields": [{ "name": "a", "type": "int", "idUses": [] }] }""",
                """
                { "expandedFields": [{ "name": "a", "type": "int", "idUse": {}, "idUses": [{}] }] }
                """
                    .trimIndent(),
            )
        for (validation in rejected) {
            val json = fieldValidationJson(validation)
            assertThat(JsonSchemaParser.validate(json)).isNotEmpty()
            assertFailsWith<IllegalArgumentException>("Expected failure for $validation") {
                parseJson(json)
            }
        }
    }

    @Test
    fun parseAndValidate_rejectMalformedFieldValidation() {
        val malformed =
            listOf(
                """{ "wireType": 1 }""",
                """{ "readerIdCall": 2 }""",
                """{ "limit": 3 }""",
                """{ "nestedContent": 4 }""",
                """{ "domain": "0..1" }""",
                """{ "domain": { "range": "5..1" } }""",
                """{ "requiredValues": [1] }""",
                """{ "reservedMask": "42" }""",
                """{ "reservedMask": 4294967295 }""",
                """{ "reservedMask": "canonicalNan" }""",
                """{ "reservedMask": "~~0xFF" }""",
                """{ "signedLength": "yes" }""",
                """{ "minimumCount": "1" }""",
                """{ "minimumCount": 1.5 }""",
                """{ "minimumLength": true }""",
                """{ "tooShortNote": 5 }""",
                """{ "bits": {} }""",
                """{ "bits": [5] }""",
                """{ "bits": [{ "lowBit": 0, "bitCount": 1 }] }""",
                """{ "bits": [{ "name": "a", "lowBit": "0", "bitCount": 1 }] }""",
                """{ "bits": [{ "name": "a", "lowBit": 0, "bitCount": 1, "isSigned": 1 }] }""",
                """{ "bits": [{ "name": "a", "lowBit": 0, "bitCount": 1, "typo": 1 }] }""",
                """{ "expandedFields": "x" }""",
                """{ "expandedFields": [{ "name": "a" }] }""",
                """{ "expandedFields": [{ "name": "a", "type": "int", "typo": 1 }] }""",
                """{ "paintOperationIdKind": 5 }""",
                """{ "paintOperationIdDereferenced": "yes" }""",
                """{ "paintOperationIdMutates": 0 }""",
                """{ "paintOperationIdAbsent": "0x100000000" }""",
                """{ "paintOperationIdAbsent": 1.5 }""",
            )
        for (validation in malformed) {
            val json = fieldValidationJson(validation)
            assertThat(JsonSchemaParser.validate(json).single()).startsWith("Operation Op: ")
            assertFailsWith<SerializationException>("Expected failure for $validation") {
                parseJson(json)
            }
        }
    }

    @Test
    fun parseAndValidate_acceptsDecimalAndHexReservedMasks() {
        val masks =
            mapOf("255" to 255, "\"0xFF\"" to 255, "\"~0xFF\"" to 0xFF.inv(), "\"-0x1\"" to -1)
        for ((mask, expected) in masks) {
            val validation = """{ "reservedMask": $mask }"""
            assertThat(JsonSchemaParser.validate(fieldValidationJson(validation))).isEmpty()
            assertThat(parseFieldValidation(validation).reservedMask).isEqualTo(expected)
        }
    }

    @Test
    fun validate_checksFieldValidationInEverySectionThatHasFields() {
        val idUse = """"validation": { "idUse": { "role": "OWNS" } }"""
        val json =
            baseSchemaJson(
                extraTopLevel =
                    """
                    "structs": {
                      "S": { "fields": [{ "name": "f", "type": "int", $idUse }] }
                    },
                    "paintCommands": {
                      "P": { "id": 1, "fields": [{ "name": "f", "type": "int", $idUse }] }
                    },
                    "pathCommands": {
                      "M": { "id": 1, "fields": [{ "name": "f", "type": "int", $idUse }] }
                    },
                    "pathEffects": {
                      "maxDashIntervals": 16,
                      "maxNestingDepth": 4,
                      "types": [
                        {
                          "id": 0,
                          "name": "E",
                          "constName": "E",
                          "fields": [{ "name": "f", "type": "int", $idUse }]
                        }
                      ]
                    }
                    """
                        .trimIndent(),
                operationsJson =
                    """
                    [
                      { "id": 1, "name": "Op", "fields": [{ "name": "f", "type": "int", $idUse }] }
                    ]
                    """
                        .trimIndent(),
            )
        assertThat(JsonSchemaParser.validate(json))
            .containsExactly(
                "Struct S field f validation idUse has invalid role 'OWNS'",
                "Operation Op field f validation idUse has invalid role 'OWNS'",
                "PaintCommand P field f validation idUse has invalid role 'OWNS'",
                "PathCommand M field f validation idUse has invalid role 'OWNS'",
                "PathEffect E field f validation idUse has invalid role 'OWNS'",
            )
            .inOrder()
    }

    @Test
    fun validate_allowsPathEffectWireTypeOnlyInPathEffects() {
        val json =
            baseSchemaJson(
                extraTopLevel =
                    """
                    "pathEffects": {
                      "maxDashIntervals": 16,
                      "maxNestingDepth": 4,
                      "types": [
                        {
                          "id": 0,
                          "name": "E",
                          "constName": "E",
                          "fields": [
                            {
                              "name": "inner",
                              "type": "int",
                              "validation": { "wireType": "path_effect" }
                            }
                          ]
                        }
                      ]
                    }
                    """
                        .trimIndent(),
                operationsJson =
                    """
                    [
                      {
                        "id": 1,
                        "name": "Op",
                        "fields": [
                          {
                            "name": "f",
                            "type": "int",
                            "validation": { "wireType": "path_effect" }
                          }
                        ]
                      }
                    ]
                    """
                        .trimIndent(),
            )
        assertThat(JsonSchemaParser.validate(json))
            .containsExactly(
                "Operation Op field f validation has undeclared wireType 'path_effect'"
            )
    }

    @Test
    fun parseAndValidate_bitFieldValidationPropertiesAndDefaults() {
        val json =
            baseSchemaJson(
                operationsJson =
                    """
                    [
                      {
                        "id": 10,
                        "name": "BitFieldSample",
                        "fields": [
                          {
                            "name": "bitFlags",
                            "type": "int",
                            "bits": [
                              {
                                "name": "mode",
                                "range": "0..3",
                                "validation": {
                                  "domain": { "range": "0..3" },
                                  "idUse": {
                                    "role": "REFERENCES",
                                    "kind": "FLOAT",
                                    "absentValues": [-1, "0xFFFFFFFF", "-0x2", "canonicalNan"],
                                    "scope": "CONTAINER",
                                    "isDereferenced": true,
                                    "createsIfAbsent": false,
                                    "encoding": "NAN_FLOAT",
                                    "onlyIf": "mode != 0",
                                    "firstApiLevel": 7,
                                    "initialValueOpcode": "0x2A"
                                  },
                                  "skip": true
                                }
                              },
                              {
                                "name": "defaultBitVal",
                                "range": "4..7",
                                "validation": {}
                              }
                            ],
                            "validation": { "reservedMask": "~0xFF" }
                          }
                        ]
                      },
                      { "id": 42, "name": "InitialValueTarget" }
                    ]
                    """
                        .trimIndent()
            )
        assertThat(JsonSchemaParser.validate(json)).isEmpty()

        val bitField = assertNotNull(parseJson(json).operationsByName["BitFieldSample"]).fields[0]
        assertThat(bitField.validation?.reservedMask).isEqualTo(0xFF.inv())
        val bitVal = assertNotNull(bitField.bits?.get(0)?.validation)
        assertThat(bitVal.skip).isTrue()
        assertThat(bitVal.domain?.rangeStart).isEqualTo(0)
        assertThat(bitVal.domain?.rangeEnd).isEqualTo(3)
        val bitIdUse = assertNotNull(bitVal.idUse)
        assertThat(bitIdUse.role).isEqualTo("REFERENCES")
        assertThat(bitIdUse.kind).isEqualTo("FLOAT")
        assertThat(bitIdUse.absentValues).containsExactly(-1, -1, -2, 0x7FC00000).inOrder()
        assertThat(bitIdUse.scope).isEqualTo("CONTAINER")
        assertThat(bitIdUse.encoding).isEqualTo("NAN_FLOAT")
        assertThat(bitIdUse.isDereferenced).isTrue()
        assertThat(bitIdUse.createsIfAbsent).isFalse()
        assertThat(bitIdUse.onlyIf).isEqualTo("mode != 0")
        assertThat(bitIdUse.firstApiLevel).isEqualTo(7)
        assertThat(bitIdUse.initialValueOpcode).isEqualTo(0x2A)

        val defaultBitVal = assertNotNull(bitField.bits?.get(1)?.validation)
        assertThat(defaultBitVal.domain).isNull()
        assertThat(defaultBitVal.idUse).isNull()
        assertThat(defaultBitVal.skip).isFalse()
    }

    @Test
    fun parseAndValidate_fieldLevelValidationBitsOverrideAndSuppress() {
        val json =
            baseSchemaJson(
                operationsJson =
                    """
                    [
                      {
                        "id": 10,
                        "name": "BitFieldSample",
                        "fields": [
                          {
                            "name": "overrideBits",
                            "type": "int",
                            "bits": [{ "name": "rawLow", "range": "0..7" }],
                            "validation": {
                              "bits": [{ "name": "valLow", "lowBit": 0, "bitCount": 8 }]
                            }
                          },
                          {
                            "name": "suppressBits",
                            "type": "int",
                            "bits": [{ "name": "rawLow", "range": "0..7" }],
                            "validation": { "bits": [] }
                          }
                        ]
                      }
                    ]
                    """
                        .trimIndent()
            )
        assertThat(JsonSchemaParser.validate(json)).isEmpty()

        val bitOp = assertNotNull(parseJson(json).operationsByName["BitFieldSample"])
        val overrideField = bitOp.fields[0]
        assertThat(overrideField.bits?.single()?.validation).isNull()
        assertThat(overrideField.validation?.bits?.single()?.name).isEqualTo("valLow")

        val suppressField = bitOp.fields[1]
        assertThat(suppressField.bits?.single()?.validation).isNull()
        assertThat(suppressField.validation?.bits).isEmpty()
    }

    @Test
    fun parseAndValidate_sparseParamValidationPropertiesAndDefaults() {
        val json =
            baseSchemaJson(
                operationsJson =
                    """
                    [
                      {
                        "id": 11,
                        "name": "SparseSample",
                        "encoding": "sparse",
                        "sparseCountType": "short",
                        "sparseKeyType": "short",
                        "sparseParameters": [
                          {
                            "id": 1,
                            "name": "colorId",
                            "type": "int",
                            "validation": {
                              "idUse": {
                                "role": "REFERENCES",
                                "kind": "COLOR",
                                "initialValueOpcode": 42
                              },
                              "limit": "MAX_COLORS",
                              "readerIdCall": "DECLARE_ID"
                            }
                          },
                          { "id": 2, "name": "defaultParamVal", "type": "int", "validation": {} },
                          { "id": 3, "name": "noParamVal", "type": "int" }
                        ]
                      },
                      { "id": 42, "name": "InitialValueTarget" }
                    ]
                    """
                        .trimIndent()
            )
        assertThat(JsonSchemaParser.validate(json)).isEmpty()

        val sparseOp = assertNotNull(parseJson(json).operationsByName["SparseSample"])
        val spVal = assertNotNull(sparseOp.sparseParameters?.get(0)?.validation)
        assertThat(spVal.idUse?.role).isEqualTo("REFERENCES")
        assertThat(spVal.idUse?.kind).isEqualTo("COLOR")
        assertThat(spVal.idUse?.initialValueOpcode).isEqualTo(42)
        assertThat(spVal.limit).isEqualTo("MAX_COLORS")
        assertThat(spVal.readerIdCall).isEqualTo("DECLARE_ID")

        val defaultSpVal = assertNotNull(sparseOp.sparseParameters?.get(1)?.validation)
        assertThat(defaultSpVal.idUse).isNull()
        assertThat(defaultSpVal.limit).isNull()
        assertThat(defaultSpVal.readerIdCall).isNull()

        assertThat(sparseOp.sparseParameters?.get(2)?.validation).isNull()
    }

    @Test
    fun parse_rejectsBitFieldValidationCoexistingWithValidationBits() {
        for (validationBitsJson in
            listOf("[]", """[{ "name": "b0", "lowBit": 0, "bitCount": 4 }]""")) {
            val conflicting =
                baseSchemaJson(
                    operationsJson =
                        """
                        [
                          {
                            "id": 1,
                            "name": "ConflictOp",
                            "category": "drawing",
                            "description": "Conflict",
                            "addedVersion": 6,
                            "fields": [
                              {
                                "name": "packed",
                                "type": "int",
                                "bits": [
                                  {
                                    "name": "plain",
                                    "range": "0..3"
                                  },
                                  {
                                    "name": "b1",
                                    "range": "4..7",
                                    "validation": {}
                                  }
                                ],
                                "validation": {
                                  "bits": $validationBitsJson
                                }
                              }
                            ]
                          }
                        ]
                        """
                            .trimIndent()
                )
            assertFailsWith<IllegalArgumentException>(
                "Expected failure for validation.bits=$validationBitsJson"
            ) {
                parseJson(conflicting)
            }
            assertThat(JsonSchemaParser.validate(conflicting))
                .containsExactly(
                    "Operation ConflictOp field packed must not specify both " +
                        "bits[].validation and validation.bits"
                )
        }
    }

    @Test
    fun validate_checksBitFieldValidationSemantics() {
        val json =
            baseSchemaJson(
                operationsJson =
                    """
                    [
                      {
                        "id": 1,
                        "name": "BadBits",
                        "fields": [
                          {
                            "name": "f",
                            "type": "int",
                            "bits": [
                              {
                                "name": "b0",
                                "range": "0..3",
                                "validation": {
                                  "domain": { "floatBits": "bogus" },
                                  "idUse": {
                                    "role": "BOGUS_ROLE",
                                    "kind": "BOGUS_KIND",
                                    "scope": "GLOBAL",
                                    "encoding": "RAW",
                                    "initialValueOpcode": 99
                                  }
                                }
                              }
                            ],
                            "validation": { "bits": [] }
                          }
                        ]
                      }
                    ]
                    """
                        .trimIndent()
            )
        assertThat(JsonSchemaParser.validate(json))
            .containsExactly(
                "Operation BadBits field f must not specify both " +
                    "bits[].validation and validation.bits",
                "Operation BadBits field f bit b0 validation domain has invalid floatBits 'bogus'",
                "Operation BadBits field f bit b0 validation idUse has invalid role 'BOGUS_ROLE'",
                "Operation BadBits field f bit b0 validation idUse has invalid kind 'BOGUS_KIND'",
                "Operation BadBits field f bit b0 validation idUse has invalid scope 'GLOBAL'",
                "Operation BadBits field f bit b0 validation idUse has invalid encoding 'RAW'",
                "Operation BadBits field f bit b0 validation idUse.initialValueOpcode 99 " +
                    "does not match any declared operation ID",
            )
    }

    @Test
    fun validate_checksSparseParamValidationSemantics() {
        val json =
            baseSchemaJson(
                operationsJson =
                    """
                    [
                      {
                        "id": 2,
                        "name": "BadSparse",
                        "encoding": "sparse",
                        "sparseCountType": "short",
                        "sparseKeyType": "short",
                        "sparseParameters": [
                          {
                            "id": 1,
                            "name": "p",
                            "type": "int",
                            "validation": {
                              "readerIdCall": "badCall",
                              "idUse": { "role": "badRole", "initialValueOpcode": 88 }
                            }
                          }
                        ]
                      }
                    ]
                    """
                        .trimIndent()
            )
        assertThat(JsonSchemaParser.validate(json))
            .containsExactly(
                "Operation BadSparse sparse parameter p validation " +
                    "has invalid readerIdCall 'badCall'",
                "Operation BadSparse sparse parameter p validation " +
                    "idUse has invalid role 'badRole'",
                "Operation BadSparse sparse parameter p validation idUse.initialValueOpcode 88 " +
                    "does not match any declared operation ID",
            )
    }

    @Test
    fun parseAndValidate_rejectMalformedBitFieldValidation() {
        val malformedBitValidations =
            listOf(
                """{ "typo": 1 }""",
                """{ "skip": "yes" }""",
                """"not_an_object"""",
                """{ "domain": "bad" }""",
                """{ "domain": { "range": "1..0" } }""",
                """{ "idUse": "bad" }""",
                """{ "idUse": { "role": 1 } }""",
            )
        for (validation in malformedBitValidations) {
            val json =
                baseSchemaJson(
                    operationsJson =
                        """
                        [
                          {
                            "id": 1,
                            "name": "Op",
                            "fields": [
                              {
                                "name": "f",
                                "type": "int",
                                "bits": [
                                  { "name": "b", "range": "0..1", "validation": $validation }
                                ]
                              }
                            ]
                          }
                        ]
                        """
                            .trimIndent()
                )
            assertThat(JsonSchemaParser.validate(json).single()).startsWith("Operation Op: ")
            assertFailsWith<SerializationException>("Expected failure for $validation") {
                parseJson(json)
            }
        }
    }

    @Test
    fun parseAndValidate_rejectMalformedSparseParamValidation() {
        val malformedSparseValidations =
            listOf(
                """{ "extra": true }""",
                """{ "limit": 1 }""",
                """"not_an_object"""",
                """{ "idUse": 1 }""",
                """{ "idUse": { "absentValues": ["42"] } }""",
                """{ "readerIdCall": 42 }""",
            )
        for (validation in malformedSparseValidations) {
            val json =
                baseSchemaJson(
                    operationsJson =
                        """
                        [
                          {
                            "id": 1,
                            "name": "Op",
                            "encoding": "sparse",
                            "sparseCountType": "short",
                            "sparseKeyType": "short",
                            "sparseParameters": [
                              { "id": 1, "name": "p", "type": "int", "validation": $validation }
                            ]
                          }
                        ]
                        """
                            .trimIndent()
                )
            assertThat(JsonSchemaParser.validate(json).single()).startsWith("Operation Op: ")
            assertFailsWith<SerializationException>("Expected failure for $validation") {
                parseJson(json)
            }
        }
    }

    @Test
    fun validate_rejectsBlankSparseParamValidationLimit() {
        val json =
            baseSchemaJson(
                operationsJson =
                    """
                    [
                      {
                        "id": 1,
                        "name": "Op",
                        "encoding": "sparse",
                        "sparseCountType": "short",
                        "sparseKeyType": "short",
                        "sparseParameters": [
                          { "id": 1, "name": "p", "type": "int", "validation": { "limit": "  " } }
                        ]
                      }
                    ]
                    """
                        .trimIndent()
            )
        assertThat(JsonSchemaParser.validate(json))
            .containsExactly("Operation Op sparse parameter p validation.limit must not be blank")
    }

    @Test
    fun schemaJson_closedVocabulariesAndKeysMatchParserConstants() {
        val stream = javaClass.getResourceAsStream("/schema/schema.json")
        assertNotNull(stream, "Failed to locate /schema/schema.json in classpath")
        val schemaRoot =
            Json.parseToJsonElement(stream.use { it.bufferedReader().readText() }).jsonObject
        val properties = schemaRoot.getValue("properties").jsonObject
        val definitions = schemaRoot.getValue("definitions").jsonObject

        fun JsonObject.enumSet(vararg path: String): Set<String> {
            var current = this
            for (segment in path.dropLast(1)) {
                current = current.getValue(segment).jsonObject
            }
            return current.getValue(path.last()).jsonArray.map { it.jsonPrimitive.content }.toSet()
        }

        assertThat(VALID_HEADER_TAG_TYPES)
            .isEqualTo(properties.enumSet("headerTagExpectedTypes", "additionalProperties", "enum"))
        assertThat(VALID_FLOAT_BITS)
            .isEqualTo(definitions.enumSet("valueDomain", "properties", "floatBits", "enum"))
        assertThat(VALID_ID_KINDS).isEqualTo(definitions.enumSet("idKind", "enum"))
        val idUseProperties = definitions.getValue("idUse").jsonObject.getValue("properties")
        assertThat(VALID_ID_ROLES).isEqualTo(idUseProperties.jsonObject.enumSet("role", "enum"))
        assertThat(VALID_ID_USE_KINDS).isEqualTo(idUseProperties.jsonObject.enumSet("kind", "enum"))
        assertThat(VALID_ID_SCOPES).isEqualTo(idUseProperties.jsonObject.enumSet("scope", "enum"))
        assertThat(VALID_ID_ENCODINGS)
            .isEqualTo(idUseProperties.jsonObject.enumSet("encoding", "enum"))
        assertThat(VALID_READER_ID_CALLS).isEqualTo(definitions.enumSet("readerIdCall", "enum"))
        assertThat(VALID_NESTED_CONTENTS)
            .isEqualTo(
                definitions.enumSet("fieldValidation", "properties", "nestedContent", "enum")
            )
    }
}
