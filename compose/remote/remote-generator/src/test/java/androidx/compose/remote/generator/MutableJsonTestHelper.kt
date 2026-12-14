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

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject

/**
 * A JSON object that tests can edit in place before handing it to the schema parser, since
 * kotlinx-serialization's own [JsonObject] is immutable. Values are [MutableJsonObject],
 * [MutableJsonArray] or [JsonPrimitive].
 */
internal class MutableJsonObject(private val entries: MutableMap<String, Any> = linkedMapOf()) {
    fun get(key: String): Any? = entries[key]

    fun getObject(key: String): MutableJsonObject = entries.getValue(key) as MutableJsonObject

    fun optObject(key: String): MutableJsonObject? = entries[key] as? MutableJsonObject

    fun getArray(key: String): MutableJsonArray = entries.getValue(key) as MutableJsonArray

    fun getString(key: String): String = (entries.getValue(key) as JsonPrimitive).content

    fun getInt(key: String): Int = (entries.getValue(key) as JsonPrimitive).int

    /** Sets [key] to [value]. A null [value] removes the key, because the schema has no nulls. */
    fun put(key: String, value: Any?): MutableJsonObject {
        if (value == null) entries.remove(key) else entries[key] = toMutableJson(value)
        return this
    }

    fun remove(key: String): Any? = entries.remove(key)

    fun toJsonElement(): JsonObject = JsonObject(entries.mapValues { (_, v) -> toJsonElement(v) })

    override fun toString(): String = toJsonElement().toString()

    companion object {
        fun parse(jsonText: String): MutableJsonObject =
            toMutableJson(Json.parseToJsonElement(jsonText).jsonObject) as MutableJsonObject
    }
}

/** The array counterpart of [MutableJsonObject]. */
internal class MutableJsonArray(private val items: MutableList<Any> = mutableListOf()) {
    fun length(): Int = items.size

    fun getObject(index: Int): MutableJsonObject = items[index] as MutableJsonObject

    /** Appends [value]. */
    fun put(value: Any): MutableJsonArray {
        items.add(toMutableJson(value))
        return this
    }

    /** Replaces the item at [index], or appends [value] when [index] equals [length]. */
    fun put(index: Int, value: Any): MutableJsonArray {
        if (index == items.size) items.add(toMutableJson(value))
        else items[index] = toMutableJson(value)
        return this
    }

    fun remove(index: Int): Any = items.removeAt(index)

    fun toJsonElement(): JsonArray = JsonArray(items.map(::toJsonElement))

    override fun toString(): String = toJsonElement().toString()
}

private fun toMutableJson(value: Any): Any =
    when (value) {
        is MutableJsonObject,
        is MutableJsonArray,
        is JsonPrimitive -> value
        is JsonObject ->
            MutableJsonObject(value.mapValuesTo(linkedMapOf()) { toMutableJson(it.value) })
        is JsonArray -> MutableJsonArray(value.mapTo(mutableListOf(), ::toMutableJson))
        is String -> JsonPrimitive(value)
        is Number -> JsonPrimitive(value)
        is Boolean -> JsonPrimitive(value)
        else -> error("Unsupported JSON test value: $value")
    }

private fun toJsonElement(value: Any): JsonElement =
    when (value) {
        is MutableJsonObject -> value.toJsonElement()
        is MutableJsonArray -> value.toJsonElement()
        else -> value as JsonPrimitive
    }
