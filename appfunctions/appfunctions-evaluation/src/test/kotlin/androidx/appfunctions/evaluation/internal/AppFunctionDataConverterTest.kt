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

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import androidx.appfunctions.AppFunctionData
import androidx.appfunctions.AppFunctionInvalidArgumentException
import androidx.appfunctions.ExecuteAppFunctionResponse
import androidx.appfunctions.metadata.AppFunctionAllOfTypeMetadata
import androidx.appfunctions.metadata.AppFunctionDataTypeMetadata
import androidx.appfunctions.metadata.AppFunctionIntTypeMetadata
import androidx.appfunctions.metadata.AppFunctionMetadata
import androidx.appfunctions.metadata.AppFunctionObjectTypeMetadata
import androidx.appfunctions.metadata.AppFunctionOneOfTypeMetadata
import androidx.appfunctions.metadata.AppFunctionParcelableTypeMetadata
import androidx.appfunctions.metadata.AppFunctionStringTypeMetadata
import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.truth.Expect
import com.google.common.truth.Truth.assertThat
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(minSdk = Build.VERSION_CODES.BAKLAVA)
class AppFunctionDataConverterTest {

    @get:Rule val expect: Expect = Expect.create()

    /** `Note(title: String, rating: Float?, tags: List<String>?)`; only `title` is required. */
    private val noteType =
        objectType(
            "com.example.Note",
            properties =
                mapOf(
                    "title" to stringType(),
                    "rating" to floatType(),
                    "tags" to arrayType(stringType()),
                ),
            required = listOf("title"),
        )

    /** `TextNote(title: String, body: String?)`; only `title` is required. */
    private val textNoteType =
        objectType(
            "com.example.TextNote",
            properties = mapOf("title" to stringType(), "body" to stringType()),
            required = listOf("title"),
        )

    /** `ChecklistNote(title: String, items: List<String>?)`; only `title` is required. */
    private val checklistNoteType =
        objectType(
            "com.example.ChecklistNote",
            properties = mapOf("title" to stringType(), "items" to arrayType(stringType())),
            required = listOf("title"),
        )

    /** `SearchFilter(query: String?)`; nothing is required. */
    private val searchFilterType =
        objectType("com.example.SearchFilter", properties = mapOf("query" to stringType()))

    /** One of [textNoteType], [checklistNoteType] and [searchFilterType]. */
    private val noteItemType =
        AppFunctionOneOfTypeMetadata(
            matchOneOf = listOf(textNoteType, checklistNoteType, searchFilterType),
            qualifiedName = "com.example.NoteItem",
            isNullable = false,
        )

    /** `Pinned(pinned: Boolean?)`, a shared data type of [pinnedNoteComponents]. */
    private val pinnedType =
        objectType("com.example.Pinned", properties = mapOf("pinned" to booleanType()))

    /** All of [noteType] and a reference to [pinnedType]. */
    private val pinnedNoteType =
        AppFunctionAllOfTypeMetadata(
            matchAll = listOf(noteType, referenceType("com.example.Pinned")),
            qualifiedName = "com.example.PinnedNote",
            isNullable = false,
        )

    private val pinnedNoteComponents = mapOf("com.example.Pinned" to pinnedType)

    /**
     * Shared data types with an allOf type whose only part refers to another allOf type. The
     * compiler emits these for a class whose superclass has a superclass, here `SharedPinnedNote :
     * PinnedBase : Identified`.
     */
    private val sharedPinnedNoteComponents =
        mapOf(
            "com.example.Identified" to
                objectType("com.example.Identified", properties = mapOf("id" to stringType())),
            "com.example.PinnedBase" to
                AppFunctionAllOfTypeMetadata(
                    matchAll =
                        listOf(
                            referenceType("com.example.Identified"),
                            objectType(
                                "com.example.PinnedBase",
                                properties =
                                    mapOf("pinned" to booleanType(), "sharedWith" to stringType()),
                            ),
                        ),
                    qualifiedName = "com.example.PinnedBase",
                    isNullable = true,
                ),
            "com.example.SharedPinnedNote" to
                AppFunctionAllOfTypeMetadata(
                    matchAll = listOf(referenceType("com.example.PinnedBase")),
                    qualifiedName = "com.example.SharedPinnedNote",
                    isNullable = true,
                ),
        )

    // jsonObjectToAppFunctionData: a value of each type

    @Test
    fun jsonObjectToAppFunctionData_stringArgument_setsString() {
        val function = appFunction("createNote", parameter("title", stringType()))

        val data = convert(function, """{"title": "Milk"}""")

        assertThat(data.getString("title")).isEqualTo("Milk")
    }

    @Test
    fun jsonObjectToAppFunctionData_stringOfEnum_setsString() {
        val function = appFunction("createNote", parameter("priority", priorityType()))

        val data = convert(function, """{"priority": "HIGH"}""")

        assertThat(data.getString("priority")).isEqualTo("HIGH")
    }

    @Test
    fun jsonObjectToAppFunctionData_intArgument_setsInt() {
        val function = appFunction("createNote", parameter("count", intType()))

        val data = convert(function, """{"count": 2147483647}""")

        assertThat(data.getInt("count")).isEqualTo(Int.MAX_VALUE)
    }

    @Test
    fun jsonObjectToAppFunctionData_longArgument_setsLongWithoutRounding() {
        val function = appFunction("createNote", parameter("timestamp", longType()))

        val data = convert(function, """{"timestamp": 9223372036854775807}""")

        assertThat(data.getLong("timestamp")).isEqualTo(Long.MAX_VALUE)
    }

    @Test
    fun jsonObjectToAppFunctionData_floatArgument_setsFloat() {
        val function = appFunction("createNote", parameter("rating", floatType()))

        val data = convert(function, """{"rating": 4.5}""")

        assertThat(data.getFloat("rating")).isEqualTo(4.5f)
    }

    @Test
    fun jsonObjectToAppFunctionData_doubleArgument_setsDouble() {
        val function = appFunction("createNote", parameter("ratio", doubleType()))

        val data = convert(function, """{"ratio": 0.1}""")

        assertThat(data.getDouble("ratio")).isEqualTo(0.1)
    }

    @Test
    fun jsonObjectToAppFunctionData_integerLiteralForDouble_setsDouble() {
        val function = appFunction("createNote", parameter("ratio", doubleType()))

        val data = convert(function, """{"ratio": 4}""")

        assertThat(data.getDouble("ratio")).isEqualTo(4.0)
    }

    @Test
    fun jsonObjectToAppFunctionData_exponentLiteralForDouble_setsDouble() {
        val function = appFunction("createNote", parameter("ratio", doubleType()))

        val data = convert(function, """{"ratio": 1.5e3}""")

        assertThat(data.getDouble("ratio")).isEqualTo(1500.0)
    }

    @Test
    fun jsonObjectToAppFunctionData_booleanArgument_setsBoolean() {
        val function = appFunction("createNote", parameter("pinned", booleanType()))

        val data = convert(function, """{"pinned": true}""")

        assertThat(data.getBoolean("pinned")).isTrue()
    }

    @Test
    fun jsonObjectToAppFunctionData_arrayOfNumbersForBytes_setsByteArray() {
        val function = appFunction("createNote", parameter("data", bytesType()))

        val data = convert(function, """{"data": [1, -2, 127, -128]}""")

        assertThat(data.getByteArray("data")).isEqualTo(byteArrayOf(1, -2, 127, -128))
    }

    @Test
    fun jsonObjectToAppFunctionData_objectArgument_setsNestedData() {
        val function = appFunction("createNote", parameter("note", noteType))

        val data =
            convert(function, """{"note": {"title": "Milk", "rating": 4.5, "tags": ["food"]}}""")

        val note = checkNotNull(data.getAppFunctionData("note"))
        assertThat(note.qualifiedName).isEqualTo("com.example.Note")
        assertThat(note.getString("title")).isEqualTo("Milk")
        assertThat(note.getFloat("rating")).isEqualTo(4.5f)
        assertThat(note.getStringList("tags")).containsExactly("food")
    }

