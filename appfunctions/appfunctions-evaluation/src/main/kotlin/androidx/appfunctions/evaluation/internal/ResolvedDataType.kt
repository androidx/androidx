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

package androidx.appfunctions.evaluation.internal

import android.os.Build
import android.os.Parcelable
import androidx.annotation.RequiresApi
import androidx.annotation.RestrictTo
import androidx.appfunctions.AppFunctionData
import androidx.appfunctions.metadata.AppFunctionObjectTypeMetadata
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull

/**
 * Data type of an AppFunction parameter, property, or return value in resolved form: a reference is
 * replaced by the type it refers to, and an allOf type by one object with all its properties.
 *
 * * Converts values of the type between JSON and [AppFunctionData].
 * * Has one subclass per kind of type. The subclass holds everything this library knows about the
 *   kind: how to read a value, how to write one, whether a call can pass one, and what describes it
 *   to a model.
 * * Created by [DataTypeResolver].
 * * Get the types of the parameters of an AppFunction from [resolveParameters].
 *
 * @property isNullable whether a value may be null, as declared where the type is used
 * @property description description of the value: of the parameter if it has one, else of the type
 *   where it is used, else of the type it refers to; empty if none has one
 */
@RequiresApi(Build.VERSION_CODES.BAKLAVA)
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public sealed class ResolvedDataType(
    public val isNullable: Boolean,
    public val description: String,
) {
    /**
     * Whether a call can pass a value of this type, i.e. a JSON value can be converted to it.
     *
     * * An object is supported if every property that a call has to pass is; its other properties
     *   may be unsupported.
     */
    public val isSupported: Boolean
        get() = describeUnsupported(path = "") == null

    /**
     * Returns why a call can't pass a value of this type, or null if it can.
     *
     * @param path path of the value in the text returned, e.g. `note`
     * @return a clause that names the value that can't be passed, e.g. `'note.icon' is a Parcelable
     *   (android.graphics.Bitmap)`, or null
     */
    public open fun describeUnsupported(path: String): String? = null

    /** Reads the value at [key] of [data] as JSON, or returns null if it isn't set or readable. */
    internal abstract fun read(data: AppFunctionData, key: String): JsonElement?

    /**
     * Reads the list of values of this type at [key] of [data] as JSON, or returns null if it isn't
     * set or this type can't be the item of a list.
     */
    internal open fun readList(data: AppFunctionData, key: String): JsonArray? = null

    /**
     * Sets [value] at [key] of [builder].
     *
     * @param path path of the value in error messages, e.g. `note.title`
     * @throws IllegalArgumentException if [value] isn't a value of this type
     */
    internal abstract fun write(
        builder: AppFunctionData.Builder,
        key: String,
        value: JsonElement,
        path: String,
    )

    /**
     * Sets [items] as a list of values of this type at [key] of [builder].
     *
     * @param path path of the list in error messages, e.g. `note.tags`
     * @throws IllegalArgumentException if an item isn't a value of this type, or this type can't be
     *   the item of a list
     */
    internal open fun writeList(
        builder: AppFunctionData.Builder,
        key: String,
        items: JsonArray,
        path: String,
    ) {
        throw unsupportedType(path)
    }

    /** A boolean. */
    public class BooleanType internal constructor(isNullable: Boolean, description: String) :
        ResolvedDataType(isNullable, description) {
        override fun read(data: AppFunctionData, key: String): JsonElement? =
            data.getBooleanOrNull(key)?.let { JsonPrimitive(it) }

        override fun readList(data: AppFunctionData, key: String): JsonArray? =
            data.getBooleanArray(key)?.let { values -> JsonArray(values.map { JsonPrimitive(it) }) }

        override fun write(
            builder: AppFunctionData.Builder,
            key: String,
            value: JsonElement,
            path: String,
        ) {
            builder.setBoolean(key, toBoolean(value, path))
        }

        override fun writeList(
            builder: AppFunctionData.Builder,
            key: String,
            items: JsonArray,
            path: String,
        ) {
            val values = convertItems(items, path, expected = "a boolean", ::toBoolean)
            builder.setBooleanArray(key, values.toBooleanArray())
        }
    }

    /**
     * A 32-bit integer.
     *
     * @property enumValues the only values allowed, or null if every value is allowed
     */
    public class IntType
    internal constructor(
        isNullable: Boolean,
        description: String,
        public val enumValues: List<Int>?,
    ) : ResolvedDataType(isNullable, description) {
        override fun read(data: AppFunctionData, key: String): JsonElement? =
            data.getIntOrNull(key)?.let { JsonPrimitive(it) }

        override fun readList(data: AppFunctionData, key: String): JsonArray? =
            data.getIntArray(key)?.let { values -> JsonArray(values.map { JsonPrimitive(it) }) }

        override fun write(
            builder: AppFunctionData.Builder,
            key: String,
            value: JsonElement,
            path: String,
        ) {
            builder.setInt(key, toInt(value, path))
        }

        override fun writeList(
            builder: AppFunctionData.Builder,
            key: String,
            items: JsonArray,
            path: String,
        ) {
            val values = convertItems(items, path, expected = "an integer", ::toInt)
            builder.setIntArray(key, values.toIntArray())
        }
    }

    /** A 64-bit integer. */
    public class LongType internal constructor(isNullable: Boolean, description: String) :
        ResolvedDataType(isNullable, description) {
        override fun read(data: AppFunctionData, key: String): JsonElement? =
            data.getLongOrNull(key)?.let { JsonPrimitive(it) }

        override fun readList(data: AppFunctionData, key: String): JsonArray? =
            data.getLongArray(key)?.let { values -> JsonArray(values.map { JsonPrimitive(it) }) }

        override fun write(
            builder: AppFunctionData.Builder,
            key: String,
            value: JsonElement,
            path: String,
        ) {
            builder.setLong(key, toLong(value, path))
        }

        override fun writeList(
            builder: AppFunctionData.Builder,
            key: String,
            items: JsonArray,
            path: String,
        ) {
            val values = convertItems(items, path, expected = "an integer", ::toLong)
            builder.setLongArray(key, values.toLongArray())
        }
    }

    /** A 32-bit floating-point number. */
    public class FloatType internal constructor(isNullable: Boolean, description: String) :
        ResolvedDataType(isNullable, description) {
        override fun read(data: AppFunctionData, key: String): JsonElement? =
            data.getFloatOrNull(key)?.let { numberToJson(it) }

        override fun readList(data: AppFunctionData, key: String): JsonArray? =
            data.getFloatArray(key)?.let { values -> JsonArray(values.map { numberToJson(it) }) }

        override fun write(
            builder: AppFunctionData.Builder,
            key: String,
            value: JsonElement,
            path: String,
        ) {
            builder.setFloat(key, toFloat(value, path))
        }

        override fun writeList(
            builder: AppFunctionData.Builder,
            key: String,
            items: JsonArray,
            path: String,
        ) {
            val values = convertItems(items, path, expected = "a number", ::toFloat)
            builder.setFloatArray(key, values.toFloatArray())
        }
    }

    /** A 64-bit floating-point number. */
    public class DoubleType internal constructor(isNullable: Boolean, description: String) :
        ResolvedDataType(isNullable, description) {
        override fun read(data: AppFunctionData, key: String): JsonElement? =
            data.getDoubleOrNull(key)?.let { numberToJson(it) }

        override fun readList(data: AppFunctionData, key: String): JsonArray? =
            data.getDoubleArray(key)?.let { values -> JsonArray(values.map { numberToJson(it) }) }

        override fun write(
            builder: AppFunctionData.Builder,
            key: String,
            value: JsonElement,
            path: String,
        ) {
            builder.setDouble(key, toDouble(value, path))
        }

        override fun writeList(
            builder: AppFunctionData.Builder,
            key: String,
            items: JsonArray,
            path: String,
        ) {
            val values = convertItems(items, path, expected = "a number", ::toDouble)
            builder.setDoubleArray(key, values.toDoubleArray())
        }
    }

    /**
     * A string.
     *
     * @property enumValues the only values allowed, or null if every value is allowed
     */
    public class StringType
    internal constructor(
        isNullable: Boolean,
        description: String,
        public val enumValues: List<String>?,
    ) : ResolvedDataType(isNullable, description) {
        override fun read(data: AppFunctionData, key: String): JsonElement? =
            data.getStringOrNull(key)?.let { JsonPrimitive(it) }

        override fun readList(data: AppFunctionData, key: String): JsonArray? =
            data.getStringList(key)?.let { values -> JsonArray(values.map { JsonPrimitive(it) }) }

        override fun write(
            builder: AppFunctionData.Builder,
            key: String,
            value: JsonElement,
            path: String,
        ) {
            builder.setString(key, toStringValue(value, path))
        }

        override fun writeList(
            builder: AppFunctionData.Builder,
            key: String,
            items: JsonArray,
            path: String,
        ) {
            builder.setStringList(
                key,
                convertItems(items, path, expected = "a string", ::toStringValue),
            )
        }
    }

    /** A byte array, which JSON carries as an array of numbers from -128 to 127. */
    public class BytesType internal constructor(isNullable: Boolean, description: String) :
        ResolvedDataType(isNullable, description) {
        override fun read(data: AppFunctionData, key: String): JsonElement? =
            data.getByteArrayOrNull(key)?.let { bytes ->
                JsonArray(bytes.map { JsonPrimitive(it.toInt()) })
            }

        override fun write(
            builder: AppFunctionData.Builder,
            key: String,
            value: JsonElement,
            path: String,
        ) {
            builder.setByteArray(key, toBytes(value, path))
        }
    }

    /**
     * A list.
     *
     * @property itemType type of every item
     */
    public class ArrayType
    internal constructor(
        isNullable: Boolean,
        description: String,
        public val itemType: ResolvedDataType,
    ) : ResolvedDataType(isNullable, description) {
        override fun describeUnsupported(path: String): String? =
            when (itemType) {
                // AppFunctionData holds neither of these.
                is ArrayType -> "'$path' is a list of lists"
                is BytesType -> "'$path' is a list of byte arrays"
                else -> itemType.describeUnsupported("$path[]")
            }

        override fun read(data: AppFunctionData, key: String): JsonElement? =
            itemType.readList(data, key)

        override fun write(
            builder: AppFunctionData.Builder,
            key: String,
            value: JsonElement,
            path: String,
        ) {
            val items = value as? JsonArray ?: throw typeMismatch(path, "an array", value)
            itemType.writeList(builder, key, items, path)
        }
    }

    /**
     * An object, e.g. an `@AppFunctionSerializable` class.
     *
     * @property isRecursive whether an object that contains this one has the same shared type, e.g.
     *   the `parent` of a `Folder` that is a `Folder`. Listing the properties of every nested
     *   object never ends for such a type, so stop at an object that has this set.
     */
    public class ObjectType
    internal constructor(
        isNullable: Boolean,
        description: String,
        private val metadata: AppFunctionObjectTypeMetadata,
        private val resolver: DataTypeResolver,
        /** Names of the shared types of this object and of the objects that contain it. */
        private val enclosingTypes: Set<String>,
        public val isRecursive: Boolean,
        /**
         * Why [AppFunctionData.Builder] can't build an object of this type, or null if it can.
         * Completes "'path' has the type Note, which ...".
         */
        private val buildProblem: String?,
    ) : ResolvedDataType(isNullable, description) {
        /** Qualified name of the class of the object, or null if the metadata has none. */
        internal val qualifiedName: String?
            get() = metadata.qualifiedName

        /**
         * Properties of the object, in the order the metadata lists them.
         *
         * * Resolved on first use, because an object may have a property of its own type.
         */
        public val properties: List<ResolvedProperty> by lazy {
            metadata.properties.map { (name, type) ->
                ResolvedProperty(
                    name = name,
                    type = resolver.resolve(type, enclosingTypes = enclosingTypes),
                    isRequired = name in metadata.required,
                )
            }
        }

        override fun describeUnsupported(path: String): String? =
            when {
                buildProblem != null -> "'$path' has the type $qualifiedName, which $buildProblem"
                // The object of the same type that contains this one has the same properties.
                isRecursive -> null
                // A property that may be left out doesn't keep a call from passing the object.
                else ->
                    properties
                        .filter { it.mustBePassed }
                        .firstNotNullOfOrNull { it.type.describeUnsupported("$path.${it.name}") }
            }

        override fun read(data: AppFunctionData, key: String): JsonElement? =
            data.getAppFunctionData(key)?.let { toJson(it) }

        override fun readList(data: AppFunctionData, key: String): JsonArray? =
            data.getAppFunctionDataList(key)?.let { items -> JsonArray(items.map { toJson(it) }) }

        override fun write(
            builder: AppFunctionData.Builder,
            key: String,
            value: JsonElement,
            path: String,
        ) {
            builder.setAppFunctionData(key, toData(value, path))
        }

        override fun writeList(
            builder: AppFunctionData.Builder,
            key: String,
            items: JsonArray,
            path: String,
        ) {
            builder.setAppFunctionDataList(
                key,
                convertItems(items, path, expected = "an object", ::toData),
            )
        }

        /** Converts [data], an object of this type, to JSON. */
        internal fun toJson(data: AppFunctionData): JsonObject = readProperties(data, properties)

        /**
         * Converts [value] to an object of this type.
         *
         * @throws IllegalArgumentException if [value] isn't an object of this type
         */
        internal fun toData(value: JsonElement, path: String): AppFunctionData {
            if (buildProblem != null) throw unsupportedType(path)
            val jsonObject = value as? JsonObject ?: throw typeMismatch(path, "an object", value)
            val builder = AppFunctionData.Builder(metadata, resolver.components)
            writeProperties(builder, jsonObject, properties, pathPrefix = "$path.")
            return builder.build()
        }
    }

    /**
     * An object of one of several types.
     *
     * @property alternatives the types an object may have
     */
    public class OneOfType
    internal constructor(
        isNullable: Boolean,
        description: String,
        public val alternatives: List<ObjectType>,
        private val resolver: DataTypeResolver,
    ) : ResolvedDataType(isNullable, description) {
        override fun describeUnsupported(path: String): String? {
            val reasons = alternatives.map { it.describeUnsupported(path) }
            return if (reasons.any { it == null }) {
                null
            } else {
                reasons.firstOrNull()
                    ?: "'$path' is one of several types, none of which is an object"
            }
        }

        override fun read(data: AppFunctionData, key: String): JsonElement? =
            data.getAppFunctionData(key)?.let { toJson(it) }

        override fun readList(data: AppFunctionData, key: String): JsonArray? =
            data.getAppFunctionDataList(key)?.let { items -> JsonArray(items.map { toJson(it) }) }

        override fun write(
            builder: AppFunctionData.Builder,
            key: String,
            value: JsonElement,
            path: String,
        ) {
            builder.setAppFunctionData(key, toData(value, path))
        }

        override fun writeList(
            builder: AppFunctionData.Builder,
            key: String,
            items: JsonArray,
            path: String,
        ) {
            builder.setAppFunctionDataList(
                key,
                convertItems(items, path, expected = "an object", ::toData),
            )
        }

        /** Converts [data] with the alternative it was built as, or to an empty object. */
        private fun toJson(data: AppFunctionData): JsonObject {
            val alternative =
                alternatives.firstOrNull { it.qualifiedName == data.qualifiedName }
                    ?: resolver.resolveObject(data.qualifiedName)
            return alternative?.toJson(data) ?: JsonObject(emptyMap())
        }

        private fun toData(value: JsonElement, path: String): AppFunctionData {
            val jsonObject = value as? JsonObject ?: throw typeMismatch(path, "an object", value)
            val alternative =
                findAlternative(jsonObject)
                    ?: throw IllegalArgumentException(
                        "Invalid value for '$path': it doesn't match any of the allowed object " +
                            "types"
                    )
            return alternative.toData(jsonObject, path)
        }

        /**
         * Returns the alternative that has every property of [jsonObject] and gets all its required
         * properties from it, preferring the one with the fewest properties, or null if there is
         * none.
         */
        private fun findAlternative(jsonObject: JsonObject): ObjectType? =
            alternatives
                .filter { alternative ->
                    val propertyNames = alternative.properties.mapTo(HashSet()) { it.name }
                    jsonObject.keys.all { it in propertyNames } &&
                        alternative.properties.all { property ->
                            !property.mustBePassed || jsonObject[property.name].isSet()
                        }
                }
                .minByOrNull { it.properties.size }
    }

    /** A [Parcelable], which a result shows as its `toString()` and a call can't pass. */
    public class ParcelableType
    internal constructor(
        isNullable: Boolean,
        description: String,
        /** Qualified name of the class. */
        private val qualifiedName: String,
    ) : ResolvedDataType(isNullable, description) {
        private val parcelableClass: Class<out Parcelable>? by lazy {
            runCatching { Class.forName(qualifiedName).asSubclass(Parcelable::class.java) }
                .getOrNull()
        }

        override fun describeUnsupported(path: String): String =
            "'$path' is a Parcelable ($qualifiedName)"

        override fun read(data: AppFunctionData, key: String): JsonElement? {
            val parcelableClass = parcelableClass ?: return null
            return data.getParcelable(key, parcelableClass)?.let { JsonPrimitive(it.toString()) }
        }

        override fun readList(data: AppFunctionData, key: String): JsonArray? {
            val parcelableClass = parcelableClass ?: return null
            return data.getParcelableList(key, parcelableClass)?.let { items ->
                JsonArray(items.map { JsonPrimitive(it.toString()) })
            }
        }

        override fun write(
            builder: AppFunctionData.Builder,
            key: String,
            value: JsonElement,
            path: String,
        ) {
            throw unsupportedType(path)
        }
    }

    /**
     * A type this library can neither read nor write, e.g. a reference to a type that the metadata
     * doesn't define.
     */
    public class UnsupportedType
    internal constructor(
        isNullable: Boolean,
        description: String,
        /** Completes "'path' ...", e.g. `has the type Note, which the metadata doesn't define`. */
        private val reason: String,
    ) : ResolvedDataType(isNullable, description) {
        override fun describeUnsupported(path: String): String = "'$path' $reason"

        override fun read(data: AppFunctionData, key: String): JsonElement? = null

        override fun write(
            builder: AppFunctionData.Builder,
            key: String,
            value: JsonElement,
            path: String,
        ) {
            throw unsupportedType(path)
        }
    }
}

