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
import androidx.appfunctions.metadata.AppFunctionAllOfTypeMetadata
import androidx.appfunctions.metadata.AppFunctionComponentsMetadata
import androidx.appfunctions.metadata.AppFunctionDataTypeMetadata
import androidx.appfunctions.metadata.AppFunctionIntTypeMetadata
import androidx.appfunctions.metadata.AppFunctionOneOfTypeMetadata
import androidx.appfunctions.metadata.AppFunctionParcelableTypeMetadata
import androidx.appfunctions.metadata.AppFunctionStringTypeMetadata
import androidx.appfunctions.metadata.AppFunctionUnitTypeMetadata
import androidx.test.filters.SdkSuppress
import com.google.common.truth.Truth.assertThat
import org.junit.Test

@SdkSuppress(minSdkVersion = Build.VERSION_CODES.BAKLAVA)
class ResolvedDataTypeTest {

    /** `Note(title: String, body: String?)`; only `title` is required. */
    private val noteType =
        objectType(
            "com.example.Note",
            properties = mapOf("title" to stringType(), "body" to stringType(isNullable = true)),
            required = listOf("title"),
            description = "A note",
        )

    /** `Folder(name: String, parent: Folder?)`, which refers to itself. */
    private val folderType =
        objectType(
            "com.example.Folder",
            properties =
                mapOf(
                    "name" to stringType(),
                    "parent" to referenceType("com.example.Folder", isNullable = true),
                ),
            required = listOf("name", "parent"),
        )

    private val pendingIntentType =
        AppFunctionParcelableTypeMetadata(
            qualifiedName = "android.app.PendingIntent",
            isNullable = false,
        )

    /**
     * `Base(id)`, and `Pinned`, an allOf type of a reference to `Base` and an object with `pinned`
     * and `title`. A reference to `Pinned` in another allOf type is a part that itself combines
     * types.
     */
    private val pinnedAndBaseComponents =
        mapOf(
            "com.example.Base" to
                objectType("com.example.Base", properties = mapOf("id" to stringType())),
            "com.example.Pinned" to
                AppFunctionAllOfTypeMetadata(
                    matchAll =
                        listOf(
                            referenceType("com.example.Base"),
                            objectType(
                                "com.example.Pinned",
                                properties =
                                    mapOf("pinned" to booleanType(), "title" to stringType()),
                            ),
                        ),
                    qualifiedName = "com.example.Pinned",
                    isNullable = true,
                ),
        )

    // resolve: the kind of each type

    @Test
    fun resolve_boolean_isBooleanType() {
        assertThat(resolve(booleanType())).isInstanceOf(ResolvedDataType.BooleanType::class.java)
    }

    @Test
    fun resolve_int_isIntTypeWithoutEnumValues() {
        val type = resolve(intType()) as ResolvedDataType.IntType

        assertThat(type.enumValues).isNull()
    }

    @Test
    fun resolve_intWithEnumValues_keepsThemInOrder() {
        val levelType = AppFunctionIntTypeMetadata(isNullable = false, enumValues = setOf(3, 1, 2))

        val type = resolve(levelType) as ResolvedDataType.IntType

        assertThat(type.enumValues).containsExactly(3, 1, 2).inOrder()
    }

    @Test
    fun resolve_long_isLongType() {
        assertThat(resolve(longType())).isInstanceOf(ResolvedDataType.LongType::class.java)
    }

    @Test
    fun resolve_float_isFloatType() {
        assertThat(resolve(floatType())).isInstanceOf(ResolvedDataType.FloatType::class.java)
    }

    @Test
    fun resolve_double_isDoubleType() {
        assertThat(resolve(doubleType())).isInstanceOf(ResolvedDataType.DoubleType::class.java)
    }

    @Test
    fun resolve_string_isStringTypeWithoutEnumValues() {
        val type = resolve(stringType()) as ResolvedDataType.StringType

        assertThat(type.enumValues).isNull()
    }

    @Test
    fun resolve_stringWithEnumValues_keepsThemInOrder() {
        val priorityType =
            AppFunctionStringTypeMetadata(isNullable = false, enumValues = setOf("LOW", "HIGH"))

        val type = resolve(priorityType) as ResolvedDataType.StringType

        assertThat(type.enumValues).containsExactly("LOW", "HIGH").inOrder()
    }