    @Test
    fun jsonObjectToAppFunctionData_arrayOfStrings_setsStringList() {
        val function = appFunction("createNote", parameter("tags", arrayType(stringType())))

        val data = convert(function, """{"tags": ["food", "home"]}""")

        assertThat(data.getStringList("tags")).containsExactly("food", "home").inOrder()
    }

    @Test
    fun jsonObjectToAppFunctionData_arrayOfInts_setsIntArray() {
        val function = appFunction("createNote", parameter("counts", arrayType(intType())))

        val data = convert(function, """{"counts": [1, -2, 2147483647]}""")

        assertThat(data.getIntArray("counts")?.toList())
            .containsExactly(1, -2, Int.MAX_VALUE)
            .inOrder()
    }

    @Test
    fun jsonObjectToAppFunctionData_arrayOfLongs_setsLongArray() {
        val function = appFunction("createNote", parameter("ids", arrayType(longType())))

        val data = convert(function, """{"ids": [9007199254740993, -1]}""")

        assertThat(data.getLongArray("ids")?.toList())
            .containsExactly(9007199254740993L, -1L)
            .inOrder()
    }

    @Test
    fun jsonObjectToAppFunctionData_arrayOfFloats_setsFloatArray() {
        val function = appFunction("createNote", parameter("ratings", arrayType(floatType())))

        val data = convert(function, """{"ratings": [0.5, 4]}""")

        assertThat(data.getFloatArray("ratings")?.toList()).containsExactly(0.5f, 4f).inOrder()
    }

    @Test
    fun jsonObjectToAppFunctionData_arrayOfDoubles_setsDoubleArray() {
        val function = appFunction("createNote", parameter("ratios", arrayType(doubleType())))

        val data = convert(function, """{"ratios": [0.1, 2.5]}""")

        assertThat(data.getDoubleArray("ratios")?.toList()).containsExactly(0.1, 2.5).inOrder()
    }

    @Test
    fun jsonObjectToAppFunctionData_arrayOfBooleans_setsBooleanArray() {
        val function = appFunction("createNote", parameter("flags", arrayType(booleanType())))

        val data = convert(function, """{"flags": [true, false, true]}""")

        assertThat(data.getBooleanArray("flags")?.toList())
            .containsExactly(true, false, true)
            .inOrder()
    }

    @Test
    fun jsonObjectToAppFunctionData_arrayOfObjects_setsDataList() {
        val function = appFunction("createNotes", parameter("notes", arrayType(noteType)))

        val data =
            convert(function, """{"notes": [{"title": "Milk"}, {"title": "Eggs", "rating": 2}]}""")

        val notes = checkNotNull(data.getAppFunctionDataList("notes"))
        assertThat(notes.map { it.getString("title") }).containsExactly("Milk", "Eggs").inOrder()
        assertThat(notes[1].getFloat("rating")).isEqualTo(2f)
    }

    @Test
    fun jsonObjectToAppFunctionData_emptyArray_setsEmptyList() {
        val function = appFunction("createNote", parameter("tags", arrayType(stringType())))

        val data = convert(function, """{"tags": []}""")

        assertThat(data.getStringList("tags")).isEmpty()
    }

    // jsonObjectToAppFunctionData: values that the function doesn't declare

    @Test
    fun jsonObjectToAppFunctionData_argumentThatIsNotAParameter_throws() {
        val function = appFunction("createNote", parameter("count", intType()))

        val error = conversionError(function, """{"count": 1, "color": "red"}""")

        assertThat(error).hasMessageThat().isEqualTo("Unknown parameter 'color'")
    }

    @Test
    fun jsonObjectToAppFunctionData_nullForArgumentThatIsNotAParameter_throws() {
        val function = appFunction("createNote", parameter("count", intType()))

        val error = conversionError(function, """{"count": 1, "color": null}""")

        assertThat(error).hasMessageThat().isEqualTo("Unknown parameter 'color'")
    }

    @Test
    fun jsonObjectToAppFunctionData_misspelledRequiredParameter_throwsForTheUnknownName() {
        val function =
            appFunction("createNote", parameter("title", stringType(), isRequired = true))

        val error = conversionError(function, """{"titel": "Milk"}""")

        assertThat(error).hasMessageThat().isEqualTo("Unknown parameter 'titel'")
    }

    @Test
    fun jsonObjectToAppFunctionData_propertyThatIsNotInObjectType_throwsWithItsPath() {
        val function = appFunction("createNote", parameter("note", noteType))

        val error = conversionError(function, """{"note": {"title": "Milk", "color": "red"}}""")

        assertThat(error).hasMessageThat().isEqualTo("Unknown parameter 'note.color'")
    }

    @Test
    fun jsonObjectToAppFunctionData_propertyThatIsNotInTypeOfListItem_throwsWithIndexedPath() {
        val function = appFunction("createNotes", parameter("notes", arrayType(noteType)))

        val error =
            conversionError(
                function,
                """{"notes": [{"title": "Milk"}, {"title": "Eggs", "color": "red"}]}""",
            )

        assertThat(error).hasMessageThat().isEqualTo("Unknown parameter 'notes[1].color'")
    }

    @Test
    fun jsonObjectToAppFunctionData_propertyThatIsNotInReferencedType_throwsWithItsPath() {
        val function =
            appFunction(
                "createNote",
                parameter("note", referenceType("com.example.Note")),
                components = mapOf("com.example.Note" to noteType),
            )

        val error = conversionError(function, """{"note": {"title": "Milk", "color": "red"}}""")

        assertThat(error).hasMessageThat().isEqualTo("Unknown parameter 'note.color'")
    }

    @Test
    fun jsonObjectToAppFunctionData_propertyThatIsInNoPartOfAllOf_throwsWithItsPath() {
        val function =
            appFunction(
                "createNote",
                parameter("note", pinnedNoteType),
                components = pinnedNoteComponents,
            )

        val error =
            conversionError(
                function,
                """{"note": {"title": "Milk", "pinned": true, "color": "red"}}""",
            )

        assertThat(error).hasMessageThat().isEqualTo("Unknown parameter 'note.color'")
    }

    // jsonObjectToAppFunctionData: values that are left unset

    @Test
    fun jsonObjectToAppFunctionData_optionalParameterNotPassed_isLeftUnset() {
        val function =
            appFunction(
                "createNote",
                parameter("title", stringType()),
                parameter("timestamp", longType()),
            )

        val data = convert(function, """{"title": "Milk"}""")

        assertThat(data.containsKey("timestamp")).isFalse()
    }

    @Test
    fun jsonObjectToAppFunctionData_nullForOptionalParameter_isLeftUnset() {
        val function = appFunction("createNote", parameter("timestamp", longType()))

        val data = convert(function, """{"timestamp": null}""")

        assertThat(data.containsKey("timestamp")).isFalse()
    }

    @Test
    fun jsonObjectToAppFunctionData_nullForRequiredNullableParameter_isLeftUnset() {
        val function =
            appFunction(
                "createNote",
                parameter("title", stringType(isNullable = true), isRequired = true),
            )

        val data = convert(function, """{"title": null}""")

        assertThat(data.containsKey("title")).isFalse()
    }

    @Test
    fun jsonObjectToAppFunctionData_requiredNullableParameterNotPassed_isLeftUnset() {
        val function =
            appFunction(
                "createNote",
                parameter("title", stringType(isNullable = true), isRequired = true),
            )

        val data = convert(function, "{}")

        assertThat(data.containsKey("title")).isFalse()
    }

    // jsonObjectToAppFunctionData: missing required values