/**
 * A named value of a [ResolvedDataType]: a parameter of an AppFunction or a property of an object.
 *
 * @property name name of the parameter or property
 * @property type type of the value
 * @property isRequired whether the metadata lists the parameter or property as required
 */
@RequiresApi(Build.VERSION_CODES.BAKLAVA)
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class ResolvedProperty
internal constructor(
    public val name: String,
    public val type: ResolvedDataType,
    public val isRequired: Boolean,
) {
    /**
     * Whether a call has to pass a value: the value is required and can't be null.
     *
     * * A required value that may be null can be left out; it then reads back as null.
     */
    public val mustBePassed: Boolean
        get() = isRequired && !type.isNullable
}

/**
 * Sets the [values] of [properties] on [builder].
 *
 * * A value that is null or missing is left unset.
 *
 * @param pathPrefix path of the object that has [properties], followed by a dot, or empty for the
 *   parameters of a function
 * @throws IllegalArgumentException if [values] names a property that isn't in [properties], lacks
 *   one that has to be passed, or has a value that doesn't match its type
 */
@RequiresApi(Build.VERSION_CODES.BAKLAVA)
internal fun writeProperties(
    builder: AppFunctionData.Builder,
    values: JsonObject,
    properties: List<ResolvedProperty>,
    pathPrefix: String,
) {
    val propertyNames = properties.mapTo(HashSet()) { it.name }
    for (name in values.keys) {
        require(name in propertyNames) { "Unknown parameter '$pathPrefix$name'" }
    }
    for (property in properties) {
        val path = pathPrefix + property.name
        val value = values[property.name]
        if (value == null || value is JsonNull) {
            // An unset value reads back as null, or as the function's default for the parameter.
            require(!property.mustBePassed) { "Missing required parameter '$path'" }
        } else {
            property.type.write(builder, property.name, value, path)
        }
    }
}

