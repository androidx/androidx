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

package androidx.a2ui.compose.runtime.samples

import androidx.a2ui.compose.runtime.A2uiComponentProperties
import androidx.a2ui.compose.runtime.A2uiComponentScope
import androidx.a2ui.compose.runtime.A2uiProperty
import androidx.a2ui.compose.runtime.DynamicA2uiProperty
import androidx.a2ui.compose.runtime.StaticA2uiProperty
import androidx.a2ui.model.schema.A2uiAnySchema
import androidx.a2ui.model.schema.A2uiNumberSchema
import androidx.a2ui.model.schema.A2uiObjectSchema
import androidx.a2ui.model.schema.A2uiSchemaKeyword
import androidx.a2ui.model.schema.A2uiStringSchema
import androidx.a2ui.model.schema.commontypes.A2uiDataBindingSchema
import androidx.annotation.Sampled
import androidx.collection.intListOf
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable

@Sampled
fun A2uiPropertyStringSample() {
    // The agent sends literal strings: {"title": "Inbox", "subtitle": "3 unread messages"}.
    val titleProperty = A2uiProperty.string("title", required = true)
    // Property descriptions are included in the catalog schema that is sent to the agent. They can
    // tell the agent how to use a property, but they also increase the size of the schema.
    val subtitleProperty =
        A2uiProperty.string("subtitle", description = "A short text shown below the title.")

    // Not shown: the A2uiComponent that lists these properties and calls Header.
    @Composable
    fun Header(properties: A2uiComponentProperties) {
        val title = checkNotNull(properties[titleProperty]) { "title is required" }
        val subtitle = properties[subtitleProperty]
        Column {
            BasicText(title)
            if (subtitle != null) BasicText(subtitle)
        }
    }
}

@Sampled
fun A2uiPropertyNumberSample() {
    // The agent sends literal numbers: {"total": 5, "step": 2}.
    val totalProperty = A2uiProperty.number("total", required = true)
    val stepProperty = A2uiProperty.number("step", defaultValue = 1)

    // Not shown: the A2uiComponent that lists these properties and calls StepLabel.
    @Composable
    fun StepLabel(properties: A2uiComponentProperties) {
        val total = checkNotNull(properties[totalProperty]) { "total is required" }.toInt()
        // The default value is only declared to the agent, so apply it here.
        val step = properties[stepProperty]?.toInt() ?: 1
        BasicText("Step $step of $total")
    }
}

@Sampled
fun A2uiPropertyBooleanSample() {
    // The agent sends literal booleans: {"done": true, "wrap": false}.
    val doneProperty = A2uiProperty.boolean("done", required = true)
    val wrapProperty = A2uiProperty.booleanWithDefault("wrap", defaultValue = true)

    // Not shown: the A2uiComponent that lists these properties and calls TaskStatus.
    @Composable
    fun TaskStatus(properties: A2uiComponentProperties) {
        val done = checkNotNull(properties[doneProperty]) { "done is required" }
        // The default value is only declared to the agent, so apply it here.
        val wrap = properties[wrapProperty] ?: true
        BasicText(if (done) "Done" else "To do", softWrap = wrap)
    }
}

@Sampled
fun A2uiPropertyAnySample() {
    // The agent sends any JSON value, {"metadata": {"source": "web"}}, which is read as sent. If
    // its structure is known, use nestedObject() or custom() instead, so that it is validated.
    val metadataProperty = A2uiProperty.any("metadata")

    // Not shown: the A2uiComponent that lists metadataProperty in its properties and calls Debug.
    @Composable
    fun Debug(properties: A2uiComponentProperties) {
        val metadata: Any = properties[metadataProperty] ?: return
        BasicText(metadata.toString())
    }
}

@Sampled
fun A2uiPropertyNestedObjectSample() {
    // The agent sends an object: {"user": {"name": {"path": "/name"}, "role": "Admin"}}.
    val nameProperty = A2uiProperty.dynamicString("name", required = true)
    val roleProperty = A2uiProperty.string("role", required = true)
    val userProperty =
        A2uiProperty.nestedObject("user", listOf(nameProperty, roleProperty), required = true)

    // Not shown: the A2uiComponent that lists userProperty in its properties and calls UserLabel.
    @Composable
    fun A2uiComponentScope.UserLabel(properties: A2uiComponentProperties) {
        val user = checkNotNull(properties[userProperty]) { "user is required" }
        // The nested properties are read like the component's own.
        val name = user.bind(nameProperty) ?: return
        val role = checkNotNull(user[roleProperty]) { "role is required" }
        BasicText("$name ($role)")
    }
}

@Sampled
fun A2uiPropertyStringListSample() {
    // The agent sends a literal list of up to ten strings: {"items": ["Eggs", "Milk"]}.
    val itemsProperty = A2uiProperty.stringList("items", required = true, maxItems = 10)

    // Not shown: the A2uiComponent that lists itemsProperty in its properties and calls ItemList.
    @Composable
    fun ItemList(properties: A2uiComponentProperties) {
        // Validated against the schema, so there are never more than ten items.
        val items = checkNotNull(properties[itemsProperty]) { "items is required" }
        Column { items.forEach { BasicText(it) } }
    }
}