    @Test
    fun jsonObjectToAppFunctionData_requiredParameterNotPassed_throws() {
        val function = appFunction("createNote", parameter("count", intType(), isRequired = true))

        val error = conversionError(function, "{}")

        assertThat(error).hasMessageThat().isEqualTo("Missing required parameter 'count'")
    }

    @Test
    fun jsonObjectToAppFunctionData_nullForRequiredParameter_throws() {
        val function = appFunction("createNote", parameter("count", intType(), isRequired = true))

        val error = conversionError(function, """{"count": null}""")

        assertThat(error).hasMessageThat().isEqualTo("Missing required parameter 'count'")
    }

    @Test
    fun jsonObjectToAppFunctionData_requiredPropertyOfObjectNotPassed_throwsWithItsPath() {
        val function = appFunction("createNote", parameter("note", noteType))

        val error = conversionError(function, """{"note": {"rating": 1.0}}""")

        assertThat(error).hasMessageThat().isEqualTo("Missing required parameter 'note.title'")
    }

    @Test
    fun jsonObjectToAppFunctionData_nullForRequiredPropertyOfObject_throwsWithItsPath() {
        val function = appFunction("createNote", parameter("note", noteType))

        val error = conversionError(function, """{"note": {"title": null}}""")

        assertThat(error).hasMessageThat().isEqualTo("Missing required parameter 'note.title'")
    }

    @Test
    fun jsonObjectToAppFunctionData_requiredPropertyOfListItemNotPassed_throwsWithIndexedPath() {
        val function = appFunction("createNotes", parameter("notes", arrayType(noteType)))

        val error = conversionError(function, """{"notes": [{"title": "Milk"}, {"rating": 1}]}""")

        assertThat(error).hasMessageThat().isEqualTo("Missing required parameter 'notes[1].title'")
    }

    // jsonObjectToAppFunctionData: values of the wrong JSON type

    @Test
    fun jsonObjectToAppFunctionData_fractionalNumberForInt_throwsInsteadOfTruncating() {
        val function = appFunction("createNote", parameter("count", intType()))

        val error = conversionError(function, """{"count": 2.7}""")

        assertThat(error)
            .hasMessageThat()
            .isEqualTo("Invalid value for 'count': expected an integer, got 2.7")
    }

    @Test
    fun jsonObjectToAppFunctionData_stringForInt_throwsInsteadOfParsing() {
        val function = appFunction("createNote", parameter("count", intType()))

        val error = conversionError(function, """{"count": "2"}""")

        assertThat(error)
            .hasMessageThat()
            .isEqualTo("Invalid value for 'count': expected an integer, got \"2\"")
    }

    @Test
    fun jsonObjectToAppFunctionData_numberOutsideIntRange_throws() {
        val function = appFunction("createNote", parameter("count", intType()))

        val error = conversionError(function, """{"count": 3000000000}""")

        assertThat(error)
            .hasMessageThat()
            .isEqualTo("Invalid value for 'count': expected an integer, got 3000000000")
    }

    @Test
    fun jsonObjectToAppFunctionData_fractionalNumberForLong_throws() {
        val function = appFunction("createNote", parameter("timestamp", longType()))

        val error = conversionError(function, """{"timestamp": 1.5}""")

        assertThat(error)
            .hasMessageThat()
            .isEqualTo("Invalid value for 'timestamp': expected an integer, got 1.5")
    }

    @Test
    fun jsonObjectToAppFunctionData_numberOutsideLongRange_throws() {
        val function = appFunction("createNote", parameter("timestamp", longType()))

        val error = conversionError(function, """{"timestamp": 9223372036854775808}""")

        assertThat(error)
            .hasMessageThat()
            .isEqualTo(
                "Invalid value for 'timestamp': expected an integer, got 9223372036854775808"
            )
    }

    @Test
    fun jsonObjectToAppFunctionData_stringForDouble_throws() {
        val function = appFunction("createNote", parameter("ratio", doubleType()))

        val error = conversionError(function, """{"ratio": "0.5"}""")

        assertThat(error)
            .hasMessageThat()
            .isEqualTo("Invalid value for 'ratio': expected a number, got \"0.5\"")
    }

    @Test
    fun jsonObjectToAppFunctionData_numberOutsideDoubleRange_throws() {
        val function = appFunction("createNote", parameter("ratio", doubleType()))

        val error = conversionError(function, """{"ratio": 1e999}""")

        assertThat(error)
            .hasMessageThat()
            .isEqualTo("Invalid value for 'ratio': expected a number, got 1e999")
    }

    @Test
    fun jsonObjectToAppFunctionData_stringForFloat_throws() {
        val function = appFunction("createNote", parameter("rating", floatType()))

        val error = conversionError(function, """{"rating": "4.5"}""")

        assertThat(error)
            .hasMessageThat()
            .isEqualTo("Invalid value for 'rating': expected a number, got \"4.5\"")
    }

    @Test
    fun jsonObjectToAppFunctionData_numberOutsideFloatRange_throws() {
        val function = appFunction("createNote", parameter("rating", floatType()))

        val error = conversionError(function, """{"rating": 1e39}""")

        assertThat(error)
            .hasMessageThat()
            .isEqualTo("Invalid value for 'rating': expected a number in the Float range, got 1e39")
    }

    @Test
    fun jsonObjectToAppFunctionData_stringForBoolean_throws() {
        val function = appFunction("createNote", parameter("pinned", booleanType()))

        val error = conversionError(function, """{"pinned": "true"}""")

        assertThat(error)
            .hasMessageThat()
            .isEqualTo("Invalid value for 'pinned': expected a boolean, got \"true\"")
    }

    @Test
    fun jsonObjectToAppFunctionData_numberForBoolean_throws() {
        val function = appFunction("createNote", parameter("pinned", booleanType()))

        val error = conversionError(function, """{"pinned": 1}""")

        assertThat(error)
            .hasMessageThat()
            .isEqualTo("Invalid value for 'pinned': expected a boolean, got 1")
    }

    @Test
    fun jsonObjectToAppFunctionData_numberForString_throwsInsteadOfStringifying() {
        val function = appFunction("createNote", parameter("title", stringType()))

        val error = conversionError(function, """{"title": 5}""")

        assertThat(error)
            .hasMessageThat()
            .isEqualTo("Invalid value for 'title': expected a string, got 5")
    }

    @Test
    fun jsonObjectToAppFunctionData_objectForStringProperty_throwsWithItsPath() {
        val function = appFunction("createNote", parameter("note", noteType))

        val error = conversionError(function, """{"note": {"title": {"text": "Milk"}}}""")

        assertThat(error)
            .hasMessageThat()
            .isEqualTo("Invalid value for 'note.title': expected a string, got {\"text\":\"Milk\"}")
    }

    @Test
    fun jsonObjectToAppFunctionData_stringForArray_throwsInsteadOfWrapping() {
        val function = appFunction("createNote", parameter("note", noteType))

        val error = conversionError(function, """{"note": {"title": "a", "tags": "food"}}""")

        assertThat(error)
            .hasMessageThat()
            .isEqualTo("Invalid value for 'note.tags': expected an array, got \"food\"")
    }

    @Test
    fun jsonObjectToAppFunctionData_numberInArrayOfStrings_throwsWithIndexedPath() {
        val function = appFunction("createNote", parameter("note", noteType))

        val error = conversionError(function, """{"note": {"title": "a", "tags": ["food", 1]}}""")

        assertThat(error)
            .hasMessageThat()
            .isEqualTo("Invalid value for 'note.tags[1]': expected a string, got 1")
    }