    @Test
    fun resolve_bytes_isBytesType() {
        assertThat(resolve(bytesType())).isInstanceOf(ResolvedDataType.BytesType::class.java)
    }

    @Test
    fun resolve_array_isArrayTypeOfItsItemType() {
        val type = resolve(arrayType(longType())) as ResolvedDataType.ArrayType

        assertThat(type.itemType).isInstanceOf(ResolvedDataType.LongType::class.java)
    }

    @Test
    fun resolve_object_listsPropertiesInTheOrderOfTheMetadata() {
        val type = resolve(noteType) as ResolvedDataType.ObjectType

        assertThat(type.properties.map { it.name }).containsExactly("title", "body").inOrder()
    }

    @Test
    fun resolve_object_marksPropertiesNamedInRequiredAsRequired() {
        val type = resolve(noteType) as ResolvedDataType.ObjectType

        assertThat(type.properties.associate { it.name to it.isRequired })
            .containsExactly("title", true, "body", false)
    }

    @Test
    fun resolve_object_resolvesTheTypesOfItsProperties() {
        val wrapperType = objectType("com.example.Wrapper", properties = mapOf("note" to noteType))

        val type = resolve(wrapperType) as ResolvedDataType.ObjectType

        val note = type.properties.single().type as ResolvedDataType.ObjectType
        assertThat(note.properties.map { it.name }).containsExactly("title", "body").inOrder()
    }

    @Test
    fun resolve_oneOf_listsItsObjectAlternativesInOrder() {
        val filterType =
            objectType("com.example.Filter", properties = mapOf("query" to stringType()))
        val itemType = oneOfType(noteType, filterType)

        val type = resolve(itemType) as ResolvedDataType.OneOfType

        assertThat(type.alternatives.map { it.qualifiedName })
            .containsExactly("com.example.Note", "com.example.Filter")
            .inOrder()
    }

    @Test
    fun resolve_oneOfWithAlternativeThatIsNotAnObject_leavesItOut() {
        val itemType = oneOfType(stringType(), noteType, referenceType("com.example.Missing"))

        val type = resolve(itemType) as ResolvedDataType.OneOfType

        assertThat(type.alternatives.map { it.qualifiedName }).containsExactly("com.example.Note")
    }

    @Test
    fun resolve_parcelable_isParcelableType() {
        assertThat(resolve(pendingIntentType))
            .isInstanceOf(ResolvedDataType.ParcelableType::class.java)
    }

    @Test
    fun resolve_unit_isUnsupportedType() {
        assertThat(resolve(AppFunctionUnitTypeMetadata()))
            .isInstanceOf(ResolvedDataType.UnsupportedType::class.java)
    }

    // resolve: references

    @Test
    fun resolve_reference_resolvesTheReferencedType() {
        val type =
            resolve(
                referenceType("com.example.Note"),
                components = mapOf("com.example.Note" to noteType),
            )
                as ResolvedDataType.ObjectType

        assertThat(type.properties.map { it.name }).containsExactly("title", "body").inOrder()
    }

    @Test
    fun resolve_referenceToReference_resolvesTheTypeAtTheEndOfTheChain() {
        val type =
            resolve(
                referenceType("com.example.Alias"),
                components =
                    mapOf(
                        "com.example.Alias" to referenceType("com.example.Note"),
                        "com.example.Note" to noteType,
                    ),
            )

        assertThat((type as ResolvedDataType.ObjectType).qualifiedName)
            .isEqualTo("com.example.Note")
    }

    @Test
    fun resolve_referenceToTypeThatMetadataDoesNotDefine_isUnsupportedType() {
        val type = resolve(referenceType("com.example.Note"))

        assertThat(type).isInstanceOf(ResolvedDataType.UnsupportedType::class.java)
        assertThat(type.describeUnsupported("note"))
            .isEqualTo("'note' has the type com.example.Note, which the metadata doesn't define")
    }

    @Test
    fun resolve_referenceToTypeDefinedAsItself_isUnsupportedType() {
        val type =
            resolve(
                referenceType("com.example.Alias"),
                components = mapOf("com.example.Alias" to referenceType("com.example.Alias")),
            )

        assertThat(type).isInstanceOf(ResolvedDataType.UnsupportedType::class.java)
        assertThat(type.describeUnsupported("note"))
            .isEqualTo(
                "'note' has the type com.example.Alias, whose definition leads back to itself"
            )
    }