@Sampled
fun A2uiPropertyNumberListSample() {
    // The agent sends a literal list of at least one number: {"ratings": [4, 4.5]}.
    val ratingsProperty = A2uiProperty.numberList("ratings", required = true, minItems = 1)

    // Not shown: the A2uiComponent that lists ratingsProperty in its properties and calls Rating.
    @Composable
    fun Rating(properties: A2uiComponentProperties) {
        // Validated against the schema, so there is always at least one rating.
        val ratings = checkNotNull(properties[ratingsProperty]) { "ratings is required" }
        BasicText("Rated ${ratings.map { it.toDouble() }.average()}")
    }
}

@Sampled
fun A2uiPropertyBooleanListSample() {
    // The agent sends a literal list of exactly three booleans: {"answers": [true, false, true]}.
    val answersProperty =
        A2uiProperty.booleanList("answers", required = true, minItems = 3, maxItems = 3)

    // Not shown: the A2uiComponent that lists answersProperty in its properties and calls Answers.
    @Composable
    fun Answers(properties: A2uiComponentProperties) {
        // Validated against the schema, so there are always exactly three answers.
        val answers = checkNotNull(properties[answersProperty]) { "answers is required" }
        BasicText("${answers.count { it }} of ${answers.size} correct")
    }
}

@Sampled
fun A2uiPropertyAnyListSample() {
    // The items can be any JSON value, including lists and objects, and are read as sent:
    // {"cells": ["Apples", 3, true]}.
    val cellsProperty = A2uiProperty.anyList("cells", required = true)

    // Not shown: the A2uiComponent that lists cellsProperty in its properties and calls TableRow.
    @Composable
    fun TableRow(properties: A2uiComponentProperties) {
        val cells = checkNotNull(properties[cellsProperty]) { "cells is required" }
        BasicText(cells.joinToString(" | "))
    }
}

@Sampled
fun A2uiPropertyNestedObjectListSample() {
    // The agent sends a list of objects: {"rows": [{"label": "Size", "value": {"path": "/size"}}]}.
    val labelProperty = A2uiProperty.string("label", required = true)
    val valueProperty = A2uiProperty.dynamicString("value", required = true)
    val rowsProperty =
        A2uiProperty.nestedObjectList("rows", listOf(labelProperty, valueProperty), required = true)

    // Not shown: the A2uiComponent that lists rowsProperty in its properties and calls Details.
    @Composable
    fun A2uiComponentScope.Details(properties: A2uiComponentProperties) {
        val rows = checkNotNull(properties[rowsProperty]) { "rows is required" }
        Column {
            for (row in rows) {
                val label = checkNotNull(row[labelProperty]) { "label is required" }
                val value = row.bind(valueProperty) ?: continue
                BasicText("$label: $value")
            }
        }
    }
}

@Sampled
fun A2uiPropertyStringEnumSample() {
    // The agent sends one of the listed strings for each property: {"color": "Red", "size": "L"}.
    val colorProperty =
        A2uiProperty.stringEnum("color", enumValues = listOf("Red", "Blue"), required = true)
    val sizeProperty =
        A2uiProperty.stringEnum("size", enumValues = listOf("S", "M", "L"), defaultValue = "M")

    // Not shown: the A2uiComponent that lists these properties and calls VariantLabel.
    @Composable
    fun VariantLabel(properties: A2uiComponentProperties) {
        // Validated against the schema, so the color is always one of the listed strings.
        val color = checkNotNull(properties[colorProperty]) { "color is required" }
        // The default value is only declared to the agent, so apply it here.
        val size = properties[sizeProperty] ?: "M"
        BasicText("$color, size $size")
    }
}

@Sampled
fun A2uiPropertyNumberEnumSample() {
    // The agent sends one of the listed numbers for each property: {"hours": 1, "minutes": 30}.
    val hoursProperty =
        A2uiProperty.numberEnum("hours", enumValues = listOf(0, 1, 2), required = true)
    val minutesProperty =
        A2uiProperty.numberEnum("minutes", enumValues = intListOf(0, 15, 30), defaultValue = 0)

    // Not shown: the A2uiComponent that lists these properties and calls Reminder.
    @Composable
    fun Reminder(properties: A2uiComponentProperties) {
        // Validated against the schema, so the hours are always one of the listed numbers.
        val hours = checkNotNull(properties[hoursProperty]) { "hours is required" }.toInt()
        // The default value is only declared to the agent, so apply it here.
        val minutes = properties[minutesProperty]?.toInt() ?: 0
        BasicText("In $hours h $minutes min")
    }
}

@Sampled
fun A2uiPropertyEnumSample() {
    // The agent sends a string, {"orientation": "vertical"}, which is validated against the schema
    // and resolves to an enum entry.
    val orientationProperty =
        A2uiProperty.enum(
            "orientation",
            enumValues = Orientation.entries,
            mapToString = { it.name.lowercase() },
            convertFromString = { key -> Orientation.entries.find { it.name.lowercase() == key } },
            defaultValue = Orientation.Horizontal,
        )

    // Not shown: the A2uiComponent that lists orientationProperty in its properties and calls Line.
    @Composable
    fun Line(properties: A2uiComponentProperties) {
        // The default value is only declared to the agent, so apply it here.
        val orientation = properties[orientationProperty] ?: Orientation.Horizontal
        BasicText(if (orientation == Orientation.Vertical) "|" else "—")
    }
}