/** Reads the [properties] that are set on [data] as a JSON object. */
@RequiresApi(Build.VERSION_CODES.BAKLAVA)
internal fun readProperties(data: AppFunctionData, properties: List<ResolvedProperty>): JsonObject =
    buildJsonObject {
        for (property in properties) {
            if (!data.containsKey(property.name)) continue
            val value = property.type.read(data, property.name) ?: continue
            put(property.name, value)
        }
    }

/** Whether a JSON object has a value for a property: it names the property and isn't null. */
private fun JsonElement?.isSet(): Boolean = this != null && this !is JsonNull

/**
 * Converts every item of [items] with [convert], which gets the item and its path.
 *
 * @param expected what an item has to be, for the error message of a null item, e.g. `a string`
 */
private inline fun <T> convertItems(
    items: JsonArray,
    path: String,
    expected: String,
    convert: (JsonElement, String) -> T,
): List<T> = items.mapIndexed { index, item ->
    val itemPath = "$path[$index]"
    if (item is JsonNull) throw typeMismatch(itemPath, expected, item)
    convert(item, itemPath)
}

private fun toInt(value: JsonElement, path: String): Int {
    val primitive = value as? JsonPrimitive ?: throw typeMismatch(path, "an integer", value)
    if (primitive.isString) throw typeMismatch(path, "an integer", value)
    return primitive.intOrNull ?: throw typeMismatch(path, "an integer", value)
}