    @Test
    fun resolve_referencesThatFormALoop_isUnsupportedType() {
        val type =
            resolve(
                referenceType("com.example.First"),
                components =
                    mapOf(
                        "com.example.First" to referenceType("com.example.Second"),
                        "com.example.Second" to referenceType("com.example.First"),
                    ),
            )

        assertThat(type.describeUnsupported("note"))
            .isEqualTo(
                "'note' has the type com.example.First, whose definition leads back to itself"
            )
    }

    @Test
    fun resolve_sharedListWhoseItemsAreThatList_isListOfUnsupportedItems() {
        val type =
            resolve(
                referenceType("com.example.Nested"),
                components =
                    mapOf("com.example.Nested" to arrayType(referenceType("com.example.Nested"))),
            )

        val itemType = (type as ResolvedDataType.ArrayType).itemType
        assertThat(itemType).isInstanceOf(ResolvedDataType.UnsupportedType::class.java)
    }

    // resolve: nullability

    @Test
    fun resolve_nullableType_isNullable() {
        assertThat(resolve(stringType(isNullable = true)).isNullable).isTrue()
    }

    @Test
    fun resolve_nonNullType_isNotNullable() {
        assertThat(resolve(stringType(isNullable = false)).isNullable).isFalse()
    }

    @Test
    fun resolve_nonNullReferenceToNullableType_isNotNullable() {
        // The compiler emits every shared type as nullable; the reference says what applies.
        val nullableNoteType =
            objectType("com.example.Note", properties = emptyMap(), isNullable = true)

        val type =
            resolve(
                referenceType("com.example.Note", isNullable = false),
                components = mapOf("com.example.Note" to nullableNoteType),
            )

        assertThat(type.isNullable).isFalse()
    }

    @Test
    fun resolve_nullableReferenceToNonNullType_isNullable() {
        val type =
            resolve(
                referenceType("com.example.Note", isNullable = true),
                components = mapOf("com.example.Note" to noteType),
            )

        assertThat(type.isNullable).isTrue()
    }

    // resolve: descriptions

    @Test
    fun resolve_typeWithDescription_hasThatDescription() {
        assertThat(resolve(stringType(description = "Title of the note")).description)
            .isEqualTo("Title of the note")
    }

    @Test
    fun resolve_typeWithoutDescription_hasEmptyDescription() {
        assertThat(resolve(stringType()).description).isEmpty()
    }

    @Test
    fun resolve_referenceWithoutDescription_hasDescriptionOfReferencedType() {
        val type =
            resolve(
                referenceType("com.example.Note"),
                components = mapOf("com.example.Note" to noteType),
            )

        assertThat(type.description).isEqualTo("A note")
    }

    @Test
    fun resolve_referenceWithDescription_hasThatDescriptionInsteadOfTheReferencedTypes() {
        val type =
            resolve(
                referenceType("com.example.Note", description = "Note to update"),
                components = mapOf("com.example.Note" to noteType),
            )

        assertThat(type.description).isEqualTo("Note to update")
    }

    @Test
    fun resolve_propertyOfObject_hasDescriptionOfItsType() {
        val describedType =
            objectType(
                "com.example.Note",
                properties = mapOf("title" to stringType(description = "Title of the note")),
            )

        val type = resolve(describedType) as ResolvedDataType.ObjectType

        assertThat(type.properties.single().type.description).isEqualTo("Title of the note")
    }

    // resolve: allOf types

    @Test
    fun resolve_allOf_isObjectWithThePropertiesOfEveryPart() {
        val pinnedType =
            objectType(
                "com.example.Pinned",
                properties = mapOf("pinned" to booleanType()),
                required = listOf("pinned"),
            )
        val pinnedNoteType = allOfType("com.example.PinnedNote", noteType, pinnedType)

        val type = resolve(pinnedNoteType) as ResolvedDataType.ObjectType

        assertThat(type.qualifiedName).isEqualTo("com.example.PinnedNote")
        assertThat(type.properties.associate { it.name to it.isRequired })
            .containsExactly("title", true, "body", false, "pinned", true)
            .inOrder()
    }

