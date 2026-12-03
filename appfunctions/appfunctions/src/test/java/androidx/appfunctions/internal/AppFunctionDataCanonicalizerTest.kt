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

import android.app.appsearch.GenericDocument
import android.net.Uri
import android.os.Bundle
import android.os.Parcel
import android.os.Parcelable
import androidx.appfunctions.AppFunctionData
import com.google.common.truth.Truth.assertThat
import java.io.Serializable
import kotlin.test.assertFailsWith
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(minSdk = 33)
class AppFunctionDataCanonicalizerTest {

    @Test
    fun canonicalBytes_sameValuesDifferentInsertionOrder_isIdentical() {
        val nestedA =
            AppFunctionData.Builder("Nested").setString("first", "one").setInt("second", 2).build()
        val nestedB =
            AppFunctionData.Builder("Nested").setInt("second", 2).setString("first", "one").build()

        val dataA =
            AppFunctionData.Builder("Params")
                .setString("noteTitle", "Groceries")
                .setInt("count", 3)
                .setBoolean("archive", true)
                .setDouble("score", 1.5)
                .setByteArray("blob", byteArrayOf(1, 2, 3))
                .setStringList("tags", listOf("a", "b"))
                .setAppFunctionData("nested", nestedA)
                .setParcelable("uri", Uri.parse("https://example.com/1"))
                .build()

        val dataB =
            AppFunctionData.Builder("Params")
                .setParcelable("uri", Uri.parse("https://example.com/1"))
                .setAppFunctionData("nested", nestedB)
                .setStringList("tags", listOf("a", "b"))
                .setByteArray("blob", byteArrayOf(1, 2, 3))
                .setDouble("score", 1.5)
                .setBoolean("archive", true)
                .setInt("count", 3)
                .setString("noteTitle", "Groceries")
                .build()

        assertThat(AppFunctionDataCanonicalizer.canonicalBytes(dataA))
            .isEqualTo(AppFunctionDataCanonicalizer.canonicalBytes(dataB))
    }

    @Test
    fun canonicalBytes_differentStringValues_differs() {
        val groceries = AppFunctionData.Builder("").setString("title", "Groceries").build()
        val taxReturn = AppFunctionData.Builder("").setString("title", "Tax Return").build()

        assertThat(AppFunctionDataCanonicalizer.canonicalBytes(groceries))
            .isNotEqualTo(AppFunctionDataCanonicalizer.canonicalBytes(taxReturn))
    }

    @Test
    fun canonicalBytes_differentTypesForSameKey_differs() {
        val asString = AppFunctionData.Builder("").setString("value", "1").build()
        val asInt = AppFunctionData.Builder("").setInt("value", 1).build()
        val asBoolean = AppFunctionData.Builder("").setBoolean("value", true).build()

        val stringBytes = AppFunctionDataCanonicalizer.canonicalBytes(asString)
        val intBytes = AppFunctionDataCanonicalizer.canonicalBytes(asInt)
        val boolBytes = AppFunctionDataCanonicalizer.canonicalBytes(asBoolean)

        assertThat(stringBytes).isNotEqualTo(intBytes)
        assertThat(stringBytes).isNotEqualTo(boolBytes)
        assertThat(intBytes).isNotEqualTo(boolBytes)
    }

    @Test
    fun canonicalBytes_differentArrayOrder_differs() {
        val ab = AppFunctionData.Builder("").setStringList("tags", listOf("a", "b")).build()
        val ba = AppFunctionData.Builder("").setStringList("tags", listOf("b", "a")).build()

        assertThat(AppFunctionDataCanonicalizer.canonicalBytes(ab))
            .isNotEqualTo(AppFunctionDataCanonicalizer.canonicalBytes(ba))
    }

    @Test
    fun canonicalBytes_differentParcelableValues_differs() {
        val uri1 =
            AppFunctionData.Builder("")
                .setParcelable("uri", Uri.parse("https://example.com/1"))
                .build()
        val uri2 =
            AppFunctionData.Builder("")
                .setParcelable("uri", Uri.parse("https://example.com/2"))
                .build()

        assertThat(AppFunctionDataCanonicalizer.canonicalBytes(uri1))
            .isNotEqualTo(AppFunctionDataCanonicalizer.canonicalBytes(uri2))
    }

    @Test
    fun canonicalBytes_emptyData_isDeterministic() {
        val empty1 = AppFunctionData.EMPTY
        val empty2 = AppFunctionData.Builder("").build()

        assertThat(AppFunctionDataCanonicalizer.canonicalBytes(empty1))
            .isEqualTo(AppFunctionDataCanonicalizer.canonicalBytes(empty2))
    }

    @Test
    fun canonicalBytes_unsupportedExtraType_throwsIllegalArgument() {
        val extras = Bundle().apply { putSerializable("custom", CustomSerializable("x")) }
        val data =
            AppFunctionData(
                GenericDocument.Builder<GenericDocument.Builder<*>>("", "", "").build(),
                extras,
            )

        assertFailsWith<IllegalArgumentException> {
            AppFunctionDataCanonicalizer.canonicalBytes(data)
        }
    }