private fun toLong(value: JsonElement, path: String): Long {
    val primitive = value as? JsonPrimitive ?: throw typeMismatch(path, "an integer", value)
    if (primitive.isString) throw typeMismatch(path, "an integer", value)
    return primitive.longOrNull ?: throw typeMismatch(path, "an integer", value)
}

private fun toDouble(value: JsonElement, path: String): Double {
    val primitive = value as? JsonPrimitive ?: throw typeMismatch(path, "a number", value)
    if (primitive.isString) throw typeMismatch(path, "a number", value)
    return primitive.doubleOrNull?.takeIf { it.isFinite() }
        ?: throw typeMismatch(path, "a number", value)
}

private fun toFloat(value: JsonElement, path: String): Float {
    val primitive = value as? JsonPrimitive ?: throw typeMismatch(path, "a number", value)
    if (primitive.isString) throw typeMismatch(path, "a number", value)
    return primitive.floatOrNull?.takeIf { it.isFinite() }
        ?: throw typeMismatch(path, "a number in the Float range", value)
}

private fun toBoolean(value: JsonElement, path: String): Boolean {
    val primitive = value as? JsonPrimitive ?: throw typeMismatch(path, "a boolean", value)
    if (primitive.isString) throw typeMismatch(path, "a boolean", value)
    return primitive.booleanOrNull ?: throw typeMismatch(path, "a boolean", value)
}