    @Test
    fun resolve_allOfWithReferenceToAnotherAllOf_hasThePropertiesOfEveryLevel() {
        // The compiler emits such types for `class PinnedNote : Pinned`, `open class Pinned :
        // Base`.
        val type =
            resolve(
                allOfType("com.example.PinnedNote", referenceType("com.example.Pinned")),
                components = pinnedAndBaseComponents,
            )
                as ResolvedDataType.ObjectType

        assertThat(type.properties.map { it.name })
            .containsExactly("id", "pinned", "title")
            .inOrder()
    }

    @Test
    fun resolve_allOfWithPartThatIsNotAnObject_leavesThatPartOut() {
        val mixedType =
            allOfType(
                "com.example.Mixed",
                stringType(),
                noteType,
                referenceType("com.example.Missing"),
            )

        val type = resolve(mixedType) as ResolvedDataType.ObjectType

        assertThat(type.properties.map { it.name }).containsExactly("title", "body")
    }

    @Test
    fun resolve_referenceToAllOfThatRefersToItself_hasThePropertiesOfItsOtherParts() {
        val loopType = allOfType("com.example.Loop", referenceType("com.example.Loop"), noteType)

        val type =
            resolve(
                referenceType("com.example.Loop"),
                components = mapOf("com.example.Loop" to loopType),
            )
                as ResolvedDataType.ObjectType

        assertThat(type.properties.map { it.name }).containsExactly("title", "body")
    }

    @Test
    fun resolve_nullableAllOfWithDescription_keepsNullabilityAndDescription() {
        val pinnedNoteType =
            AppFunctionAllOfTypeMetadata(
                matchAll = listOf(noteType),
                qualifiedName = "com.example.PinnedNote",
                isNullable = true,
                description = "A note that is pinned",
            )

        val type = resolve(pinnedNoteType)

        assertThat(type.isNullable).isTrue()
        assertThat(type.description).isEqualTo("A note that is pinned")
    }

    // resolve: types that contain themselves

    @Test
    fun resolve_objectThatIsNotNestedInItsOwnType_isNotRecursive() {
        val type = resolveFolder()

        assertThat(type.isRecursive).isFalse()
    }

    @Test
    fun resolve_propertyOfTheTypeOfItsObject_isRecursive() {
        val type = resolveFolder()

        val parent = type.properties.single { it.name == "parent" }.type
        assertThat((parent as ResolvedDataType.ObjectType).isRecursive).isTrue()
    }

    @Test
    fun resolve_recursiveObject_stillListsItsProperties() {
        val type = resolveFolder()

        val parent =
            type.properties.single { it.name == "parent" }.type as ResolvedDataType.ObjectType
        assertThat(parent.properties.map { it.name }).containsExactly("name", "parent").inOrder()
    }

    @Test
    fun resolve_listItemOfTheTypeOfItsObject_isRecursive() {
        val treeType =
            objectType(
                "com.example.Tree",
                properties = mapOf("children" to arrayType(referenceType("com.example.Tree"))),
            )

        val type =
            resolve(
                referenceType("com.example.Tree"),
                components = mapOf("com.example.Tree" to treeType),
            )
                as ResolvedDataType.ObjectType

        val children = type.properties.single().type as ResolvedDataType.ArrayType
        assertThat((children.itemType as ResolvedDataType.ObjectType).isRecursive).isTrue()
    }

    @Test
    fun resolve_objectsThatContainEachOther_secondOccurrenceIsRecursive() {
        val authorType =
            objectType(
                "com.example.Author",
                properties = mapOf("latestNote" to referenceType("com.example.AuthoredNote")),
            )
        val authoredNoteType =
            objectType(
                "com.example.AuthoredNote",
                properties = mapOf("author" to referenceType("com.example.Author")),
            )

        val author =
            resolve(
                referenceType("com.example.Author"),
                components =
                    mapOf(
                        "com.example.Author" to authorType,
                        "com.example.AuthoredNote" to authoredNoteType,
                    ),
            )
                as ResolvedDataType.ObjectType

        val latestNote = author.properties.single().type as ResolvedDataType.ObjectType
        val authorOfLatestNote = latestNote.properties.single().type as ResolvedDataType.ObjectType
        assertThat(latestNote.isRecursive).isFalse()
        assertThat(authorOfLatestNote.isRecursive).isTrue()
    }

