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

package androidx.room3.util

import androidx.collection.ArrayMap
import androidx.kruth.assertThat
import kotlin.test.Test
import kotlinx.coroutines.test.runTest

class RelationUtilAndroidTest {

    private val testSizes = listOf(999, 1000, 1532, 1998, 2000)

    @Test
    fun recursiveFetchHashMap_nonCollection() = runTest {
        testRecursiveFetchMap(false, ::HashMap, ::recursiveFetchHashMap)
    }

    @Test
    fun recursiveFetchHashMap_collection() = runTest {
        testRecursiveFetchMap(true, ::HashMap, ::recursiveFetchHashMap)
    }

    @Test
    fun recursiveFetchArrayMap_nonCollection() = runTest {
        testRecursiveFetchMap(false, ::ArrayMap, ::recursiveFetchArrayMap)
    }

    @Test
    fun recursiveFetchArrayMap_collection() = runTest {
        testRecursiveFetchMap(true, ::ArrayMap, ::recursiveFetchArrayMap)
    }

    private suspend fun <M : MutableMap<String, MutableList<String>?>> testRecursiveFetchMap(
        isRelationCollection: Boolean,
        createMap: () -> M,
        recursiveFetch: suspend (M, Boolean, suspend (M) -> Unit) -> Unit,
    ) {
        for (size in testSizes) {
            val map = createMap()
            repeat(size) { i ->
                map["key_$i"] = if (isRelationCollection) mutableListOf() else null
            }

            var batchCount = 0
            recursiveFetch(map, isRelationCollection) { tmpMap ->
                batchCount++
                assertThat(tmpMap.size).isAtMost(MAX_BIND_PARAMETER_CNT)
                for (key in tmpMap.keys.toList()) {
                    if (isRelationCollection) {
                        checkNotNull(tmpMap[key]).add("val_$key")
                    } else {
                        tmpMap[key] = mutableListOf("val_$key")
                    }
                }
            }

            val expectedBatches = (size + MAX_BIND_PARAMETER_CNT - 1) / MAX_BIND_PARAMETER_CNT
            assertThat(batchCount).isEqualTo(expectedBatches)
            assertThat(map.size).isEqualTo(size)
            repeat(size) { i -> assertThat(map["key_$i"]).containsExactly("val_key_$i") }
        }
    }
}
