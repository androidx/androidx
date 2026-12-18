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

package androidx.appfunctions.testing.internal

import android.app.PendingIntent
import android.os.Build
import android.os.PatternMatcher
import android.util.Xml
import androidx.annotation.RequiresApi
import androidx.appfunctions.ExperimentalAppFunctionsApi
import androidx.appfunctions.metadata.AppFunctionAllOfTypeMetadata
import androidx.appfunctions.metadata.AppFunctionArrayTypeMetadata
import androidx.appfunctions.metadata.AppFunctionBehaviorHintsMetadata
import androidx.appfunctions.metadata.AppFunctionBooleanTypeMetadata
import androidx.appfunctions.metadata.AppFunctionBytesTypeMetadata
import androidx.appfunctions.metadata.AppFunctionComponentsMetadata
import androidx.appfunctions.metadata.AppFunctionDataTypeMetadata
import androidx.appfunctions.metadata.AppFunctionDeprecationMetadata
import androidx.appfunctions.metadata.AppFunctionDoubleTypeMetadata
import androidx.appfunctions.metadata.AppFunctionFloatTypeMetadata
import androidx.appfunctions.metadata.AppFunctionIntTypeMetadata
import androidx.appfunctions.metadata.AppFunctionLongTypeMetadata
import androidx.appfunctions.metadata.AppFunctionMetadata
import androidx.appfunctions.metadata.AppFunctionObjectTypeMetadata
import androidx.appfunctions.metadata.AppFunctionOneOfTypeMetadata
import androidx.appfunctions.metadata.AppFunctionParameterMetadata
import androidx.appfunctions.metadata.AppFunctionParcelableTypeMetadata
import androidx.appfunctions.metadata.AppFunctionReferenceTypeMetadata
import androidx.appfunctions.metadata.AppFunctionResponseMetadata
import androidx.appfunctions.metadata.AppFunctionSchemaMetadata
import androidx.appfunctions.metadata.AppFunctionStringTypeMetadata
import androidx.appfunctions.metadata.AppFunctionUnitTypeMetadata
import androidx.appfunctions.metadata.CompileTimeAppFunctionMetadata
import java.io.InputStream
import org.xmlpull.v1.XmlPullParser

/**
 * Parses AppFunction v2 static metadata XML files into [CompileTimeAppFunctionMetadata] and
 * [AppFunctionComponentsMetadata].
 */
// LINT.IfChange(app_function_xml_schema)
@OptIn(ExperimentalAppFunctionsApi::class)
@RequiresApi(Build.VERSION_CODES.BAKLAVA)
internal object AppFunctionXmlParser {
    private const val TAG_APP_FUNCTIONS = "appfunctions"
    private const val TAG_APP_FUNCTION = "appfunction"
    private const val TAG_COMPONENT = "AppFunctionComponentMetadataDocument"

    // Function metadata tags.
    private const val TAG_ID = "id"
    private const val TAG_ENABLED_BY_DEFAULT = "enabledByDefault"
    private const val TAG_SCOPE = "scope"
    private const val TAG_DESCRIPTION = "description"
    private const val TAG_PARAMETERS = "parameters"
    private const val TAG_RESPONSE = "response"
    private const val TAG_SCHEMA_CATEGORY = "schemaCategory"
    private const val TAG_SCHEMA_NAME = "schemaName"
    private const val TAG_SCHEMA_VERSION = "schemaVersion"
    private const val TAG_DEPRECATION = "deprecation"
    private const val TAG_ACCESS_LEVEL = "accessLevel"
    private const val TAG_IS_COMPAT_ENFORCEMENT_ENABLED = "isCompatEnforcementEnabled"
    private const val TAG_BEHAVIOR_HINTS = "behaviorHints"

    // Parameter metadata tags.
    private const val TAG_NAME = "name"
    private const val TAG_IS_REQUIRED = "isRequired"
    private const val TAG_DATA_TYPE_METADATA = "dataTypeMetadata"
    private const val TAG_VALUE_TYPE = "valueType"
    private const val TAG_MESSAGE = "message"