    @Test
    fun jsonObjectToAppFunctionData_nullInArrayOfStrings_throwsWithIndexedPath() {
        val function = appFunction("createNote", parameter("tags", arrayType(stringType())))

        val error = conversionError(function, """{"tags": ["food", null]}""")

        assertThat(error)
            .hasMessageThat()
            .isEqualTo("Invalid value for 'tags[1]': expected a string, got null")
    }

    @Test
    fun jsonObjectToAppFunctionData_nullInArrayOfInts_throwsWithIndexedPath() {
        val function = appFunction("createNote", parameter("counts", arrayType(intType())))

        val error = conversionError(function, """{"counts": [1, null]}""")

        assertThat(error)
            .hasMessageThat()
            .isEqualTo("Invalid value for 'counts[1]': expected an integer, got null")
    }

    @Test
    fun jsonObjectToAppFunctionData_nullInArrayOfObjects_throwsWithIndexedPath() {
        val function = appFunction("createNotes", parameter("notes", arrayType(noteType)))

        val error = conversionError(function, """{"notes": [null]}""")

        assertThat(error)
            .hasMessageThat()
            .isEqualTo("Invalid value for 'notes[0]': expected an object, got null")
    }

    @Test
    fun jsonObjectToAppFunctionData_fractionalNumberInArrayOfInts_throwsWithIndexedPath() {
        val function = appFunction("createNote", parameter("counts", arrayType(intType())))

        val error = conversionError(function, """{"counts": [1, 2.5]}""")

        assertThat(error)
            .hasMessageThat()
            .isEqualTo("Invalid value for 'counts[1]': expected an integer, got 2.5")
    }

    @Test
    fun jsonObjectToAppFunctionData_stringInArrayOfObjects_throwsWithIndexedPath() {
        val function = appFunction("createNotes", parameter("notes", arrayType(noteType)))

        val error = conversionError(function, """{"notes": [{"title": "Milk"}, "Eggs"]}""")

        assertThat(error)
            .hasMessageThat()
            .isEqualTo("Invalid value for 'notes[1]': expected an object, got \"Eggs\"")
    }

    @Test
    fun jsonObjectToAppFunctionData_numberOutsideByteRange_throwsWithIndexedPath() {
        val function = appFunction("createNote", parameter("data", bytesType()))

        val error = conversionError(function, """{"data": [300]}""")

        assertThat(error)
            .hasMessageThat()
            .isEqualTo("Invalid value for 'data[0]': expected a byte from -128 to 127, got 300")
    }

    @Test
    fun jsonObjectToAppFunctionData_stringForBytes_throws() {
        val function = appFunction("createNote", parameter("data", bytesType()))

        val error = conversionError(function, """{"data": "AQI="}""")

        assertThat(error)
            .hasMessageThat()
            .isEqualTo("Invalid value for 'data': expected an array of bytes, got \"AQI=\"")
    }

    @Test
    fun jsonObjectToAppFunctionData_stringForObject_throws() {
        val function = appFunction("createNote", parameter("note", noteType))

        val error = conversionError(function, """{"note": "Milk"}""")

        assertThat(error)
            .hasMessageThat()
            .isEqualTo("Invalid value for 'note': expected an object, got \"Milk\"")
    }

    @Test
    fun jsonObjectToAppFunctionData_arrayForObject_throws() {
        val function = appFunction("createNote", parameter("note", noteType))

        val error = conversionError(function, """{"note": [{"title": "Milk"}]}""")

        assertThat(error)
            .hasMessageThat()
            .isEqualTo("Invalid value for 'note': expected an object, got [{\"title\":\"Milk\"}]")
    }

    @Test
    fun jsonObjectToAppFunctionData_stringOutsideEnum_throws() {
        val function = appFunction("createNote", parameter("priority", priorityType()))

        val error = conversionError(function, """{"priority": "MEDIUM"}""")

        // The message is the one of AppFunctionData.Builder, which checks the constraint.
        assertThat(error).hasMessageThat().contains("MEDIUM")
    }

    @Test
    fun jsonObjectToAppFunctionData_intOutsideEnum_throws() {
        val levelType = AppFunctionIntTypeMetadata(isNullable = false, enumValues = setOf(1, 2))
        val function = appFunction("createNote", parameter("level", levelType))

        val error = conversionError(function, """{"level": 3}""")

        // The message is the one of AppFunctionData.Builder, which checks the constraint.
        assertThat(error).hasMessageThat().contains("level")
    }

    // jsonObjectToAppFunctionData: oneOf types

    @Test
    fun jsonObjectToAppFunctionData_objectForOneOf_usesAlternativeThatHasAllItsProperties() {
        val function = appFunction("addItem", parameter("item", noteItemType, isRequired = true))

        val data = convert(function, """{"item": {"title": "Groceries", "items": ["Milk"]}}""")

        val item = checkNotNull(data.getAppFunctionData("item"))
        assertThat(item.qualifiedName).isEqualTo("com.example.ChecklistNote")
        assertThat(item.getString("title")).isEqualTo("Groceries")
        assertThat(item.getStringList("items")).containsExactly("Milk")
    }

    @Test
    fun jsonObjectToAppFunctionData_objectFittingSeveralAlternatives_usesOneWithFewestProperties() {
        val richNoteType =
            objectType(
                "com.example.RichNote",
                properties =
                    mapOf("title" to stringType(), "body" to stringType(), "color" to stringType()),
                required = listOf("title"),
            )
        val anyNoteType =
            AppFunctionOneOfTypeMetadata(
                matchOneOf = listOf(richNoteType, textNoteType),
                qualifiedName = "com.example.AnyNote",
                isNullable = false,
            )
        val function = appFunction("addItem", parameter("item", anyNoteType))

        val data = convert(function, """{"item": {"title": "Groceries", "body": "Milk"}}""")

        assertThat(data.getAppFunctionData("item")?.qualifiedName).isEqualTo("com.example.TextNote")
    }

    @Test
    fun jsonObjectToAppFunctionData_emptyObjectForOneOf_usesAlternativeWithoutRequiredProperties() {
        val function = appFunction("addItem", parameter("item", noteItemType))

        val data = convert(function, """{"item": {}}""")

        assertThat(data.getAppFunctionData("item")?.qualifiedName)
            .isEqualTo("com.example.SearchFilter")
    }

    @Test
    fun jsonObjectToAppFunctionData_unknownPropertyForOneOf_throws() {
        val function = appFunction("addItem", parameter("item", noteItemType))

        val error =
            conversionError(function, """{"item": {"title": "Groceries", "color": "red"}}""")

        assertThat(error)
            .hasMessageThat()
            .isEqualTo("Invalid value for 'item': it doesn't match any of the allowed object types")
    }

    @Test
    fun jsonObjectToAppFunctionData_requiredPropertyOfEveryAlternativeNotPassed_throws() {
        val function = appFunction("addItem", parameter("item", noteItemType))

        val error = conversionError(function, """{"item": {"body": "Milk"}}""")

        assertThat(error)
            .hasMessageThat()
            .isEqualTo("Invalid value for 'item': it doesn't match any of the allowed object types")
    }

    @Test
    fun jsonObjectToAppFunctionData_numberForOneOf_throws() {
        val function = appFunction("addItem", parameter("item", noteItemType))

        val error = conversionError(function, """{"item": 5}""")

        assertThat(error)
            .hasMessageThat()
            .isEqualTo("Invalid value for 'item': expected an object, got 5")
    }

    @Test
    fun jsonObjectToAppFunctionData_arrayOfOneOf_choosesAlternativeForEachItem() {
        val function = appFunction("addItems", parameter("items", arrayType(noteItemType)))

        val data =
            convert(
                function,
                """{"items": [{"title": "a", "body": "b"}, {"title": "c", "items": ["d"]}]}""",
            )

        assertThat(data.getAppFunctionDataList("items")?.map { it.qualifiedName })
            .containsExactly("com.example.TextNote", "com.example.ChecklistNote")
            .inOrder()
    }

