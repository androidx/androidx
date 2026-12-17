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

import androidx.kruth.assertThat
import androidx.kruth.assertThrows
import kotlin.test.Test

abstract class TopLevelFakeDatabase

class TopLevelFakeDatabase_Impl : TopLevelFakeDatabase()

class KClassUtilTest_NestedFakeDatabase_Impl : KClassUtilTest.NestedFakeDatabase()

class KClassUtilTest {

    abstract class NestedFakeDatabase

    abstract class MissingImplDatabase

    @Test
    fun findTopLevelDatabaseImpl() {
        val instance: TopLevelFakeDatabase =
            findAndInstantiateDatabaseImpl(TopLevelFakeDatabase::class.java)
        assertThat(instance).isInstanceOf<TopLevelFakeDatabase_Impl>()
    }

    @Test
    fun findNestedDatabaseImpl() {
        val instance: NestedFakeDatabase =
            findAndInstantiateDatabaseImpl(NestedFakeDatabase::class.java)
        assertThat(instance).isInstanceOf<KClassUtilTest_NestedFakeDatabase_Impl>()
    }

    @Test
    fun missingDatabaseImpl_throwsHelpfulMessage() {
        assertThrows<RuntimeException> {
                findAndInstantiateDatabaseImpl<MissingImplDatabase, MissingImplDatabase>(
                    MissingImplDatabase::class.java
                )
            }
            .hasMessageThat()
            .contains("KClassUtilTest_MissingImplDatabase_Impl does not exist.")
    }
}