    // Behavior hints tags.
    private const val TAG_IS_READ_ONLY = "isReadOnly"
    private const val TAG_IS_DESTRUCTIVE = "isDestructive"
    private const val TAG_IS_IDEMPOTENT = "isIdempotent"
    private const val TAG_IS_OPEN_WORLD = "isOpenWorld"
    private const val TAG_IS_SELF_CONFIRMING = "isSelfConfirming"

    // Data type tags.
    private const val TAG_DATA_TYPES = "dataTypes"
    private const val TAG_TYPE = "type"
    private const val TAG_IS_NULLABLE = "isNullable"
    private const val TAG_ITEM_TYPE = "itemType"
    private const val TAG_PROPERTIES = "properties"
    private const val TAG_ALL_OF = "allOf"
    private const val TAG_ONE_OF = "oneOf"
    private const val TAG_REQUIRED = "required"
    private const val TAG_DATA_TYPE_REFERENCE = "dataTypeReference"
    private const val TAG_OBJECT_QUALIFIED_NAME = "objectQualifiedName"
    private const val TAG_ENUM_VALUES = "enumValues"
    private const val TAG_PATTERNS = "patterns"
    private const val TAG_FORMAT = "format"
    private const val TAG_VALUE = "value"

    private const val TYPE_UNIT = 0
    private const val TYPE_BOOLEAN = 1
    private const val TYPE_BYTES = 2
    private const val TYPE_OBJECT = 3
    private const val TYPE_DOUBLE = 4
    private const val TYPE_FLOAT = 5
    private const val TYPE_LONG = 6
    private const val TYPE_INT = 7
    private const val TYPE_STRING = 8
    private const val TYPE_ARRAY = 10
    private const val TYPE_REFERENCE = 11
    private const val TYPE_ALL_OF = 12
    private const val TYPE_PARCELABLE = 13
    private const val TYPE_ONE_OF = 14

    private const val SCOPE_GLOBAL_XML = "global"
    private const val SCOPE_ACTIVITY_XML = "activity"

    private const val ACCESS_LEVEL_SELF_XML = "self"
    private const val ACCESS_LEVEL_SYSTEM_XML = "system"
    private const val ACCESS_LEVEL_ANDROID_TRUSTED_XML = "androidTrusted"

    /**
     * Parses a v2 AppFunction static metadata XML document from [inputStream].
     *
     * @param inputStream The XML input stream to read from (caller is responsible for closing it).
     * @return A [ParsedAppFunctionXml] containing all parsed functions and shared component types.
     */
    fun parse(inputStream: InputStream): ParsedAppFunctionXml {
        val parser =
            Xml.newPullParser().apply {
                // v2 AppFunction XML does not declare or use XML namespaces.
                setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
                // Pass null encoding to auto-detect from the XML declaration (e.g., UTF-8).
                setInput(inputStream, null)
            }

        val functions = mutableListOf<CompileTimeAppFunctionMetadata>()
        val dataTypes = mutableMapOf<String, AppFunctionDataTypeMetadata>()

        var eventType = parser.eventType
        while (eventType != XmlPullParser.END_DOCUMENT) {
            if (eventType == XmlPullParser.START_TAG && parser.name == TAG_APP_FUNCTIONS) {
                parseAppFunctionsRoot(parser, functions, dataTypes)
            }
            eventType = parser.next()
        }

        return ParsedAppFunctionXml(
            functions = functions,
            components = AppFunctionComponentsMetadata(dataTypes = dataTypes),
        )
    }

    private fun parseAppFunctionsRoot(
        parser: XmlPullParser,
        functions: MutableList<CompileTimeAppFunctionMetadata>,
        dataTypes: MutableMap<String, AppFunctionDataTypeMetadata>,
    ) {
        while (parser.next() != XmlPullParser.END_TAG) {
            if (parser.eventType != XmlPullParser.START_TAG) continue
            when (parser.name) {
                TAG_APP_FUNCTION -> functions.add(parseAppFunction(parser))
                TAG_COMPONENT -> dataTypes.putAll(parseComponents(parser))
                else -> skipTag(parser)
            }
        }
    }