    @Test
    fun jsonObjectToAppFunctionData_oneOfWithReferences_usesReferencedAlternative() {
        val referencingType =
            AppFunctionOneOfTypeMetadata(
                matchOneOf =
                    listOf(
                        referenceType("com.example.TextNote"),
                        referenceType("com.example.ChecklistNote"),
                    ),
                qualifiedName = "com.example.NoteItem",
                isNullable = false,
            )
        val function =
            appFunction(
                "addItem",
                parameter("item", referencingType),
                components =
                    mapOf(
                        "com.example.TextNote" to textNoteType,
                        "com.example.ChecklistNote" to checklistNoteType,
                    ),
            )

        val data = convert(function, """{"item": {"title": "Groceries", "items": ["Milk"]}}""")

        assertThat(data.getAppFunctionData("item")?.qualifiedName)
            .isEqualTo("com.example.ChecklistNote")
    }

    // jsonObjectToAppFunctionData: reference and allOf types

    @Test
    fun jsonObjectToAppFunctionData_objectForReference_setsDataOfReferencedType() {
        val function =
            appFunction(
                "createNote",
                parameter("note", referenceType("com.example.Note")),
                components = mapOf("com.example.Note" to noteType),
            )

        val data = convert(function, """{"note": {"title": "Milk", "tags": ["food"]}}""")

        val note = checkNotNull(data.getAppFunctionData("note"))
        assertThat(note.qualifiedName).isEqualTo("com.example.Note")
        assertThat(note.getString("title")).isEqualTo("Milk")
        assertThat(note.getStringList("tags")).containsExactly("food")
    }

    @Test
    fun jsonObjectToAppFunctionData_arrayOfReferences_setsDataListOfReferencedType() {
        val function =
            appFunction(
                "createNotes",
                parameter("notes", arrayType(referenceType("com.example.Note"))),
                components = mapOf("com.example.Note" to noteType),
            )

        val data = convert(function, """{"notes": [{"title": "Milk"}, {"title": "Eggs"}]}""")

        assertThat(data.getAppFunctionDataList("notes")?.map { it.getString("title") })
            .containsExactly("Milk", "Eggs")
            .inOrder()
    }

    @Test
    fun jsonObjectToAppFunctionData_requiredPropertyOfReferencedTypeNotPassed_throwsWithItsPath() {
        val function =
            appFunction(
                "createNote",
                parameter("note", referenceType("com.example.Note")),
                components = mapOf("com.example.Note" to noteType),
            )

        val error = conversionError(function, """{"note": {"tags": ["food"]}}""")

        assertThat(error).hasMessageThat().isEqualTo("Missing required parameter 'note.title'")
    }

    @Test
    fun jsonObjectToAppFunctionData_objectForAllOf_setsPropertiesOfEveryPart() {
        val function =
            appFunction(
                "createNote",
                parameter("note", pinnedNoteType),
                components = pinnedNoteComponents,
            )

        val data = convert(function, """{"note": {"title": "Milk", "pinned": true}}""")

        val note = checkNotNull(data.getAppFunctionData("note"))
        assertThat(note.qualifiedName).isEqualTo("com.example.PinnedNote")
        assertThat(note.getString("title")).isEqualTo("Milk")
        assertThat(note.getBoolean("pinned")).isTrue()
    }

    @Test
    fun jsonObjectToAppFunctionData_objectForReferenceToAllOf_setsPropertiesOfEveryPart() {
        val function =
            appFunction(
                "createNote",
                parameter("note", referenceType("com.example.PinnedNote")),
                components = pinnedNoteComponents + ("com.example.PinnedNote" to pinnedNoteType),
            )

        val data = convert(function, """{"note": {"title": "Milk", "pinned": true}}""")

        val note = checkNotNull(data.getAppFunctionData("note"))
        assertThat(note.qualifiedName).isEqualTo("com.example.PinnedNote")
        assertThat(note.getString("title")).isEqualTo("Milk")
        assertThat(note.getBoolean("pinned")).isTrue()
    }

    @Test
    fun jsonObjectToAppFunctionData_objectForAllOfThatRefersToAnotherAllOf_throws() {
        // AppFunctionData.Builder leaves the inherited properties of such a type out, so it
        // rejects every object that has them.
        val function =
            appFunction(
                "createNote",
                parameter("note", referenceType("com.example.SharedPinnedNote")),
                components = sharedPinnedNoteComponents,
            )

        val error =
            conversionError(
                function,
                """{"note": {"id": "n1", "pinned": true, "sharedWith": "Ann"}}""",
            )

        assertThat(error)
            .hasMessageThat()
            .isEqualTo("Parameter 'note' has a type that can't be passed as JSON")
    }

    @Test
    fun jsonObjectToAppFunctionData_requiredPropertyOfAllOfPartNotPassed_throwsWithItsPath() {
        val function =
            appFunction(
                "createNote",
                parameter("note", pinnedNoteType),
                components = pinnedNoteComponents,
            )

        val error = conversionError(function, """{"note": {"pinned": true}}""")

        assertThat(error).hasMessageThat().isEqualTo("Missing required parameter 'note.title'")
    }

    @Test
    fun jsonObjectToAppFunctionData_referenceThatCannotBeResolved_throws() {
        val function =
            appFunction("createNote", parameter("note", referenceType("com.example.Note")))

        val error = conversionError(function, """{"note": {"title": "Milk"}}""")

        assertThat(error)
            .hasMessageThat()
            .isEqualTo("Parameter 'note' has a type that can't be passed as JSON")
    }

    @Test
    fun jsonObjectToAppFunctionData_arrayOfReferencesThatCannotBeResolved_throws() {
        val function =
            appFunction(
                "createNotes",
                parameter("notes", arrayType(referenceType("com.example.Note"))),
            )

        val error = conversionError(function, """{"notes": [{"title": "Milk"}]}""")

        assertThat(error)
            .hasMessageThat()
            .isEqualTo("Parameter 'notes' has a type that can't be passed as JSON")
    }

    @Test
    fun jsonObjectToAppFunctionData_valueForParcelable_throws() {
        val function = appFunction("openNote", parameter("intent", pendingIntentType()))

        val error = conversionError(function, """{"intent": "PendingIntent{1234}"}""")

        assertThat(error)
            .hasMessageThat()
            .isEqualTo("Parameter 'intent' has a type that can't be passed as JSON")
    }

    // jsonObjectToExecuteAppFunctionRequest

    @Test
    fun jsonObjectToExecuteAppFunctionRequest_validArguments_returnsRequestForTheFunction() {
        val function = appFunction("createNote", parameter("title", stringType()))

        val request =
            jsonObjectToExecuteAppFunctionRequest(
                targetPackageName = "com.example.notes",
                functionId = "createNote",
                arguments = json("""{"title": "Milk"}"""),
                metadata = function,
            )

        assertThat(request.targetPackageName).isEqualTo("com.example.notes")
        assertThat(request.functionIdentifier).isEqualTo("createNote")
        assertThat(request.functionParameters.getString("title")).isEqualTo("Milk")
    }

    @Test
    fun jsonObjectToExecuteAppFunctionRequest_invalidArguments_throws() {
        val function = appFunction("createNote", parameter("title", stringType()))

        val error =
            assertThrows(IllegalArgumentException::class.java) {
                jsonObjectToExecuteAppFunctionRequest(
                    targetPackageName = "com.example.notes",
                    functionId = "createNote",
                    arguments = json("""{"title": 5}"""),
                    metadata = function,
                )
            }

        assertThat(error)
            .hasMessageThat()
            .isEqualTo("Invalid value for 'title': expected a string, got 5")
    }

    // appFunctionDataToJson