@Sampled
fun A2uiPropertyCustomSample() {
    data class Score(val home: Int, val away: Int)

    // The agent sends an object, {"score": {"home": 2, "away": 1}}, which resolves to a Score.
    val scoreSchema =
        A2uiObjectSchema(
            properties = mapOf("home" to A2uiNumberSchema(), "away" to A2uiNumberSchema()),
            required = setOf("home", "away"),
        )
    val scoreProperty: StaticA2uiProperty<Score> =
        A2uiProperty.custom(
            "score",
            schema = scoreSchema,
            // Has to convert every value that the schema accepts: returning null makes reading the
            // property throw.
            safeCast = { value ->
                val fields = value as? Map<*, *>
                val home = fields?.get("home") as? Number
                val away = fields?.get("away") as? Number
                if (home != null && away != null) Score(home.toInt(), away.toInt()) else null
            },
            required = true,
        )

    // Not shown: the A2uiComponent that lists scoreProperty in its properties and calls ScoreLabel.
    @Composable
    fun ScoreLabel(properties: A2uiComponentProperties) {
        val score = checkNotNull(properties[scoreProperty]) { "score is required" }
        BasicText("${score.home} : ${score.away}")
    }
}

@Sampled
fun A2uiPropertyDynamicSample() {
    // The agent sends a value, {"name": "Ana"}, or a data binding, {"name": {"path": "/name"}}.
    val nameProperty = A2uiProperty.dynamicString("name", required = true)
    val unreadProperty = A2uiProperty.dynamicNumber("unread")
    val onlineProperty = A2uiProperty.dynamicBoolean("online")

    // Not shown: the A2uiComponent that lists these properties and calls Contact.
    @Composable
    fun A2uiComponentScope.Contact(properties: A2uiComponentProperties) {
        // bind() returns a literal value as is, or looks up a data binding in the data model. It
        // returns null until the data arrives, and Contact recomposes when the data changes.
        val name = properties.bind(nameProperty) ?: return
        val unread = properties.bind(unreadProperty)?.toInt() ?: 0
        val online = properties.bind(onlineProperty) ?: false
        BasicText("$name: $unread unread, ${if (online) "online" else "offline"}")
    }
}

@Sampled
fun A2uiPropertyDynamicAnySample() {
    // The agent sends a literal, {"value": 42}, or a data binding, {"value": {"path": "/total"}}.
    val valueProperty = A2uiProperty.dynamicAny("value", required = true)

    // Not shown: the A2uiComponent that lists valueProperty in its properties and calls ValueLabel.
    @Composable
    fun A2uiComponentScope.ValueLabel(properties: A2uiComponentProperties) {
        // The value can have any type, such as a number or a string, so convert it to text here.
        val value: Any = properties.bind(valueProperty) ?: return
        BasicText(value.toString())
    }
}

@Sampled
fun A2uiPropertyDynamicStringListSample() {
    // The agent sends a list, {"tags": ["New"]}, or a data binding, {"tags": {"path": "/tags"}}.
    val tagsProperty = A2uiProperty.dynamicStringList("tags", required = true)

    // Not shown: the A2uiComponent that lists tagsProperty in its properties and calls Tags.
    @Composable
    fun A2uiComponentScope.Tags(properties: A2uiComponentProperties) {
        // bind() returns a literal list as is, or looks up a data binding in the data model. It
        // returns null until the data arrives, and Tags recomposes when the data changes.
        val tags = properties.bind(tagsProperty) ?: return
        BasicText(tags.joinToString())
    }
}

@Sampled
fun A2uiPropertyDynamicCustomSample() {
    // The agent sends a number, {"order": 1042}, a string, {"order": "A-1042"}, or a data binding,
    // {"order": {"path": "/order"}}.
    val numberStringOrBinding =
        // Keywords add JSON Schema rules. OneOf: the value has to match exactly one of the schemas.
        A2uiSchemaKeyword.OneOf(
            listOf(A2uiNumberSchema(), A2uiStringSchema(), A2uiDataBindingSchema())
        )
    val orderProperty: DynamicA2uiProperty<String> =
        A2uiProperty.dynamicCustom(
            "order",
            schema = A2uiAnySchema(keywords = listOf(numberStringOrBinding)),
            // Bound data is not validated, so check its type. Null reports it to the agent.
            safeCast = { if (it is Number || it is String) it.toString() else null },
            required = true,
        )

    // Not shown: the A2uiComponent that lists orderProperty in its properties and calls OrderLabel.
    @Composable
    fun A2uiComponentScope.OrderLabel(properties: A2uiComponentProperties) {
        val order = properties.bind(orderProperty) ?: return
        BasicText("Order $order")
    }
}