    private fun parseAppFunction(parser: XmlPullParser): CompileTimeAppFunctionMetadata {
        var id: String? = null
        var isEnabledByDefault = true
        var scopeXml: String? = null
        var description = ""
        val parameters = mutableListOf<AppFunctionParameterMetadata>()
        var response: AppFunctionResponseMetadata? = null
        var schemaCategory: String? = null
        var schemaName: String? = null
        var schemaVersion: Long? = null
        var deprecation: AppFunctionDeprecationMetadata? = null
        var accessLevelXml: String? = null
        var isCompatEnforcementEnabled = false
        var behaviorHints: AppFunctionBehaviorHintsMetadata? = null

        while (parser.next() != XmlPullParser.END_TAG) {
            if (parser.eventType != XmlPullParser.START_TAG) continue
            when (parser.name) {
                TAG_ID -> id = parser.nextText()
                TAG_ENABLED_BY_DEFAULT -> isEnabledByDefault = parser.nextText().toBoolean()
                TAG_SCOPE -> scopeXml = parser.nextText()
                TAG_DESCRIPTION -> description = parser.nextText()
                TAG_PARAMETERS -> parameters.add(parseParameter(parser))
                TAG_RESPONSE -> response = parseResponse(parser)
                TAG_SCHEMA_CATEGORY -> schemaCategory = parser.nextText()
                TAG_SCHEMA_NAME -> schemaName = parser.nextText()
                TAG_SCHEMA_VERSION -> schemaVersion = parser.nextText().toLong()
                TAG_DEPRECATION -> deprecation = parseDeprecation(parser)
                TAG_ACCESS_LEVEL -> accessLevelXml = parser.nextText()
                TAG_IS_COMPAT_ENFORCEMENT_ENABLED ->
                    isCompatEnforcementEnabled = parser.nextText().toBoolean()
                TAG_BEHAVIOR_HINTS -> behaviorHints = parseBehaviorHints(parser)
                else -> skipTag(parser)
            }
        }

        val schema =
            if (schemaCategory != null && schemaName != null && schemaVersion != null) {
                AppFunctionSchemaMetadata(
                    category = schemaCategory,
                    name = schemaName,
                    version = schemaVersion,
                )
            } else {
                null
            }

        return CompileTimeAppFunctionMetadata(
            id = checkNotNull(id) { "Missing required <$TAG_ID> element in <$TAG_APP_FUNCTION>" },
            isEnabledByDefault = isEnabledByDefault,
            schema = schema,
            parameters = parameters,
            response =
                checkNotNull(response) {
                    "Missing required <$TAG_RESPONSE> element in <$TAG_APP_FUNCTION>"
                },
            components = AppFunctionComponentsMetadata(),
            description = description,
            deprecation = deprecation,
            scope = parseScope(scopeXml),
            accessLevel = parseAccessLevel(accessLevelXml),
            isCompatEnforcementEnabled = isCompatEnforcementEnabled,
            behaviorHints = behaviorHints,
        )
    }

    private fun parseParameter(parser: XmlPullParser): AppFunctionParameterMetadata {
        var name: String? = null
        var isRequired = false
        var dataType: AppFunctionDataTypeMetadata? = null
        var description = ""

        while (parser.next() != XmlPullParser.END_TAG) {
            if (parser.eventType != XmlPullParser.START_TAG) continue
            when (parser.name) {
                TAG_NAME -> name = parser.nextText()
                TAG_IS_REQUIRED -> isRequired = parser.nextText().toBoolean()
                TAG_DATA_TYPE_METADATA -> dataType = parseDataType(parser)
                TAG_DESCRIPTION -> description = parser.nextText()
                else -> skipTag(parser)
            }
        }

        return AppFunctionParameterMetadata(
            name =
                checkNotNull(name) { "Missing required <$TAG_NAME> element in <$TAG_PARAMETERS>" },
            isRequired = isRequired,
            dataType =
                checkNotNull(dataType) {
                    "Missing required <$TAG_DATA_TYPE_METADATA> element in <$TAG_PARAMETERS>"
                },
            description = description,
        )
    }