    @Test
    fun appFunctionDataToJson_dataConvertedFromJson_returnsThatJsonForEverySupportedType() {
        for (case in roundTripCases()) {
            val function =
                appFunction("f", parameter("value", case.type), components = case.components)
            val arguments = json("""{"value": ${case.value}}""")

            val roundTripped =
                appFunctionDataToJson(jsonObjectToAppFunctionData(arguments, function), function)

            expect.withMessage(case.name).that(roundTripped).isEqualTo(arguments)
        }
    }

    @Test
    fun appFunctionDataToJson_parametersThatAreNotSet_areLeftOut() {
        val function =
            appFunction(
                "createNote",
                parameter("title", stringType()),
                parameter("count", intType()),
                parameter("note", noteType),
                parameter("tags", arrayType(stringType())),
            )
        val data = parametersBuilder(function).setInt("count", 2).build()

        val result = appFunctionDataToJson(data, function)

        assertThat(result).isEqualTo(json("""{"count": 2}"""))
    }

    @Test
    fun appFunctionDataToJson_noParameterSet_returnsEmptyObject() {
        val function = appFunction("createNote", parameter("title", stringType()))
        val data = parametersBuilder(function).build()

        val result = appFunctionDataToJson(data, function)

        assertThat(result).isEmpty()
    }

    @Test
    fun appFunctionDataToJson_parameterNamedId_isReadLikeAnyOtherParameter() {
        // AppFunctionData treats the key "id" specially: containsKey("id") is always true.
        val function = appFunction("deleteNote", parameter("id", stringType()))
        val data = convert(function, """{"id": "note-1"}""")

        val result = appFunctionDataToJson(data, function)

        assertThat(result).isEqualTo(json("""{"id": "note-1"}"""))
    }

    @Test
    fun appFunctionDataToJson_parameterNamedIdThatIsNotSet_isLeftOut() {
        val function =
            appFunction(
                "deleteNote",
                parameter("id", stringType()),
                parameter("force", booleanType()),
            )
        val data = convert(function, """{"force": true}""")

        val result = appFunctionDataToJson(data, function)

        assertThat(result).isEqualTo(json("""{"force": true}"""))
    }

    @Test
    fun appFunctionDataToJson_propertyNamedIdThatIsNotSet_isLeftOut() {
        val entityType =
            objectType(
                "com.example.Entity",
                properties = mapOf("id" to longType(), "title" to stringType()),
            )
        val function = appFunction("saveEntity", parameter("entity", entityType))
        val data = convert(function, """{"entity": {"title": "Milk"}}""")

        val result = appFunctionDataToJson(data, function)

        assertThat(result).isEqualTo(json("""{"entity": {"title": "Milk"}}"""))
    }

    @Test
    fun appFunctionDataToJson_propertiesOfObjectThatAreNotSet_areLeftOut() {
        val function = appFunction("createNote", parameter("note", noteType))
        val note = objectBuilder(noteType, function).setString("title", "Milk").build()
        val data = parametersBuilder(function).setAppFunctionData("note", note).build()

        val result = appFunctionDataToJson(data, function)

        assertThat(result).isEqualTo(json("""{"note": {"title": "Milk"}}"""))
    }

    @Test
    fun appFunctionDataToJson_bytes_becomeArrayOfNumbers() {
        val function = appFunction("createNote", parameter("data", bytesType()))
        val data = parametersBuilder(function).setByteArray("data", byteArrayOf(1, -2, 127)).build()

        val result = appFunctionDataToJson(data, function)

        assertThat(result).isEqualTo(json("""{"data": [1, -2, 127]}"""))
    }

    @Test
    fun appFunctionDataToJson_integerLiteralSetForDouble_isReadBackAsDecimal() {
        val function = appFunction("createNote", parameter("ratio", doubleType()))
        val data = convert(function, """{"ratio": 4}""")

        val result = appFunctionDataToJson(data, function)

        assertThat(result).isEqualTo(json("""{"ratio": 4.0}"""))
    }

    @Test
    fun appFunctionDataToJson_nonFiniteDoubles_becomeStrings() {
        val function =
            appFunction(
                "createNote",
                parameter("notANumber", doubleType()),
                parameter("positive", doubleType()),
                parameter("negative", doubleType()),
            )
        val data =
            parametersBuilder(function)
                .setDouble("notANumber", Double.NaN)
                .setDouble("positive", Double.POSITIVE_INFINITY)
                .setDouble("negative", Double.NEGATIVE_INFINITY)
                .build()

        val result = appFunctionDataToJson(data, function)

        assertThat(result)
            .isEqualTo(
                json("""{"notANumber": "NaN", "positive": "Infinity", "negative": "-Infinity"}""")
            )
    }

    @Test
    fun appFunctionDataToJson_nonFiniteFloats_becomeStrings() {
        val function =
            appFunction(
                "createNote",
                parameter("notANumber", floatType()),
                parameter("positive", floatType()),
                parameter("negative", floatType()),
            )
        val data =
            parametersBuilder(function)
                .setFloat("notANumber", Float.NaN)
                .setFloat("positive", Float.POSITIVE_INFINITY)
                .setFloat("negative", Float.NEGATIVE_INFINITY)
                .build()

        val result = appFunctionDataToJson(data, function)

        assertThat(result)
            .isEqualTo(
                json("""{"notANumber": "NaN", "positive": "Infinity", "negative": "-Infinity"}""")
            )
    }

    @Test
    fun appFunctionDataToJson_nonFiniteItemsOfNumberArrays_becomeStrings() {
        val function =
            appFunction(
                "createNote",
                parameter("doubles", arrayType(doubleType())),
                parameter("floats", arrayType(floatType())),
            )
        val data =
            parametersBuilder(function)
                .setDoubleArray("doubles", doubleArrayOf(1.5, Double.NaN))
                .setFloatArray("floats", floatArrayOf(Float.NEGATIVE_INFINITY, 0.5f))
                .build()

        val result = appFunctionDataToJson(data, function)

        assertThat(result)
            .isEqualTo(json("""{"doubles": [1.5, "NaN"], "floats": ["-Infinity", 0.5]}"""))
    }

    @Test
    fun appFunctionDataToJson_oneOfValue_isReadWithTheTypeItWasBuiltWith() {
        val function = appFunction("addItem", parameter("item", noteItemType))
        val checklist =
            objectBuilder(checklistNoteType, function)
                .setString("title", "Groceries")
                .setStringList("items", listOf("Milk"))
                .build()
        val data = parametersBuilder(function).setAppFunctionData("item", checklist).build()

        val result = appFunctionDataToJson(data, function)

        assertThat(result)
            .isEqualTo(json("""{"item": {"title": "Groceries", "items": ["Milk"]}}"""))
    }

    @Test
    fun appFunctionDataToJson_referenceValue_isReadWithTheReferencedType() {
        val function =
            appFunction(
                "createNote",
                parameter("note", referenceType("com.example.Note")),
                components = mapOf("com.example.Note" to noteType),
            )
        val note =
            objectBuilder(noteType, function)
                .setString("title", "Milk")
                .setStringList("tags", listOf("food"))
                .build()
        val data = parametersBuilder(function).setAppFunctionData("note", note).build()

        val result = appFunctionDataToJson(data, function)

        assertThat(result).isEqualTo(json("""{"note": {"title": "Milk", "tags": ["food"]}}"""))
    }

    @Test
    fun appFunctionDataToJson_allOfValue_isReadWithThePropertiesOfEveryPart() {
        val function =
            appFunction(
                "createNote",
                parameter("note", pinnedNoteType),
                components = pinnedNoteComponents,
            )
        val note =
            AppFunctionData.Builder(pinnedNoteType, function.packageMetadata.components)
                .setString("title", "Milk")
                .setBoolean("pinned", true)
                .build()
        val data = parametersBuilder(function).setAppFunctionData("note", note).build()

        val result = appFunctionDataToJson(data, function)

        assertThat(result).isEqualTo(json("""{"note": {"title": "Milk", "pinned": true}}"""))
    }