    @Test
    fun resolve_alternativeOfTheTypeOfItsObject_isRecursive() {
        val commentType =
            objectType(
                "com.example.Comment",
                properties =
                    mapOf("replyTo" to oneOfType(referenceType("com.example.Comment"), noteType)),
            )

        val type =
            resolve(
                referenceType("com.example.Comment"),
                components = mapOf("com.example.Comment" to commentType),
            )
                as ResolvedDataType.ObjectType

        val replyTo = type.properties.single().type as ResolvedDataType.OneOfType
        assertThat(replyTo.alternatives.map { it.isRecursive })
            .containsExactly(true, false)
            .inOrder()
    }

    @Test
    fun resolve_sameTypeUsedByTwoPropertiesOfAnObject_isNotRecursive() {
        val linkType =
            objectType(
                "com.example.Link",
                properties =
                    mapOf(
                        "from" to referenceType("com.example.Note"),
                        "to" to referenceType("com.example.Note"),
                    ),
            )

        val type =
            resolve(linkType, components = mapOf("com.example.Note" to noteType))
                as ResolvedDataType.ObjectType

        assertThat(type.properties.map { (it.type as ResolvedDataType.ObjectType).isRecursive })
            .containsExactly(false, false)
    }

    // isSupported and describeUnsupported

    @Test
    fun isSupported_typesThatJsonCanCarry_isTrue() {
        val supportedTypes =
            listOf(
                booleanType(),
                intType(),
                longType(),
                floatType(),
                doubleType(),
                stringType(),
                bytesType(),
                arrayType(stringType()),
                arrayType(noteType),
                noteType,
                oneOfType(noteType),
            )

        assertThat(supportedTypes.map { resolve(it).isSupported }).doesNotContain(false)
    }

    @Test
    fun describeUnsupported_typeThatJsonCanCarry_isNull() {
        assertThat(resolve(noteType).describeUnsupported("note")).isNull()
    }

    @Test
    fun describeUnsupported_parcelable_namesItsClass() {
        val type = resolve(pendingIntentType)

        assertThat(type.isSupported).isFalse()
        assertThat(type.describeUnsupported("intent"))
            .isEqualTo("'intent' is a Parcelable (android.app.PendingIntent)")
    }

    @Test
    fun describeUnsupported_unit_saysItIsNotConverted() {
        val type = resolve(AppFunctionUnitTypeMetadata())

        assertThat(type.describeUnsupported("value"))
            .isEqualTo("'value' has a type that this library doesn't convert")
    }

    @Test
    fun describeUnsupported_listOfLists_saysSo() {
        val type = resolve(arrayType(arrayType(stringType())))

        assertThat(type.describeUnsupported("rows")).isEqualTo("'rows' is a list of lists")
    }

    @Test
    fun describeUnsupported_listOfByteArrays_saysSo() {
        val type = resolve(arrayType(bytesType()))

        assertThat(type.describeUnsupported("images"))
            .isEqualTo("'images' is a list of byte arrays")
    }

    @Test
    fun describeUnsupported_listOfParcelables_namesTheItems() {
        val type = resolve(arrayType(pendingIntentType))

        assertThat(type.describeUnsupported("intents"))
            .isEqualTo("'intents[]' is a Parcelable (android.app.PendingIntent)")
    }

    @Test
    fun describeUnsupported_objectWithPropertyThatHasToBePassedAndCannot_namesTheProperty() {
        val openableType =
            objectType(
                "com.example.Openable",
                properties = mapOf("title" to stringType(), "intent" to pendingIntentType),
                required = listOf("title", "intent"),
            )

        val type = resolve(openableType)

        assertThat(type.describeUnsupported("note"))
            .isEqualTo("'note.intent' is a Parcelable (android.app.PendingIntent)")
    }

    @Test
    fun describeUnsupported_unsupportedPropertyOfNestedObject_namesItsWholePath() {
        val openableType =
            objectType(
                "com.example.Openable",
                properties = mapOf("intent" to pendingIntentType),
                required = listOf("intent"),
            )
        val wrapperType =
            objectType(
                "com.example.Wrapper",
                properties = mapOf("items" to arrayType(openableType)),
                required = listOf("items"),
            )

        val type = resolve(wrapperType)

        assertThat(type.describeUnsupported("wrapper"))
            .isEqualTo("'wrapper.items[].intent' is a Parcelable (android.app.PendingIntent)")
    }