    private fun parseResponse(parser: XmlPullParser): AppFunctionResponseMetadata {
        var valueType: AppFunctionDataTypeMetadata? = null
        var description = ""

        while (parser.next() != XmlPullParser.END_TAG) {
            if (parser.eventType != XmlPullParser.START_TAG) continue
            when (parser.name) {
                TAG_VALUE_TYPE -> valueType = parseDataType(parser)
                TAG_DESCRIPTION -> description = parser.nextText()
                else -> skipTag(parser)
            }
        }

        return AppFunctionResponseMetadata(
            valueType =
                checkNotNull(valueType) {
                    "Missing required <$TAG_VALUE_TYPE> element in <$TAG_RESPONSE>"
                },
            description = description,
        )
    }

    private fun parseDeprecation(parser: XmlPullParser): AppFunctionDeprecationMetadata {
        var message = ""

        while (parser.next() != XmlPullParser.END_TAG) {
            if (parser.eventType != XmlPullParser.START_TAG) continue
            when (parser.name) {
                TAG_MESSAGE -> message = parser.nextText()
                else -> skipTag(parser)
            }
        }

        return AppFunctionDeprecationMetadata(message = message)
    }

    private fun parseBehaviorHints(parser: XmlPullParser): AppFunctionBehaviorHintsMetadata {
        var isReadOnly = false
        var isDestructive = false
        var isIdempotent = false
        var isOpenWorld = false
        var isSelfConfirming = false

        while (parser.next() != XmlPullParser.END_TAG) {
            if (parser.eventType != XmlPullParser.START_TAG) continue
            when (parser.name) {
                TAG_IS_READ_ONLY -> isReadOnly = parser.nextText().toBoolean()
                TAG_IS_DESTRUCTIVE -> isDestructive = parser.nextText().toBoolean()
                TAG_IS_IDEMPOTENT -> isIdempotent = parser.nextText().toBoolean()
                TAG_IS_OPEN_WORLD -> isOpenWorld = parser.nextText().toBoolean()
                TAG_IS_SELF_CONFIRMING -> isSelfConfirming = parser.nextText().toBoolean()
                else -> skipTag(parser)
            }
        }

        return AppFunctionBehaviorHintsMetadata(
            isReadOnly = isReadOnly,
            isDestructive = isDestructive,
            isIdempotent = isIdempotent,
            isOpenWorld = isOpenWorld,
            isSelfConfirming = isSelfConfirming,
        )
    }

    private fun parseComponents(parser: XmlPullParser): Map<String, AppFunctionDataTypeMetadata> {
        val dataTypes = mutableMapOf<String, AppFunctionDataTypeMetadata>()

        while (parser.next() != XmlPullParser.END_TAG) {
            if (parser.eventType != XmlPullParser.START_TAG) continue
            when (parser.name) {
                TAG_DATA_TYPES -> {
                    val (name, dataType) = parseNamedDataType(parser)
                    dataTypes[name] = dataType
                }
                else -> skipTag(parser)
            }
        }

        return dataTypes
    }

    private fun parseNamedDataType(
        parser: XmlPullParser
    ): Pair<String, AppFunctionDataTypeMetadata> {
        var name: String? = null
        var dataType: AppFunctionDataTypeMetadata? = null

        while (parser.next() != XmlPullParser.END_TAG) {
            if (parser.eventType != XmlPullParser.START_TAG) continue
            when (parser.name) {
                TAG_NAME -> name = parser.nextText()
                TAG_DATA_TYPE_METADATA -> dataType = parseDataType(parser)
                else -> skipTag(parser)
            }
        }

        return checkNotNull(name) { "Missing required <$TAG_NAME> element in named data type" } to
            checkNotNull(dataType) {
                "Missing required <$TAG_DATA_TYPE_METADATA> element in named data type"
            }
    }