    @Test
    fun appFunctionDataToJson_parcelable_becomesItsToString() {
        val function = appFunction("openNote", parameter("intent", pendingIntentType()))
        val pendingIntent = newPendingIntent()
        val data = parametersBuilder(function).setParcelable("intent", pendingIntent).build()

        val result = appFunctionDataToJson(data, function)

        assertThat(result["intent"]).isEqualTo(JsonPrimitive(pendingIntent.toString()))
    }

    // responseToJson

    @Test
    fun responseToJson_stringReturnValue_isJsonString() {
        val function = appFunction("getTitle", returns = stringType())
        val response = successOf(function) { setString(it, "Say \"hi\"") }

        val result = responseToJson(response, function)

        assertThat(result).isEqualTo(JsonPrimitive("Say \"hi\""))
    }

    @Test
    fun responseToJson_intReturnValue_isJsonNumber() {
        val function = appFunction("countNotes", returns = intType())
        val response = successOf(function) { setInt(it, 42) }

        val result = responseToJson(response, function)

        assertThat(result).isEqualTo(JsonPrimitive(42))
    }

    @Test
    fun responseToJson_longReturnValue_isJsonNumberWithoutRounding() {
        val function = appFunction("getNoteId", returns = longType())
        val response = successOf(function) { setLong(it, 9007199254740993L) }

        val result = responseToJson(response, function)

        assertThat(result).isEqualTo(JsonPrimitive(9007199254740993L))
    }

    @Test
    fun responseToJson_doubleReturnValue_isJsonNumber() {
        val function = appFunction("getRatio", returns = doubleType())
        val response = successOf(function) { setDouble(it, 2.5) }

        val result = responseToJson(response, function)

        assertThat(result).isEqualTo(JsonPrimitive(2.5))
    }

    @Test
    fun responseToJson_booleanReturnValue_isJsonBoolean() {
        val function = appFunction("deleteNote", returns = booleanType())
        val response = successOf(function) { setBoolean(it, true) }

        val result = responseToJson(response, function)

        assertThat(result).isEqualTo(JsonPrimitive(true))
    }

    @Test
    fun responseToJson_objectReturnValue_isJsonObject() {
        val function = appFunction("getNote", returns = noteType)
        val note =
            objectBuilder(noteType, function)
                .setString("title", "Milk")
                .setStringList("tags", listOf("food"))
                .build()
        val response = successOf(function) { setAppFunctionData(it, note) }

        val result = responseToJson(response, function)

        assertThat(result).isEqualTo(json("""{"title": "Milk", "tags": ["food"]}"""))
    }

    @Test
    fun responseToJson_listOfObjectsReturnValue_isJsonArrayOfObjects() {
        val function = appFunction("listNotes", returns = arrayType(noteType))
        val notes =
            listOf(
                objectBuilder(noteType, function).setString("title", "Milk").build(),
                objectBuilder(noteType, function).setString("title", "Eggs").build(),
            )
        val response = successOf(function) { setAppFunctionDataList(it, notes) }

        val result = responseToJson(response, function)

        assertThat(result).isEqualTo(jsonValue("""[{"title": "Milk"}, {"title": "Eggs"}]"""))
    }

    @Test
    fun responseToJson_listWithOneObjectReturnValue_isJsonArray() {
        val function = appFunction("listNotes", returns = arrayType(noteType))
        val notes = listOf(objectBuilder(noteType, function).setString("title", "Milk").build())
        val response = successOf(function) { setAppFunctionDataList(it, notes) }

        val result = responseToJson(response, function)

        assertThat(result).isEqualTo(jsonValue("""[{"title": "Milk"}]"""))
    }

    @Test
    fun responseToJson_listOfStringsReturnValue_isJsonArrayOfStrings() {
        val function = appFunction("listTitles", returns = arrayType(stringType()))
        val response = successOf(function) { setStringList(it, listOf("Milk", "Eggs")) }

        val result = responseToJson(response, function)

        assertThat(result).isEqualTo(jsonValue("""["Milk", "Eggs"]"""))
    }

    @Test
    fun responseToJson_referenceReturnValue_isJsonObjectOfReferencedType() {
        val function =
            appFunction(
                "getNote",
                returns = referenceType("com.example.Note"),
                components = mapOf("com.example.Note" to noteType),
            )
        val note = objectBuilder(noteType, function).setString("title", "Milk").build()
        val response = successOf(function) { setAppFunctionData(it, note) }

        val result = responseToJson(response, function)

        assertThat(result).isEqualTo(json("""{"title": "Milk"}"""))
    }

    @Test
    fun responseToJson_unitReturnType_isEmptyObject() {
        val function = appFunction("syncNotes")
        val response = ExecuteAppFunctionResponse.Success(AppFunctionData.EMPTY)

        val result = responseToJson(response, function)

        assertThat(result).isEqualTo(json("{}"))
    }

    @Test
    fun responseToJson_emptyDataForNonUnitReturnType_isEmptyObject() {
        val function = appFunction("getTitle", returns = stringType(isNullable = true))
        val response = ExecuteAppFunctionResponse.Success(AppFunctionData.EMPTY)

        val result = responseToJson(response, function)

        assertThat(result).isEqualTo(json("{}"))
    }

    @Test
    fun responseToJson_returnValueThatIsNotSet_isEmptyObject() {
        val function = appFunction("getTitle", returns = stringType(isNullable = true))
        val response = successOf(function) {}

        val result = responseToJson(response, function)

        assertThat(result).isEqualTo(json("{}"))
    }

    @Test
    fun responseToJson_errorWithMessage_isObjectWithThatMessage() {
        val function = appFunction("getNote", returns = noteType)
        val response =
            ExecuteAppFunctionResponse.Error(AppFunctionInvalidArgumentException("Note not found"))

        val result = responseToJson(response, function)

        assertThat(result).isEqualTo(json("""{"error": "Note not found"}"""))
    }

    @Test
    fun responseToJson_errorWithoutMessage_isObjectWithNameOfTheException() {
        val function = appFunction("getNote", returns = noteType)
        val response = ExecuteAppFunctionResponse.Error(AppFunctionInvalidArgumentException())

        val result = responseToJson(response, function)

        assertThat(result)
            .isEqualTo(
                json("""{"error": "androidx.appfunctions.AppFunctionInvalidArgumentException"}""")
            )
    }

    @Test
    fun responseToJson_parcelableReturnValue_isItsToString() {
        val function = appFunction("openNote", returns = pendingIntentType())
        val pendingIntent = newPendingIntent()
        val response = successOf(function) { setParcelable(it, pendingIntent) }

        val result = responseToJson(response, function)

        assertThat(result).isEqualTo(JsonPrimitive(pendingIntent.toString()))
    }

    @Test
    fun responseToJson_parcelablePropertyOfReturnedObject_isItsToString() {
        val openableType =
            objectType(
                "com.example.Openable",
                properties = mapOf("title" to stringType(), "intentToOpen" to pendingIntentType()),
            )
        val function = appFunction("openNote", returns = openableType)
        val pendingIntent = newPendingIntent()
        val openable =
            objectBuilder(openableType, function)
                .setString("title", "Milk")
                .setParcelable("intentToOpen", pendingIntent)
                .build()
        val response = successOf(function) { setAppFunctionData(it, openable) }

        val result = responseToJson(response, function)

        assertThat(result)
            .isEqualTo(
                JsonObject(
                    mapOf(
                        "title" to JsonPrimitive("Milk"),
                        "intentToOpen" to JsonPrimitive(pendingIntent.toString()),
                    )
                )
            )
    }

