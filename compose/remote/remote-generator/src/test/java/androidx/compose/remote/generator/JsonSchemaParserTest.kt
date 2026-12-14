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
import org.json.JSONObject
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

        assertThat(JsonSchemaParser.validate(JSONObject(json))).isEmpty()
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
                        },
                        {
                          "id": 1,
                          "name": "MissingFieldsEffect",
                          "constName": "MISSING_FIELDS_EFFECT"
                        },
                        {
                          "id": 2,
                          "name": "NonArrayFieldsEffect",
                          "constName": "NON_ARRAY_FIELDS_EFFECT",
                          "fields": "not_an_array"
                        }
                      ]
                    }
                    """
                        .trimIndent()
            )

        val errors = JsonSchemaParser.validate(JSONObject(badNestedFields))
        assertThat(errors)
            .containsExactly(
                "PaintCommand BadPaint field pf has undeclared type 'path_effect'",
                "PathCommand BadPath field xf has undeclared type 'unknown_type'",
                "PathEffect BadEffect field ef has undeclared type 'missing_type'",
                "PathEffect MissingFieldsEffect must specify a fields array",
                "PathEffect NonArrayFieldsEffect must specify a fields array",
            )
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
        assertThat(JsonSchemaParser.validate(JSONObject(withConstants))).isEmpty()

        val schema = parseJson(withConstants)
        assertThat(schema.graphicsLayerConstants["shape"])
            .isEqualTo(mapOf("RECTANGLE" to 0, "CIRCLE" to 1))
        assertThat(schema.graphicsLayerConstants["tileMode"]).isEqualTo(mapOf("CLAMP" to 0))

        assertThat(parseJson(baseSchemaJson()).graphicsLayerConstants).isEmpty()
    }

    @Test
    fun validate_rejectsMalformedGraphicsLayerConstants() {
        val nonObjectTopLevel = baseSchemaJson(extraTopLevel = "\"graphicsLayerConstants\": [1, 2]")
        assertThat(JsonSchemaParser.validate(JSONObject(nonObjectTopLevel)))
            .containsExactly("graphicsLayerConstants must be an object")

        val badConstants =
            baseSchemaJson(
                extraTopLevel =
                    """
                    "graphicsLayerConstants": {
                      "notAnObject": 42,
                      "shape": {
                        "FRACTIONAL": 1.5,
                        "STRING_VAL": "1",
                        "BOOL_VAL": true
                      }
                    }
                    """
                        .trimIndent()
            )
        assertThat(JsonSchemaParser.validate(JSONObject(badConstants)))
            .containsExactly(
                "graphicsLayerConstants['notAnObject'] must be an object",
                "graphicsLayerConstants['shape']['FRACTIONAL'] must be an integer",
                "graphicsLayerConstants['shape']['STRING_VAL'] must be an integer",
                "graphicsLayerConstants['shape']['BOOL_VAL'] must be an integer",
            )
    }

    @Test
    fun parseString_rejectsNonIntegerGraphicsLayerConstants() {
        for ((constKey, badValue) in
            listOf(
                "FRACTIONAL" to "1.5",
                "STRING_VAL" to "\"42\"",
                "BOOL_VAL" to "true",
                "OVERFLOW" to "3000000000",
            )) {
            val json =
                baseSchemaJson(
                    extraTopLevel =
                        """
                        "graphicsLayerConstants": {
                          "shape": { "$constKey": $badValue }
                        }
                        """
                            .trimIndent()
                )
            val err =
                assertFailsWith<IllegalArgumentException>(
                    "Expected failure for graphicsLayerConstants['shape']['$constKey'] = $badValue"
                ) {
                    JsonSchemaParser.parseString(json)
                }
            assertThat(err.message)
                .contains("graphicsLayerConstants['shape']['$constKey'] must be an integer")
        }
    }
}