    private fun parseDataType(parser: XmlPullParser): AppFunctionDataTypeMetadata {
        var type: Int? = null
        var isNullable = false
        var description = ""
        var itemType: AppFunctionDataTypeMetadata? = null
        val properties = mutableMapOf<String, AppFunctionDataTypeMetadata>()
        val allOf = mutableListOf<AppFunctionDataTypeMetadata>()
        val oneOf = mutableListOf<AppFunctionDataTypeMetadata>()
        val required = mutableListOf<String>()
        var dataTypeReference: String? = null
        var objectQualifiedName: String? = null
        val enumValues = mutableListOf<String>()
        val patterns = mutableListOf<PatternMatcher>()
        var format: String? = null

        while (parser.next() != XmlPullParser.END_TAG) {
            if (parser.eventType != XmlPullParser.START_TAG) continue
            when (parser.name) {
                TAG_TYPE -> type = parser.nextText().toInt()
                TAG_IS_NULLABLE -> isNullable = parser.nextText().toBoolean()
                TAG_DESCRIPTION -> description = parser.nextText()
                TAG_ITEM_TYPE -> itemType = parseDataType(parser)
                TAG_PROPERTIES -> {
                    val (propName, propType) = parseNamedDataType(parser)
                    properties[propName] = propType
                }
                TAG_ALL_OF -> allOf.add(parseDataType(parser))
                TAG_ONE_OF -> oneOf.add(parseDataType(parser))
                TAG_REQUIRED -> required.add(parser.nextText())
                TAG_DATA_TYPE_REFERENCE -> dataTypeReference = parser.nextText()
                TAG_OBJECT_QUALIFIED_NAME -> objectQualifiedName = parser.nextText()
                TAG_ENUM_VALUES -> enumValues.add(parser.nextText())
                TAG_PATTERNS -> patterns.add(parseStringPattern(parser))
                TAG_FORMAT -> format = parser.nextText()
                else -> skipTag(parser)
            }
        }

        return when (
            val resolvedType = checkNotNull(type) { "Missing required <$TAG_TYPE> element" }
        ) {
            TYPE_UNIT ->
                AppFunctionUnitTypeMetadata(isNullable = isNullable, description = description)
            TYPE_BOOLEAN ->
                AppFunctionBooleanTypeMetadata(isNullable = isNullable, description = description)
            TYPE_BYTES ->
                AppFunctionBytesTypeMetadata(isNullable = isNullable, description = description)
            TYPE_DOUBLE ->
                AppFunctionDoubleTypeMetadata(isNullable = isNullable, description = description)
            TYPE_FLOAT ->
                AppFunctionFloatTypeMetadata(isNullable = isNullable, description = description)
            TYPE_LONG ->
                AppFunctionLongTypeMetadata(isNullable = isNullable, description = description)
            TYPE_INT ->
                AppFunctionIntTypeMetadata(
                    isNullable = isNullable,
                    description = description,
                    enumValues = enumValues.map { it.toInt() }.toSet().ifEmpty { null },
                )
            TYPE_STRING ->
                AppFunctionStringTypeMetadata(
                    isNullable = isNullable,
                    description = description,
                    enumValues = enumValues.toSet().ifEmpty { null },
                    patternMatchers = patterns.ifEmpty { null },
                    format = format,
                )
            TYPE_ARRAY ->
                AppFunctionArrayTypeMetadata(
                    itemType =
                        checkNotNull(itemType) { "Item type must be present for array type" },
                    isNullable = isNullable,
                    description = description,
                )
            TYPE_OBJECT ->
                AppFunctionObjectTypeMetadata(
                    properties = properties,
                    required = required,
                    qualifiedName = objectQualifiedName,
                    isNullable = isNullable,
                    description = description,
                )
            TYPE_REFERENCE ->
                AppFunctionReferenceTypeMetadata(
                    referenceDataType =
                        checkNotNull(dataTypeReference) {
                            "Data type reference must be present for reference type"
                        },
                    isNullable = isNullable,
                    description = description,
                )
            TYPE_ALL_OF ->
                AppFunctionAllOfTypeMetadata(
                    matchAll = allOf,
                    qualifiedName = objectQualifiedName,
                    isNullable = isNullable,
                    description = description,
                )
            TYPE_ONE_OF ->
                AppFunctionOneOfTypeMetadata(
                    matchOneOf = oneOf,
                    qualifiedName =
                        checkNotNull(objectQualifiedName) {
                            "Object qualified name must be present for oneOf type"
                        },
                    isNullable = isNullable,
                    description = description,
                )
            TYPE_PARCELABLE ->
                AppFunctionParcelableTypeMetadata(
                    qualifiedName = objectQualifiedName ?: PendingIntent::class.java.name,
                    isNullable = isNullable,
                    description = description,
                )
            else -> throw IllegalArgumentException("Unknown data type: $resolvedType")
        }
    }