    @Test
    fun isSupported_objectWithOptionalPropertyThatCannotBePassed_isTrue() {
        val openableType =
            objectType(
                "com.example.Openable",
                properties = mapOf("title" to stringType(), "intent" to pendingIntentType),
                required = listOf("title"),
            )

        assertThat(resolve(openableType).isSupported).isTrue()
    }

    @Test
    fun isSupported_objectWithRequiredNullablePropertyThatCannotBePassed_isTrue() {
        val nullableIntentType =
            AppFunctionParcelableTypeMetadata(
                qualifiedName = "android.app.PendingIntent",
                isNullable = true,
            )
        val openableType =
            objectType(
                "com.example.Openable",
                properties = mapOf("intent" to nullableIntentType),
                required = listOf("intent"),
            )

        assertThat(resolve(openableType).isSupported).isTrue()
    }

    @Test
    fun isSupported_oneOfWithAnAlternativeThatCanBePassed_isTrue() {
        val openableType =
            objectType(
                "com.example.Openable",
                properties = mapOf("intent" to pendingIntentType),
                required = listOf("intent"),
            )

        assertThat(resolve(oneOfType(openableType, noteType)).isSupported).isTrue()
    }

    @Test
    fun describeUnsupported_oneOfWithoutAlternativeThatCanBePassed_describesTheFirst() {
        val openableType =
            objectType(
                "com.example.Openable",
                properties = mapOf("intent" to pendingIntentType),
                required = listOf("intent"),
            )
        val rowsType =
            objectType(
                "com.example.Rows",
                properties = mapOf("rows" to arrayType(arrayType(stringType()))),
                required = listOf("rows"),
            )

        val type = resolve(oneOfType(openableType, rowsType))

        assertThat(type.describeUnsupported("item"))
            .isEqualTo("'item.intent' is a Parcelable (android.app.PendingIntent)")
    }

    @Test
    fun describeUnsupported_oneOfWithoutObjectAlternative_saysSo() {
        val type = resolve(oneOfType(stringType()))

        assertThat(type.describeUnsupported("item"))
            .isEqualTo("'item' is one of several types, none of which is an object")
    }

    @Test
    fun isSupported_allOfOfAnObjectAndAReferenceToAnObject_isTrue() {
        val pinnedType =
            objectType("com.example.Pinned", properties = mapOf("pinned" to booleanType()))
        val pinnedNoteType =
            allOfType("com.example.PinnedNote", referenceType("com.example.Pinned"), noteType)

        val type = resolve(pinnedNoteType, components = mapOf("com.example.Pinned" to pinnedType))

        assertThat(type.isSupported).isTrue()
    }

    @Test
    fun describeUnsupported_allOfWithReferenceToAnotherAllOf_saysItCannotBeBuilt() {
        // AppFunctionData.Builder leaves out the properties that such a part adds.
        val type =
            resolve(
                allOfType("com.example.PinnedNote", referenceType("com.example.Pinned")),
                components = pinnedAndBaseComponents,
            )

        assertThat(type.describeUnsupported("note"))
            .isEqualTo(
                "'note' has the type com.example.PinnedNote, which AppFunctionData can't build: " +
                    "it combines a type that combines other types, as a class does whose " +
                    "superclass has a superclass"
            )
    }

    @Test
    fun describeUnsupported_allOfWithReferenceThatMetadataDoesNotDefine_saysSo() {
        val pinnedNoteType =
            allOfType("com.example.PinnedNote", referenceType("com.example.Missing"), noteType)

        val type = resolve(pinnedNoteType)

        assertThat(type.describeUnsupported("note"))
            .isEqualTo(
                "'note' has the type com.example.PinnedNote, which combines a type that the " +
                    "metadata doesn't define"
            )
    }

    @Test
    fun isSupported_objectThatRequiresAListOfItsOwnType_isTrue() {
        val treeType =
            objectType(
                "com.example.Tree",
                properties = mapOf("children" to arrayType(referenceType("com.example.Tree"))),
                required = listOf("children"),
            )

        val type =
            resolve(
                referenceType("com.example.Tree"),
                components = mapOf("com.example.Tree" to treeType),
            )

        assertThat(type.isSupported).isTrue()
    }