    @Test
    fun canonicalBytes_unmarshallableParcelable_throwsIllegalArgument() {
        val extras = Bundle().apply { putParcelable("failing", FailingParcelable()) }
        val data =
            AppFunctionData(
                GenericDocument.Builder<GenericDocument.Builder<*>>("", "", "").build(),
                extras,
            )

        assertFailsWith<IllegalArgumentException> {
            AppFunctionDataCanonicalizer.canonicalBytes(data)
        }
    }

    @Test
    fun canonicalBytes_nullBundleKey_throwsIllegalArgument() {
        val extras = Bundle().apply { putString(null, "value") }
        val data =
            AppFunctionData(
                GenericDocument.Builder<GenericDocument.Builder<*>>("", "", "").build(),
                extras,
            )

        assertFailsWith<IllegalArgumentException> {
            AppFunctionDataCanonicalizer.canonicalBytes(data)
        }
    }

    @Test
    fun canonicalBytes_exceedsMaxBundleDepth_throwsIllegalArgument() {
        var nested = Bundle().apply { putString("leaf", "v") }
        repeat(257) {
            val parent = Bundle()
            parent.putBundle("child", nested)
            nested = parent
        }
        val data =
            AppFunctionData(
                GenericDocument.Builder<GenericDocument.Builder<*>>("", "", "").build(),
                nested,
            )

        assertFailsWith<IllegalArgumentException> {
            AppFunctionDataCanonicalizer.canonicalBytes(data)
        }
    }

    @Test
    fun canonicalBytes_deeplyNestedGenericDocument_succeeds() {
        var doc =
            GenericDocument.Builder<GenericDocument.Builder<*>>("", "leaf", "Leaf")
                .setPropertyString("key", "value")
                .setPropertyBytes("bytes", byteArrayOf(1))
                .build()
        // 63 wrappers + 1 leaf = 64 GenericDocument levels (GenericDocumentUtils.MAX_BUNDLE_DEPTH).
        repeat(63) { index ->
            doc =
                GenericDocument.Builder<GenericDocument.Builder<*>>("", "id-$index", "Node")
                    .setPropertyDocument("child", doc)
                    .build()
        }
        val data = AppFunctionData(doc, Bundle.EMPTY)

        assertThat(AppFunctionDataCanonicalizer.canonicalBytes(data)).isNotEmpty()
    }

    @Test
    fun canonicalBytes_differentParcelableClassesWithSamePayload_differs() {
        val extrasA = Bundle().apply { putParcelable("p", IntParcelableA(42)) }
        val extrasB = Bundle().apply { putParcelable("p", IntParcelableB(42)) }
        val emptyDoc = GenericDocument.Builder<GenericDocument.Builder<*>>("", "", "").build()

        val bytesA = AppFunctionDataCanonicalizer.canonicalBytes(AppFunctionData(emptyDoc, extrasA))
        val bytesB = AppFunctionDataCanonicalizer.canonicalBytes(AppFunctionData(emptyDoc, extrasB))

        assertThat(bytesA).isNotEqualTo(bytesB)
    }

    @Test
    fun canonicalBytes_distinctNaNBitPatterns_isIdentical() {
        val nan1 =
            AppFunctionData.Builder("").setDouble("d", Double.fromBits(0x7ff8000000000001L)).build()
        val nan2 =
            AppFunctionData.Builder("").setDouble("d", Double.fromBits(0x7ff8000000000002L)).build()

        assertThat(AppFunctionDataCanonicalizer.canonicalBytes(nan1))
            .isEqualTo(AppFunctionDataCanonicalizer.canonicalBytes(nan2))
    }

    @Test
    fun canonicalBytes_acrossParcelRoundTrip_isIdentical() {
        val original =
            AppFunctionData.Builder("Params")
                .setString("title", "Groceries")
                .setInt("count", 3)
                .setParcelable("uri", Uri.parse("https://example.com/1"))
                .build()

        val parcel = Parcel.obtain()
        val unparceledExtras =
            try {
                parcel.writeBundle(original.extras)
                parcel.setDataPosition(0)
                requireNotNull(parcel.readBundle(javaClass.classLoader))
            } finally {
                parcel.recycle()
            }
        val roundTripped = AppFunctionData(original.genericDocument, unparceledExtras)

        assertThat(AppFunctionDataCanonicalizer.canonicalBytes(original))
            .isEqualTo(AppFunctionDataCanonicalizer.canonicalBytes(roundTripped))
    }

    private class CustomSerializable(val value: String) : Serializable

    private class FailingParcelable : Parcelable {
        override fun describeContents(): Int = 0

        override fun writeToParcel(dest: Parcel, flags: Int) {
            throw RuntimeException("Cannot marshall")
        }
    }

    private class IntParcelableA(val value: Int) : Parcelable {
        override fun describeContents(): Int = 0

        override fun writeToParcel(dest: Parcel, flags: Int) {
            dest.writeInt(value)
        }
    }

    private class IntParcelableB(val value: Int) : Parcelable {
        override fun describeContents(): Int = 0

        override fun writeToParcel(dest: Parcel, flags: Int) {
            dest.writeInt(value)
        }
    }
}
