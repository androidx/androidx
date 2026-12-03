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

package androidx.appfunctions.internal

import android.os.Build
import android.os.Bundle
import android.os.Parcel
import android.os.Parcelable
import androidx.annotation.RequiresApi
import androidx.appfunctions.AppFunctionData
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.lang.Double.doubleToLongBits
import java.lang.Float.floatToIntBits

/**
 * Encodes an [AppFunctionData] into a deterministic byte representation suitable for hashing.
 *
 * Encodes both [AppFunctionData.genericDocument] (converted via [GenericDocumentUtils.toBundle])
 * and [AppFunctionData.extras] with lexicographically sorted keys, 1-byte value type tags,
 * length-prefixed strings, arrays, and collections, and canonical IEEE 754 NaN bit patterns.
 * [Parcelable] values are encoded via [Parcel.writeParcelable] and [Parcel.marshall] bytes.
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal object AppFunctionDataCanonicalizer {

    // GenericDocumentUtils.toBundle allows up to 64 levels of nested GenericDocuments, and each
    // level expands to 4 levels of Bundle/List nesting here (document -> properties -> property
    // wrapper -> ArrayList of child documents), so 256 + 1 ensures valid GenericDocuments do
    // not hit this cap prematurely.
    private const val MAX_DEPTH = 257

    // Bundle value type tags
    private const val BUNDLE_TAG_NULL: Int = 0
    private const val BUNDLE_TAG_BUNDLE: Int = 1
    private const val BUNDLE_TAG_BOOLEAN: Int = 2
    private const val BUNDLE_TAG_BYTE: Int = 3
    private const val BUNDLE_TAG_CHAR: Int = 4
    private const val BUNDLE_TAG_SHORT: Int = 5
    private const val BUNDLE_TAG_INT: Int = 6
    private const val BUNDLE_TAG_LONG: Int = 7
    private const val BUNDLE_TAG_FLOAT: Int = 8
    private const val BUNDLE_TAG_DOUBLE: Int = 9
    private const val BUNDLE_TAG_STRING: Int = 10
    private const val BUNDLE_TAG_CHAR_SEQUENCE: Int = 11
    private const val BUNDLE_TAG_BOOLEAN_ARRAY: Int = 12
    private const val BUNDLE_TAG_BYTE_ARRAY: Int = 13
    private const val BUNDLE_TAG_CHAR_ARRAY: Int = 14
    private const val BUNDLE_TAG_SHORT_ARRAY: Int = 15
    private const val BUNDLE_TAG_INT_ARRAY: Int = 16
    private const val BUNDLE_TAG_LONG_ARRAY: Int = 17
    private const val BUNDLE_TAG_FLOAT_ARRAY: Int = 18
    private const val BUNDLE_TAG_DOUBLE_ARRAY: Int = 19
    private const val BUNDLE_TAG_OBJECT_ARRAY: Int = 20
    private const val BUNDLE_TAG_LIST: Int = 21
    private const val BUNDLE_TAG_PARCELABLE: Int = 22

    /**
     * Returns a deterministic byte representation of [data].
     *
     * @throws IllegalArgumentException if [data] contains a malformed [Bundle], a `null` [Bundle]
     *   key, an unsupported value type, a [Parcelable] that cannot be marshalled, or a nested
     *   [Bundle], array, or list exceeding the maximum nesting depth (256).
     */
    fun canonicalBytes(data: AppFunctionData): ByteArray {
        val baos = ByteArrayOutputStream()
        DataOutputStream(baos).use { out ->
            writeBundle(out, GenericDocumentUtils.toBundle(data.genericDocument), depth = 0)
            writeBundle(out, data.extras, depth = 0)
        }
        return baos.toByteArray()
    }

    private fun writeBundle(out: DataOutputStream, bundle: Bundle, depth: Int) {
        require(depth < MAX_DEPTH) { "Bundle is nested deeper than $MAX_DEPTH" }
        val keySet =
            try {
                bundle.keySet()
            } catch (e: RuntimeException) {
                throw IllegalArgumentException("Failed to unparcel Bundle keys", e)
            }
        val sortedKeys =
            keySet
                .map { key -> requireNotNull(key) { "Null Bundle key is not supported" } }
                .sorted()
        out.writeInt(sortedKeys.size)
        for (key in sortedKeys) {
            writeLengthPrefixedString(out, key)
            @Suppress("DEPRECATION")
            val value =
                try {
                    bundle.get(key)
                } catch (e: RuntimeException) {
                    throw IllegalArgumentException(
                        "Failed to unparcel Bundle value for key $key",
                        e,
                    )
                }
            writeBundleValue(out, value, depth)
        }
    }

    private fun writeBundleValue(out: DataOutputStream, value: Any?, depth: Int) {
        when (value) {
            null -> out.writeByte(BUNDLE_TAG_NULL)
            is Bundle -> {
                out.writeByte(BUNDLE_TAG_BUNDLE)
                writeBundle(out, value, depth + 1)
            }
            is Boolean -> {
                out.writeByte(BUNDLE_TAG_BOOLEAN)
                out.writeBoolean(value)
            }
            is Byte -> {
                out.writeByte(BUNDLE_TAG_BYTE)
                out.writeByte(value.toInt())
            }
            is Char -> {
                out.writeByte(BUNDLE_TAG_CHAR)
                out.writeChar(value.code)
            }
            is Short -> {
                out.writeByte(BUNDLE_TAG_SHORT)
                out.writeShort(value.toInt())
            }
            is Int -> {
                out.writeByte(BUNDLE_TAG_INT)
                out.writeInt(value)
            }
            is Long -> {
                out.writeByte(BUNDLE_TAG_LONG)
                out.writeLong(value)
            }
            is Float -> {
                out.writeByte(BUNDLE_TAG_FLOAT)
                out.writeInt(floatToIntBits(value))
            }
            is Double -> {
                out.writeByte(BUNDLE_TAG_DOUBLE)
                out.writeLong(doubleToLongBits(value))
            }
            is String -> {
                out.writeByte(BUNDLE_TAG_STRING)
                writeLengthPrefixedString(out, value)
            }
            is CharSequence -> {
                out.writeByte(BUNDLE_TAG_CHAR_SEQUENCE)
                writeLengthPrefixedString(out, value.toString())
            }
            is BooleanArray -> {
                out.writeByte(BUNDLE_TAG_BOOLEAN_ARRAY)
                out.writeInt(value.size)
                for (item in value) out.writeBoolean(item)
            }
            is ByteArray -> {
                out.writeByte(BUNDLE_TAG_BYTE_ARRAY)
                writeLengthPrefixedBytes(out, value)
            }
            is CharArray -> {
                out.writeByte(BUNDLE_TAG_CHAR_ARRAY)
                out.writeInt(value.size)
                for (item in value) out.writeChar(item.code)
            }
            is ShortArray -> {
                out.writeByte(BUNDLE_TAG_SHORT_ARRAY)
                out.writeInt(value.size)
                for (item in value) out.writeShort(item.toInt())
            }
            is IntArray -> {
                out.writeByte(BUNDLE_TAG_INT_ARRAY)
                out.writeInt(value.size)
                for (item in value) out.writeInt(item)
            }
            is LongArray -> {
                out.writeByte(BUNDLE_TAG_LONG_ARRAY)
                out.writeInt(value.size)
                for (item in value) out.writeLong(item)
            }
            is FloatArray -> {
                out.writeByte(BUNDLE_TAG_FLOAT_ARRAY)
                out.writeInt(value.size)
                for (item in value) out.writeInt(floatToIntBits(item))
            }
            is DoubleArray -> {
                out.writeByte(BUNDLE_TAG_DOUBLE_ARRAY)
                out.writeInt(value.size)
                for (item in value) out.writeLong(doubleToLongBits(item))
            }
            is Array<*> -> {
                require(depth < MAX_DEPTH) { "Array is nested deeper than $MAX_DEPTH" }
                out.writeByte(BUNDLE_TAG_OBJECT_ARRAY)
                out.writeInt(value.size)
                for (item in value) {
                    writeBundleValue(out, item, depth + 1)
                }
            }
            is List<*> -> {
                require(depth < MAX_DEPTH) { "List is nested deeper than $MAX_DEPTH" }
                out.writeByte(BUNDLE_TAG_LIST)
                out.writeInt(value.size)
                for (item in value) {
                    writeBundleValue(out, item, depth + 1)
                }
            }
            is Parcelable -> {
                out.writeByte(BUNDLE_TAG_PARCELABLE)
                writeLengthPrefixedBytes(out, marshallParcelable(value))
            }
            else ->
                throw IllegalArgumentException("Unsupported value type: ${value.javaClass.name}")
        }
    }

    private fun marshallParcelable(parcelable: Parcelable): ByteArray {
        val parcel = Parcel.obtain()
        return try {
            parcel.writeParcelable(parcelable, 0)
            parcel.marshall()
        } catch (e: RuntimeException) {
            throw IllegalArgumentException(
                "Cannot canonically encode Parcelable: ${parcelable.javaClass.name}",
                e,
            )
        } finally {
            parcel.recycle()
        }
    }

    private fun writeLengthPrefixedString(out: DataOutputStream, value: String) {
        out.writeInt(value.length)
        out.writeChars(value)
    }

    private fun writeLengthPrefixedBytes(out: DataOutputStream, bytes: ByteArray) {
        out.writeInt(bytes.size)
        out.write(bytes)
    }
}
