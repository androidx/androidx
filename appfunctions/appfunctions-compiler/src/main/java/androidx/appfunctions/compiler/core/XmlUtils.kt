/*
 * Copyright 2025 The Android Open Source Project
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

package androidx.appfunctions.compiler.core

import androidx.appfunctions.compiler.core.metadata.AppFunctionBehaviorHintsMetadataDocument
import androidx.appfunctions.compiler.core.metadata.AppFunctionComponentsMetadataDocument
import androidx.appfunctions.compiler.core.metadata.AppFunctionDataTypeMetadataDocument
import androidx.appfunctions.compiler.core.metadata.AppFunctionDeprecationMetadataDocument
import androidx.appfunctions.compiler.core.metadata.AppFunctionMetadataDocument
import androidx.appfunctions.compiler.core.metadata.AppFunctionNamedDataTypeMetadataDocument
import androidx.appfunctions.compiler.core.metadata.AppFunctionParameterMetadataDocument
import androidx.appfunctions.compiler.core.metadata.AppFunctionResponseMetadataDocument
import androidx.appfunctions.compiler.core.metadata.AppFunctionStringPatternDocument
import org.w3c.dom.Document
import org.w3c.dom.Element

internal fun Document.createElementWithTextNode(elementName: String, text: String): Element =
    createElement(elementName).apply { appendChild(createTextNode(text)) }

// LINT.IfChange(app_function_xml_schema)
internal fun AppFunctionMetadataDocument.toXmlElement(doc: Document, elementName: String): Element =
    doc.createElement(elementName).apply {
        appendChild(doc.createElementWithTextNode("id", id))

        if (isEnabledByDefault != null) {
            appendChild(
                doc.createElementWithTextNode("enabledByDefault", isEnabledByDefault.toString())
            )
        }

        if (scope != null) {
            appendChild(doc.createElementWithTextNode("scope", scope))
        }

        if (description.isNotEmpty()) {
            appendChild(doc.createElementWithTextNode("description", description))
        }

        parameters?.let {
            for (param in it) {
                appendChild(param.toXmlElement(doc, "parameters"))
            }
        }

        response?.let { appendChild(it.toXmlElement(doc, "response")) }

        schemaCategory?.let { appendChild(doc.createElementWithTextNode("schemaCategory", it)) }

        schemaName?.let { appendChild(doc.createElementWithTextNode("schemaName", it)) }

        schemaVersion?.let {
            appendChild(doc.createElementWithTextNode("schemaVersion", it.toString()))
        }

        if (deprecation != null) {
            appendChild(deprecation.toXmlElement(doc, "deprecation"))
        }

        if (accessLevel != null) {
            appendChild(doc.createElementWithTextNode("accessLevel", accessLevel))
        }

        if (isCompatEnforcementEnabled != null) {
            appendChild(
                doc.createElementWithTextNode(
                    "isCompatEnforcementEnabled",
                    isCompatEnforcementEnabled.toString(),
                )
            )
        }

        if (behaviorHints != null) {
            appendChild(behaviorHints.toXmlElement(doc, "behaviorHints"))
        }
    }

internal fun AppFunctionComponentsMetadataDocument.toXmlElement(
    doc: Document,
    elementName: String,
): Element =
    doc.createElement(elementName).apply {
        for (dataType in dataTypes) {
            appendChild(dataType.toXmlElement(doc, "dataTypes"))
        }
        appendChild(doc.createElementWithTextNode("id", id))
    }

private fun AppFunctionDataTypeMetadataDocument.toXmlElement(
    doc: Document,
    elementName: String,
): Element =
    doc.createElement(elementName).apply {
        for (property in allOf) {
            appendChild(property.toXmlElement(doc, "allOf"))
        }

        for (dataType in oneOf) {
            appendChild(dataType.toXmlElement(doc, "oneOf"))
        }

        dataTypeReference?.let {
            appendChild(doc.createElementWithTextNode("dataTypeReference", it))
        }

        appendChild(doc.createElementWithTextNode("id", id))

        appendChild(doc.createElementWithTextNode("isNullable", isNullable.toString()))

        itemType?.let { appendChild(it.toXmlElement(doc, "itemType")) }

        objectQualifiedName?.let {
            appendChild(doc.createElementWithTextNode("objectQualifiedName", it))
        }

        if (description.isNotEmpty()) {
            appendChild(doc.createElementWithTextNode("description", description))
        }

        for (property in properties) {
            appendChild(property.toXmlElement(doc, "properties"))
        }

        for (property in required) {
            appendChild(doc.createElementWithTextNode("required", property))
        }

        for (enumValue in enumValues) {
            appendChild(doc.createElementWithTextNode("enumValues", enumValue))
        }

        for (pattern in patterns) {
            appendChild(pattern.toXmlElement(doc, "patterns"))
        }
        if (format != null) {
            appendChild(doc.createElementWithTextNode("format", format))
        }

        appendChild(doc.createElementWithTextNode("type", type.toString()))
    }

private fun AppFunctionStringPatternDocument.toXmlElement(
    doc: Document,
    elementName: String,
): Element =
    doc.createElement(elementName).apply {
        appendChild(doc.createElementWithTextNode("id", id))
        appendChild(doc.createElementWithTextNode("type", type.toString()))
        appendChild(doc.createElementWithTextNode("value", value))
    }

private fun AppFunctionNamedDataTypeMetadataDocument.toXmlElement(
    doc: Document,
    elementName: String,
): Element =
    doc.createElement(elementName).apply {
        appendChild(dataTypeMetadata.toXmlElement(doc, "dataTypeMetadata"))
        appendChild(doc.createElementWithTextNode("id", id))
        appendChild(doc.createElementWithTextNode("name", name))
    }

private fun AppFunctionResponseMetadataDocument.toXmlElement(
    doc: Document,
    elementName: String,
): Element =
    doc.createElement(elementName).apply {
        appendChild(doc.createElementWithTextNode("id", id))
        appendChild(valueType.toXmlElement(doc, "valueType"))
        if (description.isNotEmpty()) {
            appendChild(doc.createElementWithTextNode("description", description))
        }
    }

private fun AppFunctionParameterMetadataDocument.toXmlElement(
    doc: Document,
    elementName: String,
): Element =
    doc.createElement(elementName).apply {
        appendChild(dataTypeMetadata.toXmlElement(doc, "dataTypeMetadata"))
        appendChild(doc.createElementWithTextNode("id", id))
        appendChild(doc.createElementWithTextNode("isRequired", isRequired.toString()))
        appendChild(doc.createElementWithTextNode("name", name))
        if (description.isNotEmpty()) {
            appendChild(doc.createElementWithTextNode("description", description))
        }
    }

private fun AppFunctionDeprecationMetadataDocument.toXmlElement(
    doc: Document,
    elementName: String,
): Element {
    return doc.createElement(elementName).apply {
        appendChild(doc.createElementWithTextNode("id", id))
        appendChild(doc.createElementWithTextNode("message", message))
    }
}

private fun AppFunctionBehaviorHintsMetadataDocument.toXmlElement(
    doc: Document,
    elementName: String,
): Element {
    return doc.createElement(elementName).apply {
        appendChild(doc.createElementWithTextNode("id", id))
        appendChild(doc.createElementWithTextNode("isReadOnly", isReadOnly.toString()))
        appendChild(doc.createElementWithTextNode("isDestructive", isDestructive.toString()))
        appendChild(doc.createElementWithTextNode("isIdempotent", isIdempotent.toString()))
        appendChild(doc.createElementWithTextNode("isOpenWorld", isOpenWorld.toString()))
        appendChild(doc.createElementWithTextNode("isSelfConfirming", isSelfConfirming.toString()))
    }
}
// LINT.ThenChange(/appfunctions/appfunctions-testing/src/main/java/androidx/appfunctions/testing/internal/AppFunctionXmlParser.kt:app_function_xml_schema)
