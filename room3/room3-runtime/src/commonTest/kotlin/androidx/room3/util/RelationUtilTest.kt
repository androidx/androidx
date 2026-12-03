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

import androidx.collection.LongSparseArray
import androidx.kruth.assertThat
import kotlin.test.Test
import kotlinx.coroutines.test.runTest

class RelationUtilTest {

    private val testSizes = listOf(999, 1000, 1021, 1022, 1532, 1998, 2000)

    @Test fun recursiveFetchMap_nonCollection() = runTest { testRecursiveFetchMap(false) }

    @Test fun recursiveFetchMap_collection() = runTest { testRecursiveFetchMap(true) }

    @Test
    fun recursiveFetchMap_nonCollection_nullValues() = runTest {
        val size = 1000
        val map = mutableMapOf<String, String?>()
        repeat(size) { i -> map["key_$i"] = null }

        recursiveFetchMap(map = map, isRelationCollection = false) { tmpMap ->
            assertThat(tmpMap.size).isAtMost(MAX_BIND_PARAMETER_CNT)
        }

        assertThat(map.size).isEqualTo(size)
        repeat(size) { i -> assertThat(map["key_$i"]).isNull() }
    }

    @Test
    fun recursiveFetchLongSparseArray_nonCollection() = runTest {
        testRecursiveFetchLongSparseArray(false)
    }

    @Test
    fun recursiveFetchLongSparseArray_collection() = runTest {
        testRecursiveFetchLongSparseArray(true)
    }

    private suspend fun testRecursiveFetchMap(isRelationCollection: Boolean) {
        for (size in testSizes) {
            val map = mutableMapOf<String, MutableList<String>?>()
            repeat(size) { i ->
                map["key_$i"] = if (isRelationCollection) mutableListOf() else null
            }

            var batchCount = 0
            recursiveFetchMap(map = map, isRelationCollection = isRelationCollection) { tmpMap ->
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

    private suspend fun testRecursiveFetchLongSparseArray(isRelationCollection: Boolean) {
        for (size in testSizes) {
            val map = LongSparseArray<MutableList<String>?>()
            repeat(size) { i ->
                map.put(i.toLong(), if (isRelationCollection) mutableListOf() else null)
            }

            var batchCount = 0
            recursiveFetchLongSparseArray(
                map = map,
                isRelationCollection = isRelationCollection,
            ) { tmpMap ->
                batchCount++
                assertThat(tmpMap.size()).isAtMost(MAX_BIND_PARAMETER_CNT)
                for (i in 0 until tmpMap.size()) {
                    val key = tmpMap.keyAt(i)
                    if (isRelationCollection) {
                        checkNotNull(tmpMap.valueAt(i)).add("val_$key")
                    } else {
                        tmpMap.put(key, mutableListOf("val_$key"))
                    }
                }
            }

            val expectedBatches = (size + MAX_BIND_PARAMETER_CNT - 1) / MAX_BIND_PARAMETER_CNT
            assertThat(batchCount).isEqualTo(expectedBatches)
            assertThat(map.size()).isEqualTo(size)
            repeat(size) { i -> assertThat(map.get(i.toLong())).containsExactly("val_$i") }
        }
    }
}
