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

@file:Suppress("NOTHING_TO_INLINE")

package androidx.compose.foundation.style

import androidx.collection.MutableScatterMap
import androidx.collection.MutableScatterSet
import androidx.collection.mutableScatterMapOf
import androidx.collection.mutableScatterSetOf
import kotlin.jvm.JvmInline

/** A useful type alias which for which map to use to store property values. */
@OptIn(ExperimentalFoundationStyleApi::class)
internal typealias StylePropertyMap<T> = MutableScatterMap<StyleProperty<T>, T>

/**
 * A class that is used to store the property values collected by t he [StylePropertyCollector]
 * indirectly used by the [StyleResolver].
 */
@ExperimentalFoundationStyleApi
@Suppress("UNCHECKED_CAST")
@JvmInline
internal value class StyleProperties(
    val properties: StylePropertyMap<Any?> = mutableScatterMapOf()
) {
    operator fun <T> get(property: StyleProperty<T>): T =
        (properties as StylePropertyMap<T>).getOrElse(property) { property.defaultValue() }

    operator fun <T> set(property: StyleProperty<T>, value: T) {
        (properties as StylePropertyMap<T>)[property] = value
    }

    fun <T> getOrNull(property: StyleProperty<T>): T? =
        (properties as StylePropertyMap<T>)[property]

    operator fun contains(property: StyleProperty<*>) =
        (property as StyleProperty<Any?>) in properties

    @Suppress("AsCollectionCall") fun keys() = properties.asMap().keys

    fun copy() = StyleProperties(properties.copy())

    fun clear() {
        properties.clear()
    }

    fun diffInto(
        other: StyleProperties,
        changes: MutableScatterSet<StyleProperty<*>>?,
    ): MutableScatterSet<StyleProperty<*>>? {
        // Defensively clearing the set. This should always come in as `null` or a clear set but
        // this
        // checking makes the code more resilient.
        changes.clearIfNotNull()

        if (other.properties === this.properties) return changes

        var newChanges = changes
        forEach { property, value ->
            val otherValue = other.getOrNull(property)
            if (otherValue == null || otherValue != value) {
                (newChanges ?: mutableScatterSetOf<StyleProperty<*>>().also { newChanges = it })
                    .add(property)
            }
        }
        other.forEach { property, _ ->
            if (property !in this) {
                (newChanges ?: mutableScatterSetOf<StyleProperty<*>>().also { newChanges = it })
                    .add(property)
            }
        }

        return newChanges
    }

    inline fun forEach(block: (StyleProperty<*>, value: Any?) -> Unit) {
        properties.forEach { property, value -> block(property, value) }
    }

    inline fun removeIf(block: (StyleProperty<*>) -> Boolean) {
        properties.removeIf { property, _ -> block(property) }
    }
}

@ExperimentalFoundationStyleApi
private fun StylePropertyMap<Any?>.copy(): StylePropertyMap<Any?> {
    val newMap = StylePropertyMap<Any?>()
    forEach { key, value -> newMap[key] = value }
    return newMap
}