private fun toStringValue(value: JsonElement, path: String): String {
    val primitive = value as? JsonPrimitive ?: throw typeMismatch(path, "a string", value)
    if (!primitive.isString) throw typeMismatch(path, "a string", value)
    return primitive.content
}

private fun toBytes(value: JsonElement, path: String): ByteArray {
    val array = value as? JsonArray ?: throw typeMismatch(path, "an array of bytes", value)
    return ByteArray(array.size) { index ->
        val itemPath = "$path[$index]"
        val item = array[index]
        val number = toInt(item, itemPath)
        if (number < Byte.MIN_VALUE || number > Byte.MAX_VALUE) {
            throw typeMismatch(itemPath, "a byte from -128 to 127", item)
        }
        number.toByte()
    }
}

private fun typeMismatch(path: String, expected: String, value: JsonElement) =
    IllegalArgumentException("Invalid value for '$path': expected $expected, got $value")

private fun unsupportedType(path: String) =
    IllegalArgumentException("Parameter '$path' has a type that can't be passed as JSON")

/** JSON has no literal for non-finite numbers, so they are written as strings. */
private fun numberToJson(value: Double): JsonPrimitive =
    if (value.isFinite()) JsonPrimitive(value) else JsonPrimitive(value.toString())

private fun numberToJson(value: Float): JsonPrimitive =
    if (value.isFinite()) JsonPrimitive(value) else JsonPrimitive(value.toString())
