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

@file:OptIn(ExperimentalUuidApi::class)

package androidx.navigation.serialization

import androidx.kruth.assertThat
import androidx.lifecycle.SavedStateHandle
import androidx.navigation.CollectionNavType
import androidx.navigation.IgnoreAndroidHostTestTarget
import androidx.navigation.NavType
import androidx.navigation.NavUriUtils
import androidx.navigation.navTypeParseAndPut
import androidx.savedstate.SavedState
import androidx.savedstate.read
import androidx.savedstate.savedState
import kotlin.reflect.KType
import kotlin.reflect.typeOf
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.serializer

@IgnoreAndroidHostTestTarget
class UuidSerializationTest {

    @Test
    fun uuidRoundTrip() {
        @Serializable
        @SerialName("uuid_route")
        data class UuidRoute(
            val id: Uuid,
            val nullableId: Uuid? = null,
            val ids: List<Uuid>,
            val nullableIds: List<Uuid?>,
            val idArray: Array<Uuid>,
            val nullableIdArray: Array<Uuid?>,
        ) {
            override fun equals(other: Any?): Boolean {
                if (this === other) return true
                if (other !is UuidRoute) return false
                return id == other.id &&
                    nullableId == other.nullableId &&
                    ids == other.ids &&
                    nullableIds == other.nullableIds &&
                    idArray.contentEquals(other.idArray) &&
                    nullableIdArray.contentEquals(other.nullableIdArray)
            }

            override fun hashCode(): Int = id.hashCode()
        }

        val u1 = Uuid.parse("550e8400-e29b-41d4-a716-446655440000")
        val u2 = Uuid.parse("6ba7b810-9dad-11d1-80b4-00c04fd430c8")
        val u3 = Uuid.parse("6ba7b811-9dad-11d1-80b4-00c04fd430c8")

        val route =
            UuidRoute(
                id = u1,
                nullableId = u2,
                ids = listOf(u1, u2),
                nullableIds = listOf(u1, null, u3),
                idArray = arrayOf(u2, u3),
                nullableIdArray = arrayOf(null, u1),
            )
        assertRouteRoundTrips(serializer<UuidRoute>(), route)

        val routeWithNull =
            UuidRoute(
                id = u1,
                nullableId = null,
                ids = emptyList(),
                nullableIds = listOf(null),
                idArray = emptyArray(),
                nullableIdArray = arrayOf(null),
            )
        assertRouteRoundTrips(serializer<UuidRoute>(), routeWithNull)
    }

    @Test
    fun uuidInvalidStringThrows() {
        assertFailsWith<IllegalArgumentException> {
            InternalNavType.UuidType.parseValue("not-uuid")
        }
    }

    @Test
    fun customTypeMapStillTakesPrecedenceOverBuiltInUuid() {
        @Serializable @SerialName("override") data class OverrideRoute(val u: Uuid)

        val customUuidType =
            object : NavType<Uuid>(false) {
                override fun put(bundle: SavedState, key: String, value: Uuid) {
                    InternalNavType.UuidType.put(bundle, key, value)
                }

                override fun get(bundle: SavedState, key: String): Uuid? =
                    InternalNavType.UuidType[bundle, key]

                override fun parseValue(value: String): Uuid =
                    Uuid.parse(value.removePrefix("uuid_"))

                override fun serializeAsValue(value: Uuid): String = "uuid_$value"
            }

        val typeMap: Map<KType, NavType<*>> = mapOf(typeOf<Uuid>() to customUuidType)
        val args = serializer<OverrideRoute>().generateNavArguments(typeMap)
        assertThat(args[0].argument.type).isSameInstanceAs(customUuidType)
    }

    private fun <T : Any> assertRouteRoundTrips(serializer: KSerializer<T>, route: T) {
        val navArgs = serializer.generateNavArguments()
        val typeMap: Map<String, NavType<Any?>> = navArgs.associate { it.name to it.argument.type }

        val encodedArgs = RouteEncoder(serializer, typeMap).encodeToArgMap(route)
        val bundle = savedState()
        for (namedArg in navArgs) {
            val name = namedArg.name
            val navType = namedArg.argument.type
            val serializedValues = encodedArgs[name]!!
            if (navType is CollectionNavType<Any?>) {
                if (serializedValues.isEmpty()) {
                    navType.put(bundle, name, navType.emptyCollection())
                } else {
                    var current: Any? = null
                    serializedValues.forEachIndexed { idx, raw ->
                        val decoded = NavUriUtils.decode(raw)
                        current =
                            if (idx == 0) {
                                navType.navTypeParseAndPut(bundle, name, decoded)
                            } else {
                                navType.navTypeParseAndPut(bundle, name, decoded, current)
                            }
                    }
                }
            } else {
                val decoded = NavUriUtils.decode(serializedValues.single())
                val parsed = navType.navTypeParseAndPut(bundle, name, decoded)
                assertThat(navType.valueEquals(parsed, navType[bundle, name])).isTrue()
            }
            assertThat(namedArg.argument.verify(name, bundle)).isTrue()
        }

        val decodedFromBundle = serializer.decodeArguments(bundle, typeMap)
        assertThat(decodedFromBundle).isEqualTo(route)

        val handle = SavedStateHandle()
        val copyBundle = savedState(bundle)
        for (namedArg in navArgs) {
            val name = namedArg.name
            val navType = namedArg.argument.type
            val restored = navType[copyBundle, name]
            val single = savedState()
            navType.put(single, name, restored)
            val rawValue = single.read { toMap() }[name]
            handle[name] = rawValue
        }
        val decodedFromHandle = serializer.decodeArguments(handle, typeMap)
        assertThat(decodedFromHandle).isEqualTo(route)
    }
}