    @Test
    fun responseToJson_listOfParcelablesInReturnedObject_isArrayOfTheirToStrings() {
        val openableType =
            objectType(
                "com.example.Openable",
                properties = mapOf("intents" to arrayType(pendingIntentType())),
            )
        val function = appFunction("openNote", returns = openableType)
        val pendingIntent = newPendingIntent()
        val openable =
            objectBuilder(openableType, function)
                .setParcelableList("intents", listOf(pendingIntent), PendingIntent::class.java)
                .build()
        val response = successOf(function) { setAppFunctionData(it, openable) }

        val result = responseToJson(response, function)

        assertThat(result)
            .isEqualTo(
                JsonObject(
                    mapOf("intents" to JsonArray(listOf(JsonPrimitive(pendingIntent.toString()))))
                )
            )
    }

    /** A JSON value of [type] that [appFunctionDataToJson] returns exactly as it was passed. */
    private class RoundTripCase(
        val name: String,
        val type: AppFunctionDataTypeMetadata,
        val value: String,
        val components: Map<String, AppFunctionDataTypeMetadata> = emptyMap(),
    )

    private fun roundTripCases(): List<RoundTripCase> {
        val noteComponents = mapOf("com.example.Note" to noteType)
        val folderType =
            objectType(
                "com.example.Folder",
                properties =
                    mapOf(
                        "name" to stringType(),
                        "subfolders" to arrayType(referenceType("com.example.Folder")),
                    ),
            )
        return listOf(
            RoundTripCase("string", stringType(), "\"Milk\""),
            RoundTripCase("empty string", stringType(), "\"\""),
            RoundTripCase("string with quotes", stringType(), "\"Say \\\"hi\\\"\""),
            RoundTripCase("enum string", priorityType(), "\"HIGH\""),
            RoundTripCase("int", intType(), "7"),
            RoundTripCase("smallest int", intType(), "-2147483648"),
            RoundTripCase("long above 2^53", longType(), "9007199254740993"),
            RoundTripCase("smallest long", longType(), "-9223372036854775808"),
            RoundTripCase("float", floatType(), "4.5"),
            RoundTripCase("float that is not a binary fraction", floatType(), "19.99"),
            RoundTripCase("double", doubleType(), "0.1"),
            RoundTripCase("double with 16 digits", doubleType(), "0.6666666666666666"),
            RoundTripCase("whole double", doubleType(), "4.0"),
            RoundTripCase("large double", doubleType(), "1.0E10"),
            RoundTripCase("boolean true", booleanType(), "true"),
            RoundTripCase("boolean false", booleanType(), "false"),
            RoundTripCase("bytes", bytesType(), "[1, -2, 127, -128]"),
            RoundTripCase("no bytes", bytesType(), "[]"),
            RoundTripCase(
                "object",
                noteType,
                """{"title": "Milk", "rating": 4.5, "tags": ["food", "home"]}""",
            ),
            RoundTripCase("object without optional properties", noteType, """{"title": "Milk"}"""),
            RoundTripCase("object without properties", searchFilterType, "{}"),
            RoundTripCase(
                "object in object",
                objectType("com.example.Wrapper", properties = mapOf("note" to noteType)),
                """{"note": {"title": "Milk", "tags": ["food"]}}""",
            ),
            RoundTripCase("list of strings", arrayType(stringType()), """["a", "b"]"""),
            RoundTripCase("empty list of strings", arrayType(stringType()), "[]"),
            RoundTripCase("list of ints", arrayType(intType()), "[1, -2, 3]"),
            RoundTripCase("empty list of ints", arrayType(intType()), "[]"),
            RoundTripCase("list of longs", arrayType(longType()), "[9007199254740993, 1]"),
            RoundTripCase("list of floats", arrayType(floatType()), "[0.5, 19.99]"),
            RoundTripCase("list of doubles", arrayType(doubleType()), "[0.1, 2.5]"),
            RoundTripCase("list of booleans", arrayType(booleanType()), "[true, false]"),
            RoundTripCase(
                "list of objects",
                arrayType(noteType),
                """[{"title": "Milk"}, {"title": "Eggs", "tags": ["food"]}]""",
            ),
            RoundTripCase("empty list of objects", arrayType(noteType), "[]"),
            RoundTripCase(
                "oneOf",
                noteItemType,
                """{"title": "Groceries", "items": ["Milk"]}""",
            ),
            RoundTripCase(
                "list of oneOf",
                arrayType(noteItemType),
                """[{"title": "a", "body": "b"}, {"title": "c", "items": ["d"]}, {"query": "e"}]""",
            ),
            RoundTripCase(
                "reference",
                referenceType("com.example.Note"),
                """{"title": "Milk", "tags": ["food"]}""",
                noteComponents,
            ),
            RoundTripCase(
                "list of references",
                arrayType(referenceType("com.example.Note")),
                """[{"title": "Milk"}, {"title": "Eggs"}]""",
                noteComponents,
            ),
            RoundTripCase(
                "reference to a type that refers to itself",
                referenceType("com.example.Folder"),
                """
                {"name": "root",
                 "subfolders": [{"name": "child", "subfolders": [{"name": "leaf"}]}]}
                """,
                mapOf("com.example.Folder" to folderType),
            ),
            RoundTripCase(
                "allOf",
                pinnedNoteType,
                """{"title": "Milk", "tags": ["food"], "pinned": true}""",
                pinnedNoteComponents,
            ),
            RoundTripCase(
                "reference to an allOf",
                referenceType("com.example.PinnedNote"),
                """{"title": "Milk", "pinned": true}""",
                pinnedNoteComponents + ("com.example.PinnedNote" to pinnedNoteType),
            ),
            RoundTripCase(
                "nullable allOf with a description",
                AppFunctionAllOfTypeMetadata(
                    matchAll = listOf(noteType, referenceType("com.example.Pinned")),
                    qualifiedName = "com.example.PinnedNote",
                    isNullable = true,
                    description = "A note that can be pinned",
                ),
                """{"title": "Milk", "pinned": false}""",
                pinnedNoteComponents,
            ),
        )
    }

    /** `Priority`, a string that is either `LOW` or `HIGH`. */
    private fun priorityType(): AppFunctionStringTypeMetadata =
        AppFunctionStringTypeMetadata(isNullable = false, enumValues = setOf("LOW", "HIGH"))

    private fun pendingIntentType(): AppFunctionParcelableTypeMetadata =
        AppFunctionParcelableTypeMetadata(
            qualifiedName = PendingIntent::class.java.name,
            isNullable = false,
        )

    private fun newPendingIntent(): PendingIntent =
        PendingIntent.getActivity(
            InstrumentationRegistry.getInstrumentation().targetContext,
            /* requestCode= */ 0,
            Intent(),
            PendingIntent.FLAG_IMMUTABLE,
        )

    /** Converts [arguments], given as JSON text, to the parameters of [function]. */
    private fun convert(function: AppFunctionMetadata, arguments: String): AppFunctionData =
        jsonObjectToAppFunctionData(json(arguments), function)

    /** Returns the error of converting [arguments], given as JSON text, for [function]. */
    private fun conversionError(
        function: AppFunctionMetadata,
        arguments: String,
    ): IllegalArgumentException =
        assertThrows(IllegalArgumentException::class.java) {
            jsonObjectToAppFunctionData(json(arguments), function)
        }

    /** Returns a builder of the parameters of [function], to set values without JSON. */
    private fun parametersBuilder(function: AppFunctionMetadata): AppFunctionData.Builder =
        AppFunctionData.Builder(function.parameters, function.packageMetadata.components)

    /** Returns a builder of a value of [type] that is passed to or returned by [function]. */
    private fun objectBuilder(
        type: AppFunctionObjectTypeMetadata,
        function: AppFunctionMetadata,
    ): AppFunctionData.Builder = AppFunctionData.Builder(type, function.packageMetadata.components)
}