    @Test
    fun describeUnsupported_recursiveObjectWithPropertyThatCannotBePassed_namesTheProperty() {
        val taskType =
            objectType(
                "com.example.Task",
                properties =
                    mapOf(
                        "subtasks" to arrayType(referenceType("com.example.Task")),
                        "intent" to pendingIntentType,
                    ),
                required = listOf("subtasks", "intent"),
            )

        val type =
            resolve(
                referenceType("com.example.Task"),
                components = mapOf("com.example.Task" to taskType),
            )

        assertThat(type.describeUnsupported("task"))
            .isEqualTo("'task.intent' is a Parcelable (android.app.PendingIntent)")
    }

    // ResolvedProperty

    @Test
    fun mustBePassed_requiredPropertyThatCannotBeNull_isTrue() {
        val type = resolveFolder()

        assertThat(type.properties.single { it.name == "name" }.mustBePassed).isTrue()
    }

    @Test
    fun mustBePassed_requiredPropertyThatCanBeNull_isFalse() {
        val type = resolveFolder()

        assertThat(type.properties.single { it.name == "parent" }.mustBePassed).isFalse()
    }

    @Test
    fun mustBePassed_optionalProperty_isFalse() {
        val type = resolve(noteType) as ResolvedDataType.ObjectType

        assertThat(type.properties.single { it.name == "body" }.mustBePassed).isFalse()
    }

    // resolveParameters

    @Test
    fun resolveParameters_listsParametersInDeclarationOrder() {
        val function =
            appFunction(
                "createNote",
                parameter("title", stringType(), isRequired = true),
                parameter("count", intType()),
            )

        val parameters = resolveParameters(function)

        assertThat(parameters.map { it.name }).containsExactly("title", "count").inOrder()
        assertThat(parameters.map { it.isRequired }).containsExactly(true, false).inOrder()
    }

    @Test
    fun resolveParameters_functionWithoutParameters_isEmpty() {
        assertThat(resolveParameters(appFunction("syncNotes"))).isEmpty()
    }

    @Test
    fun resolveParameters_referenceParameter_isResolvedWithTheComponentsOfTheFunction() {
        val function =
            appFunction(
                "updateNote",
                parameter("note", referenceType("com.example.Note")),
                components = mapOf("com.example.Note" to noteType),
            )

        val type = resolveParameters(function).single().type as ResolvedDataType.ObjectType

        assertThat(type.properties.map { it.name }).containsExactly("title", "body").inOrder()
    }

    @Test
    fun resolveParameters_parameterWithDescription_hasThatDescriptionInsteadOfItsTypes() {
        val function =
            appFunction(
                "updateNote",
                parameter(
                    "note",
                    referenceType("com.example.Note", description = "A reference"),
                    description = "Note to save",
                ),
                components = mapOf("com.example.Note" to noteType),
            )

        assertThat(resolveParameters(function).single().type.description).isEqualTo("Note to save")
    }

    @Test
    fun resolveParameters_parameterWithoutDescription_hasDescriptionOfItsType() {
        val function =
            appFunction(
                "updateNote",
                parameter("note", referenceType("com.example.Note")),
                components = mapOf("com.example.Note" to noteType),
            )

        assertThat(resolveParameters(function).single().type.description).isEqualTo("A note")
    }

    private fun resolve(
        type: AppFunctionDataTypeMetadata,
        components: Map<String, AppFunctionDataTypeMetadata> = emptyMap(),
    ): ResolvedDataType = DataTypeResolver(AppFunctionComponentsMetadata(components)).resolve(type)

    /** Resolves a reference to [folderType]. */
    private fun resolveFolder(): ResolvedDataType.ObjectType =
        resolve(
            referenceType("com.example.Folder"),
            components = mapOf("com.example.Folder" to folderType),
        )
            as ResolvedDataType.ObjectType

    private fun oneOfType(vararg alternatives: AppFunctionDataTypeMetadata) =
        AppFunctionOneOfTypeMetadata(
            matchOneOf = alternatives.toList(),
            qualifiedName = "com.example.OneOf",
            isNullable = false,
        )

    private fun allOfType(qualifiedName: String, vararg parts: AppFunctionDataTypeMetadata) =
        AppFunctionAllOfTypeMetadata(
            matchAll = parts.toList(),
            qualifiedName = qualifiedName,
            isNullable = false,
        )
}