    private fun parseStringPattern(parser: XmlPullParser): PatternMatcher {
        var value: String? = null
        var type: Int? = null

        while (parser.next() != XmlPullParser.END_TAG) {
            if (parser.eventType != XmlPullParser.START_TAG) continue
            when (parser.name) {
                TAG_VALUE -> value = parser.nextText()
                TAG_TYPE -> type = parser.nextText().toInt()
                else -> skipTag(parser)
            }
        }

        return PatternMatcher(
            checkNotNull(value) { "Missing required <$TAG_VALUE> element in <$TAG_PATTERNS>" },
            checkNotNull(type) { "Missing required <$TAG_TYPE> element in <$TAG_PATTERNS>" },
        )
    }

    @AppFunctionMetadata.AppFunctionScope
    private fun parseScope(xmlValue: String?): Int =
        when (xmlValue) {
            SCOPE_GLOBAL_XML,
            null -> AppFunctionMetadata.SCOPE_GLOBAL
            SCOPE_ACTIVITY_XML -> AppFunctionMetadata.SCOPE_ACTIVITY
            else -> throw IllegalArgumentException("Unexpected scope value: $xmlValue")
        }

    @AppFunctionMetadata.AccessLevel
    private fun parseAccessLevel(xmlValue: String?): Int =
        when (xmlValue) {
            ACCESS_LEVEL_ANDROID_TRUSTED_XML,
            null -> AppFunctionMetadata.ACCESS_LEVEL_ANDROID_TRUSTED
            ACCESS_LEVEL_SELF_XML -> AppFunctionMetadata.ACCESS_LEVEL_SELF
            ACCESS_LEVEL_SYSTEM_XML -> AppFunctionMetadata.ACCESS_LEVEL_SYSTEM
            else -> throw IllegalArgumentException("Unexpected accessLevel value: $xmlValue")
        }

    private fun skipTag(parser: XmlPullParser) {
        var depth = 1
        while (depth != 0) {
            when (parser.next()) {
                XmlPullParser.END_TAG -> depth--
                XmlPullParser.START_TAG -> depth++
                XmlPullParser.END_DOCUMENT -> return
            }
        }
    }

    /**
     * Parsed contents of an AppFunction v2 static metadata XML file.
     *
     * @property functions The list of compile-time function metadata entries declared in the XML.
     * @property components Shared reusable data types declared under
     *   `<AppFunctionComponentMetadataDocument>` in the XML.
     */
    data class ParsedAppFunctionXml(
        val functions: List<CompileTimeAppFunctionMetadata>,
        val components: AppFunctionComponentsMetadata,
    )
}
// LINT.ThenChange(/appfunctions/appfunctions-compiler/src/main/java/androidx/appfunctions/compiler/core/XmlUtils.kt:app_function_xml_schema)
